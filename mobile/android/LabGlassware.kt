package com.yourapp.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────
// RENK PALETİ — 9 sıvı rengi, doluluk oranına veya kullanıcı
// seçimine göre atanır.
// ─────────────────────────────────────────────────────────────────

val LiquidColors = listOf(
    Color(0xFF4CAF50), // Yeşil
    Color(0xFF2196F3), // Mavi
    Color(0xFFF44336), // Kırmızı
    Color(0xFFFF9800), // Turuncu
    Color(0xFF9C27B0), // Mor
    Color(0xFF00BCD4), // Turkuaz
    Color(0xFFFFC107), // Sarı
    Color(0xFFE91E63), // Pembe
    Color(0xFF607D8B), // Gri-Mavi
)

/**
 * Doluluk yüzdesine göre otomatik renk seçer.
 * 0–11% → Sarı, 12–33% → Yeşil, 34–55% → Mavi,
 * 56–77% → Turuncu, 78–100% → Kırmızı
 */
fun colorForPercent(pct: Float): Color = when {
    pct < 12f  -> LiquidColors[6] // sarı
    pct < 34f  -> LiquidColors[0] // yeşil
    pct < 56f  -> LiquidColors[1] // mavi
    pct < 78f  -> LiquidColors[3] // turuncu
    else       -> LiquidColors[2] // kırmızı
}

// ─────────────────────────────────────────────────────────────────
// ANİMASYON MODELİ
// ─────────────────────────────────────────────────────────────────

enum class LiquidAnimation {
    NONE,   // Sadece dalga, seviye sabit
    FILL,   // 0 → 100 doldur
    DRAIN,  // 100 → 0 boşalt
    PULSE,  // ±10 titreme
    SYNC,   // 0↔100 sürekli döngü
}

// ─────────────────────────────────────────────────────────────────
// ŞİŞE (BOTTLE)
// ─────────────────────────────────────────────────────────────────

/**
 * @param fillPercent  0f–100f arası doluluk (dışarıdan animate edilebilir)
 * @param liquidColor  Sıvı rengi; null ise doluluk oranına göre otomatik seçilir
 * @param animation    Dahili animasyon tipi
 * @param waveEnabled  Dalga efekti açık/kapalı
 */
