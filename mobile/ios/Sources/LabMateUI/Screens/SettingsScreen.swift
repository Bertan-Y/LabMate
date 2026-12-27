import SwiftUI

import LabMateCore

/// LabMate iOS Ayarlar Ekranı — Android `SettingsScreen.kt` SwiftUI portu.
///
/// Tema seçimi, Keychain tabanlı Google Drive OAuth2 Client ID yapılandırması
/// (hardcoded secret yok), `NativeCoreBridge.runSecurityChecks()` güvenlik durumu,
/// Profil / Loglar / Denetim Günlüğü geçişleri ve sürüm bilgisini içerir.
@MainActor
public struct SettingsScreen: View {
    @Bindable private var viewModel: LabMateViewModel
    @Binding private var useLightTheme: Bool
    @Environment(\.labMateColors) private var colors

    private let keychain = KeychainStore()
    private static let driveClientIdAccount = "labmate.drive.oauth.client_id"

    @State private var driveClientId = ""
    @State private var keychainStatusMessage: String?
    @State private var securityThreats: SecurityThreats = []
    @State private var securityMonitorActive = false

    public init(viewModel: LabMateViewModel, useLightTheme: Binding<Bool>) {
        self._viewModel = Bindable(wrappedValue: viewModel)
        self._useLightTheme = useLightTheme
    }

    private var appVersionText: String {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"
        return "v\(version) (\(build))"
    }

    public var body: some View {
        NavigationStack {
            Form {
                appearanceSection
                driveOAuthSection
                securitySection
                recordsNavigationSection
                dataAndAboutSection
            }
            .scrollContentBackground(.hidden)
            .background(colors.background.ignoresSafeArea())
            .navigationTitle("Ayarlar")
            .onAppear {
                loadStoredClientId()
                refreshSecurityStatus()
            }
        }
    }

    // MARK: - Bölümler

    private var appearanceSection: some View {
        Section("Görünüm") {
            Toggle("Açık Tema (Aydınlık)", isOn: $useLightTheme)
                .tint(colors.accent)
        }
        .listRowBackground(colors.background2)
    }

    private var driveOAuthSection: some View {
        Section {
            HStack {
                Text("Bağlantı Durumu")
                Spacer()
                Text(viewModel.driveConnected ? "Bağlı" : "Bağlı Değil")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(viewModel.driveConnected ? colors.ok : colors.text2)
            }

            VStack(alignment: .leading, spacing: 6) {
                Text("OAuth2 Client ID (Keychain)")
                    .font(.caption)
                    .foregroundStyle(colors.text2)
                TextField("Google OAuth2 Client ID girin", text: $driveClientId)
                    .font(.system(.caption, design: .monospaced))
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
            }

            HStack(spacing: 12) {
                Button {
                    saveClientId()
                } label: {
                    Label("Keychain'e Kaydet", systemImage: "key.fill")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.accent)
                }
                .buttonStyle(.plain)

                Spacer()

                if !driveClientId.isEmpty {
                    Button(role: .destructive) {
                        clearClientId()
                    } label: {
                        Label("Temizle", systemImage: "trash")
                            .font(.caption.weight(.semibold))
                    }
                    .buttonStyle(.plain)
                }
            }

            if let msg = keychainStatusMessage, !msg.isEmpty {
                Text(msg)
                    .font(.caption2)
                    .foregroundStyle(colors.text2)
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
                    .foregroundStyle(colors.accent)
                    Spacer()
                    if viewModel.isSyncing {
                        ProgressView().controlSize(.small)
                    }
                }
            }
            .disabled(viewModel.isSyncing)

            if let status = viewModel.statusMessage, !status.isEmpty {
                Text(status)
                    .font(.caption2)
                    .foregroundStyle(colors.text2)
            }
        } header: {
            Text("Google Drive & OAuth2")
        }
        .listRowBackground(colors.background2)
    }

    private var securitySection: some View {
        let isClean = securityThreats.isEmpty

        return Section("Güvenlik Durumu") {
            HStack(spacing: 10) {
                Image(systemName: isClean ? "checkmark.shield.fill" : "exclamationmark.shield.fill")
                    .foregroundStyle(isClean ? colors.ok : colors.danger)
                VStack(alignment: .leading, spacing: 2) {
                    Text(isClean ? "Cihaz Güvenlik Kontrolü Temiz" : "Güvenlik Uyarısı Tespit Edildi")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(isClean ? colors.ok : colors.danger)
                    Text(securitySummaryText)
                        .font(.caption2)
                        .foregroundStyle(colors.text2)
                }
            }

            LabeledContent("Güvenlik Monitörü", value: securityMonitorActive ? "Aktif" : "Pasif")

            Button {
                refreshSecurityStatus()
            } label: {
                Label("Güvenlik Kontrolünü Yenile", systemImage: "shield.lefthalf.filled")
                    .foregroundStyle(colors.accent)
            }
        }
        .listRowBackground(colors.background2)
    }

    private var recordsNavigationSection: some View {
        Section("Hesap & Kayıtlar") {
            NavigationLink {
                ProfileScreen(viewModel: viewModel)
            } label: {
                Label("Araştırmacı Profili", systemImage: "person.crop.circle")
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
    }

    private var dataAndAboutSection: some View {
        Section("Veri & Uygulama") {
            Button {
                Task {
                    await viewModel.loadAll()
                }
            } label: {
                Label("Yerel Verileri Yenile", systemImage: "arrow.clockwise")
                    .foregroundStyle(colors.accent)
            }

            LabeledContent("Uygulama", value: "LabMate iOS")
            LabeledContent("Sürüm", value: appVersionText)
            LabeledContent("Proje Sayısı", value: "\(viewModel.projects.count)")
            LabeledContent("Envanter Kaydı", value: "\(viewModel.inventoryRecords.count)")
        }
        .listRowBackground(colors.background2)
    }

    // MARK: - Yardımcılar

    private var securitySummaryText: String {
        var flags: [String] = []
        if securityThreats.contains(.debugger) {
            flags.append("Hata ayıklayıcı algılandı")
        }
        if securityThreats.contains(.rootOrEmulator) {
            flags.append("Jailbreak / emülatör ortamı")
        }
        return flags.isEmpty ? "Debugger veya yetkisiz ortam saptanmadı." : flags.joined(separator: " · ")
    }

    private func loadStoredClientId() {
        do {
            driveClientId = try keychain.readString(forAccount: Self.driveClientIdAccount) ?? ""
        } catch {
            keychainStatusMessage = "Keychain okunamadı."
        }
    }

    private func saveClientId() {
        let trimmed = driveClientId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            keychainStatusMessage = "Client ID boş olamaz."
            return
        }
        do {
            try keychain.saveString(trimmed, forAccount: Self.driveClientIdAccount)
            driveClientId = trimmed
            keychainStatusMessage = "Client ID güvenli olarak Keychain'e kaydedildi."
        } catch {
            keychainStatusMessage = "Keychain kayıt hatası."
        }
    }

    private func clearClientId() {
        do {
            try keychain.delete(forAccount: Self.driveClientIdAccount)
            driveClientId = ""
            keychainStatusMessage = "Client ID Keychain'den silindi."
        } catch {
            keychainStatusMessage = "Keychain silme hatası."
        }
    }

    private func refreshSecurityStatus() {
        securityThreats = NativeCoreBridge.shared.runSecurityChecks()
        securityMonitorActive = NativeCoreBridge.shared.isSecurityMonitorRunning
    }
}
