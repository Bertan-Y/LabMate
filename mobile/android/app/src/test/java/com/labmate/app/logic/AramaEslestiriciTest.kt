package com.labmate.app.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AramaEslestiriciTest {

    @Test
    fun testTurAdiSubstringVeEpitetiBulma() {
        // "coli" yazınca "Escherichia coli" çıkmalı
        assertTrue(AramaEslestirici.eslesiyorMu("Escherichia coli", "coli"))
        assertTrue(AramaEslestirici.eslesiyorMu("Escherichia coli ATCC 25922", "coli"))
        assertTrue(AramaEslestirici.eslesiyorMu("Escherichia coli", "esch"))
        // Kelime sırası ters olsa bile bulmalı
        assertTrue(AramaEslestirici.eslesiyorMu("Escherichia coli", "coli esch"))
        // Kelimenin ortasından harf grubu
        assertTrue(AramaEslestirici.eslesiyorMu("Staphylococcus aureus", "phylococc"))
    }

    @Test
    fun testTurkceKarakterVeBuyukKucukHarfBagimsizligi() {
        // İ/ı, I/i durumları
        assertTrue(AramaEslestirici.eslesiyorMu("Ispanak Ekstresi", "ıspanak"))
        assertTrue(AramaEslestirici.eslesiyorMu("ispanak", "ISPANAK"))
        assertTrue(AramaEslestirici.eslesiyorMu("İzopropil Alkol", "izopropil"))
        assertTrue(AramaEslestirici.eslesiyorMu("izopropil", "İZOPROPİL"))
        assertTrue(AramaEslestirici.eslesiyorMu("Çözelti Hazırlama", "cozelti"))
        assertTrue(AramaEslestirici.eslesiyorMu("Sodyum Klorür", "klorur"))
    }

    @Test
    fun testMikroSembolu() {
        // µL veya uL araması
        assertTrue(AramaEslestirici.eslesiyorMu("10 µM Tris-HCl", "10 uM"))
        assertTrue(AramaEslestirici.eslesiyorMu("10 uM Tris-HCl", "10 µM"))
    }

    @Test
    fun testCokluHedefAramasi() {
        val hedefler = listOf("Escherichia coli", "Tüp No: 42", "Soğuk dolap raf 2")
        assertTrue(AramaEslestirici.eslesiyorMuCoklu(hedefler, "coli 42"))
        assertTrue(AramaEslestirici.eslesiyorMuCoklu(hedefler, "raf soguk"))
        assertFalse(AramaEslestirici.eslesiyorMuCoklu(hedefler, "coli 99"))
    }

    @Test
    fun testBosVeGecersizSorgular() {
        assertTrue(AramaEslestirici.eslesiyorMu("Herhangi bir metin", ""))
        assertTrue(AramaEslestirici.eslesiyorMu("Herhangi bir metin", null))
        assertFalse(AramaEslestirici.eslesiyorMu("", "arama"))
        assertFalse(AramaEslestirici.eslesiyorMu(null, "arama"))
    }
}
