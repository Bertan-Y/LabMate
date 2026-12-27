import SwiftUI
import WidgetKit

import LabMateCore

// MARK: - Ortak Timeline Entry & Provider

public struct LabMateWidgetEntry: TimelineEntry, Sendable {
    public let date: Date
    public let snapshot: WidgetSnapshot

    public init(date: Date = Date(), snapshot: WidgetSnapshot = WidgetSnapshot()) {
        self.date = date
        self.snapshot = snapshot
    }
}

public struct LabMateWidgetProvider: TimelineProvider {
    private let store: WidgetSnapshotStore

    public init(store: WidgetSnapshotStore = WidgetSnapshotStore()) {
        self.store = store
    }

    public func placeholder(in context: Context) -> LabMateWidgetEntry {
        LabMateWidgetEntry(
            date: Date(),
            snapshot: WidgetSnapshot(
                totalProjects: 3,
                activeExperimentCount: 2,
                pendingTaskCount: 5,
                recentProjects: [
                    WidgetProjectSummary(id: "p1", name: "Enzim Kinetiği", pendingTasks: 2, activeExperiments: 1),
                    WidgetProjectSummary(id: "p2", name: "Hücre Kültürü", pendingTasks: 3, activeExperiments: 1)
                ],
                upcomingTodos: [
                    WidgetTodoSummary(id: "t1", projectId: "p1", task: "Tampon çözelti hazırla", dueDate: "Bugün"),
                    WidgetTodoSummary(id: "t2", projectId: "p2", task: "OD600 ölçümü al", dueDate: "Yarın")
                ]
            )
        )
    }

    public func getSnapshot(in context: Context, completion: @escaping (LabMateWidgetEntry) -> Void) {
        let snap = store.load()
        completion(LabMateWidgetEntry(date: Date(), snapshot: snap))
    }

    public func getTimeline(in context: Context, completion: @escaping (Timeline<LabMateWidgetEntry>) -> Void) {
        let snap = store.load()
        let entry = LabMateWidgetEntry(date: Date(), snapshot: snap)
        let nextUpdate = Date().addingTimeInterval(15 * 60)
        completion(Timeline(entries: [entry], policy: .after(nextUpdate)))
    }
}

// MARK: - Ortak Tema Sabitleri

private enum WidgetTheme {
    static let bg = Color(red: 0.03, green: 0.05, blue: 0.08)
    static let card = Color(red: 0.06, green: 0.10, blue: 0.15)
    static let accent = Color(red: 0.00, green: 0.78, blue: 0.59)
    static let warning = Color(red: 0.96, green: 0.65, blue: 0.14)
    static let text = Color(red: 0.80, green: 0.89, blue: 0.97)
    static let text2 = Color(red: 0.42, green: 0.56, blue: 0.68)
}

// MARK: - 1. Bugün Widget'ı

public struct BugunWidgetView: View {
    public let entry: LabMateWidgetEntry

    public init(entry: LabMateWidgetEntry) {
        self.entry = entry
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Label("Bugün", systemImage: "flask.fill")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(WidgetTheme.accent)
                Spacer()
                Text(entry.date, format: .dateTime.day().month(.abbreviated))
                    .font(.caption2)
                    .foregroundStyle(WidgetTheme.text2)
            }

            Spacer(minLength: 0)

            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(entry.snapshot.activeExperimentCount)")
                        .font(.title2.weight(.bold).monospacedDigit())
                        .foregroundStyle(WidgetTheme.text)
                    Text("Aktif Deney")
                        .font(.caption2)
                        .foregroundStyle(WidgetTheme.text2)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text("\(entry.snapshot.pendingTaskCount)")
                        .font(.title2.weight(.bold).monospacedDigit())
                        .foregroundStyle(entry.snapshot.pendingTaskCount > 0 ? WidgetTheme.warning : WidgetTheme.accent)
                    Text("Bekleyen Görev")
                        .font(.caption2)
                        .foregroundStyle(WidgetTheme.text2)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .widgetURL(LabMateDeepLink.home.url)
        .containerBackground(for: .widget) {
            WidgetTheme.bg
        }
    }
}

