import Foundation
import CryptoKit

/// Drive proje birleştirme yardımcıları — Android `DriveMerge.kt` 1:1 portu.
///
/// Saf ve test edilebilirdir; UI yoktur. Tek dosya sistemi erişimi
/// `PathUtil.isUsableLocalPath` içindeki "dosya var mı?" kontrolüdür.
/// `mergeProjectData` yerel (cihaz) ile uzak (Drive) proje JSON'unu birleştirir:
/// - `dosyalar` (silme mezar taşları + yeni kazanan alan doldurma)
/// - `todo_list` / `deleted_todo_ids`
/// - `islem_gecmisi` (SHA-256 içerik anahtarıyla append-only union)
/// - `lab_defteri`, `prosedur_listesi` / `procedures`, `deneyler` / `experiments`,
///   `ornekler` / `samples` (anahtar bazlı union)
///
/// Sıra semantiği: Kotlin `LinkedHashMap` sırası korunur (ilk eklenen anahtar
/// önde kalır; silinip yeniden eklenen sona gider). Dizi elemanlarının sırası
/// Android ile aynıdır. `JSONValue.object` sözlük tabanlı olduğundan nesne
/// **alan** sırası saklanamaz; alan değerleri birebir aynıdır.
public enum DriveMerge: Sendable {

    // MARK: - Sabitler

    private static let LOCAL_MARK_STORAGE_POLICIES: Set<String> = ["FORCE_LOCAL", "LOCAL"]

    private static let LOCAL_MARK_FLAGS: [String] = [
        "yerel", "local", "indir", "download",
        "pin", "pinned", "keep_local", "offline", "is_local",
    ]

    private static let TRUTHY_MARK_VALUES: Set<String> = ["1", "true", "yes", "evet"]

    /// FD-1b (Faz 19): özel birleştirme davranışı olan kök alanlar.
    private static let MERGE_OZEL_ALANLAR: Set<String> = [
        "dosyalar",
        "todo_list",
        "deleted_todo_ids",
        "islem_gecmisi",
        "lab_defteri",
        "prosedur_listesi",
        "procedures",
        "deleted_procedure_ids",
        "deneyler",
        "experiments",
        "ornekler",
        "samples",
    ]

    // MARK: - Sıralı Sözlük (Kotlin LinkedHashMap portu)

    /// Anahtar ekleme sırasını koruyan minimal sözlük.
    /// - Yeni anahtar sona eklenir.
    /// - Var olan anahtarın değeri güncellenir, sırası korunur.
    /// - Silinen anahtar listeden çıkar; yeniden eklenirse sona gider.
    private struct SiraliSozluk<Anahtar: Hashable, Deger> {
        private(set) var anahtarlar: [Anahtar] = []
        private var depo: [Anahtar: Deger] = [:]

        var isEmpty: Bool { anahtarlar.isEmpty }
        var count: Int { anahtarlar.count }

        subscript(key: Anahtar) -> Deger? {
            get { depo[key] }
            set {
                if let newValue {
                    if depo[key] == nil {
                        anahtarlar.append(key)
                    }
                    depo[key] = newValue
                } else {
                    removeValue(forKey: key)
                }
            }
        }

        @discardableResult
        mutating func removeValue(forKey key: Anahtar) -> Deger? {
            guard let old = depo.removeValue(forKey: key) else { return nil }
            anahtarlar.removeAll { $0 == key }
            return old
        }

        var values: [Deger] {
            anahtarlar.compactMap { depo[$0] }
        }
    }

    // MARK: - Gson yardımcıları

    /// Gson `JsonElement` doğruluk değeri karşılığı.
    private static func isTruthy(_ element: JSONValue?) -> Bool {
        guard let element = element else { return false }
        switch element {
        case .null:
            return false
        case .bool(let b):
            return b
        case .number(let n):
            return n != 0.0
        case .string(let s):
            return !s.isEmpty
        case .array(let arr):
            return !arr.isEmpty
        case .object(let obj):
            return !obj.isEmpty
        }
    }

    /// Gson `element.asJsonPrimitive.asString` / `element.toString()` karşılığı.
    private static func elementText(_ element: JSONValue) -> String {
        switch element {
        case .string(let s):
            return s
        case .number:
            return element.stringValue ?? ""
        case .bool(let b):
            return b ? "true" : "false"
        case .null:
            return "null"
        case .array, .object:
            return compactJSON(element)
        }
    }

    /// `JSONValue.object` sözlük sırası taşımadığından deterministik (sıralı anahtar)
    /// kompakt JSON üretir. Yalnızca ilkel olmayan alanların metne çevrilmesinde kullanılır.
    private static func compactJSON(_ value: JSONValue) -> String {
        switch value {
        case .string(let s):
            return jsonMetinKacis(s)
        case .number(let n):
            if n.isFinite && n.rounded() == n && abs(n) <= 9_007_199_254_740_992.0 {
                return String(Int64(n))
            }
            return String(n)
        case .bool(let b):
            return b ? "true" : "false"
        case .null:
            return "null"
        case .array(let arr):
            return "[" + arr.map { compactJSON($0) }.joined(separator: ",") + "]"
        case .object(let obj):
            let keys = obj.keys.sorted()
            var parts: [String] = []
            parts.reserveCapacity(keys.count)
            for key in keys {
                if let value = obj[key] {
                    parts.append(jsonMetinKacis(key) + ":" + compactJSON(value))
                }
            }
            return "{" + parts.joined(separator: ",") + "}"
        }
    }

