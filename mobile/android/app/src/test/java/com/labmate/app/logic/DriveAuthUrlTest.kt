package com.labmate.app.logic

import android.content.Context
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class DriveAuthUrlTest {

    private fun authUrl(): String = DriveAuthManager.buildAuthUrl(mockk<Context>(relaxed = true))

    private fun params(url: String): Map<String, String> =
        url.substringAfter('?').split('&').associate { pair ->
            val parts = pair.split('=', limit = 2)
            URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts.getOrElse(1) { "" }, "UTF-8")
        }

    @Test
    fun `auth url oauth2 endpoint ve zorunlu parametreleri tasir`() {
        val url = authUrl()
        val p = params(url)

        assertTrue(url.startsWith("${DriveAuthManager.AUTH_ENDPOINT}?"))
        assertEquals("code", p["response_type"])
        assertEquals(DriveAuthManager.REDIRECT_URI, p["redirect_uri"])
        assertEquals(DriveAuthManager.SCOPES, p["scope"])
        assertEquals("offline", p["access_type"])
        assertEquals("consent", p["prompt"])
        assertEquals("true", p["include_granted_scopes"])
        assertTrue(p.containsKey("client_id"))
    }

    @Test
    fun `scope tam drive kapsami ve url encode edilmis`() {
        val url = authUrl()
        val p = params(url)

        assertEquals("https://www.googleapis.com/auth/drive", p["scope"])
        assertEquals(DriveAuthManager.REDIRECT_URI, p["redirect_uri"])
        assertTrue(url.contains("scope=https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fdrive"))
        assertTrue(
            url.contains("redirect_uri=" + java.net.URLEncoder.encode(DriveAuthManager.REDIRECT_URI, "UTF-8").replace("+", "%20"))
        )
        assertTrue(!url.contains("scope=https://"))
        assertTrue(!url.contains("auth%2Fdrive.file"))
    }

    @Test
    fun `pkce s256 challenge rfc 7636 ornek dogruluguna sahip`() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expected = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"

        assertEquals(expected, DriveAuthManager.codeChallengeS256(verifier))
    }

    @Test
    fun `code challenge base64url ve padding icermez`() {
        val p = params(authUrl())
        val challenge = p.getValue("code_challenge")

        assertEquals("S256", p["code_challenge_method"])
        assertEquals(43, challenge.length)
        assertTrue(challenge.matches(Regex("^[A-Za-z0-9_-]{43}$")))
        assertTrue(!challenge.contains("=") && !challenge.contains("+") && !challenge.contains("/"))
    }

    @Test
    fun `state her cagrida benzersiz ve url guvenli`() {
        val first = params(authUrl()).getValue("state")
        val second = params(authUrl()).getValue("state")

        assertNotEquals(first, second)
        assertTrue(first.length >= 32)
        assertTrue(first.matches(Regex("^[A-Za-z0-9_-]+$")))
    }

    // ── 9a: Google hata gövdesi → Türkçe mesaj ────────────────────────────────

    @Test
    fun `bilinen google hata kodlari turkce mesaja cevrilir`() {
        val beklenen = mapOf(
            "invalid_client" to "labmate.oauth.clientId",
            "redirect_uri_mismatch" to DriveAuthManager.REDIRECT_URI,
            "invalid_grant" to "yeniden bağlayın",
            "unauthorized_client" to "izinli değil",
            "access_denied" to "reddedildi",
            "invalid_request" to "eksik veya hatalı",
            "invalid_scope" to "scope"
        )
        for ((kod, ipucu) in beklenen) {
            val mesaj = DriveAuthManager.turkishTokenError(kod)
            org.junit.Assert.assertNotNull("[$kod] için mesaj üretilmeli", mesaj)
            assertTrue("[$kod] mesajı '$ipucu' içermeli: $mesaj", mesaj!!.contains(ipucu))
        }
        org.junit.Assert.assertNull(DriveAuthManager.turkishTokenError("unknown_code"))
        org.junit.Assert.assertNull(DriveAuthManager.turkishTokenError(null))
    }

    @Test
    fun `translateTokenError bilinen kodu birebir turkce mesaja cevirir`() {
        val govde = """{"error":"redirect_uri_mismatch","error_description":"Mismatch"}"""
        assertEquals(
            DriveAuthManager.turkishTokenError("redirect_uri_mismatch"),
            DriveAuthManager.translateTokenError(400, govde)
        )
    }

    @Test
    fun `bilinmeyen hata http kodu ve ham error degerini tasir`() {
        val mesaj = DriveAuthManager.translateTokenError(400, """{"error":"weird_error"}""")

        assertTrue(mesaj, mesaj.contains("HTTP 400"))
        assertTrue(mesaj, mesaj.contains("weird_error"))
    }

    @Test
    fun `html hata govdesi ham olarak yansitilmaz`() {
        val mesaj = DriveAuthManager.translateTokenError(
            502,
            "<html><body><h1>502 Bad Gateway</h1></body></html>"
        )

        assertTrue(mesaj, mesaj.contains("HTTP 502"))
        assertTrue(mesaj, mesaj.contains("HTML yanıt gövdesi"))
        assertFalse(mesaj.contains("<html>"))
        assertFalse(mesaj.contains("<h1>"))
    }

    @Test
    fun `bilinmeyen kodda error_description de sinirli uzunlukta eklenir`() {
        val uzun = "a".repeat(500)
        val mesaj = DriveAuthManager.translateTokenError(
            401,
            """{"error":"mystery","error_description":"$uzun"}"""
        )

        assertTrue(mesaj.contains("mystery"))
        assertTrue("Açıklama 200 karakterle sınırlı olmalı", mesaj.length < 400)
    }

    @Test
    fun `client id bosken launchAuth url acmaz ve turkce config mesaji yayimlar`() {
        org.junit.Assume.assumeFalse(
            "client id yapılandırılmışsa bu test atlanır",
            DriveAuthManager.isConfigured()
        )
        DriveAuthManager.clearAuthError()

        DriveAuthManager.launchAuth(mockk<Context>(relaxed = true))

        assertEquals(DriveAuthManager.CONFIG_ERROR, DriveAuthManager.authError.value)
        DriveAuthManager.clearAuthError()
    }

    // ── Faz 12a: ham gövdede jeton maskeleme ─────────────────────────────────

    @Test
    fun `json olmayan govdede google jetonu maskelenir`() {
        val mesaj = DriveAuthManager.translateTokenError(
            500,
            "upstream error token=ya29.a0AfB_byDemoAccessToken1234567890 tamamlandı"
        )

        assertFalse("ya29. jetonu ham yansıtılmamalı", mesaj.contains("ya29."))
        assertTrue(mesaj, mesaj.contains("[jeton gizlendi]"))
        assertTrue(mesaj, mesaj.contains("HTTP 500"))
    }

    @Test
    fun `json olmayan govdede access_token degeri maskelenir`() {
        val mesaj = DriveAuthManager.translateTokenError(
            502,
            "invalid request: access_token=SECRETVALUE123 & retry"
        )

        assertFalse(mesaj, mesaj.contains("SECRETVALUE123"))
        assertTrue(mesaj, mesaj.contains("[jeton gizlendi]"))
    }
}
