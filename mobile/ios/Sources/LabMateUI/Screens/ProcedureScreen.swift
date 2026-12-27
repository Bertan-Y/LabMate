import SwiftUI

import LabMateCore

/// Prosedür detay, malzeme listesi, geri sayım zamanlayıcıları ve adım adım yürütme
/// (checklist) ekranı — Android `ProcedureScreen.kt` SwiftUI portu.
@MainActor
public struct ProcedureScreen: View {
    public let projectId: String
    public let procedureId: String

    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors
    @Environment(\.dismiss) private var dismiss

    @State private var name = ""
    @State private var freeformSteps = ""
    @State private var ingredients: [Ingredient] = []
    @State private var timers: [TimerStep] = []
    @State private var protocolSteps: [ProcedureStep] = []
    @State private var loadedKey: String?
    @State private var hasUnsavedChanges = false

    // Geri sayım zamanlayıcı durumu
    @State private var activeTimerId: String?
    @State private var remainingSeconds: Int = 0
    @State private var isTimerRunning = false

    // Sheet'ler
    @State private var showAddIngredientSheet = false
    @State private var showAddTimerSheet = false
    @State private var showAddStepSheet = false
    @State private var editingStepIndex: Int?
    @State private var showDeleteConfirm = false

    public init(projectId: String, procedureId: String, viewModel: LabMateViewModel) {
        self.projectId = projectId
        self.procedureId = procedureId
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    private var project: Project? {
        viewModel.projects.first { $0.id == projectId }
    }

    private var procedure: Procedure? {
        project?.procedures.first { $0.id == procedureId }
    }

    private var completedStepsCount: Int {
        protocolSteps.filter { $0.completedAt != nil && !$0.completedAt!.isEmpty }.count
    }

    public var body: some View {
        Group {
            if let procedure {
                List {
                    headerSection
                    if activeTimerId != nil {
                        activeCountdownSection
                    }
                    protocolStepsSection
                    ingredientsSection
                    timersSection
                    notesSection
                    deleteSection(procedure: procedure)
                }
                .scrollContentBackground(.hidden)
                .background(colors.background.ignoresSafeArea())
                .navigationTitle(name.isEmpty ? "Prosedür" : name)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Kaydet") {
                            saveChanges(from: procedure)
                        }
                        .fontWeight(.semibold)
                        .foregroundStyle(hasUnsavedChanges ? colors.accent : colors.text2)
                        .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
                .onAppear {
                    if loadedKey != procedure.id {
                        syncDraft(from: procedure)
                        loadedKey = procedure.id
                    }
                }
                .task(id: isTimerRunning) {
                    guard isTimerRunning else { return }
                    while isTimerRunning && remainingSeconds > 0 && !Task.isCancelled {
                        try? await Task.sleep(for: .seconds(1))
                        guard !Task.isCancelled, isTimerRunning else { break }
                        if remainingSeconds > 0 {
                            remainingSeconds -= 1
                        }
                        if remainingSeconds == 0 {
                            isTimerRunning = false
                        }
                    }
                }
                .sheet(isPresented: $showAddIngredientSheet) {
                    AddIngredientSheet { ingredient in
                        ingredients.append(ingredient)
                        hasUnsavedChanges = true
                    }
                }
                .sheet(isPresented: $showAddTimerSheet) {
                    AddTimerStepSheet { timerStep in
                        timers.append(timerStep)
                        hasUnsavedChanges = true
                    }
                }
                .sheet(isPresented: $showAddStepSheet) {
                    ProcedureStepEditorSheet(existing: nil) { step in
                        protocolSteps.append(step)
                        hasUnsavedChanges = true
                    }
                }
                .sheet(isPresented: Binding(
                    get: { editingStepIndex != nil },
                    set: { if !$0 { editingStepIndex = nil } }
                )) {
                    if let idx = editingStepIndex, idx < protocolSteps.count {
                        ProcedureStepEditorSheet(existing: protocolSteps[idx]) { updated in
                            protocolSteps[idx] = updated
                            hasUnsavedChanges = true
                        }
                    }
                }
                .alert("Prosedürü Sil?", isPresented: $showDeleteConfirm) {
                    Button("Vazgeç", role: .cancel) {}
                    Button("Sil", role: .destructive) {
                        Task {
                            await viewModel.deleteProcedure(projectId: projectId, procedureId: procedure.id)
                            dismiss()
                        }
                    }
                } message: {
                    Text("\"\(procedure.ad)\" prosedürünü silmek istediğinizden emin misiniz?")
                }
            } else {
                VStack(spacing: 12) {
                    Image(systemName: "list.bullet.clipboard")
                        .font(.system(size: 38))
                        .foregroundStyle(colors.text3)
                    Text("Prosedür bulunamadı")
                        .font(.headline)
                        .foregroundStyle(colors.text)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(colors.background.ignoresSafeArea())
            }
        }
    }

    // MARK: - Bölümler

    private var headerSection: some View {
        Section("Prosedür Adı & İlerleme") {
            TextField("Prosedür adı", text: $name)
                .font(.headline)
                .onChange(of: name) { _, _ in hasUnsavedChanges = true }

            if !protocolSteps.isEmpty {
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text("Yürütme İlerlemesi")
                            .font(.caption)
                            .foregroundStyle(colors.text2)
                        Spacer()
                        Text("\(completedStepsCount) / \(protocolSteps.count)")
                            .font(.caption.weight(.bold).monospacedDigit())
                            .foregroundStyle(colors.accent)
                    }
                    ProgressView(value: Double(completedStepsCount), total: Double(protocolSteps.count))
                        .tint(completedStepsCount == protocolSteps.count ? colors.ok : colors.accent)
                }
                .padding(.vertical, 4)
            }
        }
        .listRowBackground(colors.background2)
    }

    private var activeCountdownSection: some View {
        let timerLabel = timers.first(where: { $0.id == activeTimerId })?.label ?? "Bekleme Zamanlayıcısı"

        return Section("Aktif Geri Sayım") {
            VStack(spacing: 10) {
                Text(timerLabel)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(colors.text)

                Text(formattedDuration(remainingSeconds))
                    .font(.system(size: 34, weight: .bold, design: .monospaced))
                    .foregroundStyle(remainingSeconds == 0 ? colors.ok : colors.accent)

                HStack(spacing: 12) {
                    Button {
                        isTimerRunning.toggle()
                    } label: {
                        Label(isTimerRunning ? "Duraklat" : "Devam Et", systemImage: isTimerRunning ? "pause.fill" : "play.fill")
                            .font(.caption.weight(.semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .background(colors.accent)
                            .foregroundStyle(colors.onPrimary)
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                    }
                    .buttonStyle(.plain)
                    .disabled(remainingSeconds == 0)

                    Button {
                        isTimerRunning = false
                        activeTimerId = nil
                        remainingSeconds = 0
                    } label: {
                        Label("Kapat", systemImage: "stop.fill")
                            .font(.caption.weight(.semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .background(colors.danger.opacity(0.18))
                            .foregroundStyle(colors.danger)
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.vertical, 6)
        }
        .listRowBackground(colors.background2)
    }

    private var protocolStepsSection: some View {
        Section {
            if protocolSteps.isEmpty {
                Text("Yapısal protokol adımı yok. Aşağıdan yeni adım ekleyin.")
                    .font(.caption)
                    .foregroundStyle(colors.text3)
            } else {
                ForEach(Array(protocolSteps.enumerated()), id: \.offset) { idx, step in
                    let isDone = step.completedAt != nil && !step.completedAt!.isEmpty
                    HStack(alignment: .top, spacing: 12) {
                        Button {
                            var copy = protocolSteps[idx]
                            copy.completedAt = isDone ? nil : LabDefteriTarih.simdiDakika()
                            protocolSteps[idx] = copy
                            hasUnsavedChanges = true
                        } label: {
                            Image(systemName: isDone ? "checkmark.circle.fill" : "circle")
                                .font(.title3)
                                .foregroundStyle(isDone ? colors.ok : colors.text2)
                        }
                        .buttonStyle(.plain)

                        VStack(alignment: .leading, spacing: 4) {
                            HStack(spacing: 6) {
                                Text("\(idx + 1).")
                                    .font(.system(size: 12, weight: .bold, design: .monospaced))
                                    .foregroundStyle(colors.accent)
                                Text(step.description.isEmpty ? step.action : step.description)
                                    .font(.subheadline.weight(.medium))
                                    .foregroundStyle(isDone ? colors.text2 : colors.text)
                                    .strikethrough(isDone)
                            }

                            HStack(spacing: 8) {
                                Text(stepTypeLabel(step.type))
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(colors.text2)
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(colors.background3)
                                    .clipShape(Capsule())

                                if step.durationSeconds > 0 {
                                    Button {
                                        startCountdown(id: "step-\(idx)", seconds: step.durationSeconds)
                                    } label: {
                                        Label(formattedDuration(step.durationSeconds), systemImage: "timer")
                                            .font(.caption2.weight(.semibold))
                                            .foregroundStyle(colors.warning)
                                    }
                                    .buttonStyle(.plain)
                                }

                                if let substance = step.substanceName, !substance.isEmpty {
                                    Text("\(substance) \(step.amount ?? "") \(step.unit ?? "")")
                                        .font(.caption2)
                                        .foregroundStyle(colors.secondary)
                                }
                            }

                            if let completed = step.completedAt, !completed.isEmpty {
                                Text("Tamamlandı: \(completed)")
                                    .font(.caption2)
                                    .foregroundStyle(colors.ok)
                            }
                        }
                        Spacer()

                        Button {
                            editingStepIndex = idx
                        } label: {
                            Image(systemName: "pencil")
                                .font(.caption)
                                .foregroundStyle(colors.text3)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.vertical, 4)
                }
                .onDelete { offsets in
                    protocolSteps.remove(atOffsets: offsets)
                    hasUnsavedChanges = true
                }
                .onMove { source, dest in
                    protocolSteps.move(fromOffsets: source, toOffset: dest)
                    hasUnsavedChanges = true
                }
            }

            Button {
                showAddStepSheet = true
            } label: {
                Label("Protokol Adımı Ekle", systemImage: "plus.circle")
                    .foregroundStyle(colors.accent)
            }
        } header: {
            Text("Protokol Adımları (\(protocolSteps.count))")
        }
        .listRowBackground(colors.background2)
    }

    private var ingredientsSection: some View {
        Section {
            if ingredients.isEmpty {
                Text("Malzeme listesi boş.")
                    .font(.caption)
                    .foregroundStyle(colors.text3)
            } else {
                ForEach(Array(ingredients.enumerated()), id: \.offset) { _, ing in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(ing.isim)
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(colors.text)
                            if !ing.aciklama.isEmpty {
                                Text(ing.aciklama)
                                    .font(.caption2)
                                    .foregroundStyle(colors.text2)
                            }
                        }
                        Spacer()
                        Text("\(ing.miktar) \(ing.birim)")
                            .font(.subheadline.weight(.bold).monospacedDigit())
                            .foregroundStyle(colors.accent)
                    }
                }
                .onDelete { offsets in
                    ingredients.remove(atOffsets: offsets)
                    hasUnsavedChanges = true
                }
            }

            Button {
                showAddIngredientSheet = true
            } label: {
                Label("Malzeme Ekle", systemImage: "plus.circle")
                    .foregroundStyle(colors.accent)
            }
        } header: {
            Text("Malzemeler (\(ingredients.count))")
        }
        .listRowBackground(colors.background2)
    }

    private var timersSection: some View {
        Section {
            if timers.isEmpty {
                Text("Kayıtlı bekleme zamanlayıcısı yok.")
                    .font(.caption)
                    .foregroundStyle(colors.text3)
            } else {
                ForEach(timers) { timer in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(timer.label)
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(colors.text)
                            Text(formattedDuration(timer.durationSeconds))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(colors.text2)
                        }
                        Spacer()
                        Button {
                            startCountdown(id: timer.id, seconds: timer.durationSeconds)
                        } label: {
                            Label("Başlat", systemImage: "play.circle.fill")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(colors.accent)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .onDelete { offsets in
                    timers.remove(atOffsets: offsets)
                    hasUnsavedChanges = true
                }
            }

            Button {
                showAddTimerSheet = true
            } label: {
                Label("Bekleme Zamanlayıcısı Ekle", systemImage: "timer")
                    .foregroundStyle(colors.accent)
            }
        } header: {
            Text("Bekleme Zamanlayıcıları (\(timers.count))")
        }
        .listRowBackground(colors.background2)
    }

    private var notesSection: some View {
        Section("Genel Açıklama / Metin Adımları") {
            TextField("Serbest metin notları...", text: $freeformSteps, axis: .vertical)
                .lineLimit(3...8)
                .onChange(of: freeformSteps) { _, _ in hasUnsavedChanges = true }
        }
        .listRowBackground(colors.background2)
    }

    private func deleteSection(procedure: Procedure) -> some View {
        Section {
            Button(role: .destructive) {
                showDeleteConfirm = true
            } label: {
                Label("Prosedürü Sil", systemImage: "trash")
            }
        }
        .listRowBackground(colors.background2)
    }

    // MARK: - Yardımcılar

    private func syncDraft(from procedure: Procedure) {
        name = procedure.ad
        freeformSteps = procedure.adimlar
        ingredients = procedure.malzemeler
        timers = procedure.beklemeler
        protocolSteps = procedure.protocolSteps
        hasUnsavedChanges = false
    }

    private func saveChanges(from procedure: Procedure) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }

        var updated = procedure
        updated.ad = trimmed
        updated.adimlar = freeformSteps.trimmingCharacters(in: .whitespacesAndNewlines)
        updated.malzemeler = ingredients
        updated.beklemeler = timers
        updated.protocolSteps = protocolSteps

        Task {
            await viewModel.updateProcedure(projectId: projectId, procedure: updated)
            hasUnsavedChanges = false
        }
    }

    private func startCountdown(id: String, seconds: Int) {
        guard seconds > 0 else { return }
        activeTimerId = id
        remainingSeconds = seconds
        isTimerRunning = true
    }

    private func formattedDuration(_ totalSeconds: Int) -> String {
        let h = totalSeconds / 3600
        let m = (totalSeconds % 3600) / 60
        let s = totalSeconds % 60
        if h > 0 {
            return String(format: "%02d:%02d:%02d", h, m, s)
        }
        return String(format: "%02d:%02d", m, s)
    }

    private func stepTypeLabel(_ type: String) -> String {
        switch type.uppercased() {
        case "WAIT": return "Bekleme"
        case "ADD_SUBSTANCE": return "Madde Ekleme"
        case "MEASUREMENT": return "Ölçüm"
        default: return "İşlem"
        }
    }
}

// MARK: - Sheet'ler

private struct AddIngredientSheet: View {
    let onSave: (Ingredient) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var isim = ""
    @State private var miktar = ""
    @State private var birim = "mL"
    @State private var aciklama = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("Malzeme Bilgileri") {
                    TextField("Malzeme adı", text: $isim)
                    HStack {
                        TextField("Miktar", text: $miktar)
                            .keyboardType(.decimalPad)
                        TextField("Birim (mL, mg, mM...)", text: $birim)
                    }
                    TextField("Açıklama (isteğe bağlı)", text: $aciklama)
                }
            }
            .navigationTitle("Malzeme Ekle")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Ekle") {
                        let trimmed = isim.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        let ing = Ingredient(
                            isim: trimmed,
                            miktar: miktar.trimmingCharacters(in: .whitespacesAndNewlines),
                            birim: birim.trimmingCharacters(in: .whitespacesAndNewlines),
                            aciklama: aciklama.trimmingCharacters(in: .whitespacesAndNewlines)
                        )
                        onSave(ing)
                        dismiss()
                    }
                    .disabled(isim.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct AddTimerStepSheet: View {
    let onSave: (TimerStep) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var label = ""
    @State private var minutesText = "5"
    @State private var secondsText = "0"

    private var totalSeconds: Int {
        let m = Int(minutesText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0
        let s = Int(secondsText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0
        return max(0, m * 60 + s)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Zamanlayıcı") {
                    TextField("Etiket (örn. İnkübasyon)", text: $label)
                    HStack {
                        TextField("Dakika", text: $minutesText)
                            .keyboardType(.numberPad)
                        TextField("Saniye", text: $secondsText)
                            .keyboardType(.numberPad)
                    }
                }
            }
            .navigationTitle("Bekleme Zamanlayıcısı")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Ekle") {
                        let trimmed = label.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty, totalSeconds > 0 else { return }
                        onSave(TimerStep(label: trimmed, durationSeconds: totalSeconds))
                        dismiss()
                    }
                    .disabled(label.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || totalSeconds <= 0)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}

private struct ProcedureStepEditorSheet: View {
    let existing: ProcedureStep?
    let onSave: (ProcedureStep) -> Void
    @Environment(\.dismiss) private var dismiss

    private let types: [(code: String, label: String)] = [
        ("ACTION", "İşlem"),
        ("WAIT", "Bekleme"),
        ("ADD_SUBSTANCE", "Madde Ekleme"),
        ("MEASUREMENT", "Ölçüm")
    ]

    @State private var type: String
    @State private var actionText: String
    @State private var descriptionText: String
    @State private var durationText: String
    @State private var substanceName: String
    @State private var amount: String
    @State private var unit: String

    init(existing: ProcedureStep?, onSave: @escaping (ProcedureStep) -> Void) {
        self.existing = existing
        self.onSave = onSave
        _type = State(initialValue: existing?.type ?? "ACTION")
        _actionText = State(initialValue: existing?.action ?? "")
        _descriptionText = State(initialValue: existing?.description ?? "")
        _durationText = State(initialValue: existing.map { $0.durationSeconds > 0 ? "\($0.durationSeconds)" : "" } ?? "")
        _substanceName = State(initialValue: existing?.substanceName ?? "")
        _amount = State(initialValue: existing?.amount ?? "")
        _unit = State(initialValue: existing?.unit ?? "")
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Adım Türü") {
                    Picker("Tür", selection: $type) {
                        ForEach(types, id: \.code) { item in
                            Text(item.label).tag(item.code)
                        }
                    }
                }

                Section("Açıklama") {
                    TextField("Kısa eylem", text: $actionText)
                    TextField("Detaylı açıklama", text: $descriptionText, axis: .vertical)
                        .lineLimit(2...5)
                    TextField("Süre (saniye, isteğe bağlı)", text: $durationText)
                        .keyboardType(.numberPad)
                }

                if type == "ADD_SUBSTANCE" || type == "MEASUREMENT" {
                    Section("Madde / Ölçüm") {
                        TextField("Madde adı", text: $substanceName)
                        HStack {
                            TextField("Miktar / Değer", text: $amount)
                            TextField("Birim", text: $unit)
                        }
                    }
                }
            }
            .navigationTitle(existing == nil ? "Yeni Protokol Adımı" : "Adımı Düzenle")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Kaydet") {
                        let desc = descriptionText.trimmingCharacters(in: .whitespacesAndNewlines)
                        let act = actionText.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !desc.isEmpty || !act.isEmpty else { return }
                        let dur = Int(durationText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0
                        let sub = substanceName.trimmingCharacters(in: .whitespacesAndNewlines)
                        let amt = amount.trimmingCharacters(in: .whitespacesAndNewlines)
                        let u = unit.trimmingCharacters(in: .whitespacesAndNewlines)

                        let step = ProcedureStep(
                            type: type,
                            action: act.isEmpty ? desc : act,
                            durationSeconds: dur,
                            description: desc.isEmpty ? act : desc,
                            completedAt: existing?.completedAt,
                            substanceName: sub.isEmpty ? nil : sub,
                            substanceType: existing?.substanceType,
                            amount: amt.isEmpty ? nil : amt,
                            measuredValue: existing?.measuredValue,
                            unit: u.isEmpty ? nil : u
                        )
                        onSave(step)
                        dismiss()
                    }
                    .disabled(
                        descriptionText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
                        actionText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    )
                    .fontWeight(.semibold)
                }
            }
        }
    }
}
