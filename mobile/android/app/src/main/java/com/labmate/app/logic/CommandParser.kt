package com.labmate.app.logic

import java.util.regex.Pattern

/**
 * Parses voice commands for wet lab tasks.
 */
class CommandParser {

    sealed interface VoiceIntent

    sealed class GlobalVoiceIntent : VoiceIntent {
        object GoToHome : GlobalVoiceIntent()
        object GoToNewNote : GlobalVoiceIntent()
        object GoToTodos : GlobalVoiceIntent()
        object GoToTimer : GlobalVoiceIntent()
        object GoToFiles : GlobalVoiceIntent()
        object GoToProcedures : GlobalVoiceIntent()
        data class StartTimer(val seconds: Int) : GlobalVoiceIntent()
        object StopAlarm : GlobalVoiceIntent()
    }

    sealed class LocalVoiceIntent : VoiceIntent {
        data class SetDuration(val totalSeconds: Int) : LocalVoiceIntent()
        object ConfirmStart : LocalVoiceIntent()
        data class SaveCellCount(val alive: Int, val dead: Int) : LocalVoiceIntent()
        data class DilutionCalculation(val c1: Double, val c2: Double, val v2: Double, val resultV1: Double, val unit: String) : LocalVoiceIntent()
        object NextStep : LocalVoiceIntent()
        object PreviousStep : LocalVoiceIntent()
        data class Note(val content: String) : LocalVoiceIntent()
        object SaveDocument : LocalVoiceIntent()
        object Unknown : LocalVoiceIntent()
    }

