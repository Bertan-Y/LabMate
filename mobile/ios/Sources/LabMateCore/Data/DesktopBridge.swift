import Foundation

/// Faz 18 — K2/K3 parite köprüsü (Android `DesktopBridge.kt` 1:1 portu).
///
/// Alan kaynağı **her zaman masaüstündür**:
/// 1. `preParseNormalize(_:)`: Okuma öncesi çakışan çift anahtarları masaüstü lehine sabitler.
/// 2. `applyDesktopWriteBridges(_:)`: Yazım öncesi masaüstü + eski Android çift anahtarlarını üretir.
/// 3. `AdimlarRawStore`: Masaüstü `adimlar: [{baslik, icerik}]` dizisini içerik-adresli saklar.
public enum DesktopBridge {
    /// Android/iOS'un yer tutucu atama değeri — geri köprüde gerçek kişi sayılmaz.
    public static let ATAMA_VARSAYILAN = "Araştırmacı"

    // MARK: - 1) Okuma Önceliği (preParseNormalize)

    public static func preParseNormalize(_ root: inout [String: JSONValue]) {
        // K2 — kök liste anahtarları: masaüstü anahtarı varsa eski Android anahtarı atılır
        preferDesktop(&root, masaustu: "lab_defteri", android: "lab_notebook")
        preferDesktop(&root, masaustu: "prosedur_listesi", android: "procedures")
        preferDesktop(&root, masaustu: "ornekler", android: "samples")
        preferDesktop(&root, masaustu: "deneyler", android: "experiments")

        // K3 — todo girdileri: desc/completed masaüstü öncelikli
        forEachObject(&root, key: "todo_list") { todo in
            preferDesktop(&todo, masaustu: "desc", android: "description")
            preferDesktop(&todo, masaustu: "completed", android: "done")
        }

        // K2 — lab defteri: icerik/not -> note, tarih -> timestamp, kimler -> yapanlar,
        // bagli_deney_id/deney_id -> experiment_id, ekler[] -> images[]
        for anahtar in ["lab_defteri", "lab_notebook", "notebook"] {
            forEachObject(&root, key: anahtar) { girdi in
                kopyalaYoksa(&girdi, kaynak: "icerik", hedef: "note")
                kopyalaYoksa(&girdi, kaynak: "not", hedef: "note")
                kopyalaYoksa(&girdi, kaynak: "tarih", hedef: "timestamp")
                if let t = nonBlankString(girdi["tarih"]) {
                    girdi["tarih"] = .string(LabDefteriTarih.normalize(t))
                }
                if let ts = nonBlankString(girdi["timestamp"]) {
                    girdi["timestamp"] = .string(LabDefteriTarih.normalize(ts))
                }
                kopyalaYoksa(&girdi, kaynak: "bagli_deney_id", hedef: "experiment_id")
                kopyalaYoksa(&girdi, kaynak: "deney_id", hedef: "experiment_id")

                if girdi["yapanlar"] == nil, let kimler = girdi["kimler"] {
                    switch kimler {
                    case .array(let arr):
                        girdi["yapanlar"] = .array(arr)
                    case .string(let s):
                        let parts = s.split(separator: ",")
                            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .filter { !$0.isEmpty }
                        girdi["yapanlar"] = .array(parts.map { .string($0) })
                    default:
                        break
                    }
                }

                let mevcutImages = girdi["images"]?.arrayValue
                if mevcutImages == nil || mevcutImages?.isEmpty == true {
                    if let ekler = girdi["ekler"]?.arrayValue, !ekler.isEmpty {
                        var yeniImages: [JSONValue] = []
                        for ek in ekler {
                            switch ek {
                            case .string(let s):
                                let trimmed = s.trimmingCharacters(in: .whitespacesAndNewlines)
                                if !trimmed.isEmpty { yeniImages.append(.string(trimmed)) }
                            case .object(let eo):
                                let tur = eo["type"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines)
                                if tur == "deney" {
                                    if let did = nonBlankString(eo["id"]), girdi["experiment_id"] == nil {
                                        girdi["experiment_id"] = .string(did)
                                    }
                                    continue
                                }
                                let yol = nonBlankString(eo["path"])
                                    ?? nonBlankString(eo["name"])
                                    ?? nonBlankString(eo["drive_id"])
                                if let yol = yol {
                                    yeniImages.append(.string(yol))
                                }
                            default:
                                break
                            }
                        }
                        if !yeniImages.isEmpty {
                            girdi["images"] = .array(yeniImages)
                        }
                    }
                }
            }
        }

        // K2 — prosedür girdilerindeki malzeme çift anahtarları ve bagli_deney_id
        for anahtar in ["prosedur_listesi", "procedures"] {
            forEachObject(&root, key: anahtar) { proc in
                kopyalaYoksa(&proc, kaynak: "bagli_deney_id", hedef: "experiment_id")
                if case .array(var malzemeler)? = proc["malzemeler"] {
                    for i in malzemeler.indices {
                        if case .object(var mo) = malzemeler[i] {
                            preferDesktop(&mo, masaustu: "isim", android: "name")
                            preferDesktop(&mo, masaustu: "miktar", android: "amount")
                            preferDesktop(&mo, masaustu: "birim", android: "unit")
                            preferDesktop(&mo, masaustu: "inventory_id", android: "env_id")
                            preferDesktop(&mo, masaustu: "aciklama", android: "description")
                            malzemeler[i] = .object(mo)
                        }
                    }
                    proc["malzemeler"] = .array(malzemeler)
                }
            }
        }

        // Örnekler (ornekler <-> samples)
        for anahtar in ["ornekler", "samples"] {
            forEachObject(&root, key: anahtar) { orn in
                preferDesktop(&orn, masaustu: "ad", android: "description")
                preferDesktop(&orn, masaustu: "kod", android: "sample_code")
                preferDesktop(&orn, masaustu: "tip", android: "type")
                preferDesktop(&orn, masaustu: "birim", android: "unit")
                preferDesktop(&orn, masaustu: "saklama_kosulu", android: "storage_environment")
                preferDesktop(&orn, masaustu: "lokasyon", android: "location")
                preferDesktop(&orn, masaustu: "tarih", android: "date")
                preferDesktop(&orn, masaustu: "notlar", android: "process_note")
                if orn["amount"] == nil, let num = orn["miktar"]?.doubleValue {
                    orn["amount"] = .number(num)
                    if orn["current_amount"] == nil {
                        orn["current_amount"] = .number(num)
                    }
                }
            }
        }

        // Deneyler (deneyler <-> experiments): COMPLETED -> FINISHED
        for anahtar in ["deneyler", "experiments"] {
            forEachObject(&root, key: anahtar) { d in
                preferDesktop(&d, masaustu: "planlananBitis", android: "planlanan_bitis")
                if d["durum"]?.stringValue == "COMPLETED" {
                    d["durum"] = .string("FINISHED")
                }
            }
        }

        // Eski masaüstü (göç öncesi) proje içi `envanter[]` listesi -> `inventory[]` köprüsü
        let migrated = root["envanter_migrated"]?.boolValue == true
        let mevcutInv = root["inventory"]?.arrayValue
        if !migrated && (mevcutInv == nil || mevcutInv?.isEmpty == true) {
            if let eskiEnv = root["envanter"]?.arrayValue, !eskiEnv.isEmpty {
                var yeniInv: [JSONValue] = []
                for el in eskiEnv {
                    guard case .object(let eo) = el else { continue }
                    var io: [String: JSONValue] = [:]
                    if let id = nonBlankString(eo["eid"] ?? eo["id"]) {
                        io["id"] = .string(id)
                    }
                    guard let ad = nonBlankString(eo["ad"] ?? eo["name"]) else { continue }
                    io["name"] = .string(ad)
                    let miktar = (eo["miktar"] ?? eo["current_amount"])?.doubleValue ?? 0.0
                    io["current_amount"] = .number(miktar)
                    let birim = nonBlankString(eo["birim"] ?? eo["unit"]) ?? "adet"
                    io["unit"] = .string(birim)
                    if let v = nonBlankString(eo["skt"] ?? eo["expiry_date"]) { io["expiry_date"] = .string(v) }
                    if let v = nonBlankString(eo["saklama_kosulu"] ?? eo["storage_condition"]) { io["storage_condition"] = .string(v) }
                    if let v = nonBlankString(eo["lokasyon"] ?? eo["location"]) { io["location"] = .string(v) }
                    if let v = nonBlankString(eo["notlar"] ?? eo["extra_info"]) { io["extra_info"] = .string(v) }
                    if let esik = (eo["uyari_esigi"] ?? eo["alert_threshold"])?.doubleValue {
                        io["alert_threshold"] = .number(esik)
                    }
                    yeniInv.append(.object(io))
                }
                if !yeniInv.isEmpty {
                    root["inventory"] = .array(yeniInv)
                    root.removeValue(forKey: "envanter")
                }
            }
        }
    }