public struct BugunWidget: Widget {
    public let kind: String = "BugunWidget"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: LabMateWidgetProvider()) { entry in
            BugunWidgetView(entry: entry)
        }
        .configurationDisplayName("Bugün Özeti")
        .description("Aktif deney ve bekleyen görev sayısını gösterir.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

// MARK: - 2. Projeler Widget'ı

public struct ProjelerWidgetView: View {
    public let entry: LabMateWidgetEntry

    public init(entry: LabMateWidgetEntry) {
        self.entry = entry
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Label("Projeler", systemImage: "folder.fill")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(WidgetTheme.accent)
                Spacer()
                Text("\(entry.snapshot.totalProjects) proje")
                    .font(.caption2)
                    .foregroundStyle(WidgetTheme.text2)
            }

            if entry.snapshot.recentProjects.isEmpty {
                Spacer()
                Text("Henüz proje yok")
                    .font(.caption)
                    .foregroundStyle(WidgetTheme.text2)
                Spacer()
            } else {
                ForEach(entry.snapshot.recentProjects.prefix(3)) { proj in
                    Link(destination: LabMateDeepLink.project(id: proj.id).url) {
                        HStack {
                            Text(proj.name)
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(WidgetTheme.text)
                                .lineLimit(1)
                            Spacer()
                            Text("\(proj.pendingTasks) görev")
                                .font(.caption2.monospacedDigit())
                                .foregroundStyle(WidgetTheme.text2)
                        }
                        .padding(.horizontal, 8)
                        .padding(.vertical, 5)
                        .background(WidgetTheme.card)
                        .clipShape(RoundedRectangle(cornerRadius: 8))
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .widgetURL(LabMateDeepLink.home.url)
        .containerBackground(for: .widget) {
            WidgetTheme.bg
        }
    }
}

public struct ProjelerWidget: Widget {
    public let kind: String = "ProjelerWidget"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: LabMateWidgetProvider()) { entry in
            ProjelerWidgetView(entry: entry)
        }
        .configurationDisplayName("Son Projeler")
        .description("Son 3 projeye tek dokunuşla erişin.")
        .supportedFamilies([.systemMedium])
    }
}

// MARK: - 3. Yapılacaklar Widget'ı

public struct YapilacaklarWidgetView: View {
    public let entry: LabMateWidgetEntry

    public init(entry: LabMateWidgetEntry) {
        self.entry = entry
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Label("Yapılacaklar", systemImage: "checklist")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(WidgetTheme.accent)
                Spacer()
                Text("\(entry.snapshot.pendingTaskCount)")
                    .font(.caption2.weight(.bold).monospacedDigit())
                    .foregroundStyle(WidgetTheme.warning)
            }

            if entry.snapshot.upcomingTodos.isEmpty {
                Spacer()
                Text("Bekleyen görev yok")
                    .font(.caption)
                    .foregroundStyle(WidgetTheme.text2)
                Spacer()
            } else {
                ForEach(entry.snapshot.upcomingTodos.prefix(3)) { todo in
                    HStack(spacing: 6) {
                        Image(systemName: "circle")
                            .font(.caption2)
                            .foregroundStyle(WidgetTheme.accent)
                        Text(todo.task)
                            .font(.caption)
                            .foregroundStyle(WidgetTheme.text)
                            .lineLimit(1)
                        Spacer()
                        if !todo.dueDate.isEmpty {
                            Text(todo.dueDate)
                                .font(.caption2)
                                .foregroundStyle(WidgetTheme.text2)
                        }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .widgetURL(LabMateDeepLink.todos.url)
        .containerBackground(for: .widget) {
            WidgetTheme.bg
        }
    }
}

public struct YapilacaklarWidget: Widget {
    public let kind: String = "YapilacaklarWidget"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: LabMateWidgetProvider()) { entry in
            YapilacaklarWidgetView(entry: entry)
        }
        .configurationDisplayName("Yaklaşan Görevler")
        .description("Bekleyen ilk 3 laboratuvar görevini listeler.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

// MARK: - 4. Aktif Zamanlayıcı Widget'ı

public struct AktifZamanlayiciWidgetView: View {
    public let entry: LabMateWidgetEntry

    public init(entry: LabMateWidgetEntry) {
        self.entry = entry
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label("Zamanlayıcı", systemImage: "timer")
                .font(.caption.weight(.bold))
                .foregroundStyle(WidgetTheme.accent)

            Spacer(minLength: 0)

            if let timer = entry.snapshot.activeTimer, timer.endDate > entry.date {
                Text(timer.label)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(WidgetTheme.text)
                    .lineLimit(1)

                Text(timer.endDate, style: .timer)
                    .font(.title2.weight(.bold).monospacedDigit())
                    .foregroundStyle(WidgetTheme.accent)
            } else {
                Text("Hızlı Başlat")
                    .font(.headline)
                    .foregroundStyle(WidgetTheme.text)
                Text("Zamanlayıcı açmak için dokunun")
                    .font(.caption2)
                    .foregroundStyle(WidgetTheme.text2)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .widgetURL(LabMateDeepLink.timer.url)
        .containerBackground(for: .widget) {
            WidgetTheme.bg
        }
    }
}

public struct AktifZamanlayiciWidget: Widget {
    public let kind: String = "AktifZamanlayiciWidget"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: LabMateWidgetProvider()) { entry in
            AktifZamanlayiciWidgetView(entry: entry)
        }
        .configurationDisplayName("Aktif Zamanlayıcı")
        .description("Aktif geri sayımı veya hızlı zamanlayıcı kısayolunu gösterir.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

// MARK: - 5. Hızlı Hesap & Tarama Widget'ı

public struct HizliHesapWidgetView: View {
    public let entry: LabMateWidgetEntry

    public init(entry: LabMateWidgetEntry) {
        self.entry = entry
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label("Hızlı Araçlar", systemImage: "wrench.and.screwdriver.fill")
                .font(.caption.weight(.bold))
                .foregroundStyle(WidgetTheme.accent)

            HStack(spacing: 8) {
                Link(destination: LabMateDeepLink.calculator.url) {
                    VStack(spacing: 4) {
                        Image(systemName: "function")
                            .font(.headline)
                            .foregroundStyle(WidgetTheme.accent)
                        Text("Hesapla")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(WidgetTheme.text)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(WidgetTheme.card)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }

                Link(destination: LabMateDeepLink.scanner.url) {
                    VStack(spacing: 4) {
                        Image(systemName: "qrcode.viewfinder")
                            .font(.headline)
                            .foregroundStyle(WidgetTheme.accent)
                        Text("QR Tara")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(WidgetTheme.text)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(WidgetTheme.card)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .containerBackground(for: .widget) {
            WidgetTheme.bg
        }
    }
}

public struct HizliHesapWidget: Widget {
    public let kind: String = "HizliHesapWidget"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: LabMateWidgetProvider()) { entry in
            HizliHesapWidgetView(entry: entry)
        }
        .configurationDisplayName("Hızlı Hesap & QR")
        .description("Molarite/dilüsyon hesaplayıcı ve QR/Barkod tarayıcı kısayolları.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

// MARK: - WidgetBundle (SPM kütüphane uyumluluğu için @main kullanılmaz)

public struct LabMateWidgetBundle: WidgetBundle {
    public init() {}

    public var body: some Widget {
        BugunWidget()
        ProjelerWidget()
        YapilacaklarWidget()
        AktifZamanlayiciWidget()
        HizliHesapWidget()
    }
}