    private static func jsonMetinKacis(_ s: String) -> String {
        var out = "\""
        for scalar in s.unicodeScalars {
            let v = scalar.value
            if v == 0x22 {
                out += "\\\""
            } else if v == 0x5C {
                out += "\\\\"
            } else if v == 0x08 {
                out += "\\b"
            } else if v == 0x0C {
                out += "\\f"
            } else if v == 0x0A {
                out += "\\n"
            } else if v == 0x0D {
                out += "\\r"
            } else if v == 0x09 {
                out += "\\t"
            } else if v < 0x20 {
                let hex = String(v, radix: 16, uppercase: false)
                out += "\\u" + String(repeating: "0", count: 4 - hex.count) + hex
            } else {
                out.unicodeScalars.append(scalar)
            }
        }
        out += "\""
        return out
    }

    private static func truthyText(_ obj: [String: JSONValue], _ key: String) -> String? {
        guard let element = obj[key], isTruthy(element) else { return nil }
        return elementText(element)
    }

    private static func isEmptyTextField(_ element: JSONValue?) -> Bool {
        guard let element = element else { return true }
        switch element {
        case .null:
            return true
        case .string(let s):
            return s.isEmpty
        default:
            return false
        }
    }

    private static func isEmptyScalarField(_ element: JSONValue?) -> Bool {
        guard let element = element else { return true }
        switch element {
        case .null:
            return true
        case .string(let s):
            return s.isEmpty
        case .array(let arr):
            return arr.isEmpty
        case .object(let obj):
            return obj.isEmpty
        case .bool, .number:
            return false
        }
    }

    private static func appendStrings(_ element: JSONValue?, _ target: inout [String]) {
        guard let array = element?.arrayValue else { return }
        for item in array {
            target.append(elementText(item))
        }
    }

    // MARK: - Dosya girdileri (`dosyalar`)

    /// Dosya girdisi anahtarı: `id` → `drive_id` → `parent + "\0" + name`.
    public static func fileEntryKey(entry: JSONValue?) -> String? {
        guard let obj = entry?.objectValue else { return nil }
        if let id = truthyText(obj, "id") { return id }
        if let driveId = truthyText(obj, "drive_id") { return driveId }
        guard let name = truthyText(obj, "name") else { return nil }
        let parent = truthyText(obj, "parent") ?? ""
        return parent + "\u{0000}" + name
    }

    /// Dosya listelerini birleştirir.
    ///
    /// - Yerel mezar taşları (`deleted` / `is_deleted` doğru) atlanır.
    /// - Uzak mezar taşları (bayrak veya `deletedIds`) aynı anahtarlı yerel kaydı siler.
    /// - Aynı anahtarda mevcut kaydın boş/eksik alanları gelen kayıttan doldurulur;
    ///   dolu alanlar korunur (yerel kazanır).
    public static func mergeFileEntries(
        localEntries: [JSONValue]?,
        remoteEntries: [JSONValue]?,
        deletedIds: [String]? = nil
    ) -> [JSONValue] {
        let deleted = Set(deletedIds ?? [])
        var merged = SiraliSozluk<String, [String: JSONValue]>()

        func add(_ entry: [String: JSONValue]) {
            guard let key = fileEntryKey(entry: .object(entry)) else { return }
            if deleted.contains(key) { return }
            if let current = merged[key] {
                var updated = current
                for (field, value) in entry {
                    if updated[field] == nil || isEmptyTextField(updated[field]) {
                        updated[field] = value
                    }
                }
                merged[key] = updated
            } else {
                merged[key] = entry
            }
        }

        localEntries?.forEach { element in
            guard let entry = element.objectValue else { return }
            if isTruthy(entry["deleted"]) || isTruthy(entry["is_deleted"]) { return }
            add(entry)
        }

        remoteEntries?.forEach { element in
            guard let entry = element.objectValue else { return }
            let key = fileEntryKey(entry: .object(entry))
            let silinmis = isTruthy(entry["deleted"]) || isTruthy(entry["is_deleted"])
            let anahtarSilinmis = key.map { deleted.contains($0) } ?? false
            if silinmis || anahtarSilinmis {
                if let key = key {
                    merged.removeValue(forKey: key)
                }
                return
            }
            add(entry)
        }

        return merged.values.map { .object($0) }
    }

    /// Projelerin `_deleted_file_ids` ve `deleted_file_ids` dizilerini sırayla toplar
    /// (yinelenenler korunur; Kotlin `appendStrings` portu).
    public static func collectDeletedIds(_ projects: [String: JSONValue]?...) -> [String] {
        var ids: [String] = []
        for project in projects {
            appendStrings(project?["_deleted_file_ids"], &ids)
            appendStrings(project?["deleted_file_ids"], &ids)
        }
        return ids
    }

    // MARK: - Todo listeleri (`todo_list`)

    /// Todo girdisi anahtarı: `id` (null/boş string → nil).
    public static func todoEntryKey(entry: JSONValue?) -> String? {
        guard let obj = entry?.objectValue else { return nil }
        guard let id = obj["id"], !id.isNull else { return nil }
        switch id {
        case .string(let s):
            return s.isEmpty ? nil : s
        case .number, .bool:
            return elementText(id)
        case .array, .object:
            return compactJSON(id)
        case .null:
            return nil
        }
    }

