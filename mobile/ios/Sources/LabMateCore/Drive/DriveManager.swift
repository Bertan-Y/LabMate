import Foundation

// MARK: - Drive Proje Dosyası Modeli

/// Google Drive üzerindeki bir proje/dizin dosyasının özeti.
/// Android `DriveProjectFile` veri sınıfının 1:1 portu.
public struct DriveProjectFile: Sendable, Equatable, Hashable {
    public let id: String
    public let name: String
    public let modifiedTime: String?
    public let size: Int64?
    public let parents: [String]

    public init(
        id: String,
        name: String,
        modifiedTime: String? = nil,
        size: Int64? = nil,
        parents: [String] = []
    ) {
        self.id = id
        self.name = name
        self.modifiedTime = modifiedTime
        self.size = size
        self.parents = parents
    }
}

// MARK: - Drive Dosya Adı Kuralları

/// Proje dosyası adlandırma yardımcıları — Android `DriveProjectFileNames` 1:1 portu.
///
/// Masaüstü/Android paritesi: proje dosyaları `LM_Project_<pid>.json` biçimindedir.
public enum DriveProjectFileNames: Sendable {

    public static let PROJECT_FILE_PREFIX = "LM_Project_"
    public static let PROJECT_FILE_SUFFIX = ".json"

    /// Swift dostu takma adlar (aynı değerler).
    public static let projectFilePrefix = PROJECT_FILE_PREFIX
    public static let projectFileSuffix = PROJECT_FILE_SUFFIX

    /// `LM_Project_<pid>.json` adından `<pid>` çıkarır; ön ek/son ek uymazsa `nil`.
    ///
    /// Android paritesi: ön ek büyük/küçük harfe duyarlıdır; boş pid `nil` döner.
    public static func projectIdFromFileName(_ fileName: String) -> String? {
        guard fileName.hasPrefix(PROJECT_FILE_PREFIX) else { return nil }
        guard fileName.hasSuffix(PROJECT_FILE_SUFFIX) else { return nil }
        let start = PROJECT_FILE_PREFIX.count
        let end = fileName.count - PROJECT_FILE_SUFFIX.count
        guard end >= start else { return nil }
        let startIndex = fileName.index(fileName.startIndex, offsetBy: start)
        let endIndex = fileName.index(fileName.startIndex, offsetBy: end)
        let pid = String(fileName[startIndex..<endIndex])
        return pid.isEmpty ? nil : pid
    }

    /// Proje kimliğinden standart Drive dosya adını üretir: `LM_Project_<pid>.json`.
    public static func projectFileName(projectId: String) -> String {
        "\(PROJECT_FILE_PREFIX)\(projectId)\(PROJECT_FILE_SUFFIX)"
    }
}

// MARK: - Dizin Dosyası Sabitleri

/// Dizin (indeks) dosyası sabitleri — Android `DriveDizin` 1:1 portu.
public enum DriveDizin: Sendable {
    public static let DIZIN_MINE_ADI = "LabMate_Mine.json"
    public static let DIZIN_UYELER_ADI = "LabMate_Members.json"
    public static let DIZIN_SURUM = 1
}

// MARK: - Drive Sorgu Kurucuları (Android top-level fonksiyon portları)

/// Drive klasör mime türü (dosya değil, klasör).
private let driveFolderMimeType = "application/vnd.google-apps.folder"

/// Drive sorgu literallerinden tırnak ve ters bölü kaçış karakterlerini temizler.
/// Android `sanitizeDriveLiteral` 1:1 portu (Drive Query Injection koruması).
public func sanitizeDriveLiteral(_ value: String) -> String {
    value
        .replacingOccurrences(of: "'", with: "")
        .replacingOccurrences(of: "\\", with: "")
}

/// Paylaşılan (sharedWithMe) proje JSON'ları için sorgu.
public func buildSharedWithMeQuery() -> String {
    "sharedWithMe=true and name contains 'LM_Project_' and mimeType='application/json' and trashed=false"
}

/// Bir klasörün altındaki proje JSON'ları için sorgu.
public func buildFolderProjectQuery(_ folderId: String) -> String {
    let safe = sanitizeDriveLiteral(folderId)
    let safePrefix = sanitizeDriveLiteral(DriveProjectFileNames.PROJECT_FILE_PREFIX)
    return "'\(safe)' in parents and name contains '\(safePrefix)' and mimeType='application/json' and trashed=false"
}

/// Kök klasörün altındaki proje dosyaları için sorgu (klasörler hariç).
public func buildRootProjectQuery(_ rootFolderId: String) -> String {
    let safe = sanitizeDriveLiteral(rootFolderId)
    let safePrefix = sanitizeDriveLiteral(DriveProjectFileNames.PROJECT_FILE_PREFIX)
    return "'\(safe)' in parents and name contains '\(safePrefix)' and mimeType != '\(driveFolderMimeType)' and trashed = false"
}

/// Bir klasörün altındaki alt klasörler için sorgu.
public func buildRootSubfolderQuery(_ rootFolderId: String) -> String {
    let safe = sanitizeDriveLiteral(rootFolderId)
    return "'\(safe)' in parents and mimeType = '\(driveFolderMimeType)' and trashed = false"
}

/// Kök `LabMate_Projects` klasörünü adına göre arayan sorgu; `ownedOnly` ise sahip filtresi ekler.
public func buildRootFolderQuery(_ rootFolderName: String, ownedOnly: Bool) -> String {
    let safeName = sanitizeDriveLiteral(rootFolderName)
    let base = "name = '\(safeName)' and mimeType = '\(driveFolderMimeType)' and trashed = false"
    if ownedOnly {
        return "\(base) and 'me' in owners"
    }
    return base
}

/// Paylaşılan proje klasörünün içindeki `LM_Project_*` JSON'ları için sorgu.
public func buildSharedProjectQuery(_ folderId: String) -> String {
    let safe = sanitizeDriveLiteral(folderId)
    let safePrefix = sanitizeDriveLiteral(DriveProjectFileNames.PROJECT_FILE_PREFIX)
    return "'\(safe)' in parents and name contains '\(safePrefix)' and mimeType='application/json' and trashed=false"
}

/// Davet zarfı (`invite_*.key`) dosyaları için sorgu.
public func buildInviteEnvelopeQuery(_ folderId: String) -> String {
    let safe = sanitizeDriveLiteral(folderId)
    return "'\(safe)' in parents and name contains 'invite_' and name contains '.key' and trashed=false"
}

/// Dizin dosyası (`LabMate_Mine.json` vb.) için sorgu.
public func buildDizinQuery(_ parentFolderId: String, _ dosyaAdi: String) -> String {
    let safeParent = sanitizeDriveLiteral(parentFolderId)
    let safeName = sanitizeDriveLiteral(dosyaAdi)
    return "'\(safeParent)' in parents and name='\(safeName)' and mimeType='application/json' and trashed=false"
}

/// Paylaşılan alt klasörler (sharedWithMe folders) için sorgu.
public func buildSharedWithMeFoldersQuery() -> String {
    "sharedWithMe=true and mimeType='\(driveFolderMimeType)' and trashed=false"
}

/// Dosyayı adına (ve isteğe bağlı üst klasöre) göre arayan sorgu.
/// Android `findFileByName` içindeki satır içi sorgunun birebir karşılığıdır.
public func buildFileByNameQuery(_ fileName: String, parentFolderId: String? = nil) -> String {
    let safeFileName = sanitizeDriveLiteral(fileName)
    var query = "name = '\(safeFileName)' and trashed = false"
    if let parentFolderId {
        let safeParent = sanitizeDriveLiteral(parentFolderId)
        query += " and '\(safeParent)' in parents"
    }
    return query
}

/// Kilit dosyası (`~<dosya>.lock`) aramak için sorgu (masaüstü paritesi).
public func buildLockFileQuery(_ fileName: String, parentFolderId: String? = nil) -> String {
    let safeLockName = sanitizeDriveLiteral("~\(fileName).lock")
    var query = "name = '\(safeLockName)' and trashed = false"
    if let parentFolderId {
        let safeParent = sanitizeDriveLiteral(parentFolderId)
        query += " and '\(safeParent)' in parents"
    }
    return query
}

