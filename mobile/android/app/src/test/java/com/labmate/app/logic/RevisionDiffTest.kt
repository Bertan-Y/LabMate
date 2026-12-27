package com.labmate.app.logic

import com.labmate.app.logic.RevisionDiff.RowType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RevisionDiffTest {

    @Test
    fun `ayni metinlerde tum satirlar same olur`() {
        val rows = RevisionDiff.sideBySide("a\nb", "a\nb")
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.type == RowType.SAME && it.left == it.right })
    }

    @Test
    fun `sadece eklenen satir ad olarak isaretlenir`() {
        val rows = RevisionDiff.sideBySide("a\nb", "a\nX\nb")
        assertEquals(3, rows.size)
        assertEquals("a", rows[0].left)
        assertEquals("b", rows.last().left)
        val added = rows.single { it.type == RowType.ADDED }
        assertNull(added.left)
        assertEquals("X", added.right)
    }

    @Test
    fun `sadece silinen satir removed olarak isaretlenir`() {
        val rows = RevisionDiff.sideBySide("a\nX\nb", "a\nb")
        assertEquals(3, rows.size)
        assertEquals("a", rows.first().left)
        assertEquals("b", rows.last().left)
        val removed = rows.single { it.type == RowType.REMOVED }
        assertEquals("X", removed.left)
        assertNull(removed.right)
    }

    @Test
    fun `degisen satir eslesir ve yan yana gelir`() {
        val rows = RevisionDiff.sideBySide("a\nold\nb", "a\nnew\nb")
        assertTrue(rows.size in 3..4)
        assertEquals("a", rows.first().left)
        assertEquals("a", rows.first().right)
        assertEquals("b", rows.last().left)
        assertEquals("b", rows.last().right)

        val middle = rows.subList(1, rows.size - 1)
        assertEquals("old", middle.mapNotNull { it.left }.joinToString())
        assertEquals("new", middle.mapNotNull { it.right }.joinToString())
    }

    @Test
    fun `bos eski metin yeni satirlari isaretler`() {
        val rows = RevisionDiff.sideBySide("", "a")
        assertEquals(1, rows.size)
        assertEquals(RowType.CHANGED, rows[0].type)
        assertEquals("a", rows[0].right)
    }

    @Test
    fun `ucan satir artimda ad olarak gorunur`() {
        val old = (1..500).joinToString("\n") { "L$it" }
        val rows = RevisionDiff.sideBySide(old, "$old\nextra")
        assertTrue(rows.size <= RevisionDiff.MAX_ROWS)
        assertTrue(rows.any { it.type == RowType.ADDED && it.right == "extra" })
        assertEquals("L500", rows.last { it.left != null }.left)
    }

    @Test
    fun `asiri uzun giris satir sinirina tabidir`() {
        val old = (1..RevisionDiff.MAX_LINES + 200).joinToString("\n") { "L$it" }
        val rows = RevisionDiff.sideBySide(old, old)
        assertTrue(rows.isNotEmpty())
        assertEquals(RevisionDiff.MAX_LINES, rows.size)
    }

    @Test
    fun `birkac satirlik gercekce fark`() {
        val old = """
            \documentclass{article}
            \begin{document}
            Merhaba dunya.
            \end{document}
        """.trimIndent()
        val new = """
            \documentclass{article}
            \begin{document}
            Merhaba LabMate.
            \end{document}
        """.trimIndent()
        val rows = RevisionDiff.sideBySide(old, new)
        assertEquals(4, rows.size)
        assertEquals(RowType.CHANGED, rows[2].type)
        assertEquals("Merhaba dunya.", rows[2].left)
        assertEquals("Merhaba LabMate.", rows[2].right)
    }
}
