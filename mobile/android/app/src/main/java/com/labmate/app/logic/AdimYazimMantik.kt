package com.labmate.app.logic

import com.labmate.app.data.ExperimentSetupContainer
import com.labmate.app.data.PetriDish
import com.labmate.app.data.PetriInoculationType
import com.labmate.app.data.ProcedureStep
import com.labmate.app.data.SampleMaster
import com.labmate.app.data.SubstanceType
import com.labmate.app.data.WellData
import com.labmate.app.data.WellEntry
import com.labmate.app.data.WellEntryType

/**
 * Faz 26 — Otonom yürütücü adımı → tüp girişi saf mantığı.
 *
 * Sorumluluklar:
 * - Adım tipi rotası (`ADD_SUBSTANCE` → ekleme, `MEASUREMENT` → ölçüm, `WAIT` → bekleme).
 * - Yürütücü hedef listesi (tüp adları + varsa şişe).
 * - Miktar metni parse kuralları (virgül→nokta, geçersiz → 0 koruması).
 * - Adım → [WellEntry] eşlemesi ve container'a kalıcı yazım (repository ile sözleşmeli).
 *
 * Saf fonksiyonlar: repository/UI/Android bağımlılığı yok, JVM unit testleri ile doğrulanır.
 */
object AdimYazimMantik {

    /** Yürütücü adım rolleri (UI rotası + yazım kararı bu enum üzerinden verilir). */
    enum class AdimRolu { EKLEME, OLCUM, BEKLEME, EYLEM }

    /** [type] metninden adım rolü; bilinmeyen/boş tip güvenli biçimde EYLEM (yalnız ilerletir). */
    fun adimRolu(type: String?): AdimRolu = when (type) {
        "ADD_SUBSTANCE" -> AdimRolu.EKLEME
        "MEASUREMENT" -> AdimRolu.OLCUM
        "WAIT" -> AdimRolu.BEKLEME
        else -> AdimRolu.EYLEM
    }

    /** Ekleme/ölçüm adımlarında hedef (tüp/şişe/kuyu) seçimi zorunludur; bekleme/eylemde yoktur. */
    fun secimZorunluMu(type: String?): Boolean = adimRolu(type) == AdimRolu.EKLEME || adimRolu(type) == AdimRolu.OLCUM

    /** Ölçüm adımı mı? (MEASUREMENT — yürütücü çoklu hedef + kısayol akışını bu kararla açar.) */
    fun olcumAdimiMi(type: String?): Boolean = adimRolu(type) == AdimRolu.OLCUM

    /** Ekleme adımı mı? (ADD_SUBSTANCE — yürütücü çoklu tüp seçim panelini bu kararla açar.) */
    fun eklemeAdimiMi(type: String?): Boolean = adimRolu(type) == AdimRolu.EKLEME

    /**
     * Yürütücü hedef seçeneği.
     * - [etiket]: kullanıcıya görünen ad ("Tüp 1", "Şişe (Ana Şişe)", "A1").
     * - [kimlik]: yazım anahtarı — tüpte WellData.name, şişede wells anahtarı
     *   "BOTTLE_MAIN", plaka kuyusunda grid kimliği ("A1").
     */
    data class YurutucuHedef(val etiket: String, val kimlik: String, val siseMi: Boolean)

    /** Şişe kimliği — container.wells anahtarı (deleteWellEntry/updateWellEntry sözleşmesi ile aynı). */
    const val SISE_KIMLIK = "BOTTLE_MAIN"

    /** Plaka satır/sütun sayısı (plateType yoksa WELL_96 — labStateKur varsayımı ile aynı). */
    private fun plakaOlcusu(plateType: com.labmate.app.data.PlateType?): Pair<Int, Int> = when (plateType) {
        com.labmate.app.data.PlateType.WELL_12 -> 3 to 4
        com.labmate.app.data.PlateType.WELL_24 -> 4 to 6
        com.labmate.app.data.PlateType.WELL_48 -> 6 to 8
        else -> 8 to 12
    }

