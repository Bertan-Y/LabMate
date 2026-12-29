package com.labmate.app.data

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 18 — K2/K3 parite köprüleri (`docs/android-parite-sozlesmesi.md` §3.1, §3.3, §4.1).
 *
 * Her test, `ProjectFileLoader.parseProjectJson` ile aynı zinciri takip eder:
 * `JsonParser` → `DesktopBridge.preParseNormalize` → `Gson.fromJson` →
 * `normalize()` → `captureUnknownFields(ağaç)`; yazım zinciri
 * `gson.toJsonTree` → `mergeUnknownFields` (içinde `applyDesktopWriteBridges`).
 */
class DesktopBridgeTest {

    private val gson = Gson()

    private fun fixture(ad: String): String {
        val akis = javaClass.classLoader!!.getResourceAsStream("fixtures/$ad")
            ?: throw IllegalStateException("Fixture bulunamadi: $ad")
        return akis.readBytes().toString(Charsets.UTF_8)
    }

    /** Loader ile aynı okuma zinciri (çakışma-önceden-temizleme dahil). */
    private fun load(raw: String): Project {
        val tree = JsonParser.parseString(raw).asJsonObject
        DesktopBridge.preParseNormalize(tree)
        val project = gson.fromJson(tree, Project::class.java).normalize()
        captureUnknownFields(project, tree)
        return project
    }

    /** Repository ile aynı yazım zinciri (saveSingleProject içi). */
    private fun write(project: Project): JsonObject =
        mergeUnknownFields(project, gson.toJsonTree(project).asJsonObject)

    // ── K2 — kök liste anahtarları ───────────────────────────────────────────

    @Test
    fun `k2 masaustu lab_defteri ve prosedur_listesi modeli doldurur`() {
        val p = load(fixture("desktop_project_bridges.json"))

        assertEquals(2, p.labNotebook.size)
        assertEquals("note-f18-0001", p.labNotebook[0].id)
        // icerik gibi masaüstü alanları girdi extras'ından korunur (§4.2 alan
        // köprüsü bu fazda değil); model tarafı null-güvenli doldurulur.
        assertEquals(
            "Masaüstü not defteri girdisi — köprü round-trip kanıtı.",
            JsonExtras.snapshot(JsonExtras.NOTE, p.labNotebook[0].id)["icerik"]!!.asString,
        )
        assertEquals("Masaüstü not defteri girdisi — köprü round-trip kanıtı.", p.labNotebook[0].note)
        assertTrue(p.labNotebook[1].isEmergency)
        assertEquals("note-f18-0002", p.labNotebook[1].id)

        assertEquals(1, p.procedures.size)
        assertEquals("Sterilizasyon", p.procedures[0].ad)
        assertEquals("Etil Alkol", p.procedures[0].malzemeler[0].isim)
    }

    @Test
    fun `k2 eski android anahtarlari lab_notebook ve procedures hala okunur`() {
        val ham = """
            {
              "id": "f18-legacy-1",
              "ad": "Eski Android",
              "lab_notebook": [{"note": "Eski not", "timestamp": "01.10.2026 09:00"}],
              "procedures": [{"id": "pr-legacy", "ad": "Eski Prosedur", "adimlar": "satır-1"}]
            }
        """.trimIndent()
        val p = load(ham)

        assertEquals(1, p.labNotebook.size)
        assertEquals("Eski not", p.labNotebook[0].note)
        assertEquals(1, p.procedures.size)
        assertEquals("Eski Prosedur", p.procedures[0].ad)
        assertEquals("satır-1", p.procedures[0].adimlar)
    }

    @Test
    fun `k2 yazimda yalnizca masaustu anahtari uretilir eski anahtar uretilmez`() {
        val p = load(fixture("desktop_project_bridges.json"))
        val out = write(p)

        assertTrue(out.has("lab_defteri"))
        assertFalse("eski Android anahtarı yazılmaz", out.has("lab_notebook"))
        assertTrue(out.has("prosedur_listesi"))
        assertFalse("eski Android anahtarı yazılmaz", out.has("procedures"))
        assertEquals(2, out.getAsJsonArray("lab_defteri").size())
        assertEquals(1, out.getAsJsonArray("prosedur_listesi").size())
    }

