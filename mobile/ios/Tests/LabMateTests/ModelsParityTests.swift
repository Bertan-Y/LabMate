import Foundation
import XCTest

import LabMateCore

final class ModelsParityTests: XCTestCase {
    override func setUp() {
        super.setUp()
        JsonExtras.clearAll()
        AdimlarRawStore.clear()
    }

    override func tearDown() {
        JsonExtras.clearAll()
        AdimlarRawStore.clear()
        super.tearDown()
    }

    private func roundTrip<T: Codable & Equatable>(_ value: T) throws -> T {
        let data = try JSONEncoder().encode(value)
        return try JSONDecoder().decode(T.self, from: data)
    }

    private func encodeObject<T: Encodable>(_ value: T) throws -> [String: JSONValue] {
        let data = try JSONEncoder().encode(value)
        return try JSONValue.parseObject(from: data)
    }

    private func decodeProject(_ raw: String) throws -> Project {
        try JSONDecoder().decode(Project.self, from: Data(raw.utf8))
    }

    // MARK: - JSON Round-Trip

    func testProjectJSONRoundTrip() throws {
        let todo = TodoItem(
            id: "t-1",
            task: "Görev",
            description: "Açıklama",
            done: false,
            date: "22.11.2026",
            dueDate: "23.11.2026",
            assignee: "Ali",
            assignedTo: ["Ali"],
            completedBy: "",
            reminders: ["09:00"],
            attachedProcedures: ["pr-1"],
            attachments: ["a.pdf"],
            experimentId: "e-1",
            planDate: "24.11.2026",
            taskStatus: "PLANNED",
            createdBy: "Ali",
            cancelledBy: ""
        )
        let step = ProcedureStep(
            type: "WAIT",
            action: "Bekle",
            durationSeconds: 60,
            description: "İnkübasyon",
            substanceType: .liquid,
            amount: "1",
            measuredValue: "7.4",
            unit: "pH"
        )
        let note = NotebookEntry(
            id: "n-1",
            timestamp: "22.11.2026 14:30:05",
            note: "Not",
            yapanlar: ["Ali"],
            images: ["img.png"],
            procedures: ["pr-1"],
            attachedSetups: ["f-1"],
            attachedSamples: ["s-1"],
            reviews: [PeerReview(reviewer: "Veli", comment: "OK", approved: true, timestamp: "22.11.2026 14:35:00")],
            protocolSteps: [step],
            citations: ["ref": "https://example.com"],
            isEmergency: true,
            experimentId: "e-1"
        )
        let ingredient = Ingredient(
            isim: "Etil Alkol",
            miktar: "70",
            birim: "%",
            inventoryId: "env-1",
            aciklama: "Dezenfeksiyon",
            derisimBirimi: "%",
            hazirlamaHacmiMl: 100,
            molAgirligi: 46.07
        )
        let timer = TimerStep(id: "tm-1", label: "Bekle", durationSeconds: 120)
        let procedure = Procedure(
            id: "pr-1",
            ad: "Sterilizasyon",
            malzemeler: [ingredient],
            beklemeler: [timer],
            adimlar: "1. Hazırla\n2. Uygula",
            protocolSteps: [step],
            experimentId: "e-1",
            sourceExperimentName: "Kaynak"
        )
        let lineage = PetriLineageRef(
            petriId: "petri-1",
            petriCode: "P1",
            setupFileId: "f-1",
            setupName: "Düzenek",
            experimentId: "e-1",
            experimentTitle: "Deney",
            passageNumber: 2,
            timestamp: 1_700_000_000_000
        )
        let sample = SampleMaster(
            id: "s-1",
            description: "Örnek A",
            sampleCode: "SMP-1",
            location: "Buzdolabı",
            date: "22.11.2026 14:30",
            collector: "Ali",
            amount: 10,
            initialAmount: 12,
            currentAmount: 10,
            unit: "mL",
            storageEnvironment: "-80",
            type: "hücre",
            needsProcessing: true,
            processNote: "Not",
            isCryo: true,
            cryoprotectant: "DMSO",
            vialCount: 4,
            passageNumber: 2,
            sourcePetriRef: lineage,
            parentSampleId: "s-0",
            measurements: ["pH": "7.4"]
        )
        let deviation = ProtokolSapmasi(
            id: "sp-1",
            zaman: "22.11.2026 14:40",
            adimIndex: 1,
            adimMetni: "Adım",
            kategori: "SURE",
            planlanan: "60 dk",
            gerceklesen: "70 dk",
            aciklama: "Sapma",
            ciddiyet: "ORTA",
            yazar: "Ali"
        )
        let experimentStep = DeneyAdimi(
            id: "ad-1",
            timestamp: 1_700_000_000_000,
            metin: "Kayıt",
            kaynak: DeneyAdimKaynagi.petriZon,
            setupFileId: "f-1",
            petriId: "petri-1"
        )
        let experiment = Experiment(
            id: "e-1",
            ad: "Deney 1",
            baslangicZamani: "22.11.2026 14:30",
            planlananBitis: "22.11.2026 16:30",
            durum: .active,
            arastirmacilar: ["Ali", "Veli"],
            sampleIds: ["s-1"],
            procedureIds: ["pr-1"],
            setupIds: ["f-1"],
            ornekKodlari: ["s-1": "SMP-1"],
            sapmalar: [deviation],
            sorumlu: "Ali",
            adimlar: [experimentStep]
        )
        let inventory = InventoryItem(
            id: "inv-1",
            name: "Etanol",
            currentAmount: 100,
            unit: "mL",
            expiryDate: "2027-01-01",
            storageCondition: "Oda",
            location: "Raf A",
            extraInfo: "Not",
            alertThreshold: 10
        )
        let project = Project(
            id: "p-1",
            ad: "Proje",
            baslangic: "22.11.2026 14:30",
            todoList: [todo],
            labNotebook: [note],
            procedures: [procedure],
            logs: ["log"],
            syncEnabled: true,
            driveId: "drv-1",
            ortaklar: ["Ali"],
            samples: [sample],
            inventory: [inventory],
            ownerEmail: "ali@example.com",
            experiments: [experiment],
            updatedAt: "22.11.2026 14:31",
            atanabilirKisiler: ["Ali"],
            sharedDriveFolderId: "folder-1"
        )

        XCTAssertEqual(try roundTrip(project), project)
    }

