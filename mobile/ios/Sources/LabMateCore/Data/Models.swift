import Foundation

// MARK: - Device Helper

public enum LabMateDevice {
    public static let defaultModelName = "iOS"
}

// MARK: - Project

public struct Project: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public var ad: String
    public let baslangic: String
    public var dosyalar: [ProjectFile]
    public var todoList: [TodoItem]
    public var labNotebook: [NotebookEntry]
    public var procedures: [Procedure]
    public var logs: [String]
    public var syncEnabled: Bool
    public var driveId: String?
    public var ortaklar: [String]
    public var isEncrypted: Bool
    public var samples: [SampleMaster]
    public var inventory: [InventoryItem]
    public var ownerEmail: String?
    public var experiments: [Experiment]
    public var envanterMigrated: Bool
    public var updatedAt: String?
    public var atanabilirKisiler: [String]
    public var sharedDriveFolderId: String?

    /// Set when the on-disk file could not be decrypted or parsed; never persisted to JSON.
    public var loadError: String?
    /// Original filename on disk, for diagnostics when `loadError` is set; never persisted to JSON.
    public var sourceFileName: String?

    public var isReadable: Bool { loadError == nil }

    public init(
        id: String = UUID().uuidString,
        ad: String = "",
        baslangic: String = LabDefteriTarih.simdiDakika(),
        dosyalar: [ProjectFile] = [],
        todoList: [TodoItem] = [],
        labNotebook: [NotebookEntry] = [],
        procedures: [Procedure] = [],
        logs: [String] = [],
        syncEnabled: Bool = false,
        driveId: String? = nil,
        ortaklar: [String] = [],
        isEncrypted: Bool = false,
        samples: [SampleMaster] = [],
        inventory: [InventoryItem] = [],
        ownerEmail: String? = nil,
        experiments: [Experiment] = [],
        envanterMigrated: Bool = false,
        updatedAt: String? = nil,
        atanabilirKisiler: [String] = [],
        sharedDriveFolderId: String? = nil,
        loadError: String? = nil,
        sourceFileName: String? = nil
    ) {
        self.id = id
        self.ad = ad
        self.baslangic = baslangic
        self.dosyalar = dosyalar
        self.todoList = todoList
        self.labNotebook = labNotebook
        self.procedures = procedures
        self.logs = logs
        self.syncEnabled = syncEnabled
        self.driveId = driveId
        self.ortaklar = ortaklar
        self.isEncrypted = isEncrypted
        self.samples = samples
        self.inventory = inventory
        self.ownerEmail = ownerEmail
        self.experiments = experiments
        self.envanterMigrated = envanterMigrated
        self.updatedAt = updatedAt
        self.atanabilirKisiler = atanabilirKisiler
        self.sharedDriveFolderId = sharedDriveFolderId
        self.loadError = loadError
        self.sourceFileName = sourceFileName
    }

    public func setExtra(key: String, value: JSONValue) {
        JsonExtras.put(JsonExtras.PROJECT, id, key, value)
    }

    public func getExtra() -> [String: JSONValue] {
        JsonExtras.snapshot(JsonExtras.PROJECT, id)
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case ad
        case baslangic
        case dosyalar
        case todoList = "todo_list"
        case labNotebook = "lab_defteri"
        case labNotebookLegacy = "lab_notebook"
        case procedures = "prosedur_listesi"
        case proceduresLegacy = "procedures"
        case logs
        case syncEnabled = "sync_enabled"
        case driveId = "drive_id"
        case ortaklar
        case isEncrypted = "is_encrypted"
        case samples = "ornekler"
        case samplesLegacy = "samples"
        case inventory
        case ownerEmail = "owner_email"
        case experiments = "deneyler"
        case experimentsLegacy = "experiments"
        case envanterMigrated = "envanter_migrated"
        case updatedAt = "updated_at"
        case atanabilirKisiler = "atanabilir_kisiler"
        case sharedDriveFolderId = "shared_drive_folder_id"
    }

    public static var knownJSONKeys: Set<String> {
        Set(CodingKeys.allCases.map(\.rawValue))
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let decodedId = try c.decodeIfPresent(String.self, forKey: .id)
        self.id = (decodedId?.isEmpty == false) ? decodedId! : UUID().uuidString
        self.ad = try c.decodeIfPresent(String.self, forKey: .ad) ?? ""
        self.baslangic = try c.decodeIfPresent(String.self, forKey: .baslangic) ?? LabDefteriTarih.simdiDakika()
        self.dosyalar = try c.decodeIfPresent([ProjectFile].self, forKey: .dosyalar) ?? []
        self.todoList = try c.decodeIfPresent([TodoItem].self, forKey: .todoList) ?? []
        self.labNotebook = try c.decodeIfPresent([NotebookEntry].self, forKey: .labNotebook)
            ?? c.decodeIfPresent([NotebookEntry].self, forKey: .labNotebookLegacy)
            ?? []
        self.procedures = try c.decodeIfPresent([Procedure].self, forKey: .procedures)
            ?? c.decodeIfPresent([Procedure].self, forKey: .proceduresLegacy)
            ?? []
        self.logs = try c.decodeIfPresent([String].self, forKey: .logs) ?? []
        self.syncEnabled = try c.decodeIfPresent(Bool.self, forKey: .syncEnabled) ?? false
        self.driveId = try c.decodeIfPresent(String.self, forKey: .driveId)
        self.ortaklar = try c.decodeIfPresent([String].self, forKey: .ortaklar) ?? []
        self.isEncrypted = try c.decodeIfPresent(Bool.self, forKey: .isEncrypted) ?? false
        self.samples = try c.decodeIfPresent([SampleMaster].self, forKey: .samples)
            ?? c.decodeIfPresent([SampleMaster].self, forKey: .samplesLegacy)
            ?? []
        self.inventory = try c.decodeIfPresent([InventoryItem].self, forKey: .inventory) ?? []
        self.ownerEmail = try c.decodeIfPresent(String.self, forKey: .ownerEmail)
        self.experiments = try c.decodeIfPresent([Experiment].self, forKey: .experiments)
            ?? c.decodeIfPresent([Experiment].self, forKey: .experimentsLegacy)
            ?? []
        self.envanterMigrated = try c.decodeIfPresent(Bool.self, forKey: .envanterMigrated) ?? false
        self.updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        self.atanabilirKisiler = try c.decodeIfPresent([String].self, forKey: .atanabilirKisiler) ?? []
        self.sharedDriveFolderId = try c.decodeIfPresent(String.self, forKey: .sharedDriveFolderId)
        self.loadError = nil
        self.sourceFileName = nil
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(ad, forKey: .ad)
        try c.encode(baslangic, forKey: .baslangic)
        try c.encode(dosyalar, forKey: .dosyalar)
        try c.encode(todoList, forKey: .todoList)
        try c.encode(labNotebook, forKey: .labNotebook)
        try c.encode(procedures, forKey: .procedures)
        try c.encode(logs, forKey: .logs)
        try c.encode(syncEnabled, forKey: .syncEnabled)
        try c.encodeIfPresent(driveId, forKey: .driveId)
        try c.encode(ortaklar, forKey: .ortaklar)
        try c.encode(isEncrypted, forKey: .isEncrypted)
        try c.encode(samples, forKey: .samples)
        try c.encode(inventory, forKey: .inventory)
        try c.encodeIfPresent(ownerEmail, forKey: .ownerEmail)
        try c.encode(experiments, forKey: .experiments)
        try c.encode(envanterMigrated, forKey: .envanterMigrated)
        try c.encodeIfPresent(updatedAt, forKey: .updatedAt)
        try c.encode(atanabilirKisiler, forKey: .atanabilirKisiler)
        try c.encodeIfPresent(sharedDriveFolderId, forKey: .sharedDriveFolderId)
    }

    /// Android `Project.normalize()` 1:1 portu.
    public mutating func normalize() {
        // TodoList normalization
        for i in todoList.indices {
            if todoList[i].id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                todoList[i].id = UUID().uuidString
            }
            if todoList[i].taskStatus.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                todoList[i].taskStatus = todoList[i].done ? "DONE" : "PLANNED"
            } else if todoList[i].done && todoList[i].taskStatus == "PLANNED" {
                todoList[i].taskStatus = "DONE"
            } else if todoList[i].taskStatus == "DONE" {
                todoList[i].done = true
            }
            if var pr = todoList[i].postponeRequest {
                if pr.id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    pr.id = UUID().uuidString
                }
                if pr.status.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    pr.status = "PENDING"
                }
                todoList[i].postponeRequest = pr
            }
            if !todoList[i].assignedTo.isEmpty {
                todoList[i].assignee = todoList[i].assignedTo.joined(separator: ", ")
            } else {
                let trimmedAssignee = todoList[i].assignee.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmedAssignee.isEmpty && trimmedAssignee != DesktopBridge.ATAMA_VARSAYILAN {
                    todoList[i].assignedTo = trimmedAssignee
                        .split(separator: ",")
                        .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                        .filter { !$0.isEmpty }
                }
            }
        }

        // LabNotebook normalization + chronological sort
        for i in labNotebook.indices {
            if labNotebook[i].id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                labNotebook[i].id = UUID().uuidString
            }
            let tsTrimmed = labNotebook[i].timestamp.trimmingCharacters(in: .whitespacesAndNewlines)
            let hamTarih: String
            if !tsTrimmed.isEmpty {
                hamTarih = tsTrimmed
            } else {
                hamTarih = JsonExtras.snapshot(JsonExtras.NOTE, labNotebook[i].id)["tarih"]?
                    .stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            }
            labNotebook[i].timestamp = LabDefteriTarih.normalize(hamTarih)
            labNotebook[i].protocol = labNotebook[i].protocol.map { $0.normalized() }
        }
        labNotebook.sort { lhs, rhs in
            let l = LabDefteriTarih.epochMillis(lhs.timestamp) ?? Int64.min
            let r = LabDefteriTarih.epochMillis(rhs.timestamp) ?? Int64.min
            return l < r
        }

        // Procedures normalization + duplicate id resolution
        var gorulenIdler = Set<String>()
        for i in procedures.indices {
            procedures[i].protocolSteps = procedures[i].protocolSteps.map { $0.normalized() }
            let trimmedId = procedures[i].id.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmedId.isEmpty || !gorulenIdler.insert(trimmedId).inserted {
                let newId = UUID().uuidString
                procedures[i].id = newId
                gorulenIdler.insert(newId)
            }
        }

        // Samples normalization
        for i in samples.indices {
            if samples[i].sampleCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                samples[i].sampleCode = OrnekKodUretici.uret()
            }
        }

        // Experiments normalization
        for i in experiments.indices {
            if experiments[i].id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                experiments[i].id = UUID().uuidString
            }
            for si in experiments[i].sapmalar.indices {
                if experiments[i].sapmalar[si].id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    experiments[i].sapmalar[si].id = UUID().uuidString
                }
                if experiments[i].sapmalar[si].kategori.isEmpty {
                    experiments[i].sapmalar[si].kategori = "DIGER"
                }
                if experiments[i].sapmalar[si].ciddiyet.isEmpty {
                    experiments[i].sapmalar[si].ciddiyet = "DUSUK"
                }
            }
        }
    }

    public func normalized() -> Project {
        var copy = self
        copy.normalize()
        return copy
    }
}