    /**
     * Adımın yazılacağı hedef listesi.
     *
     * - TÜP: [tubeAdlari] (çağıran taraf LabState.tubeNames üzerinden canlı adları verir;
     *   yeniden adlandırma sonrası yazım bayat isimle tüp çoğaltmasın).
     * - ŞİŞE: yalnız düzenek `BOTTLE` ise; etiket şişenin görünür adıdır, kimlik daima [SISE_KIMLIK].
     * - PLAKA KUYULARI: `MICROPLATE`/`BOTH` düzeneklerinde ızgara kimlikleri ("A1"…);
     *   kimlik grid anahtarıdır (yazım [entryEkle] wells bacağına düşer), etiket
     *   varsa kullanıcı kuyu adıdır. Plaka wells'i boş olsa bile ızgara üretilir.
     */
    fun adayHedefler(
        container: ExperimentSetupContainer?,
        tubeAdlari: List<String> = container?.tubes?.map { it.name } ?: emptyList()
    ): List<YurutucuHedef> {
        val hedefler = tubeAdlari
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { YurutucuHedef(etiket = it, kimlik = it, siseMi = false) }
            .toMutableList()
        if (container?.setupType == "BOTTLE") {
            val siseAd = container.wells?.get(SISE_KIMLIK)?.name?.trim()?.takeIf { it.isNotEmpty() } ?: "Şişe"
            hedefler.add(YurutucuHedef(etiket = "Şişe ($siseAd)", kimlik = SISE_KIMLIK, siseMi = true))
        }
        if (container?.setupType == "MICROPLATE" || container?.setupType == "BOTH") {
            val (rows, cols) = plakaOlcusu(container.plateType)
            val mevcutAdlar: Map<String, String> = container.wells.orEmpty()
                .filterKeys { it != SISE_KIMLIK }
                .mapNotNull { (kimlik, wd) ->
                    val ad = wd.name.trim().takeIf { it.isNotEmpty() && it != kimlik } ?: return@mapNotNull null
                    kimlik to ad
                }
                .toMap()
            for (kimlik in SetupIcerikMantik.kuyuKimlikleri(rows, cols)) {
                if (hedefler.any { it.kimlik == kimlik }) continue
                hedefler.add(
                    YurutucuHedef(
                        etiket = mevcutAdlar[kimlik]?.let { "$kimlik ($it)" } ?: kimlik,
                        kimlik = kimlik,
                        siseMi = false
                    )
                )
            }
        }
        return hedefler
    }

    /**
     * Miktar parse kuralları:
     * - Boş/null → 0.0 (koruma).
     * - Virgül ondalık noktaya çevrilir ("1,5" → 1.5).
     * - "5 mL" gibi "sayı + birim" metinlerinden ilk sayısal değer ayıklanır.
     * - Sayısal olmayan ("abc"), NaN/Infinity → 0.0 (koruma).
     * - Negatif değer korunur (ölçümlerde geçerli olabilir); ekleme girişinde [adimEntryUret] 0'a kırpar.
     */
    fun miktarParse(metin: String?): Double {
        val temiz = metin?.trim().orEmpty()
        if (temiz.isEmpty()) return 0.0
        val dogrudan = temiz.replace(',', '.').toDoubleOrNull()
        if (dogrudan != null) return if (dogrudan.isFinite()) dogrudan else 0.0
        val ayiklanan = SAYI_BULUCU.find(temiz)?.value?.replace(',', '.')?.toDoubleOrNull()
        return if (ayiklanan != null && ayiklanan.isFinite()) ayiklanan else 0.0
    }

    private val SAYI_BULUCU = Regex("""[-+]?\d+(?:[.,]\d+)?""")
    private val BIRIM_BULUCU = Regex("""[-+]?\d+(?:[.,]\d+)?\s*([^\d\s.,]+)""")

    /**
     * Ölçüm değeri yazılabilir mi? (yalnızca tam sayı/ondalık; virgül/nokta destekli).
     * Ekleme adımlarında alan yoktur; ölçümde "Kaydet ve Geç" butonunu yönetir.
     */
    fun olcumDegerGecerliMi(metin: String?): Boolean {
        val temiz = metin?.trim().orEmpty()
        if (temiz.isEmpty()) return false
        val deger = temiz.replace(',', '.').toDoubleOrNull() ?: return false
        return deger.isFinite()
    }

    /**
     * "Tamamla" butonu aktif mi? Saf karar — executor UI'ının tek doğruluk kaynağı.
     * - EKLEME: en az bir hedef seçimi zorunlu (tüp/şişe/kuyu).
     * - OLCUM: hedef + geçerli değer zorunlu ("Kaydetmeden Geç" her zaman alternatiftir).
     * - BEKLEME/EYLEM: hedef gerekmez (butonlar kendi akışlarında).
     */
    fun tamamlaAktifMi(stepType: String?, hedefSeciliMi: Boolean, olcumDegerMetni: String?): Boolean =
        when (adimRolu(stepType)) {
            AdimRolu.EKLEME -> hedefSeciliMi
            AdimRolu.OLCUM -> hedefSeciliMi && olcumDegerGecerliMi(olcumDegerMetni)
            else -> true
        }