    /// `updated_at` sayısal değeri (bool → 1/0, sayı → değer, string → Double).
    public static func todoUpdatedAt(entry: JSONValue?) -> Double {
        guard let obj = entry?.objectValue, let value = obj["updated_at"] else { return 0.0 }
        switch value {
        case .null:
            return 0.0
        case .bool(let b):
            return b ? 1.0 : 0.0
        case .number(let n):
            return n
        case .string(let s):
            return Double(s) ?? 0.0
        case .array, .object:
            return 0.0
        }
    }

    /// Projelerin `deleted_todo_ids` dizilerini sırayla, yinelenenleri atarak toplar.
    public static func collectDeletedTodoIds(_ projects: [String: JSONValue]?...) -> [String] {
        var ids: [String] = []
        var seen = Set<String>()
        for project in projects {
            guard let array = project?["deleted_todo_ids"]?.arrayValue else { continue }
            for item in array {
                let id = elementText(item)
                if seen.insert(id).inserted {
                    ids.append(id)
                }
            }
        }
        return ids
    }

    /// Todo listelerini birleştirir: mezar taşları atılır, aynı anahtarda daha yeni
    /// `updated_at` (sıkı `>`) kazanır; eşitlikte ilk görülen (taban) korunur.
    /// Anahtarsız (anonim) girdiler sırayla sona eklenir.
    public static func mergeTodoLists(
        baseEntries: [JSONValue]?,
        otherEntries: [JSONValue]?,
        deletedIds: [String]? = nil
    ) -> [JSONValue] {
        let deleted = Set(deletedIds ?? [])
        var merged = SiraliSozluk<String, [String: JSONValue]>()
        var anonim: [JSONValue] = []

        func take(_ element: JSONValue) {
            guard let entry = element.objectValue else { return }
            guard let key = todoEntryKey(entry: element) else {
                anonim.append(.object(entry))
                return
            }
            if deleted.contains(key) { return }
            if let current = merged[key] {
                if todoUpdatedAt(entry: element) > todoUpdatedAt(entry: .object(current)) {
                    merged[key] = entry
                }
            } else {
                merged[key] = entry
            }
        }

        baseEntries?.forEach { take($0) }
        otherEntries?.forEach { take($0) }

        var result = merged.values.map { JSONValue.object($0) }
        result.append(contentsOf: anonim)
        return result
    }

    // MARK: - Prosedür listeleri (`prosedur_listesi` / `procedures`)

    /// `deleted_procedure_ids` dizilerini kırpılmış, boş olmayan, yinelenmeyen
    /// biçimde sırayla toplar.
    public static func collectDeletedProcedureIds(_ projects: [String: JSONValue]?...) -> [String] {
        var ids: [String] = []
        var seen = Set<String>()
        for project in projects {
            guard let array = project?["deleted_procedure_ids"]?.arrayValue else { continue }
            for item in array {
                let id = elementText(item).trimmingCharacters(in: .whitespacesAndNewlines)
                if !id.isEmpty && seen.insert(id).inserted {
                    ids.append(id)
                }
            }
        }
        return ids
    }

    /// Prosedür listelerini birleştirir.
    ///
    /// Eşleşme: kimlik (kırpılmış, büyük/küçük harf duyarlı) veya ad (kırpılmış,
    /// küçük harfe çevrilmiş). Silinen kimlik/adlar atılır. Diğer taraftaki
    /// (`isBase == false`) kayıt daha yeni ve `updated_at > 0` ise kazanır ve
    /// eksik/boş skaler alanlar eski kayıttan tamamlanır.
    public static func mergeProcedureLists(
        baseEntries: [JSONValue]?,
        otherEntries: [JSONValue]?,
        deletedIds: [String]? = nil
    ) -> [JSONValue] {
        let deleted: Set<String> = Set((deletedIds ?? []).map {
            $0.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        })
        var merged: [[String: JSONValue]] = []

        func isDeleted(_ obj: [String: JSONValue]) -> Bool {
            let id = truthyText(obj, "id")?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let ad = truthyText(obj, "ad")?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if let id = id, deleted.contains(id) { return true }
            if let ad = ad, deleted.contains(ad) { return true }
            return false
        }

        func findMatch(_ obj: [String: JSONValue]) -> Int? {
            let id = truthyText(obj, "id")?.trimmingCharacters(in: .whitespacesAndNewlines)
            let ad = truthyText(obj, "ad")?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            for i in merged.indices {
                let cur = merged[i]
                let curId = truthyText(cur, "id")?.trimmingCharacters(in: .whitespacesAndNewlines)
                let curAd = truthyText(cur, "ad")?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if let id = id, !id.isEmpty, let curId = curId, !curId.isEmpty, id == curId {
                    return i
                }
                if let ad = ad, !ad.isEmpty, let curAd = curAd, !curAd.isEmpty, ad == curAd {
                    return i
                }
            }
            return nil
        }

        func take(_ element: JSONValue, isBase: Bool) {
            guard let entry = element.objectValue else { return }
            if isDeleted(entry) { return }
            if let idx = findMatch(entry) {
                let current = merged[idx]
                let entryTs = todoUpdatedAt(entry: element)
                let currTs = todoUpdatedAt(entry: .object(current))
                if !isBase && entryTs > currTs && entryTs > 0.0 {
                    var updated = entry
                    for (f, v) in current {
                        if updated[f] == nil || isEmptyScalarField(updated[f]) {
                            updated[f] = v
                        }
                    }
                    merged[idx] = updated
                } else {
                    var currentCopy = current
                    for (f, v) in entry {
                        if currentCopy[f] == nil || isEmptyScalarField(currentCopy[f]) {
                            currentCopy[f] = v
                        }
                    }
                    merged[idx] = currentCopy
                }
            } else {
                merged.append(entry)
            }
        }

        baseEntries?.forEach { take($0, isBase: true) }
        otherEntries?.forEach { take($0, isBase: false) }

        return merged.map { .object($0) }
    }

