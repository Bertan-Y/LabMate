package com.labmate.app.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Lab Defteri tarih ayrıştırma, kanonik biçime (`dd.MM.yyyy HH:mm:ss`) normalleştirme
 * ve kronolojik sıralama yardımcıları.
 */
object LabDefteriTarih {

    val KANONIK_BICIM: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")

    private val ZAMANLI_BICIMLER = listOf(
        KANONIK_BICIM,
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
    )

    private val TARIH_BICIMLERI = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd"),
        DateTimeFormatter.ofPattern("dd.MM.yyyy"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy"),
    )

    private val KESIR_REGEX = Regex("""(\d{2}:\d{2}:\d{2})\.\d+""")
    private val TZ_REGEX = Regex("""(Z|[+-]\d{2}:?\d{2})$""", RegexOption.IGNORE_CASE)

    /** Geçerli yerel tarih-saati kanonik biçimde döndürür. */
    fun simdi(): String = LocalDateTime.now().format(KANONIK_BICIM)

    /** Desteklenen masaüstü/mobil/ISO tarih metinlerini [LocalDateTime] nesnesine çevirir. */
    fun coz(metin: String?): LocalDateTime? {
        val ham = metin?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val temiz = ham
            .replace(TZ_REGEX, "")
            .trim()
            .replace(KESIR_REGEX, "$1")
            .trim()

        for (bicim in ZAMANLI_BICIMLER) {
            try {
                return LocalDateTime.parse(temiz, bicim)
            } catch (_: Exception) {
            }
        }
        for (bicim in TARIH_BICIMLERI) {
            try {
                return LocalDate.parse(temiz, bicim).atStartOfDay()
            } catch (_: Exception) {
            }
        }
        return null
    }

    /** Tarih metnini sistem saat dilimine göre epoch milisaniyesine çevirir. */
    fun epochMillis(metin: String?): Long? {
        return coz(metin)?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
    }

    /** Tarih metnini kanonik `dd.MM.yyyy HH:mm:ss` biçimine çevirir; çözülemezse trim edilmiş halini döner. */
    fun normalize(metin: String?): String {
        val ham = metin?.trim() ?: return ""
        val cozulmus = coz(ham) ?: return ham
        return cozulmus.format(KANONIK_BICIM)
    }

    /** Not listesini en yeni üstte olacak şekilde epoch milisaniyesine göre azalan sıralar. */
    fun siralaEnYeniUstte(notlar: List<NotebookEntry>): List<NotebookEntry> {
        return notlar.sortedByDescending { epochMillis(it.timestamp) ?: Long.MIN_VALUE }
    }
}
