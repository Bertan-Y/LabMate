package com.labmate.app.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.ui.viewmodel.ActiveTimer

@Composable
fun FullScreenTimerView(
    timer: ActiveTimer,
    onMinimize: () -> Unit,
    onStop: () -> Unit
) {
    val minutes = timer.remainingSeconds / 60
    val seconds = timer.remainingSeconds % 60
    val timeStr = String.format("%02d:%02d", minutes, seconds)

    val progress = if (timer.totalSeconds > 0) {
        timer.remainingSeconds.toFloat() / timer.totalSeconds
    } else 0f

    val color = when {
        timer.remainingSeconds <= 10 -> Color.Red
        timer.remainingSeconds <= timer.totalSeconds / 2 -> Color.Yellow
        else -> MaterialTheme.colorScheme.primary
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.95f))
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.Start
        ) {
            IconButton(onClick = onMinimize) {
                Icon(
                    Icons.Rounded.FullscreenExit,
                    contentDescription = "Minimize",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        // Center Content
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (timer.label.isNotBlank() && timer.label != "Hızlı Zamanlayıcı" && timer.label != "Zamanlayıcı") {
                Text(
                    text = timer.label.uppercase(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(32.dp))
            }

            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = progress,
                    modifier = Modifier.size(280.dp),
                    color = color,
                    strokeWidth = 12.dp,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                
                Text(
                    text = timeStr,
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Black,
                    color = color
                )
            }
        }

        // Bottom Bar
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 64.dp)
        ) {
            if (timer.remainingSeconds <= 0) {
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00BFA5)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.height(64.dp).padding(horizontal = 24.dp)
                ) {
                    Text("✅ Süre Doldu - Prosedüre Dön", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            } else {
                FloatingActionButton(
                    onClick = onStop,
                    containerColor = Color.Red,
                    contentColor = Color.White,
                    shape = CircleShape,
                    modifier = Modifier.size(80.dp)
                ) {
                    Icon(
                        Icons.Rounded.Stop,
                        contentDescription = "Stop Timer",
                        modifier = Modifier.size(48.dp)
                    )
                }
            }
        }
    }
}
