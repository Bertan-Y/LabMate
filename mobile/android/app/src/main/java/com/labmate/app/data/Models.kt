package com.labmate.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import com.labmate.app.logic.OrnekKodUretici
import java.util.UUID
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class Project(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("ad") var ad: String,
    @SerializedName("baslangic") val baslangic: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
    @SerializedName("dosyalar") var dosyalar: java.util.concurrent.CopyOnWriteArrayList<ProjectFile> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("todo_list") var todoList: java.util.concurrent.CopyOnWriteArrayList<TodoItem> = java.util.concurrent.CopyOnWriteArrayList(),
    // K2 köprüsü (Faz 18): birincil anahtar masaüstündür (`backend_web.py:2820`);
    // eski Android dosyalarındaki `lab_notebook`/`procedures` alternate ile okunur.
    @SerializedName(value = "lab_defteri", alternate = ["lab_notebook"]) var labNotebook: java.util.concurrent.CopyOnWriteArrayList<NotebookEntry> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName(value = "prosedur_listesi", alternate = ["procedures"]) var procedures: java.util.concurrent.CopyOnWriteArrayList<Procedure> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("logs") var logs: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("sync_enabled") var syncEnabled: Boolean = false,
    @SerializedName("drive_id") var driveId: String? = null,
    @SerializedName("ortaklar") var ortaklar: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("is_encrypted") var isEncrypted: Boolean = false,
    @SerializedName(value = "ornekler", alternate = ["samples"]) var samples: java.util.concurrent.CopyOnWriteArrayList<SampleMaster> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("inventory") var inventory: java.util.concurrent.CopyOnWriteArrayList<InventoryItem> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("owner_email") var ownerEmail: String? = null,
    @SerializedName(value = "deneyler", alternate = ["experiments"]) var experiments: java.util.concurrent.CopyOnWriteArrayList<Experiment> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("envanter_migrated") var envanterMigrated: Boolean = false,
    @SerializedName("updated_at") var updatedAt: String? = null,
    @SerializedName("atanabilir_kisiler") var atanabilirKisiler: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("shared_drive_folder_id") var sharedDriveFolderId: String? = null
) {
    constructor() : this(ad = "")

    /** Set when the on-disk file could not be decrypted or parsed; never persisted to JSON. */
    @Transient var loadError: String? = null

    /** Original filename on disk, for diagnostics when [loadError] is set. */
    @Transient var sourceFileName: String? = null

    val isReadable: Boolean get() = loadError == null

    fun setExtra(key: String, value: JsonElement) {
        JsonExtras.put(JsonExtras.PROJECT, id, key, value)
    }

    fun getExtra(): Map<String, JsonElement> = JsonExtras.snapshot(JsonExtras.PROJECT, id)
}

enum class ExperimentStatus {
    ACTIVE, FINISHED, CANCELLED
}

@androidx.compose.runtime.Stable
data class ProtokolSapmasi(
    @SerializedName("id") var id: String = UUID.randomUUID().toString(),
    @SerializedName("zaman") var zaman: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
    @SerializedName("adim_index") val adimIndex: Int? = null,
    @SerializedName("adim_metni") val adimMetni: String? = null,
    @SerializedName("kategori") var kategori: String = "SURE", // SURE, SICAKLIK, MIKTAR, REAKTIF, CIHAZ, DIGER
    @SerializedName("planlanan") val planlanan: String? = null,
    @SerializedName("gerceklesen") val gerceklesen: String? = null,
    @SerializedName("aciklama") var aciklama: String = "",
    @SerializedName("ciddiyet") var ciddiyet: String = "DUSUK", // DUSUK, ORTA, YUKSEK
    @SerializedName("yazar") var yazar: String = ""
)

@androidx.compose.runtime.Stable
data class Experiment(
    @SerializedName("id") var id: String = UUID.randomUUID().toString(),
    @SerializedName("ad") var ad: String,
    @SerializedName("baslangic_zamani") var baslangicZamani: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
    @SerializedName(value = "planlananBitis", alternate = ["planlanan_bitis"]) var planlananBitis: String,
    @SerializedName("durum") var durum: ExperimentStatus = ExperimentStatus.ACTIVE,
    @SerializedName("arastirmacilar") var arastirmacilar: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(listOf("Araştırmacı")),
    @SerializedName("sample_ids") var sampleIds: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("procedure_ids") var procedureIds: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("setup_ids") var setupIds: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    // Deneye özel örnek kodu: sampleId → kod. Yok/boş ise örneğin global
    // `sample_code`'u geçerlidir (etkinOrnekKodu). Bilinen alan → extras'a düşmez.
    @SerializedName("ornek_kodlari") val ornekKodlari: MutableMap<String, String>? = null,
    @SerializedName("sapmalar") var sapmalar: java.util.concurrent.CopyOnWriteArrayList<ProtokolSapmasi> = java.util.concurrent.CopyOnWriteArrayList(),
    // Opsiyonel Deney Sorumlusu (Faz 27)
    @SerializedName(value = "sorumlu", alternate = ["responsible"]) var sorumlu: String? = null,
    // Deney defteri adımları — otomatik düşülen kayıt satırları (Petri zon/pasaj/cryo).
    @SerializedName("adimlar") var adimlar: java.util.concurrent.CopyOnWriteArrayList<DeneyAdimi> = java.util.concurrent.CopyOnWriteArrayList()
)

@androidx.compose.runtime.Stable
data class PostponeRequest(
    @SerializedName("id") var id: String = UUID.randomUUID().toString(),
    @SerializedName("requested_by") var requestedBy: String = "",
    @SerializedName("previous_date") var previousDate: String = "",
    @SerializedName("requested_date") var requestedDate: String = "",
    @SerializedName("reason") var reason: String = "",
    @SerializedName("approver") var approver: String = "",
    @SerializedName("status") var status: String = "PENDING", // PENDING, APPROVED, REJECTED
    @SerializedName("decided_by") var decidedBy: String? = null,
    @SerializedName("decided_at") var decidedAt: String? = null
)

data class TodoItem(
    // var: masaüstü görevlerinde `id` yoksa Gson null bırakır; normalize() doldurur.
    @SerializedName("id") var id: String = UUID.randomUUID().toString(),
    @SerializedName("task") var task: String,
    // K3 köprüsü (Faz 18): masaüstü anahtarı birincil (`backend_web.py:2724,2735`),
    // eski Android anahtarı alternate ile okunur; yazımada ikisi de üretilir
    // (DesktopBridge.applyDesktopWriteBridges).
    @SerializedName(value = "desc", alternate = ["description"]) var description: String = "",
    @SerializedName(value = "completed", alternate = ["done"]) var done: Boolean = false,
    @SerializedName("date") var date: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
    @SerializedName("due_date") var dueDate: String? = null,
    @SerializedName("assignee") var assignee: String = "Araştırmacı",
    @com.google.gson.annotations.JsonAdapter(AssignedToListAdapter::class)
    @SerializedName("assigned_to") var assignedTo: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("completed_by") var completedBy: String = "",
    @SerializedName("reminders") var reminders: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(), // e.g., "10m", "1h", "1d"
    @SerializedName("attached_procedures") var attachedProcedures: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(), // Procedure names or IDs
    @SerializedName("attachments") var attachments: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(), // File paths or URIs
    // Faz 27: Haftalık Deney Planlayıcı & Yetki/Erteleme Alanları
    @SerializedName(value = "experiment_id", alternate = ["bagli_deney_id"]) var experimentId: String? = null,
    @SerializedName("plan_date") var planDate: String? = null,
    @SerializedName("task_status") var taskStatus: String = "PLANNED", // PLANNED, DONE, CANCELLED, POSTPONE_PENDING
    @SerializedName("created_by") var createdBy: String = "",
    @SerializedName("cancelled_by") var cancelledBy: String = "",
    @SerializedName("postpone_request") var postponeRequest: PostponeRequest? = null
)

