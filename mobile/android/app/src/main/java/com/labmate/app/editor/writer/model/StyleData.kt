package com.labmate.app.editor.writer.model

object DefaultStyles {
    fun createDefaultStyles(): List<DocStyle> {
        return listOf(
            DocStyle(name = "Normal", type = StyleType.PARAGRAPH),
            DocStyle(name = "Başlık 1", type = StyleType.PARAGRAPH, textRunProperties = TextRun(fontSize = 24f, isBold = true)),
            DocStyle(name = "Başlık 2", type = StyleType.PARAGRAPH, textRunProperties = TextRun(fontSize = 20f, isBold = true)),
            DocStyle(name = "Başlık 3", type = StyleType.PARAGRAPH, textRunProperties = TextRun(fontSize = 18f, isBold = true)),
            DocStyle(name = "Alıntı", type = StyleType.PARAGRAPH, textRunProperties = TextRun(isItalic = true), paragraphProperties = Paragraph(indentationLeftMm = 10f)),
            DocStyle(name = "Kod", type = StyleType.PARAGRAPH, textRunProperties = TextRun(fontName = "monospace"))
        )
    }
}
