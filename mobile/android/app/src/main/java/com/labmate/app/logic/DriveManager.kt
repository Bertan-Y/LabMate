package com.labmate.app.logic

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Headers.Companion.headersOf
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class DriveProjectFile(
    val id: String,
    val name: String,
    val modifiedTime: String?,
    val size: Long?,
    val parents: List<String> = emptyList(),
)

object DriveProjectFileNames {

    const val PROJECT_FILE_PREFIX = "LM_Project_"
    const val PROJECT_FILE_SUFFIX = ".json"

    fun projectIdFromFileName(fileName: String): String? {
        if (!fileName.startsWith(PROJECT_FILE_PREFIX)) return null
        if (!fileName.endsWith(PROJECT_FILE_SUFFIX)) return null
        val start = PROJECT_FILE_PREFIX.length
        val end = fileName.length - PROJECT_FILE_SUFFIX.length
        if (end < start) return null
        val pid = fileName.substring(start, end)
        return pid.ifEmpty { null }
    }
}

object DriveDizin {
    const val DIZIN_MINE_ADI = "LabMate_Mine.json"
    const val DIZIN_UYELER_ADI = "LabMate_Members.json"
    const val DIZIN_SURUM = 1
}

/**
 * Dosya güncelleme (PATCH) isteğini kurar.
 *
 * Faz 15a: `Content-Type` bilinçli olarak **yalnızca gövdeden** verilir. `Request.Builder`'a
 * elle `addHeader("Content-Type", ...)` eklenirse OkHttp yanıt yolunda isteğe ikinci bir
 * Content-Type yazabilir (ikiz header) ve Google bu isteği 400/415 ile reddedebilir.
 * Fonksiyon saf (state'siz) olduğu için birim testinden doğrudan doğrulanabilir.
 */
internal fun buildMediaPatchRequest(
    url: String,
    auth: String,
    content: ByteArray,
    mimeType: String,
): Request = Request.Builder()
    .url(url)
    .addHeader("Authorization", auth)
    .patch(content.toRequestBody(mimeType.toMediaType()))
    .build()

internal fun sanitizeDriveLiteral(value: String): String =
    value.replace(Regex("['\\\\\\\\]"), "")

internal fun buildSharedWithMeQuery(): String =
    "sharedWithMe=true and name contains 'LM_Project_' and mimeType='application/json' and trashed=false"

internal fun buildFolderProjectQuery(folderId: String): String {
    val safe = sanitizeDriveLiteral(folderId)
    val safePrefix = sanitizeDriveLiteral(DriveProjectFileNames.PROJECT_FILE_PREFIX)
    return "'$safe' in parents and name contains '$safePrefix' and mimeType='application/json' and trashed=false"
}

internal fun buildRootProjectQuery(rootFolderId: String): String {
    val safe = sanitizeDriveLiteral(rootFolderId)
    val safePrefix = sanitizeDriveLiteral(DriveProjectFileNames.PROJECT_FILE_PREFIX)
    return "'$safe' in parents and name contains '$safePrefix' and mimeType != 'application/vnd.google-apps.folder' and trashed = false"
}

internal fun buildRootSubfolderQuery(rootFolderId: String): String {
    val safe = sanitizeDriveLiteral(rootFolderId)
    return "'$safe' in parents and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
}

internal fun buildRootFolderQuery(rootFolderName: String, ownedOnly: Boolean): String {
    val safeName = sanitizeDriveLiteral(rootFolderName)
    val base = "name = '$safeName' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
    return if (ownedOnly) "$base and 'me' in owners" else base
}

internal fun buildSharedProjectQuery(folderId: String): String {
    val safe = sanitizeDriveLiteral(folderId)
    val safePrefix = sanitizeDriveLiteral(DriveProjectFileNames.PROJECT_FILE_PREFIX)
    return "'$safe' in parents and name contains '$safePrefix' and mimeType='application/json' and trashed=false"
}

internal fun buildInviteEnvelopeQuery(folderId: String): String {
    val safe = sanitizeDriveLiteral(folderId)
    return "'$safe' in parents and name contains 'invite_' and name contains '.key' and trashed=false"
}

internal fun buildDizinQuery(parentFolderId: String, dosyaAdi: String): String {
    val safeParent = sanitizeDriveLiteral(parentFolderId)
    val safeName = sanitizeDriveLiteral(dosyaAdi)
    return "'$safeParent' in parents and name='$safeName' and mimeType='application/json' and trashed=false"
}

internal fun buildSharedWithMeFoldersQuery(): String =
    "sharedWithMe=true and mimeType='application/vnd.google-apps.folder' and trashed=false"

