package com.labmate.app.ui.microplate.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.labmate.app.logic.SetupIcerikMantik
import com.labmate.app.ui.microplate.WellContentStyle
import com.labmate.app.ui.microplate.WellState
import com.labmate.app.ui.theme.ContentBlue
import com.labmate.app.ui.theme.ContentBrown
import com.labmate.app.ui.theme.ContentRed
import com.labmate.app.ui.theme.PrimaryFixedDim

enum class FilledWellStyle { INNER_FILL, FULL_FILL }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WellItem(
    state: WellState,
    wellSizeDp: Dp,
    // Madde 11 — kullanıcı kuyu adı (grid kimliği değil); varsa kuyunun içine o yazılır.
    name: String? = null,
    filledStyle: FilledWellStyle = FilledWellStyle.INNER_FILL,
    onClick: (String) -> Unit,
    onLongClick: (String) -> Unit = {},
    isMultiSelectMode: Boolean = false,
    delayMs: Int = 0,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered by interactionSource.collectIsHoveredAsState()
    
    // Format enter stagger
    var formatEnterAlpha by remember { androidx.compose.runtime.mutableStateOf(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(delayMs.toLong())
        formatEnterAlpha = 1f
    }
    val animatedFormatEnterAlpha by animateFloatAsState(targetValue = formatEnterAlpha, animationSpec = tween(200), label = "formatEnterAlpha")

    // Multi-select stagger
    var multiSelectEnterScale by remember { androidx.compose.runtime.mutableStateOf(1f) }
    var previousMultiSelectMode by remember { androidx.compose.runtime.mutableStateOf(isMultiSelectMode) }
    androidx.compose.runtime.LaunchedEffect(isMultiSelectMode) {
        if (isMultiSelectMode && !previousMultiSelectMode) {
            multiSelectEnterScale = 0.95f
            kotlinx.coroutines.delay((delayMs / 15L) * 10L)
            multiSelectEnterScale = 1f
        }
        previousMultiSelectMode = isMultiSelectMode
    }
    val animatedMultiSelectScale by animateFloatAsState(targetValue = multiSelectEnterScale, animationSpec = spring(), label = "multiSelectScale")

    // Type change burst
    var previousContentStyle by remember { androidx.compose.runtime.mutableStateOf(state.contentStyle) }
    var burstTrigger by remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(state.contentStyle) {
        if (previousContentStyle == WellContentStyle.EMPTY && state.contentStyle != WellContentStyle.EMPTY) {
            burstTrigger = true
            kotlinx.coroutines.delay(150)
            burstTrigger = false
        }
        previousContentStyle = state.contentStyle
    }
    val burstScale by animateFloatAsState(targetValue = if (burstTrigger) 1.2f else 1.0f, animationSpec = spring(), label = "burstScale")

    val isActiveAction = isPressed || isHovered
    
    val targetScale = if (isPressed) 0.92f else if (state.isSelected) 1.05f else 1.0f
    val stateScale by animateFloatAsState(targetValue = targetScale, animationSpec = spring(), label = "stateScale")
    val finalScale = stateScale * burstScale * animatedMultiSelectScale
    
    val unselectedAlpha = if (isMultiSelectMode && !state.isSelected) 0.4f else 1f
    val baseAlpha by animateFloatAsState(targetValue = unselectedAlpha, animationSpec = tween(200), label = "baseAlpha")
    val animatedAlpha = baseAlpha * animatedFormatEnterAlpha

    val zIndexModifier = if (state.isSelected) Modifier.zIndex(10f) else Modifier.zIndex(0f)

    val contentColor = when (state.contentStyle) {
        WellContentStyle.FILLED_RED -> ContentRed
        WellContentStyle.FILLED_BLUE -> ContentBlue
        WellContentStyle.FILLED_BROWN -> ContentBrown
        WellContentStyle.FILLED_GRAY -> Color.DarkGray
        WellContentStyle.EMPTY -> Color.Transparent
    }
    
    val animatedContentColor by animateColorAsState(
        targetValue = contentColor, 
        animationSpec = tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing), 
        label = "color"
    )

    val targetFillOpacity = if (state.contentStyle == WellContentStyle.EMPTY) 0f else state.fillOpacity
    val animatedFillOpacity by animateFloatAsState(targetValue = targetFillOpacity, animationSpec = tween(400), label = "fillOpacity")

    val isEmpty = state.contentStyle == WellContentStyle.EMPTY
    
    val primaryColor = MaterialTheme.colorScheme.primary
    // Madde 10b — tema: koyu tema beyaz çeper/yazı, açık tema krem plaka + siyah çeper/yazı.
    val renkler = SetupIcerikMantik.plakaRenkleri(MaterialTheme.colorScheme.background.toArgb())
    val plakaZemini = Color(renkler.plakaArgb)
    val cerperRenk = Color(renkler.cerperArgb)
    val yaziRenk = Color(renkler.yaziArgb)
    val primaryFixedDim = PrimaryFixedDim

    // Base background color
    val bgColor = if (isEmpty) {
        plakaZemini
    } else {
        if (filledStyle == FilledWellStyle.FULL_FILL) {
            animatedContentColor.copy(alpha = animatedFillOpacity)
        } else {
            animatedContentColor.copy(alpha = 0.1f)
        }
    }
    val animatedBgColor by animateColorAsState(targetValue = bgColor, animationSpec = tween(300), label = "bgColor")

    val borderColor = if (isActiveAction) primaryFixedDim else cerperRenk.copy(alpha = if (isEmpty) 0.6f else 1f)
    val animatedBorderColor by animateColorAsState(targetValue = borderColor, animationSpec = tween(300), label = "borderColor")

    val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "pulse")
    val glowAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f, 
        targetValue = 0.8f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(tween(1000), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "glowAlpha"
    )
    val glowRadius by infiniteTransition.animateFloat(
        initialValue = 8f, 
        targetValue = 16f, 
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(tween(1000), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "glowRadius"
    )

    val ringColor = if (isMultiSelectMode) Color(0xFF4CAF50) else primaryColor

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .then(zIndexModifier)
            .size(wellSizeDp)
            .scale(finalScale)
            .alpha(animatedAlpha)
            .drawBehind {
                if (state.isSelected || isActiveAction) {
                    drawIntoCanvas { canvas ->
                        val paint = Paint().apply {
                            color = Color.Transparent
                            asFrameworkPaint().setShadowLayer(
                                glowRadius.dp.toPx(), 0f, 0f, ringColor.copy(alpha = glowAlpha).toArgb()
                            )
                        }
                        canvas.drawCircle(center, size.minDimension / 2, paint)
                    }
                }
                if (state.isSelected) {
                    drawCircle(
                        color = ringColor,
                        radius = (size.minDimension / 2) + 2.dp.toPx(),
                        style = Stroke(width = 2.dp.toPx())
                    )
                    drawCircle(
                        color = ringColor.copy(alpha = 0.3f),
                        radius = size.minDimension / 2
                    )
                }
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = { onClick(state.id) },
                onLongClick = { onLongClick(state.id) }
            )
            .semantics {
                contentDescription = buildString {
                    append("Kuyu ${state.id}")
                    if (state.type != com.labmate.app.ui.microplate.WellType.EMPTY)
                        append(", ${state.type.name}, ${state.label}")
                    else append(", boş")
                    if (state.isSelected) append(", seçili")
                }
                role = Role.Button
                stateDescription = if (state.isSelected) "Seçili" else "Seçili değil"
            }
    ) {
        // Main Well Background & Border
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(animatedBgColor)
                .border(1.dp, animatedBorderColor, CircleShape)
        ) {
            // Inner shadow simulations
            if (isEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(renkler.golgeArgb), Color.Transparent),
                                startY = 0f,
                                endY = with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.toPx() }
                            )
                        )
                        .border(
                            BorderStroke(
                                1.dp,
                                Brush.verticalGradient(
                                    colors = listOf(cerperRenk.copy(alpha = 0.4f), Color.Transparent)
                                )
                            ),
                            CircleShape
                        )
                )
            } else if (filledStyle == FilledWellStyle.FULL_FILL) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent),
                                startY = 0f,
                                endY = with(androidx.compose.ui.platform.LocalDensity.current) { 4.dp.toPx() }
                            )
                        )
                        .border(
                            BorderStroke(
                                1.dp,
                                Brush.verticalGradient(
                                    colors = listOf(Color(renkler.parlaklikArgb).copy(alpha = 0.3f), Color.Transparent)
                                )
                            ),
                            CircleShape
                        )
                )
            }

            // Inner fill circle for 12/24/96 well style
            if (!isEmpty && filledStyle == FilledWellStyle.INNER_FILL) {
                val innerAlpha = if (state.contentStyle == WellContentStyle.FILLED_BROWN) 0.9f else 0.8f
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(animatedContentColor.copy(alpha = animatedFillOpacity * innerAlpha))
                )
            }
        }

        // Label — Madde 11: özel kuyu adı varsa o (kısaltılmış), yoksa doluluk etiketi.
        val labelAlpha by animateFloatAsState(
            targetValue = if (isActiveAction || state.isSelected) 1f else 0.55f,
            animationSpec = tween(200), label = "labelAlpha"
        )
        // Metin zemini = plaka zemini + (alfalı) dolgu → YIQ ile siyah/beyaz metin
        // hem açık hem koyu temada WCAG benzeri kontrast verir.
        val icDolguAlfa = if (state.contentStyle == WellContentStyle.FILLED_BROWN) 0.9f else 0.8f
        val dolguFraksiyonu = if (isEmpty) 0f
            else if (filledStyle == FilledWellStyle.FULL_FILL) animatedFillOpacity
            else animatedFillOpacity * icDolguAlfa
        val metinZemini = lerp(plakaZemini, animatedContentColor, dolguFraksiyonu.coerceIn(0f, 1f))
        val labelColor = when {
            isActiveAction -> primaryColor
            isEmpty -> yaziRenk
            SetupIcerikMantik.siyahMetinMi(metinZemini.toArgb()) -> Color.Black
            else -> Color.White
        }

        val metin = name?.takeIf { it.isNotBlank() }?.let { SetupIcerikMantik.kuyuAdiKisalt(it) }
            ?: state.label.ifEmpty { "--" }
        // Font ölçek: kuyu küçüldükçe okunur kalsın (min 4sp, tıkanırsa ellipsis).
        val yaziBoyutuSp = if (metin.length <= 3) {
            wellSizeDp.value * 0.25f
        } else {
            (wellSizeDp.value * 1.6f / metin.length)
                .coerceAtMost(wellSizeDp.value * 0.28f)
                .coerceAtLeast(4f)
        }

        Text(
            text = metin,
            color = labelColor,
            fontSize = yaziBoyutuSp.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alpha(if (isEmpty) labelAlpha else 1f)
        )

        // Active Badge
        if (state.isActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(primaryColor)
                    .border(2.dp, plakaZemini, CircleShape)
            )
        }
    }
}
