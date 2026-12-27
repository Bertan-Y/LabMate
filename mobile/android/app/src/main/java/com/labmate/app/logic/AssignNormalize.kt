package com.labmate.app.logic

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.stream.JsonReader
import com.labmate.app.data.Project
import com.labmate.app.data.TodoItem
import java.io.StringReader
import java.util.Locale

/**
 * Atama / ünvan normalizasyonu (G1–G6) — masaüstü birebir portu.
 *
 * Kaynaklar:
 *  - `core/uyeler.py`: UNVAN_ON_EKLERI, unvani_temizle, string_to_uyeler,
 *    display_ad, display_liste, ad_normalize, ad_eslesir
 *  - `core/backend_web.py:47-118`: _metin_deger, _kendi_adim, _dedupe_adlar,
 *    _unvansiz_metin, _kisi_adlari, _atanabilir_kisiler, _normalize_assigned_to
 *  - `core/panels_proje.py:33-41,294,313,331-332`: _gorev_adlari, _todo_listele,
 *    _todo_ekle, _todo_tick
 *  - `ui/js/core.js:40-76`: AD_UNVAN_PREFIX, adTemizAd, adNorm, adListeTemizle, esc
 */
object AssignNormalize {

    const val BEN = "Ben"
    const val BELIRTILMEDI = "Belirtilmedi"
    const val BOS_GORUNUM = "-"

    /** `core/uyeler.py::UNVAN_ON_EKLERI` ↔ `ui/js/core.js::AD_UNVAN_PREFIX` — 21 öğe, sıra duyarlı. */
    val AD_UNVAN_PREFIX: List<String> = listOf(
        "Prof. Dr. ", "Doç. Dr. ", "Dr. Öğr. Üyesi ", "Yrd. Doç. Dr. ",
        "Prof. ", "Doç. ", "Yrd. Doç. ",
        "Arş. Gör. ", "Öğr. Gör. ", "Uzm. ", "Dr. ", "Öğrenci ",
        "Prof. Dr.", "Doç. Dr.", "Dr. Öğr. Üyesi", "Yrd. Doç. Dr.",
        "Arş. Gör.", "Öğr. Gör.", "Uzm.", "Dr.", "Öğrenci",
    )

    private val gson = Gson()

    // ── isim yardımcıları (uyeler.py) ────────────────────────────────────────

    /** `core/backend_web.py:47` — yalnız String kabul eder, kırpılmış döner. */
    fun metinDeger(deger: Any?): String = (deger as? String)?.trim() ?: ""

    /** `core/uyeler.py:11 unvani_temizle` — ilk eşleşen unvan öneki atılır. */
    fun adTemizAd(s: Any?): String {
        val temiz = metinDeger(s)
        if (temiz.isEmpty()) return ""
        val kucuk = temiz.lowercase(Locale.ROOT)
        for (onEk in AD_UNVAN_PREFIX) {
            if (kucuk.startsWith(onEk.lowercase(Locale.ROOT))) {
                return temiz.substring(onEk.length).trim()
            }
        }
        return temiz
    }

    /** `core/uyeler.py:79 ad_normalize` — unvan temiz + casefold + U+0307 atma + kırpma. */
    fun adNorm(s: Any?): String =
        adTemizAd(s)
            .lowercase(Locale.ROOT)
            .replace("\u0307", "")
            .replace("ß", "ss")
            .trim()

    /** `core/uyeler.py:85 ad_eslesir` */
    fun adEslesir(a: Any?, b: Any?): Boolean {
        val sa = metinDeger(a)
        val sb = metinDeger(b)
        if (sa.isEmpty() || sb.isEmpty()) return false
        val na = adNorm(sa)
        val nb = adNorm(sb)
        if (na.isEmpty() || nb.isEmpty()) return false
        if (sa == sb) return true
        return na == nb
    }

    /** `core/uyeler.py:45 display_ad` — yalnız dict {ad: ...} okur. */
    fun displayAd(u: Any?): String {
        val m = u as? Map<*, *> ?: return ""
        return metinDeger(m["ad"])
    }

    /** `core/uyeler.py:51 display_liste` */
    fun displayListe(uyeler: List<*>?): String {
        val liste: List<*> = uyeler ?: emptyList<Any?>()
        return liste.mapNotNull { u -> displayAd(u).takeIf { ad -> ad.isNotEmpty() } }
            .joinToString(", ")
    }

