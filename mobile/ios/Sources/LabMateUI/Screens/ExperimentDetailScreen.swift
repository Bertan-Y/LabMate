import SwiftUI

import LabMateCore

// MARK: - Alt Sekmeler

public enum ExperimentDetailSubTab: String, CaseIterable, Identifiable, Sendable {
    case genel = "Genel"
    case adimlar = "Adımlar"
    case duzenekler = "Düzenekler"
    case sapmalar = "Sapmalar"
    case baglantilar = "Bağlantılar"

    public var id: String { rawValue }

    public var systemImage: String {
        switch self {
        case .genel: return "info.circle"
        case .adimlar: return "list.number"
        case .duzenekler: return "flask"
        case .sapmalar: return "exclamationmark.triangle"
        case .baglantilar: return "link"
        }
    }
}

// MARK: - ExperimentDetailScreen

/// Deney detay ve yürütme ekranı — Android `ExperimentDetailScreen.kt` SwiftUI portu.
///
/// `ExperimentViewModel` ile durum geçişleri (`Aktif` / `Duraklatıldı` / `Tamamlandı` / `İptal`),
/// deney adımları (`DeneyAdimi`), protokol sapmaları (`ProtokolSapmasi`), bağlı örnekler
/// (`sampleIds`), bağlı prosedürler (`procedureIds`), sorumlu ve araştırmacılar yönetilir.
@MainActor
public struct ExperimentDetailScreen: View {
    public let projectId: String
    public let experimentId: String

    @Bindable private var viewModel: LabMateViewModel
    @State private var experimentVM: ExperimentViewModel
    @Environment(\.labMateColors) private var colors

    @State private var selectedTab: ExperimentDetailSubTab = .genel
    @State private var showAddStepSheet = false
    @State private var showAddDuzenekSheet = false
    @State private var showAddDeviationSheet = false
    @State private var showLinkSampleSheet = false
    @State private var showLinkProcedureSheet = false
    @State private var showEditMetaSheet = false

    public init(
        projectId: String,
        experimentId: String,
        viewModel: LabMateViewModel,
        experimentViewModel: ExperimentViewModel? = nil
    ) {
        self.projectId = projectId
        self.experimentId = experimentId
        self._viewModel = Bindable(wrappedValue: viewModel)
        self._experimentVM = State(initialValue: experimentViewModel ?? viewModel.makeExperimentViewModel())
    }

    private var project: Project? {
        viewModel.projects.first { $0.id == projectId }
    }

    private var experiment: Experiment? {
        experimentVM.selectedExperiment
            ?? project?.experiments.first { $0.id == experimentId }
    }

    private var flowStatus: ExperimentFlowStatus {
        experimentVM.currentStatus(for: experimentId)
    }