// MARK: - Experiment & Protocol Deviation

public enum ExperimentStatus: String, Codable, Hashable, Sendable, CaseIterable {
    case active = "ACTIVE"
    case finished = "FINISHED"
    case cancelled = "CANCELLED"

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = try container.decode(String.self).trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        switch raw {
        case "ACTIVE": self = .active
        case "FINISHED", "COMPLETED": self = .finished
        case "CANCELLED", "CANCELED": self = .cancelled
        default: self = .active
        }
    }
}

public struct ProtokolSapmasi: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public var id: String
    public var zaman: String
    public let adimIndex: Int?
    public let adimMetni: String?
    public var kategori: String // SURE, SICAKLIK, MIKTAR, REAKTIF, CIHAZ, DIGER
    public let planlanan: String?
    public let gerceklesen: String?
    public var aciklama: String
    public var ciddiyet: String // DUSUK, ORTA, YUKSEK
    public var yazar: String

    public init(
        id: String = UUID().uuidString,
        zaman: String = LabDefteriTarih.simdiDakika(),
        adimIndex: Int? = nil,
        adimMetni: String? = nil,
        kategori: String = "SURE",
        planlanan: String? = nil,
        gerceklesen: String? = nil,
        aciklama: String = "",
        ciddiyet: String = "DUSUK",
        yazar: String = ""
    ) {
        self.id = id
        self.zaman = zaman
        self.adimIndex = adimIndex
        self.adimMetni = adimMetni
        self.kategori = kategori
        self.planlanan = planlanan
        self.gerceklesen = gerceklesen
        self.aciklama = aciklama
        self.ciddiyet = ciddiyet
        self.yazar = yazar
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case zaman
        case adimIndex = "adim_index"
        case adimMetni = "adim_metni"
        case kategori
        case planlanan
        case gerceklesen
        case aciklama
        case ciddiyet
        case yazar
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.zaman = try c.decodeIfPresent(String.self, forKey: .zaman) ?? ""
        self.adimIndex = try c.decodeIfPresent(Int.self, forKey: .adimIndex)
        self.adimMetni = try c.decodeIfPresent(String.self, forKey: .adimMetni)
        self.kategori = try c.decodeIfPresent(String.self, forKey: .kategori) ?? "SURE"
        self.planlanan = try c.decodeIfPresent(String.self, forKey: .planlanan)
        self.gerceklesen = try c.decodeIfPresent(String.self, forKey: .gerceklesen)
        self.aciklama = try c.decodeIfPresent(String.self, forKey: .aciklama) ?? ""
        self.ciddiyet = try c.decodeIfPresent(String.self, forKey: .ciddiyet) ?? "DUSUK"
        self.yazar = try c.decodeIfPresent(String.self, forKey: .yazar) ?? ""
    }
}

public struct ExperimentDuzenekLayer: Codable, Hashable, Sendable {
    public var ad: String?
    public var percent: Double?
    public var color: String?

    public init(ad: String? = nil, percent: Double? = nil, color: String? = nil) {
        self.ad = ad
        self.percent = percent
        self.color = color
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case ad
        case name
        case percent
        case color
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.ad = (try? c.decodeIfPresent(String.self, forKey: .ad))
            ?? (try? c.decodeIfPresent(String.self, forKey: .name))
        if let pct = try? c.decodeIfPresent(Double.self, forKey: .percent) {
            self.percent = pct
        } else if let pctInt = try? c.decodeIfPresent(Int.self, forKey: .percent) {
            self.percent = Double(pctInt)
        } else if let pctStr = try? c.decodeIfPresent(String.self, forKey: .percent) {
            self.percent = Double(pctStr.trimmingCharacters(in: .whitespacesAndNewlines))
        } else {
            self.percent = nil
        }
        self.color = try? c.decodeIfPresent(String.self, forKey: .color)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encodeIfPresent(ad, forKey: .ad)
        try c.encodeIfPresent(percent, forKey: .percent)
        try c.encodeIfPresent(color, forKey: .color)
    }
}

public struct ExperimentDuzenekItem: Codable, Identifiable, Hashable, Sendable {
    public var id: String
    public var ad: String
    public var format: Int?
    public var layers: [ExperimentDuzenekLayer]?
    public var wells: [String: WellData]?
    public var durum: String?
    public var medya: String?
    public var notlar: String?

    public init(
        id: String = UUID().uuidString,
        ad: String = "",
        format: Int? = nil,
        layers: [ExperimentDuzenekLayer]? = nil,
        wells: [String: WellData]? = nil,
        durum: String? = nil,
        medya: String? = nil,
        notlar: String? = nil
    ) {
        self.id = id
        self.ad = ad
        self.format = format
        self.layers = layers
        self.wells = wells
        self.durum = durum
        self.medya = medya
        self.notlar = notlar
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case ad
        case name
        case format
        case layers
        case wells
        case durum
        case status
        case medya
        case medium
        case notlar
        case notes
        case not = "not"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let decodedId: String
        if let strId = try? c.decodeIfPresent(String.self, forKey: .id), !strId.isEmpty {
            decodedId = strId
        } else if let intId = try? c.decodeIfPresent(Int.self, forKey: .id) {
            decodedId = String(intId)
        } else {
            decodedId = UUID().uuidString
        }
        self.id = decodedId
        self.ad = (try? c.decodeIfPresent(String.self, forKey: .ad))
            ?? (try? c.decodeIfPresent(String.self, forKey: .name))
            ?? decodedId
        if let fmtInt = try? c.decodeIfPresent(Int.self, forKey: .format) {
            self.format = fmtInt
        } else if let fmtDouble = try? c.decodeIfPresent(Double.self, forKey: .format) {
            self.format = Int(fmtDouble)
        } else if let fmtStr = try? c.decodeIfPresent(String.self, forKey: .format) {
            self.format = Int(fmtStr.trimmingCharacters(in: .whitespacesAndNewlines))
        } else {
            self.format = nil
        }
        self.layers = try? c.decodeIfPresent([ExperimentDuzenekLayer].self, forKey: .layers)
        self.wells = try? c.decodeIfPresent([String: WellData].self, forKey: .wells)
        self.durum = (try? c.decodeIfPresent(String.self, forKey: .durum))
            ?? (try? c.decodeIfPresent(String.self, forKey: .status))
        self.medya = (try? c.decodeIfPresent(String.self, forKey: .medya))
            ?? (try? c.decodeIfPresent(String.self, forKey: .medium))
        self.notlar = (try? c.decodeIfPresent(String.self, forKey: .notlar))
            ?? (try? c.decodeIfPresent(String.self, forKey: .notes))
            ?? (try? c.decodeIfPresent(String.self, forKey: .not))
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(ad, forKey: .ad)
        try c.encodeIfPresent(format, forKey: .format)
        try c.encodeIfPresent(layers, forKey: .layers)
        try c.encodeIfPresent(wells, forKey: .wells)
        try c.encodeIfPresent(durum, forKey: .durum)
        try c.encodeIfPresent(medya, forKey: .medya)
        try c.encodeIfPresent(notlar, forKey: .notlar)
    }
}

public struct ExperimentDuzenekler: Codable, Hashable, Sendable {
    public var siseler: [ExperimentDuzenekItem]
    public var tupler: [ExperimentDuzenekItem]
    public var plateler: [ExperimentDuzenekItem]
    public var petriler: [ExperimentDuzenekItem]

    public var totalCount: Int {
        siseler.count + tupler.count + plateler.count + petriler.count
    }

    public var isEmpty: Bool {
        totalCount == 0
    }

    public init(
        siseler: [ExperimentDuzenekItem] = [],
        tupler: [ExperimentDuzenekItem] = [],
        plateler: [ExperimentDuzenekItem] = [],
        petriler: [ExperimentDuzenekItem] = []
    ) {
        self.siseler = siseler
        self.tupler = tupler
        self.plateler = plateler
        self.petriler = petriler
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case siseler
        case tupler
        case plateler
        case petriler
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.siseler = (try? c.decodeIfPresent([ExperimentDuzenekItem].self, forKey: .siseler)) ?? []
        self.tupler = (try? c.decodeIfPresent([ExperimentDuzenekItem].self, forKey: .tupler)) ?? []
        self.plateler = (try? c.decodeIfPresent([ExperimentDuzenekItem].self, forKey: .plateler)) ?? []
        self.petriler = (try? c.decodeIfPresent([ExperimentDuzenekItem].self, forKey: .petriler)) ?? []
    }
}

