import Foundation

/// `InventoryStore` 16 alanlı Türkçe şemasının iOS sarmalayıcısı (Android `InventoryKayit.kt` 1:1 portu).
///
/// `ham` orijinal kayıt haritasıdır; güncelleme/azaltma işlemlerinde bilinmeyen alanların
/// kaybolmamasını sağlar.
public struct EnvanterKayit: Codable, Identifiable, Hashable, Sendable {
    public static let kapsamLab = "lab"
    public static let kapsamProje = "proje"

    public static let guncelleAlanlari: Set<String> = [
        "kapsam", "ad", "miktar", "birim", "skt", "saklama_kosulu", "lokasyon",
        "uyari_esigi", "notlar", "tarih", "proje_ids", "bagli_projeler", "silindi",
        "mol_agirligi", "mw"
    ]

    public var id: String { eid }

    public let ham: [String: JSONValue]
    public let eid: String
    public let ad: String
    public let miktar: Double
    public let birim: String
    public let skt: String
    public let saklamaKosulu: String
    public let lokasyon: String
    public let uyariEsigi: Double
    public let notlar: String
    public let tarih: String
    public let kapsam: String
    public let sahip: String
    public let projeIds: [String]
    public let bagliProjeler: [String]
    public let olusturma: String
    public let guncelleme: String
    public let kaynak: String
    public let silindi: String?
    public let molAgirligi: Double?

    public init(
        ham: [String: JSONValue] = [:],
        eid: String = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased(),
        ad: String,
        miktar: Double = 0.0,
        birim: String = "adet",
        skt: String = "",
        saklamaKosulu: String = "",
        lokasyon: String = "",
        uyariEsigi: Double = 0.0,
        notlar: String = "",
        tarih: String = "",
        kapsam: String = EnvanterKayit.kapsamProje,
        sahip: String = "",
        projeIds: [String] = [],
        bagliProjeler: [String] = [],
        olusturma: String = "",
        guncelleme: String = "",
        kaynak: String = "ios",
        silindi: String? = nil,
        molAgirligi: Double? = nil
    ) {
        self.ham = ham
        self.eid = eid
        self.ad = ad
        self.miktar = miktar
        self.birim = birim
        self.skt = skt
        self.saklamaKosulu = saklamaKosulu
        self.lokasyon = lokasyon
        self.uyariEsigi = uyariEsigi
        self.notlar = notlar
        self.tarih = tarih
        self.kapsam = kapsam
        self.sahip = sahip
        self.projeIds = projeIds
        self.bagliProjeler = bagliProjeler
        self.olusturma = olusturma
        self.guncelleme = guncelleme
        self.kaynak = kaynak
        self.silindi = silindi
        self.molAgirligi = molAgirligi
    }

    public var labKapsami: Bool {
        kapsam == Self.kapsamLab
    }

    /// Masaüstü `envDusukStokMu` / `es.uyari_gerekir` ile aynı davranış.
    public var uyariGerekir: Bool {
        uyariEsigi > 0.0 && miktar <= uyariEsigi
    }

    public var sktGecmis: Bool {
        let t = skt.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty else { return false }
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.calendar = Calendar(identifier: .gregorian)
        df.timeZone = TimeZone.current
        df.dateFormat = "yyyy-MM-dd"
        df.isLenient = false
        guard let expiry = df.date(from: t) else { return false }
        let todayStart = Calendar.current.startOfDay(for: Date())
        return expiry < todayStart
    }

    public func baglaGerekir(projePid: String) -> Bool {
        !projePid.isEmpty && !bagliProjeler.contains(projePid) && !projeIds.contains(projePid)
    }

    public func bagliMu(projePid: String) -> Bool {
        bagliProjeler.contains(projePid)
    }

    /// Masaüstü `es.gorunur(k, pid)` filtresi.
    public func gorunurMu(projePid: String) -> Bool {
        if let s = silindi, !s.isEmpty { return false }
        if labKapsami { return true }
        guard !projePid.isEmpty else { return false }
        return projeIds.contains(projePid) || bagliProjeler.contains(projePid)
    }

    public func duzenlenebilirAlanlar() -> [String: JSONValue] {
        var map: [String: JSONValue] = [
            "ad": .string(ad),
            "miktar": .number(miktar),
            "birim": .string(birim),
            "skt": .string(skt),
            "saklama_kosulu": .string(saklamaKosulu),
            "lokasyon": .string(lokasyon),
            "uyari_esigi": .number(uyariEsigi),
            "notlar": .string(notlar),
            "tarih": .string(tarih)
        ]
        if let mw = molAgirligi {
            map["mol_agirligi"] = .number(mw)
        }
        return map.filter { Self.guncelleAlanlari.contains($0.key) }
    }

