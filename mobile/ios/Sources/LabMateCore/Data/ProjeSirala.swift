import Foundation

/// Proje sıralama yardımcıları (Android `ProjeSirala.kt` 1:1 portu).
public enum ProjeSirala {
    public struct Kayit: Sendable, Hashable {
        public let proje: Project
        public let dosyaMtime: Int64

        public init(proje: Project, dosyaMtime: Int64) {
            self.proje = proje
            self.dosyaMtime = dosyaMtime
        }
    }

    private static let isoPattern = #"^(\d{4})-(\d{1,2})-(\d{1,2})(?:[ T](\d{1,2}):(\d{2})(?::(\d{2}))?)?$"#
    private static let trPattern = #"^(\d{1,2})\.(\d{1,2})\.(\d{4})(?:[ T](\d{1,2}):(\d{2})(?::(\d{2}))?)?$"#

    public static func baslangicCoz(_ baslangic: String?) -> Int64? {
        let metin = baslangic?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if metin.isEmpty { return nil }

        if let match = matchEntire(pattern: isoPattern, in: metin) {
            return epoch(
                yil: sayi(match, in: metin, group: 1),
                ay: sayi(match, in: metin, group: 2),
                gun: sayi(match, in: metin, group: 3),
                saat: sayi(match, in: metin, group: 4),
                dakika: sayi(match, in: metin, group: 5),
                saniye: sayi(match, in: metin, group: 6)
            )
        }
        guard let tr = matchEntire(pattern: trPattern, in: metin) else {
            return nil
        }
        return epoch(
            yil: sayi(tr, in: metin, group: 3),
            ay: sayi(tr, in: metin, group: 2),
            gun: sayi(tr, in: metin, group: 1),
            saat: sayi(tr, in: metin, group: 4),
            dakika: sayi(tr, in: metin, group: 5),
            saniye: sayi(tr, in: metin, group: 6)
        )
    }

    public static func sirala(_ kayitlar: [Kayit]) -> [Project] {
        kayitlar
            .sorted { lhs, rhs in
                if lhs.proje.isReadable != rhs.proje.isReadable {
                    return lhs.proje.isReadable && !rhs.proje.isReadable
                }
                let lDate = baslangicCoz(lhs.proje.baslangic) ?? Int64.min
                let rDate = baslangicCoz(rhs.proje.baslangic) ?? Int64.min
                if lDate != rDate {
                    return lDate > rDate
                }
                return lhs.dosyaMtime > rhs.dosyaMtime
            }
            .map { $0.proje }
    }

    public static func projeSirala(_ liste: [Project]) -> [Project] {
        sirala(liste.map { Kayit(proje: $0, dosyaMtime: 0) })
    }

    private static func matchEntire(pattern: String, in text: String) -> NSTextCheckingResult? {
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return nil }
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        return regex.firstMatch(in: text, options: [], range: range)
    }

    private static func sayi(_ match: NSTextCheckingResult, in text: String, group: Int) -> Int {
        guard group < match.numberOfRanges else { return 0 }
        let r = match.range(at: group)
        guard r.location != NSNotFound, let swiftRange = Range(r, in: text) else { return 0 }
        return Int(text[swiftRange]) ?? 0
    }

    private static func epoch(
        yil: Int,
        ay: Int,
        gun: Int,
        saat: Int,
        dakika: Int,
        saniye: Int
    ) -> Int64? {
        guard (1...12).contains(ay),
              (1...31).contains(gun),
              (0...23).contains(saat),
              (0...59).contains(dakika),
              (0...59).contains(saniye) else {
            return nil
        }
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0) ?? .gmt
        var comps = DateComponents()
        comps.year = yil
        comps.month = ay
        comps.day = gun
        comps.hour = saat
        comps.minute = dakika
        comps.second = saniye
        comps.timeZone = cal.timeZone
        guard let date = cal.date(from: comps) else { return nil }
        // Validate calendar did not roll over an invalid date (e.g. Feb 30)
        let verify = cal.dateComponents([.year, .month, .day], from: date)
        guard verify.year == yil, verify.month == ay, verify.day == gun else {
            return nil
        }
        return Int64((date.timeIntervalSince1970 * 1000.0).rounded())
    }
}
