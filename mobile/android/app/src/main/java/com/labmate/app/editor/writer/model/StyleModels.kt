package com.labmate.app.editor.writer.model

import android.graphics.Color

data class DocStyle(
    val id: String = java.util.UUID.randomUUID().toString(),
    var name: String,
    var type: StyleType = StyleType.PARAGRAPH,
    var baseStyleId: String? = null,
    var nextStyleId: String? = null,
    var textRunProperties: TextRun = TextRun(),
    var paragraphProperties: Paragraph = Paragraph()
)

enum class StyleType { PARAGRAPH, CHARACTER, LIST, PAGE }

data class TabStop(
    var positionCm: Float,
    var alignment: TabAlignment = TabAlignment.LEFT,
    var leader: TabLeader = TabLeader.NONE
)

enum class TabAlignment { LEFT, RIGHT, CENTER, DECIMAL }
enum class TabLeader { NONE, DOT, DASH, UNDERLINE }

data class BorderProperties(
    var style: BorderStyle = BorderStyle.NONE,
    var widthPt: Float = 0.5f,
    var color: Int = Color.BLACK,
    var paddingMm: Float = 1f
)
