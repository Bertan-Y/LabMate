package com.labmate.app.logic

import com.labmate.app.data.LabMateRepository
import com.labmate.app.data.Project
import com.labmate.app.data.ProjectFile
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileResolverTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val repo: LabMateRepository = mockk()

    private fun fileFixture(
        path: String = "",
        driveId: String? = null,
        name: String = "rapor.pdf"
    ): ProjectFile = ProjectFile(
        name = name,
        type = "file",
        path = path,
        driveId = driveId,
        uploadedBy = "test",
        lastEditedBy = "test"
    )

    @Test
    fun `gecerli yerel yol hazir doner ve acilis kaydi guncellenir`() = runBlocking {
        val local = tempFolder.newFile("rapor.pdf")
        val file = fileFixture(path = local.absolutePath)

        val result = FileResolver.resolveLocal(file, Project(ad = "P"), null, repo)

        assertTrue(result is FileResolver.Result.Ready)
        assertEquals(local, (result as FileResolver.Result.Ready).file)
        assertEquals(1, file.accessCount)
        assertNotNull(file.lastOpenedAt)
    }

    @Test
    fun `gecersiz yol icin yerel onbellek adayi kullanilir`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        val cached = File(uploads, "rapor.pdf").apply { writeText("icerik") }
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val file = fileFixture(path = "C:\\Users\\Eren\\rapor.pdf")

        val result = FileResolver.resolveLocal(file, Project(ad = "P"), null, repo)

        assertTrue(result is FileResolver.Result.Ready)
        assertEquals(cached, (result as FileResolver.Result.Ready).file)
        assertEquals(1, file.accessCount)
    }

    @Test
    fun `yol yok ve driveId yoksa hata doner`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val file = fileFixture(path = "/evde/yok.txt", driveId = null)

        val result = FileResolver.resolveLocal(file, Project(ad = "P"), null, repo)

        assertTrue(result is FileResolver.Result.Failed)
        assertTrue((result as FileResolver.Result.Failed).reason.isNotEmpty())
        assertEquals(0, file.accessCount)
    }

    @Test
    fun `yol gecersiz ve drive hazirsa indirme istegi doner`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val drive: DriveManager = mockk()
        every { drive.isReady() } returns true
        val file = fileFixture(path = "", driveId = "drv-1")

        val result = FileResolver.resolveLocal(file, Project(ad = "P"), drive, repo)

        assertTrue(result is FileResolver.Result.NeedsDriveDownload)
        assertEquals("drv-1", (result as FileResolver.Result.NeedsDriveDownload).driveId)
        assertEquals("rapor.pdf", result.suggestedName)
        assertEquals(0, file.accessCount)
    }

    @Test
    fun `drive hazir degilse hata doner`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val drive: DriveManager = mockk()
        every { drive.isReady() } returns false

        val result = FileResolver.resolveLocal(fileFixture(path = "", driveId = "drv-1"), Project(ad = "P"), drive, repo)

        assertTrue(result is FileResolver.Result.Failed)
    }

    @Test
    fun `markOpened sayaci ve zaman damgasini gunceller`() {
        val file = fileFixture()
        FileResolver.markOpened(file)
        val first = file.lastOpenedAt
        FileResolver.markOpened(file)

        assertEquals(2, file.accessCount)
        assertNotNull(first)
        assertNotNull(file.lastOpenedAt)
    }

    @Test
    fun `klasor icindeki dosyanin driveIdsi eksikse drive dan bulunur ve indirme doner`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val drive: DriveManager = mockk()
        every { drive.isReady() } returns true
        coEvery { drive.findFileByName("veri.xlsx", "klasor-drv-99") } returns "dosya-drv-123"

        val folder = fileFixture(name = "Deneyler", driveId = "klasor-drv-99").copy(id = "k1", type = "folder")
        val file = fileFixture(name = "veri.xlsx", path = "/desktop/path/veri.xlsx", driveId = null).copy(id = "d1", parent = "k1")
        val project = Project(ad = "Proje 1", dosyalar = java.util.concurrent.CopyOnWriteArrayList(listOf(folder, file)))

        val result = FileResolver.resolveLocal(file, project, drive, repo)

        assertTrue(result is FileResolver.Result.NeedsDriveDownload)
        assertEquals("dosya-drv-123", (result as FileResolver.Result.NeedsDriveDownload).driveId)
        assertEquals("dosya-drv-123", file.driveId)
    }

    @Test
    fun `klasor driveIdsi eksikse klasor once cozunur sonra dosya bulunur`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val drive: DriveManager = mockk()
        every { drive.isReady() } returns true
        coEvery { drive.findFileByName("Deneyler", "proj-sfid-1") } returns "klasor-drv-77"
        coEvery { drive.findFileByName("rapor.pdf", "klasor-drv-77") } returns "dosya-drv-456"

        val folder = fileFixture(name = "Deneyler", driveId = null).copy(id = "k2", type = "folder")
        val file = fileFixture(name = "rapor.pdf", path = "C:\\Desktop\\rapor.pdf", driveId = null).copy(id = "d2", parent = "k2")
        val project = Project(ad = "Proje 2", sharedDriveFolderId = "proj-sfid-1", dosyalar = java.util.concurrent.CopyOnWriteArrayList(listOf(folder, file)))

        val result = FileResolver.resolveLocal(file, project, drive, repo)

        assertTrue(result is FileResolver.Result.NeedsDriveDownload)
        assertEquals("dosya-drv-456", (result as FileResolver.Result.NeedsDriveDownload).driveId)
        assertEquals("dosya-drv-456", file.driveId)
        assertEquals("klasor-drv-77", folder.driveId)
    }
}
