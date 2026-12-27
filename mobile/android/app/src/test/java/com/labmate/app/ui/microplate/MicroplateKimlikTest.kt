package com.labmate.app.ui.microplate

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Madde 10 — mikroplaka kimliği sözleşmesi.
 *
 * Kuyu kimlikleri `LabState.wellStates`/`wellEntries` anahtarlarıyla BİREBİR aynı
 * olmalıdır: dolgusuz sütun rakamı (`"A1"`, `"H12"`). Daha önceki `padStart(2, '0')`
 * biçimi (`"A01"`) LabState'e hiçbir kuyunun doluluğunu taşımıyordu.
 */
class MicroplateKimlikTest {

    private fun idler(format: PlateFormat) = format.generateEmptyWells().map { it.id }

    @Test
    fun `generateEmptyWells tum formatlarda dolgusuz kimlik uretir`() {
        assertEquals(12, idler(PlateFormat.PLATE_12).size)
        assertEquals(listOf("A1", "A2", "A3", "A4"), idler(PlateFormat.PLATE_12).subList(0, 4))
        assertTrue(idler(PlateFormat.PLATE_12).contains("C4"))

        assertEquals(24, idler(PlateFormat.PLATE_24).size)
        assertTrue(idler(PlateFormat.PLATE_24).contains("D6"))

        assertEquals(48, idler(PlateFormat.PLATE_48).size)
        assertTrue(idler(PlateFormat.PLATE_48).contains("F8"))

        val uctruk = idler(PlateFormat.PLATE_96)
        assertEquals(96, uctruk.size)
        assertTrue(uctruk.contains("A1"))
        assertTrue(uctruk.contains("H12"))
        assertTrue("dolgulu sütun rakamı üretilmemeli", uctruk.none { it.length > 2 && it[1] == '0' })
        assertFalse("A01 gibi eski kimlik olmamalı", uctruk.contains("A01"))
    }

    @Test
    fun `kimlikler LabState anahtari bicimindedir`() {
        // labStateKur / WellData anahtarı: harf + dolgusuz sayı.
        for (format in PlateFormat.values()) {
            for (well in format.generateEmptyWells()) {
                assertEquals(well.row.toString() + well.col, well.id)
                assertEquals(well.id, wellAtId(format, well.row, well.col))
            }
        }
    }

    private fun wellAtId(format: PlateFormat, row: Char, col: Int): String? =
        format.generateEmptyWells().find { it.row == row && it.col == col }?.id

    @Test
    fun `ornek veri dolu kuyulara gercek kimlikle yazilir`() {
        val vm = MicroplateViewModel(SavedStateHandle())
        val wells = vm.uiState.value.wells

        // Örnek veri "A1" anahtarını günceller → doluluk görünür olmalı.
        val a1 = wells.first { it.row == 'A' && it.col == 1 }
        assertEquals("A1", a1.id)
        assertEquals("CTL", a1.label)
        assertTrue("A1 örnek veriyle dolu olmalı", a1.contentStyle == WellContentStyle.FILLED_BLUE)
    }

    @Test
    fun `selectRow satirin tum kuyularini secer`() {
        val vm = MicroplateViewModel(SavedStateHandle())
        vm.clearSelection()
        vm.selectRow('A')

        val secim = vm.uiState.value.multiSelectedIds
        assertEquals((1..12).map { "A$it" }.toSet(), secim)
        assertTrue(vm.uiState.value.wells.filter { it.row == 'A' }.all { it.isSelected })
        assertTrue(vm.uiState.value.wells.filter { it.row != 'A' }.none { it.isSelected })

        // İkinci çağrı: satır zaten seçili → seçime eklenir (çıkarma yapmaz),
        // temizleme clearSelection ile yapılır.
        vm.selectRow('B')
        assertEquals(24, vm.uiState.value.multiSelectedIds.size)
        vm.clearSelection()
        assertTrue(vm.uiState.value.multiSelectedIds.isEmpty())
    }

    @Test
    fun `selectCol sutunun tum kuyularini secer`() {
        val vm = MicroplateViewModel(SavedStateHandle())
        vm.clearSelection()
        vm.selectCol(12)

        val secim = vm.uiState.value.multiSelectedIds
        assertEquals(('A'..'H').map { "${it}12" }.toSet(), secim)
        assertTrue(vm.uiState.value.wells.filter { it.col == 12 }.all { it.isSelected })
        assertTrue(vm.uiState.value.wells.filter { it.col != 12 }.none { it.isSelected })
    }
}
