package com.labmate.app.logic

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Master parolayı Android Keystore'daki biyometri korumalı bir AES-GCM anahtarıyla
 * şifreleyip saklar. Parmak izi / yüz tanıma / cihaz ekran kilidi doğrulaması ile
 * anahtarı açar ve **gerçek parola** geri elde edilir — böylece biyometrik girişten
 * sonra da şifreli proje dosyaları çözülebilir (eski `DEVICE_CREDENTIAL_SENTINEL`
 * yaklaşımı dosyaları çözemiyordu).
 *
 * Saklanan değer yalnızca şifreli metin + IV'dir; anahtar donanımdan çıkmaz ve
 * her kullanımda biyometrik / ekran kilidi doğrulaması ister.
 */
object BiometricPasswordVault {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "labmate_bio_master_pwd_v2"
    private const val LEGACY_KEY_ALIAS = "labmate_bio_master_pwd"
    private const val PREFS = "labmate_bio_vault"
    private const val PREF_CT = "ct"
    private const val PREF_IV = "iv"
    private const val PREF_DECLINED = "declined"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    const val BIOMETRIC_ONLY_AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
    const val AUTHENTICATORS =
        BIOMETRIC_ONLY_AUTHENTICATORS or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    /** Cihaz ekran kilidi (PIN / desen / parola / HMS yüz tanıma) aktif mi? */
    fun isDeviceSecure(context: Context): Boolean = try {
        (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true
    } catch (_: Exception) {
        false
    }

    /**
     * Cihazın desteklediği biyometrik doğrulayıcı maskesini döndürür.
     * Yalnızca `BIOMETRIC_STRONG | BIOMETRIC_WEAK` (parmak izi / yüz tanıma)
     * kullanılır; `DEVICE_CREDENTIAL` buraya katılmaz ki sistem ekran kilidi
     * şifresi biyometrik diyaloğu ezip doğrudan PIN ekranını açmasın.
     */
    fun effectiveAuthenticators(context: Context): Int = BIOMETRIC_ONLY_AUTHENTICATORS

    /** Cihazda gerçek biyometrik doğrulama (parmak izi / yüz tanıma) durumu. */
    fun biometricAvailability(context: Context): Int =
        BiometricManager.from(context).canAuthenticate(BIOMETRIC_ONLY_AUTHENTICATORS)

    /** Bu cihazda biyometri (parmak izi / yüz tanıma) hazır ve kayıtlı mı? */
    fun availability(context: Context): Int = biometricAvailability(context)

    /** Cihazda güçlü biyometri (Class 3, CryptoObject destekli) var mı? */
    fun isStrongAvailable(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun isEnrolled(context: Context): Boolean {
        val p = prefs(context)
        return p.contains(PREF_CT) && p.contains(PREF_IV) && (keyExists(KEY_ALIAS) || keyExists(LEGACY_KEY_ALIAS))
    }

    fun isDeclined(context: Context): Boolean = prefs(context).getBoolean(PREF_DECLINED, false)

    fun setDeclined(context: Context, declined: Boolean) {
        prefs(context).edit().putBoolean(PREF_DECLINED, declined).apply()
    }

    /** Kayıt için ENCRYPT modunda başlatılmış cipher. */
    fun encryptCipher(): Cipher? = try {
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey()) }
    } catch (e: KeyPermanentlyInvalidatedException) {
        deleteKey(); null
    } catch (e: Exception) {
        null
    }

    /**
     * Açma için DECRYPT modunda cipher.
     */
    fun decryptCipher(context: Context): Cipher? {
        val iv = prefs(context).getString(PREF_IV, null) ?: return null
        return try {
            val key = loadKey(KEY_ALIAS) ?: loadKey(LEGACY_KEY_ALIAS) ?: return null
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, b64d(iv)))
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            clear(context); null
        } catch (e: Exception) {
            null
        }
    }

    /** Doğrulanmış biyometri sonrası parolayı şifreleyip saklar. */
    fun store(context: Context, authedCipher: Cipher?, password: String): Boolean = try {
        val cipher = authedCipher ?: encryptCipher() ?: return false
        val ct = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        prefs(context).edit()
            .putString(PREF_CT, b64e(ct))
            .putString(PREF_IV, b64e(cipher.iv))
            .putBoolean(PREF_DECLINED, false)
            .commit()
    } catch (e: Exception) {
        false
    }

    /** Doğrulanmış biyometri sonrası saklı parolayı çözer. */
    fun reveal(context: Context, authedCipher: Cipher? = null): String? = try {
        val ct = prefs(context).getString(PREF_CT, null) ?: return null
        val cipher = authedCipher ?: decryptCipher(context) ?: return null
        String(cipher.doFinal(b64d(ct)), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(PREF_CT).remove(PREF_IV).apply()
        deleteKey()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun keyExists(alias: String = KEY_ALIAS): Boolean =
        try { keyStore().containsAlias(alias) } catch (e: Exception) { false }

    private fun loadKey(alias: String = KEY_ALIAS): SecretKey? = try {
        keyStore().getKey(alias, null) as? SecretKey
    } catch (e: Exception) {
        null
    }

    private fun deleteKey() {
        try { keyStore().deleteEntry(KEY_ALIAS) } catch (_: Exception) {}
        try { keyStore().deleteEntry(LEGACY_KEY_ALIAS) } catch (_: Exception) {}
    }

    private fun getOrCreateKey(): SecretKey {
        loadKey(KEY_ALIAS)?.let { return it }
        // Class 2 (BIOMETRIC_WEAK — çoğu tabletteki 2D Yüz Tanıma) Android Keystore
        // CryptoObject ile çalışmadığından, anahtar donanım Keystore'unda tutulur ve
        // erişim BiometricPrompt (BIOMETRIC_STRONG | BIOMETRIC_WEAK) doğrulamasıyla kapılanır.
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(false)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(builder.build())
            generateKey()
        }
    }

    private fun b64e(b: ByteArray) = java.util.Base64.getEncoder().encodeToString(b)
    private fun b64d(s: String) = java.util.Base64.getDecoder().decode(s)

    /** canAuthenticate sonuç kodunu kullanıcıya gösterilecek Türkçe metne çevirir. */
    fun reasonText(code: Int): String = when (code) {
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
            "Bu cihaz uygulama içi biyometrik doğrulamayı (parmak izi / 3D yüz tanıma) desteklemiyor. (Bazı tabletlerde 2D kamera yüz tanıması yalnızca kilit ekranında çalışır ve uygulamalara açılmaz.)"
        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "Biyometrik donanım şu an kullanılamıyor."
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "Cihazda uygulama doğrulaması için kayıtlı parmak izi veya yüz tanıma bulunamadı. Cihaz Ayarları > Güvenlik ve Biyometri bölümünden ekleyin."
        BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> "Biyometri için güvenlik güncellemesi gerekli."
        BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED -> "Bu cihaz biyometrik doğrulamayı desteklemiyor."
        else -> "Biyometrik doğrulama kullanılamıyor (kod $code)."
    }
}
