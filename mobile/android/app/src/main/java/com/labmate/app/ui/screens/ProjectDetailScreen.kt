package com.labmate.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.labmate.app.data.LabMateRepository
import com.labmate.app.ui.components.*
import androidx.activity.compose.BackHandler
import com.labmate.app.ui.viewmodel.LabMateViewModel
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.verticalScroll
import com.labmate.app.logic.VoiceAssistantService
import com.labmate.app.logic.preferences.SettingsManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectDetailScreen(
    projectId: String,
    viewModel: LabMateViewModel,
    repository: LabMateRepository, // Keeping repository for direct file ops in tabs for now, but state goes through VM
    windowSize: WindowWidthSizeClass,
    onBack: () -> Unit,
    onFileClick: (String, String) -> Unit,
    onNoteClick: (String, Int) -> Unit,
    onProcedureClick: (String, Int) -> Unit,
    onTodoClick: (String, String) -> Unit,
    onVoiceSetupClick: () -> Unit,
    onAuditLogsClick: (String, String) -> Unit
) {
    val projectFlow = remember(projectId) { viewModel.getProject(projectId) }
    val project by projectFlow.collectAsState()
    val driveSyncState by viewModel.driveSyncState.collectAsState()
    // §7.3 — `atanabilir_kisiler` payload'ı + `_kendi_adim` (JSON'a yazılmaz, yalnızca arayüz).
    val atamaAdaylari = remember(project) { project?.let { viewModel.atanabilirKisiler(it) } ?: emptyList() }
    val kendiAdimKullanici = remember(project) { project?.let { viewModel.kendiAdim(it) } ?: "" }
    val selectedTab = viewModel.lastSelectedTab
    val isInitializing by viewModel.isInitializing.collectAsState()
    val isExpanded = windowSize == WindowWidthSizeClass.Expanded

    // Kullanıcının tıkladığı / içinde bulunduğu proje senkronizasyonda öncelikli olsun
    DisposableEffect(projectId) {
        viewModel.setAktifProje(projectId)
        onDispose {
            if (viewModel.aktifProjeId.value == projectId) {
                viewModel.setAktifProje(null)
            }
        }
    }

    // Handle hardware back press: if not on the first tab, go to first tab instead of popping the screen
    BackHandler(enabled = selectedTab != 0) {
        viewModel.setSelectedTab(0)
    }

    val context = LocalContext.current
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val gestureScope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager(context) }
    val isServiceActive by com.labmate.app.logic.VoiceAssistantManager.isServiceActive.collectAsState()
    var voiceModeEnabled by remember { mutableStateOf(false) }
    var elHareketiAktif by remember { mutableStateOf(settingsManager.isHandGestureEnabled) }
    var showElHareketiEgitim by remember { mutableStateOf(false) }
    var sonElHareketiMesaj by remember { mutableStateOf<String?>(null) }
    val gestManager = remember { com.labmate.app.logic.gesture.ElHareketiYoneticisi(context, gestureScope) }
    var showManualTimerDialog by remember { mutableStateOf(false) }
    var showHesapSihirbazi by remember { mutableStateOf(false) }
    var showEmergencyDialog by remember { mutableStateOf(false) }
    var showScannerPopup by remember { mutableStateOf(false) }
    var selectedSampleForHub by remember { mutableStateOf<com.labmate.app.data.SampleMaster?>(null) }
    var selectedExperimentId by remember { mutableStateOf<String?>(null) }

    val pendingWidgetScan by viewModel.pendingWidgetScan.collectAsState()
    LaunchedEffect(pendingWidgetScan) {
        if (pendingWidgetScan) {
            showScannerPopup = true
            viewModel.onWidgetScanConsumed()
        }
    }

    val pendingWidgetExperimentId by viewModel.pendingWidgetExperimentId.collectAsState()
    LaunchedEffect(pendingWidgetExperimentId, project) {
        val expId = pendingWidgetExperimentId
        val curProj = project
        if (!expId.isNullOrBlank() && curProj != null) {
            if (curProj.experiments.orEmpty().any { it.id == expId }) {
                viewModel.setSelectedTab(3)
                selectedExperimentId = expId
            }
            viewModel.onWidgetExperimentConsumed()
        }
    }
    
    var showShareDialog by remember { mutableStateOf(false) }
    var generatedShareCode by remember { mutableStateOf<String?>(null) }
    val selectedExperiment = remember(project, selectedExperimentId) {
        if (selectedExperimentId != null) project?.experiments?.find { it.id == selectedExperimentId } else null
    }
    
    val isWakeWordDetected by viewModel.isWakeWordDetected.collectAsState()
    val rmsAmplitude by viewModel.voiceRmsAmplitude.collectAsState()
    val activeTimers by viewModel.activeTimers.collectAsState()
    val maximizedTimerId by viewModel.maximizedTimerId.collectAsState()

    // Sync UI state with service running state
    LaunchedEffect(isServiceActive) {
        if (voiceModeEnabled != isServiceActive) {
            voiceModeEnabled = isServiceActive
        }
    }

    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (isGranted) {
                voiceModeEnabled = true
            } else {
                android.widget.Toast.makeText(context, "Sesli asistan için mikrofon izni gereklidir.", android.widget.Toast.LENGTH_LONG).show()
                voiceModeEnabled = false
            }
        }
    )

    val cameraPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (isGranted) {
                elHareketiAktif = true
                settingsManager.isHandGestureEnabled = true
            } else {
                android.widget.Toast.makeText(context, "El hareketi kontrolü için kamera izni gereklidir.", android.widget.Toast.LENGTH_LONG).show()
                elHareketiAktif = false
                settingsManager.isHandGestureEnabled = false
            }
        }
    )

    DisposableEffect(elHareketiAktif, lifecycleOwner) {
        if (elHareketiAktif) {
            val hasCameraPermission = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.CAMERA
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (hasCameraPermission) {
                gestManager.baslat(lifecycleOwner)
            } else {
                elHareketiAktif = false
                settingsManager.isHandGestureEnabled = false
            }
        } else {
            gestManager.durdur()
        }
        onDispose {
            gestManager.durdur()
        }
    }

    LaunchedEffect(elHareketiAktif) {
        if (!elHareketiAktif) return@LaunchedEffect
        gestManager.hareketAkisi.collect { hareket ->
            when (hareket) {
                com.labmate.app.logic.gesture.ElHareketi.SAG -> {
                    sonElHareketiMesaj = "👉 Sonraki Sekme"
                    viewModel.setSelectedTab((viewModel.lastSelectedTab + 1).coerceAtMost(6))
                }
                com.labmate.app.logic.gesture.ElHareketi.SOL -> {
                    sonElHareketiMesaj = "👈 Önceki Sekme"
                    viewModel.setSelectedTab((viewModel.lastSelectedTab - 1).coerceAtLeast(0))
                }
                com.labmate.app.logic.gesture.ElHareketi.YUKARI -> {
                    sonElHareketiMesaj = "👆 Dilüsyon / Hesap Sihirbazı"
                    showHesapSihirbazi = true
                }
                com.labmate.app.logic.gesture.ElHareketi.ASAGI -> {
                    sonElHareketiMesaj = "👇 Kapat / Geri"
                    if (showHesapSihirbazi) showHesapSihirbazi = false
                    else if (showManualTimerDialog) showManualTimerDialog = false
                }
                com.labmate.app.logic.gesture.ElHareketi.SABIT_EL -> {
                    sonElHareketiMesaj = "✋ Zamanlayıcı Ekle"
                    showManualTimerDialog = true
                }
                else -> {}
            }
            kotlinx.coroutines.delay(1400)
            sonElHareketiMesaj = null
        }
    }

    // Control Voice Service based on UI state
    LaunchedEffect(voiceModeEnabled) {
        val intent = Intent(context, VoiceAssistantService::class.java)
        if (voiceModeEnabled) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } else {
            context.stopService(intent)
        }
    }

    // Stop voice mode when leaving the screen
    DisposableEffect(Unit) {
        onDispose {
            if (voiceModeEnabled) {
                context.stopService(Intent(context, VoiceAssistantService::class.java))
            }
        }
    }

    val rippleScale by animateFloatAsState(
        targetValue = if (isWakeWordDetected) 1f + (rmsAmplitude.coerceIn(0f, 15f) / 10f) else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "RippleScale"
    )

    if (isInitializing || project == null) {
        if (!isInitializing && project == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    if (driveSyncState.calisiyor) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Senkronizasyon devam ediyor...", color = MaterialTheme.colorScheme.primary)
                    } else {
                        Text("Proje bulunamadı", color = MaterialTheme.colorScheme.onBackground)
                    }
                }
            }
        } else {
            SkeletonProjectDetailScreen(isExpanded = isExpanded)
        }
    } else {
        val currentProject = project!!
        Row(modifier = Modifier.fillMaxSize()) {
        // Navigation Rail for Tablets / Foldables (Expanded)
        if (isExpanded) {
            NavigationRail(
                containerColor = MaterialTheme.colorScheme.surface,
                header = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = "Geri", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp, androidx.compose.ui.Alignment.CenterVertically),
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                ) {
                    NavigationRailItem(
                        selected = selectedTab == 0,
                        onClick = { viewModel.setSelectedTab(0) },
                        icon = { Icon(Icons.Rounded.FolderOpen, contentDescription = androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_files)) },
                        label = { Text(androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_files)) }
                    )
                    NavigationRailItem(
                        selected = selectedTab == 1,
                        onClick = { viewModel.setSelectedTab(1) },
                        icon = { Icon(Icons.Rounded.FactCheck, contentDescription = androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_samples)) },
                        label = { Text(androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_samples)) }
                    )
                    NavigationRailItem(
                        selected = selectedTab == 2,
                        onClick = { viewModel.setSelectedTab(2) },
                        icon = { Icon(Icons.Rounded.AutoStories, contentDescription = androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_notebook)) },
                        label = { Text(androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_notebook)) }
                    )
                    NavigationRailItem(
                        selected = selectedTab == 3,
                        onClick = { viewModel.setSelectedTab(3) },
                        icon = { Icon(Icons.Rounded.Science, contentDescription = androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_experiments)) },
                        label = { Text(androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_experiments)) }
                    )
                    NavigationRailItem(
                        selected = selectedTab == 4,
                        onClick = { viewModel.setSelectedTab(4) },
                        icon = { Icon(Icons.Rounded.Biotech, contentDescription = androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_procedures)) },
                        label = { Text(androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_procedures)) }
                    )
                    NavigationRailItem(
                        selected = selectedTab == 5,
                        onClick = { viewModel.setSelectedTab(5) },
                        icon = { Icon(Icons.Rounded.Checklist, contentDescription = androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_tasks)) },
                        label = { Text(androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_tasks)) }
                    )
                    NavigationRailItem(
                        selected = selectedTab == 6,
                        onClick = { viewModel.setSelectedTab(6) },
                        icon = { Icon(Icons.Rounded.Inventory, contentDescription = androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_inventory)) },
                        label = { Text(androidx.compose.ui.res.stringResource(com.labmate.app.R.string.tab_inventory)) }
                    )
                }
            }
        }

        if (selectedExperiment != null) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                ExperimentDetailScreen(
                    project = currentProject,
                    experiment = selectedExperiment!!,
                    repository = repository,
                    onBack = { selectedExperimentId = null },
                    onProcedureClick = { idx -> 
                        selectedExperimentId = null
                        viewModel.setSelectedTab(4)
                        onProcedureClick(projectId, idx) 
                    },
                    onUpdateProject = { updatedProj ->
                        viewModel.updateProject(updatedProj)
                        // selectedExperiment automatically derives from the new project state
                    },
                    viewModel = viewModel
                )
            }
        } else {
            val screenWidthDp = LocalConfiguration.current.screenWidthDp
            Scaffold(
                modifier = Modifier.weight(1f).fillMaxHeight(),
            topBar = {
                TopAppBar(
                    title = {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = currentProject.ad,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Proje Görünümü",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        if (!isExpanded) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = "Geri", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    },
                    actions = {
                        var showMoreMenu by remember { mutableStateOf(false) }

                        // 1. Acil Durum Butonu (Safety Critical - her zaman doğrudan görünür)
                        IconButton(onClick = { showEmergencyDialog = true }) {
                            Icon(
                                Icons.Rounded.Warning,
                                contentDescription = "Acil Durum",
                                tint = Color(0xFFB00020)
                            )
                        }

                        // 2. Zamanlayıcı (Timer) Butonu
                        IconButton(onClick = { showManualTimerDialog = true }) {
                            Icon(
                                Icons.Rounded.Timer,
                                contentDescription = "Zamanlayıcı Ekle",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        // 3. Hesap Makinası / Dilüsyon & Molarite Sihirbazı (Timer'ın hemen yanında)
                        IconButton(onClick = { showHesapSihirbazi = true }) {
                            Icon(
                                Icons.Rounded.Calculate,
                                contentDescription = "Dilüsyon ve Hesap Sihirbazı",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        // Kalan tüm işlemler dik 3-nokta (MoreVert) menüsünde toplanır
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(
                                    Icons.Rounded.MoreVert,
                                    contentDescription = "Diğer İşlemler",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (elHareketiAktif) "El Hareketi Kontrolü: Açık"
                                            else "El Hareketi Kontrolünü Aç"
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.FrontHand,
                                            null,
                                            tint = if (elHareketiAktif) Color(0xFF00BFA5) else MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        if (elHareketiAktif) {
                                            elHareketiAktif = false
                                            settingsManager.isHandGestureEnabled = false
                                        } else {
                                            val hasCameraPermission = androidx.core.content.ContextCompat.checkSelfPermission(
                                                context,
                                                android.Manifest.permission.CAMERA
                                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                            if (hasCameraPermission) {
                                                elHareketiAktif = true
                                                settingsManager.isHandGestureEnabled = true
                                            } else {
                                                cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
                                            }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("El Hareketi Kalibrasyonu / Eğitimi") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.PanTool, null, tint = MaterialTheme.colorScheme.primary)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showElHareketiEgitim = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (voiceModeEnabled) "Sesli Asistan: Açık"
                                            else "Sesli Asistanı Aç"
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            if (voiceModeEnabled) Icons.Rounded.Mic else Icons.Rounded.MicNone,
                                            null,
                                            tint = if (voiceModeEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        if (!settingsManager.isVoiceSetupCompleted) {
                                            onVoiceSetupClick()
                                        } else {
                                            if (voiceModeEnabled) {
                                                voiceModeEnabled = false
                                            } else {
                                                val hasMicPermission = androidx.core.content.ContextCompat.checkSelfPermission(
                                                    context,
                                                    android.Manifest.permission.RECORD_AUDIO
                                                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                                if (hasMicPermission) {
                                                    voiceModeEnabled = true
                                                } else {
                                                    permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                                                }
                                            }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Barkod / QR Tara") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.QrCodeScanner, null, tint = MaterialTheme.colorScheme.primary)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showScannerPopup = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("İşlem Geçmişi (Audit)") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.primary)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onAuditLogsClick(projectId, project?.ad ?: "")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Projeyi Paylaş") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Share, null, tint = MaterialTheme.colorScheme.primary)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showShareDialog = true
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
            },
            bottomBar = {
                if (!isExpanded) {
                    val tabItems = remember {
                        listOf(
                            Triple(0, com.labmate.app.R.string.tab_files, Icons.Rounded.FolderOpen),
                            Triple(1, com.labmate.app.R.string.tab_samples, Icons.Rounded.FactCheck),
                            Triple(2, com.labmate.app.R.string.tab_notebook, Icons.Rounded.AutoStories),
                            Triple(3, com.labmate.app.R.string.tab_experiments, Icons.Rounded.Science),
                            Triple(4, com.labmate.app.R.string.tab_procedures, Icons.Rounded.Biotech),
                            Triple(5, com.labmate.app.R.string.tab_tasks, Icons.Rounded.Checklist),
                            Triple(6, com.labmate.app.R.string.tab_inventory, Icons.Rounded.Inventory)
                        )
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                        border = androidx.compose.foundation.BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    ) {
                        ScrollableTabRow(
                            selectedTabIndex = selectedTab,
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.primary,
                            edgePadding = 8.dp,
                            divider = {},
                            indicator = { tabPositions ->
                                if (selectedTab in tabPositions.indices) {
                                    TabRowDefaults.SecondaryIndicator(
                                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                                        color = MaterialTheme.colorScheme.primary,
                                        height = 3.dp
                                    )
                                }
                            }
                        ) {
                            tabItems.forEach { (index, titleRes, icon) ->
                                val isSelected = selectedTab == index
                                Tab(
                                    selected = isSelected,
                                    onClick = { viewModel.setSelectedTab(index) },
                                    icon = {
                                        Icon(
                                            icon,
                                            contentDescription = androidx.compose.ui.res.stringResource(titleRes),
                                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    },
                                    text = {
                                        Text(
                                            text = androidx.compose.ui.res.stringResource(titleRes),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 11.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            Box(modifier = Modifier.padding(padding).fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    AnimatedVisibility(
                        visible = driveSyncState.calisiyor,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            tonalElevation = 2.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Senkronizasyon devam ediyor...",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = elHareketiAktif,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = Color(0xFF00BFA5).copy(alpha = 0.14f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.FrontHand,
                                        contentDescription = null,
                                        tint = Color(0xFF00897B),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = sonElHareketiMesaj ?: "🖐 El Hareketi Kontrolü Aktif (Sağ/Sol: Sekme • Yukarı: Hesap • Sabit: Sayaç)",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF00695C),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        elHareketiAktif = false
                                        settingsManager.isHandGestureEnabled = false
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(26.dp)
                                ) {
                                    Text("Kapat", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00695C))
                                }
                            }
                        }
                    }

                    AnimatedContent(
                        modifier = Modifier.weight(1f),
                        targetState = selectedTab,
                        transitionSpec = {
                            if (targetState > initialState) {
                                (slideInHorizontally { width -> width } + fadeIn()).togetherWith(slideOutHorizontally { width -> -width } + fadeOut())
                            } else {
                                (slideInHorizontally { width -> -width } + fadeIn()).togetherWith(slideOutHorizontally { width -> width } + fadeOut())
                            }.using(SizeTransform(clip = false))
                        },
                        label = "TabTransition"
                    ) { targetTab ->
                        when (targetTab) {
                            0 -> FileTab(
                                currentProject,
                                repository,
                                onFileClick = { fid -> onFileClick(projectId, fid) },
                                onUpdate = { viewModel.updateProject(it) },
                                onSampleMasterPicker = { viewModel.setSelectedTab(1) },
                                onOpenFile = { fid -> onFileClick(projectId, fid) }
                            )
                            1 -> SampleMasterTab(currentProject, onUpdate = { viewModel.updateProject(it) }, onSampleClick = { selectedSampleForHub = it })
                            2 -> NotebookTab(currentProject, onUpdate = { viewModel.updateProject(it) }, onNoteClick = { idx -> onNoteClick(projectId, idx) })
                            3 -> com.labmate.app.ui.components.ExperimentsTab(currentProject, onUpdate = { viewModel.updateProject(it) }, onExperimentClick = { selectedExperimentId = it.id }, onDeleteExperiment = { viewModel.deleteExperiment(currentProject.id, it) })
                            4 -> ProcedureTab(currentProject, repository, onProcedureClick = { idx -> onProcedureClick(projectId, idx) }, onUpdate = { viewModel.updateProject(it) })
                            5 -> TodoTab(currentProject, repository, onUpdate = { viewModel.updateProject(it) }, onProcedurePicker = { viewModel.setSelectedTab(4) }, onTodoClick = { tid -> onTodoClick(projectId, tid) }, atamaAdaylari = atamaAdaylari, kendiAdim = kendiAdimKullanici)
                            6 -> InventoryTab(currentProject, repository, onUpdate = { viewModel.updateProject(it) })
                        }
                    }
                }

                GlobalScannerHub(
                    project = currentProject,
                    showScannerPopup = showScannerPopup,
                    onDismissScannerPopup = { showScannerPopup = false },
                    selectedSampleForHub = selectedSampleForHub,
                    onSampleSelected = { selectedSampleForHub = it },
                    onNoteClick = { idx -> onNoteClick(projectId, idx) },
                    onUpdateProject = { viewModel.updateProject(it) }
                )

                // Active Timers List
                if (activeTimers.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .align(androidx.compose.ui.Alignment.BottomStart)
                            .padding(bottom = if (!isExpanded) 16.dp else 32.dp, end = 88.dp)
                            .fillMaxWidth()
                            .height(64.dp),
                        color = Color.Transparent
                    ) {
                        LazyRow(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            items(activeTimers.size) { i ->
                                TimerChip(
                                    timer = activeTimers[i],
                                    onClick = { viewModel.maximizeTimer(activeTimers[i].id) },
                                    onDismiss = { viewModel.stopTimer(activeTimers[i].id) }
                                )
                            }
                        }
                    }
                }

                // Full Screen Timer Overlay
                maximizedTimerId?.let { id ->
                    activeTimers.find { it.id == id }?.let { timer ->
                        FullScreenTimerView(
                            timer = timer,
                            onMinimize = { viewModel.maximizeTimer(null) },
                            onStop = { viewModel.stopTimer(timer.id) }
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = voiceModeEnabled,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                    modifier = Modifier
                        .align(androidx.compose.ui.Alignment.BottomEnd)
                        .padding(bottom = 88.dp, end = 16.dp)
                ) {
                    Box(
                        contentAlignment = androidx.compose.ui.Alignment.Center,
                        modifier = Modifier.pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (voiceModeEnabled) {
                                    val forceIntent = Intent(context, VoiceAssistantService::class.java).apply {
                                        putExtra("FORCE_LISTEN", true)
                                    }
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                        context.startForegroundService(forceIntent)
                                    } else {
                                        context.startService(forceIntent)
                                    }
                                }
                                
                                waitForUpOrCancellation()
                                if (voiceModeEnabled) {
                                    val stopIntent = Intent(context, VoiceAssistantService::class.java).apply {
                                        putExtra("STOP_LISTENING", true)
                                    }
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                        context.startForegroundService(stopIntent)
                                    } else {
                                        context.startService(stopIntent)
                                    }
                                }
                            }
                        }
                    ) {
                        // Ripple Effect
                        if (isWakeWordDetected) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .graphicsLayer {
                                        scaleX = rippleScale
                                        scaleY = rippleScale
                                        alpha = 0.5f
                                    }
                                    .background(
                                        if (rmsAmplitude > 5f) Color.Red.copy(alpha = 0.3f) else Color.Blue.copy(alpha = 0.3f),
                                        CircleShape
                                    )
                                    .border(2.dp, if (rmsAmplitude > 5f) Color.Red else Color.Blue, CircleShape)
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = if (isWakeWordDetected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                            tonalElevation = 8.dp,
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = if (isWakeWordDetected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showManualTimerDialog) {
        var timerName by remember { mutableStateOf("") }
        var minutes by remember { mutableStateOf("") }
        var seconds by remember { mutableStateOf("") }
        val hizliSureler = remember { listOf(1, 5, 10, 15, 25, 30, 60) }

        AlertDialog(
            onDismissRequest = { showManualTimerDialog = false },
            title = { Text("Zamanlayıcı Ekle") },
            text = {
                Column {
                    OutlinedTextField(
                        value = timerName,
                        onValueChange = { timerName = it },
                        label = { Text("Zamanlayıcı Adı") },
                        placeholder = { Text("Örn: İnkübasyon") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Hızlı Dakika Seçimi:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        items(hizliSureler.size) { idx ->
                            val dk = hizliSureler[idx]
                            AssistChip(
                                onClick = {
                                    minutes = dk.toString()
                                    seconds = "0"
                                },
                                label = { Text("${dk}dk") }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row {
                        OutlinedTextField(
                            value = minutes,
                            onValueChange = { if (it.length <= 3) minutes = it.filter { c -> c.isDigit() } },
                            label = { Text("Dk") },
                            modifier = Modifier.weight(1f),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedTextField(
                            value = seconds,
                            onValueChange = { if (it.length <= 2) seconds = it.filter { c -> c.isDigit() } },
                            label = { Text("Sn") },
                            modifier = Modifier.weight(1f),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val m = minutes.toIntOrNull() ?: 0
                    val s = seconds.toIntOrNull() ?: 0
                    val total = (m * 60) + s
                    if (total > 0) {
                        viewModel.startTimer(timerName.trim(), total)
                        showManualTimerDialog = false
                    }
                }) {
                    Text("Başlat")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualTimerDialog = false }) {
                    Text("İptal")
                }
            }
        )
    }

    // ── ACİL DURUM DİYALOĞU ─────────────────────────────────────────
    if (showShareDialog) {
        var friendEmail by remember { mutableStateOf("") }
        var isSharing by remember { mutableStateOf(false) }
        var shareError by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        
        AlertDialog(
            onDismissRequest = { 
                if (!isSharing) {
                    showShareDialog = false 
                    generatedShareCode = null
                    shareError = null
                }
            },
            title = { Text("Projeyi Paylaş", color = MaterialTheme.colorScheme.primary) },
            text = {
                Column {
                    if (generatedShareCode == null) {
                        Text("Arkadaşınızın e-posta adresini girin:", color = MaterialTheme.colorScheme.onSurface)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = friendEmail,
                            onValueChange = {
                                friendEmail = it
                                shareError = null
                            },
                            placeholder = { Text("ornek@gmail.com") },
                            enabled = !isSharing,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (isSharing) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Drive klasörü ve erişim anahtarı hazırlanıyor...", fontSize = 12.sp)
                            }
                        }
                        if (shareError != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(shareError!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        }
                    } else {
                        Text("Aşağıdaki katılım kodunu arkadaşınıza gönderin. Hem masaüstü hem mobil uygulamada 'Paylaşılan Projeye Katıl' ekranında kullanılabilir:", color = MaterialTheme.colorScheme.tertiary, fontSize = 12.sp)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = generatedShareCode ?: "",
                            onValueChange = {},
                            readOnly = true,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = androidx.compose.ui.text.TextStyle(fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        )
                    }
                }
            },
            confirmButton = {
                if (generatedShareCode == null) {
                    Button(
                        enabled = !isSharing && friendEmail.isNotBlank(),
                        onClick = {
                            scope.launch {
                                isSharing = true
                                shareError = null
                                val sonuc = viewModel.projeyiPaylas(projectId, friendEmail)
                                isSharing = false
                                sonuc.fold(
                                    onSuccess = { kod ->
                                        generatedShareCode = kod
                                    },
                                    onFailure = { err ->
                                        shareError = err.message ?: "Paylaşım sırasında hata oluştu."
                                    }
                                )
                            }
                        }
                    ) {
                        Text("Kod Üret")
                    }
                } else {
                    Button(onClick = { 
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        val clip = android.content.ClipData.newPlainText("Katılım Kodu", generatedShareCode)
                        clipboard.setPrimaryClip(clip)
                        android.widget.Toast.makeText(context, "Kopyalandı!", android.widget.Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Kopyala")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isSharing,
                    onClick = { 
                        showShareDialog = false 
                        generatedShareCode = null
                        shareError = null
                    }
                ) { Text("Kapat") }
            }
        )
    }

    if (showEmergencyDialog) {
        var emergencyTitle by remember { mutableStateOf("") }
        var emergencyDescription by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showEmergencyDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(
                    Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = Color(0xFFB00020),
                    modifier = Modifier.size(40.dp)
                )
            },
            title = {
                Text(
                    "ACİL DURUM / KARANTİNA",
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFB00020)
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = emergencyTitle,
                        onValueChange = { emergencyTitle = it },
                        label = { Text("Başlık") },
                        placeholder = { Text("Örn: Kimyasal Sızıntı") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFFB00020),
                            focusedLabelColor = Color(0xFFB00020)
                        )
                    )
                    OutlinedTextField(
                        value = emergencyDescription,
                        onValueChange = { emergencyDescription = it },
                        label = { Text("Açıklama") },
                        placeholder = { Text("Olayın detaylarını yazın...") },
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        maxLines = 5,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFFB00020),
                            focusedLabelColor = Color(0xFFB00020)
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (emergencyTitle.isNotBlank()) {
                            viewModel.createEmergencyAlert(
                                projectId,
                                emergencyTitle.trim(),
                                emergencyDescription.trim()
                            )
                            showEmergencyDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFB00020)
                    )
                ) {
                    Icon(Icons.Rounded.Warning, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ALARM VER", fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmergencyDialog = false }) {
                    Text("İptal")
                }
            }
        )
    }

    if (showHesapSihirbazi) {
        val baslangicRxn = remember(project) {
            val ornekSayisi = project?.samples?.size ?: 0
            if (ornekSayisi > 0) ornekSayisi else 10
        }
        com.labmate.app.ui.components.HesapSihirbaziDialog(
            varsayilanReaksiyonSayisi = baslangicRxn,
            onDismiss = { showHesapSihirbazi = false },
            onLabDefterineEkle = { notMetni ->
                viewModel.addNotebookEntry(projectId, notMetni, null)
                showHesapSihirbazi = false
                android.widget.Toast.makeText(context, "Hesaplama reçetesi laboratuvar defterine eklendi.", android.widget.Toast.LENGTH_SHORT).show()
            },
            onProsedureAdimEkle = { maddeAd, miktar, birim ->
                val aktifProsedur = project?.procedures?.firstOrNull()
                if (aktifProsedur != null && project != null) {
                    aktifProsedur.protocolSteps.add(
                        com.labmate.app.data.ProcedureStep(
                            type = "ADD_SUBSTANCE",
                            action = "$maddeAd ekle",
                            description = "$maddeAd ekle ($miktar $birim)",
                            substanceName = maddeAd,
                            amount = "$miktar $birim"
                        )
                    )
                    viewModel.updateProject(currentProject)
                    android.widget.Toast.makeText(context, "'${aktifProsedur.ad}' prosedürüne adım eklendi.", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    viewModel.addNotebookEntry(projectId, "### ➕ Madde Ekleme Reçetesi\n- Madde: $maddeAd\n- Miktar: $miktar $birim", null)
                    android.widget.Toast.makeText(context, "Prosedür bulunamadığı için laboratuvar defterine kaydedildi.", android.widget.Toast.LENGTH_SHORT).show()
                }
                showHesapSihirbazi = false
            }
        )
    }

    if (showElHareketiEgitim) {
        com.labmate.app.ui.components.ElHareketiEgitimDialog(
            onDismiss = { showElHareketiEgitim = false }
        )
    }
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkeletonProjectDetailScreen(isExpanded: Boolean) {
    val infiniteTransition = rememberInfiniteTransition(label = "skeleton")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )

    Row(modifier = Modifier.fillMaxSize()) {
        if (isExpanded) {
            Box(modifier = Modifier.width(80.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface))
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Box(modifier = Modifier.height(24.dp).width(150.dp).background(Color.Gray.copy(alpha = alpha), CircleShape))
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(modifier = Modifier.height(12.dp).width(100.dp).background(Color.Gray.copy(alpha = alpha), CircleShape))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
            },
            bottomBar = {
                if (!isExpanded) {
                    Box(modifier = Modifier.fillMaxWidth().height(80.dp).background(MaterialTheme.colorScheme.surface))
                }
            }
        ) { padding ->
            Column(modifier = Modifier.padding(padding).padding(16.dp)) {
                repeat(5) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(80.dp)
                            .padding(vertical = 8.dp)
                            .background(Color.Gray.copy(alpha = alpha), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    )
                }
            }
        }
    }
}