public struct Experiment: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public var id: String
    public var ad: String
    public var baslangicZamani: String
    public var planlananBitis: String
    public var durum: ExperimentStatus
    public var arastirmacilar: [String]
    public var sampleIds: [String]
    public var procedureIds: [String]
    public var setupIds: [String]
    public var ornekKodlari: [String: String]?
    public var sapmalar: [ProtokolSapmasi]
    public var sorumlu: String?
    public var adimlar: [DeneyAdimi]
    public var duzenekler: ExperimentDuzenekler?

    public init(
        id: String = UUID().uuidString,
        ad: String,
        baslangicZamani: String = LabDefteriTarih.simdiDakika(),
        planlananBitis: String = "",
        durum: ExperimentStatus = .active,
        arastirmacilar: [String] = ["Araştırmacı"],
        sampleIds: [String] = [],
        procedureIds: [String] = [],
        setupIds: [String] = [],
        ornekKodlari: [String: String]? = nil,
        sapmalar: [ProtokolSapmasi] = [],
        sorumlu: String? = nil,
        adimlar: [DeneyAdimi] = [],
        duzenekler: ExperimentDuzenekler? = nil
    ) {
        self.id = id
        self.ad = ad
        self.baslangicZamani = baslangicZamani
        self.planlananBitis = planlananBitis
        self.durum = durum
        self.arastirmacilar = arastirmacilar
        self.sampleIds = sampleIds
        self.procedureIds = procedureIds
        self.setupIds = setupIds
        self.ornekKodlari = ornekKodlari
        self.sapmalar = sapmalar
        self.sorumlu = sorumlu
        self.adimlar = adimlar
        self.duzenekler = duzenekler
    }

    /// Deneye özel kod (`ornekKodlari`) yoksa örneğin global kodu geçerlidir.
    public func etkinOrnekKodu(for sample: SampleMaster) -> String {
        ornekKodlari?[sample.id] ?? sample.sampleCode
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case ad
        case baslangicZamani = "baslangic_zamani"
        case planlananBitis = "planlananBitis"
        case planlananBitisSnake = "planlanan_bitis"
        case durum
        case arastirmacilar
        case sampleIds = "sample_ids"
        case procedureIds = "procedure_ids"
        case setupIds = "setup_ids"
        case ornekKodlari = "ornek_kodlari"
        case sapmalar
        case sorumlu
        case responsible
        case adimlar
        case duzenekler
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.ad = try c.decodeIfPresent(String.self, forKey: .ad) ?? ""
        self.baslangicZamani = try c.decodeIfPresent(String.self, forKey: .baslangicZamani) ?? ""
        self.planlananBitis = try c.decodeIfPresent(String.self, forKey: .planlananBitis)
            ?? c.decodeIfPresent(String.self, forKey: .planlananBitisSnake)
            ?? ""
        self.durum = try c.decodeIfPresent(ExperimentStatus.self, forKey: .durum) ?? .active
        self.arastirmacilar = try c.decodeIfPresent([String].self, forKey: .arastirmacilar) ?? ["Araştırmacı"]
        self.sampleIds = try c.decodeIfPresent([String].self, forKey: .sampleIds) ?? []
        self.procedureIds = try c.decodeIfPresent([String].self, forKey: .procedureIds) ?? []
        self.setupIds = try c.decodeIfPresent([String].self, forKey: .setupIds) ?? []
        self.ornekKodlari = try c.decodeIfPresent([String: String].self, forKey: .ornekKodlari)
        self.sapmalar = try c.decodeIfPresent([ProtokolSapmasi].self, forKey: .sapmalar) ?? []
        self.sorumlu = try c.decodeIfPresent(String.self, forKey: .sorumlu)
            ?? c.decodeIfPresent(String.self, forKey: .responsible)
        self.adimlar = try c.decodeIfPresent([DeneyAdimi].self, forKey: .adimlar) ?? []
        self.duzenekler = try? c.decodeIfPresent(ExperimentDuzenekler.self, forKey: .duzenekler)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(ad, forKey: .ad)
        try c.encode(baslangicZamani, forKey: .baslangicZamani)
        try c.encode(planlananBitis, forKey: .planlananBitis)
        try c.encode(durum, forKey: .durum)
        try c.encode(arastirmacilar, forKey: .arastirmacilar)
        try c.encode(sampleIds, forKey: .sampleIds)
        try c.encode(procedureIds, forKey: .procedureIds)
        try c.encode(setupIds, forKey: .setupIds)
        try c.encodeIfPresent(ornekKodlari, forKey: .ornekKodlari)
        try c.encode(sapmalar, forKey: .sapmalar)
        try c.encodeIfPresent(sorumlu, forKey: .sorumlu)
        try c.encode(adimlar, forKey: .adimlar)
        try c.encodeIfPresent(duzenekler, forKey: .duzenekler)
    }
}

// MARK: - TodoItem & PostponeRequest

public struct PostponeRequest: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public var id: String
    public var requestedBy: String
    public var previousDate: String
    public var requestedDate: String
    public var reason: String
    public var approver: String
    public var status: String // PENDING, APPROVED, REJECTED
    public var decidedBy: String?
    public var decidedAt: String?

    public init(
        id: String = UUID().uuidString,
        requestedBy: String = "",
        previousDate: String = "",
        requestedDate: String = "",
        reason: String = "",
        approver: String = "",
        status: String = "PENDING",
        decidedBy: String? = nil,
        decidedAt: String? = nil
    ) {
        self.id = id
        self.requestedBy = requestedBy
        self.previousDate = previousDate
        self.requestedDate = requestedDate
        self.reason = reason
        self.approver = approver
        self.status = status
        self.decidedBy = decidedBy
        self.decidedAt = decidedAt
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case requestedBy = "requested_by"
        case previousDate = "previous_date"
        case requestedDate = "requested_date"
        case reason
        case approver
        case status
        case decidedBy = "decided_by"
        case decidedAt = "decided_at"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.requestedBy = try c.decodeIfPresent(String.self, forKey: .requestedBy) ?? ""
        self.previousDate = try c.decodeIfPresent(String.self, forKey: .previousDate) ?? ""
        self.requestedDate = try c.decodeIfPresent(String.self, forKey: .requestedDate) ?? ""
        self.reason = try c.decodeIfPresent(String.self, forKey: .reason) ?? ""
        self.approver = try c.decodeIfPresent(String.self, forKey: .approver) ?? ""
        self.status = try c.decodeIfPresent(String.self, forKey: .status) ?? "PENDING"
        self.decidedBy = try c.decodeIfPresent(String.self, forKey: .decidedBy)
        self.decidedAt = try c.decodeIfPresent(String.self, forKey: .decidedAt)
    }
}

public struct TodoItem: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public var id: String
    public var task: String
    public var description: String
    public var done: Bool
    public var date: String
    public var dueDate: String?
    public var assignee: String
    public var assignedTo: [String]
    public var completedBy: String
    public var reminders: [String]
    public var attachedProcedures: [String]
    public var attachments: [String]
    public var experimentId: String?
    public var planDate: String?
    public var taskStatus: String // PLANNED, DONE, CANCELLED, POSTPONE_PENDING
    public var createdBy: String
    public var cancelledBy: String
    public var postponeRequest: PostponeRequest?

    public init(
        id: String = UUID().uuidString,
        task: String,
        description: String = "",
        done: Bool = false,
        date: String = LabDefteriTarih.bugunTR(),
        dueDate: String? = nil,
        assignee: String = DesktopBridge.ATAMA_VARSAYILAN,
        assignedTo: [String] = [],
        completedBy: String = "",
        reminders: [String] = [],
        attachedProcedures: [String] = [],
        attachments: [String] = [],
        experimentId: String? = nil,
        planDate: String? = nil,
        taskStatus: String = "PLANNED",
        createdBy: String = "",
        cancelledBy: String = "",
        postponeRequest: PostponeRequest? = nil
    ) {
        self.id = id
        self.task = task
        self.description = description
        self.done = done
        self.date = date
        self.dueDate = dueDate
        self.assignee = assignee
        self.assignedTo = assignedTo
        self.completedBy = completedBy
        self.reminders = reminders
        self.attachedProcedures = attachedProcedures
        self.attachments = attachments
        self.experimentId = experimentId
        self.planDate = planDate
        self.taskStatus = taskStatus
        self.createdBy = createdBy
        self.cancelledBy = cancelledBy
        self.postponeRequest = postponeRequest
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case task
        case desc
        case description
        case completed
        case done
        case date
        case dueDate = "due_date"
        case assignee
        case assignedTo = "assigned_to"
        case completedBy = "completed_by"
        case reminders
        case attachedProcedures = "attached_procedures"
        case attachments
        case experimentId = "experiment_id"
        case bagliDeneyId = "bagli_deney_id"
        case planDate = "plan_date"
        case taskStatus = "task_status"
        case createdBy = "created_by"
        case cancelledBy = "cancelled_by"
        case postponeRequest = "postpone_request"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let decodedId = try c.decodeIfPresent(String.self, forKey: .id)
        self.id = (decodedId?.isEmpty == false) ? decodedId! : UUID().uuidString
        self.task = try c.decodeIfPresent(String.self, forKey: .task) ?? ""
        self.description = try c.decodeIfPresent(String.self, forKey: .desc)
            ?? c.decodeIfPresent(String.self, forKey: .description)
            ?? ""
        self.done = try c.decodeIfPresent(Bool.self, forKey: .completed)
            ?? c.decodeIfPresent(Bool.self, forKey: .done)
            ?? false
        self.date = try c.decodeIfPresent(String.self, forKey: .date) ?? ""
        self.dueDate = try c.decodeIfPresent(String.self, forKey: .dueDate)
        self.assignee = try c.decodeIfPresent(String.self, forKey: .assignee) ?? DesktopBridge.ATAMA_VARSAYILAN

        // `assigned_to`: accepts both [String] and comma-separated String (AssignedToListAdapter parity)
        if let list = try? c.decodeIfPresent([String].self, forKey: .assignedTo) {
            self.assignedTo = list
        } else if let str = try? c.decodeIfPresent(String.self, forKey: .assignedTo) {
            self.assignedTo = str
                .split(separator: ",")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        } else if let vals = try? c.decodeIfPresent([JSONValue].self, forKey: .assignedTo) {
            self.assignedTo = vals.compactMap { $0.stringValue }
        } else {
            self.assignedTo = []
        }

        self.completedBy = try c.decodeIfPresent(String.self, forKey: .completedBy) ?? ""
        self.reminders = try c.decodeIfPresent([String].self, forKey: .reminders) ?? []
        self.attachedProcedures = try c.decodeIfPresent([String].self, forKey: .attachedProcedures) ?? []
        self.attachments = try c.decodeIfPresent([String].self, forKey: .attachments) ?? []
        self.experimentId = try c.decodeIfPresent(String.self, forKey: .experimentId)
            ?? c.decodeIfPresent(String.self, forKey: .bagliDeneyId)
        self.planDate = try c.decodeIfPresent(String.self, forKey: .planDate)
        self.taskStatus = try c.decodeIfPresent(String.self, forKey: .taskStatus) ?? (self.done ? "DONE" : "PLANNED")
        self.createdBy = try c.decodeIfPresent(String.self, forKey: .createdBy) ?? ""
        self.cancelledBy = try c.decodeIfPresent(String.self, forKey: .cancelledBy) ?? ""
        self.postponeRequest = try c.decodeIfPresent(PostponeRequest.self, forKey: .postponeRequest)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(task, forKey: .task)
        try c.encode(description, forKey: .desc)
        try c.encode(done, forKey: .completed)
        try c.encode(date, forKey: .date)
        try c.encodeIfPresent(dueDate, forKey: .dueDate)
        try c.encode(assignee, forKey: .assignee)
        try c.encode(assignedTo, forKey: .assignedTo)
        try c.encode(completedBy, forKey: .completedBy)
        try c.encode(reminders, forKey: .reminders)
        try c.encode(attachedProcedures, forKey: .attachedProcedures)
        try c.encode(attachments, forKey: .attachments)
        try c.encodeIfPresent(experimentId, forKey: .experimentId)
        try c.encodeIfPresent(planDate, forKey: .planDate)
        try c.encode(taskStatus, forKey: .taskStatus)
        try c.encode(createdBy, forKey: .createdBy)
        try c.encode(cancelledBy, forKey: .cancelledBy)
        try c.encodeIfPresent(postponeRequest, forKey: .postponeRequest)
    }
}

