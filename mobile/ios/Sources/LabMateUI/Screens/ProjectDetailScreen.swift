import SwiftUI

import LabMateCore

// MARK: - Sekme Tanımı

public enum ProjectDetailTab: String, CaseIterable, Identifiable, Sendable {
    case ozet = "Özet"
    case gorevler = "Görevler"
    case labDefteri = "Lab Defteri"
    case deneyler = "Deneyler"
    case prosedurler = "Prosedürler"
    case ornekler = "Örnekler"
    case envanter = "Envanter"

    public var id: String { rawValue }

    public var systemImage: String {
        switch self {
        case .ozet: return "square.grid.2x2"
        case .gorevler: return "checklist"
        case .labDefteri: return "book.pages"
        case .deneyler: return "flask"
        case .prosedurler: return "list.bullet.clipboard"
        case .ornekler: return "testtube.2"
        case .envanter: return "shippingbox"
        }
    }
}

// MARK: - ProjectDetailScreen

/// Seçili proje için 7 sekmeli (Özet, Görevler, Lab Defteri, Deneyler, Prosedürler,
/// Örnekler, Envanter) tam CRUD destekli SwiftUI detay ekranı.
@MainActor
public struct ProjectDetailScreen: View {
    public let projectId: String
    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors

    @State private var selectedTab: ProjectDetailTab = .ozet

    // Sheet & Alert durumları
    @State private var showAddTodoSheet = false
    @State private var showAddNoteSheet = false
    @State private var editingNote: NotebookEntry?
    @State private var showUndeletableAlert = false
    @State private var showAddExperimentSheet = false
    @State private var showAddProcedureSheet = false
    @State private var showAddSampleSheet = false
    @State private var showAddInventorySheet = false