@Composable
fun LabBottle(
    modifier: Modifier = Modifier,
    fillPercent: Float = 50f,
    liquidColor: Color? = null,
    animation: LiquidAnimation = LiquidAnimation.NONE,
    waveEnabled: Boolean = true,
) {
    // Dalga fazı
    val waveTransition = rememberInfiniteTransition(label = "wave")
    val wavePhase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing)),
        label = "wavePhase",
    )

    // Seviye animasyonu
    val animatedLevel = produceAnimatedLevel(
        base = fillPercent,
        animation = animation,
    )

    val color = liquidColor ?: colorForPercent(animatedLevel)

    Canvas(modifier = modifier.size(110.dp, 200.dp)) {
        val w = size.width
        val h = size.height
        val sx = { x: Float -> x / 110f * w }
        val sy = { y: Float -> y / 200f * h }

        // ── Kapak ──────────────────────────────────────────
        drawRoundRect(
            color = Color(0xFF6B8DD6),
            topLeft = Offset(sx(36f), sy(6f)),
            size = Size(sx(38f), sy(14f)),
            cornerRadius = CornerRadius(sx(5f)),
        )
        drawRoundRect(
            color = Color(0xFF4A6BC4),
            topLeft = Offset(sx(36f), sy(6f)),
            size = Size(sx(38f), sy(14f)),
            cornerRadius = CornerRadius(sx(5f)),
            style = Stroke(sx(1.2f)),
        )
        drawRoundRect(
            color = Color(0xFF7B9CE0),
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
        drawPath(neckPath, color = Color(0xFF7BA4D9), style = Stroke(sx(1.4f)))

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

        // ── Sıvı (clipPath ile) ────────────────────────────
        val bodyTopY  = sy(52f)
        val bodyBotY  = sy(188f)
        val bodyFillH = bodyBotY - bodyTopY  // 136 birim

        val liquidTopY = bodyBotY - (animatedLevel / 100f) * bodyFillH
        val waveAmp = if (waveEnabled) sy(4f) else 0f

        withTransform({ clipPath(bodyPath) }) {
            // Sıvı dikdörtgeni
            drawRect(
                color = color.copy(alpha = 0.82f),
                topLeft = Offset(sx(12f), liquidTopY + waveAmp),
                size = Size(sx(86f), bodyBotY - liquidTopY + waveAmp),
            )
            // Dalga yüzeyi
            if (waveEnabled) {
                val wavePath = Path().apply {
                    moveTo(sx(12f), liquidTopY)
                    val segments = 6
                    val segW = sx(86f) / segments
                    for (i in 0..segments) {
                        val px = sx(12f) + i * segW
                        val py = liquidTopY + sin(wavePhase + i * 1.2f) * waveAmp
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    lineTo(sx(98f), bodyBotY)
                    lineTo(sx(12f), bodyBotY)
                    close()
                }
                drawPath(wavePath, color = color.copy(alpha = 0.35f))
            }
        }

        // ── Gövde çerçevesi (üstte) ────────────────────────
        drawPath(bodyPath, color = Color(0xFF7BA4D9), style = Stroke(sx(1.6f)))

        // ── Cam parlaması ──────────────────────────────────
        drawRoundRect(
            color = Color(0x30FFFFFF),
            topLeft = Offset(sx(17f), sy(56f)),
            size = Size(sx(7f), sy(110f)),
            cornerRadius = CornerRadius(sx(3f)),
        )

        // ── Etiket bandı ───────────────────────────────────
        drawRoundRect(
            color = Color(0x33FFFFFF),
            topLeft = Offset(sx(18f), sy(148f)),
            size = Size(sx(74f), sy(22f)),
            cornerRadius = CornerRadius(sx(4f)),
        )
    }
}

// ─────────────────────────────────────────────────────────────────
// DENEY TÜPÜ (TEST TUBE)
// ─────────────────────────────────────────────────────────────────

@Composable
fun LabTestTube(
    modifier: Modifier = Modifier,
    fillPercent: Float = 50f,
    liquidColor: Color? = null,
    animation: LiquidAnimation = LiquidAnimation.NONE,
    waveEnabled: Boolean = true,
    stopperColor: Color = Color(0xFFE07070),
) {
    val waveTransition = rememberInfiniteTransition(label = "twave")
    val wavePhase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
        label = "twavePhase",
    )

    val animatedLevel = produceAnimatedLevel(
        base = fillPercent,
        animation = animation,
    )

    val color = liquidColor ?: colorForPercent(animatedLevel)

    Canvas(modifier = modifier.size(64.dp, 200.dp)) {
        val w = size.width
        val h = size.height
        val sx = { x: Float -> x / 64f * w }
        val sy = { y: Float -> y / 200f * h }

        // Clip path: tüp iç alanı
        val tubePath = Path().apply {
            moveTo(sx(14f), sy(10f))
            lineTo(sx(14f), sy(165f))
            cubicTo(sx(14f), sy(185f), sx(50f), sy(185f), sx(50f), sy(165f))
            lineTo(sx(50f), sy(10f))
            close()
        }

        // ── Sıvı ───────────────────────────────────────────
        val tubeTopY = sy(10f)
        val tubeBotY = sy(182f)
        val tubeFillH = tubeBotY - tubeTopY

        val liquidTopY = tubeBotY - (animatedLevel / 100f) * tubeFillH
        val waveAmp = if (waveEnabled) sy(3f) else 0f

        withTransform({ clipPath(tubePath) }) {
            drawRect(
                color = color.copy(alpha = 0.82f),
                topLeft = Offset(sx(14f), liquidTopY + waveAmp),
                size = Size(sx(36f), tubeBotY - liquidTopY + waveAmp),
            )
            if (waveEnabled) {
                val wavePath = Path().apply {
                    val segments = 4
                    val segW = sx(36f) / segments
                    for (i in 0..segments) {
                        val px = sx(14f) + i * segW
                        val py = liquidTopY + sin(wavePhase + i * 1.5f) * waveAmp
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    lineTo(sx(50f), tubeBotY)
                    lineTo(sx(14f), tubeBotY)
                    close()
                }
                drawPath(wavePath, color = color.copy(alpha = 0.35f))
            }
        }

        // ── Tüp çerçevesi ──────────────────────────────────
        val tubeOutline = Path().apply {
            moveTo(sx(14f), sy(10f))
            lineTo(sx(14f), sy(165f))
            cubicTo(sx(14f), sy(185f), sx(50f), sy(185f), sx(50f), sy(165f))
            lineTo(sx(50f), sy(10f))
        }
        drawPath(tubeOutline, color = Color(0xFF7BA4D9),
            style = Stroke(sx(1.6f), cap = StrokeCap.Round))

        // ── Alt elips ──────────────────────────────────────
        drawOval(
            color = Color(0xFF7BA4D9),
            topLeft = Offset(sx(14f), sy(175f)),
            size = Size(sx(36f), sy(10f)),
            style = Stroke(sx(1f)),
        )

        // ── Cam parlaması ──────────────────────────────────
        drawRoundRect(
            color = Color(0x28FFFFFF),
            topLeft = Offset(sx(17f), sy(14f)),
            size = Size(sx(5f), sy(130f)),
            cornerRadius = CornerRadius(sx(2.5f)),
        )

        // ── Tıpa ───────────────────────────────────────────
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

// ─────────────────────────────────────────────────────────────────
// ANİMASYON YARDIMCISI
// ─────────────────────────────────────────────────────────────────

@Composable
fun produceAnimatedLevel(
    base: Float,
    animation: LiquidAnimation,
): Float {
    return when (animation) {
        LiquidAnimation.NONE -> {
            // Sadece dalgalı seviye sabit
            base
        }
        LiquidAnimation.FILL -> {
            val anim = remember { Animatable(0f) }
            LaunchedEffect(Unit) { anim.animateTo(100f, tween(3000, easing = LinearEasing)) }
            anim.value
        }
        LiquidAnimation.DRAIN -> {
            val anim = remember { Animatable(100f) }
            LaunchedEffect(Unit) { anim.animateTo(0f, tween(3000, easing = LinearEasing)) }
            anim.value
        }
        LiquidAnimation.PULSE -> {
            val transition = rememberInfiniteTransition(label = "pulse")
            val v by transition.animateFloat(
                initialValue = base - 8f,
                targetValue = base + 8f,
                animationSpec = infiniteRepeatable(
                    tween(900, easing = FastOutSlowInEasing),
                    RepeatMode.Reverse,
                ),
                label = "pulseVal",
            )
            v.coerceIn(0f, 100f)
        }
        LiquidAnimation.SYNC -> {
            val transition = rememberInfiniteTransition(label = "sync")
            val v by transition.animateFloat(
                initialValue = 0f,
                targetValue = 100f,
                animationSpec = infiniteRepeatable(
                    tween(4000, easing = LinearEasing),
                    RepeatMode.Reverse,
                ),
                label = "syncVal",
            )
            v
        }
    }
}

// ─────────────────────────────────────────────────────────────────
// PREVIEW'LAR
// ─────────────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FC)
@Composable
fun PreviewBottle25() = Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    LabBottle(fillPercent = 25f)
    LabBottle(fillPercent = 50f)
    LabBottle(fillPercent = 75f)
    LabBottle(fillPercent = 100f)
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7FC)
@Composable
fun PreviewTubes() = Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    LabTestTube(fillPercent = 10f)
    LabTestTube(fillPercent = 40f)
    LabTestTube(fillPercent = 70f)
    LabTestTube(fillPercent = 100f, stopperColor = Color(0xFF9C27B0))
}

@Preview(showBackground = true, backgroundColor = 0xFF111318)
@Composable
fun PreviewDarkBottleFill() = LabBottle(
    modifier = Modifier.padding(24.dp),
    animation = LiquidAnimation.FILL,
    liquidColor = LiquidColors[1],
)

@Preview(showBackground = true, backgroundColor = 0xFF111318)
@Composable
fun PreviewDarkTubePulse() = LabTestTube(
    modifier = Modifier.padding(24.dp),
    animation = LiquidAnimation.PULSE,
    liquidColor = LiquidColors[4],
)