// MARK: - NotebookEntry & PeerReview

public struct NotebookEntry: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public var id: String
    public var timestamp: String
    public var note: String
    public var yapanlar: [String]
    public var images: [String]
    public var procedures: [String]
    public var attachedSetups: [String]
    public var attachedSamples: [String]
    public var reviews: [PeerReview]
    public var `protocol`: [ProcedureStep]
    public var citations: [String: String]
    public var isEmergency: Bool
    public var experimentId: String?

    public init(
        id: String = UUID().uuidString,
        timestamp: String = LabDefteriTarih.simdi(),
        note: String,
        yapanlar: [String] = ["Araştırmacı"],
        images: [String] = [],
        procedures: [String] = [],
        attachedSetups: [String] = [],
        attachedSamples: [String] = [],
        reviews: [PeerReview] = [],
        protocolSteps: [ProcedureStep] = [],
        citations: [String: String] = [:],
        isEmergency: Bool = false,
        experimentId: String? = nil
    ) {
        self.id = id
        self.timestamp = timestamp
        self.note = note
        self.yapanlar = yapanlar
        self.images = images
        self.procedures = procedures
        self.attachedSetups = attachedSetups
        self.attachedSamples = attachedSamples
        self.reviews = reviews
        self.protocol = protocolSteps
        self.citations = citations
        self.isEmergency = isEmergency
        self.experimentId = experimentId
    }

    /// Acil notlar (`isEmergency`) veya masaüstü `undeletable: true` kayıtları silinemez.
    public var isUndeletable: Bool {
        isEmergency || JsonExtras.snapshot(JsonExtras.NOTE, id)["undeletable"]?.boolValue == true
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case timestamp
        case note
        case yapanlar
        case images
        case procedures
        case attachedSetups = "attached_setups"
        case attachedSamples = "attached_samples"
        case reviews
        case `protocol` = "protocol"
        case citations
        case isEmergency = "is_emergency"
        case experimentId = "experiment_id"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let decodedId = try c.decodeIfPresent(String.self, forKey: .id)
        self.id = (decodedId?.isEmpty == false) ? decodedId! : UUID().uuidString
        self.timestamp = try c.decodeIfPresent(String.self, forKey: .timestamp) ?? ""
        self.note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        self.yapanlar = try c.decodeIfPresent([String].self, forKey: .yapanlar) ?? ["Araştırmacı"]
        self.images = try c.decodeIfPresent([String].self, forKey: .images) ?? []
        self.procedures = try c.decodeIfPresent([String].self, forKey: .procedures) ?? []
        self.attachedSetups = try c.decodeIfPresent([String].self, forKey: .attachedSetups) ?? []
        self.attachedSamples = try c.decodeIfPresent([String].self, forKey: .attachedSamples) ?? []
        self.reviews = try c.decodeIfPresent([PeerReview].self, forKey: .reviews) ?? []
        self.protocol = try c.decodeIfPresent([ProcedureStep].self, forKey: .protocol) ?? []
        self.citations = try c.decodeIfPresent([String: String].self, forKey: .citations) ?? [:]
        self.isEmergency = try c.decodeIfPresent(Bool.self, forKey: .isEmergency) ?? false
        self.experimentId = try c.decodeIfPresent(String.self, forKey: .experimentId)
    }
}

public struct PeerReview: Codable, Hashable, Sendable, KnownJSONKeysProviding {
    public let reviewer: String
    public let comment: String
    public let approved: Bool
    public let timestamp: String

    public init(
        reviewer: String,
        comment: String,
        approved: Bool,
        timestamp: String = LabDefteriTarih.simdiDakika()
    ) {
        self.reviewer = reviewer
        self.comment = comment
        self.approved = approved
        self.timestamp = timestamp
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case reviewer, comment, approved, timestamp
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }
}

// MARK: - Procedure, ProcedureStep, TimerStep, Ingredient

public struct ProcedureStep: Codable, Hashable, Sendable, KnownJSONKeysProviding {
    public let type: String // "ACTION", "WAIT", "ADD_SUBSTANCE" or "MEASUREMENT"
    public let action: String
    public let durationSeconds: Int
    public let description: String
    public var completedAt: String?
    public let substanceName: String?
    public let substanceType: SubstanceType?
    public let amount: String?
    public let measuredValue: String?
    public let unit: String?

    public init(
        type: String,
        action: String = "",
        durationSeconds: Int = 0,
        description: String = "",
        completedAt: String? = nil,
        substanceName: String? = nil,
        substanceType: SubstanceType? = nil,
        amount: String? = nil,
        measuredValue: String? = nil,
        unit: String? = nil
    ) {
        self.type = type
        self.action = action
        self.durationSeconds = durationSeconds
        self.description = description
        self.completedAt = completedAt
        self.substanceName = substanceName
        self.substanceType = substanceType
        self.amount = amount
        self.measuredValue = measuredValue
        self.unit = unit
    }

    public func normalized() -> ProcedureStep {
        let safeType = type.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "ACTION" : type
        return ProcedureStep(
            type: safeType,
            action: action,
            durationSeconds: durationSeconds,
            description: description,
            completedAt: completedAt,
            substanceName: substanceName,
            substanceType: substanceType,
            amount: amount,
            measuredValue: measuredValue,
            unit: unit
        )
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case type
        case action
        case durationSeconds = "duration_seconds"
        case description
        case completedAt = "completed_at"
        case substanceName = "substance_name"
        case substanceType = "substance_type"
        case amount
        case measuredValue = "measured_value"
        case unit
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let rawType = try c.decodeIfPresent(String.self, forKey: .type) ?? "ACTION"
        self.type = rawType.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "ACTION" : rawType
        self.action = try c.decodeIfPresent(String.self, forKey: .action) ?? ""
        self.durationSeconds = try c.decodeIfPresent(Int.self, forKey: .durationSeconds) ?? 0
        self.description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        self.completedAt = try c.decodeIfPresent(String.self, forKey: .completedAt)
        self.substanceName = try c.decodeIfPresent(String.self, forKey: .substanceName)
        self.substanceType = try? c.decodeIfPresent(SubstanceType.self, forKey: .substanceType)
        self.amount = try c.decodeIfPresent(String.self, forKey: .amount)
        self.measuredValue = try c.decodeIfPresent(String.self, forKey: .measuredValue)
        self.unit = try c.decodeIfPresent(String.self, forKey: .unit)
    }
}

public struct Procedure: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public var id: String
    public var ad: String
    public var malzemeler: [Ingredient]
    public var beklemeler: [TimerStep]
    public var adimlar: String
    public var protocolSteps: [ProcedureStep]
    public var experimentId: String?
    public var sourceExperimentName: String?

    public init(
        id: String = UUID().uuidString,
        ad: String,
        malzemeler: [Ingredient] = [],
        beklemeler: [TimerStep] = [],
        adimlar: String = "",
        protocolSteps: [ProcedureStep] = [],
        experimentId: String? = nil,
        sourceExperimentName: String? = nil
    ) {
        self.id = id
        self.ad = ad
        self.malzemeler = malzemeler
        self.beklemeler = beklemeler
        self.adimlar = adimlar
        self.protocolSteps = protocolSteps
        self.experimentId = experimentId
        self.sourceExperimentName = sourceExperimentName
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case ad
        case malzemeler
        case beklemeler
        case adimlar
        case protocolSteps = "protocol_steps"
        case experimentId = "experiment_id"
        case sourceExperimentName = "kaynak_deney_ad"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let decodedId = try c.decodeIfPresent(String.self, forKey: .id)
        self.id = (decodedId?.isEmpty == false) ? decodedId! : UUID().uuidString
        self.ad = try c.decodeIfPresent(String.self, forKey: .ad) ?? ""
        self.malzemeler = try c.decodeIfPresent([Ingredient].self, forKey: .malzemeler) ?? []
        self.beklemeler = try c.decodeIfPresent([TimerStep].self, forKey: .beklemeler) ?? []

        // `adimlar`: String veya masaüstü [{baslik, icerik}] dizisi (ProcedureAdimlarAdapter parity)
        if let str = try? c.decodeIfPresent(String.self, forKey: .adimlar) {
            self.adimlar = str
        } else if let arr = try? c.decodeIfPresent([JSONValue].self, forKey: .adimlar) {
            let flat = AdimlarRawStore.flatten(arr)
            AdimlarRawStore.remember(flat: flat, raw: arr)
            self.adimlar = flat
        } else {
            self.adimlar = ""
        }

        self.protocolSteps = try c.decodeIfPresent([ProcedureStep].self, forKey: .protocolSteps) ?? []
        self.experimentId = try c.decodeIfPresent(String.self, forKey: .experimentId)
        self.sourceExperimentName = try c.decodeIfPresent(String.self, forKey: .sourceExperimentName)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(ad, forKey: .ad)
        try c.encode(malzemeler, forKey: .malzemeler)
        try c.encode(beklemeler, forKey: .beklemeler)
        if let raw = AdimlarRawStore.rawFor(adimlar) {
            try c.encode(raw, forKey: .adimlar)
        } else {
            try c.encode(adimlar, forKey: .adimlar)
        }
        try c.encode(protocolSteps, forKey: .protocolSteps)
        try c.encodeIfPresent(experimentId, forKey: .experimentId)
        try c.encodeIfPresent(sourceExperimentName, forKey: .sourceExperimentName)
    }
}

public struct TimerStep: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public var label: String
    public var durationSeconds: Int

    public init(
        id: String = UUID().uuidString,
        label: String,
        durationSeconds: Int
    ) {
        self.id = id
        self.label = label
        self.durationSeconds = durationSeconds
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case label
        case durationSeconds = "duration_seconds"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.label = try c.decodeIfPresent(String.self, forKey: .label) ?? ""
        self.durationSeconds = try c.decodeIfPresent(Int.self, forKey: .durationSeconds) ?? 0
    }
}

public struct Ingredient: Codable, Hashable, Sendable, KnownJSONKeysProviding {
    public var isim: String
    public var miktar: String
    public var birim: String
    public var inventoryId: String?
    public var aciklama: String
    public var derisimBirimi: String?
    public var hazirlamaHacmiMl: Double?
    public var molAgirligi: Double?

    public init(
        isim: String,
        miktar: String,
        birim: String,
        inventoryId: String? = nil,
        aciklama: String = "",
        derisimBirimi: String? = nil,
        hazirlamaHacmiMl: Double? = nil,
        molAgirligi: Double? = nil
    ) {
        self.isim = isim
        self.miktar = miktar
        self.birim = birim
        self.inventoryId = inventoryId
        self.aciklama = aciklama
        self.derisimBirimi = derisimBirimi
        self.hazirlamaHacmiMl = hazirlamaHacmiMl
        self.molAgirligi = molAgirligi
    }

