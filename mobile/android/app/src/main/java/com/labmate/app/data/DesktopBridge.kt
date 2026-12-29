package com.labmate.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.google.gson.TypeAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import java.util.concurrent.ConcurrentHashMap

/**
 * Faz 18 — K2/K3 parite köprüsü (`docs/android-parite-sozlesmesi.md` §3.1, §3.3, §4.1).
 *
 * K-4 gereği alan kaynağı **her zaman masaüstündür**. Bu dosya üç işi yapar:
 *
 * 1. **Okuma önceliği / çakışma çözümü — [preParseNormalize]:**
 *    Gson `alternate` iki anahtar da aynı girdide bulunduğunda **belge sırasına**
 *    göre karar verir; köprü bunu masaüstü lehine sabitler
 *    (`desc` > `description`, `completed` > `done`, `lab_defteri` > `lab_notebook`,
 *    `prosedur_listesi` > `procedures`, malzemede `isim` > `name` …).
 * 2. **Yazım çift anahtarı — [applyDesktopWriteBridges]:**
 *    `mergeUnknownFields` zincirine girer; todo'da `desc`+`description`,
 *    `completed`+`done`, `assigned_to`+`assignee`; malzemede `isim`+`name`,
 *    `miktar`+`amount`, `birim`+`unit`, `inventory_id`+`env_id`,
 *    `aciklama`+`description` çiftini üretir.
 *    Eski Android anahtarları bilinen (`alternate`) olduğundan bilinmeyen-alan
 *    listesine düşmez → yazımında duplike olmaz.
 * 3. **`adimlar` tip köprüsü — [ProcedureAdimlarAdapter]:**
 *    Masaüstü `adimlar: [{baslik, icerik}]` dizisi ile Android `adimlar: String`
 *    alanı arasındaki uyuşmazlık çökme olmadan aşılır. Ham dizi
 *    [AdimlarRawStore] üzerinden **içerik-adresli** saklanır; alan düzenlenmediği
 *    sürece yazımında birebir geri gelir, düzenlendiyse düz metin yazılır.
 */
object DesktopBridge {

    /** Android'in yer tutucu atama değeri — geri köprüde gerçek kişi sayılmaz. */
    const val ATAMA_VARSAYILAN = "Araştırmacı"

    // ── 1) Okuma önceliği ────────────────────────────────────────────────────

