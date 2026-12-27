import Foundation
import CryptoKit
import Security

public protocol DriveTokenProviding: Sendable {
    func bearerToken() async -> String?
    func refreshAccessToken() async -> Bool
}

public enum DriveAuthError: LocalizedError, Sendable, Equatable {
    case notConfigured
    case notOurRedirect
    case googleAuthorization(code: String, message: String)
    case stateMismatch
    case missingCode
    case missingVerifier
    case tokenExchangeFailed(message: String)
    case noRefreshToken
    case refreshFailed(message: String)
    case emptyTokenResponse(httpCode: Int)
    case tokenEndpointFailed(httpCode: Int, message: String)
    case networkFailure(message: String)

    public var errorDescription: String? {
        switch self {
        case .notConfigured:
            return DriveAuthManager.CONFIG_ERROR
        case .notOurRedirect:
            return "Bu adres LabMate Drive geri çağrısı değil."
        case .googleAuthorization(_, let message):
            return message
        case .stateMismatch:
            return "Güvenlik doğrulaması (state) uyuşmadı; lütfen yeniden deneyin."
        case .missingCode:
            return "Google'dan yetki kodu gelmedi; lütfen yeniden deneyin."
        case .missingVerifier:
            return "Doğrulama kodu (code_verifier) bulunamadı; oturum açmayı yeniden başlatın."
        case .tokenExchangeFailed(let message):
            return message
        case .noRefreshToken:
            return "Drive oturumu bulunamadı; lütfen Drive'ı yeniden bağlayın."
        case .refreshFailed(let message):
            return message
        case .emptyTokenResponse(let httpCode):
            return "Drive token yanıtı boş (HTTP \(httpCode))."
        case .tokenEndpointFailed(_, let message):
            return message
        case .networkFailure(let message):
            return message
        }
    }

    public var userMessage: String {
        errorDescription ?? "Drive ile bağlantı kurulamadı; lütfen tekrar deneyin."
    }
}

public enum DriveRedirectFailure: String, Sendable, Equatable {
    case notOurRedirect = "NOT_OUR_REDIRECT"
    case googleError = "GOOGLE_ERROR"
    case stateMismatch = "STATE_MISMATCH"
    case missingCode = "MISSING_CODE"
    case missingVerifier = "MISSING_VERIFIER"
    case tokenExchangeFailed = "TOKEN_EXCHANGE_FAILED"
}

public enum DriveRedirectResult: Sendable, Equatable {
    case success
    case failure(reason: DriveRedirectFailure, message: String)

    public var ok: Bool {
        switch self {
        case .success:
            return true
        case .failure:
            return false
        }
    }

    public var message: String? {
        switch self {
        case .success:
            return nil
        case .failure(_, let message):
            return message
        }
    }

    public var failureReason: DriveRedirectFailure? {
        switch self {
        case .success:
            return nil
        case .failure(let reason, _):
            return reason
        }
    }
}

public struct DriveTokenPair: Sendable, Equatable {
    public let accessToken: String
    public let refreshToken: String?
    public let expiresAt: Int64
    public let scope: String?

    public init(
        accessToken: String,
        refreshToken: String? = nil,
        expiresAt: Int64,
        scope: String? = nil
    ) {
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.expiresAt = expiresAt
        self.scope = scope
    }
}

public struct DriveOAuthConfig: Sendable, Equatable {
    public static let driveScope = "https://www.googleapis.com/auth/drive"
    public static let defaultRedirectURI = "labmate://oauth"

    public let clientId: String
    public let redirectURI: String
    public let scope: String

    public init(
        clientId: String,
        redirectURI: String? = nil,
        scope: String = DriveOAuthConfig.driveScope
    ) {
        self.clientId = clientId
        self.redirectURI = redirectURI ?? DriveOAuthConfig.redirectURIForClientId(clientId)
        self.scope = scope
    }

    public var scopes: String {
        scope
    }

