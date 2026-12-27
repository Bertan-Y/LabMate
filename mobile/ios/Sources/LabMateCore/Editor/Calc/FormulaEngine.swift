import Foundation

// MARK: - Hata & Değer Tipleri

public enum CalcErrorType: String, Equatable, Hashable, Sendable {
    case div0 = "#DIV/0!"
    case value = "#VALUE!"
    case ref = "#REF!"
    case name = "#NAME?"
    case num = "#NUM!"
    case na = "#N/A"
    case circular = "#CIRC!"
}

public enum CalcValue: Equatable, Hashable, Sendable {
    case number(Double)
    case text(String)
    case bool(Bool)
    case error(CalcErrorType)
    case empty

    public var displayString: String {
        switch self {
        case .number(let v):
            if v.isFinite && v == floor(v) && abs(v) < 1e12 {
                return String(Int64(v))
            }
            return LabMathEngine.formatNumber(v)
        case .text(let s):
            return s
        case .bool(let b):
            return b ? "TRUE" : "FALSE"
        case .error(let e):
            return e.rawValue
        case .empty:
            return ""
        }
    }

    public var numericValue: Double? {
        switch self {
        case .number(let v): return v
        case .bool(let b): return b ? 1.0 : 0.0
        case .empty: return 0.0
        case .text(let s):
            return Double(s.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: "."))
        case .error:
            return nil
        }
    }

    public var boolValue: Bool? {
        switch self {
        case .bool(let b): return b
        case .number(let v): return v != 0.0
        case .empty: return false
        case .text(let s):
            let upper = s.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            if upper == "TRUE" || upper == "DOĞRU" { return true }
            if upper == "FALSE" || upper == "YANLIŞ" { return false }
            return nil
        case .error:
            return nil
        }
    }
}

// MARK: - Hücre Adresi

public struct CellAddress: Hashable, Codable, Sendable {
    public let col: Int // 0-tabanlı (0 -> A)
    public let row: Int // 0-tabanlı (0 -> 1)

    public init(col: Int, row: Int) {
        self.col = col
        self.row = row
    }

    public var label: String {
        "\(Self.columnName(for: col))\(row + 1)"
    }

    public static func columnName(for index: Int) -> String {
        guard index >= 0 else { return "?" }
        var n = index
        var letters = ""
        repeat {
            let rem = n % 26
            letters = String(UnicodeScalar(65 + rem)!) + letters
            n = (n / 26) - 1
        } while n >= 0
        return letters
    }

    public static func parse(_ raw: String) -> CellAddress? {
        let cleaned = raw
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "$", with: "")
            .uppercased()
        guard !cleaned.isEmpty else { return nil }

        var colPart = ""
        var rowPart = ""
        var seenDigit = false
        for ch in cleaned {
            if ch.isASCII && ch.isLetter && !seenDigit {
                colPart.append(ch)
            } else if ch.isASCII && ch.isNumber {
                seenDigit = true
                rowPart.append(ch)
            } else {
                return nil
            }
        }
        guard !colPart.isEmpty, !rowPart.isEmpty, let rowNum = Int(rowPart), rowNum >= 1 else {
            return nil
        }
        var colIndex = 0
        for scalar in colPart.unicodeScalars {
            colIndex = colIndex * 26 + Int(scalar.value - 64)
        }
        return CellAddress(col: colIndex - 1, row: rowNum - 1)
    }
}

// MARK: - Token & Tokenizer

private enum FormulaToken: Equatable {
    case number(Double)
    case string(String)
    case identifier(String)
    case cell(CellAddress)
    case range(CellAddress, CellAddress)
    case op(String)
    case lparen
    case rparen
    case comma
}

private struct FormulaTokenizer {
    private let chars: [Character]
    private var pos: Int = 0

    init(_ input: String) {
        self.chars = Array(input)
    }

