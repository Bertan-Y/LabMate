import Foundation

public struct AuditEntry: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public let sequence: Int
    public let timestamp: String
    public let actor: String
    public let action: String
    public let targetId: String?
    public let details: String
    public let previousHash: String
    public let entryHash: String

    public init(
        id: String,
        sequence: Int,
        timestamp: String,
        actor: String,
        action: String,
        targetId: String?,
        details: String,
        previousHash: String,
        entryHash: String
    ) {
        self.id = id
        self.sequence = sequence
        self.timestamp = timestamp
        self.actor = actor
        self.action = action
        self.targetId = targetId
        self.details = details
        self.previousHash = previousHash
        self.entryHash = entryHash
    }

    public enum CodingKeys: String, CodingKey {
        case id
        case sequence
        case timestamp
        case actor
        case action
        case targetId = "target_id"
        case details
        case previousHash = "previous_hash"
        case entryHash = "entry_hash"
    }
}

/// SHA-256 zincirli (`previousHash` -> `entryHash`) değiştirilemez denetim günlüğü deposu.
public actor AuditTrailStore {
    public static let genesisHash = String(repeating: "0", count: 64)

    public let fileURL: URL
    private let crypto: LabMateCrypto
    private let encoder: JSONEncoder
    private let decoder: JSONDecoder

    public init(fileURL: URL? = nil, crypto: LabMateCrypto = .shared) {
        if let fileURL = fileURL {
            self.fileURL = fileURL
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? FileManager.default.temporaryDirectory
            self.fileURL = appSupport
                .appendingPathComponent("LabMate", isDirectory: true)
                .appendingPathComponent("audit_trail.jsonl")
        }
        self.crypto = crypto
        let enc = JSONEncoder()
        enc.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        self.encoder = enc
        self.decoder = JSONDecoder()
    }

    @discardableResult
    public func append(
        actor: String,
        action: String,
        targetId: String? = nil,
        details: String = "",
        timestamp: String? = nil
    ) throws -> AuditEntry {
        try ensureParentDirectory()
        let existing = try loadAll()
        let sequence = existing.count
        let previousHash = existing.last?.entryHash ?? Self.genesisHash
        let id = UUID().uuidString
        let ts = timestamp ?? LabDefteriTarih.simdi()
        let entryHash = computeHash(
            id: id,
            sequence: sequence,
            timestamp: ts,
            actor: actor,
            action: action,
            targetId: targetId,
            details: details,
            previousHash: previousHash
        )
        let entry = AuditEntry(
            id: id,
            sequence: sequence,
            timestamp: ts,
            actor: actor,
            action: action,
            targetId: targetId,
            details: details,
            previousHash: previousHash,
            entryHash: entryHash
        )

        var lineData = try encoder.encode(entry)
        lineData.append(0x0A) // '\n'

        if FileManager.default.fileExists(atPath: fileURL.path) {
            let handle = try FileHandle(forWritingTo: fileURL)
            defer { try? handle.close() }
            try handle.seekToEnd()
            try handle.write(contentsOf: lineData)
        } else {
            try lineData.write(to: fileURL, options: [.atomic])
        }
        return entry
    }

    public func loadAll() throws -> [AuditEntry] {
        guard FileManager.default.fileExists(atPath: fileURL.path) else {
            return []
        }
        let content = try String(contentsOf: fileURL, encoding: .utf8)
        let lines = content.split(whereSeparator: \.isNewline)
        var entries: [AuditEntry] = []
        entries.reserveCapacity(lines.count)
        for line in lines {
            let trimmed = line.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty, let data = trimmed.data(using: .utf8) else { continue }
            let entry = try decoder.decode(AuditEntry.self, from: data)
            entries.append(entry)
        }
        return entries
    }

    /// Tüm zincirin bütünlüğünü doğrular: sıra numarası, `previousHash` bağlantısı ve SHA-256 `entryHash`.
    public func verifyChain() throws -> Bool {
        let entries = try loadAll()
        var expectedPrev = Self.genesisHash
        for (index, entry) in entries.enumerated() {
            guard entry.sequence == index else { return false }
            guard entry.previousHash == expectedPrev else { return false }
            let recomputed = computeHash(
                id: entry.id,
                sequence: entry.sequence,
                timestamp: entry.timestamp,
                actor: entry.actor,
                action: entry.action,
                targetId: entry.targetId,
                details: entry.details,
                previousHash: entry.previousHash
            )
            guard entry.entryHash == recomputed else { return false }
            expectedPrev = entry.entryHash
        }
        return true
    }

    public func clear() throws {
        if FileManager.default.fileExists(atPath: fileURL.path) {
            try FileManager.default.removeItem(at: fileURL)
        }
    }

    private func ensureParentDirectory() throws {
        let parent = fileURL.deletingLastPathComponent()
        if !FileManager.default.fileExists(atPath: parent.path) {
            try FileManager.default.createDirectory(at: parent, withIntermediateDirectories: true)
        }
    }

    private func computeHash(
        id: String,
        sequence: Int,
        timestamp: String,
        actor: String,
        action: String,
        targetId: String?,
        details: String,
        previousHash: String
    ) -> String {
        let canonical = "\(sequence)|\(id)|\(timestamp)|\(actor)|\(action)|\(targetId ?? "")|\(details)|\(previousHash)"
        return crypto.sha256Hex(canonical)
    }
}
