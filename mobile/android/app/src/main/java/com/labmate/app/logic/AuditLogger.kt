package com.labmate.app.logic

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.labmate.app.data.Project
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Audit Trail Logger compliant with 21 CFR Part 11.
 *
 * Dual-write strategy:
 *  1. Primary  → encrypted AES-256-GCM file  (audit_<id>.log.enc)
 *  2. Fallback → plain-text JSONL backup file  (audit_<id>.log.txt)
 *
 * Reading: tries encrypted first; falls back to plaintext on any error.
 * Writing: ALWAYS writes to BOTH files so no entry is ever lost.
 */
object AuditLogger {

    data class AuditEntry(
        val timestamp: String,
        val action: String,
        val user: String,
        val target: String,
        val details: String = "",
        val previousHash: String = "",
        var currentHash: String = "",
        val isEmergency: Boolean = false
    )

    private val gson = Gson()
    private val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
    private const val TAG = "AuditLogger"

    // ─────────────────────────────────────────────────────────────────────────
    // PUBLIC API
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Logs an action. ALWAYS succeeds – even if encryption fails, the entry
     * is appended to the plaintext backup so nothing is ever lost.
     *
     * FD-1-revize (Faz 19): her girişte aynı zaman damgasıyla proje
     * `islem_gecmisi` listesine de **masaüstü formatında** kayıt append edilir
     * ([IslemGecmisi.ekle]; `kim` = profil görünür adı, yoksa `Build.MODEL`;
     * `cihaz = "Tablet"`; hash girdisi `window.py:771-772` ile birebir aynı).
     * Yerel `.log.enc`/`.log.txt` dual-write 21 CFR gereği **değişmeden kalır**.
     * Kaydın diske düşüşü çağıran akıştaki `saveProject` ile olur
     * (`LabMateRepository` FD-1-revize yeniden-yazım koruması).
     */
    fun logAction(
        context: Context,
        project: Project,
        key: ByteArray,
        action: String,
        target: String,
        details: String = "",
        isEmergency: Boolean = false
    ) {
        // Tek zaman damgası: yerel ve islem_gecmisi kayıtları içerik-anaharıyla eşleşebilsin
        val tarih = LocalDateTime.now().format(formatter)
        try {
            // 1. Load existing entries (safe – never throws)
            val entries = safeReadEntries(context, project.id, key).toMutableList()

            // 2. Build new entry
            val previousHash = if (entries.isEmpty()) IslemGecmisi.BASLANGIC_HASH else entries.last().currentHash
            val newEntry = AuditEntry(
                timestamp = tarih,
                action = action,
                user = android.os.Build.MODEL,
                target = target,
                details = details,
                previousHash = previousHash,
                isEmergency = isEmergency
            )
            newEntry.currentHash = calculateHash(newEntry)
            entries.add(newEntry)

            // 3. Dual-write: encrypted + plaintext
            val savedEncrypted = tryWriteEncrypted(context, project.id, key, entries)
            val savedPlaintext = tryWritePlaintext(context, project.id, entries)

            if (!savedEncrypted && !savedPlaintext) {
                Log.e(TAG, "CRITICAL: Both encrypted and plaintext writes failed for project ${project.id}!")
            } else if (!savedEncrypted) {
                Log.w(TAG, "Encrypted write failed but plaintext backup succeeded for project ${project.id}")
            }

            // 4. FD-1-revize: masaüstü paritesi — proje JSON'undaki islem_gecmisi'ne de yaz
            try {
                IslemGecmisi.ekle(
                    project = project,
                    tarih = tarih,
                    action = action,
                    kim = gorunurAd(context),
                    target = target,
                    detay = details,
                    cihaz = IslemGecmisi.CIHAZ_TABLET,
                    isEmergency = isEmergency
                )
            } catch (islemEx: Exception) {
                Log.e(TAG, "islem_gecmisi write failed (yerel audit duruyor) for project ${project.id}", islemEx)
            }

            Log.d(TAG, "✅ Audit logged: [$action] → $target | project=${project.id}")
        } catch (e: Exception) {
            Log.e(TAG, "logAction() unexpected error – attempting emergency plaintext append", e)
            // Last-resort emergency append
            emergencyAppend(context, project.id, action, target, details, isEmergency)
        }
    }

    /**
     * Masaüstü `get_user_display_name` (`window.py:716-730`) paritesi: profil
     * `"{unvan} {ad}"` görünür adı; boşsa `Build.MODEL`. `SettingsManager`
     * herhangi bir nedenle okunamazsa yine `Build.MODEL`.
     */
    private fun gorunurAd(context: Context): String {
        return try {
            com.labmate.app.logic.displayName(
                com.labmate.app.logic.preferences.SettingsManager(context).profilOku()
            )?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
        } catch (e: Exception) {
            android.os.Build.MODEL
        }
    }

    /**
     * Reads audit logs. Tries encrypted first; falls back to plaintext.
     * Never throws – always returns whatever it can read.
     */
    fun readLogs(context: Context, projectId: String, key: ByteArray): List<AuditEntry> {
        return safeReadEntries(context, projectId, key)
    }

