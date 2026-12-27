package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.io.File
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale

object DriveMerge {

    private val LOCAL_MARK_STORAGE_POLICIES = setOf("FORCE_LOCAL", "LOCAL")

    private val LOCAL_MARK_FLAGS = listOf(
        "yerel", "local", "indir", "download",
        "pin", "pinned", "keep_local", "offline", "is_local",
    )

    private val TRUTHY_MARK_VALUES = setOf("1", "true", "yes", "evet")

    /**
     * FD-1b (Faz 19): `islem_gecmisi` artık union alandır — masaüstü
     * `merge_project_data` (`core/drive.py:206`) onu **skaler/LWW** sayıp
     * tabanı kazandırır (kayıp yalnız masaüstü kazanan tarafta olur);
     * Android birleşimi iki tarafın kayıtlarını da korur.
     */
    private val MERGE_OZEL_ALANLAR = setOf(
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
    )

    /**
     * Ofsetsiz (UTC varsayılanı) Drive zaman biçimi.
     *
     * [Faz 15c] Fraksiyon hanesi 1-9: Drive RFC3339'da nanosaniye hassasiyeti
     * döndürebilir; 7+ hane eski biçimde (1-6) çözümleyiciyi düşürürdü → `parseDriveTime`
     * null → `needsPull` false → "güncelleme hiç çekilmedi" sessiz kaybı.
     */
    private val DRIVE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatterBuilder()
        .appendPattern("uuuu-MM-dd'T'HH:mm:ss")
        .optionalStart()
        .appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true)
        .optionalEnd()
        .toFormatter()
        .withResolverStyle(ResolverStyle.STRICT)

    /**
     * `±HH:MM` ofseti taşıyan RFC3339 varyantları; çözüldüğünde UTC'ye çevrilir.
     * Ofset yoksa bu biçim geçersizleşir, [DRIVE_TIME_FORMAT] devreye girer.
     */
    private val DRIVE_TIME_OFFSET_FORMAT: DateTimeFormatter = DateTimeFormatterBuilder()
        .appendPattern("uuuu-MM-dd'T'HH:mm:ss")
        .optionalStart()
        .appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true)
        .optionalEnd()
        .appendOffset("+HH:MM", "Z")
        .toFormatter()
        .withResolverStyle(ResolverStyle.STRICT)

    /** Zaman dizesinin sonunda `±HH:MM` ofseti olup olmadığını gösterir. */
    private val OFSET_DESEN = Regex("""^.*[+-]\d{2}:\d{2}$""")

    fun fileEntryKey(entry: JsonElement?): String? {
        val obj = entry as? JsonObject ?: return null
        truthyText(obj, "id")?.let { return it }
        truthyText(obj, "drive_id")?.let { return it }
        val name = truthyText(obj, "name") ?: return null
        val parent = truthyText(obj, "parent") ?: ""
        return parent + "\u0000" + name
    }

    fun mergeFileEntries(
        localEntries: JsonArray?,
        remoteEntries: JsonArray?,
        deletedIds: Collection<String>? = null,
    ): JsonArray {
        val deleted = deletedIds?.toSet() ?: emptySet()
        val merged = LinkedHashMap<String, JsonObject>()

        fun add(entry: JsonObject) {
            val key = fileEntryKey(entry) ?: return
            if (key in deleted) return
            val current = merged[key]
            if (current == null) {
                merged[key] = entry.deepCopy()
                return
            }
            for ((field, value) in entry.entrySet()) {
                if (!current.has(field) || isEmptyTextField(current.get(field))) {
                    current.add(field, value.deepCopy())
                }
            }
        }

        localEntries?.forEach { element ->
            if (!element.isJsonObject) return@forEach
            val entry = element.asJsonObject
            if (isTruthy(entry.get("deleted")) || isTruthy(entry.get("is_deleted"))) return@forEach
            add(entry)
        }

        remoteEntries?.forEach { element ->
            if (!element.isJsonObject) return@forEach
            val entry = element.asJsonObject
            val key = fileEntryKey(entry)
            val silinmis = isTruthy(entry.get("deleted")) || isTruthy(entry.get("is_deleted"))
            if (silinmis || (key != null && key in deleted)) {
                if (key != null) merged.remove(key)
                return@forEach
            }
            add(entry)
        }

        val result = JsonArray()
        merged.values.forEach { result.add(it) }
        return result
    }

    fun collectDeletedIds(vararg projects: JsonObject?): List<String> {
        val ids = mutableListOf<String>()
        for (project in projects) {
            appendStrings(project?.get("_deleted_file_ids"), ids)
            appendStrings(project?.get("deleted_file_ids"), ids)
        }
        return ids
    }

    fun todoEntryKey(entry: JsonElement?): String? {
        val obj = entry as? JsonObject ?: return null
        val id = obj.get("id") ?: return null
        if (id.isJsonNull) return null
        if (id.isJsonPrimitive) {
            val primitive = id.asJsonPrimitive
            if (primitive.isString && primitive.asString.isEmpty()) return null
            return primitive.asString
        }
        return id.toString()
    }

    fun todoUpdatedAt(entry: JsonElement?): Double {
        val obj = entry as? JsonObject ?: return 0.0
        val value = obj.get("updated_at") ?: return 0.0
        if (value.isJsonNull || !value.isJsonPrimitive) return 0.0
        val primitive = value.asJsonPrimitive
        return when {
            primitive.isBoolean -> if (primitive.asBoolean) 1.0 else 0.0
            primitive.isNumber -> primitive.asDouble
            else -> primitive.asString.toDoubleOrNull() ?: 0.0
        }
    }

    fun collectDeletedTodoIds(vararg projects: JsonObject?): List<String> {
        val ids = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (project in projects) {
            val array = project?.get("deleted_todo_ids") as? JsonArray ?: continue
            for (item in array) {
                val id = elementText(item)
                if (seen.add(id)) ids.add(id)
            }
        }
        return ids
    }

    fun mergeTodoLists(
        baseEntries: JsonArray?,
        otherEntries: JsonArray?,
        deletedIds: Collection<String>? = null,
    ): JsonArray {
        val deleted = deletedIds?.toSet() ?: emptySet()
        val merged = LinkedHashMap<String, JsonObject>()
        val anonim = JsonArray()

        fun take(element: JsonElement) {
            if (!element.isJsonObject) return
            val entry = element.asJsonObject
            val key = todoEntryKey(entry)
            if (key == null) {
                anonim.add(entry.deepCopy())
                return
            }
            if (key in deleted) return
            val current = merged[key]
            if (current == null) {
                merged[key] = entry.deepCopy()
            } else if (todoUpdatedAt(entry) > todoUpdatedAt(current)) {
                merged[key] = entry.deepCopy()
            }
        }

        baseEntries?.forEach { take(it) }
        otherEntries?.forEach { take(it) }

        val result = JsonArray()
        merged.values.forEach { result.add(it) }
        anonim.forEach { result.add(it) }
        return result
    }

    // ── PROSEDÜR LİSTESİ: prosedür bazlı union + tombstone ────────────────────

    fun collectDeletedProcedureIds(vararg projects: JsonObject?): List<String> {
        val ids = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (project in projects) {
            val array = project?.get("deleted_procedure_ids") as? JsonArray ?: continue
            for (item in array) {
                val id = elementText(item).trim()
                if (id.isNotEmpty() && seen.add(id)) ids.add(id)
            }
        }
        return ids
    }

    fun mergeProcedureLists(
        baseEntries: JsonArray?,
        otherEntries: JsonArray?,
        deletedIds: Collection<String>? = null,
    ): JsonArray {
        val deleted = deletedIds?.map { it.trim().lowercase(Locale.ROOT) }?.toSet() ?: emptySet()
        val merged = mutableListOf<JsonObject>()

        fun isDeleted(obj: JsonObject): Boolean {
            val id = truthyText(obj, "id")?.trim()?.lowercase(Locale.ROOT)
            val ad = truthyText(obj, "ad")?.trim()?.lowercase(Locale.ROOT)
            return (id != null && id in deleted) || (ad != null && ad in deleted)
        }

        fun findMatch(obj: JsonObject): Int {
            val id = truthyText(obj, "id")?.trim()
            val ad = truthyText(obj, "ad")?.trim()?.lowercase(Locale.ROOT)
            for (i in merged.indices) {
                val cur = merged[i]
                val curId = truthyText(cur, "id")?.trim()
                val curAd = truthyText(cur, "ad")?.trim()?.lowercase(Locale.ROOT)
                if (!id.isNullOrEmpty() && !curId.isNullOrEmpty() && id == curId) return i
                if (!ad.isNullOrEmpty() && !curAd.isNullOrEmpty() && ad == curAd) return i
            }
            return -1
        }

        fun take(element: JsonElement, isBase: Boolean) {
            if (!element.isJsonObject) return
            val entry = element.asJsonObject
            if (isDeleted(entry)) return
            val idx = findMatch(entry)
            if (idx == -1) {
                merged.add(entry.deepCopy())
            } else {
                val current = merged[idx]
                val entryTs = todoUpdatedAt(entry)
                val currTs = todoUpdatedAt(current)
                if (!isBase && entryTs > currTs && entryTs > 0.0) {
                    val updated = entry.deepCopy()
                    for ((f, v) in current.entrySet()) {
                        if (!updated.has(f) || isEmptyScalarField(updated.get(f))) {
                            updated.add(f, v.deepCopy())
                        }
                    }
                    merged[idx] = updated
                } else {
                    for ((f, v) in entry.entrySet()) {
                        if (!current.has(f) || isEmptyScalarField(current.get(f))) {
                            current.add(f, v.deepCopy())
                        }
                    }
                }
            }
        }

        baseEntries?.forEach { take(it, true) }
        otherEntries?.forEach { take(it, false) }

        val result = JsonArray()
        merged.forEach { result.add(it) }
        return result
    }

    // ── FD-1b (Faz 19): islem_gecmisi union ──────────────────────────────────

    /**
     * Audit girdisi birleştirme anahtarı: `currentHash` varsa o (hash-eşleşen
     * kayıtlar aynı girdidir); yoksa `sha256(tarih+action+detay)` içerik-hash'i.
     */
    fun islemGecmisiEntryKey(entry: JsonElement?): String? {
        val obj = entry as? JsonObject ?: return null
        truthyText(obj, "currentHash")?.let { return it }
        val tarih = truthyText(obj, "tarih") ?: return null
        val ham = tarih + (truthyText(obj, "action") ?: "") + (truthyText(obj, "detay") ?: "")
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest(ham.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * `islem_gecmisi` union: girdi bazlı dedupe ([islemGecmisiEntryKey]) ve
     * sıralama korunur — taban taraf önce, sadece diğer tarafta olan kayıtlar
     * sona eklenir (append-only denetim zinciri union'ı).
     */
    fun mergeIslemGecmisi(baseEntries: JsonArray?, otherEntries: JsonArray?): JsonArray {
        val merged = LinkedHashMap<String, JsonObject>()
        fun take(element: JsonElement) {
            if (!element.isJsonObject) return
            val entry = element.asJsonObject
            val key = islemGecmisiEntryKey(entry) ?: return
            if (key !in merged) merged[key] = entry.deepCopy()
        }
        baseEntries?.forEach { take(it) }
        otherEntries?.forEach { take(it) }
        val result = JsonArray()
        merged.values.forEach { result.add(it) }
        return result
    }

    /**
     * Kimlik (veya yedek anahtar) tabanlı dizi birleştirme:
     * `lab_defteri`, `prosedur_listesi`, `deneyler`, `ornekler` gibi iç listelerde
     * bir tarafın eklediği yeni kayıtların diğer tarafın eski/farklı zamanlı sürümüyle
     * ezilmesini önler. Aynı kimlikli kayıtlarda `updated_at` varsa yeni olan, yoksa
     * `base` kazanır ve eksik alanlar `other`'dan tamamlanır.
     */
    fun mergeObjectArrayByKey(
        baseEntries: JsonArray?,
        otherEntries: JsonArray?,
        keyExtractor: (JsonObject) -> String?,
    ): JsonArray {
        val merged = LinkedHashMap<String, JsonObject>()
        val anonim = JsonArray()

        fun take(element: JsonElement, isBase: Boolean) {
            if (!element.isJsonObject) return
            val entry = element.asJsonObject
            val key = keyExtractor(entry)
            if (key.isNullOrEmpty()) {
                anonim.add(entry.deepCopy())
                return
            }
            val current = merged[key]
            if (current == null) {
                merged[key] = entry.deepCopy()
            } else {
                val entryTs = todoUpdatedAt(entry)
                val currTs = todoUpdatedAt(current)
                if (!isBase && entryTs > currTs && entryTs > 0.0) {
                    val updated = entry.deepCopy()
                    for ((f, v) in current.entrySet()) {
                        if (!updated.has(f) || isEmptyScalarField(updated.get(f))) {
                            updated.add(f, v.deepCopy())
                        }
                    }
                    merged[key] = updated
                } else {
                    for ((f, v) in entry.entrySet()) {
                        if (!current.has(f) || isEmptyScalarField(current.get(f))) {
                            current.add(f, v.deepCopy())
                        }
                    }
                }
            }
        }

        baseEntries?.forEach { take(it, true) }
        otherEntries?.forEach { take(it, false) }

        val result = JsonArray()
        merged.values.forEach { result.add(it) }
        anonim.forEach { result.add(it) }
        return result
    }

    fun mergeProjectData(
        base: JsonObject?,
        other: JsonObject?,
        uploadsDir: String? = null,
    ): JsonObject {
        val baseObj = base ?: JsonObject()
        val otherObj = other ?: JsonObject()
        val merged = baseObj.deepCopy()

        for ((key, value) in otherObj.entrySet()) {
            if (key in MERGE_OZEL_ALANLAR) continue
            if (!merged.has(key) || isEmptyScalarField(merged.get(key))) {
                merged.add(key, value.deepCopy())
            }
        }

        val deletedFileIds = collectDeletedIds(baseObj, otherObj)
        val dosyalar = mergeFileEntries(
            baseObj.get("dosyalar") as? JsonArray,
            otherObj.get("dosyalar") as? JsonArray,
            deletedFileIds,
        )
        sanitizeForeignFilePaths(dosyalar, uploadsDir)
        merged.add("dosyalar", dosyalar)

        val deletedTodoIds = collectDeletedTodoIds(baseObj, otherObj)
        val deletedTodoArray = JsonArray()
        deletedTodoIds.forEach { deletedTodoArray.add(it) }
        merged.add("deleted_todo_ids", deletedTodoArray)

        val todoList = mergeTodoLists(
            baseObj.get("todo_list") as? JsonArray,
            otherObj.get("todo_list") as? JsonArray,
            deletedTodoIds,
        )
        merged.add("todo_list", todoList)

        // FD-1b (Faz 19): audit union — iki taraftaki islem_gecmisi kayıtları
        // girdi bazlı (currentHash) dedupe ile korunur. Alan hiç yoksa dokunulmaz.
        val gecmisBase = baseObj.get("islem_gecmisi") as? JsonArray
        val gecmisOther = otherObj.get("islem_gecmisi") as? JsonArray
        if (gecmisBase != null || gecmisOther != null) {
            merged.add("islem_gecmisi", mergeIslemGecmisi(gecmisBase, gecmisOther))
        }

        // Lab defteri union: tablette veya masaüstünde eklenen notlar kaybolmasın
        val defterBase = (baseObj.get("lab_defteri") as? JsonArray) ?: (baseObj.get("lab_notebook") as? JsonArray)
        val defterOther = (otherObj.get("lab_defteri") as? JsonArray) ?: (otherObj.get("lab_notebook") as? JsonArray)
        if (defterBase != null || defterOther != null) {
            merged.add(
                "lab_defteri",
                mergeObjectArrayByKey(defterBase, defterOther) { o ->
                    truthyText(o, "id")
                        ?: truthyText(o, "tarih")
                        ?: truthyText(o, "timestamp")
                },
            )
        }

        // Silinen prosedürler tombstone union (yalnızca kaynakta varsa eklenir)
        val deletedProcIds = collectDeletedProcedureIds(baseObj, otherObj)
        if (baseObj.has("deleted_procedure_ids") || otherObj.has("deleted_procedure_ids") || deletedProcIds.isNotEmpty()) {
            val deletedProcArray = JsonArray()
            deletedProcIds.forEach { deletedProcArray.add(it) }
            merged.add("deleted_procedure_ids", deletedProcArray)
        }

        // Prosedür listesi union
        val prosBase = (baseObj.get("prosedur_listesi") as? JsonArray) ?: (baseObj.get("procedures") as? JsonArray)
        val prosOther = (otherObj.get("prosedur_listesi") as? JsonArray) ?: (otherObj.get("procedures") as? JsonArray)
        if (prosBase != null || prosOther != null) {
            val birlesikProsedurler = mergeProcedureLists(prosBase, prosOther, deletedProcIds)
            if (baseObj.has("prosedur_listesi") || otherObj.has("prosedur_listesi") || !baseObj.has("procedures")) {
                merged.add("prosedur_listesi", birlesikProsedurler)
            }
            if (baseObj.has("procedures") || otherObj.has("procedures")) {
                merged.add("procedures", birlesikProsedurler.deepCopy())
            }
        }

        // Deneyler union (deneyler / experiments)
        val deneyBase = (baseObj.get("deneyler") as? JsonArray) ?: (baseObj.get("experiments") as? JsonArray)
        val deneyOther = (otherObj.get("deneyler") as? JsonArray) ?: (otherObj.get("experiments") as? JsonArray)
        if (deneyBase != null || deneyOther != null) {
            val birlesikDeneyler = mergeObjectArrayByKey(deneyBase, deneyOther) { o ->
                truthyText(o, "id") ?: truthyText(o, "ad")
            }
            if (baseObj.has("deneyler") || otherObj.has("deneyler")) {
                merged.add("deneyler", birlesikDeneyler)
            }
            if (baseObj.has("experiments") || otherObj.has("experiments")) {
                merged.add("experiments", birlesikDeneyler.deepCopy())
            }
        }

        // Örnekler union (ornekler / samples)
        val ornekBase = (baseObj.get("ornekler") as? JsonArray) ?: (baseObj.get("samples") as? JsonArray)
        val ornekOther = (otherObj.get("ornekler") as? JsonArray) ?: (otherObj.get("samples") as? JsonArray)
        if (ornekBase != null || ornekOther != null) {
            val birlesikOrnekler = mergeObjectArrayByKey(ornekBase, ornekOther) { o ->
                truthyText(o, "id") ?: truthyText(o, "kod") ?: truthyText(o, "sample_code")
            }
            if (baseObj.has("ornekler") || otherObj.has("ornekler")) {
                merged.add("ornekler", birlesikOrnekler)
            }
            if (baseObj.has("samples") || otherObj.has("samples")) {
                merged.add("samples", birlesikOrnekler.deepCopy())
            }
        }

        return merged
    }

    fun sanitizeForeignFilePaths(entries: JsonArray, uploadsDir: String?): JsonArray {
        if (entries.size() == 0 || uploadsDir.isNullOrEmpty()) return entries
        val uploads = File(uploadsDir)
        for (element in entries) {
            if (!element.isJsonObject) continue
            val entry = element.asJsonObject
            val type = entry.get("type")
            if (type != null && type.isJsonPrimitive && type.asJsonPrimitive.isString &&
                type.asJsonPrimitive.asString == "folder"
            ) {
                continue
            }
            val pathElement = entry.get("path")
            val path = if (pathElement != null && isTruthy(pathElement)) {
                elementText(pathElement)
            } else {
                ""
            }
            if (PathUtil.isUsableLocalPath(path)) continue
            val nameElement = entry.get("name")
            val name = if (nameElement != null && isTruthy(nameElement)) {
                elementText(nameElement)
            } else {
                "dosya"
            }
            entry.addProperty("path", PathUtil.localCacheTarget(path, name, uploads).path)
        }
        return entries
    }

    /**
     * Drive `modifiedTime` dizesini epoch milisaniyeye çevirir.
     *
     * [Faz 15c] Tolerans: 1-9 haneli kesirli saniye, `Z` (büyük/küçük harf), `t` ayıracı,
     * ondalık virgül, kenar boşlukları ve `±HH:MM` ofseti (UTC'ye çevrilir).
     * Okunamayan her girdi **null** döner — asla fırlatmaz; null durumunda çağrı tarafı
     * (`needsPull`) false üretir ve senkron "denetim" yoluna düşer (sessiz kayıp kapalı).
     */
    fun parseDriveTime(iso: String?): Long? {
        if (iso.isNullOrEmpty()) return null
        // RFC3339 küçük harfli `t`/`z` varyantları ve ondalık virgül tolere edilir.
        // Büyük harfe çekmek rakamları ve separatorları değiştirmez.
        val temiz = iso.trim().replace(',', '.').uppercase(Locale.ROOT)
        if (temiz.isEmpty()) return null
        val govde = temiz.removeSuffix("Z")
        return try {
            if (OFSET_DESEN.matches(govde)) {
                OffsetDateTime.parse(govde, DRIVE_TIME_OFFSET_FORMAT).toInstant().toEpochMilli()
            } else {
                LocalDateTime.parse(govde, DRIVE_TIME_FORMAT)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            }
        } catch (e: Exception) {
            null
        }
    }

    fun needsPull(
        localMtimeMs: Long?,
        cloudModifiedTime: String?,
        toleranceSec: Double = 10.0,
    ): Boolean {
        val cloudMs = parseDriveTime(cloudModifiedTime) ?: return false
        if (localMtimeMs == null) return true
        return (cloudMs - localMtimeMs) / 1000.0 > toleranceSec
    }

    fun wantsLocalCopy(entry: JsonElement?): Boolean {
        val obj = entry as? JsonObject ?: return false
        val policyElement = obj.get("storage_policy")
        val policyRaw = if (policyElement != null && isTruthy(policyElement)) {
            elementText(policyElement)
        } else {
            "AUTO"
        }
        val policy = policyRaw.trim().uppercase(Locale.ROOT)
        if (policy in LOCAL_MARK_STORAGE_POLICIES) return true
        if (policy == "FORCE_CLOUD") return false
        for (flag in LOCAL_MARK_FLAGS) {
            val value = obj.get(flag) ?: continue
            if (!value.isJsonPrimitive) continue
            val primitive = value.asJsonPrimitive
            if (primitive.isBoolean && primitive.asBoolean) return true
            if (primitive.isString &&
                primitive.asString.trim().lowercase(Locale.ROOT) in TRUTHY_MARK_VALUES
            ) {
                return true
            }
        }
        return false
    }

    private fun isTruthy(element: JsonElement?): Boolean {
        if (element == null || element.isJsonNull) return false
        if (element.isJsonPrimitive) {
            val primitive = element.asJsonPrimitive
            return when {
                primitive.isBoolean -> primitive.asBoolean
                primitive.isNumber -> primitive.asDouble != 0.0
                else -> primitive.asString.isNotEmpty()
            }
        }
        if (element.isJsonArray) return element.asJsonArray.size() > 0
        if (element.isJsonObject) return element.asJsonObject.size() > 0
        return false
    }

    private fun elementText(element: JsonElement): String =
        if (element.isJsonPrimitive) element.asJsonPrimitive.asString else element.toString()

    private fun truthyText(obj: JsonObject, key: String): String? {
        val element = obj.get(key) ?: return null
        if (!isTruthy(element)) return null
        return elementText(element)
    }

    private fun isEmptyTextField(element: JsonElement?): Boolean {
        if (element == null || element.isJsonNull) return true
        if (element.isJsonPrimitive) {
            val primitive = element.asJsonPrimitive
            return primitive.isString && primitive.asString.isEmpty()
        }
        return false
    }

    private fun isEmptyScalarField(element: JsonElement?): Boolean {
        if (element == null || element.isJsonNull) return true
        if (element.isJsonPrimitive) {
            val primitive = element.asJsonPrimitive
            if (primitive.isString) return primitive.asString.isEmpty()
            return false
        }
        if (element.isJsonArray) return element.asJsonArray.size() == 0
        if (element.isJsonObject) return element.asJsonObject.size() == 0
        return false
    }

    private fun appendStrings(element: JsonElement?, target: MutableList<String>) {
        val array = element as? JsonArray ?: return
        for (item in array) target.add(elementText(item))
    }
}
