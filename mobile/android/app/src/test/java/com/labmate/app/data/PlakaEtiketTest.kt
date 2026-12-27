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
import org.junit.Assert.assertNull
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
 * Madde 11 — `setupEtiketYaz` (kuyu/satır/sütun adı) repo katmanı sözleşmesi.
 *
 * Sözleşmeler:
 * - MICROPLATE kuyu adı yazılırken **kuyu anahtarı değişmez** (`wells["A1"].name`),
 * - satır/sütun adları `row_labels`/`col_labels` altında kalıcıdır, boş metin siler,
 * - yazım copy-on-write + saveProject + audit ([KaliciGuncellemeTest] ile aynı zincir),
 * - BOTTLE'da satır/sütun etiketi yoktur → `false`.
 */
class PlakaEtiketTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var repo: LabMateRepository

    /** suspend metodu JVM'de (..., Continuation) imzasiyla saklar. */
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

    private fun plateContainer(wells: Map<String, WellData>) = ExperimentSetupContainer(
        setupType = "MICROPLATE",
        plateType = PlateType.WELL_96,
        wells = wells
    )

    private fun fixtureProject(projectId: String, container: ExperimentSetupContainer): Project =
        Project(
            id = projectId,
            ad = "Etiket Test Projesi",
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

    private fun flowContainer(projectId: String): ExperimentSetupContainer =
        repo.projects.value.first { it.id == projectId }.dosyalar.first().experimentSetupContainer!!

    private fun diskJson(projectId: String) =
        JsonParser.parseString(
            File(File(tempFolder.root, "projects"), "LM_Project_$projectId.json").readText()
        ).asJsonObject

    private fun diskSetup(projectId: String) =
        diskJson(projectId).getAsJsonArray("dosyalar")[0].asJsonObject
            .getAsJsonObject("experiment_setup")

    // ── Testler ─────────────────────────────────────────────────────────────

    @Test
    fun `kuyu adi yazimi anahtari degistirmeden kalicidir`() = runBlocking {
        val oncesi = plateContainer(mapOf("A1" to WellData("A1")))
        assertTrue(kaydet(fixtureProject("pKuyuAd", oncesi)))
        repo.refreshProjects()

        val oncesiOrnek = flowContainer("pKuyuAd").wells!!["A1"]!!

        assertTrue(
            repo.setupEtiketYaz("pKuyuAd", "pKuyuAdf1", SetupEtiketTuru.KUYU, "A1", "Kontrol")
        )

        // 1) Copy-on-write: yazım öncesi akış örneği yerinde değişmemeli.
        assertEquals("akıştaki eski örnek yerinde değişmemeli", "A1", oncesiOrnek.name)

        // 2) Anahtar sabit, yalnız ad değişti.
        val sonrasi = flowContainer("pKuyuAd").wells!!
        assertEquals(setOf("A1"), sonrasi.keys)
        assertEquals("Kontrol", sonrasi["A1"]!!.name)

        // 3) Diskte kalıcı.
        assertEquals("Kontrol", diskSetup("pKuyuAd").getAsJsonObject("wells")
            .getAsJsonObject("A1").get("name").asString)
        // Orijinal container da yerinde değişmemiş olmalı:
        assertEquals("A1", oncesi.wells!!["A1"]!!.name)
    }

    @Test
    fun `var olmayan kuyuya ad yazilir bos ad kimlige doner`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pBosKuyu", plateContainer(mapOf("A1" to WellData("A1"))))))
        repo.refreshProjects()

        // Henüz WellData olmayan kuyu da adlandırılabilir.
        assertTrue(
            repo.setupEtiketYaz("pBosKuyu", "pBosKuyuf1", SetupEtiketTuru.KUYU, "B3", "Numune")
        )
        assertEquals("Numune", flowContainer("pBosKuyu").wells!!["B3"]!!.name)

        // Boş metin: kuyu adı kimliğine (varsayılana) döner.
        assertTrue(
            repo.setupEtiketYaz("pBosKuyu", "pBosKuyuf1", SetupEtiketTuru.KUYU, "B3", "")
        )
        assertEquals("B3", flowContainer("pBosKuyu").wells!!["B3"]!!.name)
        assertEquals(
            "B3",
            diskSetup("pBosKuyu").getAsJsonObject("wells").getAsJsonObject("B3").get("name").asString
        )
    }

    @Test
    fun `satir ve sutun etiketleri row_labels col_labels olarak kalicidir`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pEtiket", plateContainer(mapOf("A1" to WellData("A1"))))))
        repo.refreshProjects()

        assertTrue(
            repo.setupEtiketYaz("pEtiket", "pEtiketf1", SetupEtiketTuru.SATIR, "A", "Örnek")
        )
        assertTrue(
            repo.setupEtiketYaz("pEtiket", "pEtiketf1", SetupEtiketTuru.SUTUN, "1", "0 dk")
        )

        val state = flowContainer("pEtiket")
        assertEquals(mapOf("A" to "Örnek"), state.rowLabels)
        assertEquals(mapOf("1" to "0 dk"), state.colLabels)

        val setup = diskSetup("pEtiket")
        assertEquals("Örnek", setup.getAsJsonObject("row_labels").get("A").asString)
        assertEquals("0 dk", setup.getAsJsonObject("col_labels").get("1").asString)

        // İkinci satır etiketi mevcut etiketi ezmez:
        assertTrue(
            repo.setupEtiketYaz("pEtiket", "pEtiketf1", SetupEtiketTuru.SATIR, "B", "Kontrol")
        )
        assertEquals(mapOf("A" to "Örnek", "B" to "Kontrol"), flowContainer("pEtiket").rowLabels)
    }

    @Test
    fun `bos etiket degeri etiketi kaliciar siler`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pSil", plateContainer(mapOf("A1" to WellData("A1"))))))
        repo.refreshProjects()
        assertTrue(repo.setupEtiketYaz("pSil", "pSilf1", SetupEtiketTuru.SATIR, "A", "Örnek"))
        assertTrue(repo.setupEtiketYaz("pSil", "pSilf1", SetupEtiketTuru.SUTUN, "2", "Sağ"))

        assertTrue(repo.setupEtiketYaz("pSil", "pSilf1", SetupEtiketTuru.SATIR, "A", "   "))
        assertTrue(repo.setupEtiketYaz("pSil", "pSilf1", SetupEtiketTuru.SUTUN, "2", ""))

        assertTrue(flowContainer("pSil").rowLabels.isNullOrEmpty())
        assertTrue(flowContainer("pSil").colLabels.isNullOrEmpty())
        // Gson null alanları yazmaz → diskte etiket anahtarı kalmaz.
        assertFalse(diskJson("pSil").toString().contains("row_labels"))
        assertFalse(diskJson("pSil").toString().contains("col_labels"))
    }

    @Test
    fun `bottle duzeneginda satir sutun etiketi reddedilir`() = runBlocking {
        val sise = ExperimentSetupContainer(
            setupType = "BOTTLE",
            volumeMl = 100.0,
            wells = mapOf("BOTTLE_MAIN" to WellData("Ana Şişe"))
        )
        assertTrue(kaydet(fixtureProject("pSise", sise)))
        repo.refreshProjects()

        assertFalse(
            repo.setupEtiketYaz("pSise", "pSisef1", SetupEtiketTuru.SATIR, "A", "Örnek")
        )
        assertFalse(
            repo.setupEtiketYaz("pSise", "pSisef1", SetupEtiketTuru.SUTUN, "1", "0 dk")
        )
        assertNull(flowContainer("pSise").rowLabels)
        assertNull(flowContainer("pSise").colLabels)
    }

    @Test
    fun `tuberack te kuyu etiketi grid kimligiyle tupu yeniden adlandirir`() = runBlocking {
        val tupler = ExperimentSetupContainer(
            setupType = "TUBERACK",
            plateType = PlateType.WELL_12, // 3 satır × 4 sütun → tüp1 = A1, tüp2 = A2
            tubes = java.util.concurrent.CopyOnWriteArrayList(
                listOf(WellData("Tüp 1"), WellData("Tüp 2"))
            )
        )
        assertTrue(kaydet(fixtureProject("pTupAd", tupler)))
        repo.refreshProjects()

        // Çakışan ad reddedilir (aynı listede "Tüp 1" zaten var).
        assertFalse(
            repo.setupEtiketYaz("pTupAd", "pTupAdf1", SetupEtiketTuru.KUYU, "A2", "Tüp 1")
        )

        assertTrue(
            repo.setupEtiketYaz("pTupAd", "pTupAdf1", SetupEtiketTuru.KUYU, "A2", "Numune-2")
        )
        val tubes = flowContainer("pTupAd").tubes!!
        assertEquals("Tüp 1", tubes[0].name)
        assertEquals("Numune-2", tubes[1].name)
        assertEquals(
            "Numune-2",
            diskSetup("pTupAd").getAsJsonArray("tubes")[1].asJsonObject.get("name").asString
        )
    }

    @Test
    fun `gecersiz anahtar veya bulunmayan hedef reddedilir`() = runBlocking {
        assertTrue(kaydet(fixtureProject("pGecersiz", plateContainer(mapOf("A1" to WellData("A1"))))))
        repo.refreshProjects()

        assertFalse(
            "çok karakterli satır anahtarı geçersiz",
            repo.setupEtiketYaz("pGecersiz", "pGecersizf1", SetupEtiketTuru.SATIR, "XY", "Ad")
        )
        assertFalse(
            "0 numaralı sütun geçersiz",
            repo.setupEtiketYaz("pGecersiz", "pGecersizf1", SetupEtiketTuru.SUTUN, "0", "Ad")
        )
        assertFalse(
            "grid olmayan kuyu anahtarı geçersiz",
            repo.setupEtiketYaz("pGecersiz", "pGecersizf1", SetupEtiketTuru.KUYU, "BOTTLE_MAIN", "Ad")
        )
        assertFalse(
            "var olmayan dosya reddedilir",
            repo.setupEtiketYaz("pGecersiz", "yok", SetupEtiketTuru.SATIR, "A", "Ad")
        )
    }
}
