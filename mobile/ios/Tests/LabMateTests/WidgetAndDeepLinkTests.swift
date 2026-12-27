import XCTest
@testable import LabMateCore

final class WidgetAndDeepLinkTests: XCTestCase {

    // MARK: - LabMateDeepLink Parse & Build

    func testDeepLink_AllSchemesRoundTrip() {
        let cases: [LabMateDeepLink] = [
            .home,
            .project(id: "proj-42"),
            .todos,
            .timer,
            .calculator,
            .scanner,
            .oauth
        ]

        for expected in cases {
            let builtURL = expected.url
            XCTAssertEqual(builtURL.scheme, "labmate")
            let parsed = LabMateDeepLink.parse(builtURL)
            XCTAssertEqual(parsed, expected, "Failed round-trip for \(builtURL.absoluteString)")
        }
    }

    func testDeepLink_InvalidURLsReturnNil() {
        let invalidURLs = [
            URL(string: "https://example.com/home")!,
            URL(string: "labmate://unknown-route")!,
            URL(string: "labmate://project/")!
        ]
        for url in invalidURLs {
            XCTAssertNil(LabMateDeepLink.parse(url), "Expected nil for \(url.absoluteString)")
        }
    }

    // MARK: - WidgetSnapshotStore Round-Trip

    func testWidgetSnapshotStore_SaveLoadClearRoundTrip() throws {
        let suite = "com.labmate.tests.widget.\(UUID().uuidString)"
        let store = WidgetSnapshotStore(suiteName: suite)
        defer { store.clear() }

        let fixedDate = Date(timeIntervalSince1970: 1_750_000_000)
        let timerEnd = Date(timeIntervalSince1970: 1_750_000_300)

        let original = WidgetSnapshot(
            updatedAt: fixedDate,
            totalProjects: 2,
            activeExperimentCount: 1,
            pendingTaskCount: 3,
            recentProjects: [
                WidgetProjectSummary(id: "p1", name: "Enzim", pendingTasks: 2, activeExperiments: 1)
            ],
            upcomingTodos: [
                WidgetTodoSummary(id: "t1", projectId: "p1", task: "Tampon hazırla", dueDate: "28.12.2026")
            ],
            activeTimer: WidgetTimerSummary(id: "tm1", label: "İnkübasyon", endDate: timerEnd)
        )

        try store.save(original)
        let loaded = store.load()

        XCTAssertEqual(loaded.totalProjects, 2)
        XCTAssertEqual(loaded.activeExperimentCount, 1)
        XCTAssertEqual(loaded.pendingTaskCount, 3)
        XCTAssertEqual(loaded.recentProjects, original.recentProjects)
        XCTAssertEqual(loaded.upcomingTodos, original.upcomingTodos)
        XCTAssertEqual(loaded.activeTimer?.label, "İnkübasyon")

        store.clear()
        let empty = store.load()
        XCTAssertEqual(empty.totalProjects, 0)
        XCTAssertTrue(empty.recentProjects.isEmpty)
    }

    func testWidgetSnapshot_FromProjectsSummary() {
        let p1 = Project(
            id: "p1",
            ad: "Proje 1",
            todoList: [
                TodoItem(id: "t1", task: "Görev 1", done: false),
                TodoItem(id: "t2", task: "Görev 2", done: true)
            ],
            experiments: [
                Experiment(id: "e1", ad: "Deney 1", durum: .active),
                Experiment(id: "e2", ad: "Deney 2", durum: .finished)
            ]
        )

        let snapshot = WidgetSnapshot.from(projects: [p1])
        XCTAssertEqual(snapshot.totalProjects, 1)
        XCTAssertEqual(snapshot.activeExperimentCount, 1)
        XCTAssertEqual(snapshot.pendingTaskCount, 1)
        XCTAssertEqual(snapshot.recentProjects.first?.name, "Proje 1")
        XCTAssertEqual(snapshot.upcomingTodos.count, 1)
        XCTAssertEqual(snapshot.upcomingTodos.first?.task, "Görev 1")
    }
}