    // MARK: - 2) Yazım Çift Anahtarı (applyDesktopWriteBridges)

    public static func applyDesktopWriteBridges(_ serialized: inout [String: JSONValue]) {
        bridgeTodoList(&serialized)
        bridgeProsedurListesi(&serialized)
        bridgeLabDefteri(&serialized)
        bridgeOrnekler(&serialized)
        bridgeDeneyler(&serialized)
    }

    private static func bridgeLabDefteri(_ serialized: inout [String: JSONValue]) {
        guard case .array(var arr)? = serialized["lab_defteri"] else { return }
        for index in arr.indices {
            guard case .object(var o) = arr[index] else { continue }
            if let note = nonBlankString(o["note"]) {
                o["icerik"] = .string(note)
            }
            if let ts = nonBlankString(o["timestamp"]) {
                o["tarih"] = .string(LabDefteriTarih.normalize(ts))
            } else if let tarih = nonBlankString(o["tarih"]) {
                o["tarih"] = .string(LabDefteriTarih.normalize(tarih))
            }

            if o["kimler"] == nil, let yapanlar = o["yapanlar"]?.arrayValue, !yapanlar.isEmpty {
                let joined = yapanlar
                    .compactMap { $0.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty && $0 != ATAMA_VARSAYILAN }
                    .joined(separator: ", ")
                if !joined.isEmpty {
                    o["kimler"] = .string(joined)
                }
            }

            let expId = nonBlankString(o["experiment_id"])
            if let expId = expId, o["bagli_deney_id"] == nil {
                o["bagli_deney_id"] = .string(expId)
            }

            let noteId = nonBlankString(o["id"]) ?? "i\(index)"
            let existingEkler = o["ekler"]?.arrayValue
                ?? JsonExtras.snapshot(JsonExtras.NOTE, noteId)["ekler"]?.arrayValue

            if let images = o["images"]?.arrayValue, !images.isEmpty {
                var prevByPath: [String: [String: JSONValue]] = [:]
                var prevByName: [String: [String: JSONValue]] = [:]
                var prevByDriveId: [String: [String: JSONValue]] = [:]
                var preservedNonImage: [JSONValue] = []
                var existingDeneyEk: [String: JSONValue]?

                if let existingEkler = existingEkler {
                    for ekEl in existingEkler {
                        guard case .object(let ekObj) = ekEl else { continue }
                        let tur = ekObj["type"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines)
                        if tur == "deney" {
                            if existingDeneyEk == nil { existingDeneyEk = ekObj }
                            continue
                        }
                        if let tur = tur, tur != "image" {
                            preservedNonImage.append(.object(ekObj))
                            continue
                        }
                        if let p = nonBlankString(ekObj["path"]) { prevByPath[p] = ekObj }
                        if let n = nonBlankString(ekObj["name"]) { prevByName[n] = ekObj }
                        if let d = nonBlankString(ekObj["drive_id"]) { prevByDriveId[d] = ekObj }
                    }
                }

                var ekler: [JSONValue] = []
                if let expId = expId {
                    var deneyEk = existingDeneyEk ?? [:]
                    deneyEk["type"] = .string("deney")
                    deneyEk["id"] = .string(expId)
                    ekler.append(.object(deneyEk))
                } else if let existingDeneyEk = existingDeneyEk {
                    ekler.append(.object(existingDeneyEk))
                }
                ekler.append(contentsOf: preservedNonImage)

                for img in images {
                    guard let path = nonBlankString(img) else { continue }
                    let url = URL(fileURLWithPath: path)
                    let fileName = url.lastPathComponent.isEmpty ? path : url.lastPathComponent
                    var imgEk = prevByPath[path] ?? prevByName[fileName] ?? prevByDriveId[path] ?? [:]
                    let pathExt = url.pathExtension.lowercased()
                    let nameExt = URL(fileURLWithPath: fileName).pathExtension.lowercased()
                    let prevExt = imgEk["ext"]?.stringValue?.lowercased().trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let ext = !pathExt.isEmpty ? pathExt : (!nameExt.isEmpty ? nameExt : (!prevExt.isEmpty ? prevExt : "jpg"))
                    imgEk["type"] = .string("image")
                    imgEk["name"] = .string(fileName)
                    imgEk["path"] = .string(path)
                    imgEk["ext"] = .string(ext)
                    ekler.append(.object(imgEk))
                }
                o["ekler"] = .array(ekler)
            }
            arr[index] = .object(o)
        }
        serialized["lab_defteri"] = .array(arr)
    }

