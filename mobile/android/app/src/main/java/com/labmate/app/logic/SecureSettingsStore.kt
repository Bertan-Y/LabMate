package com.labmate.app.logic

import android.content.Context
import android.content.SharedPreferences

/**
 * `EncryptedSharedPreferences` tabanlı anahtar/değer deposu.
 *
 * Masaüstü `DriveAuthManager`'ın prefs + bellek yedek deseninin genelleştirilmiş
 * hali; Zotero API anahtarı ve Darwin AI anahtarı bu depoda tutulur.
 * Depo açılamazsa (Keystore hatası) değerler yalnızca süreç belleğinde kalır.
 */
class SecureSettingsStore(private val prefsName: String) {

    private val memory = HashMap<String, String>()

    @Volatile private var appContext: Context? = null
    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var resolved = false

    fun attach(context: Context) {
        if (appContext != null) return
        synchronized(this) {
            if (appContext == null) {
                appContext = context.applicationContext ?: context
                resolved = false
            }
        }
    }

    fun get(key: String): String? {
        val stored = prefsOrNull()?.getString(key, null)
        if (stored != null) return stored
        return synchronized(memory) { memory[key] }
    }

    fun put(key: String, value: String) {
        synchronized(memory) { memory[key] = value }
        val editor = prefsOrNull()?.edit() ?: return
        editor.putString(key, value).commit()
    }

    fun remove(key: String) {
        synchronized(memory) { memory.remove(key) }
        prefsOrNull()?.edit()?.remove(key)?.commit()
    }

    private fun prefsOrNull(): SharedPreferences? {
        val context = appContext ?: return null
        if (!resolved) {
            synchronized(this) {
                if (!resolved) {
                    prefs = try {
                        MasterKeyManager.openPrefs(context, prefsName)
                    } catch (e: Exception) {
                        null
                    }
                    resolved = true
                }
            }
        }
        return prefs
    }
}
