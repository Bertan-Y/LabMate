package com.labmate.app.ui.components.petri

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.PetriDish
import com.labmate.app.data.PetriIncubationStatus
import com.labmate.app.data.PetriInoculationType
import com.labmate.app.logic.PetriGeometri
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Yaygın laboratuvar petri besiyerleri için ortak hızlı seçim listesi. */
val HAZIR_PETRI_BESIYERLERI: List<String> = listOf(
    "TSA",
    "NA",
    "LB Agar",
    "Mueller-Hinton Agar",
    "Nutrient Agar",
    "Kanlı Agar",
    "MacConkey Agar",
    "EMB Agar",
    "Sabouraud Agar"
)

/** Besiyeri adına göre agar zemin renk paleti. */
fun besiyeriZemini(mediaName: String): Color {
    val m = mediaName.lowercase()
    val trimmed = m.trim()
    return when {
        "kanlı" in m || "blood agar" in m || trimmed == "blood" -> Color(0xFF7A1C1C)
        "çikolata" in m || "chocolate" in m -> Color(0xFF5D4037)
        "emb" in m || "eosin" in m -> Color(0xFF4A148C)
        "macconkey" in m || "mac conkey" in m || "macconkey" in m.replace(" ", "") -> Color(0xFFAD1457)
        "xld" in m -> Color(0xFFC62828)
        "cetrimide" in m -> Color(0xFF9E9D24)
        "tsa" in m || "tryptic" in m -> Color(0xFFD9B45A)
        trimmed == "na" || trimmed.startsWith("na ") || trimmed.startsWith("na(") ||
            "(na)" in m || "na agar" in m || "nutrient" in m -> Color(0xFFE2C675)
        "lb agar" in m || trimmed == "lb" ||
            "mueller" in m || "müller" in m || "m-h" in m || "mh agar" in m -> Color(0xFFE0C068)
        "sabouraud" in m || "sab" in m || "pda" in m || "potato" in m -> Color(0xFFF5E6C8)
        else -> Color(0xFFD7CCC8)
    }
}

/** Besiyeri ve bakteri türüne göre koloni pigment rengi. */
fun koloniRengi(mediaName: String): Color {
    val m = mediaName.lowercase()
    return when {
        "macconkey" in m -> Color(0xFFF06292) // Laktoz pozitif pembe
        "emb" in m -> Color(0xFF1B5E20)       // Metalik yeşilimsi
        "kanlı" in m || "blood" in m -> Color(0xFFECEFF1) // Açık gri/opak
        else -> Color(0xFFFFFDE7)             // Standart krem/bej
    }
}

/**
 * Modern, organik, gerçekçi ve dokunmatik etkileşimli dairesel Petri Çizimi.
 */
@Composable
fun PetriDishCanvas(
    petri: PetriDish,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis(),
    buyumeSeviyesiOverride: Float? = null,
    onElementClick: ((PetriGeometri.YerlesimElemani) -> Unit)? = null,
    onPetriClick: (() -> Unit)? = null
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    val buyumeSeviyesi = buyumeSeviyesiOverride ?: remember(
        petri.status,
        petri.incubationStartMillis,
        petri.pausedElapsedMillis,
        nowMillis
    ) {
        PetriGeometri.buyumeSeviyesi(petri, nowMillis)
    }

    val agarTabanRenk = remember(petri.mediaName) { besiyeriZemini(petri.mediaName) }
    val koloniTabanRenk = remember(petri.mediaName) { koloniRengi(petri.mediaName) }
    val tohum = remember(petri.id) { petri.id.hashCode() }

    val yerlesimElemanlari = remember(petri.agarWells, petri.antibioticDiscs) {
        val kuyular = petri.agarWells.map { it.id to (it.wellCode to (it.wellDiameterMm to it.zoneDiameterMm)) }
        val diskler = petri.antibioticDiscs.map { it.id to (it.discCode to (it.discDiameterMm to it.zoneDiameterMm)) }
        PetriGeometri.yerlesimHesapla(kuyular, diskler)
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(petri.id, yerlesimElemanlari) {
                detectTapGestures(
                    onTap = { tapOffset ->
                        val minDim = kotlin.math.min(size.width, size.height).toFloat()
                        val r = minDim / 2f - with(density) { 3.dp.toPx() }
                        if (r <= 0f) return@detectTapGestures
                        val merkez = Offset(size.width / 2f, size.height / 2f)
                        val icR = r * 0.92f

                        var bulundu: PetriGeometri.YerlesimElemani? = null
                        for (eleman in yerlesimElemanlari) {
                            val elemanX = merkez.x + PetriGeometri.mmToPx(eleman.xMm, icR)
                            val elemanY = merkez.y + PetriGeometri.mmToPx(eleman.yMm, icR)
                            val elemanR = PetriGeometri.mmToPx(eleman.capMm / 2f, icR)
                                .coerceAtLeast(with(density) { 14.dp.toPx() })
                            val dx = tapOffset.x - elemanX
                            val dy = tapOffset.y - elemanY
                            if (dx * dx + dy * dy <= elemanR * elemanR) {
                                bulundu = eleman
                                break
                            }
                        }

                        if (bulundu != null) {
                            onElementClick?.invoke(bulundu)
                        } else {
                            onPetriClick?.invoke()
                        }
                    }
                )
            }
    ) {
        val r = size.minDimension / 2f - 3.dp.toPx()
        if (r <= 0f) return@Canvas
        val merkez = Offset(size.width / 2f, size.height / 2f)
        val icR = r * 0.92f

        // 1. Çift katmanlı yumuşak ortam + düşme gölgesi (üst-sol ışık kaynağı)
        drawPetriShadows(merkez, r)

        // 2. Gerçekçi polistiren/cam kenar halkası ve iç duvar kalınlığı
        drawPetriRim(merkez, r, icR)

        // 3. Agar yüzeyi + menisküs derinlik halkası
        drawAgarSurface(merkez, icR, agarTabanRenk)

        // 4. Ekim ve üreme katmanı (agar sınırında kırpılır)
        val icPath = Path().apply {
            addOval(Rect(merkez.x - icR, merkez.y - icR, merkez.x + icR, merkez.y + icR))
        }

        clipPath(icPath) {
            cizGercekciEkim(
                ekimTipi = petri.inoculationType,
                merkez = merkez,
                yaricap = icR,
                buyume = buyumeSeviyesi,
                koloniRenk = koloniTabanRenk,
                isKontamine = petri.status == PetriIncubationStatus.CONTAMINATED,
                tohum = tohum,
                stabCount = petri.stabCount.coerceIn(1, 5)
            )

            // 5. İnhibisyon zonları (berrak agarı yumuşak geçişle ortaya çıkarır)
            for (eleman in yerlesimElemanlari) {
                val zonMm = eleman.zonMm
                val elemanMerkez = merkez + Offset(
                    PetriGeometri.mmToPx(eleman.xMm, icR),
                    PetriGeometri.mmToPx(eleman.yMm, icR)
                )

                if (zonMm != null && zonMm > 0f) {
                    val zonPx = PetriGeometri.mmToPx(zonMm / 2f, icR).coerceAtMost(icR * 1.05f)
                    drawInhibitionZone(
                        center = elemanMerkez,
                        zoneRadiusPx = zonPx,
                        agarColor = agarTabanRenk,
                        colonyColor = koloniTabanRenk,
                        zoneMm = zonMm,
                        textMeasurer = textMeasurer
                    )
                } else if (zonMm != null && zonMm == 0f) {
                    drawResistantBadge(elemanMerkez, textMeasurer)
                } else if (petri.status == PetriIncubationStatus.COMPLETED && zonMm == null) {
                    val bekleyenPx = PetriGeometri.mmToPx(eleman.capMm + 6f, icR)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.42f),
                        radius = bekleyenPx,
                        center = elemanMerkez,
                        style = Stroke(
                            width = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                        )
                    )
                }
            }
        }

        // 6. Kuyucuklar ve Diskler (üst katman)
        for (eleman in yerlesimElemanlari) {
            val elemanMerkez = merkez + Offset(
                PetriGeometri.mmToPx(eleman.xMm, icR),
                PetriGeometri.mmToPx(eleman.yMm, icR)
            )
            val capPx = PetriGeometri.mmToPx(eleman.capMm / 2f, icR).coerceIn(6.dp.toPx(), icR * 0.22f)

            if (eleman.isKuyucuk) {
                drawAgarWell(elemanMerkez, capPx, eleman.kod, textMeasurer)
            } else {
                drawAntibioticDisc(elemanMerkez, capPx, eleman.kod, textMeasurer)
            }
        }

        // 7. Cam kapak ışık yansıması (gradient alfa ile yumuşak kavis)
        drawGlassLidReflections(merkez, icR)

        // 8. Petri altına marker ile yazılmış petri kodu
        drawText(
            textMeasurer = textMeasurer,
            text = petri.code,
            topLeft = Offset(merkez.x + icR * 0.45f, merkez.y + icR * 0.65f),
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0x991565C0)
            )
        )
    }
}

