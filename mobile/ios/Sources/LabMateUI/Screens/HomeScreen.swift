import SwiftUI

import LabMateCore

/// LabMate iOS Ana Ekranı — Android `HomeScreen.kt` 1:1 SwiftUI portu.
///
/// Proje listesi, üst özet istatistik kartları, Google Drive senkronizasyon
/// durumu/tetikleyicisi, yeni proje oluşturma sheet'i ve kaydırarak silme içerir.
@MainActor
public struct HomeScreen: View {
    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors

    @State private var showCreateSheet = false
    @State private var projectPendingDelete: Project?
    @State private var unreadableProjectForAlert: Project?

    private static let bellColor = Color(red: 0.98, green: 0.80, blue: 0.08) // #FACC15

    public init(viewModel: LabMateViewModel) {
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    // MARK: - Hesaplanan Değerler

    private var filteredProjects: [Project] {
        let query = viewModel.searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else { return viewModel.projects }
        let locale = Locale(identifier: "tr_TR")
        let needle = query.lowercased(with: locale)
        return viewModel.projects.filter { project in
            if project.ad.lowercased(with: locale).contains(needle) { return true }
            if project.baslangic.lowercased(with: locale).contains(needle) { return true }
            if project.ortaklar.contains(where: { $0.lowercased(with: locale).contains(needle) }) { return true }
            return false
        }
    }

    private var totalProjectCount: Int {
        viewModel.projects.count
    }

    private var pendingTaskCount: Int {
        viewModel.projects.reduce(0) { acc, project in
            acc + project.todoList.filter { !$0.done }.count
        }
    }

    private var activeExperimentCount: Int {
        viewModel.projects.reduce(0) { acc, project in
            acc + project.experiments.filter { $0.durum == .active }.count
        }
    }

    private var activeInventoryCount: Int {
        viewModel.inventoryRecords.filter { record in
            guard let deleted = record.silindi else { return true }
            return deleted.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }.count
    }

    // MARK: - Body

    public var body: some View {
        NavigationStack {
            List {
                summaryStatsSection
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)

                if shouldShowStatusBanner {
                    statusBannerSection
                        .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 8, trailing: 16))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                }

                projectsSection
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .background(colors.background.ignoresSafeArea())
            .navigationTitle("LabMate")
            .searchable(text: $viewModel.searchQuery, prompt: "Projelerde ara...")
            .refreshable {
                await viewModel.loadAll()
            }
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    syncButton
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showCreateSheet = true
                    } label: {
                        Image(systemName: "plus.circle.fill")
                            .font(.title3)
                            .foregroundStyle(colors.accent)
                    }
                    .accessibilityLabel("Yeni Proje Oluştur")
                }
            }
            .navigationDestination(for: String.self) { projectId in
                ProjectDetailScreen(projectId: projectId, viewModel: viewModel)
            }
            .sheet(isPresented: $showCreateSheet) {
                CreateProjectSheet(
                    colors: colors,
                    onCreate: { name in
                        Task {
                            await viewModel.createProject(name: name)
                        }
                    }
                )
            }
            .alert(
                "Projeyi Sil?",
                isPresented: Binding(
                    get: { projectPendingDelete != nil },
                    set: { if !$0 { projectPendingDelete = nil } }
                ),
                presenting: projectPendingDelete
            ) { project in
                Button("Hayır", role: .cancel) {
                    projectPendingDelete = nil
                }
                Button("Evet, Sil", role: .destructive) {
                    let targetId = project.id
                    projectPendingDelete = nil
                    Task {
                        await viewModel.deleteProject(targetId)
                    }
                }
            } message: { project in
                Text("\"\(project.ad)\" projesini ve tüm verilerini silmek istediğinizden emin misiniz? Bu işlem geri alınamaz.")
            }
            .alert(
                "Proje Okunamadı",
                isPresented: Binding(
                    get: { unreadableProjectForAlert != nil },
                    set: { if !$0 { unreadableProjectForAlert = nil } }
                ),
                presenting: unreadableProjectForAlert
            ) { _ in
                Button("Kapat", role: .cancel) {
                    unreadableProjectForAlert = nil
                }
            } message: { project in
                let fileName = project.sourceFileName ?? "bilinmiyor"
                let reason = project.loadError ?? "Şifre veya format hatası"
                Text("Dosya: \(fileName)\n\(reason)")
            }
        }
    }

    // MARK: - Subviews

    private var syncButton: some View {
        Button {
            Task {
                await viewModel.triggerDriveSync()
            }
        } label: {
            HStack(spacing: 6) {
                if viewModel.isSyncing {
                    ProgressView()
                        .controlSize(.small)
                        .tint(colors.accent)
                } else {
                    Image(systemName: viewModel.driveConnected ? "icloud.and.arrow.up.fill" : "arrow.triangle.2.circlepath")
                        .foregroundStyle(viewModel.driveConnected ? colors.ok : colors.accent)
                }
                Text(viewModel.isSyncing ? "Senkron..." : "Drive")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(colors.text)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(colors.background2)
            .clipShape(Capsule())
            .overlay(
                Capsule()
                    .stroke(colors.border, lineWidth: 1)
            )
        }
        .disabled(viewModel.isSyncing)
        .accessibilityLabel("Google Drive ile senkronize et")
    }

    private var summaryStatsSection: some View {
        let gridItems = [
            GridItem(.flexible(), spacing: 10),
            GridItem(.flexible(), spacing: 10)
        ]

        return LazyVGrid(columns: gridItems, spacing: 10) {
            StatCardView(
                title: "Toplam Proje",
                value: "\(totalProjectCount)",
                icon: "folder.fill",
                tint: colors.accent,
                colors: colors
            )
            StatCardView(
                title: "Bekleyen Görev",
                value: "\(pendingTaskCount)",
                icon: "checklist",
                tint: pendingTaskCount > 0 ? colors.warning : colors.ok,
                colors: colors
            )
            StatCardView(
                title: "Aktif Deney",
                value: "\(activeExperimentCount)",
                icon: "flask.fill",
                tint: colors.secondary,
                colors: colors
            )
            StatCardView(
                title: "Envanter",
                value: "\(activeInventoryCount)",
                icon: "shippingbox.fill",
                tint: colors.primaryFixedDim,
                colors: colors
            )
        }
    }

    private var shouldShowStatusBanner: Bool {
        viewModel.isSyncing ||
        viewModel.driveConnected ||
        (viewModel.errorMessage?.isEmpty == false) ||
        (viewModel.statusMessage?.isEmpty == false)
    }

    private var statusBannerSection: some View {
        VStack(spacing: 8) {
            if let error = viewModel.errorMessage, !error.isEmpty {
                HStack(spacing: 10) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundStyle(colors.danger)
                    Text(error)
                        .font(.caption.weight(.medium))
                        .foregroundStyle(colors.text)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Button {
                        viewModel.errorMessage = nil
                    } label: {
                        Image(systemName: "xmark")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(colors.text2)
                    }
                    .buttonStyle(.plain)
                }
                .padding(12)
                .background(colors.danger.opacity(0.14))
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .overlay(
                    RoundedRectangle(cornerRadius: 12)
                        .stroke(colors.danger.opacity(0.4), lineWidth: 1)
                )
            }

            if viewModel.isSyncing || viewModel.driveConnected || (viewModel.statusMessage?.isEmpty == false) {
                HStack(spacing: 10) {
                    if viewModel.isSyncing {
                        ProgressView()
                            .controlSize(.small)
                            .tint(colors.accent)
                    } else {
                        Image(systemName: viewModel.driveConnected ? "checkmark.icloud.fill" : "info.circle.fill")
                            .foregroundStyle(viewModel.driveConnected ? colors.ok : colors.accent)
                    }

                    VStack(alignment: .leading, spacing: 2) {
                        Text(viewModel.isSyncing
                             ? "Drive senkronizasyonu devam ediyor..."
                             : (viewModel.driveConnected ? "Google Drive bağlı" : "Durum"))
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(colors.text)

                        if let status = viewModel.statusMessage, !status.isEmpty {
                            Text(status)
                                .font(.caption2)
                                .foregroundStyle(colors.text2)
                                .lineLimit(2)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    if !viewModel.isSyncing {
                        Button("Senkronize Et") {
                            Task {
                                await viewModel.triggerDriveSync()
                            }
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.accent)
                        .buttonStyle(.plain)
                    }
                }
                .padding(12)
                .background(colors.background2)
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .overlay(
                    RoundedRectangle(cornerRadius: 12)
                        .stroke(colors.border, lineWidth: 1)
                )
            }
        }
    }

    @ViewBuilder
    private var projectsSection: some View {
        Section {
            if viewModel.isLoading && viewModel.projects.isEmpty {
                HStack {
                    Spacer()
                    VStack(spacing: 12) {
                        ProgressView()
                            .tint(colors.accent)
                        Text("Projeler yükleniyor...")
                            .font(.subheadline)
                            .foregroundStyle(colors.text2)
                    }
                    .padding(.vertical, 48)
                    Spacer()
                }
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            } else if filteredProjects.isEmpty {
                VStack(spacing: 12) {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 40))
                        .foregroundStyle(colors.text3)
                    Text(viewModel.searchQuery.isEmpty ? "Henüz proje yok" : "Proje bulunamadı")
                        .font(.headline)
                        .foregroundStyle(colors.text)
                    Text(viewModel.searchQuery.isEmpty
                         ? "Yeni bir araştırma projesi oluşturarak başlayın."
                         : "Arama kriterlerinize uygun proje bulunamadı.")
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                        .multilineTextAlignment(.center)
                    if viewModel.searchQuery.isEmpty {
                        Button {
                            showCreateSheet = true
                        } label: {
                            Label("Yeni Proje Oluştur", systemImage: "plus")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(colors.onPrimary)
                                .padding(.horizontal, 16)
                                .padding(.vertical, 10)
                                .background(colors.accent)
                                .clipShape(RoundedRectangle(cornerRadius: 12))
                        }
                        .buttonStyle(.plain)
                        .padding(.top, 4)
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 44)
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            } else {
                ForEach(filteredProjects) { project in
                    projectRow(for: project)
                        .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            Button(role: .destructive) {
                                projectPendingDelete = project
                            } label: {
                                Label("Sil", systemImage: "trash")
                            }
                        }
                }
            }
        } header: {
            HStack {
                Text("Projeler")
                    .font(.headline)
                    .foregroundStyle(colors.text)
                Spacer()
                Text("\(filteredProjects.count) proje")
                    .font(.caption)
                    .foregroundStyle(colors.text2)
            }
            .textCase(nil)
            .padding(.horizontal, 4)
        }
    }

    @ViewBuilder
    private func projectRow(for project: Project) -> some View {
        if project.isReadable {
            NavigationLink(value: project.id) {
                ProjectCardView(
                    project: project,
                    colors: colors,
                    bellColor: Self.bellColor
                )
            }
            .buttonStyle(.plain)
        } else {
            Button {
                unreadableProjectForAlert = project
            } label: {
                UnreadableProjectCardView(project: project, colors: colors)
            }
            .buttonStyle(.plain)
        }
    }
}

