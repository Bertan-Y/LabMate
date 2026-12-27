package com.labmate.app.logic

import com.labmate.app.data.ExperimentSetupContainer
import com.labmate.app.data.ProcedureStep
import com.labmate.app.data.SubstanceType
import com.labmate.app.data.WellData
import com.labmate.app.data.WellEntry
import com.labmate.app.data.WellEntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 26 — Otonom yürütücü saf mantığı: adım rotası, hedef listesi, miktar parse,
 * adım → WellEntry eşlemesi ve container'a yazım (sahte container ile).
 */
class AdimYazimMantikTest {

    private fun entry(id: String = "e1", ad: String = "Etanol") = WellEntry(
        id = id, timestamp = "01.01.2026 10:00", addedBy = "TestCihaz",
        type = WellEntryType.MEASUREMENT, substanceName = ad, amount = 1.0, unit = "mL"
    )

    private fun tuberack(vararg adlar: String) = ExperimentSetupContainer(
        setupType = "TUBERACK",
        tubes = java.util.concurrent.CopyOnWriteArrayList(adlar.map { WellData(it) })
    )

    private fun bottle(siseAdi: String = "Ana Şişe") = ExperimentSetupContainer(
        setupType = "BOTTLE",
        wells = mutableMapOf(AdimYazimMantik.SISE_KIMLIK to WellData(siseAdi))
    )

    private fun microplate() = ExperimentSetupContainer(
        setupType = "MICROPLATE",
        wells = mutableMapOf("A1" to WellData("A1"))
    )

    // ── Adım rotası / seçim zorunluluğu ───────────────────────────────────────

    @Test
    fun `ekleme ve olcum adimlarinda hedef secimi zorunlu`() {
        assertTrue(AdimYazimMantik.secimZorunluMu("ADD_SUBSTANCE"))
        assertTrue(AdimYazimMantik.secimZorunluMu("MEASUREMENT"))
        assertEquals(AdimYazimMantik.AdimRolu.EKLEME, AdimYazimMantik.adimRolu("ADD_SUBSTANCE"))
        assertEquals(AdimYazimMantik.AdimRolu.OLCUM, AdimYazimMantik.adimRolu("MEASUREMENT"))
    }

    @Test
    fun `bekleme ve eylem adimlarinda hedef secimi gerekmez`() {
        assertFalse(AdimYazimMantik.secimZorunluMu("WAIT"))
        assertFalse(AdimYazimMantik.secimZorunluMu("ACTION"))
        assertEquals(AdimYazimMantik.AdimRolu.BEKLEME, AdimYazimMantik.adimRolu("WAIT"))
        assertEquals(AdimYazimMantik.AdimRolu.EYLEM, AdimYazimMantik.adimRolu("ACTION"))
    }

    @Test
    fun `bilinmeyen veya bos adim tipi eylem olarak kabul edilir`() {
        assertEquals(AdimYazimMantik.AdimRolu.EYLEM, AdimYazimMantik.adimRolu("UNKNOWN"))
        assertEquals(AdimYazimMantik.AdimRolu.EYLEM, AdimYazimMantik.adimRolu(null))
        assertFalse(AdimYazimMantik.secimZorunluMu(null))
    }

    // ── Hedef listesi ─────────────────────────────────────────────────────────

    @Test
    fun `tuberack duzenegi tüp isimleriyle hedef listesi doner`() {
        val hedefler = AdimYazimMantik.adayHedefler(tuberack("Tüp 1", "Tüp 2", "Kontrol"))
        assertEquals(listOf("Tüp 1", "Tüp 2", "Kontrol"), hedefler.map { it.etiket })
        assertEquals(listOf("Tüp 1", "Tüp 2", "Kontrol"), hedefler.map { it.kimlik })
        assertTrue(hedefler.none { it.siseMi })
    }

