package com.labmate.app.data

import android.content.Context
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.labmate.app.logic.DriveApi
import com.labmate.app.logic.DriveProjectFileNames
import com.labmate.app.logic.DriveProjectSync
import com.labmate.app.logic.DriveSyncResult
import com.labmate.app.logic.EncryptionManager
import com.labmate.app.logic.EnvanterDriveHedef
import com.labmate.app.logic.EnvanterDriveHedefleri
import com.labmate.app.logic.EnvanterPaylasimRef
import com.labmate.app.logic.KatilimKodu
import com.labmate.app.logic.KeySyncManager
import com.labmate.app.logic.ZarfCozme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey

/** Madde 11 — düzenek etiketinin türü (kuyu/tüp adı, satır adı, sütun adı). */
enum class SetupEtiketTuru {
    /** Kuyu/tüp adı: MICROPLATE'de `wells["A1"].name` (anahtar değişmez), TUBERACK'te tüp adı, BOTTLE'da şişe adı. */
    KUYU,
    /** Satır adı: `rowLabels["A"]`. */
    SATIR,
    /** Sütun adı: `colLabels["1"]`. */
    SUTUN
}

class LabMateRepository(private val context: Context) {
    private val gson = Gson()
    private val saveMutex = Mutex()
    private val projectsDir = File(context.filesDir, "projects").apply { mkdirs() }
    private val uploadsDir = File(context.filesDir, "uploads").apply { mkdirs() }.absolutePath

    private val masterKey by lazy {
        val hasStrongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        if (hasStrongBox) {
            try {
                MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .setRequestStrongBoxBacked(true)
                    .build()
            } catch (e: Exception) {
                MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
            }
        } else {
            MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
        }
    }

    private val projectFileLoader by lazy { ProjectFileLoader(context, gson, masterKey) }

    // ── Envanter (Faz 4a) ───────────────────────────────────────────────────
    // Drive senkronu asenkron calisir; UI katmani Dispatchers.IO ile sarar.
    private val driveManager by lazy { com.labmate.app.logic.DriveManager(context) }
    private val keySyncManager by lazy { KeySyncManager(context) }

    @Volatile
    private var driveProjectSyncInstance: DriveProjectSync? = null
    private val envanterDurumKilit = Any()
    private val envanterBildirimScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var envanterPushGorevi: Job? = null
    @Volatile private var envanterYazimSirasi = false
    @Volatile private var envanterDurumDegeri = EnvanterDurum()

    /**
     * Faz 20 (FD-2): envanter Drive senkronu [DriveApi] uzerinden calisir.
     *
     * Varsayilan `null` → production'da `driveManager`. Testler [setEnvDriveApiForTest]
     * ile sahte istemci enjekte eder; bu durumda `ensureReady()` (oturum kontrolu)
     * atlanir, boylece hedef eslesmesi ag/oturum olmadan dogrulanir.
     */
    @Volatile private var envDriveApi: DriveApi? = null

    /** Proje diske kaydedildiğinde (saveProject) otomatik Drive senkronunu tetiklemek için geri çağırım. */
    @Volatile var onProjectSaved: ((String) -> Unit)? = null

    internal fun setEnvDriveApiForTest(api: DriveApi?) {
        envDriveApi = api
    }

    @Volatile private var joinDriveApi: DriveApi? = null

    internal fun setJoinDriveApiForTest(api: DriveApi?) {
        joinDriveApi = api
    }

    private fun joinDrive(): DriveApi = joinDriveApi ?: driveManager

    private fun envDrive(): DriveApi = envDriveApi ?: driveManager

    private fun envDriveHazir(): Boolean = envDriveApi != null || driveManager.ensureReady()

    private val _projects = MutableStateFlow<List<Project>>(emptyList())
    val projects: StateFlow<List<Project>> = _projects.asStateFlow()

    private val _envanterVersiyon = MutableStateFlow(0L)
    val envanterVersiyon: StateFlow<Long> = _envanterVersiyon.asStateFlow()

    private val _envanterHata = MutableStateFlow<String?>(null)
    val envanterHata: StateFlow<String?> = _envanterHata.asStateFlow()

    var currentUserEmail: String? = null

    init {
        // Envanter deposunu hazirla ve degisiklik bildirimini debounce'lu Drive
        // push'una bagla (masaustu `_env_sync_timer.start(800)` karsiligi).
        try {
            com.labmate.app.logic.InventoryStore.init(context)
            com.labmate.app.logic.InventoryStore.onDegisiklik = { envanterDegistiginde() }
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) {
                Log.w(TAG, "Envanter deposu hazirlanamadi", e)
            }
        }

