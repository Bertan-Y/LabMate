package com.labmate.app.logic

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class DriveProjectSyncEdgeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private open class EsnekDrive(var liste: List<DriveProjectFile>? = emptyList()) : DriveApi {
        var icerikler: Map<String, ByteArray> = emptyMap()
        var bulunan: Map<String, String> = emptyMap()
        var kokKlasor: String? = "kok-1"
        var kokSayaci = 0
        var guncellemeBasarili = true
        var yuklemeId: String? = "uzak-yeni"
        var indirmeIstisna: RuntimeException? = null
        val indirilenler = mutableListOf<String>()
        val yuklenenler = mutableListOf<Pair<String, ByteArray>>()
        val guncellenenler = mutableListOf<Pair<String, ByteArray>>()
        val arananlar = mutableListOf<String>()

        override suspend fun listProjectFiles(): List<DriveProjectFile>? = liste

        override suspend fun downloadFileToByteArray(driveId: String): ByteArray? {
            indirilenler.add(driveId)
            indirmeIstisna?.let { throw it }
            return icerikler[driveId]
        }

        override suspend fun getOrCreateRootFolder(): String? {
            kokSayaci++
            return kokKlasor
        }

        override suspend fun uploadFile(
            name: String,
            content: ByteArray,
            mimeType: String,
            driveFolderId: String?,
        ): String? {
            yuklenenler.add(name to content)
            return yuklemeId
        }

        override suspend fun updateFileContent(
            driveId: String,
            content: ByteArray,
            mimeType: String,
        ): Boolean {
            guncellenenler.add(driveId to content)
            return guncellemeBasarili
        }

        override suspend fun findFileByName(fileName: String, parentFolderId: String?): String? {
            arananlar.add(fileName)
            return bulunan[fileName]
        }
    }

    private fun projectsDir(): File = tempFolder.newFolder("projects")

    private fun uploadsDir(): File = tempFolder.newFolder("uploads")

    private fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    private fun simdiNe(): Long = System.currentTimeMillis()


    @Test
    fun `yerel dosya kok klasor alinamayinca yuklenmez hata doner`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val yerel = File(projeler, "LM_Project_kok.json")
        yerel.writeText("""{"id":"kok","ad":"Yerel"}""")
        val sahte = EsnekDrive(liste = emptyList())
        sahte.kokKlasor = null

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(DriveSyncResult(0, 0, 1, listOf("Kök klasör alınamadı: LM_Project_kok.json")), sonuc)
        assertEquals(1, sahte.kokSayaci)
        assertTrue(sahte.yuklenenler.isEmpty())
        assertTrue(sahte.arananlar.isEmpty())
        assertEquals("""{"id":"kok","ad":"Yerel"}""", yerel.readText())
    }


    @Test
    fun `uzagida mevcut dosya varsa guncelleme ile yuklenir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val icerik = """{"id":"pM","ad":"Yerel"}"""
        File(projeler, "LM_Project_pM.json").writeText(icerik)
        val sahte = EsnekDrive(liste = emptyList())
        sahte.bulunan = mapOf("LM_Project_pM.json" to "drvMevcut")

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(
            DriveSyncResult(0, 1, 0, emptyList(), yuklenenPidler = listOf("pM")),
            sonuc,
        )
        assertEquals(listOf("LM_Project_pM.json"), sahte.arananlar)
        assertTrue(sahte.yuklenenler.isEmpty())
        assertEquals(listOf("drvMevcut"), sahte.guncellenenler.map { it.first })
        assertArrayEquals(icerik.toByteArray(), sahte.guncellenenler.single().second)
    }


    @Test
    fun `yukleme idsi donmeyince yuklenemedi hatasi uretilir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        File(projeler, "LM_Project_yId.json").writeText("""{"id":"yId"}""")
        val sahte = EsnekDrive(liste = emptyList())
        sahte.yuklemeId = null

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(
            DriveSyncResult(0, 0, 1, listOf("Yüklenemedi: LM_Project_yId.json (ağ/oturum)")),
            sonuc,
        )
        assertEquals(listOf("LM_Project_yId.json"), sahte.yuklenenler.map { it.first })
        assertEquals(listOf("LM_Project_yId.json"), sahte.arananlar)
    }


    @Test
    fun `uzak guncelleme basarisizken yerel yazim korunur ve hata raporlanir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val simdi = simdiNe()
        val yerelJson = """{"id":"pG","ad":"Yerel"}"""
        val yerel = File(projeler, "LM_Project_pG.json")
        yerel.writeText(yerelJson)
        assertTrue(yerel.setLastModified(simdi - 60_000))

        val uzakJson = """{"id":"pG","ad":"Uzak"}"""
        val sahte = EsnekDrive(
            liste = listOf(DriveProjectFile("drvG", "LM_Project_pG.json", iso(simdi), uzakJson.length.toLong())),
        )
        sahte.icerikler = mapOf("drvG" to uzakJson.toByteArray())
        sahte.guncellemeBasarili = false

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(
            DriveSyncResult(
                1,
                0,
                1,
                listOf("Uzak dosya güncellenemedi: LM_Project_pG.json (ağ/oturum)"),
                cekilenPidler = listOf("pG"),
            ),
            sonuc,
        )
        assertEquals(listOf("drvG"), sahte.guncellenenler.map { it.first })
        assertEquals("Uzak", com.google.gson.JsonParser.parseString(yerel.readText()).asJsonObject.get("ad").asString)
    }


    @Test
    fun `uzak indirme null donerse indirilemedi hatasi uretilir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val sahte = EsnekDrive(
            liste = listOf(DriveProjectFile("drvYok", "LM_Project_pY.json", iso(simdiNe()), 12L)),
        )

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(
            DriveSyncResult(0, 0, 1, listOf("İndirilemedi: LM_Project_pY.json (ağ/oturum)")),
            sonuc,
        )
        assertEquals(listOf("drvYok"), sahte.indirilenler)
        assertFalse(File(projeler, "LM_Project_pY.json").exists())
    }


    @Test
    fun `boyutu bilinmeyen buyuk dosya indirildikten sonra siniflandirilir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val dev = ByteArray(20 * 1024 * 1024 + 1)
        val sahte = EsnekDrive(
            liste = listOf(DriveProjectFile("drvDev", "LM_Project_pB.json", iso(simdiNe()), null)),
        )
        sahte.icerikler = mapOf("drvDev" to dev)

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(
            DriveSyncResult(0, 0, 1, listOf("Dosya boyutu aşıldı: LM_Project_pB.json")),
            sonuc,
        )
        assertEquals(listOf("drvDev"), sahte.indirilenler)
        assertFalse(File(projeler, "LM_Project_pB.json").exists())
    }


    @Test
    fun `yerel gecersiz json yuklenmez hata doner`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        File(projeler, "LM_Project_bozuk.json").writeText("{\"id\":\"bozuk\"")
        val sahte = EsnekDrive(liste = emptyList())

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(
            DriveSyncResult(0, 0, 1, listOf("Geçersiz JSON: LM_Project_bozuk.json")),
            sonuc,
        )
        assertTrue(sahte.yuklenenler.isEmpty())
        assertEquals(1, sahte.kokSayaci)
    }


    @Test
    fun `ayni pidde enc ve json varsa json kaynak secilir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val cozulen = mutableListOf<String>()
        val jsonIcerik = """{"id":"pK","ad":"Duz"}"""
        val encIcerik = """ENC:{"id":"pK","ad":"Sifreli"}"""

        val enc = File(projeler, "LM_Project_pK.json.enc")
        enc.writeText(encIcerik)
        assertTrue(enc.setLastModified(simdiNe() - 3_600_000))
        val json = File(projeler, "LM_Project_pK.json")
        json.writeText(jsonIcerik)
        assertTrue(json.setLastModified(simdiNe()))

        val sahte = EsnekDrive(liste = emptyList())
        val sonuc = DriveProjectSync(
            sahte,
            projeler,
            uploads.path,
            decrypt = { ad, baytlar ->
                cozulen.add(ad)
                String(baytlar, Charsets.UTF_8).removePrefix("ENC:").toByteArray(Charsets.UTF_8)
            },
        ).sync()

        assertEquals(
            DriveSyncResult(0, 1, 0, emptyList(), yuklenenPidler = listOf("pK")),
            sonuc,
        )
        assertEquals(1, sahte.yuklenenler.size)
        assertEquals("LM_Project_pK.json", sahte.yuklenenler.single().first)
        assertEquals(jsonIcerik, String(sahte.yuklenenler.single().second, Charsets.UTF_8))
        assertTrue("enc cozulmemeli: $cozulen", cozulen.isEmpty())
    }


    @Test
    fun `uzak listede gecersiz ad ayri hata olarak raporlanir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val gecerliJson = """{"id":"pGecerli","ad":"Gecerli"}"""
        val sahte = EsnekDrive(
            liste = listOf(
                DriveProjectFile("drvDizin", "LabMate_Mine.json", iso(simdiNe()), 10L),
                DriveProjectFile("drvGecerli", "LM_Project_pGecerli.json", iso(simdiNe()), 40L),
            ),
        )
        sahte.icerikler = mapOf("drvGecerli" to gecerliJson.toByteArray())

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(
            DriveSyncResult(
                1,
                0,
                1,
                listOf("Geçersiz uzak dosya adı: LabMate_Mine.json"),
                cekilenPidler = listOf("pGecerli"),
            ),
            sonuc,
        )
        assertEquals(listOf("drvGecerli"), sahte.indirilenler)
        assertEquals(gecerliJson, File(projeler, "LM_Project_pGecerli.json").readText())
        assertEquals(0, sahte.kokSayaci)
    }


    @Test
    fun `indirme sirasinda istisna islenemedi olarak yakalanir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val sahte = EsnekDrive(
            liste = listOf(DriveProjectFile("drvHata", "LM_Project_pH.json", iso(simdiNe()), 12L)),
        )
        sahte.indirmeIstisna = IllegalStateException("ag koptu")

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(
            DriveSyncResult(0, 0, 1, listOf("İşlenemedi: LM_Project_pH.json (IllegalStateException)")),
            sonuc,
        )
        assertFalse(File(projeler, "LM_Project_pH.json").exists())
    }


    @Test
    fun `cozucu istisna firlatirsa sifreli proje atlanir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val ham = """{"id":"pC","ad":"Sifreli"}"""
        val sahte = EsnekDrive(
            liste = listOf(
                DriveProjectFile("drvC", "LM_Project_pC.json.enc", iso(simdiNe()), ham.length.toLong()),
            ),
        )
        sahte.icerikler = mapOf("drvC" to ham.toByteArray())
        val cozuc: (String, ByteArray) -> ByteArray? = { _, _ -> throw IllegalStateException("pmk yok") }

        val sonuc = DriveProjectSync(sahte, projeler, uploads.path, cozuc).sync()

        assertEquals(
            DriveSyncResult(0, 0, 1, listOf("Şifreli proje çözülemedi: pC")),
            sonuc,
        )
        assertFalse(File(projeler, "LM_Project_pC.json").exists())
        assertFalse(File(projeler, "LM_Project_pC.json.enc").exists())
    }


    @Test
    fun `proje disi dosyalar ve dizinler yerel taramada yok sayilir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        File(projeler, "notlar.txt").writeText("metin")
        File(projeler, "LabMate_Mine.json").writeText("""{"id":"mine"}""")
        val altDizin = File(projeler, "klasor").apply { mkdirs() }
        File(altDizin, "LM_Project_ic.json").writeText("""{"id":"ic"}""")

        val sahte = EsnekDrive(liste = emptyList())
        val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

        assertEquals(DriveSyncResult(0, 0, 0, emptyList()), sonuc)
        assertTrue(sahte.yuklenenler.isEmpty())
        assertTrue(sahte.arananlar.isEmpty())
        assertEquals(0, sahte.kokSayaci)
    }


    @Test
    fun `ayni anda ikinci senkron kilit nedeniyle reddedilir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val iceriGirdi = CompletableDeferred<Unit>()
        val serbestBirak = CompletableDeferred<Unit>()

        val sahte = object : EsnekDrive(emptyList()) {
            override suspend fun listProjectFiles(): List<DriveProjectFile>? {
                iceriGirdi.complete(Unit)
                serbestBirak.await()
                return emptyList()
            }
        }
        val sync = DriveProjectSync(sahte, projeler, uploads.path)

        val ilk = async(Dispatchers.IO) { sync.sync() }
        iceriGirdi.await()

        val ikinci = sync.sync()

        assertEquals(
            DriveSyncResult(0, 0, 0, listOf("Senkronizasyon zaten çalışıyor")),
            ikinci,
        )

        serbestBirak.complete(Unit)
        assertEquals(DriveSyncResult(0, 0, 0, emptyList()), ilk.await())
    }


    @Test
    fun `kilit birakildiktan sonra tekrar senkron calisabilir`() = runBlocking {
        val projeler = projectsDir()
        val uploads = uploadsDir()
        val sahte = EsnekDrive(liste = null)
        val sync = DriveProjectSync(sahte, projeler, uploads.path)

        val ilk = sync.sync()
        val ikinci = sync.sync()

        assertEquals(
            DriveSyncResult(0, 0, 0, listOf("Drive listesi alınamadı (ağ/oturum)")),
            ilk,
        )
        assertEquals(
            DriveSyncResult(0, 0, 0, listOf("Drive listesi alınamadı (ağ/oturum)")),
            ikinci,
        )
    }
}
