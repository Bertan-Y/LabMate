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
import androidx.compose.ui.unit.sp
import com.labmate.app.data.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcedureTab(
    project: Project,
    repository: LabMateRepository,
    onProcedureClick: (Int) -> Unit,
    onUpdate: (Project) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val errorColor = MaterialTheme.colorScheme.error
    val onErrorColor = MaterialTheme.colorScheme.onError

    val currentProject by rememberUpdatedState(project)
    val currentOnUpdate by rememberUpdatedState(onUpdate)
    var procedureToDelete by remember { mutableStateOf<Procedure?>(null) }
    var procedureForQr by remember { mutableStateOf<Procedure?>(null) }

    val validProcedures = remember(project.procedures) {
        project.procedures.orEmpty().filterNotNull().mapIndexed { index, proc -> index to proc }
    }

    val filteredProcedures = remember(validProcedures, searchQuery) {
        validProcedures.filter { (_, proc) ->
            com.labmate.app.logic.AramaEslestirici.eslesiyorMuCoklu(
                listOf(proc.ad.orEmpty(), proc.sourceExperimentName.orEmpty()),
                searchQuery
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Prosedürlerde ara...", color = MaterialTheme.colorScheme.tertiary) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                shape = RoundedCornerShape(15.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))
            Text("PROSEDÜRLER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(
                    items = filteredProcedures,
                    key = { pair ->
                        val id = pair.second.id
                        if (!id.isNullOrBlank()) id else "proc_${pair.first}_${pair.second.ad.orEmpty()}"
                    }
                ) { (originalIndex, proc) ->
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = {
                            if (it == SwipeToDismissBoxValue.EndToStart) {
                                procedureToDelete = proc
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
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { onProcedureClick(originalIndex) },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(proc.ad.orEmpty().ifBlank { "İsimsiz Prosedür" }, fontWeight = FontWeight.Bold)
                                    if (!proc.sourceExperimentName.isNullOrBlank()) {
                                        Text(
                                            "Kaynak: ${proc.sourceExperimentName}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                    Text("${proc.protocolSteps?.size ?: 0} Adım", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                }
                                IconButton(onClick = { procedureForQr = proc }) {
                                    Icon(
                                        Icons.Rounded.QrCode2,
                                        contentDescription = "QR Kod ile Paylaş",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        
        FloatingActionButton(
            onClick = { 
                val newProc = Procedure(id = java.util.UUID.randomUUID().toString(), ad = "Yeni Prosedür")
                val currentProcs = project.procedures.orEmpty().filterNotNull()
                val newList = java.util.concurrent.CopyOnWriteArrayList(currentProcs).apply { add(newProc) }
                onUpdate(project.copy(procedures = newList))
                onProcedureClick(newList.lastIndex)
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Prosedür Ekle")
        }

        procedureToDelete?.let { proc ->
            AlertDialog(
                onDismissRequest = { procedureToDelete = null },
                title = { Text("Prosedürü Sil") },
                text = { Text("\"${proc.ad}\" prosedürünü silmek istediğinize emin misiniz?") },
                confirmButton = {
                    Button(
                        onClick = {
                            val proj = currentProject
                            val newList = java.util.concurrent.CopyOnWriteArrayList(
                                proj.procedures.orEmpty().filterNotNull().filterNot { p -> p.id == proc.id }
                            )
                            currentOnUpdate(proj.copy(procedures = newList))
                            procedureToDelete = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { procedureToDelete = null }) {
                        Text("İptal")
                    }
                }
            )
        }

        procedureForQr?.let { proc ->
            ProcedureQrShareDialog(
                procedure = proc,
                sourceProjectName = project.ad,
                onDismiss = { procedureForQr = null }
            )
        }
    }
}