    /**
     * Gson `fromJson` öncesi ham ağaç üzerinde çakışan çift anahtarları temizler.
     * Yalnızca **iki anahtar birden** varsa dokunur; tek anahtarlı girdiler
     * (normal masaüstü ya da normal Android dosyaları) aynen geçer.
     */
    fun preParseNormalize(root: JsonObject) {
        // K2 — kök liste anahtarları: masaüstü anahtarı varsa eski Android anahtarı atılır
        preferDesktop(root, "lab_defteri", "lab_notebook")
        preferDesktop(root, "prosedur_listesi", "procedures")
        preferDesktop(root, "ornekler", "samples")
        preferDesktop(root, "deneyler", "experiments")

        // K3 — todo girdileri: desc/completed masaüstü öncelikli
        forEachObject(root, "todo_list") { todo ->
            preferDesktop(todo, "desc", "description")
            preferDesktop(todo, "completed", "done")
        }

        // K2 — lab defteri: masaüstü `icerik`/`tarih`/`kimler` kullanır; Android
        // `note`/`timestamp`/`yapanlar` okur. Android anahtarı yoksa masaüstü
        // değeri kopyalanır (aksi halde defter girdileri boş görünüyordu).
        // Ayrıca `bagli_deney_id` → `experiment_id` ve `ekler[]` → `images[]`
        // köprülenir ki kart üzerindeki deney (erlen) ve resim (ataç) ikonları görünsün.
        for (anahtar in listOf("lab_defteri", "lab_notebook", "notebook")) {
            forEachObject(root, anahtar) { girdi ->
                kopyalaYoksa(girdi, "icerik", "note")
                kopyalaYoksa(girdi, "not", "note")
                kopyalaYoksa(girdi, "tarih", "timestamp")
                girdi.get("tarih")?.takeIf { it.isJsonPrimitive && it.asString.isNotBlank() }
                    ?.let { girdi.addProperty("tarih", LabDefteriTarih.normalize(it.asString)) }
                girdi.get("timestamp")?.takeIf { it.isJsonPrimitive && it.asString.isNotBlank() }
                    ?.let { girdi.addProperty("timestamp", LabDefteriTarih.normalize(it.asString)) }
                kopyalaYoksa(girdi, "bagli_deney_id", "experiment_id")
                kopyalaYoksa(girdi, "deney_id", "experiment_id")
                val kimler = girdi.get("kimler")
                if (!girdi.has("yapanlar") && kimler != null) {
                    when {
                        kimler.isJsonArray -> girdi.add("yapanlar", kimler.deepCopy())
                        kimler.isJsonPrimitive -> {
                            val liste = JsonArray()
                            kimler.asString.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                .forEach { liste.add(JsonPrimitive(it)) }
                            girdi.add("yapanlar", liste)
                        }
                    }
                }
                val mevcutImages = girdi.get("images") as? JsonArray
                if (mevcutImages == null || mevcutImages.size() == 0) {
                    val ekler = girdi.get("ekler") as? JsonArray
                    if (ekler != null && ekler.size() > 0) {
                        val yeniImages = JsonArray()
                        for (ek in ekler) {
                            when {
                                ek.isJsonPrimitive -> {
                                    val s = ek.asString.trim()
                                    if (s.isNotEmpty()) yeniImages.add(JsonPrimitive(s))
                                }
                                ek.isJsonObject -> {
                                    val eo = ek.asJsonObject
                                    val tur = eo.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                                    if (tur == "deney") {
                                        val did = eo.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                                        if (!did.isNullOrEmpty()) {
                                            kopyalaYoksa(eo, "id", "experiment_id")
                                            if (!girdi.has("experiment_id")) {
                                                girdi.addProperty("experiment_id", did)
                                            }
                                        }
                                        continue
                                    }
                                    val yol = eo.get("path")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                                        ?.takeIf { it.isNotEmpty() }
                                        ?: eo.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                                            ?.takeIf { it.isNotEmpty() }
                                        ?: eo.get("drive_id")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                                            ?.takeIf { it.isNotEmpty() }
                                    if (yol != null) yeniImages.add(JsonPrimitive(yol))
                                }
                            }
                        }
                        if (yeniImages.size() > 0) {
                            girdi.add("images", yeniImages)
                        }
                    }
                }
            }
        }

        // K2 — prosedür girdilerindeki malzeme çift anahtarları ve bagli_deney_id
        for (anahtar in listOf("prosedur_listesi", "procedures")) {
            forEachObject(root, anahtar) { proc ->
                kopyalaYoksa(proc, "bagli_deney_id", "experiment_id")
                val malzemeler = proc.get("malzemeler") as? JsonArray ?: return@forEachObject
                for (m in malzemeler) {
                    val mo = m as? JsonObject ?: continue
                    preferDesktop(mo, "isim", "name")
                    preferDesktop(mo, "miktar", "amount")
                    preferDesktop(mo, "birim", "unit")
                    preferDesktop(mo, "inventory_id", "env_id")
                    preferDesktop(mo, "aciklama", "description")
                }
            }
        }

        // Örnekler (ornekler ↔ samples): masaüstü alanlarından Android alanlarına köprü
        for (anahtar in listOf("ornekler", "samples")) {
            forEachObject(root, anahtar) { orn ->
                preferDesktop(orn, "ad", "description")
                preferDesktop(orn, "kod", "sample_code")
                preferDesktop(orn, "tip", "type")
                preferDesktop(orn, "birim", "unit")
                preferDesktop(orn, "saklama_kosulu", "storage_environment")
                preferDesktop(orn, "lokasyon", "location")
                preferDesktop(orn, "tarih", "date")
                preferDesktop(orn, "notlar", "process_note")
                if (!orn.has("amount")) {
                    val m = orn.get("miktar")
                    val num = when {
                        m == null || m.isJsonNull -> null
                        m.isJsonPrimitive && m.asJsonPrimitive.isNumber -> m.asDouble
                        m.isJsonPrimitive -> m.asString.replace(",", ".").toDoubleOrNull()
                        else -> null
                    }
                    if (num != null) {
                        orn.addProperty("amount", num)
                        if (!orn.has("current_amount")) orn.addProperty("current_amount", num)
                    }
                }
            }
        }

        // Dosyalardaki ERLEN düzeneklerinde iç içe `erlen_setup.erlens` varsa üst `erlens` anahtarına normalize et
        forEachObject(root, "dosyalar") { fo ->
            val container = fo.get("experiment_setup") as? JsonObject ?: return@forEachObject
            val containerType = container.get("setup_type")?.takeIf { it.isJsonPrimitive }?.asString
            if (containerType == "ERLEN" && !container.has("erlens")) {
                val nested = (container.get("erlen_setup") as? JsonObject)?.get("erlens") as? JsonArray
                if (nested != null) {
                    container.add("erlens", nested.deepCopy())
                }
            }
        }

        // Deneyler (deneyler ↔ experiments): masaüstü COMPLETED → Android FINISHED
        // ve masaüstü `duzenekler.erlenler` → Android `dosyalar` + `setup_ids` çift yönlü köprüsü
        for (anahtar in listOf("deneyler", "experiments")) {
            forEachObject(root, anahtar) { d ->
                preferDesktop(d, "planlananBitis", "planlanan_bitis")
                val durum = d.get("durum")?.takeIf { it.isJsonPrimitive }?.asString
                if (durum == "COMPLETED") {
                    d.addProperty("durum", "FINISHED")
                }
                val duz = d.get("duzenekler") as? JsonObject
                val erlenler = duz?.get("erlenler") as? JsonArray
                if (erlenler != null && erlenler.size() > 0) {
                    val expId = d.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    val expAd = d.get("ad")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    val setupIds = (d.get("setup_ids") as? JsonArray) ?: JsonArray().also { d.add("setup_ids", it) }
                    val sidSet = setupIds.mapNotNull { if (it.isJsonPrimitive) it.asString else null }.toSet()
                    val dosyalarArr = (root.get("dosyalar") as? JsonArray) ?: JsonArray().also { root.add("dosyalar", it) }

                    var mevcutErlenDosyasiVar = false
                    for (fEl in dosyalarArr) {
                        val fo = fEl as? JsonObject ?: continue
                        val fid = fo.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                        if (fid !in sidSet) continue
                        val c = fo.get("experiment_setup") as? JsonObject ?: continue
                        if (c.get("setup_type")?.takeIf { it.isJsonPrimitive }?.asString == "ERLEN") {
                            mevcutErlenDosyasiVar = true
                            break
                        }
                    }

                    if (!mevcutErlenDosyasiVar) {
                        val bridgeFileId = if (expId.isNotEmpty()) "erlen_bridge_$expId" else "erlen_bridge_${System.identityHashCode(d)}"
                        val bridgeSetupId = if (expId.isNotEmpty()) "erlen_setup_$expId" else "erlen_setup_${System.identityHashCode(d)}"
                        val dosyaAdi = "${expAd.ifEmpty { "Sıvı Kültür" }}.erlen"
                        val containerObj = JsonObject().apply {
                            addProperty("id", bridgeSetupId)
                            addProperty("setup_type", "ERLEN")
                            add("erlens", erlenler.deepCopy())
                        }
                        val dosyaObj = JsonObject().apply {
                            addProperty("id", bridgeFileId)
                            addProperty("name", dosyaAdi)
                            addProperty("type", "file")
                            addProperty("path", "")
                            add("experiment_setup", containerObj)
                        }
                        dosyalarArr.add(dosyaObj)
                        if (bridgeFileId !in sidSet) {
                            setupIds.add(JsonPrimitive(bridgeFileId))
                        }
                    }
                }
            }
        }

        // Eski masaüstü (göç öncesi) proje içi `envanter[]` listesi → `inventory[]` köprüsü
        val migrated = root.get("envanter_migrated")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean == true
        val mevcutInv = root.get("inventory") as? JsonArray
        if (!migrated && (mevcutInv == null || mevcutInv.size() == 0)) {
            val eskiEnv = root.get("envanter") as? JsonArray
            if (eskiEnv != null && eskiEnv.size() > 0) {
                val yeniInv = JsonArray()
                for (el in eskiEnv) {
                    val eo = el as? JsonObject ?: continue
                    val io = JsonObject()
                    val id = (eo.get("eid") ?: eo.get("id"))?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                    if (!id.isNullOrEmpty()) io.addProperty("id", id)
                    val ad = (eo.get("ad") ?: eo.get("name"))?.takeIf { it.isJsonPrimitive }?.asString?.trim() ?: ""
                    if (ad.isEmpty()) continue
                    io.addProperty("name", ad)
                    val mEl = eo.get("miktar") ?: eo.get("current_amount")
                    val miktar = when {
                        mEl == null || mEl.isJsonNull -> 0.0
                        mEl.isJsonPrimitive && mEl.asJsonPrimitive.isNumber -> mEl.asDouble
                        mEl.isJsonPrimitive -> mEl.asString.replace(",", ".").toDoubleOrNull() ?: 0.0
                        else -> 0.0
                    }
                    io.addProperty("current_amount", miktar)
                    val birim = (eo.get("birim") ?: eo.get("unit"))?.takeIf { it.isJsonPrimitive }?.asString?.trim() ?: "adet"
                    io.addProperty("unit", birim)
                    (eo.get("skt") ?: eo.get("expiry_date"))?.takeIf { it.isJsonPrimitive }?.asString
                        ?.let { io.addProperty("expiry_date", it) }
                    (eo.get("saklama_kosulu") ?: eo.get("storage_condition"))?.takeIf { it.isJsonPrimitive }?.asString
                        ?.let { io.addProperty("storage_condition", it) }
                    (eo.get("lokasyon") ?: eo.get("location"))?.takeIf { it.isJsonPrimitive }?.asString
                        ?.let { io.addProperty("location", it) }
                    (eo.get("notlar") ?: eo.get("extra_info"))?.takeIf { it.isJsonPrimitive }?.asString
                        ?.let { io.addProperty("extra_info", it) }
                    val esikEl = eo.get("uyari_esigi") ?: eo.get("alert_threshold")
                    val esik = when {
                        esikEl == null || esikEl.isJsonNull -> null
                        esikEl.isJsonPrimitive && esikEl.asJsonPrimitive.isNumber -> esikEl.asDouble
                        esikEl.isJsonPrimitive -> esikEl.asString.replace(",", ".").toDoubleOrNull()
                        else -> null
                    }
                    if (esik != null) io.addProperty("alert_threshold", esik)
                    yeniInv.add(io)
                }
                if (yeniInv.size() > 0) {
                    root.add("inventory", yeniInv)
                    root.remove("envanter")
                }
            }
        }
    }

