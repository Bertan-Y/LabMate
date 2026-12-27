package com.labmate.app.logic.gesture

enum class ElHareketi {
    YOK,
    SAG,      // Sonraki adım / Sonraki sekme
    SOL,      // Önceki adım / Geri sar
    YUKARI,   // Onayla / Sayacı başlat / Evet
    ASAGI,    // Reddet / İptal / Hayır
    SABIT_EL  // Sayacı duraklat veya devam ettir
}

class HareketSiniflandirici(
    val genislik: Int = 40,
    val yukseklik: Int = 30,
    val swipeEsigi: Float = 0.32f,
    val cooldownMs: Long = 1500L,
    val lumaEsigi: Int = 36,
    val minDegisimOrani: Float = 0.08f,
    val maxDegisimOrani: Float = 0.55f,
    val minKareSayisi: Int = 4
) {
    private var oncekiKare: ByteArray? = null
    private var sonTetiklenmeZamani: Long = 0L

    // Son karelerdeki ağırlık merkezleri (x, y) normalize [0..1]
    private val centroidGecmisi = ArrayDeque<Pair<Float, Float>>()
    private val maxGecmisKareSayisi = maxOf(6, minKareSayisi + 2)
    private var sabitElKareSayisi = 0

    fun sifirla() {
        oncekiKare = null
        centroidGecmisi.clear()
        sabitElKareSayisi = 0
    }

    /**
     * @param simdikiKare 40x30 boyutunda 8-bit grayscale (0..255) piksel dizisi
     * @param simdiMs geçerli zaman damgası (System.currentTimeMillis())
     * @return algılanan hareket veya YOK
     */
    fun kareIsle(simdikiKare: ByteArray, simdiMs: Long = System.currentTimeMillis()): ElHareketi {
        val onceki = oncekiKare
        oncekiKare = simdikiKare.copyOf()

        if (onceki == null || onceki.size != simdikiKare.size) {
            return ElHareketi.YOK
        }

        // Cooldown kontrolü
        if (simdiMs - sonTetiklenmeZamani < cooldownMs) {
            return ElHareketi.YOK
        }

        var toplamAgirlik = 0f
        var agirlikliX = 0f
        var agirlikliY = 0f
        var degisenPikselSayisi = 0

        for (y in 0 until yukseklik) {
            for (x in 0 until genislik) {
                val idx = y * genislik + x
                val p1 = simdikiKare[idx].toInt() and 0xFF
                val p0 = onceki[idx].toInt() and 0xFF
                val fark = Math.abs(p1 - p0)

                if (fark > lumaEsigi) {
                    degisenPikselSayisi++
                    val w = fark.toFloat()
                    toplamAgirlik += w
                    agirlikliX += (x.toFloat() / genislik) * w
                    agirlikliY += (y.toFloat() / yukseklik) * w
                }
            }
        }

        val toplamPiksel = genislik * yukseklik
        val degisimOrani = degisenPikselSayisi.toFloat() / toplamPiksel

        // Global kamera sallanması / ışık sıçraması reddi
        if (degisimOrani > maxDegisimOrani) {
            centroidGecmisi.clear()
            sabitElKareSayisi = 0
            return ElHareketi.YOK
        }

        // Küçük gürültüleri filtrele
        if (degisimOrani < minDegisimOrani || toplamAgirlik <= 0f) {
            if (centroidGecmisi.isNotEmpty()) {
                centroidGecmisi.removeFirst()
            }
            sabitElKareSayisi = 0
            return ElHareketi.YOK
        }

        val cx = agirlikliX / toplamAgirlik
        val cy = agirlikliY / toplamAgirlik

        centroidGecmisi.addLast(Pair(cx, cy))
        if (centroidGecmisi.size > maxGecmisKareSayisi) {
            centroidGecmisi.removeFirst()
        }

        if (centroidGecmisi.size < minKareSayisi) {
            return ElHareketi.YOK
        }

        val ilk = centroidGecmisi.first()
        val son = centroidGecmisi.last()

        val deltaX = son.first - ilk.first
        val deltaY = son.second - ilk.second

        val absX = Math.abs(deltaX)
        val absY = Math.abs(deltaY)

        // Sabit el kontrolü (hareket var ama ağırlık merkezi neredeyse hiç kaymıyor)
        if (absX < 0.08f && absY < 0.08f && degisimOrani > 0.12f) {
            sabitElKareSayisi++
            if (sabitElKareSayisi >= 6) { // ~6-8 kare sabit tutuldu
                sonTetiklenmeZamani = simdiMs
                sabitElKareSayisi = 0
                centroidGecmisi.clear()
                return ElHareketi.SABIT_EL
            }
            return ElHareketi.YOK
        } else {
            sabitElKareSayisi = 0
        }

        // Swipe (Kaydırma) Algılama: baskın eksen oranı + monotonik yörünge zorunlu
        var algilanan = ElHareketi.YOK

        if (absX > absY * 1.5f && absX >= swipeEsigi) {
            val xYorunge = centroidGecmisi.map { it.first }
            if (monotonikMi(xYorunge, pozitifYon = deltaX > 0f)) {
                algilanan = if (deltaX > 0f) ElHareketi.SAG else ElHareketi.SOL
            }
        } else if (absY > absX * 1.5f && absY >= swipeEsigi) {
            val yYorunge = centroidGecmisi.map { it.second }
            if (monotonikMi(yYorunge, pozitifYon = deltaY > 0f)) {
                algilanan = if (deltaY < 0f) ElHareketi.YUKARI else ElHareketi.ASAGI
            }
        }

        if (algilanan != ElHareketi.YOK) {
            sonTetiklenmeZamani = simdiMs
            centroidGecmisi.clear()
        }

        return algilanan
    }

    private fun monotonikMi(degerler: List<Float>, pozitifYon: Boolean, tolerans: Float = 0.01f): Boolean {
        if (degerler.size < 2) return false
        var ilerleyenAdim = 0
        for (i in 0 until degerler.size - 1) {
            val adim = degerler[i + 1] - degerler[i]
            if (pozitifYon) {
                if (adim < -tolerans) return false
                if (adim > tolerans) ilerleyenAdim++
            } else {
                if (adim > tolerans) return false
                if (adim < -tolerans) ilerleyenAdim++
            }
        }
        return ilerleyenAdim >= 2
    }
}
