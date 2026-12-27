package com.labmate.app.data

import com.labmate.app.logic.InventoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EnvanterKayitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        val envRoot = tempFolder.newFolder("envanter")
        InventoryStore.setEnvRootForTests(envRoot)
    }

    @Test
    fun `labKayitlari yalnizca KAPSAM_LAB kayitlarini dondurur proje kayitlarini icermez`() {
        InventoryStore.ekle(
            mapOf("ad" to "Lab Etanol", "miktar" to 500.0, "birim" to "mL", "kapsam" to InventoryStore.KAPSAM_LAB),
            InventoryStore.KAPSAM_LAB
        )
        InventoryStore.ekle(
            mapOf("ad" to "Proje A Primer", "miktar" to 10.0, "birim" to "uL", "kapsam" to InventoryStore.KAPSAM_PROJE),
            "proje_a"
        )
        InventoryStore.ekle(
            mapOf("ad" to "Proje B Enzim", "miktar" to 5.0, "birim" to "mL", "kapsam" to InventoryStore.KAPSAM_PROJE),
            "proje_b"
        )

        val labSonuc = EnvanterKayit.labKayitlari()

        assertEquals(1, labSonuc.size)
        assertEquals("Lab Etanol", labSonuc[0].ad)
        assertTrue(labSonuc.all { it.kapsam == InventoryStore.KAPSAM_LAB })
    }

    @Test
    fun `projeKayitlari yalnizca ilgili proje kayitlarini dondurur lab veya diger projeleri icermez`() {
        val labKayit = InventoryStore.ekle(
            mapOf("ad" to "Lab Aseton", "miktar" to 1000.0, "birim" to "mL", "kapsam" to InventoryStore.KAPSAM_LAB),
            InventoryStore.KAPSAM_LAB
        )
        // Lab kaydini proje_a'ya baglasak bile projeKayitlari icinde cikmamali
        InventoryStore.bagla(labKayit["eid"].toString(), "proje_a")

        InventoryStore.ekle(
            mapOf("ad" to "Proje A Tampon", "miktar" to 250.0, "birim" to "mL", "kapsam" to InventoryStore.KAPSAM_PROJE),
            "proje_a"
        )
        val baskaProjeKayit = InventoryStore.ekle(
            mapOf("ad" to "Proje B Tampon", "miktar" to 100.0, "birim" to "mL", "kapsam" to InventoryStore.KAPSAM_PROJE),
            "proje_b"
        )
        // Proje B kaydinin bagli_projeler listesinde proje_a yoksa proje_a'da gorunmemeli
        assertEquals(emptyList<String>(), baskaProjeKayit["bagli_projeler"])

        val projeASonuc = EnvanterKayit.projeKayitlari("proje_a")

        assertEquals(1, projeASonuc.size)
        assertEquals("Proje A Tampon", projeASonuc[0].ad)
        assertTrue(projeASonuc.all { it.kapsam == InventoryStore.KAPSAM_PROJE })
    }

    @Test
    fun `projeKayitlari bos veya bosluk projePid icin bos liste dondurur`() {
        InventoryStore.ekle(
            mapOf("ad" to "Lab Metanol", "miktar" to 500.0, "birim" to "mL", "kapsam" to InventoryStore.KAPSAM_LAB),
            InventoryStore.KAPSAM_LAB
        )
        InventoryStore.ekle(
            mapOf("ad" to "Proje A Kit", "miktar" to 2.0, "birim" to "adet", "kapsam" to InventoryStore.KAPSAM_PROJE),
            "proje_a"
        )

        assertTrue(EnvanterKayit.projeKayitlari("").isEmpty())
        assertTrue(EnvanterKayit.projeKayitlari("   ").isEmpty())
    }

    @Test
    fun `gorunurOlanlar prosedur secimi icin hem lab hem de ilgili proje kayitlarini icerir`() {
        InventoryStore.ekle(
            mapOf("ad" to "Lab Su", "miktar" to 2000.0, "birim" to "mL", "kapsam" to InventoryStore.KAPSAM_LAB),
            InventoryStore.KAPSAM_LAB
        )
        InventoryStore.ekle(
            mapOf("ad" to "Proje A Reaktif", "miktar" to 50.0, "birim" to "mL", "kapsam" to InventoryStore.KAPSAM_PROJE),
            "proje_a"
        )
        InventoryStore.ekle(
            mapOf("ad" to "Proje B Reaktif", "miktar" to 50.0, "birim" to "mL", "kapsam" to InventoryStore.KAPSAM_PROJE),
            "proje_b"
        )

        val gorunur = EnvanterKayit.gorunurOlanlar("proje_a")
        val adlar = gorunur.map { it.ad }.toSet()

        assertEquals(setOf("Lab Su", "Proje A Reaktif"), adlar)
    }
}