data class NotebookEntry(
    // K2 (Faz 18): masaüstü girdileri `id` taşır (backend_web.py:2603); modelde
    // yoksa extras eşleşmesi sıra numarasına kalır ve silme kaydırmalarında
    // girdi bazlı bilinmeyen alanlar yanlış girdiye sızmak zorunda kalırdı.
    @SerializedName("id") var id: String = UUID.randomUUID().toString(),
    // var: masaüstü girdilerinde Gson Unsafe tahsisi null bırakır; normalize() doldurur (K2)
    @SerializedName("timestamp") var timestamp: String = LabDefteriTarih.simdi(),
    @SerializedName("note") var note: String,
    @SerializedName("yapanlar") var yapanlar: List<String> = listOf("Araştırmacı"),
    @SerializedName("images") var images: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("procedures") var procedures: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("attached_setups") var attachedSetups: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("attached_samples") var attachedSamples: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("reviews") var reviews: java.util.concurrent.CopyOnWriteArrayList<PeerReview> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("protocol") var protocol: java.util.concurrent.CopyOnWriteArrayList<ProcedureStep> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("citations") var citations: java.util.concurrent.ConcurrentHashMap<String, String> = java.util.concurrent.ConcurrentHashMap(),
    @SerializedName("is_emergency") var isEmergency: Boolean = false,
    @SerializedName("experiment_id") var experimentId: String? = null
)

@androidx.compose.runtime.Stable
data class PeerReview(
    @SerializedName("reviewer") val reviewer: String,
    @SerializedName("comment") val comment: String,
    @SerializedName("approved") val approved: Boolean,
    @SerializedName("timestamp") val timestamp: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
)

@androidx.compose.runtime.Stable
data class ProcedureStep(
    @SerializedName("type") val type: String, // "ACTION", "WAIT", "ADD_SUBSTANCE" or "MEASUREMENT"
    @SerializedName("action") val action: String = "",
    @SerializedName("duration_seconds") val durationSeconds: Int = 0,
    @SerializedName("description") val description: String = "",
    @SerializedName("completed_at") var completedAt: String? = null,
    // AddSubstanceStep fields
    @SerializedName("substance_name") val substanceName: String? = null,
    @SerializedName("substance_type") val substanceType: SubstanceType? = null,
    @SerializedName("amount") val amount: String? = null,
    @SerializedName("measured_value") val measuredValue: String? = null,
    @SerializedName("unit") val unit: String? = null
)

/**
 * Gson Unsafe reflection ile deserialize edilen adımlarda eksik/null kalan
 * non-null String alanları güvenli varsayılanlarla yeniler (`copy()` NPE önlemi).
 */
fun ProcedureStep.normalize(): ProcedureStep {
    val safeType = (type as Any?) as? String
    val safeAction = (action as Any?) as? String ?: ""
    val safeDescription = (description as Any?) as? String ?: ""
    return ProcedureStep(
        type = if (safeType.isNullOrBlank()) "ACTION" else safeType,
        action = safeAction,
        durationSeconds = durationSeconds,
        description = safeDescription,
        completedAt = completedAt,
        substanceName = substanceName,
        substanceType = substanceType,
        amount = amount,
        measuredValue = measuredValue,
        unit = unit
    )
}

private fun normalizeProcedureSteps(
    steps: java.util.concurrent.CopyOnWriteArrayList<ProcedureStep>?
): java.util.concurrent.CopyOnWriteArrayList<ProcedureStep> {
    if (steps == null) return java.util.concurrent.CopyOnWriteArrayList()
    val temiz = java.util.concurrent.CopyOnWriteArrayList<ProcedureStep>()
    steps.forEach { st ->
        if (st != null) temiz.add(st.normalize())
    }
    return temiz
}

data class Procedure(
    // var: masaüstü girdilerinde `id` yok → Unsafe null; normalize() kimlik üretir (K2)
    @SerializedName("id") var id: String = UUID.randomUUID().toString(),
    @SerializedName("ad") var ad: String,
    @SerializedName("malzemeler") var malzemeler: java.util.concurrent.CopyOnWriteArrayList<Ingredient> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("beklemeler") var beklemeler: java.util.concurrent.CopyOnWriteArrayList<TimerStep> = java.util.concurrent.CopyOnWriteArrayList(),
    // K2 tip köprüsü: masaüstü `adimlar[{baslik,icerik}]` ↔ Android düz metin (Faz 18)
    @com.google.gson.annotations.JsonAdapter(ProcedureAdimlarAdapter::class)
    @SerializedName("adimlar") var adimlar: String = "",
    @SerializedName("protocol_steps") var protocolSteps: java.util.concurrent.CopyOnWriteArrayList<ProcedureStep> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("experiment_id") var experimentId: String? = null,
    // Kopya üretiminde `experiment_id` temizlenir (masaüstü `bagli_deney_id`);
    // kaynak deneyin adı yalnız bu alanda yaşar ve arayüzde rozetin altında gösterilir.
    @SerializedName("kaynak_deney_ad") var sourceExperimentName: String? = null
)

@androidx.compose.runtime.Stable
data class TimerStep(
    @SerializedName("id") val id: String = java.util.UUID.randomUUID().toString(),
    @SerializedName("label") var label: String,
    @SerializedName("duration_seconds") var durationSeconds: Int
)

@androidx.compose.runtime.Stable
data class Ingredient(
    // K2 malzeme köprüsü (Faz 18): masaüstü anahtarları alternate ile okunur,
    // yazımada ikisi de üretilir (DesktopBridge.bridgeProsedurListesi).
    @SerializedName(value = "isim", alternate = ["name"]) var isim: String,
    @SerializedName(value = "miktar", alternate = ["amount"]) var miktar: String,
    @SerializedName(value = "birim", alternate = ["unit"]) var birim: String,
    @SerializedName(value = "inventory_id", alternate = ["env_id"]) var inventoryId: String? = null,
    @SerializedName(value = "aciklama", alternate = ["description"]) var aciklama: String = "",
    // Çözelti ve molar derişim desteği
    @SerializedName(value = "derisim_birimi", alternate = ["concentration_unit"]) var derisimBirimi: String? = null,
    @SerializedName(value = "hazirlama_hacmi_ml", alternate = ["target_volume_ml"]) var hazirlamaHacmiMl: Double? = null,
    @SerializedName(value = "mol_agirligi", alternate = ["mw", "molecular_weight"]) var molAgirligi: Double? = null
) {
    /**
     * Bu malzemenin derişim/çözelti (M, mM, µM, % w/v, % v/v) olarak tanımlanıp tanımlanmadığını döner.
     */
    val isCozelti: Boolean
        get() {
            val b = (derisimBirimi ?: birim).trim().lowercase()
            return b == "m" || b == "mm" || b == "µm" || b == "um" || b == "%" || b.startsWith("%")
        }
}

@androidx.compose.runtime.Stable
data class InventoryItem(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("name") var name: String,
    @SerializedName("current_amount") var currentAmount: Double,
    @SerializedName("unit") var unit: String,
    @SerializedName("expiry_date") var expiryDate: String? = null,
    @SerializedName("storage_condition") var storageCondition: String? = null,
    @SerializedName("location") var location: String? = null,
    @SerializedName("extra_info") var extraInfo: String? = null,
    @SerializedName("alert_threshold") var alertThreshold: Double? = null
)

data class ProjectFile(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("name") val name: String,
    @SerializedName("type") val type: String, // "file" or "folder"
    @SerializedName("path") var path: String = "",
    @SerializedName("drive_id") var driveId: String? = null,
    @SerializedName("parent") var parent: String = "",
    @SerializedName("uploaded_by") var uploadedBy: String = android.os.Build.MODEL,
    @SerializedName("uploaded_date") var uploadedDate: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
    @SerializedName("last_edited_by") var lastEditedBy: String = android.os.Build.MODEL,
    @SerializedName("last_edited_date") var lastEditedDate: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
    @SerializedName("versions") var versions: java.util.concurrent.CopyOnWriteArrayList<FileVersion> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("activities") var activities: java.util.concurrent.CopyOnWriteArrayList<ActivityLog> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("comments") var comments: java.util.concurrent.CopyOnWriteArrayList<FileComment> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("tags") var tags: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("related_file_ids") var relatedFileIds: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("experiment_setup") var experimentSetupContainer: ExperimentSetupContainer? = null,
    @SerializedName("last_opened_at") var lastOpenedAt: String? = null,
    @SerializedName("access_count") var accessCount: Int = 0,
    @SerializedName("storage_policy") var storagePolicy: String = "AUTO",
    @SerializedName("is_evicted") var isEvicted: Boolean = false
) {
    fun setExtra(key: String, value: JsonElement) {
        JsonExtras.put(JsonExtras.FILE, id, key, value)
    }

    fun getExtra(): Map<String, JsonElement> = JsonExtras.snapshot(JsonExtras.FILE, id)

    val experimentSetup: ExperimentSetup?
        get() = when (experimentSetupContainer?.setupType) {
            "MICROPLATE" -> Microplate(
                id = experimentSetupContainer!!.id,
                type = experimentSetupContainer!!.plateType ?: PlateType.WELL_96,
                wells = experimentSetupContainer!!.wells ?: emptyMap()
            )
            "TUBERACK" -> DynamicTubeRack(
                id = experimentSetupContainer!!.id,
                tubes = experimentSetupContainer!!.tubes ?: java.util.concurrent.CopyOnWriteArrayList()
            )
            "BOTTLE" -> LabBottleSetup(
                id = experimentSetupContainer!!.id,
                volumeMl = experimentSetupContainer!!.volumeMl ?: 1000.0,
                wellData = experimentSetupContainer!!.wells?.get("BOTTLE_MAIN") ?: WellData("BOTTLE_MAIN")
            )
            "PETRI" -> PetriSetup(
                id = experimentSetupContainer!!.id,
                petris = experimentSetupContainer!!.petris ?: java.util.concurrent.CopyOnWriteArrayList()
            )
            "ERLEN" -> ErlenSetup(
                id = experimentSetupContainer!!.id,
                erlens = experimentSetupContainer!!.erlens ?: java.util.concurrent.CopyOnWriteArrayList()
            )
            else -> null
        }
}

