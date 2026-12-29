package com.labmate.app.ui.screens

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.data.LabMateRepository
import com.labmate.app.ui.viewmodel.LabMateViewModel
import com.labmate.app.logic.DocumentManager
import com.labmate.app.ui.theme.*
import androidx.compose.ui.res.stringResource
import com.labmate.app.R
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.core.content.FileProvider
import android.content.Intent
import com.labmate.app.data.ProjectFile
import com.labmate.app.logic.applyTemplate
import com.labmate.app.logic.figureSnippet
import java.util.concurrent.CopyOnWriteArrayList

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.BorderStroke
import coil.compose.AsyncImage
import com.labmate.app.logic.BibParser
import com.labmate.app.logic.DarwinAi
import com.labmate.app.logic.ZoteroBibSync
import com.labmate.app.logic.ZoteroItem
import com.labmate.app.logic.esc
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import java.io.File
import com.labmate.app.ui.components.*
import androidx.compose.animation.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.google.accompanist.flowlayout.FlowRow


import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    projectId: String,
    fileId: String,
    viewModel: LabMateViewModel,
    repository: LabMateRepository,
    isReadOnly: Boolean = true,
    windowSize: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    onBack: () -> Unit
) {
    val projectFlow = remember(projectId) { viewModel.getProject(projectId) }
    val projectState by projectFlow.collectAsState()
    val project = projectState
    val fileObj = remember(project, fileId) { project?.dosyalar?.find { it.id == fileId } }
    
    var content by remember { mutableStateOf("") }
    var tableData by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val appContext = LocalContext.current
    var editingEnabled by remember { mutableStateOf(false) }
    
    var isFileLockedOnDrive by remember { mutableStateOf(false) }
    var zoomLevel by remember { mutableStateOf(100f) }
    var showSidePanel by remember { mutableStateOf(false) }
    var sidePanelTab by remember { mutableStateOf(0) }
    var showFindReplace by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    
    var bibEntries by remember { mutableStateOf<List<BibParser.BibEntry>>(emptyList()) }
    var showCitationDialog by remember { mutableStateOf(false) }
    
    var showTagDialog by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showTableDialog by remember { mutableStateOf(false) }
    var showChartDialog by remember { mutableStateOf(false) }

    var showMatrixDialog by remember { mutableStateOf(false) }
    var showTableImportDialog by remember { mutableStateOf(false) }
    var showImageDialog by remember { mutableStateOf(false) }
    var showAppearancePanel by remember { mutableStateOf(false) }
    var showZoteroDialog by remember { mutableStateOf(false) }
    var darwinKind by remember { mutableStateOf<DarwinAi.Kind?>(null) }
    var latexStatus by remember { mutableStateOf("") }

    // LaTeX imleç takibi — şablonlar seçim/İmleç konumuna göre uygulanır.
    var latexSelection by remember { mutableStateOf(0..0) }
    var pendingLatexSelection by remember { mutableStateOf<IntRange?>(null) }
    var isDirty by remember { mutableStateOf(false) }
    
    var showRuler by remember { mutableStateOf(true) }
    var showGrid by remember { mutableStateOf(true) }
    
    val richTextState = rememberRichTextEditorState()
    val spreadsheetState = rememberSpreadsheetEditorState()

    val fileExtension = fileObj?.name?.substringAfterLast('.', "")?.lowercase() ?: ""
    val editableExtensions = listOf("txt", "md", "csv", "tsv", "json", "xml", "dat", "ods", "odt", "xls", "xlsx", "doc", "docx", "tex")
    val tableExtensions = listOf("csv", "tsv", "xls", "xlsx", "ods")
    val richTextExtensions = listOf("docx", "odt", "doc")
    val isRichText = fileExtension in richTextExtensions
    val isTable = fileExtension in tableExtensions
    val isMarkdown = fileExtension == "md"
    val isLatex = fileExtension == "tex"

    val documentManager = remember { DocumentManager(viewModel.getApp()) }
    val scope = rememberCoroutineScope()

    ListenForLocalVoiceCommand(viewModel) { intent ->
        if (intent is com.labmate.app.logic.CommandParser.LocalVoiceIntent.SaveDocument) {
            if (editingEnabled && fileObj != null && project != null) {
                isSaving = true
                val saveContent = if (isTable) {
                    spreadsheetState.data.value.joinToString("\n") { r -> r.joinToString("\t") { it.value } }
                } else content
                documentManager.saveDocument(java.io.File(fileObj.path), saveContent)
                viewModel.updateFileMetadata(projectId, fileId)
                isSaving = false
                snackbarHostState.showSnackbar("Sesli komutla kaydedildi")
            }
        } else if (editingEnabled && isTable && intent is com.labmate.app.logic.CommandParser.LocalVoiceIntent.SaveCellCount) {
            spreadsheetState.handleVoiceCommand(intent.alive, intent.dead)
        }
    }

    val imagePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            if (isRichText) {
                richTextState.execCommand("insertImage", it.toString())
            } else if (isLatex && project != null && fileObj != null) {
                // Masaüstü `_maybe_add_to_project` (editor.html:3670-3680):
                // seçilen görsel projeye kopyalanır, sonra figure bloğu eklenir.
                val pickedName = it.lastPathSegment?.substringAfterLast('/') ?: "gorsel.png"
                val savedPath = repository.saveFileFromUri(it, pickedName, projectId)
                if (savedPath != null) {
                    val newFile = ProjectFile(
                        id = System.currentTimeMillis().toString(),
                        name = java.io.File(savedPath).name,
                        type = "file",
                        parent = fileObj.parent,
                        path = savedPath
                    )
                    val newList = CopyOnWriteArrayList(project.dosyalar)
                    newList.add(newFile)
                    viewModel.updateProject(project.copy(dosyalar = newList))
                    val outcome = applyTemplate(
                        content, latexSelection.first, latexSelection.last, figureSnippet(newFile.name)
                    )
                    content = outcome.text
                    latexSelection = outcome.cursorStart..outcome.cursorEnd
                    pendingLatexSelection = latexSelection
                    showImageDialog = false
                    scope.launch { snackbarHostState.showSnackbar("${newFile.name} projeye eklendi") }
                } else {
                    scope.launch { snackbarHostState.showSnackbar("Görsel kopyalanamadı") }
                }
            }
        }
    }

    val saveAsLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/x-tex")
    ) { uri ->
        if (uri != null) {
            runCatching {
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: error("output stream yok")
            }.onSuccess {
                isDirty = false
                scope.launch { snackbarHostState.showSnackbar("Farklı kaydedildi") }
            }.onFailure {
                scope.launch { snackbarHostState.showSnackbar("Farklı kaydedilemedi") }
            }
        }
    }

    fun shareCurrentFile() {
        val f = fileObj ?: return
        runCatching {
            val dir = File(appContext.cacheDir, "share").apply { mkdirs() }
            val out = File(dir, f.name)
            out.writeBytes(content.toByteArray(Charsets.UTF_8))
            val uri = FileProvider.getUriForFile(
                appContext, "${appContext.packageName}.fileprovider", out
            )
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, f.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            appContext.startActivity(
                Intent.createChooser(send, "Paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            scope.launch { snackbarHostState.showSnackbar("Paylaşım başarısız: ${it.message}") }
        }
    }

    fun uploadToDrive() {
        val f = fileObj ?: return
        val proj = project ?: return
        scope.launch {
            isSaving = true
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val saveContent = if (isTable) {
                        spreadsheetState.data.value.joinToString("\n") { r -> r.joinToString("\t") { it.value } }
                    } else content
                    documentManager.saveDocument(java.io.File(f.path), saveContent)
                    val driveManager = com.labmate.app.logic.DriveManager(appContext.applicationContext)
                    if (!driveManager.ensureReady()) return@runCatching false
                    val mime = com.labmate.app.logic.FileOpenRouter.mimeTypeFor(f.name)
                    val bytes = saveContent.toByteArray(Charsets.UTF_8)
                    val mevcutDriveId = f.driveId?.trim()?.takeIf { it.isNotEmpty() }
                    val yeniDriveId = if (mevcutDriveId != null && driveManager.updateFileContent(mevcutDriveId, bytes, mime)) {
                        mevcutDriveId
                    } else {
                        val hedefKlasor = proj.sharedDriveFolderId?.trim()?.takeIf { it.isNotEmpty() }
                            ?: driveManager.getOrCreateRootFolder()
                        driveManager.uploadFile(f.name, bytes, mime, hedefKlasor)
                    }
                    if (yeniDriveId != null) {
                        viewModel.updateFileMetadata(projectId, fileId, "Drive'a Yüklendi", yeniDriveId)
                        true
                    } else {
                        false
                    }
                }.getOrDefault(false)
            }
            isSaving = false
            snackbarHostState.showSnackbar(
                if (ok) "Google Drive'a yüklendi" else "Drive yüklenemedi — oturum açın"
            )
        }
    }

    /** LaTeX şablonunu imleç/seçim konumuna uygular (`||` tab-stop dahil). */
    val applyLatex: (String) -> Unit = { template ->
        val outcome = applyTemplate(content, latexSelection.first, latexSelection.last, template)
        content = outcome.text
        latexSelection = outcome.cursorStart..outcome.cursorEnd
        pendingLatexSelection = latexSelection
    }

    val isDark = isSystemInDarkTheme()
    val bgColor = if (isDark) DarkBg else LightBg
    val surfaceColor = if (isDark) DarkBg2 else LightBg2
    val textColor = if (isDark) DarkText else LightText
    val textSecondaryColor = if (isDark) DarkText3 else LightText3
    val accentColor = if (isDark) DarkAcc else LightAcc
    val borderColor = if (isDark) DarkBorder else LightBorder

    // Görünüm paneli tercihleri — masaüstü `localStorage("labmate-editor-theme")`
    // karşılığı; Android'de tema + yazı boyu + amber kalıcıdır (labmate_settings).
    val latexPrefs = remember {
        appContext.getSharedPreferences("labmate_settings", android.content.Context.MODE_PRIVATE)
    }
    var latexTheme by remember {
        mutableStateOf(latexPrefs.getString("labmate-editor-theme", "cyber") ?: "cyber")
    }
    var latexFontSize by remember { mutableIntStateOf(latexPrefs.getInt("labmate-editor-font-size", 14)) }
    var latexAmber by remember { mutableIntStateOf(latexPrefs.getInt("labmate-editor-amber", 0)) }

    val imageExtensions = listOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "tif", "tiff", "raw")
    val canEdit = fileExtension in editableExtensions
    val isImage = fileExtension in imageExtensions

    var viewMode by remember(fileExtension) { 
        mutableStateOf(if (isTable) "table" else if (isMarkdown) "preview" else if (isLatex) "preview" else "raw") 
    }

    // Narrow screen behavior: toggle viewMode based on editing status
    LaunchedEffect(editingEnabled) {
        if (windowSize != WindowWidthSizeClass.Expanded && (isMarkdown || isLatex)) {
            viewMode = if (editingEnabled) "raw" else "preview"
        }
    }

    LaunchedEffect(fileObj) {
        if (fileObj != null) {
            scope.launch {
                val isLocked = viewModel.checkFileLock(fileObj.name, fileObj.parent)
                if (isLocked) {
                    isFileLockedOnDrive = true
                    editingEnabled = false
                }
            }
            if (!isImage) {
                if (isTable) {
                    tableData = documentManager.readTableData(File(fileObj.path))
                } else {
                    content = documentManager.readDocument(File(fileObj.path))
                }
            }
            isLoading = false
        }
    }

    // Otomatik kayıt — masaüstü `latex_editor.py:488` sabit 60 s aralık
    // (yazım hızından bağımsız) + `closeEvent` karşılığı olarak senkron son kayıt.
    LaunchedEffect(content, tableData) { if (editingEnabled) isDirty = true }

    if (editingEnabled) {
        LaunchedEffect(editingEnabled) {
            while (true) {
                delay(60_000)
                if (isDirty && fileObj != null && project != null) {
                    isSaving = true
                    val saveContent = if (isTable) tableData.joinToString("\n") { it.joinToString("\t") } else content
                    runCatching { documentManager.saveDocument(File(fileObj.path), saveContent) }
                    viewModel.updateFileMetadata(projectId, fileId, "Otomatik Kayıt")
                    isDirty = false
                    isSaving = false
                }
            }
        }
    }

    DisposableEffect(editingEnabled, fileId) {
        onDispose {
            if (isDirty && editingEnabled && fileObj != null) {
                val hedef = fileObj
                val saveContent =
                    if (isTable) tableData.joinToString("\n") { it.joinToString("\t") } else content
                isDirty = false
                // Masaüstü `closeEvent` gibi senkron son kayıt — scope zaten
                // iptal edildiği için kısa ömürlü bir IO kapsamı açılır.
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    runCatching {
                        documentManager.saveDocument(File(hedef.path), saveContent)
                        viewModel.updateFileMetadata(projectId, fileId, "Son Kayıt")
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            // Professional Breadcrumbs
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    project?.ad ?: "Proje",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Icon(Icons.Rounded.ChevronRight, null, modifier = Modifier.size(12.dp), tint = textSecondaryColor)
                                Text(
                                    fileObj?.name ?: "Dosya",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = accentColor,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1.5f, fill = false)
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Badge(containerColor = if (editingEnabled) accentColor else textSecondaryColor.copy(alpha = 0.5f)) {
                                    Text(if (editingEnabled) "DÜZENLEME MODU" else "SALT OKUNUR", fontSize = 8.sp, color = bgColor)
                                }
                                if (isSaving) {
                                    Spacer(Modifier.width(8.dp))
                                    Text("Kaydediliyor...", fontSize = 8.sp, color = textSecondaryColor)
                                }
                                if (isLatex && latexStatus.isNotBlank()) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(latexStatus, fontSize = 8.sp, color = accentColor)
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = null, tint = accentColor) }
                    },
                    actions = {
                        if (isFileLockedOnDrive) {
                            Icon(Icons.Rounded.Lock, "Dosya kilitli", tint = MaterialTheme.colorScheme.error, modifier = Modifier.padding(end = 8.dp))
                        }
                        // Toggle View Mode for Narrow Screens (LaTeX/Markdown)
                        if ((isMarkdown || isLatex) && windowSize != WindowWidthSizeClass.Expanded) {
                            IconButton(onClick = { 
                                viewMode = if (viewMode == "preview") "raw" else "preview" 
                            }) {
                                Icon(
                                    if (viewMode == "preview") Icons.Rounded.EditNote else Icons.Rounded.Visibility,
                                    contentDescription = "Görünüm Değiştir",
                                    tint = accentColor
                                )
                            }
                        }
                        IconButton(onClick = { showSidePanel = !showSidePanel }) { 
                            Icon(if (showSidePanel) Icons.Rounded.SubtitlesOff else Icons.Rounded.Subtitles, null, tint = accentColor) 
                        }
                        if (fileObj != null && editingEnabled && !isImage) {
                            if (windowSize == WindowWidthSizeClass.Expanded) {
                                IconButton(
                                    onClick = { saveAsLauncher.launch(fileObj.name) },
                                    modifier = Modifier.semantics { contentDescription = "Farklı Kaydet" }
                                ) { Icon(Icons.Rounded.SaveAs, null, tint = accentColor) }
                                IconButton(
                                    onClick = { shareCurrentFile() },
                                    modifier = Modifier.semantics { contentDescription = "Paylaş" }
                                ) { Icon(Icons.Rounded.Share, null, tint = accentColor) }
                                IconButton(
                                    onClick = { uploadToDrive() },
                                    modifier = Modifier.semantics { contentDescription = "Google Drive'a Yükle" }
                                ) { Icon(Icons.Rounded.CloudUpload, null, tint = accentColor) }
                            } else {
                                var showEditorFileMenu by remember { mutableStateOf(false) }
                                Box {
                                    IconButton(onClick = { showEditorFileMenu = true }) {
                                        Icon(Icons.Rounded.MoreVert, contentDescription = "Dosya İşlemleri", tint = accentColor)
                                    }
                                    DropdownMenu(
                                        expanded = showEditorFileMenu,
                                        onDismissRequest = { showEditorFileMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Farklı Kaydet") },
                                            leadingIcon = { Icon(Icons.Rounded.SaveAs, null, tint = accentColor) },
                                            onClick = {
                                                showEditorFileMenu = false
                                                saveAsLauncher.launch(fileObj.name)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Paylaş") },
                                            leadingIcon = { Icon(Icons.Rounded.Share, null, tint = accentColor) },
                                            onClick = {
                                                showEditorFileMenu = false
                                                shareCurrentFile()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Google Drive'a Yükle") },
                                            leadingIcon = { Icon(Icons.Rounded.CloudUpload, null, tint = accentColor) },
                                            onClick = {
                                                showEditorFileMenu = false
                                                uploadToDrive()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        if (canEdit && !editingEnabled) {
                            Button(
                                onClick = { if (!isFileLockedOnDrive) editingEnabled = true },
                                colors = ButtonDefaults.buttonColors(containerColor = accentColor.copy(alpha = 0.1f), contentColor = accentColor),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Düzenle", fontSize = 12.sp)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = surfaceColor)
                )
                if (fileObj != null && project != null) {
                    RelatedDocumentsBar(project, fileObj, accentColor, surfaceColor, textColor, { }, { showTagDialog = true }, { showLinkDialog = true })
                }
            }
        },
        bottomBar = {
            // Status Bar
            Surface(
                modifier = Modifier.fillMaxWidth().height(28.dp),
                color = surfaceColor,
                border = BorderStroke(0.5.dp, borderColor)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.TextSnippet, null, modifier = Modifier.size(12.dp), tint = textSecondaryColor)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${content.length} Karakter | ${content.split(Regex("\\s+")).filter { it.isNotBlank() }.size} Kelime",
                            fontSize = 10.sp,
                            color = textSecondaryColor
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ZoomIn, null, modifier = Modifier.size(14.dp), tint = textSecondaryColor)
                        Slider(value = zoomLevel, onValueChange = { zoomLevel = it }, valueRange = 50f..200f, modifier = Modifier.width(120.dp))
                        Text("${zoomLevel.toInt()}%", fontSize = 11.sp, color = textSecondaryColor, modifier = Modifier.padding(start = 4.dp), fontWeight = FontWeight.Bold)
                        VerticalDivider(borderColor, Modifier.padding(horizontal = 8.dp).height(12.dp))
                        Text("UTF-8", fontSize = 10.sp, color = textSecondaryColor)
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = bgColor
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = if (windowSize == WindowWidthSizeClass.Expanded) 24.dp else 16.dp, vertical = 8.dp)) {
            
            // `.tex` dosyalarında AI / Zotero / Görünüm araçları salt okunur modda da
            // görünsün (düzenleme gerektiren butonlar EditorToolbar içinde gating'li).
            if (editingEnabled || isLatex) {
                EditorToolbar(
                    type = if (isTable) EditorToolbarType.TABLE else EditorToolbarType.TEXT,
                    accentColor = accentColor, surfaceColor = surfaceColor,
                    editingEnabled = editingEnabled,
                    onAction = { action ->
                        when (action) {
                            EditorAction.Save -> {
                                if (fileObj != null && project != null) {
                                    scope.launch {
                                        isSaving = true
                                        val saveContent = if (isTable) {
                                            spreadsheetState.data.value.joinToString("\n") { r -> r.joinToString("\t") { it.value } }
                                        } else content
                                        documentManager.saveDocument(java.io.File(fileObj.path), saveContent)
                                        viewModel.updateFileMetadata(projectId, fileId)
                                        isSaving = false
                                        snackbarHostState.showSnackbar("Değişiklikler kaydedildi")
                                    }
                                }
                            }
                            EditorAction.FindReplace -> { showFindReplace = !showFindReplace }
                            EditorAction.InsertCitation -> {
                                scope.launch {
                                    val bibFiles = project?.dosyalar?.filter { it.name.lowercase().endsWith(".bib") } ?: emptyList()
                                    val entries = mutableListOf<BibParser.BibEntry>()
                                    bibFiles.forEach { file -> entries.addAll(BibParser.parseFile(File(file.path))) }
                                    bibEntries = entries
                                    showCitationDialog = true
                                }
                            }
                            EditorAction.InsertImage -> {
                                when {
                                    isRichText -> imagePicker.launch("image/*")
                                    isLatex -> showImageDialog = true
                                }
                            }
                            EditorAction.InsertTable -> {
                                if (isLatex) showTableImportDialog = true else showTableDialog = true
                            }
                            EditorAction.InsertChart -> {
                                showChartDialog = true
                            }
                            EditorAction.InsertLink -> { showLinkDialog = true }
                            EditorAction.ZoomIn -> { zoomLevel = (zoomLevel + 10f).coerceAtMost(200f) }
                            EditorAction.ZoomOut -> { zoomLevel = (zoomLevel - 10f).coerceAtLeast(50f) }
                            EditorAction.ToggleRuler -> { showRuler = !showRuler }
                            EditorAction.ToggleGrid -> { showGrid = !showGrid }
                            EditorAction.ToggleViewMode -> {
                                viewMode = if (viewMode == "preview") "raw" else "preview"
                            }
                            EditorAction.InsertTemplate -> {
                                if (isLatex) {
                                    val partners = project?.let { com.labmate.app.logic.LatexManager.authorLine(it) } ?: "Araştırmacı"
                                    
                                    val template = """
\documentclass[12pt, a4paper]{article}
\usepackage[utf8]{inputenc}
\usepackage[T1]{fontenc}
\usepackage[turkish]{babel}
\usepackage{amsmath, amssymb}
\usepackage{graphicx}
\usepackage{booktabs}
\usepackage{natbib}
\usepackage{geometry}
\usepackage{hyperref}
\geometry{margin=2.5cm}

\title{${project?.ad ?: "Proje Başlığı"}}
\author{$partners}
\date{${project?.baslangic ?: java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))}}

\begin{document}

\maketitle

\section{Giriş}
% Proje giriş metni buraya eklenecektir.

\section{Sonuçlar}
% Analiz sonuçları buraya eklenecektir.

\section{Tartışma}
% Tartışma ve karşılaştırma metni buraya eklenecektir.

\bibliographystyle{apalike}
\bibliography{references}

\end{document}
                                    """.trimIndent()
                                    if (content.isBlank()) content = template
                                    else content += "\n" + template
                                } else if (isRichText) {
                                    val template = "<h1>${esc(project?.ad)}</h1><h3>Yazar: Araştırmacı</h3><p>Tarih: ${java.time.LocalDate.now()}</p><hr><p>İçerik...</p>"
                                    richTextState.execCommand("insertHtml", template)
                                }
                            }
                            EditorAction.InsertRow -> { if (isTable) spreadsheetState.addRow() }
                            EditorAction.InsertColumn -> { if (isTable) spreadsheetState.addColumn() }
                            EditorAction.DeleteRow -> { if (isTable) spreadsheetState.deleteRow() }
                            EditorAction.DeleteColumn -> { if (isTable) spreadsheetState.deleteColumn() }
                            EditorAction.AddComment -> { sidePanelTab = 1; showSidePanel = true }
                            EditorAction.Bold -> {
                                if (isRichText) richTextState.execCommand("bold")
                                else if (isTable) {
                                    spreadsheetState.selectedCell.value?.let { (r, c) ->
                                        spreadsheetState.updateCell(r, c) { it.copy(isBold = !it.isBold) }
                                    }
                                } else if (isMarkdown) {
                                    // Basic Markdown formatting helper
                                    content = "**$content**" // Simplification
                                }
                            }
                            EditorAction.Italic -> {
                                if (isRichText) richTextState.execCommand("italic")
                                else if (isTable) {
                                    spreadsheetState.selectedCell.value?.let { (r, c) ->
                                        spreadsheetState.updateCell(r, c) { it.copy(isItalic = !it.isItalic) }
                                    }
                                }
                            }
                            EditorAction.Underline -> {
                                if (isRichText) richTextState.execCommand("underline")
                            }
                            EditorAction.AlignLeft -> {
                                if (isRichText) richTextState.execCommand("align", "left")
                            }
                            EditorAction.AlignCenter -> {
                                if (isRichText) richTextState.execCommand("align", "center")
                            }
                            EditorAction.AlignRight -> {
                                if (isRichText) richTextState.execCommand("align", "right")
                            }
                            EditorAction.BulletList -> {
                                if (isRichText) richTextState.execCommand("list", "bullet")
                            }
                            EditorAction.NumberedList -> {
                                if (isRichText) richTextState.execCommand("list", "ordered")
                            }
                            // 10c — taşınan/eklenen aksiyonlar
                            EditorAction.ShowHistory -> { sidePanelTab = 2; showSidePanel = true }
                            EditorAction.OpenZotero -> { showZoteroDialog = true }
                            EditorAction.OpenMatrix -> { showMatrixDialog = true }
                            EditorAction.OpenAppearance -> { showAppearancePanel = true }
                            is EditorAction.OpenAi -> { darwinKind = action.kind }
                            else -> { }
                        }
                    }
                )
                if (isLatex && editingEnabled) {
                    Spacer(Modifier.height(6.dp))
                    LatexCommandBar(
                        accentColor = accentColor,
                        surfaceColor = surfaceColor,
                        borderColor = borderColor,
                        onInsertCommand = { cmd -> applyLatex(cmd.template) }
                    )
                }
                if (showFindReplace) {
                    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = surfaceColor), border = BorderStroke(1.dp, borderColor)) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(value = findQuery, onValueChange = { findQuery = it }, placeholder = { Text("Bul...") }, modifier = Modifier.weight(1f).height(48.dp), singleLine = true)
                            IconButton(onClick = { showFindReplace = false }) { Icon(Icons.Rounded.Close, null) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            if (isLoading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accentColor) }
            } else if (fileObj?.experimentSetupContainer != null) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    PlateLayoutEditor(
                        projectId = projectId,
                        fileId = fileId,
                        project = project!!,
                        fileObj = fileObj,
                        viewModel = viewModel,
                        repository = repository,
                        isDark = isDark,
                        accentColor = accentColor,
                        surfaceColor = surfaceColor,
                        textColor = textColor,
                        borderColor = borderColor
                    )
                }
            } else if (isImage && fileObj != null) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { AsyncImage(model = File(fileObj.path), contentDescription = null, modifier = Modifier.fillMaxSize()) }
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        // Main Editor Area
                        Column(modifier = Modifier.weight(1f)) {
                            if (windowSize == WindowWidthSizeClass.Expanded && (isMarkdown || isLatex)) {
                                // Split View for Tablets
                                Row(modifier = Modifier.fillMaxSize()) {
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        EditorContentWithRulers(content, { content = it }, editingEnabled, isRichText, isTable, false, false, tableData, { tableData = it }, "raw", accentColor, surfaceColor, textColor, textSecondaryColor, borderColor, viewModel, zoomLevel, showRuler, showGrid, richTextState, spreadsheetState,
                                            onSelectionChange = { s, e -> latexSelection = s..e },
                                            pendingSelection = pendingLatexSelection
                                        )
                                    }
                                    Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(borderColor))
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        if (isMarkdown) MarkdownPreview(content, textColor, accentColor)
                                        else LatexKaTeXPreview(
                                            source = content,
                                            themeId = latexTheme,
                                            textColor = textColor,
                                            accentColor = accentColor,
                                            onStatus = { latexStatus = it }
                                        )
                                    }
                                }
                            } else {
                                EditorContentWithRulers(content, { content = it }, editingEnabled, isRichText, isTable, isMarkdown, isLatex, tableData, { tableData = it }, viewMode, accentColor, surfaceColor, textColor, textSecondaryColor, borderColor, viewModel, zoomLevel, showRuler, showGrid, richTextState, spreadsheetState,
                    editorFontSize = latexFontSize,
                    latexThemeId = latexTheme,
                    onLatexStatus = { latexStatus = it },
                    onSelectionChange = { s, e -> latexSelection = s..e },
                    pendingSelection = pendingLatexSelection
                )
                            }
                        }
                        
                        // Enhanced Side Panel
                        AnimatedVisibility(visible = showSidePanel, enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
                            Surface(modifier = Modifier.width(300.dp).fillMaxHeight().padding(start = 12.dp), color = surfaceColor, border = BorderStroke(1.dp, borderColor), shape = RoundedCornerShape(12.dp)) {
                                Column {
                                    TabRow(selectedTabIndex = sidePanelTab, containerColor = Color.Transparent, contentColor = accentColor, indicator = { TabRowDefaults.Indicator(Modifier.tabIndicatorOffset(it[sidePanelTab]), color = accentColor) }) {
                                        Tab(selected = sidePanelTab == 0, onClick = { sidePanelTab = 0 }, icon = { Icon(Icons.Rounded.Info, null) })
                                        Tab(selected = sidePanelTab == 1, onClick = { sidePanelTab = 1 }, icon = { Icon(Icons.Rounded.Comment, null) })
                                        Tab(selected = sidePanelTab == 2, onClick = { sidePanelTab = 2 }, icon = { Icon(Icons.Rounded.History, null) })
                                    }
                                    
                                    Box(modifier = Modifier.padding(16.dp).weight(1f)) {
                                        when (sidePanelTab) {
                                            0 -> { // Info
                                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    InfoRow("Dosya Tipi", fileExtension.uppercase())
                                                    InfoRow("Boyut", "${File(fileObj!!.path).length() / 1024} KB")
                                                    InfoRow("Konum", fileObj.parent?.ifBlank { "Kök Dizin" } ?: "Kök Dizin")
                                                    Divider(color = borderColor)
                                                    
                                                    Text("METADATA", style = MaterialTheme.typography.labelSmall, color = textSecondaryColor)
                                                    InfoRow("Yükleyen", fileObj.uploadedBy ?: "Bilinmiyor")
                                                    InfoRow("Yükleme Tarihi", fileObj.uploadedDate ?: "-")
                                                    InfoRow("Son Düzenleyen", fileObj.lastEditedBy ?: "Bilinmiyor")
                                                    InfoRow("Son Düzenleme", fileObj.lastEditedDate ?: "-")

                                                    Divider(color = borderColor)
                                                    Text("ETİKETLER", style = MaterialTheme.typography.labelSmall, color = textSecondaryColor)
                                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        fileObj.tags.forEach { tag ->
                                                            AssistChip(onClick = {}, label = { Text(tag, fontSize = 10.sp) })
                                                        }
                                                    }
                                                }
                                            }
                                            1 -> { // Comments
                                                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    items(fileObj?.comments ?: emptyList()) { comment ->
                                                        Card(colors = CardDefaults.cardColors(containerColor = bgColor.copy(alpha = 0.5f))) {
                                                            Column(modifier = Modifier.padding(8.dp)) {
                                                                Text(comment.author ?: "Araştırmacı", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = accentColor)
                                                                Text(comment.content ?: "", fontSize = 11.sp, color = textColor)
                                                                Text(comment.timestamp ?: "", fontSize = 9.sp, color = textSecondaryColor, modifier = Modifier.align(Alignment.End))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            2 -> { // Sürüm geçmişi — Git / Drive (tek geçmiş özelliği)
                                                LatexHistoryContent(
                                                    file = fileObj,
                                                    currentContent = content,
                                                    accentColor = accentColor,
                                                    modifier = Modifier.fillMaxSize(),
                                                    onUploadToDrive = { uploadToDrive() }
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
        AmberOverlay(latexAmber)
        }
    }

    if (showCitationDialog) {
        AlertDialog(onDismissRequest = { showCitationDialog = false }, title = { Text("Atıf Ekle") }, text = {
            LazyColumn { items(bibEntries) { entry -> Text(entry.title, modifier = Modifier.clickable { content += " [@${entry.key}]"; showCitationDialog = false }.padding(8.dp)) } }
        }, confirmButton = { TextButton(onClick = { showCitationDialog = false }) { Text("Kapat") } })
    }

    if (showLinkDialog) {
        var linkUrl by remember { mutableStateOf("") }
        var linkText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            title = { Text("Bağlantı Ekle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = linkText, onValueChange = { linkText = it }, label = { Text("Görüntülenecek Metin") })
                    OutlinedTextField(value = linkUrl, onValueChange = { linkUrl = it }, label = { Text("URL (http://...)") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val hamUrl = linkUrl.trim()
                    val guvenli = hamUrl.startsWith("http://", true) ||
                        hamUrl.startsWith("https://", true) ||
                        hamUrl.startsWith("mailto:", true) ||
                        hamUrl.startsWith("www.", true)
                    if (isRichText) {
                        // G6: metin/URL kaçırılır; javascript:/data: şeması HTML'e gömülmez.
                        val html = if (guvenli) {
                            "<a href=\"${esc(hamUrl)}\">${esc(linkText)}</a>"
                        } else {
                            esc("[$linkText]($hamUrl)")
                        }
                        richTextState.execCommand("insertHtml", html)
                    } else {
                        content += " [$linkText]($hamUrl) "
                    }
                    showLinkDialog = false
                }) { Text("Ekle") }
            },
            dismissButton = { TextButton(onClick = { showLinkDialog = false }) { Text("İptal") } }
        )
    }

    if (showTagDialog) {
        var newTag by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTagDialog = false },
            title = { Text("Etiket Ekle") },
            text = {
                OutlinedTextField(value = newTag, onValueChange = { newTag = it }, label = { Text("Yeni Etiket") })
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newTag.isNotBlank()) {
                        // Copy-on-write: etiket listesi akıştaki dosyada yerine eklenmez.
                        viewModel.addTagToFile(projectId, fileId, newTag)
                    }
                    showTagDialog = false
                }) { Text("Ekle") }
            },
            dismissButton = { TextButton(onClick = { showTagDialog = false }) { Text("İptal") } }
        )
    }

    if (showZoteroDialog) {
        val bibFile = project?.dosyalar
            ?.firstOrNull { it.type == "file" && it.name.endsWith(".bib", ignoreCase = true) }
        ZoteroCitationDialog(
            accentColor = accentColor,
            bibFilePath = bibFile?.path,
            onInsert = { applyLatex(it) },
            onSyncBib = { chosen: List<ZoteroItem> ->
                scope.launch {
                    val target = project?.dosyalar
                        ?.firstOrNull { it.type == "file" && it.name.endsWith(".bib", ignoreCase = true) }
                    val ok = ZoteroBibSync.sync(target?.path, chosen)
                    snackbarHostState.showSnackbar(
                        if (ok) "references.bib güncellendi"
                        else "references.bib'e eklenecek yeni kayıt yok veya dosya güncellenemedi"
                    )
                }
            },
            onDismiss = { showZoteroDialog = false }
        )
    }

    darwinKind?.let { kind ->
        DarwinAiDialog(
            kind = kind,
            accentColor = accentColor,
            onInsert = { applyLatex(it) },
            onDismiss = { darwinKind = null }
        )
    }

    if (showMatrixDialog) {
        MatrixWizardDialog(
            accentColor = accentColor,
            onInsert = { applyLatex(it) },
            onDismiss = { showMatrixDialog = false }
        )
    }

    if (showTableImportDialog) {
        LatexTableImporterDialog(
            accentColor = accentColor,
            onInsert = { applyLatex(it) },
            onDismiss = { showTableImportDialog = false }
        )
    }

    if (showImageDialog) {
        LatexImagePickerDialog(
            accentColor = accentColor,
            imageNames = (project?.dosyalar ?: emptyList())
                .filter {
                    it.type == "file" &&
                        com.labmate.app.logic.isLatexImage(it.name) &&
                        it.path.isNotBlank() && File(it.path).exists()
                }
                // Masaüstü `_provide_project_images` (latex_editor.py:583-588):
                // aynı adlı görseller tek kez listelenir.
                .distinctBy { it.name }
                .map { it.name },
            onInsertFigure = { snippet -> applyLatex(snippet) },
            onBrowseDevice = { imagePicker.launch("image/*") },
            onDismiss = { showImageDialog = false }
        )
    }

    if (showAppearancePanel) {
        LatexAppearancePanel(
            themeId = latexTheme,
            fontSize = latexFontSize,
            amber = latexAmber,
            accentColor = accentColor,
            textColor = textColor,
            textSecondaryColor = textSecondaryColor,
            onThemeChange = {
                latexTheme = it
                latexPrefs.edit().putString("labmate-editor-theme", it).apply()
            },
            onFontSizeChange = {
                latexFontSize = it
                latexPrefs.edit().putInt("labmate-editor-font-size", it).apply()
            },
            onAmberChange = {
                latexAmber = it
                latexPrefs.edit().putInt("labmate-editor-amber", it).apply()
            },
            onDismiss = { showAppearancePanel = false }
        )
    }

    if (showTableDialog) {
        var rows by remember { mutableStateOf("3") }
        var cols by remember { mutableStateOf("3") }
        AlertDialog(
            onDismissRequest = { showTableDialog = false },
            title = { Text("Tablo Ekle") },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedTextField(value = rows, onValueChange = { rows = it }, label = { Text("Satır") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = cols, onValueChange = { cols = it }, label = { Text("Sütun") }, modifier = Modifier.weight(1f))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val r = rows.toIntOrNull() ?: 3
                    val c = cols.toIntOrNull() ?: 3
                    if (isRichText) {
                        var html = "<table border='1' style='width:100%; border-collapse: collapse;'>"
                        repeat(r) {
                            html += "<tr>"
                            repeat(c) { html += "<td style='padding: 5px;'>Hücre</td>" }
                            html += "</tr>"
                        }
                        html += "</table>"
                        richTextState.execCommand("insertHtml", html)
                    } else if (isLatex) {
                        var latex = "\\begin{table}[h]\n\\centering\n\\begin{tabular}{" + "|l".repeat(c) + "|}\n\\hline\n"
                        repeat(r) {
                            latex += (1..c).joinToString(" & ") { "Hücre" } + " \\\\ \\hline\n"
                        }
                        latex += "\\end{tabular}\n\\caption{Tablo Başlığı}\n\\end{table}"
                        content += "\n" + latex
                    }
                    showTableDialog = false
                }) { Text("Ekle") }
            },
            dismissButton = { TextButton(onClick = { showTableDialog = false }) { Text("İptal") } }
        )
    }

    if (showChartDialog) {
        var chartType by remember { mutableStateOf("Çizgi Grafiği") }
        val types = listOf("Çizgi Grafiği", "Sütun Grafiği", "Pasta Grafiği")
        AlertDialog(
            onDismissRequest = { showChartDialog = false },
            title = { Text("Grafik Taslağı Ekle") },
            text = {
                Column {
                    types.forEach { type ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { chartType = type }.padding(8.dp)) {
                            RadioButton(selected = chartType == type, onClick = { chartType = type })
                            Text(type, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (isLatex) {
                        val latex = when(chartType) {
                            "Çizgi Grafiği" -> """
\begin{figure}[h]
\centering
\begin{tikzpicture}
\begin{axis}[xlabel={X}, ylabel={Y}, grid=major]
\addplot coordinates {(0,0) (1,2) (2,1) (3,4)};
\end{axis}
\end{tikzpicture}
\caption{Grafik Açıklaması}
\end{figure}
                            """.trimIndent()
                            else -> """
\begin{figure}[h]
\centering
% Grafik buraya gelecek
\caption{$chartType}
\end{figure}
                            """.trimIndent()
                        }
                        content += "\n" + latex
                    } else if (isRichText) {
                        richTextState.execCommand("insertHtml", "<div style='border: 1px solid #ccc; padding: 20px; text-align: center; background: #f9f9f9;'>[ $chartType Buraya Gelecek ]</div>")
                    }
                    showChartDialog = false
                }) { Text("Ekle") }
            },
            dismissButton = { TextButton(onClick = { showChartDialog = false }) { Text("İptal") } }
        )
    }
}

@Composable
fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 11.sp, color = DarkText3)
        Text(value, fontSize = 11.sp, color = DarkText, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun EditorContentWithRulers(
    content: String,
    onContentChange: (String) -> Unit,
    editingEnabled: Boolean,
    isRichText: Boolean,
    isTable: Boolean,
    isMarkdown: Boolean,
    isLatex: Boolean,
    tableData: List<List<String>>,
    onTableDataChange: (List<List<String>>) -> Unit,
    viewMode: String,
    accentColor: Color,
    surfaceColor: Color,
    textColor: Color,
    textSecondaryColor: Color,
    borderColor: Color,
    viewModel: LabMateViewModel,
    zoomLevel: Float,
    showRuler: Boolean,
    showGrid: Boolean,
    richTextState: RichTextEditorState,
    spreadsheetState: SpreadsheetEditorState,
    editorFontSize: Int = 14,
    latexThemeId: String = "cyber",
    onLatexStatus: (String) -> Unit = {},
    onSelectionChange: (Int, Int) -> Unit = { _, _ -> },
    pendingSelection: IntRange? = null
) {
    Row(modifier = Modifier.fillMaxSize()) {
        if (editingEnabled && !isTable && showRuler) {
            Column(modifier = Modifier.width(20.dp).fillMaxHeight().background(surfaceColor.copy(alpha = 0.5f)).border(0.5.dp, borderColor.copy(alpha = 0.3f)), horizontalAlignment = Alignment.CenterHorizontally) {
                val step = 20 * (zoomLevel / 100f)
                repeat(30) { i -> Text(i.toString(), fontSize = 8.sp, color = textSecondaryColor); Spacer(Modifier.height(step.dp)) }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            if (editingEnabled && !isTable && showRuler) {
                Row(modifier = Modifier.fillMaxWidth().height(20.dp).background(surfaceColor.copy(alpha = 0.5f)).border(0.5.dp, borderColor.copy(alpha = 0.3f)), verticalAlignment = Alignment.CenterVertically) {
                    val step = 20 * (zoomLevel / 100f)
                    repeat(20) { i -> Spacer(Modifier.width(step.dp)); Text(i.toString(), fontSize = 8.sp, color = textSecondaryColor) }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth().background(if (isRichText) Color(0xFFF0F2F5) else Color.Transparent)) {
                when {
                    isRichText -> {
                        LaunchedEffect(richTextState, editingEnabled) { viewModel.editorBridge = if (editingEnabled) richTextState else null }
                        Surface(modifier = Modifier.fillMaxSize().padding(if (editingEnabled) (24 * (zoomLevel/100f)).dp else 0.dp), shadowElevation = if (editingEnabled) 8.dp else 0.dp, color = Color.White) {
                            RichTextEditor(richTextState, content, { if (editingEnabled) onContentChange(it) }, !editingEnabled, zoomLevel)
                        }
                    }
                    isTable -> {
                        LaunchedEffect(tableData) { 
                            if (spreadsheetState.data.value.isEmpty() && tableData.isNotEmpty()) {
                                spreadsheetState.data.value = tableData.map { r -> r.map { com.labmate.app.data.CellData(value = it) } } 
                            }
                        }
                        
                        // Sync back to tableData for saving
                        LaunchedEffect(spreadsheetState.data.value) {
                            if (editingEnabled && spreadsheetState.data.value.isNotEmpty()) {
                                onTableDataChange(spreadsheetState.data.value.map { r -> r.map { it.value } })
                            }
                        }

                        if (editingEnabled) SpreadsheetEditor(spreadsheetState, accentColor, surfaceColor, textColor, borderColor, zoomLevel)
                        else TablePreview(tableData, textColor, borderColor, accentColor)
                    }
                    viewMode == "preview" && isMarkdown -> { MarkdownPreview(content, textColor, accentColor) }
                    viewMode == "preview" && isLatex -> {
                        LatexKaTeXPreview(
                            source = content,
                            themeId = latexThemeId,
                            textColor = textColor,
                            accentColor = accentColor,
                            onStatus = onLatexStatus
                        )
                    }
                    else -> {
                        var fieldValue by remember {
                            mutableStateOf(TextFieldValue(content, TextRange(content.length)))
                        }
                        // Dışarıdan gelen içerik değişiminde imleç bilgisini koru
                        // (`pendingSelection` varsa oraya, yoksa metin sonuna).
                        LaunchedEffect(content, pendingSelection) {
                            if (fieldValue.text != content) {
                                val s = (pendingSelection?.first ?: content.length).coerceIn(0, content.length)
                                val e = (pendingSelection?.last ?: s).coerceIn(0, content.length)
                                fieldValue = TextFieldValue(content, TextRange(s, e))
                            }
                        }
                        OutlinedTextField(
                            value = fieldValue,
                            onValueChange = { nv ->
                                fieldValue = nv
                                onSelectionChange(nv.selection.start, nv.selection.end)
                                if (editingEnabled) onContentChange(nv.text)
                            },
                            readOnly = !editingEnabled,
                            modifier = Modifier.fillMaxSize(),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = (editorFontSize * (zoomLevel/100f)).sp,
                                color = textColor
                            ),
                            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = surfaceColor, unfocusedContainerColor = surfaceColor, unfocusedBorderColor = borderColor, focusedBorderColor = accentColor, disabledTextColor = textColor, disabledBorderColor = borderColor, disabledContainerColor = surfaceColor),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RelatedDocumentsBar(project: com.labmate.app.data.Project, file: com.labmate.app.data.ProjectFile, accentColor: Color, surfaceColor: Color, textColor: Color, onFileClick: (String) -> Unit, onAddTag: () -> Unit, onAddLink: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().background(surfaceColor).padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("BAĞLI ÖĞELER", style = MaterialTheme.typography.labelSmall, color = accentColor, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onAddLink, modifier = Modifier.size(24.dp)) { Icon(Icons.Rounded.Link, null, tint = accentColor, modifier = Modifier.size(16.dp)) }
            IconButton(onClick = onAddTag, modifier = Modifier.size(24.dp)) { Icon(Icons.Rounded.LocalOffer, null, tint = accentColor, modifier = Modifier.size(16.dp)) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            items(file.tags) { tag -> Surface(color = accentColor.copy(alpha = 0.1f), shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, accentColor.copy(alpha = 0.3f))) { Text(tag, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 10.sp, color = accentColor) } }
            items(file.relatedFileIds) { relId ->
                val relFile = project.dosyalar.find { it.id == relId }
                if (relFile != null) { Surface(onClick = { onFileClick(relId) }, color = Color.Transparent, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, accentColor.copy(alpha = 0.5f))) { Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Description, null, modifier = Modifier.size(14.dp), tint = accentColor); Text(relFile.name, fontSize = 11.sp, color = textColor) } } }
            }
        }
    }
}

@Composable
fun TablePreview(data: List<List<String>>, textColor: Color, borderColor: Color, accentColor: Color) {
    Box(modifier = Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
        LazyColumn {
            items(data) { row -> Row { row.forEach { cell -> Box(modifier = Modifier.width(120.dp).border(0.5.dp, borderColor.copy(alpha = 0.5f)).padding(8.dp)) { Text(cell, color = textColor, fontSize = 13.sp) } } } }
        }
    }
}

@Composable
fun MarkdownPreview(content: String, textColor: Color, accentColor: Color) {
    val scrollState = rememberScrollState()
    Column(modifier = Modifier.fillMaxSize().verticalScroll(scrollState).background(Color.Transparent).padding(16.dp)) {
        content.split("\n").forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("# ") -> { Text(trimmed.substring(2), style = MaterialTheme.typography.headlineLarge, color = accentColor, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp), fontWeight = FontWeight.ExtraBold); Divider(color = accentColor.copy(alpha = 0.3f), thickness = 1.dp); Spacer(Modifier.height(8.dp)) }
                trimmed.startsWith("## ") -> { Text(trimmed.substring(3), style = MaterialTheme.typography.headlineMedium, color = accentColor, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp), fontWeight = FontWeight.Bold) }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> { Row(modifier = Modifier.padding(start = 12.dp, top = 4.dp)) { Text("• ", color = accentColor, fontWeight = FontWeight.Black, fontSize = 18.sp); Text(trimmed.substring(2), color = textColor, style = MaterialTheme.typography.bodyLarge) } }
                trimmed.isEmpty() -> { Spacer(Modifier.height(12.dp)) }
                else -> { Text(line, color = textColor, modifier = Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyLarge, lineHeight = 24.sp) }
            }
        }
    }
}

