package com.labmate.app.ui.screens

import com.labmate.app.data.Ingredient
import com.labmate.app.data.Procedure
import com.labmate.app.data.ProcedureStep
import com.labmate.app.data.Project
import com.labmate.app.data.TimerStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ProcedureKaydetPlaniTest {

    private fun tabanProcedure() = Procedure(
        id = "proc-1",
        ad = "Eski Ad",
        malzemeler = java.util.concurrent.CopyOnWriteArrayList(listOf(Ingredient("Eski", "1", "adet"))),
        beklemeler = java.util.concurrent.CopyOnWriteArrayList(listOf(TimerStep(label = "Eski Bekleme", durationSeconds = 10))),
        adimlar = "Eski adım",
        experimentId = "exp-1"
    )

    private fun yerelMalzemeler() = listOf(
        Ingredient("Metanol", "50", "mL", "inv-1"),
        Ingredient("Flask", "1", "adet")
    )

    private fun yerelBeklemeler() = listOf(
        TimerStep(label = "İnkübasyon", durationSeconds = 600)
    )

    private fun yerelAdimlar() = listOf(
        ProcedureStep(type = "ACTION", action = "Malzemeleri tart"),
        ProcedureStep(type = "WAIT", description = "İnkübasyon", durationSeconds = 610),
        ProcedureStep(type = "MEASUREMENT", description = "Sıcaklık ölç", measuredValue = "25.4", unit = "°C"),
        ProcedureStep(type = "ADD_SUBSTANCE", substanceName = "Metanol", amount = "50", substanceType = null)
    )

    @Test
    fun `kaydet plani yerel malzeme ve bekleme listelerini procedure a yazar`() {
        val plan = procedureKaydetPlani(
            mevcut = tabanProcedure(),
            ad = "Yeni Ad",
            malzemeler = yerelMalzemeler(),
            beklemeler = yerelBeklemeler(),
            adimAdimlari = yerelAdimlar()
        )

        assertEquals(2, plan.malzemeler.size)
        assertEquals("Metanol", plan.malzemeler[0].isim)
        assertEquals("50", plan.malzemeler[0].miktar)
        assertEquals("mL", plan.malzemeler[0].birim)
        assertEquals("inv-1", plan.malzemeler[0].inventoryId)
        assertEquals("Flask", plan.malzemeler[1].isim)

        assertEquals(1, plan.beklemeler.size)
        assertEquals("İnkübasyon", plan.beklemeler[0].label)
        assertEquals(600, plan.beklemeler[0].durationSeconds)
    }

    @Test
    fun `kaydet plani ad ve adimlar metnini yerel editorden alir`() {
        val plan = procedureKaydetPlani(
            mevcut = tabanProcedure(),
            ad = "Yeni Ad",
            malzemeler = yerelMalzemeler(),
            beklemeler = yerelBeklemeler(),
            adimAdimlari = yerelAdimlar()
        )

        assertEquals("Yeni Ad", plan.ad)
        assertEquals(adimAdimlariniMetneDus(yerelAdimlar()), plan.adimlar)
        assertEquals(4, plan.protocolSteps.size)
    }

    @Test
    fun `kaydet plani kimlik alanlarini degistirmez`() {
        val mevcut = tabanProcedure()

        val plan = procedureKaydetPlani(
            mevcut = mevcut,
            ad = "Yeni Ad",
            malzemeler = yerelMalzemeler(),
            beklemeler = yerelBeklemeler(),
            adimAdimlari = yerelAdimlar()
        )

        assertEquals(mevcut.id, plan.id)
        assertEquals(mevcut.experimentId, plan.experimentId)
        assertNotSame(mevcut, plan)
    }

    @Test
    fun `kaydet plani yerel listelerden bagimsiz kopya uretir`() {
        val yerelMalzemeler = yerelMalzemeler().toMutableList()
        val yerelAdimlar = yerelAdimlar().toMutableList()

        val plan = procedureKaydetPlani(
            mevcut = tabanProcedure(),
            ad = "Yeni Ad",
            malzemeler = yerelMalzemeler,
            beklemeler = yerelBeklemeler(),
            adimAdimlari = yerelAdimlar
        )

        assertNotSame(yerelMalzemeler, plan.malzemeler)
        assertNotSame(yerelAdimlar, plan.protocolSteps)

        yerelMalzemeler.add(Ingredient("Sonradan Eklenen", "1", "adet"))
        yerelAdimlar.add(ProcedureStep(type = "ACTION", action = "Sonradan eklenen adım"))

        assertEquals(2, plan.malzemeler.size)
        assertEquals(4, plan.protocolSteps.size)
    }

    @Test
    fun `adim adimlari metne dusurulur ve metin adimlara geri donebilir`() {
        val metin = adimAdimlariniMetneDus(yerelAdimlar())
        val satirlar = metin.split("\n")

        assertEquals(4, satirlar.size)
        assertEquals("Malzemeleri tart", satirlar[0])
        assertEquals("Bekleme: 10 dk 10 sn - İnkübasyon", satirlar[1])
        assertEquals("Ölçüm: Sıcaklık ölç → 25.4 °C", satirlar[2])
        assertEquals("Madde Ekleme: Metanol - 50 ()", satirlar[3])

        val geriDonen = satirlar.filter { it.isNotBlank() }.map { ProcedureStep(type = "ACTION", action = it) }
        assertEquals(4, geriDonen.size)
        assertEquals("Malzemeleri tart", geriDonen[0].action)
    }

    @Test
    fun `bos adim listesinde metin de bos olur`() {
        assertEquals("", adimAdimlariniMetneDus(emptyList()))
    }

    @Test
    fun `ilerleme kaydi izleme modunda kayitli malzeme ve bekleme listelerini korur`() {
        val mevcut = tabanProcedure()
        val yeniAdimlar = listOf(ProcedureStep(type = "ACTION", action = "Adım 1", completedAt = "12:00:00"))

        val sonuc = procedureIlerlemeKaydi(mevcut = mevcut, adimAdimlari = yeniAdimlar)

        assertEquals(1, sonuc.protocolSteps.size)
        assertEquals("12:00:00", sonuc.protocolSteps[0].completedAt)
        assertSame(mevcut.malzemeler, sonuc.malzemeler)
        assertSame(mevcut.beklemeler, sonuc.beklemeler)
        assertEquals("Eski", sonuc.malzemeler[0].isim)
    }

    @Test
    fun `ilerleme kaydi duzenleme modunda yerel listeleri de yazar`() {
        val mevcut = tabanProcedure()
        val yeniAdimlar = listOf(ProcedureStep(type = "ACTION", action = "Adım 1", completedAt = "12:00:00"))

        val sonuc = procedureIlerlemeKaydi(
            mevcut = mevcut,
            adimAdimlari = yeniAdimlar,
            malzemeler = yerelMalzemeler(),
            beklemeler = yerelBeklemeler()
        )

        assertEquals(2, sonuc.malzemeler.size)
        assertEquals("Metanol", sonuc.malzemeler[0].isim)
        assertEquals(1, sonuc.beklemeler.size)
        assertEquals("İnkübasyon", sonuc.beklemeler[0].label)
        assertEquals(1, sonuc.protocolSteps.size)
    }

    @Test
    fun `ilerleme kaydi yalnizca malzemeyi guncelleyebilir`() {
        val mevcut = tabanProcedure()

        val sonuc = procedureIlerlemeKaydi(
            mevcut = mevcut,
            adimAdimlari = listOf(ProcedureStep(type = "ACTION", action = "Adım 1")),
            malzemeler = yerelMalzemeler()
        )

        assertEquals(2, sonuc.malzemeler.size)
        assertSame(mevcut.beklemeler, sonuc.beklemeler)
    }

    @Test
    fun `prosedur listesi guncellemesi hedef indeksteki proseduru degistirir`() {
        val birinci = Procedure(id = "p1", ad = "Birinci")
        val ikinci = Procedure(id = "p2", ad = "İkinci")
        val proje = Project(
            id = "proj-1",
            ad = "Proje",
            procedures = java.util.concurrent.CopyOnWriteArrayList(listOf(birinci, ikinci))
        )
        val guncel = Procedure(id = "p1", ad = "Değişti")

        val sonuc = prosedurListesiniGuncelle(proje, 0, guncel)

        assertEquals(2, sonuc!!.procedures.size)
        assertSame(guncel, sonuc.procedures[0])
        assertSame(ikinci, sonuc.procedures[1])
        assertNotSame(proje, sonuc)
        assertEquals("proj-1", sonuc.id)
    }

    @Test
    fun `prosedur listesi guncellemesi -1 indeksinde son proseduru hedefler`() {
        val birinci = Procedure(id = "p1", ad = "Birinci")
        val ikinci = Procedure(id = "p2", ad = "İkinci")
        val proje = Project(
            id = "proj-1",
            ad = "Proje",
            procedures = java.util.concurrent.CopyOnWriteArrayList(listOf(birinci, ikinci))
        )
        val guncel = Procedure(id = "p2", ad = "Değişti")

        val sonuc = prosedurListesiniGuncelle(proje, -1, guncel)

        assertSame(guncel, sonuc!!.procedures[1])
        assertSame(birinci, sonuc.procedures[0])
    }

    @Test
    fun `prosedur listesi guncellemesi gecersiz indekste null dondurur`() {
        val proje = Project(
            id = "proj-1",
            ad = "Proje",
            procedures = java.util.concurrent.CopyOnWriteArrayList(listOf(Procedure(id = "p1", ad = "Birinci")))
        )

        assertNull(prosedurListesiniGuncelle(proje, 5, Procedure(id = "px", ad = "X")))
        assertNull(prosedurListesiniGuncelle(proje, -2, Procedure(id = "px", ad = "X")))

        val bosProje = Project(id = "proj-2", ad = "Boş")
        assertNull(prosedurListesiniGuncelle(bosProje, -1, Procedure(id = "px", ad = "X")))
    }

    @Test
    fun `malzeme listesi indeks bazli guncelleme yalniz hedef satiri degistirir`() {
        val birinci = Ingredient("Metanol", "50", "mL", "inv-1", aciklama = "eskisi")
        val ikinci = Ingredient("Flask", "1", "adet")
        val ucuncu = Ingredient("Su", "100", "mL")
        val guncel = Ingredient("Metanol", "75", "mL", "inv-1", aciklama = "yenisi")

        val sonuc = malzemeListesiniGuncelle(listOf(birinci, ikinci, ucuncu), 0, guncel)

        assertEquals(3, sonuc.size)
        assertEquals(listOf("Metanol", "Flask", "Su"), sonuc.map { it.isim })
        assertSame(guncel, sonuc[0])
        assertSame(ikinci, sonuc[1])
        assertSame(ucuncu, sonuc[2])
        assertEquals("75", sonuc[0].miktar)
        assertEquals("yenisi", sonuc[0].aciklama)
        assertEquals("50", birinci.miktar)
        assertEquals(1, sonuc.filter { it.isim == "Metanol" }.size)
    }

    @Test
    fun `malzeme listesi ekleme sona yapar gecersiz indekste liste degismez`() {
        val mevcut = listOf(Ingredient("A", "1", "adet"))
        val yeni = Ingredient("B", "2", "adet")

        val eklenen = malzemeListesiniGuncelle(mevcut, null, yeni)
        assertEquals(listOf("A", "B"), eklenen.map { it.isim })
        assertEquals(1, mevcut.size)

        val degismeden = malzemeListesiniGuncelle(mevcut, 5, yeni)
        assertEquals(listOf("A"), degismeden.map { it.isim })
        assertNotSame(mevcut, degismeden)
    }

    @Test
    fun `kaydet plani ard arda cagrilarda onceki plani etkilemez`() {
        val mevcut = tabanProcedure()
        val ilkAdimlar = listOf(ProcedureStep(type = "ACTION", action = "İlk"))

        val ilkPlan = procedureKaydetPlani(mevcut, "Ad 1", yerelMalzemeler(), yerelBeklemeler(), ilkAdimlar)
        val ikinciPlan = procedureKaydetPlani(ilkPlan, "Ad 2", emptyList(), emptyList(), emptyList())

        assertEquals(1, ilkPlan.protocolSteps.size)
        assertEquals(2, ilkPlan.malzemeler.size)
        assertEquals(0, ikinciPlan.protocolSteps.size)
        assertEquals(0, ikinciPlan.malzemeler.size)
        assertEquals(0, ikinciPlan.beklemeler.size)
        assertEquals("Ad 2", ikinciPlan.ad)
        assertEquals(mevcut.id, ikinciPlan.id)
    }
}
