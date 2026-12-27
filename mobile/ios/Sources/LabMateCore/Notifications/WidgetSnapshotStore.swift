import Foundation

// MARK: - Deep Link Şeması

/// LabMate iOS derin bağlantı (`labmate://...`) yönlendirici ve URL üretici/ayrıştırıcısı.
///
/// Desteklenen yollar:
/// - `labmate://home`
/// - `labmate://project/<id>`
/// - `labmate://todos`
/// - `labmate://timer`
/// - `labmate://calculator`
/// - `labmate://scanner`
/// - `labmate://oauth`
public enum LabMateDeepLink: Equatable, Hashable, Sendable {
    public static let scheme = "labmate"

    case home
    case project(id: String)
    case todos
    case timer
    case calculator
    case scanner
    case oauth

    /// Bu hedef için kanonik `labmate://...` URL'sini üretir.
    public var url: URL {
        switch self {
        case .home:
            return URL(string: "\(Self.scheme)://home")!
        case .project(let id):
            let encoded = id.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? id
            return URL(string: "\(Self.scheme)://project/\(encoded)")!
        case .todos:
            return URL(string: "\(Self.scheme)://todos")!
        case .timer:
            return URL(string: "\(Self.scheme)://timer")!
        case .calculator:
            return URL(string: "\(Self.scheme)://calculator")!
        case .scanner:
            return URL(string: "\(Self.scheme)://scanner")!
        case .oauth:
            return URL(string: "\(Self.scheme)://oauth")!
        }
    }

    /// Gelen `URL` değerini `LabMateDeepLink` olarak ayrıştırır.
    public static func parse(_ url: URL) -> LabMateDeepLink? {
        guard url.scheme?.lowercased() == scheme else { return nil }
        let host = url.host?.lowercased() ?? ""
        let pathComponents = url.pathComponents.filter { $0 != "/" }

        switch host {
        case "home", "":
            return .home
        case "project":
            guard let id = pathComponents.first, !id.isEmpty else { return nil }
            return .project(id: id)
        case "todos":
            return .todos
        case "timer":
            return .timer
        case "calculator":
            return .calculator
        case "scanner":
            return .scanner
        case "oauth":
            return .oauth
        default:
            return nil
        }
    }
}

// MARK: - Widget Snapshot Modelleri

public struct WidgetProjectSummary: Codable, Identifiable, Equatable, Hashable, Sendable {
    public let id: String
    public let name: String
    public let pendingTasks: Int
    public let activeExperiments: Int

    public init(id: String, name: String, pendingTasks: Int, activeExperiments: Int) {
        self.id = id
        self.name = name
        self.pendingTasks = pendingTasks
        self.activeExperiments = activeExperiments
    }
}

public struct WidgetTodoSummary: Codable, Identifiable, Equatable, Hashable, Sendable {
    public let id: String
    public let projectId: String
    public let task: String
    public let dueDate: String

    public init(id: String, projectId: String, task: String, dueDate: String) {
        self.id = id
        self.projectId = projectId
        self.task = task
        self.dueDate = dueDate
    }
}

public struct WidgetTimerSummary: Codable, Equatable, Hashable, Sendable {
    public let id: String
    public let label: String
    public let endDate: Date

    public init(id: String, label: String, endDate: Date) {
        self.id = id
        self.label = label
        self.endDate = endDate
    }
}

public struct WidgetSnapshot: Codable, Equatable, Sendable {
    public let updatedAt: Date
    public let totalProjects: Int
    public let activeExperimentCount: Int
    public let pendingTaskCount: Int
    public let recentProjects: [WidgetProjectSummary]
    public let upcomingTodos: [WidgetTodoSummary]
    public let activeTimer: WidgetTimerSummary?

    public init(
        updatedAt: Date = Date(),
        totalProjects: Int = 0,
        activeExperimentCount: Int = 0,
        pendingTaskCount: Int = 0,
        recentProjects: [WidgetProjectSummary] = [],
        upcomingTodos: [WidgetTodoSummary] = [],
        activeTimer: WidgetTimerSummary? = nil
    ) {
        self.updatedAt = updatedAt
        self.totalProjects = totalProjects
        self.activeExperimentCount = activeExperimentCount
        self.pendingTaskCount = pendingTaskCount
        self.recentProjects = recentProjects
        self.upcomingTodos = upcomingTodos
        self.activeTimer = activeTimer
    }

    public static func from(projects: [Project], activeTimer: WidgetTimerSummary? = nil) -> WidgetSnapshot {
        let activeExps = projects.reduce(0) { acc, proj in
            acc + proj.experiments.filter { $0.durum == .active }.count
        }
        let pendingTodos = projects.reduce(0) { acc, proj in
            acc + proj.todoList.filter { !$0.done }.count
        }
        let recent = projects.prefix(3).map { proj in
            WidgetProjectSummary(
                id: proj.id,
                name: proj.ad.isEmpty ? "İsimsiz Proje" : proj.ad,
                pendingTasks: proj.todoList.filter { !$0.done }.count,
                activeExperiments: proj.experiments.filter { $0.durum == .active }.count
            )
        }
        var upcoming: [WidgetTodoSummary] = []
        for proj in projects {
            for todo in proj.todoList where !todo.done {
                upcoming.append(WidgetTodoSummary(
                    id: todo.id,
                    projectId: proj.id,
                    task: todo.task,
                    dueDate: todo.dueDate ?? todo.date
                ))
            }
        }
        return WidgetSnapshot(
            updatedAt: Date(),
            totalProjects: projects.count,
            activeExperimentCount: activeExps,
            pendingTaskCount: pendingTodos,
            recentProjects: recent,
            upcomingTodos: Array(upcoming.prefix(3)),
            activeTimer: activeTimer
        )
    }
}

// MARK: - WidgetSnapshotStore

/// App Group (`group.com.labmate.app`) veya standart `UserDefaults` yedekli Widget önbellek deposu.
public struct WidgetSnapshotStore: Sendable {
    public static let appGroupIdentifier = "group.com.labmate.app"
    public static let storageKey = "labmate.widget.snapshot.v1"

    private let suiteName: String?

    public init(suiteName: String? = WidgetSnapshotStore.appGroupIdentifier) {
        self.suiteName = suiteName
    }

    private func resolveDefaults() -> UserDefaults {
        if let suiteName, let grouped = UserDefaults(suiteName: suiteName) {
            return grouped
        }
        return .standard
    }

    public func save(_ snapshot: WidgetSnapshot) throws {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        let data = try encoder.encode(snapshot)
        resolveDefaults().set(data, forKey: Self.storageKey)
    }

    public func load() -> WidgetSnapshot {
        guard let data = resolveDefaults().data(forKey: Self.storageKey) else {
            return WidgetSnapshot()
        }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return (try? decoder.decode(WidgetSnapshot.self, from: data)) ?? WidgetSnapshot()
    }

    public func clear() {
        resolveDefaults().removeObject(forKey: Self.storageKey)
    }
}
