import Foundation

// MARK: - VoiceCommand

/// Türkçe / İngilizce sesli laboratuvar asistanı komut modeli —
/// Android `VoiceCommandParser.kt` 1:1 Swift 6 `Sendable` portu.
public enum VoiceCommand: Equatable, Sendable {
    case startTimer(seconds: Int, label: String)
    case addNote(text: String)
    case nextStep
    case previousStep
    case repeatStep
    case calculateMolarity(molarityM: Double, volumeMl: Double, molecularWeight: Double)
    case calculateDilution(c1: Double, c2: Double, v2: Double)
    case readNotebook
    case unknown(raw: String)
}

// MARK: - VoiceCommandParser

/// Sıfır 3. parti bağımlılıkla çalışan Türkçe/İngilizce laboratuvar sesli komut ayrıştırıcısı.
public enum VoiceCommandParser: Sendable {

    public static func parse(_ input: String) -> VoiceCommand {
        let trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return .unknown(raw: "") }

        let locale = Locale(identifier: "tr_TR")
        let normalized = trimmed.lowercased(with: locale)

        // 1. Zamanlayıcı komutları ("5 dakika zamanlayıcı başlat", "start timer 30 seconds", "1 saat sayaç")
        if containsAny(normalized, ["zamanlayıcı", "zamanlayici", "sayaç", "sayac", "timer", "alarm"]) {
            if let seconds = extractDurationSeconds(from: normalized), seconds > 0 {
                return .startTimer(seconds: seconds, label: "Sesli Zamanlayıcı")
            }
        }

        // 2. Not ekleme komutları ("not ekle: pH 7.4 ölçüldü", "add note sample heated")
        let notePrefixes = ["not ekle:", "not ekle", "not al:", "not al", "deftere yaz:", "deftere yaz", "add note:", "add note", "take note:"]
        for prefix in notePrefixes {
            if normalized.hasPrefix(prefix) {
                let dropCount = prefix.count
                let noteBody = String(trimmed.dropFirst(dropCount))
                    .trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: ":-")))
                if !noteBody.isEmpty {
                    return .addNote(text: noteBody)
                }
            }
        }

        // 3. Adım navigasyonu
        if containsAny(normalized, ["sonraki adım", "sonraki adim", "devam et", "ileri git", "next step"]) {
            return .nextStep
        }
        if containsAny(normalized, ["önceki adım", "onceki adim", "geri git", "previous step", "go back"]) {
            return .previousStep
        }
        if containsAny(normalized, ["tekrar oku", "tekrar söyle", "tekrar soyle", "bir daha", "repeat step", "repeat"]) {
            return .repeatStep
        }

        // 4. Lab defteri okuma
        if containsAny(normalized, ["son notu oku", "defteri oku", "notları oku", "notlari oku", "read notebook", "read last note"]) {
            return .readNotebook
        }

        // 5. Dilüsyon hesabı ("seyrelt 10 M hedef 0.5 M 100 mL" -> 3 sayı: c1, c2, v2)
        if containsAny(normalized, ["seyrelt", "seyreltme", "dilüsyon", "dilusyon", "dilution", "c1v1"]) {
            let nums = extractNumbers(from: normalized)
            if nums.count >= 3, nums[0] > 0, nums[1] >= 0, nums[2] >= 0 {
                return .calculateDilution(c1: nums[0], c2: nums[1], v2: nums[2])
            }
        }

        // 6. Molarite hesabı ("molarite 1 M 500 mL 58.44" -> 3 sayı: M, V(mL), MW)
        if containsAny(normalized, ["molarite", "molar", "molarity", "kütle hesapla", "kutle hesapla"]) {
            let nums = extractNumbers(from: normalized)
            if nums.count >= 3, nums[0] >= 0, nums[1] >= 0, nums[2] > 0 {
                return .calculateMolarity(molarityM: nums[0], volumeMl: nums[1], molecularWeight: nums[2])
            }
        }

        return .unknown(raw: trimmed)
    }

    // MARK: - Yardımcılar

    private static func containsAny(_ text: String, _ keywords: [String]) -> Bool {
        keywords.contains { text.contains($0) }
    }

    private static func extractNumbers(from text: String) -> [Double] {
        guard let regex = try? NSRegularExpression(pattern: #"\d+(?:[.,]\d+)?"#) else { return [] }
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        return regex.matches(in: text, range: range).compactMap { match in
            guard let swiftRange = Range(match.range, in: text) else { return nil }
            let token = text[swiftRange].replacingOccurrences(of: ",", with: ".")
            return Double(token)
        }
    }

    private static func extractDurationSeconds(from text: String) -> Int? {
        let patterns: [(pattern: String, multiplier: Int)] = [
            (#"(\d+)\s*(?:saat|sa|hour|hours|hr|h)\b"#, 3600),
            (#"(\d+)\s*(?:dakika|dk|minute|minutes|min|m)\b"#, 60),
            (#"(\d+)\s*(?:saniye|sn|second|seconds|sec|s)\b"#, 1)
        ]

        var total = 0
        for (pattern, multiplier) in patterns {
            guard let regex = try? NSRegularExpression(pattern: pattern) else { continue }
            let range = NSRange(text.startIndex..<text.endIndex, in: text)
            for match in regex.matches(in: text, range: range) where match.numberOfRanges >= 2 {
                if let numRange = Range(match.range(at: 1), in: text),
                   let value = Int(text[numRange]) {
                    total += value * multiplier
                }
            }
        }
        return total > 0 ? total : nil
    }
}