    func testTodoItemJSONRoundTrip() throws {
        let item = TodoItem(
            id: "t-1",
            task: "Görev",
            description: "Açıklama",
            done: true,
            date: "22.11.2026",
            dueDate: "23.11.2026",
            assignee: "Ali, Veli",
            assignedTo: ["Ali", "Veli"],
            completedBy: "Ali",
            reminders: ["09:00"],
            attachedProcedures: ["pr-1"],
            attachments: ["a.pdf"],
            experimentId: "e-1",
            planDate: "24.11.2026",
            taskStatus: "DONE",
            createdBy: "Ali",
            cancelledBy: "Veli",
            postponeRequest: PostponeRequest(
                id: "pp-1",
                requestedBy: "Ali",
                previousDate: "22.11.2026",
                requestedDate: "23.11.2026",
                reason: "Bekleme",
                approver: "Veli",
                status: "APPROVED",
                decidedBy: "Veli",
                decidedAt: "22.11.2026 15:00"
            )
        )
        XCTAssertEqual(try roundTrip(item), item)
    }

    func testNotebookEntryJSONRoundTrip() throws {
        let entry = NotebookEntry(
            id: "n-1",
            timestamp: "22.11.2026 14:30:05",
            note: "Gözlem",
            yapanlar: ["Ali"],
            images: ["img.png"],
            procedures: ["pr-1"],
            attachedSetups: ["f-1"],
            attachedSamples: ["s-1"],
            reviews: [PeerReview(reviewer: "Veli", comment: "Onay", approved: true, timestamp: "22.11.2026 14:35:00")],
            protocolSteps: [ProcedureStep(type: "ACTION", action: "Karıştır")],
            citations: ["doi": "10.1000/test"],
            isEmergency: true,
            experimentId: "e-1"
        )
        XCTAssertEqual(try roundTrip(entry), entry)
    }

    func testProcedureJSONRoundTrip() throws {
        let procedure = Procedure(
            id: "pr-1",
            ad: "Protokol",
            malzemeler: [Ingredient(isim: "Su", miktar: "1", birim: "L")],
            beklemeler: [TimerStep(id: "tm-1", label: "Bekle", durationSeconds: 60)],
            adimlar: "Adım 1\nAdım 2",
            protocolSteps: [
                ProcedureStep(type: "ACTION", action: "Karıştır", description: "Homojenize et"),
                ProcedureStep(type: "WAIT", durationSeconds: 60, description: "İnkübasyon")
            ],
            experimentId: "e-1",
            sourceExperimentName: "Kaynak Deney"
        )
        XCTAssertEqual(try roundTrip(procedure), procedure)
    }

