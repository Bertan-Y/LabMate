import Foundation

/// Madde tipi — Android `SubstanceType` 1:1 portu (eski Türkçe/İngilizce alternate desteğiyle).
public enum SubstanceType: String, Codable, Hashable, Sendable, CaseIterable {
    case liquid = "LIQUID"
    case solid = "SOLID"
    case biological = "BIOLOGICAL"

    public var displayName: String {
        switch self {
        case .liquid: return "Sıvı"
        case .solid: return "Katı"
        case .biological: return "Biyolojik"
        }
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = try container.decode(String.self).trimmingCharacters(in: .whitespacesAndNewlines)
        switch raw.lowercased(with: Locale(identifier: "tr_TR")) {
        case "liquid", "kimyasal", "sıvı", "sivi", "chemical":
            self = .liquid
        case "solid", "katı", "kati":
            self = .solid
        case "biological", "biyolojik":
            self = .biological
        default:
            switch raw.uppercased() {
            case "LIQUID": self = .liquid
            case "SOLID": self = .solid
            case "BIOLOGICAL": self = .biological
            default:
                throw DecodingError.dataCorruptedError(
                    in: container,
                    debugDescription: "Unknown SubstanceType value: \(raw)"
                )
            }
        }
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(rawValue)
    }
}

public struct Substance: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public let name: String
    public let type: SubstanceType
    public let addedBy: String
    public let timestamp: Int64

    public init(
        id: String = UUID().uuidString,
        name: String,
        type: SubstanceType,
        addedBy: String,
        timestamp: Int64 = Int64(Date().timeIntervalSince1970 * 1000.0)
    ) {
        self.id = id
        self.name = name
        self.type = type
        self.addedBy = addedBy
        self.timestamp = timestamp
    }
}

public struct WellState: Codable, Hashable, Sendable {
    public let row: Int // Örn: 0..7 (A..H)
    public let col: Int // Örn: 0..11 (1..12)
    public let substances: [Substance]

    public init(row: Int, col: Int, substances: [Substance] = []) {
        self.row = row
        self.col = col
        self.substances = substances
    }
}

public struct BiologicalSample: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public let name: String
    public let isConnectedToExperiment: Bool

    public init(id: String, name: String, isConnectedToExperiment: Bool) {
        self.id = id
        self.name = name
        self.isConnectedToExperiment = isConnectedToExperiment
    }
}
