package com.labmate.app.logic

import com.labmate.app.data.LabMateRepository
import com.labmate.app.data.Project
import com.labmate.app.data.ProjectFile
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * `FileResolver.resolveLocal` yol guvenligi: kullanici/kaynak yolu ne olursa
 * olsun dosya yalnizca uygulamanin proje onbellek dizininden gelir.
 */
class FileResolverSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val repo: LabMateRepository = mockk()
    private val project = Project(ad = "Parite")

    private fun fileFixture(path: String, driveId: String? = null, name: String = "rapor.pdf") =
        ProjectFile(
            name = name,
            type = "file",
            path = path,
            driveId = driveId,
            uploadedBy = "test",
            lastEditedBy = "test"
        )

    @Test
    fun `traversal yolu onbellege duser ve disari cikamaz`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val yerel = File(uploads, "gizli.txt").apply { writeText("sadece onbellekte") }

        val result = FileResolver.resolveLocal(
            fileFixture(path = "/kaynak/../../gizli.txt", name = "gizli.txt"),
            project,
            null,
            repo
        )

        assertTrue(result is FileResolver.Result.Ready)
        val dosya = (result as FileResolver.Result.Ready).file
        assertEquals(yerel, dosya)
        assertEquals(uploads, dosya.parentFile)
    }

    @Test
    fun `content uri diskte okunamaz drive a duser`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads

        val sonucDriveYok = FileResolver.resolveLocal(
            fileFixture(path = "content://com.labmate.app.provider/rapor.pdf"),
            project,
            null,
            repo
        )
        assertTrue(sonucDriveYok is FileResolver.Result.Failed)
        assertFalse(File(uploads, "rapor.pdf").exists())

        val drive: DriveManager = mockk()
        every { drive.isReady() } returns true
        val sonucDriveVar = FileResolver.resolveLocal(
            fileFixture(path = "content://com.labmate.app.provider/rapor.pdf", driveId = "drv-9"),
            project,
            drive,
            repo
        )
        assertTrue(sonucDriveVar is FileResolver.Result.NeedsDriveDownload)
        assertEquals("drv-9", (sonucDriveVar as FileResolver.Result.NeedsDriveDownload).driveId)
    }

    @Test
    fun `nul karakteri iceren yol onbellek adi temizlenmis olarak aranir`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val yerel = File(uploads, "rapor_.pdf").apply { writeText("temiz ad") }

        val result = FileResolver.resolveLocal(
            fileFixture(path = "/kaynak/rapor\u0000.pdf", name = "rapor.pdf"),
            project,
            null,
            repo
        )

        assertTrue(result is FileResolver.Result.Ready)
        assertEquals(yerel, (result as FileResolver.Result.Ready).file)
        assertFalse(result.file.name.contains('\u0000'))
    }

    @Test
    fun `mutlak yol klasor gosteriyorsa dosya sayilmaz`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val klasor = tempFolder.newFolder("kaynaklar")

        val result = FileResolver.resolveLocal(
            fileFixture(path = klasor.absolutePath),
            project,
            null,
            repo
        )

        // klasor dosya degildir -> adaya duser, aday da yok ve driveId yok -> hata
        assertTrue(result is FileResolver.Result.Failed)
        val gerekce = (result as FileResolver.Result.Failed).reason
        assertTrue("Gerekce aciklayici olmali: $gerekce", gerekce.contains("Dosya yolu geçersiz"))
    }

    @Test
    fun `http semali yol drive disinda kesinlikle kabul edilmez`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads

        val result = FileResolver.resolveLocal(
            fileFixture(path = "https://ornek.com/rapor.pdf", driveId = null),
            project,
            null,
            repo
        )

        assertTrue(result is FileResolver.Result.Failed)
        assertFalse(File(uploads, "rapor.pdf").exists())
    }

    @Test
    fun `gecerli yerel dosya drive dan once tercih edilir`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val yerel = tempFolder.newFile("yerel-rapor.pdf")
        File(uploads, "yerel-rapor.pdf").writeText("onbellek kopyasi")
        val drive: DriveManager = mockk()

        val result = FileResolver.resolveLocal(
            fileFixture(path = yerel.absolutePath, name = "yerel-rapor.pdf", driveId = "drv-1"),
            project,
            drive,
            repo
        )

        assertTrue(result is FileResolver.Result.Ready)
        assertEquals(yerel, (result as FileResolver.Result.Ready).file)
        // yerel dosya hazirdir: Drive hic sorgulanmamalidir
        verify(exactly = 0) { drive.isReady() }
    }

    @Test
    fun `basarisiz cozumde acilis sayaci artmaz`() = runBlocking {
        val uploads = tempFolder.newFolder("uploads")
        every { repo.getProjectFilesDirectory(any()) } returns uploads
        val file = fileFixture(path = "file:///storage/emulated/0/rapor.pdf")

        val result = FileResolver.resolveLocal(file, project, null, repo)

        assertTrue(result is FileResolver.Result.Failed)
        assertEquals(0, file.accessCount)
    }
}