    func testSampleMasterJSONRoundTrip() throws {
        let sample = SampleMaster(
            id: "s-1",
            description: "Örnek A",
            sampleCode: "SMP-1",
            location: "Buzdolabı",
            date: "22.11.2026 14:30",
            collector: "Ali",
            amount: 10,
            initialAmount: 12,
            currentAmount: 10,
            unit: "mL",
            storageEnvironment: "-80",
            type: "hücre",
            needsProcessing: true,
            processNote: "Not",
            isCryo: true,
            cryoprotectant: "DMSO",
            vialCount: 4,
            passageNumber: 2,
            parentSampleId: "s-0",
            measurements: ["pH": "7.4"]
        )
        XCTAssertEqual(try roundTrip(sample), sample)
    }

    func testExperimentJSONRoundTrip() throws {
        let experiment = Experiment(
            id: "e-1",
            ad: "Deney",
            baslangicZamani: "22.11.2026 14:30",
            planlananBitis: "22.11.2026 16:30",
            durum: .finished,
            arastirmacilar: ["Ali"],
            sampleIds: ["s-1"],
            procedureIds: ["pr-1"],
            setupIds: ["f-1"],
            ornekKodlari: ["s-1": "SMP-1"],
            sapmalar: [ProtokolSapmasi(id: "sp-1", zaman: "22.11.2026 14:40", kategori: "SURE", aciklama: "Sapma")],
            sorumlu: "Ali",
            adimlar: [DeneyAdimi(id: "ad-1", timestamp: 1_700_000_000_000, metin: "Kayıt")]
        )
        XCTAssertEqual(try roundTrip(experiment), experiment)
    }

    func testInventoryItemJSONRoundTrip() throws {
        let item = InventoryItem(
            id: "inv-1",
            name: "Etanol",
            currentAmount: 100,
            unit: "mL",
            expiryDate: "2027-01-01",
            storageCondition: "Oda",
            location: "Raf A",
            extraInfo: "Not",
            alertThreshold: 10
        )
        XCTAssertEqual(try roundTrip(item), item)
    }

    // MARK: - Legacy / Dual Keys

    func testLegacyAndroidListKeysStillDecode() throws {
        let raw = """
        {
          "id": "p-legacy",
          "ad": "Eski Android",
          "lab_notebook": [{"id": "n-1", "note": "Eski not", "timestamp": "01.10.2026 09:00"}],
          "procedures": [{"id": "pr-1", "ad": "Eski prosedür", "adimlar": "satır-1"}],
          "samples": [{"id": "s-1", "ad": "Örnek", "kod": "S1"}],
          "experiments": [{"id": "e-1", "ad": "Deney"}]
        }
        """
        let project = try decodeProject(raw)
        XCTAssertEqual(project.labNotebook.count, 1)
        XCTAssertEqual(project.labNotebook[0].note, "Eski not")
        XCTAssertEqual(project.procedures.count, 1)
        XCTAssertEqual(project.procedures[0].ad, "Eski prosedür")
        XCTAssertEqual(project.procedures[0].adimlar, "satır-1")
        XCTAssertEqual(project.samples.count, 1)
        XCTAssertEqual(project.samples[0].sampleCode, "S1")
        XCTAssertEqual(project.experiments.count, 1)
        XCTAssertEqual(project.experiments[0].ad, "Deney")
    }

    func testPreParseNormalizePrefersDesktopDualKeys() {
        var root: [String: JSONValue] = [
            "id": .string("p-conflict"),
            "ad": .string("Çakışma"),
            "lab_defteri": .array([.object(["id": .string("n-d"), "icerik": .string("masaustu-not")])]),
            "lab_notebook": .array([.object(["id": .string("n-a"), "note": .string("android-not")])]),
            "prosedur_listesi": .array([.object(["id": .string("pr-d"), "ad": .string("Masaüstü")])]),
            "procedures": .array([.object(["id": .string("pr-a"), "ad": .string("Android")])]),
            "ornekler": .array([.object(["id": .string("s-d"), "ad": .string("Masaüstü")])]),
            "samples": .array([.object(["id": .string("s-a"), "ad": .string("Android")])]),
            "deneyler": .array([.object(["id": .string("e-d"), "ad": .string("Masaüstü")])]),
            "experiments": .array([.object(["id": .string("e-a"), "ad": .string("Android")])])
        ]

        DesktopBridge.preParseNormalize(&root)

        XCTAssertNil(root["lab_notebook"])
        XCTAssertNil(root["procedures"])
        XCTAssertNil(root["samples"])
        XCTAssertNil(root["experiments"])
        XCTAssertEqual(root["lab_defteri"]?.arrayValue?.first?.objectValue?["id"]?.stringValue, "n-d")
        XCTAssertEqual(root["prosedur_listesi"]?.arrayValue?.first?.objectValue?["id"]?.stringValue, "pr-d")
        XCTAssertEqual(root["ornekler"]?.arrayValue?.first?.objectValue?["id"]?.stringValue, "s-d")
        XCTAssertEqual(root["deneyler"]?.arrayValue?.first?.objectValue?["id"]?.stringValue, "e-d")
    }

