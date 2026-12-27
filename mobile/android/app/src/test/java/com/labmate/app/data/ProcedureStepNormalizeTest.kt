package com.labmate.app.data

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Test

class ProcedureStepNormalizeTest {

    private val gson = Gson()

    @Test
    fun `eksik action alani ile deserialize edilen adim project normalize sonrasi copy ile cokmez`() {
        val json = """
            {
              "name": "Test Projesi",
              "procedures": [
                {
                  "ad": "Prosedür 1",
                  "protocol_steps": [
                    {
                      "type": "WAIT",
                      "duration_seconds": 60,
                      "description": "İnkübasyon"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val project = gson.fromJson(json, Project::class.java)
        project.normalize()

        val step = project.procedures[0].protocolSteps[0]
        assertEquals("WAIT", step.type)
        assertEquals("", step.action)
        assertEquals(60, step.durationSeconds)
        assertEquals("İnkübasyon", step.description)

        val updatedDescription = step.copy(description = "Güncel")
        assertEquals("Güncel", updatedDescription.description)
        assertEquals("", updatedDescription.action)

        val updatedCompleted = step.copy(completedAt = "17:55:00")
        assertEquals("17:55:00", updatedCompleted.completedAt)
        assertEquals("", updatedCompleted.action)
    }

    @Test
    fun `null type action ve description alanlari project normalize sonrasi guvenli varsayilanlara doner`() {
        val json = """
            {
              "name": "Null Alan Testi",
              "procedures": [
                {
                  "ad": "Prosedür",
                  "protocol_steps": [
                    {
                      "type": null,
                      "action": null,
                      "description": null
                    }
                  ]
                }
              ],
              "lab_notebook": [
                {
                  "note": "Kayıt",
                  "protocol": [
                    {
                      "type": null,
                      "action": null,
                      "description": null
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val project = gson.fromJson(json, Project::class.java)
        project.normalize()

        val procStep = project.procedures[0].protocolSteps[0]
        assertEquals("ACTION", procStep.type)
        assertEquals("", procStep.action)
        assertEquals("", procStep.description)
        val copiedProcStep = procStep.copy(action = "Karıştır")
        assertEquals("Karıştır", copiedProcStep.action)
        assertEquals("ACTION", copiedProcStep.type)

        val notebookStep = project.labNotebook[0].protocol[0]
        assertEquals("ACTION", notebookStep.type)
        assertEquals("", notebookStep.action)
        assertEquals("", notebookStep.description)
        val copiedNotebookStep = notebookStep.copy(description = "Tamamlandı")
        assertEquals("Tamamlandı", copiedNotebookStep.description)
        assertEquals("ACTION", copiedNotebookStep.type)
    }

    @Test
    fun `procedureStep normalize alanlari korur ve null liste elemanlari filtrelenir`() {
        val rawStepJson = """
            {
              "type": null,
              "action": null,
              "description": null,
              "duration_seconds": 120,
              "substance_name": "Etanol",
              "substance_type": "LIQUID",
              "amount": "5 mL",
              "measured_value": "7.4",
              "unit": "pH",
              "completed_at": "12:30:00"
            }
        """.trimIndent()

        val deserialized = gson.fromJson(rawStepJson, ProcedureStep::class.java)
        val normalized = deserialized.normalize()

        assertEquals("ACTION", normalized.type)
        assertEquals("", normalized.action)
        assertEquals("", normalized.description)
        assertEquals(120, normalized.durationSeconds)
        assertEquals("Etanol", normalized.substanceName)
        assertEquals(SubstanceType.LIQUID, normalized.substanceType)
        assertEquals("5 mL", normalized.amount)
        assertEquals("7.4", normalized.measuredValue)
        assertEquals("pH", normalized.unit)
        assertEquals("12:30:00", normalized.completedAt)

        val listWithNullsJson = """
            {
              "name": "Null Eleman Filtre Testi",
              "procedures": [
                {
                  "ad": "Prosedür",
                  "protocol_steps": [
                    null,
                    {"type": "WAIT", "duration_seconds": 30, "description": "Bekle"},
                    null
                  ]
                }
              ],
              "lab_notebook": [
                {
                  "note": "Kayıt",
                  "protocol": [
                    null,
                    {"type": "MEASUREMENT", "measured_value": "25.0", "unit": "°C"}
                  ]
                }
              ]
            }
        """.trimIndent()

        val project = gson.fromJson(listWithNullsJson, Project::class.java)
        project.normalize()

        assertEquals(1, project.procedures[0].protocolSteps.size)
        assertEquals("WAIT", project.procedures[0].protocolSteps[0].type)
        assertEquals("", project.procedures[0].protocolSteps[0].action)
        assertEquals(30, project.procedures[0].protocolSteps[0].durationSeconds)

        assertEquals(1, project.labNotebook[0].protocol.size)
        assertEquals("MEASUREMENT", project.labNotebook[0].protocol[0].type)
        assertEquals("", project.labNotebook[0].protocol[0].action)
        assertEquals("", project.labNotebook[0].protocol[0].description)
        assertEquals("25.0", project.labNotebook[0].protocol[0].measuredValue)
        assertEquals("°C", project.labNotebook[0].protocol[0].unit)
    }
}
