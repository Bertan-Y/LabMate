package com.labmate.app.logic

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.labmate.app.data.DesktopBridge
import com.labmate.app.data.ErlenEventType
import com.labmate.app.data.ErlenFlask
import com.labmate.app.data.ErlenFlaskStatus
import com.labmate.app.data.ErlenMediaCategory
import com.labmate.app.data.ErlenMediaComponent
import com.labmate.app.data.ErlenPopulationRecord
import com.labmate.app.data.ErlenSetup
import com.labmate.app.data.Experiment
import com.labmate.app.data.ExperimentSetupContainer
import com.labmate.app.data.PopulationFormat
import com.labmate.app.data.Project
import com.labmate.app.data.ProjectFile
import com.labmate.app.data.captureUnknownFields
import com.labmate.app.data.mergeUnknownFields
import com.labmate.app.data.normalize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow

/**
 * Sıvı Besiyeri Erlen Düzeneği birim ve DesktopBridge çift yönlü parite testleri.
 *
 * Kapsam:
 * - Kesik koni hacim→yükseklik dönüşümü (`konikDolulukYuksekligi`)
 * - Hacim ağırlıklı karışım rengi ve kod/varsayılan erlen üretimi
 * - Homojen çekim (oran koruyucu) ve 3 kaynaklı otomatik tamamlama + seyrelme
 * - Besiyeri ekleme ve hedef hacme tamamlama (top-up) + sınır doğrulamaları
 * - 6 popülasyon formatının normalize/biçimlendirme ve büyüme kinetiği (μ, td)
 * - `DesktopBridge` Android ERLEN ↔ Desktop `duzenekler.erlenler` kayıpsız round-trip
 */
class ErlenKulturMantigiTest {

    private val sabitNow = 1_700_000_000_000L
    private val gson = Gson()

    private fun cokBilesenliErlen(
        kapasiteMl: Double = 500.0,
        populasyonlar: List<ErlenPopulationRecord> = emptyList()
    ): ErlenFlask = ErlenFlask(
        id = "erlen-multi-1",
        code = "E1",
        label = "Karışım Erleni",
        capacityMl = kapasiteMl,
        targetWorkingVolumeMl = 200.0,
        temperatureC = 37.0,
        shakingRpm = 180,
        organismName = "E. coli K-12",
        status = ErlenFlaskStatus.INCUBATING,
        odToCfuFactor = 8e8,
        incubationStartMillis = sabitNow - 2 * 3_600_000L,
        components = CopyOnWriteArrayList(
            listOf(
                ErlenMediaComponent(
                    id = "comp-lb",
                    mediaName = "LB Broth",
                    inventoryId = null,
                    volumeMl = 100.0,
                    colorHex = "#E9C46A",
                    category = ErlenMediaCategory.BASE_MEDIA
                ),
                ErlenMediaComponent(
                    id = "comp-m9",
                    mediaName = "M9 Minimal",
                    inventoryId = null,
                    volumeMl = 60.0,
                    colorHex = "#D8EEF8",
                    category = ErlenMediaCategory.BASE_MEDIA
                ),
                ErlenMediaComponent(
                    id = "comp-glu",
                    mediaName = "Glukoz %20",
                    inventoryId = null,
                    volumeMl = 40.0,
                    colorHex = "#F2F7FA",
                    category = ErlenMediaCategory.SUPPLEMENT
                )
            )
        ),
        populationHistory = CopyOnWriteArrayList(populasyonlar)
    )

    private fun popKaydi(
        id: String,
        elapsedHours: Double,
        format: String,
        rawValue: Double,
        mantissa: Double? = null,
        exponent: Int? = null,
        isEstimated: Boolean = false,
        odToCfuFactor: Double = 8e8
    ): ErlenPopulationRecord = ErlenPopulationRecord(
        id = id,
        timestamp = sabitNow + (elapsedHours * 3_600_000.0).toLong(),
        elapsedHours = elapsedHours,
        format = format,
        rawValue = rawValue,
        mantissa = mantissa,
        exponent = exponent,
        normalizedCfuMl = ErlenKulturMantigi.normalizeToCfuMl(
            format = format,
            rawValue = rawValue,
            mantissa = mantissa,
            exponent = exponent,
            odToCfuFactor = odToCfuFactor
        ),
        isEstimated = isEstimated
    )

    // ── konikDolulukYuksekligi ───────────────────────────────────────────────

    @Test
    fun `konikDolulukYuksekligi uc degerlerde 0 ve 1 doner ve gecersiz girdileri guvenle kisitlar`() {
        assertEquals(0f, ErlenKulturMantigi.konikDolulukYuksekligi(0f), 1e-6f)
        assertEquals(1f, ErlenKulturMantigi.konikDolulukYuksekligi(1f), 1e-6f)
        assertEquals(0f, ErlenKulturMantigi.konikDolulukYuksekligi(-0.25f), 1e-6f)
        assertEquals(1f, ErlenKulturMantigi.konikDolulukYuksekligi(1.75f), 1e-6f)
        assertEquals(0f, ErlenKulturMantigi.konikDolulukYuksekligi(Float.NaN), 1e-6f)
        assertEquals(0f, ErlenKulturMantigi.konikDolulukYuksekligi(Float.POSITIVE_INFINITY), 1e-6f)
        assertEquals(0f, ErlenKulturMantigi.konikDolulukYuksekligi(Float.NEGATIVE_INFINITY), 1e-6f)
    }

    @Test
    fun `konikDolulukYuksekligi monoton artar ve kesik koni nedeniyle yarida h 0_5 altindadir`() {
        val r0 = 1.0f
        val r1 = 0.28f
        val oranlar = (0..20).map { it / 20f }
        val yukseklikler = oranlar.map { ErlenKulturMantigi.konikDolulukYuksekligi(it, rBottom = r0, rTop = r1) }

        assertEquals(0f, yukseklikler.first(), 1e-6f)
        assertEquals(1f, yukseklikler.last(), 1e-6f)

        // Kesin monoton artış
        for (i in 1 until yukseklikler.size) {
            assertTrue(
                "h(${oranlar[i]})=${yukseklikler[i]} > h(${oranlar[i - 1]})=${yukseklikler[i - 1]} olmali",
                yukseklikler[i] > yukseklikler[i - 1]
            )
        }

        // Alt kısım geniş olduğu için yarı hacimde (p=0.5) yükseklik yarıdan küçüktür
        val hYari = ErlenKulturMantigi.konikDolulukYuksekligi(0.5f, rBottom = r0, rTop = r1)
        assertTrue("Kesik konide p=0.5 icin h < 0.5 olmali, bulunan=$hYari", hYari > 0f && hYari < 0.5f)

        // Analitik ters kontrol: V(h)/V(1) = (r(h)^3 - R0^3) / (R1^3 - R0^3) == p
        val r0Cube = r0.toDouble().pow(3)
        val r1Cube = r1.toDouble().pow(3)
        for (p in listOf(0.1f, 0.25f, 0.5f, 0.75f, 0.9f)) {
            val h = ErlenKulturMantigi.konikDolulukYuksekligi(p, rBottom = r0, rTop = r1).toDouble()
            val rH = r0 + (r1 - r0) * h
            val geriHacimOrani = (rH.pow(3) - r0Cube) / (r1Cube - r0Cube)
            assertEquals("p=$p icin ters hacim orani tutmali", p.toDouble(), geriHacimOrani, 1e-4)
        }

        // Silindirik sınır durumu (rBottom == rTop) → doğrusal h == p
        assertEquals(0.5f, ErlenKulturMantigi.konikDolulukYuksekligi(0.5f, rBottom = 0.8f, rTop = 0.8f), 1e-6f)
    }

