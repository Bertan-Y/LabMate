package com.labmate.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Şema paritesi — Faz 20 (FD-2).
 *
 * Masaustu `ekle()` 16 anahtari (`core/envanter_store.py:420-437`) ile
 * Android `InventoryStore.ekle()/guncelle()` ayni anahtar uretir; dosyaya
 * **herhangi bir sekilde** girmis bilinmeyen alanlar guncelleme sonrasi da
 * sag kalmalidir (`guncelle` kaydi dosyadan okuyup uzerinde degisiklik yapar,
 * `dosyayaYaz` `kaynak` disindaki tum anahtarlari yazar).
 *
 * Yazim bicimi: `{"kayitlar": [...]}`, indent=2, `kaynak` yazilmaz,
 * NaN/Infinity **uretilmez** (masaustu `json.dump(..., allow_nan=False)`).
 */
class EnvanterSemaPariteTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** Masaustu `ekle()` urettigi 16 anahtar (`envanter_store.py:420-437`). */
    private val masaustu16 = listOf(
        "eid", "ad", "miktar", "birim", "skt", "saklama_kosulu", "lokasyon",
        "uyari_esigi", "notlar", "tarih", "kapsam", "sahip", "proje_ids",
        "bagli_projeler", "olusturma", "guncelleme",
    )

    /** Dosyaya diger yollardan girmis, modelde olmayan 6 ek alan. */
    private val bilinmeyen6 = listOf(
        "parti_no", "uretici", "barkod", "sicaklik_araligi", "teslimat_notu", "yerel_etiket",
    )

    @Before
    fun setUp() {
        InventoryStore.setEnvRootForTests(tempFolder.newFolder("envanter"))
    }

    private fun masaustuKaydi(): LinkedHashMap<String, Any?> = linkedMapOf(
        "eid" to "a".repeat(32),
        "ad" to "Metanol",
        "miktar" to 250.0,
        "birim" to "mL",
        "skt" to "2027-01-01",
        "saklama_kosulu" to "Oda sıcaklığı",
        "lokasyon" to "Dolap A",
        "uyari_esigi" to 25.0,
        "notlar" to "Çözücü — analitik saflıkta",
        "tarih" to "2026-09-26",
        "kapsam" to "lab",
        "sahip" to "dr. Yılmaz",
        "proje_ids" to emptyList<String>(),
        "bagli_projeler" to listOf("p1"),
        "olusturma" to "2026-09-26T10:03:11",
        "guncelleme" to "2026-09-26T10:03:11",
        "parti_no" to "LOT-42",
        "uretici" to "Sigma-Aldrich",
        "barkod" to "8901234567890",
        "sicaklik_araligi" to "15-25C",
        "teslimat_notu" to "Soğuk zincir",
        "yerel_etiket" to "Buzdolabı-2",
    )

    // ── Round-trip: 16 + bilinmeyen 6 ────────────────────────────────────────

    @Test
    fun `masaustu 16 alanli kayit guncellenince bilinmeyen 6 alan da sag kalir`() {
        val kayit = masaustuKaydi()
        val yol = InventoryStore.hedefYolu("lab")
        InventoryStore.dosyayaYaz(yol, listOf(kayit))

        assertEquals(22, InventoryStore.dosyadanOku(yol).single().size)

        val guncel = InventoryStore.guncelle("a".repeat(32), mapOf("miktar" to 120.0), "lab")
        val son = InventoryStore.dosyadanOku(yol).single()

        assertEquals(120.0, son["miktar"] as Double, 0.0)
        assertTrue(
            "Masaustu 16 anahtarinin tamami kalmali",
            masaustu16.toSet().all { it in son.keys },
        )
        for (alan in bilinmeyen6) {
            assertEquals("Bilinmeyen alan sag kalmali: $alan", kayit[alan], son[alan])
            assertEquals("guncelle donusu de bilinmeyeni tasimali: $alan", kayit[alan], guncel[alan])
        }
        assertEquals("Anahtar seti birebir ayni olmali", kayit.keys, son.keys)
        // `kaynak` yazilmaz (masaustu `:217-219`)
        assertFalse(son.containsKey("kaynak"))
    }

    @Test
    fun `ekle urettigi anahtar seti masaustu 16 anahtariyla birebir aynidir`() {
        val kayit = InventoryStore.ekle(
            mapOf("ad" to "Aseton", "miktar" to 1.5, "birim" to "L", "uyari_esigi" to 0.25),
            "lab",
        )
        assertEquals(masaustu16, kayit.keys.toList())
        assertEquals("lab", kayit["kapsam"])
        assertEquals(32, (kayit["eid"] as String).length)
    }

    @Test
    fun `proje hedefe eklenen kayit da ayni 16 anahtari tasir`() {
        val kayit = InventoryStore.ekle(
            mapOf("ad" to "Süzme kağıdı", "miktar" to 10.0, "birim" to "adet"),
            "p1",
        )
        assertEquals(masaustu16, kayit.keys.toList())
        assertEquals("proje", kayit["kapsam"])
        assertEquals(listOf("p1"), kayit["proje_ids"])
    }

    // ── Yazim bicimi ─────────────────────────────────────────────────────────

    @Test
    fun `yazim formati kayitlar anahtarli tr metin ve cift hassasiyet korur`() {
        val yol = InventoryStore.hedefYolu("lab")
        InventoryStore.dosyayaYaz(
            yol,
            listOf(
                linkedMapOf(
                    "eid" to "d".repeat(32),
                    "ad" to "Çözücü (Metanol) — %99,8",
                    "miktar" to 12.5,
                    "birim" to "mL",
                    "uyari_esigi" to 0.001,
                    "notlar" to "µL hassasiyetinde ölçülür",
                )
            ),
        )
        val metin = yol.readText(Charsets.UTF_8)
        assertTrue("Kok anahtar `kayitlar` olmali", metin.contains("\"kayitlar\":"))
        assertTrue("indent=2 olmali", metin.contains("  \"kayitlar\""))
        assertTrue("miktar cift hassasiyetle yazilmali", metin.contains("\"miktar\": 12.5"))
        assertTrue("uyari_esigi kayip olmamali", metin.contains("\"uyari_esigi\": 0.001"))
        assertTrue("Turkce metin ham yazilmali", metin.contains("Çözücü (Metanol)"))
        assertFalse("Unicode kacamagi olmamali", metin.contains("\\u00"))
        assertFalse("Trailing newline olmamali", metin.endsWith("\n"))

        val geri = InventoryStore.dosyadanOku(yol).single()
        assertEquals(12.5, geri["miktar"] as Double, 0.0)
        assertEquals(0.001, geri["uyari_esigi"] as Double, 0.0)
        assertEquals("Çözücü (Metanol) — %99,8", geri["ad"])
        assertEquals("µL hassasiyetinde ölçülür", geri["notlar"])
    }

    @Test
    fun `nan ve infinity yazilmaz yazim atomik kalir`() {
        val yol = InventoryStore.hedefYolu("lab")
        InventoryStore.dosyayaYaz(
            yol,
            listOf(linkedMapOf("eid" to "b".repeat(32), "ad" to "Onceki", "miktar" to 7.0)),
        )
        val onceki = yol.readText(Charsets.UTF_8)

        for (yasak in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            try {
                InventoryStore.dosyayaYaz(
                    yol,
                    listOf(linkedMapOf("eid" to "c".repeat(32), "ad" to "Bozuk", "miktar" to yasak)),
                )
                fail("NaN/Infinity yazimi hata ile bitemeliydi: $yasak")
            } catch (e: IllegalArgumentException) {
                assertTrue(
                    "Hata mesaji nan/inf icermeliydi: ${e.message}",
                    (e.message ?: "").contains("nan/inf"),
                )
            }
        }

        assertEquals("Atomik yazim: mevcut dosya degismemeli", onceki, yol.readText(Charsets.UTF_8))
        assertFalse("Dosyada NaN/Infinity literali olmamali", onceki.contains("NaN"))
        assertFalse(onceki.contains("Infinity"))
        // Gecici dosya da kalmamali (dosyayaYaz finally'de siler)
        assertEquals(
            listOf("envanter.json"),
            (yol.parentFile?.listFiles()?.map { it.name } ?: emptyList()).sorted(),
        )
    }

    @Test
    fun `bozuk json ve kok dizide dizi kabulu masaustu ile aynidir`() {
        assertTrue(InventoryStore.iceriktenOku("{bozuk").isEmpty())
        assertTrue(InventoryStore.iceriktenOku("").isEmpty())
        assertTrue(InventoryStore.iceriktenOku("""{"kayitlar": 5}""").isEmpty())
        val dizi = """[{"eid":"${"0".repeat(32)}","ad":"Kok Dizi"}]"""
        assertEquals("Kok Dizi", InventoryStore.iceriktenOku(dizi).single()["ad"])
    }

    @Test
    fun `dosya yolu lab ve projeler altinda masaustu duzenindedir`() {
        assertEquals(
            File(File(InventoryStore.envRoot(), "lab"), "envanter.json"),
            InventoryStore.hedefYolu("lab"),
        )
        assertEquals(
            File(File(File(InventoryStore.envRoot(), "projeler"), "p1"), "envanter.json"),
            InventoryStore.hedefYolu("p1"),
        )
    }
}
