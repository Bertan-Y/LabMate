package com.labmate.app.assistant

import android.content.Context
import com.google.mlkit.nl.languageid.LanguageIdentification
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed class AssistantCommand {

    // PROSEDÜR KOMUTLARI
    data class ReadProcedure(val procedureName: String?) : AssistantCommand()
    object NextStep : AssistantCommand()
    object PreviousStep : AssistantCommand()
    object RepeatStep : AssistantCommand()
    object StartProcedure : AssistantCommand()
    object StopProcedure : AssistantCommand()
    data class GoToStep(val stepNumber: Int) : AssistantCommand()

    // LAB DEFTERİ KOMUTLARI
    object ReadLastNote : AssistantCommand()
    data class ReadNoteByDate(val date: String) : AssistantCommand()
    data class SearchNote(val keyword: String) : AssistantCommand()
    object ListRecentNotes : AssistantCommand()

    // MATEMATİK KOMUTLARI
    data class Calculate(val expression: String) : AssistantCommand()
    data class MolarMassCalc(
        val mass: Double,
        val molarMass: Double
    ) : AssistantCommand()
    data class DilutionCalc(
        val c1: Double?, val v1: Double?,
        val c2: Double?, val v2: Double?
    ) : AssistantCommand()
    data class RatioCalc(
        val a: Double, val b: Double, val c: Double
    ) : AssistantCommand()
    data class PercentCalc(
        val value: Double, val total: Double
    ) : AssistantCommand()
    data class UnitConversion(
        val value: Double,
        val fromUnit: String,
        val toUnit: String
    ) : AssistantCommand()

    // GENEL
    data class OpenFile(val fileName: String?) : AssistantCommand()
    object Help : AssistantCommand()
    object Unknown : AssistantCommand()
}

class VoiceCommandParser(private val context: Context) {

    // Dil tespiti için ML Kit kullan
    private val languageIdentifier = LanguageIdentification.getClient()

    suspend fun parse(input: String): AssistantCommand {
        val normalized = input.lowercase().trim()
        val lang = detectLanguage(normalized)  // "tr" veya "en"

        return when {

            // PROSEDÜR KOMUTLARI — Türkçe
            normalized.containsAny(
                "prosedürü oku", "prosedür başlat", "deneyi başlat",
                "adımları oku", "prosedürü başlat"
            ) -> parseProcedureCommand(normalized, lang)

            normalized.containsAny(
                "sonraki adım", "devam et", "ileri git", "next step"
            ) -> AssistantCommand.NextStep

            normalized.containsAny(
                "önceki adım", "geri git", "previous step", "go back"
            ) -> AssistantCommand.PreviousStep

            normalized.containsAny(
                "tekrar oku", "tekrar söyle", "repeat", "bir daha"
            ) -> AssistantCommand.RepeatStep

            normalized.matches(Regex(".*?(\\d+)\\.? adıma git.*")) ->
                AssistantCommand.GoToStep(
                    Regex("(\\d+)").find(normalized)?.value?.toInt() ?: 1
                )

            // LAB DEFTERİ KOMUTLARI
            normalized.containsAny(
                "son notu oku", "son not", "last note", "read last note"
            ) -> AssistantCommand.ReadLastNote

            normalized.containsAny(
                "not ara", "notlarda ara", "search note"
            ) -> AssistantCommand.SearchNote(
                normalized.substringAfterLast(" ")
            )

            normalized.containsAny(
                "notları listele", "son notlar", "recent notes"
            ) -> AssistantCommand.ListRecentNotes

            // MATEMATİK — MOLAR HESAP
            normalized.containsAny(
                "mol hesapla", "kaç mol", "molar", "moles"
            ) -> parseMolarCommand(normalized)

            // MATEMATİK — SEYRELTME
            normalized.containsAny(
                "seyrelt", "seyreltme", "dilution", "c1v1", "konsantrasyon"
            ) -> parseDilutionCommand(normalized)

            // MATEMATİK — ORAN ORANTIORAN
            normalized.containsAny(
                "oran", "orantı", "ratio", "proportion",
                "kaça kaç", "ne kadar"
            ) -> parseRatioCommand(normalized)

            // MATEMATİK — YÜZDE
            normalized.containsAny(
                "yüzde", "yüzdesi", "percent", "%"
            ) -> parsePercentCommand(normalized)

            // MATEMATİK — BİRİM DÖNÜŞÜM
            normalized.containsAny(
                "çevir", "dönüştür", "convert",
                "milimol", "mikromol", "nanomol",
                "mililitre", "mikrolitre"
            ) -> parseUnitConversion(normalized)

            // GENEL MATEMATİK
            normalized.containsAny(
                "hesapla", "calculate", "kaç eder", "ne kadar eder",
                "topla", "çarp", "böl", "çıkar"
            ) -> parseCalculation(normalized)

            // DOSYA AÇMA
            normalized.containsAny(
                "dosyayı aç", "dosyaları aç", "open file", "aç"
            ) -> AssistantCommand.OpenFile(extractFileName(normalized))

            // YARDIM
            normalized.containsAny(
                "yardım", "ne yapabilirsin", "help", "komutlar"
            ) -> AssistantCommand.Help

            else -> AssistantCommand.Unknown
        }
    }