// MARK: - Stat Card

private struct StatCardView: View {
    let title: String
    let value: String
    let icon: String
    let tint: Color
    let colors: LabMatePalette

    var body: some View {
        HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 10)
                    .fill(tint.opacity(0.16))
                    .frame(width: 40, height: 40)
                Image(systemName: icon)
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(tint)
            }

            VStack(alignment: .leading, spacing: 2) {
                Text(value)
                    .font(.title3.weight(.bold))
                    .foregroundStyle(colors.text)
                    .monospacedDigit()
                Text(title)
                    .font(.caption2)
                    .foregroundStyle(colors.text2)
                    .lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .padding(12)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(
            RoundedRectangle(cornerRadius: 14)
                .stroke(colors.border, lineWidth: 1)
        )
    }
}

// MARK: - Project Card

private struct ProjectCardView: View {
    let project: Project
    let colors: LabMatePalette
    let bellColor: Color

    private var totalTasks: Int { project.todoList.count }
    private var doneTasks: Int { project.todoList.filter(\.done).count }
    private var pendingTasks: Int { totalTasks - doneTasks }
    private var completionFraction: Double {
        guard totalTasks > 0 else { return 0 }
        return Double(doneTasks) / Double(totalTasks)
    }
    private var completionPercent: Int {
        Int((completionFraction * 100.0).rounded())
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .center, spacing: 14) {
                ZStack {
                    RoundedRectangle(cornerRadius: 12)
                        .fill(colors.background3)
                        .frame(width: 46, height: 46)
                    Image(systemName: project.isEncrypted ? "lock.doc.fill" : "folder.fill")
                        .font(.title3)
                        .foregroundStyle(colors.accent)
                }

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 6) {
                        Text(project.ad.isEmpty ? "İsimsiz Proje" : project.ad)
                            .font(.headline)
                            .foregroundStyle(colors.text)
                            .lineLimit(2)

                        if pendingTasks > 0 {
                            Image(systemName: "bell.badge.fill")
                                .font(.caption)
                                .foregroundStyle(bellColor)
                                .accessibilityLabel("\(pendingTasks) bekleyen görev")
                        }
                    }

