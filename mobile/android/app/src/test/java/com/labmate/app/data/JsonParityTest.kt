package com.labmate.app.data

import com.google.gson.Gson
import com.google.gson.JsonPrimitive
import com.labmate.app.logic.proseduruKopyala
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonParityTest {

    private val gson = Gson()

    private val rawProjectJson = """
        {
          "id": "p-1",
          "ad": "Deneme",
          "bilinmeyen_proje_alani": "masaustunden-geldi",
          "sayisal": 7,
          "ic_nesne": {"a": 1},
          "dosyalar": [
            {"id": "f-1", "name": "rapor.pdf", "type": "file", "yeni_dosya_alani": true}
          ]
        }
    """.trimIndent()

    private fun load(): Project {
        val project = gson.fromJson(rawProjectJson, Project::class.java)
        captureUnknownFields(project, rawProjectJson)
        return project
    }

    @Test
    fun `bilinmeyen proje alanlari yakalanir bilinen alanlar yakalanmaz`() {
        val extra = load().getExtra()
        assertTrue(extra.containsKey("bilinmeyen_proje_alani"))
        assertEquals("masaustunden-geldi", extra["bilinmeyen_proje_alani"]!!.asString)
        assertEquals(7, extra["sayisal"]!!.asInt)
        assertTrue(extra["ic_nesne"]!!.isJsonObject)
        assertFalse(extra.containsKey("id"))
        assertFalse(extra.containsKey("ad"))
        assertFalse(extra.containsKey("dosyalar"))
        assertFalse(extra.containsKey("envanter_migrated"))
    }

    @Test
    fun `bilinmeyen dosya alanlari dosya kapsaminda yakalanir`() {
        load()
        val fileExtra = JsonExtras.snapshot(JsonExtras.FILE, "f-1")
        assertTrue(fileExtra.containsKey("yeni_dosya_alani"))
        assertTrue(fileExtra["yeni_dosya_alani"]!!.asBoolean)
        assertFalse(fileExtra.containsKey("name"))
        assertFalse(fileExtra.containsKey("type"))
    }

    @Test
    fun `yazim sirasinda bilinmeyen alanlar cevrimdisi geri gelir`() {
        val project = load()
        project.ad = "Degisti"
        val out = mergeUnknownFields(project, gson.toJsonTree(project).asJsonObject)

        assertEquals("Degisti", out.get("ad").asString)
        assertEquals("masaustunden-geldi", out.get("bilinmeyen_proje_alani").asString)
        assertEquals(7, out.get("sayisal").asInt)
        assertEquals(1, out.get("ic_nesne").asJsonObject.get("a").asInt)

        val file = out.getAsJsonArray("dosyalar").get(0).asJsonObject
        assertTrue(file.get("yeni_dosya_alani").asBoolean)
    }

    @Test
    fun `copy bilinmeyen alanlari ve id yi korur`() {
        val project = load()
        val copied = project.copy(ad = "Kopya")

        assertEquals(project.id, copied.id)
        assertEquals("masaustunden-geldi", copied.getExtra()["bilinmeyen_proje_alani"]!!.asString)

        val out = mergeUnknownFields(copied, gson.toJsonTree(copied).asJsonObject)
        assertEquals("Kopya", out.get("ad").asString)
        assertTrue(out.has("bilinmeyen_proje_alani"))
    }

    @Test
    fun `transient alanlar json a sizmaz`() {
        val project = load()
        project.loadError = "bozuk"
        project.sourceFileName = "x.json"

        val obj = gson.toJsonTree(project).asJsonObject
        assertFalse(obj.has("loadError"))
        assertFalse(obj.has("sourceFileName"))
        assertFalse(knownJsonKeys(Project::class.java).contains("loadError"))
        assertFalse(knownJsonKeys(Project::class.java).contains("sourceFileName"))
    }

    @Test
    fun `knownJsonKeys alan adlarini ve serializedName i kapsar`() {
        val keys = knownJsonKeys(Project::class.java)
        assertTrue(keys.contains("id"))
        assertTrue(keys.contains("ad"))
        assertTrue(keys.contains("todo_list"))
        assertTrue(keys.contains("envanter_migrated"))
        assertTrue(keys.contains("atanabilir_kisiler"))
        assertTrue(keys.contains("updated_at"))
        assertTrue(keys.contains("dosyalar"))
    }

    @Test
    fun `ayni proje id si icin tekrarli okuma esitlemeyi sifirlar`() {
        load()
        JsonExtras.put(JsonExtras.PROJECT, "p-1", "gecici", com.google.gson.JsonPrimitive(1))
        assertTrue(JsonExtras.snapshot(JsonExtras.PROJECT, "p-1").containsKey("gecici"))

        load()
        val extra = JsonExtras.snapshot(JsonExtras.PROJECT, "p-1")
        assertFalse(extra.containsKey("gecici"))
        assertTrue(extra.containsKey("bilinmeyen_proje_alani"))
    }

    @Test
    fun `forget proje ve dosya yan tablosunu temizler`() {
        load()
        assertTrue(JsonExtras.snapshot(JsonExtras.PROJECT, "p-1").isNotEmpty())
        JsonExtras.forget(JsonExtras.PROJECT, "p-1")
        JsonExtras.forget(JsonExtras.FILE, "f-1")
        assertTrue(JsonExtras.snapshot(JsonExtras.PROJECT, "p-1").isEmpty())
        assertTrue(JsonExtras.snapshot(JsonExtras.FILE, "f-1").isEmpty())
    }

    @Test
    fun `gecersiz json yakalamayi sessizce atlar`() {
        val project = Project(ad = "Bos")
        captureUnknownFields(project, "bozuk-json{")
        assertTrue(project.getExtra().isEmpty())
    }

    // ── Madde 6a / Madde 7 — Ingredient.aciklama + Procedure.sourceExperimentName ──

    private val rawIngredientJson = """
        {
          "id": "p-ack-1",
          "ad": "Aciklamali",
          "prosedur_listesi": [
            {
              "id": "pr-ack-1",
              "ad": "Sterilizasyon",
              "malzemeler": [
                {"isim": "Etil Alkol", "miktar": "70", "birim": "%", "inventory_id": "e1",
                 "description": "Saflık %99 — yüzey dezenfeksiyonu"}
              ]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `malzeme aciklama description alternate ile okunur ve yazimda cift anahtar uretilir`() {
        val project = gson.fromJson(rawIngredientJson, Project::class.java)
        captureUnknownFields(project, rawIngredientJson)

        assertEquals(
            "Saflık %99 — yüzey dezenfeksiyonu",
            project.procedures[0].malzemeler[0].aciklama
        )

        val out = mergeUnknownFields(project, gson.toJsonTree(project).asJsonObject)
        val malzeme = out.getAsJsonArray("prosedur_listesi").get(0).asJsonObject
            .getAsJsonArray("malzemeler").get(0).asJsonObject

        assertEquals("Saflık %99 — yüzey dezenfeksiyonu", malzeme.get("aciklama").asString)
        assertEquals("Saflık %99 — yüzey dezenfeksiyonu", malzeme.get("description").asString)
        assertEquals("Etil Alkol", malzeme.get("isim").asString)
        assertEquals("Etil Alkol", malzeme.get("name").asString)
    }

    @Test
    fun `malzeme aciklama bilinmeyen alana dusmez ve bosken modelde bos kalir`() {
        val project = gson.fromJson(rawIngredientJson, Project::class.java)
        captureUnknownFields(project, rawIngredientJson)

        assertTrue(
            "description tipli alan olmalı",
            knownJsonKeys(Ingredient::class.java).contains("description")
        )
        assertTrue(knownJsonKeys(Ingredient::class.java).contains("aciklama"))
        assertTrue(
            "prosedür extras'ına sızmamalı",
            JsonExtras.snapshot(JsonExtras.PROCEDURE, "pr-ack-1").isEmpty()
        )

        val aciklamasiz = gson.fromJson(
            """{"id":"p-ack-2","ad":"B","prosedur_listesi":[
                 {"id":"pr-ack-2","ad":"P","malzemeler":[{"isim":"Su","miktar":"1","birim":"L"}]}]}""",
            Project::class.java
        ).normalize()
        assertEquals("", aciklamasiz.procedures[0].malzemeler[0].aciklama)
        assertEquals(null, aciklamasiz.procedures[0].sourceExperimentName)
    }

    @Test
    fun `procedure kaynak_deney_ad alani round trip yapar ve bosken yazilmaz`() {
        val ham = """
            {
              "id": "p-sen-1",
              "ad": "Kopyalanmis",
              "prosedur_listesi": [
                {"id": "pr-sen-1", "ad": "Sterilizasyon (kopya)",
                 "experiment_id": null, "kaynak_deney_ad": "PCR Deneyi"}
              ]
            }
        """.trimIndent()

        val project = gson.fromJson(ham, Project::class.java)
        captureUnknownFields(project, ham)

        assertEquals("PCR Deneyi", project.procedures[0].sourceExperimentName)
        assertNull(project.procedures[0].experimentId)

        val out = mergeUnknownFields(project, gson.toJsonTree(project).asJsonObject)
        val yazilan = out.getAsJsonArray("prosedur_listesi").get(0).asJsonObject
        assertEquals("PCR Deneyi", yazilan.get("kaynak_deney_ad").asString)
        assertFalse(
            "experiment_id null → Gson yazmaz",
            yazilan.has("experiment_id")
        )

        val bos = gson.toJsonTree(Procedure(ad = "Bağımsız")).asJsonObject
        assertFalse("kaynak_deney_ad yokken üretilmemeli", bos.has("kaynak_deney_ad"))
        assertNull(gson.fromJson("""{"ad":"X"}""", Procedure::class.java).sourceExperimentName)
    }

    // ── 9b-5: iç içe listelerin bilinmeyen alanları ──────────────────────────

    // Not: `lab_notebook`/`procedures` ESKİ Android anahtarlarıdır — Faz 18 (K2)
    // köprüsünde `alternate` ile okunmaya devam ettikleri bu fixture ile kilitlenir.
    private val rawNestedJson = """
        {
          "id": "p-2",
          "ad": "Ic Ice",
          "todo_list": [
            {"id": "t-1", "task": "Gozlem", "masaustu_oncelik": "yuksek", "renk": "kirmizi"},
            {"id": "t-2", "task": "Temizlik"}
          ],
          "lab_notebook": [
            {"note": "Birinci kayit", "masaustu_kaynak": "kagit"},
            {"note": "Ikinci kayit"}
          ],
          "procedures": [
            {"id": "pr-1", "name": "Santrifuj", "masaustu_adim": 3}
          ],
          "samples": [
            {"id": "s-1", "name": "Ornek-A", "masaustu_raf": "B2"}
          ],
          "experiments": [
            {"id": "e-1", "title": "Deney-1", "masaustu_not": "eski"}
          ],
          "inventory": [
            {"id": "inv-1", "name": "Pipet", "masaustu_seri": "PX-9"}
          ]
        }
    """.trimIndent()

    private fun loadNested(): Project {
        val project = gson.fromJson(rawNestedJson, Project::class.java)
        captureUnknownFields(project, rawNestedJson)
        return project
    }

    @Test
    fun `ic ice listelerde id li eleman alanlari kendi kapsaminda yakalanir`() {
        val project = loadNested()

        val todo = JsonExtras.snapshot(JsonExtras.TODO, "t-1")
        assertEquals("yuksek", todo["masaustu_oncelik"]!!.asString)
        assertEquals("kirmizi", todo["renk"]!!.asString)
        assertFalse("task bilinen alan", todo.containsKey("task"))
        assertFalse("t-2'de extra yok", JsonExtras.snapshot(JsonExtras.TODO, "t-2").isNotEmpty())

        // normalize çağrılmadığında not girdilerinin kimliği yoktur → sıra
        // numarasıyla eşleşir (Faz 18 öncesi davranış; loader ise normalize
        // edip model kimliği üretir).
        assertEquals("kagit", JsonExtras.snapshot(JsonExtras.NOTE, "i0")["masaustu_kaynak"]!!.asString)
        assertEquals(3, JsonExtras.snapshot(JsonExtras.PROCEDURE, "pr-1")["masaustu_adim"]!!.asInt)
        assertEquals("B2", JsonExtras.snapshot(JsonExtras.SAMPLE, "s-1")["masaustu_raf"]!!.asString)
        assertEquals("eski", JsonExtras.snapshot(JsonExtras.EXPERIMENT, "e-1")["masaustu_not"]!!.asString)
        assertEquals("PX-9", JsonExtras.snapshot(JsonExtras.INVENTORY, "inv-1")["masaustu_seri"]!!.asString)
    }

    @Test
    fun `ic ice bilinmeyen alanlar yazimda geri gelir`() {
        val project = loadNested()
        project.todoList[0].task = "Gozlem (guncel)"

        val out = mergeUnknownFields(project, gson.toJsonTree(project).asJsonObject)

        val todoArray = out.getAsJsonArray("todo_list")
        assertEquals(2, todoArray.size())
        val ilkTodo = todoArray.get(0).asJsonObject
        assertEquals("Gozlem (guncel)", ilkTodo.get("task").asString)
        assertEquals("yuksek", ilkTodo.get("masaustu_oncelik").asString)
        assertEquals("kirmizi", ilkTodo.get("renk").asString)
        assertFalse("Ikinci elemanın extra alanı yok", todoArray.get(1).asJsonObject.has("masaustu_oncelik"))

        // Faz 18 (K2): yazım anahtarı masaüstündür (`lab_defteri`/`prosedur_listesi`)
        val notebook = out.getAsJsonArray("lab_defteri").get(0).asJsonObject
        assertEquals("kagit", notebook.get("masaustu_kaynak").asString)

        val procedure = out.getAsJsonArray("prosedur_listesi").get(0).asJsonObject
        assertEquals(3, procedure.get("masaustu_adim").asInt)

        val sample = out.getAsJsonArray("samples").get(0).asJsonObject
        assertEquals("B2", sample.get("masaustu_raf").asString)

        val experiment = out.getAsJsonArray("experiments").get(0).asJsonObject
        assertEquals("eski", experiment.get("masaustu_not").asString)

        val inventory = out.getAsJsonArray("inventory").get(0).asJsonObject
        assertEquals("PX-9", inventory.get("masaustu_seri").asString)
    }

    @Test
    fun `ic ice alanlar turlarini korur`() {
        val out = mergeUnknownFields(loadNested(), gson.toJsonTree(loadNested()).asJsonObject)

        val todo = out.getAsJsonArray("todo_list").get(0).asJsonObject.get("masaustu_oncelik")
        assertTrue("String primitive kalmalı", todo.isJsonPrimitive)
        assertTrue(todo.asJsonPrimitive.isString)

        val procedure = out.getAsJsonArray("prosedur_listesi").get(0).asJsonObject.get("masaustu_adim")
        assertTrue(procedure.asJsonPrimitive.isNumber)
        assertEquals(3, procedure.asInt)
    }

    @Test
    fun `ic ice alanlar kopyalama sonrasi da korunur`() {
        val project = loadNested()
        val copied = project.copy(ad = "Kopya-IcIce")
        copied.todoList[0].done = true

        val out = mergeUnknownFields(copied, gson.toJsonTree(copied).asJsonObject)

        assertEquals("Kopya-IcIce", out.get("ad").asString)
        val todo = out.getAsJsonArray("todo_list").get(0).asJsonObject
        assertTrue(todo.get("done").asBoolean)
        assertEquals("yuksek", todo.get("masaustu_oncelik").asString)
        assertEquals("kagit", out.getAsJsonArray("lab_defteri").get(0).asJsonObject.get("masaustu_kaynak").asString)
    }

    @Test
    fun `silinen elemanin bilinmeyen alanlari diger elemana sizmaz`() {
        val project = loadNested()
        project.todoList.removeAt(0) // "t-1" (extra alanlı) silindi, kalan "t-2"

        val out = mergeUnknownFields(project, gson.toJsonTree(project).asJsonObject)
        val todoArray = out.getAsJsonArray("todo_list")

        assertEquals(1, todoArray.size())
        assertEquals("t-2", todoArray.get(0).asJsonObject.get("id").asString)
        assertFalse(
            "t-1'in extra alanları t-2'ye sızmamalı",
            todoArray.get(0).asJsonObject.has("masaustu_oncelik")
        )
        assertFalse(out.toString().contains("masaustu_oncelik"))
    }

    /**
     * Faz 10d kararı 4 — **parite zinciri**: `logic/ProcedureShareTest.kt` de
     * kopyalamayı kapsar (`proseduruKopyala_deep_copy_kaynak_degismez` vb.);
     * bu test aynı sözü **JSON/parite katmanında** kilitler.
     *
     * Masaüstünde prosedürün kimliği yok; Android'de kopyaya **yeni id**
     * verilir (aynı projede id çakışmasını önler). Yeni id → yeni `JsonExtras`
     * kovası → `original_ad` kopyaya taşınmaz (masaüstündeki `pop` eşdeğeri).
     */
    @Test
    fun `kopyalanan_prosedur_id_farkli_adi_benzersiz_experiment_ve_original_ad_temiz`() {
        val kaynak = Procedure(ad = "Sterilizasyon", experimentId = "deney_77")
        JsonExtras.put(
            JsonExtras.PROCEDURE,
            kaynak.id,
            "original_ad",
            JsonPrimitive("Masaüstü Orijinal Ad")
        )

        val hedef = Project(id = "hedef", ad = "Hedef")
        hedef.procedures.add(Procedure(ad = "Sterilizasyon")) // çakışan ad

        val kopya = proseduruKopyala(kaynak, hedef)
        try {
            // 1) Yeni prosedür kimliği
            assertNotEquals("kopya id'si kaynaktan farklı olmalı", kaynak.id, kopya.id)
            // 2) Ad hedefteki çakışmayla benzersizleştirildi
            assertEquals("Sterilizasyon (kopya)", kopya.ad)
            // 3) Deney bağı temizlendi
            assertNull(kopya.experimentId)
            // 4) `original_ad` kopyaya taşınmadı (kopyanın extras kovası boş)
            val kopyaExtras = JsonExtras.snapshot(JsonExtras.PROCEDURE, kopya.id)
            assertFalse(
                "original_ad kopyaya sızmamalı",
                kopyaExtras.containsKey("original_ad")
            )
            // 5) Kaynağın kovası ve hedefin mevcut listesi değişmedi
            assertTrue(
                JsonExtras.snapshot(JsonExtras.PROCEDURE, kaynak.id)
                    .containsKey("original_ad")
            )
            assertEquals(1, hedef.procedures.size)
        } finally {
            JsonExtras.forget(JsonExtras.PROCEDURE, kaynak.id)
            JsonExtras.forget(JsonExtras.PROCEDURE, kopya.id)
        }
    }

    // ── İstek 14 — deneye özel örnek kodu (`ornek_kodlari`) ───────────────────

    private val rawOrnekKodJson = """
        {
          "id": "p-ok-1",
          "ad": "Kodlu",
          "samples": [
            {"id": "s-1", "description": "Kan Ornegi", "sample_code": "A3F9"}
          ],
          "experiments": [
            {"id": "e-ok-1", "ad": "PCR", "planlanan_bitis": "01.01.2026",
             "ornek_kodlari": {"s-1": "D7K2"}}
          ]
        }
    """.trimIndent()

    @Test
    fun `ornek_kodlari okunur ve yazimda round trip yapar`() {
        val project = gson.fromJson(rawOrnekKodJson, Project::class.java)
        captureUnknownFields(project, rawOrnekKodJson)

        assertEquals("D7K2", project.experiments[0].ornekKodlari!!["s-1"])
        assertEquals("A3F9", project.samples[0].sampleCode)
        assertEquals("D7K2", project.experiments[0].etkinOrnekKodu(project.samples[0]))

        val out = mergeUnknownFields(project, gson.toJsonTree(project).asJsonObject)
        val deney = out.getAsJsonArray("experiments").get(0).asJsonObject
        assertEquals("D7K2", deney.get("ornek_kodlari").asJsonObject.get("s-1").asString)

        val geri = gson.fromJson(out.toString(), Project::class.java)
        assertEquals("D7K2", geri.experiments[0].ornekKodlari!!["s-1"])
        assertEquals("D7K2", geri.experiments[0].etkinOrnekKodu(geri.samples[0]))
    }

    @Test
    fun `ornek_kodlari bilinen alandir extras a dusmez`() {
        val project = gson.fromJson(rawOrnekKodJson, Project::class.java)
        captureUnknownFields(project, rawOrnekKodJson)

        assertTrue(knownJsonKeys(Experiment::class.java).contains("ornek_kodlari"))
        assertTrue(JsonExtras.snapshot(JsonExtras.EXPERIMENT, "e-ok-1").isEmpty())
    }

    @Test
    fun `ornek_kodlari yokken alan json a yazilmaz ve global kod gecerlidir`() {
        val bos = gson.fromJson(
            """{"id":"p-ok-2","ad":"B","experiments":[
                 {"id":"e-ok-2","ad":"Yeni","planlanan_bitis":"01.01.2026"}]}""",
            Project::class.java
        )
        assertNull(bos.experiments[0].ornekKodlari)
        assertFalse(gson.toJsonTree(bos.experiments[0]).asJsonObject.has("ornek_kodlari"))

        val ornek = SampleMaster(id = "s-9", description = "X", sampleCode = "ZZ11")
        assertEquals("ZZ11", bos.experiments[0].etkinOrnekKodu(ornek))
    }

    @Test
    fun `kod alani eksik ornek yukleme sonrasi kisa kod alir`() {
        val project = gson.fromJson(
            """{"id":"p-ok-3","ad":"EksikKod","samples":[{"id":"s-e1","description":"Kodsuz"}]}""",
            Project::class.java
        ).normalize()

        assertTrue(
            "kisa kod bekleniyordu: ${project.samples[0].sampleCode}",
            Regex("[A-Z0-9]{4}").matches(project.samples[0].sampleCode)
        )
        assertFalse(project.samples[0].sampleCode.startsWith("SMP-"))
    }
}
