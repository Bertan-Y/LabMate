package com.labmate.app.logic

import com.labmate.app.data.PetriAgarWell
import com.labmate.app.data.PetriDish
import com.labmate.app.data.PetriIncubationStatus
import com.labmate.app.data.PetriLineageRef
import com.labmate.app.data.SampleMaster
import java.util.UUID

/**
 * Petri düzeneği saf iş mantığı (Faz — mikrobiyoloji petri düzenekleri).
 *
 * Sorumluluklar:
 * - Bağımsız inkübasyon süresi hesabı ([hesaplaPetriInkubasyonDurumu]) —
 *   hedef süre dolsa bile `INCUBATING` iken sayım sürer.
 * - Başlangıç petrisi / agar kuyucuğu üretimi (cryo pasaj otomatik bağlaması).
 * - Pasajlama ([hazirlaPetriPasaj]) ve cryo stok ([olusturPetriCryoSample]) planları.
 *
 * Saf fonksiyonlar: repository/UI/Android bağımlılığı yok, JVM unit testleri ile
 * doğrulanır. Deney defteri cümleleri [AdimYazimMantik] içinde üretilir.
 */

/** Düzene/deneye ait bağlam — lineage referanslarının alanlarını doldurur. */
data class PetriBaglam(
    val setupFileId: String = "",
    val setupName: String = "",
    val experimentId: String = "",
    val experimentTitle: String = ""
)

/** Bir petrinin bağımsız inkübasyon süresi özeti. */
data class PetriInkubasyonBilgisi(
    val petriId: String,
    val status: String,
    val elapsedMillis: Long,
    val elapsedHours: Long,
    val elapsedMinutes: Long,
    val formattedElapsed: String,
    val targetDurationHours: Int,
    val isTargetReached: Boolean,
    val progress: Float
)

/** Pasaj planı: yeni petri + güncellenen kaynak (childRefs bağlı) + defter adımı metni. */
data class PetriPasajPlani(
    val yeniPetri: PetriDish,
    val guncelKaynak: PetriDish,
    val adimMetni: String
)

/** Cryo stok planı: üretilecek örnek + defter adımı metni. */
data class PetriCryoPlani(
    val sample: SampleMaster,
    val adimMetni: String
)

/**
 * Petri için bağımsız geçen süreyi hesaplar.
 *
 * - `INCUBATING` ve başlangıç zamanı varsa: `(now - start) + pausedElapsed`.
 * - Diğer durumlarda (PAUSED/COMPLETED vb.): birikmiş [PetriDish.pausedElapsedMillis]
 *   (duraklatma/kaydetme anında toplanır).
 * - Hedef süre (ör. 24/48 saat) dolsa bile `status == "INCUBATING"` olduğu sürece
 *   sayım sürer ve `formattedElapsed` hedef bilgisini ekler:
 *   `"26 sa 15 dk geçti (Hedef 24 sa doldu)"`.
 */
fun hesaplaPetriInkubasyonDurumu(
    petri: PetriDish,
    nowMillis: Long = System.currentTimeMillis()
): PetriInkubasyonBilgisi {
    val baslangic = petri.incubationStartMillis
    val gecenMillis = if (petri.status == PetriIncubationStatus.INCUBATING && baslangic != null) {
        (nowMillis - baslangic).coerceAtLeast(0L) + petri.pausedElapsedMillis.coerceAtLeast(0L)
    } else {
        petri.pausedElapsedMillis.coerceAtLeast(0L)
    }

    val dakikaToplam = gecenMillis / 60_000L
    val saat = dakikaToplam / 60L
    val dakikaKismi = dakikaToplam % 60L

    val hedefSaat = petri.targetDurationHours
    val hedefDoldu = hedefSaat > 0 && gecenMillis >= hedefSaat * 3_600_000L
    val tabanMetin = if (saat > 0) "$saat sa $dakikaKismi dk geçti" else "$dakikaKismi dk geçti"
    val formattedElapsed = if (hedefDoldu) "$tabanMetin (Hedef $hedefSaat sa doldu)" else tabanMetin

    val progress = when {
        hedefSaat <= 0 -> if (gecenMillis > 0) 1f else 0f
        else -> (gecenMillis.toDouble() / (hedefSaat * 3_600_000.0)).toFloat().coerceIn(0f, 1f)
    }

    return PetriInkubasyonBilgisi(
        petriId = petri.id,
        status = petri.status,
        elapsedMillis = gecenMillis,
        elapsedHours = saat,
        elapsedMinutes = dakikaToplam,
        formattedElapsed = formattedElapsed,
        targetDurationHours = hedefSaat,
        isTargetReached = hedefDoldu,
        progress = progress
    )
}

