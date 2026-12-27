package com.labmate.app.logic

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.labmate.app.data.InventoryItem
import com.labmate.app.data.Project
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * LabMate şifresiz envanter deposu — masaustu `core/envanter_store.py` portu.
 *
 * Dosya duzeni:
 *   ENV_ROOT/lab/envanter.json            -> lab kapsami kayitlari
 *   ENV_ROOT/projeler/<pid>/envanter.json -> proje ozel kayitlari
 *
 * Her dosya {"kayitlar": [...]} dict'i; UTF-8, indent=2, atomik yazim
 * (temp + rename). API **senkron**tur; UI katmani Dispatchers.IO ile sarar.
 */
object InventoryStore {

    const val KAPSAM_LAB = "lab"
    const val KAPSAM_PROJE = "proje"

    val GUNCELLE_ALANLARI: Set<String> = setOf(
        "kapsam", "ad", "miktar", "birim", "skt", "saklama_kosulu", "lokasyon",
        "uyari_esigi", "notlar", "tarih", "proje_ids", "bagli_projeler", "silindi",
        "mol_agirligi", "mw"
    )

    val EID_DESI = Regex("^[0-9a-f]{32}$")

    private val GUVENLI_AD_DESI = Regex("[/\\\\\\u0000\\r\\n\\t]|\\.\\.")
    private val PID_DESI = Regex("^[A-Za-z0-9][A-Za-z0-9_-]{1,63}$")

    private val BIRIM_CARPAN: Map<String, Pair<String, Double>> = mapOf(
        "µl" to ("hacim" to 1e-6),
        "ml" to ("hacim" to 1e-3),
        "l" to ("hacim" to 1.0),
        "mg" to ("kutle" to 0.001),
        "g" to ("kutle" to 1.0),
        "kg" to ("kutle" to 1000.0),
        "adet" to ("adet" to 1.0),
        "tane" to ("adet" to 1.0)
    )

    private val KILIT = ReentrantLock()
    private val YAZ_KILIT = ReentrantLock()

    private val gson: Gson = GsonBuilder()
        .disableHtmlEscaping()
        .setPrettyPrinting()
        .create()

    private val SN_BICIM = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

    @Volatile
    private var envRootField: File? = null

    @Volatile
    private var cache: Map<String, MutableMap<String, Any?>>? = null

    /** Tum yazim islemlerinden sonra cagrilan bildirim (debounced Drive push icin). */
    @Volatile
    var onDegisiklik: (() -> Unit)? = null

    fun init(context: Context) {
        if (envRootField != null) return
        synchronized(this) {
            if (envRootField != null) return
            val kok = File(context.filesDir, "envanter")
            kok.mkdirs()
            ozelIzinUygula(kok)
            envRootField = kok
        }
    }

    fun envRoot(): File =
        envRootField ?: throw IllegalStateException("InventoryStore.init(context) cagrilmadi.")

    /** Testlerde ENV_ROOT patch'i; cache ve degisiklik bildirimi de sifirlanir. */
    fun setEnvRootForTests(dir: File) {
        synchronized(this) {
            envRootField = dir
            cache = null
            onDegisiklik = null
        }
    }

    fun sifirlaCache() {
        KILIT.withLock { cache = null }
    }

    // ── Dogrulama ve yardimcilar ─────────────────────────────────────────────

    fun guvenliAd(ad: Any?, ne: String = "pid"): String {
        val sonuc = ad?.toString()?.trim() ?: ""
        if (sonuc.isEmpty() || GUVENLI_AD_DESI.containsMatchIn(sonuc) || !PID_DESI.matches(sonuc)) {
            throw IllegalArgumentException("Gecersiz $ne: $ad")
        }
        if (ne == "pid" && sonuc == KAPSAM_LAB) {
            throw IllegalArgumentException("Rezerv $ne reddedildi: $ad")
        }
        return sonuc
    }

    fun birimAnahtar(birim: String?): String =
        (birim ?: "").trim().lowercase().replace("μ", "µ")

    fun birimDonusumu(miktar: Double, kaynakBirim: String, hedefBirim: String): Double {
        val anahtarK = birimAnahtar(kaynakBirim)
        val anahtarH = birimAnahtar(hedefBirim)
        if (anahtarK == anahtarH) return miktar
        val carpanK = BIRIM_CARPAN[anahtarK]
        val carpanH = BIRIM_CARPAN[anahtarH]
        if (carpanK == null || carpanH == null || carpanK.first != carpanH.first) {
            throw IllegalArgumentException("Uyumsuz birim: '$kaynakBirim' -> '$hedefBirim'")
        }
        return miktar * carpanK.second / carpanH.second
    }

