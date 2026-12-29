import Foundation

// MARK: - Erlen Sabit Enum Modelleri

/// Erlen bileşen kategori sabitleri.
public enum ErlenMediaCategory: String, Codable, Sendable, Equatable, CaseIterable {
    case baseMedia = "BASE_MEDIA"
    case supplement = "SUPPLEMENT"
    case custom = "CUSTOM"
    case inventory = "INVENTORY"
}

/// Erlen besiyeri / hacim olay tipleri — JSON değeri ve Türkçe başlık eşlemesi.
public enum ErlenEventType: String, Codable, Sendable, Equatable, CaseIterable {
    case initialFill = "INITIAL_FILL"
    case withdraw = "WITHDRAW"
    case addMedia = "ADD_MEDIA"
    case autoReplenish = "AUTO_REPLENISH"
    case topUp = "TOP_UP"

    public var baslik: String {
        switch self {
        case .initialFill: return "Başlangıç Dolumu"
        case .withdraw: return "Hacim / Örnek Çekimi"
        case .addMedia: return "Besiyeri / Takviye Ekleme"
        case .autoReplenish: return "Çekim + Otomatik Tamamlama"
        case .topUp: return "Hedef Hacme Tamamlama"
        }
    }
}

/// Erlen kültür durum sabitleri — JSON değeri ve Türkçe başlık eşlemesi.
public enum ErlenFlaskStatus: String, Codable, Sendable, Equatable, CaseIterable {
    case prepared = "PREPARED"
    case incubating = "INCUBATING"
    case paused = "PAUSED"
    case completed = "COMPLETED"
    case contaminated = "CONTAMINATED"

    public var baslik: String {
        switch self {
        case .prepared: return "Hazırlandı"
        case .incubating: return "İnkübasyonda"
        case .paused: return "Duraklatıldı"
        case .completed: return "Tamamlandı"
        case .contaminated: return "Kontamine"
        }
    }
}

/// Sıvı kültür popülasyon ölçüm formatları — JSON değeri, Türkçe başlık ve birim.
public enum PopulationFormat: String, Codable, Sendable, Equatable, CaseIterable {
    case od600 = "OD600"
    case cfuMl = "CFU_ML"
    case cellsMl = "CELLS_ML"
    case log10Cfu = "LOG10_CFU"
    case mcfarland = "MCFARLAND"
    case dcwGl = "DCW_GL"

    public var baslik: String {
        switch self {
        case .od600: return "OD₆₀₀ (Optik Yoğunluk)"
        case .cfuMl: return "CFU/mL (Koloni)"
        case .cellsMl: return "Hücre/mL (Sayım)"
        case .log10Cfu: return "log₁₀(CFU/mL)"
        case .mcfarland: return "McFarland Standardı"
        case .dcwGl: return "Kuru Hücre Ağırlığı (DCW)"
        }
    }

    public var birim: String {
        switch self {
        case .od600: return "OD₆₀₀"
        case .cfuMl: return "CFU/mL"
        case .cellsMl: return "hücre/mL"
        case .log10Cfu: return "log₁₀ CFU/mL"
        case .mcfarland: return "McF"
        case .dcwGl: return "g/L"
        }
    }

    /// Mantissa × 10^exponent bilimsel girişini destekleyen format mı?
    public var bilimselGosterimMi: Bool {
        self == .cfuMl || self == .cellsMl
    }
}

// MARK: - Erlen Veri Modelleri

/// Erlen içindeki tek bir sıvı besiyeri / takviye bileşeni.
public struct ErlenMediaComponent: Codable, Identifiable, Sendable, Equatable {
    public let id: String
    public var mediaName: String
    public var inventoryId: String?
    public var volumeMl: Double
    public var colorHex: String
    public var category: ErlenMediaCategory

    public init(
        id: String = UUID().uuidString,
        mediaName: String = "",
        inventoryId: String? = nil,
        volumeMl: Double = 0.0,
        colorHex: String = "#E9C46A",
        category: ErlenMediaCategory = .baseMedia
    ) {
        self.id = id
        self.mediaName = mediaName
        self.inventoryId = inventoryId
        self.volumeMl = volumeMl
        self.colorHex = colorHex
        self.category = category
    }

    enum CodingKeys: String, CodingKey {
        case id
        case mediaName = "media_name"
        case inventoryId = "inventory_id"
        case volumeMl = "volume_ml"
        case colorHex = "color_hex"
        case category
    }
}

/// Bir olay anındaki bileşim anlık görüntüsü (audit & zaman çizelgesi).
public struct ErlenComponentSnapshot: Codable, Sendable, Equatable {
    public let mediaName: String
    public let volumeMl: Double
    public let percent: Double
    public let colorHex: String

    public init(
        mediaName: String = "",
        volumeMl: Double = 0.0,
        percent: Double = 0.0,
        colorHex: String = "#E9C46A"
    ) {
        self.mediaName = mediaName
        self.volumeMl = volumeMl
        self.percent = percent
        self.colorHex = colorHex
    }

    enum CodingKeys: String, CodingKey {
        case mediaName = "media_name"
        case volumeMl = "volume_ml"
        case percent
        case colorHex = "color_hex"
    }
}

/// Erlen hacim / besiyeri işlem olayı (çekim, ekleme, otomatik tamamlama, top-up).
public struct ErlenMediaEvent: Codable, Identifiable, Sendable, Equatable {
    public let id: String
    public let timestamp: Int64
    public let elapsedHours: Double
    public let eventType: ErlenEventType
    public let volumeBeforeMl: Double
    public let deltaWithdrawMl: Double
    public let deltaAddMl: Double
    public let volumeAfterMl: Double
    public let addedMediaName: String?
    public let addedInventoryId: String?
    public let purpose: String
    public let dilutionRatio: Double
    public let note: String
    public let compositionSnapshot: [ErlenComponentSnapshot]

    public init(
        id: String = UUID().uuidString,
        timestamp: Int64 = ErlenKulturMantigi.suAnMillis(),
        elapsedHours: Double = 0.0,
        eventType: ErlenEventType = .initialFill,
        volumeBeforeMl: Double = 0.0,
        deltaWithdrawMl: Double = 0.0,
        deltaAddMl: Double = 0.0,
        volumeAfterMl: Double = 0.0,
        addedMediaName: String? = nil,
        addedInventoryId: String? = nil,
        purpose: String = "",
        dilutionRatio: Double = 1.0,
        note: String = "",
        compositionSnapshot: [ErlenComponentSnapshot] = []
    ) {
        self.id = id
        self.timestamp = timestamp
        self.elapsedHours = elapsedHours
        self.eventType = eventType
        self.volumeBeforeMl = volumeBeforeMl
        self.deltaWithdrawMl = deltaWithdrawMl
        self.deltaAddMl = deltaAddMl
        self.volumeAfterMl = volumeAfterMl
        self.addedMediaName = addedMediaName
        self.addedInventoryId = addedInventoryId
        self.purpose = purpose
        self.dilutionRatio = dilutionRatio
        self.note = note
        self.compositionSnapshot = compositionSnapshot
    }

    enum CodingKeys: String, CodingKey {
        case id
        case timestamp
        case elapsedHours = "elapsed_hours"
        case eventType = "event_type"
        case volumeBeforeMl = "volume_before_ml"
        case deltaWithdrawMl = "delta_withdraw_ml"
        case deltaAddMl = "delta_add_ml"
        case volumeAfterMl = "volume_after_ml"
        case addedMediaName = "added_media_name"
        case addedInventoryId = "added_inventory_id"
        case purpose
        case dilutionRatio = "dilution_ratio"
        case note
        case compositionSnapshot = "composition_snapshot"
    }
}