    // MARK: - İşlem geçmişi (`islem_gecmisi`) — FD-1b

    /// Audit girdisi anahtarı: `currentHash` varsa o; yoksa
    /// `sha256(tarih + action + detay)` onaltılık (küçük harf) özeti.
    public static func islemGecmisiEntryKey(entry: JSONValue?) -> String? {
        guard let obj = entry?.objectValue else { return nil }
        if let hash = truthyText(obj, "currentHash") { return hash }
        guard let tarih = truthyText(obj, "tarih") else { return nil }
        let ham = tarih + (truthyText(obj, "action") ?? "") + (truthyText(obj, "detay") ?? "")
        return sha256Hex(ham)
    }

    /// Append-only denetim zinciri union'ı: taban önce, yalnızca diğer tarafta
    /// olan kayıtlar sona eklenir; ilk görülen anahtar kazanır.
    public static func mergeIslemGecmisi(
        baseEntries: [JSONValue]?,
        otherEntries: [JSONValue]?
    ) -> [JSONValue] {
        var merged = SiraliSozluk<String, [String: JSONValue]>()

        func take(_ element: JSONValue) {
            guard let entry = element.objectValue else { return }
            guard let key = islemGecmisiEntryKey(entry: element) else { return }
            if merged[key] == nil {
                merged[key] = entry
            }
        }

        baseEntries?.forEach { take($0) }
        otherEntries?.forEach { take($0) }
        return merged.values.map { .object($0) }
    }

    private static func sha256Hex(_ text: String) -> String {
        let digest = SHA256.hash(data: Data(text.utf8))
        var out = ""
        out.reserveCapacity(SHA256.byteCount * 2)
        for byte in digest {
            let hex = String(byte, radix: 16, uppercase: false)
            if hex.count == 1 {
                out.append("0")
            }
            out.append(hex)
        }
        return out
    }

    // MARK: - Anahtar bazlı nesne dizisi birleştirme

    /// `lab_defteri`, `deneyler`, `ornekler` gibi iç listelerde anahtar bazlı union.
    /// - Anahtarsız (nil/boş) elemanlar sırayla sona eklenir.
    /// - Aynı anahtarda `other` (isBase == false) `updated_at` daha yeni ve > 0 ise
    ///   kazanır; eksik/boş skaler alanlar tabandan doldurulur.
    /// - Aksi halde taban korunur; eksik/boş skaler alanlar `other`'dan tamamlanır.
    public static func mergeObjectArrayByKey(
        baseEntries: [JSONValue]?,
        otherEntries: [JSONValue]?,
        keyExtractor: ([String: JSONValue]) -> String?
    ) -> [JSONValue] {
        var merged = SiraliSozluk<String, [String: JSONValue]>()
        var anonim: [JSONValue] = []

        func take(_ element: JSONValue, isBase: Bool) {
            guard let entry = element.objectValue else { return }
            guard let key = keyExtractor(entry), !key.isEmpty else {
                anonim.append(.object(entry))
                return
            }
            if let current = merged[key] {
                let entryTs = todoUpdatedAt(entry: element)
                let currTs = todoUpdatedAt(entry: .object(current))
                if !isBase && entryTs > currTs && entryTs > 0.0 {
                    var updated = entry
                    for (f, v) in current {
                        if updated[f] == nil || isEmptyScalarField(updated[f]) {
                            updated[f] = v
                        }
                    }
                    merged[key] = updated
                } else {
                    var currentCopy = current
                    for (f, v) in entry {
                        if currentCopy[f] == nil || isEmptyScalarField(currentCopy[f]) {
                            currentCopy[f] = v
                        }
                    }
                    merged[key] = currentCopy
                }
            } else {
                merged[key] = entry
            }
        }

        baseEntries?.forEach { take($0, isBase: true) }
        otherEntries?.forEach { take($0, isBase: false) }

        var result = merged.values.map { JSONValue.object($0) }
        result.append(contentsOf: anonim)
        return result
    }

    // MARK: - Proje verisi birleştirme

