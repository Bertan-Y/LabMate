package com.labmate.app.logic

import android.content.Context
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

class ZoteroException(val userMessage: String) : Exception(userMessage)

/**
 * Zotero **Web API** istemcisi (`https://api.zotero.org`).
 *
 * Masaüstü `zotero_connector.py` yerel Better BibTeX connector'unu
 * (`http://127.0.0.1:23119`) kullanır; Android cihazında Zotero çalışmadığı ve
 * cleartext HTTP yasak olduğu için https Web API'ye çevrilmiştir.
 * Kullanıcı API anahtarı [SecureSettingsStore] içinde tutulur, kaynağa gömülmez.
 */
object ZoteroClient {

    const val API_BASE = "https://api.zotero.org"
    private const val PREFS_NAME = "labmate_zotero_prefs"
    private const val KEY_API = "api_key"
    private const val KEY_USER = "user_id"
    private const val KEY_HEADER = "Zotero-Api-Key"
    private const val MAX_LIST_BYTES = 1_048_576L

    private val store = SecureSettingsStore(PREFS_NAME)

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    fun attach(context: Context) = store.attach(context)

    fun isConfigured(): Boolean =
        !store.get(KEY_API).isNullOrBlank() && !store.get(KEY_USER).isNullOrBlank()

    fun hasApiKey(): Boolean = !store.get(KEY_API).isNullOrBlank()

    fun clear() {
        store.remove(KEY_API)
        store.remove(KEY_USER)
    }

    /**
     * Anahtarı `/keys/current` üzerinden doğrular, kullanıcı kimliğini çıkarıp kaydeder.
     * Geçersiz anahtarda hiçbir şey yazmaz ve `false` döner.
     */
    suspend fun validateAndStore(rawApiKey: String): Boolean = withContext(Dispatchers.IO) {
        val trimmed = rawApiKey.trim()
        if (trimmed.isEmpty() || trimmed.length > 256 || trimmed.any { it.isWhitespace() }) {
            return@withContext false
        }
        val apiKey = trimmed
        val payload = try {
            get("$API_BASE/keys/current", apiKey)
        } catch (e: Exception) {
            return@withContext false
        }
        val userId = try {
            JsonParser.parseString(payload).asJsonObject
                .get("userID")
                ?.takeIf { !it.isJsonNull }
                ?.asString
        } catch (e: Exception) {
            null
        }
        if (userId.isNullOrBlank() || !userId.all { it.isDigit() }) return@withContext false
        store.put(KEY_API, apiKey)
        store.put(KEY_USER, userId)
        true
    }

    suspend fun search(query: String): List<ZoteroItem> = withContext(Dispatchers.IO) {
        val normalized = ZoteroCite.normalizeQuery(query)
        if (normalized.isEmpty()) return@withContext emptyList()
        val url = buildString {
            append(API_BASE)
            append("/users/")
            append(user())
            append("/items?q=")
            append(enc(normalized))
            append("&qmode=titleCreatorYear&limit=")
            append(ZoteroCite.MAX_ITEMS)
            append("&format=json")
        }
        ZoteroCite.parseItems(get(url, key()))
    }

    suspend fun collections(): List<ZoteroCollection> = withContext(Dispatchers.IO) {
        val url = "$API_BASE/users/${user()}/collections?limit=${ZoteroCite.MAX_COLLECTIONS}&format=json"
        ZoteroCite.parseCollections(get(url, key()))
    }

    suspend fun collectionItems(collectionKey: String): List<ZoteroItem> = withContext(Dispatchers.IO) {
        val ck = collectionKey.trim()
        if (!ZoteroCite.isSafeItemKey(ck)) throw ZoteroException("Geçersiz derleme kimliği.")
        val url = "$API_BASE/users/${user()}/collections/$ck/items?limit=${ZoteroCite.MAX_ITEMS}&format=json"
        ZoteroCite.parseItems(get(url, key()))
    }

    /** Seçili öğelerin Better BibTeX yerine Web API üzerinden bibtex dışa aktarımı. */
    suspend fun fetchBibtex(itemKeys: List<String>): String? = withContext(Dispatchers.IO) {
        val clean = itemKeys.map { it.trim() }.filter { ZoteroCite.isSafeItemKey(it) }.distinct()
        if (clean.isEmpty()) return@withContext null
        val url = "$API_BASE/users/${user()}/items?itemKey=${clean.joinToString(",")}&format=bibtex"
        get(url, key()).trim().ifEmpty { null }
    }

    private fun key(): String = store.get(KEY_API)
        ?: throw ZoteroException("Zotero API anahtarı girilmemiş. Ayarlardan anahtarınızı ekleyin.")

    private fun user(): String = store.get(KEY_USER)
        ?: throw ZoteroException("Zotero kullanıcı kimliği bulunamadı. Anahtarı yeniden doğrulayın.")

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun get(url: String, apiKey: String): String {
        HttpGuard.requireHttps(url)
        val request = Request.Builder()
            .url(url)
            .addHeader(KEY_HEADER, apiKey)
            .addHeader("Zotero-API-Version", "3")
            .addHeader("Accept", "application/json")
            .get()
            .build()

        val response = try {
            http.newCall(request).execute()
        } catch (e: Exception) {
            throw ZoteroException(describe(e))
        }

        response.use { r ->
            when {
                r.code == 401 || r.code == 403 ->
                    throw ZoteroException("Zotero API anahtarı reddedildi. Anahtarınızın kütüphane erişim yetkisini kontrol edin.")
                r.code == 404 ->
                    throw ZoteroException("Zotero kütüphanesi bulunamadı. Kullanıcı kimliği hatalı olabilir.")
                !r.isSuccessful ->
                    throw ZoteroException("Zotero hatası (HTTP ${r.code}).")
            }
            return try {
                HttpGuard.readBounded(r, MAX_LIST_BYTES)
            } catch (e: Exception) {
                throw ZoteroException(describe(e))
            }
        }
    }

    private fun describe(error: Throwable): String = when (error) {
        is UnknownHostException -> "Zotero sunucusuna ulaşılamadı. İnternet bağlantınızı kontrol edin."
        is SocketTimeoutException -> "Zotero zaman aşımına uğradı. Tekrar deneyin."
        is SSLException -> "Zotero bağlantısı güvenli değil (SSL hatası)."
        is IOException -> "Zotero'ya bağlanılamadı: ${error.message ?: "bilinmeyen hata"}"
        else -> "Zotero hatası: ${error.message ?: "bilinmeyen hata"}"
    }
}
