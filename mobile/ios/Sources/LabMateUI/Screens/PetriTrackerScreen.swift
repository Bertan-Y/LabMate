import SwiftUI

import LabMateCore

/// Petri kabı takibi, pasaj (`passageNumber`), koloni sayımı, inkübasyon durumu,
/// `PetriLineageRef` soy ağacı ve seçili projeye `SampleMaster` olarak kaydetme ekranı.
@MainActor
public struct PetriTrackerScreen: View {
    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors

    @State private var dishes: [PetriDish] = []
    @State private var showCreateSheet = false
    @State private var selectedProjectId: String = ""
    @State private var statusBanner: String?

    public init(viewModel: LabMateViewModel) {
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    public var body: some View {
        List {
            if !viewModel.projects.isEmpty {
                Section("Hedef Proje (Örnek Kaydı İçin)") {
                    Picker("Proje", selection: $selectedProjectId) {
                        ForEach(viewModel.projects) { proj in
                            Text(proj.ad.isEmpty ? proj.id : proj.ad).tag(proj.id)
                        }
                    }
                    .listRowBackground(colors.background2)
                }
            }

            if let banner = statusBanner, !banner.isEmpty {
                Section {
                    HStack {
                        Image(systemName: "checkmark.circle.fill")
                            .foregroundStyle(colors.ok)
                        Text(banner)
                            .font(.caption)
                            .foregroundStyle(colors.text)
                        Spacer()
                        Button {
                            statusBanner = nil
                        } label: {
                            Image(systemName: "xmark")
                                .font(.caption2)
                                .foregroundStyle(colors.text3)
                        }
                        .buttonStyle(.plain)
                    }
                    .listRowBackground(colors.background2)
                }
            }

            Section("Petri Kapları (\(dishes.count))") {
                if dishes.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "circle.dotted")
                            .font(.system(size: 38))
                            .foregroundStyle(colors.text3)
                        Text("Henüz petri kabı yok")
                            .font(.headline)
                            .foregroundStyle(colors.text)
                        Text("Yeni bir petri kabı oluşturarak pasaj, koloni sayısı ve soy ağacını takip edin.")
                            .font(.caption)
                            .foregroundStyle(colors.text2)
                            .multilineTextAlignment(.center)
                        Button {
                            showCreateSheet = true
                        } label: {
                            Label("Petri Kabı Ekle", systemImage: "plus")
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
                    .padding(.vertical, 36)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } else {
                    ForEach(Array(dishes.enumerated()), id: \.element.id) { idx, dish in
                        petriCard(dish: dish, index: idx)
                            .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                            .listRowBackground(Color.clear)
                            .listRowSeparator(.hidden)
                            .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                                Button(role: .destructive) {
                                    dishes.removeAll { $0.id == dish.id }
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
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("Petri Takibi")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showCreateSheet = true
                } label: {
                    Image(systemName: "plus.circle.fill")
                        .font(.title3)
                        .foregroundStyle(colors.accent)
                }
                .accessibilityLabel("Yeni Petri Kabı")
            }
        }
        .onAppear {
            if selectedProjectId.isEmpty, let first = viewModel.projects.first {
                selectedProjectId = first.id
            }
        }
        .sheet(isPresented: $showCreateSheet) {
            CreatePetriDishSheet(nextIndex: dishes.count + 1) { dish in
                dishes.insert(dish, at: 0)
            }
        }
    }

    // MARK: - Petri Kartı

    private func petriCard(dish: PetriDish, index: Int) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(dish.code)
                    .font(.system(size: 12, weight: .bold, design: .monospaced))
                    .foregroundStyle(colors.onPrimary)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(colors.accent)
                    .clipShape(RoundedRectangle(cornerRadius: 6))

                Text(dish.label.isEmpty ? "Petri Kabı" : dish.label)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(colors.text)

                Spacer()

                Text("P\(dish.passageNumber)")
                    .font(.caption.weight(.bold).monospacedDigit())
                    .foregroundStyle(colors.secondary)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 3)
                    .background(colors.secondary.opacity(0.16))
                    .clipShape(Capsule())
            }

            HStack(spacing: 12) {
                Label(PetriInoculationType.baslik(dish.inoculationType), systemImage: "eyedropper")
                    .font(.caption2)
                    .foregroundStyle(colors.text2)

                if !dish.mediaName.isEmpty {
                    Label(dish.mediaName, systemImage: "drop.fill")
                        .font(.caption2)
                        .foregroundStyle(colors.text2)
                }

                if let temp = dish.incubationTempC {
                    Label("\(Int(temp))°C · \(dish.targetDurationHours)s", systemImage: "thermometer.medium")
                        .font(.caption2)
                        .foregroundStyle(colors.text2)
                }
            }