    // ── karisimRengiArgb & yardımcılar ───────────────────────────────────────

    @Test
    fun `karisimRengiArgb hacim agirlikli RGB karisimi ve bos erlen rengini hesaplar`() {
        assertEquals(0xFFD8EEF8.toInt(), ErlenKulturMantigi.karisimRengiArgb(emptyList()))

        val esitKarisim = listOf(
            ErlenMediaComponent(mediaName = "Kırmızı", volumeMl = 50.0, colorHex = "#FF0000"),
            ErlenMediaComponent(mediaName = "Mavi", volumeMl = 50.0, colorHex = "#0000FF")
        )
        val esitArgb = ErlenKulturMantigi.karisimRengiArgb(esitKarisim)
        assertEquals(128, (esitArgb ushr 16) and 0xFF)
        assertEquals(0, (esitArgb ushr 8) and 0xFF)
        assertEquals(128, esitArgb and 0xFF)

        val agirlikli = listOf(
            ErlenMediaComponent(mediaName = "Kırmızı", volumeMl = 75.0, colorHex = "#FF0000"),
            ErlenMediaComponent(mediaName = "Yeşil", volumeMl = 25.0, colorHex = "#00FF00")
        )
        val agirlikliArgb = ErlenKulturMantigi.karisimRengiArgb(agirlikli)
        assertEquals(191, (agirlikliArgb ushr 16) and 0xFF)
        assertEquals(64, (agirlikliArgb ushr 8) and 0xFF)
        assertEquals(0, agirlikliArgb and 0xFF)
    }

