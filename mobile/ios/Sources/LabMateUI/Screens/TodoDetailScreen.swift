import SwiftUI

import LabMateCore

/// Görev detay ekranı — Android `TodoDetailScreen.kt` SwiftUI portu.
///
/// Görev başlığı, açıklama, teslim tarihi (`dueDate`), plan tarihi (`planDate`),
/// atananlar (`assignedTo`), durum (`PLANNED` / `IN_PROGRESS` / `DONE` / `CANCELLED`),
/// erteleme talebi (`PostponeRequest`), bağlı prosedürler ve kaydet/tamamla/sil aksiyonları.
@MainActor
public struct TodoDetailScreen: View {
    public let projectId: String
    public let todoId: String

    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors
    @Environment(\.dismiss) private var dismiss

    @State private var taskTitle = ""
    @State private var taskDescription = ""
    @State private var dueDate = ""
    @State private var planDate = ""
    @State private var assignedText = ""
    @State private var taskStatus = "PLANNED"
    @State private var isDone = false
    @State private var attachedProcedures: [String] = []
    @State private var loadedKey: String?

    @State private var showPostponeSheet = false
    @State private var showProcedurePicker = false
    @State private var showDeleteConfirm = false

    private static let statuses: [(code: String, label: String)] = [
        ("PLANNED", "Planlandı"),
        ("IN_PROGRESS", "Devam Ediyor"),
        ("DONE", "Tamamlandı"),
        ("CANCELLED", "İptal")
    ]

    public init(projectId: String, todoId: String, viewModel: LabMateViewModel) {
        self.projectId = projectId
        self.todoId = todoId
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    private var project: Project? {
        viewModel.projects.first { $0.id == projectId }
    }

    private var todoItem: TodoItem? {
        project?.todoList.first { $0.id == todoId }
    }

    public var body: some View {
        Group {
            if let item = todoItem {
                Form {
                    Section("Görev Bilgileri") {
                        TextField("Görev başlığı", text: $taskTitle)
                            .font(.headline)

                        TextField("Açıklama", text: $taskDescription, axis: .vertical)
                            .lineLimit(3...8)
                    }
                    .listRowBackground(colors.background2)

                    Section("Durum") {
                        Picker("Görev Durumu", selection: $taskStatus) {
                            ForEach(Self.statuses, id: \.code) { st in
                                Text(st.label).tag(st.code)
                            }
                        }
                        .onChange(of: taskStatus) { _, newValue in
                            isDone = (newValue == "DONE")
                        }

                        Toggle("Tamamlandı", isOn: $isDone)
                            .tint(colors.ok)
                            .onChange(of: isDone) { _, newValue in
                                if newValue {
                                    taskStatus = "DONE"
                                } else if taskStatus == "DONE" {
                                    taskStatus = "PLANNED"
                                }
                            }
                    }
                    .listRowBackground(colors.background2)

                    Section("Tarihler & Atananlar") {
                        TextField("Teslim tarihi (GG.AA.YYYY)", text: $dueDate)
                        TextField("Plan tarihi (GG.AA.YYYY)", text: $planDate)
                        TextField("Atananlar (virgülle ayırın)", text: $assignedText)
                    }
                    .listRowBackground(colors.background2)

                    postponeSection(item: item)
                    linkedProceduresSection(item: item)
                    actionsSection(item: item)
                }
                .scrollContentBackground(.hidden)
                .background(colors.background.ignoresSafeArea())
                .navigationTitle("Görev Detayı")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Kaydet") {
                            saveChanges(from: item)
                        }
                        .fontWeight(.semibold)
                        .foregroundStyle(colors.accent)
                        .disabled(taskTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
                .onAppear {
                    if loadedKey != item.id {
                        syncDraft(from: item)
                        loadedKey = item.id
                    }
                }
                .sheet(isPresented: $showPostponeSheet) {
                    PostponeRequestSheet(
                        currentDate: dueDate.isEmpty ? item.date : dueDate
                    ) { request in
                        var updated = buildUpdatedItem(from: item)
                        updated.postponeRequest = request
                        updated.taskStatus = "POSTPONE_PENDING"
                        Task {
                            await viewModel.updateTodo(projectId: projectId, item: updated)
                        }
                    }
                }
                .sheet(isPresented: $showProcedurePicker) {
                    TodoProcedurePickerSheet(
                        allProcedures: project?.procedures ?? [],
                        selectedNames: Set(attachedProcedures)
                    ) { procName in
                        if !attachedProcedures.contains(procName) {
                            attachedProcedures.append(procName)
                        }
                    }
                }
                .alert("Görevi Sil?", isPresented: $showDeleteConfirm) {
                    Button("Vazgeç", role: .cancel) {}
                    Button("Sil", role: .destructive) {
                        Task {
                            await viewModel.deleteTodo(projectId: projectId, todoId: item.id)
                            dismiss()
                        }
                    }
                } message: {
                    Text("\"\(item.task)\" görevini silmek istediğinizden emin misiniz?")
                }
            } else {
                VStack(spacing: 12) {
                    Image(systemName: "checklist")
                        .font(.system(size: 38))
                        .foregroundStyle(colors.text3)
                    Text("Görev bulunamadı")
                        .font(.headline)
                        .foregroundStyle(colors.text)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(colors.background.ignoresSafeArea())
            }
        }
    }

    // MARK: - Bölümler

    @ViewBuilder
    private func postponeSection(item: TodoItem) -> some View {
        Section("Erteleme Talebi") {
            if let req = item.postponeRequest {
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text("Durum: \(postponeStatusLabel(req.status))")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(postponeStatusColor(req.status))
                        Spacer()
                        Text("\(req.previousDate) → \(req.requestedDate)")
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(colors.text2)
                    }

                    if !req.reason.isEmpty {
                        Text("Gerekçe: \(req.reason)")
                            .font(.caption)
                            .foregroundStyle(colors.text)
                    }

                    if !req.requestedBy.isEmpty {
                        Text("Talep eden: \(req.requestedBy)")
                            .font(.caption2)
                            .foregroundStyle(colors.text3)
                    }

                    if req.status == "PENDING" {
                        HStack(spacing: 10) {
                            Button {
                                decidePostpone(item: item, approved: true)
                            } label: {
                                Label("Onayla", systemImage: "checkmark.circle.fill")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(colors.ok)
                            }
                            .buttonStyle(.bordered)

                            Button(role: .destructive) {
                                decidePostpone(item: item, approved: false)
                            } label: {
                                Label("Reddet", systemImage: "xmark.circle.fill")
                                    .font(.caption.weight(.semibold))
                            }
                            .buttonStyle(.bordered)
                        }
                        .padding(.top, 4)
                    }
                }
                .padding(.vertical, 4)
            } else {
                Button {
                    showPostponeSheet = true
                } label: {
                    Label("Erteleme Talebi Oluştur", systemImage: "calendar.badge.clock")
                        .foregroundStyle(colors.warning)
                }
            }
        }
        .listRowBackground(colors.background2)
    }

