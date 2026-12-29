import Foundation

// MARK: - Rezervasyon Olayı ve Birleştirilmiş Kayıt Modelleri

/// Ortak cihaz rezervasyonu olay günlüğündeki tekil HLC olay kaydı.
public struct DeviceReservationEvent: Codable, Equatable, Sendable {
    public let eventId: String
    public let uid: String
    public let deviceId: String
    /// Olay türü: `"rez_olustur"` veya `"rez_iptal"`.
    public let type: String
    public let reservationId: String
    public let startIso: String
    public let endIso: String
    public let purpose: String
    public let hlcWallMs: Int64
    public let hlcCounter: Int
    public let hlcNodeId: String

    public init(
        eventId: String,
        uid: String,
        deviceId: String,
        type: String,
        reservationId: String,
        startIso: String = "",
        endIso: String = "",
        purpose: String = "",
        hlcWallMs: Int64,
        hlcCounter: Int = 0,
        hlcNodeId: String
    ) {
        self.eventId = eventId
        self.uid = uid
        self.deviceId = deviceId
        self.type = type
        self.reservationId = reservationId
        self.startIso = startIso
        self.endIso = endIso
        self.purpose = purpose
        self.hlcWallMs = hlcWallMs
        self.hlcCounter = hlcCounter
        self.hlcNodeId = hlcNodeId
    }
}

/// HLC olaylarının deterministik birleştirilmesi sonucu oluşan rezervasyon kaydı.
public struct MergedReservation: Codable, Identifiable, Equatable, Sendable {
    public let id: String
    public let deviceId: String
    public let uid: String
    public let startIso: String
    public let endIso: String
    public let purpose: String
    /// Rezervasyon durumu: `"onaylandi"`, `"cakisti"` veya `"iptal"`.
    public let status: String

    public init(
        id: String,
        deviceId: String,
        uid: String,
        startIso: String,
        endIso: String,
        purpose: String = "",
        status: String
    ) {
        self.id = id
        self.deviceId = deviceId
        self.uid = uid
        self.startIso = startIso
        self.endIso = endIso
        self.purpose = purpose
        self.status = status
    }
}

// MARK: - Cihaz Rezervasyonu Birleştirme ve Takvim Motoru

/// Deterministik HLC cihaz rezervasyonu birleştirme ve RFC 5545 `.ics` üretim motoru.
public enum DeviceBookingEngine: Sendable {
    private struct WorkingReservation {
        let id: String
        let deviceId: String
        let uid: String
        let startIso: String
        let endIso: String
        let purpose: String
        let hlcWallMs: Int64
        let hlcCounter: Int
        let hlcNodeId: String
        let eventId: String
        let startDate: Date
        let endDate: Date
        var status: String
    }

    /// Rezervasyon olaylarını HLC sırasıyla deterministik olarak birleştirir.
    ///
    /// Python `core/cihaz_store.py::rezervasyonlari_birlestir` ile birebir aynı mantığı izler:
    /// - Olaylar `(hlcWallMs, hlcCounter, hlcNodeId, eventId)` artan sırasıyla işlenir.
    /// - İptal edilen rezervasyonlar `"iptal"` durumuna çekilir.
    /// - Aynı cihazdaki aktif rezervasyonlar çakıştığında en küçük HLC değerine sahip olan
    ///   `"onaylandi"`, sonrakiler `"cakisti"` olarak işaretlenir.
    public static func mergeReservations(_ events: [DeviceReservationEvent]) -> [MergedReservation] {
        let sortedEvents = events.sorted(by: isEventOrderedBefore)
        var reservationMap: [String: WorkingReservation] = [:]
        var cancelledIds: Set<String> = []

        for event in sortedEvents {
            let rezId = event.reservationId.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !rezId.isEmpty else { continue }

            if event.type == "rez_olustur" {
                let startTrimmed = event.startIso.trimmingCharacters(in: .whitespacesAndNewlines)
                let endTrimmed = event.endIso.trimmingCharacters(in: .whitespacesAndNewlines)
                guard
                    let startDate = parseISODate(startTrimmed),
                    let endDate = parseISODate(endTrimmed)
                else {
                    continue
                }
                reservationMap[rezId] = WorkingReservation(
                    id: rezId,
                    deviceId: event.deviceId,
                    uid: event.uid,
                    startIso: startTrimmed,
                    endIso: endTrimmed,
                    purpose: event.purpose,
                    hlcWallMs: event.hlcWallMs,
                    hlcCounter: event.hlcCounter,
                    hlcNodeId: event.hlcNodeId,
                    eventId: event.eventId,
                    startDate: startDate,
                    endDate: endDate,
                    status: "onaylandi"
                )
            } else if event.type == "rez_iptal" {
                cancelledIds.insert(rezId)
            }
        }

        for rezId in cancelledIds where reservationMap[rezId] != nil {
            reservationMap[rezId]?.status = "iptal"
        }

        let activeIds = reservationMap.values
            .filter { $0.status != "iptal" }
            .sorted(by: isWorkingOrderedBefore)
            .map(\.id)

        var approvedByDevice: [String: [WorkingReservation]] = [:]
        for rezId in activeIds {
            guard var current = reservationMap[rezId] else { continue }
            let approvedList = approvedByDevice[current.deviceId] ?? []
            var hasConflict = false

            for approved in approvedList {
                if intervalsOverlap(
                    startA: current.startDate,
                    endA: current.endDate,
                    startB: approved.startDate,
                    endB: approved.endDate
                ) {
                    if compareHLC(approved, current) <= 0 {
                        hasConflict = true
                        break
                    }
                }
            }

            if hasConflict {
                current.status = "cakisti"
            } else {
                current.status = "onaylandi"
                approvedByDevice[current.deviceId, default: []].append(current)
            }
            reservationMap[rezId] = current
        }

        return reservationMap.values
            .sorted { lhs, rhs in
                if lhs.startIso != rhs.startIso {
                    return lhs.startIso < rhs.startIso
                }
                if lhs.deviceId != rhs.deviceId {
                    return lhs.deviceId < rhs.deviceId
                }
                return lhs.id < rhs.id
            }
            .map {
                MergedReservation(
                    id: $0.id,
                    deviceId: $0.deviceId,
                    uid: $0.uid,
                    startIso: $0.startIso,
                    endIso: $0.endIso,
                    purpose: $0.purpose,
                    status: $0.status
                )
            }
    }

