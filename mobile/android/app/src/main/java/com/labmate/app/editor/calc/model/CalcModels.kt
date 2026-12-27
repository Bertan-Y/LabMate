package com.labmate.app.editor.calc.model

import android.graphics.Color

data class CalcDocument(
    var id: String = java.util.UUID.randomUUID().toString(),
    var name: String = "Yeni Tablo.xlsx",
    val sheets: MutableList<CalcSheet> = mutableListOf(CalcSheet(name = "Sayfa1")),
    var activeSheetIndex: Int = 0
)

data class CalcSheet(
    var name: String,
    val cells: MutableMap<String, CalcCell> = mutableMapOf(), // Key: "A1", "B2" etc.
    val columnWidths: MutableMap<Int, Int> = mutableMapOf(), // ColIndex -> Width in px
    val rowHeights: MutableMap<Int, Int> = mutableMapOf(), // RowIndex -> Height in px
    var frozenRows: Int = 0,
    var frozenCols: Int = 0,
    var tabColor: Int = Color.TRANSPARENT,
    var isHidden: Boolean = false
)

data class CalcCell(
    var rawValue: String = "",
    var formula: String? = null,
    var formattedValue: String = "",
    var style: CellStyle = CellStyle(),
    var comment: String? = null
)

enum class BorderStyle { NONE, THIN, MEDIUM, THICK, DOUBLE, DOTTED, DASHED }

data class CellStyle(
    var fontName: String = "Default",
    var fontSize: Float = 12f,
    var fontColor: Int = Color.BLACK,
    var backgroundColor: Int = Color.TRANSPARENT,
    var isBold: Boolean = false,
    var isItalic: Boolean = false,
    var underline: Boolean = false,
    var strikethrough: Boolean = false,
    
    var horizontalAlignment: Alignment = Alignment.LEFT,
    var verticalAlignment: VAlignment = VAlignment.CENTER,
    var rotation: Int = 0,
    var indent: Int = 0,
    var wrapText: Boolean = false,
    var shrinkToFit: Boolean = false,
    var mergeCells: Boolean = false,

    var numberFormat: String = "General",
    var decimalPlaces: Int = 2,
    var currencySymbol: String? = null,
    
    var borderTop: Int = Color.TRANSPARENT,
    var borderTopStyle: BorderStyle = BorderStyle.NONE,
    var borderBottom: Int = Color.TRANSPARENT,
    var borderBottomStyle: BorderStyle = BorderStyle.NONE,
    var borderLeft: Int = Color.TRANSPARENT,
    var borderLeftStyle: BorderStyle = BorderStyle.NONE,
    var borderRight: Int = Color.TRANSPARENT,
    var borderRightStyle: BorderStyle = BorderStyle.NONE,
    
    var pattern: Int = 0, // 0 for solid
    var patternColor: Int = Color.TRANSPARENT,
    
    var isLocked: Boolean = true,
    var hiddenFormula: Boolean = false,
    var hideInPrint: Boolean = false
)

enum class Alignment { LEFT, CENTER, RIGHT, FILL, JUSTIFY, CENTER_CONTINUOUS }
enum class VAlignment { TOP, CENTER, BOTTOM, JUSTIFY }

data class CellRange(
    val startCol: Int,
    val startRow: Int,
    val endCol: Int,
    val endRow: Int
)
