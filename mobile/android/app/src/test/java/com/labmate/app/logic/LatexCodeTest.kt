package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `LatexCode` mantık testleri — masaüstü kaynaklarıyla birebir parite:
 * `latex_editor.py:99-113`, `table_importer.py:158-210`,
 * `latex/editor.html:1849-1862 / 3650-3673`.
 */
class LatexCodeTest {

    /* ----------------------------- Matris ----------------------------- */

    @Test
    fun `matrixLatex 3x3 bmatrix masaustu ile birebir`() {
        val expected = """
\begin{bmatrix}
  a_{1,1} & a_{1,2} & a_{1,3} \\
  a_{2,1} & a_{2,2} & a_{2,3} \\
  a_{3,1} & a_{3,2} & a_{3,3}
\end{bmatrix}
        """.trimIndent()
        assertEquals(expected, matrixLatex(3, 3, "bmatrix"))
    }

    @Test
    fun `matrixLatex 2x4 pmatrix satir sonlari dogru`() {
        val expected = """
\begin{pmatrix}
  a_{1,1} & a_{1,2} & a_{1,3} & a_{1,4} \\
  a_{2,1} & a_{2,2} & a_{2,3} & a_{2,4}
\end{pmatrix}
        """.trimIndent()
        assertEquals(expected, matrixLatex(2, 4, "pmatrix"))
    }

    @Test
    fun `matrixLatex tek satirda artis eksi yok`() {
        val expected = """
\begin{matrix}
  a_{1,1}
\end{matrix}
        """.trimIndent()
        assertEquals(expected, matrixLatex(1, 1, "matrix"))
    }

    @Test
    fun `matrixLatex QSpinBox araligini 1-10 ile sinirlar`() {
        assertEquals(10, matrixLatex(11, 15, "bmatrix").lines().count { it.trim().startsWith("a_{") })
        assertEquals(1, matrixLatex(0, 0, "vmatrix").lines().count { it.trim().startsWith("a_{") })
    }

    @Test
    fun `matrixLatex gecersiz tipi bmatrix'e dusurur`() {
        assertTrue(matrixLatex(2, 2, "yokboyle").startsWith("\\begin{bmatrix}"))
        assertTrue(MATRIX_TYPES.all { it in MATRIX_TYPE_LABELS.joinToString(" ") })
    }

    @Test
    fun `matrixBlockWrapped cift dolar ile sarar`() {
        val wrapped = matrixBlockWrapped(1, 2, "vmatrix")
        assertTrue(wrapped.startsWith("$$\n"))
        assertTrue(wrapped.endsWith("\n$$"))
        assertTrue(wrapped.contains("\\begin{vmatrix}"))
    }

    /* ------------------------- Sütun hizalama ------------------------- */

    @Test
    fun `columnSpec tek karakteri tekrarlar`() {
        assertEquals("l l l", columnSpec('l', 3))
        assertEquals("c", columnSpec('c', 1))
        assertEquals("r", columnSpec('r', 0)) // coerceAtLeast(1) -> tek sütun
    }

    @Test
    fun `columnSpecFromPattern masaustu split mantigini uygular`() {
        // table_importer.py:166-168 → i==0: align_choice[0], i>0: align_choice[-1]
        assertEquals("l c c", columnSpecFromPattern("l c c", 3))
        assertEquals("l c c c c", columnSpecFromPattern("l c c", 5))
        assertEquals("c c c c", columnSpecFromPattern("c c c", 4))
        assertEquals("r r r", columnSpecFromPattern("r r r", 3))
        assertEquals("l l l", columnSpecFromPattern("l l l", 3))
    }

    @Test
    fun `tableAlignPattern combo etiketinden deseni alir`() {
        // Masaüstü `currentText().split(" ")[0]` → ilk belirteç; ardından
        // `align_choice[0]` / `align_choice[-1]` ile tüm sütunlara uygulanır.
        assertEquals("l", tableAlignPattern(TABLE_ALIGN_LABELS[0]))
        assertEquals("c", tableAlignPattern(TABLE_ALIGN_LABELS[1]))
        assertEquals("l", tableAlignPattern(TABLE_ALIGN_LABELS[2]))
        assertEquals("r", tableAlignPattern(TABLE_ALIGN_LABELS[3]))
        assertEquals(4, TABLE_ALIGN_LABELS.size)
        assertEquals("l l l", columnSpecFromPattern(tableAlignPattern(TABLE_ALIGN_LABELS[0]), 3))
        assertEquals("c c c c", columnSpecFromPattern(tableAlignPattern(TABLE_ALIGN_LABELS[1]), 4))
    }