        // Pre-warm MasterKey in background to avoid blocking the first data access
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                masterKey
            } catch (e: Exception) {}
        }

        // Widget onbellegi: proje listesindeki HER degisiklik (kaydet, senkron,
        // birlestirme, silme) widget'lara yansisin; tek tek cagri noktalarina
        // bagimli kalinmaz. Ilk bos deger atlanir (soguk acilista onbellegi silmesin).
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            _projects
                .drop(1)
                .debounce(400)
                .collect { widgetOnbelleciGuncelle() }
        }
    }

    /**
     * Envanter durum anlik goruntusu — masaustu `_env_durum_al` karsiligi.
     * Anahtarlar: `senkron`, `son_esitleme`, `offline`, `arka_plan`.
     */
    data class EnvanterDurum(
        val senkron: Boolean = false,
        val sonEsitleme: String? = null,
        val offline: Boolean = false,
        val arkaPlan: Boolean = false
    )

    /** Envanter dosya kok dizini (ENV_ROOT) — `filesDir/envanter`. */
    fun inventoryRoot(): java.io.File = com.labmate.app.logic.InventoryStore.envRoot()

    fun envanterDurum(): EnvanterDurum = envanterDurumDegeri

    private fun envanterDurumYaz(f: (EnvanterDurum) -> EnvanterDurum) {
        synchronized(envanterDurumKilit) { envanterDurumDegeri = f(envanterDurumDegeri) }
    }

    private fun envanterHataMesaji(cekme: String?, yukleme: String?): String {
        val nedenler = listOfNotNull(cekme, yukleme).map { it.trim() }.filter { it.isNotEmpty() }
        return if (nedenler.isEmpty()) {
            ENVANTER_CEKILEMEDI_UYARISI
        } else {
            "Envanter eşitleme hatası: " + nedenler.joinToString(" / ")
        }
    }

    /** Yerel envanter yazildiktan 800 ms sonra Drive'a push tetikler (debounce). */
    private fun envanterDegistiginde() {
        _envanterVersiyon.value = _envanterVersiyon.value + 1
        if (envanterYazimSirasi) return
        envanterPushGorevi?.cancel()
        envanterPushGorevi = envanterBildirimScope.launch {
            delay(ENV_PUSH_GECIKME_MS)
            try {
                esitleEnvanter()
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) {
                    Log.w(TAG, "Envanter debounce push basarisiz", e)
                }
            }
        }
    }

    /**
     * Envanteri Drive ile esitler: once cek/birlestir, sonra yukle
     * (masaustu `_esitle_envanter_calistir` sirasi).
     *
     * **Faz 20 — hata dayanikliligi:** iki yon bagimsizdir. Cekme hatasi yuku
     * durdurmaz, yuku hatasi cekilmis veriyi geri aldirtmez. Masaustu ilk hatada
     * `return` ile ikinci adimi iptal eder (`backend_web.py:797-811`); Android
     * her iki yonu de deneyip yalnizca **ikisi birden** basarisizsa offline
     * isaretler (bilincli fark — §4.7).
     */
    suspend fun esitleEnvanter(): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!com.labmate.app.logic.InventoryStore.envRoot().exists()) {
            try {
                com.labmate.app.logic.InventoryStore.init(context)
            } catch (_: Exception) {
            }
            if (!com.labmate.app.logic.InventoryStore.envRoot().exists()) {
                _envanterHata.value = "Envanter eşitleme hatası: yerel envanter klasörü oluşturulamadı"
                return@withContext false
            }
        }
        if (!envDriveHazir()) {
            envanterDurumYaz { it.copy(offline = true) }
            _envanterHata.value = ENVANTER_CEKILEMEDI_UYARISI
            return@withContext false
        }
        synchronized(envanterDurumKilit) {
            val d = envanterDurumDegeri
            if (d.senkron || d.arkaPlan) return@withContext false
            envanterDurumDegeri = d.copy(senkron = true, offline = false)
        }
        try {
            var cekildi = false
            var cekmeTamam = false
            var cekmeHata: String? = null
            try {
                cekildi = syncInventoryFromDrive()
                cekmeTamam = true
            } catch (e: Exception) {
                cekmeHata = e.message?.trim()?.takeIf { it.isNotEmpty() }
                if (com.labmate.app.BuildConfig.DEBUG) {
                    Log.w(TAG, "Envanter cekme hatasi (yukleme surecek)", e)
                }
            }

            var yukleme: EnvanterYuklemeSonucu? = null
            var yuklemeTamam = false
            var yuklemeHata: String? = null
            try {
                val sonuc = syncInventoryToDrive()
                yukleme = sonuc
                yuklemeTamam = !(sonuc.toplam > 0 && sonuc.basarili == 0)
                if (!yuklemeTamam) {
                    yuklemeHata = "Drive kökü bulunamadı veya dosyalar yüklenemedi (${sonuc.basarili}/${sonuc.toplam})"
                }
            } catch (e: Exception) {
                yuklemeHata = e.message?.trim()?.takeIf { it.isNotEmpty() }
                if (com.labmate.app.BuildConfig.DEBUG) {
                    Log.w(TAG, "Envanter yukleme hatasi", e)
                }
            }

            if (cekildi) {
                _envanterVersiyon.value = _envanterVersiyon.value + 1
            }

            when {
                cekmeTamam && yuklemeTamam -> {
                    envanterDurumYaz { it.copy(offline = false, sonEsitleme = simdiIso()) }
                    _envanterHata.value = null
                    cekildi || (yukleme?.basarili ?: 0) > 0
                }
                cekmeTamam || yuklemeTamam -> {
                    // Kisismi basari: Drive'a erisildi ama tek yon tamamlanamadi;
                    // sonEsitleme bir onceki **tam** esitlemede kalir.
                    envanterDurumYaz { it.copy(offline = false) }
                    _envanterHata.value = envanterHataMesaji(cekmeHata, yuklemeHata)
                    cekildi || (yukleme?.basarili ?: 0) > 0
                }
                else -> {
                    envanterDurumYaz { it.copy(offline = true, sonEsitleme = null) }
                    _envanterHata.value = envanterHataMesaji(cekmeHata, yuklemeHata)
                    false
                }
            }
        } finally {
            envanterDurumYaz { it.copy(senkron = false) }
            _envanterVersiyon.value = _envanterVersiyon.value + 1
        }
    }

    data class EnvanterYuklemeSonucu(val basarili: Int, val toplam: Int)

    /**
     * Proje JSON'larindaki `envanter_paylasim` ref'leri — masaustu
     * `_env_paylasim_refleri` (`backend_web.py:592-606`) portu.
     *
     * Alan Android bilesen modelinde yok (kök extras'inda korunur); ref'ler
     * **dosyadan** okunur, bellekteki proje listesine bagimli degildir.
     * Masaustu PMK'li `.enc` dosyalari cozulmeden atlanir.
     */
    internal fun envanterPaylasimRefleri(): List<EnvanterPaylasimRef> {
        val sonuc = LinkedHashMap<String, EnvanterPaylasimRef>()
        // 1) Bellekteki okunabilir projelerin extras'indan oku (sifreli disk dosyalarini da kapsar)
        for (p in _projects.value) {
            if (p.id.isBlank()) continue
            val ref = EnvanterDriveHedefleri.refOku(
                p.getExtra()[EnvanterDriveHedefleri.ALAN],
                p.id,
            ) ?: continue
            sonuc[ref.pid] = ref
        }
        // 2) Diskteki duz JSON proje dosyalarindan oku (bellek listesine bagimli kalmamak icin)
        val dosyalar = projectsDir.listFiles { _, ad ->
            ad.startsWith("LM_Project_") && ad.endsWith(".json")
        } ?: return sonuc.values.toList()
        for (dosya in dosyalar.sortedBy { it.name }) {
            try {
                val pid = ProjectFileLoader.extractProjectId(dosya)
                val ref = EnvanterDriveHedefleri.refOku(
                    dosya.readText(Charsets.UTF_8),
                    pid,
                ) ?: continue
                sonuc[ref.pid] = ref
            } catch (e: Exception) {
                // Okunamayan proje JSON'u paylasim hedefini dusurmez; kendi agac yine islenir.
                if (com.labmate.app.BuildConfig.DEBUG) {
                    Log.w(TAG, "envanter_paylasim okunamadi: ${dosya.name}", e)
                }
            }
        }
        return sonuc.values.toList()
    }

    /**
     * Paylaşılan bir proje `DriveProjectSync` ile otomatik keşfedildiğinde veya
     * `envanter_ref.json` sonradan eklendiğinde proje JSON'unda `envanter_paylasim`
     * alanı eksik kalabilir. Bu yardımcı, `shared_drive_folder_id` bilinen ama
     * henüz `envanter_paylasim` kaydı olmayan projelerin Drive klasöründeki
     * `envanter_ref.json` dosyasını kontrol eder ve bulursa hem dönüş listesine
     * hem de proje extras'ına/dosyasına işler.
     */
    private suspend fun eksikEnvanterRefleriniTamamla(
        drive: DriveApi,
        mevcutRefler: List<EnvanterPaylasimRef>,
    ): List<EnvanterPaylasimRef> {
        val sonuc = LinkedHashMap<String, EnvanterPaylasimRef>()
        for (r in mevcutRefler) {
            if (r.pid.isNotBlank()) sonuc[r.pid] = r
        }

        val adayKlasorler = LinkedHashMap<String, String>()
        for (p in _projects.value) {
            val sfid = p.sharedDriveFolderId?.trim().orEmpty()
            if (p.id.isNotBlank() && sfid.isNotEmpty() && !sonuc.containsKey(p.id)) {
                adayKlasorler[p.id] = sfid
            }
        }
        projectsDir.listFiles { _, ad ->
            ad.startsWith("LM_Project_") && ad.endsWith(".json")
        }?.forEach { dosya ->
            val pid = ProjectFileLoader.extractProjectId(dosya)
            if (pid.isNotBlank() && !sonuc.containsKey(pid) && !adayKlasorler.containsKey(pid)) {
                try {
                    val kok = com.google.gson.JsonParser.parseString(dosya.readText(Charsets.UTF_8))
                        .takeIf { it.isJsonObject }?.asJsonObject
                    val sfid = kok?.get("shared_drive_folder_id")
                        ?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    if (sfid.isNotEmpty()) adayKlasorler[pid] = sfid
                } catch (_: Exception) {
                }
            }
        }

        for ((pid, sfid) in adayKlasorler) {
            try {
                val envRefId = drive.findFileByName("envanter_ref.json", sfid) ?: continue
                val bytes = drive.downloadFileToByteArray(envRefId) ?: continue
                val envRefObj = com.google.gson.JsonParser.parseString(String(bytes, Charsets.UTF_8))
                    .takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val paylasimObj = JsonObject().apply {
                    envRefObj.get("lab_klasor_id")?.takeIf { it.isJsonPrimitive }
                        ?.let { addProperty("lab_klasor_id", it.asString) }
                    envRefObj.get("proje_klasor_id")?.takeIf { it.isJsonPrimitive }
                        ?.let { addProperty("proje_klasor_id", it.asString) }
                    envRefObj.get("envanter_kok_id")?.takeIf { it.isJsonPrimitive }
                        ?.let { addProperty("envanter_kok_id", it.asString) }
                }
                val ref = EnvanterDriveHedefleri.refOku(paylasimObj, pid) ?: continue
                sonuc[pid] = ref
                // Bellekteki ve diskteki projeye de kaydet ki sonraki sefer tekrar indirilmesin
                getProjectById(pid)?.let { proje ->
                    proje.setExtra(EnvanterDriveHedefleri.ALAN, paylasimObj)
                }
                val dosya = File(projectsDir, "LM_Project_$pid.json")
                if (dosya.isFile) {
                    try {
                        val kok = com.google.gson.JsonParser.parseString(dosya.readText(Charsets.UTF_8))
                            .takeIf { it.isJsonObject }?.asJsonObject
                        if (kok != null && !kok.has(EnvanterDriveHedefleri.ALAN)) {
                            kok.add(EnvanterDriveHedefleri.ALAN, paylasimObj)
                            dosya.writeText(kok.toString(), Charsets.UTF_8)
                        }
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
            }
        }
        return sonuc.values.toList()
    }

    /**
     * `envanter` kok klasorunu bulur: once kendi agac
     * (`LabMate_Projects/envanter`), bulunamazsa `envanter_paylasim.envanter_kok_id`
     * (masaustunun paylastigi kok — §5.1 K6-1'de `drive.file` kapsamı kendi
     * klasorunu goremezse tek ulasilabilir nokta).
     */
    private suspend fun envanterKokBul(drive: DriveApi, refler: List<EnvanterPaylasimRef>): String? {
        val kendi = try {
            drive.getOrCreateRootFolder()?.let { klasorBulVeyaOlustur(drive, it, "envanter") }
        } catch (e: Exception) {
            null
        }
        if (kendi != null) return kendi
        return EnvanterDriveHedefleri.kokIdleri(refler).firstOrNull()
    }

    /**
     * Cekme (pull) icin tum olasi `envanter` kok klasorlerini dondurur.
     * Kendi `LabMate_Projects/envanter` (varsa, bos klasor olusturmadan) +
     * `envanter_paylasim.envanter_kok_id` adaylari birlikte taranir.
     *
     * Not: Eski surum tarafindan yanlislikla 0-baytlik dosya olarak yuklenmis
     * sahte `"envanter"` kayitlarina takilmamak icin once `listSubfolders` ile
     * gercek klasorler aranir; bulunamazsa `findFileByName` yedek olarak denenir.
     */
    private suspend fun envanterCekmeKokleriBul(drive: DriveApi, refler: List<EnvanterPaylasimRef>): List<String> {
        val kokler = LinkedHashSet<String>()
        val kendiRoot = try {
            drive.getOrCreateRootFolder()
        } catch (e: Exception) {
            null
        }
        if (kendiRoot != null) {
            try {
                val altKlasorler = drive.listSubfolders(kendiRoot)
                    ?.filter { it.name.trim() == "envanter" && it.id.isNotBlank() }
                    ?.map { it.id.trim() }
                    .orEmpty()
                if (altKlasorler.isNotEmpty()) {
                    kokler.addAll(altKlasorler)
                } else {
                    drive.findFileByName("envanter", kendiRoot)?.let { kokler.add(it) }
                }
            } catch (_: Exception) {
            }
        }
        for (kokId in EnvanterDriveHedefleri.kokIdleri(refler)) {
            kokler.add(kokId)
        }
        // Eger hicbir mevcut envanter koku bulunamadiysa ve kendiRoot varsa (eski davranis uyumu)
        if (kokler.isEmpty() && kendiRoot != null) {
            try {
                klasorBulVeyaOlustur(drive, kendiRoot, "envanter")?.let { kokler.add(it) }
            } catch (_: Exception) {
            }
        }
        return kokler.toList()
    }

    /** Yerelde bilinen tum proje kimliklerini (InventoryStore + bellekteki projeler + diskteki proje dosyalari) toplar. */
    private fun bilinenProjeIdleri(): Set<String> {
        val pidler = LinkedHashSet<String>()
        for (hedef in com.labmate.app.logic.InventoryStore.yerelHedefler()) {
            if (hedef != com.labmate.app.logic.InventoryStore.KAPSAM_LAB && hedef.isNotBlank()) {
                pidler.add(hedef)
            }
        }
        for (p in _projects.value) {
            if (p.id.isNotBlank()) pidler.add(p.id)
        }
        projectsDir.listFiles { _, ad ->
            ad.startsWith("LM_Project_") && (ad.endsWith(".json") || ad.endsWith(".json.enc"))
        }?.forEach { dosya ->
            val pid = ProjectFileLoader.extractProjectId(dosya)
            if (pid.isNotBlank()) pidler.add(pid)
        }
        return pidler
    }

    /**
     * Yerel envanteri Drive'a yukler — masaustu `_env_remote_yukle` portu
     * (`backend_web.py:730-778`).
     *
     * Klasor duzeni: `<root>/envanter/{lab|projeler/<pid>}/envanter.json`,
     * dosya adi her hedefte `envanter.json`.
     *
     * **Faz 20 (FD-2):** `envanter_paylasim` ref'leri de hedefe girer —
     * `lab_klasor_id` -> yerel `lab` (`kapsam: "lab"`), `proje_klasor_id` ->
     * yerel `<pid>`; kendi hedefler **once**, paylasim sonrasi, ayni Drive
     * klasorune tek yazim (`pushPlani` = masadaki `gorulen` dedup'u).
     * Ref yoksa/erisilemezse kendi agac fallback olarak kalir.
     *
     * DriveManager'da alt klasor listeleme API'si oldugunden kendi agacta
     * yalnizca yerel hedefler (`yerelHedefler()`) islenir — masaustunun
     * `_env_drive_alt_klasorler` ile uzaktaki tum proje klasorlerini cekmesi
     * Android'de yok (§4.7 bilincli fark).
     */
    suspend fun syncInventoryToDrive(): EnvanterYuklemeSonucu =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val drive = envDrive()
            if (!envDriveHazir()) return@withContext EnvanterYuklemeSonucu(0, 0)
            envanterYazimSirasi = true
            try {
                val refler = eksikEnvanterRefleriniTamamla(drive, envanterPaylasimRefleri())
                val yerelHedefler = com.labmate.app.logic.InventoryStore.yerelHedefler()
                val envKok = envanterKokBul(drive, refler)

                var kurulumBasarisiz = 0
                val kendiHedefler = ArrayList<EnvanterDriveHedef>()
                if (envKok != null) {
                    for (hedef in yerelHedefler) {
                        if (com.labmate.app.logic.InventoryStore.yerelIcerik(hedef) == null) continue
                        val parent = try {
                            if (hedef == com.labmate.app.logic.InventoryStore.KAPSAM_LAB) {
                                klasorBulVeyaOlustur(drive, envKok, "lab")
                            } else {
                                val projelerKok = klasorBulVeyaOlustur(drive, envKok, "projeler")
                                if (projelerKok == null) null
                                else klasorBulVeyaOlustur(drive, projelerKok, hedef)
                            }
                        } catch (e: Exception) {
                            null
                        }
                        if (parent == null) {
                            kurulumBasarisiz++
                        } else {
                            kendiHedefler.add(EnvanterDriveHedef(parent, hedef))
                        }
                    }
                } else {
                    // Masaustu: envanter kok klasoru hazirlanamazsa kendi hedeflerin
                    // tamami kurulumBasarisiz sayilir, paylasim hedefleri yine yazilir.
                    kurulumBasarisiz = yerelHedefler.count {
                        com.labmate.app.logic.InventoryStore.yerelIcerik(it) != null
                    }
                }

                val paylasimHedefler = EnvanterDriveHedefleri.paylasimHedefleri(refler)
                    .filter { com.labmate.app.logic.InventoryStore.yerelIcerik(it.yerelHedef) != null }

                val plan = EnvanterDriveHedefleri.pushPlani(kendiHedefler, paylasimHedefler)
                val toplam = plan.size + kurulumBasarisiz
                var basarili = 0
                for ((parent, hedef) in plan) {
                    val icerik = com.labmate.app.logic.InventoryStore.yerelIcerik(hedef) ?: continue
                    if (envanterJsonYukle(drive, parent, icerik)) basarili++
                }
                EnvanterYuklemeSonucu(basarili, toplam)
            } finally {
                envanterYazimSirasi = false
            }
        }

    /**
     * Drive'daki envanteri ceker ve yerelde LWW ile birlestirir —
     * masaustu `_env_remote_cek_ve_birlestir` portu
     * (`backend_web.py:622-661, 718-728`).
     *
     * Iki kaynak grubu islenir: (1) kendi agac, (2) `envanter_paylasim`
     * klasorleri. Kayit birlestirme `InventoryStore.uzaktanBirlestir`
     * (`eid` bazli union + `guncelleme`/`silindi` LWW) ile yapilir.
     * Degisiklik olursa true doner.
     *
     * Kendi agactaki indirme hatasi yukariya yayilir (masaustu parite);
     * paylasim kaynaklarindaki hata tek tek loglanip atlanir (`:642-660`).
     */
    suspend fun syncInventoryFromDrive(): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val drive = envDrive()
            if (!envDriveHazir()) return@withContext false
            envanterYazimSirasi = true
            try {
                val refler = eksikEnvanterRefleriniTamamla(drive, envanterPaylasimRefleri())

                val kendiKaynaklar = ArrayList<EnvanterDriveHedef>()
                val envKokler = envanterCekmeKokleriBul(drive, refler)
                val bilinenPidler = bilinenProjeIdleri()
                for (envKok in envKokler) {
                    val envAltKlasorler = try {
                        drive.listSubfolders(envKok)
                    } catch (_: Exception) {
                        null
                    }
                    val labKlasorleri = envAltKlasorler
                        ?.filter { it.name.trim() == "lab" && it.id.isNotBlank() }
                        ?.map { it.id.trim() }
                        .orEmpty()
                    if (labKlasorleri.isNotEmpty()) {
                        for (labId in labKlasorleri) {
                            kendiKaynaklar.add(EnvanterDriveHedef(labId, com.labmate.app.logic.InventoryStore.KAPSAM_LAB))
                        }
                    } else {
                        drive.findFileByName("lab", envKok)?.let {
                            kendiKaynaklar.add(EnvanterDriveHedef(it, com.labmate.app.logic.InventoryStore.KAPSAM_LAB))
                        }
                    }

                    val projelerKokleri = envAltKlasorler
                        ?.filter { it.name.trim() == "projeler" && it.id.isNotBlank() }
                        ?.map { it.id.trim() }
                        .orEmpty()
                        .ifEmpty {
                            listOfNotNull(drive.findFileByName("projeler", envKok))
                        }
                    for (projelerKok in projelerKokleri) {
                        val altKlasorler = try {
                            drive.listSubfolders(projelerKok)
                        } catch (_: Exception) {
                            null
                        }
                        if (altKlasorler != null) {
                            for (klasor in altKlasorler) {
                                val pid = klasor.name.trim()
                                val kid = klasor.id.trim()
                                if (pid.isNotEmpty() && kid.isNotEmpty() && pid != com.labmate.app.logic.InventoryStore.KAPSAM_LAB) {
                                    kendiKaynaklar.add(EnvanterDriveHedef(kid, pid))
                                }
                            }
                        }
                        for (hedef in bilinenPidler) {
                            if (hedef == com.labmate.app.logic.InventoryStore.KAPSAM_LAB) continue
                            drive.findFileByName(hedef, projelerKok)?.let {
                                kendiKaynaklar.add(EnvanterDriveHedef(it, hedef))
                            }
                        }
                    }
                }

                var degisti = false
                for (kaynak in kendiKaynaklar.distinct()) {
                    val uzak = envanterJsonIndir(drive, kaynak.klasorId) ?: continue
                    if (uzak.isEmpty()) continue
                    if (com.labmate.app.logic.InventoryStore.uzaktanBirlestir(kaynak.yerelHedef, uzak)) {
                        degisti = true
                    }
                }

                for (kaynak in EnvanterDriveHedefleri.paylasimHedefleri(refler).distinct()) {
                    val uzak = try {
                        envanterJsonIndir(drive, kaynak.klasorId)
                    } catch (e: Exception) {
                        if (com.labmate.app.BuildConfig.DEBUG) {
                            Log.w(TAG, "Envanter paylasim kaynagi cekilemedi (${kaynak.klasorId})", e)
                        }
                        null
                    } ?: continue
                    if (uzak.isEmpty()) continue
                    if (com.labmate.app.logic.InventoryStore.uzaktanBirlestir(kaynak.yerelHedef, uzak)) {
                        degisti = true
                    }
                }
                degisti
            } finally {
                envanterYazimSirasi = false
            }
        }

    /** `<parent>/envanter.json` dosyasini olusturur veya gunceller. */
    private suspend fun envanterJsonYukle(api: DriveApi, parentId: String, icerik: ByteArray): Boolean {
        val mevcut = api.findFileByName("envanter.json", parentId)
        return if (mevcut != null) {
            api.updateFileContent(mevcut, icerik, "application/json")
        } else {
            api.uploadFile("envanter.json", icerik, "application/json", parentId) != null
        }
    }

    /**
     * `<parent>/envanter.json` icindeki `kayitlar[]` listesini indirir.
     *
     * Dosya **yoksa** `null` (masaustu `_env_drive_json_indir`: bos liste → None);
     * dosya **var ama indirilemiyorsa** hata firlatir (masaustunun
     * "envanter dosyasi indirilemedi" paritesi) — boylece cekme hatasi
     * gorunur kalir ve `esitleEnvanter` kismi-basari durumunu ayirt edebilir.
     */
    private suspend fun envanterJsonIndir(api: DriveApi, parentId: String): List<Map<String, Any?>>? {
        val driveId = api.findFileByName("envanter.json", parentId) ?: return null
        val bytes = api.downloadFileToByteArray(driveId)
            ?: throw IllegalStateException("envanter.json indirilemedi (parentId=$parentId)")
        return com.labmate.app.logic.InventoryStore.iceriktenOku(String(bytes, Charsets.UTF_8))
    }

    private suspend fun klasorBulVeyaOlustur(api: DriveApi, parentId: String, ad: String): String? {
        api.listSubfolders(parentId)?.firstOrNull { it.name == ad }?.id?.let { return it }
        return api.uploadFile(ad, ByteArray(0), "application/vnd.google-apps.folder", parentId)
    }

    private fun simdiIso(): String =
        java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)

    companion object {
        private const val TAG = "LabMateRepository"

        private const val ENVANTER_CEKILEMEDI_UYARISI =
            "Envanter Drive'dan çekilemedi — Drive bağlantısını ve LabMate_Projects/envanter klasörünü kontrol edin."

        /** Masaustu `_env_sync_timer.start(800)` karsiligi. */
        private const val ENV_PUSH_GECIKME_MS = 800L

        /** Parola kanıtı taramasında okunacak azami dosya boyutu (16 MB). */
        private const val MAX_PASSWORD_PROOF_BYTES = 16L * 1024 * 1024

        /** Parola kanıtı için en fazla kaç dosya denenir (Argon2 maliyeti nedeniyle). */
        private const val PASSWORD_PROOF_CANDIDATE_LIMIT = 3

        /**
         * Proje dosyalarını seçer (9b-2): `.json` her zaman `.json.enc`'nin
         * üstündedir; aynı tercih içinde en yeni `mtime` kazanır.
         * Hem `LM_Project_*.json` hem de masaüstü PMK çıktısı olan
         * `LM_Project_*.json.enc` adaydır — `.enc` listelenmezse kullanıcı
         * dosyayı "kayboldu" sanır.
         */
        fun selectProjectFiles(files: Array<File>): List<File> =
            files
                .filter { !it.isDirectory }
                .groupBy { ProjectFileLoader.extractProjectId(it) }
                .map { (_, group) ->
                    group.sortedWith(
                        compareByDescending<File> { if (it.name.endsWith(".json")) 1 else 0 }
                            .thenByDescending { it.lastModified() }
                    ).first()
                }
    }

    /**
     * Proje listesi her guncellendiginde widget onbellegini tazeler ve
     * widget'lari bilgilendirir. Copy-on-write uyumlu: akistaki mevcut
     * `_projects.value` snapshot'i okunur, asla yerinde mutate edilmez.
     * Hata yutulur; repository akisini asla dusurmez.
     */
    internal fun widgetOnbelleciGuncelle() {
        try {
            val profilAdi = runCatching {
                com.labmate.app.logic.unvaniTemizle(
                    com.labmate.app.logic.displayName(
                        com.labmate.app.logic.preferences.SettingsManager(context).profilOku()
                    ) ?: ""
                )
            }.getOrNull()
            val liste = _projects.value
            // Parola/anahtar henuz cozulmediyse projeler "okunamaz" yer tutucu
            // olarak gelir; bu durumda iyi onbellegi bos listeyle EZME.
            val kilitli = liste.isNotEmpty() && liste.none { it.isReadable }
            if (!kilitli) {
                val veri = com.labmate.app.widget.WidgetCache.build(liste, currentUserEmail, profilAdi)
                com.labmate.app.widget.WidgetCache.yazIcerik(context, veri)
            }
            com.labmate.app.widget.WidgetUpdater.updateWidgets(context)
        } catch (e: Exception) {
            // Best-effort: widget onbellegi repository akisini asla dusurmez.
        }
    }

    suspend fun refreshProjects() = withContext(Dispatchers.IO) {
        val files = projectsDir.listFiles { _, name ->
            name.startsWith("LM_Project_") &&
                (name.endsWith(".json") || name.endsWith(".json.enc"))
        }
        if (files == null) {
            if (com.labmate.app.BuildConfig.DEBUG) {
                Log.e(TAG, "Proje dizini listelenemedi; mevcut liste korunuyor.")
            }
            return@withContext
        }
        val candidates = selectProjectFiles(files)
        if (candidates.isEmpty()) {
            _projects.value = emptyList()
            widgetOnbelleciGuncelle()
            return@withContext
        }

        // Sort files by last modified descending
        val sortedFiles = candidates.sortedByDescending { it.lastModified() }
        
        // Load all project files in parallel so tasks/notes are immediately available
        // and priority sync updates are reflected without background race overwrites.
        val loaded = coroutineScope {
            sortedFiles.map { file ->
                async {
                    try {
                        projectFileLoader.loadFromFile(file)
                    } catch (e: Exception) {
                        ProjectFileLoader.LoadResult(unreadablePlaceholder(file, e), readAsPlaintext = false, needsMigration = false)
                    }
                }
            }.awaitAll()
        }
        val kayitlar = loaded.zip(sortedFiles) { sonuc, dosya ->
            ProjeSirala.Kayit(sonuc.project, dosya.lastModified())
        }

        _projects.value = ProjeSirala.sirala(kayitlar)
        try {
            yerelProjelerdenProfilCikar(sadeceBossa = true)
        } catch (_: Exception) {
        }
        widgetOnbelleciGuncelle()

        loaded
            .filter { it.project.isReadable && !it.readAsPlaintext }
            .forEach { result ->
                launch { migrateProjectToNewSystem(result) }
            }
    }

    /**
     * Masaüstü projelerindeki `uyeler` (rol="owner" veya e-posta eşleşmesi),
     * kök seviye profil alanları (`user_name`, `profil`) veya `arastirmacilar` bilgisini
     * okuyarak kullanıcı profilini çıkarır ve `SettingsManager`'a yazar.
     */
    fun yerelProjelerdenProfilCikar(sadeceBossa: Boolean = false): com.labmate.app.logic.UserProfile? {
        val settings = com.labmate.app.logic.preferences.SettingsManager(context)
        val mevcut = settings.profilOku()
        if (sadeceBossa && mevcut.name.isNotBlank()) return mevcut

        val email = currentUserEmail?.trim().orEmpty()
        var bulunanProfil: com.labmate.app.logic.UserProfile? = null
        val tumProjeler = _projects.value

        for (p in tumProjeler) {
            if (!p.isReadable) continue
            val extras = p.getExtra()

            // 1. Kök seviye profil nesnesi veya user_name alanları
            val profilObj = extras["profil"] as? com.google.gson.JsonObject
            if (profilObj != null) {
                val pName = (profilObj.get("user_name") ?: profilObj.get("name") ?: profilObj.get("ad"))
                    ?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                if (pName.isNotBlank()) {
                    val pTitle = (profilObj.get("user_title") ?: profilObj.get("title") ?: profilObj.get("unvan"))
                        ?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    val pOrcid = (profilObj.get("user_orcid") ?: profilObj.get("orcid"))
                        ?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    val pInst = (profilObj.get("user_institute") ?: profilObj.get("institute") ?: profilObj.get("enstitu"))
                        ?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    bulunanProfil = com.labmate.app.logic.UserProfile(
                        title = pTitle,
                        name = pName,
                        orcid = pOrcid,
                        institute = pInst
                    )
                    break
                }
            }

            val rootUserName = extras["user_name"]?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (rootUserName.isNotBlank()) {
                val rootTitle = extras["user_title"]?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val rootOrcid = extras["user_orcid"]?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val rootInst = extras["user_institute"]?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                bulunanProfil = com.labmate.app.logic.UserProfile(
                    title = rootTitle,
                    name = rootUserName,
                    orcid = rootOrcid,
                    institute = rootInst
                )
                break
            }

            // 2. uyeler[] dizisi (Masaüstü uygulaması sahip bilgisini buraya rol="owner" olarak yazar)
            val uyelerArr = extras["uyeler"] as? com.google.gson.JsonArray
            if (uyelerArr != null && uyelerArr.size() > 0) {
                for (u in uyelerArr) {
                    val uo = u as? com.google.gson.JsonObject ?: continue
                    val rol = uo.get("rol")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    val uEmail = uo.get("email")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    val uAd = uo.get("ad")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    val uUnvan = uo.get("unvan")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    val uOrcid = uo.get("orcid")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    val uEnstitu = uo.get("enstitu")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()

                    val isOwner = rol.equals("owner", ignoreCase = true) ||
                        (email.isNotEmpty() && uEmail.equals(email, ignoreCase = true)) ||
                        uyelerArr.size() == 1

                    if (isOwner && uAd.isNotBlank()) {
                        var ayiklananUnvan = uUnvan
                        var ayiklananAd = uAd
                        if (ayiklananUnvan.isBlank()) {
                            for (unvanSecenek in com.labmate.app.logic.UNVANLAR) {
                                if (unvanSecenek.isNotBlank() && uAd.startsWith(unvanSecenek, ignoreCase = true)) {
                                    ayiklananUnvan = unvanSecenek
                                    ayiklananAd = uAd.removePrefix(unvanSecenek).trim().removePrefix(".").trim()
                                    break
                                }
                            }
                        }
                        bulunanProfil = com.labmate.app.logic.UserProfile(
                            title = ayiklananUnvan,
                            name = ayiklananAd,
                            orcid = uOrcid,
                            institute = uEnstitu
                        )
                        break
                    }
                }
            }
            if (bulunanProfil != null && bulunanProfil.name.isNotBlank()) break

            // 3. arastirmacilar metni (Fallback)
            val arastirmacilar = extras["arastirmacilar"]?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (arastirmacilar.isNotBlank()) {
                val ilkKisi = arastirmacilar.split(",", ";").firstOrNull()?.trim().orEmpty()
                if (ilkKisi.isNotBlank()) {
                    var title = ""
                    var name = ilkKisi
                    for (u in com.labmate.app.logic.UNVANLAR) {
                        if (u.isNotBlank() && ilkKisi.startsWith(u, ignoreCase = true)) {
                            title = u
                            name = ilkKisi.removePrefix(u).trim().removePrefix(".").trim()
                            break
                        }
                    }
                    if (name.isNotBlank()) {
                        bulunanProfil = com.labmate.app.logic.UserProfile(
                            title = title,
                            name = name,
                            orcid = "",
                            institute = ""
                        )
                        break
                    }
                }
            }
        }

        return if (bulunanProfil != null && bulunanProfil.name.isNotBlank()) {
            // Eğer mevcut profilde ORCID/enstitü doluysa ve yeni bulunan profilde boşsa mevcutları koru
            val birlesikProfil = bulunanProfil.copy(
                title = bulunanProfil.title.ifBlank { mevcut.title },
                orcid = bulunanProfil.orcid.ifBlank { mevcut.orcid },
                institute = bulunanProfil.institute.ifBlank { mevcut.institute }
            )
            settings.profilYaz(birlesikProfil)
            birlesikProfil
        } else {
            null
        }
    }

    private fun driveProjectSync(): DriveProjectSync =
        driveProjectSyncInstance ?: DriveProjectSync(
            drive = driveManager,
            projectsDir = projectsDir,
            uploadsDir = uploadsDir,
            decrypt = ::pmkIleCoz,
        ).also { driveProjectSyncInstance = it }

    internal fun setDriveProjectSyncForTest(sync: DriveProjectSync?) {
        driveProjectSyncInstance = sync
    }

    /** Devam eden veya başlayacak Drive senkronunda öncelik verilecek proje kimliğini ayarlar. */
    fun setOncelikliSenkronProje(projectId: String?) {
        driveProjectSync().oncelikliProjeId = projectId
    }

    private fun pmkIleCoz(kaynakAdi: String, icerik: ByteArray): ByteArray? {
        val pid = DriveProjectFileNames.projectIdFromFileName(kaynakAdi.removeSuffix(".enc")) ?: return null
        return try {
            val pmk = keySyncManager.getPMKBytes(pid) ?: return null
            EncryptionManager.decrypt(String(icerik, Charsets.UTF_8), pmk)
        } catch (e: Exception) {
            null
        }
    }

    suspend fun driveProjeleriniSenkronize(oncelikliProjeId: String? = null): DriveSyncResult {
        if (com.labmate.app.logic.MasterKeyManager.sessionPassword ==
            com.labmate.app.logic.MasterKeyManager.DEVICE_CREDENTIAL_SENTINEL
        ) {
            return DriveSyncResult(0, 0, 0, listOf("Şifreli projeler için parola ile giriş gerekli. Uygulamayı kilitleyip parolanızla açın."))
        }
        val bilinenKlasorIdleri: Map<String, String> = _projects.value
            .mapNotNull { proje ->
                val sfid = proje.sharedDriveFolderId?.trim()
                if (sfid.isNullOrEmpty()) null else proje.id to sfid
            }
            .toMap()
        val syncObj = driveProjectSync()
        if (!oncelikliProjeId.isNullOrBlank()) {
            syncObj.oncelikliProjeId = oncelikliProjeId
        }
        val sonuc = try {
            syncObj.sync(
                bilinenKlasorIdleri = bilinenKlasorIdleri,
                oncelikliPid = oncelikliProjeId ?: syncObj.oncelikliProjeId,
                onProjeGuncellendi = { guncellenenPid ->
                    // Kullanıcının o an içinde bulunduğu (öncelikli) proje çekilir çekilmez
                    // tüm projelerin bitmesini beklemeden arayüzü tazele.
                    if (guncellenenPid == syncObj.oncelikliProjeId) {
                        refreshProjects()
                    }
                }
            )
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) {
                Log.e(TAG, "Drive proje senkronizasyonu basarisiz", e)
            }
            DriveSyncResult(0, 0, 0, listOf("Senkronizasyon başarısız: ${e.javaClass.simpleName}"))
        }
        refreshProjects()
        try {
            esitleEnvanter()
        } catch (_: Exception) {
        }
        try {
            driveProfiliniCek()
        } catch (_: Exception) {
        }
        return sonuc
    }

    private var sonProfilKontrolZamani = 0L

    suspend fun driveProfiliniCek(zorla: Boolean = false): com.labmate.app.logic.UserProfile? = withContext(Dispatchers.IO) {
        val simdi = System.currentTimeMillis()
        val settings = com.labmate.app.logic.preferences.SettingsManager(context)
        val mevcut = settings.profilOku()
        // Profil zaten yüklüyse ve son 5 dakika içinde kontrol edildiyse gereksiz 4-8 Drive sorgusu atma
        if (!zorla && mevcut.name.isNotBlank() && simdi - sonProfilKontrolZamani < 300_000L) {
            return@withContext mevcut
        }
        sonProfilKontrolZamani = simdi
        val drive = joinDrive()
        val email = currentUserEmail?.trim().orEmpty()
        var bulunanProfil: com.labmate.app.logic.UserProfile? = null

        // 1. Doğrudan profil dosyalarını ara (LabMate_Profile.json, user_profile.json, profile.json, ayarlar.json)
        val dosyaIsimleri = listOf("LabMate_Profile.json", "user_profile.json", "profile.json", "ayarlar.json")
        try {
            val rootFolder = drive.getOrCreateRootFolder()
            for (dosyaAdi in dosyaIsimleri) {
                val fileId = (if (rootFolder != null) drive.findFileByName(dosyaAdi, rootFolder) else null)
                    ?: drive.findFileByName(dosyaAdi, null)
                if (fileId != null) {
                    val bytes = drive.downloadFileToByteArray(fileId)
                    if (bytes != null && bytes.isNotEmpty()) {
                        val str = String(bytes, Charsets.UTF_8)
                        val json = com.google.gson.JsonParser.parseString(str).takeIf { it.isJsonObject }?.asJsonObject
                        if (json != null) {
                            val title = json.get("user_title")?.takeIf { it.isJsonPrimitive }?.asString
                                ?: json.get("title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val name = json.get("user_name")?.takeIf { it.isJsonPrimitive }?.asString
                                ?: json.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val orcid = json.get("user_orcid")?.takeIf { it.isJsonPrimitive }?.asString
                                ?: json.get("orcid")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val institute = json.get("user_institute")?.takeIf { it.isJsonPrimitive }?.asString
                                ?: json.get("institute")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

                            if (name.isNotBlank()) {
                                bulunanProfil = com.labmate.app.logic.UserProfile(
                                    title = title.trim(),
                                    name = name.trim(),
                                    orcid = orcid.trim(),
                                    institute = institute.trim()
                                )
                                break
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Drive profil dosyası taranırken hata: ${e.message}")
        }

        // 2. Eğer müstakil dosya bulunamadıysa, Drive'dan indirilen / yüklü projelerdeki 'uyeler', 'profil' ve 'arastirmacilar' alanını tara
        // Masaüstü uygulaması projedeki uyeler[] listesine {ad, unvan, rol: "owner"} olarak kaydeder.
        if (bulunanProfil == null || bulunanProfil.name.isBlank()) {
            bulunanProfil = yerelProjelerdenProfilCikar(sadeceBossa = false)
        }

        if (bulunanProfil != null && bulunanProfil.name.isNotBlank()) {
            val settings = com.labmate.app.logic.preferences.SettingsManager(context)
            val mevcut = settings.profilOku()
            val birlesikProfil = bulunanProfil.copy(
                title = bulunanProfil.title.ifBlank { mevcut.title },
                orcid = bulunanProfil.orcid.ifBlank { mevcut.orcid },
                institute = bulunanProfil.institute.ifBlank { mevcut.institute }
            )
            settings.profilYaz(birlesikProfil)
            birlesikProfil
        } else {
            null
        }
    }

    suspend fun driveProfiliniYukle(profil: com.labmate.app.logic.UserProfile): Boolean = withContext(Dispatchers.IO) {
        if (profil.name.isBlank()) return@withContext false
        val drive = joinDrive()
        try {
            val rootFolder = drive.getOrCreateRootFolder() ?: return@withContext false
            val payload = JsonObject().apply {
                addProperty("user_title", profil.title)
                addProperty("title", profil.title)
                addProperty("user_name", profil.name)
                addProperty("name", profil.name)
                addProperty("user_orcid", profil.orcid)
                addProperty("orcid", profil.orcid)
                addProperty("user_institute", profil.institute)
                addProperty("institute", profil.institute)
                addProperty("updated_at", System.currentTimeMillis() / 1000.0)
            }
            val bytes = payload.toString().toByteArray(Charsets.UTF_8)
            val mevcutId = drive.findFileByName("LabMate_Profile.json", rootFolder)
            if (mevcutId != null) {
                drive.updateFileContent(mevcutId, bytes)
            } else {
                drive.uploadFile("LabMate_Profile.json", bytes, "application/json", rootFolder) != null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Drive'a profil yüklenirken hata: ${e.message}")
            false
        }
    }

    suspend fun katilimKoduIleKatil(code: String): Result<String> = withContext(Dispatchers.IO) {
        val (fid, otp) = KatilimKodu.parse(code)
            ?: return@withContext Result.failure(IllegalArgumentException("Geçersiz katılım kodu formatı."))
        val drive = joinDrive()
        val shared = drive.getSharedProjectJson(fid)
            ?: return@withContext Result.failure(
                IllegalStateException(
                    "Erişim koduna ait dosya bulunamadı veya yetkiniz yok. ${katilimKodEtiketi(drive.lastHttpCode())}"
                )
            )
        val (remoteFileId, jsonBytes) = shared
        val jsonStr = String(jsonBytes, Charsets.UTF_8)
        val tree = try {
            com.google.gson.JsonParser.parseString(jsonStr).asJsonObject
        } catch (e: Exception) {
            return@withContext Result.failure(DataCorruptionException("Paylaşılan proje dosyası okunamadı."))
        }

        // Masaüstü share.py:495-504 paritesi: klasörde envanter_ref.json varsa envanter_paylasim olarak ekle
        try {
            val envRefId = drive.findFileByName("envanter_ref.json", fid)
            if (envRefId != null) {
                val envRefBytes = drive.downloadFileToByteArray(envRefId)
                if (envRefBytes != null) {
                    val envRefObj = com.google.gson.JsonParser.parseString(String(envRefBytes, Charsets.UTF_8))
                        .takeIf { it.isJsonObject }?.asJsonObject
                    if (envRefObj != null) {
                        val paylasimObj = JsonObject().apply {
                            envRefObj.get("lab_klasor_id")?.takeIf { it.isJsonPrimitive }
                                ?.let { addProperty("lab_klasor_id", it.asString) }
                            envRefObj.get("proje_klasor_id")?.takeIf { it.isJsonPrimitive }
                                ?.let { addProperty("proje_klasor_id", it.asString) }
                            envRefObj.get("envanter_kok_id")?.takeIf { it.isJsonPrimitive }
                                ?.let { addProperty("envanter_kok_id", it.asString) }
                        }
                        tree.add("envanter_paylasim", paylasimObj)
                    }
                }
            }
        } catch (_: Exception) {
        }

        // Katılan kullanıcıyı uyeler[] listesine ekle (masaüstü window.py:2293-2300 paritesi)
        try {
            val profil = com.labmate.app.logic.preferences.SettingsManager(context).profilOku()
            val email = currentUserEmail?.trim().orEmpty()
            val uyeAd = profil.name.trim().ifEmpty { email.substringBefore("@").ifEmpty { "Araştırmacı" } }
            val uyelerArr = (tree.get("uyeler") as? com.google.gson.JsonArray) ?: com.google.gson.JsonArray()
            val zatenVar = uyelerArr.any { el ->
                val uo = el as? JsonObject ?: return@any false
                val uEmail = uo.get("email")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val uAd = uo.get("ad")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                (email.isNotEmpty() && uEmail.equals(email, ignoreCase = true)) ||
                    (uyeAd.isNotEmpty() && uAd.equals(uyeAd, ignoreCase = true))
            }
            if (!zatenVar && (email.isNotEmpty() || uyeAd.isNotEmpty())) {
                val yeniUye = JsonObject().apply {
                    addProperty("ad", uyeAd)
                    addProperty("unvan", profil.title.trim())
                    addProperty("email", email)
                    addProperty("orcid", profil.orcid.trim())
                    addProperty("enstitu", profil.institute.trim())
                    addProperty("rol", "member")
                }
                uyelerArr.add(yeniUye)
                tree.add("uyeler", uyelerArr)
            }
        } catch (_: Exception) {
        }

        DesktopBridge.preParseNormalize(tree)
        val project = try {
            gson.fromJson(tree, Project::class.java)?.normalize()
        } catch (e: Exception) {
            return@withContext Result.failure(DataCorruptionException("Paylaşılan proje dosyası okunamadı."))
        }
        if (project == null || project.id.isBlank()) {
            return@withContext Result.failure(DataCorruptionException("Proje JSON'unda 'id' alanı bulunamadı."))
        }
        captureUnknownFields(project, tree)

        val envelopeBytes = drive.downloadInviteEnvelope(fid)
        if (envelopeBytes != null) {
            val envStr = String(envelopeBytes, Charsets.UTF_8)
            val pmk = ZarfCozme.envolveCoz(envStr, otp)
                ?: try {
                    val envMap = gson.fromJson<Map<String, String>>(
                        envStr,
                        object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type,
                    )
                    val unwrappedStr = EncryptionManager.unwrapKey(envMap, otp)
                    KeySyncManager.decodePmkBytes(unwrappedStr)
                } catch (_: Exception) {
                    null
                }
                ?: return@withContext Result.failure(
                    IllegalStateException("Şifre çözme hatası (OTP geçersiz olabilir).")
                )
            keySyncManager.savePMK(project.id, pmk.joinToString("") { "%02x".format(it) })
        }
        project.sharedDriveFolderId = fid
        if (remoteFileId.isNotBlank()) {
            project.driveId = remoteFileId
        }
        if (!saveSingleProject(project)) {
            return@withContext Result.failure(IllegalStateException("Proje kaydedilemedi."))
        }
        // Güncellenmiş üye listesini Drive'daki proje dosyasına da geri yaz ki proje sahibi görsün
        try {
            val localFile = File(projectsDir, "LM_Project_${project.id}.json")
            if (localFile.isFile && remoteFileId.isNotBlank()) {
                drive.updateFileContent(remoteFileId, localFile.readBytes())
            }
        } catch (_: Exception) {
        }
        refreshProjects()
        dizineKatilimGirdisiYaz(project, fid)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                esitleEnvanter()
            } catch (_: Exception) {
            }
        }
        Result.success(project.ad)
    }

    /**
     * Masaüstü `share.py:share_project` + `window.py:2165-2268` paritesi:
     * Tabletten bir projeyi e-posta adresiyle paylaşır, Drive klasör izinlerini
     * verir, davet zarfını (`invite_<hash>.key`) ve `envanter_ref.json` dosyasını
     * yükler ve masaüstü/mobil uyumlu katılım kodunu (`ProjeAdı::FolderId::OTP`) döndürür.
     */
    suspend fun projeyiPaylas(projectId: String, friendEmail: String): Result<String> = withContext(Dispatchers.IO) {
        val temizEmail = friendEmail.trim().lowercase()
        if (!temizEmail.contains("@")) {
            return@withContext Result.failure(IllegalArgumentException("Lütfen geçerli bir e-posta adresi girin."))
        }
        val project = getProjectById(projectId)
            ?: return@withContext Result.failure(IllegalStateException("Proje bulunamadı."))
        val drive = joinDrive()
        if (joinDriveApi == null && !driveManager.ensureReady()) {
            return@withContext Result.failure(IllegalStateException("Önce Google Drive'a bağlanmalısınız."))
        }

        val kokId = drive.getOrCreateRootFolder()
            ?: return@withContext Result.failure(IllegalStateException("Drive kök klasörü alınamadı."))

        var fid = project.sharedDriveFolderId?.trim()?.takeIf { it.isNotEmpty() }
        if (fid != null) {
            // Eski sürüm tarafından "klasör" yerine boş dosya olarak oluşturulmuş bir fid varsa doğrula
            val altKlasorler = drive.listSubfolders(kokId)
            if (altKlasorler != null && altKlasorler.none { it.id == fid }) {
                fid = null
            }
        }
        if (fid == null) {
            fid = drive.listSubfolders(kokId)?.firstOrNull { it.name == project.ad }?.id
                ?: drive.uploadFile(project.ad, ByteArray(0), "application/vnd.google-apps.folder", kokId)
                ?: return@withContext Result.failure(IllegalStateException("Drive'da proje klasörü oluşturulamadı."))
        }

        // PMK hazırla (yoksa yeni 32-bayt PMK üret ve kaydet)
        val pmkBytes: ByteArray = keySyncManager.getPMKBytes(project.id) ?: run {
            val yeniPmk = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            keySyncManager.savePMK(project.id, ZarfCozme.bytesToHex(yeniPmk))
            yeniPmk
        }

        val otp = EncryptionManager.generateOtp()
        val zarfJson = ZarfCozme.sarKey(
            pmkBytes,
            otp,
            ZarfCozme.rastgeleSaltUret(),
            ZarfCozme.rastgeleNonceUret(),
        ).toString().toByteArray(Charsets.UTF_8)

        val emailHash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(temizEmail.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        val inviteFileName = "invite_$emailHash.key"
        val mevcutInvite = drive.findFileByName(inviteFileName, fid)
        val inviteYuklendi = if (mevcutInvite != null) {
            drive.updateFileContent(mevcutInvite, zarfJson, "application/json")
        } else {
            drive.uploadFile(inviteFileName, zarfJson, "application/json", fid) != null
        }
        if (!inviteYuklendi) {
            return@withContext Result.failure(
                IllegalStateException("Davet anahtarı Drive'a yüklenemedi. ${katilimKodEtiketi(drive.lastHttpCode())}")
            )
        }

        // Klasörü arkadaşla paylaş
        if (!drive.shareFolder(fid, temizEmail, "writer")) {
            return@withContext Result.failure(
                IllegalStateException("Klasör paylaşım izni verilemedi. ${katilimKodEtiketi(drive.lastHttpCode())}")
            )
        }

        // Envanter klasörlerini hazırla, paylaş ve envanter_ref.json yükle (share.py:186-231)
        try {
            val envKok = klasorBulVeyaOlustur(drive, kokId, "envanter")
            if (envKok != null) {
                val labKlasor = klasorBulVeyaOlustur(drive, envKok, "lab")
                val projelerKok = klasorBulVeyaOlustur(drive, envKok, "projeler")
                val projeEnvKlasor = if (projelerKok != null) klasorBulVeyaOlustur(drive, projelerKok, project.id) else null
                if (labKlasor != null) drive.shareFolder(labKlasor, temizEmail, "writer")
                if (projeEnvKlasor != null) drive.shareFolder(projeEnvKlasor, temizEmail, "writer")
                if (labKlasor != null && projeEnvKlasor != null) {
                    val envPaylasim = JsonObject().apply {
                        addProperty("lab_klasor_id", labKlasor)
                        addProperty("proje_klasor_id", projeEnvKlasor)
                        addProperty("envanter_kok_id", envKok)
                    }
                    project.setExtra("envanter_paylasim", envPaylasim)
                    val envRef = JsonObject().apply {
                        addProperty("proje_id", project.id)
                        addProperty("lab_klasor_id", labKlasor)
                        addProperty("proje_klasor_id", projeEnvKlasor)
                        addProperty("envanter_kok_id", envKok)
                    }
                    val envRefBytes = envRef.toString().toByteArray(Charsets.UTF_8)
                    val mevcutRef = drive.findFileByName("envanter_ref.json", fid)
                    if (mevcutRef != null) {
                        drive.updateFileContent(mevcutRef, envRefBytes, "application/json")
                    } else {
                        drive.uploadFile("envanter_ref.json", envRefBytes, "application/json", fid)
                    }
                }
            }
        } catch (_: Exception) {
        }

        // Üye ve ortak listesini güncelle
        val yeniOrtaklar = java.util.concurrent.CopyOnWriteArrayList(project.ortaklar)
        if (!yeniOrtaklar.contains(temizEmail)) yeniOrtaklar.add(temizEmail)

        val mevcutUyeler = (project.getExtra()["uyeler"] as? com.google.gson.JsonArray)?.deepCopy()
            ?: com.google.gson.JsonArray()
        val uyeVar = mevcutUyeler.any { el ->
            (el as? JsonObject)?.get("email")?.takeIf { it.isJsonPrimitive }?.asString?.equals(temizEmail, ignoreCase = true) == true
        }
        if (!uyeVar) {
            val uyeObj = JsonObject().apply {
                addProperty("ad", temizEmail.substringBefore("@"))
                addProperty("unvan", "")
                addProperty("email", temizEmail)
                addProperty("rol", "member")
            }
            mevcutUyeler.add(uyeObj)
        }
        project.setExtra("uyeler", mevcutUyeler)

        val guncelProje = project.copy(
            sharedDriveFolderId = fid,
            syncEnabled = true,
            ortaklar = yeniOrtaklar,
        ).apply {
            loadError = project.loadError
            sourceFileName = project.sourceFileName
        }
        saveSingleProject(guncelProje)

        // Proje JSON dosyasını proje klasörüne yükle/güncelle
        val ad = "LM_Project_${project.id}.json"
        val yerelDosya = File(projectsDir, ad)
        if (yerelDosya.isFile) {
            val bytes = yerelDosya.readBytes()
            val mevcutProjeDosya = drive.findFileByName(ad, fid)
            val pDriveId = if (mevcutProjeDosya != null && drive.updateFileContent(mevcutProjeDosya, bytes)) {
                mevcutProjeDosya
            } else {
                drive.uploadFile(ad, bytes, "application/json", fid)
            }
            if (pDriveId != null) {
                guncelProje.driveId = pDriveId
                saveSingleProject(guncelProje)
            }
        }

        refreshProjects()
        onProjectSaved?.invoke(project.id)
        Result.success("${project.ad}::$fid::$otp")
    }

    /**
     * Masaüstü "Hata katılığı asla engellemez" paritesi: `LabMate_Mine.json` dizinine
     * girdi ARKA PLANDA yazılır; yazım hatası yalnızca loglanır, katılığı etkilemez.
     */
    private fun dizineKatilimGirdisiYaz(project: Project, fid: String) {
        val girdi = JsonObject().apply {
            addProperty("pid", project.id)
            addProperty("ad", project.ad)
            addProperty("drive_id", project.driveId ?: "")
            addProperty("folder_id", fid)
            addProperty("rol", "member")
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                joinDrive().dizinGuncelle(girdi)
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) {
                    Log.w(TAG, "Proje dizini güncelleme hatası: ${project.id}", e)
                }
            }
        }
    }

    private fun katilimKodEtiketi(kod: Int?): String =
        if (kod != null) "(HTTP $kod)" else "(ağ/oturum)"

    /** `.enc` çözülemediyse ayrı "kilitli masaüstü projesi", `.json` ise sınıflandırıcı hata. */
    private fun unreadablePlaceholder(file: File, error: Exception): Project =
        if (file.name.endsWith(".json.enc")) {
            ProjectFileLoader.createLockedDesktopPlaceholder(file)
        } else {
            ProjectFileLoader.createUnreadablePlaceholder(file, error.message ?: "Veri Bozulması Hatası")
        }

    /** Kaynak dosya: `.json` varsa o, yoksa masaüstü `.json.enc`. */
    private fun sourceFileFor(projectId: String): File {
        val json = File(projectsDir, "LM_Project_$projectId.json")
        if (json.exists()) return json
        val enc = File(projectsDir, "LM_Project_$projectId.json.enc")
        return if (enc.exists()) enc else json
    }

    private fun dosyaMtimeHaritasi(): Map<String, Long> {
        val dosyalar = projectsDir.listFiles { _, name ->
            name.startsWith("LM_Project_") && (name.endsWith(".json") || name.endsWith(".json.enc"))
        } ?: return emptyMap()
        return selectProjectFiles(dosyalar).associate {
            ProjectFileLoader.extractProjectId(it) to it.lastModified()
        }
    }

    /**
     * Okunamayan projeyi **kullanıcının girdiği parolayla** tekrar dener (9b-3).
     * Oturum parolası (`MasterKeyManager.sessionPassword`) ezilmez; parola doğrudan
     * loader'a parametre olarak verilir. Başarsızsa yalnızca `Result.failure` döner.
     */
    suspend fun retryProjectWithPassword(projectId: String, password: String): Result<Project> =
        withContext(Dispatchers.IO) {
            val file = sourceFileFor(projectId)
            if (!file.exists()) {
                return@withContext Result.failure(
                    DataCorruptionException("Veri Bozulması Hatası: Dosya bulunamadı")
                )
            }
            try {
                val result = projectFileLoader.loadFromFile(file, password)
                if (!result.project.isReadable) {
                    return@withContext Result.failure(
                        DataCorruptionException(result.project.loadError ?: "Veri Bozulması Hatası")
                    )
                }
                val mtimeHarita = dosyaMtimeHaritasi()
                _projects.value = ProjeSirala.sirala(
                    (_projects.value.filterNot { it.id == projectId } + result.project)
                        .map { ProjeSirala.Kayit(it, mtimeHarita[it.id] ?: 0L) }
                )
                if (!result.readAsPlaintext) {
                    migrateProjectToNewSystem(result)
                }
                Result.success(result.project)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Şifreli eski kabuğu yeni (düz JSON) sisteme taşır. Yazmadan önce orijinali
     * `versions_<pid>/backup_<zaman>.<uzantı>` olarak kopyalar; **yedek yazılamazsa
     * migration atlanır** (veri kaybı öncelikli — 9b-4).
     */
    private suspend fun migrateProjectToNewSystem(result: ProjectFileLoader.LoadResult) {
        val project = result.project
        if (!project.isReadable || result.readAsPlaintext) return
        try {
            val ok = MigrationBackup.migrateWithBackup(
                sourceFileFor(project.id),
                getProjectVersionsDirectory(project.id)
            ) {
                if (!saveSingleProject(project)) {
                    throw IllegalStateException("Proje dosyası yazılamadı")
                }
            }
            if (ok) {
                if (com.labmate.app.BuildConfig.DEBUG) {
                    Log.d(TAG, "Project ${project.id} rewritten to plaintext JSON.")
                }
            } else if (com.labmate.app.BuildConfig.DEBUG) {
                Log.w(TAG, "Yedek alınamadı; migration atlandı: ${project.id}")
            }
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) {
                Log.w(TAG, "Migration failed for ${project.id}", e)
            }
        }
    }

    fun getProjectById(projectId: String): Project? {
        return _projects.value.find { it.id == projectId }
    }

    fun getReadableProjectById(projectId: String): Project? {
        return _projects.value.find { it.id == projectId && it.isReadable }
    }

    fun applyOptimisticProjectUpdate(project: Project) {
        if (!project.isReadable) return
        _projects.update { mevcutListe ->
            if (mevcutListe.any { it.id == project.id }) {
                mevcutListe.map { if (it.id == project.id) project else it }
            } else {
                mevcutListe
            }
        }
    }

    private suspend fun saveSingleProject(project: Project): Boolean {
        val file = File(projectsDir, "LM_Project_${project.id}.json")
        val tempFile = File(projectsDir, "LM_Project_${project.id}.json.tmp")
        return try {
            if (tempFile.exists()) tempFile.delete()

            val root = mergeUnknownFields(project, gson.toJsonTree(project).asJsonObject)
            val jsonContent = stripMigratedInventory(project, root).toString()
            tempFile.writeText(jsonContent)

            if (!tempFile.renameTo(file)) {
                if (file.exists() && file.delete() && tempFile.renameTo(file)) {
                    // fallback basarili
                } else {
                    tempFile.delete()
                    return false
                }
            }
            // Optimistic UI update: diske yazılan projeyi _projects akışına anında yansıt
            // (silinen görev/not/prosedür satırlarının refreshProjects tamamlanana kadar takılı kalmasını önler).
            applyOptimisticProjectUpdate(project)
            true
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message, e)
            tempFile.delete()
            false
        }
    }

    suspend fun saveProject(project: Project, previousProject: Project? = null): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!project.isReadable) {
            if (com.labmate.app.BuildConfig.DEBUG) {
                Log.w(TAG, "Okunamayan proje kaydedilemez: ${project.id}")
            }
            return@withContext false
        }
        val saved = saveMutex.withLock {
            try {
                val oldProject = previousProject ?: getProjectById(project.id)
                val isMyProject = project.ownerEmail == null || project.ownerEmail == currentUserEmail
                // FD-1-revize (Faz 19): audit logAction artık project.islem_gecmisi'ne de
                // yazar; saveProject akışında logAction, saveSingleProject'ten SONRA
                // çalıştığı için yeni kayıt bu yazımı kaçırır → boyut farkı varsa tek bir
                // saveSingleProject ile yeniden yazılır (asla saveProject'e recurs etmez).
                val islemOncesi = com.labmate.app.logic.IslemGecmisi.oku(project).size()

                if (isMyProject) {
                    if (project.ownerEmail == null && currentUserEmail != null) {
                        project.ownerEmail = currentUserEmail
                    }

                    if (!saveSingleProject(project)) {
                        return@withLock false
                    }

                    // Always log BEFORE OR AFTER save – never skip audit even if save partially fails
                    try {
                        val diffs = if (oldProject != null && oldProject !== project) compareProjectsForAudit(oldProject, project) else emptyList()
                        if (diffs.isNotEmpty()) {
                            com.labmate.app.logic.AuditLogger.logAction(
                                context = context,
                                project = project,
                                key = auditKey,
                                action = "SİSTEM_KAYDI",
                                target = project.ad,
                                details = diffs.joinToString(" | ")
                            )
                        } else if (oldProject == null) {
                            // Brand-new project being saved for the first time
                            com.labmate.app.logic.AuditLogger.logAction(
                                context = context,
                                project = project,
                                key = auditKey,
                                action = "PROJE_KAYDI",
                                target = project.ad,
                                details = "Proje ilk kez kaydedildi."
                            )
                        }
                    } catch (auditEx: Exception) {
                        if (com.labmate.app.BuildConfig.DEBUG) Log.e(TAG, "Audit log failed but save succeeded", auditEx)
                    }
                    if (com.labmate.app.logic.IslemGecmisi.oku(project).size() != islemOncesi) {
                        saveSingleProject(project)
                    }
                    refreshProjects()
                    true
                } else {
                    val result = saveSingleProject(project)
                    refreshProjects()
                    try {
                        if (oldProject != null && oldProject !== project) {
                            val diffs = compareProjectsForAudit(oldProject, project)
                            if (diffs.isNotEmpty()) {
                                com.labmate.app.logic.AuditLogger.logAction(
                                    context = context,
                                    project = project,
                                    key = auditKey,
                                    action = "SİSTEM_KAYDI",
                                    target = project.ad,
                                    details = diffs.joinToString(" | ")
                                )
                            }
                        }
                    } catch (auditEx: Exception) {
                        if (com.labmate.app.BuildConfig.DEBUG) Log.e(TAG, "Audit log failed (non-owner path)", auditEx)
                    }
                    if (com.labmate.app.logic.IslemGecmisi.oku(project).size() != islemOncesi) {
                        saveSingleProject(project)
                    }
                    result
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message, e)
                false
            }
        }
        if (saved) {
            onProjectSaved?.invoke(project.id)
        }
        saved
    }

    suspend fun createProject(name: String): Project {
        // Yeni projede eski `inventory[]` kopyalanmaz; ortak kayitlar zaten
        // InventoryStore (lab + proje kapsami) icindedir. Boylece hicbir proje
        // JSON'unda tasima oncesi liste kalmaz.
        val project = Project(
            ad = name,
            ownerEmail = currentUserEmail,
            envanterMigrated = true
        )
        project.logs.add("Proje oluşturuldu: $name")
        
        // Optimistic UI update: Projeyi listeye hemen ekle ki sayfa anında yenilensin
        _projects.value = withContext(Dispatchers.IO) {
            val mtimeHarita = dosyaMtimeHaritasi()
            val simdi = System.currentTimeMillis()
            ProjeSirala.sirala(
                (_projects.value + project).map { mevcut ->
                    ProjeSirala.Kayit(
                        mevcut,
                        if (mevcut.id == project.id) simdi else mtimeHarita[mevcut.id] ?: 0L
                    )
                }
            )
        }
        
        saveProject(project)
        return project
    }

    suspend fun deleteProject(projectId: String): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val hedefler = listOf(
            File(projectsDir, "LM_Project_$projectId.json"),
            File(projectsDir, "LM_Project_$projectId.json.enc")
        ).filter { it.exists() }
        // Tombstone dosya olmasa da yazılır: yerelde olmayıp yalnızca Drive'da
        // kalmış projeler de (ör. "w") bir sonraki senkronda geri gelmesin.
        com.labmate.app.logic.DeletedProjectsStore(projectsDir).add(projectId)
        if (hedefler.isEmpty()) {
            _projects.value = _projects.value.filter { it.id != projectId }
            widgetOnbelleciGuncelle()
            return@withContext true
        }

        var deleted = true
        for (dosya in hedefler) {
            if (!dosya.delete()) deleted = false
        }
        if (deleted) {
            val removed = _projects.value.find { it.id == projectId }
            _projects.value = _projects.value.filter { it.id != projectId }
            JsonExtras.forget(JsonExtras.PROJECT, projectId)
            removed?.dosyalar?.forEach { JsonExtras.forget(JsonExtras.FILE, it.id) }
            removed?.todoList?.forEach { JsonExtras.forget(JsonExtras.TODO, it.id) }
            removed?.procedures?.forEach { JsonExtras.forget(JsonExtras.PROCEDURE, it.id) }
            removed?.samples?.forEach { JsonExtras.forget(JsonExtras.SAMPLE, it.id) }
            removed?.experiments?.forEach { JsonExtras.forget(JsonExtras.EXPERIMENT, it.id) }
            widgetOnbelleciGuncelle()
        }
        deleted
    }

    fun getProjectFile(projectId: String): File {
        return File(projectsDir, "LM_Project_$projectId.json")
    }

    fun getProjectFilesDirectory(projectId: String): File {
        val directory = File(projectsDir, "files_$projectId")
        validateSafePath(directory.absolutePath)
        return directory.apply { mkdirs() }
    }

    /**
     * Lab defterine eklenen bir görsel URI'sini (`content://` vb.) kalıcı uygulama içi proje
     * klasörüne kopyalar ve mutlak dosya yolunu döndürür. Böylece dosya `DriveProjectSync`
     * tarafından güvenle okunup Google Drive'a yüklenebilir.
     */
    fun saveNotebookImageFromUri(context: Context, projectId: String, uri: android.net.Uri): String? {
        return try {
            val mimeType = context.contentResolver.getType(uri)
            val ext = android.webkit.MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(mimeType)
                ?.lowercase()
                ?.takeIf { it.isNotBlank() && it.all { ch -> ch.isLetterOrDigit() } }
                ?: "jpg"
            val targetDir = getProjectFilesDirectory(projectId)
            val fileName = "notebook_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(6)}.$ext"
            val targetFile = File(targetDir, fileName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            if (targetFile.isFile && targetFile.length() > 0L) targetFile.absolutePath else null
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) {
                android.util.Log.e("LabMateRepository", "saveNotebookImageFromUri error: ${e.message}", e)
            }
            null
        }
    }

    fun getProjectVersionsDirectory(projectId: String): File {
        return File(projectsDir, "versions_$projectId").apply { mkdirs() }
    }

    /**
     * Kilit ekranı parola doğrulaması için **parola ile şifrelenmiş** proje
     * dosyalarını aday gösterir ([HIGH-AUTH] veri kanıtı).
     *
     * Kural: yalnızca `encryptWithPassword` çıktısına benzeyen (Base64 benzeri,
     * JSON olmayan), sınırlı boyutlu dosyalar aday sayılır; düz JSON kayıtlar ve
     * ikili (Tink) dosyalar ele alınır — aksi halde doğru parola bile kanıt
     * üretemez ve kullanıcı kendini kilitlerdi.
     */
    fun passwordProtectedProjectFiles(limit: Int = PASSWORD_PROOF_CANDIDATE_LIMIT): List<File> = try {
        projectsDir.listFiles { _, name ->
            name.startsWith("LM_Project_") && name.endsWith(".json")
        }
            ?.filter { file ->
                file.length() > 0 && file.length() <= MAX_PASSWORD_PROOF_BYTES && looksPasswordProtected(file)
            }
            ?.sortedBy { it.length() }
            ?.take(limit)
            ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private fun looksPasswordProtected(file: File): Boolean {
        val head = try {
            file.inputStream().use { input ->
                val buf = ByteArray(64)
                val n = input.read(buf)
                if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8)
            }
        } catch (e: Exception) {
            return false
        }
        val trimmed = head.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("{")) return false
        // Base64 alfabeli dışına taşan hiçbir içerik parola korumalı sayılmaz
        return trimmed.take(40).all {
            it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' || it.isWhitespace()
        }
    }

    suspend fun createFileVersion(projectId: String, projectFile: ProjectFile, note: String = "Otomatik yedekleme", diffSummary: String? = null): FileVersion? = withContext(Dispatchers.IO) {
        try {
            val originalFile = File(projectFile.path)
            if (!originalFile.exists()) return@withContext null

            val versionsDir = getProjectVersionsDirectory(projectId)
            val timestamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
            val versionFileName = "${projectFile.id}_$timestamp.${originalFile.extension}"
            val versionFile = File(versionsDir, versionFileName)

            originalFile.copyTo(versionFile, overwrite = true)

            FileVersion(
                timestamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
                path = versionFile.absolutePath,
                note = note,
                diffSummary = diffSummary
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun validateSafePath(path: String) {
        val canonicalPath = File(path).canonicalPath
        val safeDirPath = context.filesDir.canonicalPath
        if (!canonicalPath.startsWith(safeDirPath)) {
            throw SecurityException("Path Traversal Detected: Invalid path $path")
        }
    }

    suspend fun rollbackToFileVersion(project: Project, fileId: String, version: FileVersion): Boolean = withContext(Dispatchers.IO) {
        try {
            val projectFile = project.dosyalar.find { it.id == fileId } ?: return@withContext false
            val versionFile = File(version.path)
            val currentFile = File(projectFile.path)
            
            validateSafePath(versionFile.absolutePath)
            validateSafePath(currentFile.absolutePath)

            if (!versionFile.exists()) return@withContext false

            // Before rollback, create a version of current state? Optional, but safer.
            val yeniVersion = createFileVersion(project.id, projectFile)

            versionFile.copyTo(currentFile, overwrite = true)

            // Copy-on-write: akıştaki dosya yerinde değiştirilmez.
            val guncelProject = dosyayiDegistir(project, fileId) { dosya ->
                dosya.copy(
                    versions = if (yeniVersion == null) {
                        dosya.versions
                    } else {
                        java.util.concurrent.CopyOnWriteArrayList<FileVersion>(dosya.versions).apply { add(yeniVersion) }
                    }
                )
            } ?: return@withContext false
            saveProject(guncelProject)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun saveFileFromUri(uri: android.net.Uri, fileName: String, projectId: String): String? {
        return try {
            val projectFileDir = getProjectFilesDirectory(projectId)
            // [HIGH-PATH] URI sahibi uygulama lastPathSegment üzerinden istediği adı verebilir:
            // "../" ile proje dizini dışına yazılmamalı (dizin geçişi).
            val safeName = com.labmate.app.logic.PathUtil.sanitizeName(fileName)
            var targetFile = File(projectFileDir, safeName)
            val canonicalDir = projectFileDir.canonicalPath + File.separator
            if (!targetFile.canonicalPath.startsWith(canonicalDir)) return null
            // Ensure unique filename if exists
            if (targetFile.exists()) {
                val name = safeName.substringBeforeLast(".")
                val ext = safeName.substringAfterLast(".", "")
                targetFile = File(projectFileDir, "${name}_${System.currentTimeMillis()}.$ext")
            }
            
            context.contentResolver.openInputStream(uri)?.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            targetFile.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun readFileAsText(filePath: String): Result<String> {
        return try {
            validateSafePath(filePath)
            val file = File(filePath)
            if (file.exists()) {
                val nativeContent = com.labmate.app.logic.NativeCoreHelper.readLargeJsonNative(filePath)
                if (nativeContent != null) {
                    Result.success(nativeContent)
                } else {
                    Result.success(file.readText())
                }
            } else {
                Result.failure(Exception("Dosya bulunamadı."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun saveFileFromText(filePath: String, content: String): Boolean {
        return try {
            validateSafePath(filePath)
            val file = File(filePath)
            file.parentFile?.mkdirs()
            file.writeText(content)
            // Note: If this file belongs to a project, we might need to update the project object and save it
            true
        } catch (e: Exception) {
            false
        }
    }

    // [CRIT-01 FIX] Hardcoded anahtar kaldırıldı. Kullanıcı parolası tabanlı anahtar kullanılıyor.
    private val auditKey: ByteArray
        get() {
            val pwd = com.labmate.app.logic.MasterKeyManager.sessionPassword ?: "default_audit_pwd"
            return com.labmate.app.logic.MasterKeyManager.deriveKey(
                pwd, 
                "audit_salt_1234567890123".toByteArray().copyOf(16)
            )
        }

    /**
     * Copy-on-write proje yazımı: [fileId] numaralı dosyayı [degistir] ile yeniden
     * üretir, geri kalan dosyalar aynen korunur.
     *
     * Akıştaki ([_projects]) `Project`/`ProjectFile` örnekleri asla yerinde
     * mutate edilmez; yeni örnek diske yazılır, `refreshProjects` eski (değişiklik
     * öncesi) içerikle farklı okuduğu için StateFlow emission UI'a düşer —
     * "değişiklik ancak uygulama kapanıp açılınca görünüyor" sorununun kaynağı.
     *
     * `loadError`/`sourceFileName` data-class `copy()`'a girmediği için bilinçli
     * taşınır (okunamayan proje kaydedilemez sözleşmesi korunur).
     */
    private fun dosyayiDegistir(
        project: Project,
        fileId: String,
        degistir: (ProjectFile) -> ProjectFile
    ): Project? {
        if (project.dosyalar.none { it.id == fileId }) return null
        val yeniDosyalar = java.util.concurrent.CopyOnWriteArrayList(
            project.dosyalar.map { dosya ->
                if (dosya.id == fileId) {
                    val guncel = degistir(dosya)
                    val container = guncel.experimentSetupContainer
                    if (container != null && guncel.path.isNotBlank()) {
                        try {
                            saveFileFromText(guncel.path, gson.toJson(container))
                            JsonExtras.put(JsonExtras.FILE, guncel.id, "_dirty_upload", com.google.gson.JsonPrimitive(true))
                        } catch (_: Exception) {
                        }
                    }
                    guncel
                } else {
                    dosya
                }
            }
        )
        return project.copy(dosyalar = yeniDosyalar).apply {
            loadError = project.loadError
            sourceFileName = project.sourceFileName
        }
    }

    /**
     * Kuyu/tüp/şişe girişi ekleme + audit (Faz 26: yazım saf [com.labmate.app.logic.AdimYazimMantik.entryEkle]).
     * [wellName]: MICROPLATE kuyu adı (A1), TUBERACK tüp adı, BOTTLE için "BOTTLE_MAIN".
     * Sözleşme [deleteWellEntry] ile aynıdır (aynı hedef aynı anahtarla bulunur/silinir).
     */
    suspend fun addWellEntry(
        projectId: String,
        fileId: String,
        wellName: String,
        entry: WellEntry
    ): Boolean {
        val project = getProjectById(projectId) ?: return false
        val file = project.dosyalar.find { it.id == fileId } ?: return false

        // 1. Ensure setup container is initialized
        // (yalnızca yazılacak kopya üzerinde; akıştaki dosya değiştirilmez)
        val temelContainer = file.experimentSetupContainer ?: ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = PlateType.WELL_96,
            wells = mutableMapOf()
        )
        val isMicroplate = temelContainer.setupType == "MICROPLATE"

        // Faz 26 — yazım yönlendirmesi saf AdimYazimMantik.entryEkle'ye taşındı:
        // TUBERACK → tubes (isme göre), diğer düzenekler → wells (anahtara göre).
        // BOTTLE artık wells["BOTTLE_MAIN"]'a yazar (deleteWellEntry/updateWellEntry
        // sözleşmesiyle ve loadLabState bottleEntries okumasıyla aynı bacağa düşer).
        val yeniContainer = com.labmate.app.logic.AdimYazimMantik.entryEkle(temelContainer, wellName, entry)
        val guncelProject = dosyayiDegistir(project, fileId) {
            it.copy(experimentSetupContainer = yeniContainer)
        } ?: return false

        // 2. Save project changes (encrypts & saves via EncryptedFile)
        val saved = saveProject(guncelProject)
        if (!saved) return false

        // 3. SECURE BLOCKCHAIN AUDIT LOG ENTEGRASYONU (AES-256-GCM)
        val actionType = "PLATE_WELL_ENTRY_ADD"
        val targetName = "Kuyucuk / Tüp: $wellName"
        val detailMsg = when {
            isMicroplate -> "Kuyucuk $wellName'e ${entry.substanceName} eklendi (Miktar: ${entry.amount} ${entry.unit}, Tür: ${entry.type})"
            temelContainer.setupType == "TUBERACK" -> "Tüp $wellName'e ${entry.substanceName} eklendi (Miktar: ${entry.amount} ${entry.unit}, Tür: ${entry.type})"
            else -> "Şişe girdisi ($wellName) eklendi: ${entry.substanceName} (Miktar: ${entry.amount} ${entry.unit}, Tür: ${entry.type})"
        }

        // FD-1-revize: logAction islem_gecmisi'ne de yazar; saveProject yukarıda
        // çalıştığı için bu ek kayıt ayrıca yazılır (kayıt her zaman proje kaydıyla
        // birlikte diske düşer).
        val islemOncesi = com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size()
        com.labmate.app.logic.AuditLogger.logAction(
            context = context,
            project = guncelProject,
            key = auditKey,
            action = actionType,
            target = targetName,
            details = detailMsg,
            isEmergency = false
        )
        if (com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size() != islemOncesi) {
            saveSingleProject(guncelProject)
        }

        return true
    }

    /** Faz 23 — container içindeki hedef [WellData]'yı bulur (tüp: isim, kuyu/şişe: wells anahtarı). */
    private fun bulWellData(container: ExperimentSetupContainer, wellName: String): WellData? = when {
        container.setupType == "TUBERACK" -> container.tubes?.find { it.name == wellName }
        else -> container.wells?.get(wellName)
    }

    /**
     * Container içindeki hedef [WellData]'nın giriş listesini [yeniListe] ile değiştirir.
     *
     * Copy-on-write: hedef [WellData] ve paylaşılan `entries` listesi yerinde
     * mutate edilmez, yeni örnek üretilir (StateFlow `equals` dedup'u için).
     */
    private fun containerIcerikYaz(
        container: ExperimentSetupContainer,
        wellName: String,
        yeniListe: List<WellEntry>
    ): ExperimentSetupContainer = if (container.setupType == "TUBERACK") {
        val tubesList = java.util.concurrent.CopyOnWriteArrayList(
            (container.tubes ?: emptyList<WellData>()).map {
                if (it.name == wellName) {
                    it.copy(entries = java.util.concurrent.CopyOnWriteArrayList(yeniListe))
                } else it
            }
        )
        container.copy(tubes = tubesList)
    } else {
        val hedef = container.wells?.get(wellName)
        if (hedef == null) {
            container
        } else {
            container.copy(
                wells = (container.wells ?: emptyMap()) +
                    (wellName to hedef.copy(entries = java.util.concurrent.CopyOnWriteArrayList(yeniListe)))
            )
        }
    }

    /**
     * Faz 23 — Tüp (TUBERACK) veya şişe (BOTTLE / wells["BOTTLE_MAIN"]) yeniden adlandırma.
     * MICROPLATE kuyu adları grid kimliğidir (A1, B3…) ve yeniden adlandırılmaz.
     * Ad doğrulaması [com.labmate.app.logic.SetupIcerikMantik.adDogrulamaHatasi] ile yapılır
     * (boş reddi + aynı listede case-insensitive çakışma engeli).
     */
    suspend fun renameSetupWell(
        projectId: String,
        fileId: String,
        oldName: String,
        newName: String
    ): Boolean {
        val project = getProjectById(projectId) ?: return false
        val file = project.dosyalar.find { it.id == fileId } ?: return false
        val container = file.experimentSetupContainer ?: return false

        val mevcutAdlar: List<String> = when {
            container.setupType == "TUBERACK" -> container.tubes?.map { it.name } ?: emptyList()
            else -> bulWellData(container, oldName)?.let { listOf(it.name) } ?: emptyList()
        }
        if (com.labmate.app.logic.SetupIcerikMantik.adDogrulamaHatasi(newName, mevcutAdlar, kendiAdi = oldName) != null) {
            return false
        }

        val updatedContainer = if (container.setupType == "TUBERACK") {
            val tube = container.tubes?.find { it.name == oldName } ?: return false
            val yeniTube = tube.copy(name = newName)
            val tubesList = java.util.concurrent.CopyOnWriteArrayList(
                (container.tubes ?: emptyList<WellData>()).map { if (it.name == oldName) yeniTube else it }
            )
            container.copy(tubes = tubesList)
        } else {
            // BOTTLE: wells anahtarı ("BOTTLE_MAIN") sabit kalır, WellData.name değişir.
            val target = container.wells?.get(oldName) ?: return false
            container.copy(wells = (container.wells ?: emptyMap()) + (oldName to target.copy(name = newName)))
        }

        val guncelProject = dosyayiDegistir(project, fileId) {
            it.copy(experimentSetupContainer = updatedContainer)
        } ?: return false
        val saved = saveProject(guncelProject)
        if (!saved) return false

        val islemOncesi = com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size()
        com.labmate.app.logic.AuditLogger.logAction(
            context = context,
            project = guncelProject,
            key = auditKey,
            action = "DÜZENEK_YENİDEN_ADLANDIRMA",
            target = oldName,
            details = "'$oldName' adı '$newName' olarak yeniden adlandırıldı."
        )
        if (com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size() != islemOncesi) {
            saveSingleProject(guncelProject)
        }
        return true
    }

    /**
     * Madde 11 — düzenek etiketi yazımı (kuyu/tüp adı, satır adı, sütun adı) + audit.
     *
     * Sözleşmeler:
     * - [SetupEtiketTuru.KUYU]: MICROPLATE'de **kuyu anahtarı (`A1`) değişmez** yalnız
     *   `WellData.name` yazılır (grid kimliği ad değildir); TUBERACK'te [anahtar] grid
     *   kimliğidir ve ilgili tüpün adı (çakışma doğrulamasıyla) değişir; BOTTLE'da
     *   `wells["BOTTLE_MAIN"].name` değişir. Boş metin kuyu adını kimliğe sıfırlar
     *   (tüp adında boş reddedilir — [renameSetupWell] ile aynı kural).
     * - [SetupEtiketTuru.SATIR]/[SetupEtiketTuru.SUTUN]: `rowLabels`/`colLabels`
     *   yazılmaz, **boş metin etiketi siler** (varsayılan harf/rakama dönülür).
     * - TUBERACK/BOTTLE'da satır–sütun etiketi yoktur → `false`.
     *
     * Copy-on-write + kalıcı yazım [dosyayiDegistir] → [saveProject] zinciri [renameSetupWell] ile aynıdır.
     */
    suspend fun setupEtiketYaz(
        projectId: String,
        fileId: String,
        tur: SetupEtiketTuru,
        anahtar: String,
        deger: String
    ): Boolean {
        val project = getProjectById(projectId) ?: return false
        val file = project.dosyalar.find { it.id == fileId } ?: return false
        val container = file.experimentSetupContainer ?: return false
        val yeniDeger = deger.trim()

        val updatedContainer = when (tur) {
            SetupEtiketTuru.KUYU -> when {
                container.setupType == "TUBERACK" -> {
                    // Grid kimliği → tüp indeksi (labStateKur ile aynı formül).
                    val cozulmus = com.labmate.app.logic.SetupIcerikMantik.kimligiCoz(anahtar)
                        ?: return false
                    val cols = when (container.plateType) {
                        PlateType.WELL_12 -> 4
                        PlateType.WELL_24 -> 6
                        PlateType.WELL_48 -> 8
                        else -> 12
                    }
                    val tubeIndex = (cozulmus.first - 'A') * cols + (cozulmus.second - 1)
                    val tube = container.tubes?.getOrNull(tubeIndex) ?: return false
                    if (yeniDeger == tube.name) return true // değişiklik yok: sessiz geç
                    if (com.labmate.app.logic.SetupIcerikMantik.adDogrulamaHatasi(
                            yeniDeger,
                            container.tubes?.map { it.name } ?: emptyList(),
                            kendiAdi = tube.name
                        ) != null
                    ) return false
                    val tubesList = java.util.concurrent.CopyOnWriteArrayList(
                        (container.tubes ?: emptyList<WellData>()).mapIndexed { i, t ->
                            if (i == tubeIndex) t.copy(name = yeniDeger) else t
                        }
                    )
                    container.copy(tubes = tubesList)
                }
                else -> {
                    val hedef = container.wells?.get(anahtar)
                    // Boş kuyu (henüz WellData yok) da adlandırılabilir: kimlik doğrulanır.
                    if (hedef == null && com.labmate.app.logic.SetupIcerikMantik.kimligiCoz(anahtar) == null) return false
                    // Kimlik = varsayılan ad: boş metin kimliğe döner.
                    val yeniAd = if (yeniDeger.isEmpty()) anahtar else yeniDeger
                    if (yeniAd == (hedef?.name ?: anahtar)) return true
                    container.copy(
                        wells = (container.wells ?: emptyMap()) +
                            (anahtar to (hedef ?: WellData(name = anahtar)).copy(name = yeniAd))
                    )
                }
            }
            else -> {
                if (container.setupType == "BOTTLE") return false
                val anahtarGecerli = if (tur == SetupEtiketTuru.SATIR) {
                    anahtar.length == 1 && anahtar.first().uppercaseChar() in 'A'..'Z'
                } else {
                    (anahtar.toIntOrNull() ?: 0) >= 1
                }
                if (!anahtarGecerli) return false
                val etiketler: Map<String, String> = if (tur == SetupEtiketTuru.SATIR) {
                    container.rowLabels ?: emptyMap()
                } else {
                    container.colLabels ?: emptyMap()
                }
                val yeniHarita = if (yeniDeger.isEmpty()) etiketler - anahtar
                else etiketler + (anahtar to yeniDeger)
                if (yeniHarita == etiketler) return true
                if (tur == SetupEtiketTuru.SATIR) container.copy(rowLabels = yeniHarita.ifEmpty { null })
                else container.copy(colLabels = yeniHarita.ifEmpty { null })
            }
        }

        val guncelProject = dosyayiDegistir(project, fileId) {
            it.copy(experimentSetupContainer = updatedContainer)
        } ?: return false
        if (!saveProject(guncelProject)) return false

        val islemOncesi = com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size()
        com.labmate.app.logic.AuditLogger.logAction(
            context = context,
            project = guncelProject,
            key = auditKey,
            action = "DÜZENEK_ETIKET_KAYDET",
            target = "$tur: $anahtar",
            details = when (tur) {
                SetupEtiketTuru.KUYU -> "Ad '$anahtar' → '$yeniDeger' yazıldı."
                SetupEtiketTuru.SATIR -> "Satır '$anahtar' adı: '$yeniDeger'."
                SetupEtiketTuru.SUTUN -> "Sütun '$anahtar' adı: '$yeniDeger'."
            }
        )
        if (com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size() != islemOncesi) {
            saveSingleProject(guncelProject)
        }
        return true
    }

    /**
     * Faz 23 — Kuyu/tüp/şişe girişi silme (onay UI'da; burada kalıcı silme + audit).
     * [wellName]: MICROPLATE kuyu adı (A1), TUBERACK tüp adı, BOTTLE için "BOTTLE_MAIN".
     */
    suspend fun deleteWellEntry(
        projectId: String,
        fileId: String,
        wellName: String,
        entryId: String
    ): Boolean {
        val project = getProjectById(projectId) ?: return false
        val file = project.dosyalar.find { it.id == fileId } ?: return false
        val container = file.experimentSetupContainer ?: return false
        val target = bulWellData(container, wellName) ?: return false
        val silinen = target.entries.find { it.id == entryId } ?: return false
        val yeniListe = com.labmate.app.logic.SetupIcerikMantik.entrySil(target.entries.toList(), entryId)

        val updatedContainer = containerIcerikYaz(container, wellName, yeniListe)

        val guncelProject = dosyayiDegistir(project, fileId) {
            it.copy(experimentSetupContainer = updatedContainer)
        } ?: return false
        val saved = saveProject(guncelProject)
        if (!saved) return false

        val islemOncesi = com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size()
        com.labmate.app.logic.AuditLogger.logAction(
            context = context,
            project = guncelProject,
            key = auditKey,
            action = "PLATE_WELL_ENTRY_DELETE",
            target = "Kuyucuk / Tüp: $wellName",
            details = "$wellName'den '${silinen.substanceName}' girişi silindi (Miktar: ${silinen.amount} ${silinen.unit})."
        )
        if (com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size() != islemOncesi) {
            saveSingleProject(guncelProject)
        }
        return true
    }

    /**
     * Faz 23 — Kuyu/tüp/şişe girişi güncelleme (ad/miktar/birim) + audit.
     * [wellName] sözleşmesi [deleteWellEntry] ile aynıdır.
     */
    suspend fun updateWellEntry(
        projectId: String,
        fileId: String,
        wellName: String,
        entryId: String,
        yeniAd: String,
        yeniMiktar: Double,
        yeniBirim: String
    ): Boolean {
        val project = getProjectById(projectId) ?: return false
        val file = project.dosyalar.find { it.id == fileId } ?: return false
        val container = file.experimentSetupContainer ?: return false
        val target = bulWellData(container, wellName) ?: return false
        val eskiEntry = target.entries.find { it.id == entryId } ?: return false
        val yeniListe = com.labmate.app.logic.SetupIcerikMantik.entryGuncelle(
            target.entries.toList(), entryId, yeniAd, yeniMiktar, yeniBirim
        )

        val updatedContainer = containerIcerikYaz(container, wellName, yeniListe)

        val guncelProject = dosyayiDegistir(project, fileId) {
            it.copy(experimentSetupContainer = updatedContainer)
        } ?: return false
        val saved = saveProject(guncelProject)
        if (!saved) return false

        val islemOncesi = com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size()
        com.labmate.app.logic.AuditLogger.logAction(
            context = context,
            project = guncelProject,
            key = auditKey,
            action = "PLATE_WELL_ENTRY_UPDATE",
            target = "Kuyucuk / Tüp: $wellName",
            details = "$wellName girişi güncellendi: '${eskiEntry.substanceName}' (${eskiEntry.amount} ${eskiEntry.unit}) → '$yeniAd' ($yeniMiktar $yeniBirim)."
        )
        if (com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size() != islemOncesi) {
            saveSingleProject(guncelProject)
        }
        return true
    }

    /**
     * Madde 5 — Ölçüm kaydı ekleme + audit.
     *
     * Copy-on-write: akıştaki container/`olcumler` listesi yerine yeni liste + yeni
     * container üretilir ([containerIcerikYaz] deseni); yazım [saveProject] ile diske
     * düşer. [kayit.hedef] sözleşme [addWellEntry] ile aynıdır: TUBERACK tüp adı,
     * MICROPLATE kuyu kimliği ("A1"), BOTTLE için "BOTTLE_MAIN".
     */
    suspend fun olcumEkle(
        projectId: String,
        fileId: String,
        kayit: OlcumKaydi
    ): Boolean {
        val project = getProjectById(projectId) ?: return false
        val file = project.dosyalar.find { it.id == fileId } ?: return false
        val container = file.experimentSetupContainer ?: return false

        val mevcutListe = container.olcumler ?: java.util.concurrent.CopyOnWriteArrayList()
        val guncelContainer = container.copy(
            olcumler = java.util.concurrent.CopyOnWriteArrayList<OlcumKaydi>(mevcutListe).apply { add(kayit) }
        )
        val guncelProject = dosyayiDegistir(project, fileId) {
            it.copy(experimentSetupContainer = guncelContainer)
        } ?: return false
        if (!saveProject(guncelProject)) return false

        val islemOncesi = com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size()
        com.labmate.app.logic.AuditLogger.logAction(
            context = context,
            project = guncelProject,
            key = auditKey,
            action = "OLCUM_KAYDI_EKLE",
            target = "Hedef: ${kayit.hedef}",
            details = "${kayit.hedef} için '${kayit.ad}' ölçümü kaydedildi (Değer: ${kayit.deger} ${kayit.birim})."
        )
        if (com.labmate.app.logic.IslemGecmisi.oku(guncelProject).size() != islemOncesi) {
            saveSingleProject(guncelProject)
        }
        return true
    }

    /**
     * Düzenek container yazımı ve/veya proje kök listesi değişikliklerini tek adımda
     * kalıcı yazar (copy-on-write + düzenek dosyası diske senkronu + tek audit kaydı).
     *
     * - [dosyaGuncellemeleri]: `(fileId → yeni container)` çiftleri; her biri
     *   [dosyayiDegistir] ile uygulanır ve düzenek dosyası (`path`) diske yazılır.
     * - [projeDegistir]: `experiments` / `samples` / `labNotebook` / `dosyalar`
     *   kök listeleri için dönüşüm (ör. yeni `.petri` dosyası, deney adımı, cryo örnek).
     *
     * `loadError`/`sourceFileName` [projeDegistir] sonrasında da korunur —
     * "okunamayan proje kaydedilemez" sözleşmesi bozulmaz.
     */
    suspend fun duzenekVeProjeYaz(
        projectId: String,
        auditAction: String,
        auditTarget: String,
        auditDetails: String,
        dosyaGuncellemeleri: List<Pair<String, ExperimentSetupContainer>> = emptyList(),
        projeDegistir: (Project) -> Project = { it }
    ): Boolean {
        val base = getProjectById(projectId) ?: return false
        var guncel = base
        for ((fileId, container) in dosyaGuncellemeleri) {
            guncel = dosyayiDegistir(guncel, fileId) {
                it.copy(experimentSetupContainer = container)
            } ?: return false
        }
        guncel = projeDegistir(guncel).apply {
            loadError = base.loadError
            sourceFileName = base.sourceFileName
        }
        if (!saveProject(guncel)) return false

        val islemOncesi = com.labmate.app.logic.IslemGecmisi.oku(guncel).size()
        com.labmate.app.logic.AuditLogger.logAction(
            context = context,
            project = guncel,
            key = auditKey,
            action = auditAction,
            target = auditTarget,
            details = auditDetails
        )
        if (com.labmate.app.logic.IslemGecmisi.oku(guncel).size() != islemOncesi) {
            saveSingleProject(guncel)
        }
        return true
    }

    /**
     * Deney düzeneğinin konum (`location`) ve inkübasyon koşulları (`incubationConditions`)
     * üstverilerini atomik olarak günceller (`duzenekVeProjeYaz` + `"DUZENEK_META_GUNCELLE"`).
     */
    suspend fun setupMetaGuncelle(
        projectId: String,
        fileId: String,
        location: String?,
        incubationConditions: String?
    ): Boolean {
        val proje = getProjectById(projectId) ?: return false
        val dosya = proje.dosyalar.find { it.id == fileId } ?: return false
        val mevcutContainer = dosya.experimentSetupContainer ?: return false
        val temizKonum = location?.trim()?.takeIf { it.isNotEmpty() }
        val temizInkubasyon = incubationConditions?.trim()?.takeIf { it.isNotEmpty() }
        val yeniContainer = mevcutContainer.copy(
            location = temizKonum,
            incubationConditions = temizInkubasyon
        )
        val ozet = listOfNotNull(
            temizKonum?.let { "Konum: $it" },
            temizInkubasyon?.let { "İnkübasyon: $it" }
        ).joinToString(" | ").ifBlank { "Temizlendi" }
        return duzenekVeProjeYaz(
            projectId = projectId,
            auditAction = "DUZENEK_META_GUNCELLE",
            auditTarget = dosya.name,
            auditDetails = ozet,
            dosyaGuncellemeleri = listOf(fileId to yeniContainer)
        )
    }

    private fun compareProjectsForAudit(old: Project, new: Project): List<String> {
        val diffs = mutableListOf<String>()
        if (old === new) return diffs
        
        if (old.ad != new.ad) diffs.add("İsim değişti: '${old.ad}' -> '${new.ad}'")
        if (old.syncEnabled != new.syncEnabled) diffs.add("Senkronizasyon: ${new.syncEnabled}")
        if (old.ownerEmail != new.ownerEmail) diffs.add("Sahip değişti: ${old.ownerEmail} -> ${new.ownerEmail}")
        if (old.ortaklar != new.ortaklar) diffs.add("Ortaklar değişti")
        
        if (old.dosyalar.size != new.dosyalar.size) diffs.add("Dosya sayısı değişti: ${old.dosyalar.size} -> ${new.dosyalar.size}")
        if (old.todoList.size != new.todoList.size) diffs.add("Görev sayısı değişti: ${old.todoList.size} -> ${new.todoList.size}")
        
        if (old.labNotebook.size < new.labNotebook.size) diffs.add("Yeni defter notu eklendi")
        else if (old.labNotebook.size > new.labNotebook.size) diffs.add("Defter notu silindi")
        
        if (old.procedures.size < new.procedures.size) {
            val added = new.procedures.filter { np -> old.procedures.none { op -> op.id == np.id } }
            added.forEach { diffs.add("Yeni prosedür eklendi: '${it.ad}'") }
        } else if (old.procedures.size > new.procedures.size) {
            val removed = old.procedures.filter { op -> new.procedures.none { np -> np.id == op.id } }
            removed.forEach { diffs.add("Prosedür silindi: '${it.ad}'") }
        } else {
            for (i in old.procedures.indices) {
                val op = old.procedures[i]
                val np = new.procedures.getOrNull(i)
                if (np != null && op.id == np.id) {
                    if (op.ad != np.ad) diffs.add("Prosedür adı değişti: '${op.ad}' -> '${np.ad}'")
                    if (op.protocolSteps.size != np.protocolSteps.size) diffs.add("Prosedür '${np.ad}' adımları güncellendi")
                    if (op.malzemeler.size != np.malzemeler.size) diffs.add("Prosedür '${np.ad}' malzemeleri güncellendi")
                    if (op.beklemeler.size != np.beklemeler.size) diffs.add("Prosedür '${np.ad}' bekleme süreleri güncellendi")
                }
            }
        }
        
        if (old.experiments.size < new.experiments.size) {
            val added = new.experiments.filter { np -> old.experiments.none { op -> op.id == np.id } }
            added.forEach { diffs.add("Yeni deney eklendi: '${it.ad}'") }
        } else if (old.experiments.size > new.experiments.size) {
            val removed = old.experiments.filter { op -> new.experiments.none { np -> np.id == op.id } }
            removed.forEach { diffs.add("Deney silindi: '${it.ad}'") }
        } else {
             for (i in old.experiments.indices) {
                val op = old.experiments[i]
                val np = new.experiments.getOrNull(i)
                if (np != null && op.id == np.id) {
                    if (op.ad != np.ad) diffs.add("Deney adı değişti: '${op.ad}' -> '${np.ad}'")
                    if (op.durum != np.durum) diffs.add("Deney durumu değişti: '${np.ad}' -> ${np.durum}")
                }
             }
        }
        
        if (old.inventory.size < new.inventory.size) {
             val added = new.inventory.filter { np -> old.inventory.none { op -> op.id == np.id } }
             added.forEach { diffs.add("Yeni envanter kalemi eklendi: '${it.name}'") }
        } else if (old.inventory.size > new.inventory.size) {
             diffs.add("Envanter kalemi silindi")
        }
        
        if (old.samples.size < new.samples.size) {
             val added = new.samples.filter { np -> old.samples.none { op -> op.id == np.id } }
             added.forEach { diffs.add("Yeni örnek eklendi: '${it.description}'") }
        } else if (old.samples.size > new.samples.size) {
             diffs.add("Örnek silindi")
        }
        
        if (diffs.isEmpty() && gson.toJson(old) != gson.toJson(new)) {
             diffs.add("Proje detayları güncellendi")
        }
        
        return diffs
    }
}

/**
 * Migration öncesi orijinal proje dosyasını `versions_<pid>/` altına yedekler.
 * Yedek yazılamazsa migration **atlanır** — orijinal dosyaya dokunulmaz
 * (veri kaybı öncelikli, 9b-4).
 */
internal object MigrationBackup {

    suspend fun migrateWithBackup(
        original: File,
        versionsDir: File,
        migrate: suspend () -> Unit
    ): Boolean {
        if (original.exists() && !backup(original, versionsDir)) return false
        migrate()
        return true
    }

    fun backup(original: File, versionsDir: File): Boolean {
        return try {
            if (!versionsDir.isDirectory && !versionsDir.mkdirs()) {
                false
            } else {
                val zaman = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS"))
                val hedef = File(versionsDir, "backup_$zaman.${original.extension.ifEmpty { "json" }}")
                original.copyTo(hedef, overwrite = true)
                true
            }
        } catch (e: Exception) {
            false
        }
    }
}
