package com.labmate.app.data

import android.content.Context
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import com.labmate.app.logic.EncryptionManager
import com.labmate.app.logic.InventoryStore
import com.labmate.app.logic.MasterKeyManager
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectFileLoaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context = mockk(relaxed = true)
    private val masterKey: MasterKey = mockk(relaxed = true)
    private val gson = Gson()
    private lateinit var loader: ProjectFileLoader

    @Before
    fun setup() {
        MasterKeyManager.sessionPassword = null
        // Yükleme sırasında `migrateInventoryIfPending` InventoryStore'u
        // başlatabilir; kökü geçici klasöre sabitleyerek çalışma dizinine
        // dosya yazılmasını ve global singleton kökünün kirlenmesini önler.
        InventoryStore.setEnvRootForTests(tempFolder.newFolder("envanter"))
        loader = ProjectFileLoader(context, gson, masterKey)
    }

    @Test
    fun `extractProjectId parses standard project filename`() {
        val file = File("/data/projects/LM_Project_abc-123.json")
        assertEquals("abc-123", ProjectFileLoader.extractProjectId(file))
    }

    @Test
    fun `createUnreadablePlaceholder preserves id and error detail`() {
        val file = File("/data/projects/LM_Project_lost-project.json")
        val placeholder = ProjectFileLoader.createUnreadablePlaceholder(file, "Şifre çözme hatası")

        assertEquals("lost-project", placeholder.id)
        assertEquals("Okunamayan Proje (Şifre/Format Hatası)", placeholder.ad)
        assertEquals("Şifre çözme hatası", placeholder.loadError)
        assertEquals("LM_Project_lost-project.json", placeholder.sourceFileName)
        assertFalse(placeholder.isReadable)
    }

    @Test
    fun `readable project has no load error`() {
        val project = Project(ad = "Test")
        assertTrue(project.isReadable)
        assertNotNull(project.id)
    }

    @Test
    fun `loadFromFile Stage A decodes with modern Argon2id Master Key`() {
        val project = Project(ad = "Argon2id Project")
        val json = gson.toJson(project)

        val testPwd = "test_password_123"
        MasterKeyManager.sessionPassword = testPwd

        val encryptedBase64 = EncryptionManager.encryptWithPassword(json.toByteArray(Charsets.UTF_8), testPwd)
        val file = tempFolder.newFile("LM_Project_argon.json")
        file.writeText(encryptedBase64)

        val result = loader.loadFromFile(file)
        assertEquals("Argon2id Project", result.project.ad)
        assertFalse(result.readAsPlaintext)
        assertFalse(result.needsMigration)
    }

    @Test
    fun `loadFromFile Stage B falls back to legacy hardcoded key`() {
        val project = Project(ad = "Legacy Key Project")
        val json = gson.toJson(project)

        val legacyKey = "audit_key_fixed_32_bytes_long_!!".toByteArray(Charsets.UTF_8)
        val encryptedBase64 = EncryptionManager.encrypt(json.toByteArray(Charsets.UTF_8), legacyKey)
        val file = tempFolder.newFile("LM_Project_legacy.json")
        file.writeText(encryptedBase64)

        // Set current session key to different to force Stage A failure
        MasterKeyManager.sessionPassword = "wrong_password"

        val result = loader.loadFromFile(file)
        assertEquals("Legacy Key Project", result.project.ad)
        assertFalse(result.readAsPlaintext)
        assertTrue(result.needsMigration)
    }

    @Test
    fun `loadFromFile Stage C falls back to plaintext JSON`() {
        val project = Project(ad = "Plaintext Project")
        val json = gson.toJson(project)
        val file = tempFolder.newFile("LM_Project_plaintext.json")
        file.writeText(json)

        val result = loader.loadFromFile(file)
        assertEquals("Plaintext Project", result.project.ad)
        assertTrue(result.readAsPlaintext)
        assertTrue(result.needsMigration)
    }

    @Test
    fun `loadFromFile total failure throws DataCorruptionException`() {
        val file = tempFolder.newFile("LM_Project_corrupted.json")
        file.writeText("invalid garbage content")

        var exceptionThrown = false
        try {
            loader.loadFromFile(file)
        } catch (e: DataCorruptionException) {
            exceptionThrown = true
            assertTrue(e.message?.contains("Veri Bozulması Hatası") == true)
        }
        assertTrue(exceptionThrown)
    }

    // ── 9b-1: biçim sınıflandırıcı ───────────────────────────────────────────

    @Test
    fun `siniflandirici duz json parola sifreli ve bilinmeyen formati ayirt eder`() {
        assertEquals(
            ProjeDosyaFormati.DUZ_JSON,
            ProjectFileLoader.classifyContent("""{"ad":"Deneme"}""")
        )
        assertEquals(
            ProjeDosyaFormati.PAROLA_SIFRELI,
            ProjectFileLoader.classifyContent(
                EncryptionManager.encryptWithPassword("gizli".toByteArray(), "parola")
            )
        )
        assertEquals(
            ProjeDosyaFormati.BILINMEYEN_BINER,
            ProjectFileLoader.classifyContent("\u0000\u0001\u0002\u0003 ikili gövde")
        )
    }

    @Test
    fun `her bicim icin ayr turkce tehsis mesaji uretilir`() {
        val duzJson = ProjectFileLoader.diagnoseContent("""{"ad":"x"}""")
        val parola = ProjectFileLoader.diagnoseContent(
            EncryptionManager.encryptWithPassword("gizli".toByteArray(), "parola")
        )
        val biner = ProjectFileLoader.diagnoseContent("\u0000\u0001\u0002")

        assertTrue(duzJson, duzJson.contains("JSON"))
        assertTrue(parola, parola.contains("parola gerekli"))
        assertTrue(biner, biner.contains("Bilinmeyen/şifreli format"))

        val hepsi = setOf(duzJson, parola, biner)
        assertEquals("Üç ayrı mesaj bekleniyor", 3, hepsi.size)
    }

    @Test
    fun `cozulemeyen dosyada hata mesaji siniflandirici tehsisi icerir`() {
        val file = tempFolder.newFile("LM_Project_ikili.bin")
        file.writeBytes(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9))

        try {
            loader.loadFromFile(file)
            org.junit.Assert.fail("DataCorruptionException fırlatmalı")
        } catch (e: DataCorruptionException) {
            assertTrue(e.message!!.contains("Veri Bozulması Hatası"))
            assertTrue(e.message!!.contains("Bilinmeyen/şifreli format"))
        }
    }

    // ── 9b-3: parola ile yeniden deneme ──────────────────────────────────────

    @Test
    fun `acik parola dogru parolayi acar yanlis parolayi turkce hata ile reddeder`() {
        val project = Project(ad = "Parola Kilitli Proje")
        val json = gson.toJson(project)
        val parola = "sirli-parola-42"
        val dosya = tempFolder.newFile("LM_Project_parola.json")
        dosya.writeText(EncryptionManager.encryptWithPassword(json.toByteArray(Charsets.UTF_8), parola))

        // Oturum parolası yok: dosya yalnızca açık parolayla açılabilir
        MasterKeyManager.sessionPassword = null

        val sonuc = loader.loadFromFile(dosya, parola)
        assertEquals("Parola Kilitli Proje", sonuc.project.ad)
        assertFalse(sonuc.readAsPlaintext)

        try {
            loader.loadFromFile(dosya, "yanlis-parola")
            org.junit.Assert.fail("Yanlış parola DataCorruptionException fırlatmalı")
        } catch (e: DataCorruptionException) {
            assertTrue(e.message!!.contains("Veri Bozulması Hatası"))
            assertTrue("Sınıflandırıcı parola ipucu vermeli: ${e.message}", e.message!!.contains("parola"))
        }
    }

    @Test
    fun `acik parola oturum parolasini ezmz sadece o denemede kullanilir`() {
        val project = Project(ad = "Oturum Korunur")
        val json = gson.toJson(project)
        val parola = "deneme-84"
        val dosya = tempFolder.newFile("LM_Project_oturum.json")
        dosya.writeText(EncryptionManager.encryptWithPassword(json.toByteArray(Charsets.UTF_8), parola))
        MasterKeyManager.sessionPassword = "farkli_bir_oturum_parolasi"

        val sonuc = loader.loadFromFile(dosya, parola)

        assertEquals("Oturum Korunur", sonuc.project.ad)
        assertEquals("farkli_bir_oturum_parolasi", MasterKeyManager.sessionPassword)
    }

    // ── 9b-2: .enc kilitli masaüstü projesi ───────────────────────────────────

    @Test
    fun `enc dosyasi ayri kilitli masaustu placeholderi olusturur`() {
        val file = File("/data/projects/LM_Project_masaustu.json.enc")
        val placeholder = ProjectFileLoader.createLockedDesktopPlaceholder(file)

        assertEquals("masaustu", placeholder.id)
        assertEquals("Masaüstü Şifreli Proje (.enc)", placeholder.ad)
        assertEquals(
            "Masaüstü şifreli projesi (.enc) — masaüstünde açın veya dışa aktarın.",
            placeholder.loadError
        )
        assertEquals("LM_Project_masaustu.json.enc", placeholder.sourceFileName)
        assertFalse(placeholder.isReadable)
    }

    @Test
    fun `extractProjectId enc uzantili dosyayi da dogru ayristirir`() {
        assertEquals(
            "abc-123",
            ProjectFileLoader.extractProjectId(File("/data/projects/LM_Project_abc-123.json.enc"))
        )
        assertEquals(
            "abc-123",
            ProjectFileLoader.extractProjectId(File("/data/projects/LM_Project_abc-123.json"))
        )
    }

    // ── Madde 10 — eski dolgulu kuyu kimliği göçü ────────────────────────────

    @Test
    fun `eski dolgulu kuyu kimlikleri yukleme aninda normalize edilir`() {
        val giris = WellEntry(
            id = "g1", timestamp = "01.01.2026 10:00", addedBy = "Test",
            type = WellEntryType.MEASUREMENT, substanceName = "Etanol", amount = 1.0, unit = "µL"
        )
        val project = Project(
            id = "goc",
            ad = "Kimlik Göçü Projesi",
            dosyalar = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    ProjectFile(
                        id = "gocf1",
                        name = "setup.json",
                        type = "file",
                        // JVM testte Build.MODEL null döner → default argüman NPE verir.
                        uploadedBy = "Test",
                        lastEditedBy = "Test",
                        experimentSetupContainer = ExperimentSetupContainer(
                            setupType = "MICROPLATE",
                            plateType = PlateType.WELL_96,
                            wells = mapOf(
                                "A01" to WellData(
                                    "A01",
                                    java.util.concurrent.CopyOnWriteArrayList(listOf(giris))
                                ),
                                "B05" to WellData("Kontrol")
                            )
                        )
                    )
                )
            )
        )
        val dosya = tempFolder.newFile("LM_Project_goc.json")
        dosya.writeText(gson.toJson(project))

        val sonuc = loader.loadFromFile(dosya)

        val wells = sonuc.project.dosyalar.first().experimentSetupContainer!!.wells!!
        assertEquals("eski anahtarlar normalize edilmiş olmalı", setOf("A1", "B5"), wells.keys)
        assertEquals("A1", wells["A1"]!!.name)             // kimlik = varsayılan ad
        assertEquals("Kontrol", wells["B5"]!!.name)        // kullanıcı adı korunur
        assertEquals("girişler taşınmış olmalı", 1, wells["A1"]!!.entries.size)
        assertEquals("Etanol", wells["A1"]!!.entries[0].substanceName)

        // Geçici alanlar korunur (okunamayan dosya sözleşmesi):
        assertNull(sonuc.project.loadError)

        // Göç idempotenttir: ikinci açılışta aynı sonuç.
        val ikinci = loader.loadFromFile(dosya)
        assertEquals(
            setOf("A1", "B5"),
            ikinci.project.dosyalar.first().experimentSetupContainer!!.wells!!.keys
        )
    }

    @Test
    fun `yeni bicimdeki kuyu kimlikleri aynen kalir`() {
        val project = Project(
            id = "gocYok",
            ad = "Yeni Biçim Projesi",
            dosyalar = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    ProjectFile(
                        id = "gocYokf1",
                        name = "setup.json",
                        type = "file",
                        uploadedBy = "Test",
                        lastEditedBy = "Test",
                        experimentSetupContainer = ExperimentSetupContainer(
                            setupType = "MICROPLATE",
                            plateType = PlateType.WELL_12,
                            wells = mapOf("A1" to WellData("A1"), "C4" to WellData("C4"))
                        )
                    )
                )
            )
        )
        val dosya = tempFolder.newFile("LM_Project_gocYok.json")
        dosya.writeText(gson.toJson(project))

        val wells = loader.loadFromFile(dosya).project.dosyalar.first()
            .experimentSetupContainer!!.wells!!

        assertEquals(setOf("A1", "C4"), wells.keys)
        assertEquals("A1", wells["A1"]!!.name)
        assertEquals("C4", wells["C4"]!!.name)
    }
}
