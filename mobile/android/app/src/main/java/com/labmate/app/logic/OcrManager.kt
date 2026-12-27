package com.labmate.app.logic

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * Offline OCR Manager using Google ML Kit Vision.
 */
object OcrManager {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /**
     * Recognizes text from a Bitmap image.
     * Operates fully on-device.
     */
    suspend fun recognizeText(bitmap: Bitmap): String {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result = recognizer.process(image).await()
            result.text
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            ""
        }
    }
}
