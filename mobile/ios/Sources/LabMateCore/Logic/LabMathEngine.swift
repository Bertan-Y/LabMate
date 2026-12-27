import Foundation

// MARK: - Sonuç & Hata Tipleri

public enum LabMathError: Error, Equatable, Sendable {
    case invalidInput(String)
    case divisionByZero(String)
    case incompatibleUnits(from: String, to: String)
    case unknownUnit(String)
}

public struct LabMathResult: Equatable, Sendable {
    public let value: Double
    public let unit: String
    public let formatted: String
    public let explanation: String

    public init(value: Double, unit: String, formatted: String, explanation: String) {
        self.value = value
        self.unit = unit
        self.formatted = formatted
        self.explanation = explanation
    }
}

public struct SerialDilutionStep: Identifiable, Equatable, Sendable {
    public let stepIndex: Int
    public let concentration: Double
    public let unit: String
    public let transferVolumeMl: Double
    public let diluentVolumeMl: Double
    public let finalVolumeMl: Double
    public let cumulativeFactor: Double

    public var id: Int { stepIndex }

    public init(
        stepIndex: Int,
        concentration: Double,
        unit: String,
        transferVolumeMl: Double,
        diluentVolumeMl: Double,
        finalVolumeMl: Double,
        cumulativeFactor: Double
    ) {
        self.stepIndex = stepIndex
        self.concentration = concentration
        self.unit = unit
        self.transferVolumeMl = transferVolumeMl
        self.diluentVolumeMl = diluentVolumeMl
        self.finalVolumeMl = finalVolumeMl
        self.cumulativeFactor = cumulativeFactor
    }
}

public struct PercentSolutionResult: Equatable, Sendable {
    public let soluteAmount: Double
    public let soluteUnit: String
    public let solventVolumeMl: Double?
    public let totalVolumeMl: Double
    public let explanation: String

    public init(
        soluteAmount: Double,
        soluteUnit: String,
        solventVolumeMl: Double?,
        totalVolumeMl: Double,
        explanation: String
    ) {
        self.soluteAmount = soluteAmount
        self.soluteUnit = soluteUnit
        self.solventVolumeMl = solventVolumeMl
        self.totalVolumeMl = totalVolumeMl
        self.explanation = explanation
    }
}

// MARK: - Birim Boyutları

public enum LabUnitDimension: String, Sendable {
    case molarity
    case volume
    case mass
    case amount
}

public enum LabUnit: String, CaseIterable, Identifiable, Sendable {
    // Derişim
    case M = "M"
    case mM = "mM"
    case uM = "µM"
    case nM = "nM"
    // Hacim
    case L = "L"
    case mL = "mL"
    case uL = "µL"
    // Kütle
    case kg = "kg"
    case g = "g"
    case mg = "mg"
    case ug = "µg"
    // Mol
    case mol = "mol"
    case mmol = "mmol"
    case umol = "µmol"
    case nmol = "nmol"

    public var id: String { rawValue }

    public var dimension: LabUnitDimension {
        switch self {
        case .M, .mM, .uM, .nM: return .molarity
        case .L, .mL, .uL: return .volume
        case .kg, .g, .mg, .ug: return .mass
        case .mol, .mmol, .umol, .nmol: return .amount
        }
    }

    /// Temel birime çevirme katsayısı (`M`, `L`, `g`, `mol`).
    public var factorToBase: Double {
        switch self {
        case .M, .L, .g, .mol: return 1.0
        case .mM, .mL, .mg, .mmol: return 1e-3
        case .uM, .uL, .ug, .umol: return 1e-6
        case .nM, .nmol: return 1e-9
        case .kg: return 1e3
        }
    }

    public static func parse(_ raw: String) -> LabUnit? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if let direct = LabUnit(rawValue: trimmed) {
            return direct
        }
        switch trimmed {
        case "uM": return .uM
        case "uL", "ul": return .uL
        case "ug": return .ug
        case "umol": return .umol
        case "ml": return .mL
        case "l": return .L
        default: return nil
        }
    }
}

// MARK: - LabMathEngine

/// Laboratuvar çözelti, molarite, dilüsyon, seri dilüsyon, yüzde çözelti ve birim dönüşüm motoru.
/// Android `LabMathEngine.kt` 1:1 + genişletilmiş Swift 6 `Sendable` portu.
public enum LabMathEngine: Sendable {

    // MARK: - Molarite (m = M * V * MW)

    /// Verilen molarite (`mol/L`), hacim (`mL`) ve mol ağırlığı (`g/mol`) için gerekli kütle (`g`).
    public static func calculateMolarityMass(
        molarityM: Double,
        volumeMl: Double,
        molecularWeight: Double
    ) throws -> LabMathResult {
        guard molarityM >= 0, volumeMl >= 0, molecularWeight > 0 else {
            throw LabMathError.invalidInput("Molarite ve hacim negatif olamaz; mol ağırlığı pozitif olmalıdır.")
        }
        let volumeL = volumeMl / 1000.0
        let massGrams = molarityM * volumeL * molecularWeight
        let fmt = "\(formatNumber(massGrams)) g"
        let exp = "m = \(formatNumber(molarityM)) M × \(formatNumber(volumeL)) L × \(formatNumber(molecularWeight)) g/mol = \(fmt)"
        return LabMathResult(value: massGrams, unit: "g", formatted: fmt, explanation: exp)
    }

