package com.labmate.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.labmate.app.data.LabMateDatabase
import com.labmate.app.data.LabMateRepository
import com.labmate.app.logic.DriveAuthManager
import com.labmate.app.logic.DriveManager
import com.labmate.app.logic.EmergencyDeepLink
import com.labmate.app.logic.KeySyncManager
import com.labmate.app.logic.emergency.EmergencySyncManager
import com.labmate.app.ui.microplate.MicroplateScreen
import com.labmate.app.ui.screens.FileOpenGate
import com.labmate.app.ui.screens.HomeScreen
import com.labmate.app.ui.screens.LogsScreen
import com.labmate.app.ui.screens.ProjectDetailScreen
import com.labmate.app.ui.screens.SettingsScreen
import com.labmate.app.ui.theme.LabMateTheme
import com.labmate.app.ui.viewmodel.LabMateViewModel
import com.labmate.app.ui.viewmodel.LabMateViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi

class MainActivity : FragmentActivity() {

    private lateinit var viewModel: LabMateViewModel
    private var keyguardOnSuccess: (() -> Unit)? = null
    private val keyguardLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = keyguardOnSuccess
        keyguardOnSuccess = null
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            cb?.invoke()
        }
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val database = LabMateDatabase.getInstance(applicationContext)
        val repository = LabMateRepository(applicationContext)
        val driveManager = DriveManager(this)
        val keySyncManager = KeySyncManager(this)

        val factory = LabMateViewModelFactory(application, repository, driveManager, keySyncManager)
        viewModel = ViewModelProvider(this, factory)[LabMateViewModel::class.java]
        handleIntent(intent)
        com.labmate.app.widget.WidgetUpdater.schedule(this)

        setContent {
            LaunchedEffect(Unit) {
                launch(Dispatchers.IO) {
                    EmergencySyncManager.pollEmergencyAlerts(applicationContext, driveManager)
                }
            }

            val windowSize = calculateWindowSizeClass(this)
            val settingsManager = remember { com.labmate.app.logic.preferences.SettingsManager(applicationContext) }
            var isDarkMode by remember { mutableStateOf(settingsManager.isDarkMode) }

            val notifPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { _ -> }

            LaunchedEffect(Unit) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    if (androidx.core.content.ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            android.Manifest.permission.POST_NOTIFICATIONS
                        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    try {
                        val alarmManager = getSystemService(android.content.Context.ALARM_SERVICE) as? android.app.AlarmManager
                        if (alarmManager != null && !alarmManager.canScheduleExactAlarms()) {
                            if (com.labmate.app.BuildConfig.DEBUG) {
                                android.util.Log.w("MainActivity", "Exact alarm scheduling is not granted; timers will use fallback alarms.")
                            }
                        }
                    } catch (e: Exception) {
                        if (com.labmate.app.BuildConfig.DEBUG) {
                            android.util.Log.w("MainActivity", "Exact alarm check failed: ${e.message}")
                        }
                    }
                }
            }

            LaunchedEffect(Unit) {
                viewModel.checkEncryptionRequirement(settingsManager)
            }

            LabMateTheme(darkTheme = isDarkMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val isPasswordRequired by viewModel.isPasswordRequired.collectAsState()
                    val passwordError by viewModel.passwordError.collectAsState()
                    if (isPasswordRequired) {
                        var pwd by remember { mutableStateOf("") }
                        var showBiometricPrompt by remember { mutableStateOf(false) }
                        val bioKayitli = remember {
                            com.labmate.app.logic.BiometricPasswordVault.isEnrolled(this@MainActivity)
                        }

                        LaunchedEffect(Unit) {
                            if (settingsManager.isEncryptionEnabled && bioKayitli) {
                                showBiometricPrompt = true
                            }
                        }

                        if (showBiometricPrompt) {
                            LaunchedEffect(showBiometricPrompt) {
                                showBiometricPrompt = false
                                biyometrikAc()
                            }
                        }


                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = androidx.compose.ui.Alignment.Center
                        ) {
                            androidx.compose.foundation.layout.Column(
                                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)
                            ) {
                                androidx.compose.material3.Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Lock",
                                    modifier = Modifier.size(64.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                androidx.compose.material3.Text("LabMate Kilitli", style = MaterialTheme.typography.headlineMedium)
                                androidx.compose.material3.Text(
                                    text = "İlk parola girişi parolayı kaydeder. Unutursanız uygulama verileri sıfırlanır.",
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )

                                androidx.compose.material3.OutlinedTextField(
                                    value = pwd,
                                    onValueChange = { pwd = it },
                                    label = { androidx.compose.material3.Text("Master Parola") },
                                    singleLine = true,
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                                )
                                androidx.compose.material3.Button(onClick = { viewModel.submitMasterPassword(pwd) }) {
                                    androidx.compose.material3.Text("Kilidi Aç")
                                }
                                if (passwordError != null) {
                                    androidx.compose.material3.Text(
                                        text = passwordError.orEmpty(),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                }
                                if (settingsManager.isEncryptionEnabled) {
                                    androidx.compose.material3.TextButton(onClick = { showBiometricPrompt = true }) {
                                        androidx.compose.material3.Text("Parmak İzi / Yüz Tanıma ile Aç")
                                    }
                                    if (!bioKayitli) {
                                        androidx.compose.material3.Text(
                                            text = "Biyometrik kilit (parmak izi / yüz tanıma) henüz etkin değil: bir kez parolayla girin, ardından etkinleştirme önerilecek.",
                                            style = MaterialTheme.typography.bodySmall,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        var bioOner by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) {
                            val oturum = com.labmate.app.logic.MasterKeyManager.sessionPassword
                            val gercekParola = oturum != null &&
                                oturum != com.labmate.app.logic.MasterKeyManager.DEVICE_CREDENTIAL_SENTINEL &&
                                oturum != com.labmate.app.logic.MasterKeyManager.UNENCRYPTED_SENTINEL
                            val vault = com.labmate.app.logic.BiometricPasswordVault
                            bioOner = settingsManager.isEncryptionEnabled && gercekParola &&
                                !vault.isEnrolled(this@MainActivity) && !vault.isDeclined(this@MainActivity) &&
                                vault.availability(this@MainActivity) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
                        }
                        if (bioOner) {
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { bioOner = false },
                                title = { androidx.compose.material3.Text("Parmak izi / Yüz tanıma ile giriş") },
                                text = { androidx.compose.material3.Text("Bir sonraki açılışta parola yerine parmak izi veya yüz tanıma kullanmak ister misiniz? Parolanız cihazın güvenli donanımında şifreli saklanır.") },
                                confirmButton = {
                                    androidx.compose.material3.TextButton(onClick = {
                                        bioOner = false
                                        biyometrikKaydet()
                                    }) { androidx.compose.material3.Text("Etkinleştir") }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(onClick = {
                                        bioOner = false
                                        com.labmate.app.logic.BiometricPasswordVault.setDeclined(this@MainActivity, true)
                                    }) { androidx.compose.material3.Text("Şimdi değil") }
                                }
                            )
                        }
                        val navController = rememberNavController()
                        val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
                        val driveAuthError by viewModel.driveAuthError.collectAsState()

                        LaunchedEffect(driveAuthError) {
                            val message = driveAuthError ?: return@LaunchedEffect
                            snackbarHostState.showSnackbar(message)
                            viewModel.clearDriveAuthError()
                        }

                        LaunchedEffect(Unit) {
                            viewModel.pendingEmergencyDeepLink.collect { link ->
                                if (link == null) return@collect
                                viewModel.onEmergencyDeepLink(null)
                                val route = viewModel.resolveEmergencyRoute(link)
                                if (route != null) navController.navigate(route)
                            }
                        }

                        LaunchedEffect(Unit) {
                            viewModel.pendingNotificationDeepLink.collect { route ->
                                if (route == null) return@collect
                                viewModel.onNotificationDeepLink(null)
                                navController.navigate(route)
                            }
                        }

                        LaunchedEffect(Unit) {
                            viewModel.pendingWidgetDeepLink.collect { link ->
                                if (link == null) return@collect
                                viewModel.onWidgetDeepLink(null)
                                val route = viewModel.resolveWidgetRoute(link)
                                if (route != null) navController.navigate(route)
                            }
                        }

                        val pendingGlobalWidgetCalc by viewModel.pendingWidgetCalc.collectAsState()
                        if (pendingGlobalWidgetCalc) {
                            com.labmate.app.ui.components.HesapSihirbaziDialog(
                                varsayilanReaksiyonSayisi = 10,
                                onDismiss = { viewModel.onWidgetCalcConsumed() },
                                onLabDefterineEkle = { notMetni ->
                                    val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("LabMate Hesap Reçetesi", notMetni))
                                    android.widget.Toast.makeText(
                                        this@MainActivity,
                                        "Hesaplama reçetesi panoya kopyalandı.",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                    viewModel.onWidgetCalcConsumed()
                                }
                            )
                        }

                        val pendingGlobalWidgetTimerCreate by viewModel.pendingWidgetTimerCreate.collectAsState()
                        if (pendingGlobalWidgetTimerCreate) {
                            var timerName by remember { mutableStateOf("") }
                            var minutes by remember { mutableStateOf("") }
                            var seconds by remember { mutableStateOf("") }
                            val hizliSureler = remember { listOf(1, 5, 10, 15, 25, 30, 60) }

                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { viewModel.onWidgetTimerCreateConsumed() },
                                title = {
                                    androidx.compose.material3.Text(
                                        "⏱️ Hızlı Zamanlayıcı (Projesiz)",
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                    )
                                },
                                text = {
                                    androidx.compose.foundation.layout.Column(
                                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
                                    ) {
                                        androidx.compose.material3.OutlinedTextField(
                                            value = timerName,
                                            onValueChange = { timerName = it },
                                            label = { androidx.compose.material3.Text("Zamanlayıcı Adı (Opsiyonel)") },
                                            placeholder = { androidx.compose.material3.Text("Örn: İnkübasyon, Santrifüj") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        androidx.compose.material3.Text(
                                            "Hızlı Dakika Seçimi:",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                        androidx.compose.foundation.lazy.LazyRow(
                                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            items(hizliSureler.size) { idx ->
                                                val dk = hizliSureler[idx]
                                                androidx.compose.material3.AssistChip(
                                                    onClick = {
                                                        minutes = dk.toString()
                                                        seconds = "0"
                                                    },
                                                    label = { androidx.compose.material3.Text("${dk}dk") }
                                                )
                                            }
                                        }
                                        androidx.compose.foundation.layout.Row(
                                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
                                        ) {
                                            androidx.compose.material3.OutlinedTextField(
                                                value = minutes,
                                                onValueChange = { if (it.length <= 3) minutes = it.filter { c -> c.isDigit() } },
                                                label = { androidx.compose.material3.Text("Dakika") },
                                                singleLine = true,
                                                modifier = androidx.compose.ui.Modifier.weight(1f),
                                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                                                )
                                            )
                                            androidx.compose.material3.OutlinedTextField(
                                                value = seconds,
                                                onValueChange = { if (it.length <= 2) seconds = it.filter { c -> c.isDigit() } },
                                                label = { androidx.compose.material3.Text("Saniye") },
                                                singleLine = true,
                                                modifier = androidx.compose.ui.Modifier.weight(1f),
                                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                                                )
                                            )
                                        }
                                    }
                                },
                                confirmButton = {
                                    androidx.compose.material3.Button(
                                        onClick = {
                                            val m = minutes.toIntOrNull() ?: 0
                                            val s = seconds.toIntOrNull() ?: 0
                                            val total = (m * 60) + s
                                            if (total > 0) {
                                                viewModel.startTimer(
                                                    label = timerName.trim(),
                                                    seconds = total,
                                                    projectId = null,
                                                    bagimsiz = true
                                                )
                                                viewModel.onWidgetTimerCreateConsumed()
                                                android.widget.Toast.makeText(
                                                    this@MainActivity,
                                                    "Zamanlayıcı başlatıldı (${kotlin.math.ceil(total / 60.0).toInt()} dk).",
                                                    android.widget.Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    ) {
                                        androidx.compose.material3.Text("Başlat")
                                    }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(
                                        onClick = { viewModel.onWidgetTimerCreateConsumed() }
                                    ) {
                                        androidx.compose.material3.Text("İptal")
                                    }
                                }
                            )
                        }

                        Box(modifier = Modifier.fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = "home",
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable("home") {
                                HomeScreen(
                                    viewModel = viewModel,
                                    windowSize = windowSize.widthSizeClass,
                                    onProjectClick = { projectId ->
                                        navController.navigate("project/${Uri.encode(projectId)}")
                                    },
                                    onSettingsClick = {
                                        navController.navigate("settings")
                                    },
                                    onLogsClick = {
                                        navController.navigate("logs")
                                    }
                                )
                            }
                            composable("microplate") {
                                MicroplateScreen()
                            }
                            composable("settings") {
                                SettingsScreen(
                                    viewModel = viewModel,
                                    isDarkMode = isDarkMode,
                                    onDarkModeChange = { 
                                        isDarkMode = it
                                        settingsManager.isDarkMode = it
                                    },
                                    onDriveSignIn = { DriveAuthManager.launchAuth(this@MainActivity) },
                                    onVoiceSetupClick = { },
                                    onProfileClick = { navController.navigate("profile") },
                                    onBack = { navController.popBackStack() }
                                )
                            }
                            composable("profile") {
                                com.labmate.app.ui.screens.ProfileScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                            composable("logs") {
                                LogsScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                            composable("project/{projectId}") { backStackEntry ->
                                val projectId = Uri.decode(backStackEntry.arguments?.getString("projectId") ?: "")
                                ProjectDetailScreen(
                                    projectId = projectId,
                                    viewModel = viewModel,
                                    repository = repository,
                                    windowSize = windowSize.widthSizeClass,
                                    onBack = { navController.popBackStack() },
                                    onFileClick = { projectId, fileId ->
                                        navController.navigate("editor/${Uri.encode(projectId)}/${Uri.encode(fileId)}")
                                    },
                                    onNoteClick = { pid, idx -> navController.navigate("notebook/${Uri.encode(pid)}/$idx") },
                                    onProcedureClick = { pid, idx -> navController.navigate("procedure/$pid/$idx") },
                                    onTodoClick = { pid, tid -> navController.navigate("todo/$pid/$tid") },
                                    onVoiceSetupClick = { },
                                    onAuditLogsClick = { pid, pName -> 
                                        val encodedName = java.net.URLEncoder.encode(pName, "UTF-8")
                                        navController.navigate("audit/$pid?projectName=$encodedName") 
                                    }
                                )
                            }
                            composable("editor/{projectId}/{fileId}") { backStackEntry ->
                                val projectId = backStackEntry.arguments?.getString("projectId") ?: ""
                                val fileId = backStackEntry.arguments?.getString("fileId") ?: ""
                                FileOpenGate(
                                    projectId = projectId,
                                    fileId = fileId,
                                    forceLatex = false,
                                    viewModel = viewModel,
                                    repository = repository,
                                    driveManager = driveManager,
                                    windowSize = windowSize.widthSizeClass,
                                    onBack = { navController.popBackStack() },
                                    onOpenLatex = { pid, fid ->
                                        navController.navigate("latex/$pid/$fid") {
                                            popUpTo("editor/{projectId}/{fileId}") { inclusive = true }
                                        }
                                    }
                                )
                            }
                            composable("latex/{projectId}/{fileId}") { backStackEntry ->
                                val projectId = backStackEntry.arguments?.getString("projectId") ?: ""
                                val fileId = backStackEntry.arguments?.getString("fileId") ?: ""
                                FileOpenGate(
                                    projectId = projectId,
                                    fileId = fileId,
                                    forceLatex = true,
                                    viewModel = viewModel,
                                    repository = repository,
                                    driveManager = driveManager,
                                    windowSize = windowSize.widthSizeClass,
                                    onBack = { navController.popBackStack() },
                                    onOpenLatex = { _, _ -> }
                                )
                            }
                            composable("procedure/{projectId}/{procedureIndex}") { backStackEntry ->
                                val projectId = backStackEntry.arguments?.getString("projectId") ?: ""
                                val rawParam = backStackEntry.arguments?.getString("procedureIndex") ?: ""
                                val procedureIndex = rawParam.toIntOrNull() ?: -1
                                val procedureId = if (rawParam.toIntOrNull() == null && rawParam.isNotBlank()) rawParam else null
                                com.labmate.app.ui.screens.ProcedureScreen(
                                    projectId = projectId,
                                    procedureIndex = procedureIndex,
                                    procedureId = procedureId,
                                    viewModel = viewModel,
                                    repository = repository,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                            composable("notebook/{projectId}/{noteIndex}") { backStackEntry ->
                                val projectId = Uri.decode(backStackEntry.arguments?.getString("projectId") ?: "")
                                val noteIndex = backStackEntry.arguments?.getString("noteIndex")?.toIntOrNull() ?: -1
                                com.labmate.app.ui.screens.NotebookDetailScreen(
                                    projectId = projectId,
                                    noteIndex = noteIndex,
                                    viewModel = viewModel,
                                    repository = repository,
                                    onBack = { navController.popBackStack() },
                                    onProcedureClick = { pId, idx -> navController.navigate("procedure/$pId/$idx") }
                                )
                            }
                            composable("todo/{projectId}/{taskId}") { backStackEntry ->
                                val projectId = backStackEntry.arguments?.getString("projectId") ?: ""
                                val taskId = backStackEntry.arguments?.getString("taskId") ?: ""
                                com.labmate.app.ui.screens.TodoDetailScreen(
                                    projectId = projectId,
                                    taskId = taskId,
                                    viewModel = viewModel,
                                    repository = repository,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                            composable(
                                route = "audit/{projectId}?projectName={projectName}",
                                arguments = listOf(
                                    androidx.navigation.navArgument("projectName") { defaultValue = "Proje" }
                                )
                            ) { backStackEntry ->
                                val projectId = backStackEntry.arguments?.getString("projectId") ?: ""
                                val projectName = backStackEntry.arguments?.getString("projectName") ?: "Proje"
                                val context = androidx.compose.ui.platform.LocalContext.current
                                val key = keySyncManager.getPMK(projectId)?.toByteArray(Charsets.UTF_8)?.copyOf(32) ?: ByteArray(32) { 0 }
                                // FD-1-revize (Faz 19): ekran proje islem_gecmisi + yerel
                                // .log.enc zincirini birleşik gösterir → proje nesnesi gerekli.
                                val auditProject by viewModel.getProject(projectId).collectAsState()

                                com.labmate.app.ui.screens.AuditLogScreen(
                                    projectId = projectId,
                                    projectName = projectName,
                                    key = key,
                                    context = context,
                                    onBack = { navController.popBackStack() },
                                    project = auditProject
                                )
                            }
                        }
                        val incomingQrProcedure by viewModel.pendingQrProcedure.collectAsState()
                        val allProjectsForQr by viewModel.projects.collectAsState()
                        val qrCoroutineScope = androidx.compose.runtime.rememberCoroutineScope()
                        incomingQrProcedure?.let { qrProc ->
                            com.labmate.app.ui.components.IncomingProcedureImportDialog(
                                procedure = qrProc,
                                projects = allProjectsForQr,
                                onImport = { seciliIdler ->
                                    viewModel.onIncomingQrProcedure(null)
                                    qrCoroutineScope.launch {
                                        val eklenenSayi = viewModel.qrProseduruProjelereYapistir(qrProc, seciliIdler)
                                        android.widget.Toast.makeText(
                                            this@MainActivity,
                                            if (eklenenSayi > 0) "Prosedür $eklenenSayi projeye kopyalandı."
                                            else "Prosedür kopyalanamadı.",
                                            android.widget.Toast.LENGTH_LONG
                                        ).show()
                                        if (eklenenSayi == 1 && seciliIdler.isNotEmpty()) {
                                            navController.navigate("procedure/${seciliIdler.first()}/-1")
                                        }
                                    }
                                },
                                onDismiss = { viewModel.onIncomingQrProcedure(null) }
                            )
                        }

                        androidx.compose.material3.SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(androidx.compose.ui.Alignment.BottomCenter)
                                .padding(16.dp)
                        )
                        }
                    }

                    // Zamanlayıcı süresi bittiğinde (AlarmService aktifken) MainActivity kilitli veya açık
                    // hangi ekranda olursa olsun en üstte tam ekran "SÜRE BİTTİ — ALARMI KAPAT" ekranı göster!
                    val ringingAlarm by com.labmate.app.logic.receiver.AlarmService.ringingAlarm.collectAsState()
                    val currentRinging = ringingAlarm
                    if (currentRinging != null) {
                        val hasCamPerm = remember(currentRinging) {
                            androidx.core.content.ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                android.Manifest.permission.CAMERA
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        }
                        androidx.compose.runtime.DisposableEffect(currentRinging.timerId, hasCamPerm) {
                            val alarmShownAtMs = android.os.SystemClock.elapsedRealtime()
                            var gm: com.labmate.app.logic.gesture.ElHareketiYoneticisi? = null
                            var collectJob: kotlinx.coroutines.Job? = null
                            if (hasCamPerm) {
                                try {
                                    gm = com.labmate.app.logic.gesture.ElHareketiYoneticisi(
                                        this@MainActivity,
                                        lifecycleScope
                                    ).apply {
                                        baslat(this@MainActivity)
                                    }
                                    collectJob = lifecycleScope.launch {
                                        gm.hareketAkisi.collect { hareket ->
                                            if (hareket != com.labmate.app.logic.gesture.ElHareketi.YOK &&
                                                android.os.SystemClock.elapsedRealtime() - alarmShownAtMs >= 2500L
                                            ) {
                                                com.labmate.app.logic.receiver.AlarmService.stopAlarm(this@MainActivity, currentRinging.timerId)
                                            }
                                        }
                                    }
                                } catch (_: Exception) {
                                }
                            }
                            onDispose {
                                collectJob?.cancel()
                                try {
                                    gm?.durdur()
                                } catch (_: Exception) {
                                }
                            }
                        }

                        com.labmate.app.ui.activities.AlarmScreen(
                            label = currentRinging.label.uppercase(),
                            isHandGestureActive = hasCamPerm,
                            onDismiss = {
                                com.labmate.app.logic.receiver.AlarmService.stopAlarm(this@MainActivity, currentRinging.timerId)
                            },
                            onSnooze5Min = {
                                val snoozeIntent = Intent(
                                    this@MainActivity,
                                    com.labmate.app.logic.receiver.TimerReceiver::class.java
                                ).apply {
                                    action = com.labmate.app.logic.receiver.TimerReceiver.ACTION_SNOOZE_5M
                                    putExtra("TIMER_ID", currentRinging.timerId)
                                    putExtra("TIMER_LABEL", currentRinging.label)
                                    putExtra("PROJECT_ID", currentRinging.projectId)
                                    putExtra("EXPERIMENT_ID", currentRinging.experimentId)
                                    if (currentRinging.procedureIndex != null) {
                                        putExtra("PROCEDURE_INDEX", currentRinging.procedureIndex)
                                    }
                                    if (currentRinging.stepIndex != null) {
                                        putExtra("STEP_INDEX", currentRinging.stepIndex)
                                    }
                                }
                                sendBroadcast(snoozeIntent)
                                com.labmate.app.logic.receiver.AlarmService.stopAlarm(this@MainActivity, currentRinging.timerId)
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (handleOAuthRedirect(intent)) return
        val dataStr = intent?.data?.toString()
        if (com.labmate.app.logic.ProcedureQrShare.isProcedureQr(dataStr)) {
            val decoded = com.labmate.app.logic.ProcedureQrShare.decodeProcedureUri(dataStr)
            if (decoded != null) {
                viewModel.onIncomingQrProcedure(decoded)
                return
            }
        }
        viewModel.onEmergencyDeepLink(EmergencyDeepLink.parse(dataStr))
        viewModel.onWidgetDeepLink(com.labmate.app.widget.WidgetDeepLink.fromIntent(intent))

        val navProjectId = intent?.getStringExtra("NAV_PROJECT_ID")
        val navProcedureIndex = intent?.getIntExtra("NAV_PROCEDURE_INDEX", -1) ?: -1
        val targetTaskId = intent?.getStringExtra("TARGET_TASK_ID")
        if (!navProjectId.isNullOrBlank()) {
            when {
                !targetTaskId.isNullOrBlank() ->
                    viewModel.onNotificationDeepLink("todo/$navProjectId/$targetTaskId")
                navProcedureIndex >= 0 ->
                    viewModel.onNotificationDeepLink("procedure/$navProjectId/$navProcedureIndex")
                else ->
                    viewModel.onNotificationDeepLink("project/$navProjectId")
            }
        }
    }

    private fun handleOAuthRedirect(intent: Intent?): Boolean {
        val uri = intent?.data ?: return false
        if (!DriveAuthManager.isOurRedirect(uri)) return false
        lifecycleScope.launch(Dispatchers.IO) {
            val result = DriveAuthManager.handleRedirectDetailed(uri)
            withContext(Dispatchers.Main) {
                if (result.ok) {
                    viewModel.onDriveAuthorized()
                } else {
                    // state uyuşmazlığı / error parametresi / code-verifier yok:
                    // neden ayrı Türkçe mesaj olarak snackbar'a düşer.
                    viewModel.onDriveRedirectFailed(result.message.orEmpty())
                }
            }
        }
        return true
    }

    private fun keyguardDogrula(
        baslik: String,
        alt: String,
        onSuccess: () -> Unit,
        onError: (String?) -> Unit,
    ): Boolean {
        val km = getSystemService(android.content.Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        @Suppress("DEPRECATION")
        val intent = km?.createConfirmDeviceCredentialIntent(baslik, alt)
        if (intent == null) {
            onError("Cihazda ekran kilidi / yüz tanıma ayarlı değil.")
            return false
        }
        return try {
            keyguardOnSuccess = onSuccess
            keyguardLauncher.launch(intent)
            true
        } catch (e: Exception) {
            keyguardOnSuccess = null
            onError("Doğrulama ekranı açılamadı: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun biyometrikKayitAyarlariniAc(): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            try {
                val enrollIntent = Intent(android.provider.Settings.ACTION_BIOMETRIC_ENROLL).apply {
                    putExtra(
                        android.provider.Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                        com.labmate.app.logic.BiometricPasswordVault.BIOMETRIC_ONLY_AUTHENTICATORS
                    )
                }
                startActivity(enrollIntent)
                return true
            } catch (_: Exception) {
            }
        }
        return try {
            startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun biyometrikPrompt(
        baslik: String,
        alt: String,
        onSuccess: (javax.crypto.Cipher?) -> Unit,
        onError: (String?) -> Unit,
    ): androidx.biometric.BiometricPrompt =
        androidx.biometric.BiometricPrompt(
            this,
            androidx.core.content.ContextCompat.getMainExecutor(this),
            object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                    onSuccess(result.cryptoObject?.cipher)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    val iptal = errorCode == androidx.biometric.BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == androidx.biometric.BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == androidx.biometric.BiometricPrompt.ERROR_CANCELED
                    if (iptal) {
                        onError(null)
                        return
                    }
                    if (errorCode == androidx.biometric.BiometricPrompt.ERROR_NO_BIOMETRICS) {
                        biyometrikKayitAyarlariniAc()
                        onError(
                            com.labmate.app.logic.BiometricPasswordVault.reasonText(
                                androidx.biometric.BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
                            )
                        )
                        return
                    }
                    if (errorCode == androidx.biometric.BiometricPrompt.ERROR_HW_NOT_PRESENT ||
                        errorCode == androidx.biometric.BiometricPrompt.ERROR_HW_UNAVAILABLE
                    ) {
                        onError(
                            com.labmate.app.logic.BiometricPasswordVault.reasonText(
                                androidx.biometric.BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
                            )
                        )
                        return
                    }
                    onError(errString.toString())
                }
            }
        )

    private fun bioPromptInfo(baslik: String, alt: String): androidx.biometric.BiometricPrompt.PromptInfo {
        val auths = com.labmate.app.logic.BiometricPasswordVault.BIOMETRIC_ONLY_AUTHENTICATORS
        return androidx.biometric.BiometricPrompt.PromptInfo.Builder()
            .setTitle(baslik)
            .setSubtitle(alt)
            .setAllowedAuthenticators(auths)
            .setConfirmationRequired(false)
            .setNegativeButtonText("Parola kullan")
            .build()
    }

    /** Kilit ekranı: Keystore'daki parolayı parmak izi veya yüz tanıma ile açar. */
    private fun biyometrikAc() {
        val vault = com.labmate.app.logic.BiometricPasswordVault
        val durum = vault.biometricAvailability(this)
        if (durum != androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS) {
            if (durum == androidx.biometric.BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                biyometrikKayitAyarlariniAc()
            }
            viewModel.setPasswordError(vault.reasonText(durum))
            return
        }
        if (!vault.isEnrolled(this)) {
            viewModel.setPasswordError("Biyometrik kilit henüz etkin değil. Bir kez parolanızla giriş yapın.")
            return
        }
        val baslik = "LabMate Kilidi"
        val alt = "Parmak izi veya yüz tanıma ile giriş yapın"
        val basariliAc: (javax.crypto.Cipher?) -> Unit = { c ->
            val parola = vault.reveal(this, c)
            if (parola == null) {
                vault.clear(this)
                viewModel.setPasswordError("Biyometrik bilgiler değişmiş. Parolanızla girip biyometrik kilidi yeniden etkinleştirin.")
            } else {
                viewModel.unlockWithBiometricPassword(parola)
            }
        }
        try {
            biyometrikPrompt(
                baslik = baslik,
                alt = alt,
                onSuccess = basariliAc,
                onError = { msg -> if (msg != null) viewModel.setPasswordError(msg) }
            ).authenticate(bioPromptInfo(baslik, alt))
        } catch (e: Exception) {
            viewModel.setPasswordError("Biyometrik doğrulama başlatılamadı: ${e.javaClass.simpleName}")
        }
    }

    /** Kilit açıldıktan sonra: oturumdaki gerçek parolayı Keystore'a kaydeder. */
    fun biyometrikKaydet() {
        val vault = com.labmate.app.logic.BiometricPasswordVault
        val parola = com.labmate.app.logic.MasterKeyManager.sessionPassword ?: return
        val durum = vault.biometricAvailability(this)
        if (durum != androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS) {
            if (durum == androidx.biometric.BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                biyometrikKayitAyarlariniAc()
            }
            android.widget.Toast.makeText(this, vault.reasonText(durum), android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (vault.encryptCipher() == null) {
            android.widget.Toast.makeText(this, "Güvenli anahtar oluşturulamadı.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val baslik = "Biyometrik kilidi etkinleştir"
        val alt = "Onaylamak için parmak izinizi veya yüzünüzü doğrulayın"
        val basariliKaydet: (javax.crypto.Cipher?) -> Unit = { c ->
            val ok = vault.store(this, c, parola)
            android.widget.Toast.makeText(
                this,
                if (ok) "Biyometrik giriş (parmak izi / yüz tanıma) etkinleştirildi." else "Biyometrik kilit kaydedilemedi.",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
        try {
            biyometrikPrompt(
                baslik = baslik,
                alt = alt,
                onSuccess = basariliKaydet,
                onError = { msg ->
                    if (msg != null) android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
                }
            ).authenticate(bioPromptInfo(baslik, alt))
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, "Biyometrik kayıt başlatılamadı: ${e.javaClass.simpleName}", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