/** Çift katmanlı yumuşak ortam gölgesi ve yönlü düşme gölgesi. */
private fun DrawScope.drawPetriShadows(center: Offset, radius: Float) {
    // Ortam gölgesi (ambient)
    val ambientR = radius + 7.dp.toPx()
    drawCircle(
        brush = Brush.radialGradient(
            0.78f to Color(0x24000000),
            0.92f to Color(0x10000000),
            1.0f to Color.Transparent,
            center = center + Offset(0f, 1.5.dp.toPx()),
            radius = ambientR
        ),
        radius = ambientR,
        center = center + Offset(0f, 1.5.dp.toPx())
    )

    // Yönlü düşme gölgesi (üst-sol ışıktan sağ-alta)
    val dropCenter = center + Offset(2.dp.toPx(), 4.dp.toPx())
    val dropR = radius + 5.dp.toPx()
    drawCircle(
        brush = Brush.radialGradient(
            0.72f to Color(0x2C000000),
            0.88f to Color(0x14000000),
            1.0f to Color.Transparent,
            center = dropCenter,
            radius = dropR
        ),
        radius = dropR,
        center = dropCenter
    )
}

/** Gerçekçi polistiren/cam petri kenar halkası ve iç duvar kırılması. */
private fun DrawScope.drawPetriRim(center: Offset, outerR: Float, innerR: Float) {
    // Dış polistiren gövde (üst-sol parlak rim, sağ-alt yumuşak gölge)
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color(0xFFFAFBFD),
            Color(0xFFE9EEF2),
            Color(0xFFD0D8E0)
        ),
        start = center - Offset(outerR, outerR),
        end = center + Offset(outerR, outerR)
    )
    drawCircle(brush = rimBrush, radius = outerR, center = center)

    // İnce dış kırılma konturu
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.90f),
                Color(0xFFB0BEC5),
                Color(0xFF78909C).copy(alpha = 0.75f)
            ),
            start = center - Offset(outerR, outerR),
            end = center + Offset(outerR, outerR)
        ),
        radius = outerR,
        center = center,
        style = Stroke(width = 1.2.dp.toPx())
    )

    // İç duvar kalınlığı ve ışık kırılması (konkav iç yanak)
    val wallR = (outerR + innerR) * 0.5f
    val wallThickness = (outerR - innerR).coerceAtLeast(1.5f)
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0x28000000),
                Color(0x0C000000),
                Color.White.copy(alpha = 0.55f)
            ),
            start = center - Offset(wallR, wallR),
            end = center + Offset(wallR, wallR)
        ),
        radius = wallR,
        center = center,
        style = Stroke(width = wallThickness * 0.65f)
    )

    // İç dudak ince parlak rim
    drawCircle(
        color = Color.White.copy(alpha = 0.45f),
        radius = innerR + 0.6.dp.toPx(),
        center = center,
        style = Stroke(width = 0.8.dp.toPx())
    )
}

/** Agar tabanı radial gradient + dış kenarda menisküs halkası. */
private fun DrawScope.drawAgarSurface(center: Offset, innerR: Float, agarColor: Color) {
    val lightCenter = center - Offset(innerR * 0.18f, innerR * 0.18f)
    val brightAgar = lerp(agarColor, Color.White, 0.12f)
    val deepAgar = lerp(agarColor, Color.Black, 0.14f)

    drawCircle(
        brush = Brush.radialGradient(
            0.0f to brightAgar.copy(alpha = 0.94f),
            0.65f to agarColor.copy(alpha = 0.98f),
            0.94f to deepAgar.copy(alpha = 0.99f),
            1.0f to deepAgar,
            center = lightCenter,
            radius = innerR * 1.18f
        ),
        radius = innerR,
        center = center
    )

    // Dış kenar menisküsü (agarın petri duvarına yapıştığı yüzey gerilimi halkası)
    drawCircle(
        color = Color(0x22000000),
        radius = innerR - 0.8.dp.toPx(),
        center = center,
        style = Stroke(width = 1.6.dp.toPx())
    )
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.06f),
                Color.White.copy(alpha = 0.16f)
            ),
            start = center - Offset(innerR, innerR),
            end = center + Offset(innerR, innerR)
        ),
        radius = innerR - 2.2.dp.toPx(),
        center = center,
        style = Stroke(width = 1.0.dp.toPx())
    )
}

/**
 * 3D Kubbeli Koloni Çizim Yardımcısı.
 * Yumuşak alt gölge + radial gradient kubbe + üst-sol speküler parlama + hafif agar kenar halesi.
 */
private fun DrawScope.drawColony(
    center: Offset,
    radius: Float,
    color: Color,
    alpha: Float = 1f,
    hasHalo: Boolean = true,
    embedded: Boolean = false
) {
    if (radius <= 0.35f || alpha <= 0.01f) return
    val clampedAlpha = alpha.coerceIn(0f, 1f)

    if (embedded) {
        // Agar içine gömülü derin koloni: yarı-saydam ve kenarları yumuşak
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to lerp(color, Color.White, 0.18f).copy(alpha = 0.52f * clampedAlpha),
                0.65f to color.copy(alpha = 0.38f * clampedAlpha),
                1.0f to Color.Transparent,
                center = center,
                radius = radius * 1.15f
            ),
            radius = radius * 1.15f,
            center = center
        )
        return
    }

    // 1. Hafif agar kenar halesi
    if (hasHalo && radius >= 1.4f) {
        drawCircle(
            brush = Brush.radialGradient(
                0.65f to color.copy(alpha = 0.16f * clampedAlpha),
                1.0f to Color.Transparent,
                center = center,
                radius = radius * 1.38f
            ),
            radius = radius * 1.38f,
            center = center
        )
    }

    // 2. Yumuşak alt gölge
    val shadowOffset = Offset(radius * 0.20f, radius * 0.24f)
    drawCircle(
        brush = Brush.radialGradient(
            0.45f to Color(0x40000000).copy(alpha = 0.40f * clampedAlpha),
            1.0f to Color.Transparent,
            center = center + shadowOffset,
            radius = radius * 1.25f
        ),
        radius = radius * 1.25f,
        center = center + shadowOffset
    )

    // 3. Radial gradient kubbe
    val domeHighlight = lerp(color, Color.White, 0.38f).copy(alpha = clampedAlpha)
    val domeMid = color.copy(alpha = 0.96f * clampedAlpha)
    val domeRim = lerp(color, Color.Black, 0.24f).copy(alpha = 0.92f * clampedAlpha)
    val highlightCenter = center - Offset(radius * 0.24f, radius * 0.24f)

    drawCircle(
        brush = Brush.radialGradient(
            0.0f to domeHighlight,
            0.58f to domeMid,
            0.95f to domeRim,
            1.0f to domeRim.copy(alpha = domeRim.alpha * 0.7f),
            center = highlightCenter,
            radius = radius * 1.22f
        ),
        radius = radius,
        center = center
    )

    // 4. Üst-sol küçük speküler parlama noktası
    if (radius >= 1.1f) {
        val specCenter = center - Offset(radius * 0.32f, radius * 0.32f)
        val specR = (radius * 0.26f).coerceAtLeast(0.55f)
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Color.White.copy(alpha = 0.88f * clampedAlpha),
                1.0f to Color.Transparent,
                center = specCenter,
                radius = specR
            ),
            radius = specR,
            center = specCenter
        )
    }
}

