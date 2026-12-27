import Foundation
import LabMateCore
import XCTest

// MARK: - URLProtocol Mock

private final class MockDriveURLProtocol: URLProtocol {
    struct Stub {
        let status: Int
        let headers: [String: String]
        let body: Data

        init(status: Int = 200, headers: [String: String] = ["Content-Type": "application/json"], body: Data = Data()) {
            self.status = status
            self.headers = headers
            self.body = body
        }
    }

    private static let lock = NSLock()
    private static var stubHandler: ((URLRequest) -> Stub)?

    static func setHandler(_ handler: @escaping (URLRequest) -> Stub) {
        lock.lock()
        stubHandler = handler
        lock.unlock()
    }

    static func clearHandler() {
        lock.lock()
        stubHandler = nil
        lock.unlock()
    }

    private static func currentHandler() -> ((URLRequest) -> Stub)? {
        lock.lock()
        defer { lock.unlock() }
        return stubHandler
    }

    override class func canInit(with request: URLRequest) -> Bool { true }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.currentHandler(), let url = request.url else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        let stub = handler(request)
        let response = HTTPURLResponse(
            url: url,
            statusCode: stub.status,
            httpVersion: "HTTP/1.1",
            headerFields: stub.headers
        )
        guard let response else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        if !stub.body.isEmpty {
            client?.urlProtocol(self, didLoad: stub.body)
        }
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

// MARK: - Testler

final class DriveSyncTests: XCTestCase {

    // MARK: Yardımcılar

    private func makeTemporaryDirectory() throws -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("DriveSyncTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private static func jsonData(_ object: [String: JSONValue]) -> Data {
        (try? JSONValue.encodeObject(object, prettyPrinted: false)) ?? Data("{}".utf8)
    }

    // MARK: DriveOAuthConfig / PKCE

    func testOAuthConfigRedirectResolution() {
        let google = DriveOAuthConfig(clientId: "12345-abc.apps.googleusercontent.com")
        XCTAssertEqual(
            google.redirectURI,
            "com.googleusercontent.apps.12345-abc:/oauth2redirect"
        )
        XCTAssertTrue(google.isConfigured)

        let fallback = DriveOAuthConfig(clientId: "not-a-google-client")
        XCTAssertEqual(fallback.redirectURI, "labmate://oauth")
        XCTAssertEqual(fallback.redirectURI, DriveOAuthConfig.defaultRedirectURI)

        let empty = DriveOAuthConfig(clientId: "   ")
        XCTAssertFalse(empty.isConfigured)
        XCTAssertEqual(empty.redirectURI, DriveOAuthConfig.defaultRedirectURI)

        let explicit = DriveOAuthConfig(clientId: "x", redirectURI: "labmate://custom")
        XCTAssertEqual(explicit.redirectURI, "labmate://custom")
    }

    func testPKCES256Vector() {
        let verifier = "dBjftJeZ4CVP-mB92K271T-2wW8YZ7y3Y7lL3Y0VvQ"
        let challenge = DriveAuthManager.codeChallengeS256(verifier)
        XCTAssertEqual(challenge, "yopgcNkuBEvlE-JGhyS9c1Kl7kuGIDPeLs9jOC2_H4A")
        XCTAssertFalse(challenge.contains("+"))
        XCTAssertFalse(challenge.contains("/"))
        XCTAssertFalse(challenge.contains("="))
    }

    func testBuildAuthURLContainsPKCEParameters() async {
        let config = DriveOAuthConfig(clientId: "test-client.apps.googleusercontent.com")
        let session = URLSession(configuration: .ephemeral)
        let manager = DriveAuthManager(config: config, session: session)
        let url = await manager.signInURL(loginHint: "kullanici@example.com")
        XCTAssertNotNil(url)
        guard let url, let components = URLComponents(url: url, resolvingAgainstBaseURL: false) else {
            XCTFail("Geçerli yetkilendirme URL'i üretilemedi")
            return
        }
        XCTAssertEqual(components.host, "accounts.google.com")
        let params = Dictionary(
            uniqueKeysWithValues: (components.queryItems ?? []).compactMap { item -> (String, String)? in
                guard let value = item.value else { return nil }
                return (item.name, value)
            }
        )
        XCTAssertEqual(params["client_id"], "test-client.apps.googleusercontent.com")
        XCTAssertEqual(params["response_type"], "code")
        XCTAssertEqual(params["code_challenge_method"], "S256")
        XCTAssertEqual(params["redirect_uri"], "com.googleusercontent.apps.test-client:/oauth2redirect")
        XCTAssertEqual(params["login_hint"], "kullanici@example.com")
        XCTAssertFalse((params["state"] ?? "").isEmpty)
        XCTAssertFalse((params["code_challenge"] ?? "").isEmpty)
    }

