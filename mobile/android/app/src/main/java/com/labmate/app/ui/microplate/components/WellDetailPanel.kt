package com.labmate.app.ui.microplate.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.labmate.app.ui.microplate.WellContentStyle
import com.labmate.app.ui.microplate.WellState
import com.labmate.app.ui.microplate.WellType

@Composable
fun WellDetailPanel(
    well: WellState?,
    onTypeChange: (WellType, WellContentStyle) -> Unit,
    onDeselect: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = well != null,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it }),
        modifier = modifier
    ) {
        if (well == null) return@AnimatedVisibility

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant, // surface-container-high approx
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = well.id,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF82FFCF) // primary
                    )
                    Text(
                        text = well.type.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Center
                Row(
                    modifier = Modifier.weight(2f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val types = listOf(
                        WellType.EMPTY to WellContentStyle.EMPTY,
                        WellType.TARGET to WellContentStyle.FILLED_BLUE,
                        WellType.CONTROL to WellContentStyle.FILLED_RED,
                        WellType.REFERENCE to WellContentStyle.FILLED_BROWN,
                        WellType.ERROR to WellContentStyle.FILLED_RED
                    )
                    types.forEach { (type, style) ->
                        val isSelected = well.type == type
                        val chipColor = when (style) {
                            WellContentStyle.FILLED_BLUE -> Color(0xFF4A90E2)
                            WellContentStyle.FILLED_RED -> Color(0xFFE24A4A)
                            WellContentStyle.FILLED_BROWN -> Color(0xFF8B5A2B)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                        }
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) chipColor.copy(alpha = 0.2f) else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (isSelected) chipColor else MaterialTheme.colorScheme.outlineVariant,
                                    CircleShape
                                )
                                .clickable { onTypeChange(type, style) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = type.name.take(1),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) chipColor else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Right
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { /* TODO: handle toggle active without changing signature, perhaps via another callback or state */ }) {
                        Icon(
                            imageVector = if (well.isActive) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                            contentDescription = "Toggle Active",
                            tint = if (well.isActive) Color(0xFF82FFCF) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDeselect) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