internal fun dizinGovdesiCoz(bytes: ByteArray): JsonObject? = try {
    val kok = JsonParser.parseString(String(bytes, Charsets.UTF_8))
    if (kok != null && kok.isJsonObject) kok.asJsonObject else null
} catch (e: Exception) {
    null
}

/**
 * Dizin dict'ine girdiyi pid bazında ekler/günceller — masaüstü `dizin_girdisi_ekle` paritesi.
 *
 * Kurallar: pid zorunlu; boş değerler mevcut bilgiyi silmez; `rol` yalnızca verilmiş
 * ve farklıysa güncellenir; değişiklik olursa `guncelleme` damgası yenilenir.
 * Returns: (yeni_dizin, degisti)
 */
internal fun dizinGirdisiEkle(dizin: JsonObject, girdi: JsonObject): Pair<JsonObject, Boolean> {
    val yeni = dizin.deepCopy()
    val pid = girdi.dizinMetni("pid")
    if (pid == null) return yeni to false
    val hedefAd = girdi.dizinMetni("ad") ?: ""
    val hedefDriveId = girdi.dizinMetni("drive_id") ?: ""
    val hedefFolderId = girdi.dizinMetni("folder_id") ?: ""
    val hedefRol = girdi.dizinMetni("rol") ?: ""

    val liste = JsonArray()
    yeni.get("projeler")
        ?.takeIf { it.isJsonArray }
        ?.asJsonArray
        ?.forEach { eleman -> if (eleman.isJsonObject) liste.add(eleman.asJsonObject.deepCopy()) }
    val mevcut = liste.firstNotNullOfOrNull { eleman ->
        (eleman as? JsonObject)?.takeIf { it.dizinMetni("pid") == pid }
    }
    var degisti = false
    if (mevcut == null) {
        liste.add(
            JsonObject().apply {
                addProperty("pid", pid)
                addProperty("ad", hedefAd)
                addProperty("drive_id", hedefDriveId)
                addProperty("folder_id", hedefFolderId)
                addProperty("rol", hedefRol)
            },
        )
        degisti = true
    } else {
        val hedefler = mapOf("ad" to hedefAd, "drive_id" to hedefDriveId, "folder_id" to hedefFolderId)
        for ((alan, yeniDeger) in hedefler) {
            if (yeniDeger.isNotEmpty() && yeniDeger != mevcut.dizinMetni(alan)) {
                mevcut.addProperty(alan, yeniDeger)
                degisti = true
            }
        }
        if (hedefRol.isNotEmpty() && hedefRol != mevcut.dizinMetni("rol")) {
            mevcut.addProperty("rol", hedefRol)
            degisti = true
        }
    }
    yeni.add("projeler", liste)
    val mevcutSurum = yeni.get("surum")?.takeIf { it.isJsonPrimitive }?.asInt
    yeni.addProperty("surum", mevcutSurum ?: DriveDizin.DIZIN_SURUM)
    if (degisti) {
        yeni.addProperty("guncelleme", System.currentTimeMillis())
    }
    return yeni to degisti
}

private fun JsonObject.dizinMetni(alan: String): String? =
    get(alan)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

class DriveManager(private val context: Context) : DriveApi {

    private val rootFolderName = "LabMate_Projects"
    private val apiBase = "https://www.googleapis.com/drive/v3"
    private val uploadApiBase = "https://www.googleapis.com/upload/drive/v3"
    private val jsonMediaType = "application/json; charset=UTF-8"
    // Drive multipart upload `multipart/related` bekler; OkHttp sabitleri arasında RELATED yok.
    private val multipartRelatedMediaType = "multipart/related".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Son Drive HTTP durum kodu (Faz 15b teşhisi).
     *
     * Her [call] başlangıcında null'a çekilir, yanıt geldiğinde kod yazılır; böylece
     * "istek hiç atılmadı / token yok" (null → ağ-oturum) ile "sunucu reddetti"
     * (403, 429, ...) ayrıştırılabilir. Body/URL/token asla saklanmaz (yalnızca kod).
     * En son okuyan çağıran kazanır; senkron tek örnekli Mutex ile çalıştığı için
     * teşhis amaçlı en iyi-çaba (best effort) bir alandır.
     */
    @Volatile
    private var sonHttpKodu: Int? = null

    override fun lastHttpCode(): Int? = sonHttpKodu

    init {
        DriveAuthManager.attach(context)
    }

    fun ensureReady(): Boolean = DriveAuthManager.isAuthorized()

    fun isReady(): Boolean = ensureReady()

