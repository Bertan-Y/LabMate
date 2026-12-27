package com.labmate.app.ui.screens

import com.labmate.app.data.ProcedureStep
import org.junit.Assert.assertEquals
import org.junit.Test

class ProcedureSureTest {

    @Test
    fun `saat dakika saniye tek toplamda birlesir`() {
        assertEquals(5415, SureBirlestir(1, 30, 15))
        assertEquals(3600, SureBirlestir(1, 0, 0))
        assertEquals(300, SureBirlestir(0, 5, 0))
        assertEquals(45, SureBirlestir(0, 0, 45))
        assertEquals(0, SureBirlestir(0, 0, 0))
    }

    @Test
    fun `eski dakika saniye davranisi korunur`() {
        assertEquals(1 * 60 + 30, SureBirlestir(0, 1, 30))
        assertEquals(59, SureBirlestir(0, 0, 59))
        assertEquals(59 * 60 + 59, SureBirlestir(0, 59, 59))
    }

    @Test
    fun `bir alan degistirince digerleri aynen kalir`() {
        val baslangic = SureBirlestir(1, 20, 30)

        assertEquals(SureBirlestir(2, 20, 30), SureBirlestir(2, baslangic / 60 % 60, baslangic % 60))
        assertEquals(SureBirlestir(1, 25, 30), SureBirlestir(baslangic / 3600, 25, baslangic % 60))
        assertEquals(SureBirlestir(1, 20, 45), SureBirlestir(baslangic / 3600, baslangic / 60 % 60, 45))
    }

    @Test
    fun `buyuk surelerde tasma olmadan toplanir`() {
        assertEquals(10 * 3600, SureBirlestir(10, 0, 0))
        assertEquals(99 * 3600 + 59 * 60 + 59, SureBirlestir(99, 59, 59))
    }

    @Test
    fun `adim tipi etiketleri olcum adimini kapsar`() {
        assertEquals("Eylem", adimTipEtiketi("ACTION"))
        assertEquals("Bekleme", adimTipEtiketi("WAIT"))
        assertEquals("Ölçüm", adimTipEtiketi("MEASUREMENT"))
        assertEquals("Madde Ekleme", adimTipEtiketi("ADD_SUBSTANCE"))
    }

    @Test
    fun `olcum adimi metni aciklama ve opsiyonel degeri birlestirir`() {
        assertEquals(
            "Sıcaklık ölç → 25.4 °C",
            olcumAdimiMetni(
                ProcedureStep(type = "MEASUREMENT", description = "Sıcaklık ölç", measuredValue = "25.4", unit = "°C")
            )
        )
        assertEquals(
            "Renk gözlemi",
            olcumAdimiMetni(ProcedureStep(type = "MEASUREMENT", description = "Renk gözlemi"))
        )
        assertEquals(
            "7.2 pH",
            olcumAdimiMetni(
                ProcedureStep(type = "MEASUREMENT", description = "   ", measuredValue = "7.2", unit = "pH")
            )
        )
        assertEquals(
            "pH → 7.2",
            olcumAdimiMetni(
                ProcedureStep(type = "MEASUREMENT", description = "pH", measuredValue = "7.2", unit = null)
            )
        )
    }
}
