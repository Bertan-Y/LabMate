package com.labmate.app.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.labmate.app.ui.viewmodel.WellFormat
import com.labmate.app.ui.viewmodel.SelectionMode
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MicroplateViewer(
    format: WellFormat,
    selectedWells: Set<String>,
    selectionMode: SelectionMode,
    wellStates: Map<String, com.labmate.app.data.WellState> = emptyMap(),
    onWellSelected: (String, Boolean) -> Unit,
    onSelectionChanged: (Set<String>) -> Unit,
    onFormatChanged: (WellFormat) -> Unit,
    onSelectionModeChanged: (SelectionMode) -> Unit
) {
    var zoomScale by remember { mutableStateOf(1f) }
    
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {


        // 1.2 Well Plate Body
        val configuration = androidx.compose.ui.platform.LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        
        // Olcum kullanilmiyor (maxWidth/maxHeight yok): subcomposition maliyeti
        // yerine duz Box (lint: UnusedBoxWithConstraintsScope).
        Box(
            modifier = Modifier.fillMaxWidth(if (isLandscape) 0.75f else 0.95f),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (isLandscape) 2.2f else 1.5f)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                MainPlateCanvas(
                    format = format,
                    selectedWells = selectedWells,
                    selectionMode = selectionMode,
                    wellStates = wellStates,
                    zoomScale = zoomScale,
                    onWellsSelected = onSelectionChanged,
                    onWellSelected = onWellSelected,
                    onZoomChanged = { zoomScale = it.coerceIn(0.5f, 3f) },
                    onSelectionModeChanged = onSelectionModeChanged
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 1.3 Bilgi Paneli (Info Bar)
        PlateInfoBar(
            selectedCount = selectedWells.size,
            selectedNames = selectedWells.toList().sorted(),
            onReset = { onSelectionChanged(emptySet()) }
        )
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
fun MainPlateCanvas(
    format: WellFormat,
    selectedWells: Set<String>,
    selectionMode: SelectionMode,
    wellStates: Map<String, com.labmate.app.data.WellState>,
    zoomScale: Float,
    onWellsSelected: (Set<String>) -> Unit,
    onWellSelected: (String, Boolean) -> Unit,
    onZoomChanged: (Float) -> Unit,
    onSelectionModeChanged: (SelectionMode) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    
    var dragStartWell by remember { mutableStateOf<String?>(null) }
    var dragCurrentWell by remember { mutableStateOf<String?>(null) }

    // Use MaterialTheme for Dark Mode support
    val colorScheme = MaterialTheme.colorScheme
    // Madde 10b — tema jetonları: koyu tema beyaz çeper/yazı, açık tema krem plaka + siyah.
    val renkler = com.labmate.app.logic.SetupIcerikMantik.plakaRenkleri(
        colorScheme.background.toArgb()
    )
    val plakaZemini = Color(renkler.plakaArgb)
    val cerperRenk = Color(renkler.cerperArgb)
    val yaziRenk = Color(renkler.yaziArgb)
    val gray50 = plakaZemini
    val gray100 = cerperRenk.copy(alpha = 0.45f)
    val gray200 = colorScheme.outline
    val gray400 = yaziRenk
    val teal400 = Color(0xFF1D9E75)
    val teal300 = Color(0xFF5DCAA5)
    val teal100 = Color(0xFF9FE1CB)
    val tealDark = Color(0xFF0F6E56)

    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, color = gray400)
    
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { clip = true }
            .drawWithCache {
                val rowLabelWidth = 20.dp.toPx()
                val padding = 16.dp.toPx()
                val availableWidth = size.width - rowLabelWidth - (padding * 2)
                
                val wellDiameter = if (format == WellFormat.W12 || format == WellFormat.W24) {
                    (availableWidth / format.cols.toFloat()) * 0.95f
                } else {
                    val minGap = (availableWidth * 0.05f / format.cols.toFloat()).coerceIn(3.dp.toPx(), 8.dp.toPx())
                    (availableWidth - (format.cols - 1).toFloat() * minGap) / format.cols.toFloat()
                }
                val gap = if (format.cols > 1) (availableWidth - (format.cols.toFloat() * wellDiameter)) / (format.cols - 1).toFloat() else 0f
                
                onDrawBehind {
                    // ── Plate Background ─────────────────────────────────────────────
                    drawRoundRect(
                        color = gray50,
                        size = size,
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                    )
                    drawRoundRect(
                        color = gray100,
                        size = size,
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx())
                    )

                    // ── Draw Wells & Labels ──────────────────────────────────────────
                    for (row in 0 until format.rows) {
                        val rowLabel = ('A' + row).toString()
                        val rowY = padding + row * (wellDiameter + gap) + (wellDiameter / 2)
                        
                        // Row Label (A, B, C...)
                        drawText(
                            textMeasurer = textMeasurer,
                            text = rowLabel,
                            style = labelStyle,
                            topLeft = Offset(8.dp.toPx(), rowY - 6.dp.toPx())
                        )

                        for (col in 0 until format.cols) {
                            val colLabel = (col + 1).toString()
                            val wellId = "$rowLabel$colLabel"
                            val wellX = rowLabelWidth + padding + col * (wellDiameter + gap)
                            
                            if (row == 0) {
                                // Column Label (1, 2, 3...)
                                drawText(
                                    textMeasurer = textMeasurer,
                                    text = colLabel,
                                    style = labelStyle,
                                    topLeft = Offset(wellX + (wellDiameter / 2) - 4.dp.toPx(), 4.dp.toPx())
                                )
                            }

                            val isSelected = selectedWells.contains(wellId)
                            val isBeingDragged = (selectionMode == SelectionMode.RANGE && 
                                               dragStartWell != null && dragCurrentWell != null &&
                                               getWellRange(dragStartWell!!, dragCurrentWell!!, format).contains(wellId))

                            val wellState = wellStates[wellId]
                            val substances = wellState?.substances ?: emptyList()

                            val baseColor = when {
                                substances.isEmpty() -> Color.Transparent
                                substances.size == 1 -> when (substances.first().type) {
                                    com.labmate.app.data.SubstanceType.LIQUID -> Color(0xFF2196F3)
                                    com.labmate.app.data.SubstanceType.SOLID -> Color(0xFF795548)
                                    com.labmate.app.data.SubstanceType.BIOLOGICAL -> Color(0xFFF44336)
                                }
                                else -> Color(0xFF424242)
                            }

                            // 1. Draw Empty State Background / Border
                            if (substances.isEmpty()) {
                                drawCircle(
                                    color = plakaZemini, // Boş kuyu: plaka zemini
                                    radius = (wellDiameter / 2),
                                    center = Offset(wellX + (wellDiameter / 2), rowY)
                                )
                                drawCircle(
                                    color = cerperRenk, // Tema çeperi (koyu: beyaz, açık: siyah)
                                    radius = (wellDiameter / 2),
                                    center = Offset(wellX + (wellDiameter / 2), rowY),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                                )
                            } else {
                                // 2. Draw Filled State
                                drawCircle(
                                    color = baseColor,
                                    radius = (wellDiameter / 2),
                                    center = Offset(wellX + (wellDiameter / 2), rowY)
                                )
                            }
                            
                            // 3. Selection / Drag overlay
                            if (isSelected || isBeingDragged) {
                                val overlayColor = if (isSelected) teal400.copy(alpha = 0.4f) else teal100.copy(alpha = 0.5f)
                                drawCircle(
                                    color = overlayColor,
                                    radius = (wellDiameter / 2) * if (isSelected) 1.05f else 1f,
                                    center = Offset(wellX + (wellDiameter / 2), rowY)
                                )
                                // Highlight border
                                drawCircle(
                                    color = teal400,
                                    radius = (wellDiameter / 2) * if (isSelected) 1.05f else 1f,
                                    center = Offset(wellX + (wellDiameter / 2), rowY),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
                                )
                            }

                            if (isSelected) {
                                drawCircle(
                                    color = Color(renkler.parlaklikArgb).copy(alpha = 0.3f),
                                    radius = (wellDiameter / 2) * 0.4f,
                                    center = Offset(wellX + (wellDiameter / 2), rowY - (wellDiameter * 0.1f))
                                )
                            }

                            if (substances.isNotEmpty()) {
                                val textToShow = if (substances.size == 1) {
                                    substances.first().name.take(3).uppercase()
                                } else {
                                    "+${substances.size}"
                                }
                                drawContext.canvas.nativeCanvas.apply {
                                    val paint = android.graphics.Paint().apply {
                                        // Dolum rengine göre YIQ kontrastı (açık/koyu tema bağımsız).
                                        color = if (com.labmate.app.logic.SetupIcerikMantik.siyahMetinMi(baseColor.toArgb()))
                                            android.graphics.Color.BLACK
                                        else
                                            android.graphics.Color.WHITE
                                        textSize = (wellDiameter * 0.35f).coerceAtLeast(8.sp.toPx())
                                        isFakeBoldText = true
                                        textAlign = android.graphics.Paint.Align.CENTER
                                    }
                                    drawText(textToShow, wellX + (wellDiameter / 2), rowY + (wellDiameter * 0.15f), paint)
                                }
                            }
                        }
                    }
                }
            }
            .pointerInput(format) {
                detectTapGestures(
                    onTap = { offset ->
                        val hit = getHitInfo(offset, size.toSize(), format)
                        when (hit) {
                            is HitResult.Well -> {
                                val isCurrentlySelected = selectedWells.contains(hit.id)
                                onWellSelected(hit.id, !isCurrentlySelected)
                            }
                            is HitResult.Row -> {
                                val rowWells = (0 until format.cols).map { "${hit.label}${it + 1}" }.toSet()
                                onWellsSelected(if (selectedWells.containsAll(rowWells)) selectedWells - rowWells else selectedWells + rowWells)
                            }
                            is HitResult.Column -> {
                                val colWells = (0 until format.rows).map { "${('A' + it)}${hit.index}" }.toSet()
                                onWellsSelected(if (selectedWells.containsAll(colWells)) selectedWells - colWells else selectedWells + colWells)
                            }
                            else -> {}
                        }
                    },
                    onLongPress = { offset ->
                        val hit = getHitInfo(offset, size.toSize(), format)
                        if (hit is HitResult.Well) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragStartWell = hit.id
                            onSelectionModeChanged(SelectionMode.RANGE)
                        }
                    }
                )
            }
            .pointerInput(format, selectionMode) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val hit = getHitInfo(offset, size.toSize(), format)
                        if (hit is HitResult.Well) {
                            dragStartWell = hit.id
                            dragCurrentWell = hit.id
                        }
                    },
                    onDragEnd = {
                        dragStartWell = null
                        dragCurrentWell = null
                    },
                    onDrag = { change, _ ->
                        val hit = getHitInfo(change.position, size.toSize(), format)
                        if (hit is HitResult.Well) {
                            dragCurrentWell = hit.id
                            if (selectionMode == SelectionMode.RANGE && dragStartWell != null) {
                                val range = getWellRange(dragStartWell!!, hit.id, format)
                                onWellsSelected(selectedWells + range)
                            } else if (selectionMode == SelectionMode.MULTI) {
                                onWellSelected(hit.id, true)
                            }
                        }
                    }
                )
            }
            .pointerInput(format) {
                detectTransformGestures { _, _, zoom, _ ->
                    onZoomChanged(zoomScale * zoom)
                }
            }
    ) {}
}


