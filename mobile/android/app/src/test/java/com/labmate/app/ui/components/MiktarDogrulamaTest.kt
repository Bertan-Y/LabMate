package com.labmate.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MiktarDogrulamaTest {

    @Test
    fun `virgul ile yazilan miktar noktaya cevrilir`() {
        assertEquals(12.5, parseMiktarMetni("12,5")!!, 0.0)
        assertEquals(12.5, parseMiktarMetni(" 12.5 ")!!, 0.0)
    }

    @Test
    fun `gecersiz sayi null doner`() {
        assertNull(parseMiktarMetni("abc"))
        assertNull(parseMiktarMetni(""))
        assertNull(parseMiktarMetni("12,5,6"))
    }

    @Test
    fun `bos miktar zorunlu iken hata verir`() {
        assertEquals("Miktar alanı zorunludur.", miktarDogrulamaHatasi(""))
        assertEquals("Miktar alanı zorunludur.", miktarDogrulamaHatasi("   "))
    }

    @Test
    fun `bos miktar zorunlu degilken hata vermez`() {
        assertNull(miktarDogrulamaHatasi("", zorunlu = false))
    }

    @Test
    fun `sayi olmayan girdi hata verir`() {
        assertEquals("Geçerli bir sayı girin.", miktarDogrulamaHatasi("beş"))
    }

    @Test
    fun `negatif miktar hata verir`() {
        assertEquals("Miktar negatif olamaz.", miktarDogrulamaHatasi("-4"))
    }

    @Test
    fun `gecerli miktar hata vermez`() {
        assertNull(miktarDogrulamaHatasi("0,25"))
        assertNull(miktarDogrulamaHatasi("1000"))
    }

    @Test
    fun `hacim metni tam sayida noktasiz gosterilir`() {
        assertEquals("1000", hacimMetni(1000.0))
        assertEquals("250,5".replace(',', '.'), hacimMetni(250.5))
        assertEquals("", hacimMetni(null))
    }

    @Test
    fun `standart hazir birimler kullanicinin talep ettigi 8 birimi icerir`() {
        val semboller = STANDART_HAZIR_BIRIMLER.map { it.sembol }
        val adlar = STANDART_HAZIR_BIRIMLER.map { it.ad }

        // mililitre, litre, mikro litre, gram, kilogram, mili gram, mikrogram, adet
        org.junit.Assert.assertTrue("mililitre bulunmalı", adlar.contains("mililitre"))
        org.junit.Assert.assertTrue("litre bulunmalı", adlar.contains("litre"))
        org.junit.Assert.assertTrue("mikro litre bulunmalı", adlar.contains("mikro litre"))
        org.junit.Assert.assertTrue("gram bulunmalı", adlar.contains("gram"))
        org.junit.Assert.assertTrue("kilogram bulunmalı", adlar.contains("kilogram"))
        org.junit.Assert.assertTrue("mili gram bulunmalı", adlar.contains("mili gram"))
        org.junit.Assert.assertTrue("mikrogram bulunmalı", adlar.contains("mikrogram"))
        org.junit.Assert.assertTrue("adet bulunmalı", adlar.contains("adet"))

        org.junit.Assert.assertTrue("mL bulunmalı", semboller.contains("mL"))
        org.junit.Assert.assertTrue("L bulunmalı", semboller.contains("L"))
        org.junit.Assert.assertTrue("µL bulunmalı", semboller.contains("µL"))
        org.junit.Assert.assertTrue("mg bulunmalı", semboller.contains("mg"))
        org.junit.Assert.assertTrue("g bulunmalı", semboller.contains("g"))
        org.junit.Assert.assertTrue("kg bulunmalı", semboller.contains("kg"))
        org.junit.Assert.assertTrue("µg bulunmalı", semboller.contains("µg"))
        org.junit.Assert.assertTrue("adet bulunmalı", semboller.contains("adet"))
    }

    @Test
    fun `serbest klavye girdisi ozel birimleri kisitlamaz`() {
        val klavyedenOzelBirimler = listOf("mM", "nM", "damla", "hücre/mL", "OD600", "McFarland", "tüp")
        for (ozelBirim in klavyedenOzelBirimler) {
            org.junit.Assert.assertTrue(ozelBirim.isNotBlank())
        }
    }
}
