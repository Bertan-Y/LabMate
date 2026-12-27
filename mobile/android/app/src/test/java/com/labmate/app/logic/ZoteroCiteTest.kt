package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoteroCiteTest {

    private val sampleItems = """
        [
          {"key":"AAAAAAA1","version":3,"data":{"itemType":"journalArticle","title":"Quantum Computing","creators":[{"firstName":"Albert","lastName":"Einstein"},{"firstName":"Niels","lastName":"Bohr"},{"name":"ISO Body"}],"date":"2024-05-01"}},
          {"key":"BBBBBBB2","data":{"itemType":"book","title":"Basics of Optics","creators":[{"lastName":"Newton"}],"date":"1998"}},
          {"key":"CCCCCCC3","data":{"itemType":"attachment","title":"scan.pdf","creators":[]}},
          {"key":"DDDDDDD4","data":{"itemType":"note","title":"hatirlatma","creators":[]}}
        ]
    """.trimIndent()

    @Test
    fun `parseItems alanlari ve citekey uretimi dogru`() {
        val items = ZoteroCite.parseItems(sampleItems)
        assertEquals(2, items.size)

        val first = items[0]
        assertEquals("einstein2024", first.citekey)
        assertEquals("Einstein, Bohr vd.", first.author)
        assertEquals("2024", first.year)
        assertEquals("Quantum Computing", first.title)
        assertEquals("AAAAAAA1", first.key)

        val second = items[1]
        assertEquals("newton1998", second.citekey)
        assertEquals("Newton", second.author)
        assertEquals("1998", second.year)
        assertEquals("Basics of Optics", second.title)
    }

    @Test
    fun `parseItems gecersiz json bos liste dondurur`() {
        assertTrue(ZoteroCite.parseItems("{invalid").isEmpty())
        assertTrue(ZoteroCite.parseItems("").isEmpty())
        assertTrue(ZoteroCite.parseItems("""{"key":"x"}""").isEmpty())
    }

    @Test
    fun `parseItems sonuc sayisini yirmi bes ile sinirlar`() {
        val payload = (1..40).joinToString(",", "[", "]") { index ->
            """{"key":"K$index","data":{"itemType":"journalArticle","title":"T$index","creators":[{"lastName":"Author$index"}],"date":"202$index"}}"""
        }
        assertEquals(ZoteroCite.MAX_ITEMS, ZoteroCite.parseItems(payload).size)
    }

    @Test
    fun `parseItems yazar yoksa varsayilan ad yazar`() {
        val payload = """[{"key":"ONLY0001","data":{"itemType":"journalArticle","title":"Basliksiz","creators":[],"date":null}}]"""
        val items = ZoteroCite.parseItems(payload)
        assertEquals(1, items.size)
        assertEquals("Bilinmeyen Yazar", items[0].author)
        assertEquals("Tarihsiz", items[0].year)
        assertEquals("zoteroonly0001", items[0].citekey)
    }

    @Test
    fun `citeCommand bicimlendirir ve bos dondurur`() {
        assertEquals("\\cite{a2020, b2021} ", ZoteroCite.citeCommand(listOf("a2020", " b2021")))
        assertEquals("", ZoteroCite.citeCommand(emptyList()))
        assertEquals("", ZoteroCite.citeCommand(listOf("", "   ")))
    }

    @Test
    fun `citeCommand guvensiz anahtarlari eleer`() {
        assertEquals("", ZoteroCite.citeCommand(listOf("kötü{key}")))
        assertEquals("\\cite{temiz} ", ZoteroCite.citeCommand(listOf("kötü{key}", "temiz", "boşluklu")))
        assertEquals("\\cite{a} ", ZoteroCite.citeCommand(listOf("a", "a")))
    }

    @Test
    fun `formatAuthors masaustu kurallarini uygular`() {
        assertEquals("Bilinmeyen Yazar", ZoteroCite.formatAuthors(emptyList()))
        assertEquals("Einstein", ZoteroCite.formatAuthors(listOf("Einstein", "")))
        assertEquals("Einstein, Bohr", ZoteroCite.formatAuthors(listOf("Einstein", "Bohr")))
        assertEquals("Einstein, Bohr vd.", ZoteroCite.formatAuthors(listOf("Einstein", "Bohr", "ISO")))
    }

    @Test
    fun `extractYear farkli tarih bicimlerini destekler`() {
        assertEquals("2024", ZoteroCite.extractYear("2024-05-01"))
        assertEquals("2024", ZoteroCite.extractYear("May 2024"))
        assertEquals("1998", ZoteroCite.extractYear("1998"))
        assertEquals("", ZoteroCite.extractYear(null))
        assertEquals("", ZoteroCite.extractYear("yil yok"))
    }

    @Test
    fun `citekeyFor tekrar eden anahtarlari ayirt eder`() {
        val taken = mutableSetOf<String>()
        assertEquals("einstein2024", ZoteroCite.citekeyFor("Einstein", "2024-01-01", "AAAAAAA1", taken))
        val second = ZoteroCite.citekeyFor("Einstein", "2024", "BBBBBBB2", taken)
        assertNotEquals("einstein2024", second)
        assertTrue(taken.contains(second))
    }

    @Test
    fun `citekeyFor eksik alanlarda yedek uretir`() {
        val taken = mutableSetOf<String>()
        assertEquals("newtonnd", ZoteroCite.citekeyFor("Newton", null, "K1", taken))
        assertEquals("zoteroabc12345", ZoteroCite.citekeyFor(null, null, "ABC12345", taken))
    }

    @Test
    fun `citekeyFor turkce karakterleri ascii slug'a cevirir`() {
        val taken = mutableSetOf<String>()
        assertEquals("zdemir2020", ZoteroCite.citekeyFor("Özdemir", "2020", "K2", taken))
    }

    @Test
    fun `normalizeQuery bosluklari tekillestirir ve sinirlandirir`() {
        assertEquals("tek satır sorgu", ZoteroCite.normalizeQuery("  tek\n  satır   sorgu  "))
        assertEquals(ZoteroCite.MAX_QUERY_CHARS, ZoteroCite.normalizeQuery("x".repeat(500)).length)
        assertEquals("", ZoteroCite.normalizeQuery("     "))
    }

    @Test
    fun `parseCollections alfabetik siralar ve gecersizleri atlar`() {
        val payload = """
            [
              {"key":"ZZZZZZ01","data":{"name":"Zeta"}},
              {"key":"AA","data":{"name":"Alpha"}},
              {"key":"bozuk anahtar","data":{"name":"Gecersiz"}},
              {"key":"CC","data":{"name":"   "}}
            ]
        """.trimIndent()
        val collections = ZoteroCite.parseCollections(payload)
        assertEquals(2, collections.size)
        assertEquals("Alpha", collections[0].name)
        assertEquals("Zeta", collections[1].name)
    }

    @Test
    fun `existingBibKeys mevcut anahtarlari toplar`() {
        val bib = """
            @article{einstein1905,
              title = {Zur Elektrodynamik bewegter Korper},
              author = {Einstein, Albert}
            }

            @book{newton1687}
        """.trimIndent()
        val keys = ZoteroCite.existingBibKeys(bib)
        assertTrue(keys.contains("einstein1905"))
        assertTrue(keys.contains("newton1687"))
        assertFalse(keys.contains("eksik"))
    }

    @Test
    fun `missingBibKeys yalnizca eksik anahtarlari dondurur`() {
        val existing = setOf("a2020")
        val missing = ZoteroCite.missingBibKeys(listOf("a2020", "b2021", "b2021"), existing)
        assertEquals(listOf("b2021"), missing)
    }

    @Test
    fun `buildBibUpdate var olani korur eksikleri ekler`() {
        val existing = "@article{a2020,\n  title = {Eski}\n}\n"
        val chosen = listOf(
            ZoteroItem("a2020", "Eski", "A", "2020", "K1"),
            ZoteroItem("b2021", "Yeni", "B", "2021", "K2")
        )
        val updated = ZoteroCite.buildBibUpdate(existing, chosen, null)
        assertTrue(updated.startsWith("@article{a2020,"))
        assertTrue(updated.contains("BibTeX Kaydı (b2021)"))
        assertEquals(1, Regex("""@article\{a2020""").findAll(updated).count())
    }

    @Test
    fun `buildBibUpdate disa aktarim varsa onu kullanir`() {
        val exported = "@article{b2021,\n  title = {Gercek}\n}\n"
        val updated = ZoteroCite.buildBibUpdate("", listOf(ZoteroItem("b2021", "Yeni", "B", "2021", "K2")), exported)
        assertTrue(updated.contains("Gercek"))
        assertFalse(updated.contains("BibTeX Kaydı"))
    }

    @Test
    fun `buildBibUpdate degisiklik yoksa ayni dondurur`() {
        val existing = "@article{a2020}\n"
        val updated = ZoteroCite.buildBibUpdate(existing, listOf(ZoteroItem("a2020", "Eski", "A", "2020", "K1")), null)
        assertEquals(existing, updated)
    }

    @Test
    fun `mergeBib bos mevcut icerikte dogrudan blok yazar`() {
        val block = "@article{k1}\n"
        assertEquals(block, ZoteroCite.mergeBib("   ", listOf(block)))
        assertEquals("@article{k0}\n\n" + block, ZoteroCite.mergeBib("@article{k0}", listOf(block)))
        assertEquals("ayni", ZoteroCite.mergeBib("ayni", emptyList()))
    }

    @Test
    fun `guvenli anahtar ve ogre anahtari dogrulamasi`() {
        assertTrue(ZoteroCite.isSafeCitekey("einstein1905"))
        assertTrue(ZoteroCite.isSafeCitekey("yazar_2020:v1.2"))
        assertFalse(ZoteroCite.isSafeCitekey("boşluklu"))
        assertFalse(ZoteroCite.isSafeCitekey("a{b}"))
        assertFalse(ZoteroCite.isSafeCitekey(""))
        assertTrue(ZoteroCite.isSafeItemKey("ABCD1234"))
        assertFalse(ZoteroCite.isSafeItemKey("AB CD"))
        assertFalse(ZoteroCite.isSafeItemKey("-ABCD"))
    }
}
