package com.labmate.app.ui.microplate.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.labmate.app.ui.microplate.WellContentStyle
import com.labmate.app.ui.microplate.WellType
import com.labmate.app.ui.theme.ContentBlue
import com.labmate.app.ui.theme.ContentBrown
import com.labmate.app.ui.theme.ContentRed
import com.labmate.app.ui.theme.SurfaceContainerHigh

@Composable
fun MultiSelectBar(
    selectedCount: Int,
    onTypeApply: (WellType, WellContentStyle) -> Unit,
    onClearSelected: () -> Unit,
    onSelectAll: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp),
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
        color = SurfaceContainerHigh,
        shadowElevation = 8.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: Selected Count
                Text(
                    text = "$selectedCount kuyu seçildi",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                // Center: WellType Chips
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val types = listOf(
                        WellType.TARGET to WellContentStyle.FILLED_BLUE,
                        WellType.CONTROL to WellContentStyle.FILLED_RED,
                        WellType.REFERENCE to WellContentStyle.FILLED_BROWN
                    )

                    types.forEach { (type, style) ->
                        val chipColor = when (style) {
                            WellContentStyle.FILLED_BLUE -> ContentBlue
                            WellContentStyle.FILLED_RED -> ContentRed
                            WellContentStyle.FILLED_BROWN -> ContentBrown
                            else -> MaterialTheme.colorScheme.outline
                        }
                        
                        SuggestionChip(
                            onClick = { onTypeApply(type, style) },
                            label = { Text(type.name.take(3)) },
                            colors = SuggestionChipDefaults.suggestionChipColors(
                                containerColor = chipColor.copy(alpha = 0.1f),
                                labelColor = chipColor
                            ),
                            border = SuggestionChipDefaults.suggestionChipBorder(
                                enabled = true,
                                borderColor = chipColor.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier.height(32.dp)
                        )
                    }
                }

                // Right: Actions
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClearSelected) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "Temizle",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "İptal",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
