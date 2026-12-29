import Foundation

// MARK: - Özet Öğesi

/// Günlük özet akışında gösterilecek tekil bildirim/öğe kaydı.
public struct BriefingItem: Codable, Identifiable, Equatable, Sendable {
    public let id: String
    public let source: String
    public let title: String
    public let detail: String
    public let reason: String
    public let severity: Double
    public let targetTimeMs: Int64?
    public let pinned: Bool
    public let tag: String
    public let actionRoute: String

    public init(
        id: String,
        source: String,
        title: String,
        detail: String,
        reason: String,
        severity: Double,
        targetTimeMs: Int64?,
        pinned: Bool = false,
        tag: String = "",
        actionRoute: String = ""
    ) {
        self.id = id
        self.source = source
        self.title = title
        self.detail = detail
        self.reason = reason
        self.severity = severity
        self.targetTimeMs = targetTimeMs
        self.pinned = pinned
        self.tag = tag
        self.actionRoute = actionRoute
    }
}

// MARK: - Özet Önceliklendirme Motoru

/// Deterministik günlük özet (briefing) aciliyet ve öncelik sıralama motoru.
public enum BriefingEngine: Sendable {
    private static let hourMs: Int64 = 3_600_000
    private static let dayMs: Int64 = 24 * hourMs

    private static let urgencyThresholds: [(thresholdMs: Int64, score: Double)] = [
        (24 * hourMs, 0.85),
        (72 * hourMs, 0.65),
        (7 * dayMs, 0.40),
        (30 * dayMs, 0.20),
    ]

    /// Hedef zamana kalan süreye göre deterministik aciliyet puanı döner.
    ///
    /// Python `core/briefing.py` (`aciliyet_puani`) ile birebir aynı eşik ve değerleri kullanır:
    /// - `<= 0` ms: `1.0`
    /// - `< 24` saat: `0.85`
    /// - `< 72` saat: `0.65`
    /// - `< 7` gün: `0.40`
    /// - `< 30` gün: `0.20`
    /// - `>= 30` gün veya `nil`: `0.10`
    public static func urgencyScore(targetTimeMs: Int64?, nowMs: Int64) -> Double {
        guard let targetTimeMs else {
            return 0.10
        }

        let diffMs = targetTimeMs - nowMs
        if diffMs <= 0 {
            return 1.0
        }

        for entry in urgencyThresholds where diffMs < entry.thresholdMs {
            return entry.score
        }
        return 0.10
    }

    /// Öğe ciddiyeti, aciliyet puanı ve sabitleme durumuna göre öncelik puanı hesaplar.
    public static func priorityScore(item: BriefingItem, nowMs: Int64) -> Double {
        let base = item.severity * urgencyScore(targetTimeMs: item.targetTimeMs, nowMs: nowMs)
        let bonus = item.pinned ? 0.5 : 0.0
        return base + bonus
    }

    /// Öğeleri öncelik puanına göre azalan, eşitlikte `id` artan deterministik sırayla döndürür.
    public static func sortItems(_ items: [BriefingItem], nowMs: Int64) -> [(item: BriefingItem, score: Double)] {
        let scored = items.map { item in
            (item: item, score: priorityScore(item: item, nowMs: nowMs))
        }
        return scored.sorted { lhs, rhs in
            if lhs.score != rhs.score {
                return lhs.score > rhs.score
            }
            return lhs.item.id < rhs.item.id
        }
    }
}