    @Test
    fun `k2 cakisan iki kok anahtar varsa masaustu kazanir`() {
        val ham = """
            {
              "id": "f18-conflict-1",
              "ad": "Cakisma",
              "lab_defteri": [{"id": "n-d", "icerik": "masaustu-not"}],
              "lab_notebook": [{"note": "android-not"}]
            }
        """.trimIndent()
        val p = load(ham)

        assertEquals(1, p.labNotebook.size)
        assertEquals("masaustu-not", JsonExtras.snapshot(JsonExtras.NOTE, "n-d")["icerik"]!!.asString)
        assertFalse(p.labNotebook.any { it.note == "android-not" })
    }

    @Test
    fun `k2 bilinmeyen alanlar eski anahtarla duplike uretmez`() {
        val p = load(fixture("desktop_project_bridges.json"))
        val out = write(p)

        val extras = p.getExtra()
        assertFalse(extras.containsKey("lab_defteri"))
        assertFalse(extras.containsKey("lab_notebook"))
        assertFalse(extras.containsKey("prosedur_listesi"))
        assertFalse(extras.containsKey("procedures"))
        // yazılan ağaçta tek anahtar: kök seviyesinde ikinci kopya yok
        assertEquals(1, out.keySet().count { it in setOf("lab_defteri", "lab_notebook") })
        assertEquals(1, out.keySet().count { it in setOf("prosedur_listesi", "procedures") })
    }

    @Test
    fun `k2 not girdisi masaustu alanlari round tripte geri gelir`() {
        val p = load(fixture("desktop_project_bridges.json"))
        val out = write(p)

        val kaynak = JsonParser.parseString(fixture("desktop_project_bridges.json")).asJsonObject
        val kaynakNot = kaynak.getAsJsonArray("lab_defteri").get(0).asJsonObject
        val yazilanNot = out.getAsJsonArray("lab_defteri").get(0).asJsonObject

        for (anahtar in kaynakNot.keySet()) {
            if (anahtar == "tarih") {
                assertEquals("not.tarih", LabDefteriTarih.normalize(kaynakNot.get(anahtar).asString), yazilanNot.get(anahtar).asString)
                continue
            }
            assertEquals("not.$anahtar", kaynakNot.get(anahtar), yazilanNot.get(anahtar))
        }
        // Android ek anahtarlari (D-1 benzeri kabul): Bos yer tutucular yazilir
        assertTrue(yazilanNot.has("timestamp"))
        assertTrue(yazilanNot.has("yapanlar"))
    }

    @Test
    fun `k2 prosedur adimlar dizisi okunur duz metne ve yazimda birebir geri doner`() {
        val ham = fixture("desktop_project_bridges.json")
        val p = load(ham)

        // okuma: dizi → "baslik: icerik" satırları (UI bu metni kullanır)
        assertEquals("Hazırlık: Masayı temizle\nUygulama: Sterilize et", p.procedures[0].adimlar)

        // yazma: ham dizi içerik-adresli olarak birebir geri gelir
        val out = write(p)
        val yazilanAdimlar = out.getAsJsonArray("prosedur_listesi").get(0).asJsonObject.get("adimlar")
        val kaynakAdimlar = JsonParser.parseString(ham).asJsonObject
            .getAsJsonArray("prosedur_listesi").get(0).asJsonObject.get("adimlar")
        assertTrue("adimlar yazimda dizi olmali", yazilanAdimlar.isJsonArray)
        assertEquals(kaynakAdimlar, yazilanAdimlar)
    }

    @Test
    fun `k2 prosedur adimlar duzenlenirse duz metin yazilir`() {
        val p = load(fixture("desktop_project_bridges.json"))
        p.procedures[0].adimlar = "Yeni düzenlenmiş satır"

        val out = write(p)
        val adim = out.getAsJsonArray("prosedur_listesi").get(0).asJsonObject.get("adimlar")
        assertTrue(adim.isJsonPrimitive)
        assertEquals("Yeni düzenlenmiş satır", adim.asString)
    }

    @Test
    fun `k2 malzeme masaustu alanlari gorunur ve yazimda cift anahtar uretilir`() {
        val p = load(fixture("desktop_project_bridges.json"))
        val ilk = p.procedures[0].malzemeler[0]
        assertEquals("Etil Alkol", ilk.isim)
        assertEquals("70", ilk.miktar)
        assertEquals("%", ilk.birim)
        assertEquals("e1", ilk.inventoryId)

        val out = write(p)
        val malzeme = out.getAsJsonArray("prosedur_listesi").get(0).asJsonObject
            .getAsJsonArray("malzemeler").get(0).asJsonObject
        // Android anahtarlari
        assertEquals("Etil Alkol", malzeme.get("isim").asString)
        assertEquals("70", malzeme.get("miktar").asString)
        assertEquals("%", malzeme.get("birim").asString)
        assertEquals("e1", malzeme.get("inventory_id").asString)
        // masaüstü anahtarlari (çift yazım)
        assertEquals("Etil Alkol", malzeme.get("name").asString)
        assertEquals("70", malzeme.get("amount").asString)
        assertEquals("%", malzeme.get("unit").asString)
        assertEquals("e1", malzeme.get("env_id").asString)
    }

