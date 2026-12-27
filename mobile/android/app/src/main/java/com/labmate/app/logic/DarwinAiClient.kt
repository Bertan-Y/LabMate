package com.labmate.app.logic

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * Darwin AI (OpenAI uyumlu `/chat/completions`) istemcisi.
 *
 * Masaüstünde `latex_editor.py:432-454` gerçek bir ağa çağrı yapmaz (yerel şablon
 * döndürür) ve hiçbir API anahtarı içermez. Android'de özellik ancak kullanıcının
 * kendi https uç noktasını ve anahtarını girmesiyle etkinleşir; anahtar
 * [SecureSettingsStore] içinde tutulur, kaynak koduna gömülmez.
 */
object DarwinAiClient {

    private const val PREFS_NAME = "labmate_ai_prefs"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_MODEL = "model"
    private const val MAX_BODY_BYTES = DarwinAi.MAX_RESPONSE_CHARS.toLong() * 4

    private val store = SecureSettingsStore(PREFS_NAME)

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    fun attach(context: Context) = store.attach(context)

    fun isConfigured(): Boolean = !store.get(KEY_API_KEY).isNullOrBlank()

    fun baseUrl(): String = DarwinAi.normalizeBaseUrl(store.get(KEY_BASE_URL) ?: "") ?: DarwinAi.DEFAULT_BASE_URL

    fun model(): String = DarwinAi.modelId(store.get(KEY_MODEL) ?: DarwinAi.DEFAULT_MODEL)

    fun save(rawBaseUrl: String, rawApiKey: String, rawModel: String): Boolean {
        val key = DarwinAi.normalizeApiKey(rawApiKey) ?: return false
        val base = DarwinAi.normalizeBaseUrl(rawBaseUrl) ?: DarwinAi.DEFAULT_BASE_URL
        store.put(KEY_BASE_URL, base)
        store.put(KEY_API_KEY, key)
        store.put(KEY_MODEL, DarwinAi.modelId(rawModel))
        return true
    }

    fun clear() {
        store.remove(KEY_API_KEY)
        store.remove(KEY_BASE_URL)
        store.remove(KEY_MODEL)
    }

    suspend fun generate(kind: DarwinAi.Kind, rawInput: String): String = withContext(Dispatchers.IO) {
        val input = DarwinAi.validateInput(kind, rawInput)
        post(DarwinAi.chatBody(kind, input, model()))
    }

    suspend fun generateFromImage(imageBytes: ByteArray): String = withContext(Dispatchers.IO) {
        if (imageBytes.isEmpty()) throw DarwinAiException("Seçilen görsel boş.")
        if (imageBytes.size > DarwinAi.MAX_IMAGE_BYTES) {
            throw DarwinAiException("Görsel çok büyük (en fazla 8 MB).")
        }
        val mime = sniffMime(imageBytes)
        val base64 = Base64.getEncoder().encodeToString(imageBytes)
        post(DarwinAi.visionBody(base64, mime, model()))
    }

    private fun post(body: String): String {
        val url = DarwinAi.chatUrl(baseUrl())
        HttpGuard.requireHttps(url)
        val apiKey = store.get(KEY_API_KEY)
            ?: throw DarwinAiException("Yapay zekâ API anahtarı girilmemiş.")

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .build()

        val response = try {
            http.newCall(request).execute()
        } catch (e: Exception) {
            throw DarwinAiException(describe(e))
        }

        response.use { r ->
            val payload = try {
                HttpGuard.readBounded(r, MAX_BODY_BYTES)
            } catch (e: Exception) {
                throw DarwinAiException(describe(e))
            }
            if (r.code == 401 || r.code == 403) {
                throw DarwinAiException("Yapay zekâ API anahtarı reddedildi. Anahtarınızı kontrol edin.")
            }
            if (r.code == 404) {
                throw DarwinAiException("Yapay zekâ uç noktası bulunamadı (base URL ve model adını kontrol edin).")
            }
            if (r.code == 429) {
                throw DarwinAiException("İstek sınırına ulaşıldı. Biraz bekleyip tekrar deneyin.")
            }
            if (!r.isSuccessful) {
                throw DarwinAiException("Yapay zekâ hatası (HTTP ${r.code}).")
            }
            return DarwinAi.parseChatResponse(payload)
        }
    }

    /** PNG / JPEG / WebP imzalarından MIME türü belirler; tanınmayan türlerde hata verir. */
    private fun sniffMime(bytes: ByteArray): String {
        val isPng = bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        if (isPng) return "image/png"
        val isJpeg = bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        if (isJpeg) return "image/jpeg"
        val isWebp = bytes.size >= 12 &&
            bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte()
        if (isWebp) return "image/webp"
        throw DarwinAiException("Seçilen dosya desteklenen bir görsel biçimi değil (PNG/JPEG/WebP).")
    }

    private fun describe(error: Throwable): String = when (error) {
        is UnknownHostException -> "Yapay zekâ sunucusuna ulaşılamadı. İnternet bağlantınızı kontrol edin."
        is SocketTimeoutException -> "Yapay zekâ isteği zaman aşımına uğradı. Tekrar deneyin."
        is SSLException -> "Bağlantı güvenli değil (SSL hatası). Yalnızca https uç nokta kullanılabilir."
        is IOException -> "Yapay zekâya bağlanılamadı: ${error.message ?: "bilinmeyen hata"}"
        else -> "Yapay zekâ hatası: ${error.message ?: "bilinmeyen hata"}"
    }
}
