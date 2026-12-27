package com.labmate.app.logic

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** Drive revizyon kaydı — `git log` satırının bulut karşılığı. */
data class DriveRevision(
    val id: String,
    val modifiedTime: String,
    val author: String,
    val size: String
)

/**
 * Drive revizyon JSON'unu ayrıştırır.
 *
 * Saf ve bağımsızdır: hiçbir Android/HTTP sınıfına dokunmadığı için unit test edilebilir.
 */
object DriveRevisionParser {

    fun parse(payload: String): List<DriveRevision> {
        val root = try {
            JsonParser.parseString(payload)
        } catch (e: Exception) {
            return emptyList()
        }
        if (!root.isJsonObject) return emptyList()
        val revisions = root.asJsonObject.get("revisions")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: return emptyList()
        return revisions.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.string("id") ?: return@mapNotNull null
            if (!SAFE_ID.matches(id)) return@mapNotNull null
            DriveRevision(
                id = id,
                modifiedTime = (obj.string("modifiedTime") ?: "").take(19).replace('T', ' '),
                author = obj.string("lastModifyingUserName")?.trim()?.ifEmpty { null } ?: "Bilinmeyen",
                size = obj.string("size") ?: ""
            )
        }
    }

    private val SAFE_ID = Regex("^[A-Za-z0-9_\\-]{1,128}$")

    private fun JsonObject.string(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull) return null
        return try {
            el.asString
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Google Drive dosya revizyonlarını okur.
 *
 * Masaüstü `git_manager.py` yerel `git log`/`git diff` kullanır; Android proje
 * dosyaları bir git deposu olmadığından (ve cihazda `git` binary'si bulunmadığından)
 * doğal karşılık Drive revizyon geçmişi olur. `DriveManager` sınıfına **ekleme
 * yapılmaz**; yalnızca mevcut `DriveAuthManager` oturumu kullanılır.
 */
object DriveRevisionClient {

    private const val API = "https://www.googleapis.com/drive/v3"
    private const val MAX_LIST_BYTES = 512 * 1024L
    private const val MAX_CONTENT_BYTES = 1_048_576L

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    class DriveRevisionException(val userMessage: String) : Exception(userMessage)

    suspend fun listRevisions(driveId: String): List<DriveRevision> = withContext(Dispatchers.IO) {
        val id = requireSafeId(driveId, "Drive dosya kimliği")
        val url = "$API/files/$id/revisions?pageSize=50" +
            "&fields=" + enc("revisions(id,modifiedTime,lastModifyingUserName,size)")
        DriveRevisionParser.parse(call(url))
    }

    /** Revizyonun metin içeriğini indirir (iki sütunlu fark için). */
    suspend fun revisionContent(driveId: String, revisionId: String): String = withContext(Dispatchers.IO) {
        val id = requireSafeId(driveId, "Drive dosya kimliği")
        val rev = requireSafeId(revisionId, "Revizyon kimliği")
        val url = "$API/files/$id/revisions/$rev?alt=media"
        call(url, maxBytes = MAX_CONTENT_BYTES)
    }

    private fun requireSafeId(value: String, label: String): String {
        val trimmed = value.trim()
        if (!Regex("^[A-Za-z0-9_\\-]{1,128}$").matches(trimmed)) {
            throw DriveRevisionException("Geçersiz $label.")
        }
        return trimmed
    }

    private fun enc(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private suspend fun call(url: String, maxBytes: Long = MAX_LIST_BYTES): String {
        HttpGuard.requireHttps(url)
        var response = execute(url, accessToken())
        if (response.code == 401) {
            response.close()
            if (!DriveAuthManager.refresh()) {
                throw DriveRevisionException("Google Drive oturumu yenilenemedi. Lütfen Drive'a yeniden giriş yapın.")
            }
            response = execute(url, accessToken())
        }
        response.use { r ->
            if (r.code == 401 || r.code == 403) {
                throw DriveRevisionException("Drive erişimi reddedildi. Lütfen Drive'a giriş yapın.")
            }
            if (r.code == 404) {
                throw DriveRevisionException("Bu dosya için Drive üzerinde revizyon bulunamadı.")
            }
            if (!r.isSuccessful) {
                throw DriveRevisionException("Drive hatası (HTTP ${r.code}).")
            }
            return try {
                HttpGuard.readBounded(r, maxBytes)
            } catch (e: Exception) {
                throw DriveRevisionException(describe(e))
            }
        }
    }

    private suspend fun accessToken(): String {
        val access = DriveAuthManager.accessToken()
        if (access == null || DriveAuthManager.tokenExpired()) {
            if (!DriveAuthManager.refresh()) {
                throw DriveRevisionException("Google Drive oturumu yok. Lütfen Drive'a giriş yapın.")
            }
            return DriveAuthManager.accessToken()
                ?: throw DriveRevisionException("Google Drive erişim jetonu alınamadı.")
        }
        return access
    }

    private fun execute(url: String, token: String): okhttp3.Response {
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .get()
            .build()
        return try {
            http.newCall(request).execute()
        } catch (e: Exception) {
            throw DriveRevisionException(describe(e))
        }
    }

    private fun describe(error: Throwable): String = when (error) {
        is UnknownHostException -> "Google Drive sunucusuna ulaşılamadı. İnternet bağlantınızı kontrol edin."
        is SocketTimeoutException -> "Drive isteği zaman aşımına uğradı. Tekrar deneyin."
        is SSLException -> "Drive bağlantısı güvenli değil (SSL hatası)."
        is IOException -> "Drive'a bağlanılamadı: ${error.message ?: "bilinmeyen hata"}"
        else -> "Drive hatası: ${error.message ?: "bilinmeyen hata"}"
    }
}
