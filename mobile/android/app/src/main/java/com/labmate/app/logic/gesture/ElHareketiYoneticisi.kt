package com.labmate.app.logic.gesture

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * Ön kamera üzerinden 40x30 luma (grayscale) piksel farkı analizi yaparak
 * el hareketlerini algılayan, telefon sallanmasına karşı IMU sensör bastırmalı
 * hafif ve pil dostu jest yöneticisi.
 */
class ElHareketiYoneticisi(
    private val context: Context,
    private val coroutineScope: CoroutineScope
) {
    private val siniflandirici = HareketSiniflandirici(genislik = 40, yukseklik = 30)
    private val siniflandiriciKilidi = Any()
    private val _hareketAkisi = MutableSharedFlow<ElHareketi>(extraBufferCapacity = 5)
    val hareketAkisi: SharedFlow<ElHareketi> = _hareketAkisi.asSharedFlow()

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var isRunning = false

    private val sensorManager: SensorManager? by lazy {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }

    @Volatile
    private var hareketBastirmaBitisMs: Long = 0L
    private val yercekimi = FloatArray(3)
    private var yercekimiHazir = false

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!isRunning) return
            when (event.sensor.type) {
                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    val mag = vektorBuyuklugu(event.values[0], event.values[1], event.values[2])
                    if (mag > LINEER_IVME_ESIGI) {
                        cihazHareketiBastir()
                    }
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    val alpha = 0.8f
                    if (!yercekimiHazir) {
                        yercekimi[0] = event.values[0]
                        yercekimi[1] = event.values[1]
                        yercekimi[2] = event.values[2]
                        yercekimiHazir = true
                        return
                    }
                    yercekimi[0] = alpha * yercekimi[0] + (1f - alpha) * event.values[0]
                    yercekimi[1] = alpha * yercekimi[1] + (1f - alpha) * event.values[1]
                    yercekimi[2] = alpha * yercekimi[2] + (1f - alpha) * event.values[2]
                    val lx = event.values[0] - yercekimi[0]
                    val ly = event.values[1] - yercekimi[1]
                    val lz = event.values[2] - yercekimi[2]
                    val mag = vektorBuyuklugu(lx, ly, lz)
                    if (mag > LINEER_IVME_ESIGI) {
                        cihazHareketiBastir()
                    }
                }
                Sensor.TYPE_GYROSCOPE -> {
                    val mag = vektorBuyuklugu(event.values[0], event.values[1], event.values[2])
                    if (mag > JIROSKOP_ESIGI) {
                        cihazHareketiBastir()
                    }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vibratorManager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun vektorBuyuklugu(x: Float, y: Float, z: Float): Float =
        sqrt(x * x + y * y + z * z)

    private fun cihazHareketiBastir() {
        hareketBastirmaBitisMs = System.currentTimeMillis() + HAREKET_BASTIRMA_MS
        synchronized(siniflandiriciKilidi) {
            siniflandirici.sifirla()
        }
    }

    private fun sensorleriBaslat() {
        val sm = sensorManager ?: return
        yercekimiHazir = false
        hareketBastirmaBitisMs = 0L
        try {
            val linearAcc = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            if (linearAcc != null) {
                sm.registerListener(sensorListener, linearAcc, SensorManager.SENSOR_DELAY_UI)
            } else {
                val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (acc != null) {
                    sm.registerListener(sensorListener, acc, SensorManager.SENSOR_DELAY_UI)
                }
            }
            val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            if (gyro != null) {
                sm.registerListener(sensorListener, gyro, SensorManager.SENSOR_DELAY_UI)
            }
        } catch (e: Exception) {
            Log.w("ElHareketi", "Sensör kaydı başarısız: ${e.message}")
        }
    }

    private fun sensorleriDurdur() {
        try {
            sensorManager?.unregisterListener(sensorListener)
        } catch (e: Exception) {
            Log.w("ElHareketi", "Sensör kapatma hatası: ${e.message}")
        }
        yercekimiHazir = false
        hareketBastirmaBitisMs = 0L
    }

    fun baslat(lifecycleOwner: LifecycleOwner) {
        if (isRunning) return
        isRunning = true
        synchronized(siniflandiriciKilidi) {
            siniflandirici.sifirla()
        }
        sensorleriBaslat()

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                val downsampledBuffer = ByteArray(40 * 30)

                imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                    if (!isRunning) {
                        imageProxy.close()
                        return@setAnalyzer
                    }

                    try {
                        analizEt(imageProxy, downsampledBuffer)
                    } catch (e: Exception) {
                        Log.e("ElHareketi", "Analiz hatası: ${e.message}")
                    } finally {
                        imageProxy.close()
                    }
                }

                // Ön kamerayı seç (cihazda ön kamera yoksa arka kameraya fallback yap)
                val cameraSelector = if (cameraProvider!!.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                cameraProvider!!.unbindAll()
                cameraProvider!!.bindToLifecycle(lifecycleOwner, cameraSelector, imageAnalysis)
                Log.d("ElHareketi", "El hareketi algılayıcı kamera başarıyla bağlandı.")
            } catch (e: Exception) {
                Log.e("ElHareketi", "Kamera başlatma hatası: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun durdur() {
        isRunning = false
        sensorleriDurdur()
        synchronized(siniflandiriciKilidi) {
            siniflandirici.sifirla()
        }
        try {
            cameraProvider?.unbindAll()
        } catch (e: Exception) {
            Log.e("ElHareketi", "Kamera kapatma hatası: ${e.message}")
        }
    }

    private fun analizEt(imageProxy: ImageProxy, outBuffer: ByteArray) {
        // Cihaz sallanıyorsa veya taşınıyorsa kameradan gelen kareleri bastır
        if (System.currentTimeMillis() < hareketBastirmaBitisMs) {
            return
        }

        val plane = imageProxy.planes.firstOrNull() ?: return
        val buffer = plane.buffer
        val width = imageProxy.width
        val height = imageProxy.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        val stepX = width / 40
        val stepY = height / 30

        var outIdx = 0
        for (y in 0 until 30) {
            val srcY = y * stepY
            for (x in 0 until 40) {
                // Ön kamera ayna görüntüsü (mirror) olduğu için x eksenini ters çevirerek doğal el yönü yakalanır
                val srcX = (39 - x) * stepX
                val bufferPos = srcY * rowStride + srcX * pixelStride
                if (bufferPos < buffer.limit()) {
                    outBuffer[outIdx] = buffer.get(bufferPos)
                } else {
                    outBuffer[outIdx] = 0
                }
                outIdx++
            }
        }

        val hareket = synchronized(siniflandiriciKilidi) {
            siniflandirici.kareIsle(outBuffer)
        }
        if (hareket != ElHareketi.YOK) {
            Log.d("ElHareketi", "Algılandı: $hareket")
            haptikGeriBildirim()
            coroutineScope.launch(Dispatchers.Main) {
                _hareketAkisi.emit(hareket)
            }
        }
    }

    private fun haptikGeriBildirim() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(50)
            }
        } catch (e: Exception) {
            // İzin veya donanım yoksa sessizce geç
        }
    }

    companion object {
        private const val LINEER_IVME_ESIGI = 1.8f // m/s^2
        private const val JIROSKOP_ESIGI = 1.2f    // rad/s
        private const val HAREKET_BASTIRMA_MS = 650L
    }
}