    /**
     * Adımın birimi: `step.unit` öncelikli; yoksa "5 mL" gibi miktar metninden birim
     * ayrıştırılır; o da yoksa boş (mevcut ekleme deseninde birim yoksa "" yazılır).
     */
    fun adimBirimi(step: ProcedureStep): String {
        step.unit?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val miktarMetni = step.amount?.trim().orEmpty()
        return BIRIM_BULUCU.find(miktarMetni)?.groupValues?.get(1)?.trim().orEmpty()
    }

    /** Yazma planı: hedef kimliği + yazılacak entry (repository.addWellEntry girdisi). */
    data class YazilacakGiris(val hedefKimlik: String, val entry: WellEntry)

    /**
     * Adım → [WellEntry] eşlemesi.
     *
     * - EKLEME: substanceName = adım.maddeAdı (boşsa açıklama), amount = parse(miktar)
     *   (negatif → 0 koruması), unit = [adimBirimi], substanceType = adım tipi (yoksa LIQUID).
     * - OLCUM: substanceName = adım.açıklama, amount = girilen değer ([olcumDeger]; boşsa
     *   adım.measuredValue), unit = girilen birim (boşsa adım.birim), negatif korunur.
     * - `type` alanı her iki durumda da MEASUREMENT — mevcut kalıcı ekleme deseni
     *   (addEntryToBottle / Editor "Ekle & Dağıt") ile audit tutarlılığı.
     *
     * Null döner: hedef yok/boş, adım rolü ekleme/ölçüm değil ya da içerik eksik
     * (eklemede madde adı boş, ölçümdedeğer hiç girilmemiş). Çağırıcı null'u hata sayar.
     */
    fun adimEntryUret(
        step: ProcedureStep,
        hedefKimlik: String?,
        olcumDeger: String? = null,
        olcumBirim: String? = null
    ): YazilacakGiris? {
        val hedef = hedefKimlik?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when (adimRolu(step.type)) {
            AdimRolu.EKLEME -> {
                val maddeAdi = step.substanceName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: step.description.trim().takeIf { it.isNotEmpty() }
                    ?: return null
                YazilacakGiris(
                    hedefKimlik = hedef,
                    entry = WellEntry(
                        type = WellEntryType.MEASUREMENT,
                        substanceName = maddeAdi,
                        amount = miktarParse(step.amount).coerceAtLeast(0.0),
                        unit = adimBirimi(step),
                        substanceType = step.substanceType ?: SubstanceType.LIQUID
                    )
                )
            }
            AdimRolu.OLCUM -> {
                val degerMetni = olcumDeger?.trim()?.takeIf { it.isNotEmpty() }
                    ?: step.measuredValue?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return null
                if (!olcumDegerGecerliMi(degerMetni)) return null
                val aciklama = step.description.trim().takeIf { it.isNotEmpty() } ?: "Ölçüm"
                val birim = olcumBirim?.trim()?.takeIf { it.isNotEmpty() }
                    ?: step.unit?.trim().orEmpty()
                YazilacakGiris(
                    hedefKimlik = hedef,
                    entry = WellEntry(
                        type = WellEntryType.MEASUREMENT,
                        substanceName = aciklama,
                        amount = miktarParse(degerMetni),
                        unit = birim,
                        substanceType = step.substanceType ?: SubstanceType.LIQUID
                    )
                )
            }
            else -> null
        }
    }