    private fun preferDesktop(o: JsonObject, masaustu: String, android: String) {
        if (o.has(masaustu) && o.has(android)) o.remove(android)
    }

    private fun kopyalaYoksa(o: JsonObject, kaynak: String, hedef: String) {
        val v = o.get(kaynak) ?: return
        if (v.isJsonNull) return
        val mevcut = o.get(hedef)
        val bos = mevcut == null || mevcut.isJsonNull ||
            (mevcut.isJsonPrimitive && mevcut.asString.isBlank())
        if (bos && v.isJsonPrimitive) o.add(hedef, v.deepCopy())
    }

    private fun forEachObject(root: JsonObject, key: String, action: (JsonObject) -> Unit) {
        val arr = root.get(key) as? JsonArray ?: return
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            action(o)
        }
    }

    // ── 2) Yazım çift anahtarı ───────────────────────────────────────────────

    /**
     * `gson.toJsonTree(project)` çıktısına, `mergeUnknownFields` çağrısından
     * hemen önce uygulanır. Her zaman **modelin güncel değerinden** üretir;
     * eski değeri bilinmeyen-alanExtras'ından geri eklemez → bayat köprü yok.
     */
    fun applyDesktopWriteBridges(serialized: JsonObject) {
        bridgeTodoList(serialized)
        bridgeProsedurListesi(serialized)
        bridgeLabDefteri(serialized)
        bridgeOrnekler(serialized)
        bridgeDeneyler(serialized)
    }

    /** note → icerik, timestamp → tarih, yapanlar → kimler, experiment_id → bagli_deney_id, images → ekler */
    private fun bridgeLabDefteri(serialized: JsonObject) {
        val arr = serialized.get("lab_defteri") as? JsonArray ?: return
        for (index in 0 until arr.size()) {
            val o = arr.get(index) as? JsonObject ?: continue
            o.get("note")?.takeIf { it.isJsonPrimitive && it.asString.isNotBlank() }
                ?.let { o.addProperty("icerik", it.asString) }
            o.get("timestamp")?.takeIf { it.isJsonPrimitive && it.asString.isNotBlank() }
                ?.let { o.addProperty("tarih", LabDefteriTarih.normalize(it.asString)) }
                ?: o.get("tarih")?.takeIf { it.isJsonPrimitive && it.asString.isNotBlank() }
                    ?.let { o.addProperty("tarih", LabDefteriTarih.normalize(it.asString)) }
            if (!o.has("kimler")) {
                val yapanlar = o.get("yapanlar") as? JsonArray
                if (yapanlar != null && yapanlar.size() > 0) {
                    val joined = yapanlar.mapNotNull { if (it.isJsonPrimitive) it.asString.trim() else null }
                        .filter { it.isNotEmpty() && it != ATAMA_VARSAYILAN }
                        .joinToString(", ")
                    if (joined.isNotEmpty()) {
                        o.addProperty("kimler", joined)
                    }
                }
            }
            val expId = o.get("experiment_id")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?.takeIf { it.isNotEmpty() }
            if (expId != null && !o.has("bagli_deney_id")) {
                o.addProperty("bagli_deney_id", expId)
            }

            val noteId = o.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotEmpty() }
                ?: "i$index"
            val existingEkler = (o.get("ekler") as? JsonArray)
                ?: (JsonExtras.snapshot(JsonExtras.NOTE, noteId)["ekler"] as? JsonArray)

            val images = o.get("images") as? JsonArray
            if (images != null && images.size() > 0) {
                val prevByPath = LinkedHashMap<String, JsonObject>()
                val prevByName = LinkedHashMap<String, JsonObject>()
                val prevByDriveId = LinkedHashMap<String, JsonObject>()
                val preservedNonImage = mutableListOf<JsonElement>()
                var existingDeneyEk: JsonObject? = null

                if (existingEkler != null) {
                    for (ekEl in existingEkler) {
                        val ekObj = ekEl as? JsonObject ?: continue
                        val tur = ekObj.get("type")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                        if (tur == "deney") {
                            if (existingDeneyEk == null) existingDeneyEk = ekObj.deepCopy()
                            continue
                        }
                        if (tur != null && tur != "image") {
                            preservedNonImage.add(ekObj.deepCopy())
                            continue
                        }
                        ekObj.get("path")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.takeIf { it.isNotEmpty() }?.let { prevByPath[it] = ekObj }
                        ekObj.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.takeIf { it.isNotEmpty() }?.let { prevByName[it] = ekObj }
                        ekObj.get("drive_id")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.takeIf { it.isNotEmpty() }?.let { prevByDriveId[it] = ekObj }
                    }
                }

                val ekler = JsonArray()
                if (expId != null) {
                    val deneyEk = existingDeneyEk ?: JsonObject()
                    deneyEk.addProperty("type", "deney")
                    deneyEk.addProperty("id", expId)
                    ekler.add(deneyEk)
                } else if (existingDeneyEk != null) {
                    ekler.add(existingDeneyEk)
                }
                for (nonImg in preservedNonImage) {
                    ekler.add(nonImg)
                }
                for (img in images) {
                    val path = img.takeIf { it.isJsonPrimitive }?.asString?.trim() ?: continue
                    if (path.isEmpty()) continue
                    val fileName = java.io.File(path).name.ifEmpty { path }
                    val prev = prevByPath[path] ?: prevByName[fileName] ?: prevByDriveId[path]
                    val imgEk = prev?.deepCopy() ?: JsonObject()
                    val ext = java.io.File(path).extension.lowercase()
                        .ifBlank { java.io.File(fileName).extension.lowercase() }
                        .ifBlank {
                            imgEk.get("ext")?.takeIf { it.isJsonPrimitive }?.asString?.lowercase()?.trim().orEmpty()
                        }
                        .ifBlank { "jpg" }
                    imgEk.addProperty("type", "image")
                    imgEk.addProperty("name", fileName)
                    imgEk.addProperty("path", path)
                    imgEk.addProperty("ext", ext)
                    ekler.add(imgEk)
                }
                o.add("ekler", ekler)
            }
        }
    }

    private fun bridgeOrnekler(serialized: JsonObject) {
        val arr = (serialized.get("ornekler") as? JsonArray)
            ?: (serialized.get("samples") as? JsonArray)
            ?: return
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val desc = (o.get("ad") ?: o.get("description"))?.takeIf { it.isJsonPrimitive }?.asString
            if (!desc.isNullOrBlank()) {
                o.addProperty("ad", desc)
                o.addProperty("description", desc)
            }
            val kod = (o.get("kod") ?: o.get("sample_code"))?.takeIf { it.isJsonPrimitive }?.asString
            if (!kod.isNullOrBlank()) {
                o.addProperty("kod", kod)
                o.addProperty("sample_code", kod)
            }
            val tip = (o.get("tip") ?: o.get("type"))?.takeIf { it.isJsonPrimitive }?.asString
            if (!tip.isNullOrBlank()) {
                o.addProperty("tip", tip)
                o.addProperty("type", tip)
            }
            val birim = (o.get("birim") ?: o.get("unit"))?.takeIf { it.isJsonPrimitive }?.asString
            if (!birim.isNullOrBlank()) {
                o.addProperty("birim", birim)
                o.addProperty("unit", birim)
            }
            val saklama = (o.get("saklama_kosulu") ?: o.get("storage_environment"))?.takeIf { it.isJsonPrimitive }?.asString
            if (!saklama.isNullOrBlank()) {
                o.addProperty("saklama_kosulu", saklama)
                o.addProperty("storage_environment", saklama)
            }
            val lokasyon = (o.get("lokasyon") ?: o.get("location"))?.takeIf { it.isJsonPrimitive }?.asString
            if (!lokasyon.isNullOrBlank()) {
                o.addProperty("lokasyon", lokasyon)
                o.addProperty("location", lokasyon)
            }
            val tarih = (o.get("tarih") ?: o.get("date"))?.takeIf { it.isJsonPrimitive }?.asString
            if (!tarih.isNullOrBlank()) {
                o.addProperty("tarih", tarih)
                o.addProperty("date", tarih)
            }
            val notlar = (o.get("notlar") ?: o.get("process_note"))?.takeIf { it.isJsonPrimitive }?.asString
            if (!notlar.isNullOrBlank()) {
                o.addProperty("notlar", notlar)
                o.addProperty("process_note", notlar)
            }
            val miktar = o.get("current_amount")?.takeIf { it.isJsonPrimitive }?.asDouble?.takeIf { it > 0.0 }
                ?: o.get("amount")?.takeIf { it.isJsonPrimitive }?.asDouble?.takeIf { it > 0.0 }
            if (miktar != null) {
                val mStr = if (miktar % 1.0 == 0.0) miktar.toLong().toString() else miktar.toString()
                o.addProperty("miktar", mStr)
            }
        }
        // Eski Android sürümleri için samples aynasını da tut
        if (serialized.has("ornekler") && !serialized.has("samples")) {
            serialized.add("samples", arr.deepCopy())
        }
    }

    private fun bridgeDeneyler(serialized: JsonObject) {
        val arr = (serialized.get("deneyler") as? JsonArray)
            ?: (serialized.get("experiments") as? JsonArray)
            ?: return
        val orneklerArr = serialized.get("ornekler") as? JsonArray
        val dosyalarArr = serialized.get("dosyalar") as? JsonArray
        for (el in arr) {
            val o = el as? JsonObject ?: continue
            val pb = o.get("planlananBitis")?.takeIf { it.isJsonPrimitive }?.asString
                ?: o.get("planlanan_bitis")?.takeIf { it.isJsonPrimitive }?.asString
            if (pb != null) {
                o.addProperty("planlananBitis", pb)
                o.addProperty("planlanan_bitis", pb)
            }
            // Bağlı örnek adlarını masaüstü bagli_ornekler listesine yansıt
            val sampleIds = o.get("sample_ids") as? JsonArray
            if (sampleIds != null && sampleIds.size() > 0 && !o.has("bagli_ornekler") && orneklerArr != null) {
                val idSet = sampleIds.mapNotNull { if (it.isJsonPrimitive) it.asString else null }.toSet()
                val bagli = JsonArray()
                for (ornEl in orneklerArr) {
                    val orn = ornEl as? JsonObject ?: continue
                    val oid = orn.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                    if (oid in idSet) {
                        val oad = orn.get("ad")?.takeIf { it.isJsonPrimitive }?.asString
                            ?: orn.get("description")?.takeIf { it.isJsonPrimitive }?.asString
                            ?: oid
                        bagli.add(JsonPrimitive(oad))
                    }
                }
                o.add("bagli_ornekler", bagli)
            }
            // Bağlı düzenekleri masaüstü duzenekler yapısına yansıt
            val setupIds = o.get("setup_ids") as? JsonArray
            if (setupIds != null && setupIds.size() > 0 && !o.has("duzenekler") && dosyalarArr != null) {
                val sidSet = setupIds.mapNotNull { if (it.isJsonPrimitive) it.asString else null }.toSet()
                val siseler = JsonArray()
                val tupler = JsonArray()
                val plateler = JsonArray()
                val petriler = JsonArray()
                val erlenler = JsonArray()
                for (fEl in dosyalarArr) {
                    val fo = fEl as? JsonObject ?: continue
                    val fid = fo.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                    if (fid !in sidSet) continue
                    val container = fo.get("experiment_setup") as? JsonObject
                    val containerType = container?.get("setup_type")?.takeIf { it.isJsonPrimitive }?.asString
                    if (containerType == "PETRI") {
                        val dishes = (container.get("petri_setup") as? JsonObject)?.get("petri_dishes") as? JsonArray
                            ?: container.get("petris") as? JsonArray
                        dishes?.forEach { petriler.add(it.deepCopy()) }
                    } else if (containerType == "ERLEN") {
                        val flasks = (container.get("erlen_setup") as? JsonObject)?.get("erlens") as? JsonArray
                            ?: container.get("erlens") as? JsonArray
                        flasks?.forEach { erlenler.add(it.deepCopy()) }
                    }
                    val setups = container?.get("setups") as? JsonArray
                    if (setups != null && setups.size() > 0) {
                        for (sEl in setups) {
                            val so = sEl as? JsonObject ?: continue
                            val stype = so.get("setup_type")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val sad = so.get("name")?.takeIf { it.isJsonPrimitive }?.asString
                                ?: fo.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            when {
                                stype.startsWith("PLATE_") -> {
                                    val po = JsonObject()
                                    po.addProperty("id", so.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: fid)
                                    po.addProperty("ad", sad)
                                    po.addProperty("format", stype.removePrefix("PLATE_").toIntOrNull() ?: 96)
                                    plateler.add(po)
                                }
                                stype == "TUBE" -> {
                                    val to = JsonObject()
                                    to.addProperty("id", sad.ifEmpty { fid })
                                    tupler.add(to)
                                }
                                stype == "PETRI" -> {
                                    val dishes = (so.get("petri_setup") as? JsonObject)?.get("petri_dishes") as? JsonArray
                                        ?: so.get("petris") as? JsonArray
                                    dishes?.forEach { petriler.add(it.deepCopy()) }
                                }
                                stype == "ERLEN" -> {
                                    val flasks = (so.get("erlen_setup") as? JsonObject)?.get("erlens") as? JsonArray
                                        ?: so.get("erlens") as? JsonArray
                                    flasks?.forEach { erlenler.add(it.deepCopy()) }
                                }
                                else -> {
                                    val bo = JsonObject()
                                    bo.addProperty("id", so.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: fid)
                                    bo.addProperty("ad", sad)
                                    siseler.add(bo)
                                }
                            }
                        }
                    }
                }
                val duz = JsonObject()
                duz.add("siseler", siseler)
                duz.add("tupler", tupler)
                duz.add("plateler", plateler)
                duz.add("petriler", petriler)
                duz.add("erlenler", erlenler)
                o.add("duzenekler", duz)
            } else if (o.has("duzenekler")) {
                val existingDuz = o.get("duzenekler") as? JsonObject
                if (existingDuz != null) {
                    if (!existingDuz.has("petriler")) {
                        existingDuz.add("petriler", JsonArray())
                    }
                    if (setupIds != null && setupIds.size() > 0 && dosyalarArr != null) {
                        val sidSet = setupIds.mapNotNull { if (it.isJsonPrimitive) it.asString else null }.toSet()
                        val bagliErlenler = JsonArray()
                        for (fEl in dosyalarArr) {
                            val fo = fEl as? JsonObject ?: continue
                            val fid = fo.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                            if (fid !in sidSet) continue
                            val container = fo.get("experiment_setup") as? JsonObject
                            if (container?.get("setup_type")?.takeIf { it.isJsonPrimitive }?.asString == "ERLEN") {
                                val flasks = (container.get("erlen_setup") as? JsonObject)?.get("erlens") as? JsonArray
                                    ?: container.get("erlens") as? JsonArray
                                flasks?.forEach { bagliErlenler.add(it.deepCopy()) }
                            }
                        }
                        if (bagliErlenler.size() > 0) {
                            existingDuz.add("erlenler", bagliErlenler)
                        } else if (!existingDuz.has("erlenler")) {
                            existingDuz.add("erlenler", JsonArray())
                        }
                    } else if (!existingDuz.has("erlenler")) {
                        existingDuz.add("erlenler", JsonArray())
                    }
                }
            }
        }
        if (serialized.has("deneyler") && !serialized.has("experiments")) {
            serialized.add("experiments", arr.deepCopy())
        }
    }

    private fun bridgeTodoList(serialized: JsonObject) {
        val arr = serialized.get("todo_list") as? JsonArray ?: return
        for (el in arr) {
            val o = el as? JsonObject ?: continue

            // desc (masaüstü, Gson birincil) → description (Android) aynası
            val desc = o.get("desc")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
            o.addProperty("description", desc)

            // completed (masaüstü, Gson birincil) → done (Android) aynası
            val done = o.get("completed")?.let { !it.isJsonNull && it.asBoolean } ?: false
            o.addProperty("done", done)

            // assignee ↔ assigned_to JSON düzeyinde tutarlılık
            val assigned = o.get("assigned_to") as? JsonArray
            if (assigned != null && assigned.size() > 0) {
                val joined = assigned
                    .mapNotNull { if (it.isJsonPrimitive) it.asString else null }
                    .joinToString(", ")
                o.addProperty("assignee", joined)
            } else {
                val assignee = o.get("assignee")?.takeIf { it.isJsonPrimitive }?.asString
                if (!assignee.isNullOrBlank() && assignee != ATAMA_VARSAYILAN) {
                    val liste = JsonArray()
                    liste.add(JsonPrimitive(assignee))
                    o.add("assigned_to", liste)
                }
            }

            // experiment_id ↔ bagli_deney_id (Faz 27)
            val expId = o.get("experiment_id")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?.takeIf { it.isNotEmpty() }
            if (expId != null && !o.has("bagli_deney_id")) {
                o.addProperty("bagli_deney_id", expId)
            }
        }
    }

    private fun bridgeProsedurListesi(serialized: JsonObject) {
        val arr = serialized.get("prosedur_listesi") as? JsonArray ?: return
        val bugun = java.time.LocalDate.now().toString()
        val simdiSaniye = System.currentTimeMillis() / 1000.0

        for ((index, el) in arr.withIndex()) {
            val o = el as? JsonObject ?: continue
            val procId = o.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.ifEmpty { null } ?: "i$index"
            if (!o.has("id") || o.get("id").isJsonNull || o.get("id").asString.isBlank()) {
                o.addProperty("id", procId)
            }
            val extra = JsonExtras.snapshot(JsonExtras.PROCEDURE, procId)

            // experiment_id → bagli_deney_id
            val expId = o.get("experiment_id")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?.takeIf { it.isNotEmpty() }
            if (expId != null && !o.has("bagli_deney_id")) {
                o.addProperty("bagli_deney_id", expId)
            }

            // son_guncelleme & updated_at: masaüstü paritesi ve Drive LWW senkronu için zorunludur
            val extraSonGunc = extra["son_guncelleme"]?.takeIf { it.isJsonPrimitive }?.asString
            if (!o.has("son_guncelleme") || o.get("son_guncelleme").isJsonNull || o.get("son_guncelleme").asString.isBlank()) {
                if (!extraSonGunc.isNullOrBlank()) {
                    o.addProperty("son_guncelleme", extraSonGunc)
                } else {
                    o.addProperty("son_guncelleme", bugun)
                }
            }
            val extraUpdatedAt = extra["updated_at"]
            if (!o.has("updated_at") || o.get("updated_at").isJsonNull) {
                if (extraUpdatedAt != null) {
                    o.add("updated_at", extraUpdatedAt)
                } else {
                    o.addProperty("updated_at", simdiSaniye)
                }
            }

            // adimlar: içerik-adresli ham dizi geri yüklenir; yoksa ama protocol_steps
            // doluysa (tablette oluşturulmuş/düzenlenmiş prosedür) masaüstü dizi formatına çevrilir.
            val adim = o.get("adimlar")
            val pSteps = o.get("protocol_steps") as? JsonArray
            val extraIcerik = extra["icerik"]?.takeIf { it.isJsonPrimitive }?.asString
            if (pSteps != null && pSteps.size() > 0) {
                val stepArr = JsonArray()
                val plainAdimlar = mutableListOf<String>()
                for (ps in pSteps) {
                    val pso = ps as? JsonObject ?: continue
                    val stype = pso.get("type")?.takeIf { it.isJsonPrimitive }?.asString ?: "ACTION"
                    val stepObj = JsonObject()
                    when (stype) {
                        "WAIT" -> {
                            val sec = pso.get("duration_seconds")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                            val durStr = if (sec >= 60) (sec / 60).toString() else sec.toString()
                            val unitStr = if (sec >= 60) "dk" else "sn"
                            val desc = pso.get("description")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            stepObj.addProperty("type", "wait")
                            stepObj.addProperty("duration", durStr)
                            stepObj.addProperty("unit", unitStr)
                            if (desc.isNotEmpty()) stepObj.addProperty("aciklama", desc)
                            plainAdimlar.add("Bekle: $durStr $unitStr ${desc}".trim())
                        }
                        "ADD_SUBSTANCE" -> {
                            val subName = pso.get("substance_name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val amount = pso.get("amount")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val act = pso.get("action")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val text = act.ifEmpty {
                                if (subName.isNotEmpty() && amount.isNotEmpty()) {
                                    "Madde Ekle: $subName - $amount"
                                } else if (subName.isNotEmpty()) {
                                    "Madde Ekle: $subName"
                                } else {
                                    "Madde Ekle"
                                }
                            }
                            stepObj.addProperty("type", "step")
                            stepObj.addProperty("text", text)
                            stepObj.addProperty("baslik", text)
                            stepObj.addProperty("icerik", text)
                            if (subName.isNotEmpty()) {
                                val malzObj = JsonObject().apply {
                                    addProperty("name", subName)
                                    addProperty("amount", amount)
                                    addProperty("unit", "")
                                }
                                stepObj.add("malzeme", malzObj)
                            }
                            plainAdimlar.add(text)
                        }
                        "MEASUREMENT" -> {
                            val desc = pso.get("description")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val mVal = pso.get("measured_value")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val mUnit = pso.get("unit")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val valPart = listOf(mVal, mUnit).filter { it.isNotBlank() }.joinToString(" ")
                            val text = if (desc.isNotEmpty() && valPart.isNotEmpty()) {
                                "Ölçüm: $desc ($valPart)"
                            } else if (desc.isNotEmpty()) {
                                "Ölçüm: $desc"
                            } else {
                                "Ölçüm: $valPart"
                            }
                            stepObj.addProperty("type", "step")
                            stepObj.addProperty("text", text)
                            stepObj.addProperty("baslik", text)
                            stepObj.addProperty("icerik", text)
                            if (desc.isNotEmpty()) stepObj.addProperty("aciklama", desc)
                            plainAdimlar.add(text)
                        }
                        else -> {
                            val act = pso.get("action")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val desc = pso.get("description")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            stepObj.addProperty("type", "step")
                            stepObj.addProperty("text", act.ifEmpty { desc })
                            stepObj.addProperty("aciklama", desc)
                            stepObj.addProperty("baslik", act)
                            stepObj.addProperty("icerik", desc.ifEmpty { act })
                            plainAdimlar.add(act.ifEmpty { desc })
                        }
                    }
                    stepArr.add(stepObj)
                }
                o.add("adimlar", stepArr)
                if (!o.has("icerik") || o.get("icerik")?.takeIf { it.isJsonPrimitive }?.asString.isNullOrBlank()) {
                    if (!extraIcerik.isNullOrBlank()) {
                        o.addProperty("icerik", extraIcerik)
                    } else {
                        o.addProperty("icerik", plainAdimlar.joinToString("\n"))
                    }
                }
            } else if (adim != null && adim.isJsonPrimitive && adim.asJsonPrimitive.isString) {
                val raw = AdimlarRawStore.rawFor(adim.asString)
                if (raw != null) {
                    o.add("adimlar", raw.deepCopy())
                }
                if (!o.has("icerik") || o.get("icerik")?.takeIf { it.isJsonPrimitive }?.asString.isNullOrBlank()) {
                    if (!extraIcerik.isNullOrBlank()) {
                        o.addProperty("icerik", extraIcerik)
                    } else {
                        o.addProperty("icerik", adim.asString)
                    }
                }
            } else {
                if (!o.has("icerik")) {
                    if (!extraIcerik.isNullOrBlank()) {
                        o.addProperty("icerik", extraIcerik)
                    } else {
                        o.addProperty("icerik", "")
                    }
                }
            }

            // malzeme çift yazımı: isim↔name, miktar↔amount, birim↔unit,
            // inventory_id↔env_id, aciklama↔description
            val malzemeler = o.get("malzemeler") as? JsonArray ?: run {
                val bosMalz = JsonArray()
                o.add("malzemeler", bosMalz)
                bosMalz
            }
            for (m in malzemeler) {
                val mo = m as? JsonObject ?: continue
                copyKey(mo, "isim", "name")
                copyKey(mo, "miktar", "amount")
                copyKey(mo, "birim", "unit")
                copyKey(mo, "inventory_id", "env_id")
                copyKey(mo, "aciklama", "description")
                copyKey(mo, "derisim_birimi", "concentration_unit")
                copyKey(mo, "hazirlama_hacmi_ml", "target_volume_ml")
                copyKey(mo, "mol_agirligi", "mw")
            }
        }
    }

    private fun copyKey(o: JsonObject, from: String, to: String) {
        val v = o.get(from) ?: return
        o.add(to, v.deepCopy())
    }
}