/// Eski sürümlerin `mimeType` belirtmeden yüklediği proje dosyaları için yedek sorgu.
public func buildFolderProjectFallbackQuery(_ folderId: String) -> String {
    let safe = sanitizeDriveLiteral(folderId)
    let safePrefix = sanitizeDriveLiteral(DriveProjectFileNames.PROJECT_FILE_PREFIX)
    return "'\(safe)' in parents and name contains '\(safePrefix)' and mimeType != '\(driveFolderMimeType)' and trashed=false"
}

/// appDataFolder içindeki dosyayı adına göre arayan sorgu.
public func buildAppDataFileQuery(_ name: String) -> String {
    let safeName = sanitizeDriveLiteral(name)
    return "name = '\(safeName)' and trashed = false"
}

// MARK: - Dizin JSON Yardımcıları

/// Dizin gövdesi baytlarını JSON nesnesine çözer; bozuk/nesne olmayan gövdede `nil`.
/// Android `dizinGovdesiCoz` 1:1 portu.
public func dizinGovdesiCoz(_ bytes: Data) -> [String: JSONValue]? {
    try? JSONValue.parseObject(from: bytes)
}

/// Dizin sözlüğüne pid bazında girdi ekler/günceller — masaüstü `dizin_girdisi_ekle` paritesi.
///
/// Kurallar: pid zorunlu; boş değerler mevcut bilgiyi silmez; `rol` yalnızca verilmiş
/// ve farklıysa güncellenir; değişiklik olursa `guncelleme` damgası yenilenir.
/// Girdi sözlüğü değiştirilmez (kopya üzerinde çalışılır).
public func dizinGirdisiEkle(
    _ dizin: [String: JSONValue],
    _ girdi: [String: JSONValue]
) -> (yeni: [String: JSONValue], degisti: Bool) {
    guard let pid = dizinMetni(girdi, "pid") else {
        return (yeni: dizin, degisti: false)
    }
    let hedefAd = dizinMetni(girdi, "ad") ?? ""
    let hedefDriveId = dizinMetni(girdi, "drive_id") ?? ""
    let hedefFolderId = dizinMetni(girdi, "folder_id") ?? ""
    let hedefRol = dizinMetni(girdi, "rol") ?? ""

    var liste: [[String: JSONValue]] = []
    if case .array(let elemanlar)? = dizin["projeler"] {
        for eleman in elemanlar {
            if case .object(let obj) = eleman {
                liste.append(obj)
            }
        }
    }

    var degisti = false
    if let idx = liste.firstIndex(where: { dizinMetni($0, "pid") == pid }) {
        var mevcut = liste[idx]
        let hedefler: [(String, String)] = [
            ("ad", hedefAd),
            ("drive_id", hedefDriveId),
            ("folder_id", hedefFolderId),
        ]
        for (alan, yeniDeger) in hedefler {
            if !yeniDeger.isEmpty && yeniDeger != dizinMetni(mevcut, alan) {
                mevcut[alan] = .string(yeniDeger)
                degisti = true
            }
        }
        if !hedefRol.isEmpty && hedefRol != dizinMetni(mevcut, "rol") {
            mevcut["rol"] = .string(hedefRol)
            degisti = true
        }
        liste[idx] = mevcut
    } else {
        let yeniGirdi: [String: JSONValue] = [
            "pid": .string(pid),
            "ad": .string(hedefAd),
            "drive_id": .string(hedefDriveId),
            "folder_id": .string(hedefFolderId),
            "rol": .string(hedefRol),
        ]
        liste.append(yeniGirdi)
        degisti = true
    }

    var yeni = dizin
    yeni["projeler"] = .array(liste.map { JSONValue.object($0) })
    yeni["surum"] = .number(Double(mevcutSurum(dizin)))
    if degisti {
        yeni["guncelleme"] = .number(Double(nowMillis()))
    }
    return (yeni: yeni, degisti: degisti)
}

/// Gson `dizinMetni` uzantısının karşılığı: ilkel değeri kırpılmış metne çevirir;
/// boş veya ilkel olmayan değerde `nil`.
private func dizinMetni(_ nesne: [String: JSONValue], _ alan: String) -> String? {
    guard let deger = nesne[alan], let metin = primitiveString(deger) else { return nil }
    let kirpik = metin.trimmingCharacters(in: .whitespacesAndNewlines)
    return kirpik.isEmpty ? nil : kirpik
}

/// Mevcut `surum` alanını okur; yoksa/geçersizse `DriveDizin.DIZIN_SURUM`.
private func mevcutSurum(_ dizin: [String: JSONValue]) -> Int {
    guard let deger = dizin["surum"] else { return DriveDizin.DIZIN_SURUM }
    switch deger {
    case .number(let sayi):
        return Int(sayi)
    case .string(let metin):
        if let sayi = Int(metin.trimmingCharacters(in: .whitespacesAndNewlines)) {
            return sayi
        }
        return DriveDizin.DIZIN_SURUM
    default:
        return DriveDizin.DIZIN_SURUM
    }
}

// MARK: - Medya PATCH İsteği (Faz 15a)

/// Dosya güncelleme (PATCH) isteğini kurar.
///
/// Android'de `Content-Type` yalnızca gövdeden geliyordu (OkHttp). Swift'te `URLRequest`
/// gövdeden otomatik başlık üretmediği için `Content-Type` **tam olarak bir kez** burada
/// verilir; ikiz header oluşmaz.
public func buildMediaPatchRequest(
    url: URL,
    auth: String,
    content: Data,
    mimeType: String
) -> URLRequest {
    var request = URLRequest(url: url)
    request.httpMethod = "PATCH"
    request.setValue(auth, forHTTPHeaderField: "Authorization")
    request.setValue(mimeType, forHTTPHeaderField: "Content-Type")
    request.httpBody = content
    return request
}

/// Dize URL kabul eden `buildMediaPatchRequest` sarmalayıcısı; URL geçersizse `nil`.
public func buildMediaPatchRequest(
    url: String,
    auth: String,
    content: Data,
    mimeType: String
) -> URLRequest? {
    guard let parsed = URL(string: url) else { return nil }
    return buildMediaPatchRequest(url: parsed, auth: auth, content: content, mimeType: mimeType)
}

// MARK: - Token Sağlayıcı (Testler İçin Closure Tabanlı)

/// Closure tabanlı `DriveTokenProviding` uygulaması (birim testleri için).
///
/// `bearerToken` closure'ı ham erişim token'ı ya da `Bearer ...` başlık değeri döndürebilir;
/// `DriveManager` her iki biçimi normalize eder.
public struct DriveClosureTokenProvider: DriveTokenProviding, Sendable {
    private let tokenClosure: @Sendable () async -> String?
    private let refreshClosure: @Sendable () async -> Bool

    public init(
        bearerToken: @escaping @Sendable () async -> String?,
        refreshAccessToken: @escaping @Sendable () async -> Bool = { false }
    ) {
        self.tokenClosure = bearerToken
        self.refreshClosure = refreshAccessToken
    }

    public func bearerToken() async -> String? {
        await tokenClosure()
    }

    public func refreshAccessToken() async -> Bool {
        await refreshClosure()
    }
}

// MARK: - Tek Deneme Sonucu

/// Bir HTTP denemesinin sınırlandırılmış sonucu (yalnızca aynı dosya içinde kullanılır).
private struct DriveAttemptOutcome {
    let statusCode: Int
    let retryAfterSeconds: Int64?
    let data: Data?
    let fileURL: URL?
    let exceeded: Bool
}

// MARK: - DriveManager (Android DriveManager 1:1 Portu)