    /// Proje JSON nesnelerini birleştirir (Android `mergeProjectData` 1:1).
    ///
    /// - `base` yerel/mevcut taraf, `other` uzak taraftır; eşitlikte `base` kazanır.
    /// - Özel alanlar dışındaki alanlar `base`'te yoksa veya boş skaler ise `other`'dan alınır.
    /// - `dosyalar`, `todo_list`, `deleted_todo_ids`, `islem_gecmisi`, `lab_defteri`,
    ///   `prosedur_listesi`/`procedures`, `deneyler`/`experiments`, `ornekler`/`samples`
    ///   özel birleştirme kurallarına tabidir.
    public static func mergeProjectData(
        base: [String: JSONValue]?,
        other: [String: JSONValue]?,
        uploadsDir: String? = nil
    ) -> [String: JSONValue] {
        let baseObj = base ?? [:]
        let otherObj = other ?? [:]
        var merged = baseObj

        // Diğer taraftaki sıradan alanlar: taban eksik/boş skaler ise kopyala.
        for key in otherObj.keys.sorted() {
            if MERGE_OZEL_ALANLAR.contains(key) { continue }
            guard let value = otherObj[key] else { continue }
            if merged[key] == nil || isEmptyScalarField(merged[key]) {
                merged[key] = value
            }
        }

        // dosyalar
        let deletedFileIds = collectDeletedIds(Optional(baseObj), Optional(otherObj))
        var dosyalar = mergeFileEntries(
            localEntries: baseObj["dosyalar"]?.arrayValue,
            remoteEntries: otherObj["dosyalar"]?.arrayValue,
            deletedIds: deletedFileIds
        )
        dosyalar = sanitizeForeignFilePaths(entries: dosyalar, uploadsDir: uploadsDir)
        merged["dosyalar"] = .array(dosyalar)

        // todo_list + deleted_todo_ids
        let deletedTodoIds = collectDeletedTodoIds(Optional(baseObj), Optional(otherObj))
        merged["deleted_todo_ids"] = .array(deletedTodoIds.map { .string($0) })

        let todoList = mergeTodoLists(
            baseEntries: baseObj["todo_list"]?.arrayValue,
            otherEntries: otherObj["todo_list"]?.arrayValue,
            deletedIds: deletedTodoIds
        )
        merged["todo_list"] = .array(todoList)

        // islem_gecmisi (alan hiç yoksa dokunulmaz)
        let gecmisBase = baseObj["islem_gecmisi"]?.arrayValue
        let gecmisOther = otherObj["islem_gecmisi"]?.arrayValue
        if gecmisBase != nil || gecmisOther != nil {
            merged["islem_gecmisi"] = .array(mergeIslemGecmisi(baseEntries: gecmisBase, otherEntries: gecmisOther))
        }

        // lab_defteri union (eski lab_notebook yedek)
        let defterBase = baseObj["lab_defteri"]?.arrayValue ?? baseObj["lab_notebook"]?.arrayValue
        let defterOther = otherObj["lab_defteri"]?.arrayValue ?? otherObj["lab_notebook"]?.arrayValue
        if defterBase != nil || defterOther != nil {
            merged["lab_defteri"] = .array(mergeObjectArrayByKey(
                baseEntries: defterBase,
                otherEntries: defterOther
            ) { o in
                truthyText(o, "id") ?? truthyText(o, "tarih") ?? truthyText(o, "timestamp")
            })
        }

        // deleted_procedure_ids tombstone union (yalnızca kaynakta varsa)
        let deletedProcIds = collectDeletedProcedureIds(Optional(baseObj), Optional(otherObj))
        if baseObj["deleted_procedure_ids"] != nil
            || otherObj["deleted_procedure_ids"] != nil
            || !deletedProcIds.isEmpty
        {
            merged["deleted_procedure_ids"] = .array(deletedProcIds.map { .string($0) })
        }

        // prosedur_listesi / procedures union
        let prosBase = baseObj["prosedur_listesi"]?.arrayValue ?? baseObj["procedures"]?.arrayValue
        let prosOther = otherObj["prosedur_listesi"]?.arrayValue ?? otherObj["procedures"]?.arrayValue
        if prosBase != nil || prosOther != nil {
            let birlesikProsedurler = mergeProcedureLists(
                baseEntries: prosBase,
                otherEntries: prosOther,
                deletedIds: deletedProcIds
            )
            if baseObj["prosedur_listesi"] != nil
                || otherObj["prosedur_listesi"] != nil
                || baseObj["procedures"] == nil
            {
                merged["prosedur_listesi"] = .array(birlesikProsedurler)
            }
            if baseObj["procedures"] != nil || otherObj["procedures"] != nil {
                merged["procedures"] = .array(birlesikProsedurler)
            }
        }

        // deneyler / experiments union
        let deneyBase = baseObj["deneyler"]?.arrayValue ?? baseObj["experiments"]?.arrayValue
        let deneyOther = otherObj["deneyler"]?.arrayValue ?? otherObj["experiments"]?.arrayValue
        if deneyBase != nil || deneyOther != nil {
            let birlesikDeneyler = mergeObjectArrayByKey(
                baseEntries: deneyBase,
                otherEntries: deneyOther
            ) { o in
                truthyText(o, "id") ?? truthyText(o, "ad")
            }
            if baseObj["deneyler"] != nil || otherObj["deneyler"] != nil {
                merged["deneyler"] = .array(birlesikDeneyler)
            }
            if baseObj["experiments"] != nil || otherObj["experiments"] != nil {
                merged["experiments"] = .array(birlesikDeneyler)
            }
        }

        // ornekler / samples union
        let ornekBase = baseObj["ornekler"]?.arrayValue ?? baseObj["samples"]?.arrayValue
        let ornekOther = otherObj["ornekler"]?.arrayValue ?? otherObj["samples"]?.arrayValue
        if ornekBase != nil || ornekOther != nil {
            let birlesikOrnekler = mergeObjectArrayByKey(
                baseEntries: ornekBase,
                otherEntries: ornekOther
            ) { o in
                truthyText(o, "id") ?? truthyText(o, "kod") ?? truthyText(o, "sample_code")
            }
            if baseObj["ornekler"] != nil || otherObj["ornekler"] != nil {
                merged["ornekler"] = .array(birlesikOrnekler)
            }
            if baseObj["samples"] != nil || otherObj["samples"] != nil {
                merged["samples"] = .array(birlesikOrnekler)
            }
        }

        return merged
    }