/// Erlen mikrobiyal popülasyon ölçüm veya tahmini seyrelme kaydı.
public struct ErlenPopulationRecord: Codable, Identifiable, Sendable, Equatable {
    public let id: String
    public let timestamp: Int64
    public let elapsedHours: Double
    public var format: PopulationFormat
    public var rawValue: Double
    public var mantissa: Double?
    public var exponent: Int?
    public var normalizedCfuMl: Double
    public var isEstimated: Bool
    public var isEdited: Bool
    public var linkedMediaEventId: String?
    public var note: String

    public init(
        id: String = UUID().uuidString,
        timestamp: Int64 = ErlenKulturMantigi.suAnMillis(),
        elapsedHours: Double = 0.0,
        format: PopulationFormat = .od600,
        rawValue: Double = 0.0,
        mantissa: Double? = nil,
        exponent: Int? = nil,
        normalizedCfuMl: Double = 0.0,
        isEstimated: Bool = false,
        isEdited: Bool = false,
        linkedMediaEventId: String? = nil,
        note: String = ""
    ) {
        self.id = id
        self.timestamp = timestamp
        self.elapsedHours = elapsedHours
        self.format = format
        self.rawValue = rawValue
        self.mantissa = mantissa
        self.exponent = exponent
        self.normalizedCfuMl = normalizedCfuMl
        self.isEstimated = isEstimated
        self.isEdited = isEdited
        self.linkedMediaEventId = linkedMediaEventId
        self.note = note
    }

    enum CodingKeys: String, CodingKey {
        case id
        case timestamp
        case elapsedHours = "elapsed_hours"
        case format
        case rawValue = "raw_value"
        case mantissa
        case exponent
        case normalizedCfuMl = "normalized_cfu_ml"
        case isEstimated = "is_estimated"
        case isEdited = "is_edited"
        case linkedMediaEventId = "linked_media_event_id"
        case note
    }
}

/// Tek bir Sıvı Besiyeri Erlen düzeneği — bileşenler, hacim geçmişi ve büyüme kinetiği.
public struct ErlenFlask: Codable, Identifiable, Sendable, Equatable {
    public let id: String
    public var code: String
    public var label: String
    public var capacityMl: Double
    public var targetWorkingVolumeMl: Double?
    public var temperatureC: Double
    public var shakingRpm: Int
    public var organismName: String
    public var sampleId: String?
    public var status: ErlenFlaskStatus
    public var odToCfuFactor: Double
    public var incubationStartMillis: Int64?
    public var components: [ErlenMediaComponent]
    public var mediaHistory: [ErlenMediaEvent]
    public var populationHistory: [ErlenPopulationRecord]
    public var notes: String

    public init(
        id: String = UUID().uuidString,
        code: String = "E1",
        label: String = "",
        capacityMl: Double = 500.0,
        targetWorkingVolumeMl: Double? = nil,
        temperatureC: Double = 37.0,
        shakingRpm: Int = 180,
        organismName: String = "",
        sampleId: String? = nil,
        status: ErlenFlaskStatus = .incubating,
        odToCfuFactor: Double = 8e8,
        incubationStartMillis: Int64? = nil,
        components: [ErlenMediaComponent] = [],
        mediaHistory: [ErlenMediaEvent] = [],
        populationHistory: [ErlenPopulationRecord] = [],
        notes: String = ""
    ) {
        self.id = id
        self.code = code
        self.label = label
        self.capacityMl = capacityMl
        self.targetWorkingVolumeMl = targetWorkingVolumeMl
        self.temperatureC = temperatureC
        self.shakingRpm = shakingRpm
        self.organismName = organismName
        self.sampleId = sampleId
        self.status = status
        self.odToCfuFactor = odToCfuFactor
        self.incubationStartMillis = incubationStartMillis
        self.components = components
        self.mediaHistory = mediaHistory
        self.populationHistory = populationHistory
        self.notes = notes
    }

    enum CodingKeys: String, CodingKey {
        case id
        case code
        case label
        case capacityMl = "capacity_ml"
        case targetWorkingVolumeMl = "target_working_volume_ml"
        case temperatureC = "temperature_c"
        case shakingRpm = "shaking_rpm"
        case organismName = "organism_name"
        case sampleId = "sample_id"
        case status
        case odToCfuFactor = "od_to_cfu_factor"
        case incubationStartMillis = "incubation_start_millis"
        case components
        case mediaHistory = "media_history"
        case populationHistory = "population_history"
        case notes
    }
}

// MARK: - Şablon ve İşlem Sonuç Modelleri

/// Hazır sıvı besiyeri şablonu (ad + hex renk + varsayılan kategori).
public struct HazirSiviBesiyeri: Codable, Sendable, Equatable {
    public let ad: String
    public let renkHex: String
    public let kategori: ErlenMediaCategory

    public init(
        ad: String,
        renkHex: String,
        kategori: ErlenMediaCategory = .baseMedia
    ) {
        self.ad = ad
        self.renkHex = renkHex
        self.kategori = kategori
    }
}

/// Homojen çekim (+ opsiyonel tamamlama) işlemi için canlı önizleme sonucu.
public struct ErlenCekimOnizleme: Codable, Sendable, Equatable {
    public let gecerli: Bool
    public let hataMesaji: String?
    public let hacimOnceMl: Double
    public let cekilenMl: Double
    public let eklenenMl: Double
    public let hacimSonraMl: Double
    public let seyrelmeOrani: Double
    public let yeniBilesenler: [ErlenMediaComponent]
    public let yeniSnapshot: [ErlenComponentSnapshot]
    public let tahminiYeniCfuMl: Double?
    public let tahminiYeniRawDeger: Double?
    public let tahminiFormat: PopulationFormat?

    public init(
        gecerli: Bool,
        hataMesaji: String? = nil,
        hacimOnceMl: Double = 0.0,
        cekilenMl: Double = 0.0,
        eklenenMl: Double = 0.0,
        hacimSonraMl: Double = 0.0,
        seyrelmeOrani: Double = 1.0,
        yeniBilesenler: [ErlenMediaComponent] = [],
        yeniSnapshot: [ErlenComponentSnapshot] = [],
        tahminiYeniCfuMl: Double? = nil,
        tahminiYeniRawDeger: Double? = nil,
        tahminiFormat: PopulationFormat? = nil
    ) {
        self.gecerli = gecerli
        self.hataMesaji = hataMesaji
        self.hacimOnceMl = hacimOnceMl
        self.cekilenMl = cekilenMl
        self.eklenenMl = eklenenMl
        self.hacimSonraMl = hacimSonraMl
        self.seyrelmeOrani = seyrelmeOrani
        self.yeniBilesenler = yeniBilesenler
        self.yeniSnapshot = yeniSnapshot
        self.tahminiYeniCfuMl = tahminiYeniCfuMl
        self.tahminiYeniRawDeger = tahminiYeniRawDeger
        self.tahminiFormat = tahminiFormat
    }
}

/// Erlen besiyeri / çekim mutasyonunun atomik saf çıktı paketi.
public struct ErlenIslemSonucu: Codable, Sendable, Equatable {
    public let basarili: Bool
    public let hataMesaji: String?
    public let guncelErlen: ErlenFlask
    public let olay: ErlenMediaEvent?
    public let tahminiPopulasyon: ErlenPopulationRecord?
    public let adimMetni: String