    public var body: some View {
        Group {
            if let experiment {
                VStack(spacing: 0) {
                    headerStatusBar(experiment: experiment)
                    subTabBar
                    Divider().overlay(colors.border)
                    subTabContent(experiment: experiment)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                .background(colors.background.ignoresSafeArea())
                .navigationTitle(experiment.ad.isEmpty ? "Deney" : experiment.ad)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        statusTransitionMenu
                    }
                }
                .sheet(isPresented: $showAddStepSheet) {
                    AddExperimentStepSheet { metin, kaynak in
                        Task {
                            await experimentVM.addStep(metin: metin, kaynak: kaynak)
                            await viewModel.loadAll()
                        }
                    }
                }
                .sheet(isPresented: $showAddDuzenekSheet) {
                    AddDuzenekSheet(experiment: experiment) { updated in
                        Task {
                            await viewModel.updateExperiment(projectId: projectId, experiment: updated)
                            await experimentVM.refreshSelectedExperiment()
                        }
                    }
                }
                .sheet(isPresented: $showAddDeviationSheet) {
                    AddDeviationSheet(steps: experimentVM.steps) { sapma in
                        Task {
                            await experimentVM.addDeviation(experimentId: experimentId, sapma: sapma)
                            await viewModel.loadAll()
                        }
                    }
                }
                .sheet(isPresented: $showLinkSampleSheet) {
                    LinkSampleSheet(
                        allSamples: project?.samples ?? [],
                        linkedSampleIds: Set(experiment.sampleIds)
                    ) { sampleId in
                        Task {
                            await experimentVM.addSampleToExperiment(experimentId: experimentId, sampleId: sampleId)
                            await viewModel.loadAll()
                        }
                    }
                }
                .sheet(isPresented: $showLinkProcedureSheet) {
                    LinkProcedureSheet(
                        allProcedures: project?.procedures ?? [],
                        linkedProcedureIds: Set(experiment.procedureIds)
                    ) { procedureId in
                        Task {
                            await experimentVM.addProcedureToExperiment(experimentId: experimentId, procedureId: procedureId)
                            await viewModel.loadAll()
                        }
                    }
                }
                .sheet(isPresented: $showEditMetaSheet) {
                    EditExperimentMetaSheet(experiment: experiment) { updated in
                        Task {
                            await viewModel.updateExperiment(projectId: projectId, experiment: updated)
                            await experimentVM.refreshSelectedExperiment()
                        }
                    }
                }
            } else {
                VStack(spacing: 12) {
                    if experimentVM.isLoading {
                        ProgressView().tint(colors.accent)
                        Text("Deney yükleniyor...")
                            .font(.subheadline)
                            .foregroundStyle(colors.text2)
                    } else {
                        Image(systemName: "flask")
                            .font(.system(size: 38))
                            .foregroundStyle(colors.text3)
                        Text("Deney bulunamadı")
                            .font(.headline)
                            .foregroundStyle(colors.text)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(colors.background.ignoresSafeArea())
            }
        }
        .task {
            await experimentVM.loadAll()
            await experimentVM.selectExperiment(experimentId)
        }
    }

    // MARK: - Üst Durum Çubuğu ve Menü

    private func headerStatusBar(experiment: Experiment) -> some View {
        HStack(spacing: 12) {
            statusPill(flowStatus)

            VStack(alignment: .leading, spacing: 2) {
                Text("Başlangıç: \(experiment.baslangicZamani)")
                    .font(.caption2)
                    .foregroundStyle(colors.text2)
                if !experiment.planlananBitis.isEmpty {
                    Text("Planlanan Bitiş: \(experiment.planlananBitis)")
                        .font(.caption2)
                        .foregroundStyle(colors.text3)
                }
            }

            Spacer()

            if let error = experimentVM.errorMessage, !error.isEmpty {
                Button {
                    experimentVM.errorMessage = nil
                } label: {
                    Image(systemName: "exclamationmark.circle.fill")
                        .foregroundStyle(colors.danger)
                }
                .accessibilityLabel(error)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .background(colors.background2)
    }

    private var statusTransitionMenu: some View {
        Menu {
            if flowStatus == .paused {
                Button {
                    Task {
                        await experimentVM.setStatus(.active)
                        await viewModel.loadAll()
                    }
                } label: {
                    Label("Aktif Yap (Devam Et)", systemImage: "play.fill")
                }
            }
            if flowStatus == .active {
                Button {
                    Task {
                        await experimentVM.setStatus(.paused)
                        await viewModel.loadAll()
                    }
                } label: {
                    Label("Duraklat", systemImage: "pause.fill")
                }
            }
            if flowStatus == .active || flowStatus == .paused {
                Button {
                    Task {
                        await experimentVM.setStatus(.finished)
                        await viewModel.loadAll()
                    }
                } label: {
                    Label("Tamamlandı İşaretle", systemImage: "checkmark.seal.fill")
                }

                Button(role: .destructive) {
                    Task {
                        await experimentVM.setStatus(.cancelled)
                        await viewModel.loadAll()
                    }
                } label: {
                    Label("İptal Et", systemImage: "xmark.octagon.fill")
                }
            }
            Divider()
            Button {
                showEditMetaSheet = true
            } label: {
                Label("Sorumlu & Bilgileri Düzenle", systemImage: "pencil")
            }
        } label: {
            Image(systemName: "ellipsis.circle")
                .foregroundStyle(colors.accent)
        }
        .accessibilityLabel("Deney Durumu ve İşlemler")
    }

    private func statusPill(_ status: ExperimentFlowStatus) -> some View {
        let (title, tint): (String, Color) = {
            switch status {
            case .active: return ("Aktif", colors.ok)
            case .paused: return ("Duraklatıldı", colors.warning)
            case .finished: return ("Tamamlandı", colors.secondary)
            case .cancelled: return ("İptal", colors.danger)
            }
        }()

        return Text(title)
            .font(.caption.weight(.bold))
            .foregroundStyle(tint)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(tint.opacity(0.16))
            .clipShape(Capsule())
    }

    private var subTabBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(ExperimentDetailSubTab.allCases) { tab in
                    let isSelected = selectedTab == tab
                    Button {
                        withAnimation(.easeInOut(duration: 0.2)) {
                            selectedTab = tab
                        }
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: tab.systemImage)
                                .font(.caption)
                            Text(tab.rawValue)
                                .font(.caption.weight(isSelected ? .bold : .medium))
                        }
                        .foregroundStyle(isSelected ? colors.onPrimary : colors.text2)
                        .padding(.horizontal, 12)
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
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
        }
    }

    // MARK: - Sekme İçerikleri

    @ViewBuilder
    private func subTabContent(experiment: Experiment) -> some View {
        switch selectedTab {
        case .genel:
            genelTab(experiment: experiment)
        case .adimlar:
            adimlarTab(experiment: experiment)
        case .duzenekler:
            duzeneklerTab(experiment: experiment)
        case .sapmalar:
            sapmalarTab(experiment: experiment)
        case .baglantilar:
            baglantilarTab(experiment: experiment)
        }
    }

    // MARK: 1. Genel

    private func genelTab(experiment: Experiment) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                // Durum geçiş butonları
                VStack(alignment: .leading, spacing: 10) {
                    Text("Durum Kontrolü")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(colors.text)

                    HStack(spacing: 8) {
                        statusActionButton(
                            title: "Aktif",
                            icon: "play.fill",
                            tint: colors.ok,
                            isActive: flowStatus == .active,
                            isDisabled: flowStatus == .active || flowStatus == .finished || flowStatus == .cancelled
                        ) {
                            Task {
                                await experimentVM.setStatus(.active)
                                await viewModel.loadAll()
                            }
                        }

                        statusActionButton(
                            title: "Tamamlandı",
                            icon: "checkmark.circle.fill",
                            tint: colors.secondary,
                            isActive: flowStatus == .finished,
                            isDisabled: flowStatus == .finished || flowStatus == .cancelled
                        ) {
                            Task {
                                await experimentVM.setStatus(.finished)
                                await viewModel.loadAll()
                            }
                        }

                        statusActionButton(
                            title: "İptal",
                            icon: "xmark.circle.fill",
                            tint: colors.danger,
                            isActive: flowStatus == .cancelled,
                            isDisabled: flowStatus == .finished || flowStatus == .cancelled
                        ) {
                            Task {
                                await experimentVM.setStatus(.cancelled)
                                await viewModel.loadAll()
                            }
                        }
                    }
                }
                .padding(14)
                .background(colors.background2)
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))

                // Sorumlu & Araştırmacılar
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text("Ekip & Sorumlu")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(colors.text)
                        Spacer()
                        Button("Düzenle") {
                            showEditMetaSheet = true
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.accent)
                    }

                    LabeledContent("Sorumlu") {
                        Text(experiment.sorumlu?.isEmpty == false ? experiment.sorumlu! : "Belirtilmedi")
                            .foregroundStyle(colors.text)
                    }
                    .font(.subheadline)

                    LabeledContent("Araştırmacılar") {
                        Text(experiment.arastirmacilar.isEmpty ? "Belirtilmedi" : experiment.arastirmacilar.joined(separator: ", "))
                            .foregroundStyle(colors.text)
                            .multilineTextAlignment(.trailing)
                    }
                    .font(.subheadline)
                }
                .padding(14)
                .background(colors.background2)
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))

                // Özet sayılar
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 10) {
                    summaryBox("Adımlar", value: "\(experimentVM.steps.count)", icon: "list.number", tint: colors.accent)
                    summaryBox("Düzenekler", value: "\(experiment.duzenekler?.totalCount ?? 0)", icon: "flask", tint: colors.accent)
                    summaryBox("Sapmalar", value: "\(experimentVM.deviations.count)", icon: "exclamationmark.triangle", tint: colors.warning)
                    summaryBox("Örnekler", value: "\(experiment.sampleIds.count)", icon: "testtube.2", tint: colors.secondary)
                    summaryBox("Prosedürler", value: "\(experiment.procedureIds.count)", icon: "list.bullet.clipboard", tint: colors.ok)
                }

                if let msg = experimentVM.statusMessage, !msg.isEmpty {
                    Text(msg)
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                        .padding(.horizontal, 4)
                }
            }
            .padding(16)
        }
    }

    private func statusActionButton(
        title: String,
        icon: String,
        tint: Color,
        isActive: Bool,
        isDisabled: Bool,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.caption)
                Text(title)
                    .font(.caption.weight(.semibold))
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 9)
            .foregroundStyle(isActive ? colors.onPrimary : tint)
            .background(isActive ? tint : tint.opacity(0.14))
            .clipShape(RoundedRectangle(cornerRadius: 10))
        }
        .buttonStyle(.plain)
        .disabled(isDisabled)
        .opacity(isDisabled && !isActive ? 0.5 : 1.0)
    }

    private func summaryBox(_ title: String, value: String, icon: String, tint: Color) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon)
                .foregroundStyle(tint)
                .font(.title3)
            VStack(alignment: .leading, spacing: 2) {
                Text(value)
                    .font(.headline.weight(.bold))
                    .foregroundStyle(colors.text)
                    .monospacedDigit()
                Text(title)
                    .font(.caption2)
                    .foregroundStyle(colors.text2)
            }
            Spacer()
        }
        .padding(12)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(colors.border, lineWidth: 1))
    }

    // MARK: 2. Adımlar

    private func adimlarTab(experiment: Experiment) -> some View {
        List {
            Section {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Adım İlerlemesi")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(colors.text2)
                        Text(experimentVM.steps.isEmpty
                             ? "Henüz adım yok"
                             : "Aktif Adım: \(min(experimentVM.currentStepIndex + 1, experimentVM.steps.count)) / \(experimentVM.steps.count)")
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(colors.text)
                    }
                    Spacer()
                    if !experimentVM.steps.isEmpty && experimentVM.currentStepIndex < experimentVM.steps.count - 1 {
                        Button {
                            Task {
                                await experimentVM.advanceToNextStep()
                                await viewModel.loadAll()
                            }
                        } label: {
                            Label("Sonraki", systemImage: "forward.fill")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(colors.onPrimary)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(colors.accent)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(12)
                .background(colors.background2)
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }

            Section {
                if experimentVM.steps.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "list.number")
                            .font(.system(size: 32))
                            .foregroundStyle(colors.text3)
                        Text("Deney adımı eklenmemiş")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(colors.text)
                        Button("Adım Ekle") {
                            showAddStepSheet = true
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.accent)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 32)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } else {
                    ForEach(Array(experimentVM.steps.enumerated()), id: \.element.id) { index, step in
                        let isDone = index < experimentVM.currentStepIndex
                        let isCurrent = index == experimentVM.currentStepIndex

                        HStack(alignment: .top, spacing: 12) {
                            Image(systemName: isDone ? "checkmark.circle.fill" : (isCurrent ? "record.circle" : "circle"))
                                .foregroundStyle(isDone ? colors.ok : (isCurrent ? colors.accent : colors.text3))
                                .font(.title3)

                            VStack(alignment: .leading, spacing: 4) {
                                Text("\(index + 1). \(step.metin)")
                                    .font(.subheadline.weight(isCurrent ? .bold : .regular))
                                    .foregroundStyle(isDone ? colors.text2 : colors.text)
                                    .strikethrough(isDone)

                                if !step.kaynak.isEmpty {
                                    Text(step.kaynak)
                                        .font(.caption2)
                                        .foregroundStyle(colors.text3)
                                }
                            }
                            Spacer()
                        }
                        .padding(12)
                        .background(isCurrent ? colors.accentDim : colors.background2)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                        .overlay(
                            RoundedRectangle(cornerRadius: 12)
                                .stroke(isCurrent ? colors.accent : colors.border, lineWidth: 1)
                        )
                        .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 4, trailing: 16))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                        .onTapGesture {
                            experimentVM.currentStepIndex = index
                        }
                    }
                    .onMove { source, destination in
                        var reordered = experimentVM.steps
                        reordered.move(fromOffsets: source, toOffset: destination)
                        experimentVM.steps = reordered
                        var updated = experiment
                        updated.adimlar = reordered
                        Task {
                            await viewModel.updateExperiment(projectId: projectId, experiment: updated)
                        }
                    }
                    .onDelete { offsets in
                        var remaining = experimentVM.steps
                        remaining.remove(atOffsets: offsets)
                        experimentVM.steps = remaining
                        var updated = experiment
                        updated.adimlar = remaining
                        Task {
                            await viewModel.updateExperiment(projectId: projectId, experiment: updated)
                        }
                    }
                }
            } header: {
                HStack {
                    Text("Deney Adımları")
                        .foregroundStyle(colors.text)
                    Spacer()
                    Button {
                        showAddStepSheet = true
                    } label: {
                        Label("Ekle", systemImage: "plus.circle.fill")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(colors.accent)
                    }
                }
                .textCase(nil)
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    // MARK: 3. Düzenekler

    private func duzeneklerTab(experiment: Experiment) -> some View {
        let duz = experiment.duzenekler ?? ExperimentDuzenekler()

        return List {
            Section {
                VStack(alignment: .leading, spacing: 10) {
                    Button {
                        showAddDuzenekSheet = true
                    } label: {
                        Label("Düzenek Ekle", systemImage: "plus.circle.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(colors.onPrimary)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 10)
                            .background(colors.accent)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    .buttonStyle(.plain)

                    HStack(spacing: 8) {
                        NavigationLink {
                            MicroplateScreen()
                        } label: {
                            Label("Microplate", systemImage: "square.grid.3x3")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(colors.accent)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 9)
                                .background(colors.background2)
                                .clipShape(RoundedRectangle(cornerRadius: 12))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 12)
                                        .stroke(colors.border, lineWidth: 1)
                                )
                        }
                        .buttonStyle(.plain)

                        NavigationLink {
                            PetriTrackerScreen(viewModel: viewModel)
                        } label: {
                            Label("Petri Takip", systemImage: "circle.circle")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(colors.accent)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 9)
                                .background(colors.background2)
                                .clipShape(RoundedRectangle(cornerRadius: 12))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 12)
                                        .stroke(colors.border, lineWidth: 1)
                                )
                        }
                        .buttonStyle(.plain)
                    }
                }
                .listRowInsets(EdgeInsets(top: 12, leading: 16, bottom: 8, trailing: 16))
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }

            if duz.isEmpty {
                Section {
                    VStack(spacing: 10) {
                        Image(systemName: "flask")
                            .font(.system(size: 34))
                            .foregroundStyle(colors.text3)
                        Text("Henüz düzenek eklenmemiş")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(colors.text)
                        Text("Şişe, tüp, microplate veya petri ekleyerek deney düzeneğini takip edebilirsiniz.")
                            .font(.caption)
                            .foregroundStyle(colors.text2)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 12)
                        Button {
                            showAddDuzenekSheet = true
                        } label: {
                            Label("Düzenek Ekle", systemImage: "plus.circle.fill")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(colors.accent)
                        }
                        .padding(.top, 2)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 32)
                    .background(colors.background2)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                }
            } else {
                duzenekSection(
                    title: "Şişeler",
                    icon: "flask",
                    kind: .sise,
                    items: duz.siseler,
                    experiment: experiment
                )
                duzenekSection(
                    title: "Tüpler",
                    icon: "testtube.2",
                    kind: .tup,
                    items: duz.tupler,
                    experiment: experiment
                )
                duzenekSection(
                    title: "Plateler",
                    icon: "square.grid.3x3",
                    kind: .plate,
                    items: duz.plateler,
                    experiment: experiment
                )
                duzenekSection(
                    title: "Petriler",
                    icon: "circle.circle",
                    kind: .petri,
                    items: duz.petriler,
                    experiment: experiment
                )
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    @ViewBuilder
    private func duzenekSection(
        title: String,
        icon: String,
        kind: DuzenekKind,
        items: [ExperimentDuzenekItem],
        experiment: Experiment
    ) -> some View {
        Section {
            if items.isEmpty {
                Text("Bu kategoride kayıtlı düzenek yok.")
                    .font(.caption)
                    .foregroundStyle(colors.text3)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .background(colors.background2)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
                    .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 6, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            } else {
                ForEach(items) { item in
                    duzenekItemCard(item: item, icon: icon, kind: kind)
                        .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 4, trailing: 16))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            Button(role: .destructive) {
                                deleteDuzenek(id: item.id, kind: kind, experiment: experiment)
                            } label: {
                                Label("Sil", systemImage: "trash")
                            }
                        }
                }
            }
        } header: {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.caption)
                    .foregroundStyle(colors.accent)
                Text("\(title) (\(items.count))")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(colors.text)
                Spacer()
            }
            .textCase(nil)
        }
    }

    private func duzenekItemCard(
        item: ExperimentDuzenekItem,
        icon: String,
        kind: DuzenekKind
    ) -> some View {
        let filledWells = item.wells?.values.filter { !$0.entries.isEmpty }.count ?? 0
        let totalWells = item.wells?.count ?? 0
        let layerSummary: String? = {
            guard let layers = item.layers, !layers.isEmpty else { return nil }
            let parts = layers.compactMap { layer -> String? in
                let name = layer.ad?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                if let pct = layer.percent {
                    let pctText = String(format: "%.0f%%", pct)
                    return name.isEmpty ? pctText : "\(name) \(pctText)"
                }
                return name.isEmpty ? nil : name
            }
            return parts.isEmpty ? "\(layers.count) katman" : parts.joined(separator: " · ")
        }()

        return VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .center, spacing: 10) {
                Image(systemName: icon)
                    .font(.subheadline)
                    .foregroundStyle(colors.accent)
                    .frame(width: 28, height: 28)
                    .background(colors.accentDim)
                    .clipShape(RoundedRectangle(cornerRadius: 8))

                VStack(alignment: .leading, spacing: 2) {
                    Text(item.ad.isEmpty ? "İsimsiz Düzenek" : item.ad)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(colors.text)
                    if !item.id.isEmpty {
                        Text("ID: \(item.id)")
                            .font(.system(.caption2, design: .monospaced))
                            .foregroundStyle(colors.text3)
                            .lineLimit(1)
                            .truncationMode(.middle)
                    }
                }

                Spacer()

                if kind == .plate, let format = item.format {
                    Text("\(format)-well")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(colors.accent)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(colors.accentDim)
                        .clipShape(Capsule())
                }
            }

            if let layerSummary {
                Label(layerSummary, systemImage: "square.3.layers.3d")
                    .font(.caption)
                    .foregroundStyle(colors.text2)
            }

            if filledWells > 0 {
                let wellText = totalWells > 0
                    ? "\(filledWells) / \(totalWells) kuyu dolu"
                    : "\(filledWells) kuyu dolu"
                Label(wellText, systemImage: "drop.fill")
                    .font(.caption)
                    .foregroundStyle(colors.text2)
            }

            if kind == .petri {
                let durum = item.durum?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let medya = item.medya?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let notlar = item.notlar?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""

                if !durum.isEmpty || !medya.isEmpty {
                    HStack(spacing: 8) {
                        if !durum.isEmpty {
                            Text(durum)
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(colors.secondary)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background(colors.secondary.opacity(0.14))
                                .clipShape(Capsule())
                        }
                        if !medya.isEmpty {
                            Text(medya)
                                .font(.caption)
                                .foregroundStyle(colors.text2)
                        }
                    }
                }

                if !notlar.isEmpty {
                    Text(notlar)
                        .font(.caption)
                        .foregroundStyle(colors.text3)
                        .lineLimit(3)
                }
            }
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
    }

    private func deleteDuzenek(id: String, kind: DuzenekKind, experiment: Experiment) {
        var updated = experiment
        var duz = updated.duzenekler ?? ExperimentDuzenekler()
        switch kind {
        case .sise:
            duz.siseler.removeAll { $0.id == id }
        case .tup:
            duz.tupler.removeAll { $0.id == id }
        case .plate:
            duz.plateler.removeAll { $0.id == id }
        case .petri:
            duz.petriler.removeAll { $0.id == id }
        }
        updated.duzenekler = duz
        Task {
            await viewModel.updateExperiment(projectId: projectId, experiment: updated)
            await experimentVM.refreshSelectedExperiment()
        }
    }

    // MARK: 4. Protokol Sapmaları

    private func sapmalarTab(experiment: Experiment) -> some View {
        List {
            Section {
                if experimentVM.deviations.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "checkmark.shield")
                            .font(.system(size: 32))
                            .foregroundStyle(colors.ok)
                        Text("Kayıtlı protokol sapması yok")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(colors.text)
                        Button("Sapma Kaydet") {
                            showAddDeviationSheet = true
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.warning)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 32)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } else {
                    ForEach(experimentVM.deviations) { sapma in
                        VStack(alignment: .leading, spacing: 8) {
                            HStack(spacing: 8) {
                                Text(sapma.kategori)
                                    .font(.caption2.weight(.bold))
                                    .foregroundStyle(colors.accent)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(colors.accentDim)
                                    .clipShape(Capsule())

                                severityBadge(sapma.ciddiyet)

                                Spacer()

                                Text(sapma.zaman)
                                    .font(.caption2)
                                    .foregroundStyle(colors.text3)
                            }

                            if !sapma.aciklama.isEmpty {
                                Text(sapma.aciklama)
                                    .font(.subheadline)
                                    .foregroundStyle(colors.text)
                            }

                            if let plan = sapma.planlanan, !plan.isEmpty,
                               let actual = sapma.gerceklesen, !actual.isEmpty {
                                HStack(spacing: 12) {
                                    Text("Planlanan: \(plan)")
                                        .font(.caption2)
                                        .foregroundStyle(colors.text2)
                                    Text("Gerçekleşen: \(actual)")
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(colors.warning)
                                }
                            }

                            if !sapma.yazar.isEmpty {
                                Label(sapma.yazar, systemImage: "person")
                                    .font(.caption2)
                                    .foregroundStyle(colors.text3)
                            }
                        }
                        .padding(14)
                        .background(colors.background2)
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
                        .listRowInsets(EdgeInsets(top: 5, leading: 16, bottom: 5, trailing: 16))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            Button(role: .destructive) {
                                Task {
                                    await experimentVM.deleteDeviation(experimentId: experimentId, sapmaId: sapma.id)
                                    await viewModel.loadAll()
                                }
                            } label: {
                                Label("Sil", systemImage: "trash")
                            }
                        }
                    }
                }
            } header: {
                HStack {
                    Text("Protokol Sapmaları (\(experimentVM.deviations.count))")
                        .foregroundStyle(colors.text)
                    Spacer()
                    Button {
                        showAddDeviationSheet = true
                    } label: {
                        Label("Sapma Ekle", systemImage: "plus.circle.fill")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(colors.warning)
                    }
                }
                .textCase(nil)
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    private func severityBadge(_ ciddiyet: String) -> some View {
        let tint: Color
        switch ciddiyet.uppercased() {
        case "YUKSEK": tint = colors.danger
        case "ORTA": tint = colors.warning
        default: tint = colors.ok
        }
        return Text(ciddiyet)
            .font(.caption2.weight(.bold))
            .foregroundStyle(tint)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(tint.opacity(0.16))
            .clipShape(Capsule())
    }

    // MARK: 4. Bağlı Örnekler & Prosedürler

    private func baglantilarTab(experiment: Experiment) -> some View {
        let linkedSamples = (project?.samples ?? []).filter { experiment.sampleIds.contains($0.id) }
        let linkedProcedures = (project?.procedures ?? []).filter { experiment.procedureIds.contains($0.id) }

        return List {
            Section {
                if linkedSamples.isEmpty {
                    Text("Bu deneye bağlı örnek yok.")
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                        .listRowBackground(colors.background2)
                } else {
                    ForEach(linkedSamples) { sample in
                        HStack {
                            Text(experiment.etkinOrnekKodu(for: sample))
                                .font(.system(size: 12, weight: .bold, design: .monospaced))
                                .foregroundStyle(colors.onPrimary)
                                .padding(.horizontal, 7)
                                .padding(.vertical, 3)
                                .background(colors.accent)
                                .clipShape(RoundedRectangle(cornerRadius: 6))

                            VStack(alignment: .leading, spacing: 2) {
                                Text(sample.description)
                                    .font(.subheadline.weight(.medium))
                                    .foregroundStyle(colors.text)
                                if !sample.location.isEmpty {
                                    Text(sample.location)
                                        .font(.caption2)
                                        .foregroundStyle(colors.text2)
                                }
                            }
                            Spacer()
                        }
                        .listRowBackground(colors.background2)
                        .swipeActions(edge: .trailing) {
                            Button(role: .destructive) {
                                var updated = experiment
                                updated.sampleIds.removeAll { $0 == sample.id }
                                Task {
                                    await viewModel.updateExperiment(projectId: projectId, experiment: updated)
                                    await experimentVM.refreshSelectedExperiment()
                                }
                            } label: {
                                Label("Bağlantıyı Kaldır", systemImage: "link.badge.minus")
                            }
                        }
                    }
                }
            } header: {
                HStack {
                    Text("Bağlı Örnekler (\(linkedSamples.count))")
                        .foregroundStyle(colors.text)
                    Spacer()
                    Button {
                        showLinkSampleSheet = true
                    } label: {
                        Label("Örnek Bağla", systemImage: "plus.circle")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(colors.accent)
                    }
                }
                .textCase(nil)
            }

            Section {
                if linkedProcedures.isEmpty {
                    Text("Bu deneye bağlı prosedür yok.")
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                        .listRowBackground(colors.background2)
                } else {
                    ForEach(linkedProcedures) { proc in
                        NavigationLink {
                            ProcedureScreen(
                                projectId: projectId,
                                procedureId: proc.id,
                                viewModel: viewModel
                            )
                        } label: {
                            HStack {
                                Image(systemName: "list.bullet.clipboard")
                                    .foregroundStyle(colors.accent)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(proc.ad)
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(colors.text)
                                    Text("\(proc.protocolSteps.count) adım · \(proc.malzemeler.count) malzeme")
                                        .font(.caption2)
                                        .foregroundStyle(colors.text2)
                                }
                            }
                        }
                        .listRowBackground(colors.background2)
                        .swipeActions(edge: .trailing) {
                            Button(role: .destructive) {
                                var updated = experiment
                                updated.procedureIds.removeAll { $0 == proc.id }
                                Task {
                                    await viewModel.updateExperiment(projectId: projectId, experiment: updated)
                                    await experimentVM.refreshSelectedExperiment()
                                }
                            } label: {
                                Label("Bağlantıyı Kaldır", systemImage: "link.badge.minus")
                            }
                        }
                    }
                }
            } header: {
                HStack {
                    Text("Bağlı Prosedürler (\(linkedProcedures.count))")
                        .foregroundStyle(colors.text)
                    Spacer()
                    Button {
                        showLinkProcedureSheet = true
                    } label: {
                        Label("Prosedür Bağla", systemImage: "plus.circle")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(colors.accent)
                    }
                }
                .textCase(nil)
            }
        }
        .scrollContentBackground(.hidden)
    }
}

