package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitLogParserTest {

    @Test
    fun `parseLog alanlari ve boru iceren mesaji dogru ayristirir`() {
        val raw = """
            a1b2c3d|2026-07-26 19:40:12 +0300|Bertan Yurteri|Otomatik Kayit (makale.tex)
            deadbee|2026-07-26 20:00:00 +0300|Arastirmaci|mesaj | boru icerabilir
        """.trimIndent()

        val commits = GitLogParser.parseLog(raw)
        assertEquals(2, commits.size)

        val first = commits[0]
        assertEquals("a1b2c3d", first.hash)
        assertEquals("2026-07-26 19:40:12", first.date)
        assertEquals("Bertan Yurteri", first.author)
        assertEquals("Otomatik Kayit (makale.tex)", first.message)

        assertEquals("mesaj | boru icerabilir", commits[1].message)
    }

    @Test
    fun `parseLog tarih alanini on dokuz karaktere kisitlar`() {
        val raw = "abc1234|2026-07-26 19:40:12.987654321 +0300|Yazar|Mesaj"
        assertEquals("2026-07-26 19:40:12", GitLogParser.parseLog(raw).single().date)
    }

    @Test
    fun `parseLog gecersiz hash ve kirik satirlari atlar`() {
        val raw = """
            xyz1|2026-07-26 19:40:12 +0300|Yazar|Gecersiz hash
            bozuk-satir
            abcdef0123456789|2026-07-26 19:41:12 +0300|Yazar|Gecerli
            ce63143|2026-07-26 19:42:12 +0300|Yazar|Cok uzun hash
        """.trimIndent()
        val commits = GitLogParser.parseLog(raw)
        assertEquals(2, commits.size)
        assertEquals("abcdef0123456789", commits[0].hash)
        assertEquals("ce63143", commits[1].hash)
    }

    @Test
    fun `parseLog bos girdide bos liste dondurur`() {
        assertTrue(GitLogParser.parseLog("").isEmpty())
        assertTrue(GitLogParser.parseLog("\n").isEmpty())
    }

    @Test
    fun `parseLog cok fazla satiri kirpar`() {
        val raw = (1..GitLogParser.MAX_LOG_LINES + 50).joinToString("\n") { index ->
            "%07x|2026-07-26 19:40:12 +0300|Yazar|Mesaj $index".format(index)
        }
        assertTrue(GitLogParser.parseLog(raw).size <= GitLogParser.MAX_LOG_LINES)
    }

    @Test
    fun `diffLines tur etiketlerini dogru atar`() {
        val diff = """
            diff --git a/makale.tex b/makale.tex
            index 1234567..abcdefg 100644
            --- a/makale.tex
            +++ b/makale.tex
            @@ -1,3 +1,4 @@
             ortak satir
            -eski satir
            +yeni satir
        """.trimIndent()

        val rows = GitLogParser.diffLines(diff)
        assertEquals(
            listOf(
                DiffLineKind.CONTEXT,
                DiffLineKind.CONTEXT,
                DiffLineKind.FILE,
                DiffLineKind.FILE,
                DiffLineKind.HUNK,
                DiffLineKind.CONTEXT,
                DiffLineKind.REMOVED,
                DiffLineKind.ADDED
            ),
            rows.map { it.kind }
        )
        // `DiffLine.text` git çıktısındaki işareti korur; renklendirme UI'da yapılır.
        assertEquals("-eski satir", rows[6].text)
        assertEquals("+yeni satir", rows[7].text)
    }

    @Test
    fun `diffLines bos diff ve isaretsiz satirlar`() {
        assertTrue(GitLogParser.diffLines("").isEmpty())
        val rows = GitLogParser.diffLines("sadece metin")
        assertEquals(1, rows.size)
        assertEquals(DiffLineKind.CONTEXT, rows[0].kind)
    }

    @Test
    fun `numberedLines sirali numaralandirir`() {
        assertEquals(listOf(1 to "a", 2 to "b"), GitLogParser.numberedLines("a\nb"))
        assertTrue(GitLogParser.numberedLines("").isEmpty())
    }

    @Test
    fun `isSafeHash araligi dogrular`() {
        assertTrue(GitLogParser.isSafeHash("abc123"))
        assertTrue(GitLogParser.isSafeHash("ABCDEF0123456789"))
        assertFalse(GitLogParser.isSafeHash("abc"))
        assertFalse(GitLogParser.isSafeHash("g1234"))
        assertFalse(GitLogParser.isSafeHash("abcdef1234567890abcdef1234567890abcdef12345"))
        assertFalse(GitLogParser.isSafeHash(""))
        assertFalse(GitLogParser.isSafeHash("abc def"))
    }

    @Test
    fun `isSafeHash bolu isareti ve satir sonu icermez`() {
        assertFalse(GitLogParser.isSafeHash("abc/def"))
        assertFalse(GitLogParser.isSafeHash("abc\ndef"))
        assertFalse(GitLogParser.isSafeHash("-abc1"))
        assertFalse(GitLogParser.isSafeHash("abc1..def2"))
    }
}
