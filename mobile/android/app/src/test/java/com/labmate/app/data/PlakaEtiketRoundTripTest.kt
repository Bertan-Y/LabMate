package com.labmate.app.data

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Madde 11 — `row_labels`/`col_labels` Gson round-trip doğrulaması.
 *
 * - JSON anahtarı masaüstünün yazdığı `row_labels`/`col_labels` (snake_case),
 * - `alternate` ile eski/camelCase (`rowLabels`) kayıtlar da okunur,
 * - alan `null` iken Gson yazmaz → eski dosyaların içeriği/parite testleri değişmez.
 */
class PlakaEtiketRoundTripTest {

    private val gson = Gson()

    private fun container(
        rowLabels: Map<String, String>? = null,
        colLabels: Map<String, String>? = null
    ) = ExperimentSetupContainer(
        setupType = "MICROPLATE",
        plateType = PlateType.WELL_96,
        wells = mapOf("A1" to WellData("A1")),
        rowLabels = rowLabels,
        colLabels = colLabels
    )

    @Test
    fun `etiketler roundtrip olur`() {
        val geri = gson.fromJson(
            gson.toJson(container(rowLabels = mapOf("A" to "Örnek"), colLabels = mapOf("1" to "0 dk"))),
            ExperimentSetupContainer::class.java
        )
        assertEquals(mapOf("A" to "Örnek"), geri.rowLabels)
        assertEquals(mapOf("1" to "0 dk"), geri.colLabels)
        assertEquals("A1", geri.wells!!["A1"]!!.name)
    }

    @Test
    fun `json anahtari snake_case tir`() {
        val json = gson.toJson(container(rowLabels = mapOf("A" to "Örnek"), colLabels = mapOf("1" to "0 dk")))
        assertTrue(json.contains("\"row_labels\""))
        assertTrue(json.contains("\"col_labels\""))
        assertFalse("camelCase anahtar üretilmemeli", json.contains("\"rowLabels\""))
        assertFalse(json.contains("\"colLabels\""))
    }

    @Test
    fun `camelCase eski anahtarlar da okunur alternate ile`() {
        val json = """{"setup_type":"MICROPLATE","rowLabels":{"B":"Kontrol"},"colLabels":{"3":"Sağ"}}"""
        val geri = gson.fromJson(json, ExperimentSetupContainer::class.java)
        assertEquals(mapOf("B" to "Kontrol"), geri.rowLabels)
        assertEquals(mapOf("3" to "Sağ"), geri.colLabels)
    }

    @Test
    fun `etiketsiz containerda alanlar null kalir ve json a degmez`() {
        val geri = gson.fromJson(gson.toJson(container()), ExperimentSetupContainer::class.java)
        assertNull(geri.rowLabels)
        assertNull(geri.colLabels)

        val json = gson.toJson(container())
        assertFalse(json.contains("row_labels"))
        assertFalse(json.contains("col_labels"))
    }
}
