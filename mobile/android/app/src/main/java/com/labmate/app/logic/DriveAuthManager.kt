package com.labmate.app.logic

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import com.google.gson.JsonParser
import com.labmate.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

object DriveAuthManager {

    const val SCOPES = "https://www.googleapis.com/auth/drive"
    val REDIRECT_URI: String = BuildConfig.OAUTH_REDIRECT_URI
    val REDIRECT_SCHEME: String = BuildConfig.OAUTH_REDIRECT_SCHEME
    val REDIRECT_PATH: String =
        if (REDIRECT_URI.contains("://")) REDIRECT_URI.substringAfter("://").substringAfter("/", "")
        else REDIRECT_URI.substringAfter(":/")
    const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    const val REVOKE_ENDPOINT = "https://oauth2.googleapis.com/revoke"

    data class TokenPair(
        val accessToken: String,
        val refreshToken: String?,
        val expiresAt: Long,
        val scope: String?
    )

    /** Token ucundan dönen sonuç; hata metni kullanıcıya gösterilebilir Türkçe'dir. */
    private sealed class TokenResult {
        data class Success(val tokens: TokenPair) : TokenResult()
        data class Failure(val message: String) : TokenResult()
    }

    /** Geri dönüşün başarısız olduğu neden — UI/ test ayrımcılığı için. */
    enum class RedirectFailure {
        NOT_OUR_REDIRECT,
        GOOGLE_ERROR,
        STATE_MISMATCH,
        MISSING_CODE,
        MISSING_VERIFIER,
        TOKEN_EXCHANGE_FAILED
    }

    /** `handleRedirect` sonucu: hata nedeni + Türkçe mesaj birlikte taşınır. */
    sealed class RedirectResult {
        abstract val ok: Boolean
        abstract val message: String?

        object Success : RedirectResult() {
            override val ok: Boolean = true
            override val message: String? = null
        }

        data class Failure(
            val reason: RedirectFailure,
            override val message: String
        ) : RedirectResult() {
            override val ok: Boolean = false
        }
    }

    private const val PREFS_NAME = "labmate_drive_auth_prefs"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_EXPIRES_AT = "expires_at"
    private const val KEY_SCOPE = "scope"
    private const val KEY_CODE_VERIFIER = "code_verifier"
    private const val KEY_STATE = "state"
    private const val EXPIRY_SKEW_MS = 60_000L

    const val CONFIG_ERROR = "Drive kimlik bilgisi yapılandırılmamış (labmate.oauth.clientId)"
    private const val REFRESH_FAILED = "Oturum yenilenemedi, tekrar bağlanın."
    private const val NO_REFRESH_TOKEN = "Drive oturumu bulunamadı; lütfen Drive'ı yeniden bağlayın."
    private const val TOKEN_FALLBACK = "Drive ile bağlantı kurulamadı; lütfen tekrar deneyin."

    /** UI'a yansıtılabilecek OAuth hata kodu alfabesi (boşluk/nokta/URL yok). */
    private val GUVENLI_HATA_KODU = Regex("^[A-Za-z_]{1,64}$")
    /** Ham hata gövdesinden maskelenecek jeton parçaları (RFC 6749 / Google jetonları). */
    private val JETON_PARCASI = Regex(
        """(?i)(ya29\.[A-Za-z0-9._~\-]+|1//[A-Za-z0-9._~\-]+|(?:access|refresh|id)_token\s*[=:]\s*["']?[^\s"',&]+)"""
    )

    private val secureRandom = SecureRandom()
    private val refreshMutex = Mutex()
    private val _authError = MutableStateFlow<String?>(null)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val memoryStore = HashMap<String, String>()
    @Volatile private var appContext: Context? = null
    @Volatile private var encryptedPrefs: SharedPreferences? = null
    @Volatile private var prefsResolved = false

    fun attach(context: Context) {
        if (appContext != null) return
        synchronized(this) {
            if (appContext == null) {
                appContext = context.applicationContext ?: context
                prefsResolved = false
            }
        }
    }