    /// `ham` üzerine güncel alanları işleyerek JSON nesnesine çevirir (alan kaybı olmadan).
    public func toJSONObject() -> [String: JSONValue] {
        var out = ham
        out["eid"] = .string(eid)
        out["ad"] = .string(ad)
        out["miktar"] = .number(miktar)
        out["birim"] = .string(birim)
        out["skt"] = .string(skt)
        out["saklama_kosulu"] = .string(saklamaKosulu)
        out["lokasyon"] = .string(lokasyon)
        out["uyari_esigi"] = .number(uyariEsigi)
        out["notlar"] = .string(notlar)
        out["tarih"] = .string(tarih)
        out["kapsam"] = .string(kapsam)
        out["sahip"] = .string(sahip)
        out["proje_ids"] = .array(projeIds.map { .string($0) })
        out["bagli_projeler"] = .array(bagliProjeler.map { .string($0) })
        out["olusturma"] = .string(olusturma)
        out["guncelleme"] = .string(guncelleme)
        out["kaynak"] = .string(kaynak)
        if let silindi = silindi, !silindi.isEmpty {
            out["silindi"] = .string(silindi)
        } else {
            out["silindi"] = .null
        }
        if let mw = molAgirligi {
            out["mol_agirligi"] = .number(mw)
        }
        return out
    }

    // MARK: - Static Parsing Helpers

    public static func metin(_ deger: JSONValue?) -> String {
        guard let deger = deger, !deger.isNull else { return "" }
        return deger.stringValue ?? ""
    }

    public static func sayi(_ deger: JSONValue?, varsayilan: Double = 0.0) -> Double {
        guard let deger = deger, !deger.isNull else { return varsayilan }
        if let d = deger.doubleValue, d.isFinite {
            return d
        }
        return varsayilan
    }

    public static func liste(_ deger: JSONValue?) -> [String] {
        guard let deger = deger, !deger.isNull else { return [] }
        switch deger {
        case .string(let s):
            let trimmed = s.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? [] : [trimmed]
        case .array(let arr):
            var seen = Set<String>()
            var result: [String] = []
            for item in arr {
                let s = (item.stringValue ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !s.isEmpty && seen.insert(s).inserted {
                    result.append(s)
                }
            }
            return result
        default:
            return []
        }
    }

    public static func from(_ kayit: [String: JSONValue]) -> EnvanterKayit {
        let kapsamStr = metin(kayit["kapsam"]).trimmingCharacters(in: .whitespacesAndNewlines)
        let silindiStr = metin(kayit["silindi"]).trimmingCharacters(in: .whitespacesAndNewlines)
        let mwVal: Double? = (kayit["mol_agirligi"] ?? kayit["mw"] ?? kayit["molecular_weight"])?.doubleValue
        return EnvanterKayit(
            ham: kayit,
            eid: metin(kayit["eid"]).trimmingCharacters(in: .whitespacesAndNewlines),
            ad: metin(kayit["ad"]).trimmingCharacters(in: .whitespacesAndNewlines),
            miktar: sayi(kayit["miktar"]),
            birim: metin(kayit["birim"]).trimmingCharacters(in: .whitespacesAndNewlines),
            skt: metin(kayit["skt"]).trimmingCharacters(in: .whitespacesAndNewlines),
            saklamaKosulu: metin(kayit["saklama_kosulu"]).trimmingCharacters(in: .whitespacesAndNewlines),
            lokasyon: metin(kayit["lokasyon"]).trimmingCharacters(in: .whitespacesAndNewlines),
            uyariEsigi: sayi(kayit["uyari_esigi"]),
            notlar: metin(kayit["notlar"]),
            tarih: metin(kayit["tarih"]).trimmingCharacters(in: .whitespacesAndNewlines),
            kapsam: kapsamStr.isEmpty ? kapsamProje : kapsamStr,
            sahip: metin(kayit["sahip"]).trimmingCharacters(in: .whitespacesAndNewlines),
            projeIds: liste(kayit["proje_ids"]),
            bagliProjeler: liste(kayit["bagli_projeler"]),
            olusturma: metin(kayit["olusturma"]),
            guncelleme: metin(kayit["guncelleme"]),
            kaynak: metin(kayit["kaynak"]),
            silindi: silindiStr.isEmpty ? nil : silindiStr,
            molAgirligi: mwVal
        )
    }

    /// `Ingredient.inventoryId` -> store kaydı. Id önce 32-hex'e çevrilir
    /// (migration `InventoryItem.id` tirelerini atar), bulunamazsa ada göre aranır.
    public static func bul(kayitlar: [EnvanterKayit], envId: String?, ad: String) -> EnvanterKayit? {
        let hamId = envId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !hamId.isEmpty {
            let hex = hamId.replacingOccurrences(of: "-", with: "")
            if let hit = kayitlar.first(where: { $0.eid == hamId || $0.eid == hex }) {
                return hit
            }
        }
        let hedefAd = ad.trimmingCharacters(in: .whitespacesAndNewlines)
        if hedefAd.isEmpty { return nil }
        return kayitlar.first(where: { $0.ad.caseInsensitiveCompare(hedefAd) == .orderedSame })
    }
}

public typealias InventoryKayit = EnvanterKayit
