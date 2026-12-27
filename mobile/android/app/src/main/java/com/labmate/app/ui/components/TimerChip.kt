package com.labmate.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.ui.viewmodel.ActiveTimer

@Composable
fun TimerChip(timer: ActiveTimer, onClick: () -> Unit, onDismiss: () -> Unit) {
    val minutes = timer.remainingSeconds / 60
    val seconds = timer.remainingSeconds % 60
    val timeStr = String.format("%02d:%02d", minutes, seconds)
    
    val borderColor = when {
        timer.remainingSeconds <= 10 -> Color.Red
        timer.remainingSeconds <= timer.totalSeconds / 2 -> Color.Yellow
        else -> Color.Green
    }
    
    val infiniteTransition = rememberInfiniteTransition(label = "Flash")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (timer.remainingSeconds <= 10) 0.3f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "Alpha"
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        border = BorderStroke(2.dp, borderColor),
        modifier = Modifier
            .alpha(if (timer.remainingSeconds <= 10) alpha else 1f)
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(16.dp), tint = borderColor)
            Spacer(Modifier.width(8.dp))
            val chipLabel = if (timer.label.isBlank() || timer.label == "Hızlı Zamanlayıcı" || timer.label == "Zamanlayıcı") {
                timeStr
            } else {
                "${timer.label} - $timeStr"
            }
            Text(chipLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Rounded.Close, null, modifier = Modifier.size(14.dp))
            }
        }
    }
}