    public init(projectId: String, viewModel: LabMateViewModel) {
        self.projectId = projectId
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    private var project: Project? {
        viewModel.projects.first { $0.id == projectId }
    }

    private var projectInventory: [EnvanterKayit] {
        viewModel.inventoryRecords.filter { $0.gorunurMu(projePid: projectId) }
    }

    public var body: some View {
        Group {
            if let project {
                VStack(spacing: 0) {
                    if viewModel.isSyncing {
                        syncBanner
                    }

                    tabBar

                    Divider()
                        .overlay(colors.border)

                    tabContent(for: project)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                .background(colors.background.ignoresSafeArea())
                .navigationTitle(project.ad.isEmpty ? "Proje" : project.ad)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        addActionButton
                    }
                }
                .sheet(isPresented: $showAddTodoSheet) {
                    AddTodoSheet { item in
                        Task { await viewModel.addTodo(projectId: project.id, item: item) }
                    }
                }
                .sheet(isPresented: $showAddNoteSheet) {
                    NotebookEntrySheet(existingEntry: nil) { entry in
                        Task { await viewModel.addNotebookEntry(projectId: project.id, entry: entry) }
                    }
                }
                .sheet(item: $editingNote) { entry in
                    NotebookEntrySheet(existingEntry: entry) { updated in
                        Task { await viewModel.updateNotebookEntry(projectId: project.id, entry: updated) }
                    }
                }
                .sheet(isPresented: $showAddExperimentSheet) {
                    AddExperimentSheet { experiment in
                        Task { await viewModel.addExperiment(projectId: project.id, experiment: experiment) }
                    }
                }
                .sheet(isPresented: $showAddProcedureSheet) {
                    AddProcedureSheet { procedure in
                        Task { await viewModel.addProcedure(projectId: project.id, procedure: procedure) }
                    }
                }
                .sheet(isPresented: $showAddSampleSheet) {
                    AddSampleSheet(
                        existingCodes: Set(project.samples.map(\.sampleCode))
                    ) { sample in
                        Task { await viewModel.addSample(projectId: project.id, sample: sample) }
                    }
                }
                .sheet(isPresented: $showAddInventorySheet) {
                    AddInventorySheet(projectId: project.id) { record in
                        Task { await viewModel.addInventory(record) }
                    }
                }
                .alert("Silinemez Not", isPresented: $showUndeletableAlert) {
                    Button("Tamam", role: .cancel) {}
                } message: {
                    Text("Bu kayıt acil / koruma altında (`undeletable`) olduğu için silinemez.")
                }
            } else {
                VStack(spacing: 12) {
                    if viewModel.isLoading || viewModel.isSyncing {
                        ProgressView()
                            .tint(colors.accent)
                        Text("Senkronizasyon devam ediyor...")
                            .font(.subheadline)
                            .foregroundStyle(colors.text2)
                    } else {
                        Image(systemName: "folder.badge.questionmark")
                            .font(.system(size: 40))
                            .foregroundStyle(colors.text3)
                        Text("Proje bulunamadı")
                            .font(.headline)
                            .foregroundStyle(colors.text)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(colors.background.ignoresSafeArea())
            }
        }
        .onAppear {
            viewModel.selectedProjectId = projectId
        }
        .onDisappear {
            if viewModel.selectedProjectId == projectId {
                viewModel.selectedProjectId = nil
            }
        }
    }

    // MARK: - Üst Çubuklar

    private var syncBanner: some View {
        HStack(spacing: 10) {
            ProgressView()
                .controlSize(.small)
                .tint(colors.accent)
            Text("Senkronizasyon devam ediyor...")
                .font(.caption.weight(.medium))
                .foregroundStyle(colors.text)
            Spacer()
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(colors.secondaryContainer.opacity(0.45))
    }

    private var tabBar: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(ProjectDetailTab.allCases) { tab in
                        let isSelected = selectedTab == tab
                        Button {
                            withAnimation(.easeInOut(duration: 0.2)) {
                                selectedTab = tab
                            }
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: tab.systemImage)
                                    .font(.caption.weight(.semibold))
                                Text(tab.rawValue)
                                    .font(.caption.weight(isSelected ? .bold : .medium))
                            }
                            .foregroundStyle(isSelected ? colors.onPrimary : colors.text2)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(isSelected ? colors.accent : colors.background2)
                            .clipShape(Capsule())
                            .overlay(
                                Capsule()
                                    .stroke(isSelected ? colors.accent : colors.border, lineWidth: 1)
                            )
                        }
                        .buttonStyle(.plain)
                        .id(tab)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
            }
            .background(colors.background)
            .onChange(of: selectedTab) { _, newValue in
                withAnimation {
                    proxy.scrollTo(newValue, anchor: .center)
                }
            }
        }
    }

    @ViewBuilder
    private var addActionButton: some View {
        switch selectedTab {
        case .ozet:
            Menu {
                Button { showAddTodoSheet = true } label: {
                    Label("Yeni Görev", systemImage: "checklist")
                }
                Button { showAddNoteSheet = true } label: {
                    Label("Yeni Lab Notu", systemImage: "book.pages")
                }
                Button { showAddExperimentSheet = true } label: {
                    Label("Yeni Deney", systemImage: "flask")
                }
                Button { showAddProcedureSheet = true } label: {
                    Label("Yeni Prosedür", systemImage: "list.bullet.clipboard")
                }
                Button { showAddSampleSheet = true } label: {
                    Label("Yeni Örnek", systemImage: "testtube.2")
                }
                Button { showAddInventorySheet = true } label: {
                    Label("Yeni Envanter Kaydı", systemImage: "shippingbox")
                }
            } label: {
                Image(systemName: "plus.circle.fill")
                    .font(.title3)
                    .foregroundStyle(colors.accent)
            }
            .accessibilityLabel("Yeni Kayıt Ekle")
        case .gorevler:
            toolbarPlusButton("Görev Ekle") { showAddTodoSheet = true }
        case .labDefteri:
            toolbarPlusButton("Not Ekle") { showAddNoteSheet = true }
        case .deneyler:
            toolbarPlusButton("Deney Ekle") { showAddExperimentSheet = true }
        case .prosedurler:
            toolbarPlusButton("Prosedür Ekle") { showAddProcedureSheet = true }
        case .ornekler:
            toolbarPlusButton("Örnek Ekle") { showAddSampleSheet = true }
        case .envanter:
            toolbarPlusButton("Envanter Ekle") { showAddInventorySheet = true }
        }
    }

    private func toolbarPlusButton(_ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: "plus.circle.fill")
                .font(.title3)
                .foregroundStyle(colors.accent)
        }
        .accessibilityLabel(label)
    }

    // MARK: - Sekme İçerikleri

    @ViewBuilder
    private func tabContent(for project: Project) -> some View {
        switch selectedTab {
        case .ozet:
            ozetTab(project: project)
        case .gorevler:
            gorevlerTab(project: project)
        case .labDefteri:
            labDefteriTab(project: project)
        case .deneyler:
            deneylerTab(project: project)
        case .prosedurler:
            prosedurlerTab(project: project)
        case .ornekler:
            orneklerTab(project: project)
        case .envanter:
            envanterTab(project: project)
        }
    }

    // MARK: 1. Özet Sekmesi

    private func ozetTab(project: Project) -> some View {
        let totalTodos = project.todoList.count
        let doneTodos = project.todoList.filter(\.done).count
        let activeExperiments = project.experiments.filter { $0.durum == .active }.count
        let lowStockCount = projectInventory.filter(\.uyariGerekir).count
        let progress = totalTodos > 0 ? Double(doneTodos) / Double(totalTodos) : 0.0

        return ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                // Proje üst kartı
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(project.ad.isEmpty ? "İsimsiz Proje" : project.ad)
                                .font(.title3.weight(.bold))
                                .foregroundStyle(colors.text)
                            Text("Başlangıç: \(project.baslangic)")
                                .font(.caption)
                                .foregroundStyle(colors.text2)
                        }
                        Spacer()
                        if project.isEncrypted {
                            Label("Şifreli", systemImage: "lock.fill")
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(colors.accent)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .background(colors.accentDim)
                                .clipShape(Capsule())
                        }
                    }

                    if !project.ortaklar.isEmpty {
                        HStack(spacing: 6) {
                            Image(systemName: "person.2.fill")
                                .font(.caption)
                                .foregroundStyle(colors.text2)
                            Text(project.ortaklar.joined(separator: ", "))
                                .font(.caption)
                                .foregroundStyle(colors.text2)
                                .lineLimit(2)
                        }
                    }

                    if totalTodos > 0 {
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                Text("Görev İlerlemesi")
                                    .font(.caption.weight(.medium))
                                    .foregroundStyle(colors.text2)
                                Spacer()
                                Text("\(doneTodos)/\(totalTodos) (%\(Int((progress * 100).rounded())))")
                                    .font(.caption.weight(.bold))
                                    .foregroundStyle(colors.accent)
                                    .monospacedDigit()
                            }
                            ProgressView(value: progress)
                                .tint(colors.accent)
                        }
                    }
                }
                .padding(16)
                .background(colors.background2)
                .clipShape(RoundedRectangle(cornerRadius: 16))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(colors.border, lineWidth: 1))

                // Özet metrik ızgarası
                LazyVGrid(
                    columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)],
                    spacing: 10
                ) {
                    overviewMetricCard("Görevler", value: "\(doneTodos)/\(totalTodos)", icon: "checklist", tint: colors.accent) {
                        selectedTab = .gorevler
                    }
                    overviewMetricCard("Lab Defteri", value: "\(project.labNotebook.count)", icon: "book.pages", tint: colors.secondary) {
                        selectedTab = .labDefteri
                    }
                    overviewMetricCard("Aktif Deney", value: "\(activeExperiments)/\(project.experiments.count)", icon: "flask.fill", tint: colors.ok) {
                        selectedTab = .deneyler
                    }
                    overviewMetricCard("Prosedürler", value: "\(project.procedures.count)", icon: "list.bullet.clipboard", tint: colors.primaryFixedDim) {
                        selectedTab = .prosedurler
                    }
                    overviewMetricCard("Örnekler", value: "\(project.samples.count)", icon: "testtube.2", tint: colors.contentBlue) {
                        selectedTab = .ornekler
                    }
                    overviewMetricCard(
                        "Envanter",
                        value: lowStockCount > 0 ? "\(projectInventory.count) (\(lowStockCount) düşük)" : "\(projectInventory.count)",
                        icon: "shippingbox.fill",
                        tint: lowStockCount > 0 ? colors.warning : colors.accent
                    ) {
                        selectedTab = .envanter
                    }
                }

                // Hızlı eylemler
                VStack(alignment: .leading, spacing: 10) {
                    Text("Hızlı İşlemler")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(colors.text)

                    HStack(spacing: 10) {
                        quickActionButton("Görev", icon: "plus.circle", tint: colors.accent) {
                            showAddTodoSheet = true
                        }
                        quickActionButton("Not", icon: "note.text.badge.plus", tint: colors.secondary) {
                            showAddNoteSheet = true
                        }
                        quickActionButton("Deney", icon: "flask", tint: colors.ok) {
                            showAddExperimentSheet = true
                        }
                        quickActionButton("Örnek", icon: "testtube.2", tint: colors.warning) {
                            showAddSampleSheet = true
                        }
                    }
                }

                // Son loglar
                if !project.logs.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Son İşlemler")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(colors.text)

                        ForEach(Array(project.logs.suffix(5).reversed().enumerated()), id: \.offset) { _, log in
                            Text(log)
                                .font(.caption)
                                .foregroundStyle(colors.text2)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(10)
                                .background(colors.background2)
                                .clipShape(RoundedRectangle(cornerRadius: 10))
                        }
                    }
                }
            }
            .padding(16)
        }
    }

    private func overviewMetricCard(
        _ title: String,
        value: String,
        icon: String,
        tint: Color,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Image(systemName: icon)
                        .foregroundStyle(tint)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption2)
                        .foregroundStyle(colors.text3)
                }
                Text(value)
                    .font(.headline.weight(.bold))
                    .foregroundStyle(colors.text)
                    .monospacedDigit()
                Text(title)
                    .font(.caption)
                    .foregroundStyle(colors.text2)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(colors.background2)
            .clipShape(RoundedRectangle(cornerRadius: 14))
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }

    private func quickActionButton(_ title: String, icon: String, tint: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.headline)
                    .foregroundStyle(tint)
                Text(title)
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(colors.text)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 12)
            .background(colors.background2)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(colors.border, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }

    // MARK: 2. Görevler Sekmesi

    private func gorevlerTab(project: Project) -> some View {
        let total = project.todoList.count
        let done = project.todoList.filter(\.done).count

        return List {
            if total > 0 {
                Section {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text("Tamamlanan Görevler")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(colors.text2)
                            Spacer()
                            Text("\(done)/\(total)")
                                .font(.caption.weight(.bold))
                                .foregroundStyle(colors.accent)
                                .monospacedDigit()
                        }
                        ProgressView(value: Double(done) / Double(total))
                            .tint(colors.accent)
                    }
                    .padding(12)
                    .background(colors.background2)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                }
            }

            if project.todoList.isEmpty {
                emptyStateRow(
                    icon: "checklist",
                    title: "Henüz görev yok",
                    subtitle: "Yeni görev ekleyerek proje takibini başlatın.",
                    buttonTitle: "Görev Ekle"
                ) {
                    showAddTodoSheet = true
                }
            } else {
                ForEach(project.todoList) { item in
                    HStack(alignment: .top, spacing: 12) {
                        Button {
                            Task {
                                await viewModel.toggleTodo(projectId: project.id, todoId: item.id)
                            }
                        } label: {
                            Image(systemName: item.done ? "checkmark.circle.fill" : "circle")
                                .font(.title3)
                                .foregroundStyle(item.done ? colors.ok : colors.text2)
                        }
                        .buttonStyle(.plain)

                        NavigationLink {
                            TodoDetailScreen(projectId: project.id, todoId: item.id, viewModel: viewModel)
                        } label: {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(item.task)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(item.done ? colors.text2 : colors.text)
                                    .strikethrough(item.done)

                                if !item.description.isEmpty {
                                    Text(item.description)
                                        .font(.caption)
                                        .foregroundStyle(colors.text2)
                                        .lineLimit(3)
                                }

                                HStack(spacing: 8) {
                                    if !item.assignee.isEmpty {
                                        Label(item.assignee, systemImage: "person")
                                            .font(.caption2)
                                            .foregroundStyle(colors.text2)
                                    }
                                    if let due = item.dueDate, !due.isEmpty {
                                        Label(due, systemImage: "calendar")
                                            .font(.caption2)
                                            .foregroundStyle(colors.warning)
                                    } else if !item.date.isEmpty {
                                        Text(item.date)
                                            .font(.caption2)
                                            .foregroundStyle(colors.text3)
                                    }
                                }
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(14)
                    .background(colors.background2)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
                    .listRowInsets(EdgeInsets(top: 5, leading: 16, bottom: 5, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                    .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                        Button(role: .destructive) {
                            Task {
                                await viewModel.deleteTodo(projectId: project.id, todoId: item.id)
                            }
                        } label: {
                            Label("Sil", systemImage: "trash")
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    // MARK: 3. Lab Defteri Sekmesi

    private func labDefteriTab(project: Project) -> some View {
        let entries = Array(project.labNotebook.reversed())

        return List {
            if entries.isEmpty {
                emptyStateRow(
                    icon: "book.pages",
                    title: "Lab defteri boş",
                    subtitle: "Gözlem, protokol notu veya acil durum kaydı ekleyin.",
                    buttonTitle: "Not Ekle"
                ) {
                    showAddNoteSheet = true
                }
            } else {
                ForEach(entries) { entry in
                    NavigationLink {
                        NotebookDetailScreen(projectId: project.id, entryId: entry.id, viewModel: viewModel)
                    } label: {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack(spacing: 8) {
                                Text(entry.timestamp)
                                    .font(.system(size: 11, weight: .medium, design: .monospaced))
                                    .foregroundStyle(colors.text2)

                                Spacer()

                                if entry.isEmergency {
                                    Label("ACİL", systemImage: "exclamationmark.triangle.fill")
                                        .font(.caption2.weight(.bold))
                                        .foregroundStyle(.white)
                                        .padding(.horizontal, 8)
                                        .padding(.vertical, 3)
                                        .background(colors.danger)
                                        .clipShape(Capsule())
                                }

                                if entry.isUndeletable {
                                    Label("Silinemez", systemImage: "lock.shield.fill")
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(colors.warning)
                                        .padding(.horizontal, 8)
                                        .padding(.vertical, 3)
                                        .background(colors.warning.opacity(0.16))
                                        .clipShape(Capsule())
                                }
                            }

                            Text(entry.note)
                                .font(.subheadline)
                                .foregroundStyle(colors.text)
                                .fixedSize(horizontal: false, vertical: true)

                            HStack {
                                if !entry.yapanlar.isEmpty {
                                    Label(entry.yapanlar.joined(separator: ", "), systemImage: "person.fill")
                                        .font(.caption2)
                                        .foregroundStyle(colors.text2)
                                }
                                Spacer()
                                Button {
                                    editingNote = entry
                                } label: {
                                    Label("Düzenle", systemImage: "pencil")
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(colors.accent)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(14)
                        .background(entry.isEmergency ? colors.danger.opacity(0.10) : colors.background2)
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                        .overlay(
                            RoundedRectangle(cornerRadius: 14)
                                .stroke(entry.isEmergency ? colors.danger.opacity(0.6) : colors.border, lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)
                    .listRowInsets(EdgeInsets(top: 5, leading: 16, bottom: 5, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                    .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                        if entry.isUndeletable {
                            Button {
                                showUndeletableAlert = true
                            } label: {
                                Label("Korumalı", systemImage: "lock.shield.fill")
                            }
                            .tint(colors.warning)
                        } else {
                            Button(role: .destructive) {
                                Task {
                                    await viewModel.deleteNotebookEntry(projectId: project.id, entryId: entry.id)
                                }
                            } label: {
                                Label("Sil", systemImage: "trash")
                            }
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    // MARK: 4. Deneyler Sekmesi

    private func deneylerTab(project: Project) -> some View {
        List {
            if project.experiments.isEmpty {
                emptyStateRow(
                    icon: "flask",
                    title: "Henüz deney yok",
                    subtitle: "Yeni bir deney başlatarak adım ve sapmaları takip edin.",
                    buttonTitle: "Deney Ekle"
                ) {
                    showAddExperimentSheet = true
                }
            } else {
                ForEach(project.experiments) { experiment in
                    NavigationLink {
                        ExperimentDetailScreen(projectId: project.id, experimentId: experiment.id, viewModel: viewModel)
                    } label: {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack(alignment: .top) {
                                Text(experiment.ad)
                                    .font(.headline)
                                    .foregroundStyle(colors.text)
                                Spacer()
                                experimentStatusBadge(experiment.durum)
                            }

                            HStack(spacing: 12) {
                                Label(experiment.baslangicZamani, systemImage: "clock")
                                    .font(.caption2)
                                    .foregroundStyle(colors.text2)

                                if !experiment.planlananBitis.isEmpty {
                                    Label("Bitiş: \(experiment.planlananBitis)", systemImage: "flag")
                                        .font(.caption2)
                                        .foregroundStyle(colors.text2)
                                }
                            }

                            HStack(spacing: 12) {
                                if !experiment.arastirmacilar.isEmpty {
                                    Label(experiment.arastirmacilar.joined(separator: ", "), systemImage: "person.2")
                                        .font(.caption2)
                                        .foregroundStyle(colors.text2)
                                        .lineLimit(1)
                                }
                                Spacer()
                                Text("\(experiment.adimlar.count) adım · \(experiment.sapmalar.count) sapma")
                                    .font(.caption2.weight(.medium))
                                    .foregroundStyle(colors.text3)
                                    .monospacedDigit()
                            }
                        }
                        .padding(14)
                        .background(colors.background2)
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .listRowInsets(EdgeInsets(top: 5, leading: 16, bottom: 5, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                    .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                        Button(role: .destructive) {
                            Task {
                                await viewModel.deleteExperiment(projectId: project.id, experimentId: experiment.id)
                            }
                        } label: {
                            Label("Sil", systemImage: "trash")
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    private func experimentStatusBadge(_ status: ExperimentStatus) -> some View {
        let label: String
        let tint: Color
        switch status {
        case .active:
            label = "Aktif"
            tint = colors.ok
        case .finished:
            label = "Tamamlandı"
            tint = colors.secondary
        case .cancelled:
            label = "İptal"
            tint = colors.danger
        }

        return Text(label)
            .font(.caption2.weight(.bold))
            .foregroundStyle(tint)
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(tint.opacity(0.16))
            .clipShape(Capsule())
    }

    // MARK: 5. Prosedürler Sekmesi

    private func prosedurlerTab(project: Project) -> some View {
        List {
            if project.procedures.isEmpty {
                emptyStateRow(
                    icon: "list.bullet.clipboard",
                    title: "Henüz prosedür yok",
                    subtitle: "Standart çalışma prosedürü ve adımlarını ekleyin.",
                    buttonTitle: "Prosedür Ekle"
                ) {
                    showAddProcedureSheet = true
                }
            } else {
                ForEach(project.procedures) { procedure in
                    NavigationLink {
                        ProcedureScreen(projectId: project.id, procedureId: procedure.id, viewModel: viewModel)
                    } label: {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text(procedure.ad)
                                    .font(.headline)
                                    .foregroundStyle(colors.text)
                                Spacer()
                                Text("\(procedure.protocolSteps.count) adım")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(colors.accent)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(colors.accentDim)
                                    .clipShape(Capsule())
                            }

                            if !procedure.protocolSteps.isEmpty {
                                VStack(alignment: .leading, spacing: 4) {
                                    ForEach(Array(procedure.protocolSteps.prefix(4).enumerated()), id: \.offset) { idx, step in
                                        HStack(alignment: .top, spacing: 6) {
                                            Text("\(idx + 1).")
                                                .font(.system(size: 11, weight: .bold, design: .monospaced))
                                                .foregroundStyle(colors.accent)
                                            Text(step.description.isEmpty ? step.action : step.description)
                                                .font(.caption)
                                                .foregroundStyle(colors.text2)
                                                .lineLimit(2)
                                            Spacer()
                                            if step.durationSeconds > 0 {
                                                Text("\(step.durationSeconds) sn")
                                                    .font(.caption2)
                                                    .foregroundStyle(colors.text3)
                                            }
                                        }
                                    }
                                    if procedure.protocolSteps.count > 4 {
                                        Text("+\(procedure.protocolSteps.count - 4) adım daha...")
                                            .font(.caption2)
                                            .foregroundStyle(colors.text3)
                                    }
                                }
                            } else if !procedure.adimlar.isEmpty {
                                Text(procedure.adimlar)
                                    .font(.caption)
                                    .foregroundStyle(colors.text2)
                                    .lineLimit(4)
                            }

                            if !procedure.malzemeler.isEmpty {
                                Label("\(procedure.malzemeler.count) malzeme", systemImage: "eyedropper")
                                    .font(.caption2)
                                    .foregroundStyle(colors.text3)
                            }
                        }
                        .padding(14)
                        .background(colors.background2)
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .listRowInsets(EdgeInsets(top: 5, leading: 16, bottom: 5, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                    .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                        Button(role: .destructive) {
                            Task {
                                await viewModel.deleteProcedure(projectId: project.id, procedureId: procedure.id)
                            }
                        } label: {
                            Label("Sil", systemImage: "trash")
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    // MARK: 6. Örnekler Sekmesi

    private func orneklerTab(project: Project) -> some View {
        List {
            if project.samples.isEmpty {
                emptyStateRow(
                    icon: "testtube.2",
                    title: "Henüz örnek yok",
                    subtitle: "Otomatik barkod/QR uyumlu kodla örnek kaydedin.",
                    buttonTitle: "Örnek Ekle"
                ) {
                    showAddSampleSheet = true
                }
            } else {
                ForEach(project.samples) { sample in
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 8) {
                            Text(sample.sampleCode)
                                .font(.system(size: 12, weight: .bold, design: .monospaced))
                                .foregroundStyle(colors.onPrimary)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .background(colors.accent)
                                .clipShape(RoundedRectangle(cornerRadius: 6))

                            Text(sample.description.isEmpty ? "İsimsiz Örnek" : sample.description)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(colors.text)
                                .lineLimit(2)

                            Spacer()

                            if sample.isCryo {
                                Label("Cryo", systemImage: "snowflake")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(colors.secondary)
                                    .padding(.horizontal, 7)
                                    .padding(.vertical, 3)
                                    .background(colors.secondary.opacity(0.16))
                                    .clipShape(Capsule())
                            }
                        }

                        HStack(spacing: 14) {
                            Label("\(formattedNumber(sample.currentAmount > 0 ? sample.currentAmount : sample.amount)) \(sample.unit)", systemImage: "scalemass")
                                .font(.caption)
                                .foregroundStyle(colors.text2)

                            if !sample.location.isEmpty {
                                Label(sample.location, systemImage: "mappin.and.ellipse")
                                    .font(.caption)
                                    .foregroundStyle(colors.text2)
                                    .lineLimit(1)
                            }
                        }

                        if let env = sample.storageEnvironment, !env.isEmpty {
                            Label(env, systemImage: "thermometer.medium")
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
                                await viewModel.deleteSample(projectId: project.id, sampleId: sample.id)
                            }
                        } label: {
                            Label("Sil", systemImage: "trash")
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    // MARK: 7. Envanter Sekmesi

    private func envanterTab(project: Project) -> some View {
        let records = projectInventory

        return List {
            if records.isEmpty {
                emptyStateRow(
                    icon: "shippingbox",
                    title: "Envanter kaydı yok",
                    subtitle: "Bu proje veya laboratuvar için reaktif / sarf malzemesi ekleyin.",
                    buttonTitle: "Envanter Ekle"
                ) {
                    showAddInventorySheet = true
                }
            } else {
                ForEach(records) { record in
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(alignment: .top) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(record.ad)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(colors.text)
                                Text(record.labKapsami ? "Lab Envanteri" : "Proje Envanteri")
                                    .font(.caption2)
                                    .foregroundStyle(colors.text3)
                            }
                            Spacer()
                            Text("\(formattedNumber(record.miktar)) \(record.birim)")
                                .font(.subheadline.weight(.bold))
                                .foregroundStyle(record.uyariGerekir ? colors.warning : colors.accent)
                                .monospacedDigit()
                        }

                        HStack(spacing: 8) {
                            if record.uyariGerekir {
                                Label("Düşük Stok (Eşik: \(formattedNumber(record.uyariEsigi)))", systemImage: "exclamationmark.triangle.fill")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(colors.warning)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(colors.warning.opacity(0.16))
                                    .clipShape(Capsule())
                            }
                            if record.sktGecmis {
                                Label("SKT Geçmiş", systemImage: "calendar.badge.exclamationmark")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(colors.danger)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(colors.danger.opacity(0.16))
                                    .clipShape(Capsule())
                            }
                        }

                        HStack(spacing: 12) {
                            if !record.lokasyon.isEmpty {
                                Label(record.lokasyon, systemImage: "mappin.and.ellipse")
                                    .font(.caption2)
                                    .foregroundStyle(colors.text2)
                            }
                            if !record.skt.isEmpty {
                                Label("SKT: \(record.skt)", systemImage: "calendar")
                                    .font(.caption2)
                                    .foregroundStyle(record.sktGecmis ? colors.danger : colors.text2)
                            }
                        }
                    }
                    .padding(14)
                    .background(colors.background2)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .overlay(
                        RoundedRectangle(cornerRadius: 14)
                            .stroke(record.uyariGerekir ? colors.warning.opacity(0.6) : colors.border, lineWidth: 1)
                    )
                    .listRowInsets(EdgeInsets(top: 5, leading: 16, bottom: 5, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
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
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    // MARK: - Yardımcı Görünümler

    private func emptyStateRow(
        icon: String,
        title: String,
        subtitle: String,
        buttonTitle: String,
        action: @escaping () -> Void
    ) -> some View {
        VStack(spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 36))
                .foregroundStyle(colors.text3)
            Text(title)
                .font(.headline)
                .foregroundStyle(colors.text)
            Text(subtitle)
                .font(.caption)
                .foregroundStyle(colors.text2)
                .multilineTextAlignment(.center)
            Button(action: action) {
                Label(buttonTitle, systemImage: "plus")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(colors.onPrimary)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 9)
                    .background(colors.accent)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
            }
            .buttonStyle(.plain)
            .padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 48)
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }

    private func formattedNumber(_ value: Double) -> String {
        if value.truncatingRemainder(dividingBy: 1) == 0 {
            return String(Int(value))
        }
        return String(format: "%.2f", value)
    }
}

// MARK: - CRUD Sheet'leri

private struct AddTodoSheet: View {
    let onSave: (TodoItem) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var task = ""
    @State private var description = ""
    @State private var assignee = DesktopBridge.ATAMA_VARSAYILAN
    @State private var dueDate = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("Görev") {
                    TextField("Görev başlığı", text: $task)
                    TextField("Açıklama (isteğe bağlı)", text: $description, axis: .vertical)
                        .lineLimit(2...5)
                }
                Section("Atama & Tarih") {
                    TextField("Atanan kişi", text: $assignee)
                    TextField("Son tarih (GG.AA.YYYY)", text: $dueDate)
                }
            }
            .navigationTitle("Yeni Görev")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmed = task.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let item = TodoItem(
                            task: trimmed,
                            description: description.trimmingCharacters(in: .whitespacesAndNewlines),
                            dueDate: dueDate.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : dueDate.trimmingCharacters(in: .whitespacesAndNewlines),
                            assignee: assignee.trimmingCharacters(in: .whitespacesAndNewlines)
                        )
                        onSave(item)
                        dismiss()
                    }
                    .disabled(task.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct NotebookEntrySheet: View {
    let existingEntry: NotebookEntry?
    let onSave: (NotebookEntry) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var noteText: String
    @State private var authorsText: String
    @State private var isEmergency: Bool

    init(existingEntry: NotebookEntry?, onSave: @escaping (NotebookEntry) -> Void) {
        self.existingEntry = existingEntry
        self.onSave = onSave
        _noteText = State(initialValue: existingEntry?.note ?? "")
        _authorsText = State(initialValue: existingEntry?.yapanlar.joined(separator: ", ") ?? "Araştırmacı")
        _isEmergency = State(initialValue: existingEntry?.isEmergency ?? false)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Not İçeriği") {
                    TextField("Gözlem veya deney notu...", text: $noteText, axis: .vertical)
                        .lineLimit(4...10)
                }
                Section("Detaylar") {
                    TextField("Yapanlar (virgülle ayırın)", text: $authorsText)
                    Toggle("Acil Durum Notu", isOn: $isEmergency)
                }
            }
            .navigationTitle(existingEntry == nil ? "Yeni Lab Notu" : "Notu Düzenle")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmed = noteText.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let authors = authorsText
                            .split(separator: ",")
                            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .filter { !$0.isEmpty }
                        let finalAuthors = authors.isEmpty ? ["Araştırmacı"] : authors

                        if var updated = existingEntry {
                            updated.note = trimmed
                            updated.yapanlar = finalAuthors
                            updated.isEmergency = isEmergency
                            onSave(updated)
                        } else {
                            let entry = NotebookEntry(
                                note: trimmed,
                                yapanlar: finalAuthors,
                                isEmergency: isEmergency
                            )
                            onSave(entry)
                        }
                        dismiss()
                    }
                    .disabled(noteText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct AddExperimentSheet: View {
    let onSave: (Experiment) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var name = ""
    @State private var plannedEnd = ""
    @State private var researchers = "Araştırmacı"
    @State private var status: ExperimentStatus = .active

    var body: some View {
        NavigationStack {
            Form {
                Section("Deney Bilgileri") {
                    TextField("Deney adı", text: $name)
                    TextField("Planlanan bitiş (isteğe bağlı)", text: $plannedEnd)
                    TextField("Araştırmacılar (virgülle ayırın)", text: $researchers)
                }
                Section("Durum") {
                    Picker("Durum", selection: $status) {
                        Text("Aktif").tag(ExperimentStatus.active)
                        Text("Tamamlandı").tag(ExperimentStatus.finished)
                        Text("İptal").tag(ExperimentStatus.cancelled)
                    }
                    .pickerStyle(.segmented)
                }
            }
            .navigationTitle("Yeni Deney")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let list = researchers
                            .split(separator: ",")
                            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .filter { !$0.isEmpty }
                        let exp = Experiment(
                            ad: trimmed,
                            planlananBitis: plannedEnd.trimmingCharacters(in: .whitespacesAndNewlines),
                            durum: status,
                            arastirmacilar: list.isEmpty ? ["Araştırmacı"] : list
                        )
                        onSave(exp)
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct AddProcedureSheet: View {
    let onSave: (Procedure) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var name = ""
    @State private var freeformSteps = ""
    @State private var draftStepText = ""
    @State private var draftDuration = ""
    @State private var steps: [ProcedureStep] = []

    var body: some View {
        NavigationStack {
            Form {
                Section("Prosedür Bilgisi") {
                    TextField("Prosedür adı", text: $name)
                    TextField("Genel not / açıklama (isteğe bağlı)", text: $freeformSteps, axis: .vertical)
                        .lineLimit(2...5)
                }

                Section("Adım Ekle") {
                    TextField("Adım açıklaması", text: $draftStepText)
                    TextField("Süre (saniye, isteğe bağlı)", text: $draftDuration)
                        .keyboardType(.numberPad)
                    Button {
                        let text = draftStepText.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !text.isEmpty else { return }
                        let dur = Int(draftDuration.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0
                        let step = ProcedureStep(
                            type: dur > 0 ? "WAIT" : "ACTION",
                            action: text,
                            durationSeconds: dur,
                            description: text
                        )
                        steps.append(step)
                        draftStepText = ""
                        draftDuration = ""
                    } label: {
                        Label("Adımı Listeye Ekle", systemImage: "plus.circle")
                    }
                    .disabled(draftStepText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }

                if !steps.isEmpty {
                    Section("Adımlar (\(steps.count))") {
                        ForEach(Array(steps.enumerated()), id: \.offset) { idx, step in
                            HStack {
                                Text("\(idx + 1). \(step.description)")
                                    .font(.subheadline)
                                Spacer()
                                if step.durationSeconds > 0 {
                                    Text("\(step.durationSeconds) sn")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }
                        .onDelete { offsets in
                            steps.remove(atOffsets: offsets)
                        }
                    }
                }
            }
            .navigationTitle("Yeni Prosedür")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let proc = Procedure(
                            ad: trimmed,
                            adimlar: freeformSteps.trimmingCharacters(in: .whitespacesAndNewlines),
                            protocolSteps: steps
                        )
                        onSave(proc)
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct AddSampleSheet: View {
    let existingCodes: Set<String>
    let onSave: (SampleMaster) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var sampleCode: String
    @State private var description = ""
    @State private var amountText = "1"
    @State private var unit = "mL"
    @State private var location = ""
    @State private var storageEnv = ""
    @State private var isCryo = false

    init(existingCodes: Set<String>, onSave: @escaping (SampleMaster) -> Void) {
        self.existingCodes = existingCodes
        self.onSave = onSave
        _sampleCode = State(initialValue: OrnekKodUretici.uret(mevcutKodlar: existingCodes))
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Örnek Kodu") {
                    HStack {
                        TextField("Kod", text: $sampleCode)
                            .font(.system(.body, design: .monospaced))
                            .textInputAutocapitalization(.characters)
                        Button {
                            sampleCode = OrnekKodUretici.uret(mevcutKodlar: existingCodes)
                        } label: {
                            Image(systemName: "arrow.clockwise")
                        }
                        .accessibilityLabel("Yeni kod üret")
                    }
                }

                Section("Örnek Bilgileri") {
                    TextField("Örnek adı / açıklaması", text: $description)
                    HStack {
                        TextField("Miktar", text: $amountText)
                            .keyboardType(.decimalPad)
                        TextField("Birim (mL, mg...)", text: $unit)
                    }
                    TextField("Konum (örn. Dolap A / Raf 2)", text: $location)
                    TextField("Saklama koşulu (örn. -80°C)", text: $storageEnv)
                    Toggle("Cryo Stok", isOn: $isCryo)
                }
            }
            .navigationTitle("Yeni Örnek")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmedDesc = description.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmedDesc.isEmpty else { return }
                        let parsedAmount = Double(amountText.replacingOccurrences(of: ",", with: ".")) ?? 0.0
                        let code = sampleCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                            ? OrnekKodUretici.uret(mevcutKodlar: existingCodes)
                            : sampleCode.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
                        let sample = SampleMaster(
                            description: trimmedDesc,
                            sampleCode: code,
                            location: location.trimmingCharacters(in: .whitespacesAndNewlines),
                            amount: parsedAmount,
                            initialAmount: parsedAmount,
                            currentAmount: parsedAmount,
                            unit: unit.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "adet" : unit.trimmingCharacters(in: .whitespacesAndNewlines),
                            storageEnvironment: storageEnv.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : storageEnv.trimmingCharacters(in: .whitespacesAndNewlines),
                            isCryo: isCryo
                        )
                        onSave(sample)
                        dismiss()
                    }
                    .disabled(description.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct AddInventorySheet: View {
    let projectId: String
    let onSave: (EnvanterKayit) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var name = ""
    @State private var amountText = "1"
    @State private var unit = "adet"
    @State private var thresholdText = "0"
    @State private var location = ""
    @State private var expiryDate = ""
    @State private var isLabScope = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Malzeme") {
                    TextField("Malzeme / Reaktif adı", text: $name)
                    HStack {
                        TextField("Miktar", text: $amountText)
                            .keyboardType(.decimalPad)
                        TextField("Birim", text: $unit)
                    }
                    TextField("Düşük stok uyarı eşiği", text: $thresholdText)
                        .keyboardType(.decimalPad)
                }

                Section("Konum & SKT") {
                    TextField("Lokasyon", text: $location)
                    TextField("Son kullanma tarihi (YYYY-AA-GG)", text: $expiryDate)
                    Toggle("Laboratuvar Geneli (Tüm Projeler)", isOn: $isLabScope)
                }
            }
            .navigationTitle("Yeni Envanter Kaydı")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let amount = Double(amountText.replacingOccurrences(of: ",", with: ".")) ?? 0.0
                        let threshold = Double(thresholdText.replacingOccurrences(of: ",", with: ".")) ?? 0.0
                        let record = EnvanterKayit(
                            ad: trimmed,
                            miktar: amount,
                            birim: unit.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "adet" : unit.trimmingCharacters(in: .whitespacesAndNewlines),
                            skt: expiryDate.trimmingCharacters(in: .whitespacesAndNewlines),
                            lokasyon: location.trimmingCharacters(in: .whitespacesAndNewlines),
                            uyariEsigi: threshold,
                            kapsam: isLabScope ? EnvanterKayit.kapsamLab : EnvanterKayit.kapsamProje,
                            projeIds: isLabScope ? [] : [projectId]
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