    public var isConfigured: Bool {
        !clientId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    public var redirectScheme: String {
        lmRedirectScheme(redirectURI)
    }

    public var redirectHost: String {
        lmRedirectHost(redirectURI)
    }

    public var redirectPath: String {
        lmRedirectPath(redirectURI)
    }

    public static func redirectURIForClientId(_ clientId: String) -> String {
        let trimmed = clientId.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            return defaultRedirectURI
        }
        let marker = ".apps.googleusercontent.com"
        guard let range = clientId.range(of: marker) else {
            return defaultRedirectURI
        }
        let prefix = String(clientId[..<range.lowerBound])
        if prefix.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return defaultRedirectURI
        }
        return "com.googleusercontent.apps.\(prefix):/oauth2redirect"
    }
}

public actor DriveAuthManager: DriveTokenProviding {

    public static let SCOPES = "https://www.googleapis.com/auth/drive"
    public static let AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    public static let TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    public static let REVOKE_ENDPOINT = "https://oauth2.googleapis.com/revoke"
    public static let CONFIG_ERROR = "Drive kimlik bilgisi yapılandırılmamış (labmate.oauth.clientId)"

    private static let KEY_ACCESS_TOKEN = "access_token"
    private static let KEY_REFRESH_TOKEN = "refresh_token"
    private static let KEY_EXPIRES_AT = "expires_at"
    private static let KEY_SCOPE = "scope"
    private static let KEY_CODE_VERIFIER = "code_verifier"
    private static let KEY_STATE = "state"
    private static let KEY_EMAIL = "email"
    private static let EXPIRY_SKEW_MS: Int64 = 60_000
    private static let REFRESH_FAILED = "Oturum yenilenemedi, tekrar bağlanın."
    private static let NO_REFRESH_TOKEN = "Drive oturumu bulunamadı; lütfen Drive'ı yeniden bağlayın."
    private static let TOKEN_FALLBACK = "Drive ile bağlantı kurulamadı; lütfen tekrar deneyin."
    private static let TOKEN_HTTP_DETAIL = "geçersiz yanıt"

    public let config: DriveOAuthConfig
    private let session: URLSession
    private let keychain: KeychainStore
    private var memoryStore: [String: String] = [:]
    private var refreshTask: Task<Bool, Never>?
    public private(set) var authError: String?
    public private(set) var lastAuthError: DriveAuthError?

    public init(
        config: DriveOAuthConfig,
        session: URLSession = .shared,
        keychain: KeychainStore = KeychainStore()
    ) {
        self.config = config
        self.session = session
        self.keychain = keychain
    }

    public init(
        clientId: String,
        redirectURI: String? = nil,
        scope: String = DriveOAuthConfig.driveScope,
        session: URLSession = .shared,
        keychain: KeychainStore = KeychainStore()
    ) {
        self.config = DriveOAuthConfig(clientId: clientId, redirectURI: redirectURI, scope: scope)
        self.session = session
        self.keychain = keychain
    }

    private enum TokenOutcome {
        case success(DriveTokenPair)
        case failure(DriveAuthError)
    }

    public var redirectURI: String {
        config.redirectURI
    }

    public var redirectScheme: String {
        config.redirectScheme
    }

    public var redirectPath: String {
        config.redirectPath
    }

    public static func redirectURIForClientId(_ clientId: String) -> String {
        DriveOAuthConfig.redirectURIForClientId(clientId)
    }

    public static func codeChallengeS256(_ verifier: String) -> String {
        let digest = SHA256.hash(data: Data(verifier.utf8))
        return lmBase64URL(Data(digest))
    }

    public func isConfigured() -> Bool {
        config.isConfigured
    }

    public func publishAuthError(_ message: String) {
        authError = message
        lastAuthError = nil
    }

    private func publish(_ error: DriveAuthError) {
        lastAuthError = error
        authError = error.userMessage
    }

    public func clearAuthError() {
        authError = nil
        lastAuthError = nil
    }

    public func currentAuthError() -> String? {
        authError
    }

    public func buildAuthURL(loginHint: String? = nil) -> String? {
        guard config.isConfigured else {
            publish(.notConfigured)
            return nil
        }
        let verifier = generateCodeVerifier()
        let state = generateState()
        let pendingEntries: [String: String?] = [
            Self.KEY_CODE_VERIFIER: verifier,
            Self.KEY_STATE: state,
        ]
        writeAll(pendingEntries)

        let trimmedHint = loginHint?.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
        let hint = (trimmedHint?.isEmpty == false) ? trimmedHint : nil
        if let hint {
            let hintEntries: [String: String?] = [Self.KEY_EMAIL: hint]
            writeAll(hintEntries)
        }

        var params: [(String, String)] = [
            ("client_id", config.clientId),
            ("redirect_uri", config.redirectURI),
            ("response_type", "code"),
            ("scope", config.scope),
            ("access_type", "offline"),
            ("prompt", "consent"),
            ("include_granted_scopes", "true"),
            ("code_challenge", Self.codeChallengeS256(verifier)),
            ("code_challenge_method", "S256"),
            ("state", state),
        ]
        if let hint {
            params.append(("login_hint", hint))
        }
        let query = params
            .map { "\(lmPercentEncode($0.0))=\(lmPercentEncode($0.1))" }
            .joined(separator: "&")
        return "\(Self.AUTH_ENDPOINT)?\(query)"
    }

    public func signInURL(loginHint: String? = nil) -> URL? {
        guard let value = buildAuthURL(loginHint: loginHint) else {
            return nil
        }
        return URL(string: value)
    }

    public func isOurRedirect(_ url: URL, redirectURI: String? = nil) -> Bool {
        let target = redirectURI ?? config.redirectURI
        let expectedScheme = lmRedirectScheme(target).lowercased()
        let actualScheme = (url.scheme ?? "").lowercased()
        if actualScheme != expectedScheme {
            return false
        }
        let expectedHost = lmRedirectHost(target).lowercased()
        let actualHost = (url.host ?? "").lowercased()
        if !expectedHost.isEmpty {
            if actualHost != expectedHost {
                return false
            }
        } else if !actualHost.isEmpty {
            return false
        }
        let expectedPath = lmRedirectPath(target)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let actualPath = url.path
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        return actualPath == expectedPath
    }

    public func handleRedirect(_ url: URL) async -> Bool {
        let result = await handleRedirectDetailed(url)
        return result.ok
    }

    public func handleRedirectDetailed(_ url: URL) async -> DriveRedirectResult {
        if !isOurRedirect(url) {
            return .failure(
                reason: .notOurRedirect,
                message: "Bu adres LabMate Drive geri çağrısı değil."
            )
        }

        let googleError = lmQueryValue(url, "error")
        if let googleError, !googleError.isEmpty {
            if let expectedState = readValue(Self.KEY_STATE),
               !expectedState.isEmpty,
               lmQueryValue(url, "state") == expectedState {
                clearPending()
            }
            let message = turkishTokenError(googleError)
                ?? "Drive yetkilendirme hatası: \(safeErrorCode(googleError))"
            publish(.googleAuthorization(code: googleError, message: message))
            return .failure(reason: .googleError, message: message)
        }

        let expectedState = readValue(Self.KEY_STATE)
        let state = lmQueryValue(url, "state")
        let code = lmQueryValue(url, "code")
        let verifier = readValue(Self.KEY_CODE_VERIFIER)
        clearPending()

        guard let expectedState, !expectedState.isEmpty, state == expectedState else {
            let message = "Güvenlik doğrulaması (state) uyuşmadı; lütfen yeniden deneyin."
            publish(.stateMismatch)
            return .failure(reason: .stateMismatch, message: message)
        }

        guard let code, !code.isEmpty else {
            let message = "Google'dan yetki kodu gelmedi; lütfen yeniden deneyin."
            publish(.missingCode)
            return .failure(reason: .missingCode, message: message)
        }

        guard let verifier, !verifier.isEmpty else {
            let message = "Doğrulama kodu (code_verifier) bulunamadı; oturum açmayı yeniden başlatın."
            publish(.missingVerifier)
            return .failure(reason: .missingVerifier, message: message)
        }

        let tokens = await exchangeCode(code, codeVerifier: verifier)
        if tokens == nil {
            let message = authError ?? Self.TOKEN_FALLBACK
            if authError == nil {
                publish(.tokenExchangeFailed(message: message))
            }
            return .failure(reason: .tokenExchangeFailed, message: message)
        }

        clearAuthError()
        return .success
    }

    public func exchangeCode(_ code: String, codeVerifier: String) async -> DriveTokenPair? {
        guard config.isConfigured else {
            publish(.notConfigured)
            return nil
        }
        let form: [(String, String)] = [
            ("grant_type", "authorization_code"),
            ("code", code),
            ("redirect_uri", config.redirectURI),
            ("client_id", config.clientId),
            ("code_verifier", codeVerifier),
        ]
        guard let request = makeFormRequest(
            endpoint: Self.TOKEN_ENDPOINT,
            fields: form,
            timeout: 60
        ) else {
            publish(.networkFailure(message: Self.TOKEN_FALLBACK))
            return nil
        }
        switch await postToken(request: request) {
        case .success(let tokens):
            persist(tokens)
            return tokens
        case .failure(let error):
            publish(error)
            return nil
        }
    }

    public func refresh() async -> Bool {
        if let existing = refreshTask {
            return await existing.value
        }
        let task = Task { [weak self] in
            guard let self else {
                return false
            }
            return await self.performRefresh()
        }
        refreshTask = task
        let result = await task.value
        refreshTask = nil
        return result
    }

    public func refreshAccessToken() async -> Bool {
        await refresh()
    }

    private func performRefresh() async -> Bool {
        guard let currentRefresh = readValue(Self.KEY_REFRESH_TOKEN) else {
            publish(.noRefreshToken)
            return false
        }
        guard config.isConfigured else {
            publish(.notConfigured)
            return false
        }
        let form: [(String, String)] = [
            ("grant_type", "refresh_token"),
            ("refresh_token", currentRefresh),
            ("client_id", config.clientId),
        ]
        guard let request = makeFormRequest(
            endpoint: Self.TOKEN_ENDPOINT,
            fields: form,
            timeout: 60
        ) else {
            let message = "\(Self.REFRESH_FAILED) (\(Self.TOKEN_FALLBACK))"
            publish(.refreshFailed(message: message))
            return false
        }
        switch await postToken(request: request) {
        case .success(let tokens):
            persist(tokens)
            return true
        case .failure(let error):
            let message = "\(Self.REFRESH_FAILED) (\(error.userMessage))"
            publish(.refreshFailed(message: message))
            return false
        }
    }

    public func accessToken() -> String? {
        readValue(Self.KEY_ACCESS_TOKEN)
    }

    public func tokenExpired() -> Bool {
        guard let raw = readValue(Self.KEY_EXPIRES_AT), let expiresAt = Int64(raw) else {
            return true
        }
        return driveNowMillis() >= expiresAt - Self.EXPIRY_SKEW_MS
    }

    public func isSignedIn() -> Bool {
        if readValue(Self.KEY_REFRESH_TOKEN) != nil {
            return true
        }
        guard let access = readValue(Self.KEY_ACCESS_TOKEN), !access.isEmpty else {
            return false
        }
        return !tokenExpired()
    }

    public func isAuthorized() -> Bool {
        isSignedIn()
    }

    public func currentEmail() -> String? {
        guard let email = readValue(Self.KEY_EMAIL), !email.isEmpty else {
            return nil
        }
        return email
    }

    public func validAccessToken() async -> String? {
        if let access = readValue(Self.KEY_ACCESS_TOKEN), !access.isEmpty, !tokenExpired() {
            return access
        }
        if readValue(Self.KEY_REFRESH_TOKEN) != nil {
            let refreshed = await refresh()
            if refreshed,
               let access = readValue(Self.KEY_ACCESS_TOKEN),
               !access.isEmpty,
               !tokenExpired() {
                return access
            }
        }
        return nil
    }

    public func bearerToken() async -> String? {
        await validAccessToken()
    }

    public func signOut() {
        let entries: [String: String?] = [
            Self.KEY_ACCESS_TOKEN: nil,
            Self.KEY_REFRESH_TOKEN: nil,
            Self.KEY_EXPIRES_AT: nil,
            Self.KEY_SCOPE: nil,
            Self.KEY_CODE_VERIFIER: nil,
            Self.KEY_STATE: nil,
            Self.KEY_EMAIL: nil,
        ]
        writeAll(entries)
    }

    public func signOutAndRevoke() async {
        let token = readValue(Self.KEY_REFRESH_TOKEN)
        signOut()
        if let token, !token.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines).isEmpty {
            await revokeTokenBestEffort(token)
        }
    }

    private func revokeTokenBestEffort(_ token: String) async {
        guard let request = makeFormRequest(
            endpoint: Self.REVOKE_ENDPOINT,
            fields: [("token", token)],
            timeout: 15
        ) else {
            return
        }
        do {
            _ = try await session.data(for: request)
        } catch {
        }
    }

    public func translateTokenError(httpCode: Int, body: String) -> String {
        let trimmed = body.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
        let looksHtml = trimmed.hasPrefix("<")
            || trimmed.range(of: "<html", options: [.caseInsensitive]) != nil
        var code: String?
        var desc: String?
        if !looksHtml,
           trimmed.hasPrefix("{"),
           let json = lmParseJSONObject(Data(trimmed.utf8)) {
            code = lmJSONString(json["error"])
            desc = lmJSONString(json["error_description"])
        }
        if let mapped = turkishTokenError(code) {
            return mapped
        }
        let ham: String
        if let code, !code.isEmpty {
            ham = code
        } else if looksHtml {
            ham = "HTML yanıt gövdesi"
        } else {
            ham = redactSecrets(String(trimmed.prefix(200)))
        }
        let ek: String
        if let desc, !desc.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines).isEmpty {
            ek = " (\(redactSecrets(String(desc.prefix(200)))))"
        } else {
            ek = ""
        }
        return "Drive yetkilendirme hatası (HTTP \(httpCode)): \(ham)\(ek)"
    }

    public func turkishTokenError(_ errorCode: String?) -> String? {
        guard let errorCode else {
            return nil
        }
        switch errorCode {
        case "invalid_client":
            return "Google istemci kimliği geçersiz veya iptal edilmiş (labmate.oauth.clientId)."
        case "redirect_uri_mismatch":
            return "Google Cloud Console'da bu uygulama için \(config.redirectURI) yönlendirme URI'si kayıtlı değil."
        case "invalid_grant":
            return "Yetki kodu süresi dolmuş veya iptal edilmiş; lütfen Drive'ı yeniden bağlayın."
        case "unauthorized_client":
            return "Bu istemci bu yetkilendirme türü için izinli değil."
        case "access_denied":
            return "Erişim reddedildi; Google izin ekranında izin vermediniz."
        case "invalid_request":
            return "İstek eksik veya hatalı; lütfen tekrar deneyin."
        case "invalid_scope":
            return "İstenen izin kapsamı (scope) geçersiz."
        default:
            return nil
        }
    }

    private func safeErrorCode(_ error: String) -> String {
        if !error.isEmpty, error.count <= 64 {
            let valid = error.unicodeScalars.allSatisfy { scalar in
                (scalar.value >= 65 && scalar.value <= 90)
                    || (scalar.value >= 97 && scalar.value <= 122)
                    || scalar.value == 95
            }
            if valid {
                return error
            }
        }
        return "tanımlanmayan hata"
    }

    private func redactSecrets(_ text: String) -> String {
        let pattern = #"(?i)(ya29\.[A-Za-z0-9._~\-]+|1//[A-Za-z0-9._~\-]+|(?:access|refresh|id)_token\s*[=:]\s*["']?[^\s"',&]+)"#
        return text.replacingOccurrences(
            of: pattern,
            with: "[jeton gizlendi]",
            options: [.regularExpression]
        )
    }

    private func postToken(request: URLRequest) async -> TokenOutcome {
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse else {
                return .failure(
                    .networkFailure(
                        message: "Drive ile bağlantı kurulamadı: \(Self.TOKEN_HTTP_DETAIL)"
                    )
                )
            }
            let status = http.statusCode
            let payload = String(data: data, encoding: .utf8) ?? ""
            if !(200..<300).contains(status) {
                let message = translateTokenError(httpCode: status, body: payload)
                return .failure(.tokenEndpointFailed(httpCode: status, message: message))
            }
            if payload.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines).isEmpty {
                return .failure(.emptyTokenResponse(httpCode: status))
            }
            guard let json = lmParseJSONObject(Data(payload.utf8)) else {
                let message = translateTokenError(httpCode: status, body: payload)
                return .failure(.tokenEndpointFailed(httpCode: status, message: message))
            }
            guard let access = lmJSONString(json["access_token"]), !access.isEmpty else {
                let message = translateTokenError(httpCode: status, body: payload)
                return .failure(.tokenEndpointFailed(httpCode: status, message: message))
            }
            let refresh = lmJSONString(json["refresh_token"])
                ?? readValue(Self.KEY_REFRESH_TOKEN)
            let expiresIn = lmJSONInt64(json["expires_in"]) ?? 3600
            let scope = lmJSONString(json["scope"]) ?? config.scope
            let expiresAt = driveNowMillis() + expiresIn * 1000
            storeEmailIfPresent(from: json)
            let tokens = DriveTokenPair(
                accessToken: access,
                refreshToken: refresh,
                expiresAt: expiresAt,
                scope: scope
            )
            return .success(tokens)
        } catch {
            let detail = networkErrorDetail(error)
            return .failure(
                .networkFailure(message: "Drive ile bağlantı kurulamadı: \(detail)")
            )
        }
    }

    private func networkErrorDetail(_ error: Error) -> String {
        let description = error.localizedDescription
        if !description.isEmpty {
            return description
        }
        return String(describing: type(of: error))
    }

    private func storeEmailIfPresent(from json: [String: Any]) {
        if let rawEmail = lmJSONString(json["email"]) {
            let email = rawEmail.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
            if !email.isEmpty {
                let entries: [String: String?] = [Self.KEY_EMAIL: email]
                writeAll(entries)
                return
            }
        }
        if let idToken = lmJSONString(json["id_token"]),
           let email = lmEmailFromIDToken(idToken) {
            let entries: [String: String?] = [Self.KEY_EMAIL: email]
            writeAll(entries)
        }
    }

    private func persist(_ tokens: DriveTokenPair) {
        let entries: [String: String?] = [
            Self.KEY_ACCESS_TOKEN: tokens.accessToken,
            Self.KEY_REFRESH_TOKEN: tokens.refreshToken,
            Self.KEY_EXPIRES_AT: String(tokens.expiresAt),
            Self.KEY_SCOPE: tokens.scope,
        ]
        writeAll(entries)
    }

    private func clearPending() {
        let entries: [String: String?] = [
            Self.KEY_CODE_VERIFIER: nil,
            Self.KEY_STATE: nil,
        ]
        writeAll(entries)
    }

    private func makeFormRequest(
        endpoint: String,
        fields: [(String, String)],
        timeout: TimeInterval
    ) -> URLRequest? {
        guard let url = URL(string: endpoint),
              url.scheme?.lowercased() == "https" else {
            return nil
        }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = timeout
        request.setValue(
            "application/x-www-form-urlencoded",
            forHTTPHeaderField: "Content-Type"
        )
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let body = fields
            .map { "\(lmPercentEncode($0.0))=\(lmPercentEncode($0.1))" }
            .joined(separator: "&")
        request.httpBody = Data(body.utf8)
        return request
    }

    private func readValue(_ key: String) -> String? {
        do {
            if let value = try keychain.readString(forAccount: key) {
                return value
            }
        } catch {
        }
        return memoryStore[key]
    }

    private func writeAll(_ entries: [String: String?]) {
        for (key, value) in entries {
            if let value {
                memoryStore[key] = value
            } else {
                memoryStore.removeValue(forKey: key)
            }
            do {
                if let value {
                    try keychain.saveString(value, forAccount: key)
                } else {
                    try keychain.delete(forAccount: key)
                }
            } catch {
            }
        }
    }

    private func generateCodeVerifier() -> String {
        lmBase64URL(secureRandomBytes(64))
    }

    private func generateState() -> String {
        lmBase64URL(secureRandomBytes(32))
    }
}

