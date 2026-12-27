package com.labmate.app.logic.barcode

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix

object BarcodeGeneratorService {

    fun generatePlainCode(prefix: String = "SMP", index: Int): String {
        return "$prefix-${index.toString().padStart(3, '0')}"
    }

    fun generateBarcode(data: String, width: Int = 600, height: Int = 200): Bitmap? {
        return try {
            val writer = MultiFormatWriter()
            val bitMatrix: BitMatrix = writer.encode(data, BarcodeFormat.CODE_128, width, height)
            createBitmapFromMatrix(bitMatrix)
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            null
        }
    }

    fun generateQRCode(data: String, size: Int = 400): Bitmap? {
        return try {
            val writer = MultiFormatWriter()
            val bitMatrix: BitMatrix = writer.encode(data, BarcodeFormat.QR_CODE, size, size)
            createBitmapFromMatrix(bitMatrix)
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            null
        }
    }

    private fun createBitmapFromMatrix(matrix: BitMatrix): Bitmap {
        val width = matrix.width
        val height = matrix.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        return bitmap
    }
}
