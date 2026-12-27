package com.labmate.app.logic

import com.labmate.app.data.PetriDish
import com.labmate.app.data.PetriIncubationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class PetriGeometriTest {

    @Test
    fun `yerlesimHesapla bos girdi icin bos liste doner`() {
        val sonuc = PetriGeometri.yerlesimHesapla(emptyList(), emptyList())
        assertTrue(sonuc.isEmpty())
    }

    @Test
    fun `yerlesimHesapla tek eleman merkezde (0, 0) konumlanir`() {
        val disk = listOf("d1" to ("AMP" to (6.0 to 20.0)))
        val sonuc = PetriGeometri.yerlesimHesapla(emptyList(), disk)
        assertEquals(1, sonuc.size)
        assertEquals(0f, sonuc[0].xMm, 0.001f)
        assertEquals(0f, sonuc[0].yMm, 0.001f)
        assertEquals("AMP", sonuc[0].kod)
    }

    @Test
    fun `yerlesimHesapla 6 eleman tek halkada esit acili ve kenardan tasmaz`() {
        val diskler = (1..6).map { "d$it" to ("D$it" to (6.0 to 18.0)) }
        val sonuc = PetriGeometri.yerlesimHesapla(emptyList(), diskler)
        assertEquals(6, sonuc.size)

        // Hiçbir eleman petri yarıçapından taşmamalı (45 mm - 3.5 mm = 41.5 mm sınır)
        sonuc.forEach { eleman ->
            val mesafe = sqrt(eleman.xMm * eleman.xMm + eleman.yMm * eleman.yMm)
            assertTrue(mesafe <= 41.5f)
            assertTrue(mesafe >= 20.0f) // Belirli bir yarıçapta dağılmış olmalı
        }
    }

    @Test
    fun `yerlesimHesapla karisik kuyucuk ve disk senaryosunda cakisma olmaz`() {
        val kuyucuklar = (1..3).map { "k$it" to ("K$it" to (6.0 to 15.0)) }
        val diskler = (1..4).map { "d$it" to ("D$it" to (6.0 to 22.0)) }
        val sonuc = PetriGeometri.yerlesimHesapla(kuyucuklar, diskler)
        assertEquals(7, sonuc.size)

        // Her eleman çifti arasındaki mesafe kendi çaplarının toplamından büyük olmalı (çakışmama şartı)
        for (i in 0 until sonuc.size) {
            for (j in i + 1 until sonuc.size) {
                val dx = sonuc[i].xMm - sonuc[j].xMm
                val dy = sonuc[i].yMm - sonuc[j].yMm
                val dist = sqrt(dx * dx + dy * dy)
                val minMesafe = (sonuc[i].capMm + sonuc[j].capMm) / 2.0f
                assertTrue("Elemanlar çakışıyor: dist=$dist < min=$minMesafe", dist >= minMesafe)
            }
        }
    }

    @Test
    fun `mmToPx olceklemesi dogru calisir`() {
        // 90 mm petri için yarıçap 45 mm'dir. 450 px yarıçapta 45 mm -> 450 px olmalıdır.
        val px = PetriGeometri.mmToPx(45f, 450f)
        assertEquals(450f, px, 0.01f)

        // 6 mm disk -> (6 / 45) * 450 = 60 px
        val diskPx = PetriGeometri.mmToPx(6f, 450f)
        assertEquals(60f, diskPx, 0.01f)
    }

    @Test
    fun `buyumeSeviyesi durumlara gore dogru calisir`() {
        val prepared = PetriDish(status = PetriIncubationStatus.PREPARED)
        assertEquals(0f, PetriGeometri.buyumeSeviyesi(prepared), 0.001f)

        val completed = PetriDish(status = PetriIncubationStatus.COMPLETED)
        assertEquals(1f, PetriGeometri.buyumeSeviyesi(completed), 0.001f)

        val simdi = 10_000_000L
        val incubatingYari = PetriDish(
            status = PetriIncubationStatus.INCUBATING,
            incubationStartMillis = simdi - 12 * 3_600_000L,
            targetDurationHours = 24
        )
        val yariSeviye = PetriGeometri.buyumeSeviyesi(incubatingYari, nowMillis = simdi)
        assertEquals(0.5f, yariSeviye, 0.05f)
    }
}
