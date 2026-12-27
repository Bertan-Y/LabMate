package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Random

class OrnekKodUreticiTest {

    private val kisaDeseni = Regex("[A-Z0-9]{4}")
    private val uzunDeseni = Regex("[A-Z0-9]{6}")

    @Test
    fun `dort haneli harf rakam karisik kod uretir`() {
        val kod = OrnekKodUretici.uret(emptySet())
        assertEquals(OrnekKodUretici.KISA_UZUNLUK, kod.length)
        assertTrue("kod harf+rakam karakterlerinden oluşmalı: $kod", kisaDeseni.matches(kod))
    }

    @Test
    fun `her kod en az bir harf ve bir rakam icerer`() {
        repeat(300) {
            val kod = OrnekKodUretici.uret(emptySet())
            assertTrue("harf yok: $kod", kod.any { it.isLetter() })
            assertTrue("rakam yok: $kod", kod.any { it.isDigit() })
        }
    }

    @Test
    fun `ozel karakter uretilmez`() {
        repeat(200) {
            val kod = OrnekKodUretici.uret(emptySet())
            assertTrue("özel karakter: $kod", kod.all { it in 'A'..'Z' || it in '0'..'9' })
        }
    }

    @Test
    fun `ayni tohum ayni kodu uretir`() {
        assertEquals(
            OrnekKodUretici.uret(emptySet(), Random(42)),
            OrnekKodUretici.uret(emptySet(), Random(42))
        )
    }

    @Test
    fun `cakisan kod yeniden uretilir`() {
        val ilk = OrnekKodUretici.uret(emptySet(), Random(7))
        val ikinci = OrnekKodUretici.uret(setOf(ilk), Random(7))

        assertNotEquals("çakışan kod tekrar üretilemez", ilk, ikinci)
        assertTrue(kisaDeseni.matches(ikinci))
    }

    @Test
    fun `cakisma buyuk harf kirpma ile karsilanir`() {
        val ilk = OrnekKodUretici.uret(emptySet(), Random(7))
        val ikinci = OrnekKodUretici.uret(setOf("  ${ilk.lowercase()}  "), Random(7))

        assertNotEquals(ilk, ikinci)
    }

    @Test
    fun `dort hane butcesi tukenerse alti haneye gecer`() {
        val kod = OrnekKodUretici.uret(emptySet(), Random(1), kisaDeneme = 0)

        assertEquals(OrnekKodUretici.UZUN_UZUNLUK, kod.length)
        assertTrue("6 hane bekleniyordu: $kod", uzunDeseni.matches(kod))
        assertTrue(kod.any { it.isLetter() })
        assertTrue(kod.any { it.isDigit() })
    }

    @Test
    fun `alti hanede de benzersizlik korunur`() {
        val ilk = OrnekKodUretici.uret(emptySet(), Random(11), kisaDeneme = 0)
        val ikinci = OrnekKodUretici.uret(setOf(ilk), Random(11), kisaDeneme = 0)

        assertEquals(6, ilk.length)
        assertNotEquals(ilk, ikinci)
        assertTrue("6 haneli kod bekleniyordu: $ikinci", uzunDeseni.matches(ikinci))
    }

    @Test
    fun `butceler tukendiginde hata firlatir`() {
        try {
            OrnekKodUretici.uret(emptySet(), Random(3), kisaDeneme = 0, uzunDeneme = 0)
            fail("butçe yokken üretim hatası fırlatmalı")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("kod uzayi dolu"))
        }
    }

    @Test
    fun `uretilen kodlar set ile benzersiz kalir`() {
        val uretilen = LinkedHashSet<String>()
        repeat(500) {
            val kod = OrnekKodUretici.uret(uretilen)
            assertTrue("tekrar eden kod: $kod", uretilen.add(kod))
        }
        assertEquals(500, uretilen.size)
    }

    @Test
    fun `eski smp kodlari cakisma kumesinde kalir`() {
        val kod = OrnekKodUretici.uret(setOf("SMP-8F1C-0000", ""), Random(5))
        assertTrue(kisaDeseni.matches(kod))
    }

    @Test
    fun `yeni ornek varsayilan kisa kod alir`() {
        val ornek = com.labmate.app.data.SampleMaster(description = "Yeni kayıt")
        assertTrue("kısa kod bekleniyordu: ${ornek.sampleCode}", kisaDeseni.matches(ornek.sampleCode))
    }
}
