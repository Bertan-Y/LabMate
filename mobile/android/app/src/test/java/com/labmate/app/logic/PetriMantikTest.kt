package com.labmate.app.logic

import androidx.compose.ui.graphics.Color
import com.labmate.app.data.PetriAgarWell
import com.labmate.app.data.PetriAntibioticDisc
import com.labmate.app.data.PetriDish
import com.labmate.app.data.PetriIncubationStatus
import com.labmate.app.data.PetriInoculationType
import com.labmate.app.data.PetriLineageRef
import com.labmate.app.data.SampleMaster
import com.labmate.app.ui.components.petri.HAZIR_PETRI_BESIYERLERI
import com.labmate.app.ui.components.petri.besiyeriZemini
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz — mikrobiyoloji petri düzenekleri saf mantığı:
 * inkübasyon süresi, başlangıç petrisi/agar kuyucuğu üretimi, kod/soy ağacı,
 * pasajlama ve cryo stok planları, zon defter cümleleri.
 */
class PetriMantikTest {

    private val sabitNow = 10_000_000_000L

    // ── hesaplaPetriInkubasyonDurumu ─────────────────────────────────────────

    @Test
    fun `PREPARED durumunda gecen sure sifirdir`() {
        val petri = PetriDish(
            status = PetriIncubationStatus.PREPARED,
            incubationStartMillis = 1_000L,
            pausedElapsedMillis = 0L,
            targetDurationHours = 24
        )
        val bilgi = hesaplaPetriInkubasyonDurumu(petri, nowMillis = sabitNow)

        assertEquals(0L, bilgi.elapsedMillis)
        assertEquals(0L, bilgi.elapsedHours)
        assertEquals(0L, bilgi.elapsedMinutes)
        assertEquals("0 dk geçti", bilgi.formattedElapsed)
        assertFalse(bilgi.isTargetReached)
        assertEquals(0f, bilgi.progress, 0.0001f)
        assertEquals(PetriIncubationStatus.PREPARED, bilgi.status)
        assertEquals(petri.id, bilgi.petriId)
    }

    @Test
    fun `INCUBATING durumunda gecen sure baslangic zamanindan hesaplanir`() {
        val baslangic = 1_000_000L
        val petri = PetriDish(
            status = PetriIncubationStatus.INCUBATING,
            incubationStartMillis = baslangic,
            pausedElapsedMillis = 0L,
            targetDurationHours = 48
        )
        val bilgi = hesaplaPetriInkubasyonDurumu(petri, nowMillis = baslangic + 90 * 60_000L)

        assertEquals(90 * 60_000L, bilgi.elapsedMillis)
        assertEquals(1L, bilgi.elapsedHours)
        assertEquals(90L, bilgi.elapsedMinutes)
        assertEquals("1 sa 30 dk geçti", bilgi.formattedElapsed)
        assertFalse(bilgi.isTargetReached)
    }

    @Test
    fun `INCUBATING durumunda birikmis pausedElapsed de sureye eklenir`() {
        val baslangic = 5_000_000L
        val petri = PetriDish(
            status = PetriIncubationStatus.INCUBATING,
            incubationStartMillis = baslangic,
            pausedElapsedMillis = 30 * 60_000L,
            targetDurationHours = 48
        )
        val bilgi = hesaplaPetriInkubasyonDurumu(petri, nowMillis = baslangic + 90 * 60_000L)

        assertEquals(120 * 60_000L, bilgi.elapsedMillis)
        assertEquals(2L, bilgi.elapsedHours)
        assertEquals("2 sa 0 dk geçti", bilgi.formattedElapsed)
    }