    mutating func tokenize() -> [FormulaToken] {
        var tokens: [FormulaToken] = []
        if pos < chars.count && chars[pos] == "=" {
            pos += 1
        }

        while pos < chars.count {
            let ch = chars[pos]
            if ch.isWhitespace {
                pos += 1
            } else if ch.isNumber || (ch == "." && pos + 1 < chars.count && chars[pos + 1].isNumber) {
                tokens.append(readNumber())
            } else if ch == "\"" {
                tokens.append(readString())
            } else if ch.isLetter || ch == "_" || ch == "$" {
                tokens.append(readIdentifierOrRef())
            } else if ch == "(" {
                tokens.append(.lparen)
                pos += 1
            } else if ch == ")" {
                tokens.append(.rparen)
                pos += 1
            } else if ch == "," || ch == ";" {
                tokens.append(.comma)
                pos += 1
            } else if "+-*/^<>=!".contains(ch) {
                tokens.append(readOperator())
            } else {
                pos += 1
            }
        }
        return tokens
    }

    private mutating func readNumber() -> FormulaToken {
        let start = pos
        while pos < chars.count && (chars[pos].isNumber || chars[pos] == ".") {
            pos += 1
        }
        let text = String(chars[start..<pos])
        return .number(Double(text) ?? 0.0)
    }

    private mutating func readString() -> FormulaToken {
        pos += 1 // skip opening quote
        let start = pos
        while pos < chars.count && chars[pos] != "\"" {
            pos += 1
        }
        let text = String(chars[start..<pos])
        if pos < chars.count { pos += 1 } // skip closing quote
        return .string(text)
    }

    private mutating func readIdentifierOrRef() -> FormulaToken {
        let start = pos
        while pos < chars.count && (chars[pos].isLetter || chars[pos].isNumber || chars[pos] == "_" || chars[pos] == "$" || chars[pos] == ":" || chars[pos] == ".") {
            pos += 1
        }
        let raw = String(chars[start..<pos])
        if raw.contains(":") {
            let parts = raw.split(separator: ":")
            if parts.count == 2,
               let a = CellAddress.parse(String(parts[0])),
               let b = CellAddress.parse(String(parts[1])) {
                return .range(a, b)
            }
        }
        // Fonksiyon çağrısı (örn. LOG10(1000)) hücre adresi olarak yorumlanmamalıdır
        var lookahead = pos
        while lookahead < chars.count && chars[lookahead].isWhitespace {
            lookahead += 1
        }
        if lookahead < chars.count && chars[lookahead] == "(" {
            return .identifier(raw.uppercased())
        }
        if let cell = CellAddress.parse(raw) {
            return .cell(cell)
        }
        return .identifier(raw.uppercased())
    }

    private mutating func readOperator() -> FormulaToken {
        let ch = chars[pos]
        if pos + 1 < chars.count {
            let two = String([ch, chars[pos + 1]])
            if two == "<=" || two == ">=" || two == "<>" || two == "!=" || two == "==" {
                pos += 2
                return .op(two)
            }
        }
        pos += 1
        return .op(String(ch))
    }
}

// MARK: - FormulaEngine & CalcSheet

/// Android `FormulaEngine.kt` 1:1 Swift 6 `Sendable` portu.
///
/// Hücre referansları (`A1`), aralıklar (`A1:B10`), aritmetik operatörler (`+ - * / ^ ( )`),
/// karşılaştırmalar, 13+ bilimsel/istatistiksel fonksiyon, döngüsel referans koruması ve CSV içe/dışa aktarma.
public struct FormulaEngine: Sendable {
    public var cells: [CellAddress: String]

    public init(cells: [CellAddress: String] = [:]) {
        self.cells = cells
    }