    fun buildAuthUrl(context: Context): String {
        attach(context)
        val verifier = generateCodeVerifier()
        val state = generateState()
        writeAll(mapOf(KEY_CODE_VERIFIER to verifier, KEY_STATE to state))

        val params = linkedMapOf(
            "client_id" to BuildConfig.OAUTH_CLIENT_ID,
            "redirect_uri" to REDIRECT_URI,
            "response_type" to "code",
            "scope" to SCOPES,
            "access_type" to "offline",
            "prompt" to "consent",
            "include_granted_scopes" to "true",
            "code_challenge" to codeChallengeS256(verifier),
            "code_challenge_method" to "S256",
            "state" to state
        )
        return buildString {
            append(AUTH_ENDPOINT)
            append('?')
            params.entries.forEachIndexed { index, entry ->
                if (index > 0) append('&')
                append(encode(entry.key))
                append('=')
                append(encode(entry.value))
            }
        }
    }

    fun launchAuth(context: Context) {
        if (!isConfigured()) {
            publishAuthError(CONFIG_ERROR)
            toast(context, CONFIG_ERROR)
            return
        }
        val url = buildAuthUrl(context)
        try {
            CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: Exception) {
                toast(context, "Tarayıcı bulunamadı")
            }
        }
    }

    /** `local.properties` içindeki `labmate.oauth.clientId` dolu mu? */
    fun isConfigured(): Boolean = BuildConfig.OAUTH_CLIENT_ID.isNotBlank()

    /**
     * Verilen OAuth istemci kimliğinden Google'ın yetkili geri çağrım URI'sini üretir.
     *
     * Geçerli `PREFIX.apps.googleusercontent.com` biçiminde değilse (boş / beklenmedik
     * format) sıfır regresyon için `labmate://oauth` geri dönüşüne düşer.
     */
    fun redirectUriFor(clientId: String): String = when {
        clientId.isBlank() -> "labmate://oauth"
        !clientId.contains(".apps.googleusercontent.com") -> "labmate://oauth"
        clientId.substringBefore(".apps.googleusercontent.com").isBlank() -> "labmate://oauth"
        else -> "com.googleusercontent.apps." +
            clientId.substringBefore(".apps.googleusercontent.com") +
            ":/oauth2redirect"
    }

    private fun schemeOf(redirectUri: String): String = redirectUri.substringBefore(":")

    private fun hostOf(redirectUri: String): String =
        if (redirectUri.contains("://")) redirectUri.substringAfter("://").substringBefore("/")
        else ""

    private fun pathOf(redirectUri: String): String =
        if (redirectUri.contains("://")) redirectUri.substringAfter("://").substringAfter("/", "")
        else redirectUri.substringAfter(":/")

    /**
     * [uri] bu uygulamanın Drive geri çağrım URI'siyle (varsayılan: [REDIRECT_URI])
     * eşleşiyor mu? Şema + (varsa) host + path doğrulanır; sorgu parçaları göz ardı edilir.
     */
    fun isOurRedirect(uri: Uri, redirectUri: String = REDIRECT_URI): Boolean {
        if (uri.scheme != schemeOf(redirectUri)) return false
        val expectedHost = hostOf(redirectUri)
        val actualHost = uri.host
        if (expectedHost.isNotEmpty()) {
            if (actualHost != expectedHost) return false
        } else if (!actualHost.isNullOrEmpty()) {
            return false
        }
        val expectedPath = pathOf(redirectUri).trim('/')
        val actualPath = uri.path.orEmpty().trim('/')
        return actualPath == expectedPath
    }

    /** Kullanıcıya gösterilecek Türkçe hata metnini yayınlar (UI bunu akıştan okur). */
    fun publishAuthError(message: String) {
        _authError.value = message
    }

    fun clearAuthError() {
        _authError.value = null
    }

    /** Son yetkilendirme/oturum hatası (null = hata yok). */
    val authError: StateFlow<String?> = _authError.asStateFlow()

    /**
     * labmate://oauth geri çağrısını işler: state doğrulaması → kod → token değişimi.
     * Ağ işlemi yaptığından ana iş parçacığı dışında çağrılmalıdır.
     */
    fun handleRedirect(uri: Uri): Boolean = handleRedirectDetailed(uri).ok

    /**
     * [handleRedirect] ile aynı işi yapar ama başarısızlıkta **nedeni ve Türkçe
     * mesajı** birlikte döndürür; tüm hata yolları [authError] akışına da yazılır.
     */
    fun handleRedirectDetailed(uri: Uri): RedirectResult {
        if (!isOurRedirect(uri)) {
            return RedirectResult.Failure(
                RedirectFailure.NOT_OUR_REDIRECT,
                "Bu adres LabMate Drive geri çağrısı değil."
            )
        }
        val googleError = uri.getQueryParameter("error")
        if (!googleError.isNullOrEmpty()) {
            // Zero-Trust: geri çağrısı doğrulanmadan bekleyen PKCE oturumu
            // **silinmez** — kimliği doğrulanmamış bir kaynak (başka uygulama /
            // sayfa `labmate://oauth?error=…`) süregelen yetkilendirmeyi
            // silemesin; state eşleşiyorsa tek kullanım kuralı korunur.
            val beklenenState = read(KEY_STATE)
            if (!beklenenState.isNullOrEmpty() && uri.getQueryParameter("state") == beklenenState) {
                clearPending()
            }
            val message = turkishTokenError(googleError)
                ?: "Drive yetkilendirme hatası: ${safeErrorCode(googleError)}"
            publishAuthError(message)
            return RedirectResult.Failure(RedirectFailure.GOOGLE_ERROR, message)
        }
        val expectedState = read(KEY_STATE)
        val state = uri.getQueryParameter("state")
        val code = uri.getQueryParameter("code")
        val verifier = read(KEY_CODE_VERIFIER)
        clearPending()
        if (expectedState.isNullOrEmpty() || state != expectedState) {
            val message = "Güvenlik doğrulaması (state) uyuşmadı; lütfen yeniden deneyin."
            publishAuthError(message)
            return RedirectResult.Failure(RedirectFailure.STATE_MISMATCH, message)
        }
        if (code.isNullOrEmpty()) {
            val message = "Google'dan yetki kodu gelmedi; lütfen yeniden deneyin."
            publishAuthError(message)
            return RedirectResult.Failure(RedirectFailure.MISSING_CODE, message)
        }
        if (verifier.isNullOrEmpty()) {
            val message = "Doğrulama kodu (code_verifier) bulunamadı; oturum açmayı yeniden başlatın."
            publishAuthError(message)
            return RedirectResult.Failure(RedirectFailure.MISSING_VERIFIER, message)
        }
        val tokens = runBlocking(Dispatchers.IO) { exchangeCode(code, verifier) }
            ?: return RedirectResult.Failure(
                RedirectFailure.TOKEN_EXCHANGE_FAILED,
                _authError.value ?: TOKEN_FALLBACK
            )
        clearAuthError()
        return RedirectResult.Success
    }

    suspend fun exchangeCode(code: String, codeVerifier: String): TokenPair? {
        if (!isConfigured()) {
            publishAuthError(CONFIG_ERROR)
            return null
        }
        val body = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", REDIRECT_URI)
            .add("client_id", BuildConfig.OAUTH_CLIENT_ID)
            .add("code_verifier", codeVerifier)
            .build()
        val tokens = when (val result = postToken(body)) {
            is TokenResult.Success -> result.tokens
            is TokenResult.Failure -> {
                publishAuthError(result.message)
                return null
            }
        }
        persist(tokens)
        return tokens
    }

    suspend fun refresh(): Boolean = refreshMutex.withLock {
        val currentRefresh = read(KEY_REFRESH_TOKEN)
        if (currentRefresh == null) {
            publishAuthError(NO_REFRESH_TOKEN)
            return@withLock false
        }
        if (!isConfigured()) {
            publishAuthError(CONFIG_ERROR)
            return@withLock false
        }
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", currentRefresh)
            .add("client_id", BuildConfig.OAUTH_CLIENT_ID)
            .build()
        when (val result = postToken(body)) {
            is TokenResult.Success -> {
                persist(result.tokens)
                true
            }
            is TokenResult.Failure -> {
                publishAuthError("$REFRESH_FAILED (${result.message})")
                false
            }
        }
    }

    fun accessToken(): String? = read(KEY_ACCESS_TOKEN)

    fun tokenExpired(): Boolean {
        val expiresAt = read(KEY_EXPIRES_AT)?.toLongOrNull() ?: return true
        return System.currentTimeMillis() >= expiresAt - EXPIRY_SKEW_MS
    }

    fun isAuthorized(): Boolean {
        if (read(KEY_REFRESH_TOKEN) != null) return true
        val access = read(KEY_ACCESS_TOKEN) ?: return false
        return !tokenExpired()
    }

    /** Yerel oturumu temizler; ağ isteği YAPMAZ (birim testler bu metodu çağırır). */
    fun signOut() {
        writeAll(
            mapOf(
                KEY_ACCESS_TOKEN to null,
                KEY_REFRESH_TOKEN to null,
                KEY_EXPIRES_AT to null,
                KEY_SCOPE to null,
                KEY_CODE_VERIFIER to null,
                KEY_STATE to null
            )
        )
    }

    /**
     * [LOW-REVOKED] Google'da yetkiyi iptal edip yerel oturumu temizler.
     * Refresh token alınır (erişim token'ları zaten kısa ömürlüdür), iptal isteği
     * asenkron ve en iyi çaba olarak gönderilir; yerel çıkış her durumda tamamlanır.
     */
    fun signOutAndRevoke() {
        revokeTokenBestEffort(read(KEY_REFRESH_TOKEN))
        signOut()
    }

    private fun revokeTokenBestEffort(token: String?) {
        if (token.isNullOrBlank()) return
        try {
            val body = FormBody.Builder().add("token", token).build()
            val request = Request.Builder().url(REVOKE_ENDPOINT).post(body).build()
            httpClient.newCall(request).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    // En iyi çaba: iptal başarısız olsa da yerel çıkış tamamlanır
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    response.close()
                }
            })
        } catch (e: Exception) {
            // Ağ yoksa / istek kurulamazsa sessizce geç
        }
    }

    fun codeChallengeS256(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return base64Url(digest)
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(64)
        secureRandom.nextBytes(bytes)
        return base64Url(bytes)
    }

    private fun generateState(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return base64Url(bytes)
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /**
     * Google token ucunun hata gövdesini (`error` / `error_description`)
     * kullanıcıya gösterilebilir Türkçe mesaja çevirir.
     *
     * Bilinen kodlar [turkishTokenError] ile eşlenir; bilinmeyende HTTP kodu ve
     * ham `error` değeri (HTML gövde asla ham yansıtılmaz) döner.
     */
    fun translateTokenError(httpCode: Int, body: String): String {
        val trimmed = body.trim()
        val looksHtml = trimmed.startsWith("<") || trimmed.contains("<html", ignoreCase = true)
        var code: String? = null
        var desc: String? = null
        if (!looksHtml && trimmed.startsWith("{")) {
            try {
                val json = JsonParser.parseString(trimmed).asJsonObject
                code = json.string("error")
                desc = json.string("error_description")
            } catch (e: Exception) {
                // gövde JSON değil → ham olarak ele alınır
            }
        }
        turkishTokenError(code)?.let { return it }
        val ham = when {
            !code.isNullOrEmpty() -> code
            looksHtml -> "HTML yanıt gövdesi"
            // JSON olmayan gövdeler (proxy/CDN hata sayfaları) olası jeton
            // parçaları içerebilir → maskelenmeden UI'a/geçmişe yazılmaz.
            else -> redactSecrets(trimmed.take(200))
        }
        val ek = if (desc.isNullOrBlank()) "" else " (${redactSecrets(desc.take(200))})"
        return "Drive yetkilendirme hatası (HTTP $httpCode): $ham$ek"
    }

    /**
     * Tanımlanmayan OAuth `error` değerinin UI'a yansıtılabilir özeti.
     *
     * Geri çağrısı URI'si herhangi bir uygulama/sayfa tarafından
     * `labmate://oauth?error=…` ile doldurulabilir; boşluksuz, noktasız
     * OAuth kod alfabesi dışına çıkan değerler (URL, cümle, satır sonu)
     * **yansıtılır** → hile/sahte mesaj enjeksiyonu engellenir.
     */
    private fun safeErrorCode(error: String): String =
        if (GUVENLI_HATA_KODU.matches(error)) error else "tanımlanmayan hata"

    private fun redactSecrets(metin: String): String = JETON_PARCASI.replace(metin, "[jeton gizlendi]")

    /** Bilinen Google OAuth hata kodlarının Türkçe karşılığı (bilinmeyende null). */
    fun turkishTokenError(errorCode: String?): String? = when (errorCode) {
        "invalid_client" ->
            "Google istemci kimliği geçersiz veya iptal edilmiş (labmate.oauth.clientId)."
        "redirect_uri_mismatch" ->
            "Google Cloud Console'da bu uygulama için $REDIRECT_URI yönlendirme URI'si kayıtlı değil."
        "invalid_grant" ->
            "Yetki kodu süresi dolmuş veya iptal edilmiş; lütfen Drive'ı yeniden bağlayın."
        "unauthorized_client" ->
            "Bu istemci bu yetkilendirme türü için izinli değil."
        "access_denied" ->
            "Erişim reddedildi; Google izin ekranında izin vermediniz."
        "invalid_request" ->
            "İstek eksik veya hatalı; lütfen tekrar deneyin."
        "invalid_scope" ->
            "İstenen izin kapsamı (scope) geçersiz."
        else -> null
    }

    private fun postToken(body: FormBody): TokenResult {
        return try {
            val request = Request.Builder().url(TOKEN_ENDPOINT).post(body).build()
            httpClient.newCall(request).execute().use { response ->
                val payload = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    return@use TokenResult.Failure(translateTokenError(response.code, payload))
                }
                if (payload.isBlank()) {
                    return@use TokenResult.Failure("Drive token yanıtı boş (HTTP ${response.code}).")
                }
                val json = try {
                    JsonParser.parseString(payload).asJsonObject
                } catch (e: Exception) {
                    return@use TokenResult.Failure(translateTokenError(response.code, payload))
                }
                val access = json.string("access_token")
                    ?: return@use TokenResult.Failure(translateTokenError(response.code, payload))
                val refresh = json.string("refresh_token") ?: read(KEY_REFRESH_TOKEN)
                val expiresIn = json.get("expires_in")?.takeIf { !it.isJsonNull }?.asLong ?: 3600L
                val scope = json.string("scope") ?: SCOPES
                TokenResult.Success(
                    TokenPair(access, refresh, System.currentTimeMillis() + expiresIn * 1000L, scope)
                )
            }
        } catch (e: Exception) {
            TokenResult.Failure("Drive ile bağlantı kurulamadı: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun com.google.gson.JsonObject.string(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull }?.asString

    private fun persist(tokens: TokenPair) {
        writeAll(
            mapOf(
                KEY_ACCESS_TOKEN to tokens.accessToken,
                KEY_REFRESH_TOKEN to tokens.refreshToken,
                KEY_EXPIRES_AT to tokens.expiresAt.toString(),
                KEY_SCOPE to tokens.scope
            )
        )
    }

    private fun clearPending() {
        writeAll(mapOf(KEY_CODE_VERIFIER to null, KEY_STATE to null))
    }

    private fun toast(context: Context, message: String) {
        try {
            Toast.makeText(context.applicationContext ?: context, message, Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            // bildirim gösterilemiyorsa sessiz geç
        }
    }

    private fun prefs(): SharedPreferences? {
        val ctx = appContext ?: return null
        if (!prefsResolved) {
            synchronized(this) {
                if (!prefsResolved) {
                    encryptedPrefs = try {
                        MasterKeyManager.openPrefs(ctx, PREFS_NAME)
                    } catch (e: Exception) {
                        null
                    }
                    prefsResolved = true
                }
            }
        }
        return encryptedPrefs
    }

    private fun read(key: String): String? {
        val p = prefs()
        if (p != null) return p.getString(key, null)
        return synchronized(memoryStore) { memoryStore[key] }
    }

    private fun writeAll(entries: Map<String, String?>) {
        synchronized(memoryStore) {
            entries.forEach { (key, value) ->
                if (value == null) memoryStore.remove(key) else memoryStore[key] = value
            }
        }
        val p = prefs() ?: return
        val editor = p.edit()
        entries.forEach { (key, value) ->
            if (value == null) editor.remove(key) else editor.putString(key, value)
        }
        editor.commit()
    }
}
