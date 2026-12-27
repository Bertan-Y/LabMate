package com.labmate.app.data

import com.labmate.app.logic.InventoryStore
import java.time.LocalDate

/**
 * `InventoryStore` 16 alanli Turkce semasinin UI saricisi.
 *
 * `ham` orijinal kayit haritasidir; `guncelle`/`azalt` gibi store cagrilari
 * yalnizca uzerinden yapilir, boylece yazma sirasinda alan kaybi olmaz.
 */
data class EnvanterKayit(
    val ham: Map<String, Any?>,
    val eid: String,
    val ad: String,
    val miktar: Double,
    val birim: String,
    val skt: String,
    val saklamaKosulu: String,
    val lokasyon: String,
    val uyariEsigi: Double,
    val notlar: String,
    val tarih: String,
    val kapsam: String,
    val sahip: String,
    val projeIds: List<String>,
    val bagliProjeler: List<String>,
    val olusturma: String,
    val guncelleme: String,
    val kaynak: String,
    val silindi: String?,
    val molAgirligi: Double? = null
) {
    val labKapsami: Boolean get() = kapsam == InventoryStore.KAPSAM_LAB

    /** Masaustu `envDusukStokMu` / `es.uyari_gerekir` ile ayni davranis. */
    val uyariGerekir: Boolean get() = InventoryStore.uyariGerekir(ham)

    val sktGecmis: Boolean
        get() {
            val t = skt.trim()
            if (t.isEmpty()) return false
            return try {
                LocalDate.parse(t).isBefore(LocalDate.now())
            } catch (e: Exception) {
                false
            }
        }

    fun baglaGerekir(projePid: String): Boolean =
        projePid.isNotEmpty() && projePid !in bagliProjeler && projePid !in projeIds

    fun bagliMu(projePid: String): Boolean = projePid in bagliProjeler

    fun duzenlenebilirAlanlar(): Map<String, Any?> = buildMap {
        put("ad", ad)
        put("miktar", miktar)
        put("birim", birim)
        put("skt", skt)
        put("saklama_kosulu", saklamaKosulu)
        put("lokasyon", lokasyon)
        put("uyari_esigi", uyariEsigi)
        put("notlar", notlar)
        put("tarih", tarih)
        if (molAgirligi != null) put("mol_agirligi", molAgirligi)
    }.filterKeys { it in InventoryStore.GUNCELLE_ALANLARI }

    companion object {
        fun metin(deger: Any?): String = deger?.toString() ?: ""

        fun sayi(deger: Any?, varsayilan: Double = 0.0): Double {
            val cozuldu = when (deger) {
                null -> null
                is Number -> deger.toDouble()
                is Boolean -> if (deger) 1.0 else 0.0
                else -> deger.toString().trim().replace(",", ".").toDoubleOrNull()
            }
            return if (cozuldu != null && cozuldu.isFinite()) cozuldu else varsayilan
        }

        fun liste(deger: Any?): List<String> = when (deger) {
            null -> emptyList()
            is String -> listOf(deger).mapNotNull { it.trim().ifEmpty { null } }
            is Collection<*> -> deger.mapNotNull { it?.toString()?.trim()?.ifEmpty { null } }.distinct()
            else -> emptyList()
        }

        fun from(kayit: Map<String, Any?>): EnvanterKayit = EnvanterKayit(
            ham = kayit,
            eid = metin(kayit["eid"]).trim(),
            ad = metin(kayit["ad"]).trim(),
            miktar = sayi(kayit["miktar"]),
            birim = metin(kayit["birim"]).trim(),
            skt = metin(kayit["skt"]).trim(),
            saklamaKosulu = metin(kayit["saklama_kosulu"]).trim(),
            lokasyon = metin(kayit["lokasyon"]).trim(),
            uyariEsigi = sayi(kayit["uyari_esigi"]),
            notlar = metin(kayit["notlar"]),
            tarih = metin(kayit["tarih"]).trim(),
            kapsam = metin(kayit["kapsam"]).trim().ifEmpty { InventoryStore.KAPSAM_PROJE },
            sahip = metin(kayit["sahip"]).trim(),
            projeIds = liste(kayit["proje_ids"]),
            bagliProjeler = liste(kayit["bagli_projeler"]),
            olusturma = metin(kayit["olusturma"]),
            guncelleme = metin(kayit["guncelleme"]),
            kaynak = metin(kayit["kaynak"]),
            silindi = metin(kayit["silindi"]).trim().ifEmpty { null },
            molAgirligi = (kayit["mol_agirligi"] ?: kayit["mw"] ?: kayit["molecular_weight"])?.let {
                val s = it.toString().trim().replace(",", ".")
                s.toDoubleOrNull()
            }
        )

        /** Tum kayitlar (tombstone'lar haric) — `tumunuOku()` karsiligi. */
        fun hepsi(): List<EnvanterKayit> = InventoryStore.tumunuOku().values.map { from(it) }

        /** Masaustu `_gorunur_envanterler(pid=None)` — yalniz lab kapsami kayitlari. */
        fun labKayitlari(): List<EnvanterKayit> = hepsi().filter { it.labKapsami }

        /** Masaustu `_gorunur_envanterler(pid)` — `es.gorunur(k, pid)` filtresi. */
        fun gorunurOlanlar(projePid: String): List<EnvanterKayit> {
            if (projePid.isBlank()) return labKayitlari()
            return hepsi().filter { InventoryStore.gorunur(it.ham, projePid) }
        }

        /** Yalniz bu projeye ait (lab kapsami haric) envanter kayitlari. */
        fun projeKayitlari(projePid: String): List<EnvanterKayit> {
            if (projePid.isBlank()) return emptyList()
            return hepsi().filter { !it.labKapsami && InventoryStore.gorunur(it.ham, projePid) }
        }

        /**
         * `Ingredient.inventoryId` -> store kaydi. Id once 32-hex'e cevrilir
         * (migration `InventoryItem.id` tirelerini atar), bulunamazsa ada gore aranir.
         */
        fun bul(kayitlar: List<EnvanterKayit>, envId: String?, ad: String): EnvanterKayit? {
            val hamId = envId?.trim() ?: ""
            if (hamId.isNotEmpty()) {
                val hex = hamId.replace("-", "")
                kayitlar.firstOrNull { it.eid == hamId || it.eid == hex }?.let { return it }
            }
            val hedefAd = ad.trim()
            if (hedefAd.isEmpty()) return null
            return kayitlar.firstOrNull { it.ad.equals(hedefAd, ignoreCase = true) }
        }
    }
}
