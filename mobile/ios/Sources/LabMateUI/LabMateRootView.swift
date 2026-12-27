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

            LabToolsTabView()
                .tabItem {
                    Label(LabMateRootTab.tools.rawValue, systemImage: "wrench.and.screwdriver.fill")
                }
                .tag(LabMateRootTab.tools)

            SettingsTabView(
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
    @Environment(\.labMateColors) private var colors

    // Dilüsyon: C1 * V1 = C2 * V2
    @State private var c1Text = ""
    @State private var c2Text = ""
    @State private var v2Text = ""

    // Molarite: m = M * V(L) * MW
    @State private var molarityText = ""
    @State private var volumeMlText = ""
    @State private var mwText = ""

    // Örnek Kodu Üretici
    @State private var generatedCode = OrnekKodUretici.uret()

    private var dilutionV1Result: Double? {
        guard
            let c1 = parseDouble(c1Text), c1 > 0,
            let c2 = parseDouble(c2Text), c2 >= 0,
            let v2 = parseDouble(v2Text), v2 >= 0
        else { return nil }
        return (c2 * v2) / c1
    }

    private var molarityMassGrams: Double? {
        guard
            let m = parseDouble(molarityText), m >= 0,
            let vMl = parseDouble(volumeMlText), vMl >= 0,
            let mw = parseDouble(mwText), mw > 0
        else { return nil }
        return m * (vMl / 1000.0) * mw
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Dilüsyon Hesaplayıcı (C₁·V₁ = C₂·V₂)") {
                    TextField("Stok Derişim (C₁)", text: $c1Text)
                        .keyboardType(.decimalPad)
                    TextField("Hedef Derişim (C₂)", text: $c2Text)
                        .keyboardType(.decimalPad)
                    TextField("Son Hacim (V₂, mL)", text: $v2Text)
                        .keyboardType(.decimalPad)

                    if let v1 = dilutionV1Result {
                        HStack {
                            Text("Gerekli Stok Hacmi (V₁)")
                                .foregroundStyle(colors.text2)
                            Spacer()
                            Text(String(format: "%.3f mL", v1))
                                .font(.headline.monospacedDigit())
                                .foregroundStyle(colors.accent)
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

                    if let grams = molarityMassGrams {
                        HStack {
                            Text("Tartılacak Kütle")
                                .foregroundStyle(colors.text2)
                            Spacer()
                            Text(String(format: "%.4f g", grams))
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

// MARK: - Ayarlar Sekmesi

@MainActor
private struct SettingsTabView: View {
    @Bindable var viewModel: LabMateViewModel
    @Binding var useLightTheme: Bool
    @Environment(\.labMateColors) private var colors

    var body: some View {
        NavigationStack {
            Form {
                Section("Görünüm") {
                    Toggle("Açık Tema (Light)", isOn: $useLightTheme)
                        .tint(colors.accent)
                }
                .listRowBackground(colors.background2)

                Section("Google Drive Senkronizasyonu") {
                    HStack {
                        Text("Bağlantı Durumu")
                        Spacer()
                        Text(viewModel.driveConnected ? "Bağlı" : "Bağlı Değil")
                            .foregroundStyle(viewModel.driveConnected ? colors.ok : colors.text2)
                    }

                    Button {
                        Task {
                            await viewModel.triggerDriveSync()
                        }
                    } label: {
                        HStack {
                            Label(
                                viewModel.isSyncing ? "Senkronize ediliyor..." : "Şimdi Senkronize Et",
                                systemImage: "arrow.triangle.2.circlepath"
                            )
                            Spacer()
                            if viewModel.isSyncing {
                                ProgressView()
                                    .controlSize(.small)
                            }
                        }
                    }
                    .disabled(viewModel.isSyncing)

                    if let status = viewModel.statusMessage, !status.isEmpty {
                        Text(status)
                            .font(.caption)
                            .foregroundStyle(colors.text2)
                    }
                }
                .listRowBackground(colors.background2)

                Section("Veri") {
                    Button {
                        Task {
                            await viewModel.loadAll()
                        }
                    } label: {
                        Label("Yerel Verileri Yenile", systemImage: "arrow.clockwise")
                    }
                }
                .listRowBackground(colors.background2)

                Section("Hakkında") {
                    LabeledContent("Uygulama", value: "LabMate iOS")
                    LabeledContent("Proje Sayısı", value: "\(viewModel.projects.count)")
                    LabeledContent("Envanter Kaydı", value: "\(viewModel.inventoryRecords.count)")
                }
                .listRowBackground(colors.background2)
            }
            .scrollContentBackground(.hidden)
            .background(colors.background.ignoresSafeArea())
            .navigationTitle("Ayarlar")
        }
    }
}