    /// Rezervasyon kaydından RFC 5545 geçerli `.ics` takvim metni üretir.
    public static func generateICS(reservation: MergedReservation, deviceName: String = "") -> String {
        let trimmedId = reservation.id.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveId = trimmedId.isEmpty ? String(UUID().uuidString.prefix(12)) : trimmedId

        let trimmedName = deviceName.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveName: String
        if !trimmedName.isEmpty {
            effectiveName = trimmedName
        } else if !reservation.deviceId.isEmpty {
            effectiveName = reservation.deviceId
        } else {
            effectiveName = "Cihaz"
        }

        let trimmedPurpose = reservation.purpose.trimmingCharacters(in: .whitespacesAndNewlines)
        let summary = trimmedPurpose.isEmpty
            ? "\(effectiveName) Rezervasyonu"
            : "\(effectiveName) - \(trimmedPurpose)"

        var description = "Cihaz: \(effectiveName) (\(reservation.deviceId)) | Kullanici: \(reservation.uid) | Durum: \(reservation.status)"
        if !trimmedPurpose.isEmpty {
            description += " | Amac: \(trimmedPurpose)"
        }

        let dtStamp = formatICSDate(Date())
        let dtStart = parseISODate(reservation.startIso).map(formatICSDate) ?? dtStamp
        let dtEnd = parseISODate(reservation.endIso).map(formatICSDate) ?? dtStamp
        let icsStatus = reservation.status == "iptal" ? "CANCELLED" : "CONFIRMED"

        let lines = [
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//LabMate//Cihaz Rezervasyon//TR",
            "CALSCALE:GREGORIAN",
            "BEGIN:VEVENT",
            "UID:\(escapeICSText(effectiveId))@labmate.local",
            "DTSTAMP:\(dtStamp)",
            "DTSTART:\(dtStart)",
            "DTEND:\(dtEnd)",
            "SUMMARY:\(escapeICSText(summary))",
            "DESCRIPTION:\(escapeICSText(description))",
            "STATUS:\(icsStatus)",
            "END:VEVENT",
            "END:VCALENDAR",
            "",
        ]
        return lines.joined(separator: "\r\n")
    }

    // MARK: - Yardımcılar

    private static func isEventOrderedBefore(_ lhs: DeviceReservationEvent, _ rhs: DeviceReservationEvent) -> Bool {
        if lhs.hlcWallMs != rhs.hlcWallMs { return lhs.hlcWallMs < rhs.hlcWallMs }
        if lhs.hlcCounter != rhs.hlcCounter { return lhs.hlcCounter < rhs.hlcCounter }
        if lhs.hlcNodeId != rhs.hlcNodeId { return lhs.hlcNodeId < rhs.hlcNodeId }
        return lhs.eventId < rhs.eventId
    }

    private static func isWorkingOrderedBefore(_ lhs: WorkingReservation, _ rhs: WorkingReservation) -> Bool {
        let hlcOrder = compareHLC(lhs, rhs)
        if hlcOrder != 0 { return hlcOrder < 0 }
        return lhs.eventId < rhs.eventId
    }

    private static func compareHLC(_ lhs: WorkingReservation, _ rhs: WorkingReservation) -> Int {
        if lhs.hlcWallMs != rhs.hlcWallMs {
            return lhs.hlcWallMs < rhs.hlcWallMs ? -1 : 1
        }
        if lhs.hlcCounter != rhs.hlcCounter {
            return lhs.hlcCounter < rhs.hlcCounter ? -1 : 1
        }
        if lhs.hlcNodeId != rhs.hlcNodeId {
            return lhs.hlcNodeId < rhs.hlcNodeId ? -1 : 1
        }
        return 0
    }

    private static func intervalsOverlap(
        startA: Date,
        endA: Date,
        startB: Date,
        endB: Date
    ) -> Bool {
        startA < endB && startB < endA
    }

    private static func escapeICSText(_ text: String) -> String {
        text
            .replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: ";", with: "\\;")
            .replacingOccurrences(of: ",", with: "\\,")
            .replacingOccurrences(of: "\r\n", with: "\\n")
            .replacingOccurrences(of: "\n", with: "\\n")
    }

    private static func formatICSDate(_ date: Date) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = "yyyyMMdd'T'HHmmss'Z'"
        return formatter.string(from: date)
    }

    private static func parseISODate(_ value: String) -> Date? {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        let fractionalFormatter = ISO8601DateFormatter()
        fractionalFormatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = fractionalFormatter.date(from: trimmed) {
            return date
        }

        let standardFormatter = ISO8601DateFormatter()
        standardFormatter.formatOptions = [.withInternetDateTime]
        if let date = standardFormatter.date(from: trimmed) {
            return date
        }

        let fallbackFormats = [
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
        ]
        let posixLocale = Locale(identifier: "en_US_POSIX")
        let utcZone = TimeZone(secondsFromGMT: 0)
        for format in fallbackFormats {
            let df = DateFormatter()
            df.locale = posixLocale
            df.timeZone = utcZone
            df.dateFormat = format
            if let date = df.date(from: trimmed) {
                return date
            }
        }
        return nil
    }
}
