import Foundation

/// Örnek (numune) kodu üretimi — kısa, okunabilir, barkod/QR uyumlu.
///
/// Kurallar:
/// - Karakter kümesi `[A-Z0-9]`; özel karakter yok, her aday en az bir harf ve bir rakam içerir.
/// - Önce 4 hane denenir; bütçe içinde benzersiz aday bulunamazsa 6 haneye geçilir.
/// - Benzersizlik, mevcut kodların **kırpılmış + büyük harf** kümesine karşı sınanır.
public enum OrnekKodUretici {
    private static let harfler: [Character] = Array("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
    private static let rakamlar: [Character] = Array("0123456789")
    private static let karakterler: [Character] = harfler + rakamlar
    private static let rakamSet: Set<Character> = Set(rakamlar)
    private static let harfSet: Set<Character> = Set(harfler)

    public static let kisaUzunluk = 4
    public static let uzunUzunluk = 6
    public static let varsayilanDeneme = 512

    public static func uret(
        mevcutKodlar: Set<String> = [],
        kisaDeneme: Int = varsayilanDeneme,
        uzunDeneme: Int = varsayilanDeneme
    ) -> String {
        var rng = SystemRandomNumberGenerator()
        return uret(mevcutKodlar: mevcutKodlar, using: &rng, kisaDeneme: kisaDeneme, uzunDeneme: uzunDeneme)
    }

    public static func uret<R: RandomNumberGenerator>(
        mevcutKodlar: Set<String> = [],
        using rng: inout R,
        kisaDeneme: Int = varsayilanDeneme,
        uzunDeneme: Int = varsayilanDeneme
    ) -> String {
        let dolu = Set(mevcutKodlar.map { $0.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() })
        if let kisa = uretHane(dolu: dolu, using: &rng, uzunluk: kisaUzunluk, deneme: kisaDeneme) {
            return kisa
        }
        if let uzun = uretHane(dolu: dolu, using: &rng, uzunluk: uzunUzunluk, deneme: uzunDeneme) {
            return uzun
        }
        // Fallback UUID suffix so runtime never crashes even under degenerate budgets
        return String(UUID().uuidString.replacingOccurrences(of: "-", with: "").prefix(uzunUzunluk)).uppercased()
    }

    private static func uretHane<R: RandomNumberGenerator>(
        dolu: Set<String>,
        using rng: inout R,
        uzunluk: Int,
        deneme: Int
    ) -> String? {
        guard deneme > 0 else { return nil }
        for _ in 0..<deneme {
            let aday = adayUret(uzunluk: uzunluk, using: &rng)
            if !dolu.contains(aday) {
                return aday
            }
        }
        return nil
    }

    private static func adayUret<R: RandomNumberGenerator>(uzunluk: Int, using rng: inout R) -> String {
        var dizi: [Character] = (0..<uzunluk).map { _ in
            karakterler[Int.random(in: 0..<karakterler.count, using: &rng)]
        }
        let hepsiRakam = dizi.allSatisfy { rakamSet.contains($0) }
        let hepsiHarf = dizi.allSatisfy { harfSet.contains($0) }
        if hepsiRakam {
            dizi[Int.random(in: 0..<uzunluk, using: &rng)] = harfler[Int.random(in: 0..<harfler.count, using: &rng)]
        } else if hepsiHarf {
            dizi[Int.random(in: 0..<uzunluk, using: &rng)] = rakamlar[Int.random(in: 0..<rakamlar.count, using: &rng)]
        }
        return String(dizi)
    }
}
