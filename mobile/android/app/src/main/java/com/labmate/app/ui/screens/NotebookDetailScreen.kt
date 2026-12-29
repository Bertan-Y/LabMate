package com.labmate.app.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.rememberAsyncImagePainter
import com.labmate.app.data.LabMateRepository
import com.labmate.app.ui.viewmodel.LabMateViewModel
import com.labmate.app.data.NotebookEntry
import com.labmate.app.data.Project
import com.labmate.app.ui.theme.*
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotebookDetailScreen(
    projectId: String,
    noteIndex: Int,
    viewModel: LabMateViewModel,
    repository: LabMateRepository,
    autoStartMic: Boolean = false,
    onBack: () -> Unit,
    onSetupClick: (String, String) -> Unit = { _, _ -> },
    onProcedureClick: (String, Int) -> Unit = { _, _ -> },
    onOpenScanner: () -> Unit = {},
    onSampleSelected: (com.labmate.app.data.SampleMaster) -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    
    val projectFlow = remember(projectId) { viewModel.getProject(projectId) }
    val project by projectFlow.collectAsState()

    var noteText by remember { mutableStateOf("") }
    var timestamp by remember { mutableStateOf("") }
    var participants by remember { mutableStateOf("") }
    var isEditing by remember { mutableStateOf(false) }
    var showAttachmentMenu by remember { mutableStateOf(false) }
    var showProcedureSelector by remember { mutableStateOf(false) }
    var showSetupSelector by remember { mutableStateOf(false) }
    var fullscreenImageIndex by remember { mutableStateOf<Int?>(null) }
    val currentImages = remember { mutableStateListOf<String>() }
    val attachedSetups = remember { mutableStateListOf<String>() }
    val attachedProcedures = remember { mutableStateListOf<String>() }

    var initializedNoteKey by remember(projectId, noteIndex) { mutableStateOf<String?>(null) }

    // Use a stable reference to the note we are editing
    val noteData = remember(project, noteIndex) {
        if (project != null) {
            if (noteIndex == -1) {
                project!!.labNotebook.lastOrNull()
            } else {
                project?.labNotebook?.getOrNull(noteIndex)
            }
        } else null
    }

    fun updateCurrentNoteInProject(updatedNote: NotebookEntry) {
        val currentProject = project ?: return
        val idx = if (noteIndex == -1) currentProject.labNotebook.lastIndex else noteIndex
        if (idx !in currentProject.labNotebook.indices) return
        val updatedList = java.util.concurrent.CopyOnWriteArrayList(currentProject.labNotebook).apply {
            if (idx in indices) set(idx, updatedNote)
        }
        viewModel.updateProject(currentProject.copy(labNotebook = updatedList))
    }

    LaunchedEffect(noteData, noteIndex) {
        val note = noteData ?: return@LaunchedEffect
        val key = "${note.id}_$noteIndex"
        if (initializedNoteKey != key) {
            noteText = note.note
            timestamp = note.timestamp
            participants = note.yapanlar.joinToString(", ")
            currentImages.clear()
            currentImages.addAll(note.images)
            attachedSetups.clear()
            attachedSetups.addAll(note.attachedSetups)
            attachedProcedures.clear()
            attachedProcedures.addAll(note.procedures)
            initializedNoteKey = key

            if (note.note.isBlank() && note.images.isEmpty() && note.protocol.isEmpty()) {
                isEditing = true
            }
        }
    }

    if (project == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val voiceState by com.labmate.app.logic.VoiceAssistantManager.state.collectAsState()
    val isListening = voiceState == com.labmate.app.logic.VoiceState.LISTENING

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            val forceIntent = Intent(context, com.labmate.app.logic.VoiceAssistantService::class.java).apply {
                putExtra("FORCE_LISTEN", true)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(forceIntent)
            } else {
                context.startService(forceIntent)
            }
        } else {
            Toast.makeText(context, "Ses kaydı izni verilmedi.", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(autoStartMic) {
        if (autoStartMic) {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val saveNote = {
        if (noteData != null) {
            viewModel.saveNote(
                projectId = projectId,
                noteIndex = noteIndex,
                text = noteText,
                timestamp = timestamp,
                participants = participants,
                images = currentImages.toList(),
                attachedSetups = attachedSetups.toList(),
                attachedProcedures = attachedProcedures.toList()
            )
            isEditing = false
            Toast.makeText(context, "Not kaydedildi", Toast.LENGTH_SHORT).show()
        }
    }

    com.labmate.app.ui.components.ListenForLocalVoiceCommand(viewModel) { intent ->
        if (intent is com.labmate.app.logic.CommandParser.LocalVoiceIntent.SaveDocument) {
            if (isEditing) {
                saveNote()
            }
        }
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            com.labmate.app.logic.VoiceAssistantManager.lastRecognizedText.collect { text ->
                if (text.isNotBlank() && isListening) {
                    val isCommand = text.lowercase().contains("kaydet")
                    if (!isCommand) {
                        noteText += " " + text
                    }
                }
            }
        }
    }

    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            val savedPath = viewModel.saveNotebookImage(context, projectId, it) ?: it.toString()
            val updatedImages = java.util.concurrent.CopyOnWriteArrayList(currentImages).apply { add(savedPath) }
            currentImages.clear()
            currentImages.addAll(updatedImages)
            
            val currentNote = noteData ?: return@let
            val updatedNote = currentNote.copy(images = updatedImages)
            updateCurrentNoteInProject(updatedNote)
        }
    }

    if (showProcedureSelector) {
        AlertDialog(
            onDismissRequest = { showProcedureSelector = false },
            title = { Text("Prosedür Bağla") },
            text = {
                val procedures = project?.procedures ?: emptyList()
                if (procedures.isEmpty()) {
                    Text("Bağlanacak prosedür bulunamadı.")
                } else {
                    androidx.compose.foundation.lazy.LazyColumn {
                        items(procedures) { proc ->
                            ListItem(
                                headlineContent = { Text(proc.ad) },
                                supportingContent = {
                                    val stepCount = if (proc.protocolSteps.isNotEmpty()) {
                                        proc.protocolSteps.size
                                    } else {
                                        proc.adimlar.split("\n").filter { it.isNotBlank() }.size
                                    }
                                    Text("$stepCount Adım | ${proc.malzemeler.size} Malzeme")
                                },
                                leadingContent = {
                                    Icon(Icons.Rounded.Biotech, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                },
                                modifier = Modifier.clickable {
                                    if (!attachedProcedures.contains(proc.ad)) {
                                        attachedProcedures.add(proc.ad)
                                    }
                                    val currentNote = noteData
                                    if (currentNote != null) {
                                        val yeniProsedurler = java.util.concurrent.CopyOnWriteArrayList(attachedProcedures)
                                        // Prosedür adımlarını not protokolüne de kopyala
                                        val yeniProtokol = java.util.concurrent.CopyOnWriteArrayList(currentNote.protocol)
                                        if (proc.protocolSteps.isNotEmpty()) {
                                            proc.protocolSteps.forEach { step ->
                                                yeniProtokol.add(step.copy(completedAt = null))
                                            }
                                        } else if (proc.adimlar.isNotBlank()) {
                                            proc.adimlar.split("\n").filter { it.isNotBlank() }.forEach { st ->
                                                yeniProtokol.add(com.labmate.app.data.ProcedureStep(type = "ACTION", action = st))
                                            }
                                        }
                                        val updatedNote = currentNote.copy(
                                            procedures = yeniProsedurler,
                                            protocol = yeniProtokol
                                        )
                                        val updatedList = java.util.concurrent.CopyOnWriteArrayList(project!!.labNotebook).apply { 
                                            val idx = if (noteIndex == -1) size - 1 else noteIndex
                                            if (idx in indices) set(idx, updatedNote) else add(updatedNote)
                                        }
                                        viewModel.updateProject(project!!.copy(labNotebook = updatedList))
                                        Toast.makeText(context, "\"${proc.ad}\" prosedürü deftere eklendi", Toast.LENGTH_SHORT).show()
                                    }
                                    showProcedureSelector = false
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProcedureSelector = false }) { Text("Kapat") }
            }
        )
    }

    if (showSetupSelector) {
        AlertDialog(
            onDismissRequest = { showSetupSelector = false },
            title = { Text("Deney Düzeneği Bağla") },
            text = {
                val setups = project?.dosyalar?.filter { it.experimentSetupContainer != null } ?: emptyList()
                if (setups.isEmpty()) {
                    Text("Bağlanacak plate veya tüp düzeneği bulunamadı.")
                } else {
                    androidx.compose.foundation.lazy.LazyColumn {
                        items(setups) { setup ->
                            ListItem(
                                headlineContent = { Text(setup.name) },
                                supportingContent = {
                                    val st = setup.experimentSetupContainer?.setupType
                                    Text(
                                        when (st) {
                                            "MICROPLATE" -> "Plate (${setup.experimentSetupContainer?.plateType})"
                                            "PETRI" -> "Petri Grubu (${setup.experimentSetupContainer?.petris?.size ?: 0} petri)"
                                            "ERLEN" -> "Erlen Kültür (${setup.experimentSetupContainer?.erlens?.size ?: 0} erlen)"
                                            "BOTTLE" -> "Şişe (${setup.experimentSetupContainer?.volumeMl?.toInt() ?: 1000} mL)"
                                            else -> "Tüp Sporu (Rack)"
                                        }
                                    )
                                },
                                modifier = Modifier.clickable {
                                    if (!attachedSetups.contains(setup.id)) {
                                        attachedSetups.add(setup.id)
                                        val currentNote = noteData
                                        if (currentNote != null) {
                                            val updatedNote = currentNote.copy(attachedSetups = java.util.concurrent.CopyOnWriteArrayList(attachedSetups))
                                            updateCurrentNoteInProject(updatedNote)
                                        }
                                    }
                                    showSetupSelector = false
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSetupSelector = false }) { Text("Kapat") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Lab Defteri Kaydı",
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
                    if (isEditing) {
                        IconButton(onClick = { showAttachmentMenu = true }) {
                            Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Ekle", tint = MaterialTheme.colorScheme.primary)
                        }
                        
                        DropdownMenu(
                            expanded = showAttachmentMenu,
                            onDismissRequest = { showAttachmentMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Resim Ekle") },
                                leadingIcon = { Icon(Icons.Rounded.Image, null) },
                                onClick = {
                                    showAttachmentMenu = false
                                    photoLauncher.launch("image/*")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Prosedür Bağla") },
                                leadingIcon = { Icon(Icons.Rounded.Biotech, null) },
                                onClick = {
                                    showAttachmentMenu = false
                                    showProcedureSelector = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Deney Düzeneği Bağla") },
                                leadingIcon = { Icon(Icons.Rounded.ViewModule, null) },
                                onClick = {
                                    showAttachmentMenu = false
                                    showSetupSelector = true
                                }
                            )
                        }

                        IconButton(onClick = {
                            if (isListening) {
                                val stopIntent = Intent(context, com.labmate.app.logic.VoiceAssistantService::class.java).apply {
                                    putExtra("STOP_LISTENING", true)
                                }
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                    context.startForegroundService(stopIntent)
                                } else {
                                    context.startService(stopIntent)
                                }
                            } else {
                                recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }) {
                            Icon(
                                if (isListening) Icons.Rounded.StopCircle else Icons.Rounded.Mic,
                                contentDescription = "Sesle Yaz",
                                tint = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (noteData != null) {
                        IconButton(onClick = {
                            if (isEditing) {
                                saveNote()
                            } else {
                                isEditing = true
                            }
                        }) {
                            Icon(if (isEditing) Icons.Rounded.Save else Icons.Rounded.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        if (noteData == null) {
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(32.dp),
                    strokeWidth = 3.dp
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                if (isEditing) {
                    OutlinedTextField(
                        value = timestamp,
                        onValueChange = { timestamp = it },
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent
                        )
                    )
                } else {
                    Text(timestamp, color = MaterialTheme.colorScheme.tertiary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
                
                Divider(modifier = Modifier.width(1.dp).height(20.dp), color = MaterialTheme.colorScheme.outline)
                Spacer(modifier = Modifier.width(8.dp))
                
                Icon(Icons.Rounded.People, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                if (isEditing) {
                    OutlinedTextField(
                        value = participants,
                        onValueChange = { participants = it },
                        modifier = Modifier.weight(2f),
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent
                        )
                    )
                } else {
                    Text(participants, color = MaterialTheme.colorScheme.tertiary, fontSize = 13.sp, modifier = Modifier.weight(2f))
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // BACKLINKS TO EXPERIMENT SETUPS
            if (attachedSetups.isNotEmpty()) {
                Text("Bağlı Deney Düzenekleri", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    items(attachedSetups) { setupId ->
                        val setupFile = project?.dosyalar?.find { it.id == setupId }
                        if (setupFile != null) {
                            AssistChip(
                                onClick = { onSetupClick(projectId, setupId) },
                                label = { Text(setupFile.name) },
                                leadingIcon = {
                                    val ikon = when (setupFile.experimentSetupContainer?.setupType) {
                                        "MICROPLATE" -> Icons.Rounded.Apps
                                        "PETRI" -> Icons.Rounded.Biotech
                                        "ERLEN" -> Icons.Rounded.LocalDrink
                                        "BOTTLE" -> Icons.Rounded.WaterDrop
                                        else -> Icons.Rounded.Science
                                    }
                                    Icon(ikon, null, modifier = Modifier.size(16.dp))
                                },
                                trailingIcon = if (isEditing) {
                                    { Icon(Icons.Rounded.Close, null, modifier = Modifier.size(16.dp).clickable { attachedSetups.remove(setupId) }) }
                                } else null
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // BACKLINKS TO PROCEDURES
            if (attachedProcedures.isNotEmpty()) {
                Text("Bağlı Prosedürler", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    items(attachedProcedures) { procAd ->
                        AssistChip(
                            onClick = {
                                val procIdx = project?.procedures?.indexOfFirst { it.ad == procAd } ?: -1
                                if (procIdx != -1) {
                                    onProcedureClick(projectId, procIdx)
                                }
                            },
                            label = { Text(procAd) },
                            leadingIcon = { Icon(Icons.Rounded.Biotech, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) },
                            trailingIcon = if (isEditing) {
                                {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Kaldır",
                                        modifier = Modifier.size(16.dp).clickable {
                                            attachedProcedures.remove(procAd)
                                            val currentNote = noteData
                                            if (currentNote != null) {
                                                val updatedNote = currentNote.copy(procedures = java.util.concurrent.CopyOnWriteArrayList(attachedProcedures))
                                                val updatedList = java.util.concurrent.CopyOnWriteArrayList(project!!.labNotebook).apply {
                                                    val idx = if (noteIndex == -1) size - 1 else noteIndex
                                                    if (idx in indices) set(idx, updatedNote)
                                                }
                                                viewModel.updateProject(project!!.copy(labNotebook = updatedList))
                                            }
                                        }
                                    )
                                }
                            } else null
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (currentImages.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().height(120.dp)
                ) {
                    itemsIndexed(currentImages) { index, imgUri ->
                        val imageModel: Any = if (imgUri.startsWith("/")) java.io.File(imgUri) else imgUri
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .size(120.dp)
                                .clickable { fullscreenImageIndex = index }
                        ) {
                            Image(
                                painter = rememberAsyncImagePainter(imageModel),
                                contentDescription = "Not görseli ${index + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            fullscreenImageIndex?.let { activeIdx ->
                val safeIdx = activeIdx.coerceIn(0, (currentImages.size - 1).coerceAtLeast(0))
                val activeUri = currentImages.getOrNull(safeIdx)
                if (activeUri != null) {
                    val imageModel: Any = if (activeUri.startsWith("/")) java.io.File(activeUri) else activeUri
                    var scale by remember(safeIdx) { mutableStateOf(1f) }
                    var offset by remember(safeIdx) { mutableStateOf(Offset.Zero) }

                    Dialog(
                        onDismissRequest = { fullscreenImageIndex = null },
                        properties = DialogProperties(usePlatformDefaultWidth = false)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.95f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(safeIdx) {
                                        detectTapGestures(
                                            onDoubleTap = {
                                                if (scale > 1.05f) {
                                                    scale = 1f
                                                    offset = Offset.Zero
                                                } else {
                                                    scale = 2.5f
                                                }
                                            }
                                        )
                                    }
                                    .pointerInput(safeIdx) {
                                        detectTransformGestures { _, pan, zoom, _ ->
                                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                                            scale = newScale
                                            if (newScale <= 1.01f) {
                                                offset = Offset.Zero
                                            } else {
                                                val maxPan = 1200f * (newScale - 1f)
                                                offset = Offset(
                                                    x = (offset.x + pan.x).coerceIn(-maxPan, maxPan),
                                                    y = (offset.y + pan.y).coerceIn(-maxPan, maxPan)
                                                )
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = rememberAsyncImagePainter(imageModel),
                                    contentDescription = "Tam ekran görsel ${safeIdx + 1}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer(
                                            scaleX = scale,
                                            scaleY = scale,
                                            translationX = offset.x,
                                            translationY = offset.y
                                        )
                                )
                            }

                            // Top overlay bar: index indicator, reset zoom, close
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${safeIdx + 1} / ${currentImages.size}",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (scale > 1.05f) {
                                        TextButton(
                                            onClick = {
                                                scale = 1f
                                                offset = Offset.Zero
                                            }
                                        ) {
                                            Icon(
                                                Icons.Rounded.ZoomOutMap,
                                                contentDescription = "Yakınlaştırmayı Sıfırla",
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text("Sıfırla", color = Color.White, fontSize = 12.sp)
                                        }
                                    }
                                    IconButton(onClick = { fullscreenImageIndex = null }) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Kapat",
                                            tint = Color.White
                                        )
                                    }
                                }
                            }

                            if (currentImages.size > 1) {
                                if (safeIdx > 0) {
                                    IconButton(
                                        onClick = { fullscreenImageIndex = safeIdx - 1 },
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .padding(12.dp)
                                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                    ) {
                                        Icon(
                                            Icons.Rounded.ChevronLeft,
                                            contentDescription = "Önceki Görsel",
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                if (safeIdx < currentImages.lastIndex) {
                                    IconButton(
                                        onClick = { fullscreenImageIndex = safeIdx + 1 },
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .padding(12.dp)
                                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                    ) {
                                        Icon(
                                            Icons.Rounded.ChevronRight,
                                            contentDescription = "Sonraki Görsel",
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Smart Citation Engine & Transformation
            val citationsMap = noteData?.citations ?: emptyMap()
            val visualTransformation = remember(citationsMap) {
                androidx.compose.ui.text.input.VisualTransformation { text ->
                    val annotated = androidx.compose.ui.text.AnnotatedString.Builder(text.text).apply {
                        val str = text.text
                        val regex = Regex("\"([^\"]+)\"")
                        regex.findAll(str).forEach { match ->
                            val code = match.groupValues[1]
                            if (citationsMap.containsKey(code)) {
                                addStyle(
                                    style = androidx.compose.ui.text.SpanStyle(
                                        color = Color(0xFF0066CC),
                                        fontWeight = FontWeight.Bold,
                                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                                    ),
                                    start = match.range.first,
                                    end = match.range.last + 1
                                )
                            }
                        }
                    }.toAnnotatedString()
                    androidx.compose.ui.text.input.TransformedText(annotated, androidx.compose.ui.text.input.OffsetMapping.Identity)
                }
            }

            if (isEditing) {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { newText ->
                        noteText = newText
                        if (newText.endsWith("\"") && newText.length > 1) {
                            val job = coroutineScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                                val lastQuoteIdx = newText.lastIndexOf('"', newText.length - 2)
                                if (lastQuoteIdx != -1) {
                                    val citedCode = newText.substring(lastQuoteIdx + 1, newText.length - 1)
                                    if (citedCode.isNotBlank()) {
                                        val sample = project?.samples?.find { it.sampleId.equals(citedCode.trim(), ignoreCase = true) }
                                        if (sample != null) {
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                                noteData?.citations?.put(citedCode.trim(), sample.name)
                                                Toast.makeText(context, "Atıf eklendi: ${sample.name}", Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                                onOpenScanner()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).defaultMinSize(minHeight = 400.dp),
                    placeholder = { Text("Notunuzu yazın... Atıf için \"kod\" yazın", color = MaterialTheme.colorScheme.tertiary) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                    visualTransformation = visualTransformation,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedBorderColor = MaterialTheme.colorScheme.primary
                    ),
                    shape = RoundedCornerShape(8.dp)
                )
            } else {
                val annotatedText = remember(noteText, citationsMap) {
                    androidx.compose.ui.text.AnnotatedString.Builder(noteText).apply {
                        val str = noteText
                        val regex = Regex("\"([^\"]+)\"")
                        regex.findAll(str).forEach { match ->
                            val code = match.groupValues[1]
                            if (citationsMap.containsKey(code)) {
                                addStyle(
                                    style = androidx.compose.ui.text.SpanStyle(
                                        color = Color(0xFF0066CC),
                                        fontWeight = FontWeight.Bold,
                                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                                    ),
                                    start = match.range.first,
                                    end = match.range.last + 1
                                )
                                addStringAnnotation("CITATION", code, match.range.first, match.range.last + 1)
                            }
                        }
                    }.toAnnotatedString()
                }

                androidx.compose.foundation.text.ClickableText(
                    text = annotatedText,
                    onClick = { offset ->
                        annotatedText.getStringAnnotations("CITATION", offset, offset).firstOrNull()?.let { annotation ->
                            val code = annotation.item
                            val sample = project?.samples?.find { it.sampleId.equals(code, ignoreCase = true) }
                            if (sample != null) {
                                onSampleSelected(sample)
                            }
                        }
                    },
                    style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface, lineHeight = 24.sp),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 400.dp).padding(8.dp)
                )
            }

            if (noteData != null) {
                Spacer(modifier = Modifier.height(24.dp))
                Divider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(16.dp))

                // PROTOCOL STEPS SECTION
                var showAddProtocolStep by remember { mutableStateOf(false) }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Protokol Adımları (${noteData.protocol.size})", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { showAddProtocolStep = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Adım Ekle")
                    }
                }

                if (noteData.protocol.isEmpty()) {
                    Text("Bu nota henüz dinamik protokol adımı eklenmedi.", fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        noteData.protocol.forEachIndexed { i, step ->
                            val adimArkaPlan = com.labmate.app.ui.components.adimArkaplanRenk(step.type, step.durationSeconds)
                            val adimVurgu = com.labmate.app.ui.components.adimVurguRengi(step.type, step.durationSeconds)
                            val adimMetin = com.labmate.app.ui.components.adimMetinRengi(step.type)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = adimArkaPlan,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                when (step.type) {
                                                    "ACTION" -> Icons.Rounded.PlayArrow
                                                    "MEASUREMENT" -> Icons.Rounded.Straighten
                                                    else -> Icons.Rounded.HourglassEmpty
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                                tint = adimVurgu
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            when (step.type) {
                                                "ACTION" -> "Aksiyon: ${step.action}"
                                                "MEASUREMENT" -> "Ölçüm: ${com.labmate.app.ui.screens.olcumAdimiMetni(step)}"
                                                else -> "Bekleme: ${step.durationSeconds} sn"
                                            },
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            color = adimMetin
                                        )
                                        if (step.description.isNotEmpty() && step.type != "MEASUREMENT") {
                                            Text(step.description, fontSize = 12.sp, color = adimMetin.copy(alpha = 0.8f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (showAddProtocolStep) {
                    var stepType by remember { mutableStateOf("ACTION") }
                    var actionText by remember { mutableStateOf("") }
                    var durationSec by remember { mutableStateOf("") }
                    var descText by remember { mutableStateOf("") }
                    var measuredValueText by remember { mutableStateOf("") }
                    var unitText by remember { mutableStateOf("") }
                    val olcumEksik = stepType == "MEASUREMENT" && descText.isBlank()

                    AlertDialog(
                        onDismissRequest = { showAddProtocolStep = false },
                        title = { Text("Protokol Adımı Ekle") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState())
                                ) {
                                    FilterChip(selected = stepType == "ACTION", onClick = { stepType = "ACTION" }, label = { Text("Action Step") })
                                    FilterChip(selected = stepType == "WAIT", onClick = { stepType = "WAIT" }, label = { Text("Wait Step") })
                                    FilterChip(selected = stepType == "MEASUREMENT", onClick = { stepType = "MEASUREMENT" }, label = { Text("Ölçüm") })
                                }

                                when (stepType) {
                                    "ACTION" -> OutlinedTextField(value = actionText, onValueChange = { actionText = it }, label = { Text("Aksiyon") })
                                    "MEASUREMENT" -> {
                                        OutlinedTextField(
                                            value = descText,
                                            onValueChange = { descText = it },
                                            label = { Text("Açıklama (zorunlu)") },
                                            isError = olcumEksik
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = measuredValueText,
                                                onValueChange = { measuredValueText = it },
                                                label = { Text("Ölçülen Değer") },
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = unitText,
                                                onValueChange = { unitText = it },
                                                label = { Text("Birim") },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                    else -> OutlinedTextField(value = durationSec, onValueChange = { durationSec = it }, label = { Text("Süre (saniye)") })
                                }
                                if (stepType != "MEASUREMENT") {
                                    OutlinedTextField(value = descText, onValueChange = { descText = it }, label = { Text("Açıklama (İsteğe bağlı)") })
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                enabled = !olcumEksik,
                                onClick = {
                                val newStep = com.labmate.app.data.ProcedureStep(
                                    type = stepType,
                                    action = actionText.trim(),
                                    durationSeconds = durationSec.toIntOrNull() ?: 0,
                                    description = descText.trim(),
                                    measuredValue = measuredValueText.trim().ifEmpty { null },
                                    unit = unitText.trim().ifEmpty { null }
                                )
                                val updatedProtocol = java.util.concurrent.CopyOnWriteArrayList(noteData.protocol).apply { add(newStep) }
                                val updatedNote = noteData.copy(protocol = updatedProtocol)
                                updateCurrentNoteInProject(updatedNote)
                                showAddProtocolStep = false
                            }) { Text("Ekle") }
                        },
                        dismissButton = { TextButton(onClick = { showAddProtocolStep = false }) { Text("İptal") } }
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
                Divider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(16.dp))

                // PEER REVIEWS SECTION
                var showAddReviewDialog by remember { mutableStateOf(false) }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Peer-Reviews (${noteData.reviews.size})", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { showAddReviewDialog = true }) {
                        Icon(Icons.Rounded.RateReview, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Değerlendirme Ekle")
                    }
                }

                if (noteData.reviews.isEmpty()) {
                    Text("Bu nota henüz hakem değerlendirmesi eklenmedi.", fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        noteData.reviews.forEach { rev ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = androidx.compose.foundation.BorderStroke(1.dp, if (rev.approved) Color(0xFF2E7D32) else Color(0xFFC62828)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(rev.reviewer, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(if (rev.approved) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp), tint = if (rev.approved) Color(0xFF2E7D32) else Color(0xFFC62828))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(if (rev.approved) "Onaylandı" else "Reddedildi", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (rev.approved) Color(0xFF2E7D32) else Color(0xFFC62828))
                                        }
                                    }
                                    Text(rev.comment, fontSize = 13.sp)
                                    Text(rev.timestamp, fontSize = 10.sp, color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                        }
                    }
                }

                if (showAddReviewDialog) {
                    var reviewerName by remember { mutableStateOf("") }
                    var reviewComment by remember { mutableStateOf("") }
                    var isApproved by remember { mutableStateOf(true) }

                    AlertDialog(
                        onDismissRequest = { showAddReviewDialog = false },
                        title = { Text("Hakem Değerlendirmesi Ekle") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(value = reviewerName, onValueChange = { reviewerName = it }, label = { Text("Hakem Adı") })
                                OutlinedTextField(value = reviewComment, onValueChange = { reviewComment = it }, label = { Text("Değerlendirme Yorumu") })
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Karar:", modifier = Modifier.weight(1f))
                                    FilterChip(selected = isApproved, onClick = { isApproved = true }, label = { Text("Onay") }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF2E7D32).copy(alpha = 0.2f)))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    FilterChip(selected = !isApproved, onClick = { isApproved = false }, label = { Text("Red") }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFFC62828).copy(alpha = 0.2f)))
                                }
                            }
                        },
                        confirmButton = {
                            Button(onClick = {
                                if (reviewerName.isNotBlank()) {
                                    val newReview = com.labmate.app.data.PeerReview(
                                        reviewer = reviewerName.trim(),
                                        comment = reviewComment.trim(),
                                        approved = isApproved
                                    )
                                    viewModel.addPeerReview(projectId, noteIndex, newReview)
                                    showAddReviewDialog = false
                                }
                            }) { Text("Kaydet") }
                        },
                        dismissButton = { TextButton(onClick = { showAddReviewDialog = false }) { Text("İptal") } }
                    )
                }
            }
        }
    }
}