    /** `core/uyeler.py:22 _unvan_ayir` — unvan ve adı ayırır. */
    fun unvanAyir(metin: String): Pair<String, String> {
        val kucuk = metin.lowercase(Locale.ROOT)
        for (onEk in AD_UNVAN_PREFIX) {
            if (kucuk.startsWith(onEk.lowercase(Locale.ROOT))) {
                val ad = metin.substring(onEk.length).trim()
                if (ad.isNotEmpty()) return onEk.trim() to ad
            }
        }
        return "" to metin
    }

    /** `core/uyeler.py:32 string_to_uyeler` — virgül-string → {ad, unvan} kayıtları. */
    fun stringToUyeler(s: Any?): List<Map<String, String>> {
        val metin = metinDeger(s)
        if (metin.isEmpty()) return emptyList()
        return metin.split(",").mapNotNull { parca ->
            val p = parca.trim()
            if (p.isEmpty()) return@mapNotNull null
            val (unvan, ad) = unvanAyir(p)
            mapOf("ad" to ad, "unvan" to unvan)
        }
    }

    /** `core/backend_web.py:64 _dedupe_adlar` — sıra korunur, boş/tekrar atlanır. */
    fun dedupeAdlar(adlar: List<Any?>?): List<String> {
        val gorulen = HashSet<String>()
        val sonuc = ArrayList<String>()
        for (ad in adlar ?: emptyList()) {
            val t = metinDeger(ad)
            val anahtar = adNorm(t)
            if (t.isEmpty() || anahtar.isEmpty()) continue
            if (!gorulen.add(anahtar)) continue
            sonuc.add(t)
        }
        return sonuc
    }

    /** `ui/js/core.js:65 adListeTemizle` — önce unvan temizle, sonra sıralı dedupe. */
    fun adListeTemizle(list: List<Any?>?): List<String> =
        dedupeAdlar((list ?: emptyList()).map { adTemizAd(it) })

    /** `core/backend_web.py:77 _unvansiz_metin` — virgül-string'i unvansız+dedupe edip geri yazar. */
    fun unvansizMetin(metin: Any?): String {
        val m = metinDeger(metin)
        if (m.isEmpty()) return ""
        val parcalar = m.split(",").map { adTemizAd(it) }
        return dedupeAdlar(parcalar).joinToString(", ")
    }

    /**
     * `core/backend_web.py:85 _kisi_adlari` — kaynakta unvan temiz, "ben" ve
     * kendi adı hariç. Kayıt dict değilse (`display_ad` → "") düşer.
     */
    fun kisiAdlari(kaynak: Any?, kendiAdim: String?): List<String> {
        val liste = kaynak as? List<*> ?: return emptyList()
        val kendi = metinDeger(kendiAdim)
        val adlar = ArrayList<String>()
        for (u in liste) {
            val ad = adTemizAd(displayAd(u))
            if (ad.isEmpty() || adNorm(ad) == "ben") continue
            if (kendi.isNotEmpty() && adEslesir(ad, kendi)) continue
            adlar.add(ad)
        }
        return adlar
    }

    /** `core/backend_web.py:97 _atanabilir_kisiler` — uyeler, boşsa arastirmacilar; dedupe. */
    fun atanabilirKisiler(uyeler: Any?, arastirmacilar: Any? = "", kendiAdim: String? = ""): List<String> {
        var adlar = kisiAdlari(uyeler, kendiAdim)
        if (adlar.isEmpty()) {
            adlar = kisiAdlari(stringToUyeler(arastirmacilar), kendiAdim)
        }
        return dedupeAdlar(adlar)
    }

    // ── atama normalizasyonu (backend_web.py / panels_proje.py) ─────────────

    /** `core/backend_web.py:104 _normalize_assigned_to` — depoya yazılacak biçim. */
    fun normalizeAssignedTo(deger: Any?, kendiAdim: String?): List<String> {
        val liste: List<*> = when (deger) {
            is String -> deger.split(",")
            is List<*> -> deger
            is Array<*> -> deger.toList()
            else -> return emptyList()
        }
        val kendi = metinDeger(kendiAdim)
        val kendiNorm = adNorm(kendi)
        val sonuc = ArrayList<String>()
        for (eleman in liste) {
            val ad = adTemizAd(eleman)
            if (ad.isEmpty()) continue
            if (kendiNorm.isNotEmpty() && adNorm(ad) == "ben") {
                sonuc.add(kendi)
            } else {
                sonuc.add(ad)
            }
        }
        return dedupeAdlar(sonuc)
    }

