import Foundation

// MARK: - GS1 Ayrıştırma Sonucu

/// GS1-128, GS1 DataMatrix, parantezli GS1 veya düz EAN/UPC barkod ayrıştırma sonucu.
public struct GS1ParseResult: Codable, Equatable, Sendable {
    public let raw: String
    public let format: String
    public let gtin: String?
    public let gtinValid: Bool
    public let lot: String?
    public let expiryDate: String?
    public let serialNumber: String?

    public init(
        raw: String,
        format: String,
        gtin: String? = nil,
        gtinValid: Bool = false,
        lot: String? = nil,
        expiryDate: String? = nil,
        serialNumber: String? = nil
    ) {
        self.raw = raw
        self.format = format
        self.gtin = gtin
        self.gtinValid = gtinValid
        self.lot = lot
        self.expiryDate = expiryDate
        self.serialNumber = serialNumber
    }
}

// MARK: - GS1 Ayrıştırıcı

/// Deterministik GS1 barkod, GTIN ve son kullanma tarihi (SKT) ayrıştırıcı.
///
/// Desteklenen biçimler:
/// - FNC1 (`\u{1D}`) ayraçlı ham GS1-128 / GS1 DataMatrix string'leri
/// - Parantezli insan-okunur GS1 biçimi: `(01)...(10)...(17)...(21)...`
/// - Düz EAN-8, UPC-A (12), EAN-13, GTIN-14 barkodları
public enum GS1Parser: Sendable {
    private static let gtinLengths: Set<Int> = [8, 12, 13, 14]
    private static let aimPrefixes = ["]C1", "]d2", "]Q3", "]e0"]
    private static let gsSeparator: Character = "\u{1D}"

    private static let fixedAILengths: [String: Int] = [
        "00": 18,
        "01": 14,
        "02": 14,
        "11": 6,
        "12": 6,
        "13": 6,
        "15": 6,
        "16": 6,
        "17": 6,
        "20": 2,
    ]

    private static let variableAI2: Set<String> = ["10", "21", "22", "30", "37"]
    private static let variableAI3: Set<String> = ["240", "241", "242", "250", "251", "253", "254"]
    private static let decimalAI3: Set<String> = ["310", "320", "392", "393"]

    /// GS1 Mod-10 sağlama basamağı doğrulaması (8, 12, 13 veya 14 hane).
    public static func validateGTIN(_ gtin: String) -> Bool {
        let cleaned = gtin.trimmingCharacters(in: .whitespacesAndNewlines)
        guard gtinLengths.contains(cleaned.count), isASCIIDigits(cleaned) else {
            return false
        }

        let digits = cleaned.utf8.map { Int($0) - 48 }
        guard let checkDigit = digits.last else { return false }

        let body = digits.dropLast()
        var total = 0
        for (index, digit) in body.reversed().enumerated() {
            total += digit * (index % 2 == 0 ? 3 : 1)
        }

        let expected = (10 - (total % 10)) % 10
        return checkDigit == expected
    }

    /// `YYMMDD` formatındaki GS1 tarihini `YYYY-MM-DD` biçimine çevirir.
    ///
    /// GS1 kuralı gereği gün `"00"` ise ilgili ayın son günü hesaplanır.
    /// Geçersiz tarihlerde `nil` döner.
    public static func parseExpiry(_ yymmdd: String) -> String? {
        let cleaned = yymmdd.trimmingCharacters(in: .whitespacesAndNewlines)
        guard cleaned.count == 6, isASCIIDigits(cleaned) else {
            return nil
        }

        let chars = Array(cleaned)
        guard
            let yy = Int(String(chars[0..<2])),
            let month = Int(String(chars[2..<4])),
            let rawDay = Int(String(chars[4..<6])),
            (1...12).contains(month)
        else {
            return nil
        }

        let year = 2000 + yy
        let lastDay = daysInMonth(year: year, month: month)
        let day: Int
        if rawDay == 0 {
            day = lastDay
        } else if (1...lastDay).contains(rawDay) {
            day = rawDay
        } else {
            return nil
        }

        return String(format: "%04d-%02d-%02d", year, month, day)
    }

    /// GS1-128 / DataMatrix, parantezli GS1 veya düz EAN/UPC barkodunu ayrıştırır.
    public static func parse(_ barcode: String) -> GS1ParseResult {
        let raw = barcode.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !raw.isEmpty else {
            return GS1ParseResult(raw: raw, format: "unknown")
        }

        if let parenthesized = parseParenthesized(raw) {
            return parenthesized
        }

        if isASCIIDigits(raw), gtinLengths.contains(raw.count) {
            return GS1ParseResult(
                raw: raw,
                format: "ean",
                gtin: raw,
                gtinValid: validateGTIN(raw)
            )
        }

        if let rawGS1 = parseRawGS1(raw) {
            return rawGS1
        }

        return GS1ParseResult(raw: raw, format: "unknown")
    }

