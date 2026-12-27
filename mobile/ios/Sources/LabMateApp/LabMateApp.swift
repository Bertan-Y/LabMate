import Combine
import SwiftUI
import UIKit
#if canImport(WidgetKit)
import WidgetKit
#endif

import LabMateCore
import LabMateUI

@main
struct LabMateApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var oauthRouter = OAuthCallbackRouter()
    @StateObject private var deepLinkRouter = DeepLinkRouter()
    @State private var isShowingSplash = true

    private let nativeCore = NativeCoreBridge.shared
    private let repository = LabMateRepository()
    private let widgetStore = WidgetSnapshotStore()

    init() {
        Self.configureAppearance()
    }

    var body: some Scene {
        WindowGroup {
            ZStack {
                LabMateRootView()
                    .environmentObject(oauthRouter)
                    .environmentObject(deepLinkRouter)

                if isShowingSplash {
                    SplashView()
                        .transition(.opacity.combined(with: .scale(scale: 1.04)))
                        .zIndex(1)
                }
            }
            .onOpenURL { url in
                handleIncomingURL(url)
            }
            .onChange(of: scenePhase) { _, phase in
                handleScenePhase(phase)
            }
            .task {
                _ = nativeCore.startSecurityMonitor()
                await refreshWidgetSnapshot()
                try? await Task.sleep(for: .milliseconds(900))
                withAnimation(.easeOut(duration: 0.35)) {
                    isShowingSplash = false
                }
            }
        }
    }

    // MARK: - URL & Deep Link Yönlendirme

    @MainActor
    private func handleIncomingURL(_ url: URL) {
        if oauthRouter.handle(url) {
            return
        }
        if let deepLink = LabMateDeepLink.parse(url) {
            deepLinkRouter.route(to: deepLink)
        }
    }

    // MARK: - Widget Snapshot Güncelleme

    private func refreshWidgetSnapshot() async {
        let projects = (try? await repository.loadProjects()) ?? []
        let snapshot = WidgetSnapshot.from(projects: projects)
        try? widgetStore.save(snapshot)
        #if canImport(WidgetKit)
        WidgetCenter.shared.reloadAllTimelines()
        #endif
    }

    @MainActor
    private static func configureAppearance() {
        UINavigationBar.appearance().prefersLargeTitles = true
        UINavigationBar.appearance().largeTitleTextAttributes = [
            .font: UIFont.systemFont(ofSize: 34, weight: .bold)
        ]
        UITabBar.appearance().backgroundColor = UIColor.systemBackground
    }

    private func handleScenePhase(_ phase: ScenePhase) {
        switch phase {
        case .active:
            _ = nativeCore.runSecurityChecks()
            _ = nativeCore.startSecurityMonitor()
            Task { await refreshWidgetSnapshot() }
        case .inactive:
            nativeCore.performAntiDebugging()
        case .background:
            nativeCore.stopSecurityMonitor()
            Task { await refreshWidgetSnapshot() }
        @unknown default:
            break
        }
    }
}

// MARK: - DeepLinkRouter

@MainActor
final class DeepLinkRouter: ObservableObject {
    @Published private(set) var pendingDeepLink: LabMateDeepLink?

    func route(to deepLink: LabMateDeepLink) {
        pendingDeepLink = deepLink
    }

    func consume() {
        pendingDeepLink = nil
    }
}

// MARK: - OAuthCallbackRouter

struct OAuthCallback: Sendable, Equatable {
    let code: String?
    let state: String?
    let error: String?
    let errorDescription: String?
    let receivedAt: Date

    var isSuccess: Bool {
        error == nil && code?.isEmpty == false
    }
}

@MainActor
final class OAuthCallbackRouter: ObservableObject {
    @Published private(set) var lastCallback: OAuthCallback?
    private(set) var lastHandledURL: URL?

    private let oauthScheme = "labmate"
    private let oauthHost = "oauth"

    @discardableResult
    func handle(_ url: URL) -> Bool {
        guard url.scheme?.lowercased() == oauthScheme else {
            return false
        }

        let host = url.host?.lowercased()
        let path = url.path.lowercased()
        guard host == oauthHost || path == "/oauth" || path.hasPrefix("/oauth/") else {
            return false
        }

        let components = URLComponents(url: url, resolvingAgainstBaseURL: false)
        var queryItems = components?.queryItems ?? []
        if queryItems.isEmpty, let fragment = components?.fragment {
            let fragmentURL = URLComponents(string: "labmate://oauth?\(fragment)")
            queryItems = fragmentURL?.queryItems ?? []
        }

        var values: [String: String] = [:]
        for item in queryItems where values[item.name] == nil {
            values[item.name] = item.value ?? ""
        }

        let callback = OAuthCallback(
            code: nonEmpty(values["code"]),
            state: nonEmpty(values["state"]),
            error: nonEmpty(values["error"]),
            errorDescription: nonEmpty(values["error_description"]),
            receivedAt: Date()
        )

        lastHandledURL = url
        lastCallback = callback
        return true
    }

    func clearPendingCallback() {
        lastHandledURL = nil
        lastCallback = nil
    }

    private func nonEmpty(_ value: String?) -> String? {
        guard let value, !value.isEmpty else { return nil }
        return value
    }
}

// MARK: - SplashView

private struct SplashView: View {
    @State private var logoScale: CGFloat = 0.88

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [
                    Color(red: 0.04, green: 0.36, blue: 0.42),
                    Color(red: 0.02, green: 0.16, blue: 0.22)
                ],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            .ignoresSafeArea()

            VStack(spacing: 18) {
                ZStack {
                    Circle()
                        .fill(.white.opacity(0.16))
                        .frame(width: 108, height: 108)
                    Image(systemName: "flask.fill")
                        .font(.system(size: 48, weight: .semibold))
                        .foregroundStyle(.white)
                        .accessibilityHidden(true)
                }
                .scaleEffect(logoScale)

                Text("LabMate")
                    .font(.system(size: 38, weight: .bold, design: .rounded))
                    .foregroundStyle(.white)

                Text("Laboratuvar Asistanı")
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.white.opacity(0.84))

                ProgressView()
                    .progressViewStyle(.circular)
                    .tint(.white)
                    .padding(.top, 10)
                    .accessibilityLabel("Yükleniyor")
            }
        }
        .onAppear {
            withAnimation(.spring(response: 0.6, dampingFraction: 0.7)) {
                logoScale = 1.0
            }
        }
        .accessibilityElement(children: .contain)
    }
}