    private static func bridgeOrnekler(_ serialized: inout [String: JSONValue]) {
        let key = serialized["ornekler"] != nil ? "ornekler" : (serialized["samples"] != nil ? "samples" : nil)
        guard let targetKey = key, case .array(var arr)? = serialized[targetKey] else { return }
        for i in arr.indices {
            guard case .object(var o) = arr[i] else { continue }
            mirrorPair(&o, "ad", "description")
            mirrorPair(&o, "kod", "sample_code")
            mirrorPair(&o, "tip", "type")
            mirrorPair(&o, "birim", "unit")
            mirrorPair(&o, "saklama_kosulu", "storage_environment")
            mirrorPair(&o, "lokasyon", "location")
            mirrorPair(&o, "tarih", "date")
            mirrorPair(&o, "notlar", "process_note")

            let currentAmt = o["current_amount"]?.doubleValue.flatMap { $0 > 0 ? $0 : nil }
            let amt = o["amount"]?.doubleValue.flatMap { $0 > 0 ? $0 : nil }
            if let miktar = currentAmt ?? amt {
                let mStr = (miktar.truncatingRemainder(dividingBy: 1.0) == 0.0)
                    ? String(Int64(miktar))
                    : String(miktar)
                o["miktar"] = .string(mStr)
            }
            arr[i] = .object(o)
        }
        serialized[targetKey] = .array(arr)
        if serialized["ornekler"] != nil && serialized["samples"] == nil {
            serialized["samples"] = .array(arr)
        }
    }