    /// Bu malzemenin derişim/çözelti (M, mM, µM, % w/v, % v/v) olarak tanımlanıp tanımlanmadığını döner.
    public var isCozelti: Bool {
        let b = (derisimBirimi ?? birim).trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return b == "m" || b == "mm" || b == "µm" || b == "um" || b == "%" || b.hasPrefix("%")
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case isim
        case name
        case miktar
        case amount
        case birim
        case unit
        case inventoryId = "inventory_id"
        case envId = "env_id"
        case aciklama
        case description
        case derisimBirimi = "derisim_birimi"
        case concentrationUnit = "concentration_unit"
        case hazirlamaHacmiMl = "hazirlama_hacmi_ml"
        case targetVolumeMl = "target_volume_ml"
        case molAgirligi = "mol_agirligi"
        case mw
        case molecularWeight = "molecular_weight"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.isim = try c.decodeIfPresent(String.self, forKey: .isim)
            ?? c.decodeIfPresent(String.self, forKey: .name)
            ?? ""
        if let mStr = try? c.decodeIfPresent(String.self, forKey: .miktar) {
            self.miktar = mStr
        } else if let mVal = try? c.decodeIfPresent(JSONValue.self, forKey: .miktar), let s = mVal.stringValue {
            self.miktar = s
        } else if let aStr = try? c.decodeIfPresent(String.self, forKey: .amount) {
            self.miktar = aStr
        } else if let aVal = try? c.decodeIfPresent(JSONValue.self, forKey: .amount), let s = aVal.stringValue {
            self.miktar = s
        } else {
            self.miktar = ""
        }
        self.birim = try c.decodeIfPresent(String.self, forKey: .birim)
            ?? c.decodeIfPresent(String.self, forKey: .unit)
            ?? ""
        self.inventoryId = try c.decodeIfPresent(String.self, forKey: .inventoryId)
            ?? c.decodeIfPresent(String.self, forKey: .envId)
        self.aciklama = try c.decodeIfPresent(String.self, forKey: .aciklama)
            ?? c.decodeIfPresent(String.self, forKey: .description)
            ?? ""
        self.derisimBirimi = try c.decodeIfPresent(String.self, forKey: .derisimBirimi)
            ?? c.decodeIfPresent(String.self, forKey: .concentrationUnit)
        self.hazirlamaHacmiMl = try c.decodeIfPresent(Double.self, forKey: .hazirlamaHacmiMl)
            ?? c.decodeIfPresent(Double.self, forKey: .targetVolumeMl)
        self.molAgirligi = try c.decodeIfPresent(Double.self, forKey: .molAgirligi)
            ?? c.decodeIfPresent(Double.self, forKey: .mw)
            ?? c.decodeIfPresent(Double.self, forKey: .molecularWeight)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(isim, forKey: .isim)
        try c.encode(miktar, forKey: .miktar)
        try c.encode(birim, forKey: .birim)
        try c.encodeIfPresent(inventoryId, forKey: .inventoryId)
        try c.encode(aciklama, forKey: .aciklama)
        try c.encodeIfPresent(derisimBirimi, forKey: .derisimBirimi)
        try c.encodeIfPresent(hazirlamaHacmiMl, forKey: .hazirlamaHacmiMl)
        try c.encodeIfPresent(molAgirligi, forKey: .molAgirligi)
    }
}

// MARK: - InventoryItem (Legacy project-embedded inventory)

public struct InventoryItem: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public var name: String
    public var currentAmount: Double
    public var unit: String
    public var expiryDate: String?
    public var storageCondition: String?
    public var location: String?
    public var extraInfo: String?
    public var alertThreshold: Double?

    public init(
        id: String = UUID().uuidString,
        name: String,
        currentAmount: Double,
        unit: String,
        expiryDate: String? = nil,
        storageCondition: String? = nil,
        location: String? = nil,
        extraInfo: String? = nil,
        alertThreshold: Double? = nil
    ) {
        self.id = id
        self.name = name
        self.currentAmount = currentAmount
        self.unit = unit
        self.expiryDate = expiryDate
        self.storageCondition = storageCondition
        self.location = location
        self.extraInfo = extraInfo
        self.alertThreshold = alertThreshold
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case name
        case currentAmount = "current_amount"
        case unit
        case expiryDate = "expiry_date"
        case storageCondition = "storage_condition"
        case location
        case extraInfo = "extra_info"
        case alertThreshold = "alert_threshold"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        self.currentAmount = try c.decodeIfPresent(Double.self, forKey: .currentAmount) ?? 0.0
        self.unit = try c.decodeIfPresent(String.self, forKey: .unit) ?? ""
        self.expiryDate = try c.decodeIfPresent(String.self, forKey: .expiryDate)
        self.storageCondition = try c.decodeIfPresent(String.self, forKey: .storageCondition)
        self.location = try c.decodeIfPresent(String.self, forKey: .location)
        self.extraInfo = try c.decodeIfPresent(String.self, forKey: .extraInfo)
        self.alertThreshold = try c.decodeIfPresent(Double.self, forKey: .alertThreshold)
    }
}

// MARK: - ProjectFile, FileComment, ActivityLog, FileVersion, CellData

public struct ProjectFile: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public let name: String
    public let type: String // "file" or "folder"
    public var path: String
    public var driveId: String?
    public var parent: String
    public var uploadedBy: String
    public var uploadedDate: String
    public var lastEditedBy: String
    public var lastEditedDate: String
    public var versions: [FileVersion]
    public var activities: [ActivityLog]
    public var comments: [FileComment]
    public var tags: [String]
    public var relatedFileIds: [String]
    public var experimentSetupContainer: ExperimentSetupContainer?
    public var lastOpenedAt: String?
    public var accessCount: Int
    public var storagePolicy: String
    public var isEvicted: Bool

    public init(
        id: String = UUID().uuidString,
        name: String,
        type: String,
        path: String = "",
        driveId: String? = nil,
        parent: String = "",
        uploadedBy: String = LabMateDevice.defaultModelName,
        uploadedDate: String = LabDefteriTarih.simdiDakika(),
        lastEditedBy: String = LabMateDevice.defaultModelName,
        lastEditedDate: String = LabDefteriTarih.simdiDakika(),
        versions: [FileVersion] = [],
        activities: [ActivityLog] = [],
        comments: [FileComment] = [],
        tags: [String] = [],
        relatedFileIds: [String] = [],
        experimentSetupContainer: ExperimentSetupContainer? = nil,
        lastOpenedAt: String? = nil,
        accessCount: Int = 0,
        storagePolicy: String = "AUTO",
        isEvicted: Bool = false
    ) {
        self.id = id
        self.name = name
        self.type = type
        self.path = path
        self.driveId = driveId
        self.parent = parent
        self.uploadedBy = uploadedBy
        self.uploadedDate = uploadedDate
        self.lastEditedBy = lastEditedBy
        self.lastEditedDate = lastEditedDate
        self.versions = versions
        self.activities = activities
        self.comments = comments
        self.tags = tags
        self.relatedFileIds = relatedFileIds
        self.experimentSetupContainer = experimentSetupContainer
        self.lastOpenedAt = lastOpenedAt
        self.accessCount = accessCount
        self.storagePolicy = storagePolicy
        self.isEvicted = isEvicted
    }

    public func setExtra(key: String, value: JSONValue) {
        JsonExtras.put(JsonExtras.FILE, id, key, value)
    }

    public func getExtra() -> [String: JSONValue] {
        JsonExtras.snapshot(JsonExtras.FILE, id)
    }

    public var experimentSetup: ExperimentSetup? {
        guard let container = experimentSetupContainer else { return nil }
        switch container.setupType {
        case "MICROPLATE":
            return .microplate(Microplate(
                id: container.id,
                type: container.plateType ?? .well96,
                wells: container.wells ?? [:]
            ))
        case "TUBERACK":
            return .tubeRack(DynamicTubeRack(
                id: container.id,
                tubes: container.tubes ?? []
            ))
        case "BOTTLE":
            return .bottle(LabBottleSetup(
                id: container.id,
                volumeMl: container.volumeMl ?? 1000.0,
                wellData: container.wells?["BOTTLE_MAIN"] ?? WellData(name: "BOTTLE_MAIN")
            ))
        case "PETRI":
            return .petri(PetriSetup(
                id: container.id,
                petris: container.petris ?? []
            ))
        default:
            return nil
        }
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case name
        case type
        case path
        case driveId = "drive_id"
        case parent
        case uploadedBy = "uploaded_by"
        case uploadedDate = "uploaded_date"
        case lastEditedBy = "last_edited_by"
        case lastEditedDate = "last_edited_date"
        case versions
        case activities
        case comments
        case tags
        case relatedFileIds = "related_file_ids"
        case experimentSetupContainer = "experiment_setup"
        case lastOpenedAt = "last_opened_at"
        case accessCount = "access_count"
        case storagePolicy = "storage_policy"
        case isEvicted = "is_evicted"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        self.type = try c.decodeIfPresent(String.self, forKey: .type) ?? "file"
        self.path = try c.decodeIfPresent(String.self, forKey: .path) ?? ""
        self.driveId = try c.decodeIfPresent(String.self, forKey: .driveId)
        self.parent = try c.decodeIfPresent(String.self, forKey: .parent) ?? ""
        self.uploadedBy = try c.decodeIfPresent(String.self, forKey: .uploadedBy) ?? LabMateDevice.defaultModelName
        self.uploadedDate = try c.decodeIfPresent(String.self, forKey: .uploadedDate) ?? ""
        self.lastEditedBy = try c.decodeIfPresent(String.self, forKey: .lastEditedBy) ?? LabMateDevice.defaultModelName
        self.lastEditedDate = try c.decodeIfPresent(String.self, forKey: .lastEditedDate) ?? ""
        self.versions = try c.decodeIfPresent([FileVersion].self, forKey: .versions) ?? []
        self.activities = try c.decodeIfPresent([ActivityLog].self, forKey: .activities) ?? []
        self.comments = try c.decodeIfPresent([FileComment].self, forKey: .comments) ?? []
        self.tags = try c.decodeIfPresent([String].self, forKey: .tags) ?? []
        self.relatedFileIds = try c.decodeIfPresent([String].self, forKey: .relatedFileIds) ?? []
        self.experimentSetupContainer = try c.decodeIfPresent(ExperimentSetupContainer.self, forKey: .experimentSetupContainer)
        self.lastOpenedAt = try c.decodeIfPresent(String.self, forKey: .lastOpenedAt)
        self.accessCount = try c.decodeIfPresent(Int.self, forKey: .accessCount) ?? 0
        self.storagePolicy = try c.decodeIfPresent(String.self, forKey: .storagePolicy) ?? "AUTO"
        self.isEvicted = try c.decodeIfPresent(Bool.self, forKey: .isEvicted) ?? false
    }
}

