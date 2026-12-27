package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HesapMotoruTest {

    @Test
    fun testSeyreltme_V1Hesaplama() {
        // C1 = 1 M, C2 = 100 mM (0.1 M), V2 = 50 mL -> V1 = (0.1 * 50) / 1 = 5 mL
        val sonuc = HesapMotoru.hesaplaSeyreltme(
            c1 = 1.0, c1Birim = HesapMotoru.DerisimBirimi.M,
            v1 = null, v1Birim = HesapMotoru.HacimBirimi.ML,
            c2 = 100.0, c2Birim = HesapMotoru.DerisimBirimi.MM,
            v2 = 50.0, v2Birim = HesapMotoru.HacimBirimi.ML
        )

        assertEquals(5.0, sonuc.v1, 0.001)
        assertEquals(45.0, sonuc.cozenHacim, 0.001) // 50 - 5 = 45 mL çözücü
    }

    @Test
    fun testSeyreltme_C2Hesaplama() {
        // C1 = 5 M, V1 = 2 mL, V2 = 10 mL -> C2 = (5 * 2) / 10 = 1 M
        val sonuc = HesapMotoru.hesaplaSeyreltme(
            c1 = 5.0, c1Birim = HesapMotoru.DerisimBirimi.M,
            v1 = 2.0, v1Birim = HesapMotoru.HacimBirimi.ML,
            c2 = null, c2Birim = HesapMotoru.DerisimBirimi.M,
            v2 = 10.0, v2Birim = HesapMotoru.HacimBirimi.ML
        )

        assertEquals(1.0, sonuc.c2, 0.001)
    }

    @Test
    fun testMasterMix() {
        // 10 reaksiyon, %10 overage -> 11 efektif reaksiyon
        // Tek rxn = 20 µL. Bileşenler: Buffer = 4 µL, Primer = 1 µL, dNTP = 1 µL (toplam 6 µL)
        // Su = 20 - 6 = 14 µL
        val bilesenler = listOf(
            HesapMotoru.MasterMixBilesen(ad = "5X Buffer", birimHacimUl = 4.0),
            HesapMotoru.MasterMixBilesen(ad = "Primer F+R", birimHacimUl = 1.0),
            HesapMotoru.MasterMixBilesen(ad = "dNTP (10 mM)", birimHacimUl = 1.0)
        )

        val sonuc = HesapMotoru.hesaplaMasterMix(
            reaksiyonSayisi = 10,
            overageYuzde = 10.0,
            hedefTekReaksiyonHacmiUl = 20.0,
            bilesenler = bilesenler
        )

        assertEquals(11.0, sonuc.efektifReaksiyon, 0.001)
        assertEquals(14.0, sonuc.suHacmiUl, 0.001) // 1 rxn su
        assertEquals(154.0, sonuc.toplamSuHacmiUl, 0.001) // 14 * 11 = 154 µL su
        assertEquals(220.0, sonuc.toplamBatchHacmiUl, 0.001) // 20 * 11 = 220 µL
    }

    @Test
    fun testKutleHesaplama() {
        // 500 mL (0.5 L) 0.5 M NaCl (MW = 58.44 g/mol)
        // m = 0.5 * 0.5 * 58.44 = 14.61 g
        val kutle = HesapMotoru.hesaplaKutle(
            molariteM = 0.5,
            hacimMl = 500.0,
            molekulAgirligi = 58.44
        )

        assertEquals(14.61, kutle, 0.01)
    }
}
