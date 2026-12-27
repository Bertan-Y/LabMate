import Foundation
import Security

public enum KeychainError: Error, Sendable, Equatable {
    case unexpectedStatus(OSStatus)
    case invalidData
}

/// iOS `Security` framework (`SecItem*`) tabanlı `Sendable` Keychain sarmalayıcı.
///
/// Tüm kayıtlar `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly` ile korunur;
/// yedeklemelere taşınmaz ve cihaz kilidi ilk açıldıktan sonra arka plan erişimine izin verir.
public struct KeychainStore: Sendable {
    public let service: String
    public let accessGroup: String?

    public init(service: String = "com.labmate.app.keychain", accessGroup: String? = nil) {
        self.service = service
        self.accessGroup = accessGroup
    }

    public func save(_ data: Data, forAccount account: String) throws {
        var query = baseQuery(forAccount: account)
        query[kSecValueData as String] = data
        query[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly

        let status = SecItemAdd(query as CFDictionary, nil)
        if status == errSecSuccess {
            return
        }
        if status == errSecDuplicateItem {
            let searchQuery = baseQuery(forAccount: account)
            let attributesToUpdate: [String: Any] = [
                kSecValueData as String: data,
                kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            ]
            let updateStatus = SecItemUpdate(searchQuery as CFDictionary, attributesToUpdate as CFDictionary)
            guard updateStatus == errSecSuccess else {
                throw KeychainError.unexpectedStatus(updateStatus)
            }
            return
        }
        throw KeychainError.unexpectedStatus(status)
    }

    public func read(forAccount account: String) throws -> Data? {
        var query = baseQuery(forAccount: account)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne

        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound {
            return nil
        }
        guard status == errSecSuccess else {
            throw KeychainError.unexpectedStatus(status)
        }
        guard let data = item as? Data else {
            throw KeychainError.invalidData
        }
        return data
    }

    public func delete(forAccount account: String) throws {
        let query = baseQuery(forAccount: account)
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw KeychainError.unexpectedStatus(status)
        }
    }

    public func saveString(_ value: String, forAccount account: String) throws {
        try save(Data(value.utf8), forAccount: account)
    }

    public func readString(forAccount account: String) throws -> String? {
        guard let data = try read(forAccount: account) else { return nil }
        guard let str = String(data: data, encoding: .utf8) else {
            throw KeychainError.invalidData
        }
        return str
    }

    /// Anahtar mevcutsa Keychain'den okur; yoksa 32-byte AES-256 anahtarı üretip saklar.
    public func getOrCreateMasterKey(
        account: String = "labmate.master.key",
        crypto: LabMateCrypto = .shared
    ) throws -> Data {
        if let existing = try read(forAccount: account), existing.count == LabMateCrypto.keyByteCount {
            return existing
        }
        let fresh = crypto.generateKey()
        try save(fresh, forAccount: account)
        return fresh
    }

    private func baseQuery(forAccount account: String) -> [String: Any] {
        var query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        if let accessGroup = accessGroup, !accessGroup.isEmpty {
            query[kSecAttrAccessGroup as String] = accessGroup
        }
        return query
    }
}
