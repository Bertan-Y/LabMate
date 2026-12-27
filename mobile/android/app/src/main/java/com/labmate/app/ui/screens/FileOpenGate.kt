package com.labmate.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.labmate.app.data.LabMateRepository
import com.labmate.app.logic.DriveManager
import com.labmate.app.logic.FileOpenRouter
import com.labmate.app.logic.FileResolver
import com.labmate.app.logic.OpenTarget
import com.labmate.app.ui.viewmodel.LabMateViewModel
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun FileOpenGate(
    projectId: String,
    fileId: String,
    forceLatex: Boolean,
    viewModel: LabMateViewModel,
    repository: LabMateRepository,
    driveManager: DriveManager,
    windowSize: WindowWidthSizeClass,
    onBack: () -> Unit,
    onOpenLatex: (String, String) -> Unit
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val projectFlow = remember(projectId) { viewModel.getProject(projectId) }
    val project by projectFlow.collectAsState()
    val file = remember(project, fileId) { project?.dosyalar?.find { it.id == fileId } }

    var readyFile by remember { mutableStateOf<File?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var fileMissing by remember { mutableStateOf(false) }

    LaunchedEffect(file) {
        val proj = project ?: return@LaunchedEffect
        val entry = file ?: return@LaunchedEffect

        if (!forceLatex && FileOpenRouter.targetFor(entry.name) == OpenTarget.LATEX_EDITOR) {
            onOpenLatex(projectId, fileId)
            return@LaunchedEffect
        }

        var resolved: File? = null
        when (val result = FileResolver.resolveLocal(entry, proj, driveManager, repository)) {
            is FileResolver.Result.Ready -> resolved = result.file
            is FileResolver.Result.NeedsDriveDownload -> {
                val downloaded = FileResolver.download(entry, proj, driveManager, repository)
                if (downloaded == null) failure = "Dosya Drive'dan indirilemedi" else resolved = downloaded
            }
            is FileResolver.Result.Failed -> failure = result.reason
        }
        val readyTarget = resolved ?: return@LaunchedEffect

        if (entry.path != readyTarget.path) {
            entry.path = readyTarget.path
            viewModel.updateProject(proj)
        }

        when (FileOpenRouter.targetFor(entry.name)) {
            OpenTarget.LATEX_EDITOR, OpenTarget.TEXT_EDITOR, OpenTarget.SPREADSHEET, OpenTarget.RICH_TEXT ->
                readyFile = readyTarget
            else ->
                if (FileOpenRouter.openExternal(context, readyTarget, FileOpenRouter.mimeTypeFor(entry.name))) {
                    onBack()
                } else {
                    failure = "Bu dosya türünü açan uygulama bulunamadı"
                }
        }
    }

    LaunchedEffect(project) {
        val proj = project ?: return@LaunchedEffect
        delay(4000)
        if (readyFile == null && failure == null && proj.dosyalar.none { it.id == fileId }) {
            fileMissing = true
        }
    }

    val errorText = failure ?: if (fileMissing) "Dosya bulunamadı" else null

    LaunchedEffect(errorText) {
        if (errorText != null && readyFile == null) snackbarHostState.showSnackbar(errorText)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            readyFile != null -> EditorScreen(
                projectId = projectId,
                fileId = fileId,
                viewModel = viewModel,
                repository = repository,
                isReadOnly = false,
                windowSize = windowSize,
                onBack = onBack
            )
            errorText != null -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(errorText, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = onBack) { Text("Geri Dön") }
            }
            else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter))
    }
}
