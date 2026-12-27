package com.labmate.app.ui.microplate.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.logic.SetupIcerikMantik
import com.labmate.app.ui.microplate.MicroplateUiState
import com.labmate.app.ui.microplate.PlateFormat

/**
 * Madde 10 — mikroplaka ızgarası.
 *
 * - **Tema**: plaka zemini/çeper/yazı [SetupIcerikMantik.plakaRenkleri] ile
 *   koyu temada beyaz, açık temada siyah çerçeveli krem plaka.
 * - **Satır/sütun seçimi**: sol oluk ve üst başlık tıklanabilir
 *   ([onRowClick]/[onColClick]); tam seçili satır/sütun vurgulanır.
 * - **Etiketler**: [rowLabels]/[colLabels] varsa varsayılan harf/rakamın üstünde
 *   kullanıcı adı görünür; [wellNames] varsa kuyunun içine kullanıcı adı yazılır.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MicroplateGrid(
    uiState: MicroplateUiState,
    onWellClick: (String) -> Unit,
    onWellLongClick: (String) -> Unit = {},
    onRowClick: (Char) -> Unit = {},
    onColClick: (Int) -> Unit = {},
    rowLabels: Map<String, String> = emptyMap(),
    colLabels: Map<String, String> = emptyMap(),
    wellNames: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier
) {
    var isAppeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { isAppeared = true }

    val renkler = SetupIcerikMantik.plakaRenkleri(MaterialTheme.colorScheme.background.toArgb())
    val plakaZemini = Color(renkler.plakaArgb)
    val cerperRenk = Color(renkler.cerperArgb)

    androidx.compose.animation.AnimatedVisibility(
        visible = isAppeared,
        enter = androidx.compose.animation.slideInVertically(
            initialOffsetY = { it },
            animationSpec = androidx.compose.animation.core.spring(
                dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                stiffness = androidx.compose.animation.core.Spring.StiffnessLow
            )
        ) + fadeIn(tween(300))
    ) {
        AnimatedContent(
            targetState = uiState.format,
            transitionSpec = {
                (fadeIn(animationSpec = tween(200)) + androidx.compose.animation.scaleIn(
                    initialScale = 0.97f,
                    animationSpec = tween(200)
                )) togetherWith fadeOut(animationSpec = tween(200))
            },
            label = "PlateFormatAnimation"
        ) { format ->
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .focusRestorer()
                    .background(plakaZemini, RoundedCornerShape(12.dp))
                    .border(1.dp, cerperRenk.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(if (format == PlateFormat.PLATE_12) 24.dp else 16.dp),
                contentAlignment = Alignment.Center
            ) {
                DynamicMicroplateGrid(
                    uiState = uiState,
                    format = format,
                    onWellClick = onWellClick,
                    onWellLongClick = onWellLongClick,
                    onRowClick = onRowClick,
                    onColClick = onColClick,
                    rowLabels = rowLabels,
                    colLabels = colLabels,
                    wellNames = wellNames
                )
            }
        }
    }
}

@Composable
private fun DynamicMicroplateGrid(
    uiState: MicroplateUiState,
    format: PlateFormat,
    onWellClick: (String) -> Unit,
    onWellLongClick: (String) -> Unit,
    onRowClick: (Char) -> Unit,
    onColClick: (Int) -> Unit,
    rowLabels: Map<String, String>,
    colLabels: Map<String, String>,
    wellNames: Map<String, String>
) {
    val renkler = SetupIcerikMantik.plakaRenkleri(MaterialTheme.colorScheme.background.toArgb())
    val yaziRenk = Color(renkler.yaziArgb)
    val seciliRenk = MaterialTheme.colorScheme.primary

    // Seçim vurgusu: tam seçili satır/sütun daha güçlü, kısmi seçim hafif.
    val seciliSatirlar = uiState.wells.filter { it.isSelected }.groupingBy { it.row }.eachCount()
    val seciliSutunlar = uiState.wells.filter { it.isSelected }.groupingBy { it.col }.eachCount()
    fun satirVurgusu(row: Char): Float = when (seciliSatirlar[row]) {
        null -> 0f
        format.cols -> 0.22f
        else -> 0.10f
    }
    fun sutunVurgusu(col: Int): Float = when (seciliSutunlar[col]) {
        null -> 0f
        format.rows.size -> 0.22f
        else -> 0.10f
    }

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
            ) {
                // Sol oluk: satır adı + harf için ölçü (etiket sığmalı), kuyular kalan yeri paylaşır.
                val olukGenislik = (maxWidth * 0.18f).coerceIn(44.dp, 68.dp)
                // Kuyu hücresi kare: (kalan genişlik) / sütun sayısı — oluk yüksekliği de buna eşittir.
                val hucreYukseklik = ((maxWidth - olukGenislik) / format.cols).coerceAtLeast(16.dp)
                val baslikYukseklik = 28.dp

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
            // --- 1. Başlık satırı: köşe + sütun adı/rakamı (tıklayınca sütun seçimi) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(baslikYukseklik)
            ) {
                Spacer(modifier = Modifier.width(olukGenislik))
                for (colIndex in 0 until format.cols) {
                    val col = colIndex + 1
                    val vurgu = sutunVurgusu(col)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (vurgu > 0f) Modifier
                                    .background(seciliRenk.copy(alpha = vurgu), RoundedCornerShape(6.dp))
                                else Modifier
                            )
                            .clickable { onColClick(col) }
                            .semantics {
                                contentDescription = "Sütun $col, seç"
                                role = Role.Button
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            colLabels[col.toString()]?.let { ad ->
                                Text(
                                    text = ad,
                                    fontSize = 7.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    fontWeight = if (vurgu >= 0.2f) FontWeight.Bold else FontWeight.Normal,
                                    color = if (vurgu > 0f) seciliRenk else yaziRenk,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Text(
                                text = col.toString(),
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (vurgu >= 0.2f) FontWeight.Bold else FontWeight.Normal,
                                color = if (vurgu > 0f) seciliRenk else yaziRenk
                            )
                        }
                    }
                }
            }

            // --- 2. Izgara satırları: oluk (ad + harf) + kuyucuklar ---
            for (rowChar in format.rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    val vurgu = satirVurgusu(rowChar)

                    // Satır oluğu: kullanıcı satır adı (sağa yaslı) + varsayılan harf.
                    Box(
                        modifier = Modifier
                            .width(olukGenislik)
                            .height(hucreYukseklik)
                            .then(
                                if (vurgu > 0f) Modifier
                                    .background(seciliRenk.copy(alpha = vurgu), RoundedCornerShape(6.dp))
                                else Modifier
                            )
                            .clickable { onRowClick(rowChar) }
                            .semantics {
                                contentDescription = "Satır $rowChar, seç"
                                role = Role.Button
                            }
                            .padding(end = 8.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            rowLabels[rowChar.toString()]?.let { ad ->
                                Text(
                                    text = ad,
                                    fontSize = 7.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.End,
                                    fontWeight = if (vurgu >= 0.2f) FontWeight.Bold else FontWeight.Normal,
                                    color = if (vurgu > 0f) seciliRenk else yaziRenk,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .padding(end = 6.dp)
                                )
                            }
                            Text(
                                text = rowChar.toString(),
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (vurgu >= 0.2f) FontWeight.Bold else FontWeight.Normal,
                                color = if (vurgu > 0f) seciliRenk else yaziRenk
                            )
                        }
                    }

                    // Kuyucuklar
                    for (colIndex in 0 until format.cols) {
                        val col = colIndex + 1
                        val well = uiState.wellAt(rowChar, col)
                        val delayMs = minOf((format.rows.indexOf(rowChar) * format.cols + colIndex) * 15, 300)

                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .padding(2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val dynamicSize = maxWidth
                            if (well != null) {
                                WellItem(
                                    state = well,
                                    wellSizeDp = dynamicSize,
                                    name = wellNames[well.id],
                                    filledStyle = if (format == PlateFormat.PLATE_48 || format == PlateFormat.PLATE_96) FilledWellStyle.FULL_FILL else FilledWellStyle.INNER_FILL,
                                    onClick = onWellClick,
                                    onLongClick = onWellLongClick,
                                    isMultiSelectMode = uiState.isMultiSelectMode,
                                    delayMs = delayMs,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
}