    /// Kütle (`g`), hacim (`mL`) ve mol ağırlığından (`g/mol`) molarite (`M`) hesaplar.
    public static func calculateMolarity(
        massGrams: Double,
        volumeMl: Double,
        molecularWeight: Double
    ) throws -> LabMathResult {
        guard massGrams >= 0, volumeMl > 0, molecularWeight > 0 else {
            throw LabMathError.invalidInput("Kütle negatif olamaz; hacim ve mol ağırlığı pozitif olmalıdır.")
        }
        let volumeL = volumeMl / 1000.0
        let molarity = (massGrams / molecularWeight) / volumeL
        let fmt = "\(formatNumber(molarity)) M"
        let exp = "M = (\(formatNumber(massGrams)) g / \(formatNumber(molecularWeight)) g/mol) / \(formatNumber(volumeL)) L = \(fmt)"
        return LabMathResult(value: molarity, unit: "M", formatted: fmt, explanation: exp)
    }

    // MARK: - Dilüsyon (C1 * V1 = C2 * V2)

    /// 4 parametreden tam olarak 1 tanesi `nil` (bilinmeyen) verilerek `C1·V1 = C2·V2` çözer.
    public static func calculateDilution(
        c1: Double?,
        v1: Double?,
        c2: Double?,
        v2: Double?
    ) throws -> LabMathResult {
        let nilCount = [c1, v1, c2, v2].filter { $0 == nil }.count
        guard nilCount == 1 else {
            throw LabMathError.invalidInput("C₁·V₁ = C₂·V₂ için 3 bilinen ve 1 bilinmeyen değer gereklidir.")
        }

        if c1 == nil, let v1, let c2, let v2 {
            guard v1 > 0 else { throw LabMathError.divisionByZero("V₁ sıfır olamaz.") }
            let result = (c2 * v2) / v1
            let fmt = "\(formatNumber(result)) M"
            return LabMathResult(
                value: result,
                unit: "M",
                formatted: fmt,
                explanation: "C₁ = (C₂ × V₂) / V₁ = (\(formatNumber(c2)) × \(formatNumber(v2))) / \(formatNumber(v1)) = \(fmt)"
            )
        }

        if v1 == nil, let c1, let c2, let v2 {
            guard c1 > 0 else { throw LabMathError.divisionByZero("C₁ sıfır olamaz.") }
            let result = (c2 * v2) / c1
            let fmt = "\(formatNumber(result)) mL"
            return LabMathResult(
                value: result,
                unit: "mL",
                formatted: fmt,
                explanation: "V₁ = (C₂ × V₂) / C₁ = (\(formatNumber(c2)) × \(formatNumber(v2))) / \(formatNumber(c1)) = \(fmt)"
            )
        }

        if c2 == nil, let c1, let v1, let v2 {
            guard v2 > 0 else { throw LabMathError.divisionByZero("V₂ sıfır olamaz.") }
            let result = (c1 * v1) / v2
            let fmt = "\(formatNumber(result)) M"
            return LabMathResult(
                value: result,
                unit: "M",
                formatted: fmt,
                explanation: "C₂ = (C₁ × V₁) / V₂ = (\(formatNumber(c1)) × \(formatNumber(v1))) / \(formatNumber(v2)) = \(fmt)"
            )
        }

        if v2 == nil, let c1, let v1, let c2 {
            guard c2 > 0 else { throw LabMathError.divisionByZero("C₂ sıfır olamaz.") }
            let result = (c1 * v1) / c2
            let fmt = "\(formatNumber(result)) mL"
            return LabMathResult(
                value: result,
                unit: "mL",
                formatted: fmt,
                explanation: "V₂ = (C₁ × V₁) / C₂ = (\(formatNumber(c1)) × \(formatNumber(v1))) / \(formatNumber(c2)) = \(fmt)"
            )
        }

        throw LabMathError.invalidInput("Geçersiz dilüsyon parametreleri.")
    }

    // MARK: - Seri Dilüsyon