            // Soy ağacı (PetriLineageRef)
            if let parent = dish.parentRef {
                HStack(spacing: 6) {
                    Image(systemName: "arrow.turn.down.right")
                        .font(.caption2)
                        .foregroundStyle(colors.accent)
                    Text("Ata: \(parent.petriCode) (P\(parent.passageNumber))")
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(colors.text2)
                }
            }
            if !dish.childRefs.isEmpty {
                HStack(spacing: 6) {
                    Image(systemName: "arrow.branch")
                        .font(.caption2)
                        .foregroundStyle(colors.secondary)
                    Text("Alt Pasajlar: \(dish.childRefs.map { "\($0.petriCode)(P\($0.passageNumber))" }.joined(separator: ", "))")
                        .font(.caption2)
                        .foregroundStyle(colors.text2)
                        .lineLimit(2)
                }
            }

            // İnkübasyon durumu & Koloni sayımı
            HStack(spacing: 10) {
                Menu {
                    ForEach(PetriIncubationStatus.tumBasliklar(), id: \.0) { code, title in
                        Button(title) {
                            dishes[index].status = code
                        }
                    }
                } label: {
                    Label(PetriIncubationStatus.baslik(dish.status), systemImage: "flame.fill")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(statusColor(dish.status))
                        .padding(.horizontal, 9)
                        .padding(.vertical, 5)
                        .background(statusColor(dish.status).opacity(0.16))
                        .clipShape(Capsule())
                }

                Spacer()

                HStack(spacing: 6) {
                    Text("Koloni: \(dish.colonyCount ?? 0)")
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .foregroundStyle(colors.text)

                    Button {
                        let current = dishes[index].colonyCount ?? 0
                        dishes[index].colonyCount = max(0, current - 1)
                    } label: {
                        Image(systemName: "minus.circle")
                            .foregroundStyle(colors.text2)
                    }
                    .buttonStyle(.plain)

                    Button {
                        let current = dishes[index].colonyCount ?? 0
                        dishes[index].colonyCount = current + 1
                    } label: {
                        Image(systemName: "plus.circle.fill")
                            .foregroundStyle(colors.accent)
                    }
                    .buttonStyle(.plain)
                }
            }

            Divider().overlay(colors.border)