    @Test
    fun `k2 malzeme aciklama cakismasinda birincil anahtar kazanir ve description aynasi uretilir`() {
        val cakisma = load(
            """{"id":"f18-ack1","ad":"T","prosedur_listesi":[
                 {"id":"p-ack1","ad":"P","malzemeler":[
                   {"name":"X","amount":"1","unit":"adet",
                    "aciklama":"birincil","description":"eski"}]}]}""",
        )
        assertEquals("birincil", cakisma.procedures[0].malzemeler[0].aciklama)

        val out = write(cakisma)
        val malzeme = out.getAsJsonArray("prosedur_listesi").get(0).asJsonObject
            .getAsJsonArray("malzemeler").get(0).asJsonObject
        assertEquals("birincil", malzeme.get("aciklama").asString)
        assertEquals("birincil", malzeme.get("description").asString)
        assertTrue("prosedür extras'ına sızmamalı", JsonExtras.snapshot(JsonExtras.PROCEDURE, "p-ack1").isEmpty())

        val yalin = load(
            """{"id":"f18-ack2","ad":"T","prosedur_listesi":[
                 {"id":"p-ack2","ad":"P","malzemeler":[
                   {"isim":"Y","miktar":"2","birim":"adet","description":"yalniz-aciklama"}]}]}""",
        )
        assertEquals("yalniz-aciklama", yalin.procedures[0].malzemeler[0].aciklama)
    }

    // ── K3 — todo alan köprüleri ─────────────────────────────────────────────

    @Test
    fun `k3 desc masaustu oncelikli okunur description fallback olur`() {
        val cakisma = load(
            """{"id":"f18-t1","ad":"T","todo_list":[
                 {"id":"t-c","task":"G","desc":"masaustu","description":"android"}]}""",
        )
        assertEquals("masaustu", cakisma.todoList[0].description)

        val fallback = load(
            """{"id":"f18-t2","ad":"T","todo_list":[
                 {"id":"t-f","task":"G","description":"yalniz-android"}]}""",
        )
        assertEquals("yalniz-android", fallback.todoList[0].description)
    }

    @Test
    fun `k3 completed masaustu oncelikli okunur done fallback olur`() {
        val cakisma = load(
            """{"id":"f18-t3","ad":"T","todo_list":[
                 {"id":"t-c","task":"G","completed":true,"done":false}]}""",
        )
        assertTrue(cakisma.todoList[0].done)

        val fallback = load(
            """{"id":"f18-t4","ad":"T","todo_list":[
                 {"id":"t-f","task":"G","done":true}]}""",
        )
        assertTrue(fallback.todoList[0].done)
    }

    @Test
    fun `k3 yazimda desc ve description completed ve done ikisi de uretilir`() {
        val p = load(fixture("desktop_project_bridges.json"))
        val out = write(p)
        val todo = out.getAsJsonArray("todo_list").get(0).asJsonObject

        assertEquals("0.1–0.6 µM arası 6 nokta", todo.get("desc").asString)
        assertEquals("0.1–0.6 µM arası 6 nokta", todo.get("description").asString)
        assertFalse(todo.get("completed").asBoolean)
        assertFalse(todo.get("done").asBoolean)
    }

    @Test
    fun `k3 duzenleme sonrasi eski deger extra dan geri gelmez`() {
        val p = load(fixture("desktop_project_bridges.json"))
        p.todoList[0].description = "Yeni açıklama"
        p.todoList[0].done = true

        val out = write(p)
        val todo = out.getAsJsonArray("todo_list").get(0).asJsonObject
        assertEquals("Yeni açıklama", todo.get("desc").asString)
        assertEquals("Yeni açıklama", todo.get("description").asString)
        assertTrue(todo.get("completed").asBoolean)
        assertTrue(todo.get("done").asBoolean)
    }