    override suspend fun uploadFile(
        name: String,
        content: ByteArray,
        mimeType: String,
        driveFolderId: String?
    ): String? = withContext(Dispatchers.IO) {
        try {
            val parentId = driveFolderId ?: getOrCreateRootFolder()
            if (parentId == null) return@withContext null
            sonHttpKodu = null
            // Masaüstü paritesi: mimeType METADATA'da açıkça verilmeli. Masaüstü
            // `scan_project_jsons` sorgusu `mimeType='application/json'`, alt klasör
            // taraması `mimeType='application/vnd.google-apps.folder'` ister; Drive'ın
            // otomatik tespitine bırakılırsa dosya masaüstünde görünmeyebilir.
            val metadata = JsonObject().apply {
                addProperty("name", name)
                addProperty("mimeType", mimeType)
                add("parents", JsonArray().apply { add(parentId) })
            }
            if (mimeType == FOLDER_MIME) {
                // Klasör = yalnızca metadata; medya gövdeli multipart ile klasör oluşturulamaz.
                val resp = call { auth ->
                    Request.Builder()
                        .url("$apiBase/files?fields=id&supportsAllDrives=true")
                        .addHeader("Authorization", auth)
                        .post(metadata.toString().toRequestBody(jsonMediaType.toMediaType()))
                        .build()
                } ?: return@withContext null
                return@withContext resp.use { if (it.isSuccessful) parseId(it) else null }
            }
            val body = MultipartBody.Builder("labmate-${System.currentTimeMillis()}")
                .setType(multipartRelatedMediaType)
                .addPart(metadata.toString().toRequestBody(jsonMediaType.toMediaType()))
                .addPart(content.toRequestBody(mimeType.toMediaType()))
                .build()
            val response = call { auth ->
                Request.Builder()
                    .url("$uploadApiBase/files?uploadType=multipart&fields=id&supportsAllDrives=true")
                    .addHeader("Authorization", auth)
                    .post(body)
                    .build()
            } ?: return@withContext null
            response.use {
                if (!it.isSuccessful) return@withContext null
                parseId(it) ?: findFileByName(name, parentId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun downloadFileToByteArray(driveId: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val response = call { auth -> mediaGet(driveId, auth) } ?: return@withContext null
            response.use {
                if (it.isSuccessful) boundedBytes(it.body, MAX_MEMORY_DOWNLOAD_BYTES) else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    suspend fun downloadFile(driveId: String, localFile: File): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = call { auth -> mediaGet(driveId, auth) } ?: return@withContext false
            response.use { r ->
                if (!r.isSuccessful) return@withContext false
                val body = r.body ?: return@withContext false
                copyBounded(body, localFile, MAX_FILE_DOWNLOAD_BYTES)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Dosyayı çöp kutusuna taşır (geri alınabilir). Yalnızca sahibi başarılı olur;
     * paylaşılan projelerde 403 döner → false (proje yalnızca yerelde gizlenir).
     */
    override suspend fun trashFile(driveId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = call { auth ->
                Request.Builder()
                    .url("${fileUrl(driveId)}?supportsAllDrives=true")
                    .addHeader("Authorization", auth)
                    .patch("{\"trashed\":true}".toRequestBody("application/json; charset=UTF-8".toMediaType()))
                    .build()
            } ?: return@withContext false
            response.use { it.isSuccessful }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    suspend fun deleteFile(driveId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = call { auth ->
                Request.Builder()
                    .url(fileUrl(driveId))
                    .addHeader("Authorization", auth)
                    .delete()
                    .build()
            } ?: return@withContext false
            response.use { it.isSuccessful }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    @Volatile
    private var cachedRootFolderId: String? = null

    fun clearRootFolderCache() {
        cachedRootFolderId = null
    }

    override suspend fun getOrCreateRootFolder(): String? = withContext(Dispatchers.IO) {
        cachedRootFolderId?.let { return@withContext it }
        try {
            // [HIGH-03 FIX] Sanitize input to prevent Drive Query Injection
            val sahipsiz = buildRootFolderQuery(rootFolderName, ownedOnly = false)
            val sahipli = buildRootFolderQuery(rootFolderName, ownedOnly = true)
            val ids = listFiles(sahipsiz, orderBy = "createdTime")
                ?: listFiles(sahipli, orderBy = "createdTime")
            val id = ids?.firstOrNull() ?: createFolder()
            if (id != null) {
                cachedRootFolderId = id
            }
            id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Checks if a .lock file exists for the given file in the same Drive directory.
     * Compatible with Desktop Python version (~filename.lock).
     */
    suspend fun isFileLockedOnDrive(fileName: String, parentFolderId: String?): Boolean = withContext(Dispatchers.IO) {
        try {
            val lockFileName = "~$fileName.lock"
            // [HIGH-03 FIX] Sanitize to prevent Drive Query Injection
            val safeLockName = lockFileName.replace(Regex("['\\\\\\\\]"), "")
            var query = "name = '$safeLockName' and trashed = false"
            if (parentFolderId != null) {
                val safeParent = parentFolderId.replace(Regex("['\\\\\\\\]"), "")
                query += " and '$safeParent' in parents"
            }
            listFiles(query)?.isNotEmpty() == true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Finds a file by name on Google Drive.
     */
    override suspend fun findFileByName(fileName: String, parentFolderId: String?): String? = withContext(Dispatchers.IO) {
        try {
            // [HIGH-03 FIX] Sanitize to prevent Drive Query Injection
            val safeFileName = fileName.replace(Regex("['\\\\\\\\]"), "")
            var query = "name = '$safeFileName' and trashed = false"
            if (parentFolderId != null) {
                val safeParent = parentFolderId.replace(Regex("['\\\\\\\\]"), "")
                query += " and '$safeParent' in parents"
            }
            listFiles(query, orderBy = "modifiedTime desc")?.firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun listProjectFiles(): List<DriveProjectFile>? = withContext(Dispatchers.IO) {
        try {
            val rootId = getOrCreateRootFolder() ?: return@withContext null
            val kokDosyalar = listFilesPaged(
                query = buildRootProjectQuery(rootId),
                fields = "nextPageToken,files(id,name,modifiedTime,size)",
                pageSize = 100,
                orderByModifiedDesc = true,
            ) ?: return@withContext null
            val altKlasorler = listFilesPaged(
                query = buildRootSubfolderQuery(rootId),
                fields = "nextPageToken,files(id,name)",
                pageSize = 100,
                orderByModifiedDesc = false,
            ) ?: return@withContext kokDosyalar
            val hepsi = ArrayList(kokDosyalar)
            if (altKlasorler.isNotEmpty()) {
                val klasorDosyalari = kotlinx.coroutines.coroutineScope {
                    altKlasorler.filter { it.id.isNotBlank() }.map { klasor ->
                        async {
                            listFilesPaged(
                                query = buildFolderProjectQuery(klasor.id),
                                fields = "nextPageToken,files(id,name,modifiedTime,size)",
                                pageSize = 1000,
                                orderByModifiedDesc = false,
                            ) ?: emptyList()
                        }
                    }.awaitAll()
                }
                for (icindekiler in klasorDosyalari) {
                    hepsi.addAll(icindekiler)
                }
            }
            hepsi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun listSubfolders(parentFolderId: String): List<DriveProjectFile>? =
        withContext(Dispatchers.IO) {
            try {
                val safeParent = sanitizeDriveLiteral(parentFolderId)
                if (safeParent.isEmpty()) return@withContext emptyList()
                listFilesPaged(
                    query = buildRootSubfolderQuery(safeParent),
                    fields = "nextPageToken,files(id,name)",
                    pageSize = 1000,
                    orderByModifiedDesc = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }

    override suspend fun listSharedWithMeProjectFiles(): List<DriveProjectFile>? =
        withContext(Dispatchers.IO) {
            try {
                listFilesPaged(
                    query = buildSharedWithMeQuery(),
                    fields = "nextPageToken,files(id,name,modifiedTime,parents)",
                    pageSize = 1000,
                    orderByModifiedDesc = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }

    override suspend fun getSharedProjectJson(fid: String): Pair<String, ByteArray>? =
        withContext(Dispatchers.IO) {
            try {
                val safeFid = sanitizeDriveLiteral(fid)
                if (safeFid.isEmpty()) return@withContext null
                var files = listFilesPaged(
                    query = buildSharedProjectQuery(safeFid),
                    fields = "nextPageToken,files(id,name)",
                    pageSize = 100,
                    orderByModifiedDesc = false,
                ) ?: return@withContext null
                if (files.isEmpty()) {
                    // Eski sürümün mimeType belirtmeden yüklediği LM_Project_*.json dosyaları için yedek sorgu
                    val safePrefix = sanitizeDriveLiteral(DriveProjectFileNames.PROJECT_FILE_PREFIX)
                    val fallbackQuery = "'$safeFid' in parents and name contains '$safePrefix' and mimeType != '$FOLDER_MIME' and trashed=false"
                    files = listFilesPaged(
                        query = fallbackQuery,
                        fields = "nextPageToken,files(id,name)",
                        pageSize = 100,
                        orderByModifiedDesc = false,
                    ) ?: emptyList()
                }
                val ilk = files.firstOrNull() ?: return@withContext null
                val bytes = downloadFileToByteArray(ilk.id) ?: return@withContext null
                ilk.name to driveIdEkle(bytes, ilk.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }

    override suspend fun downloadInviteEnvelope(fid: String): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                val safeFid = sanitizeDriveLiteral(fid)
                if (safeFid.isEmpty()) return@withContext null
                val files = listFilesPaged(
                    query = buildInviteEnvelopeQuery(safeFid),
                    fields = "nextPageToken,files(id,name)",
                    pageSize = 100,
                    orderByModifiedDesc = false,
                ) ?: return@withContext null
                val ilk = files.firstOrNull() ?: return@withContext null
                downloadFileToByteArray(ilk.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }

    suspend fun listAppDataFile(name: String): String? = withContext(Dispatchers.IO) {
        try {
            val safeName = sanitizeDriveLiteral(name)
            if (safeName.isEmpty()) return@withContext null
            val url = buildString {
                append(apiBase)
                append("/files?q=")
                append(encode("name = '$safeName' and trashed = false"))
                append("&spaces=appDataFolder")
                append("&fields=")
                append(encode("files(id)"))
                append("&pageSize=10")
            }
            val response = call { auth ->
                Request.Builder().url(url).addHeader("Authorization", auth).get().build()
            } ?: return@withContext null
            response.use { r ->
                if (!r.isSuccessful) return@withContext null
                val payload = boundedString(r.body, MAX_API_JSON_BYTES) ?: return@withContext null
                val files = JsonParser.parseString(payload).asJsonObject.get("files")
                if (files == null || files.isJsonNull || !files.isJsonArray) return@withContext null
                files.asJsonArray.mapNotNull { item ->
                    item.asJsonObject?.get("id")?.takeIf { !it.isJsonNull }?.asString
                }.firstOrNull()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    suspend fun downloadAppDataFile(fileId: String): ByteArray? = downloadFileToByteArray(fileId)

    suspend fun uploadAppDataFile(
        name: String,
        content: ByteArray,
        mimeType: String = "application/json",
    ): String? = withContext(Dispatchers.IO) {
        try {
            val mevcutId = listAppDataFile(name)
            if (mevcutId != null) {
                return@withContext if (updateFileContent(mevcutId, content, mimeType)) mevcutId else null
            }
            sonHttpKodu = null
            val metadata = JsonObject().apply {
                addProperty("name", name)
                add("parents", JsonArray().apply { add("appDataFolder") })
            }
            val body = MultipartBody.Builder("labmate-appdata-${System.currentTimeMillis()}")
                .setType(multipartRelatedMediaType)
                .addPart(metadata.toString().toRequestBody(jsonMediaType.toMediaType()))
                .addPart(content.toRequestBody(mimeType.toMediaType()))
                .build()
            val response = call { auth ->
                Request.Builder()
                    .url("$uploadApiBase/files?uploadType=multipart&fields=id")
                    .addHeader("Authorization", auth)
                    .post(body)
                    .build()
            } ?: return@withContext null
            response.use { if (it.isSuccessful) parseId(it) else null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun listFolderProjectFiles(folderId: String): List<DriveProjectFile>? =
        withContext(Dispatchers.IO) {
            try {
                if (folderId.isBlank()) return@withContext emptyList()
                val res = listFilesPaged(
                    query = buildFolderProjectQuery(folderId),
                    fields = "nextPageToken,files(id,name,modifiedTime,size)",
                    pageSize = 1000,
                    orderByModifiedDesc = false,
                ) ?: return@withContext null
                if (res.isNotEmpty()) return@withContext res
                val safe = sanitizeDriveLiteral(folderId)
                val safePrefix = sanitizeDriveLiteral(DriveProjectFileNames.PROJECT_FILE_PREFIX)
                listFilesPaged(
                    query = "'$safe' in parents and name contains '$safePrefix' and mimeType != '$FOLDER_MIME' and trashed=false",
                    fields = "nextPageToken,files(id,name,modifiedTime,size)",
                    pageSize = 1000,
                    orderByModifiedDesc = false,
                ) ?: res
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }

    override suspend fun listSharedWithMeFolders(): List<DriveProjectFile>? =
        withContext(Dispatchers.IO) {
            try {
                listFilesPaged(
                    query = buildSharedWithMeFoldersQuery(),
                    fields = "nextPageToken,files(id,name,modifiedTime)",
                    pageSize = 1000,
                    orderByModifiedDesc = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }

    override suspend fun dizinOku(
        dosyaAdi: String,
        parentFolderId: String?,
    ): JsonObject? = withContext(Dispatchers.IO) {
        try {
            if (dosyaAdi.isBlank()) return@withContext null
            val hedef = parentFolderId ?: getOrCreateRootFolder() ?: return@withContext null
            val files = listFilesPaged(
                query = buildDizinQuery(hedef, dosyaAdi),
                fields = "nextPageToken,files(id,name,modifiedTime)",
                pageSize = 100,
                orderByModifiedDesc = true,
            ) ?: return@withContext null
            val secili = files.firstOrNull() ?: return@withContext JsonObject()
            val bytes = downloadFileToByteArray(secili.id) ?: return@withContext null
            dizinGovdesiCoz(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun dizinYaz(
        dizin: JsonObject,
        dosyaAdi: String,
        parentFolderId: String?,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            if (dosyaAdi.isBlank()) return@withContext false
            val hedef = parentFolderId ?: getOrCreateRootFolder() ?: return@withContext false
            val icerik = dizin.toString().toByteArray(Charsets.UTF_8)
            val mevcut = findFileByName(dosyaAdi, hedef)
            if (mevcut != null) {
                updateFileContent(mevcut, icerik, "application/json")
            } else {
                uploadFile(dosyaAdi, icerik, "application/json", hedef) != null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun dizinGuncelle(
        girdi: JsonObject,
        dosyaAdi: String,
        parentFolderId: String?,
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            if (girdi.dizinMetni("pid") == null) return@withContext true
            val mevcut = dizinOku(dosyaAdi, parentFolderId) ?: return@withContext false
            val (yeni, degisti) = dizinGirdisiEkle(mevcut, girdi)
            if (!degisti) return@withContext true
            dizinYaz(yeni, dosyaAdi, parentFolderId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun listFilesPaged(
        query: String,
        fields: String,
        pageSize: Int,
        orderByModifiedDesc: Boolean,
    ): List<DriveProjectFile>? {
        val collected = ArrayList<DriveProjectFile>()
        var pageToken: String? = null
        var page = 0
        while (page < MAX_LIST_PAGES) {
            val url = buildString {
                append(apiBase)
                append("/files?q=")
                append(encode(query))
                append("&fields=")
                append(encode(fields))
                append("&pageSize=").append(pageSize)
                append("&includeItemsFromAllDrives=true")
                append("&supportsAllDrives=true")
                if (orderByModifiedDesc) append("&orderBy=").append(encode("modifiedTime desc"))
                pageToken?.let { append("&pageToken=").append(encode(it)) }
            }
            val response = call { auth ->
                Request.Builder().url(url).addHeader("Authorization", auth).get().build()
            } ?: return null
            var nextToken: String? = null
            response.use { r ->
                if (!r.isSuccessful) return null
                val payload = boundedString(r.body, MAX_API_JSON_BYTES) ?: return null
                val root = JsonParser.parseString(payload).asJsonObject
                val files = root.get("files")
                if (files != null && !files.isJsonNull && files.isJsonArray) {
                    files.asJsonArray.forEach { item ->
                        val obj = item as? JsonObject ?: return@forEach
                        val id = obj.stringOrNull("id") ?: return@forEach
                        val name = obj.stringOrNull("name") ?: return@forEach
                        collected.add(
                            DriveProjectFile(
                                id = id,
                                name = name,
                                modifiedTime = obj.stringOrNull("modifiedTime"),
                                size = obj.stringOrNull("size")?.toLongOrNull(),
                                parents = obj.stringArrayOrNull("parents"),
                            )
                        )
                    }
                }
                val token = root.get("nextPageToken")
                nextToken = if (token == null || token.isJsonNull || !token.isJsonPrimitive) {
                    null
                } else {
                    token.asString
                }
            }
            page++
            if (nextToken.isNullOrEmpty()) break
            pageToken = nextToken
        }
        return collected
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return try {
            el.asString
        } catch (e: Exception) {
            null
        }
    }

    private fun JsonObject.stringArrayOrNull(key: String): List<String> {
        val el = get(key) ?: return emptyList()
        if (el.isJsonNull || !el.isJsonArray) return emptyList()
        return el.asJsonArray.mapNotNull { item ->
            if (item.isJsonPrimitive) item.asString else null
        }
    }

    private fun driveIdEkle(bytes: ByteArray, fileId: String): ByteArray {
        return try {
            val root = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
            root.addProperty("drive_id", fileId)
            root.toString().toByteArray(Charsets.UTF_8)
        } catch (e: Exception) {
            bytes
        }
    }

    /**
     * Updates an existing file's content on Google Drive.
     */
    override suspend fun updateFileContent(driveId: String, content: ByteArray, mimeType: String): Boolean = withContext(Dispatchers.IO) {
        try {
            // [Faz 15a] Content-Type elle eklenmiyor: gövde tipi zaten medya tipini taşıyor.
            val response = call { auth ->
                buildMediaPatchRequest(
                    url = "$uploadApiBase/files/${encode(driveId)}?uploadType=media&supportsAllDrives=true",
                    auth = auth,
                    content = content,
                    mimeType = mimeType,
                )
            } ?: return@withContext false
            val ok = response.use { it.isSuccessful }
            if (ok && mimeType == "application/json") {
                // Eski sürümlerin metadata'sız yüklediği dosyalar yanlış mimeType ile
                // kalmış olabilir → masaüstü sorgusunda görünmezler. Best-effort onar.
                try {
                    val meta = JsonObject().apply { addProperty("mimeType", mimeType) }
                    call { auth ->
                        Request.Builder()
                            .url("${fileUrl(driveId)}?supportsAllDrives=true&fields=id")
                            .addHeader("Authorization", auth)
                            .patch(meta.toString().toRequestBody(jsonMediaType.toMediaType()))
                            .build()
                    }?.close()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            ok
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    suspend fun fetchAccountEmail(): String? = withContext(Dispatchers.IO) {
        try {
            val response = call { auth ->
                Request.Builder()
                    .url("$apiBase/about?fields=user(emailAddress)")
                    .addHeader("Authorization", auth)
                    .get()
                    .build()
            } ?: return@withContext null
            response.use {
                if (!it.isSuccessful) return@withContext null
                val payload = boundedString(it.body, MAX_API_JSON_BYTES) ?: return@withContext null
                JsonParser.parseString(payload).asJsonObject
                    .getAsJsonObject("user")
                    ?.get("emailAddress")
                    ?.takeIf { email -> !email.isJsonNull }
                    ?.asString
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun bearerToken(): String? {
        val access = DriveAuthManager.accessToken()
        if (access == null || DriveAuthManager.tokenExpired()) {
            if (!DriveAuthManager.refresh()) return null
            return DriveAuthManager.accessToken()?.let { "Bearer $it" }
        }
        return "Bearer $access"
    }

    private suspend fun call(block: (auth: String) -> Request): Response? {
        // İstek daha atılmadan önceki kod yanıltıcı olmasın: token yoksa null (ağ/oturum).
        sonHttpKodu = null
        var auth = bearerToken() ?: return null
        var response = executeRequest(block, auth)
        var tokenYenilendi = false
        var backoffDenemesi = 0
        while (true) {
            when {
                response.code == 401 && !tokenYenilendi -> {
                    response.close()
                    if (!DriveAuthManager.refresh()) return null
                    auth = bearerToken() ?: return null
                    tokenYenilendi = true
                    response = executeRequest(block, auth)
                }
                (response.code == 429 || response.code == 503) &&
                    backoffDenemesi < RATE_LIMIT_MAX_RETRY -> {
                    val retryAfter = response.header("Retry-After")?.toLongOrNull()
                    val delayMs = retryAfter?.times(1000)
                        ?: RATE_LIMIT_BACKOFF_MS.getOrElse(backoffDenemesi) { RATE_LIMIT_DEFAULT_BACKOFF_MS }
                    response.close()
                    delay(delayMs)
                    backoffDenemesi++
                    response = executeRequest(block, auth)
                }
                else -> return response
            }
        }
    }

    private fun executeRequest(block: (auth: String) -> Request, auth: String): Response {
        val response = client.newCall(block(auth)).execute()
        sonHttpKodu = response.code
        return response
    }

    private suspend fun listFiles(query: String, orderBy: String? = null): List<String>? {
        val url = buildString {
            append(apiBase)
            append("/files?q=")
            append(encode(query))
            append("&fields=")
            append(encode("files(id)"))
            append("&pageSize=100")
            append("&includeItemsFromAllDrives=true")
            append("&supportsAllDrives=true")
            if (orderBy != null) append("&orderBy=").append(encode(orderBy))
        }
        val response = call { auth ->
            Request.Builder().url(url).addHeader("Authorization", auth).get().build()
        } ?: return null
        return response.use { r ->
            if (!r.isSuccessful) return null
            val payload = boundedString(r.body, MAX_API_JSON_BYTES) ?: return null
            val files = JsonParser.parseString(payload).asJsonObject.get("files")
            if (files == null || files.isJsonNull) {
                emptyList()
            } else {
                files.asJsonArray.mapNotNull { item ->
                    item.asJsonObject.get("id")?.takeIf { !it.isJsonNull }?.asString
                }
            }
        }
    }

    private suspend fun createFolder(): String? {
        val metadata = JsonObject().apply {
            addProperty("name", rootFolderName)
            addProperty("mimeType", "application/vnd.google-apps.folder")
        }
        val response = call { auth ->
            Request.Builder()
                .url("$apiBase/files?fields=id")
                .addHeader("Authorization", auth)
                .post(metadata.toString().toRequestBody(jsonMediaType.toMediaType()))
                .build()
        } ?: return null
        return response.use { if (it.isSuccessful) parseId(it) else null }
    }

    override suspend fun shareFolder(
        folderId: String,
        email: String,
        role: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val temizEmail = email.trim()
        if (folderId.isBlank() || !temizEmail.contains("@")) return@withContext false
        try {
            sonHttpKodu = null
            val bodyJson = JsonObject().apply {
                addProperty("type", "user")
                addProperty("role", role)
                addProperty("emailAddress", temizEmail)
            }
            val response = call { auth ->
                Request.Builder()
                    .url("$apiBase/files/${encode(folderId)}/permissions?sendNotificationEmail=false&supportsAllDrives=true")
                    .addHeader("Authorization", auth)
                    .post(bodyJson.toString().toRequestBody(jsonMediaType.toMediaType()))
                    .build()
            } ?: return@withContext false
            response.use { it.isSuccessful }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    // ── Uzak gövde okuma sınırları ─────────────────────────────────────────────
    // Zero-Trust: uzak kaynak (Drive) asla sınırsız okunmaz. Limit aşılırsa istek
    // başarısız sayılır (fail-closed); bellek/disk dolması engellenir.

    private fun boundedString(body: ResponseBody?, maxBytes: Long): String? {
        if (body == null || body.contentLength() > maxBytes) return null
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        body.byteStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) return null
                out.write(buf, 0, n)
            }
        }
        return out.toString("UTF-8")
    }

    private fun boundedBytes(body: ResponseBody?, maxBytes: Long): ByteArray? {
        if (body == null || body.contentLength() > maxBytes) return null
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        body.byteStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) return null
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun copyBounded(body: ResponseBody, target: File, maxBytes: Long): Boolean {
        if (body.contentLength() > maxBytes) return false
        // Geçici dosyaya yaz; limit aşılırsa hedef dosyaya hiç dokunulmaz.
        val temp = File(target.parentFile, "${target.name}.part")
        try {
            var limitAsildi = false
            body.byteStream().use { input ->
                FileOutputStream(temp).use { output ->
                    val buf = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) {
                            limitAsildi = true
                            break
                        }
                        output.write(buf, 0, n)
                    }
                }
            }
            if (limitAsildi) {
                temp.delete()
                return false
            }
            if (target.exists()) target.delete()
            return if (temp.renameTo(target)) true else {
                temp.delete()
                false
            }
        } catch (e: Exception) {
            temp.delete()
            return false
        }
    }

    private fun mediaGet(driveId: String, auth: String): Request =
        Request.Builder()
            .url("$apiBase/files/${encode(driveId)}?alt=media&supportsAllDrives=true")
            .addHeader("Authorization", auth)
            .get()
            .build()

    private fun fileUrl(driveId: String): String = "$apiBase/files/${encode(driveId)}"

    private fun parseId(response: Response): String? = try {
        val payload = boundedString(response.body, MAX_API_JSON_BYTES)
        if (payload == null) null else JsonParser.parseString(payload).asJsonObject
            .get("id")
            ?.takeIf { !it.isJsonNull }
            ?.asString
    } catch (e: Exception) {
        null
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private companion object {
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        /** Drive API metin yanıtları (JSON) için üst sınır. */
        const val MAX_API_JSON_BYTES = 4L * 1024 * 1024
        /** Bellekte tutulan indirmeler (denetim/anahtar/uyarı JSON'ları) için üst sınır. */
        const val MAX_MEMORY_DOWNLOAD_BYTES = 16L * 1024 * 1024
        /** Diske yazılan proje dosyaları için üst sınır. */
        const val MAX_FILE_DOWNLOAD_BYTES = 128L * 1024 * 1024
        const val MAX_LIST_PAGES = 10
        /** 429/503 geri bekleme adımları (ms). */
        val RATE_LIMIT_BACKOFF_MS = listOf(2_000L, 5_000L, 15_000L)
        /** 429/503 için azami geri deneme sayısı. */
        const val RATE_LIMIT_MAX_RETRY = 3
        /** [RATE_LIMIT_BACKOFF_MS] tükendikten sonra uygulanacak geri bekleme (ms). */
        const val RATE_LIMIT_DEFAULT_BACKOFF_MS = 15_000L
    }
}