@Composable
fun LatexPreview(content: String, textColor: Color, accentColor: Color) {
    val scrollState = rememberScrollState()
    var inDocument = false
    
    Column(modifier = Modifier.fillMaxSize().verticalScroll(scrollState).background(Color.Transparent).padding(16.dp)) {
        content.split("\n").forEach { line ->
            val trimmed = line.trim()
            
            if (trimmed.startsWith("\\begin{document}")) { inDocument = true; return@forEach }
            if (trimmed.startsWith("\\end{document}")) { inDocument = false; return@forEach }
            
            // Basic Preamble filter (optional, let's show title/author if found)
            if (!inDocument && !trimmed.startsWith("\\title") && !trimmed.startsWith("\\author")) {
                // Skip most preamble in preview for cleanliness
                if (trimmed.startsWith("\\")) {
                   Text(line, color = accentColor.copy(alpha = 0.4f), fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
                return@forEach 
            }

            when {
                trimmed.startsWith("\\title{") -> {
                    val title = trimmed.substringAfter("{").substringBeforeLast("}")
                    Text(title, style = MaterialTheme.typography.headlineLarge, color = accentColor, fontWeight = FontWeight.ExtraBold, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                trimmed.startsWith("\\author{") -> {
                    val author = trimmed.substringAfter("{").substringBeforeLast("}")
                    Text(author, style = MaterialTheme.typography.titleMedium, color = textColor, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                trimmed.startsWith("\\section{") || trimmed.startsWith("\\section*{") -> {
                    val title = trimmed.substringAfter("{").substringBeforeLast("}")
                    Spacer(Modifier.height(16.dp))
                    Text(title, style = MaterialTheme.typography.headlineMedium, color = accentColor, fontWeight = FontWeight.Bold)
                    Divider(color = accentColor.copy(alpha = 0.3f), modifier = Modifier.padding(vertical = 4.dp))
                }
                trimmed.startsWith("\\subsection{") || trimmed.startsWith("\\subsection*{") -> {
                    val title = trimmed.substringAfter("{").substringBeforeLast("}")
                    Text(title, style = MaterialTheme.typography.titleLarge, color = accentColor, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                }
                trimmed.startsWith("\\bibliographystyle{") || trimmed.startsWith("\\bibliography{") -> {
                    Text("📚 Kaynakça: " + trimmed.substringAfter("{").substringBeforeLast("}"), color = accentColor.copy(alpha = 0.6f), fontSize = 11.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                }
                trimmed.startsWith("\\begin{itemize}") -> { /* Itemize start */ }
                trimmed.startsWith("\\item ") -> {
                    Row(modifier = Modifier.padding(start = 16.dp, top = 2.dp)) {
                        Text("• ", color = accentColor, fontWeight = FontWeight.Bold)
                        Text(trimmed.substring(6), color = textColor)
                    }
                }
                trimmed.startsWith("\\begin{table}") || trimmed.startsWith("\\begin{figure}") -> {
                    Box(modifier = Modifier.fillMaxWidth().padding(8.dp).background(accentColor.copy(alpha = 0.05f)).border(1.dp, accentColor.copy(alpha = 0.2f), RoundedCornerShape(4.dp)).padding(12.dp)) {
                        Text(if (trimmed.contains("table")) "📊 TABLO ALANI" else "🖼️ GÖRSEL ALANI", color = accentColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                trimmed.startsWith("\\caption{") -> {
                    val cap = trimmed.substringAfter("{").substringBeforeLast("}")
                    Text(cap, style = MaterialTheme.typography.labelMedium, color = textColor.copy(alpha = 0.7f), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                trimmed.startsWith("\\textbf{") -> {
                    val text = trimmed.substringAfter("{").substringBeforeLast("}")
                    Text(text, fontWeight = FontWeight.Bold, color = textColor)
                }
                trimmed.startsWith("\\") -> {
                    // Show other commands in monospace
                    Text(line, color = accentColor.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
                trimmed.isEmpty() -> { Spacer(Modifier.height(8.dp)) }
                else -> {
                    Text(line, color = textColor, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun VerticalDivider(color: Color, modifier: Modifier = Modifier) {
    Box(modifier = modifier.width(1.dp).background(color.copy(alpha = 0.3f)))
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PlateLayoutEditor(
    projectId: String,
    fileId: String,
    project: com.labmate.app.data.Project,
    fileObj: com.labmate.app.data.ProjectFile,
    viewModel: com.labmate.app.ui.viewmodel.LabMateViewModel,
    repository: com.labmate.app.data.LabMateRepository,
    isDark: Boolean,
    accentColor: Color,
    surfaceColor: Color,
    textColor: Color,
    borderColor: Color
) {
    val scope = rememberCoroutineScope()
    val container = fileObj.experimentSetupContainer ?: return
    val setup = fileObj.experimentSetup ?: return

    var selectedWellName by remember { mutableStateOf<String?>(null) }
    var showWellDetailDialog by remember { mutableStateOf(false) }
    var heatmapMode by remember { mutableStateOf(false) }
    // Faz 23 — yeniden adlandırma ve giriş düzenleme durumları:
    var renameTubeName by remember { mutableStateOf<String?>(null) }
    var deleteEntryTarget by remember { mutableStateOf<com.labmate.app.data.WellEntry?>(null) }
    var editEntryTarget by remember { mutableStateOf<com.labmate.app.data.WellEntry?>(null) }

    // Normalize amounts if heatmap mode is active
    val allAmounts = remember(setup, heatmapMode) {
        if (setup is com.labmate.app.data.Microplate && heatmapMode) {
            setup.wells.values.map { it.entries.sumOf { e -> e.amount } }
        } else emptyList()
    }
    val minAmount = allAmounts.minOrNull() ?: 0.0
    val maxAmount = allAmounts.maxOrNull() ?: 0.0
    val amountRange = if (maxAmount > minAmount) (maxAmount - minAmount) else 1.0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Upper Title card showing type
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = surfaceColor),
            border = BorderStroke(1.dp, borderColor)
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (setup is com.labmate.app.data.Microplate) Icons.Rounded.Apps else Icons.Rounded.Science,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        text = when (setup) {
                            is com.labmate.app.data.Microplate -> "${setup.type.name} Mikropile Şablonu"
                            is com.labmate.app.data.DynamicTubeRack -> "Dinamik Tüp Sporu (Tube Rack)"
                            is com.labmate.app.data.LabBottleSetup -> "Laboratuvar Şişesi / Kap"
                            is com.labmate.app.data.PetriSetup -> "Petri Grubu (${setup.petris.size} petri)"
                            is com.labmate.app.data.ErlenSetup -> "Sıvı Besiyeri Erlen Düzeneği (${setup.erlens.size} erlen)"
                            else -> "Düzenek"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                    Text(
                        text = "Kuyucuklara tıklayarak yeni gözlem/ölçüm ekleyebilirsiniz.",
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor.copy(alpha = 0.7f)
                    )
                }
            }
        }

        // Draw depending on Type
        when (setup) {
            is com.labmate.app.data.Microplate -> {
                // Microplate drawing logic
                val rows = when (setup.type) {
                    com.labmate.app.data.PlateType.WELL_12 -> 3
                    com.labmate.app.data.PlateType.WELL_24 -> 4
                    com.labmate.app.data.PlateType.WELL_48 -> 6
                    com.labmate.app.data.PlateType.WELL_96 -> 8
                }
                val cols = when (setup.type) {
                    com.labmate.app.data.PlateType.WELL_12 -> 4
                    com.labmate.app.data.PlateType.WELL_24 -> 6
                    com.labmate.app.data.PlateType.WELL_48 -> 8
                    com.labmate.app.data.PlateType.WELL_96 -> 12
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Whatshot, contentDescription = null, tint = if (heatmapMode) Color(0xFFF44336) else accentColor)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Isı Haritası (Heatmap) Modu", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = textColor)
                    }
                    Switch(
                        checked = heatmapMode,
                        onCheckedChange = { heatmapMode = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFFF44336), checkedTrackColor = Color(0xFFF44336).copy(alpha = 0.3f))
                    )
                }

                // Grid layout container with headers
                Column(
                    modifier = Modifier
                        .background(surfaceColor, RoundedCornerShape(12.dp))
                        .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                        .padding(16.dp)
                ) {
                    // Sütun numaraları başlığı (headers)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(modifier = Modifier.width(30.dp)) // Sol satır harfleri için boşluk
                        for (col in 1..cols) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = col.toString(),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = accentColor
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Satırlar (harf başlığı ve kuyucuklar)
                    for (rowIdx in 0 until rows) {
                        val rowLetter = ('A'.code + rowIdx).toChar().toString()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            // Sol satır harfi başlığı
                            Box(
                                modifier = Modifier.width(30.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = rowLetter,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = accentColor
                                )
                            }

                            // Kuyucuklar
                            for (col in 1..cols) {
                                val wellName = "$rowLetter$col"
                                val wellData = setup.wells[wellName]
                                val hasEntries = !wellData?.entries.isNullOrEmpty()

                                val wellTotal = wellData?.entries?.sumOf { it.amount } ?: 0.0
                                val normVal = ((wellTotal - minAmount) / amountRange).toFloat().coerceIn(0f, 1f)

                                val heatmapColor = when {
                                    normVal < 0.5f -> androidx.compose.ui.graphics.lerp(Color(0xFF2196F3), Color(0xFFFFEB3B), normVal * 2f)
                                    else -> androidx.compose.ui.graphics.lerp(Color(0xFFFFEB3B), Color(0xFFF44336), (normVal - 0.5f) * 2f)
                                }

                                val wellBrush = if (heatmapMode && hasEntries) {
                                    androidx.compose.ui.graphics.Brush.linearGradient(listOf(heatmapColor.copy(alpha = 0.5f), heatmapColor))
                                } else null

                                val defaultBg = if (hasEntries) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .padding(4.dp)
                                        .then(
                                            if (wellBrush != null) Modifier.background(wellBrush, androidx.compose.foundation.shape.CircleShape)
                                            else Modifier.background(defaultBg, androidx.compose.foundation.shape.CircleShape)
                                        )
                                        .border(
                                            width = if (hasEntries) 2.dp else 1.dp,
                                            color = if (hasEntries) MaterialTheme.colorScheme.primary else borderColor,
                                            shape = androidx.compose.foundation.shape.CircleShape
                                        )
                                        .clickable {
                                            selectedWellName = wellName
                                            showWellDetailDialog = true
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = wellName,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (hasEntries) MaterialTheme.colorScheme.onPrimaryContainer else textColor.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            is com.labmate.app.data.DynamicTubeRack -> {
                // Dynamic Tube Rack drawing logic
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surfaceColor, RoundedCornerShape(12.dp))
                        .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        text = "AKTİF TÜP DELİKLERİ",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = accentColor,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )

                    if (setup.tubes.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Henüz tüp deliği eklenmedi.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = textColor.copy(alpha = 0.6f)
                            )
                        }
                    } else {
                        // Display as FlowRow or dynamic grid
                        FlowRow(
                            mainAxisSpacing = 12.dp,
                            crossAxisSpacing = 12.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            setup.tubes.forEach { tube ->
                                val hasEntries = tube.entries.isNotEmpty()
                                Card(
                                    modifier = Modifier
                                        .size(80.dp)
                                        // Faz 23 — dokun: içerik; uzun bas: yeniden adlandırma.
                                        .combinedClickable(
                                            onClick = {
                                                selectedWellName = tube.name
                                                showWellDetailDialog = true
                                            },
                                            onLongClick = { renameTubeName = tube.name }
                                        ),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (hasEntries) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                    border = BorderStroke(
                                        width = if (hasEntries) 2.dp else 1.dp,
                                        color = if (hasEntries) MaterialTheme.colorScheme.primary else borderColor
                                    ),
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                imageVector = Icons.Rounded.Science,
                                                contentDescription = null,
                                                tint = if (hasEntries) MaterialTheme.colorScheme.primary else textColor.copy(alpha = 0.5f)
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = tube.name,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (hasEntries) MaterialTheme.colorScheme.onPrimaryContainer else textColor
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Add new tube button
                    var showAddTubeDialog by remember { mutableStateOf(false) }
                    Button(
                        onClick = { showAddTubeDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("+ Yeni Tüp Deliği Ekle")
                    }

                    if (showAddTubeDialog) {
                        var newTubeName by remember { mutableStateOf("") }
                        AlertDialog(
                            onDismissRequest = { showAddTubeDialog = false },
                            title = { Text("Yeni Tüp Deliği") },
                            text = {
                                OutlinedTextField(
                                    value = newTubeName,
                                    onValueChange = { newTubeName = it },
                                    label = { Text("Tüp Adı / Etiketi (Örn: Tüp-3)") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            confirmButton = {
                                Button(onClick = {
                                    if (newTubeName.isNotBlank()) {
                                        scope.launch {
                                            val tubesList = java.util.concurrent.CopyOnWriteArrayList(container.tubes ?: emptyList())
                                            if (!tubesList.any { it.name.lowercase() == newTubeName.lowercase() }) {
                                                tubesList.add(com.labmate.app.data.WellData(name = newTubeName, entries = java.util.concurrent.CopyOnWriteArrayList()))
                                                val updatedContainer = container.copy(tubes = tubesList)
                                                // Copy-on-write: akıştaki dosya yerine yeni proje örneği kaydedilir,
                                                // aksi halde refreshProjects eşit içerik okur ve UI güncellemez.
                                                val guncelDosyalar = java.util.concurrent.CopyOnWriteArrayList(
                                                    project.dosyalar.map { dosya ->
                                                        if (dosya.id == fileId) dosya.copy(experimentSetupContainer = updatedContainer) else dosya
                                                    }
                                                )
                                                val guncelProject = project.copy(dosyalar = guncelDosyalar).apply {
                                                    loadError = project.loadError
                                                    sourceFileName = project.sourceFileName
                                                }
                                                repository.saveProject(guncelProject)
                                                viewModel.updateFileMetadata(projectId, fileId, "Yeni tüp eklendi: $newTubeName")
                                            }
                                        }
                                        showAddTubeDialog = false
                                    }
                                }) { Text("Ekle") }
                            },
                            dismissButton = {
                                TextButton(onClick = { showAddTubeDialog = false }) { Text("İptal") }
                            }
                        )
                    }
                }
            }
            is com.labmate.app.data.LabBottleSetup -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surfaceColor, RoundedCornerShape(12.dp))
                        .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "LABORATUVAR ŞİŞESİ / KAP",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = accentColor,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )

                    val hasEntries = setup.wellData.entries.isNotEmpty()

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .clickable {
                                // Faz 23 — kimlik her zaman wells anahtarıdır ("BOTTLE_MAIN");
                                // kullanıcı-özgün ad (WellData.name) yalnızca görüntülenir.
                                selectedWellName = "BOTTLE_MAIN"
                                showWellDetailDialog = true
                            },
                        colors = CardDefaults.cardColors(
                            containerColor = if (hasEntries) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                        ),
                        border = BorderStroke(
                            width = if (hasEntries) 2.dp else 1.dp,
                            color = if (hasEntries) MaterialTheme.colorScheme.primary else borderColor
                        ),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Rounded.Opacity,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp),
                                    tint = if (hasEntries) MaterialTheme.colorScheme.primary else textColor.copy(alpha = 0.5f)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "${setup.wellData.name} (${setup.volumeMl} ml)",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (hasEntries) MaterialTheme.colorScheme.onPrimaryContainer else textColor
                                )
                                Text(
                                    text = "İşlem ve gözlem eklemek için dokunun",
                                    fontSize = 12.sp,
                                    color = if (hasEntries) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f) else textColor.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                }
            }
            is com.labmate.app.data.ErlenSetup -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surfaceColor, RoundedCornerShape(12.dp))
                        .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "SIVI BESİYERİ ERLEN DÜZENEĞİ (${setup.erlens.size} ERLEN)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = accentColor
                    )
                    if (setup.erlens.isEmpty()) {
                        Text(
                            text = "Bu düzenekte henüz erlen yok. Tam etkileşimli yönetim için Deney Detay ekranından açabilirsiniz.",
                            fontSize = 12.sp,
                            color = textColor.copy(alpha = 0.7f)
                        )
                    } else {
                        setup.erlens.forEach { flask ->
                            val hacim = com.labmate.app.logic.ErlenKulturMantigi.toplamHacimMl(flask)
                            val doluluk = com.labmate.app.logic.ErlenKulturMantigi.dolulukYuzdesi(flask).toInt()
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Science,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${flask.code}${if (flask.label.isNotBlank()) " — ${flask.label}" else ""}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            color = textColor
                                        )
                                        Text(
                                            text = "${String.format(java.util.Locale.US, "%.1f", hacim)} / ${flask.capacityMl.toInt()} mL (%$doluluk) · ${flask.temperatureC}°C · ${flask.shakingRpm} RPM",
                                            fontSize = 12.sp,
                                            color = textColor.copy(alpha = 0.75f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {}
        }
    }

    // Well / Tube detail entry Dialog
    if (showWellDetailDialog && selectedWellName != null) {
        val wellName = selectedWellName!!
        val wellData = when (setup) {
            is com.labmate.app.data.Microplate -> setup.wells[wellName] ?: com.labmate.app.data.WellData(name = wellName, entries = java.util.concurrent.CopyOnWriteArrayList())
            is com.labmate.app.data.DynamicTubeRack -> setup.tubes.find { it.name == wellName } ?: com.labmate.app.data.WellData(name = wellName, entries = java.util.concurrent.CopyOnWriteArrayList())
            is com.labmate.app.data.LabBottleSetup -> setup.wellData
            else -> com.labmate.app.data.WellData(name = wellName, entries = java.util.concurrent.CopyOnWriteArrayList())
        }

        var showAddEntryForm by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showWellDetailDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Science,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        // Faz 23 — TUBERACK/BOTTLE'da görünen ad: WellData.name; MICROPLATE'te kimlik (A1…).
                        val gorunenAd = when (setup) {
                            is com.labmate.app.data.DynamicTubeRack ->
                                setup.tubes.find { it.name == wellName }?.name ?: wellName
                            is com.labmate.app.data.LabBottleSetup -> setup.wellData.name
                            else -> wellName
                        }
                        Text(
                            text = "$gorunenAd Kuyucuk Zaman Tüneli",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                            color = textColor
                        )
                    }
                    // Faz 23 — yeniden adlandırma (MICROPLATE kuyu kimlikleri korunur: kalem yalnızca tüp/şişe).
                    if (setup !is com.labmate.app.data.Microplate) {
                        androidx.compose.material3.IconButton(onClick = { renameTubeName = wellName }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Yeniden Adlandır",
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "İŞLEM TARİHÇESİ (CHRONOLOGICAL FEED)",
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    if (wellData.entries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp)
                                .background(surfaceColor.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .border(0.5.dp, borderColor, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Bu kuyucukta henüz kayıtlı işlem bulunmuyor.",
                                style = MaterialTheme.typography.bodySmall,
                                color = textColor.copy(alpha = 0.6f)
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .heightIn(max = 240.dp)
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            items(wellData.entries) { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp)
                                ) {
                                    // Visual Timeline column on the left
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.width(24.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .background(
                                                    color = if (entry.type == com.labmate.app.data.WellEntryType.MEASUREMENT) Color(0xFF00BFA5) else Color(0xFF7C4DFF),
                                                    shape = androidx.compose.foundation.shape.CircleShape
                                                )
                                        )
                                        Box(
                                            modifier = Modifier
                                                .width(1.5.dp)
                                                .height(35.dp)
                                                .background(textColor.copy(alpha = 0.15f))
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = entry.substanceName,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                color = textColor,
                                                modifier = Modifier.weight(1f)
                                            )
                                            // Faz 23 — sil / düzenle (kalıcı: repository yolu + audit).
                                            androidx.compose.material3.IconButton(
                                                onClick = { editEntryTarget = entry },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Edit,
                                                    contentDescription = "Düzenle",
                                                    tint = Color(0xFF378ADD),
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                            androidx.compose.material3.IconButton(
                                                onClick = { deleteEntryTarget = entry },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Delete,
                                                    contentDescription = "Sil",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                            Text(
                                                text = if (entry.type == com.labmate.app.data.WellEntryType.MEASUREMENT) "${entry.amount} ${entry.unit}" else "Gözlem",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                color = if (entry.type == com.labmate.app.data.WellEntryType.MEASUREMENT) Color(0xFF00BFA5) else Color(0xFF7C4DFF)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "Ekleyen: ${entry.addedBy} • ${entry.timestamp}",
                                            fontSize = 10.sp,
                                            color = textColor.copy(alpha = 0.5f)
                                        )
                                        if (entry.hardwareSeal != null) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = Color(0xFF00BFA5),
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = entry.hardwareSeal!!,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFF00BFA5)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!showAddEntryForm) {
                        Button(
                            onClick = { showAddEntryForm = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Yeni Ölçüm/Gözlem Girişi Yap")
                        }
                    } else {
                        // Entry form inputs with professional designs
                        Divider(modifier = Modifier.padding(vertical = 16.dp), color = borderColor)
                        
                        var entrySubstance by remember { mutableStateOf("") }
                        var entryAmount by remember { mutableStateOf("") }
                        var entryUnit by remember { mutableStateOf("µL") }
                        var unitDropdownExpanded by remember { mutableStateOf(false) }
                        var entryTypeIndex by remember { mutableStateOf(0) } // 0 -> MEASUREMENT, 1 -> OBSERVATION

                        // New Bluetooth States
                        var showBluetoothPicker by remember { mutableStateOf(false) }
                        var selectedBluetoothDeviceMac by remember { mutableStateOf<String?>(null) }
                        var selectedBluetoothDeviceName by remember { mutableStateOf<String?>(null) }

                        if (showBluetoothPicker) {
                            val pairedDevices = remember { com.labmate.app.logic.BluetoothHardwareBridge.getPairedDevices() }
                            AlertDialog(
                                onDismissRequest = { showBluetoothPicker = false },
                                title = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Bluetooth, null, tint = accentColor)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Bluetooth Terazi / Cihaz Seç")
                                    }
                                },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "Aşağıdaki aktif veya eşleşmiş laboratuvar cihazlarından birini seçerek anlık veri akışı sağlayabilirsiniz:",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = textColor.copy(alpha = 0.7f)
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        
                                        LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                                            items(pairedDevices) { device ->
                                                Card(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 4.dp)
                                                        .clickable {
                                                            selectedBluetoothDeviceMac = device.address
                                                            selectedBluetoothDeviceName = device.name
                                                            
                                                            // Read simulated/real data from device stream
                                                            val rawData = com.labmate.app.logic.BluetoothHardwareBridge.simulateIncomingBalanceData(device.address)
                                                            val parsed = com.labmate.app.logic.BluetoothHardwareBridge.parseWeightData(rawData)
                                                            if (parsed != null) {
                                                                entryAmount = parsed.first.toString()
                                                                entryUnit = parsed.second
                                                            }
                                                            showBluetoothPicker = false
                                                        },
                                                    colors = CardDefaults.cardColors(
                                                        containerColor = if (selectedBluetoothDeviceMac == device.address) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                                                    ),
                                                    border = BorderStroke(1.dp, borderColor)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(12.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(Icons.Rounded.SettingsInputAntenna, null, tint = accentColor, modifier = Modifier.size(20.dp))
                                                        Spacer(Modifier.width(12.dp))
                                                        Column {
                                                            Text(device.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = textColor)
                                                            Text(device.address, fontSize = 11.sp, color = textColor.copy(alpha = 0.6f))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = { showBluetoothPicker = false }) { Text("Kapat") }
                                }
                            )
                        }

                        Text(
                            text = "YENİ BİLİMSEL İŞLEM GİRİŞİ",
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )

                        // Premium TabRow Segmented Control
                        TabRow(
                            selectedTabIndex = entryTypeIndex,
                            containerColor = surfaceColor,
                            contentColor = accentColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .border(0.5.dp, borderColor, RoundedCornerShape(8.dp)),
                            indicator = { Box(Modifier.fillMaxSize()) } // Hide normal line indicator for custom segmented feel
                        ) {
                            Tab(
                                selected = entryTypeIndex == 0,
                                onClick = { entryTypeIndex = 0 },
                                modifier = Modifier.background(
                                    if (entryTypeIndex == 0) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                            ) {
                                Text(
                                    "Ölçüm [Nicel]",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = if (entryTypeIndex == 0) MaterialTheme.colorScheme.primary else textColor
                                )
                            }
                            Tab(
                                selected = entryTypeIndex == 1,
                                onClick = { entryTypeIndex = 1 },
                                modifier = Modifier.background(
                                    if (entryTypeIndex == 1) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                            ) {
                                Text(
                                    "Gözlem [Nitel]",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = if (entryTypeIndex == 1) MaterialTheme.colorScheme.primary else textColor
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = entrySubstance,
                            onValueChange = { entrySubstance = it },
                            label = { Text("Kimyasal / Gözlem Açıklaması") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp)
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(modifier = Modifier.fillMaxWidth()) {
                            // Amount input (Numeric keyboard)
                            OutlinedTextField(
                                value = entryAmount,
                                onValueChange = { entryAmount = it },
                                label = { Text("Miktar") },
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                                ),
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                enabled = entryTypeIndex == 0, // Only relevant for measurements
                                trailingIcon = {
                                    if (entryTypeIndex == 0) {
                                        IconButton(onClick = { showBluetoothPicker = true }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Bluetooth,
                                                contentDescription = "Bluetooth Scale",
                                                tint = if (selectedBluetoothDeviceMac != null) Color(0xFF00BFA5) else accentColor
                                            )
                                        }
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            
                            // Unit selector Dropdown Box
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedTextField(
                                    value = entryUnit,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Birim") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { if (entryTypeIndex == 0) unitDropdownExpanded = true },
                                    shape = RoundedCornerShape(10.dp),
                                    enabled = entryTypeIndex == 0,
                                    trailingIcon = {
                                        IconButton(onClick = { if (entryTypeIndex == 0) unitDropdownExpanded = true }) {
                                            Icon(Icons.Rounded.ArrowDropDown, null)
                                        }
                                    }
                                )
                                
                                val unitsList = listOf("µL", "mL", "g", "mg", "mM", "nM", "cells", "OD600")
                                DropdownMenu(
                                    expanded = unitDropdownExpanded,
                                    onDismissRequest = { unitDropdownExpanded = false }
                                ) {
                                    unitsList.forEach { unitItem ->
                                        DropdownMenuItem(
                                            text = { Text(unitItem) },
                                            onClick = {
                                                entryUnit = unitItem
                                                unitDropdownExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(
                                onClick = { showAddEntryForm = false },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Vazgeç")
                            }

                            Button(
                                onClick = {
                                    val amountDouble = entryAmount.toDoubleOrNull() ?: 0.0
                                    if (entrySubstance.isNotBlank()) {
                                        scope.launch {
                                            val finalType = if (entryTypeIndex == 0) com.labmate.app.data.WellEntryType.MEASUREMENT else com.labmate.app.data.WellEntryType.OBSERVATION
                                            val seal = if (finalType == com.labmate.app.data.WellEntryType.MEASUREMENT && selectedBluetoothDeviceMac != null) {
                                                "Bluetooth cihazından (MAC: $selectedBluetoothDeviceMac) otomatik okundu"
                                            } else {
                                                null
                                            }
                                            val wellEntry = com.labmate.app.data.WellEntry(
                                                type = finalType,
                                                substanceName = entrySubstance,
                                                amount = if (finalType == com.labmate.app.data.WellEntryType.MEASUREMENT) amountDouble else 0.0,
                                                unit = if (finalType == com.labmate.app.data.WellEntryType.MEASUREMENT) entryUnit else "",
                                                hardwareSeal = seal
                                            )
                                            val added = repository.addWellEntry(
                                                projectId = projectId,
                                                fileId = fileId,
                                                wellName = wellName,
                                                entry = wellEntry
                                            )
                                            if (added) {
                                                viewModel.updateFileMetadata(projectId, fileId, "Kuyucuk $wellName'e yeni işlem eklendi")
                                                // Trigger active network background collaboration sync immediately
                                                viewModel.triggerGoogleDriveSync(projectId)
                                                showWellDetailDialog = false
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Ekle & Dağıt")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWellDetailDialog = false }) {
                    Text("Kapat")
                }
            }
        )
    }

    // Faz 23 — Tüp/şişe yeniden adlandırma dialogu (uzun bas).
    // MICROPLATE kuyu kimlikleri (A1, B3…) yeniden adlandırılmaz; sadece TUBERACK tüpleri
    // ve BOTTLE WellData adı düzenlenebilir. Doğrulama: boş reddi + case-insensitive çakışma.
    renameTubeName?.let { mevcutAdKey ->
        val mevcutGorunenAd = when {
            mevcutAdKey == "BOTTLE_MAIN" && setup is com.labmate.app.data.LabBottleSetup -> setup.wellData.name
            else -> mevcutAdKey
        }
        var adText by remember(mevcutAdKey) { mutableStateOf(mevcutGorunenAd) }
        var adHata by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { renameTubeName = null },
            title = { Text("Yeniden Adlandır", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = adText,
                        onValueChange = { adText = it; adHata = null },
                        label = { Text("Yeni Ad") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = adHata != null,
                        supportingText = { adHata?.let { msg -> Text(msg, fontSize = 11.sp) } },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val mevcutAdlar = (container.tubes?.map { it.name } ?: emptyList()) +
                        (container.wells?.values?.map { it.name } ?: emptyList())
                    val hataSonuc = com.labmate.app.logic.SetupIcerikMantik.adDogrulamaHatasi(
                        yeniAd = adText,
                        mevcutAdlar = mevcutAdlar,
                        kendiAdi = mevcutAdKey
                    )
                    if (hataSonuc != null) {
                        adHata = hataSonuc
                    } else {
                        scope.launch {
                            val ok = repository.renameSetupWell(
                                projectId = projectId, fileId = fileId,
                                oldName = mevcutAdKey, newName = adText.trim()
                            )
                            if (ok) {
                                viewModel.updateFileMetadata(projectId, fileId, "Yeniden adlandırma: '$mevcutGorunenAd' → '${adText.trim()}'")
                                renameTubeName = null
                            } else {
                                adHata = "Yeniden adlandırma kaydedilemedi."
                            }
                        }
                    }
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { renameTubeName = null }) { Text("İptal") } }
        )
    }

    // Faz 23 — Giriş silme onayı (kalıcı: repository.deleteWellEntry + audit).
    deleteEntryTarget?.let { entry ->
        val wellAd = selectedWellName ?: return@let
        AlertDialog(
            onDismissRequest = { deleteEntryTarget = null },
            title = { Text("Girişi Sil", fontWeight = FontWeight.Bold) },
            text = { Text("'${entry.substanceName}' girişi ($wellAd) kalıcı olarak silinsin mi? Bu işlem deney kaydından da izlenir.") },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            val ok = repository.deleteWellEntry(projectId, fileId, wellAd, entry.id)
                            if (ok) {
                                viewModel.updateFileMetadata(projectId, fileId, "$wellAd girişi silindi: ${entry.substanceName}")
                                deleteEntryTarget = null
                                showWellDetailDialog = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Sil") }
            },
            dismissButton = { TextButton(onClick = { deleteEntryTarget = null }) { Text("Vazgeç") } }
        )
    }

    // Faz 23 — Giriş düzenleme (ad/miktar/birim; kalıcı: repository.updateWellEntry + audit).
    editEntryTarget?.let { entry ->
        val wellAd = selectedWellName ?: return@let
        var guncelAd by remember(entry.id) { mutableStateOf(entry.substanceName) }
        var guncelMiktar by remember(entry.id) { mutableStateOf(if (entry.type == com.labmate.app.data.WellEntryType.MEASUREMENT) entry.amount.toString() else "") }
        var guncelBirim by remember(entry.id) { mutableStateOf(entry.unit.ifBlank { "µL" }) }
        var guncelHata by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editEntryTarget = null },
            title = { Text("Girişi Düzenle", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = guncelAd, onValueChange = { guncelAd = it; guncelHata = null },
                        label = { Text("Madde / Gözlem") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                    )
                    if (entry.type == com.labmate.app.data.WellEntryType.MEASUREMENT) {
                        OutlinedTextField(
                            value = guncelMiktar, onValueChange = { guncelMiktar = it; guncelHata = null },
                            label = { Text("Miktar") }, singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
                            ),
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                        )
                        OutlinedTextField(
                            value = guncelBirim, onValueChange = { guncelBirim = it },
                            label = { Text("Birim") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                        )
                    }
                    guncelHata?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val ad = guncelAd.trim()
                    val miktar = if (entry.type == com.labmate.app.data.WellEntryType.MEASUREMENT) {
                        guncelMiktar.trim().replace(',', '.').toDoubleOrNull()
                    } else 0.0
                    when {
                        ad.isBlank() -> guncelHata = "Madde adı boş olamaz."
                        entry.type == com.labmate.app.data.WellEntryType.MEASUREMENT && miktar == null ->
                            guncelHata = "Miktar geçerli bir sayı olmalıdır."
                        else -> {
                            scope.launch {
                                val ok = repository.updateWellEntry(
                                    projectId = projectId, fileId = fileId, wellName = wellAd,
                                    entryId = entry.id, yeniAd = ad,
                                    yeniMiktar = miktar ?: 0.0,
                                    yeniBirim = guncelBirim.trim().ifBlank { entry.unit.ifBlank { "µL" } }
                                )
                                if (ok) {
                                    viewModel.updateFileMetadata(projectId, fileId, "$wellAd girişi güncellendi: $ad")
                                    editEntryTarget = null
                                }
                            }
                        }
                    }
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { editEntryTarget = null }) { Text("Vazgeç") } }
        )
    }
}