    public mutating func setCell(_ address: CellAddress, raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            cells.removeValue(forKey: address)
        } else {
            cells[address] = trimmed
        }
    }

    public mutating func setCell(_ label: String, raw: String) {
        guard let address = CellAddress.parse(label) else { return }
        setCell(address, raw: raw)
    }

    public func rawValue(at address: CellAddress) -> String {
        cells[address] ?? ""
    }

    public func evaluate(cell address: CellAddress) -> CalcValue {
        evaluateCell(address, visited: [])
    }

    public func evaluate(label: String) -> CalcValue {
        guard let address = CellAddress.parse(label) else {
            return .error(.ref)
        }
        return evaluate(cell: address)
    }

    public func evaluateExpression(_ formula: String) -> CalcValue {
        evaluateRaw(formula, visited: [])
    }

    // MARK: - CSV İçe / Dışa Aktarma

    public func exportCSV(rows: Int, cols: Int, evaluated: Bool = true) -> String {
        var lines: [String] = []
        for r in 0..<rows {
            var rowValues: [String] = []
            for c in 0..<cols {
                let addr = CellAddress(col: c, row: r)
                let val = evaluated ? evaluate(cell: addr).displayString : rawValue(at: addr)
                if val.contains(",") || val.contains("\"") || val.contains("\n") {
                    let escaped = val.replacingOccurrences(of: "\"", with: "\"\"")
                    rowValues.append("\"\(escaped)\"")
                } else {
                    rowValues.append(val)
                }
            }
            lines.append(rowValues.joined(separator: ","))
        }
        // Sondaki tamamen boş satırları kırp
        while let last = lines.last, last.replacingOccurrences(of: ",", with: "").isEmpty {
            lines.removeLast()
        }
        return lines.joined(separator: "\n")
    }

    public static func fromCSV(_ csv: String) -> FormulaEngine {
        var engine = FormulaEngine()
        let lines = csv.split(whereSeparator: \.isNewline)
        for (rowIdx, line) in lines.enumerated() {
            let fields = parseCSVLine(String(line))
            for (colIdx, field) in fields.enumerated() {
                let trimmed = field.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty {
                    engine.cells[CellAddress(col: colIdx, row: rowIdx)] = trimmed
                }
            }
        }
        return engine
    }

    private static func parseCSVLine(_ line: String) -> [String] {
        var result: [String] = []
        var current = ""
        var inQuotes = false
        let chars = Array(line)
        var i = 0
        while i < chars.count {
            let ch = chars[i]
            if ch == "\"" {
                if inQuotes && i + 1 < chars.count && chars[i + 1] == "\"" {
                    current.append("\"")
                    i += 2
                    continue
                }
                inQuotes.toggle()
            } else if ch == "," && !inQuotes {
                result.append(current)
                current = ""
            } else {
                current.append(ch)
            }
            i += 1
        }
        result.append(current)
        return result
    }

    // MARK: - Dahili Değerlendirme

    fileprivate func evaluateCell(_ address: CellAddress, visited: Set<CellAddress>) -> CalcValue {
        if visited.contains(address) {
            return .error(.circular)
        }
        guard let raw = cells[address], !raw.isEmpty else {
            return .empty
        }
        var nextVisited = visited
        nextVisited.insert(address)
        return evaluateRaw(raw, visited: nextVisited)
    }

    private func evaluateRaw(_ raw: String, visited: Set<CellAddress>) -> CalcValue {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return .empty }
        if !trimmed.hasPrefix("=") {
            if let num = Double(trimmed.replacingOccurrences(of: ",", with: ".")) {
                return .number(num)
            }
            let upper = trimmed.uppercased()
            if upper == "TRUE" { return .bool(true) }
            if upper == "FALSE" { return .bool(false) }
            return .text(trimmed)
        }

        var tokenizer = FormulaTokenizer(trimmed)
        let tokens = tokenizer.tokenize()
        guard !tokens.isEmpty else { return .empty }

        var parser = FormulaParser(tokens: tokens, engine: self, visited: visited)
        return parser.parseComparison()
    }

    fileprivate func expandRange(from start: CellAddress, to end: CellAddress, visited: Set<CellAddress>) -> [CalcValue] {
        let minRow = min(start.row, end.row)
        let maxRow = max(start.row, end.row)
        let minCol = min(start.col, end.col)
        let maxCol = max(start.col, end.col)

        var values: [CalcValue] = []
        for r in minRow...maxRow {
            for c in minCol...maxCol {
                values.append(evaluateCell(CellAddress(col: c, row: r), visited: visited))
            }
        }
        return values
    }
}

// MARK: - Recursive Descent Parser

