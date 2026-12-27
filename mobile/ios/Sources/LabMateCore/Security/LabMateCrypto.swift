import CommonCrypto
import CryptoKit
import Foundation

public enum LabMateCryptoError: Error, Sendable, Equatable {
    case invalidKeyLength(expected: Int, actual: Int)
    case encryptionFailed
    case decryptionFailed
    case invalidBase64
    case invalidUTF8
    case keyDerivationFailed(status: Int32)
}

/// Apple SDK (`CryptoKit` + `CommonCrypto`) + `NativeCoreBridge.secureZero` tabanlı
/// AES-256-GCM şifreleme, SHA-256 özetleme ve HKDF/PBKDF2 anahtar türetme modülü.
public struct LabMateCrypto: Sendable {
    public static let keyByteCount = 32
    public static let shared = LabMateCrypto()

    private let bridge: NativeCoreBridge

    public init(bridge: NativeCoreBridge = .shared) {
        self.bridge = bridge
    }

    // MARK: - Key Generation

    /// Kriptografik olarak güvenli 32-byte (256-bit) simetrik anahtar üretir.
    public func generateKey() -> Data {
        let key = SymmetricKey(size: .bits256)
        return key.withUnsafeBytes { Data($0) }
    }

    // MARK: - AES-256-GCM

    /// AES-256-GCM şifreleme; birleşik biçim (`nonce[12] || ciphertext || tag[16]`) döner.
    public func encrypt(_ plaintext: Data, key: Data, authenticating aad: Data? = nil) throws -> Data {
        guard bridge.validateKey(key) else {
            throw LabMateCryptoError.invalidKeyLength(expected: Self.keyByteCount, actual: key.count)
        }
        var keyBuffer = key
        defer { bridge.secureZero(&keyBuffer) }

        let symmetricKey = SymmetricKey(data: keyBuffer)
        let sealedBox: AES.GCM.SealedBox
        do {
            if let aad = aad {
                sealedBox = try AES.GCM.seal(plaintext, using: symmetricKey, authenticating: aad)
            } else {
                sealedBox = try AES.GCM.seal(plaintext, using: symmetricKey)
            }
        } catch {
            throw LabMateCryptoError.encryptionFailed
        }
        guard let combined = sealedBox.combined else {
            throw LabMateCryptoError.encryptionFailed
        }
        return combined
    }

    /// AES-256-GCM çözme; bozuk/değiştirilmiş veri veya yanlış anahtarda `decryptionFailed` fırlatır.
    public func decrypt(_ combined: Data, key: Data, authenticating aad: Data? = nil) throws -> Data {
        guard bridge.validateKey(key) else {
            throw LabMateCryptoError.invalidKeyLength(expected: Self.keyByteCount, actual: key.count)
        }
        var keyBuffer = key
        defer { bridge.secureZero(&keyBuffer) }

        let symmetricKey = SymmetricKey(data: keyBuffer)
        do {
            let sealedBox = try AES.GCM.SealedBox(combined: combined)
            if let aad = aad {
                return try AES.GCM.open(sealedBox, using: symmetricKey, authenticating: aad)
            } else {
                return try AES.GCM.open(sealedBox, using: symmetricKey)
            }
        } catch {
            throw LabMateCryptoError.decryptionFailed
        }
    }

    public func encryptString(_ text: String, key: Data, authenticating aad: Data? = nil) throws -> String {
        let data = Data(text.utf8)
        let encrypted = try encrypt(data, key: key, authenticating: aad)
        return encrypted.base64EncodedString()
    }

    public func decryptString(_ base64: String, key: Data, authenticating aad: Data? = nil) throws -> String {
        guard let combined = Data(base64Encoded: base64) else {
            throw LabMateCryptoError.invalidBase64
        }
        let decrypted = try decrypt(combined, key: key, authenticating: aad)
        guard let text = String(data: decrypted, encoding: .utf8) else {
            throw LabMateCryptoError.invalidUTF8
        }
        return text
    }

    // MARK: - SHA-256

    /// Verinin küçük harfli 64 karakterlik SHA-256 hex özetini üretir.
    public func sha256Hex(_ data: Data) -> String {
        let digest = SHA256.hash(data: data)
        return digest.map { String(format: "%02x", $0) }.joined()
    }

    public func sha256Hex(_ string: String) -> String {
        sha256Hex(Data(string.utf8))
    }

    // MARK: - Key Derivation (HKDF & PBKDF2)

    public func deriveKeyHKDF(
        inputKeyMaterial: Data,
        salt: Data,
        info: Data,
        outputByteCount: Int = LabMateCrypto.keyByteCount
    ) -> Data {
        var ikmBuffer = inputKeyMaterial
        defer { bridge.secureZero(&ikmBuffer) }

        let ikm = SymmetricKey(data: ikmBuffer)
        let derived = HKDF<SHA256>.deriveKey(
            inputKeyMaterial: ikm,
            salt: salt,
            info: info,
            outputByteCount: outputByteCount
        )
        return derived.withUnsafeBytes { Data($0) }
    }

    public func deriveKeyPBKDF2(
        password: String,
        salt: Data,
        iterations: UInt32 = 100_000,
        keyByteCount: Int = LabMateCrypto.keyByteCount
    ) throws -> Data {
        var passwordBytes = Array(password.utf8)
        defer { bridge.secureZero(&passwordBytes) }

        var derived = [UInt8](repeating: 0, count: keyByteCount)
        let status: Int32 = salt.withUnsafeBytes { saltBuffer in
            let saltPtr = saltBuffer.bindMemory(to: UInt8.self).baseAddress
            return passwordBytes.withUnsafeBufferPointer { pwBuffer in
                let pwPtr = pwBuffer.baseAddress.map { UnsafeRawPointer($0).assumingMemoryBound(to: Int8.self) }
                return CCKeyDerivationPBKDF(
                    CCPBKDFAlgorithm(kCCPBKDF2),
                    pwPtr,
                    passwordBytes.count,
                    saltPtr,
                    salt.count,
                    CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
                    iterations,
                    &derived,
                    keyByteCount
                )
            }
        }
        guard status == kCCSuccess else {
            bridge.secureZero(&derived)
            throw LabMateCryptoError.keyDerivationFailed(status: status)
        }
        let result = Data(derived)
        bridge.secureZero(&derived)
        return result
    }
}