    public init(
        basarili: Bool,
        hataMesaji: String? = nil,
        guncelErlen: ErlenFlask,
        olay: ErlenMediaEvent? = nil,
        tahminiPopulasyon: ErlenPopulationRecord? = nil,
        adimMetni: String = ""
    ) {
        self.basarili = basarili
        self.hataMesaji = hataMesaji
        self.guncelErlen = guncelErlen
        self.olay = olay
        self.tahminiPopulasyon = tahminiPopulasyon
        self.adimMetni = adimMetni
    }
}

/// Mikrobiyal büyüme kinetiği özeti (spesifik büyüme hızı μ ve katlanma süresi td).
public struct BuyumeKinetigi: Codable, Sendable, Equatable {
    public let muSaat: Double?
    public let katlanmaDakika: Double?
    public let sonCfuMl: Double?
    public let sonOd600: Double?
    public let olcumSayisi: Int

    public init(
        muSaat: Double? = nil,
        katlanmaDakika: Double? = nil,
        sonCfuMl: Double? = nil,
        sonOd600: Double? = nil,
        olcumSayisi: Int = 0
    ) {
        self.muSaat = muSaat
        self.katlanmaDakika = katlanmaDakika
        self.sonCfuMl = sonCfuMl
        self.sonOd600 = sonOd600
        self.olcumSayisi = olcumSayisi
    }
}

// MARK: - Sıvı Besiyeri Erlen Düzeneği İş Mantığı Motoru

/// Sıvı Besiyeri Erlen Düzeneği saf matematik ve iş mantığı motoru.
///
/// Android `ErlenKulturMantigi.kt` ile birebir matematiksel eşlik sağlar.
/// Harici bağımlılık yoktur (yalnızca `Foundation`).
public enum ErlenKulturMantigi: Sendable {
    private static let eps = 1e-6
    private static let defaultColorHex = "#E9C46A"
    private static let emptyColorHex = "#D8EEF8"
    private static let emptyColorARGB: UInt32 = 0xFFD8EEF8
    private static let defaultColorARGB: UInt32 = 0xFFE9C46A

    /// Standart McFarland 1.0 ≈ 3.0 × 10⁸ CFU/mL (0.5 McF ≈ 1.5 × 10⁸ CFU/mL).
    private static let mcfarlandToCfu = 3.0e8

    /// 1 g/L kuru hücre ağırlığı ≈ 3.0 × OD600 eşdeğeri (E. coli ~0.33 g/L per OD600).
    private static let dcwToOd600 = 3.0

    /// Yaygın hazır sıvı besiyerleri ve karakteristik renkleri.
    public static let HAZIR_SIVI_BESIYERLERI: [HazirSiviBesiyeri] = [
        HazirSiviBesiyeri(ad: "LB Broth", renkHex: "#E9C46A", kategori: .baseMedia),
        HazirSiviBesiyeri(ad: "M9 Minimal", renkHex: "#D8EEF8", kategori: .baseMedia),
        HazirSiviBesiyeri(ad: "Terrific Broth (TB)", renkHex: "#C97D3A", kategori: .baseMedia),
        HazirSiviBesiyeri(ad: "TSB", renkHex: "#DFB864", kategori: .baseMedia),
        HazirSiviBesiyeri(ad: "Nutrient Broth", renkHex: "#E3C87D", kategori: .baseMedia),
        HazirSiviBesiyeri(ad: "PBS Tampon (pH 7.4)", renkHex: "#E6F4FA", kategori: .baseMedia),
        HazirSiviBesiyeri(ad: "Glukoz %20", renkHex: "#F2F7FA", kategori: .supplement),
        HazirSiviBesiyeri(ad: "MRS Broth", renkHex: "#9C5A2B", kategori: .baseMedia),
        HazirSiviBesiyeri(ad: "YPD Broth", renkHex: "#D49B4B", kategori: .baseMedia),
    ]

    private static let hazirAdHaritasi: [String: HazirSiviBesiyeri] = {
        var map: [String: HazirSiviBesiyeri] = [:]
        for item in HAZIR_SIVI_BESIYERLERI {
            map[item.ad.lowercased()] = item
        }
        return map
    }()

    /// Geçerli zaman damgası (epoch milisaniye).
    public static func suAnMillis() -> Int64 {
        Int64(Date().timeIntervalSince1970 * 1000.0)
    }

    /// Besiyeri adına göre bilinen şablon rengini bulur; yoksa `varsayilan` döner.
    public static func renkHexBul(mediaName: String, varsayilan: String = "#E9C46A") -> String {
        let temiz = mediaName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !temiz.isEmpty else { return varsayilan }
        if let exact = hazirAdHaritasi[temiz] {
            return exact.renkHex
        }
        if let partial = HAZIR_SIVI_BESIYERLERI.first(where: { item in
            let k = item.ad.lowercased()
            return temiz.contains(k) || k.contains(temiz)
        }) {
            return partial.renkHex
        }
        return varsayilan
    }