data class FileComment(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("author") val author: String = android.os.Build.MODEL,
    @SerializedName("timestamp") val timestamp: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
    @SerializedName("content") var content: String,
    @SerializedName("row") val row: Int? = null,
    @SerializedName("col") val col: Int? = null,
    @SerializedName("is_resolved") var isResolved: Boolean = false,
    @SerializedName("mentions") var mentions: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList()
)

data class ActivityLog(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("timestamp") val timestamp: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
    @SerializedName("user") val user: String = android.os.Build.MODEL,
    @SerializedName("action") val action: String,
    @SerializedName("details") val details: String = ""
)

data class FileVersion(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("timestamp") val timestamp: String,
    @SerializedName("path") val path: String,
    @SerializedName("note") val note: String = "",
    @SerializedName("diffSummary") val diffSummary: String? = null
)

data class CellData(
    @SerializedName("value") var value: String = "",
    @SerializedName("formula") var formula: String? = null,
    @SerializedName("is_bold") var isBold: Boolean = false,
    @SerializedName("is_italic") var isItalic: Boolean = false,
    @SerializedName("background_color") var backgroundColor: String? = null,
    @SerializedName("text_color") var textColor: String? = null,
    @SerializedName("row_span") var rowSpan: Int = 1,
    @SerializedName("col_span") var colSpan: Int = 1
)

@Suppress("SENSELESS_COMPARISON", "UNCHECKED_CAST")
fun Project.normalize(): Project {
    if (this == null) return this

    if (dosyalar == null) {
        dosyalar = java.util.concurrent.CopyOnWriteArrayList()
    } else {
        dosyalar.forEach { file ->
            if (file != null) {
                if (file.versions == null) file.versions = java.util.concurrent.CopyOnWriteArrayList()
                if (file.activities == null) file.activities = java.util.concurrent.CopyOnWriteArrayList()
                if (file.comments == null) file.comments = java.util.concurrent.CopyOnWriteArrayList()
                else {
                    file.comments.forEach { comment ->
                        if (comment != null && comment.mentions == null) {
                            comment.mentions = java.util.concurrent.CopyOnWriteArrayList()
                        }
                    }
                }
                if (file.tags == null) file.tags = java.util.concurrent.CopyOnWriteArrayList()
                if (file.relatedFileIds == null) file.relatedFileIds = java.util.concurrent.CopyOnWriteArrayList()
            }
        }
    }

    if (todoList == null) {
        todoList = java.util.concurrent.CopyOnWriteArrayList()
    } else {
        todoList.forEach { item ->
            if (item != null) {
                // Masaüstü görevlerinde eksik alanlar Gson Unsafe ile null kalır →
                // TodoTab/TodoDetailScreen'de NPE ile çökme. Burada doldurulur.
                if (item.id == null || item.id.isBlank()) item.id = UUID.randomUUID().toString()
                if (item.task == null) item.task = ""
                if (item.description == null) item.description = ""
                if (item.date == null) item.date = ""
                if (item.reminders == null) item.reminders = java.util.concurrent.CopyOnWriteArrayList()
                if (item.assignedTo == null) item.assignedTo = java.util.concurrent.CopyOnWriteArrayList()
                if (item.completedBy == null) item.completedBy = ""
                if (item.attachedProcedures == null) item.attachedProcedures = java.util.concurrent.CopyOnWriteArrayList()
                if (item.attachments == null) item.attachments = java.util.concurrent.CopyOnWriteArrayList()
                if (item.createdBy == null) item.createdBy = ""
                if (item.cancelledBy == null) item.cancelledBy = ""
                if (item.taskStatus == null || item.taskStatus.isBlank()) {
                    item.taskStatus = if (item.done) "DONE" else "PLANNED"
                } else if (item.done && item.taskStatus == "PLANNED") {
                    item.taskStatus = "DONE"
                } else if (item.taskStatus == "DONE") {
                    item.done = true
                }
                item.postponeRequest?.let { pr ->
                    if (pr.id == null || pr.id.isBlank()) pr.id = UUID.randomUUID().toString()
                    if (pr.requestedBy == null) pr.requestedBy = ""
                    if (pr.previousDate == null) pr.previousDate = ""
                    if (pr.requestedDate == null) pr.requestedDate = ""
                    if (pr.reason == null) pr.reason = ""
                    if (pr.approver == null) pr.approver = ""
                    if (pr.status == null || pr.status.isBlank()) pr.status = "PENDING"
                }
                // K3 okuma köprüsü (Faz 18): assigned_to (masaüstü liste) ↔ assignee (JSON metni).
                // Listedeki değer her zaman kazanır; liste boşsa ve assignee gerçek bir
                // ad taşıyorsa (yer tutucu "Araştırmacı" değil) ters köprü kurulur.
                if (item.assignee == null) item.assignee = DesktopBridge.ATAMA_VARSAYILAN
                if (item.assignedTo.isNotEmpty()) {
                    item.assignee = item.assignedTo.joinToString(", ")
                } else if (item.assignee.isNotBlank() && item.assignee != DesktopBridge.ATAMA_VARSAYILAN) {
                    item.assignedTo = java.util.concurrent.CopyOnWriteArrayList(
                        item.assignee.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    )
                }
            }
        }
    }

    if (labNotebook == null) {
        labNotebook = java.util.concurrent.CopyOnWriteArrayList()
    } else {
        labNotebook.forEach { entry ->
            if (entry != null) {
                if (entry.images == null) entry.images = java.util.concurrent.CopyOnWriteArrayList()
                if (entry.procedures == null) entry.procedures = java.util.concurrent.CopyOnWriteArrayList()
                if (entry.attachedSetups == null) entry.attachedSetups = java.util.concurrent.CopyOnWriteArrayList()
                if (entry.attachedSamples == null) entry.attachedSamples = java.util.concurrent.CopyOnWriteArrayList()
                if (entry.yapanlar == null) entry.yapanlar = listOf("Araştırmacı")
                // K2: masaüstü girdilerinde timestamp/note yok → Gson Unsafe null bırakır;
                // UI null güvenliği için doldurulur. Masaüstü alanları (tarih/icerik/kimler
                // /tur/undeletable …) girdi extras'ından aynen korunur.
                if (entry.id == null) entry.id = UUID.randomUUID().toString()
                val hamTarih = entry.timestamp?.trim().orEmpty().ifEmpty {
                    JsonExtras.snapshot(JsonExtras.NOTE, entry.id)["tarih"]
                        ?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                }
                entry.timestamp = LabDefteriTarih.normalize(hamTarih)
                if (entry.note == null) entry.note = ""
                if (entry.reviews == null) entry.reviews = java.util.concurrent.CopyOnWriteArrayList()
                entry.protocol = normalizeProcedureSteps(entry.protocol)
                if (entry.citations == null) entry.citations = java.util.concurrent.ConcurrentHashMap()
            }
        }
        val siraliNotlar = labNotebook.filterNotNull()
            .sortedBy { LabDefteriTarih.epochMillis(it.timestamp) ?: Long.MIN_VALUE }
        labNotebook = java.util.concurrent.CopyOnWriteArrayList(siraliNotlar)
    }

    if (procedures == null) {
        procedures = java.util.concurrent.CopyOnWriteArrayList()
    } else {
        val temizListe = java.util.concurrent.CopyOnWriteArrayList<Procedure>()
        val gorulenIdler = mutableSetOf<String>()
        procedures.forEach { proc ->
            if (proc != null) {
                if (proc.ad == null) proc.ad = ""
                if (proc.adimlar == null) proc.adimlar = ""
                if (proc.malzemeler == null) {
                    proc.malzemeler = java.util.concurrent.CopyOnWriteArrayList()
                } else {
                    val temizMalzemeler = java.util.concurrent.CopyOnWriteArrayList<Ingredient>()
                    proc.malzemeler.forEach { ing ->
                        if (ing != null) {
                            if (ing.isim == null) ing.isim = ""
                            if (ing.miktar == null) ing.miktar = ""
                            if (ing.birim == null) ing.birim = ""
                            if (ing.aciklama == null) ing.aciklama = ""
                            temizMalzemeler.add(ing)
                        }
                    }
                    proc.malzemeler = temizMalzemeler
                }
                if (proc.beklemeler == null) {
                    proc.beklemeler = java.util.concurrent.CopyOnWriteArrayList()
                } else {
                    val temizBeklemeler = java.util.concurrent.CopyOnWriteArrayList<TimerStep>()
                    proc.beklemeler.forEach { b ->
                        if (b != null) {
                            if (b.label == null) b.label = ""
                            temizBeklemeler.add(b)
                        }
                    }
                    proc.beklemeler = temizBeklemeler
                }
                proc.protocolSteps = normalizeProcedureSteps(proc.protocolSteps)
                if (proc.id.isNullOrBlank() || !gorulenIdler.add(proc.id)) {
                    proc.id = UUID.randomUUID().toString()
                    gorulenIdler.add(proc.id)
                }
                temizListe.add(proc)
            }
        }
        procedures = temizListe
    }

    if (logs == null) {
        logs = java.util.concurrent.CopyOnWriteArrayList()
    }

    if (ortaklar == null) {
        ortaklar = java.util.concurrent.CopyOnWriteArrayList()
    }

    if (samples == null) {
        samples = java.util.concurrent.CopyOnWriteArrayList()
    } else {
        samples.forEach { sample ->
            if (sample != null) {
                if (sample.measurements == null) {
                    sample.measurements = java.util.concurrent.ConcurrentHashMap()
                }
                // Unsafe tahsisi null bıraktıysa (kod alanı eksik eski dosya) kısa
                // kod üretilir; UI arama/tarama yolları null'a çökmesin.
                if (sample.sampleCode == null) {
                    sample.sampleCode = OrnekKodUretici.uret(emptySet())
                }
                if (sample.description == null) sample.description = ""
            }
        }
    }

    if (inventory == null) {
        inventory = java.util.concurrent.CopyOnWriteArrayList()
    }

    if (experiments == null) {
        experiments = java.util.concurrent.CopyOnWriteArrayList()
    } else {
        experiments.forEach { exp ->
            if (exp != null) {
                if (exp.id == null || exp.id.isBlank()) exp.id = UUID.randomUUID().toString()
                if (exp.ad == null) exp.ad = ""
                if (exp.baslangicZamani == null) exp.baslangicZamani = ""
                if (exp.planlananBitis == null) exp.planlananBitis = ""
                if (exp.durum == null) exp.durum = ExperimentStatus.ACTIVE
                if (exp.arastirmacilar == null) {
                    exp.arastirmacilar = java.util.concurrent.CopyOnWriteArrayList(listOf("Araştırmacı"))
                }
                if (exp.sampleIds == null) {
                    exp.sampleIds = java.util.concurrent.CopyOnWriteArrayList()
                }
                if (exp.procedureIds == null) {
                    exp.procedureIds = java.util.concurrent.CopyOnWriteArrayList()
                }
                if (exp.setupIds == null) {
                    exp.setupIds = java.util.concurrent.CopyOnWriteArrayList()
                }
                if (exp.sapmalar == null) {
                    exp.sapmalar = java.util.concurrent.CopyOnWriteArrayList()
                } else {
                    exp.sapmalar.forEach { sapma ->
                        if (sapma != null) {
                            if (sapma.id == null || sapma.id.isBlank()) sapma.id = UUID.randomUUID().toString()
                            if (sapma.zaman == null) sapma.zaman = ""
                            if (sapma.kategori == null) sapma.kategori = "DIGER"
                            if (sapma.aciklama == null) sapma.aciklama = ""
                            if (sapma.ciddiyet == null) sapma.ciddiyet = "DUSUK"
                            if (sapma.yazar == null) sapma.yazar = ""
                        }
                    }
                }
                // Eski dosyalarda `adimlar` alanı yok → Gson Unsafe null bırakır.
                if (exp.adimlar == null) {
                    exp.adimlar = java.util.concurrent.CopyOnWriteArrayList()
                }
            }
        }
    }

    if (atanabilirKisiler == null) {
        atanabilirKisiler = java.util.concurrent.CopyOnWriteArrayList()
    }

    return this
}

