package com.labmate.app.data

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Madde 5 — Ölçüm kaydı veri modeli: Gson round-trip, eski JSON uyumluluğu
 * (`olcumler` yok → null) ve copy-on-write container sözleşmesi.
 */
class OlcumKaydiTest {

    private val gson = Gson()

    @Test
    fun `olcum kaydi gson roundtrip kayipsiz doner`() {
        val kayit = OlcumKaydi(
            hedef = "Tüp 1",
            ad = "pH",
            deger = "7.2",
            birim = "",
            tarih = "2026-10-15T10:30:00",
            prosedurId = "proc-1",
            adim = 3
        )

        val geri = gson.fromJson(gson.toJson(kayit), OlcumKaydi::class.java)

        assertEquals(kayit.id, geri.id)
        assertEquals("Tüp 1", geri.hedef)
        assertEquals("pH", geri.ad)
        assertEquals("7.2", geri.deger)
        assertEquals("", geri.birim)
        assertEquals("2026-10-15T10:30:00", geri.tarih)
        assertEquals("proc-1", geri.prosedurId)
        assertEquals(3, geri.adim)
    }

    @Test
    fun `kuyu kimlikli ve serbest birimli kayit roundtrip olur`() {
        val kayit = OlcumKaydi(
            hedef = "A1",
            ad = "OD",
            deger = "0,45",
            birim = "birim yok",
            tarih = "2026-10-15T11:00:00"
        )

        val geri = gson.fromJson(gson.toJson(kayit), OlcumKaydi::class.java)

        assertEquals("A1", geri.hedef)
        assertEquals("0,45", geri.deger)
        assertEquals("birim yok", geri.birim)
        assertNull(geri.prosedurId)
        assertNull(geri.adim)
    }

    @Test
    fun `container olcumler alanli roundtrip olur`() {
        val container = ExperimentSetupContainer(
            setupType = "TUBERACK",
            tubes = java.util.concurrent.CopyOnWriteArrayList(listOf(WellData("Tüp 1"))),
            olcumler = java.util.concurrent.CopyOnWriteArrayList(
                listOf(
                    OlcumKaydi(hedef = "Tüp 1", ad = "pH", deger = "7.2", tarih = "2026-10-15T10:00:00"),
                    OlcumKaydi(hedef = "Tüp 1", ad = "OD", deger = "0.45", tarih = "2026-10-15T10:05:00")
                )
            )
        )

        val geri = gson.fromJson(gson.toJson(container), ExperimentSetupContainer::class.java)

        assertEquals(2, geri.olcumler?.size)
        assertEquals("pH", geri.olcumler?.get(0)?.ad)
        assertEquals("OD", geri.olcumler?.get(1)?.ad)
        assertEquals("Tüp 1", geri.olcumler?.get(0)?.hedef)
        assertEquals("Tüp 1", geri.tubes?.get(0)?.name)
    }

    @Test
    fun `eski container json olcumler alani olmadan okunur`() {
        val eskiJson =
            """{"id":"c1","setup_type":"TUBERACK","plate_type":null,"wells":null,"tubes":[{"name":"Tüp 1","entries":[]}],"volume_ml":null,"row_labels":null,"col_labels":null}"""

        val okunan = gson.fromJson(eskiJson, ExperimentSetupContainer::class.java)

        assertEquals("TUBERACK", okunan.setupType)
        assertEquals("Tüp 1", okunan.tubes?.get(0)?.name)
        assertNull(okunan.olcumler)
    }

    @Test
    fun `olcumler alani bos container jsoninda uretilmez`() {
        val container = ExperimentSetupContainer(setupType = "BOTTLE", wells = mutableMapOf("BOTTLE_MAIN" to WellData("BOTTLE_MAIN")))

        val json = gson.toJson(container)

        assertFalse(json.contains("olcumler"))
        assertNull(gson.fromJson(json, ExperimentSetupContainer::class.java).olcumler)
    }

    @Test
    fun `copy-on-write ile eski liste degistirilmez`() {
        val mevcut = java.util.concurrent.CopyOnWriteArrayList(
            listOf(OlcumKaydi(hedef = "A1", ad = "pH", deger = "7.0", tarih = "2026-10-15T09:00:00"))
        )
        val container = ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = PlateType.WELL_96,
            wells = mutableMapOf(),
            olcumler = mevcut
        )

        val yeniKayit = OlcumKaydi(hedef = "A1", ad = "pH", deger = "7.4", tarih = "2026-10-15T10:00:00")
        val guncel = container.copy(
            olcumler = java.util.concurrent.CopyOnWriteArrayList<OlcumKaydi>(mevcut).apply { add(yeniKayit) }
        )

        assertEquals(1, container.olcumler?.size)
        assertEquals(1, mevcut.size)
        assertEquals(2, guncel.olcumler?.size)
        assertTrue(container !== guncel)
    }
}
