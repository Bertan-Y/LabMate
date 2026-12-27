package com.labmate.app.editor.writer.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

class TableGridSelector @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val maxCols = 10
    private val maxRows = 10
    private var selectedCols = 1
    private var selectedRows = 1

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.LTGRAY
    }

    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#BBDEFB") // Light blue
    }

    private val selectedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#2196F3") // Primary blue
    }

    var onGridSizeChanged: ((cols: Int, rows: Int) -> Unit)? = null

    fun getSelectedSize() = Pair(selectedCols, selectedRows)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cellW = width.toFloat() / maxCols
        val cellH = height.toFloat() / maxRows

        // Draw selection
        canvas.drawRect(0f, 0f, selectedCols * cellW, selectedRows * cellH, selectedPaint)
        canvas.drawRect(0f, 0f, selectedCols * cellW, selectedRows * cellH, selectedBorderPaint)

        // Draw grid
        for (i in 0..maxCols) {
            canvas.drawLine(i * cellW, 0f, i * cellW, height.toFloat(), gridPaint)
        }
        for (i in 0..maxRows) {
            canvas.drawLine(0f, i * cellH, width.toFloat(), i * cellH, gridPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val cellW = width.toFloat() / maxCols
                val cellH = height.toFloat() / maxRows
                
                val cols = ((event.x / cellW).toInt() + 1).coerceIn(1, maxCols)
                val rows = ((event.y / cellH).toInt() + 1).coerceIn(1, maxRows)
                
                if (cols != selectedCols || rows != selectedRows) {
                    selectedCols = cols
                    selectedRows = rows
                    onGridSizeChanged?.invoke(selectedCols, selectedRows)
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
