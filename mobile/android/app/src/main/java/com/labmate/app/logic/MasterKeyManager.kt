package com.labmate.app.logic

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.SecureRandom

object MasterKeyManager {

    private const val PREFS_NAME = "labmate_master_key_prefs"
    private const val SALT_KEY = "master_salt"
    private const val ENCRYPTED_MASTER_KEY = "encrypted_master_key"
    
    var sessionPassword: String? = null


    /**
     * Parola ve email (opsiyonel) ile Argon2id kullanarak AES-256 Master Key üretir.
     */
    fun deriveKey(password: String, salt: ByteArray): ByteArray {
        // iter=3, mem=16MB, p=1 (Argon2id for mobile)
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(3)
            .withMemoryAsKB(16384) // 16 MB
            .withParallelism(1)
            .withSalt(salt)
            .build()

        val generator = Argon2BytesGenerator()
        generator.init(parameters)

        val key = ByteArray(32) // AES-256 = 32 bytes
        val passwordBytes = password.toByteArray(Charsets.UTF_8)
        generator.generateBytes(passwordBytes, key, 0, key.size)
        
        // Zeroise password bytes
        passwordBytes.fill(0)
        
        return key
    }


    private fun getEncryptedPrefs(context: Context): android.content.SharedPreferences? {
        return openPrefs(context, PREFS_NAME)
    }

    /**
     * Verilen adla EncryptedSharedPreferences açar; Keystore/şifreleme
     * hatasında null döner (çağrıran gövdeye düşer).
     */
    fun openPrefs(context: Context, prefsName: String): android.content.SharedPreferences? {
        val appContext = context.applicationContext
        
        var masterKey: MasterKey? = null
        val hasStrongBox = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P &&
                appContext.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_STRONGBOX_KEYSTORE)

        // Try to match the LabMateRepository key builder to avoid Keystore exceptions
        if (hasStrongBox) {
            try {
                masterKey = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .setRequestStrongBoxBacked(true)
                    .build()
            } catch (e: Exception) {
                try {
                    masterKey = MasterKey.Builder(appContext)
                        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                        .build()
                } catch (e2: Exception) {
                    // Ignore
                }
            }
        } else {
            try {
                masterKey = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
            } catch (e: Exception) {
                // Ignore
            }
        }

        if (masterKey == null) return null

        return try {
            EncryptedSharedPreferences.create(
                appContext,
                prefsName,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            null
        }
    }
    
    fun storeEncryptedMasterKey(context: Context, encryptedKeyBase64: String) {
        val appContext = context.applicationContext
        val prefs = getEncryptedPrefs(appContext)
        prefs?.edit()?.putString(ENCRYPTED_MASTER_KEY, encryptedKeyBase64)?.commit()
    }
    
    fun getEncryptedMasterKey(context: Context): String? {
        val appContext = context.applicationContext
        val prefs = getEncryptedPrefs(appContext)
        return prefs?.getString(ENCRYPTED_MASTER_KEY, null)
    }

    // ── Master parola doğrulayıcı (kilit ekranı) ──────────────────────────────
    // [HIGH-AUTH] Parola daha önce hiçbir yerde saklanmadığı için kilit ekranı
    // herhangi bir metni kabul ediyordu. Argon2id özeti (salt'lı) şifreli
    // tercihlerde saklanır ve sabit-zamanlı karşılaştırılır.

    private const val PASSWORD_SALT_KEY = "master_password_salt"
    private const val PASSWORD_HASH_KEY = "master_password_hash"
    private const val PASSWORD_SALT_BYTES = 16

    /** Biyometrik/cihaz kilidi ile açılışta kullanılan oturum belirteci — parola değildir. */
    const val DEVICE_CREDENTIAL_SENTINEL = "biometric_unlocked"
    /** Şifreleme kapalıyken oturumda kullanılan belirteç — parola değildir. */
    const val UNENCRYPTED_SENTINEL = "default_unencrypted_password"

    /** Parola özeti üretir (Argon2id, 32 byte) — saf, test edilebilir. */
    fun passwordDigest(password: String, salt: ByteArray): ByteArray =
        deriveKey(password, salt)

    /**
     * Salt + özet karşılaştırması (saf, JVM birim testi edilebilir).
     * Zaman-güncel olmayan karşılaştırma için MessageDigest.isEqual kullanılır.
     */
    fun matchesPassword(password: String, salt: ByteArray, expectedDigest: ByteArray): Boolean =
        java.security.MessageDigest.isEqual(passwordDigest(password, salt), expectedDigest)

    /**
     * Kayıtlı parola özetiyle karşılaştırır.
     * `null` → henüz kayıt yok (ilk açılış), `true/false` → eşleşme durumu.
     * Şifreli tercihler açılamıyorsa `null` döner; bu durumda çağıran taraf
     * yalnızca veri kanıtına bakarak karar verir.
     */
    fun verifyPassword(context: Context, password: String): Boolean? {
        if (password.isEmpty()) return false
        val prefs = getEncryptedPrefs(context.applicationContext) ?: return null
        val saltB64 = prefs.getString(PASSWORD_SALT_KEY, null)
        val hashB64 = prefs.getString(PASSWORD_HASH_KEY, null)
        if (saltB64 == null || hashB64 == null) return null
        return try {
            matchesPassword(
                password,
                java.util.Base64.getDecoder().decode(saltB64),
                java.util.Base64.getDecoder().decode(hashB64)
            )
        } catch (e: Exception) {
            false
        }
    }

    /** Parolayı (yeniden) Argon2id özetiyle kaydeder. */
    fun enrollPassword(context: Context, password: String): Boolean {
        if (password.isEmpty()) return false
        val prefs = getEncryptedPrefs(context.applicationContext) ?: return false
        val salt = ByteArray(PASSWORD_SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val digest = passwordDigest(password, salt)
        return prefs.edit()
            .putString(PASSWORD_SALT_KEY, java.util.Base64.getEncoder().encodeToString(salt))
            .putString(PASSWORD_HASH_KEY, java.util.Base64.getEncoder().encodeToString(digest))
            .commit()
    }
}
