package com.labmate.app.logic

/**
 * LaTeX kod üretimi — saf fonksiyonlar (UI'sız, Android API'siz).
 *
 * Kaynak (salt okunur masaüstü):
 *  - `latex_editor.py:99-113`   MatrixWizardDialog.get_latex_code
 *  - `latex_editor.py:408-411`  insert_latex_code (replaceSelection karşılığı)
 *  - `latex/editor.html:1849-1856` wrapSelection
 *  - `latex/editor.html:1934-1990` insertSnippet (|| tab-stop işareti)
 *  - `table_importer.py:158-210`   ExcelTableImporterDialog.generate_and_accept
 *  - `latex/editor.html:3650-3673` insertImageToEditor (\includegraphics)
 */

/** `editor.replaceSelection(...)` sonucu: yeni metin + imleç konumu. */
data class InsertOutcome(val text: String, val cursorStart: Int, val cursorEnd: Int) {
    val selection get() = cursorStart..cursorEnd
}

/** Masaüstü combo kutusundaki dört matris tipi (`latex_editor.py:81`). */
val MATRIX_TYPES = listOf("bmatrix", "pmatrix", "vmatrix", "matrix")

val MATRIX_TYPE_LABELS = listOf(
    "bmatrix ([...])",
    "pmatrix ((...))",
    "vmatrix (|...|)",
    "matrix (parantezsiz)"
)

/**
 * `latex_editor.py:99 get_latex_code` — birebir port.
 * Satır/sütun aralığı masaüstündeki QSpinBox `1..10` ile aynı.
 */
fun matrixLatex(rows: Int, cols: Int, type: String): String {
    val r = rows.coerceIn(1, 10)
    val c = cols.coerceIn(1, 10)
    val env = if (type in MATRIX_TYPES) type else "bmatrix"
    val sb = StringBuilder()
    sb.append("\\begin{").append(env).append('}')
    for (ri in 0 until r) {
        sb.append("\n  ")
        for (ci in 0 until c) {
            if (ci > 0) sb.append(" & ")
            sb.append("a_{").append(ri + 1).append(',').append(ci + 1).append('}')
        }
        if (ri < r - 1) sb.append(" \\\\")
    }
    sb.append("\n\\end{").append(env).append('}')
    return sb.toString()
}

/** Matris bloğunu masaüstünün `insertMatrixCode` gibi `$$` içine alır (`editor.html:2021`). */
fun matrixBlockWrapped(rows: Int, cols: Int, type: String): String =
    "\$\$\n" + matrixLatex(rows, cols, type) + "\n\$\$"

/**
 * Düz metni LaTeX metin bağlamı için kaçırır.
 * Tablo hücresi / caption gibi **ham** veri içindir; LaTeX kaynak kodu bununla işlenmez.
 */
fun escapeLatexText(value: String): String = buildString(value.length + 8) {
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\textbackslash{}")
            '{' -> append("\\{")
            '}' -> append("\\}")
            '$' -> append("\\$")
            '&' -> append("\\&")
            '#' -> append("\\#")
            '_' -> append("\\_")
            '%' -> append("\\%")
            '^' -> append("\\textasciicircum{}")
            '~' -> append("\\textasciitilde{}")
            else -> append(ch)
        }
    }
}

/** `table_importer.py:166-168` — sütun hizalama spesifikasyonu (masaüstü `l l l` üretir). */
fun columnSpec(align: Char, cols: Int): String =
    List(cols.coerceAtLeast(1)) { align }.joinToString(" ")

/**
 * `table_importer.py:166-168` birebir: `align_choice[0]` **ilk** sütuna,
 * `align_choice[-1]` kalan sütunlara yazılır.
 *
 * Masaüstü seçenekleri (`table_importer.py:98`):
 * `"l c c (Sol, Orta, Orta)"`, `"c c c (Tümü Orta)"`, `"l l l (Tümü Sol)"`, `"r r r (Tümü Sağ)"`
 * → `split(" ")[0]` ile alınan `"l c c"` gibi bir **desen** dizesi bekler.
 */