public struct FileComment: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public let author: String
    public let timestamp: String
    public var content: String
    public let row: Int?
    public let col: Int?
    public var isResolved: Bool
    public var mentions: [String]

    public init(
        id: String = UUID().uuidString,
        author: String = LabMateDevice.defaultModelName,
        timestamp: String = LabDefteriTarih.simdiDakika(),
        content: String,
        row: Int? = nil,
        col: Int? = nil,
        isResolved: Bool = false,
        mentions: [String] = []
    ) {
        self.id = id
        self.author = author
        self.timestamp = timestamp
        self.content = content
        self.row = row
        self.col = col
        self.isResolved = isResolved
        self.mentions = mentions
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id, author, timestamp, content, row, col
        case isResolved = "is_resolved"
        case mentions
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.author = try c.decodeIfPresent(String.self, forKey: .author) ?? LabMateDevice.defaultModelName
        self.timestamp = try c.decodeIfPresent(String.self, forKey: .timestamp) ?? ""
        self.content = try c.decodeIfPresent(String.self, forKey: .content) ?? ""
        self.row = try c.decodeIfPresent(Int.self, forKey: .row)
        self.col = try c.decodeIfPresent(Int.self, forKey: .col)
        self.isResolved = try c.decodeIfPresent(Bool.self, forKey: .isResolved) ?? false
        self.mentions = try c.decodeIfPresent([String].self, forKey: .mentions) ?? []
    }
}

public struct ActivityLog: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public let timestamp: String
    public let user: String
    public let action: String
    public let details: String

    public init(
        id: String = UUID().uuidString,
        timestamp: String = LabDefteriTarih.simdiDakika(),
        user: String = LabMateDevice.defaultModelName,
        action: String,
        details: String = ""
    ) {
        self.id = id
        self.timestamp = timestamp
        self.user = user
        self.action = action
        self.details = details
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id, timestamp, user, action, details
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.timestamp = try c.decodeIfPresent(String.self, forKey: .timestamp) ?? ""
        self.user = try c.decodeIfPresent(String.self, forKey: .user) ?? LabMateDevice.defaultModelName
        self.action = try c.decodeIfPresent(String.self, forKey: .action) ?? ""
        self.details = try c.decodeIfPresent(String.self, forKey: .details) ?? ""
    }
}

public typealias ActivityLogItem = ActivityLog

public struct FileVersion: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public let timestamp: String
    public let path: String
    public let note: String
    public let diffSummary: String?

    public init(
        id: String = UUID().uuidString,
        timestamp: String,
        path: String,
        note: String = "",
        diffSummary: String? = nil
    ) {
        self.id = id
        self.timestamp = timestamp
        self.path = path
        self.note = note
        self.diffSummary = diffSummary
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id, timestamp, path, note, diffSummary
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }
}

public struct CellData: Codable, Hashable, Sendable, KnownJSONKeysProviding {
    public var value: String
    public var formula: String?
    public var isBold: Bool
    public var isItalic: Bool
    public var backgroundColor: String?
    public var textColor: String?
    public var rowSpan: Int
    public var colSpan: Int

    public init(
        value: String = "",
        formula: String? = nil,
        isBold: Bool = false,
        isItalic: Bool = false,
        backgroundColor: String? = nil,
        textColor: String? = nil,
        rowSpan: Int = 1,
        colSpan: Int = 1
    ) {
        self.value = value
        self.formula = formula
        self.isBold = isBold
        self.isItalic = isItalic
        self.backgroundColor = backgroundColor
        self.textColor = textColor
        self.rowSpan = rowSpan
        self.colSpan = colSpan
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case value, formula
        case isBold = "is_bold"
        case isItalic = "is_italic"
        case backgroundColor = "background_color"
        case textColor = "text_color"
        case rowSpan = "row_span"
        case colSpan = "col_span"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.value = try c.decodeIfPresent(String.self, forKey: .value) ?? ""
        self.formula = try c.decodeIfPresent(String.self, forKey: .formula)
        self.isBold = try c.decodeIfPresent(Bool.self, forKey: .isBold) ?? false
        self.isItalic = try c.decodeIfPresent(Bool.self, forKey: .isItalic) ?? false
        self.backgroundColor = try c.decodeIfPresent(String.self, forKey: .backgroundColor)
        self.textColor = try c.decodeIfPresent(String.self, forKey: .textColor)
        self.rowSpan = try c.decodeIfPresent(Int.self, forKey: .rowSpan) ?? 1
        self.colSpan = try c.decodeIfPresent(Int.self, forKey: .colSpan) ?? 1
    }
}

// MARK: - SampleMaster

public struct SampleMaster: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public var description: String
    public var sampleCode: String
    public var location: String
    public var date: String
    public var collector: String
    public var amount: Double
    public var initialAmount: Double
    public var currentAmount: Double
    public var unit: String

    // Optional Fields
    public var storageEnvironment: String?
    public var type: String?
    public var needsProcessing: Bool?
    public var processNote: String?

    // Cryo stok & pasaj izlenebilirliği
    public var isCryo: Bool
    public var cryoprotectant: String?
    public var vialCount: Int?
    public var passageNumber: Int?
    public var sourcePetriRef: PetriLineageRef?
    public var parentSampleId: String?

    // Dynamic Measurements
    public var measurements: [String: String]

    // Compatibility helpers
    public var sampleId: String { id }
    public var name: String { description }
    public var timestamp: String { date }
    public var customFields: [String: String] { measurements }
    public var barcodeData: String { sampleCode }

    public init(
        id: String = UUID().uuidString,
        description: String = "",
        sampleCode: String = OrnekKodUretici.uret(),
        location: String = "",
        date: String = LabDefteriTarih.simdiDakika(),
        collector: String = "Araştırmacı",
        amount: Double = 0.0,
        initialAmount: Double = 0.0,
        currentAmount: Double = 0.0,
        unit: String = "unit",
        storageEnvironment: String? = nil,
        type: String? = nil,
        needsProcessing: Bool? = nil,
        processNote: String? = nil,
        isCryo: Bool = false,
        cryoprotectant: String? = nil,
        vialCount: Int? = nil,
        passageNumber: Int? = nil,
        sourcePetriRef: PetriLineageRef? = nil,
        parentSampleId: String? = nil,
        measurements: [String: String] = [:]
    ) {
        self.id = id
        self.description = description
        self.sampleCode = sampleCode
        self.location = location
        self.date = date
        self.collector = collector
        self.amount = amount
        self.initialAmount = initialAmount
        self.currentAmount = currentAmount
        self.unit = unit
        self.storageEnvironment = storageEnvironment
        self.type = type
        self.needsProcessing = needsProcessing
        self.processNote = processNote
        self.isCryo = isCryo
        self.cryoprotectant = cryoprotectant
        self.vialCount = vialCount
        self.passageNumber = passageNumber
        self.sourcePetriRef = sourcePetriRef
        self.parentSampleId = parentSampleId
        self.measurements = measurements
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case ad
        case description
        case kod
        case sampleCode = "sample_code"
        case lokasyon
        case location
        case tarih
        case date
        case collector
        case amount
        case initialAmount = "initial_amount"
        case currentAmount = "current_amount"
        case birim
        case unit
        case saklamaKosulu = "saklama_kosulu"
        case storageEnvironment = "storage_environment"
        case tip
        case type
        case needsProcessing = "needs_processing"
        case notlar
        case processNote = "process_note"
        case isCryo = "is_cryo"
        case cryoprotectant
        case vialCount = "vial_count"
        case passageNumber = "passage_number"
        case sourcePetriRef = "source_petri_ref"
        case parentSampleId = "parent_sample_id"
        case measurements
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.description = try c.decodeIfPresent(String.self, forKey: .ad)
            ?? c.decodeIfPresent(String.self, forKey: .description)
            ?? ""
        let decodedCode = try c.decodeIfPresent(String.self, forKey: .kod)
            ?? c.decodeIfPresent(String.self, forKey: .sampleCode)
        self.sampleCode = (decodedCode?.isEmpty == false) ? decodedCode! : OrnekKodUretici.uret()
        self.location = try c.decodeIfPresent(String.self, forKey: .lokasyon)
            ?? c.decodeIfPresent(String.self, forKey: .location)
            ?? ""
        self.date = try c.decodeIfPresent(String.self, forKey: .tarih)
            ?? c.decodeIfPresent(String.self, forKey: .date)
            ?? ""
        self.collector = try c.decodeIfPresent(String.self, forKey: .collector) ?? "Araştırmacı"
        func decodeDouble(_ key: CodingKeys) -> Double? {
            if let d = try? c.decodeIfPresent(Double.self, forKey: key) {
                return d
            }
            if let s = try? c.decodeIfPresent(String.self, forKey: key) {
                return Double(s.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: "."))
            }
            return nil
        }
        self.amount = decodeDouble(.amount) ?? 0.0
        self.initialAmount = decodeDouble(.initialAmount) ?? 0.0
        self.currentAmount = decodeDouble(.currentAmount) ?? 0.0
        self.unit = try c.decodeIfPresent(String.self, forKey: .birim)
            ?? c.decodeIfPresent(String.self, forKey: .unit)
            ?? "unit"
        self.storageEnvironment = try c.decodeIfPresent(String.self, forKey: .saklamaKosulu)
            ?? c.decodeIfPresent(String.self, forKey: .storageEnvironment)
        self.type = try c.decodeIfPresent(String.self, forKey: .tip)
            ?? c.decodeIfPresent(String.self, forKey: .type)
        self.needsProcessing = try c.decodeIfPresent(Bool.self, forKey: .needsProcessing)
        self.processNote = try c.decodeIfPresent(String.self, forKey: .notlar)
            ?? c.decodeIfPresent(String.self, forKey: .processNote)
        self.isCryo = try c.decodeIfPresent(Bool.self, forKey: .isCryo) ?? false
        self.cryoprotectant = try c.decodeIfPresent(String.self, forKey: .cryoprotectant)
        self.vialCount = try c.decodeIfPresent(Int.self, forKey: .vialCount)
        self.passageNumber = try c.decodeIfPresent(Int.self, forKey: .passageNumber)
        self.sourcePetriRef = try c.decodeIfPresent(PetriLineageRef.self, forKey: .sourcePetriRef)
        self.parentSampleId = try c.decodeIfPresent(String.self, forKey: .parentSampleId)
        self.measurements = try c.decodeIfPresent([String: String].self, forKey: .measurements) ?? [:]
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(description, forKey: .ad)
        try c.encode(sampleCode, forKey: .kod)
        try c.encode(location, forKey: .lokasyon)
        try c.encode(date, forKey: .tarih)
        try c.encode(collector, forKey: .collector)
        try c.encode(amount, forKey: .amount)
        try c.encode(initialAmount, forKey: .initialAmount)
        try c.encode(currentAmount, forKey: .currentAmount)
        try c.encode(unit, forKey: .birim)
        try c.encodeIfPresent(storageEnvironment, forKey: .saklamaKosulu)
        try c.encodeIfPresent(type, forKey: .tip)
        try c.encodeIfPresent(needsProcessing, forKey: .needsProcessing)
        try c.encodeIfPresent(processNote, forKey: .notlar)
        try c.encode(isCryo, forKey: .isCryo)
        try c.encodeIfPresent(cryoprotectant, forKey: .cryoprotectant)
        try c.encodeIfPresent(vialCount, forKey: .vialCount)
        try c.encodeIfPresent(passageNumber, forKey: .passageNumber)
        try c.encodeIfPresent(sourcePetriRef, forKey: .sourcePetriRef)
        try c.encodeIfPresent(parentSampleId, forKey: .parentSampleId)
        try c.encode(measurements, forKey: .measurements)
    }
}

