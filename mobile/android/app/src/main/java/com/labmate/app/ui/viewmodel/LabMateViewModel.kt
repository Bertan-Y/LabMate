package com.labmate.app.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.labmate.app.data.LabMateRepository
import com.labmate.app.data.Project
import com.labmate.app.data.ProjectFile
import com.labmate.app.data.FileVersion
import com.labmate.app.data.Experiment
import com.labmate.app.data.ExperimentSetupContainer
import com.labmate.app.data.PetriDish
import com.labmate.app.data.PetriIncubationStatus
import com.labmate.app.data.ErlenFlask
import com.labmate.app.data.ErlenPopulationRecord
import com.labmate.app.data.DeneyAdimi
import com.labmate.app.data.DeneyAdimKaynagi
import com.labmate.app.data.OlcumKaydi
import com.labmate.app.data.PlateType
import com.labmate.app.data.ProcedureStep
import com.labmate.app.data.WellData
import com.labmate.app.logic.AssignNormalize
import com.labmate.app.logic.AuditLogger
import com.labmate.app.logic.ErlenKulturMantigi
import com.labmate.app.logic.DriveManager
import com.labmate.app.logic.DriveSyncResult
import com.labmate.app.logic.EncryptionManager
import com.labmate.app.logic.KeySyncManager
import com.labmate.app.logic.SecureDriveWrapper
import com.labmate.app.logic.DriveAuthManager
import com.labmate.app.logic.EmergencyDeepLink
import com.labmate.app.ui.components.RichTextEditorState
import com.labmate.app.logic.VoiceAssistantManager
import com.labmate.app.logic.CommandParser
import com.labmate.app.logic.TimerStore
import com.labmate.app.logic.receiver.AlarmService
import com.labmate.app.logic.receiver.TimerAlarmHelper
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.async

data class ActiveTimer(
    val id: String,
    val label: String,
    val totalSeconds: Int,
    val remainingSeconds: Int,
    val endTime: Long,
    val projectId: String? = null,
    val experimentId: String? = null,
    val procedureIndex: Int? = null,
    val stepIndex: Int? = null
)

/** Okunamayan proje için "parola ile yeniden dene" denemesi (UX sayacı, brute-force değil). */
data class ProjectUnlockState(
    val projectId: String,
    val attempt: Int,
    val checking: Boolean,
    val error: String?
)

data class DriveSyncUiState(
    val calisiyor: Boolean = false,
    val sonuc: DriveSyncResult? = null,
    val sonZaman: Long? = null
)

data class KatilimUiState(
    val calisiyor: Boolean = false,
    val basariliMesaj: String? = null,
    val hata: String? = null,
    val zaman: Long? = null
)

enum class WellFormat(val rows: Int, val cols: Int) {
    W12(3, 4), W24(4, 6), W48(6, 8), W96(8, 12)
}

enum class SelectionMode {
    SINGLE, MULTI, RANGE
}

data class TubeColor(val main: String, val dark: String, val liquid: String)

data class LabState(
    val wellPlateFormat: WellFormat = WellFormat.W96,
    val selectedWells: Set<String> = emptySet(),
    val selectionMode: SelectionMode = SelectionMode.MULTI,
    val tubeCount: Int = 8,
    val selectedTubes: Set<Int> = emptySet(),
    val tubeColors: Map<Int, TubeColor> = emptyMap(),
    val wellStates: Map<String, com.labmate.app.data.WellState> = emptyMap(),
    val biologicalSamples: List<com.labmate.app.data.BiologicalSample> = emptyList(),
    val bottleVolume: Double? = null,
    // Faz 23 — container'dan türetilen canlı görünüm katmanı:
    val tubeNames: Map<Int, String> = emptyMap(),                 // tubeId (1-taban) → WellData.name
    val tubeEntries: Map<Int, List<com.labmate.app.data.WellEntry>> = emptyMap(), // tubeId → girişler
    val bottleWellName: String = "BOTTLE_MAIN",                   // şişe WellData.name (kimlik anahtarı: wells["BOTTLE_MAIN"])
    val bottleEntries: List<BottleEntry> = emptyList(),
    // Kuyucuk popup'ı madde adı + miktar + birim satırlarını WellEntry'den okur.
    val wellEntries: Map<String, List<com.labmate.app.data.WellEntry>> = emptyMap(), // wellId → girişler
    // Madde 11 — plaka isimlendirme (container'dan türetilir; kalıcı yazım repository üzerinden):
    val wellNames: Map<String, String> = emptyMap(), // kuyuId → kullanıcı kuyu adı (kimlikten farklıysa)
    val rowLabels: Map<String, String> = emptyMap(), // "A" → satır adı
    val colLabels: Map<String, String> = emptyMap(), // "1" → sütun adı
    // Madde 5 — container.olcumler'den türetilen ölçüm görünümü (hedef → en yeni önce).
    val olcumler: Map<String, List<com.labmate.app.data.OlcumKaydi>> = emptyMap()
)

data class BottleEntry(
    val id: String = java.util.UUID.randomUUID().toString(),
    val substanceName: String,
    val amount: Double,
    val unit: String,
    val typeName: String = "Sıvı"
)

/**
 * Faz 24 — container'dan LabState türetir (saf fonksiyon; birim testi ile doğrulanır).
 *
 * UI katmanı HER ZAMAN container'dan yeniden kurulur:
 * - `tubeNames`/`tubeEntries` container.tubes'tan (kalıcı içerik),
 * - `wellStates` kuyu/tüp girişlerinden (doluluk + mikroplaka etiketleri),
 * - `bottleEntries` wells["BOTTLE_MAIN"] girdilerinden.
 * Böylece kalıcı yazım sonrası UI anında tazelenir ve seçimler sıfırlanır.
 */
internal fun labStateKur(
    container: ExperimentSetupContainer,
    mevcut: LabState = LabState()
): LabState {
    val format = when (container.plateType) {
        PlateType.WELL_12 -> WellFormat.W12
        PlateType.WELL_24 -> WellFormat.W24
        PlateType.WELL_48 -> WellFormat.W48
        else -> WellFormat.W96
    }
    val tubes = container.tubes ?: emptyList()
    val tubeNames: Map<Int, String> = tubes.mapIndexed { i, t -> (i + 1) to t.name }.toMap()
    val tubeEntries: Map<Int, List<com.labmate.app.data.WellEntry>> =
        tubes.mapIndexed { i, t -> (i + 1) to t.entries.toList() }.toMap()

    // Kuyu kimlikleri TEK kaynaktan türetilir: hem doluluk (wellStates) hem popup
    // içerik listesi (wellEntries) aynı WellData üzerinden okunur.
    val kuyuKaynaklari: List<Pair<String, com.labmate.app.data.WellData>> = when {
        container.setupType == "BOTTLE" -> emptyList() // şişe UI'ı bottleEntries kullanır
        container.setupType == "TUBERACK" -> tubes.mapIndexed { i, tube ->
            // TubeRackViewer doluluğu tubeId → "A1"-tipi wellId eşlemesinden okur.
            val tubeId = i + 1
            val row = (tubeId - 1) / format.cols
            val col = (tubeId - 1) % format.cols
            "${(row + 'A'.code).toChar()}${col + 1}" to tube
        }
        else -> (container.wells ?: emptyMap()).mapNotNull { (wellId, wd) ->
            if (wellId == "BOTTLE_MAIN") return@mapNotNull null
            wellId.firstOrNull()?.uppercaseChar()?.minus('A') ?: return@mapNotNull null
            wellId.substring(1).toIntOrNull()?.minus(1) ?: return@mapNotNull null
            wellId to wd
        }
    }

    val wellStates: Map<String, com.labmate.app.data.WellState> = kuyuKaynaklari.mapNotNull { (wellId, wd) ->
        val row = wellId.first().uppercaseChar() - 'A'
        val col = wellId.substring(1).toIntOrNull()?.minus(1) ?: return@mapNotNull null
        wellId to com.labmate.app.data.WellState(
            row = row, col = col,
            substances = wd.entries.map { com.labmate.app.logic.SetupIcerikMantik.wellEntryToSubstance(it) }
        )
    }.toMap()

    // Popup satırları (madde adı + miktar + birim) WellEntry kimliğiyle — düzenleme/silme
    // işlemi doğrudan bu listedeki entry.id ile çağrılır.
    val wellEntries: Map<String, List<com.labmate.app.data.WellEntry>> =
        kuyuKaynaklari.associate { (wellId, wd) -> wellId to wd.entries.toList() }

    // Madde 11 — kuyu adları: MICROPLATE kuyu kimliği WellData.name ile aynıysa
    // kullanıcı adı yoktur (varsayılan kimlik); farklıysa (kuyu/tüp adı) UI'a akar.
    val wellNames: Map<String, String> = kuyuKaynaklari.mapNotNull { (wellId, wd) ->
        wd.name.takeIf { it.isNotBlank() && it != wellId }?.let { wellId to it }
    }.toMap()
    val rowLabels: Map<String, String> = container.rowLabels ?: emptyMap()
    val colLabels: Map<String, String> = container.colLabels ?: emptyMap()

    val bottleEntries: List<BottleEntry> = if (container.setupType == "BOTTLE") {
        container.wells?.get("BOTTLE_MAIN")?.entries?.map { e ->
            BottleEntry(
                id = e.id,
                substanceName = e.substanceName,
                amount = e.amount,
                unit = e.unit,
                typeName = when (e.substanceType) {
                    com.labmate.app.data.SubstanceType.BIOLOGICAL -> "Biyolojik"
                    com.labmate.app.data.SubstanceType.SOLID -> "Katı"
                    else -> "Sıvı"
                }
            )
        } ?: emptyList()
    } else emptyList()

    // Madde 5 — ölçüm kayıtları hedefe göre gruplanır; ISO tarih metinsel olarak da
    // kronolojik olduğundan en yeni önce sıralama güvenlidir (geçmiş görünümü bu sırayı okur).
    val olcumler: Map<String, List<com.labmate.app.data.OlcumKaydi>> =
        (container.olcumler ?: emptyList<com.labmate.app.data.OlcumKaydi>())
            .groupBy { it.hedef }
            .mapValues { (_, kayitlar) -> kayitlar.sortedByDescending { it.tarih } }

    return mevcut.copy(
        wellPlateFormat = format,
        tubeCount = container.tubes?.size ?: 0,
        selectedWells = emptySet(), // Seçim geçicidir; düzeneğe geçince sıfırlanır
        selectedTubes = emptySet(),
        tubeNames = tubeNames,
        tubeEntries = tubeEntries,
        // Kuyu içerikleri her zaman container'dan yeniden kurulur: önceki
        // düzeneğin LabState-only içerikleri yeni düzeneğe sızmaz ve kalıcı
        // yazım sonrası doluluk anında görünür.
        wellStates = wellStates,
        bottleVolume = container.volumeMl,
        bottleEntries = bottleEntries,
        wellEntries = wellEntries,
        wellNames = wellNames,
        rowLabels = rowLabels,
        colLabels = colLabels,
        olcumler = olcumler
    )
}

interface WellPlateListener {
    fun onWellSelected(wellId: String, isSelected: Boolean)
    fun onSelectionChanged(selectedWells: Set<String>)
    fun onWellLongPressed(wellId: String)
}

interface TubeRackListener {
    fun onTubeSelected(tubeIndex: Int)
    fun onTubeReordered(fromIndex: Int, toIndex: Int)
    fun onTubeColorChanged(tubeIndex: Int, color: TubeColor)
}

private const val EMERGENCY_INIT_WAIT_MS = 5_000L
private const val EMERGENCY_PROJECT_WAIT_MS = 2_000L
// Widget'tan soguk acilis: sifreli projelerin cozulmesi (Argon2) uzun surebilir.
private const val WIDGET_PROJECT_WAIT_MS = 15_000L

sealed class AppState {
    object Loading : AppState()
    object Success : AppState()
    data class Error(val message: String) : AppState()
}