    @Test
    fun `k3 assigned_to listesi assignee alanina yansir ve yazimda ikisi de vardir`() {
        val p = load(fixture("desktop_project_bridges.json"))
        val todo = p.todoList[0]
        assertEquals(listOf("Kerem Aydın", "Elif Demir"), todo.assignedTo.toList())
        assertEquals("Kerem Aydın, Elif Demir", todo.assignee)

        val out = write(p)
        val yazi = out.getAsJsonArray("todo_list").get(0).asJsonObject
        val assigned = yazi.get("assigned_to").asJsonArray.map { it.asString }
        assertEquals(listOf("Kerem Aydın", "Elif Demir"), assigned)
        assertEquals("Kerem Aydın, Elif Demir", yazi.get("assignee").asString)
    }

    @Test
    fun `k3 assignee ters koprusu assigned_to listesi uretir`() {
        val p = load(
            """{"id":"f18-t5","ad":"T","todo_list":[
                 {"id":"t-r","task":"G","assignee":"Ali, Veli","assigned_to":[]}]}""",
        )
        assertEquals(listOf("Ali", "Veli"), p.todoList[0].assignedTo.toList())

        val out = write(p)
        val yazi = out.getAsJsonArray("todo_list").get(0).asJsonObject
        assertEquals(listOf("Ali", "Veli"), yazi.get("assigned_to").asJsonArray.map { it.asString })
    }

    @Test
    fun `k3 atama varsayilani geri kopru ile liste uretmez`() {
        val p = load(
            """{"id":"f18-t6","ad":"T","todo_list":[
                 {"id":"t-d","task":"G","assignee":"Araştırmacı","assigned_to":[]}]}""",
        )
        assertTrue(p.todoList[0].assignedTo.isEmpty())

        val out = write(p)
        assertTrue(out.getAsJsonArray("todo_list").get(0).asJsonObject.get("assigned_to").asJsonArray.isEmpty())
    }

    @Test
    fun `k3 notified ve updated_at extra dan korunur desc completed extra ya dusmez`() {
        val p = load(fixture("desktop_project_bridges.json"))

        val extras = JsonExtras.snapshot(JsonExtras.TODO, "t18bridge01")
        assertFalse("desc artık tipli alan", extras.containsKey("desc"))
        assertFalse("completed artık tipli alan", extras.containsKey("completed"))
        assertFalse("description bilinen alternate", extras.containsKey("description"))
        assertFalse("done bilinen alternate", extras.containsKey("done"))
        assertTrue(extras.containsKey("notified"))
        assertTrue(extras.containsKey("updated_at"))

        val out = write(p)
        val todo = out.getAsJsonArray("todo_list").get(0).asJsonObject
        assertTrue(todo.get("notified").isJsonArray)
        assertEquals(1790000000.0, todo.get("updated_at").asDouble, 0.0)
        assertEquals("Elif Demir", out.getAsJsonArray("todo_list").get(1).asJsonObject.get("completed_by").asString)
    }

    // ── Yuvarlak dönüş: gerçek masaüstü şeması ───────────────────────────────

