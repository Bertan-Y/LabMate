import Foundation

/// Proje kökünden okunan `envanter_paylasim` referansı.
/// Android `EnvanterPaylasimRef` 1:1 portu (Faz 20 / FD-2).
public struct EnvanterPaylasimRef: Sendable, Equatable, Hashable {
    /// Sahip proje id'si — masaüstündeki `p["id"]` karşılığı (boşsa ref kullanılmaz).
    public let pid: String
    /// `lab_klasor_id` — `kapsam = "lab"` içeriğinin yazıldığı Drive klasörü.
    public let labKlasorId: String
    /// `proje_klasor_id` — `<pid>` içeriğinin yazıldığı Drive klasörü.
    public let projeKlasorId: String
    /// `envanter_kok_id` — `envanter` kök klasörü; kendi hedef araması için yedek.
    public let envanterKokId: String

    public init(
        pid: String,
        labKlasorId: String = "",
        projeKlasorId: String = "",
        envanterKokId: String = ""
    ) {
        self.pid = pid
        self.labKlasorId = labKlasorId
        self.projeKlasorId = projeKlasorId
        self.envanterKokId = envanterKokId
    }
}

/// Drive klasörü ↔ yerel envanter hedefi eşleşmesi.
///
/// `yerelHedef` masaüstü `hedef` değeridir: `"lab"` (kapsam lab) veya bir proje
/// pid'i; karşılığı dosya `ENV_ROOT/<lab | projeler/<pid>>/envanter.json`.
/// `klasorId` hedefin Drive klasör kimliğidir (push'ta parent, pull'da kaynak).
public struct EnvanterDriveHedef: Sendable, Equatable, Hashable {
    public let klasorId: String
    public let yerelHedef: String

    public init(klasorId: String, yerelHedef: String) {
        self.klasorId = klasorId
        self.yerelHedef = yerelHedef
    }
}

/// Envanter Drive hedef seçimi — Faz 20 (FD-2).
///
/// Masaüstü `p["envanter_paylasim"]` referansı (`share.py:500-504`, join ile
/// `envanter_ref.json`'dan yazılır) Android'in bileşen modelinde alan olarak
/// yoktur; proje kökü bilinmeyen alan olarak korunduğu için proje JSON'undan
/// okunur ve Drive hedefi olarak kullanılır.
///
/// Kaynak portları:
/// - `core/backend_web.py:592-606` `_env_paylasim_refleri`
/// - `core/backend_web.py:608-620` `_env_paylasim_hedefleri`
/// - `core/backend_web.py:730-778` `_env_remote_yukle` (plan + `gorulen` dedup)
/// - `core/backend_web.py:622-661` `_env_remote_hedefleri` (çekme kaynakları)
///
/// Bu enum saftır: ağ/Drive bağımlılığı yoktur; yalnızca hedef listesi üretir.
public enum EnvanterDriveHedefleri: Sendable {

    /// Proje JSON kökü anahtarı (`share.py:500`).
    public static let ALAN = "envanter_paylasim"

    /// `lab_klasor_id` anahtar adı.
    public static let LAB_KLASOR = "lab_klasor_id"

    /// `proje_klasor_id` anahtar adı.
    public static let PROJE_KLASOR = "proje_klasor_id"

    /// `envanter_kok_id` anahtar adı.
    public static let KOK_KLASOR = "envanter_kok_id"

    /// Proje JSON metninden `envanter_paylasim` referansını okur.
    ///
    /// Bozuk JSON, alan yokluğu veya **boş pid** durumunda `nil` döner
    /// (masaüstü `_env_paylasim_refleri` içindeki `if pid:` kapısı).
    public static func refOku(projeJson: String, pid: String) -> EnvanterPaylasimRef? {
        guard let data = projeJson.data(using: .utf8) else { return nil }
        guard let kok = try? JSONValue.parseObject(from: data) else { return nil }
        return refOku(eleman: kok[ALAN], pid: pid)
    }

    /// `envanter_paylasim` elemanından (varsa) referansı çıkarır.
    ///
    /// Üç klasör id'si de boş/bilinmiyorsa kullanılacak hedef yoktur → `nil`.
    public static func refOku(eleman: JSONValue?, pid: String) -> EnvanterPaylasimRef? {
        let hedefPid = pid.trimmingCharacters(in: .whitespacesAndNewlines)
        if hedefPid.isEmpty { return nil }
        guard let o = eleman?.objectValue else { return nil }
        let ref = EnvanterPaylasimRef(
            pid: hedefPid,
            labKlasorId: metin(o, LAB_KLASOR),
            projeKlasorId: metin(o, PROJE_KLASOR),
            envanterKokId: metin(o, KOK_KLASOR)
        )
        if ref.labKlasorId.isEmpty && ref.projeKlasorId.isEmpty && ref.envanterKokId.isEmpty {
            return nil
        }
        return ref
    }

