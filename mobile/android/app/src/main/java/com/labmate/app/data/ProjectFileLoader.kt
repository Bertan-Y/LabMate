package com.labmate.app.data

import android.content.Context
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import javax.crypto.AEADBadTagException

/**
 * Loads project JSON from disk with encrypted-first, plaintext-fallback semantics.
 * Never deletes or mutates source files.
 */
internal class ProjectFileLoader(
    private val context: Context,
    private val gson: Gson,
    private val masterKey: MasterKey
) {
    data class LoadResult(
        val project: Project,
        val readAsPlaintext: Boolean,
        val needsMigration: Boolean = false
    )

    /**
     * [password] verilirse oturum parolası **yerine** yalnızca bu deneme için
     * kullanılır (kilit ekranı "parola ile yeniden dene" akışı — 9b).
     */
    fun loadFromFile(file: File, password: String? = null): LoadResult {
        if (!file.exists() || file.length() == 0L) {
            throw DataCorruptionException("Veri Bozulması Hatası: Dosya boş veya bulunamadı")
        }

        val fileContent = try {
            file.readText().trim()
        } catch (e: Exception) {
            throw DataCorruptionException("Veri Bozulması Hatası: Dosya okunamadı: ${e.message}")
        }

        var decryptedJson: String? = null
        var readAsPlaintext = false
        var needsMigration = false

        // --- STAGE A: New System (Argon2id Master Key or EncryptedFile) ---
        try {
            val sessionPwd = password
                ?: com.labmate.app.logic.MasterKeyManager.sessionPassword
                ?: throw DataCorruptionException("Parola girilmedi")

            try {
                val decryptedBytes = com.labmate.app.logic.EncryptionManager.decryptWithPassword(fileContent, sessionPwd)
                decryptedJson = String(decryptedBytes, Charsets.UTF_8)
            } catch (e: Exception) {
                // Try Tink-encrypted fallback if Argon2id decrypt fails
                val proj = readEncrypted(file)
                if (proj != null) {
                    return LoadResult(proj, readAsPlaintext = false, needsMigration = false)
                } else {
                    throw GeneralSecurityException("EncryptedFile returned null")
                }
            }
        } catch (e: Exception) {
            // Stage A failed, proceed to Stage B
            // --- STAGE B: Legacy Hardcoded Key Fallback ---
            try {
                val oldKeyBytes = "audit_key_fixed_32_bytes_long_!!".toByteArray(Charsets.UTF_8)
                val decryptedBytes = com.labmate.app.logic.EncryptionManager.decrypt(fileContent, oldKeyBytes)
                decryptedJson = String(decryptedBytes, Charsets.UTF_8)
                needsMigration = true
            } catch (eb: Exception) {
                // Stage B failed, proceed to Stage C
                // --- STAGE C: Plaintext JSON Fallback ---
                if (looksLikeJson(fileContent)) {
                    decryptedJson = fileContent
                    readAsPlaintext = true
                    needsMigration = true
                } else {
                    val nativeContent = try {
                        com.labmate.app.logic.NativeCoreHelper.readLargeJson(file.absolutePath)
                    } catch (en: Exception) {
                        null
                    }
                    if (nativeContent != null && looksLikeJson(nativeContent)) {
                        decryptedJson = nativeContent
                        readAsPlaintext = true
                        needsMigration = true
                    } else {
                        throw DataCorruptionException(
                            "Veri Bozulması Hatası: ${diagnoseContent(fileContent)} " +
                                "(Stage A: ${e.message}; Stage B: ${eb.message})"
                        )
                    }
                }
            }
        }

        val jsonToParse = decryptedJson ?: throw DataCorruptionException("Veri Bozulması Hatası: Çözülen veri boş")
        val project = try {
            parseProjectJson(jsonToParse, if (readAsPlaintext) "plaintext" else "encrypted")
        } catch (e: Exception) {
            throw DataCorruptionException("Veri Bozulması Hatası: JSON ayrıştırma hatası: ${e.message}")
        } ?: throw DataCorruptionException("Veri Bozulması Hatası: Proje nesnesi oluşturulamadı")

        return LoadResult(project, readAsPlaintext = readAsPlaintext, needsMigration = needsMigration)
    }

    private fun isDecryptionException(e: Throwable): Boolean {
        return true // All exceptions during decryption are treated as decryption failure
    }

    private fun readEncrypted(file: File): Project? {
        val encryptedFile = EncryptedFile.Builder(
            context,
            file,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
        ).build()

        return encryptedFile.openFileInput().use { input ->
            input.bufferedReader().use { reader ->
                parseProjectJson(reader.readText(), "encrypted")
            }
        }
    }

    private fun readPlaintext(file: File): Project? {
        if (!file.exists() || file.length() == 0L) return null
        val content = file.readText().trim()
        if (!looksLikeJson(content)) return null
        return parseProjectJson(content, "plaintext")
    }

    private fun readViaNative(file: File): Project? {
        val nativeStr = com.labmate.app.logic.NativeCoreHelper.readLargeJson(file.absolutePath)
            ?: return null
        if (!looksLikeJson(nativeStr)) return null
        return parseProjectJson(nativeStr, "native")
    }

    private fun parseProjectJson(content: String, source: String): Project? {
        return try {
            // Faz 18 (K2/K3): çakışan çift anahtarlar (desc/description,
            // completed/done, lab_defteri/lab_notebook …) Gson'a verilmeden önce
            // masaüstü lehine sabitlenir; extras da aynı temizlenmiş ağaçtan
            // yakalanır ki eski anahtar çift kayıt üretmesin.
            val tree = com.google.gson.JsonParser.parseString(content).asJsonObject
            DesktopBridge.preParseNormalize(tree)
            gson.fromJson(tree, Project::class.java)?.normalize()?.also {
                it.loadError = null
                it.sourceFileName = null
                captureUnknownFields(it, tree)
                migrateInventoryIfPending(it)
                kuyuKimlikGocunuUygula(it)
            }
        } catch (e: JsonSyntaxException) {
            throw IOException("$source JSON ayrıştırma hatası: ${e.message}", e)
        }
    }

    /**
     * Proje JSON'u icindeki eski `inventory[]` listesini [InventoryStore] dosya
     * duzenine tasi (`envanter_store.py:630-631` portu).
     *
     * - Bellekteki `project.inventory` **temizlenmez**; yalnizca `envanterMigrated`
     *   isaretlenir. Boylece `Project.inventory` hala salt-okunur olan audit
     *   tuketicileri calismaya devam eder.
     * - Kaldirma, yazim tarafinda (`saveSingleProject` -> `stripMigratedInventory`)
     *   `inventory` anahtarinin JSON'dan silinmesiyle saglanir.
     * - Bayrak `true` olup liste hala doluysa bayrak `false`a cevrilir ve tasima
     *   yeniden calisir — masaustu `ensure_migrated` (`backend_web.py:38-39`)
     *   davranisinin birebir aynisi; veri kaybi onlenir.
     * - Hata yutulur: migration basarisiz olsa bile proje yuklenmeye devam eder
     *   (bir sonraki acilista yeniden denenir).
     */
    private fun migrateInventoryIfPending(project: Project) {
        if (project.envanterMigrated) {
            if (project.inventory.isEmpty()) return
            project.envanterMigrated = false
        }
        try {
            com.labmate.app.logic.InventoryStore.init(context)
            com.labmate.app.logic.InventoryStore.migrateProjectToStore(project)
        } catch (e: Exception) {
            // Sessiz: migration sonraki acilista yeniden denenir; loglama JVM
            // testlerinde android.util.Log'u atlar.
        }
    }

    /**
     * Madde 10 — eski dolgulu kuyu kimlikleri (`"A01"`) → `"A1"` göçü (okuma anında).
     *
     * - `LabState.wellStates`/`wellEntries` anahtarları `"A1"` biçiminde üretilir;
     *   eski dosyalardaki `"A01"` anahtarları bu göçle hizalanır ve dosya sonraki
     *   kayıtta yeni biçimle diske düşer.
     * - Yalnız `wells` anahtarları değişir; tüp adları (`tubes`) etkilenmez.
     * - Dosya listesi yerinde güncellenir: `Project.copy()` transient
     *   `loadError`/`sourceFileName` alanlarını düşürürdü (okunamayan dosya
     *   sözleşmesi korunur).
     * - Değişiklik yoksa hiçbir işlem yapılmaz; hata yutulur (göç bir sonraki
     *   açılışta yeniden denenir, proje yine yüklenir).
     */
    private fun kuyuKimlikGocunuUygula(project: Project) {
        try {
            val eskiListe = project.dosyalar.toList()
            val yeniListe = com.labmate.app.logic.SetupIcerikMantik.kuyuKimlikGocuDosyalari(eskiListe)
            if (yeniListe.size == eskiListe.size &&
                yeniListe.indices.all { yeniListe[it] === eskiListe[it] }
            ) return
            project.dosyalar.clear()
            project.dosyalar.addAll(yeniListe)
        } catch (e: Exception) {
            // Sessiz: göç zorunlu değil; proje normal yüklenmeye devam eder.
        }
    }

    private fun looksLikeJson(content: String): Boolean {
        return content.startsWith("{") && content.endsWith("}")
    }

    companion object {
        private val BASE64_GOVDE = Regex("^[A-Za-z0-9+/=\\s]{20,}$")

        fun extractProjectId(file: File): String {
            return file.name
                .removePrefix("LM_Project_")
                .removeSuffix(".enc")
                .removeSuffix(".json")
                .ifBlank { file.nameWithoutExtension }
        }

        /**
         * Dosyanın başındaki biçime göre sınıflandırır — okunamayan dosyanın
         * neden okunamadığını kullanıcıya ayrı Türkçe mesaj olarak anlatır (9b-1).
         */
        fun classifyContent(raw: String): ProjeDosyaFormati {
            val trimmed = raw.trim()
            if (trimmed.startsWith("{")) return ProjeDosyaFormati.DUZ_JSON
            if (trimmed.isNotEmpty() && BASE64_GOVDE.matches(trimmed)) {
                return ProjeDosyaFormati.PAROLA_SIFRELI
            }
            return ProjeDosyaFormati.BILINMEYEN_BINER
        }

        fun diagnoseContent(raw: String): String = when (classifyContent(raw)) {
            ProjeDosyaFormati.DUZ_JSON ->
                "Dosya düz JSON görünüyor fakat hiçbir anahtarla çözülemedi veya şema hatalı."
            ProjeDosyaFormati.PAROLA_SIFRELI ->
                "Dosya parola-şifreli görünüyor (parola gerekli)."
            ProjeDosyaFormati.BILINMEYEN_BINER ->
                "Bilinmeyen/şifreli format; hiçbir anahtarla çözülemedi."
        }

        fun createUnreadablePlaceholder(file: File, errorDetail: String): Project {
            return Project(
                id = extractProjectId(file),
                ad = "Okunamayan Proje (Şifre/Format Hatası)"
            ).apply {
                loadError = errorDetail
                sourceFileName = file.name
            }
        }

        /**
         * Masaüstünün PMK ile şifrelediği `.json.enc` dosyaları Android'de
         * çözülemez (OS keyring erişimi yok — bilinçli sınırlama). Dosya
         * "kayboldu" sanılmasın diye ayrı bir kilitli proje olarak listelenir.
         */
        fun createLockedDesktopPlaceholder(file: File): Project {
            return Project(
                id = extractProjectId(file),
                ad = "Masaüstü Şifreli Proje (.enc)"
            ).apply {
                loadError = "Masaüstü şifreli projesi (.enc) — masaüstünde açın veya dışa aktarın."
                sourceFileName = file.name
            }
        }
    }
}

private fun Throwable.readableMessage(): String {
    return when (this) {
        is AEADBadTagException -> "Şifre çözme hatası (anahtar/format uyuşmazlığı)"
        is GeneralSecurityException -> "Güvenlik/şifreleme hatası: ${message ?: javaClass.simpleName}"
        is JsonSyntaxException -> "JSON format hatası"
        is IOException -> message ?: "Dosya okuma hatası"
        else -> message ?: javaClass.simpleName
    }
}

class DataCorruptionException(message: String) : Exception(message)

/** Okunamayan proje dosyasının baştan sınıflandırılan biçimi (9b teşhis yardımcısı). */
enum class ProjeDosyaFormati {
    /** `{` ile başlayan metin → düz JSON, sorun ayrıştırma/şema. */
    DUZ_JSON,
    /** Base64 alfabesinde gövde → parola-şifreli (parola gerekli). */
    PAROLA_SIFRELI,
    /** İkili / tanımlanamayan gövde → bilinmeyen veya farklı anahtarla şifreli. */
    BILINMEYEN_BINER
}
