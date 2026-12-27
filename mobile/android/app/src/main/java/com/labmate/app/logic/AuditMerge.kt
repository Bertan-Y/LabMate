package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * FD-1-revize (Faz 19) — denetim izi ekranının **saf** birleştirme katmanı.
 *
 * İki kaynak union edilir:
 *  1. Proje `islem_gecmisi` listesi — masaüstü kayıtları + Android'in
 *     [IslemGecmisi] üzerinden eklediği kayıtlar (`cihaz = "Tablet"`).
 *  2. Yerel `audit_<id>.log.enc` / `.log.txt` zinciri (21 CFR dual-write,
 *     korunur; `AuditLogger.readLogs`).
 *
 * Kurallar:
 *  - **Dedupe:** aynı `currentHash` tek görünür; ayrıca aynı
 *    `(tarih, action, target, detay)` içerik-anaharı da eşleşme sayılır —
 *    çünkü `logAction` aynı zaman damgasıyla hem yerel hem `islem_gecmisi`
 *    kaydını üretir ama `kim`/zincir farklı olduğundan hash'leri farklıdır.
 *    Öncelik her zaman `islem_gecmisi`'ndedir.
 *  - **Sıralama:** `tarih` (`dd.MM.yyyy HH:mm:ss`) parse edilerek DESC.
 *    Parse edilemeyen tarihler en sona düşer.
 *  - **Doğrulama:** `islem_gecmisi` kayıtlarında zincir doğrulaması yapılır
 *    (yeniden hesap + önceki `currentHash` ↔ `previousHash` bağlantısı);
 *    bozuk kayıt **silinmez**, `hashGecerli = false` ile işaretlenir (UI
 *    "⚠ doğrulanamıyor" rozeti gösterir).
 *
 * Bu dosya **safdır**: Context / android.* bağımlılığı yok → birim testiyle
 * doğrudan sınanır.
 */
data class AuditSatir(
    val tarih: String,
    val kim: String,
    val action: String,
    val target: String,
    val detay: String,
    val cihaz: String,
    val previousHash: String,
    val currentHash: String,
    val isEmergency: Boolean,
    /** "islem_gecmisi" ya da "yerel" — UI kaynak etiketi. */
    val kaynak: String,
    /** true/false: yeniden-hesap + zincir bağlantısı; yerel kayıtlarda kendi zinciri. */
    val hashGecerli: Boolean
) {
    companion object {
        const val KAYNAK_ISLEM = "islem_gecmisi"
        const val KAYNAK_YEREL = "yerel"
    }
}

object AuditMerge {

    /** Masaüstü tarih biçimi — `window.py:764` `%d.%m.%Y %H:%M:%S`. */
    val TARIH_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")

    /** Sıralama anahtarı; parse edilemezse null (en sona düşer). */
    fun parseTarihEpoch(tarih: String?): Long? {
        if (tarih.isNullOrBlank()) return null
        return try {
            LocalDateTime.parse(tarih.trim(), TARIH_FORMAT)
                .toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    /** İçerik-anaharı — aynı `logAction` çağrısının yerel+ayna kayıtlarını eşler. */
    fun icerikAnahtari(row: AuditSatir): String =
        "${row.tarih}|${row.action}|${row.target}|${row.detay}"

    /**
     * `islem_gecmisi` JSON dizisini satırlara çevirir + zincir doğrulaması.
     * Bozuk/eksik girdiler atlanmaz (okunabilir kadarıyla); sadece alanlar
     * boş string'e düşer ve `hashGecerli = false` olur.
     */
    fun fromIslemGecmisi(array: JsonArray?): List<AuditSatir> {
        val result = mutableListOf<AuditSatir>()
        if (array == null) return result
        var oncekiHash: String? = null
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val tarih = str(obj, "tarih")
            val kim = str(obj, "kim")
            val action = str(obj, "action")
            val target = str(obj, "target")
            val detay = str(obj, "detay")
            val cihaz = str(obj, "cihaz")
            val previousHash = str(obj, "previousHash")
            val currentHash = str(obj, "currentHash")
            val isEmergency = obj.get("isEmergency")
                ?.takeIf { it.isJsonPrimitive }
                ?.let { runCatching { it.asBoolean }.getOrNull() } ?: false

            val hashUyarir = currentHash.isNotBlank() && currentHash ==
                IslemGecmisi.masaustuHash(tarih, action, kim, target, detay, previousHash, isEmergency)
            val baglantiUyarir = oncekiHash == null || previousHash == oncekiHash

            result.add(
                AuditSatir(
                    tarih = tarih,
                    kim = kim,
                    action = action,
                    target = target,
                    detay = detay,
                    cihaz = cihaz,
                    previousHash = previousHash,
                    currentHash = currentHash,
                    isEmergency = isEmergency,
                    kaynak = AuditSatir.KAYNAK_ISLEM,
                    hashGecerli = hashUyarir && baglantiUyarir
                )
            )
            oncekiHash = currentHash.ifBlank { oncekiHash }
        }
        return result
    }

    /**
     * Yerel [AuditLogger.AuditEntry] listesini satırlara çevirir.
     * Yerel zincirin hash formülü masaüstünden farklıdır (`true`/`false`,
     * `user = Build.MODEL`) → yeniden hesap [AuditLogger.entryHash] ile yapılır.
     */
    fun fromYerel(entries: List<AuditLogger.AuditEntry>): List<AuditSatir> {
        val result = mutableListOf<AuditSatir>()
        var oncekiHash: String? = null
        for (e in entries) {
            val hashUyarir = e.currentHash.isNotBlank() && e.currentHash == AuditLogger.entryHash(e)
            val baglantiUyarir = (oncekiHash == null && e.previousHash == IslemGecmisi.BASLANGIC_HASH) ||
                (oncekiHash != null && e.previousHash == oncekiHash)
            result.add(
                AuditSatir(
                    tarih = e.timestamp,
                    kim = e.user,
                    action = e.action,
                    target = e.target,
                    detay = e.details,
                    cihaz = IslemGecmisi.CIHAZ_TABLET,
                    previousHash = e.previousHash,
                    currentHash = e.currentHash,
                    isEmergency = e.isEmergency,
                    kaynak = AuditSatir.KAYNAK_YEREL,
                    hashGecerli = hashUyarir && baglantiUyarir
                )
            )
            oncekiHash = e.currentHash.ifBlank { oncekiHash }
        }
        return result
    }

    /**
     * Union + dedupe + DESC sıralama. Öncelik [islemSatirlari] tarafındadır;
     * [yerelSatirlari] içindeki eşleşen kayıtlar elenir, kalanlar korunur.
     */
    fun union(islemSatirlari: List<AuditSatir>, yerelSatirlari: List<AuditSatir>): List<AuditSatir> {
        val hashler = islemSatirlari.mapNotNull { it.currentHash.takeIf(String::isNotBlank) }.toSet()
        val icerikler = islemSatirlari.map(::icerikAnahtari).toSet()
        val suzulmusYerel = yerelSatirlari.filter { satir ->
            (satir.currentHash.isBlank() || satir.currentHash !in hashler) &&
                icerikAnahtari(satir) !in icerikler
        }
        return (islemSatirlari + suzulmusYerel).sortedByDescending { satir ->
            parseTarihEpoch(satir.tarih) ?: Long.MIN_VALUE
        }
    }

    private fun str(obj: JsonObject, key: String): String {
        val element = obj.get(key) ?: return ""
        if (!element.isJsonPrimitive) return ""
        return element.asString ?: ""
    }
}