    /**
     * Container'a [entry] yazar; orijinal liste/nesne yerine yeni container döner.
     *
     * Copy-on-write sözleşmesi: verilen [container] ve içindeki [WellData]
     * örnekleri **değiştirilmez** — mevcut `entries` listesi kopyalanıp üzerine
     * yazılır. Aksi halde akıştaki (StateFlow) eski container da aynı değişikliği
     * görür, `equals` dedup emission'ı düşürür ve UI anında güncellenmez.
     *
     * Yönlendirme [deleteWellEntry]/[updateWellEntry] (bulWellData) sözleşmesiyle aynıdır:
     * - TUBERACK → `tubes`, isme göre eşleşir (yoksa tüp oluşturulur).
     * - MICROPLATE → `wells`, kuyu kimliğine göre (yoksa kuyu oluşturulur).
     * - BOTTLE → `wells[SISE_KIMLIK]` (şişe girdisi tüpe değil şişeye yazılır).
     */
    fun entryEkle(
        container: ExperimentSetupContainer,
        wellName: String,
        entry: WellEntry
    ): ExperimentSetupContainer = if (container.setupType == "TUBERACK") {
        val mevcut = container.tubes?.find { it.name == wellName }
        val guncel = entryEkleMisafir(mevcut, wellName, entry)
        val tubesList = java.util.concurrent.CopyOnWriteArrayList(
            (container.tubes ?: emptyList<WellData>()).map {
                if (it.name == wellName) guncel else it
            }
        )
        if (mevcut == null) tubesList.add(guncel)
        container.copy(tubes = tubesList)
    } else {
        val mevcut = container.wells?.get(wellName)
        val guncel = entryEkleMisafir(mevcut, wellName, entry)
        container.copy(wells = (container.wells ?: emptyMap()) + (wellName to guncel))
    }

    /** Mevcut kuyuya [entry] ekler: paylaşılan `entries` listesi yerine yeni liste + yeni [WellData]. */
    private fun entryEkleMisafir(mevcut: WellData?, wellName: String, entry: WellEntry): WellData =
        if (mevcut == null) {
            WellData(name = wellName, entries = java.util.concurrent.CopyOnWriteArrayList(listOf(entry)))
        } else {
            mevcut.copy(
                entries = java.util.concurrent.CopyOnWriteArrayList<WellEntry>(mevcut.entries).apply { add(entry) }
            )
        }

    // ── Petri deney defteri adım üreticileri ─────────────────────────────────

    /** Sayıyı "16" / "16.5" biçiminde yazar (gereksiz ondalık sıfırları atlar). */
    private fun sayiMetni(deger: Double): String {
        val tam = deger.toLong()
        return if (deger == tam.toDouble()) tam.toString() else deger.toString()
    }

    /** Geçen süre özeti → "18 sa 42 dk" / "45 dk" (defter cümleleri için "geçti" eki yok). */
    private fun sureMetni(bilgi: PetriInkubasyonBilgisi): String {
        val saat = bilgi.elapsedMinutes / 60
        val dakika = bilgi.elapsedMinutes % 60
        return if (saat > 0) "$saat sa $dakika dk" else "$dakika dk"
    }

    /**
     * Zon çapı (mm) otomatik deney defteri kayıt üretici.
     *
     * Bir petrideki kuyucuklar (`agarWells`) ve antibiyotik plakları
     * (`antibioticDiscs`) için `zoneDiameterMm != null` olan her biri için
     * deney defterine düşülecek tam cümleyi üretir:
     *
     * - Antibiyotik Plağı: `…; {ad} (Antibiyotik Plağı - {kod}, {doz}) için {zon} çapında zon oluşturdu.`
     * - MİK/MBK Kuyucuk: `…; Kuyucuk {kod} ({amaç} - {madde}, {doz/hacim}) için {zon} çapında zon oluşturdu.`
     *
     * Başlangıç: `📋 [Petri {kod} - Pasaj #{n}] {örnek} örneği, {besiyeri} besiyerinde,
     * {sıcaklık, koşul} koşullarda {süre} inkübasyon sonucunda;`
     *
     * [ornekMetni] verilmezse petrinin örnek adı / etiketi / kodu sırasıyla kullanılır.
     * Saf üretim: `loggedToNotebook` bayrağına dokunmaz (işaretleme çağırıcıda).
     */
    fun uretPetriZonDefterKayitlari(
        petri: PetriDish,
        ornekMetni: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): List<String> {
        val bilgi = hesaplaPetriInkubasyonDurumu(petri, nowMillis)
        val ornek = ornekMetni?.trim()?.takeIf { it.isNotEmpty() }
            ?: petri.sampleName.trim().takeIf { it.isNotEmpty() }
            ?: petri.label.trim().takeIf { it.isNotEmpty() }
            ?: petri.code
        val besiyeri = petri.mediaName.trim().ifBlank { "belirtilmeyen" }
        val sicaklik = petri.incubationTempC?.let { "${sayiMetni(it)} °C" }
            ?: "sıcaklık belirtilmemiş"
        val kosul = petri.incubationCondition.trim().ifBlank { "koşul belirtilmemiş" }
        val sure = sureMetni(bilgi)
        val onEk = "📋 [Petri ${petri.code} - Pasaj #${petri.passageNumber}] " +
            "$ornek örneği, $besiyeri besiyerinde, $sicaklik, $kosul koşullarda " +
            "$sure inkübasyon sonucunda; "

        val cumleler = mutableListOf<String>()

        for (disc in petri.antibioticDiscs) {
            val zon = disc.zoneDiameterMm ?: continue
            val ad = disc.antibioticName.trim().ifBlank { disc.discCode }
            val doz = disc.dose.trim().ifBlank { "doz belirtilmemiş" }
            cumleler.add(
                onEk +
                    "$ad (Antibiyotik Plağı - ${disc.discCode}, $doz) için " +
                    "${sayiMetni(zon)} mm çapında zon oluşturdu."
            )
        }

        for (well in petri.agarWells) {
            val zon = well.zoneDiameterMm ?: continue
            val madde = well.substanceName.trim().ifBlank { "madde belirtilmemiş" }
            val amac = well.testPurpose.trim().ifBlank { "MİK" }
            val dozHacim = listOfNotNull(
                well.concentration.trim().takeIf { it.isNotEmpty() },
                well.volumeUl?.let { "${sayiMetni(it)} µL" }
            ).joinToString(", ").ifBlank { "belirtilmemiş" }
            cumleler.add(
                onEk +
                    "Kuyucuk ${well.wellCode} ($amac - $madde, $dozHacim) için " +
                    "${sayiMetni(zon)} mm çapında zon oluşturdu."
            )
        }

        return cumleler
    }

