package com.labmate.app.data

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Faz 23 — WellData yeniden adlandırma (`val`→`var`) Gson round-trip doğrulaması.
 * JSON alan adı ("name") ve eski kayıtlarla geriye uyumluluk korunur.
 */
class WellDataRenameRoundTripTest {

    private val gson = Gson()

    private fun entry(ad: String) = WellEntry(
        id = "e-$ad", timestamp = "01.01.2026 10:00", addedBy = "TestCihaz",
        type = WellEntryType.MEASUREMENT, substanceName = ad, amount = 1.0, unit = "mL"
    )

    @Test
    fun `rename sonrasi gson roundtrip adi korur`() {
        val tube = WellData(
            name = "Tüp 1",
            entries = java.util.concurrent.CopyOnWriteArrayList(listOf(entry("Etanol")))
        )
        tube.name = "Kontrol-A" // Faz 23: yeniden adlandırma (var)

        val json = gson.toJson(tube)
        val geri = gson.fromJson(json, WellData::class.java)

        assertEquals("Kontrol-A", geri.name)
        assertEquals(1, geri.entries.size)
        assertEquals("Etanol", geri.entries[0].substanceName)
    }

    @Test
    fun `eski json kayitlari substance_type olmadan okunur`() {
        // Eski sürümlerde substance_type alanı yoktu → null (default).
        val eskiJson = """{"name":"Tüp 2","entries":[{"id":"e1","timestamp":"01.01.2026 10:00","added_by":"Cihaz","type":"MEASUREMENT","substance_name":"Su","amount":2.0,"unit":"mL"}]}"""
        val okunan = gson.fromJson(eskiJson, WellData::class.java)
        assertEquals("Tüp 2", okunan.name)
        assertEquals(null, okunan.entries[0].substanceType)
    }

    @Test
    fun `substance_type alanli yeni kayit roundtrip olur`() {
        val tube = WellData(
            name = "BOTTLE_MAIN",
            entries = java.util.concurrent.CopyOnWriteArrayList(
                listOf(entry("Agar").copy(substanceType = SubstanceType.SOLID))
            )
        )
        val geri = gson.fromJson(gson.toJson(tube), WellData::class.java)
        assertEquals(SubstanceType.SOLID, geri.entries[0].substanceType)
    }
}
