import SwiftUI

import LabMateCore

// MARK: - Log Kaydı

private struct DisplayLogItem: Identifiable, Hashable, Sendable {
    let id: String
    let source: String
    let message: String
    let isError: Bool
}

// MARK: - LogsScreen

/// Proje işlem geçmişi (`project.logs`) ve uygulama durum logları ekranı —
/// Android `LogsScreen.kt` SwiftUI portu. Arama, proje filtresi ve `ShareLink` dışa aktarma içerir.
@MainActor
public struct LogsScreen: View {
    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors

    @State private var searchText = ""
    @State private var selectedProjectId: String = "ALL"

    public init(viewModel: LabMateViewModel) {
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    private var allItems: [DisplayLogItem] {
        var result: [DisplayLogItem] = []

        if let error = viewModel.errorMessage, !error.isEmpty {
            result.append(DisplayLogItem(
                id: "app-error",
                source: "Uygulama",
                message: error,
                isError: true
            ))
        }
        if let status = viewModel.statusMessage, !status.isEmpty {
            result.append(DisplayLogItem(
                id: "app-status",
                source: "Uygulama",
                message: status,
                isError: false
            ))
        }

        let targetProjects: [Project]
        if selectedProjectId == "ALL" {
            targetProjects = viewModel.projects
        } else {
            targetProjects = viewModel.projects.filter { $0.id == selectedProjectId }
        }

        for project in targetProjects {
            for (idx, log) in project.logs.reversed().enumerated() {
                result.append(DisplayLogItem(
                    id: "\(project.id)-\(idx)",
                    source: project.ad.isEmpty ? project.id : project.ad,
                    message: log,
                    isError: false
                ))
            }
        }
        return result
    }

    private var filteredItems: [DisplayLogItem] {
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return allItems }
        let locale = Locale(identifier: "tr_TR")
        let needle = q.lowercased(with: locale)
        return allItems.filter {
            $0.message.lowercased(with: locale).contains(needle) ||
            $0.source.lowercased(with: locale).contains(needle)
        }
    }

    private var exportText: String {
        let header = "LabMate İşlem Logları (\(LabDefteriTarih.simdi()))\n"
        let body = filteredItems.map { "[\($0.source)] \($0.message)" }.joined(separator: "\n")
        return header + (body.isEmpty ? "(Kayıt yok)" : body)
    }

    public var body: some View {
        List {
            if !viewModel.projects.isEmpty {
                Section {
                    Picker("Proje Filtresi", selection: $selectedProjectId) {
                        Text("Tüm Projeler").tag("ALL")
                        ForEach(viewModel.projects) { proj in
                            Text(proj.ad.isEmpty ? proj.id : proj.ad).tag(proj.id)
                        }
                    }
                    .listRowBackground(colors.background2)
                }
            }

            Section("Kayıtlar (\(filteredItems.count))") {
                if filteredItems.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "doc.text.magnifyingglass")
                            .font(.system(size: 34))
                            .foregroundStyle(colors.text3)
                        Text("Log kaydı bulunamadı")
                            .font(.headline)
                            .foregroundStyle(colors.text)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 36)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } else {
                    ForEach(filteredItems) { item in
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                Text(item.source)
                                    .font(.caption2.weight(.bold))
                                    .foregroundStyle(item.isError ? colors.danger : colors.accent)
                                    .padding(.horizontal, 7)
                                    .padding(.vertical, 2)
                                    .background((item.isError ? colors.danger : colors.accent).opacity(0.15))
                                    .clipShape(Capsule())
                                Spacer()
                            }

                            Text(item.message)
                                .font(.caption)
                                .foregroundStyle(colors.text)
                                .textSelection(.enabled)
                        }
                        .padding(.vertical, 4)
                        .listRowBackground(colors.background2)
                    }
                }
            }
        }
        .scrollContentBackground(.hidden)
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("İşlem Logları")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $searchText, prompt: "Loglarda ara...")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                ShareLink(item: exportText) {
                    Image(systemName: "square.and.arrow.up")
                        .foregroundStyle(colors.accent)
                }
                .accessibilityLabel("Logları Dışa Aktar")
            }
        }
        .refreshable {
            await viewModel.loadAll()
        }
    }
}
