import AudioToolbox
import SwiftUI
import UserNotifications
#if canImport(UIKit)
import UIKit
#endif

import LabMateCore

// MARK: - Model

public struct LabTimerItem: Identifiable, Hashable, Sendable {
    public let id: String
    public var label: String
    public let totalSeconds: Int
    public var remainingSeconds: Int
    public var isRunning: Bool

    public var isCompleted: Bool {
        remainingSeconds <= 0
    }

    public var progress: Double {
        guard totalSeconds > 0 else { return 0 }
        return Double(totalSeconds - remainingSeconds) / Double(totalSeconds)
    }

    public init(
        id: String = UUID().uuidString,
        label: String,
        totalSeconds: Int,
        remainingSeconds: Int? = nil,
        isRunning: Bool = false
    ) {
        self.id = id
        self.label = label
        self.totalSeconds = max(1, totalSeconds)
        self.remainingSeconds = remainingSeconds ?? max(1, totalSeconds)
        self.isRunning = isRunning
    }
}

// MARK: - TimerScreen

/// Çoklu laboratuvar zamanlayıcısı ekranı — Android `TimerScreen.kt` SwiftUI portu.
///
/// Hızlı ön ayarlar (1dk / 5dk / 15dk / 30dk / 1sa), özel zamanlayıcı ekleme,
/// `Task.sleep` canlı geri sayım, tamamlanınca ses/haptik ve `UNUserNotificationCenter`
/// yerel bildirim desteği sunar.
@MainActor
public struct TimerScreen: View {
    @Environment(\.labMateColors) private var colors

    @State private var timers: [LabTimerItem] = []
    @State private var showAddSheet = false
    @State private var notificationAuthorized = false

    private static let presets: [(title: String, seconds: Int)] = [
        ("1 dk", 60),
        ("5 dk", 300),
        ("15 dk", 900),
        ("30 dk", 1800),
        ("1 sa", 3600)
    ]

    public init() {}

    private var hasRunningTimer: Bool {
        timers.contains { $0.isRunning && !$0.isCompleted }
    }

