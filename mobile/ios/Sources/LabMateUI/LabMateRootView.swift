import SwiftUI

import LabMateCore

// MARK: - Kök Sekmeler

public enum LabMateRootTab: String, CaseIterable, Identifiable, Sendable {
    case projects = "Projeler"
    case inventory = "Envanter"
    case tools = "Araçlar"
    case settings = "Ayarlar"

    public var id: String { rawValue }
}

// MARK: - LabMateRootView

/// LabMate iOS kök navigasyon görünümü (`TabView`: Projeler, Envanter, Araçlar, Ayarlar).
///
/// `@Observable` `LabMateViewModel` örneğini yönetir, ilk açılışta `loadAll()` çağırır
/// ve tüm alt ekranlara `LabMateTheme` uygular.
@MainActor
public struct LabMateRootView: View {
    @State private var viewModel: LabMateViewModel
    @State private var selectedTab: LabMateRootTab = .projects
    @State private var useLightTheme: Bool = false

    public init(viewModel: LabMateViewModel? = nil) {
        let resolvedViewModel = viewModel ?? LabMateViewModel(
            repository: LabMateRepository(),
            auditTrail: AuditTrailStore()
        )
        self._viewModel = State(initialValue: resolvedViewModel)
    }

    private var activePalette: LabMatePalette {
        useLightTheme ? LabMateColors.light : LabMateColors.dark
    }

    public var body: some View {
        TabView(selection: $selectedTab) {
            HomeScreen(viewModel: viewModel)
                .tabItem {
                    Label(LabMateRootTab.projects.rawValue, systemImage: "folder.fill")
                }
                .tag(LabMateRootTab.projects)

            GlobalInventoryTabView(viewModel: viewModel)
                .tabItem {
                    Label(LabMateRootTab.inventory.rawValue, systemImage: "shippingbox.fill")
                }
                .tag(LabMateRootTab.inventory)

            LabToolsTabView(viewModel: viewModel)
                .tabItem {
                    Label(LabMateRootTab.tools.rawValue, systemImage: "wrench.and.screwdriver.fill")
                }
                .tag(LabMateRootTab.tools)

            SettingsScreen(
                viewModel: viewModel,
                useLightTheme: $useLightTheme
            )
            .tabItem {
                Label(LabMateRootTab.settings.rawValue, systemImage: "gearshape.fill")
            }
            .tag(LabMateRootTab.settings)
        }
        .labMateTheme(palette: activePalette)
        .tint(activePalette.accent)
        .preferredColorScheme(useLightTheme ? .light : .dark)
        .task {
            await viewModel.loadAll()
        }
    }
}

// MARK: - Envanter Sekmesi (Global)

@MainActor
private struct GlobalInventoryTabView: View {
    @Bindable var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors

    @State private var searchText = ""
    @State private var onlyLowStock = false
    @State private var showAddSheet = false

