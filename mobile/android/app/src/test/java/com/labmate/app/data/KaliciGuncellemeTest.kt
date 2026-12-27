package com.labmate.app.data

import android.content.Context
import android.util.Log
import com.google.gson.JsonParser
import com.labmate.app.logic.InventoryStore
import com.labmate.app.logic.MasterKeyManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Faz 24 — "anında güncelleme" altyapısının repo katmanı sözleşmesi.
 *
 * Kök neden: `_projects` akışındaki `Project`/`ProjectFile` örnekleri yerinde
 * mutate edilirse diskten `refreshProjects` ile **aynı içerik** okunur; StateFlow
 * `equals` dedup'u yeni değeri düşürür ve UI güncelleme görmez.
 *
 * Bu testler copy-on-write sözleşmesini ve kalıcılığı doğrular:
 * 1. akıştaki eski örnek asla yerinde değişmez,
 * 2. yazım sonrası akış yeni içerikle emission alır,
 * 3. içerik diskte kalıcıdır (yeniden okumayla doğrulanır).
 */
class KaliciGuncellemeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var repo: LabMateRepository

    /** suspend metodu JVM'de (Project, Continuation) imzasiyla saklar. */
    private class NoopContinuation : Continuation<Any?> {
        override val context: CoroutineContext = EmptyCoroutineContext
        override fun resumeWith(result: Result<Any?>) = Unit
    }

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.v(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.d(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.i(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        MasterKeyManager.sessionPassword = null
        InventoryStore.setEnvRootForTests(tempFolder.newFolder("envanter"))
        val context = mockk<Context>(relaxed = true)
        every { context.filesDir } returns tempFolder.root
        repo = LabMateRepository(context)
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
        InventoryStore.onDegisiklik = null
        MasterKeyManager.sessionPassword = null
    }

    // ── Yardımcılar ─────────────────────────────────────────────────────────

    private fun kaydet(project: Project): Boolean {
        val method = LabMateRepository::class.java.declaredMethods
            .first { it.name.startsWith("saveSingleProject") }
        method.isAccessible = true
        return try {
            method.invoke(repo, project, NoopContinuation()) as Boolean
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw e.targetException
        }
    }

    private fun tubeContainer(vararg tubeNames: String) = ExperimentSetupContainer(
        setupType = "TUBERACK",
        plateType = PlateType.WELL_96,
        tubes = java.util.concurrent.CopyOnWriteArrayList(tubeNames.map { WellData(it) })
    )

    private fun fixtureProject(projectId: String, container: ExperimentSetupContainer): Project =
        Project(
            id = projectId,
            ad = "Kalıcı Test Projesi",
            dosyalar = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    ProjectFile(
                        id = "${projectId}f1",
                        name = "setup.json",
                        type = "file",
                        // JVM testte Build.MODEL null döner → default argüman NPE verir.
                        uploadedBy = "Test",
                        lastEditedBy = "Test",
                        experimentSetupContainer = container
                    )
                )
            )
        )

    private fun flowProje(projectId: String): Project =
        repo.projects.value.first { it.id == projectId }

    private fun akisContainer(projectId: String): ExperimentSetupContainer =
        flowProje(projectId).dosyalar.first().experimentSetupContainer!!

    private fun entry(ad: String, miktar: Double, birim: String) = WellEntry(
        addedBy = "Test",
        type = WellEntryType.MEASUREMENT,
        substanceName = ad,
        amount = miktar,
        unit = birim
    )

    private fun diskJson(projectId: String) =
        JsonParser.parseString(
            File(File(tempFolder.root, "projects"), "LM_Project_$projectId.json").readText()
        ).asJsonObject

    /** Diskteki `dosyalar[].experiment_setup.tubes[]` içinde adı verilen tüpün giriş sayısı. */
    private fun diskteTupGirisSayisi(projectId: String, tubeName: String): Int {
        val dosyalar = diskJson(projectId).getAsJsonArray("dosyalar")
        for (d in dosyalar) {
            val setup = d.asJsonObject.get("experiment_setup")?.takeIf { it.isJsonObject }?.asJsonObject
                ?: continue
            val tubes = setup.get("tubes")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
            for (t in tubes) {
                val tj = t.asJsonObject
                if (tj.get("name")?.asString == tubeName) {
                    return tj.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray?.size() ?: 0
                }
            }
        }
        return -1
    }

    /** Diskteki `dosyalar[].experiment_setup.wells[wellId].entries` giriş sayısı. */
    private fun diskteKuyucukGirisSayisi(projectId: String, wellId: String): Int {
        val dosyalar = diskJson(projectId).getAsJsonArray("dosyalar")
        for (d in dosyalar) {
            val setup = d.asJsonObject.get("experiment_setup")?.takeIf { it.isJsonObject }?.asJsonObject
                ?: continue
            val wells = setup.get("wells")?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val wd = wells.get(wellId)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            return wd.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray?.size() ?: 0
        }
        return -1
    }

    /** Diskteki `dosyalar[].experiment_setup.olcumler` kayıt sayısı. */
    private fun diskteOlcumSayisi(projectId: String): Int {
        val dosyalar = diskJson(projectId).getAsJsonArray("dosyalar")
        for (d in dosyalar) {
            val setup = d.asJsonObject.get("experiment_setup")?.takeIf { it.isJsonObject }?.asJsonObject
                ?: continue
            return setup.get("olcumler")?.takeIf { it.isJsonArray }?.asJsonArray?.size() ?: 0
        }
        return -1
    }

    // ── Testler ─────────────────────────────────────────────────────────────

    @Test
    fun `refreshProjects okunabilir projeyi listeler`() {
        val dir = File(tempFolder.root, "projects").apply { mkdirs() }
        File(dir, "LM_Project_pOkunur.json").writeText("""{"id":"pOkunur","ad":"Deneme"}""")
        runBlocking { repo.refreshProjects() }

        val p = repo.projects.value.firstOrNull { it.id == "pOkunur" }
        assertTrue("proje listeye gelmeli", p != null)
        assertTrue("okunabilir olmali: ${p?.loadError}", p != null && p.isReadable)
    }

    @Test
    fun `addWellEntry akis ornegini mutate etmez icerik diske ve akisa yansir`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pAdd", tubeContainer("Tüp 1"))))
        repo.refreshProjects()

        val oncesiContainer = akisContainer("pAdd")
        val oncesiTubes = oncesiContainer.tubes!!
        assertEquals(0, oncesiTubes[0].entries.size)

        assertTrue(
            repo.addWellEntry("pAdd", "pAddf1", "Tüp 1", entry("Etanol", 1.0, "mL"))
        )

        // 1) Eski (yazım öncesi) akış örneği yerinde mutate edilmemiş olmalı.
        assertEquals(
            "akıştaki eski örnek yerinde değişmemeli",
            0,
            oncesiTubes[0].entries.size
        )

        // 2) refreshProjects yeni içerik okudu → StateFlow emission düşmeli.
        val sonrasiTubes = akisContainer("pAdd").tubes!!
        assertEquals(1, sonrasiTubes[0].entries.size)
        assertEquals("Etanol", sonrasiTubes[0].entries[0].substanceName)
        assertEquals(1.0, sonrasiTubes[0].entries[0].amount, 0.0)

        // 3) İçerik diskte kalıcı (yeniden okumayla doğrulanır).
        assertEquals(1, diskteTupGirisSayisi("pAdd", "Tüp 1"))
        assertTrue(diskJson("pAdd").toString().contains("Etanol"))
    }

    @Test
    fun `deleteWellEntry girdiyi kaliciar siler ve akisi tazeler`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pDel", tubeContainer("Tüp 1"))))
        repo.refreshProjects()
        assertTrue(repo.addWellEntry("pDel", "pDelf1", "Tüp 1", entry("Etanol", 1.0, "mL")))

        val girisId = akisContainer("pDel").tubes!![0].entries[0].id

        assertTrue(repo.deleteWellEntry("pDel", "pDelf1", "Tüp 1", girisId))

        assertEquals("akista giriş kalmamali", 0, akisContainer("pDel").tubes!![0].entries.size)
        assertEquals("diskte giriş kalmamali", 0, diskteTupGirisSayisi("pDel", "Tüp 1"))
    }

    @Test
    fun `updateWellEntry guncellemesi kalicidir ve akisa yansir`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pUpd", tubeContainer("Tüp 1"))))
        repo.refreshProjects()
        assertTrue(repo.addWellEntry("pUpd", "pUpdf1", "Tüp 1", entry("Etanol", 1.0, "mL")))
        val girisId = akisContainer("pUpd").tubes!![0].entries[0].id

        assertTrue(
            repo.updateWellEntry(
                projectId = "pUpd", fileId = "pUpdf1", wellName = "Tüp 1",
                entryId = girisId, yeniAd = "Metanol", yeniMiktar = 2.5, yeniBirim = "mL"
            )
        )

        val guncel = akisContainer("pUpd").tubes!![0].entries[0]
        assertEquals("Metanol", guncel.substanceName)
        assertEquals(2.5, guncel.amount, 0.0)

        assertEquals("diskte tek giriş kalmali", 1, diskteTupGirisSayisi("pUpd", "Tüp 1"))
        val diskteGiris = diskJson("pUpd").toString()
        assertTrue("diskte yeni madde adi olmali", diskteGiris.contains("Metanol"))
        assertTrue("diskte yeni miktar olmali", diskteGiris.contains("2.5"))
    }

    @Test
    fun `renameSetupWell tups adini copy-on-write degistirir`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pRen", tubeContainer("Tüp 1", "Tüp 2"))))
        repo.refreshProjects()

        val oncesiTubes = akisContainer("pRen").tubes!!

        assertTrue(repo.renameSetupWell("pRen", "pRenf1", oldName = "Tüp 1", newName = "Numune-A"))

        // Eski akış örneği adını korumalı (yerinde `tube.name = ...` yapılmadı).
        assertEquals("akıştaki eski örnek yerinde değişmemeli", "Tüp 1", oncesiTubes[0].name)

        val sonrasiTubes = akisContainer("pRen").tubes!!
        assertEquals("Numune-A", sonrasiTubes[0].name)
        assertEquals("Tüp 2", sonrasiTubes[1].name)

        val dosyalar = diskJson("pRen").getAsJsonArray("dosyalar")
        val tubes = dosyalar[0].asJsonObject.getAsJsonObject("experiment_setup").getAsJsonArray("tubes")
        assertEquals("Numune-A", tubes[0].asJsonObject.get("name").asString)
        assertFalse(
            "eski ad diskte kalmamalı",
            diskJson("pRen").toString().contains("\"Tüp 1\"")
        )
    }

    @Test
    fun `microplate kuyucuk guncelleme ve silme reload ile dogrulanir`() = runBlocking {
        val container = ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = PlateType.WELL_12,
            wells = mapOf("A1" to WellData("A1"))
        )
        assertTrue(kaydet(fixtureProject("pPlate", container)))
        repo.refreshProjects()
        assertTrue(repo.addWellEntry("pPlate", "pPlatef1", "A1", entry("Boyar", 0.5, "µL")))

        val girisId = akisContainer("pPlate").wells!!["A1"]!!.entries[0].id

        // Düzenleme (ad + miktar + birim) kalıcı ve akışa yansır.
        assertTrue(
            repo.updateWellEntry(
                projectId = "pPlate", fileId = "pPlatef1", wellName = "A1",
                entryId = girisId, yeniAd = "Metilen Mavisi", yeniMiktar = 1.5, yeniBirim = "µL"
            )
        )
        val guncel = akisContainer("pPlate").wells!!["A1"]!!.entries[0]
        assertEquals("Metilen Mavisi", guncel.substanceName)
        assertEquals(1.5, guncel.amount, 0.0)
        assertEquals("µL", guncel.unit)
        assertTrue("diskte yeni madde adi olmali", diskJson("pPlate").toString().contains("Metilen Mavisi"))

        // Silme reload sonrası kuyucuğu boşaltır (popup listesi de boşalır).
        assertTrue(repo.deleteWellEntry("pPlate", "pPlatef1", "A1", girisId))
        assertEquals(
            "reload sonrası kuyucuk giriş listesi boş olmalı",
            0,
            akisContainer("pPlate").wells!!["A1"]!!.entries.size
        )
        assertEquals("diskte de giriş kalmamalı", 0, diskteKuyucukGirisSayisi("pPlate", "A1"))
    }

    @Test
    fun `olcumEkle kaydi copy-on-write ile akisa ve diske yazar`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pOlc", tubeContainer("Tüp 1"))))
        repo.refreshProjects()

        val oncesiContainer = akisContainer("pOlc")
        assertTrue(
            repo.olcumEkle(
                "pOlc", "pOlcf1",
                OlcumKaydi(hedef = "Tüp 1", ad = "pH", deger = "7,2", tarih = "2026-10-15T10:00:00")
            )
        )

        assertEquals("akıştaki eski container yerinde değişmemeli", null, oncesiContainer.olcumler)
        val sonrasi = akisContainer("pOlc").olcumler!!
        assertEquals(1, sonrasi.size)
        assertEquals("7,2", sonrasi[0].deger)
        assertEquals(1, diskteOlcumSayisi("pOlc"))

        assertTrue(
            repo.olcumEkle(
                "pOlc", "pOlcf1",
                OlcumKaydi(hedef = "Tüp 1", ad = "pH", deger = "7,4", tarih = "2026-10-16T10:00:00")
            )
        )
        val sonKayitlar = akisContainer("pOlc").olcumler!!
        assertEquals("aynı hedefe ikinci kayıt eskinin üstüne eklenir", 2, sonKayitlar.size)
        assertEquals(listOf("7,2", "7,4"), sonKayitlar.map { it.deger })
        assertEquals(2, diskteOlcumSayisi("pOlc"))

        // Olumsuz yol: dosya/container yokken kayıt yazılmaz.
        assertFalse(repo.olcumEkle("pOlc", "yok-böyle-bir-dosya", OlcumKaydi(hedef = "Tüp 1", ad = "OD", deger = "0.4", tarih = "2026-10-16T11:00:00")))
        assertFalse(repo.olcumEkle("olmayan-proje", "pOlcf1", OlcumKaydi(hedef = "Tüp 1", ad = "OD", deger = "0.4", tarih = "2026-10-16T11:00:00")))
    }

    @Test
    fun `applyOptimisticProjectUpdate yeni NotebookEntry girdisini akisa aninda yansitir`() = runBlocking {
        val baslangicProjesi = fixtureProject("pNot", tubeContainer("Tüp 1"))
        assertTrue(kaydet(baslangicProjesi))
        repo.refreshProjects()

        val akisOncesi = flowProje("pNot")
        assertTrue(akisOncesi.labNotebook.isEmpty())

        val yeniNot = NotebookEntry(
            id = "note-optimistic-1",
            timestamp = "16.11.2026 12:30",
            note = "pH 7.4 tampon eklendi",
            yapanlar = listOf("Dr. Ayşe")
        )
        val guncelProje = akisOncesi.copy(
            labNotebook = java.util.concurrent.CopyOnWriteArrayList(listOf(yeniNot))
        ).apply {
            loadError = akisOncesi.loadError
            sourceFileName = akisOncesi.sourceFileName
        }

        repo.applyOptimisticProjectUpdate(guncelProje)

        val akisSonrasi = flowProje("pNot")
        assertEquals(1, akisSonrasi.labNotebook.size)
        assertEquals("note-optimistic-1", akisSonrasi.labNotebook.first().id)
        assertEquals("pH 7.4 tampon eklendi", akisSonrasi.labNotebook.first().note)
        assertTrue("önceki akış örneği yerinde mutate edilmemeli", akisOncesi.labNotebook.isEmpty())
    }

    @Test
    fun `applyOptimisticProjectUpdate okunamayan veya listede olmayan projeyi yoksayar`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pGuard", tubeContainer("Tüp 1"))))
        repo.refreshProjects()

        val okunamayan = flowProje("pGuard").copy(ad = "Bozuk").apply {
            loadError = "Parola gerekli"
        }
        repo.applyOptimisticProjectUpdate(okunamayan)
        assertEquals("Kalıcı Test Projesi", flowProje("pGuard").ad)

        val listedeOlmayan = fixtureProject("pYok", tubeContainer("Tüp 1"))
        repo.applyOptimisticProjectUpdate(listedeOlmayan)
        assertFalse(repo.projects.value.any { it.id == "pYok" })
    }
}
