package com.labmate.app.data

import android.content.Context
import android.util.Log
import com.labmate.app.logic.DriveApi
import com.labmate.app.logic.DriveProjectFile
import com.labmate.app.logic.DriveProjectSync
import com.labmate.app.logic.InventoryStore
import com.labmate.app.logic.MasterKeyManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DriveSenkronHataTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var projectsDir: File
    private lateinit var repo: LabMateRepository

    private class FirlatanDrive : DriveApi {
        override suspend fun listProjectFiles(): List<DriveProjectFile>? =
            throw IllegalStateException("ag koptu")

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

    @Before
    fun setUp() {
        MasterKeyManager.sessionPassword = null
        InventoryStore.setEnvRootForTests(tempFolder.newFolder("envanter"))

        mockkStatic(Log::class)
        every { Log.e(any(), any(), any()) } returns 0
        every { Log.e(any(), any()) } returns 0
        every { Log.w(any(), any(), any()) } returns 0
        every { Log.d(any(), any()) } returns 0

        val context = mockk<Context>(relaxed = true)
        every { context.filesDir } returns tempFolder.root
        repo = LabMateRepository(context)
        projectsDir = File(tempFolder.root, "projects")
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
        InventoryStore.onDegisiklik = null
        MasterKeyManager.sessionPassword = null
    }

    @Test
    fun `senkron istisna firlatirsa siniflandirilmis hata doner ve liste yine yenilenir`() {
        File(projectsDir, "LM_Project_hata.json").writeText("""{"id":"hata","ad":"Yerel Proje"}""")
        repo.setDriveProjectSyncForTest(DriveProjectSync(FirlatanDrive(), projectsDir, null, null))

        val sonuc = runBlocking { repo.driveProjeleriniSenkronize() }

        assertEquals(listOf("Senkronizasyon başarısız: IllegalStateException"), sonuc.hatalar)
        assertEquals(0, sonuc.cekilen)
        assertEquals(0, sonuc.yuklenen)
        assertEquals(0, sonuc.atlanan)
        assertTrue("istisnada da tarama yapilmali", repo.projects.value.any { it.id == "hata" })
    }

    @Test
    fun `senkron basarisizken mevcut liste silinmez`() {
        File(projectsDir, "LM_Project_kalan.json").writeText("""{"id":"kalan","ad":"Kalan Proje"}""")
        repo.setDriveProjectSyncForTest(DriveProjectSync(FirlatanDrive(), projectsDir, null, null))

        runBlocking { repo.driveProjeleriniSenkronize() }

        assertEquals(listOf("kalan"), repo.projects.value.map { it.id })
    }
}