    @Test
    fun `hedef sure doldugunda sayac durmaz ve hedef metni uretilir`() {
        val hedefSaat = 24
        val gecmis = 26 * 3_600_000L + 15 * 60_000L
        val baslangic = sabitNow - gecmis
        val petri = PetriDish(
            status = PetriIncubationStatus.INCUBATING,
            incubationStartMillis = baslangic,
            pausedElapsedMillis = 0L,
            targetDurationHours = hedefSaat
        )

        val bilgi = hesaplaPetriInkubasyonDurumu(petri, nowMillis = sabitNow)
        assertEquals(gecmis, bilgi.elapsedMillis)
        assertEquals(26L, bilgi.elapsedHours)
        assertEquals(1_575L, bilgi.elapsedMinutes)
        assertTrue(bilgi.isTargetReached)
        assertEquals("26 sa 15 dk geçti (Hedef 24 sa doldu)", bilgi.formattedElapsed)
        assertEquals(hedefSaat, bilgi.targetDurationHours)
        assertEquals(1f, bilgi.progress, 0.0001f)

        // Sayaç durmaz: zaman ilerledikçe süre büyümeye devam eder.
        val sonraki = hesaplaPetriInkubasyonDurumu(petri, nowMillis = sabitNow + 3_600_000L)
        assertTrue(sonraki.elapsedMillis > bilgi.elapsedMillis)
        assertTrue(sonraki.isTargetReached)
        assertEquals("27 sa 15 dk geçti (Hedef 24 sa doldu)", sonraki.formattedElapsed)
    }

    @Test
    fun `PAUSED ve COMPLETED durumlarinda birikmis pausedElapsed kullanilir`() {
        val duraklatildi = PetriDish(
            status = PetriIncubationStatus.PAUSED,
            incubationStartMillis = sabitNow - 10 * 3_600_000L,
            pausedElapsedMillis = 2 * 3_600_000L,
            targetDurationHours = 24
        )
        val duraklatildiBilgi = hesaplaPetriInkubasyonDurumu(duraklatildi, nowMillis = sabitNow)
        assertEquals(2 * 3_600_000L, duraklatildiBilgi.elapsedMillis)
        assertEquals(2L, duraklatildiBilgi.elapsedHours)
        assertEquals("2 sa 0 dk geçti", duraklatildiBilgi.formattedElapsed)
        assertFalse(duraklatildiBilgi.isTargetReached)

        val tamamlandi = PetriDish(
            status = PetriIncubationStatus.COMPLETED,
            incubationStartMillis = sabitNow - 10 * 3_600_000L,
            pausedElapsedMillis = 25 * 3_600_000L,
            targetDurationHours = 24
        )
        val tamamlandiBilgi = hesaplaPetriInkubasyonDurumu(tamamlandi, nowMillis = sabitNow)
        assertEquals(25 * 3_600_000L, tamamlandiBilgi.elapsedMillis)
        assertEquals(25L, tamamlandiBilgi.elapsedHours)
        assertTrue(tamamlandiBilgi.isTargetReached)
        assertEquals("25 sa 0 dk geçti (Hedef 24 sa doldu)", tamamlandiBilgi.formattedElapsed)
    }

    // ── olusturBaslangicPetrileri ────────────────────────────────────────────

    @Test
    fun `ornek verilmediginde adet kadar petri P1 P2 sirasiyla uretilir`() {
        val petris = olusturBaslangicPetrileri(
            adet = 3,
            varsayilanEkimTipi = "STREAK",
            varsayilanBesiyeri = "LB Agar",
            varsayilanSicaklikC = 37.0,
            varsayilanKosul = "Aerobik",
            varsayilanHedefSaat = 24
        )

        assertEquals(3, petris.size)
        assertEquals(listOf("P1", "P2", "P3"), petris.map { it.code })
        petris.forEach { petri ->
            assertEquals(1, petri.passageNumber)
            assertNull(petri.parentRef)
            assertEquals("STREAK", petri.inoculationType)
            assertEquals("LB Agar", petri.mediaName)
            assertEquals(37.0, petri.incubationTempC!!, 0.0)
            assertEquals("Aerobik", petri.incubationCondition)
            assertEquals(24, petri.targetDurationHours)
            assertNull(petri.sampleId)
        }
        assertTrue(olusturBaslangicPetrileri(0, "STREAK", "LB", 37.0, "Aerobik", 24).isEmpty())
    }

