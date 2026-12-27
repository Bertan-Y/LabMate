import Observation
import SwiftUI

import LabMateCore

// MARK: - Microplate Format & Kuyu Tipleri

public enum MicroplateFormat: String, CaseIterable, Identifiable, Sendable {
    case well24 = "24-Well"
    case well48 = "48-Well"
    case well96 = "96-Well"
    case well384 = "384-Well"

    public var id: String { rawValue }

    public var rows: Int {
        switch self {
        case .well24: return 4
        case .well48: return 6
        case .well96: return 8
        case .well384: return 16
        }
    }

    public var cols: Int {
        switch self {
        case .well24: return 6
        case .well48: return 8
        case .well96: return 12
        case .well384: return 24
        }
    }

    public var rowLabels: [String] {
        let alphabet = Array("ABCDEFGHIJKLMNOP")
        return (0..<rows).map { String(alphabet[$0]) }
    }
}

public enum MicroplateWellKind: String, CaseIterable, Identifiable, Codable, Hashable, Sendable {
    case sample = "SAMPLE"
    case positiveControl = "POS_CTRL"
    case negativeControl = "NEG_CTRL"
    case standard = "STANDARD"
    case empty = "EMPTY"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .sample: return "Örnek"
        case .positiveControl: return "Pozitif Kontrol"
        case .negativeControl: return "Negatif Kontrol"
        case .standard: return "Standart"
        case .empty: return "Boş"
        }
    }

    public var shortCode: String {
        switch self {
        case .sample: return "Ö"
        case .positiveControl: return "+"
        case .negativeControl: return "−"
        case .standard: return "S"
        case .empty: return ""
        }
    }

    public var color: Color {
        switch self {
        case .sample: return Color(red: 0.00, green: 0.78, blue: 0.59)
        case .positiveControl: return Color(red: 0.24, green: 0.86, blue: 0.52)
        case .negativeControl: return Color(red: 0.96, green: 0.32, blue: 0.32)
        case .standard: return Color(red: 0.96, green: 0.65, blue: 0.14)
        case .empty: return Color.gray.opacity(0.25)
        }
    }
}

public struct MicroplateWellCell: Codable, Identifiable, Hashable, Sendable {
    public let id: String
    public var kind: MicroplateWellKind
    public var note: String
    public var concentration: String
    public var unit: String

    public init(
        id: String,
        kind: MicroplateWellKind = .empty,
        note: String = "",
        concentration: String = "",
        unit: String = "µM"
    ) {
        self.id = id
        self.kind = kind
        self.note = note
        self.concentration = concentration
        self.unit = unit
    }
}

// MARK: - MicroplateViewModel

@MainActor
@Observable
public final class MicroplateViewModel {
    public var format: MicroplateFormat = .well96
    public var cells: [String: MicroplateWellCell] = [:]
    public var selectedWellId: String?
    public var activeBrush: MicroplateWellKind = .sample
    public var isPaintMode: Bool = true

    public init(format: MicroplateFormat = .well96) {
        self.format = format
    }

    public func cell(for wellId: String) -> MicroplateWellCell {
        cells[wellId] ?? MicroplateWellCell(id: wellId)
    }

    public func handleTap(wellId: String) {
        selectedWellId = wellId
        if isPaintMode {
            var current = cell(for: wellId)
            if current.kind == activeBrush && activeBrush != .empty {
                current.kind = .empty
            } else {
                current.kind = activeBrush
            }
            if current.kind == .empty && current.note.isEmpty && current.concentration.isEmpty {
                cells.removeValue(forKey: wellId)
            } else {
                cells[wellId] = current
            }
        }
    }

    public func updateWell(
        _ wellId: String,
        kind: MicroplateWellKind,
        note: String,
        concentration: String,
        unit: String
    ) {
        let updated = MicroplateWellCell(
            id: wellId,
            kind: kind,
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            concentration: concentration.trimmingCharacters(in: .whitespacesAndNewlines),
            unit: unit.trimmingCharacters(in: .whitespacesAndNewlines)
        )
        if updated.kind == .empty && updated.note.isEmpty && updated.concentration.isEmpty {
            cells.removeValue(forKey: wellId)
        } else {
            cells[wellId] = updated
        }
    }