fun columnSpecFromPattern(pattern: String, cols: Int): String {
    val p = pattern.filter { !it.isWhitespace() }
    if (p.isEmpty()) return columnSpec('l', cols)
    val first = p.first()
    val rest = p.last()
    return (0 until cols.coerceAtLeast(1))
        .joinToString(" ") { if (it == 0) first.toString() else rest.toString() }
}

/**
 * `table_importer.py:174-209 generate_and_accept` — booktabs / hline LaTeX tablosu.
 *
 * Fark (kasıtlı): hücre ve caption kaçırılır — masaüstü ham yazdığı için
 * `Verim (%)` gibi içerik `%` yüzünden tabloyu bozuyordu. `\label` masaüstündeki
 * gibi **ham** bırakılır (etiketler hiç typeset edilmez).
 */
fun tableLatex(
    rows: List<List<String>>,
    caption: String = "",
    label: String = "",
    booktabs: Boolean = true,
    centering: Boolean = true,
    align: Char = 'l',
    escapeCells: Boolean = true,
    alignPattern: String? = null
): String {
    if (rows.isEmpty()) return ""
    val cols = rows.maxOf { it.size }
    if (cols == 0) return ""
    val spec = if (alignPattern != null) columnSpecFromPattern(alignPattern, cols)
    else columnSpec(align, cols)
    val lines = mutableListOf<String>()
    lines += "\\begin{table}[htbp]"
    if (centering) lines += "  \\centering"
    val cleanCaption = caption.trim()
    if (cleanCaption.isNotEmpty()) lines += "  \\caption{${escapeLatexText(cleanCaption)}}"
    val cleanLabel = label.trim()
    if (cleanLabel.isNotEmpty()) lines += "  \\label{$cleanLabel}"
    lines += "  \\begin{tabular}{$spec}"
    lines += if (booktabs) "    \\toprule" else "    \\hline"
    rows.forEachIndexed { r, row ->
        val cells = (0 until cols).map { ci -> row.getOrElse(ci) { "" }.trim() }
            .map { if (escapeCells) escapeLatexText(it) else it }
        lines += "    " + cells.joinToString(" & ") + " \\\\"
        if (r == 0) lines += if (booktabs) "    \\midrule" else "    \\hline"
    }
    lines += if (booktabs) "    \\bottomrule" else "    \\hline"
    lines += "  \\end{tabular}"
    lines += "\\end{table}"
    return lines.joinToString("\n")
}

/**
 * Editördeki basit "Tablo Ekle" diyalog çıktısı (`EditorScreen.kt:660-664`).
 */
fun gridTableLatex(
    rows: Int,
    cols: Int,
    cell: String = "Hücre",
    caption: String = "Tablo Başlığı"
): String {
    val r = rows.coerceIn(1, 100)
    val c = cols.coerceIn(1, 50)
    val safeCell = escapeLatexText(cell)
    val sb = StringBuilder()
    sb.append("\\begin{table}[h]\n\\centering\n\\begin{tabular}{")
    sb.append("|l".repeat(c)).append("|}\n\\hline\n")
    repeat(r) {
        sb.append((1..c).joinToString(" & ") { safeCell }).append(" \\\\ \\hline\n")
    }
    sb.append("\\end{tabular}\n\\caption{").append(escapeLatexText(caption)).append("}\n\\end{table}")
    return sb.toString()
}

/** Ayraç tahmini: TAB varsa TSV, yoksa virgül (Avrupa CSV için `;`). */
fun detectDelimiter(text: String): Char {
    val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return ','
    return when {
        firstLine.contains('\t') -> '\t'
        firstLine.contains(';') && !firstLine.contains(',') -> ';'
        else -> ','
    }
}

/** `table_importer.py:98` — hizalama seçeneklerinin etiketleri. */
val TABLE_ALIGN_LABELS = listOf(
    "l c c (Sol, Orta, Orta)",
    "c c c (Tümü Orta)",
    "l l l (Tümü Sol)",
    "r r r (Tümü Sağ)"
)