    /* ------------------------------ Tablo ----------------------------- */

    @Test
    fun `tableLatex bos liste bos string dondurur`() {
        assertEquals("", tableLatex(emptyList()))
        assertEquals("", tableLatex(listOf(emptyList())))
    }

    @Test
    fun `tableLatex booktabs ciktisi birebir`() {
        val rows = listOf(listOf("A", "Verim (%)"), listOf("1", "87"))
        val expected = """
\begin{table}[htbp]
  \centering
  \begin{tabular}{l l}
    \toprule
    A & Verim (\%) \\
    \midrule
    1 & 87 \\
    \bottomrule
  \end{tabular}
\end{table}
        """.trimIndent()
        assertEquals(expected, tableLatex(rows))
    }

    @Test
    fun `tableLatex hline varyanti birebir`() {
        val rows = listOf(listOf("x"), listOf("y"))
        val expected = """
\begin{table}[htbp]
  \centering
  \begin{tabular}{l}
    \hline
    x \\
    \hline
    y \\
    \hline
  \end{tabular}
\end{table}
        """.trimIndent()
        assertEquals(expected, tableLatex(rows, booktabs = false))
    }

    @Test
    fun `tableLatex caption ve label sira duzeni`() {
        val rows = listOf(listOf("a"))
        val out = tableLatex(rows, caption = "Sonuçlar", label = "tab:sonuc")
        val lines = out.lines()
        assertEquals("  \\centering", lines[1])
        assertEquals("  \\caption{Sonuçlar}", lines[2])
        assertEquals("  \\label{tab:sonuc}", lines[3])
        assertEquals("  \\begin{tabular}{l}", lines[4])
    }

    @Test
    fun `tableLatex centering kapaliyken satir yok`() {
        val out = tableLatex(listOf(listOf("a")), centering = false)
        assertFalse(out.lines().any { it == "  \\centering" })
    }

    @Test
    fun `tableLatex kasitli kacis yuzden tablo bozulmaz`() {
        val out = tableLatex(listOf(listOf("Verim (%)", "a & b")))
        assertTrue(out.contains("Verim (\\%)"))
        assertTrue(out.contains("a \\& b"))
        assertFalse(out.contains("Verim (%)"))
    }

    @Test
    fun `tableLatex kacirma kapaliyken ham veri korunur`() {
        val out = tableLatex(listOf(listOf("a%b")), escapeCells = false)
        assertTrue(out.contains("a%b"))
    }

    @Test
    fun `tableLatex alignPattern ile ozel spesifikasyon`() {
        val out = tableLatex(listOf(listOf("1", "2", "3")), alignPattern = "l c c")
        assertTrue(out.contains("\\begin{tabular}{l c c}"))
    }

    @Test
    fun `tableLatex eksik hucreler boslukla tamamlanir`() {
        val out = tableLatex(listOf(listOf("a", "b"), listOf("c")))
        assertTrue(out.contains("c &  \\\\"))
    }

    @Test
    fun `gridTableLatex satir sutun sayisina uyar`() {
        val out = gridTableLatex(2, 3, cell = "Hücre")
        assertTrue(out.contains("\\begin{tabular}{|l|l|l|}"))
        assertEquals(2, out.lines().count { it.contains("Hücre & Hücre & Hücre") })
        assertTrue(out.contains("\\caption{Tablo Başlığı}"))
    }

    @Test
    fun `gridTableLatex kendi kacisini yapar`() {
        assertTrue(gridTableLatex(1, 1, cell = "%50").contains("\\%50"))
    }

    /* --------------------------- Kaçış / CSV -------------------------- */

