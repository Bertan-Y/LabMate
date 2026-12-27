import Foundation
#if canImport(Compression)
import Compression
#endif
#if canImport(CoreImage)
import CoreImage
#endif

// MARK: - Hatalar

public enum QRProtocolShareError: Error, Equatable, Sendable {
    case invalidPrefix
    case invalidBase64
    case compressionFailed
    case decompressionFailed
    case invalidJSON(String)
    case payloadTooLarge(Int)
}

// MARK: - QR Payload Şeması

/// Masaüstü & Android ile uyumlu kompakt QR protokol paylaşım zarfı.
///
/// Format: `LABMATE:PROC:v1:<base64url>` (ham veya ZLIB sıkıştırılmış UTF-8 JSON).
/// `LABMATE:PROC:v1z:<base64url>` öneki ZLIB sıkıştırmasını, `LABMATE:PROC:v1:<base64url>`
/// ise doğrudan UTF-8 JSON Base64URL kodlamasını belirtir.
public enum QRProtocolShare: Sendable {
    public static let rawPrefix = "LABMATE:PROC:v1:"
    public static let compressedPrefix = "LABMATE:PROC:v1z:"
    public static let maxQRPayloadBytes = 2953

    /// Bir `Procedure` nesnesini QR uyumlu kompakt string'e dönüştürür.
    /// ZLIB sıkıştırma daha küçük çıktı üretirse `v1z:` önekini, aksi halde `v1:` önekini kullanır.
    public static func encode(_ procedure: Procedure) throws -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        let jsonData = try encoder.encode(procedure)

        let rawEncoded = rawPrefix + base64URLEncode(jsonData)

        #if canImport(Compression)
        if let compressed = zlibCompress(jsonData) {
            let compressedEncoded = compressedPrefix + base64URLEncode(compressed)
            if compressedEncoded.utf8.count < rawEncoded.utf8.count {
                return compressedEncoded
            }
        }
        #endif

        return rawEncoded
    }

    /// Taranan QR metnini `Procedure` nesnesine çözer.
    /// Hem `LABMATE:PROC:v1z:`, hem `LABMATE:PROC:v1:` hem de ham `Procedure` JSON'unu kabul eder.
    public static func decode(_ payload: String) throws -> Procedure {
        let trimmed = payload.trimmingCharacters(in: .whitespacesAndNewlines)

        let jsonData: Data
        if trimmed.hasPrefix(compressedPrefix) {
            let b64 = String(trimmed.dropFirst(compressedPrefix.count))
            guard let compressedData = base64URLDecode(b64) else {
                throw QRProtocolShareError.invalidBase64
            }
            #if canImport(Compression)
            guard let decompressed = zlibDecompress(compressedData) else {
                throw QRProtocolShareError.decompressionFailed
            }
            jsonData = decompressed
            #else
            throw QRProtocolShareError.decompressionFailed
            #endif
        } else if trimmed.hasPrefix(rawPrefix) {
            let b64 = String(trimmed.dropFirst(rawPrefix.count))
            guard let decoded = base64URLDecode(b64) else {
                throw QRProtocolShareError.invalidBase64
            }
            jsonData = decoded
        } else if trimmed.hasPrefix("{") && trimmed.hasSuffix("}") {
            guard let rawData = trimmed.data(using: .utf8) else {
                throw QRProtocolShareError.invalidJSON("UTF-8 dönüştürme hatası")
            }
            jsonData = rawData
        } else {
            throw QRProtocolShareError.invalidPrefix
        }

        do {
            let decoder = JSONDecoder()
            var procedure = try decoder.decode(Procedure.self, from: jsonData)
            procedure.protocolSteps = procedure.protocolSteps.map { $0.normalized() }
            return procedure
        } catch {
            throw QRProtocolShareError.invalidJSON(error.localizedDescription)
        }
    }

    /// Verilen metnin LabMate QR protokol paylaşım formatında olup olmadığını kontrol eder.
    public static func isProtocolPayload(_ text: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.hasPrefix(rawPrefix) || trimmed.hasPrefix(compressedPrefix)
    }

    #if canImport(CoreImage)
    /// `CIQRCodeGenerator` kullanarak verilen metin için `CGImage` QR kodu üretir.
    public static func generateQRCodeImage(
        from payload: String,
        scale: CGFloat = 10.0
    ) -> CGImage? {
        guard let data = payload.data(using: .utf8),
              let filter = CIFilter(name: "CIQRCodeGenerator") else {
            return nil
        }
        filter.setValue(data, forKey: "inputMessage")
        filter.setValue("M", forKey: "inputCorrectionLevel")
        guard let outputImage = filter.outputImage else { return nil }
        let transformed = outputImage.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        let context = CIContext(options: nil)
        return context.createCGImage(transformed, from: transformed.extent)
    }

    /// `Procedure` nesnesinden doğrudan `CGImage` QR kodu üretir.
    public static func generateQRCodeImage(
        for procedure: Procedure,
        scale: CGFloat = 10.0
    ) throws -> CGImage? {
        let payload = try encode(procedure)
        return generateQRCodeImage(from: payload, scale: scale)
    }
    #endif

    // MARK: - Base64URL Yardımcıları

    private static func base64URLEncode(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    private static func base64URLDecode(_ string: String) -> Data? {
        var base64 = string
            .replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/")
        let remainder = base64.count % 4
        if remainder > 0 {
            base64 += String(repeating: "=", count: 4 - remainder)
        }
        return Data(base64Encoded: base64)
    }

    // MARK: - ZLIB Sıkıştırma

    #if canImport(Compression)
    private static func zlibCompress(_ data: Data) -> Data? {
        guard !data.isEmpty else { return nil }
        let destinationCapacity = max(64, data.count)
        let destinationBuffer = UnsafeMutablePointer<UInt8>.allocate(capacity: destinationCapacity)
        defer { destinationBuffer.deallocate() }

        let compressedSize = data.withUnsafeBytes { rawBuffer -> Int in
            guard let baseAddress = rawBuffer.bindMemory(to: UInt8.self).baseAddress else { return 0 }
            return compression_encode_buffer(
                destinationBuffer,
                destinationCapacity,
                baseAddress,
                data.count,
                nil,
                COMPRESSION_ZLIB
            )
        }
        guard compressedSize > 0 else { return nil }
        return Data(bytes: destinationBuffer, count: compressedSize)
    }

    private static func zlibDecompress(_ data: Data) -> Data? {
        guard !data.isEmpty else { return nil }
        var capacity = max(256, data.count * 8)
        let maxCapacity = 1_048_576 // 1 MB güvenlik üst sınırı

        while capacity <= maxCapacity {
            let destinationBuffer = UnsafeMutablePointer<UInt8>.allocate(capacity: capacity)
            let decodedSize = data.withUnsafeBytes { rawBuffer -> Int in
                guard let baseAddress = rawBuffer.bindMemory(to: UInt8.self).baseAddress else { return 0 }
                return compression_decode_buffer(
                    destinationBuffer,
                    capacity,
                    baseAddress,
                    data.count,
                    nil,
                    COMPRESSION_ZLIB
                )
            }
            if decodedSize > 0 && decodedSize < capacity {
                let result = Data(bytes: destinationBuffer, count: decodedSize)
                destinationBuffer.deallocate()
                return result
            }
            destinationBuffer.deallocate()
            capacity *= 2
        }
        return nil
    }
    #endif
}
