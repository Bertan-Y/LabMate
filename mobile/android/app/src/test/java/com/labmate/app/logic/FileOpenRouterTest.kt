package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dosya acma yonlendirici: uzantidan ekran hedefi ve MIME tipi kararlari.
 * Yanlis karar kullaniciyi yanlis editore (veya aciciya) goturur.
 */
class FileOpenRouterTest {

    // ── targetFor ───────────────────────────────────────────────────────────

    @Test
    fun `tex dosyalari latex editorune yonlenir`() {
        assertEquals(OpenTarget.LATEX_EDITOR, FileOpenRouter.targetFor("deneme.tex"))
        assertEquals(OpenTarget.LATEX_EDITOR, FileOpenRouter.targetFor("/storage/emulated/0/A/bosaltim.tex"))
    }

    @Test
    fun `metin uzantilari text editorune yonlenir`() {
        val beklendi = mapOf(
            "not.md" to OpenTarget.TEXT_EDITOR,
            "veri.txt" to OpenTarget.TEXT_EDITOR,
            "tablo.csv" to OpenTarget.TEXT_EDITOR,
            "tablo.tsv" to OpenTarget.TEXT_EDITOR,
            "proje.json" to OpenTarget.TEXT_EDITOR,
            "ayar.xml" to OpenTarget.TEXT_EDITOR,
            "log.dat" to OpenTarget.TEXT_EDITOR,
            "calisma.log" to OpenTarget.TEXT_EDITOR,
            "kaynaklar.bib" to OpenTarget.TEXT_EDITOR,
            "script.py" to OpenTarget.TEXT_EDITOR,
            "ci.yml" to OpenTarget.TEXT_EDITOR,
            "kurulum.yaml" to OpenTarget.TEXT_EDITOR,
            "readme.rst" to OpenTarget.TEXT_EDITOR,
            "app.ini" to OpenTarget.TEXT_EDITOR,
            "app.cfg" to OpenTarget.TEXT_EDITOR,
            "plaka.plate" to OpenTarget.TEXT_EDITOR
        )
        for ((dosya, hedef) in beklendi) {
            assertEquals("$dosya icin hedef", hedef, FileOpenRouter.targetFor(dosya))
        }
    }

    @Test
    fun `hesap tablosu ve belge uzantilari kendi editorlerine gider`() {
        assertEquals(OpenTarget.SPREADSHEET, FileOpenRouter.targetFor("sonuc.xls"))
        assertEquals(OpenTarget.SPREADSHEET, FileOpenRouter.targetFor("sonuc.xlsx"))
        assertEquals(OpenTarget.SPREADSHEET, FileOpenRouter.targetFor("sonuc.ods"))
        assertEquals(OpenTarget.RICH_TEXT, FileOpenRouter.targetFor("rapor.doc"))
        assertEquals(OpenTarget.RICH_TEXT, FileOpenRouter.targetFor("rapor.docx"))
        assertEquals(OpenTarget.RICH_TEXT, FileOpenRouter.targetFor("rapor.odt"))
    }

    @Test
    fun `gorsel pdf ve sunum uzantilari dogru hedefe gider`() {
        assertEquals(OpenTarget.IMAGE, FileOpenRouter.targetFor("mikroskop.png"))
        assertEquals(OpenTarget.IMAGE, FileOpenRouter.targetFor("mikroskop.jpg"))
        assertEquals(OpenTarget.IMAGE, FileOpenRouter.targetFor("mikroskop.jpeg"))
        assertEquals(OpenTarget.IMAGE, FileOpenRouter.targetFor("mikroskop.webp"))
        assertEquals(OpenTarget.IMAGE, FileOpenRouter.targetFor("mikroskop.tiff"))
        assertEquals(OpenTarget.PDF, FileOpenRouter.targetFor("protokol.pdf"))
        assertEquals(OpenTarget.OFFICE, FileOpenRouter.targetFor("sunum.pptx"))
        assertEquals(OpenTarget.OFFICE, FileOpenRouter.targetFor("sunum.odp"))
        assertEquals(OpenTarget.OFFICE, FileOpenRouter.targetFor("sunum.ppsx"))
    }

    @Test
    fun `bilinmeyen uzanti ve uzantisiz ad dis uygulamaya gider`() {
        assertEquals(OpenTarget.EXTERNAL, FileOpenRouter.targetFor("kurator.exe"))
        assertEquals(OpenTarget.EXTERNAL, FileOpenRouter.targetFor("yedek.zip"))
        assertEquals(OpenTarget.EXTERNAL, FileOpenRouter.targetFor("README"))
        assertEquals(OpenTarget.EXTERNAL, FileOpenRouter.targetFor(".gitignore"))
        assertEquals(OpenTarget.EXTERNAL, FileOpenRouter.targetFor(""))
    }