/** `table_importer.py:166` — `self.combo_align.currentText().split(" ")[0]`. */
fun tableAlignPattern(label: String): String = label.split(" ").firstOrNull().orEmpty()


/**
 * CSV/TSV/pansiye veriyi satır matrisine çevirir.
 * Masaüstü karşılığı: dosyadan `csv.reader` (tırnak destekli),
 * panodan `line.split("\t")` (`table_importer.py:121-156`).
 */
fun parseDelimited(text: String, delimiter: Char): List<List<String>> {
    if (text.isBlank()) return emptyList()
    if (delimiter == '\t') {
        return text.lineSequence()
            .filter { it.isNotBlank() }
            .map { line -> line.split('\t').map { it.trim() } }
            .toList()
    }
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val cell = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        when {
            inQuotes && ch == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                cell.append('"')
                i++
            }
            ch == '"' -> inQuotes = !inQuotes
            ch == delimiter && !inQuotes -> {
                row.add(cell.toString().trim())
                cell.setLength(0)
            }
            !inQuotes && (ch == '\n' || ch == '\r') -> {
                if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                row.add(cell.toString().trim())
                cell.setLength(0)
                if (row.any { it.isNotEmpty() }) rows.add(row)
                row = mutableListOf()
            }
            else -> cell.append(ch)
        }
        i++
    }
    row.add(cell.toString().trim())
    if (row.any { it.isNotEmpty() }) rows.add(row)
    return rows
}

/**
 * `\includegraphics{...}` argumentosu.
 *
 * Masaüstü (`editor.html:3624`, `:3652`): dosya adından **uzantı atılır**
 * (`name.replace(/\.[^.]+$/, '')`), yol değil dosya adı verilir — LaTeX aynı
 * klasördeki uzantıyı kendisi dener. `{` `}` `\` gibi LaTeX dosya adında
 * taşınamaz karakterler `_` ile değiştirilir; boşluk/özel karakter varsa
 * e-TeX `\detokenize` ile güvenli hale getirilir.
 */
fun graphicsPathArg(fileName: String): String {
    val base = fileName.substringAfterLast('/').substringAfterLast('\\')
    if (base.isEmpty()) return ""
    val stem = base.substringBeforeLast('.')
    if (stem.isEmpty()) return ""
    val cleaned = buildString(stem.length) {
        for (ch in stem) append(if (ch == '{' || ch == '}' || ch == '\\') '_' else ch)
    }
    val needsDetokenize = cleaned.any { ch -> !(ch.isLetterOrDigit() || ch == '.' || ch == '-') }
    return if (needsDetokenize) "\\detokenize{$cleaned}" else cleaned
}

/**
 * Proje görsellerinin LaTeX `figure` listesine gireceği uzantılar —
 * masaüstü `latex_editor.py:565 IMAGE_EXTENSIONS` ile birebir.
 *
 * Not: dosya **görüntüleyicisi** için ayrı bir liste kullanılır
 * (`EditorScreen` `imageExtensions`); orada `svg`/`raw` gibi görüntüleyici
 * kuralları geçerlidir. Bu liste yalnız `\includegraphics` seçicisine aittir.
 */
val LATEX_IMAGE_EXTENSIONS = listOf(
    "png", "jpg", "jpeg", "tif", "tiff", "bmp", "gif", "svg"
)

fun isLatexImage(fileName: String): Boolean {
    val name = fileName.substringAfterLast('/').substringAfterLast('\\')
    // `os.path.splitext` davranışı: nokta yoksa veya dotfile ise (`.svg`) uzantı yoktur.
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return false
    return name.substring(dot + 1).lowercase() in LATEX_IMAGE_EXTENSIONS
}

/** `editor.html:3670` figure şablonu — `width` masaüstünde `0.8\textwidth`. */
fun figureSnippet(fileName: String, width: String = "0.8\\textwidth"): String =
    "\\begin{figure}[h]\n" +
        "  \\centering\n" +
        "  \\includegraphics[width=$width]{${graphicsPathArg(fileName)}}\n" +
        "  \\caption{||}\n" +
        "  \\label{fig:||}\n" +
        "\\end{figure}"

