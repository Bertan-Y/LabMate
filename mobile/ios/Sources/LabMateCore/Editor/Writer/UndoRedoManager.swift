import Foundation

// MARK: - UndoRedoManager

/// Generic geri al / yinele yığını — Android `UndoRedoManager.kt` Swift 6 `Sendable` portu.
public struct UndoRedoManager<State: Equatable & Sendable>: Sendable {
    public let maxCapacity: Int
    private var undoStack: [State] = []
    private var redoStack: [State] = []

    public init(maxCapacity: Int = 200) {
        self.maxCapacity = max(1, maxCapacity)
    }

    public var canUndo: Bool { !undoStack.isEmpty }
    public var canRedo: Bool { !redoStack.isEmpty }
    public var undoCount: Int { undoStack.count }
    public var redoCount: Int { redoStack.count }

    /// Mevcut durumu geri alma yığınına kaydeder ve yineleme yığınını temizler.
    public mutating func saveState(_ state: State) {
        if undoStack.last == state { return }
        if undoStack.count >= maxCapacity {
            undoStack.removeFirst()
        }
        undoStack.append(state)
        redoStack.removeAll()
    }

    /// Bir önceki duruma döner; mevcut durumu yineleme yığınına ekler.
    public mutating func undo(current: State) -> State? {
        guard let previous = undoStack.popLast() else { return nil }
        redoStack.append(current)
        return previous
    }

    /// Bir sonraki duruma ilerler; mevcut durumu geri alma yığınına ekler.
    public mutating func redo(current: State) -> State? {
        guard let next = redoStack.popLast() else { return nil }
        undoStack.append(current)
        return next
    }

    public mutating func clear() {
        undoStack.removeAll()
        redoStack.removeAll()
    }
}

// MARK: - Markdown & LaTeX Yardımcıları

public enum MarkdownLatexHelper: Sendable {
    public struct QuickSnippet: Identifiable, Sendable {
        public let id: String
        public let label: String
        public let insertion: String

        public init(label: String, insertion: String) {
            self.id = label
            self.label = label
            self.insertion = insertion
        }
    }

    public static let scientificSnippets: [QuickSnippet] = [
        QuickSnippet(label: "µ", insertion: "µ"),
        QuickSnippet(label: "°C", insertion: "°C"),
        QuickSnippet(label: "±", insertion: "±"),
        QuickSnippet(label: "→", insertion: "→"),
        QuickSnippet(label: "α", insertion: "α"),
        QuickSnippet(label: "β", insertion: "β"),
        QuickSnippet(label: "\\frac{}{}", insertion: "\\frac{a}{b}"),
        QuickSnippet(label: "\\alpha", insertion: "\\alpha"),
        QuickSnippet(label: "Tablo", insertion: "\n| Parametre | Değer | Birim |\n|---|---|---|\n| Örnek | 1.0 | mM |\n")
    ]