    @Test
    fun `cryo olmayan normal ornek ile petri uretilir ancak cryo baglantisi kurulmaz`() {
        val normal = SampleMaster(description = "Normal Örnek", isCryo = false, passageNumber = null)
        val petris = olusturBaslangicPetrileri(
            adet = 2,
            varsayilanEkimTipi = "SPREAD",
            varsayilanBesiyeri = "PDA",
            varsayilanSicaklikC = 25.0,
            varsayilanKosul = "Aerobik",
            varsayilanHedefSaat = 48,
            ornek = normal
        )

        assertEquals(listOf("P1", "P2"), petris.map { it.code })
        petris.forEach { petri ->
            assertEquals(1, petri.passageNumber)
            assertNull(petri.parentRef)
            assertEquals(normal.id, petri.sampleId)
            assertEquals("Normal Örnek", petri.sampleName)
        }
    }

    @Test
    fun `cryo ornek ile petriler pasaj ve parentRef ile otomatik baglanir`() {
        val kaynakRef = PetriLineageRef(petriId = "kaynak-petri", petriCode = "P7", passageNumber = 2)
        val cryo = SampleMaster(
            description = "Cryo Stok",
            isCryo = true,
            passageNumber = 2,
            sourcePetriRef = kaynakRef
        )
        val petris = olusturBaslangicPetrileri(
            adet = 2,
            varsayilanEkimTipi = "STREAK",
            varsayilanBesiyeri = "LB Agar",
            varsayilanSicaklikC = 37.0,
            varsayilanKosul = "Aerobik",
            varsayilanHedefSaat = 24,
            ornek = cryo
        )

        assertEquals(2, petris.size)
        petris.forEach { petri ->
            assertEquals(3, petri.passageNumber)
            assertSame(kaynakRef, petri.parentRef)
            assertEquals(cryo.id, petri.sampleId)
            assertEquals("Cryo Stok", petri.sampleName)
        }
    }

    @Test
    fun `passageNumber tasiyan ornek de cryo kabul edilir`() {
        val kaynakRef = PetriLineageRef(petriId = "k2", petriCode = "P2", passageNumber = 5)
        val pasajli = SampleMaster(isCryo = false, passageNumber = 5, sourcePetriRef = kaynakRef)
        val petri = olusturBaslangicPetrileri(
            1, "STREAK", "LB", 37.0, "Aerobik", 24, ornek = pasajli
        ).single()

        assertEquals(6, petri.passageNumber)
        assertSame(kaynakRef, petri.parentRef)

        // isCryo true ama passageNumber null → pasaj 1, ref yine bağlanır.
        val cryoPasajsiz = SampleMaster(isCryo = true, passageNumber = null, sourcePetriRef = kaynakRef)
        val petri2 = olusturBaslangicPetrileri(
            1, "STREAK", "LB", 37.0, "Aerobik", 24, ornek = cryoPasajsiz
        ).single()
        assertEquals(1, petri2.passageNumber)
        assertSame(kaynakRef, petri2.parentRef)
    }

    // ── sonrakiPetriKodu ─────────────────────────────────────────────────────

    @Test
    fun `mevcut kodlar ardisikken bir sonraki kod uretilir`() {
        val mevcut = listOf(PetriDish(code = "P1"), PetriDish(code = "P2"))
        assertEquals("P3", sonrakiPetriKodu(mevcut))
        assertEquals("P1", sonrakiPetriKodu(emptyList()))
    }

    @Test
    fun `kodlar arasinda bosluk varsa cakismayan kod uretilir`() {
        val bosluklu = listOf(PetriDish(code = "P1"), PetriDish(code = "P3"))
        assertEquals("P4", sonrakiPetriKodu(bosluklu))
    }

    // ── olusturAgarKuyucuklari ───────────────────────────────────────────────