/** İnhibisyon zonu berraklaştırması, yumuşak çim kenarı ve zarif pil rozet. */
private fun DrawScope.drawInhibitionZone(
    center: Offset,
    zoneRadiusPx: Float,
    agarColor: Color,
    colonyColor: Color,
    zoneMm: Float,
    textMeasurer: androidx.compose.ui.text.TextMeasurer
) {
    // 1. Berrak agarı yumuşak geçişle ortaya çıkar
    val lightAgar = lerp(agarColor, Color.White, 0.06f)
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to lightAgar.copy(alpha = 0.98f),
            0.84f to agarColor.copy(alpha = 0.96f),
            0.96f to agarColor.copy(alpha = 0.82f),
            1.0f to agarColor.copy(alpha = 0.0f),
            center = center,
            radius = zoneRadiusPx * 1.03f
        ),
        radius = zoneRadiusPx * 1.03f,
        center = center
    )

    // 2. Kenarda ince bakteriyel çim kabartısı + hafif gölge oluğu
    drawCircle(
        color = colonyColor.copy(alpha = 0.50f),
        radius = zoneRadiusPx + 0.6.dp.toPx(),
        center = center,
        style = Stroke(width = 1.6.dp.toPx())
    )
    drawCircle(
        color = Color(0x28000000),
        radius = zoneRadiusPx,
        center = center,
        style = Stroke(width = 1.0.dp.toPx())
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.28f),
        radius = zoneRadiusPx - 0.5.dp.toPx(),
        center = center,
        style = Stroke(width = 0.7.dp.toPx())
    )

    // 3. Zarif yarı-saydam pil rozet
    val zonMetin = "${zoneMm.toInt()} mm"
    val textStyle = TextStyle(fontSize = 8.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    val layoutSonuc = textMeasurer.measure(text = zonMetin, style = textStyle)
    val padX = 5.5.dp.toPx()
    val padY = 2.dp.toPx()
    val pillW = layoutSonuc.size.width + padX * 2f
    val pillH = layoutSonuc.size.height + padY * 2f
    val pillTopLeft = Offset(
        center.x - pillW / 2f,
        center.y - zoneRadiusPx - pillH - 2.dp.toPx()
    )
    val pillRadius = CornerRadius(pillH / 2f, pillH / 2f)

    drawRoundRect(
        color = Color(0xA61E293B),
        topLeft = pillTopLeft,
        size = Size(pillW, pillH),
        cornerRadius = pillRadius
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.22f),
        topLeft = pillTopLeft,
        size = Size(pillW, pillH),
        cornerRadius = pillRadius,
        style = Stroke(width = 0.7.dp.toPx())
    )
    drawText(
        textMeasurer = textMeasurer,
        text = zonMetin,
        topLeft = Offset(pillTopLeft.x + padX, pillTopLeft.y + padY),
        style = textStyle
    )
}

/** 0 mm dirençli diskler için zarif küçük "R" rozeti. */
private fun DrawScope.drawResistantBadge(
    center: Offset,
    textMeasurer: androidx.compose.ui.text.TextMeasurer
) {
    val style = TextStyle(fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
    val layout = textMeasurer.measure("R", style)
    val padX = 4.dp.toPx()
    val padY = 1.5.dp.toPx()
    val pillW = layout.size.width + padX * 2f
    val pillH = layout.size.height + padY * 2f
    val topLeft = center + Offset(7.dp.toPx(), -14.dp.toPx())
    val corner = CornerRadius(pillH / 2f, pillH / 2f)

    drawRoundRect(
        color = Color(0xD9C62828),
        topLeft = topLeft,
        size = Size(pillW, pillH),
        cornerRadius = corner
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.30f),
        topLeft = topLeft,
        size = Size(pillW, pillH),
        cornerRadius = corner,
        style = Stroke(width = 0.6.dp.toPx())
    )
    drawText(
        textMeasurer = textMeasurer,
        text = "R",
        topLeft = Offset(topLeft.x + padX, topLeft.y + padY),
        style = style
    )
}

/** Gerçekçi agar kuyucuğu (oyuk derinliği + sıvı menisküsü + kod). */
private fun DrawScope.drawAgarWell(
    center: Offset,
    radius: Float,
    code: String,
    textMeasurer: androidx.compose.ui.text.TextMeasurer
) {
    // Dış agar oyuk dudağı (hafif kabarık kenar + gölge)
    drawCircle(
        brush = Brush.radialGradient(
            0.7f to Color(0x45000000),
            1.0f to Color.Transparent,
            center = center + Offset(0.5.dp.toPx(), 1.dp.toPx()),
            radius = radius * 1.2f
        ),
        radius = radius * 1.2f,
        center = center + Offset(0.5.dp.toPx(), 1.dp.toPx())
    )

    // Oyuk duvarı (derinlik gradyanı)
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color(0xFF1E293B),
            0.55f to Color(0xFF334155),
            0.85f to Color(0xFF64748B),
            1.0f to Color(0xFFCBD5E1),
            center = center + Offset(radius * 0.12f, radius * 0.14f),
            radius = radius
        ),
        radius = radius,
        center = center
    )

    // Sıvı menisküsü (içte hafif parlak sıvı yüzeyi yansıması)
    drawArc(
        brush = Brush.linearGradient(
            colors = listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
            start = center - Offset(radius * 0.7f, radius * 0.7f),
            end = center + Offset(radius * 0.4f, radius * 0.4f)
        ),
        startAngle = 195f,
        sweepAngle = 110f,
        useCenter = false,
        topLeft = center - Offset(radius * 0.72f, radius * 0.72f),
        size = Size(radius * 1.44f, radius * 1.44f),
        style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
    )

    val textStyle = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
    val layout = textMeasurer.measure(code, textStyle)
    drawText(
        textMeasurer = textMeasurer,
        text = code,
        topLeft = center + Offset(-layout.size.width / 2f, radius + 2.dp.toPx()),
        style = textStyle
    )
}

/** Gerçekçi selüloz filtre kağıdı antibiyotik diski. */
private fun DrawScope.drawAntibioticDisc(
    center: Offset,
    radius: Float,
    code: String,
    textMeasurer: androidx.compose.ui.text.TextMeasurer
) {
    // Yumuşak alt gölge
    drawCircle(
        brush = Brush.radialGradient(
            0.6f to Color(0x3D000000),
            1.0f to Color.Transparent,
            center = center + Offset(0.8.dp.toPx(), 1.2.dp.toPx()),
            radius = radius * 1.22f
        ),
        radius = radius * 1.22f,
        center = center + Offset(0.8.dp.toPx(), 1.2.dp.toPx())
    )

    // Filtre kağıdı yüzeyi
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to Color(0xFFFFFFFF),
            0.78f to Color(0xFFF8F9FA),
            1.0f to Color(0xFFE9ECEF),
            center = center - Offset(radius * 0.2f, radius * 0.2f),
            radius = radius * 1.1f
        ),
        radius = radius,
        center = center
    )

    // İnce filtre kağıdı iç dokusu halkası + dış kenar
    drawCircle(
        color = Color(0x14000000),
        radius = radius * 0.84f,
        center = center,
        style = Stroke(width = 0.6.dp.toPx())
    )
    drawCircle(
        color = Color(0xFFCBD5E1),
        radius = radius,
        center = center,
        style = Stroke(width = 0.8.dp.toPx())
    )

    val textStyle = TextStyle(fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0D47A1))
    val layout = textMeasurer.measure(code, textStyle)
    drawText(
        textMeasurer = textMeasurer,
        text = code,
        topLeft = center + Offset(-layout.size.width / 2f, -layout.size.height / 2f),
        style = textStyle
    )
}

/** Cam kapak üzerinde gradient alfa ile yumuşak kavisli ışık yansıması. */
private fun DrawScope.drawGlassLidReflections(center: Offset, innerR: Float) {
    val arcR = innerR * 0.94f
    val topLeft = Offset(center.x - arcR, center.y - arcR)
    val arcSize = Size(arcR * 2f, arcR * 2f)

    // Ana üst-sol yumuşak yansıma
    drawArc(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = 0.24f),
                Color.White.copy(alpha = 0.08f),
                Color.Transparent
            ),
            start = center - Offset(arcR, arcR * 0.2f),
            end = center + Offset(arcR * 0.35f, -arcR)
        ),
        startAngle = -168f,
        sweepAngle = 98f,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = Stroke(width = (innerR * 0.055f).coerceAtLeast(1.8f), cap = StrokeCap.Round)
    )

    // İkincil ince sağ-alt karşı yansıma
    drawArc(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.Transparent,
                Color.White.copy(alpha = 0.11f),
                Color.Transparent
            ),
            start = center + Offset(arcR * 0.9f, arcR * 0.1f),
            end = center + Offset(arcR * 0.2f, arcR * 0.9f)
        ),
        startAngle = 12f,
        sweepAngle = 56f,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = Stroke(width = (innerR * 0.03f).coerceAtLeast(1.0f), cap = StrokeCap.Round)
    )
}

