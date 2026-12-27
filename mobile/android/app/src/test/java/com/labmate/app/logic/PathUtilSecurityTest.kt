package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/**
 * Yol guvenligi sinirlari — `PathUtil.isUsableLocalPath` / `localCacheTarget`.
 *
 * Kural: diske **yalnizca** uygulamanin kendi onbellek dizinine yazilir;
 * kullanici/kaynak dosyadan gelen yollar (`../`, URI semalari, NUL) asla
 * dogrudan kabul edilmez.
 */
class PathUtilSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ── isUsableLocalPath: sema ve kacis saldirilari ───────────────────────

    @Test
    fun `nul karakteri iceren yol reddedilir`() {
        assertFalse(PathUtil.isUsableLocalPath("/storage/emulated/0/rapor\u0000.pdf"))
        assertFalse(PathUtil.isUsableLocalPath("/rapor\u0000.txt"))
    }

    @Test
    fun `content ve file uri semalari reddedilir`() {
        assertFalse(PathUtil.isUsableLocalPath("content://com.labmate.app.provider/documents/rapor.pdf"))
        assertFalse(PathUtil.isUsableLocalPath("file:///storage/emulated/0/rapor.pdf"))
        assertFalse(PathUtil.isUsableLocalPath("file:/storage/emulated/0/rapor.pdf"))
    }

    @Test
    fun `http ve diger uzak semalar reddedilir`() {
        assertFalse(PathUtil.isUsableLocalPath("https://ornek.com/rapor.pdf"))
        assertFalse(PathUtil.isUsableLocalPath("ftp://sunucu/rapor.pdf"))
        assertFalse(PathUtil.isUsableLocalPath("android.resource://com.labmate.app/d/raw/x"))
    }

    @Test
    fun `nokta nokta ile klasorden cikis denemesi kabul edilmez`() {
        // mutlak gorunse bile .. icerir ve gercek bir dosya degildir
        assertFalse(PathUtil.isUsableLocalPath("/../etc/passwd"))
        assertFalse(PathUtil.isUsableLocalPath("/storage/../etc/passwd"))
        assertFalse(PathUtil.isUsableLocalPath("//rapor.pdf"))
    }

    @Test
    fun `mutlak yol klasor ise dosya sayilmaz`() {
        val klasor = tempFolder.newFolder("kaynaklar")
        assertFalse(PathUtil.isUsableLocalPath(klasor.absolutePath))
    }

    @Test
    fun `yildiz ve ornek kalip yollari reddedilir`() {
        assertFalse(PathUtil.isUsableLocalPath("/*.pdf"))
        assertFalse(PathUtil.isUsableLocalPath("/storage/emulated/0/*.pdf"))
    }

    @Test
    fun `cizgi ile baslayan goreli ad localCacheTarget ta onbellege yazilir`() {
        val uploads = tempFolder.newFolder("uploads")
        val hedef = PathUtil.localCacheTarget("-rf", "-rf", uploads)

        assertEquals(File(uploads, "-rf"), hedef)
        assertTrue(hedef.parentFile == uploads)
    }

    // ── Sembolik link ───────────────────────────────────────────────────────

    @Test
    fun `gecerli sembolik link hedefi varsa kabul edilir`() {
        val hedef = tempFolder.newFile("gercek.txt")
        val link = File(tempFolder.root, "link.txt")
        try {
            Files.createSymbolicLink(link.toPath(), hedef.toPath())
        } catch (e: UnsupportedOperationException) {
            assumeTrue("Dosya sistemi sembolik link desteklemiyor", false)
        } catch (e: Exception) {
            assumeTrue("Sembolik link olusturulamadi: ${e.message}", false)
        }

        assertTrue(PathUtil.isUsableLocalPath(link.absolutePath))
    }

    @Test
    fun `kirik sembolik link reddedilir`() {
        val link = File(tempFolder.root, "kirik-link.txt")
        try {
            Files.createSymbolicLink(link.toPath(), File(tempFolder.root, "olmayan-hedef.txt").toPath())
        } catch (e: UnsupportedOperationException) {
            assumeTrue("Dosya sistemi sembolik link desteklemiyor", false)
        } catch (e: Exception) {
            assumeTrue("Sembolik link olusturulamadi: ${e.message}", false)
        }

        assertFalse(PathUtil.isUsableLocalPath(link.absolutePath))
    }

    // ── sanitizeName: kacis karakterleri ────────────────────────────────────

    @Test
    fun `nul ve satir sonu karakterleri alt cizgi ile degistirilir`() {
        assertEquals("a_b", PathUtil.sanitizeName("a\u0000b"))
        assertEquals("a_b", PathUtil.sanitizeName("a\rb"))
        assertEquals("a_b", PathUtil.sanitizeName("a\nb"))
        assertEquals("a_b_c", PathUtil.sanitizeName("a\u0000b\nc"))
    }

    @Test
    fun `traversal belirtecleri alt cizgiye indirgenir`() {
        // hem "/" hem ".." hem "\" ayraclari NAME_UNSAFE ile "_" olur
        assertEquals("__ris", PathUtil.sanitizeName("../ris"))
        // "/" + ".." + "/" -> uc ayrac da "_" (tek turda temizlenir)
        assertEquals("a___b", PathUtil.sanitizeName("a/../b"))
        assertEquals("a___b", PathUtil.sanitizeName("a/..\\b"))
        // tam yol verilse bile ayraclar dosya adina sismaz; uctaki nokta trim edilir
        assertEquals("_k_rapor_", PathUtil.sanitizeName("/k/rapor..."))
    }

    @Test
    fun `nokta ve nokta nokta tek basina anlamsiz ada iner`() {
        assertEquals("isimsiz", PathUtil.sanitizeName("."))
        assertEquals("_", PathUtil.sanitizeName(".."))
        assertEquals("x", PathUtil.sanitizeName(".x"))
    }

    // ── localCacheTarget: traversal yukselme engeli ─────────────────────────

    @Test
    fun `traversal iceren yol onbellek dizini disina cikamaz`() {
        val uploads = tempFolder.newFolder("uploads")
        val hedef = PathUtil.localCacheTarget("/kaynak/../../gizli.txt", "gizli.txt", uploads)

        assertEquals(uploads, hedef.parentFile)
        assertEquals("gizli.txt", hedef.name)
    }

    @Test
    fun `uri semali yol dosya adiyla onbellege dusurulur`() {
        val uploads = tempFolder.newFolder("uploads")
        val hedef = PathUtil.localCacheTarget(
            "content://com.labmate.app.provider/rapor.pdf",
            null,
            uploads
        )

        assertEquals(File(uploads, "rapor.pdf"), hedef)
    }

    @Test
    fun `nul iceren dosya adi temizlenmeden diske yazilmaz`() {
        val uploads = tempFolder.newFolder("uploads")
        val hedef = PathUtil.localCacheTarget(null, "rapor\u0000.pdf", uploads)

        assertEquals(File(uploads, "rapor_.pdf"), hedef)
        assertFalse(hedef.name.contains('\u0000'))
    }

    @Test
    fun `bos adlar guvenli varsayilan alt isimlere iner`() {
        val uploads = tempFolder.newFolder("uploads")

        // path null iken name de yoksa kod "dosya" varsayilanini kullanir
        assertEquals(File(uploads, "dosya"), PathUtil.localCacheTarget(null, null, uploads))
        // bos string null degildir: sanitizeName("") -> "isimsiz"
        assertEquals(File(uploads, "isimsiz"), PathUtil.localCacheTarget("", "", uploads))
        // "..." -> ".." eslesir ve "_" olur; trim noktayi siler, "_" kalir
        assertEquals(File(uploads, "rapor_"), PathUtil.localCacheTarget("/k/rapor...", null, uploads))    }
}