    func testApplyDesktopWriteBridgesProducesExpectedKeyAliases() throws {
        var serialized: [String: JSONValue] = [
            "lab_defteri": .array([
                .object([
                    "id": .string("n1"),
                    "note": .string("Not"),
                    "timestamp": .string("22.11.2026 14:30:05")
                ])
            ]),
            "prosedur_listesi": .array([
                .object([
                    "id": .string("pr1"),
                    "ad": .string("Protokol"),
                    "protocol_steps": .array([]),
                    "adimlar": .string("Adım 1")
                ])
            ]),
            "ornekler": .array([
                .object([
                    "id": .string("s1"),
                    "ad": .string("Örnek"),
                    "kod": .string("S1")
                ])
            ]),
            "deneyler": .array([
                .object([
                    "id": .string("e1"),
                    "ad": .string("Deney")
                ])
            ])
        ]

        DesktopBridge.applyDesktopWriteBridges(&serialized)

        let note = try XCTUnwrap(serialized["lab_defteri"]?.arrayValue?.first?.objectValue)
        XCTAssertEqual(note["icerik"]?.stringValue, "Not")
        XCTAssertEqual(note["tarih"]?.stringValue, "22.11.2026 14:30:05")
        XCTAssertEqual(note["timestamp"]?.stringValue, "22.11.2026 14:30:05")

        let procedure = try XCTUnwrap(serialized["prosedur_listesi"]?.arrayValue?.first?.objectValue)
        XCTAssertNotNil(procedure["son_guncelleme"])
        XCTAssertNotNil(procedure["updated_at"])
        XCTAssertEqual(procedure["icerik"]?.stringValue, "Adım 1")
        XCTAssertNotNil(procedure["malzemeler"]?.arrayValue)

        let sample = try XCTUnwrap(serialized["samples"]?.arrayValue?.first?.objectValue)
        XCTAssertEqual(sample["id"]?.stringValue, "s1")
        XCTAssertEqual(sample["description"]?.stringValue, "Örnek")
        XCTAssertEqual(sample["sample_code"]?.stringValue, "S1")

        let experiment = try XCTUnwrap(serialized["experiments"]?.arrayValue?.first?.objectValue)
        XCTAssertEqual(experiment["id"]?.stringValue, "e1")

        // Masaüstü anahtarları tek yazım anahtarıdır; eski Android anahtarı üretilmez.
        XCTAssertNil(serialized["lab_notebook"])
        XCTAssertNil(serialized["procedures"])
    }

    func testDesktopBridgePreParseNormalizeBridgesNotebookFields() throws {
        var root: [String: JSONValue] = [
            "id": .string("p-note"),
            "ad": .string("Not Köprüsü"),
            "lab_defteri": .array([
                .object([
                    "id": .string("n1"),
                    "icerik": .string("Masaüstü notu"),
                    "tarih": .string("22.11.2026 14:30"),
                    "kimler": .string("Ali, Veli"),
                    "bagli_deney_id": .string("e-1"),
                    "ekler": .array([.object(["type": .string("image"), "path": .string("a.png")])])
                ])
            ])
        ]

        DesktopBridge.preParseNormalize(&root)

        let note = try XCTUnwrap(root["lab_defteri"]?.arrayValue?.first?.objectValue)
        XCTAssertEqual(note["note"]?.stringValue, "Masaüstü notu")
        XCTAssertEqual(note["timestamp"]?.stringValue, "22.11.2026 14:30:00")
        XCTAssertEqual(note["yapanlar"]?.arrayValue?.compactMap(\.stringValue), ["Ali", "Veli"])
        XCTAssertEqual(note["experiment_id"]?.stringValue, "e-1")
        XCTAssertEqual(note["images"]?.arrayValue?.compactMap(\.stringValue), ["a.png"])
    }

    // MARK: - Unknown Fields