    public var body: some View {
        List {
            presetsSection
            activeTimersSection
        }
        .scrollContentBackground(.hidden)
        .background(colors.background.ignoresSafeArea())
        .navigationTitle("Zamanlayıcılar")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showAddSheet = true
                } label: {
                    Image(systemName: "plus.circle.fill")
                        .font(.title3)
                        .foregroundStyle(colors.accent)
                }
                .accessibilityLabel("Yeni Zamanlayıcı Ekle")
            }
        }
        .sheet(isPresented: $showAddSheet) {
            AddCustomTimerSheet { label, totalSeconds in
                addTimer(label: label, seconds: totalSeconds, autoStart: true)
            }
        }
        .task {
            await requestNotificationPermissionIfNeeded()
        }
        .task(id: hasRunningTimer) {
            guard hasRunningTimer else { return }
            while !Task.isCancelled && hasRunningTimer {
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled else { break }
                tickRunningTimers()
            }
        }
    }

    // MARK: - Bölümler

    private var presetsSection: some View {
        Section("Hızlı Ön Ayarlar") {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(Self.presets, id: \.seconds) { preset in
                        Button {
                            addTimer(label: "\(preset.title) Zamanlayıcı", seconds: preset.seconds, autoStart: true)
                        } label: {
                            VStack(spacing: 4) {
                                Image(systemName: "timer")
                                    .font(.headline)
                                    .foregroundStyle(colors.accent)
                                Text(preset.title)
                                    .font(.caption.weight(.bold))
                                    .foregroundStyle(colors.text)
                            }
                            .frame(width: 72, height: 64)
                            .background(colors.background3)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                            .overlay(
                                RoundedRectangle(cornerRadius: 12)
                                    .stroke(colors.border, lineWidth: 1)
                            )
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.vertical, 4)
            }
            .listRowBackground(colors.background2)
        }
    }

    private var activeTimersSection: some View {
        Section("Aktif Zamanlayıcılar (\(timers.count))") {
            if timers.isEmpty {
                VStack(spacing: 10) {
                    Image(systemName: "timer")
                        .font(.system(size: 36))
                        .foregroundStyle(colors.text3)
                    Text("Aktif zamanlayıcı yok")
                        .font(.headline)
                        .foregroundStyle(colors.text)
                    Text("Yukarıdaki hızlı ön ayarlardan seçin veya yeni zamanlayıcı ekleyin.")
                        .font(.caption)
                        .foregroundStyle(colors.text2)
                        .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 36)
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            } else {
                ForEach(timers) { item in
                    timerCard(item)
                        .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                        .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                            Button(role: .destructive) {
                                deleteTimer(id: item.id)
                            } label: {
                                Label("Sil", systemImage: "trash")
                            }
                        }
                }
            }
        }
    }

    private func timerCard(_ item: LabTimerItem) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.label)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(colors.text)
                    Text(item.isCompleted ? "Süre Doldu!" : (item.isRunning ? "Çalışıyor" : "Duraklatıldı"))
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(item.isCompleted ? colors.ok : (item.isRunning ? colors.accent : colors.text2))
                }
                Spacer()
                Text(formattedDuration(item.remainingSeconds))
                    .font(.system(size: 26, weight: .bold, design: .monospaced))
                    .foregroundStyle(item.isCompleted ? colors.ok : colors.text)
            }

            ProgressView(value: item.progress)
                .tint(item.isCompleted ? colors.ok : colors.accent)

            HStack(spacing: 10) {
                Button {
                    toggleTimer(id: item.id)
                } label: {
                    Label(
                        item.isRunning ? "Duraklat" : "Başlat",
                        systemImage: item.isRunning ? "pause.fill" : "play.fill"
                    )
                    .font(.caption.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(item.isCompleted ? colors.background3 : colors.accent)
                    .foregroundStyle(item.isCompleted ? colors.text3 : colors.onPrimary)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }
                .buttonStyle(.plain)
                .disabled(item.isCompleted)

                Button {
                    resetTimer(id: item.id)
                } label: {
                    Label("Sıfırla", systemImage: "arrow.counterclockwise")
                        .font(.caption.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                        .background(colors.background3)
                        .foregroundStyle(colors.text)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(14)
        .background(colors.background2)
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(
            RoundedRectangle(cornerRadius: 14)
                .stroke(item.isCompleted ? colors.ok : (item.isRunning ? colors.accent : colors.border), lineWidth: 1)
        )
    }

    // MARK: - Zamanlayıcı İşlemleri

    private func addTimer(label: String, seconds: Int, autoStart: Bool) {
        let item = LabTimerItem(label: label, totalSeconds: seconds, isRunning: autoStart)
        timers.insert(item, at: 0)
        if autoStart {
            scheduleNotification(for: item)
        }
    }

    private func toggleTimer(id: String) {
        guard let idx = timers.firstIndex(where: { $0.id == id }) else { return }
        guard !timers[idx].isCompleted else { return }
        timers[idx].isRunning.toggle()
        if timers[idx].isRunning {
            scheduleNotification(for: timers[idx])
        } else {
            cancelNotification(id: id)
        }
    }

    private func resetTimer(id: String) {
        guard let idx = timers.firstIndex(where: { $0.id == id }) else { return }
        timers[idx].isRunning = false
        timers[idx].remainingSeconds = timers[idx].totalSeconds
        cancelNotification(id: id)
    }

    private func deleteTimer(id: String) {
        cancelNotification(id: id)
        timers.removeAll { $0.id == id }
    }

    private func tickRunningTimers() {
        var didCompleteAny = false
        for idx in timers.indices where timers[idx].isRunning && timers[idx].remainingSeconds > 0 {
            timers[idx].remainingSeconds -= 1
            if timers[idx].remainingSeconds == 0 {
                timers[idx].isRunning = false
                didCompleteAny = true
            }
        }
        if didCompleteAny {
            triggerCompletionFeedback()
        }
    }

    private func triggerCompletionFeedback() {
        AudioServicesPlaySystemSound(1005)
        #if canImport(UIKit)
        let generator = UINotificationFeedbackGenerator()
        generator.notificationOccurred(.success)
        #endif
    }

    // MARK: - Bildirimler

    private func requestNotificationPermissionIfNeeded() async {
        let center = UNUserNotificationCenter.current()
        let granted = (try? await center.requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        notificationAuthorized = granted
    }

    private func scheduleNotification(for item: LabTimerItem) {
        guard notificationAuthorized, item.remainingSeconds > 0 else { return }
        let content = UNMutableNotificationContent()
        content.title = "LabMate Zamanlayıcı"
        content.body = "\(item.label) süresi doldu."
        content.sound = .default

        let trigger = UNTimeIntervalNotificationTrigger(
            timeInterval: TimeInterval(item.remainingSeconds),
            repeats: false
        )
        let request = UNNotificationRequest(
            identifier: "labmate.timer.\(item.id)",
            content: content,
            trigger: trigger
        )
        UNUserNotificationCenter.current().add(request)
    }

    private func cancelNotification(id: String) {
        UNUserNotificationCenter.current().removePendingNotificationRequests(
            withIdentifiers: ["labmate.timer.\(id)"]
        )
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
}

// MARK: - Özel Zamanlayıcı Sheet

private struct AddCustomTimerSheet: View {
    let onSave: (String, Int) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var label = ""
    @State private var hoursText = "0"
    @State private var minutesText = "10"
    @State private var secondsText = "0"

    private var totalSeconds: Int {
        let h = Int(hoursText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0
        let m = Int(minutesText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0
        let s = Int(secondsText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0
        return max(0, h * 3600 + m * 60 + s)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Zamanlayıcı") {
                    TextField("Etiket (örn. Santrifüj / İnkübasyon)", text: $label)
                    HStack {
                        TextField("Saat", text: $hoursText)
                            .keyboardType(.numberPad)
                        TextField("Dakika", text: $minutesText)
                            .keyboardType(.numberPad)
                        TextField("Saniye", text: $secondsText)
                            .keyboardType(.numberPad)
                    }
                }
            }
            .navigationTitle("Yeni Zamanlayıcı")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Vazgeç") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Başlat") {
                        let name = label.trimmingCharacters(in: .whitespacesAndNewlines)
                        onSave(name.isEmpty ? "Lab Zamanlayıcı" : name, totalSeconds)
                        dismiss()
                    }
                    .disabled(totalSeconds <= 0)
                    .fontWeight(.semibold)
                }
            }
        }
    }
}
