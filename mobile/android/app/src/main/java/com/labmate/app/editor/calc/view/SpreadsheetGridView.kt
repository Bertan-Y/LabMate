package com.labmate.app.editor.calc.view

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import com.labmate.app.editor.calc.model.*
import kotlin.math.max
import kotlin.math.min

class SpreadsheetGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var document: CalcDocument? = null
    private var selection: CellRange = CellRange(0, 0, 0, 0)
    
    var onCellSelected: ((Int, Int) -> Unit)? = null

    // Paints
    private val gridPaint = Paint().apply {
        color = Color.parseColor("#DDDDDD")
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }
    private val headerBgPaint = Paint().apply {
        color = Color.parseColor("#F5F5F5")
        style = Paint.Style.FILL
    }
    private val headerTextPaint = Paint().apply {
        color = Color.parseColor("#666666")
        textSize = 32f
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val cellTextPaint = Paint().apply {
        color = Color.BLACK
        textSize = 36f
        isAntiAlias = true
    }
    private val selectionPaint = Paint().apply {
        color = Color.parseColor("#222196F3")
        style = Paint.Style.FILL
    }
    private val selectionBorderPaint = Paint().apply {
        color = Color.parseColor("#2196F3")
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }
    private val activeHeaderPaint = Paint().apply {
        color = Color.parseColor("#E3F2FD")
        style = Paint.Style.FILL
    }
    private val commonBgPaint = Paint().apply {
        style = Paint.Style.FILL
    }
    private val indicatorPaint = Paint().apply {
        color = Color.parseColor("#2196F3")
        strokeWidth = 6f
    }
    
    // Reusable objects for onDraw
    private val textBounds = Rect()

    // Constants
    private val defaultColWidth = 180f
    private val defaultRowHeight = 70f
    private val headerWidth = 100f
    private val headerHeight = 60f

    // Scroll
    private var offsetX = 0f
    private var offsetY = 0f
    private val scroller = OverScroller(context)

    // Cache
    private val cellCache = LruCache<String, Bitmap>(1000)

    fun updateData(doc: CalcDocument, sel: CellRange) {
        this.document = doc
        this.selection = sel
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val doc = document ?: return
        val sheet = doc.sheets.getOrNull(doc.activeSheetIndex) ?: return

        // 1. Draw Cell Content Area
        drawCells(canvas, sheet)

        // 2. Draw Frozen Row Headers (1, 2, 3...)
        drawRowHeaders(canvas, sheet)

        // 3. Draw Frozen Column Headers (A, B, C...)
        drawColHeaders(canvas, sheet)

        // 4. Draw Corner Box
        drawCorner(canvas)
    }

    private fun drawCells(canvas: Canvas, sheet: CalcSheet) {
        canvas.save()
        canvas.clipRect(headerWidth, headerHeight, width.toFloat(), height.toFloat())
        canvas.translate(-offsetX + headerWidth, -offsetY + headerHeight)

        val startCol = getColumnAtOffset(offsetX)
        val endCol = getColumnAtOffset(offsetX + width)
        val startRow = getRowAtOffset(offsetY)
        val endRow = getRowAtOffset(offsetY + height)

        var y = getRowY(startRow, sheet)
        for (r in startRow..endRow) {
            val h = getRowHeight(r, sheet)
            var x = getColX(startCol, sheet)
            for (c in startCol..endCol) {
                val w = getColWidth(c, sheet)

                val cellAddress = getCellAddress(c, r)
                val cell = sheet.cells[cellAddress]

                // Draw background
                if (cell?.style?.backgroundColor != Color.TRANSPARENT) {
                    commonBgPaint.color = cell?.style?.backgroundColor ?: Color.TRANSPARENT
                    canvas.drawRect(x, y, x + w, y + h, commonBgPaint)
                }

                // Draw grid lines
                canvas.drawRect(x, y, x + w, y + h, gridPaint)

                // Draw text
                cell?.let {
                    val text = it.formattedValue.ifEmpty { it.rawValue }
                    if (text.isNotEmpty()) {
                        cellTextPaint.isFakeBoldText = it.style.isBold
                        cellTextPaint.textSkewX = if (it.style.isItalic) -0.25f else 0f
                        cellTextPaint.color = it.style.fontColor
                        
                        cellTextPaint.getTextBounds(text, 0, text.length, textBounds)
                        val textX = x + 10f
                        val textY = y + (h + textBounds.height()) / 2f
                        canvas.drawText(text, textX, textY, cellTextPaint)
                    }
                }
                x += w
            }
            y += h
        }

        // Draw Selection Overlay
        val selLeft = getColX(selection.startCol, sheet)
        val selTop = getRowY(selection.startRow, sheet)
        val selRight = getColX(selection.endCol, sheet) + getColWidth(selection.endCol, sheet)
        val selBottom = getRowY(selection.endRow, sheet) + getRowHeight(selection.endRow, sheet)

        canvas.drawRect(selLeft, selTop, selRight, selBottom, selectionPaint)
        canvas.drawRect(selLeft, selTop, selRight, selBottom, selectionBorderPaint)
        
        // Draw Fill Handle (small square at bottom-right of selection)
        val handleSize = 12f
        canvas.drawRect(selRight - handleSize, selBottom - handleSize, selRight, selBottom, selectionBorderPaint.apply { style = Paint.Style.FILL })
        selectionBorderPaint.style = Paint.Style.STROKE

        canvas.restore()
    }

    private fun drawColHeaders(canvas: Canvas, sheet: CalcSheet) {
        canvas.save()
        canvas.clipRect(headerWidth, 0f, width.toFloat(), headerHeight)
        canvas.translate(-offsetX + headerWidth, 0f)

        val startCol = getColumnAtOffset(offsetX)
        val endCol = getColumnAtOffset(offsetX + width)

        for (c in startCol..endCol) {
            val x = getColX(c, sheet)
            val w = getColWidth(c, sheet)
            
            val isActive = c >= selection.startCol && c <= selection.endCol
            canvas.drawRect(x, 0f, x + w, headerHeight, if (isActive) activeHeaderPaint else headerBgPaint)
            canvas.drawRect(x, 0f, x + w, headerHeight, gridPaint)
            
            canvas.drawText(getColumnName(c), x + w / 2, headerHeight / 2f + 10f, headerTextPaint)
            
            if (isActive) {
                canvas.drawLine(x, headerHeight - 3, x + w, headerHeight - 3, indicatorPaint)
            }
        }
        canvas.restore()
    }

    private fun drawRowHeaders(canvas: Canvas, sheet: CalcSheet) {
        canvas.save()
        canvas.clipRect(0f, headerHeight, headerWidth, height.toFloat())
        canvas.translate(0f, -offsetY + headerHeight)

        val startRow = getRowAtOffset(offsetY)
        val endRow = getRowAtOffset(offsetY + height)

        for (r in startRow..endRow) {
            val y = getRowY(r, sheet)
            val h = getRowHeight(r, sheet)

            val isActive = r >= selection.startRow && r <= selection.endRow
            canvas.drawRect(0f, y, headerWidth, y + h, if (isActive) activeHeaderPaint else headerBgPaint)
            canvas.drawRect(0f, y, headerWidth, y + h, gridPaint)

            canvas.drawText((r + 1).toString(), headerWidth / 2, y + h / 2f + 10f, headerTextPaint)

            if (isActive) {
                canvas.drawLine(headerWidth - 3, y, headerWidth - 3, y + h, indicatorPaint)
            }
        }
        canvas.restore()
    }

    private fun drawCorner(canvas: Canvas) {
        canvas.drawRect(0f, 0f, headerWidth, headerHeight, headerBgPaint)
        canvas.drawRect(0f, 0f, headerWidth, headerHeight, gridPaint)
    }

    // Helper functions
    private fun getColWidth(col: Int, sheet: CalcSheet) = sheet.columnWidths[col]?.toFloat() ?: defaultColWidth
    private fun getRowHeight(row: Int, sheet: CalcSheet) = sheet.rowHeights[row]?.toFloat() ?: defaultRowHeight

    private fun getColX(col: Int, sheet: CalcSheet): Float {
        if (sheet.columnWidths.isEmpty()) return col * defaultColWidth
        var x = 0f
        for (i in 0 until col) x += getColWidth(i, sheet)
        return x
    }

    private fun getRowY(row: Int, sheet: CalcSheet): Float {
        if (sheet.rowHeights.isEmpty()) return row * defaultRowHeight
        var y = 0f
        for (i in 0 until row) y += getRowHeight(i, sheet)
        return y
    }

    private fun getColumnAtOffset(offset: Float): Int {
        if (offset <= 0) return 0
        val sheet = document?.sheets?.getOrNull(document?.activeSheetIndex ?: 0) ?: return 0
        if (sheet.columnWidths.isEmpty()) return (offset / defaultColWidth).toInt()
        
        var current = 0f
        var index = 0
        while (current <= offset) {
            current += getColWidth(index, sheet)
            index++
        }
        return max(0, index - 1)
    }

    private fun getRowAtOffset(offset: Float): Int {
        if (offset <= 0) return 0
        val sheet = document?.sheets?.getOrNull(document?.activeSheetIndex ?: 0) ?: return 0
        if (sheet.rowHeights.isEmpty()) return (offset / defaultRowHeight).toInt()

        var current = 0f
        var index = 0
        while (current <= offset) {
            current += getRowHeight(index, sheet)
            index++
        }
        return max(0, index - 1)
    }

    private fun getColumnName(col: Int): String {
        var n = col
        var name = ""
        while (n >= 0) {
            name = (('A'.code + (n % 26)).toChar()) + name
            n = (n / 26) - 1
        }
        return name
    }

    private fun getCellAddress(col: Int, row: Int): String {
        return getColumnName(col) + (row + 1)
    }

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            offsetX = max(0f, offsetX + distanceX)
            offsetY = max(0f, offsetY + distanceY)
            invalidate()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            scroller.fling(offsetX.toInt(), offsetY.toInt(), -velocityX.toInt(), -velocityY.toInt(), 0, 1000000, 0, 1000000)
            postInvalidateOnAnimation()
            return true
        }

        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val r = getRowAtOffset(e.y + offsetY - headerHeight)
            val c = getColumnAtOffset(e.x + offsetX - headerWidth)
            if (e.x > headerWidth && e.y > headerHeight) {
                onCellSelected?.invoke(c, r)
                performClick()
            }
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val r = getRowAtOffset(e.y + offsetY - headerHeight)
            val c = getColumnAtOffset(e.x + offsetX - headerWidth)
            if (e.x > headerWidth && e.y > headerHeight) {
                onCellLongPressed?.invoke(c, r)
            }
        }
    })
    
    var onCellLongPressed: ((Int, Int) -> Unit)? = null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return gestureDetector.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            offsetX = scroller.currX.toFloat()
            offsetY = scroller.currY.toFloat()
            postInvalidateOnAnimation()
        }
    }
}
