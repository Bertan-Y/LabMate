import Foundation

// MARK: - Senkron Sonucu

/// Bir senkron turunun özeti. Android `DriveSyncResult` 1:1 portu.
public struct DriveSyncResult: Sendable, Equatable {
    public let cekilen: Int
    public let yuklenen: Int
    public let atlanan: Int
    public let hatalar: [String]
    public let uyarilar: [String]
    public let cekilenPidler: [String]
    public let yuklenenPidler: [String]

    public init(
        cekilen: Int = 0,
        yuklenen: Int = 0,
        atlanan: Int = 0,
        hatalar: [String] = [],
        uyarilar: [String] = [],
        cekilenPidler: [String] = [],
        yuklenenPidler: [String] = []
    ) {
        self.cekilen = cekilen
        self.yuklenen = yuklenen
        self.atlanan = atlanan
        self.hatalar = hatalar
        self.uyarilar = uyarilar
        self.cekilenPidler = cekilenPidler
        self.yuklenenPidler = yuklenenPidler
    }
}

/// Şifreli (`.enc`) proje içeriğini çözen isteğe bağlı kapanış.
public typealias DriveProjectDecryptor = @Sendable (_ fileName: String, _ data: Data) -> Data?

// MARK: - Yardımcı Tipler

private struct SyncFingerprint: Sendable, Equatable {
    let remoteId: String
    let remoteModifiedTime: String?
    let localMtime: Int64
    let localLength: Int64
}

private struct YerelKayit: Sendable {
    let dosya: URL
    let mtime: Int64

    func mtimeOrNull() -> Int64? {
        mtime > 0 ? mtime : nil
    }
}

private struct DefterEkGorevi: Sendable {
    let notIndex: Int
    let ekIndex: Int
    let dosya: URL
}

private final class SyncDurum {
    private(set) var cekilen = 0
    private(set) var yuklenen = 0
    private(set) var atlanan = 0
    private(set) var hatalar: [String] = []
    private(set) var uyarilar: [String] = []
    private(set) var cekilenPidler: [String] = []
    private(set) var yuklenenPidler: [String] = []

    func hata(_ mesaj: String) {
        atlanan += 1
        hatalar.append(mesaj)
    }

    func kokListeHatasi(_ mesaj: String) {
        hatalar.append(mesaj)
    }

    func uyari(_ mesaj: String) {
        uyarilar.append(mesaj)
    }

    func cekildi(_ pid: String) {
        cekilen += 1
        cekilenPidler.append(pid)
    }

    func yuklendi(_ pid: String) {
        yuklenen += 1
        yuklenenPidler.append(pid)
    }

    func sonuc() -> DriveSyncResult {
        DriveSyncResult(
            cekilen: cekilen,
            yuklenen: yuklenen,
            atlanan: atlanan,
            hatalar: hatalar,
            uyarilar: uyarilar,
            cekilenPidler: cekilenPidler,
            yuklenenPidler: yuklenenPidler
        )
    }
}

// MARK: - DriveProjectSync

