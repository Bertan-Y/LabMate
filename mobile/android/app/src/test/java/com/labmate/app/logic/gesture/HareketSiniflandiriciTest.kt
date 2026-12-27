package com.labmate.app.logic.gesture

import org.junit.Assert.assertEquals
import org.junit.Test

class HareketSiniflandiriciTest {

    private fun dikdortgenKare(xStart: Int, xEnd: Int, yStart: Int, yEnd: Int, deger: Int = 200): ByteArray {
        val kare = ByteArray(40 * 30) { 0 }
        for (y in yStart until yEnd) {
            for (x in xStart until xEnd) {
                kare[y * 40 + x] = deger.toByte()
            }
        }
        return kare
    }

    @Test
    fun testSagaSwipe() {
        val classifier = HareketSiniflandirici(genislik = 40, yukseklik = 30)

        // Kare 0: Tamamen siyah
        val k0 = ByteArray(40 * 30) { 0 }
        assertEquals(ElHareketi.YOK, classifier.kareIsle(k0, simdiMs = 2000))

        // Kare 1..4: Soldan sağa tutarlı, monotonik kaydırma (10x12 = 120 piksel >= %8)
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(2, 12, 9, 21), simdiMs = 2100))
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(11, 21, 9, 21), simdiMs = 2200))
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(20, 30, 9, 21), simdiMs = 2300))
        val sonuc = classifier.kareIsle(dikdortgenKare(29, 39, 9, 21), simdiMs = 2400)

        assertEquals(ElHareketi.SAG, sonuc)
    }

    @Test
    fun testYukariSwipe() {
        val classifier = HareketSiniflandirici(genislik = 40, yukseklik = 30)

        val k0 = ByteArray(40 * 30) { 0 }
        classifier.kareIsle(k0, simdiMs = 2000)

        // Kare 1..4: Alttan yukarıya monotonik kaydırma (14x8 = 112 piksel >= %8)
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(13, 27, 21, 29), simdiMs = 2100))
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(13, 27, 14, 22), simdiMs = 2200))
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(13, 27, 7, 15), simdiMs = 2300))
        val sonuc = classifier.kareIsle(dikdortgenKare(13, 27, 0, 8), simdiMs = 2400)

        assertEquals(ElHareketi.YUKARI, sonuc)
    }

    @Test
    fun testCooldown() {
        val classifier = HareketSiniflandirici(genislik = 40, yukseklik = 30, cooldownMs = 1500L)

        val k0 = ByteArray(40 * 30) { 0 }
        classifier.kareIsle(k0, simdiMs = 2000)

        classifier.kareIsle(dikdortgenKare(2, 12, 9, 21), simdiMs = 2100)
        classifier.kareIsle(dikdortgenKare(11, 21, 9, 21), simdiMs = 2200)
        classifier.kareIsle(dikdortgenKare(20, 30, 9, 21), simdiMs = 2300)
        val sonuc1 = classifier.kareIsle(dikdortgenKare(29, 39, 9, 21), simdiMs = 2400)
        assertEquals(ElHareketi.SAG, sonuc1)

        // Cooldown süresi dolmadan (2400 + 800 = 3200 < 3900) hareket gelse bile YOK dönmeli
        val sonuc2 = classifier.kareIsle(dikdortgenKare(2, 12, 9, 21), simdiMs = 3200)
        assertEquals(ElHareketi.YOK, sonuc2)
    }

    @Test
    fun testGlobalHareketSallanmaReddi() {
        val classifier = HareketSiniflandirici(genislik = 40, yukseklik = 30)

        val k0 = ByteArray(40 * 30) { 0 }
        classifier.kareIsle(k0, simdiMs = 2000)

        // İlk 2 karede normal hareket
        classifier.kareIsle(dikdortgenKare(2, 12, 9, 21), simdiMs = 2100)
        classifier.kareIsle(dikdortgenKare(11, 21, 9, 21), simdiMs = 2200)

        // Kare 3: Tüm çerçevenin >%55'i değişiyor (telefon sallanması / kamera kayması)
        val sallanmaKaresi = ByteArray(40 * 30) { 180.toByte() }
        assertEquals(ElHareketi.YOK, classifier.kareIsle(sallanmaKaresi, simdiMs = 2300))

        // Geçmiş sıfırlandığı için hemen sonraki tek kare swipe tetiklememeli
        val devamKaresi = dikdortgenKare(29, 39, 9, 21)
        assertEquals(ElHareketi.YOK, classifier.kareIsle(devamKaresi, simdiMs = 2400))
    }

    @Test
    fun testMonotonikOlmayanZigZagReddi() {
        val classifier = HareketSiniflandirici(genislik = 40, yukseklik = 30)

        val k0 = ByteArray(40 * 30) { 0 }
        classifier.kareIsle(k0, simdiMs = 2000)

        // Net deltaX >= 0.32f olsa bile son karede ters yöne dönüş (sallanma / zig-zag) reddedilmeli
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(2, 12, 9, 21), simdiMs = 2100))
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(18, 28, 9, 21), simdiMs = 2200))
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(28, 38, 9, 21), simdiMs = 2300))
        val sonuc = classifier.kareIsle(dikdortgenKare(6, 16, 9, 21), simdiMs = 2400)

        assertEquals(ElHareketi.YOK, sonuc)
    }

    @Test
    fun testCaprazHareketReddi() {
        val classifier = HareketSiniflandirici(genislik = 40, yukseklik = 30)

        val k0 = ByteArray(40 * 30) { 0 }
        classifier.kareIsle(k0, simdiMs = 2000)

        // Hem X hem Y ekseninde benzer oranda çapraz hareket (baskın eksen oranı 1.5x sağlanmıyor)
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(2, 12, 20, 30), simdiMs = 2100))
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(11, 21, 14, 24), simdiMs = 2200))
        assertEquals(ElHareketi.YOK, classifier.kareIsle(dikdortgenKare(20, 30, 7, 17), simdiMs = 2300))
        val sonuc = classifier.kareIsle(dikdortgenKare(28, 38, 0, 10), simdiMs = 2400)

        assertEquals(ElHareketi.YOK, sonuc)
    }
}
