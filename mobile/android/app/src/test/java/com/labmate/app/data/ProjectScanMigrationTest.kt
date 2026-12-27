package com.labmate.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 9b-2 / 9b-4:
 *  - proje taraması `.json` + `.json.enc` adaylarını birlikte toplar,
 *    `.json` her zaman `.enc`'nin üstündedir;
 *  - migration öncesi yedek alınamazsa migration **atlanır** ve orijinal
 *    dosya değişmez.
 */
class ProjectScanMigrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ── Tarama önceliği ──────────────────────────────────────────────────────

    @Test
    fun `json ve enc birlikte varsa json secilir`() {
        val enc = tempFolder.newFile("LM_Project_ornek.json.enc").apply {
            writeBytes(byteArrayOf(12, 0, 0, 1, 2, 3))
            setLastModified(System.currentTimeMillis() + 10_000)
        }
        val json = tempFolder.newFile("LM_Project_ornek.json").apply {
            writeText("""{"ad":"Yeni Sistem"}""")
        }

        val secilen = LabMateRepository.selectProjectFiles(arrayOf(enc, json))

        assertEquals(1, secilen.size)
        assertEquals("json kazanmalı", json, secilen[0])
    }

    @Test
    fun `yalnizca enc varsa aday listesine girer`() {
        val enc = tempFolder.newFile("LM_Project_sadece_enc.json.enc")
            .apply { writeBytes(byteArrayOf(0, 1, 2)) }

        val secilen = LabMateRepository.selectProjectFiles(arrayOf(enc))

        assertEquals(1, secilen.size)
        assertEquals(enc, secilen[0])
        assertEquals("sadece_enc", ProjectFileLoader.extractProjectId(enc))
    }

    @Test
    fun `json mtime i eski olsa bile enc yenilik onceliginin onune gecer`() {
        val enc = tempFolder.newFile("LM_Project_oncelik.json.enc")
            .apply { writeBytes(byteArrayOf(7, 7, 7)); setLastModified(System.currentTimeMillis()) }
        val json = tempFolder.newFile("LM_Project_oncelik.json")
            .apply { writeText("{}"); setLastModified(1_000L) }

        val secilen = LabMateRepository.selectProjectFiles(arrayOf(enc, json))

        assertEquals("Uzantı önceliği mtime'dan önce gelir", 1, secilen.size)
        assertEquals(json, secilen[0])
    }

    @Test
    fun `dizinler aday listesine girmez`() {
        tempFolder.newFolder("LM_Project_klasor.json")
        val gercek = tempFolder.newFile("LM_Project_gercek.json").apply { writeText("{}") }

        val secilen = LabMateRepository.selectProjectFiles(
            arrayOf(File(tempFolder.root, "LM_Project_klasor.json"), gercek)
        )

        assertEquals(listOf(gercek), secilen)
    }

    // ── Yedekli migration ────────────────────────────────────────────────────

    @Test
    fun `yedek basariliysa migration calisir ve yedek orijinali saklar`() {
        val orijinal = tempFolder.newFile("LM_Project_yedekli.json")
            .apply { writeText("ORIJINAL ICIK") }
        val versionsDir = File(tempFolder.root, "versions_yedekli")
        var migrationCalisti = false

        val ok = runBlocking {
            MigrationBackup.migrateWithBackup(orijinal, versionsDir) {
                migrationCalisti = true
                orijinal.writeText("YENI SISTEM")
            }
        }

        assertTrue(ok)
        assertTrue("Migration çalışmalı", migrationCalisti)
        assertEquals("YENI SISTEM", orijinal.readText())

        val yedekler = versionsDir.listFiles()?.filter { it.name.startsWith("backup_") } ?: emptyList()
        assertEquals(1, yedekler.size)
        assertEquals("Orijinal ICIK içeriği yedekte kalmalı", "ORIJINAL ICIK", yedekler[0].readText())
    }

    @Test
    fun `yedek yazilamazsa migration atlanir ve orijinal degismez`() {
        val orijinal = tempFolder.newFile("LM_Project_yedeksiz.json")
            .apply { writeText("DOKUNULMAMALI") }
        // Klasör olmayan bir dosya: mkdirs başarısız → yedeklenemez
        val hedefKlasor = tempFolder.newFile("versions_yedeksiz")
        var migrationCalisti = false

        val ok = runBlocking {
            MigrationBackup.migrateWithBackup(orijinal, hedefKlasor) {
                migrationCalisti = true
                orijinal.writeText("DEGISTI")
            }
        }

        assertFalse("Yedek yoksa migration atlanmalı", ok)
        assertFalse("Migration çalışmamalı", migrationCalisti)
        assertEquals("Orijinal dosya değişmemeli", "DOKUNULMAMALI", orijinal.readText())
        assertFalse(hedefKlasor.isDirectory)
    }

    @Test
    fun `orijinal yoksa migration yedeksiz calisir`() {
        val versionsDir = File(tempFolder.root, "versions_yok")
        val yok = File(tempFolder.root, "LM_Project_yok.json")
        var migrationCalisti = false

        val ok = runBlocking {
            MigrationBackup.migrateWithBackup(yok, versionsDir) { migrationCalisti = true }
        }

        assertTrue(ok)
        assertTrue(migrationCalisti)
        assertFalse(versionsDir.exists())
    }
}