    private fun sayi(deger: Any?, varsayilan: Double? = null): Double {
        val sonuc: Double = when {
            deger is Boolean -> if (deger) 1.0 else 0.0
            deger is Number -> deger.toDouble()
            else -> {
                val metin = (deger?.toString() ?: "").trim().replace(",", ".")
                val cozuldu = metin.toDoubleOrNull()
                    ?: return varsayilan
                        ?: throw IllegalArgumentException("Sayisal deger okunamadi: $deger")
                cozuldu
            }
        }
        if (!sonuc.isFinite()) {
            return varsayilan
                ?: throw IllegalArgumentException("Sayisal deger gecersiz (nan/inf): $deger")
        }
        return sonuc
    }

    private fun liste(deger: Any?): List<String> {
        if (deger == null) return emptyList()
        val parcalar: Collection<*> = when (deger) {
            is String -> listOf(deger)
            is Collection<*> -> deger
            is Array<*> -> deger.toList()
            else -> throw IllegalArgumentException("Liste bekleniyordu: $deger")
        }
        val sonuc = ArrayList<String>()
        for (p in parcalar) {
            val s = p?.toString()?.trim() ?: ""
            if (s.isNotEmpty() && s !in sonuc) sonuc.add(s)
        }
        return sonuc
    }

    private fun dogru(deger: Any?): Boolean = when (deger) {
        null -> false
        is Boolean -> deger
        is String -> deger.isNotEmpty()
        else -> true
    }

    private fun simdiSn(): String = LocalDateTime.now().format(SN_BICIM)

    private fun derinKopya(veri: Any?): Any? = when (veri) {
        is Map<*, *> -> LinkedHashMap<String, Any?>().also { hedef ->
            veri.forEach { (k, v) -> hedef[k.toString()] = derinKopya(v) }
        }
        is List<*> -> ArrayList(veri.map { derinKopya(it) })
        else -> veri
    }

    private fun derinKopyaKayit(veri: Map<String, Any?>): MutableMap<String, Any?> =
        derinKopya(veri) as MutableMap<String, Any?>

    private fun ozelIzinUygula(dizin: File) {
        if (!dizin.exists()) return
        try {
            dizin.setReadable(false, false)
            dizin.setWritable(false, false)
            dizin.setExecutable(false, false)
            dizin.setReadable(true, true)
            dizin.setWritable(true, true)
            dizin.setExecutable(true, true)
        } catch (e: Exception) {
            // En iyi cabada; filesDir zaten uygulama ozeldir.
        }
    }

    // ── Yol islemleri ────────────────────────────────────────────────────────

    fun hedefYolu(hedef: String): File {
        val ad = guvenliAd(hedef, "hedef")
        val kok = envRoot()
        return if (ad == KAPSAM_LAB) {
            File(File(kok, "lab"), "envanter.json")
        } else {
            File(File(File(kok, "projeler"), ad), "envanter.json")
        }
    }

    fun kaynakYolu(kaynak: String): File {
        if (kaynak == KAPSAM_LAB) return hedefYolu(KAPSAM_LAB)
        if (kaynak.startsWith("projeler/")) return hedefYolu(kaynak.substringAfter('/'))
        throw IllegalArgumentException("Gecersiz kaynak: $kaynak")
    }

    fun kaynagiHesapla(dosyaYolu: File): String {
        val kok = envRoot().canonicalFile
        val gercek = dosyaYolu.canonicalFile
        val parcalar = kok.toPath().relativize(gercek.toPath()).toString().split(File.separatorChar)
        if (parcalar.isNotEmpty() && parcalar[0] == KAPSAM_LAB) return KAPSAM_LAB
        if (parcalar.size >= 2 && parcalar[0] == "projeler") return "projeler/${parcalar[1]}"
        throw IllegalArgumentException("ENV_ROOT disi envanter dosyasi: $dosyaYolu")
    }