    // MARK: - Yabancı dosya yolları temizleme

    /// `dosyalar` içindeki Drive'a ait (yerelde kullanılamayan) yolları güvenli
    /// yerel önbellek hedefine çevirir. Klasör girdileri ve kullanılabilir yerel
    /// yollar korunur. `uploadsDir` nil/boşsa dizi dokunulmadan döner.
    public static func sanitizeForeignFilePaths(
        entries: [JSONValue],
        uploadsDir: String?
    ) -> [JSONValue] {
        guard !entries.isEmpty, let uploadsDir = uploadsDir, !uploadsDir.isEmpty else {
            return entries
        }
        var result = entries
        for index in result.indices {
            guard let entry = result[index].objectValue else { continue }
            var updated = entry
            if let type = updated["type"], case .string(let typeStr) = type, typeStr == "folder" {
                continue
            }
            let path: String
            if let pathElement = updated["path"], isTruthy(pathElement) {
                path = elementText(pathElement)
            } else {
                path = ""
            }
            if PathUtil.isUsableLocalPath(path) { continue }
            let name: String
            if let nameElement = updated["name"], isTruthy(nameElement) {
                name = elementText(nameElement)
            } else {
                name = "dosya"
            }
            updated["path"] = .string(PathUtil.localCacheTarget(
                path: path,
                name: name,
                uploadsDir: uploadsDir
            ))
            result[index] = .object(updated)
        }
        return result
    }

    // MARK: - Drive zaman çözümleme

    /// Drive `modifiedTime` dizesini epoch milisaniyeye çevirir.
    ///
    /// Tolerans: 1-9 haneli kesirli saniye, `Z` (büyük/küçük harf), `t` ayıracı,
    /// ondalık virgül, kenar boşlukları ve `±HH:MM` ofseti (UTC'ye çevrilir).
    /// Okunamayan her girdi `nil` döner; asla fırlatmaz.
    public static func parseDriveTime(iso: String?) -> Int64? {
        guard let iso = iso, !iso.isEmpty else { return nil }
        var temiz = iso.trimmingCharacters(in: .whitespacesAndNewlines)
        temiz = temiz.replacingOccurrences(of: ",", with: ".")
        temiz = temiz.uppercased()
        if temiz.isEmpty { return nil }
        var govde = temiz
        if govde.hasSuffix("Z") {
            _ = govde.removeLast()
        }
        if ofsetDeseniVarMi(govde) {
            var parser = TarihAyristirici(govde)
            guard let alanlar = ortakAlanlariCoz(&parser) else { return nil }
            let arti: UInt32 = 43
            let eksi: UInt32 = 45
            let ikiNokta: UInt32 = 58
            guard parser.index + 6 == parser.scalars.count else { return nil }
            let isaret = parser.scalars[parser.index].value
            guard isaret == arti || isaret == eksi else { return nil }
            parser.index += 1
            guard let saat = parser.rakam(2),
                  parser.beklenen(ikiNokta),
                  let dakika = parser.rakam(2),
                  parser.bitti else {
                return nil
            }
            guard saat <= 18, dakika <= 59 else { return nil }
            let mutlak = Int64(saat) * 3600 + Int64(dakika) * 60
            guard mutlak <= 64800 else { return nil }
            let offset = isaret == eksi ? -mutlak : mutlak
            return epochMilis(
                yil: alanlar.yil,
                ay: alanlar.ay,
                gun: alanlar.gun,
                saat: alanlar.saat,
                dakika: alanlar.dakika,
                saniye: alanlar.saniye,
                milisaniye: alanlar.milisaniye,
                offsetSaniye: offset
            )
        } else {
            var parser = TarihAyristirici(govde)
            guard let alanlar = ortakAlanlariCoz(&parser), parser.bitti else { return nil }
            return epochMilis(
                yil: alanlar.yil,
                ay: alanlar.ay,
                gun: alanlar.gun,
                saat: alanlar.saat,
                dakika: alanlar.dakika,
                saniye: alanlar.saniye,
                milisaniye: alanlar.milisaniye,
                offsetSaniye: 0
            )
        }
    }

    /// Bulut `modifiedTime` dizesi yerel dosya zamanından `toleranceSec` saniyeden
    /// fazla yeni ise `true`. Bulut zamanı çözülemezse `false`; yerel zaman yoksa
    /// (bulut zamanı geçerliyse) `true`.
    public static func needsPull(
        localMtimeMs: Int64?,
        cloudModifiedTime: String?,
        toleranceSec: Double = 10.0
    ) -> Bool {
        guard let cloudMs = parseDriveTime(iso: cloudModifiedTime) else { return false }
        guard let localMtimeMs = localMtimeMs else { return true }
        return (Double(cloudMs) - Double(localMtimeMs)) / 1000.0 > toleranceSec
    }