/**
 * Verilen adet kadar başlangıç petrisi üretir (`P1`…`Pn`).
 *
 * [ornek] bir cryo stok ise (`isCryo` veya `passageNumber != null`) yeni petrinin
 * `passageNumber = (ornek.passageNumber ?: 0) + 1` ve `parentRef = ornek.sourcePetriRef`
 * değerleri otomatik bağlanır; örnek kimliği/adi her durumda petriye işlenir.
 */
fun olusturBaslangicPetrileri(
    adet: Int,
    varsayilanEkimTipi: String,
    varsayilanBesiyeri: String,
    varsayilanSicaklikC: Double?,
    varsayilanKosul: String,
    varsayilanHedefSaat: Int,
    ornek: SampleMaster? = null
): List<PetriDish> {
    val sayi = adet.coerceAtLeast(0)
    if (sayi == 0) return emptyList()

    val cryoKaynak = ornek != null && (ornek.isCryo || ornek.passageNumber != null)
    val yeniPasaj = if (cryoKaynak) (ornek?.passageNumber ?: 0) + 1 else 1
    val parentRef = if (cryoKaynak) ornek?.sourcePetriRef else null

    return (1..sayi).map { index ->
        PetriDish(
            code = "P$index",
            inoculationType = varsayilanEkimTipi,
            sampleId = ornek?.id,
            sampleName = ornek?.description ?: "",
            mediaName = varsayilanBesiyeri,
            incubationTempC = varsayilanSicaklikC,
            incubationCondition = varsayilanKosul,
            targetDurationHours = varsayilanHedefSaat,
            passageNumber = yeniPasaj,
            parentRef = parentRef
        )
    }
}

/**
 * Düzenekte olmayan bir sonraki petri kodunu üretir (`P1`, `P2`, …).
 * Kod sonundaki sayısal takım esas alınır; çakışma halinde art arar.
 */
fun sonrakiPetriKodu(mevcut: List<PetriDish>): String {
    val numaralar = mevcut.mapNotNull { petri ->
        SONRAKI_KOD_BULUCU.find(petri.code.trim())?.groupValues?.get(1)?.toIntOrNull()
    }
    val kullanilan = mevcut.map { it.code }.toMutableSet()
    var aday = (numaralar.maxOrNull() ?: 0) + 1
    var kod = "P$aday"
    while (kod in kullanilan) {
        aday++
        kod = "P$aday"
    }
    return kod
}

private val SONRAKI_KOD_BULUCU = Regex("""(\d+)$""")

/**
 * `K1`…`Kn` kodlu agar kuyucukları üretir (MİK/MBK difüzyon deneyleri).
 * [varsayilanHacimUl] null ise hacim alanı boş bırakılır.
 */
fun olusturAgarKuyucuklari(
    kuyucukSayisi: Int,
    varsayilanAmac: String = "MİK",
    varsayilanHacimUl: Double? = 50.0
): List<PetriAgarWell> = (1..kuyucukSayisi.coerceAtLeast(0)).map { index ->
    PetriAgarWell(
        wellCode = "K$index",
        testPurpose = varsayilanAmac,
        volumeUl = varsayilanHacimUl
    )
}

/** [petri] + [baglam] bağlamından lineage referansı üretir. */
fun petriLineageRef(
    petri: PetriDish,
    baglam: PetriBaglam,
    nowMillis: Long = System.currentTimeMillis()
): PetriLineageRef = PetriLineageRef(
    petriId = petri.id,
    petriCode = petri.code,
    setupFileId = baglam.setupFileId,
    setupName = baglam.setupName,
    experimentId = baglam.experimentId,
    experimentTitle = baglam.experimentTitle,
    passageNumber = petri.passageNumber,
    timestamp = nowMillis
)

