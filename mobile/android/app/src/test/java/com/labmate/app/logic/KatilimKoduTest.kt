package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class KatilimKoduTest {

    @Test
    fun `uc parcali duz metin kodu cozer`() {
        val sonuc = KatilimKodu.parse("DenemeProjesi::1AbCdEfGh::otp12345")
        assertEquals("1AbCdEfGh" to "otp12345", sonuc)
    }

    @Test
    fun `iki parcali duz metin kodu cozer`() {
        val sonuc = KatilimKodu.parse("1AbCdEfGh::otp12345")
        assertEquals("1AbCdEfGh" to "otp12345", sonuc)
    }

    @Test
    fun `base64 uclu parcali kodu cozer`() {
        val orijinal = "DenemeProjesi::1AbCdEfGh::otp12345"
        val kod = Base64.getEncoder().encodeToString(orijinal.toByteArray())
        assertEquals("1AbCdEfGh" to "otp12345", KatilimKodu.parse(kod))
    }

    @Test
    fun `base64 ikili parcali kodu cozer`() {
        val orijinal = "1AbCdEfGh::otp12345"
        val kod = Base64.getEncoder().encodeToString(orijinal.toByteArray())
        assertEquals("1AbCdEfGh" to "otp12345", KatilimKodu.parse(kod))
    }

    @Test
    fun `padsiz base64 kodu da cozer`() {
        val orijinal = "fid::otp"
        val kod = Base64.getEncoder().encodeToString(orijinal.toByteArray()).trimEnd('=')
        assertEquals("fid" to "otp", KatilimKodu.parse(kod))
    }

    @Test
    fun `dordenciden fazla parcali kodda son iki parca alinir`() {
        assertEquals("fid1" to "otp1", KatilimKodu.parse("a::b::fid1::otp1"))
    }

    @Test
    fun `bos ve bosluklu girdiler null dondurur`() {
        assertNull(KatilimKodu.parse(""))
        assertNull(KatilimKodu.parse("   "))
        assertNull(KatilimKodu.parse(null))
        assertNull(KatilimKodu.parse("::"))
        assertNull(KatilimKodu.parse(" ::: "))
    }

    @Test
    fun `gecersiz format null dondurur`() {
        assertNull(KatilimKodu.parse("tekparca"))
        assertNull(KatilimKodu.parse("!!!gecersiz-base64***"))
    }

    @Test
    fun `fazla bosluklu kodu kirpmis cozer`() {
        val sonuc = KatilimKodu.parse("  Deneme  ::  1AbCdEfGh  ::  otp12345  ")
        assertEquals("1AbCdEfGh" to "otp12345", sonuc)
    }

    @Test
    fun `bos parcalar atlaniyor`() {
        val sonuc = KatilimKodu.parse("  :: fid123 ::  :: otp456 ")
        assertEquals("fid123" to "otp456", sonuc)
    }
}