// ── adimlar HAM DİZİ DEPOSU ──────────────────────────────────────────────────

/**
 * Masaüstü `adimlar[{baslik,icerik}]` dizisinin, Android düz metnine
 * dönüştürülmeden önceki ham hâli. **İçerik-adresli**: anahtar = düz metnin
 * kendisi; böylece kimlik gerekmez, düzenleme tespiti doğal olarak yapılır
 * (metin değişirse ham dizi eşleşmez → yeni metin yazılır).
 */
object AdimlarRawStore {
    private const val MAX_GIRDI = 512
    private val hamDizi = ConcurrentHashMap<String, JsonArray>()

    /** Diziyi Android düz metnine çevirir (`baslik: icerik` veya `text` satırları). */
    fun flatten(element: JsonElement?): String {
        val arr = element as? JsonArray ?: return ""
        val satirlar = ArrayList<String>(arr.size())
        for (el in arr) {
            if (el.isJsonPrimitive) {
                val s = el.asString.trim()
                if (s.isNotEmpty()) satirlar += s
                continue
            }
            val o = el as? JsonObject ?: continue
            val baslik = o.get("baslik")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            val icerik = o.get("icerik")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (baslik.isNotEmpty() || icerik.isNotEmpty()) {
                satirlar += if (baslik.isNotEmpty()) "$baslik: $icerik" else icerik
            } else {
                val text = o.get("text")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val aciklama = o.get("aciklama")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val duration = o.get("duration")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val unit = o.get("unit")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                when {
                    text.isNotEmpty() && aciklama.isNotEmpty() -> satirlar += "$text: $aciklama"
                    text.isNotEmpty() -> satirlar += text
                    duration.isNotEmpty() -> satirlar += "Bekle: $duration $unit".trim()
                }
            }
        }
        return satirlar.joinToString("\n")
    }

