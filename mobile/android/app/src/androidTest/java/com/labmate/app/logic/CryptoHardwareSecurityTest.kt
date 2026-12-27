package com.labmate.app.logic

import android.security.keystore.KeyInfo
import androidx.security.crypto.MasterKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore
import javax.crypto.SecretKeyFactory

/**
 * Android Keystore Donanımsal Koruma ve Enclave Güvenlik Testleri (Instrumented Unit Tests).
 */
@RunWith(AndroidJUnit4::class)
class CryptoHardwareSecurityTest {

    @Test
    fun testMasterKeyIsHardwareBackedAndSecure() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext

        // MasterKey oluşturulmasını tetikle (StrongBox/TEE korumalı)
        val masterKey = try {
            MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .setRequestStrongBoxBacked(true)
                .build()
        } catch (e: Exception) {
            MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
        }

        Assert.assertNotNull("MasterKey başarıyla oluşturulamadı!", masterKey)

        // Android Keystore üzerinden oluşturulan anahtarı bul ve donanımsal korumasını denetle
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "_androidx_security_master_key_" // Androidx Security varsayılan alias adıdır
        
        if (keyStore.containsAlias(alias)) {
            val keyEntry = keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry
            val secretKey = keyEntry?.secretKey
            
            Assert.assertNotNull("Keystore içinde saklanan gizli anahtar bulunamadı!", secretKey)
            
            val factory = SecretKeyFactory.getInstance(secretKey!!.algorithm, "AndroidKeyStore")
            val keyInfo = factory.getKeySpec(secretKey, KeyInfo::class.java) as KeyInfo
            
            // Anahtarın cihazın güvenli donanımında (Secure Enclave / TEE veya StrongBox) olup olmadığını denetle
            val isInsideSecureHardware = keyInfo.isInsideSecureHardware()
            
            Assert.assertTrue(
                "Güvenlik İhlali: Anahtar donanımsal güvenlik modülünde (TEE/StrongBox) saklanmıyor, yazılımsal emülasyon yapılıyor!",
                isInsideSecureHardware
            )
        }
    }
}
