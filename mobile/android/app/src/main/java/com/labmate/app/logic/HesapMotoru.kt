package com.labmate.app.logic

import java.util.UUID

object HesapMotoru {

    // ── 1. C1 * V1 = C2 * V2 HESABI ──────────────────────────────────────────

    enum class DerisimBirimi(val carpanMolar: Double, val simge: String) {
        M(1.0, "M"),
        MM(1e-3, "mM"),
        UM(1e-6, "µM"),
        NM(1e-9, "nM"),
        PERCENT(0.01, "%"),
        X(1.0, "X")
    }

    enum class HacimBirimi(val carpanLitre: Double, val simge: String) {
        L(1.0, "L"),
        ML(1e-3, "mL"),
        UL(1e-6, "µL")
    }

    data class SeyreltmeSonucu(
        val c1: Double,
        val c1Birim: DerisimBirimi,
        val v1: Double,
        val v1Birim: HacimBirimi,
        val c2: Double,
        val c2Birim: DerisimBirimi,
        val v2: Double,
        val v2Birim: HacimBirimi,
        val cozenHacim: Double, // V2 - V1 (aynı birimde)
        val cozenHacimBirim: HacimBirimi,
        val aciklamaMetni: String,
        val hesaplananParametre: String = "V1"
    )

    /**
     * C1 * V1 = C2 * V2 denkleminde eksik (null veya <= 0) olan tek bir değişkeni çözer.
     * Genellikle V1 bilinmez (ne kadar stok almalıyım?).
     */
    fun hesaplaSeyreltme(
        c1: Double?, c1Birim: DerisimBirimi = DerisimBirimi.M,
        v1: Double?, v1Birim: HacimBirimi = HacimBirimi.ML,
        c2: Double?, c2Birim: DerisimBirimi = DerisimBirimi.MM,
        v2: Double?, v2Birim: HacimBirimi = HacimBirimi.ML
    ): SeyreltmeSonucu {
        var resC1 = c1 ?: 0.0
        var resV1 = v1 ?: 0.0
        var resC2 = c2 ?: 0.0
        var resV2 = v2 ?: 0.0

        // Hesaplamalar için Molar ve Litreye dönüştür
        val c1Norm = resC1 * c1Birim.carpanMolar
        val v1Norm = resV1 * v1Birim.carpanLitre
        val c2Norm = resC2 * c2Birim.carpanMolar
        val v2Norm = resV2 * v2Birim.carpanLitre

        val hesaplananParam: String
        if (c1 == null || c1 <= 0.0) {
            // C1 = (C2 * V2) / V1
            require(resV1 > 0) { "V1 pozitif olmalıdır." }
            val c1Hesaplanan = (c2Norm * v2Norm) / v1Norm
            resC1 = c1Hesaplanan / c1Birim.carpanMolar
            hesaplananParam = "C1"
        } else if (v1 == null || v1 <= 0.0) {
            // V1 = (C2 * V2) / C1
            require(c1Norm > 0) { "C1 pozitif olmalıdır." }
            val v1Hesaplanan = (c2Norm * v2Norm) / c1Norm
            resV1 = v1Hesaplanan / v1Birim.carpanLitre
            hesaplananParam = "V1"
        } else if (c2 == null || c2 <= 0.0) {
            // C2 = (C1 * V1) / V2
            require(resV2 > 0) { "V2 pozitif olmalıdır." }
            val c2Hesaplanan = (c1Norm * v1Norm) / v2Norm
            resC2 = c2Hesaplanan / c2Birim.carpanMolar
            hesaplananParam = "C2"
        } else if (v2 == null || v2 <= 0.0) {
            // V2 = (C1 * V1) / C2
            require(c2Norm > 0) { "C2 pozitif olmalıdır." }
            val v2Hesaplanan = (c1Norm * v1Norm) / c2Norm
            resV2 = v2Hesaplanan / v2Birim.carpanLitre
            hesaplananParam = "V2"
        } else {
            hesaplananParam = "V1"
        }

        // Çözen hacmi hesapla: V_tamamla = V2 - V1 (V2 biriminde)
        val v1InV2Units = (resV1 * v1Birim.carpanLitre) / v2Birim.carpanLitre
        val cozenHacim = (resV2 - v1InV2Units).coerceAtLeast(0.0)

        val aciklama = if (hesaplananParam == "C1") {
            "${resC1.formatOndalik(2)} ${c1Birim.simge} konsantrasyonunda stok çözelti kullanılmalıdır. (${resV1.formatOndalik(2)} ${v1Birim.simge} stok + ${cozenHacim.formatOndalik(2)} ${v2Birim.simge} çözücü -> ${resC2.formatOndalik(2)} ${c2Birim.simge}, toplam ${resV2.formatOndalik(2)} ${v2Birim.simge})"
        } else {
            "${resC1.formatOndalik(2)} ${c1Birim.simge} stoktan alınıp, " +
                    "${cozenHacim.formatOndalik(2)} ${v2Birim.simge} çözücü ile tamamlanarak " +
                    "toplam ${resV2.formatOndalik(2)} ${v2Birim.simge} hacminde " +
                    "${resC2.formatOndalik(2)} ${c2Birim.simge} çözelti elde edilir."
        }

        return SeyreltmeSonucu(
            c1 = resC1, c1Birim = c1Birim,
            v1 = resV1, v1Birim = v1Birim,
            c2 = resC2, c2Birim = c2Birim,
            v2 = resV2, v2Birim = v2Birim,
            cozenHacim = cozenHacim,
            cozenHacimBirim = v2Birim,
            aciklamaMetni = aciklama,
            hesaplananParametre = hesaplananParam
        )
    }