    /// Dosya girdisinin yerel kopya isteyip istemediğini belirler.
    /// `storage_policy` FORCE_LOCAL/LOCAL → true, FORCE_CLOUD → false; aksi halde
    /// yerel işaret bayraklarına (`yerel`, `local`, `indir`, ...) bakılır.
    public static func wantsLocalCopy(entry: JSONValue?) -> Bool {
        guard let obj = entry?.objectValue else { return false }
        let policyRaw: String
        if let policyElement = obj["storage_policy"], isTruthy(policyElement) {
            policyRaw = elementText(policyElement)
        } else {
            policyRaw = "AUTO"
        }
        let policy = policyRaw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if LOCAL_MARK_STORAGE_POLICIES.contains(policy) { return true }
        if policy == "FORCE_CLOUD" { return false }
        for flag in LOCAL_MARK_FLAGS {
            guard let value = obj[flag] else { continue }
            switch value {
            case .bool(let b):
                if b { return true }
            case .string(let s):
                let norm = s.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if TRUTHY_MARK_VALUES.contains(norm) { return true }
            default:
                continue
            }
        }
        return false
    }

    // MARK: - Tarih ayrıştırma yardımcıları

    private struct TarihAyristirici {
        let scalars: [Unicode.Scalar]
        var index: Int = 0

        init(_ metin: String) {
            self.scalars = Array(metin.unicodeScalars)
        }

        var bitti: Bool { index >= scalars.count }

        mutating func rakam(_ hane: Int) -> Int? {
            guard index + hane <= scalars.count else { return nil }
            var value = 0
            for _ in 0..<hane {
                let v = scalars[index].value
                guard v >= 48 && v <= 57 else { return nil }
                value = value * 10 + Int(v - 48)
                index += 1
            }
            return value
        }

        mutating func beklenen(_ ascii: UInt32) -> Bool {
            guard index < scalars.count, scalars[index].value == ascii else { return false }
            index += 1
            return true
        }
    }

    /// `uuuu-MM-dd'T'HH:mm:ss[.fraction]` (1-9 hane kesir) alanlarını STRICT kurallarla çözer.
    private static func ortakAlanlariCoz(
        _ p: inout TarihAyristirici
    ) -> (yil: Int, ay: Int, gun: Int, saat: Int, dakika: Int, saniye: Int, milisaniye: Int)? {
        let tire: UInt32 = 45
        let buyukT: UInt32 = 84
        let ikiNokta: UInt32 = 58
        let nokta: UInt32 = 46

        guard let yil = p.rakam(4), p.beklenen(tire),
              let ay = p.rakam(2), p.beklenen(tire),
              let gun = p.rakam(2), p.beklenen(buyukT),
              let saat = p.rakam(2), p.beklenen(ikiNokta),
              let dakika = p.rakam(2), p.beklenen(ikiNokta),
              let saniye = p.rakam(2) else {
            return nil
        }

        var milisaniye = 0
        if !p.bitti && p.scalars[p.index].value == nokta {
            p.index += 1
            var hane = 0
            var nanos = 0
            while !p.bitti {
                let v = p.scalars[p.index].value
                guard v >= 48 && v <= 57 else { break }
                guard hane < 9 else { return nil }
                nanos = nanos * 10 + Int(v - 48)
                hane += 1
                p.index += 1
            }
            guard hane >= 1 && hane <= 9 else { return nil }
            var kalan = 9 - hane
            while kalan > 0 {
                nanos *= 10
                kalan -= 1
            }
            milisaniye = nanos / 1_000_000
        }

        guard (1...12).contains(ay),
              (0...23).contains(saat),
              (0...59).contains(dakika),
              (0...59).contains(saniye) else {
            return nil
        }
        guard gun >= 1 && gun <= gunSayisi(yil: yil, ay: ay) else { return nil }
        return (yil: yil, ay: ay, gun: gun, saat: saat, dakika: dakika, saniye: saniye, milisaniye: milisaniye)
    }

    /// `^.*[+-]\\d{2}:\\d{2}$` (Java Regex, `.` satır sonlarını hariç tutar).
    private static func ofsetDeseniVarMi(_ metin: String) -> Bool {
        let scalars = Array(metin.unicodeScalars)
        let n = scalars.count
        guard n >= 6 else { return false }
        let arti: UInt32 = 43
        let eksi: UInt32 = 45
        let ikiNokta: UInt32 = 58
        let isaret = scalars[n - 6].value
        guard isaret == arti || isaret == eksi else { return false }
        func rakamMi(_ v: UInt32) -> Bool { v >= 48 && v <= 57 }
        guard rakamMi(scalars[n - 5].value),
              rakamMi(scalars[n - 4].value),
              scalars[n - 3].value == ikiNokta,
              rakamMi(scalars[n - 2].value),
              rakamMi(scalars[n - 1].value) else {
            return false
        }
        for i in 0..<(n - 6) {
            switch scalars[i].value {
            case 0x0A, 0x0D, 0x85, 0x2028, 0x2029:
                return false
            default:
                break
            }
        }
        return true
    }

    private static func artikYil(_ yil: Int) -> Bool {
        (yil % 4 == 0 && yil % 100 != 0) || yil % 400 == 0
    }