    /** `core/panels_proje.py:33 _gorev_adlari` — JSON-dizi-string açıp normalize eder. */
    fun gorevAdlari(deger: Any?, kendiAdim: String?): List<String> {
        var g = deger
        if (g is String) {
            val metin = g.trim()
            if (metin.startsWith("[") && metin.endsWith("]")) {
                // python json.loads başarısızsa deger = None (→ []), metin değil.
                g = if (!sikuDizgiMetni(metin)) {
                    null
                } else {
                    try {
                        gson.fromJson(metin, Array<Any?>::class.java)
                    } catch (e: Exception) {
                        null
                    }
                }
            }
        }
        return normalizeAssignedTo(g, kendiAdim)
    }

    /**
     * Katı (non-lenient) JSON dizi denetimi — `json.loads` başarısızlık davranışının karşılığı.
     * Gson `fromJson` varsayılan olarak lenient olduğu için `[abc]` gibi geçersiz metinleri
     * sessizce kabul ederdi; masaüstü `[]` döndürür.
     */
    private fun sikuDizgiMetni(metin: String): Boolean {
        val okuyucu = JsonReader(StringReader(metin))
        return try {
            okuyucu.isLenient = false
            okuyucu.beginArray()
            while (okuyucu.hasNext()) okuyucu.skipValue()
            okuyucu.endArray()
            true
        } catch (e: Exception) {
            false
        } finally {
            try { okuyucu.close() } catch (_: Exception) { }
        }
    }

    /** `panels_proje.py:293-295 _todo_listele` — `", ".join(...)`; boşsa `-`. */
    fun listeGorunumu(deger: Any?, kendiAdim: String?): String =
        gorevAdlari(deger, kendiAdim).joinToString(", ").ifEmpty { BOS_GORUNUM }

    /** `panels_proje.py:331-332 _todo_tick` — `", ".join(...)`; boşsa `Belirtilmedi`. */
    fun tamamlayanMetni(kim: Any?, kendiAdim: String?): String =
        gorevAdlari(kim, kendiAdim).joinToString(", ").ifEmpty { BELIRTILMEDI }

    // ── kendi adı (backend_web.py:51 _kendi_adim) ───────────────────────────

    /**
     * Android karşılığı: `ayarlar["user_name"]` yok. Kaynak önceliği:
     *  1. `uyeler[]` kaydındaki `email` == oturum e-postası → o kaydın `ad`ı
     *     (masaüstündeki gerçek ad — çapraz platform kimliği için tek doğru yol)
     *  2. e-posta yerel kısmı (`ad@x.com` → `ad`)
     *  3. boş
     */
    fun kendiAdim(proje: Project?, eposta: String?): String {
        val posta = metinDeger(eposta)
        if (posta.isEmpty()) return ""
        for (kayit in uyelerAday(proje)) {
            val email = metinDeger(kayit["email"])
            if (email.isNotEmpty() && email.equals(posta, ignoreCase = true)) {
                val ad = adTemizAd(kayit["ad"])
                if (ad.isNotEmpty()) return ad
            }
        }
        val yerel = posta.substringBefore('@').trim()
        return if (yerel.isEmpty()) "" else adTemizAd(yerel)
    }

    // ── proje köprüleri (§7.3 payload + §4.1 KÖPRÜ) ─────────────────────────

    private fun extras(proje: Project?): Map<String, com.google.gson.JsonElement> =
        proje?.getExtra() ?: emptyMap()

    private fun extrasMetin(proje: Project?, anahtar: String): String {
        val el = extras(proje)[anahtar] ?: return ""
        return if (el.isJsonPrimitive) el.asString else ""
    }