    @Test
    fun `round trip masaustu anahtarlarini icerigi ve bilinmeyen alanlari korur`() {
        val ham = fixture("desktop_project_bridges.json")
        val kaynak = JsonParser.parseString(ham).asJsonObject
        val p = load(ham)
        val out = write(p)

        // kök bilinen masaüstü anahtarları
        assertEquals("f18bridge001", out.get("id").asString)
        assertEquals("Köprü Faz 18", out.get("ad").asString)

        // kök bilinmeyen (masaüstü) alanlar sağ kalmalı
        assertEquals(kaynak.get("uyeler"), out.get("uyeler"))
        assertEquals(kaynak.get("islem_gecmisi"), out.get("islem_gecmisi"))
        assertEquals(kaynak.get("envanter_paylasim"), out.get("envanter_paylasim"))
        assertEquals(kaynak.get("deleted_todo_ids"), out.get("deleted_todo_ids"))

        // K2: liste anahtarları + girdi içerikleri
        val kaynakNotlar = kaynak.getAsJsonArray("lab_defteri")
        val yazilanNotlar = out.getAsJsonArray("lab_defteri")
        assertEquals(kaynakNotlar.size(), yazilanNotlar.size())
        for (i in 0 until kaynakNotlar.size()) {
            val k = kaynakNotlar.get(i).asJsonObject
            val y = yazilanNotlar.get(i).asJsonObject
            for (anahtar in k.keySet()) {
                if (anahtar == "tarih") {
                    assertEquals("not[$i].tarih", LabDefteriTarih.normalize(k.get(anahtar).asString), y.get(anahtar).asString)
                    continue
                }
                assertEquals("not[$i].$anahtar", k.get(anahtar), y.get(anahtar))
            }
        }

        val kaynakPro = kaynak.getAsJsonArray("prosedur_listesi").get(0).asJsonObject
        val yazilanPro = out.getAsJsonArray("prosedur_listesi").get(0).asJsonObject
        for (anahtar in kaynakPro.keySet()) {
            if (anahtar == "malzemeler") continue // çift anahtar: aşağıdaki açık kontrol
            assertEquals("prosedur.$anahtar", kaynakPro.get(anahtar), yazilanPro.get(anahtar))
        }
        // malzeme çift anahtarları
        val kaynakMalzeme = kaynakPro.getAsJsonArray("malzemeler").get(0).asJsonObject
        val malzeme = yazilanPro.getAsJsonArray("malzemeler").get(0).asJsonObject
        for (anahtar in kaynakMalzeme.keySet()) {
            assertEquals("malzeme.$anahtar", kaynakMalzeme.get(anahtar), malzeme.get(anahtar))
        }
        assertEquals("Etil Alkol", malzeme.get("name").asString)
        assertEquals("Etil Alkol", malzeme.get("isim").asString)

        // K3: todo semantic eşitlik (masaüstü anahtarları)
        for (i in 0 until kaynak.getAsJsonArray("todo_list").size()) {
            val k = kaynak.getAsJsonArray("todo_list").get(i).asJsonObject
            val y = out.getAsJsonArray("todo_list").get(i).asJsonObject
            assertEquals("todo[$i].id", k.get("id"), y.get("id"))
            assertEquals("todo[$i].task", k.get("task"), y.get("task"))
            assertEquals("todo[$i].desc", k.get("desc"), y.get("desc"))
            assertEquals("todo[$i].completed", k.get("completed"), y.get("completed"))
            assertEquals("todo[$i].assigned_to", k.get("assigned_to"), y.get("assigned_to"))
            assertEquals("todo[$i].completed_by", k.get("completed_by"), y.get("completed_by"))
            assertEquals("todo[$i].notified", k.get("notified"), y.get("notified"))
            assertEquals("todo[$i].updated_at", k.get("updated_at"), y.get("updated_at"))
            // Android ayna anahtarları da tutarlı
            assertEquals(k.get("desc").asString, y.get("description").asString)
            assertEquals(k.get("completed").asBoolean, y.get("done").asBoolean)
        }

        // ikinci tur: yazılan ağaç tekrar okunabilir ve aynı görünür
        val p2 = load(out.toString())
        assertEquals(p.labNotebook.map { it.id }, p2.labNotebook.map { it.id })
        assertEquals(p.procedures[0].adimlar, p2.procedures[0].adimlar)
        assertEquals(p.todoList[0].description, p2.todoList[0].description)
        assertEquals(p.todoList[0].done, p2.todoList[0].done)
        assertEquals(p.todoList[0].assignedTo.toList(), p2.todoList[0].assignedTo.toList())
    }

    @Test
    fun `round trip ProjectFileLoader plaintext olarak geri okunur`() {
        val ham = fixture("desktop_project_bridges.json")
        val p = load(ham)
        val out = write(p)

        val loader = ProjectFileLoader(mockk(relaxed = true), gson, mockk(relaxed = true))
        val temp = java.io.File.createTempFile("LM_Project_f18bridge001", ".json")
        try {
            temp.writeText(out.toString())
            val sonuc = loader.loadFromFile(temp)
            assertTrue(sonuc.readAsPlaintext)
            assertEquals("f18bridge001", sonuc.project.id)
            assertEquals(2, sonuc.project.labNotebook.size)
            assertEquals("Sterilizasyon", sonuc.project.procedures[0].ad)
            assertEquals("0.1–0.6 µM arası 6 nokta", sonuc.project.todoList[0].description)
            assertFalse(sonuc.project.todoList[0].done)
            assertEquals("Kerem Aydın, Elif Demir", sonuc.project.todoList[0].assignee)
            // kök bilinmeyen alanlar loader sonrası da extras'ta
            assertTrue(sonuc.project.getExtra().containsKey("envanter_paylasim"))
        } finally {
            temp.delete()
        }
    }

