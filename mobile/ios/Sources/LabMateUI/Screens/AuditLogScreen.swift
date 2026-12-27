import SwiftUI

import LabMateCore

/// SHA-256 hash zincirli denetim günlüğü (`AuditTrailStore`) ekranı —
/// Android `AuditLogScreen.kt` SwiftUI portu.
///
/// `AuditTrailStore.loadAll()` ile kayıtları listeler ve `verifyChain()` ile
/// zincir bütünlüğünü doğrular (Yeşil: Bütünlük Doğrulandı / Kırmızı: Zincir Bozulması Tespit Edildi).
@MainActor
public struct AuditLogScreen: View {
    private let auditTrail: AuditTrailStore
    @Environment(\.labMateColors) private var colors

    @State private var entries: [AuditEntry] = []
    @State private var isChainValid: Bool?
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var searchText = ""

    public init(auditTrail: AuditTrailStore) {
        self.auditTrail = auditTrail
    }

    public init(viewModel: LabMateViewModel) {
        self.auditTrail = viewModel.auditTrailStore
    }

    private var filteredEntries: [AuditEntry] {
        let reversed = Array(entries.reversed())
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return reversed }
        let locale = Locale(identifier: "tr_TR")
        let needle = q.lowercased(with: locale)
        return reversed.filter { entry in
            entry.action.lowercased(with: locale).contains(needle) ||
            entry.actor.lowercased(with: locale).contains(needle) ||
            entry.details.lowercased(with: locale).contains(needle) ||
            (entry.targetId?.lowercased(with: locale).contains(needle) ?? false)
        }
    }

    public var body: some View {
        List {
            integrityBannerSection
                .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)

            if let errorMessage, !errorMessage.isEmpty {
                Section {
                    Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                        .font(.caption)
                        .foregroundStyle(colors.danger)
                        .listRowBackground(colors.background2)
                }
            }

            Section("Denetim Kayıtları (\(filteredEntries.count))") {
                if isLoading && entries.isEmpty {
                    HStack {
                        Spacer()
                        ProgressView().tint(colors.accent)
                        Spacer()
                    }
                    .padding(.vertical, 24)
                    .listRowBackground(Color.clear)
                } else if filteredEntries.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "checkmark.shield")
                            .font(.system(size: 34))
                            .foregroundStyle(colors.text3)
                        Text("Denetim kaydı bulunamadı")
                            .font(.headline)
                            .foregroundStyle(colors.text)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 36)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } else {
                    ForEach(filteredEntries) { entry in
                        auditRow(entry)
                            .listRowInsets(EdgeInsets(top: 5, leading: 16, bottom: 5, trailing: 16))
                            .listRowBackground(Color.clear)
                            .listRowSeparator(.hidden)
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("Denetim Günlüğü")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $searchText, prompt: "İşlem, aktör veya detay ara...")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    Task { await reloadAndVerify() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .foregroundStyle(colors.accent)
                }
                .disabled(isLoading)
                .accessibilityLabel("Yenile ve Doğrula")
            }
        }
        .refreshable {
            await reloadAndVerify()
        }
        .task {
            await reloadAndVerify()
        }
    }

    // MARK: - Subviews

    private var integrityBannerSection: some View {
        let valid = isChainValid
        let tint: Color = {
            guard let valid else { return colors.text2 }
            return valid ? colors.ok : colors.danger
        }()
        let icon: String = {
            guard let valid else { return "shield.lefthalf.filled" }
            return valid ? "checkmark.shield.fill" : "xmark.shield.fill"
        }()
        let title: String = {
            guard let valid else { return "SHA-256 Zinciri Doğrulanıyor..." }
            return valid ? "Bütünlük Doğrulandı" : "Zincir Bozulması Tespit Edildi"
        }()
        let subtitle: String = {
            guard let valid else { return "Kayıtlar kontrol ediliyor." }
            return valid
                ? "\(entries.count) kayıt SHA-256 zinciri ile kesintisiz doğrulandı."
                : "Bir veya daha fazla denetim kaydında hash uyuşmazlığı tespit edildi!"
        }()

        return HStack(spacing: 12) {
            Image(systemName: icon)
                .font(.title2)
                .foregroundStyle(tint)

            VStack(alignment: .leading, spacing: 3) {
                Text(title)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(tint)
                Text(subtitle)
                    .font(.caption2)
                    .foregroundStyle(colors.text2)
            }
            Spacer()
        }
        .padding(14)
        .background(tint.opacity(0.14))
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(
            RoundedRectangle(cornerRadius: 14)
                .stroke(tint.opacity(0.55), lineWidth: 1)
        )
    }

    private func auditRow(_ entry: AuditEntry) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("#\(entry.sequence)")
                    .font(.system(size: 11, weight: .bold, design: .monospaced))
                    .foregroundStyle(colors.onPrimary)
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(colors.accent)
                    .clipShape(RoundedRectangle(cornerRadius: 5))

                Text(entry.action)
                    .font(.caption.weight(.bold))
                    .foregroundStyle(colors.text)

                Spacer()

                Text(entry.timestamp)
                    .font(.system(size: 10, weight: .medium, design: .monospaced))
                    .foregroundStyle(colors.text3)
            }

            if !entry.details.isEmpty {
                Text(entry.details)
                    .font(.caption)
                    .foregroundStyle(colors.text2)
            }

            HStack(spacing: 8) {
                Label(entry.actor, systemImage: "person")
                    .font(.caption2)
                    .foregroundStyle(colors.text3)

                if let target = entry.targetId, !target.isEmpty {
                    Text("Hedef: \(String(target.prefix(12)))")
                        .font(.system(size: 10, design: .monospaced))
                        .foregroundStyle(colors.text3)
                }
            }

            Text("SHA-256: \(String(entry.entryHash.prefix(20)))…")
                .font(.system(size: 10, weight: .medium, design: .monospaced))
                .foregroundStyle(colors.accent.opacity(0.85))
        }
        .padding(12)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(colors.border, lineWidth: 1))
    }

    // MARK: - Veri Yükleme

    private func reloadAndVerify() async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            let loaded = try await auditTrail.loadAll()
            let valid = try await auditTrail.verifyChain()
            entries = loaded
            isChainValid = valid
        } catch {
            errorMessage = "Denetim kayıtları okunamadı: \(error.localizedDescription)"
            isChainValid = false
        }
    }
}
