package com.labmate.app.logic

import com.labmate.app.data.ErlenComponentSnapshot
import com.labmate.app.data.ErlenEventType
import com.labmate.app.data.ErlenFlask
import com.labmate.app.data.ErlenFlaskStatus
import com.labmate.app.data.ErlenMediaCategory
import com.labmate.app.data.ErlenMediaComponent
import com.labmate.app.data.ErlenMediaEvent
import com.labmate.app.data.ErlenPopulationRecord
import com.labmate.app.data.PopulationFormat
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt

/** Hazır sıvı besiyeri şablonu (ad + hex renk + varsayılan kategori). */
data class HazirSiviBesiyeri(
    val ad: String,
    val renkHex: String,
    val kategori: String = ErlenMediaCategory.BASE_MEDIA
)

/** Homojen çekim (+ opsiyonel tamamlama) işlemi için canlı önizleme sonucu. */
data class ErlenCekimOnizleme(
    val gecerli: Boolean,
    val hataMesaji: String? = null,
    val hacimOnceMl: Double = 0.0,
    val cekilenMl: Double = 0.0,
    val eklenenMl: Double = 0.0,
    val hacimSonraMl: Double = 0.0,
    val seyrelmeOrani: Double = 1.0,
    val yeniBilesenler: List<ErlenMediaComponent> = emptyList(),
    val yeniSnapshot: List<ErlenComponentSnapshot> = emptyList(),
    val tahminiYeniCfuMl: Double? = null,
    val tahminiYeniRawDeger: Double? = null,
    val tahminiFormat: String? = null
)

/** Erlen besiyeri / çekim mutasyonunun atomik saf çıktı paketi. */
data class ErlenIslemSonucu(
    val basarili: Boolean,
    val hataMesaji: String? = null,
    val guncelErlen: ErlenFlask,
    val olay: ErlenMediaEvent? = null,
    val tahminiPopulasyon: ErlenPopulationRecord? = null,
    val adimMetni: String = ""
)

/** Mikrobiyal büyüme kinetiği özeti (spesifik büyüme hızı μ ve katlanma süresi td). */
data class BuyumeKinetigi(
    val muSaat: Double? = null,
    val katlanmaDakika: Double? = null,
    val sonCfuMl: Double? = null,
    val sonOd600: Double? = null,
    val olcumSayisi: Int = 0
)

/**
 * Sıvı Besiyeri Erlen Düzeneği saf matematik & iş mantığı motoru.
 *
 * Android framework bağımlılığı yoktur — JVM unit testleriyle doğrudan doğrulanır.
 *
 * Sorumluluklar:
 * - Kesik koni geometrisinde hacim → doluluk yüksekliği hesabı ([konikDolulukYuksekligi])
 * - Hacim ağırlıklı RGB karışım rengi hesabı ([karisimRengiArgb])
 * - Homojen çekim (oran koruyucu), opsiyonel otomatik tamamlama ve seyrelme hesabı
 * - Besiyeri ekleme ve hedef hacme tamamlama (top-up) + kapasite doğrulaması
 * - Popülasyon format normalize (CFU/mL), biçimlendirme ve büyüme kinetiği (μ, td)
 */
object ErlenKulturMantigi {

    private const val EPS = 1e-6
    private const val DEFAULT_COLOR_HEX = "#E9C46A"
    private const val EMPTY_COLOR_ARGB = 0xFFD8EEF8.toInt()
    private const val DEFAULT_COLOR_ARGB = 0xFFE9C46A.toInt()

    /** Standart McFarland 1.0 ≈ 3.0 × 10⁸ CFU/mL (0.5 McF ≈ 1.5 × 10⁸ CFU/mL). */
    private const val MCFARLAND_TO_CFU = 3.0e8

    /** 1 g/L kuru hücre ağırlığı ≈ 3.0 × OD600 eşdeğeri (E. coli ~0.33 g/L per OD600). */
    private const val DCW_TO_OD600 = 3.0

    /** Yaygın hazır sıvı besiyerleri ve karakteristik renkleri. */
    val HAZIR_SIVI_BESIYERLERI: List<HazirSiviBesiyeri> = listOf(
        HazirSiviBesiyeri("LB Broth", "#E9C46A", ErlenMediaCategory.BASE_MEDIA),
        HazirSiviBesiyeri("M9 Minimal", "#D8EEF8", ErlenMediaCategory.BASE_MEDIA),
        HazirSiviBesiyeri("Terrific Broth (TB)", "#C97D3A", ErlenMediaCategory.BASE_MEDIA),
        HazirSiviBesiyeri("TSB", "#DFB864", ErlenMediaCategory.BASE_MEDIA),
        HazirSiviBesiyeri("Nutrient Broth", "#E3C87D", ErlenMediaCategory.BASE_MEDIA),
        HazirSiviBesiyeri("PBS Tampon (pH 7.4)", "#E6F4FA", ErlenMediaCategory.BASE_MEDIA),
        HazirSiviBesiyeri("Glukoz %20", "#F2F7FA", ErlenMediaCategory.SUPPLEMENT),
        HazirSiviBesiyeri("MRS Broth", "#9C5A2B", ErlenMediaCategory.BASE_MEDIA),
        HazirSiviBesiyeri("YPD Broth", "#D49B4B", ErlenMediaCategory.BASE_MEDIA)
    )