private func lmRedirectScheme(_ uri: String) -> String {
    if let colon = uri.firstIndex(of: ":") {
        return String(uri[..<colon])
    }
    return uri
}

private func lmRedirectHost(_ uri: String) -> String {
    guard let marker = uri.range(of: "://") else {
        return ""
    }
    let rest = String(uri[marker.upperBound...])
    if let slash = rest.firstIndex(of: "/") {
        return String(rest[..<slash])
    }
    return rest
}

private func lmRedirectPath(_ uri: String) -> String {
    if let marker = uri.range(of: "://") {
        let rest = String(uri[marker.upperBound...])
        guard let slash = rest.firstIndex(of: "/") else {
            return ""
        }
        return String(rest[rest.index(after: slash)...])
    }
    if let marker = uri.range(of: ":/") {
        return String(uri[marker.upperBound...])
    }
    return uri
}

private func lmQueryValue(_ url: URL, _ name: String) -> String? {
    guard let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
          let items = components.queryItems else {
        return nil
    }
    for item in items where item.name == name {
        return item.value
    }
    return nil
}

private func lmPercentEncode(_ value: String) -> String {
    let allowed = CharacterSet(
        charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    )
    return value.addingPercentEncoding(withAllowedCharacters: allowed) ?? ""
}

private func lmBase64URL(_ data: Data) -> String {
    data.base64EncodedString()
        .replacingOccurrences(of: "+", with: "-")
        .replacingOccurrences(of: "/", with: "_")
        .replacingOccurrences(of: "=", with: "")
}