    @Test
    fun `escapeLatexText tum ozel karakterleri kacirir`() {
        assertEquals("\\textbackslash{}", escapeLatexText("\\"))
        assertEquals("\\{", escapeLatexText("{"))
        assertEquals("\\}", escapeLatexText("}"))
        assertEquals("\\$", escapeLatexText("$"))
        assertEquals("\\&", escapeLatexText("&"))
        assertEquals("\\#", escapeLatexText("#"))
        assertEquals("\\_", escapeLatexText("_"))
        assertEquals("\\%", escapeLatexText("%"))
        assertEquals("\\textasciicircum{}", escapeLatexText("^"))
        assertEquals("\\textasciitilde{}", escapeLatexText("~"))
        assertEquals("ABC", escapeLatexText("ABC"))
    }

    @Test
    fun `detectDelimiter TAB oncelikli`() {
        assertEquals('\t', detectDelimiter("a\tb\nc\td"))
        assertEquals(';', detectDelimiter("a;b\nc;d"))
        assertEquals(',', detectDelimiter("a,b\nc,d"))
        assertEquals(',', detectDelimiter("a;b,c"))
        assertEquals(',', detectDelimiter(""))
    }

    @Test
    fun `parseDelimited virgul ve tirnak destegi`() {
        assertEquals(
            listOf(listOf("a", "b"), listOf("1", "2")),
            parseDelimited("a,b\n1,2", ',')
        )
        assertEquals(
            listOf(listOf("a,x", "b"), listOf("1", "2")),
            parseDelimited("\"a,x\",b\n\"1\",\"2\"", ',')
        )
    }

    @Test
    fun `parseDelimited TSV satir satir bolunur`() {
        assertEquals(
            listOf(listOf("a", "b"), listOf("c", "d")),
            parseDelimited("a\tb\nc\td", '\t')
        )
        assertEquals(emptyList<List<String>>(), parseDelimited("   ", ','))
    }

    @Test
    fun `parseDelimited iki tirnak escape edilmis tirnak uretir`() {
        assertEquals(listOf(listOf("a\"b")), parseDelimited("\"a\"\"b\"", ','))
    }

    /* --------------------------- Görsel / figure ---------------------- */

    @Test
    fun `LATEX_IMAGE_EXTENSIONS masaustu IMAGE_EXTENSIONS ile birebir`() {
        // latex_editor.py:565 → {'.png', '.jpg', '.jpeg', '.tif', '.tiff', '.bmp', '.gif', '.svg'}
        assertEquals(
            listOf("png", "jpg", "jpeg", "tif", "tiff", "bmp", "gif", "svg"),
            LATEX_IMAGE_EXTENSIONS
        )
    }

    @Test
    fun `isLatexImage uzanti paritesi svg kapsar raw ve webp icmez`() {
        listOf("a.png", "b.JPG", "c.jpeg", "d.tif", "e.tiff", "f.bmp", "g.gif", "h.svg")
            .forEach { assertTrue("Bekleniyordu: $it", isLatexImage(it)) }
        listOf("x.raw", "y.webp", "z.pdf", "notimage")
            .forEach { assertFalse("İçermemeli: $it", isLatexImage(it)) }
        assertFalse(isLatexImage(".svg")) // gövdesiz uzantı
    }

    @Test
    fun `graphicsPathArg uzantiyi atar`() {
        assertEquals("deneme", graphicsPathArg("deneme.png"))
        assertEquals("deneme", graphicsPathArg("/yol/uzun/deneme.PNG"))
    }

    @Test
    fun `graphicsPathArg ozel karakterleri guvenli hale getirir`() {
        // `{` ve `}` `_` ile değişir, kalan `_` ise \detokenize gerektirir.
        assertEquals("\\detokenize{a_b_}", graphicsPathArg("a{b}.png"))
        assertEquals("\\detokenize{benim gorsel}", graphicsPathArg("benim gorsel.jpg"))
        assertEquals("", graphicsPathArg(""))
        assertEquals("", graphicsPathArg(".png"))
    }

    @Test
    fun `figureSnippet masaustu sablonu ile birebir`() {
        val expected = """
\begin{figure}[h]
  \centering
  \includegraphics[width=0.8\textwidth]{deneme}
  \caption{||}
  \label{fig:||}
\end{figure}
        """.trimIndent()
        assertEquals(expected, figureSnippet("deneme.png"))
    }