    // MARK: DriveMerge

    func testMergeFileEntriesTombstoneAndFieldFill() {
        let local: [JSONValue] = [
            .object([
                "id": .string("f1"),
                "name": .string("yerel.txt"),
                "path": .string("/tmp/yerel.txt"),
            ]),
        ]
        let remote: [JSONValue] = [
            .object([
                "id": .string("f1"),
                "name": .string("uzak.txt"),
                "drive_id": .string("drive-f1"),
            ]),
        ]
        let merged = DriveMerge.mergeFileEntries(
            localEntries: local,
            remoteEntries: remote,
            deletedIds: []
        )
        XCTAssertEqual(merged.count, 1)
        let obj = merged.first?.objectValue
        XCTAssertEqual(obj?["name"], .string("yerel.txt"))
        XCTAssertEqual(obj?["drive_id"], .string("drive-f1"))

        let tombstoneRemote: [JSONValue] = [
            .object([
                "id": .string("f1"),
                "deleted": .bool(true),
            ]),
        ]
        let afterDelete = DriveMerge.mergeFileEntries(
            localEntries: local,
            remoteEntries: tombstoneRemote,
            deletedIds: []
        )
        XCTAssertTrue(afterDelete.isEmpty)
    }

    func testMergeTodoListsTombstonesAndNewerWins() {
        let base: [JSONValue] = [
            .object([
                "id": .string("t1"),
                "task": .string("eski"),
                "updated_at": .number(1),
            ]),
            .object([
                "id": .string("t2"),
                "task": .string("silinecek"),
                "updated_at": .number(1),
            ]),
        ]
        let other: [JSONValue] = [
            .object([
                "id": .string("t1"),
                "task": .string("yeni"),
                "updated_at": .number(2),
            ]),
            .object([
                "id": .string("t3"),
                "task": .string("eklendi"),
                "updated_at": .number(1),
            ]),
        ]
        let merged = DriveMerge.mergeTodoLists(
            baseEntries: base,
            otherEntries: other,
            deletedIds: ["t2"]
        )
        XCTAssertEqual(merged.count, 2)
        XCTAssertEqual(merged[0].objectValue?["id"], .string("t1"))
        XCTAssertEqual(merged[0].objectValue?["task"], .string("yeni"))
        XCTAssertEqual(merged[1].objectValue?["id"], .string("t3"))
    }

    func testMergeProcedureListsNewerAndDeleted() {
        let base: [JSONValue] = [
            .object([
                "id": .string("pr1"),
                "ad": .string("Eski Protokol"),
                "updated_at": .number(1),
            ]),
            .object([
                "id": .string("pr2"),
                "ad": .string("Silinecek"),
                "updated_at": .number(1),
            ]),
        ]
        let other: [JSONValue] = [
            .object([
                "id": .string("pr1"),
                "ad": .string("Yeni Protokol"),
                "updated_at": .number(5),
            ]),
        ]
        let merged = DriveMerge.mergeProcedureLists(
            baseEntries: base,
            otherEntries: other,
            deletedIds: ["pr2"]
        )
        XCTAssertEqual(merged.count, 1)
        XCTAssertEqual(merged.first?.objectValue?["ad"], .string("Yeni Protokol"))
    }

    func testLabDefteriMergePreservesUndeletable() {
        let base: [String: JSONValue] = [
            "ad": .string("Proje"),
            "lab_defteri": .array([
                .object([
                    "id": .string("n1"),
                    "tarih": .string("2026-01-01T10:00:00Z"),
                    "not": .string("yerel not"),
                    "updated_at": .number(1),
                    "undeletable": .bool(true),
                    "ozel_alan": .string("korunur"),
                ]),
            ]),
        ]
        let other: [String: JSONValue] = [
            "lab_defteri": .array([
                .object([
                    "id": .string("n1"),
                    "tarih": .string("2026-01-01T10:00:00Z"),
                    "not": .string("uzak not"),
                    "updated_at": .number(2),
                ]),
            ]),
        ]
        let merged = DriveMerge.mergeProjectData(base: base, other: other, uploadsDir: nil)
        let note = merged["lab_defteri"]?.arrayValue?.first?.objectValue
        XCTAssertEqual(note?["not"], .string("uzak not"))
        XCTAssertEqual(note?["undeletable"], .bool(true))
        XCTAssertEqual(note?["ozel_alan"], .string("korunur"))
    }