    public func clearAll() {
        cells.removeAll()
        selectedWellId = nil
    }

    public var filledCount: Int {
        cells.values.filter { $0.kind != .empty }.count
    }

    public func count(for kind: MicroplateWellKind) -> Int {
        cells.values.filter { $0.kind == kind }.count
    }

    public func exportCSV() -> String {
        var lines: [String] = []
        lines.append("Well,Tip,Konsantrasyon,Birim,Not")
        for rowLabel in format.rowLabels {
            for col in 1...format.cols {
                let wellId = "\(rowLabel)\(col)"
                guard let cell = cells[wellId], cell.kind != .empty || !cell.note.isEmpty else { continue }
                let safeNote = cell.note.replacingOccurrences(of: ",", with: ";")
                lines.append("\(wellId),\(cell.kind.displayName),\(cell.concentration),\(cell.unit),\(safeNote)")
            }
        }
        return lines.joined(separator: "\n")
    }
}

// MARK: - MicroplateScreen

/// 24 / 48 / 96 / 384-kuyulu interaktif Microplate Tasarımcı ekranı —
/// Android `MicroplateScreen.kt` SwiftUI portu.
@MainActor
public struct MicroplateScreen: View {
    @State private var viewModel: MicroplateViewModel
    @Environment(\.labMateColors) private var colors

    @State private var showClearConfirm = false
    @State private var draftNote = ""
    @State private var draftConc = ""
    @State private var draftUnit = "µM"
    @State private var draftKind: MicroplateWellKind = .sample

    public init(viewModel: MicroplateViewModel? = nil) {
        self._viewModel = State(initialValue: viewModel ?? MicroplateViewModel())
    }

    private var wellSize: CGFloat {
        switch viewModel.format {
        case .well24: return 42
        case .well48: return 34
        case .well96: return 28
        case .well384: return 22
        }
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                formatAndModeControls
                brushPaletteBar
                plateGridCard
                summaryLegendCard
                if let wellId = viewModel.selectedWellId {
                    selectedWellInspector(wellId: wellId)
                }
            }
            .padding(16)
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("Microplate Tasarımcı")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                ShareLink(item: viewModel.exportCSV()) {
                    Image(systemName: "square.and.arrow.up")
                        .foregroundStyle(colors.accent)
                }
                .accessibilityLabel("CSV Dışa Aktar")

