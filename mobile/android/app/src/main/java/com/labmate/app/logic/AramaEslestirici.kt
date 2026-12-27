package com.labmate.app.logic

import java.text.Normalizer
import java.util.Locale

/**
 * Büyük/küçük harf, Türkçe karakterler (I/ı, İ/i), aksanlar ve kelime sırası
 * fark etmeksizin esnek ve toleranslı arama/filtreleme motoru.
 *
 * Örneğin: "coli" veya "esch coli" sorgusu "Escherichia coli" ile eşleşir.
 */
object AramaEslestirici {

    /**
     * Verilen metni arama karşılaştırmaları için normalize eder:
     * - Türkçe İ/I/ı harflerini standart i/i/i biçimine dönüştürür.
     * - Unicode aksan işaretlerini temizler (é -> e, ç -> c, vb.).
     * - Mikro simgesi 'µ' ile 'u' harfini denk kılar.
     */
    fun normalize(metin: String?): String {
        if (metin.isNullOrEmpty()) return ""
        val turkceDuzenlenmis = metin
            .replace('İ', 'i')
            .replace('I', 'ı')
            .replace('ı', 'i')
            .replace('µ', 'u')
            .lowercase(Locale.ROOT)

        val ayrilmis = Normalizer.normalize(turkceDuzenlenmis, Normalizer.Form.NFD)
        val temizlenmis = StringBuilder()
        for (ch in ayrilmis) {
            val type = Character.getType(ch)
            if (type != Character.NON_SPACING_MARK.toInt() &&
                type != Character.COMBINING_SPACING_MARK.toInt()
            ) {
                // Yaygın Türkçe harf dönüşümleri (NFD'nin kaçırabildikleri)
                when (ch) {
                    'ğ' -> temizlenmis.append('g')
                    'ü' -> temizlenmis.append('u')
                    'ş' -> temizlenmis.append('s')
                    'ö' -> temizlenmis.append('o')
                    'ç' -> temizlenmis.append('c')
                    else -> temizlenmis.append(ch)
                }
            }
        }
        return temizlenmis.toString().trim()
    }

    /**
     * [hedef] metninin [sorgu] ile eşleşip eşleşmediğini kontrol eder.
     *
     * Kurallar:
     * - Boş sorgu her zaman eşleşir (true).
     * - Sorgudaki her bir kelime (boşlukla ayrılmış tokenlar), [hedef] içinde
     *   bağımsız bir alt dize (substring) olarak bulunmalıdır.
     *   Örnek: "coli esch" -> "Escherichia coli" ile eşleşir.
     */
    fun eslesiyorMu(hedef: String?, sorgu: String?): Boolean {
        if (sorgu.isNullOrBlank()) return true
        if (hedef.isNullOrBlank()) return false

        val normHedef = normalize(hedef)
        val tokens = normalize(sorgu).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true

        return tokens.all { token -> normHedef.contains(token) }
    }

    /**
     * Birden çok alan içeren bir nesne için (örneğin isim + notlar + kod):
     * Sorgu kelimeleri belirtilen hedeflerin herhangi birinde veya kombinasyonunda bulunursa eşleşir.
     */
    fun eslesiyorMuCoklu(hedefler: List<String?>, sorgu: String?): Boolean {
        if (sorgu.isNullOrBlank()) return true
        val tokens = normalize(sorgu).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true

        val birlesikHedef = hedefler.mapNotNull { it?.let { normalize(it) } }.joinToString(" ")
        return tokens.all { token -> birlesikHedef.contains(token) }
    }
}