private struct FormulaParser {
    private let tokens: [FormulaToken]
    private let engine: FormulaEngine
    private let visited: Set<CellAddress>
    private var idx: Int = 0

    init(tokens: [FormulaToken], engine: FormulaEngine, visited: Set<CellAddress>) {
        self.tokens = tokens
        self.engine = engine
        self.visited = visited
    }

    private var current: FormulaToken? {
        idx < tokens.count ? tokens[idx] : nil
    }

    mutating func parseComparison() -> CalcValue {
        var left = parseAddSub()
        while case .op(let op) = current, ["=", "==", "<>", "!=", "<", "<=", ">", ">="].contains(op) {
            idx += 1
            let right = parseAddSub()
            left = applyComparison(op, left, right)
        }
        return left
    }

    private mutating func parseAddSub() -> CalcValue {
        var left = parseMulDiv()
        while case .op(let op) = current, op == "+" || op == "-" {
            idx += 1
            let right = parseMulDiv()
            left = applyBinaryArithmetic(op, left, right)
        }
        return left
    }

    private mutating func parseMulDiv() -> CalcValue {
        var left = parsePower()
        while case .op(let op) = current, op == "*" || op == "/" {
            idx += 1
            let right = parsePower()
            left = applyBinaryArithmetic(op, left, right)
        }
        return left
    }

    private mutating func parsePower() -> CalcValue {
        let base = parseUnary()
        if case .op("^") = current {
            idx += 1
            let exp = parsePower()
            return applyBinaryArithmetic("^", base, exp)
        }
        return base
    }

    private mutating func parseUnary() -> CalcValue {
        if case .op("-") = current {
            idx += 1
            let val = parseUnary()
            if case .error = val { return val }
            guard let num = val.numericValue else { return .error(.value) }
            return .number(-num)
        }
        if case .op("+") = current {
            idx += 1
            return parseUnary()
        }
        return parsePrimary()
    }

    private mutating func parsePrimary() -> CalcValue {
        guard let token = current else { return .empty }
        switch token {
        case .number(let n):
            idx += 1
            return .number(n)
        case .string(let s):
            idx += 1
            return .text(s)
        case .cell(let addr):
            idx += 1
            return engine.evaluateCell(addr, visited: visited)
        case .range:
            idx += 1
            return .error(.value)
        case .lparen:
            idx += 1
            let value = parseComparison()
            if case .rparen = current { idx += 1 }
            return value
        case .identifier(let name):
            idx += 1
            if name == "TRUE" { return .bool(true) }
            if name == "FALSE" { return .bool(false) }
            if case .lparen = current {
                return parseFunctionCall(name: name)
            }
            return .error(.name)
        default:
            idx += 1
            return .error(.value)
        }
    }

    private mutating func parseFunctionCall(name: String) -> CalcValue {
        idx += 1 // skip '('
        var rawArgs: [[CalcValue]] = []

        if current != .rparen {
            while idx < tokens.count {
                if case .range(let start, let end) = current {
                    idx += 1
                    rawArgs.append(engine.expandRange(from: start, to: end, visited: visited))
                } else {
                    rawArgs.append([parseComparison()])
                }
                if case .comma = current {
                    idx += 1
                } else {
                    break
                }
            }
        }
        if case .rparen = current { idx += 1 }

        return evaluateFunction(name: name, argGroups: rawArgs)
    }