/** Stab delme noktalarını 1..5 arası simetrik hesaplar. */
private fun stabLocations(count: Int, center: Offset, radius: Float): List<Offset> {
    return when (count.coerceIn(1, 5)) {
        1 -> listOf(center)
        2 -> listOf(
            center - Offset(radius * 0.35f, 0f),
            center + Offset(radius * 0.35f, 0f)
        )
        3 -> {
            val rUcg = radius * 0.38f
            listOf(
                center + Offset(0f, -rUcg),
                center + Offset((cos(PI / 6.0) * rUcg).toFloat(), (sin(PI / 6.0) * rUcg).toFloat()),
                center + Offset((-cos(PI / 6.0) * rUcg).toFloat(), (sin(PI / 6.0) * rUcg).toFloat())
            )
        }
        4 -> {
            val rKare = radius * 0.33f
            listOf(
                center + Offset(-rKare, -rKare),
                center + Offset(rKare, -rKare),
                center + Offset(rKare, rKare),
                center + Offset(-rKare, rKare)
            )
        }
        else -> {
            val rBes = radius * 0.36f
            listOf(
                center,
                center + Offset(-rBes, -rBes),
                center + Offset(rBes, -rBes),
                center + Offset(rBes, rBes),
                center + Offset(-rBes, rBes)
            )
        }
    }
}

/** Kapalı nokta listesini yumuşak orta-nokta quadratic eğrisiyle organik Path'e çevirir. */
private fun smoothClosedPath(points: List<Offset>): Path {
    val path = Path()
    if (points.size < 3) return path
    val n = points.size
    val firstMid = Offset((points[n - 1].x + points[0].x) * 0.5f, (points[n - 1].y + points[0].y) * 0.5f)
    path.moveTo(firstMid.x, firstMid.y)
    for (i in 0 until n) {
        val curr = points[i]
        val next = points[(i + 1) % n]
        val mid = Offset((curr.x + next.x) * 0.5f, (curr.y + next.y) * 0.5f)
        path.quadraticTo(curr.x, curr.y, mid.x, mid.y)
    }
    path.close()
    return path
}

/** Quadratic Bézier eğrisi üzerinde t ∈ [0, 1] noktasını hesaplar. */
private fun quadPoint(p0: Offset, p1: Offset, p2: Offset, t: Float): Offset {
    val u = 1f - t
    return Offset(
        u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x,
        u * u * p0.y + 2f * u * t * p1.y + t * t * p2.y
    )
}

/** Nokta listesini düz çizgi segmentleriyle açık bir Path'e çevirir. */
private fun buildPolylinePath(pts: List<Offset>): Path {
    val path = Path()
    if (pts.size < 2) return path
    path.moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) {
        path.lineTo(pts[i].x, pts[i].y)
    }
    return path
}

/** Açık nokta listesini orta-nokta quadratic eğrileriyle akıcı bir Path'e çevirir. */
private fun buildSmoothOpenPath(pts: List<Offset>): Path {
    val path = Path()
    if (pts.size < 2) return path
    path.moveTo(pts[0].x, pts[0].y)
    if (pts.size == 2) {
        path.lineTo(pts[1].x, pts[1].y)
    } else {
        for (i in 1 until pts.size - 1) {
            val mx = (pts[i].x + pts[i + 1].x) * 0.5f
            val my = (pts[i].y + pts[i + 1].y) * 0.5f
            path.quadraticTo(pts[i].x, pts[i].y, mx, my)
        }
        val last = pts.last()
        path.lineTo(last.x, last.y)
    }
    return path
}

/** Poliline boyunca sabit piksel aralıklarla nokta örnekler (`stepPx <= 0.5f` korumalı). */
private fun samplePolyline(pts: List<Offset>, stepPx: Float): List<Offset> {
    if (pts.isEmpty()) return emptyList()
    if (pts.size < 2 || stepPx <= 0.5f) return pts
    val out = ArrayList<Offset>()
    for (i in 0 until pts.size - 1) {
        val a = pts[i]
        val b = pts[i + 1]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val dist = hypot(dx, dy)
        val steps = (dist / stepPx).toInt().coerceAtLeast(1)
        for (s in 0 until steps) {
            val t = s.toFloat() / steps
            out.add(Offset(a.x + dx * t, a.y + dy * t))
        }
    }
    out.add(pts.last())
    return out
}

