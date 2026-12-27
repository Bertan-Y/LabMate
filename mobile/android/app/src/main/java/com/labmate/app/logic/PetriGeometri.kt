package com.labmate.app.logic

import com.labmate.app.data.PetriDish
import com.labmate.app.data.PetriIncubationStatus
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Petri düzeneği saf geometri ve yerleşim hesaplamaları.
 *
 * Sorumluluklar:
 * - Standart 90 mm petri kabına göre (yarıçap: 45 mm) disk ve kuyucukların
 *   mm cinsinden çakışmasız yerleşim koordinatlarının hesaplanması.
 * - İnkübasyon durumu ve geçen süreye göre büyüme/koloni olgunluk seviyesi (0.0..1.0).
 * - mm -> piksel dönüşümleri.
 *
 * Android bağımlılığı içermez, JVM testleri ile doğrudan doğrulanır.
 */
object PetriGeometri {

    /** Standart petri çapı (mm). */
    const val PETRI_CAP_MM = 90f

    /** Standart petri yarıçapı (mm). */
    const val PETRI_YARICAP_MM = 45f

    /** Agar kenarından güvenlik payı (mm). */
    const val KENAR_GUVENLIK_PAYI_MM = 3.5f

    /** Standart antibiyotik disk çapı (mm). */
    const val STANDART_DISK_CAP_MM = 6.0f

    /**
     * Konumlandırılmış bir petri elemanı (disk veya kuyucuk).
     * @param id Elemanın benzersiz ID'si
     * @param kod Görüntülenecek kod (D1, K1, AMP vb.)
     * @param capMm Elemanın kendi fiziksel çapı (mm)
     * @param zonMm Ölçülen veya girilen inhibisyon zonu çapı (mm, varsa)
     * @param isKuyucuk true ise agar kuyucuğu, false ise antibiyotik diski
     * @param xMm Petri merkezine göre X koordinatı (mm, sağ pozitif)
     * @param yMm Petri merkezine göre Y koordinatı (mm, aşağı pozitif)
     */
    data class YerlesimElemani(
        val id: String,
        val kod: String,
        val capMm: Float,
        val zonMm: Float?,
        val isKuyucuk: Boolean,
        val xMm: Float,
        val yMm: Float
    )

    /**
     * mm değerini verilen agar yarıçapı pikseline göre ölçekler.
     */
    fun mmToPx(mm: Float, agarYaricapPx: Float): Float {
        if (agarYaricapPx <= 0f) return 0f
        return (mm / PETRI_YARICAP_MM) * agarYaricapPx
    }