// MARK: - Sheet'ler

private enum DuzenekKind: String, CaseIterable, Identifiable {
    case sise = "Şişe"
    case tup = "Tüp"
    case plate = "Plate"
    case petri = "Petri"

    var id: String { rawValue }
}

private struct AddDuzenekSheet: View {
    let experiment: Experiment
    let onSave: (Experiment) -> Void
    @Environment(\.dismiss) private var dismiss

    private let plateFormats = [6, 12, 24, 48, 96, 384]

    @State private var selectedKind: DuzenekKind = .sise
    @State private var ad = ""
    @State private var plateFormat = 96
    @State private var petriMedya = ""
    @State private var petriDurum = ""
    @State private var petriNotlar = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("Düzenek Tipi") {
                    Picker("Tip", selection: $selectedKind) {
                        ForEach(DuzenekKind.allCases) { kind in
                            Text(kind.rawValue).tag(kind)
                        }
                    }
                    .pickerStyle(.segmented)
                }

                Section("Temel Bilgiler") {
                    TextField("Düzenek adı", text: $ad)
                }

                if selectedKind == .plate {
                    Section("Plate Formatı") {
                        Picker("Kuyu Sayısı", selection: $plateFormat) {
                            ForEach(plateFormats, id: \.self) { format in
                                Text("\(format)-well").tag(format)
                            }
                        }
                    }
                }

