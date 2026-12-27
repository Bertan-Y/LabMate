import SwiftUI
import WidgetKit

import LabMateCore

public struct LabMateWidgetEntry: TimelineEntry, Sendable {
    public let date: Date
    public let title: String

    public init(date: Date = Date(), title: String = "LabMate") {
        self.date = date
        self.title = title
    }
}

public struct LabMateWidgetProvider: TimelineProvider {
    public init() {}

    public func placeholder(in context: Context) -> LabMateWidgetEntry {
        LabMateWidgetEntry()
    }

    public func getSnapshot(in context: Context, completion: @escaping (LabMateWidgetEntry) -> Void) {
        completion(LabMateWidgetEntry())
    }

    public func getTimeline(in context: Context, completion: @escaping (Timeline<LabMateWidgetEntry>) -> Void) {
        let entry = LabMateWidgetEntry()
        let nextUpdate = Date().addingTimeInterval(30 * 60)
        completion(Timeline(entries: [entry], policy: .after(nextUpdate)))
    }
}

public struct LabMateWidgetEntryView: View {
    public var entry: LabMateWidgetEntry

    public init(entry: LabMateWidgetEntry) {
        self.entry = entry
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Image(systemName: "flask.fill")
                .font(.title2)
                .foregroundStyle(.teal)
            Text(entry.title)
                .font(.headline)
            Text(entry.date, style: .time)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .containerBackground(for: .widget) {
            Color(.systemBackground)
        }
    }
}

public struct LabMateWidget: Widget {
    public let kind: String = "LabMateWidget"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: LabMateWidgetProvider()) { entry in
            LabMateWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("LabMate")
        .description("LabMate laboratuvar özeti.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

#if !SWIFT_PACKAGE
@main
#endif
public struct LabMateWidgetsBundle: WidgetBundle {
    public init() {}

    public var body: some Widget {
        LabMateWidget()
    }
}