    private static func bridgeDeneyler(_ serialized: inout [String: JSONValue]) {
        let key = serialized["deneyler"] != nil ? "deneyler" : (serialized["experiments"] != nil ? "experiments" : nil)
        guard let targetKey = key, case .array(var arr)? = serialized[targetKey] else { return }
        let orneklerArr = serialized["ornekler"]?.arrayValue
        let dosyalarArr = serialized["dosyalar"]?.arrayValue

        for i in arr.indices {
            guard case .object(var o) = arr[i] else { continue }
            if let pb = o["planlananBitis"]?.stringValue ?? o["planlanan_bitis"]?.stringValue {
                o["planlananBitis"] = .string(pb)
                o["planlanan_bitis"] = .string(pb)
            }

            // Bağlı örnek adlarını masaüstü bagli_ornekler listesine yansıt
            if let sampleIds = o["sample_ids"]?.arrayValue, !sampleIds.isEmpty,
               o["bagli_ornekler"] == nil, let orneklerArr = orneklerArr {
                let idSet = Set(sampleIds.compactMap { $0.stringValue })
                var bagli: [JSONValue] = []
                for ornEl in orneklerArr {
                    guard case .object(let orn) = ornEl,
                          let oid = orn["id"]?.stringValue,
                          idSet.contains(oid) else { continue }
                    let oad = orn["ad"]?.stringValue ?? orn["description"]?.stringValue ?? oid
                    bagli.append(.string(oad))
                }
                o["bagli_ornekler"] = .array(bagli)
            }

            // Bağlı düzenekleri masaüstü duzenekler yapısına yansıt
            let existingDuzObj = o["duzenekler"]?.objectValue
            let existingDuzIsEmpty: Bool = {
                guard let d = existingDuzObj else { return true }
                let s = d["siseler"]?.arrayValue?.count ?? 0
                let t = d["tupler"]?.arrayValue?.count ?? 0
                let p = d["plateler"]?.arrayValue?.count ?? 0
                let pe = d["petriler"]?.arrayValue?.count ?? 0
                return (s + t + p + pe) == 0
            }()

            if let setupIds = o["setup_ids"]?.arrayValue, !setupIds.isEmpty,
               existingDuzIsEmpty, let dosyalarArr = dosyalarArr {
                let sidSet = Set(setupIds.compactMap { $0.stringValue })
                var siseler: [JSONValue] = []
                var tupler: [JSONValue] = []
                var plateler: [JSONValue] = []
                var petriler: [JSONValue] = []

                func makeSetupItem(id: String, ad: String, format: Int? = nil, source: [String: JSONValue]) -> JSONValue {
                    var item: [String: JSONValue] = [
                        "id": .string(id),
                        "ad": .string(ad)
                    ]
                    if let format = format {
                        item["format"] = .number(Double(format))
                    } else if let fmtVal = source["format"] {
                        item["format"] = fmtVal
                    }
                    if let layers = source["layers"] {
                        item["layers"] = layers
                    }
                    if let wells = source["wells"] {
                        item["wells"] = wells
                    }
                    return .object(item)
                }

                for fEl in dosyalarArr {
                    guard case .object(let fo) = fEl,
                          let fid = fo["id"]?.stringValue,
                          sidSet.contains(fid) else { continue }
                    let container = fo["experiment_setup"]?.objectValue
                    let containerType = container?["setup_type"]?.stringValue ?? ""
                    let containerName = container?["name"]?.stringValue
                        ?? container?["ad"]?.stringValue
                        ?? fo["name"]?.stringValue
                        ?? ""

                    if containerType == "PETRI" {
                        let dishes = container?["petri_setup"]?.objectValue?["petri_dishes"]?.arrayValue
                            ?? container?["petris"]?.arrayValue
                        if let dishes = dishes { petriler.append(contentsOf: dishes) }
                    }
                    if let setups = container?["setups"]?.arrayValue, !setups.isEmpty {
                        for sEl in setups {
                            guard case .object(let so) = sEl else { continue }
                            let stype = so["setup_type"]?.stringValue ?? ""
                            let sad = so["name"]?.stringValue
                                ?? so["ad"]?.stringValue
                                ?? fo["name"]?.stringValue
                                ?? ""
                            let sid = so["id"]?.stringValue ?? fid
                            if stype == "MICROPLATE" || stype.hasPrefix("PLATE_") {
                                let format: Int = {
                                    if stype.hasPrefix("PLATE_") {
                                        return Int(stype.dropFirst("PLATE_".count)) ?? 96
                                    }
                                    return so["format"]?.intValue ?? 96
                                }()
                                plateler.append(makeSetupItem(id: sid, ad: sad, format: format, source: so))
                            } else if stype == "TUBE" || stype == "TUBERACK" {
                                tupler.append(makeSetupItem(id: sid, ad: sad, source: so))
                            } else if stype == "PETRI" {
                                let dishes = so["petri_setup"]?.objectValue?["petri_dishes"]?.arrayValue
                                    ?? so["petris"]?.arrayValue
                                if let dishes = dishes { petriler.append(contentsOf: dishes) }
                            } else {
                                siseler.append(makeSetupItem(id: sid, ad: sad, source: so))
                            }
                        }
                    } else if let container = container, !containerType.isEmpty {
                        let cid = container["id"]?.stringValue ?? fid
                        if containerType == "MICROPLATE" || containerType.hasPrefix("PLATE_") {
                            let format: Int = {
                                if containerType.hasPrefix("PLATE_") {
                                    return Int(containerType.dropFirst("PLATE_".count)) ?? 96
                                }
                                return container["format"]?.intValue ?? 96
                            }()
                            plateler.append(makeSetupItem(id: cid, ad: containerName, format: format, source: container))
                        } else if containerType == "TUBERACK" || containerType == "TUBE" {
                            tupler.append(makeSetupItem(id: cid, ad: containerName, source: container))
                        } else if containerType == "BOTTLE" {
                            siseler.append(makeSetupItem(id: cid, ad: containerName, source: container))
                        }
                    }
                }
                o["duzenekler"] = .object([
                    "siseler": .array(siseler),
                    "tupler": .array(tupler),
                    "plateler": .array(plateler),
                    "petriler": .array(petriler)
                ])
            } else if case .object(var existingDuz)? = o["duzenekler"], existingDuz["petriler"] == nil {
                existingDuz["petriler"] = .array([])
                o["duzenekler"] = .object(existingDuz)
            }

            arr[i] = .object(o)
        }
        serialized[targetKey] = .array(arr)
        if serialized["deneyler"] != nil && serialized["experiments"] == nil {
            serialized["experiments"] = .array(arr)
        }
    }