    func testCaptureUnknownFieldsPreservesNestedAndRootExtrasOnMerge() throws {
        let raw = """
        {
          "id": "p-2",
          "ad": "Ic Ice",
          "uyeler": ["Ali", "Veli"],
          "islem_gecmisi": {"kayit": 2},
          "todo_list": [
            {"id": "t-1", "task": "Gozlem", "masaustu_oncelik": "yuksek", "renk": "kirmizi"},
            {"id": "t-2", "task": "Temizlik"}
          ],
          "lab_notebook": [
            {"id": "n-1", "note": "Birinci kayit", "masaustu_kaynak": "kagit"},
            {"id": "n-2", "note": "Ikinci kayit"}
          ],
          "procedures": [
            {"id": "pr-1", "ad": "Santrifuj", "masaustu_adim": 3}
          ],
          "samples": [
            {"id": "s-1", "ad": "Ornek-A", "kod": "S1", "masaustu_raf": "B2"}
          ],
          "experiments": [
            {"id": "e-1", "ad": "Deney-1", "masaustu_not": "eski"}
          ],
          "inventory": [
            {"id": "inv-1", "name": "Pipet", "current_amount": 5, "unit": "adet", "masaustu_seri": "PX-9"}
          ]
        }
        """
        var project = try decodeProject(raw)
        captureUnknownFields(project: project, rawJson: raw)

        XCTAssertEqual(JsonExtras.snapshot(JsonExtras.TODO, "t-1")["masaustu_oncelik"], .string("yuksek"))
        XCTAssertEqual(JsonExtras.snapshot(JsonExtras.TODO, "t-1")["renk"], .string("kirmizi"))
        XCTAssertNil(JsonExtras.snapshot(JsonExtras.TODO, "t-1")["task"])
        XCTAssertTrue(JsonExtras.snapshot(JsonExtras.TODO, "t-2").isEmpty)
        XCTAssertEqual(JsonExtras.snapshot(JsonExtras.NOTE, "n-1")["masaustu_kaynak"], .string("kagit"))
        XCTAssertEqual(JsonExtras.snapshot(JsonExtras.PROCEDURE, "pr-1")["masaustu_adim"], .number(3))
        XCTAssertEqual(JsonExtras.snapshot(JsonExtras.SAMPLE, "s-1")["masaustu_raf"], .string("B2"))
        XCTAssertEqual(JsonExtras.snapshot(JsonExtras.EXPERIMENT, "e-1")["masaustu_not"], .string("eski"))
        XCTAssertEqual(JsonExtras.snapshot(JsonExtras.INVENTORY, "inv-1")["masaustu_seri"], .string("PX-9"))
        XCTAssertEqual(project.getExtra()["uyeler"], .array([.string("Ali"), .string("Veli")]))
        XCTAssertEqual(project.getExtra()["islem_gecmisi"], .object(["kayit": .number(2)]))

        project.todoList[0].task = "Gozlem (guncel)"
        var serialized = try encodeObject(project)
        let merged = mergeUnknownFields(project: project, serialized: &serialized)

        let todos = try XCTUnwrap(merged["todo_list"]?.arrayValue)
        XCTAssertEqual(todos.count, 2)
        XCTAssertEqual(todos[0].objectValue?["task"]?.stringValue, "Gozlem (guncel)")
        XCTAssertEqual(todos[0].objectValue?["masaustu_oncelik"], .string("yuksek"))
        XCTAssertEqual(todos[0].objectValue?["renk"], .string("kirmizi"))
        XCTAssertNil(todos[1].objectValue?["masaustu_oncelik"])

        XCTAssertEqual(merged["lab_defteri"]?.arrayValue?.first?.objectValue?["masaustu_kaynak"], .string("kagit"))
        XCTAssertEqual(merged["prosedur_listesi"]?.arrayValue?.first?.objectValue?["masaustu_adim"], .number(3))
        XCTAssertEqual(merged["samples"]?.arrayValue?.first?.objectValue?["masaustu_raf"], .string("B2"))
        XCTAssertEqual(merged["experiments"]?.arrayValue?.first?.objectValue?["masaustu_not"], .string("eski"))
        XCTAssertEqual(merged["inventory"]?.arrayValue?.first?.objectValue?["masaustu_seri"], .string("PX-9"))
        XCTAssertEqual(merged["uyeler"], .array([.string("Ali"), .string("Veli")]))
        XCTAssertEqual(merged["islem_gecmisi"], .object(["kayit": .number(2)]))
    }

    func testCaptureUnknownFieldsIgnoresInvalidJSON() {
        let project = Project(id: "p-bad", ad: "Bozuk")
        captureUnknownFields(project: project, rawJson: "bozuk-json{")
        XCTAssertTrue(project.getExtra().isEmpty)
    }

    // MARK: - Migrated Inventory Strip

