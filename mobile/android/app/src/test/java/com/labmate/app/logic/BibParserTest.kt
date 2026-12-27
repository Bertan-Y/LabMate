package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * `BibParser.parse` BibTeX ayristirma kilidi — Zotero disa aktarimindan
 * gelen .bib dosyalari uzerinde alinti uretiminin girdisini dogrular.
 */
class BibParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val tekEntry = """
        @article{ozturk2020,
          author = {Öztürk, Eren},
          title = {PCR Optimizasyonu},
          journal = {J. Lab. Sci.},
          year = 2020
        }
    """.trimIndent()

    private val ikiEntry = """
        @article{ozturk2020,
          author = {Öztürk, Eren and Yılmaz, Ayşe},
          title = {PCR Optimizasyonu},
          journal = {J. Lab. Sci.},
          year = 2020
        }
        @inproceedings{demo2021,
          author = "Kaya, Ali",
          title = {Deneme {Çok} Özel},
          booktitle = {Proc. Conf.},
          year = {2021}
        }
    """.trimIndent()

    // ── parse ────────────────────────────────────────────────────────────────

    @Test
    fun `tek entry alanlarini ve turunu dogru cikarir`() {
        val entries = BibParser.parse(tekEntry)

        assertEquals(1, entries.size)
        val e = entries[0]
        assertEquals("ozturk2020", e.key)
        assertEquals("article", e.type)
        assertEquals("Öztürk, Eren", e.author)
        assertEquals("PCR Optimizasyonu", e.title)
        assertEquals("J. Lab. Sci.", e.journal)
        assertEquals("2020", e.year)
        assertNull(e.booktitle)
    }

    @Test
    fun `suzulmus ve tirnakli degerler ayristirilir`() {
        val entries = BibParser.parse(ikiEntry)

        assertEquals(2, entries.size)
        assertEquals("Öztürk, Eren and Yılmaz, Ayşe", entries[0].author)
        // tirsnakli deger: tirsnaklar cikarilir, icindeki virgul ayirici sayilmaz
        assertEquals("Kaya, Ali", entries[1].author)
        assertEquals("Proc. Conf.", entries[1].booktitle)
        assertEquals("2021", entries[1].year)
        assertNull(entries[1].journal)
    }

    @Test
    fun `ic ice suslu parantezli deger butunluk korunur`() {
        val entries = BibParser.parse(ikiEntry)

        // "Deneme {Çok} Özel" — icteki parantezler degerin parcasi olarak kalir
        assertEquals("Deneme {Çok} Özel", entries[1].title)
    }

    @Test
    fun `eksik alanlar varsayilan degerlerle dolar`() {
        val entries = BibParser.parse("@misc{yalin}")

        assertEquals(1, entries.size)
        val e = entries[0]
        assertEquals("yalin", e.key)
        assertEquals("misc", e.type)
        assertEquals("Bilinmeyen Yazar", e.author)
        assertEquals("Bilinmeyen Yıl", e.year)
        assertEquals("Başlıksız", e.title)
        assertNull(e.journal)
        assertNull(e.booktitle)
    }

    @Test
    fun `buyuk harfli alan adi kucuk harfe indirgenir`() {
        val entries = BibParser.parse(
            """
            @article{buyukAlan,
              AUTHOR = {Doe, Jane},
              TITLE = {Büyük Harf Başlık},
              YEAR = {2019}
            }
            """.trimIndent()
        )

        assertEquals(1, entries.size)
        assertEquals("Doe, Jane", entries[0].author)
        assertEquals("Büyük Harf Başlık", entries[0].title)
        assertEquals("2019", entries[0].year)
    }

    @Test
    fun `birden fazla entry sirasi ve anahtarlari korunur`() {
        val entries = BibParser.parse(ikiEntry)

        assertEquals(listOf("ozturk2020", "demo2021"), entries.map { it.key })
        assertEquals(listOf("article", "inproceedings"), entries.map { it.type })
    }

    @Test
    fun `at isareti olmayan icerik bos liste dondurur`() {
        assertTrue(BibParser.parse("alinti metni @icinde ama entry degil").isEmpty())
        assertTrue(BibParser.parse("").isEmpty())
        assertTrue(BibParser.parse("   \n\t").isEmpty())
    }

    @Test
    fun `boslukla ayrilmis type girdisi atlanir ve dongu sikismaz`() {
        // "@ article{...}" gecersiz BibTeX: type okunamaz, entry üretilmez
        assertTrue(BibParser.parse("@ article{a, title = {x}}").isEmpty())
        // gecersiz giristen sonra gelen gecerli entry yine islenir
        val entries = BibParser.parse("@ article{a, title = {x}} @article{gecerli, title = {Y}}")
        assertEquals(1, entries.size)
        assertEquals("gecerli", entries[0].key)
    }

    @Test
    fun `acilmamis suslu parantezli icerik sonsuz donguye girmez`() {
        val entries = BibParser.parse("@article{kirik, title = {acik baslik")
        // kirik entry: alan degeri icindeki kapanmayan parantez yutulur
        assertEquals(1, entries.size)
        assertEquals("kirik", entries[0].key)
    }

    // ── parseFile ───────────────────────────────────────────────────────────

    @Test
    fun `parseFile yalnizca var olan bib dosyalarini okur`() {
        val bib = tempFolder.newFile("kaynaklar.bib")
        bib.writeText(tekEntry)
        val txt = tempFolder.newFile("not.txt")
        txt.writeText(tekEntry)
        val olmayan = File(tempFolder.root, "yok.bib")

        assertEquals(1, BibParser.parseFile(bib).size)
        assertTrue(BibParser.parseFile(txt).isEmpty())
        assertTrue(BibParser.parseFile(olmayan).isEmpty())
    }

    @Test
    fun `parseFile uzanti buyuk harf kucuk harfe duyarlidir`() {
        val bib = tempFolder.newFile("KAYNAKLAR.BIB")
        bib.writeText(tekEntry)

        assertEquals(1, BibParser.parseFile(bib).size)
    }
}
