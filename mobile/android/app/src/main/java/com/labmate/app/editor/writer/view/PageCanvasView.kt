package com.labmate.app.editor.writer.view

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import com.labmate.app.editor.writer.model.*
import com.labmate.app.editor.writer.viewmodel.WriterViewModel

class PageCanvasView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var document: WriterDocument = WriterDocument()
    private var searchResults: List<WriterViewModel.SearchResult> = emptyList()
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint().apply { color = Color.YELLOW; alpha = 100 }
    private val pagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        alpha = 40
        maskFilter = BlurMaskFilter(10f, BlurMaskFilter.Blur.NORMAL)
    }

    // Reusable Paint objects to avoid garbage collection jank in drawing loops
    private val visualObjectPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tableBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellBgPaint = Paint()

    private var zoomFactor = 1.0f
    private val screenDensity = context.resources.displayMetrics.density
    
    // 1mm roughly equals 3.78 pixels at 96 DPI. Android uses density.
    private val mmToPx = 3.78f * screenDensity / 1.5f 

    fun setDocument(doc: WriterDocument) {
        this.document = doc
        requestLayout()
        invalidate()
    }

    fun setSearchResults(results: List<WriterViewModel.SearchResult>) {
        this.searchResults = results
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availableWidth = MeasureSpec.getSize(widthMeasureSpec)
        val pageWidth = document.pageSettings.widthMm * mmToPx * zoomFactor
        val pageHeight = document.pageSettings.heightMm * mmToPx * zoomFactor
        
        val numPages = if (document.content.isEmpty()) 1 else 1 // Simplified
        val totalHeight = (pageHeight + (16 * screenDensity)) * numPages + (32 * screenDensity)
        
        setMeasuredDimension(availableWidth, totalHeight.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#E0E0E0"))

        val pageWidth = document.pageSettings.widthMm * mmToPx * zoomFactor
        val pageHeight = document.pageSettings.heightMm * mmToPx * zoomFactor
        val startX = (width - pageWidth) / 2
        var currentY = 32 * screenDensity

        // Render Page 1
        drawPage(canvas, startX, currentY, pageWidth, pageHeight, 1)
        
        // Render Floating Objects on Top
        document.floatingObjects.forEach { obj ->
            drawVisualObject(canvas, startX + obj.x * mmToPx, currentY + obj.y * mmToPx, obj)
        }
    }

    private fun drawVisualObject(canvas: Canvas, x: Float, y: Float, obj: VisualObject) {
        val w = obj.width * mmToPx * zoomFactor
        val h = obj.height * mmToPx * zoomFactor
        
        visualObjectPaint.reset()
        visualObjectPaint.isAntiAlias = true
        
        when (obj) {
            is VisualObject.Shape -> {
                visualObjectPaint.style = Paint.Style.FILL
                visualObjectPaint.color = obj.fillColor
                canvas.drawRect(x, y, x + w, y + h, visualObjectPaint)
                // Draw stroke
                visualObjectPaint.style = Paint.Style.STROKE
                visualObjectPaint.color = obj.strokeColor
                visualObjectPaint.strokeWidth = obj.strokeWidth
                canvas.drawRect(x, y, x + w, y + h, visualObjectPaint)
            }
            is VisualObject.Image -> {
                // Placeholder for image
                visualObjectPaint.style = Paint.Style.FILL
                visualObjectPaint.color = Color.LTGRAY
                canvas.drawRect(x, y, x + w, y + h, visualObjectPaint)
                
                visualObjectPaint.color = Color.DKGRAY
                visualObjectPaint.textSize = 12 * screenDensity
                canvas.drawText("Resim", x + w/4, y + h/2, visualObjectPaint)
            }
            is VisualObject.Chart -> {
                visualObjectPaint.style = Paint.Style.FILL
                visualObjectPaint.color = Color.WHITE
                canvas.drawRect(x, y, x + w, y + h, visualObjectPaint)
                
                visualObjectPaint.style = Paint.Style.STROKE
                visualObjectPaint.color = Color.BLACK
                canvas.drawRect(x, y, x + w, y + h, visualObjectPaint)
                
                visualObjectPaint.style = Paint.Style.FILL
                visualObjectPaint.textSize = 10 * screenDensity
                canvas.drawText(obj.title, x + 5, y + 15, visualObjectPaint)
            }
        }
    }

    private fun drawPage(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, pageNum: Int) {
        // Shadow
        canvas.drawRoundRect(x + 4, y + 4, x + w + 4, y + h + 4, 8f, 8f, shadowPaint)
        // Page
        canvas.drawRect(x, y, x + w, y + h, pagePaint)

        val margin = document.pageSettings.marginMm * mmToPx * zoomFactor
        var textY = y + margin
        
        document.content.forEachIndexed { blockIndex, block ->
            when (block) {
                is DocBlock.Para -> {
                    val para = block.paragraph
                    var textX = x + margin
                    
                    // Draw highlights for search results
                    searchResults.filter { it.paraIndex == blockIndex }.forEach { res ->
                        // This is a simplified highlight calculation
                        val startX = textX + textPaint.measureText(para.runs.joinToString("") { it.text }.substring(0, res.charOffset))
                        val endX = startX + textPaint.measureText(para.runs.joinToString("") { it.text }.substring(res.charOffset, res.charOffset + res.length))
                        canvas.drawRect(startX, textY + textPaint.ascent(), endX, textY + textPaint.descent(), highlightPaint)
                    }

                    para.runs.forEach { run ->
                        applyRunStyle(run)
                        val textWidth = textPaint.measureText(run.text)
                        canvas.drawText(run.text, textX, textY, textPaint)
                        textX += textWidth
                    }
                    textY += (textPaint.descent() - textPaint.ascent()) * para.lineSpacing + 4
                }
                is DocBlock.Tab -> {
                    val table = block.table
                    textY = drawTable(canvas, x + margin, textY, w - 2 * margin, table)
                }
            }
        }
    }

    private fun drawTable(canvas: Canvas, x: Float, y: Float, availableWidth: Float, table: Table): Float {
        var currentY = y + table.marginTopMm * mmToPx
        val cellWidth = availableWidth / (table.rows.firstOrNull()?.cells?.size ?: 1)
        
        tableBorderPaint.reset()
        tableBorderPaint.isAntiAlias = true
        tableBorderPaint.style = Paint.Style.STROKE
        tableBorderPaint.strokeWidth = table.borderWidthPt * screenDensity / 2f
        tableBorderPaint.color = table.borderColor

        cellBgPaint.reset()
        cellBgPaint.style = Paint.Style.FILL

        table.rows.forEach { row ->
            var currentX = x
            val rowHeight = if (row.heightMm > 0) row.heightMm * mmToPx else 10 * mmToPx
            
            row.cells.forEach { cell ->
                // Background
                if (cell.backgroundColor != Color.TRANSPARENT || row.isHeader) {
                    cellBgPaint.color = if (row.isHeader) Color.LTGRAY else cell.backgroundColor 
                    canvas.drawRect(currentX, currentY, currentX + cellWidth, currentY + rowHeight, cellBgPaint)
                }
                
                // Border
                canvas.drawRect(currentX, currentY, currentX + cellWidth, currentY + rowHeight, tableBorderPaint)
                
                // Content (Simplified)
                currentX += cellWidth
            }
            currentY += rowHeight
        }
        
        return currentY + table.marginBottomMm * mmToPx
    }

    private fun applyRunStyle(run: TextRun) {
        textPaint.color = run.color
        textPaint.textSize = run.fontSize * screenDensity * zoomFactor
        textPaint.typeface = Typeface.create(run.fontName, 
            if (run.isBold && run.isItalic) Typeface.BOLD_ITALIC 
            else if (run.isBold) Typeface.BOLD 
            else if (run.isItalic) Typeface.ITALIC 
            else Typeface.NORMAL)
        textPaint.isUnderlineText = run.underlineStyle != BorderStyle.NONE
    }
}
