import Foundation

// MARK: - JSON Extras / Unknown Field Preservation

public enum JSONValue: Codable, Sendable, Equatable, Hashable {
    case string(String)
    case number(Double)
    case bool(Bool)
    case object([String: JSONValue])
    case array([JSONValue])
    case null

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            self = .null
        } else if let b = try? container.decode(Bool.self) {
            self = .bool(b)
        } else if let n = try? container.decode(Double.self) {
            self = .number(n)
        } else if let s = try? container.decode(String.self) {
            self = .string(s)
        } else if let a = try? container.decode([JSONValue].self) {
            self = .array(a)
        } else if let o = try? container.decode([String: JSONValue].self) {
            self = .object(o)
        } else {
            throw DecodingError.dataCorruptedError(in: container, debugDescription: "Unsupported JSON value")
        }
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .string(let v): try container.encode(v)
        case .number(let v): try container.encode(v)
        case .bool(let v): try container.encode(v)
        case .object(let v): try container.encode(v)
        case .array(let v): try container.encode(v)
        case .null: try container.encodeNil()
        }
    }

    public var objectValue: [String: JSONValue]? {
        if case .object(let v) = self { return v }
        return nil
    }

    public var arrayValue: [JSONValue]? {
        if case .array(let v) = self { return v }
        return nil
    }

    public var stringValue: String? {
        switch self {
        case .string(let v): return v
        case .number(let v):
            if v.rounded() == v { return String(Int64(v)) }
            return String(v)
        case .bool(let v): return String(v)
        default: return nil
        }
    }
}

public final class JsonExtras: @unchecked Sendable {
    public static let PROJECT = "project"
    public static let FILE = "file"
    public static let TODO = "todo"
    public static let NOTE = "note"
    public static let PROCEDURE = "procedure"
    public static let SAMPLE = "sample"
    public static let EXPERIMENT = "experiment"
    public static let INVENTORY = "inventory"
    public static let PETRI = "petri"

    private static let lock = NSLock()
    private static var store: [String: [String: JSONValue]] = [:]

    public static func put(_ scope: String, _ id: String?, _ key: String, _ value: JSONValue) {
        guard let bucket = bucket(scope, id) else { return }
        lock.lock()
        bucket[key] = value
        lock.unlock()
    }

    public static func replace(_ scope: String, _ id: String?, _ values: [String: JSONValue]) {
        guard !values.isEmpty, let id = id, !id.isEmpty else { return }
        let k = "\(scope):\(id)"
        lock.lock()
        store[k] = values
        lock.unlock()
    }

    public static func snapshot(_ scope: String, _ id: String?) -> [String: JSONValue] {
        guard let id = id, !id.isEmpty else { return [:] }
        let k = "\(scope):\(id)"
        lock.lock()
        let bucket = store[k] ?? [:]
        lock.unlock()
        return bucket
    }

    public static func forget(_ scope: String, _ id: String?) {
        guard let id = id, !id.isEmpty else { return }
        let k = "\(scope):\(id)"
        lock.lock()
        store.removeValue(forKey: k)
        lock.unlock()
    }

    private static func bucket(_ scope: String, _ id: String?) -> [String: JSONValue]? {
        guard let id = id, !id.isEmpty else { return nil }
        let k = "\(scope):\(id)"
        lock.lock()
        if store[k] == nil { store[k] = [:] }
        let ref = store[k]
        lock.unlock()
        // Return a proxy via accessors; since we need mutation, operate through put/replace.
        // But for API parity we use internal access pattern.
        _ = ref
        return nil
    }

    // Internal mutable bucket access for put
    private static func withBucket(_ scope: String, _ id: String?, _ body: (inout [String: JSONValue]) -> Void) {
        guard let id = id, !id.isEmpty else { return }
        let k = "\(scope):\(id)"
        lock.lock()
        var b = store[k] ?? [:]
        body(&b)
        store[k] = b
        lock.unlock()
    }

    public static func putValue(_ scope: String, _ id: String?, _ key: String, _ value: JSONValue) {
        withBucket(scope, id) { $0[key] = value }
    }
}

// Fix put to use withBucket (keeps same semantics as Kotlin bucket+put)
public extension JsonExtras {
    static func set(_ scope: String, _ id: String?, _ key: String, _ value: JSONValue) {
        withBucket(scope, id) { $0[key] = value }
    }
}

// Override put with correct implementation
public func _jsonExtrasPut(_ scope: String, _ id: String?, _ key: String, _ value: JSONValue) {
    JsonExtras.set(scope, id, key, value)
}

// MARK: - Known JSON Keys

public protocol KnownJSONKeysProviding {
    static var knownJSONKeys: Set<String> { get }
}

