package com.labmate.app.data

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ProcedureStepOlcumRoundTripTest {

    private val gson = Gson()

    @Test
    fun `olcum adimi alanlari gson roundtrip olur`() {
        val adim = ProcedureStep(
            type = "MEASUREMENT",
            description = "Sıcaklık ölç",
            measuredValue = "25.4",
            unit = "°C"
        )

        val geri = gson.fromJson(gson.toJson(adim), ProcedureStep::class.java)

        assertEquals("MEASUREMENT", geri.type)
        assertEquals("Sıcaklık ölç", geri.description)
        assertEquals("25.4", geri.measuredValue)
        assertEquals("°C", geri.unit)
        assertEquals(0, geri.durationSeconds)
        assertEquals("", geri.action)
    }

    @Test
    fun `eski json olcum alanlari olmadan okunur`() {
        val eskiJson = """{"type":"WAIT","action":"","duration_seconds":300,"description":"İnkübasyon","completed_at":null,"substance_name":null,"substance_type":null,"amount":null}"""

        val okunan = gson.fromJson(eskiJson, ProcedureStep::class.java)

        assertEquals("WAIT", okunan.type)
        assertEquals(300, okunan.durationSeconds)
        assertEquals("İnkübasyon", okunan.description)
        assertNull(okunan.measuredValue)
        assertNull(okunan.unit)
    }

    @Test
    fun `olcum alanlari eski adim json unda uretilmez`() {
        val adim = ProcedureStep(type = "ACTION", action = "Karıştır")

        val json = gson.toJson(adim)

        assertFalse(json.contains("measured_value"))
        assertFalse(json.contains("unit"))

        val geri = gson.fromJson(json, ProcedureStep::class.java)
        assertEquals("Karıştır", geri.action)
        assertNull(geri.measuredValue)
        assertNull(geri.unit)
    }

    @Test
    fun `olcum adimi prosedur protocolSteps listesinde kayipsiz doner`() {
        val proc = Procedure(
            ad = "Faz 24 Testi",
            protocolSteps = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    ProcedureStep(type = "ACTION", action = "Sterilize et"),
                    ProcedureStep(
                        type = "MEASUREMENT",
                        description = "pH ölç",
                        measuredValue = "7.2",
                        unit = "pH"
                    ),
                    ProcedureStep(type = "WAIT", durationSeconds = 5415, description = "İnkübasyon")
                )
            )
        )

        val geri = gson.fromJson(gson.toJson(proc), Procedure::class.java)

        assertEquals(3, geri.protocolSteps.size)
        assertEquals("ACTION", geri.protocolSteps[0].type)
        assertEquals("MEASUREMENT", geri.protocolSteps[1].type)
        assertEquals("pH ölç", geri.protocolSteps[1].description)
        assertEquals("7.2", geri.protocolSteps[1].measuredValue)
        assertEquals("pH", geri.protocolSteps[1].unit)
        assertEquals(5415, geri.protocolSteps[2].durationSeconds)
        assertNull(geri.protocolSteps[0].measuredValue)
        assertNull(geri.protocolSteps[2].measuredValue)
    }

    @Test
    fun `deger ve birim istegine bagli bos birakilabilir`() {
        val sadeceAciklama = ProcedureStep(type = "MEASUREMENT", description = "Renk gözlemi")

        val geri = gson.fromJson(gson.toJson(sadeceAciklama), ProcedureStep::class.java)

        assertEquals("Renk gözlemi", geri.description)
        assertNull(geri.measuredValue)
        assertNull(geri.unit)
    }
}
