package com.labmate.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import com.labmate.app.R
import com.labmate.app.ui.theme.*
import com.labmate.app.ui.viewmodel.LabMateViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: LabMateViewModel,
    isDarkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    onDriveSignIn: () -> Unit,
    onVoiceSetupClick: () -> Unit,
    onProfileClick: () -> Unit,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var showJoinDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showDriveDetayDialog by remember { mutableStateOf(false) }
    var showEncryptConfirm by remember { mutableStateOf(false) }
    
    val isDriveConnected by viewModel.isDriveConnected.collectAsState()
    val driveSync by viewModel.driveSyncState.collectAsState()
    val katilim by viewModel.katilimState.collectAsState()
    val userEmail by viewModel.userEmail.collectAsState()
    val profil by viewModel.profil.collectAsState()

    LaunchedEffect(katilim.zaman) {
        if (katilim.zaman == null) return@LaunchedEffect
        val mesaj = katilim.basariliMesaj ?: katilim.hata ?: return@LaunchedEffect
        android.widget.Toast.makeText(context, mesaj, android.widget.Toast.LENGTH_LONG).show()
    }

    val settingsManager = remember { com.labmate.app.logic.preferences.SettingsManager(context) }
    var encryptProjects by remember { mutableStateOf(settingsManager.isEncryptionEnabled) }

    fun updateLanguage(langCode: String) {
        val appLocale: androidx.core.os.LocaleListCompat = androidx.core.os.LocaleListCompat.forLanguageTags(langCode)
        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(appLocale)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = stringResource(R.string.go_back, ""), tint = MaterialTheme.colorScheme.primary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                SettingsSectionTitle("PROFİL")
                SettingsClickItem(
                    title = "Profil Bilgileri",
                    subtitle = com.labmate.app.logic.displayName(profil) ?: "Unvan, isim, ORCID ve enstitü",
                    icon = Icons.Rounded.Person,
                    onClick = onProfileClick
                )
            }

            item {
                SettingsSectionTitle(stringResource(R.string.appearance))
                SettingsToggleItem(
                    title = stringResource(R.string.dark_theme),
                    subtitle = stringResource(R.string.dark_theme_desc),
                    icon = Icons.Rounded.DarkMode,
                    checked = isDarkMode,
                    onCheckedChange = onDarkModeChange
                )
                
                // Language Selection
                SettingsClickItem(
                    title = stringResource(R.string.language),
                    subtitle = if (java.util.Locale.getDefault().language == "tr") "Türkçe" else "English",
                    icon = Icons.Rounded.Language,
                    onClick = { showLanguageDialog = true }
                )
            }

            item {
                SettingsSectionTitle("ANA EKRAN WİDGET'LARI")
                val pinWidget: (Class<*>, String) -> Unit = { sinif, ad ->
                    val ok = com.labmate.app.widget.WidgetUpdater.requestPinWidget(context, sinif)
                    val mesaj = if (ok) {
                        "'$ad' widget'ı için ana ekrana ekleme isteği gönderildi."
                    } else {
                        "Ana ekran başlatıcınız doğrudan sabitlemeyi desteklemiyor veya izin vermiyor (Ayarlar > Uygulamalar > LabMate > İzinler > Ana ekran kısayolları iznini kontrol edin)."
                    }
                    android.widget.Toast.makeText(context, mesaj, android.widget.Toast.LENGTH_LONG).show()
                }
                SettingsClickItem(
                    title = "Yapılacaklar Widget'ını Ana Ekrana Ekle",
                    subtitle = "Size atanan bekleyen görevleri ana ekranda listeler",
                    icon = Icons.Rounded.CheckCircleOutline,
                    onClick = { pinWidget(com.labmate.app.widget.YapilacaklarWidget::class.java, "Yapılacaklar") }
                )
                SettingsClickItem(
                    title = "Projeler Widget'ını Ana Ekrana Ekle",
                    subtitle = "Projelerinize ana ekrandan tek dokunuşla erişin",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = { pinWidget(com.labmate.app.widget.ProjelerWidget::class.java, "Projeler") }
                )
                SettingsClickItem(
                    title = "Örnek Tara Widget'ını Ana Ekrana Ekle",
                    subtitle = "Barkod/QR örnek tarayıcıyı doğrudan açar",
                    icon = Icons.Rounded.QrCodeScanner,
                    onClick = { pinWidget(com.labmate.app.widget.OrnekTaraWidget::class.java, "Örnek Tara") }
                )
                SettingsClickItem(
                    title = "Hızlı Hesap (Dilüsyon / Molarite) Widget'ını Ekle",
                    subtitle = "C₁V₁=C₂V₂ dilüsyon, MasterMix ve molarite hesap sihirbazını doğrudan açar",
                    icon = Icons.Rounded.Calculate,
                    onClick = { pinWidget(com.labmate.app.widget.HizliHesapWidget::class.java, "Hızlı Hesap") }
                )
                SettingsClickItem(
                    title = "Aktif Zamanlayıcı Widget'ını Ana Ekrana Ekle",
                    subtitle = "Çalışan deney/inkübasyon geri sayımını ana ekranda gösterir",
                    icon = Icons.Rounded.Timer,
                    onClick = { pinWidget(com.labmate.app.widget.AktifZamanlayiciWidget::class.java, "Aktif Zamanlayıcı") }
                )
                SettingsClickItem(
                    title = "Bugün Widget'ını Ana Ekrana Ekle",
                    subtitle = "Bugünkü görevlerinizi ve laboratuvar planınızı özetler",
                    icon = Icons.Rounded.Today,
                    onClick = { pinWidget(com.labmate.app.widget.BugunWidget::class.java, "Bugün") }
                )
            }

            item {
                SettingsSectionTitle(stringResource(R.string.project_actions))
                SettingsClickItem(
                    title = stringResource(R.string.join_project),
                    subtitle = stringResource(R.string.join_project_desc),
                    icon = Icons.Rounded.GroupAdd,
                    onClick = { showJoinDialog = true }
                )
                SettingsToggleItem(
                    title = stringResource(R.string.project_encryption),
                    subtitle = stringResource(R.string.project_encryption_desc),
                    icon = Icons.Rounded.Security,
                    checked = encryptProjects,
                    onCheckedChange = {
                        if (it) {
                            encryptProjects = true
                            showEncryptConfirm = true
                        } else {
                            encryptProjects = false
                            settingsManager.isEncryptionEnabled = false
                        }
                    }
                )
                if (encryptProjects) {
                    val vault = com.labmate.app.logic.BiometricPasswordVault
                    var bioKayitli by remember { mutableStateOf(vault.isEnrolled(context)) }
                    SettingsClickItem(
                        title = "Parmak İzi / Yüz Tanıma ile Giriş",
                        subtitle = if (bioKayitli) "Etkin — Dokunarak yeniden kaydedin veya sıfırlayın" else "Parola yerine parmak izi veya yüz tanıma kullanmak için etkinleştirin",
                        icon = Icons.Rounded.Fingerprint,
                        onClick = {
                            vault.setDeclined(context, false)
                            val activity = context.findFragmentActivity() as? com.labmate.app.MainActivity
                            if (activity != null) {
                                activity.biyometrikKaydet()
                                bioKayitli = vault.isEnrolled(context)
                            }
                        }
                    )
                }
                SettingsClickItem(
                    title = stringResource(R.string.sharing_settings),
                    subtitle = stringResource(R.string.sharing_settings_desc),
                    icon = Icons.Rounded.Share,
                    onClick = { /* TODO */ }
                )
            }

            item {
                SettingsSectionTitle("SESLİ ASİSTAN & ENTEGRASYON")
                SettingsClickItem(
                    title = "Sesli Asistanı Kalibre Et",
                    subtitle = "Komutları ve sesli telaffuzunuzu yeniden öğretin",
                    icon = Icons.Rounded.GraphicEq,
                    onClick = onVoiceSetupClick
                )
            }

            item {
                SettingsSectionTitle("ANAHTAR SENKRONU (Zero-Knowledge)")

                // Ana şifre yalnızca hatırlatma amaçlıdır; gerçek kilit ekranı parolası
                // MainActivity'de saklanır. KeySyncManager artık parola istemez.
                var masterPwd by remember { mutableStateOf("") }
                OutlinedTextField(
                    value = masterPwd,
                    onValueChange = { masterPwd = it },
                    label = { Text("Ana Şifre (Master Password)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                val scope = rememberCoroutineScope()

                if (isDriveConnected) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val driveMgr = com.labmate.app.logic.DriveManager(context)
                                    val syncMgr = com.labmate.app.logic.KeySyncManager(context)
                                    val success = syncMgr.uploadKeysToCloud(driveMgr)
                                    val mesaj = if (success) "Anahtarlar yüklendi"
                                        else syncMgr.sonHataMesaji ?: "Hata: neden bilinmiyor — Drive bağlantısını kontrol edin"
                                    android.widget.Toast.makeText(context, mesaj, android.widget.Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Anahtarları Buluta Yükle") }

                        Button(
                            onClick = {
                                scope.launch {
                                    val driveMgr = com.labmate.app.logic.DriveManager(context)
                                    val syncMgr = com.labmate.app.logic.KeySyncManager(context)
                                    val success = syncMgr.downloadKeysFromCloud(driveMgr)
                                    val mesaj = if (success) "Anahtarlar indirildi"
                                        else syncMgr.sonHataMesaji ?: "Hata: neden bilinmiyor — Drive bağlantısını kontrol edin"
                                    android.widget.Toast.makeText(context, mesaj, android.widget.Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Anahtarları Buluttan İndir") }
                    }
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                if (!isDriveConnected) {
                    SettingsClickItem(
                        title = stringResource(R.string.connect_drive),
                        subtitle = stringResource(R.string.connect_drive_desc),
                        icon = Icons.Rounded.CloudSync,
                        onClick = onDriveSignIn
                    )
                } else {
                    SettingsClickItem(
                        title = stringResource(R.string.drive_connected),
                        subtitle = stringResource(
                            R.string.account_info,
                            com.labmate.app.logic.displayName(profil) ?: userEmail ?: stringResource(R.string.unknown)
                        ),
                        icon = Icons.Rounded.CloudDone,
                        onClick = { showDriveDetayDialog = true },
                        tint = Color(0xFF4CAF50)
                    )
                    SettingsClickItem(
                        title = stringResource(R.string.logout),
                        subtitle = stringResource(R.string.logout_desc),
                        icon = Icons.Rounded.Logout,
                        onClick = { viewModel.signOutDrive() },
                        tint = MaterialTheme.colorScheme.error
                    )
                    TextButton(
                        onClick = { viewModel.driveSenkronizeEt() },
                        enabled = !driveSync.calisiyor,
                        modifier = Modifier.padding(start = 4.dp)
                    ) {
                        if (driveSync.calisiyor) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Senkronize ediliyor…", fontSize = 13.sp)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Şimdi senkronla", fontSize = 13.sp)
                        }
                    }
                    val syncZaman = driveSync.sonZaman
                    val syncSonuc = driveSync.sonuc
                    val syncUyari = syncSonuc?.let { driveSatirBandiMetni(it) }
                    if (syncZaman != null || syncSonuc != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    enabled = syncSonuc != null,
                                    onClickLabel = "Drive senkron detayını göster",
                                    role = Role.Button,
                                ) { showDriveDetayDialog = true }
                                .padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                        ) {
                            Text(
                                text = buildString {
                                    if (syncZaman != null) append("Son senkron: " + driveSaatMetni(syncZaman))
                                    if (syncZaman != null && syncSonuc != null) append(" · ")
                                    if (syncSonuc != null) append(driveOzetSatiriMetni(syncSonuc))
                                },
                                color = MaterialTheme.colorScheme.tertiary,
                                fontSize = 12.sp,
                            )
                            if (syncUyari != null) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = syncUyari,
                                    color = DriveWarningColor,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (showDriveDetayDialog && syncSonuc != null) {
                        DriveSyncDetayDialog(
                            sonuc = syncSonuc,
                            onDismiss = { showDriveDetayDialog = false },
                            zaman = syncZaman,
                        )
                    }
                }
                if (!com.labmate.app.logic.DriveAuthManager.isConfigured()) {
                    Text(
                        text = "Drive bağlantısı için labmate.oauth.clientId anahtarı local.properties dosyasına eklenmeli (yönlendirme: ${com.labmate.app.logic.DriveAuthManager.REDIRECT_URI}).",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp)
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(20.dp))
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.app_version), color = MaterialTheme.colorScheme.tertiary, fontSize = 12.sp)
                }
            }
        }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.language)) },
            text = {
                Column {
                    ListItem(
                        headlineContent = { Text("Türkçe") },
                        modifier = Modifier.clickable { updateLanguage("tr"); showLanguageDialog = false }
                    )
                    ListItem(
                        headlineContent = { Text("English") },
                        modifier = Modifier.clickable { updateLanguage("en"); showLanguageDialog = false }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showJoinDialog) {
        var projectCode by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showJoinDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.join_project), color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Column {
                    Text(stringResource(R.string.join_project_prompt), color = MaterialTheme.colorScheme.tertiary, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = projectCode,
                        onValueChange = { projectCode = it },
                        placeholder = { Text(stringResource(R.string.join_project_hint), color = MaterialTheme.colorScheme.tertiary) },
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
                        if (projectCode.isNotBlank()) {
                            viewModel.katilProjeyeKatil(projectCode)
                            showJoinDialog = false
                        }
                    },
                    enabled = !katilim.calisiyor,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    if (katilim.calisiyor) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.join), color = MaterialTheme.colorScheme.onPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showJoinDialog = false }) {
                    Text(stringResource(R.string.cancel), color = MaterialTheme.colorScheme.tertiary)
                }
            }
        )
    }

    if (showEncryptConfirm) {
        AlertDialog(
            onDismissRequest = {
                encryptProjects = false
                showEncryptConfirm = false
            },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Proje Şifreleme Açılsın mı?", color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Text(
                    "Uygulama bundan sonra açılırken ana parola soracak. İlk parola girişi parolayı kaydeder — unutursanız uygulama verilerine erişilemez.",
                    color = MaterialTheme.colorScheme.tertiary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        encryptProjects = true
                        settingsManager.isEncryptionEnabled = true
                        showEncryptConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Etkinleştir", color = MaterialTheme.colorScheme.onPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    encryptProjects = false
                    showEncryptConfirm = false
                }) {
                    Text(stringResource(R.string.cancel), color = MaterialTheme.colorScheme.tertiary)
                }
            }
        )
    }
}

@Composable
fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
fun SettingsToggleItem(title: String, subtitle: String, icon: ImageVector, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Surface(
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, color = MaterialTheme.colorScheme.tertiary, fontSize = 12.sp)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
fun SettingsClickItem(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit, tint: Color = Color.Unspecified) {
    val finalTint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.primary else tint
    Surface(
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = finalTint, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, color = MaterialTheme.colorScheme.tertiary, fontSize = 12.sp)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
        }
    }
}