    @Test
    fun `k2 mobilde olusturulan prosedur masaustu alanlariyla zenginlestirilir`() {
        val proc = Procedure(
            id = "mobile-proc-1",
            ad = "Hücre Lizisi",
            protocolSteps = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    ProcedureStep(type = "ACTION", action = "Masayı hazırla"),
                    ProcedureStep(type = "WAIT", durationSeconds = 120, description = "İnkübasyon"),
                    ProcedureStep(type = "ADD_SUBSTANCE", substanceName = "Lizis Tamponu", amount = "500 µL"),
                    ProcedureStep(type = "MEASUREMENT", description = "pH kontrolü", measuredValue = "7.4", unit = "pH")
                )
            )
        )
        val p = Project(id = "proj-mobile-proc", ad = "Test Proje").apply {
            procedures.add(proc)
        }
        val out = write(p)
        val pList = out.getAsJsonArray("prosedur_listesi")
        assertEquals(1, pList.size())
        val po = pList.get(0).asJsonObject

        assertEquals("Hücre Lizisi", po.get("ad").asString)
        assertTrue(po.has("son_guncelleme"))
        assertTrue(po.has("updated_at"))
        assertTrue(po.has("icerik"))
        assertTrue("icerik bos olmamali", po.get("icerik").asString.isNotBlank())

        val adimlar = po.getAsJsonArray("adimlar")
        assertEquals(4, adimlar.size())
        assertEquals("step", adimlar.get(0).asJsonObject.get("type").asString)
        assertEquals("wait", adimlar.get(1).asJsonObject.get("type").asString)
        assertEquals("2", adimlar.get(1).asJsonObject.get("duration").asString)
        assertEquals("dk", adimlar.get(1).asJsonObject.get("unit").asString)
        assertEquals("step", adimlar.get(2).asJsonObject.get("type").asString)
        assertTrue(adimlar.get(2).asJsonObject.has("malzeme"))
        assertEquals("Lizis Tamponu", adimlar.get(2).asJsonObject.getAsJsonObject("malzeme").get("name").asString)
        assertEquals("step", adimlar.get(3).asJsonObject.get("type").asString)
        assertTrue(adimlar.get(3).asJsonObject.get("text").asString.contains("7.4 pH"))
    }

    @Test
    fun `k2 bridgeLabDefteri ekler icinde drive_id korur ve ext yazar`() {
        val ham = """
            {
              "id": "proj-ekler-1",
              "ad": "Ekler Test",
              "lab_defteri": [
                {
                  "id": "note-ek-1",
                  "icerik": "Jel görüntüsü eklendi",
                  "tarih": "20.11.2026 14:30",
                  "ekler": [
                    {
                      "type": "image",
                      "name": "jel_sonuc.PNG",
                      "path": "media/jel_sonuc.PNG",
                      "drive_id": "drv-img-98765"
                    },
                    {
                      "type": "image",
                      "name": "drive_only_img",
                      "drive_id": "drv-only-43210",
                      "ext": "webp"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val p = load(ham)
        assertEquals(2, p.labNotebook[0].images.size)

        val out = write(p)
        val notObj = out.getAsJsonArray("lab_defteri").get(0).asJsonObject
        val ekler = notObj.getAsJsonArray("ekler")
        assertEquals(2, ekler.size())

        val ilk = ekler.get(0).asJsonObject
        assertEquals("image", ilk.get("type").asString)
        assertEquals("drv-img-98765", ilk.get("drive_id").asString)
        assertEquals("png", ilk.get("ext").asString)
        assertEquals("jel_sonuc.PNG", ilk.get("name").asString)

        val ikinci = ekler.get(1).asJsonObject
        assertEquals("image", ikinci.get("type").asString)
        assertEquals("drv-only-43210", ikinci.get("drive_id").asString)
        assertEquals("webp", ikinci.get("ext").asString)
    }

    @Test
    fun `k2 bridgeLabDefteri mobil gorsellerde ext alanini uzantidan veya varsayilan jpg ile yazar`() {
        val not = NotebookEntry(
            id = "note-mob-img-1",
            note = "Mobil fotoğraf",
            images = java.util.concurrent.CopyOnWriteArrayList(
                listOf("/storage/emulated/0/lab/ornek.JPEG", "uzantisiz_gorsel")
            )
        )
        val p = Project(id = "proj-ekler-2", ad = "Mobil Ekler").apply {
            labNotebook.add(not)
        }

        val out = write(p)
        val ekler = out.getAsJsonArray("lab_defteri").get(0).asJsonObject.getAsJsonArray("ekler")
        assertEquals(2, ekler.size())
        assertEquals("jpeg", ekler.get(0).asJsonObject.get("ext").asString)
        assertEquals("jpg", ekler.get(1).asJsonObject.get("ext").asString)
    }
}