    // Sayıları metinden çıkar
    // "iki yüz elli" → 250.0
    // "3.5" → 3.5
    private fun extractNumbers(text: String): List<Double> {
        val results = mutableListOf<Double>()

        // Sayısal format
        val numRegex = Regex("""(\d+[.,]?\d*)""")
        numRegex.findAll(text).forEach {
            results.add(it.value.replace(",", ".").toDoubleOrNull() ?: 0.0)
        }

        // Yazılı sayılar (Türkçe)
        val wordNumbers = mapOf(
            "sıfır" to 0, "bir" to 1, "iki" to 2, "üç" to 3,
            "dört" to 4, "beş" to 5, "altı" to 6, "yedi" to 7,
            "sekiz" to 8, "dokuz" to 9, "on" to 10, "yirmi" to 20,
            "otuz" to 30, "kırk" to 40, "elli" to 50, "altmış" to 60,
            "yetmiş" to 70, "seksen" to 80, "doksan" to 90,
            "yüz" to 100, "bin" to 1000
        )
        wordNumbers.forEach { (word, value) ->
            if (text.contains(word)) results.add(value.toDouble())
        }

        return results.distinct()
    }

    private fun parseMolarCommand(text: String): AssistantCommand {
        val numbers = extractNumbers(text)
        return if (numbers.size >= 2) {
            AssistantCommand.MolarMassCalc(
                mass = numbers[0],
                molarMass = numbers[1]
            )
        } else AssistantCommand.Calculate(text)
    }

    private fun parseDilutionCommand(text: String): AssistantCommand {
        val numbers = extractNumbers(text)
        return AssistantCommand.DilutionCalc(
            c1 = numbers.getOrNull(0),
            v1 = numbers.getOrNull(1),
            c2 = numbers.getOrNull(2),
            v2 = numbers.getOrNull(3)
        )
    }

    private fun parseRatioCommand(text: String): AssistantCommand {
        val numbers = extractNumbers(text)
        return if (numbers.size >= 3) {
            AssistantCommand.RatioCalc(numbers[0], numbers[1], numbers[2])
        } else AssistantCommand.Unknown
    }

    private fun parsePercentCommand(text: String): AssistantCommand {
        val numbers = extractNumbers(text)
        return if (numbers.size >= 2) {
            AssistantCommand.PercentCalc(numbers[0], numbers[1])
        } else AssistantCommand.Unknown
    }

    private fun parseCalculation(text: String): AssistantCommand {
        // Türkçe matematik operatörlerini sembole çevir
        val expr = text
            .replace("artı", "+").replace("plus", "+")
            .replace("eksi", "-").replace("minus", "-")
            .replace("çarpı", "*").replace("times", "*")
            .replace("bölü", "/").replace("divided by", "/")
            .replace("üzeri", "/")
            .replace(",", ".")
            .replace(Regex("[^0-9+\\-*/().\\s]"), "")
            .trim()
        return AssistantCommand.Calculate(expr)
    }

    private fun parseUnitConversion(text: String): AssistantCommand {
        val numbers = extractNumbers(text)
        val value = numbers.firstOrNull() ?: 1.0
        val units = extractUnits(text)
        return AssistantCommand.UnitConversion(
            value = value,
            fromUnit = units.first,
            toUnit = units.second
        )
    }

    private fun extractUnits(text: String): Pair<String, String> {
        val unitMap = mapOf(
            "mol" to "mol", "milimol" to "mmol", "mikromol" to "µmol",
            "nanomol" to "nmol", "litre" to "L", "mililitre" to "mL",
            "mikrolitre" to "µL", "gram" to "g", "miligram" to "mg",
            "mikrogram" to "µg", "molar" to "M", "milimolar" to "mM"
        )
        val found = unitMap.filter { text.contains(it.key) }.values.toList()
        return Pair(found.getOrElse(0) { "?" }, found.getOrElse(1) { "?" })
    }

    private fun parseProcedureCommand(
        text: String, lang: String
    ): AssistantCommand {
        // Prosedür adını bulmaya çalış
        val keywords = listOf(
            "prosedürü oku", "prosedür başlat", "adımları oku",
            "read procedure", "start procedure"
        )
        var procName: String? = null
        keywords.forEach { kw ->
            if (text.contains(kw)) {
                procName = text.substringAfter(kw).trim().takeIf { it.isNotEmpty() }
            }
        }
        return AssistantCommand.ReadProcedure(procName)
    }

    private fun extractFileName(text: String): String? {
        return text
            .replace("dosyayı aç", "")
            .replace("dosyaları aç", "")
            .replace("open file", "")
            .replace("aç", "")
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private suspend fun detectLanguage(text: String): String {
        return suspendCancellableCoroutine { cont ->
            languageIdentifier.identifyLanguage(text)
                .addOnSuccessListener { lang ->
                    if (cont.isActive) cont.resume(if (lang == "und") "tr" else lang)
                }
                .addOnFailureListener { 
                    if (cont.isActive) cont.resume("tr") 
                }
        }
    }

    private fun String.containsAny(vararg keywords: String): Boolean =
        keywords.any { this.contains(it) }
}
