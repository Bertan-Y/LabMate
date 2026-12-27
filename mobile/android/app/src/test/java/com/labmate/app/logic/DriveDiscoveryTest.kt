package com.labmate.app.logic

import com.google.gson.Gson
import com.labmate.app.data.Project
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

class DriveDiscoveryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val gson = Gson()

    private class KesifDrive(
        var kok: List<DriveProjectFile>? = emptyList(),
        var paylasilan: List<DriveProjectFile>? = emptyList(),
        var klasorler: Map<String, List<DriveProjectFile>> = emptyMap(),
    ) : DriveApi {
        var icerikler: Map<String, ByteArray> = emptyMap()
        val indirilenler = mutableListOf<String>()
        val yuklenenler = mutableListOf<Pair<String, String?>>()
        val tarananKlasorler = mutableListOf<String>()
        var paylasilanCagirildi = false

        override suspend fun listProjectFiles(): List<DriveProjectFile>? = kok

        override suspend fun listSharedWithMeProjectFiles(): List<DriveProjectFile>? {
            paylasilanCagirildi = true
            return paylasilan
        }

        override suspend fun listFolderProjectFiles(folderId: String): List<DriveProjectFile>? {
            tarananKlasorler.add(folderId)
            return klasorler[folderId]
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
        ): String? {
            yuklenenler.add(name to driveFolderId)
            return "uzak-yeni"
        }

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

    @Test
    fun sharedWithMeKaynagiindirilir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val icerik = """{"id":"pShare","ad":"Paylasilan"}"""
            val sahte = KesifDrive(
                kok = emptyList(),
                paylasilan = listOf(
                    DriveProjectFile("drvShare", "LM_Project_pShare.json", iso(simdi), 20L),
                ),
            )
            sahte.icerikler = mapOf("drvShare" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pShare")), sonuc)
            assertEquals(listOf("drvShare"), sahte.indirilenler)
            assertEquals(icerik, File(projeler, "LM_Project_pShare.json").readText())
            assertTrue(sahte.paylasilanCagirildi)
        }
    }

    @Test
    fun bilinenKlasorIdleriTaranir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val icerik = """{"id":"pKlasor","ad":"Klasordeki"}"""
            val sahte = KesifDrive(
                kok = emptyList(),
                klasorler = mapOf(
                    "sf-99" to listOf(
                        DriveProjectFile("drvKlasor", "LM_Project_pKlasor.json", iso(simdi), 20L),
                    ),
                ),
            )
            sahte.icerikler = mapOf("drvKlasor" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path)
                .sync(mapOf("pKlasor" to "sf-99", "bos" to "", "bosluk" to "  "))

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pKlasor")), sonuc)
            assertEquals(listOf("sf-99"), sahte.tarananKlasorler)
            assertEquals(icerik, File(projeler, "LM_Project_pKlasor.json").readText())
        }
    }

    @Test
    fun bilinenKlasorListelenemezseUyariRaporlanir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val sahte = KesifDrive(kok = emptyList(), klasorler = emptyMap())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path)
                .sync(mapOf("p1" to "sf-yok"))

            assertEquals(
                DriveSyncResult(
                    0,
                    0,
                    0,
                    emptyList(),
                    uyarilar = listOf("Bilinen klasör listelenemedi: sf-yok"),
                ),
                sonuc,
            )
            assertEquals(listOf("sf-yok"), sahte.tarananKlasorler)
        }
    }

    @Test
    fun sfidliProjeBilinenKlasoreYuklenir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val icerik = """{"id":"pSfid","ad":"Yerel"}"""
            File(projeler, "LM_Project_pSfid.json").writeText(icerik)
            val sahte = KesifDrive(kok = emptyList(), klasorler = mapOf("sf-9" to emptyList()))

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path)
                .sync(mapOf("pSfid" to "sf-9"))

            assertEquals(DriveSyncResult(0, 1, 0, emptyList(), yuklenenPidler = listOf("pSfid")), sonuc)
            assertEquals(listOf("LM_Project_pSfid.json" to "sf-9"), sahte.yuklenenler)
            assertEquals(listOf("sf-9"), sahte.tarananKlasorler)
        }
    }

    @Test
    fun ayniPidIkiKaynaktaTekIndirmeLwwKazanir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val eski = """{"id":"pLww","ad":"Kok"}"""
            val yeni = """{"id":"pLww","ad":"Paylasilan"}"""
            val sahte = KesifDrive(
                kok = listOf(
                    DriveProjectFile("drvKok", "LM_Project_pLww.json", iso(simdi - 7_200_000), 15L),
                ),
                paylasilan = listOf(
                    DriveProjectFile("drvPaylasilan", "LM_Project_pLww.json", iso(simdi), 15L),
                ),
            )
            sahte.icerikler = mapOf(
                "drvKok" to eski.toByteArray(),
                "drvPaylasilan" to yeni.toByteArray(),
            )

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pLww")), sonuc)
            assertEquals(listOf("drvPaylasilan"), sahte.indirilenler)
            assertEquals(yeni, File(projeler, "LM_Project_pLww.json").readText())
        }
    }

    @Test
    fun ayniDosyaIdIkiKaynaktaTekIndirilir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val icerik = """{"id":"pAyni","ad":"Ayni Dosya"}"""
            val dosya = DriveProjectFile("drvAyni", "LM_Project_pAyni.json", iso(simdi), 20L)
            val sahte = KesifDrive(
                kok = listOf(dosya),
                paylasilan = listOf(dosya),
            )
            sahte.icerikler = mapOf("drvAyni" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pAyni")), sonuc)
            assertEquals(listOf("drvAyni"), sahte.indirilenler)
        }
    }

    @Test
    fun sharedWithMeHataOlsaKokIleDevam() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val icerik = """{"id":"pKok","ad":"Kok"}"""
            val sahte = KesifDrive(
                kok = listOf(
                    DriveProjectFile("drvKok", "LM_Project_pKok.json", iso(simdi), 20L),
                ),
                paylasilan = null,
            )
            sahte.icerikler = mapOf("drvKok" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(
                    1,
                    0,
                    0,
                    emptyList(),
                    uyarilar = listOf("Paylaşılan dosyalar listelenemedi"),
                    cekilenPidler = listOf("pKok"),
                ),
                sonuc,
            )
            assertEquals(icerik, File(projeler, "LM_Project_pKok.json").readText())
        }
    }

    @Test
    fun kokListeNullsaHataEklenirVeKesifDigerKaynaklarlaDevamEder() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val icerik = """{"id":"pPay","ad":"Paylasilan"}"""
            val sahte = KesifDrive(
                kok = null,
                paylasilan = listOf(
                    DriveProjectFile("drvPay", "LM_Project_pPay.json", iso(simdi), 20L),
                ),
            )
            sahte.icerikler = mapOf("drvPay" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(
                    1,
                    0,
                    0,
                    listOf("Drive listesi alınamadı (ağ/oturum)"),
                    cekilenPidler = listOf("pPay"),
                ),
                sonuc,
            )
            assertEquals(icerik, File(projeler, "LM_Project_pPay.json").readText())
        }
    }

    @Test
    fun encVeJsonTercihiKorunurUzakEnYeniSecilir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val encIcerik = """{"id":"pEnc","ad":"Sifreli"}"""
            val sahte = KesifDrive(
                kok = listOf(
                    DriveProjectFile("drvJson", "LM_Project_pEnc.json", iso(simdi - 7_200_000), 15L),
                    DriveProjectFile("drvEnc", "LM_Project_pEnc.json.enc", iso(simdi), 15L),
                ),
            )
            val ham = "ENC:$encIcerik"
            val cozulenler = mutableListOf<String>()
            sahte.icerikler = mapOf("drvEnc" to ham.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path) { ad, baytlar ->
                cozulenler.add(ad)
                String(baytlar, Charsets.UTF_8).removePrefix("ENC:").toByteArray(Charsets.UTF_8)
            }.sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("pEnc")), sonuc)
            assertEquals(listOf("drvEnc"), sahte.indirilenler)
            assertEquals(listOf("LM_Project_pEnc.json.enc"), cozulenler)
            assertEquals(encIcerik, File(projeler, "LM_Project_pEnc.json").readText())
            assertFalse(File(projeler, "LM_Project_pEnc.json.enc").exists())
        }
    }

    @Test
    fun sharedWithMeSorgusuMasaustuStringiniBirebirUretir() {
        assertEquals(
            "sharedWithMe=true and name contains 'LM_Project_' and mimeType='application/json' and trashed=false",
            buildSharedWithMeQuery(),
        )
    }

    @Test
    fun klasorSorgusuTirnakEnjeksiyonunuSizdirir() {
        val query = buildFolderProjectQuery("sf' OR '1'='1")
        assertFalse(query.contains("'sf'"))
        assertTrue(query.contains("'sf OR 1=1' in parents"))
        assertTrue(query.contains("name contains 'LM_Project_'"))
        assertTrue(query.contains("mimeType='application/json'"))
        assertTrue(query.contains("trashed=false"))
    }

    @Test
    fun kokSorgusuMevcutDavranisiKorur() {
        val query = buildRootProjectQuery("kok-1")
        assertEquals(
            "'kok-1' in parents and name contains 'LM_Project_' " +
                "and mimeType != 'application/vnd.google-apps.folder' and trashed = false",
            query,
        )
    }

    @Test
    fun altKlasorSorgusuTirnakEnjeksiyonunuSizdirir() {
        val query = buildRootSubfolderQuery("kok' OR '1'='1")
        assertFalse(query.contains("'kok'"))
        assertTrue(query.contains("'kok OR 1=1' in parents"))
        assertTrue(query.contains("mimeType = 'application/vnd.google-apps.folder'"))
        assertTrue(query.contains("trashed = false"))
    }

    @Test
    fun kokKlasorSorgusuSahiplikFiltresiniOpsiyonelYapar() {
        assertEquals(
            "name = 'LabMate_Projects' and mimeType = 'application/vnd.google-apps.folder' and trashed = false",
            buildRootFolderQuery("LabMate_Projects", ownedOnly = false),
        )
        assertEquals(
            "name = 'LabMate_Projects' and mimeType = 'application/vnd.google-apps.folder' " +
                "and trashed = false and 'me' in owners",
            buildRootFolderQuery("LabMate_Projects", ownedOnly = true),
        )
        assertFalse(buildRootFolderQuery("LabMate_Projects", ownedOnly = false).contains("'me' in owners"))
    }

    @Test
    fun sharedDriveFolderIdGsonRoundTrip() {
        val ham = """{"id":"p1","ad":"Deneme","shared_drive_folder_id":"sf-42"}"""
        val p = gson.fromJson(ham, Project::class.java)
        assertEquals("sf-42", p.sharedDriveFolderId)

        val geri = gson.toJson(p)
        val kok = com.google.gson.JsonParser.parseString(geri).asJsonObject
        assertEquals("sf-42", kok.get("shared_drive_folder_id").asString)
    }

    @Test
    fun eskiJsonAlanYoksaNullOlur() {
        val ham = """{"id":"p1","ad":"Deneme"}"""
        val p = gson.fromJson(ham, Project::class.java)
        assertNull(p.sharedDriveFolderId)

        val kok = com.google.gson.JsonParser.parseString(gson.toJson(p)).asJsonObject
        assertFalse(kok.has("shared_drive_folder_id"))
    }

    @Test
    fun bilinmeyenAlanHalaKorunurVeModelAlanidAyrilir() {
        val ham = """{"id":"p1","ad":"D","shared_drive_folder_id":"sf-1","envanter_paylasim":{"a":1}}"""
        val p = gson.fromJson(ham, Project::class.java)
        assertEquals("sf-1", p.sharedDriveFolderId)
        assertNotNull(p)
    }
}