// ── BİLİNMEYEN ALAN (JSON PARİTE) KORUMASI ──────────────────────────────────

object JsonExtras {
    const val PROJECT = "project"
    const val FILE = "file"
    const val TODO = "todo"
    const val NOTE = "note"
    const val PROCEDURE = "procedure"
    const val SAMPLE = "sample"
    const val EXPERIMENT = "experiment"
    const val INVENTORY = "inventory"
    const val PETRI = "petri"
    const val ERLEN = "erlen"

    private val store = java.util.concurrent.ConcurrentHashMap<String, MutableMap<String, JsonElement>>()

    fun put(scope: String, id: String?, key: String, value: JsonElement) {
        val bucket = bucket(scope, id) ?: return
        synchronized(bucket) { bucket[key] = value }
    }

    fun replace(scope: String, id: String?, values: Map<String, JsonElement>?) {
        val bucket = bucket(scope, id) ?: return
        synchronized(bucket) {
            bucket.clear()
            if (values != null) bucket.putAll(values)
        }
    }

    fun snapshot(scope: String, id: String?): Map<String, JsonElement> {
        val bucket = bucket(scope, id) ?: return emptyMap()
        synchronized(bucket) { return LinkedHashMap(bucket) }
    }

    fun forget(scope: String, id: String?) {
        if (!id.isNullOrEmpty()) store.remove("$scope:$id")
    }

    private fun bucket(scope: String, id: String?): MutableMap<String, JsonElement>? {
        if (id.isNullOrEmpty()) return null
        return store.computeIfAbsent("$scope:$id") { LinkedHashMap() }
    }
}

private val knownJsonKeysCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Set<String>>()

fun knownJsonKeys(type: Class<*>): Set<String> =
    knownJsonKeysCache.computeIfAbsent(type) { raw ->
        val names = HashSet<String>()
        var current: Class<*>? = raw
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                val modifiers = field.modifiers
                if (java.lang.reflect.Modifier.isTransient(modifiers) ||
                    java.lang.reflect.Modifier.isStatic(modifiers) ||
                    field.isSynthetic
                ) continue
                val annotated = field.getAnnotation(SerializedName::class.java)
                names.add(annotated?.value ?: field.name)
                annotated?.alternate?.forEach { names.add(it) }
            }
            current = current.superclass
        }
        names
    }

/**
 * İç içe listelerin **her elemanı** için bilinmeyen alanları korur (9b-5):
 * `dosyalar[]`, `todo_list[]`, `lab_defteri[]` (eski `lab_notebook[]`),
 * `prosedur_listesi[]` (eski `procedures[]`), `samples[]`, `experiments[]`,
 * `inventory[]`. Kök alanlar ayrıca proje kapsamında saklanır.
 *
 * K2 köprüsü (Faz 18): not defteri ve prosedür listeleri artık **tipli** alan
 * olarak okunur; girdi bazlı masaüstü alanları (`tarih`, `icerik`, `kimler`,
 * `bagli_deney_id`, `env_id` …) extras üzerinden aynen korunur. Hem masaüstü
 * hem eski Android anahtar adı taranır; çakışan kimliklerde **masaüstü
 * anahtarı sonra tarandığı için kazanır**.
 *
 * `id`'si olmayan elemanlar (ör. `lab_defteri[]`, masaüstü prosedürleri)
 * sıra numarası ya da normalize'de üretilen model kimliğiyle eşleşir;
 * kaydetme sırasında aynı kimlik üretildiği için round-trip kayıpsızdır.
 */