class LabMateViewModel(
    application: Application,
    private val repository: LabMateRepository,
    private val driveManager: DriveManager,
    private val keySyncManager: KeySyncManager
) : AndroidViewModel(application) {

    private val secureDriveWrapper = SecureDriveWrapper(driveManager, EncryptionManager, keySyncManager)

    private val _isDriveConnected = MutableStateFlow(driveManager.isReady())
    val isDriveConnected: StateFlow<Boolean> = _isDriveConnected.asStateFlow()

    private val _driveSyncState = MutableStateFlow(DriveSyncUiState())
    val driveSyncState: StateFlow<DriveSyncUiState> = _driveSyncState.asStateFlow()

    private val _katilimState = MutableStateFlow(KatilimUiState())
    val katilimState: StateFlow<KatilimUiState> = _katilimState.asStateFlow()

    private val _userEmail = MutableStateFlow<String?>(null)
    val userEmail: StateFlow<String?> = _userEmail.asStateFlow()

    /** Faz 11 — masaüstündeki profil (unvan/isim/ORCID/enstitü), `SettingsManager`'dan okunur. */
    private val _profil = MutableStateFlow(com.labmate.app.logic.UserProfile())
    val profil: StateFlow<com.labmate.app.logic.UserProfile> = _profil.asStateFlow()

    val projects: StateFlow<List<Project>> = repository.projects

    val envanterHata: StateFlow<String?> = repository.envanterHata

    fun firstReadableProject(): Project? = projects.value.firstOrNull { it.isReadable }

    /**
     * Drive OAuth hata zinciri (9a): yetkilendirme/oturum hataları Türkçe olarak
     * [DriveAuthManager] akışına yazılır; UI (MainActivity snackbar) bunu okur.
     */
    val driveAuthError: StateFlow<String?> = DriveAuthManager.authError

    fun clearDriveAuthError() = DriveAuthManager.clearAuthError()

    /** Geri dönüş başarısız: hata metni akışta, bağlantı durumunu tazele. */
    fun onDriveRedirectFailed(message: String) {
        if (message.isNotBlank() && DriveAuthManager.authError.value == null) {
            DriveAuthManager.publishAuthError(message)
        }
        _isDriveConnected.value = DriveAuthManager.isAuthorized()
    }

    private val _pendingEmergencyDeepLink = MutableStateFlow<EmergencyDeepLink?>(null)
    val pendingEmergencyDeepLink: StateFlow<EmergencyDeepLink?> = _pendingEmergencyDeepLink.asStateFlow()

    fun onEmergencyDeepLink(link: EmergencyDeepLink?) {
        _pendingEmergencyDeepLink.value = link
    }

    suspend fun resolveEmergencyRoute(link: EmergencyDeepLink): String? {
        withTimeoutOrNull(EMERGENCY_INIT_WAIT_MS) {
            appState.first { it !is AppState.Loading }
        }
        val project = withTimeoutOrNull(EMERGENCY_PROJECT_WAIT_MS) {
            projects.first { list -> list.any { it.id == link.projectId } }
        }?.find { it.id == link.projectId } ?: return null

        return if (link.noteIndex in project.labNotebook.indices) {
            "notebook/${link.projectId}/${link.noteIndex}"
        } else {
            "project/${link.projectId}"
        }
    }

    // ── Widget derin baglantilari (Yapilacaklar/Projeler/OrnekTara) ──────────

    private val _pendingNotificationDeepLink = MutableStateFlow<String?>(null)
    val pendingNotificationDeepLink: StateFlow<String?> = _pendingNotificationDeepLink.asStateFlow()

    fun onNotificationDeepLink(route: String?) {
        _pendingNotificationDeepLink.value = route
    }

    /** Faz 27 — QR kod / labmate://procedure-import derin bağlantısından gelen prosedür. */
    private val _pendingQrProcedure = MutableStateFlow<com.labmate.app.data.Procedure?>(null)
    val pendingQrProcedure: StateFlow<com.labmate.app.data.Procedure?> = _pendingQrProcedure.asStateFlow()

    fun onIncomingQrProcedure(proc: com.labmate.app.data.Procedure?) {
        _pendingQrProcedure.value = proc
    }

    suspend fun qrProseduruProjelereYapistir(
        kaynakProcedure: com.labmate.app.data.Procedure,
        hedefIdleri: List<String>
    ): Int = withContext(Dispatchers.IO) {
        val tumProjeler = repository.projects.value
        var basarili = 0
        for (pid in hedefIdleri) {
            val hedefProje = tumProjeler.find { it.id == pid && it.isReadable } ?: continue
            try {
                val kopya = com.labmate.app.logic.proseduruKopyala(kaynakProcedure, hedefProje, null)
                val guncel = hedefProje.copy(
                    procedures = java.util.concurrent.CopyOnWriteArrayList(hedefProje.procedures).apply {
                        add(kopya)
                    }
                )
                if (repository.saveProject(guncel)) {
                    AuditLogger.logAction(
                        getApplication(),
                        guncel,
                        auditKey,
                        com.labmate.app.logic.AUDIT_PROSEDUR_KOPYALANDI,
                        kopya.ad,
                        "QR kod ile '${kaynakProcedure.ad}' prosedürü '${kopya.ad}' olarak '${hedefProje.ad}' projesine kopyalandı"
                    )
                    basarili++
                }
            } catch (_: Exception) {
            }
        }
        basarili
    }

    private val _pendingWidgetDeepLink = MutableStateFlow<com.labmate.app.widget.WidgetDeepLink?>(null)
    val pendingWidgetDeepLink: StateFlow<com.labmate.app.widget.WidgetDeepLink?> =
        _pendingWidgetDeepLink.asStateFlow()

    fun onWidgetDeepLink(link: com.labmate.app.widget.WidgetDeepLink?) {
        _pendingWidgetDeepLink.value = link
    }

    /** "Örnek Tara" widget'i: proje detayina girdikten sonra tarama popup'i acilir. */
    private val _pendingWidgetScan = MutableStateFlow(false)
    val pendingWidgetScan: StateFlow<Boolean> = _pendingWidgetScan.asStateFlow()

    fun onWidgetScanConsumed() {
        _pendingWidgetScan.value = false
    }

    /** "Hızlı Hesap" (Dilüsyon / Molarite) widget'i: proje bagimsiz hesap sihirbazini acar. */
    private val _pendingWidgetCalc = MutableStateFlow(false)
    val pendingWidgetCalc: StateFlow<Boolean> = _pendingWidgetCalc.asStateFlow()

    fun onWidgetCalcConsumed() {
        _pendingWidgetCalc.value = false
    }

    /** "Aktif Zamanlayıcı" widget'i: aktif zamanlayici yokken tiklandiginda projeden bagimsiz hizli sayac olusturma penceresini acar. */
    private val _pendingWidgetTimerCreate = MutableStateFlow(false)
    val pendingWidgetTimerCreate: StateFlow<Boolean> = _pendingWidgetTimerCreate.asStateFlow()

    fun onWidgetTimerCreateConsumed() {
        _pendingWidgetTimerCreate.value = false
    }

    /** "Bugün" widget'i: tiklanan deney programinin ait oldugu deneyi dogrudan acar. */
    private val _pendingWidgetExperimentId = MutableStateFlow<String?>(null)
    val pendingWidgetExperimentId: StateFlow<String?> = _pendingWidgetExperimentId.asStateFlow()

    fun onWidgetExperimentConsumed() {
        _pendingWidgetExperimentId.value = null
    }

    suspend fun resolveWidgetRoute(link: com.labmate.app.widget.WidgetDeepLink): String? {
        if (link.calc) {
            _pendingWidgetCalc.value = true
            return null
        }
        if (link.timerCreate) {
            _pendingWidgetTimerCreate.value = true
            return null
        }
        withTimeoutOrNull(EMERGENCY_INIT_WAIT_MS) {
            appState.first { it !is AppState.Loading }
        }
        val liste = withTimeoutOrNull(WIDGET_PROJECT_WAIT_MS) {
            projects.first { l ->
                if (link.projeId != null) {
                    l.any { it.id == link.projeId } || projectsReady
                } else {
                    l.any { it.isReadable } || projectsReady
                }
            }
        } ?: projects.value

        if (!link.deneyId.isNullOrBlank()) {
            _pendingWidgetExperimentId.value = link.deneyId
            lastSelectedTab = 3
        }
        val rota = com.labmate.app.widget.WidgetRoute.resolve(link, liste)
        if (rota != null && link.scan) {
            _pendingWidgetScan.value = true
        }
        return rota
    }

    /**
     * "Parola ile yeniden dene" (9b): okunamayan proje dosyası girilen parola ile
     * doğrudan [LabMateRepository.retryProjectWithPassword] üzerinden tekrar denenir
     * (oturum parolası **geçici olarak ezilmez**).
     */
    fun retryProjectWithPassword(projectId: String, password: String) {
        val onceki = _projectUnlock.value?.takeIf { it.projectId == projectId }
        val attempt = (onceki?.attempt ?: 0) + 1
        _projectUnlock.value = ProjectUnlockState(projectId, attempt, checking = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            val result = repository.retryProjectWithPassword(projectId, password)
            withContext(Dispatchers.Main) {
                _projectUnlock.value = if (result.isSuccess) {
                    ProjectUnlockState(projectId, attempt, checking = false, error = null)
                } else {
                    ProjectUnlockState(
                        projectId = projectId,
                        attempt = attempt,
                        checking = false,
                        error = "Parola doğru değil veya dosya farklı bir anahtarla şifrelenmiş."
                    )
                }
            }
        }
    }

    fun clearProjectUnlock() {
        _projectUnlock.value = null
    }

    private val _projectUnlock = MutableStateFlow<ProjectUnlockState?>(null)
    val projectUnlock: StateFlow<ProjectUnlockState?> = _projectUnlock.asStateFlow()

    private val _globalVoiceEvent = MutableSharedFlow<CommandParser.GlobalVoiceIntent>(extraBufferCapacity = 1)
    val globalVoiceEvent = _globalVoiceEvent.asSharedFlow()

    private val _localVoiceEvent = MutableSharedFlow<CommandParser.LocalVoiceIntent>(extraBufferCapacity = 1)
    val localVoiceEvent = _localVoiceEvent.asSharedFlow()

    val isVoiceAssistantActive = VoiceAssistantManager.isServiceActive
    val isWakeWordDetected = VoiceAssistantManager.isWakeWordDetected
    val voiceRmsAmplitude = VoiceAssistantManager.rmsAmplitude

    private val _activeTimers = MutableStateFlow<List<ActiveTimer>>(emptyList())
    val activeTimers: StateFlow<List<ActiveTimer>> = _activeTimers.asStateFlow()

    private val _maximizedTimerId = MutableStateFlow<String?>(null)
    val maximizedTimerId: StateFlow<String?> = _maximizedTimerId.asStateFlow()

    // [CRIT-01, CRIT-02 FIX] MasterKeyManager üzerinden üretilen Argon2id tabanlı AES-256 Master Key kullanılıyor.
    private val auditKey: ByteArray
        get() {
            val pwd = com.labmate.app.logic.MasterKeyManager.sessionPassword ?: "default_audit_pwd"
            return com.labmate.app.logic.MasterKeyManager.deriveKey(
                pwd, 
                "audit_salt_1234567890123".toByteArray().copyOf(16)
            )
        }

    private val _isPasswordRequired = MutableStateFlow(com.labmate.app.logic.MasterKeyManager.sessionPassword == null)
    val isPasswordRequired: StateFlow<Boolean> = _isPasswordRequired.asStateFlow()

    /** Kilit ekranı hata metni (null = hata yok). */
    private val _passwordError = MutableStateFlow<String?>(null)
    val passwordError: StateFlow<String?> = _passwordError.asStateFlow()

    private var failedUnlockAttempts = 0
    private var unlockCooldownUntilMs = 0L

    fun checkEncryptionRequirement(settingsManager: com.labmate.app.logic.preferences.SettingsManager) {
        if (!settingsManager.isEncryptionEnabled) {
            com.labmate.app.logic.MasterKeyManager.sessionPassword =
                com.labmate.app.logic.MasterKeyManager.UNENCRYPTED_SENTINEL
            _isPasswordRequired.value = false
            retryInitialization()
        }
    }

    /**
     * [HIGH-AUTH] Kilit ekranı parolayı **gerçekten** doğrular:
     *  - Parola, Argon2id özeti (salt'lı) şifreli tercihlerde saklanır ve
     *    sabit-zamanlı karşılaştırılır (masaüstü `master_password_hash` ile parite).
     *  - Kayıt yoksa ilk giriş parolayı kaydeder; kayıt varsa yalnızca eşleşen
     *    parola açılır (yanlış parola yeni kayıt açamaz → kilit devre dışı bırakılamaz).
     *  - Kodda görebilen sabitler (`biometric_unlocked`, `default_unencrypted_password`)
     *    asla parola olarak kabul edilmez.
     *  - Parola ile şifrelenmiş proje dosyası varsa ek olarak o dosyayı çözebilen
     *    parola kabul edilir (veri kanıtı); bu, yanlış parolanın ilk girişte kaydedilip
     *    kullanıcıyı kilitlermesini engeller.
     *  - Arka arkaya hatalı denemeler 30 sn bekleme ile sınırlandırılır (brute-force).
     */
    fun submitMasterPassword(password: String): Boolean {
        val app = getApplication<Application>()
        if (android.os.SystemClock.elapsedRealtime() < unlockCooldownUntilMs) {
            _passwordError.value = "Çok fazla hatalı deneme. Lütfen kısa bir süre bekleyin."
            return false
        }
        val unlocked = when {
            password.isEmpty() ||
                password == com.labmate.app.logic.MasterKeyManager.DEVICE_CREDENTIAL_SENTINEL ||
                password == com.labmate.app.logic.MasterKeyManager.UNENCRYPTED_SENTINEL -> false
            else -> unlockWith(app, password)
        }
        if (unlocked) {
            com.labmate.app.logic.MasterKeyManager.sessionPassword = password
            failedUnlockAttempts = 0
            unlockCooldownUntilMs = 0L
            _passwordError.value = null
            _isPasswordRequired.value = false
            retryInitialization()
        } else {
            registerFailedUnlock()
            _passwordError.value =
                if (android.os.SystemClock.elapsedRealtime() < unlockCooldownUntilMs) {
                    "Çok fazla hatalı deneme. Lütfen kısa bir süre bekleyin."
                } else {
                    val kalan = MAX_FAILED_UNLOCK_ATTEMPTS - failedUnlockAttempts
                    "Parola hatalı. Tekrar deneyin." +
                        if (kalan > 0) " (Kalan deneme: $kalan)" else ""
                }
        }
        return unlocked
    }

    /**
     * Biyometrik doğrulama başarılı → Keystore'dan çözülen gerçek parola ile açılır.
     * Sabit bir sentinel atanmaz; aksi halde şifreli projeler çözülemezdi.
     */
    fun unlockWithBiometricPassword(password: String?): Boolean {
        // Parmak izi Keystore anahtarını açtı; çözülen gerçek parola normal
        // doğrulamadan geçer. Eşleşmezse (parola değişmiş) kasa temizlenir.
        if (password.isNullOrEmpty()) {
            _passwordError.value = "Biyometrik kayıt okunamadı. Parolanızla giriş yapın."
            return false
        }
        val ok = submitMasterPassword(password)
        if (!ok) {
            com.labmate.app.logic.BiometricPasswordVault.clear(getApplication<Application>())
            _passwordError.value = "Kayıtlı parola artık geçerli değil. Parolanızla giriş yapıp biyometriyi yeniden etkinleştirin."
        }
        return ok
    }

    fun setPasswordError(message: String?) {
        _passwordError.value = message
    }

    private fun registerFailedUnlock() {
        failedUnlockAttempts++
        if (failedUnlockAttempts >= MAX_FAILED_UNLOCK_ATTEMPTS) {
            failedUnlockAttempts = 0
            unlockCooldownUntilMs = android.os.SystemClock.elapsedRealtime() + UNLOCK_COOLDOWN_MS
        }
    }

    /**
     * [MED-PATH] Proje JSON'undaki `path` alanı dışarıdan (Drive/İçe aktarma) 
     * manipüle edilebilir; silme işlemleri yalnızca uygulamanın kendi dosya
     * dizini içindeki hedeflerle sınırlıdır (dizin dışına silme engellenir).
     */
    private fun silinebilirDosya(path: String): java.io.File? {
        if (path.isBlank()) return null
        return try {
            val dosya = java.io.File(path)
            val kok = getApplication<Application>().filesDir.canonicalPath + java.io.File.separator
            if (dosya.canonicalPath.startsWith(kok)) dosya else null
        } catch (e: Exception) {
            null
        }
    }

    private fun unlockWith(app: Application, password: String): Boolean {
        val kayitli = com.labmate.app.logic.MasterKeyManager.verifyPassword(app, password)
        if (kayitli == true) return true

        // Parola ile şifrelenmiş proje dosyası varsa kanıt zorunludur.
        val adaylar = repository.passwordProtectedProjectFiles()
        if (adaylar.isNotEmpty()) {
            val kanit = adaylar.any { dosya ->
                try {
                    EncryptionManager.decryptWithPassword(dosya.readText(), password)
                    true
                } catch (e: Exception) {
                    false
                }
            }
            if (!kanit) return false
            // Kanıt başarılı → kayıt (varsa) bu parolaya hizalanır.
            com.labmate.app.logic.MasterKeyManager.enrollPassword(app, password)
            return true
        }

        // Şifreli veri kanıtı yok: parolanın koruduğu bir şey yok.
        return when (kayitli) {
            // Kayıt var ama parola eşleşmiyor → yeni kayıt açılamaz (bypass yok).
            false -> false
            // Kayıt yok (veya şifreli tercihler açılamadı) → ilk giriş parolayı kaydeder.
            else -> {
                com.labmate.app.logic.MasterKeyManager.enrollPassword(app, password)
                true
            }
        }
    }

    private val _appState = MutableStateFlow<AppState>(AppState.Loading)
    val appState: StateFlow<AppState> = _appState.asStateFlow()

    val isInitializing: StateFlow<Boolean> = _appState
        .map { it is AppState.Loading }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _showAddSetupDialog = MutableStateFlow(false)
    val showAddSetupDialog: StateFlow<Boolean> = _showAddSetupDialog.asStateFlow()

    fun setShowAddSetupDialog(show: Boolean) {
        _showAddSetupDialog.value = show
    }

    private val _setups = MutableStateFlow<List<ProjectFile>>(emptyList())
    val setups: StateFlow<List<ProjectFile>> = _setups.asStateFlow()

    private val _newlyCreatedSetup = MutableStateFlow<ProjectFile?>(null)
    val newlyCreatedSetup: StateFlow<ProjectFile?> = _newlyCreatedSetup.asStateFlow()
    
    fun clearNewlyCreatedSetup() {
        _newlyCreatedSetup.value = null
    }

    fun loadSetups(project: Project, experiment: Experiment) {
        val filtered = project.dosyalar.filter { 
            it.experimentSetupContainer != null && experiment.setupIds.contains(it.id) 
        }
        _setups.value = filtered
    }

    fun addSetupForExperiment(
        projectId: String,
        experimentId: String,
        setupName: String,
        selectedType: String,
        tubeCountText: String,
        initialPetriCount: Int = 1,
        defaultInoculationType: String = "STREAK",
        defaultMediaName: String = "LB Agar",
        defaultTempC: Double? = 37.0,
        defaultCondition: String = "Aerobik",
        defaultTargetHours: Int = 24,
        defaultSampleId: String? = null,
        location: String? = null,
        incubationConditions: String? = null,
        defaultErlenCapacityMl: Double? = null,
        defaultErlenInitialVolumeMl: Double? = null,
        defaultErlenRpm: Int = 180,
        defaultErlenOrganism: String = "",
        defaultErlenMediaInventoryId: String? = null
    ) {
        setShowAddSetupDialog(false)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val experiment = project.experiments.find { it.id == experimentId } ?: return@launch
                
                val extension = when (selectedType) {
                    "TUBERACK" -> ".tüp"
                    "BOTTLE" -> ".bottle"
                    "PETRI" -> ".petri"
                    "ERLEN" -> ".erlen"
                    else -> ".plate"
                }
                val finalName = if (setupName.endsWith(extension)) setupName else "$setupName$extension"
                val projectFilesDir = repository.getProjectFilesDirectory(project.id)
                val newFileOnDisk = java.io.File(projectFilesDir, finalName)
                val temizKonum = location?.trim()?.takeIf { it.isNotEmpty() }
                val temizInkubasyon = incubationConditions?.trim()?.takeIf { it.isNotEmpty() }

                val container = if (selectedType == "PETRI") {
                    val ornek = defaultSampleId?.let { sid -> project.samples.find { it.id == sid } }
                    val petris = com.labmate.app.logic.olusturBaslangicPetrileri(
                        adet = initialPetriCount.coerceAtLeast(1),
                        varsayilanEkimTipi = defaultInoculationType,
                        varsayilanBesiyeri = defaultMediaName,
                        varsayilanSicaklikC = defaultTempC,
                        varsayilanKosul = defaultCondition,
                        varsayilanHedefSaat = defaultTargetHours,
                        ornek = ornek
                    )
                    ExperimentSetupContainer(
                        setupType = "PETRI",
                        petris = java.util.concurrent.CopyOnWriteArrayList(petris),
                        location = temizKonum,
                        incubationConditions = temizInkubasyon
                    )
                } else if (selectedType == "ERLEN") {
                    val kapasite = defaultErlenCapacityMl?.takeIf { it > 0.0 }
                        ?: tubeCountText.toDoubleOrNull()?.takeIf { it > 0.0 }
                        ?: 500.0
                    val baslangicHacim = defaultErlenInitialVolumeMl?.takeIf { it >= 0.0 }?.coerceAtMost(kapasite)
                        ?: (kapasite * 0.2).coerceIn(10.0, kapasite)
                    val besiyeri = if (defaultMediaName.equals("LB Agar", ignoreCase = true) || defaultMediaName.isBlank()) {
                        "LB Broth"
                    } else {
                        defaultMediaName.trim()
                    }
                    val ilkErlen = ErlenKulturMantigi.varsayilanErlenOlustur(
                        kod = "E1",
                        kapasiteMl = kapasite,
                        baslangicHacimMl = baslangicHacim,
                        baslangicBesiyeri = besiyeri,
                        envanterId = defaultErlenMediaInventoryId,
                        sicaklikC = defaultTempC ?: 37.0,
                        rpm = defaultErlenRpm,
                        organizma = defaultErlenOrganism
                    )
                    ExperimentSetupContainer(
                        setupType = "ERLEN",
                        erlens = java.util.concurrent.CopyOnWriteArrayList(listOf(ilkErlen)),
                        location = temizKonum,
                        incubationConditions = temizInkubasyon
                    )
                } else if (selectedType == "TUBERACK") {
                    val count = tubeCountText.toIntOrNull() ?: 24
                    val tubesList = java.util.concurrent.CopyOnWriteArrayList((1..count).map { WellData("Tüp $it") })
                    ExperimentSetupContainer(
                        setupType = "TUBERACK",
                        tubes = tubesList,
                        location = temizKonum,
                        incubationConditions = temizInkubasyon
                    )
                } else if (selectedType == "BOTTLE") {
                    val volume = tubeCountText.toDoubleOrNull() ?: 1000.0
                    val wells = mapOf("BOTTLE_MAIN" to WellData("BOTTLE_MAIN"))
                    ExperimentSetupContainer(
                        setupType = "BOTTLE",
                        volumeMl = volume,
                        wells = wells,
                        location = temizKonum,
                        incubationConditions = temizInkubasyon
                    )
                } else {
                    val plateType = when (selectedType) {
                        "WELL_12" -> PlateType.WELL_12
                        "WELL_24" -> PlateType.WELL_24
                        "WELL_48" -> PlateType.WELL_48
                        else -> PlateType.WELL_96
                    }
                    ExperimentSetupContainer(
                        setupType = "MICROPLATE",
                        plateType = plateType,
                        wells = emptyMap(),
                        location = temizKonum,
                        incubationConditions = temizInkubasyon
                    )
                }

                val contentText = com.google.gson.Gson().toJson(container)
                if (repository.saveFileFromText(newFileOnDisk.absolutePath, contentText)) {
                    val newFile = ProjectFile(
                        id = System.currentTimeMillis().toString(),
                        name = finalName,
                        type = "file",
                        path = newFileOnDisk.absolutePath,
                        experimentSetupContainer = container
                    )
                    
                    // Immutable collection construction:
                    val updatedFiles = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar + newFile)
                    val updatedSetupIds = java.util.concurrent.CopyOnWriteArrayList(experiment.setupIds + newFile.id)
                    
                    val updatedExperiment = experiment.copy(setupIds = updatedSetupIds)
                    val updatedExpList = java.util.concurrent.CopyOnWriteArrayList(
                        project.experiments.map { if (it.id == experiment.id) updatedExperiment else it }
                    )

                    // Immutable state flow update:
                    withContext(Dispatchers.Main) {
                        _setups.value = _setups.value + newFile
                        _newlyCreatedSetup.value = newFile
                    }

                    val updatedProject = project.copy(
                        dosyalar = updatedFiles,
                        experiments = updatedExpList
                    )
                    
                    AuditLogger.logAction(getApplication(), updatedProject, auditKey, "DÜZENEK_EKLEME", newFile.name, "Yeni deney düzeneği eklendi.")
                    repository.saveProject(updatedProject)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Error adding setup: ${e.message}", e)
            }
        }
    }

    fun updateSetupMetadata(
        projectId: String,
        fileId: String,
        location: String?,
        incubationConditions: String?
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val ok = repository.setupMetaGuncelle(
                    projectId = projectId,
                    fileId = fileId,
                    location = location,
                    incubationConditions = incubationConditions
                )
                if (ok) {
                    val freshProject = repository.getProjectById(projectId)
                    if (freshProject != null) {
                        withContext(Dispatchers.Main) {
                            _setups.value = _setups.value.map { existing ->
                                if (existing.id == fileId) {
                                    freshProject.dosyalar.find { it.id == fileId } ?: existing
                                } else {
                                    existing
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) {
                    android.util.Log.e("LabMateViewModel", "Error updating setup metadata: ${e.message}", e)
                }
            }
        }
    }

    fun saveNotebookImage(context: android.content.Context, projectId: String, uri: android.net.Uri): String? {
        return repository.saveNotebookImageFromUri(context, projectId, uri)
    }

    fun deleteSetup(project: Project, experiment: Experiment, setupFile: ProjectFile) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val freshProject = repository.getProjectById(project.id) ?: project
                val freshExperiment = freshProject.experiments.find { it.id == experiment.id } ?: experiment

                // Remove from state
                withContext(Dispatchers.Main) {
                    _setups.value = _setups.value.filter { it.id != setupFile.id }
                }

                // Remove from experiment
                val updatedSetupIds = java.util.concurrent.CopyOnWriteArrayList(freshExperiment.setupIds.filter { it != setupFile.id })
                val updatedExperiment = freshExperiment.copy(setupIds = updatedSetupIds)
                val updatedExpList = java.util.concurrent.CopyOnWriteArrayList(
                    freshProject.experiments.map { if (it.id == freshExperiment.id) updatedExperiment else it }
                )

                // Remove from project files
                val updatedFiles = java.util.concurrent.CopyOnWriteArrayList(freshProject.dosyalar.filter { it.id != setupFile.id })

                val updatedProject = freshProject.copy(
                    dosyalar = updatedFiles,
                    experiments = updatedExpList
                )

                // Delete file from disk
                try {
                    val fileOnDisk = silinebilirDosya(setupFile.path)
                    if (fileOnDisk != null && fileOnDisk.exists()) {
                        fileOnDisk.delete()
                    }
                } catch (e: Exception) {
                    // Ignore file deletion errors
                }

                AuditLogger.logAction(getApplication(), updatedProject, auditKey, "DÜZENEK_SİLME", setupFile.name, "Deney düzeneği silindi.")
                repository.saveProject(updatedProject)

                tazeleSetups(project.id, experiment.id)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Error deleting setup: ${e.message}", e)
            }
        }
    }

    // ── Petri Düzenekleri ────────────────────────────────────────────

    /** Petri container'ını (dosya + container + petri listesi) bulur; PETRI olmayanda null. */
    private fun petriIcerigi(
        project: Project,
        setupFileId: String
    ): Triple<ProjectFile, ExperimentSetupContainer, List<PetriDish>>? {
        val file = project.dosyalar.find { it.id == setupFileId } ?: return null
        val container = file.experimentSetupContainer ?: return null
        if (container.setupType != "PETRI") return null
        return Triple(file, container, container.petris ?: java.util.concurrent.CopyOnWriteArrayList())
    }

    /** Copy-on-write petri listesi → yeni container. */
    private fun petriListesiYaz(container: ExperimentSetupContainer, petris: List<PetriDish>): ExperimentSetupContainer =
        container.copy(petris = java.util.concurrent.CopyOnWriteArrayList(petris))

    /** Petri yazımından sonra `_setups` listesini projeden tazeler (canlı UI). */
    private fun tazeleSetups(projectId: String, vararg experimentIds: String) {
        val project = repository.getProjectById(projectId) ?: return
        for (experimentId in experimentIds) {
            val experiment = project.experiments.find { it.id == experimentId } ?: continue
            val filtered = project.dosyalar.filter {
                it.experimentSetupContainer != null && experiment.setupIds.contains(it.id)
            }
            _setups.value = filtered
        }
    }

    /** Zon çapı → "16" / "16.5" (gereksiz ondalık sıfırları atlar). */
    private fun zonMetni(deger: Double): String {
        val tam = deger.toLong()
        return if (deger == tam.toDouble()) tam.toString() else deger.toString()
    }

    fun addPetriDishToSetup(projectId: String, experimentId: String, setupFileId: String, petri: PetriDish) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, petris) = petriIcerigi(project, setupFileId) ?: return@launch
                if (petris.any { it.id == petri.id }) return@launch
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_EKLEME",
                    auditTarget = petri.code,
                    auditDetails = "'${petri.code}' petri düzeneğe eklendi.",
                    dosyaGuncellemeleri = listOf(setupFileId to petriListesiYaz(container, petris + petri))
                )
                if (ok) tazeleSetups(projectId, experimentId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Petri eklenemedi: ${e.message}", e)
            }
        }
    }

    fun updatePetriDishInSetup(projectId: String, experimentId: String, setupFileId: String, updatedPetri: PetriDish) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, petris) = petriIcerigi(project, setupFileId) ?: return@launch
                if (petris.none { it.id == updatedPetri.id }) return@launch
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_GUNCELLEME",
                    auditTarget = updatedPetri.code,
                    auditDetails = "'${updatedPetri.code}' petri güncellendi.",
                    dosyaGuncellemeleri = listOf(
                        setupFileId to petriListesiYaz(container, petris.map { if (it.id == updatedPetri.id) updatedPetri else it })
                    )
                )
                if (ok) tazeleSetups(projectId, experimentId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Petri güncellenemedi: ${e.message}", e)
            }
        }
    }

    fun deletePetriDishFromSetup(projectId: String, experimentId: String, setupFileId: String, petriId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, petris) = petriIcerigi(project, setupFileId) ?: return@launch
                val silinen = petris.find { it.id == petriId } ?: return@launch
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_SILME",
                    auditTarget = silinen.code,
                    auditDetails = "'${silinen.code}' petri düzeneğden silindi.",
                    dosyaGuncellemeleri = listOf(
                        setupFileId to petriListesiYaz(container, petris.filterNot { it.id == petriId })
                    )
                )
                if (ok) tazeleSetups(projectId, experimentId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Petri silinemedi: ${e.message}", e)
            }
        }
    }

    fun startPetriIncubation(projectId: String, experimentId: String, setupFileId: String, petriId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, petris) = petriIcerigi(project, setupFileId) ?: return@launch
                val petri = petris.find { it.id == petriId } ?: return@launch
                if (petri.status == com.labmate.app.data.PetriIncubationStatus.INCUBATING) return@launch
                val now = System.currentTimeMillis()
                val guncel = petri.copy(
                    status = com.labmate.app.data.PetriIncubationStatus.INCUBATING,
                    incubationStartMillis = now,
                    incubationEndMillis = null,
                    targetNotificationSent = false,
                    // Duraklamadan devam birikmiş süreyi korur; diğer durumlarda sayaç sıfırlanır.
                    pausedElapsedMillis = if (petri.status == com.labmate.app.data.PetriIncubationStatus.PAUSED) {
                        petri.pausedElapsedMillis
                    } else 0L
                )
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_INKUBASYON_BASLAT",
                    auditTarget = petri.code,
                    auditDetails = "'${petri.code}' inkübasyonu başlatıldı.",
                    dosyaGuncellemeleri = listOf(
                        setupFileId to petriListesiYaz(container, petris.map { if (it.id == petriId) guncel else it })
                    )
                )
                if (ok) tazeleSetups(projectId, experimentId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "İnkübasyon başlatılamadı: ${e.message}", e)
            }
        }
    }

    fun startAllPetrisIncubation(projectId: String, experimentId: String, setupFileId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, petris) = petriIcerigi(project, setupFileId) ?: return@launch
                val now = System.currentTimeMillis()
                val baslatilan = petris.map { petri ->
                    if (petri.status == com.labmate.app.data.PetriIncubationStatus.INCUBATING) petri
                    else petri.copy(
                        status = com.labmate.app.data.PetriIncubationStatus.INCUBATING,
                        incubationStartMillis = now,
                        incubationEndMillis = null,
                        targetNotificationSent = false,
                        pausedElapsedMillis = if (petri.status == com.labmate.app.data.PetriIncubationStatus.PAUSED) {
                            petri.pausedElapsedMillis
                        } else 0L
                    )
                }
                if (baslatilan == petris) return@launch
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_INKUBASYON_TOPLU_BASLAT",
                    auditTarget = setupFileId,
                    auditDetails = "Düzeneğin tüm petrisi inkübasyona alındı.",
                    dosyaGuncellemeleri = listOf(setupFileId to petriListesiYaz(container, baslatilan))
                )
                if (ok) tazeleSetups(projectId, experimentId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Toplu inkübasyon başlatılamadı: ${e.message}", e)
            }
        }
    }

    fun pausePetriIncubation(projectId: String, experimentId: String, setupFileId: String, petriId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, petris) = petriIcerigi(project, setupFileId) ?: return@launch
                val petri = petris.find { it.id == petriId } ?: return@launch
                if (petri.status != com.labmate.app.data.PetriIncubationStatus.INCUBATING) return@launch
                val baslangic = petri.incubationStartMillis ?: return@launch
                val now = System.currentTimeMillis()
                val guncel = petri.copy(
                    status = com.labmate.app.data.PetriIncubationStatus.PAUSED,
                    pausedElapsedMillis = petri.pausedElapsedMillis + (now - baslangic).coerceAtLeast(0L),
                    incubationStartMillis = null
                )
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_INKUBASYON_DURDUR",
                    auditTarget = petri.code,
                    auditDetails = "'${petri.code}' inkübasyonu duraklatıldı.",
                    dosyaGuncellemeleri = listOf(
                        setupFileId to petriListesiYaz(container, petris.map { if (it.id == petriId) guncel else it })
                    )
                )
                if (ok) tazeleSetups(projectId, experimentId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "İnkübasyon duraklatılamadı: ${e.message}", e)
            }
        }
    }

    fun finishPetriIncubation(projectId: String, experimentId: String, setupFileId: String, petriId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, petris) = petriIcerigi(project, setupFileId) ?: return@launch
                val petri = petris.find { it.id == petriId } ?: return@launch
                if (petri.status != com.labmate.app.data.PetriIncubationStatus.INCUBATING &&
                    petri.status != com.labmate.app.data.PetriIncubationStatus.PAUSED
                ) return@launch
                val now = System.currentTimeMillis()
                val baslangic = petri.incubationStartMillis
                val gecen = if (baslangic != null) (now - baslangic).coerceAtLeast(0L) else 0L
                val guncel = petri.copy(
                    status = com.labmate.app.data.PetriIncubationStatus.COMPLETED,
                    incubationEndMillis = now,
                    incubationStartMillis = null,
                    pausedElapsedMillis = petri.pausedElapsedMillis + gecen
                )
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_INKUBASYON_BITIR",
                    auditTarget = petri.code,
                    auditDetails = "'${petri.code}' inkübasyonu tamamlandı.",
                    dosyaGuncellemeleri = listOf(
                        setupFileId to petriListesiYaz(container, petris.map { if (it.id == petriId) guncel else it })
                    )
                )
                if (ok) tazeleSetups(projectId, experimentId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "İnkübasyon bitirilemedi: ${e.message}", e)
            }
        }
    }

    /**
     * Zon çaplarını petriye yazar, her zon için `container.olcumler`'e [OlcumKaydi],
     * üretilen tam cümleler için deneyin `adimlar` ([DeneyAdimi]) listesine kayıt düşer
     * ve zonu olan kuyucuk/disklerde `loggedToNotebook = true` yapar.
     */
    fun recordPetriZonesToNotebook(
        projectId: String,
        experimentId: String,
        setupFileId: String,
        updatedPetri: PetriDish
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, petris) = petriIcerigi(project, setupFileId) ?: return@launch
                if (petris.none { it.id == updatedPetri.id }) return@launch
                val experiment = project.experiments.find { it.id == experimentId } ?: return@launch

                // 1) Zonu olan kuyucuk/diskler defter kaydına işaretlenir.
                val isaretliPetri = updatedPetri.copy(
                    agarWells = java.util.concurrent.CopyOnWriteArrayList(
                        updatedPetri.agarWells.map { well ->
                            if (well.zoneDiameterMm != null) well.copy(loggedToNotebook = true) else well
                        }
                    ),
                    antibioticDiscs = java.util.concurrent.CopyOnWriteArrayList(
                        updatedPetri.antibioticDiscs.map { disc ->
                            if (disc.zoneDiameterMm != null) disc.copy(loggedToNotebook = true) else disc
                        }
                    )
                )

                // 2) Saf cümle üretimi (Petri zon defter kayıtları).
                val cumleler = com.labmate.app.logic.AdimYazimMantik.uretPetriZonDefterKayitlari(isaretliPetri)

                // 3) Her zon için düzeneğe ölçüm kaydı.
                val tarih = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                val yeniOlcumler = mutableListOf<com.labmate.app.data.OlcumKaydi>()
                isaretliPetri.antibioticDiscs.forEach { disc ->
                    val zon = disc.zoneDiameterMm ?: return@forEach
                    val ad = disc.antibioticName.trim().ifBlank { disc.discCode }
                    yeniOlcumler.add(
                        com.labmate.app.data.OlcumKaydi(
                            hedef = "Petri ${isaretliPetri.code}/${disc.discCode}",
                            ad = "Zon Çapı ($ad)",
                            deger = zonMetni(zon),
                            birim = "mm",
                            tarih = tarih
                        )
                    )
                }
                isaretliPetri.agarWells.forEach { well ->
                    val zon = well.zoneDiameterMm ?: return@forEach
                    val ad = well.substanceName.trim().ifBlank { well.wellCode }
                    yeniOlcumler.add(
                        com.labmate.app.data.OlcumKaydi(
                            hedef = "Petri ${isaretliPetri.code}/${well.wellCode}",
                            ad = "Zon Çapı ($ad)",
                            deger = zonMetni(zon),
                            birim = "mm",
                            tarih = tarih
                        )
                    )
                }

                // 4) Deney defteri adımları.
                val yeniAdimlar = cumleler.map { metin ->
                    com.labmate.app.data.DeneyAdimi(
                        metin = metin,
                        kaynak = com.labmate.app.data.DeneyAdimKaynagi.PETRI_ZON,
                        setupFileId = setupFileId,
                        petriId = isaretliPetri.id
                    )
                }

                val guncelContainer = container.copy(
                    petris = java.util.concurrent.CopyOnWriteArrayList(
                        petris.map { if (it.id == isaretliPetri.id) isaretliPetri else it }
                    ),
                    olcumler = java.util.concurrent.CopyOnWriteArrayList(
                        (container.olcumler ?: emptyList<com.labmate.app.data.OlcumKaydi>()) + yeniOlcumler
                    )
                )

                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_ZON_DEFTER_KAYDI",
                    auditTarget = isaretliPetri.code,
                    auditDetails = "'${isaretliPetri.code}' için ${yeniOlcumler.size} zon ölçümü ve ${yeniAdimlar.size} defter kaydı eklendi.",
                    dosyaGuncellemeleri = listOf(setupFileId to guncelContainer),
                    projeDegistir = { p ->
                        p.copy(
                            experiments = java.util.concurrent.CopyOnWriteArrayList(
                                p.experiments.map { e ->
                                    if (e.id != experiment.id) e
                                    else e.copy(
                                        adimlar = java.util.concurrent.CopyOnWriteArrayList(e.adimlar + yeniAdimlar)
                                    )
                                }
                            )
                        )
                    }
                )
                if (ok) tazeleSetups(projectId, experimentId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Zon kaydı yazılamadı: ${e.message}", e)
            }
        }
    }

    /**
     * Pasaj alma: aynı düzeneğe, mevcut başka bir Petri düzeneğine ya da
     * `targetSetupFileId == null` ise yeni bir `.petri` düzeneğine petri üretir.
     * Kaynak `childRefs` ↔ yeni petri `parentRef` çift yönlü bağlanır, hedef deneyin
     * `setupIds`'ine dosya eklenir ve deney defterine pasaj adımı düşer.
     */
    fun passageFromPetri(
        projectId: String,
        sourceExperimentId: String,
        sourceSetupFileId: String,
        sourcePetriId: String,
        targetExperimentId: String,
        targetSetupFileId: String?,
        newSetupName: String?,
        newInoculationType: String,
        newMediaName: String,
        newTempC: Double?,
        newCondition: String,
        newTargetHours: Int,
        newLabel: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (sourceFile, sourceContainer, sourcePetris) =
                    petriIcerigi(project, sourceSetupFileId) ?: return@launch
                val kaynak = sourcePetris.find { it.id == sourcePetriId } ?: return@launch
                val sourceExp = project.experiments.find { it.id == sourceExperimentId }
                val targetExp = project.experiments.find { it.id == targetExperimentId }

                // Hedef: mevcut PETRI dosyası ya da yeni `.petri` dosyası.
                var yeniDosya: ProjectFile? = null
                val hedef: Triple<ProjectFile, ExperimentSetupContainer, List<PetriDish>> =
                    if (targetSetupFileId != null) {
                        val f = project.dosyalar.find { it.id == targetSetupFileId } ?: return@launch
                        val c = f.experimentSetupContainer ?: return@launch
                        if (c.setupType != "PETRI") return@launch
                        Triple(f, c, c.petris ?: emptyList())
                    } else {
                        val tabanAd = newSetupName?.trim()?.takeIf { it.isNotEmpty() }
                            ?: "${kaynak.code} Pasajı"
                        val finalName = if (tabanAd.endsWith(".petri")) tabanAd else "$tabanAd.petri"
                        val projectFilesDir = repository.getProjectFilesDirectory(project.id)
                        val newFileOnDisk = java.io.File(projectFilesDir, finalName)
                        val bosContainer = ExperimentSetupContainer(
                            setupType = "PETRI",
                            petris = java.util.concurrent.CopyOnWriteArrayList()
                        )
                        val dosya = ProjectFile(
                            id = java.util.UUID.randomUUID().toString(),
                            name = finalName,
                            type = "file",
                            path = newFileOnDisk.absolutePath,
                            experimentSetupContainer = bosContainer
                        )
                        yeniDosya = dosya
                        Triple(dosya, bosContainer, emptyList())
                    }
                val (targetFile, targetContainer, targetPetris) = hedef

                val kaynakBaglam = com.labmate.app.logic.PetriBaglam(
                    setupFileId = sourceSetupFileId,
                    setupName = sourceFile.name,
                    experimentId = sourceExperimentId,
                    experimentTitle = sourceExp?.ad ?: ""
                )
                val hedefBaglam = com.labmate.app.logic.PetriBaglam(
                    setupFileId = targetFile.id,
                    setupName = targetFile.name,
                    experimentId = targetExperimentId,
                    experimentTitle = targetExp?.ad ?: sourceExp?.ad ?: ""
                )

                val plan = com.labmate.app.logic.hazirlaPetriPasaj(
                    kaynak = kaynak,
                    hedefBaglam = hedefBaglam,
                    yeniKod = com.labmate.app.logic.sonrakiPetriKodu(targetPetris),
                    yeniEkimTipi = newInoculationType,
                    yeniBesiyeri = newMediaName,
                    yeniSicaklikC = newTempC,
                    yeniKosul = newCondition,
                    yeniHedefSaat = newTargetHours,
                    yeniEtiket = newLabel,
                    kaynakBaglam = kaynakBaglam
                )

                val ayniDosya = targetFile.id == sourceSetupFileId
                val dosyaGuncellemeleri = if (ayniDosya) {
                    listOf(
                        sourceSetupFileId to petriListesiYaz(
                            sourceContainer,
                            sourcePetris.map { if (it.id == kaynak.id) plan.guncelKaynak else it } + plan.yeniPetri
                        )
                    )
                } else {
                    listOf(
                        sourceSetupFileId to petriListesiYaz(
                            sourceContainer,
                            sourcePetris.map { if (it.id == kaynak.id) plan.guncelKaynak else it }
                        ),
                        targetFile.id to petriListesiYaz(targetContainer, targetPetris + plan.yeniPetri)
                    )
                }

                val adim = com.labmate.app.data.DeneyAdimi(
                    metin = plan.adimMetni,
                    kaynak = com.labmate.app.data.DeneyAdimKaynagi.PETRI_PASAJ,
                    setupFileId = targetFile.id,
                    petriId = plan.yeniPetri.id
                )

                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_PASAJ",
                    auditTarget = "${kaynak.code} → ${plan.yeniPetri.code}",
                    auditDetails = plan.adimMetni,
                    dosyaGuncellemeleri = dosyaGuncellemeleri,
                    projeDegistir = { p ->
                        var yeniProje = p
                        yeniDosya?.let { dosya ->
                            yeniProje = yeniProje.copy(
                                dosyalar = java.util.concurrent.CopyOnWriteArrayList(yeniProje.dosyalar + dosya)
                            )
                        }
                        yeniProje.copy(
                            experiments = java.util.concurrent.CopyOnWriteArrayList(
                                yeniProje.experiments.map { e ->
                                    var guncel = e
                                    if (e.id == targetExperimentId && !e.setupIds.contains(targetFile.id)) {
                                        guncel = guncel.copy(
                                            setupIds = java.util.concurrent.CopyOnWriteArrayList(guncel.setupIds + targetFile.id)
                                        )
                                    }
                                    // Pasaj adımı: kaynak ve hedef deney defterine (aynıysa tek kayıt).
                                    val adimGerekli = e.id == sourceExperimentId || e.id == targetExperimentId
                                    if (adimGerekli && guncel.adimlar.none { it.id == adim.id }) {
                                        guncel = guncel.copy(
                                            adimlar = java.util.concurrent.CopyOnWriteArrayList(guncel.adimlar + adim)
                                        )
                                    }
                                    guncel
                                }
                            )
                        )
                    }
                )
                if (ok) {
                    if (yeniDosya != null) {
                        withContext(Dispatchers.Main) { _newlyCreatedSetup.value = yeniDosya }
                    }
                    tazeleSetups(projectId, sourceExperimentId, targetExperimentId)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Pasaj alınamadı: ${e.message}", e)
            }
        }
    }

    /**
     * Petriden cryo stok üretir: `Project.samples` içine yeni cryo [com.labmate.app.data.SampleMaster],
     * kaynak petrin `cryoSampleIds` ve deneyin `sampleIds` listelerine bağlanır;
     * deney defterine cryo adımı düşer.
     */
    fun createCryoStockFromPetri(
        projectId: String,
        experimentId: String,
        setupFileId: String,
        petriId: String,
        sampleCode: String,
        description: String,
        cryoprotectant: String,
        vialCount: Int,
        storageEnvironment: String,
        location: String,
        notes: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (file, container, petris) = petriIcerigi(project, setupFileId) ?: return@launch
                val petri = petris.find { it.id == petriId } ?: return@launch
                val experiment = project.experiments.find { it.id == experimentId } ?: return@launch

                val baglam = com.labmate.app.logic.PetriBaglam(
                    setupFileId = setupFileId,
                    setupName = file.name,
                    experimentId = experimentId,
                    experimentTitle = experiment.ad
                )
                val plan = com.labmate.app.logic.olusturPetriCryoSample(
                    petri = petri,
                    sampleCode = sampleCode,
                    description = description,
                    cryoprotectant = cryoprotectant,
                    vialCount = vialCount,
                    storageEnvironment = storageEnvironment,
                    location = location,
                    notes = notes,
                    baglam = baglam
                )

                val guncelPetri = petri.copy(
                    cryoSampleIds = java.util.concurrent.CopyOnWriteArrayList(petri.cryoSampleIds)
                        .apply { if (!contains(plan.sample.id)) add(plan.sample.id) }
                )
                val adim = com.labmate.app.data.DeneyAdimi(
                    metin = plan.adimMetni,
                    kaynak = com.labmate.app.data.DeneyAdimKaynagi.PETRI_CRYO,
                    setupFileId = setupFileId,
                    petriId = petri.id
                )

                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "PETRI_CRYO_STOK",
                    auditTarget = plan.sample.sampleCode,
                    auditDetails = "'${petri.code}' petrisinden cryo stok üretildi (${plan.sample.sampleCode}, $vialCount vial).",
                    dosyaGuncellemeleri = listOf(
                        setupFileId to petriListesiYaz(container, petris.map { if (it.id == petriId) guncelPetri else it })
                    ),
                    projeDegistir = { p ->
                        p.copy(
                            samples = java.util.concurrent.CopyOnWriteArrayList(p.samples + plan.sample),
                            experiments = java.util.concurrent.CopyOnWriteArrayList(
                                p.experiments.map { e ->
                                    if (e.id != experimentId) e
                                    else e.copy(
                                        sampleIds = java.util.concurrent.CopyOnWriteArrayList(
                                            if (e.sampleIds.contains(plan.sample.id)) e.sampleIds
                                            else e.sampleIds + plan.sample.id
                                        ),
                                        adimlar = java.util.concurrent.CopyOnWriteArrayList(e.adimlar + adim)
                                    )
                                }
                            )
                        )
                    }
                )
                if (ok) tazeleSetups(projectId, experimentId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Cryo stok oluşturulamadı: ${e.message}", e)
            }
        }
    }

    // ── Sıvı Besiyeri Erlen Düzenekleri ──────────────────────────────

    /** Erlen container'ını (dosya + container + erlen listesi) bulur; ERLEN olmayanda null. */
    private fun erlenIcerigi(
        project: Project,
        fileId: String
    ): Triple<ProjectFile, ExperimentSetupContainer, List<ErlenFlask>>? {
        val file = project.dosyalar.find { it.id == fileId } ?: return null
        val container = file.experimentSetupContainer ?: return null
        if (container.setupType != "ERLEN") return null
        return Triple(file, container, container.erlens ?: java.util.concurrent.CopyOnWriteArrayList())
    }

    /** Copy-on-write erlen listesi → yeni container. */
    private fun erlenListesiYaz(container: ExperimentSetupContainer, erlens: List<ErlenFlask>): ExperimentSetupContainer =
        container.copy(erlens = java.util.concurrent.CopyOnWriteArrayList(erlens))

    /** Erlen yazımından sonra ilgili deneylerin `_setups` listesini projeden tazeler. */
    private fun tazeleErlenSetups(projectId: String, fileId: String) {
        val project = repository.getProjectById(projectId) ?: return
        val bagliDeneyIds = project.experiments
            .filter { it.setupIds.contains(fileId) }
            .map { it.id }
        if (bagliDeneyIds.isNotEmpty()) {
            tazeleSetups(projectId, *bagliDeneyIds.toTypedArray())
        } else {
            val guncelDosya = project.dosyalar.find { it.id == fileId } ?: return
            _setups.value = _setups.value.map { if (it.id == fileId) guncelDosya else it }
        }
    }

    /** Setup dosyasına bağlı deneylerin `adimlar` listesine [DeneyAdimi] ekler. */
    private fun erlenDeneyAdimiEkle(project: Project, fileId: String, adim: DeneyAdimi): Project =
        project.copy(
            experiments = java.util.concurrent.CopyOnWriteArrayList(
                project.experiments.map { e ->
                    if (!e.setupIds.contains(fileId)) e
                    else e.copy(adimlar = java.util.concurrent.CopyOnWriteArrayList(e.adimlar + adim))
                }
            )
        )

    fun addErlenFlask(projectId: String, fileId: String, flask: ErlenFlask) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, erlens) = erlenIcerigi(project, fileId) ?: return@launch
                if (erlens.any { it.id == flask.id }) return@launch
                val atanmisFlask = if (flask.code.isBlank()) {
                    flask.copy(code = ErlenKulturMantigi.sonrakiErlenKodu(erlens))
                } else {
                    flask
                }
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "ERLEN_EKLEME",
                    auditTarget = atanmisFlask.code,
                    auditDetails = "'${atanmisFlask.code}' (${atanmisFlask.capacityMl.toInt()} mL) erlen düzeneğe eklendi.",
                    dosyaGuncellemeleri = listOf(fileId to erlenListesiYaz(container, erlens + atanmisFlask))
                )
                if (ok) tazeleErlenSetups(projectId, fileId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Erlen eklenemedi: ${e.message}", e)
            }
        }
    }

    fun updateErlenFlask(projectId: String, fileId: String, flask: ErlenFlask) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, erlens) = erlenIcerigi(project, fileId) ?: return@launch
                if (erlens.none { it.id == flask.id }) return@launch
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "ERLEN_GUNCELLEME",
                    auditTarget = flask.code,
                    auditDetails = "'${flask.code}' erlen parametreleri güncellendi (${flask.capacityMl.toInt()} mL, ${flask.temperatureC}°C, ${flask.shakingRpm} RPM).",
                    dosyaGuncellemeleri = listOf(
                        fileId to erlenListesiYaz(container, erlens.map { if (it.id == flask.id) flask else it })
                    )
                )
                if (ok) tazeleErlenSetups(projectId, fileId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Erlen güncellenemedi: ${e.message}", e)
            }
        }
    }

    fun deleteErlenFlask(projectId: String, fileId: String, flaskId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, erlens) = erlenIcerigi(project, fileId) ?: return@launch
                val silinen = erlens.find { it.id == flaskId } ?: return@launch
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "ERLEN_SILME",
                    auditTarget = silinen.code,
                    auditDetails = "'${silinen.code}' erlen düzeneğden silindi.",
                    dosyaGuncellemeleri = listOf(
                        fileId to erlenListesiYaz(container, erlens.filterNot { it.id == flaskId })
                    )
                )
                if (ok) tazeleErlenSetups(projectId, fileId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Erlen silinemedi: ${e.message}", e)
            }
        }
    }

    fun withdrawAndReplenishErlen(
        projectId: String,
        fileId: String,
        flaskId: String,
        withdrawMl: Double,
        purpose: String = "",
        autoReplenish: Boolean = false,
        mediaName: String? = null,
        colorHex: String? = null,
        inventoryId: String? = null,
        addEstPop: Boolean = true,
        elapsedHours: Double? = null,
        note: String = ""
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, erlens) = erlenIcerigi(project, fileId) ?: return@launch
                val flask = erlens.find { it.id == flaskId } ?: return@launch
                val sonuc = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
                    flask = flask,
                    withdrawMl = withdrawMl,
                    purpose = purpose,
                    autoReplenish = autoReplenish,
                    replenishMediaName = mediaName,
                    replenishColorHex = colorHex,
                    replenishInventoryId = inventoryId,
                    addEstimatedPopulation = addEstPop,
                    elapsedHours = elapsedHours,
                    note = note
                )
                if (!sonuc.basarili) {
                    if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.w("LabMateViewModel", "Erlen çekim geçersiz: ${sonuc.hataMesaji}")
                    return@launch
                }
                val adim = DeneyAdimi(
                    metin = sonuc.adimMetni,
                    kaynak = DeneyAdimKaynagi.ERLEN_CEKIM,
                    setupFileId = fileId,
                    erlenId = flask.id
                )
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = if (autoReplenish) "ERLEN_CEKIM_TAMAMLA" else "ERLEN_CEKIM",
                    auditTarget = flask.code,
                    auditDetails = sonuc.adimMetni,
                    dosyaGuncellemeleri = listOf(
                        fileId to erlenListesiYaz(container, erlens.map { if (it.id == flaskId) sonuc.guncelErlen else it })
                    ),
                    projeDegistir = { p -> erlenDeneyAdimiEkle(p, fileId, adim) }
                )
                if (ok) tazeleErlenSetups(projectId, fileId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Erlen çekim işlenemedi: ${e.message}", e)
            }
        }
    }

    fun addOrTopUpErlenMedia(
        projectId: String,
        fileId: String,
        flaskId: String,
        mediaName: String,
        colorHex: String? = null,
        inventoryId: String? = null,
        amountOrTargetMl: Double,
        isTopUp: Boolean = false,
        addEstPop: Boolean = true,
        elapsedHours: Double? = null,
        note: String = ""
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, erlens) = erlenIcerigi(project, fileId) ?: return@launch
                val flask = erlens.find { it.id == flaskId } ?: return@launch
                val sonuc = ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(
                    flask = flask,
                    mediaName = mediaName,
                    colorHex = colorHex,
                    inventoryId = inventoryId,
                    amountOrTargetMl = amountOrTargetMl,
                    isTopUp = isTopUp,
                    addEstimatedPopulation = addEstPop,
                    elapsedHours = elapsedHours,
                    note = note
                )
                if (!sonuc.basarili) {
                    if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.w("LabMateViewModel", "Erlen besiyeri işlemi geçersiz: ${sonuc.hataMesaji}")
                    return@launch
                }
                val adim = DeneyAdimi(
                    metin = sonuc.adimMetni,
                    kaynak = DeneyAdimKaynagi.ERLEN_BESIYERI,
                    setupFileId = fileId,
                    erlenId = flask.id
                )
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = if (isTopUp) "ERLEN_HEDEF_TAMAMLA" else "ERLEN_BESIYERI_EKLE",
                    auditTarget = flask.code,
                    auditDetails = sonuc.adimMetni,
                    dosyaGuncellemeleri = listOf(
                        fileId to erlenListesiYaz(container, erlens.map { if (it.id == flaskId) sonuc.guncelErlen else it })
                    ),
                    projeDegistir = { p -> erlenDeneyAdimiEkle(p, fileId, adim) }
                )
                if (ok) tazeleErlenSetups(projectId, fileId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Erlen besiyeri eklenemedi: ${e.message}", e)
            }
        }
    }

    fun saveErlenPopulation(
        projectId: String,
        fileId: String,
        flaskId: String,
        record: ErlenPopulationRecord,
        isUpdate: Boolean = false
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, erlens) = erlenIcerigi(project, fileId) ?: return@launch
                val flask = erlens.find { it.id == flaskId } ?: return@launch
                val normalized = ErlenKulturMantigi.normalizeToCfuMl(
                    format = record.format,
                    rawValue = record.rawValue,
                    mantissa = record.mantissa,
                    exponent = record.exponent,
                    odToCfuFactor = flask.odToCfuFactor
                )
                val hazirKayit = record.copy(
                    normalizedCfuMl = normalized,
                    isEdited = if (isUpdate) true else record.isEdited,
                    isEstimated = if (isUpdate) false else record.isEstimated
                )
                val yeniPopList = if (isUpdate) {
                    if (flask.populationHistory.none { it.id == hazirKayit.id }) return@launch
                    flask.populationHistory.map { if (it.id == hazirKayit.id) hazirKayit else it }
                } else {
                    if (flask.populationHistory.any { it.id == hazirKayit.id }) return@launch
                    flask.populationHistory + hazirKayit
                }
                val guncelFlask = flask.copy(
                    populationHistory = java.util.concurrent.CopyOnWriteArrayList(yeniPopList)
                )
                val degerMetni = ErlenKulturMantigi.formatPopDegeri(hazirKayit)
                val adimMetni = "Erlen ${flask.code}: Popülasyon ${if (isUpdate) "güncellendi" else "kaydedildi"} — $degerMetni (t=${zonMetni(hazirKayit.elapsedHours)} sa)."
                val adim = DeneyAdimi(
                    metin = adimMetni,
                    kaynak = DeneyAdimKaynagi.ERLEN_POPULASYON,
                    setupFileId = fileId,
                    erlenId = flask.id
                )
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = if (isUpdate) "ERLEN_POPULASYON_GUNCELLE" else "ERLEN_POPULASYON_EKLE",
                    auditTarget = flask.code,
                    auditDetails = adimMetni,
                    dosyaGuncellemeleri = listOf(
                        fileId to erlenListesiYaz(container, erlens.map { if (it.id == flaskId) guncelFlask else it })
                    ),
                    projeDegistir = { p -> erlenDeneyAdimiEkle(p, fileId, adim) }
                )
                if (ok) tazeleErlenSetups(projectId, fileId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Erlen popülasyon kaydedilemedi: ${e.message}", e)
            }
        }
    }

    fun deleteErlenPopulation(
        projectId: String,
        fileId: String,
        flaskId: String,
        recordId: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val (_, container, erlens) = erlenIcerigi(project, fileId) ?: return@launch
                val flask = erlens.find { it.id == flaskId } ?: return@launch
                val silinen = flask.populationHistory.find { it.id == recordId } ?: return@launch
                val guncelFlask = flask.copy(
                    populationHistory = java.util.concurrent.CopyOnWriteArrayList(
                        flask.populationHistory.filterNot { it.id == recordId }
                    )
                )
                val ok = repository.duzenekVeProjeYaz(
                    projectId = projectId,
                    auditAction = "ERLEN_POPULASYON_SIL",
                    auditTarget = flask.code,
                    auditDetails = "'${flask.code}' popülasyon kaydı (${ErlenKulturMantigi.formatPopDegeri(silinen)}) silindi.",
                    dosyaGuncellemeleri = listOf(
                        fileId to erlenListesiYaz(container, erlens.map { if (it.id == flaskId) guncelFlask else it })
                    )
                )
                if (ok) tazeleErlenSetups(projectId, fileId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Erlen popülasyon silinemedi: ${e.message}", e)
            }
        }
    }

    // ── LabState Management ──────────────────────────────────────────
    private val _labState = MutableStateFlow(LabState())
    val labState: StateFlow<LabState> = _labState.asStateFlow()

    fun onWellSelected(wellId: String, isSelected: Boolean) {
        val currentState = _labState.value
        val newSelectedWells = if (isSelected) {
            if (currentState.selectionMode == SelectionMode.SINGLE) setOf(wellId) else currentState.selectedWells + wellId
        } else {
            currentState.selectedWells - wellId
        }
        
        // Auto-mapping: update selected tubes based on well selection
        val newSelectedTubes = newSelectedWells.map { id ->
            wellIdToTubeIndex(id, currentState.wellPlateFormat)
        }.toSet()

        _labState.value = currentState.copy(
            selectedWells = newSelectedWells,
            selectedTubes = newSelectedTubes
        )
    }

    fun onWellSelectionChanged(wells: Set<String>) {
        val currentState = _labState.value
        val newSelectedTubes = wells.map { id ->
            wellIdToTubeIndex(id, currentState.wellPlateFormat)
        }.toSet()
        
        _labState.value = currentState.copy(
            selectedWells = wells,
            selectedTubes = newSelectedTubes
        )
    }

    fun onTubeSelected(tubeIndex: Int) {
        val currentState = _labState.value
        val newTubes = if (currentState.selectedTubes.contains(tubeIndex)) {
            currentState.selectedTubes - tubeIndex
        } else {
            currentState.selectedTubes + tubeIndex
        }
        _labState.value = currentState.copy(selectedTubes = newTubes)
    }

    fun onTubeColorChanged(tubeIndex: Int, color: TubeColor) {
        val currentState = _labState.value
        val newColors = currentState.tubeColors.toMutableMap().apply {
            put(tubeIndex, color)
        }
        _labState.value = currentState.copy(tubeColors = newColors)
    }

    // Faz 23: Şişe girişi artık kalıcı — repository.addWellEntry(wellName="BOTTLE_MAIN")
    // üzerinden container.wells["BOTTLE_MAIN"].entries'e yazılır ve auditlenir.
    fun addEntryToBottle(
        projectId: String,
        fileId: String,
        substanceName: String,
        amount: Double,
        unit: String,
        typeName: String = "Sıvı"
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val substanceType = when (typeName) {
                    "Biyolojik" -> com.labmate.app.data.SubstanceType.BIOLOGICAL
                    "Katı" -> com.labmate.app.data.SubstanceType.SOLID
                    else -> com.labmate.app.data.SubstanceType.LIQUID
                }
                val entry = com.labmate.app.data.WellEntry(
                    type = com.labmate.app.data.WellEntryType.MEASUREMENT,
                    substanceName = substanceName,
                    amount = amount,
                    unit = unit,
                    substanceType = substanceType
                )
                if (repository.addWellEntry(projectId, fileId, "BOTTLE_MAIN", entry)) {
                    tazeleLabState(projectId, fileId)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Şişe girişi eklenemedi: ${e.message}", e)
            }
        }
    }

    /** Faz 23 — container'ı diske yazar, ardından LabState'i container'dan tazeler (canlı güncelleme). */
    private suspend fun tazeleLabState(projectId: String, fileId: String) {
        val project = repository.getProjectById(projectId) ?: return
        val file = project.dosyalar.find { it.id == fileId } ?: return
        val container = file.experimentSetupContainer ?: return
        withContext(Dispatchers.Main) { loadLabState(container) }
    }

    /** Faz 23 — Tüp/şişe yeniden adlandırma (MICROPLATE kuyu kimlikleri değiştirilemez). */
    fun renameSetupWell(projectId: String, fileId: String, oldName: String, newName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (repository.renameSetupWell(projectId, fileId, oldName, newName)) {
                    tazeleLabState(projectId, fileId)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Yeniden adlandırma başarısız: ${e.message}", e)
            }
        }
    }

    /**
     * Madde 11 — plaka etiket yazımı (kuyu adı / satır adı / sütun adı).
     * Yazım repository.setupEtiketYaz (kalıcı + audit), ardından [tazeleLabState]
     * ile LabState.satirlar/sütunlar/kuyu adları anında tazelenir.
     */
    fun setupEtiketYaz(
        projectId: String,
        fileId: String,
        tur: com.labmate.app.data.SetupEtiketTuru,
        anahtar: String,
        deger: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (repository.setupEtiketYaz(projectId, fileId, tur, anahtar, deger)) {
                    tazeleLabState(projectId, fileId)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Etiket yazılamadı: ${e.message}", e)
            }
        }
    }

    /** Faz 23 — Kuyu/tüp girişi silme ([wellName]: kuyu adı / tüp adı; şişe: "BOTTLE_MAIN"). */
    fun deleteWellEntry(projectId: String, fileId: String, wellName: String, entryId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (repository.deleteWellEntry(projectId, fileId, wellName, entryId)) {
                    tazeleLabState(projectId, fileId)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Giriş silinemedi: ${e.message}", e)
            }
        }
    }

    /** Faz 23 — Kuyu/tüp girişi güncelleme (ad/miktar/birim). */
    fun updateWellEntry(
        projectId: String,
        fileId: String,
        wellName: String,
        entryId: String,
        yeniAd: String,
        yeniMiktar: Double,
        yeniBirim: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (repository.updateWellEntry(projectId, fileId, wellName, entryId, yeniAd, yeniMiktar, yeniBirim)) {
                    tazeleLabState(projectId, fileId)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Giriş güncellenemedi: ${e.message}", e)
            }
        }
    }

    /** Faz 23 — Şişe girişi silme (kısayol; kimlik her zaman wells["BOTTLE_MAIN"]). */
    fun deleteBottleEntry(projectId: String, fileId: String, entryId: String) {
        deleteWellEntry(projectId, fileId, _labState.value.bottleWellName, entryId)
    }

    /**
     * Faz 23 — Kuyucuk girişi yalnızca ad güncelleme (UI katmanında [com.labmate.app.data.Substance]
     * üzerinden gelir; miktar/birim mevcut WellEntry'den korunur).
     */
    fun updateWellEntryFromUi(projectId: String, fileId: String, wellName: String, entryId: String, yeniAd: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val file = project.dosyalar.find { it.id == fileId } ?: return@launch
                val container = file.experimentSetupContainer ?: return@launch
                val target = if (container.setupType == "TUBERACK") {
                    container.tubes?.find { it.name == wellName }
                } else {
                    container.wells?.get(wellName)
                } ?: return@launch
                val entry = target.entries.find { it.id == entryId } ?: return@launch
                if (repository.updateWellEntry(projectId, fileId, wellName, entryId, yeniAd, entry.amount, entry.unit)) {
                    tazeleLabState(projectId, fileId)
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Giriş güncellenemedi: ${e.message}", e)
            }
        }
    }

    /**
     * Faz 26 — Otonom yürütücü adımını seçili tüpe/şişeye kalıcı yazar.
     *
     * Adım → entry eşlemesi [com.labmate.app.logic.AdimYazimMantik.adimEntryUret] ile
     * saf katmanda yapılır; yazım repository.addWellEntry (saveProject + audit) üzerinden
     * yürür, ardından [tazeleLabState] LabState'i container'dan tazeler → TubeRackViewer /
     * LabGlassware doluluğu canlı güncellenir.
     *
     * suspend: yürütücü coroutine'i sonucu bekler; başarısızsa (null plan / repo false /
     * istisna) `false` döner ve adım ilerletilmez — kullanıcı tekrar deneyebilir.
     */
    suspend fun adimGirisiYaz(
        projectId: String,
        fileId: String,
        step: ProcedureStep,
        hedefKimlik: String?,
        olcumDeger: String? = null,
        olcumBirim: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val plan = com.labmate.app.logic.AdimYazimMantik.adimEntryUret(
                step = step,
                hedefKimlik = hedefKimlik,
                olcumDeger = olcumDeger,
                olcumBirim = olcumBirim
            ) ?: return@withContext false
            val ok = repository.addWellEntry(projectId, fileId, plan.hedefKimlik, plan.entry)
            if (ok) tazeleLabState(projectId, fileId)
            ok
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Adım girişi yazılamadı: ${e.message}", e)
            false
        }
    }

    /**
     * Madde 4b — ekleme adımını birden fazla hedefe (çoklu seçim) kalıcı yazar.
     *
     * Her hedef için [com.labmate.app.logic.AdimYazimMantik.adimEntryUret] planı üretilir;
     * yazım [repository.addWellEntry] (saveProject + audit) üzerinden yürür, tek
     * [tazeleLabState] ile UI tazelenir. En az bir hedefe yazılabildiyse `true`.
     */
    suspend fun adimGirisiYazCoklu(
        projectId: String,
        fileId: String,
        step: ProcedureStep,
        hedefKimlikler: List<String>,
        olcumDeger: String? = null,
        olcumBirim: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            var yazildi = false
            for (hedef in hedefKimlikler) {
                val plan = com.labmate.app.logic.AdimYazimMantik.adimEntryUret(
                    step = step,
                    hedefKimlik = hedef,
                    olcumDeger = olcumDeger,
                    olcumBirim = olcumBirim
                ) ?: continue
                if (repository.addWellEntry(projectId, fileId, plan.hedefKimlik, plan.entry)) {
                    yazildi = true
                }
            }
            if (yazildi) tazeleLabState(projectId, fileId)
            yazildi
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Adım girişi yazılamadı: ${e.message}", e)
            false
        }
    }

    /**
     * Madde 5 — ölçüm kaydını düzeneğe kalıcı yazar
     * ([repository.olcumEkle] copy-on-write + audit) ve LabState'i tazeler
     * (popup/özet ölçümleri anında görünür).
     */
    suspend fun olcumEkle(
        projectId: String,
        fileId: String,
        kayit: com.labmate.app.data.OlcumKaydi
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val ok = repository.olcumEkle(projectId, fileId, kayit)
            if (ok) tazeleLabState(projectId, fileId)
            ok
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Ölçüm kaydı yazılamadı: ${e.message}", e)
            false
        }
    }

    fun setWellFormat(format: WellFormat) {
        _labState.value = _labState.value.copy(wellPlateFormat = format, selectedWells = emptySet(), selectedTubes = emptySet())
    }

    fun setSelectionMode(mode: SelectionMode) {
        _labState.value = _labState.value.copy(selectionMode = mode)
    }

    fun addSubstanceToSelectedWells(
        projectId: String,
        fileId: String,
        name: String,
        type: com.labmate.app.data.SubstanceType,
        addedBy: String,
        miktar: Double = 0.0,
        birim: String = ""
    ) {
        val hedefler = _labState.value.selectedWells.toList()
        if (hedefler.isEmpty()) return
        kaliciGirisYaz(projectId, fileId, hedefler, name, miktar, birim, type, addedBy)
    }

    fun addSubstanceToSelectedTubes(
        projectId: String,
        fileId: String,
        name: String,
        type: com.labmate.app.data.SubstanceType,
        addedBy: String,
        miktar: Double = 0.0,
        birim: String = ""
    ) {
        val currentState = _labState.value
        if (currentState.selectedTubes.isEmpty()) return
        // Kalıcı yazım anahtarı tüp ADIdır (container.tubes); grid kimliği yalnızca görsel eşlemedir.
        val hedefler = currentState.selectedTubes
            .sorted()
            .map { tubeId -> currentState.tubeNames[tubeId] ?: "Tüp $tubeId" }
        kaliciGirisYaz(projectId, fileId, hedefler, name, miktar, birim, type, addedBy)
    }

    fun addSubstanceToSpecificWell(
        projectId: String,
        fileId: String,
        wellId: String,
        name: String,
        type: com.labmate.app.data.SubstanceType,
        addedBy: String,
        miktar: Double = 0.0,
        birim: String = ""
    ) {
        kaliciGirisYaz(projectId, fileId, listOf(wellId), name, miktar, birim, type, addedBy)
    }

    /**
     * Kuyu/tüp girdisini kalıcı yazar ([repository.addWellEntry] → saveProject + audit)
     * ve ardından [tazeleLabState] ile LabState'i container'dan yeniden kurar.
     *
     * Yerel `_labState` mutasyonu yoktur: içerik hem diske hem akışa aynı kaynaktan
     * geldiğinden yeniden açılışta da kalır, rozet ile liste uyuşur.
     */
    private fun kaliciGirisYaz(
        projectId: String,
        fileId: String,
        hedefKimlikler: List<String>,
        name: String,
        miktar: Double,
        birim: String,
        type: com.labmate.app.data.SubstanceType,
        addedBy: String
    ) {
        if (hedefKimlikler.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                var yazildi = false
                for (hedef in hedefKimlikler) {
                    val entry = com.labmate.app.data.WellEntry(
                        type = com.labmate.app.data.WellEntryType.MEASUREMENT,
                        substanceName = name,
                        amount = miktar,
                        unit = birim,
                        substanceType = type,
                        addedBy = addedBy
                    )
                    if (repository.addWellEntry(projectId, fileId, hedef, entry)) {
                        yazildi = true
                    }
                }
                if (yazildi) tazeleLabState(projectId, fileId)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Giriş yazılamadı: ${e.message}", e)
            }
        }
    }

    fun clearSubstancesFromSelectedWells() {
        val currentState = _labState.value
        if (currentState.selectedWells.isEmpty()) return

        val newWellStates = currentState.wellStates.toMutableMap()
        currentState.selectedWells.forEach { wellId ->
            newWellStates.remove(wellId)
        }
        
        _labState.value = currentState.copy(wellStates = newWellStates)
    }

    fun onTubeCountChanged(count: Int) {
        _labState.value = _labState.value.copy(tubeCount = count)
    }

    fun loadLabState(container: com.labmate.app.data.ExperimentSetupContainer) {
        _labState.value = labStateKur(container, _labState.value)
    }

    private fun wellIdToTubeIndex(wellId: String, format: WellFormat): Int {
        return try {
            val row = wellId[0].uppercaseChar() - 'A'
            val col = wellId.substring(1).toInt() - 1
            (row * format.cols) + col + 1
        } catch (e: Exception) { 1 }
    }

    private var initJob: kotlinx.coroutines.Job? = null

    /** Proje listesi (eager kısım) yüklendi mi — Drive senkronu bu yükleme sonrası başlar. */
    private var projectsReady = false

    /** Açılışta proje listesi henüz hazır değilken ertelenen Drive senkronu. */
    private var pendingDriveSync = false

    fun retryInitialization() {
        performInitialization()
    }

    private fun performInitialization() {
        if (_appState.value == AppState.Loading && initJob?.isActive == true) return
        
        _appState.value = AppState.Loading
        
        initJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                // Use coroutineScope to ensure exceptions are caught by the try-catch block
                kotlinx.coroutines.coroutineScope {
                    // Launch initializations in parallel
                    val nativeJob = async {
                        com.labmate.app.logic.NativeCoreHelper.initNative(getApplication())
                    }
                    
                    // Start loading projects (eager part is fast, lazy part runs in background)
                    val projectsJob = async {
                        repository.refreshProjects()
                    }

                    // Wait for native init and eager projects to load
                    nativeJob.await()
                    projectsJob.await()
                }
                profilAkisiniTazele()

                // State updates must be on Dispatchers.Main
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    _appState.value = AppState.Success
                    // Bayraklar main thread'de tutulur: restoreDriveSession ile yarışma olmaz.
                    projectsReady = true
                    if (pendingDriveSync) {
                        pendingDriveSync = false
                        driveSenkronizeEt()
                    }
                }
            } catch (e: Throwable) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown init error", e)
                // State updates must be on Dispatchers.Main
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    _appState.value = AppState.Error(e.message ?: "Sistem başlatılırken bir hata oluştu.")
                }
            }
        }
    }

    init {
        _profil.value = com.labmate.app.logic.preferences.SettingsManager(getApplication()).profilOku()
        com.labmate.app.logic.LatexManager.aktifProfil = _profil.value
        // Kalıcı sayaçları yükle ve kalan süresi bitmemiş olanları wall-clock endTime'a göre hesapla
        val savedTimers = com.labmate.app.logic.TimerStore.loadTimers(getApplication())
        val now = System.currentTimeMillis()
        val activeRestored = savedTimers
            .filter { it.endTime > now }
            .map { timer ->
                val remaining = ((timer.endTime - now) / 1000L).toInt().coerceAtLeast(0)
                timer.copy(remainingSeconds = remaining)
            }
        _activeTimers.value = activeRestored
        viewModelScope.launch {
            TimerStore.storeVersion
                .drop(1)
                .collect {
                    val nowMillis = System.currentTimeMillis()
                    val reconciled = TimerStore.loadTimers(getApplication())
                        .filter { it.endTime > nowMillis }
                        .map { timer ->
                            val remaining = ((timer.endTime - nowMillis) / 1000L).toInt().coerceAtLeast(0)
                            timer.copy(remainingSeconds = remaining)
                        }
                    if (_activeTimers.value != reconciled) {
                        _activeTimers.value = reconciled
                    }
                    val maximizedId = _maximizedTimerId.value
                    if (maximizedId != null && reconciled.none { it.id == maximizedId }) {
                        _maximizedTimerId.value = null
                    }
                }
        }
        repository.onProjectSaved = { pid ->
            if (driveManager.isReady()) {
                driveSenkronizeEt(pid)
            }
        }
        performInitialization()
        restoreDriveSession()
        viewModelScope.launch {
            VoiceAssistantManager.globalVoiceEvents.collect { intent ->
                _globalVoiceEvent.emit(intent)
            }
        }
        viewModelScope.launch {
            VoiceAssistantManager.localVoiceEvents.collect { intent ->
                handleLocalVoiceIntent(intent)
                _localVoiceEvent.emit(intent)
            }
        }
        // UI Timer Ticker (wall-clock endTime tabanlı, 500ms yenileme)
        viewModelScope.launch {
            while (true) {
                delay(500)
                updateTimers()
            }
        }
    }

    private fun updateTimers() {
        val currentTime = System.currentTimeMillis()
        val currentList = _activeTimers.value
        if (currentList.isEmpty()) return

        val expiredTimers = currentList.filter { it.endTime <= currentTime }
        val activeAfter = currentList.filter { it.endTime > currentTime }.map { timer ->
            val remaining = ((timer.endTime - currentTime) / 1000L).toInt().coerceAtLeast(0)
            timer.copy(remainingSeconds = remaining)
        }
        _activeTimers.value = activeAfter

        if (expiredTimers.isNotEmpty()) {
            val app = getApplication<Application>()
            expiredTimers.forEach { expired ->
                try {
                    TimerAlarmHelper.cancelTimerAlarm(app, expired.id)
                    if (!TimerStore.isTimerHandled(app, expired.id)) {
                        TimerStore.markTimerHandled(app, expired.id)
                        TimerStore.removeTimer(app, expired.id)
                        AlarmService.startAlarm(
                            context = app,
                            timerId = expired.id,
                            timerLabel = expired.label.ifBlank { "Zamanlayıcı" },
                            projectId = expired.projectId,
                            experimentId = expired.experimentId,
                            procedureIndex = expired.procedureIndex,
                            stepIndex = expired.stepIndex
                        )
                    }
                } catch (_: Exception) {
                }
            }
            try {
                com.labmate.app.widget.WidgetUpdater.updateWidgets(app)
            } catch (_: Exception) {
            }
        }
    }

    fun startTimer(
        label: String,
        seconds: Int,
        projectId: String? = null,
        experimentId: String? = null,
        procedureIndex: Int? = null,
        stepIndex: Int? = null,
        bagimsiz: Boolean = false
    ) {
        val app = getApplication<Application>()
        val id = "${System.currentTimeMillis()}-${java.util.UUID.randomUUID().toString().take(6)}"
        val endTime = System.currentTimeMillis() + (seconds * 1000L)
        val etkinProjectId = if (bagimsiz) null else (projectId ?: _aktifProjeId.value)
        val newTimer = ActiveTimer(
            id = id,
            label = label,
            totalSeconds = seconds,
            remainingSeconds = seconds,
            endTime = endTime,
            projectId = etkinProjectId,
            experimentId = experimentId,
            procedureIndex = procedureIndex,
            stepIndex = stepIndex
        )

        TimerStore.clearTimerHandled(app, id)
        _activeTimers.value = _activeTimers.value + newTimer
        TimerStore.addOrUpdateTimer(app, newTimer)

        TimerAlarmHelper.scheduleTimerAlarm(
            context = app,
            timerId = id,
            label = label,
            triggerAtMillis = endTime,
            projectId = newTimer.projectId,
            experimentId = newTimer.experimentId,
            procedureIndex = newTimer.procedureIndex,
            stepIndex = newTimer.stepIndex
        )
    }

    fun stopTimer(timerId: String) {
        val app = getApplication<Application>()
        _activeTimers.value = _activeTimers.value.filter { it.id != timerId }
        TimerStore.markTimerHandled(app, timerId)
        TimerStore.removeTimer(app, timerId)
        if (_maximizedTimerId.value == timerId) {
            _maximizedTimerId.value = null
        }
        TimerAlarmHelper.cancelTimerAlarm(app, timerId)
    }

    fun maximizeTimer(timerId: String?) {
        _maximizedTimerId.value = timerId
    }

    internal companion object {
        fun timerAlarmRequestCode(timerId: String): Int = TimerAlarmHelper.timerAlarmRequestCode(timerId)

        /** Ardışık hatalı parola denemesi sınırı (brute-force koruması). */
        const val MAX_FAILED_UNLOCK_ATTEMPTS = 5

        /** Hata sınırına ulaşılınca uygulanan bekleme süresi (ms). */
        const val UNLOCK_COOLDOWN_MS = 30_000L
    }

    fun extractTimeFromText(text: String): Int? {
        val regex = Regex("(\\d+)\\s*(dk|dakika|min|sn|saniye|sec|saat|hour|h)", RegexOption.IGNORE_CASE)
        val match = regex.find(text) ?: return null
        
        val value = match.groupValues[1].toIntOrNull() ?: return null
        val unit = match.groupValues[2].lowercase()
        
        return when {
            unit.startsWith("sa") || unit == "h" -> value * 3600
            unit.startsWith("d") || unit.startsWith("m") -> value * 60
            else -> value
        }
    }

    private suspend fun handleLocalVoiceIntent(intent: CommandParser.LocalVoiceIntent) {
        when (intent) {
            is CommandParser.LocalVoiceIntent.Note -> {
                // Add to the first project for now (in real app, use currently open project)
                // In a production app, we would track the "active" project
                projects.value.firstOrNull { it.isReadable }?.let { project ->
                    val noteIndex = project.labNotebook.size - 1
                    if (noteIndex >= 0) {
                        val currentNote = project.labNotebook[noteIndex]
                        val updatedNote = currentNote.copy(
                            note = (currentNote.note + " " + intent.content).trim()
                        )
                        val updatedList = project.labNotebook.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply {
                            set(noteIndex, updatedNote)
                        }
                        repository.saveProject(project.copy(labNotebook = updatedList))
                    } else {
                        // Create new note if none exists
                        val newNote = com.labmate.app.data.NotebookEntry(
                            note = intent.content,
                            timestamp = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date()),
                            yapanlar = listOf("Sesli Asistan"),
                            images = java.util.concurrent.CopyOnWriteArrayList(),
                            procedures = java.util.concurrent.CopyOnWriteArrayList()
                        )
                        repository.saveProject(project.copy(labNotebook = java.util.concurrent.CopyOnWriteArrayList(listOf(newNote))))
                    }
                }
            }
            is CommandParser.LocalVoiceIntent.SaveCellCount -> {
                projects.value.firstOrNull { it.isReadable }?.let { project ->
                    val entry = com.labmate.app.data.NotebookEntry(
                        note = "Hücre Sayımı: Canlı: ${intent.alive}, Ölü: ${intent.dead}, Toplam: ${intent.alive + intent.dead}",
                        timestamp = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date()),
                        yapanlar = listOf("Sesli Asistan"),
                        images = java.util.concurrent.CopyOnWriteArrayList(),
                        procedures = java.util.concurrent.CopyOnWriteArrayList()
                    )
                    val updatedProject = project.copy(
                        labNotebook = project.labNotebook.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { add(entry) }
                    )
                    repository.saveProject(updatedProject)
                }
            }
            is CommandParser.LocalVoiceIntent.DilutionCalculation -> {
                val formattedV1 = String.format(java.util.Locale.US, "%.2f", intent.resultV1)
                val speechText = "Dilüsyon hesabı tamamlandı. Hedef derişim için ${formattedV1} ${intent.unit} stok çözelti almalısınız."
                VoiceAssistantManager.speak(speechText)

                projects.value.firstOrNull { it.isReadable }?.let { project ->
                    val noteIndex = project.labNotebook.size - 1
                    if (noteIndex >= 0) {
                        val currentNote = project.labNotebook[noteIndex]
                        val actionText = "Sesli Asistan Dilüsyon Hesabı: Stok ${intent.c1} M -> Hedef ${intent.c2} M (${intent.v2} ${intent.unit}). Alınacak Hacim: $formattedV1 ${intent.unit}"
                        val newStep = com.labmate.app.data.ProcedureStep(
                            type = "ACTION",
                            action = actionText,
                            completedAt = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
                        )
                        val updatedProcs = currentNote.protocol.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { add(newStep) }
                        val updatedNote = currentNote.copy(protocol = updatedProcs)
                        val updatedList = project.labNotebook.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { set(noteIndex, updatedNote) }
                        repository.saveProject(project.copy(labNotebook = updatedList))
                    } else {
                        val actionText = "Sesli Asistan Dilüsyon Hesabı: Stok ${intent.c1} M -> Hedef ${intent.c2} M (${intent.v2} ${intent.unit}). Alınacak Hacim: $formattedV1 ${intent.unit}"
                        val newStep = com.labmate.app.data.ProcedureStep(
                            type = "ACTION",
                            action = actionText,
                            completedAt = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
                        )
                        val newNote = com.labmate.app.data.NotebookEntry(
                            note = "Dilüsyon Hesabı",
                            timestamp = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date()),
                            yapanlar = listOf("Sesli Asistan"),
                            images = java.util.concurrent.CopyOnWriteArrayList(),
                            protocol = java.util.concurrent.CopyOnWriteArrayList(listOf(newStep))
                        )
                        repository.saveProject(project.copy(labNotebook = java.util.concurrent.CopyOnWriteArrayList(listOf(newNote))))
                    }
                }
            }
            else -> {}
        }
    }

    var lastSelectedTab by mutableIntStateOf(3)
        private set

    var editorBridge by mutableStateOf<RichTextEditorState?>(null)

    fun getApp(): Application {
        return getApplication()
    }

    private val _aktifProjeId = MutableStateFlow<String?>(null)
    val aktifProjeId: StateFlow<String?> = _aktifProjeId.asStateFlow()

    fun setAktifProje(projectId: String?) {
        _aktifProjeId.value = projectId
        repository.setOncelikliSenkronProje(projectId)
        if (!projectId.isNullOrBlank()) {
            // Senkron çalışıyorsa öncelik zaten bu projeye geçti; çalışmıyorsa ve
            // henüz bu oturumda senkron yapılmadıysa (veya son senkron üzerinden zaman geçtiyse)
            // bu projeyi öncelikli olarak senkronize et.
            val son = _driveSyncState.value.sonZaman
            if (!_driveSyncState.value.calisiyor && driveManager.isReady() &&
                (son == null || System.currentTimeMillis() - son > 15_000L)
            ) {
                driveSenkronizeEt(oncelikliProjeId = projectId)
            }
        }
    }

    fun setSelectedTab(tab: Int) {
        lastSelectedTab = tab
        val pid = _aktifProjeId.value
        if (!pid.isNullOrBlank()) {
            repository.setOncelikliSenkronProje(pid)
        }
        if (tab == 6 && driveManager.isReady()) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    repository.esitleEnvanter()
                } catch (_: Exception) {
                }
            }
        }
    }

    @Volatile private var bekleyenSenkronVar = false
    @Volatile private var bekleyenSenkronPid: String? = null

    fun driveSenkronizeEt(oncelikliProjeId: String? = null) {
        val hedefPid = oncelikliProjeId ?: _aktifProjeId.value
        if (!hedefPid.isNullOrBlank()) {
            repository.setOncelikliSenkronProje(hedefPid)
        }
        if (_driveSyncState.value.calisiyor) {
            bekleyenSenkronVar = true
            if (!hedefPid.isNullOrBlank()) {
                bekleyenSenkronPid = hedefPid
            }
            return
        }
        _driveSyncState.value = _driveSyncState.value.copy(calisiyor = true)
        viewModelScope.launch {
            try {
                var aktifHedef = hedefPid
                do {
                    bekleyenSenkronVar = false
                    val sonuc = repository.driveProjeleriniSenkronize(aktifHedef)
                    profilAkisiniTazele()
                    _driveSyncState.value = DriveSyncUiState(
                        calisiyor = bekleyenSenkronVar,
                        sonuc = sonuc,
                        sonZaman = System.currentTimeMillis()
                    )
                    if (bekleyenSenkronVar) {
                        aktifHedef = bekleyenSenkronPid ?: _aktifProjeId.value
                        bekleyenSenkronPid = null
                    }
                } while (bekleyenSenkronVar)
            } finally {
                if (_driveSyncState.value.calisiyor) {
                    _driveSyncState.value = _driveSyncState.value.copy(calisiyor = false)
                }
            }
        }
    }

    suspend fun projeyiPaylas(projectId: String, friendEmail: String): Result<String> {
        return repository.projeyiPaylas(projectId, friendEmail)
    }

    fun katilProjeyeKatil(code: String) {
        if (_katilimState.value.calisiyor) return
        _katilimState.value = KatilimUiState(calisiyor = true)
        viewModelScope.launch {
            try {
                val sonuc = repository.katilimKoduIleKatil(code)
                _katilimState.value = sonuc.fold(
                    onSuccess = {
                        KatilimUiState(
                            basariliMesaj = "\"$it\" projesine katıldınız",
                            zaman = System.currentTimeMillis()
                        )
                    },
                    onFailure = {
                        KatilimUiState(
                            hata = it.message ?: "Katılım başarısız",
                            zaman = System.currentTimeMillis()
                        )
                    }
                )
            } catch (e: Exception) {
                _katilimState.value = KatilimUiState(
                    hata = e.message ?: "Katılım başarısız",
                    zaman = System.currentTimeMillis()
                )
            }
        }
    }

    private fun restoreDriveSession() {
        if (!driveManager.isReady()) return
        viewModelScope.launch(Dispatchers.IO) {
            val email = driveManager.fetchAccountEmail() ?: return@launch
            _userEmail.value = email
            repository.currentUserEmail = email
            repository.widgetOnbelleciGuncelle()
        }
        // Açılış senkronu proje listesi yüklendikten sonra başlar (bilinenKlasorIdleri dolu olsun);
        // manuel tetiklemeler (pull-to-refresh, ayarlar) bu kapıdan etkilenmez.
        if (projectsReady) {
            driveSenkronizeEt()
        } else {
            pendingDriveSync = true
        }
    }

    fun onDriveAuthorized() {
        _isDriveConnected.value = DriveAuthManager.isAuthorized()
        if (!_isDriveConnected.value) return

        viewModelScope.launch(Dispatchers.IO) {
            driveManager.getOrCreateRootFolder()
            val email = driveManager.fetchAccountEmail() ?: return@launch
            _userEmail.value = email
            repository.currentUserEmail = email
            repository.widgetOnbelleciGuncelle()
        }
        driveSenkronizeEt()
    }

    fun signOutDrive() {
        // [LOW-REVOKED] Google yetkisi de iptal edilir; yalnızca yerel kayıt silinmez.
        DriveAuthManager.signOutAndRevoke()
        driveManager.clearRootFolderCache()
        _isDriveConnected.value = false
        _userEmail.value = null
        repository.currentUserEmail = null
    }

    fun syncProject(projectId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val project = repository.getProjectById(projectId) ?: return@launch
            val localFile = repository.getProjectFile(projectId)
            if (localFile.exists()) {
                val driveId = secureDriveWrapper.uploadSecureProject(project, localFile)
                if (driveId != null) {
                    val updatedProject = project.copy(driveId = driveId, syncEnabled = true)
                    repository.saveProject(updatedProject)
                }
            }
        }
    }

    fun addProcedureStep(projectId: String, procedureIndex: Int, step: com.labmate.app.data.ProcedureStep) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val procedure = project.procedures.getOrNull(procedureIndex) ?: return@launch
                val updatedSteps = procedure.protocolSteps.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { add(step) }
                val updatedProcedure = procedure.copy(protocolSteps = updatedSteps)
                val updatedList = project.procedures.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { set(procedureIndex, updatedProcedure) }
                repository.saveProject(project.copy(procedures = updatedList))
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Error adding procedure step: ${e.message}", e)
            }
        }
    }

    fun reorderProcedureSteps(projectId: String, procedureIndex: Int, steps: List<com.labmate.app.data.ProcedureStep>) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val procedure = project.procedures.getOrNull(procedureIndex) ?: return@launch
                val updatedProcedure = procedure.copy(protocolSteps = steps.let { java.util.concurrent.CopyOnWriteArrayList(it) })
                val updatedList = project.procedures.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { set(procedureIndex, updatedProcedure) }
                repository.saveProject(project.copy(procedures = updatedList))
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Error reordering procedure steps: ${e.message}", e)
            }
        }
    }

    fun triggerGoogleDriveSync(projectId: String) {
        syncProject(projectId)
    }

    /**
     * Acil Durum / Karantina Uyarısı
     *
     * Çift kayıt (dual-write) yapar:
     *  1) Lab defterine isEmergency=true damgalı yeni not ekler.
     *  2) AuditLogger'a CRITICAL/isEmergency=true seviyesinde kalıcı log yazar.
     *  3) Google Drive senkronizasyonunu anında tetikler.
     */
    fun createEmergencyAlert(projectId: String, title: String, description: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val project = repository.getProjectById(projectId) ?: return@launch
            val now = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))

            // ── 1. Lab Defteri Kaydı ─────────────────────────────────────────
            val emergencyNote = com.labmate.app.data.NotebookEntry(
                timestamp = now,
                note = "🚨 ACİL DURUM: $title\n\n$description",
                yapanlar = listOf(android.os.Build.MODEL),
                isEmergency = true
            )
            val updatedNotebook = project.labNotebook.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { add(emergencyNote) }
            val updatedProject = project.copy(labNotebook = updatedNotebook)

            // ── 2. AuditLogger – CRITICAL seviyesinde kalıcı iz ─────────────
            AuditLogger.logAction(
                context = getApplication(),
                project = project,
                key = auditKey,
                action = "ACİL_DURUM",
                target = title,
                details = "🚨 CRITICAL | $description",
                isEmergency = true
            )

            // ── 3. Kaydet ve Drive'a Anında Yükle ───────────────────────────
            val saved = repository.saveProject(updatedProject)
            val noteIndex = project.labNotebook.size // Index of the new note
            if (saved && updatedProject.syncEnabled) {
                val localFile = repository.getProjectFile(projectId)
                if (localFile.exists()) {
                    val driveId = secureDriveWrapper.uploadSecureProject(updatedProject, localFile)
                    if (driveId != null && updatedProject.driveId == null) {
                        repository.saveProject(updatedProject.copy(driveId = driveId))
                    }
                }
            }

            // ── 4. Bulut Üzerinden Diğer Cihazlara Bildirim Gönder (alerts.json) ──
            if (driveManager.isReady()) {
                com.labmate.app.logic.emergency.EmergencySyncManager.pushEmergencyAlert(
                    context = getApplication(),
                    driveManager = driveManager,
                    projectId = projectId,
                    projectName = project.ad,
                    noteIndex = noteIndex,
                    title = title,
                    description = description
                )
            }
        }
    }

    fun getProject(projectId: String): StateFlow<Project?> {
        return repository.projects.map { list ->
            list.find { it.id == projectId }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), repository.getProjectById(projectId))
    }

    /**
     * §7.3 — masaüstü `_kendi_adim` karşılığı (`core/backend_web.py:51-62`).
     *
     * Faz 11: masaüstünde ilk kaynak `ayarlar["user_name"]` → profil adı doluysa
     * **ünvan temizlenmiş** olarak önceliklidir; boşsa kaynak davranışa
     * (üye kaydı e-postası → e-posta yerel kısmı) düşülür.
     */
    fun kendiAdim(project: Project? = null): String {
        val profilAdi = com.labmate.app.logic.unvaniTemizle(
            com.labmate.app.logic.displayName(_profil.value) ?: ""
        )
        if (profilAdi.isNotEmpty()) return profilAdi
        return AssignNormalize.kendiAdim(project, repository.currentUserEmail ?: _userEmail.value)
    }

    /**
     * SettingsManager'daki güncel profili okuyarak uygulama içi profil akışını (`_profil`)
     * ve LaTeX yazar bilgisini (`LatexManager.aktifProfil`) otomatik tazeler.
     */
    private fun profilAkisiniTazele() {
        try {
            val guncel = com.labmate.app.logic.preferences.SettingsManager(getApplication()).profilOku()
            if (guncel.name.isNotBlank() && guncel != _profil.value) {
                _profil.value = guncel
                com.labmate.app.logic.LatexManager.aktifProfil = guncel
                repository.widgetOnbelleciGuncelle()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Faz 11 — masaüstü `save_profile` (`core/backend_web.py:1083-1089`) karşılığı:
     * dört alan `SettingsManager`'a yazılır, profil akışı ve LaTeX yazar satırı
     * (`LatexManager.aktifProfil`) güncellenir.
     */
    fun profilKaydet(yeni: com.labmate.app.logic.UserProfile) {
        com.labmate.app.logic.preferences.SettingsManager(getApplication()).profilYaz(yeni)
        _profil.value = yeni
        com.labmate.app.logic.LatexManager.aktifProfil = yeni
        repository.widgetOnbelleciGuncelle()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                repository.driveProfiliniYukle(yeni)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Google Drive üzerindeki profil dosyasını (LabMate_Profile.json / user_profile.json)
     * veya Drive projelerindeki sahip (owner) / araştırmacı bilgilerini çeker ve profili günceller.
     */
    fun driveProfiliniCek(onResult: ((com.labmate.app.logic.UserProfile?) -> Unit)? = null) {
        viewModelScope.launch {
            try {
                val prof = repository.driveProfiliniCek()
                if (prof != null && prof.name.isNotBlank()) {
                    _profil.value = prof
                    com.labmate.app.logic.LatexManager.aktifProfil = prof
                    repository.widgetOnbelleciGuncelle()
                    onResult?.invoke(prof)
                } else {
                    onResult?.invoke(null)
                }
            } catch (e: Exception) {
                onResult?.invoke(null)
            }
        }
    }

    /** §7.3 — masaüstü `active_project["atanabilir_kisiler"]` payload'ı (JSON'a yazılmaz). */
    fun atanabilirKisiler(project: Project): List<String> =
        AssignNormalize.atanabilirKisilerPayload(project, kendiAdim(project))

    /** §7.3 — masaüstü `active_project["arastirmacilar"]` (unvansız, dedupe) karşılığı. */
    fun arastirmacilarGorunumu(project: Project): String =
        AssignNormalize.arastirmacilarGorunumu(project)

    fun updateProject(project: Project) {
        val oldProject = repository.getProjectById(project.id)
        repository.applyOptimisticProjectUpdate(project)
        viewModelScope.launch(Dispatchers.IO) {
            val normalize = AssignNormalize.gorevListesiniNormalizeEt(
                project.todoList, oldProject?.todoList, kendiAdim(project)
            )
            val hazir = if (normalize == project.todoList) {
                project
            } else {
                project.copy(todoList = java.util.concurrent.CopyOnWriteArrayList(normalize)).apply {
                    loadError = project.loadError
                    sourceFileName = project.sourceFileName
                }
            }
            if (oldProject != null) {
                // Değiştirilen veya yeni eklenen görevlerin `updated_at` zaman damgasını güncelle
                // (DriveMerge.mergeTodoLists LWW karşılaştırmasında yeni düzenlemenin kazanması için)
                val eskiTodoMap = oldProject.todoList.associateBy { it.id }
                val simdiSaniye = System.currentTimeMillis() / 1000.0
                for (todo in hazir.todoList) {
                    val eskiTodo = eskiTodoMap[todo.id]
                    if (eskiTodo == null || eskiTodo != todo) {
                        com.labmate.app.data.JsonExtras.put(
                            com.labmate.app.data.JsonExtras.TODO,
                            todo.id,
                            "updated_at",
                            com.google.gson.JsonPrimitive(simdiSaniye),
                        )
                    }
                }

                // Silinen görevlerin ID'lerini `deleted_todo_ids` tombstone listesine kaydet
                // (Drive senkronunda silinen görevlerin geri gelmesini ve kırmızı satır olarak takılmasını önler)
                val yeniTodoIdler = hazir.todoList.map { it.id }.toSet()
                val silinenTodoIdler = oldProject.todoList.map { it.id }.filter { it.isNotBlank() && it !in yeniTodoIdler }
                if (silinenTodoIdler.isNotEmpty()) {
                    val mevcutSilinenler = hazir.getExtra()["deleted_todo_ids"]
                        ?.takeIf { it.isJsonArray }?.asJsonArray
                    val yeniArr = com.google.gson.JsonArray()
                    val gorulen = mutableSetOf<String>()
                    mevcutSilinenler?.forEach { el ->
                        if (el.isJsonPrimitive) {
                            val s = el.asString.trim()
                            if (s.isNotEmpty() && gorulen.add(s)) yeniArr.add(s)
                        }
                    }
                    for (sid in silinenTodoIdler) {
                        if (gorulen.add(sid)) yeniArr.add(sid)
                    }
                    hazir.setExtra("deleted_todo_ids", yeniArr)
                }

                // Silinen dosyaların ID'lerini `_deleted_file_ids` tombstone listesine kaydet
                val yeniDosyaIdler = hazir.dosyalar.map { it.id }.toSet()
                val silinenDosyaIdler = oldProject.dosyalar.map { it.id }.filter { it.isNotBlank() && it !in yeniDosyaIdler }
                if (silinenDosyaIdler.isNotEmpty()) {
                    val mevcutSilinenDosyalar = hazir.getExtra()["_deleted_file_ids"]
                        ?.takeIf { it.isJsonArray }?.asJsonArray
                    val yeniDosyaArr = com.google.gson.JsonArray()
                    val gorulenDosya = mutableSetOf<String>()
                    mevcutSilinenDosyalar?.forEach { el ->
                        if (el.isJsonPrimitive) {
                            val s = el.asString.trim()
                            if (s.isNotEmpty() && gorulenDosya.add(s)) yeniDosyaArr.add(s)
                        }
                    }
                    for (fid in silinenDosyaIdler) {
                        if (gorulenDosya.add(fid)) yeniDosyaArr.add(fid)
                    }
                    hazir.setExtra("_deleted_file_ids", yeniDosyaArr)
                }

                // Silinen prosedürlerin ID'lerini `deleted_procedure_ids` tombstone listesine kaydet
                // (Drive senkronunda silinen prosedürlerin geri gelmesini önler)
                val yeniProcIdler = hazir.procedures.map { it.id }.toSet()
                val silinenProcIdler = oldProject.procedures.map { it.id }.filter { it.isNotBlank() && it !in yeniProcIdler }
                if (silinenProcIdler.isNotEmpty()) {
                    val mevcutSilinenler = hazir.getExtra()["deleted_procedure_ids"]
                        ?.takeIf { it.isJsonArray }?.asJsonArray
                    val yeniArr = com.google.gson.JsonArray()
                    val gorulen = mutableSetOf<String>()
                    mevcutSilinenler?.forEach { el ->
                        if (el.isJsonPrimitive) {
                            val s = el.asString.trim()
                            if (s.isNotEmpty() && gorulen.add(s)) yeniArr.add(s)
                        }
                    }
                    for (sid in silinenProcIdler) {
                        if (gorulen.add(sid)) yeniArr.add(sid)
                    }
                    hazir.setExtra("deleted_procedure_ids", yeniArr)
                }

                // Değiştirilen veya yeni eklenen prosedürlerin `updated_at` ve `son_guncelleme` zaman damgasını güncelle
                // (DriveMerge LWW karşılaştırmasında yeni mobil düzenlemenin masaüstüne karşı kazanması için)
                val eskiProcMap = oldProject.procedures.associateBy { it.id }
                val bugunTarih = java.time.LocalDate.now().toString()
                for (proc in hazir.procedures) {
                    val eskiProc = eskiProcMap[proc.id]
                    if (eskiProc == null || eskiProc != proc) {
                        com.labmate.app.data.JsonExtras.put(
                            com.labmate.app.data.JsonExtras.PROCEDURE,
                            proc.id,
                            "updated_at",
                            com.google.gson.JsonPrimitive(simdiSaniye),
                        )
                        com.labmate.app.data.JsonExtras.put(
                            com.labmate.app.data.JsonExtras.PROCEDURE,
                            proc.id,
                            "son_guncelleme",
                            com.google.gson.JsonPrimitive(bugunTarih),
                        )
                    }
                }

                if (oldProject.procedures.size < hazir.procedures.size) {
                    val added = hazir.procedures.filter { newP -> oldProject.procedures.none { it.id == newP.id } }
                    added.forEach { p ->
                        AuditLogger.logAction(getApplication(), hazir, auditKey, "PROSEDÜR_EKLEME", p.ad, "Yeni prosedür eklendi.")
                    }
                } else if (oldProject.procedures.size > hazir.procedures.size) {
                    AuditLogger.logAction(getApplication(), hazir, auditKey, "PROSEDÜR_SİLME", "Prosedür", "Prosedür silindi.")
                } else if (oldProject.procedures != hazir.procedures) {
                    AuditLogger.logAction(getApplication(), hazir, auditKey, "PROSEDÜR_GÜNCELLEME", "Prosedür", "Prosedür güncellendi.")
                }

                if (oldProject.samples.size < hazir.samples.size) {
                    val added = hazir.samples.filter { newS -> oldProject.samples.none { it.id == newS.id } }
                    added.forEach { s ->
                        AuditLogger.logAction(getApplication(), hazir, auditKey, "ÖRNEK_EKLEME", s.sampleCode, "Yeni örnek eklendi: ${s.name}")
                    }
                } else if (oldProject.samples.size > hazir.samples.size) {
                    AuditLogger.logAction(getApplication(), hazir, auditKey, "ÖRNEK_SİLME", "Örnek", "Örnek silindi.")
                }

                if (oldProject.todoList.size < hazir.todoList.size) {
                    val added = hazir.todoList.filter { newT -> oldProject.todoList.none { it.id == newT.id } }
                    added.forEach { t ->
                        AuditLogger.logAction(getApplication(), hazir, auditKey, "GÖREV_EKLEME", t.task, "Yeni görev eklendi.")
                    }
                } else if (oldProject.todoList.size > hazir.todoList.size) {
                    AuditLogger.logAction(getApplication(), hazir, auditKey, "GÖREV_SİLME", "Görev", "Görev silindi.")
                } else if (oldProject.todoList != hazir.todoList) {
                    AuditLogger.logAction(getApplication(), hazir, auditKey, "GÖREV_GÜNCELLEME", "Görev", "Görev güncellendi.")
                }

                if (oldProject.experiments.size < hazir.experiments.size) {
                    val added = hazir.experiments.filter { newE -> oldProject.experiments.none { it.id == newE.id } }
                    added.forEach { e ->
                        AuditLogger.logAction(getApplication(), hazir, auditKey, "DENEY_EKLEME", e.ad, "Yeni deney eklendi.")
                    }
                } else if (oldProject.experiments.size > hazir.experiments.size) {
                    AuditLogger.logAction(getApplication(), hazir, auditKey, "DENEY_SİLME", "Deney", "Deney silindi.")
                }
                
                if (oldProject.inventory.size < hazir.inventory.size) {
                    val added = hazir.inventory.filter { newI -> oldProject.inventory.none { it.id == newI.id } }
                    added.forEach { i ->
                        AuditLogger.logAction(getApplication(), hazir, auditKey, "ENVANTER_EKLEME", i.name, "Yeni envanter kalemi eklendi.")
                    }
                } else if (oldProject.inventory.size > hazir.inventory.size) {
                    AuditLogger.logAction(getApplication(), hazir, auditKey, "ENVANTER_SİLME", "Envanter", "Envanter kalemi silindi.")
                }

                if (oldProject.labNotebook.size < hazir.labNotebook.size) {
                    AuditLogger.logAction(getApplication(), hazir, auditKey, "NOT_EKLEME", "Lab Defteri", "Yeni not eklendi.")
                } else if (oldProject.labNotebook.size > hazir.labNotebook.size) {
                    AuditLogger.logAction(getApplication(), hazir, auditKey, "NOT_SİLME", "Lab Defteri", "Not silindi.")
                }
            }
            if (repository.saveProject(hazir, previousProject = oldProject) && driveManager.isReady()) {
                driveSenkronizeEt(hazir.id)
            }
        }
    }

    fun updateFileMetadata(projectId: String, fileId: String, note: String = "Manuel Kayıt", newDriveId: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val project = repository.getProjectById(projectId) ?: return@launch
            val file = project.dosyalar.find { it.id == fileId } ?: return@launch
            val now = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))

            // Create a real file version on disk
            val newVersion = repository.createFileVersion(projectId, file, note)

            var cozulmusDriveId = newDriveId ?: file.driveId
            // Dosya zaten Drive'da varsa ve yerelde düzenlendiyse içeriğini Drive'da da güncelle
            if (newDriveId == null && !cozulmusDriveId.isNullOrBlank() && driveManager.isReady()) {
                val yerelDosya = java.io.File(file.path)
                if (yerelDosya.isFile && yerelDosya.canRead()) {
                    try {
                        val mime = com.labmate.app.logic.FileOpenRouter.mimeTypeFor(file.name)
                        driveManager.updateFileContent(cozulmusDriveId, yerelDosya.readBytes(), mime)
                    } catch (_: Exception) {
                    }
                }
            }

            // Copy-on-write: akıştaki dosya yerinde mutate edilmez (StateFlow emission).
            val guncelDosya = file.copy(
                driveId = cozulmusDriveId,
                lastEditedBy = android.os.Build.MODEL,
                lastEditedDate = now,
                versions = if (newVersion == null) {
                    file.versions
                } else {
                    java.util.concurrent.CopyOnWriteArrayList<com.labmate.app.data.FileVersion>(file.versions).apply { add(newVersion) }
                }
            )
            val guncelDosyalar = java.util.concurrent.CopyOnWriteArrayList(
                project.dosyalar.map { if (it.id == fileId) guncelDosya else it }
            )
            val guncelProject = project.copy(dosyalar = guncelDosyalar).apply {
                loadError = project.loadError
                sourceFileName = project.sourceFileName
            }

            AuditLogger.logAction(getApplication(), guncelProject, auditKey, "DOSYA_DÜZENLEME", file.name, "Dosya güncellendi: $note")
            if (repository.saveProject(guncelProject) && driveManager.isReady()) {
                driveSenkronizeEt(projectId)
            }
        }
    }

    fun saveNote(
        projectId: String,
        noteIndex: Int,
        text: String,
        timestamp: String,
        participants: String,
        images: List<String>,
        attachedSetups: List<String> = emptyList(),
        attachedProcedures: List<String> = emptyList()
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val project = repository.getProjectById(projectId) ?: return@launch
            val noteData = if (noteIndex == -1) project.labNotebook.lastOrNull() else project.labNotebook.getOrNull(noteIndex)
            val updatedNote = (noteData ?: com.labmate.app.data.NotebookEntry(note = "")).copy(
                note = text,
                timestamp = timestamp,
                yapanlar = participants.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                images = images.let { java.util.concurrent.CopyOnWriteArrayList(it) },
                attachedSetups = attachedSetups.let { java.util.concurrent.CopyOnWriteArrayList(it) },
                procedures = if (attachedProcedures.isNotEmpty()) {
                    attachedProcedures.let { java.util.concurrent.CopyOnWriteArrayList(it) }
                } else {
                    noteData?.procedures ?: java.util.concurrent.CopyOnWriteArrayList()
                }
            )
            val updatedList = project.labNotebook.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply {
                val idx = if (noteIndex == -1) size - 1 else noteIndex
                if (idx in indices) set(idx, updatedNote) else add(updatedNote)
            }
            AuditLogger.logAction(getApplication(), project, auditKey, "NOT_GÜNCELLEME", "Lab Defteri", "Not içeriği güncellendi.")
            updateProject(project.copy(labNotebook = updatedList))
        }
    }

    fun addPeerReview(projectId: String, noteIndex: Int, review: com.labmate.app.data.PeerReview) {
        viewModelScope.launch(Dispatchers.IO) {
            val project = repository.getProjectById(projectId) ?: return@launch
            val resolvedIdx = if (noteIndex == -1) project.labNotebook.lastIndex else noteIndex
            if (resolvedIdx in project.labNotebook.indices) {
                val currentNote = project.labNotebook[resolvedIdx]
                val updatedReviews = currentNote.reviews.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { add(review) }
                val updatedNote = currentNote.copy(reviews = updatedReviews)
                val updatedList = project.labNotebook.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { set(resolvedIdx, updatedNote) }
                
                AuditLogger.logAction(
                    context = getApplication(),
                    project = project,
                    key = auditKey,
                    action = "PEER_REVIEW",
                    target = "Not #$resolvedIdx",
                    details = "Hakem: ${review.reviewer} | Yorum: ${review.comment} | Onay: ${review.approved}"
                )
                updateProject(project.copy(labNotebook = updatedList))
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val project = repository.getProjectById(projectId)
            if (project != null) {
                AuditLogger.logAction(getApplication(), project, auditKey, "PROJE_SILME", project.ad, "Proje silindi: ${project.ad}")
            }
            val driveId = project?.driveId
            if (driveId != null) {
                driveManager.trashFile(driveId)
            }
            repository.deleteProject(projectId)
        }
    }

    fun deleteExperiment(projectId: String, experimentId: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val experiment = project.experiments.find { it.id == experimentId } ?: return@launch

                // Belirtilen deneye ait tüm düzenek (setup) dosyalarını bul
                val setupFilesToDelete = project.dosyalar.filter { file ->
                    experiment.setupIds.contains(file.id) || 
                    (file.experimentSetupContainer != null && experiment.setupIds.contains(file.experimentSetupContainer!!.id))
                }

                // Cihaz belleğinden (local storage) tüp ve plate dosyalarını tamamen temizle
                setupFilesToDelete.forEach { file ->
                    val fileOnDisk = silinebilirDosya(file.path)
                    if (fileOnDisk != null && fileOnDisk.exists()) {
                        fileOnDisk.delete()
                    }
                }

                // Silinen dosyaları project.dosyalar listesinden çıkar
                val remainingFiles = java.util.concurrent.CopyOnWriteArrayList(
                    project.dosyalar.filterNot { file -> setupFilesToDelete.any { it.id == file.id } }
                )

                // Deneyi project.experiments listesinden çıkar
                val remainingExperiments = java.util.concurrent.CopyOnWriteArrayList(
                    project.experiments.filterNot { it.id == experimentId }
                )

                val updatedProject = project.copy(
                    dosyalar = remainingFiles,
                    experiments = remainingExperiments
                )
                
                // Audit log oluştur ve kaydet
                com.labmate.app.logic.AuditLogger.logAction(
                    getApplication(), updatedProject, auditKey, 
                    "DENEY_SILME", experiment.ad, "Deney silindi: ${experiment.ad} (İptal edilmişti)"
                )
                
                updateProject(updatedProject)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) {
                    android.util.Log.e("LabMateViewModel", "Error deleting experiment: ${e.message}", e)
                }
            }
        }
    }

    fun sapmaEkle(projectId: String, experimentId: String, sapma: com.labmate.app.data.ProtokolSapmasi) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val experiment = project.experiments.find { it.id == experimentId } ?: return@launch
                experiment.sapmalar.add(sapma)
                updateProject(project)
                com.labmate.app.logic.AuditLogger.logAction(
                    getApplication(), project, auditKey,
                    "PROTOKOL_SAPMASI_EKLE", experiment.ad,
                    "Sapma kaydedildi: [${sapma.kategori}] ${sapma.aciklama.take(40)}"
                )
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) {
                    android.util.Log.e("LabMateViewModel", "Error adding deviation: ${e.message}", e)
                }
            }
        }
    }

    fun sapmaSil(projectId: String, experimentId: String, sapmaId: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val project = repository.getProjectById(projectId) ?: return@launch
                val experiment = project.experiments.find { it.id == experimentId } ?: return@launch
                val removed = experiment.sapmalar.removeIf { it.id == sapmaId }
                if (removed) {
                    updateProject(project)
                    com.labmate.app.logic.AuditLogger.logAction(
                        getApplication(), project, auditKey,
                        "PROTOKOL_SAPMASI_SIL", experiment.ad,
                        "Sapma silindi: $sapmaId"
                    )
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) {
                    android.util.Log.e("LabMateViewModel", "Error removing deviation: ${e.message}", e)
                }
            }
        }
    }

    fun createProject(name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val project = repository.createProject(name)
            AuditLogger.logAction(getApplication(), project, auditKey, "PROJE_OLUSTURMA", project.ad, "Yeni proje: ${project.ad}")
        }
    }

    fun addNotebookEntry(projectId: String): Int {
        val project = repository.getProjectById(projectId) ?: return -1
        val newNote = com.labmate.app.data.NotebookEntry(
            note = "",
            timestamp = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date()),
            yapanlar = listOf(),
            images = java.util.concurrent.CopyOnWriteArrayList(),
            procedures = java.util.concurrent.CopyOnWriteArrayList()
        )
        val updatedProject = project.copy(
            labNotebook = project.labNotebook.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { add(newNote) }
        )
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveProject(updatedProject)
        }
        return updatedProject.labNotebook.size - 1
    }

    fun addNotebookEntry(projectId: String, noteText: String, experimentId: String? = null): Int {
        val project = repository.getProjectById(projectId) ?: return -1
        val newNote = com.labmate.app.data.NotebookEntry(
            note = noteText,
            timestamp = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date()),
            yapanlar = listOf(),
            experimentId = experimentId,
            images = java.util.concurrent.CopyOnWriteArrayList(),
            procedures = java.util.concurrent.CopyOnWriteArrayList()
        )
        val updatedProject = project.copy(
            labNotebook = project.labNotebook.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { add(newNote) }
        )
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveProject(updatedProject)
        }
        return updatedProject.labNotebook.size - 1
    }

    fun addProcedure(projectId: String): Int {
        try {
            val project = repository.getProjectById(projectId) ?: return -1
            val newProc = com.labmate.app.data.Procedure(
                ad = "Yeni Prosedür",
                adimlar = "",
                malzemeler = java.util.concurrent.CopyOnWriteArrayList()
            )
            val updatedProject = project.copy(
                procedures = project.procedures.let { java.util.concurrent.CopyOnWriteArrayList(it) }.apply { add(newProc) }
            )
            updateProject(updatedProject)
            return updatedProject.procedures.size - 1
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("LabMateViewModel", "Error adding procedure: ${e.message}", e)
            return -1
        }
    }

    /**
     * Faz 10d — masaüstü `copy_prosedur_html` yazım yolu.
     *
     * Saf `kopyalamaCalistir` planı çıkarılır; her başarılı hedefe kopya
     * eklenir, proje diske kaydedilir ve `PROSEDUR_KOPYALANDI` audit kaydı
     * yazılır. Bir hedefte yazım hatası yalnız o hedefi `hata` sebebiyle
     * atlar — kalan hedeflere devam edilir (kısmi başarı, masaüstü ile aynı).
     */
    suspend fun proseduruProjelereKopyala(
        kaynakProjectId: String,
        kaynakProcedure: com.labmate.app.data.Procedure,
        hedefIdleri: List<String>,
        benimKimligim: com.labmate.app.logic.ProfileIdentity
    ): com.labmate.app.logic.ShareOutcome = withContext(Dispatchers.IO) {
        val tumProjeler = repository.projects.value
        val plan = com.labmate.app.logic.kopyalamaCalistir(
            kaynakProjectId = kaynakProjectId,
            kaynakProcedure = kaynakProcedure,
            hedefIdleri = hedefIdleri,
            tumProjeler = tumProjeler,
            benimKimligim = benimKimligim
        )
        val eklenen = ArrayList<com.labmate.app.logic.ShareTarget>(plan.eklenen.size)
        val atlanan = ArrayList(plan.atlanan)
        for (hedef in plan.eklenen) {
            try {
                val hedefProje = tumProjeler.find { it.id == hedef.projectId }
                    ?: throw IllegalStateException("hedef proje listede yok")
                val guncel = hedefProje.copy(
                    procedures = java.util.concurrent.CopyOnWriteArrayList(hedefProje.procedures)
                        .apply { add(hedef.kopya) }
                )
                if (!repository.saveProject(guncel)) {
                    throw IllegalStateException("proje kaydedilemedi")
                }
                AuditLogger.logAction(
                    getApplication(),
                    guncel,
                    auditKey,
                    com.labmate.app.logic.AUDIT_PROSEDUR_KOPYALANDI,
                    hedef.ad,
                    "'${kaynakProcedure.ad}' prosedürü '${hedef.ad}' olarak " +
                        "'${hedefProje.ad}' projesine kopyalandı"
                )
                eklenen.add(hedef)
            } catch (e: Exception) {
                val detay = e.toString()
                    .split(Regex("\\s+"))
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                    .take(120)
                    .ifEmpty { e.javaClass.simpleName }
                atlanan.add(com.labmate.app.logic.Skipped(hedef.projectId, com.labmate.app.logic.ShareSebep.HATA, detay))
            }
        }
        com.labmate.app.logic.ShareOutcome(eklenen, atlanan)
    }

    fun addFileComment(projectId: String, fileId: String, content: String, row: Int? = null, col: Int? = null, mentions: List<String> = emptyList()) {
        val project = repository.getProjectById(projectId) ?: return
        val file = project.dosyalar.find { it.id == fileId } ?: return
        
        val newComment = com.labmate.app.data.FileComment(
            content = content,
            row = row,
            col = col,
            mentions = mentions.let { java.util.concurrent.CopyOnWriteArrayList(it) }
        )
        
        val updatedComments = java.util.concurrent.CopyOnWriteArrayList(file.comments + newComment)
        val updatedFile = file.copy(comments = updatedComments)
        val updatedFiles = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar.map { if (it.id == file.id) updatedFile else it })
        val updatedProject = project.copy(dosyalar = updatedFiles)
        
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveProject(updatedProject)
        }
        
        // Mock notification logic
        mentions.forEach { user ->
            println("Notification sent to $user: New comment on ${file.name}")
        }
    }

    fun resolveComment(projectId: String, fileId: String, commentId: String) {
        val project = repository.getProjectById(projectId) ?: return
        val file = project.dosyalar.find { it.id == fileId } ?: return
        val comment = file.comments.find { it.id == commentId } ?: return
        
        val updatedComment = comment.copy(isResolved = true)
        val updatedComments = java.util.concurrent.CopyOnWriteArrayList(file.comments.map { if (it.id == comment.id) updatedComment else it })
        val updatedFile = file.copy(comments = updatedComments)
        val updatedFiles = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar.map { if (it.id == file.id) updatedFile else it })
        val updatedProject = project.copy(dosyalar = updatedFiles)
        
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveProject(updatedProject)
        }
    }

    fun addTagToFile(projectId: String, fileId: String, tag: String) {
        val project = repository.getProjectById(projectId) ?: return
        val file = project.dosyalar.find { it.id == fileId } ?: return
        if (!file.tags.contains(tag)) {
            val updatedTags = java.util.concurrent.CopyOnWriteArrayList(file.tags + tag)
            val updatedFile = file.copy(tags = updatedTags)
            val updatedFiles = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar.map { if (it.id == file.id) updatedFile else it })
            val updatedProject = project.copy(dosyalar = updatedFiles)
            viewModelScope.launch(Dispatchers.IO) {
                repository.saveProject(updatedProject)
            }
        }
    }

    fun removeTagFromFile(projectId: String, fileId: String, tag: String) {
        val project = repository.getProjectById(projectId) ?: return
        val file = project.dosyalar.find { it.id == fileId } ?: return
        if (file.tags.contains(tag)) {
            val updatedTags = java.util.concurrent.CopyOnWriteArrayList(file.tags - tag)
            val updatedFile = file.copy(tags = updatedTags)
            val updatedFiles = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar.map { if (it.id == file.id) updatedFile else it })
            val updatedProject = project.copy(dosyalar = updatedFiles)
            viewModelScope.launch(Dispatchers.IO) {
                repository.saveProject(updatedProject)
            }
        }
    }

    fun addRelatedFile(projectId: String, fileId: String, relatedFileId: String) {
        val project = repository.getProjectById(projectId) ?: return
        val file = project.dosyalar.find { it.id == fileId } ?: return
        if (fileId != relatedFileId && !file.relatedFileIds.contains(relatedFileId)) {
            val updatedRelatedIds = java.util.concurrent.CopyOnWriteArrayList(file.relatedFileIds + relatedFileId)
            val updatedFile = file.copy(relatedFileIds = updatedRelatedIds)
            val updatedFiles = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar.map { if (it.id == file.id) updatedFile else it })
            val updatedProject = project.copy(dosyalar = updatedFiles)
            viewModelScope.launch(Dispatchers.IO) {
                repository.saveProject(updatedProject)
            }
        }
    }

    fun removeRelatedFile(projectId: String, fileId: String, relatedFileId: String) {
        val project = repository.getProjectById(projectId) ?: return
        val file = project.dosyalar.find { it.id == fileId } ?: return
        if (file.relatedFileIds.contains(relatedFileId)) {
            val updatedRelatedIds = java.util.concurrent.CopyOnWriteArrayList(file.relatedFileIds - relatedFileId)
            val updatedFile = file.copy(relatedFileIds = updatedRelatedIds)
            val updatedFiles = java.util.concurrent.CopyOnWriteArrayList(project.dosyalar.map { if (it.id == file.id) updatedFile else it })
            val updatedProject = project.copy(dosyalar = updatedFiles)
            viewModelScope.launch(Dispatchers.IO) {
                repository.saveProject(updatedProject)
            }
        }
    }

    suspend fun checkFileLock(fileName: String, parentFolderId: String?): Boolean {
        return driveManager.isFileLockedOnDrive(fileName, parentFolderId)
    }
}
