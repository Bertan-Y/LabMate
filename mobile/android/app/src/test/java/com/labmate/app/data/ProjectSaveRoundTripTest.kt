package com.labmate.app.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.labmate.app.logic.InventoryStore
import com.labmate.app.logic.MasterKeyManager
import io.mockk.every
import io.mockk.mockk
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * `LabMateRepository.saveSingleProject` yazim zinciri:
 *   gson -> mergeUnknownFields -> stripMigratedInventory -> atomik temp+rename
 *
 * Masaustu fixture'lariyla round-trip: bilinen alanlar birebir korunur,
 * bilinmeyen (masaustu) alanlar silinmez, eski `inventory[]` diskten atilir.
 */
class ProjectSaveRoundTripTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val gson = Gson()
    private lateinit var projectsDir: File
    private lateinit var repo: LabMateRepository

    /** suspend metodu JVM'de (Project, Continuation) imzasiyla saklar. */
    private class NoopContinuation : Continuation<Any?> {
        override val context: CoroutineContext = EmptyCoroutineContext
        override fun resumeWith(result: Result<Any?>) = Unit
    }

    @Before
    fun setUp() {
        MasterKeyManager.sessionPassword = null
        // Repository init'i InventoryStore'u baslatir; koku gecici klasore sabitle.
        InventoryStore.setEnvRootForTests(tempFolder.newFolder("envanter"))

        val context = mockk<Context>(relaxed = true)
        every { context.filesDir } returns tempFolder.root
        repo = LabMateRepository(context)
        projectsDir = File(tempFolder.root, "projects")
    }

    @After
    fun tearDown() {
        InventoryStore.onDegisiklik = null
        MasterKeyManager.sessionPassword = null
    }

    // ── Yardimcilar ─────────────────────────────────────────────────────────

    private fun save(project: Project): Boolean {
        val method = LabMateRepository::class.java.declaredMethods
            .first { it.name.startsWith("saveSingleProject") }
        method.isAccessible = true
        return try {
            method.invoke(repo, project, NoopContinuation()) as Boolean
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw e.targetException
        }
    }

    private fun fixture(ad: String): String {
        val akis = javaClass.classLoader!!.getResourceAsStream("fixtures/$ad")
            ?: throw IllegalStateException("Fixture bulunamadi: $ad")
        return akis.readBytes().toString(Charsets.UTF_8)
    }

    private fun writtenFile(project: Project) = File(projectsDir, "LM_Project_${project.id}.json")

    private fun writtenJson(project: Project) =
        JsonParser.parseString(writtenFile(project).readText()).asJsonObject

    // ── Testler ─────────────────────────────────────────────────────────────

    @Test
    fun `saveSingleProject duz json yazar ve tmp dosyayi temizler`() {
        val p = Project(ad = "Düz JSON Projesi")

        assertTrue(save(p))

        val dosya = writtenFile(p)
        assertTrue("Ana dosya olmali", dosya.isFile)
        assertFalse("Tmp dosya kalmamali", File(projectsDir, "LM_Project_${p.id}.json.tmp").exists())

        val root = writtenJson(p)
        assertEquals("Düz JSON Projesi", root.get("ad").asString)
        assertEquals(p.id, root.get("id").asString)
        // Gson compact yazar: girinti/satir sonu olmamali
        val ham = dosya.readText()
        assertFalse(ham.contains("\n"))
        assertFalse(ham.contains("\r"))
    }

    @Test
    fun `envanterMigrated iken inventory diskten atilir bellekte kalir`() {
        val p = Project(ad = "Envanterli", envanterMigrated = true)
        p.inventory.add(InventoryItem(name = "Etanol", currentAmount = 100.0, unit = "mL"))

        assertTrue(save(p))

        val root = writtenJson(p)
        assertFalse("Diskte inventory olmamali", root.has("inventory"))
        assertTrue(root.get("envanter_migrated").asBoolean)
        assertEquals("Bellekte liste korunur", 1, p.inventory.size)
    }

    @Test
    fun `envanterMigrated degilken inventory diskte kalir`() {
        val p = Project(ad = "Envanterli", envanterMigrated = false)
        p.inventory.add(InventoryItem(name = "Metanol", currentAmount = 50.0, unit = "mL"))

        assertTrue(save(p))

        val root = writtenJson(p)
        assertTrue(root.has("inventory"))
        assertEquals(1, root.getAsJsonArray("inventory").size())
    }

    @Test
    fun `bilinmeyen masaustu alanlari yazilan json da kaybolmaz`() {
        val ham = fixture("desktop_project_full.json")
        val p = gson.fromJson(ham, Project::class.java).normalize()
        captureUnknownFields(p, ham)

        assertTrue(p.getExtra().isNotEmpty())
        assertTrue(save(p))

        val root = writtenJson(p)
        // Masaustu alanlari Android modelinde tanimli degil -> extras ile geri gelmeli
        assertTrue(root.has("shared_drive_folder_id"))
        val kaynak = JsonParser.parseString(ham).asJsonObject
        assertEquals(
            kaynak.get("shared_drive_folder_id"),
            root.get("shared_drive_folder_id")
        )
        assertTrue(root.has("envanter_paylasim"))
        assertEquals(kaynak.get("envanter_paylasim"), root.get("envanter_paylasim"))
        assertTrue(root.has("son_guncelleme"))
        assertTrue(root.has("durum"))
        // bilinen alan ayni degerle yazilir
        assertEquals("PCR Optimizasyonu", root.get("ad").asString)
        assertEquals("a3f9c21b7e04", root.get("id").asString)
    }

    @Test
    fun `fixture full round trip alt listeleri ve alanlarini birebir korur`() {
        val ham = fixture("desktop_project_full.json")
        val p = gson.fromJson(ham, Project::class.java).normalize()
        captureUnknownFields(p, ham)

        assertTrue(save(p))

        val root = writtenJson(p)
        val kaynak = JsonParser.parseString(ham).asJsonObject

        // kok alanlar
        for (anahtar in listOf("id", "ad", "baslangic", "drive_id", "son_guncelleme", "durum")) {
            assertEquals("$anahtar korunmali", kaynak.get(anahtar), root.get(anahtar))
        }
        altListeIcerigiKorunur(kaynak.getAsJsonArray("deneyler"), root.getAsJsonArray("deneyler"))
        altListeIcerigiKorunur(kaynak.getAsJsonArray("ornekler"), root.getAsJsonArray("ornekler"))
        // Faz 18 (K2): lab_defteri/prosedur_listesi artık tipli alan — masaüstü
        // anahtarları yazılır, girdi bazlı masaüstü alanları extras ile korunur
        // (Android bazı ek anahtarlar üretir → superset, bkz. D-1 kabulü).
        altListeIcerigiKorunur(kaynak.getAsJsonArray("lab_defteri"), root.getAsJsonArray("lab_defteri"))
        altListeIcerigiKorunur(kaynak.getAsJsonArray("prosedur_listesi"), root.getAsJsonArray("prosedur_listesi"))
        assertEquals(kaynak.get("islem_gecmisi"), root.get("islem_gecmisi"))
        assertEquals(kaynak.get("_deleted_file_ids"), root.get("_deleted_file_ids"))
        assertEquals(kaynak.get("deleted_todo_ids"), root.get("deleted_todo_ids"))
        assertEquals(kaynak.get("generated_protocols"), root.get("generated_protocols"))
        assertEquals(kaynak.get("generated_abstracts"), root.get("generated_abstracts"))
        assertEquals(kaynak.get("uyeler"), root.get("uyeler"))
        assertEquals(kaynak.get("arastirmacilar"), root.get("arastirmacilar"))
        dosyalariKarsilastir(kaynak.getAsJsonArray("dosyalar"), root.getAsJsonArray("dosyalar"))

        // masaustu `inventory` kasten yok (envanter_store'a tasinmis) -> yazilmaz
        assertFalse(root.has("inventory"))
        assertTrue(root.get("envanter_migrated").asBoolean)
    }

    /**
     * Tipli alt listeler (Faz 18 K2): kaynaktaki **her** girdi anahtarı yazılan
     * JSON'da aynı değerle bulunmalı. Android'in eklediği boş/yer tutucu
     * anahtarlar (timestamp, note, yapanlar …) veri kaybı değildir.
     */
    private fun altListeIcerigiKorunur(kaynak: com.google.gson.JsonArray, yazilan: com.google.gson.JsonArray) {
        assertEquals("girdi sayisi", kaynak.size(), yazilan.size())
        for (i in 0 until kaynak.size()) {
            val k = kaynak.get(i).asJsonObject
            val y = yazilan.get(i).asJsonObject
            for (anahtar in k.keySet()) {
                if (anahtar == "malzemeler") {
                    // Faz 18: malzeme girdileri çift anahtarlı yazılır (isim+name …)
                    // → girdi bazlı superset karşılaştırması gerekir
                    val km = k.get("malzemeler").asJsonArray
                    val ym = y.get("malzemeler").asJsonArray
                    assertEquals("malzeme sayisi", km.size(), ym.size())
                    for (m in 0 until km.size()) {
                        val kmo = km.get(m).asJsonObject
                        val ymo = ym.get(m).asJsonObject
                        for (mk in kmo.keySet()) {
                            assertEquals("malzeme[$m].$mk", kmo.get(mk), ymo.get(mk))
                        }
                    }
                    continue
                }
                if (anahtar == "tarih" && k.has("icerik") && k.get(anahtar).isJsonPrimitive && y.get(anahtar).isJsonPrimitive) {
                    assertEquals("girdi[$i].tarih korunmali", LabDefteriTarih.normalize(k.get(anahtar).asString), y.get(anahtar).asString)
                    continue
                }
                assertEquals("girdi[$i].$anahtar korunmali", k.get(anahtar), y.get(anahtar))
            }
        }
    }

    /**
     * Dosya girdileri: masastundan gelen **her alan** yazilan JSON'da birebir
     * korunmali (`metadata` dahil — `JsonExtras` dosya kapsami). Android'in
     * ekledigi bos listeler veri kaybi degildir, ayrica belgelenir.
     */
    private fun dosyalariKarsilastir(kaynak: com.google.gson.JsonArray, yazilan: com.google.gson.JsonArray) {
        assertEquals("dosya sayisi", kaynak.size(), yazilan.size())
        for (i in 0 until kaynak.size()) {
            val k = kaynak.get(i).asJsonObject
            val y = yazilan.get(i).asJsonObject
            for (anahtar in k.keySet()) {
                val beklenen = k.get(anahtar)
                val gercek = y.get(anahtar)
                val beklenenBos = beklenen == null || beklenen.isJsonNull
                val gercekBos = gercek == null || gercek.isJsonNull
                assertTrue(
                    "dosya[$i].$anahtar kaybolmamali (beklenen=$beklenen, yazilan=$gercek)",
                    (beklenenBos && gercekBos) || beklenen == gercek
                )
            }
        }
        // Android'in yazdigi bos alt listeler (modelin default degerleri)
        val ilk = yazilan.get(0).asJsonObject
        assertTrue(ilk.has("versions"))
        assertEquals(0, ilk.getAsJsonArray("versions").size())
        assertTrue(ilk.has("related_file_ids"))
    }

    /**
     * `todo_list[]` Android modelinden gecer (tanimli anahtar) — bu nedenle
     * `captureUnknownFields` **eleman seviyesinde** calisir (9b-5). Bir zamanlar
     * bilinen acik is kalemi olarak kilitlenen kopruler artık korunur:
     * masaustu `desc` / `completed` / `notified` / `updated_at` yazilan JSON'a geri gelir.
     */
    @Test
    fun `todo_list elemanlarinda bilinmeyen masaustu alanlari korunur`() {
        val ham = fixture("desktop_project_full.json")
        val p = gson.fromJson(ham, Project::class.java).normalize()
        captureUnknownFields(p, ham)
        assertTrue(save(p))

        val kaynak = JsonParser.parseString(ham).asJsonObject
        val kaynakTodo = kaynak.getAsJsonArray("todo_list").get(0).asJsonObject
        val yazilanTodo = writtenJson(p).getAsJsonArray("todo_list").get(0).asJsonObject

        // korunan alanlar
        assertEquals(kaynakTodo.get("id"), yazilanTodo.get("id"))
        assertEquals(kaynakTodo.get("task"), yazilanTodo.get("task"))
        assertEquals(kaynakTodo.get("due_date"), yazilanTodo.get("due_date"))
        assertEquals(kaynakTodo.get("reminders"), yazilanTodo.get("reminders"))
        assertEquals(kaynakTodo.get("assigned_to"), yazilanTodo.get("assigned_to"))
        assertEquals(kaynakTodo.get("completed_by"), yazilanTodo.get("completed_by"))

        // Android kendi anahtarlarini yazar (masaustu karsiligi yok)
        assertTrue(yazilanTodo.has("done"))

        // 9b-5: eleman bazli bilinmeyen alanlar (JsonExtras TODO kapsami) geri gelir
        assertEquals(kaynakTodo.get("completed"), yazilanTodo.get("completed"))
        assertEquals(kaynakTodo.get("notified"), yazilanTodo.get("notified"))
        assertEquals(kaynakTodo.get("updated_at"), yazilanTodo.get("updated_at"))
        assertEquals(kaynakTodo.get("desc"), yazilanTodo.get("desc"))
    }

    @Test
    fun `ikinci kayit mevcut dosyayi atomik olarak degistirir`() {
        val p = Project(ad = "Ilk")
        assertTrue(save(p))
        assertEquals("Ilk", writtenJson(p).get("ad").asString)

        val guncel = Project(id = p.id, ad = "Ikinci")
        assertTrue(save(guncel))

        assertEquals("Ikinci", writtenJson(guncel).get("ad").asString)
        assertFalse(File(projectsDir, "LM_Project_${p.id}.json.tmp").exists())
        assertEquals(1, projectsDir.listFiles()!!.size)
    }

    @Test
    fun `yazilan dosya ProjectFileLoader ile plaintext olarak geri okunur`() {
        val ham = fixture("desktop_project_full.json")
        val p = gson.fromJson(ham, Project::class.java).normalize()
        captureUnknownFields(p, ham)
        assertTrue(save(p))

        val loader = ProjectFileLoader(mockk(relaxed = true), gson, mockk(relaxed = true))
        val sonuc = loader.loadFromFile(writtenFile(p))

        assertTrue("Duz JSON plaintext olarak okunmali", sonuc.readAsPlaintext)
        assertEquals(p.id, sonuc.project.id)
        assertEquals(p.ad, sonuc.project.ad)
        assertTrue(sonuc.project.isReadable)
        assertEquals(
            "1SharedDriveFolderId00000000000000",
            sonuc.project.sharedDriveFolderId,
        )
    }

    @Test
    fun `minimal fixture round trip de bos alt listeler sikistirilmaz`() {
        val ham = fixture("desktop_project_minimal.json")
        val p = gson.fromJson(ham, Project::class.java).normalize()
        captureUnknownFields(p, ham)

        assertTrue(save(p))

        val root = writtenJson(p)
        assertEquals("b7c1d4e9f023", root.get("id").asString)
        assertTrue(root.has("todo_list"))
        assertTrue(root.has("dosyalar"))
        assertTrue(root.has("uyeler"))
        assertEquals(
            JsonParser.parseString(ham).asJsonObject.get("dosyalar"),
            root.get("dosyalar")
        )
    }
}