    private val HAZIR_AD_HARITASI: Map<String, HazirSiviBesiyeri> =
        HAZIR_SIVI_BESIYERLERI.associateBy { it.ad.lowercase(Locale.ROOT) }

    /** Besiyeri adına göre bilinen şablon rengini bulur; yoksa [varsayilan] döner. */
    fun renkHexBul(mediaName: String, varsayilan: String = DEFAULT_COLOR_HEX): String {
        val temiz = mediaName.trim().lowercase(Locale.ROOT)
        if (temiz.isEmpty()) return varsayilan
        HAZIR_AD_HARITASI[temiz]?.let { return it.renkHex }
        HAZIR_SIVI_BESIYERLERI.firstOrNull {
            val k = it.ad.lowercase(Locale.ROOT)
            temiz.contains(k) || k.contains(temiz)
        }?.let { return it.renkHex }
        return varsayilan
    }

    /** Besiyeri adı ve envanter bağlantısına göre bileşen kategorisini belirler. */
    fun kategoriBelirle(mediaName: String, inventoryId: String?): String {
        if (!inventoryId.isNullOrBlank()) return ErlenMediaCategory.INVENTORY
        val hazir = HAZIR_AD_HARITASI[mediaName.trim().lowercase(Locale.ROOT)]
        return hazir?.kategori ?: ErlenMediaCategory.CUSTOM
    }

    /**
     * Kesik koni (Erlenmeyer) geometrisinde hacim oranını [0f, 1f] doğrusal yükseklik oranına [0f, 1f] çevirir.
     *
     * Formül: V(h)/V(1) = (r(h)³ - R₀³) / (R₁³ - R₀³), r(h) = R₀ + (R₁ - R₀)·h
     * ⇒ h = (∛(R₀³ + p·(R₁³ - R₀³)) - R₀) / (R₁ - R₀)
     */
    fun konikDolulukYuksekligi(
        volumeRatio: Float,
        rBottom: Float = 1.0f,
        rTop: Float = 0.28f
    ): Float {
        if (!volumeRatio.isFinite()) return 0f
        val p = volumeRatio.coerceIn(0f, 1f)
        if (p <= 0f) return 0f
        if (p >= 1f) return 1f
        if (!rBottom.isFinite() || !rTop.isFinite() || rBottom <= 0f || rTop < 0f) return p
        if (abs(rTop - rBottom) < 1e-5f) return p

        val r0 = rBottom.toDouble()
        val r1 = rTop.toDouble()
        val r0Cube = r0 * r0 * r0
        val r1Cube = r1 * r1 * r1
        val rAtH = cbrt(r0Cube + p.toDouble() * (r1Cube - r0Cube))
        val h = (rAtH - r0) / (r1 - r0)
        return h.toFloat().coerceIn(0f, 1f)
    }

