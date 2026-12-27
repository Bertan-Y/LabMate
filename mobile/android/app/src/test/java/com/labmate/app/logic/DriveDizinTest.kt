package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class DriveDizinTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class DizinDrive(
        var kok: List<DriveProjectFile>? = emptyList(),
        var paylasilan: List<DriveProjectFile>? = emptyList(),
        var paylasilanKlasorler: List<DriveProjectFile>? = emptyList(),
        var klasorler: Map<String, List<DriveProjectFile>> = emptyMap(),
        var dizin: JsonObject? = JsonObject(),
    ) : DriveApi {
        var icerikler: Map<String, ByteArray> = emptyMap()
        val indirilenler = mutableListOf<String>()
        val tarananKlasorler = mutableListOf<String>()
        val yazilanDizinler = mutableListOf<JsonObject>()
        var dizinCagirildi = false
        var yazmaBasarili = true

        override suspend fun listProjectFiles(): List<DriveProjectFile>? = kok

        override suspend fun listSharedWithMeProjectFiles(): List<DriveProjectFile>? = paylasilan

        override suspend fun listSharedWithMeFolders(): List<DriveProjectFile>? = paylasilanKlasorler

        override suspend fun listFolderProjectFiles(folderId: String): List<DriveProjectFile>? {
            tarananKlasorler.add(folderId)
            return klasorler[folderId]
        }

        override suspend fun dizinOku(dosyaAdi: String, parentFolderId: String?): JsonObject? {
            dizinCagirildi = true
            return dizin
        }

        override suspend fun dizinYaz(
            dizin: JsonObject,
            dosyaAdi: String,
            parentFolderId: String?,
        ): Boolean {
            yazilanDizinler.add(dizin)
            return yazmaBasarili
        }

        override suspend fun dizinGuncelle(
            girdi: JsonObject,
            dosyaAdi: String,
            parentFolderId: String?,
        ): Boolean {
            val pid = girdi.get("pid")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            if (pid.isNullOrEmpty()) return true
            dizinCagirildi = true
            val mevcut = dizin ?: return false
            val (yeni, degisti) = dizinGirdisiEkle(mevcut, girdi)
            if (!degisti) return true
            return dizinYaz(yeni, dosyaAdi, parentFolderId)
        }

        override suspend fun downloadFileToByteArray(driveId: String): ByteArray? {
            indirilenler.add(driveId)
            return icerikler[driveId]
        }

        override suspend fun getOrCreateRootFolder(): String? = "kok-1"

        override suspend fun uploadFile(
            name: String,
            content: ByteArray,
            mimeType: String,
            driveFolderId: String?,
        ): String? = "uzak-yeni"

        override suspend fun updateFileContent(
            driveId: String,
            content: ByteArray,
            mimeType: String,
        ): Boolean = true

        override suspend fun findFileByName(fileName: String, parentFolderId: String?): String? = null
    }

    private fun projectsDir(): File = tempFolder.newFolder("projects")

    private fun uploadsDir(): File = tempFolder.newFolder("uploads")

    private fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    private fun simdiNe(): Long = System.currentTimeMillis()

    private fun nesne(json: String): JsonObject = JsonParser.parseString(json).asJsonObject

    private fun dizinGirdisi(
        pid: String,
        ad: String = "",
        driveId: String = "",
        folderId: String = "",
        rol: String = "",
    ): JsonObject = JsonObject().apply {
        addProperty("pid", pid)
        addProperty("ad", ad)
        addProperty("drive_id", driveId)
        addProperty("folder_id", folderId)
        addProperty("rol", rol)
    }

    // ── dizinGovdesiCoz ───────────────────────────────────────────────────────

    @Test
    fun dizinGovdesiGecerliJsonIcerseDonusur() {
        val cozulen = dizinGovdesiCoz("""{"surum":1}""".toByteArray())
        assertNotNull(cozulen)
        assertEquals(1, cozulen!!.get("surum").asInt)
    }

    @Test
    fun dizinGovdesiBozukJsonIcinNullDoner() {
        assertNull(dizinGovdesiCoz("""{"surum":""".toByteArray()))
    }

    @Test
    fun dizinGovdesiJsonObjectDisindaNullDoner() {
        assertNull(dizinGovdesiCoz("""[1,2,3]""".toByteArray()))
    }

    // ── dizinGirdisiEkle ──────────────────────────────────────────────────────

    @Test
    fun bosDizineYeniGirdiEklenir() {
        val (yeni, degisti) = dizinGirdisiEkle(JsonObject(), dizinGirdisi("p1", "Proje", "drv1", "sf1", "member"))

        assertTrue(degisti)
        assertEquals(DriveDizin.DIZIN_SURUM, yeni.get("surum").asInt)
        assertTrue(yeni.has("guncelleme"))
        val liste = yeni.get("projeler").asJsonArray
        assertEquals(1, liste.size())
        val girdi = liste[0].asJsonObject
        assertEquals("p1", girdi.get("pid").asString)
        assertEquals("Proje", girdi.get("ad").asString)
        assertEquals("drv1", girdi.get("drive_id").asString)
        assertEquals("sf1", girdi.get("folder_id").asString)
        assertEquals("member", girdi.get("rol").asString)
    }

    @Test
    fun bosDegerMevcutBilgiyiSilmez() {
        val mevcut = nesne(
            """{"surum":1,"projeler":[{"pid":"p1","ad":"Eski","drive_id":"drvEski","folder_id":"sfEski","rol":"owner"}]}""",
        )
        val (yeni, degisti) = dizinGirdisiEkle(mevcut, dizinGirdisi("p1", ad = "Yeni Ad"))

        assertTrue(degisti)
        val girdi = yeni.get("projeler").asJsonArray[0].asJsonObject
        assertEquals("Yeni Ad", girdi.get("ad").asString)
        assertEquals("drvEski", girdi.get("drive_id").asString)
        assertEquals("sfEski", girdi.get("folder_id").asString)
        assertEquals("owner", girdi.get("rol").asString)
    }

    @Test
    fun doluDegerGuncellenir() {
        val mevcut = nesne(
            """{"projeler":[{"pid":"p1","ad":"Eski","drive_id":"drvEski","folder_id":"sfEski","rol":"owner"}]}""",
        )
        val (yeni, degisti) = dizinGirdisiEkle(
            mevcut,
            dizinGirdisi("p1", ad = "Yeni", driveId = "drvYeni", folderId = "sfYeni", rol = "member"),
        )

        assertTrue(degisti)
        assertTrue(yeni.has("guncelleme"))
        assertEquals(DriveDizin.DIZIN_SURUM, yeni.get("surum").asInt)
        val girdi = yeni.get("projeler").asJsonArray[0].asJsonObject
        assertEquals("Yeni", girdi.get("ad").asString)
        assertEquals("drvYeni", girdi.get("drive_id").asString)
        assertEquals("sfYeni", girdi.get("folder_id").asString)
        assertEquals("member", girdi.get("rol").asString)
    }

    @Test
    fun pidYoksaDegisiklikYok() {
        val (yeni, degisti) = dizinGirdisiEkle(JsonObject(), JsonObject().apply { addProperty("ad", "Adsiz") })

        assertFalse(degisti)
        assertFalse(yeni.has("projeler"))
    }

    @Test
    fun ayniDegerDegisiklikYaratmaz() {
        val mevcut = nesne(
            """{"surum":1,"projeler":[{"pid":"p1","ad":"A","drive_id":"d1","folder_id":"f1","rol":"owner"}]}""",
        )
        val (yeni, degisti) = dizinGirdisiEkle(
            mevcut,
            dizinGirdisi("p1", ad = "A", driveId = "d1", folderId = "f1", rol = "owner"),
        )

        assertFalse(degisti)
        assertNull(yeni.get("guncelleme"))
    }

    @Test
    fun dizinGirdisiEkleOrijinaliDegistirmez() {
        val orijinal = JsonObject()
        dizinGirdisiEkle(orijinal, dizinGirdisi("p1", "Proje", "drv1"))

        assertFalse(orijinal.has("projeler"))
        assertFalse(orijinal.has("surum"))
    }

    // ── dizinGuncelle (sahte DriveApi) ────────────────────────────────────────

    @Test
    fun dizinGuncelleMevcutGirdiyiKoruyarakYeniEkler() {
        runBlocking {
            val sahte = DizinDrive(
                dizin = nesne(
                    """{"surum":1,"projeler":[{"pid":"p1","ad":"A","drive_id":"d1","folder_id":"f1","rol":"owner"}]}""",
                ),
            )

            val ok = sahte.dizinGuncelle(dizinGirdisi("p2", "B", "d2", "f2", "member"))

            assertTrue(ok)
            assertEquals(1, sahte.yazilanDizinler.size)
            val yazilan = sahte.yazilanDizinler.single()
            assertEquals(2, yazilan.get("projeler").asJsonArray.size())
            assertEquals("p1", yazilan.get("projeler").asJsonArray[0].asJsonObject.get("pid").asString)
            assertEquals("d1", yazilan.get("projeler").asJsonArray[0].asJsonObject.get("drive_id").asString)
            assertEquals("p2", yazilan.get("projeler").asJsonArray[1].asJsonObject.get("pid").asString)
        }
    }

    @Test
    fun dizinGuncelleDegisiklikYoksaYazmaz() {
        runBlocking {
            val mevcut =
                """{"surum":1,"projeler":[{"pid":"p1","ad":"A","drive_id":"d1","folder_id":"f1","rol":"owner"}]}"""
            val sahte = DizinDrive(dizin = nesne(mevcut))

            val ok = sahte.dizinGuncelle(dizinGirdisi("p1", ad = ""))

            assertTrue(ok)
            assertTrue(sahte.yazilanDizinler.isEmpty())
        }
    }

    @Test
    fun dizinGuncelleOkunamazsaYazmaz() {
        runBlocking {
            val sahte = DizinDrive(dizin = null)

            val ok = sahte.dizinGuncelle(dizinGirdisi("p1", "Proje", "drv1"))

            assertFalse(ok)
            assertTrue(sahte.yazilanDizinler.isEmpty())
        }
    }

    @Test
    fun dizinGuncellePidYoksaTrueDonerVeOkumaz() {
        runBlocking {
            val sahte = DizinDrive()

            val ok = sahte.dizinGuncelle(JsonObject().apply { addProperty("ad", "Adsiz") })

            assertTrue(ok)
            assertFalse(sahte.dizinCagirildi)
            assertTrue(sahte.yazilanDizinler.isEmpty())
        }
    }

    // ── keşif: dizin kaynağı ─────────────────────────────────────────────────

    @Test
    fun dizinDriveIdGirdisiIndirilir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val icerik = """{"id":"pDizin","ad":"Dizindeki"}"""
            val sahte = DizinDrive(
                dizin = JsonObject().apply {
                    addProperty("surum", DriveDizin.DIZIN_SURUM)
                    add("projeler", JsonArray().apply { add(dizinGirdisi("pDizin", "Dizindeki", "drvDizin")) })
                },
            )
            sahte.icerikler = mapOf("drvDizin" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pDizin")), sonuc)
            assertEquals(listOf("drvDizin"), sahte.indirilenler)
            assertEquals(icerik, File(projeler, "LM_Project_pDizin.json").readText())
        }
    }

    @Test
    fun dizinFolderIdGirdisiTaranir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val icerik = """{"id":"pKlasorDizin","ad":"Klasordeki"}"""
            val sahte = DizinDrive(
                dizin = JsonObject().apply {
                    add("projeler", JsonArray().apply { add(dizinGirdisi("pKlasorDizin", folderId = "sf-dizin")) })
                },
                klasorler = mapOf(
                    "sf-dizin" to listOf(
                        DriveProjectFile("drvKlasorDizin", "LM_Project_pKlasorDizin.json", iso(simdiNe()), 20L),
                    ),
                ),
            )
            sahte.icerikler = mapOf("drvKlasorDizin" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pKlasorDizin")),
                sonuc,
            )
            assertTrue(sahte.tarananKlasorler.contains("sf-dizin"))
            assertEquals(icerik, File(projeler, "LM_Project_pKlasorDizin.json").readText())
        }
    }

    @Test
    fun dizinOkunamazsaUyariRaporlanirVeSenkronDevamEder() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val icerik = """{"id":"pKok","ad":"Kok"}"""
            val sahte = DizinDrive(
                kok = listOf(DriveProjectFile("drvKok", "LM_Project_pKok.json", iso(simdiNe()), 20L)),
                dizin = null,
            )
            sahte.icerikler = mapOf("drvKok" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(
                    1,
                    0,
                    0,
                    emptyList(),
                    uyarilar = listOf("Dizin okunamadı (ağ/oturum)"),
                    cekilenPidler = listOf("pKok"),
                ),
                sonuc,
            )
            assertEquals(icerik, File(projeler, "LM_Project_pKok.json").readText())
        }
    }

    @Test
    fun bosDizinKaynakUyarisiUretmez() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val sahte = DizinDrive(kok = emptyList(), dizin = JsonObject())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(0, 0, 0, emptyList()), sonuc)
            assertTrue(sahte.dizinCagirildi)
        }
    }

    @Test
    fun dizinDriveIdDigerKaynaktaVsaTekIndirilir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val icerik = """{"id":"pOrtak","ad":"Ortak"}"""
            val dosya = DriveProjectFile("drvOrtak", "LM_Project_pOrtak.json", iso(simdiNe() - 7_200_000), 20L)
            val sahte = DizinDrive(
                paylasilan = listOf(dosya),
                dizin = JsonObject().apply {
                    add("projeler", JsonArray().apply { add(dizinGirdisi("pOrtak", driveId = "drvOrtak")) })
                },
            )
            sahte.icerikler = mapOf("drvOrtak" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pOrtak")), sonuc)
            assertEquals(listOf("drvOrtak"), sahte.indirilenler)
        }
    }

    @Test
    fun dizindeAyniPidHemDriveIdHemFolderIdIcinTekIndirme() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val icerik = """{"id":"pIki","ad":"Iki Kaynak"}"""
            val sahte = DizinDrive(
                dizin = JsonObject().apply {
                    add(
                        "projeler",
                        JsonArray().apply {
                            add(dizinGirdisi("pIki", driveId = "drvIki", folderId = "sf-iki"))
                        },
                    )
                },
                klasorler = mapOf(
                    "sf-iki" to listOf(
                        DriveProjectFile("drvIki", "LM_Project_pIki.json", iso(simdiNe()), 20L),
                    ),
                ),
            )
            sahte.icerikler = mapOf("drvIki" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pIki")), sonuc)
            assertEquals(listOf("drvIki"), sahte.indirilenler)
        }
    }

    // ── keşif: sharedWithMe klasörleri ────────────────────────────────────────

    @Test
    fun paylasilanKlasorlerTaranirVeIcindekiDosyaIndirilir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val icerik = """{"id":"pPaylasilanKlasor","ad":"Klasor Projesi"}"""
            val sahte = DizinDrive(
                paylasilanKlasorler = listOf(
                    DriveProjectFile("klasorPaylasilan", "Ortak Proje", iso(simdiNe()), null),
                ),
                klasorler = mapOf(
                    "klasorPaylasilan" to listOf(
                        DriveProjectFile(
                            "drvPaylasilanKlasor",
                            "LM_Project_pPaylasilanKlasor.json",
                            iso(simdiNe()),
                            20L,
                        ),
                    ),
                ),
            )
            sahte.icerikler = mapOf("drvPaylasilanKlasor" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pPaylasilanKlasor")),
                sonuc,
            )
            assertTrue(sahte.tarananKlasorler.contains("klasorPaylasilan"))
            assertEquals(icerik, File(projeler, "LM_Project_pPaylasilanKlasor.json").readText())
        }
    }

    @Test
    fun paylasilanKlasorListesiNullsaUyariRaporlanir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val sahte = DizinDrive(kok = emptyList(), paylasilanKlasorler = null)

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(
                    0,
                    0,
                    0,
                    emptyList(),
                    uyarilar = listOf("Paylaşılan klasör listesi alınamadı (ağ/oturum)"),
                ),
                sonuc,
            )
        }
    }

    @Test
    fun klasorTaramaHatasiUyariRaporlanir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val sahte = DizinDrive(
                paylasilanKlasorler = listOf(DriveProjectFile("klasorHatali", "Hatali", iso(simdiNe()), null)),
                klasorler = emptyMap(),
            )

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(
                    0,
                    0,
                    0,
                    emptyList(),
                    uyarilar = listOf("Klasör taranamadı: klasorHatali (ağ/oturum)"),
                ),
                sonuc,
            )
        }
    }

    @Test
    fun paylasilanKlasorListesiBosIkenUyariYok() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val sahte = DizinDrive(kok = emptyList(), paylasilanKlasorler = emptyList())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(0, 0, 0, emptyList()), sonuc)
            assertTrue(sahte.tarananKlasorler.isEmpty())
        }
    }

    // ── sorgu paritesi ────────────────────────────────────────────────────────

    @Test
    fun paylasilanKlasorSorgusuMasaustuDavranisiniUretir() {
        assertEquals(
            "sharedWithMe=true and mimeType='application/vnd.google-apps.folder' and trashed=false",
            buildSharedWithMeFoldersQuery(),
        )
    }

    @Test
    fun dizinSorgusuTirnakEnjeksiyonunuSizdirir() {
        val query = buildDizinQuery("sf' OR '1'='1", "LabMate_Mine.json")
        assertFalse(query.contains("'sf'"))
        assertTrue(query.contains("'sf OR 1=1' in parents"))
        assertTrue(query.contains("name='LabMate_Mine.json'"))
        assertTrue(query.contains("mimeType='application/json'"))
        assertTrue(query.contains("trashed=false"))
    }

    @Test
    fun dizinSorgusuKokKlasorveAdiBirebirUretir() {
        assertEquals(
            "'kok-1' in parents and name='LabMate_Mine.json' " +
                "and mimeType='application/json' and trashed=false",
            buildDizinQuery("kok-1", DriveDizin.DIZIN_MINE_ADI),
        )
    }

    @Test
    fun dizinSabitleriMasaustuParitesinde() {
        assertEquals("LabMate_Mine.json", DriveDizin.DIZIN_MINE_ADI)
        assertEquals("LabMate_Members.json", DriveDizin.DIZIN_UYELER_ADI)
        assertEquals(1, DriveDizin.DIZIN_SURUM)
    }
}