    fun dosyaKontrol(dosyaYolu: File): File {
        val kok = envRoot().canonicalFile
        val gercek = dosyaYolu.canonicalFile
        if (gercek != kok && !gercek.path.startsWith(kok.path + File.separator)) {
            throw IllegalArgumentException("ENV_ROOT disi yol reddedildi: $dosyaYolu")
        }
        return dosyaYolu
    }

    // ── JSON okuma / yazma ───────────────────────────────────────────────────

    private fun elemanDegeri(eleman: JsonElement): Any? = when {
        eleman.isJsonNull -> null
        eleman.isJsonPrimitive -> {
            val p = eleman.asJsonPrimitive
            when {
                p.isBoolean -> p.asBoolean
                p.isNumber -> p.asDouble
                else -> p.asString
            }
        }
        eleman.isJsonArray -> eleman.asJsonArray.map { elemanDegeri(it) }
        else -> nesneyeHarita(eleman.asJsonObject)
    }

    private fun nesneyeHarita(nesne: JsonObject): MutableMap<String, Any?> {
        val harita = LinkedHashMap<String, Any?>()
        for ((k, v) in nesne.entrySet()) harita[k] = elemanDegeri(v)
        return harita
    }

    private fun degerElemani(deger: Any?): JsonElement = when (deger) {
        null -> JsonNull.INSTANCE
        is Boolean -> JsonPrimitive(deger)
        // Masaustu json.dump(..., allow_nan=False) paritesi: NaN/Infinity
        // yazilmaz, yazim hata ile biter ve atomik gecici dosya silinir.
        is Float -> if (deger.isFinite()) JsonPrimitive(deger) else nanReddi(deger)
        is Double -> if (deger.isFinite()) JsonPrimitive(deger) else nanReddi(deger)
        is Number -> JsonPrimitive(deger)
        is String -> JsonPrimitive(deger)
        is Map<*, *> -> JsonObject().also { o ->
            deger.forEach { (k, v) -> o.add(k.toString(), degerElemani(v)) }
        }
        is List<*> -> JsonArray().also { a -> deger.forEach { a.add(degerElemani(it)) } }
        else -> JsonPrimitive(deger.toString())
    }

    /** Masaustu `allow_nan=False` karsiligi: yazim patlar, dosya degismez. */
    private fun nanReddi(deger: Number): Nothing =
        throw IllegalArgumentException("Sayisal deger gecersiz (nan/inf): $deger")

    fun iceriktenOku(metin: String): List<MutableMap<String, Any?>> {
        val kok = try {
            JsonParser.parseString(metin) ?: return emptyList()
        } catch (e: Exception) {
            return emptyList()
        }
        val dizi: JsonArray = when {
            kok == null || kok.isJsonNull -> return emptyList()
            kok.isJsonObject -> kok.asJsonObject.get("kayitlar")?.let {
                if (it.isJsonArray) it.asJsonArray else return emptyList()
            } ?: return emptyList()
            kok.isJsonArray -> kok.asJsonArray
            else -> return emptyList()
        }
        return dizi.mapNotNull { if (it.isJsonObject) nesneyeHarita(it.asJsonObject) else null }
    }

    fun dosyadanOku(dosyaYolu: File): MutableList<MutableMap<String, Any?>> {
        dosyaKontrol(dosyaYolu)
        if (!dosyaYolu.isFile) return mutableListOf()
        val metin = try {
            dosyaYolu.readText(Charsets.UTF_8)
        } catch (e: Exception) {
            return mutableListOf()
        }
        return iceriktenOku(metin).toMutableList()
    }