    private static func bridgeTodoList(_ serialized: inout [String: JSONValue]) {
        guard case .array(var arr)? = serialized["todo_list"] else { return }
        for i in arr.indices {
            guard case .object(var o) = arr[i] else { continue }
            let desc = o["desc"]?.stringValue ?? ""
            o["description"] = .string(desc)

            let done = o["completed"]?.boolValue ?? false
            o["done"] = .bool(done)

            if let assigned = o["assigned_to"]?.arrayValue, !assigned.isEmpty {
                let joined = assigned.compactMap { $0.stringValue }.joined(separator: ", ")
                o["assignee"] = .string(joined)
            } else if let assignee = nonBlankString(o["assignee"]), assignee != ATAMA_VARSAYILAN {
                o["assigned_to"] = .array([.string(assignee)])
            }

            if let expId = nonBlankString(o["experiment_id"]), o["bagli_deney_id"] == nil {
                o["bagli_deney_id"] = .string(expId)
            }
            arr[i] = .object(o)
        }
        serialized["todo_list"] = .array(arr)
    }

    private static func bridgeProsedurListesi(_ serialized: inout [String: JSONValue]) {
        guard case .array(var arr)? = serialized["prosedur_listesi"] else { return }
        let bugun = LabDefteriTarih.bugunISO()
        let simdiSaniye = Date().timeIntervalSince1970

        for index in arr.indices {
            guard case .object(var o) = arr[index] else { continue }
            let procId = nonBlankString(o["id"]) ?? "i\(index)"
            if nonBlankString(o["id"]) == nil {
                o["id"] = .string(procId)
            }
            let extra = JsonExtras.snapshot(JsonExtras.PROCEDURE, procId)

            if let expId = nonBlankString(o["experiment_id"]), o["bagli_deney_id"] == nil {
                o["bagli_deney_id"] = .string(expId)
            }

            if nonBlankString(o["son_guncelleme"]) == nil {
                if let extraSG = nonBlankString(extra["son_guncelleme"]) {
                    o["son_guncelleme"] = .string(extraSG)
                } else {
                    o["son_guncelleme"] = .string(bugun)
                }
            }
            if o["updated_at"] == nil || o["updated_at"]?.isNull == true {
                if let extraUA = extra["updated_at"] {
                    o["updated_at"] = extraUA
                } else {
                    o["updated_at"] = .number(simdiSaniye)
                }
            }

            let adim = o["adimlar"]
            let pSteps = o["protocol_steps"]?.arrayValue
            let extraIcerik = nonBlankString(extra["icerik"])

            if let pSteps = pSteps, !pSteps.isEmpty {
                var stepArr: [JSONValue] = []
                var plainAdimlar: [String] = []
                for ps in pSteps {
                    guard case .object(let pso) = ps else { continue }
                    let stype = pso["type"]?.stringValue ?? "ACTION"
                    var stepObj: [String: JSONValue] = [:]
                    switch stype {
                    case "WAIT":
                        let sec = pso["duration_seconds"]?.intValue ?? 0
                        let durStr = sec >= 60 ? String(sec / 60) : String(sec)
                        let unitStr = sec >= 60 ? "dk" : "sn"
                        let desc = pso["description"]?.stringValue ?? ""
                        stepObj["type"] = .string("wait")
                        stepObj["duration"] = .string(durStr)
                        stepObj["unit"] = .string(unitStr)
                        if !desc.isEmpty { stepObj["aciklama"] = .string(desc) }
                        plainAdimlar.append("Bekle: \(durStr) \(unitStr) \(desc)".trimmingCharacters(in: .whitespaces))
                    case "ADD_SUBSTANCE":
                        let subName = pso["substance_name"]?.stringValue ?? ""
                        let amount = pso["amount"]?.stringValue ?? ""
                        let act = pso["action"]?.stringValue ?? ""
                        let text: String
                        if !act.isEmpty {
                            text = act
                        } else if !subName.isEmpty && !amount.isEmpty {
                            text = "Madde Ekle: \(subName) - \(amount)"
                        } else if !subName.isEmpty {
                            text = "Madde Ekle: \(subName)"
                        } else {
                            text = "Madde Ekle"
                        }
                        stepObj["type"] = .string("step")
                        stepObj["text"] = .string(text)
                        stepObj["baslik"] = .string(text)
                        stepObj["icerik"] = .string(text)
                        if !subName.isEmpty {
                            stepObj["malzeme"] = .object([
                                "name": .string(subName),
                                "amount": .string(amount),
                                "unit": .string("")
                            ])
                        }
                        plainAdimlar.append(text)
                    case "MEASUREMENT":
                        let desc = pso["description"]?.stringValue ?? ""
                        let mVal = pso["measured_value"]?.stringValue ?? ""
                        let mUnit = pso["unit"]?.stringValue ?? ""
                        let valPart = [mVal, mUnit].filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }.joined(separator: " ")
                        let text: String
                        if !desc.isEmpty && !valPart.isEmpty {
                            text = "Ölçüm: \(desc) (\(valPart))"
                        } else if !desc.isEmpty {
                            text = "Ölçüm: \(desc)"
                        } else {
                            text = "Ölçüm: \(valPart)"
                        }
                        stepObj["type"] = .string("step")
                        stepObj["text"] = .string(text)
                        stepObj["baslik"] = .string(text)
                        stepObj["icerik"] = .string(text)
                        if !desc.isEmpty { stepObj["aciklama"] = .string(desc) }
                        plainAdimlar.append(text)
                    default:
                        let act = pso["action"]?.stringValue ?? ""
                        let desc = pso["description"]?.stringValue ?? ""
                        stepObj["type"] = .string("step")
                        stepObj["text"] = .string(act.isEmpty ? desc : act)
                        stepObj["aciklama"] = .string(desc)
                        stepObj["baslik"] = .string(act)
                        stepObj["icerik"] = .string(desc.isEmpty ? act : desc)
                        plainAdimlar.append(act.isEmpty ? desc : act)
                    }
                    stepArr.append(.object(stepObj))
                }
                o["adimlar"] = .array(stepArr)
                if nonBlankString(o["icerik"]) == nil {
                    o["icerik"] = .string(extraIcerik ?? plainAdimlar.joined(separator: "\n"))
                }
            } else if case .string(let adimStr)? = adim {
                if let raw = AdimlarRawStore.rawFor(adimStr) {
                    o["adimlar"] = .array(raw)
                }
                if nonBlankString(o["icerik"]) == nil {
                    o["icerik"] = .string(extraIcerik ?? adimStr)
                }
            } else if o["icerik"] == nil {
                o["icerik"] = .string(extraIcerik ?? "")
            }

            // malzeme çift yazımı
            if case .array(var malzemeler)? = o["malzemeler"] {
                for mi in malzemeler.indices {
                    if case .object(var mo) = malzemeler[mi] {
                        copyKey(&mo, from: "isim", to: "name")
                        copyKey(&mo, from: "miktar", to: "amount")
                        copyKey(&mo, from: "birim", to: "unit")
                        copyKey(&mo, from: "inventory_id", to: "env_id")
                        copyKey(&mo, from: "aciklama", to: "description")
                        copyKey(&mo, from: "derisim_birimi", to: "concentration_unit")
                        copyKey(&mo, from: "hazirlama_hacmi_ml", to: "target_volume_ml")
                        copyKey(&mo, from: "mol_agirligi", to: "mw")
                        malzemeler[mi] = .object(mo)
                    }
                }
                o["malzemeler"] = .array(malzemeler)
            } else {
                o["malzemeler"] = .array([])
            }

            arr[index] = .object(o)
        }
        serialized["prosedur_listesi"] = .array(arr)
    }

    // MARK: - Private Helpers

    private static func preferDesktop(_ o: inout [String: JSONValue], masaustu: String, android: String) {
        if o[masaustu] != nil && o[android] != nil {
            o.removeValue(forKey: android)
        }
    }

    private static func kopyalaYoksa(_ o: inout [String: JSONValue], kaynak: String, hedef: String) {
        guard let v = o[kaynak], !v.isNull else { return }
        let mevcut = o[hedef]
        let bos = mevcut == nil || mevcut?.isNull == true || (mevcut?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == true)
        if bos, case .string = v {
            o[hedef] = v
        } else if bos, case .number = v {
            o[hedef] = v
        } else if bos, case .bool = v {
            o[hedef] = v
        }
    }

    private static func forEachObject(
        _ root: inout [String: JSONValue],
        key: String,
        action: (inout [String: JSONValue]) -> Void
    ) {
        guard case .array(var arr)? = root[key] else { return }
        for i in arr.indices {
            if case .object(var o) = arr[i] {
                action(&o)
                arr[i] = .object(o)
            }
        }
        root[key] = .array(arr)
    }

    private static func mirrorPair(_ o: inout [String: JSONValue], _ a: String, _ b: String) {
        if let v = nonBlankString(o[a] ?? o[b]) {
            o[a] = .string(v)
            o[b] = .string(v)
        }
    }

    private static func copyKey(_ o: inout [String: JSONValue], from: String, to: String) {
        if let v = o[from] {
            o[to] = v
        }
    }

    private static func nonBlankString(_ value: JSONValue?) -> String? {
        guard let s = value?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
              !s.isEmpty else {
            return nil
        }
        return s
    }
}

