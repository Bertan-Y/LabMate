import CryptoKit
import Foundation
import LabMateCore
import XCTest

final class RepositoryAndSecurityTests: XCTestCase {

    // MARK: - Helpers

    private func makeTemporaryDirectory() throws -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("LabMateTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func makeProject(id: String = "proje-1", ad: String = "Test Projesi") -> Project {
        Project(id: id, ad: ad, loadError: nil, sourceFileName: "")
    }

    private func makeRepository(in directory: URL) -> LabMateRepository {
        LabMateRepository(baseDirectory: directory)
    }

    // MARK: - LabMateRepository: Project Persistence

    func testRepositoryProjectCreateSaveLoadDelete() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        let project = makeProject(id: "proje-1", ad: "Deney Projesi")

        try await repository.saveProject(project)

        let loaded = try await repository.loadProject(id: "proje-1")
        XCTAssertNotNil(loaded)
        XCTAssertEqual(loaded?.id, "proje-1")
        XCTAssertEqual(loaded?.ad, "Deney Projesi")

        let all = try await repository.loadProjects()
        XCTAssertEqual(all.count, 1)
        XCTAssertEqual(all.first?.id, "proje-1")

        try await repository.deleteProject(id: "proje-1")

        let deleted = try await repository.loadProject(id: "proje-1")
        XCTAssertNil(deleted)

