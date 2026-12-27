package com.labmate.app.data

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ExperimentSetupContainer` için `location`/`konum` ve
 * `incubation_conditions`/`inkubasyon_kosullari` Gson round-trip doğrulaması.
 */
class ExperimentSetupMetadataRoundTripTest {

    private val gson = Gson()

    @Test
    fun `location ve incubationConditions snake_case anahtarlarla roundtrip olur`() {
        val kaynak = ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = PlateType.WELL_96,
            wells = mapOf("A1" to WellData("A1")),
            location = "İnkübatör B2 - Raf 3",
            incubationConditions = "37°C, %5 CO2, 24 saat"
        )

        val json = gson.toJson(kaynak)
        assertTrue(json.contains("\"location\""))
        assertTrue(json.contains("\"incubation_conditions\""))
        assertFalse(json.contains("\"konum\""))
        assertFalse(json.contains("\"inkubasyon_kosullari\""))

        val geri = gson.fromJson(json, ExperimentSetupContainer::class.java)
        assertEquals("İnkübatör B2 - Raf 3", geri.location)
        assertEquals("37°C, %5 CO2, 24 saat", geri.incubationConditions)
    }

    @Test
    fun `konum ve inkubasyon_kosullari alternate anahtarlari okunur`() {
        val json = """
            {
              "setup_type": "PETRI",
              "konum": "Soğuk Oda +4°C",
              "inkubasyon_kosullari": "30°C aerobik, 48 saat"
            }
        """.trimIndent()

        val geri = gson.fromJson(json, ExperimentSetupContainer::class.java)
        assertEquals("Soğuk Oda +4°C", geri.location)
        assertEquals("30°C aerobik, 48 saat", geri.incubationConditions)
    }

    @Test
    fun `eski kayitlarda alanlar null varsayilan ile geri donuk uyumludur`() {
        val eskiJson = """{"setup_type":"TUBERACK","tubes":[]}"""
        val geri = gson.fromJson(eskiJson, ExperimentSetupContainer::class.java)
        assertNull(geri.location)
        assertNull(geri.incubationConditions)

        val yazilan = gson.toJson(
            ExperimentSetupContainer(setupType = "TUBERACK")
        )
        assertFalse(yazilan.contains("\"location\""))
        assertFalse(yazilan.contains("\"incubation_conditions\""))
    }
}
