package com.labmate.app.logic

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Envanter Drive hedef secimi — Faz 20 (FD-2).
 *
 * Masaustu `p["envanter_paylasim"]` referansi (`share.py:500-504`, join ile
 * `envanter_ref.json`'dan yazilir) Android'in bilesen modelinde **alan olarak
 * yoktur**; proje koku bilinmeyen alan olarak korundugu icin proje JSON'undan
 * okunur ve Drive hedefi olarak kullanilir.
 *
 * Kaynak portlari:
 *   - `core/backend_web.py:592-606` `_env_paylasim_refleri`
 *   - `core/backend_web.py:608-620` `_env_paylasim_hedefleri`
 *   - `core/backend_web.py:730-778` `_env_remote_yukle` (plan + `gorulen` dedup)
 *   - `core/backend_web.py:622-661` `_env_remote_hedefleri` (cekme kaynaklari)
 *
 * Bu sinif **safdir**: Android/Drive bagimliligi yoktur; yalnizca hedef listesi
 * uretir. Boylece hedef eslesmesi ag olmadan test edilir.
 */

/** Proje kokunden okunan `envanter_paylasim` referansi. */
data class EnvanterPaylasimRef(
    /** Sahip proje id'si — masadaki `p["id"]` karsiligi (bos ise ref kullanilmaz). */
    val pid: String,
    /** `lab_klasor_id` — `kapsam="lab"` iceriginin yazildigi Drive klasoru. */
    val labKlasorId: String = "",
    /** `proje_klasor_id` — `<pid>` iceriginin yazildigi Drive klasoru. */
    val projeKlasorId: String = "",
    /** `envanter_kok_id` — `envanter` kok klasoru; kendi hedef aramasi icin yedek. */
    val envanterKokId: String = "",
)

/**
 * Drive klasoru <-> yerel envanter hedefi eslesmesi.
 *
 * [yerelHedef] masaustu `hedef` degeridir: `"lab"` (kapsam lab) veya bir proje
 * pid'i; karsiligi dosya `ENV_ROOT/<lab|projeler/<pid>>/envanter.json`.
 * [klasorId] hedefin Drive klasor kimligidir (push'ta parent, pull'da kaynak).
 */
data class EnvanterDriveHedef(val klasorId: String, val yerelHedef: String)

object EnvanterDriveHedefleri {

    /** Proje JSON koku anahtari (`share.py:500`). */
    const val ALAN = "envanter_paylasim"

    private const val LAB_KLASOR = "lab_klasor_id"
    private const val PROJE_KLASOR = "proje_klasor_id"
    private const val KOK_KLASOR = "envanter_kok_id"

    /**
     * Proje JSON metninden `envanter_paylasim` referansini okur.
     *
     * Bozuk JSON, alan yokluğu veya **bos pid** durumunda `null` doner
     * (masaustu `_env_paylasim_refleri` `if pid:` kapisi).
     */
    fun refOku(projeJson: String, pid: String): EnvanterPaylasimRef? {
        val kok = try {
            JsonParser.parseString(projeJson)
        } catch (e: Exception) {
            null
        } ?: return null
        if (!kok.isJsonObject) return null
        return refOku(kok.asJsonObject.get(ALAN), pid)
    }

    /** [envanter_paylasim] elemanindan (varsa) referansi cikarir. */
    fun refOku(eleman: JsonElement?, pid: String): EnvanterPaylasimRef? {
        val hedefPid = pid.trim()
        if (hedefPid.isEmpty()) return null
        if (eleman == null || !eleman.isJsonObject) return null
        val o = eleman.asJsonObject
        val ref = EnvanterPaylasimRef(
            pid = hedefPid,
            labKlasorId = metin(o, LAB_KLASOR),
            projeKlasorId = metin(o, PROJE_KLASOR),
            envanterKokId = metin(o, KOK_KLASOR),
        )
        // Uc id de bos/bilinmiyorsa kullanilacak hedef yoktur.
        if (ref.labKlasorId.isEmpty() && ref.projeKlasorId.isEmpty() && ref.envanterKokId.isEmpty()) {
            return null
        }
        return ref
    }

    /**
     * Masaustu `_env_paylasim_hedefleri()` (`backend_web.py:608-620`) portu:
     * `lab_klasor_id` -> yerel `lab` hedefi, `proje_klasor_id` -> yerel `<pid>`
     * hedefi. Klasor id'leri tum projeler arasinda **tekil**dir (masadaki
     * `gorulen` kumesi); ayni klasor ikinci kez eklenmez.
     *
     * `envanter_kok_id` dosya parent'i olarak kullanilmaz — masaustu de
     * kullanmaz; yalnizca kendi hedef aramasi icin [kokIdleri] ile doner.
     */
    fun paylasimHedefleri(refler: List<EnvanterPaylasimRef>): List<EnvanterDriveHedef> {
        val sonuc = ArrayList<EnvanterDriveHedef>(refler.size * 2)
        val gorulen = HashSet<String>(refler.size * 2)
        for (ref in refler) {
            if (ref.pid.isEmpty()) continue
            val lab = ref.labKlasorId
            if (lab.isNotEmpty() && gorulen.add(lab)) {
                sonuc.add(EnvanterDriveHedef(lab, InventoryStore.KAPSAM_LAB))
            }
            val proje = ref.projeKlasorId
            if (proje.isNotEmpty() && gorulen.add(proje)) {
                sonuc.add(EnvanterDriveHedef(proje, ref.pid))
            }
        }
        return sonuc
    }

    /**
     * `envanter_kok_id` adaylari (ilk gecen once): kendi `envanter` klasoru
     * bulunamadiginda kendi hedef agacinin bakilacagi klasor.
     */
    fun kokIdleri(refler: List<EnvanterPaylasimRef>): List<String> =
        refler.mapNotNull { it.envanterKokId.ifBlank { null } }.distinct()

    /**
     * Masaustu `_env_remote_yukle` `gorulen` dedup'u (`:767-770`) portu:
     * **once kendi** hedefleri, sonra paylasim hedefleri; ayni Drive klasorune
     * ikinci yazim yapilmaz (ilk hedef kazanir).
     *
     * Deger: Drive parent klasor id -> yerel hedef. Icerik cagirici tarafindan
     * hedefe gore okunur; icerigi olmayan hedefler cagirici tarafindan one
     * filtrelenir (masaustu `icerik is None: continue`).
     */
    fun pushPlani(
        kendi: List<EnvanterDriveHedef>,
        paylasim: List<EnvanterDriveHedef>,
    ): LinkedHashMap<String, String> {
        val plan = LinkedHashMap<String, String>(kendi.size + paylasim.size)
        for (hedef in kendi) plan.putIfAbsent(hedef.klasorId, hedef.yerelHedef)
        for (hedef in paylasim) plan.putIfAbsent(hedef.klasorId, hedef.yerelHedef)
        return plan
    }

    private fun metin(o: JsonObject, anahtar: String): String =
        o.get(anahtar)?.takeIf { it.isJsonPrimitive }?.asString?.trim() ?: ""
}