/** 3D kabartmalı bakteriyel şerit çizimi (alt temas gölgesi + kremsi gövde + üst speküler parlama). */
private fun DrawScope.drawBioStreak(
    path: Path,
    width: Float,
    color: Color,
    alpha: Float
) {
    val clampedAlpha = alpha.coerceIn(0f, 1f)
    val safeWidth = width.coerceAtLeast(0.8f)
    if (clampedAlpha <= 0.01f) return

    // Alt temas gölgesi
    translate(left = safeWidth * 0.16f, top = safeWidth * 0.20f) {
        drawPath(
            path = path,
            color = Color.Black.copy(alpha = 0.24f * clampedAlpha),
            style = Stroke(width = safeWidth * 1.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
    // Ana kremsi gövde
    drawPath(
        path = path,
        color = color.copy(alpha = clampedAlpha),
        style = Stroke(width = safeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    // Üst speküler parlama
    translate(left = -safeWidth * 0.10f, top = -safeWidth * 0.12f) {
        drawPath(
            path = path,
            color = Color.White.copy(alpha = 0.36f * clampedAlpha),
            style = Stroke(width = safeWidth * 0.34f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/** Azaltma ekiminin 4 bölgesi ve üst dikey eksen noktaları. */
private data class StreakZones(
    val axis: List<Offset>,
    val zone1: List<Offset>,
    val zone2: List<Offset>,
    val zone3: List<Offset>,
    val zone4: List<Offset>
)

/** 1. Çizgi Ekim: 2 eğik/dikey + 2 sağ yatay akıcı çizgi koordinatları. */
private fun lineStrokes(merkez: Offset, yaricap: Float): List<List<Offset>> {
    fun p(x: Float, y: Float) = Offset(merkez.x + x * yaricap, merkez.y + y * yaricap)
    return listOf(
        listOf(p(-0.34f, -0.24f), p(-0.48f, 0.16f), p(-0.64f, 0.56f)),
        listOf(p(0.04f, -0.80f), p(-0.04f, -0.06f), p(-0.12f, 0.68f)),
        listOf(p(0.22f, -0.34f), p(0.48f, -0.33f), p(0.74f, -0.31f)),
        listOf(p(0.18f, 0.16f), p(0.43f, 0.17f), p(0.68f, 0.19f))
    )
}

/** 2. Yayma Ekim: Merkezden dışa açılan Arşimet spirali koordinatları. */
private fun spreadSpiralPoints(merkez: Offset, yaricap: Float): List<Offset> {
    val turns = 3.55
    val steps = 200
    val startAngle = PI * 0.45
    return List(steps + 1) { i ->
        val t = i.toFloat() / steps
        val theta = startAngle + t * turns * PI * 2.0
        val r = (0.025f + 0.79f * t) * yaricap
        Offset(
            merkez.x + (cos(theta) * r).toFloat(),
            merkez.y + (sin(theta) * r).toFloat()
        )
    }
}

/** 3. Sık Ekim: Yatay (15 satır) + dikey (13 sütun) çapraz sık zikzak yolları. */
private fun denseZigzagPaths(merkez: Offset, yaricap: Float): Pair<Path, Path> {
    val limit = 0.88f
    val horizPts = ArrayList<Offset>(30)
    val hRows = 15
    for (i in 0 until hRows) {
        val yNorm = -0.82f + (1.64f * i) / (hRows - 1)
        val xSpan = sqrt((limit * limit - yNorm * yNorm).coerceAtLeast(0.01f))
        if (i % 2 == 0) {
            horizPts.add(Offset(merkez.x - xSpan * yaricap, merkez.y + yNorm * yaricap))
            horizPts.add(Offset(merkez.x + xSpan * yaricap, merkez.y + yNorm * yaricap))
        } else {
            horizPts.add(Offset(merkez.x + xSpan * yaricap, merkez.y + yNorm * yaricap))
            horizPts.add(Offset(merkez.x - xSpan * yaricap, merkez.y + yNorm * yaricap))
        }
    }

    val vertPts = ArrayList<Offset>(26)
    val vCols = 13
    for (i in 0 until vCols) {
        val xNorm = -0.78f + (1.56f * i) / (vCols - 1)
        val ySpan = sqrt((limit * limit - xNorm * xNorm).coerceAtLeast(0.01f))
        if (i % 2 == 0) {
            vertPts.add(Offset(merkez.x + xNorm * yaricap, merkez.y - ySpan * yaricap))
            vertPts.add(Offset(merkez.x + xNorm * yaricap, merkez.y + ySpan * yaricap))
        } else {
            vertPts.add(Offset(merkez.x + xNorm * yaricap, merkez.y + ySpan * yaricap))
            vertPts.add(Offset(merkez.x + xNorm * yaricap, merkez.y - ySpan * yaricap))
        }
    }

    return buildPolylinePath(horizPts) to buildPolylinePath(vertPts)
}

/** 4. Azaltma Ekim: Üst yoğun zikzak + dikey eksen → 3 seyrek bölge noktaları. */
private fun streakZonePoints(merkez: Offset, yaricap: Float): StreakZones {
    fun p(x: Float, y: Float) = Offset(merkez.x + x * yaricap, merkez.y + y * yaricap)

    val axis = listOf(p(0.0f, -0.89f), p(-0.04f, -0.02f))

    val zone1 = ArrayList<Offset>(24)
    val z1Rows = 11
    val limit = 0.86f
    for (i in 0 until z1Rows) {
        val yNorm = -0.83f + (0.75f * i) / (z1Rows - 1)
        val xSpan = sqrt((limit * limit - yNorm * yNorm).coerceAtLeast(0.02f))
        if (i % 2 == 0) {
            zone1.add(p(-xSpan, yNorm))
            zone1.add(p(xSpan, yNorm))
        } else {
            zone1.add(p(xSpan, yNorm))
            zone1.add(p(-xSpan, yNorm))
        }
    }
    val rightJoin = p(0.84f, -0.06f)
    zone1.add(rightJoin)

    val zone2 = listOf(
        rightJoin,
        p(0.62f, 0.42f),
        p(0.42f, 0.56f),
        p(0.56f, 0.22f),
        p(0.24f, 0.46f),
        p(0.36f, 0.16f),
        p(0.08f, 0.36f),
        p(0.14f, 0.12f)
    )

    val zone3 = listOf(
        p(-0.04f, 0.24f),
        p(-0.26f, 0.36f),
        p(-0.04f, 0.48f),
        p(-0.30f, 0.62f),
        p(-0.02f, 0.72f),
        p(-0.16f, 0.84f)
    )

    val zone4 = listOf(
        p(-0.78f, 0.08f),
        p(-0.66f, 0.46f),
        p(-0.56f, 0.14f),
        p(-0.44f, 0.34f),
        p(-0.28f, 0.14f),
        p(-0.18f, 0.16f)
    )

    return StreakZones(axis = axis, zone1 = zone1, zone2 = zone2, zone3 = zone3, zone4 = zone4)
}

/**
 * Ekim yöntemine ve büyüme seviyesine göre organik mikrobiyolojik üreme deseni çizimi.
 */
private fun DrawScope.cizGercekciEkim(
    ekimTipi: String,
    merkez: Offset,
    yaricap: Float,
    buyume: Float,
    koloniRenk: Color,
    isKontamine: Boolean,
    tohum: Int,
    stabCount: Int = 1
) {
    val rnd = Random(tohum)

    fun rastgeleNokta(maxFactor: Float = 0.93f): Offset {
        val aci = rnd.nextDouble() * 2.0 * PI
        val r = sqrt(rnd.nextDouble()) * (yaricap * maxFactor)
        return merkez + Offset((cos(aci) * r).toFloat(), (sin(aci) * r).toFloat())
    }

    if (buyume <= 0.01f) {
        cizSolukEkimIzi(ekimTipi, merkez, yaricap, stabCount)
        return
    }

    val opaklik = buyume.coerceIn(0.25f, 1.0f)
    val olcek = 0.35f + buyume * 0.65f

    when (ekimTipi) {
        // ── 1. LINE (Çizgi Ekim — 2 Eğik/Dikey + 2 Yatay Çizgi) ──────────────
        PetriInoculationType.LINE -> {
            val strokes = lineStrokes(merkez, yaricap)
            strokes.forEach { s ->
                // 3D kabartmalı ana üreme bandı
                drawBioStreak(buildSmoothOpenPath(s), yaricap * 0.095f * olcek, koloniRenk, 0.90f * opaklik)

                // Şerit üzerinde ve kenarlarında boncuklu 3D kubbeli koloniler
                samplePolyline(s, yaricap * 0.055f).forEach { pt ->
                    val jx = (rnd.nextFloat() - 0.5f) * yaricap * 0.055f
                    val jy = (rnd.nextFloat() - 0.5f) * yaricap * 0.055f
                    drawColony(
                        center = Offset(pt.x + jx, pt.y + jy),
                        radius = yaricap * (0.036f + rnd.nextFloat() * 0.025f) * olcek,
                        color = koloniRenk,
                        alpha = 0.97f * opaklik,
                        hasHalo = false
                    )
                }

                // Çizgi kenarlarında hafif taşmış küçük uydu koloniler
                samplePolyline(s, yaricap * 0.16f).forEach { pt ->
                    if (rnd.nextFloat() > 0.45f) {
                        val ox = (rnd.nextFloat() - 0.5f) * yaricap * 0.13f
                        val oy = (rnd.nextFloat() - 0.5f) * yaricap * 0.13f
                        drawColony(
                            center = Offset(pt.x + ox, pt.y + oy),
                            radius = yaricap * (0.022f + rnd.nextFloat() * 0.018f) * olcek,
                            color = koloniRenk,
                            alpha = 0.95f * opaklik,
                            hasHalo = true
                        )
                    }
                }
            }
        }

        // ── 2. STREAK (Azaltma Ekim — Üst Yoğun + Dikey Eksen → 3 Seyrek Bölge) ──
        PetriInoculationType.STREAK -> {
            val zones = streakZonePoints(merkez, yaricap)

            // 1. BÖLGE (Üst): Üst yarıya kırpılmış confluent parıltı + yatay şeritler + dikey merkez çizgi
            clipRect(
                left = merkez.x - yaricap,
                top = merkez.y - yaricap,
                right = merkez.x + yaricap,
                bottom = merkez.y - yaricap * 0.06f
            ) {
                val glowCenter = Offset(merkez.x, merkez.y - yaricap * 0.44f)
                drawRect(
                    brush = Brush.radialGradient(
                        0.0f to koloniRenk.copy(alpha = 0.85f * opaklik),
                        0.75f to koloniRenk.copy(alpha = 0.56f * opaklik),
                        1.0f to koloniRenk.copy(alpha = 0.15f * opaklik),
                        center = glowCenter,
                        radius = yaricap * 0.72f
                    ),
                    topLeft = Offset(merkez.x - yaricap, merkez.y - yaricap),
                    size = Size(yaricap * 2f, yaricap * 0.94f)
                )
            }
            drawBioStreak(buildPolylinePath(zones.zone1), yaricap * 0.072f * olcek, koloniRenk, 0.92f * opaklik)
            drawBioStreak(buildPolylinePath(zones.axis), yaricap * 0.068f * olcek, koloniRenk, 0.96f * opaklik)

            // 2. BÖLGE (Sağ Alt): İncelen iz + boncuklu yarı-ayrık koloniler
            drawBioStreak(buildPolylinePath(zones.zone2), yaricap * 0.044f * olcek, koloniRenk, 0.58f * opaklik)
            samplePolyline(zones.zone2, yaricap * 0.088f).forEach { pt ->
                drawColony(
                    center = Offset(
                        pt.x + (rnd.nextFloat() - 0.5f) * yaricap * 0.055f,
                        pt.y + (rnd.nextFloat() - 0.5f) * yaricap * 0.055f
                    ),
                    radius = yaricap * (0.032f + rnd.nextFloat() * 0.020f) * olcek,
                    color = koloniRenk,
                    alpha = 0.97f * opaklik,
                    hasHalo = false
                )
            }

            // 3. BÖLGE (Alt Orta): Çok soluk akıcı iz + belirgin ayrık 3D kubbeli koloniler
            drawPath(
                path = buildSmoothOpenPath(zones.zone3),
                color = koloniRenk.copy(alpha = 0.22f * opaklik),
                style = Stroke(
                    width = (yaricap * 0.020f * olcek).coerceAtLeast(1.0f),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            samplePolyline(zones.zone3, yaricap * 0.16f).forEach { pt ->
                drawColony(
                    center = Offset(
                        pt.x + (rnd.nextFloat() - 0.5f) * yaricap * 0.06f,
                        pt.y + (rnd.nextFloat() - 0.5f) * yaricap * 0.06f
                    ),
                    radius = yaricap * (0.040f + rnd.nextFloat() * 0.024f) * olcek,
                    color = koloniRenk,
                    alpha = 0.99f * opaklik,
                    hasHalo = true
                )
            }

            // 4. BÖLGE (Sol Alt): En soluk iz + iri, tam izole 3D koloniler
            drawPath(
                path = buildSmoothOpenPath(zones.zone4),
                color = koloniRenk.copy(alpha = 0.16f * opaklik),
                style = Stroke(
                    width = (yaricap * 0.016f * olcek).coerceAtLeast(0.9f),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            samplePolyline(zones.zone4, yaricap * 0.20f).forEach { pt ->
                drawColony(
                    center = Offset(
                        pt.x + (rnd.nextFloat() - 0.5f) * yaricap * 0.06f,
                        pt.y + (rnd.nextFloat() - 0.5f) * yaricap * 0.06f
                    ),
                    radius = yaricap * (0.046f + rnd.nextFloat() * 0.026f) * olcek,
                    color = koloniRenk,
                    alpha = opaklik,
                    hasHalo = true
                )
            }
        }

        // ── 3. SPREAD (Yayma Ekim — Merkezden Dışa Spiral) ───────────────────
        PetriInoculationType.SPREAD -> {
            val pts = spreadSpiralPoints(merkez, yaricap)
            drawBioStreak(buildPolylinePath(pts), yaricap * 0.068f * olcek, koloniRenk, 0.56f * opaklik)

            // Spiral boyunca içten dışa giderek belirginleşen 3D kubbeli koloniler
            val samples = samplePolyline(pts, yaricap * 0.082f)
            val totalSamples = samples.size.coerceAtLeast(1)
            val extraThreshold = 0.42f + (1f - buyume.coerceIn(0f, 1f)) * 0.30f
            samples.forEachIndexed { idx, pt ->
                val progress = idx.toFloat() / totalSamples
                val jitter = yaricap * (0.035f + progress * 0.055f)
                val jx = (rnd.nextFloat() - 0.5f) * jitter
                val jy = (rnd.nextFloat() - 0.5f) * jitter
                val colR = yaricap * (0.028f + progress * 0.015f + rnd.nextFloat() * 0.022f) * olcek
                drawColony(
                    center = Offset(pt.x + jx, pt.y + jy),
                    radius = colR,
                    color = koloniRenk,
                    alpha = 0.96f * opaklik,
                    hasHalo = progress > 0.35f
                )

                // Spiral halkaları arasında ekstra mikro koloniler
                if (rnd.nextFloat() > extraThreshold) {
                    val sx = pt.x + (rnd.nextFloat() - 0.5f) * yaricap * 0.11f
                    val sy = pt.y + (rnd.nextFloat() - 0.5f) * yaricap * 0.11f
                    drawColony(
                        center = Offset(sx, sy),
                        radius = yaricap * (0.018f + rnd.nextFloat() * 0.016f) * olcek,
                        color = koloniRenk,
                        alpha = 0.90f * opaklik,
                        hasHalo = false
                    )
                }
            }
        }

        // ── 4. DENSE_LAWN & WELL_DIFFUSION (Sık Ekim — Yatay + Dikey Çapraz Zikzak) ──
        PetriInoculationType.DENSE_LAWN, PetriInoculationType.WELL_DIFFUSION -> {
            val (horizPath, vertPath) = denseZigzagPaths(merkez, yaricap)

            // Yumuşak radial gradient confluent bakteri çimi tabanı
            val lawnCenter = merkez - Offset(yaricap * 0.12f, yaricap * 0.12f)
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to koloniRenk.copy(alpha = 0.78f * opaklik),
                    0.84f to koloniRenk.copy(alpha = 0.70f * opaklik),
                    0.96f to koloniRenk.copy(alpha = 0.45f * opaklik),
                    1.0f to Color.Transparent,
                    center = lawnCenter,
                    radius = yaricap * 0.96f
                ),
                radius = yaricap * 0.95f,
                center = merkez
            )

            // Yatay + dikey çapraz sık ekim kabartıları (eküvyon/öze izi dokusu)
            drawBioStreak(horizPath, yaricap * 0.062f * olcek, koloniRenk, 0.62f * opaklik)
            drawBioStreak(vertPath, yaricap * 0.062f * olcek, koloniRenk, 0.62f * opaklik)

            // Yüzeyde 110 adet mikro kadife koloni / parlama beneği
            repeat(110) {
                val a = rnd.nextDouble() * 2.0 * PI
                val d = sqrt(rnd.nextDouble()).toFloat() * yaricap * 0.89f
                val pt = merkez + Offset((cos(a) * d).toFloat(), (sin(a) * d).toFloat())
                val cr = yaricap * (0.014f + rnd.nextFloat() * 0.020f) * olcek
                if (rnd.nextFloat() > 0.55f) {
                    drawColony(
                        center = pt,
                        radius = cr,
                        color = koloniRenk,
                        alpha = 0.62f * opaklik,
                        hasHalo = false
                    )
                } else {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.22f * opaklik),
                        radius = cr,
                        center = pt
                    )
                }
            }
        }

        // ── 4. POUR (Dökme Ekim - Derin Gömülü + Yüzey Kolonileri) ───────────
        PetriInoculationType.POUR -> {
            // Agar içine gömülü yarı-saydam yumuşak derin koloniler
            val gomuluSayisi = (60 * buyume).toInt().coerceAtLeast(18)
            repeat(gomuluSayisi) {
                val pt = rastgeleNokta(0.93f)
                val cR = (2.4f + rnd.nextFloat() * 2.8f) * olcek
                drawColony(
                    center = pt,
                    radius = cR,
                    color = koloniRenk,
                    alpha = opaklik,
                    embedded = true
                )
            }

            // Merkezde garantili yüzey kolonileri
            for (i in 0..5) {
                val a = i * (2.0 * PI / 6.0)
                val r = rnd.nextDouble(0.0, yaricap * 0.15)
                val pt = merkez + Offset((cos(a) * r).toFloat(), (sin(a) * r).toFloat())
                drawColony(
                    center = pt,
                    radius = (2.1f + rnd.nextFloat() * 1.7f) * olcek,
                    color = koloniRenk,
                    alpha = opaklik
                )
            }

            // Tüm yüzeyde 3D kubbeli yüzey kolonileri
            val yuzeySayisi = (48 * buyume).toInt().coerceAtLeast(14)
            repeat(yuzeySayisi) {
                val pt = rastgeleNokta(0.92f)
                drawColony(
                    center = pt,
                    radius = (1.8f + rnd.nextFloat() * 2.2f) * olcek,
                    color = koloniRenk,
                    alpha = opaklik
                )
            }
        }

        // ── 5. SPOT (6 Simetrik Damlatma Adacığı) ────────────────────────────
        PetriInoculationType.SPOT -> {
            val spotSayisi = 6
            val spotYaricap = yaricap * 0.55f
            val sR = yaricap * 0.135f * olcek

            for (i in 0 until spotSayisi) {
                val aci = -PI / 2.0 + (2.0 * PI * i / spotSayisi)
                val pt = merkez + Offset((cos(aci) * spotYaricap).toFloat(), (sin(aci) * spotYaricap).toFloat())

                if (i % 2 == 0) {
                    // Yoğun birleşik kubbeli koloni adacığı
                    drawColony(center = pt, radius = sR, color = koloniRenk, alpha = opaklik, hasHalo = true)
                } else {
                    // Seyreltilmiş mikro-koloniler damla bölgesi
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to koloniRenk.copy(alpha = 0.22f * opaklik),
                            0.85f to koloniRenk.copy(alpha = 0.12f * opaklik),
                            1.0f to Color.Transparent,
                            center = pt,
                            radius = sR
                        ),
                        radius = sR,
                        center = pt
                    )
                    drawCircle(
                        color = Color(0x16000000),
                        radius = sR * 0.96f,
                        center = pt,
                        style = Stroke(width = 0.7.dp.toPx())
                    )

                    for (t in 0 until 30) {
                        val tAci = rnd.nextDouble() * 2.0 * PI
                        val tR = sqrt(rnd.nextDouble()).toFloat() * (sR * 0.86f)
                        val tPt = pt + Offset((cos(tAci) * tR).toFloat(), (sin(tAci) * tR).toFloat())
                        drawColony(
                            center = tPt,
                            radius = (1.3f + rnd.nextFloat() * 1.4f) * olcek,
                            color = koloniRenk,
                            alpha = opaklik * 0.94f,
                            hasHalo = false
                        )
                    }
                }
            }
        }

        // ── 6. STAB (Delme Ekim) ─────────────────────────────────────────────
        PetriInoculationType.STAB -> {
            val count = stabCount.coerceIn(1, 5)
            val delikKonumlari = stabLocations(count, merkez, yaricap)
            val delikR = (if (count == 1) yaricap * 0.20f else yaricap * 0.14f) * olcek

            for (pt in delikKonumlari) {
                // Dış difüzyon / motility halesi
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            koloniRenk.copy(alpha = 0.55f * opaklik),
                            koloniRenk.copy(alpha = 0.34f * opaklik),
                            koloniRenk.copy(alpha = 0.14f * opaklik),
                            Color.Transparent
                        ),
                        center = pt,
                        radius = delikR * 2.5f
                    ),
                    radius = delikR * 2.5f,
                    center = pt
                )

                // Kabarık kremsi yaka kubbesi
                drawColony(center = pt, radius = delikR, color = koloniRenk, alpha = opaklik * 0.96f, hasHalo = false)

                // Merkez iğne giriş krateri
                val kraterR = delikR * 0.34f
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to Color(0xFF1A202C),
                        0.75f to Color(0xFF334155),
                        1.0f to Color(0x55000000),
                        center = pt,
                        radius = kraterR
                    ),
                    radius = kraterR,
                    center = pt
                )
            }
        }

        // ── 7. SPLASH (Sıçratma Ekim - Yumuşak Havuz ve Kavisli Tendriller) ────
        PetriInoculationType.SPLASH -> {
            val anaMerkez = merkez + Offset(yaricap * 0.06f, yaricap * 0.05f)
            val havuzR = yaricap * 0.22f * olcek

            // Organik dalgalı kenarlı kapalı havuz noktaları -> smoothClosedPath
            val lobSayisi = 18
            val havuzNoktalar = (0 until lobSayisi).map { i ->
                val aci = i * (2.0 * PI / lobSayisi)
                val dalga = 1.0f + 0.22f * sin(aci * 3.0).toFloat() + 0.15f * cos(aci * 5.0).toFloat() + 0.07f * sin(aci * 7.0).toFloat()
                val r = havuzR * dalga
                anaMerkez + Offset((cos(aci) * r).toFloat(), (sin(aci) * r).toFloat())
            }
            val havuzPath = smoothClosedPath(havuzNoktalar)

            // Havuz altı yumuşak gölge + 3D dolgulu havuz
            drawPath(havuzPath, Color(0x36000000))
            drawPath(
                havuzPath,
                Brush.radialGradient(
                    0.0f to lerp(koloniRenk, Color.White, 0.30f).copy(alpha = opaklik),
                    0.7f to koloniRenk.copy(alpha = 0.96f * opaklik),
                    1.0f to lerp(koloniRenk, Color.Black, 0.18f).copy(alpha = 0.92f * opaklik),
                    center = anaMerkez - Offset(havuzR * 0.2f, havuzR * 0.2f),
                    radius = havuzR * 1.4f
                )
            )

            // Kavisli quadraticTo sıçrama kolları (tendrils)
            val kolSayisi = 24
            for (i in 0 until kolSayisi) {
                val aci = i * (2.0 * PI / kolSayisi) + rnd.nextDouble(-0.07, 0.07)
                val yonCarpani = when {
                    aci in (PI * 0.9)..(PI * 1.5) -> 1.32f
                    aci in (PI * 1.8)..(2.0 * PI) || aci in 0.0..(PI * 0.3) -> 1.22f
                    else -> 1.0f
                }
                val kolBaslangicR = havuzR * 0.82f
                val kolBitisR = yaricap * (0.40f + rnd.nextFloat() * 0.36f) * yonCarpani.coerceAtMost(0.90f)
                val bukum = rnd.nextDouble(-0.18, 0.18)

                val p0 = anaMerkez + Offset((cos(aci) * kolBaslangicR).toFloat(), (sin(aci) * kolBaslangicR).toFloat())
                val p2 = anaMerkez + Offset((cos(aci + bukum * 0.6) * kolBitisR).toFloat(), (sin(aci + bukum * 0.6) * kolBitisR).toFloat())
                val midR = (kolBaslangicR + kolBitisR) * 0.52f
                val ctrl = anaMerkez + Offset((cos(aci - bukum) * midR).toFloat(), (sin(aci - bukum) * midR).toFloat())

                val kolKalinlik = (3.2.dp.toPx() * olcek * (0.75f + rnd.nextFloat() * 0.45f)).coerceAtLeast(1.4f)
                val tendrilPath = Path().apply {
                    moveTo(p0.x, p0.y)
                    quadraticTo(ctrl.x, ctrl.y, p2.x, p2.y)
                }
                drawPath(tendrilPath, koloniRenk.copy(alpha = opaklik * 0.86f), style = Stroke(width = kolKalinlik, cap = StrokeCap.Round))
                drawPath(tendrilPath, Color.White.copy(alpha = 0.28f * opaklik), style = Stroke(width = kolKalinlik * 0.35f, cap = StrokeCap.Round))

                // Kol ucunda damlacık kolonileri
                val damlaAdet = rnd.nextInt(2, 4)
                for (d in 1..damlaAdet) {
                    val dR = kolBitisR + rnd.nextFloat() * (yaricap * 0.14f)
                    if (dR < yaricap * 0.93f) {
                        val dPt = anaMerkez + Offset(
                            (cos(aci + bukum * 0.6 + rnd.nextDouble(-0.08, 0.08)) * dR).toFloat(),
                            (sin(aci + bukum * 0.6 + rnd.nextDouble(-0.08, 0.08)) * dR).toFloat()
                        )
                        drawColony(
                            center = dPt,
                            radius = (1.5f + rnd.nextFloat() * 1.6f) * olcek,
                            color = koloniRenk,
                            alpha = opaklik * 0.92f,
                            hasHalo = false
                        )
                    }
                }
            }

            // Uydu damlacıklar ve izole koloniler
            repeat(55) {
                val aci = rnd.nextDouble() * 2.0 * PI
                val r = havuzR * 1.15f + sqrt(rnd.nextDouble()).toFloat() * (yaricap * 0.91f - havuzR * 1.15f)
                val pt = anaMerkez + Offset((cos(aci) * r).toFloat(), (sin(aci) * r).toFloat())
                drawColony(
                    center = pt,
                    radius = (1.6f + rnd.nextFloat() * 2.2f) * olcek,
                    color = koloniRenk,
                    alpha = opaklik
                )
            }

            // En dış halkada iri tekil damla kolonileri
            val iriDamlaSayisi = 10
            for (i in 0 until iriDamlaSayisi) {
                val aci = i * (2.0 * PI / iriDamlaSayisi) + rnd.nextDouble(-0.2, 0.2)
                val r = yaricap * (0.74f + rnd.nextFloat() * 0.17f)
                val pt = anaMerkez + Offset((cos(aci) * r).toFloat(), (sin(aci) * r).toFloat())
                drawColony(
                    center = pt,
                    radius = (3.1f + rnd.nextFloat() * 1.7f) * olcek,
                    color = koloniRenk,
                    alpha = opaklik
                )
            }
        }

        // ── 8. OTHER / Fallback ──────────────────────────────────────────────
        else -> {
            repeat(22) {
                val pt = rastgeleNokta(0.90f)
                val cR = yaricap * (0.048f + rnd.nextFloat() * 0.065f) * olcek
                drawColony(center = pt, radius = cR, color = koloniRenk, alpha = opaklik)
                repeat(3) {
                    val a = rnd.nextDouble() * 2.0 * PI
                    val d = cR * (1.45f + rnd.nextFloat() * 0.9f)
                    drawColony(
                        center = pt + Offset((cos(a) * d).toFloat(), (sin(a) * d).toFloat()),
                        radius = cR * 0.34f,
                        color = koloniRenk,
                        alpha = opaklik,
                        hasHalo = false
                    )
                }
            }
        }
    }

    // ── KONTAMİNASYON: Doğal Dallanan Miselyum / Küf Hifleri ───────────────
    if (isKontamine) {
        drawContaminationMycelium(rnd = rnd, yaricap = yaricap, samplePoint = { rastgeleNokta(0.84f) })
    }
}

/** Doğal dallanan küf hifleri ve yabancı renkli spor kümesi çizer. */
private fun DrawScope.drawContaminationMycelium(
    rnd: Random,
    yaricap: Float,
    samplePoint: () -> Offset
) {
    val sporeCenterColor = Color(0xFF33691E)
    val myceliumColor = Color(0xFF689F38)
    val fuzzyHaloColor = Color(0xFFDCEDC8)

    repeat(3) {
        val odak = samplePoint()
        val kR = yaricap * (0.14f + rnd.nextFloat() * 0.06f)

        // Pamuksu dış hale
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to sporeCenterColor.copy(alpha = 0.88f),
                0.45f to myceliumColor.copy(alpha = 0.62f),
                0.80f to fuzzyHaloColor.copy(alpha = 0.35f),
                1.0f to Color.Transparent,
                center = odak,
                radius = kR * 1.65f
            ),
            radius = kR * 1.65f,
            center = odak
        )

        // Dallanan hif iplikçikleri
        val hyphaCount = 12
        for (h in 0 until hyphaCount) {
            val baseAngle = h * (2.0 * PI / hyphaCount) + rnd.nextDouble(-0.2, 0.2)
            val len = kR * (1.1f + rnd.nextFloat() * 0.7f)
            val curve = rnd.nextDouble(-0.35, 0.35)
            val endPt = odak + Offset((cos(baseAngle) * len).toFloat(), (sin(baseAngle) * len).toFloat())
            val ctrlPt = odak + Offset(
                (cos(baseAngle + curve) * len * 0.55f).toFloat(),
                (sin(baseAngle + curve) * len * 0.55f).toFloat()
            )
            val hyphaPath = Path().apply {
                moveTo(odak.x, odak.y)
                quadraticTo(ctrlPt.x, ctrlPt.y, endPt.x, endPt.y)
            }
            drawPath(hyphaPath, fuzzyHaloColor.copy(alpha = 0.55f), style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round))

            // İkincil yan dal
            val midPt = quadPoint(odak, ctrlPt, endPt, 0.55f)
            val forkAngle = baseAngle + (if (h % 2 == 0) 0.48 else -0.48)
            val forkEnd = midPt + Offset((cos(forkAngle) * len * 0.45f).toFloat(), (sin(forkAngle) * len * 0.45f).toFloat())
            val forkCtrl = midPt + Offset((cos(forkAngle + 0.15) * len * 0.22f).toFloat(), (sin(forkAngle + 0.15) * len * 0.22f).toFloat())
            val forkPath = Path().apply {
                moveTo(midPt.x, midPt.y)
                quadraticTo(forkCtrl.x, forkCtrl.y, forkEnd.x, forkEnd.y)
            }
            drawPath(forkPath, fuzzyHaloColor.copy(alpha = 0.45f), style = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round))
        }

        // Merkez spor kümesi
        drawColony(
            center = odak,
            radius = kR * 0.42f,
            color = Color(0xFF558B2F),
            alpha = 0.92f,
            hasHalo = false
        )
    }
}

