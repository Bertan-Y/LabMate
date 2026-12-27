package com.labmate.app.logic

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object ZarfCozme {

    private const val PBKDF2_ITERATIONS = 100000
    private const val KEY_SIZE_BITS = 256
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128

    fun unwrapKey(saltHex: String, nonceHex: String, wrappedHex: String, otp: String): ByteArray? {
        return try {
            val salt = hexToBytes(saltHex) ?: return null
            val nonce = hexToBytes(nonceHex) ?: return null
            val wrapped = hexToBytes(wrappedHex) ?: return null
            if (nonce.size != NONCE_SIZE || salt.isEmpty() || wrapped.size <= TAG_BITS / 8) return null
            val wrappingKey = deriveKeyFromOtp(otp, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(wrappingKey, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.doFinal(wrapped)
        } catch (e: Exception) {
            null
        }
    }

    fun envolveCoz(envelopeJson: String?, otp: String): ByteArray? {
        val obj = try {
            JsonParser.parseString(envelopeJson ?: return null).asJsonObject
        } catch (e: Exception) {
            return null
        }
        val salt = stringOrNull(obj, "salt") ?: return null
        val nonce = stringOrNull(obj, "nonce") ?: return null
        val wrapped = stringOrNull(obj, "wrapped_pmk") ?: return null
        return unwrapKey(salt, nonce, wrapped, otp)
    }

    fun sarKey(pmk: ByteArray, otp: String, salt: ByteArray, nonce: ByteArray): JsonObject {
        val wrappingKey = deriveKeyFromOtp(otp, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(wrappingKey, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        val wrapped = cipher.doFinal(pmk)
        return JsonObject().apply {
            addProperty("salt", bytesToHex(salt))
            addProperty("nonce", bytesToHex(nonce))
            addProperty("wrapped_pmk", bytesToHex(wrapped))
        }
    }

    fun rastgeleSaltUret(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun rastgeleNonceUret(): ByteArray = ByteArray(NONCE_SIZE).also { SecureRandom().nextBytes(it) }

    fun deriveKeyFromOtp(otp: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(otp.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_SIZE_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    fun hexToBytes(hex: String?): ByteArray? {
        val temiz = hex?.trim() ?: return null
        if (temiz.isEmpty() || temiz.length % 2 != 0) return null
        if (!temiz.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return try {
            ByteArray(temiz.length / 2) { i ->
                temiz.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun stringOrNull(obj: JsonObject, key: String): String? {
        val el = obj.get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return el.asString
    }
}
