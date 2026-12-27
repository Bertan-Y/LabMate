package com.labmate.app.logic

import com.labmate.app.data.Project
import java.io.File
import android.util.Base64
import com.google.gson.JsonParser

class SecureDriveWrapper(
    private val driveManager: DriveManager,
    private val encryptionManager: EncryptionManager,
    private val keySyncManager: KeySyncManager
) {
    suspend fun uploadSecureProject(project: Project, localFile: File): String? {
        return driveManager.uploadFile(localFile.name, localFile.readBytes())
    }

    suspend fun downloadSecureProject(projectId: String, driveId: String, targetFile: File): Boolean {
        val tempFile = File.createTempFile("dl_", ".tmp", targetFile.parentFile)
        try {
            val success = driveManager.downloadFile(driveId, tempFile)
            if (!success) {
                tempFile.delete()
                return false
            }

            val downloaded = tempFile.readBytes()
            if (isPlainJson(downloaded)) {
                targetFile.writeBytes(downloaded)
                return true
            }

            val pmk = keySyncManager.getPMKBytes(projectId)
            if (pmk != null) {
                try {
                    val decryptedBytes = encryptionManager.decrypt(String(downloaded, Charsets.UTF_8), pmk)
                    targetFile.writeBytes(decryptedBytes)
                    return true
                } catch (e: Exception) {
                    if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message, e)
                    return false
                }
            }

            // Çözülememiş şifreli baytları hedefe YAZMA: bu, dosyayı sessizce
            // bozardı (ham kabuk düz JSON sanılırdı). Hedefe dokunmadan false dön.
            return false
        } finally {
            tempFile.overwriteWithZeros()
            tempFile.delete()
        }
    }

    private fun isPlainJson(bytes: ByteArray): Boolean {
        val content = try {
            String(bytes, Charsets.UTF_8).trim()
        } catch (e: Exception) {
            return false
        }
        if (content.length < 2 || content.first() != '{' || content.last() != '}') return false
        return try {
            JsonParser.parseString(content)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun File.overwriteWithZeros() {
        try {
            val len = this.length()
            if (len > 0 && len < 50 * 1024 * 1024L) {
                this.outputStream().use { it.write(ByteArray(len.toInt())) }
            }
        } catch (_: Exception) {}
    }
}
