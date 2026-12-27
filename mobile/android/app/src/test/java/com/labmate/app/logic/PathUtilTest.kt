package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PathUtilTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `windows surucu mektubu ve backslash iceren yollar reddedilir`() {
        assertFalse(PathUtil.isUsableLocalPath("C:\\Users\\Eren\\x.pdf"))
        assertFalse(PathUtil.isUsableLocalPath("C:/Users/Eren/x.pdf"))
        assertFalse(PathUtil.isUsableLocalPath("a\\b.txt"))
    }

    @Test
    fun `bos veya goreli yollar reddedilir`() {
        assertFalse(PathUtil.isUsableLocalPath(null))
        assertFalse(PathUtil.isUsableLocalPath(""))
        assertFalse(PathUtil.isUsableLocalPath("../x"))
        assertFalse(PathUtil.isUsableLocalPath("rapor.pdf"))
    }

    @Test
    fun `var olmayan mutlak yol reddedilir`() {
        assertFalse(PathUtil.isUsableLocalPath("/evde/yok.txt"))
    }

    @Test
    fun `var olan mutlak dosya kabul edilir`() {
        val file = tempFolder.newFile("rapor.txt")
        assertTrue(PathUtil.isUsableLocalPath(file.absolutePath))
    }

    @Test
    fun `gecerli yerel yol localCacheTarget tarafindan dogrudan kullanilir`() {
        val file = tempFolder.newFile("rapor.txt")
        val uploads = tempFolder.newFolder("uploads")
        assertEquals(file, PathUtil.localCacheTarget(file.absolutePath, "baska.pdf", uploads))
    }

    @Test
    fun `gecersiz yol dosya adiyla uploads altina dusurulur`() {
        val uploads = tempFolder.newFolder("uploads")
        assertEquals(
            File(uploads, "rapor.pdf"),
            PathUtil.localCacheTarget("C:\\Users\\Eren\\rapor.pdf", "rapor.pdf", uploads)
        )
    }

    @Test
    fun `kirli dosya adi temizlenerek uploads altina yazilir`() {
        val uploads = tempFolder.newFolder("uploads")
        assertEquals(
            File(uploads, "isimsiz_ada"),
            PathUtil.localCacheTarget(null, "isimsiz/ada", uploads)
        )
    }

    @Test
    fun `sanitizeName masaustu _sanitize_name ile paritelidir`() {
        assertEquals("rapor.pdf", PathUtil.sanitizeName("rapor.pdf"))
        assertEquals("isimsiz", PathUtil.sanitizeName(null))
        assertEquals("isimsiz", PathUtil.sanitizeName(""))
        assertEquals("isimsiz", PathUtil.sanitizeName("   "))
        assertEquals("a_b", PathUtil.sanitizeName("a/b"))
        assertEquals("a_b", PathUtil.sanitizeName("a\\b"))
        assertEquals("a_b", PathUtil.sanitizeName("a\tb"))
        assertEquals("_ris.txt", PathUtil.sanitizeName("..ris.txt"))
        assertEquals("_", PathUtil.sanitizeName("..."))
        assertEquals("x", PathUtil.sanitizeName(".x."))
        assertEquals("a_b", PathUtil.sanitizeName("a..b"))
        assertEquals("Rapor (v2).final", PathUtil.sanitizeName("Rapor (v2).final"))
    }

    @Test
    fun `sanitizeName 240 kod noktasi limitini uygular`() {
        val truncated = PathUtil.sanitizeName("a".repeat(300))
        assertEquals(240, truncated.codePointCount(0, truncated.length))
    }
}