fun captureUnknownFields(project: Project, rawJson: String) {
    val root = try {
        JsonParser.parseString(rawJson).asJsonObject
    } catch (e: Exception) {
        return
    }
    captureUnknownFields(project, root)
}

/** Loader ağacı ile aynı (çakışma-önceden-temizlenmiş) ağaç için yükleyici girişi. */
fun captureUnknownFields(project: Project, root: JsonObject) {
    val procedureIds = project.procedures.map { it.id }
    val noteIds = project.labNotebook.map { it.id }
    captureInto(root, JsonExtras.PROJECT, project.id, Project::class.java)
    captureList(root, "dosyalar", JsonExtras.FILE, ProjectFile::class.java)
    captureList(root, "todo_list", JsonExtras.TODO, TodoItem::class.java)
    // K2: eski Android anahtarı önce, masaüstü anahtarı sonra (çakışan id'de masaüstü kazanır)
    captureList(root, "lab_notebook", JsonExtras.NOTE, NotebookEntry::class.java, noteIds)
    captureList(root, "lab_defteri", JsonExtras.NOTE, NotebookEntry::class.java, noteIds)
    captureList(root, "procedures", JsonExtras.PROCEDURE, Procedure::class.java, procedureIds)
    captureList(root, "prosedur_listesi", JsonExtras.PROCEDURE, Procedure::class.java, procedureIds)
    captureList(root, "samples", JsonExtras.SAMPLE, SampleMaster::class.java)
    captureList(root, "ornekler", JsonExtras.SAMPLE, SampleMaster::class.java)
    captureList(root, "experiments", JsonExtras.EXPERIMENT, Experiment::class.java)
    captureList(root, "deneyler", JsonExtras.EXPERIMENT, Experiment::class.java)
    captureList(root, "inventory", JsonExtras.INVENTORY, InventoryItem::class.java)
}

fun mergeUnknownFields(project: Project, serialized: JsonObject): JsonObject {
    // K2/K3 yazım köprüleri (Faz 18): çift anahtar + adimlar ham geri yükleme.
    // Bilinen (`alternate`) anahtarlar extras'a düşmediğinden duplike üretmez.
    DesktopBridge.applyDesktopWriteBridges(serialized)
    addExtras(serialized, JsonExtras.PROJECT, project.id)
    mergeList(serialized, "dosyalar", JsonExtras.FILE)
    mergeList(serialized, "todo_list", JsonExtras.TODO)
    mergeList(serialized, "lab_defteri", JsonExtras.NOTE)
    mergeList(serialized, "prosedur_listesi", JsonExtras.PROCEDURE)
    mergeList(serialized, "ornekler", JsonExtras.SAMPLE)
    mergeList(serialized, "samples", JsonExtras.SAMPLE)
    mergeList(serialized, "deneyler", JsonExtras.EXPERIMENT)
    mergeList(serialized, "experiments", JsonExtras.EXPERIMENT)
    mergeList(serialized, "inventory", JsonExtras.INVENTORY)
    return serialized
}

/**
 * Yazım sonrası strip: `envanterMigrated` olan projelerin JSON'undaki eski
 * `inventory[]` listesini siler (masaüstü `ensure_migrated` portu —
 * `p.pop("envanter", None)` + `envanter_migrated = True`).
 *
 * Bellek içi `Project.inventory` dokunulmaz; yalnızca diske yazılan kök
 * anahtarı kaldırılır. Kayıt zaten `InventoryStore` dosyalarına taşınmıştır.
 */
fun stripMigratedInventory(project: Project, serialized: JsonObject): JsonObject {
    if (project.envanterMigrated) {
        serialized.remove("inventory")
        serialized.remove("envanter")
    }
    return serialized
}

private fun captureInto(element: JsonObject, scope: String, id: String?, type: Class<*>) {
    if (id.isNullOrEmpty()) return
    val known = knownJsonKeys(type)
    val extras = LinkedHashMap<String, JsonElement>()
    for ((key, value) in element.entrySet()) {
        if (key !in known) extras[key] = value
    }
    JsonExtras.replace(scope, id, extras)
}

private fun captureList(
    root: JsonObject,
    key: String,
    scope: String,
    type: Class<*>,
    modelIds: List<String?>? = null,
) {
    val array = root.get(key) as? JsonArray ?: return
    for (index in 0 until array.size()) {
        val element = array.get(index) as? JsonObject ?: continue
        // K2: ham JSON'da id yoksa normalize'de üretilen model kimliği kullanılır;
        // yazılan ağaçta aynı kimlik bulunduğu için extras geri eşleşir.
        val id = jsonIdOf(element)
            ?: modelIds?.getOrNull(index)?.takeIf { it.isNotEmpty() }
            ?: "i$index"
        captureInto(element, scope, id, type)
    }
}

private fun mergeList(target: JsonObject, key: String, scope: String) {
    val array = target.get(key) as? JsonArray ?: return
    for (index in 0 until array.size()) {
        val element = array.get(index) as? JsonObject ?: continue
        addExtras(element, scope, jsonIdOf(element) ?: "i$index")
    }
}

private fun addExtras(target: JsonObject, scope: String, id: String?) {
    for ((key, value) in JsonExtras.snapshot(scope, id)) {
        if (!target.has(key)) target.add(key, value)
    }
}

private fun jsonIdOf(element: JsonObject): String? {
    val id = element.get("id") ?: return null
    if (!id.isJsonPrimitive) return null
    return id.asString?.takeIf { it.isNotEmpty() }
}

// ── SAMPLE MASTER MODEL ──────────────────────────────────────────────────────

@androidx.compose.runtime.Stable
data class SampleMaster(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName(value = "ad", alternate = ["description"]) var description: String = "",
    // Kısa otomatik kod (ör. "A3F9"); projedeki çakışma denetimi kayıt akışında
    // (SampleMasterTab) OrnekKodUretici üzerinden yapılır. Eski "SMP-<UUID>"
    // kayıtları dosyadan aynen okunur — göç yok.
    @SerializedName(value = "kod", alternate = ["sample_code"]) var sampleCode: String = OrnekKodUretici.uret(emptySet()),
    @SerializedName(value = "lokasyon", alternate = ["location"]) var location: String = "",
    @SerializedName(value = "tarih", alternate = ["date"]) var date: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
    @SerializedName("collector") var collector: String = "Araştırmacı",
    @SerializedName("amount") var amount: Double = 0.0,
    @SerializedName("initial_amount") var initialAmount: Double = 0.0,
    @SerializedName("current_amount") var currentAmount: Double = 0.0,
    @SerializedName(value = "birim", alternate = ["unit"]) var unit: String = "unit",
    
    // Optional Fields
    @SerializedName(value = "saklama_kosulu", alternate = ["storage_environment"]) var storageEnvironment: String? = null,
    @SerializedName(value = "tip", alternate = ["type"]) var type: String? = null, // Sıvı, Katı, Doku
    @SerializedName("needs_processing") var needsProcessing: Boolean? = null,
    @SerializedName(value = "notlar", alternate = ["process_note"]) var processNote: String? = null,

    // Cryo stok & pasaj izlenebilirliği (geriye dönük uyumlu default değerler)
    @SerializedName("is_cryo") var isCryo: Boolean = false,
    @SerializedName("cryoprotectant") var cryoprotectant: String? = null,
    @SerializedName("vial_count") var vialCount: Int? = null,
    @SerializedName("passage_number") var passageNumber: Int? = null,
    @SerializedName("source_petri_ref") var sourcePetriRef: PetriLineageRef? = null,
    @SerializedName("parent_sample_id") var parentSampleId: String? = null,

    // Dynamic Measurements
    @SerializedName("measurements") var measurements: java.util.concurrent.ConcurrentHashMap<String, String> = java.util.concurrent.ConcurrentHashMap()
) {
    // Compatibility helpers for transition
    val sampleId: String get() = id
    val name: String get() = description
    val timestamp: String get() = date
    val customFields: java.util.concurrent.ConcurrentHashMap<String, String> get() = measurements
    val barcodeData: String get() = sampleCode
}

/** Deneye özel kod (`Experiment.ornekKodlari`) yoksa örneğin global kodu geçerlidir. */
fun Experiment.etkinOrnekKodu(sample: SampleMaster): String =
    ornekKodlari?.get(sample.id) ?: sample.sampleCode


// ── EXPERIMENT SETUP & PLATE MODELS ──────────────────────────────────────────