/** Düz `\includegraphics` satırı (araç çubuğu kısayolu). */
fun includegraphicsSnippet(fileName: String, width: String = "\\textwidth"): String =
    if (fileName.isEmpty()) "\\includegraphics[width=$width]{||}"
    else "\\includegraphics[width=$width]{${graphicsPathArg(fileName)}}"

/**
 * `editor.replaceSelection` + `||` tab-stop mantığı (`editor.html:1849-1862`, `:1936-1968`).
 *
 * - Seçim **varsa** ilk `||` yerine seçim konur (sarmalama — masaüstünün `wrapSelection`).
 * - Seçim **yoksa** tüm `||` silinir, imleç ilk işaretin konumuna gider
 *   (masaüstünün `insert_latex_code` → `replaceSelection` eşdeğeri).
 */
fun applyTemplate(text: String, selStart: Int, selEnd: Int, template: String): InsertOutcome {
    val from = selStart.coerceIn(0, text.length).coerceAtMost(selEnd.coerceIn(0, text.length))
    val to = selEnd.coerceIn(0, text.length).coerceAtLeast(selStart.coerceIn(0, text.length))
    val selected = text.substring(from, to)
    val firstMarker = template.indexOf("||")
    if (firstMarker < 0) {
        val out = text.substring(0, from) + template + text.substring(to)
        val caret = from + template.length
        return InsertOutcome(out, caret, caret)
    }
    val built = if (selected.isNotEmpty()) {
        template.substring(0, firstMarker) + selected + template.substring(firstMarker + 2)
    } else {
        template
    }
    val clean = built.replace("||", "")
    val out = text.substring(0, from) + clean + text.substring(to)
    val caret = from + firstMarker + selected.length
    return InsertOutcome(out, caret, caret)
}

/** `\usepackage` paket bloğu (preamble). */
val PREAMBLE_PACKAGE_BLOCK = """
\usepackage{amsmath, amssymb}
\usepackage{graphicx}
\usepackage{booktabs}
\usepackage{hyperref}
""".trimIndent()

data class LatexCommand(
    val id: String,
    val label: String,
    val category: String,
    val template: String
)

/**
 * Editör komut şablonları — masaüstü `latex/editor.html` Ekle menüsü + kenar çubuğu
 * snippet listesi (`:773-781`, `:886-897`, `:1877-1890`) ile aynı içerik.
 */