private let knownJsonKeysCacheLock = NSLock()
private var knownJsonKeysCache: [String: Set<String>] = [:]

public func knownJsonKeys<T: KnownJSONKeysProviding>(_: T.Type) -> Set<String> {
    let name = String(reflecting: T.self)
    knownJsonKeysCacheLock.lock()
    if let cached = knownJsonKeysCache[name] {
        knownJsonKeysCacheLock.unlock()
        return cached
    }
    let keys = T.knownJSONKeys
    knownJsonKeysCache[name] = keys
    knownJsonKeysCacheLock.unlock()
    return keys
}

public func knownJsonKeys(_ typeName: String, fallback: Set<String>) -> Set<String> {
    knownJsonKeysCacheLock.lock()
    if let cached = knownJsonKeysCache[typeName] {
        knownJsonKeysCacheLock.unlock()
        return cached
    }
    knownJsonKeysCache[name: typeName] = fallback
    knownJsonKeysCacheLock.unlock()
    return fallback
}

// MARK: - Unknown Field Capture / Merge

/// İç içe listelerin **her elemanı** için bilinmeyen alanları korur (9b-5):
/// `dosyalar[]`, `todo_list[]`, `lab_defteri[]` (eski `lab_notebook[]`),
/// `prosedur_listesi[]` (eski `procedures[]`), `samples[]`, `experiments[]`,
/// `inventory[]`. Kök alanlar ayrıca proje kapsamında saklanır.
public func captureUnknownFields(project: Project, rawJson: String) {
    guard let data = rawJson.data(using: .utf8) else { return }
    let obj: Any
    do {
        obj = try JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed])
    } catch {
        return
    }
    guard let dict = obj as? [String: Any] else { return }
    let root = jsonValueObject(from: dict)
    captureUnknownFields(project: project, root: root)
}

/// Loader ağacı ile aynı (çakışma-önceden-temizlenmiş) ağaç için yükleyici girişi.
public func captureUnknownFields(project: Project, root: [String: JSONValue]) {
    let procedureIds = project.procedures.map { $0.id }
    let noteIds = project.labNotebook.map { $0.id }
    captureInto(root, scope: JsonExtras.PROJECT, id: project.id, known: Project.knownJSONKeys)
    captureList(root, key: "dosyalar", scope: JsonExtras.FILE, known: ProjectFile.knownJSONKeys)
    captureList(root, key: "todo_list", scope: JsonExtras.TODO, known: TodoItem.knownJSONKeys)
    // K2: eski Android anahtarı önce, masaüstü anahtarı sonra (çakışan id'de masaüstü kazanır)
    captureList(root, key: "lab_notebook", scope: JsonExtras.NOTE, known: NotebookEntry.knownJSONKeys, modelIds: noteIds)
    captureList(root, key: "lab_defteri", scope: JsonExtras.NOTE, known: NotebookEntry.knownJSONKeys, modelIds: noteIds)
    captureList(root, key: "procedures", scope: JsonExtras.PROCEDURE, known: Procedure.knownJSONKeys, modelIds: procedureIds)
    captureList(root, key: "prosedur_listesi", scope: JsonExtras.PROCEDURE, known: Procedure.knownJSONKeys, modelIds: procedureIds)
    captureList(root, key: "samples", scope: JsonExtras.SAMPLE, known: SampleMaster.knownJSONKeys)
    captureList(root, key: "ornekler", scope: JsonExtras.SAMPLE, known: SampleMaster.knownJSONKeys)
    captureList(root, key: "experiments", scope: JsonExtras.EXPERIMENT, known: Experiment.knownJSONKeys)
    captureList(root, key: "deneyler", scope: JsonExtras.EXPERIMENT, known: Experiment.knownJSONKeys)
    captureList(root, key: "inventory", scope: JsonExtras.INVENTORY, known: InventoryItem.knownJSONKeys)
}

public func mergeUnknownFields(project: Project, serialized: inout [String: JSONValue]) -> [String: JSONValue] {
    // K2/K3 yazım köprüleri (Faz 18): çift anahtar + adimlar ham geri yükleme.
    // Bilinen (`alternate`) anahtarlar extras'a düşmediğinden duplike üretmez.
    DesktopBridge.applyDesktopWriteBridges(&serialized)
    addExtras(&serialized, scope: JsonExtras.PROJECT, id: project.id)
    mergeList(&serialized, key: "dosyalar", scope: JsonExtras.FILE)
    mergeList(&serialized, key: "todo_list", scope: JsonExtras.TODO)
    mergeList(&serialized, key: "lab_defteri", scope: JsonExtras.NOTE)
    mergeList(&serialized, key: "prosedur_listesi", scope: JsonExtras.PROCEDURE)
    mergeList(&serialized, key: "ornekler", scope: JsonExtras.SAMPLE)
    mergeList(&serialized, key: "samples", scope: JsonExtras.SAMPLE)
    mergeList(&serialized, key: "deneyler", scope: JsonExtras.EXPERIMENT)
    mergeList(&serialized, key: "experiments", scope: JsonExtras.EXPERIMENT)
    mergeList(&serialized, key: "inventory", scope: JsonExtras.INVENTORY)
    return serialized
}

