package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

/**
 * [HIGH-AUTH] Kilit ekranı parola doğrulayıcısının **saf** çekirdeği.
 *
 * Kural: parola özeti salt'a duyarlıdır; doğru parola + doğru salt tek kabul
 * yoludur, yanlış parola hiçbir özetle eşleşmez ve karşılaştırma sabit
 * zamanlıdır (MessageDigest.isEqual).
 */
class MasterPasswordVerifierTest {

    private fun salt(karakter: Byte = 7): ByteArray = ByteArray(16) { karakter }

    private val parola = "sizce-guclu-parola-1"

    @Test
    fun `ayni parola ve salt ile uretilen ozet dogru parolayi acar`() {
        val ozet = MasterKeyManager.passwordDigest(parola, salt())

        assertTrue(MasterKeyManager.matchesPassword(parola, salt(), ozet))
    }

    @Test
    fun `yanlis parola hicbir oturum acmaz`() {
        val ozet = MasterKeyManager.passwordDigest(parola, salt())

        assertFalse(MasterKeyManager.matchesPassword("yanlis-parola", salt(), ozet))
        assertFalse(MasterKeyManager.matchesPassword("", salt(), ozet))
        assertFalse(MasterKeyManager.matchesPassword(parola + "x", salt(), ozet))
    }

    @Test
    fun `farkli salt ile uretilen ozet ayni parola icin bile kabul edilmez`() {
        val kayitliSalt = salt(karakter = 7)
        val ozet = MasterKeyManager.passwordDigest(parola, kayitliSalt)

        assertFalse(MasterKeyManager.matchesPassword(parola, salt(karakter = 9), ozet))
    }

    @Test
    fun `farkli parolalar icin ozetler birbirinden ayridir`() {
        val birinci = MasterKeyManager.passwordDigest("birinci-parola", salt())
        val ikinci = MasterKeyManager.passwordDigest("ikinci-parola", salt())

        assertNotEquals(String(birinci), String(ikinci))
        assertEquals(32, birinci.size)
        assertEquals(32, ikinci.size)
    }

    @Test
    fun `ozet uretimi tekrarlanabilirdir ayni girdi icin`() {
        val rastgele = ByteArray(16).also { SecureRandom().nextBytes(it) }

        val birinci = MasterKeyManager.passwordDigest(parola, rastgele)
        val ikinci = MasterKeyManager.passwordDigest(parola, rastgele)

        assertTrue(birinci.contentEquals(ikinci))
        assertTrue(MasterKeyManager.matchesPassword(parola, rastgele, ikinci))
    }

    @Test
    fun `biyometrik ve sifreleme kapali belirtecleri parola kabul edilmez`() {
        // Kodda görebilen sabitler parola özetiyle eşleşmez; kilit ekranı bunları
        // ayrıca reddeder (LabMateViewModel.submitMasterPassword).
        val salt = salt()
        for (belirtac in listOf(
            MasterKeyManager.DEVICE_CREDENTIAL_SENTINEL,
            MasterKeyManager.UNENCRYPTED_SENTINEL
        )) {
            val ozet = MasterKeyManager.passwordDigest("gercek-parola", salt)
            assertFalse(MasterKeyManager.matchesPassword(belirtac, salt, ozet))
        }
    }
}