    private var visibleRecords: [EnvanterKayit] {
        let active = viewModel.inventoryRecords.filter { record in
            guard let deleted = record.silindi else { return true }
            return deleted.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }
        let filteredByStock = onlyLowStock ? active.filter(\.uyariGerekir) : active
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return filteredByStock }
        let locale = Locale(identifier: "tr_TR")
        let needle = q.lowercased(with: locale)
        return filteredByStock.filter {
            $0.ad.lowercased(with: locale).contains(needle) ||
            $0.lokasyon.lowercased(with: locale).contains(needle)
        }
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Toggle("Sadece Düşük Stoklu Kayıtlar", isOn: $onlyLowStock)
                        .tint(colors.warning)
                        .listRowBackground(colors.background2)
                }

                if visibleRecords.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "shippingbox")
                            .font(.system(size: 36))
                            .foregroundStyle(colors.text3)
                        Text(onlyLowStock ? "Düşük stok uyarısı yok" : "Envanter kaydı bulunamadı")
                            .font(.headline)
                            .foregroundStyle(colors.text)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 40)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } else {
                    ForEach(visibleRecords) { record in
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                Text(record.ad)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(colors.text)
                                Spacer()
                                Text("\(formatValue(record.miktar)) \(record.birim)")
                                    .font(.subheadline.weight(.bold))
                                    .foregroundStyle(record.uyariGerekir ? colors.warning : colors.accent)
                                    .monospacedDigit()
                            }

                            HStack(spacing: 10) {
                                Text(record.labKapsami ? "Lab" : "Proje")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(colors.text2)
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(colors.background3)
                                    .clipShape(Capsule())

                                if !record.lokasyon.isEmpty {
                                    Label(record.lokasyon, systemImage: "mappin.and.ellipse")
                                        .font(.caption2)
                                        .foregroundStyle(colors.text2)
                                }

                                if record.uyariGerekir {
                                    Label("Düşük Stok", systemImage: "exclamationmark.triangle.fill")
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(colors.warning)
                                }
                            }
                        }
                        .padding(.vertical, 4)
                        .listRowBackground(colors.background2)
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            Button(role: .destructive) {
                                Task {
                                    await viewModel.deleteInventory(eid: record.eid)
                                }
                            } label: {
                                Label("Sil", systemImage: "trash")
                            }
                        }
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .background(colors.background.ignoresSafeArea())
            .navigationTitle("Envanter")
            .searchable(text: $searchText, prompt: "Malzeme veya konum ara...")
            .refreshable {
                await viewModel.loadAll()
            }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showAddSheet = true
                    } label: {
                        Image(systemName: "plus.circle.fill")
                            .font(.title3)
                            .foregroundStyle(colors.accent)
                    }
                    .accessibilityLabel("Lab Envanteri Ekle")
                }
            }
            .sheet(isPresented: $showAddSheet) {
                GlobalAddInventorySheet { record in
                    Task { await viewModel.addInventory(record) }
                }
            }
        }
    }

    private func formatValue(_ value: Double) -> String {
        value.truncatingRemainder(dividingBy: 1) == 0 ? String(Int(value)) : String(format: "%.2f", value)
    }
}

private struct GlobalAddInventorySheet: View {
    let onSave: (EnvanterKayit) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var name = ""
    @State private var amountText = "1"
    @State private var unit = "adet"
    @State private var thresholdText = "0"
    @State private var location = ""
    @State private var expiry = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("Lab Envanter Kaydı") {
                    TextField("Malzeme adı", text: $name)
                    HStack {
                        TextField("Miktar", text: $amountText)
                            .keyboardType(.decimalPad)
                        TextField("Birim", text: $unit)
                    }
                    TextField("Uyarı eşiği", text: $thresholdText)
                        .keyboardType(.decimalPad)
                    TextField("Lokasyon", text: $location)
                    TextField("SKT (YYYY-AA-GG)", text: $expiry)
                }
            }
            .navigationTitle("Envanter Ekle")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let record = EnvanterKayit(
                            ad: trimmed,
                            miktar: Double(amountText.replacingOccurrences(of: ",", with: ".")) ?? 0,
                            birim: unit.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "adet" : unit.trimmingCharacters(in: .whitespacesAndNewlines),
                            skt: expiry.trimmingCharacters(in: .whitespacesAndNewlines),
                            lokasyon: location.trimmingCharacters(in: .whitespacesAndNewlines),
                            uyariEsigi: Double(thresholdText.replacingOccurrences(of: ",", with: ".")) ?? 0,
                            kapsam: EnvanterKayit.kapsamLab
                        )
                        onSave(record)
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

// MARK: - Araçlar Sekmesi

@MainActor
private struct LabToolsTabView: View {
    @Bindable var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors

    // Dilüsyon: C1 * V1 = C2 * V2
    @State private var c1Text = ""
    @State private var c2Text = ""
    @State private var v2Text = ""

    // Molarite: m = M * V(L) * MW
    @State private var molarityText = ""
    @State private var volumeMlText = ""
    @State private var mwText = ""

    // Seri Dilüsyon
    @State private var serialInitialText = "100"
    @State private var serialFactorText = "2"
    @State private var serialStepsCount = 5
    @State private var serialVolumeText = "1"

    // Birim Dönüştürücü
    @State private var unitValueText = "1"
    @State private var fromUnit: LabUnit = .mM
    @State private var toUnit: LabUnit = .uM