                Button(role: .destructive) {
                    showClearConfirm = true
                } label: {
                    Image(systemName: "trash")
                        .foregroundStyle(colors.danger)
                }
                .accessibilityLabel("Plakayı Temizle")
            }
        }
        .alert("Plakayı Temizle?", isPresented: $showClearConfirm) {
            Button("Vazgeç", role: .cancel) {}
            Button("Temizle", role: .destructive) {
                viewModel.clearAll()
            }
        } message: {
            Text("Tüm kuyu atamaları ve notları silinecektir.")
        }
        .onChange(of: viewModel.selectedWellId) { _, newId in
            guard let id = newId else { return }
            let cell = viewModel.cell(for: id)
            draftKind = cell.kind
            draftNote = cell.note
            draftConc = cell.concentration
            draftUnit = cell.unit.isEmpty ? "µM" : cell.unit
        }
    }

    // MARK: - Subviews

    private var formatAndModeControls: some View {
        VStack(spacing: 10) {
            Picker("Plaka Formatı", selection: $viewModel.format) {
                ForEach(MicroplateFormat.allCases) { fmt in
                    Text(fmt.rawValue).tag(fmt)
                }
            }
            .pickerStyle(.segmented)

            Toggle("Dokunarak Boya Modu", isOn: $viewModel.isPaintMode)
                .font(.subheadline)
                .tint(colors.accent)
        }
        .padding(12)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
    }

    private var brushPaletteBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(MicroplateWellKind.allCases) { kind in
                    let isSelected = viewModel.activeBrush == kind
                    Button {
                        viewModel.activeBrush = kind
                    } label: {
                        HStack(spacing: 6) {
                            Circle()
                                .fill(kind.color)
                                .frame(width: 10, height: 10)
                            Text(kind.displayName)
                                .font(.caption.weight(isSelected ? .bold : .medium))
                                .foregroundStyle(isSelected ? colors.onPrimary : colors.text)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 7)
                        .background(isSelected ? colors.accent : colors.background2)
                        .clipShape(Capsule())
                        .overlay(
                            Capsule().stroke(isSelected ? colors.accent : colors.border, lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private var plateGridCard: some View {
        ScrollView([.horizontal, .vertical], showsIndicators: true) {
            VStack(alignment: .leading, spacing: 4) {
                // Sütun başlıkları
                HStack(spacing: 4) {
                    Text("")
                        .frame(width: 22)
                    ForEach(1...viewModel.format.cols, id: \.self) { col in
                        Text("\(col)")
                            .font(.system(size: 10, weight: .bold, design: .monospaced))
                            .foregroundStyle(colors.text2)
                            .frame(width: wellSize)
                    }
                }

                // Satırlar
                ForEach(viewModel.format.rowLabels, id: \.self) { row in
                    HStack(spacing: 4) {
                        Text(row)
                            .font(.system(size: 11, weight: .bold, design: .monospaced))
                            .foregroundStyle(colors.accent)
                            .frame(width: 22)

                        ForEach(1...viewModel.format.cols, id: \.self) { col in
                            let wellId = "\(row)\(col)"
                            let cell = viewModel.cell(for: wellId)
                            let isSelected = viewModel.selectedWellId == wellId

                            Button {
                                viewModel.handleTap(wellId: wellId)
                            } label: {
                                ZStack {
                                    Circle()
                                        .fill(cell.kind.color)
                                        .frame(width: wellSize, height: wellSize)
                                    if !cell.kind.shortCode.isEmpty {
                                        Text(cell.kind.shortCode)
                                            .font(.system(size: wellSize * 0.42, weight: .bold))
                                            .foregroundStyle(.white)
                                    }
                                }
                                .overlay(
                                    Circle()
                                        .stroke(isSelected ? colors.text : colors.border, lineWidth: isSelected ? 2 : 0.75)
                                )
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("Kuyu \(wellId): \(cell.kind.displayName)")
                        }
                    }
                }
            }
            .padding(12)
        }
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(colors.border, lineWidth: 1))
    }

    private var summaryLegendCard: some View {
        HStack {
            Text("Dolu Kuyu: \(viewModel.filledCount) / \(viewModel.format.rows * viewModel.format.cols)")
                .font(.caption.weight(.semibold))
                .foregroundStyle(colors.text)
                .monospacedDigit()
            Spacer()
            Text("Ö:\(viewModel.count(for: .sample))  +:\(viewModel.count(for: .positiveControl))  −:\(viewModel.count(for: .negativeControl))  S:\(viewModel.count(for: .standard))")
                .font(.system(size: 11, weight: .medium, design: .monospaced))
                .foregroundStyle(colors.text2)
        }
        .padding(12)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(colors.border, lineWidth: 1))
    }

    private func selectedWellInspector(wellId: String) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Seçili Kuyu: \(wellId)")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(colors.accent)
                Spacer()
                Button("Uygula") {
                    viewModel.updateWell(
                        wellId,
                        kind: draftKind,
                        note: draftNote,
                        concentration: draftConc,
                        unit: draftUnit
                    )
                }
                .font(.caption.weight(.bold))
                .foregroundStyle(colors.onPrimary)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(colors.accent)
                .clipShape(Capsule())
                .buttonStyle(.plain)
            }

            Picker("Tip", selection: $draftKind) {
                ForEach(MicroplateWellKind.allCases) { kind in
                    Text(kind.displayName).tag(kind)
                }
            }
            .pickerStyle(.menu)

            HStack(spacing: 8) {
                TextField("Konsantrasyon", text: $draftConc)
                    .keyboardType(.decimalPad)
                    .textFieldStyle(.roundedBorder)
                TextField("Birim", text: $draftUnit)
                    .textFieldStyle(.roundedBorder)
                    .frame(width: 72)
            }

            TextField("Kuyu notu (isteğe bağlı)", text: $draftNote)
                .textFieldStyle(.roundedBorder)
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.accent.opacity(0.6), lineWidth: 1))
    }
}
