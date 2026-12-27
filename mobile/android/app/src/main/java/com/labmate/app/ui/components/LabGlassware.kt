package com.labmate.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.sin

data class LabLayer(
    val fillPercent: Float,
    val color: Color,
    val name: String = ""
)

enum class LiquidAnimation {
    NONE,   // Sadece dalga, seviye sabit
    FILL,   // 0 → 100 doldur (ilk katman için)
    DRAIN,  // 100 → 0 boşalt
    PULSE,  // ± titreme
    SYNC,   // 0↔100 sürekli döngü
}



@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
@Composable
fun LabBottle(
    modifier: Modifier = Modifier,
    layers: List<LabLayer> = emptyList(),
    animation: LiquidAnimation = LiquidAnimation.NONE,
    waveEnabled: Boolean = true,
) {
    val textMeasurer = rememberTextMeasurer()
    val waveTransition = rememberInfiniteTransition(label = "wave")
    val wavePhase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing)),
        label = "wavePhase",
    )

    val primaryColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    val stopperColor = MaterialTheme.colorScheme.primary
    val glassHighlight = Color.White.copy(alpha = 0.2f)
    // Katmanlar arası kontrast sınırı: koyu temada beyaz, açık temada siyah.
    val sinirRenk = Color(
        com.labmate.app.logic.SetupIcerikMantik.ayiriciRenkArkaplandan(
            MaterialTheme.colorScheme.background.toArgb()
        )
    )

    Canvas(modifier = modifier.clipToBounds()) {
        val w = size.width
        val h = size.height
        val sx = { x: Float -> x / 110f * w }
        val sy = { y: Float -> y / 200f * h }

        // ── Kapak ──────────────────────────────────────────
        drawRoundRect(
            color = stopperColor.copy(alpha = 0.7f),
            topLeft = Offset(sx(36f), sy(6f)),
            size = Size(sx(38f), sy(14f)),
            cornerRadius = CornerRadius(sx(5f)),
        )
        drawRoundRect(
            color = stopperColor,
            topLeft = Offset(sx(36f), sy(6f)),
            size = Size(sx(38f), sy(14f)),
            cornerRadius = CornerRadius(sx(5f)),
            style = Stroke(sx(1.2f)),
        )
        drawRoundRect(
            color = primaryColor.copy(alpha = 0.8f),
            topLeft = Offset(sx(32f), sy(18f)),
            size = Size(sx(46f), sy(10f)),
            cornerRadius = CornerRadius(sx(3f)),
        )

        // ── Boyun ──────────────────────────────────────────
        val neckPath = Path().apply {
            moveTo(sx(38f), sy(28f))
            quadraticBezierTo(sx(34f), sy(36f), sx(30f), sy(50f))
            lineTo(sx(80f), sy(50f))
            quadraticBezierTo(sx(76f), sy(36f), sx(72f), sy(28f))
            close()
        }
        drawPath(neckPath, color = primaryColor, style = Stroke(sx(1.4f)))

        // ── Gövde clip path ────────────────────────────────
        val bodyPath = Path().apply {
            moveTo(sx(38f), sy(28f))
            quadraticBezierTo(sx(32f), sy(38f), sx(28f), sy(52f))
            lineTo(sx(18f), sy(52f))
            cubicTo(sx(12f), sy(52f), sx(12f), sy(52f), sx(12f), sy(58f))
            lineTo(sx(12f), sy(178f))
            cubicTo(sx(12f), sy(188f), sx(12f), sy(188f), sx(22f), sy(188f))
            lineTo(sx(88f), sy(188f))
            cubicTo(sx(98f), sy(188f), sx(98f), sy(188f), sx(98f), sy(178f))
            lineTo(sx(98f), sy(58f))
            cubicTo(sx(98f), sy(52f), sx(98f), sy(52f), sx(92f), sy(52f))
            lineTo(sx(82f), sy(52f))
            quadraticBezierTo(sx(78f), sy(38f), sx(72f), sy(28f))
            close()
        }

        // ── Sıvı/Katmanlar (clipPath ile) ────────────────────────────
        val bodyTopY  = sy(52f)
        val bodyBotY  = sy(188f)
        val bodyFillH = bodyBotY - bodyTopY

        withTransform({ clipPath(bodyPath) }) {
            var currentBottomY = bodyBotY

            for (layer in layers) {
                val layerH = (layer.fillPercent / 100f) * bodyFillH
                if (layerH <= 0f) continue
                
                val layerTopY = currentBottomY - layerH
                val isTopLayer = layer == layers.last()
                val waveAmp = if (waveEnabled && isTopLayer) sy(4f) else 0f

                // Sıvı/Katı dikdörtgeni
                drawRect(
                    color = layer.color.copy(alpha = 0.82f),
                    topLeft = Offset(sx(12f), layerTopY + waveAmp),
                    size = Size(sx(86f), currentBottomY - layerTopY + waveAmp),
                )
                
                // Üst katman için dalga yüzeyi
                if (waveEnabled && isTopLayer) {
                    val wavePath = Path().apply {
                        moveTo(sx(12f), layerTopY)
                        val segments = 6
                        val segW = sx(86f) / segments
                        for (i in 0..segments) {
                            val px = sx(12f) + i * segW
                            val py = layerTopY + sin(wavePhase + i * 1.2f) * waveAmp
                            if (i == 0) moveTo(px, py) else lineTo(px, py)
                        }
                        lineTo(sx(98f), bodyBotY)
                        lineTo(sx(12f), bodyBotY)
                        close()
                    }
                    drawPath(wavePath, color = layer.color.copy(alpha = 0.35f))
                }

                if (layer.name.isNotBlank() &&
                    com.labmate.app.logic.SetupIcerikMantik.rozetCizilirMi(layerH.toDp().value)
                ) {
                    val rozet = com.labmate.app.logic.SetupIcerikMantik.uckHarfRozet(layer.name)
                    if (rozet.isNotEmpty()) {
                        val renkler = com.labmate.app.logic.SetupIcerikMantik.rozetRenkleri(layer.color.toArgb())
                        val rozetLayout = textMeasurer.measure(
                            rozet,
                            style = TextStyle(
                                fontSize = 10.sp,
                                color = Color(renkler.metinArgb),
                                fontWeight = FontWeight.Bold
                            )
                        )
                        val chipW = rozetLayout.size.width + sx(6f)
                        val chipH = rozetLayout.size.height + sy(3f)
                        val chipCx = sx(55f)
                        val chipCy = layerTopY + layerH / 2
                        drawRoundRect(
                            color = Color(renkler.zeminArgb),
                            topLeft = Offset(chipCx - chipW / 2, chipCy - chipH / 2),
                            size = Size(chipW, chipH),
                            cornerRadius = CornerRadius(sx(3f))
                        )
                        drawText(
                            textLayoutResult = rozetLayout,
                            topLeft = Offset(chipCx - rozetLayout.size.width / 2, chipCy - rozetLayout.size.height / 2)
                        )
                    }
                }

                // Ayırıcı çizgi (kontrast — koyu/açık tema)
                if (currentBottomY < bodyBotY) {
                    drawLine(
                        color = sinirRenk,
                        start = Offset(sx(12f), currentBottomY),
                        end = Offset(sx(98f), currentBottomY),
                        strokeWidth = sx(1.5f)
                    )
                }

                currentBottomY = layerTopY
            }
        }

        // ── Gövde çerçevesi (üstte) ────────────────────────
        drawPath(bodyPath, color = primaryColor, style = Stroke(sx(1.6f)))

        // ── Cam parlaması ──────────────────────────────────
        drawRoundRect(
            color = glassHighlight,
            topLeft = Offset(sx(17f), sy(56f)),
            size = Size(sx(7f), sy(110f)),
            cornerRadius = CornerRadius(sx(3f)),
        )

        // ── Etiket bandı ───────────────────────────────────
        drawRoundRect(
            color = glassHighlight.copy(alpha = 0.15f),
            topLeft = Offset(sx(18f), sy(148f)),
            size = Size(sx(74f), sy(22f)),
            cornerRadius = CornerRadius(sx(4f)),
        )
    }
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
@Composable
fun LabTestTube(
    modifier: Modifier = Modifier,
    layers: List<LabLayer> = emptyList(),
    animation: LiquidAnimation = LiquidAnimation.NONE,
    waveEnabled: Boolean = true,
) {
    val textMeasurer = rememberTextMeasurer()
    val waveTransition = rememberInfiniteTransition(label = "twave")
    val wavePhase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
        label = "twavePhase",
    )

    val primaryColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    val stopperColor = MaterialTheme.colorScheme.primary
    val glassHighlight = Color.White.copy(alpha = 0.2f)
    // Katmanlar arası kontrast sınırı: koyu temada beyaz, açık temada siyah.
    val sinirRenk = Color(
        com.labmate.app.logic.SetupIcerikMantik.ayiriciRenkArkaplandan(
            MaterialTheme.colorScheme.background.toArgb()
        )
    )

    Canvas(modifier = modifier.clipToBounds()) {
        val w = size.width
        val h = size.height
        val sx = { x: Float -> x / 64f * w }
        val sy = { y: Float -> y / 200f * h }

        val tubePath = Path().apply {
            moveTo(sx(14f), sy(10f))
            lineTo(sx(14f), sy(145f))
            lineTo(sx(32f), sy(185f)) // conical point
            lineTo(sx(50f), sy(145f))
            lineTo(sx(50f), sy(10f))
            close()
        }

        val tubeTopY = sy(10f)
        val tubeBotY = sy(182f)
        val tubeFillH = tubeBotY - tubeTopY

        withTransform({ clipPath(tubePath) }) {
            var currentBottomY = tubeBotY

            for (layer in layers) {
                val layerH = (layer.fillPercent / 100f) * tubeFillH
                if (layerH <= 0f) continue
                
                val layerTopY = currentBottomY - layerH
                val isTopLayer = layer == layers.last()
                val waveAmp = if (waveEnabled && isTopLayer) sy(3f) else 0f

                drawRect(
                    color = layer.color.copy(alpha = 0.82f),
                    topLeft = Offset(sx(14f), layerTopY + waveAmp),
                    size = Size(sx(36f), currentBottomY - layerTopY + waveAmp),
                )
                
                if (waveEnabled && isTopLayer) {
                    val wavePath = Path().apply {
                        val segments = 4
                        val segW = sx(36f) / segments
                        for (i in 0..segments) {
                            val px = sx(14f) + i * segW
                            val py = layerTopY + sin(wavePhase + i * 1.5f) * waveAmp
                            if (i == 0) moveTo(px, py) else lineTo(px, py)
                        }
                        lineTo(sx(50f), tubeBotY)
                        lineTo(sx(14f), tubeBotY)
                        close()
                    }
                    drawPath(wavePath, color = layer.color.copy(alpha = 0.35f))
                }

                if (layer.name.isNotBlank() &&
                    com.labmate.app.logic.SetupIcerikMantik.rozetCizilirMi(layerH.toDp().value)
                ) {
                    val rozet = com.labmate.app.logic.SetupIcerikMantik.uckHarfRozet(layer.name)
                    if (rozet.isNotEmpty()) {
                        val renkler = com.labmate.app.logic.SetupIcerikMantik.rozetRenkleri(layer.color.toArgb())
                        val rozetLayout = textMeasurer.measure(
                            rozet,
                            style = TextStyle(
                                fontSize = 10.sp,
                                color = Color(renkler.metinArgb),
                                fontWeight = FontWeight.Bold
                            )
                        )
                        val chipW = rozetLayout.size.width + sx(5f)
                        val chipH = rozetLayout.size.height + sy(2.5f)
                        val chipCx = sx(32f)
                        val chipCy = layerTopY + layerH / 2
                        drawRoundRect(
                            color = Color(renkler.zeminArgb),
                            topLeft = Offset(chipCx - chipW / 2, chipCy - chipH / 2),
                            size = Size(chipW, chipH),
                            cornerRadius = CornerRadius(sx(2f))
                        )
                        drawText(
                            textLayoutResult = rozetLayout,
                            topLeft = Offset(chipCx - rozetLayout.size.width / 2, chipCy - rozetLayout.size.height / 2)
                        )
                    }
                }

                if (currentBottomY < tubeBotY) {
                    drawLine(
                        color = sinirRenk,
                        start = Offset(sx(14f), currentBottomY),
                        end = Offset(sx(50f), currentBottomY),
                        strokeWidth = sx(1.5f)
                    )
                }

                currentBottomY = layerTopY
            }
        }

        val tubeOutline = Path().apply {
            moveTo(sx(14f), sy(10f))
            lineTo(sx(14f), sy(145f))
            lineTo(sx(32f), sy(185f)) // conical point
            lineTo(sx(50f), sy(145f))
            lineTo(sx(50f), sy(10f))
        }
        drawPath(tubeOutline, color = primaryColor, style = Stroke(sx(1.6f), cap = StrokeCap.Round))

        drawOval(
            color = primaryColor,
            topLeft = Offset(sx(14f), sy(175f)),
            size = Size(sx(36f), sy(10f)),
            style = Stroke(sx(1f)),
        )

        drawRoundRect(
            color = glassHighlight,
            topLeft = Offset(sx(17f), sy(14f)),
            size = Size(sx(5f), sy(130f)),
            cornerRadius = CornerRadius(sx(2.5f)),
        )

        drawRoundRect(
            color = stopperColor,
            topLeft = Offset(sx(10f), sy(2f)),
            size = Size(sx(44f), sy(14f)),
            cornerRadius = CornerRadius(sx(4f)),
        )
        drawRoundRect(
            color = stopperColor.copy(alpha = 0.6f),
            topLeft = Offset(sx(10f), sy(2f)),
            size = Size(sx(44f), sy(14f)),
            cornerRadius = CornerRadius(sx(4f)),
            style = Stroke(sx(1.1f)),
        )
    }
}
