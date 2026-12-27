package com.labmate.app.ui.viewmodel

import com.labmate.app.data.ExperimentSetupContainer
import com.labmate.app.data.PlateType
import com.labmate.app.data.SubstanceType
import com.labmate.app.data.WellData
import com.labmate.app.data.WellEntry
import com.labmate.app.data.WellEntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 24 — `labStateKur`: LabState HER ZAMAN container'dan yeniden kurulur.
 *
 * Sözleşme:
 * - `tubeNames`/`tubeEntries` container.tubes'tan türetilir,
 * - `wellStates` kuyu/tüp girişlerinden türetilir (doluluk + etiketler),
 * - `bottleEntries` wells["BOTTLE_MAIN"] girdilerinden türetilir,
 * - önceki düzeneğin LabState-only içerikleri ve seçimleri temizlenir.
 */
class LabStateKurTest {

    private fun entry(ad: String, miktar: Double = 1.0, birim: String = "mL") = WellEntry(
        addedBy = "Test",
        type = WellEntryType.MEASUREMENT,
        substanceName = ad,
        amount = miktar,
        unit = birim,
        substanceType = SubstanceType.LIQUID
    )

    @Test
    fun `tuberack icin isimler girisler ve doluluk containerdan kurulur`() {
        val container = ExperimentSetupContainer(
            setupType = "TUBERACK",
            plateType = PlateType.WELL_96,
            tubes = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    WellData("Tüp 1", java.util.concurrent.CopyOnWriteArrayList(listOf(entry("Etanol")))),
                    WellData("Tüp 2")
                )
            )
        )

        val state = labStateKur(container)

        assertEquals(2, state.tubeCount)
        assertEquals(mapOf(1 to "Tüp 1", 2 to "Tüp 2"), state.tubeNames)
        assertEquals(1, state.tubeEntries[1]?.size)
        assertTrue(state.tubeEntries[2].isNullOrEmpty())

        // TubeRackViewer doluluğu tubeId → "A1"-tipi wellId eşlemesinden okunur:
        assertEquals(1, state.wellStates["A1"]?.substances?.size)
        assertEquals("Etanol", state.wellStates["A1"]?.substances?.first()?.name)
        assertTrue("boş tüp dolu görünmemeli", state.wellStates["A2"]?.substances.isNullOrEmpty())
        assertEquals(WellFormat.W96, state.wellPlateFormat)
    }

    @Test
    fun `microplate icin wellStates kuyu girislerinden turetilir`() {
        val container = ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = PlateType.WELL_12,
            wells = mapOf(
                "A1" to WellData("A1", java.util.concurrent.CopyOnWriteArrayList(listOf(entry("Boyar", 0.5, "µL")))),
                "B2" to WellData("B2")
            )
        )

        val state = labStateKur(container)

        assertEquals(WellFormat.W12, state.wellPlateFormat)
        assertEquals(1, state.wellStates["A1"]?.substances?.size)
        assertEquals("Boyar", state.wellStates["A1"]?.substances?.first()?.name)
        assertTrue(state.wellStates["B2"]?.substances.isNullOrEmpty())
        assertTrue("şişe alanları dolu olmamali", state.bottleEntries.isEmpty())
    }

    @Test
    fun `bottle icin bottleEntries kurulur ve wellStates bos kalir`() {
        val container = ExperimentSetupContainer(
            setupType = "BOTTLE",
            volumeMl = 250.0,
            wells = mapOf(
                "BOTTLE_MAIN" to WellData(
                    "Ana Şişe",
                    java.util.concurrent.CopyOnWriteArrayList(listOf(entry("Aseton", 12.0, "mL")))
                )
            )
        )

        val state = labStateKur(container)

        assertEquals(1, state.bottleEntries.size)
        assertEquals("Aseton", state.bottleEntries[0].substanceName)
        assertEquals(12.0, state.bottleEntries[0].amount, 0.0)
        assertEquals("Sıvı", state.bottleEntries[0].typeName)
        assertEquals(250.0, state.bottleVolume!!, 0.0)
        assertTrue("şişe UI'ı wellStates kullanmaz", state.wellStates.isEmpty())
    }

    @Test
    fun `onceki duzenegin icerigi ve secimleri temizlenir`() {
        val onceki = LabState(
            selectedWells = setOf("Z9"),
            selectedTubes = setOf(1),
            wellStates = mapOf("Z9" to com.labmate.app.data.WellState(row = 5, col = 8)),
            wellEntries = mapOf("Z9" to listOf(entry("Z9 Madde"))),
            tubeNames = mapOf(1 to "Eski Tüp"),
            tubeEntries = mapOf(1 to listOf(entry("Eski")))
        )

        val yeni = labStateKur(
            ExperimentSetupContainer(
                setupType = "MICROPLATE",
                plateType = PlateType.WELL_96,
                wells = mapOf("A1" to WellData("A1"))
            ),
            mevcut = onceki
        )

        assertTrue("seçimler sıfırlanmalı", yeni.selectedWells.isEmpty())
        assertTrue(yeni.selectedTubes.isEmpty())
        assertTrue("önceki düzeneğin kuyusu sızmamalı", yeni.wellStates.keys == setOf("A1"))
        assertTrue("önceki düzeneğin kuyu girişi sızmamalı", yeni.wellEntries.keys == setOf("A1"))
        assertTrue(yeni.wellEntries["A1"].isNullOrEmpty())
        assertTrue("önceki düzeneğin tüp adı sızmamalı", yeni.tubeNames.isEmpty())
        assertTrue(yeni.tubeEntries.isEmpty())
        assertEquals(0, yeni.tubeCount)
    }

    // ── wellEntries (popup içerik listesi) ────────────────────────────────────

    @Test
    fun `microplate icin wellEntries kuyu girislerinden turetilir`() {
        val container = ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = PlateType.WELL_12,
            wells = mapOf(
                "A1" to WellData("A1", java.util.concurrent.CopyOnWriteArrayList(listOf(entry("Boyar", 0.5, "µL")))),
                "B2" to WellData("B2")
            )
        )

        val state = labStateKur(container)

        assertEquals(1, state.wellEntries["A1"]?.size)
        assertEquals("Boyar", state.wellEntries["A1"]?.first()?.substanceName)
        assertEquals(0.5, state.wellEntries["A1"]?.first()?.amount!!, 0.0)
        assertEquals("µL", state.wellEntries["A1"]?.first()?.unit)
        assertTrue("boş kuyucuk giriş listesi boş kalır", state.wellEntries["B2"].isNullOrEmpty())
        // Popup satırları ile doluluk aynı kaynaktan (aynı entry.id):
        assertEquals(
            state.wellStates["A1"]?.substances?.first()?.id,
            state.wellEntries["A1"]?.first()?.id
        )
    }

    @Test
    fun `tuberack icin wellEntries tubeId uzerinden a1 tipi kimlige olur`() {
        val container = ExperimentSetupContainer(
            setupType = "TUBERACK",
            plateType = PlateType.WELL_96,
            tubes = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    WellData("Kontrol-1", java.util.concurrent.CopyOnWriteArrayList(listOf(entry("Etanol", 2.0, "mL")))),
                    WellData("Kontrol-2")
                )
            )
        )

        val state = labStateKur(container)

        assertEquals(1, state.wellEntries["A1"]?.size)
        assertEquals("Etanol", state.wellEntries["A1"]?.first()?.substanceName)
        assertEquals(2.0, state.wellEntries["A1"]?.first()?.amount!!, 0.0)
        assertTrue(state.wellEntries["A2"].isNullOrEmpty())
        assertEquals(state.tubeEntries[1], state.wellEntries["A1"])
    }

    @Test
    fun `bottle icin wellEntries bos kalir`() {
        val container = ExperimentSetupContainer(
            setupType = "BOTTLE",
            volumeMl = 100.0,
            wells = mapOf(
                "BOTTLE_MAIN" to WellData("Ana Şişe", java.util.concurrent.CopyOnWriteArrayList(listOf(entry("Aseton", 5.0, "mL"))))
            )
        )

        val state = labStateKur(container)

        assertTrue("şişe içeriği bottleEntries üzerinden okunur", state.wellEntries.isEmpty())
        assertEquals(1, state.bottleEntries.size)
    }

    // ── Madde 11 — kuyu/satır/sütun etiketleri ───────────────────────────────

    @Test
    fun `microplate icin kuyu adlari yalniz kimlikten farkli olanlardan turetilir`() {
        val container = ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = PlateType.WELL_96,
            wells = mapOf(
                "A1" to WellData("A1"),          // kimlik = varsayılan ad → kullanıcı adı yok
                "B2" to WellData("Kontrol"),     // kullanıcı adı
                "C3" to WellData("")             // boş ad → yok sayılır
            )
        )

        val state = labStateKur(container)

        assertEquals(mapOf("B2" to "Kontrol"), state.wellNames)
    }

    @Test
    fun `satir ve sutun etiketleri containerdan kurulur bosken temizlenir`() {
        val etiketli = ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = PlateType.WELL_96,
            wells = mapOf("A1" to WellData("A1")),
            rowLabels = mapOf("A" to "Örnek", "B" to "Kontrol"),
            colLabels = mapOf("1" to "0 dk")
        )
        val onceki = LabState(
            rowLabels = mapOf("Z" to "Eski"),
            colLabels = mapOf("9" to "Eski"),
            wellNames = mapOf("Z9" to "Eski Kuyu")
        )

        val state = labStateKur(etiketli, onceki)
        assertEquals(mapOf("A" to "Örnek", "B" to "Kontrol"), state.rowLabels)
        assertEquals(mapOf("1" to "0 dk"), state.colLabels)
        assertTrue("önceki düzeneğin kuyu adı sızmamalı", state.wellNames.isEmpty())

        // Etiketsiz düzenekte (null alan) haritalar boşalmalı:
        val etiketsiz = ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = PlateType.WELL_96,
            wells = mapOf("A1" to WellData("A1"))
        )
        val sonrasi = labStateKur(etiketsiz, state)
        assertTrue(sonrasi.rowLabels.isEmpty())
        assertTrue(sonrasi.colLabels.isEmpty())
        assertTrue(sonrasi.wellNames.isEmpty())
    }

    @Test
    fun `tuberack icin kuyu adlari grid kimligine bagli tup adlarindan turetilir`() {
        val container = ExperimentSetupContainer(
            setupType = "TUBERACK",
            plateType = PlateType.WELL_96,
            tubes = java.util.concurrent.CopyOnWriteArrayList(
                listOf(WellData("Tüp 1"), WellData("Kontrol-2"))
            )
        )

        val state = labStateKur(container)

        assertEquals(mapOf("A1" to "Tüp 1", "A2" to "Kontrol-2"), state.wellNames)
    }

    @Test
    fun `olcumler hedefe gore gruplanir ve en yeni once siralanir`() {
        val container = ExperimentSetupContainer(
            setupType = "TUBERACK",
            plateType = PlateType.WELL_96,
            tubes = java.util.concurrent.CopyOnWriteArrayList(listOf(WellData("Tüp 1"))),
            olcumler = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    com.labmate.app.data.OlcumKaydi(hedef = "Tüp 1", ad = "pH", deger = "6.9", tarih = "2026-10-14T10:00:00"),
                    com.labmate.app.data.OlcumKaydi(hedef = "Tüp 1", ad = "pH", deger = "7.4", tarih = "2026-10-15T10:00:00"),
                    com.labmate.app.data.OlcumKaydi(hedef = "A1", ad = "OD", deger = "0.45", tarih = "2026-10-15T09:30:00")
                )
            )
        )

        val state = labStateKur(container)

        assertEquals(setOf("Tüp 1", "A1"), state.olcumler.keys)
        assertEquals(listOf("7.4", "6.9"), state.olcumler["Tüp 1"]!!.map { it.deger })
        assertEquals(listOf("0.45"), state.olcumler["A1"]!!.map { it.deger })
    }

    @Test
    fun `olcum yokken state olcumleri bos ve oncekiler temizlenir`() {
        val olcumlu = ExperimentSetupContainer(
            setupType = "TUBERACK",
            plateType = PlateType.WELL_96,
            tubes = java.util.concurrent.CopyOnWriteArrayList(listOf(WellData("Tüp 1"))),
            olcumler = java.util.concurrent.CopyOnWriteArrayList(
                listOf(com.labmate.app.data.OlcumKaydi(hedef = "Tüp 1", ad = "pH", deger = "7.0", tarih = "2026-10-15T10:00:00"))
            )
        )
        val onceki = labStateKur(olcumlu)
        assertEquals(1, onceki.olcumler.size)

        val bos = ExperimentSetupContainer(
            setupType = "TUBERACK",
            plateType = PlateType.WELL_96,
            tubes = java.util.concurrent.CopyOnWriteArrayList(listOf(WellData("Tüp 1")))
        )
        assertTrue("önceki düzeneğin ölçümü sızmamalı", labStateKur(bos, onceki).olcumler.isEmpty())
    }
}