    fun remember(flat: String, raw: JsonArray) {
        if (hamDizi.size >= MAX_GIRDI) hamDizi.clear()
        hamDizi[flat] = raw
    }

    fun rawFor(flat: String?): JsonArray? = flat?.let { hamDizi[it] }
}

/**
 * `Procedure.adimlar` alan tipi köprüsü:
 * - **Okuma:** JSON string → aynen; JSON dizi (`[{baslik,icerik}]`, masaüstü)
 *   → düz metne çevrilip ham hâli [AdimlarRawStore]'a yazılır; başka tipler atlanır.
 * - **Yazma:** ham dizi eşleşirse dizi olarak geri yazılır; eşleşmiyorsa
 *   (kullanıcı düzenledi) düz metin yazılır.
 */
class ProcedureAdimlarAdapter : TypeAdapter<String>() {

    override fun write(out: JsonWriter, value: String?) {
        if (value == null) {
            out.nullValue()
            return
        }
        val raw = AdimlarRawStore.rawFor(value)
        if (raw != null) {
            writeTree(out, raw.deepCopy())
        } else {
            out.value(value)
        }
    }

    override fun read(inp: JsonReader): String {
        return when (inp.peek()) {
            JsonToken.NULL -> {
                inp.nextNull()
                ""
            }
            JsonToken.STRING -> inp.nextString()
            JsonToken.BEGIN_ARRAY -> {
                val dizi = JsonArray()
                inp.beginArray()
                while (inp.hasNext()) {
                    when (inp.peek()) {
                        JsonToken.BEGIN_OBJECT -> dizi.add(readObject(inp))
                        else -> inp.skipValue()
                    }
                }
                inp.endArray()
                val flat = AdimlarRawStore.flatten(dizi)
                AdimlarRawStore.remember(flat, dizi)
                flat
            }
            else -> {
                inp.skipValue()
                ""
            }
        }
    }

