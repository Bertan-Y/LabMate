package com.labmate.app.logic

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/**
 * Faz 12b — `HttpGuard` güvenlik testleri (saf JVM, gerçek ağ yok).
 *
 * - `requireHttps`: `ZoteroClient` / `DarwinAiClient` / `DriveRevisionClient`
 *   çağrı noktaları https dışındaki tüm şemaları buradan reddeder.
 * - `readBounded`: bozuk/kötü niyetli uç noktaların devasa gövdelerle bellek
 *   taşımasını (DoS) engelleyen bayt sınırı.
 */
class HttpGuardTest {

    private fun yanit(govde: String): Response =
        Response.Builder()
            .request(Request.Builder().url("https://example.com/api").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(govde.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    private fun govdesizYanit(): Response =
        Response.Builder()
            .request(Request.Builder().url("https://example.com/api").build())
            .protocol(Protocol.HTTP_1_1)
            .code(204)
            .message("No Content")
            .build()

    // ── requireHttps ────────────────────────────────────────────────────────

    @Test
    fun `requireHttps https semasini kabul eder buyuk harf de olur`() {
        HttpGuard.requireHttps("https://api.zotero.org/users/0/items")
        HttpGuard.requireHttps("HTTPS://API.EXAMPLE.COM/v1")
    }

    @Test
    fun `requireHttps https disindaki semalari reddeder`() {
        val reddedilenler = listOf(
            "http://api.zotero.org/items",
            "ftp://example.com/dosya",
            "ws://example.com/socket",
            "file:///etc/passwd"
        )
        for (url in reddedilenler) {
            try {
                HttpGuard.requireHttps(url)
                fail("Reddedilmesi gereken şema geçti: $url")
            } catch (e: IOException) {
                assertTrue("Mesaj: ${e.message}", e.message.orEmpty().contains("yalnızca https"))
            }
        }
    }

    // ── readBounded ─────────────────────────────────────────────────────────

    @Test
    fun `readBounded sinir icindeki govdeyi oldugu gibi okur`() {
        assertEquals("""{"ok":true}""", HttpGuard.readBounded(yanit("""{"ok":true}"""), 1024))
        assertEquals("", HttpGuard.readBounded(yanit(""), 1024))
    }

    @Test
    fun `readBounded siniri asan govdeyi IOException ile reddeder`() {
        val dev = "a".repeat(2000)
        try {
            HttpGuard.readBounded(yanit(dev), 1000)
            fail("Sınırı aşan gövde okunmamalı")
        } catch (e: IOException) {
            assertTrue("Mesaj: ${e.message}", e.message.orEmpty().contains("sınırı aşıldı"))
        }
    }

    @Test
    fun `readBounded govdesiz yanita IOException firlatir`() {
        try {
            HttpGuard.readBounded(govdesizYanit(), 16)
            fail("Gövdesiz yanıt IOException fırlatmalı")
        } catch (e: IOException) {
            assertEquals("Boş yanıt gövdesi", e.message)
        }
    }

    @Test
    fun `readBounded tam sinir degerinde hata vermez`() {
        // Sınır = 10 bayt, gövde tam 10 bayt → aşım yok, okunur.
        assertEquals("0123456789", HttpGuard.readBounded(yanit("0123456789"), 10))
    }
}