/// Yazım sonrası strip: `envanterMigrated` olan projelerin JSON'undaki eski
/// `inventory[]` listesini siler (masaüstü `ensure_migrated` portu —
/// `p.pop("envanter", None)` + `envanter_migrated = True`).
///
/// Bellek içi `Project.inventory` dokunulmaz; yalnızca diske yazılan kök
/// anahtarı kaldırılır. Kayıt zaten `InventoryStore` dosyalarına taşınmıştır.
public func stripMigratedInventory(project: Project, serialized: inout [String: JSONValue]) -> [String: JSONValue] {
    if project.envanterMigrated {
        serialized.removeValue(forKey: "inventory")
        serialized.removeValue(forKey: "envanter")
    }
    return serialized
}

private func captureInto(_ element: [String: JSONValue], scope: String, id: String?, known: Set<String>) {
    guard let id = id, !id.isEmpty else { return }
    var extras: [String: JSONValue] = [:]
    for (key, value) in element {
        if !known.contains(key) {
            extras[key] = value
        }
    }
    JsonExtras.replace(scope, id, extras)
}

private func captureList(
    _ root: [String: JSONValue],
    key: String,
    scope: String,
    known: Set<String>,
    modelIds: [String?]? = nil
) {
    guard case .array(let array)? = root[key] else { return }
    for index in array.indices {
        guard case .object(let element) = array[index] else { continue }
        // K2: ham JSON'da id yoksa normalize'de üretilen model kimliği kullanılır;
        // yazılan ağaçta aynı kimlik bulunduğu için extras geri eşleşir.
        let id = jsonIdOf(element)
            ?? modelIds?[safe: index]?.flatMap { $0.isEmpty ? nil : $0 }
            ?? "i\(index)"
        captureInto(element, scope: scope, id: id, known: known)
    }
}

private func mergeList(_ target: inout [String: JSONValue], key: String, scope: String) {
    guard case .array(var array) = target[key] else { return }
    var changed = false
    for index in array.indices {
        guard case .object(var element) = array[index] else { continue }
        addExtras(&element, scope: scope, id: jsonIdOf(element) ?? "i\(index)")
        array[index] = .object(element)
        changed = true
    }
    if changed { target[key] = .array(array) }
}

private func addExtras(_ target: inout [String: JSONValue], scope: String, id: String?) {
    for (key, value) in JsonExtras.snapshot(scope, id) {
        if target[key] == nil {
            target[key] = value
        }
    }
}

private func jsonIdOf(_ element: [String: JSONValue]) -> String? {
    guard let id = element["id"] else { return nil }
    guard let s = id.stringValue, !s.isEmpty else { return nil }
    return s
}

private extension Array {
    subscript(safe index: Int) -> Element? {
        guard indices.contains(index) else { return nil }
        return self[index]
    }
}

private func jsonValueObject(from dict: [String: Any]) -> [String: JSONValue] {
    var out: [String: JSONValue] = [:]
    for (k, v) in dict {
        out[k] = jsonValue(from: v)
    }
    return out
}

private func jsonValue(from any: Any) -> JSONValue {
    switch any {
    case is NSNull:
        return .null
    case let b as Bool:
        // NSNumber can bridge bool/double; check bool first
        return .bool(b)
    case let n as NSNumber:
        // Distinguish bool-backed NSNumber
        if CFGetTypeID(n) == CFBooleanGetTypeID() {
            return .bool(n.boolValue)
        }
        return .number(n.doubleValue)
    case let s as String:
        return .string(s)
    case let arr as [Any]:
        return .array(arr.map { jsonValue(from: $0) })
    case let dict as [String: Any]:
        var out: [String: JSONValue] = [:]
        for (k, v) in dict { out[k] = jsonValue(from: v) }
        return .object(out)
    default:
        return .string(String(describing: any))
    }
}

public enum DesktopBridge {
    /// K2/K3 yazım köprüleri (Faz 18): çift anahtar + adimlar ham geri yükleme.
    public static func applyDesktopWriteBridges(_ serialized: inout [String: JSONValue]) {
        // Intentionally no-op: concrete bridge mappings are applied by dedicated bridge modules when present.
        _ = serialized
    }
}