    /// Başlangıç derişiminden belirtilen seyreltme faktörü (örn. 2, 10) ve adım sayısı kadar
    /// seri dilüsyon planı üretir.
    public static func calculateSerialDilution(
        initialConcentration: Double,
        concentrationUnit: String = "M",
        dilutionFactor: Double,
        steps: Int,
        finalVolumePerTubeMl: Double
    ) throws -> [SerialDilutionStep] {
        guard initialConcentration > 0 else {
            throw LabMathError.invalidInput("Başlangıç derişimi pozitif olmalıdır.")
        }
        guard dilutionFactor > 1.0 else {
            throw LabMathError.invalidInput("Seyreltme faktörü 1'den büyük olmalıdır (örn. 2 veya 10).")
        }
        guard steps > 0, steps <= 48 else {
            throw LabMathError.invalidInput("Adım sayısı 1 ile 48 arasında olmalıdır.")
        }
        guard finalVolumePerTubeMl > 0 else {
            throw LabMathError.invalidInput("Tüp son hacmi pozitif olmalıdır.")
        }

        let transferMl = finalVolumePerTubeMl / dilutionFactor
        let diluentMl = finalVolumePerTubeMl - transferMl
        var currentConc = initialConcentration
        var cumulativeFactor = 1.0
        var result: [SerialDilutionStep] = []
        result.reserveCapacity(steps)

        for idx in 1...steps {
            currentConc /= dilutionFactor
            cumulativeFactor *= dilutionFactor
            result.append(SerialDilutionStep(
                stepIndex: idx,
                concentration: currentConc,
                unit: concentrationUnit,
                transferVolumeMl: transferMl,
                diluentVolumeMl: diluentMl,
                finalVolumeMl: finalVolumePerTubeMl,
                cumulativeFactor: cumulativeFactor
            ))
        }
        return result
    }

    // MARK: - Yüzde Çözelti (% w/v ve % v/v)

    /// `% w/v` (g / 100 mL): hedef hacim (`mL`) için tartılacak katı kütlesi (`g`).
    public static func calculatePercentWV(
        percent: Double,
        totalVolumeMl: Double
    ) throws -> PercentSolutionResult {
        guard percent >= 0, totalVolumeMl > 0 else {
            throw LabMathError.invalidInput("Yüzde negatif olamaz ve toplam hacim pozitif olmalıdır.")
        }
        let grams = (percent / 100.0) * totalVolumeMl
        let exp = "%\(formatNumber(percent)) (w/v) için \(formatNumber(grams)) g madde tartılıp \(formatNumber(totalVolumeMl)) mL'ye tamamlanır."
        return PercentSolutionResult(
            soluteAmount: grams,
            soluteUnit: "g",
            solventVolumeMl: nil,
            totalVolumeMl: totalVolumeMl,
            explanation: exp
        )
    }

    /// `% v/v` (mL / 100 mL): hedef hacim (`mL`) için gereken çözünen ve çözücü hacmi (`mL`).
    public static func calculatePercentVV(
        percent: Double,
        totalVolumeMl: Double
    ) throws -> PercentSolutionResult {
        guard percent >= 0, percent <= 100, totalVolumeMl > 0 else {
            throw LabMathError.invalidInput("Yüzde 0-100 aralığında ve toplam hacim pozitif olmalıdır.")
        }
        let soluteMl = (percent / 100.0) * totalVolumeMl
        let solventMl = totalVolumeMl - soluteMl
        let exp = "%\(formatNumber(percent)) (v/v) için \(formatNumber(soluteMl)) mL çözünen + \(formatNumber(solventMl)) mL çözücü karıştırılır."
        return PercentSolutionResult(
            soluteAmount: soluteMl,
            soluteUnit: "mL",
            solventVolumeMl: solventMl,
            totalVolumeMl: totalVolumeMl,
            explanation: exp
        )
    }

    // MARK: - Birim Dönüştürücü

    public static func convertUnit(
        value: Double,
        from: LabUnit,
        to: LabUnit
    ) throws -> LabMathResult {
        guard from.dimension == to.dimension else {
            throw LabMathError.incompatibleUnits(from: from.rawValue, to: to.rawValue)
        }
        let converted = value * from.factorToBase / to.factorToBase
        let fmt = "\(formatNumber(converted)) \(to.rawValue)"
        let exp = "\(formatNumber(value)) \(from.rawValue) = \(fmt)"
        return LabMathResult(value: converted, unit: to.rawValue, formatted: fmt, explanation: exp)
    }

    public static func convertUnit(
        value: Double,
        from fromRaw: String,
        to toRaw: String
    ) throws -> LabMathResult {
        guard let fromUnit = LabUnit.parse(fromRaw) else {
            throw LabMathError.unknownUnit(fromRaw)
        }
        guard let toUnit = LabUnit.parse(toRaw) else {
            throw LabMathError.unknownUnit(toRaw)
        }
        return try convertUnit(value: value, from: fromUnit, to: toUnit)
    }

    // MARK: - Biçimlendirme

    public static func formatNumber(_ value: Double) -> String {
        guard value.isFinite else { return "\(value)" }
        if value == floor(value) && abs(value) < 1e12 {
            return String(Int64(value))
        }
        if abs(value) >= 0.001 && abs(value) < 1e6 {
            let formatted = String(format: "%.4f", value)
            var trimmed = formatted
            while trimmed.contains(".") && (trimmed.hasSuffix("0") || trimmed.hasSuffix(".")) {
                trimmed.removeLast()
            }
            return trimmed
        }
        return String(format: "%.4g", value)
    }
}