                if selectedKind == .petri {
                    Section("Petri Detayları (İsteğe Bağlı)") {
                        TextField("Medya (örn. LB Agar)", text: $petriMedya)
                        TextField("Durum (örn. İnkübasyonda)", text: $petriDurum)
                        TextField("Notlar", text: $petriNotlar, axis: .vertical)
                            .lineLimit(2...5)
                    }
                }
            }
            .navigationTitle("Düzenek Ekle")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmedAd = ad.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmedAd.isEmpty else { return }

                        let trimmedMedya = petriMedya.trimmingCharacters(in: .whitespacesAndNewlines)
                        let trimmedDurum = petriDurum.trimmingCharacters(in: .whitespacesAndNewlines)
                        let trimmedNotlar = petriNotlar.trimmingCharacters(in: .whitespacesAndNewlines)

                        var updated = experiment
                        var duz = updated.duzenekler ?? ExperimentDuzenekler()

                        let item = ExperimentDuzenekItem(
                            id: UUID().uuidString,
                            ad: trimmedAd,
                            format: selectedKind == .plate ? plateFormat : nil,
                            durum: selectedKind == .petri && !trimmedDurum.isEmpty ? trimmedDurum : nil,
                            medya: selectedKind == .petri && !trimmedMedya.isEmpty ? trimmedMedya : nil,
                            notlar: selectedKind == .petri && !trimmedNotlar.isEmpty ? trimmedNotlar : nil
                        )

                        switch selectedKind {
                        case .sise:
                            duz.siseler.append(item)
                        case .tup:
                            duz.tupler.append(item)
                        case .plate:
                            duz.plateler.append(item)
                        case .petri:
                            duz.petriler.append(item)
                        }

                        updated.duzenekler = duz
                        onSave(updated)
                        dismiss()
                    }
                    .disabled(ad.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct AddExperimentStepSheet: View {
    let onSave: (String, String) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var metin = ""
    @State private var kaynak = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("Deney Adımı") {
                    TextField("Adım açıklaması", text: $metin, axis: .vertical)
                        .lineLimit(2...5)
                    TextField("Kaynak / Etiket (isteğe bağlı)", text: $kaynak)
                }
            }
            .navigationTitle("Yeni Adım")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Ekle") {
                        let trimmed = metin.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        onSave(trimmed, kaynak.trimmingCharacters(in: .whitespacesAndNewlines))
                        dismiss()
                    }
                    .disabled(metin.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct AddDeviationSheet: View {
    let steps: [DeneyAdimi]
    let onSave: (ProtokolSapmasi) -> Void
    @Environment(\.dismiss) private var dismiss

    private let categories = ["SURE", "SICAKLIK", "MIKTAR", "REAKTIF", "CIHAZ", "DIGER"]
    private let severities = ["DUSUK", "ORTA", "YUKSEK"]

    @State private var kategori = "SURE"
    @State private var ciddiyet = "DUSUK"
    @State private var planlanan = ""
    @State private var gerceklesen = ""
    @State private var aciklama = ""
    @State private var yazar = "Araştırmacı"
    @State private var selectedStepIndex: Int = -1

    var body: some View {
        NavigationStack {
            Form {
                Section("Sınıflandırma") {
                    Picker("Kategori", selection: $kategori) {
                        ForEach(categories, id: \.self) { Text($0).tag($0) }
                    }
                    Picker("Ciddiyet", selection: $ciddiyet) {
                        ForEach(severities, id: \.self) { Text($0).tag($0) }
                    }
                    .pickerStyle(.segmented)
                }

                if !steps.isEmpty {
                    Section("İlgili Adım") {
                        Picker("Adım", selection: $selectedStepIndex) {
                            Text("Genel").tag(-1)
                            ForEach(Array(steps.enumerated()), id: \.offset) { idx, step in
                                Text("\(idx + 1). \(step.metin)").tag(idx)
                            }
                        }
                    }
                }

                Section("Sapma Detayı") {
                    TextField("Planlanan değer", text: $planlanan)
                    TextField("Gerçekleşen değer", text: $gerceklesen)
                    TextField("Açıklama", text: $aciklama, axis: .vertical)
                        .lineLimit(3...6)
                    TextField("Kaydeden araştırmacı", text: $yazar)
                }
            }
            .navigationTitle("Protokol Sapması")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmedDesc = aciklama.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmedDesc.isEmpty else { return }
                        let stepIdx = selectedStepIndex >= 0 ? selectedStepIndex : nil
                        let stepText = (stepIdx != nil && stepIdx! < steps.count) ? steps[stepIdx!].metin : nil
                        let sapma = ProtokolSapmasi(
                            adimIndex: stepIdx,
                            adimMetni: stepText,
                            kategori: kategori,
                            planlanan: planlanan.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : planlanan.trimmingCharacters(in: .whitespacesAndNewlines),
                            gerceklesen: gerceklesen.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : gerceklesen.trimmingCharacters(in: .whitespacesAndNewlines),
                            aciklama: trimmedDesc,
                            ciddiyet: ciddiyet,
                            yazar: yazar.trimmingCharacters(in: .whitespacesAndNewlines)
                        )
                        onSave(sapma)
                        dismiss()
                    }
                    .disabled(aciklama.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct LinkSampleSheet: View {
    let allSamples: [SampleMaster]
    let linkedSampleIds: Set<String>
    let onSelect: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    private var available: [SampleMaster] {
        allSamples.filter { !linkedSampleIds.contains($0.id) }
    }

    var body: some View {
        NavigationStack {
            List {
                if available.isEmpty {
                    Text("Bağlanabilecek yeni örnek bulunamadı.")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(available) { sample in
                        Button {
                            onSelect(sample.id)
                            dismiss()
                        } label: {
                            HStack {
                                Text(sample.sampleCode)
                                    .font(.system(.caption, design: .monospaced).weight(.bold))
                                Text(sample.description)
                                Spacer()
                                Image(systemName: "plus.circle")
                            }
                        }
                    }
                }
            }
            .navigationTitle("Örnek Bağla")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Kapat") { dismiss() }
                }
            }
        }
    }
}

private struct LinkProcedureSheet: View {
    let allProcedures: [Procedure]
    let linkedProcedureIds: Set<String>
    let onSelect: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    private var available: [Procedure] {
        allProcedures.filter { !linkedProcedureIds.contains($0.id) }
    }

    var body: some View {
        NavigationStack {
            List {
                if available.isEmpty {
                    Text("Bağlanabilecek yeni prosedür bulunamadı.")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(available) { proc in
                        Button {
                            onSelect(proc.id)
                            dismiss()
                        } label: {
                            HStack {
                                Text(proc.ad)
                                Spacer()
                                Image(systemName: "plus.circle")
                            }
                        }
                    }
                }
            }
            .navigationTitle("Prosedür Bağla")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Kapat") { dismiss() }
                }
            }
        }
    }
}

