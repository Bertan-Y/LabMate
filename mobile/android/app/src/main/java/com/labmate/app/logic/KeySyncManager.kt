package com.labmate.app.logic

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class KeySyncManager(context: Context) {
    /**
     * Son bulut senkron denemesinin Türkçe hata açıklaması; başarılı işlemde null.
     * UI (SettingsScreen) bu alanı Toast'ta göstererek "Hata" belirsizliğini giderir.
     */
    @Volatile
    var sonHataMesaji: String? = null

    private val masterKey by lazy {
        try {
            MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .setRequestStrongBoxBacked(true)
                .build()
        } catch (e: Exception) {
            MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
        }
    }

    private val sharedPreferences by lazy {
        EncryptedSharedPreferences.create(
            context,
            "labmate_keys",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun savePMK(projectId: String, pmk: String) {
        sharedPreferences.edit().putString(projectId, pmk).apply()
    }

    fun getPMK(projectId: String): String? {
        return sharedPreferences.getString(projectId, null)
    }

    /**
     * Kayıtlı PMK dizgesini (64-haneli hex veya Base64) 32 baytlık ham anahtara çözer.
     * Masaüstü `keys_sync.json` ve `katilimKoduIleKatil` hex kaydettiği, eski Android
     * kayıtları ise Base64 olabildiği için her iki biçimi de güvenli şekilde destekler.
     */
    fun getPMKBytes(projectId: String): ByteArray? = decodePmkBytes(getPMK(projectId))

    fun getAllLocalKeys(): Map<String, String> {
        val keys = mutableMapOf<String, String>()
        sharedPreferences.all.forEach { (key, value) ->
            if (value is String) {
                keys[key] = value
            }
        }
        return keys
    }

    suspend fun uploadKeysToCloud(driveManager: DriveManager): Boolean {
        sonHataMesaji = null
        return try {
            if (!driveManager.isReady()) {
                sonHataMesaji = "Drive bağlantısı yok — önce Google Drive'a bağlanın"
                return false
            }
            val jsonStr = keysJsonUret(getAllLocalKeys())
            val yuklendi = driveManager.uploadAppDataFile(KEYS_SYNC_FILE, jsonStr.toByteArray(Charsets.UTF_8)) != null
            if (!yuklendi) sonHataMesaji = "İstek başarısız (ağ/izin)"
            yuklendi
        } catch (e: Exception) {
            e.printStackTrace()
            sonHataMesaji = "İstek başarısız (ağ/izin)"
            false
        }
    }

    suspend fun downloadKeysFromCloud(driveManager: DriveManager): Boolean {
        sonHataMesaji = null
        return try {
            if (!driveManager.isReady()) {
                sonHataMesaji = "Drive bağlantısı yok — önce Google Drive'a bağlanın"
                return false
            }
            val fileId = driveManager.listAppDataFile(KEYS_SYNC_FILE)
            if (fileId == null) {
                sonHataMesaji = "Bulutta keys_sync.json bulunamadı — önce 'Anahtarları Buluta Yükle' yapın"
                return false
            }
            val bytes = driveManager.downloadAppDataFile(fileId)
            if (bytes == null) {
                sonHataMesaji = "İstek başarısız (ağ/izin)"
                return false
            }
            val keysMap = keysJsonCoz(String(bytes, Charsets.UTF_8))
            for ((pid, pmkHex) in keysMap) {
                savePMK(pid, pmkHex)
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            sonHataMesaji = "İstek başarısız (ağ/izin)"
            false
        }
    }

    companion object {
        const val KEYS_SYNC_FILE = "keys_sync.json"

        fun keysJsonUret(localKeys: Map<String, String>): String =
            Gson().toJson(localKeys)

        fun keysJsonCoz(json: String): Map<String, String> {
            val type = object : TypeToken<Map<String, String>>() {}.type
            return try {
                Gson().fromJson<Map<String, String>>(json, type) ?: emptyMap()
            } catch (e: Exception) {
                emptyMap()
            }
        }

        fun decodePmkBytes(stored: String?): ByteArray? {
            val trimmed = stored?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            ZarfCozme.hexToBytes(trimmed)?.takeIf { it.size == 32 }?.let { return it }
            return try {
                android.util.Base64.decode(trimmed, android.util.Base64.NO_WRAP).takeIf { it.size == 32 }
            } catch (_: Exception) {
                null
            }
        }
    }
}
