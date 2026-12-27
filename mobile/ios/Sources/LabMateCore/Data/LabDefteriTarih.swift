import Foundation

/// Lab Defteri tarih ayrıştırma, kanonik biçime (`dd.MM.yyyy HH:mm:ss`) normalleştirme
/// ve kronolojik sıralama yardımcıları (Android `LabDefteriTarih.kt` 1:1 portu).
public enum LabDefteriTarih {
    public static let kanonikBicimPattern = "dd.MM.yyyy HH:mm:ss"

    private static let zamanliPatterns: [String] = [
        "dd.MM.yyyy HH:mm:ss",
        "dd.MM.yyyy HH:mm",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy-MM-dd'T'HH:mm:ss",
        "dd/MM/yyyy HH:mm:ss",
        "dd/MM/yyyy HH:mm"
    ]

    private static let tarihPatterns: [String] = [
        "yyyy-MM-dd",
        "dd.MM.yyyy",
        "dd/MM/yyyy"
    ]

    private static let kesirPattern = #"(\d{2}:\d{2}:\d{2})\.\d+"#
    private static let tzPattern = #"(?i)(Z|[+-]\d{2}:?\d{2})$"#

    private static func makeFormatter(_ pattern: String) -> DateFormatter {
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.calendar = Calendar(identifier: .gregorian)
        df.timeZone = TimeZone.current
        df.dateFormat = pattern
        df.isLenient = false
        return df
    }

    /// Geçerli yerel tarih-saati kanonik biçimde (`dd.MM.yyyy HH:mm:ss`) döndürür.
    public static func simdi() -> String {
        makeFormatter(kanonikBicimPattern).string(from: Date())
    }

    /// Geçerli yerel tarih-saati `dd.MM.yyyy HH:mm` biçiminde döndürür.
    public static func simdiDakika() -> String {
        makeFormatter("dd.MM.yyyy HH:mm").string(from: Date())
    }

    /// Geçerli yerel tarihi `dd.MM.yyyy` biçiminde döndürür.
    public static func bugunTR() -> String {
        makeFormatter("dd.MM.yyyy").string(from: Date())
    }

    /// Geçerli yerel tarihi ISO `yyyy-MM-dd` biçiminde döndürür.
    public static func bugunISO() -> String {
        makeFormatter("yyyy-MM-dd").string(from: Date())
    }

    /// Desteklenen masaüstü/mobil/ISO tarih metinlerini `Date` nesnesine çevirir.
    public static func coz(_ metin: String?) -> Date? {
        guard let ham = metin?.trimmingCharacters(in: .whitespacesAndNewlines), !ham.isEmpty else {
            return nil
        }
        var temiz = ham
        if let tzRegex = try? NSRegularExpression(pattern: tzPattern) {
            let range = NSRange(temiz.startIndex..<temiz.endIndex, in: temiz)
            temiz = tzRegex.stringByReplacingMatches(in: temiz, range: range, withTemplate: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if let kesirRegex = try? NSRegularExpression(pattern: kesirPattern) {
            let range = NSRange(temiz.startIndex..<temiz.endIndex, in: temiz)
            temiz = kesirRegex.stringByReplacingMatches(in: temiz, range: range, withTemplate: "$1")
                .trimmingCharacters(in: .whitespacesAndNewlines)
        }

        for pattern in zamanliPatterns {
            if let date = makeFormatter(pattern).date(from: temiz) {
                return date
            }
        }
        for pattern in tarihPatterns {
            if let date = makeFormatter(pattern).date(from: temiz) {
                return Calendar.current.startOfDay(for: date)
            }
        }
        return nil
    }

    /// Tarih metnini sistem saat dilimine göre epoch milisaniyesine çevirir.
    public static func epochMillis(_ metin: String?) -> Int64? {
        guard let date = coz(metin) else { return nil }
        return Int64((date.timeIntervalSince1970 * 1000.0).rounded())
    }

    /// Tarih metnini kanonik `dd.MM.yyyy HH:mm:ss` biçimine çevirir; çözülemezse trim edilmiş halini döner.
    public static func normalize(_ metin: String?) -> String {
        guard let ham = metin?.trimmingCharacters(in: .whitespacesAndNewlines) else {
            return ""
        }
        guard let cozulmus = coz(ham) else {
            return ham
        }
        return makeFormatter(kanonikBicimPattern).string(from: cozulmus)
    }

    /// Not listesini en yeni üstte olacak şekilde epoch milisaniyesine göre azalan sıralar.
    public static func siralaEnYeniUstte(_ notlar: [NotebookEntry]) -> [NotebookEntry] {
        notlar.sorted { lhs, rhs in
            let l = epochMillis(lhs.timestamp) ?? Int64.min
            let r = epochMillis(rhs.timestamp) ?? Int64.min
            return l > r
        }
    }
}
