import XCTest
@testable import LabMateCore

final class EditorsAndAssistantTests: XCTestCase {

    // MARK: - FormulaEngine

    func testFormulaEngine_ArithmeticAndPrecedence() {
        let engine = FormulaEngine()
        XCTAssertEqual(engine.evaluateExpression("=2+3*4"), .number(14))
        XCTAssertEqual(engine.evaluateExpression("=(2+3)*4"), .number(20))
        XCTAssertEqual(engine.evaluateExpression("=2^3+1"), .number(9))
        XCTAssertEqual(engine.evaluateExpression("=10/0"), .error(.div0))
    }

    func testFormulaEngine_RangeFunctionsSumAverageStdevIf() {
        var engine = FormulaEngine()
        engine.setCell("A1", raw: "10")
        engine.setCell("A2", raw: "20")
        engine.setCell("A3", raw: "30")
        engine.setCell("A4", raw: "40")

        engine.setCell("B1", raw: "=SUM(A1:A4)")
        engine.setCell("B2", raw: "=AVERAGE(A1:A4)")
        engine.setCell("B3", raw: "=MIN(A1:A4)")
        engine.setCell("B4", raw: "=MAX(A1:A4)")
        engine.setCell("B5", raw: "=COUNT(A1:A4)")
        engine.setCell("B6", raw: "=MEDIAN(A1:A4)")
        engine.setCell("B7", raw: "=STDEV(A1:A4)")
        engine.setCell("B8", raw: "=IF(B1>50, \"YUKSEK\", \"DUSUK\")")

        XCTAssertEqual(engine.evaluate(label: "B1"), .number(100))
        XCTAssertEqual(engine.evaluate(label: "B2"), .number(25))
        XCTAssertEqual(engine.evaluate(label: "B3"), .number(10))
        XCTAssertEqual(engine.evaluate(label: "B4"), .number(40))
        XCTAssertEqual(engine.evaluate(label: "B5"), .number(4))
        XCTAssertEqual(engine.evaluate(label: "B6"), .number(25))

        if case .number(let stdev) = engine.evaluate(label: "B7") {
            // Sample stdev of [10, 20, 30, 40] = sqrt(500 / 3) ≈ 12.909944
            XCTAssertEqual(stdev, 12.909944487358056, accuracy: 1e-6)
        } else {
            XCTFail("Expected number for STDEV")
        }

        XCTAssertEqual(engine.evaluate(label: "B8"), .text("YUKSEK"))
    }

    func testFormulaEngine_MathFunctions() {
        let engine = FormulaEngine()
        XCTAssertEqual(engine.evaluateExpression("=ABS(-7.5)"), .number(7.5))
        XCTAssertEqual(engine.evaluateExpression("=SQRT(81)"), .number(9))
        XCTAssertEqual(engine.evaluateExpression("=LOG10(1000)"), .number(3))
        XCTAssertEqual(engine.evaluateExpression("=ROUND(3.14159, 2)"), .number(3.14))
        if case .number(let lnVal) = engine.evaluateExpression("=LN(1)") {
            XCTAssertEqual(lnVal, 0.0, accuracy: 1e-9)
        } else {
            XCTFail("Expected number for LN(1)")
        }
    }

    func testFormulaEngine_CircularReferenceDetected() {
        var engine = FormulaEngine()
        engine.setCell("A1", raw: "=B1+1")
        engine.setCell("B1", raw: "=A1+1")
        XCTAssertEqual(engine.evaluate(label: "A1"), .error(.circular))
        XCTAssertEqual(engine.evaluate(label: "B1"), .error(.circular))
    }

    func testFormulaEngine_CSVRoundTrip() {
        var engine = FormulaEngine()
        engine.setCell("A1", raw: "Örnek")
        engine.setCell("B1", raw: "Değer")
        engine.setCell("A2", raw: "S1")
        engine.setCell("B2", raw: "12.5")
        engine.setCell("A3", raw: "Toplam")
        engine.setCell("B3", raw: "=B2*2")

        let csv = engine.exportCSV(rows: 3, cols: 2, evaluated: true)
        XCTAssertTrue(csv.contains("Örnek,Değer"))
        XCTAssertTrue(csv.contains("Toplam,25"))

        let imported = FormulaEngine.fromCSV(csv)
        XCTAssertEqual(imported.evaluate(label: "A1"), .text("Örnek"))
        XCTAssertEqual(imported.evaluate(label: "B3"), .number(25))
    }

    // MARK: - UndoRedoManager

    func testUndoRedoManager_StackAndCapacity() {
        var manager = UndoRedoManager<String>(maxCapacity: 3)
        XCTAssertFalse(manager.canUndo)
        XCTAssertFalse(manager.canRedo)

        manager.saveState("v1")
        manager.saveState("v2")
        manager.saveState("v3")
        manager.saveState("v4") // maxCapacity = 3 -> drops "v1"

        XCTAssertEqual(manager.undoCount, 3)
        XCTAssertEqual(manager.undo(current: "v5"), "v4")
        XCTAssertEqual(manager.undo(current: "v4"), "v3")
        XCTAssertTrue(manager.canRedo)
        XCTAssertEqual(manager.redo(current: "v3"), "v4")

        // Saving new state clears redo stack
        manager.saveState("v4-edited")
        XCTAssertFalse(manager.canRedo)
    }

    func testMarkdownLatexHelper_RendersHTML() {
        let html = MarkdownLatexHelper.renderHTML(markdown: "# Başlık\n\\frac{a}{b} \\alpha", isDark: true)
        XCTAssertTrue(html.contains("<h1>Başlık</h1>"))
        XCTAssertTrue(html.contains("α"))
        XCTAssertTrue(html.contains("class='frac'"))
    }

    // MARK: - VoiceCommandParser

    func testVoiceCommandParser_TurkishAndEnglishCommands() {
        XCTAssertEqual(
            VoiceCommandParser.parse("5 dakika zamanlayıcı başlat"),
            .startTimer(seconds: 300, label: "Sesli Zamanlayıcı")
        )
        XCTAssertEqual(
            VoiceCommandParser.parse("start timer 30 seconds"),
            .startTimer(seconds: 30, label: "Sesli Zamanlayıcı")
        )
        XCTAssertEqual(
            VoiceCommandParser.parse("not ekle: pH 7.4 ölçüldü"),
            .addNote(text: "pH 7.4 ölçüldü")
        )
        XCTAssertEqual(VoiceCommandParser.parse("sonraki adım"), .nextStep)
        XCTAssertEqual(VoiceCommandParser.parse("previous step"), .previousStep)
        XCTAssertEqual(VoiceCommandParser.parse("tekrar oku"), .repeatStep)
        XCTAssertEqual(VoiceCommandParser.parse("son notu oku"), .readNotebook)
        XCTAssertEqual(
            VoiceCommandParser.parse("seyrelt 10 M hedef 0.5 M 100 mL"),
            .calculateDilution(c1: 10.0, c2: 0.5, v2: 100.0)
        )
        XCTAssertEqual(
            VoiceCommandParser.parse("molarite 1 M 500 mL 58.44"),
            .calculateMolarity(molarityM: 1.0, volumeMl: 500.0, molecularWeight: 58.44)
        )
        XCTAssertEqual(
            VoiceCommandParser.parse("rastgele anlamsız cümle"),
            .unknown(raw: "rastgele anlamsız cümle")
        )
    }
}