    @Test
    fun `tuberack hedefleri canli tüp adlariyla ezilir`() {
        val container = tuberack("Tüp 1", "Tüp 2")
        val hedefler = AdimYazimMantik.adayHedefler(container, tubeAdlari = listOf("Yeni Ad", "Tüp 2"))
        assertEquals(listOf("Yeni Ad", "Tüp 2"), hedefler.map { it.kimlik })
    }

    @Test
    fun `bottle duzenegine sise secenegi eklenir ve kimlik BOTTLE_MAIN`() {
        val hedefler = AdimYazimMantik.adayHedefler(bottle("Deney Şişesi"))
        assertEquals(1, hedefler.size)
        assertEquals("Şişe (Deney Şişesi)", hedefler[0].etiket)
        assertEquals(AdimYazimMantik.SISE_KIMLIK, hedefler[0].kimlik)
        assertTrue(hedefler[0].siseMi)
    }

    @Test
    fun `microplate duzenegi plaka kuyularini hedef listesine alir`() {
        val hedefler = AdimYazimMantik.adayHedefler(microplate())
        // Varsayılan WELL_96 ızgarası (8×12); kimlikler "A1" biçiminde.
        assertEquals(96, hedefler.size)
        assertTrue(hedefler.map { it.kimlik }.contains("A1"))
        assertTrue(hedefler.none { it.siseMi })
        assertTrue(AdimYazimMantik.adayHedefler(null).isEmpty())
    }

