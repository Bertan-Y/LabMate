import AVFoundation
import SwiftUI
#if canImport(Speech)
import Speech
#endif

import LabMateCore

// MARK: - Konuşma Geçmişi Öğesi

private struct AssistantMessage: Identifiable, Equatable {
    let id = UUID().uuidString
    let isUser: Bool
    let text: String
    let timestamp: String = LabDefteriTarih.simdiDakika()
}

// MARK: - VoiceAssistantScreen

/// Elleri serbest sesli laboratuvar asistanı — `Speech` (`SFSpeechRecognizer` `tr-TR` / `en-US`),
/// `AVSpeechSynthesizer` (TTS), metin komut yedek alanı, `VoiceCommandParser`, `LabMathEngine`
/// ve `LabMateViewModel` entegrasyonu.
@MainActor
public struct VoiceAssistantScreen: View {
    @Bindable private var viewModel: LabMateViewModel
    @Environment(\.labMateColors) private var colors

    @State private var languageCode = "tr-TR"
    @State private var isListening = false
    @State private var liveTranscript = ""
    @State private var manualCommandText = ""
    @State private var messages: [AssistantMessage] = [
        AssistantMessage(
            isUser: false,
            text: "Merhaba! Örnek komutlar: \"5 dakika zamanlayıcı başlat\", \"not ekle: pH 7.4 ölçüldü\", \"son notu oku\", \"seyrelt 10 M 0.5 M 100 mL\"."
        )
    ]
    @State private var selectedProjectId = ""
    @State private var currentProcedureStepIndex = 0
    @State private var activeTimerRemaining: Int = 0
    @State private var isTimerRunning = false
    @State private var speechError: String?

    @State private var synthesizer = AVSpeechSynthesizer()
    #if canImport(Speech)
    @State private var audioEngine = AVAudioEngine()
    @State private var recognitionTask: SFSpeechRecognitionTask?
    @State private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    #endif

    private static let quickExamples = [
        "5 dakika zamanlayıcı başlat",
        "not ekle: Örnek santrifüj edildi",
        "son notu oku",
        "sonraki adım",
        "seyrelt 10 M 0.5 M 100 mL",
        "molarite 1 M 500 mL 58.44"
    ]

    public init(viewModel: LabMateViewModel) {
        self._viewModel = Bindable(wrappedValue: viewModel)
    }

    private var selectedProject: Project? {
        viewModel.projects.first { $0.id == selectedProjectId } ?? viewModel.projects.first
    }

    public var body: some View {
        VStack(spacing: 0) {
            topConfigBar

            if isTimerRunning && activeTimerRemaining > 0 {
                activeVoiceTimerBanner
            }

            if let err = speechError, !err.isEmpty {
                HStack {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundStyle(colors.warning)
                    Text(err)
                        .font(.caption2)
                        .foregroundStyle(colors.text)
                    Spacer()
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 6)
                .background(colors.warning.opacity(0.14))
            }

            // Sohbet / Komut geçmişi
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 10) {
                    ForEach(messages) { msg in
                        HStack {
                            if msg.isUser { Spacer(minLength: 40) }
                            VStack(alignment: .leading, spacing: 4) {
                                Text(msg.text)
                                    .font(.subheadline)
                                    .foregroundStyle(msg.isUser ? colors.onPrimary : colors.text)
                                Text(msg.timestamp)
                                    .font(.caption2)
                                    .foregroundStyle(msg.isUser ? colors.onPrimary.opacity(0.75) : colors.text3)
                            }
                            .padding(12)
                            .background(msg.isUser ? colors.accent : colors.background2)
                            .clipShape(RoundedRectangle(cornerRadius: 14))
                            if !msg.isUser { Spacer(minLength: 40) }
                        }
                    }
                }
                .padding(14)
            }