    fun parse(text: String, settings: com.labmate.app.logic.preferences.SettingsManager? = null): VoiceIntent {
        val input = text.lowercase()
        
        // Prioritize custom trained user commands if available
        if (settings != null) {
            val customNewNote = settings.customNewNoteCmd
            val customNotebook = settings.customLabNotebookCmd
            val customSave = settings.customSaveCmd
            val customNext = settings.customNextStepCmd
            val customPrev = settings.customPrevStepCmd

            if (customNewNote.isNotEmpty() && input.contains(customNewNote)) {
                return GlobalVoiceIntent.GoToNewNote
            }
            if (customNotebook.isNotEmpty() && input.contains(customNotebook)) {
                return GlobalVoiceIntent.GoToHome
            }
            if (customSave.isNotEmpty() && input.contains(customSave)) {
                return LocalVoiceIntent.SaveDocument
            }
            if (customNext.isNotEmpty() && input.contains(customNext)) {
                return LocalVoiceIntent.NextStep
            }
            if (customPrev.isNotEmpty() && input.contains(customPrev)) {
                return LocalVoiceIntent.PreviousStep
            }
        }

        // Dilution Pattern: "Stok 10 Molar, hedef 2 Molar 500 mililitre"
        val dilutionPattern = Pattern.compile("stok\\s*(\\d+(?:\\.\\d+)?)\\s*molar.*?hedef\\s*(\\d+(?:\\.\\d+)?)\\s*molar.*?(\\d+(?:\\.\\d+)?)\\s*(mililitre|ml|litre|l|mikrolitre|ul)", Pattern.CASE_INSENSITIVE)
        val dilutionMatcher = dilutionPattern.matcher(input)
        if (dilutionMatcher.find()) {
            val c1 = dilutionMatcher.group(1)?.toDoubleOrNull() ?: 0.0
            val c2 = dilutionMatcher.group(2)?.toDoubleOrNull() ?: 0.0
            val v2 = dilutionMatcher.group(3)?.toDoubleOrNull() ?: 0.0
            val unit = dilutionMatcher.group(4) ?: "ml"
            if (c1 > 0) {
                val v1 = (c2 * v2) / c1
                return LocalVoiceIntent.DilutionCalculation(c1, c2, v2, v1, unit)
            }
        }

        // Duration Setup for State Machine
        if (input == "başlat" || input == "sayacı başlat" || input == "zamanlayıcıyı başlat") {
            return LocalVoiceIntent.ConfirmStart
        }
        
        val seconds = parseTimeToSeconds(input)
        if (seconds > 0) {
            return LocalVoiceIntent.SetDuration(seconds)
        }

        // Cell Count Pattern: "hücre sayımını kaydet canlı 10 ölü 5"
        val cellCountPattern = Pattern.compile("hücre sayım(ı|ını) kaydet.*?canlı\\s*(\\d+).*?ölü\\s*(\\d+)")
        val cellCountMatcher = cellCountPattern.matcher(input)
        if (cellCountMatcher.find()) {
            val alive = cellCountMatcher.group(2)?.toIntOrNull() ?: 0
            val dead = cellCountMatcher.group(3)?.toIntOrNull() ?: 0
            return LocalVoiceIntent.SaveCellCount(alive, dead)
        }

        // Navigation & Voice Checklist trigger ("tamam")
        if (input.contains("tamam") || input.contains("sıradaki adım") || input.contains("sonraki adım") || input.contains("devam et")) {
            return LocalVoiceIntent.NextStep
        }
        if (input.contains("önceki adım") || input.contains("geri git")) {
            return LocalVoiceIntent.PreviousStep
        }
        if (input.contains("ana ekran") || input.contains("geri dön")) {
            return GlobalVoiceIntent.GoToHome
        }

        // Navigation to Notes
        if (input.contains("yeni not") || input.contains("not sayfası") || input.contains("deney notu")) {
            return GlobalVoiceIntent.GoToNewNote
        }

        // Navigation to Todos
        if (input.contains("görevler") || input.contains("todo") || input.contains("yapılacaklar")) {
            return GlobalVoiceIntent.GoToTodos
        }

        // Navigation to Files
        if (input.contains("dosya") || input.contains("klasör") || input.contains("belge") || input.contains("doküman")) {
            return GlobalVoiceIntent.GoToFiles
        }

        // Navigation to Procedures
        if (input.contains("prosedür") || input.contains("deney adımı") || input.contains("yöntem")) {
            return GlobalVoiceIntent.GoToProcedures
        }

        // Save action
        if (input == "kaydet" || input == "notu kaydet" || input.endsWith(" kaydet")) {
            return LocalVoiceIntent.SaveDocument
        }

        // Timer Setup Trigger
        if (input.contains("zaman tut") || input.contains("kronometre kur") || input.contains("zamanlayıcıyı aç")) {
            return GlobalVoiceIntent.GoToTimer
        }

        // Alarm Dismissal
        if (input.contains("sus") || input.contains("durdur") || input.contains("kapat")) {
            return GlobalVoiceIntent.StopAlarm
        }

        // Note taking: "not al deney başarılı geçti"
        if (input.contains("not al") || input.contains("kaydet") || input.contains("not ekle")) {
            val content = when {
                input.contains("not al") -> input.substringAfter("not al").trim()
                input.contains("not ekle") -> input.substringAfter("not ekle").trim()
                else -> input.substringBefore("kaydet").trim()
            }
            if (content.isNotEmpty()) {
                return LocalVoiceIntent.Note(content)
            }
        }

        return LocalVoiceIntent.Unknown
    }

    fun parseTimeToSeconds(text: String): Int {
        val input = text.lowercase()
        var totalSeconds = 0
        
        val hourRegex = Regex("(\\d+)\\s*(saat|hour|h)\\b")
        val minRegex = Regex("(\\d+)\\s*(dakika|dk|min|m)\\b")
        val secRegex = Regex("(\\d+)\\s*(saniye|sn|sec|\\bs\\b)")
        
        hourRegex.find(input)?.let { totalSeconds += it.groupValues[1].toInt() * 3600 }
        minRegex.find(input)?.let { totalSeconds += it.groupValues[1].toInt() * 60 }
        secRegex.find(input)?.let { totalSeconds += it.groupValues[1].toInt() }
        
        return totalSeconds
    }
}