/**
 * Kaynak petriden yeni (pasaj) petri üretir:
 * - `passageNumber = kaynak.passageNumber + 1`, `parentRef` kaynağa bağlanır,
 * - kaynak `childRefs` listesine yeni petrin referansı eklenir (çift yönlü bağ),
 * - deney defteri pasaj adımı metni üretilir.
 *
 * Yeni petri her zaman temizdir (kuyucuk/disk/giriş yok, durum `PREPARED`).
 */
fun hazirlaPetriPasaj(
    kaynak: PetriDish,
    hedefBaglam: PetriBaglam,
    yeniKod: String,
    yeniEkimTipi: String,
    yeniBesiyeri: String,
    yeniSicaklikC: Double?,
    yeniKosul: String,
    yeniHedefSaat: Int,
    yeniEtiket: String,
    kaynakBaglam: PetriBaglam = hedefBaglam,
    yeniPetriId: String = UUID.randomUUID().toString(),
    nowMillis: Long = System.currentTimeMillis()
): PetriPasajPlani {
    val yeniPasaj = kaynak.passageNumber + 1
    val kaynakRef = petriLineageRef(kaynak, kaynakBaglam, nowMillis)

    val yeniPetri = PetriDish(
        id = yeniPetriId,
        code = yeniKod,
        label = yeniEtiket,
        inoculationType = yeniEkimTipi,
        sampleId = kaynak.sampleId,
        sampleName = kaynak.sampleName,
        mediaName = yeniBesiyeri,
        mediaInventoryId = kaynak.mediaInventoryId,
        incubationTempC = yeniSicaklikC,
        incubationCondition = yeniKosul,
        targetDurationHours = yeniHedefSaat,
        passageNumber = yeniPasaj,
        parentRef = kaynakRef
    )

    val yeniRef = petriLineageRef(yeniPetri, hedefBaglam, nowMillis)
    val guncelKaynak = kaynak.copy(
        childRefs = java.util.concurrent.CopyOnWriteArrayList(kaynak.childRefs).apply { add(yeniRef) }
    )

    val adimMetni = AdimYazimMantik.petriPasajAdimMetni(kaynak, yeniPetri, hedefBaglam)
    return PetriPasajPlani(
        yeniPetri = yeniPetri,
        guncelKaynak = guncelKaynak,
        adimMetni = adimMetni
    )
}

/**
 * Kaynak petriden cryo stok ([SampleMaster]) üretir:
 * `isCryo`, `cryoprotectant`, `vialCount`, `storageEnvironment`, `location`,
 * `passageNumber = petri.passageNumber` ve `sourcePetriRef` bağlanır;
 * deney defteri cryo adımı metni üretilir.
 */
fun olusturPetriCryoSample(
    petri: PetriDish,
    sampleCode: String,
    description: String,
    cryoprotectant: String,
    vialCount: Int,
    storageEnvironment: String,
    location: String,
    notes: String,
    baglam: PetriBaglam = PetriBaglam(),
    nowMillis: Long = System.currentTimeMillis()
): PetriCryoPlani {
    val ref = petriLineageRef(petri, baglam, nowMillis)
    val sample = SampleMaster(
        description = description,
        sampleCode = sampleCode,
        location = location,
        storageEnvironment = storageEnvironment,
        type = "Cryo",
        amount = vialCount.toDouble(),
        initialAmount = vialCount.toDouble(),
        currentAmount = vialCount.toDouble(),
        unit = "vial",
        processNote = notes,
        isCryo = true,
        cryoprotectant = cryoprotectant,
        vialCount = vialCount,
        passageNumber = petri.passageNumber,
        sourcePetriRef = ref
    )
    val adimMetni = AdimYazimMantik.petriCryoAdimMetni(petri, sample, baglam)
    return PetriCryoPlani(sample = sample, adimMetni = adimMetni)
}
