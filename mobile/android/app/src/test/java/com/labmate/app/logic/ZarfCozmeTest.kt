package com.labmate.app.logic

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class ZarfCozmeTest {

    private val otp = "test-otp-123"
    private val pmk = ByteArray(32) { (it * 7 + 3).toByte() }

    @Test
    fun `bilinen salt nonce ile round-trip unwrap yapar`() {
        val salt = ByteArray(16) { it.toByte() }
        val nonce = ByteArray(12) { (it * 3).toByte() }
        val envelope = ZarfCozme.sarKey(pmk, otp, salt, nonce)

        val acilmis = ZarfCozme.unwrapKey(
            envelope.get("salt").asString,
            envelope.get("nonce").asString,
            envelope.get("wrapped_pmk").asString,
            otp
        )
        assertNotNull(acilmis)
        assertArrayEquals(pmk, acilmis)
    }

    @Test
    fun `rastgele salt nonce ile round-trip unwrap yapar`() {
        val envelope = ZarfCozme.sarKey(pmk, otp, ZarfCozme.rastgeleSaltUret(), ZarfCozme.rastgeleNonceUret())
        val acilmis = ZarfCozme.unwrapKey(
            envelope.get("salt").asString,
            envelope.get("nonce").asString,
            envelope.get("wrapped_pmk").asString,
            otp
        )
        assertNotNull(acilmis)
        assertArrayEquals(pmk, acilmis)
    }

    @Test
    fun `json zarf parse edilip unwrap edilir`() {
        val envelope = ZarfCozme.sarKey(pmk, otp, ZarfCozme.rastgeleSaltUret(), ZarfCozme.rastgeleNonceUret())
        val acilmis = ZarfCozme.envolveCoz(envelope.toString(), otp)
        assertNotNull(acilmis)
        assertArrayEquals(pmk, acilmis)
    }

    @Test
    fun `yanlis otp ile unwrap null dondurur`() {
        val envelope = ZarfCozme.sarKey(pmk, otp, ZarfCozme.rastgeleSaltUret(), ZarfCozme.rastgeleNonceUret())
        val acilmis = ZarfCozme.unwrapKey(
            envelope.get("salt").asString,
            envelope.get("nonce").asString,
            envelope.get("wrapped_pmk").asString,
            "yanlis-otp"
        )
        assertNull(acilmis)
    }

    @Test
    fun `gecersiz hex null dondurur`() {
        assertNull(ZarfCozme.unwrapKey("zz", "00112233445566778899aabb", "001122", otp))
        assertNull(ZarfCozme.unwrapKey("ab", "00112233445566778899aabb", "0011", otp))
        assertNull(ZarfCozme.unwrapKey("abc", "00112233445566778899aabb", "001122", otp))
    }

    @Test
    fun `yanlis nonce uzunlugu null dondurur`() {
        assertNull(ZarfCozme.unwrapKey("00112233445566778899aabbccddeeff", "001122", "00112233445566778899", otp))
    }

    @Test
    fun `eksik veya bozuk json zarf null dondurur`() {
        assertNull(ZarfCozme.envolveCoz(null, otp))
        assertNull(ZarfCozme.envolveCoz("", otp))
        assertNull(ZarfCozme.envolveCoz("bozuk-json", otp))
        assertNull(ZarfCozme.envolveCoz("{}", otp))
        assertNull(ZarfCozme.envolveCoz("""{"salt":"aa","nonce":"bb"}""", otp))
    }

    @Test
    fun `hex donusumleri round-trip yapar`() {
        val orijinal = ByteArray(48) { it.toByte() }
        val hex = ZarfCozme.bytesToHex(orijinal)
        assertArrayEquals(orijinal, ZarfCozme.hexToBytes(hex))
        assertEquals(96, hex.length)
    }

    @Test
    fun `hexToBytes null veya bos girdide null dondurur`() {
        assertNull(ZarfCozme.hexToBytes(null))
        assertNull(ZarfCozme.hexToBytes(""))
    }
}