private struct EditExperimentMetaSheet: View {
    let experiment: Experiment
    let onSave: (Experiment) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var name: String
    @State private var sorumlu: String
    @State private var researchers: String
    @State private var plannedEnd: String

    init(experiment: Experiment, onSave: @escaping (Experiment) -> Void) {
        self.experiment = experiment
        self.onSave = onSave
        _name = State(initialValue: experiment.ad)
        _sorumlu = State(initialValue: experiment.sorumlu ?? "")
        _researchers = State(initialValue: experiment.arastirmacilar.joined(separator: ", "))
        _plannedEnd = State(initialValue: experiment.planlananBitis)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Deney Bilgileri") {
                    TextField("Deney adı", text: $name)
                    TextField("Sorumlu araştırmacı", text: $sorumlu)
                    TextField("Araştırmacılar (virgülle ayırın)", text: $researchers)
                    TextField("Planlanan bitiş", text: $plannedEnd)
                }
            }
            .navigationTitle("Deneyi Düzenle")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmedName.isEmpty else { return }
                        var updated = experiment
                        updated.ad = trimmedName
                        let trimmedSorumlu = sorumlu.trimmingCharacters(in: .whitespacesAndNewlines)
                        updated.sorumlu = trimmedSorumlu.isEmpty ? nil : trimmedSorumlu
                        let list = researchers
                            .split(separator: ",")
                            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .filter { !$0.isEmpty }
                        updated.arastirmacilar = list.isEmpty ? ["Araştırmacı"] : list
                        updated.planlananBitis = plannedEnd.trimmingCharacters(in: .whitespacesAndNewlines)
                        onSave(updated)
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}