/// Drive proje senkronizasyon orkestratörü — Android `DriveProjectSync` portu.
///
/// iOS deposu projeleri `<projectsDirectory>/<pid>.json` biçiminde tuttuğu için
/// yerel dosya adlandırması buna uyarlanmıştır; Drive tarafındaki ad
/// `LM_Project_<pid>.json` olarak korunur. Silinen proje kaydı (tombstone),
/// `LabMateRepository` tüm `.json` dosyalarını proje saydığı için
/// `<baseDirectory>/deleted_projects.json` konumunda tutulur.
public actor DriveProjectSync {

    private let repository: LabMateRepository
    private let drive: DriveManager
    private let uploadsDir: String?
    private let decryptor: DriveProjectDecryptor?

    private var isSyncing = false
    private var syncFingerprints: [String: SyncFingerprint] = [:]
    private var lazyKokId: String?
    private var lazyKokIdDenendi = false

    /// Kullanıcı senkron sırasında bir projeye girdiğinde önceliklendirilecek pid.
    public private(set) var oncelikliProjeId: String?

    private let pidDesen = "^[A-Za-z0-9_.-]+$"
    private let maksIndirme = 20 * 1024 * 1024
    private let toleransSn = 10.0
    private let maksPidUzunluk = 120

    public init(
        repository: LabMateRepository,
        drive: DriveManager,
        uploadsDir: String? = nil,
        decrypt: DriveProjectDecryptor? = nil
    ) {
        self.repository = repository
        self.drive = drive
        self.uploadsDir = uploadsDir
        self.decryptor = decrypt
    }

    // MARK: Tombstone (silinen projeler)

    private var tombstoneURL: URL {
        repository.baseDirectory.appendingPathComponent("deleted_projects.json")
    }

    /// Silinen proje kimliklerini okur.
    public func deletedProjectIds() -> Set<String> {
        Set(loadDeletedProjects().keys)
    }

    /// Projeyi silinmiş olarak işaretler; sonraki senkronlarda Drive'daki kopyası geri indirilmez.
    public func markProjectDeleted(_ pid: String, zamanMs: Int64? = nil) {
        guard !pid.isEmpty else { return }
        var mevcut = loadDeletedProjects()
        mevcut[pid] = zamanMs ?? Self.nowMillis()
        writeDeletedProjects(mevcut)
    }

    /// Silinme işaretini kaldırır.
    public func clearProjectDeleted(_ pid: String) {
        var mevcut = loadDeletedProjects()
        guard mevcut.removeValue(forKey: pid) != nil else { return }
        writeDeletedProjects(mevcut)
    }

    private func loadDeletedProjects() -> [String: Int64] {
        let url = tombstoneURL
        guard let data = try? Data(contentsOf: url),
              let obj = try? JSONValue.parseObject(from: data) else {
            return [:]
        }
        var out: [String: Int64] = [:]
        for (key, value) in obj {
            if let number = value.doubleValue, number.isFinite {
                out[key] = Int64(number)
            } else {
                out[key] = 0
            }
        }
        return out
    }

    private func writeDeletedProjects(_ veri: [String: Int64]) {
        let root = Dictionary(uniqueKeysWithValues: veri.map { ($0.key, JSONValue.number(Double($0.value))) })
        guard let data = try? JSONValue.encodeObject(root, prettyPrinted: false) else { return }
        let url = tombstoneURL
        let dir = url.deletingLastPathComponent()
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        try? data.write(to: url, options: .atomic)
    }

    // MARK: Sync

    /// Kullanıcının o an görüntülediği projeyi öncelikli işaretler.
    public func setOncelikliProjeId(_ pid: String?) {
        oncelikliProjeId = pid
    }

    /// Tek senkron turu çalıştırır. Zaten çalışıyorsa hata listesiyle döner.
    public func sync(
        bilinenKlasorIdleri: [String: String] = [:],
        oncelikliPid: String? = nil,
        onProjeGuncellendi: (@Sendable (String) async -> Void)? = nil
    ) async -> DriveSyncResult {
        if let pid = oncelikliPid, !pid.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            oncelikliProjeId = pid
        }
        if isSyncing {
            return DriveSyncResult(hatalar: ["Senkronizasyon zaten çalışıyor"])
        }
        isSyncing = true
        defer { isSyncing = false }
        return await senkronla(bilinenKlasorIdleri: bilinenKlasorIdleri, onProjeGuncellendi: onProjeGuncellendi)
    }

    private func senkronla(
        bilinenKlasorIdleri: [String: String],
        onProjeGuncellendi: (@Sendable (String) async -> Void)?
    ) async -> DriveSyncResult {
        let durum = SyncDurum()
        lazyKokId = nil
        lazyKokIdDenendi = false

        let kokListe: [DriveProjectFile]
        if let liste = await drive.listProjectFiles() {
            kokListe = liste
        } else {
            durum.kokListeHatasi("Drive listesi alınamadı \(await kodEtiketi())")
            kokListe = []
        }

        let uzakListe = await kesifListesi(
            kokListe: kokListe,
            bilinenKlasorIdleri: Set(bilinenKlasorIdleri.values),
            durum: durum
        )

        var uzakGruplar: [String: [DriveProjectFile]] = [:]
        var uzakPidSirasi: [String] = []
        for dosya in uzakListe {
            guard let aday = pidAdayi(uzakDosyaAdi: dosya.name) else {
                durum.hata("Geçersiz uzak dosya adı: \(dosya.name)")
                continue
            }
            guard guvenliPid(aday) else {
                durum.hata("Güvensiz proje adı: \(dosya.name)")
                continue
            }
            if uzakGruplar[aday] == nil {
                uzakGruplar[aday] = []
                uzakPidSirasi.append(aday)
            }
            uzakGruplar[aday]?.append(dosya)
        }

        let yerelGruplar = yerelTara()
        let yerelPidSirasi = yerelGruplar.keys.sorted()

        var kalanPidler: [String] = []
        var gorulenPidler = Set<String>()
        func pidEkle(_ pid: String) {
            if gorulenPidler.insert(pid).inserted {
                kalanPidler.append(pid)
            }
        }
        if let oncelik = oncelikliProjeId,
           uzakGruplar[oncelik] != nil || yerelGruplar[oncelik] != nil {
            pidEkle(oncelik)
        }
        for pid in uzakPidSirasi { pidEkle(pid) }
        for pid in yerelPidSirasi { pidEkle(pid) }

        let kokGerekli = !kokListe.isEmpty && kalanPidler.contains { pid in
            uzakGruplar[pid] == nil
                && (bilinenKlasorIdleri[pid]?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        }
        if kokGerekli {
            lazyKokIdDenendi = true
            lazyKokId = await drive.getOrCreateRootFolder()
        }

        let silinenPidler = Set(loadDeletedProjects().keys)

        let aktifOncelik = oncelikliProjeId
        if let aktif = aktifOncelik, let idx = kalanPidler.firstIndex(of: aktif) {
            kalanPidler.remove(at: idx)
            await senkronlaProje(
                pid: aktif,
                uzakGruplar: uzakGruplar,
                yerelGruplar: yerelGruplar,
                bilinenKlasorIdleri: bilinenKlasorIdleri,
                silinenPidler: silinenPidler,
                durum: durum,
                onProjeGuncellendi: onProjeGuncellendi
            )
        }

        for pid in kalanPidler {
            await senkronlaProje(
                pid: pid,
                uzakGruplar: uzakGruplar,
                yerelGruplar: yerelGruplar,
                bilinenKlasorIdleri: bilinenKlasorIdleri,
                silinenPidler: silinenPidler,
                durum: durum,
                onProjeGuncellendi: onProjeGuncellendi
            )
        }

        return durum.sonuc()
    }

    private func senkronlaProje(
        pid: String,
        uzakGruplar: [String: [DriveProjectFile]],
        yerelGruplar: [String: YerelKayit],
        bilinenKlasorIdleri: [String: String],
        silinenPidler: Set<String>,
        durum: SyncDurum,
        onProjeGuncellendi: (@Sendable (String) async -> Void)?
    ) async {
        let uzak = uzakGruplar[pid]
        let yerel = yerelGruplar[pid]
        let ad = yerel?.dosya.lastPathComponent
            ?? uzak?.first?.name
            ?? uzakDosyaAdi(pid: pid)

        if silinenPidler.contains(pid) {
            if let uzak {
                for dosya in uzak {
                    _ = await drive.trashFile(driveId: dosya.id)
                }
            }
            if let yerel {
                try? FileManager.default.removeItem(at: yerel.dosya)
            }
            return
        }

        let oncekiCekilen = durum.cekilen
        do {
            if uzak == nil, let yerel {
                if bilinenKlasorIdleri[pid]?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true {
                    _ = await kokIdSagla()
                }
                await yerelYukle(
                    pid: pid,
                    dosya: yerel.dosya,
                    bilinenKlasorId: bilinenKlasorIdleri[pid],
                    durum: durum
                )
            } else if let uzak, yerel == nil {
                await uzakTekIndir(pid: pid, uzak: uzak, durum: durum)
            } else if let uzak, let yerel {
                await birlestir(
                    pid: pid,
                    uzak: uzak,
                    yerel: yerel,
                    bilinenKlasorId: bilinenKlasorIdleri[pid],
                    durum: durum
                )
            }
            if durum.cekilen > oncekiCekilen {
                await onProjeGuncellendi?(pid)
            }
        } catch is CancellationError {
            return
        } catch {
            durum.hata("İşlenemedi: \(ad) (\(String(describing: type(of: error))))")
        }
    }

    private func kesifListesi(
        kokListe: [DriveProjectFile],
        bilinenKlasorIdleri: Set<String>,
        durum: SyncDurum
    ) async -> [DriveProjectFile] {
        var kaynaklar: [[DriveProjectFile]] = [kokListe]

        if let paylasilan = await drive.listSharedWithMeProjectFiles() {
            kaynaklar.append(paylasilan)
        } else {
            durum.uyari("Paylaşılan dosyalar listelenemedi")
        }

        for sfid in bilinenKlasorIdleri where !sfid.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            if let klasor = await drive.listFolderProjectFiles(folderId: sfid) {
                kaynaklar.append(klasor)
            } else {
                durum.uyari("Bilinen klasör listelenemedi: \(sfid)")
            }
        }

        if let paylasilanKlasorler = await drive.listSharedWithMeFolders() {
            let validKlasorler = paylasilanKlasorler.filter {
                !$0.id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            }
            for klasor in validKlasorler {
                if let dosyalar = await drive.listFolderProjectFiles(folderId: klasor.id) {
                    kaynaklar.append(dosyalar)
                } else {
                    durum.uyari("Klasör taranamadı: \(klasor.id) \(await kodEtiketi())")
                }
            }
        } else {
            durum.uyari("Paylaşılan klasör listesi alınamadı \(await kodEtiketi())")
        }

        if let dizin = await drive.dizinOku() {
            kaynaklar = await dizinGirdilerindenTara(
                dizin: dizin,
                kaynaklar: kaynaklar,
                durum: durum
            )
        } else {
            durum.uyari("Dizin okunamadı \(await kodEtiketi())")
        }

        var gorulenIdler = Set<String>()
        var sonuc: [DriveProjectFile] = []
        for kaynak in kaynaklar {
            for dosya in kaynak where gorulenIdler.insert(dosya.id).inserted {
                sonuc.append(dosya)
            }
        }
        return sonuc
    }

    private func dizinGirdilerindenTara(
        dizin: [String: JSONValue],
        kaynaklar: [[DriveProjectFile]],
        durum: SyncDurum
    ) async -> [[DriveProjectFile]] {
        var sonucKaynaklar = kaynaklar
        guard let projeler = dizin["projeler"]?.arrayValue else { return sonucKaynaklar }

        var kestirilenPidler = Set<String>()
        for kaynak in sonucKaynaklar {
            for dosya in kaynak {
                if let pid = pidAdayi(uzakDosyaAdi: dosya.name) {
                    kestirilenPidler.insert(pid)
                }
            }
        }

        var folderTasks: [String] = []
        for el in projeler {
            guard let girdi = el.objectValue else { continue }
            guard let pid = dizinMetni(girdi, "pid") else { continue }
            let driveId = dizinMetni(girdi, "drive_id")
            let folderId = dizinMetni(girdi, "folder_id")
            if let driveId, !kestirilenPidler.contains(pid) {
                let simdi = ISO8601DateFormatter().string(from: Date())
                sonucKaynaklar.append([
                    DriveProjectFile(
                        id: driveId,
                        name: uzakDosyaAdi(pid: pid),
                        modifiedTime: simdi,
                        size: nil
                    )
                ])
                kestirilenPidler.insert(pid)
            }
            if let folderId {
                folderTasks.append(folderId)
            }
        }

        for fid in folderTasks {
            if let dosyalar = await drive.listFolderProjectFiles(folderId: fid) {
                sonucKaynaklar.append(dosyalar)
            } else {
                durum.uyari("Klasör taranamadı: \(fid) \(await kodEtiketi())")
            }
        }
        return sonucKaynaklar
    }

    private func dizinMetni(_ girdi: [String: JSONValue], _ alan: String) -> String? {
        guard let deger = girdi[alan], let metin = deger.stringValue else { return nil }
        let trimmed = metin.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    // MARK: Yerel Tarama

    private func yerelTara() -> [String: YerelKayit] {
        var kayitlar: [String: YerelKayit] = [:]
        let fm = FileManager.default
        guard let adaylar = try? fm.contentsOfDirectory(
            at: repository.projectsDirectory,
            includingPropertiesForKeys: [.isRegularFileKey, .contentModificationDateKey],
            options: [.skipsHiddenFiles]
        ) else {
            return kayitlar
        }

        for dosya in adaylar {
            let isFile = (try? dosya.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile) ?? false
            guard isFile else { continue }
            guard let aday = pidAdayi(yerelDosyaAdi: dosya.lastPathComponent) else { continue }
            guard guvenliPid(aday) else { continue }
            let yerelMtime = max(0, fileMtimeMs(dosya))
            if let mevcut = kayitlar[aday] {
                let jsonKazandi = mevcut.dosya.lastPathComponent.hasSuffix(".enc")
                    && dosya.lastPathComponent.hasSuffix(".json")
                let kaynak = jsonKazandi ? dosya : mevcut.dosya
                kayitlar[aday] = YerelKayit(dosya: kaynak, mtime: max(mevcut.mtime, yerelMtime))
            } else {
                kayitlar[aday] = YerelKayit(dosya: dosya, mtime: yerelMtime)
            }
        }
        return kayitlar
    }

    // MARK: Uzak → Yerel

    private func uzakTekIndir(
        pid: String,
        uzak: [DriveProjectFile],
        durum: SyncDurum
    ) async {
        guard let secili = enYeniUzak(uzak) else { return }
        guard let icerik = await uzakIcerikAl(pid: pid, dosya: secili, durum: durum) else { return }
        guard var uzakObj = jsonNesnesi(icerik) else {
            durum.hata("Geçersiz JSON: \(secili.name)")
            return
        }

        let (ekliObj, ekIndirildi) = await projeDefterEkleriniIndir(pid: pid, projeObj: uzakObj)
        uzakObj = ekliObj
        let yazilacak: Data
        if ekIndirildi {
            yazilacak = (try? JSONValue.encodeObject(uzakObj, prettyPrinted: false)) ?? icerik
        } else {
            yazilacak = icerik
        }
        if yerelYaz(pid: pid, icerik: yazilacak, durum: durum) {
            durum.cekildi(pid)
            let hedef = yerelDosyaURL(pid: pid)
            if fileExists(hedef) {
                syncFingerprints[pid] = SyncFingerprint(
                    remoteId: secili.id,
                    remoteModifiedTime: secili.modifiedTime,
                    localMtime: fileMtimeMs(hedef),
                    localLength: fileSize(hedef)
                )
            }
        }
    }

    // MARK: Proje Dosyalarını Yükleme

    private func projeDosyalariniYukle(
        projeObj input: [String: JSONValue],
        sfid: String?
    ) async -> (obj: [String: JSONValue], changed: Bool) {
        var calisan = input
        let dosyalarArr = input["dosyalar"]?.arrayValue
        var yuklenecekler: [(index: Int, dosya: URL)] = []

        if let dosyalarArr {
            for (idx, el) in dosyalarArr.enumerated() {
                guard let dObj = el.objectValue else { continue }
                let tip = dizinMetni(dObj, "type") ?? "file"
                if tip != "file" { continue }
                let politika = dizinMetni(dObj, "storage_policy") ?? "AUTO"
                if politika == "FORCE_LOCAL" { continue }
                let mevcutDriveId = dizinMetni(dObj, "drive_id")
                let kirli = boolDogru(dObj["_dirty_upload"])
                if mevcutDriveId != nil && !kirli { continue }
                guard let yerelYol = dizinMetni(dObj, "path") else { continue }
                let yerelDosya = URL(fileURLWithPath: yerelYol)
                if isReadableFile(yerelDosya) {
                    yuklenecekler.append((idx, yerelDosya))
                }
            }
        }

        var defterEkleri: [DefterEkGorevi] = []
        if let defterArr = input["lab_defteri"]?.arrayValue {
            for (ni, notEl) in defterArr.enumerated() {
                guard let notObj = notEl.objectValue else { continue }
                guard let eklerArr = notObj["ekler"]?.arrayValue else { continue }
                for (ei, ekEl) in eklerArr.enumerated() {
                    guard let ekObj = ekEl.objectValue else { continue }
                    let ekTur = dizinMetni(ekObj, "type") ?? "image"
                    if ekTur == "deney" { continue }
                    if dizinMetni(ekObj, "drive_id") != nil { continue }
                    guard let yerelYol = dizinMetni(ekObj, "path") else { continue }
                    let yerelDosya = URL(fileURLWithPath: yerelYol)
                    if isReadableFile(yerelDosya) {
                        defterEkleri.append(DefterEkGorevi(notIndex: ni, ekIndex: ei, dosya: yerelDosya))
                    }
                }
            }
        }

        if yuklenecekler.isEmpty && defterEkleri.isEmpty {
            return (input, false)
        }

        var projeKlasorId = dizinMetni(calisan, "shared_drive_folder_id")
            ?? nonBlank(sfid)

        if projeKlasorId == nil, let kokId = await kokIdSagla() {
            let projeAdi = dizinMetni(calisan, "ad") ?? "Adsız Proje"
            let altKlasorlar = await drive.listSubfolders(parentFolderId: kokId)
            var altKlasorId: String?
            if let mevcutAlt = altKlasorlar?.first(where: { $0.name == projeAdi })?.id {
                altKlasorId = mevcutAlt
            } else {
                altKlasorId = await drive.uploadFile(
                    name: projeAdi,
                    content: Data(),
                    mimeType: DriveManager.FOLDER_MIME,
                    driveFolderId: kokId
                )
            }
            if let altKlasorId {
                projeKlasorId = altKlasorId
                calisan["shared_drive_folder_id"] = .string(altKlasorId)
            } else {
                projeKlasorId = kokId
            }
        }

        let temelKlasorId = projeKlasorId

        func klasorDriveIdCoz(
            _ labmateFolderId: String?,
            _ dosyalar: [JSONValue]
        ) async -> (id: String?, dosyalar: [JSONValue]) {
            guard let labId = labmateFolderId, !labId.isEmpty, !dosyalar.isEmpty else {
                return (temelKlasorId, dosyalar)
            }
            guard let idx = dosyalar.firstIndex(where: { el in
                guard let o = el.objectValue else { return false }
                return dizinMetni(o, "id") == labId && dizinMetni(o, "type") == "folder"
            }) else {
                return (temelKlasorId, dosyalar)
            }
            var arr = dosyalar
            guard let dugum = arr[idx].objectValue else { return (temelKlasorId, arr) }
            if let mevcut = dizinMetni(dugum, "drive_id") {
                return (mevcut, arr)
            }
            let (ustDriveId, guncelArr) = await klasorDriveIdCoz(
                dizinMetni(dugum, "parent"),
                arr
            )
            arr = guncelArr
            guard let guncelDugum = arr[idx].objectValue else {
                return (ustDriveId ?? temelKlasorId, arr)
            }
            let klasorAdi = dizinMetni(guncelDugum, "name") ?? "Klasör"
            var yeniId: String?
            if let ust = ustDriveId {
                let altKlasorlar = await drive.listSubfolders(parentFolderId: ust)
                yeniId = altKlasorlar?.first(where: { $0.name == klasorAdi })?.id
            }
            if yeniId == nil {
                yeniId = await drive.uploadFile(
                    name: klasorAdi,
                    content: Data(),
                    mimeType: DriveManager.FOLDER_MIME,
                    driveFolderId: ustDriveId
                )
            }
            if let yeniId {
                var updated = guncelDugum
                updated["drive_id"] = .string(yeniId)
                arr[idx] = .object(updated)
                return (yeniId, arr)
            }
            return (ustDriveId ?? temelKlasorId, arr)
        }

        var degisti = false

        for gorev in yuklenecekler {
            let idx = gorev.index
            let dosyalar = calisan["dosyalar"]?.arrayValue ?? []
            guard idx < dosyalar.count, let dObj = dosyalar[idx].objectValue else { continue }
            let dosyaAdi = dizinMetni(dObj, "name") ?? gorev.dosya.lastPathComponent
            let (hedefKlasorId, guncelDosyalar) = await klasorDriveIdCoz(
                dizinMetni(dObj, "parent"),
                dosyalar
            )
            calisan["dosyalar"] = .array(guncelDosyalar)
            let mime = mimeType(for: dosyaAdi)
            guard let bytes = try? Data(contentsOf: gorev.dosya) else { continue }
            guard var guncelObj = calisan["dosyalar"]?.arrayValue?[idx].objectValue else { continue }

            var mevcutDriveId = dizinMetni(guncelObj, "drive_id")
            if mevcutDriveId == nil, let hedefKlasorId {
                mevcutDriveId = await drive.findFileByName(
                    fileName: dosyaAdi,
                    parentFolderId: hedefKlasorId
                )
            }
            var yuklenenId: String?
            if let mevcutDriveId,
               await drive.updateFileContent(driveId: mevcutDriveId, content: bytes, mimeType: mime) {
                yuklenenId = mevcutDriveId
            } else {
                yuklenenId = await drive.uploadFile(
                    name: dosyaAdi,
                    content: bytes,
                    mimeType: mime,
                    driveFolderId: hedefKlasorId
                )
            }
            if let yuklenenId {
                guncelObj["drive_id"] = .string(yuklenenId)
                guncelObj.removeValue(forKey: "_dirty_upload")
                if var arr = calisan["dosyalar"]?.arrayValue, idx < arr.count {
                    arr[idx] = .object(guncelObj)
                    calisan["dosyalar"] = .array(arr)
                }
                degisti = true
            }
        }

        for gorev in defterEkleri {
            let ni = gorev.notIndex
            let ei = gorev.ekIndex
            guard var defter = calisan["lab_defteri"]?.arrayValue,
                  ni < defter.count,
                  var notObj = defter[ni].objectValue,
                  var ekler = notObj["ekler"]?.arrayValue,
                  ei < ekler.count,
                  var ekObj = ekler[ei].objectValue else {
                continue
            }
            let dosyaAdi = dizinMetni(ekObj, "name") ?? gorev.dosya.lastPathComponent
            let mime = mimeType(for: dosyaAdi)
            guard let bytes = try? Data(contentsOf: gorev.dosya) else { continue }
            var mevcutDriveId: String?
            if let projeKlasorId {
                mevcutDriveId = await drive.findFileByName(
                    fileName: dosyaAdi,
                    parentFolderId: projeKlasorId
                )
            }
            var yuklenenId: String?
            if let mevcutDriveId,
               await drive.updateFileContent(driveId: mevcutDriveId, content: bytes, mimeType: mime) {
                yuklenenId = mevcutDriveId
            } else {
                yuklenenId = await drive.uploadFile(
                    name: dosyaAdi,
                    content: bytes,
                    mimeType: mime,
                    driveFolderId: projeKlasorId
                )
            }
            if let yuklenenId {
                ekObj["drive_id"] = .string(yuklenenId)
                if dizinMetni(ekObj, "ext") == nil {
                    let ext = gorev.dosya.pathExtension.lowercased()
                    ekObj["ext"] = .string(ext.isEmpty ? "jpg" : ext)
                }
                ekler[ei] = .object(ekObj)
                notObj["ekler"] = .array(ekler)
                defter[ni] = .object(notObj)
                calisan["lab_defteri"] = .array(defter)
                degisti = true
            }
        }

        return (calisan, degisti)
    }

    // MARK: Lab Defteri Eklerini İndirme

    private func projeDefterEkleriniIndir(
        pid: String,
        projeObj input: [String: JSONValue]
    ) async -> (obj: [String: JSONValue], changed: Bool) {
        guard var defter = input["lab_defteri"]?.arrayValue else {
            return (input, false)
        }
        var obj = input
        let hedefKlasor = repository.projectsDirectory.appendingPathComponent("files_\(pid)", isDirectory: true)
        let fm = FileManager.default
        var degisti = false

        for ni in defter.indices {
            guard var notObj = defter[ni].objectValue else { continue }
            guard var ekler = notObj["ekler"]?.arrayValue else { continue }
            for ei in ekler.indices {
                guard var ekObj = ekler[ei].objectValue else { continue }
                let ekTur = dizinMetni(ekObj, "type") ?? "image"
                if ekTur == "deney" { continue }
                guard let driveId = dizinMetni(ekObj, "drive_id") else { continue }
                let mevcutYol = dizinMetni(ekObj, "path")
                if let mevcutYol, fileExists(URL(fileURLWithPath: mevcutYol)) {
                    continue
                }

                guard let ham = await drive.downloadFileToByteArray(driveId: driveId),
                      !ham.isEmpty,
                      ham.count <= maksIndirme else {
                    continue
                }

                let hamAd = dizinMetni(ekObj, "name").flatMap { raw -> String? in
                    let base = (raw as NSString).lastPathComponent
                    return base.isEmpty ? nil : base
                }
                let ext: String
                if let hamExt = dizinMetni(ekObj, "ext")?.lowercased(),
                   !hamExt.isEmpty,
                   hamExt.unicodeScalars.allSatisfy({ CharacterSet.alphanumerics.contains($0) }) {
                    ext = hamExt
                } else if let hamAd, let dot = hamAd.lastIndex(of: ".") {
                    let after = String(hamAd[hamAd.index(after: dot)...]).lowercased()
                    ext = after.isEmpty ? "jpg" : after
                } else {
                    ext = "jpg"
                }

                let varsayilanAd = "drive_\(String(driveId.prefix(10))).\(ext)"
                let guvenliAd = (hamAd ?? varsayilanAd)
                    .replacingOccurrences(of: "[^A-Za-z0-9._-]", with: "_", options: .regularExpression)
                let dosyaAdi = guvenliAd.contains(".") ? guvenliAd : "\(guvenliAd).\(ext)"

                do {
                    if !fm.fileExists(atPath: hedefKlasor.path) {
                        try fm.createDirectory(at: hedefKlasor, withIntermediateDirectories: true)
                    }
                } catch {
                    continue
                }
                let hedefDosya = hedefKlasor.appendingPathComponent(
                    "\(String(driveId.prefix(8)))_\(dosyaAdi)"
                )
                do {
                    try ham.write(to: hedefDosya, options: .atomic)
                } catch {
                    continue
                }
                guard isFile(hedefDosya), fileSize(hedefDosya) > 0 else { continue }

                let yeniYol = hedefDosya.path
                ekObj["path"] = .string(yeniYol)
                if dizinMetni(ekObj, "ext") == nil {
                    ekObj["ext"] = .string(ext)
                }

                if var images = notObj["images"]?.arrayValue {
                    var degistirildi = false
                    for i in images.indices {
                        guard let s = images[i].stringValue?.trimmingCharacters(
                            in: .whitespacesAndNewlines
                        ), !s.isEmpty else { continue }
                        let sAd = (s as NSString).lastPathComponent
                        let eslesti = (mevcutYol != nil && s == mevcutYol)
                            || s == driveId
                            || (hamAd != nil && (s == hamAd || sAd == hamAd))
                        if eslesti {
                            images[i] = .string(yeniYol)
                            degistirildi = true
                        }
                    }
                    if !degistirildi {
                        let zatenVar = images.contains { $0.stringValue == yeniYol }
                        if !zatenVar {
                            images.append(.string(yeniYol))
                        }
                    }
                    notObj["images"] = .array(images)
                } else {
                    notObj["images"] = .array([.string(yeniYol)])
                }

                ekler[ei] = .object(ekObj)
                degisti = true
            }
            notObj["ekler"] = .array(ekler)
            defter[ni] = .object(notObj)
        }

        if degisti {
            obj["lab_defteri"] = .array(defter)
        }
        return (obj, degisti)
    }

    // MARK: Birleştirme

    private func birlestir(
        pid: String,
        uzak: [DriveProjectFile],
        yerel: YerelKayit,
        bilinenKlasorId: String?,
        durum: SyncDurum
    ) async {
        guard let secili = enYeniUzak(uzak) else { return }

        let bulutMs = DriveMerge.parseDriveTime(iso: secili.modifiedTime)
        let cek = DriveMerge.needsPull(
            localMtimeMs: yerel.mtimeOrNull(),
            cloudModifiedTime: secili.modifiedTime,
            toleranceSec: toleransSn
        )
        let ister: Bool = {
            guard let bulutMs, let localMs = yerel.mtimeOrNull() else { return false }
            return (Double(localMs) - Double(bulutMs)) / 1000.0 > toleransSn
        }()
        let denetim = !cek && !ister

        if denetim, let fp = syncFingerprints[pid],
           fp.remoteId == secili.id,
           fp.remoteModifiedTime == secili.modifiedTime,
           fp.localMtime == yerel.mtime,
           fp.localLength == fileSize(yerel.dosya) {
            return
        }

        guard let yerelHam = try? Data(contentsOf: yerel.dosya) else {
            durum.hata("Geçersiz JSON: \(yerel.dosya.lastPathComponent)")
            return
        }
        let yerelIcerik: Data
        if yerel.dosya.lastPathComponent.hasSuffix(".enc") {
            guard let cozulmus = cozz(kaynakAdi: yerel.dosya.lastPathComponent, icerik: yerelHam) else {
                durum.hata("Şifreli proje çözülemedi: \(pid)")
                return
            }
            yerelIcerik = cozulmus
        } else {
            yerelIcerik = yerelHam
        }
        guard var yerelObj = jsonNesnesi(yerelIcerik) else {
            durum.hata("Geçersiz JSON: \(yerel.dosya.lastPathComponent)")
            return
        }

        guard let uzakIcerik = await uzakIcerikAl(pid: pid, dosya: secili, durum: durum) else {
            return
        }
        guard let uzakObj = jsonNesnesi(uzakIcerik) else {
            durum.hata("Geçersiz JSON: \(secili.name)")
            return
        }

        let kanonikYerel = kanonik(veri: yerelIcerik)
        let kanonikUzak = kanonik(veri: uzakIcerik)

        if denetim && kanonikYerel == kanonikUzak {
            let (dosyaObj, dosyaYuklendi) = await projeDosyalariniYukle(
                projeObj: yerelObj,
                sfid: nonBlank(bilinenKlasorId)
            )
            yerelObj = dosyaObj
            let (ekObj, ekIndirildi) = await projeDefterEkleriniIndir(pid: pid, projeObj: yerelObj)
            yerelObj = ekObj
            if ekIndirildi && !dosyaYuklendi {
                if let yeniYerel = try? JSONValue.encodeObject(yerelObj, prettyPrinted: false) {
                    if yerelYaz(pid: pid, icerik: yeniYerel, durum: durum) {
                        durum.cekildi(pid)
                    }
                }
            }
            syncFingerprints[pid] = SyncFingerprint(
                remoteId: secili.id,
                remoteModifiedTime: secili.modifiedTime,
                localMtime: fileMtimeMs(yerel.dosya),
                localLength: fileSize(yerel.dosya)
            )
            if !dosyaYuklendi {
                return
            }
        } else if denetim {
            durum.uyari("Zamanlar uyumsuz ama içerik farklı: \(pid)")
        }

        var birlesik: [String: JSONValue]
        if cek || denetim {
            birlesik = DriveMerge.mergeProjectData(
                base: uzakObj,
                other: yerelObj,
                uploadsDir: uploadsDir
            )
        } else {
            birlesik = DriveMerge.mergeProjectData(
                base: yerelObj,
                other: uzakObj,
                uploadsDir: uploadsDir
            )
        }

        let (dosyaObj2, _) = await projeDosyalariniYukle(
            projeObj: birlesik,
            sfid: nonBlank(bilinenKlasorId)
        )
        birlesik = dosyaObj2
        let birlesikKanon = kanonik(obj: birlesik)

        if birlesikKanon != kanonikUzak {
            let baytlar = Data(birlesikKanon.utf8)
            let guncellendi = await drive.updateFileContent(driveId: secili.id, content: baytlar)
            for diger in uzak where diger.id != secili.id {
                _ = await drive.updateFileContent(driveId: diger.id, content: baytlar)
            }
            if guncellendi {
                durum.yuklendi(pid)
            } else {
                durum.hata(
                    "Uzak dosya güncellenemedi: \(secili.name) \(await kodEtiketi())"
                )
            }
        }

        let (ekliObj, ekIndirildi) = await projeDefterEkleriniIndir(pid: pid, projeObj: birlesik)
        birlesik = ekliObj
        let yerelKanon = ekIndirildi ? kanonik(obj: birlesik) : birlesikKanon
        if yerelKanon != kanonikYerel {
            if yerelYaz(pid: pid, icerik: Data(yerelKanon.utf8), durum: durum) {
                durum.cekildi(pid)
            }
        }
        syncFingerprints[pid] = SyncFingerprint(
            remoteId: secili.id,
            remoteModifiedTime: secili.modifiedTime,
            localMtime: fileMtimeMs(yerel.dosya),
            localLength: fileSize(yerel.dosya)
        )
    }

    // MARK: Yerel → Uzak

    private func yerelYukle(
        pid: String,
        dosya: URL,
        bilinenKlasorId: String?,
        durum: SyncDurum
    ) async {
        let ad = uzakDosyaAdi(pid: pid)
        guard let ham = try? Data(contentsOf: dosya) else {
            durum.hata("İşlenemedi: \(ad) (Error)")
            return
        }
        let icerik: Data
        if dosya.lastPathComponent.hasSuffix(".enc") {
            guard let cozulmus = cozz(kaynakAdi: dosya.lastPathComponent, icerik: ham) else {
                durum.hata("Şifreli proje çözülemedi: \(pid)")
                return
            }
            icerik = cozulmus
        } else {
            icerik = ham
        }
        guard let yerelObj = jsonNesnesi(icerik) else {
            durum.hata("Geçersiz JSON: \(dosya.lastPathComponent)")
            return
        }
        let hedef: String?
        if let bilinen = nonBlank(bilinenKlasorId) {
            hedef = bilinen
        } else {
            hedef = await kokIdSagla()
        }
        if hedef == nil {
            durum.hata("Kök klasör alınamadı: \(ad)")
            return
        }
        let (dosyaDegistiObj, dosyaDegisti) = await projeDosyalariniYukle(
            projeObj: yerelObj,
            sfid: nonBlank(bilinenKlasorId)
        )
        let guncelIcerik: Data
        if dosyaDegisti {
            let yeniBytes = (try? JSONValue.encodeObject(dosyaDegistiObj, prettyPrinted: false))
                ?? Data(kanonik(obj: dosyaDegistiObj).utf8)
            _ = yerelYaz(pid: pid, icerik: yeniBytes, durum: durum)
            guncelIcerik = yeniBytes
        } else {
            guncelIcerik = icerik
        }
        let hedefId = hedef ?? ""
        let mevcut = await drive.findFileByName(fileName: ad, parentFolderId: hedefId)
        let guncelSfid = nonBlank(dizinMetni(dosyaDegistiObj, "shared_drive_folder_id"))
            ?? nonBlank(bilinenKlasorId)

        if let mevcut {
            if await drive.updateFileContent(driveId: mevcut, content: guncelIcerik) {
                durum.yuklendi(pid)
                syncFingerprints[pid] = SyncFingerprint(
                    remoteId: mevcut,
                    remoteModifiedTime: nil,
                    localMtime: fileMtimeMs(dosya),
                    localLength: fileSize(dosya)
                )
                if let guncelSfid, guncelSfid != hedefId {
                    if let altMevcut = await drive.findFileByName(
                        fileName: ad,
                        parentFolderId: guncelSfid
                    ) {
                        _ = await drive.updateFileContent(driveId: altMevcut, content: guncelIcerik)
                    } else {
                        _ = await drive.uploadFile(
                            name: ad,
                            content: guncelIcerik,
                            driveFolderId: guncelSfid
                        )
                    }
                }
            } else {
                durum.hata("Güncellenemedi: \(ad) \(await kodEtiketi())")
            }
        } else {
            let yuklenenId = await drive.uploadFile(
                name: ad,
                content: guncelIcerik,
                driveFolderId: hedefId
            )
            if let yuklenenId {
                durum.yuklendi(pid)
                syncFingerprints[pid] = SyncFingerprint(
                    remoteId: yuklenenId,
                    remoteModifiedTime: nil,
                    localMtime: fileMtimeMs(dosya),
                    localLength: fileSize(dosya)
                )
                if let guncelSfid, guncelSfid != hedefId {
                    if let altMevcut = await drive.findFileByName(
                        fileName: ad,
                        parentFolderId: guncelSfid
                    ) {
                        _ = await drive.updateFileContent(driveId: altMevcut, content: guncelIcerik)
                    } else {
                        _ = await drive.uploadFile(
                            name: ad,
                            content: guncelIcerik,
                            driveFolderId: guncelSfid
                        )
                    }
                }
            } else {
                durum.hata("Yüklenemedi: \(ad) \(await kodEtiketi())")
            }
        }
    }

    // MARK: İndirme / Çözme / Yazma Altyapısı

    private func uzakIcerikAl(
        pid: String,
        dosya: DriveProjectFile,
        durum: SyncDurum
    ) async -> Data? {
        if dosya.name.hasSuffix(".enc") && decryptor == nil {
            durum.hata("Şifreli proje çözülemedi: \(pid)")
            return nil
        }
        guard let ham = await indir(dosya: dosya, durum: durum) else { return nil }
        if !dosya.name.hasSuffix(".enc") {
            return ham
        }
        guard let cozulmus = cozz(kaynakAdi: dosya.name, icerik: ham) else {
            durum.hata("Şifreli proje çözülemedi: \(pid)")
            return nil
        }
        return cozulmus
    }

    private func indir(dosya: DriveProjectFile, durum: SyncDurum) async -> Data? {
        if let uzakBoyut = dosya.size, uzakBoyut > Int64(maksIndirme) {
            durum.hata("Dosya boyutu aşıldı: \(dosya.name)")
            return nil
        }
        guard let ham = await drive.downloadFileToByteArray(driveId: dosya.id) else {
            durum.hata("İndirilemedi: \(dosya.name) \(await kodEtiketi())")
            return nil
        }
        if ham.count > maksIndirme {
            durum.hata("Dosya boyutu aşıldı: \(dosya.name)")
            return nil
        }
        return ham
    }

    private func cozz(kaynakAdi: String, icerik: Data) -> Data? {
        guard let decryptor else { return nil }
        return decryptor(kaynakAdi, icerik)
    }

    private func yerelYaz(pid: String, icerik: Data, durum: SyncDurum) -> Bool {
        let hedef = yerelDosyaURL(pid: pid)
        do {
            try FileManager.default.createDirectory(
                at: repository.projectsDirectory,
                withIntermediateDirectories: true
            )
            try icerik.write(to: hedef, options: .atomic)
            return true
        } catch {
            durum.hata("Yazılamadı: \(hedef.lastPathComponent)")
            return false
        }
    }

    // MARK: Yardımcılar

    private func kokIdSagla() async -> String? {
        if !lazyKokIdDenendi {
            lazyKokIdDenendi = true
            lazyKokId = await drive.getOrCreateRootFolder()
        }
        return lazyKokId
    }

    private func kodEtiketi() async -> String {
        let kod = await drive.lastHttpCode()
        if let kod {
            return "(HTTP \(kod))"
        }
        return "(ağ/oturum)"
    }

    private func enYeniUzak(_ dosyalar: [DriveProjectFile]) -> DriveProjectFile? {
        var secili: DriveProjectFile?
        var seciliZaman = Int64.min
        for dosya in dosyalar {
            let zaman = DriveMerge.parseDriveTime(iso: dosya.modifiedTime) ?? Int64.min
            if secili == nil || zaman > seciliZaman {
                secili = dosya
                seciliZaman = zaman
            }
        }
        return secili
    }

    private func pidAdayi(uzakDosyaAdi ad: String) -> String? {
        if let pid = DriveProjectFileNames.projectIdFromFileName(ad) {
            return pid
        }
        if ad.hasSuffix(".enc") {
            let base = String(ad.dropLast(4))
            return DriveProjectFileNames.projectIdFromFileName(base)
        }
        return nil
    }

    private func pidAdayi(yerelDosyaAdi ad: String) -> String? {
        var base = ad
        if base.hasSuffix(".enc") {
            base = String(base.dropLast(4))
        } else if base.hasSuffix(".json") {
            base = String(base.dropLast(5))
        } else {
            return nil
        }
        if base.hasPrefix(DriveProjectFileNames.PROJECT_FILE_PREFIX) {
            base = String(base.dropFirst(DriveProjectFileNames.PROJECT_FILE_PREFIX.count))
        }
        return base.isEmpty ? nil : base
    }

    private func guvenliPid(_ pid: String) -> Bool {
        guard pid.count <= maksPidUzunluk, !pid.contains("..") else { return false }
        return pid.range(of: pidDesen, options: .regularExpression) != nil
    }

    private func uzakDosyaAdi(pid: String) -> String {
        DriveProjectFileNames.projectFileName(projectId: pid)
    }

    private func yerelDosyaURL(pid: String) -> URL {
        repository.projectsDirectory.appendingPathComponent("\(pid).json")
    }

    private func jsonNesnesi(_ icerik: Data) -> [String: JSONValue]? {
        try? JSONValue.parseObject(from: icerik)
    }

    private func kanonik(veri: Data) -> String {
        guard let obj = jsonNesnesi(veri) else {
            return String(data: veri, encoding: .utf8) ?? ""
        }
        return kanonik(obj: obj)
    }

    private func kanonik(obj: [String: JSONValue]) -> String {
        guard let data = try? JSONValue.encodeObject(obj, prettyPrinted: false) else {
            return ""
        }
        return String(data: data, encoding: .utf8) ?? ""
    }

    private func nonBlank(_ value: String?) -> String? {
        guard let value else { return nil }
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : value
    }

    private func boolDogru(_ deger: JSONValue?) -> Bool {
        guard let deger else { return false }
        switch deger {
        case .bool(let b):
            return b
        case .string(let s):
            let norm = s.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            return norm == "true" || norm == "1"
        case .number(let n):
            return n != 0
        default:
            return false
        }
    }

    private func mimeType(for fileName: String) -> String {
        let name = fileName
            .components(separatedBy: "/").last?
            .components(separatedBy: "\\").last ?? fileName
        guard let dot = name.lastIndex(of: ".") else { return "*/*" }
        let ext = String(name[name.index(after: dot)...]).lowercased()
        switch ext {
        case "pdf": return "application/pdf"
        case "png": return "image/png"
        case "jpg", "jpeg": return "image/jpeg"
        case "gif": return "image/gif"
        case "bmp": return "image/bmp"
        case "webp": return "image/webp"
        case "tif", "tiff": return "image/tiff"
        case "txt", "log", "ini", "cfg", "rst", "py", "bib", "dat": return "text/plain"
        case "md": return "text/markdown"
        case "csv": return "text/csv"
        case "tsv": return "text/tab-separated-values"
        case "json", "plate", "petri": return "application/json"
        case "xml": return "text/xml"
        case "yml", "yaml": return "text/yaml"
        case "tex": return "application/x-tex"
        case "ods": return "application/vnd.oasis.opendocument.spreadsheet"
        case "odt": return "application/vnd.oasis.opendocument.text"
        case "odp": return "application/vnd.oasis.opendocument.presentation"
        case "xls": return "application/vnd.ms-excel"
        case "xlsx": return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        case "doc": return "application/msword"
        case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        case "ppt", "pps", "ppsx": return "application/vnd.ms-powerpoint"
        case "pptx": return "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        default: return "*/*"
        }
    }

    private func fileExists(_ url: URL) -> Bool {
        FileManager.default.fileExists(atPath: url.path)
    }

    private func isFile(_ url: URL) -> Bool {
        var isDir: ObjCBool = false
        return FileManager.default.fileExists(atPath: url.path, isDirectory: &isDir) && !isDir.boolValue
    }

    private func isReadableFile(_ url: URL) -> Bool {
        isFile(url) && FileManager.default.isReadableFile(atPath: url.path)
    }

    private func fileMtimeMs(_ url: URL) -> Int64 {
        guard let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
              let date = attrs[.modificationDate] as? Date else {
            return 0
        }
        return Int64(date.timeIntervalSince1970 * 1000.0)
    }

    private func fileSize(_ url: URL) -> Int64 {
        guard let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
              let size = attrs[.size] as? NSNumber else {
            return 0
        }
        return size.int64Value
    }

    private static func nowMillis() -> Int64 {
        Int64(Date().timeIntervalSince1970 * 1000.0)
    }
}