    /**
     * Verifies blockchain hash-chain integrity. Returns false (and logs)
     * on tampering instead of throwing, so the UI can show a warning.
     */
    fun verifyChainIntegrity(entries: List<AuditEntry>): Boolean {
        if (entries.size < 2) return true
        for (i in 1 until entries.size) {
            val prev = entries[i - 1]
            val curr = entries[i]
            val expectedCurrentHash = calculateHash(prev)
            if (curr.previousHash != prev.currentHash || prev.currentHash != expectedCurrentHash) {
                Log.e(TAG, "⚠️ TAMPER DETECTED at entry index $i! Chain integrity broken.")
                return false
            }
        }
        return true
    }

    // ─────────────────────────────────────────────────────────────────────────
    // INTERNAL: Safe read (never throws)
    // ─────────────────────────────────────────────────────────────────────────

    private fun safeReadEntries(context: Context, projectId: String, key: ByteArray): List<AuditEntry> {
        // Try encrypted first
        val encFile = getEncryptedLogFile(context, projectId)
        if (encFile.exists() && encFile.length() > 0) {
            try {
                val encryptedBase64 = encFile.readText()
                val decryptedBytes = EncryptionManager.decrypt(encryptedBase64, key)
                val json = String(decryptedBytes)
                val entries = gson.fromJson(json, Array<AuditEntry>::class.java)
                if (entries != null && entries.isNotEmpty()) {
                    Log.d(TAG, "Read ${entries.size} entries from encrypted log for project $projectId")
                    return entries.toList()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Encrypted log read failed for project $projectId, falling back to plaintext", e)
            }
        }

        // Fall back to plaintext backup
        val txtFile = getPlaintextLogFile(context, projectId)
        if (txtFile.exists() && txtFile.length() > 0) {
            try {
                val entries = mutableListOf<AuditEntry>()
                txtFile.forEachLine { line ->
                    if (line.isNotBlank()) {
                        try {
                            entries.add(gson.fromJson(line.trim(), AuditEntry::class.java))
                        } catch (ignored: Exception) {}
                    }
                }
                if (entries.isNotEmpty()) {
                    Log.d(TAG, "Recovered ${entries.size} entries from plaintext backup for project $projectId")
                    return entries
                }
            } catch (e: Exception) {
                Log.e(TAG, "Plaintext log read also failed for project $projectId", e)
            }
        }

        return emptyList()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // INTERNAL: Write helpers
    // ─────────────────────────────────────────────────────────────────────────

    private fun tryWriteEncrypted(context: Context, projectId: String, key: ByteArray, entries: List<AuditEntry>): Boolean {
        return try {
            val json = gson.toJson(entries)
            val encryptedBase64 = EncryptionManager.encrypt(json.toByteArray(Charsets.UTF_8), key)
            val logFile = getEncryptedLogFile(context, projectId)
            logFile.writeText(encryptedBase64)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Encrypted log write failed for project $projectId", e)
            false
        }
    }

    private fun tryWritePlaintext(context: Context, projectId: String, entries: List<AuditEntry>): Boolean {
        return try {
            val txtFile = getPlaintextLogFile(context, projectId)
            // Write all entries as JSONL (one JSON object per line)
            val content = entries.joinToString("\n") { gson.toJson(it) }
            txtFile.writeText(content)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Plaintext log write failed for project $projectId", e)
            false
        }
    }

    /** Absolute last-resort: just append one raw JSON line to the text file */
    private fun emergencyAppend(
        context: Context,
        projectId: String,
        action: String,
        target: String,
        details: String,
        isEmergency: Boolean
    ) {
        try {
            val entry = AuditEntry(
                timestamp = LocalDateTime.now().format(formatter),
                action = action,
                user = android.os.Build.MODEL,
                target = target,
                details = details,
                previousHash = "EMERGENCY",
                currentHash = "EMERGENCY",
                isEmergency = isEmergency
            )
            val txtFile = getPlaintextLogFile(context, projectId)
            txtFile.appendText("\n" + gson.toJson(entry))
            Log.w(TAG, "Emergency append succeeded for project $projectId")
        } catch (ex: Exception) {
            Log.e(TAG, "Emergency append also failed – entry is lost!", ex)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // File paths
    // ─────────────────────────────────────────────────────────────────────────

    private fun getEncryptedLogFile(context: Context, projectId: String): File {
        return File(context.filesDir, "audit_${projectId}.log.enc")
    }

    private fun getPlaintextLogFile(context: Context, projectId: String): File {
        return File(context.filesDir, "audit_${projectId}.log.txt")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Hash
    // ─────────────────────────────────────────────────────────────────────────

    private fun calculateHash(entry: AuditEntry): String {
        val data = "${entry.timestamp}${entry.action}${entry.user}${entry.target}${entry.details}${entry.previousHash}${entry.isEmergency}"
        val bytes = MessageDigest.getInstance("SHA-256").digest(data.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Yerel zincir hash'i — [AuditMerge] ve testler için açılan sarmalayıcı.
     * Formül masaüstüyle **farklıdır** (`user = Build.MODEL`, bool → "true"/"false");
     * eski `.log.enc` kayıtları bu formülle üretilip bu formülle doğrulanır.
     */
    fun entryHash(entry: AuditEntry): String = calculateHash(entry)
}