    func testStripMigratedInventoryRemovesInventoryWhenMigrated() throws {
        let project = Project(
            id: "p-mig",
            ad: "Migrated",
            inventory: [InventoryItem(id: "inv-1", name: "Etanol", currentAmount: 100, unit: "mL")],
            envanterMigrated: true
        )
        var serialized = try encodeObject(project)
        serialized["envanter"] = .array([])

        let stripped = stripMigratedInventory(project: project, serialized: &serialized)

        XCTAssertNil(stripped["inventory"])
        XCTAssertNil(stripped["envanter"])
        XCTAssertEqual(stripped["envanter_migrated"]?.boolValue, true)
        XCTAssertEqual(project.inventory.count, 1)
    }

    func testStripMigratedInventoryKeepsInventoryWhenNotMigrated() throws {
        let project = Project(
            id: "p-nomig",
            ad: "Normal",
            inventory: [InventoryItem(id: "inv-1", name: "Metanol", currentAmount: 50, unit: "mL")],
            envanterMigrated: false
        )
        var serialized = try encodeObject(project)
        let stripped = stripMigratedInventory(project: project, serialized: &serialized)

        XCTAssertEqual(stripped["inventory"]?.arrayValue?.count, 1)
        XCTAssertEqual(stripped["envanter_migrated"]?.boolValue, false)
    }

    func testStripMigratedInventoryPreservesExtras() throws {
        let project = Project(
            id: "p-extras",
            ad: "Extras",
            inventory: [InventoryItem(id: "inv-1", name: "Aseton", currentAmount: 10, unit: "L")],
            envanterMigrated: true
        )
        project.setExtra(key: "masaustu_alani", value: .string("deger"))

        var serialized = try encodeObject(project)
        let merged = mergeUnknownFields(project: project, serialized: &serialized)
        var mutable = merged
        let stripped = stripMigratedInventory(project: project, serialized: &mutable)

        XCTAssertNil(stripped["inventory"])
        XCTAssertEqual(stripped["ad"]?.stringValue, "Extras")
        XCTAssertEqual(stripped["masaustu_alani"]?.stringValue, "deger")
        XCTAssertEqual(stripped["envanter_migrated"]?.boolValue, true)
    }

    // MARK: - LabDefteriTarih

    func testLabDefteriTarihParsesAndNormalizesSupportedFormats() throws {
        let parsedA = try XCTUnwrap(LabDefteriTarih.coz("22.11.2026 14:30"))
        let parsedB = try XCTUnwrap(LabDefteriTarih.coz("2026-11-22 14:30:00"))
        XCTAssertEqual(parsedA.timeIntervalSince1970, parsedB.timeIntervalSince1970, accuracy: 0.001)

        let isoFractional = try XCTUnwrap(LabDefteriTarih.coz("2026-11-22T14:30:05.123Z"))
        let canonical = try XCTUnwrap(LabDefteriTarih.coz("22.11.2026 14:30:05"))
        XCTAssertEqual(isoFractional.timeIntervalSince1970, canonical.timeIntervalSince1970, accuracy: 0.001)

        let dateOnlyA = try XCTUnwrap(LabDefteriTarih.coz("2026-11-22"))
        let dateOnlyB = try XCTUnwrap(LabDefteriTarih.coz("22.11.2026"))
        XCTAssertEqual(dateOnlyA.timeIntervalSince1970, dateOnlyB.timeIntervalSince1970, accuracy: 0.001)

        XCTAssertNil(LabDefteriTarih.coz(nil))
        XCTAssertNil(LabDefteriTarih.coz(""))
        XCTAssertNil(LabDefteriTarih.coz("   "))
        XCTAssertNil(LabDefteriTarih.coz("gecersiz-tarih"))

        XCTAssertEqual(LabDefteriTarih.normalize("22.11.2026 14:30"), "22.11.2026 14:30:00")
        XCTAssertEqual(LabDefteriTarih.normalize("22/11/2026 14:30"), "22.11.2026 14:30:00")
        XCTAssertEqual(LabDefteriTarih.normalize("2026-11-22T14:30:05.123Z"), "22.11.2026 14:30:05")
        XCTAssertEqual(LabDefteriTarih.normalize("2026-11-22"), "22.11.2026 00:00:00")
        XCTAssertEqual(LabDefteriTarih.normalize("  gecersiz  "), "gecersiz")
        XCTAssertEqual(LabDefteriTarih.normalize(nil), "")
    }

    func testLabDefteriTarihSortsNewestFirst() {
        let notes = [
            NotebookEntry(id: "eski", timestamp: "20.11.2026 08:15", note: "Eski"),
            NotebookEntry(id: "gecersiz", timestamp: "bilinmiyor", note: "Bilinmiyor"),
            NotebookEntry(id: "en-yeni", timestamp: "2026-11-22T14:30:05.123Z", note: "Yeni"),
            NotebookEntry(id: "orta", timestamp: "21/11/2026 12:00", note: "Orta")
        ]

        let sorted = LabDefteriTarih.siralaEnYeniUstte(notes)
        XCTAssertEqual(sorted.map(\.id), ["en-yeni", "orta", "eski", "gecersiz"])
    }

