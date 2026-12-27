import SwiftUI

import LabMateCore

/// Laboratuvar defteri notu tam ekran okuma/düzenleme, bağlı prosedür/örnek yönetimi
/// ve `PeerReview` (hakem/ekip incelemesi) ekranı — Android `NotebookDetailScreen.kt` SwiftUI portu.
@MainActor
public struct NotebookDetailScreen: View {
    public let projectId: String
    public let entryId: String

    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors
    @Environment(\.dismiss) private var dismiss

    @State private var isEditing = false
    @State private var noteText = ""
    @State private var timestampText = ""
    @State private var authorsText = ""
    @State private var isEmergency = false
    @State private var attachedProcedures: [String] = []
    @State private var attachedSamples: [String] = []
    @State private var loadedKey: String?

    @State private var showAddReviewSheet = false
    @State private var showProcedurePicker = false
    @State private var showSamplePicker = false
    @State private var showDeleteConfirm = false
    @State private var showUndeletableAlert = false

    public init(projectId: String, entryId: String, viewModel: LabMateViewModel) {
        self.projectId = projectId
        self.entryId = entryId
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    private var project: Project? {
        viewModel.projects.first { $0.id == projectId }
    }

    private var entry: NotebookEntry? {
        project?.labNotebook.first { $0.id == entryId }
    }

    public var body: some View {
        Group {
            if let entry {
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        if entry.isEmergency || entry.isUndeletable {
                            emergencyBanner(entry: entry)
                        }

                        metaSection(entry: entry)
                        contentSection(entry: entry)
                        linkedProceduresSection(entry: entry)
                        linkedSamplesSection(entry: entry)
                        peerReviewsSection(entry: entry)
                    }
                    .padding(16)
                }
                .background(colors.background.ignoresSafeArea())
                .navigationTitle("Lab Defteri Notu")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItemGroup(placement: .topBarTrailing) {
                        if isEditing {
                            Button("Kaydet") {
                                saveChanges(from: entry)
                            }
                            .fontWeight(.semibold)
                            .foregroundStyle(colors.accent)
                            .disabled(noteText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        } else {
                            Button {
                                syncDraft(from: entry)
                                isEditing = true
                            } label: {
                                Image(systemName: "pencil")
                                    .foregroundStyle(colors.accent)
                            }
                            .accessibilityLabel("Notu Düzenle")

                            Button(role: .destructive) {
                                if entry.isUndeletable {
                                    showUndeletableAlert = true
                                } else {
                                    showDeleteConfirm = true
                                }
                            } label: {
                                Image(systemName: entry.isUndeletable ? "lock.shield.fill" : "trash")
                                    .foregroundStyle(entry.isUndeletable ? colors.warning : colors.danger)
                            }
                            .accessibilityLabel(entry.isUndeletable ? "Korumalı Not" : "Notu Sil")
                        }
                    }
                }
                .onAppear {
                    if loadedKey != entry.id {
                        syncDraft(from: entry)
                        loadedKey = entry.id
                    }
                }
                .sheet(isPresented: $showAddReviewSheet) {
                    AddPeerReviewSheet { review in
                        var updated = entry
                        updated.reviews.append(review)
                        Task {
                            await viewModel.updateNotebookEntry(projectId: projectId, entry: updated)
                        }
                    }
                }
                .sheet(isPresented: $showProcedurePicker) {
                    NotebookProcedurePickerSheet(
                        allProcedures: project?.procedures ?? [],
                        selectedNames: Set(attachedProcedures)
                    ) { name in
                        if !attachedProcedures.contains(name) {
                            attachedProcedures.append(name)
                            var updated = entry
                            updated.procedures = attachedProcedures
                            Task {
                                await viewModel.updateNotebookEntry(projectId: projectId, entry: updated)
                            }
                        }
                    }
                }
                .sheet(isPresented: $showSamplePicker) {
                    NotebookSamplePickerSheet(
                        allSamples: project?.samples ?? [],
                        selectedIds: Set(attachedSamples)
                    ) { sampleId in
                        if !attachedSamples.contains(sampleId) {
                            attachedSamples.append(sampleId)
                            var updated = entry
                            updated.attachedSamples = attachedSamples
                            Task {
                                await viewModel.updateNotebookEntry(projectId: projectId, entry: updated)
                            }
                        }
                    }
                }
                .alert("Notu Sil?", isPresented: $showDeleteConfirm) {
                    Button("Vazgeç", role: .cancel) {}
                    Button("Sil", role: .destructive) {
                        Task {
                            await viewModel.deleteNotebookEntry(projectId: projectId, entryId: entry.id)
                            dismiss()
                        }
                    }
                } message: {
                    Text("Bu laboratuvar defteri kaydını silmek istediğinizden emin misiniz?")
                }
                .alert("Silinemez Acil Not", isPresented: $showUndeletableAlert) {
                    Button("Tamam", role: .cancel) {}
                } message: {
                    Text("Bu kayıt acil / koruma altında (`undeletable`) olduğu için silinemez.")
                }
            } else {
                VStack(spacing: 12) {
                    Image(systemName: "book.pages")
                        .font(.system(size: 38))
                        .foregroundStyle(colors.text3)
                    Text("Not bulunamadı")
                        .font(.headline)
                        .foregroundStyle(colors.text)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(colors.background.ignoresSafeArea())
            }
        }
    }