/// Google Drive REST v3 istemcisi — Android `DriveManager` 1:1 portu.
///
/// - REST tabanı: `https://www.googleapis.com/drive/v3`
/// - Yükleme tabanı: `https://www.googleapis.com/upload/drive/v3`
/// - Tüm ağ çağrıları tek merkezi `call` yardımcısından geçer: Bearer token, 401'de
///   bir kez refresh + yeniden deneme, 429/503 için sınırlı geri bekleme, son HTTP kodu
///   teşhisi ve Android ile aynı boyut sınırları (fail-closed).
/// - Tüm dosya boyutları ve yanıtlar sınırlıdır; aşımda `nil`/`false` döner.
public actor DriveManager {

    // MARK: Genel Sabitler

    public static let apiBase = "https://www.googleapis.com/drive/v3"
    public static let uploadApiBase = "https://www.googleapis.com/upload/drive/v3"
    public static let rootFolderName = "LabMate_Projects"
    public static let folderMimeType = "application/vnd.google-apps.folder"
    public static let FOLDER_MIME = "application/vnd.google-apps.folder"
    public static let jsonMediaType = "application/json; charset=UTF-8"

    /// Drive API metin yanıtları (JSON) için üst sınır.
    public static let maxAPIJSONBytes = 4 * 1024 * 1024
    /// Bellekte tutulan indirmeler (denetim/anahtar/uyarı JSON'ları) için üst sınır.
    public static let maxMemoryDownloadBytes = 16 * 1024 * 1024
    /// Diske yazılan proje dosyaları için üst sınır (128 MB).
    public static let maxFileDownloadBytes = 128 * 1024 * 1024
    /// `files.list` için azami sayfa sayısı.
    public static let maxListPages = 10
    /// 429/503 geri bekleme adımları (ms).
    public static let rateLimitBackoffMs: [Int64] = [2_000, 5_000, 15_000]
    /// 429/503 için azami geri deneme sayısı.
    public static let rateLimitMaxRetry = 3
    /// `rateLimitBackoffMs` tükendikten sonra uygulanacak geri bekleme (ms).
    public static let rateLimitDefaultBackoffMs: Int64 = 15_000
    /// Sunucunun `Retry-After` değeri için güvenli üst sınır (ms, 5 dakika).
    public static let maxRetryAfterMs: Int64 = 300_000

    // MARK: Listeleme Alanları

    private static let fieldsProjectFile = "nextPageToken,files(id,name,modifiedTime,size)"
    private static let fieldsIdName = "nextPageToken,files(id,name)"
    private static let fieldsIdNameModified = "nextPageToken,files(id,name,modifiedTime)"
    private static let fieldsIdNameModifiedParents = "nextPageToken,files(id,name,modifiedTime,parents)"

    // MARK: Durum ve Bağımlılıklar

    private let session: URLSession
    private let tokenProvider: any DriveTokenProviding

    /// Son Drive HTTP durum kodu (Faz 15b teşhisi).
    ///
    /// Her `call` başlangıcında `nil`'e çekilir; yanıt geldiğinde kod yazılır. Böylece
    /// "istek hiç atılmadı / token yok" (`nil` → ağ/oturum) ile "sunucu reddetti"
    /// (403, 429, ...) ayrıştırılır. Body/URL/token asla saklanmaz (yalnızca kod).
    private var sonHttpKodu: Int?

    /// Kök klasörün bellek içi önbelleği.
    private var cachedRootFolderId: String?

    // MARK: Başlatıcılar

    public init(session: URLSession = .shared, tokenProvider: any DriveTokenProviding) {
        self.session = session
        self.tokenProvider = tokenProvider
    }

    /// Closure tabanlı pratik başlatıcı (testler için).
    public init(
        session: URLSession = .shared,
        bearerToken: @escaping @Sendable () async -> String?,
        refreshAccessToken: @escaping @Sendable () async -> Bool = { false }
    ) {
        self.session = session
        self.tokenProvider = DriveClosureTokenProvider(
            bearerToken: bearerToken,
            refreshAccessToken: refreshAccessToken
        )
    }

    // MARK: Teşhis / Hazırlık

    /// Son Drive HTTP durum kodu; istek hiç atılmadıysa `nil`.
    public func lastHttpCode() -> Int? {
        sonHttpKodu
    }

    /// Hata metinlerine eklenecek Türkçe teşhis etiketi: kod varsa `(HTTP 403)`,
    /// yoksa `(ağ/oturum)` (Android `kodEtiketi` paritesi).
    public func errorDiagnosticLabel() -> String {
        if let code = sonHttpKodu {
            return "(HTTP \(code))"
        }
        return "(ağ/oturum)"
    }

    /// Oturumun kullanılabilir bir token'ı olup olmadığını kontrol eder.
    /// Android `DriveAuthManager.isAuthorized()` karşılığı: token sağlayıcıya sorar.
    public func ensureReady() async -> Bool {
        let token = await tokenProvider.bearerToken()
        return token?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false
    }

    /// `ensureReady` takma adı.
    public func isReady() async -> Bool {
        await ensureReady()
    }

    /// Kök klasör önbelleğini temizler.
    public func clearRootFolderCache() {
        cachedRootFolderId = nil
    }

    // MARK: Yükleme / İndirme / Silme

    /// Dosyayı (veya mime türü klasörse yalnızca metadata ile klasörü) Drive'a yükler.
    ///
    /// Klasör: metadata-only POST. Dosya: `multipart/related` (metadata + medya).
    /// `driveFolderId` verilmezse kök `LabMate_Projects` klasörü kullanılır.
    public func uploadFile(
        name: String,
        content: Data,
        mimeType: String = "application/json",
        driveFolderId: String? = nil
    ) async -> String? {
        let parentId: String
        if let driveFolderId {
            parentId = driveFolderId
        } else {
            guard let root = await getOrCreateRootFolder() else { return nil }
            parentId = root
        }

        // Masaüstü paritesi: mimeType METADATA'da açıkça verilmeli.
        let metadata: [String: JSONValue] = [
            "name": .string(name),
            "mimeType": .string(mimeType),
            "parents": .array([.string(parentId)]),
        ]
        guard let metadataData = encodeJSONObject(metadata) else { return nil }

        if mimeType == Self.FOLDER_MIME {
            // Klasör = yalnızca metadata; medya gövdeli multipart ile klasör oluşturulamaz.
            guard let url = URL(string: "\(Self.apiBase)/files?fields=id&supportsAllDrives=true") else {
                return nil
            }
            let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
                var request = URLRequest(url: url)
                request.httpMethod = "POST"
                request.setValue(auth, forHTTPHeaderField: "Authorization")
                request.setValue(Self.jsonMediaType, forHTTPHeaderField: "Content-Type")
                request.httpBody = metadataData
                return request
            }
            guard let outcome else { return nil }
            guard (200..<300).contains(outcome.statusCode) else { return nil }
            return parseId(outcome)
        }

        let boundary = "labmate-\(nowMillis())"
        let body = buildMultipartRelatedBody(
            boundary: boundary,
            parts: [
                (contentType: Self.jsonMediaType, data: metadataData),
                (contentType: mimeType, data: content),
            ]
        )
        guard let url = URL(
            string: "\(Self.uploadApiBase)/files?uploadType=multipart&fields=id&supportsAllDrives=true"
        ) else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            request.setValue("multipart/related; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
            request.httpBody = body
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        if let id = parseId(outcome) {
            return id
        }
        return await findFileByName(fileName: name, parentFolderId: parentId)
    }

    /// Dosyayı belleğe indirir (azami 16 MB; limit aşılırsa `nil`).
    public func downloadFileToByteArray(driveId: String) async -> Data? {
        guard let url = URL(
            string: "\(Self.apiBase)/files/\(urlEncode(driveId))?alt=media&supportsAllDrives=true"
        ) else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxMemoryDownloadBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "GET"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        guard !outcome.exceeded else { return nil }
        return outcome.data
    }

    /// Dosyayı diske indirir (azami 128 MB; geçici `.part` dosyasıyla atomik yazım).
    ///
    /// Limit aşılırsa hedef dosyaya dokunulmaz ve `false` döner.
    public func downloadFile(driveId: String, localFile: URL) async -> Bool {
        guard let url = URL(
            string: "\(Self.apiBase)/files/\(urlEncode(driveId))?alt=media&supportsAllDrives=true"
        ) else {
            return false
        }
        let outcome = await call(maxBytes: Self.maxFileDownloadBytes, toFile: true) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "GET"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            return request
        }
        guard let outcome else { return false }
        guard (200..<300).contains(outcome.statusCode), !outcome.exceeded, let tempURL = outcome.fileURL else {
            discardOutcome(outcome)
            return false
        }

        let fm = FileManager.default
        defer { try? fm.removeItem(at: tempURL) }
        let partURL = localFile
            .deletingLastPathComponent()
            .appendingPathComponent(localFile.lastPathComponent + ".part")
        do {
            if fm.fileExists(atPath: partURL.path) {
                try fm.removeItem(at: partURL)
            }
            try fm.moveItem(at: tempURL, to: partURL)
        } catch {
            do {
                try fm.copyItem(at: tempURL, to: partURL)
            } catch {
                try? fm.removeItem(at: partURL)
                return false
            }
        }
        if Self.fileSize(at: partURL) > Int64(Self.maxFileDownloadBytes) {
            try? fm.removeItem(at: partURL)
            return false
        }
        do {
            if fm.fileExists(atPath: localFile.path) {
                try fm.removeItem(at: localFile)
            }
            try fm.moveItem(at: partURL, to: localFile)
            return true
        } catch {
            try? fm.removeItem(at: partURL)
            return false
        }
    }

    /// Dosyayı çöp kutusuna taşır (geri alınabilir). Yalnızca sahibi başarılı olur;
    /// paylaşılan projelerde 403 döner → `false`.
    public func trashFile(driveId: String) async -> Bool {
        guard let url = URL(
            string: "\(Self.apiBase)/files/\(urlEncode(driveId))?supportsAllDrives=true"
        ) else {
            return false
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "PATCH"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            request.setValue(Self.jsonMediaType, forHTTPHeaderField: "Content-Type")
            request.httpBody = Data("{\"trashed\":true}".utf8)
            return request
        }
        guard let outcome else { return false }
        return (200..<300).contains(outcome.statusCode)
    }

    /// Dosyayı kalıcı olarak siler.
    public func deleteFile(driveId: String) async -> Bool {
        guard let url = URL(string: "\(Self.apiBase)/files/\(urlEncode(driveId))") else {
            return false
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "DELETE"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            return request
        }
        guard let outcome else { return false }
        return (200..<300).contains(outcome.statusCode)
    }

    // MARK: Kök Klasör

    /// `LabMate_Projects` kök klasörünü bulur; yoksa oluşturur. Sonuç önbelleğe alınır.
    public func getOrCreateRootFolder() async -> String? {
        if let cached = cachedRootFolderId {
            return cached
        }
        // [HIGH-03] Sorgu değerleri sanitize edilir (Drive Query Injection koruması).
        let sahipsiz = buildRootFolderQuery(Self.rootFolderName, ownedOnly: false)
        let sahipli = buildRootFolderQuery(Self.rootFolderName, ownedOnly: true)
        var ids = await listFileIds(sahipsiz, orderBy: "createdTime")
        if ids == nil {
            ids = await listFileIds(sahipli, orderBy: "createdTime")
        }
        let id: String?
        if let first = ids?.first {
            id = first
        } else {
            id = await createRootFolder()
        }
        if let id {
            cachedRootFolderId = id
        }
        return id
    }

    // MARK: Arama / Kilit

    /// Belirtilen dosya için Drive'da `~<dosya>.lock` var mı? (Masaüstü paritesi.)
    public func isFileLockedOnDrive(fileName: String, parentFolderId: String? = nil) async -> Bool {
        let query = buildLockFileQuery(fileName, parentFolderId: parentFolderId)
        guard let ids = await listFileIds(query) else { return false }
        return !ids.isEmpty
    }

    /// Dosyayı adına (ve isteğe bağlı üst klasöre) göre bulur; en yeni değiştirilmiş ilk sonucu döner.
    public func findFileByName(fileName: String, parentFolderId: String? = nil) async -> String? {
        let query = buildFileByNameQuery(fileName, parentFolderId: parentFolderId)
        guard let ids = await listFileIds(query, orderBy: "modifiedTime desc") else { return nil }
        return ids.first
    }

    // MARK: Listeleme

    /// Kök klasör + alt klasörlerdeki tüm proje JSON'larını listeler.
    public func listProjectFiles() async -> [DriveProjectFile]? {
        guard let rootId = await getOrCreateRootFolder() else { return nil }
        guard let kokDosyalar = await listFilesPaged(
            query: buildRootProjectQuery(rootId),
            fields: Self.fieldsProjectFile,
            pageSize: 100,
            orderByModifiedDesc: true
        ) else {
            return nil
        }
        guard let altKlasorler = await listFilesPaged(
            query: buildRootSubfolderQuery(rootId),
            fields: Self.fieldsIdName,
            pageSize: 100,
            orderByModifiedDesc: false
        ) else {
            return kokDosyalar
        }

        var hepsi = kokDosyalar
        let klasorIds = altKlasorler
            .filter { !$0.id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            .map { $0.id }
        if !klasorIds.isEmpty {
            var klasorDosyalari = [[DriveProjectFile]](repeating: [], count: klasorIds.count)
            await withTaskGroup(of: (Int, [DriveProjectFile]).self) { group in
                for (index, klasorId) in klasorIds.enumerated() {
                    group.addTask {
                        let files = await self.listFilesPaged(
                            query: buildFolderProjectQuery(klasorId),
                            fields: DriveManager.fieldsProjectFile,
                            pageSize: 1000,
                            orderByModifiedDesc: false
                        )
                        return (index, files ?? [])
                    }
                }
                for await (index, files) in group {
                    klasorDosyalari[index] = files
                }
            }
            for files in klasorDosyalari {
                hepsi.append(contentsOf: files)
            }
        }
        return hepsi
    }

    /// Verilen klasörün altındaki alt klasörleri listeler.
    public func listSubfolders(parentFolderId: String) async -> [DriveProjectFile]? {
        let safeParent = sanitizeDriveLiteral(parentFolderId)
        if safeParent.isEmpty { return [] }
        return await listFilesPaged(
            query: buildRootSubfolderQuery(safeParent),
            fields: Self.fieldsIdName,
            pageSize: 1000,
            orderByModifiedDesc: false
        )
    }

    /// Kullanıcıyla paylaşılan proje JSON'larını listeler.
    public func listSharedWithMeProjectFiles() async -> [DriveProjectFile]? {
        await listFilesPaged(
            query: buildSharedWithMeQuery(),
            fields: Self.fieldsIdNameModifiedParents,
            pageSize: 1000,
            orderByModifiedDesc: false
        )
    }

    /// Paylaşılan bir klasördeki proje JSON'unu ve içeriğini indirir.
    ///
    /// İçeriğe `drive_id` alanı eklenir (masaüstü paritesi). `mimeType` belirtilmeden
    /// yüklenmiş eski dosyalar için yedek sorgu denenir.
    public func getSharedProjectJson(fid: String) async -> (name: String, data: Data)? {
        let safeFid = sanitizeDriveLiteral(fid)
        if safeFid.isEmpty { return nil }
        guard let ilkListe = await listFilesPaged(
            query: buildSharedProjectQuery(safeFid),
            fields: Self.fieldsIdName,
            pageSize: 100,
            orderByModifiedDesc: false
        ) else {
            return nil
        }
        var files = ilkListe
        if files.isEmpty {
            let fallback = await listFilesPaged(
                query: buildFolderProjectFallbackQuery(safeFid),
                fields: Self.fieldsIdName,
                pageSize: 100,
                orderByModifiedDesc: false
            )
            files = fallback ?? []
        }
        guard let ilk = files.first else { return nil }
        guard let bytes = await downloadFileToByteArray(driveId: ilk.id) else { return nil }
        return (name: ilk.name, data: driveIdEkle(bytes: bytes, fileId: ilk.id))
    }

    /// Paylaşılan klasördeki davet zarfını (`invite_*.key`) indirir.
    public func downloadInviteEnvelope(fid: String) async -> Data? {
        let safeFid = sanitizeDriveLiteral(fid)
        if safeFid.isEmpty { return nil }
        guard let files = await listFilesPaged(
            query: buildInviteEnvelopeQuery(safeFid),
            fields: Self.fieldsIdName,
            pageSize: 100,
            orderByModifiedDesc: false
        ) else {
            return nil
        }
        guard let ilk = files.first else { return nil }
        return await downloadFileToByteArray(driveId: ilk.id)
    }

    // MARK: appDataFolder

    /// appDataFolder içindeki dosyanın Drive kimliğini adına göre bulur.
    public func listAppDataFile(name: String) async -> String? {
        let safeName = sanitizeDriveLiteral(name)
        if safeName.isEmpty { return nil }
        let encodedQuery = queryString([
            ("q", buildAppDataFileQuery(safeName)),
            ("spaces", "appDataFolder"),
            ("fields", "files(id)"),
            ("pageSize", "10"),
        ])
        guard let url = makeURL(base: Self.apiBase, path: "/files", query: encodedQuery) else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "GET"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        guard let payload = outcome.data, let root = jsonObjectFrom(payload) else { return nil }
        guard let filesValue = root["files"], !filesValue.isNull else { return nil }
        guard case .array(let files) = filesValue else { return nil }
        for item in files {
            guard case .object(let obj) = item else { continue }
            guard let idValue = obj["id"], !idValue.isNull, let id = primitiveString(idValue) else {
                continue
            }
            return id
        }
        return nil
    }

    /// appDataFolder içindeki dosyayı indirir.
    public func downloadAppDataFile(fileId: String) async -> Data? {
        await downloadFileToByteArray(driveId: fileId)
    }

    /// appDataFolder'e dosya yazar: varsa içeriğini günceller, yoksa multipart yükler.
    public func uploadAppDataFile(
        name: String,
        content: Data,
        mimeType: String = "application/json"
    ) async -> String? {
        if let mevcutId = await listAppDataFile(name: name) {
            let guncellendi = await updateFileContent(driveId: mevcutId, content: content, mimeType: mimeType)
            return guncellendi ? mevcutId : nil
        }
        let metadata: [String: JSONValue] = [
            "name": .string(name),
            "parents": .array([.string("appDataFolder")]),
        ]
        guard let metadataData = encodeJSONObject(metadata) else { return nil }
        let boundary = "labmate-appdata-\(nowMillis())"
        let body = buildMultipartRelatedBody(
            boundary: boundary,
            parts: [
                (contentType: Self.jsonMediaType, data: metadataData),
                (contentType: mimeType, data: content),
            ]
        )
        guard let url = URL(string: "\(Self.uploadApiBase)/files?uploadType=multipart&fields=id") else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            request.setValue("multipart/related; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
            request.httpBody = body
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        return parseId(outcome)
    }

    // MARK: Klasör Projeleri

    /// Belirtilen klasördeki proje JSON'larını listeler; eski dosyalar için yedek sorgu dener.
    public func listFolderProjectFiles(folderId: String) async -> [DriveProjectFile]? {
        if folderId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return []
        }
        guard let res = await listFilesPaged(
            query: buildFolderProjectQuery(folderId),
            fields: Self.fieldsProjectFile,
            pageSize: 1000,
            orderByModifiedDesc: false
        ) else {
            return nil
        }
        if !res.isEmpty { return res }
        let fallback = await listFilesPaged(
            query: buildFolderProjectFallbackQuery(folderId),
            fields: Self.fieldsProjectFile,
            pageSize: 1000,
            orderByModifiedDesc: false
        )
        return fallback ?? res
    }

    /// Kullanıcıyla paylaşılan klasörleri listeler.
    public func listSharedWithMeFolders() async -> [DriveProjectFile]? {
        await listFilesPaged(
            query: buildSharedWithMeFoldersQuery(),
            fields: Self.fieldsIdNameModified,
            pageSize: 1000,
            orderByModifiedDesc: false
        )
    }

    // MARK: Dizin Dosyası (LabMate_Mine.json vb.)

    /// Dizin dosyasını okur.
    ///
    /// Dosya henüz yokken boş sözlük (`[:]`) döner; dosya bulunup indirilemezse
    /// veya bağlantı hatasında `nil`.
    public func dizinOku(
        dosyaAdi: String = DriveDizin.DIZIN_MINE_ADI,
        parentFolderId: String? = nil
    ) async -> [String: JSONValue]? {
        if dosyaAdi.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return nil }
        let hedef: String
        if let parentFolderId {
            hedef = parentFolderId
        } else {
            guard let root = await getOrCreateRootFolder() else { return nil }
            hedef = root
        }
        guard let files = await listFilesPaged(
            query: buildDizinQuery(hedef, dosyaAdi),
            fields: Self.fieldsIdNameModified,
            pageSize: 100,
            orderByModifiedDesc: true
        ) else {
            return nil
        }
        guard let secili = files.first else { return [:] }
        guard let bytes = await downloadFileToByteArray(driveId: secili.id) else { return nil }
        return dizinGovdesiCoz(bytes)
    }

    /// Dizin dosyasını yazar: varsa içerik güncellenir, yoksa yeni dosya yüklenir.
    public func dizinYaz(
        dizin: [String: JSONValue],
        dosyaAdi: String = DriveDizin.DIZIN_MINE_ADI,
        parentFolderId: String? = nil
    ) async -> Bool {
        if dosyaAdi.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return false }
        let hedef: String
        if let parentFolderId {
            hedef = parentFolderId
        } else {
            guard let root = await getOrCreateRootFolder() else { return false }
            hedef = root
        }
        guard let icerik = try? JSONValue.encodeObject(dizin, prettyPrinted: false) else {
            return false
        }
        if let mevcut = await findFileByName(fileName: dosyaAdi, parentFolderId: hedef) {
            return await updateFileContent(driveId: mevcut, content: icerik, mimeType: "application/json")
        }
        return await uploadFile(
            name: dosyaAdi,
            content: icerik,
            mimeType: "application/json",
            driveFolderId: hedef
        ) != nil
    }

    /// Dizin dosyasını pid bazında günceller (okur → girdiyi ekler → değiştiyse yazar).
    public func dizinGuncelle(
        girdi: [String: JSONValue],
        dosyaAdi: String = DriveDizin.DIZIN_MINE_ADI,
        parentFolderId: String? = nil
    ) async -> Bool {
        if dizinMetni(girdi, "pid") == nil { return true }
        guard let mevcut = await dizinOku(dosyaAdi: dosyaAdi, parentFolderId: parentFolderId) else {
            return false
        }
        let (yeni, degisti) = dizinGirdisiEkle(mevcut, girdi)
        if !degisti { return true }
        return await dizinYaz(dizin: yeni, dosyaAdi: dosyaAdi, parentFolderId: parentFolderId)
    }

    // MARK: Dosya İçeriği Güncelleme

    /// Mevcut bir dosyanın içeriğini günceller (`uploadType=media` PATCH).
    ///
    /// JSON güncellemelerinde başarı sonrası `mimeType` metadata onarımı en iyi çaba
    /// ile yapılır (eski sürümlerin mimeType'sız yüklediği dosyalar için).
    public func updateFileContent(
        driveId: String,
        content: Data,
        mimeType: String = "application/json"
    ) async -> Bool {
        guard let url = URL(
            string: "\(Self.uploadApiBase)/files/\(urlEncode(driveId))?uploadType=media&supportsAllDrives=true"
        ) else {
            return false
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            buildMediaPatchRequest(url: url, auth: auth, content: content, mimeType: mimeType)
        }
        guard let outcome else { return false }
        let ok = (200..<300).contains(outcome.statusCode)
        if ok && mimeType == "application/json" {
            let meta: [String: JSONValue] = ["mimeType": .string(mimeType)]
            if let metaData = encodeJSONObject(meta),
               let metaURL = URL(
                   string: "\(Self.apiBase)/files/\(urlEncode(driveId))?supportsAllDrives=true&fields=id"
               ) {
                _ = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
                    var request = URLRequest(url: metaURL)
                    request.httpMethod = "PATCH"
                    request.setValue(auth, forHTTPHeaderField: "Authorization")
                    request.setValue(Self.jsonMediaType, forHTTPHeaderField: "Content-Type")
                    request.httpBody = metaData
                    return request
                }
            }
        }
        return ok
    }

    // MARK: Hesap / Paylaşım

    /// Oturumdaki Google hesabının e-posta adresini getirir.
    public func fetchAccountEmail() async -> String? {
        guard let url = URL(string: "\(Self.apiBase)/about?fields=user(emailAddress)") else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "GET"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        guard let payload = outcome.data, let root = jsonObjectFrom(payload) else { return nil }
        guard let user = root["user"]?.objectValue else { return nil }
        guard let emailValue = user["emailAddress"], !emailValue.isNull else { return nil }
        return primitiveString(emailValue)
    }

    /// Klasörü (veya dosyayı) belirtilen e-posta adresiyle paylaşır (writer/reader).
    public func shareFolder(folderId: String, email: String, role: String = "writer") async -> Bool {
        let temizEmail = email.trimmingCharacters(in: .whitespacesAndNewlines)
        if folderId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !temizEmail.contains("@") {
            return false
        }
        let bodyObj: [String: JSONValue] = [
            "type": .string("user"),
            "role": .string(role),
            "emailAddress": .string(temizEmail),
        ]
        guard let bodyData = encodeJSONObject(bodyObj),
              let url = URL(
                  string: "\(Self.apiBase)/files/\(urlEncode(folderId))/permissions?sendNotificationEmail=false&supportsAllDrives=true"
              ) else {
            return false
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            request.setValue(Self.jsonMediaType, forHTTPHeaderField: "Content-Type")
            request.httpBody = bodyData
            return request
        }
        guard let outcome else { return false }
        return (200..<300).contains(outcome.statusCode)
    }

    // MARK: Ek Yardımcılar (Android DriveManager'da satır içi olan işlemler)

    /// Belirtilen klasörde yeni bir alt klasör oluşturur.
    public func createFolder(name: String, parentId: String? = nil) async -> String? {
        var metadata: [String: JSONValue] = [
            "name": .string(name),
            "mimeType": .string(Self.FOLDER_MIME),
        ]
        if let parentId {
            metadata["parents"] = .array([.string(parentId)])
        }
        guard let bodyData = encodeJSONObject(metadata),
              let url = URL(string: "\(Self.apiBase)/files?fields=id&supportsAllDrives=true") else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            request.setValue(Self.jsonMediaType, forHTTPHeaderField: "Content-Type")
            request.httpBody = bodyData
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        return parseId(outcome)
    }

    /// Adına göre alt klasörü bulur; yoksa oluşturur.
    public func findOrCreateFolder(name: String, parentId: String? = nil) async -> String? {
        let hedef: String
        if let parentId {
            hedef = parentId
        } else {
            guard let root = await getOrCreateRootFolder() else { return nil }
            hedef = root
        }
        if let altKlasorler = await listSubfolders(parentFolderId: hedef),
           let mevcut = altKlasorler.first(where: { $0.name == name }) {
            return mevcut.id
        }
        return await uploadFile(
            name: name,
            content: Data(),
            mimeType: Self.FOLDER_MIME,
            driveFolderId: hedef
        )
    }

    /// Dosyayı klasörde adına göre bulur: varsa içeriğini günceller, yoksa yükler.
    ///
    /// Davet zarfı (`invite_<hash>.key`), `envanter_ref.json`, `LabMate_Profile.json`
    /// gibi tekil JSON dosyaları için kullanılır.
    public func upsertFile(
        name: String,
        content: Data,
        mimeType: String = "application/json",
        folderId: String? = nil
    ) async -> String? {
        let hedef: String
        if let folderId {
            hedef = folderId
        } else {
            guard let root = await getOrCreateRootFolder() else { return nil }
            hedef = root
        }
        if let mevcut = await findFileByName(fileName: name, parentFolderId: hedef) {
            let guncellendi = await updateFileContent(driveId: mevcut, content: content, mimeType: mimeType)
            return guncellendi ? mevcut : nil
        }
        return await uploadFile(
            name: name,
            content: content,
            mimeType: mimeType,
            driveFolderId: hedef
        )
    }

    /// Davet zarfını (`invite_*.key`) klasöre yazar/günceller.
    public func uploadInviteEnvelope(
        folderId: String,
        fileName: String,
        content: Data
    ) async -> String? {
        await upsertFile(
            name: fileName,
            content: content,
            mimeType: "application/json",
            folderId: folderId
        )
    }

    /// Dosya metadata'sını getirir (Android'de satır içi kullanılan alanlar için).
    public func getFileMetadata(
        driveId: String,
        fields: String = "id,name,mimeType,modifiedTime,size,parents"
    ) async -> [String: JSONValue]? {
        let qs = queryString([
            ("fields", fields),
            ("supportsAllDrives", "true"),
        ])
        guard let url = makeURL(
            base: Self.apiBase,
            path: "/files/\(urlEncode(driveId))",
            query: qs
        ) else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "GET"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        guard let payload = outcome.data else { return nil }
        return jsonObjectFrom(payload)
    }

    /// Dosya/klasör izinlerini listeler.
    public func listPermissions(fileId: String) async -> [[String: JSONValue]]? {
        let qs = queryString([
            ("fields", "permissions(id,type,role,emailAddress)"),
            ("supportsAllDrives", "true"),
        ])
        guard let url = makeURL(
            base: Self.apiBase,
            path: "/files/\(urlEncode(fileId))/permissions",
            query: qs
        ) else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "GET"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        guard let payload = outcome.data, let root = jsonObjectFrom(payload) else { return nil }
        guard let permissionsValue = root["permissions"], !permissionsValue.isNull else { return [] }
        guard case .array(let items) = permissionsValue else { return nil }
        return items.compactMap { item -> [String: JSONValue]? in
            guard case .object(let obj) = item else { return nil }
            return obj
        }
    }

    /// Bir izni siler.
    public func deletePermission(fileId: String, permissionId: String) async -> Bool {
        let qs = queryString([("supportsAllDrives", "true")])
        guard let url = makeURL(
            base: Self.apiBase,
            path: "/files/\(urlEncode(fileId))/permissions/\(urlEncode(permissionId))",
            query: qs
        ) else {
            return false
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "DELETE"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            return request
        }
        guard let outcome else { return false }
        return (200..<300).contains(outcome.statusCode)
    }

    // MARK: - Özel: Merkezi İstek / Yeniden Deneme

    /// Token sağlayıcıdan Authorization başlık değerini alır ve normalize eder.
    /// Sağlayıcı ham token ya da `Bearer ...` döndürebilir.
    private func authorizationHeader() async -> String? {
        guard let raw = await tokenProvider.bearerToken() else { return nil }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return nil }
        if trimmed.lowercased().hasPrefix("bearer ") {
            let token = String(trimmed.dropFirst(7)).trimmingCharacters(in: .whitespacesAndNewlines)
            return token.isEmpty ? nil : "Bearer \(token)"
        }
        return "Bearer \(trimmed)"
    }

    /// Tüm Drive çağrılarının merkezi: token, 401'de tek refresh + retry, 429/503 sınırlı backoff.
    ///
    /// - `maxBytes`: bu çağrı için azami yanıt gövdesi baytı.
    /// - `toFile`: `true` ise gövde URLSession geçici dosyasına indirilir (büyük dosyalar).
    /// - Dönüş: nihai deneme sonucu; token yok/refresh başarısız/ağ hatasında `nil`.
    private func call(
        maxBytes: Int,
        toFile: Bool = false,
        build: (String) -> URLRequest
    ) async -> DriveAttemptOutcome? {
        // İstek daha atılmadan önceki kod yanıltıcı olmasın: token yoksa nil (ağ/oturum).
        sonHttpKodu = nil
        guard let ilkAuth = await authorizationHeader() else { return nil }
        var auth = ilkAuth
        var outcome = await execute(build(auth), maxBytes: maxBytes, toFile: toFile)
        var tokenYenilendi = false
        var backoffDenemesi = 0

        while let current = outcome {
            if current.statusCode == 401 && !tokenYenilendi {
                discardOutcome(current)
                let yenilendi = await tokenProvider.refreshAccessToken()
                if !yenilendi { return nil }
                guard let yeniAuth = await authorizationHeader() else { return nil }
                auth = yeniAuth
                tokenYenilendi = true
                outcome = await execute(build(auth), maxBytes: maxBytes, toFile: toFile)
            } else if (current.statusCode == 429 || current.statusCode == 503)
                        && backoffDenemesi < Self.rateLimitMaxRetry {
                let delayMs = Self.retryDelayMs(
                    retryAfterSeconds: current.retryAfterSeconds,
                    attempt: backoffDenemesi
                )
                discardOutcome(current)
                let beklemeMs = min(max(0, delayMs), Self.maxRetryAfterMs)
                if beklemeMs > 0 {
                    try? await Task.sleep(nanoseconds: UInt64(beklemeMs) * 1_000_000)
                }
                backoffDenemesi += 1
                outcome = await execute(build(auth), maxBytes: maxBytes, toFile: toFile)
            } else {
                return current
            }
        }
        return nil
    }

    /// `Retry-After` (saniye) veya Android backoff listesine göre bekleme (ms) hesaplar.
    private static func retryDelayMs(retryAfterSeconds: Int64?, attempt: Int) -> Int64 {
        if let retryAfterSeconds {
            let (ms, overflow) = retryAfterSeconds.multipliedReportingOverflow(by: 1000)
            if !overflow {
                return ms
            }
        }
        if attempt >= 0 && attempt < rateLimitBackoffMs.count {
            return rateLimitBackoffMs[attempt]
        }
        return rateLimitDefaultBackoffMs
    }

    private func execute(
        _ request: URLRequest,
        maxBytes: Int,
        toFile: Bool
    ) async -> DriveAttemptOutcome? {
        if toFile {
            return await executeDownload(request, maxBytes: maxBytes)
        }
        return await executeBuffered(request, maxBytes: maxBytes)
    }

    /// Küçük/orta yanıtları akış üzerinden sınırla okuyarak belleğe toplar.
    /// Gövde `maxBytes`'ı aşarsa `exceeded: true` ile (gövdesiz) döner.
    private func executeBuffered(
        _ request: URLRequest,
        maxBytes: Int
    ) async -> DriveAttemptOutcome? {
        do {
            let (bytes, response) = try await session.bytes(for: request)
            guard let http = response as? HTTPURLResponse else { return nil }
            let status = http.statusCode
            sonHttpKodu = status
            let retryAfter = Self.retryAfterSeconds(from: http)
            let limit = Int64(maxBytes)

            if let length = Self.contentLength(of: http), length > limit {
                return DriveAttemptOutcome(
                    statusCode: status,
                    retryAfterSeconds: retryAfter,
                    data: nil,
                    fileURL: nil,
                    exceeded: true
                )
            }
            if !(200..<300).contains(status) {
                // Hata gövdesi hiçbir çağıran tarafından okunmaz; sınır için toplanmaz.
                return DriveAttemptOutcome(
                    statusCode: status,
                    retryAfterSeconds: retryAfter,
                    data: nil,
                    fileURL: nil,
                    exceeded: false
                )
            }
            var data = Data()
            if let length = Self.contentLength(of: http), length > 0, length <= limit {
                data.reserveCapacity(Int(length))
            }
            for try await byte in bytes {
                if data.count >= maxBytes {
                    return DriveAttemptOutcome(
                        statusCode: status,
                        retryAfterSeconds: retryAfter,
                        data: nil,
                        fileURL: nil,
                        exceeded: true
                    )
                }
                data.append(byte)
            }
            return DriveAttemptOutcome(
                statusCode: status,
                retryAfterSeconds: retryAfter,
                data: data,
                fileURL: nil,
                exceeded: false
            )
        } catch {
            return nil
        }
    }

    /// Büyük dosya indirmelerini URLSession'ın geçici dosyasına akıtır ve boyut sınırını uygular.
    private func executeDownload(
        _ request: URLRequest,
        maxBytes: Int
    ) async -> DriveAttemptOutcome? {
        do {
            let (tempURL, response) = try await session.download(for: request)
            guard let http = response as? HTTPURLResponse else {
                try? FileManager.default.removeItem(at: tempURL)
                return nil
            }
            let status = http.statusCode
            sonHttpKodu = status
            let retryAfter = Self.retryAfterSeconds(from: http)
            let limit = Int64(maxBytes)

            if !(200..<300).contains(status) {
                try? FileManager.default.removeItem(at: tempURL)
                return DriveAttemptOutcome(
                    statusCode: status,
                    retryAfterSeconds: retryAfter,
                    data: nil,
                    fileURL: nil,
                    exceeded: false
                )
            }
            if let length = Self.contentLength(of: http), length > limit {
                try? FileManager.default.removeItem(at: tempURL)
                return DriveAttemptOutcome(
                    statusCode: status,
                    retryAfterSeconds: retryAfter,
                    data: nil,
                    fileURL: nil,
                    exceeded: true
                )
            }
            if Self.fileSize(at: tempURL) > limit {
                try? FileManager.default.removeItem(at: tempURL)
                return DriveAttemptOutcome(
                    statusCode: status,
                    retryAfterSeconds: retryAfter,
                    data: nil,
                    fileURL: nil,
                    exceeded: true
                )
            }
            return DriveAttemptOutcome(
                statusCode: status,
                retryAfterSeconds: retryAfter,
                data: nil,
                fileURL: tempURL,
                exceeded: false
            )
        } catch {
            return nil
        }
    }

    private static func retryAfterSeconds(from response: HTTPURLResponse) -> Int64? {
        guard let raw = response.value(forHTTPHeaderField: "Retry-After") else { return nil }
        return Int64(raw.trimmingCharacters(in: .whitespacesAndNewlines))
    }

    private static func contentLength(of response: HTTPURLResponse) -> Int64? {
        guard let raw = response.value(forHTTPHeaderField: "Content-Length") else { return nil }
        return Int64(raw.trimmingCharacters(in: .whitespacesAndNewlines))
    }

    private static func fileSize(at url: URL) -> Int64 {
        guard let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
              let size = attrs[.size] as? NSNumber else {
            return 0
        }
        return size.int64Value
    }

    // MARK: - Özel: Listeleme ve Dosya İşlemleri

    /// Sayfalı `files.list` çağrısı; en fazla `DriveManager.maxListPages` sayfa.
    private func listFilesPaged(
        query: String,
        fields: String,
        pageSize: Int,
        orderByModifiedDesc: Bool
    ) async -> [DriveProjectFile]? {
        var collected: [DriveProjectFile] = []
        var pageToken: String?
        var page = 0
        while page < Self.maxListPages {
            var items: [(String, String)] = [
                ("q", query),
                ("fields", fields),
                ("pageSize", String(pageSize)),
                ("includeItemsFromAllDrives", "true"),
                ("supportsAllDrives", "true"),
            ]
            if orderByModifiedDesc {
                items.append(("orderBy", "modifiedTime desc"))
            }
            if let pageToken {
                items.append(("pageToken", pageToken))
            }
            guard let url = makeURL(
                base: Self.apiBase,
                path: "/files",
                query: queryString(items)
            ) else {
                return nil
            }
            let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
                var request = URLRequest(url: url)
                request.httpMethod = "GET"
                request.setValue(auth, forHTTPHeaderField: "Authorization")
                return request
            }
            guard let outcome else { return nil }
            guard (200..<300).contains(outcome.statusCode) else { return nil }
            guard !outcome.exceeded, let payload = outcome.data else { return nil }
            guard let root = jsonObjectFrom(payload) else { return nil }

            if case .array(let files)? = root["files"] {
                for item in files {
                    guard case .object(let obj) = item else { continue }
                    guard let id = jsonString(obj, "id") else { continue }
                    guard let name = jsonString(obj, "name") else { continue }
                    let modifiedTime = jsonString(obj, "modifiedTime")
                    let size = jsonString(obj, "size").flatMap { Int64($0) }
                    let parents = jsonStringArray(obj, "parents")
                    collected.append(
                        DriveProjectFile(
                            id: id,
                            name: name,
                            modifiedTime: modifiedTime,
                            size: size,
                            parents: parents
                        )
                    )
                }
            }
            page += 1
            if let token = jsonString(root, "nextPageToken"), !token.isEmpty {
                pageToken = token
            } else {
                break
            }
        }
        return collected
    }

    /// Yalnızca dosya kimliklerini döndüren `files.list` çağrısı (`fields=files(id)`).
    private func listFileIds(_ query: String, orderBy: String? = nil) async -> [String]? {
        var items: [(String, String)] = [
            ("q", query),
            ("fields", "files(id)"),
            ("pageSize", "100"),
            ("includeItemsFromAllDrives", "true"),
            ("supportsAllDrives", "true"),
        ]
        if let orderBy {
            items.append(("orderBy", orderBy))
        }
        guard let url = makeURL(
            base: Self.apiBase,
            path: "/files",
            query: queryString(items)
        ) else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "GET"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        guard let payload = outcome.data, let root = jsonObjectFrom(payload) else { return nil }
        guard let filesValue = root["files"], !filesValue.isNull else { return [] }
        guard case .array(let files) = filesValue else { return nil }
        var ids: [String] = []
        for item in files {
            guard case .object(let obj) = item else { return nil }
            if let idValue = obj["id"], !idValue.isNull, let id = primitiveString(idValue) {
                ids.append(id)
            }
        }
        return ids
    }

    /// Kök `LabMate_Projects` klasörünü oluşturur (Android özel `createFolder` paritesi).
    private func createRootFolder() async -> String? {
        let metadata: [String: JSONValue] = [
            "name": .string(Self.rootFolderName),
            "mimeType": .string(Self.FOLDER_MIME),
        ]
        guard let metadataData = encodeJSONObject(metadata),
              let url = URL(string: "\(Self.apiBase)/files?fields=id") else {
            return nil
        }
        let outcome = await call(maxBytes: Self.maxAPIJSONBytes) { auth in
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.setValue(auth, forHTTPHeaderField: "Authorization")
            request.setValue(Self.jsonMediaType, forHTTPHeaderField: "Content-Type")
            request.httpBody = metadataData
            return request
        }
        guard let outcome else { return nil }
        guard (200..<300).contains(outcome.statusCode) else { return nil }
        return parseId(outcome)
    }

    /// Yanıttaki `id` alanını çıkarır (bounded body zaten `outcome.data` içindedir).
    private func parseId(_ outcome: DriveAttemptOutcome) -> String? {
        guard let payload = outcome.data, let root = jsonObjectFrom(payload) else { return nil }
        guard let idValue = root["id"], !idValue.isNull else { return nil }
        return primitiveString(idValue)
    }
}