sealed class HitResult {
    data class Well(val id: String) : HitResult()
    data class Row(val label: Char) : HitResult()
    data class Column(val index: Int) : HitResult()
    object None : HitResult()
}

private fun getHitInfo(offset: Offset, size: Size, format: WellFormat): HitResult {
    val rowLabelWidth = 20f * 3f // Approximate DP to PX
    val colLabelHeight = 20f * 3f
    val padding = 12f * 3f
    
    val availableWidth = size.width - (padding * 2) - rowLabelWidth
    val wellDiameter = (availableWidth - (format.cols - 1) * (availableWidth * 0.15f / format.cols)) / format.cols
    val gap = wellDiameter * 0.15f
    
    val startX = padding + rowLabelWidth
    val startY = padding + colLabelHeight

    // Check Row Labels
    if (offset.x < startX && offset.y > startY) {
        val r = ((offset.y - startY) / (wellDiameter + gap)).toInt()
        if (r in 0 until format.rows) return HitResult.Row('A' + r)
    }

    // Check Col Labels
    if (offset.y < startY && offset.x > startX) {
        val c = ((offset.x - startX) / (wellDiameter + gap)).toInt()
        if (c in 0 until format.cols) return HitResult.Column(c + 1)
    }

    // Check Wells
    val c = ((offset.x - startX) / (wellDiameter + gap)).toInt()
    val r = ((offset.y - startY) / (wellDiameter + gap)).toInt()

    if (r in 0 until format.rows && c in 0 until format.cols) {
        val wellCenter = Offset(
            startX + c * (wellDiameter + gap) + wellDiameter / 2,
            startY + r * (wellDiameter + gap) + wellDiameter / 2
        )
        if ((offset - wellCenter).getDistance() <= wellDiameter / 2 * 1.5f) { // Added margin for hit detection
            return HitResult.Well("${('A' + r)}${c + 1}")
        }
    }

    return HitResult.None
}

private fun getWellRange(start: String, end: String, format: WellFormat): Set<String> {
    if (start.isEmpty() || end.isEmpty()) return emptySet()
    
    val startR = start[0] - 'A'
    val startC = start.substring(1).toInt() - 1
    val endR = end[0] - 'A'
    val endC = try { end.substring(1).toInt() - 1 } catch(e: Exception) { startC }

    val minR = minOf(startR, endR)
    val maxR = maxOf(startR, endR)
    val minC = minOf(startC, endC)
    val maxC = maxOf(startC, endC)

    val result = mutableSetOf<String>()
    for (r in minR..maxR) {
        for (c in minC..maxC) {
            result.add("${('A' + r)}${c + 1}")
        }
    }
    return result
}


@Composable
fun PlateInfoBar(
    selectedCount: Int,
    selectedNames: List<String>,
    onReset: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth(0.92f)
            .height(56.dp),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$selectedCount kuyucuk seçili",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                if (selectedCount > 0) {
                    Text(
                        text = selectedNames.joinToString(", "),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    )
                }
            }

            IconButton(onClick = onReset) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Sıfırla",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