    @Test
    fun `includegraphicsSnippet tab-stop tasir`() {
        assertEquals("\\includegraphics[width=\\textwidth]{||}", includegraphicsSnippet(""))
        assertEquals(
            "\\includegraphics[width=\\textwidth]{resim}",
            includegraphicsSnippet("resim.jpeg")
        )
    }

    /* --------------------------- applyTemplate ------------------------ */

    @Test
    fun `applyTemplate secim varken wrapSelection yapar`() {
        val out = applyTemplate("metin seçili", 0, 5, "\\textbf{||}")
        assertEquals("\\textbf{metin} seçili", out.text)
        assertEquals(13, out.cursorStart)
        assertEquals(out.cursorStart, out.cursorEnd)
        assertFalse(out.text.contains("||"))
    }

    @Test
    fun `applyTemplate secim yokken imleci isarete goturur`() {
        val out = applyTemplate("merhaba", 7, 7, "\\section{||}")
        assertEquals("merhaba\\section{}", out.text)
        assertEquals(16, out.cursorStart)
    }

    @Test
    fun `applyTemplate coklu isarette ilkine konar`() {
        val out = applyTemplate("", 0, 0, "\\frac{||}{||}")
        assertEquals("\\frac{}{}", out.text)
        assertEquals(6, out.cursorStart)
        assertFalse(out.text.contains("||"))
    }

    @Test
    fun `applyTemplate isaretsiz sablonu imlece ekler`() {
        val out = applyTemplate("abc", 1, 1, "XYZ")
        assertEquals("aXYZbc", out.text)
        assertEquals(4, out.cursorStart)
    }

    @Test
    fun `applyTemplate asiri indeksi sinirlar`() {
        val out = applyTemplate("abc", 999, 999, "!")
        assertEquals("abc!", out.text)
        assertEquals(4, out.cursorStart)
    }

    @Test
    fun `applyTemplate tersten secimi duzeltir`() {
        val out = applyTemplate("abcdef", 4, 1, "[||]")
        assertEquals("a[bcd]ef", out.text)
        assertEquals(5, out.cursorStart)
    }

    @Test
    fun `applyTemplate sonuna ekleme`() {
        val out = applyTemplate("abc", 3, 3, "||!")
        assertEquals("abc!", out.text)
        assertEquals(3, out.cursorStart)
    }

    /* --------------------------- Komut listesi ------------------------ */

    @Test
    fun `LATEX_COMMANDS kategorileri tutarli`() {
        assertTrue(LATEX_COMMANDS.isNotEmpty())
        assertTrue(LATEX_COMMANDS.all { it.category in LATEX_COMMAND_CATEGORIES })
        assertTrue(LATEX_COMMANDS.all { it.template.isNotEmpty() })
        assertTrue(LATEX_COMMANDS.all { it.id.length >= 2 })
    }

    @Test
    fun `her kategoride en az bir komut var`() {
        LATEX_COMMAND_CATEGORIES.forEach { cat ->
            assertTrue("Kategori boş: $cat", latexCommandsIn(cat).isNotEmpty())
        }
    }

    @Test
    fun `latexCommandById bilinen ve bilinmeyen id`() {
        assertEquals("\\section{||}", latexCommandById("section")?.template)
        assertEquals("Yaygın Paket Bloğu", latexCommandById("preamble_block")?.label)
        assertEquals(null, latexCommandById("yokboyle"))
    }

    @Test
    fun `matematik komutlarinda tab-stop bulunur`() {
        listOf("frac", "sqrt", "sum", "int").forEach { id ->
            val cmd = latexCommandById(id)
            assertTrue("Komut yok: $id", cmd != null)
            assertTrue("$id tab-stop içermeli", cmd!!.template.contains("||"))
        }
    }

    @Test
    fun `PREAMBLE_PACKAGE_BLOCK temel paketleri icerir`() {
        assertTrue(PREAMBLE_PACKAGE_BLOCK.contains("amsmath"))
        assertTrue(PREAMBLE_PACKAGE_BLOCK.contains("graphicx"))
        assertTrue(PREAMBLE_PACKAGE_BLOCK.contains("booktabs"))
        assertTrue(PREAMBLE_PACKAGE_BLOCK.contains("hyperref"))
    }
}