/** Yeni hazırlanmış (PREPARED) petride sadece soluk ıslak ekim izi çizer. */
private fun DrawScope.cizSolukEkimIzi(ekimTipi: String, merkez: Offset, yaricap: Float, stabCount: Int = 1) {
    val izRenk = Color.White.copy(alpha = 0.30f)
    when (ekimTipi) {
        PetriInoculationType.LINE -> {
            val strokeW = (yaricap * 0.030f).coerceAtLeast(1.8.dp.toPx())
            val style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            lineStrokes(merkez, yaricap).forEach { s ->
                drawPath(buildSmoothOpenPath(s), Color.White.copy(alpha = 0.38f), style = style)
            }
        }
        PetriInoculationType.STREAK -> {
            val zones = streakZonePoints(merkez, yaricap)
            drawPath(
                path = buildPolylinePath(zones.zone1),
                color = Color.White.copy(alpha = 0.34f),
                style = Stroke(width = (yaricap * 0.023f).coerceAtLeast(1.4.dp.toPx()), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = buildPolylinePath(zones.axis),
                color = Color.White.copy(alpha = 0.38f),
                style = Stroke(width = (yaricap * 0.023f).coerceAtLeast(1.4.dp.toPx()), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = buildPolylinePath(zones.zone2),
                color = Color.White.copy(alpha = 0.28f),
                style = Stroke(width = (yaricap * 0.020f).coerceAtLeast(1.2.dp.toPx()), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = buildSmoothOpenPath(zones.zone3),
                color = Color.White.copy(alpha = 0.22f),
                style = Stroke(width = (yaricap * 0.017f).coerceAtLeast(1.0.dp.toPx()), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = buildSmoothOpenPath(zones.zone4),
                color = Color.White.copy(alpha = 0.20f),
                style = Stroke(width = (yaricap * 0.017f).coerceAtLeast(1.0.dp.toPx()), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        PetriInoculationType.SPREAD -> {
            val pts = spreadSpiralPoints(merkez, yaricap)
            drawPath(
                path = buildPolylinePath(pts),
                color = Color.White.copy(alpha = 0.35f),
                style = Stroke(width = (yaricap * 0.028f).coerceAtLeast(1.6.dp.toPx()), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        PetriInoculationType.DENSE_LAWN, PetriInoculationType.WELL_DIFFUSION -> {
            val (horizPath, vertPath) = denseZigzagPaths(merkez, yaricap)
            val denseStyle = Stroke(
                width = (yaricap * 0.023f).coerceAtLeast(1.4.dp.toPx()),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
            drawPath(horizPath, Color.White.copy(alpha = 0.24f), style = denseStyle)
            drawPath(vertPath, Color.White.copy(alpha = 0.24f), style = denseStyle)
        }
        PetriInoculationType.SPLASH -> {
            val anaMerkez = merkez + Offset(yaricap * 0.06f, yaricap * 0.05f)
            val havuzR = yaricap * 0.22f
            val lobSayisi = 14
            val noktalar = (0 until lobSayisi).map { i ->
                val aci = i * (2.0 * PI / lobSayisi)
                val dalga = 1.0f + 0.20f * sin(aci * 3.0).toFloat() + 0.14f * cos(aci * 5.0).toFloat()
                val r = havuzR * dalga
                anaMerkez + Offset((cos(aci) * r).toFloat(), (sin(aci) * r).toFloat())
            }
            drawPath(smoothClosedPath(noktalar), izRenk.copy(alpha = 0.24f))

            for (i in 0 until 16) {
                val aci = i * (2.0 * PI / 16.0)
                val p0 = anaMerkez + Offset((cos(aci) * havuzR * 0.85f).toFloat(), (sin(aci) * havuzR * 0.85f).toFloat())
                val p2 = anaMerkez + Offset((cos(aci + 0.08) * yaricap * 0.62f).toFloat(), (sin(aci + 0.08) * yaricap * 0.62f).toFloat())
                val ctrl = anaMerkez + Offset((cos(aci - 0.08) * yaricap * 0.40f).toFloat(), (sin(aci - 0.08) * yaricap * 0.40f).toFloat())
                val path = Path().apply {
                    moveTo(p0.x, p0.y)
                    quadraticTo(ctrl.x, ctrl.y, p2.x, p2.y)
                }
                drawPath(path, izRenk.copy(alpha = 0.18f), style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        PetriInoculationType.SPOT -> {
            val spotSayisi = 6
            val spotYaricap = yaricap * 0.55f
            val sR = yaricap * 0.135f
            for (i in 0 until spotSayisi) {
                val aci = -PI / 2.0 + (2.0 * PI * i / spotSayisi)
                val pt = merkez + Offset((cos(aci) * spotYaricap).toFloat(), (sin(aci) * spotYaricap).toFloat())
                drawCircle(izRenk.copy(alpha = 0.18f), radius = sR, center = pt)
                drawCircle(izRenk.copy(alpha = 0.28f), radius = sR, center = pt, style = Stroke(width = 1.1.dp.toPx()))
            }
        }
        PetriInoculationType.STAB -> {
            val delikKonumlari = stabLocations(stabCount, merkez, yaricap)
            for (delikPt in delikKonumlari) {
                drawCircle(Color(0xFF263238).copy(alpha = 0.45f), radius = 3.dp.toPx(), center = delikPt)
                drawCircle(izRenk.copy(alpha = 0.25f), radius = 6.dp.toPx(), center = delikPt, style = Stroke(width = 1.2.dp.toPx()))
                drawCircle(izRenk.copy(alpha = 0.12f), radius = yaricap * 0.10f, center = delikPt, style = Stroke(width = 1.dp.toPx()))
            }
        }
        else -> {
            drawCircle(izRenk.copy(alpha = 0.22f), radius = yaricap * 0.40f, center = merkez, style = Stroke(width = 1.5.dp.toPx()))
        }
    }
}