    // MARK: - Dahili Ayrıştırma Yardımcıları

    private struct MutableResult {
        var gtin: String?
        var gtinValid: Bool = false
        var lot: String?
        var expiryDate: String?
        var serialNumber: String?

        mutating func apply(ai: String, value: String) {
            if ai == "01" || (ai == "02" && gtin == nil) {
                let cleaned = value.trimmingCharacters(in: .whitespacesAndNewlines)
                gtin = cleaned.isEmpty ? nil : cleaned
                gtinValid = validateGTIN(cleaned)
            } else if ai == "10" {
                let cleaned = value.trimmingCharacters(in: .whitespacesAndNewlines)
                lot = cleaned.isEmpty ? nil : cleaned
            } else if ai == "17" {
                expiryDate = parseExpiry(value)
            } else if ai == "21" {
                let cleaned = value.trimmingCharacters(in: .whitespacesAndNewlines)
                serialNumber = cleaned.isEmpty ? nil : cleaned
            }
        }

        func freeze(raw: String, format: String) -> GS1ParseResult {
            GS1ParseResult(
                raw: raw,
                format: format,
                gtin: gtin,
                gtinValid: gtinValid,
                lot: lot,
                expiryDate: expiryDate,
                serialNumber: serialNumber
            )
        }
    }

    private static func parseParenthesized(_ raw: String) -> GS1ParseResult? {
        guard raw.hasPrefix("(") else { return nil }

        let pattern = #"\((\d{2,4})\)([^()]*)"#
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return nil }
        let nsRaw = raw as NSString
        let matches = regex.matches(in: raw, range: NSRange(location: 0, length: nsRaw.length))
        guard !matches.isEmpty else { return nil }

        var acc = MutableResult()
        var validCount = 0

        for match in matches {
            let ai = nsRaw.substring(with: match.range(at: 1))
            let value = nsRaw.substring(with: match.range(at: 2))
            if fixedAILengths[ai] != nil || variableAI2.contains(ai) || variableAI3.contains(ai) {
                acc.apply(ai: ai, value: value)
                validCount += 1
            }
        }

        guard validCount > 0 else { return nil }
        return acc.freeze(raw: raw, format: "gs1")
    }

    private static func parseRawGS1(_ raw: String) -> GS1ParseResult? {
        var text = raw
        for prefix in aimPrefixes where text.hasPrefix(prefix) {
            text = String(text.dropFirst(prefix.count))
            break
        }
        while text.first == gsSeparator {
            text.removeFirst()
        }
        guard !text.isEmpty else { return nil }

        let chars = Array(text)
        let length = chars.count
        var index = 0
        var acc = MutableResult()
        var foundAI = 0

        while index < length {
            if chars[index] == gsSeparator {
                index += 1
                continue
            }

            guard let info = nextAI(in: chars, at: index) else {
                if let nextGS = chars[index...].firstIndex(of: gsSeparator) {
                    index = nextGS + 1
                    continue
                }
                break
            }

            index += info.ai.count
            let value: String
            if info.isFixed {
                guard index + info.dataLength <= length else { break }
                value = String(chars[index..<(index + info.dataLength)])
                index += info.dataLength
            } else {
                if let nextGS = chars[index...].firstIndex(of: gsSeparator) {
                    value = String(chars[index..<nextGS])
                    index = nextGS + 1
                } else {
                    value = String(chars[index..<length])
                    index = length
                }
            }

            acc.apply(ai: info.ai, value: value)
            foundAI += 1
        }

        guard foundAI > 0 else { return nil }
        return acc.freeze(raw: raw, format: "gs1")
    }

    private static func nextAI(in chars: [Character], at index: Int) -> (ai: String, dataLength: Int, isFixed: Bool)? {
        let remaining = chars.count - index
        guard remaining >= 2 else { return nil }

        let ai2 = String(chars[index..<(index + 2)])
        if let fixedLen = fixedAILengths[ai2] {
            return (ai2, fixedLen, true)
        }
        if variableAI2.contains(ai2) {
            return (ai2, -1, false)
        }

        if remaining >= 3 {
            let ai3 = String(chars[index..<(index + 3)])
            if variableAI3.contains(ai3) {
                return (ai3, -1, false)
            }
            if remaining >= 4, isASCIIDigits(ai3), decimalAI3.contains(ai3) {
                let ai4 = String(chars[index..<(index + 4)])
                return (ai4, 6, true)
            }
        }

        return nil
    }

    private static func isASCIIDigits(_ value: String) -> Bool {
        guard !value.isEmpty else { return false }
        return value.utf8.allSatisfy { $0 >= 48 && $0 <= 57 }
    }

    private static func daysInMonth(year: Int, month: Int) -> Int {
        switch month {
        case 1, 3, 5, 7, 8, 10, 12:
            return 31
        case 4, 6, 9, 11:
            return 30
        case 2:
            let isLeap = (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
            return isLeap ? 29 : 28
        default:
            return 0
        }
    }
}
