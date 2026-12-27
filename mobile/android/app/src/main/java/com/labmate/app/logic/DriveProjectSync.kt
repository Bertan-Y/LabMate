package com.labmate.app.logic

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bir senkron turunun özeti.
 *
 * İlk dört alan Faz 0-13'ten beri olduğu gibi korunur; son üç alan **varsayılan
 * değere** sahip olduğu için mevcut 4 argümanlı çağrılar (testler, Repository,
 * Faz 16-19 UI katmanı) derleme/runtime kırılmadan çalışmaya devam eder.
 */
data class DriveSyncResult(
    val cekilen: Int,
    val yuklenen: Int,
    val atlanan: Int,
    val hatalar: List<String>,
    /** Kritik olmayan tutarsızlık bildirimleri; [atlanan] sayısına ve [hatalar]a girmez. */
    val uyarilar: List<String> = emptyList(),
    /** Yerel dosyasına içerik yazılan proje kimlikleri (Faz 16+ tam hata dialogu için). */
    val cekilenPidler: List<String> = emptyList(),
    /** Uzak dosyası güncellenen/yüklenen proje kimlikleri (Faz 16+ tam hata dialogu için). */
    val yuklenenPidler: List<String> = emptyList(),
)

/** Hata metnine eklenecek teşhis etiketi: kod varsa `(HTTP 403)`, yoksa `(ağ/oturum)`. */
private fun kodEtiketi(kod: Int?): String = if (kod != null) "(HTTP $kod)" else "(ağ/oturum)"

interface DriveApi {
    suspend fun listProjectFiles(): List<DriveProjectFile>?
    suspend fun listSharedWithMeProjectFiles(): List<DriveProjectFile>? = emptyList()
    suspend fun listFolderProjectFiles(folderId: String): List<DriveProjectFile>? = emptyList()
    suspend fun downloadFileToByteArray(driveId: String): ByteArray?
    suspend fun getOrCreateRootFolder(): String?
    suspend fun uploadFile(
        name: String,
        content: ByteArray,
        mimeType: String = "application/json",
        driveFolderId: String? = null,
    ): String?
    suspend fun updateFileContent(
        driveId: String,
        content: ByteArray,
        mimeType: String = "application/json",
    ): Boolean
    suspend fun findFileByName(fileName: String, parentFolderId: String? = null): String?

    /** Dosyayı çöp kutusuna taşır; sahibi değilse/desteklenmiyorsa false. */
    suspend fun trashFile(driveId: String): Boolean = false

    suspend fun getSharedProjectJson(fid: String): Pair<String, ByteArray>? = null

    suspend fun downloadInviteEnvelope(fid: String): ByteArray? = null

    /**
     * `LabMate_Mine.json` dizinini okur (masaüstü `dizin_oku` paritesi).
     *
     * Dosya henüz yokken keşif `boş JsonObject` ile devam eder; bağlantı/izin
     * hatasında `null` döner (senkron uyarısı üretilir).
     */
    suspend fun dizinOku(
        dosyaAdi: String = DriveDizin.DIZIN_MINE_ADI,
        parentFolderId: String? = null,
    ): JsonObject? = JsonObject()

    suspend fun dizinYaz(
        dizin: JsonObject,
        dosyaAdi: String = DriveDizin.DIZIN_MINE_ADI,
        parentFolderId: String? = null,
    ): Boolean = false

    suspend fun dizinGuncelle(
        girdi: JsonObject,
        dosyaAdi: String = DriveDizin.DIZIN_MINE_ADI,
        parentFolderId: String? = null,
    ): Boolean = false

    suspend fun listSharedWithMeFolders(): List<DriveProjectFile>? = emptyList()

    /** Verilen klasörün altındaki alt klasörleri listeler (envanter/projeler/<pid> keşfi için). */
    suspend fun listSubfolders(parentFolderId: String): List<DriveProjectFile>? = null

    /** Klasör veya dosyayı belirtilen e-posta adresiyle paylaşır (writer/reader). */
    suspend fun shareFolder(folderId: String, email: String, role: String = "writer"): Boolean = false

    /**
     * Son Drive HTTP durum kodu (Faz 15b).
     *
     * İstek hiç atılmadıysa (OAuth token yok/refresh başarısız, ağ hatası) null döner ve
     * hata metnine `(ağ/oturum)` olarak yansır. Yalnızca durum kodu taşır; body/URL/token
     * asla saklanmaz. Varsayılan implementasyon null döner → mevcut sahte [DriveApi]
     * sınıfları değişmeden derlenir; testler override ederek teşhisi doğrular.
     */
    fun lastHttpCode(): Int? = null
}

private data class SyncFingerprint(
    val remoteId: String,
    val remoteModifiedTime: String?,
    val localMtime: Long,
    val localLength: Long,
)