    // Örnek Kodu Üretici
    @State private var generatedCode = OrnekKodUretici.uret()

    private var dilutionResult: LabMathResult? {
        guard
            let c1 = parseDouble(c1Text),
            let c2 = parseDouble(c2Text),
            let v2 = parseDouble(v2Text)
        else { return nil }
        return try? LabMathEngine.calculateDilution(c1: c1, v1: nil, c2: c2, v2: v2)
    }

    private var molarityResult: LabMathResult? {
        guard
            let m = parseDouble(molarityText),
            let vMl = parseDouble(volumeMlText),
            let mw = parseDouble(mwText)
        else { return nil }
        return try? LabMathEngine.calculateMolarityMass(molarityM: m, volumeMl: vMl, molecularWeight: mw)
    }

    private var serialDilutionSteps: [SerialDilutionStep] {
        guard
            let initial = parseDouble(serialInitialText),
            let factor = parseDouble(serialFactorText),
            let vol = parseDouble(serialVolumeText)
        else { return [] }
        return (try? LabMathEngine.calculateSerialDilution(
            initialConcentration: initial,
            concentrationUnit: "µM",
            dilutionFactor: factor,
            steps: serialStepsCount,
            finalVolumePerTubeMl: vol
        )) ?? []
    }

    private var unitConversionResult: LabMathResult? {
        guard let val = parseDouble(unitValueText) else { return nil }
        return try? LabMathEngine.convertUnit(value: val, from: fromUnit, to: toUnit)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Editörler & Sesli Asistan") {
                    NavigationLink {
                        CalcEditorScreen()
                    } label: {
                        Label("Tablo / Calc Editörü", systemImage: "tablecells")
                    }

                    NavigationLink {
                        WriterEditorScreen(viewModel: viewModel)
                    } label: {
                        Label("Writer / LaTeX Editörü", systemImage: "doc.richtext")
                    }

                    NavigationLink {
                        VoiceAssistantScreen(viewModel: viewModel)
                    } label: {
                        Label("Sesli Laboratuvar Asistanı", systemImage: "waveform.and.mic")
                    }
                }
                .listRowBackground(colors.background2)

                Section("Laboratuvar Modülleri") {
                    NavigationLink {
                        MicroplateScreen()
                    } label: {
                        Label("Microplate Tasarımcı (24/48/96/384)", systemImage: "circle.grid.3x3.fill")
                    }

                    NavigationLink {
                        PetriTrackerScreen(viewModel: viewModel)
                    } label: {
                        Label("Petri Kabı & Pasaj Takibi", systemImage: "circle.dotted")
                    }

                    NavigationLink {
                        BarcodeQRScannerScreen(viewModel: viewModel)
                    } label: {
                        Label("Barkod / QR Tarayıcı & Paylaşım", systemImage: "qrcode.viewfinder")
                    }

                    NavigationLink {
                        TimerScreen()
                    } label: {
                        Label("Çoklu Laboratuvar Zamanlayıcısı", systemImage: "timer")
                    }

                    NavigationLink {
                        LogsScreen(viewModel: viewModel)
                    } label: {
                        Label("İşlem Logları", systemImage: "doc.text.magnifyingglass")
                    }

                    NavigationLink {
                        AuditLogScreen(viewModel: viewModel)
                    } label: {
                        Label("Denetim Günlüğü (SHA-256)", systemImage: "checkmark.shield")
                    }
                }
                .listRowBackground(colors.background2)

