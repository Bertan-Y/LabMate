package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.labmate.app.data.Project
import java.security.MessageDigest

/**
 * FD-1-revize (Faz 19) — masaüstü `islem_gecmisi` audit alanına **yazım köprüsü**.
 *
 * Masaüstü kaynağı (salt okunur port, `core/window.py`):
 *  - `audit_log_ekle` `:756-788` → kayıt şeması `{tarih, kim, action, target, detay,
 *    cihaz, previousHash, currentHash, isEmergency}`, `cihaz = "Bilgisayar"`.
 *  - Hash zinciri `:767-772` → `previousHash` = listenin son `currentHash`'i
 *    (yoksa `"0000000000000000"`), `currentHash = sha256(tarih+action+kim+target+
 *    detay+previousHash+is_emergency)`; `is_emergency` **Python bool** → f-string'te
 *    `"True"` / `"False"` yazılır (Kotlin `Boolean.toString()` "true"/"false" olduğundan
 *    [pythonBool] ile bilerek ayrı yazılır — yerel `.log.enc` zinciri bu yüzden
 *    **ayrı formülle** kalır, eski kayıtların doğrulaması bozulmaz).
 *
 * Bu dosya **safdır** (Context yok): `kim`/`cihaz` çözümleri çağıran taraftadır
 * (`AuditLogger.logAction`). Alan yazımı `JsonExtras.PROJECT` bucket'ı üzerinden
 * yapılır — `islem_gecmisi` modelde tanımlı **olmadığından** bilinmeyen-alan
 * koruması zaten round-trip'i sağlar (`ProjectSaveRoundTripTest`); `Project`'e
 * alan eklenmedi → `Models.kt`'deki Faz 18/22 çalışma ağacı değişikliklerine
 * dokunulmaz ve bilinmeyen-alan çift yazımı (ekstra + tipli alan) riski yoktur.
 */
object IslemGecmisi {

    /** Masaüstü kök anahtarı. */
    const val ALAN = "islem_gecmisi"

    /** Zincirin ilk halkası — masaüstü `previous_hash` varsayılanı (`window.py:767`). */
    const val BASLANGIC_HASH = "0000000000000000"

    /** Masaüstü `cihaz` değeri (`window.py:765`); Android kayıtları bununla ayrışır. */
    const val CIHAZ_BILGISAYAR = "Bilgisayar"
    const val CIHAZ_TABLET = "Tablet"

    /**
     * Python f-string bool karşılığı — `window.py:771` `f"...{is_emergency}"`
     * `True`/`False` üretir; hash girdisi birebir aynı olmalı.
     */
    fun pythonBool(isEmergency: Boolean): String = if (isEmergency) "True" else "False"

    /**
     * `window.py:771-772` hash portu — girdi dizisi **birebir** aynı sıradadır:
     * `tarih + action + kim + target + detay + previousHash + is_emergency(Py bool)`.
     * UTF-8, sha256, küçük hex.
     */
    fun masaustuHash(
        tarih: String,
        action: String,
        kim: String,
        target: String,
        detay: String,
        previousHash: String,
        isEmergency: Boolean
    ): String {
        val data = "$tarih$action$kim$target$detay$previousHash${pythonBool(isEmergency)}"
        val bytes = MessageDigest.getInstance("SHA-256").digest(data.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Masaüstü `previous_hash` çözümü (`window.py:767-769`): dinlemenin son
     * girdisinde `currentHash` varsa o, yoksa (liste boş ya da alan eksik)
     * zincir başlangıcı.
     */
    fun sonHash(project: Project?): String {
        val gecmis = project?.getExtra()?.get(ALAN) as? JsonArray ?: return BASLANGIC_HASH
        val son = gecmis.lastOrNull() as? JsonObject ?: return BASLANGIC_HASH
        val hash = son.get("currentHash")
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
            ?.takeIf { it.isNotBlank() }
        return hash ?: BASLANGIC_HASH
    }

    /** Proje extras'ındaki `islem_gecmisi` listesini (varsa) döndürür; yoksa boş liste. */
    fun oku(project: Project?): JsonArray =
        project?.getExtra()?.get(ALAN) as? JsonArray ?: JsonArray()

    /** Yazılabilir kopya — append öncesi çağrılır (canlı array paylaşımlı). */
    fun okuKopya(project: Project?): JsonArray = oku(project).deepCopy()

    /**
     * Masaüstü biçiminde bir kayıt üretir ve projenin `islem_gecmisi` listesine
     * append eder (Alan adları ve alan sırası `window.py:774-784` ile birebirdir).
     *
     * Yazım JsonExtras üzerinden olduğu için `Project.copy(...)` ile üretilen
     * kopyalar (aynı `id`) kaydı görür; diske düşüş çağıran akışın `saveProject`
     * çağrısıyla olur (`LabMateRepository.saveProject` FD-1-revize yeniden-yazım
     * koruması ile).
     */
    fun ekle(
        project: Project,
        tarih: String,
        action: String,
        kim: String,
        target: String,
        detay: String,
        cihaz: String = CIHAZ_TABLET,
        isEmergency: Boolean
    ): JsonObject {
        synchronized(this) {
            val gecmis = okuKopya(project)
            val previousHash = sonHash(project)
            val kayit = JsonObject().apply {
                addProperty("tarih", tarih)
                addProperty("kim", kim)
                addProperty("action", action)
                addProperty("target", target)
                addProperty("detay", detay)
                addProperty("cihaz", cihaz)
                addProperty("previousHash", previousHash)
                addProperty(
                    "currentHash",
                    masaustuHash(tarih, action, kim, target, detay, previousHash, isEmergency)
                )
                addProperty("isEmergency", isEmergency)
            }
            gecmis.add(kayit)
            project.setExtra(ALAN, gecmis)
            return kayit
        }
    }
}