    func testIslemGecmisiHashUnionAndDedupe() {
        let entry: [String: JSONValue] = [
            "tarih": .string("2026-01-01T10:00:00Z"),
            "action": .string("kaydet"),
            "detay": .string("proje"),
        ]
        let key1 = DriveMerge.islemGecmisiEntryKey(entry: .object(entry))
        let key2 = DriveMerge.islemGecmisiEntryKey(entry: .object(entry))
        XCTAssertNotNil(key1)
        XCTAssertEqual(key1, key2)
        let merged = DriveMerge.mergeIslemGecmisi(
            baseEntries: [.object(entry)],
            otherEntries: [.object(entry), .object(["tarih": .string("2026-01-02T10:00:00Z"), "action": .string("sil"), "detay": .string("x")])]
        )
        XCTAssertEqual(merged.count, 2)
    }

    func testParseDriveTimeAndNeedsPull() {
        let base = DriveMerge.parseDriveTime(iso: "2026-01-02T03:04:05Z")
        let fraction = DriveMerge.parseDriveTime(iso: "2026-01-02T03:04:05.250Z")
        let offset = DriveMerge.parseDriveTime(iso: "2026-01-02T04:04:05+01:00")
        XCTAssertNotNil(base)
        XCTAssertEqual((fraction ?? 0) - (base ?? 0), 250)
        XCTAssertEqual(offset, base)
        XCTAssertNil(DriveMerge.parseDriveTime(iso: "2026-13-01T00:00:00Z"))
        XCTAssertNil(DriveMerge.parseDriveTime(iso: "2026-01-02T03:04:05+18:01"))
        XCTAssertNil(DriveMerge.parseDriveTime(iso: "bozuk"))

        guard let cloud = base else { return }
        XCTAssertTrue(DriveMerge.needsPull(
            localMtimeMs: cloud - 20_000,
            cloudModifiedTime: "2026-01-02T03:04:05Z"
        ))
        XCTAssertFalse(DriveMerge.needsPull(
            localMtimeMs: cloud - 5_000,
            cloudModifiedTime: "2026-01-02T03:04:05Z"
        ))
    }

    func testWantsLocalCopyPolicies() {
        XCTAssertTrue(DriveMerge.wantsLocalCopy(entry: .object(["storage_policy": .string("FORCE_LOCAL")])))
        XCTAssertFalse(DriveMerge.wantsLocalCopy(entry: .object(["storage_policy": .string("FORCE_CLOUD")])))
        XCTAssertTrue(DriveMerge.wantsLocalCopy(entry: .object(["yerel": .bool(true)])))
        XCTAssertFalse(DriveMerge.wantsLocalCopy(entry: .object(["yerel": .bool(false)])))
        XCTAssertFalse(DriveMerge.wantsLocalCopy(entry: nil))
    }

    func testSanitizeForeignFilePaths() {
        let uploads = "/tmp/labmate-uploads-\(UUID().uuidString)"
        let entries: [JSONValue] = [
            .object([
                "type": .string("file"),
                "name": .string("rapor.pdf"),
                "path": .string("/olmayan/rapor.pdf"),
            ]),
            .object([
                "type": .string("folder"),
                "name": .string("klasor"),
                "path": .string("/olmayan/klasor"),
            ]),
        ]
        let cleaned = DriveMerge.sanitizeForeignFilePaths(entries: entries, uploadsDir: uploads)
        let filePath = cleaned[0].objectValue?["path"]?.stringValue
        XCTAssertEqual(filePath, "\(uploads)/rapor.pdf")
        XCTAssertEqual(
            cleaned[1].objectValue?["path"]?.stringValue,
            "/olmayan/klasor"
        )
    }

    // MARK: EnvanterDriveHedefleri