    private func evaluateFunction(name: String, argGroups: [[CalcValue]]) -> CalcValue {
        let flat = argGroups.flatMap { $0 }

        // IF özel işlenir (kısa devre hata yayılımı)
        if name == "IF" {
            guard argGroups.count >= 2 else { return .error(.value) }
            let cond = argGroups[0].first ?? .empty
            if case .error = cond { return cond }
            guard let boolVal = cond.boolValue else { return .error(.value) }
            if boolVal {
                return argGroups[1].first ?? .empty
            } else {
                return argGroups.count >= 3 ? (argGroups[2].first ?? .bool(false)) : .bool(false)
            }
        }

        // Diğer fonksiyonlarda herhangi bir argüman hatası varsa yay
        if let firstErr = flat.first(where: { if case .error = $0 { return true }; return false }) {
            return firstErr
        }

        let numbers: [Double] = flat.compactMap { val in
            switch val {
            case .number(let n): return n
            default: return nil
            }
        }

        switch name {
        case "SUM":
            return .number(numbers.reduce(0.0, +))
        case "AVERAGE", "AVG":
            guard !numbers.isEmpty else { return .error(.div0) }
            return .number(numbers.reduce(0.0, +) / Double(numbers.count))
        case "MIN":
            guard let m = numbers.min() else { return .number(0.0) }
            return .number(m)
        case "MAX":
            guard let m = numbers.max() else { return .number(0.0) }
            return .number(m)
        case "COUNT":
            return .number(Double(numbers.count))
        case "MEDIAN":
            guard !numbers.isEmpty else { return .error(.num) }
            let sorted = numbers.sorted()
            let mid = sorted.count / 2
            if sorted.count % 2 == 0 {
                return .number((sorted[mid - 1] + sorted[mid]) / 2.0)
            }
            return .number(sorted[mid])
        case "STDEV", "STDEV.S":
            guard numbers.count >= 2 else { return .error(.div0) }
            let mean = numbers.reduce(0.0, +) / Double(numbers.count)
            let variance = numbers.reduce(0.0) { $0 + pow($1 - mean, 2.0) } / Double(numbers.count - 1)
            return .number(sqrt(variance))
        case "ABS":
            guard let x = flat.first?.numericValue else { return .error(.value) }
            return .number(abs(x))
        case "SQRT":
            guard let x = flat.first?.numericValue else { return .error(.value) }
            guard x >= 0 else { return .error(.num) }
            return .number(sqrt(x))
        case "LN":
            guard let x = flat.first?.numericValue else { return .error(.value) }
            guard x > 0 else { return .error(.num) }
            return .number(log(x))
        case "LOG10":
            guard let x = flat.first?.numericValue else { return .error(.value) }
            guard x > 0 else { return .error(.num) }
            return .number(log10(x))
        case "ROUND":
            guard let x = argGroups.first?.first?.numericValue else { return .error(.value) }
            let digits = argGroups.count >= 2 ? Int(argGroups[1].first?.numericValue ?? 0) : 0
            let factor = pow(10.0, Double(digits))
            return .number((x * factor).rounded() / factor)
        default:
            return .error(.name)
        }
    }

    private func applyBinaryArithmetic(_ op: String, _ lhs: CalcValue, _ rhs: CalcValue) -> CalcValue {
        if case .error = lhs { return lhs }
        if case .error = rhs { return rhs }
        guard let a = lhs.numericValue, let b = rhs.numericValue else {
            return .error(.value)
        }
        switch op {
        case "+": return .number(a + b)
        case "-": return .number(a - b)
        case "*": return .number(a * b)
        case "/":
            guard b != 0 else { return .error(.div0) }
            return .number(a / b)
        case "^":
            return .number(pow(a, b))
        default:
            return .error(.value)
        }
    }

    private func applyComparison(_ op: String, _ lhs: CalcValue, _ rhs: CalcValue) -> CalcValue {
        if case .error = lhs { return lhs }
        if case .error = rhs { return rhs }
        if let a = lhs.numericValue, let b = rhs.numericValue {
            switch op {
            case "=", "==": return .bool(a == b)
            case "<>", "!=": return .bool(a != b)
            case "<": return .bool(a < b)
            case "<=": return .bool(a <= b)
            case ">": return .bool(a > b)
            case ">=": return .bool(a >= b)
            default: return .error(.value)
            }
        }
        let sa = lhs.displayString
        let sb = rhs.displayString
        switch op {
        case "=", "==": return .bool(sa == sb)
        case "<>", "!=": return .bool(sa != sb)
        case "<": return .bool(sa < sb)
        case "<=": return .bool(sa <= sb)
        case ">": return .bool(sa > sb)
        case ">=": return .bool(sa >= sb)
        default: return .error(.value)
        }
    }
}
