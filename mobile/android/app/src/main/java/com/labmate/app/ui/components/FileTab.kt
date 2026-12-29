package com.labmate.app.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import com.labmate.app.data.*
import com.labmate.app.logic.LatexManager
import com.labmate.app.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FileTab(project: Project, repository: LabMateRepository, onFileClick: (String) -> Unit, onUpdate: (Project) -> Unit, onSampleMasterPicker: () -> Unit = {}, onOpenFile: (String) -> Unit = {}) {
    var currentFolderId by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var showAddOptions by remember { mutableStateOf(false) }
    var showFolderDialog by remember { mutableStateOf(false) }
    var showPlateDialog by remember { mutableStateOf(false) }
    
    var selectedFileForAction by remember { mutableStateOf<ProjectFile?>(null) }
    var showEditOptionsDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            val fileName = it.lastPathSegment?.substringAfterLast('/') ?: "yeni_dosya"
            val savedPath = repository.saveFileFromUri(it, fileName, project.id)
            if (savedPath != null) {
                val newFile = ProjectFile(
                    id = System.currentTimeMillis().toString(),
                    name = java.io.File(savedPath).name,
                    type = "file",
                    parent = currentFolderId,
                    path = savedPath
                )
                val newList = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar)
                newList.add(newFile)
                onUpdate(project.copy(dosyalar = newList))
                onOpenFile(newFile.id)
            }
        }
    }

    val currentFiles = project.dosyalar.filter { it.parent == currentFolderId && it.name.contains(searchQuery, ignoreCase = true) }
        .sortedWith(compareBy({ it.type != "folder" }, { it.name.lowercase() }))

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Bulunduğun klasörde ara...", color = MaterialTheme.colorScheme.tertiary) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                shape = RoundedCornerShape(15.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedBorderColor = Color.Transparent,
                    focusedBorderColor = MaterialTheme.colorScheme.primary
                )
            )

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("DOSYALAR", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (currentFolderId != "") {
                    item {
                        val parentFolder = project.dosyalar.find { it.id == currentFolderId }
                        FolderBackCard(name = parentFolder?.name ?: "...", onClick = {
                            currentFolderId = parentFolder?.parent ?: ""
                        })
                    }
                }

                if (currentFiles.isEmpty() && currentFolderId == "") {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.FolderOff, contentDescription = null, modifier = Modifier.size(48.dp), tint = DarkText3)
                        }
                    }
                } else {
                    items(currentFiles) { file ->
                        FileCard(
                            file, 
                            onClick = {
                                if (file.type == "folder") {
                                    currentFolderId = file.id
                                } else {
                                    onFileClick(file.id)
                                }
                            },
                            onLongClick = {
                                selectedFileForAction = file
                                showEditOptionsDialog = true
                            }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddOptions = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Add File", tint = MaterialTheme.colorScheme.onPrimary)
            
            DropdownMenu(
                expanded = showAddOptions,
                onDismissRequest = { showAddOptions = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Klasör Oluştur") },
                    leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                    onClick = {
                        showAddOptions = false
                        showFolderDialog = true
                    }
                )
                DropdownMenuItem(
                    text = { Text("Dosya Ekle") },
                    leadingIcon = { Icon(Icons.Rounded.UploadFile, null) },
                    onClick = {
                        showAddOptions = false
                        filePickerLauncher.launch("*/*")
                    }
                )
                DropdownMenuItem(
                    text = { Text("Deney Düzeneği (Plate/Tüp/Kap)") },
                    leadingIcon = { Icon(Icons.Rounded.Apps, null) },
                    onClick = {
                        showAddOptions = false
                        showPlateDialog = true
                    }
                )
                DropdownMenuItem(
                    text = { Text("Projeyi LaTeX'e Aktar") },
                    leadingIcon = { Icon(Icons.Rounded.ImportExport, null) },
                    onClick = {
                        showAddOptions = false
                        val latexContent = LatexManager.generateLatex(project)
                        val temizAd = project.ad.trim()
                            .replace(Regex("[\\\\/:*?\"<>|]"), "")
                            .replace(Regex("\\s+"), "_")
                            .ifBlank { "Proje" }
                        val zamanDamgasi = java.time.LocalDateTime.now()
                            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))
                        var finalName = "${temizAd}_Rapor_${zamanDamgasi}.tex"
                        var suffix = 1
                        while (project.dosyalar.any { it.name == finalName }) {
                            finalName = "${temizAd}_Rapor_${zamanDamgasi}_$suffix.tex"
                            suffix++
                        }
                        val exportTarget = java.io.File(repository.getProjectFilesDirectory(project.id), finalName)
                        if (repository.saveFileFromText(exportTarget.absolutePath, latexContent)) {
                            val newFile = ProjectFile(
                                id = System.currentTimeMillis().toString(),
                                name = finalName,
                                type = "file",
                                parent = currentFolderId,
                                path = exportTarget.absolutePath
                            )
                            val newList = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar)
                            newList.add(newFile)
                            onUpdate(project.copy(dosyalar = newList))
                            onOpenFile(newFile.id)
                        }
                    }
                )

                DropdownMenuItem(
                    text = { Text("Örneklem (Sample Master) Tablosu") },
                    leadingIcon = { Icon(Icons.Rounded.Science, null) },
                    onClick = {
                        showAddOptions = false
                        onSampleMasterPicker()
                    }
                )
            }
        }
    }

    if (showPlateDialog) {
        var setupName by remember { mutableStateOf("") }
        var selectedType by remember { mutableStateOf("WELL_96") } // "WELL_12", "WELL_24", "WELL_48", "WELL_96", "TUBERACK"

        AlertDialog(
            onDismissRequest = { showPlateDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Yeni Deney Düzeneği (Plate/Tüp)")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = setupName,
                        onValueChange = { setupName = it },
                        label = { Text("Düzenek Adı (Örn: Hücre Deneyi)") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Şablon Türü Seçin:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)

                    val types = listOf(
                        "WELL_12" to "12-Well Mikropile",
                        "WELL_24" to "24-Well Mikropile",
                        "WELL_48" to "48-Well Mikropile",
                        "WELL_96" to "96-Well Mikropile",
                        "TUBERACK" to "Serbest Tüp Sporu (Rack)",
                        "BOTTLE" to "Laboratuvar Şişesi / Kap",
                        "ERLEN" to "Erlen — Sıvı Besiyeri / Sürekli Kültür (.erlen)"
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        types.forEach { (typeKey, typeLabel) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedType = typeKey }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedType == typeKey,
                                    onClick = { selectedType = typeKey }
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(typeLabel, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val finalSetupName = if (setupName.isNotBlank()) setupName else "Yeni Düzenek"
                    val expectedExt = when (selectedType) {
                        "TUBERACK" -> ".tüp"
                        "BOTTLE" -> ".bottle"
                        "ERLEN" -> ".erlen"
                        else -> ".plate"
                    }
                    val finalName = if (
                        finalSetupName.endsWith(".plate") ||
                        finalSetupName.endsWith(".tüp") ||
                        finalSetupName.endsWith(".bottle") ||
                        finalSetupName.endsWith(".erlen")
                    ) finalSetupName else "$finalSetupName$expectedExt"
                    val projectFilesDir = repository.getProjectFilesDirectory(project.id)
                    val newFileOnDisk = java.io.File(projectFilesDir, finalName)

                    // 1. Create matching setup container
                    val container = when (selectedType) {
                        "TUBERACK" -> ExperimentSetupContainer(
                            setupType = "TUBERACK",
                            tubes = java.util.concurrent.CopyOnWriteArrayList()
                        )
                        "BOTTLE" -> ExperimentSetupContainer(
                            setupType = "BOTTLE",
                            volumeMl = 1000.0,
                            wells = mapOf("BOTTLE_MAIN" to WellData("BOTTLE_MAIN", java.util.concurrent.CopyOnWriteArrayList()))
                        )
                        "ERLEN" -> ExperimentSetupContainer(
                            setupType = "ERLEN",
                            erlens = java.util.concurrent.CopyOnWriteArrayList(
                                listOf(com.labmate.app.logic.ErlenKulturMantigi.varsayilanErlenOlustur())
                            )
                        )
                        else -> {
                            val plateType = when (selectedType) {
                                "WELL_12" -> PlateType.WELL_12
                                "WELL_24" -> PlateType.WELL_24
                                "WELL_48" -> PlateType.WELL_48
                                else -> PlateType.WELL_96
                            }
                            ExperimentSetupContainer(
                                setupType = "MICROPLATE",
                                plateType = plateType,
                                wells = emptyMap()
                            )
                        }
                    }

                    // Save dummy file content and metadata
                    val contentText = com.google.gson.Gson().toJson(container)
                    if (repository.saveFileFromText(newFileOnDisk.absolutePath, contentText)) {
                        val newFile = ProjectFile(
                            id = System.currentTimeMillis().toString(),
                            name = finalName,
                            type = "file",
                            parent = currentFolderId,
                            path = newFileOnDisk.absolutePath,
                            experimentSetupContainer = container
                        )
                        val newList = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar)
                        newList.add(newFile)
                        onUpdate(project.copy(dosyalar = newList))
                        onOpenFile(newFile.id)
                    }
                    showPlateDialog = false
                }) { Text("Oluştur") }
            },
            dismissButton = {
                TextButton(onClick = { showPlateDialog = false }) { Text("İptal") }
            }
        )
    }

    if (showFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFolderDialog = false },
            title = { Text("Yeni Klasör") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Klasör Adı") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (folderName.isNotBlank()) {
                        val newFolder = ProjectFile(
                            id = System.currentTimeMillis().toString(),
                            name = folderName,
                            type = "folder",
                            parent = currentFolderId
                        )
                        val newList = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar)
                        newList.add(newFolder)
                        onUpdate(project.copy(dosyalar = newList))
                        showFolderDialog = false
                    }
                }) { Text("Oluştur") }
            },
            dismissButton = { TextButton(onClick = { showFolderDialog = false }) { Text("İptal") } }
        )
    }

    if (showEditOptionsDialog && selectedFileForAction != null) {
        AlertDialog(
            onDismissRequest = { showEditOptionsDialog = false },
            title = { Text(selectedFileForAction!!.name) },
            text = {
                Column {
                    if (selectedFileForAction!!.type != "folder") {
                        TextButton(onClick = {
                            val fileIdToOpen = selectedFileForAction!!.id
                            showEditOptionsDialog = false
                            onFileClick(fileIdToOpen)
                        }) {
                            Icon(Icons.Rounded.OpenInNew, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Aç")
                        }
                    }
                    TextButton(onClick = { 
                        showEditOptionsDialog = false
                        showRenameDialog = true
                    }) {
                        Icon(Icons.Rounded.Edit, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Yeniden Adlandır")
                    }
                    TextButton(onClick = { 
                        showEditOptionsDialog = false
                        showMoveDialog = true
                    }) {
                        Icon(Icons.Rounded.DriveFileMove, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Taşı")
                    }
                    TextButton(onClick = { 
                        showEditOptionsDialog = false
                        showDeleteConfirmDialog = true
                    }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Icon(Icons.Rounded.Delete, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Sil")
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showDeleteConfirmDialog && selectedFileForAction != null) {
        val fileToDelete = selectedFileForAction!!
        val isFolder = fileToDelete.type == "folder"
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text(if (isFolder) "Klasörü Sil" else "Dosyayı Sil") },
            text = {
                Text(
                    if (isFolder) {
                        "\"${fileToDelete.name}\" klasörünü ve içindeki tüm dosya/alt klasörleri silmek istediğinize emin misiniz?"
                    } else {
                        "\"${fileToDelete.name}\" dosyasını silmek istediğinize emin misiniz?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetId = fileToDelete.id
                        val silinecekIdler = mutableSetOf(targetId)
                        // Klasör siliniyorsa altındaki tüm dosya/klasörleri de sil
                        var eklendi = true
                        while (eklendi) {
                            eklendi = false
                            for (d in project.dosyalar) {
                                if (d.parent in silinecekIdler && silinecekIdler.add(d.id)) {
                                    eklendi = true
                                }
                            }
                        }
                        val mevcutSilinenler = project.getExtra()["_deleted_file_ids"]
                            ?.takeIf { it.isJsonArray }?.asJsonArray
                        val yeniSilinenArr = com.google.gson.JsonArray()
                        val gorulen = mutableSetOf<String>()
                        mevcutSilinenler?.forEach { el ->
                            if (el.isJsonPrimitive) {
                                val s = el.asString.trim()
                                if (s.isNotEmpty() && gorulen.add(s)) yeniSilinenArr.add(s)
                            }
                        }
                        for (sid in silinecekIdler) {
                            if (sid.isNotBlank() && gorulen.add(sid)) yeniSilinenArr.add(sid)
                        }
                        project.setExtra("_deleted_file_ids", yeniSilinenArr)
                        val newList = java.util.concurrent.CopyOnWriteArrayList(
                            project.dosyalar.filterNot { it.id in silinecekIdler }
                        )
                        onUpdate(project.copy(dosyalar = newList))
                        showDeleteConfirmDialog = false
                        selectedFileForAction = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text("İptal")
                }
            }
        )
    }

    if (showRenameDialog && selectedFileForAction != null) {
        var newName by remember { mutableStateOf(selectedFileForAction!!.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Yeniden Adlandır") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Yeni İsim") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newName.isNotBlank()) {
                        val index = project.dosyalar.indexOf(selectedFileForAction)
                        if (index != -1) {
                            val newList = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar)
                            newList[index] = selectedFileForAction!!.copy(name = newName)
                            onUpdate(project.copy(dosyalar = newList))
                        }
                        showRenameDialog = false
                    }
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("İptal") } }
        )
    }

    if (showMoveDialog && selectedFileForAction != null) {
        AlertDialog(
            onDismissRequest = { showMoveDialog = false },
            title = { Text("Klasöre Taşı") },
            text = {
                val folders = project.dosyalar.filter { it.type == "folder" && it.id != selectedFileForAction!!.id }
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    item {
                        ListItem(
                            headlineContent = { Text("Kök Dizin") },
                            leadingContent = { Icon(Icons.Rounded.Folder, null) },
                            modifier = Modifier.clickable {
                                val index = project.dosyalar.indexOf(selectedFileForAction)
                                if (index != -1) {
                                    val newList = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar)
                                    newList[index] = selectedFileForAction!!.copy(parent = "")
                                    onUpdate(project.copy(dosyalar = newList))
                                }
                                showMoveDialog = false
                            }
                        )
                    }
                    items(folders) { folder ->
                        ListItem(
                            headlineContent = { Text(folder.name) },
                            leadingContent = { Icon(Icons.Rounded.Folder, null) },
                            modifier = Modifier.clickable {
                                val index = project.dosyalar.indexOf(selectedFileForAction)
                                if (index != -1) {
                                    val newList = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar)
                                    newList[index] = selectedFileForAction!!.copy(parent = folder.id)
                                    onUpdate(project.copy(dosyalar = newList))
                                }
                                showMoveDialog = false
                            }
                        )
                    }
                }
            },
            confirmButton = {}
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileCard(file: ProjectFile, onClick: () -> Unit, onLongClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth().combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(15.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (file.type == "folder") Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                        contentDescription = null,
                        tint = if (file.type == "folder") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(15.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(file.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detailText = if (file.type == "folder") "Klasör" else "Son düzenleme: ${file.lastEditedDate}"
                Text(detailText, color = MaterialTheme.colorScheme.tertiary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (file.type == "folder") {
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
fun FolderBackCard(name: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(modifier = Modifier.width(15.dp))
            Text("Geri Dön ($name)", color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}
