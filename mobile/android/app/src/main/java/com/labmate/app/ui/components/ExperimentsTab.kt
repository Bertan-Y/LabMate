package com.labmate.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.Experiment
import com.labmate.app.data.ExperimentStatus
import com.labmate.app.data.Project
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExperimentsTab(
    project: Project,
    onUpdate: (Project) -> Unit,
    onExperimentClick: (Experiment) -> Unit,
    onDeleteExperiment: (String) -> Unit = {}
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var experimentToDelete by remember { mutableStateOf<Experiment?>(null) }

    Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = "PROJE DENEYLERİ (${project.experiments.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (project.experiments.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Science, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Henüz bir deney başlatılmamış.", color = MaterialTheme.colorScheme.tertiary, fontSize = 14.sp)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(project.experiments, key = { it.id }) { exp ->
                        val isActive = exp.durum == ExperimentStatus.ACTIVE
                        val containerColor = if (isActive) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surface
                        val borderColor = if (isActive) Color(0xFF81C784) else MaterialTheme.colorScheme.outlineVariant
                        val iconColor = if (isActive) Color(0xFF2E7D32) else Color.Gray

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = containerColor,
                            border = BorderStroke(1.dp, borderColor),
                            modifier = Modifier.fillMaxWidth().clickable { onExperimentClick(exp) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isActive) Color(0xFFC8E6C9) else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            if (isActive) Icons.Rounded.PlayArrow else if (exp.durum == ExperimentStatus.FINISHED) Icons.Rounded.Check else Icons.Rounded.Block,
                                            contentDescription = null,
                                            tint = iconColor,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = exp.ad,
                                        color = if (isActive) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Başlangıç: ${exp.baslangicZamani} | Bitiş: ${exp.planlananBitis}",
                                        color = if (isActive) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isActive) Color(0xFF4CAF50) else Color.Gray,
                                    modifier = Modifier.padding(start = 8.dp)
                                ) {
                                    Text(
                                        text = exp.durum.name,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                
                                if (exp.durum == ExperimentStatus.CANCELLED) {
                                    IconButton(
                                        onClick = { experimentToDelete = exp },
                                        modifier = Modifier.padding(start = 4.dp)
                                    ) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Sil", tint = Color(0xFFE53935))
                                    }
                                } else {
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = iconColor, modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            modifier = Modifier.align(Alignment.BottomEnd),
            containerColor = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Yeni Deney Başlat", tint = MaterialTheme.colorScheme.onPrimary)
        }
    }

    if (showAddDialog) {
        var ad by remember { mutableStateOf("") }
        var planlananBitis by remember { mutableStateOf("") }
        var arastirmacilar by remember { mutableStateOf("Araştırmacı") }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Yeni Deney Başlat", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ad,
                        onValueChange = { ad = it },
                        label = { Text("Deney Adı*") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = planlananBitis,
                        onValueChange = { planlananBitis = it },
                        label = { Text("Planlanan Bitiş Tarihi* (Örn: 20.05.2026)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = arastirmacilar,
                        onValueChange = { arastirmacilar = it },
                        label = { Text("Araştırmacılar (Virgülle ayırın)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (ad.isNotBlank() && planlananBitis.isNotBlank()) {
                            val newExp = Experiment(
                                ad = ad.trim(),
                                planlananBitis = planlananBitis.trim(),
                                arastirmacilar = java.util.concurrent.CopyOnWriteArrayList(arastirmacilar.split(",").map { it.trim() }.filter { it.isNotEmpty() })
                            )
                            val updatedList = java.util.concurrent.CopyOnWriteArrayList(project.experiments).apply { add(newExp) }
                            onUpdate(project.copy(experiments = updatedList))
                            showAddDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Başlat", color = MaterialTheme.colorScheme.onPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("İptal", color = MaterialTheme.colorScheme.tertiary)
                }
            }
        )
    }

    experimentToDelete?.let { exp ->
        AlertDialog(
            onDismissRequest = { experimentToDelete = null },
            title = { Text("Deneyi Sil") },
            text = { Text("\"${exp.ad}\" deneyini ve bağlı düzeneklerini silmek istediğinize emin misiniz?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteExperiment(exp.id)
                        experimentToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                }
            },
            dismissButton = {
                TextButton(onClick = { experimentToDelete = null }) {
                    Text("İptal")
                }
            }
        )
    }
}
