package com.labmate.app.logic

import com.labmate.app.data.Experiment
import com.labmate.app.data.PostponeRequest
import com.labmate.app.data.TodoItem
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/**
 * Faz 27 — Deney Haftalık Planlayıcı, Araştırmacı Yetki Kontrolü ve Erteleme Talebi Motoru.
 *
 * Kurallar:
 * 1. Haftalık görünüm Pazartesi (MONDAY) ile başlar, Pazar (SUNDAY) ile biter.
 * 2. Bir görevi yalnızca görevin atandığı araştırmacılar (`assignedTo` / `assignee`)
 *    "Tamamlandı (DONE)" veya "İptal (CANCELLED)" olarak işaretleyebilir.
 * 3. Erteleme talebini göreve atanan araştırmacılar oluşturabilir; yeni tarihi talep eden girer.
 * 4. Erteleme talebini onaylayacak kişi:
 *    - Deneyde sorumlu kişi (`experiment.sorumlu`) tanımlıysa -> o sorumlu kişi,
 *    - Tanımlı değilse -> görevi oluşturan kişi (`todo.createdBy`).
 * 5. Erteleme onaylandığında görevin planlanan tarihi (`planDate` ve `dueDate`) yeni tarihe taşınır;
 *    reddedildiğinde görev eski tarihinde (`PLANNED`) kalır ve bildirim bilgisi üretilir.
 */
object ExperimentPlannerLogic {

    const val STATUS_PLANNED = "PLANNED"
    const val STATUS_DONE = "DONE"
    const val STATUS_CANCELLED = "CANCELLED"
    const val STATUS_POSTPONE_PENDING = "POSTPONE_PENDING"

    const val POSTPONE_PENDING = "PENDING"
    const val POSTPONE_APPROVED = "APPROVED"
    const val POSTPONE_REJECTED = "REJECTED"

    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val DATETIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

    /** Verilen tarihin içinde bulunduğu haftanın Pazartesi gününü döner. */
    fun haftaBasiPazartesi(referans: LocalDate = LocalDate.now()): LocalDate =
        referans.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Pazartesi'den Pazar'a 7 günlük tarih listesini döner. */
    fun haftaninGunleri(haftaBasi: LocalDate): List<LocalDate> =
        (0L..6L).map { haftaBasi.plusDays(it) }

    fun formatTarih(tarih: LocalDate): String = tarih.format(DATE_FMT)

    /** `dd.MM.yyyy` veya `yyyy-MM-dd` metnini LocalDate'e çevirir. */
    fun parseTarih(metin: String?): LocalDate? {
        if (metin.isNullOrBlank()) return null
        val temiz = metin.trim().take(10)
        return runCatching { LocalDate.parse(temiz, DATE_FMT) }.getOrNull()
            ?: runCatching { LocalDate.parse(temiz) }.getOrNull()
    }

    /** Görevin etkin planlanan tarih metnini (`dd.MM.yyyy`) döner. */
    fun etkinPlanTarihi(item: TodoItem): String {
        val ham = item.planDate?.takeIf { it.isNotBlank() }
            ?: item.dueDate?.takeIf { it.isNotBlank() }
            ?: item.date
        return parseTarih(ham)?.let { formatTarih(it) } ?: ham.trim()
    }

    /** Görevin haftalık takvimde hangi güne düştüğünü çözer (`planDate` -> `dueDate` -> `date`). */
    fun gorevGunu(item: TodoItem): LocalDate? =
        parseTarih(item.planDate) ?: parseTarih(item.dueDate) ?: parseTarih(item.date)

    /** Görevin güncel durumunu döner (`PLANNED`, `DONE`, `CANCELLED`, `POSTPONE_PENDING`). */
    fun gorevDurumu(item: TodoItem): String {
        if (item.done) return STATUS_DONE
        if (item.taskStatus.equals(STATUS_CANCELLED, ignoreCase = true)) return STATUS_CANCELLED
        if (item.taskStatus.equals(STATUS_POSTPONE_PENDING, ignoreCase = true) ||
            item.postponeRequest?.status.equals(POSTPONE_PENDING, ignoreCase = true)
        ) {
            return STATUS_POSTPONE_PENDING
        }
        return STATUS_PLANNED
    }

    /** Belirli bir deneye ait görevleri döner. */
    fun deneyGorevleri(todoList: List<TodoItem>, experimentId: String): List<TodoItem> {
        if (experimentId.isBlank()) return emptyList()
        return todoList.filter { it.experimentId == experimentId }
    }

