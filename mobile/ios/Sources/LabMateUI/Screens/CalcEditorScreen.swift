import SwiftUI

import LabMateCore

/// İnteraktif bilimsel tablo ve formül editörü — `FormulaEngine` üzerine kurulu SwiftUI ekranı.
///
/// Varsayılan `A–H` × `1–30` ızgara, satır/sütun ekleme, canlı formül çubuğu (`=SUM(A1:A5)`),
/// hızlı fonksiyon kısayolları ve `ShareLink` ile CSV dışa aktarma sunar.
@MainActor
public struct CalcEditorScreen: View {
    @Environment(\.labMateColors) private var colors

    @State private var engine = FormulaEngine()
    @State private var rowCount = 30
    @State private var colCount = 8 // A..H
    @State private var selectedAddress = CellAddress(col: 0, row: 0)
    @State private var formulaInput = ""
    @State private var showClearConfirm = false

    private static let quickFunctions = ["=SUM(", "=AVERAGE(", "=STDEV(", "=MIN(", "=MAX(", "=IF("]

    public init() {}

    public var body: some View {
        VStack(spacing: 0) {
            formulaBar
            quickFunctionsBar
            Divider().overlay(colors.border)
            spreadsheetGrid
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("Tablo / Calc Editörü")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Menu {
                    Button {
                        rowCount += 5
                    } label: {
                        Label("+5 Satır Ekle", systemImage: "plus.rectangle.on.rectangle")
                    }
                    Button {
                        colCount = min(26, colCount + 2)
                    } label: {
                        Label("+2 Sütun Ekle", systemImage: "rectangle.split.2x1")
                    }
                    Divider()
                    Button(role: .destructive) {
                        showClearConfirm = true
                    } label: {
                        Label("Tabloyu Temizle", systemImage: "trash")
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .foregroundStyle(colors.accent)
                }

                ShareLink(item: engine.exportCSV(rows: rowCount, cols: colCount, evaluated: true)) {
                    Image(systemName: "square.and.arrow.up")
                        .foregroundStyle(colors.accent)
                }
                .accessibilityLabel("CSV Dışa Aktar")
            }
        }
        .alert("Tabloyu Temizle?", isPresented: $showClearConfirm) {
            Button("Vazgeç", role: .cancel) {}
            Button("Temizle", role: .destructive) {
                engine = FormulaEngine()
                formulaInput = ""
            }
        } message: {
            Text("Tüm hücre verileri ve formüller silinecektir.")
        }
    }

    // MARK: - Formül Çubuğu

    private var formulaBar: some View {
        HStack(spacing: 10) {
            Text(selectedAddress.label)
                .font(.system(size: 13, weight: .bold, design: .monospaced))
                .foregroundStyle(colors.onPrimary)
                .frame(width: 44, height: 32)
                .background(colors.accent)
                .clipShape(RoundedRectangle(cornerRadius: 8))

            TextField("Değer veya formül (=SUM(A1:A5))", text: $formulaInput)
                .font(.system(size: 13, design: .monospaced))
                .textFieldStyle(.roundedBorder)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .onSubmit {
                    commitFormula()
                }

            Button {
                commitFormula()
            } label: {
                Image(systemName: "checkmark.circle.fill")
                    .font(.title3)
                    .foregroundStyle(colors.accent)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Hücreyi Uygula")
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(colors.background2)
    }

    private var quickFunctionsBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(Self.quickFunctions, id: \.self) { fn in
                    Button {
                        formulaInput = fn
                    } label: {
                        Text(fn)
                            .font(.system(size: 11, weight: .semibold, design: .monospaced))
                            .foregroundStyle(colors.accent)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(colors.accentDim)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 12)
            .padding(.bottom, 8)
        }
        .background(colors.background2)
    }

    // MARK: - Hücre Izgarası

    private var spreadsheetGrid: some View {
        ScrollView([.horizontal, .vertical]) {
            LazyVStack(alignment: .leading, spacing: 0) {
                // Sütun başlıkları (A..H...)
                HStack(spacing: 0) {
                    Text("#")
                        .font(.system(size: 11, weight: .bold, design: .monospaced))
                        .foregroundStyle(colors.text3)
                        .frame(width: 38, height: 30)
                        .background(colors.background3)
                        .border(colors.border, width: 0.5)

                    ForEach(0..<colCount, id: \.self) { col in
                        Text(CellAddress.columnName(for: col))
                            .font(.system(size: 11, weight: .bold, design: .monospaced))
                            .foregroundStyle(selectedAddress.col == col ? colors.accent : colors.text2)
                            .frame(width: 84, height: 30)
                            .background(colors.background3)
                            .border(colors.border, width: 0.5)
                    }
                }

                // Satırlar (1..30...)
                ForEach(0..<rowCount, id: \.self) { row in
                    HStack(spacing: 0) {
                        Text("\(row + 1)")
                            .font(.system(size: 11, weight: .bold, design: .monospaced))
                            .foregroundStyle(selectedAddress.row == row ? colors.accent : colors.text2)
                            .frame(width: 38, height: 34)
                            .background(colors.background3)
                            .border(colors.border, width: 0.5)

                        ForEach(0..<colCount, id: \.self) { col in
                            let addr = CellAddress(col: col, row: row)
                            let evaluated = engine.evaluate(cell: addr)
                            let isSelected = selectedAddress == addr

                            Button {
                                selectCell(addr)
                            } label: {
                                Text(evaluated.displayString)
                                    .font(.system(size: 12, design: .monospaced))
                                    .foregroundStyle(cellTextColor(for: evaluated))
                                    .lineLimit(1)
                                    .frame(width: 84, height: 34, alignment: .trailing)
                                    .padding(.horizontal, 4)
                                    .background(isSelected ? colors.accentDim : colors.background2)
                                    .overlay(
                                        Rectangle()
                                            .stroke(isSelected ? colors.accent : colors.border, lineWidth: isSelected ? 1.5 : 0.5)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    // MARK: - Yardımcılar

    private func selectCell(_ address: CellAddress) {
        if address != selectedAddress {
            commitFormula()
        }
        selectedAddress = address
        formulaInput = engine.rawValue(at: address)
    }

    private func commitFormula() {
        engine.setCell(selectedAddress, raw: formulaInput)
    }

    private func cellTextColor(for value: CalcValue) -> Color {
        if case .error = value {
            return colors.danger
        }
        return colors.text
    }
}