    @Test
    fun `uzanti buyuk harfe duyarlidir ve kucuk harfe indirgenir`() {
        assertEquals(OpenTarget.PDF, FileOpenRouter.targetFor("RAPOR.PDF"))
        assertEquals(OpenTarget.LATEX_EDITOR, FileOpenRouter.targetFor("Deneme.TEX"))
        assertEquals(OpenTarget.TEXT_EDITOR, FileOpenRouter.targetFor("NOT.MD"))
        assertEquals(OpenTarget.EXTERNAL, FileOpenRouter.targetFor("KURATOR.EXE"))
    }

    @Test
    fun `yol on eki olan dosya adinda son uzanti esas alinir`() {
        assertEquals(OpenTarget.LATEX_EDITOR, FileOpenRouter.targetFor("C:\\Users\\Eren\\deneme.tex"))
        assertEquals(OpenTarget.TEXT_EDITOR, FileOpenRouter.targetFor("/k/asla/var.olmayan.uzanti.md"))
        // iki nokta icermeyen uzanti gecersiz sayilmaz: son nokta sonrasi
        assertEquals(OpenTarget.EXTERNAL, FileOpenRouter.targetFor("v1.2.3"))
    }

    // ── mimeTypeFor ─────────────────────────────────────────────────────────

    @Test
    fun `gorsel ve pdf mime tipleri dogrudur`() {
        assertEquals("application/pdf", FileOpenRouter.mimeTypeFor("protokol.pdf"))
        assertEquals("image/png", FileOpenRouter.mimeTypeFor("sekil.png"))
        assertEquals("image/jpeg", FileOpenRouter.mimeTypeFor("foto.jpeg"))
        assertEquals("image/tiff", FileOpenRouter.mimeTypeFor("tarayici.tif"))
        assertEquals("image/webp", FileOpenRouter.mimeTypeFor("sekil.WEBP"))
    }

    @Test
    fun `metin tabanli uzantilarin mime tipleri paritelidir`() {
        assertEquals("text/plain", FileOpenRouter.mimeTypeFor("not.txt"))
        assertEquals("text/markdown", FileOpenRouter.mimeTypeFor("not.md"))
        assertEquals("text/csv", FileOpenRouter.mimeTypeFor("olcu.csv"))
        assertEquals("text/tab-separated-values", FileOpenRouter.mimeTypeFor("olcu.tsv"))
        assertEquals("application/json", FileOpenRouter.mimeTypeFor("plaka.plate"))
        assertEquals("application/json", FileOpenRouter.mimeTypeFor("veri.json"))
        assertEquals("text/xml", FileOpenRouter.mimeTypeFor("ayar.xml"))
        assertEquals("text/yaml", FileOpenRouter.mimeTypeFor("ci.yml"))
        assertEquals("application/x-tex", FileOpenRouter.mimeTypeFor("deneme.tex"))
        assertEquals("text/plain", FileOpenRouter.mimeTypeFor("kaynaklar.bib"))
    }

    @Test
    fun `ofis mime tipleri pazari ve openxml ayrımını korur`() {
        assertEquals("application/vnd.ms-excel", FileOpenRouter.mimeTypeFor("eski.xls"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            FileOpenRouter.mimeTypeFor("yeni.xlsx")
        )
        assertEquals("application/vnd.oasis.opendocument.spreadsheet", FileOpenRouter.mimeTypeFor("plaka.ods"))
        assertEquals("application/msword", FileOpenRouter.mimeTypeFor("eski.doc"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            FileOpenRouter.mimeTypeFor("yeni.docx")
        )
        assertEquals("application/vnd.ms-powerpoint", FileOpenRouter.mimeTypeFor("eski.ppt"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            FileOpenRouter.mimeTypeFor("yeni.pptx")
        )
    }

    @Test
    fun `bilinmeyen uzanti joker mime dondurur`() {
        assertEquals("*/*", FileOpenRouter.mimeTypeFor("kurator.exe"))
        assertEquals("*/*", FileOpenRouter.mimeTypeFor("yedek.zip"))
        assertEquals("*/*", FileOpenRouter.mimeTypeFor("README"))
    }

    @Test
    fun `mime karari ile hedef karari ayni uzanti kumelerine dayanir`() {
        // hedef TEXT_EDITOR ise mime asla joker olmamali (uygulama ici acilis)
        val textExt = listOf("md", "txt", "csv", "tsv", "json", "xml", "dat", "log", "bib", "py", "yml", "yaml", "rst", "ini", "cfg", "plate")
        for (ext in textExt) {
            val dosya = "ornek.$ext"
            assertEquals("$dosya hedefi", OpenTarget.TEXT_EDITOR, FileOpenRouter.targetFor(dosya))
            assertTrue("$dosya mime joker olamaz", FileOpenRouter.mimeTypeFor(dosya) != "*/*")
        }
    }
}
