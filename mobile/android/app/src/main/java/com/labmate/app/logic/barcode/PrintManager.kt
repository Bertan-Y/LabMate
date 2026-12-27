package com.labmate.app.logic.barcode

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.labmate.app.data.SampleMaster
import java.io.FileOutputStream
import java.io.IOException

class SamplePrintDocumentAdapter(
    private val context: Context,
    private val sample: SampleMaster,
    private val barcodeBitmap: Bitmap?,
    private val qrCodeBitmap: Bitmap?
) : PrintDocumentAdapter() {

    private var pdfDocument: PdfDocument? = null

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?
    ) {
        pdfDocument = PdfDocument()

        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }

        val info = PrintDocumentInfo.Builder("sample_${sample.sampleId}.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(1)
            .build()

        callback.onLayoutFinished(info, true)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback
    ) {
        val pageInfo = PdfDocument.PageInfo.Builder(300, 400, 1).create()
        val page = pdfDocument?.startPage(pageInfo) ?: return

        val canvas: Canvas = page.canvas
        val paint = Paint()
        paint.color = Color.BLACK
        paint.textSize = 16f
        paint.isFakeBoldText = true

        canvas.drawText("LABMATE SAMPLE LABEL", 20f, 30f, paint)

        paint.textSize = 14f
        paint.isFakeBoldText = false
        canvas.drawText("ID: ${sample.sampleId}", 20f, 60f, paint)
        canvas.drawText("Name: ${sample.name}", 20f, 85f, paint)
        canvas.drawText("Date: ${sample.timestamp}", 20f, 110f, paint)

        var currentY = 140f
        barcodeBitmap?.let { bitmap ->
            val scaledBitmap = Bitmap.createScaledBitmap(bitmap, 260, 80, false)
            canvas.drawBitmap(scaledBitmap, 20f, currentY, paint)
            currentY += 100f
        }

        qrCodeBitmap?.let { bitmap ->
            val scaledBitmap = Bitmap.createScaledBitmap(bitmap, 120, 120, false)
            canvas.drawBitmap(scaledBitmap, 90f, currentY, paint)
        }

        pdfDocument?.finishPage(page)

        try {
            pdfDocument?.writeTo(FileOutputStream(destination.fileDescriptor))
        } catch (e: IOException) {
            callback.onWriteFailed(e.toString())
            return
        } finally {
            pdfDocument?.close()
            pdfDocument = null
        }

        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
    }
}

object PrintHelper {
    fun printSampleLabel(context: Context, sample: SampleMaster, barcodeBitmap: Bitmap?, qrCodeBitmap: Bitmap?) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager != null) {
            val jobName = "Print Sample ${sample.sampleId}"
            printManager.print(jobName, SamplePrintDocumentAdapter(context, sample, barcodeBitmap, qrCodeBitmap), null)
        }
    }
}
