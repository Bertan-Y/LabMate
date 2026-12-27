package com.labmate.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.labmate.app.R
import com.labmate.app.data.Project
import com.labmate.app.logic.ProjectProgress
import com.labmate.app.logic.SecurityAuthManager
import com.labmate.app.ui.viewmodel.LabMateViewModel
import androidx.fragment.app.FragmentActivity
import androidx.compose.ui.platform.LocalContext

import android.content.Context
import android.content.ContextWrapper

import android.widget.Toast

/** Masaüstü çan rengi `core.js:319` → `text-[#facc15]`. */
private val BellColor = Color(0xFFFACC15)

fun Context.findFragmentActivity(): FragmentActivity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is FragmentActivity) return context
        context = context.baseContext
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: LabMateViewModel,
    windowSize: WindowWidthSizeClass,
    onProjectClick: (String) -> Unit,
    onSettingsClick: () -> Unit,
    onLogsClick: () -> Unit
) {
    val projects by viewModel.projects.collectAsState()
    val unlockState by viewModel.projectUnlock.collectAsState()
    val isDriveConnected by viewModel.isDriveConnected.collectAsState()
    val driveSync by viewModel.driveSyncState.collectAsState()
    val activeTimers by viewModel.activeTimers.collectAsState()
    val maximizedTimerId by viewModel.maximizedTimerId.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var projectToDelete by remember { mutableStateOf<Project?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    
    val context = LocalContext.current
    val authManager = remember { 
        context.findFragmentActivity()?.let { SecurityAuthManager(it) }
    }

    val filteredProjects = remember(projects, searchQuery) {
        projects.filter {
            com.labmate.app.logic.AramaEslestirici.eslesiyorMu(it.ad, searchQuery)
        }
    }

    // Adaptive columns based on window size
    val columns = when (windowSize) {
        WindowWidthSizeClass.Compact -> 1
        WindowWidthSizeClass.Medium -> 2
        WindowWidthSizeClass.Expanded -> 3
        else -> 1
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // App Bar
            TopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(R.string.home_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            stringResource(R.string.app_version),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onLogsClick) {
                        Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.logs), tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = onSettingsClick) {
                        Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings), tint = MaterialTheme.colorScheme.primary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (windowSize == WindowWidthSizeClass.Expanded) 32.dp else 16.dp, vertical = 16.dp),
                placeholder = { Text(stringResource(R.string.search_projects), color = MaterialTheme.colorScheme.tertiary) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                shape = RoundedCornerShape(15.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedBorderColor = MaterialTheme.colorScheme.primary
                )
            )

            AnimatedVisibility(
                visible = isDriveConnected,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
                modifier = Modifier.padding(
                    horizontal = if (windowSize == WindowWidthSizeClass.Expanded) 32.dp else 16.dp
                )
            ) {
                DriveSyncStatusRow(
                    state = driveSync,
                    onRefresh = viewModel::driveSenkronizeEt
                )
            }

            // Project Grid (Adaptive)
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (filteredProjects.isEmpty()) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(columns) }) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 100.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.SearchOff, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.tertiary)
                            Text(stringResource(R.string.no_projects_found), color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    items(
                        items = filteredProjects, 
                        key = { it.id },
                        contentType = { "project_card" }
                    ) { project ->
                        ProjectCard(
                            project,
                            onClick = {
                                if (project.isReadable) {
                                    onProjectClick(project.id)
                                }
                            },
                            onLongClick = {
                                 projectToDelete = project
                                 showDeleteDialog = true
                            },
                            unlockState = unlockState,
                            onRetryPassword = viewModel::retryProjectWithPassword,
                            onUnlockDismiss = viewModel::clearProjectUnlock
                        )
                    }
                }
            }
        }

        // FAB
        FloatingActionButton(
            onClick = { showAddDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.create_new_project), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(32.dp))
        }

        // Projesiz / Aktif Zamanlayıcılar Çubuğu (Ana Ekranda da görünür)
        if (activeTimers.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 24.dp, end = 88.dp)
                    .fillMaxWidth()
                    .height(64.dp),
                color = Color.Transparent
            ) {
                androidx.compose.foundation.lazy.LazyRow(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(activeTimers.size) { i ->
                        com.labmate.app.ui.components.TimerChip(
                            timer = activeTimers[i],
                            onClick = { viewModel.maximizeTimer(activeTimers[i].id) },
                            onDismiss = { viewModel.stopTimer(activeTimers[i].id) }
                        )
                    }
                }
            }
        }

        maximizedTimerId?.let { id ->
            activeTimers.find { it.id == id }?.let { timer ->
                com.labmate.app.ui.components.FullScreenTimerView(
                    timer = timer,
                    onMinimize = { viewModel.maximizeTimer(null) },
                    onStop = { viewModel.stopTimer(timer.id) }
                )
            }
        }
    }

    if (showAddDialog) {
        var newProjectName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.create_new_project), color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Column {
                    Text(stringResource(R.string.enter_project_name), color = MaterialTheme.colorScheme.tertiary, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = newProjectName,
                        onValueChange = { newProjectName = it },
                        placeholder = { Text(stringResource(R.string.project_name_hint), color = MaterialTheme.colorScheme.tertiary) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newProjectName.isNotBlank()) {
                            viewModel.createProject(newProjectName)
                            showAddDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(stringResource(R.string.create), color = MaterialTheme.colorScheme.onPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text(stringResource(R.string.cancel), color = MaterialTheme.colorScheme.tertiary)
                }
            }
        )
    }

    if (showDeleteDialog && projectToDelete != null) {
        val project = projectToDelete!!
        AlertDialog(
            onDismissRequest = {
                showDeleteDialog = false
                projectToDelete = null
            },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Projeyi Sil?", color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Text(
                    "\"${project.ad}\" projesini ve tüm verilerini silmek istediğinizden emin misiniz? Bu işlem geri alınamaz ve Drive üzerindeki yedeği de silinecektir.",
                    color = MaterialTheme.colorScheme.tertiary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteProject(project.id)
                        showDeleteDialog = false
                        projectToDelete = null
                        Toast.makeText(context, "Proje silindi", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Evet", color = MaterialTheme.colorScheme.onError)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDeleteDialog = false
                    projectToDelete = null
                }) {
                    Text("Hayır", color = MaterialTheme.colorScheme.tertiary)
                }
            }
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ProjectCard(
    project: Project,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    unlockState: com.labmate.app.ui.viewmodel.ProjectUnlockState? = null,
    onRetryPassword: (String, String) -> Unit = { _, _ -> },
    onUnlockDismiss: () -> Unit = {}
) {
    if (!project.isReadable) {
        UnreadableProjectCard(project, unlockState, onLongClick, onRetryPassword, onUnlockDismiss)
        return
    }

    val progress = ProjectProgress.of(
        total = project.todoList.size,
        done = project.todoList.count { it.done }
    )

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.7f),
        label = "ScaleAnimation"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                interactionSource = interactionSource,
                indication = null // Custom indication handled by scale
            ),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("📁", fontSize = 24.sp)
                    }
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            project.ad,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = true)
                        )
                        // Masaüstü `core.js:318-326` — proje adının sağına çan rozeti.
                        if (progress.pending > 0) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                Icons.Rounded.NotificationsActive,
                                contentDescription = stringResource(
                                    R.string.pending_tasks_count,
                                    progress.pending
                                ),
                                tint = BellColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Text(stringResource(R.string.project_start_date, project.baslangic), color = MaterialTheme.colorScheme.tertiary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            }
            Spacer(modifier = Modifier.height(15.dp))
            // Masaüstü `yapilacaklar.js:44-57` — "5/7 tamamlandı · %71"; 0 görevse satır ve çubuk gizlenir.
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.files_count, project.dosyalar.size),
                    color = MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                if (progress.hasTasks) {
                    Text(
                        stringResource(
                            R.string.progress_summary,
                            progress.done,
                            progress.total,
                            progress.percent
                        ),
                        color = if (progress.fraction == 1f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        // Dar kartlarda dosya sayısı satırı taşmasın: artan alan yüzdeye gider,
                        // gerekirse yüzde kendisi kırpılır.
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
            if (progress.hasTasks) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.background
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun UnreadableProjectCard(
    project: Project,
    unlockState: com.labmate.app.ui.viewmodel.ProjectUnlockState?,
    onLongClick: () -> Unit,
    onRetryPassword: (String, String) -> Unit,
    onUnlockDismiss: () -> Unit
) {
    var showErrorDialog by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    val isDesktopEnc = project.sourceFileName?.endsWith(".enc") == true
    val sentinelSession = remember {
        val oturum = com.labmate.app.logic.MasterKeyManager.sessionPassword
        oturum == com.labmate.app.logic.MasterKeyManager.DEVICE_CREDENTIAL_SENTINEL ||
            oturum == com.labmate.app.logic.MasterKeyManager.UNENCRYPTED_SENTINEL
    }

    // Parola doğruysa kart normal listeye döner → diyalog kendiliğinden kapanır.
    LaunchedEffect(unlockState, showPasswordDialog) {
        val durum = unlockState
        if (showPasswordDialog && durum != null && durum.projectId == project.id &&
            !durum.checking && durum.error == null
        ) {
            showPasswordDialog = false
            onUnlockDismiss()
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { showErrorDialog = true },
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
        ),
        border = androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.error)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        project.ad,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        project.sourceFileName ?: project.id,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontSize = 11.sp
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                if (isDesktopEnc) {
                    "Masaüstü şifreli projesi (.enc) — masaüstünde açın veya dışa aktarın."
                } else {
                    "Dosya silinmedi. Detaylar için dokunun; kaldırmak için basılı tutun."
                },
                color = MaterialTheme.colorScheme.onErrorContainer,
                fontSize = 12.sp
            )
            if (!isDesktopEnc) {
                if (sentinelSession) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Oturum biyometrik/parolasız açıldıysa bu proje ana parolanızı ister.",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontSize = 11.sp
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { showPasswordDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Parola ile yeniden dene")
                }
            }
        }
    }

    if (showErrorDialog) {
        AlertDialog(
            onDismissRequest = { showErrorDialog = false },
            icon = {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            },
            title = { Text("Proje Okunamadı") },
            text = {
                Column {
                    Text("Dosya: ${project.sourceFileName ?: "bilinmiyor"}")
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(project.loadError ?: "Şifre veya format hatası")
                }
            },
            confirmButton = {
                TextButton(onClick = { showErrorDialog = false }) {
                    Text("Kapat")
                }
            }
        )
    }

    if (showPasswordDialog) {
        var password by remember { mutableStateOf("") }
        val durum = unlockState?.takeIf { it.projectId == project.id }
        val bekliyor = durum?.checking == true

        AlertDialog(
            onDismissRequest = {
                showPasswordDialog = false
                onUnlockDismiss()
            },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Parola ile Yeniden Dene", color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Column {
                    Text(
                        "Bu proje parola-şifreli görünüyor. Dosyanın parolasını girin.",
                        color = MaterialTheme.colorScheme.tertiary,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Parola") },
                        singleLine = true,
                        enabled = !bekliyor,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Password
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (durum?.error != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            durum.error,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                        Text(
                            "Deneme: ${durum.attempt}",
                            color = MaterialTheme.colorScheme.tertiary,
                            fontSize = 11.sp
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onRetryPassword(project.id, password) },
                    enabled = password.isNotBlank() && !bekliyor
                ) {
                    Text(if (bekliyor) "Deneniyor..." else "Dene")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPasswordDialog = false
                    onUnlockDismiss()
                }) {
                    Text("Vazgeç")
                }
            }
        )
    }
}