    // ── 2. MASTERMIX HESABI ──────────────────────────────────────────────────

    data class MasterMixBilesen(
        val id: String = UUID.randomUUID().toString(),
        val ad: String,
        val birimHacimUl: Double // 1 reaksiyon için gereken µL hacmi
    )

    data class MasterMixSonuc(
        val reaksiyonSayisi: Int,
        val overageYuzde: Double,
        val efektifReaksiyon: Double,
        val tekReaksiyonHacmiUl: Double,
        val bilesenHacimleri: List<Pair<String, Double>>, // (Bileşen Adı, Toplam µL)
        val suHacmiUl: Double, // 1 rxn su
        val toplamSuHacmiUl: Double, // Toplam batch su
        val toplamBatchHacmiUl: Double
    )

    fun hesaplaMasterMix(
        reaksiyonSayisi: Int,
        overageYuzde: Double = 10.0,
        hedefTekReaksiyonHacmiUl: Double,
        bilesenler: List<MasterMixBilesen>
    ): MasterMixSonuc {
        val n = reaksiyonSayisi.coerceAtLeast(1)
        val carpan = 1.0 + (overageYuzde / 100.0)
        val nEff = n * carpan

        val bilesenlerToplamiUl = bilesenler.sumOf { it.birimHacimUl }
        val tekRxnSuUl = (hedefTekReaksiyonHacmiUl - bilesenlerToplamiUl).coerceAtLeast(0.0)
        val toplamSuUl = tekRxnSuUl * nEff

        val bilesenToplamlari = bilesenler.map { b ->
            b.ad to (b.birimHacimUl * nEff)
        }

        val toplamBatch = hedefTekReaksiyonHacmiUl * nEff

        return MasterMixSonuc(
            reaksiyonSayisi = n,
            overageYuzde = overageYuzde,
            efektifReaksiyon = nEff,
            tekReaksiyonHacmiUl = hedefTekReaksiyonHacmiUl,
            bilesenHacimleri = bilesenToplamlari,
            suHacmiUl = tekRxnSuUl,
            toplamSuHacmiUl = toplamSuUl,
            toplamBatchHacmiUl = toplamBatch
        )
    }

    // ── 3. MOLARİTE / KÜTLE HESABI ──────────────────────────────────────────

    /**
     * m (gram) = M (mol/L) * V (Litre) * MW (g/mol)
     */
    fun hesaplaKutle(molariteM: Double, hacimMl: Double, molekulAgirligi: Double): Double {
        val hacimLitre = hacimMl / 1000.0
        return molariteM * hacimLitre * molekulAgirligi
    }

    fun Double.formatOndalik(basamak: Int): String {
        return if (this % 1.0 == 0.0) {
            this.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.${basamak}f", this)
        }
    }
}