    /** `#RRGGBB` veya `#AARRGGBB` hex renk dizgisini saf Kotlin ile ARGB Int'e çevirir. */
    fun parseHexColorArgb(hex: String?, fallbackArgb: Int = DEFAULT_COLOR_ARGB): Int {
        val raw = hex?.trim()?.removePrefix("#").orEmpty()
        return when (raw.length) {
            6 -> raw.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() } ?: fallbackArgb
            8 -> raw.toLongOrNull(16)?.toInt() ?: fallbackArgb
            else -> fallbackArgb
        }
    }

    /**
     * Erlen bileşenlerinin hacim ağırlıklı ortalama karışım rengini ARGB `Int` olarak hesaplar.
     * Pozitif hacimli bileşen yoksa açık su/cam tonu döner.
     */
    fun karisimRengiArgb(components: List<ErlenMediaComponent>): Int {
        var totalVol = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        for (c in components) {
            val v = c.volumeMl
            if (!v.isFinite() || v <= 0.0) continue
            val argb = parseHexColorArgb(c.colorHex, DEFAULT_COLOR_ARGB)
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            sumR += r * v
            sumG += g * v
            sumB += b * v
            totalVol += v
        }
        if (totalVol <= 0.0) return EMPTY_COLOR_ARGB
        val r = (sumR / totalVol).roundToInt().coerceIn(0, 255)
        val g = (sumG / totalVol).roundToInt().coerceIn(0, 255)
        val b = (sumB / totalVol).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Erlen içindeki toplam sıvı hacmi (mL). */
    fun toplamHacimMl(flask: ErlenFlask): Double =
        flask.components.sumOf { if (it.volumeMl.isFinite() && it.volumeMl > 0.0) it.volumeMl else 0.0 }

    /** Erlen kapasitesine göre doluluk yüzdesi [0.0, 100.0]. */
    fun dolulukYuzdesi(flask: ErlenFlask): Double {
        if (!flask.capacityMl.isFinite() || flask.capacityMl <= 0.0) return 0.0
        return (toplamHacimMl(flask) / flask.capacityMl * 100.0).coerceIn(0.0, 100.0)
    }

    /** Mevcut bileşenlerden yüzde ve hacim içeren anlık bileşim fotoğrafı üretir. */
    fun bilesimSnapshotOlustur(components: List<ErlenMediaComponent>): List<ErlenComponentSnapshot> {
        val pozitifler = components.filter { it.volumeMl.isFinite() && it.volumeMl > EPS }
        val toplam = pozitifler.sumOf { it.volumeMl }
        if (toplam <= EPS) return emptyList()
        return pozitifler.map { c ->
            ErlenComponentSnapshot(
                mediaName = c.mediaName,
                volumeMl = yuvarla(c.volumeMl, 4),
                percent = yuvarla((c.volumeMl / toplam) * 100.0, 2),
                colorHex = c.colorHex
            )
        }
    }

    /**
     * Homojen çekim ve opsiyonel otomatik tamamlama işlemini erleni değiştirmeden önizler.
     *
     * - Çekimde tüm bileşenler aynı oranla `r = (V0 - Vcek) / V0` çarpılır (oran korunur).
     * - `autoReplenish == true` ise çekilen hacim kadar taze besiyeri eklenir.
     * - `seyrelmeOrani = (V0 - Vcek) / Vfinal` hesaplanır.
     */
    fun homojenCekimOnizleme(
        flask: ErlenFlask,
        withdrawMl: Double,
        autoReplenish: Boolean = false,
        replenishMediaName: String? = null,
        replenishColorHex: String? = null,
        replenishInventoryId: String? = null
    ): ErlenCekimOnizleme {
        val v0 = toplamHacimMl(flask)
        if (!withdrawMl.isFinite() || withdrawMl <= 0.0) {
            return ErlenCekimOnizleme(
                gecerli = false,
                hataMesaji = "Çekilecek hacim sıfırdan büyük olmalıdır.",
                hacimOnceMl = v0
            )
        }
        if (v0 <= EPS) {
            return ErlenCekimOnizleme(
                gecerli = false,
                hataMesaji = "Erlen boş olduğu için hacim çekilemez.",
                hacimOnceMl = 0.0
            )
        }
        if (withdrawMl > v0 + EPS) {
            return ErlenCekimOnizleme(
                gecerli = false,
                hataMesaji = "Çekilecek hacim (${formatSayi(withdrawMl)} mL) mevcut hacmi (${formatSayi(v0)} mL) aşıyor.",
                hacimOnceMl = v0
            )
        }

        val vCek = withdrawMl.coerceAtMost(v0)
        val kalanHacim = (v0 - vCek).coerceAtLeast(0.0)
        val oran = if (v0 > EPS) (kalanHacim / v0).coerceIn(0.0, 1.0) else 0.0

        val yeniListe = mutableListOf<ErlenMediaComponent>()
        for (c in flask.components) {
            if (!c.volumeMl.isFinite() || c.volumeMl <= 0.0) continue
            val yeniVol = c.volumeMl * oran
            if (yeniVol > EPS) {
                yeniListe.add(c.copy(volumeMl = yuvarla(yeniVol, 4)))
            }
        }

        val eklenenMl: Double
        if (autoReplenish) {
            eklenenMl = vCek
            val varsayilanAd = flask.components
                .maxByOrNull { it.volumeMl }
                ?.mediaName
                ?.takeIf { it.isNotBlank() }
                ?: "LB Broth"
            val temizAd = replenishMediaName?.trim().orEmpty().ifEmpty { varsayilanAd }
            val temizEnvId = replenishInventoryId?.trim()?.takeIf { it.isNotEmpty() }
            val renk = replenishColorHex?.trim()?.takeIf { it.isNotEmpty() } ?: renkHexBul(temizAd)
            bilesenEkleVeyaBirles(yeniListe, temizAd, eklenenMl, renk, temizEnvId)
        } else {
            eklenenMl = 0.0
        }

        val vFinal = yeniListe.sumOf { it.volumeMl }
        val seyrelmeOrani = if (vFinal > EPS) (kalanHacim / vFinal).coerceIn(0.0, 1.0) else 0.0
        val snapshot = bilesimSnapshotOlustur(yeniListe)

        val sonPop = sonPopulasyonKaydi(flask)
        val tahminiCfu = sonPop?.let { it.normalizedCfuMl * seyrelmeOrani }
        val tahminiRaw = sonPop?.let {
            if (it.format == PopulationFormat.LOG10_CFU) {
                if (tahminiCfu != null && tahminiCfu > 0.0) log10(tahminiCfu) else 0.0
            } else {
                it.rawValue * seyrelmeOrani
            }
        }

        return ErlenCekimOnizleme(
            gecerli = true,
            hacimOnceMl = yuvarla(v0, 4),
            cekilenMl = yuvarla(vCek, 4),
            eklenenMl = yuvarla(eklenenMl, 4),
            hacimSonraMl = yuvarla(vFinal, 4),
            seyrelmeOrani = yuvarla(seyrelmeOrani, 6),
            yeniBilesenler = yeniListe,
            yeniSnapshot = snapshot,
            tahminiYeniCfuMl = tahminiCfu,
            tahminiYeniRawDeger = tahminiRaw,
            tahminiFormat = sonPop?.format
        )
    }

    /**
     * Homojen çekim (ve isteğe bağlı otomatik tamamlama) işlemini uygular,
     * bileşim snapshot'lı [ErlenMediaEvent] ve gerekirse tahmini seyrelme
     * [ErlenPopulationRecord] kaydını ekleyerek yeni [ErlenFlask] döner.
     */
    fun homojenCekimVeOpsiyonelTamamla(
        flask: ErlenFlask,
        withdrawMl: Double,
        purpose: String = "",
        autoReplenish: Boolean = false,
        replenishMediaName: String? = null,
        replenishColorHex: String? = null,
        replenishInventoryId: String? = null,
        addEstimatedPopulation: Boolean = true,
        elapsedHours: Double? = null,
        note: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): ErlenIslemSonucu {
        val onizleme = homojenCekimOnizleme(
            flask = flask,
            withdrawMl = withdrawMl,
            autoReplenish = autoReplenish,
            replenishMediaName = replenishMediaName,
            replenishColorHex = replenishColorHex,
            replenishInventoryId = replenishInventoryId
        )
        if (!onizleme.gecerli) {
            return ErlenIslemSonucu(
                basarili = false,
                hataMesaji = onizleme.hataMesaji,
                guncelErlen = flask
            )
        }

        val saat = (elapsedHours ?: gecenSaatHesapla(flask, nowMillis)).coerceAtLeast(0.0)
        val temizAmac = purpose.trim()
        val temizNot = note.trim()
        val varsayilanAd = flask.components.maxByOrNull { it.volumeMl }?.mediaName ?: "LB Broth"
        val eklenenAd = if (autoReplenish) {
            replenishMediaName?.trim().orEmpty().ifEmpty { varsayilanAd }
        } else null
        val eklenenEnvId = if (autoReplenish) {
            replenishInventoryId?.trim()?.takeIf { it.isNotEmpty() }
        } else null

        val olay = ErlenMediaEvent(
            id = UUID.randomUUID().toString(),
            timestamp = nowMillis,
            elapsedHours = yuvarla(saat, 4),
            eventType = if (autoReplenish) ErlenEventType.AUTO_REPLENISH else ErlenEventType.WITHDRAW,
            volumeBeforeMl = onizleme.hacimOnceMl,
            deltaWithdrawMl = onizleme.cekilenMl,
            deltaAddMl = onizleme.eklenenMl,
            volumeAfterMl = onizleme.hacimSonraMl,
            addedMediaName = eklenenAd,
            addedInventoryId = eklenenEnvId,
            purpose = temizAmac,
            dilutionRatio = onizleme.seyrelmeOrani,
            note = temizNot,
            compositionSnapshot = CopyOnWriteArrayList(onizleme.yeniSnapshot)
        )

        val sonPop = sonPopulasyonKaydi(flask)
        val tahminiPop = if (addEstimatedPopulation && sonPop != null && (autoReplenish || onizleme.seyrelmeOrani < 1.0 - EPS)) {
            tahminiSeyrelmeKaydiUret(
                sonKayit = sonPop,
                dilutionRatio = onizleme.seyrelmeOrani,
                elapsedHours = saat,
                timestamp = nowMillis,
                linkedMediaEventId = olay.id,
                odToCfuFactor = flask.odToCfuFactor
            )
        } else null

        val yeniPopGecmisi = CopyOnWriteArrayList(flask.populationHistory)
        if (tahminiPop != null) yeniPopGecmisi.add(tahminiPop)

        val guncelErlen = flask.copy(
            components = CopyOnWriteArrayList(onizleme.yeniBilesenler),
            mediaHistory = CopyOnWriteArrayList(flask.mediaHistory + olay),
            populationHistory = yeniPopGecmisi
        )

        val amacParcasi = if (temizAmac.isNotEmpty()) " ($temizAmac)" else ""
        val tamamlamaParcasi = if (autoReplenish && eklenenAd != null) {
            " ve ${formatSayi(onizleme.eklenenMl)} mL $eklenenAd ile tamamlandı (seyrelme ×${formatSayi(onizleme.seyrelmeOrani, 3)})"
        } else {
            " (kalan: ${formatSayi(onizleme.hacimSonraMl)} mL)"
        }
        val adimMetni = "Erlen ${flask.code}: ${formatSayi(onizleme.cekilenMl)} mL çekildi$amacParcasi$tamamlamaParcasi."

        return ErlenIslemSonucu(
            basarili = true,
            guncelErlen = guncelErlen,
            olay = olay,
            tahminiPopulasyon = tahminiPop,
            adimMetni = adimMetni
        )
    }

    /**
     * Erlene doğrudan besiyeri ekler (`isTopUp = false`) veya hedef hacme tamamlar (`isTopUp = true`).
     * Kapasite aşımını ve geçersiz hacimleri doğrular, bileşim snapshot'ı + opsiyonel tahmini
     * seyrelme kaydı üretir.
     */
    fun besiyeriEkleVeyaHedefeTamamla(
        flask: ErlenFlask,
        mediaName: String,
        colorHex: String? = null,
        inventoryId: String? = null,
        amountOrTargetMl: Double,
        isTopUp: Boolean = false,
        addEstimatedPopulation: Boolean = true,
        elapsedHours: Double? = null,
        note: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): ErlenIslemSonucu {
        val temizAd = mediaName.trim()
        if (temizAd.isEmpty()) {
            return ErlenIslemSonucu(
                basarili = false,
                hataMesaji = "Besiyeri adı boş olamaz.",
                guncelErlen = flask
            )
        }
        if (!amountOrTargetMl.isFinite() || amountOrTargetMl <= 0.0) {
            return ErlenIslemSonucu(
                basarili = false,
                hataMesaji = "Hacim sıfırdan büyük olmalıdır.",
                guncelErlen = flask
            )
        }

        val v0 = toplamHacimMl(flask)
        val kapasite = flask.capacityMl
        val eklenecekMl: Double

        if (isTopUp) {
            if (amountOrTargetMl > kapasite + EPS) {
                return ErlenIslemSonucu(
                    basarili = false,
                    hataMesaji = "Hedef hacim (${formatSayi(amountOrTargetMl)} mL) erlen kapasitesini (${formatSayi(kapasite)} mL) aşıyor.",
                    guncelErlen = flask
                )
            }
            eklenecekMl = amountOrTargetMl - v0
            if (eklenecekMl <= EPS) {
                return ErlenIslemSonucu(
                    basarili = false,
                    hataMesaji = "Mevcut hacim (${formatSayi(v0)} mL) hedef hacme (${formatSayi(amountOrTargetMl)} mL) zaten eşit veya üzerinde.",
                    guncelErlen = flask
                )
            }
        } else {
            eklenecekMl = amountOrTargetMl
            if (v0 + eklenecekMl > kapasite + EPS) {
                return ErlenIslemSonucu(
                    basarili = false,
                    hataMesaji = "Toplam hacim (${formatSayi(v0 + eklenecekMl)} mL) erlen kapasitesini (${formatSayi(kapasite)} mL) aşıyor.",
                    guncelErlen = flask
                )
            }
        }

        val temizEnvId = inventoryId?.trim()?.takeIf { it.isNotEmpty() }
        val renk = colorHex?.trim()?.takeIf { it.isNotEmpty() } ?: renkHexBul(temizAd)
        val yeniListe = flask.components
            .filter { it.volumeMl.isFinite() && it.volumeMl > EPS }
            .map { it.copy() }
            .toMutableList()
        bilesenEkleVeyaBirles(yeniListe, temizAd, eklenecekMl, renk, temizEnvId)

        val vFinal = yeniListe.sumOf { it.volumeMl }
        val seyrelmeOrani = if (v0 > EPS && vFinal > EPS) (v0 / vFinal).coerceIn(0.0, 1.0) else 1.0
        val saat = (elapsedHours ?: gecenSaatHesapla(flask, nowMillis)).coerceAtLeast(0.0)
        val snapshot = bilesimSnapshotOlustur(yeniListe)

        val olay = ErlenMediaEvent(
            id = UUID.randomUUID().toString(),
            timestamp = nowMillis,
            elapsedHours = yuvarla(saat, 4),
            eventType = if (isTopUp) ErlenEventType.TOP_UP else ErlenEventType.ADD_MEDIA,
            volumeBeforeMl = yuvarla(v0, 4),
            deltaWithdrawMl = 0.0,
            deltaAddMl = yuvarla(eklenecekMl, 4),
            volumeAfterMl = yuvarla(vFinal, 4),
            addedMediaName = temizAd,
            addedInventoryId = temizEnvId,
            purpose = if (isTopUp) "Hedef hacme tamamlama" else "Besiyeri ekleme",
            dilutionRatio = yuvarla(seyrelmeOrani, 6),
            note = note.trim(),
            compositionSnapshot = CopyOnWriteArrayList(snapshot)
        )

        val sonPop = sonPopulasyonKaydi(flask)
        val tahminiPop = if (addEstimatedPopulation && sonPop != null && v0 > EPS && seyrelmeOrani < 1.0 - EPS) {
            tahminiSeyrelmeKaydiUret(
                sonKayit = sonPop,
                dilutionRatio = seyrelmeOrani,
                elapsedHours = saat,
                timestamp = nowMillis,
                linkedMediaEventId = olay.id,
                odToCfuFactor = flask.odToCfuFactor
            )
        } else null

        val yeniPopGecmisi = CopyOnWriteArrayList(flask.populationHistory)
        if (tahminiPop != null) yeniPopGecmisi.add(tahminiPop)

        val guncelErlen = flask.copy(
            components = CopyOnWriteArrayList(yeniListe),
            mediaHistory = CopyOnWriteArrayList(flask.mediaHistory + olay),
            populationHistory = yeniPopGecmisi
        )

        val adimMetni = if (isTopUp) {
            "Erlen ${flask.code}: ${formatSayi(eklenecekMl)} mL $temizAd ile ${formatSayi(vFinal)} mL hedef hacme tamamlandı."
        } else {
            "Erlen ${flask.code}: ${formatSayi(eklenecekMl)} mL $temizAd eklendi (toplam: ${formatSayi(vFinal)} mL)."
        }

        return ErlenIslemSonucu(
            basarili = true,
            guncelErlen = guncelErlen,
            olay = olay,
            tahminiPopulasyon = tahminiPop,
            adimMetni = adimMetni
        )
    }

    /**
     * Farklı popülasyon ölçüm formatlarını ortak `CFU/mL` ölçeğine normalize eder.
     *
     * - `OD600`: `rawValue * odToCfuFactor` (varsayılan 8×10⁸ CFU/mL per OD600)
     * - `CFU_ML`, `CELLS_ML`: `mantissa * 10^exponent` (verildiyse) ya da `rawValue`
     * - `LOG10_CFU`: `10^rawValue`
     * - `MCFARLAND`: `rawValue * 3.0e8` (0.5 McF ≈ 1.5×10⁸ CFU/mL)
     * - `DCW_GL`: `rawValue * 3.0 * odToCfuFactor` (1 g/L DCW ≈ 3.0 OD600)
     */
    fun normalizeToCfuMl(
        format: String,
        rawValue: Double,
        mantissa: Double? = null,
        exponent: Int? = null,
        odToCfuFactor: Double = 8e8
    ): Double {
        val safeFactor = if (odToCfuFactor.isFinite() && odToCfuFactor > 0.0) odToCfuFactor else 8e8
        val sonuc = when (format) {
            PopulationFormat.OD600 -> {
                if (!rawValue.isFinite() || rawValue <= 0.0) 0.0 else rawValue * safeFactor
            }
            PopulationFormat.CFU_ML, PopulationFormat.CELLS_ML -> {
                if (mantissa != null && exponent != null && mantissa.isFinite()) {
                    if (mantissa <= 0.0) 0.0 else mantissa * 10.0.pow(exponent.toDouble())
                } else {
                    if (!rawValue.isFinite() || rawValue <= 0.0) 0.0 else rawValue
                }
            }
            PopulationFormat.LOG10_CFU -> {
                if (!rawValue.isFinite()) 0.0
                else 10.0.pow(rawValue.coerceIn(-30.0, 30.0))
            }
            PopulationFormat.MCFARLAND -> {
                if (!rawValue.isFinite() || rawValue <= 0.0) 0.0 else rawValue * MCFARLAND_TO_CFU
            }
            PopulationFormat.DCW_GL -> {
                if (!rawValue.isFinite() || rawValue <= 0.0) 0.0 else rawValue * DCW_TO_OD600 * safeFactor
            }
            else -> if (!rawValue.isFinite() || rawValue <= 0.0) 0.0 else rawValue
        }
        return if (sonuc.isFinite() && sonuc >= 0.0) sonuc else 0.0
    }

    /** Pozitif sayıyı `(mantissa, exponent)` bilimsel gösterim çiftine ayırır (`1.0 <= m < 10.0`). */
    fun bilimselAyristir(value: Double): Pair<Double, Int> {
        if (!value.isFinite() || value <= 0.0) return 0.0 to 0
        val exp = floor(log10(value)).toInt()
        val mant = value / 10.0.pow(exp.toDouble())
        return yuvarla(mant, 3) to exp
    }

    /** Popülasyon kaydını okunabilir bilimsel / Türkçe biçimde metne çevirir. */
    fun formatPopDegeri(record: ErlenPopulationRecord): String {
        return when (record.format) {
            PopulationFormat.OD600 -> "${formatSayi(record.rawValue, 3)} OD₆₀₀"
            PopulationFormat.CFU_ML -> "${formatBilimsel(record.rawValue, record.mantissa, record.exponent)} CFU/mL"
            PopulationFormat.CELLS_ML -> "${formatBilimsel(record.rawValue, record.mantissa, record.exponent)} hücre/mL"
            PopulationFormat.LOG10_CFU -> "${formatSayi(record.rawValue, 2)} log₁₀ CFU/mL"
            PopulationFormat.MCFARLAND -> "${formatSayi(record.rawValue, 2)} McF"
            PopulationFormat.DCW_GL -> "${formatSayi(record.rawValue, 2)} g/L"
            else -> "${formatSayi(record.rawValue, 3)} ${PopulationFormat.birim(record.format)}".trim()
        }
    }

    /**
     * Popülasyon geçmişinden spesifik büyüme hızı (`μ`, sa⁻¹), katlanma süresi (`td`, dk),
     * son `CFU/mL` ve son `OD600` değerlerini hesaplar.
     *
     * Kinetik hesapta öncelikle gerçek ölçümler (`!isEstimated`) kullanılır; yeterli gerçek
     * ölçüm yoksa pozitif tüm kayıtlar değerlendirilir.
     */
    fun hesaplaBuyumeKinetigi(
        records: List<ErlenPopulationRecord>,
        odToCfuFactor: Double = 8e8
    ): BuyumeKinetigi {
        if (records.isEmpty()) return BuyumeKinetigi()

        val sirali = records.sortedWith(
            compareBy<ErlenPopulationRecord> { it.elapsedHours }.thenBy { it.timestamp }
        )
        val son = sirali.last()
        val safeFactor = if (odToCfuFactor.isFinite() && odToCfuFactor > 0.0) odToCfuFactor else 8e8
        val sonCfu = son.normalizedCfuMl.takeIf { it.isFinite() && it >= 0.0 }
        val sonOd = when {
            son.format == PopulationFormat.OD600 && son.rawValue.isFinite() -> son.rawValue
            sonCfu != null -> sonCfu / safeFactor
            else -> null
        }

        val gercekPozitif = sirali.filter { !it.isEstimated && it.normalizedCfuMl > 0.0 && it.normalizedCfuMl.isFinite() }
        val kaynak = if (gercekPozitif.size >= 2) {
            gercekPozitif
        } else {
            sirali.filter { it.normalizedCfuMl > 0.0 && it.normalizedCfuMl.isFinite() }
        }

        var muSaat: Double? = null
        var katlanmaDk: Double? = null
        if (kaynak.size >= 2) {
            val sonNokta = kaynak.last()
            val oncekiNokta = kaynak.dropLast(1).lastOrNull { (sonNokta.elapsedHours - it.elapsedHours) > EPS }
            if (oncekiNokta != null) {
                val dt = sonNokta.elapsedHours - oncekiNokta.elapsedHours
                val mu = ln(sonNokta.normalizedCfuMl / oncekiNokta.normalizedCfuMl) / dt
                if (mu.isFinite()) {
                    muSaat = yuvarla(mu, 4)
                    if (mu > EPS) {
                        katlanmaDk = yuvarla((ln(2.0) / mu) * 60.0, 2)
                    }
                }
            }
        }

        return BuyumeKinetigi(
            muSaat = muSaat,
            katlanmaDakika = katlanmaDk,
            sonCfuMl = sonCfu,
            sonOd600 = sonOd?.let { yuvarla(it, 4) },
            olcumSayisi = records.size
        )
    }

    /** Mevcut erlen listesindeki en büyük `E<n>` kodunu bularak bir sonraki kodu üretir (`E1`, `E2`…). */
    fun sonrakiErlenKodu(erlens: List<ErlenFlask>): String {
        val regex = Regex("^E(\\d+)$", RegexOption.IGNORE_CASE)
        val maxNo = erlens.mapNotNull { flask ->
            regex.matchEntire(flask.code.trim())?.groupValues?.getOrNull(1)?.toIntOrNull()
        }.maxOrNull() ?: 0
        return "E${maxNo + 1}"
    }

    /**
     * Varsayılan yeni [ErlenFlask] ve başlangıç dolum olayını (`INITIAL_FILL`) oluşturur.
     */
    fun varsayilanErlenOlustur(
        kod: String = "E1",
        kapasiteMl: Double = 500.0,
        baslangicHacimMl: Double = 100.0,
        baslangicBesiyeri: String = "LB Broth",
        renkHex: String? = null,
        envanterId: String? = null,
        etiket: String = "",
        sicaklikC: Double = 37.0,
        rpm: Int = 180,
        organizma: String = "",
        hedefCalismaHacmiMl: Double? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): ErlenFlask {
        val safeCap = if (kapasiteMl.isFinite() && kapasiteMl > 0.0) kapasiteMl else 500.0
        val safeVol = if (baslangicHacimMl.isFinite()) baslangicHacimMl.coerceIn(0.0, safeCap) else 0.0
        val temizBesiyeri = baslangicBesiyeri.trim().ifEmpty { "LB Broth" }
        val temizEnvId = envanterId?.trim()?.takeIf { it.isNotEmpty() }
        val secilenRenk = renkHex?.trim()?.takeIf { it.isNotEmpty() } ?: renkHexBul(temizBesiyeri)
        val bilesenler = CopyOnWriteArrayList<ErlenMediaComponent>()
        val gecmis = CopyOnWriteArrayList<ErlenMediaEvent>()

        if (safeVol > EPS) {
            bilesenler.add(
                ErlenMediaComponent(
                    id = UUID.randomUUID().toString(),
                    mediaName = temizBesiyeri,
                    inventoryId = temizEnvId,
                    volumeMl = yuvarla(safeVol, 4),
                    colorHex = secilenRenk,
                    category = kategoriBelirle(temizBesiyeri, temizEnvId)
                )
            )
            val snapshot = bilesimSnapshotOlustur(bilesenler)
            gecmis.add(
                ErlenMediaEvent(
                    id = UUID.randomUUID().toString(),
                    timestamp = nowMillis,
                    elapsedHours = 0.0,
                    eventType = ErlenEventType.INITIAL_FILL,
                    volumeBeforeMl = 0.0,
                    deltaWithdrawMl = 0.0,
                    deltaAddMl = yuvarla(safeVol, 4),
                    volumeAfterMl = yuvarla(safeVol, 4),
                    addedMediaName = temizBesiyeri,
                    addedInventoryId = temizEnvId,
                    purpose = "Başlangıç dolumu",
                    dilutionRatio = 1.0,
                    note = "",
                    compositionSnapshot = CopyOnWriteArrayList(snapshot)
                )
            )
        }

        return ErlenFlask(
            id = UUID.randomUUID().toString(),
            code = kod.trim().ifEmpty { "E1" },
            label = etiket.trim(),
            capacityMl = safeCap,
            targetWorkingVolumeMl = hedefCalismaHacmiMl?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(safeCap)
                ?: safeVol.takeIf { it > EPS },
            temperatureC = if (sicaklikC.isFinite()) sicaklikC else 37.0,
            shakingRpm = rpm.coerceAtLeast(0),
            organismName = organizma.trim(),
            status = ErlenFlaskStatus.INCUBATING,
            odToCfuFactor = 8e8,
            incubationStartMillis = nowMillis,
            components = bilesenler,
            mediaHistory = gecmis,
            populationHistory = CopyOnWriteArrayList()
        )
    }

    /** İnkübasyon başlangıcına göre geçen saati hesaplar. */
    fun gecenSaatHesapla(flask: ErlenFlask, nowMillis: Long = System.currentTimeMillis()): Double {
        val baslangic = flask.incubationStartMillis
        if (baslangic != null && baslangic > 0L) {
            return ((nowMillis - baslangic).coerceAtLeast(0L) / 3_600_000.0)
        }
        val maxOlay = flask.mediaHistory.maxOfOrNull { it.elapsedHours } ?: 0.0
        val maxPop = flask.populationHistory.maxOfOrNull { it.elapsedHours } ?: 0.0
        return maxOf(maxOlay, maxPop, 0.0)
    }

    // ── DAHİLİ YARDIMCILAR ───────────────────────────────────────────────────

    private fun bilesenEkleVeyaBirles(
        liste: MutableList<ErlenMediaComponent>,
        mediaName: String,
        addMl: Double,
        colorHex: String,
        inventoryId: String?
    ) {
        val eslesenIdx = liste.indexOfFirst { c ->
            if (!inventoryId.isNullOrBlank() && !c.inventoryId.isNullOrBlank()) {
                c.inventoryId.equals(inventoryId, ignoreCase = true)
            } else {
                c.mediaName.trim().equals(mediaName.trim(), ignoreCase = true) &&
                    (inventoryId.isNullOrBlank() || c.inventoryId.isNullOrBlank())
            }
        }
        if (eslesenIdx >= 0) {
            val eski = liste[eslesenIdx]
            liste[eslesenIdx] = eski.copy(
                volumeMl = yuvarla(eski.volumeMl + addMl, 4),
                inventoryId = eski.inventoryId ?: inventoryId
            )
        } else {
            liste.add(
                ErlenMediaComponent(
                    id = UUID.randomUUID().toString(),
                    mediaName = mediaName,
                    inventoryId = inventoryId,
                    volumeMl = yuvarla(addMl, 4),
                    colorHex = colorHex,
                    category = kategoriBelirle(mediaName, inventoryId)
                )
            )
        }
    }

    private fun sonPopulasyonKaydi(flask: ErlenFlask): ErlenPopulationRecord? =
        flask.populationHistory.maxWithOrNull(
            compareBy<ErlenPopulationRecord> { it.elapsedHours }.thenBy { it.timestamp }
        )

    private fun tahminiSeyrelmeKaydiUret(
        sonKayit: ErlenPopulationRecord,
        dilutionRatio: Double,
        elapsedHours: Double,
        timestamp: Long,
        linkedMediaEventId: String,
        odToCfuFactor: Double
    ): ErlenPopulationRecord {
        val yeniCfu = (sonKayit.normalizedCfuMl * dilutionRatio).coerceAtLeast(0.0)
        val yeniRaw: Double
        val yeniMantissa: Double?
        val yeniExponent: Int?

        when (sonKayit.format) {
            PopulationFormat.CFU_ML, PopulationFormat.CELLS_ML -> {
                val taban = if (sonKayit.mantissa != null && sonKayit.exponent != null) {
                    sonKayit.mantissa!! * 10.0.pow(sonKayit.exponent!!.toDouble())
                } else {
                    sonKayit.rawValue
                }
                yeniRaw = (taban * dilutionRatio).coerceAtLeast(0.0)
                if (yeniRaw > 0.0) {
                    val (m, e) = bilimselAyristir(yeniRaw)
                    yeniMantissa = m
                    yeniExponent = e
                } else {
                    yeniMantissa = 0.0
                    yeniExponent = 0
                }
            }
            PopulationFormat.LOG10_CFU -> {
                yeniRaw = if (yeniCfu > 0.0) yuvarla(log10(yeniCfu), 4) else 0.0
                yeniMantissa = null
                yeniExponent = null
            }
            else -> {
                yeniRaw = yuvarla((sonKayit.rawValue * dilutionRatio).coerceAtLeast(0.0), 4)
                yeniMantissa = null
                yeniExponent = null
            }
        }

        val normalized = if (yeniCfu > 0.0) {
            yeniCfu
        } else {
            normalizeToCfuMl(sonKayit.format, yeniRaw, yeniMantissa, yeniExponent, odToCfuFactor)
        }

        return ErlenPopulationRecord(
            id = UUID.randomUUID().toString(),
            timestamp = timestamp,
            elapsedHours = yuvarla(elapsedHours, 4),
            format = sonKayit.format,
            rawValue = yeniRaw,
            mantissa = yeniMantissa,
            exponent = yeniExponent,
            normalizedCfuMl = normalized,
            isEstimated = true,
            isEdited = false,
            linkedMediaEventId = linkedMediaEventId,
            note = "Tahmini seyrelme (×${formatSayi(dilutionRatio, 3)})"
        )
    }

    private fun yuvarla(deger: Double, basamak: Int): Double {
        if (!deger.isFinite()) return 0.0
        val carpan = 10.0.pow(basamak.toDouble())
        return round(deger * carpan) / carpan
    }

    private fun formatSayi(deger: Double, maxOndalik: Int = 2): String {
        if (!deger.isFinite()) return "0"
        val formatli = String.format(Locale.US, "%.${maxOndalik}f", deger)
        return if (formatli.contains('.')) {
            formatli.trimEnd('0').trimEnd('.')
        } else formatli
    }

    private fun formatBilimsel(rawValue: Double, mantissa: Double?, exponent: Int?): String {
        val (m, e) = if (mantissa != null && exponent != null && mantissa.isFinite()) {
            mantissa to exponent
        } else {
            bilimselAyristir(rawValue)
        }
        if (m <= 0.0) return "0"
        return "${formatSayi(m, 2)} × 10${ustSimge(e)}"
    }

    private fun ustSimge(sayi: Int): String = sayi.toString().map { ch ->
        when (ch) {
            '-' -> '⁻'
            '0' -> '⁰'
            '1' -> '¹'
            '2' -> '²'
            '3' -> '³'
            '4' -> '⁴'
            '5' -> '⁵'
            '6' -> '⁶'
            '7' -> '⁷'
            '8' -> '⁸'
            '9' -> '⁹'
            else -> ch
        }
    }.joinToString("")
}