data class ExperimentSetupContainer(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("setup_type") val setupType: String, // "MICROPLATE", "TUBERACK", "BOTTLE", "PETRI", or "ERLEN"
    @SerializedName("plate_type") val plateType: PlateType? = null,
    @SerializedName("wells") val wells: Map<String, WellData>? = null,
    @SerializedName("tubes") val tubes: java.util.concurrent.CopyOnWriteArrayList<WellData>? = null,
    @SerializedName("volume_ml") val volumeMl: Double? = null,
    // Plaka satır/sütun etiketleri ("A" → satır adı, "1" → sütun adı); null = yok.
    // Kuyu adı WellData.name'dedir. `alternate` masaüstü adlarıyla çift yönlü okuma sağlar.
    @SerializedName(value = "row_labels", alternate = ["rowLabels"]) val rowLabels: Map<String, String>? = null,
    @SerializedName(value = "col_labels", alternate = ["colLabels"]) val colLabels: Map<String, String>? = null,
    // Madde 5 — düzeneğe ait ölçüm kayıtları (null = eski dosya / henüz ölçüm yok).
    @SerializedName("olcumler") val olcumler: java.util.concurrent.CopyOnWriteArrayList<OlcumKaydi>? = null,
    // Petri düzenekleri (setupType = "PETRI"; null = eski dosya / petri yok).
    @SerializedName("petris") val petris: java.util.concurrent.CopyOnWriteArrayList<PetriDish>? = null,
    // Sıvı besiyeri erlen düzenekleri (setupType = "ERLEN"; null = eski dosya / erlen yok).
    @SerializedName("erlens") val erlens: java.util.concurrent.CopyOnWriteArrayList<ErlenFlask>? = null,
    // Düzenek konumu ve inkübasyon koşulları (geriye dönük uyumlu nullable alanlar).
    @SerializedName(value = "location", alternate = ["konum"]) val location: String? = null,
    @SerializedName(value = "incubation_conditions", alternate = ["inkubasyon_kosullari"]) val incubationConditions: String? = null
)

sealed class ExperimentSetup {
    abstract val id: String
}

data class Microplate(
    override val id: String,
    val type: PlateType,
    val wells: Map<String, WellData>
) : ExperimentSetup()

data class DynamicTubeRack(
    override val id: String,
    val tubes: java.util.concurrent.CopyOnWriteArrayList<WellData>
) : ExperimentSetup()

data class LabBottleSetup(
    override val id: String,
    val volumeMl: Double,
    val wellData: WellData // A bottle acts like a single giant well for entries
) : ExperimentSetup()

data class PetriSetup(
    override val id: String,
    val petris: java.util.concurrent.CopyOnWriteArrayList<PetriDish>
) : ExperimentSetup()

data class ErlenSetup(
    override val id: String,
    val erlens: java.util.concurrent.CopyOnWriteArrayList<ErlenFlask>
) : ExperimentSetup()

enum class PlateType {
    @SerializedName("WELL_12") WELL_12,
    @SerializedName("WELL_24") WELL_24,
    @SerializedName("WELL_48") WELL_48,
    @SerializedName("WELL_96") WELL_96
}

@androidx.compose.runtime.Stable
data class WellData(
    // Faz 23: `var` — tüp/şişe yeniden adlandırma (JSON alan adı aynı: "name").
    @SerializedName("name") var name: String, // e.g., "A1", "B4", "Tüp 1"
    @SerializedName("entries") val entries: java.util.concurrent.CopyOnWriteArrayList<WellEntry> = java.util.concurrent.CopyOnWriteArrayList()
)

@androidx.compose.runtime.Stable
data class WellEntry(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("timestamp") val timestamp: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
    // Faz 26: JVM unit testlerde Build.MODEL null döner (mockable jar) → non-null parametre
    // NPE fırlatıyordu; cihazda davranış değişmez, yalnız test köprüsü.
    @SerializedName("added_by") val addedBy: String = android.os.Build.MODEL ?: "LabMate",
    @SerializedName("type") val type: WellEntryType, // MEASUREMENT or OBSERVATION
    @SerializedName("substance_name") var substanceName: String,
    @SerializedName("amount") var amount: Double,
    @SerializedName("unit") var unit: String,
    @SerializedName("hardware_seal") var hardwareSeal: String? = null,
    @SerializedName("sample_id") var sampleId: String? = null,
    // Faz 23: maddenin madde-tipi (şişe katmanı rengi / UI etiketi için). Null = eski kayıt (default Sıvı).
    @SerializedName("substance_type") var substanceType: SubstanceType? = null
)

/**
 * Madde 5 — Ölçüm kaydı (düzeneğe ait; `ExperimentSetupContainer.olcumler`).
 *
 * - [hedef]: TUBERACK tüp adı, MICROPLATE kuyu kimliği ("A1") ya da şişe ("BOTTLE_MAIN").
 * - [tarih]: ISO-8601 yerel tarih/saat (`yyyy-MM-ddTHH:mm:ss`) — metinsel sıralama
 *   kronolojik sıralamadır (geçmiş/en güncel seçimi bu özelliğe dayanır).
 */
@androidx.compose.runtime.Stable
data class OlcumKaydi(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("hedef") val hedef: String,
    @SerializedName("ad") val ad: String,
    @SerializedName("deger") val deger: String,
    @SerializedName("birim") val birim: String = "",
    @SerializedName("tarih") val tarih: String,
    @SerializedName("prosedur_id") val prosedurId: String? = null,
    @SerializedName("adim") val adim: Int? = null
)

enum class WellEntryType {
    @SerializedName("MEASUREMENT") MEASUREMENT,
    @SerializedName("OBSERVATION") OBSERVATION
}

// ── PETRİ DÜZENİK MODELLERİ ──────────────────────────────────────────────────

/**
 * Petri alt nesneleri için bilinmeyen JSON alan koruması.
 *
 * Mevcut [JsonExtras] küresel deposu kullanılır (kapsam [JsonExtras.PETRI],
 * anahtar nesnenin kimliği): alan nesne içinde saklanmadığı için Gson yüklemesi
 * ve `data class.copy()` extras'ı kaybetmez — [Project]/[ProjectFile] ile aynı desen.
 */
interface HasJsonExtras {
    /** Extras kayıt anahtarı — nesnenin kimliği (`PetriDish.id` / `ErlenFlask.id` vb.). */
    val extrasId: String

    /** Extras kapsamı — varsayılan [JsonExtras.PETRI]; alt modeller geçersiz kılabilir. */
    val extrasScope: String get() = JsonExtras.PETRI

    fun setExtra(key: String, value: JsonElement) {
        JsonExtras.put(extrasScope, extrasId, key, value)
    }

    fun getExtra(): Map<String, JsonElement> = JsonExtras.snapshot(extrasScope, extrasId)
}

/** Erlen alt nesneleri için bilinmeyen JSON alan koruması ([JsonExtras.ERLEN] kapsamı). */
interface HasErlenJsonExtras : HasJsonExtras {
    override val extrasScope: String get() = JsonExtras.ERLEN
}

/** Petri ekim tipleri — JSON değeri → Türkçe başlık. */
object PetriInoculationType {
    const val SPREAD = "SPREAD"
    const val STREAK = "STREAK"
    const val LINE = "LINE"
    const val SPLASH = "SPLASH"
    const val DENSE_LAWN = "DENSE_LAWN"
    const val POUR = "POUR"
    const val SPOT = "SPOT"
    const val STAB = "STAB"
    const val WELL_DIFFUSION = "WELL_DIFFUSION"
    const val OTHER = "OTHER"

    private val BASLIKLAR: Map<String, String> = linkedMapOf(
        SPREAD to "Yayma Ekim",
        STREAK to "Azaltma Ekim",
        LINE to "Çizgi Ekim",
        SPLASH to "Sıçratma Ekim",
        DENSE_LAWN to "Sık Ekim",
        POUR to "Dökme Ekim",
        SPOT to "Damlatma / Spot Ekim",
        STAB to "Delme Ekim",
        WELL_DIFFUSION to "Kuyucuk Difüzyon (MİK/MBK)",
        OTHER to "Diğer"
    )

    /** Bilinmeyen değer "Diğer" başlığına düşer. */
    fun baslik(tip: String): String = BASLIKLAR[tip] ?: BASLIKLAR.getValue(OTHER)

    /** UI seçicileri için (değer, başlık) çiftleri — kayıt sırası korunur. */
    fun tumBasliklar(): List<Pair<String, String>> = BASLIKLAR.map { it.key to it.value }