    @Test
    fun `plaka kuyu etiketi kullanici kuyu adini tasir`() {
        val container = ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = com.labmate.app.data.PlateType.WELL_12,
            wells = mutableMapOf("A1" to WellData("Kontrol"))
        )
        val hedefler = AdimYazimMantik.adayHedefler(container)
        assertEquals(12, hedefler.size)
        assertEquals("A1 (Kontrol)", hedefler.first { it.kimlik == "A1" }.etiket)
        assertEquals("B2", hedefler.first { it.kimlik == "B2" }.etiket)
    }

    @Test
    fun `bottle duzenegi plaka kuyu icermez`() {
        val hedefler = AdimYazimMantik.adayHedefler(bottle())
        assertTrue(hedefler.none { it.kimlik == "A1" })
        assertEquals(1, hedefler.size)
    }

    @Test
    fun `tuberack duzenegi plaka kuyu icermez`() {
        val hedefler = AdimYazimMantik.adayHedefler(tuberack("Tüp 1", "Tüp 2"))
        assertTrue(hedefler.none { it.kimlik == "A1" })
        assertEquals(2, hedefler.size)
    }

    @Test
    fun `olcum ve ekleme adimi rolleri ayristirilir`() {
        assertTrue(AdimYazimMantik.olcumAdimiMi("MEASUREMENT"))
        assertFalse(AdimYazimMantik.olcumAdimiMi("ADD_SUBSTANCE"))
        assertTrue(AdimYazimMantik.eklemeAdimiMi("ADD_SUBSTANCE"))
        assertFalse(AdimYazimMantik.eklemeAdimiMi("MEASUREMENT"))
        assertFalse(AdimYazimMantik.olcumAdimiMi(null))
        assertFalse(AdimYazimMantik.eklemeAdimiMi("WAIT"))
    }

    @Test
    fun `bos ve tekrarli tüp isimleri ayiklanir`() {
        val hedefler = AdimYazimMantik.adayHedefler(tuberack("", "  ", "Tüp 1", "Tüp 1"))
        assertEquals(listOf("Tüp 1"), hedefler.map { it.kimlik })
    }

    // ── Miktar parse kuralları ────────────────────────────────────────────────

    @Test
    fun `virgul ondalik noktaya cevrilerek parse edilir`() {
        assertEquals(1.5, AdimYazimMantik.miktarParse("1,5"), 0.0)
        assertEquals(-3.25, AdimYazimMantik.miktarParse(" -3,25 "), 0.0)
        assertEquals(2.5, AdimYazimMantik.miktarParse("2.5"), 0.0)
    }

    @Test
    fun `sayi birim metninden sayi ayiklanir`() {
        assertEquals(5.0, AdimYazimMantik.miktarParse("5 mL"), 0.0)
        assertEquals(10.0, AdimYazimMantik.miktarParse("10 µL"), 0.0)
        assertEquals(0.25, AdimYazimMantik.miktarParse("0,25 g"), 0.0)
    }

    @Test
    fun `gecersiz veya bos metin sifira duser koruma`() {
        assertEquals(0.0, AdimYazimMantik.miktarParse(""), 0.0)
        assertEquals(0.0, AdimYazimMantik.miktarParse("   "), 0.0)
        assertEquals(0.0, AdimYazimMantik.miktarParse(null), 0.0)
        assertEquals(0.0, AdimYazimMantik.miktarParse("abc"), 0.0)
    }

    @Test
    fun `nan ve infinity degerleri sifira duser`() {
        assertEquals(0.0, AdimYazimMantik.miktarParse("NaN"), 0.0)
        assertEquals(0.0, AdimYazimMantik.miktarParse("Infinity"), 0.0)
        assertEquals(0.0, AdimYazimMantik.miktarParse("1e999"), 0.0)
    }

    // ── Ölçüm değeri doğrulaması + Tamamla kararı ─────────────────────────────

    @Test
    fun `olcum degeri yalnizca gecerli sayida kabul edilir`() {
        assertTrue(AdimYazimMantik.olcumDegerGecerliMi("25"))
        assertTrue(AdimYazimMantik.olcumDegerGecerliMi("3,5"))
        assertTrue(AdimYazimMantik.olcumDegerGecerliMi("-2"))
        assertFalse(AdimYazimMantik.olcumDegerGecerliMi(""))
        assertFalse(AdimYazimMantik.olcumDegerGecerliMi(null))
        assertFalse(AdimYazimMantik.olcumDegerGecerliMi("25 mL"))
        assertFalse(AdimYazimMantik.olcumDegerGecerliMi("abc"))
    }

    @Test
    fun `ekleme adiminda tamamla icin hedef zorunlu`() {
        assertFalse(AdimYazimMantik.tamamlaAktifMi("ADD_SUBSTANCE", hedefSeciliMi = false, olcumDegerMetni = null))
        assertTrue(AdimYazimMantik.tamamlaAktifMi("ADD_SUBSTANCE", hedefSeciliMi = true, olcumDegerMetni = null))
    }

    @Test
    fun `olcum adiminda tamamla icin hedef ve gecerli deger zorunlu`() {
        assertFalse(AdimYazimMantik.tamamlaAktifMi("MEASUREMENT", false, "25"))
        assertFalse(AdimYazimMantik.tamamlaAktifMi("MEASUREMENT", true, ""))
        assertFalse(AdimYazimMantik.tamamlaAktifMi("MEASUREMENT", true, "abc"))
        assertTrue(AdimYazimMantik.tamamlaAktifMi("MEASUREMENT", true, "25"))
        assertTrue(AdimYazimMantik.tamamlaAktifMi("MEASUREMENT", true, "3,5"))
    }

    @Test
    fun `bekleme ve eylem adimlarinda tamamla hedefsiz aktiftir`() {
        assertTrue(AdimYazimMantik.tamamlaAktifMi("WAIT", false, null))
        assertTrue(AdimYazimMantik.tamamlaAktifMi("ACTION", false, null))
        assertTrue(AdimYazimMantik.tamamlaAktifMi(null, false, null))
    }

    // ── Adım birimi ───────────────────────────────────────────────────────────

    @Test
    fun `adim unit alani once gelir`() {
        val step = ProcedureStep(type = "ADD_SUBSTANCE", substanceName = "Etanol", amount = "5 mL", unit = "µL")
        assertEquals("µL", AdimYazimMantik.adimBirimi(step))
    }

    @Test
    fun `unit yoksa miktar metninden birim ayrstirilir`() {
        assertEquals("mL", AdimYazimMantik.adimBirimi(ProcedureStep(type = "ADD_SUBSTANCE", amount = "5 mL")))
        assertEquals("g", AdimYazimMantik.adimBirimi(ProcedureStep(type = "ADD_SUBSTANCE", amount = "0,25 g")))
        assertEquals("", AdimYazimMantik.adimBirimi(ProcedureStep(type = "ADD_SUBSTANCE", amount = "10")))
        assertEquals("", AdimYazimMantik.adimBirimi(ProcedureStep(type = "ADD_SUBSTANCE", amount = null)))
    }

    // ── Adım → WellEntry eşlemesi ─────────────────────────────────────────────

    @Test
    fun `ekleme adimi entry alanlarini adimdan esler`() {
        val step = ProcedureStep(
            type = "ADD_SUBSTANCE",
            substanceName = "Etanol",
            amount = "1,5 mL",
            substanceType = SubstanceType.LIQUID,
            description = "Dikkatlice ekle"
        )
        val plan = AdimYazimMantik.adimEntryUret(step, hedefKimlik = "Tüp 2")
        assertNotNull(plan)
        assertEquals("Tüp 2", plan!!.hedefKimlik)
        assertEquals("Etanol", plan.entry.substanceName)
        assertEquals(1.5, plan.entry.amount, 0.0)
        assertEquals("mL", plan.entry.unit)
        assertEquals(SubstanceType.LIQUID, plan.entry.substanceType)
        assertEquals(WellEntryType.MEASUREMENT, plan.entry.type)
    }

    @Test
    fun `ekleme adiminda negatif miktar sifira kirpilir`() {
        val plan = AdimYazimMantik.adimEntryUret(
            ProcedureStep(type = "ADD_SUBSTANCE", substanceName = "Asit", amount = "-4"),
            hedefKimlik = "Tüp 1"
        )
        assertEquals(0.0, plan!!.entry.amount, 0.0)
    }

    @Test
    fun `eklemede madde adi yoksa aciklama kullanilir ikisi de yoksa null`() {
        val aciklamali = AdimYazimMantik.adimEntryUret(
            ProcedureStep(type = "ADD_SUBSTANCE", description = "Tampon ekle", amount = "2"),
            hedefKimlik = "Tüp 1"
        )
        assertEquals("Tampon ekle", aciklamali!!.entry.substanceName)

        val icsiz = AdimYazimMantik.adimEntryUret(
            ProcedureStep(type = "ADD_SUBSTANCE", substanceName = "  ", description = " "),
            hedefKimlik = "Tüp 1"
        )
        assertNull(icsiz)
    }

    @Test
    fun `olcum adimi girilen deger ve birimi kullanir aciklamayi substance yapar`() {
        val step = ProcedureStep(type = "MEASUREMENT", description = "pH ölçümü", unit = "pH")
        val plan = AdimYazimMantik.adimEntryUret(
            step, hedefKimlik = "Tüp 3", olcumDeger = "7,4", olcumBirim = ""
        )
        assertNotNull(plan)
        assertEquals("pH ölçümü", plan!!.entry.substanceName)
        assertEquals(7.4, plan.entry.amount, 0.0)
        assertEquals("pH", plan.entry.unit)
        assertEquals(WellEntryType.MEASUREMENT, plan.entry.type)
    }

    @Test
    fun `olcum adiminda girilen deger adim measuredValue alanini ezer`() {
        val step = ProcedureStep(type = "MEASUREMENT", description = "Sıcaklık", measuredValue = "20", unit = "°C")
        val plan = AdimYazimMantik.adimEntryUret(step, hedefKimlik = "Tüp 1", olcumDeger = "25,5", olcumBirim = "°C")
        assertEquals(25.5, plan!!.entry.amount, 0.0)
    }

    @Test
    fun `olcum adiminda deger yoksa veya gecersizse null doner`() {
        assertNull(
            AdimYazimMantik.adimEntryUret(
                ProcedureStep(type = "MEASUREMENT", description = "pH"),
                hedefKimlik = "Tüp 1", olcumDeger = "  "
            )
        )
        assertNull(
            AdimYazimMantik.adimEntryUret(
                ProcedureStep(type = "MEASUREMENT", description = "pH"),
                hedefKimlik = "Tüp 1", olcumDeger = "abc"
            )
        )
    }

    @Test
    fun `hedef yokken veya eylem adiminda plan null doner`() {
        assertNull(AdimYazimMantik.adimEntryUret(
            ProcedureStep(type = "ADD_SUBSTANCE", substanceName = "Etanol"), hedefKimlik = null
        ))
        assertNull(AdimYazimMantik.adimEntryUret(
            ProcedureStep(type = "ADD_SUBSTANCE", substanceName = "Etanol"), hedefKimlik = "   "
        ))
        assertNull(AdimYazimMantik.adimEntryUret(
            ProcedureStep(type = "ACTION", action = "Çalkala"), hedefKimlik = "Tüp 1"
        ))
        assertNull(AdimYazimMantik.adimEntryUret(
            ProcedureStep(type = "WAIT", durationSeconds = 30), hedefKimlik = "Tüp 1"
        ))
    }

    // ── Container'a yazım (sahte container) ───────────────────────────────────

    @Test
    fun `tuberack tüpe entry yazilir ve tube karsiligi guncellenir`() {
        val container = tuberack("Tüp 1", "Tüp 2")
        val plan = AdimYazimMantik.adimEntryUret(
            ProcedureStep(type = "ADD_SUBSTANCE", substanceName = "Etanol", amount = "2 mL"),
            hedefKimlik = "Tüp 2"
        )!!
        val guncel = AdimYazimMantik.entryEkle(container, plan.hedefKimlik, plan.entry)

        assertEquals(listOf("Tüp 1", "Tüp 2"), guncel.tubes?.map { it.name })
        assertTrue(guncel.tubes!![0].entries.isEmpty())
        assertEquals(1, guncel.tubes!![1].entries.size)
        assertEquals("Etanol", guncel.tubes!![1].entries[0].substanceName)

        // loadLabState tubeEntries karşılığı (tubeId → girişler):
        val tubeEntries = guncel.tubes!!.mapIndexed { i, t -> (i + 1) to t.entries.toList() }.toMap()
        assertEquals(listOf("Etanol"), tubeEntries[2]?.map { it.substanceName })
        assertTrue(tubeEntries.getValue(1).isEmpty())
    }

    @Test
    fun `ayni tüpe ikinci yazim entry sayisini ikiye cikarir`() {
        var container = tuberack("Tüp 1")
        listOf("Etanol", "Metanol").forEach { ad ->
            val plan = AdimYazimMantik.adimEntryUret(
                ProcedureStep(type = "ADD_SUBSTANCE", substanceName = ad, amount = "1"), "Tüp 1"
            )!!
            container = AdimYazimMantik.entryEkle(container, plan.hedefKimlik, plan.entry)
        }
        assertEquals(2, container.tubes!![0].entries.size)
        assertEquals(listOf("Etanol", "Metanol"), container.tubes!![0].entries.map { it.substanceName })
    }

    @Test
    fun `tuberackte bilinmeyen tüp adina yeni tüp olusturulur`() {
        val guncel = AdimYazimMantik.entryEkle(tuberack("Tüp 1"), "Tüp 9", entry())
        assertEquals(listOf("Tüp 1", "Tüp 9"), guncel.tubes?.map { it.name })
        assertEquals(1, guncel.tubes!![1].entries.size)
    }

    @Test
    fun `bottle siseye wells BOTTLE_MAIN uzerinden yazar tupa degil`() {
        val guncel = AdimYazimMantik.entryEkle(bottle(), AdimYazimMantik.SISE_KIMLIK, entry(ad = "Su"))
        assertTrue(guncel.tubes.isNullOrEmpty())
        assertEquals(1, guncel.wells?.get(AdimYazimMantik.SISE_KIMLIK)?.entries?.size)
        assertEquals("Su", guncel.wells?.get(AdimYazimMantik.SISE_KIMLIK)?.entries?.get(0)?.substanceName)
        // Şişe kimliği sabit, görünür ad korunur:
        assertEquals("Ana Şişe", guncel.wells?.get(AdimYazimMantik.SISE_KIMLIK)?.name)
    }

    @Test
    fun `microplate kuyusuna entry yazilir`() {
        val guncel = AdimYazimMantik.entryEkle(microplate(), "A1", entry(ad = "Boyar"))
        assertEquals(1, guncel.wells?.get("A1")?.entries?.size)
        assertTrue(guncel.tubes.isNullOrEmpty())
    }

    @Test
    fun `olcum adimindan üretilen plan tüpe yazildiktan sonra giris tipi measurement kalir`() {
        val container = tuberack("Tüp 1")
        val plan = AdimYazimMantik.adimEntryUret(
            ProcedureStep(type = "MEASUREMENT", description = "pH ölçümü"),
            hedefKimlik = "Tüp 1", olcumDeger = "6,8", olcumBirim = "pH"
        )!!
        val guncel = AdimYazimMantik.entryEkle(container, plan.hedefKimlik, plan.entry)
        val yazilan = guncel.tubes!![0].entries.single()
        assertEquals(WellEntryType.MEASUREMENT, yazilan.type)
        assertEquals("pH ölçümü", yazilan.substanceName)
        assertEquals(6.8, yazilan.amount, 0.0)
        assertEquals("pH", yazilan.unit)
    }

    // ── Copy-on-write sözleşmesi (Faz 24: anında güncelleme altyapısı) ─────

    @Test
    fun `entryEkle paylasilan tubu ve entries listesini yerinde mutate etmez`() {
        val container = tuberack("Tüp 1")
        val eskiTube = container.tubes!![0]
        val eskiEntries = eskiTube.entries

        val guncel = AdimYazimMantik.entryEkle(container, "Tüp 1", entry(id = "y1", ad = "Etanol"))

        // Eski örnek aynen korunur → refreshProjects eski akış içeriğiyle karşılaştırır,
        // içerik farklı olduğu için StateFlow emission UI'a düşer.
        assertEquals("eski entries listesi değişmemeli", 0, eskiEntries.size)
        assertEquals(0, container.tubes!![0].entries.size)
        assertSame("eski WellData örneği korunmalı", eskiTube, container.tubes!![0])

        assertNotSame("yeni WellData üretilmeli", eskiTube, guncel.tubes!![0])
        assertNotSame("yeni tubes listesi üretilmeli", container.tubes, guncel.tubes)
        assertEquals(1, guncel.tubes!![0].entries.size)
        assertEquals("Etanol", guncel.tubes!![0].entries[0].substanceName)
    }

    @Test
    fun `entryEkle microplate wells haritasini ve kuyu girdisini yerinde mutate etmez`() {
        val container = microplate()
        val eskiWell = container.wells!!["A1"]!!
        val eskiEntries = eskiWell.entries

        val guncel = AdimYazimMantik.entryEkle(container, "A1", entry(id = "y2", ad = "Boyar"))

        assertEquals("eski kuyu girdisi değişmemeli", 0, eskiEntries.size)
        assertSame(eskiWell, container.wells!!["A1"])
        assertEquals(1, guncel.wells!!["A1"]!!.entries.size)
        assertNotSame(eskiWell, guncel.wells!!["A1"])
    }
}
