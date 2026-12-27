package com.labmate.app.ui.microplate

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.labmate.app.ui.microplate.components.MicroplateGrid
import com.labmate.app.ui.microplate.components.MultiSelectBar
import com.labmate.app.ui.microplate.components.PlateFormatSelector
import com.labmate.app.ui.microplate.components.WellDetailPanel

// Bileşen hiyerarşisi:
// MicroplateScreen
// ├── başlık (Text × 2)
// ├── PlateFormatSelector (Row → 4× FormatChip)
// ├── AnimatedContent
// │   └── MicroplateGrid
// │       ├── sütun etiket satırı (Row)
// │       └── veri satırları (Row × rows.size)
// │           ├── satır etiketi (Text)
// │           └── WellItem (× cols) 
// ├── MultiSelectActionBar (AnimatedVisibility)
// └── WellDetailPanel (AnimatedVisibility)

@Composable
fun MicroplateScreen(
    viewModel: MicroplateViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                viewModel.saveState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Ambient background: animated radial gradient
        val infiniteTransition = rememberInfiniteTransition(label = "ambientGlow")
        val offsetY by infiniteTransition.animateFloat(
            initialValue = -20f,
            targetValue = 20f,
            animationSpec = infiniteRepeatable(
                animation = tween(4000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ambientGlowY"
        )
        val primaryColor = MaterialTheme.colorScheme.primary

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = 0.33f),
                                Color.Transparent
                            ),
                            center = Offset(size.width / 2f, size.height / 2f + offsetY.dp.toPx()),
                            radius = 800f
                        )
                    )
                }
                .align(Alignment.TopCenter)
        )

        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. BAŞLIK ALANI
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Precision Analytical System",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Microplate View",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 2. FORMAT SEÇİCİ
            PlateFormatSelector(
                selectedFormat = uiState.format,
                onFormatSelected = { viewModel.changeFormat(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))

            // 3. IZGARA (flex-1, kaydırılabilir)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = uiState.format,
                    transitionSpec = {
                        fadeIn(tween(300)) togetherWith fadeOut(tween(300))
                    },
                    label = "MicroplateGridAnimation"
                ) { hedefFormat ->
                    MicroplateGrid(
                        uiState = uiState.copy(format = hedefFormat),
                        onWellClick = { id -> viewModel.toggleSelection(id) },
                        onWellLongClick = { id -> 
                            if (!uiState.isMultiSelectMode) {
                                viewModel.enterMultiSelectMode()
                            }
                            viewModel.toggleMultiSelect(id) 
                        }
                    )
                }
            }

            // Bottom Spacing for panels
            Spacer(modifier = Modifier.height(100.dp))
        }

        AnimatedVisibility(
            visible = uiState.isMultiSelectMode,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            MultiSelectBar(
                selectedCount = uiState.multiSelectedIds.size,
                onTypeApply = { type, style -> viewModel.setWellsType(uiState.multiSelectedIds, type, style) },
                onClearSelected = { viewModel.setWellsType(uiState.multiSelectedIds, WellType.EMPTY, WellContentStyle.EMPTY) },
                onSelectAll = { viewModel.selectAll() },
                onCancel = { viewModel.exitMultiSelectMode() }
            )
        }

        // 5. WELL DETAIL PANEL
        if (!uiState.isMultiSelectMode) {
            WellDetailPanel(
                well = uiState.selectedWell,
                onTypeChange = { type, style -> 
                    uiState.selectedWellId?.let { id ->
                        viewModel.setWellType(id, type, "", style)
                    }
                },
                onDeselect = { viewModel.clearSelection() },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}