    /** Desteklenen tüm ekim tipleri listesi. */
    fun tumTipler(): List<String> = BASLIKLAR.keys.toList()
}

/** Petri inkübasyon durumları — JSON değeri → Türkçe başlık. */
object PetriIncubationStatus {
    const val PREPARED = "PREPARED"
    const val INCUBATING = "INCUBATING"
    const val PAUSED = "PAUSED"
    const val COMPLETED = "COMPLETED"
    const val SUBCULTURED = "SUBCULTURED"
    const val CRYO_ARCHIVED = "CRYO_ARCHIVED"
    const val CONTAMINATED = "CONTAMINATED"

    private val BASLIKLAR: Map<String, String> = linkedMapOf(
        PREPARED to "Hazırlandı",
        INCUBATING to "İnkübasyonda",
        PAUSED to "Duraklatıldı",
        COMPLETED to "Tamamlandı",
        SUBCULTURED to "Pasajlandı",
        CRYO_ARCHIVED to "Cryo Stoğa Alındı",
        CONTAMINATED to "Kontamine"
    )

    /** Bilinmeyen durum ham değer olarak döner (yeni durumlar UI'ı çökertmesin). */
    fun baslik(durum: String): String = BASLIKLAR[durum] ?: durum

    /** UI seçicileri için (değer, başlık) çiftleri — kayıt sırası korunur. */
    fun tumBasliklar(): List<Pair<String, String>> = BASLIKLAR.map { it.key to it.value }

    /** Desteklenen tüm ekim tipleri listesi. */
    fun tumTipler(): List<String> = BASLIKLAR.keys.toList()
}

/** Petri içindeki MİK/MBK agar kuyucuğu (difüzyon deneyi). */
@androidx.compose.runtime.Stable
data class PetriAgarWell(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("well_code") var wellCode: String = "K1",
    @SerializedName("substance_name") var substanceName: String = "",
    @SerializedName("concentration") var concentration: String = "",
    @SerializedName("volume_ul") var volumeUl: Double? = null,
    @SerializedName("well_diameter_mm") var wellDiameterMm: Double = 6.0,
    @SerializedName("test_purpose") var testPurpose: String = "MİK",
    @SerializedName("zone_diameter_mm") var zoneDiameterMm: Double? = null,
    @SerializedName("growth_observed") var growthObserved: Boolean? = null,
    @SerializedName("notes") var notes: String = "",
    @SerializedName("logged_to_notebook") var loggedToNotebook: Boolean = false
) : HasJsonExtras {
    override val extrasId: String get() = id
}

/** Petri yüzeyine konan antibiyotik diski (kirby-bauer). */
@androidx.compose.runtime.Stable
data class PetriAntibioticDisc(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("disc_code") var discCode: String = "D1",
    @SerializedName("antibiotic_name") var antibioticName: String = "",
    @SerializedName("dose") var dose: String = "",
    @SerializedName("disc_diameter_mm") var discDiameterMm: Double = 6.0,
    @SerializedName("zone_diameter_mm") var zoneDiameterMm: Double? = null,
    @SerializedName("interpretation") var interpretation: String? = null,
    @SerializedName("notes") var notes: String = "",
    @SerializedName("logged_to_notebook") var loggedToNotebook: Boolean = false
) : HasJsonExtras {
    override val extrasId: String get() = id
}

/** Soy/köken referansı — petrinin hangi düzene/deneye ait olduğunu ve pasaj numarasını taşır. */
@androidx.compose.runtime.Stable
data class PetriLineageRef(
    @SerializedName("petri_id") val petriId: String = "",
    @SerializedName("petri_code") val petriCode: String = "",
    @SerializedName("setup_file_id") val setupFileId: String = "",
    @SerializedName("setup_name") val setupName: String = "",
    @SerializedName("experiment_id") val experimentId: String = "",
    @SerializedName("experiment_title") val experimentTitle: String = "",
    @SerializedName("passage_number") val passageNumber: Int = 1,
    @SerializedName("timestamp") val timestamp: Long = System.currentTimeMillis()
) : HasJsonExtras {
    override val extrasId: String get() = petriId
}

/** Tek bir Petri düzeneği — ekim, inkübasyon, kuyucuk/disk ve soy izleri. */
@androidx.compose.runtime.Stable
data class PetriDish(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("code") var code: String = "P1",
    @SerializedName("label") var label: String = "",
    @SerializedName("inoculation_type") var inoculationType: String = "STREAK",
    @SerializedName("sample_id") var sampleId: String? = null,
    @SerializedName("sample_name") var sampleName: String = "",
    @SerializedName("media_name") var mediaName: String = "",
    @SerializedName("media_inventory_id") var mediaInventoryId: String? = null,
    @SerializedName("incubation_temp_c") var incubationTempC: Double? = 37.0,
    @SerializedName("incubation_condition") var incubationCondition: String = "Aerobik",
    @SerializedName("target_duration_hours") var targetDurationHours: Int = 24,
    @SerializedName("incubation_start_millis") var incubationStartMillis: Long? = null,
    @SerializedName("incubation_end_millis") var incubationEndMillis: Long? = null,
    @SerializedName("paused_elapsed_millis") var pausedElapsedMillis: Long = 0L,
    @SerializedName("target_notification_sent") var targetNotificationSent: Boolean = false,
    @SerializedName("status") var status: String = "PREPARED",
    @SerializedName("agar_wells") val agarWells: java.util.concurrent.CopyOnWriteArrayList<PetriAgarWell> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("antibiotic_discs") val antibioticDiscs: java.util.concurrent.CopyOnWriteArrayList<PetriAntibioticDisc> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("passage_number") var passageNumber: Int = 1,
    @SerializedName("parent_ref") var parentRef: PetriLineageRef? = null,
    @SerializedName("child_refs") val childRefs: java.util.concurrent.CopyOnWriteArrayList<PetriLineageRef> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("cryo_sample_ids") val cryoSampleIds: java.util.concurrent.CopyOnWriteArrayList<String> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("colony_count") var colonyCount: Int? = null,
    @SerializedName("stab_count") var stabCount: Int = 1,
    @SerializedName("morphology_notes") var morphologyNotes: String = "",
    @SerializedName("entries") val entries: java.util.concurrent.CopyOnWriteArrayList<WellEntry> = java.util.concurrent.CopyOnWriteArrayList()
) : HasJsonExtras {
    override val extrasId: String get() = id
}

/** Deney defteri adımı — deneyin `adimlar` listesine düşen otomatik kayıt satırı. */
@androidx.compose.runtime.Stable
data class DeneyAdimi(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("timestamp") val timestamp: Long = System.currentTimeMillis(),
    @SerializedName("metin") var metin: String = "",
    @SerializedName("kaynak") var kaynak: String = "",
    @SerializedName("setup_file_id") var setupFileId: String = "",
    @SerializedName("petri_id") var petriId: String = "",
    @SerializedName("erlen_id") var erlenId: String = ""
)

/** [DeneyAdimi.kaynak] sabitleri — hangi akışın adımı ürettiği. */
object DeneyAdimKaynagi {
    const val PETRI_ZON = "PETRI_ZON"
    const val PETRI_PASAJ = "PETRI_PASAJ"
    const val PETRI_CRYO = "PETRI_CRYO"
    const val ERLEN_CEKIM = "ERLEN_CEKIM"
    const val ERLEN_BESIYERI = "ERLEN_BESIYERI"
    const val ERLEN_POPULASYON = "ERLEN_POPULASYON"
}

// ── SIVI BESİYERİ ERLEN DÜZENEK MODELLERİ ────────────────────────────────────

/** Sıvı kültür popülasyon ölçüm formatları — JSON değeri → Türkçe etiket & birim. */
object PopulationFormat {
    const val OD600 = "OD600"
    const val CFU_ML = "CFU_ML"
    const val CELLS_ML = "CELLS_ML"
    const val LOG10_CFU = "LOG10_CFU"
    const val MCFARLAND = "MCFARLAND"
    const val DCW_GL = "DCW_GL"

    private val BASLIKLAR: Map<String, String> = linkedMapOf(
        OD600 to "OD₆₀₀ (Optik Yoğunluk)",
        CFU_ML to "CFU/mL (Koloni)",
        CELLS_ML to "Hücre/mL (Sayım)",
        LOG10_CFU to "log₁₀(CFU/mL)",
        MCFARLAND to "McFarland Standardı",
        DCW_GL to "Kuru Hücre Ağırlığı (DCW)"
    )