    private func linkedProceduresSection(item: TodoItem) -> some View {
        Section {
            if attachedProcedures.isEmpty {
                Text("Bağlı prosedür yok.")
                    .font(.caption)
                    .foregroundStyle(colors.text3)
            } else {
                ForEach(attachedProcedures, id: \.self) { procName in
                    HStack {
                        Image(systemName: "list.bullet.clipboard")
                            .foregroundStyle(colors.accent)
                        Text(procName)
                            .foregroundStyle(colors.text)
                        Spacer()
                        Button {
                            attachedProcedures.removeAll { $0 == procName }
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundStyle(colors.text3)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            Button {
                showProcedurePicker = true
            } label: {
                Label("Prosedür Bağla", systemImage: "plus.circle")
                    .foregroundStyle(colors.accent)
            }
        } header: {
            Text("Bağlı Prosedürler (\(attachedProcedures.count))")
        }
        .listRowBackground(colors.background2)
    }

    private func actionsSection(item: TodoItem) -> some View {
        Section {
            Button {
                Task {
                    await viewModel.toggleTodo(projectId: projectId, todoId: item.id)
                    if let refreshed = todoItem {
                        syncDraft(from: refreshed)
                    }
                }
            } label: {
                Label(
                    item.done ? "Görevi Yeniden Aç" : "Görevi Tamamla",
                    systemImage: item.done ? "arrow.uturn.backward.circle" : "checkmark.circle.fill"
                )
                .foregroundStyle(item.done ? colors.warning : colors.ok)
            }

            Button(role: .destructive) {
                showDeleteConfirm = true
            } label: {
                Label("Görevi Sil", systemImage: "trash")
            }
        }
        .listRowBackground(colors.background2)
    }

    // MARK: - Yardımcılar

    private func syncDraft(from item: TodoItem) {
        taskTitle = item.task
        taskDescription = item.description
        dueDate = item.dueDate ?? ""
        planDate = item.planDate ?? ""
        if !item.assignedTo.isEmpty {
            assignedText = item.assignedTo.joined(separator: ", ")
        } else {
            assignedText = item.assignee == DesktopBridge.ATAMA_VARSAYILAN ? "" : item.assignee
        }
        taskStatus = item.taskStatus.isEmpty ? (item.done ? "DONE" : "PLANNED") : item.taskStatus
        isDone = item.done
        attachedProcedures = item.attachedProcedures
    }

    private func buildUpdatedItem(from item: TodoItem) -> TodoItem {
        let assignees = assignedText
            .split(separator: ",")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        var updated = item
        updated.task = taskTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        updated.description = taskDescription.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedDue = dueDate.trimmingCharacters(in: .whitespacesAndNewlines)
        updated.dueDate = trimmedDue.isEmpty ? nil : trimmedDue
        let trimmedPlan = planDate.trimmingCharacters(in: .whitespacesAndNewlines)
        updated.planDate = trimmedPlan.isEmpty ? nil : trimmedPlan
        updated.assignedTo = assignees
        updated.assignee = assignees.isEmpty ? DesktopBridge.ATAMA_VARSAYILAN : assignees.joined(separator: ", ")
        updated.done = isDone
        updated.taskStatus = taskStatus
        updated.attachedProcedures = attachedProcedures
        return updated
    }

    private func saveChanges(from item: TodoItem) {
        let updated = buildUpdatedItem(from: item)
        guard !updated.task.isEmpty else { return }
        Task {
            await viewModel.updateTodo(projectId: projectId, item: updated)
            dismiss()
        }
    }

    private func decidePostpone(item: TodoItem, approved: Bool) {
        guard var req = item.postponeRequest else { return }
        req.status = approved ? "APPROVED" : "REJECTED"
        req.decidedAt = LabDefteriTarih.simdiDakika()
        var updated = buildUpdatedItem(from: item)
        updated.postponeRequest = req
        if approved {
            updated.dueDate = req.requestedDate
            dueDate = req.requestedDate
        }
        updated.taskStatus = updated.done ? "DONE" : "PLANNED"
        taskStatus = updated.taskStatus
        Task {
            await viewModel.updateTodo(projectId: projectId, item: updated)
        }
    }

    private func postponeStatusLabel(_ status: String) -> String {
        switch status.uppercased() {
        case "APPROVED": return "Onaylandı"
        case "REJECTED": return "Reddedildi"
        default: return "Beklemede"
        }
    }

    private func postponeStatusColor(_ status: String) -> Color {
        switch status.uppercased() {
        case "APPROVED": return colors.ok
        case "REJECTED": return colors.danger
        default: return colors.warning
        }
    }
}

// MARK: - Sheet'ler

private struct PostponeRequestSheet: View {
    let currentDate: String
    let onSave: (PostponeRequest) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var requestedDate = ""
    @State private var reason = ""
    @State private var requestedBy = "Araştırmacı"
    @State private var approver = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("Erteleme Bilgileri") {
                    LabeledContent("Mevcut Tarih", value: currentDate.isEmpty ? "Belirtilmedi" : currentDate)
                    TextField("Talep edilen yeni tarih (GG.AA.YYYY)", text: $requestedDate)
                    TextField("Gerekçe", text: $reason, axis: .vertical)
                        .lineLimit(2...5)
                    TextField("Talep eden", text: $requestedBy)
                    TextField("Onaylayıcı (isteğe bağlı)", text: $approver)
                }
            }
            .navigationTitle("Erteleme Talebi")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Gönder") {
                        let reqDate = requestedDate.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !reqDate.isEmpty else { return }
                        let request = PostponeRequest(
                            requestedBy: requestedBy.trimmingCharacters(in: .whitespacesAndNewlines),
                            previousDate: currentDate,
                            requestedDate: reqDate,
                            reason: reason.trimmingCharacters(in: .whitespacesAndNewlines),
                            approver: approver.trimmingCharacters(in: .whitespacesAndNewlines),
                            status: "PENDING"
                        )
                        onSave(request)
                        dismiss()
                    }
                    .disabled(requestedDate.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct TodoProcedurePickerSheet: View {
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