    /** Pasajlama adımı deney defteri metni ([hazirlaPetriPasaj] planından üretilir). */
    fun petriPasajAdimMetni(
        kaynak: PetriDish,
        yeni: PetriDish,
        hedefBaglam: PetriBaglam
    ): String {
        val kaynakEtiket = kaynak.label.trim().ifBlank { kaynak.code }
        val ekim = PetriInoculationType.baslik(yeni.inoculationType)
        val besiyeri = yeni.mediaName.trim().ifBlank { "belirtilmeyen" }
        val sicaklik = yeni.incubationTempC?.let { "${sayiMetni(it)} °C" }
            ?: "sıcaklık belirtilmemiş"
        val kosul = yeni.incubationCondition.trim().ifBlank { "koşul belirtilmemiş" }
        val hedefAd = hedefBaglam.setupName.trim().ifBlank { hedefBaglam.experimentTitle.trim() }
        val hedefBilgi = hedefAd.takeIf { it.isNotEmpty() }?.let { " → $it" } ?: ""

        return "📋 [Petri ${kaynak.code} - Pasaj #${kaynak.passageNumber}] " +
            "$kaynakEtiket kaynağından yeni petri pasajlandı$hedefBilgi: " +
            "${yeni.code} (Pasaj #${yeni.passageNumber}) · $ekim · $besiyeri besiyeri · " +
            "$sicaklik, $kosul koşullarında ${yeni.targetDurationHours} sa hedef inkübasyon."
    }

    /** Cryo stok adımı deney defteri metni ([olusturPetriCryoSample] planından üretilir). */
    fun petriCryoAdimMetni(
        petri: PetriDish,
        sample: SampleMaster,
        baglam: PetriBaglam = PetriBaglam()
    ): String {
        val ornek = sample.description.trim().ifBlank { sample.sampleCode }
        val kriyo = sample.cryoprotectant?.trim()?.takeIf { it.isNotEmpty() }
            ?: "kriyoprotektan belirtilmemiş"
        val vial = sample.vialCount?.toString() ?: "0"
        val ortam = sample.storageEnvironment?.trim()?.takeIf { it.isNotEmpty() }
            ?: "saklama ortamı belirtilmemiş"
        val konum = sample.location.trim().takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: ""
        val hedefAd = baglam.setupName.trim().ifBlank { baglam.experimentTitle.trim() }
        val hedefBilgi = hedefAd.takeIf { it.isNotEmpty() }?.let { " [$it]" } ?: ""

        return "📋 [Petri ${petri.code} - Pasaj #${petri.passageNumber}]$hedefBilgi " +
            "$ornek petrisinden cryo stok üretildi: ${sample.sampleCode} kodlu $vial vial, " +
            "$kriyo kriyoprotektan ile $ortam$konum koşullarında saklanacak."
    }
}