    /// Besiyeri adı ve envanter bağlantısına göre bileşen kategorisini belirler.
    public static func kategoriBelirle(mediaName: String, inventoryId: String?) -> ErlenMediaCategory {
        if let inv = inventoryId, !inv.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return .inventory
        }
        let temiz = mediaName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return hazirAdHaritasi[temiz]?.kategori ?? .custom
    }

    /// Kesik koni (Erlenmeyer) geometrisinde hacim oranını `[0, 1]` doğrusal yükseklik oranına `[0, 1]` çevirir.
    ///
    /// Formül: `V(h)/V(1) = (r(h)³ - R₀³) / (R₁³ - R₀³)`, `r(h) = R₀ + (R₁ - R₀)·h`
    /// ⇒ `h = (∛(R₀³ + p·(R₁³ - R₀³)) - R₀) / (R₁ - R₀)`
    public static func konikDolulukYuksekligi(
        volumeRatio: Double,
        rBottom: Double = 1.0,
        rTop: Double = 0.28
    ) -> Double {
        guard volumeRatio.isFinite else { return 0.0 }
        let p = clamp(volumeRatio, min: 0.0, max: 1.0)
        if p <= 0.0 { return 0.0 }
        if p >= 1.0 { return 1.0 }
        guard rBottom.isFinite, rTop.isFinite, rBottom > 0.0, rTop >= 0.0 else {
            return p
        }
        if abs(rTop - rBottom) < 1e-5 {
            return p
        }

        let r0Cube = rBottom * rBottom * rBottom
        let r1Cube = rTop * rTop * rTop
        let rAtH = cbrt(r0Cube + p * (r1Cube - r0Cube))
        let h = (rAtH - rBottom) / (rTop - rBottom)
        return clamp(h, min: 0.0, max: 1.0)
    }

    /// `#RRGGBB` veya `#AARRGGBB` hex renk dizgisini 32-bit ARGB değerine çevirir.
    public static func parseHexColorARGB(_ hex: String?, fallbackARGB: UInt32 = 0xFFE9C46A) -> UInt32 {
        guard let hex else { return fallbackARGB }
        var raw = hex.trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.hasPrefix("#") {
            raw.removeFirst()
        }
        switch raw.count {
        case 6:
            guard let value = UInt32(raw, radix: 16) else { return fallbackARGB }
            return 0xFF000000 | value
        case 8:
            guard let value = UInt32(raw, radix: 16) else { return fallbackARGB }
            return value
        default:
            return fallbackARGB
        }
    }

    /// Erlen bileşenlerinin hacim ağırlıklı ortalama karışım rengini ARGB `UInt32` olarak hesaplar.
    /// Pozitif hacimli bileşen yoksa açık su/cam tonu (`0xFFD8EEF8`) döner.
    public static func karisimRengiARGB(components: [ErlenMediaComponent]) -> UInt32 {
        var totalVol = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0

        for component in components {
            let v = component.volumeMl
            guard v.isFinite, v > 0.0 else { continue }
            let argb = parseHexColorARGB(component.colorHex, fallbackARGB: defaultColorARGB)
            let r = Double((argb >> 16) & 0xFF)
            let g = Double((argb >> 8) & 0xFF)
            let b = Double(argb & 0xFF)
            sumR += r * v
            sumG += g * v
            sumB += b * v
            totalVol += v
        }

        if totalVol <= 0.0 {
            return emptyColorARGB
        }
        let r = clampInt(Int((sumR / totalVol).rounded()), min: 0, max: 255)
        let g = clampInt(Int((sumG / totalVol).rounded()), min: 0, max: 255)
        let b = clampInt(Int((sumB / totalVol).rounded()), min: 0, max: 255)
        return (UInt32(0xFF) << 24) | (UInt32(r) << 16) | (UInt32(g) << 8) | UInt32(b)
    }

    /// Erlen bileşenlerinin hacim ağırlıklı ortalama karışım rengini `#RRGGBB` hex dizgisi olarak hesaplar.
    /// Pozitif hacimli bileşen yoksa açık su/cam tonu (`"#D8EEF8"`) döner.
    public static func karisimRengiHex(components: [ErlenMediaComponent]) -> String {
        var totalVol = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0

        for component in components {
            let v = component.volumeMl
            guard v.isFinite, v > 0.0 else { continue }
            let argb = parseHexColorARGB(component.colorHex, fallbackARGB: defaultColorARGB)
            let r = Double((argb >> 16) & 0xFF)
            let g = Double((argb >> 8) & 0xFF)
            let b = Double(argb & 0xFF)
            sumR += r * v
            sumG += g * v
            sumB += b * v
            totalVol += v
        }

        if totalVol <= 0.0 {
            return emptyColorHex
        }
        let r = clampInt(Int((sumR / totalVol).rounded()), min: 0, max: 255)
        let g = clampInt(Int((sumG / totalVol).rounded()), min: 0, max: 255)
        let b = clampInt(Int((sumB / totalVol).rounded()), min: 0, max: 255)
        return String(format: "#%02X%02X%02X", r, g, b)
    }

    /// Erlen içindeki toplam sıvı hacmi (mL).
    public static func toplamHacimMl(flask: ErlenFlask) -> Double {
        flask.components.reduce(0.0) { acc, item in
            (item.volumeMl.isFinite && item.volumeMl > 0.0) ? (acc + item.volumeMl) : acc
        }
    }

    /// Erlen kapasitesine göre doluluk yüzdesi `[0.0, 100.0]`.
    public static func dolulukYuzdesi(flask: ErlenFlask) -> Double {
        guard flask.capacityMl.isFinite, flask.capacityMl > 0.0 else { return 0.0 }
        return clamp((toplamHacimMl(flask: flask) / flask.capacityMl) * 100.0, min: 0.0, max: 100.0)
    }

    /// Mevcut bileşenlerden yüzde ve hacim içeren anlık bileşim fotoğrafı üretir.
    public static func bilesimSnapshotOlustur(components: [ErlenMediaComponent]) -> [ErlenComponentSnapshot] {
        let pozitifler = components.filter { $0.volumeMl.isFinite && $0.volumeMl > eps }
        let toplam = pozitifler.reduce(0.0) { $0 + $1.volumeMl }
        guard toplam > eps else { return [] }
        return pozitifler.map { c in
            ErlenComponentSnapshot(
                mediaName: c.mediaName,
                volumeMl: yuvarla(c.volumeMl, basamak: 4),
                percent: yuvarla((c.volumeMl / toplam) * 100.0, basamak: 2),
                colorHex: c.colorHex
            )
        }
    }

    /// Homojen çekim ve opsiyonel otomatik tamamlama işlemini erleni değiştirmeden önizler.
    ///
    /// - Çekimde tüm bileşenler aynı oranla `r = (V0 - Vcek) / V0` çarpılır (oran korunur).
    /// - `autoReplenish == true` ise çekilen hacim kadar taze besiyeri eklenir.
    /// - `seyrelmeOrani = (V0 - Vcek) / Vfinal` hesaplanır.
    public static func onizleHomojenCekim(
        flask: ErlenFlask,
        withdrawMl: Double,
        autoReplenish: Bool = false,
        replenishMediaName: String? = nil,
        replenishColorHex: String? = nil,
        replenishInventoryId: String? = nil
    ) -> ErlenCekimOnizleme {
        let v0 = toplamHacimMl(flask: flask)
        guard withdrawMl.isFinite, withdrawMl > 0.0 else {
            return ErlenCekimOnizleme(
                gecerli: false,
                hataMesaji: "Çekilecek hacim sıfırdan büyük olmalıdır.",
                hacimOnceMl: v0
            )
        }
        guard v0 > eps else {
            return ErlenCekimOnizleme(
                gecerli: false,
                hataMesaji: "Erlen boş olduğu için hacim çekilemez.",
                hacimOnceMl: 0.0
            )
        }
        guard withdrawMl <= v0 + eps else {
            return ErlenCekimOnizleme(
                gecerli: false,
                hataMesaji: "Çekilecek hacim (\(formatSayi(withdrawMl)) mL) mevcut hacmi (\(formatSayi(v0)) mL) aşıyor.",
                hacimOnceMl: v0
            )
        }

        let vCek = min(withdrawMl, v0)
        let kalanHacim = max(v0 - vCek, 0.0)
        let oran = v0 > eps ? clamp(kalanHacim / v0, min: 0.0, max: 1.0) : 0.0

        var yeniListe: [ErlenMediaComponent] = []
        for component in flask.components {
            guard component.volumeMl.isFinite, component.volumeMl > 0.0 else { continue }
            let yeniVol = component.volumeMl * oran
            if yeniVol > eps {
                var kopya = component
                kopya.volumeMl = yuvarla(yeniVol, basamak: 4)
                yeniListe.append(kopya)
            }
        }

        let eklenenMl: Double
        if autoReplenish {
            eklenenMl = vCek
            let enBuyukAd = flask.components
                .max(by: { $0.volumeMl < $1.volumeMl })?
                .mediaName
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let varsayilanAd = (enBuyukAd?.isEmpty == false) ? enBuyukAd! : "LB Broth"
            let rawAd = replenishMediaName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let temizAd = rawAd.isEmpty ? varsayilanAd : rawAd
            let temizEnvId = nonEmptyTrimmed(replenishInventoryId)
            let renk = nonEmptyTrimmed(replenishColorHex) ?? renkHexBul(mediaName: temizAd)
            bilesenEkleVeyaBirles(
                liste: &yeniListe,
                mediaName: temizAd,
                addMl: eklenenMl,
                colorHex: renk,
                inventoryId: temizEnvId
            )
        } else {
            eklenenMl = 0.0
        }

        let vFinal = yeniListe.reduce(0.0) { $0 + $1.volumeMl }
        let seyrelmeOrani = vFinal > eps ? clamp(kalanHacim / vFinal, min: 0.0, max: 1.0) : 0.0
        let snapshot = bilesimSnapshotOlustur(components: yeniListe)

        let sonPop = sonPopulasyonKaydi(flask: flask)
        let tahminiCfu = sonPop.map { $0.normalizedCfuMl * seyrelmeOrani }
        let tahminiRaw: Double? = sonPop.map { kayit in
            if kayit.format == .log10Cfu {
                if let cfu = tahminiCfu, cfu > 0.0 {
                    return log10(cfu)
                }
                return 0.0
            }
            return kayit.rawValue * seyrelmeOrani
        }

        return ErlenCekimOnizleme(
            gecerli: true,
            hacimOnceMl: yuvarla(v0, basamak: 4),
            cekilenMl: yuvarla(vCek, basamak: 4),
            eklenenMl: yuvarla(eklenenMl, basamak: 4),
            hacimSonraMl: yuvarla(vFinal, basamak: 4),
            seyrelmeOrani: yuvarla(seyrelmeOrani, basamak: 6),
            yeniBilesenler: yeniListe,
            yeniSnapshot: snapshot,
            tahminiYeniCfuMl: tahminiCfu,
            tahminiYeniRawDeger: tahminiRaw,
            tahminiFormat: sonPop?.format
        )
    }

    /// Homojen çekim (ve isteğe bağlı otomatik tamamlama) işlemini uygular,
    /// bileşim snapshot'lı `ErlenMediaEvent` ve gerekirse tahmini seyrelme
    /// `ErlenPopulationRecord` kaydını ekleyerek yeni `ErlenFlask` döner.
    public static func uygulaHomojenCekim(
        flask: ErlenFlask,
        withdrawMl: Double,
        purpose: String = "",
        autoReplenish: Bool = false,
        replenishMediaName: String? = nil,
        replenishColorHex: String? = nil,
        replenishInventoryId: String? = nil,
        addEstimatedPopulation: Bool = true,
        elapsedHours: Double? = nil,
        note: String = "",
        nowMillis: Int64 = suAnMillis()
    ) -> ErlenIslemSonucu {
        let onizleme = onizleHomojenCekim(
            flask: flask,
            withdrawMl: withdrawMl,
            autoReplenish: autoReplenish,
            replenishMediaName: replenishMediaName,
            replenishColorHex: replenishColorHex,
            replenishInventoryId: replenishInventoryId
        )
        guard onizleme.gecerli else {
            return ErlenIslemSonucu(
                basarili: false,
                hataMesaji: onizleme.hataMesaji,
                guncelErlen: flask
            )
        }

        let saat = max(elapsedHours ?? gecenSaatHesapla(flask: flask, nowMillis: nowMillis), 0.0)
        let temizAmac = purpose.trimmingCharacters(in: .whitespacesAndNewlines)
        let temizNot = note.trimmingCharacters(in: .whitespacesAndNewlines)
        let varsayilanAd = flask.components.max(by: { $0.volumeMl < $1.volumeMl })?.mediaName ?? "LB Broth"
        let eklenenAd: String? = autoReplenish
            ? (nonEmptyTrimmed(replenishMediaName) ?? varsayilanAd)
            : nil
        let eklenenEnvId: String? = autoReplenish
            ? nonEmptyTrimmed(replenishInventoryId)
            : nil

        let olay = ErlenMediaEvent(
            id: UUID().uuidString,
            timestamp: nowMillis,
            elapsedHours: yuvarla(saat, basamak: 4),
            eventType: autoReplenish ? .autoReplenish : .withdraw,
            volumeBeforeMl: onizleme.hacimOnceMl,
            deltaWithdrawMl: onizleme.cekilenMl,
            deltaAddMl: onizleme.eklenenMl,
            volumeAfterMl: onizleme.hacimSonraMl,
            addedMediaName: eklenenAd,
            addedInventoryId: eklenenEnvId,
            purpose: temizAmac,
            dilutionRatio: onizleme.seyrelmeOrani,
            note: temizNot,
            compositionSnapshot: onizleme.yeniSnapshot
        )

        let sonPop = sonPopulasyonKaydi(flask: flask)
        let tahminiPop: ErlenPopulationRecord?
        if addEstimatedPopulation,
           let sonPop,
           autoReplenish || onizleme.seyrelmeOrani < 1.0 - eps {
            tahminiPop = tahminiSeyrelmeKaydiUret(
                sonKayit: sonPop,
                dilutionRatio: onizleme.seyrelmeOrani,
                elapsedHours: saat,
                timestamp: nowMillis,
                linkedMediaEventId: olay.id,
                odToCfuFactor: flask.odToCfuFactor
            )
        } else {
            tahminiPop = nil
        }

        var guncelErlen = flask
        guncelErlen.components = onizleme.yeniBilesenler
        guncelErlen.mediaHistory.append(olay)
        if let tahminiPop {
            guncelErlen.populationHistory.append(tahminiPop)
        }

        let amacParcasi = temizAmac.isEmpty ? "" : " (\(temizAmac))"
        let tamamlamaParcasi: String
        if autoReplenish, let eklenenAd {
            tamamlamaParcasi = " ve \(formatSayi(onizleme.eklenenMl)) mL \(eklenenAd) ile tamamlandı (seyrelme ×\(formatSayi(onizleme.seyrelmeOrani, maxOndalik: 3)))"
        } else {
            tamamlamaParcasi = " (kalan: \(formatSayi(onizleme.hacimSonraMl)) mL)"
        }
        let adimMetni = "Erlen \(flask.code): \(formatSayi(onizleme.cekilenMl)) mL çekildi\(amacParcasi)\(tamamlamaParcasi)."

        return ErlenIslemSonucu(
            basarili: true,
            guncelErlen: guncelErlen,
            olay: olay,
            tahminiPopulasyon: tahminiPop,
            adimMetni: adimMetni
        )
    }

    /// Erlene doğrudan belirtilen miktarda besiyeri ekler.
    public static func ekleBesiyeri(
        flask: ErlenFlask,
        mediaName: String,
        colorHex: String? = nil,
        inventoryId: String? = nil,
        amountMl: Double,
        addEstimatedPopulation: Bool = true,
        elapsedHours: Double? = nil,
        note: String = "",
        nowMillis: Int64 = suAnMillis()
    ) -> ErlenIslemSonucu {
        besiyeriEkleVeyaHedefeTamamla(
            flask: flask,
            mediaName: mediaName,
            colorHex: colorHex,
            inventoryId: inventoryId,
            amountOrTargetMl: amountMl,
            isTopUp: false,
            addEstimatedPopulation: addEstimatedPopulation,
            elapsedHours: elapsedHours,
            note: note,
            nowMillis: nowMillis
        )
    }

    /// Erleni belirtilen hedef hacme (top-up) tamamlar.
    public static func tamamlaHedefHacim(
        flask: ErlenFlask,
        mediaName: String,
        colorHex: String? = nil,
        inventoryId: String? = nil,
        targetMl: Double,
        addEstimatedPopulation: Bool = true,
        elapsedHours: Double? = nil,
        note: String = "",
        nowMillis: Int64 = suAnMillis()
    ) -> ErlenIslemSonucu {
        besiyeriEkleVeyaHedefeTamamla(
            flask: flask,
            mediaName: mediaName,
            colorHex: colorHex,
            inventoryId: inventoryId,
            amountOrTargetMl: targetMl,
            isTopUp: true,
            addEstimatedPopulation: addEstimatedPopulation,
            elapsedHours: elapsedHours,
            note: note,
            nowMillis: nowMillis
        )
    }

    /// Erlene doğrudan besiyeri ekler (`isTopUp = false`) veya hedef hacme tamamlar (`isTopUp = true`).
    public static func besiyeriEkleVeyaHedefeTamamla(
        flask: ErlenFlask,
        mediaName: String,
        colorHex: String? = nil,
        inventoryId: String? = nil,
        amountOrTargetMl: Double,
        isTopUp: Bool = false,
        addEstimatedPopulation: Bool = true,
        elapsedHours: Double? = nil,
        note: String = "",
        nowMillis: Int64 = suAnMillis()
    ) -> ErlenIslemSonucu {
        let temizAd = mediaName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !temizAd.isEmpty else {
            return ErlenIslemSonucu(
                basarili: false,
                hataMesaji: "Besiyeri adı boş olamaz.",
                guncelErlen: flask
            )
        }
        guard amountOrTargetMl.isFinite, amountOrTargetMl > 0.0 else {
            return ErlenIslemSonucu(
                basarili: false,
                hataMesaji: "Hacim sıfırdan büyük olmalıdır.",
                guncelErlen: flask
            )
        }

        let v0 = toplamHacimMl(flask: flask)
        let kapasite = flask.capacityMl
        let eklenecekMl: Double

        if isTopUp {
            guard amountOrTargetMl <= kapasite + eps else {
                return ErlenIslemSonucu(
                    basarili: false,
                    hataMesaji: "Hedef hacim (\(formatSayi(amountOrTargetMl)) mL) erlen kapasitesini (\(formatSayi(kapasite)) mL) aşıyor.",
                    guncelErlen: flask
                )
            }
            eklenecekMl = amountOrTargetMl - v0
            guard eklenecekMl > eps else {
                return ErlenIslemSonucu(
                    basarili: false,
                    hataMesaji: "Mevcut hacim (\(formatSayi(v0)) mL) hedef hacme (\(formatSayi(amountOrTargetMl)) mL) zaten eşit veya üzerinde.",
                    guncelErlen: flask
                )
            }
        } else {
            eklenecekMl = amountOrTargetMl
            guard v0 + eklenecekMl <= kapasite + eps else {
                return ErlenIslemSonucu(
                    basarili: false,
                    hataMesaji: "Toplam hacim (\(formatSayi(v0 + eklenecekMl)) mL) erlen kapasitesini (\(formatSayi(kapasite)) mL) aşıyor.",
                    guncelErlen: flask
                )
            }
        }

        let temizEnvId = nonEmptyTrimmed(inventoryId)
        let renk = nonEmptyTrimmed(colorHex) ?? renkHexBul(mediaName: temizAd)
        var yeniListe = flask.components.filter { $0.volumeMl.isFinite && $0.volumeMl > eps }
        bilesenEkleVeyaBirles(
            liste: &yeniListe,
            mediaName: temizAd,
            addMl: eklenecekMl,
            colorHex: renk,
            inventoryId: temizEnvId
        )

        let vFinal = yeniListe.reduce(0.0) { $0 + $1.volumeMl }
        let seyrelmeOrani = (v0 > eps && vFinal > eps) ? clamp(v0 / vFinal, min: 0.0, max: 1.0) : 1.0
        let saat = max(elapsedHours ?? gecenSaatHesapla(flask: flask, nowMillis: nowMillis), 0.0)
        let snapshot = bilesimSnapshotOlustur(components: yeniListe)

        let olay = ErlenMediaEvent(
            id: UUID().uuidString,
            timestamp: nowMillis,
            elapsedHours: yuvarla(saat, basamak: 4),
            eventType: isTopUp ? .topUp : .addMedia,
            volumeBeforeMl: yuvarla(v0, basamak: 4),
            deltaWithdrawMl: 0.0,
            deltaAddMl: yuvarla(eklenecekMl, basamak: 4),
            volumeAfterMl: yuvarla(vFinal, basamak: 4),
            addedMediaName: temizAd,
            addedInventoryId: temizEnvId,
            purpose: isTopUp ? "Hedef hacme tamamlama" : "Besiyeri ekleme",
            dilutionRatio: yuvarla(seyrelmeOrani, basamak: 6),
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            compositionSnapshot: snapshot
        )

        let sonPop = sonPopulasyonKaydi(flask: flask)
        let tahminiPop: ErlenPopulationRecord?
        if addEstimatedPopulation, let sonPop, v0 > eps, seyrelmeOrani < 1.0 - eps {
            tahminiPop = tahminiSeyrelmeKaydiUret(
                sonKayit: sonPop,
                dilutionRatio: seyrelmeOrani,
                elapsedHours: saat,
                timestamp: nowMillis,
                linkedMediaEventId: olay.id,
                odToCfuFactor: flask.odToCfuFactor
            )
        } else {
            tahminiPop = nil
        }

        var guncelErlen = flask
        guncelErlen.components = yeniListe
        guncelErlen.mediaHistory.append(olay)
        if let tahminiPop {
            guncelErlen.populationHistory.append(tahminiPop)
        }

        let adimMetni: String
        if isTopUp {
            adimMetni = "Erlen \(flask.code): \(formatSayi(eklenecekMl)) mL \(temizAd) ile \(formatSayi(vFinal)) mL hedef hacme tamamlandı."
        } else {
            adimMetni = "Erlen \(flask.code): \(formatSayi(eklenecekMl)) mL \(temizAd) eklendi (toplam: \(formatSayi(vFinal)) mL)."
        }

        return ErlenIslemSonucu(
            basarili: true,
            guncelErlen: guncelErlen,
            olay: olay,
            tahminiPopulasyon: tahminiPop,
            adimMetni: adimMetni
        )
    }

    /// Farklı popülasyon ölçüm formatlarını ortak `CFU/mL` ölçeğine normalize eder.
    ///
    /// - `od600`: `rawValue * odToCfuFactor` (varsayılan 8×10⁸ CFU/mL per OD600)
    /// - `cfuMl`, `cellsMl`: `mantissa * 10^exponent` (verildiyse) ya da `rawValue`
    /// - `log10Cfu`: `10^rawValue`
    /// - `mcfarland`: `rawValue * 3.0e8` (0.5 McF ≈ 1.5×10⁸ CFU/mL)
    /// - `dcwGl`: `rawValue * 3.0 * odToCfuFactor` (1 g/L DCW ≈ 3.0 OD600)
    public static func populasyonCfuMlNormalize(
        format: PopulationFormat,
        rawValue: Double,
        mantissa: Double? = nil,
        exponent: Int? = nil,
        odToCfuFactor: Double = 8e8
    ) -> Double {
        let safeFactor = (odToCfuFactor.isFinite && odToCfuFactor > 0.0) ? odToCfuFactor : 8e8
        let sonuc: Double
        switch format {
        case .od600:
            sonuc = (!rawValue.isFinite || rawValue <= 0.0) ? 0.0 : rawValue * safeFactor
        case .cfuMl, .cellsMl:
            if let mantissa, let exponent, mantissa.isFinite {
                sonuc = mantissa <= 0.0 ? 0.0 : mantissa * pow(10.0, Double(exponent))
            } else {
                sonuc = (!rawValue.isFinite || rawValue <= 0.0) ? 0.0 : rawValue
            }
        case .log10Cfu:
            sonuc = rawValue.isFinite ? pow(10.0, clamp(rawValue, min: -30.0, max: 30.0)) : 0.0
        case .mcfarland:
            sonuc = (!rawValue.isFinite || rawValue <= 0.0) ? 0.0 : rawValue * mcfarlandToCfu
        case .dcwGl:
            sonuc = (!rawValue.isFinite || rawValue <= 0.0) ? 0.0 : rawValue * dcwToOd600 * safeFactor
        }
        return (sonuc.isFinite && sonuc >= 0.0) ? sonuc : 0.0
    }

    /// Pozitif sayıyı `(mantissa, exponent)` bilimsel gösterim çiftine ayırır (`1.0 <= m < 10.0`).
    public static func bilimselAyristir(_ value: Double) -> (mantissa: Double, exponent: Int) {
        guard value.isFinite, value > 0.0 else { return (0.0, 0) }
        let exp = Int(floor(log10(value)))
        let mant = value / pow(10.0, Double(exp))
        return (yuvarla(mant, basamak: 3), exp)
    }

    /// Popülasyon kaydını okunabilir bilimsel / Türkçe biçimde metne çevirir.
    public static func formatPopDegeri(_ record: ErlenPopulationRecord) -> String {
        switch record.format {
        case .od600:
            return "\(formatSayi(record.rawValue, maxOndalik: 3)) OD₆₀₀"
        case .cfuMl:
            return "\(formatBilimsel(rawValue: record.rawValue, mantissa: record.mantissa, exponent: record.exponent)) CFU/mL"
        case .cellsMl:
            return "\(formatBilimsel(rawValue: record.rawValue, mantissa: record.mantissa, exponent: record.exponent)) hücre/mL"
        case .log10Cfu:
            return "\(formatSayi(record.rawValue, maxOndalik: 2)) log₁₀ CFU/mL"
        case .mcfarland:
            return "\(formatSayi(record.rawValue, maxOndalik: 2)) McF"
        case .dcwGl:
            return "\(formatSayi(record.rawValue, maxOndalik: 2)) g/L"
        }
    }

    /// Popülasyon geçmişinden spesifik büyüme hızı (`μ`, sa⁻¹), katlanma süresi (`td`, dk),
    /// son `CFU/mL` ve son `OD600` değerlerini hesaplar.
    ///
    /// Kinetik hesapta öncelikle gerçek ölçümler (`!isEstimated`) kullanılır; yeterli gerçek
    /// ölçüm yoksa pozitif tüm kayıtlar değerlendirilir.
    public static func hesaplaBuyumeKinetigi(
        records: [ErlenPopulationRecord],
        odToCfuFactor: Double = 8e8
    ) -> BuyumeKinetigi {
        guard !records.isEmpty else { return BuyumeKinetigi() }

        let sirali = records.sorted { lhs, rhs in
            if lhs.elapsedHours != rhs.elapsedHours {
                return lhs.elapsedHours < rhs.elapsedHours
            }
            return lhs.timestamp < rhs.timestamp
        }
        guard let son = sirali.last else { return BuyumeKinetigi() }

        let safeFactor = (odToCfuFactor.isFinite && odToCfuFactor > 0.0) ? odToCfuFactor : 8e8
        let sonCfu: Double? = (son.normalizedCfuMl.isFinite && son.normalizedCfuMl >= 0.0)
            ? son.normalizedCfuMl
            : nil
        let sonOd: Double?
        if son.format == .od600 && son.rawValue.isFinite {
            sonOd = son.rawValue
        } else if let sonCfu {
            sonOd = sonCfu / safeFactor
        } else {
            sonOd = nil
        }

        let gercekPozitif = sirali.filter {
            !$0.isEstimated && $0.normalizedCfuMl > 0.0 && $0.normalizedCfuMl.isFinite
        }
        let kaynak = gercekPozitif.count >= 2
            ? gercekPozitif
            : sirali.filter { $0.normalizedCfuMl > 0.0 && $0.normalizedCfuMl.isFinite }

        var muSaat: Double? = nil
        var katlanmaDk: Double? = nil
        if kaynak.count >= 2 {
            let sonNokta = kaynak[kaynak.count - 1]
            let oncekiNokta = kaynak.dropLast().last { (sonNokta.elapsedHours - $0.elapsedHours) > eps }
            if let oncekiNokta {
                let dt = sonNokta.elapsedHours - oncekiNokta.elapsedHours
                let mu = log(sonNokta.normalizedCfuMl / oncekiNokta.normalizedCfuMl) / dt
                if mu.isFinite {
                    muSaat = yuvarla(mu, basamak: 4)
                    if mu > eps {
                        katlanmaDk = yuvarla((log(2.0) / mu) * 60.0, basamak: 2)
                    }
                }
            }
        }

        return BuyumeKinetigi(
            muSaat: muSaat,
            katlanmaDakika: katlanmaDk,
            sonCfuMl: sonCfu,
            sonOd600: sonOd.map { yuvarla($0, basamak: 4) },
            olcumSayisi: records.count
        )
    }

    /// Mevcut erlen listesindeki en büyük `E<n>` kodunu bularak bir sonraki kodu üretir (`E1`, `E2`…).
    public static func sonrakiErlenKodu(erlens: [ErlenFlask]) -> String {
        let maxNo = erlens.compactMap { flask -> Int? in
            let code = flask.code.trimmingCharacters(in: .whitespacesAndNewlines)
            guard let first = code.first, first == "E" || first == "e" else { return nil }
            let digits = code.dropFirst()
            guard !digits.isEmpty, digits.allSatisfy({ $0 >= "0" && $0 <= "9" }) else { return nil }
            return Int(digits)
        }.max() ?? 0
        return "E\(maxNo + 1)"
    }

    /// Varsayılan yeni `ErlenFlask` ve başlangıç dolum olayını (`INITIAL_FILL`) oluşturur.
    public static func varsayilanErlenOlustur(
        kod: String = "E1",
        kapasiteMl: Double = 500.0,
        baslangicHacimMl: Double = 100.0,
        baslangicBesiyeri: String = "LB Broth",
        renkHex: String? = nil,
        envanterId: String? = nil,
        etiket: String = "",
        sicaklikC: Double = 37.0,
        rpm: Int = 180,
        organizma: String = "",
        hedefCalismaHacmiMl: Double? = nil,
        nowMillis: Int64 = suAnMillis()
    ) -> ErlenFlask {
        let safeCap = (kapasiteMl.isFinite && kapasiteMl > 0.0) ? kapasiteMl : 500.0
        let safeVol = baslangicHacimMl.isFinite ? clamp(baslangicHacimMl, min: 0.0, max: safeCap) : 0.0
        let rawBesiyeri = baslangicBesiyeri.trimmingCharacters(in: .whitespacesAndNewlines)
        let temizBesiyeri = rawBesiyeri.isEmpty ? "LB Broth" : rawBesiyeri
        let temizEnvId = nonEmptyTrimmed(envanterId)
        let secilenRenk = nonEmptyTrimmed(renkHex) ?? renkHexBul(mediaName: temizBesiyeri)
        var bilesenler: [ErlenMediaComponent] = []
        var gecmis: [ErlenMediaEvent] = []

        if safeVol > eps {
            let bilesen = ErlenMediaComponent(
                id: UUID().uuidString,
                mediaName: temizBesiyeri,
                inventoryId: temizEnvId,
                volumeMl: yuvarla(safeVol, basamak: 4),
                colorHex: secilenRenk,
                category: kategoriBelirle(mediaName: temizBesiyeri, inventoryId: temizEnvId)
            )
            bilesenler.append(bilesen)
            let snapshot = bilesimSnapshotOlustur(components: bilesenler)
            gecmis.append(
                ErlenMediaEvent(
                    id: UUID().uuidString,
                    timestamp: nowMillis,
                    elapsedHours: 0.0,
                    eventType: .initialFill,
                    volumeBeforeMl: 0.0,
                    deltaWithdrawMl: 0.0,
                    deltaAddMl: yuvarla(safeVol, basamak: 4),
                    volumeAfterMl: yuvarla(safeVol, basamak: 4),
                    addedMediaName: temizBesiyeri,
                    addedInventoryId: temizEnvId,
                    purpose: "Başlangıç dolumu",
                    dilutionRatio: 1.0,
                    note: "",
                    compositionSnapshot: snapshot
                )
            )
        }

        let trimmedKod = kod.trimmingCharacters(in: .whitespacesAndNewlines)
        let hedefHacim: Double?
        if let h = hedefCalismaHacmiMl, h.isFinite, h > 0.0 {
            hedefHacim = min(h, safeCap)
        } else {
            hedefHacim = safeVol > eps ? safeVol : nil
        }

        return ErlenFlask(
            id: UUID().uuidString,
            code: trimmedKod.isEmpty ? "E1" : trimmedKod,
            label: etiket.trimmingCharacters(in: .whitespacesAndNewlines),
            capacityMl: safeCap,
            targetWorkingVolumeMl: hedefHacim,
            temperatureC: sicaklikC.isFinite ? sicaklikC : 37.0,
            shakingRpm: max(rpm, 0),
            organismName: organizma.trimmingCharacters(in: .whitespacesAndNewlines),
            status: .incubating,
            odToCfuFactor: 8e8,
            incubationStartMillis: nowMillis,
            components: bilesenler,
            mediaHistory: gecmis,
            populationHistory: []
        )
    }

    /// İnkübasyon başlangıcına göre geçen saati hesaplar.
    public static func gecenSaatHesapla(flask: ErlenFlask, nowMillis: Int64 = suAnMillis()) -> Double {
        if let baslangic = flask.incubationStartMillis, baslangic > 0 {
            return Double(max(nowMillis - baslangic, 0)) / 3_600_000.0
        }
        let maxOlay = flask.mediaHistory.map(\.elapsedHours).max() ?? 0.0
        let maxPop = flask.populationHistory.map(\.elapsedHours).max() ?? 0.0
        return max(max(maxOlay, maxPop), 0.0)
    }

    // MARK: - Dahili Yardımcılar

    private static func bilesenEkleVeyaBirles(
        liste: inout [ErlenMediaComponent],
        mediaName: String,
        addMl: Double,
        colorHex: String,
        inventoryId: String?
    ) {
        let trimmedTargetName = mediaName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let hasInv = (inventoryId?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)

        let eslesenIdx = liste.firstIndex { c in
            let cHasInv = (c.inventoryId?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            if hasInv && cHasInv, let targetInv = inventoryId, let existingInv = c.inventoryId {
                return existingInv.caseInsensitiveCompare(targetInv) == .orderedSame
            }
            let sameName = c.mediaName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == trimmedTargetName
            return sameName && (!hasInv || !cHasInv)
        }

        if let idx = eslesenIdx {
            liste[idx].volumeMl = yuvarla(liste[idx].volumeMl + addMl, basamak: 4)
            if liste[idx].inventoryId == nil {
                liste[idx].inventoryId = inventoryId
            }
        } else {
            liste.append(
                ErlenMediaComponent(
                    id: UUID().uuidString,
                    mediaName: mediaName,
                    inventoryId: inventoryId,
                    volumeMl: yuvarla(addMl, basamak: 4),
                    colorHex: colorHex,
                    category: kategoriBelirle(mediaName: mediaName, inventoryId: inventoryId)
                )
            )
        }
    }

    private static func sonPopulasyonKaydi(flask: ErlenFlask) -> ErlenPopulationRecord? {
        flask.populationHistory.max { lhs, rhs in
            if lhs.elapsedHours != rhs.elapsedHours {
                return lhs.elapsedHours < rhs.elapsedHours
            }
            return lhs.timestamp < rhs.timestamp
        }
    }

    private static func tahminiSeyrelmeKaydiUret(
        sonKayit: ErlenPopulationRecord,
        dilutionRatio: Double,
        elapsedHours: Double,
        timestamp: Int64,
        linkedMediaEventId: String,
        odToCfuFactor: Double
    ) -> ErlenPopulationRecord {
        let yeniCfu = max(sonKayit.normalizedCfuMl * dilutionRatio, 0.0)
        let yeniRaw: Double
        let yeniMantissa: Double?
        let yeniExponent: Int?

        switch sonKayit.format {
        case .cfuMl, .cellsMl:
            let taban: Double
            if let m = sonKayit.mantissa, let e = sonKayit.exponent {
                taban = m * pow(10.0, Double(e))
            } else {
                taban = sonKayit.rawValue
            }
            yeniRaw = max(taban * dilutionRatio, 0.0)
            if yeniRaw > 0.0 {
                let pair = bilimselAyristir(yeniRaw)
                yeniMantissa = pair.mantissa
                yeniExponent = pair.exponent
            } else {
                yeniMantissa = 0.0
                yeniExponent = 0
            }
        case .log10Cfu:
            yeniRaw = yeniCfu > 0.0 ? yuvarla(log10(yeniCfu), basamak: 4) : 0.0
            yeniMantissa = nil
            yeniExponent = nil
        default:
            yeniRaw = yuvarla(max(sonKayit.rawValue * dilutionRatio, 0.0), basamak: 4)
            yeniMantissa = nil
            yeniExponent = nil
        }

        let normalized: Double
        if yeniCfu > 0.0 {
            normalized = yeniCfu
        } else {
            normalized = populasyonCfuMlNormalize(
                format: sonKayit.format,
                rawValue: yeniRaw,
                mantissa: yeniMantissa,
                exponent: yeniExponent,
                odToCfuFactor: odToCfuFactor
            )
        }

        return ErlenPopulationRecord(
            id: UUID().uuidString,
            timestamp: timestamp,
            elapsedHours: yuvarla(elapsedHours, basamak: 4),
            format: sonKayit.format,
            rawValue: yeniRaw,
            mantissa: yeniMantissa,
            exponent: yeniExponent,
            normalizedCfuMl: normalized,
            isEstimated: true,
            isEdited: false,
            linkedMediaEventId: linkedMediaEventId,
            note: "Tahmini seyrelme (×\(formatSayi(dilutionRatio, maxOndalik: 3)))"
        )
    }

    private static func yuvarla(_ deger: Double, basamak: Int) -> Double {
        guard deger.isFinite else { return 0.0 }
        let carpan = pow(10.0, Double(basamak))
        return round(deger * carpan) / carpan
    }

    private static func formatSayi(_ deger: Double, maxOndalik: Int = 2) -> String {
        guard deger.isFinite else { return "0" }
        var formatli = String(
            format: "%.\(maxOndalik)f",
            locale: Locale(identifier: "en_US_POSIX"),
            deger
        )
        if formatli.contains(".") {
            while formatli.hasSuffix("0") {
                formatli.removeLast()
            }
            if formatli.hasSuffix(".") {
                formatli.removeLast()
            }
        }
        return formatli
    }

    private static func formatBilimsel(rawValue: Double, mantissa: Double?, exponent: Int?) -> String {
        let pair: (mantissa: Double, exponent: Int)
        if let m = mantissa, let e = exponent, m.isFinite {
            pair = (m, e)
        } else {
            pair = bilimselAyristir(rawValue)
        }
        if pair.mantissa <= 0.0 { return "0" }
        return "\(formatSayi(pair.mantissa, maxOndalik: 2)) × 10\(ustSimge(pair.exponent))"
    }

    private static func ustSimge(_ sayi: Int) -> String {
        String(sayi).map { ch -> String in
            switch ch {
            case "-": return "⁻"
            case "0": return "⁰"
            case "1": return "¹"
            case "2": return "²"
            case "3": return "³"
            case "4": return "⁴"
            case "5": return "⁵"
            case "6": return "⁶"
            case "7": return "⁷"
            case "8": return "⁸"
            case "9": return "⁹"
            default: return String(ch)
            }
        }.joined()
    }

    private static func nonEmptyTrimmed(_ value: String?) -> String? {
        guard let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        return trimmed
    }

    private static func clamp(_ value: Double, min minValue: Double, max maxValue: Double) -> Double {
        Swift.min(Swift.max(value, minValue), maxValue)
    }

    private static func clampInt(_ value: Int, min minValue: Int, max maxValue: Int) -> Int {
        Swift.min(Swift.max(value, minValue), maxValue)
    }
}
