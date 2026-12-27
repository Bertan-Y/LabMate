package com.labmate.app.editor.writer.model

import android.graphics.Color

data class Table(
    val id: String = java.util.UUID.randomUUID().toString(),
    val rows: MutableList<TableRow> = mutableListOf(),
    var widthPercent: Float = 100f,
    var alignment: Alignment = Alignment.LEFT,
    var borderStyle: BorderStyle = BorderStyle.GRID,
    var borderWidthPt: Float = 1f,
    var borderColor: Int = Color.BLACK,
    var hasHeaderRow: Boolean = false,
    var marginTopMm: Float = 5f,
    var marginBottomMm: Float = 5f
)

data class TableRow(
    val cells: MutableList<TableCell> = mutableListOf(),
    var heightMm: Float = 0f, // 0 for auto
    var isHeader: Boolean = false
)

data class TableCell(
    val paragraphs: MutableList<Paragraph> = mutableListOf(Paragraph()),
    var backgroundColor: Int = Color.TRANSPARENT,
    var columnSpan: Int = 1,
    var rowSpan: Int = 1,
    var widthWeight: Float = 1f
)

enum class BorderStyle { GRID, BOX, NONE, DASHED, DOTTED, DOUBLE }
