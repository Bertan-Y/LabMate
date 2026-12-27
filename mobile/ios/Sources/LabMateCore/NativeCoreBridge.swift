import Foundation
import LabMateNativeCore

/// Bit mask returned by the native security checks.
public struct SecurityThreats: OptionSet, Sendable {
    public let rawValue: Int32

    public init(rawValue: Int32) {
        self.rawValue = rawValue
    }

    public static let debugger = SecurityThreats(rawValue: 1 << 0)
    public static let rootOrEmulator = SecurityThreats(rawValue: 1 << 1)
}

/// Swift 6 Sendable wrapper around the LabMateNativeCore C ABI.
/// All native allocations are released with `labmate_free_string` (or the
/// matching C release function) before returning to the caller.
public struct NativeCoreBridge: Sendable {
    public static let shared = NativeCoreBridge()

    public init() {}

    // MARK: - Security monitoring

    @discardableResult
    public func detectRootAndEmulator() -> Bool {
        labmate_detect_root_and_emulator() != 0
    }

    @discardableResult
    public func detectDebugging() -> Bool {
        labmate_detect_debugging() != 0
    }

    public func performAntiDebugging() {
        labmate_perform_anti_debugging()
    }

    public func silentExit() {
        labmate_silent_exit()
    }

    @discardableResult
    public func runSecurityChecks() -> SecurityThreats {
        SecurityThreats(rawValue: labmate_run_security_checks())
    }

    @discardableResult
    public func startSecurityMonitor() -> Bool {
        labmate_start_security_monitor() != 0
    }

    public func stopSecurityMonitor() {
        labmate_stop_security_monitor()
    }

    public var isSecurityMonitorRunning: Bool {
        labmate_security_monitor_is_running() != 0
    }

    // MARK: - Key validation

    public func validateKey(_ key: Data) -> Bool {
        key.withUnsafeBytes { rawBuffer in
            let pointer = rawBuffer.bindMemory(to: UInt8.self).baseAddress
            return labmate_validate_key(pointer, key.count) != 0
        }
    }

    public func validateKey(_ key: [UInt8]) -> Bool {
        validateKey(Data(key))
    }

    // MARK: - Signature helpers

    /// Preserves the original `sha256_simple` behavior: uppercase hex encoding
    /// of the supplied bytes. Returns `nil` only if native allocation fails.
    public func sha256Simple(_ data: Data) -> String? {
        data.withUnsafeBytes { rawBuffer -> String? in
            let pointer = rawBuffer.bindMemory(to: UInt8.self).baseAddress
            guard let cString = labmate_sha256_simple(pointer, data.count) else {
                return nil
            }
            defer { labmate_free_string(cString) }
            return String(cString: cString)
        }
    }

    public func sha256Simple(_ bytes: [UInt8]) -> String? {
        sha256Simple(Data(bytes))
    }

    @discardableResult
    public func verifyAppSignature(_ signature: Data) -> Bool {
        signature.withUnsafeBytes { rawBuffer in
            let pointer = rawBuffer.bindMemory(to: UInt8.self).baseAddress
            return labmate_verify_app_signature(pointer, signature.count) != 0
        }
    }

    @discardableResult
    public func verifyAppSignature(_ signature: [UInt8]) -> Bool {
        verifyAppSignature(Data(signature))
    }

    public func performSignatureCheckNative(_ signature: Data) {
        signature.withUnsafeBytes { rawBuffer in
            let pointer = rawBuffer.bindMemory(to: UInt8.self).baseAddress
            labmate_perform_signature_check_native(pointer, signature.count)
        }
    }

    public func isAllowedSignatureHash(_ hash: String) -> Bool {
        hash.withCString { cString in
            labmate_is_allowed_signature_hash(cString) != 0
        }
    }

    public var allowedSignatureHashes: [String] {
        let count = labmate_allowed_signature_hash_count()
        guard count > 0 else { return [] }
        return (0..<count).compactMap { index in
            guard let pointer = labmate_allowed_signature_hash(index) else {
                return nil
            }
            return String(cString: pointer)
        }
    }

    // MARK: - Memory hygiene

    public func secureZero(_ data: inout Data) {
        data.withUnsafeMutableBytes { rawBuffer in
            labmate_secure_zero(rawBuffer.baseAddress, rawBuffer.count)
        }
    }

    public func secureZero(_ bytes: inout [UInt8]) {
        bytes.withUnsafeMutableBytes { rawBuffer in
            labmate_secure_zero(rawBuffer.baseAddress, rawBuffer.count)
        }
    }

    // MARK: - Large JSON reader

    public func readLargeJSON(atPath path: String) -> String? {
        path.withCString { cPath -> String? in
            guard let raw = labmate_read_large_json(cPath) else {
                return nil
            }
            defer { labmate_free_string(raw) }
            return String(cString: raw)
        }
    }
}