    /// Masaüstü `_env_paylasim_hedefleri()` (`backend_web.py:608-620`) portu:
    /// `lab_klasor_id` → yerel `lab` hedefi, `proje_klasor_id` → yerel `<pid>`
    /// hedefi. Klasör id'leri tüm projeler arasında **tekildir** (masadaki
    /// `gorulen` kümesi); aynı klasör ikinci kez eklenmez.
    ///
    /// Sıra: ref sırasıyla önce lab, sonra proje hedefi ("ilk görülen klasör kazanır").
    /// `envanter_kok_id` dosya parent'ı olarak kullanılmaz; yalnızca `kokIdleri` ile döner.
    public static func paylasimHedefleri(
        refler: [EnvanterPaylasimRef]
    ) -> [EnvanterDriveHedef] {
        var sonuc: [EnvanterDriveHedef] = []
        sonuc.reserveCapacity(refler.count * 2)
        var gorulen = Set<String>()
        gorulen.reserveCapacity(refler.count * 2)
        for ref in refler {
            if ref.pid.isEmpty { continue }
            let lab = ref.labKlasorId
            if !lab.isEmpty && gorulen.insert(lab).inserted {
                sonuc.append(EnvanterDriveHedef(klasorId: lab, yerelHedef: EnvanterKayit.kapsamLab))
            }
            let proje = ref.projeKlasorId
            if !proje.isEmpty && gorulen.insert(proje).inserted {
                sonuc.append(EnvanterDriveHedef(klasorId: proje, yerelHedef: ref.pid))
            }
        }
        return sonuc
    }

    /// `envanter_kok_id` adayları (ilk geçen önce): kendi `envanter` klasörü
    /// bulunamadığında kendi hedef ağacının bakılacağı klasör.
    ///
    /// Kotlin `ifBlank { null }` semantiği: yalnızca tamamen boş/boşluk olan
    /// değerler atlanır; boş olmayan değer kırpılmadan, ilk görülme sırasıyla döner.
    public static func kokIdleri(refler: [EnvanterPaylasimRef]) -> [String] {
        var sonuc: [String] = []
        var gorulen = Set<String>()
        for ref in refler {
            let deger = ref.envanterKokId
            if deger.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { continue }
            if gorulen.insert(deger).inserted {
                sonuc.append(deger)
            }
        }
        return sonuc
    }

    /// Masaüstü `_env_remote_yukle` `gorulen` dedup'u (`:767-770`) portu:
    /// **önce kendi** hedefler, sonra paylaşım hedefleri; aynı Drive klasörüne
    /// ikinci yazım yapılmaz (**ilk hedef kazanır**).
    ///
    /// Android `LinkedHashMap<String, String>` dönüşünün sıralı Swift karşılığıdır:
    /// dönen dizi, eklendiği sırayla benzersiz `(klasorId → yerelHedef)` çiftlerini
    /// taşır. İçerik çağıran tarafından hedefe göre okunur; içeriği olmayan hedefler
    /// çağıran tarafından öne filtrelenir (masaüstü `icerik is None: continue`).
    public static func pushPlani(
        kendi: [EnvanterDriveHedef],
        paylasim: [EnvanterDriveHedef]
    ) -> [EnvanterDriveHedef] {
        var plan: [EnvanterDriveHedef] = []
        plan.reserveCapacity(kendi.count + paylasim.count)
        var gorulen = Set<String>()
        gorulen.reserveCapacity(kendi.count + paylasim.count)
        for hedef in kendi {
            if gorulen.insert(hedef.klasorId).inserted {
                plan.append(hedef)
            }
        }
        for hedef in paylasim {
            if gorulen.insert(hedef.klasorId).inserted {
                plan.append(hedef)
            }
        }
        return plan
    }

    /// Kotlin `o.get(anahtar)?.takeIf { it.isJsonPrimitive }?.asString?.trim() ?: ""`.
    private static func metin(_ o: [String: JSONValue], _ anahtar: String) -> String {
        guard let deger = o[anahtar] else { return "" }
        let ham: String
        switch deger {
        case .string(let s):
            ham = s
        case .number:
            ham = deger.stringValue ?? ""
        case .bool(let b):
            ham = b ? "true" : "false"
        case .null, .array, .object:
            return ""
        }
        return ham.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
