package com.labmate.app.ui.microplate.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.labmate.app.ui.microplate.PlateFormat

@Composable
fun PlateFormatSelector(
    selectedFormat: PlateFormat,
    onFormatSelected: (PlateFormat) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PlateFormat.values().forEach { format ->
            PlateFormatButton(
                format = format,
                isSelected = selectedFormat == format,
                onClick = { onFormatSelected(format) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PlateFormatButton(
    format: PlateFormat,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val isPressed by interactionSource.collectIsPressedAsState()

    val targetBgColor = when {
        isSelected -> Color(0xFF42E5B0) // primary-container alternative or specific primary
        isPressed || isHovered -> MaterialTheme.colorScheme.surfaceVariant // surface-container-highest approx
        else -> MaterialTheme.colorScheme.surface // surface-container-high approx
    }
    val targetBorderColor = if (isSelected) Color(0xFF82FFCF) else MaterialTheme.colorScheme.outlineVariant
    val targetTextColor = if (isSelected) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)

    val bgColor by animateColorAsState(targetBgColor, animationSpec = tween(200), label = "bg")
    val borderColor by animateColorAsState(targetBorderColor, animationSpec = tween(200), label = "border")
    val textColor by animateColorAsState(targetTextColor, animationSpec = tween(200), label = "text")

    Surface(
        modifier = modifier
            .height(56.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .semantics {
                contentDescription = "${format.name}, ${format.totalWells} kuyu"
                selected = isSelected
            }
            .drawBehind {
                if (isSelected) {
                    val glowColor = Color(0x4D82FFCF)
                    drawIntoCanvas { canvas ->
                        val paint = Paint().apply {
                            color = glowColor
                            asFrameworkPaint().apply {
                                setShadowLayer(
                                    8.dp.toPx(),
                                    0f,
                                    0f,
                                    glowColor.toArgb()
                                )
                            }
                        }
                        canvas.drawRoundRect(
                            0f, 0f, size.width, size.height,
                            8.dp.toPx(), 8.dp.toPx(), paint
                        )
                    }
                }
            },
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = format.totalWells.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = textColor
            )
            Text(
                text = "Well",
                style = MaterialTheme.typography.labelSmall,
                color = textColor.copy(alpha = textColor.alpha * 0.5f)
            )
        }
    }
}
