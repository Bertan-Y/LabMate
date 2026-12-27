package com.labmate.app.data

import java.time.LocalDateTime
import java.time.ZoneOffset

internal object ProjeSirala {

    data class Kayit(val proje: Project, val dosyaMtime: Long)

    private val ISO_BICIM = Regex(
        """^(\d{4})-(\d{1,2})-(\d{1,2})(?:[ T](\d{1,2}):(\d{2})(?::(\d{2}))?)?$"""
    )
    private val TR_BICIM = Regex(
        """^(\d{1,2})\.(\d{1,2})\.(\d{4})(?:[ T](\d{1,2}):(\d{2})(?::(\d{2}))?)?$"""
    )

    fun baslangicCoz(baslangic: String?): Long? {
        val metin = baslangic?.trim().orEmpty()
        if (metin.isEmpty()) return null
        ISO_BICIM.matchEntire(metin)?.let { eslesme ->
            return epoch(
                yil = sayi(eslesme, 1),
                ay = sayi(eslesme, 2),
                gun = sayi(eslesme, 3),
                saat = sayi(eslesme, 4),
                dakika = sayi(eslesme, 5),
                saniye = sayi(eslesme, 6)
            )
        }
        val tr = TR_BICIM.matchEntire(metin) ?: return null
        return epoch(
            yil = sayi(tr, 3),
            ay = sayi(tr, 2),
            gun = sayi(tr, 1),
            saat = sayi(tr, 4),
            dakika = sayi(tr, 5),
            saniye = sayi(tr, 6)
        )
    }

    fun sirala(kayitlar: List<Kayit>): List<Project> =
        kayitlar
            .sortedWith(
                compareByDescending<Kayit> { it.proje.isReadable }
                    .thenByDescending { baslangicCoz(it.proje.baslangic) ?: Long.MIN_VALUE }
                    .thenByDescending { it.dosyaMtime }
            )
            .map { it.proje }

    fun projeSirala(liste: List<Project>): List<Project> = sirala(liste.map { Kayit(it, 0L) })

    private fun sayi(eslesme: MatchResult, grup: Int): Int =
        eslesme.groupValues[grup].toIntOrNull() ?: 0

    private fun epoch(
        yil: Int,
        ay: Int,
        gun: Int,
        saat: Int,
        dakika: Int,
        saniye: Int
    ): Long? = try {
        LocalDateTime.of(yil, ay, gun, saat, dakika, saniye)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
    } catch (e: Exception) {
        null
    }
}