    /** `uyeler[] {ad,unvan,email,rol}` (masaüstü, bilinmeyen alan) kayıtları. */
    private fun uyelerKayit(proje: Project?): List<Map<String, String>> {
        val dizi = extras(proje)["uyeler"] as? JsonArray ?: return emptyList()
        return dizi.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun alan(ad: String): String =
                o.get(ad)?.takeIf { it.isJsonPrimitive }?.asString ?: ""
            mapOf(
                "ad" to alan("ad"),
                "unvan" to alan("unvan"),
                "email" to alan("email"),
                "rol" to alan("rol"),
            )
        }
    }

    /** Android `ortaklar: List<String>` — masaüstü `uyeler` şemasına köprülenir. */
    private fun ortaklarKayit(proje: Project?): List<Map<String, String>> =
        (proje?.ortaklar ?: emptyList()).mapNotNull { ad ->
            val t = metinDeger(ad)
            if (t.isEmpty()) null else mapOf("ad" to t, "unvan" to "", "email" to "", "rol" to "member")
        }

    /** `uyeler` + `ortaklar` birleşimi (bkz. rapor: Android'de `uyeler` bilinmeyen alan). */
    private fun uyelerAday(proje: Project?): List<Map<String, String>> =
        uyelerKayit(proje) + ortaklarKayit(proje)

    /** `backend_web.py:1003-1014 _send_dashboard_data` payload portu. */
    fun atanabilirKisilerPayload(proje: Project?, kendiAdim: String?): List<String> {
        var uyeler = uyelerAday(proje)
        if (uyeler.isEmpty()) uyeler = stringToUyeler(extrasMetin(proje, "arastirmacilar"))
        val arastirmacilarStr = unvansizMetin(
            displayListe(uyeler).ifEmpty { extrasMetin(proje, "arastirmacilar") }
        )
        return atanabilirKisiler(uyeler, arastirmacilarStr, kendiAdim)
    }

    /** Atama adaylarının gösterim metni (masaüstündeki `arastirmacilar` payload'ı). */
    fun arastirmacilarGorunumu(proje: Project?): String {
        var uyeler = uyelerAday(proje)
        if (uyeler.isEmpty()) uyeler = stringToUyeler(extrasMetin(proje, "arastirmacilar"))
        return unvansizMetin(displayListe(uyeler).ifEmpty { extrasMetin(proje, "arastirmacilar") })
    }

    // ── görev yazım köprüsü (§4.1 KÖPRÜ: assignee ↔ assigned_to) ────────────

    /** Kaynak liste: `assigned_to` yoksa Android'in `assignee` metninden türetilir. */
    @Suppress("SENSELESS_COMPARISON")
    fun atamaKaynagi(g: TodoItem): Any? =
        if (g.assignedTo != null && g.assignedTo.isNotEmpty()) g.assignedTo else g.assignee

    /** Liste görünümü: tamamlandıysa `completed_by`, değilse atama (panels_proje.py:293-295). */
    fun gorevGorunumu(g: TodoItem, kendiAdim: String?): String =
        listeGorunumu(if (g.done) g.completedBy else atamaKaynagi(g), kendiAdim)

    /**
     * Tek görevin normalizasyonu — `save_yapilacak_html` + `_todo_tick` mantığı.
     * Asla veri üretmez/temizlemez: boşsa boş kalır.
     */
    @Suppress("SENSELESS_COMPARISON")
    fun goreviNormalizeEt(g: TodoItem, kendiAdim: String?): TodoItem {
        val tamamHam = g.completedBy
        val atanan = gorevAdlari(atamaKaynagi(g), kendiAdim)
        val tamamlayan = if (tamamHam.isNullOrBlank()) {
            ""
        } else {
            gorevAdlari(tamamHam, kendiAdim).joinToString(", ")
        }
        val assignee = atanan.joinToString(", ")
        val yeni = CopyOnWriteArrayListOf(atanan)
        if (yeni == g.assignedTo && tamamlayan == g.completedBy && assignee == g.assignee) return g
        return g.copy(assignedTo = yeni, completedBy = tamamlayan, assignee = assignee)
    }

    /**
     * Tüm liste + tamamlama geçişleri (`_todo_tick`).
     * [eskiGorevler] yoksa geçiş algılanamaz → yalnız normalizasyon uygulanır.
     */
    fun gorevListesiniNormalizeEt(
        yeniGorevler: List<TodoItem>,
        eskiGorevler: List<TodoItem>?,
        kendiAdim: String?,
    ): List<TodoItem> {
        val eskiMap = eskiGorevler?.associateBy { it.id }
        return yeniGorevler.map { g ->
            val e = eskiMap?.get(g.id)
            val tamamlandi = g.done && e?.done != true
            val geriAcildi = !g.done && e?.done == true
            val kendi = metinDeger(kendiAdim)
            val temel = goreviNormalizeEt(g, kendi)
            val tamamlayan = when {
                geriAcildi -> ""
                tamamlandi && temel.completedBy.isBlank() -> tamamlayanMetni(kendi, kendi)
                else -> temel.completedBy
            }
            if (tamamlayan == temel.completedBy) temel
            else temel.copy(completedBy = tamamlayan)
        }
    }

    private fun CopyOnWriteArrayListOf(deger: List<String>): java.util.concurrent.CopyOnWriteArrayList<String> =
        java.util.concurrent.CopyOnWriteArrayList(deger)
}