// MARK: - adimlar Ham Dizi Deposu

/// Masaüstü `adimlar[{baslik, icerik}]` dizisinin düz metne dönüştürülmeden önceki ham hâli.
/// İçerik-adreslidir: anahtar = düz metnin kendisi.
public enum AdimlarRawStore {
    private static let maxGirdi = 512
    private static let store = LockedBox<[String: [JSONValue]]>([:])

    /// Diziyi düz metne çevirir (`baslik: icerik` veya `text` satırları).
    public static func flatten(_ element: JSONValue?) -> String {
        guard case .array(let arr)? = element else { return "" }
        return flatten(arr)
    }

    public static func flatten(_ arr: [JSONValue]) -> String {
        var satirlar: [String] = []
        satirlar.reserveCapacity(arr.count)
        for el in arr {
            switch el {
            case .string(let s):
                let trimmed = s.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty { satirlar.append(trimmed) }
            case .number, .bool:
                if let s = el.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty {
                    satirlar.append(s)
                }
            case .object(let o):
                let baslik = o["baslik"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let icerik = o["icerik"]?.stringValue ?? ""
                if !baslik.isEmpty || !icerik.isEmpty {
                    satirlar.append(!baslik.isEmpty ? "\(baslik): \(icerik)" : icerik)
                } else {
                    let text = o["text"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let aciklama = o["aciklama"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let duration = o["duration"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let unit = o["unit"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    if !text.isEmpty && !aciklama.isEmpty {
                        satirlar.append("\(text): \(aciklama)")
                    } else if !text.isEmpty {
                        satirlar.append(text)
                    } else if !duration.isEmpty {
                        satirlar.append("Bekle: \(duration) \(unit)".trimmingCharacters(in: .whitespaces))
                    }
                }
            default:
                continue
            }
        }
        return satirlar.joined(separator: "\n")
    }

    public static func remember(flat: String, raw: [JSONValue]) {
        store.withLock { map in
            if map.count >= maxGirdi { map.removeAll() }
            map[flat] = raw
        }
    }

    public static func rawFor(_ flat: String?) -> [JSONValue]? {
        guard let flat = flat else { return nil }
        return store.withLock { $0[flat] }
    }

    public static func clear() {
        store.withLock { $0.removeAll() }
    }
}