            Divider().overlay(colors.border)
            quickExamplesBar
            inputControlsBar
        }
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("Sesli Asistan")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if selectedProjectId.isEmpty, let first = viewModel.projects.first {
                selectedProjectId = first.id
            }
        }
        .onDisappear {
            stopListening()
            synthesizer.stopSpeaking(at: .immediate)
        }
        .task(id: isTimerRunning) {
            guard isTimerRunning else { return }
            while isTimerRunning && activeTimerRemaining > 0 && !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled, isTimerRunning else { break }
                activeTimerRemaining -= 1
                if activeTimerRemaining == 0 {
                    isTimerRunning = false
                    let doneMsg = "Sesli zamanlayıcı süresi doldu!"
                    messages.append(AssistantMessage(isUser: false, text: doneMsg))
                    speak(doneMsg)
                }
            }
        }
    }

    // MARK: - Üst Çubuk & Zamanlayıcı

    private var topConfigBar: some View {
        HStack(spacing: 10) {
            Picker("Dil", selection: $languageCode) {
                Text("Türkçe").tag("tr-TR")
                Text("English").tag("en-US")
            }
            .pickerStyle(.segmented)
            .frame(width: 160)

            if !viewModel.projects.isEmpty {
                Picker("Proje", selection: $selectedProjectId) {
                    ForEach(viewModel.projects) { proj in
                        Text(proj.ad.isEmpty ? proj.id : proj.ad).tag(proj.id)
                    }
                }
                .pickerStyle(.menu)
            }
            Spacer()
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(colors.background2)
    }

    private var activeVoiceTimerBanner: some View {
        HStack {
            Image(systemName: "timer")
                .foregroundStyle(colors.accent)
            Text("Aktif Zamanlayıcı: \(formatSeconds(activeTimerRemaining))")
                .font(.caption.weight(.bold).monospacedDigit())
                .foregroundStyle(colors.text)
            Spacer()
            Button("Durdur") {
                isTimerRunning = false
                activeTimerRemaining = 0
            }
            .font(.caption2.weight(.bold))
            .foregroundStyle(colors.danger)
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(colors.accentDim)
    }

    private var quickExamplesBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(Self.quickExamples, id: \.self) { sample in
                    Button {
                        processCommandText(sample)
                    } label: {
                        Text(sample)
                            .font(.caption2.weight(.medium))
                            .foregroundStyle(colors.accent)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(colors.accentDim)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
        }
        .background(colors.background2)
    }

    private var inputControlsBar: some View {
        VStack(spacing: 8) {
            if isListening && !liveTranscript.isEmpty {
                Text(liveTranscript)
                    .font(.caption)
                    .foregroundStyle(colors.accent)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 12)
            }

            HStack(spacing: 10) {
                Button {
                    if isListening {
                        stopListeningAndCommit()
                    } else {
                        startListening()
                    }
                } label: {
                    Image(systemName: isListening ? "mic.slash.fill" : "mic.fill")
                        .font(.title3)
                        .foregroundStyle(colors.onPrimary)
                        .frame(width: 42, height: 42)
                        .background(isListening ? colors.danger : colors.accent)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(isListening ? "Dinlemeyi Durdur" : "Sesli Komut Başlat")

                TextField("Komut yazın veya mikrofonu kullanın...", text: $manualCommandText)
                    .textFieldStyle(.roundedBorder)
                    .onSubmit {
                        submitManualCommand()
                    }

                Button {
                    submitManualCommand()
                } label: {
                    Image(systemName: "paperplane.fill")
                        .foregroundStyle(colors.accent)
                }
                .buttonStyle(.plain)
                .disabled(manualCommandText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .padding(.horizontal, 12)
            .padding(.bottom, 10)
        }
        .padding(.top, 6)
        .background(colors.background2)
    }

    // MARK: - Komut İşleme

    private func submitManualCommand() {
        let text = manualCommandText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        manualCommandText = ""
        processCommandText(text)
    }

    private func processCommandText(_ raw: String) {
        messages.append(AssistantMessage(isUser: true, text: raw))
        let command = VoiceCommandParser.parse(raw)

        switch command {
        case .startTimer(let seconds, _):
            activeTimerRemaining = seconds
            isTimerRunning = true
            let reply = "\(formatSeconds(seconds)) zamanlayıcı başlatıldı."
            respond(reply)

        case .addNote(let text):
            guard let project = selectedProject else {
                respond("Not eklemek için önce bir proje oluşturmalısınız.")
                return
            }
            let entry = NotebookEntry(note: text)
            Task {
                await viewModel.addNotebookEntry(projectId: project.id, entry: entry)
            }
            respond("\"\(project.ad)\" lab defterine not eklendi: \(text)")

        case .nextStep:
            let steps = selectedProject?.procedures.first?.protocolSteps ?? []
            guard !steps.isEmpty else {
                respond("Seçili projede yürütülecek prosedür adımı bulunamadı.")
                return
            }
            currentProcedureStepIndex = min(currentProcedureStepIndex + 1, steps.count - 1)
            let step = steps[currentProcedureStepIndex]
            respond("Adım \(currentProcedureStepIndex + 1): \(step.description.isEmpty ? step.action : step.description)")

        case .previousStep:
            let steps = selectedProject?.procedures.first?.protocolSteps ?? []
            guard !steps.isEmpty else {
                respond("Seçili projede yürütülecek prosedür adımı bulunamadı.")
                return
            }
            currentProcedureStepIndex = max(0, currentProcedureStepIndex - 1)
            let step = steps[currentProcedureStepIndex]
            respond("Adım \(currentProcedureStepIndex + 1): \(step.description.isEmpty ? step.action : step.description)")

        case .repeatStep:
            let steps = selectedProject?.procedures.first?.protocolSteps ?? []
            guard !steps.isEmpty else {
                respond("Tekrarlanacak aktif prosedür adımı yok.")
                return
            }
            let safeIdx = min(currentProcedureStepIndex, steps.count - 1)
            let step = steps[safeIdx]
            respond("Adım \(safeIdx + 1): \(step.description.isEmpty ? step.action : step.description)")

        case .readNotebook:
            if let lastNote = selectedProject?.labNotebook.last {
                respond("Son not (\(lastNote.timestamp)): \(lastNote.note)")
            } else {
                respond("Seçili projede henüz lab defteri notu yok.")
            }

        case .calculateMolarity(let m, let vMl, let mw):
            do {
                let res = try LabMathEngine.calculateMolarityMass(molarityM: m, volumeMl: vMl, molecularWeight: mw)
                respond(res.explanation)
            } catch {
                respond("Molarite hesaplanamadı: geçersiz parametre.")
            }

        case .calculateDilution(let c1, let c2, let v2):
            do {
                let res = try LabMathEngine.calculateDilution(c1: c1, v1: nil, c2: c2, v2: v2)
                respond(res.explanation)
            } catch {
                respond("Dilüsyon hesaplanamadı: geçersiz parametre.")
            }

        case .unknown:
            respond("Komut anlaşılamadı. Örnek: \"5 dakika zamanlayıcı başlat\" veya \"not ekle: ...\"")
        }
    }

    private func respond(_ text: String) {
        messages.append(AssistantMessage(isUser: false, text: text))
        speak(text)
    }

    private func speak(_ text: String) {
        let utterance = AVSpeechUtterance(string: text)
        utterance.voice = AVSpeechSynthesisVoice(language: languageCode)
        utterance.rate = AVSpeechUtteranceDefaultSpeechRate
        synthesizer.stopSpeaking(at: .immediate)
        synthesizer.speak(utterance)
    }

    // MARK: - Speech Recognition

    private func startListening() {
        #if canImport(Speech)
        speechError = nil
        SFSpeechRecognizer.requestAuthorization { status in
            Task { @MainActor in
                guard status == .authorized else {
                    self.speechError = "Konuşma tanıma izni verilmedi. Metin alanını kullanabilirsiniz."
                    return
                }
                self.beginAudioRecognition()
            }
        }
        #else
        speechError = "Bu platformda konuşma tanıma desteklenmiyor."
        #endif
    }

    #if canImport(Speech)
    private func beginAudioRecognition() {
        stopListening()
        guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: languageCode)), recognizer.isAvailable else {
            speechError = "Konuşma tanıyıcı şu anda kullanılamıyor."
            return
        }

        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        recognitionRequest = request

        let inputNode = audioEngine.inputNode
        let format = inputNode.outputFormat(forBus: 0)
        inputNode.removeTap(onBus: 0)
        inputNode.installTap(onBus: 0, bufferSize: 1024, format: format) { buffer, _ in
            request.append(buffer)
        }

        do {
            audioEngine.prepare()
            try audioEngine.start()
            isListening = true
            liveTranscript = ""
        } catch {
            speechError = "Mikrofon başlatılamadı."
            stopListening()
            return
        }

        recognitionTask = recognizer.recognitionTask(with: request) { result, error in
            Task { @MainActor in
                if let result {
                    self.liveTranscript = result.bestTranscription.formattedString
                }
                if error != nil || (result?.isFinal == true) {
                    self.stopListeningAndCommit()
                }
            }
        }
    }
    #endif

    private func stopListening() {
        #if canImport(Speech)
        if audioEngine.isRunning {
            audioEngine.stop()
            audioEngine.inputNode.removeTap(onBus: 0)
        }
        recognitionRequest?.endAudio()
        recognitionRequest = nil
        recognitionTask?.cancel()
        recognitionTask = nil
        #endif
        isListening = false
    }

    private func stopListeningAndCommit() {
        let captured = liveTranscript.trimmingCharacters(in: .whitespacesAndNewlines)
        stopListening()
        liveTranscript = ""
        if !captured.isEmpty {
            processCommandText(captured)
        }
    }

    private func formatSeconds(_ total: Int) -> String {
        let m = total / 60
        let s = total % 60
        return String(format: "%02d:%02d", m, s)
    }
}
