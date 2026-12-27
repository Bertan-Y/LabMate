package com.labmate.app.logic

import java.util.Random

/**
 * Örnek (numune) kodu üretimi — kısa, okunabilir, barkod/QR uyumlu.
 *
 * Kurallar:
 *  - Karakter kümesi `[A-Z0-9]`; özel karakter yok, her aday en az bir harf ve bir rakam içerir.
 *  - Önce 4 hane denenir; bütçe içinde benzersiz aday bulunamazsa (alan doldu / kalıcı
 *    çakışma) 6 haneye geçilir.
 *  - Benzersizlik, mevcut kodların **kırpılmış + büyük harf** kümesine karşı sınanır.
 */
object OrnekKodUretici {

    private const val HARFLER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val RAKAMLAR = "0123456789"
    private const val KARAKTERLER = HARFLER + RAKAMLAR

    const val KISA_UZUNLUK = 4
    const val UZUN_UZUNLUK = 6
    const val VARSAYILAN_DENEME = 512

    /**
     * @param mevcutKodlar projede zaten kullanılan kodlar (çakışma kümesi)
     * @param random       deterministik test için enjekte edilebilir tohum
     * @param kisaDeneme   4 hane için deneme bütçesi (0 = 4 hane tamamen atlanır)
     * @param uzunDeneme   6 hane için deneme bütçesi
     */
    fun uret(
        mevcutKodlar: Set<String>,
        random: Random = Random(),
        kisaDeneme: Int = VARSAYILAN_DENEME,
        uzunDeneme: Int = VARSAYILAN_DENEME,
    ): String {
        val dolu = HashSet<String>(mevcutKodlar.size)
        for (kod in mevcutKodlar) dolu.add(kod.trim().uppercase())

        return uretHane(dolu, random, KISA_UZUNLUK, kisaDeneme)
            ?: uretHane(dolu, random, UZUN_UZUNLUK, uzunDeneme)
            ?: throw IllegalStateException("ornek kodu uretilemedi: kod uzayi dolu")
    }

    private fun uretHane(dolu: Set<String>, random: Random, uzunluk: Int, deneme: Int): String? {
        repeat(deneme) {
            val aday = adayUret(uzunluk, random)
            if (aday !in dolu) return aday
        }
        return null
    }

    private fun adayUret(uzunluk: Int, random: Random): String {
        val dizi = CharArray(uzunluk) { KARAKTERLER[random.nextInt(KARAKTERLER.length)] }
        val hepsiRakam = dizi.all { it in RAKAMLAR }
        val hepsiHarf = dizi.all { it in HARFLER }
        if (hepsiRakam) {
            dizi[random.nextInt(uzunluk)] = HARFLER[random.nextInt(HARFLER.length)]
        } else if (hepsiHarf) {
            dizi[random.nextInt(uzunluk)] = RAKAMLAR[random.nextInt(RAKAMLAR.length)]
        }
        return String(dizi)
    }
}
