package com.labmate.app.editor.writer.model

import android.graphics.Color

data class WriterDocument(
    var id: String = java.util.UUID.randomUUID().toString(),
    var name: String = "Yeni Belge.docx",
    val content: MutableList<DocBlock> = mutableListOf(DocBlock.Para(Paragraph())),
    val floatingObjects: MutableList<VisualObject> = mutableListOf(),
    var pageSettings: PageSettings = PageSettings(),
    val customStyles: MutableList<DocStyle> = mutableListOf()
)

sealed class DocBlock {
    data class Para(val paragraph: Paragraph) : DocBlock()
    data class Tab(val table: Table) : DocBlock()
}

data class Paragraph(
    val runs: MutableList<TextRun> = mutableListOf(TextRun()),
    var styleId: String = "default",
    var alignment: Alignment = Alignment.LEFT,
    var lineSpacing: Float = 1.0f,
    var spacingBefore: Float = 0f,
    var spacingAfter: Float = 0f,
    var indentationLeftMm: Float = 0f,
    var indentationRightMm: Float = 0f,
    var firstLineIndentMm: Float = 0f,
    var tabStops: MutableList<TabStop> = mutableListOf(),
    var borders: MutableMap<String, BorderProperties> = mutableMapOf(),
    var backgroundColor: Int = Color.TRANSPARENT
)

data class TextRun(
    var text: String = "",
    var fontSize: Float = 12f,
    var color: Int = Color.BLACK,
    var isBold: Boolean = false,
    var isItalic: Boolean = false,
    var underlineStyle: BorderStyle = BorderStyle.NONE,
    var underlineColor: Int = Color.BLACK,
    var fontName: String = "serif",
    var baselineOffset: Float = 0f, // For sub/superscript
    var characterSpacing: Float = 0f,
    var highlightColor: Int = Color.TRANSPARENT,
    var isStrikethrough: Boolean = false,
    var isAllCaps: Boolean = false
)

enum class ParagraphStyle { 
    DEFAULT, H1, H2, H3, H4, H5, H6, BODY, QUOTE, CODE, CAPTION, FOOTNOTE 
}

enum class Alignment { LEFT, CENTER, RIGHT, JUSTIFY }

data class PageSettings(
    val widthMm: Float = 210f, 
    val heightMm: Float = 297f, 
    val marginMm: Float = 25f
)