                    Text("Başlangıç: \(project.baslangic)")
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(colors.text3)
            }

            HStack(spacing: 12) {
                Label("\(project.dosyalar.count) dosya", systemImage: "doc")
                    .font(.caption)
                    .foregroundStyle(colors.text2)

                Label("\(project.experiments.count) deney", systemImage: "flask")
                    .font(.caption)
                    .foregroundStyle(colors.text2)

                Spacer()

                if totalTasks > 0 {
                    Text("\(doneTasks)/\(totalTasks) · %\(completionPercent)")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(doneTasks == totalTasks ? colors.ok : colors.text2)
                        .monospacedDigit()
                }
            }

            if totalTasks > 0 {
                ProgressView(value: completionFraction)
                    .tint(doneTasks == totalTasks ? colors.ok : colors.accent)
            }
        }
        .padding(16)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 16))
        .overlay(
            RoundedRectangle(cornerRadius: 16)
                .stroke(colors.border, lineWidth: 1)
        )
    }
}

// MARK: - Unreadable Project Card

private struct UnreadableProjectCardView: View {
    let project: Project
    let colors: LabMatePalette

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                Image(systemName: "exclamationmark.octagon.fill")
                    .font(.title2)
                    .foregroundStyle(colors.danger)

                VStack(alignment: .leading, spacing: 2) {
                    Text(project.ad)
                        .font(.headline)
                        .foregroundStyle(colors.danger)
                    Text(project.sourceFileName ?? project.id)
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                }
                Spacer()
            }

            Text(project.loadError ?? "Dosya okunamadı. Detaylar için dokunun; kaldırmak için sola kaydırın.")
                .font(.caption)
                .foregroundStyle(colors.text2)
                .lineLimit(3)
        }
        .padding(16)
        .background(colors.danger.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 16))
        .overlay(
            RoundedRectangle(cornerRadius: 16)
                .stroke(colors.danger, lineWidth: 1.5)
        )
    }
}

// MARK: - Create Project Sheet

private struct CreateProjectSheet: View {
    let colors: LabMatePalette
    let onCreate: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var projectName = ""
    @State private var startDate = LabDefteriTarih.simdiDakika()
    @State private var collaborators = ""

    private var canSubmit: Bool {
        !projectName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Proje Bilgileri") {
                    TextField("Proje adı (örn. Enzim Kinetiği)", text: $projectName)
                        .textInputAutocapitalization(.sentences)

                    TextField("Başlangıç tarihi", text: $startDate)
                        .font(.subheadline)
                }

                Section("Ortaklar / Araştırmacılar") {
                    TextField("Virgülle ayırın (isteğe bağlı)", text: $collaborators)
                        .textInputAutocapitalization(.words)
                }
            }
            .navigationTitle("Yeni Proje Oluştur")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Oluştur") {
                        let trimmed = projectName.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        onCreate(trimmed)
                        dismiss()
                    }
                    .disabled(!canSubmit)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}