    func testProjectNormalizeCanonicalizesAndSortsNotebookChronologically() {
        var project = Project(
            id: "p-tarih",
            ad: "Tarih Test",
            labNotebook: [
                NotebookEntry(id: "n3", timestamp: "2026-11-22T14:30:05.123Z", note: "Üçüncü"),
                NotebookEntry(id: "n1", timestamp: "20.11.2026 08:15", note: "Birinci"),
                NotebookEntry(id: "n2", timestamp: "21/11/2026 12:00", note: "İkinci")
            ]
        )

        project.normalize()

        XCTAssertEqual(project.labNotebook.map(\.id), ["n1", "n2", "n3"])
        XCTAssertEqual(
            project.labNotebook.map(\.timestamp),
            ["20.11.2026 08:15:00", "21.11.2026 12:00:00", "22.11.2026 14:30:05"]
        )
    }

    func testDesktopBridgeTransfersNotebookDatesCanonically() throws {
        var root: [String: JSONValue] = [
            "id": .string("p-bridge-tarih"),
            "ad": .string("Bridge Tarih"),
            "lab_defteri": .array([
                .object([
                    "id": .string("n-tr"),
                    "tarih": .string("22.11.2026 14:30"),
                    "icerik": .string("TR noktalı not")
                ]),
                .object([
                    "id": .string("n-iso"),
                    "timestamp": .string("21/11/2026 09:15"),
                    "icerik": .string("Slashlı not")
                ])
            ])
        ]

        DesktopBridge.preParseNormalize(&root)
        let notes = try XCTUnwrap(root["lab_defteri"]?.arrayValue)
        XCTAssertEqual(notes[0].objectValue?["tarih"]?.stringValue, "22.11.2026 14:30:00")
        XCTAssertEqual(notes[0].objectValue?["timestamp"]?.stringValue, "22.11.2026 14:30:00")
        XCTAssertEqual(notes[1].objectValue?["timestamp"]?.stringValue, "21.11.2026 09:15:00")

        let data = try JSONValue.encodeObject(root)
        var project = try JSONDecoder().decode(Project.self, from: data)
        project.normalize()
        XCTAssertEqual(project.labNotebook.map(\.id), ["n-iso", "n-tr"])
        XCTAssertEqual(project.labNotebook.map(\.timestamp), ["21.11.2026 09:15:00", "22.11.2026 14:30:00"])

        var serialized = try encodeObject(project)
        DesktopBridge.applyDesktopWriteBridges(&serialized)
        let written = try XCTUnwrap(serialized["lab_defteri"]?.arrayValue)
        XCTAssertEqual(written[0].objectValue?["tarih"]?.stringValue, "21.11.2026 09:15:00")
        XCTAssertEqual(written[0].objectValue?["timestamp"]?.stringValue, "21.11.2026 09:15:00")
        XCTAssertEqual(written[1].objectValue?["tarih"]?.stringValue, "22.11.2026 14:30:00")
        XCTAssertEqual(written[1].objectValue?["timestamp"]?.stringValue, "22.11.2026 14:30:00")
    }

    // MARK: - ProjeSirala

    func testProjeSiralaParsesDatesAndOrdersByStartDate() throws {
        let earlyISO = try XCTUnwrap(ProjeSirala.baslangicCoz("2024-03-15"))
        let nextDay = try XCTUnwrap(ProjeSirala.baslangicCoz("2024-03-16"))
        XCTAssertGreaterThan(nextDay, earlyISO)

        let early = try XCTUnwrap(ProjeSirala.baslangicCoz("2024-03-15 09:30"))
        let middle = try XCTUnwrap(ProjeSirala.baslangicCoz("2024-03-15T09:30:30"))
        let late = try XCTUnwrap(ProjeSirala.baslangicCoz("2024-03-15 09:30:59"))
        XCTAssertGreaterThan(middle, early)
        XCTAssertGreaterThan(late, middle)

        XCTAssertNil(ProjeSirala.baslangicCoz(nil))
        XCTAssertNil(ProjeSirala.baslangicCoz(""))
        XCTAssertNil(ProjeSirala.baslangicCoz("   "))
        XCTAssertNil(ProjeSirala.baslangicCoz("baslangic yok"))
        XCTAssertNil(ProjeSirala.baslangicCoz("31.02.2024"))
        XCTAssertNil(ProjeSirala.baslangicCoz("2024-13-01"))
        XCTAssertNil(ProjeSirala.baslangicCoz("15.03.24"))
        XCTAssertNotNil(ProjeSirala.baslangicCoz("2024-03-15"))

        XCTAssertEqual(
            ProjeSirala.baslangicCoz("2024-05-10"),
            ProjeSirala.baslangicCoz("10.05.2024")
        )
    }