    /** Belirli bir deney ve güne (`dd.MM.yyyy`) ait görevleri döner. */
    fun guneAitDeneyGorevleri(
        todoList: List<TodoItem>,
        experimentId: String,
        gunStr: String
    ): List<TodoItem> =
        deneyGorevleri(todoList, experimentId).filter { etkinPlanTarihi(it) == gunStr.trim() }

    /** Görevde atanmış kişi listesini normalize edilmiş olarak döner. */
    fun atananKisiler(item: TodoItem, kendiAdim: String = ""): List<String> {
        val kaynak: Any? = if (item.assignedTo.isNotEmpty()) item.assignedTo else item.assignee
        return AssignNormalize.gorevAdlari(kaynak, kendiAdim)
    }

    /**
     * Kullanıcının (`kullaniciAdi`) bu göreve atanmış araştırmacılardan biri olup olmadığını kontrol eder.
     * Yalnızca atanan araştırmacılar görevi Bitti (DONE) veya İptal (CANCELLED) yapabilir.
     */
    fun atananArastirmaciMi(
        item: TodoItem,
        kullaniciAdi: String?,
        kullaniciEmail: String? = null
    ): Boolean {
        val kimlik = AssignNormalize.adTemizAd(kullaniciAdi)
        val epostaYerel = kullaniciEmail?.substringBefore('@')?.trim().orEmpty()
        val atananlar = atananKisiler(item, kimlik)
        if (atananlar.isEmpty()) return true
        if (atananlar.size == 1 && atananlar.first().equals("Araştırmacı", ignoreCase = true)) {
            return true
        }
        if (kimlik.isEmpty() && epostaYerel.isEmpty()) return false

        return atananlar.any { atanan ->
            (kimlik.isNotEmpty() && AssignNormalize.adEslesir(atanan, kimlik)) ||
                (epostaYerel.isNotEmpty() && AssignNormalize.adEslesir(atanan, epostaYerel)) ||
                atanan.equals(AssignNormalize.BEN, ignoreCase = true)
        }
    }

    /**
     * Erteleme talebini kimin onaylayacağını belirler:
     * 1. Deneyde `sorumlu` varsa o kişi,
     * 2. Yoksa görevi oluşturan kişi (`todo.createdBy`),
     * 3. O da boşsa ilk atanan araştırmacı.
     */
    fun ertelemeOnaycisiBelirle(experiment: Experiment?, todo: TodoItem): String {
        val deneySorumlusu = experiment?.sorumlu?.trim().orEmpty()
        if (deneySorumlusu.isNotEmpty()) return deneySorumlusu
        val olusturan = todo.createdBy.trim()
        if (olusturan.isNotEmpty()) return olusturan
        return atananKisiler(todo).firstOrNull().orEmpty().ifBlank { "Proje Sorumlusu" }
    }

    fun ertelemeOnaycisiBelirle(todo: TodoItem, experiment: Experiment?): String =
        ertelemeOnaycisiBelirle(experiment, todo)

    /**
     * Kullanıcının bekleyen erteleme talebini onaylama/reddetme yetkisi var mı?
     */
    fun ertelemeOnaylayabilirMi(
        todo: TodoItem,
        experiment: Experiment?,
        kullaniciAdi: String?,
        kullaniciEmail: String? = null
    ): Boolean {
        val pr = todo.postponeRequest ?: return false
        if (pr.status != POSTPONE_PENDING) return false

        val beklenenOnayci = pr.approver.ifBlank { ertelemeOnaycisiBelirle(experiment, todo) }
        if (beklenenOnayci.isBlank() || beklenenOnayci == "Proje Sorumlusu" || beklenenOnayci == "Araştırmacı") {
            return true
        }

        val kimlik = AssignNormalize.adTemizAd(kullaniciAdi)
        val epostaYerel = kullaniciEmail?.substringBefore('@')?.trim().orEmpty()

        return (kimlik.isNotEmpty() && AssignNormalize.adEslesir(beklenenOnayci, kimlik)) ||
            (epostaYerel.isNotEmpty() && AssignNormalize.adEslesir(beklenenOnayci, epostaYerel)) ||
            (experiment?.sorumlu?.isNotBlank() == true &&
                kimlik.isNotEmpty() &&
                AssignNormalize.adEslesir(experiment.sorumlu, kimlik))
    }

    /**
     * Görevi Tamamlandı (DONE) olarak işaretler. Yalnızca atanan araştırmacı çağırabilir.
     */
    fun goreviTamamla(
        todo: TodoItem,
        kullaniciAdi: String,
        kullaniciEmail: String? = null
    ): TodoItem? {
        if (!atananArastirmaciMi(todo, kullaniciAdi, kullaniciEmail)) return null
        val temizAd = AssignNormalize.adTemizAd(kullaniciAdi).ifEmpty { kullaniciAdi.trim() }
        return todo.copy(
            done = true,
            taskStatus = STATUS_DONE,
            completedBy = temizAd
        )
    }

