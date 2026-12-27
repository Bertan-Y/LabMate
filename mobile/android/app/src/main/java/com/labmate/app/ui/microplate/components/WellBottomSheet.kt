package com.labmate.app.ui.microplate.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.labmate.app.ui.microplate.PlateFormat
import com.labmate.app.ui.microplate.WellContentStyle
import com.labmate.app.ui.microplate.WellState
import com.labmate.app.ui.microplate.WellType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WellBottomSheet(
    well: WellState,
    format: PlateFormat,
    onDismiss: () -> Unit,
    onApply: (type: WellType, label: String, style: WellContentStyle, opacity: Float) -> Unit,
    onClear: () -> Unit
) {
    var labelText by remember(well) { mutableStateOf(well.label) }
    var selectedType by remember(well) { mutableStateOf(well.type) }
    var opacityValue by remember(well) { mutableStateOf(well.fillOpacity) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF242A33),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = well.id,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = selectedType.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp)
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Kapat",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Etiket TextField
            Text(
                text = "Etiket",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = labelText,
                onValueChange = { labelText = it },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface
                ),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Tip Seç (Chips)
            Text(
                text = "Tip Seç",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val types = listOf(
                    WellType.EMPTY,
                    WellType.TARGET,
                    WellType.CONTROL,
                    WellType.REFERENCE,
                    WellType.ERROR
                )
                
                types.forEach { type ->
                    val isSelected = selectedType == type
                    
                    val chipContentColor = when (type) {
                        WellType.EMPTY -> MaterialTheme.colorScheme.onSurfaceVariant
                        WellType.TARGET -> Color(0xFF4A90E2)
                        WellType.CONTROL -> Color(0xFFE24A4A)
                        WellType.REFERENCE -> Color(0xFF8B5A2B)
                        WellType.ERROR -> Color(0xFFE24A4A)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    
                    val chipBgColor = if (isSelected) chipContentColor else Color.Transparent
                    val chipTextColor = if (isSelected) Color.White else chipContentColor
                    
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .border(
                                width = 1.dp,
                                color = if (isSelected) Color.Transparent else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape
                            )
                            .background(chipBgColor)
                            .clickable { selectedType = type }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (type == WellType.REFERENCE) "REF" else type.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = chipTextColor
                        )
                    }
                }
            }

            // Slider (only for 48-well)
            if (format == PlateFormat.PLATE_48) {
                Spacer(modifier = Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Dolgu Opaklığı",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = String.format("%.1f", opacityValue),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Slider(
                    value = opacityValue,
                    onValueChange = { opacityValue = it },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Button(
                    onClick = {
                        val style = when (selectedType) {
                            WellType.EMPTY -> WellContentStyle.EMPTY
                            WellType.TARGET -> WellContentStyle.FILLED_BLUE
                            WellType.CONTROL -> WellContentStyle.FILLED_RED
                            WellType.REFERENCE -> WellContentStyle.FILLED_BROWN
                            WellType.ERROR -> WellContentStyle.FILLED_RED
                            WellType.SAMPLE -> WellContentStyle.FILLED_BLUE
                        }
                        onApply(selectedType, labelText, style, opacityValue)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    Text("Uygula")
                }

                OutlinedButton(
                    onClick = {
                        onClear()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Text("Temizle")
                }
            }
        }
    }
}