    fun dosyayaYaz(dosyaYolu: File, kayitlar: List<Map<String, Any?>>) {
        dosyaKontrol(dosyaYolu)
        val dizin = dosyaYolu.parentFile ?: File(".")
        dizin.mkdirs()
        ozelIzinUygula(dizin)

        val dizi = JsonArray()
        for (kayit in kayitlar) {
            val nesne = JsonObject()
            for ((k, v) in kayit) {
                if (k == "kaynak") continue
                nesne.add(k, degerElemani(v))
            }
            dizi.add(nesne)
        }
        val metin = gson.toJson(JsonObject().apply { add("kayitlar", dizi) })

        val gecici = File.createTempFile("env", ".tmp", dizin)
        var basarili = false
        try {
            FileOutputStream(gecici).use { cikti ->
                cikti.write(metin.toByteArray(Charsets.UTF_8))
                cikti.flush()
                cikti.fd.sync()
            }
            try {
                Files.move(
                    gecici.toPath(),
                    dosyaYolu.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (e: Exception) {
                if (!gecici.renameTo(dosyaYolu)) throw e
            }
            basarili = true
        } finally {
            if (!basarili) gecici.delete()
        }
        sifirlaCache()
        onDegisiklik?.invoke()
    }

    // ── Okuma ────────────────────────────────────────────────────────────────

    private fun disktenOku(): Map<String, MutableMap<String, Any?>> {
        val sonuc = LinkedHashMap<String, MutableMap<String, Any?>>()
        for (kayit in dosyadanOku(hedefYolu(KAPSAM_LAB))) {
            val eid = kayit["eid"]?.toString()?.trim() ?: ""
            if (eid.isNotEmpty()) {
                kayit["kaynak"] = KAPSAM_LAB
                sonuc[eid] = kayit
            }
        }
        val projeKok = File(envRoot(), "projeler")
        if (projeKok.isDirectory) {
            val pidler = projeKok.listFiles()?.map { it.name }?.sorted() ?: emptyList()
            for (pid in pidler) {
                val yol = File(File(projeKok, pid), "envanter.json")
                if (!yol.isFile) continue
                for (kayit in dosyadanOku(yol)) {
                    val eid = kayit["eid"]?.toString()?.trim() ?: ""
                    if (eid.isNotEmpty()) {
                        kayit["kaynak"] = "projeler/$pid"
                        sonuc[eid] = kayit
                    }
                }
            }
        }
        return sonuc
    }

    fun tumunuOku(silinmis: Boolean = false): Map<String, Map<String, Any?>> {
        val kopya: Map<String, MutableMap<String, Any?>> = KILIT.withLock {
            if (cache == null) cache = disktenOku()
            cache!!.mapValues { (_, v) -> derinKopyaKayit(v) }
        }
        if (silinmis) return kopya
        return kopya.filterValues { !dogru(it["silindi"]) }
    }

    fun yerelHedefler(): List<String> {
        val sonuc = mutableListOf<String>()
        if (hedefYolu(KAPSAM_LAB).isFile) sonuc.add(KAPSAM_LAB)
        val kok = File(envRoot(), "projeler")
        if (kok.isDirectory) {
            val pidler = kok.listFiles()
                ?.filter { File(it, "envanter.json").isFile }
                ?.map { it.name }
                ?.sorted()
                ?: emptyList()
            sonuc.addAll(pidler)
        }
        return sonuc
    }

    fun yerelIcerik(hedef: String): ByteArray? {
        val yol = hedefYolu(hedef)
        if (!yol.isFile) return null
        return try {
            yol.readBytes()
        } catch (e: Exception) {
            null
        }
    }

    // ── Kayit bulma ──────────────────────────────────────────────────────────

    data class EidBulucu(
        val yol: File,
        val kayitlar: MutableList<MutableMap<String, Any?>>,
        val kayit: MutableMap<String, Any?>
    )

    fun eidBul(eid: String, hedef: String? = null): EidBulucu {
        val temiz = eid.trim()
        if (temiz.isEmpty()) throw IllegalArgumentException("eid gerekli")
        val kayitMap = tumunuOku()
        val bulunan = kayitMap[temiz] ?: throw IllegalArgumentException("Kayit bulunamadi: $temiz")
        val yol = if (hedef != null) hedefYolu(hedef)
        else kaynakYolu(bulunan["kaynak"]?.toString() ?: "")
        val kayitlar = dosyadanOku(yol)
        for (kayit in kayitlar) {
            if (kayit["eid"]?.toString() == temiz) return EidBulucu(yol, kayitlar, kayit)
        }
        throw IllegalArgumentException("Kayit $temiz hedef dosyada yok: $yol")
    }

    fun gorunur(
        kayit: Any?,
        projePid: String,
        userName: String = "",
        kullanicininProjeleri: Set<String>? = null
    ): Boolean {
        if (kayit !is Map<*, *> || projePid.isEmpty()) return false
        val kayitMap = kayit as Map<String, Any?>
        val bagli = liste(kayitMap["proje_ids"]).toSet() + liste(kayitMap["bagli_projeler"]).toSet()
        if (projePid in bagli) return true
        if ((kayitMap["kapsam"]?.toString() ?: KAPSAM_PROJE) == KAPSAM_LAB) {
            if (kullanicininProjeleri == null) return true
            return projePid in kullanicininProjeleri
        }
        return false
    }

    fun uyariGerekir(kayit: Any?): Boolean {
        if (kayit !is Map<*, *>) return false
        val esik = sayi(kayit["uyari_esigi"], 0.0)
        if (esik <= 0.0) return false
        return sayi(kayit["miktar"], 0.0) <= esik
    }

    data class DusmeSonuc(val kayit: Map<String, Any?>, val dosyaYolu: File)

    fun dusmeHedefi(
        projePid: String,
        malzemeEnvId: String?,
        malzemeAd: String,
        kullanicininProjeleri: Set<String>? = null
    ): DusmeSonuc? {
        if (projePid.isEmpty()) return null
        if (kullanicininProjeleri != null && projePid !in kullanicininProjeleri) return null

        val eslesmeler = mutableListOf<Pair<Map<String, Any?>, File>>()
        for (kayit in tumunuOku().values) {
            val kaynak = kayit["kaynak"]?.toString() ?: ""
            if (kaynak.isEmpty()) continue
            if (gorunur(kayit, projePid, kullanicininProjeleri = kullanicininProjeleri)) {
                eslesmeler.add(kayit to kaynakYolu(kaynak))
            }
        }
        val eidHedef = malzemeEnvId?.trim() ?: ""
        val adHedef = malzemeAd.trim().lowercase()
        for (kapsam in listOf(KAPSAM_PROJE, KAPSAM_LAB)) {
            val grup = eslesmeler.filter {
                (it.first["kapsam"]?.toString() ?: KAPSAM_PROJE) == kapsam
            }
            if (eidHedef.isNotEmpty()) {
                for ((kayit, yol) in grup) {
                    if (kayit["eid"]?.toString() == eidHedef) return DusmeSonuc(kayit, yol)
                }
            }
            if (adHedef.isNotEmpty()) {
                for ((kayit, yol) in grup) {
                    if ((kayit["ad"]?.toString() ?: "").trim().lowercase() == adHedef) {
                        return DusmeSonuc(kayit, yol)
                    }
                }
            }
        }
        return null
    }

    // ── Yazma islemleri ──────────────────────────────────────────────────────

    data class AzaltSonuc(val yeniMiktar: Double, val kisitli: Boolean, val kayit: Map<String, Any?>)

    fun azalt(dosyaYolu: File, eid: String, miktar: Number, birim: String): AzaltSonuc {
        dosyaKontrol(dosyaYolu)
        return YAZ_KILIT.withLock {
            val kayitlar = dosyadanOku(dosyaYolu)
            val hedef = kayitlar.firstOrNull { it["eid"]?.toString() == eid.trim() }
                ?: throw IllegalArgumentException("Kayit bulunamadi: $eid")
            val dusulecek = sayi(miktar)
            if (dusulecek < 0) throw IllegalArgumentException("miktar negatif olamaz")
            val donusumlu = birimDonusumu(dusulecek, birim, hedef["birim"]?.toString() ?: "")
            val hesaplanan = sayi(hedef["miktar"], 0.0) - donusumlu
            val kisitli = hesaplanan < 0
            val yeni = if (kisitli) 0.0 else hesaplanan
            hedef["miktar"] = yeni
            hedef["guncelleme"] = simdiSn()
            dosyayaYaz(dosyaYolu, kayitlar)
            AzaltSonuc(yeni, kisitli, derinKopyaKayit(hedef))
        }
    }

    fun ekle(kayit: Map<String, Any?>, hedef: String): Map<String, Any?> {
        val hedefAd = guvenliAd(hedef, "hedef")
        val yol = hedefYolu(hedefAd)
        val ad = kayit["ad"]?.toString()?.trim() ?: ""
        if (ad.isEmpty()) throw IllegalArgumentException("ad bos olamaz")
        val eid = kayit["eid"]?.toString()?.trim()?.ifEmpty { null }
            ?: UUID.randomUUID().toString().replace("-", "")
        val verilenKapsam = kayit["kapsam"]?.toString()
        val kapsam = when {
            verilenKapsam == KAPSAM_LAB || verilenKapsam == KAPSAM_PROJE -> verilenKapsam
            hedefAd == KAPSAM_LAB -> KAPSAM_LAB
            else -> KAPSAM_PROJE
        }
        val projeIds = liste(kayit["proje_ids"]).toMutableList()
        if (hedefAd != KAPSAM_LAB && hedefAd !in projeIds) projeIds.add(hedefAd)
        val simdi = simdiSn()
        val yeni = linkedMapOf<String, Any?>(
            "eid" to eid,
            "ad" to ad,
            "miktar" to sayi(kayit["miktar"]),
            "birim" to (kayit["birim"]?.toString() ?: ""),
            "skt" to (kayit["skt"]?.toString() ?: ""),
            "saklama_kosulu" to (kayit["saklama_kosulu"]?.toString() ?: ""),
            "lokasyon" to (kayit["lokasyon"]?.toString() ?: ""),
            "uyari_esigi" to sayi(kayit["uyari_esigi"], 0.0),
            "notlar" to (kayit["notlar"]?.toString() ?: ""),
            "tarih" to (kayit["tarih"]?.toString()?.trim()?.ifEmpty { null } ?: LocalDate.now().toString()),
            "kapsam" to kapsam,
            "sahip" to (kayit["sahip"]?.toString() ?: ""),
            "proje_ids" to projeIds,
            "bagli_projeler" to liste(kayit["bagli_projeler"]),
            "olusturma" to (kayit["olusturma"]?.toString()?.trim()?.ifEmpty { null } ?: simdi),
            "guncelleme" to simdi
        )
        YAZ_KILIT.withLock {
            if (eid in tumunuOku()) throw IllegalArgumentException("eid zaten kayitli: $eid")
            val kayitlar = dosyadanOku(yol)
            kayitlar.add(yeni)
            dosyayaYaz(yol, kayitlar)
        }
        return derinKopyaKayit(yeni)
    }

    fun guncelle(eid: String, alanlar: Map<String, Any?>, hedef: String? = null): Map<String, Any?> {
        if (eid.trim().isEmpty()) throw IllegalArgumentException("eid gerekli")
        if (alanlar.isEmpty()) throw IllegalArgumentException("alanlar bos olamaz")
        val gasp = alanlar.keys.filter { it in setOf("eid", "kaynak", "olusturma", "guncelleme") }
        if (gasp.isNotEmpty()) throw IllegalArgumentException("Degistirilemez alanlar: ${gasp.sorted()}")
        return YAZ_KILIT.withLock {
            val bulucu = eidBul(eid, hedef)
            val yol = bulucu.yol
            val kayitlar = bulucu.kayitlar
            val hedefK = bulucu.kayit
            val kapsamDegisti = "kapsam" in alanlar
            for ((alan, deger) in alanlar) {
                if (alan !in GUNCELLE_ALANLARI) continue
                when (alan) {
                    "miktar" -> hedefK[alan] = sayi(deger)
                    "uyari_esigi" -> hedefK[alan] = sayi(deger, 0.0)
                    "mol_agirligi", "mw" -> {
                        val v = deger?.toString()?.trim()?.replace(",", ".")?.toDoubleOrNull()
                        if (v != null && v > 0) hedefK[alan] = v else hedefK.remove(alan)
                    }
                    "ad" -> {
                        val temiz = deger?.toString()?.trim() ?: ""
                        if (temiz.isEmpty()) throw IllegalArgumentException("ad bos olamaz")
                        hedefK[alan] = temiz
                    }
                    "proje_ids", "bagli_projeler" -> hedefK[alan] = liste(deger)
                    "kapsam" -> {
                        val d = deger?.toString()
                        if (d != KAPSAM_LAB && d != KAPSAM_PROJE) {
                            throw IllegalArgumentException("Gecersiz kapsam: $deger")
                        }
                        hedefK[alan] = d
                    }
                    else -> hedefK[alan] = deger
                }
            }
            hedefK["guncelleme"] = simdiSn()
            var yeniYol = yol
            if (kapsamDegisti) {
                yeniYol = if ((hedefK["kapsam"]?.toString() ?: KAPSAM_PROJE) == KAPSAM_LAB) {
                    hedefYolu(KAPSAM_LAB)
                } else {
                    val pidIlk = liste(hedefK["proje_ids"])
                    if (pidIlk.isNotEmpty()) hedefYolu(pidIlk[0]) else yol
                }
            }
            if (yeniYol != yol) {
                dosyaKontrol(yeniYol)
                val diger = dosyadanOku(yeniYol)
                if (diger.none { it["eid"]?.toString() == eid }) {
                    val kopya = derinKopyaKayit(hedefK)
                    kopya.remove("kaynak")
                    diger.add(kopya)
                }
                dosyayaYaz(yeniYol, diger)
                dosyayaYaz(yol, kayitlar.filter { it["eid"]?.toString() != eid })
            } else {
                dosyayaYaz(yol, kayitlar)
            }
            derinKopyaKayit(hedefK)
        }
    }

    fun sil(eid: String): Boolean {
        val temiz = eid.trim()
        if (temiz.isEmpty()) return false
        return YAZ_KILIT.withLock {
            val bulunan = tumunuOku()[temiz]
            if (bulunan == null) {
                false
            } else {
                val yol = kaynakYolu(bulunan["kaynak"]?.toString() ?: "")
                val kayitlar = dosyadanOku(yol)
                val kalan = kayitlar.filter { it["eid"]?.toString() != temiz }
                if (kalan.size == kayitlar.size) {
                    false
                } else {
                    dosyayaYaz(yol, kalan)
                    true
                }
            }
        }
    }

    fun tombstone(eid: String): Boolean {
        val temiz = eid.trim()
        if (temiz.isEmpty()) return false
        return YAZ_KILIT.withLock {
            val bulunan = tumunuOku(silinmis = true)[temiz]
            if (bulunan == null) {
                false
            } else {
                val yol = kaynakYolu(bulunan["kaynak"]?.toString() ?: "")
                val kayitlar = dosyadanOku(yol)
                val hedefK = kayitlar.firstOrNull { it["eid"]?.toString() == temiz }
                if (hedefK == null) {
                    false
                } else {
                    val simdi = simdiSn()
                    hedefK["silindi"] = simdi
                    hedefK["guncelleme"] = simdi
                    dosyayaYaz(yol, kayitlar)
                    true
                }
            }
        }
    }

    fun bagla(eid: String, pid: String): Map<String, Any?> {
        val guvenli = guvenliAd(pid, "pid")
        return YAZ_KILIT.withLock {
            val bulucu = eidBul(eid)
            val bagli = liste(bulucu.kayit["bagli_projeler"]).toMutableList()
            if (guvenli !in bagli) {
                bagli.add(guvenli)
                bulucu.kayit["bagli_projeler"] = bagli
                bulucu.kayit["guncelleme"] = simdiSn()
                dosyayaYaz(bulucu.yol, bulucu.kayitlar)
            }
            derinKopyaKayit(bulucu.kayit)
        }
    }

    fun cikarBag(eid: String, pid: String): Map<String, Any?> {
        val guvenli = guvenliAd(pid, "pid")
        return YAZ_KILIT.withLock {
            val bulucu = eidBul(eid)
            val bagli = liste(bulucu.kayit["bagli_projeler"]).toMutableList()
            if (guvenli in bagli) {
                bagli.remove(guvenli)
                bulucu.kayit["bagli_projeler"] = bagli
                bulucu.kayit["guncelleme"] = simdiSn()
                dosyayaYaz(bulucu.yol, bulucu.kayitlar)
            }
            derinKopyaKayit(bulucu.kayit)
        }
    }

    // ── Migration ────────────────────────────────────────────────────────────

    fun migrateProjectToStore(project: Project): Int =
        migrateProjectsToStore(mapOf(project.id to project))

    fun migrateProjectsToStore(
        projeler: Map<String, Project>,
        kimeAitKapsam: String = KAPSAM_PROJE
    ): Int {
        if (kimeAitKapsam != KAPSAM_LAB && kimeAitKapsam != KAPSAM_PROJE) {
            throw IllegalArgumentException("Gecersiz kapsam: $kimeAitKapsam")
        }
        var toplam = 0
        val simdi = simdiSn()
        val bugun = LocalDate.now().toString()
        YAZ_KILIT.withLock {
            for ((anahtar, p) in projeler) {
                if (p.envanterMigrated) continue
                val pid = guvenliAd(p.id.ifBlank { anahtar }, "proje id")
                val eski = p.inventory
                val yol = hedefYolu(pid)
                val mevcut = dosyadanOku(yol)
                val mevcutEids = mevcut.mapNotNull { it["eid"]?.toString() }.toMutableSet()
                val eklenen = mutableListOf<MutableMap<String, Any?>>()
                for (oge in eski) {
                    // KOPRU: InventoryItem.id bir UUID'dir (28-32 hex + 4 tire).
                    // Tireler atilarak 32 hex'e cevrilir; boylece ayni girdi
                    // tekrar migrate edilse bile ayni eid uretilir (idempotent)
                    // ve ProcedureStep.inventoryId baglantisi korunur.
                    val eid = oge.id.trim().ifEmpty { null }
                        ?.let { ham -> ham.replace("-", "").takeIf { EID_DESI.matches(it) } }
                        ?: UUID.randomUUID().toString().replace("-", "")
                    if (eid in mevcutEids) continue
                    mevcutEids.add(eid)
                    eklenen.add(
                        linkedMapOf(
                            "eid" to eid,
                            "ad" to oge.name.trim(),
                            "miktar" to sayi(oge.currentAmount, 0.0),
                            "birim" to oge.unit,
                            "skt" to (oge.expiryDate ?: ""),
                            "saklama_kosulu" to (oge.storageCondition?.ifEmpty { null } ?: "Belirtilmemiş"),
                            "lokasyon" to (oge.location ?: ""),
                            "uyari_esigi" to sayi(oge.alertThreshold, 0.0),
                            "notlar" to (oge.extraInfo ?: ""),
                            "tarih" to bugun,
                            "kapsam" to kimeAitKapsam,
                            "sahip" to "",
                            "proje_ids" to listOf(pid),
                            "bagli_projeler" to emptyList<String>(),
                            "olusturma" to simdi,
                            "guncelleme" to simdi
                        )
                    )
                }
                if (eklenen.isNotEmpty()) {
                    dosyayaYaz(yol, mevcut + eklenen)
                    toplam += eklenen.size
                }
                p.envanterMigrated = true
            }
        }
        return toplam
    }

    // ── Drive senkronu icin alanlar ──────────────────────────────────────────

    private fun zamani(kayit: Map<String, Any?>): Double {
        for (alan in listOf("guncelleme", "silindi")) {
            val deger = kayit[alan]?.toString()?.trim() ?: continue
            if (deger.isEmpty()) continue
            try {
                val dt = LocalDateTime.parse(deger, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                return dt.atZone(ZoneId.systemDefault()).toEpochSecond().toDouble()
            } catch (e: Exception) {
                continue
            }
        }
        return 0.0
    }

    /**
     * Uzak (Drive) kaydi yerelde birlestirir; LWW `guncelleme`/`silindi` damgasina gore.
     * Tombstone'lar her iki yonde yayilir. Degisiklik olursa true.
     */
    fun uzaktanBirlestir(hedef: String, uzakListe: List<Map<String, Any?>>): Boolean {
        val tum = tumunuOku(silinmis = true).toMutableMap()
        var degisti = false
        for (uzak in uzakListe) {
            if (birlestirKayit(hedef, uzak, tum)) degisti = true
        }
        return degisti
    }

    private fun birlestirKayit(
        hedef: String,
        uzak: Map<String, Any?>,
        tum: MutableMap<String, Map<String, Any?>>
    ): Boolean {
        val eid = uzak["eid"]?.toString()?.trim() ?: ""
        if (!EID_DESI.matches(eid)) return false
        var yerel: Map<String, Any?>? = tum[eid]
        if (yerel == null) {
            val eklenen = try {
                ekle(uzak, hedef)
            } catch (e: IllegalArgumentException) {
                yerel = tumunuOku(silinmis = true)[eid] ?: return false
                null
            }
            if (eklenen != null) {
                if (uzak["silindi"] != null) tombstone(eid)
                tum[eid] = tumunuOku(silinmis = true)[eid] ?: eklenen
                return true
            }
        }
        val lokal = yerel ?: return false
        if (zamani(uzak) <= zamani(lokal)) return false
        val alanlar = uzak.filterKeys { it in GUNCELLE_ALANLARI && it != "silindi" }
        if (alanlar.isEmpty()) return false
        val guncellenen = try {
            guncelle(eid, alanlar)
        } catch (e: IllegalArgumentException) {
            return false
        }
        val uzakSilindi = uzak["silindi"] != null
        val yerelSilindi = dogru(lokal["silindi"])
        if (uzakSilindi && !yerelSilindi) tombstone(eid)
        tum[eid] = guncellenen
        return true
    }
}
