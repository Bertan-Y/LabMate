package com.labmate.app.editor.writer.model

import android.graphics.Color

sealed class VisualObject(
    open var x: Float = 0f,
    open var y: Float = 0f,
    open var width: Float = 100f,
    open var height: Float = 100f,
    open var rotation: Float = 0f,
    open var zIndex: Int = 0,
    open var wrapMode: WrapMode = WrapMode.IN_LINE
) {
    data class Image(
        override var x: Float = 0f,
        override var y: Float = 0f,
        override var width: Float = 200f,
        override var height: Float = 150f,
        var uri: String? = null,
        var brightness: Float = 0f,
        var contrast: Float = 1f,
        var grayscale: Boolean = false,
        var borderColor: Int = Color.TRANSPARENT,
        var borderWidth: Float = 0f
    ) : VisualObject()

    data class Shape(
        override var x: Float = 0f,
        override var y: Float = 0f,
        override var width: Float = 100f,
        override var height: Float = 100f,
        var type: ShapeType = ShapeType.RECTANGLE,
        var fillColor: Int = Color.BLUE,
        var strokeColor: Int = Color.BLACK,
        var strokeWidth: Float = 2f,
        var textInside: String = ""
    ) : VisualObject()

    data class Chart(
        override var x: Float = 0f,
        override var y: Float = 0f,
        override var width: Float = 300f,
        override var height: Float = 200f,
        var type: ChartType = ChartType.COLUMN,
        var title: String = "Grafik",
        var labels: List<String> = emptyList(),
        var series: List<ChartSeries> = emptyList()
    ) : VisualObject()
}

data class ChartSeries(val name: String, val values: List<Double>)

enum class WrapMode { IN_LINE, SQUARE, TIGHT, BEHIND, FRONT }

enum class ShapeType { 
    RECTANGLE, ROUNDED_RECT, CIRCLE, TRIANGLE, DIAMOND, HEXAGON, 
    ARROW_RIGHT, ARROW_LEFT, FLOW_PROCESS, FLOW_DECISION, STAR_5, CLOUD
}

enum class ChartType { COLUMN, BAR, PIE, LINE, AREA, SCATTER, RADAR }