    /**
     * Petri üzerindeki tüm disk ve kuyucuklar için tek, dengeli ve CLSI/EUCAST standartlarına
     * uygun çakışmasız yerleşim koordinatları (mm) hesaplar.
     */
    fun yerlesimHesapla(
        kuyucuklar: List<Pair<String, Pair<String, Pair<Double, Double?>>>>, // id -> (kod -> (capMm, zonMm))
        diskler: List<Pair<String, Pair<String, Pair<Double, Double?>>>>     // id -> (kod -> (capMm, zonMm))
    ): List<YerlesimElemani> {
        val toplamEleman = mutableListOf<Triple<String, String, Triple<Double, Double?, Boolean>>>()

        kuyucuklar.forEach { (id, veri) ->
            toplamEleman.add(Triple(id, veri.first, Triple(veri.second.first, veri.second.second, true)))
        }
        diskler.forEach { (id, veri) ->
            toplamEleman.add(Triple(id, veri.first, Triple(veri.second.first, veri.second.second, false)))
        }

        val adet = toplamEleman.size
        if (adet == 0) return emptyList()

        val sonuclar = mutableListOf<YerlesimElemani>()

        when {
            // 1 eleman: Doğrudan merkez
            adet == 1 -> {
                val (id, kod, extra) = toplamEleman[0]
                sonuclar.add(
                    YerlesimElemani(
                        id = id,
                        kod = kod,
                        capMm = extra.first.toFloat(),
                        zonMm = extra.second?.toFloat(),
                        isKuyucuk = extra.third,
                        xMm = 0f,
                        yMm = 0f
                    )
                )
            }

            // 2 ila 6 eleman: 25 mm yarıçaplı tek halka (90 mm petri için standart yerleşim)
            adet <= 6 -> {
                val halkaYaricap = 24.5f
                for (i in 0 until adet) {
                    val aci = -PI / 2.0 + (2.0 * PI * i / adet)
                    val x = (cos(aci) * halkaYaricap).toFloat()
                    val y = (sin(aci) * halkaYaricap).toFloat()
                    val (id, kod, extra) = toplamEleman[i]
                    sonuclar.add(
                        YerlesimElemani(
                            id = id,
                            kod = kod,
                            capMm = extra.first.toFloat(),
                            zonMm = extra.second?.toFloat(),
                            isKuyucuk = extra.third,
                            xMm = x,
                            yMm = y
                        )
                    )
                }
            }

            // 7 ila 12 eleman: Dış halka (28 mm) + iç halka/merkez (11 mm)
            else -> {
                val icHalkaAdet = when {
                    adet <= 8 -> 1
                    adet <= 10 -> 2
                    else -> 3
                }
                val disHalkaAdet = adet - icHalkaAdet
                val disYaricap = 28.5f
                val icYaricap = if (icHalkaAdet == 1) 0f else 11.5f

                // Dış halka elemanları
                for (i in 0 until disHalkaAdet) {
                    val aci = -PI / 2.0 + (2.0 * PI * i / disHalkaAdet)
                    val x = (cos(aci) * disYaricap).toFloat()
                    val y = (sin(aci) * disYaricap).toFloat()
                    val (id, kod, extra) = toplamEleman[i]
                    sonuclar.add(
                        YerlesimElemani(
                            id = id,
                            kod = kod,
                            capMm = extra.first.toFloat(),
                            zonMm = extra.second?.toFloat(),
                            isKuyucuk = extra.third,
                            xMm = x,
                            yMm = y
                        )
                    )
                }

                // İç halka elemanları
                for (i in 0 until icHalkaAdet) {
                    val (x, y) = if (icHalkaAdet == 1) {
                        0f to 0f
                    } else {
                        val aci = -PI / 2.0 + (2.0 * PI * i / icHalkaAdet)
                        (cos(aci) * icYaricap).toFloat() to (sin(aci) * icYaricap).toFloat()
                    }
                    val (id, kod, extra) = toplamEleman[disHalkaAdet + i]
                    sonuclar.add(
                        YerlesimElemani(
                            id = id,
                            kod = kod,
                            capMm = extra.first.toFloat(),
                            zonMm = extra.second?.toFloat(),
                            isKuyucuk = extra.third,
                            xMm = x,
                            yMm = y
                        )
                    )
                }
            }
        }

        return sonuclar
    }

    /**
     * Petrinin durumuna ve geçen süreye göre görsel büyüme / koloni olgunluk seviyesini (0.0..1.0) hesaplar.
     * - PREPARED: 0.0 (yalnızca çok soluk ekim izi)
     * - INCUBATING: Geçen sürenin hedef süreye oranına göre 0.10f ile 1.0f arasında dinamik
     * - COMPLETED / SUBCULTURED / CRYO_ARCHIVED: 1.0f (tam üreme)
     * - CONTAMINATED: 1.0f (artı kontaminasyon küf/maya odakları)
     * - PAUSED: Duraklatılan ana kadarki birikmiş ilerleme
     */
    fun buyumeSeviyesi(petri: PetriDish, nowMillis: Long = System.currentTimeMillis()): Float {
        return when (petri.status) {
            PetriIncubationStatus.PREPARED -> 0.0f
            PetriIncubationStatus.COMPLETED,
            PetriIncubationStatus.SUBCULTURED,
            PetriIncubationStatus.CRYO_ARCHIVED,
            PetriIncubationStatus.CONTAMINATED -> 1.0f
            PetriIncubationStatus.INCUBATING -> {
                val start = petri.incubationStartMillis ?: return 0.1f
                val elapsed = (nowMillis - start).coerceAtLeast(0L) + petri.pausedElapsedMillis.coerceAtLeast(0L)
                val targetMillis = (petri.targetDurationHours.coerceAtLeast(1)) * 3_600_000L
                val oran = (elapsed.toDouble() / targetMillis.toDouble()).toFloat()
                // Minimum 0.1f (ekim yapıldı, hafif canlanma), maksimum 1.0f
                oran.coerceIn(0.10f, 1.0f)
            }
            PetriIncubationStatus.PAUSED -> {
                val elapsed = petri.pausedElapsedMillis.coerceAtLeast(0L)
                val targetMillis = (petri.targetDurationHours.coerceAtLeast(1)) * 3_600_000L
                val oran = (elapsed.toDouble() / targetMillis.toDouble()).toFloat()
                oran.coerceIn(0.05f, 1.0f)
            }
            else -> 0.5f
        }
    }
}