    @Test
    fun `istenen sayida K1 Kn kuyucuk varsayilan amac ve hacimle uretilir`() {
        val kuyucuklar = olusturAgarKuyucuklari(4)

        assertEquals(listOf("K1", "K2", "K3", "K4"), kuyucuklar.map { it.wellCode })
        kuyucuklar.forEach { kuyucuk ->
            assertEquals("MİK", kuyucuk.testPurpose)
            assertEquals(50.0, kuyucuk.volumeUl!!, 0.0)
            assertEquals(6.0, kuyucuk.wellDiameterMm, 0.0)
        }

        val ozel = olusturAgarKuyucuklari(2, varsayilanAmac = "MBK", varsayilanHacimUl = 25.0)
        assertEquals(listOf("K1", "K2"), ozel.map { it.wellCode })
        assertEquals("MBK", ozel[0].testPurpose)
        assertEquals(25.0, ozel[0].volumeUl!!, 0.0)

        val hacimsiz = olusturAgarKuyucuklari(1, varsayilanHacimUl = null)
        assertNull(hacimsiz.single().volumeUl)
        assertTrue(olusturAgarKuyucuklari(0).isEmpty())
    }

    // ── hazirlaPetriPasaj ────────────────────────────────────────────────────

    private fun kaynakPetri() = PetriDish(
        id = "kaynak-1",
        code = "P1",
        label = "Ana Petri",
        inoculationType = "STREAK",
        sampleId = "ornek-1",
        sampleName = "E. coli",
        mediaName = "LB Agar",
        incubationTempC = 37.0,
        incubationCondition = "Aerobik",
        targetDurationHours = 24,
        passageNumber = 2
    )

    @Test
    fun `pasaj planinda yeni petri artmis pasaj numarasi ve parentRef alir`() {
        val kaynak = kaynakPetri()
        val baglam = PetriBaglam(
            setupFileId = "dosya-1",
            setupName = "Petri Düzenek 1",
            experimentId = "deney-1",
            experimentTitle = "Deney A"
        )

        val plan = hazirlaPetriPasaj(
            kaynak = kaynak,
            hedefBaglam = baglam,
            yeniKod = "P2",
            yeniEkimTipi = "SPREAD",
            yeniBesiyeri = "LB Agar Yeni",
            yeniSicaklikC = 30.0,
            yeniKosul = "Mikroaerofil",
            yeniHedefSaat = 48,
            yeniEtiket = "Pasaj Petrisi",
            yeniPetriId = "yeni-1",
            nowMillis = sabitNow
        )

        assertEquals("yeni-1", plan.yeniPetri.id)
        assertEquals("P2", plan.yeniPetri.code)
        assertEquals("Pasaj Petrisi", plan.yeniPetri.label)
        assertEquals(3, plan.yeniPetri.passageNumber)
        assertEquals("SPREAD", plan.yeniPetri.inoculationType)
        assertEquals("LB Agar Yeni", plan.yeniPetri.mediaName)
        assertEquals(30.0, plan.yeniPetri.incubationTempC!!, 0.0)
        assertEquals("Mikroaerofil", plan.yeniPetri.incubationCondition)
        assertEquals(48, plan.yeniPetri.targetDurationHours)
        assertEquals("ornek-1", plan.yeniPetri.sampleId)
        assertEquals("E. coli", plan.yeniPetri.sampleName)

        val parentRef = plan.yeniPetri.parentRef
        assertNotNull(parentRef)
        assertEquals("kaynak-1", parentRef!!.petriId)
        assertEquals("P1", parentRef.petriCode)
        assertEquals(2, parentRef.passageNumber)
        assertEquals("dosya-1", parentRef.setupFileId)
    }

    @Test
    fun `pasaj planinda kaynak childRefs listesine yeni petrin referansi eklenir`() {
        val kaynak = kaynakPetri()
        val baglam = PetriBaglam(setupName = "Petri Düzenek 1")

        val plan = hazirlaPetriPasaj(
            kaynak = kaynak,
            hedefBaglam = baglam,
            yeniKod = "P2",
            yeniEkimTipi = "SPREAD",
            yeniBesiyeri = "LB Agar",
            yeniSicaklikC = 37.0,
            yeniKosul = "Aerobik",
            yeniHedefSaat = 24,
            yeniEtiket = "",
            yeniPetriId = "yeni-1",
            nowMillis = sabitNow
        )

        assertEquals(1, plan.guncelKaynak.childRefs.size)
        val child = plan.guncelKaynak.childRefs[0]
        assertEquals("yeni-1", child.petriId)
        assertEquals("P2", child.petriCode)
        assertEquals(3, child.passageNumber)
        assertEquals(plan.guncelKaynak.id, kaynak.id)

        // Orijinal kaynak yerinde mutate edilmez (copy-on-write).
        assertTrue("orijinal kaynak childRefs boş kalmalı", kaynak.childRefs.isEmpty())
    }

