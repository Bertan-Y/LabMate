package com.labmate.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.lifecycle.viewmodel.compose.viewModel
import com.labmate.app.data.*
import com.labmate.app.logic.ErlenKulturMantigi
import com.labmate.app.logic.InventoryStore
import com.labmate.app.ui.components.ProcedureTab
import com.labmate.app.ui.components.erlen.BesiyeriKaynakSecici
import com.labmate.app.ui.components.erlen.ERLEN_KAPASITE_ONAYARLARI
import com.labmate.app.ui.components.erlen.ErlenSetupViewer
import com.labmate.app.ui.components.erlen.SeciliBesiyeriKaynak
import com.labmate.app.ui.components.hacimMetni
import com.labmate.app.ui.components.miktarDogrulamaHatasi
import com.labmate.app.ui.components.parseMiktarMetni
import com.labmate.app.ui.components.petri.HAZIR_PETRI_BESIYERLERI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.labmate.app.ui.viewmodel.LabMateViewModel
import com.labmate.app.ui.viewmodel.WellFormat
import com.labmate.app.ui.viewmodel.SelectionMode
import com.labmate.app.ui.viewmodel.BottleEntry
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExperimentDetailScreen(
    project: Project,
    experiment: Experiment,
    repository: LabMateRepository,
    onBack: () -> Unit,
    onProcedureClick: (Int) -> Unit,
    onUpdateProject: (Project) -> Unit,
    viewModel: LabMateViewModel = viewModel()
) {
    var selectedSubTab by remember { mutableStateOf(0) } // 0: Genel Bilgiler, 1: Düzenekler, 2: Prosedürler, 3: Deney Defteri, 4: Sapmalar
    var showAddNoteDialog by remember { mutableStateOf(false) }
    var showAddSampleDialog by remember { mutableStateOf(false) }
    var editingSampleInExp by remember { mutableStateOf<SampleMaster?>(null) }
    var sampleToUnlinkFromExp by remember { mutableStateOf<SampleMaster?>(null) }
    var showAddSapmaDialog by remember { mutableStateOf(false) }
    var sapmaToDelete by remember { mutableStateOf<com.labmate.app.data.ProtokolSapmasi?>(null) }
    var showHesapSihirbazi by remember { mutableStateOf(false) }
    
    // Düzenekler için State'ler
    val showCreateSetupDialog by viewModel.showAddSetupDialog.collectAsState()
    val setupFiles by viewModel.setups.collectAsState()
    // Madde 5 — tube popup ölçüm bölümü container'dan tazelik (LabState.olcumler).
    val labState by viewModel.labState.collectAsState()

    LaunchedEffect(project, experiment) {
        viewModel.loadSetups(project, experiment)
    }
    var activeSetupFile by remember { mutableStateOf<ProjectFile?>(null) }
    var activeSetupFileIsNew by remember { mutableStateOf(false) }
    var selectedTubeSlot by remember { mutableStateOf<WellData?>(null) }
    var showTubeSlotDialog by remember { mutableStateOf(false) }

    val newlyCreatedSetup by viewModel.newlyCreatedSetup.collectAsState()
    LaunchedEffect(newlyCreatedSetup) {
        newlyCreatedSetup?.let { file ->
            activeSetupFile = file
            activeSetupFileIsNew = true
            val safeContainer = file.experimentSetupContainer ?: com.labmate.app.data.ExperimentSetupContainer(setupType = "MICROPLATE", plateType = com.labmate.app.data.PlateType.WELL_96, wells = emptyMap())
            viewModel.loadLabState(safeContainer)
            viewModel.clearNewlyCreatedSetup()
        }
    }

    // Düzenek detayı aktifse kendi Scaffold'una sahip tam ekran bileşen göster
    if (activeSetupFile != null) {
        // Canlı tazelik: petri/inkübasyon yazımları `_setups`'ı tazeler → detay
        // her zaman projedeki güncel container'ı okur (eski snapshot bayatlamaz).
        val guncelSetupFile = setupFiles.find { it.id == activeSetupFile!!.id } ?: activeSetupFile!!
        ExperimentSetupDetailScreen(
            experiment = experiment,
            project = project,
            setupFile = guncelSetupFile,
            viewModel = viewModel,
            onBack = { activeSetupFile = null },
            onProcedureClick = onProcedureClick,
            onUpdateProject = onUpdateProject
        )
        return
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            experiment.ad,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "Deney Paneli | Durum: ${experiment.durum.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = "Geri", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                actions = {
                    IconButton(onClick = { showHesapSihirbazi = true }) {
                        Icon(Icons.Rounded.Calculate, contentDescription = "Hesap Sihirbazı", tint = MaterialTheme.colorScheme.primary)
                    }
                    // Durum Değiştirme Menüsü
                    var statusExpanded by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { statusExpanded = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Durum Değiştir", tint = MaterialTheme.colorScheme.primary)
                        }
                        DropdownMenu(
                            expanded = statusExpanded,
                            onDismissRequest = { statusExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Aktif Yap (ACTIVE)") },
                                onClick = {
                                    val updatedExp = experiment.copy(durum = ExperimentStatus.ACTIVE)
                                    val updatedList = java.util.concurrent.CopyOnWriteArrayList(project.experiments.map { if (it.id == experiment.id) updatedExp else it })
                                    onUpdateProject(project.copy(experiments = updatedList))
                                    statusExpanded = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Tamamlandı İşaretle (FINISHED)") },
                                onClick = {
                                    val updatedExp = experiment.copy(durum = ExperimentStatus.FINISHED)
                                    val updatedList = java.util.concurrent.CopyOnWriteArrayList(project.experiments.map { if (it.id == experiment.id) updatedExp else it })
                                    onUpdateProject(project.copy(experiments = updatedList))
                                    statusExpanded = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("İptal Et (CANCELLED)") },
                                onClick = {
                                    val updatedExp = experiment.copy(durum = ExperimentStatus.CANCELLED)
                                    val updatedList = java.util.concurrent.CopyOnWriteArrayList(project.experiments.map { if (it.id == experiment.id) updatedExp else it })
                                    onUpdateProject(project.copy(experiments = updatedList))
                                    statusExpanded = false
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                NavigationBarItem(
                    selected = selectedSubTab == 0,
                    onClick = { selectedSubTab = 0 },
                    icon = { Icon(Icons.Rounded.Dashboard, contentDescription = "Genel Bilgiler") },
                    label = { Text("Genel Bilgiler", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                NavigationBarItem(
                    selected = selectedSubTab == 1,
                    onClick = { selectedSubTab = 1 },
                    icon = { Icon(Icons.Rounded.PrecisionManufacturing, contentDescription = "Düzenekler") },
                    label = { Text("Düzenekler", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                NavigationBarItem(
                    selected = selectedSubTab == 2,
                    onClick = { selectedSubTab = 2 },
                    icon = { Icon(Icons.Rounded.Biotech, contentDescription = "Prosedürler") },
                    label = { Text("Prosedürler", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                NavigationBarItem(
                    selected = selectedSubTab == 3,
                    onClick = { selectedSubTab = 3 },
                    icon = { Icon(Icons.Rounded.AutoStories, contentDescription = "Deney Defteri") },
                    label = { Text("Deney Defteri", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                NavigationBarItem(
                    selected = selectedSubTab == 4,
                    onClick = { selectedSubTab = 4 },
                    icon = {
                        val sapmaSayisi = experiment.sapmalar.size
                        if (sapmaSayisi > 0) {
                            BadgedBox(badge = { Badge { Text("$sapmaSayisi") } }) {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = "Sapmalar")
                            }
                        } else {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = "Sapmalar")
                        }
                    },
                    label = { Text("Sapmalar", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedSubTab) {
                0 -> {
                    // GENEL BİLGİLER DASHBOARD — Tek LazyColumn hiyerarşisi
                    val expSamples = project.samples.filter { experiment.sampleIds.contains(it.sampleId) }

                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            // Header
                            item {
                                Text(
                                    "Genel Bilgiler",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }

                            // Genel Bilgiler Kartı — kaydırıldıkça yukarı kayar
                            item {
                                ElevatedCard(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    elevation = CardDefaults.elevatedCardElevation(defaultElevation = 4.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text("Proje Detayları", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Divider(color = MaterialTheme.colorScheme.outlineVariant)
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Proje Başlangıç:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(project.baslangic, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Deney Başlangıç:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(experiment.baslangicZamani, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Planlanan Bitiş:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(experiment.planlananBitis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Araştırmacılar:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(experiment.arastirmacilar.joinToString(", "), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        }
                                        if (!experiment.sorumlu.isNullOrBlank()) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Deney Sorumlusu:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(experiment.sorumlu!!, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                                            }
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("Durum:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Surface(
                                                shape = RoundedCornerShape(percent = 50),
                                                color = if (experiment.durum == ExperimentStatus.ACTIVE) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                                            ) {
                                                Text(
                                                    text = experiment.durum.name,
                                                    color = if (experiment.durum == ExperimentStatus.ACTIVE) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(20.dp))
                            }

                            // Haftalık Deney Planlayıcı Kartı (Deney Anasayfası)
                            item {
                                val userEmail by viewModel.userEmail.collectAsState()
                                val kendiAdim = remember(project) { viewModel.kendiAdim(project) }
                                val atamaAdaylari = remember(project) { viewModel.atanabilirKisiler(project) }
                                com.labmate.app.ui.components.WeeklyExperimentPlannerCard(
                                    project = project,
                                    experiment = experiment,
                                    kendiAdim = kendiAdim,
                                    kullaniciEmail = repository.currentUserEmail ?: userEmail.orEmpty(),
                                    atamaAdaylari = atamaAdaylari,
                                    onUpdateProject = onUpdateProject,
                                    onProcedureClick = onProcedureClick
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                            }

                            // Örnek Bağlama başlık satırı
                            item {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Kullanılan Örnekler", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    FilledTonalButton(onClick = { showAddSampleDialog = true }) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Örnek Bağla")
                                    }
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                            }

                            // Örnek listesi veya boş ekran
                            if (expSamples.isEmpty()) {
                                item {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Rounded.Science, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
                                            Spacer(modifier = Modifier.height(16.dp))
                                            Text("Bu deney için henüz veri eklenmemiş", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(modifier = Modifier.height(24.dp))
                                            Button(onClick = { showAddSampleDialog = true }) {
                                                Icon(Icons.Rounded.Add, contentDescription = null)
                                                Spacer(Modifier.width(8.dp))
                                                Text("Yeni Ekle")
                                            }
                                        }
                                    }
                                }
                            } else {
                                items(expSamples, key = { it.sampleId }) { sample ->
                                    ElevatedCard(
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp)) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Rounded.Science, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(12.dp))
                                            }
                                            Spacer(modifier = Modifier.width(16.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(sample.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                if (!sample.processNote.isNullOrBlank()) {
                                                    Text(
                                                        sample.processNote!!,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Text(
                                                    "Kod: ${experiment.etkinOrnekKodu(sample)} • Miktar: ${sample.amount} ${sample.unit}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    "Matris: ${sample.customFields["Matris"] ?: "Belirtilmemiş"} | Parti: ${sample.customFields["Parti"] ?: "Belirtilmemiş"}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            IconButton(onClick = { editingSampleInExp = sample }) {
                                                Icon(Icons.Rounded.Edit, contentDescription = "Örneği Düzenle", tint = MaterialTheme.colorScheme.primary)
                                            }
                                            IconButton(onClick = { sampleToUnlinkFromExp = sample }) {
                                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Deneyden Kaldır", tint = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    // DÜZENEKLER LİSTESİ
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (setupFiles.isEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Rounded.PrecisionManufacturing, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
                                Spacer(Modifier.height(16.dp))
                                Text("Bu deney için henüz veri eklenmemiş", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(24.dp))
                                Button(
                                    onClick = { viewModel.setShowAddSetupDialog(true) }
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Yeni Ekle")
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                item {
                                    Text("Düzenekler", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.height(16.dp))
                                }
                                items(setupFiles, key = { it.id }) { file ->
                                    val cnt = file.experimentSetupContainer ?: com.labmate.app.data.ExperimentSetupContainer(setupType = "MICROPLATE", plateType = com.labmate.app.data.PlateType.WELL_96, wells = emptyMap())
                                    val isPetri = cnt.setupType == "PETRI" || file.name.endsWith(".petri", ignoreCase = true)
                                    val isErlen = cnt.setupType == "ERLEN" || file.name.endsWith(".erlen", ignoreCase = true)
                                    val isBottle = cnt.setupType == "BOTTLE" || file.name.endsWith(".bottle", ignoreCase = true)
                                    val isMicroplate = !isPetri && !isErlen && !isBottle && cnt.setupType != "TUBERACK"
                                    
                                    var showDeleteDialogForFile by remember { mutableStateOf(false) }
                                    
                                    if (showDeleteDialogForFile) {
                                        AlertDialog(
                                            onDismissRequest = { showDeleteDialogForFile = false },
                                            title = { Text("Düzeneği Sil") },
                                            text = { Text("Bu deney düzeneğini silmek istediğinize emin misiniz? Bu işlem geri alınamaz.") },
                                            confirmButton = {
                                                Button(
                                                    onClick = {
                                                        showDeleteDialogForFile = false
                                                        viewModel.deleteSetup(project, experiment, file)
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                                ) {
                                                    Text("Evet")
                                                }
                                            },
                                            dismissButton = {
                                                TextButton(onClick = { showDeleteDialogForFile = false }) {
                                                    Text("İptal")
                                                }
                                            }
                                        )
                                    }

                                    ElevatedCard(
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
                                        modifier = Modifier.fillMaxWidth().combinedClickable(
                                            onClick = {
                                                activeSetupFile = file
                                                activeSetupFileIsNew = false
                                                val safeContainer = file.experimentSetupContainer ?: com.labmate.app.data.ExperimentSetupContainer(setupType = "MICROPLATE", plateType = com.labmate.app.data.PlateType.WELL_96, wells = emptyMap())
                                                viewModel.loadLabState(safeContainer)
                                            },
                                            onLongClick = {
                                                showDeleteDialogForFile = true
                                            }
                                        )
                                    ) {
                                        Column(modifier = Modifier.padding(20.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Surface(
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                                    modifier = Modifier.size(48.dp)
                                                ) {
                            Icon(
                                when {
                                    isPetri -> Icons.Rounded.Biotech
                                    isErlen -> Icons.Rounded.LocalDrink
                                    isBottle -> Icons.Rounded.WaterDrop
                                    isMicroplate -> Icons.Rounded.GridView
                                    else -> Icons.Rounded.Science
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            val subLabel = when {
                                isPetri -> "Petri Grubu · ${cnt.petris?.size ?: 0} petri"
                                isErlen -> {
                                    val erlenler = cnt.erlens ?: emptyList()
                                    val toplamMl = erlenler.sumOf { ErlenKulturMantigi.toplamHacimMl(it) }
                                    "Erlen Kültür · ${erlenler.size} erlen · ${hacimMetni(toplamMl)} mL"
                                }
                                isBottle -> "Şişe · ${hacimMetni(cnt.volumeMl)} mL"
                                isMicroplate -> "Mikroplaka · ${cnt.plateType?.name ?: "Bilinmiyor"}"
                                else -> "Tüp Rack · ${cnt.tubes?.size ?: 0} tüp"
                            }
                                                    Text(subLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    if (!cnt.location.isNullOrBlank() || !cnt.incubationConditions.isNullOrBlank()) {
                                                        Spacer(Modifier.height(6.dp))
                                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                            if (!cnt.location.isNullOrBlank()) {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                                ) {
                                                                    Icon(
                                                                        Icons.Rounded.LocationOn,
                                                                        contentDescription = null,
                                                                        tint = MaterialTheme.colorScheme.primary,
                                                                        modifier = Modifier.size(14.dp)
                                                                    )
                                                                    Text(
                                                                        cnt.location!!,
                                                                        style = MaterialTheme.typography.labelSmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis
                                                                    )
                                                                }
                                                            }
                                                            if (!cnt.incubationConditions.isNullOrBlank()) {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                                ) {
                                                                    Icon(
                                                                        Icons.Rounded.Thermostat,
                                                                        contentDescription = null,
                                                                        tint = Color(0xFFD85A30),
                                                                        modifier = Modifier.size(14.dp)
                                                                    )
                                                                    Text(
                                                                        cnt.incubationConditions!!,
                                                                        style = MaterialTheme.typography.labelSmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                IconButton(
                                                    onClick = { showDeleteDialogForFile = true },
                                                    modifier = Modifier.size(36.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.DeleteOutline,
                                                        contentDescription = "Düzeneği Sil",
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(percent = 50),
                                                    color = MaterialTheme.colorScheme.primaryContainer
                                                ) {
                                                    Text("Açık", color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Spacer(Modifier.height(16.dp))
                                            Divider(color = MaterialTheme.colorScheme.outlineVariant)
                                            Spacer(Modifier.height(12.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                                                Column {
                                                    Text("Araştırmacı", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    Text(experiment.arastirmacilar.firstOrNull() ?: "—", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                                }
                                                Column {
                                                    Text("Başlangıç", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    Text(experiment.baslangicZamani, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            FloatingActionButton(
                                onClick = { viewModel.setShowAddSetupDialog(true) },
                                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                                containerColor = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Yeni Düzenek", tint = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                }
                2 -> {
                    // PROSEDÜRLER (Deneye Özel)
                    var showImportDialog by remember { mutableStateOf(false) }
                    val expProcedures = project.procedures.mapIndexed { index, proc -> index to proc }.filter { (_, proc) ->
                        proc.experimentId == experiment.id || experiment.procedureIds.contains(proc.id)
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Text("Prosedürler", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(16.dp))
                            if (expProcedures.isEmpty()) {
                                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.Biotech, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text("Bu deney için henüz veri eklenmemiş", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(modifier = Modifier.height(24.dp))
                                        Button(onClick = { 
                                            val newProc = Procedure(
                                                ad = "Yeni Deney Prosedürü",
                                                adimlar = "",
                                                malzemeler = java.util.concurrent.CopyOnWriteArrayList(),
                                                experimentId = experiment.id
                                            )
                                            val updatedProcs = java.util.concurrent.CopyOnWriteArrayList(project.procedures).apply { add(newProc) }
                                            onUpdateProject(project.copy(procedures = updatedProcs))
                                            onProcedureClick(updatedProcs.size - 1)
                                        }) {
                                            Icon(Icons.Rounded.Add, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Yeni Ekle")
                                        }
                                    }
                                }
                            } else {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    items(expProcedures, key = { it.first }) { (originalIndex, proc) ->
                                        ElevatedCard(
                                            modifier = Modifier.fillMaxWidth().clickable { onProcedureClick(originalIndex) },
                                            shape = RoundedCornerShape(16.dp),
                                            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                                            elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
                                        ) {
                                            Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Surface(
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                                    modifier = Modifier.size(48.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Biotech, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(12.dp))
                                                }
                                                Spacer(Modifier.width(16.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(proc.ad, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                                    if (!proc.sourceExperimentName.isNullOrBlank()) {
                                                        Text(
                                                            "Kaynak: ${proc.sourceExperimentName}",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.tertiary
                                                        )
                                                    }
                                                    Text("${proc.protocolSteps.size} Adım", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
                        ) {
                            ExtendedFloatingActionButton(
                                onClick = { showImportDialog = true },
                                containerColor = MaterialTheme.colorScheme.secondary,
                                shape = RoundedCornerShape(16.dp),
                                text = { Text("Genel Listeden İçe Aktar", color = MaterialTheme.colorScheme.onSecondary) },
                                icon = { Icon(Icons.Rounded.ImportExport, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondary) }
                            )
                            FloatingActionButton(
                                onClick = {
                                    val newProc = Procedure(
                                        ad = "Yeni Deney Prosedürü",
                                        adimlar = "",
                                        malzemeler = java.util.concurrent.CopyOnWriteArrayList(),
                                        experimentId = experiment.id
                                    )
                                    val updatedProcs = java.util.concurrent.CopyOnWriteArrayList(project.procedures).apply { add(newProc) }
                                    onUpdateProject(project.copy(procedures = updatedProcs))
                                    onProcedureClick(updatedProcs.size - 1)
                                },
                                containerColor = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Yeni Prosedür Ekle", tint = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }

                    if (showImportDialog) {
                        val generalProcedures = project.procedures.filter { it.experimentId == null }
                        AlertDialog(
                            onDismissRequest = { showImportDialog = false },
                            title = { Text("Genel Listeden İçe Aktar (Import & Fork)", fontWeight = FontWeight.Bold) },
                            text = {
                                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Seçtiğiniz prosedürün bağımsız bir kopyası (Deep Copy) oluşturulup bu deneye eklenecektir. Yapacağınız değişiklikler orijinal şablonu etkilemez.", fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    if (generalProcedures.isEmpty()) {
                                        Text("İçe aktarılabilecek genel prosedür şablonu bulunamadı.", color = MaterialTheme.colorScheme.tertiary)
                                    } else {
                                        LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(generalProcedures) { procTemplate ->
                                                Surface(
                                                    shape = RoundedCornerShape(12.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                    modifier = Modifier.fillMaxWidth().clickable {
                                                        val deepCopyProc = Procedure(
                                                            ad = "${procTemplate.ad} (Deney Kopyası)",
                                                            malzemeler = java.util.concurrent.CopyOnWriteArrayList(procTemplate.malzemeler.map { it.copy() }),
                                                            beklemeler = java.util.concurrent.CopyOnWriteArrayList(procTemplate.beklemeler.map { it.copy() }),
                                                            adimlar = procTemplate.adimlar,
                                                            protocolSteps = java.util.concurrent.CopyOnWriteArrayList(procTemplate.protocolSteps.map { it.copy() }),
                                                            experimentId = experiment.id
                                                        )
                                                        val updatedProcs = java.util.concurrent.CopyOnWriteArrayList(project.procedures).apply { add(deepCopyProc) }
                                                        onUpdateProject(project.copy(procedures = updatedProcs))
                                                        showImportDialog = false
                                                    }
                                                ) {
                                                    Column(modifier = Modifier.padding(12.dp)) {
                                                        Text(procTemplate.ad, fontWeight = FontWeight.Bold)
                                                        Text("${procTemplate.malzemeler.size} Malzeme | ${procTemplate.beklemeler.size} Bekleme", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showImportDialog = false }) { Text("Kapat") }
                            }
                        )
                    }
                }
                3 -> {
                    // DENEY DEFTERİ (EXPERIMENT NOTEBOOK)
                    val experimentNotes = LabDefteriTarih.siralaEnYeniUstte(
                        project.labNotebook.filter { it.experimentId == experiment.id }
                    )
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Text("Deney Defteri", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(16.dp))
                            if (experimentNotes.isEmpty()) {
                                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.AutoStories, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text("Bu deney için henüz veri eklenmemiş", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(modifier = Modifier.height(24.dp))
                                        Button(onClick = { showAddNoteDialog = true }) {
                                            Icon(Icons.Rounded.Add, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Yeni Ekle")
                                        }
                                    }
                                }
                            } else {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    items(experimentNotes) { entry ->
                                        ElevatedCard(
                                            shape = RoundedCornerShape(16.dp),
                                            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                                            elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.padding(16.dp)) {
                                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                                    Text(entry.timestamp, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                                    Text(entry.yapanlar.joinToString(", "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                                }
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Text(entry.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        FloatingActionButton(
                            onClick = { showAddNoteDialog = true },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                            containerColor = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Yeni Deney Notu", tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
                4 -> {
                    // PROTOKOL SAPMALARI (DEVIATIONS)
                    val sapmalar = experiment.sapmalar
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Protokol Sapmaları", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    Text("Protokol dışı süre, sıcaklık, miktar veya reaktif sapmaları", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))

                            if (sapmalar.isEmpty()) {
                                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.TaskAlt, contentDescription = null, modifier = Modifier.size(64.dp), tint = Color(0xFF00BFA5))
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text("Kayıtlı protokol sapması bulunmuyor.", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("Deney protokolüne tam uyuldu.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                                    }
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(sapmalar) { sapma ->
                                        val ciddiyetRenk = when (sapma.ciddiyet) {
                                            "YUKSEK" -> Color(0xFFE53935)
                                            "ORTA" -> Color(0xFFFF9800)
                                            else -> Color(0xFF4CAF50)
                                        }
                                        Card(
                                            modifier = Modifier.fillMaxWidth(),
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                            border = BorderStroke(1.dp, ciddiyetRenk.copy(alpha = 0.4f)),
                                            shape = RoundedCornerShape(14.dp)
                                        ) {
                                            Column(modifier = Modifier.padding(14.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Surface(
                                                            shape = RoundedCornerShape(6.dp),
                                                            color = ciddiyetRenk.copy(alpha = 0.15f),
                                                            border = BorderStroke(1.dp, ciddiyetRenk)
                                                        ) {
                                                            Text(
                                                                text = when (sapma.ciddiyet) {
                                                                    "YUKSEK" -> "YÜKSEK ETKİ"
                                                                    "ORTA" -> "ORTA ETKİ"
                                                                    else -> "DÜŞÜK ETKİ"
                                                                },
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = ciddiyetRenk
                                                            )
                                                        }
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Text(
                                                            text = sapma.kategori,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(sapma.zaman, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                                                        IconButton(
                                                            onClick = { sapmaToDelete = sapma },
                                                            modifier = Modifier.size(32.dp)
                                                        ) {
                                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Sil", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                                        }
                                                    }
                                                }

                                                if (sapma.adimIndex != null || !sapma.adimMetni.isNullOrBlank()) {
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Text(
                                                        text = "İlgili Adım: ${sapma.adimIndex?.let { "Adım ${it + 1} - " } ?: ""}${sapma.adimMetni ?: ""}",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }

                                                if (!sapma.planlanan.isNullOrBlank() || !sapma.gerceklesen.isNullOrBlank()) {
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                                                    ) {
                                                        if (!sapma.planlanan.isNullOrBlank()) {
                                                            Text("Planlanan: ${sapma.planlanan}", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                                                        }
                                                        if (!sapma.gerceklesen.isNullOrBlank()) {
                                                            Text("Gerçekleşen: ${sapma.gerceklesen}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ciddiyetRenk)
                                                        }
                                                    }
                                                }

                                                if (sapma.aciklama.isNotBlank()) {
                                                    Spacer(modifier = Modifier.height(8.dp))
                                                    Text(
                                                        text = sapma.aciklama,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        FloatingActionButton(
                            onClick = { showAddSapmaDialog = true },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                            containerColor = MaterialTheme.colorScheme.error,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.AddAlert, contentDescription = "Sapma Bildir", tint = MaterialTheme.colorScheme.onError)
                        }
                    }
                }
            }
        }

        if (showAddSapmaDialog) {
            com.labmate.app.ui.components.SapmaKayitDialog(
                yazar = experiment.arastirmacilar.firstOrNull() ?: "",
                onDismiss = { showAddSapmaDialog = false },
                onKaydet = { sapma ->
                    viewModel.sapmaEkle(project.id, experiment.id, sapma)
                    showAddSapmaDialog = false
                }
            )
        }

        if (sapmaToDelete != null) {
            val sapma = sapmaToDelete!!
            AlertDialog(
                onDismissRequest = { sapmaToDelete = null },
                title = { Text("Sapma Kaydını Sil", fontWeight = FontWeight.Bold) },
                text = { Text("Bu protokol sapmasını (${sapma.kategori} - ${sapma.zaman}) silmek istediğinize emin misiniz? Bu işlem geri alınamaz.") },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.sapmaSil(project.id, experiment.id, sapma.id)
                            sapmaToDelete = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { sapmaToDelete = null }) {
                        Text("İptal")
                    }
                }
            )
        }

        if (showHesapSihirbazi) {
            val baslangicRxn = when {
                experiment.sampleIds.isNotEmpty() -> experiment.sampleIds.size
                setupFiles.isNotEmpty() -> 16
                else -> 10
            }
            com.labmate.app.ui.components.HesapSihirbaziDialog(
                varsayilanReaksiyonSayisi = baslangicRxn,
                onDismiss = { showHesapSihirbazi = false },
                onLabDefterineEkle = { notMetni ->
                    viewModel.addNotebookEntry(project.id, notMetni, experiment.id)
                    showHesapSihirbazi = false
                },
                onProsedureAdimEkle = { maddeAd, miktar, birim ->
                    val procId = experiment.procedureIds.firstOrNull()
                    val proc = project.procedures.find { it.id == procId }
                    if (proc != null) {
                        proc.protocolSteps.add(
                            com.labmate.app.data.ProcedureStep(
                                type = "ADD_SUBSTANCE",
                                action = "$maddeAd ekle",
                                description = "$maddeAd ekle ($miktar $birim)",
                                substanceName = maddeAd,
                                amount = "$miktar $birim"
                            )
                        )
                        viewModel.updateProject(project)
                    } else {
                        viewModel.addNotebookEntry(project.id, "### ➕ Madde Ekleme Reçetesi\n- Madde: $maddeAd\n- Miktar: $miktar $birim", experiment.id)
                    }
                    showHesapSihirbazi = false
                }
            )
        }

        if (showAddSampleDialog) {
            val availableSamples = project.samples.filter { !experiment.sampleIds.contains(it.sampleId) }
            var deneyeOzelKod by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showAddSampleDialog = false },
                title = { Text("Örnek Bağla", fontWeight = FontWeight.Bold) },
                text = {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Projede bulunan örneklerden bu deneyle ilişkilendirmek istediklerinizi seçin:", fontSize = 14.sp)
                        OutlinedTextField(
                            value = deneyeOzelKod,
                            onValueChange = { deneyeOzelKod = it },
                            label = { Text("Deneye özel kod (isteğe bağlı)") },
                            placeholder = { Text("Boş bırakılırsa global kod kullanılır") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (availableSamples.isEmpty()) {
                            Text("Bağlanabilecek yeni örnek bulunamadı.", color = MaterialTheme.colorScheme.tertiary)
                        } else {
                            LazyColumn(modifier = Modifier.heightIn(max = 250.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(availableSamples) { sample ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            val ozelKod = deneyeOzelKod.trim()
                                            val yeniKodlar = LinkedHashMap<String, String>()
                                            experiment.ornekKodlari?.let { yeniKodlar.putAll(it) }
                                            if (ozelKod.isEmpty()) yeniKodlar.remove(sample.sampleId)
                                            else yeniKodlar[sample.sampleId] = ozelKod

                                            val updatedExp = experiment.copy(
                                                sampleIds = java.util.concurrent.CopyOnWriteArrayList(experiment.sampleIds).apply { add(sample.sampleId) },
                                                ornekKodlari = yeniKodlar.takeIf { it.isNotEmpty() }
                                            )
                                            val updatedList = java.util.concurrent.CopyOnWriteArrayList(project.experiments.map { if (it.id == experiment.id) updatedExp else it })
                                            onUpdateProject(project.copy(experiments = updatedList))
                                            deneyeOzelKod = ""
                                            showAddSampleDialog = false
                                        }
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(sample.name, fontWeight = FontWeight.Medium)
                                            Text(sample.sampleCode, fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAddSampleDialog = false }) { Text("Kapat") }
                }
            )
        }

        if (editingSampleInExp != null) {
            com.labmate.app.ui.components.AddSampleSheet(
                initialSample = editingSampleInExp,
                onDismiss = { editingSampleInExp = null },
                mevcutKodlar = { project.samples.map { it.sampleCode }.toSet() },
                onSave = { updatedSample ->
                    val newList = java.util.concurrent.CopyOnWriteArrayList(project.samples)
                    val idx = newList.indexOfFirst { it.id == updatedSample.id }
                    if (idx >= 0) {
                        newList[idx] = updatedSample
                    } else {
                        newList.add(0, updatedSample)
                    }
                    onUpdateProject(project.copy(samples = newList))
                    editingSampleInExp = null
                }
            )
        }

        sampleToUnlinkFromExp?.let { sample ->
            AlertDialog(
                onDismissRequest = { sampleToUnlinkFromExp = null },
                title = { Text("Örneği Deneyden Kaldır") },
                text = { Text("\"${sample.name}\" örneğini bu deneyden kaldırmak istediğinize emin misiniz?") },
                confirmButton = {
                    Button(
                        onClick = {
                            val updatedSampleIds = java.util.concurrent.CopyOnWriteArrayList(
                                experiment.sampleIds.filter { it != sample.sampleId }
                            )
                            val updatedExp = experiment.copy(sampleIds = updatedSampleIds)
                            val updatedExpList = java.util.concurrent.CopyOnWriteArrayList(
                                project.experiments.map { if (it.id == experiment.id) updatedExp else it }
                            )
                            onUpdateProject(project.copy(experiments = updatedExpList))
                            sampleToUnlinkFromExp = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Evet, Kaldır", color = MaterialTheme.colorScheme.onError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { sampleToUnlinkFromExp = null }) {
                        Text("İptal")
                    }
                }
            )
        }

        if (showAddNoteDialog) {
            var noteText by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showAddNoteDialog = false },
                title = { Text("Yeni Deney Notu", fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Notunuzu yazın...") },
                        modifier = Modifier.fillMaxWidth().height(150.dp),
                        maxLines = 6
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (noteText.isNotBlank()) {
                                val newEntry = NotebookEntry(
                                    note = noteText.trim(),
                                    experimentId = experiment.id
                                )
                                val updatedNotebook = java.util.concurrent.CopyOnWriteArrayList(project.labNotebook).apply { add(newEntry) }
                                onUpdateProject(project.copy(labNotebook = updatedNotebook))
                                showAddNoteDialog = false
                            }
                        },
                        enabled = noteText.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text("Kaydet")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddNoteDialog = false }) { Text("İptal") }
                }
            )
        }

        if (showCreateSetupDialog) {
            var setupName by remember { mutableStateOf("") }
            var selectedType by remember { mutableStateOf("WELL_96") }
            var tubeCountText by remember { mutableStateOf("24") }
            // Petri grubu için başlangıç parametreleri
            var petriCountText by remember { mutableStateOf("1") }
            var petriInoculationType by remember { mutableStateOf("STREAK") }
            var petriMediaName by remember { mutableStateOf("LB Agar") }
            var petriTempText by remember { mutableStateOf("37") }
            var petriCondition by remember { mutableStateOf("Aerobik") }
            var petriTargetHoursText by remember { mutableStateOf("24") }
            var petriSampleId by remember { mutableStateOf<String?>(null) }
            // Erlen sıvı besiyeri düzeneği başlangıç parametreleri
            var erlenCapText by remember { mutableStateOf("500") }
            var erlenInitVolText by remember { mutableStateOf("100") }
            var erlenTempText by remember { mutableStateOf("37") }
            var erlenRpmText by remember { mutableStateOf("180") }
            var erlenOrganismText by remember { mutableStateOf("") }
            var erlenMediaSource by remember { mutableStateOf(SeciliBesiyeriKaynak()) }
            val dialogContext = LocalContext.current
            var dialogEnvanterKayitlari by remember { mutableStateOf<List<EnvanterKayit>>(emptyList()) }
            LaunchedEffect(project.id) {
                dialogEnvanterKayitlari = withContext(Dispatchers.IO) {
                    try {
                        InventoryStore.init(dialogContext)
                        EnvanterKayit.gorunurOlanlar(project.id)
                            .sortedBy { it.ad.lowercase() }
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }
            var locationText by remember { mutableStateOf("") }
            var incubationText by remember { mutableStateOf("") }

            // Yatay (landscape) modda ekran yüksekliği ~360dp olduğundan sabit 340.dp
            // içerik + başlık + buton çubuğu pencereye sığmıyor ve şart alanları
            // (tüp sayısı / şişe hacmi) erişilemez kalıyordu. İçerik yüksekliğini
            // ekranın %55'ine bağla; dikey modda 340.dp üst sınırı korunur.
            val configuration = LocalConfiguration.current
            val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
            val contentMaxHeight = (configuration.screenHeightDp.dp * 0.55f).coerceAtMost(340.dp)

            val setupTypes = listOf(
                "WELL_12" to "12-Well Mikroplaka (.plate)",
                "WELL_24" to "24-Well Mikroplaka (.plate)",
                "WELL_48" to "48-Well Mikroplaka (.plate)",
                "WELL_96" to "96-Well Mikroplaka (.plate)",
                "TUBERACK" to "Dinamik Tüp Sporu (Portüp .tüp)",
                "BOTTLE" to "Şişe (LabGlassware .bottle)",
                "PETRI" to "Petri Grubu / Ekim (.petri)",
                "ERLEN" to "Erlen — Sıvı Besiyeri / Sürekli Kültür (.erlen)"
            )

            // Tür bazlı şart alanları: seçili türe göre tüp sayısı veya şişe hacmi
            // girilir. Yatay modda ayrı sütunda, kaydırmadan her zaman görünür.
            val conditionFields: @Composable () -> Unit = {
                when (selectedType) {
                    "TUBERACK" -> {
                        OutlinedTextField(
                            value = tubeCountText,
                            onValueChange = { tubeCountText = it },
                            label = { Text("Kaç tüp ile çalışacaksınız? (Örn: 10, 24, 50)") },
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )
                    }
                    "BOTTLE" -> {
                        OutlinedTextField(
                            value = tubeCountText,
                            onValueChange = { tubeCountText = it },
                            label = { Text("Hacim (mL) (Örn: 500, 1000)") },
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true
                        )
                    }
                    "PETRI" -> {
                        // Petri grubu: başlangıç adedi + varsayılan ekim/besiyeri/koşullar.
                        OutlinedTextField(
                            value = petriCountText,
                            onValueChange = { petriCountText = it },
                            label = { Text("Başlangıç Petri Sayısı (1..10)") },
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )

                        var inoculationExpanded by remember { mutableStateOf(false) }
                        Text("Varsayılan Ekim Tipi", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        Box {
                            OutlinedButton(onClick = { inoculationExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    PetriInoculationType.baslik(petriInoculationType),
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(expanded = inoculationExpanded, onDismissRequest = { inoculationExpanded = false }) {
                                PetriInoculationType.tumBasliklar().forEach { (value, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label, fontSize = 13.sp) },
                                        onClick = { petriInoculationType = value; inoculationExpanded = false }
                                    )
                                }
                            }
                        }

                        Text("Varsayılan Besiyeri", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            HAZIR_PETRI_BESIYERLERI.forEach { besiyeri ->
                                FilterChip(
                                    selected = petriMediaName.equals(besiyeri, ignoreCase = true),
                                    onClick = { petriMediaName = besiyeri },
                                    label = { Text(besiyeri, fontSize = 11.sp) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = petriMediaName,
                            onValueChange = { petriMediaName = it },
                            label = { Text("Varsayılan Besiyeri (Örn: TSA, NA, LB Agar, Kanlı Agar)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = petriTempText,
                                onValueChange = { petriTempText = it },
                                label = { Text("Sıcaklık (°C)") },
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = petriTargetHoursText,
                                onValueChange = { petriTargetHoursText = it },
                                label = { Text("Hedef Saat") },
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true
                            )
                        }

                        OutlinedTextField(
                            value = petriCondition,
                            onValueChange = { petriCondition = it },
                            label = { Text("İnkübasyon Koşulu (Örn: Aerobik)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        var sampleExpanded by remember { mutableStateOf(false) }
                        Text("Örnek (opsiyonel)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        Box {
                            OutlinedButton(onClick = { sampleExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    project.samples.find { it.id == petriSampleId }?.description ?: "Örnek seçilmedi",
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(expanded = sampleExpanded, onDismissRequest = { sampleExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text("Örnek seçilmedi", fontSize = 13.sp) },
                                    onClick = { petriSampleId = null; sampleExpanded = false }
                                )
                                project.samples.forEach { sample ->
                                    DropdownMenuItem(
                                        text = { Text("${sample.description} (${sample.sampleCode})", fontSize = 13.sp) },
                                        onClick = { petriSampleId = sample.id; sampleExpanded = false }
                                    )
                                }
                            }
                        }
                    }
                    "ERLEN" -> {
                        Text("Erlen Kapasitesi (mL)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ERLEN_KAPASITE_ONAYARLARI.forEach { preset ->
                                val secili = erlenCapText.trim().replace(",", ".").toDoubleOrNull()?.let { kotlin.math.abs(it - preset) < 0.5 } == true
                                FilterChip(
                                    selected = secili,
                                    onClick = {
                                        erlenCapText = preset.toInt().toString()
                                        val idealInit = (preset * 0.2).toInt().coerceAtLeast(10)
                                        erlenInitVolText = idealInit.toString()
                                    },
                                    label = { Text("${preset.toInt()} mL", fontSize = 11.sp) }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = erlenCapText,
                                onValueChange = { erlenCapText = it },
                                label = { Text("Kapasite (mL)") },
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = erlenInitVolText,
                                onValueChange = { erlenInitVolText = it },
                                label = { Text("Başlangıç (mL)") },
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true
                            )
                        }

                        BesiyeriKaynakSecici(
                            secim = erlenMediaSource,
                            onSecimDegisti = { erlenMediaSource = it },
                            envanterKayitlari = dialogEnvanterKayitlari,
                            baslik = "Başlangıç Sıvı Besiyeri"
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = erlenTempText,
                                onValueChange = { erlenTempText = it },
                                label = { Text("Sıcaklık (°C)") },
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = erlenRpmText,
                                onValueChange = { erlenRpmText = it },
                                label = { Text("Çalkalama (RPM)") },
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true
                            )
                        }

                        OutlinedTextField(
                            value = erlenOrganismText,
                            onValueChange = { erlenOrganismText = it },
                            label = { Text("Organizma / Suş (opsiyonel)") },
                            placeholder = { Text("Örn: E. coli BL21(DE3)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                    else -> {
                        Text(
                            "Mikroplaka türlerinde ek parametre gerekmez; plaka düzeni oluşturulur.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                OutlinedTextField(
                    value = locationText,
                    onValueChange = { locationText = it },
                    label = { Text("Nerede Olduğu / Konum") },
                    placeholder = { Text("Örn: İnkübatör #2, -80°C Raf 3") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = incubationText,
                    onValueChange = { incubationText = it },
                    label = { Text("İnkübasyon Koşulları") },
                    placeholder = { Text("Örn: 37°C, %5 CO₂, 24 saat") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            AlertDialog(
                onDismissRequest = { viewModel.setShowAddSetupDialog(false) },
                title = { Text("Yeni Deney Düzeneği", fontWeight = FontWeight.Bold) },
                text = {
                    if (isLandscape) {
                        // Yatay mod: sol sütun isim + tür radyoları (kaydırılabilir),
                        // sağ sütun şart alanı — her zaman görünür ve tıklanabilir.
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(max = contentMaxHeight),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                OutlinedTextField(
                                    value = setupName,
                                    onValueChange = { setupName = it },
                                    label = { Text("Düzenek Adı (Örn: Hücre Deneyi)") },
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Text("Şablon Türü Seçin:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)

                                setupTypes.forEach { (typeKey, typeLabel) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { selectedType = typeKey }
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = selectedType == typeKey,
                                            onClick = { selectedType = typeKey }
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(typeLabel, style = MaterialTheme.typography.bodyMedium, fontSize = 13.sp)
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    "Şart Alanları",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    fontWeight = FontWeight.Bold
                                )
                                conditionFields()
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = contentMaxHeight)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = setupName,
                                onValueChange = { setupName = it },
                                label = { Text("Düzenek Adı (Örn: Hücre Deneyi)") },
                                modifier = Modifier.fillMaxWidth()
                            )

                            Text("Şablon Türü Seçin:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                setupTypes.forEach { (typeKey, typeLabel) ->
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

                            conditionFields()
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val finalSetupName = if (setupName.isNotBlank()) setupName else "Yeni Düzenek"
                        val isErlenSecili = selectedType == "ERLEN"
                        viewModel.addSetupForExperiment(
                            projectId = project.id,
                            experimentId = experiment.id,
                            setupName = finalSetupName,
                            selectedType = selectedType,
                            tubeCountText = tubeCountText.trim().replace(",", "."),
                            initialPetriCount = (petriCountText.toIntOrNull() ?: 1).coerceIn(1, 10),
                            defaultInoculationType = petriInoculationType,
                            defaultMediaName = if (isErlenSecili) {
                                erlenMediaSource.ad.trim().ifBlank { "LB Broth" }
                            } else {
                                petriMediaName.trim().ifBlank { "LB Agar" }
                            },
                            defaultTempC = if (isErlenSecili) {
                                erlenTempText.trim().replace(',', '.').toDoubleOrNull() ?: 37.0
                            } else {
                                petriTempText.trim().replace(',', '.').toDoubleOrNull()
                            },
                            defaultCondition = petriCondition.trim().ifBlank { "Aerobik" },
                            defaultTargetHours = (petriTargetHoursText.toIntOrNull() ?: 24).coerceAtLeast(1),
                            defaultSampleId = petriSampleId,
                            location = locationText.trim().ifBlank { null },
                            incubationConditions = incubationText.trim().ifBlank { null },
                            defaultErlenCapacityMl = if (isErlenSecili) erlenCapText.trim().replace(',', '.').toDoubleOrNull() else null,
                            defaultErlenInitialVolumeMl = if (isErlenSecili) erlenInitVolText.trim().replace(',', '.').toDoubleOrNull() else null,
                            defaultErlenRpm = if (isErlenSecili) (erlenRpmText.trim().toIntOrNull() ?: 180).coerceAtLeast(0) else 180,
                            defaultErlenOrganism = if (isErlenSecili) erlenOrganismText.trim() else "",
                            defaultErlenMediaInventoryId = if (isErlenSecili) erlenMediaSource.envanterId else null
                        )
                    }) { Text("Oluştur") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.setShowAddSetupDialog(false) }) { Text("İptal") }
                }
            )
        }

        if (showTubeSlotDialog && selectedTubeSlot != null && activeSetupFile != null) {
            var selectedSample by remember { mutableStateOf<SampleMaster?>(null) }
            var amountText by remember { mutableStateOf("") }
            var deleteSlotEntryTarget by remember { mutableStateOf<WellEntry?>(null) }
            var renameSlotEntryTarget by remember { mutableStateOf<WellEntry?>(null) }
            val container = activeSetupFile!!.experimentSetupContainer ?: com.labmate.app.data.ExperimentSetupContainer(setupType = "MICROPLATE", plateType = com.labmate.app.data.PlateType.WELL_96, wells = emptyMap())
            val tubesList = container.tubes ?: mutableListOf()

            AlertDialog(
                onDismissRequest = { showTubeSlotDialog = false },
                title = { Text("Yuva Detayı: ${selectedTubeSlot!!.name}", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Kayıtlı Maddeler / Örnekler", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelSmall)
                        
                        if (selectedTubeSlot!!.entries.isEmpty()) {
                            Text("Bu tüp yuvası şu an boş.", color = MaterialTheme.colorScheme.tertiary, fontSize = 14.sp)
                        } else {
                            LazyColumn(modifier = Modifier.heightIn(max = 200.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(selectedTubeSlot!!.entries) { entry ->
                                    val matchedSample = project.samples.find { it.sampleId == entry.sampleId }
                                    Card(
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                                Text(entry.substanceName, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                // Faz 23 — silme (onayla) + düzenleme: kalıcı repository yolu.
                                                androidx.compose.material3.IconButton(
                                                    onClick = { renameSlotEntryTarget = entry },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Edit, contentDescription = "Düzenle",
                                                        tint = Color(0xFF378ADD), modifier = Modifier.size(14.dp))
                                                }
                                                androidx.compose.material3.IconButton(
                                                    onClick = { deleteSlotEntryTarget = entry },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Sil",
                                                        tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                                }
                                                Text("${entry.amount} ${entry.unit}", fontWeight = FontWeight.Bold)
                                            }
                                            if (matchedSample != null) {
                                                Divider(color = MaterialTheme.colorScheme.outlineVariant)
                                                Text("📦 Örneklem Stok Takibi", fontWeight = FontWeight.Bold, fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                                    Text("İlk Miktar: ${matchedSample.initialAmount} ${matchedSample.unit}", fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                                                    Text("Kalan Güncel: ${matchedSample.currentAmount} ${matchedSample.unit}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                                                }
                                                val progressVal = (matchedSample.currentAmount / matchedSample.initialAmount).toFloat().coerceIn(0f, 1f)
                                                LinearProgressIndicator(
                                                    progress = progressVal,
                                                    modifier = Modifier.fillMaxWidth().height(6.dp),
                                                    color = Color(0xFF4CAF50),
                                                    trackColor = Color(0xFFC8E6C9)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Divider()
                        Text("+ Yeni Örneklem / Madde Bağla", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                        
                        var sampleDropdownExpanded by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { sampleDropdownExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(selectedSample?.name ?: "Örneklem Seç...")
                            }
                            DropdownMenu(expanded = sampleDropdownExpanded, onDismissRequest = { sampleDropdownExpanded = false }) {
                                project.samples.forEach { sample ->
                                    DropdownMenuItem(
                                        text = { Text("${sample.name} (Kalan: ${sample.currentAmount} ${sample.unit})") },
                                        onClick = {
                                            selectedSample = sample
                                            sampleDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        if (selectedSample != null) {
                            OutlinedTextField(
                                value = amountText,
                                onValueChange = { amountText = it },
                                label = { Text("Eklenecek Miktar (${selectedSample!!.unit})") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Madde 5d — Tüp yuvası popup'ında ölçüm bölgesi (en güncel + tarihli geçmiş).
                        Divider(color = MaterialTheme.colorScheme.outlineVariant)
                        com.labmate.app.ui.components.OlcumBolumu(
                            olcumler = labState.olcumler[selectedTubeSlot!!.name] ?: emptyList()
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        if (selectedSample != null) {
                            val addAmt = amountText.toDoubleOrNull() ?: 0.0
                            val newEntry = WellEntry(
                                type = WellEntryType.MEASUREMENT,
                                substanceName = selectedSample!!.name,
                                amount = addAmt,
                                unit = selectedSample!!.unit,
                                sampleId = selectedSample!!.sampleId
                            )
                            val updatedSlot = selectedTubeSlot!!.copy(entries = java.util.concurrent.CopyOnWriteArrayList(selectedTubeSlot!!.entries).apply { add(newEntry) })
                            val updatedTubes = java.util.concurrent.CopyOnWriteArrayList(tubesList.map { if (it.name == updatedSlot.name) updatedSlot else it })
                            val updatedContainer = container.copy(tubes = updatedTubes)
                            val updatedFile = activeSetupFile!!.copy(experimentSetupContainer = updatedContainer)
                            val updatedFilesList = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar.map { if (it.id == updatedFile.id) updatedFile else it })

                            // Ayrıca Örneklem (Sample) kalan miktarını düşür
                            val updatedSample = selectedSample!!.copy(currentAmount = (selectedSample!!.currentAmount - addAmt).coerceAtLeast(0.0))
                            val updatedSamplesList = java.util.concurrent.CopyOnWriteArrayList(project.samples.map { if (it.sampleId == selectedSample!!.sampleId) updatedSample else it })

                            onUpdateProject(project.copy(dosyalar = updatedFilesList, samples = updatedSamplesList))
                            selectedTubeSlot = updatedSlot
                            activeSetupFile = updatedFile
                            amountText = ""
                            selectedSample = null
                            showTubeSlotDialog = false
                        }
                    }) { Text("Bağla ve Ekle") }
                },
                dismissButton = {
                    TextButton(onClick = { showTubeSlotDialog = false }) { Text("Kapat") }
                }
            )

            // Faz 23 — Tüp yuvası girişi silme onayı (kalıcı: repository.deleteWellEntry + audit).
            deleteSlotEntryTarget?.let { silinecek ->
                AlertDialog(
                    onDismissRequest = { deleteSlotEntryTarget = null },
                    title = { Text("Girişi Sil", fontWeight = FontWeight.Bold) },
                    text = { Text("'${silinecek.substanceName}' girişi (Tüp: ${selectedTubeSlot?.name ?: ""}) kalıcı olarak silinsin mi? Bu işlem deney kaydından da izlenir.") },
                    confirmButton = {
                        TextButton(onClick = {
                            val slot = selectedTubeSlot
                            val dosya = activeSetupFile
                            if (slot != null && dosya != null) {
                                viewModel.deleteWellEntry(project.id, dosya.id, slot.name, silinecek.id)
                            }
                            deleteSlotEntryTarget = null
                        }) { Text("Sil", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = { TextButton(onClick = { deleteSlotEntryTarget = null }) { Text("Vazgeç") } }
                )
            }

            // Faz 23 — Tüp yuvası girişi ad düzenleme (kalıcı: repository.updateWellEntry + audit).
            renameSlotEntryTarget?.let { duzenlenecek ->
                var slotAdText by remember(duzenlenecek.id) { mutableStateOf(duzenlenecek.substanceName) }
                var slotHata by remember { mutableStateOf<String?>(null) }
                AlertDialog(
                    onDismissRequest = { renameSlotEntryTarget = null },
                    title = { Text("Girişi Düzenle", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Miktar: ${duzenlenecek.amount} ${duzenlenecek.unit} (değişmez)", fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                            OutlinedTextField(
                                value = slotAdText, onValueChange = { slotAdText = it; slotHata = null },
                                label = { Text("Madde Adı") }, singleLine = true,
                                shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                            )
                            slotHata?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val ad = slotAdText.trim()
                            if (ad.isBlank()) {
                                slotHata = "Madde adı boş olamaz."
                            } else {
                                val slot = selectedTubeSlot
                                val dosya = activeSetupFile
                                if (slot != null && dosya != null) {
                                    viewModel.updateWellEntryFromUi(project.id, dosya.id, slot.name, duzenlenecek.id, ad)
                                }
                                renameSlotEntryTarget = null
                            }
                        }) { Text("Kaydet") }
                    },
                    dismissButton = { TextButton(onClick = { renameSlotEntryTarget = null }) { Text("Vazgeç") } }
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════
// DENEY DÜZENEĞİ DETAY EKRANI — Kendi Scaffold'u var, navbar yok
// ═══════════════════════════════════════════════════════════════

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExperimentSetupDetailScreen(
    experiment: Experiment,
    project: Project,
    setupFile: ProjectFile,
    viewModel: LabMateViewModel,
    initialIsEditMode: Boolean = false,
    onBack: () -> Unit,
    onProcedureClick: (Int) -> Unit,
    onUpdateProject: (Project) -> Unit
) {
    var isEditMode by remember(initialIsEditMode) { mutableStateOf(initialIsEditMode) }
    val setups by viewModel.setups.collectAsState()
    val liveSetupFile = setups.find { it.id == setupFile.id }
        ?: project.dosyalar.find { it.id == setupFile.id }
        ?: setupFile
    val container = liveSetupFile.experimentSetupContainer ?: com.labmate.app.data.ExperimentSetupContainer(setupType = "MICROPLATE", plateType = com.labmate.app.data.PlateType.WELL_96, wells = emptyMap())
    val labState by viewModel.labState.collectAsState()
    var activeTab by remember { mutableStateOf(0) }
    val hasMicroplate = container.setupType == "MICROPLATE" || container.setupType == "BOTH"
    val hasTubeRack = container.setupType == "TUBERACK" || container.setupType == "BOTH"
    val hasBottle = container.setupType == "BOTTLE"
    // Petri düzenekleri (setupType == "PETRI" veya ".petri" uzantılı dosya).
    val hasPetri = container.setupType == "PETRI" || liveSetupFile.name.endsWith(".petri", ignoreCase = true)
    // Erlen sıvı besiyeri düzenekleri (setupType == "ERLEN" veya ".erlen" uzantılı dosya).
    val hasErlen = container.setupType == "ERLEN" || liveSetupFile.name.endsWith(".erlen", ignoreCase = true)

    var showFloatingExecutor by remember { mutableStateOf(false) }
    var executorOffset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset(50f, 200f)) }
    var activeProcedure by remember { mutableStateOf<Procedure?>(null) }
    var currentStepIdx by remember { mutableStateOf(0) }
    
    var showLinkProcedureSheet by remember { mutableStateOf(false) }
    var showEditMetaDialog by remember { mutableStateOf(false) }

    val expProcedures = project.procedures.filter { proc ->
        proc.experimentId == experiment.id || experiment.procedureIds.contains(proc.id)
    }

    val tabs = buildList {
        if (hasPetri) add("Petri" to Icons.Rounded.Biotech)
        if (hasErlen) add("Erlen" to Icons.Rounded.LocalDrink)
        if (hasMicroplate) add("Plate" to Icons.Rounded.GridView)
        if (hasTubeRack) add("Tüpler" to Icons.Rounded.Science)
        if (hasBottle) add("Şişe" to Icons.Rounded.WaterDrop)
        add("Protokol" to Icons.Rounded.FactCheck)
        add("Özet" to Icons.Rounded.PieChart)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                liveSetupFile.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                "${experiment.ad} · ${experiment.durum.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF888780),
                                maxLines = 1
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = "Geri",
                                tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    actions = {
                        IconButton(onClick = { showLinkProcedureSheet = true }) {
                            Icon(Icons.Rounded.Attachment, contentDescription = "Prosedür Bağla", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = {
                            val newProc = Procedure(ad = "Yeni Düzenek Prosedürü", experimentId = experiment.id)
                            val newList = java.util.concurrent.CopyOnWriteArrayList(project.procedures).apply { add(newProc) }
                            onUpdateProject(project.copy(procedures = newList))
                            onProcedureClick(newList.size - 1)
                        }) {
                            Icon(Icons.Rounded.Add, contentDescription = "Yeni Prosedür Oluştur", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = { isEditMode = !isEditMode }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Düzenleme Modu", tint = if (isEditMode) Color(0xFF1D9E75) else Color(0xFF888780))
                        }
                        experiment.arastirmacilar.firstOrNull()?.let { r ->
                            Surface(color = Color(0xFFE1F5EE), shape = RoundedCornerShape(20.dp)) {
                                Text(r, color = Color(0xFF0F6E56), fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        Icon(Icons.Rounded.MoreVert, contentDescription = null,
                            tint = Color(0xFF888780), modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                LinearProgressIndicator(
                    progress = 0.5f,
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = Color(0xFF1D9E75),
                    trackColor = MaterialTheme.colorScheme.outlineVariant
                )
                ScrollableTabRow(
                    selectedTabIndex = activeTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = Color(0xFF1D9E75),
                    edgePadding = 16.dp,
                    indicator = { tabPositions ->
                        if (activeTab < tabPositions.size) {
                            TabRowDefaults.Indicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[activeTab]),
                                color = Color(0xFF1D9E75),
                                height = 2.dp
                            )
                        }
                    },
                    divider = {}
                ) {
                    tabs.forEachIndexed { idx, (label, icon) ->
                        Tab(
                            selected = activeTab == idx,
                            onClick = { activeTab = idx },
                            text = { Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
                            icon = { Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp)) },
                            selectedContentColor = Color(0xFF1D9E75),
                            unselectedContentColor = Color(0xFF888780)
                        )
                    }
                }
                Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showEditMetaDialog = true }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = container.location?.takeIf { it.isNotBlank() } ?: "Konum belirtilmedi",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (container.location.isNullOrBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Rounded.Thermostat,
                                contentDescription = null,
                                tint = Color(0xFFD85A30),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = container.incubationConditions?.takeIf { it.isNotBlank() } ?: "İnkübasyon belirtilmedi",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (container.incubationConditions.isNullOrBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = "Konum ve İnkübasyon Düzenle",
                            tint = Color(0xFF1D9E75),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        },
        floatingActionButton = {
            if (expProcedures.isNotEmpty() && !showFloatingExecutor) {
                ExtendedFloatingActionButton(
                    onClick = { showFloatingExecutor = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Prosedürü Başlat", fontWeight = FontWeight.Bold)
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            val tabKey = tabs.getOrNull(activeTab)?.first ?: "Plate"
            when (tabKey) {
                "Petri" -> com.labmate.app.ui.components.PetriSetupViewer(
                    project = project,
                    experiment = experiment,
                    setupFile = liveSetupFile,
                    container = container,
                    viewModel = viewModel,
                    isEditMode = isEditMode
                )
                "Erlen" -> ErlenSetupViewer(
                    project = project,
                    experiment = experiment,
                    setupFile = liveSetupFile,
                    container = container,
                    viewModel = viewModel,
                    isEditMode = isEditMode
                )
                "Plate" -> SetupPlateTabContent(
                    labState = labState,
                    viewModel = viewModel,
                    isEditMode = isEditMode,
                    project = project,
                    experiment = experiment,
                    activeProcedure = activeProcedure,
                    currentStepIdx = currentStepIdx,
                    onUpdateProject = onUpdateProject,
                    projectId = project.id,
                    setupFileId = liveSetupFile.id
                )
                "Tüpler" -> com.labmate.app.ui.components.TubeRackViewer(
                    state = labState,
                    isEditMode = isEditMode,
                    project = project,
                    experiment = experiment,
                    onTubeSelected = { viewModel.onTubeSelected(it) },
                    onTubeColorChanged = { id, color -> viewModel.onTubeColorChanged(id, color) },
                    onTubeCountChanged = { viewModel.onTubeCountChanged(it) },
                    onApplySubstance = { name, type, miktar, birim ->
                        viewModel.addSubstanceToSelectedTubes(
                            projectId = project.id,
                            fileId = liveSetupFile.id,
                            name = name,
                            type = type,
                            addedBy = "Araştırmacı",
                            miktar = miktar,
                            birim = birim
                        )
                    },
                    // Faz 23 — kalıcı yazım yolları (repository.saveProject + audit):
                    onTubeRenamed = { tubeId, yeniAd ->
                        val eskiAd = labState.tubeNames[tubeId] ?: return@TubeRackViewer
                        viewModel.renameSetupWell(project.id, liveSetupFile.id, oldName = eskiAd, newName = yeniAd)
                    },
                    onEntryDeleted = { tubeId, entryId ->
                        val ad = labState.tubeNames[tubeId] ?: return@TubeRackViewer
                        viewModel.deleteWellEntry(project.id, liveSetupFile.id, ad, entryId)
                    },
                    onEntryUpdated = { tubeId, entryId, ad, miktar, birim ->
                        val tubeAd = labState.tubeNames[tubeId] ?: return@TubeRackViewer
                        viewModel.updateWellEntry(project.id, liveSetupFile.id, tubeAd, entryId, ad, miktar, birim)
                    },
                    onLinkSample = { sample ->
                        if (!experiment.sampleIds.contains(sample.sampleId)) {
                            val updatedExp = experiment.copy(
                                sampleIds = java.util.concurrent.CopyOnWriteArrayList(experiment.sampleIds).apply { add(sample.sampleId) }
                            )
                            val updatedList = java.util.concurrent.CopyOnWriteArrayList(
                                project.experiments.map { if (it.id == experiment.id) updatedExp else it }
                            )
                            onUpdateProject(project.copy(experiments = updatedList))
                        }
                    }
                )
                "Şişe" -> SetupBottleTabContent(
                    labState = labState,
                    viewModel = viewModel,
                    isEditMode = isEditMode,
                    project = project,
                    experiment = experiment,
                    container = container,
                    onUpdateProject = onUpdateProject,
                    projectId = project.id,
                    setupFileId = liveSetupFile.id,
                    onSaveVolume = { yeniHacim ->
                        val guncelContainer = liveSetupFile.experimentSetupContainer?.copy(volumeMl = yeniHacim)
                        if (guncelContainer != null) {
                            val guncelDosya = liveSetupFile.copy(experimentSetupContainer = guncelContainer)
                            val guncelDosyalar = java.util.concurrent.CopyOnWriteArrayList(
                                project.dosyalar.map { if (it.id == guncelDosya.id) guncelDosya else it }
                            )
                            onUpdateProject(project.copy(dosyalar = guncelDosyalar))
                        }
                    }
                )
                "Protokol" -> SetupProtocolTabContent()
                "Özet" -> SetupSummaryTabContent(
                    labState = labState,
                    container = container,
                    onEditMeta = { showEditMetaDialog = true }
                )
            }
            
            if (showFloatingExecutor) {
                // Faz 26 — yürütücü hedef listesi: tüp adları LabState'ten (canlı —
                // yeniden adlandırma/ekleme sonrası tazelik), şişe container'dan.
                val yurutucuHedefler = remember(container, labState.tubeNames) {
                    com.labmate.app.logic.AdimYazimMantik.adayHedefler(
                        container = container,
                        tubeAdlari = labState.tubeNames.toSortedMap().values.toList()
                    )
                }
                com.labmate.app.ui.components.FloatingProcedureExecutor(
                    offset = executorOffset,
                    onOffsetChange = { executorOffset = it },
                    procedures = expProcedures,
                    activeProcedure = activeProcedure,
                    onProcedureSelect = { activeProcedure = it; currentStepIdx = 0 },
                    currentStepIdx = currentStepIdx,
                    // Faz 26 — ekleme/ölçüm yazımı artık yürütücünün onEntryYaz yolundan
                    // repository.addWellEntry'e gider; onNextStep yalnız ilerletir.
                    onNextStep = {
                        val steps = activeProcedure?.protocolSteps ?: emptyList()
                        if (currentStepIdx < steps.size) {
                            currentStepIdx++
                        }
                    },
                    onClose = { showFloatingExecutor = false; activeProcedure = null },
                    hedefler = yurutucuHedefler,
                    // Madde 4b — ekleme artık seçili TÜM hedeflere yazılır (çoklu seçim).
                    onEntryYaz = { hedefKimlikler, olcumDegerMetni, olcumBirimMetni ->
                        val adim = activeProcedure?.protocolSteps?.getOrNull(currentStepIdx)
                        adim != null && viewModel.adimGirisiYazCoklu(
                            projectId = project.id,
                            fileId = setupFile.id,
                            step = adim,
                            hedefKimlikler = hedefKimlikler,
                            olcumDeger = olcumDegerMetni,
                            olcumBirim = olcumBirimMetni
                        )
                    },
                    // Madde 5b — ölçüm adımı her kısayol girişi için OlcumKaydi üretir
                    // (repository.olcumEkle → copy-on-write + audit + tazeleLabState).
                    onOlcumYaz = { kayit ->
                        viewModel.olcumEkle(project.id, setupFile.id, kayit)
                    }
                )
            }
        }
    }

    if (showEditMetaDialog) {
        var editLocation by remember(container.location) { mutableStateOf(container.location.orEmpty()) }
        var editIncubation by remember(container.incubationConditions) { mutableStateOf(container.incubationConditions.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showEditMetaDialog = false },
            title = { Text("Konum & İnkübasyon Koşulları", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = editLocation,
                        onValueChange = { editLocation = it },
                        label = { Text("Nerede Olduğu / Konum") },
                        placeholder = { Text("Örn: İnkübatör #2, -80°C Raf 3") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = editIncubation,
                        onValueChange = { editIncubation = it },
                        label = { Text("İnkübasyon Koşulları") },
                        placeholder = { Text("Örn: 37°C, %5 CO₂, 24 saat") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateSetupMetadata(
                            projectId = project.id,
                            fileId = liveSetupFile.id,
                            location = editLocation.trim().ifBlank { null },
                            incubationConditions = editIncubation.trim().ifBlank { null }
                        )
                        showEditMetaDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75))
                ) {
                    Text("Kaydet", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditMetaDialog = false }) { Text("İptal") }
            }
        )
    }

    if (showLinkProcedureSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLinkProcedureSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(16.dp).fillMaxWidth().padding(bottom = 32.dp)) {
                Text("Prosedür Bağla", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(16.dp))
                val universalProcs = baglanabilirProsedurler(project.procedures, experiment.id, experiment.procedureIds)
                if (universalProcs.isEmpty()) {
                    Text("Bağlanabilecek prosedür bulunamadı.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(universalProcs.size) { idx ->
                            val proc = universalProcs[idx]
                            Surface(
                                onClick = {
                                    val newProcedureIds = java.util.concurrent.CopyOnWriteArrayList(experiment.procedureIds).apply { add(proc.id) }
                                    val updatedExp = experiment.copy(procedureIds = newProcedureIds)
                                    val newExpList = java.util.concurrent.CopyOnWriteArrayList(project.experiments.map { if (it.id == updatedExp.id) updatedExp else it })
                                    onUpdateProject(project.copy(experiments = newExpList))
                                    showLinkProcedureSheet = false
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(proc.ad, fontWeight = FontWeight.Medium)
                                    Icon(Icons.Rounded.Link, contentDescription = "Bağla", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bağlama listesi (Madde 12): hem evrensel (`experiment_id` boş) hem bu
 * deneye özel prosedürler; deneye zaten bağlı olanlar ([bagliIdler]) hariç.
 */
fun baglanabilirProsedurler(
    prosedurler: List<Procedure>,
    experimentId: String,
    bagliIdler: List<String>
): List<Procedure> = prosedurler.filter { proc ->
    (proc.experimentId == null || proc.experimentId == experimentId) &&
        !bagliIdler.contains(proc.id)
}

/** Madde 11 — İsimlendirme dialogunun hedefi (kuyu adı / satır adı / sütun adı). */
private sealed class PlakaEtiketHedef {
    data class Kuyu(val id: String) : PlakaEtiketHedef()
    data class Satir(val harf: Char) : PlakaEtiketHedef()
    data class Sutun(val no: Int) : PlakaEtiketHedef()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupPlateTabContent(
    labState: com.labmate.app.ui.viewmodel.LabState,
    viewModel: LabMateViewModel,
    isEditMode: Boolean,
    project: Project,
    experiment: Experiment,
    activeProcedure: Procedure? = null,
    currentStepIdx: Int = 0,
    onUpdateProject: (Project) -> Unit,
    // Faz 23 — kalıcı giriş işlemleri için bağlam:
    projectId: String = "",
    setupFileId: String = ""
) {
    var amount by remember { mutableStateOf("") }
    var substanceName by remember { mutableStateOf("") }
    var selectedUnit by remember { mutableStateOf("µL") }
    var selectedAgentType by remember { mutableStateOf(com.labmate.app.data.SubstanceType.LIQUID) }
    var showUnitMenu by remember { mutableStateOf(false) }
    var popupWellId by remember { mutableStateOf<String?>(null) }
    // Faz 23 — kuyucuk girişi silme/düzenleme (kimlik: WellEntry.id).
    var deleteEntryTarget by remember { mutableStateOf<WellEntry?>(null) }
    var editEntryTarget by remember { mutableStateOf<WellEntry?>(null) }
    
    var showBiologicalPopup by remember { mutableStateOf(false) }
    var biologicalPopupTab by remember { mutableStateOf(0) }
    var sampleToConfirm by remember { mutableStateOf<SampleMaster?>(null) }

    // ── Madde 11 — İsimlendir modu ve etiket dialogu ─────────────────────────
    var isimlendirModu by remember { mutableStateOf(false) }
    var etiketHedef by remember { mutableStateOf<PlakaEtiketHedef?>(null) }
    var etiketMetni by remember { mutableStateOf("") }

    fun etiketAc(hedef: PlakaEtiketHedef) {
        etiketMetni = when (hedef) {
            is PlakaEtiketHedef.Kuyu -> labState.wellNames[hedef.id].orEmpty()
            is PlakaEtiketHedef.Satir -> labState.rowLabels[hedef.harf.toString()].orEmpty()
            is PlakaEtiketHedef.Sutun -> labState.colLabels[hedef.no.toString()].orEmpty()
        }
        etiketHedef = hedef
    }

    fun yazimKosulu(): Boolean = projectId.isNotBlank() && setupFileId.isNotBlank()

    // ── Madde 10 — satır/sütun hızlı seçimi (başlık tıklaması + çipler) ──────
    fun secimYaz(yeni: Set<String>) {
        if (yeni.size > 1 && labState.selectionMode == SelectionMode.SINGLE) {
            viewModel.setSelectionMode(SelectionMode.MULTI)
        }
        viewModel.onWellSelectionChanged(yeni)
    }

    fun satirSecimiDegistir(row: Char) {
        secimYaz(
            com.labmate.app.logic.SetupIcerikMantik.satirSeciminiDegistir(
                labState.selectedWells, row, labState.wellPlateFormat.cols
            )
        )
    }

    fun sutunSecimiDegistir(col: Int) {
        secimYaz(
            com.labmate.app.logic.SetupIcerikMantik.sutunSeciminiDegistir(
                labState.selectedWells, col, labState.wellPlateFormat.rows
            )
        )
    }

    fun hizliSecim(etiket: String) {
        val fmt = labState.wellPlateFormat
        val secim = labState.selectedWells
        val tumKuyular = com.labmate.app.logic.SetupIcerikMantik.kuyuKimlikleri(fmt.rows, fmt.cols)
        val yeni = when (etiket) {
            "Satır" -> com.labmate.app.logic.SetupIcerikMantik.satirlariGenislet(secim, fmt.rows, fmt.cols)
            "Sütun" -> com.labmate.app.logic.SetupIcerikMantik.sutunlariGenislet(secim, fmt.rows, fmt.cols)
            else -> if (tumKuyular.isNotEmpty() && tumKuyular.all { it in secim }) emptySet() else tumKuyular
        }
        secimYaz(yeni)
    }

    LaunchedEffect(activeProcedure, currentStepIdx) {
        val step = activeProcedure?.protocolSteps?.getOrNull(currentStepIdx)
        if (step != null && step.type == "ADD_SUBSTANCE") {
            substanceName = step.substanceName ?: ""
            amount = step.amount ?: ""
            selectedAgentType = step.substanceType ?: com.labmate.app.data.SubstanceType.LIQUID
            selectedUnit = when(selectedAgentType) {
                com.labmate.app.data.SubstanceType.LIQUID -> "µL"
                com.labmate.app.data.SubstanceType.SOLID -> "mg"
                com.labmate.app.data.SubstanceType.BIOLOGICAL -> "Adet"
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            androidx.compose.animation.AnimatedVisibility(visible = isEditMode) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.GridView, contentDescription = null,
                                tint = Color(0xFF1D9E75), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Plaka Formatı", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(
                                12 to WellFormat.W12,
                                24 to WellFormat.W24,
                                48 to WellFormat.W48,
                                96 to WellFormat.W96
                            ).forEach { (size, fmt) ->
                                val isSel = labState.wellPlateFormat == fmt
                                Surface(
                                    onClick = { viewModel.setWellFormat(fmt) },
                                    modifier = Modifier.weight(1f).height(40.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSel) Color(0xFF1D9E75) else MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, if (isSel) Color(0xFF1D9E75) else MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("$size",
                                            color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            IconButton(onClick = {}, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Sıfırla",
                                    tint = Color(0xFF888780), modifier = Modifier.size(18.dp))
                            }
                        }
                        Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.FilterList, contentDescription = null,
                                tint = Color(0xFF378ADD), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Seçim Modu", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Tekli" to SelectionMode.SINGLE, "Çoklu" to SelectionMode.MULTI).forEach { (label, mode) ->
                                val isSel = labState.selectionMode == mode
                                FilterChip(
                                    selected = isSel,
                                    onClick = { viewModel.setSelectionMode(mode) },
                                    label = { Text(label, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF378ADD).copy(alpha = 0.15f),
                                        selectedLabelColor = Color(0xFF378ADD),
                                        labelColor = Color(0xFF888780)
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true, selected = isSel,
                                        selectedBorderColor = Color(0xFF378ADD),
                                        borderColor = MaterialTheme.colorScheme.outlineVariant
                                    )
                                )
                            }
                            // Madde 10 — çalışan satır/sütun/tüm hızlı seçimi (gerçek durumdan türetilir).
                            listOf("Satır", "Sütun", "Tümü").forEach { label ->
                                val fmt = labState.wellPlateFormat
                                val secili = when (label) {
                                    "Satır" -> com.labmate.app.logic.SetupIcerikMantik.satirlarSeciliMi(labState.selectedWells, fmt.rows, fmt.cols)
                                    "Sütun" -> com.labmate.app.logic.SetupIcerikMantik.sutunlarSeciliMi(labState.selectedWells, fmt.rows, fmt.cols)
                                    else -> com.labmate.app.logic.SetupIcerikMantik.tumSeciliMi(labState.selectedWells, fmt.rows, fmt.cols)
                                }
                                val vurguRenk = Color(0xFF378ADD)
                                FilterChip(
                                    selected = secili,
                                    onClick = { hizliSecim(label) },
                                    label = { Text(label, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = vurguRenk.copy(alpha = 0.15f),
                                        selectedLabelColor = vurguRenk,
                                        labelColor = Color(0xFF888780)
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true, selected = secili,
                                        selectedBorderColor = vurguRenk,
                                        borderColor = MaterialTheme.colorScheme.outlineVariant
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            androidx.compose.animation.AnimatedVisibility(visible = isEditMode) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        
                        val agentTabs = listOf(
                            Triple("Sıvı", com.labmate.app.data.SubstanceType.LIQUID, Icons.Rounded.Opacity),
                            Triple("Katı", com.labmate.app.data.SubstanceType.SOLID, Icons.Rounded.FiberManualRecord),
                            Triple("Biyolojik Örnek", com.labmate.app.data.SubstanceType.BIOLOGICAL, Icons.Rounded.BugReport)
                        )
                        val selectedTabIndex = agentTabs.indexOfFirst { it.second == selectedAgentType }.coerceAtLeast(0)
                        
                        androidx.compose.material3.TabRow(
                            selectedTabIndex = selectedTabIndex,
                            containerColor = Color.Transparent,
                            indicator = { tabPositions ->
                                androidx.compose.material3.TabRowDefaults.SecondaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTabIndex]),
                                    color = Color(0xFF1D9E75)
                                )
                            }
                        ) {
                            agentTabs.forEach { (label, type, icon) ->
                                Tab(
                                    selected = selectedAgentType == type,
                                    onClick = { 
                                        selectedAgentType = type 
                                        selectedUnit = when(type) {
                                            com.labmate.app.data.SubstanceType.LIQUID -> "µL"
                                            com.labmate.app.data.SubstanceType.SOLID -> "mg"
                                            com.labmate.app.data.SubstanceType.BIOLOGICAL -> "Adet"
                                        }
                                    },
                                    text = { 
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    },
                                    selectedContentColor = Color(0xFF1D9E75),
                                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = substanceName,
                                    onValueChange = { substanceName = it },
                                    placeholder = { Text("Madde Adı") },
                                    modifier = Modifier.weight(if (selectedAgentType == com.labmate.app.data.SubstanceType.BIOLOGICAL) 0.5f else 1f),
                                    shape = RoundedCornerShape(10.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color(0xFF1D9E75),
                                        focusedLabelColor = Color(0xFF1D9E75)
                                    )
                                )
                                if (selectedAgentType == com.labmate.app.data.SubstanceType.BIOLOGICAL) {
                                    Button(
                                        onClick = { showBiologicalPopup = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75)),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(0.5f).height(56.dp)
                                    ) {
                                        Text("Örneklerden Seç", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = when(selectedAgentType) {
                                        com.labmate.app.data.SubstanceType.LIQUID -> Icons.Rounded.Opacity
                                        com.labmate.app.data.SubstanceType.SOLID -> Icons.Rounded.MonitorWeight
                                        com.labmate.app.data.SubstanceType.BIOLOGICAL -> Icons.Rounded.Science
                                    }, 
                                    contentDescription = null,
                                    tint = Color(0xFF378ADD), 
                                    modifier = Modifier.size(18.dp)
                                )
                                OutlinedTextField(
                                    value = amount,
                                    onValueChange = { amount = it },
                                    placeholder = { Text("Miktar") },
                                    modifier = Modifier.weight(1f),
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color(0xFF1D9E75),
                                        focusedLabelColor = Color(0xFF1D9E75)
                                    )
                                )
                                com.labmate.app.ui.components.SerbestBirimSecici(
                                    birim = selectedUnit,
                                    onBirimChange = { selectedUnit = it },
                                    ekstraBirimler = listOf(com.labmate.app.ui.components.HazirBirim("McFarland", "McFarland", "McFarland")),
                                    modifier = Modifier.width(135.dp)
                                )
                                Button(
                                    onClick = {
                                        val namePart = substanceName.trim()
                                        val amtPart = amount.trim()
                                        if (namePart.isNotBlank() || amtPart.isNotBlank()) {
                                            val finalName = if (namePart.isNotBlank() && amtPart.isNotBlank()) "$namePart - $amtPart $selectedUnit"
                                                            else if (namePart.isNotBlank()) namePart
                                                            else "$amtPart $selectedUnit"
                                            viewModel.addSubstanceToSelectedWells(
                                                projectId = projectId,
                                                fileId = setupFileId,
                                                name = finalName,
                                                type = selectedAgentType,
                                                addedBy = "Araştırmacı",
                                                miktar = com.labmate.app.ui.components.parseMiktarMetni(amtPart) ?: 0.0,
                                                birim = if (amtPart.isNotBlank()) selectedUnit else ""
                                            )
                                            amount = ""
                                            substanceName = ""
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.height(56.dp)
                                ) {
                                    Text("Uygula", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                            com.labmate.app.ui.components.HazirBirimCipleri(
                                seciliBirim = selectedUnit,
                                onBirimSec = { selectedUnit = it },
                                ekstraBirimler = listOf(com.labmate.app.ui.components.HazirBirim("McFarland", "McFarland", "McFarland")),
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, Color(0xFF1D9E75).copy(alpha = 0.2f))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.GridView, null,
                            tint = Color(0xFF1D9E75), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Mikroplaka", fontWeight = FontWeight.Bold, fontSize = 13.sp,
                            modifier = Modifier.weight(1f))
                        // Madde 11 — İsimlendir modu: açıkken kuyu/satır/sütun adı yazılır.
                        FilterChip(
                            selected = isimlendirModu,
                            onClick = { isimlendirModu = !isimlendirModu },
                            label = { Text("İsimlendir", fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF1D9E75).copy(alpha = 0.18f),
                                selectedLabelColor = Color(0xFF1D9E75),
                                selectedLeadingIconColor = Color(0xFF1D9E75),
                                labelColor = Color(0xFF888780)
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true, selected = isimlendirModu,
                                selectedBorderColor = Color(0xFF1D9E75),
                                borderColor = MaterialTheme.colorScheme.outlineVariant
                            )
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    val translatedFormat = when(labState.wellPlateFormat) {
                        com.labmate.app.ui.viewmodel.WellFormat.W12 -> com.labmate.app.ui.microplate.PlateFormat.PLATE_12
                        com.labmate.app.ui.viewmodel.WellFormat.W24 -> com.labmate.app.ui.microplate.PlateFormat.PLATE_24
                        com.labmate.app.ui.viewmodel.WellFormat.W48 -> com.labmate.app.ui.microplate.PlateFormat.PLATE_48
                        com.labmate.app.ui.viewmodel.WellFormat.W96 -> com.labmate.app.ui.microplate.PlateFormat.PLATE_96
                    }

                    val translatedWells = translatedFormat.generateEmptyWells().map { w ->
                        val labWell = labState.wellStates[w.id]
                        val substances = labWell?.substances ?: emptyList()
                        val hasSubstances = substances.isNotEmpty()
                        
                        val style = if (substances.size == 1) {
                            when (substances.first().type) {
                                com.labmate.app.data.SubstanceType.LIQUID -> com.labmate.app.ui.microplate.WellContentStyle.FILLED_BLUE
                                com.labmate.app.data.SubstanceType.SOLID -> com.labmate.app.ui.microplate.WellContentStyle.FILLED_BROWN
                                com.labmate.app.data.SubstanceType.BIOLOGICAL -> com.labmate.app.ui.microplate.WellContentStyle.FILLED_RED
                            }
                        } else if (substances.size > 1) {
                            com.labmate.app.ui.microplate.WellContentStyle.FILLED_GRAY
                        } else {
                            com.labmate.app.ui.microplate.WellContentStyle.EMPTY
                        }
                        
                        val labelText = if (substances.size == 1) {
                            substances.first().name.take(3).uppercase()
                        } else if (substances.size > 1) {
                            "+${substances.size}"
                        } else {
                            ""
                        }
                        
                        w.copy(
                            isSelected = labState.selectedWells.contains(w.id),
                            contentStyle = style,
                            type = if (hasSubstances) com.labmate.app.ui.microplate.WellType.SAMPLE else com.labmate.app.ui.microplate.WellType.EMPTY,
                            label = labelText
                        )
                    }

                    val microplateState = com.labmate.app.ui.microplate.MicroplateUiState(
                        format = translatedFormat,
                        wells = translatedWells,
                        selectedWellId = if (labState.selectionMode == com.labmate.app.ui.viewmodel.SelectionMode.SINGLE) labState.selectedWells.firstOrNull() else null,
                        isMultiSelectMode = labState.selectionMode != com.labmate.app.ui.viewmodel.SelectionMode.SINGLE,
                        multiSelectedIds = if (labState.selectionMode != com.labmate.app.ui.viewmodel.SelectionMode.SINGLE) labState.selectedWells else emptySet()
                    )

                    com.labmate.app.ui.microplate.components.MicroplateGrid(
                        uiState = microplateState,
                        onWellClick = { id ->
                            if (isimlendirModu) {
                                // İsimlendir modu: kuyu adı dialogu (Madde 11).
                                etiketAc(PlakaEtiketHedef.Kuyu(id))
                            } else {
                                val namePart = substanceName.trim()
                                val amtPart = amount.trim()
                                if (isEditMode && (namePart.isNotBlank() || amtPart.isNotBlank())) {
                                    val finalName = if (namePart.isNotBlank() && amtPart.isNotBlank()) "$namePart - $amtPart $selectedUnit"
                                                    else if (namePart.isNotBlank()) namePart
                                                    else "$amtPart $selectedUnit"
                                    viewModel.addSubstanceToSpecificWell(
                                        projectId = projectId,
                                        fileId = setupFileId,
                                        wellId = id,
                                        name = finalName,
                                        type = selectedAgentType,
                                        addedBy = "Araştırmacı",
                                        miktar = com.labmate.app.ui.components.parseMiktarMetni(amtPart) ?: 0.0,
                                        birim = if (amtPart.isNotBlank()) selectedUnit else ""
                                    )
                                } else if (isEditMode) {
                                    viewModel.onWellSelected(id, !labState.selectedWells.contains(id))
                                } else {
                                    popupWellId = id
                                }
                            }
                        },
                        onWellLongClick = { id ->
                            if (isEditMode && labState.selectionMode == com.labmate.app.ui.viewmodel.SelectionMode.SINGLE) {
                                viewModel.setSelectionMode(com.labmate.app.ui.viewmodel.SelectionMode.MULTI)
                                viewModel.onWellSelected(id, true)
                            }
                        },
                        // Madde 10 — başlıklar: İsimlendir modunda etiket dialogu, değilse satır/sütun seçimi.
                        onRowClick = { harf ->
                            if (isimlendirModu) etiketAc(PlakaEtiketHedef.Satir(harf))
                            else satirSecimiDegistir(harf)
                        },
                        onColClick = { no ->
                            if (isimlendirModu) etiketAc(PlakaEtiketHedef.Sutun(no))
                            else sutunSecimiDegistir(no)
                        },
                        rowLabels = labState.rowLabels,
                        colLabels = labState.colLabels,
                        wellNames = labState.wellNames
                    )
                }
            }
        }
    }

    if (popupWellId != null) {
        val wellAd = popupWellId!!
        val entries = labState.wellEntries[wellAd] ?: emptyList()

        AlertDialog(
            onDismissRequest = { popupWellId = null },
            title = { Text("Kuyucuk $wellAd", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (entries.isEmpty()) {
                        Text("Bu kuyucukta henüz hiçbir madde bulunmuyor.", color = MaterialTheme.colorScheme.tertiary)
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)
                        ) {
                            items(entries) { entry ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(entry.substanceName, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.weight(1f))
                                            // Düzenleme modunda sil/düzenle; salt görünümde okunur liste.
                                            if (isEditMode) {
                                                androidx.compose.material3.IconButton(
                                                    onClick = { editEntryTarget = entry },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Edit, contentDescription = "Düzenle",
                                                        tint = Color(0xFF378ADD), modifier = Modifier.size(16.dp))
                                                }
                                                androidx.compose.material3.IconButton(
                                                    onClick = { deleteEntryTarget = entry },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Sil",
                                                        tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            com.labmate.app.logic.SetupIcerikMantik.miktarBirimMetni(entry) +
                                                if (entry.type == WellEntryType.OBSERVATION) " · Gözlem" else "",
                                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface
                                        )
                                        val typeStr = (entry.substanceType ?: SubstanceType.LIQUID).displayName
                                        Text("Tip: $typeStr", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                                        Text("Ekleyen: ${entry.addedBy}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                                        Text("Zaman: ${entry.timestamp}", fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                                    }
                                }
                            }
                        }
                    }
                    // Madde 5d — Kuyucuk popup'ında ölçüm bölgesi (en güncel + tarihli geçmiş).
                    Divider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 8.dp))
                    com.labmate.app.ui.components.OlcumBolumu(
                        olcumler = labState.olcumler[wellAd] ?: emptyList()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { popupWellId = null }) { Text("Kapat") }
            }
        )
    }

    // ── Madde 11 — Kuyu / satır / sütun adı dialogu (İsimlendir modu) ────────
    etiketHedef?.let { hedef ->
        val baslik = when (hedef) {
            is PlakaEtiketHedef.Kuyu -> "Kuyu ${hedef.id} adı"
            is PlakaEtiketHedef.Satir -> "Satır ${hedef.harf} adı"
            is PlakaEtiketHedef.Sutun -> "Sütun ${hedef.no} adı"
        }
        val ipucu = when (hedef) {
            is PlakaEtiketHedef.Kuyu -> "Örn. Kontrol. Boş bırakırsanız kuyu kimliği (örn. A1) gösterilir."
            is PlakaEtiketHedef.Satir -> "Örn. Örnek. Boş bırakırsanız varsayılan harf (A) kullanılır."
            is PlakaEtiketHedef.Sutun -> "Örn. 0 dk. Boş bırakırsanız varsayılan numara (1) kullanılır."
        }

        AlertDialog(
            onDismissRequest = { etiketHedef = null },
            title = { Text(baslik, fontWeight = FontWeight.Bold) },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(ipucu, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = etiketMetni,
                        onValueChange = { etiketMetni = it.take(24) },
                        singleLine = true,
                        label = { Text("Ad") },
                        placeholder = { Text("Ad girin") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (yazimKosulu()) {
                            val tur = when (hedef) {
                                is PlakaEtiketHedef.Kuyu -> com.labmate.app.data.SetupEtiketTuru.KUYU
                                is PlakaEtiketHedef.Satir -> com.labmate.app.data.SetupEtiketTuru.SATIR
                                is PlakaEtiketHedef.Sutun -> com.labmate.app.data.SetupEtiketTuru.SUTUN
                            }
                            val anahtar = when (hedef) {
                                is PlakaEtiketHedef.Kuyu -> hedef.id
                                is PlakaEtiketHedef.Satir -> hedef.harf.toString()
                                is PlakaEtiketHedef.Sutun -> hedef.no.toString()
                            }
                            viewModel.setupEtiketYaz(projectId, setupFileId, tur, anahtar, etiketMetni)
                        }
                        etiketHedef = null
                    }
                ) { Text("Kaydet", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { etiketHedef = null }) { Text("Vazgeç") }
            }
        )
    }

    // Faz 23 — Kuyucuk girişi silme onayı (kalıcı: repository.deleteWellEntry + audit).
    deleteEntryTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteEntryTarget = null },
            title = { Text("Girişi Sil", fontWeight = FontWeight.Bold) },
            text = { Text("'${entry.substanceName}' girişi (Kuyucuk ${popupWellId ?: ""}) kalıcı olarak silinsin mi? Bu işlem deney kaydından da izlenir.") },
            confirmButton = {
                TextButton(onClick = {
                    val well = popupWellId
                    if (well != null && projectId.isNotBlank() && setupFileId.isNotBlank()) {
                        viewModel.deleteWellEntry(projectId, setupFileId, well, entry.id)
                    }
                    deleteEntryTarget = null
                }) { Text("Sil", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteEntryTarget = null }) { Text("Vazgeç") } }
        )
    }

    // Faz 23 — Kuyucuk girişi düzenleme (ad/miktar/birim; repository.updateWellEntry + tazeleLabState).
    editEntryTarget?.let { entry ->
        var adText by remember(entry.id) { mutableStateOf(entry.substanceName) }
        var miktarText by remember(entry.id) {
            mutableStateOf(if (entry.amount == 0.0 && entry.type == WellEntryType.OBSERVATION) "" else entry.amount.toString())
        }
        var birimText by remember(entry.id) { mutableStateOf(entry.unit.ifBlank { "µL" }) }
        var hata by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editEntryTarget = null },
            title = { Text("Girişi Düzenle", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(entry.substanceName, fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                    OutlinedTextField(
                        value = adText, onValueChange = { adText = it; hata = null },
                        label = { Text("Madde Adı") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = miktarText, onValueChange = { miktarText = it; hata = null },
                        label = { Text("Miktar") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = birimText, onValueChange = { birimText = it },
                        label = { Text("Birim") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    )
                    hata?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ad = adText.trim()
                    val miktar = miktarText.trim().replace(',', '.').toDoubleOrNull()
                    when {
                        ad.isBlank() -> hata = "Madde adı boş olamaz."
                        miktar == null -> hata = "Miktar geçerli bir sayı olmalıdır."
                        else -> {
                            val well = popupWellId
                            if (well != null && projectId.isNotBlank() && setupFileId.isNotBlank()) {
                                viewModel.updateWellEntry(
                                    projectId = projectId, fileId = setupFileId,
                                    wellName = well, entryId = entry.id,
                                    yeniAd = ad, yeniMiktar = miktar,
                                    yeniBirim = birimText.trim().ifBlank { "µL" }
                                )
                            }
                            editEntryTarget = null
                        }
                    }
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { editEntryTarget = null }) { Text("Vazgeç") } }
        )
    }

    if (showBiologicalPopup) {
        val linkedSamples = project.samples.filter { experiment.sampleIds.contains(it.sampleId) }
        val unlinkedSamples = project.samples.filter { !experiment.sampleIds.contains(it.sampleId) }
        val activeList = if (biologicalPopupTab == 0) linkedSamples else unlinkedSamples

        AlertDialog(
            onDismissRequest = { showBiologicalPopup = false },
            title = { Text("Biyolojik Örnek Seç", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.TabRow(selectedTabIndex = biologicalPopupTab) {
                        Tab(
                            selected = biologicalPopupTab == 0,
                            onClick = { biologicalPopupTab = 0 },
                            text = { Text("Deneye Bağlılar", fontSize = 12.sp) }
                        )
                        Tab(
                            selected = biologicalPopupTab == 1,
                            onClick = { biologicalPopupTab = 1 },
                            text = { Text("Diğer Örnekler", fontSize = 12.sp) }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (activeList.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Örnek bulunamadı.", color = MaterialTheme.colorScheme.tertiary, fontSize = 13.sp)
                        }
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(activeList) { sample ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (biologicalPopupTab == 1) {
                                                sampleToConfirm = sample
                                            } else {
                                                substanceName = sample.name
                                                showBiologicalPopup = false
                                            }
                                        }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                        Text(sample.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text(
                                            "Miktar: ${sample.currentAmount} ${sample.unit}",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showBiologicalPopup = false }) { Text("Kapat") }
            }
        )
    }

    if (sampleToConfirm != null) {
        AlertDialog(
            onDismissRequest = { sampleToConfirm = null },
            title = { Text("Örneği Deneye Bağla", fontWeight = FontWeight.Bold) },
            text = { Text("${sampleToConfirm!!.name} bu deneye bağlansın mı?") },
            confirmButton = {
                Button(
                    onClick = {
                        val sample = sampleToConfirm!!
                        // Add to experiment.sampleIds
                        val updatedExp = experiment.copy(sampleIds = java.util.concurrent.CopyOnWriteArrayList(experiment.sampleIds).apply { add(sample.sampleId) })
                        val updatedList = java.util.concurrent.CopyOnWriteArrayList(project.experiments.map { if (it.id == experiment.id) updatedExp else it })
                        onUpdateProject(project.copy(experiments = updatedList))
                        
                        // Auto-fill and close popup
                        substanceName = sample.name
                        biologicalPopupTab = 0 // switch to linked for future
                        showBiologicalPopup = false
                        sampleToConfirm = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Evet, Bağla")
                }
            },
            dismissButton = {
                TextButton(onClick = { sampleToConfirm = null }) { Text("İptal") }
            }
        )
    }
}

@Composable
private fun SetupProtocolTabContent(
    viewModel: com.labmate.app.ui.viewmodel.ExperimentViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
) {
    val uiState by viewModel.state.collectAsState()
    val steps = uiState.protocolSteps

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.FactCheck, null,
                        tint = Color(0xFF1D9E75), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Protokol Adımları", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
            if (steps.isEmpty()) {
                item {
                    Text("Henüz adım eklenmemiş. Yeni adım eklemek için + butonunu kullanın.", color = Color(0xFF888780), fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp))
                }
            } else {
                itemsIndexed(steps) { index, step ->
                    val status = if (step.completedAt != null) "Tamamlandı" 
                                 else if (uiState.currentStepIndex == index) "Aktif" 
                                 else "Bekliyor"
                    
                    val (badgeText, badgeTextColor, badgeBgColor) = when (status) {
                        "Tamamlandı" -> Triple("Tamamlandı", Color(0xFF1D9E75), Color(0xFFE1F5EE))
                        "Aktif" -> Triple("Aktif", Color(0xFFBA7517), Color(0xFFFAEEDA))
                        else -> Triple("Bekliyor", Color(0xFF888780), Color(0xFFF1EFE8))
                    }
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = com.labmate.app.ui.components.adimArkaplanRenk(
                                step.type,
                                step.durationSeconds
                            )
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                modifier = Modifier.size(28.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = badgeBgColor
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        if (status == "Tamamlandı") Icons.Rounded.Check
                                        else if (status == "Aktif") Icons.Rounded.PlayArrow
                                        else Icons.Rounded.Schedule,
                                        null, tint = badgeTextColor, modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                val adimMetin = com.labmate.app.ui.components.adimMetinRengi(step.type)
                                Text(
                                    when (step.type) {
                                        "WAIT" -> "Bekleme: ${step.durationSeconds} sn"
                                        else -> step.action.ifEmpty { "Adım ${index + 1}" }
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = adimMetin
                                )
                                if (step.type == "MEASUREMENT" || step.description.isNotEmpty() || step.completedAt != null) {
                                    val descText = buildString {
                                        if (step.type == "MEASUREMENT") {
                                            append(com.labmate.app.ui.screens.olcumAdimiMetni(step))
                                        } else if (step.description.isNotEmpty()) {
                                            append(step.description)
                                        }
                                        if (step.completedAt != null) {
                                            if (isNotEmpty()) append(" - ")
                                            append("Tamamlandı: ${step.completedAt}")
                                        }
                                    }
                                    if (descText.isNotBlank()) {
                                        Text(descText, fontSize = 11.sp, color = adimMetin.copy(alpha = 0.8f))
                                    }
                                }
                            }
                            Surface(shape = RoundedCornerShape(4.dp), color = badgeBgColor) {
                                Text(badgeText, color = badgeTextColor, fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = { viewModel.advanceToNextStep() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Sonraki Adım", color = Color.White)
                }
            }
        }
        FloatingActionButton(
            onClick = {
                viewModel.addProtocolStep(com.labmate.app.data.ProcedureStep(type = "ACTION", action = "Yeni Adım"))
            },
            containerColor = Color(0xFF1D9E75),
            contentColor = Color.White,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).size(48.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Adım Ekle")
        }
    }
}

@Composable
private fun SetupSummaryTabContent(
    labState: com.labmate.app.ui.viewmodel.LabState,
    container: com.labmate.app.data.ExperimentSetupContainer,
    onEditMeta: () -> Unit = {}
) {
    val setupType = container.setupType.uppercase()

    // Branch summary metrics by setup type
    val topRowMetrics: List<Triple<String, String, Color>>
    val bottomRowMetrics: List<Triple<String, String, Color>>
    when (setupType) {
        "BOTTLE" -> {
            val capacity = (container.volumeMl ?: 1000.0).coerceAtLeast(1.0)
            val totalAdded = labState.bottleEntries.sumOf { it.amount }
            val fillPct = ((totalAdded / capacity) * 100.0).coerceIn(0.0, 999.0)
            topRowMetrics = listOf(
                Triple("${hacimMetni(capacity)} mL", "Kapasite", Color(0xFF378ADD)),
                Triple("${hacimMetni(totalAdded)} mL", "Toplam Eklenen", Color(0xFF1D9E75))
            )
            bottomRowMetrics = listOf(
                Triple("%${fillPct.toInt()}", "Doluluk Oranı", Color(0xFF7F77DD)),
                Triple("${labState.bottleEntries.size}", "Kayıtlı Madde", Color(0xFFBA7517))
            )
        }
        "TUBERACK" -> {
            val filledTubes = labState.tubeEntries.count { it.value.isNotEmpty() }
            val totalEntries = labState.tubeEntries.values.sumOf { it.size }
            topRowMetrics = listOf(
                Triple("${labState.tubeCount}", "Toplam Tüp", Color(0xFF378ADD)),
                Triple("$filledTubes", "Dolu Tüp", Color(0xFF1D9E75))
            )
            bottomRowMetrics = listOf(
                Triple("${labState.selectedTubes.size}", "Seçili Tüp", Color(0xFF7F77DD)),
                Triple("$totalEntries", "Kayıtlı İşlem", Color(0xFFBA7517))
            )
        }
        "PETRI" -> {
            val petris = container.petris ?: emptyList()
            val incubating = petris.count { it.status == PetriIncubationStatus.INCUBATING }
            val completed = petris.count { it.status == PetriIncubationStatus.COMPLETED }
            topRowMetrics = listOf(
                Triple("${petris.size}", "Toplam Petri", Color(0xFF1D9E75)),
                Triple("$incubating", "İnkübasyonda", Color(0xFF378ADD))
            )
            bottomRowMetrics = listOf(
                Triple("$completed", "Tamamlanan", Color(0xFF7F77DD)),
                Triple("${labState.olcumler.size}", "Ölçüm Hedefi", Color(0xFFBA7517))
            )
        }
        "ERLEN" -> {
            val erlens = container.erlens ?: emptyList()
            val toplamSivi = erlens.sumOf { ErlenKulturMantigi.toplamHacimMl(it) }
            val ortDoluluk = if (erlens.isNotEmpty()) {
                erlens.map { ErlenKulturMantigi.dolulukYuzdesi(it) }.average()
            } else 0.0
            val toplamOlcum = erlens.sumOf { it.populationHistory.size }
            topRowMetrics = listOf(
                Triple("${erlens.size}", "Toplam Erlen", Color(0xFF1D9E75)),
                Triple("${hacimMetni(toplamSivi)} mL", "Toplam Sıvı", Color(0xFF378ADD))
            )
            bottomRowMetrics = listOf(
                Triple("%${ortDoluluk.toInt()}", "Ort. Doluluk", Color(0xFF7F77DD)),
                Triple("$toplamOlcum", "Popülasyon Ölçümü", Color(0xFFBA7517))
            )
        }
        else -> {
            val totalWells = labState.wellPlateFormat.rows * labState.wellPlateFormat.cols
            val filledWells = labState.wellEntries.count { it.value.isNotEmpty() }
            val totalEntries = labState.wellEntries.values.sumOf { it.size }
            topRowMetrics = listOf(
                Triple("$filledWells / $totalWells", "Dolu Kuyucuk", Color(0xFF1D9E75)),
                Triple("${labState.selectedWells.size}", "Seçili Kuyucuk", Color(0xFF378ADD))
            )
            bottomRowMetrics = listOf(
                Triple("$totalEntries", "Toplam Kayıt", Color(0xFF7F77DD)),
                Triple("${labState.olcumler.size}", "Ölçüm Hedefi", Color(0xFFBA7517))
            )
        }
    }

    // Resolve reagent distribution entries
    val reagentRows: List<Triple<String, String, String>> = when (setupType) {
        "BOTTLE" -> labState.bottleEntries.map { entry ->
            Triple(entry.substanceName, "${hacimMetni(entry.amount)} ${entry.unit}".trim(), entry.typeName)
        }
        "ERLEN" -> (container.erlens ?: emptyList()).flatMap { flask ->
            flask.components.map { comp ->
                Triple(comp.mediaName, "${hacimMetni(comp.volumeMl)} mL", flask.code)
            }
        }
        "TUBERACK" -> labState.tubeEntries.toSortedMap().flatMap { (tubeId, entries) ->
            val label = labState.tubeNames[tubeId] ?: "Tüp $tubeId"
            entries.map { e ->
                val amtStr = "${hacimMetni(e.amount)} ${e.unit}".trim()
                Triple(e.substanceName, amtStr, label)
            }
        }
        else -> labState.wellEntries.toSortedMap().flatMap { (wellId, entries) ->
            val label = labState.wellNames[wellId]?.takeIf { it.isNotBlank() }?.let { "$wellId ($it)" } ?: wellId
            entries.map { e ->
                val amtStr = "${hacimMetni(e.amount)} ${e.unit}".trim()
                Triple(e.substanceName, amtStr, label)
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Konum & İnkübasyon Koşulları", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        TextButton(onClick = onEditMeta, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Düzenle", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Column {
                            Text("Nerede Olduğu / Konum", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                container.location?.takeIf { it.isNotBlank() } ?: "Belirtilmedi",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Thermostat, contentDescription = null, tint = Color(0xFFD85A30), modifier = Modifier.size(18.dp))
                        Column {
                            Text("İnkübasyon Koşulları", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                container.incubationConditions?.takeIf { it.isNotBlank() } ?: "Belirtilmedi",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
        item {
            Text(
                when (setupType) {
                    "BOTTLE" -> "Şişe Özeti"
                    "ERLEN" -> "Erlen Kültür Özeti"
                    "PETRI" -> "Petri Özeti"
                    else -> "Özet Metrikler"
                },
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                topRowMetrics.forEach { (value, label, color) ->
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.08f)),
                        border = BorderStroke(1.dp, color.copy(alpha = 0.2f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(label, fontSize = 11.sp, color = Color(0xFF888780))
                        }
                    }
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                bottomRowMetrics.forEach { (value, label, color) ->
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.08f)),
                        border = BorderStroke(1.dp, color.copy(alpha = 0.2f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(label, fontSize = 11.sp, color = Color(0xFF888780))
                        }
                    }
                }
            }
        }
        // Madde 5e — düzeneğin özeti: hedef → güncel ölçümler (pH 7.2 · OD 0.45).
        item {
            com.labmate.app.ui.components.OlcumOzetiKarti(olcumlerByHedef = labState.olcumler)
        }
        item {
            Divider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))
            Text("Reaktif Dağılımı (${reagentRows.size})", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        if (reagentRows.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.Science, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Henüz reaktif atanmadı.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        reagentRows.forEachIndexed { idx, (name, amountStr, badge) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    if (amountStr.isNotBlank()) {
                                        Text(amountStr, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        badge,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (idx < reagentRows.lastIndex) {
                                Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            }
                        }
                    }
                }
            }
        }
        item {
            Button(
                onClick = {},
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Analiz Önerisi Al", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun SetupBottleTabContent(
    labState: com.labmate.app.ui.viewmodel.LabState,
    viewModel: LabMateViewModel,
    isEditMode: Boolean,
    project: Project,
    experiment: Experiment,
    container: com.labmate.app.data.ExperimentSetupContainer,
    onUpdateProject: (Project) -> Unit,
    onSaveVolume: (Double) -> Unit = {},
    // Faz 23 — kalıcı şişe girişi işlemleri için bağlam:
    projectId: String = "",
    setupFileId: String = ""
) {
    var amount by remember { mutableStateOf("") }
    var substanceName by remember { mutableStateOf("") }
    var selectedUnit by remember { mutableStateOf("mL") }
    var selectedAgentType by remember { mutableStateOf(com.labmate.app.data.SubstanceType.LIQUID) }
    var volumeText by remember { mutableStateOf(hacimMetni(container.volumeMl)) }
    var volumeHata by remember { mutableStateOf<String?>(null) }
    var siseHatasi by remember { mutableStateOf<String?>(null) }
    // Faz 23 — şişe girişi silme/düzenleme durumları:
    var deleteBottleTarget by remember { mutableStateOf<BottleEntry?>(null) }
    var editBottleTarget by remember { mutableStateOf<BottleEntry?>(null) }
    // Şişe tıklamasında açılan salt görünüm içerik listesi.
    var showBottlePopup by remember { mutableStateOf(false) }

    val totalVolume = parseMiktarMetni(volumeText)?.takeIf { it > 0.0 } ?: (container.volumeMl ?: 1000.0)
    val entries = labState.bottleEntries

    val layers = entries.map { entry ->
        val pct = ((entry.amount / totalVolume) * 100).toFloat()
        val color = when (entry.typeName) {
            "Sıvı" -> Color(0xFF378ADD)
            "Biyolojik" -> Color(0xFF1D9E75)
            "Katı" -> Color(0xFFD85A30)
            else -> Color(0xFF378ADD)
        }
        com.labmate.app.ui.components.LabLayer(fillPercent = pct, color = color, name = entry.substanceName)
    }

    // Yatay modda dikey Column'ta form + hacim satırı şişeyi eziyordu (erişilemez
    // / üst üste binme). Yatay modda iki sütun: sol form, sağ şişe — dikey modda
    // mevcut Column düzeni korunur.
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp

    // Form içeriği (madde ekleme kartı + hacim satırı) her iki düzende ortak kullanılır.
    val formContent: @Composable () -> Unit = {
        com.labmate.app.ui.components.SubstanceEditCard(
            isEditMode = isEditMode,
            project = project,
            experiment = experiment,
            amount = amount,
            onAmountChange = { amount = it; siseHatasi = null },
            substanceName = substanceName,
            onSubstanceNameChange = { substanceName = it; siseHatasi = null },
            selectedUnit = selectedUnit,
            onSelectedUnitChange = { selectedUnit = it },
            selectedAgentType = selectedAgentType,
            onSelectedAgentTypeChange = { selectedAgentType = it },
            onApply = {
                val ad = substanceName.trim()
                val sayi = parseMiktarMetni(amount.trim())
                if (ad.isBlank()) {
                    siseHatasi = "Madde adı zorunludur."
                } else if (sayi != null) {
                    val typeName = when (selectedAgentType) {
                        com.labmate.app.data.SubstanceType.LIQUID -> "Sıvı"
                        com.labmate.app.data.SubstanceType.BIOLOGICAL -> "Biyolojik"
                        com.labmate.app.data.SubstanceType.SOLID -> "Katı"
                    }
                    if (projectId.isNotBlank() && setupFileId.isNotBlank()) {
                        // Faz 23 — kalıcı: repository.addWellEntry("BOTTLE_MAIN") + audit.
                        viewModel.addEntryToBottle(
                            projectId = projectId,
                            fileId = setupFileId,
                            substanceName = ad,
                            amount = sayi,
                            unit = selectedUnit,
                            typeName = typeName
                        )
                    }
                    amount = ""
                    substanceName = ""
                    siseHatasi = null
                }
            },
            applyLabel = "Şişeye Ekle",
            applyHint = siseHatasi,
            onLinkSample = { sample ->
                if (!experiment.sampleIds.contains(sample.sampleId)) {
                    val updatedExp = experiment.copy(
                        sampleIds = java.util.concurrent.CopyOnWriteArrayList(experiment.sampleIds).apply { add(sample.sampleId) }
                    )
                    val updatedList = java.util.concurrent.CopyOnWriteArrayList(
                        project.experiments.map { if (it.id == experiment.id) updatedExp else it }
                    )
                    onUpdateProject(project.copy(experiments = updatedList))
                }
            }
        )

        if (isEditMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WaterDrop,
                    contentDescription = null,
                    tint = Color(0xFF378ADD),
                    modifier = Modifier.size(18.dp)
                )
                OutlinedTextField(
                    value = volumeText,
                    onValueChange = { yeni -> volumeText = yeni; volumeHata = null },
                    label = { Text("Hacim (mL)") },
                    placeholder = { Text("Örn: 500") },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = volumeHata != null,
                    supportingText = { volumeHata?.let { hata -> Text(hata, fontSize = 11.sp) } },
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF1D9E75),
                        focusedLabelColor = Color(0xFF1D9E75)
                    )
                )
                Button(
                    onClick = {
                        val hata = miktarDogrulamaHatasi(volumeText, zorunlu = true)
                        val sayi = parseMiktarMetni(volumeText)
                        when {
                            hata != null -> volumeHata = hata
                            sayi != null && sayi <= 0.0 -> volumeHata = "Hacim sıfırdan büyük olmalıdır."
                            sayi != null -> { onSaveVolume(sayi); volumeHata = null }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D9E75)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(56.dp)
                ) {
                    Text("Kaydet", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Faz 23 — Şişe içeriği listesi (görüntüleme her zaman; sil/düzenle edit modunda).
        // Katmanlar (LabGlassware) labState.bottleEntries'ten türetilir → bu liste değişiminde
        // doluluk/renkler kendiliğinden güncellenir (canlı güncelleme altyapısı).
        if (entries.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Şişe İçeriği (${entries.size} kayıt)",
                        fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    entries.forEach { entry ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.substanceName, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                Text("${entry.amount} ${entry.unit} · ${entry.typeName}",
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                            }
                            if (isEditMode) {
                                androidx.compose.material3.IconButton(
                                    onClick = { editBottleTarget = entry },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Düzenle",
                                        tint = Color(0xFF378ADD), modifier = Modifier.size(16.dp))
                                }
                                androidx.compose.material3.IconButton(
                                    onClick = { deleteBottleTarget = entry },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Sil",
                                        tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Şişe görseli: her iki düzende ortak.
    val bottleContent: @Composable () -> Unit = {
        com.labmate.app.ui.components.LabBottle(
            modifier = Modifier
                .fillMaxHeight(0.9f)
                .aspectRatio(110f / 200f)
                .clickable {
                    val eklemeYap = isEditMode && amount.isNotBlank() && substanceName.isNotBlank()
                    val amt = if (eklemeYap) parseMiktarMetni(amount) ?: 0.0 else 0.0
                    if (eklemeYap && amt > 0) {
                        val typeName = when (selectedAgentType) {
                            com.labmate.app.data.SubstanceType.LIQUID -> "Sıvı"
                            com.labmate.app.data.SubstanceType.BIOLOGICAL -> "Biyolojik"
                            com.labmate.app.data.SubstanceType.SOLID -> "Katı"
                        }
                        if (projectId.isNotBlank() && setupFileId.isNotBlank()) {
                            // Faz 23 — kalıcı: repository.addWellEntry("BOTTLE_MAIN") + audit.
                            viewModel.addEntryToBottle(
                                projectId = projectId,
                                fileId = setupFileId,
                                substanceName = substanceName.trim(),
                                amount = amt,
                                unit = selectedUnit,
                                typeName = typeName
                            )
                        }
                        amount = ""
                        substanceName = ""
                    } else {
                        // Ekleme yoksa tıklama içerik listesini açar (salt görünüm / düzenleme).
                        showBottlePopup = true
                    }
                },
            layers = layers,
            animation = com.labmate.app.ui.components.LiquidAnimation.NONE
        )
    }

    if (isLandscape) {
        // Yatay mod: sol sütun form (kaydırılabilir), sağ sütun şişe — hiçbir alan ezilmez.
        Row(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                formContent()
                Text(
                    text = "Kapasite: ${hacimMetni(totalVolume)} mL | Kayıtlı İşlem: ${entries.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box(
                modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds(),
                contentAlignment = Alignment.Center
            ) {
                bottleContent()
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            formContent()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .clipToBounds(),
                contentAlignment = Alignment.Center
            ) {
                bottleContent()
            }

            Text(
                text = "Kapasite: ${hacimMetni(totalVolume)} mL | Kayıtlı İşlem: ${entries.size}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // Şişe tıklamasında açılan içerik listesi (madde adı + miktar + birim).
    if (showBottlePopup) {
        AlertDialog(
            onDismissRequest = { showBottlePopup = false },
            title = { Text("Şişe İçeriği", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (entries.isEmpty()) {
                        Text("Bu şişede henüz hiçbir madde bulunmuyor.", color = MaterialTheme.colorScheme.tertiary)
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)
                        ) {
                            items(entries) { entry ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(entry.substanceName, fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                                            // Düzenleme modunda sil/düzenle; salt görünümde okunur liste.
                                            if (isEditMode) {
                                                androidx.compose.material3.IconButton(
                                                    onClick = { showBottlePopup = false; editBottleTarget = entry },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Edit, contentDescription = "Düzenle",
                                                        tint = Color(0xFF378ADD), modifier = Modifier.size(16.dp))
                                                }
                                                androidx.compose.material3.IconButton(
                                                    onClick = { showBottlePopup = false; deleteBottleTarget = entry },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Sil",
                                                        tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text("${entry.amount} ${entry.unit} · ${entry.typeName}",
                                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                        }
                    }
                    // Madde 5d — Şişe popup'ında ölçüm bölgesi (hedef kimliği "BOTTLE_MAIN").
                    Divider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 8.dp))
                    com.labmate.app.ui.components.OlcumBolumu(
                        olcumler = labState.olcumler[labState.bottleWellName] ?: emptyList()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showBottlePopup = false }) { Text("Kapat") }
            }
        )
    }

    // Faz 23 — Şişe girişi silme onayı (kalıcı: repository.deleteWellEntry + audit).
    deleteBottleTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteBottleTarget = null },
            title = { Text("Girişi Sil", fontWeight = FontWeight.Bold) },
            text = { Text("'${entry.substanceName}' şişe girişi kalıcı olarak silinsin mi? Bu işlem deney kaydından da izlenir.") },
            confirmButton = {
                TextButton(onClick = {
                    if (projectId.isNotBlank() && setupFileId.isNotBlank()) {
                        viewModel.deleteBottleEntry(projectId, setupFileId, entry.id)
                    }
                    deleteBottleTarget = null
                }) { Text("Sil", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteBottleTarget = null }) { Text("Vazgeç") } }
        )
    }

    // Faz 23 — Şişe girişi düzenleme (ad/miktar/birim; kalıcı: repository.updateWellEntry + audit).
    editBottleTarget?.let { entry ->
        var adText by remember(entry.id) { mutableStateOf(entry.substanceName) }
        var miktarText by remember(entry.id) { mutableStateOf(entry.amount.toString()) }
        var birimText by remember(entry.id) { mutableStateOf(entry.unit.ifBlank { "mL" }) }
        var hata by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editBottleTarget = null },
            title = { Text("Girişi Düzenle", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = adText, onValueChange = { adText = it; hata = null },
                        label = { Text("Madde Adı") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = miktarText, onValueChange = { miktarText = it; hata = null },
                        label = { Text("Miktar (mL)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = birimText, onValueChange = { birimText = it },
                        label = { Text("Birim") }, singleLine = true,
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    )
                    hata?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ad = adText.trim()
                    val miktar = miktarText.trim().replace(',', '.').toDoubleOrNull()
                    when {
                        ad.isBlank() -> hata = "Madde adı boş olamaz."
                        miktar == null -> hata = "Miktar geçerli bir sayı olmalıdır."
                        else -> {
                            if (projectId.isNotBlank() && setupFileId.isNotBlank()) {
                                viewModel.updateWellEntry(
                                    projectId = projectId, fileId = setupFileId,
                                    wellName = labState.bottleWellName, entryId = entry.id,
                                    yeniAd = ad, yeniMiktar = miktar, yeniBirim = birimText.trim().ifBlank { "mL" }
                                )
                            }
                            editBottleTarget = null
                        }
                    }
                }) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { editBottleTarget = null }) { Text("Vazgeç") } }
        )
    }
}
