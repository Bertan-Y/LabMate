import Foundation

// MARK: - Dondurucu Konteyner Modeli

/// Dondurucu, raf veya cryo kutusu hiyerarşisindeki tekil konteyner kaydı.
public struct FreezerContainer: Codable, Identifiable, Equatable, Sendable {
    public let id: String
    public let name: String
    public let type: String
    public let temperature: Double?
    public let parentId: String?
    public let rows: Int?
    public let cols: Int?
    public let labelStyle: String

    public init(
        id: String,
        name: String,
        type: String,
        temperature: Double? = nil,
        parentId: String? = nil,
        rows: Int? = nil,
        cols: Int? = nil,
        labelStyle: String = "alphanum"
    ) {
        self.id = id
        self.name = name
        self.type = type
        self.temperature = temperature
        self.parentId = parentId
        self.rows = rows
        self.cols = cols
        self.labelStyle = labelStyle
    }
}

// MARK: - Dondurucu ve Soy Ağacı Motoru

/// Numune DAG döngü denetimi, kutu hücre etiketleme ve konum çakışma tespiti motoru.
public enum FreezerLineageEngine: Sendable {
    /// `childId -> newParentId` bağı eklendiğinde DAG üzerinde döngü oluşup oluşmadığını DFS ile denetler.
    ///
    /// `samples` sözlüğü her numune kimliğini doğrudan ebeveyn kimliklerinin listesine eşler.
    public static func hasCycle(
        samples: [String: [String]],
        childId: String,
        newParentId: String
    ) -> Bool {
        if childId == newParentId {
            return true
        }

        var visited: Set<String> = []
        var stack: [String] = [newParentId]

        while let currentId = stack.popLast() {
            if currentId == childId {
                return true
            }
            if visited.contains(currentId) {
                continue
            }
            visited.insert(currentId)

            guard let parents = samples[currentId] else {
                continue
            }
            for parentId in parents where !visited.contains(parentId) {
                stack.append(parentId)
            }
        }

        return false
    }

    /// 1-tabanlı satır ve sütun koordinatını kutu etiket stiline göre biçimlendirir.
    ///
    /// - `"num"`: `"1-1"`, `"9-9"`
    /// - `"alphanum"` / `"alfanum"`: `"A1"`, `"AA1"` (Excel tarzı satır harfi + sütun)
    /// Geçersiz koordinatlarda (`row < 1` veya `col < 1`) boş string döner.
    public static func cellLabel(row: Int, col: Int, style: String = "alphanum") -> String {
        guard row >= 1, col >= 1 else {
            return ""
        }
        if style == "num" {
            return "\(row)-\(col)"
        }
        return "\(rowLetters(row))\(col)"
    }

    /// Aynı `(containerId, row, col)` hücresini paylaşan birden fazla numuneyi tespit eder.
    public static func detectLocationCollisions(
        positions: [(sampleId: String, containerId: String, row: Int, col: Int)]
    ) -> [(containerId: String, row: Int, col: Int, sampleIds: [String])] {
        struct CellKey: Hashable {
            let containerId: String
            let row: Int
            let col: Int
        }

        var groups: [CellKey: [String]] = [:]
        for pos in positions {
            let key = CellKey(containerId: pos.containerId, row: pos.row, col: pos.col)
            groups[key, default: []].append(pos.sampleId)
        }

        return groups
            .filter { $0.value.count > 1 }
            .sorted { lhs, rhs in
                if lhs.key.containerId != rhs.key.containerId {
                    return lhs.key.containerId < rhs.key.containerId
                }
                if lhs.key.row != rhs.key.row {
                    return lhs.key.row < rhs.key.row
                }
                return lhs.key.col < rhs.key.col
            }
            .map { (containerId: $0.key.containerId, row: $0.key.row, col: $0.key.col, sampleIds: $0.value) }
    }

    // MARK: - Yardımcılar

    private static func rowLetters(_ row: Int) -> String {
        var n = row
        var scalars: [UnicodeScalar] = []
        while n > 0 {
            let (quotient, remainder) = (n - 1).quotientAndRemainder(dividingBy: 26)
            if let scalar = UnicodeScalar(65 + remainder) {
                scalars.append(scalar)
            }
            n = quotient
        }
        return String(String.UnicodeScalarView(scalars.reversed()))
    }
}