                Section("Dilüsyon Hesaplayıcı (C₁·V₁ = C₂·V₂)") {
                    TextField("Stok Derişim (C₁)", text: $c1Text)
                        .keyboardType(.decimalPad)
                    TextField("Hedef Derişim (C₂)", text: $c2Text)
                        .keyboardType(.decimalPad)
                    TextField("Son Hacim (V₂, mL)", text: $v2Text)
                        .keyboardType(.decimalPad)

                    if let res = dilutionResult {
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                Text("Gerekli Stok Hacmi (V₁)")
                                    .foregroundStyle(colors.text2)
                                Spacer()
                                Text(res.formatted)
                                    .font(.headline.monospacedDigit())
                                    .foregroundStyle(colors.accent)
                            }
                            Text(res.explanation)
                                .font(.caption2)
                                .foregroundStyle(colors.text3)
                        }
                    }
                }
                .listRowBackground(colors.background2)

                Section("Molarite Kütle Hesaplayıcı (m = M·V·MW)") {
                    TextField("Hedef Molarite (M, mol/L)", text: $molarityText)
                        .keyboardType(.decimalPad)
                    TextField("Hacim (mL)", text: $volumeMlText)
                        .keyboardType(.decimalPad)
                    TextField("Mol Ağırlığı (g/mol)", text: $mwText)
                        .keyboardType(.decimalPad)

                    if let res = molarityResult {
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                Text("Tartılacak Kütle")
                                    .foregroundStyle(colors.text2)
                                Spacer()
                                Text(res.formatted)
                                    .font(.headline.monospacedDigit())
                                    .foregroundStyle(colors.accent)
                            }
                            Text(res.explanation)
                                .font(.caption2)
                                .foregroundStyle(colors.text3)
                        }
                    }
                }
                .listRowBackground(colors.background2)

                Section("Seri Dilüsyon Planı") {
                    HStack {
                        TextField("Başlangıç (µM)", text: $serialInitialText)
                            .keyboardType(.decimalPad)
                        TextField("Faktör (1:X)", text: $serialFactorText)
                            .keyboardType(.decimalPad)
                        TextField("Hacim (mL)", text: $serialVolumeText)
                            .keyboardType(.decimalPad)
                    }
                    Stepper("Adım Sayısı: \(serialStepsCount)", value: $serialStepsCount, in: 1...12)

                    ForEach(serialDilutionSteps) { step in
                        HStack {
                            Text("Tüp \(step.stepIndex) (1:\(LabMathEngine.formatNumber(step.cumulativeFactor)))")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(colors.text)
                            Spacer()
                            Text("\(LabMathEngine.formatNumber(step.concentration)) \(step.unit)")
                                .font(.caption.weight(.bold).monospacedDigit())
                                .foregroundStyle(colors.accent)
                        }
                    }
                }
                .listRowBackground(colors.background2)

                Section("Birim Dönüştürücü") {
                    TextField("Değer", text: $unitValueText)
                        .keyboardType(.decimalPad)
                    HStack {
                        Picker("Kaynak", selection: $fromUnit) {
                            ForEach(LabUnit.allCases) { u in
                                Text(u.rawValue).tag(u)
                            }
                        }
                        Picker("Hedef", selection: $toUnit) {
                            ForEach(LabUnit.allCases.filter { $0.dimension == fromUnit.dimension }) { u in
                                Text(u.rawValue).tag(u)
                            }
                        }
                    }
                    .onChange(of: fromUnit) { _, newFrom in
                        if toUnit.dimension != newFrom.dimension {
                            if let match = LabUnit.allCases.first(where: { $0.dimension == newFrom.dimension && $0 != newFrom }) {
                                toUnit = match
                            }
                        }
                    }

                    if let conv = unitConversionResult {
                        HStack {
                            Text("Sonuç")
                                .foregroundStyle(colors.text2)
                            Spacer()
                            Text(conv.formatted)
                                .font(.headline.monospacedDigit())
                                .foregroundStyle(colors.accent)
                        }
                    }
                }
                .listRowBackground(colors.background2)

                Section("Örnek Kodu Üretici") {
                    HStack {
                        Text(generatedCode)
                            .font(.system(size: 18, weight: .bold, design: .monospaced))
                            .foregroundStyle(colors.accent)
                        Spacer()
                        Button {
                            generatedCode = OrnekKodUretici.uret()
                        } label: {
                            Label("Yeni Kod", systemImage: "arrow.clockwise")
                                .font(.caption.weight(.semibold))
                        }
                    }
                }
                .listRowBackground(colors.background2)
            }
            .scrollContentBackground(.hidden)
            .background(colors.background.ignoresSafeArea())
            .navigationTitle("Araçlar")
        }
    }

    private func parseDouble(_ text: String) -> Double? {
        Double(text.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: "."))
    }
}
