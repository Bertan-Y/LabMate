package com.labmate.app.logic

import android.content.Context
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder

/**
 * Drive oturumunun **agsiz** kilidi: PKCE challenge uretimi, state saklama,
 * token anahtar adlari ve oturum durum mantigi.
 *
 * Bu dosya gercek bir ag cagrisi yapmaz; `handleRedirect` / `exchangeCode`
 * yolu bilerek test edilmez (token ucu `oauth2.googleapis.com`'a gider).
 */
class DriveAuthSessionTest {

    private val prefsName = "labmate_drive_auth_prefs"

    @Before
    fun setUp() {
        DriveAuthManager.signOut()
        DriveAuthManager.clearAuthError()
    }

    @After
    fun tearDown() {
        DriveAuthManager.signOut()
        DriveAuthManager.clearAuthError()
    }

    // ── Reflection yardimcilari (private const / memoryStore) ───────────────

    private fun constString(name: String): String {
        val field = DriveAuthManager::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(null) as String
    }

    private fun memoryStore(): MutableMap<String, String> {
        val field = DriveAuthManager::class.java.getDeclaredField("memoryStore")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return field.get(DriveAuthManager) as MutableMap<String, String>
    }

    private fun authUrl(): String = DriveAuthManager.buildAuthUrl(mockk<Context>(relaxed = true))