    @Test
    fun `pasaj adim metni kaynak ve hedef bilgilerini icerir`() {
        val kaynak = kaynakPetri()
        val baglam = PetriBaglam(setupName = "Petri Düzenek 1", experimentTitle = "Deney A")

        val plan = hazirlaPetriPasaj(
            kaynak = kaynak,
            hedefBaglam = baglam,
            yeniKod = "P5",
            yeniEkimTipi = "STREAK",
            yeniBesiyeri = "MRS Agar",
            yeniSicaklikC = 37.0,
            yeniKosul = "Anaerobik",
            yeniHedefSaat = 72,
            yeniEtiket = "Yeni Etiket",
            yeniPetriId = "yeni-5",
            nowMillis = sabitNow
        )

        val metin = plan.adimMetni
        assertTrue(metin.startsWith("📋 [Petri P1 - Pasaj #2]"))
        assertTrue(metin.contains("Ana Petri kaynağından"))
        assertTrue(metin.contains("Petri Düzenek 1"))
        assertTrue(metin.contains("P5 (Pasaj #3)"))
        assertTrue(metin.contains("MRS Agar besiyeri"))
        assertTrue(metin.contains("Anaerobik koşullarında 72 sa hedef inkübasyon"))
    }

    // ── olusturPetriCryoSample ───────────────────────────────────────────────

    @Test
    fun `petriden cryo sample alanlariyla birlikte uretilir`() {
        val petri = PetriDish(
            id = "p-1",
            code = "P3",
            sampleName = "Kültür",
            passageNumber = 4
        )
        val baglam = PetriBaglam(setupName = "Kriyo Düzenek", experimentTitle = "Deney B")

        val plan = olusturPetriCryoSample(
            petri = petri,
            sampleCode = "CRYO-9",
            description = "DMSO Kültürü",
            cryoprotectant = "DMSO",
            vialCount = 6,
            storageEnvironment = "Sıvı Azot (-196 °C)",
            location = "Kutu A / Sektör 1",
            notes = "Hızlı dondurma",
            baglam = baglam,
            nowMillis = sabitNow
        )

        val sample = plan.sample
        assertTrue(sample.isCryo)
        assertEquals("Cryo", sample.type)
        assertEquals("CRYO-9", sample.sampleCode)
        assertEquals("DMSO Kültürü", sample.description)
        assertEquals(6, sample.vialCount)
        assertEquals(6.0, sample.amount, 0.0)
        assertEquals("DMSO", sample.cryoprotectant)
        assertEquals("Sıvı Azot (-196 °C)", sample.storageEnvironment)
        assertEquals("Kutu A / Sektör 1", sample.location)
        assertEquals("Hızlı dondurma", sample.processNote)
        assertEquals(4, sample.passageNumber)

        val ref = sample.sourcePetriRef
        assertNotNull(ref)
        assertEquals("p-1", ref!!.petriId)
        assertEquals("P3", ref.petriCode)
        assertEquals(4, ref.passageNumber)
        assertEquals("Kriyo Düzenek", ref.setupName)
    }