// MARK: - Dosya Dışı Yardımcılar (file-private)

/// URL bileşeni kodlaması — Android `URLEncoder.encode(value, "UTF-8").replace("+", "%20")`
/// paritesi: alfanümerik + `-._*` dışındaki her şey `%XX` olur. `+` → `%2B` (çift kodlama yok).
private func urlEncode(_ value: String) -> String {
    var allowed = CharacterSet()
    allowed.insert(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._*")
    let encoded = value.addingPercentEncoding(withAllowedCharacters: allowed) ?? value
    return encoded.replacingOccurrences(of: "+", with: "%20")
}

/// Önceden kodlanmış sorgu parçalarını `k=v&k=v` biçiminde birleştirir.
/// Değerler ham verilir, burada bir kez kodlanır; `URLQueryItem` ile ikinci kez kodlanmaz.
private func queryString(_ items: [(String, String)]) -> String {
    items
        .map { "\(urlEncode($0.0))=\(urlEncode($0.1))" }
        .joined(separator: "&")
}

/// Taban + yol + (zaten kodlanmış) sorgudan URL kurar.
private func makeURL(base: String, path: String, query: String? = nil) -> URL? {
    var raw = base + path
    if let query, !query.isEmpty {
        raw += "?" + query
    }
    return URL(string: raw)
}

/// `multipart/related` gövdesi kurar (Drive multipart upload paritesi).
private func buildMultipartRelatedBody(
    boundary: String,
    parts: [(contentType: String, data: Data)]
) -> Data {
    var body = Data()
    let crlf = "\r\n"
    for part in parts {
        body.append(Data("--\(boundary)\(crlf)".utf8))
        body.append(Data("Content-Type: \(part.contentType)\(crlf)".utf8))
        body.append(Data("Content-Length: \(part.data.count)\(crlf)".utf8))
        body.append(Data(crlf.utf8))
        body.append(part.data)
        body.append(Data(crlf.utf8))
    }
    body.append(Data("--\(boundary)--\(crlf)".utf8))
    return body
}

/// JSONValue sözlüğünü UTF-8 JSON baytlarına çevirir (kompakt).
private func encodeJSONObject(_ nesne: [String: JSONValue]) -> Data? {
    try? JSONValue.encodeObject(nesne, prettyPrinted: false)
}

/// UTF-8 JSON baytlarını kök sözlüğe çözer; kök nesne değilse `nil`.
private func jsonObjectFrom(_ data: Data) -> [String: JSONValue]? {
    try? JSONValue.parseObject(from: data)
}

/// İlkel JSON değerini metne çevirir (Gson `asString` paritesi); ilkel değilse `nil`.
private func primitiveString(_ value: JSONValue) -> String? {
    switch value {
    case .string(let metin):
        return metin
    case .number, .bool:
        return value.stringValue
    case .null, .array, .object:
        return nil
    }
}

/// Nesne alanını ilkel metne çevirir (Android `stringOrNull` paritesi).
private func jsonString(_ obj: [String: JSONValue], _ key: String) -> String? {
    guard let value = obj[key] else { return nil }
    return primitiveString(value)
}

/// Nesne alanını ilkel metin dizisine çevirir (Android `stringArrayOrNull` paritesi).
private func jsonStringArray(_ obj: [String: JSONValue], _ key: String) -> [String] {
    guard case .array(let items)? = obj[key] else { return [] }
    var out: [String] = []
    out.reserveCapacity(items.count)
    for item in items {
        if let metin = primitiveString(item) {
            out.append(metin)
        }
    }
    return out
}

/// JSON gövdeye `drive_id` alanı ekler; gövde çözülemezse orijinali döndürür.
private func driveIdEkle(bytes: Data, fileId: String) -> Data {
    guard var root = jsonObjectFrom(bytes) else { return bytes }
    root["drive_id"] = .string(fileId)
    guard let encoded = try? JSONValue.encodeObject(root, prettyPrinted: false) else {
        return bytes
    }
    return encoded
}

/// Şu anki zaman (ms) — Android `System.currentTimeMillis()` paritesi.
private func nowMillis() -> Int64 {
    Int64(Date().timeIntervalSince1970 * 1000.0)
}

/// Bu deneme sonucuna ait geçici dosyayı siler (bellek gövdesinde etkisiz).
private func discardOutcome(_ outcome: DriveAttemptOutcome) {
    if let fileURL = outcome.fileURL {
        try? FileManager.default.removeItem(at: fileURL)
    }
}