        let remaining = try await repository.loadProjects()
        XCTAssertTrue(remaining.isEmpty)
    }

    func testRepositoryLoadMissingProjectReturnsNil() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        let loaded = try await repository.loadProject(id: "olmayan-proje")
        XCTAssertNil(loaded)
    }

    func testRepositoryRejectsInvalidIdentifier() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        let project = makeProject(id: "../kotu", ad: "Kotu")

        do {
            try await repository.saveProject(project)
            XCTFail("Gecersiz kimlik hata firlatmaliydi")
        } catch let error as LabMateRepositoryError {
            XCTAssertEqual(error, .invalidIdentifier("../kotu"))
        }
    }

    // MARK: - LabMateRepository: Todo CRUD

    func testRepositoryTodoCRUD() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        try await repository.saveProject(makeProject(id: "proje-1"))

        let todo = TodoItem(id: "todo-1", task: "Numune hazirla")
        let afterAdd = try await repository.addTodo(projectId: "proje-1", item: todo)
        XCTAssertEqual(afterAdd.todoList.count, 1)
        XCTAssertEqual(afterAdd.todoList.first?.id, "todo-1")

        let updated = TodoItem(id: "todo-1", task: "Numune hazirla ve etiketle")
        let afterUpdate = try await repository.updateTodo(projectId: "proje-1", item: updated)
        XCTAssertEqual(afterUpdate.todoList.first?.task, "Numune hazirla ve etiketle")

        let afterToggle = try await repository.toggleTodo(
            projectId: "proje-1",
            todoId: "todo-1",
            completedBy: "analist"
        )
        XCTAssertEqual(afterToggle.todoList.first?.done, true)
        XCTAssertEqual(afterToggle.todoList.first?.taskStatus, "DONE")
        XCTAssertEqual(afterToggle.todoList.first?.completedBy, "analist")

        let afterDelete = try await repository.deleteTodo(projectId: "proje-1", todoId: "todo-1")
        XCTAssertTrue(afterDelete.todoList.isEmpty)
    }

    func testRepositoryTodoMissingItemThrows() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        try await repository.saveProject(makeProject(id: "proje-1"))

        do {
            _ = try await repository.deleteTodo(projectId: "proje-1", todoId: "yok")
            XCTFail("Bulunmayan todo silme hata firlatmaliydi")
        } catch let error as LabMateRepositoryError {
            XCTAssertEqual(error, .itemNotFound(id: "yok"))
        }
    }

    // MARK: - LabMateRepository: LabDefteri CRUD + undeletable

    func testRepositoryNotebookEntryCRUD() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        try await repository.saveProject(makeProject(id: "proje-1"))

        let entry = NotebookEntry(id: "not-1", note: "Ilk kayit")
        let afterAdd = try await repository.addNotebookEntry(projectId: "proje-1", entry: entry)
        XCTAssertEqual(afterAdd.labNotebook.count, 1)

        let updated = NotebookEntry(id: "not-1", note: "Guncellendi")
        let afterUpdate = try await repository.updateNotebookEntry(projectId: "proje-1", entry: updated)
        XCTAssertEqual(afterUpdate.labNotebook.first?.note, "Guncellendi")

        let afterDelete = try await repository.deleteNotebookEntry(projectId: "proje-1", entryId: "not-1")
        XCTAssertTrue(afterDelete.labNotebook.isEmpty)
    }

    func testRepositoryNotebookEntryUndeletableProtection() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        try await repository.saveProject(makeProject(id: "proje-1"))

        let locked = NotebookEntry(
            id: "not-kilitli",
            note: "Silinemez",
            isEmergency: true
        )
        _ = try await repository.addNotebookEntry(projectId: "proje-1", entry: locked)

        do {
            _ = try await repository.deleteNotebookEntry(projectId: "proje-1", entryId: "not-kilitli")
            XCTFail("Undeletable kayit silinmemeliydi")
        } catch let error as LabMateRepositoryError {
            XCTAssertEqual(error, .entryUndeletable(id: "not-kilitli"))
        }

        let stillThere = try await repository.loadProject(id: "proje-1")
        XCTAssertEqual(stillThere?.labNotebook.count, 1)
        XCTAssertEqual(stillThere?.labNotebook.first?.id, "not-kilitli")
    }

    // MARK: - LabMateRepository: Procedure / Experiment / Sample CRUD

    func testRepositoryProcedureCRUD() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        try await repository.saveProject(makeProject(id: "proje-1"))

        let procedure = Procedure(id: "proc-1", ad: "Titrasyon")
        let afterAdd = try await repository.addProcedure(projectId: "proje-1", procedure: procedure)
        XCTAssertEqual(afterAdd.procedures.count, 1)

        let updated = Procedure(id: "proc-1", ad: "Titrasyon v1")
        let afterUpdate = try await repository.updateProcedure(projectId: "proje-1", procedure: updated)
        XCTAssertEqual(afterUpdate.procedures.first?.ad, "Titrasyon v1")

        let afterDelete = try await repository.deleteProcedure(projectId: "proje-1", procedureId: "proc-1")
        XCTAssertTrue(afterDelete.procedures.isEmpty)
    }

    func testRepositoryExperimentCRUD() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        try await repository.saveProject(makeProject(id: "proje-1"))

        let experiment = Experiment(id: "exp-1", ad: "Deney A")
        let afterAdd = try await repository.addExperiment(projectId: "proje-1", experiment: experiment)
        XCTAssertEqual(afterAdd.experiments.count, 1)

        let updated = Experiment(id: "exp-1", ad: "Deney A2")
        let afterUpdate = try await repository.updateExperiment(projectId: "proje-1", experiment: updated)
        XCTAssertEqual(afterUpdate.experiments.first?.ad, "Deney A2")

        let afterDelete = try await repository.deleteExperiment(projectId: "proje-1", experimentId: "exp-1")
        XCTAssertTrue(afterDelete.experiments.isEmpty)
    }

    func testRepositorySampleCRUD() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        try await repository.saveProject(makeProject(id: "proje-1"))

        let sample = SampleMaster(id: "smp-1", description: "Numune 1")
        let afterAdd = try await repository.addSample(projectId: "proje-1", sample: sample)
        XCTAssertEqual(afterAdd.samples.count, 1)

        let updated = SampleMaster(id: "smp-1", description: "Numune 1 (guncel)")
        let afterUpdate = try await repository.updateSample(projectId: "proje-1", sample: updated)
        XCTAssertEqual(afterUpdate.samples.first?.description, "Numune 1 (guncel)")

        let afterDelete = try await repository.deleteSample(projectId: "proje-1", sampleId: "smp-1")
        XCTAssertTrue(afterDelete.samples.isEmpty)
    }

    // MARK: - LabMateRepository: Inventory persistence

    func testRepositoryInventoryRecordPersistsAcrossDiskReload() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let writer = makeRepository(in: directory)
        let record = EnvanterKayit(eid: "eq-1", ad: "Hassas Terazi", kapsam: EnvanterKayit.kapsamLab)
        try await writer.saveInventoryRecord(record)

        let loaded = try await writer.loadInventory()
        XCTAssertEqual(loaded.count, 1)
        XCTAssertEqual(loaded.first?.eid, "eq-1")
        XCTAssertEqual(loaded.first?.ad, "Hassas Terazi")

        let reader = makeRepository(in: directory)
        let reloaded = try await reader.loadInventory()
        XCTAssertEqual(reloaded.count, 1)
        XCTAssertEqual(reloaded.first?.eid, "eq-1")

        let all = try await reader.loadAllInventory()
        XCTAssertEqual(all.count, 1)

        try await reader.deleteInventoryRecord(eid: "eq-1")
        let afterDelete = try await reader.loadInventory()
        XCTAssertTrue(afterDelete.isEmpty)
    }

    func testRepositoryProjectScopedInventoryRoundTrip() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let repository = makeRepository(in: directory)
        let record = EnvanterKayit(
            eid: "eq-2",
            ad: "pH Metre",
            kapsam: "proje",
            projeIds: ["proje-1"]
        )
        try await repository.saveInventoryRecord(record, projectId: "proje-1")

        let loaded = try await repository.loadInventory(scope: "proje", projectId: "proje-1")
        XCTAssertEqual(loaded.count, 1)
        XCTAssertEqual(loaded.first?.eid, "eq-2")

        let reloadedRepo = makeRepository(in: directory)
        let reloaded = try await reloadedRepo.loadInventory(scope: "proje", projectId: "proje-1")
        XCTAssertEqual(reloaded.first?.eid, "eq-2")
    }

    // MARK: - LabMateCrypto: Keys & AES-256-GCM

    func testCryptoGenerateKeyProduces32Bytes() {
        let crypto = LabMateCrypto.shared
        let key = crypto.generateKey()
        XCTAssertEqual(key.count, 32)
        XCTAssertEqual(key.count, LabMateCrypto.keyByteCount)

        let another = crypto.generateKey()
        XCTAssertNotEqual(key, another)
    }

    func testCryptoAESGCMRoundTrip() throws {
        let crypto = LabMateCrypto.shared
        let key = crypto.generateKey()
        let plaintext = Data("LabMate gizli veri".utf8)

        let ciphertext = try crypto.encrypt(plaintext, key: key)
        XCTAssertNotEqual(ciphertext, plaintext)

        let decrypted = try crypto.decrypt(ciphertext, key: key)
        XCTAssertEqual(decrypted, plaintext)
    }

    func testCryptoStringRoundTrip() throws {
        let crypto = LabMateCrypto.shared
        let key = crypto.generateKey()
        let original = "Analist notu: 25 C"

        let encoded = try crypto.encryptString(original, key: key)
        let decoded = try crypto.decryptString(encoded, key: key)
        XCTAssertEqual(decoded, original)
    }

    func testCryptoEncryptionWithAAD() throws {
        let crypto = LabMateCrypto.shared
        let key = crypto.generateKey()
        let plaintext = Data("kimlik dogrulamali".utf8)
        let aad = Data("proje-1|deney-1".utf8)

        let ciphertext = try crypto.encrypt(plaintext, key: key, authenticating: aad)
        let decrypted = try crypto.decrypt(ciphertext, key: key, authenticating: aad)
        XCTAssertEqual(decrypted, plaintext)

        let wrongAAD = Data("proje-2|deney-1".utf8)
        XCTAssertThrowsError(try crypto.decrypt(ciphertext, key: key, authenticating: wrongAAD)) { error in
            XCTAssertEqual(error as? LabMateCryptoError, .decryptionFailed)
        }
    }

    func testCryptoCorruptedCiphertextThrows() throws {
        let crypto = LabMateCrypto.shared
        let key = crypto.generateKey()
        let plaintext = Data("bozulmus veri testi".utf8)

        var ciphertext = try crypto.encrypt(plaintext, key: key)
        ciphertext[ciphertext.count - 1] ^= 0xFF

        XCTAssertThrowsError(try crypto.decrypt(ciphertext, key: key)) { error in
            XCTAssertEqual(error as? LabMateCryptoError, .decryptionFailed)
        }
    }

    func testCryptoWrongKeyThrows() throws {
        let crypto = LabMateCrypto.shared
        let key = crypto.generateKey()
        let wrongKey = crypto.generateKey()
        let ciphertext = try crypto.encrypt(Data("veri".utf8), key: key)

        XCTAssertThrowsError(try crypto.decrypt(ciphertext, key: wrongKey)) { error in
            XCTAssertEqual(error as? LabMateCryptoError, .decryptionFailed)
        }
    }

    func testCryptoInvalidKeyLengthThrows() throws {
        let crypto = LabMateCrypto.shared
        let shortKey = Data(repeating: 0x01, count: 16)

        XCTAssertThrowsError(try crypto.encrypt(Data("veri".utf8), key: shortKey)) { error in
            XCTAssertEqual(
                error as? LabMateCryptoError,
                .invalidKeyLength(expected: LabMateCrypto.keyByteCount, actual: 16)
            )
        }
    }

    // MARK: - LabMateCrypto: SHA-256

    func testCryptoSHA256KnownVector() {
        let crypto = LabMateCrypto.shared
        let digest = crypto.sha256Hex("abc")
        XCTAssertEqual(
            digest,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        )
        XCTAssertEqual(digest.count, 64)
    }

    func testCryptoSHA256StringAndDataMatch() {
        let crypto = LabMateCrypto.shared
        let text = "LabMate denetim kaydi"
        XCTAssertEqual(crypto.sha256Hex(text), crypto.sha256Hex(Data(text.utf8)))
    }

    // MARK: - LabMateCrypto: HKDF & PBKDF2

    func testCryptoHKDFDeterministicAndLength() {
        let crypto = LabMateCrypto.shared
        let ikm = Data("anahtar materyali".utf8)
        let salt = Data("tuz".utf8)
        let info = Data("labmate-amac".utf8)

        let derived1 = crypto.deriveKeyHKDF(inputKeyMaterial: ikm, salt: salt, info: info)
        let derived2 = crypto.deriveKeyHKDF(inputKeyMaterial: ikm, salt: salt, info: info)

        XCTAssertEqual(derived1.count, LabMateCrypto.keyByteCount)
        XCTAssertEqual(derived1, derived2)

        let derivedDifferentInfo = crypto.deriveKeyHKDF(
            inputKeyMaterial: ikm,
            salt: salt,
            info: Data("baska-amac".utf8)
        )
        XCTAssertNotEqual(derived1, derivedDifferentInfo)

        let derivedDifferentSalt = crypto.deriveKeyHKDF(
            inputKeyMaterial: ikm,
            salt: Data("baska-tuz".utf8),
            info: info
        )
        XCTAssertNotEqual(derived1, derivedDifferentSalt)

        let longer = crypto.deriveKeyHKDF(
            inputKeyMaterial: ikm,
            salt: salt,
            info: info,
            outputByteCount: 64
        )
        XCTAssertEqual(longer.count, 64)
    }

    func testCryptoPBKDF2DeterministicAndLength() throws {
        let crypto = LabMateCrypto.shared
        let salt = Data("pbkdf2-tuz".utf8)
        let iterations: UInt32 = 1_000

        let derived1 = try crypto.deriveKeyPBKDF2(
            password: "sifre-123",
            salt: salt,
            iterations: iterations
        )
        let derived2 = try crypto.deriveKeyPBKDF2(
            password: "sifre-123",
            salt: salt,
            iterations: iterations
        )

        XCTAssertEqual(derived1.count, LabMateCrypto.keyByteCount)
        XCTAssertEqual(derived1, derived2)

        let derivedDifferentPassword = try crypto.deriveKeyPBKDF2(
            password: "sifre-456",
            salt: salt,
            iterations: iterations
        )
        XCTAssertNotEqual(derived1, derivedDifferentPassword)

        let derivedDifferentSalt = try crypto.deriveKeyPBKDF2(
            password: "sifre-123",
            salt: Data("baska-pbkdf2-tuz".utf8),
            iterations: iterations
        )
        XCTAssertNotEqual(derived1, derivedDifferentSalt)

        let longer = try crypto.deriveKeyPBKDF2(
            password: "sifre-123",
            salt: salt,
            iterations: iterations,
            keyByteCount: 64
        )
        XCTAssertEqual(longer.count, 64)

        let rfcVector = try crypto.deriveKeyPBKDF2(
            password: "password",
            salt: Data("salt".utf8),
            iterations: 1,
            keyByteCount: 32
        )
        XCTAssertEqual(
            rfcVector.map { String(format: "%02x", $0) }.joined(),
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b"
        )
    }

    // MARK: - AuditTrailStore

    func testAuditTrailAppendAndVerifyChain() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let store = AuditTrailStore(fileURL: directory.appendingPathComponent("audit.jsonl"))

        let first = try await store.append(
            actor: "analist",
            action: "proje.olustur",
            targetId: "proje-1",
            details: "ilk kayit"
        )
        XCTAssertEqual(first.sequence, 0)
        XCTAssertEqual(first.previousHash, AuditTrailStore.genesisHash)

        let second = try await store.append(
            actor: "analist",
            action: "proje.guncelle",
            targetId: "proje-1",
            details: "ikinci kayit"
        )
        XCTAssertEqual(second.sequence, 1)
        XCTAssertEqual(second.previousHash, first.entryHash)

        let entries = try await store.loadAll()
        XCTAssertEqual(entries.count, 2)
        XCTAssertEqual(entries.map(\.sequence), [0, 1])

        let valid = try await store.verifyChain()
        XCTAssertTrue(valid)
    }

    func testAuditTrailReloadsFromDisk() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let fileURL = directory.appendingPathComponent("audit.jsonl")
        let writer = AuditTrailStore(fileURL: fileURL)
        _ = try await writer.append(actor: "a", action: "birinci", details: "d1")
        _ = try await writer.append(actor: "b", action: "ikinci", details: "d2")

        let reader = AuditTrailStore(fileURL: fileURL)
        let entries = try await reader.loadAll()
        XCTAssertEqual(entries.count, 2)
        XCTAssertEqual(entries.first?.action, "birinci")
        XCTAssertEqual(entries.last?.action, "ikinci")

        let valid = try await reader.verifyChain()
        XCTAssertTrue(valid)
    }

    func testAuditTrailDetectsTamperedChain() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let fileURL = directory.appendingPathComponent("audit.jsonl")
        let store = AuditTrailStore(fileURL: fileURL)
        _ = try await store.append(actor: "analist", action: "kritik.islem", details: "ozgun")
        _ = try await store.append(actor: "analist", action: "ikinci.islem", details: "devam")

        let original = try String(contentsOf: fileURL, encoding: .utf8)
        let tampered = original.replacingOccurrences(of: "ozgun", with: "degistirildi")
        XCTAssertNotEqual(original, tampered)
        try tampered.write(to: fileURL, atomically: true, encoding: .utf8)

        let reloaded = AuditTrailStore(fileURL: fileURL)
        let valid = try await reloaded.verifyChain()
        XCTAssertFalse(valid)
    }

    func testAuditTrailClear() async throws {
        let directory = try makeTemporaryDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }

        let store = AuditTrailStore(fileURL: directory.appendingPathComponent("audit.jsonl"))
        _ = try await store.append(actor: "analist", action: "islem")
        try await store.clear()

        let entries = try await store.loadAll()
        XCTAssertTrue(entries.isEmpty)
        let valid = try await store.verifyChain()
        XCTAssertTrue(valid)
    }
}