    @Test
    fun `cryo orneginden adim metni uretilir`() {
        val petri = PetriDish(id = "p-1", code = "P3", sampleName = "Kültür", passageNumber = 4)
        val baglam = PetriBaglam(setupName = "Kriyo Düzenek")

        val plan = olusturPetriCryoSample(
            petri = petri,
            sampleCode = "CRYO-9",
            description = "DMSO Kültürü",
            cryoprotectant = "DMSO",
            vialCount = 6,
            storageEnvironment = "Sıvı Azot",
            location = "Kutu A",
            notes = "",
            baglam = baglam,
            nowMillis = sabitNow
        )

        val metin = plan.adimMetni
        assertTrue(metin.startsWith("📋 [Petri P3 - Pasaj #4]"))
        assertTrue(metin.contains("[Kriyo Düzenek]"))
        assertTrue(metin.contains("DMSO Kültürü petrisinden cryo stok üretildi"))
        assertTrue(metin.contains("CRYO-9 kodlu 6 vial"))
        assertTrue(metin.contains("DMSO kriyoprotektan"))
        assertTrue(metin.contains("Sıvı Azot (Kutu A) koşullarında saklanacak"))
    }

    // ── uretPetriZonDefterKayitlari ──────────────────────────────────────────

    @Test
    fun `antibiyotik plagi icin zon cumlesi uretilir`() {
        val petri = PetriDish(
            code = "P1",
            passageNumber = 1,
            sampleName = "E. coli",
            mediaName = "Mueller-Hinton Agar",
            incubationTempC = 37.0,
            incubationCondition = "Aerobik",
            antibioticDiscs = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    PetriAntibioticDisc(
                        discCode = "D1",
                        antibioticName = "Siprofloksasin",
                        dose = "5 µg",
                        zoneDiameterMm = 28.0
                    ),
                    // Zon girilmemiş disk cümleye dahil edilmez.
                    PetriAntibioticDisc(
                        discCode = "D2",
                        antibioticName = "Gentamisin",
                        dose = "10 µg",
                        zoneDiameterMm = null
                    )
                )
            )
        )

        val cumleler = AdimYazimMantik.uretPetriZonDefterKayitlari(petri, nowMillis = sabitNow)

        assertEquals(1, cumleler.size)
        val beklenen = "Siprofloksasin (Antibiyotik Plağı - D1, 5 µg) için 28 mm çapında zon oluşturdu."
        assertTrue(cumleler[0].endsWith(beklenen))
        assertEquals(
            "📋 [Petri P1 - Pasaj #1] E. coli örneği, Mueller-Hinton Agar besiyerinde, " +
                "37 °C, Aerobik koşullarda 0 dk inkübasyon sonucunda; " + beklenen,
            cumleler[0]
        )
    }

    @Test
    fun `MİK kuyucugu icin zon cumlesi uretilir`() {
        val petri = PetriDish(
            code = "P2",
            passageNumber = 2,
            sampleName = "S. aureus",
            mediaName = "Mueller-Hinton Agar",
            incubationTempC = 35.0,
            incubationCondition = "Aerobik",
            agarWells = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    PetriAgarWell(
                        wellCode = "K1",
                        substanceName = "Vankomisin",
                        concentration = "32 µg/mL",
                        volumeUl = 50.0,
                        testPurpose = "MİK",
                        zoneDiameterMm = 19.5
                    ),
                    // Zon girilmemiş kuyucuk cümleye dahil edilmez.
                    PetriAgarWell(
                        wellCode = "K2",
                        substanceName = "Gentamisin",
                        concentration = "10 µg/mL",
                        volumeUl = 50.0,
                        testPurpose = "MİK",
                        zoneDiameterMm = null
                    )
                )
            )
        )

        val cumleler = AdimYazimMantik.uretPetriZonDefterKayitlari(petri, nowMillis = sabitNow)

        assertEquals(1, cumleler.size)
        val beklenen = "Kuyucuk K1 (MİK - Vankomisin, 32 µg/mL, 50 µL) için 19.5 mm çapında zon oluşturdu."
        assertTrue(cumleler[0].endsWith(beklenen))
        assertEquals(
            "📋 [Petri P2 - Pasaj #2] S. aureus örneği, Mueller-Hinton Agar besiyerinde, " +
                "35 °C, Aerobik koşullarda 0 dk inkübasyon sonucunda; " + beklenen,
            cumleler[0]
        )
    }

    @Test
    fun `zon girilmemis kuyucuk ve plaklar icin cumle uretilmez`() {
        val discSizZon = PetriDish(
            code = "P1",
            antibioticDiscs = java.util.concurrent.CopyOnWriteArrayList(
                listOf(PetriAntibioticDisc(discCode = "D1", antibioticName = "Siprofloksasin", zoneDiameterMm = null))
            )
        )
        val kuyucukSizZon = PetriDish(
            code = "P1",
            agarWells = java.util.concurrent.CopyOnWriteArrayList(
                listOf(PetriAgarWell(wellCode = "K1", substanceName = "Vankomisin", zoneDiameterMm = null))
            )
        )
        val bosPetri = PetriDish(code = "P1")

        assertTrue(AdimYazimMantik.uretPetriZonDefterKayitlari(discSizZon, nowMillis = sabitNow).isEmpty())
        assertTrue(AdimYazimMantik.uretPetriZonDefterKayitlari(kuyucukSizZon, nowMillis = sabitNow).isEmpty())
        assertTrue(AdimYazimMantik.uretPetriZonDefterKayitlari(bosPetri, nowMillis = sabitNow).isEmpty())
    }

    @Test
    fun `hem disk hem kuyucuk zonlu oldugunda iki cumle uretilir`() {
        val petri = PetriDish(
            code = "P4",
            passageNumber = 3,
            sampleName = "Kültür",
            antibioticDiscs = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    PetriAntibioticDisc(
                        discCode = "D1",
                        antibioticName = "Siprofloksasin",
                        dose = "5 µg",
                        zoneDiameterMm = 28.0
                    )
                )
            ),
            agarWells = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    PetriAgarWell(
                        wellCode = "K1",
                        substanceName = "Vankomisin",
                        concentration = "32 µg/mL",
                        volumeUl = 50.0,
                        testPurpose = "MİK",
                        zoneDiameterMm = 19.5
                    )
                )
            )
        )

        val cumleler = AdimYazimMantik.uretPetriZonDefterKayitlari(petri, nowMillis = sabitNow)

        assertEquals(2, cumleler.size)
        assertTrue(cumleler[0].contains("Antibiyotik Plağı - D1"))
        assertTrue(cumleler[1].contains("Kuyucuk K1"))
    }

    // ── PetriInoculationType.LINE & Besiyeri Renk Eşleştirmeleri ─────────────

    @Test
    fun `PetriInoculationType LINE sabiti basligi ve listelerde yer alir`() {
        assertEquals("LINE", PetriInoculationType.LINE)
        assertEquals("Çizgi Ekim", PetriInoculationType.baslik(PetriInoculationType.LINE))
        assertTrue(PetriInoculationType.tumTipler().contains(PetriInoculationType.LINE))
        assertTrue(
            PetriInoculationType.tumBasliklar().contains(PetriInoculationType.LINE to "Çizgi Ekim")
        )
    }

    @Test
    fun `besiyeriZemini TSA ve NA varyantlari icin beklenen amber saman renklerini doner`() {
        val tsaRengi = Color(0xFFD9B45A)
        val naRengi = Color(0xFFE2C675)

        assertEquals(tsaRengi, besiyeriZemini("TSA"))
        assertEquals(tsaRengi, besiyeriZemini("Tryptic Soy Agar"))

        assertEquals(naRengi, besiyeriZemini("NA"))
        assertEquals(naRengi, besiyeriZemini("NA Agar"))
        assertEquals(naRengi, besiyeriZemini("Nutrient Agar"))
    }

    @Test
    fun `besiyeriZemini farkli besiyerleriyle cakismaz ve varsayilan rengi korur`() {
        assertEquals(Color(0xFF7A1C1C), besiyeriZemini("Kanlı Agar"))
        assertEquals(Color(0xFFD7CCC8), besiyeriZemini("Anaerobic Agar"))
    }

    @Test
    fun `HAZIR_PETRI_BESIYERLERI icinde TSA ve NA bulunur`() {
        assertTrue(HAZIR_PETRI_BESIYERLERI.contains("TSA"))
        assertTrue(HAZIR_PETRI_BESIYERLERI.contains("NA"))
    }
}
