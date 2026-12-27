package com.labmate.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.rememberAsyncImagePainter
import com.labmate.app.data.*
import com.labmate.app.logic.AssignNormalize
import com.labmate.app.ui.components.AtamaSecici
import com.labmate.app.ui.viewmodel.LabMateViewModel
import com.labmate.app.ui.theme.*
import kotlinx.coroutines.flow.map
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodoDetailScreen(
    projectId: String,
    taskId: String,
    viewModel: LabMateViewModel,
    repository: LabMateRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val projectFlow = remember(projectId) { viewModel.getProject(projectId) }
    val projectState by projectFlow.collectAsState()
    val project = projectState

    val taskItem = remember(project, taskId) { project?.todoList?.find { it.id == taskId } }

    if (taskItem == null || project == null) {
        if (project != null) onBack() // Only back if we have project but no task
        return
    }

    var taskTitle by remember { mutableStateOf(taskItem.task) }
    var taskDesc by remember { mutableStateOf(taskItem.description) }
    var taskDate by remember { mutableStateOf(taskItem.date) }
    // §7.3 — atama seçim durumu: `assigned_to` yoksa eski `assignee` metninden türetilir.
    val kendiAdim = remember(project) { viewModel.kendiAdim(project) }
    val atamaAdaylari = remember(project) { viewModel.atanabilirKisiler(project) }
    var secilenler by remember {
        mutableStateOf(
            if (taskItem.assignedTo.isNotEmpty()) taskItem.assignedTo.toList()
            else AssignNormalize.gorevAdlari(taskItem.assignee, kendiAdim)
        )
    }
    var isDone by remember { mutableStateOf(taskItem.done) }
    
    val attachedMedia = remember { mutableStateListOf<String>().apply { addAll(taskItem.attachments) } }
    val attachedProcedures = remember { mutableStateListOf<String>().apply { addAll(taskItem.attachedProcedures) } }
    val selectedReminders = remember { mutableStateListOf<String>().apply { addAll(taskItem.reminders) } }

    var isEditing by remember { mutableStateOf(false) }
    var showAttachmentMenu by remember { mutableStateOf(false) }
    var tempPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var mediaUriToDelete by remember { mutableStateOf<String?>(null) }
    var showPlannerBottomSheet by remember { mutableStateOf(false) }
    val kullaniciEmail = repository.currentUserEmail.orEmpty()
    val atananMi = remember(taskItem, kendiAdim, kullaniciEmail) {
        com.labmate.app.logic.ExperimentPlannerLogic.atananArastirmaciMi(taskItem, kendiAdim, kullaniciEmail)
    }
    val bagliDeney = remember(project.experiments, taskItem.experimentId) {
        taskItem.experimentId?.let { eid -> project.experiments.find { it.id == eid } }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) {
            tempPhotoUri?.let { attachedMedia.add(it.toString()) }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { attachedMedia.add(it.toString()) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Görev Detayı",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = "Geri", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (isEditing) {
                            val updatedTask = taskItem.copy(
                                task = taskTitle,
                                description = taskDesc,
                                date = taskDate,
                                assignee = secilenler.joinToString(", "),
                                assignedTo = java.util.concurrent.CopyOnWriteArrayList(secilenler),
                                done = isDone,
                                attachments = java.util.concurrent.CopyOnWriteArrayList(attachedMedia),
                                attachedProcedures = java.util.concurrent.CopyOnWriteArrayList(attachedProcedures),
                                reminders = java.util.concurrent.CopyOnWriteArrayList(selectedReminders)
                            )

                            // Cancel old reminders and schedule new ones if changed
                            if (taskItem.reminders != selectedReminders || taskItem.date != taskDate || taskItem.task != taskTitle) {
                                taskItem.reminders.forEach { code ->
                                    com.labmate.app.notifications.NotificationHelper.cancelReminder(context, taskItem.id, code)
                                }
                                selectedReminders.forEach { code ->
                                    com.labmate.app.notifications.NotificationHelper.scheduleReminder(context, taskItem.id, taskTitle, taskDate, code)
                                }
                            }

                            val updatedList = java.util.concurrent.CopyOnWriteArrayList(project.todoList).apply {
                                val idx = indexOfFirst { it.id == taskId }
                                if (idx != -1) set(idx, updatedTask)
                            }
                            viewModel.updateProject(project.copy(todoList = updatedList))
                        }
                        isEditing = !isEditing
                    }) {
                        Icon(if (isEditing) Icons.Rounded.Save else Icons.Rounded.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = isDone,
                    onCheckedChange = {
                        if (!atananMi) {
                            android.widget.Toast.makeText(
                                context,
                                "Bu görevi yalnızca atanan araştırmacılar tamamlayabilir.",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            isDone = it
                        }
                    },
                    enabled = isEditing && atananMi,
                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                )
                if (isEditing) {
                    OutlinedTextField(
                        value = taskTitle,
                        onValueChange = { taskTitle = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Görev Başlığı") }
                    )
                } else {
                    Text(taskTitle, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            FilledTonalButton(
                onClick = { showPlannerBottomSheet = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.EventRepeat, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Planlama, Onay & Erteleme Talebi İşlemleri")
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Info Row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("TARİH", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    if (isEditing) {
                        OutlinedTextField(value = taskDate, onValueChange = { taskDate = it }, modifier = Modifier.fillMaxWidth())
                    } else {
                        Text(taskDate, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("SORUMLU", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    if (isEditing) {
                        AtamaSecici(
                            secilenler = secilenler,
                            onDegisiklik = { secilenler = it },
                            adaylar = atamaAdaylari,
                            kendiAdim = kendiAdim,
                            etiket = null
                        )
                    } else {
                        Text(
                            AssignNormalize.listeGorunumu(secilenler, kendiAdim),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
            Text("AÇIKLAMA", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            if (isEditing) {
                OutlinedTextField(
                    value = taskDesc,
                    onValueChange = { taskDesc = it },
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    placeholder = { Text("Detayları ekleyin...") }
                )
            } else {
                Text(taskDesc.ifBlank { "Açıklama yok" }, color = MaterialTheme.colorScheme.onSurface)
            }

            Spacer(modifier = Modifier.height(24.dp))
            Text("EKLER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            
            if (attachedMedia.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().height(100.dp).padding(vertical = 8.dp)
                ) {
                    items(attachedMedia) { uri ->
                        Box {
                            Card(shape = RoundedCornerShape(8.dp), modifier = Modifier.size(100.dp)) {
                                androidx.compose.foundation.Image(
                                    painter = rememberAsyncImagePainter(uri),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                )
                            }
                            if (isEditing) {
                                IconButton(
                                    onClick = { mediaUriToDelete = uri },
                                    modifier = Modifier.align(Alignment.TopEnd).size(24.dp).background(Color.Black.copy(0.5f), RoundedCornerShape(12.dp))
                                ) {
                                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (isEditing) {
                Button(
                    onClick = { showAttachmentMenu = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)
                ) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Medya Ekle")
                }

                DropdownMenu(expanded = showAttachmentMenu, onDismissRequest = { showAttachmentMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Kamera") },
                        leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null) },
                        onClick = {
                            showAttachmentMenu = false
                            val photoFile = File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES), "IMG_${System.currentTimeMillis()}.jpg")
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                            tempPhotoUri = uri
                            cameraLauncher.launch(uri)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Galeri") },
                        leadingIcon = { Icon(Icons.Rounded.Collections, null) },
                        onClick = {
                            showAttachmentMenu = false
                            galleryLauncher.launch("image/*")
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
            Text("BAĞLI PROSEDÜRLER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                attachedProcedures.forEach { proc ->
                    SuggestionChip(
                        onClick = { /* Navigate to procedure? */ },
                        label = { Text(proc) },
                        icon = { Icon(Icons.Rounded.Biotech, null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("HATIRLATICI KODLARI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.weight(1f))
                if (isEditing) {
                    IconButton(onClick = { /* Could add custom picker */ }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Notifications, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            val options = listOf("10m" to "10 Dakika", "1h" to "1 Saat", "1d" to "1 Gün", "15d" to "15 Gün", "1m" to "1 Ay")
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { (code, label) ->
                    if (isEditing) {
                        FilterChip(
                            selected = selectedReminders.contains(code),
                            onClick = { 
                                if (selectedReminders.contains(code)) selectedReminders.remove(code) 
                                else selectedReminders.add(code) 
                            },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    } else if (selectedReminders.contains(code)) {
                        AssistChip(
                            onClick = { },
                            label = { Text(label, fontSize = 11.sp) },
                            leadingIcon = { Icon(Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(14.dp)) }
                        )
                    }
                }
            }
        }

        mediaUriToDelete?.let { uri ->
            AlertDialog(
                onDismissRequest = { mediaUriToDelete = null },
                title = { Text("Eki Sil") },
                text = { Text("Bu medya ekini kaldırmak istediğinize emin misiniz?") },
                confirmButton = {
                    Button(
                        onClick = {
                            attachedMedia.remove(uri)
                            mediaUriToDelete = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { mediaUriToDelete = null }) {
                        Text("İptal")
                    }
                }
            )
        }

        if (showPlannerBottomSheet) {
            com.labmate.app.ui.components.PlanTaskDetailBottomSheet(
                project = project,
                experiment = bagliDeney,
                task = taskItem,
                kendiAdim = kendiAdim,
                kullaniciEmail = kullaniciEmail,
                onDismiss = { showPlannerBottomSheet = false },
                onUpdateTask = { updated ->
                    isDone = updated.done
                    val updatedList = java.util.concurrent.CopyOnWriteArrayList(
                        project.todoList.map { if (it.id == updated.id) updated else it }
                    )
                    viewModel.updateProject(project.copy(todoList = updatedList))
                }
            )
        }
    }
}
