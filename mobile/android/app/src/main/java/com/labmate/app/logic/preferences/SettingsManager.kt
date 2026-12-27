package com.labmate.app.logic.preferences

import android.content.Context
import android.content.SharedPreferences
import com.labmate.app.logic.MAX_ENSTITU
import com.labmate.app.logic.MAX_ISIM
import com.labmate.app.logic.MAX_ORCID
import com.labmate.app.logic.MAX_UNVAN
import com.labmate.app.logic.UserProfile

class SettingsManager(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("labmate_settings", Context.MODE_PRIVATE)

    // ── Faz 11 — masaüstü `ayarlar.json` ile aynı anahtar adları ────────────
    // `core/backend_web.py:1083-1089` `save_profile`. Alan şifreli değil
    // (masaüstünde de düz metin) → `SecureSettingsStore` kullanılmaz.
    var userTitle: String
        get() = prefs.getString("user_title", "") ?: ""
        set(value) = prefs.edit().putString("user_title", value).apply()

    var userName: String
        get() = prefs.getString("user_name", "") ?: ""
        set(value) = prefs.edit().putString("user_name", value).apply()

    var userOrcid: String
        get() = prefs.getString("user_orcid", "") ?: ""
        set(value) = prefs.edit().putString("user_orcid", value).apply()

    var userInstitute: String
        get() = prefs.getString("user_institute", "") ?: ""
        set(value) = prefs.edit().putString("user_institute", value).apply()

    /** Dört alanı tek seferde okur (varsayılanlar masaüstünden farklıdır: boş). */
    fun profilOku(): UserProfile = UserProfile(userTitle, userName, userOrcid, userInstitute)

    /**
     * Dört alanı tek seferde yazar (`ayarlari_kaydet` eşdeğeri).
     *
     * Yazma boğazında **uzunluk sınırı** uygulanır: profil alanları hem
     * SharedPreferences'ı şişirir hem `.tex` yazar satırı/audit kaydına
     * aynen yazılır → sınırsız girdi (UI köprüsü ya da gelecekteki bir
     * iç API) cihaz üzerinde depolama/enflasyon vektörüdür.
     */
    fun profilYaz(profil: UserProfile) {
        userTitle = sinirli(profil.title, MAX_UNVAN)
        userName = sinirli(profil.name, MAX_ISIM)
        userOrcid = sinirli(profil.orcid, MAX_ORCID)
        userInstitute = sinirli(profil.institute, MAX_ENSTITU)
    }

    private fun sinirli(deger: String, max: Int): String =
        if (deger.length <= max) deger else deger.take(max)

    var isVoiceSetupCompleted: Boolean
        get() = prefs.getBoolean("isVoiceSetupCompleted", false)
        set(value) = prefs.edit().putBoolean("isVoiceSetupCompleted", value).apply()

    var customWakeWord: String
        get() = prefs.getString("customWakeWord", "labmate") ?: "labmate"
        set(value) = prefs.edit().putString("customWakeWord", value.trim().lowercase()).apply()

    var customNewNoteCmd: String
        get() = prefs.getString("customNewNoteCmd", "yeni not") ?: "yeni not"
        set(value) = prefs.edit().putString("customNewNoteCmd", value.trim().lowercase()).apply()

    var customLabNotebookCmd: String
        get() = prefs.getString("customLabNotebookCmd", "laboratuvar defteri") ?: "laboratuvar defteri"
        set(value) = prefs.edit().putString("customLabNotebookCmd", value.trim().lowercase()).apply()

    var customSaveCmd: String
        get() = prefs.getString("customSaveCmd", "kaydet") ?: "kaydet"
        set(value) = prefs.edit().putString("customSaveCmd", value.trim().lowercase()).apply()

    var customNextStepCmd: String
        get() = prefs.getString("customNextStepCmd", "sıradaki adım") ?: "sıradaki adım"
        set(value) = prefs.edit().putString("customNextStepCmd", value.trim().lowercase()).apply()

    var customPrevStepCmd: String
        get() = prefs.getString("customPrevStepCmd", "önceki adım") ?: "önceki adım"
        set(value) = prefs.edit().putString("customPrevStepCmd", value.trim().lowercase()).apply()

    var isEncryptionEnabled: Boolean
        get() = prefs.getBoolean("isEncryptionEnabled", false)
        set(value) = prefs.edit().putBoolean("isEncryptionEnabled", value).apply()
    var isDarkMode: Boolean
        get() = prefs.getBoolean("isDarkMode", false)
        set(value) = prefs.edit().putBoolean("isDarkMode", value).apply()

    var isHandGestureEnabled: Boolean
        get() = prefs.getBoolean("isHandGestureEnabled", false)
        set(value) = prefs.edit().putBoolean("isHandGestureEnabled", value).apply()
}