private func lmBase64URLDecode(_ value: String) -> Data? {
    var base64 = value
        .replacingOccurrences(of: "-", with: "+")
        .replacingOccurrences(of: "_", with: "/")
    let remainder = base64.count % 4
    if remainder > 0 {
        base64 += String(repeating: "=", count: 4 - remainder)
    }
    return Data(base64Encoded: base64)
}

private func lmParseJSONObject(_ data: Data) -> [String: Any]? {
    guard let raw = try? JSONSerialization.jsonObject(with: data, options: []),
          let object = raw as? [String: Any] else {
        return nil
    }
    return object
}

private func lmJSONString(_ value: Any?) -> String? {
    guard let value, !(value is NSNull) else {
        return nil
    }
    return value as? String
}

private func lmJSONInt64(_ value: Any?) -> Int64? {
    guard let value, !(value is NSNull) else {
        return nil
    }
    if let number = value as? NSNumber {
        return number.int64Value
    }
    if let text = value as? String {
        return Int64(text.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines))
    }
    return nil
}

private func lmEmailFromIDToken(_ idToken: String) -> String? {
    let parts = idToken.split(separator: ".", omittingEmptySubsequences: false)
    guard parts.count >= 2,
          let payload = lmBase64URLDecode(String(parts[1])),
          let json = lmParseJSONObject(payload),
          let rawEmail = lmJSONString(json["email"]) else {
        return nil
    }
    let email = rawEmail.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
    return email.isEmpty ? nil : email
}

private func driveNowMillis() -> Int64 {
    Int64(Date().timeIntervalSince1970 * 1000.0)
}

private func secureRandomBytes(_ count: Int) -> Data {
    var data = Data(count: count)
    let status: OSStatus = data.withUnsafeMutableBytes { buffer -> OSStatus in
        guard let baseAddress = buffer.baseAddress else {
            return errSecParam
        }
        return SecRandomCopyBytes(kSecRandomDefault, count, baseAddress)
    }
    if status == errSecSuccess {
        return data
    }
    var generator = SystemRandomNumberGenerator()
    var bytes = [UInt8](repeating: 0, count: count)
    for index in 0..<count {
        bytes[index] = UInt8.random(in: 0...UInt8.max, using: &generator)
    }
    return Data(bytes)
}