    /**
     * Görevi İptal Edildi (CANCELLED) olarak işaretler. Yalnızca atanan araştırmacı çağırabilir.
     */
    fun goreviIptalEt(
        todo: TodoItem,
        kullaniciAdi: String,
        kullaniciEmail: String? = null
    ): TodoItem? {
        if (!atananArastirmaciMi(todo, kullaniciAdi, kullaniciEmail)) return null
        val temizAd = AssignNormalize.adTemizAd(kullaniciAdi).ifEmpty { kullaniciAdi.trim() }
        return todo.copy(
            done = false,
            taskStatus = STATUS_CANCELLED,
            cancelledBy = temizAd
        )
    }

    /**
     * Tamamlanmış veya iptal edilmiş bir görevi tekrar Planlandı (PLANNED) durumuna döndürür.
     */
    fun goreviYenidenAc(
        todo: TodoItem,
        kullaniciAdi: String,
        kullaniciEmail: String? = null
    ): TodoItem? {
        if (!atananArastirmaciMi(todo, kullaniciAdi, kullaniciEmail)) return null
        return todo.copy(
            done = false,
            taskStatus = STATUS_PLANNED,
            completedBy = "",
            cancelledBy = ""
        )
    }

    /**
     * Erteleme talebi oluşturur.
     */
    fun ertelemeTalebiOlustur(
        todo: TodoItem,
        experiment: Experiment?,
        yeniTarih: String,
        neden: String = "",
        talepEdenAd: String,
        talepEdenEmail: String? = null
    ): TodoItem? {
        if (!atananArastirmaciMi(todo, talepEdenAd, talepEdenEmail)) return null
        val temizYeni = yeniTarih.trim()
        if (temizYeni.isEmpty()) return null
        val normYeniTarih = parseTarih(temizYeni)?.let { formatTarih(it) } ?: temizYeni
        val mevcutTarih = etkinPlanTarihi(todo)
        val onayci = ertelemeOnaycisiBelirle(experiment, todo)
        val temizTalepEden = AssignNormalize.adTemizAd(talepEdenAd).ifEmpty { talepEdenAd.trim() }

        val talep = PostponeRequest(
            id = UUID.randomUUID().toString(),
            requestedBy = temizTalepEden.ifEmpty { "Araştırmacı" },
            previousDate = mevcutTarih,
            requestedDate = normYeniTarih,
            reason = neden.trim(),
            approver = onayci,
            status = POSTPONE_PENDING
        )

        return todo.copy(
            taskStatus = STATUS_POSTPONE_PENDING,
            postponeRequest = talep
        )
    }

    /**
     * Erteleme talebini onaylar veya reddeder.
     * - Onaylanırsa: `planDate` ve `dueDate` yeni tarihe taşınır, durum `PLANNED` olur.
     * - Reddedilirse: görev eski tarihinde `PLANNED` olarak kalır, talep `REJECTED` olarak işaretlenir.
     */
    fun ertelemeKarariVer(
        todo: TodoItem,
        experiment: Experiment?,
        onaylandi: Boolean,
        kararVerenAd: String,
        kararVerenEmail: String? = null,
        simdiStr: String = LocalDateTime.now().format(DATETIME_FMT)
    ): TodoItem? {
        if (!ertelemeOnaylayabilirMi(todo, experiment, kararVerenAd, kararVerenEmail)) return null
        val mevcutTalep = todo.postponeRequest ?: return null

        val temizKararVeren = AssignNormalize.adTemizAd(kararVerenAd).ifEmpty { kararVerenAd.trim() }
        val guncelTalep = mevcutTalep.copy(
            status = if (onaylandi) POSTPONE_APPROVED else POSTPONE_REJECTED,
            decidedBy = temizKararVeren,
            decidedAt = simdiStr
        )

        return if (onaylandi) {
            todo.copy(
                planDate = mevcutTalep.requestedDate,
                dueDate = mevcutTalep.requestedDate,
                taskStatus = STATUS_PLANNED,
                done = false,
                postponeRequest = guncelTalep
            )
        } else {
            // Reddedildi: eski tarihinde PLANNED olarak kalır
            todo.copy(
                taskStatus = STATUS_PLANNED,
                done = false,
                postponeRequest = guncelTalep
            )
        }
    }
}
