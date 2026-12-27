package com.labmate.app.logic

import android.content.Context
import java.security.MessageDigest
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

object RecoveryManager {

    /**
     * 5 güvenlik sorusunun cevaplarını alır, normalize eder, SHA-256 ile özetler.
     * Bu özetleri birleştirerek Argon2id algoritmasıyla Recovery Key (Kurtarma Anahtarı) üretir.
     */
    fun deriveRecoveryKey(answers: List<String>, salt: ByteArray): ByteArray {
        if (answers.size != 5) {
            throw IllegalArgumentException("Tam olarak 5 güvenlik sorusu cevabı gereklidir.")
        }

        // Cevapları normalize et (boşlukları sil, küçük harfe çevir)
        val normalizedAnswers = answers.map { it.trim().lowercase() }
        
        // Her bir cevabı SHA-256 ile özetle ve birleştir
        val digest = MessageDigest.getInstance("SHA-256")
        var combinedHashes = ByteArray(0)
        
        normalizedAnswers.forEach { answer ->
            val hash = digest.digest(answer.toByteArray(Charsets.UTF_8))
            combinedHashes += hash
        }

        // Argon2id ile Recovery Key türet
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(10)
            .withMemoryAsKB(65536) // 64 MB
            .withParallelism(4)
            .withSalt(salt)
            .build()

        val generator = Argon2BytesGenerator()
        generator.init(parameters)

        val recoveryKey = ByteArray(32) // AES-256 için 32 byte
        generator.generateBytes(combinedHashes, recoveryKey, 0, recoveryKey.size)
        
        return recoveryKey
    }
    
    /**
     * Master Key'i Kurtarma Anahtarı ile şifreler ve cihazda saklar.
     */
    fun backupMasterKey(context: Context, masterKey: ByteArray, recoveryKey: ByteArray) {
        val encryptedBase64 = EncryptionManager.encrypt(masterKey, recoveryKey)
        MasterKeyManager.storeEncryptedMasterKey(context, encryptedBase64)
    }
    
    /**
     * Kurtarma Anahtarı ile şifrelenmiş Master Key'i çözer.
     */
    fun recoverMasterKey(context: Context, recoveryKey: ByteArray): ByteArray? {
        val encryptedBase64 = MasterKeyManager.getEncryptedMasterKey(context) ?: return null
        return try {
            EncryptionManager.decrypt(encryptedBase64, recoveryKey)
        } catch (e: Exception) {
            null // Decryption failed, wrong answers
        }
    }
}
