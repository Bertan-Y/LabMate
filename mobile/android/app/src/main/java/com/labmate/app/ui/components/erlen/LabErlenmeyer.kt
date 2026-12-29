package com.labmate.app.ui.components.erlen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.labmate.app.data.ErlenFlask
import com.labmate.app.logic.ErlenKulturMantigi
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class MikroParcacik(
    val normX: Float,       // -0.86..0.86 kesit içi yatay konum
    val normY: Float,       // 0.08..0.94 sıvı içi dikey konum
    val yaricap: Float,     // sanal px
    val faz: Float          // animasyon faz ofseti
)

/**
 * İnteraktif, gerçek kesik koni (frustum) geometrili Erlenmeyer Canvas bileşeni.
 *
 * - Sıvı yüksekliği [ErlenKulturMantigi.konikDolulukYuksekligi] ile hacimden konik yüksekliğe çevrilir.
 * - Karışım rengi [ErlenKulturMantigi.karisimRengiArgb] ile hacim ağırlıklı hesaplanır.
 * - Çalkalama RPM'ine göre dalga hızı/genliği ve son OD600'a göre türbidite/parçacık yoğunluğu uyarlanır.
 * - `%40` ideal çalışma hacmi kesikli yeşil çizgisi ve `%45+` yüksek doluluk uyarısı içerir.
 */
