package com.labmate.app.logic

object NativeCoreHelper {
    private var isLoaded = false

    suspend fun initNative(context: android.content.Context) {
        if (!isLoaded) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    System.loadLibrary("native_core")
                    isLoaded = true
                    try {
                        // Perform original APK Signature verification
                        performSignatureCheckNative(context.applicationContext)
                    } catch (t: Throwable) {
                        android.util.Log.e("NativeCoreHelper", "CRITICAL: Signature validation failed.", t)
                    }
                } catch (e: UnsatisfiedLinkError) {
                    isLoaded = false
                    android.util.Log.e("NativeCoreHelper", "CRITICAL: UnsatisfiedLinkError loading native_core. Using JVM fallback.", e)
                } catch (e: Throwable) {
                    isLoaded = false
                    android.util.Log.e("NativeCoreHelper", "CRITICAL: General Throwable loading native_core. Using JVM fallback.", e)
                }
            }
        }
    }

    /**
     * Validates if the key is valid for AES-256-GCM.
     * Checks if it is 32 bytes.
     */
    external fun validateKeyNative(key: ByteArray): Boolean

    fun validateKey(key: ByteArray): Boolean {
        if (!isLoaded) {
            return key.size == 32
        }
        return try {
            validateKeyNative(key)
        } catch (e: UnsatisfiedLinkError) {
            key.size == 32
        }
    }

    /**
     * Reads a large JSON file fast using C++ std::ifstream and returns the contents as a String.
     */
    external fun readLargeJsonNative(filePath: String): String?

    fun readLargeJson(filePath: String): String? {
        if (!isLoaded) {
            val file = java.io.File(filePath)
            return if (file.exists()) file.readText() else null
        }
        return try {
            readLargeJsonNative(filePath)
        } catch (e: UnsatisfiedLinkError) {
            val file = java.io.File(filePath)
            if (file.exists()) file.readText() else null
        }
    }

    /**
     * Performs an immutable cryptographically secure APK Signature check.
     */
    external fun performSignatureCheckNative(context: android.content.Context)
}
