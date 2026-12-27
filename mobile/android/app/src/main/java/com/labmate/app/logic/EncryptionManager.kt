package com.labmate.app.logic

import java.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object EncryptionManager {
    private const val AES_MODE = "AES/GCM/NoPadding"
    private const val NONCE_SIZE = 12
    private const val TAG_SIZE = 128
    private const val PBKDF2_ITERATIONS = 100000
    private const val KEY_SIZE = 256

    fun encrypt(data: ByteArray, key: ByteArray): String {
        if (!NativeCoreHelper.validateKey(key)) {
            throw IllegalArgumentException("Invalid key size. AES-256 requires 32 bytes.")
        }
        val cipher = Cipher.getInstance(AES_MODE)
        val nonce = ByteArray(NONCE_SIZE)
        SecureRandom().nextBytes(nonce)
        val spec = GCMParameterSpec(TAG_SIZE, nonce)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), spec)
        val encrypted = cipher.doFinal(data)
        val combined = nonce + encrypted
        return Base64.getEncoder().encodeToString(combined)
    }
    fun generateOtp(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes).substring(0, 16)
    }

    fun wrapKey(pmk: String, otp: String): Map<String, String> {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val wrapKey = deriveKeyFromOTP(otp, salt)
        val encryptedPmk = encrypt(pmk.toByteArray(), wrapKey)
        return mapOf(
            "salt" to Base64.getEncoder().encodeToString(salt),
            "encrypted_pmk" to encryptedPmk
        )
    }

    fun unwrapKey(envelope: Map<String, String>, otp: String): String {
        val saltBase64 = envelope["salt"] ?: throw IllegalArgumentException("Missing salt")
        val encryptedPmk = envelope["encrypted_pmk"] ?: throw IllegalArgumentException("Missing encrypted_pmk")
        val salt = Base64.getDecoder().decode(saltBase64)
        val wrapKey = deriveKeyFromOTP(otp, salt)
        val decrypted = decrypt(encryptedPmk, wrapKey)
        return String(decrypted)
    }

    fun decrypt(encryptedBase64: String, key: ByteArray): ByteArray {
        if (!NativeCoreHelper.validateKey(key)) {
            throw IllegalArgumentException("Invalid key size. AES-256 requires 32 bytes.")
        }
        val combined = Base64.getMimeDecoder().decode(encryptedBase64)
        val nonce = combined.sliceArray(0 until NONCE_SIZE)
        val encrypted = combined.sliceArray(NONCE_SIZE until combined.size)
        val cipher = Cipher.getInstance(AES_MODE)
        val spec = GCMParameterSpec(TAG_SIZE, nonce)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), spec)
        return cipher.doFinal(encrypted)
    }

    fun encryptWithPassword(data: ByteArray, password: String): String {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        
        val key = MasterKeyManager.deriveKey(password, salt)
        val cipher = Cipher.getInstance(AES_MODE)
        val nonce = ByteArray(NONCE_SIZE)
        SecureRandom().nextBytes(nonce)
        val spec = GCMParameterSpec(TAG_SIZE, nonce)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), spec)
        val encrypted = cipher.doFinal(data)
        
        // Structure: [16 bytes Salt] + [12 bytes IV] + [Ciphertext + Tag]
        val combined = salt + nonce + encrypted
        return Base64.getEncoder().encodeToString(combined)
    }

    fun decryptWithPassword(encryptedBase64: String, password: String): ByteArray {
        val combined = Base64.getMimeDecoder().decode(encryptedBase64)
        val salt = combined.sliceArray(0 until 16)
        val nonce = combined.sliceArray(16 until 16 + NONCE_SIZE)
        val encrypted = combined.sliceArray(16 + NONCE_SIZE until combined.size)
        
        val key = MasterKeyManager.deriveKey(password, salt)
        val cipher = Cipher.getInstance(AES_MODE)
        val spec = GCMParameterSpec(TAG_SIZE, nonce)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), spec)
        return cipher.doFinal(encrypted)
    }

    fun deriveKeyFromOTP(otp: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(otp.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_SIZE)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }
}
