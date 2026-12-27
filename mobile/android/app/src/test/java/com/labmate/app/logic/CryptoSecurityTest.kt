package com.labmate.app.logic

import org.junit.Assert
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.AEADBadTagException

/**
 * LabMate Sıfır Tolerans (Zero-Tolerance) Kriptografik Güvenlik Unit Testleri.
 */
class CryptoSecurityTest {

    private val fixedKey = ByteArray(32).apply { SecureRandom().nextBytes(this) }
    private val testMessage = "Hassas Deney Verisi: Sıcaklık = 37.5C, pH = 7.4".toByteArray(StandardCharsets.UTF_8)

    /**
     * 1. IV (Initialization Vector) Tekrar Testi
     * AES-256-GCM için oluşturulan IV'nin (Nonce) her şifreleme işleminde tamamen
     * rastgele ve benzersiz (Unique) olduğunu, asla tekrar etmediğini (Nonce Reuse Vulnerability) doğrular.
     */
    @Test
    fun testIVNeverRepeats() {
        val seenIVs = HashSet<String>()
        val iterations = 1000

        for (i in 0 until iterations) {
            val encryptedBase64 = EncryptionManager.encrypt(testMessage, fixedKey)
            val combined = java.util.Base64.getDecoder().decode(encryptedBase64)
            
            // AES/GCM Nonce boyutu ilk 12 byte'tır
            val nonce = combined.sliceArray(0 until 12)
            val nonceHex = nonce.joinToString("") { String.format("%02x", it) }

            // Eğer aynı IV daha önce üretilmişse test anında çöker!
            val added = seenIVs.add(nonceHex)
            Assert.assertTrue("Kritik Kriptografik Zafiyet: IV Tekrarı Tespit Edildi! (Nonce Reuse)", added)
        }
        Assert.assertEquals(iterations, seenIVs.size)
    }

    /**
     * 2. Brute-Force (Kaba Kuvvet) Direnci ve İterasyon Kontrolü
     * Zarf şifrelemede (Envelope Encryption) kullanılan PBKDF2 anahtar türetme
     * fonksiyonunun iterasyon sayısının güvenli limitlerde (minimum 100.000 iterasyon) olduğunu
     * Java Reflection yöntemiyle denetler.
     */
    @Test
    fun testPBKDF2IterationCountIsSecure() {
        val field = EncryptionManager::class.java.getDeclaredField("PBKDF2_ITERATIONS")
        field.isAccessible = true
        val iterations = field.get(null) as Int

        Assert.assertTrue(
            "Güvenlik İhlali: PBKDF2 İterasyon sayısı ($iterations) 100.000'den küçük! Kaba kuvvet direnci zayıf.",
            iterations >= 100000
        )
    }

    /**
     * 3. Ciphertext Bütünlük ve Manipülasyon (Tampering) Direnç Testi
     * Şifrelenmiş veri paketinin içerisindeki tek bir bit/byte dahi değiştirilirse (Man-in-the-Middle manipülasyonu),
     * AES-GCM'in bütünlük kontrolünün (AEAD Auth Tag) bunu tespit ederek
     * AEADBadTagException fırlatıp çözmeyi kesinlikle reddettiğini (Zero-Tolerance) doğrular.
     */
    @Test
    fun testCiphertextTamperingIsRejected() {
        val encryptedBase64 = EncryptionManager.encrypt(testMessage, fixedKey)
        val combined = java.util.Base64.getDecoder().decode(encryptedBase64)

        // Şifreli verinin içinden rastgele bir byte'ı manipüle et (Tampering)
        val tamperedPayload = combined.clone()
        val indexToTamper = tamperedPayload.size - 5 // Auth tag veya ciphertext alanı
        tamperedPayload[indexToTamper] = (tamperedPayload[indexToTamper].toInt() xor 0xFF).toByte()

        val tamperedBase64 = java.util.Base64.getEncoder().encodeToString(tamperedPayload)

        // AES-GCM'in bozuk etiket tespit ettiğinde AEADBadTagException fırlattığını assert et
        try {
            EncryptionManager.decrypt(tamperedBase64, fixedKey)
            Assert.fail("Kritik Güvenlik Zafiyeti: Şifreli veri manipüle edilmesine rağmen AES-GCM bunu algılamadı ve çözmeye çalıştı!")
        } catch (e: Exception) {
            // Şifre çözme sırasında AEADBadTagException fırlatılmalıdır (Crypto API javax.crypto altında fırlatır)
            val isTagException = e is AEADBadTagException || e.cause is AEADBadTagException || e.toString().contains("AEADBadTagException") || e.toString().contains("tag mismatch")
            Assert.assertTrue("Bütünlük hatası doğru istisna tipini fırlatmadı: ${e.javaClass.name}", isTagException)
        }
    }
}