@OptIn(ExperimentalTextApi::class)
@Composable
fun LabErlenmeyer(
    flask: ErlenFlask,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {}
) {
    val textMeasurer = rememberTextMeasurer()

    val capacityMl = flask.capacityMl.coerceAtLeast(1.0)
    val totalVolumeMl = remember(flask.components) {
        ErlenKulturMantigi.toplamHacimMl(flask)
    }
    val fillRatio = remember(totalVolumeMl, capacityMl) {
        (totalVolumeMl / capacityMl).toFloat().coerceIn(0f, 1f)
    }
    val targetFillHeight = remember(fillRatio) {
        ErlenKulturMantigi.konikDolulukYuksekligi(
            volumeRatio = fillRatio,
            rBottom = 1.0f,
            rTop = 0.28f
        )
    }
    val animatedFillHeight by animateFloatAsState(
        targetValue = targetFillHeight,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "erlenFillHeight"
    )
    val animatedFillRatio by animateFloatAsState(
        targetValue = fillRatio,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "erlenFillRatio"
    )

    val mixColor = remember(flask.components) {
        Color(ErlenKulturMantigi.karisimRengiArgb(flask.components))
    }

    val sonOd600 = remember(flask.populationHistory, flask.odToCfuFactor) {
        ErlenKulturMantigi.hesaplaBuyumeKinetigi(
            records = flask.populationHistory,
            odToCfuFactor = flask.odToCfuFactor
        ).sonOd600 ?: 0.0
    }
    val turbidity = remember(sonOd600) {
        (sonOd600 / 2.2).toFloat().coerceIn(0f, 1f)
    }

    val rpm = flask.shakingRpm.coerceAtLeast(0)
    val waveDurationMs = remember(rpm) {
        if (rpm <= 0) 3600 else (2600 - (rpm.coerceAtMost(400) * 5.2f)).roundToInt().coerceIn(480, 2500)
    }
    val waveAmpFactor = remember(rpm) {
        if (rpm <= 0) 0.55f else (1.4f + (rpm.coerceAtMost(400) / 400f) * 4.8f)
    }

    val infiniteTransition = rememberInfiniteTransition(label = "erlenWaveTransition")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = waveDurationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "erlenWavePhase"
    )

    // Deterministik yüzen mikro-parçacıklar (flask.id'ye bağlı)
    val parcaciklar = remember(flask.id) {
        val seed = flask.id.hashCode()
        List(38) { idx ->
            val h1 = ((idx * 73 + seed * 17) and 0xFFFF) / 65535f
            val h2 = ((idx * 137 + seed * 31 + 911) and 0xFFFF) / 65535f
            val h3 = ((idx * 251 + seed * 13 + 353) and 0xFFFF) / 65535f
            MikroParcacik(
                normX = (h1 * 1.66f) - 0.83f,
                normY = 0.08f + h2 * 0.86f,
                yaricap = 1.05f + (h3 * 1.55f),
                faz = h3 * (2f * PI.toFloat())
            )
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val isDark = colorScheme.background.luminance() < 0.5f

    val glassOutlineColor = if (isDark) {
        colorScheme.onSurface.copy(alpha = 0.62f)
    } else {
        colorScheme.onSurface.copy(alpha = 0.50f)
    }
    val glassTintTop = if (isDark) {
        Color(0xFF90CAF9).copy(alpha = 0.09f)
    } else {
        Color(0xFFE3F2FD).copy(alpha = 0.34f)
    }
    val glassTintBottom = if (isDark) {
        Color(0xFF90CAF9).copy(alpha = 0.04f)
    } else {
        Color(0xFFBBDEFB).copy(alpha = 0.16f)
    }
    val stopperFill = if (isDark) Color(0xFFD7CCC8).copy(alpha = 0.82f) else Color(0xFFF3ECE4)
    val stopperStroke = if (isDark) Color(0xFFBCAAA4) else Color(0xFF9E8D7B)
    val tickColor = if (isDark) colorScheme.onSurface.copy(alpha = 0.68f) else colorScheme.onSurface.copy(alpha = 0.58f)
    val idealLineColor = if (isDark) Color(0xFF34D399) else Color(0xFF1D9E75)
    val warningColor = if (animatedFillRatio >= 0.70f) Color(0xFFE53935) else Color(0xFFEF6C00)
    val isHighFill = animatedFillRatio > 0.45f

    val a11yLabel = remember(flask.code, totalVolumeMl, capacityMl, animatedFillRatio) {
        val pct = (animatedFillRatio * 100f).roundToInt()
        "Erlen ${flask.code}, ${formatMlKisa(totalVolumeMl)} / ${formatMlKisa(capacityMl)} mililitre, yüzde $pct dolu"
    }

    Canvas(
        modifier = modifier
            .aspectRatio(190f / 225f)
            .clipToBounds()
            .semantics { contentDescription = a11yLabel }
            .clickable(onClick = onClick)
    ) {
        val w = size.width
        val h = size.height
        val sx = { x: Float -> (x / 190f) * w }
        val sy = { y: Float -> (y / 225f) * h }

        val cx = 92f
        val neckHalfW = 16.5f      // boyun yarı genişliği (rTop oranı ~0.27)
        val baseHalfW = 61f        // alt taban yarı genişliği
        val neckTopY = 34f
        val coneTopY = 74f
        val bodyBottomY = 198f

        // Taban hafif gölgesi
        drawOval(
            color = Color.Black.copy(alpha = if (isDark) 0.30f else 0.10f),
            topLeft = Offset(sx(cx - baseHalfW + 6f), sy(bodyBottomY + 2f)),
            size = Size(sx((baseHalfW - 6f) * 2f), sy(10f))
        )

        // ── 1. Pamuk Tıpa / Steril Kapak ────────────────────────────────────
        val plugPath = Path().apply {
            moveTo(sx(cx - 14f), sy(34f))
            lineTo(sx(cx - 15.5f), sy(21f))
            cubicTo(sx(cx - 16f), sy(8f), sx(cx - 6f), sy(5f), sx(cx), sy(6f))
            cubicTo(sx(cx + 6f), sy(5f), sx(cx + 16f), sy(8f), sx(cx + 15.5f), sy(21f))
            lineTo(sx(cx + 14f), sy(34f))
            close()
        }
        drawPath(path = plugPath, color = stopperFill)
        drawPath(path = plugPath, color = stopperStroke, style = Stroke(width = sx(1.3f)))
        // Pamuk tıpa doku kıvrımları
        drawArc(
            color = stopperStroke.copy(alpha = 0.45f),
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(sx(cx - 10f), sy(10f)),
            size = Size(sx(20f), sy(11f)),
            style = Stroke(width = sx(1.0f), cap = StrokeCap.Round)
        )
        drawLine(
            color = stopperStroke.copy(alpha = 0.4f),
            start = Offset(sx(cx - 11f), sy(25f)),
            end = Offset(sx(cx + 11f), sy(25f)),
            strokeWidth = sx(0.9f),
            cap = StrokeCap.Round
        )

        // ── 2. Cam Gövde Yolu (Erlenmeyer kesik koni + dar boyun) ───────────
        val bodyPath = Path().apply {
            moveTo(sx(cx - neckHalfW), sy(neckTopY))
            lineTo(sx(cx - neckHalfW), sy(coneTopY))
            lineTo(sx(cx - baseHalfW), sy(bodyBottomY - 12f))
            quadraticTo(
                sx(cx - baseHalfW - 1.5f), sy(bodyBottomY),
                sx(cx - baseHalfW + 13f), sy(bodyBottomY)
            )
            lineTo(sx(cx + baseHalfW - 13f), sy(bodyBottomY))
            quadraticTo(
                sx(cx + baseHalfW + 1.5f), sy(bodyBottomY),
                sx(cx + baseHalfW), sy(bodyBottomY - 12f)
            )
            lineTo(sx(cx + neckHalfW), sy(coneTopY))
            lineTo(sx(cx + neckHalfW), sy(neckTopY))
            close()
        }

        // Cam arka plan dolgu
        drawPath(
            path = bodyPath,
            brush = Brush.verticalGradient(
                colors = listOf(glassTintTop, glassTintBottom),
                startY = sy(neckTopY),
                endY = sy(bodyBottomY)
            )
        )

        // ── 3. Sıvı + Dalga + Türbidite + Mikro-parçacıklar ─────────────────
        if (animatedFillHeight > 0.004f) {
            val liquidTopY = bodyBottomY - (bodyBottomY - coneTopY) * animatedFillHeight
            val baseAlpha = (0.62f + turbidity * 0.32f).coerceIn(0.62f, 0.94f)
            val liquidTopColor = mixColor.copy(alpha = (baseAlpha * 0.90f).coerceIn(0.50f, 0.94f))
            val liquidBottomColor = Color(
                red = (mixColor.red * 0.84f).coerceIn(0f, 1f),
                green = (mixColor.green * 0.84f).coerceIn(0f, 1f),
                blue = (mixColor.blue * 0.84f).coerceIn(0f, 1f),
                alpha = baseAlpha
            )

            clipPath(bodyPath) {
                val amp = waveAmpFactor.coerceAtMost(
                    ((bodyBottomY - liquidTopY) * 0.28f).coerceAtLeast(0.8f)
                )

                // Arka faz dalgası (derinlik hissi)
                val backWave = Path().apply {
                    moveTo(sx(0f), sy(bodyBottomY + 4f))
                    lineTo(sx(0f), sy(liquidTopY))
                    var x = 0f
                    while (x <= 190f) {
                        val yOff = sin((x / 24f) - wavePhase + 1.4f) * (amp * 0.65f)
                        lineTo(sx(x), sy(liquidTopY + yOff))
                        x += 5f
                    }
                    lineTo(sx(190f), sy(bodyBottomY + 4f))
                    close()
                }
                drawPath(
                    path = backWave,
                    color = mixColor.copy(alpha = (baseAlpha * 0.42f).coerceIn(0.22f, 0.55f))
                )

                // Ön ana sıvı dalgası
                val frontWave = Path().apply {
                    moveTo(sx(0f), sy(bodyBottomY + 4f))
                    lineTo(sx(0f), sy(liquidTopY))
                    var x = 0f
                    while (x <= 190f) {
                        val yOff = sin((x / 22f) + wavePhase) * amp +
                            cos((x / 38f) - wavePhase * 0.7f) * (amp * 0.35f)
                        lineTo(sx(x), sy(liquidTopY + yOff))
                        x += 4f
                    }
                    lineTo(sx(190f), sy(bodyBottomY + 4f))
                    close()
                }
                drawPath(
                    path = frontWave,
                    brush = Brush.verticalGradient(
                        colors = listOf(liquidTopColor, liquidBottomColor),
                        startY = sy(liquidTopY - amp),
                        endY = sy(bodyBottomY)
                    )
                )

                // OD600 kaynaklı bulanıklık (türbidite süt/krem tabakası)
                if (turbidity > 0.04f) {
                    drawPath(
                        path = frontWave,
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFFFF8E1).copy(alpha = turbidity * 0.38f),
                                Color(0xFFEFEBE9).copy(alpha = turbidity * 0.20f)
                            ),
                            center = Offset(sx(cx), sy((liquidTopY + bodyBottomY) * 0.52f)),
                            radius = sx(baseHalfW * 1.15f)
                        )
                    )
                }

                // Yüzen mikro-parçacıklar / biyokütle tanecikleri
                val visibleParticles = (8 + (turbidity * 30f).roundToInt()).coerceIn(8, parcaciklar.size)
                val particleAlpha = (0.18f + turbidity * 0.52f).coerceIn(0.18f, 0.72f)
                val liquidDepth = (bodyBottomY - liquidTopY).coerceAtLeast(4f)
                val particleColor = if (mixColor.luminance() > 0.55f) {
                    Color(0xFF4E342E).copy(alpha = particleAlpha)
                } else {
                    Color(0xFFFFFDE7).copy(alpha = particleAlpha)
                }

                for (i in 0 until visibleParticles) {
                    val p = parcaciklar[i]
                    val py = liquidTopY + 3f + p.normY * (liquidDepth - 5f).coerceAtLeast(1f)
                    val coneProgress = ((py - coneTopY) / (bodyBottomY - coneTopY)).coerceIn(0f, 1f)
                    val halfWAtY = (neckHalfW + (baseHalfW - neckHalfW) * coneProgress) * 0.85f
                    val driftX = if (rpm > 0) sin(wavePhase + p.faz) * (1.8f + (rpm / 220f) * 2.2f) else 0f
                    val driftY = if (rpm > 0) cos(wavePhase * 0.8f + p.faz) * 1.4f else 0f
                    val px = cx + (p.normX * halfWAtY) + driftX
                    val finalY = (py + driftY).coerceIn(liquidTopY + 2f, bodyBottomY - 3f)
                    drawCircle(
                        color = particleColor,
                        radius = sx(p.yaricap * (0.75f + turbidity * 0.45f)),
                        center = Offset(sx(px), sy(finalY))
                    )
                }

                // Üst menisküs parıltı çizgisi
                val meniscusPath = Path().apply {
                    var x = 0f
                    var started = false
                    while (x <= 190f) {
                        val yOff = sin((x / 22f) + wavePhase) * amp +
                            cos((x / 38f) - wavePhase * 0.7f) * (amp * 0.35f)
                        if (!started) {
                            moveTo(sx(x), sy(liquidTopY + yOff))
                            started = true
                        } else {
                            lineTo(sx(x), sy(liquidTopY + yOff))
                        }
                        x += 4f
                    }
                }
                drawPath(
                    path = meniscusPath,
                    color = Color.White.copy(alpha = if (isDark) 0.36f else 0.55f),
                    style = Stroke(width = sx(1.6f), cap = StrokeCap.Round)
                )
            }
        }

        // ── 4. %40 İdeal Çalışma Hacmi Kesikli Yeşil Çizgisi ────────────────
        val idealH = ErlenKulturMantigi.konikDolulukYuksekligi(0.40f, rBottom = 1.0f, rTop = 0.28f)
        val idealY = bodyBottomY - (bodyBottomY - coneTopY) * idealH
        val idealConeProgress = ((idealY - coneTopY) / (bodyBottomY - coneTopY)).coerceIn(0f, 1f)
        val idealHalfW = neckHalfW + (baseHalfW - neckHalfW) * idealConeProgress
        drawLine(
            color = idealLineColor,
            start = Offset(sx(cx - idealHalfW + 3f), sy(idealY)),
            end = Offset(sx(cx + idealHalfW - 3f), sy(idealY)),
            strokeWidth = sx(1.45f),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(sx(4.5f), sx(3.2f)), 0f)
        )
        val idealLabelLayout = textMeasurer.measure(
            text = "40%",
            style = TextStyle(
                color = idealLineColor,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold
            )
        )
        drawText(
            textLayoutResult = idealLabelLayout,
            topLeft = Offset(
                sx(cx - idealHalfW - 22f).coerceAtLeast(sx(2f)),
                sy(idealY) - idealLabelLayout.size.height / 2f
            )
        )

        // ── 5. Mezür Ölçek Çizgileri (%25, %50, %75, %100 mL) ───────────────
        val tickFractions = listOf(0.25f, 0.50f, 0.75f, 1.00f)
        tickFractions.forEach { frac ->
            val hNorm = ErlenKulturMantigi.konikDolulukYuksekligi(frac, rBottom = 1.0f, rTop = 0.28f)
            val ty = bodyBottomY - (bodyBottomY - coneTopY) * hNorm
            val prog = ((ty - coneTopY) / (bodyBottomY - coneTopY)).coerceIn(0f, 1f)
            val rightWallX = cx + neckHalfW + (baseHalfW - neckHalfW) * prog
            drawLine(
                color = tickColor,
                start = Offset(sx(rightWallX - 11f), sy(ty)),
                end = Offset(sx(rightWallX - 2f), sy(ty)),
                strokeWidth = sx(1.15f),
                cap = StrokeCap.Round
            )
            val mlVal = (capacityMl * frac).roundToInt()
            val tickLabel = textMeasurer.measure(
                text = "$mlVal",
                style = TextStyle(
                    color = tickColor,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Medium
                )
            )
            val labelX = (sx(rightWallX + 3.5f)).coerceAtMost(w - tickLabel.size.width - sx(2f))
            drawText(
                textLayoutResult = tickLabel,
                topLeft = Offset(labelX, sy(ty) - tickLabel.size.height / 2f)
            )
        }

        // ── 6. Cam Gövde Kenarlığı, Dudak & Speküler Parlama ────────────────
        drawPath(
            path = bodyPath,
            color = if (isHighFill) warningColor.copy(alpha = 0.85f) else glassOutlineColor,
            style = Stroke(
                width = sx(if (isHighFill) 2.2f else 1.85f),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
        // Ağız cam dudak halkası
        drawRoundRect(
            color = glassOutlineColor.copy(alpha = 0.85f),
            topLeft = Offset(sx(cx - neckHalfW - 4.5f), sy(neckTopY - 3.5f)),
            size = Size(sx((neckHalfW + 4.5f) * 2f), sy(5.5f)),
            cornerRadius = CornerRadius(sx(3f), sx(3f)),
            style = Stroke(width = sx(1.5f))
        )

        // Sol cam parlama şeridi
        val glarePath = Path().apply {
            moveTo(sx(cx - neckHalfW + 4f), sy(coneTopY + 4f))
            lineTo(sx(cx - baseHalfW + 13f), sy(bodyBottomY - 16f))
        }
        drawPath(
            path = glarePath,
            color = Color.White.copy(alpha = if (isDark) 0.22f else 0.52f),
            style = Stroke(width = sx(3.4f), cap = StrokeCap.Round)
        )

        // Sağ ince kenar parlaması
        val rightGlare = Path().apply {
            moveTo(sx(cx + neckHalfW - 4f), sy(coneTopY + 10f))
            lineTo(sx(cx + baseHalfW - 22f), sy(bodyBottomY - 28f))
        }
        drawPath(
            path = rightGlare,
            color = Color.White.copy(alpha = if (isDark) 0.10f else 0.28f),
            style = Stroke(width = sx(1.8f), cap = StrokeCap.Round)
        )

        // ── 7. %45+ Yüksek Doluluk Görsel Uyarısı ───────────────────────────
        if (isHighFill) {
            val pctInt = (animatedFillRatio * 100f).roundToInt()
            val badgeText = textMeasurer.measure(
                text = "⚠ %$pctInt",
                style = TextStyle(
                    color = Color.White,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            val padH = sx(6f)
            val padV = sy(3f)
            val badgeW = badgeText.size.width + padH * 2f
            val badgeH = badgeText.size.height + padV * 2f
            val badgeX = (w - badgeW - sx(4f)).coerceAtLeast(sx(4f))
            val badgeY = sy(8f)
            drawRoundRect(
                color = warningColor,
                topLeft = Offset(badgeX, badgeY),
                size = Size(badgeW, badgeH),
                cornerRadius = CornerRadius(sx(6f), sx(6f))
            )
            drawText(
                textLayoutResult = badgeText,
                topLeft = Offset(badgeX + padH, badgeY + padV)
            )
        }
    }
}

private fun formatMlKisa(value: Double): String {
    if (!value.isFinite()) return "0"
    val s = String.format(Locale.US, "%.1f", value)
    return if (s.endsWith(".0")) s.dropLast(2) else s
}