    func testEnvanterRefOkuAndHedefler() {
        let json = "{\"envanter_paylasim\":{\"lab_klasor_id\":\"L1\",\"proje_klasor_id\":\"P1\",\"envanter_kok_id\":\"K1\"}}"
        let ref = EnvanterDriveHedefleri.refOku(projeJson: json, pid: "p1")
        XCTAssertEqual(ref?.pid, "p1")
        XCTAssertEqual(ref?.labKlasorId, "L1")
        XCTAssertEqual(ref?.projeKlasorId, "P1")
        XCTAssertEqual(ref?.envanterKokId, "K1")
        XCTAssertNil(EnvanterDriveHedefleri.refOku(projeJson: json, pid: "   "))
        XCTAssertNil(EnvanterDriveHedefleri.refOku(projeJson: "{}", pid: "p1"))

        let ref1 = EnvanterPaylasimRef(pid: "p1", labKlasorId: "L1", projeKlasorId: "P1", envanterKokId: "K1")
        let ref2 = EnvanterPaylasimRef(pid: "p2", labKlasorId: "L1", projeKlasorId: "P2", envanterKokId: "K1")
        let ref3 = EnvanterPaylasimRef(pid: "p3", labKlasorId: "", projeKlasorId: "P3", envanterKokId: "K3")

        let hedefler = EnvanterDriveHedefleri.paylasimHedefleri(refler: [ref1, ref2, ref3])
        XCTAssertEqual(hedefler.map(\.klasorId), ["L1", "P1", "P2", "P3"])
        XCTAssertEqual(
            hedefler.map(\.yerelHedef),
            [EnvanterKayit.kapsamLab, "p1", "p2", "p3"]
        )
        XCTAssertEqual(
            EnvanterDriveHedefleri.kokIdleri(refler: [ref1, ref2, ref3]),
            ["K1", "K3"]
        )

        let kendi = [EnvanterDriveHedef(klasorId: "C1", yerelHedef: "kendi")]
        let paylasim = [
            EnvanterDriveHedef(klasorId: "C1", yerelHedef: "paylasim"),
            EnvanterDriveHedef(klasorId: "C2", yerelHedef: "paylasim2"),
        ]
        let plan = EnvanterDriveHedefleri.pushPlani(kendi: kendi, paylasim: paylasim)
        XCTAssertEqual(plan.map(\.klasorId), ["C1", "C2"])
        XCTAssertEqual(plan.map(\.yerelHedef), ["kendi", "paylasim2"])
    }

    // MARK: DriveManager Saf Yardımcılar

    func testDriveQueryBuildersAndSanitize() {
        XCTAssertEqual(sanitizeDriveLiteral("a'b\\c"), "abc")
        XCTAssertTrue(buildSharedWithMeQuery().contains("LM_Project_"))
        XCTAssertTrue(buildFolderProjectQuery("'x'").contains("'x' in parents"))
        XCTAssertTrue(buildRootProjectQuery("root").contains("mimeType !="))
        XCTAssertTrue(buildRootSubfolderQuery("root").contains("application/vnd.google-apps.folder"))
        XCTAssertTrue(buildRootFolderQuery("LabMate_Projects", ownedOnly: true).contains("'me' in owners"))
        XCTAssertTrue(buildDizinQuery("root", "LabMate_Mine.json").contains("name='LabMate_Mine.json'"))
        XCTAssertTrue(buildFileByNameQuery("a.json", parentFolderId: "p").contains("'p' in parents"))
    }

    func testDriveFileNamesAndDizinHelpers() {
        XCTAssertEqual(DriveProjectFileNames.projectFileName(projectId: "p1"), "LM_Project_p1.json")
        XCTAssertEqual(DriveProjectFileNames.projectIdFromFileName("LM_Project_p1.json"), "p1")
        XCTAssertEqual(DriveProjectFileNames.projectIdFromFileName("LM_Project_p1.enc"), nil)
        XCTAssertNil(DriveProjectFileNames.projectIdFromFileName("baska.json"))

        let body = Data("{\"surum\":1,\"projeler\":[]}".utf8)
        XCTAssertNotNil(dizinGovdesiCoz(body))
        XCTAssertNil(dizinGovdesiCoz(Data("bozuk".utf8)))

        let dizin: [String: JSONValue] = [
            "surum": .number(1),
            "projeler": .array([]),
        ]
        let girdi: [String: JSONValue] = [
            "pid": .string("p1"),
            "ad": .string("Proje 1"),
            "drive_id": .string("d1"),
            "folder_id": .string("f1"),
        ]
        let sonuc = dizinGirdisiEkle(dizin, girdi)
        XCTAssertTrue(sonuc.degisti)
        XCTAssertEqual(sonuc.yeni["projeler"]?.arrayValue?.count, 1)
        let ikinci = dizinGirdisiEkle(sonuc.yeni, girdi)
        XCTAssertFalse(ikinci.degisti)
    }

