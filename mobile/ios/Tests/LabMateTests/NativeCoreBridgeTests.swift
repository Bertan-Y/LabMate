import Foundation
import XCTest

import LabMateCore

final class NativeCoreBridgeTests: XCTestCase {
    private let bridge = NativeCoreBridge()

    func testValidateKeyRequiresExactly32Bytes() {
        XCTAssertTrue(bridge.validateKey(Data(repeating: 0xAB, count: 32)))
        XCTAssertFalse(bridge.validateKey(Data(repeating: 0xAB, count: 31)))
        XCTAssertFalse(bridge.validateKey(Data(repeating: 0xAB, count: 33)))
        XCTAssertFalse(bridge.validateKey(Data()))
    }

    func testSha256SimpleMatchesOriginalHexEncoding() {
        XCTAssertEqual(bridge.sha256Simple(Data([0x0F, 0xA0, 0x00, 0xFF])), "0FA000FF")
        XCTAssertEqual(bridge.sha256Simple(Data()), "")
        XCTAssertEqual(bridge.sha256Simple([0x12, 0x34]), "1234")
    }

    func testAllowedSignatureHashesAreExposed() {
        let hashes = bridge.allowedSignatureHashes
        XCTAssertEqual(hashes.count, 2)
        XCTAssertEqual(hashes.first, "15E399DF0D29E8AA2AFBD448F37BD4A4FDFE0144B16F799E2A89F6B1E37BD4F2")
        XCTAssertEqual(hashes.last, "A347BC77F32D1572C917E9110F82937A2049C03B997EFD26782BC129CDA3E620")
        XCTAssertTrue(bridge.isAllowedSignatureHash("15E399DF0D29E8AA2AFBD448F37BD4A4FDFE0144B16F799E2A89F6B1E37BD4F2"))
        XCTAssertTrue(bridge.isAllowedSignatureHash("15E399DF"))
        XCTAssertFalse(bridge.isAllowedSignatureHash("UNKNOWN"))
        XCTAssertFalse(bridge.isAllowedSignatureHash(""))
    }

    func testVerifyAppSignatureMatchesAllowedHash() throws {
        let allowed = try XCTUnwrap(bridge.allowedSignatureHashes.first)
        let signature = try XCTUnwrap(Self.data(fromHex: allowed))
        XCTAssertTrue(bridge.verifyAppSignature(signature))
        XCTAssertTrue(bridge.verifyAppSignature(signature + Data([0x00])))
        XCTAssertFalse(bridge.verifyAppSignature(Data([0x01, 0x02, 0x03])))
    }

    func testReadLargeJSONReturnsFileContentsAndFailsCleanly() throws {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("labmate-native-core-tests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }

        let fileURL = directory.appendingPathComponent("large.json")
        let payload = "{\"labmate\":true,\"items\":[1,2,3]}"
        try Data(payload.utf8).write(to: fileURL)

        XCTAssertEqual(bridge.readLargeJSON(atPath: fileURL.path), payload)
        XCTAssertNil(bridge.readLargeJSON(atPath: directory.appendingPathComponent("missing.json").path))
    }

    func testSecureZeroWipesSensitiveBuffers() {
        var data = Data(repeating: 0xAB, count: 32)
        bridge.secureZero(&data)
        XCTAssertTrue(data.allSatisfy { $0 == 0 })

        var bytes: [UInt8] = [1, 2, 3, 4]
        bridge.secureZero(&bytes)
        XCTAssertEqual(bytes, [0, 0, 0, 0])
    }

    func testSecurityMonitorStartsAndStops() {
        XCTAssertTrue(bridge.startSecurityMonitor())
        XCTAssertTrue(bridge.isSecurityMonitorRunning)
        bridge.stopSecurityMonitor()
        XCTAssertFalse(bridge.isSecurityMonitorRunning)
    }

    private static func data(fromHex hex: String) -> Data? {
        guard hex.count.isMultiple(of: 2) else { return nil }
        var result = Data(capacity: hex.count / 2)
        var index = hex.startIndex
        while index < hex.endIndex {
            let nextIndex = hex.index(index, offsetBy: 2)
            guard let byte = UInt8(hex[index..<nextIndex], radix: 16) else {
                return nil
            }
            result.append(byte)
            index = nextIndex
        }
        return result
    }
}
