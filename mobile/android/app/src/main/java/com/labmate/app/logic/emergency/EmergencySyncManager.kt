package com.labmate.app.logic.emergency

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.labmate.app.logic.DriveManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Google Drive üzerindeki alerts.json dosyasını senkronize eden,
 * yeni acil durum alarmları ekleyen ve arka planda dinleyen yönetici sınıfı.
 */
object EmergencySyncManager {

    private const val ALERTS_FILE_NAME = "alerts.json"
    private const val PREFS_NAME = "labmate_emergency_prefs"
    private const val KEY_LAST_SHOWN_ALERT_ID = "last_shown_alert_id"
    private const val KEY_SHOWN_ALERT_IDS = "shown_alert_ids"

    data class EmergencyAlertDto(
        val id: String,
        val projectId: String,
        val projectName: String,
        val noteIndex: Int,
        val title: String,
        val description: String,
        val timestamp: Long
    )

    data class SignedAlerts(
        val signature: String,
        val payloadStr: String
    )

    private fun calculateHmac(payload: String, key: ByteArray): String {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        val secretKey = javax.crypto.spec.SecretKeySpec(key, "HmacSHA256")
        mac.init(secretKey)
        val hmacBytes = mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
        return hmacBytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Google Drive'a yeni bir acil durum alarmı yükler (alerts.json dosyasına ekler).
     */
    suspend fun pushEmergencyAlert(
        context: Context,
        driveManager: DriveManager,
        projectId: String,
        projectName: String,
        noteIndex: Int,
        title: String,
        description: String
    ) = withContext(Dispatchers.IO) {
        if (!driveManager.isReady()) {
            Log.w("EmergencySync", "Drive manager not ready, skipping remote alert sync.")
            return@withContext
        }

        try {
            val rootFolderId = driveManager.getOrCreateRootFolder()
            val fileId = driveManager.findFileByName(ALERTS_FILE_NAME, rootFolderId)

            val existingAlerts = if (fileId != null) {
                val bytes = driveManager.downloadFileToByteArray(fileId)
                if (bytes != null) {
                    val jsonStr = String(bytes, StandardCharsets.UTF_8)
                    try {
                        val signedWrapper = Gson().fromJson(jsonStr, SignedAlerts::class.java)
                        if (signedWrapper != null && signedWrapper.signature.isNotEmpty() && signedWrapper.payloadStr.isNotEmpty()) {
                            val sessionPwd = com.labmate.app.logic.MasterKeyManager.sessionPassword ?: throw SecurityException("Shared Sync Key missing")
                            val sessionKey = com.labmate.app.logic.MasterKeyManager.deriveKey(sessionPwd, "emergency_salt_1234567890123".toByteArray().copyOf(16))
                            if (calculateHmac(signedWrapper.payloadStr, sessionKey) == signedWrapper.signature) {
                                val listType = object : TypeToken<List<EmergencyAlertDto>>() {}.type
                                Gson().fromJson<List<EmergencyAlertDto>>(signedWrapper.payloadStr, listType) ?: emptyList()
                            } else emptyList()
                        } else emptyList()
                    } catch (e: Exception) { emptyList() }
                } else {
                    emptyList()
                }
            } else {
                emptyList()
            }

            // Yeni alarm nesnesi oluştur
            val newAlert = EmergencyAlertDto(
                id = java.util.UUID.randomUUID().toString(),
                projectId = projectId,
                projectName = projectName,
                noteIndex = noteIndex,
                title = title,
                description = description,
                timestamp = System.currentTimeMillis()
            )

            val updatedAlerts = existingAlerts + newAlert
            val payloadStr = Gson().toJson(updatedAlerts)
            val sessionPwd = com.labmate.app.logic.MasterKeyManager.sessionPassword ?: throw SecurityException("Shared Sync Key missing")
            val sessionKey = com.labmate.app.logic.MasterKeyManager.deriveKey(sessionPwd, "emergency_salt_1234567890123".toByteArray().copyOf(16))
            val signature = calculateHmac(payloadStr, sessionKey)
            
            val signedWrapper = SignedAlerts(signature, payloadStr)
            val jsonBytes = Gson().toJson(signedWrapper).toByteArray(StandardCharsets.UTF_8)

            if (fileId != null) {
                val success = driveManager.updateFileContent(fileId, jsonBytes)
                Log.d("EmergencySync", "Updated alerts.json on Drive. Success: $success")
            } else {
                val uploadedId = driveManager.uploadFile(ALERTS_FILE_NAME, jsonBytes, "application/json", rootFolderId)
                Log.d("EmergencySync", "Uploaded new alerts.json to Drive with ID: $uploadedId")
            }

            // Kendi cihazımızda bu alarmı gösterilmiş olarak işaretle ki kendimize tekrar bildirmeyelim
            markAlertAsShown(context, newAlert.id)

        } catch (e: Exception) {
            Log.e("EmergencySync", "Failed to push emergency alert", e)
        }
    }

    /**
     * Google Drive'dan alerts.json dosyasını indirerek yeni acil durumları kontrol eder.
     * Yeni bir acil durum varsa yüksek öncelikli bildirim gösterir.
     */
    suspend fun pollEmergencyAlerts(context: Context, driveManager: DriveManager) = withContext(Dispatchers.IO) {
        if (!driveManager.isReady()) {
            return@withContext
        }

        try {
            val rootFolderId = driveManager.getOrCreateRootFolder()
            val fileId = driveManager.findFileByName(ALERTS_FILE_NAME, rootFolderId) ?: return@withContext

            val bytes = driveManager.downloadFileToByteArray(fileId) ?: return@withContext
            val jsonStr = String(bytes, StandardCharsets.UTF_8)
            
            val signedWrapper = Gson().fromJson(jsonStr, SignedAlerts::class.java)
            if (signedWrapper == null || signedWrapper.signature.isEmpty() || signedWrapper.payloadStr.isEmpty()) {
                Log.e("EmergencySync", "Invalid or unsigned alerts.json. Rejected.")
                return@withContext
            }
            
            val sessionPwd = com.labmate.app.logic.MasterKeyManager.sessionPassword ?: throw SecurityException("Shared Sync Key missing")
            val sessionKey = com.labmate.app.logic.MasterKeyManager.deriveKey(sessionPwd, "emergency_salt_1234567890123".toByteArray().copyOf(16))
            val expectedSignature = calculateHmac(signedWrapper.payloadStr, sessionKey)
            
            if (expectedSignature != signedWrapper.signature) {
                Log.e("EmergencySync", "HMAC signature mismatch! File rejected.")
                return@withContext
            }
            
            val listType = object : TypeToken<List<EmergencyAlertDto>>() {}.type
            val alerts = Gson().fromJson<List<EmergencyAlertDto>>(signedWrapper.payloadStr, listType) ?: return@withContext

            val shownIds = getShownAlertIds(context)
            val newAlerts = alerts.filter { !shownIds.contains(it.id) }

            for (alert in newAlerts) {
                // Bildirimi tetikle
                EmergencyNotificationHelper.showEmergencyNotification(
                    context = context,
                    projectId = alert.projectId,
                    noteIndex = alert.noteIndex,
                    title = alert.title,
                    description = alert.description
                )
                markAlertAsShown(context, alert.id)
            }
        } catch (e: Exception) {
            Log.e("EmergencySync", "Failed to poll emergency alerts", e)
        }
    }

    private fun getShownAlertIds(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_SHOWN_ALERT_IDS, emptySet()) ?: emptySet()
    }

    private fun markAlertAsShown(context: Context, alertId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_SHOWN_ALERT_IDS, emptySet()) ?: emptySet()
        prefs.edit().putStringSet(KEY_SHOWN_ALERT_IDS, current + alertId).apply()
    }
}