    // MARK: DriveProjectSync (URLProtocol mock)

    private func makeSyncSession() -> URLSession {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MockDriveURLProtocol.self]
        return URLSession(configuration: config)
    }

    func testDriveProjectSyncRemotePullAndTombstone() async throws {
        let directory = try makeTemporaryDirectory()
        defer {
            MockDriveURLProtocol.clearHandler()
            try? FileManager.default.removeItem(at: directory)
        }

        let repository = LabMateRepository(baseDirectory: directory)
        let remoteObject: [String: JSONValue] = [
            "id": .string("p1"),
            "ad": .string("Uzak Proje"),
            "updatedAt": .string("2026-01-02T03:04:05.000Z"),
            "lab_defteri": .array([]),
            "todo_list": .array([]),
        ]
        let remoteData = Self.jsonData(remoteObject)

        MockDriveURLProtocol.setHandler { request in
            guard let url = request.url else {
                return MockDriveURLProtocol.Stub(status: 400, body: Data())
            }
            let path = url.path
            if request.httpMethod == "PATCH" {
                return MockDriveURLProtocol.Stub(body: Data("{}".utf8))
            }
            if path.hasSuffix("/files/file1") {
                return MockDriveURLProtocol.Stub(body: remoteData)
            }
            if path.hasSuffix("/files") {
                let query = URLComponents(url: url, resolvingAgainstBaseURL: false)?
                    .queryItems?
                    .first(where: { $0.name == "q" })?.value ?? ""
                if query.contains("name = 'LabMate_Projects'") {
                    return MockDriveURLProtocol.Stub(
                        body: Data("{\"files\":[{\"id\":\"root1\"}]}".utf8)
                    )
                }
                if query.contains("'root1' in parents")
                    && query.contains("LM_Project_")
                    && query.contains("mimeType != ") {
                    let meta: [String: JSONValue] = [
                        "files": .array([
                            .object([
                                "id": .string("file1"),
                                "name": .string("LM_Project_p1.json"),
                                "modifiedTime": .string("2026-01-02T03:04:05.000Z"),
                                "size": .string(String(remoteData.count)),
                            ]),
                        ]),
                    ]
                    return MockDriveURLProtocol.Stub(body: Self.jsonData(meta))
                }
                return MockDriveURLProtocol.Stub(body: Data("{\"files\":[]}".utf8))
            }
            return MockDriveURLProtocol.Stub(body: Data("{}".utf8))
        }

        let tokenProvider = DriveClosureTokenProvider(bearerToken: { "test-token" })
        let drive = DriveManager(session: makeSyncSession(), tokenProvider: tokenProvider)
        let sync = DriveProjectSync(repository: repository, drive: drive)

        let first = await sync.sync()
        XCTAssertEqual(first.cekilen, 1)
        XCTAssertEqual(first.yuklenen, 0)
        XCTAssertEqual(first.cekilenPidler, ["p1"])
        XCTAssertTrue(first.hatalar.isEmpty)

        let projectsDir = await repository.projectsDirectory
        let localURL = projectsDir.appendingPathComponent("p1.json")
        XCTAssertTrue(FileManager.default.fileExists(atPath: localURL.path))
        let local = try JSONValue.parseObject(from: Data(contentsOf: localURL))
        XCTAssertEqual(local["id"], .string("p1"))

        await sync.markProjectDeleted("p1")
        let tombstone = directory.appendingPathComponent("deleted_projects.json")
        XCTAssertTrue(FileManager.default.fileExists(atPath: tombstone.path))
        XCTAssertFalse(
            FileManager.default.fileExists(
                atPath: projectsDir.appendingPathComponent("deleted_projects.json").path
            )
        )
        let loadedProjects = try await repository.loadProjects()
        XCTAssertEqual(loadedProjects.count, 1)

        let second = await sync.sync()
        XCTAssertEqual(second.cekilen, 0)
        XCTAssertEqual(second.yuklenen, 0)
        XCTAssertFalse(FileManager.default.fileExists(atPath: localURL.path))
        let ids = await sync.deletedProjectIds()
        XCTAssertTrue(ids.contains("p1"))

        await sync.clearProjectDeleted("p1")
        let cleared = await sync.deletedProjectIds()
        XCTAssertFalse(cleared.contains("p1"))
    }
}