// MARK: - Experiment Setup & Plate Models

public struct ExperimentSetupContainer: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public let setupType: String // "MICROPLATE", "TUBERACK", "BOTTLE", "PETRI"
    public let plateType: PlateType?
    public let wells: [String: WellData]?
    public let tubes: [WellData]?
    public let volumeMl: Double?
    public let rowLabels: [String: String]?
    public let colLabels: [String: String]?
    public let olcumler: [OlcumKaydi]?
    public let petris: [PetriDish]?
    public let location: String?
    public let incubationConditions: String?

    public init(
        id: String = UUID().uuidString,
        setupType: String,
        plateType: PlateType? = nil,
        wells: [String: WellData]? = nil,
        tubes: [WellData]? = nil,
        volumeMl: Double? = nil,
        rowLabels: [String: String]? = nil,
        colLabels: [String: String]? = nil,
        olcumler: [OlcumKaydi]? = nil,
        petris: [PetriDish]? = nil,
        location: String? = nil,
        incubationConditions: String? = nil
    ) {
        self.id = id
        self.setupType = setupType
        self.plateType = plateType
        self.wells = wells
        self.tubes = tubes
        self.volumeMl = volumeMl
        self.rowLabels = rowLabels
        self.colLabels = colLabels
        self.olcumler = olcumler
        self.petris = petris
        self.location = location
        self.incubationConditions = incubationConditions
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case setupType = "setup_type"
        case plateType = "plate_type"
        case wells
        case tubes
        case volumeMl = "volume_ml"
        case rowLabels = "row_labels"
        case rowLabelsCamel = "rowLabels"
        case colLabels = "col_labels"
        case colLabelsCamel = "colLabels"
        case olcumler
        case petris
        case location
        case konum
        case incubationConditions = "incubation_conditions"
        case inkubasyonKosullari = "inkubasyon_kosullari"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        self.setupType = try c.decodeIfPresent(String.self, forKey: .setupType) ?? ""
        self.plateType = try c.decodeIfPresent(PlateType.self, forKey: .plateType)
        self.wells = try c.decodeIfPresent([String: WellData].self, forKey: .wells)
        self.tubes = try c.decodeIfPresent([WellData].self, forKey: .tubes)
        self.volumeMl = try c.decodeIfPresent(Double.self, forKey: .volumeMl)
        self.rowLabels = try c.decodeIfPresent([String: String].self, forKey: .rowLabels)
            ?? c.decodeIfPresent([String: String].self, forKey: .rowLabelsCamel)
        self.colLabels = try c.decodeIfPresent([String: String].self, forKey: .colLabels)
            ?? c.decodeIfPresent([String: String].self, forKey: .colLabelsCamel)
        self.olcumler = try c.decodeIfPresent([OlcumKaydi].self, forKey: .olcumler)
        self.petris = try c.decodeIfPresent([PetriDish].self, forKey: .petris)
        self.location = try c.decodeIfPresent(String.self, forKey: .location)
            ?? c.decodeIfPresent(String.self, forKey: .konum)
        self.incubationConditions = try c.decodeIfPresent(String.self, forKey: .incubationConditions)
            ?? c.decodeIfPresent(String.self, forKey: .inkubasyonKosullari)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(setupType, forKey: .setupType)
        try c.encodeIfPresent(plateType, forKey: .plateType)
        try c.encodeIfPresent(wells, forKey: .wells)
        try c.encodeIfPresent(tubes, forKey: .tubes)
        try c.encodeIfPresent(volumeMl, forKey: .volumeMl)
        try c.encodeIfPresent(rowLabels, forKey: .rowLabels)
        try c.encodeIfPresent(colLabels, forKey: .colLabels)
        try c.encodeIfPresent(olcumler, forKey: .olcumler)
        try c.encodeIfPresent(petris, forKey: .petris)
        try c.encodeIfPresent(location, forKey: .location)
        try c.encodeIfPresent(incubationConditions, forKey: .incubationConditions)
    }
}

public enum ExperimentSetup: Hashable, Sendable {
    case microplate(Microplate)
    case tubeRack(DynamicTubeRack)
    case bottle(LabBottleSetup)
    case petri(PetriSetup)

    public var id: String {
        switch self {
        case .microplate(let m): return m.id
        case .tubeRack(let t): return t.id
        case .bottle(let b): return b.id
        case .petri(let p): return p.id
        }
    }
}

public struct Microplate: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public let type: PlateType
    public let wells: [String: WellData]

    public init(id: String, type: PlateType, wells: [String: WellData]) {
        self.id = id
        self.type = type
        self.wells = wells
    }
}

public struct DynamicTubeRack: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public let tubes: [WellData]

    public init(id: String, tubes: [WellData]) {
        self.id = id
        self.tubes = tubes
    }
}

public struct LabBottleSetup: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public let volumeMl: Double
    public let wellData: WellData

    public init(id: String, volumeMl: Double, wellData: WellData) {
        self.id = id
        self.volumeMl = volumeMl
        self.wellData = wellData
    }
}

public struct PetriSetup: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public let petris: [PetriDish]

    public init(id: String, petris: [PetriDish]) {
        self.id = id
        self.petris = petris
    }
}

public enum PlateType: String, Codable, Hashable, Sendable, CaseIterable {
    case well12 = "WELL_12"
    case well24 = "WELL_24"
    case well48 = "WELL_48"
    case well96 = "WELL_96"
}

public struct WellData: Codable, Hashable, Sendable, KnownJSONKeysProviding {
    public var name: String
    public var entries: [WellEntry]

    public init(name: String, entries: [WellEntry] = []) {
        self.name = name
        self.entries = entries
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case name, entries
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        self.entries = try c.decodeIfPresent([WellEntry].self, forKey: .entries) ?? []
    }
}

public enum WellEntryType: String, Codable, Hashable, Sendable, CaseIterable {
    case measurement = "MEASUREMENT"
    case observation = "OBSERVATION"
}

public struct WellEntry: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public let timestamp: String
    public let addedBy: String
    public let type: WellEntryType
    public var substanceName: String
    public var amount: Double
    public var unit: String
    public var hardwareSeal: String?
    public var sampleId: String?
    public var substanceType: SubstanceType?

    public init(
        id: String = UUID().uuidString,
        timestamp: String = LabDefteriTarih.simdiDakika(),
        addedBy: String = LabMateDevice.defaultModelName,
        type: WellEntryType,
        substanceName: String,
        amount: Double,
        unit: String,
        hardwareSeal: String? = nil,
        sampleId: String? = nil,
        substanceType: SubstanceType? = nil
    ) {
        self.id = id
        self.timestamp = timestamp
        self.addedBy = addedBy
        self.type = type
        self.substanceName = substanceName
        self.amount = amount
        self.unit = unit
        self.hardwareSeal = hardwareSeal
        self.sampleId = sampleId
        self.substanceType = substanceType
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case timestamp
        case addedBy = "added_by"
        case type
        case substanceName = "substance_name"
        case amount
        case unit
        case hardwareSeal = "hardware_seal"
        case sampleId = "sample_id"
        case substanceType = "substance_type"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }
}

public struct OlcumKaydi: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public let hedef: String
    public let ad: String
    public let deger: String
    public let birim: String
    public let tarih: String
    public let prosedurId: String?
    public let adim: Int?

    public init(
        id: String = UUID().uuidString,
        hedef: String,
        ad: String,
        deger: String,
        birim: String = "",
        tarih: String,
        prosedurId: String? = nil,
        adim: Int? = nil
    ) {
        self.id = id
        self.hedef = hedef
        self.ad = ad
        self.deger = deger
        self.birim = birim
        self.tarih = tarih
        self.prosedurId = prosedurId
        self.adim = adim
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id, hedef, ad, deger, birim, tarih
        case prosedurId = "prosedur_id"
        case adim
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }
}

// MARK: - Petri Models

public protocol HasJsonExtras {
    var extrasId: String { get }
}

public extension HasJsonExtras {
    func setExtra(key: String, value: JSONValue) {
        JsonExtras.put(JsonExtras.PETRI, extrasId, key, value)
    }

    func getExtra() -> [String: JSONValue] {
        JsonExtras.snapshot(JsonExtras.PETRI, extrasId)
    }
}

public enum PetriInoculationType {
    public static let spread = "SPREAD"
    public static let streak = "STREAK"
    public static let splash = "SPLASH"
    public static let denseLawn = "DENSE_LAWN"
    public static let pour = "POUR"
    public static let spot = "SPOT"
    public static let stab = "STAB"
    public static let wellDiffusion = "WELL_DIFFUSION"
    public static let other = "OTHER"

    private static let baslikListesi: [(String, String)] = [
        (spread, "Yayma Ekim"),
        (streak, "Azaltma Ekim"),
        (splash, "Sıçratma Ekim"),
        (denseLawn, "Sık Ekim"),
        (pour, "Dökme Ekim"),
        (spot, "Damlatma / Spot Ekim"),
        (stab, "Delme Ekim"),
        (wellDiffusion, "Kuyucuk Difüzyon (MİK/MBK)"),
        (other, "Diğer")
    ]

    private static let baslikMap: [String: String] = Dictionary(uniqueKeysWithValues: baslikListesi)

    public static func baslik(_ tip: String) -> String {
        baslikMap[tip] ?? "Diğer"
    }