    private static func gunSayisi(yil: Int, ay: Int) -> Int {
        switch ay {
        case 1, 3, 5, 7, 8, 10, 12:
            return 31
        case 4, 6, 9, 11:
            return 30
        case 2:
            return artikYil(yil) ? 29 : 28
        default:
            return 0
        }
    }

    /// 1970-01-01'den itibaren gün sayısı (proleptik Gregoryen).
    private static func epochGun(yil: Int, ay: Int, gun: Int) -> Int64 {
        let duzeltilmisYil = ay <= 2 ? yil - 1 : yil
        let y = Int64(duzeltilmisYil)
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let mp = Int64(ay) + Int64(ay > 2 ? -3 : 9)
        let doy = (153 * mp + 2) / 5 + Int64(gun) - 1
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    private static func epochMilis(
        yil: Int,
        ay: Int,
        gun: Int,
        saat: Int,
        dakika: Int,
        saniye: Int,
        milisaniye: Int,
        offsetSaniye: Int64
    ) -> Int64 {
        let gunler = epochGun(yil: yil, ay: ay, gun: gun)
        let toplamSaniye = gunler * 86400
            + Int64(saat) * 3600
            + Int64(dakika) * 60
            + Int64(saniye)
            - offsetSaniye
        return toplamSaniye * 1000 + Int64(milisaniye)
    }

    // MARK: - PathUtil (Android `PathUtil.kt` portu)

    /// Güvenli yerel yol yardımcıları — Android `PathUtil.kt` portu.
    /// `localCacheTarget` Android'de klasör oluşturur (`mkdirs`); burada saf kalması
    /// için klasör oluşturma çağıran tarafa bırakılmıştır.
    public enum PathUtil: Sendable {

        /// Yol güvenli bir mevcut yerel dosya yolu mu?
        /// Windows sürücü harfi, ters bölü, göreli yol, `..` segmenti ve NUL reddedilir;
        /// ardından yolun mevcut bir normal dosya olması gerekir.
        public static func isUsableLocalPath(_ path: String?) -> Bool {
            guard let path = path, !path.isEmpty else { return false }
            let units = Array(path.utf16)
            if units.count >= 2 && units[1] == 58 {
                if let scalar = Unicode.Scalar(units[0]), scalar.properties.isAlphabetic {
                    return false
                }
            }
            if path.contains("\\") { return false }
            if !path.hasPrefix("/") { return false }
            if path.components(separatedBy: "/").contains("..") {
                return false
            }
            if path.contains("\u{0000}") { return false }
            var isDirectory: ObjCBool = false
            guard FileManager.default.fileExists(atPath: path, isDirectory: &isDirectory) else {
                return false
            }
            return !isDirectory.boolValue
        }

        /// Yerel önbellek hedefi: kullanılabilir yerel yol aynen döner; aksi halde
        /// `uploadsDir` altında güvenli dosya adı üretilir (klasör oluşturulmaz).
        public static func localCacheTarget(
            path: String?,
            name: String?,
            uploadsDir: String
        ) -> String {
            if let path = path, isUsableLocalPath(path) {
                return path
            }
            var base = ""
            if let path = path, !path.isEmpty {
                base = posixBasename(path.replacingOccurrences(of: "\\", with: "/"))
            }
            if base.isEmpty || base == "." || base == ".." || base.contains(":") {
                base = sanitizeName(name ?? "dosya")
            }
            base = sanitizeName(base)
            return birlestirYol(uploadsDir, base)
        }

        /// Dosya adını güvenli hale getirir: `/ \ NUL CR LF TAB` ve `..` → `_`,
        /// baş/son `.`, boşluk, sekme kırpılır, en fazla 240 kod noktası; boşsa `isimsiz`.
        public static func sanitizeName(_ raw: String?) -> String {
            guard let raw = raw, !raw.isEmpty else { return "isimsiz" }
            let scalars = Array(raw.unicodeScalars)
            var replaced = ""
            var i = 0
            while i < scalars.count {
                let v = scalars[i].value
                if v == 0x2F || v == 0x5C || v == 0x00 || v == 0x0D || v == 0x0A || v == 0x09 {
                    replaced.append("_")
                    i += 1
                } else if v == 0x2E && i + 1 < scalars.count && scalars[i + 1].value == 0x2E {
                    replaced.append("_")
                    i += 2
                } else {
                    replaced.unicodeScalars.append(scalars[i])
                    i += 1
                }
            }
            var name = replaced.trimmingCharacters(in: CharacterSet(charactersIn: ". \t"))
            if name.unicodeScalars.count > 240 {
                var truncated = ""
                for scalar in name.unicodeScalars.prefix(240) {
                    truncated.unicodeScalars.append(scalar)
                }
                name = truncated
            }
            return name.isEmpty ? "isimsiz" : name
        }

        private static func posixBasename(_ path: String) -> String {
            guard let idx = path.lastIndex(of: "/") else { return path }
            return String(path[path.index(after: idx)...])
        }

        /// Java `File(parent, child).path` karşılığı (basit birleştirme).
        private static func birlestirYol(_ parent: String, _ child: String) -> String {
            if parent.isEmpty { return child }
            if parent == "/" { return "/" + child }
            if parent.hasSuffix("/") { return parent + child }
            return parent + "/" + child
        }
    }
}