    // MARK: - Bölümler

    private func emergencyBanner(entry: NotebookEntry) -> some View {
        HStack(spacing: 10) {
            Image(systemName: entry.isEmergency ? "exclamationmark.triangle.fill" : "lock.shield.fill")
                .font(.title3)
                .foregroundStyle(entry.isEmergency ? colors.danger : colors.warning)

            VStack(alignment: .leading, spacing: 2) {
                Text(entry.isEmergency ? "ACİL DURUM KAYDI" : "KORUMALI KAYIT")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(entry.isEmergency ? colors.danger : colors.warning)
                Text(entry.isUndeletable
                     ? "Bu kayıt denetim bütünlüğü gereği silinemez olarak işaretlenmiştir."
                     : "Acil durum notu olarak işaretlendi.")
                    .font(.caption2)
                    .foregroundStyle(colors.text2)
            }
            Spacer()
        }
        .padding(12)
        .background((entry.isEmergency ? colors.danger : colors.warning).opacity(0.14))
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(
            RoundedRectangle(cornerRadius: 12)
                .stroke((entry.isEmergency ? colors.danger : colors.warning).opacity(0.55), lineWidth: 1)
        )
    }

    private func metaSection(entry: NotebookEntry) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label(entry.timestamp, systemImage: "clock")
                    .font(.system(size: 12, weight: .medium, design: .monospaced))
                    .foregroundStyle(colors.text2)
                Spacer()
                if isEditing {
                    Toggle("Acil", isOn: $isEmergency)
                        .labelsHidden()
                        .tint(colors.danger)
                }
            }

            if isEditing {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Yapanlar (virgülle ayırın)")
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                    TextField("Araştırmacılar", text: $authorsText)
                        .textFieldStyle(.roundedBorder)
                }
            } else {
                HStack(spacing: 6) {
                    Image(systemName: "person.2.fill")
                        .font(.caption)
                        .foregroundStyle(colors.accent)
                    Text(entry.yapanlar.isEmpty ? "Araştırmacı" : entry.yapanlar.joined(separator: ", "))
                        .font(.subheadline)
                        .foregroundStyle(colors.text)
                }
            }
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
    }

    private func contentSection(entry: NotebookEntry) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Not İçeriği")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(colors.text)

            if isEditing {
                TextEditor(text: $noteText)
                    .frame(minHeight: 180)
                    .padding(8)
                    .scrollContentBackground(.hidden)
                    .background(colors.background3)
                    .foregroundStyle(colors.text)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
            } else {
                Text(entry.note)
                    .font(.body)
                    .foregroundStyle(colors.text)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .textSelection(.enabled)
            }
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
    }

    private func linkedProceduresSection(entry: NotebookEntry) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Bağlı Prosedürler (\(entry.procedures.count))")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(colors.text)
                Spacer()
                Button {
                    showProcedurePicker = true
                } label: {
                    Label("Bağla", systemImage: "plus.circle")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.accent)
                }
                .buttonStyle(.plain)
            }

            if entry.procedures.isEmpty {
                Text("Bağlı prosedür yok.")
                    .font(.caption)
                    .foregroundStyle(colors.text3)
            } else {
                ForEach(entry.procedures, id: \.self) { procName in
                    HStack {
                        Image(systemName: "list.bullet.clipboard")
                            .foregroundStyle(colors.accent)
                        Text(procName)
                            .font(.subheadline)
                            .foregroundStyle(colors.text)
                        Spacer()
                        Button {
                            var updated = entry
                            updated.procedures.removeAll { $0 == procName }
                            attachedProcedures = updated.procedures
                            Task {
                                await viewModel.updateNotebookEntry(projectId: projectId, entry: updated)
                            }
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundStyle(colors.text3)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(10)
                    .background(colors.background3)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }
            }
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
    }

    private func linkedSamplesSection(entry: NotebookEntry) -> some View {
        let projectSamples = project?.samples ?? []

        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Bağlı Örnekler (\(entry.attachedSamples.count))")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(colors.text)
                Spacer()
                Button {
                    showSamplePicker = true
                } label: {
                    Label("Bağla", systemImage: "plus.circle")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.accent)
                }
                .buttonStyle(.plain)
            }

            if entry.attachedSamples.isEmpty {
                Text("Bağlı örnek yok.")
                    .font(.caption)
                    .foregroundStyle(colors.text3)
            } else {
                ForEach(entry.attachedSamples, id: \.self) { sampleId in
                    let sample = projectSamples.first { $0.id == sampleId || $0.sampleCode == sampleId }
                    HStack {
                        Text(sample?.sampleCode ?? sampleId)
                            .font(.system(size: 11, weight: .bold, design: .monospaced))
                            .foregroundStyle(colors.onPrimary)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 3)
                            .background(colors.accent)
                            .clipShape(RoundedRectangle(cornerRadius: 6))

                        Text(sample?.description ?? "Örnek")
                            .font(.subheadline)
                            .foregroundStyle(colors.text)
                            .lineLimit(1)

                        Spacer()

                        Button {
                            var updated = entry
                            updated.attachedSamples.removeAll { $0 == sampleId }
                            attachedSamples = updated.attachedSamples
                            Task {
                                await viewModel.updateNotebookEntry(projectId: projectId, entry: updated)
                            }
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundStyle(colors.text3)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(10)
                    .background(colors.background3)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }
            }
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
    }

    private func peerReviewsSection(entry: NotebookEntry) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Hakem / Ekip İncelemeleri (\(entry.reviews.count))")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(colors.text)
                Spacer()
                Button {
                    showAddReviewSheet = true
                } label: {
                    Label("Yorum Ekle", systemImage: "plus.bubble")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.accent)
                }
                .buttonStyle(.plain)
            }

            if entry.reviews.isEmpty {
                Text("Henüz inceleme yorumu eklenmemiş.")
                    .font(.caption)
                    .foregroundStyle(colors.text3)
            } else {
                ForEach(Array(entry.reviews.enumerated()), id: \.offset) { _, review in
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Label(review.reviewer, systemImage: "person.crop.circle")
                                .font(.caption.weight(.bold))
                                .foregroundStyle(colors.text)
                            Spacer()
                            Label(
                                review.approved ? "Onaylandı" : "Revizyon",
                                systemImage: review.approved ? "checkmark.seal.fill" : "exclamationmark.bubble.fill"
                            )
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(review.approved ? colors.ok : colors.warning)
                        }

                        Text(review.comment)
                            .font(.caption)
                            .foregroundStyle(colors.text2)

                        Text(review.timestamp)
                            .font(.caption2)
                            .foregroundStyle(colors.text3)
                    }
                    .padding(12)
                    .background(colors.background3)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }
            }
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
    }

    // MARK: - Yardımcılar

    private func syncDraft(from entry: NotebookEntry) {
        noteText = entry.note
        timestampText = entry.timestamp
        authorsText = entry.yapanlar.joined(separator: ", ")
        isEmergency = entry.isEmergency
        attachedProcedures = entry.procedures
        attachedSamples = entry.attachedSamples
    }

    private func saveChanges(from entry: NotebookEntry) {
        let trimmed = noteText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let authors = authorsText
            .split(separator: ",")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        var updated = entry
        updated.note = trimmed
        updated.timestamp = timestampText.isEmpty ? entry.timestamp : timestampText
        updated.yapanlar = authors.isEmpty ? ["Araştırmacı"] : authors
        updated.isEmergency = isEmergency
        updated.procedures = attachedProcedures
        updated.attachedSamples = attachedSamples

        Task {
            await viewModel.updateNotebookEntry(projectId: projectId, entry: updated)
            isEditing = false
        }
    }
}