val LATEX_COMMANDS: List<LatexCommand> = listOf(
    // Bölüm
    LatexCommand("section", "Bölüm \\section{}", "Bölüm", "\\section{||}"),
    LatexCommand("subsection", "Alt Bölüm \\subsection{}", "Bölüm", "\\subsection{||}"),
    LatexCommand("subsubsection", "Alt Alt Bölüm", "Bölüm", "\\subsubsection{||}"),
    LatexCommand("paragraph", "Paragraf \\paragraph{}", "Bölüm", "\\paragraph{||}"),
    // Metin
    LatexCommand("textbf", "Kalın \\textbf{}", "Metin", "\\textbf{||}"),
    LatexCommand("textit", "İtalik \\textit{}", "Metin", "\\textit{||}"),
    LatexCommand("underline", "Altı Çizili", "Metin", "\\underline{||}"),
    LatexCommand("emph", "Vurgu \\emph{}", "Metin", "\\emph{||}"),
    // Matematik
    LatexCommand("math_inline", "Satır İçi \$…\$", "Matematik", "\$||\$"),
    LatexCommand("math_display", "Blok \\[…\\]", "Matematik", "\\[||\\]"),
    LatexCommand("frac", "Kesir \\frac{}{}", "Matematik", "\\frac{||}{||}"),
    LatexCommand("sqrt", "Karekök \\sqrt{}", "Matematik", "\\sqrt{||}"),
    LatexCommand("sum", "Toplam \\sum", "Matematik", "\\sum_{||}^{||}"),
    LatexCommand("int", "İntegral \\int", "Matematik", "\\int_{||}^{||}"),
    LatexCommand("align", "align Ortamı", "Matematik", "\\begin{align}\n  || \\\\\n\\end{align}"),
    // Liste
    LatexCommand("itemize", "Madde Listesi", "Liste", "\\begin{itemize}\n  \\item ||\n\\end{itemize}"),
    LatexCommand("enumerate", "Numaralı Liste", "Liste", "\\begin{enumerate}\n  \\item ||\n\\end{enumerate}"),
    LatexCommand("description", "Tanım Listesi", "Liste", "\\begin{description}\n  \\item[||] açıklama\n\\end{description}"),
    // Kaynak
    LatexCommand("cite", "Atıf \\cite{}", "Kaynak", "\\cite{||}"),
    LatexCommand("bibliography", "Kaynakça \\bibliography{}", "Kaynak", "\\bibliography{||}"),
    LatexCommand("label", "Etiket \\label{}", "Kaynak", "\\label{||}"),
    LatexCommand("ref", "Referans \\ref{}", "Kaynak", "\\ref{||}"),
    LatexCommand("includegraphics", "Görsel \\includegraphics", "Kaynak", "\\includegraphics[width=\\textwidth]{||}"),
    // Preamble
    LatexCommand("usepackage", "Paket \\usepackage{}", "Preamble", "\\usepackage{||}"),
    LatexCommand("preamble_block", "Yaygın Paket Bloğu", "Preamble", PREAMBLE_PACKAGE_BLOCK),
    // Şablonlar — masaüstü `insertSnippet` haritası (`editor.html:1877-1890`)
    LatexCommand("tpl_equation", "Denklem Ortamı", "Şablon", "\\begin{equation}\n  E = mc^2\n\\end{equation}\n"),
    LatexCommand("tpl_align", "Hizalama (align)", "Şablon", "\\begin{align}\n  E &= mc^2 \\\\\n  i\\hbar\\frac{\\partial}{\\partial t}\\Psi &= \\hat{H}\\Psi\n\\end{align}\n"),
    LatexCommand("tpl_theorem", "Teorem", "Şablon", "\\begin{theorem}\n  Kuantum dolaşıklık durumu gözlemciden bağımsız korunan bir sabittir.\n\\end{theorem}\n"),
    LatexCommand("tpl_proof", "İspat", "Şablon", "\\begin{proof}\n  Varsayalım ki \$P\$ önermesi doğru olsun. O halde...\n\\end{proof}\n"),
    LatexCommand("tpl_figure", "Şekil (figure)", "Şablon", "\\begin{figure}\n  \\centering\n  \\includegraphics[width=0.8\\textwidth]{dosya.png}\n  \\caption{Şekil açıklaması}\n\\end{figure}\n"),
    LatexCommand("tpl_cases", "cases", "Şablon", "f(x) = \\begin{cases}\n  1, & \\text{eğer } x > 0 \\\\\n  0, & \\text{eğer } x \\le 0\n\\end{cases}\n"),
    LatexCommand("tpl_abstract", "Özet (abstract)", "Şablon", "\\begin{abstract}\n  Bu çalışmada...\n\\end{abstract}\n"),
    LatexCommand("tpl_bibliography", "thebibliography", "Şablon", "\\begin{thebibliography}{9}\n  \\bibitem{ref1} Yazar, A. (2024). \\textit{Makale Başlığı}. Dergi Adı, 1(1), 1-10.\n\\end{thebibliography}\n")
)

val LATEX_COMMAND_CATEGORIES: List<String> =
    listOf("Bölüm", "Metin", "Matematik", "Liste", "Kaynak", "Preamble", "Şablon")

fun latexCommandsIn(category: String): List<LatexCommand> =
    LATEX_COMMANDS.filter { it.category == category }

fun latexCommandById(id: String): LatexCommand? = LATEX_COMMANDS.find { it.id == id }