class DriveProjectSync(
    private val drive: DriveApi,
    private val projectsDir: File,
    private val uploadsDir: String?,
    private val decrypt: ((String, ByteArray) -> ByteArray?)? = null,
) {

    private val kilit = Mutex()
    private val silinenler = DeletedProjectsStore(projectsDir)
    private val syncFingerprints = ConcurrentHashMap<String, SyncFingerprint>()

    /**
     * Kullanıcı senkron sırasında bir projeye tıkladığında / o sayfaya girdiğinde
     * devam eden senkron döngüsü bir sonraki adımda doğrudan bu projeyi işler.
     */
    @Volatile
    var oncelikliProjeId: String? = null

    suspend fun sync(
        bilinenKlasorIdleri: Map<String, String> = emptyMap(),
        oncelikliPid: String? = null,
        onProjeGuncellendi: (suspend (String) -> Unit)? = null,
    ): DriveSyncResult =
        withContext(Dispatchers.IO) {
            if (!oncelikliPid.isNullOrBlank()) {
                oncelikliProjeId = oncelikliPid
            }
            if (!kilit.tryLock()) {
                return@withContext DriveSyncResult(0, 0, 0, listOf("Senkronizasyon zaten çalışıyor"))
            }
            try {
                senkronla(bilinenKlasorIdleri, onProjeGuncellendi)
            } finally {
                kilit.unlock()
            }
        }

    private suspend fun senkronla(
        bilinenKlasorIdleri: Map<String, String>,
        onProjeGuncellendi: (suspend (String) -> Unit)? = null,
    ): DriveSyncResult {
        val durum = Durum()
        val kokListe: List<DriveProjectFile> = drive.listProjectFiles() ?: run {
            // [Faz 15b] Listeleme reddedildi mi (HTTP 403/429) yoksa ağ/oturum mu
            // ayrıştırılsın ki UI'daki kırpılmış hata yerine gerçek neden görünsün.
            durum.kokListeHatasi("Drive listesi alınamadı ${kodEtiketi(drive.lastHttpCode())}")
            emptyList()
        }

        val uzakListe = kesifListesi(kokListe, bilinenKlasorIdleri.values.toSet(), durum)

        val uzakGruplar = LinkedHashMap<String, MutableList<DriveProjectFile>>()
        for (dosya in uzakListe) {
            val aday = pidAdayi(dosya.name)
            when {
                aday == null -> durum.hata("Geçersiz uzak dosya adı: ${dosya.name}")
                !guvenliPid(aday) -> durum.hata("Güvensiz proje adı: ${dosya.name}")
                else -> uzakGruplar.getOrPut(aday) { mutableListOf() }.add(dosya)
            }
        }

        val yerelGruplar = yerelTara()

        val kalanPidler = LinkedHashSet<String>()
        oncelikliProjeId?.takeIf { it in uzakGruplar || it in yerelGruplar }?.let { kalanPidler.add(it) }
        kalanPidler.addAll(uzakGruplar.keys)
        kalanPidler.addAll(yerelGruplar.keys)

        val kokGerekli = kokListe != null && kalanPidler.any { pid ->
            uzakGruplar[pid] == null && bilinenKlasorIdleri[pid].isNullOrBlank()
        }
        var kokIdDenendi = kokGerekli
        var kokId = if (kokGerekli) drive.getOrCreateRootFolder() else null
        val kokIdSagla: suspend () -> String? = {
            if (!kokIdDenendi) {
                kokIdDenendi = true
                kokId = drive.getOrCreateRootFolder()
            }
            kokId
        }

        val silinenPidler = silinenler.all().keys

        // 1. Kullanıcının o an görüntülediği öncelikli proje varsa hemen ve ilk sırada işle
        val aktifOncelik = oncelikliProjeId
        if (aktifOncelik != null && kalanPidler.remove(aktifOncelik)) {
            senkronlaProje(
                aktifOncelik, uzakGruplar, yerelGruplar, bilinenKlasorIdleri,
                silinenPidler, kokIdSagla, kokId, durum, onProjeGuncellendi
            )
        }

        // 2. Kalan projeleri kontrollü paralellikle (aynı anda en fazla 3 istek) eşitle
        if (kalanPidler.isNotEmpty()) {
            val pidListesi = kalanPidler.toList()
            kalanPidler.clear()
            val semafor = Semaphore(3)
            coroutineScope {
                pidListesi.map { pid ->
                    async {
                        semafor.withPermit {
                            senkronlaProje(
                                pid, uzakGruplar, yerelGruplar, bilinenKlasorIdleri,
                                silinenPidler, kokIdSagla, kokId, durum, onProjeGuncellendi
                            )
                        }
                    }
                }.awaitAll()
            }
        }

        return durum.sonuc()
    }

    private suspend fun senkronlaProje(
        pid: String,
        uzakGruplar: Map<String, MutableList<DriveProjectFile>>,
        yerelGruplar: Map<String, YerelKayit>,
        bilinenKlasorIdleri: Map<String, String>,
        silinenPidler: Set<String>,
        kokIdSagla: suspend () -> String?,
        kokId: String?,
        durum: Durum,
        onProjeGuncellendi: (suspend (String) -> Unit)?
    ) {
        val uzak = uzakGruplar[pid]
        val yerel = yerelGruplar[pid]
        val ad = yerel?.dosya?.name ?: uzak?.firstOrNull()?.name ?: adUret(pid)
        if (pid in silinenPidler) {
            // Tombstone: proje bu cihazda silindi → asla geri indirilmez.
            uzak?.forEach { dosya ->
                try {
                    drive.trashFile(dosya.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            yerel?.dosya?.delete()
            return
        }
        val oncekiCekilen = durum.cekilen
        try {
            when {
                uzak == null && yerel != null -> {
                    if (bilinenKlasorIdleri[pid].isNullOrBlank()) {
                        kokIdSagla()
                    }
                    yerelYukle(pid, yerel.dosya, kokId, bilinenKlasorIdleri[pid], durum)
                }
                uzak != null && yerel == null -> uzakTekIndir(pid, uzak, durum)
                uzak != null && yerel != null -> {
                    birlestir(pid, uzak, yerel, bilinenKlasorIdleri[pid], kokIdSagla, durum)
                }
            }
            if (durum.cekilen > oncekiCekilen) {
                try {
                    onProjeGuncellendi?.invoke(pid)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            durum.hata("İşlenemedi: $ad (${e.javaClass.simpleName})")
        }
    }

    private suspend fun kesifListesi(
        kokListe: List<DriveProjectFile>,
        bilinenKlasorIdleri: Set<String>,
        durum: Durum,
    ): List<DriveProjectFile> = coroutineScope {
        val kaynaklar = java.util.Collections.synchronizedList(mutableListOf<List<DriveProjectFile>>())
        kaynaklar.add(kokListe)

        val paylasilanDeferred = async {
            try {
                drive.listSharedWithMeProjectFiles()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        val bilinenKlasorDeferred = bilinenKlasorIdleri.filter { it.isNotBlank() }.map { sfid ->
            async {
                val res = try {
                    drive.listFolderProjectFiles(sfid)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                sfid to res
            }
        }

        val paylasilanKlasorlerDeferred = async {
            try {
                drive.listSharedWithMeFolders()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        val dizinDeferred = async {
            try {
                drive.dizinOku()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        val paylasilan = paylasilanDeferred.await()
        if (paylasilan != null) {
            kaynaklar.add(paylasilan)
        } else {
            durum.uyari("Paylaşılan dosyalar listelenemedi")
        }

        for (d in bilinenKlasorDeferred) {
            val (sfid, klasor) = d.await()
            if (klasor != null) {
                kaynaklar.add(klasor)
            } else {
                durum.uyari("Bilinen klasör listelenemedi: $sfid")
            }
        }

        val paylasilanKlasorler = paylasilanKlasorlerDeferred.await()
        if (paylasilanKlasorler == null) {
            durum.uyari("Paylaşılan klasör listesi alınamadı ${kodEtiketi(drive.lastHttpCode())}")
        } else {
            val validKlasorler = paylasilanKlasorler.filter { it.id.isNotBlank() }
            if (validKlasorler.isNotEmpty()) {
                val sonuclar = validKlasorler.map { klasor ->
                    async {
                        val res = try {
                            drive.listFolderProjectFiles(klasor.id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        klasor.id to res
                    }
                }.awaitAll()
                for ((id, dosyalar) in sonuclar) {
                    if (dosyalar != null) {
                        kaynaklar.add(dosyalar)
                    } else {
                        durum.uyari("Klasör taranamadı: $id ${kodEtiketi(drive.lastHttpCode())}")
                    }
                }
            }
        }

        val dizin = dizinDeferred.await()
        if (dizin == null) {
            durum.uyari("Dizin okunamadı ${kodEtiketi(drive.lastHttpCode())}")
        } else {
            dizinGirdilerindenTara(dizin, kaynaklar, durum)
        }

        val gorulenIdler = HashSet<String>()
        val sonuc = ArrayList<DriveProjectFile>()
        for (kaynak in kaynaklar) {
            for (dosya in kaynak) {
                if (gorulenIdler.add(dosya.id)) sonuc.add(dosya)
            }
        }
        sonuc
    }

    private suspend fun klasorTara(
        folderId: String,
        kaynaklar: MutableList<List<DriveProjectFile>>,
        durum: Durum,
    ) {
        val dosyalar = try {
            drive.listFolderProjectFiles(folderId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (dosyalar == null) {
            durum.uyari("Klasör taranamadı: $folderId ${kodEtiketi(drive.lastHttpCode())}")
        } else {
            kaynaklar.add(dosyalar)
        }
    }

    private suspend fun dizinGirdilerindenTara(
        dizin: JsonObject,
        kaynaklar: MutableList<List<DriveProjectFile>>,
        durum: Durum,
    ) {
        val projeler = dizin.get("projeler")?.takeIf { it.isJsonArray }?.asJsonArray ?: return
        val kestirilenPidler = HashSet<String>()
        for (kaynak in kaynaklar) {
            for (dosya in kaynak) {
                pidAdayi(dosya.name)?.let { kestirilenPidler.add(it) }
            }
        }
        val folderTasks = mutableListOf<String>()
        for (el in projeler) {
            val girdi = el as? JsonObject ?: continue
            val pid = dizinMetni(girdi, "pid") ?: continue
            val driveId = dizinMetni(girdi, "drive_id")
            val folderId = dizinMetni(girdi, "folder_id")
            if (driveId != null && pid !in kestirilenPidler) {
                kaynaklar.add(
                    listOf(
                        DriveProjectFile(
                            id = driveId,
                            name = adUret(pid),
                            modifiedTime = Instant.now().toString(),
                            size = null,
                        ),
                    ),
                )
                kestirilenPidler.add(pid)
            }
            if (folderId != null) {
                folderTasks.add(folderId)
            }
        }
        if (folderTasks.isNotEmpty()) {
            val sonuclar = coroutineScope {
                folderTasks.map { fid ->
                    async {
                        val res = try {
                            drive.listFolderProjectFiles(fid)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        fid to res
                    }
                }.awaitAll()
            }
            for ((fid, dosyalar) in sonuclar) {
                if (dosyalar != null) {
                    kaynaklar.add(dosyalar)
                } else {
                    durum.uyari("Klasör taranamadı: $fid ${kodEtiketi(drive.lastHttpCode())}")
                }
            }
        }
    }

    private fun dizinMetni(girdi: JsonObject, alan: String): String? =
        girdi.get(alan)
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun yerelTara(): Map<String, YerelKayit> {
        val kayitlar = LinkedHashMap<String, YerelKayit>()
        val adaylar = projectsDir.listFiles() ?: return kayitlar
        for (dosya in adaylar) {
            if (!dosya.isFile) continue
            val aday = pidAdayi(dosya.name) ?: continue
            if (!guvenliPid(aday)) continue
            val mevcut = kayitlar[aday]
            val yerelMtime = dosya.lastModified().coerceAtLeast(0L)
            if (mevcut == null) {
                kayitlar[aday] = YerelKayit(dosya, yerelMtime)
                continue
            }
            val jsonKazandi = mevcut.dosya.name.endsWith(EK_ENC) && dosya.name.endsWith(EK_JSON)
            val kaynak = if (jsonKazandi) dosya else mevcut.dosya
            kayitlar[aday] = YerelKayit(kaynak, maxOf(mevcut.mtime, yerelMtime))
        }
        return kayitlar
    }

    private suspend fun uzakTekIndir(pid: String, uzak: List<DriveProjectFile>, durum: Durum) {
        val secili = enYeniUzak(uzak) ?: return
        val icerik = uzakIcerikAl(pid, secili, durum) ?: return
        val uzakObj = jsonNesnesi(icerik) ?: run {
            durum.hata("Geçersiz JSON: ${secili.name}")
            return
        }
        val ekIndirildi = projeDefterEkleriniIndir(pid, uzakObj)
        val yazilacak = if (ekIndirildi) {
            kanonik(uzakObj.toString()).toByteArray(Charsets.UTF_8)
        } else {
            icerik
        }
        if (yerelYaz(pid, yazilacak, durum)) {
            durum.cekildi(pid)
            val hedef = File(projectsDir, adUret(pid))
            if (hedef.exists()) {
                syncFingerprints[pid] = SyncFingerprint(
                    remoteId = secili.id,
                    remoteModifiedTime = secili.modifiedTime,
                    localMtime = hedef.lastModified(),
                    localLength = hedef.length(),
                )
            }
        }
    }

    /**
     * Masaüstü `window.py:2439-2485` ve `drive.py:793-822` paritesi:
     * Projenin `dosyalar[]` listesindeki yerel olarak mevcut ancak `drive_id`'si henüz
     * olmayan dosyaları (ör. dışa aktarılan `.tex` raporları, eklenen belgeler/görseller)
     * Drive'daki proje klasörüne yükler ve `drive_id` alanını JSON nesnesine yazar.
     * Böylece masaüstü uygulaması dosyaya tıklandığında `drive_id` üzerinden indirebilir.
     */
    private suspend fun projeDosyalariniYukle(
        projeObj: JsonObject,
        sfid: String?,
        kokIdSagla: suspend () -> String?,
    ): Boolean {
        val dosyalarArr = projeObj.get("dosyalar")?.takeIf { it.isJsonArray }?.asJsonArray
        val yuklenecekler = mutableListOf<Pair<JsonObject, File>>()
        if (dosyalarArr != null) {
            for (el in dosyalarArr) {
                val dObj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val tip = dizinMetni(dObj, "type") ?: "file"
                if (tip != "file") continue
                val politika = dizinMetni(dObj, "storage_policy") ?: "AUTO"
                if (politika == "FORCE_LOCAL") continue
                val mevcutDriveId = dizinMetni(dObj, "drive_id")
                val kirli = dObj.get("_dirty_upload")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
                if (mevcutDriveId != null && !kirli) continue
                val yerelYol = dizinMetni(dObj, "path") ?: continue
                val yerelDosya = File(yerelYol)
                if (yerelDosya.isFile && yerelDosya.canRead()) {
                    yuklenecekler.add(dObj to yerelDosya)
                }
            }
        }

        // Lab defteri eklerindeki (resimler vb.) henüz drive_id'si olmayan yerel dosyaları da topla
        val defterEkleri = mutableListOf<Pair<JsonObject, File>>()
        val defterArr = projeObj.get("lab_defteri")?.takeIf { it.isJsonArray }?.asJsonArray
        if (defterArr != null) {
            for (notEl in defterArr) {
                val notObj = notEl.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val eklerArr = notObj.get("ekler")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                for (ekEl in eklerArr) {
                    val ekObj = ekEl.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val ekTur = dizinMetni(ekObj, "type") ?: "image"
                    if (ekTur == "deney") continue
                    if (dizinMetni(ekObj, "drive_id") != null) continue
                    val yerelYol = dizinMetni(ekObj, "path") ?: continue
                    val yerelDosya = File(yerelYol)
                    if (yerelDosya.isFile && yerelDosya.canRead()) {
                        defterEkleri.add(ekObj to yerelDosya)
                    }
                }
            }
        }

        if (yuklenecekler.isEmpty() && defterEkleri.isEmpty()) return false

        var projeKlasorId = dizinMetni(projeObj, "shared_drive_folder_id")
            ?: sfid?.takeIf { it.isNotBlank() }

        if (projeKlasorId == null) {
            val kokId = kokIdSagla()
            if (kokId != null) {
                val projeAdi = dizinMetni(projeObj, "ad") ?: "Adsız Proje"
                val altKlasor = drive.listSubfolders(kokId)?.firstOrNull { it.name == projeAdi }?.id
                    ?: drive.uploadFile(projeAdi, ByteArray(0), "application/vnd.google-apps.folder", kokId)
                if (altKlasor != null) {
                    projeKlasorId = altKlasor
                    projeObj.addProperty("shared_drive_folder_id", altKlasor)
                } else {
                    projeKlasorId = kokId
                }
            }
        }

        suspend fun klasorDriveIdCoz(labmateFolderId: String?): String? {
            if (labmateFolderId.isNullOrBlank() || dosyalarArr == null) return projeKlasorId
            val klasorDugumu = dosyalarArr.asSequence()
                .mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
                .find { dizinMetni(it, "id") == labmateFolderId && dizinMetni(it, "type") == "folder" }
                ?: return projeKlasorId
            dizinMetni(klasorDugumu, "drive_id")?.let { return it }
            val ustDriveId = klasorDriveIdCoz(dizinMetni(klasorDugumu, "parent"))
            val klasorAdi = dizinMetni(klasorDugumu, "name") ?: "Klasör"
            val yeniId = (if (ustDriveId != null) drive.listSubfolders(ustDriveId)?.firstOrNull { it.name == klasorAdi }?.id else null)
                ?: drive.uploadFile(klasorAdi, ByteArray(0), "application/vnd.google-apps.folder", ustDriveId)
            if (yeniId != null) {
                klasorDugumu.addProperty("drive_id", yeniId)
                return yeniId
            }
            return ustDriveId
        }

        var degisti = false
        for ((dObj, yerelDosya) in yuklenecekler) {
            val dosyaAdi = dizinMetni(dObj, "name") ?: yerelDosya.name
            val hedefKlasorId = klasorDriveIdCoz(dizinMetni(dObj, "parent"))
            val mime = FileOpenRouter.mimeTypeFor(dosyaAdi)
            val bytes = try {
                yerelDosya.readBytes()
            } catch (_: Exception) {
                continue
            }
            val mevcutDriveId = dizinMetni(dObj, "drive_id")
                ?: if (hedefKlasorId != null) drive.findFileByName(dosyaAdi, hedefKlasorId) else null
            val yuklenenId = if (mevcutDriveId != null && drive.updateFileContent(mevcutDriveId, bytes, mime)) {
                mevcutDriveId
            } else {
                drive.uploadFile(dosyaAdi, bytes, mime, hedefKlasorId)
            }
            if (yuklenenId != null) {
                dObj.addProperty("drive_id", yuklenenId)
                dObj.remove("_dirty_upload")
                degisti = true
            }
        }

        for ((ekObj, yerelDosya) in defterEkleri) {
            val dosyaAdi = dizinMetni(ekObj, "name") ?: yerelDosya.name
            val mime = FileOpenRouter.mimeTypeFor(dosyaAdi)
            val bytes = try {
                yerelDosya.readBytes()
            } catch (_: Exception) {
                continue
            }
            val mevcutDriveId = if (projeKlasorId != null) drive.findFileByName(dosyaAdi, projeKlasorId) else null
            val yuklenenId = if (mevcutDriveId != null && drive.updateFileContent(mevcutDriveId, bytes, mime)) {
                mevcutDriveId
            } else {
                drive.uploadFile(dosyaAdi, bytes, mime, projeKlasorId)
            }
            if (yuklenenId != null) {
                ekObj.addProperty("drive_id", yuklenenId)
                if (dizinMetni(ekObj, "ext") == null) {
                    val ext = yerelDosya.extension.lowercase().ifBlank { "jpg" }
                    ekObj.addProperty("ext", ext)
                }
                degisti = true
            }
        }
        return degisti
    }

    /**
     * PC'den veya başka cihazdan Drive'a yüklenmiş lab defteri eklerini (`lab_defteri[].ekler[]`)
     * yerel `path` Android cihazda mevcut değilse `drive_id` üzerinden indirir ve yerel dosya yolunu
     * hem `ekler[].path` hem de `images[]` dizisinde günceller.
     */
    private suspend fun projeDefterEkleriniIndir(
        pid: String,
        projeObj: JsonObject,
    ): Boolean {
        val defterArr = projeObj.get("lab_defteri")?.takeIf { it.isJsonArray }?.asJsonArray ?: return false
        var degisti = false
        val hedefKlasor = File(projectsDir, "files_$pid")
        for (notEl in defterArr) {
            val notObj = notEl.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val eklerArr = notObj.get("ekler")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
            for (ekEl in eklerArr) {
                val ekObj = ekEl.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val ekTur = dizinMetni(ekObj, "type") ?: "image"
                if (ekTur == "deney") continue
                val driveId = dizinMetni(ekObj, "drive_id") ?: continue
                val mevcutYol = dizinMetni(ekObj, "path")
                if (mevcutYol != null && File(mevcutYol).isFile) continue

                val ham = try {
                    drive.downloadFileToByteArray(driveId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } ?: continue
                if (ham.isEmpty() || ham.size.toLong() > MAKS_INDIRME) continue

                val hamAd = dizinMetni(ekObj, "name")?.let { File(it).name }?.takeIf { it.isNotBlank() }
                val ext = dizinMetni(ekObj, "ext")?.lowercase()?.takeIf { it.all { ch -> ch.isLetterOrDigit() } }
                    ?: hamAd?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotBlank() }
                    ?: "jpg"
                val guvenliAd = (hamAd ?: "drive_${driveId.take(10)}.$ext")
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dosyaAdi = if (guvenliAd.contains('.')) guvenliAd else "$guvenliAd.$ext"

                if (!hedefKlasor.exists()) hedefKlasor.mkdirs()
                val hedefDosya = File(hedefKlasor, "${driveId.take(8)}_$dosyaAdi")
                val yazildi = try {
                    FileOutputStream(hedefDosya).use { it.write(ham) }
                    hedefDosya.isFile && hedefDosya.length() > 0L
                } catch (_: Exception) {
                    false
                }
                if (!yazildi) continue

                val yeniYol = hedefDosya.absolutePath
                ekObj.addProperty("path", yeniYol)
                if (dizinMetni(ekObj, "ext") == null) {
                    ekObj.addProperty("ext", ext)
                }

                // Android UI `images[]` üzerinden görsel gösterdiği için `images[]` dizisini de güncelle
                val imagesArr = notObj.get("images")?.takeIf { it.isJsonArray }?.asJsonArray
                if (imagesArr != null) {
                    var degistirildi = false
                    for (i in 0 until imagesArr.size()) {
                        val el = imagesArr.get(i)
                        val s = el?.takeIf { it.isJsonPrimitive }?.asString?.trim() ?: continue
                        if (s == mevcutYol || s == driveId || (hamAd != null && (s == hamAd || File(s).name == hamAd))) {
                            imagesArr.set(i, com.google.gson.JsonPrimitive(yeniYol))
                            degistirildi = true
                        }
                    }
                    if (!degistirildi) {
                        var zatenVar = false
                        for (i in 0 until imagesArr.size()) {
                            if (imagesArr.get(i)?.takeIf { it.isJsonPrimitive }?.asString == yeniYol) {
                                zatenVar = true
                                break
                            }
                        }
                        if (!zatenVar) {
                            imagesArr.add(com.google.gson.JsonPrimitive(yeniYol))
                        }
                    }
                } else {
                    val yeniImages = com.google.gson.JsonArray()
                    yeniImages.add(com.google.gson.JsonPrimitive(yeniYol))
                    notObj.add("images", yeniImages)
                }
                degisti = true
            }
        }
        return degisti
    }

    private suspend fun birlestir(
        pid: String,
        uzak: List<DriveProjectFile>,
        yerel: YerelKayit,
        sfid: String?,
        kokIdSagla: suspend () -> String?,
        durum: Durum,
    ) {
        val secili = enYeniUzak(uzak) ?: return

        val bulutMs = DriveMerge.parseDriveTime(secili.modifiedTime)
        val cek = DriveMerge.needsPull(yerel.mtimeOrNull(), secili.modifiedTime, TOLERANS_SN)
        val ister =
            bulutMs != null && yerel.mtimeOrNull() != null &&
                (yerel.mtime - bulutMs) / 1000.0 > TOLERANS_SN
        // [Faz 15c] Hiçbir taraf zamanla öne çıkmıyorsa (tutarlılık varsayımı) sessiz kaybı
        // kapatmak için içerik indirilip kanonik olarak karşılaştırılır; farklıysa güvenli
        // birleştirme uygulanır. Eski davranışta bu durumda hiçbir şey yapılmıyordu.
        val denetim = !cek && !ister
        if (denetim) {
            val fp = syncFingerprints[pid]
            if (fp != null && fp.remoteId == secili.id && fp.remoteModifiedTime == secili.modifiedTime &&
                fp.localMtime == yerel.mtime && fp.localLength == yerel.dosya.length()
            ) {
                // Bu dosya çifti zaten önceki senkron turunda doğrulanmış ve o zamandan beri
                // ne uzakta ne yerelde hiçbir değişiklik yapılmamış; tekrar indirmeye gerek yok.
                return
            }
        }

        val yerelHam = yerel.dosya.readBytes()
        val yerelIcerik = if (yerel.dosya.name.endsWith(EK_ENC)) {
            cozz(yerel.dosya.name, yerelHam) ?: run {
                durum.hata("Şifreli proje çözülemedi: $pid")
                return
            }
        } else {
            yerelHam
        }
        val yerelObj = jsonNesnesi(yerelIcerik) ?: run {
            durum.hata("Geçersiz JSON: ${yerel.dosya.name}")
            return
        }

        val uzakIcerik = uzakIcerikAl(pid, secili, durum) ?: return
        val uzakObj = jsonNesnesi(uzakIcerik) ?: run {
            durum.hata("Geçersiz JSON: ${secili.name}")
            return
        }

        val kanonikYerel = kanonik(String(yerelIcerik, Charsets.UTF_8))
        val kanonikUzak = kanonik(String(uzakIcerik, Charsets.UTF_8))

        if (denetim && kanonikYerel == kanonikUzak) {
            // İçerik aynı olsa bile yerelde henüz Drive'a yüklenmemiş dosya varsa yükle
            val dosyaYuklendi = projeDosyalariniYukle(yerelObj, sfid, kokIdSagla)
            val ekIndirildi = projeDefterEkleriniIndir(pid, yerelObj)
            if (ekIndirildi && !dosyaYuklendi) {
                val yeniYerel = kanonik(yerelObj.toString()).toByteArray(Charsets.UTF_8)
                if (yerelYaz(pid, yeniYerel, durum)) durum.cekildi(pid)
            }
            syncFingerprints[pid] = SyncFingerprint(
                remoteId = secili.id,
                remoteModifiedTime = secili.modifiedTime,
                localMtime = yerel.dosya.lastModified(),
                localLength = yerel.dosya.length(),
            )
            if (!dosyaYuklendi) return
        } else if (denetim) {
            // Hata değil uyarı: sayaçlar artmaz, işlem yine de tamamlanır.
            durum.uyari("Zamanlar uyumsuz ama içerik farklı: $pid")
        }

        // Denetim yolunda da base = uzak: cloud-wins skeller, union alanlar (dosyalar/
        // todo_list/deleted_todo_ids) korunur — masaüstü paritesiyle aynı güvenli birleştirme.
        val birlesik = if (cek || denetim) {
            DriveMerge.mergeProjectData(uzakObj, yerelObj, uploadsDir)
        } else {
            DriveMerge.mergeProjectData(yerelObj, uzakObj, uploadsDir)
        }
        projeDosyalariniYukle(birlesik, sfid, kokIdSagla)
        val birlesikKanon = kanonik(birlesik.toString())

        if (birlesikKanon != kanonikUzak) {
            val baytlar = birlesikKanon.toByteArray(Charsets.UTF_8)
            val guncellendi = drive.updateFileContent(
                secili.id,
                baytlar,
            )
            // Aynı projenin Drive'daki diğer kopyalarını da (ör. hem kök klasör hem proje alt klasörü)
            // güncel tut ki masaüstü hangi kopyayı okursa okusun eski sürümle karşılaşmasın.
            for (diger in uzak) {
                if (diger.id != secili.id) {
                    drive.updateFileContent(diger.id, baytlar)
                }
            }
            if (guncellendi) {
                durum.yuklendi(pid)
            } else {
                // [Faz 15b] Reddin nedeni UI'da okunabilsin diye durum kodu eklenir.
                durum.hata(
                    "Uzak dosya güncellenemedi: ${secili.name} ${kodEtiketi(drive.lastHttpCode())}",
                )
            }
        }
        val ekIndirildi = projeDefterEkleriniIndir(pid, birlesik)
        val yerelKanon = if (ekIndirildi) kanonik(birlesik.toString()) else birlesikKanon
        if (yerelKanon != kanonikYerel) {
            if (yerelYaz(pid, yerelKanon.toByteArray(Charsets.UTF_8), durum)) durum.cekildi(pid)
        }
        syncFingerprints[pid] = SyncFingerprint(
            remoteId = secili.id,
            remoteModifiedTime = secili.modifiedTime,
            localMtime = yerel.dosya.lastModified(),
            localLength = yerel.dosya.length(),
        )
    }

    private suspend fun yerelYukle(
        pid: String,
        dosya: File,
        kokId: String?,
        sfid: String?,
        durum: Durum,
    ) {
        val ad = adUret(pid)
        val ham = dosya.readBytes()
        val icerik = if (dosya.name.endsWith(EK_ENC)) {
            cozz(dosya.name, ham) ?: run {
                durum.hata("Şifreli proje çözülemedi: $pid")
                return
            }
        } else {
            ham
        }
        val yerelObj = jsonNesnesi(icerik) ?: run {
            durum.hata("Geçersiz JSON: ${dosya.name}")
            return
        }
        val hedef = sfid?.takeIf { it.isNotBlank() } ?: kokId
        if (hedef == null) {
            durum.hata("Kök klasör alınamadı: $ad")
            return
        }
        val dosyaDegisti = projeDosyalariniYukle(yerelObj, sfid) { kokId }
        val guncelIcerik = if (dosyaDegisti) {
            val yeniBytes = kanonik(yerelObj.toString()).toByteArray(Charsets.UTF_8)
            yerelYaz(pid, yeniBytes, durum)
            yeniBytes
        } else {
            icerik
        }
        val mevcut = drive.findFileByName(ad, hedef)
        val guncelSfid = dizinMetni(yerelObj, "shared_drive_folder_id") ?: sfid?.takeIf { it.isNotBlank() }
        if (mevcut != null) {
            if (drive.updateFileContent(mevcut, guncelIcerik)) {
                durum.yuklendi(pid)
                syncFingerprints[pid] = SyncFingerprint(
                    remoteId = mevcut,
                    remoteModifiedTime = null,
                    localMtime = dosya.lastModified(),
                    localLength = dosya.length(),
                )
                if (!guncelSfid.isNullOrBlank() && guncelSfid != hedef) {
                    val altMevcut = drive.findFileByName(ad, guncelSfid)
                    if (altMevcut != null) {
                        drive.updateFileContent(altMevcut, guncelIcerik)
                    } else {
                        drive.uploadFile(ad, guncelIcerik, driveFolderId = guncelSfid)
                    }
                }
            } else {
                durum.hata("Güncellenemedi: $ad ${kodEtiketi(drive.lastHttpCode())}")
            }
        } else {
            val yuklenenId = drive.uploadFile(ad, guncelIcerik, driveFolderId = hedef)
            if (yuklenenId != null) {
                durum.yuklendi(pid)
                syncFingerprints[pid] = SyncFingerprint(
                    remoteId = yuklenenId,
                    remoteModifiedTime = null,
                    localMtime = dosya.lastModified(),
                    localLength = dosya.length(),
                )
                if (!guncelSfid.isNullOrBlank() && guncelSfid != hedef) {
                    val altMevcut = drive.findFileByName(ad, guncelSfid)
                    if (altMevcut != null) {
                        drive.updateFileContent(altMevcut, guncelIcerik)
                    } else {
                        drive.uploadFile(ad, guncelIcerik, driveFolderId = guncelSfid)
                    }
                }
            } else {
                durum.hata("Yüklenemedi: $ad ${kodEtiketi(drive.lastHttpCode())}")
            }
        }
    }

    private suspend fun uzakIcerikAl(pid: String, dosya: DriveProjectFile, durum: Durum): ByteArray? {
        if (dosya.name.endsWith(EK_ENC) && decrypt == null) {
            durum.hata("Şifreli proje çözülemedi: $pid")
            return null
        }
        val ham = indir(dosya, durum) ?: return null
        if (!dosya.name.endsWith(EK_ENC)) return ham
        return cozz(dosya.name, ham) ?: run {
            durum.hata("Şifreli proje çözülemedi: $pid")
            null
        }
    }

    private suspend fun indir(dosya: DriveProjectFile, durum: Durum): ByteArray? {
        val uzakBoyut = dosya.size
        if (uzakBoyut != null && uzakBoyut > MAKS_INDIRME) {
            durum.hata("Dosya boyutu aşıldı: ${dosya.name}")
            return null
        }
        val ham = drive.downloadFileToByteArray(dosya.id) ?: run {
            // [Faz 15b] İndirme reddi (404/403/429) ile ağ-oturum sorunu ayrıştırılır.
            durum.hata("İndirilemedi: ${dosya.name} ${kodEtiketi(drive.lastHttpCode())}")
            return null
        }
        if (ham.size.toLong() > MAKS_INDIRME) {
            durum.hata("Dosya boyutu aşıldı: ${dosya.name}")
            return null
        }
        return ham
    }

    private fun cozz(kaynakAdi: String, icerik: ByteArray): ByteArray? {
        val cozucu = decrypt ?: return null
        return try {
            cozucu(kaynakAdi, icerik)
        } catch (e: Exception) {
            null
        }
    }

    private fun yerelYaz(pid: String, icerik: ByteArray, durum: Durum): Boolean {
        val hedef = File(projectsDir, adUret(pid))
        val gecici = File(projectsDir, adUret(pid) + ".tmp")
        try {
            if (gecici.exists()) gecici.delete()
            FileOutputStream(gecici).use { it.write(icerik) }
            if (gecici.renameTo(hedef)) return true
            if (hedef.exists() && hedef.delete() && gecici.renameTo(hedef)) return true
            gecici.delete()
            durum.hata("Yazılamadı: ${hedef.name}")
            return false
        } catch (e: Exception) {
            gecici.delete()
            durum.hata("Yazılamadı: ${hedef.name}")
            return false
        }
    }

    private fun enYeniUzak(dosyalar: List<DriveProjectFile>): DriveProjectFile? =
        dosyalar.maxByOrNull { DriveMerge.parseDriveTime(it.modifiedTime) ?: Long.MIN_VALUE }

    private fun pidAdayi(ad: String): String? =
        DriveProjectFileNames.projectIdFromFileName(ad)
            ?: if (ad.endsWith(EK_ENC)) {
                DriveProjectFileNames.projectIdFromFileName(ad.removeSuffix(EK_ENC))
            } else {
                null
            }

    private fun guvenliPid(pid: String): Boolean =
        pid.length <= MAX_PID_UZUNLUK && PID_DESEN.matches(pid) && !pid.contains("..")

    private fun adUret(pid: String): String =
        DriveProjectFileNames.PROJECT_FILE_PREFIX + pid + DriveProjectFileNames.PROJECT_FILE_SUFFIX

    private fun jsonNesnesi(icerik: ByteArray): JsonObject? = try {
        val kok = JsonParser.parseString(String(icerik, Charsets.UTF_8))
        if (kok != null && kok.isJsonObject) kok.asJsonObject else null
    } catch (e: Exception) {
        null
    }

    private fun kanonik(json: String): String = JsonParser.parseString(json).toString()

    private class YerelKayit(val dosya: File, val mtime: Long) {
        fun mtimeOrNull(): Long? = mtime.takeIf { it > 0L }
    }

    /**
     * Tek bir senkron turunun sayaçları.
     *
     * [hata] → ciddi sorun ([atlanan] artar, kullanıcıya düşer).
     * [uyari] → hata değil, tutarsızlık tespiti/giderilmesi (sayaçlar değişmez).
     * [cekildi]/[yuklendi] → hangi proje kimliklerine hangi yönde yazıldığını
     * Faz 16-19'daki tam hata dialogu için kayıt altına alır.
     */
    private class Durum {
        private val _cekilen = AtomicInteger(0)
        private val _yuklenen = AtomicInteger(0)
        private val _atlanan = AtomicInteger(0)
        val hatalar = java.util.Collections.synchronizedList(mutableListOf<String>())
        val uyarilar = java.util.Collections.synchronizedList(mutableListOf<String>())
        val cekilenPidler = java.util.Collections.synchronizedList(mutableListOf<String>())
        val yuklenenPidler = java.util.Collections.synchronizedList(mutableListOf<String>())

        val cekilen: Int get() = _cekilen.get()
        val yuklenen: Int get() = _yuklenen.get()
        val atlanan: Int get() = _atlanan.get()

        fun hata(mesaj: String) {
            _atlanan.incrementAndGet()
            hatalar.add(mesaj)
        }

        fun kokListeHatasi(mesaj: String) {
            hatalar.add(mesaj)
        }

        fun uyari(mesaj: String) {
            uyarilar.add(mesaj)
        }

        fun cekildi(pid: String) {
            _cekilen.incrementAndGet()
            cekilenPidler.add(pid)
        }

        fun yuklendi(pid: String) {
            _yuklenen.incrementAndGet()
            yuklenenPidler.add(pid)
        }

        fun sonuc() = DriveSyncResult(
            cekilen,
            yuklenen,
            atlanan,
            hatalar.toList(),
            uyarilar.toList(),
            cekilenPidler.toList(),
            yuklenenPidler.toList(),
        )
    }

    private companion object {
        val PID_DESEN = Regex("[A-Za-z0-9_.-]+")
        const val EK_JSON = ".json"
        const val EK_ENC = ".enc"
        const val MAX_PID_UZUNLUK = 120
        const val TOLERANS_SN = 10.0
        val MAKS_INDIRME = 20L * 1024 * 1024
    }
}