    private val BIRIMLER: Map<String, String> = linkedMapOf(
        OD600 to "OD₆₀₀",
        CFU_ML to "CFU/mL",
        CELLS_ML to "hücre/mL",
        LOG10_CFU to "log₁₀ CFU/mL",
        MCFARLAND to "McF",
        DCW_GL to "g/L"
    )

    /** Bilinmeyen format ham değer olarak döner. */
    fun baslik(format: String): String = BASLIKLAR[format] ?: format

    /** Formatın gösterim birimi (bilinmeyen format için boş metin). */
    fun birim(format: String): String = BIRIMLER[format] ?: ""

    /** Mantissa × 10^exponent girişi destekleyen format mı? */
    fun bilimselGosterimMi(format: String): Boolean =
        format == CFU_ML || format == CELLS_ML

    /** UI seçicileri için (değer, başlık) çiftleri — kayıt sırası korunur. */
    fun tumBasliklar(): List<Pair<String, String>> = BASLIKLAR.map { it.key to it.value }

    /** Desteklenen tüm format sabitleri listesi. */
    fun tumFormatlar(): List<String> = BASLIKLAR.keys.toList()
}

/** Erlen besiyeri / hacim olay tipleri — JSON değeri → Türkçe başlık. */
object ErlenEventType {
    const val INITIAL_FILL = "INITIAL_FILL"
    const val WITHDRAW = "WITHDRAW"
    const val ADD_MEDIA = "ADD_MEDIA"
    const val AUTO_REPLENISH = "AUTO_REPLENISH"
    const val TOP_UP = "TOP_UP"

    private val BASLIKLAR: Map<String, String> = linkedMapOf(
        INITIAL_FILL to "Başlangıç Dolumu",
        WITHDRAW to "Hacim / Örnek Çekimi",
        ADD_MEDIA to "Besiyeri / Takviye Ekleme",
        AUTO_REPLENISH to "Çekim + Otomatik Tamamlama",
        TOP_UP to "Hedef Hacme Tamamlama"
    )

    fun baslik(tip: String): String = BASLIKLAR[tip] ?: tip

    fun tumBasliklar(): List<Pair<String, String>> = BASLIKLAR.map { it.key to it.value }

    fun tumTipler(): List<String> = BASLIKLAR.keys.toList()
}

/** Erlen bileşen kategori sabitleri. */
object ErlenMediaCategory {
    const val BASE_MEDIA = "BASE_MEDIA"
    const val SUPPLEMENT = "SUPPLEMENT"
    const val CUSTOM = "CUSTOM"
    const val INVENTORY = "INVENTORY"
}

/** Erlen kültür durum sabitleri — JSON değeri → Türkçe başlık. */
object ErlenFlaskStatus {
    const val PREPARED = "PREPARED"
    const val INCUBATING = "INCUBATING"
    const val PAUSED = "PAUSED"
    const val COMPLETED = "COMPLETED"
    const val CONTAMINATED = "CONTAMINATED"

    private val BASLIKLAR: Map<String, String> = linkedMapOf(
        PREPARED to "Hazırlandı",
        INCUBATING to "İnkübasyonda",
        PAUSED to "Duraklatıldı",
        COMPLETED to "Tamamlandı",
        CONTAMINATED to "Kontamine"
    )

    fun baslik(durum: String): String = BASLIKLAR[durum] ?: durum

    fun tumBasliklar(): List<Pair<String, String>> = BASLIKLAR.map { it.key to it.value }
}

/** Erlen içindeki tek bir sıvı besiyeri / takviye bileşeni. */
@androidx.compose.runtime.Stable
data class ErlenMediaComponent(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("media_name") var mediaName: String = "",
    @SerializedName("inventory_id") var inventoryId: String? = null,
    @SerializedName("volume_ml") var volumeMl: Double = 0.0,
    @SerializedName("color_hex") var colorHex: String = "#E9C46A",
    @SerializedName("category") var category: String = ErlenMediaCategory.BASE_MEDIA
) : HasErlenJsonExtras {
    override val extrasId: String get() = id
}

/** Bir olay anındaki bileşim anlık görüntüsü (audit & zaman çizelgesi). */
@androidx.compose.runtime.Stable
data class ErlenComponentSnapshot(
    @SerializedName("media_name") val mediaName: String = "",
    @SerializedName("volume_ml") val volumeMl: Double = 0.0,
    @SerializedName("percent") val percent: Double = 0.0,
    @SerializedName("color_hex") val colorHex: String = "#E9C46A"
)

/** Erlen hacim / besiyeri işlem olayı (çekim, ekleme, otomatik tamamlama, top-up). */
@androidx.compose.runtime.Stable
data class ErlenMediaEvent(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("timestamp") val timestamp: Long = System.currentTimeMillis(),
    @SerializedName("elapsed_hours") val elapsedHours: Double = 0.0,
    @SerializedName("event_type") val eventType: String = ErlenEventType.INITIAL_FILL,
    @SerializedName("volume_before_ml") val volumeBeforeMl: Double = 0.0,
    @SerializedName("delta_withdraw_ml") val deltaWithdrawMl: Double = 0.0,
    @SerializedName("delta_add_ml") val deltaAddMl: Double = 0.0,
    @SerializedName("volume_after_ml") val volumeAfterMl: Double = 0.0,
    @SerializedName("added_media_name") val addedMediaName: String? = null,
    @SerializedName("added_inventory_id") val addedInventoryId: String? = null,
    @SerializedName("purpose") val purpose: String = "",
    @SerializedName("dilution_ratio") val dilutionRatio: Double = 1.0,
    @SerializedName("note") val note: String = "",
    @SerializedName("composition_snapshot") val compositionSnapshot: java.util.concurrent.CopyOnWriteArrayList<ErlenComponentSnapshot> = java.util.concurrent.CopyOnWriteArrayList()
) : HasErlenJsonExtras {
    override val extrasId: String get() = id
}

/** Erlen mikrobiyal popülasyon ölçüm veya tahmini seyrelme kaydı. */
@androidx.compose.runtime.Stable
data class ErlenPopulationRecord(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("timestamp") val timestamp: Long = System.currentTimeMillis(),
    @SerializedName("elapsed_hours") val elapsedHours: Double = 0.0,
    @SerializedName("format") var format: String = PopulationFormat.OD600,
    @SerializedName("raw_value") var rawValue: Double = 0.0,
    @SerializedName("mantissa") var mantissa: Double? = null,
    @SerializedName("exponent") var exponent: Int? = null,
    @SerializedName("normalized_cfu_ml") var normalizedCfuMl: Double = 0.0,
    @SerializedName("is_estimated") var isEstimated: Boolean = false,
    @SerializedName("is_edited") var isEdited: Boolean = false,
    @SerializedName("linked_media_event_id") var linkedMediaEventId: String? = null,
    @SerializedName("note") var note: String = ""
) : HasErlenJsonExtras {
    override val extrasId: String get() = id
}

/** Tek bir Sıvı Besiyeri Erlen düzeneği — bileşenler, hacim geçmişi ve büyüme kinetiği. */
@androidx.compose.runtime.Stable
data class ErlenFlask(
    @SerializedName("id") val id: String = UUID.randomUUID().toString(),
    @SerializedName("code") var code: String = "E1",
    @SerializedName("label") var label: String = "",
    @SerializedName("capacity_ml") var capacityMl: Double = 500.0,
    @SerializedName("target_working_volume_ml") var targetWorkingVolumeMl: Double? = null,
    @SerializedName("temperature_c") var temperatureC: Double = 37.0,
    @SerializedName("shaking_rpm") var shakingRpm: Int = 180,
    @SerializedName("organism_name") var organismName: String = "",
    @SerializedName("sample_id") var sampleId: String? = null,
    @SerializedName("status") var status: String = ErlenFlaskStatus.INCUBATING,
    @SerializedName("od_to_cfu_factor") var odToCfuFactor: Double = 8e8,
    @SerializedName("incubation_start_millis") var incubationStartMillis: Long? = null,
    @SerializedName("components") val components: java.util.concurrent.CopyOnWriteArrayList<ErlenMediaComponent> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("media_history") val mediaHistory: java.util.concurrent.CopyOnWriteArrayList<ErlenMediaEvent> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("population_history") val populationHistory: java.util.concurrent.CopyOnWriteArrayList<ErlenPopulationRecord> = java.util.concurrent.CopyOnWriteArrayList(),
    @SerializedName("notes") var notes: String = ""
) : HasErlenJsonExtras {
    override val extrasId: String get() = id
}
