package com.labmate.app.data

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList

class LabDefteriTarihTest {

    private val gson = Gson()

    @Test
    fun `coz desteklenen karisik formatlari dogru LocalDateTime nesnesine cevirir`() {
        assertEquals(LocalDateTime.of(2026, 11, 22, 14, 30, 0), LabDefteriTarih.coz("22.11.2026 14:30"))
        assertEquals(LocalDateTime.of(2026, 11, 22, 14, 30, 5), LabDefteriTarih.coz("22.11.2026 14:30:05"))
        assertEquals(LocalDateTime.of(2026, 11, 22, 0, 0, 0), LabDefteriTarih.coz("22.11.2026"))
        assertEquals(LocalDateTime.of(2026, 11, 22, 14, 30, 0), LabDefteriTarih.coz("22/11/2026 14:30"))
        assertEquals(LocalDateTime.of(2026, 11, 22, 0, 0, 0), LabDefteriTarih.coz("22/11/2026"))
        assertEquals(LocalDateTime.of(2026, 11, 22, 14, 30, 5), LabDefteriTarih.coz("2026-11-22 14:30:05"))
        assertEquals(LocalDateTime.of(2026, 11, 22, 14, 30, 5), LabDefteriTarih.coz("2026-11-22T14:30:05.123Z"))
        assertEquals(LocalDateTime.of(2026, 11, 22, 14, 30, 5), LabDefteriTarih.coz("2026-11-22T14:30:05+03:00"))
        assertEquals(LocalDateTime.of(2026, 11, 22, 0, 0, 0), LabDefteriTarih.coz("2026-11-22"))
    }

    @Test
    fun `coz gecersiz veya bos stringlerde null doner`() {
        assertNull(LabDefteriTarih.coz(null))
        assertNull(LabDefteriTarih.coz(""))
        assertNull(LabDefteriTarih.coz("   "))
        assertNull(LabDefteriTarih.coz("gecersiz-tarih"))
    }

    @Test
    fun `normalize karisik formatlari kanonik bicime cevirir`() {
        assertEquals("22.11.2026 14:30:00", LabDefteriTarih.normalize("22.11.2026 14:30"))
        assertEquals("22.11.2026 14:30:00", LabDefteriTarih.normalize("22/11/2026 14:30"))
        assertEquals("22.11.2026 14:30:05", LabDefteriTarih.normalize("2026-11-22T14:30:05.123Z"))
        assertEquals("22.11.2026 00:00:00", LabDefteriTarih.normalize("2026-11-22"))
        assertEquals("gecersiz", LabDefteriTarih.normalize("  gecersiz  "))
        assertEquals("", LabDefteriTarih.normalize(null))
    }

    @Test
    fun `siralaEnYeniUstte notlari en yeni ustte olacak sekilde azalan siralar`() {
        val notlar = listOf(
            NotebookEntry(id = "eski", timestamp = "20.11.2026 08:15", note = "Eski"),
            NotebookEntry(id = "gecersiz", timestamp = "bilinmiyor", note = "Bilinmiyor"),
            NotebookEntry(id = "en-yeni", timestamp = "2026-11-22T14:30:05.123Z", note = "Yeni"),
            NotebookEntry(id = "orta", timestamp = "21/11/2026 12:00", note = "Orta"),
        )

        val sirali = LabDefteriTarih.siralaEnYeniUstte(notlar)

        assertEquals(listOf("en-yeni", "orta", "eski", "gecersiz"), sirali.map { it.id })
    }

    @Test
    fun `project normalize eski karisik labNotebook girdilerini kanonik yapip kronolojik siralar`() {
        val proje = Project(
            id = "p-tarih",
            ad = "Tarih Test",
            labNotebook = CopyOnWriteArrayList(
                listOf(
                    NotebookEntry(id = "n3", timestamp = "2026-11-22T14:30:05.123Z", note = "Üçüncü"),
                    NotebookEntry(id = "n1", timestamp = "20.11.2026 08:15", note = "Birinci"),
                    NotebookEntry(id = "n2", timestamp = "21/11/2026 12:00", note = "İkinci"),
                )
            ),
        )

        proje.normalize()

        assertEquals(listOf("n1", "n2", "n3"), proje.labNotebook.map { it.id })
        assertEquals(
            listOf("20.11.2026 08:15:00", "21.11.2026 12:00:00", "22.11.2026 14:30:05"),
            proje.labNotebook.map { it.timestamp },
        )
    }

    @Test
    fun `desktopBridge preParseNormalize ve applyDesktopWriteBridges tarih ve timestamp alanlarini kanonik aktarir`() {
        val hamJson = """
            {
              "id": "p-bridge-tarih",
              "ad": "Bridge Tarih",
              "lab_defteri": [
                {
                  "id": "n-tr",
                  "tarih": "22.11.2026 14:30",
                  "icerik": "TR noktalı not"
                },
                {
                  "id": "n-iso",
                  "timestamp": "21/11/2026 09:15",
                  "icerik": "Slashlı not"
                }
              ]
            }
        """.trimIndent()

        val tree = JsonParser.parseString(hamJson).asJsonObject
        DesktopBridge.preParseNormalize(tree)

        val okunanArr = tree.getAsJsonArray("lab_defteri")
        assertEquals("22.11.2026 14:30:00", okunanArr[0].asJsonObject.get("tarih").asString)
        assertEquals("22.11.2026 14:30:00", okunanArr[0].asJsonObject.get("timestamp").asString)
        assertEquals("21.11.2026 09:15:00", okunanArr[1].asJsonObject.get("timestamp").asString)

        val project = gson.fromJson(tree, Project::class.java).normalize()
        assertEquals(listOf("n-iso", "n-tr"), project.labNotebook.map { it.id })
        assertEquals(listOf("21.11.2026 09:15:00", "22.11.2026 14:30:00"), project.labNotebook.map { it.timestamp })

        val serialized = gson.toJsonTree(project).asJsonObject
        DesktopBridge.applyDesktopWriteBridges(serialized)
        val yazilanArr = serialized.getAsJsonArray("lab_defteri")
        assertEquals("21.11.2026 09:15:00", yazilanArr[0].asJsonObject.get("tarih").asString)
        assertEquals("21.11.2026 09:15:00", yazilanArr[0].asJsonObject.get("timestamp").asString)
        assertEquals("22.11.2026 14:30:00", yazilanArr[1].asJsonObject.get("tarih").asString)
        assertEquals("22.11.2026 14:30:00", yazilanArr[1].asJsonObject.get("timestamp").asString)
    }
}
