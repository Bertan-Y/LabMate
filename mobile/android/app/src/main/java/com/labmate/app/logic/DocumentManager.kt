package com.labmate.app.logic

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.xwpf.usermodel.*
import org.apache.poi.xssf.usermodel.*
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.io.*
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

class DocumentManager(private val context: Context) {

    suspend fun readDocument(file: File): String = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext ""
        val bytes = file.readBytes()
        readDocumentFromBytes(bytes, file.extension)
    }

    suspend fun readDocumentFromBytes(bytes: ByteArray, extension: String): String = withContext(Dispatchers.IO) {
        val ext = extension.lowercase()
        try {
            when (ext) {
                "docx" -> {
                    ByteArrayInputStream(bytes).use { bis ->
                        val doc = XWPFDocument(bis)
                        val html = convertDocxToHtml(doc)
                        doc.close()
                        html
                    }
                }
                "xlsx" -> {
                    ByteArrayInputStream(bytes).use { bis ->
                        val workbook = XSSFWorkbook(bis)
                        val html = convertXlsxToHtml(workbook)
                        workbook.close()
                        html
                    }
                }
                "doc" -> {
                    ByteArrayInputStream(bytes).use { bis ->
                        val doc = HWPFDocument(bis)
                        val text = doc.text.toString().replace("\r", "\n")
                        doc.close()
                        "<p>${esc(text).replace("\n", "</p><p>")}</p>"
                    }
                }
                "odt" -> {
                    readOdfToHtml(bytes)
                }
                "txt", "md", "csv", "tsv", "json", "xml", "dat", "tex" -> {
                    String(bytes)
                }
                else -> "Desteklenmeyen dosya formatı."
            }
        } catch (e: Exception) {
            Log.e("DocumentManager", "Error reading document", e)
            "Hata: ${esc(e.message)}"
        }
    }

    private fun convertDocxToHtml(doc: XWPFDocument): String {
        val sb = StringBuilder()
        sb.append("<html><body style='font-family: sans-serif; padding: 20px; line-height: 1.6;'>")
        
        // Iterate over all elements (paragraphs and tables) to keep order
        doc.bodyElements.forEach { element ->
            when (element) {
                is XWPFParagraph -> {
                    val align = when (element.alignment) {
                        ParagraphAlignment.CENTER -> "center"
                        ParagraphAlignment.RIGHT -> "right"
                        ParagraphAlignment.BOTH -> "justify"
                        else -> "left"
                    }
                    sb.append("<p style='text-align: $align;'>")
                    element.runs.forEach { run ->
                        var text = run.getText(0) ?: ""
                        if (text.isNotEmpty()) {
                            text = esc(text)
                            var style = ""
                            if (run.isBold) style += "font-weight: bold;"
                            if (run.isItalic) style += "font-style: italic;"
                            if (run.underline != UnderlinePatterns.NONE) style += "text-decoration: underline;"
                            val fSize = run.fontSizeAsDouble ?: -1.0
                            if (fSize > 0) style += "font-size: ${fSize}pt;"
                            val renk = run.color
                            if (renk != null && renk.matches(Regex("[0-9a-fA-F]{3,8}"))) style += "color: #$renk;"
                            sb.append("<span style='$style'>$text</span>")
                        }
                    }
                    sb.append("</p>")
                }
                is XWPFTable -> {
                    sb.append("<table border='1' style='border-collapse: collapse; width: 100%; margin: 10px 0;'>")
                    element.rows.forEach { row ->
                        sb.append("<tr>")
                        row.tableCells.forEach { cell ->
                            sb.append("<td style='padding: 5px; border: 1px solid #ccc;'>")
                            cell.paragraphs.forEach { p ->
                                sb.append("<p>${esc(p.text)}</p>")
                            }
                            sb.append("</td>")
                        }
                        sb.append("</tr>")
                    }
                    sb.append("</table>")
                }
            }
        }
        
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun convertXlsxToHtml(workbook: XSSFWorkbook): String {
        val sb = StringBuilder()
        sb.append("<html><body><table border='1' style='border-collapse: collapse; width: 100%;'>")
        val sheet = workbook.getSheetAt(0)
        for (row in sheet) {
            sb.append("<tr>")
            for (cell in row) {
                sb.append("<td style='padding: 8px; border: 1px solid #ddd;'>")
                sb.append(esc(getCellValueAsString(cell)))
                sb.append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</table></body></html>")
        return sb.toString()
    }

    private fun getCellValueAsString(cell: Cell): String {
        return when (cell.cellType) {
            CellType.STRING -> cell.stringCellValue
            CellType.NUMERIC -> if (DateUtil.isCellDateFormatted(cell)) cell.dateCellValue.toString() else cell.numericCellValue.toString()
            CellType.BOOLEAN -> cell.booleanCellValue.toString()
            CellType.FORMULA -> cell.cellFormula
            else -> ""
        }
    }

    private fun readOdfToHtml(bytes: ByteArray): String {
        return try {
            val zis = ZipInputStream(ByteArrayInputStream(bytes))
            var entry = zis.nextEntry
            var content = ""
            while (entry != null) {
                // Security: Prevent Zip Slip (Path Traversal)
                if (entry.name.contains("..")) {
                    throw SecurityException("Tehlikeli ZIP girdisi tespit edildi: ${entry.name}")
                }
                
                if (entry.name == "content.xml") {
                    content = zis.bufferedReader().readText()
                    break
                }
                entry = zis.nextEntry
            }
            zis.close()
            
            "<p>" + esc(content.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()) + "</p>"
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) Log.e("DocumentManager", "ODF Hatası", e)
            "ODF Hatası: ${esc(e.message)}"
        }
    }

    suspend fun saveDocument(file: File, content: String): Boolean = withContext(Dispatchers.IO) {
        val extension = file.extension.lowercase()
        val bytes = saveDocumentToBytes(content, extension)
        if (bytes != null) {
            file.writeBytes(bytes)
            true
        } else false
    }

    suspend fun saveDocumentToBytes(content: String, extension: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val out = ByteArrayOutputStream()
            when (extension.lowercase()) {
                "docx" -> {
                    val doc = XWPFDocument()
                    val htmlDoc = Jsoup.parse(content)
                    val body = htmlDoc.body()
                    
                    parseElementToDocx(body, doc)

                    doc.write(out)
                    doc.close()
                }
                "xlsx" -> {
                    val workbook = XSSFWorkbook()
                    val sheet = workbook.createSheet("Sheet1")
                    val rows = content.split("\n")
                    rows.forEachIndexed { rIndex, rowStr ->
                        val row = sheet.createRow(rIndex)
                        val cells = rowStr.split("\t")
                        cells.forEachIndexed { cIndex, cellVal ->
                            row.createCell(cIndex).setCellValue(cellVal)
                        }
                    }
                    workbook.write(out)
                    workbook.close()
                }
                "txt", "md", "csv", "tsv", "tex" -> {
                    out.write(content.toByteArray())
                }
                else -> return@withContext null
            }
            out.toByteArray()
        } catch (e: Exception) {
            Log.e("DocumentManager", "Error saving document", e)
            null
        }
    }

    private fun parseElementToDocx(element: Element, doc: XWPFDocument) {
        for (node in element.childNodes()) {
            when (node) {
                is TextNode -> {
                    if (node.text().isNotBlank()) {
                        val p = doc.createParagraph()
                        val r = p.createRun()
                        r.setText(node.text().trim())
                    }
                }
                is Element -> {
                    when (node.tagName()) {
                        "p", "div" -> {
                            val p = doc.createParagraph()
                            applyStylesAndText(node, p)
                        }
                        "h1", "h2", "h3", "h4", "h5", "h6" -> {
                            val p = doc.createParagraph()
                            val r = p.createRun()
                            r.isBold = true
                            val size = when(node.tagName()) {
                                "h1" -> 24
                                "h2" -> 20
                                "h3" -> 18
                                else -> 16
                            }
                            r.setFontSize(size.toDouble())
                            r.setText(node.text())
                        }
                        "ul", "ol" -> {
                            for (li in node.select("li")) {
                                val p = doc.createParagraph()
                                // Simple bullet point
                                val r = p.createRun()
                                r.setText("• " + li.text())
                            }
                        }
                        "img" -> {
                            val src = node.attr("src")
                            if (src.startsWith("data:image/")) {
                                try {
                                    val commaIndex = src.indexOf(",")
                                    if (commaIndex != -1) {
                                        val base64Data = src.substring(commaIndex + 1)
                                        val imageBytes = android.util.Base64.decode(base64Data, android.util.Base64.DEFAULT)
                                        val p = doc.createParagraph()
                                        val r = p.createRun()
                                        val type = if (src.contains("png")) XWPFDocument.PICTURE_TYPE_PNG else XWPFDocument.PICTURE_TYPE_JPEG
                                        r.addPicture(ByteArrayInputStream(imageBytes), type, "image", org.apache.poi.util.Units.toEMU(300.0), org.apache.poi.util.Units.toEMU(200.0))
                                    }
                                } catch (e: Exception) {
                                    Log.e("DocumentManager", "Error adding image to docx", e)
                                }
                            }
                        }
                        else -> parseElementToDocx(node, doc)
                    }
                }
            }
        }
    }

    private fun applyStylesAndText(element: Element, paragraph: XWPFParagraph) {
        // Handle alignment from inline style
        val styleAttr = element.attr("style")
        if (styleAttr.contains("text-align: center")) {
            paragraph.alignment = ParagraphAlignment.CENTER
        } else if (styleAttr.contains("text-align: right")) {
            paragraph.alignment = ParagraphAlignment.RIGHT
        } else if (styleAttr.contains("text-align: justify")) {
            paragraph.alignment = ParagraphAlignment.BOTH
        }

        for (node in element.childNodes()) {
            if (node is TextNode) {
                val r = paragraph.createRun()
                r.setText(node.text())
            } else if (node is Element) {
                val r = paragraph.createRun()
                val tag = node.tagName()
                val text = node.text()
                
                // Quill uses <span> with styles or <strong>/<em> tags
                if (tag == "strong" || tag == "b") r.isBold = true
                if (tag == "em" || tag == "i") r.isItalic = true
                if (tag == "u") r.underline = UnderlinePatterns.SINGLE
                
                val spanStyle = node.attr("style")
                if (spanStyle.contains("font-weight: bold")) r.isBold = true
                if (spanStyle.contains("font-style: italic")) r.isItalic = true
                if (spanStyle.contains("text-decoration: underline")) r.underline = UnderlinePatterns.SINGLE
                
                // Color parsing (extremely simplified, expects hex)
                if (spanStyle.contains("color: #")) {
                    val colorMatch = Regex("color: #([0-9a-fA-F]{6})").find(spanStyle)
                    colorMatch?.groupValues?.get(1)?.let { r.color = it }
                }
                
                // Font size
                if (spanStyle.contains("font-size:")) {
                    val sizeMatch = Regex("font-size: ([0-9]+)pt").find(spanStyle)
                    sizeMatch?.groupValues?.get(1)?.let { r.setFontSize(it.toDouble()) }
                }

                r.setText(text)
            }
        }
    }

    suspend fun readTableData(file: File): List<List<String>> = withContext(Dispatchers.IO) {
        val data = mutableListOf<List<String>>()
        if (!file.exists()) return@withContext data
        val ext = file.extension.lowercase()
        try {
            if (ext == "csv" || ext == "tsv") {
                val delimiter = if (ext == "tsv") "\t" else ","
                file.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        data.add(line.split(delimiter))
                    }
                }
            } else {
                FileInputStream(file).use { fis ->
                    val workbook = WorkbookFactory.create(fis)
                    val sheet = workbook.getSheetAt(0)
                    val rowCount = sheet.lastRowNum
                    for (r in 0..rowCount) {
                        val row = sheet.getRow(r)
                        val rowData = mutableListOf<String>()
                        if (row != null) {
                            val colCount = row.lastCellNum.toInt()
                            for (c in 0 until colCount) {
                                val cell = row.getCell(c)
                                rowData.add(if (cell != null) getCellValueAsString(cell) else "")
                            }
                        }
                        data.add(rowData)
                    }
                    workbook.close()
                }
            }
        } catch (e: Exception) {
            Log.e("DocumentManager", "Error reading table data", e)
        }
        data
    }
}