    private fun readObject(inp: JsonReader): JsonObject {
        val o = JsonObject()
        inp.beginObject()
        while (inp.hasNext()) {
            when (val name = inp.nextName()) {
                "baslik", "icerik", "type", "text", "aciklama", "duration", "unit" -> o.add(name, readPrimitiveOrSkip(inp))
                else -> inp.skipValue()
            }
        }
        inp.endObject()
        return o
    }

    private fun readPrimitiveOrSkip(inp: JsonReader): JsonElement {
        return when (inp.peek()) {
            JsonToken.STRING -> JsonPrimitive(inp.nextString())
            JsonToken.NUMBER -> JsonPrimitive(inp.nextDouble())
            JsonToken.BOOLEAN -> JsonPrimitive(inp.nextBoolean())
            JsonToken.NULL -> {
                inp.nextNull()
                com.google.gson.JsonNull.INSTANCE
            }
            else -> {
                inp.skipValue()
                com.google.gson.JsonNull.INSTANCE
            }
        }
    }

    private fun writeTree(out: JsonWriter, e: JsonElement) {
        when {
            e.isJsonNull -> out.nullValue()
            e.isJsonObject -> {
                out.beginObject()
                for ((k, v) in e.asJsonObject.entrySet()) {
                    out.name(k)
                    writeTree(out, v)
                }
                out.endObject()
            }
            e.isJsonArray -> {
                out.beginArray()
                for (v in e.asJsonArray) writeTree(out, v)
                out.endArray()
            }
            e.asJsonPrimitive.isBoolean -> out.value(e.asBoolean)
            e.asJsonPrimitive.isNumber -> out.value(e.asNumber)
            else -> out.value(e.asString)
        }
    }
}