    /// Markdown + temel LaTeX komutlarını (`\frac{a}{b}`, `\alpha`, `\beta`, `\mu`, `\pm`, `\rightarrow`)
    /// `WKWebView` içinde çevrimdışı (sıfır CDN/3. parti bağımlılık) gösterilebilecek HTML'e çevirir.
    public static func renderHTML(markdown: String, isDark: Bool) -> String {
        let bg = isDark ? "#070C14" : "#EEF4FA"
        let card = isDark ? "#0C1422" : "#FFFFFF"
        let fg = isDark ? "#CCE4F7" : "#0B1928"
        let accent = isDark ? "#00C896" : "#007A5E"
        let border = isDark ? "#1C2E44" : "#C8D9E8"

        let lines = markdown.components(separatedBy: .newlines)
        var bodyParts: [String] = []
        var inList = false

        for rawLine in lines {
            let trimmed = rawLine.trimmingCharacters(in: .whitespaces)
            if trimmed.hasPrefix("- ") || trimmed.hasPrefix("* ") {
                if !inList {
                    bodyParts.append("<ul>")
                    inList = true
                }
                let item = formatInline(String(trimmed.dropFirst(2)))
                bodyParts.append("<li>\(item)</li>")
                continue
            } else if inList {
                bodyParts.append("</ul>")
                inList = false
            }

            if trimmed.isEmpty {
                bodyParts.append("<br/>")
            } else if trimmed.hasPrefix("### ") {
                bodyParts.append("<h3>\(formatInline(String(trimmed.dropFirst(4))))</h3>")
            } else if trimmed.hasPrefix("## ") {
                bodyParts.append("<h2>\(formatInline(String(trimmed.dropFirst(3))))</h2>")
            } else if trimmed.hasPrefix("# ") {
                bodyParts.append("<h1>\(formatInline(String(trimmed.dropFirst(2))))</h1>")
            } else if trimmed.hasPrefix("|") && trimmed.hasSuffix("|") {
                if trimmed.contains("---") { continue }
                let cells = trimmed.split(separator: "|").map { formatInline($0.trimmingCharacters(in: .whitespaces)) }
                let row = cells.map { "<td>\($0)</td>" }.joined()
                bodyParts.append("<table class='lm-tbl'><tr>\(row)</tr></table>")
            } else {
                bodyParts.append("<p>\(formatInline(rawLine))</p>")
            }
        }
        if inList {
            bodyParts.append("</ul>")
        }

        return """
        <!DOCTYPE html>
        <html>
        <head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <style>
          body { font-family: -apple-system, BlinkMacSystemFont, sans-serif; background: \(bg); color: \(fg); padding: 16px; line-height: 1.55; margin: 0; }
          h1, h2, h3 { color: \(accent); margin-top: 14px; }
          code { background: \(card); border: 1px solid \(border); padding: 2px 5px; border-radius: 5px; font-family: ui-monospace, monospace; font-size: 0.9em; }
          .frac { display: inline-flex; flex-direction: column; vertical-align: middle; text-align: center; font-size: 0.85em; margin: 0 3px; }
          .frac .num { border-bottom: 1px solid \(fg); padding: 0 3px; }
          .lm-tbl { width: 100%; border-collapse: collapse; margin: 4px 0; background: \(card); }
          .lm-tbl td { border: 1px solid \(border); padding: 6px 8px; font-size: 0.9em; }
        </style>
        </head>
        <body>
        \(bodyParts.joined(separator: "\n"))
        </body>
        </html>
        """
    }

    private static func formatInline(_ text: String) -> String {
        var out = text
            .replacingOccurrences(of: "&", with: "&amp;")
            .replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;")

        // Temel LaTeX sembolleri
        let replacements: [(String, String)] = [
            ("\\alpha", "α"),
            ("\\beta", "β"),
            ("\\gamma", "γ"),
            ("\\delta", "δ"),
            ("\\mu", "µ"),
            ("\\pm", "±"),
            ("\\times", "×"),
            ("\\rightarrow", "→"),
            ("\\degree", "°")
        ]
        for (k, v) in replacements {
            out = out.replacingOccurrences(of: k, with: v)
        }

        // \frac{a}{b} -> görsel kesir
        if let fracRegex = try? NSRegularExpression(pattern: #"\\frac\{([^}]+)\}\{([^}]+)\}"#) {
            let range = NSRange(out.startIndex..<out.endIndex, in: out)
            out = fracRegex.stringByReplacingMatches(
                in: out,
                range: range,
                withTemplate: "<span class='frac'><span class='num'>$1</span><span>$2</span></span>"
            )
        }

        // **bold**
        if let boldRegex = try? NSRegularExpression(pattern: #"\*\*([^*]+)\*\*"#) {
            let range = NSRange(out.startIndex..<out.endIndex, in: out)
            out = boldRegex.stringByReplacingMatches(in: out, range: range, withTemplate: "<strong>$1</strong>")
        }

        // `code`
        if let codeRegex = try? NSRegularExpression(pattern: #"`([^`]+)`"#) {
            let range = NSRange(out.startIndex..<out.endIndex, in: out)
            out = codeRegex.stringByReplacingMatches(in: out, range: range, withTemplate: "<code>$1</code>")
        }

        return out
    }
}
