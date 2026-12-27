import Foundation
#if canImport(UserNotifications)
import UserNotifications
#endif

/// `UNUserNotificationCenter` tabanlı Swift 6 (`Sendable`) yerel bildirim yöneticisi.
///
/// Zamanlayıcı bitişleri ve görev hatırlatıcıları için bildirim izinlerini ister,
/// zamanlar ve iptal eder.
public struct LabMateNotificationManager: Sendable {
    public static let shared = LabMateNotificationManager()

    public static let timerPrefix = "labmate.timer."
    public static let todoPrefix = "labmate.todo."

    public init() {}

    /// Kullanıcıdan bildirim izni ister; izin verildiyse `true` döner.
    @discardableResult
    public func requestAuthorization() async -> Bool {
        #if canImport(UserNotifications)
        do {
            return try await UNUserNotificationCenter.current()
                .requestAuthorization(options: [.alert, .sound, .badge])
        } catch {
            return false
        }
        #else
        return false
        #endif
    }

    /// Belirtilen saniye sonra tetiklenecek laboratuvar zamanlayıcı bildirimi zamanlar.
    public func scheduleTimerNotification(
        id: String,
        label: String,
        afterSeconds seconds: Int
    ) async throws {
        guard seconds > 0 else { return }
        #if canImport(UserNotifications)
        let content = UNMutableNotificationContent()
        content.title = "LabMate Zamanlayıcı"
        content.body = "\(label) süresi doldu."
        content.sound = .default

        let trigger = UNTimeIntervalNotificationTrigger(
            timeInterval: TimeInterval(seconds),
            repeats: false
        )
        let request = UNNotificationRequest(
            identifier: Self.timerPrefix + id,
            content: content,
            trigger: trigger
        )
        try await UNUserNotificationCenter.current().add(request)
        #endif
    }

    /// Belirli bir tarih için görev hatırlatıcısı zamanlar.
    public func scheduleTodoReminder(
        todoId: String,
        taskTitle: String,
        fireDate: Date
    ) async throws {
        guard fireDate > Date() else { return }
        #if canImport(UserNotifications)
        let content = UNMutableNotificationContent()
        content.title = "LabMate Görev Hatırlatıcısı"
        content.body = taskTitle
        content.sound = .default

        let comps = Calendar.current.dateComponents(
            [.year, .month, .day, .hour, .minute],
            from: fireDate
        )
        let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
        let request = UNNotificationRequest(
            identifier: Self.todoPrefix + todoId,
            content: content,
            trigger: trigger
        )
        try await UNUserNotificationCenter.current().add(request)
        #endif
    }

    /// Belirtilen kimliğe sahip bekleyen bildirimi iptal eder.
    public func cancelNotification(identifier: String) {
        #if canImport(UserNotifications)
        UNUserNotificationCenter.current().removePendingNotificationRequests(
            withIdentifiers: [identifier]
        )
        #endif
    }

    /// Tüm bekleyen ve teslim edilmiş LabMate bildirimlerini temizler.
    public func cancelAll() {
        #if canImport(UserNotifications)
        let center = UNUserNotificationCenter.current()
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
        #endif
    }
}
