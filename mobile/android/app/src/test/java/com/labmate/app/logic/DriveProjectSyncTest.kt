package com.labmate.app.logic

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class DriveProjectSyncTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class SahteDrive(var liste: List<DriveProjectFile>? = emptyList()) : DriveApi {
        var icerikler: Map<String, ByteArray> = emptyMap()
        var bulunan: Map<String, String> = emptyMap()
        var kokKlasor: String? = "kok-1"
        var kokSayaci = 0
        var guncellemeBasarili = true
        var yuklemeId: String? = "uzak-yeni"
        val indirilenler = mutableListOf<String>()
        val yuklenenler = mutableListOf<Pair<String, ByteArray>>()
        val guncellenenler = mutableListOf<Pair<String, ByteArray>>()
        val arananlar = mutableListOf<String>()

        override suspend fun listProjectFiles(): List<DriveProjectFile>? = liste

        override suspend fun downloadFileToByteArray(driveId: String): ByteArray? {
            indirilenler.add(driveId)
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

    private fun nesne(json: String): JsonObject = JsonParser.parseString(json).asJsonObject

    private fun File.nesne(): JsonObject = nesne(readText())

    private fun JsonObject.dosyaIdleri(): List<String> =
        get("dosyalar").asJsonArray.map { it.asJsonObject.get("id").asString }

    private fun simdiNe(): Long = System.currentTimeMillis()


    @Test
    fun uzakVarYerelYokIndirirVeYazar() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val icerik = """{"id":"p1","ad":"Uzak Proje"}"""
            val sahte = SahteDrive(
                liste = listOf(DriveProjectFile("drv1", "LM_Project_p1.json", iso(simdi), 42L)),
            )
            sahte.icerikler = mapOf("drv1" to icerik.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("p1")), sonuc)
            assertEquals(listOf("drv1"), sahte.indirilenler)
            assertEquals(0, sahte.kokSayaci)
            assertEquals(0, sahte.guncellenenler.size)
            assertFalse(File(projeler, "LM_Project_p1.json.tmp").exists())
            assertEquals(icerik, File(projeler, "LM_Project_p1.json").readText())
        }
    }


    @Test
    fun yerelVarUzakYokTumunuKokKlasoreYukler() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val icerik = """{"id":"p2","ad":"Yerel Proje"}"""
            val yerel = File(projeler, "LM_Project_p2.json")
            yerel.writeText(icerik)
            val sahte = SahteDrive(liste = emptyList())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(0, 1, 0, emptyList(), yuklenenPidler = listOf("p2")), sonuc)
            assertEquals(1, sahte.kokSayaci)
            assertEquals(listOf("LM_Project_p2.json"), sahte.yuklenenler.map { it.first })
            assertArrayEquals(icerik.toByteArray(), sahte.yuklenenler.single().second)
            assertEquals(listOf("LM_Project_p2.json"), sahte.arananlar)
            assertEquals(icerik, yerel.readText())
        }
    }


    @Test
    fun uzakOtuzSaniyeYeniUzakSkalerKazanirYerelUnionSaglanir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val yerelJson =
                """{"id":"p1","ad":"Yerel","yerelAlan":"var","deleted_todo_ids":[],""" +
                    """"todo_list":[],"dosyalar":[{"id":"l1","type":"file","name":"l.txt"}]}"""
            val yerel = File(projeler, "LM_Project_p1.json")
            yerel.writeText(yerelJson)
            assertTrue(yerel.setLastModified(simdi - 30_000))

            val uzakJson =
                """{"id":"p1","ad":"Uzak","uzakAlan":"var","deleted_todo_ids":[],""" +
                    """"todo_list":[],"dosyalar":[{"id":"r1","type":"file","name":"r.txt"}]}"""
            val sahte = SahteDrive(
                liste = listOf(
                    DriveProjectFile("drvR", "LM_Project_p1.json", iso(simdi), uzakJson.length.toLong()),
                ),
            )
            sahte.icerikler = mapOf("drvR" to uzakJson.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(1, 1, 0, emptyList(), cekilenPidler = listOf("p1"), yuklenenPidler = listOf("p1")),
                sonuc,
            )
            assertEquals(listOf("drvR"), sahte.indirilenler)
            assertEquals(listOf("drvR"), sahte.guncellenenler.map { it.first })

            val yerelSon = yerel.nesne()
            assertEquals("Uzak", yerelSon.get("ad").asString)
            assertEquals("var", yerelSon.get("uzakAlan").asString)
            assertEquals("var", yerelSon.get("yerelAlan").asString)
            assertEquals(listOf("r1", "l1"), yerelSon.dosyaIdleri())

            val uzakSon = nesne(String(sahte.guncellenenler.single().second))
            assertEquals("Uzak", uzakSon.get("ad").asString)
            assertEquals(setOf("l1", "r1"), uzakSon.dosyaIdleri().toSet())
        }
    }


    @Test
    fun yerelOtuzSaniyeYeniYerelSkalerKazanirUnionIleUzakGuncellenir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val yerelJson =
                """{"id":"p1","ad":"Yerel","yerelAlan":"var","deleted_todo_ids":[],""" +
                    """"todo_list":[],"dosyalar":[{"id":"l1","type":"file","name":"l.txt"}]}"""
            val yerel = File(projeler, "LM_Project_p1.json")
            yerel.writeText(yerelJson)
            assertTrue(yerel.setLastModified(simdi))

            val uzakJson =
                """{"id":"p1","ad":"Uzak","deleted_todo_ids":[],""" +
                    """"todo_list":[],"dosyalar":[{"id":"r1","type":"file","name":"r.txt"}]}"""
            val sahte = SahteDrive(
                liste = listOf(
                    DriveProjectFile(
                        "drvR",
                        "LM_Project_p1.json",
                        iso(simdi - 30_000),
                        uzakJson.length.toLong(),
                    ),
                ),
            )
            sahte.icerikler = mapOf("drvR" to uzakJson.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(1, 1, 0, emptyList(), cekilenPidler = listOf("p1"), yuklenenPidler = listOf("p1")),
                sonuc,
            )
            assertEquals(listOf("drvR"), sahte.indirilenler)

            val yerelSon = yerel.nesne()
            assertEquals("Yerel", yerelSon.get("ad").asString)
            assertEquals("var", yerelSon.get("yerelAlan").asString)
            assertEquals(listOf("l1", "r1"), yerelSon.dosyaIdleri())

            val uzakSon = nesne(String(sahte.guncellenenler.single().second))
            assertEquals("Yerel", uzakSon.get("ad").asString)
            assertEquals(setOf("l1", "r1"), uzakSon.dosyaIdleri().toSet())
            assertTrue(uzakSon.has("yerelAlan"))
        }
    }


    @Test
    fun besSaniyeToleransIcindeHicIslemYapilmaz() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            // [Faz 15c] Zaman tolerans içinde kaldığında içerik yine de indirilip
            // karşılaştırılır; içerik aynıysa yazım yapılmaz (eski davranış korunur).
            val yerelJson = """{"id":"p1","ad":"Yerel"}"""
            val yerel = File(projeler, "LM_Project_p1.json")
            yerel.writeText(yerelJson)
            assertTrue(yerel.setLastModified(simdi - 5_000))

            val uzakJson = """{"id":"p1","ad":"Yerel"}"""
            val sahte = SahteDrive(
                liste = listOf(DriveProjectFile("drvR", "LM_Project_p1.json", iso(simdi), 15L)),
            )
            sahte.icerikler = mapOf("drvR" to uzakJson.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(0, 0, 0, emptyList()), sonuc)
            assertEquals(listOf("drvR"), sahte.indirilenler)
            assertTrue(sahte.yuklenenler.isEmpty())
            assertTrue(sahte.guncellenenler.isEmpty())
            assertEquals(yerelJson, yerel.readText())
        }
    }


    @Test
    fun bozukUzakJsonAtlanirYerelDosyaDegismez() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val yerelJson = """{"id":"p1","ad":"Yerel"}"""
            val yerel = File(projeler, "LM_Project_p1.json")
            yerel.writeText(yerelJson)
            assertTrue(yerel.setLastModified(simdi - 30_000))

            val bozuk = "{\"id\":\"p1\""
            val sahte = SahteDrive(
                liste = listOf(DriveProjectFile("drvR", "LM_Project_p1.json", iso(simdi), 11L)),
            )
            sahte.icerikler = mapOf("drvR" to bozuk.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(0, 0, 1, listOf("Geçersiz JSON: LM_Project_p1.json")),
                sonuc,
            )
            assertEquals(yerelJson, yerel.readText())
            assertFalse(File(projeler, "LM_Project_p1.json.tmp").exists())
        }
    }


    @Test
    fun yirmiMbAsanUzakDosyaHicIndirilmez() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val sahte = SahteDrive(
                liste = listOf(
                    DriveProjectFile(
                        "drvBuyuk",
                        "LM_Project_p1.json",
                        iso(simdiNe()),
                        20L * 1024 * 1024 + 1L,
                    ),
                ),
            )
            sahte.icerikler = mapOf("drvBuyuk" to """{"id":"p1"}""".toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(0, 0, 1, listOf("Dosya boyutu aşıldı: LM_Project_p1.json")),
                sonuc,
            )
            assertTrue(sahte.indirilenler.isEmpty())
            assertFalse(File(projeler, "LM_Project_p1.json").exists())
        }
    }


    @Test
    fun listeNullDonerseErkenCikisYapilir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val sahte = SahteDrive(liste = null)

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(0, 0, 0, listOf("Drive listesi alınamadı (ağ/oturum)")),
                sonuc,
            )
            assertTrue(sahte.indirilenler.isEmpty())
            assertTrue(sahte.yuklenenler.isEmpty())
            assertTrue(sahte.guncellenenler.isEmpty())
            assertTrue(sahte.arananlar.isEmpty())
            assertEquals(0, sahte.kokSayaci)
            val kalan = projeler.listFiles()
            assertNotNull(kalan)
            assertTrue(kalan!!.isEmpty())
        }
    }


    @Test
    fun decryptYokkenEncDosyaAtlanirVeYerelDokunulmaz() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val yerelHam = "MASAUSTU-SIFRELI-ICERIK".toByteArray()
            val yerel = File(projeler, "LM_Project_p3.json.enc")
            yerel.writeBytes(yerelHam)
            assertTrue(yerel.setLastModified(simdi - 30_000))

            val sahte = SahteDrive(
                liste = listOf(
                    DriveProjectFile("drvE", "LM_Project_p3.json.enc", iso(simdi), 14L),
                ),
            )
            sahte.icerikler = mapOf("drvE" to "DRIVE-SIFRELI".toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(0, 0, 1, listOf("Şifreli proje çözülemedi: p3")),
                sonuc,
            )
            assertArrayEquals(yerelHam, yerel.readBytes())
            assertTrue(sahte.indirilenler.isEmpty())
            assertFalse(File(projeler, "LM_Project_p3.json").exists())
            assertFalse(File(projeler, "LM_Project_p3.json.enc.tmp").exists())
        }
    }


    @Test
    fun guvensizPidIleUzakDosyaYereldeYazilmaz() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val bozukAd = "LM_Project_..evil.json"
            val sahte = SahteDrive(
                liste = listOf(DriveProjectFile("drvEvil", bozukAd, iso(simdiNe()), 10L)),
            )
            sahte.icerikler = mapOf("drvEvil" to """{"id":"evil"}""".toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(
                DriveSyncResult(0, 0, 1, listOf("Güvensiz proje adı: $bozukAd")),
                sonuc,
            )
            assertTrue(sahte.indirilenler.isEmpty())
            assertFalse(File(projeler, bozukAd).exists())
            val kalan = projeler.listFiles()
            assertNotNull(kalan)
            assertTrue(kalan!!.none { it.name.contains("..") })
        }
    }


    @Test
    fun encUzakDosyaCozulupDuzJsonOlarakYazilir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val cozulenler = mutableListOf<String>()
            val cozuc: (String, ByteArray) -> ByteArray? = { ad, baytlar ->
                cozulenler.add(ad)
                String(baytlar, Charsets.UTF_8).removePrefix("ENC:").toByteArray(Charsets.UTF_8)
            }
            val ham = "ENC:{\"id\":\"p4\",\"ad\":\"Sifreli\"}"
            val sahte = SahteDrive(
                liste = listOf(
                    DriveProjectFile("drvEnc", "LM_Project_p4.json.enc", iso(simdiNe()), ham.length.toLong()),
                ),
            )
            sahte.icerikler = mapOf("drvEnc" to ham.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path, cozuc).sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("p4")), sonuc)
            assertEquals(listOf("LM_Project_p4.json.enc"), cozulenler)
            assertEquals("""{"id":"p4","ad":"Sifreli"}""", File(projeler, "LM_Project_p4.json").readText())
            assertFalse(File(projeler, "LM_Project_p4.json.enc").exists())
        }
    }


    @Test
    fun cokluUzakDosyaAyniPidIcinEnYeniOlanSecilir() {
        runBlocking {
            val projeler = projectsDir()
            val uploads = uploadsDir()
            val simdi = simdiNe()
            val eskiJson = """{"id":"p5","ad":"Eski"}"""
            val ortaJson = """{"id":"p5","ad":"Orta"}"""
            val yeniJson = """{"id":"p5","ad":"Yeni"}"""
            val sahte = SahteDrive(
                liste = listOf(
                    DriveProjectFile("drvEski", "LM_Project_p5.json", iso(simdi - 7_200_000), 15L),
                    DriveProjectFile("drvYeni", "LM_Project_p5.json", iso(simdi), 15L),
                    DriveProjectFile("drvOrta", "LM_Project_p5.json", iso(simdi - 3_600_000), 15L),
                ),
            )
            sahte.icerikler = mapOf(
                "drvEski" to eskiJson.toByteArray(),
                "drvYeni" to yeniJson.toByteArray(),
                "drvOrta" to ortaJson.toByteArray(),
            )

            val sonuc = DriveProjectSync(sahte, projeler, uploads.path).sync()

            assertEquals(DriveSyncResult(1, 0, 0, emptyList(), cekilenPidler = listOf("p5")), sonuc)
            assertEquals(listOf("drvYeni"), sahte.indirilenler)
            assertEquals(yeniJson, File(projeler, "LM_Project_p5.json").readText())
        }
    }
}
