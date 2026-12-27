import SwiftUI

import LabMateCore

/// Araştırmacı profili ekranı — Android `ProfileScreen.kt` SwiftUI portu.
///
/// Unvan, ad-soyad, ORCID, kurum ve e-posta bilgilerini yerel `UserDefaults` üzerinde
/// saklar (varsayılan boş; hardcoded kişisel veri içermez) ve proje/deney/not özetini gösterir.
@MainActor
public struct ProfileScreen: View {
    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors

    @AppStorage("labmate.profile.title") private var title: String = ""
    @AppStorage("labmate.profile.fullName") private var fullName: String = ""
    @AppStorage("labmate.profile.orcid") private var orcid: String = ""
    @AppStorage("labmate.profile.institution") private var institution: String = ""
    @AppStorage("labmate.profile.email") private var email: String = ""

    @State private var savedBannerVisible = false

    public init(viewModel: LabMateViewModel) {
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    private var displayName: String {
        let parts = [title, fullName]
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        return parts.isEmpty ? "Araştırmacı Profili" : parts.joined(separator: " ")
    }

    private var totalProjects: Int { viewModel.projects.count }
    private var totalExperiments: Int { viewModel.projects.reduce(0) { $0 + $1.experiments.count } }
    private var totalNotes: Int { viewModel.projects.reduce(0) { $0 + $1.labNotebook.count } }
    private var completedTasks: Int {
        viewModel.projects.reduce(0) { acc, proj in
            acc + proj.todoList.filter(\.done).count
        }
    }

    public var body: some View {
        Form {
            Section {
                HStack(spacing: 14) {
                    ZStack {
                        Circle()
                            .fill(colors.accentDim)
                            .frame(width: 56, height: 56)
                        Image(systemName: "person.crop.circle.fill")
                            .font(.system(size: 32))
                            .foregroundStyle(colors.accent)
                    }

                    VStack(alignment: .leading, spacing: 4) {
                        Text(displayName)
                            .font(.headline)
                            .foregroundStyle(colors.text)
                        if !institution.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            Text(institution)
                                .font(.caption)
                                .foregroundStyle(colors.text2)
                        }
                        if !orcid.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            Text("ORCID: \(orcid)")
                                .font(.system(size: 11, weight: .medium, design: .monospaced))
                                .foregroundStyle(colors.accent)
                        }
                    }
                    Spacer()
                }
                .padding(.vertical, 6)
            }
            .listRowBackground(colors.background2)

            Section("Araştırmacı Bilgileri") {
                TextField("Unvan (örn. Dr., Prof., Arş. Gör.)", text: $title)
                TextField("Ad Soyad", text: $fullName)
                    .textContentType(.name)
                TextField("ORCID (örn. 0000-0000-0000-0000)", text: $orcid)
                    .font(.system(.body, design: .monospaced))
                    .autocorrectionDisabled()
                TextField("Kurum / Laboratuvar", text: $institution)
                TextField("E-posta", text: $email)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
            }
            .listRowBackground(colors.background2)

            Section("Çalışma Özeti") {
                LabeledContent("Toplam Proje", value: "\(totalProjects)")
                LabeledContent("Toplam Deney", value: "\(totalExperiments)")
                LabeledContent("Lab Defteri Notu", value: "\(totalNotes)")
                LabeledContent("Tamamlanan Görev", value: "\(completedTasks)")
            }
            .listRowBackground(colors.background2)

            Section {
                Button {
                    title = title.trimmingCharacters(in: .whitespacesAndNewlines)
                    fullName = fullName.trimmingCharacters(in: .whitespacesAndNewlines)
                    orcid = orcid.trimmingCharacters(in: .whitespacesAndNewlines)
                    institution = institution.trimmingCharacters(in: .whitespacesAndNewlines)
                    email = email.trimmingCharacters(in: .whitespacesAndNewlines)
                    savedBannerVisible = true
                } label: {
                    Label("Profili Kaydet", systemImage: "checkmark.circle.fill")
                        .foregroundStyle(colors.accent)
                }

                Button(role: .destructive) {
                    title = ""
                    fullName = ""
                    orcid = ""
                    institution = ""
                    email = ""
                    savedBannerVisible = false
                } label: {
                    Label("Profil Bilgilerini Temizle", systemImage: "trash")
                }
            } footer: {
                if savedBannerVisible {
                    Text("Profil bilgileri yerel cihaza kaydedildi.")
                        .foregroundStyle(colors.ok)
                }
            }
            .listRowBackground(colors.background2)
        }
        .scrollContentBackground(.hidden)
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("Araştırmacı Profili")
        .navigationBarTitleDisplayMode(.inline)
    }
}