    @Test
    fun `sonrakiErlenKodu ve varsayilanErlenOlustur tutarli baslangic uretir`() {
        assertEquals("E1", ErlenKulturMantigi.sonrakiErlenKodu(emptyList()))
        assertEquals(
            "E4",
            ErlenKulturMantigi.sonrakiErlenKodu(listOf(ErlenFlask(code = "E1"), ErlenFlask(code = "E3")))
        )

        val erlen = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E2",
            kapasiteMl = 250.0,
            baslangicHacimMl = 100.0,
            baslangicBesiyeri = "LB Broth",
            nowMillis = sabitNow
        )
        assertEquals("E2", erlen.code)
        assertEquals(100.0, ErlenKulturMantigi.toplamHacimMl(erlen), 1e-6)
        assertEquals(40.0, ErlenKulturMantigi.dolulukYuzdesi(erlen), 1e-6)
        assertEquals(1, erlen.components.size)
        assertEquals(ErlenMediaCategory.BASE_MEDIA, erlen.components[0].category)
        assertEquals(1, erlen.mediaHistory.size)
        assertEquals(ErlenEventType.INITIAL_FILL, erlen.mediaHistory[0].eventType)
        assertEquals(1.0, erlen.mediaHistory[0].dilutionRatio, 1e-6)
    }

    // ── homojenCekimVeOpsiyonelTamamla (Saf Çekim) ───────────────────────────

    @Test
    fun `saf cekimde cok bilesenli erlende tum bilesenler esit oranda azalir yuzdeler korunur ve seyrelme olmaz`() {
        val baslangicPop = popKaydi("pop-0", elapsedHours = 1.0, format = PopulationFormat.OD600, rawValue = 0.8)
        val erlen = cokBilesenliErlen(populasyonlar = listOf(baslangicPop))

        val sonuc = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = erlen,
            withdrawMl = 50.0,
            purpose = "OD600 numunesi",
            autoReplenish = false,
            elapsedHours = 2.0,
            note = "Steril pipet ile çekildi",
            nowMillis = sabitNow
        )

        assertTrue(sonuc.basarili)
        assertNull(sonuc.hataMesaji)

        // Orijinal erlen mutate edilmez
        assertEquals(200.0, ErlenKulturMantigi.toplamHacimMl(erlen), 1e-6)

        val guncel = sonuc.guncelErlen
        assertEquals(150.0, ErlenKulturMantigi.toplamHacimMl(guncel), 1e-6)
        assertEquals(3, guncel.components.size)

        // 200 mL -> 150 mL (%75 kalan): 100->75, 60->45, 40->30
        val bilesenMap = guncel.components.associateBy { it.mediaName }
        assertEquals(75.0, bilesenMap["LB Broth"]!!.volumeMl, 1e-4)
        assertEquals(45.0, bilesenMap["M9 Minimal"]!!.volumeMl, 1e-4)
        assertEquals(30.0, bilesenMap["Glukoz %20"]!!.volumeMl, 1e-4)

        val olay = sonuc.olay
        assertNotNull(olay)
        assertEquals(ErlenEventType.WITHDRAW, olay!!.eventType)
        assertEquals(200.0, olay.volumeBeforeMl, 1e-4)
        assertEquals(50.0, olay.deltaWithdrawMl, 1e-4)
        assertEquals(0.0, olay.deltaAddMl, 1e-4)
        assertEquals(150.0, olay.volumeAfterMl, 1e-4)
        assertEquals(1.0, olay.dilutionRatio, 1e-6)
        assertNull(olay.addedMediaName)
        assertNull(olay.addedInventoryId)
        assertEquals("OD600 numunesi", olay.purpose)

        // Snapshot yüzdeleri birebir %50 / %30 / %20 korunur
        val snapMap = olay.compositionSnapshot.associateBy { it.mediaName }
        assertEquals(50.0, snapMap["LB Broth"]!!.percent, 1e-2)
        assertEquals(30.0, snapMap["M9 Minimal"]!!.percent, 1e-2)
        assertEquals(20.0, snapMap["Glukoz %20"]!!.percent, 1e-2)

        // Saf çekimde konsantrasyon değişmez → tahmini seyrelme kaydı üretilmez
        assertNull(sonuc.tahminiPopulasyon)
        assertEquals(1, guncel.populationHistory.size)
    }

    @Test
    fun `saf cekim gecersiz hacimlerde ve bos erlende reddedilir`() {
        val erlen = cokBilesenliErlen()
        val bosErlen = ErlenFlask(code = "E-BOS", capacityMl = 250.0)

        val sifir = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(erlen, withdrawMl = 0.0)
        assertFalse(sifir.basarili)
        assertNotNull(sifir.hataMesaji)

        val negatif = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(erlen, withdrawMl = -10.0)
        assertFalse(negatif.basarili)

        val asim = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(erlen, withdrawMl = 205.0)
        assertFalse(asim.basarili)
        assertEquals(erlen, asim.guncelErlen)

        val bos = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(bosErlen, withdrawMl = 10.0)
        assertFalse(bos.basarili)
    }

    // ── homojenCekimVeOpsiyonelTamamla (Otomatik Tamamlama — 3 Kaynak) ───────

    @Test
    fun `otomatik tamamlama hazir besiyeri BASE_MEDIA ve SUPPLEMENT kategorilerini dogru atar`() {
        val baslangic = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E1",
            kapasiteMl = 250.0,
            baslangicHacimMl = 100.0,
            baslangicBesiyeri = "LB Broth",
            nowMillis = sabitNow
        )

        // 1) Hazır takviye (SUPPLEMENT): Glukoz %20
        val adim1 = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = baslangic,
            withdrawMl = 25.0,
            autoReplenish = true,
            replenishMediaName = "Glukoz %20",
            nowMillis = sabitNow + 3_600_000L
        )
        assertTrue(adim1.basarili)
        assertEquals(ErlenEventType.AUTO_REPLENISH, adim1.olay!!.eventType)
        assertEquals(0.75, adim1.olay!!.dilutionRatio, 1e-6)
        assertEquals(100.0, adim1.olay!!.volumeAfterMl, 1e-4)
        assertEquals("Glukoz %20", adim1.olay!!.addedMediaName)
        assertNull(adim1.olay!!.addedInventoryId)

        val glukoz = adim1.guncelErlen.components.first { it.mediaName == "Glukoz %20" }
        assertEquals(ErlenMediaCategory.SUPPLEMENT, glukoz.category)
        assertEquals("#F2F7FA", glukoz.colorHex)
        assertEquals(25.0, glukoz.volumeMl, 1e-4)

        // 2) Hazır bazal besiyeri (BASE_MEDIA): M9 Minimal
        val adim2 = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = adim1.guncelErlen,
            withdrawMl = 20.0,
            autoReplenish = true,
            replenishMediaName = "M9 Minimal",
            nowMillis = sabitNow + 7_200_000L
        )
        assertTrue(adim2.basarili)
        assertEquals(0.8, adim2.olay!!.dilutionRatio, 1e-6)
        val m9 = adim2.guncelErlen.components.first { it.mediaName == "M9 Minimal" }
        assertEquals(ErlenMediaCategory.BASE_MEDIA, m9.category)
        assertEquals("#D8EEF8", m9.colorHex)
        assertEquals(20.0, m9.volumeMl, 1e-4)
        assertEquals(100.0, ErlenKulturMantigi.toplamHacimMl(adim2.guncelErlen), 1e-4)
    }

    @Test
    fun `otomatik tamamlama ozel duz metin besiyeri icin CUSTOM kategorisi ve ozel rengi korur`() {
        val erlen = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E2",
            kapasiteMl = 250.0,
            baslangicHacimMl = 100.0,
            baslangicBesiyeri = "LB Broth",
            nowMillis = sabitNow
        )

        val sonuc = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = erlen,
            withdrawMl = 20.0,
            autoReplenish = true,
            replenishMediaName = "Özel Pepton Tamponu",
            replenishColorHex = "#34A853",
            replenishInventoryId = null,
            nowMillis = sabitNow + 1_800_000L
        )

        assertTrue(sonuc.basarili)
        val ozel = sonuc.guncelErlen.components.first { it.mediaName == "Özel Pepton Tamponu" }
        assertEquals(ErlenMediaCategory.CUSTOM, ozel.category)
        assertEquals("#34A853", ozel.colorHex)
        assertNull(ozel.inventoryId)
        assertEquals(20.0, ozel.volumeMl, 1e-4)
        assertEquals(0.8, sonuc.olay!!.dilutionRatio, 1e-6)
    }

    @Test
    fun `otomatik tamamlama envanter kaynaginda INVENTORY atar ve ayni inventoryId ile tekrarda hacmi birlestirir`() {
        val erlen = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E3",
            kapasiteMl = 250.0,
            baslangicHacimMl = 100.0,
            baslangicBesiyeri = "LB Broth",
            nowMillis = sabitNow
        )

        // İlk envanter tamamlaması: 20 mL çek + 20 mL Stok LB Lot-42 (inv-lb-042)
        val ilk = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = erlen,
            withdrawMl = 20.0,
            autoReplenish = true,
            replenishMediaName = "Stok LB Lot-42",
            replenishColorHex = "#D99B38",
            replenishInventoryId = "inv-lb-042",
            nowMillis = sabitNow + 3_600_000L
        )
        assertTrue(ilk.basarili)
        assertEquals(2, ilk.guncelErlen.components.size)
        val envIlk = ilk.guncelErlen.components.first { it.inventoryId == "inv-lb-042" }
        assertEquals(ErlenMediaCategory.INVENTORY, envIlk.category)
        assertEquals(20.0, envIlk.volumeMl, 1e-4)
        assertEquals("inv-lb-042", ilk.olay!!.addedInventoryId)

        // İkinci envanter tamamlaması: 10 mL çek + aynı inventoryId ("INV-LB-042" büyük/küçük harf duyarsız)
        // Kalan: LB 80 * 0.9 = 72 mL, envanter 20 * 0.9 = 18 mL + 10 mL = 28 mL (birleşik tek bileşen!)
        val ikinci = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = ilk.guncelErlen,
            withdrawMl = 10.0,
            autoReplenish = true,
            replenishMediaName = "Stok LB Lot-42 (Şişe 2)",
            replenishColorHex = "#D99B38",
            replenishInventoryId = "INV-LB-042",
            nowMillis = sabitNow + 7_200_000L
        )
        assertTrue(ikinci.basarili)
        assertEquals("Ayni inventoryId ile yeni satir acilmamali", 2, ikinci.guncelErlen.components.size)

        val lbSon = ikinci.guncelErlen.components.first { it.mediaName == "LB Broth" }
        val envSon = ikinci.guncelErlen.components.first { it.inventoryId.equals("inv-lb-042", ignoreCase = true) }
        assertEquals(72.0, lbSon.volumeMl, 1e-4)
        assertEquals(28.0, envSon.volumeMl, 1e-4)
        assertEquals(ErlenMediaCategory.INVENTORY, envSon.category)
        assertEquals(100.0, ErlenKulturMantigi.toplamHacimMl(ikinci.guncelErlen), 1e-4)
        assertEquals(0.9, ikinci.olay!!.dilutionRatio, 1e-6)
    }

    @Test
    fun `otomatik tamamlama seyrelme oranini ve tahmini seyrelme populasyon kaydini dogru uretir`() {
        // 1) OD600 formatında tahmini seyrelme kaydı
        val odPop = popKaydi("pop-od", elapsedHours = 2.0, format = PopulationFormat.OD600, rawValue = 0.8)
        val erlenOd = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E1",
            kapasiteMl = 500.0,
            baslangicHacimMl = 100.0,
            baslangicBesiyeri = "LB Broth",
            nowMillis = sabitNow
        ).copy(populationHistory = CopyOnWriteArrayList(listOf(odPop)))

        val sonucOd = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = erlenOd,
            withdrawMl = 25.0,
            autoReplenish = true,
            replenishMediaName = "LB Broth",
            addEstimatedPopulation = true,
            elapsedHours = 3.0,
            nowMillis = sabitNow + 3 * 3_600_000L
        )
        assertTrue(sonucOd.basarili)
        // dilutionRatio = (V0 - Vcek) / Vfinal = (100 - 25) / 100 = 0.75
        assertEquals(0.75, sonucOd.olay!!.dilutionRatio, 1e-6)
        val tahminiOd = sonucOd.tahminiPopulasyon
        assertNotNull(tahminiOd)
        assertTrue(tahminiOd!!.isEstimated)
        assertEquals(sonucOd.olay!!.id, tahminiOd.linkedMediaEventId)
        assertEquals(PopulationFormat.OD600, tahminiOd.format)
        assertEquals(0.6, tahminiOd.rawValue, 1e-4)
        assertEquals(4.8e8, tahminiOd.normalizedCfuMl, 1e2)
        assertEquals(2, sonucOd.guncelErlen.populationHistory.size)

        // 2) LOG10_CFU formatında logaritmik seyrelme (50 mL çek + 50 mL tamamla -> ratio = 0.5)
        val logPop = popKaydi("pop-log", elapsedHours = 1.0, format = PopulationFormat.LOG10_CFU, rawValue = 8.0)
        val erlenLog = erlenOd.copy(populationHistory = CopyOnWriteArrayList(listOf(logPop)))
        val sonucLog = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = erlenLog,
            withdrawMl = 50.0,
            autoReplenish = true,
            replenishMediaName = "LB Broth",
            elapsedHours = 2.0,
            nowMillis = sabitNow + 2 * 3_600_000L
        )
        val tahminiLog = sonucLog.tahminiPopulasyon!!
        assertTrue(tahminiLog.isEstimated)
        assertEquals(5.0e7, tahminiLog.normalizedCfuMl, 1e1)
        assertEquals(log10(5.0e7), tahminiLog.rawValue, 1e-3)

        // 3) CFU_ML formatında bilimsel mantissa/exponent seyrelmesi (4×10^8 * 0.5 = 2×10^8)
        val cfuPop = popKaydi(
            "pop-cfu",
            elapsedHours = 1.0,
            format = PopulationFormat.CFU_ML,
            rawValue = 4.0e8,
            mantissa = 4.0,
            exponent = 8
        )
        val erlenCfu = erlenOd.copy(populationHistory = CopyOnWriteArrayList(listOf(cfuPop)))
        val sonucCfu = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = erlenCfu,
            withdrawMl = 50.0,
            autoReplenish = true,
            replenishMediaName = "LB Broth",
            elapsedHours = 2.0,
            nowMillis = sabitNow + 2 * 3_600_000L
        )
        val tahminiCfu = sonucCfu.tahminiPopulasyon!!
        assertTrue(tahminiCfu.isEstimated)
        assertEquals(2.0e8, tahminiCfu.normalizedCfuMl, 1e1)
        assertEquals(2.0, tahminiCfu.mantissa!!, 1e-3)
        assertEquals(8, tahminiCfu.exponent!!)

        // 4) addEstimatedPopulation = false ise tahmini kayıt eklenmez
        val kapali = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = erlenOd,
            withdrawMl = 25.0,
            autoReplenish = true,
            replenishMediaName = "LB Broth",
            addEstimatedPopulation = false,
            elapsedHours = 3.0,
            nowMillis = sabitNow + 3 * 3_600_000L
        )
        assertNull(kapali.tahminiPopulasyon)
        assertEquals(1, kapali.guncelErlen.populationHistory.size)
    }

    // ── besiyeriEkleVeyaHedefeTamamla ────────────────────────────────────────

    @Test
    fun `besiyeriEkleVeyaHedefeTamamla manuel hacim eklemede ADD_MEDIA ve seyrelme uretir`() {
        val odPop = popKaydi("pop-1", elapsedHours = 1.0, format = PopulationFormat.OD600, rawValue = 1.2)
        val erlen = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E4",
            kapasiteMl = 250.0,
            baslangicHacimMl = 100.0,
            baslangicBesiyeri = "LB Broth",
            nowMillis = sabitNow
        ).copy(populationHistory = CopyOnWriteArrayList(listOf(odPop)))

        val sonuc = ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(
            flask = erlen,
            mediaName = "M9 Minimal",
            amountOrTargetMl = 50.0,
            isTopUp = false,
            elapsedHours = 2.0,
            note = "Tuz takviyesi",
            nowMillis = sabitNow + 2 * 3_600_000L
        )

        assertTrue(sonuc.basarili)
        val olay = sonuc.olay!!
        assertEquals(ErlenEventType.ADD_MEDIA, olay.eventType)
        assertEquals(100.0, olay.volumeBeforeMl, 1e-4)
        assertEquals(0.0, olay.deltaWithdrawMl, 1e-4)
        assertEquals(50.0, olay.deltaAddMl, 1e-4)
        assertEquals(150.0, olay.volumeAfterMl, 1e-4)
        assertEquals(100.0 / 150.0, olay.dilutionRatio, 1e-5)
        assertEquals(2, sonuc.guncelErlen.components.size)

        val tahmini = sonuc.tahminiPopulasyon!!
        assertTrue(tahmini.isEstimated)
        assertEquals(0.8, tahmini.rawValue, 1e-3)
        assertEquals(1.2 * 8e8 * (100.0 / 150.0), tahmini.normalizedCfuMl, 1e2)

        // Aynı besiyeri adı (LB Broth) eklenince yeni satır açmadan mevcut bileşenle birleşir
        val birlesim = ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(
            flask = sonuc.guncelErlen,
            mediaName = "LB Broth",
            amountOrTargetMl = 25.0,
            isTopUp = false,
            nowMillis = sabitNow + 3 * 3_600_000L
        )
        assertTrue(birlesim.basarili)
        assertEquals(2, birlesim.guncelErlen.components.size)
        val lb = birlesim.guncelErlen.components.first { it.mediaName == "LB Broth" }
        assertEquals(125.0, lb.volumeMl, 1e-4)
    }

    @Test
    fun `besiyeriEkleVeyaHedefeTamamla hedef hacme tamamlamada eksik hacmi otomatik hesaplar`() {
        val erlen = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E5",
            kapasiteMl = 500.0,
            baslangicHacimMl = 120.0,
            baslangicBesiyeri = "LB Broth",
            nowMillis = sabitNow
        )

        val sonuc = ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(
            flask = erlen,
            mediaName = "Glukoz %20",
            amountOrTargetMl = 200.0,
            isTopUp = true,
            elapsedHours = 4.0,
            nowMillis = sabitNow + 4 * 3_600_000L
        )

        assertTrue(sonuc.basarili)
        val olay = sonuc.olay!!
        assertEquals(ErlenEventType.TOP_UP, olay.eventType)
        assertEquals(120.0, olay.volumeBeforeMl, 1e-4)
        assertEquals(80.0, olay.deltaAddMl, 1e-4)
        assertEquals(200.0, olay.volumeAfterMl, 1e-4)
        assertEquals(0.6, olay.dilutionRatio, 1e-6)
        assertEquals("Glukoz %20", olay.addedMediaName)

        val snap = olay.compositionSnapshot.associateBy { it.mediaName }
        assertEquals(60.0, snap["LB Broth"]!!.percent, 1e-2)
        assertEquals(40.0, snap["Glukoz %20"]!!.percent, 1e-2)
        assertEquals(200.0, ErlenKulturMantigi.toplamHacimMl(sonuc.guncelErlen), 1e-4)
    }

    @Test
    fun `besiyeriEkleVeyaHedefeTamamla kapasite tasmasini ve mevcut hacimden kucuk veya esit hedefi reddeder`() {
        val erlen = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E6",
            kapasiteMl = 250.0,
            baslangicHacimMl = 180.0,
            baslangicBesiyeri = "LB Broth",
            nowMillis = sabitNow
        )

        // 1) Manuel eklemede kapasite taşması (180 + 80 = 260 > 250)
        val manuelTasma = ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(
            flask = erlen,
            mediaName = "M9 Minimal",
            amountOrTargetMl = 80.0,
            isTopUp = false
        )
        assertFalse(manuelTasma.basarili)
        assertNotNull(manuelTasma.hataMesaji)
        assertEquals(erlen, manuelTasma.guncelErlen)

        // 2) Top-up hedefinin kapasiteyi aşması (300 > 250)
        val topUpTasma = ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(
            flask = erlen,
            mediaName = "M9 Minimal",
            amountOrTargetMl = 300.0,
            isTopUp = true
        )
        assertFalse(topUpTasma.basarili)
        assertEquals(erlen, topUpTasma.guncelErlen)

        // 3) Top-up hedefinin mevcut hacimden küçük olması (150 < 180)
        val kucukHedef = ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(
            flask = erlen,
            mediaName = "M9 Minimal",
            amountOrTargetMl = 150.0,
            isTopUp = true
        )
        assertFalse(kucukHedef.basarili)
        assertEquals(erlen, kucukHedef.guncelErlen)

        // 4) Top-up hedefinin mevcut hacme eşit olması (180 == 180)
        val esitHedef = ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(
            flask = erlen,
            mediaName = "M9 Minimal",
            amountOrTargetMl = 180.0,
            isTopUp = true
        )
        assertFalse(esitHedef.basarili)

        // 5) Boş ad ve geçersiz hacim reddi
        assertFalse(
            ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(erlen, mediaName = "   ", amountOrTargetMl = 10.0).basarili
        )
        assertFalse(
            ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(erlen, mediaName = "LB Broth", amountOrTargetMl = 0.0).basarili
        )
    }

    // ── Popülasyon Format Dönüşümleri & Büyüme Kinetiği ──────────────────────

    @Test
    fun `normalizeToCfuMl ve formatPopDegeri 6 populasyon formatinin tamamini dogru isler`() {
        assertEquals(
            listOf(
                PopulationFormat.OD600,
                PopulationFormat.CFU_ML,
                PopulationFormat.CELLS_ML,
                PopulationFormat.LOG10_CFU,
                PopulationFormat.MCFARLAND,
                PopulationFormat.DCW_GL
            ),
            PopulationFormat.tumFormatlar()
        )

        // 1) OD600
        assertEquals(4.0e8, ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.OD600, 0.5), 1e2)
        assertEquals(5.0e8, ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.OD600, 0.5, odToCfuFactor = 1e9), 1e2)
        assertEquals(
            "0.5 OD₆₀₀",
            ErlenKulturMantigi.formatPopDegeri(popKaydi("p1", 0.0, PopulationFormat.OD600, 0.5))
        )

        // 2) CFU_ML (mantissa+exponent ve yalnızca raw)
        assertEquals(
            2.5e7,
            ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.CFU_ML, rawValue = 0.0, mantissa = 2.5, exponent = 7),
            1e1
        )
        assertEquals(
            3.2e6,
            ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.CFU_ML, rawValue = 3.2e6),
            1e1
        )
        assertEquals(
            "2.5 × 10⁷ CFU/mL",
            ErlenKulturMantigi.formatPopDegeri(popKaydi("p2", 0.0, PopulationFormat.CFU_ML, 2.5e7, 2.5, 7))
        )

        // 3) CELLS_ML
        assertEquals(
            4.2e8,
            ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.CELLS_ML, rawValue = 0.0, mantissa = 4.2, exponent = 8),
            1e2
        )
        assertEquals(
            1.5e7,
            ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.CELLS_ML, rawValue = 1.5e7),
            1e1
        )
        assertEquals(
            "4.2 × 10⁸ hücre/mL",
            ErlenKulturMantigi.formatPopDegeri(popKaydi("p3", 0.0, PopulationFormat.CELLS_ML, 4.2e8, 4.2, 8))
        )

        // 4) LOG10_CFU
        assertEquals(1.0e8, ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.LOG10_CFU, 8.0), 1e2)
        assertEquals(10.0.pow(6.5), ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.LOG10_CFU, 6.5), 1e2)
        assertEquals(
            "8 log₁₀ CFU/mL",
            ErlenKulturMantigi.formatPopDegeri(popKaydi("p4", 0.0, PopulationFormat.LOG10_CFU, 8.0))
        )

        // 5) MCFARLAND (0.5 McF ≈ 1.5e8, 1.0 McF ≈ 3.0e8)
        assertEquals(1.5e8, ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.MCFARLAND, 0.5), 1e2)
        assertEquals(3.0e8, ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.MCFARLAND, 1.0), 1e2)
        assertEquals(
            "0.5 McF",
            ErlenKulturMantigi.formatPopDegeri(popKaydi("p5", 0.0, PopulationFormat.MCFARLAND, 0.5))
        )

        // 6) DCW_GL (1 g/L ≈ 3.0 OD600 = 2.4e9 CFU/mL @ 8e8)
        assertEquals(2.4e9, ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.DCW_GL, 1.0, odToCfuFactor = 8e8), 1e3)
        assertEquals(
            "1 g/L",
            ErlenKulturMantigi.formatPopDegeri(popKaydi("p6", 0.0, PopulationFormat.DCW_GL, 1.0))
        )

        // Geçersiz / negatif girişler sıfıra korunur
        assertEquals(0.0, ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.OD600, -1.0), 0.0)
        assertEquals(0.0, ErlenKulturMantigi.normalizeToCfuMl(PopulationFormat.MCFARLAND, Double.NaN), 0.0)
    }

    @Test
    fun `hesaplaBuyumeKinetigi pozitif buyumede mu ve katlanma suresini dakika cinsinden dogru hesaplar`() {
        // 2 saatte 4 kat artış (2 katlanma) => μ = ln(4)/2 = ln(2) ≈ 0.6931 sa⁻¹, td = 60 dk
        val kayitlar1 = listOf(
            popKaydi("p1", elapsedHours = 0.0, format = PopulationFormat.CFU_ML, rawValue = 1.0e8, mantissa = 1.0, exponent = 8),
            popKaydi("p2", elapsedHours = 2.0, format = PopulationFormat.CFU_ML, rawValue = 4.0e8, mantissa = 4.0, exponent = 8)
        )
        val kin1 = ErlenKulturMantigi.hesaplaBuyumeKinetigi(kayitlar1)
        assertEquals(ln(2.0), kin1.muSaat!!, 1e-4)
        assertEquals(60.0, kin1.katlanmaDakika!!, 0.05)
        assertEquals(4.0e8, kin1.sonCfuMl!!, 1e2)
        assertEquals(0.5, kin1.sonOd600!!, 1e-4)
        assertEquals(2, kin1.olcumSayisi)

        // 1.5 saatte 8 kat artış (3 katlanma) => td = 0.5 sa = 30 dk, μ = ln(8)/1.5 ≈ 1.3863 sa⁻¹
        // Araya giren tahmini seyrelme kaydı gerçek ölçümler yeterli olduğu için kinetiği bozmaz
        val kayitlar2 = listOf(
            popKaydi("p1", elapsedHours = 1.0, format = PopulationFormat.CFU_ML, rawValue = 2.0e7, mantissa = 2.0, exponent = 7),
            popKaydi("p-est", elapsedHours = 1.5, format = PopulationFormat.CFU_ML, rawValue = 1.0e7, mantissa = 1.0, exponent = 7, isEstimated = true),
            popKaydi("p2", elapsedHours = 2.5, format = PopulationFormat.CFU_ML, rawValue = 1.6e8, mantissa = 1.6, exponent = 8)
        )
        val kin2 = ErlenKulturMantigi.hesaplaBuyumeKinetigi(kayitlar2)
        assertEquals(ln(8.0) / 1.5, kin2.muSaat!!, 1e-4)
        assertEquals(30.0, kin2.katlanmaDakika!!, 0.05)
        assertEquals(3, kin2.olcumSayisi)
    }

    @Test
    fun `hesaplaBuyumeKinetigi negatif buyume seyrelme veya sabit populasyonda td null doner`() {
        // Negatif büyüme / seyrelme: 4e8 -> 2e8 (1 saatte yarıya düşüş => μ = -ln(2), td = null)
        val dusus = listOf(
            popKaydi("p1", elapsedHours = 1.0, format = PopulationFormat.OD600, rawValue = 0.5),
            popKaydi("p2", elapsedHours = 2.0, format = PopulationFormat.OD600, rawValue = 0.25)
        )
        val kinDusus = ErlenKulturMantigi.hesaplaBuyumeKinetigi(dusus)
        assertTrue("Negatif buyumede mu < 0 olmali", kinDusus.muSaat!! < 0.0)
        assertEquals(-ln(2.0), kinDusus.muSaat!!, 1e-4)
        assertNull("Negatif buyume/seyrelmede katlanma suresi null olmali", kinDusus.katlanmaDakika)

        // Sabit popülasyon (μ == 0) => td = null
        val sabit = listOf(
            popKaydi("p1", elapsedHours = 1.0, format = PopulationFormat.OD600, rawValue = 0.5),
            popKaydi("p2", elapsedHours = 3.0, format = PopulationFormat.OD600, rawValue = 0.5)
        )
        val kinSabit = ErlenKulturMantigi.hesaplaBuyumeKinetigi(sabit)
        assertEquals(0.0, kinSabit.muSaat!!, 1e-6)
        assertNull(kinSabit.katlanmaDakika)

        // Boş ve tek kayıt → mu ve td null
        val bos = ErlenKulturMantigi.hesaplaBuyumeKinetigi(emptyList())
        assertNull(bos.muSaat)
        assertNull(bos.katlanmaDakika)
        val tek = ErlenKulturMantigi.hesaplaBuyumeKinetigi(listOf(dusus.first()))
        assertNull(tek.muSaat)
        assertNull(tek.katlanmaDakika)
    }

    // ── DesktopBridge ERLEN Çift Yönlü Round-Trip Parite Testi ───────────────

    @Test
    fun `DesktopBridge ERLEN cift yonlu round-trip bilesenleri media_history population_history ve inventory_id korur`() {
        // 1) Gerçekçi ve zengin bir Android ErlenFlask oluştur (3 bileşen + 3 olay + 3 popülasyon kaydı)
        var erlen = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E1",
            kapasiteMl = 500.0,
            baslangicHacimMl = 100.0,
            baslangicBesiyeri = "LB Broth",
            etiket = "Ana Fermantasyon",
            sicaklikC = 37.0,
            rpm = 200,
            organizma = "E. coli BL21(DE3)",
            hedefCalismaHacmiMl = 200.0,
            nowMillis = sabitNow
        ).copy(notes = "IPTG indüksiyonu öncesi kültür")

        // Gerçek OD600 ölçümü ekle
        erlen.populationHistory.add(
            popKaydi("pop-real-1", elapsedHours = 1.0, format = PopulationFormat.OD600, rawValue = 0.8)
        )

        // Envanterden (inventory_id dolu) otomatik tamamlama yap → tahmini seyrelme popülasyon kaydı üretilir
        val cekimSonuc = ErlenKulturMantigi.homojenCekimVeOpsiyonelTamamla(
            flask = erlen,
            withdrawMl = 25.0,
            purpose = "HPLC numunesi",
            autoReplenish = true,
            replenishMediaName = "Stok LB Lot-99",
            replenishColorHex = "#D8A642",
            replenishInventoryId = "inv-media-99",
            elapsedHours = 2.0,
            note = "Envanterden otomatik tamamlandı",
            nowMillis = sabitNow + 2 * 3_600_000L
        )
        assertTrue(cekimSonuc.basarili)
        erlen = cekimSonuc.guncelErlen

        // Özel besiyeri ile hedef hacme tamamla (100 -> 150 mL)
        val topUpSonuc = ErlenKulturMantigi.besiyeriEkleVeyaHedefeTamamla(
            flask = erlen,
            mediaName = "Özel İndüksiyon Takviyesi",
            colorHex = "#2A9D8F",
            inventoryId = null,
            amountOrTargetMl = 150.0,
            isTopUp = true,
            addEstimatedPopulation = false,
            elapsedHours = 3.0,
            note = "Hedef çalışma hacmine tamamlandı",
            nowMillis = sabitNow + 3 * 3_600_000L
        )
        assertTrue(topUpSonuc.basarili)
        erlen = topUpSonuc.guncelErlen

        // Bilimsel CFU/mL ölçümü ekle (mantissa + exponent)
        erlen.populationHistory.add(
            popKaydi(
                id = "pop-real-2",
                elapsedHours = 4.0,
                format = PopulationFormat.CFU_ML,
                rawValue = 1.6e9,
                mantissa = 1.6,
                exponent = 9
            )
        )

        val setupFileId = "file-erlen-rt-1"
        val proje = Project(
            id = "proj-erlen-rt-1",
            ad = "Erlen Parite Projesi",
            dosyalar = CopyOnWriteArrayList(
                listOf(
                    ProjectFile(
                        id = setupFileId,
                        name = "SiviKultur.erlen",
                        type = "file",
                        uploadedBy = "Test",
                        lastEditedBy = "Test",
                        experimentSetupContainer = ExperimentSetupContainer(
                            id = "container-erlen-rt-1",
                            setupType = "ERLEN",
                            erlens = CopyOnWriteArrayList(listOf(erlen))
                        )
                    )
                )
            ),
            experiments = CopyOnWriteArrayList(
                listOf(
                    Experiment(
                        id = "exp-erlen-rt-1",
                        ad = "Sıvı Kültür Deneyi",
                        planlananBitis = "31.12.2026 18:00",
                        setupIds = CopyOnWriteArrayList(listOf(setupFileId))
                    )
                )
            )
        )

        // 2) Android → Desktop JSON yazım köprüsü
        val desktopJson = mergeUnknownFields(proje, gson.toJsonTree(proje).asJsonObject)
        val deneyObj = desktopJson.getAsJsonArray("deneyler").get(0).asJsonObject
        val duzenekler = deneyObj.getAsJsonObject("duzenekler")
        assertNotNull("duzenekler nesnesi uretilmeli", duzenekler)
        val desktopErlenler = duzenekler.getAsJsonArray("erlenler")
        assertNotNull("duzenekler.erlenler dizisi uretilmeli", desktopErlenler)
        assertEquals(1, desktopErlenler.size())

        val hamErlen = desktopErlenler.get(0).asJsonObject
        assertEquals(3, hamErlen.getAsJsonArray("components").size())
        assertEquals(3, hamErlen.getAsJsonArray("media_history").size())
        assertEquals(3, hamErlen.getAsJsonArray("population_history").size())

        // Ham Desktop JSON'da inventory_id alanının korunduğunu doğrula
        val envanterBilesenJson = hamErlen.getAsJsonArray("components")
            .map { it.asJsonObject }
            .first { it.get("media_name").asString == "Stok LB Lot-99" }
        assertEquals("inv-media-99", envanterBilesenJson.get("inventory_id").asString)

        // 3) Desktop-only JSON → Android preParseNormalize dönüşümü
        // Masaüstünden Android dosya konteyneri olmadan gelen proje simülasyonu:
        // yalnızca `deneyler[0].duzenekler.erlenler` mevcut.
        val desktopOnly = JsonParser.parseString(desktopJson.toString()).asJsonObject
        desktopOnly.remove("dosyalar")
        desktopOnly.getAsJsonArray("deneyler").get(0).asJsonObject.remove("setup_ids")
        desktopOnly.remove("experiments")

        DesktopBridge.preParseNormalize(desktopOnly)
        val yuklenen = gson.fromJson(desktopOnly, Project::class.java).normalize()
        captureUnknownFields(yuklenen, desktopOnly)

        // Android tarafında köprü dosyası + setup_ids bağlantısı otomatik kurulmalı
        assertEquals(1, yuklenen.experiments.size)
        assertTrue(yuklenen.experiments[0].setupIds.contains("erlen_bridge_exp-erlen-rt-1"))

        val yuklenenDosya = yuklenen.dosyalar.firstOrNull {
            it.experimentSetupContainer?.setupType == "ERLEN"
        }
        assertNotNull("preParseNormalize ERLEN dosyasi olusturmali", yuklenenDosya)
        val erlenSetup = yuklenenDosya!!.experimentSetup as? ErlenSetup
        assertNotNull("experimentSetup ErlenSetup olmali", erlenSetup)
        assertEquals(1, erlenSetup!!.erlens.size)

        val geriErlen = erlenSetup.erlens[0]

        // Üst erlen alanları kayıpsız
        assertEquals(erlen.id, geriErlen.id)
        assertEquals(erlen.code, geriErlen.code)
        assertEquals(erlen.label, geriErlen.label)
        assertEquals(erlen.capacityMl, geriErlen.capacityMl, 1e-6)
        assertEquals(erlen.targetWorkingVolumeMl!!, geriErlen.targetWorkingVolumeMl!!, 1e-6)
        assertEquals(erlen.temperatureC, geriErlen.temperatureC, 1e-6)
        assertEquals(erlen.shakingRpm, geriErlen.shakingRpm)
        assertEquals(erlen.organismName, geriErlen.organismName)
        assertEquals(erlen.status, geriErlen.status)
        assertEquals(erlen.odToCfuFactor, geriErlen.odToCfuFactor, 1e-2)
        assertEquals(erlen.notes, geriErlen.notes)

        // Tüm bileşenler ve inventory_id kayıpsız
        assertEquals(erlen.components.size, geriErlen.components.size)
        for (i in erlen.components.indices) {
            val beklenen = erlen.components[i]
            val gercek = geriErlen.components[i]
            assertEquals(beklenen.id, gercek.id)
            assertEquals(beklenen.mediaName, gercek.mediaName)
            assertEquals(beklenen.inventoryId, gercek.inventoryId)
            assertEquals(beklenen.volumeMl, gercek.volumeMl, 1e-4)
            assertEquals(beklenen.colorHex, gercek.colorHex)
            assertEquals(beklenen.category, gercek.category)
        }
        val geriEnvBilesen = geriErlen.components.first { it.mediaName == "Stok LB Lot-99" }
        assertEquals("inv-media-99", geriEnvBilesen.inventoryId)
        assertEquals(ErlenMediaCategory.INVENTORY, geriEnvBilesen.category)

        // media_history olayları, snapshot'ları ve added_inventory_id kayıpsız
        assertEquals(erlen.mediaHistory.size, geriErlen.mediaHistory.size)
        for (i in erlen.mediaHistory.indices) {
            val beklenen = erlen.mediaHistory[i]
            val gercek = geriErlen.mediaHistory[i]
            assertEquals(beklenen.id, gercek.id)
            assertEquals(beklenen.eventType, gercek.eventType)
            assertEquals(beklenen.volumeBeforeMl, gercek.volumeBeforeMl, 1e-4)
            assertEquals(beklenen.deltaWithdrawMl, gercek.deltaWithdrawMl, 1e-4)
            assertEquals(beklenen.deltaAddMl, gercek.deltaAddMl, 1e-4)
            assertEquals(beklenen.volumeAfterMl, gercek.volumeAfterMl, 1e-4)
            assertEquals(beklenen.addedMediaName, gercek.addedMediaName)
            assertEquals(beklenen.addedInventoryId, gercek.addedInventoryId)
            assertEquals(beklenen.purpose, gercek.purpose)
            assertEquals(beklenen.dilutionRatio, gercek.dilutionRatio, 1e-6)
            assertEquals(beklenen.note, gercek.note)
            assertEquals(beklenen.compositionSnapshot.size, gercek.compositionSnapshot.size)
            for (s in beklenen.compositionSnapshot.indices) {
                assertEquals(beklenen.compositionSnapshot[s].mediaName, gercek.compositionSnapshot[s].mediaName)
                assertEquals(beklenen.compositionSnapshot[s].volumeMl, gercek.compositionSnapshot[s].volumeMl, 1e-4)
                assertEquals(beklenen.compositionSnapshot[s].percent, gercek.compositionSnapshot[s].percent, 1e-2)
                assertEquals(beklenen.compositionSnapshot[s].colorHex, gercek.compositionSnapshot[s].colorHex)
            }
        }
        assertEquals("inv-media-99", geriErlen.mediaHistory[1].addedInventoryId)

        // population_history kayıtları (gerçek, tahmini seyrelme ve mantissa/exponent) kayıpsız
        assertEquals(erlen.populationHistory.size, geriErlen.populationHistory.size)
        for (i in erlen.populationHistory.indices) {
            val beklenen = erlen.populationHistory[i]
            val gercek = geriErlen.populationHistory[i]
            assertEquals(beklenen.id, gercek.id)
            assertEquals(beklenen.elapsedHours, gercek.elapsedHours, 1e-4)
            assertEquals(beklenen.format, gercek.format)
            assertEquals(beklenen.rawValue, gercek.rawValue, 1e-4)
            assertEquals(beklenen.mantissa, gercek.mantissa)
            assertEquals(beklenen.exponent, gercek.exponent)
            assertEquals(beklenen.normalizedCfuMl, gercek.normalizedCfuMl, 1e2)
            assertEquals(beklenen.isEstimated, gercek.isEstimated)
            assertEquals(beklenen.linkedMediaEventId, gercek.linkedMediaEventId)
            assertEquals(beklenen.note, gercek.note)
        }

        // 4) İkinci tur yazım (idempotent): tekrar duzenekler.erlenler tek kayıt olarak korunur
        val ikinciYazim = mergeUnknownFields(yuklenen, gson.toJsonTree(yuklenen).asJsonObject)
        val ikinciErlenler = ikinciYazim.getAsJsonArray("deneyler")
            .get(0).asJsonObject
            .getAsJsonObject("duzenekler")
            .getAsJsonArray("erlenler")
        assertEquals(1, ikinciErlenler.size())
    }

    @Test
    fun `DesktopBridge preParseNormalize ic ice erlen_setup erlens yapisini ust erlens alanina tasir`() {
        val ornekErlen = ErlenKulturMantigi.varsayilanErlenOlustur(
            kod = "E9",
            kapasiteMl = 250.0,
            baslangicHacimMl = 80.0,
            baslangicBesiyeri = "Stok TB",
            envanterId = "inv-tb-7",
            nowMillis = sabitNow
        )

        val root = JsonObject().apply {
            addProperty("id", "proj-nested-erlen")
            addProperty("ad", "İç İçe Erlen Testi")
            add(
                "dosyalar",
                JsonArray().apply {
                    add(
                        JsonObject().apply {
                            addProperty("id", "f-nested-1")
                            addProperty("name", "Nested.erlen")
                            addProperty("type", "file")
                            add(
                                "experiment_setup",
                                JsonObject().apply {
                                    addProperty("id", "s-nested-1")
                                    addProperty("setup_type", "ERLEN")
                                    add(
                                        "erlen_setup",
                                        JsonObject().apply {
                                            add(
                                                "erlens",
                                                JsonArray().apply { add(gson.toJsonTree(ornekErlen)) }
                                            )
                                        }
                                    )
                                }
                            )
                        }
                    )
                }
            )
        }

        DesktopBridge.preParseNormalize(root)
        val proje = gson.fromJson(root, Project::class.java).normalize()

        val setup = proje.dosyalar.single().experimentSetup as? ErlenSetup
        assertNotNull(setup)
        assertEquals(1, setup!!.erlens.size)
        assertEquals("E9", setup.erlens[0].code)
        assertEquals("inv-tb-7", setup.erlens[0].components[0].inventoryId)
        assertEquals(1, setup.erlens[0].mediaHistory.size)
    }
}
