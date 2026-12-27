package com.labmate.app.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.*
import androidx.compose.ui.platform.LocalContext
import com.labmate.app.R
import com.labmate.app.data.*
import com.labmate.app.logic.CommandParser
import com.labmate.app.logic.InventoryStore
import com.labmate.app.logic.ProfileIdentity
import com.labmate.app.logic.ShareOutcome
import com.labmate.app.logic.kopyalanabilirProjeler
import com.labmate.app.logic.seciliHedefProjeler
import com.labmate.app.ui.viewmodel.LabMateViewModel
import com.labmate.app.ui.viewmodel.ActiveTimer
import com.labmate.app.ui.theme.*
import com.labmate.app.ui.components.TimerChip
import com.labmate.app.ui.components.FullScreenTimerView
import com.labmate.app.ui.components.adimArkaplanRenk
import com.labmate.app.ui.components.adimMetinRengi
import com.labmate.app.ui.components.adimVurguRengi
import com.labmate.app.logic.VoiceAssistantManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcedureScreen(
    projectId: String,
    procedureIndex: Int,
    procedureId: String? = null,
    viewModel: LabMateViewModel,
    repository: LabMateRepository,
    onBack: () -> Unit
) {
    val projectFlow = remember(projectId) { viewModel.getProject(projectId) }
    val project by projectFlow.collectAsState()

    var ad by remember { mutableStateOf("") }
    var adimlar by remember { mutableStateOf("") }
    val malzemeler = remember { mutableStateListOf<Ingredient>() }
    val beklemeler = remember { mutableStateListOf<TimerStep>() }
    val protocolSteps = remember { mutableStateListOf<ProcedureStep>() }
    var isEditing by remember { mutableStateOf(false) }
    var sonYuklenenProcedure by remember { mutableStateOf<Procedure?>(null) }
    var isExecutingProtocol by remember { mutableStateOf(false) }
    var timerStarted by remember { mutableStateOf(false) }
    
    var showAddMaterialDialog by remember { mutableStateOf(false) }
    var duzenlenecekMalzemeIndex by remember { mutableStateOf<Int?>(null) }
    var showAddTimerDialog by remember { mutableStateOf(false) }
    var showTimersPopup by remember { mutableStateOf(false) }
    var showHesapSihirbazi by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showQrShareDialog by remember { mutableStateOf(false) }
    var shareOutcome by remember { mutableStateOf<ShareOutcome?>(null) }
    var stokDusOnayiBekle by remember { mutableStateOf(false) }
    var stokBuYurutmadaDusuldu by remember { mutableStateOf(false) }

    var currentStepIdx by remember { mutableStateOf(0) }
    var selectedInventoryItemForDetail by remember { mutableStateOf<EnvanterKayit?>(null) }
    var cozeltiHesapMalzeme by remember { mutableStateOf<Pair<Ingredient, EnvanterKayit?>?>(null) }
    var showStockAlertMessage by remember { mutableStateOf<String?>(null) }
    var envanterKayitlari by remember { mutableStateOf<List<EnvanterKayit>>(emptyList()) }
    var malzemeIndexToDelete by remember { mutableStateOf<Int?>(null) }
    var stepIndexToDelete by remember { mutableStateOf<Int?>(null) }
    val context = LocalContext.current
    val procSettings = remember { com.labmate.app.logic.preferences.SettingsManager(context) }
    var showSapmaDialogInProcedure by remember { mutableStateOf(false) }
    var elHareketiAktif by remember { mutableStateOf(procSettings.isHandGestureEnabled) }
    var sesliOkumaAktif by remember { mutableStateOf(true) } // El hareketi modunda adımların sesli okunması varsayılan olarak açık
    var showElHareketiEgitim by remember { mutableStateOf(false) }
    var sonElHareketiMesaj by remember { mutableStateOf<String?>(null) }

    val activeTimers by viewModel.activeTimers.collectAsState()
    val maximizedTimerId by viewModel.maximizedTimerId.collectAsState()
    val userEmail by viewModel.userEmail.collectAsState()
    val tumProjeler by viewModel.projects.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    val procedureScope = rememberCoroutineScope()
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val gestManager = remember { com.labmate.app.logic.gesture.ElHareketiYoneticisi(context, procedureScope) }

    val paylasimKimligi = remember(project, userEmail) {
        ProfileIdentity(
            ad = project?.let { viewModel.kendiAdim(it) } ?: "",
            email = repository.currentUserEmail ?: userEmail ?: ""
        )
    }
    val hedefAdaylar = remember(tumProjeler, projectId, paylasimKimligi) {
        kopyalanabilirProjeler(tumProjeler, projectId, paylasimKimligi)
    }

    // Envanter her zaman InventoryStore uzerinden okunur; proje JSON'undaki eski
    // `inventory[]` yalnizca migration oncesi kaynak olarak kalir.
    LaunchedEffect(projectId, project?.envanterMigrated) {
        val p = project ?: return@LaunchedEffect
        var bayrakDegisti = false
        withContext(Dispatchers.IO) {
            try {
                InventoryStore.init(context)
            } catch (e: Exception) {
                // envRoot hazir degilse liste bos kalir; sonraki denemede yeniden acilir
            }
            if (!p.envanterMigrated) {
                try {
                    InventoryStore.migrateProjectToStore(p)
                    bayrakDegisti = p.envanterMigrated
                } catch (e: Exception) {
                    // migration basarisizsa sonraki acilista yeniden denenir
                }
            }
        }
        if (bayrakDegisti) viewModel.updateProject(p)
        envanterKayitlari = withContext(Dispatchers.IO) {
            try {
                EnvanterKayit.gorunurOlanlar(projectId)
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
    
    val procedure = remember(project, procedureIndex, procedureId) {
        try {
            val p = project ?: return@remember null
            val procs = p.procedures.orEmpty().filterNotNull()
            if (procs.isEmpty()) return@remember null

            if (!procedureId.isNullOrBlank()) {
                val found = procs.find { it.id == procedureId }
                if (found != null) return@remember found
            }

            sonYuklenenProcedure?.id?.takeIf { it.isNotBlank() }?.let { lastId ->
                val found = procs.find { it.id == lastId }
                if (found != null) return@remember found
            }

            if (procedureIndex == -1) {
                procs.lastOrNull()
            } else {
                procs.getOrNull(procedureIndex) ?: procs.lastOrNull()
            }
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("ProcedureScreen", "Prosedür yüklenirken hata: ${e.message}", e)
            null
        }
    }

    LaunchedEffect(procedure, isEditing) {
        val proc = procedure ?: return@LaunchedEffect
        if (sonYuklenenProcedure === proc) return@LaunchedEffect
        if (isEditing) return@LaunchedEffect
        ad = proc.ad.orEmpty()
        adimlar = proc.adimlar.orEmpty()
        malzemeler.clear()
        malzemeler.addAll(proc.malzemeler.orEmpty().filterNotNull())
        beklemeler.clear()
        beklemeler.addAll(proc.beklemeler.orEmpty().filterNotNull())
        protocolSteps.clear()
        val validSteps = proc.protocolSteps.orEmpty().filterNotNull().map { it.normalize() }
        if (validSteps.isNotEmpty()) {
            protocolSteps.addAll(validSteps)
        } else if (proc.adimlar.orEmpty().isNotBlank()) {
            proc.adimlar.orEmpty().split("\n").filter { it.isNotBlank() }.forEach { st ->
                protocolSteps.add(ProcedureStep(type = "ACTION", action = st))
            }
        }
        sonYuklenenProcedure = proc
        if (proc.ad == "Yeni Prosedür" && proc.adimlar.isNullOrEmpty() && proc.malzemeler.isNullOrEmpty() && protocolSteps.isEmpty()) {
            isEditing = true
        }
    }

    val steps = remember(adimlar) { adimlar.split("\n").filter { it.isNotBlank() } }

    LaunchedEffect(currentStepIdx) {
        timerStarted = false
    }

    fun persistProtocolProgress() {
        val p = project ?: return
        val proc = procedure ?: return
        if (protocolSteps.isEmpty()) return
        val updatedProc = procedureIlerlemeKaydi(
            mevcut = proc,
            adimAdimlari = protocolSteps,
            malzemeler = if (isEditing) malzemeler else null,
            beklemeler = if (isEditing) beklemeler else null
        )
        val targetIndex = if (!proc.id.isNullOrBlank()) {
            val idx = p.procedures.orEmpty().indexOfFirst { it?.id == proc.id }
            if (idx >= 0) idx else procedureIndex
        } else {
            procedureIndex
        }
        prosedurListesiniGuncelle(p, targetIndex, updatedProc)?.let { viewModel.updateProject(it) }
    }

    fun stokDus(ilkAdimaGec: Boolean = false) {
        stokBuYurutmadaDusuldu = true
        val pid = project?.id ?: ""
        coroutineScope.launch {
            val mesaj = withContext(Dispatchers.IO) {
                val kullanilanEid = mutableSetOf<String>()
                val satirlar = mutableListOf<String>()
                malzemeler.forEach { item ->
                    val envId = item.inventoryId?.trim() ?: ""
                    if (envId.isNotEmpty() && envId in kullanilanEid) return@forEach

                    val hamMiktar = item.miktar.trim()
                    val adet = hamMiktar
                        .replace(",", ".")
                        .toDoubleOrNull()
                        ?.takeIf { it.isFinite() }
                    if (hamMiktar.isEmpty() || adet == null) {
                        satirlar.add(
                            "⚠️ ${item.isim}: geçersiz miktar, düşürülmedi."
                        )
                        return@forEach
                    }

                    val hedef = try {
                        InventoryStore.dusmeHedefi(
                            pid,
                            envId.ifEmpty { null },
                            item.isim
                        )
                    } catch (e: Exception) {
                        null
                    }
                    if (hedef == null) {
                        satirlar.add(
                            "⚠️ ${item.isim} envanterde bulunamadı."
                        )
                        return@forEach
                    }

                    val bulunanEid =
                        hedef.kayit["eid"]?.toString()?.trim() ?: ""
                    if (bulunanEid.isNotEmpty()) {
                        if (bulunanEid in kullanilanEid) return@forEach
                        kullanilanEid.add(bulunanEid)
                    }

                    val kayitAd = EnvanterKayit.metin(hedef.kayit["ad"])
                        .ifEmpty { item.isim }
                    val kayitBirim = EnvanterKayit.metin(hedef.kayit["birim"])
                    val gecenBirim =
                        if (item.birim.isBlank()) kayitBirim else item.birim

                    try {
                        val sonuc = InventoryStore.azalt(
                            hedef.dosyaYolu,
                            bulunanEid.ifEmpty { envId },
                            adet,
                            gecenBirim
                        )
                        if (sonuc.kisitli) {
                            satirlar.add(
                                "⚠️ $kayitAd için yeterli stok yok; " +
                                    "kalan 0 ${kayitBirim.ifEmpty { gecenBirim }}."
                            )
                        } else if (InventoryStore.uyariGerekir(sonuc.kayit)) {
                            satirlar.add(
                                "⚠️ Stok Azaldı Uyarı: $kayitAd stok seviyesi " +
                                    "kritik sınırın altına düştü " +
                                    "(${sonuc.yeniMiktar} ${kayitBirim.ifEmpty { gecenBirim }})!"
                            )
                        }
                    } catch (e: Exception) {
                        satirlar.add(
                            "⚠️ $kayitAd düşülemedi: ${e.message ?: "bilinmeyen hata"}"
                        )
                    }
                }
                satirlar.distinct().joinToString("\n")
            }

            if (mesaj.isNotEmpty()) showStockAlertMessage = mesaj
            envanterKayitlari = withContext(Dispatchers.IO) {
                try {
                    EnvanterKayit.gorunurOlanlar(projectId)
                } catch (e: Exception) {
                    emptyList()
                }
            }
            if (ilkAdimaGec) currentStepIdx = 0
        }
    }

    fun protokolBitti() {
        isExecutingProtocol = false
        if (!stokBuYurutmadaDusuldu && malzemeler.isNotEmpty()) {
            stokDusOnayiBekle = true
        }
    }

    fun adimiSesliOku(index: Int) {
        if (!sesliOkumaAktif) return
        val totalSize = if (protocolSteps.isNotEmpty()) protocolSteps.size else steps.size
        if (index in 0 until totalSize) {
            val adimMetni = if (protocolSteps.isNotEmpty() && index in protocolSteps.indices) {
                val st = protocolSteps[index]
                when (st.type) {
                    "ACTION" -> st.action
                    "WAIT" -> "Bekleme adımı, ${st.durationSeconds / 60} dakika ${st.durationSeconds % 60} saniye. ${st.description}"
                    "MEASUREMENT" -> "Ölçüm adımı: ${olcumAdimiMetni(st)}"
                    else -> "Madde ekleme: ${st.amount ?: ""} ${st.substanceName ?: ""}"
                }
            } else {
                steps.getOrNull(index) ?: ""
            }
            procedureScope.launch {
                VoiceAssistantManager.speak("Adım ${index + 1}: $adimMetni")
            }
        }
    }

    DisposableEffect(elHareketiAktif, isExecutingProtocol, lifecycleOwner) {
        if (elHareketiAktif && isExecutingProtocol) {
            gestManager.baslat(lifecycleOwner)
        } else {
            gestManager.durdur()
        }
        onDispose {
            gestManager.durdur()
        }
    }

    LaunchedEffect(currentStepIdx, isExecutingProtocol) {
        if (isExecutingProtocol && currentStepIdx >= 0 && sesliOkumaAktif) {
            adimiSesliOku(currentStepIdx)
        }
    }

    LaunchedEffect(elHareketiAktif, isExecutingProtocol) {
        if (!elHareketiAktif || !isExecutingProtocol) return@LaunchedEffect
        gestManager.hareketAkisi.collect { hareket ->
            when (hareket) {
                com.labmate.app.logic.gesture.ElHareketi.SAG -> {
                    sonElHareketiMesaj = "👉 Sonraki Adım"
                    val maxAdim = if (protocolSteps.isNotEmpty()) protocolSteps.size else steps.size
                    if (currentStepIdx < maxAdim - 1) {
                        currentStepIdx++
                    } else {
                        if (sesliOkumaAktif) procedureScope.launch { VoiceAssistantManager.speak("Tebrikler, protokol tamamlandı.") }
                        protokolBitti()
                    }
                }
                com.labmate.app.logic.gesture.ElHareketi.SOL -> {
                    sonElHareketiMesaj = "👈 Önceki Adım"
                    if (currentStepIdx > 0) {
                        currentStepIdx--
                    }
                }
                com.labmate.app.logic.gesture.ElHareketi.YUKARI -> {
                    val activeStep = if (protocolSteps.isNotEmpty() && currentStepIdx in protocolSteps.indices) {
                        protocolSteps[currentStepIdx]
                    } else null
                    if (activeStep != null && activeStep.type == "WAIT" && !timerStarted) {
                        sonElHareketiMesaj = "👆 Sayaç Başlatıldı"
                        timerStarted = true
                        val timerLabel = activeStep.description.ifBlank { "Adım ${currentStepIdx + 1}" }
                        if (sesliOkumaAktif) procedureScope.launch { VoiceAssistantManager.speak("Sayaç başlatıldı.") }
                        viewModel.startTimer(
                            label = timerLabel,
                            seconds = activeStep.durationSeconds,
                            projectId = projectId,
                            experimentId = sonYuklenenProcedure?.experimentId,
                            procedureIndex = procedureIndex,
                            stepIndex = currentStepIdx
                        )
                    }
                }
                com.labmate.app.logic.gesture.ElHareketi.ASAGI -> {
                    sonElHareketiMesaj = "👇 İptal / Geri"
                    if (sesliOkumaAktif) procedureScope.launch { VoiceAssistantManager.speak("İşlem iptal edildi.") }
                }
                com.labmate.app.logic.gesture.ElHareketi.SABIT_EL -> {
                    sonElHareketiMesaj = "✋ Sayaç Duraklat / Devam"
                    if (sesliOkumaAktif) procedureScope.launch { VoiceAssistantManager.speak("Sayaç duraklatıldı veya sürdürülüyor.") }
                }
                else -> {}
            }
            delay(1500)
            sonElHareketiMesaj = null
        }
    }

    com.labmate.app.ui.components.ListenForLocalVoiceCommand(viewModel) { intent ->
        when (intent) {
            is CommandParser.LocalVoiceIntent.NextStep -> {
                if (isExecutingProtocol) {
                    if (protocolSteps.isNotEmpty() && currentStepIdx < protocolSteps.size) {
                        protocolSteps[currentStepIdx] = protocolSteps[currentStepIdx].copy(
                            completedAt = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
                        )
                        persistProtocolProgress()
                    }
                    val totalSize = if (protocolSteps.isNotEmpty()) protocolSteps.size else steps.size
                    if (currentStepIdx < totalSize - 1) {
                        currentStepIdx++
                        coroutineScope.launch {
                            val nextStepText = if (protocolSteps.isNotEmpty()) {
                                val st = protocolSteps[currentStepIdx]
                                when (st.type) {
                                    "ACTION" -> st.action
                                    "WAIT" -> "Bekleme adımı: ${st.description}, ${st.durationSeconds} saniye"
                                    "MEASUREMENT" -> "Ölçüm adımı: ${olcumAdimiMetni(st)}"
                                    else -> "Madde Ekleme adımı: ${st.amount ?: ""} ${st.substanceName ?: ""}"
                                }
                            } else {
                                steps[currentStepIdx]
                            }
                            VoiceAssistantManager.speak("Sıradaki adım: $nextStepText")
                        }
                    } else {
                        coroutineScope.launch { VoiceAssistantManager.speak("Protokol tamamlandı.") }
                        protokolBitti()
                    }
                } else {
                    if (currentStepIdx < steps.size - 1) currentStepIdx++
                }
            }
            is CommandParser.LocalVoiceIntent.PreviousStep -> {
                if (currentStepIdx > 0) currentStepIdx--
            }
            else -> {}
        }
    }

    if (project == null || procedure == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(12.dp))
                Text("Prosedür yükleniyor...", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else {
        val currentProject = project!!
        val currentProcedure = procedure!!

    if (showAddMaterialDialog) {
        val duzenlenen = duzenlenecekMalzemeIndex?.let { malzemeler.getOrNull(it) }
        var mName by remember { mutableStateOf(duzenlenen?.isim ?: "") }
        var mMiktar by remember { mutableStateOf(duzenlenen?.miktar ?: "") }
        var mBirim by remember { mutableStateOf(duzenlenen?.birim ?: "") }
        var mAciklama by remember { mutableStateOf(duzenlenen?.aciklama ?: "") }
        var selectedInventoryId by remember { mutableStateOf(duzenlenen?.inventoryId) }
        var expanded by remember { mutableStateOf(false) }
        var ornekExpanded by remember { mutableStateOf(false) }
        var kaynakModu by remember {
            mutableStateOf(if (duzenlenen?.inventoryId == "") "ornek" else "envanter")
        }

        // Çözelti ve Molarite / Yüzde Seçenekleri
        var isCozeltiModu by remember {
            mutableStateOf(duzenlenen?.isCozelti == true || duzenlenen?.derisimBirimi != null)
        }
        var seciliDerisimBirimi by remember {
            mutableStateOf(duzenlenen?.derisimBirimi ?: if (duzenlenen?.isCozelti == true) duzenlenen.birim else "mM")
        }
        var hazirlamaHacmiMetin by remember {
            mutableStateOf(duzenlenen?.hazirlamaHacmiMl?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "100")
        }
        var molAgirligiMetin by remember {
            mutableStateOf(duzenlenen?.molAgirligi?.toString() ?: "")
        }

        val matchingItems = envanterKayitlari.filter {
            com.labmate.app.logic.AramaEslestirici.eslesiyorMuCoklu(listOf(it.ad, it.notlar, it.lokasyon), mName)
        }
        val ornekler = currentProject.samples.orEmpty().filter {
            com.labmate.app.logic.AramaEslestirici.eslesiyorMuCoklu(listOf(it.name, it.description, it.sampleCode, it.id), mName)
        }

        AlertDialog(
            onDismissRequest = {
                duzenlenecekMalzemeIndex = null
                showAddMaterialDialog = false
            },
            title = { Text(if (duzenlenen == null) "Yeni Malzeme Ekle" else "Malzemeyi Düzenle") },
            text = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = kaynakModu == "envanter",
                            onClick = { kaynakModu = "envanter" },
                            label = { Text("Envanter", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = kaynakModu == "ornek",
                            onClick = { kaynakModu = "ornek" },
                            label = { Text("Biyolojik Örnekler", fontSize = 12.sp) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.BugReport,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (kaynakModu == "envanter") {
                        ExposedDropdownMenuBox(
                            expanded = expanded,
                            onExpandedChange = { expanded = !expanded }
                        ) {
                            OutlinedTextField(
                                value = mName,
                                onValueChange = {
                                    mName = it
                                    selectedInventoryId = null
                                    expanded = it.isNotEmpty() && envanterKayitlari.any { item -> item.ad.startsWith(it, ignoreCase = true) }
                                },
                                label = { Text("Malzeme Adı") },
                                modifier = Modifier.fillMaxWidth().menuAnchor()
                            )
                            if (matchingItems.isNotEmpty() && expanded) {
                                ExposedDropdownMenu(
                                    expanded = expanded,
                                    onDismissRequest = { expanded = false }
                                ) {
                                    matchingItems.forEach { invItem ->
                                        DropdownMenuItem(
                                            text = { Text("${invItem.ad} (${invItem.miktar} ${invItem.birim})") },
                                            onClick = {
                                                mName = invItem.ad
                                                mBirim = invItem.birim
                                                selectedInventoryId = invItem.eid
                                                if (invItem.molAgirligi != null && invItem.molAgirligi > 0) {
                                                    molAgirligiMetin = invItem.molAgirligi.toString()
                                                }
                                                expanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        ExposedDropdownMenuBox(
                            expanded = ornekExpanded,
                            onExpandedChange = { ornekExpanded = !ornekExpanded }
                        ) {
                            OutlinedTextField(
                                value = mName,
                                onValueChange = { mName = it },
                                label = { Text("Biyolojik Örnek") },
                                modifier = Modifier.fillMaxWidth().menuAnchor()
                            )
                            if (ornekExpanded) {
                                ExposedDropdownMenu(
                                    expanded = ornekExpanded,
                                    onDismissRequest = { ornekExpanded = false }
                                ) {
                                    if (ornekler.isEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("Örnek bulunamadı.", color = MaterialTheme.colorScheme.tertiary) },
                                            onClick = { ornekExpanded = false }
                                        )
                                    } else {
                                        ornekler.forEach { ornek ->
                                            DropdownMenuItem(
                                                text = {
                                                    Column {
                                                        Text(ornek.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                                        Text(
                                                            "${ornek.sampleCode} · ${ornek.currentAmount} ${ornek.unit}",
                                                            fontSize = 11.sp,
                                                            color = MaterialTheme.colorScheme.tertiary
                                                        )
                                                    }
                                                },
                                                onClick = {
                                                    mName = ornek.name
                                                    mBirim = ornek.unit
                                                    selectedInventoryId = ""
                                                    if (mAciklama.isBlank()) mAciklama = ornek.sampleCode
                                                    ornekExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))

                    // Çözelti / Molarite Modu Seçici
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth().clickable { isCozeltiModu = !isCozeltiModu }
                            ) {
                                Text(
                                    "🧪 Çözelti / Derişim Olarak Tanımla",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Switch(
                                    checked = isCozeltiModu,
                                    onCheckedChange = { isCozeltiModu = it }
                                )
                            }

                            if (isCozeltiModu) {
                                Spacer(Modifier.height(6.dp))
                                Text("Derişim Birimi:", fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf("M", "mM", "µM", "% w/v", "% v/v").forEach { birimSecenek ->
                                        FilterChip(
                                            selected = seciliDerisimBirimi.equals(birimSecenek, ignoreCase = true),
                                            onClick = { seciliDerisimBirimi = birimSecenek },
                                            label = { Text(birimSecenek, fontSize = 10.sp) }
                                        )
                                    }
                                }

                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = hazirlamaHacmiMetin,
                                        onValueChange = { hazirlamaHacmiMetin = it },
                                        label = { Text("Hedef Hacim (mL)") },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                    )
                                    val isMolarGrup = seciliDerisimBirimi.equals("M", true) ||
                                            seciliDerisimBirimi.equals("mM", true) ||
                                            seciliDerisimBirimi.equals("µM", true)
                                    if (isMolarGrup) {
                                        OutlinedTextField(
                                            value = molAgirligiMetin,
                                            onValueChange = { molAgirligiMetin = it },
                                            label = { Text("MW (g/mol)") },
                                            modifier = Modifier.weight(1f),
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    if (!isCozeltiModu) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = mMiktar,
                                onValueChange = { mMiktar = it },
                                label = { Text("Miktar") },
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            com.labmate.app.ui.components.SerbestBirimSecici(
                                birim = mBirim,
                                onBirimChange = { mBirim = it },
                                modifier = Modifier.weight(1.2f)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        com.labmate.app.ui.components.HazirBirimCipleri(
                            seciliBirim = mBirim,
                            onBirimSec = { mBirim = it }
                        )
                    } else {
                        OutlinedTextField(
                            value = mMiktar,
                            onValueChange = { mMiktar = it },
                            label = { Text("İstenen Derişim Değeri ($seciliDerisimBirimi)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = mAciklama,
                        onValueChange = { mAciklama = it },
                        label = { Text("Açıklama") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (mName.isNotBlank()) {
                        val guncel = Ingredient(
                            isim = mName,
                            miktar = mMiktar,
                            birim = if (isCozeltiModu) seciliDerisimBirimi else mBirim,
                            inventoryId = if (kaynakModu == "ornek") "" else selectedInventoryId,
                            aciklama = mAciklama,
                            derisimBirimi = if (isCozeltiModu) seciliDerisimBirimi else null,
                            hazirlamaHacmiMl = if (isCozeltiModu) hazirlamaHacmiMetin.trim().replace(",", ".").toDoubleOrNull() else null,
                            molAgirligi = if (isCozeltiModu) molAgirligiMetin.trim().replace(",", ".").toDoubleOrNull() else null
                        )
                        val guncelListe = malzemeListesiniGuncelle(malzemeler, duzenlenecekMalzemeIndex, guncel)
                        malzemeler.clear()
                        malzemeler.addAll(guncelListe)
                        duzenlenecekMalzemeIndex = null
                        showAddMaterialDialog = false
                    }
                }) { Text(if (duzenlenen == null) "Ekle" else "Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = {
                    duzenlenecekMalzemeIndex = null
                    showAddMaterialDialog = false
                }) { Text("İptal") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isExecutingProtocol) "Protokol Yürütülüyor" else "Prosedür Detayı",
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
                    if (!isExecutingProtocol) {
                        if (isEditing && procedure != null) {
                            val olcumEksik = protocolSteps.any {
                                it.type == "MEASUREMENT" && it.description.isBlank()
                            }
                            TextButton(
                                enabled = !olcumEksik,
                                onClick = {
                                    val updatedProc = procedureKaydetPlani(
                                        mevcut = procedure,
                                        ad = ad,
                                        malzemeler = malzemeler,
                                        beklemeler = beklemeler,
                                        adimAdimlari = protocolSteps
                                    )
                                    val p = project
                                    if (p != null) {
                                        prosedurListesiniGuncelle(p, procedureIndex, updatedProc)?.let { guncel ->
                                            viewModel.updateProject(guncel)
                                        }
                                    }
                                    sonYuklenenProcedure = updatedProc
                                    isEditing = false
                                }
                            ) {
                                Text("Kaydet", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                        } else if (!isEditing) {
                            IconButton(onClick = { showHesapSihirbazi = true }) {
                                Icon(Icons.Rounded.Calculate, contentDescription = "Hesaplama Sihirbazı", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { isEditing = true }) {
                                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.edit), tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { showQrShareDialog = true }) {
                                Icon(Icons.Rounded.QrCode2, contentDescription = "QR Kod ile Paylaş", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { showShareDialog = true }) {
                                Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share_copy_to_project), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (isEditing) {
                    OutlinedTextField(
                        value = ad,
                        onValueChange = { ad = it },
                        label = { Text("Prosedür Adı") },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                        )
                    )
                } else {
                    Text(ad, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    if (!procedure.sourceExperimentName.isNullOrBlank()) {
                        Text(
                            "Kaynak: ${procedure.sourceExperimentName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(24.dp))

                if (!isExecutingProtocol) {
                    Text("MALZEMELER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(8.dp))
                    malzemeler.forEachIndexed { index, item ->
                        Row(modifier = Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("• ${item.isim}", color = MaterialTheme.colorScheme.onSurface)
                                if (item.aciklama.isNotBlank()) {
                                    Text(
                                        item.aciklama,
                                        fontSize = 11.sp,
                                        fontStyle = FontStyle.Italic,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text("${item.miktar} ${item.birim}", color = MaterialTheme.colorScheme.primary)
                            if (isEditing) {
                                IconButton(onClick = {
                                    duzenlenecekMalzemeIndex = index
                                    showAddMaterialDialog = true
                                }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Malzemeyi Düzenle", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { malzemeIndexToDelete = index }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Sil", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    if (isEditing) {
                        TextButton(onClick = { showAddMaterialDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Text("Malzeme Ekle")
                        }
                    }

                }

                Text(if (isExecutingProtocol) "AKTİF ADIM" else "UYGULAMA ADIMLARI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                
                if (isEditing) {
                    protocolSteps.forEachIndexed { index, step ->
                        val adimArka = adimArkaplanRenk(step.type, step.durationSeconds)
                        val adimVurgu = adimVurguRengi(step.type, step.durationSeconds)
                        val adimMetin = adimMetinRengi(step.type)
                        val adimAlanRenkleri = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = adimMetin,
                            unfocusedTextColor = adimMetin,
                            focusedLabelColor = adimVurgu,
                            unfocusedLabelColor = adimMetin.copy(alpha = 0.78f),
                            focusedBorderColor = adimVurgu,
                            unfocusedBorderColor = adimMetin.copy(alpha = 0.45f),
                            cursorColor = adimVurgu,
                            focusedPlaceholderColor = adimMetin.copy(alpha = 0.6f),
                            unfocusedPlaceholderColor = adimMetin.copy(alpha = 0.6f),
                            focusedTrailingIconColor = adimVurgu,
                            unfocusedTrailingIconColor = adimMetin.copy(alpha = 0.75f)
                        )
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = adimArka
                            ),
                            border = BorderStroke(1.dp, adimVurgu.copy(alpha = 0.4f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Adım ${index + 1} (${adimTipEtiketi(step.type)})", style = MaterialTheme.typography.labelSmall, color = adimVurgu, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.weight(1f))
                                    IconButton(
                                        onClick = {
                                            if (index > 0) {
                                                val prev = protocolSteps[index - 1]
                                                protocolSteps[index - 1] = step
                                                protocolSteps[index] = prev
                                            }
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Yukarı", tint = adimVurgu) }
                                    IconButton(
                                        onClick = {
                                            if (index < protocolSteps.size - 1) {
                                                val next = protocolSteps[index + 1]
                                                protocolSteps[index + 1] = step
                                                protocolSteps[index] = next
                                            }
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Aşağı", tint = adimVurgu) }
                                    IconButton(
                                        onClick = { stepIndexToDelete = index },
                                        modifier = Modifier.size(24.dp)
                                    ) { Icon(Icons.Rounded.Delete, contentDescription = "Sil", tint = MaterialTheme.colorScheme.error) }
                                }
                                Spacer(modifier = Modifier.height(8.dp))

                                if (step.type == "ACTION") {
                                    OutlinedTextField(
                                        value = step.action,
                                        onValueChange = { newText ->
                                            protocolSteps[index] = step.copy(action = newText)
                                        },
                                        label = { Text("Eylem Tanımı") },
                                        colors = adimAlanRenkleri,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else if (step.type == "WAIT") {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = (step.durationSeconds / 3600).toString(),
                                            onValueChange = { valH ->
                                                val h = valH.filter { it.isDigit() }.toIntOrNull() ?: 0
                                                protocolSteps[index] = step.copy(
                                                    durationSeconds = SureBirlestir(h, (step.durationSeconds / 60) % 60, step.durationSeconds % 60)
                                                )
                                            },
                                            label = { Text("Süre (Saat)") },
                                            colors = adimAlanRenkleri,
                                            modifier = Modifier.weight(1f),
                                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                                        )
                                        OutlinedTextField(
                                            value = ((step.durationSeconds / 60) % 60).toString(),
                                            onValueChange = { valM ->
                                                val m = valM.filter { it.isDigit() }.toIntOrNull() ?: 0
                                                protocolSteps[index] = step.copy(
                                                    durationSeconds = SureBirlestir(step.durationSeconds / 3600, m, step.durationSeconds % 60)
                                                )
                                            },
                                            label = { Text("Süre (Dk)") },
                                            colors = adimAlanRenkleri,
                                            modifier = Modifier.weight(1f),
                                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                                        )
                                        OutlinedTextField(
                                            value = (step.durationSeconds % 60).toString(),
                                            onValueChange = { valS ->
                                                val s = valS.filter { it.isDigit() }.toIntOrNull() ?: 0
                                                protocolSteps[index] = step.copy(
                                                    durationSeconds = SureBirlestir(step.durationSeconds / 3600, (step.durationSeconds / 60) % 60, s)
                                                )
                                            },
                                            label = { Text("Süre (Sn)") },
                                            colors = adimAlanRenkleri,
                                            modifier = Modifier.weight(1f),
                                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = step.description,
                                        onValueChange = { desc ->
                                            protocolSteps[index] = step.copy(description = desc)
                                        },
                                        label = { Text("Açıklama / İşlem Adı") },
                                        colors = adimAlanRenkleri,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else if (step.type == "MEASUREMENT") {
                                    val aciklamaBos = step.description.isBlank()
                                    OutlinedTextField(
                                        value = step.description,
                                        onValueChange = { desc ->
                                            protocolSteps[index] = step.copy(description = desc)
                                        },
                                        label = { Text("Açıklama (zorunlu)") },
                                        isError = aciklamaBos,
                                        supportingText = if (aciklamaBos) {
                                            { Text("Ölçüm açıklaması boş bırakılamaz.") }
                                        } else null,
                                        colors = adimAlanRenkleri,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = step.measuredValue ?: "",
                                            onValueChange = { v ->
                                                protocolSteps[index] = step.copy(measuredValue = v)
                                            },
                                            label = { Text("Ölçülen Değer (isteğe bağlı)") },
                                            colors = adimAlanRenkleri,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = step.unit ?: "",
                                            onValueChange = { u ->
                                                protocolSteps[index] = step.copy(unit = u)
                                            },
                                            label = { Text("Birim (isteğe bağlı)") },
                                            colors = adimAlanRenkleri,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                } else if (step.type == "ADD_SUBSTANCE") {
                                    var substanceExpanded by remember { mutableStateOf(false) }
                                    val currentQuery = step.substanceName.orEmpty().trim()
                                    val filteredMalzemeler = remember(currentQuery, malzemeler.toList()) {
                                        if (currentQuery.isEmpty()) {
                                            malzemeler.toList()
                                        } else {
                                            malzemeler.filter { it.isim.contains(currentQuery, ignoreCase = true) }
                                        }
                                    }

                                    ExposedDropdownMenuBox(
                                        expanded = substanceExpanded && filteredMalzemeler.isNotEmpty(),
                                        onExpandedChange = { substanceExpanded = it },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        OutlinedTextField(
                                            value = step.substanceName ?: "",
                                            onValueChange = { newText ->
                                                protocolSteps[index] = step.copy(substanceName = newText)
                                                substanceExpanded = true
                                            },
                                            label = { Text("Madde Adı") },
                                            placeholder = { Text("Malzeme ara veya harici madde yaz...") },
                                            trailingIcon = {
                                                if (malzemeler.isNotEmpty()) {
                                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = substanceExpanded)
                                                }
                                            },
                                            colors = adimAlanRenkleri,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .menuAnchor(MenuAnchorType.PrimaryEditable, enabled = true)
                                        )

                                        if (filteredMalzemeler.isNotEmpty()) {
                                            ExposedDropdownMenu(
                                                expanded = substanceExpanded,
                                                onDismissRequest = { substanceExpanded = false }
                                            ) {
                                                Text(
                                                    text = "PROSEDÜR MALZEMELERİ (${filteredMalzemeler.size})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.tertiary,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                                filteredMalzemeler.forEach { mat ->
                                                    DropdownMenuItem(
                                                        text = {
                                                            Column {
                                                                Text(
                                                                    mat.isim,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = MaterialTheme.colorScheme.onSurface
                                                                )
                                                                val extraDetails = listOf(
                                                                    "${mat.miktar} ${mat.birim}".trim(),
                                                                    mat.aciklama
                                                                ).filter { it.isNotBlank() }.joinToString(" • ")
                                                                if (extraDetails.isNotBlank()) {
                                                                    Text(
                                                                        extraDetails,
                                                                        style = MaterialTheme.typography.bodySmall,
                                                                        color = MaterialTheme.colorScheme.tertiary
                                                                    )
                                                                }
                                                            }
                                                        },
                                                        leadingIcon = {
                                                            Icon(
                                                                Icons.Rounded.Science,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        },
                                                        onClick = {
                                                            val autoAmount = if (step.amount.isNullOrBlank() && mat.miktar.isNotBlank()) {
                                                                "${mat.miktar} ${mat.birim}".trim()
                                                            } else {
                                                                step.amount
                                                            }
                                                            protocolSteps[index] = step.copy(
                                                                substanceName = mat.isim,
                                                                amount = autoAmount
                                                            )
                                                            substanceExpanded = false
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Yukarıdaki malzemelerden hızlı seçim chip'leri
                                    if (malzemeler.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            "Yukarıdaki Malzemeler:",
                                            fontSize = 11.sp,
                                            color = adimMetin.copy(alpha = 0.8f),
                                            fontWeight = FontWeight.Medium
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            items(malzemeler) { mat ->
                                                val isSelected = step.substanceName == mat.isim
                                                SuggestionChip(
                                                    onClick = {
                                                        val autoAmount = if (step.amount.isNullOrBlank() && mat.miktar.isNotBlank()) {
                                                            "${mat.miktar} ${mat.birim}".trim()
                                                        } else {
                                                            step.amount
                                                        }
                                                        protocolSteps[index] = step.copy(
                                                            substanceName = mat.isim,
                                                            amount = autoAmount
                                                        )
                                                    },
                                                    label = {
                                                        Text(
                                                            text = if (mat.miktar.isNotBlank()) "${mat.isim} (${mat.miktar} ${mat.birim})".trim() else mat.isim,
                                                            fontSize = 11.sp
                                                        )
                                                    },
                                                    colors = SuggestionChipDefaults.suggestionChipColors(
                                                        containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                                        labelColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                                    ),
                                                    border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = step.amount ?: "",
                                            onValueChange = { newText ->
                                                protocolSteps[index] = step.copy(amount = newText)
                                            },
                                            label = { Text("Miktar") },
                                            colors = adimAlanRenkleri,
                                            modifier = Modifier.weight(1f)
                                        )
                                        com.labmate.app.ui.components.SerbestBirimSecici(
                                            birim = step.unit ?: "",
                                            onBirimChange = { newUnit ->
                                                protocolSteps[index] = step.copy(unit = newUnit)
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    com.labmate.app.ui.components.HazirBirimCipleri(
                                        seciliBirim = step.unit ?: "",
                                        onBirimSec = { newUnit ->
                                            protocolSteps[index] = step.copy(unit = newUnit)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    var typeExpanded by remember { mutableStateOf(false) }
                                    ExposedDropdownMenuBox(
                                        expanded = typeExpanded,
                                        onExpandedChange = { typeExpanded = !typeExpanded },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        OutlinedTextField(
                                            value = step.substanceType?.displayName ?: "Madde Tipi Seçiniz (Sıvı, Biyolojik, Katı)",
                                            onValueChange = {},
                                            readOnly = true,
                                            label = { Text("Madde Tipi") },
                                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
                                            colors = adimAlanRenkleri,
                                            modifier = Modifier.fillMaxWidth().menuAnchor()
                                        )
                                        ExposedDropdownMenu(
                                            expanded = typeExpanded,
                                            onDismissRequest = { typeExpanded = false }
                                        ) {
                                            SubstanceType.values().forEach { stype ->
                                                DropdownMenuItem(
                                                    text = { Text(stype.displayName) },
                                                    onClick = {
                                                        protocolSteps[index] = step.copy(substanceType = stype)
                                                        typeExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = step.description,
                                        onValueChange = { desc ->
                                            protocolSteps[index] = step.copy(description = desc)
                                        },
                                        label = { Text("Talimat / Açıklama (örn. Şu maddeye ekle: …)") },
                                        colors = adimAlanRenkleri,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                protocolSteps.add(ProcedureStep(type = "ACTION", action = ""))
                            },
                            modifier = Modifier.padding(vertical = 8.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Yeni Adım Ekle", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        
                        OutlinedButton(
                            onClick = {
                                protocolSteps.add(ProcedureStep(type = "WAIT", description = "", durationSeconds = 0))
                            },
                            modifier = Modifier.padding(vertical = 8.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.Timer, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Bekleme Süresi Ekle", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                protocolSteps.add(ProcedureStep(type = "MEASUREMENT", description = ""))
                            },
                            modifier = Modifier.padding(vertical = 8.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.Straighten, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Ölçüm Ekle", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                protocolSteps.add(ProcedureStep(type = "ADD_SUBSTANCE", substanceName = "", amount = ""))
                            },
                            modifier = Modifier.padding(vertical = 8.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Madde Ekleme Adımı", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    if (!isExecutingProtocol) {
                        Button(
                            onClick = {
                                stokBuYurutmadaDusuldu = false
                                isExecutingProtocol = true
                                currentStepIdx = -1
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(56.dp).padding(bottom = 12.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("🚀 Protokolü Başlat (Execution Mode)", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }

                        val displayList = if (protocolSteps.isNotEmpty()) protocolSteps.map { st ->
                            when (st.type) {
                                "ACTION" -> st.action
                                "WAIT" -> "Bekleme: ${st.durationSeconds / 60} dk ${st.durationSeconds % 60} sn - ${st.description}"
                                "MEASUREMENT" -> "Ölçüm: ${olcumAdimiMetni(st)}"
                                else -> "Madde Ekleme: ${st.substanceName ?: ""} - ${st.amount ?: ""}"
                            }
                        } else steps

                        displayList.forEachIndexed { index, stepText ->
                            val kartaAdim = if (protocolSteps.isNotEmpty() && protocolSteps.size > index) {
                                protocolSteps[index]
                            } else null
                            val stepType = kartaAdim?.type ?: "ACTION"

                            val durationSeconds = if (kartaAdim != null && kartaAdim.type == "WAIT") {
                                kartaAdim.durationSeconds
                            } else viewModel.extractTimeFromText(stepText)

                            val completed = kartaAdim?.completedAt

                            Card(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = adimArkaplanRenk(stepType, durationSeconds ?: 0)
                                ),
                                border = if (completed != null) BorderStroke(1.dp, Color(0xFF00BFA5)) else null
                            ) {
                                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (completed != null) {
                                        Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF00BFA5), modifier = Modifier.size(20.dp))
                                    } else {
                                        Text("${index + 1}", fontWeight = FontWeight.Bold, color = adimVurguRengi(stepType, durationSeconds ?: 0))
                                    }
                                    Spacer(Modifier.width(16.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(stepText, style = MaterialTheme.typography.bodyLarge, color = adimMetinRengi(stepType))
                                        if (completed != null) {
                                            Text("Tamamlandı: $completed", fontSize = 11.sp, color = Color(0xFF00BFA5), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (durationSeconds != null && durationSeconds > 0) {
                                        IconButton(onClick = {
                                            val label = if (protocolSteps.isNotEmpty() && protocolSteps.size > index) protocolSteps[index].description else "Adım ${index + 1}"
                                            viewModel.startTimer(
                                                label = label,
                                                seconds = durationSeconds,
                                                projectId = projectId,
                                                experimentId = sonYuklenenProcedure?.experimentId,
                                                procedureIndex = procedureIndex,
                                                stepIndex = index
                                            )
                                        }) {
                                            Icon(Icons.Rounded.Timer, contentDescription = "Start Timer", tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // EXECUTING MODE UI
                        if (currentStepIdx == -1) {
                            // STEP 0: MALZEME HAZIRLIK LİSTESİ
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.secondary),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                                    Text("🧪 STEP 0: GEREKLİ MALZEMELER HAZIRLIK LİSTESİ", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text("Deneye başlamadan önce kullanılacak kimyasalları dolaptan hazırlayın. Detayları (konum, saklama koşulu) görmek için kimyasalın üzerine tıklayın.", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                                    Spacer(modifier = Modifier.height(16.dp))

                                    if (malzemeler.isEmpty()) {
                                        Text("Bu prosedür için kayıtlı malzeme bulunmamaktadır.", color = MaterialTheme.colorScheme.tertiary, fontSize = 14.sp)
                                    } else {
                                        malzemeler.forEach { item ->
                                            val invItem = EnvanterKayit.bul(envanterKayitlari, item.inventoryId, item.isim)
                                            val isCozelti = item.isCozelti
                                            val kartRengi = if (isCozelti) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                                            else MaterialTheme.colorScheme.surface
                                            val kenarRengi = if (isCozelti) MaterialTheme.colorScheme.tertiary
                                            else MaterialTheme.colorScheme.outlineVariant

                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = kartRengi,
                                                border = BorderStroke(if (isCozelti) 1.5.dp else 1.dp, kenarRengi),
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                                    if (isCozelti) {
                                                        cozeltiHesapMalzeme = Pair(item, invItem)
                                                    } else if (invItem != null) {
                                                        selectedInventoryItemForDetail = invItem
                                                    }
                                                }
                                            ) {
                                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Text(item.isim, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                                            if (isCozelti) {
                                                                Spacer(Modifier.width(6.dp))
                                                                Surface(
                                                                    shape = RoundedCornerShape(6.dp),
                                                                    color = MaterialTheme.colorScheme.tertiary
                                                                ) {
                                                                    Text(
                                                                        "🧪 Çözelti / ${item.derisimBirimi ?: item.birim}",
                                                                        fontSize = 9.sp,
                                                                        fontWeight = FontWeight.Bold,
                                                                        color = MaterialTheme.colorScheme.onTertiary,
                                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        if (item.aciklama.isNotBlank()) {
                                                            Text(item.aciklama, fontSize = 11.sp, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.tertiary)
                                                        }
                                                        Text("Prosedür İsteği: ${item.miktar} ${item.birim}", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                                                        if (isCozelti) {
                                                            Text(
                                                                "👆 Çözelti hazırlama hesabı ve reçetesi için dokunun",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Medium,
                                                                color = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                    }
                                                    Column(horizontalAlignment = Alignment.End) {
                                                        Text("Stok: ${invItem?.miktar ?: "?"} ${invItem?.birim ?: item.birim}", fontWeight = FontWeight.Bold, color = if (invItem != null) Color(0xFF2E7D32) else Color.Gray)
                                                        Text(if (isCozelti) "Reçete Hesapla 🧪" else if (invItem != null) "Dolap Konumu İncele 🔍" else "Stokta Bulunamadı", fontSize = 10.sp, color = if (isCozelti) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(24.dp))
                                    Button(
                                        onClick = { stokDus(ilkAdimaGec = true) },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.fillMaxWidth().height(56.dp)
                                    ) {
                                        Icon(Icons.Rounded.PrecisionManufacturing, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("🚀 Hazırlığı Tamamla & Stoktan Düş", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        } else {
                            val activeStep = if (protocolSteps.isNotEmpty() && currentStepIdx < protocolSteps.size) {
                                protocolSteps[currentStepIdx]
                            } else if (steps.isNotEmpty() && currentStepIdx < steps.size) {
                                ProcedureStep(type = "ACTION", action = steps[currentStepIdx])
                            } else null

                            if (activeStep != null) {
                                // Eller Serbest El Hareketi Kontrol Paneli
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (elHareketiAktif) Color(0xFF00BFA5).copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant,
                                        border = BorderStroke(1.dp, if (elHareketiAktif) Color(0xFF00BFA5) else MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.clickable {
                                            elHareketiAktif = !elHareketiAktif
                                            procSettings.isHandGestureEnabled = elHareketiAktif
                                        }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Rounded.FrontHand,
                                                contentDescription = null,
                                                tint = if (elHareketiAktif) Color(0xFF00BFA5) else MaterialTheme.colorScheme.outline,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (elHareketiAktif) "🖐 El Hareketi Aktif" else "🖐 El Hareketi Kapalı",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (elHareketiAktif) Color(0xFF00BFA5) else MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                sesliOkumaAktif = !sesliOkumaAktif
                                                if (sesliOkumaAktif) {
                                                    procedureScope.launch { VoiceAssistantManager.speak("Sesli okuma açık.") }
                                                }
                                            },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                if (sesliOkumaAktif) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                                contentDescription = "Sesli Okuma",
                                                tint = if (sesliOkumaAktif) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                            )
                                        }
                                        IconButton(
                                            onClick = { showElHareketiEgitim = true },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(Icons.Rounded.HelpOutline, contentDescription = "El Hareketi Eğitimi", tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }

                                sonElHareketiMesaj?.let { msg ->
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = Color(0xFF00BFA5),
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    ) {
                                        Text(
                                            text = msg,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                        )
                                    }
                                }

                                val aktifArkaPlan = adimArkaplanRenk(activeStep.type, activeStep.durationSeconds)
                                val aktifVurgu = adimVurguRengi(activeStep.type, activeStep.durationSeconds)
                                val aktifMetin = adimMetinRengi(activeStep.type)
                                Box(modifier = Modifier.fillMaxWidth().heightIn(min = 400.dp), contentAlignment = Alignment.Center) {
                                    ElevatedCard(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                        colors = CardDefaults.elevatedCardColors(containerColor = aktifArkaPlan),
                                        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 8.dp),
                                        shape = RoundedCornerShape(24.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                text = "ADIM ${currentStepIdx + 1} / ${if (protocolSteps.isNotEmpty()) protocolSteps.size else steps.size}",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = aktifVurgu,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(modifier = Modifier.height(24.dp))
                                            Text(
                                                text = when (activeStep.type) {
                                                    "ACTION" -> activeStep.action
                                                    "MEASUREMENT" -> olcumAdimiMetni(activeStep)
                                                    "ADD_SUBSTANCE" -> activeStep.description.ifBlank {
                                                        listOfNotNull(
                                                            activeStep.substanceName?.takeIf { it.isNotBlank() },
                                                            activeStep.amount?.takeIf { it.isNotBlank() }
                                                        ).joinToString(" ")
                                                    }
                                                    else -> activeStep.description
                                                },
                                                style = MaterialTheme.typography.headlineSmall,
                                                color = aktifMetin,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                lineHeight = 32.sp
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(32.dp))

                                val timerLabel = activeStep.description.ifBlank { "Adım ${currentStepIdx + 1}" }
                                val currentTimer = activeTimers.find { it.label == timerLabel }
                                val isTimerRunning = currentTimer != null && currentTimer.remainingSeconds > 0

                                if (activeStep.type == "WAIT") {
                                    if (!timerStarted) {
                                        Button(
                                            onClick = {
                                                timerStarted = true
                                                viewModel.startTimer(
                                                    label = timerLabel,
                                                    seconds = activeStep.durationSeconds,
                                                    projectId = projectId,
                                                    experimentId = sonYuklenenProcedure?.experimentId,
                                                    procedureIndex = procedureIndex,
                                                    stepIndex = currentStepIdx
                                                )
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.fillMaxWidth().height(64.dp)
                                        ) {
                                            Icon(Icons.Rounded.Timer, contentDescription = null, modifier = Modifier.size(28.dp))
                                            Spacer(modifier = Modifier.width(12.dp))
                                            val minutes = activeStep.durationSeconds / 60
                                            val textDesc = if (minutes > 0) "$minutes Dk" else "${activeStep.durationSeconds} Sn"
                                            Text("Sayacı Başlat ($textDesc)", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        }
                                    } else if (isTimerRunning) {
                                        Button(
                                            onClick = { },
                                            enabled = false,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.fillMaxWidth().height(64.dp)
                                        ) {
                                            Icon(Icons.Rounded.HourglassEmpty, contentDescription = null, modifier = Modifier.size(28.dp))
                                            Spacer(modifier = Modifier.width(12.dp))
                                            val remMin = currentTimer!!.remainingSeconds / 60
                                            val remSec = currentTimer.remainingSeconds % 60
                                            Text(String.format("Bekleniyor... %02d:%02d", remMin, remSec), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                if (protocolSteps.isNotEmpty() && currentStepIdx < protocolSteps.size) {
                                                    protocolSteps[currentStepIdx] = activeStep.copy(
                                                        completedAt = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
                                                    )
                                                    persistProtocolProgress()
                                                }
                                                if (currentStepIdx < (if (protocolSteps.isNotEmpty()) protocolSteps.size else steps.size) - 1) {
                                                    currentStepIdx++
                                                } else {
                                                    protokolBitti()
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.fillMaxWidth().height(64.dp)
                                        ) {
                                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(28.dp))
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text("Sonraki Adıma Geç", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            if (protocolSteps.isNotEmpty() && currentStepIdx < protocolSteps.size) {
                                                protocolSteps[currentStepIdx] = activeStep.copy(
                                                    completedAt = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
                                                )
                                                persistProtocolProgress()
                                            }
                                            if (currentStepIdx < (if (protocolSteps.isNotEmpty()) protocolSteps.size else steps.size) - 1) {
                                                currentStepIdx++
                                            } else {
                                                protokolBitti()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.fillMaxWidth().height(64.dp)
                                    ) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(28.dp))
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text("Adımı Tamamla ve Geç", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = { showSapmaDialogInProcedure = true },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("⚠ Bu Adımda Protokol Sapması Bildir", fontWeight = FontWeight.SemiBold)
                                }

                                Spacer(modifier = Modifier.height(16.dp))
                                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    TextButton(onClick = { isExecutingProtocol = false }) {
                                        Text("Protokolü İptal Et / Çık", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (selectedInventoryItemForDetail != null) {
                val item = selectedInventoryItemForDetail!!
                AlertDialog(
                    onDismissRequest = { selectedInventoryItemForDetail = null },
                    title = { Text("Kimyasal Detayı: ${item.ad}", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("📍 Konum / Dolap: ${item.lokasyon.ifEmpty { "Belirtilmemiş" }}", fontSize = 14.sp)
                            Text("🌡️ Saklama Koşulu: ${item.saklamaKosulu.ifEmpty { "Oda Sıcaklığı" }}", fontSize = 14.sp)
                            Text("⏳ Son Kullanma: ${item.skt.ifEmpty { "Belirtilmemiş" }}", fontSize = 14.sp)
                            Text("📊 Güncel Miktar: ${item.miktar} ${item.birim}", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (item.notlar.isNotBlank()) {
                                Text("ℹ️ Ek Bilgi: ${item.notlar}", fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary)
                            }
                            if (item.uyariGerekir) {
                                Text(
                                    "⚠️ Stok seviyesi uyarı eşiğinin altında.",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { selectedInventoryItemForDetail = null }) { Text("Kapat") }
                    }
                )
            }

            // Çözelti Hazırlama Bottom Sheet'i
            if (cozeltiHesapMalzeme != null) {
                com.labmate.app.ui.components.CozeltiHazirlamaBottomSheet(
                    malzeme = cozeltiHesapMalzeme!!.first,
                    envanterKayit = cozeltiHesapMalzeme!!.second,
                    onDismiss = { cozeltiHesapMalzeme = null }
                )
            }

            if (showStockAlertMessage != null) {
                AlertDialog(
                    onDismissRequest = { showStockAlertMessage = null },
                    title = { Text("⚠️ Stok Azaldı Uyarı", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) },
                    text = { Text(showStockAlertMessage!!) },
                    confirmButton = {
                        Button(onClick = { showStockAlertMessage = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                            Text("Anladım")
                        }
                    }
                )
            }

            if (stokDusOnayiBekle) {
                AlertDialog(
                    onDismissRequest = { stokDusOnayiBekle = false },
                    title = { Text("Stok Düşümü", fontWeight = FontWeight.Bold) },
                    text = { Text("Kullanılan malzemeler stoktan düşülsün mü?") },
                    confirmButton = {
                        TextButton(onClick = {
                            stokDusOnayiBekle = false
                            stokDus()
                        }) { Text("Evet", fontWeight = FontWeight.Bold) }
                    },
                    dismissButton = {
                        TextButton(onClick = { stokDusOnayiBekle = false }) { Text("Hayır") }
                    }
                )
            }

            if (showHesapSihirbazi) {
                com.labmate.app.ui.components.HesapSihirbaziDialog(
                    varsayilanReaksiyonSayisi = 10,
                    onDismiss = { showHesapSihirbazi = false },
                    onLabDefterineEkle = { notMetni ->
                        val p = project
                        if (p != null) {
                            viewModel.addNotebookEntry(p.id, notMetni)
                        }
                        showHesapSihirbazi = false
                    },
                    onProsedureAdimEkle = { maddeAd, miktar, birim ->
                        val proc = procedure
                        if (proc != null) {
                            protocolSteps.add(
                                ProcedureStep(
                                    type = "ADD_SUBSTANCE",
                                    action = "$maddeAd ekle",
                                    description = "$maddeAd ekle ($miktar $birim)",
                                    substanceName = maddeAd,
                                    amount = "$miktar $birim"
                                )
                            )
                            val updatedProc = procedureKaydetPlani(
                                mevcut = proc,
                                ad = ad,
                                malzemeler = malzemeler,
                                beklemeler = beklemeler,
                                adimAdimlari = protocolSteps
                            )
                            val p = project
                            if (p != null) {
                                prosedurListesiniGuncelle(p, procedureIndex, updatedProc)?.let { guncel ->
                                    viewModel.updateProject(guncel)
                                }
                            }
                            sonYuklenenProcedure = updatedProc
                        }
                        showHesapSihirbazi = false
                    }
                )
            }

            if (showQrShareDialog) {
                com.labmate.app.ui.components.ProcedureQrShareDialog(
                    procedure = procedure,
                    sourceProjectName = project?.ad,
                    onDismiss = { showQrShareDialog = false }
                )
            }

            if (showShareDialog) {
                var seciliHedefler by remember { mutableStateOf(setOf<String>()) }
                AlertDialog(
                    onDismissRequest = { showShareDialog = false },
                    title = {
                        Text(
                            stringResource(R.string.share_copy_title),
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                procedure.ad,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                            FilledTonalButton(
                                onClick = {
                                    showShareDialog = false
                                    showQrShareDialog = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("QR Kod ile Başka Cihaza Paylaş", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.share_select_targets),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(Modifier.height(8.dp))
                            if (hedefAdaylar.isEmpty()) {
                                Text(
                                    stringResource(R.string.share_no_targets),
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier.heightIn(max = 300.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    items(hedefAdaylar, key = { it.id }) { hedef ->
                                        val isaretli = seciliHedefler.contains(hedef.id)
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isaretli) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceVariant,
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                seciliHedefler = if (isaretli) {
                                                    seciliHedefler - hedef.id
                                                } else {
                                                    seciliHedefler + hedef.id
                                                }
                                            }
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Checkbox(
                                                    checked = isaretli,
                                                    onCheckedChange = { yeni ->
                                                        seciliHedefler = if (yeni) {
                                                            seciliHedefler + hedef.id
                                                        } else {
                                                            seciliHedefler - hedef.id
                                                        }
                                                    }
                                                )
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        hedef.ad,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 14.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        stringResource(
                                                            R.string.share_procedure_count,
                                                            hedef.procedures.size
                                                        ),
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.tertiary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.share_selected_count, seciliHedefler.size),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = seciliHedefler.isNotEmpty(),
                            onClick = {
                                val secilenIdler =
                                    seciliHedefProjeler(hedefAdaylar, seciliHedefler).map { it.id }
                                val kaynak = procedure
                                showShareDialog = false
                                coroutineScope.launch {
                                    shareOutcome = viewModel.proseduruProjelereKopyala(
                                        kaynakProjectId = projectId,
                                        kaynakProcedure = kaynak,
                                        hedefIdleri = secilenIdler,
                                        benimKimligim = paylasimKimligi
                                    )
                                }
                            }
                        ) {
                            Text(
                                stringResource(R.string.share_confirm, seciliHedefler.size),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showShareDialog = false }) {
                            Text(stringResource(R.string.share_cancel))
                        }
                    }
                )
            }

            shareOutcome?.let { sonuc ->
                AlertDialog(
                    onDismissRequest = { shareOutcome = null },
                    title = {
                        Text(
                            stringResource(R.string.share_result_title),
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Column {
                            if (sonuc.ok) {
                                Text(
                                    stringResource(R.string.share_result_success, sonuc.toplam),
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF00BFA5)
                                )
                            } else {
                                Text(
                                    stringResource(R.string.share_result_none),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (sonuc.atlanan.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                sonuc.atlanan.forEach { atilmis ->
                                    val hedefAd = tumProjeler
                                        .find { it.id == atilmis.projectId }?.ad
                                        ?: atilmis.projectId
                                    Text(
                                        "• $hedefAd — ${atilmis.sebep.sebepMetni()}",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { shareOutcome = null }) {
                            Text(stringResource(R.string.close))
                        }
                    }
                )
            }

            malzemeIndexToDelete?.let { idx ->
                val malzemeAdi = malzemeler.getOrNull(idx)?.isim ?: "Malzeme"
                AlertDialog(
                    onDismissRequest = { malzemeIndexToDelete = null },
                    title = { Text("Malzemeyi Sil") },
                    text = { Text("\"$malzemeAdi\" malzemesini prosedürden silmek istediğinize emin misiniz?") },
                    confirmButton = {
                        Button(
                            onClick = {
                                if (idx in malzemeler.indices) {
                                    malzemeler.removeAt(idx)
                                }
                                malzemeIndexToDelete = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { malzemeIndexToDelete = null }) {
                            Text("İptal")
                        }
                    }
                )
            }

            stepIndexToDelete?.let { idx ->
                AlertDialog(
                    onDismissRequest = { stepIndexToDelete = null },
                    title = { Text("Adımı Sil") },
                    text = { Text("${idx + 1}. prosedür adımını silmek istediğinize emin misiniz?") },
                    confirmButton = {
                        Button(
                            onClick = {
                                if (idx in protocolSteps.indices) {
                                    protocolSteps.removeAt(idx)
                                }
                                stepIndexToDelete = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Evet, Sil", color = MaterialTheme.colorScheme.onError)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { stepIndexToDelete = null }) {
                            Text("İptal")
                        }
                    }
                )
            }

            if (showSapmaDialogInProcedure) {
                val expId = sonYuklenenProcedure?.experimentId
                val adimMetin = if (protocolSteps.isNotEmpty() && currentStepIdx in protocolSteps.indices) {
                    protocolSteps[currentStepIdx].action.ifBlank { protocolSteps[currentStepIdx].description }
                } else if (currentStepIdx in steps.indices) {
                    steps[currentStepIdx]
                } else ""

                com.labmate.app.ui.components.SapmaKayitDialog(
                    adimIndex = currentStepIdx,
                    adimMetni = adimMetin,
                    varsayilanKategori = if (protocolSteps.getOrNull(currentStepIdx)?.type == "WAIT") "SURE" else "DIGER",
                    onDismiss = { showSapmaDialogInProcedure = false },
                    onKaydet = { sapma ->
                        if (!expId.isNullOrBlank()) {
                            viewModel.sapmaEkle(projectId, expId, sapma)
                        } else {
                            val notMetni = "⚠ [PROTOKOL SAPMASI - ${sapma.kategori}]\nAdım ${currentStepIdx + 1}: $adimMetin\n" +
                                    (if (!sapma.planlanan.isNullOrBlank()) "Planlanan: ${sapma.planlanan}\n" else "") +
                                    (if (!sapma.gerceklesen.isNullOrBlank()) "Gerçekleşen: ${sapma.gerceklesen}\n" else "") +
                                    "Açıklama: ${sapma.aciklama}"
                            viewModel.addNotebookEntry(projectId, notMetni)
                        }
                        showSapmaDialogInProcedure = false
                    }
                )
            }

            if (showElHareketiEgitim) {
                com.labmate.app.ui.components.ElHareketiEgitimDialog(
                    onDismiss = { showElHareketiEgitim = false }
                )
            }

            if (activeTimers.isNotEmpty()) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).fillMaxWidth().height(64.dp),
                    color = Color.Transparent
                ) {
                    LazyRow(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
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
        }
    }
    }
}

/** Faz 10d — kopyalama engeli sebebinin Türkçe karşılığı (masaüstü anahtarlarıyla aynı). */
@Composable
private fun String.sebepMetni(): String = when (this) {
    com.labmate.app.logic.ShareSebep.PROJE_BULUNAMADI -> stringResource(R.string.share_skip_proje_bulunamadi)
    com.labmate.app.logic.ShareSebep.KENDINE_KOPYALANAMAZ -> stringResource(R.string.share_skip_kendine)
    com.labmate.app.logic.ShareSebep.GECERSIZ_HEDEF -> stringResource(R.string.share_skip_gecersiz)
    com.labmate.app.logic.ShareSebep.UYE_DEGILSIN -> stringResource(R.string.share_skip_uye)
    com.labmate.app.logic.ShareSebep.BOZUK_LISTE -> stringResource(R.string.share_skip_bozuk)
    else -> stringResource(R.string.share_skip_hata)
}

fun SureBirlestir(saat: Int, dakika: Int, saniye: Int): Int = saat * 3600 + dakika * 60 + saniye

fun adimAdimlariniMetneDus(adimAdimlari: List<ProcedureStep>): String =
    adimAdimlari.joinToString("\n") { st ->
        when (st.type) {
            "ACTION" -> st.action
            "WAIT" -> "Bekleme: ${st.durationSeconds / 60} dk ${st.durationSeconds % 60} sn - ${st.description}"
            "MEASUREMENT" -> "Ölçüm: ${olcumAdimiMetni(st)}"
            else -> "Madde Ekleme: ${st.substanceName ?: ""} - ${st.amount ?: ""} (${st.substanceType?.displayName ?: ""})"
        }
    }

fun procedureKaydetPlani(
    mevcut: Procedure,
    ad: String,
    malzemeler: List<Ingredient>,
    beklemeler: List<TimerStep>,
    adimAdimlari: List<ProcedureStep>
): Procedure = mevcut.copy(
    ad = ad,
    adimlar = adimAdimlariniMetneDus(adimAdimlari),
    malzemeler = java.util.concurrent.CopyOnWriteArrayList(malzemeler),
    beklemeler = java.util.concurrent.CopyOnWriteArrayList(beklemeler),
    protocolSteps = java.util.concurrent.CopyOnWriteArrayList(adimAdimlari)
)

fun procedureIlerlemeKaydi(
    mevcut: Procedure,
    adimAdimlari: List<ProcedureStep>,
    malzemeler: List<Ingredient>? = null,
    beklemeler: List<TimerStep>? = null
): Procedure = mevcut.copy(
    protocolSteps = java.util.concurrent.CopyOnWriteArrayList(adimAdimlari),
    malzemeler = malzemeler?.let { java.util.concurrent.CopyOnWriteArrayList(it) } ?: mevcut.malzemeler,
    beklemeler = beklemeler?.let { java.util.concurrent.CopyOnWriteArrayList(it) } ?: mevcut.beklemeler
)

fun prosedurListesiniGuncelle(project: Project, procedureIndex: Int, guncel: Procedure): Project? {
    val procs = project.procedures.orEmpty().filterNotNull()
    val actualIndex = if (!guncel.id.isNullOrBlank()) {
        val found = procs.indexOfFirst { it.id == guncel.id }
        if (found >= 0) found else (if (procedureIndex == -1) procs.lastIndex else procedureIndex)
    } else {
        if (procedureIndex == -1) procs.lastIndex else procedureIndex
    }
    if (actualIndex < 0 || actualIndex >= procs.size) return null
    val updatedList = java.util.concurrent.CopyOnWriteArrayList(procs)
    updatedList[actualIndex] = guncel
    return project.copy(procedures = updatedList)
}

/**
 * Malzeme dialogunun listeyi nasıl güncellediği: [duzenlenecekIndex] null ise
 * ekleme (sona), değilse **indeks bazlı güncelleme** — sil+yeni ekle değil,
 * sıra ve diğer satırlar (referans dahil) değişmez. Geçersiz indekste liste
 * aynen geri döner.
 */
fun malzemeListesiniGuncelle(
    mevcut: List<Ingredient>,
    duzenlenecekIndex: Int?,
    guncellenmis: Ingredient
): List<Ingredient> = when {
    duzenlenecekIndex == null -> mevcut + guncellenmis
    duzenlenecekIndex !in mevcut.indices -> mevcut.toList()
    else -> mevcut.mapIndexed { i, malzeme ->
        if (i == duzenlenecekIndex) guncellenmis else malzeme
    }
}

fun adimTipEtiketi(type: String): String = when (type) {
    "ACTION" -> "Eylem"
    "WAIT" -> "Bekleme"
    "MEASUREMENT" -> "Ölçüm"
    else -> "Madde Ekleme"
}

fun olcumAdimiMetni(step: ProcedureStep): String {
    val deger = step.measuredValue?.trim().orEmpty()
    val birim = step.unit?.trim().orEmpty()
    val olcum = listOf(deger, birim).filter { it.isNotEmpty() }.joinToString(" ")
    val aciklama = step.description.trim()
    return when {
        olcum.isEmpty() -> aciklama
        aciklama.isEmpty() -> olcum
        else -> "$aciklama → $olcum"
    }
}