    public static func tumBasliklar() -> [(String, String)] {
        baslikListesi
    }

    public static func tumTipler() -> [String] {
        baslikListesi.map(\.0)
    }
}

public enum PetriIncubationStatus {
    public static let prepared = "PREPARED"
    public static let incubating = "INCUBATING"
    public static let paused = "PAUSED"
    public static let completed = "COMPLETED"
    public static let subcultured = "SUBCULTURED"
    public static let cryoArchived = "CRYO_ARCHIVED"
    public static let contaminated = "CONTAMINATED"

    private static let baslikListesi: [(String, String)] = [
        (prepared, "Hazırlandı"),
        (incubating, "İnkübasyonda"),
        (paused, "Duraklatıldı"),
        (completed, "Tamamlandı"),
        (subcultured, "Pasajlandı"),
        (cryoArchived, "Cryo Stoğa Alındı"),
        (contaminated, "Kontamine")
    ]

    private static let baslikMap: [String: String] = Dictionary(uniqueKeysWithValues: baslikListesi)

    public static func baslik(_ durum: String) -> String {
        baslikMap[durum] ?? durum
    }

    public static func tumBasliklar() -> [(String, String)] {
        baslikListesi
    }

    public static func tumTipler() -> [String] {
        baslikListesi.map(\.0)
    }
}

public struct PetriAgarWell: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding, HasJsonExtras {
    public let id: String
    public var wellCode: String
    public var substanceName: String
    public var concentration: String
    public var volumeUl: Double?
    public var wellDiameterMm: Double
    public var testPurpose: String
    public var zoneDiameterMm: Double?
    public var growthObserved: Bool?
    public var notes: String
    public var loggedToNotebook: Bool

    public var extrasId: String { id }

    public init(
        id: String = UUID().uuidString,
        wellCode: String = "K1",
        substanceName: String = "",
        concentration: String = "",
        volumeUl: Double? = nil,
        wellDiameterMm: Double = 6.0,
        testPurpose: String = "MİK",
        zoneDiameterMm: Double? = nil,
        growthObserved: Bool? = nil,
        notes: String = "",
        loggedToNotebook: Bool = false
    ) {
        self.id = id
        self.wellCode = wellCode
        self.substanceName = substanceName
        self.concentration = concentration
        self.volumeUl = volumeUl
        self.wellDiameterMm = wellDiameterMm
        self.testPurpose = testPurpose
        self.zoneDiameterMm = zoneDiameterMm
        self.growthObserved = growthObserved
        self.notes = notes
        self.loggedToNotebook = loggedToNotebook
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case wellCode = "well_code"
        case substanceName = "substance_name"
        case concentration
        case volumeUl = "volume_ul"
        case wellDiameterMm = "well_diameter_mm"
        case testPurpose = "test_purpose"
        case zoneDiameterMm = "zone_diameter_mm"
        case growthObserved = "growth_observed"
        case notes
        case loggedToNotebook = "logged_to_notebook"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }
}

public struct PetriAntibioticDisc: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding, HasJsonExtras {
    public let id: String
    public var discCode: String
    public var antibioticName: String
    public var dose: String
    public var discDiameterMm: Double
    public var zoneDiameterMm: Double?
    public var interpretation: String?
    public var notes: String
    public var loggedToNotebook: Bool

    public var extrasId: String { id }

    public init(
        id: String = UUID().uuidString,
        discCode: String = "D1",
        antibioticName: String = "",
        dose: String = "",
        discDiameterMm: Double = 6.0,
        zoneDiameterMm: Double? = nil,
        interpretation: String? = nil,
        notes: String = "",
        loggedToNotebook: Bool = false
    ) {
        self.id = id
        self.discCode = discCode
        self.antibioticName = antibioticName
        self.dose = dose
        self.discDiameterMm = discDiameterMm
        self.zoneDiameterMm = zoneDiameterMm
        self.interpretation = interpretation
        self.notes = notes
        self.loggedToNotebook = loggedToNotebook
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id
        case discCode = "disc_code"
        case antibioticName = "antibiotic_name"
        case dose
        case discDiameterMm = "disc_diameter_mm"
        case zoneDiameterMm = "zone_diameter_mm"
        case interpretation
        case notes
        case loggedToNotebook = "logged_to_notebook"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }
}

public struct PetriLineageRef: Codable, Hashable, Sendable, KnownJSONKeysProviding, HasJsonExtras {
    public let petriId: String
    public let petriCode: String
    public let setupFileId: String
    public let setupName: String
    public let experimentId: String
    public let experimentTitle: String
    public let passageNumber: Int
    public let timestamp: Int64

    public var extrasId: String { petriId }

    public init(
        petriId: String = "",
        petriCode: String = "",
        setupFileId: String = "",
        setupName: String = "",
        experimentId: String = "",
        experimentTitle: String = "",
        passageNumber: Int = 1,
        timestamp: Int64 = Int64(Date().timeIntervalSince1970 * 1000.0)
    ) {
        self.petriId = petriId
        self.petriCode = petriCode
        self.setupFileId = setupFileId
        self.setupName = setupName
        self.experimentId = experimentId
        self.experimentTitle = experimentTitle
        self.passageNumber = passageNumber
        self.timestamp = timestamp
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case petriId = "petri_id"
        case petriCode = "petri_code"
        case setupFileId = "setup_file_id"
        case setupName = "setup_name"
        case experimentId = "experiment_id"
        case experimentTitle = "experiment_title"
        case passageNumber = "passage_number"
        case timestamp
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }
}

public struct PetriDish: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding, HasJsonExtras {
    public let id: String
    public var code: String
    public var label: String
    public var inoculationType: String
    public var sampleId: String?
    public var sampleName: String
    public var mediaName: String
    public var mediaInventoryId: String?
    public var incubationTempC: Double?
    public var incubationCondition: String
    public var targetDurationHours: Int
    public var incubationStartMillis: Int64?
    public var incubationEndMillis: Int64?
    public var pausedElapsedMillis: Int64
    public var targetNotificationSent: Bool
    public var status: String
    public var agarWells: [PetriAgarWell]
    public var antibioticDiscs: [PetriAntibioticDisc]
    public var passageNumber: Int
    public var parentRef: PetriLineageRef?
    public var childRefs: [PetriLineageRef]
    public var cryoSampleIds: [String]
    public var colonyCount: Int?
    public var stabCount: Int
    public var morphologyNotes: String
    public var entries: [WellEntry]

    public var extrasId: String { id }

    public init(
        id: String = UUID().uuidString,
        code: String = "P1",
        label: String = "",
        inoculationType: String = "STREAK",
        sampleId: String? = nil,
        sampleName: String = "",
        mediaName: String = "",
        mediaInventoryId: String? = nil,
        incubationTempC: Double? = 37.0,
        incubationCondition: String = "Aerobik",
        targetDurationHours: Int = 24,
        incubationStartMillis: Int64? = nil,
        incubationEndMillis: Int64? = nil,
        pausedElapsedMillis: Int64 = 0,
        targetNotificationSent: Bool = false,
        status: String = "PREPARED",
        agarWells: [PetriAgarWell] = [],
        antibioticDiscs: [PetriAntibioticDisc] = [],
        passageNumber: Int = 1,
        parentRef: PetriLineageRef? = nil,
        childRefs: [PetriLineageRef] = [],
        cryoSampleIds: [String] = [],
        colonyCount: Int? = nil,
        stabCount: Int = 1,
        morphologyNotes: String = "",
        entries: [WellEntry] = []
    ) {
        self.id = id
        self.code = code
        self.label = label
        self.inoculationType = inoculationType
        self.sampleId = sampleId
        self.sampleName = sampleName
        self.mediaName = mediaName
        self.mediaInventoryId = mediaInventoryId
        self.incubationTempC = incubationTempC
        self.incubationCondition = incubationCondition
        self.targetDurationHours = targetDurationHours
        self.incubationStartMillis = incubationStartMillis
        self.incubationEndMillis = incubationEndMillis
        self.pausedElapsedMillis = pausedElapsedMillis
        self.targetNotificationSent = targetNotificationSent
        self.status = status
        self.agarWells = agarWells
        self.antibioticDiscs = antibioticDiscs
        self.passageNumber = passageNumber
        self.parentRef = parentRef
        self.childRefs = childRefs
        self.cryoSampleIds = cryoSampleIds
        self.colonyCount = colonyCount
        self.stabCount = stabCount
        self.morphologyNotes = morphologyNotes
        self.entries = entries
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id, code, label
        case inoculationType = "inoculation_type"
        case sampleId = "sample_id"
        case sampleName = "sample_name"
        case mediaName = "media_name"
        case mediaInventoryId = "media_inventory_id"
        case incubationTempC = "incubation_temp_c"
        case incubationCondition = "incubation_condition"
        case targetDurationHours = "target_duration_hours"
        case incubationStartMillis = "incubation_start_millis"
        case incubationEndMillis = "incubation_end_millis"
        case pausedElapsedMillis = "paused_elapsed_millis"
        case targetNotificationSent = "target_notification_sent"
        case status
        case agarWells = "agar_wells"
        case antibioticDiscs = "antibiotic_discs"
        case passageNumber = "passage_number"
        case parentRef = "parent_ref"
        case childRefs = "child_refs"
        case cryoSampleIds = "cryo_sample_ids"
        case colonyCount = "colony_count"
        case stabCount = "stab_count"
        case morphologyNotes = "morphology_notes"
        case entries
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }
}

// MARK: - DeneyAdimi

public struct DeneyAdimi: Codable, Identifiable, Hashable, Sendable, KnownJSONKeysProviding {
    public let id: String
    public let timestamp: Int64
    public var metin: String
    public var kaynak: String
    public var setupFileId: String
    public var petriId: String

    public init(
        id: String = UUID().uuidString,
        timestamp: Int64 = Int64(Date().timeIntervalSince1970 * 1000.0),
        metin: String = "",
        kaynak: String = "",
        setupFileId: String = "",
        petriId: String = ""
    ) {
        self.id = id
        self.timestamp = timestamp
        self.metin = metin
        self.kaynak = kaynak
        self.setupFileId = setupFileId
        self.petriId = petriId
    }

    public enum CodingKeys: String, CodingKey, CaseIterable {
        case id, timestamp, metin, kaynak
        case setupFileId = "setup_file_id"
        case petriId = "petri_id"
    }

    public static var knownJSONKeys: Set<String> { Set(CodingKeys.allCases.map(\.rawValue)) }
}

public enum DeneyAdimKaynagi {
    public static let petriZon = "PETRI_ZON"
    public static let petriPasaj = "PETRI_PASAJ"
    public static let petriCryo = "PETRI_CRYO"
}
