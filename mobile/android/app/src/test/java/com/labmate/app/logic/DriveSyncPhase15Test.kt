package com.labmate.app.logic

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

/**
 * Faz 15 — Drive proje senkronu güvenilirliği.
 *
 * Kapsanan davranışlar:
 *  - 15a: PATCH isteğinde Content-Type elle eklenmez (ikiz header → Google 400/415 riski).
 *  - 15b: Ağ hatalarına durum kodu eklenir; kod yoksa `(ağ/oturum)` yazılır.
 *  - 15c: Zamanlar hiçbir tarafı öne çekmiyorsa içerik indirilip karşılaştırılır,
 *         farklıysa güvenli birleştirme + uyarı (sessiz kayıp kapalı).
 *  - 15d: `DriveSyncResult` pid/uyarı günlükleri (Faz 16-19 UI tam hata dialogu için).
 */
class DriveSyncPhase15Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** Sahne davranışı esnek, teşhis (lastHttpCode) sahtelenebilen Drive arayüzü. */
    private open class TeshisDrive(var liste: List<DriveProjectFile>?) : DriveApi {
        var icerikler: Map<String, ByteArray> = emptyMap()
        var bulunan: Map<String, String> = emptyMap()
        var kokKlasor: String? = "kok-1"
        var yuklemeId: String? = "uzak-yeni"
        var guncellemeBasarili = true
        var kod: Int? = null
        var listeBosDoner = false
        var indirmeBosDoner = false
        var yuklemeBosDoner = false
        var guncellemeBasarisiz = false
        val indirilenler = mutableListOf<String>()
        val yuklenenler = mutableListOf<String>()
        val guncellenenler = mutableListOf<String>()

        /** [DriveApi.lastHttpCode] teşhisi: kod null ise hata metnine `(ağ/oturum)` düşer. */
        override fun lastHttpCode(): Int? = kod

        override suspend fun listProjectFiles(): List<DriveProjectFile>? =
            if (listeBosDoner) null else liste

        override suspend fun downloadFileToByteArray(driveId: String): ByteArray? {
            indirilenler.add(driveId)
            return if (indirmeBosDoner) null else icerikler[driveId]
        }

        override suspend fun getOrCreateRootFolder(): String? = kokKlasor

        override suspend fun uploadFile(
            name: String,
            content: ByteArray,
            mimeType: String,
            driveFolderId: String?,
        ): String? {
            yuklenenler.add(name)
            return if (yuklemeBosDoner) null else yuklemeId
        }

        override suspend fun updateFileContent(
            driveId: String,
            content: ByteArray,
            mimeType: String,
        ): Boolean {
            guncellenenler.add(driveId)
            return guncellemeBasarili && !guncellemeBasarisiz
        }

        override suspend fun findFileByName(fileName: String, parentFolderId: String?): String? =
            bulunan[fileName]
    }

    /** Arayüzün `lastHttpCode` varsayılanını override etmeyen minimal sahte. */
    private class VarsayilanDrive : DriveApi {
        override suspend fun listProjectFiles(): List<DriveProjectFile>? = null
        override suspend fun downloadFileToByteArray(driveId: String): ByteArray? = null
        override suspend fun getOrCreateRootFolder(): String? = null
        override suspend fun uploadFile(
            name: String,
            content: ByteArray,
            mimeType: String,
            driveFolderId: String?,
        ): String? = null

        override suspend fun updateFileContent(
            driveId: String,
            content: ByteArray,
            mimeType: String,
        ): Boolean = false

        override suspend fun findFileByName(fileName: String, parentFolderId: String?): String? = null
    }

    private fun projectsDir(): File = tempFolder.newFolder("projects")

    private fun uploadsDir(): File = tempFolder.newFolder("uploads")

    private fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    private fun simdiNe(): Long = System.currentTimeMillis()


    // ── 15a: PATCH isteği ──────────────────────────────────────────────────────

    @Test
    fun patchIstegiContentTypeElleEklenmezIkizHeaderOlusmaz() {
        val istek = buildMediaPatchRequest(
            url = "https://www.googleapis.com/drive/v3/files/abc?uploadType=media",
            auth = "Bearer token",
            content = """{"id":"p1"}""".toByteArray(Charsets.UTF_8),
            mimeType = "application/json; charset=UTF-8",
        )

        assertEquals("PATCH", istek.method)
        // Content-Type yalnızca gövdeden gelir; elle eklenirse OkHttp istekte ikinci
        // Content-Type yazabilir ve Google 400/415 ile reddedebilir.
        assertTrue(
            "Content-Type elle eklenmemeli: ${istek.headers("Content-Type")}",
            istek.headers("Content-Type").isEmpty(),
        )
        assertEquals(listOf("Bearer token"), istek.headers("Authorization"))
        assertEquals("application/json; charset=UTF-8", istek.body?.contentType()?.toString())
    }


    // ── 15b: HTTP durum kodu teşhisi ───────────────────────────────────────────

    @Test
    fun lastHttpCodeVarsayilanOlarakNullDoner() {
        assertNull(VarsayilanDrive().lastHttpCode())
    }

    @Test
    fun listeHatasiHttpStatusKoduIleRaporlanir() {
        runBlocking {
            val sahte = TeshisDrive(liste = emptyList())
            sahte.listeBosDoner = true
            sahte.kod = 403

            val sonuc = DriveProjectSync(sahte, projectsDir(), uploadsDir().path).sync()

            assertEquals(
                DriveSyncResult(0, 0, 0, listOf("Drive listesi alınamadı (HTTP 403)")),
                sonuc,
            )
        }
    }

    @Test
    fun indirmeHatasiHttpStatusKoduIleRaporlanir() {
        runBlocking {
            val projeler = projectsDir()
            val sahte = TeshisDrive(
                liste = listOf(
                    DriveProjectFile("drv404", "LM_Project_p404.json", iso(simdiNe()), 12L),
                ),
            )
            sahte.indirmeBosDoner = true
            sahte.kod = 404

            val sonuc = DriveProjectSync(sahte, projeler, uploadsDir().path).sync()

            assertEquals(
                DriveSyncResult(0, 0, 1, listOf("İndirilemedi: LM_Project_p404.json (HTTP 404)")),
                sonuc,
            )
            assertFalse(File(projeler, "LM_Project_p404.json").exists())
        }
    }

    @Test
    fun yuklemeHatasiHttpStatusKoduIleRaporlanir() {
        runBlocking {
            val projeler = projectsDir()
            File(projeler, "LM_Project_p429.json").writeText("""{"id":"p429"}""")
            val sahte = TeshisDrive(liste = emptyList())
            sahte.yuklemeBosDoner = true
            sahte.kod = 429

            val sonuc = DriveProjectSync(sahte, projeler, uploadsDir().path).sync()

            assertEquals(
                DriveSyncResult(0, 0, 1, listOf("Yüklenemedi: LM_Project_p429.json (HTTP 429)")),
                sonuc,
            )
            assertEquals(listOf("LM_Project_p429.json"), sahte.yuklenenler)
        }
    }

    @Test
    fun uzakGuncellemeHatasiHttpStatusKoduIleRaporlanir() {
        runBlocking {
            val projeler = projectsDir()
            val simdi = simdiNe()
            val yerel = File(projeler, "LM_Project_p500.json")
            yerel.writeText("""{"id":"p500","ad":"Yerel"}""")
            assertTrue(yerel.setLastModified(simdi - 60_000))

            val sahte = TeshisDrive(
                liste = listOf(
                    DriveProjectFile("drv500", "LM_Project_p500.json", iso(simdi), 30L),
                ),
            )
            sahte.icerikler = mapOf("drv500" to """{"id":"p500","ad":"Uzak"}""".toByteArray())
            sahte.guncellemeBasarisiz = true
            sahte.kod = 500

            val sonuc = DriveProjectSync(sahte, projeler, uploadsDir().path).sync()

            assertEquals(
                DriveSyncResult(
                    1,
                    0,
                    1,
                    listOf("Uzak dosya güncellenemedi: LM_Project_p500.json (HTTP 500)"),
                    cekilenPidler = listOf("p500"),
                ),
                sonuc,
            )
        }
    }


    // ── 15c: sessiz kayıp kapatma (içerik denetimi) ───────────────────────────

    @Test
    fun zamanlarEsitAmaIcerikFarkliysaGuvenliBirlestirmeVeUyariUretilir() {
        runBlocking {
            val projeler = projectsDir()
            val simdi = simdiNe()
            val yerel = File(projeler, "LM_Project_pDen.json")
            yerel.writeText("""{"id":"pDen","ad":"Yerel","yerelAlan":"var","dosyalar":[]}""")
            assertTrue(yerel.setLastModified(simdi - 3_000))

            val uzakJson = """{"id":"pDen","ad":"Uzak","uzakAlan":"var","dosyalar":[]}"""
            val sahte = TeshisDrive(
                liste = listOf(
                    DriveProjectFile("drvDen", "LM_Project_pDen.json", iso(simdi), uzakJson.length.toLong()),
                ),
            )
            sahte.icerikler = mapOf("drvDen" to uzakJson.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploadsDir().path).sync()

            // Uyarı hata değildir: atlanan artmaz, hatalar boş kalır.
            assertEquals(1, sonuc.cekilen)
            assertEquals(1, sonuc.yuklenen)
            assertEquals(0, sonuc.atlanan)
            assertTrue("hatalar boş kalmalı: ${sonuc.hatalar}", sonuc.hatalar.isEmpty())
            assertEquals(listOf("Zamanlar uyumsuz ama içerik farklı: pDen"), sonuc.uyarilar)
            assertEquals(listOf("pDen"), sonuc.cekilenPidler)
            assertEquals(listOf("pDen"), sonuc.yuklenenPidler)

            // Hem yerel hem uzak güvenli birleştirmeyle güncellendi (cloud-wins skaler).
            val yerelSon = com.google.gson.JsonParser.parseString(yerel.readText()).asJsonObject
            assertEquals("Uzak", yerelSon.get("ad").asString)
            assertEquals("var", yerelSon.get("yerelAlan").asString)
            assertEquals(listOf("drvDen"), sahte.guncellenenler)
        }
    }

    @Test
    fun uzakZamanOkunamazsaDaIcerikDenetimiCalisir() {
        runBlocking {
            val projeler = projectsDir()
            val yerel = File(projeler, "LM_Project_pZaman.json")
            yerel.writeText("""{"id":"pZaman","ad":"Yerel"}""")

            val uzakJson = """{"id":"pZaman","ad":"Uzak"}"""
            val sahte = TeshisDrive(
                liste = listOf(
                    // bozuk zaman: parseDriveTime null → needsPull/ister false → denetim
                    DriveProjectFile("drvZaman", "LM_Project_pZaman.json", "bozuk-zaman", uzakJson.length.toLong()),
                ),
            )
            sahte.icerikler = mapOf("drvZaman" to uzakJson.toByteArray())

            val sonuc = DriveProjectSync(sahte, projeler, uploadsDir().path).sync()

            assertEquals(listOf("Zamanlar uyumsuz ama içerik farklı: pZaman"), sonuc.uyarilar)
            assertEquals(0, sonuc.atlanan)
            assertTrue(sonuc.hatalar.isEmpty())
            assertEquals(listOf("drvZaman"), sahte.indirilenler)
            assertEquals(listOf("drvZaman"), sahte.guncellenenler)
        }
    }


    // ── 15d: pid günlüğü ve geriye uyumluluk ──────────────────────────────────

    @Test
    fun driveSyncResultDortAlanliCagriIleAyniSonucuUretir() {
        // Faz 16-19 UI katmanı ve eski testler 4 alanla çağrı yapmaya devam edebilir.
        val sonuc = DriveSyncResult(2, 1, 0, emptyList())

        assertTrue(sonuc.uyarilar.isEmpty())
        assertTrue(sonuc.cekilenPidler.isEmpty())
        assertTrue(sonuc.yuklenenPidler.isEmpty())
        assertEquals(DriveSyncResult(2, 1, 0, emptyList()), sonuc)
    }

    @Test
    fun cekilenVeYuklenenPidlerYonBazliToplanir() {
        runBlocking {
            val projeler = projectsDir()
            val simdi = simdiNe()

            // Yalnızca uzakta var → çekilecek
            val uzak = """{"id":"pCek","ad":"Uzak"}"""
            val sahte = TeshisDrive(
                liste = listOf(
                    DriveProjectFile("drvCek", "LM_Project_pCek.json", iso(simdi), uzak.length.toLong()),
                    DriveProjectFile("drvIndir", "LM_Project_pIndir.json", iso(simdi), uzak.length.toLong()),
                ),
            )
            sahte.icerikler = mapOf(
                "drvCek" to uzak.toByteArray(),
                "drvIndir" to uzak.toByteArray(),
            )
            File(projeler, "LM_Project_pYukle.json").writeText("""{"id":"pYukle"}""")

            val sonuc = DriveProjectSync(sahte, projeler, uploadsDir().path).sync()

            assertEquals(setOf("pCek", "pIndir"), sonuc.cekilenPidler.toSet())
            assertEquals(listOf("pYukle"), sonuc.yuklenenPidler)
            assertEquals(2, sonuc.cekilen)
            assertEquals(1, sonuc.yuklenen)
            assertTrue(sonuc.hatalar.isEmpty())
        }
    }

    @Test
    fun oncelikliProjeIlkSiradaSenkronizeEdilirVeCallbackCagrilir() {
        runBlocking {
            val projeler = projectsDir()
            val simdi = simdiNe()
            val uzakA = """{"id":"pAAA","ad":"UzakA"}"""
            val uzakZ = """{"id":"pZZZ","ad":"UzakZ"}"""
            val sahte = TeshisDrive(
                liste = listOf(
                    DriveProjectFile("drvA", "LM_Project_pAAA.json", iso(simdi), uzakA.length.toLong()),
                    DriveProjectFile("drvZ", "LM_Project_pZZZ.json", iso(simdi), uzakZ.length.toLong()),
                ),
            )
            sahte.icerikler = mapOf(
                "drvA" to uzakA.toByteArray(),
                "drvZ" to uzakZ.toByteArray(),
            )

            val guncellenenSirasi = mutableListOf<String>()
            val sonuc = DriveProjectSync(sahte, projeler, uploadsDir().path).sync(
                oncelikliPid = "pZZZ",
                onProjeGuncellendi = { pid -> guncellenenSirasi.add(pid) }
            )

            assertEquals(listOf("pZZZ", "pAAA"), sonuc.cekilenPidler)
            assertEquals(listOf("pZZZ", "pAAA"), guncellenenSirasi)
        }
    }

    @Test
    fun desktopBridgeLabNotuDeneyVeEkleriEslestirir() {
        val raw = com.google.gson.JsonParser.parseString(
            """
            {
              "id": "p1",
              "name": "Test",
              "notebook": [
                {
                  "id": "n1",
                  "not": "Satir 1\nSatir 2\nSatir 3\nSatir 4",
                  "tarih": "2026-10-16 14:30",
                  "yapanlar": ["Dr. Ali", "Dr. Ayse"],
                  "bagli_deney_id": "exp_42",
                  "ekler": [{"path": "uploads/foto1.jpg", "name": "foto1.jpg"}]
                }
              ]
            }
            """.trimIndent()
        ).asJsonObject

        com.labmate.app.data.DesktopBridge.preParseNormalize(raw)
        val noteObj = raw.getAsJsonArray("notebook")[0].asJsonObject
        assertEquals("exp_42", noteObj.get("experiment_id").asString)
        assertEquals(1, noteObj.getAsJsonArray("images").size())
        assertEquals("uploads/foto1.jpg", noteObj.getAsJsonArray("images")[0].asString)
    }
}