    func testProjeSiralaUsesMTimeForEqualStartDatesAndToleratesInvalidDates() {
        let iso = project(id: "iso", baslangic: "2024-05-10")
        let tr = project(id: "tr", baslangic: "10.05.2024")
        let tieBreak = ProjeSirala.sirala([
            ProjeSirala.Kayit(proje: iso, dosyaMtime: 10),
            ProjeSirala.Kayit(proje: tr, dosyaMtime: 20)
        ])
        XCTAssertEqual(tieBreak.map(\.id), ["tr", "iso"])

        let valid = project(id: "gecerli", baslangic: "2024-01-01")
        let brokenNew = project(id: "bozukGenc", baslangic: "bozuk baslangic")
        let emptyOld = project(id: "bosEski", baslangic: "")
        let invalidFallback = ProjeSirala.sirala([
            ProjeSirala.Kayit(proje: emptyOld, dosyaMtime: 100),
            ProjeSirala.Kayit(proje: valid, dosyaMtime: 50),
            ProjeSirala.Kayit(proje: brokenNew, dosyaMtime: 300)
        ])
        XCTAssertEqual(invalidFallback.map(\.id), ["gecerli", "bozukGenc", "bosEski"])

        let sameTimeOld = project(id: "eskiDosya", baslangic: "10.05.2024 12:00")
        let sameTimeNew = project(id: "yeniDosya", baslangic: "10.05.2024 12:00")
        let mtimeSorted = ProjeSirala.sirala([
            ProjeSirala.Kayit(proje: sameTimeOld, dosyaMtime: 100),
            ProjeSirala.Kayit(proje: sameTimeNew, dosyaMtime: 500)
        ])
        XCTAssertEqual(mtimeSorted.map(\.id), ["yeniDosya", "eskiDosya"])
    }

    func testProjeSiralaPutsUnreadableProjectsLast() {
        let locked = project(id: "kilitli", baslangic: "31.12.2099 23:59", readable: false)
        let newest = project(id: "yeni", baslangic: "01.01.2025")
        let oldest = project(id: "eski", baslangic: "01.01.2020")

        let result = ProjeSirala.sirala([
            ProjeSirala.Kayit(proje: locked, dosyaMtime: 9_999_999),
            ProjeSirala.Kayit(proje: oldest, dosyaMtime: 0),
            ProjeSirala.Kayit(proje: newest, dosyaMtime: 5)
        ])
        XCTAssertEqual(result.map(\.id), ["yeni", "eski", "kilitli"])

        let unreadableDesktop = project(id: "kilitMasaustu", baslangic: "", readable: false)
        let brokenJSON = project(id: "kirikJson", baslangic: "", readable: false)
        let unreadableSorted = ProjeSirala.sirala([
            ProjeSirala.Kayit(proje: brokenJSON, dosyaMtime: 10),
            ProjeSirala.Kayit(proje: unreadableDesktop, dosyaMtime: 90)
        ])
        XCTAssertEqual(unreadableSorted.map(\.id), ["kilitMasaustu", "kirikJson"])
    }

    func testProjeSiralaSortsMixedFormatsDescending() {
        let result = ProjeSirala.projeSirala([
            project(id: "yilbasi", baslangic: "31.12.2023 23:59"),
            project(id: "subat", baslangic: "01.02.2024 10:00"),
            project(id: "ocak", baslangic: "2024-01-05"),
            project(id: "mart", baslangic: "2024-03-15")
        ])
        XCTAssertEqual(result.map(\.id), ["mart", "subat", "ocak", "yilbasi"])

        let unreadable = project(id: "okunamayan", baslangic: "2025-06-01", readable: false)
        let readable = project(id: "okunabilir", baslangic: "2019-06-01")
        let readableFirst = ProjeSirala.projeSirala([unreadable, readable])
        XCTAssertEqual(readableFirst.map(\.id), ["okunabilir", "okunamayan"])
    }

    private func project(id: String, baslangic: String, readable: Bool = true) -> Project {
        Project(
            id: id,
            ad: id,
            baslangic: baslangic,
            loadError: readable ? nil : "Veri Bozulması Hatası"
        )
    }
}
