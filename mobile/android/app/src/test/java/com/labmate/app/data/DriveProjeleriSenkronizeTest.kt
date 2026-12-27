package com.labmate.app.data

import android.content.Context
import com.labmate.app.logic.DriveApi
import com.labmate.app.logic.DriveProjectFile
import com.labmate.app.logic.DriveProjectSync
import com.labmate.app.logic.InventoryStore
import com.labmate.app.logic.MasterKeyManager
import io.mockk.every
import io.mockk.mockk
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
import java.time.Instant

class DriveProjeleriSenkronizeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var projectsDir: File
    private lateinit var repo: LabMateRepository

    private class SahteDrive(var liste: List<DriveProjectFile>?) : DriveApi {
        var icerikler: Map<String, ByteArray> = emptyMap()

        override suspend fun listProjectFiles(): List<DriveProjectFile>? = liste

        override suspend fun downloadFileToByteArray(driveId: String): ByteArray? = icerikler[driveId]

        override suspend fun getOrCreateRootFolder(): String? = "kok-1"

        override suspend fun uploadFile(
            name: String,
            content: ByteArray,
            mimeType: String,
            driveFolderId: String?,
        ): String? = "uzak-1"

        override suspend fun updateFileContent(
            driveId: String,
            content: ByteArray,
            mimeType: String,
        ): Boolean = true

        override suspend fun findFileByName(fileName: String, parentFolderId: String?): String? = null
    }

    @Before
    fun setUp() {
        MasterKeyManager.sessionPassword = null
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

    private fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    private fun sahteSenkron(sahte: SahteDrive) {
        repo.setDriveProjectSyncForTest(DriveProjectSync(sahte, projectsDir, null, null))
    }

    @Test
    fun `senkron sonrasi indirilen proje listeye dusuye`() {
        val json = """{"id":"pUzak","ad":"Uzak Proje"}"""
        val sahte = SahteDrive(
            listOf(DriveProjectFile("drv1", "LM_Project_pUzak.json", iso(System.currentTimeMillis()), json.length.toLong()))
        )
        sahte.icerikler = mapOf("drv1" to json.toByteArray())
        sahteSenkron(sahte)
        assertFalse("senkron oncesi liste bos olmali", repo.projects.value.any { it.id == "pUzak" })

        val sonuc = runBlocking { repo.driveProjeleriniSenkronize() }

        assertEquals(1, sonuc.cekilen)
        assertTrue("hatalar bos olmali: ${sonuc.hatalar}", sonuc.hatalar.isEmpty())
        assertTrue(File(projectsDir, "LM_Project_pUzak.json").isFile)
        assertTrue("liste tazelenmeli", repo.projects.value.any { it.id == "pUzak" })
    }

    @Test
    fun `senkron hata verse de liste yeniden taranir`() {
        File(projectsDir, "LM_Project_yerel.json").writeText("""{"id":"yerel","ad":"Yerel Proje"}""")
        sahteSenkron(SahteDrive(null))

        val sonuc = runBlocking { repo.driveProjeleriniSenkronize() }

        assertEquals(listOf("Drive listesi alınamadı (ağ/oturum)"), sonuc.hatalar)
        assertTrue("hata durumunda da tarama yapilmali", repo.projects.value.any { it.id == "yerel" })
    }
}