    private fun params(url: String): Map<String, String> =
        url.substringAfter('?').split('&').associate { pair ->
            val parts = pair.split('=', limit = 2)
            URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts.getOrElse(1) { "" }, "UTF-8")
        }

    // ── Token saklama anahtarlari ───────────────────────────────────────────

    @Test
    fun `prefs adi ve token anahtarlari masaustu sozlesmesine kilitlidir`() {
        assertEquals(prefsName, constString("PREFS_NAME"))
        assertEquals("access_token", constString("KEY_ACCESS_TOKEN"))
        assertEquals("refresh_token", constString("KEY_REFRESH_TOKEN"))
        assertEquals("expires_at", constString("KEY_EXPIRES_AT"))
        assertEquals("scope", constString("KEY_SCOPE"))
        assertEquals("code_verifier", constString("KEY_CODE_VERIFIER"))
        assertEquals("state", constString("KEY_STATE"))
    }

    @Test
    fun `redirect uri sabiti custom scheme labmate oauth olmali`() {
        assertEquals(
            DriveAuthManager.redirectUriFor(com.labmate.app.BuildConfig.OAUTH_CLIENT_ID),
            DriveAuthManager.REDIRECT_URI
        )
        assertEquals(
            DriveAuthManager.redirectUriFor(com.labmate.app.BuildConfig.OAUTH_CLIENT_ID),
            com.labmate.app.BuildConfig.OAUTH_REDIRECT_URI
        )
        if (com.labmate.app.BuildConfig.OAUTH_CLIENT_ID.isBlank()) {
            assertEquals("labmate://oauth", DriveAuthManager.REDIRECT_URI)
        }
    }

    // ── Redirect URI türetme ve geri çağrısı doğrulama ────────────────────────

    private fun uriFor(scheme: String, host: String?, path: String, query: String? = null): Uri {
        val uri = mockk<Uri>()
        every { uri.scheme } returns scheme
        every { uri.host } returns host
        every { uri.path } returns path
        every { uri.query } returns query
        return uri
    }

    @Test
    fun `isOurRedirect labmate oauth geri cagrisi icin true doner`() {
        assertTrue(
            DriveAuthManager.isOurRedirect(
                uriFor("labmate", "oauth", "", "code=x"),
                "labmate://oauth"
            )
        )
        assertTrue(
            DriveAuthManager.isOurRedirect(
                uriFor("com.googleusercontent.apps.1", null, "/oauth2redirect", "code=x"),
                "com.googleusercontent.apps.1:/oauth2redirect"
            )
        )
        assertTrue(DriveAuthManager.isOurRedirect(sahteGeriDonus("code=x")))
        assertTrue(
            DriveAuthManager.isOurRedirect(sahteGeriDonus("code=x"), DriveAuthManager.REDIRECT_URI)
        )
        assertFalse(
            DriveAuthManager.isOurRedirect(uriFor("labmate", "oauth", "", "code=x"), "https://x/y")
        )
        assertFalse(
            DriveAuthManager.isOurRedirect(
                uriFor("labmate", "oauth", "", "code=x"),
                DriveAuthManager.redirectUriFor("1-abc.apps.googleusercontent.com")
            )
        )
    }

    @Test
    fun `isOurRedirect ters client id semasi icin true doner`() {
        val redirect = DriveAuthManager.redirectUriFor("123-abc.apps.googleusercontent.com")

        assertTrue(
            DriveAuthManager.isOurRedirect(
                uriFor("com.googleusercontent.apps.123-abc", null, "/oauth2redirect", "code=x"),
                redirect
            )
        )
    }

    @Test
    fun `isOurRedirect yanlis sema icin false doner`() {
        assertFalse(DriveAuthManager.isOurRedirect(uriFor("https", "labmate.app", "")))
        assertFalse(
            DriveAuthManager.isOurRedirect(
                uriFor("com.googleusercontent.apps.123-abc", null, "/oauth2redirect")
            )
        )
    }

    @Test
    fun `isOurRedirect yanlis path icin false doner`() {
        assertFalse(DriveAuthManager.isOurRedirect(uriFor("labmate", "oauth", "/yanlis")))
        assertFalse(DriveAuthManager.isOurRedirect(uriFor("labmate", "yanlis", "")))
        assertFalse(
            DriveAuthManager.isOurRedirect(
                uriFor("com.googleusercontent.apps.123-abc", null, "/yanlis"),
                DriveAuthManager.redirectUriFor("123-abc.apps.googleusercontent.com")
            )
        )
    }

    @Test
    fun `redirectUriFor gecerli client id ile ters uri uretir`() {
        assertEquals(
            "com.googleusercontent.apps.123-xyz:/oauth2redirect",
            DriveAuthManager.redirectUriFor("123-xyz.apps.googleusercontent.com")
        )
        assertEquals(
            "com.googleusercontent.apps.123-abc:/oauth2redirect",
            DriveAuthManager.redirectUriFor("123-abc.apps.googleusercontent.com")
        )
    }

    @Test
    fun `redirectUriFor bos veya bozuk client id fallback uretir`() {
        assertEquals("labmate://oauth", DriveAuthManager.redirectUriFor(""))
        assertEquals("labmate://oauth", DriveAuthManager.redirectUriFor("bozuk"))
        assertEquals("labmate://oauth", DriveAuthManager.redirectUriFor("123-xyz.apps.google"))
        assertEquals(
            "labmate://oauth",
            DriveAuthManager.redirectUriFor(".apps.googleusercontent.com")
        )
    }

    // ── PKCE ────────────────────────────────────────────────────────────────

    @Test
    fun `code challenge s256 ayni verifier icin deterministiktir`() {
        val verifier = "dGVzdF92ZXJpZmllcl9mb3JfcGtjZV9jaGFsbGVuZ2U"
        assertEquals(
            DriveAuthManager.codeChallengeS256(verifier),
            DriveAuthManager.codeChallengeS256(verifier)
        )
    }

    @Test
    fun `farkli verifier farkli challenge uretir`() {
        val a = DriveAuthManager.codeChallengeS256("birinci-verifier-ayn")
        val b = DriveAuthManager.codeChallengeS256("ikinci-verifier-ayn")
        assertNotEquals(a, b)
    }

    @Test
    fun `auth url deki challenge sakli verifier ile birebir eslesir`() {
        val p = params(authUrl())
        val stored = memoryStore()[constString("KEY_CODE_VERIFIER")]

        assertNotNullMessage(stored, "buildAuthUrl code_verifier saklamali")
        assertEquals(
            DriveAuthManager.codeChallengeS256(stored!!),
            p["code_challenge"]
        )
        assertEquals("S256", p["code_challenge_method"])
    }

    @Test
    fun `iki auth url uretiminde verifier ve state yenilenir`() {
        val ilk = params(authUrl())
        val ikinci = params(authUrl())

        assertNotEquals(ilk["code_challenge"], ikinci["code_challenge"])
        assertNotEquals(ilk["state"], ikinci["state"])
        assertEquals(
            DriveAuthManager.codeChallengeS256(memoryStore().getValue(constString("KEY_CODE_VERIFIER"))),
            ikinci["code_challenge"]
        )
    }

    @Test
    fun `auth url state i sakli state ile aynidir`() {
        val p = params(authUrl())
        assertEquals(memoryStore()[constString("KEY_STATE")], p["state"])
    }

    @Test
    fun `challenge ve state url guvenli alfabede kalinir`() {
        val p = params(authUrl())

        assertTrue(p.getValue("code_challenge").matches(Regex("^[A-Za-z0-9_-]{43}$")))
        assertTrue(p.getValue("state").matches(Regex("^[A-Za-z0-9_-]{43}$")))
    }

    // ── Oturum durumu ───────────────────────────────────────────────────────

    @Test
    fun `bos depoda oturum kapali ve token suresi dolmus sayilir`() {
        assertNull(DriveAuthManager.accessToken())
        assertTrue(DriveAuthManager.tokenExpired())
        assertFalse(DriveAuthManager.isAuthorized())
    }

    @Test
    fun `gelecekte biten access token ile oturum acik sayilir`() {
        memoryStore().apply {
            put("access_token", "at-gelecek")
            put("expires_at", (System.currentTimeMillis() + 300_000L).toString())
        }

        assertEquals("at-gelecek", DriveAuthManager.accessToken())
        assertFalse(DriveAuthManager.tokenExpired())
        assertTrue(DriveAuthManager.isAuthorized())
    }

    @Test
    fun `gecmis bitis tarihi token i suresi dolmus yapar`() {
        memoryStore().apply {
            put("access_token", "at-eski")
            put("expires_at", (System.currentTimeMillis() - 60_000L).toString())
        }

        assertTrue(DriveAuthManager.tokenExpired())
        assertFalse(DriveAuthManager.isAuthorized())
    }

    @Test
    fun `bitisine bir dakikadan az kalan token skew nedeniyle dolmus sayilir`() {
        // EXPIRY_SKEW_MS = 60_000: 30 sn kalan token bile yenilenmeli
        memoryStore().put("expires_at", (System.currentTimeMillis() + 30_000L).toString())
        assertTrue(DriveAuthManager.tokenExpired())

        memoryStore().put("expires_at", (System.currentTimeMillis() + 300_000L).toString())
        assertFalse(DriveAuthManager.tokenExpired())
    }

    @Test
    fun `yalnizca refresh token varken oturum acik sayilir`() {
        memoryStore().put("refresh_token", "rt-1")

        // expires_at yok -> tokenExpired true; yine de refresh ile yenilenebilir
        // oldugu icin oturum aciktir (isAuthorized refresh token'i yeterli sayar)
        assertTrue(DriveAuthManager.tokenExpired())
        assertTrue(DriveAuthManager.isAuthorized())
    }

    @Test
    fun `bozuk expires_at degeri dolmus sayilir`() {
        memoryStore().apply {
            put("access_token", "at")
            put("expires_at", "not-a-number")
        }

        assertTrue(DriveAuthManager.tokenExpired())
        assertFalse(DriveAuthManager.isAuthorized())
    }

    @Test
    fun `signOut auth url sirdan sonra tum bekleyen ve token kayitlarini siler`() {
        authUrl()
        assertTrue(memoryStore().containsKey(constString("KEY_CODE_VERIFIER")))
        assertTrue(memoryStore().containsKey(constString("KEY_STATE")))

        memoryStore().put("access_token", "at")
        memoryStore().put("refresh_token", "rt")

        DriveAuthManager.signOut()

        assertTrue(memoryStore().isEmpty())
        assertNull(DriveAuthManager.accessToken())
        assertFalse(DriveAuthManager.isAuthorized())
    }

    // ── 9a: geri dönüş hata nedenleri (ağ çağrısı YAPMAZ) ─────────────────────

    /** [DriveAuthManager.REDIRECT_URI] biçiminden üretilen sahte geri çağrım Uri'si. */
    private fun sahteGeriDonus(query: String): Uri {
        val redirect = DriveAuthManager.REDIRECT_URI
        val scheme = redirect.substringBefore(":")
        val host: String? =
            if (redirect.contains("://")) redirect.substringAfter("://").substringBefore("/") else null
        val path: String = when {
            redirect.contains("://") -> redirect.substringAfter("://").substringAfter("/", "")
            redirect.substringAfter(":/").isEmpty() -> ""
            else -> "/" + redirect.substringAfter(":/")
        }
        val uri = mockk<Uri>()
        every { uri.scheme } returns scheme
        every { uri.host } returns host
        every { uri.path } returns path
        every { uri.query } returns query
        every { uri.getQueryParameter(any()) } answers { sorguHaritasi(query)[firstArg()] }
        return uri
    }

    private fun sorguHaritasi(query: String): Map<String, String> =
        query.split('&').filter { it.isNotEmpty() }.associate { pair ->
            val parts = pair.split('=', limit = 2)
            URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts.getOrElse(1) { "" }, "UTF-8")
        }

    private fun oauthUri(params: Map<String, String>): Uri =
        sahteGeriDonus(params.entries.joinToString("&") { "${it.key}=${it.value}" })

    private fun baskaAdresUri(): Uri {
        val uri = mockk<Uri>()
        every { uri.scheme } returns "https"
        every { uri.host } returns "labmate.app"
        every { uri.path } returns ""
        return uri
    }

    private fun freshState(): String {
        authUrl()
        return memoryStore().getValue(constString("KEY_STATE"))
    }

    private fun failure(uri: Uri): DriveAuthManager.RedirectResult.Failure {
        val result = DriveAuthManager.handleRedirectDetailed(uri)
        assertFalse(result.ok)
        return result as DriveAuthManager.RedirectResult.Failure
    }

    @Test
    fun `google error parametresi google_error nedeniyle turkce mesaj doner`() {
        val hata = failure(oauthUri(mapOf("error" to "access_denied")))

        assertEquals(DriveAuthManager.RedirectFailure.GOOGLE_ERROR, hata.reason)
        assertTrue(hata.message, hata.message.contains("reddedildi"))
        assertEquals(hata.message, DriveAuthManager.authError.value)
    }

    @Test
    fun `state uyusmazliginda state_mismatch nedeni doner`() {
        authUrl()

        val hata = failure(oauthUri(mapOf("state" to "yanlis-state", "code" to "kod")))

        assertEquals(DriveAuthManager.RedirectFailure.STATE_MISMATCH, hata.reason)
        assertTrue(hata.message, hata.message.contains("state"))
    }

    @Test
    fun `code yokken missing_code nedeni doner`() {
        val dogruState = freshState()

        val hata = failure(oauthUri(mapOf("state" to dogruState)))

        assertEquals(DriveAuthManager.RedirectFailure.MISSING_CODE, hata.reason)
        assertTrue(hata.message, hata.message.contains("yetki kodu"))
    }

    @Test
    fun `code verifier yokken missing_verifier nedeni doner`() {
        val dogruState = freshState()
        memoryStore().remove(constString("KEY_CODE_VERIFIER"))

        val hata = failure(oauthUri(mapOf("state" to dogruState, "code" to "yetki-kodu")))

        assertEquals(DriveAuthManager.RedirectFailure.MISSING_VERIFIER, hata.reason)
        assertTrue(hata.message, hata.message.contains("code_verifier"))
    }

    @Test
    fun `uc farkli hata nedeni uc farkli turkce mesaj uretir`() {
        val google = failure(oauthUri(mapOf("error" to "invalid_grant")))
        val stateHata = failure(oauthUri(mapOf("state" to "yanlis", "code" to "k")))
        val dogruState = freshState()
        val codeHata = failure(oauthUri(mapOf("state" to dogruState)))

        assertEquals(DriveAuthManager.RedirectFailure.GOOGLE_ERROR, google.reason)
        assertEquals(DriveAuthManager.RedirectFailure.STATE_MISMATCH, stateHata.reason)
        assertEquals(DriveAuthManager.RedirectFailure.MISSING_CODE, codeHata.reason)
        assertEquals(3, setOf(google.message, stateHata.message, codeHata.message).size)
    }

    @Test
    fun `bizim olmayan adreste hata akisi sade kalir`() {
        DriveAuthManager.clearAuthError()

        val result = DriveAuthManager.handleRedirectDetailed(baskaAdresUri())

        assertFalse(result.ok)
        val hata = result as DriveAuthManager.RedirectResult.Failure
        assertEquals(DriveAuthManager.RedirectFailure.NOT_OUR_REDIRECT, hata.reason)
        assertNull(DriveAuthManager.authError.value)
    }

    @Test
    fun `handleRedirect boolean sarici ayni basarisiz sonucu doner`() {
        assertFalse(DriveAuthManager.handleRedirect(oauthUri(mapOf("error" to "access_denied"))))
        assertFalse(DriveAuthManager.handleRedirect(baskaAdresUri()))
    }

    @Test
    fun `authError akisi yayimlanir ve temizlenir`() {
        assertNull(DriveAuthManager.authError.value)

        DriveAuthManager.publishAuthError("Özel hata metni")
        assertEquals("Özel hata metni", DriveAuthManager.authError.value)

        DriveAuthManager.clearAuthError()
        assertNull(DriveAuthManager.authError.value)
    }

    private fun assertNotNullMessage(value: String?, message: String) {
        org.junit.Assert.assertNotNull(message, value)
    }

    // ── Faz 12a: doğrulanmamış geri çağrısı girdisi ──────────────────────────

    @Test
    fun `bilinmeyen error degeri ham olarak ui a yansitilmaz`() {
        // Herhangi bir uygulama/sayfa `labmate://oauth?error=…` gönderebilir:
        // boşluk/URL içeren metin snackbar'a **yazılmaz** (sahte mesaj enjeksiyonu).
        val hata = failure(oauthUri(mapOf("error" to "siteye giris yapin https://evil.example")))

        assertEquals(DriveAuthManager.RedirectFailure.GOOGLE_ERROR, hata.reason)
        assertFalse(hata.message.contains("evil.example"))
        assertTrue(hata.message, hata.message.contains("tanımlanmayan hata"))
    }

    @Test
    fun `yanlis state ile gelen hata bekleyen pkce oturumunu silmez`() {
        val beklenenState = freshState()

        val hata = failure(oauthUri(mapOf("error" to "access_denied", "state" to "saldırgan-state")))

        assertEquals(DriveAuthManager.RedirectFailure.GOOGLE_ERROR, hata.reason)
        assertEquals(
            "state eşleşmeyen hata bekleyen oturumu silememeli",
            beklenenState,
            memoryStore()[constString("KEY_STATE")]
        )
        assertTrue(
            "code_verifier korunmalı",
            memoryStore().containsKey(constString("KEY_CODE_VERIFIER"))
        )
    }

    @Test
    fun `dogru state ile gelen hata bekleyen oturumu temizler`() {
        val beklenenState = freshState()

        val hata = failure(oauthUri(mapOf("error" to "access_denied", "state" to beklenenState)))

        assertEquals(DriveAuthManager.RedirectFailure.GOOGLE_ERROR, hata.reason)
        assertNull(memoryStore()[constString("KEY_STATE")])
        assertFalse(memoryStore().containsKey(constString("KEY_CODE_VERIFIER")))
    }
}