// MARK: - Sheet'ler

private struct AddPeerReviewSheet: View {
    let onSave: (PeerReview) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var reviewer = ""
    @State private var comment = ""
    @State private var approved = true

    var body: some View {
        NavigationStack {
            Form {
                Section("İnceleme Bilgileri") {
                    TextField("İnceleyen kişi", text: $reviewer)
                    Toggle("Onayla", isOn: $approved)
                    TextField("Yorum / Geri bildirim", text: $comment, axis: .vertical)
                        .lineLimit(3...6)
                }
            }
            .navigationTitle("İnceleme Ekle")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let rev = reviewer.trimmingCharacters(in: .whitespacesAndNewlines)
                        let com = comment.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !rev.isEmpty, !com.isEmpty else { return }
                        onSave(PeerReview(reviewer: rev, comment: com, approved: approved))
                        dismiss()
                    }
                    .disabled(
                        reviewer.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
                        comment.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    )
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct NotebookProcedurePickerSheet: View {
    let allProcedures: [Procedure]
    let selectedNames: Set<String>
    let onSelect: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    private var available: [Procedure] {
        allProcedures.filter { !selectedNames.contains($0.ad) }
    }

    var body: some View {
        NavigationStack {
            List {
                if available.isEmpty {
                    Text("Bağlanabilecek yeni prosedür yok.")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(available) { proc in
                        Button {
                            onSelect(proc.ad)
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

private struct NotebookSamplePickerSheet: View {
    let allSamples: [SampleMaster]
    let selectedIds: Set<String>
    let onSelect: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    private var available: [SampleMaster] {
        allSamples.filter { !selectedIds.contains($0.id) }
    }

    var body: some View {
        NavigationStack {
            List {
                if available.isEmpty {
                    Text("Bağlanabilecek yeni örnek yok.")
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
