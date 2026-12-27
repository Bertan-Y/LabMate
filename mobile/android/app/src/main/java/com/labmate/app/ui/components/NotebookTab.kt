package com.labmate.app.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.dp
import com.labmate.app.data.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotebookTab(
    project: Project,
    onUpdate: (Project) -> Unit,
    onNoteClick: (Int) -> Unit
) {
    val filteredNotes = project.labNotebook
        .mapIndexed { index, entry -> index to entry }
        .sortedByDescending { (_, entry) -> LabDefteriTarih.epochMillis(entry.timestamp) ?: Long.MIN_VALUE }
    val errorColor = MaterialTheme.colorScheme.error
    val onErrorColor = MaterialTheme.colorScheme.onError

    val currentProject by rememberUpdatedState(project)
    val currentOnUpdate by rememberUpdatedState(onUpdate)
    var noteToDelete by remember { mutableStateOf<NotebookEntry?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("LAB DEFTERİ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 88.dp)
            ) {
                items(
                    items = filteredNotes,
                    key = { (idx, note) -> "${note.id}_$idx" }
                ) { (originalIndex, note) ->
                    val currentIndex by rememberUpdatedState(originalIndex)
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = {
                            if (it == SwipeToDismissBoxValue.EndToStart) {
                                noteToDelete = note
                                false
                            } else false
                        }
                    )

                    SwipeToDismissBox(
                        state = dismissState,
                        enableDismissFromStartToEnd = false,
                        backgroundContent = {
                            val isSwiping = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart ||
                                dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart
                            val color = if (isSwiping) errorColor else Color.Transparent
                            Box(
                                modifier = Modifier.fillMaxSize().background(color, RoundedCornerShape(12.dp)).padding(horizontal = 20.dp),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                if (isSwiping) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Sil", tint = onErrorColor)
                                }
                            }
                        }
                    ) {
                        val noteExtras = remember(note.id) { JsonExtras.snapshot(JsonExtras.NOTE, note.id) }
                        val hasExperiment = !note.experimentId.isNullOrBlank() ||
                            note.attachedSetups.isNotEmpty() ||
                            noteExtras["bagli_deney_id"]?.takeIf { it.isJsonPrimitive }?.asString?.isNotBlank() == true ||
                            noteExtras["deney_id"]?.takeIf { it.isJsonPrimitive }?.asString?.isNotBlank() == true
                        val hasImage = note.images.isNotEmpty() ||
                            (noteExtras["ekler"]?.takeIf { it.isJsonArray }?.asJsonArray?.size() ?: 0) > 0
                        val arastirmaciMetni = remember(note.yapanlar) {
                            note.yapanlar.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { onNoteClick(currentIndex) },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = note.note.ifBlank { "(Boş not)" },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 3,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Rounded.CalendarMonth,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp),
                                                tint = MaterialTheme.colorScheme.tertiary
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = note.timestamp,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.tertiary
                                            )
                                        }
                                        if (arastirmaciMetni.isNotEmpty()) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    Icons.Rounded.People,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.onSurface
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = arastirmaciMetni,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    if (hasExperiment || hasImage) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (hasExperiment) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Science,
                                                    contentDescription = "Deney Seti Bağlı",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            if (hasImage) {
                                                Icon(
                                                    imageVector = Icons.Rounded.AttachFile,
                                                    contentDescription = "Resim Bağlı",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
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
        }

        var lastAddClickMs by remember { mutableStateOf(0L) }
        FloatingActionButton(
            onClick = { 
                val now = System.currentTimeMillis()
                if (now - lastAddClickMs > 600L) {
                    lastAddClickMs = now
                    val proj = currentProject
                    val newNote = NotebookEntry(
                        note = "",
                        timestamp = LabDefteriTarih.simdi()
                    )
                    val newList = java.util.concurrent.CopyOnWriteArrayList(proj.labNotebook).apply { add(newNote) }
                    currentOnUpdate(proj.copy(labNotebook = newList))
                    onNoteClick(newList.lastIndex)
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Yeni Not Ekle", tint = MaterialTheme.colorScheme.onPrimary)
        }

        noteToDelete?.let { note ->
            AlertDialog(
                onDismissRequest = { noteToDelete = null },
                title = { Text("Lab Defteri Notunu Sil") },
                text = { Text("Bu lab defteri kaydını silmek istediğinize emin misiniz?") },
                confirmButton = {
                    Button(
                        onClick = {
                            val proj = currentProject
                            val newList = java.util.concurrent.CopyOnWriteArrayList(
                                proj.labNotebook.filterNot { n -> n.id == note.id }
                            )
                            currentOnUpdate(proj.copy(labNotebook = newList))
                            noteToDelete = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { noteToDelete = null }) {
                        Text("İptal")
                    }
                }
            )
        }
    }
}