            // Pasajla & Projeye Örnek Kaydet
            HStack(spacing: 10) {
                Button {
                    createPassage(fromIndex: index)
                } label: {
                    Label("Pasajla (P\(dish.passageNumber + 1))", systemImage: "arrow.triangle.branch")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.secondary)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 7)
                        .background(colors.secondary.opacity(0.14))
                        .clipShape(RoundedRectangle(cornerRadius: 8))
                }
                .buttonStyle(.plain)

                Button {
                    saveAsProjectSample(dish: dish)
                } label: {
                    Label("Örnek Kaydet", systemImage: "testtube.2")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(colors.onPrimary)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 7)
                        .background(selectedProjectId.isEmpty ? colors.text3 : colors.accent)
                        .clipShape(RoundedRectangle(cornerRadius: 8))
                }
                .buttonStyle(.plain)
                .disabled(selectedProjectId.isEmpty)
            }
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(colors.border, lineWidth: 1))
    }

    // MARK: - İş Mantığı

    private func createPassage(fromIndex index: Int) {
        let parent = dishes[index]
        let nextPassage = parent.passageNumber + 1
        let childCode = "\(parent.code)-P\(nextPassage)"

        let parentRef = PetriLineageRef(
            petriId: parent.id,
            petriCode: parent.code,
            passageNumber: parent.passageNumber
        )

        let child = PetriDish(
            code: childCode,
            label: parent.label.isEmpty ? "Pasaj \(nextPassage)" : "\(parent.label) (P\(nextPassage))",
            inoculationType: parent.inoculationType,
            sampleName: parent.sampleName,
            mediaName: parent.mediaName,
            incubationTempC: parent.incubationTempC,
            incubationCondition: parent.incubationCondition,
            targetDurationHours: parent.targetDurationHours,
            status: PetriIncubationStatus.prepared,
            passageNumber: nextPassage,
            parentRef: parentRef
        )

        let childRef = PetriLineageRef(
            petriId: child.id,
            petriCode: child.code,
            passageNumber: child.passageNumber
        )
        dishes[index].childRefs.append(childRef)
        dishes[index].status = PetriIncubationStatus.subcultured
        dishes.insert(child, at: 0)
        statusBanner = "\(parent.code) → \(child.code) pasajı oluşturuldu."
    }

    private func saveAsProjectSample(dish: PetriDish) {
        guard !selectedProjectId.isEmpty else { return }
        let existingCodes = Set(
            viewModel.projects
                .first(where: { $0.id == selectedProjectId })?
                .samples.map(\.sampleCode) ?? []
        )
        let code = OrnekKodUretici.uret(mevcutKodlar: existingCodes)
        let ref = PetriLineageRef(
            petriId: dish.id,
            petriCode: dish.code,
            passageNumber: dish.passageNumber
        )
        let sample = SampleMaster(
            description: "\(dish.code) \(dish.label) (P\(dish.passageNumber))".trimmingCharacters(in: .whitespacesAndNewlines),
            sampleCode: code,
            location: dish.mediaName.isEmpty ? "İnkübatör" : dish.mediaName,
            amount: Double(dish.colonyCount ?? 1),
            initialAmount: Double(dish.colonyCount ?? 1),
            currentAmount: Double(dish.colonyCount ?? 1),
            unit: "koloni",
            storageEnvironment: dish.incubationTempC.map { "\(Int($0))°C \(dish.incubationCondition)" },
            type: "PETRI",
            passageNumber: dish.passageNumber,
            sourcePetriRef: ref
        )
        let targetProjectId = selectedProjectId
        Task {
            await viewModel.addSample(projectId: targetProjectId, sample: sample)
            statusBanner = "Örnek kaydedildi: \(code) (\(dish.code))"
        }
    }

    private func statusColor(_ status: String) -> Color {
        switch status {
        case PetriIncubationStatus.incubating: return colors.accent
        case PetriIncubationStatus.completed, PetriIncubationStatus.subcultured: return colors.ok
        case PetriIncubationStatus.contaminated: return colors.danger
        case PetriIncubationStatus.paused: return colors.warning
        default: return colors.secondary
        }
    }
}

// MARK: - Yeni Petri Kabı Sheet

private struct CreatePetriDishSheet: View {
    let nextIndex: Int
    let onSave: (PetriDish) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var code: String
    @State private var label = ""
    @State private var mediaName = "LB Agar"
    @State private var inoculationType = PetriInoculationType.streak
    @State private var tempText = "37"
    @State private var hoursText = "24"
    @State private var passageNumber = 1

    init(nextIndex: Int, onSave: @escaping (PetriDish) -> Void) {
        self.nextIndex = nextIndex
        self.onSave = onSave
        _code = State(initialValue: "P\(nextIndex)")
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Petri Kabı") {
                    TextField("Kod (örn. P1)", text: $code)
                    TextField("Etiket / Suş adı", text: $label)
                    TextField("Besiyeri (örn. LB Agar)", text: $mediaName)
                    Picker("Ekim Tipi", selection: $inoculationType) {
                        ForEach(PetriInoculationType.tumBasliklar(), id: \.0) { item in
                            Text(item.1).tag(item.0)
                        }
                    }
                    Stepper("Pasaj: P\(passageNumber)", value: $passageNumber, in: 1...99)
                }

                Section("İnkübasyon") {
                    HStack {
                        TextField("Sıcaklık (°C)", text: $tempText)
                            .keyboardType(.decimalPad)
                        TextField("Süre (saat)", text: $hoursText)
                            .keyboardType(.numberPad)
                    }
                }
            }
            .navigationTitle("Yeni Petri Kabı")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Oluştur") {
                        let dish = PetriDish(
                            code: code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "P\(nextIndex)" : code.trimmingCharacters(in: .whitespacesAndNewlines),
                            label: label.trimmingCharacters(in: .whitespacesAndNewlines),
                            inoculationType: inoculationType,
                            mediaName: mediaName.trimmingCharacters(in: .whitespacesAndNewlines),
                            incubationTempC: Double(tempText.replacingOccurrences(of: ",", with: ".")),
                            targetDurationHours: Int(hoursText) ?? 24,
                            passageNumber: passageNumber
                        )
                        onSave(dish)
                        dismiss()
                    }
                    .fontWeight(.semibold)
                }
            }
        }
    }
}
