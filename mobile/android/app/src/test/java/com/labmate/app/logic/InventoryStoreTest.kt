package com.labmate.app.logic

import com.labmate.app.data.InventoryItem
import com.labmate.app.data.Project
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * `core/envanter_store.py` portunun davranis kilidi.
 *
 * Kaynak : LabMate_Projesi/core/envanter_store.py (+ tests/test_envanter_store.py)
 * Fixture: app/src/test/resources/fixtures/desktop_envanter_{lab,proje}.json
 *          (masaustunun birebir ciktisi: ensure_ascii=False, indent=2, newline YOK)
 */
class InventoryStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var kok: File

    @Before
    fun setUp() {
        kok = tempFolder.newFolder("envanter")
        InventoryStore.setEnvRootForTests(kok)
    }

    // ── Yardimcilar ──────────────────────────────────────────────────────────

    private fun fixture(ad: String): ByteArray {
        val akis = javaClass.classLoader!!.getResourceAsStream("fixtures/$ad")
            ?: throw IllegalStateException("Fixture bulunamadi: $ad")
        return akis.readBytes()
    }

    private fun labKayitlari(): List<MutableMap<String, Any?>> =
        InventoryStore.iceriktenOku(String(fixture("desktop_envanter_lab.json"), Charsets.UTF_8))

    private fun projeKayitlari(): List<MutableMap<String, Any?>> =
        InventoryStore.iceriktenOku(String(fixture("desktop_envanter_proje.json"), Charsets.UTF_8))

    private fun basitKayit(
        ad: String = "Metanol",
        miktar: Any = 100.0,
        birim: String = "mL"
    ): Map<String, Any?> = mapOf(
        "ad" to ad,
        "miktar" to miktar,
        "birim" to birim,
        "uyari_esigi" to 10.0
    )

    private fun hedefVarMi(hedef: String): Boolean = InventoryStore.hedefYolu(hedef).isFile

    private fun gelecek(dk: Long = 5): String =
        LocalDateTime.now().plusMinutes(dk).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"))

    private inline fun <reified T : Throwable> hataBekle(mesajParcasi: String, islem: () -> Unit) {
        try {
            islem()
        } catch (e: Throwable) {
            if (e !is T) throw e
            assertTrue(
                "Hata mesaji '$mesajParcasi' icermeliydi ama suydu: ${e.message}",
                (e.message ?: "").contains(mesajParcasi)
            )
            return
        }
        throw AssertionError("Beklenen hata olmadi, su parca gecmeliydi: $mesajParcasi")
    }

    // ── 1. Temel / dogrulama ─────────────────────────────────────────────────

    @Test
    fun `envRoot test kokunu dondurur`() {
        assertEquals(kok.canonicalFile, InventoryStore.envRoot().canonicalFile)
    }

    @Test
    fun `guvenliAd gecerli pid kabul eder ve kirpar`() {
        assertEquals("a3f9c21b7e04", InventoryStore.guvenliAd(" a3f9c21b7e04 "))
        assertEquals("abc123", InventoryStore.guvenliAd("abc123"))
    }

    @Test
    fun `guvenliAd path traversal ve kacinma karakterlerini reddeder`() {
        val yasaklar = listOf("../etc", "a/b", "a\\b", "a\u0000b", "a\nb", "a\tb", "..", ".", "a..b")
        for (ad in yasaklar) {
            hataBekle<IllegalArgumentException>("Gecersiz") { InventoryStore.guvenliAd(ad) }
        }
    }

    @Test
    fun `guvenliAd bos ve gecersiz pid sekillerini reddeder`() {
        val gecersizler = listOf("", "   ", "-abc", "1" + "a".repeat(70))
        for (ad in gecersizler) {
            hataBekle<IllegalArgumentException>("Gecersiz") { InventoryStore.guvenliAd(ad) }
        }
    }

    @Test
    fun `guvenliAd lab rezerv pidini hedef olarak reddeder`() {
        hataBekle<IllegalArgumentException>("Rezerv") { InventoryStore.guvenliAd("lab", "pid") }
        assertEquals("lab", InventoryStore.guvenliAd("lab", "hedef"))
    }

    // ── 2. Birim donusumu ────────────────────────────────────────────────────

    @Test
    fun `birimDonusumu ayni birimde aynen dondurur`() {
        assertEquals(42.5, InventoryStore.birimDonusumu(42.5, "mL", "ml"), 0.0)
        assertEquals(42.5, InventoryStore.birimDonusumu(42.5, "", ""), 0.0)
    }

    @Test
    fun `birimDonusumu hacim carpanlarini uygular`() {
        assertEquals(0.001, InventoryStore.birimDonusumu(1.0, "ml", "l"), 1e-12)
        assertEquals(1000.0, InventoryStore.birimDonusumu(1.0, "l", "ml"), 1e-9)
        assertEquals(500.0, InventoryStore.birimDonusumu(0.5, "ml", "µl"), 1e-9)
    }

    @Test
    fun `birimDonusumu kutle carpanlarini uygular`() {
        assertEquals(5000.0, InventoryStore.birimDonusumu(5.0, "g", "mg"), 1e-9)
        assertEquals(2.0, InventoryStore.birimDonusumu(2000.0, "mg", "g"), 1e-12)
        assertEquals(5e-4, InventoryStore.birimDonusumu(500.0, "mg", "kg"), 1e-15)
    }

    @Test
    fun `birimDonusumu adet birimini ayni tutar`() {
        assertEquals(12.0, InventoryStore.birimDonusumu(12.0, "adet", "tane"), 0.0)
        assertEquals(12.0, InventoryStore.birimDonusumu(12.0, "tane", "adet"), 0.0)
    }

    @Test
    fun `birimAnahtar yunanci micro sign ile greek mu ayni anahta indirir`() {
        assertEquals("µl", InventoryStore.birimAnahtar("μl"))   // U+03BC -> U+00B5
        assertEquals("µl", InventoryStore.birimAnahtar("µL"))
        assertEquals("", InventoryStore.birimAnahtar(null))
        assertEquals(1e-3, InventoryStore.birimDonusumu(1.0, "μl", "ml"), 1e-12)
    }

    @Test
    fun `birimDonusumu uyumsuz kategorileri reddeder`() {
        val ciftler = listOf("ml" to "g", "adet" to "ml", "bilinmeyen" to "ml", "ml" to "bilinmeyen")
        for ((k, h) in ciftler) {
            hataBekle<IllegalArgumentException>("Uyumsuz") { InventoryStore.birimDonusumu(1.0, k, h) }
        }
    }

    // ── 3. Okuma / round-trip ────────────────────────────────────────────────

    @Test
    fun `lab fixture birebir okunur ve 16 alan korunur`() {
        val kayitlar = labKayitlari()
        assertEquals(4, kayitlar.size)
        val ilk = kayitlar[0]
        assertEquals("a1c4e7b902f3d5a6c8b1e4f7023d5a6c", ilk["eid"])
        assertEquals("Etil Alkol %96", ilk["ad"])
        assertEquals(450.0, ilk["miktar"] as Double, 0.0)
        assertEquals("mL", ilk["birim"])
        assertEquals("lab", ilk["kapsam"])
        assertEquals(emptyList<String>(), ilk["proje_ids"])
        assertEquals("Oda Sıcaklığı", ilk["saklama_kosulu"])
        assertEquals("2026-09-26T10:03:11", ilk["guncelleme"])
        assertEquals(
            setOf(
                "eid", "ad", "miktar", "birim", "skt", "saklama_kosulu", "lokasyon",
                "uyari_esigi", "notlar", "tarih", "kapsam", "sahip", "proje_ids",
                "bagli_projeler", "olusturma", "guncelleme"
            ),
            ilk.keys
        )
        assertEquals(
            listOf("a3f9c21b7e04"),
            projeKayitlari()[0]["proje_ids"]
        )
        assertEquals("proje", projeKayitlari()[0]["kapsam"])
    }

    @Test
    fun `lab fixture yaza yaza byte birebir ayni cikti verir`() {
        val kaynak = fixture("desktop_envanter_lab.json")
        val yol = InventoryStore.hedefYolu("lab")
        InventoryStore.dosyayaYaz(yol, InventoryStore.iceriktenOku(String(kaynak, Charsets.UTF_8)))
        assertArrayEquals(kaynak, yol.readBytes())
    }

    @Test
    fun `proje fixture yaza yaza byte birebir ayni cikti verir`() {
        val kaynak = fixture("desktop_envanter_proje.json")
        val yol = InventoryStore.hedefYolu("a3f9c21b7e04")
        InventoryStore.dosyayaYaz(yol, InventoryStore.iceriktenOku(String(kaynak, Charsets.UTF_8)))
        assertArrayEquals(kaynak, yol.readBytes())
    }

    @Test
    fun `yazim trailing newline icermez ve kaynak anahtarini yazmaz`() {
        val yol = InventoryStore.hedefYolu("lab")
        InventoryStore.dosyayaYaz(
            yol,
            listOf(mapOf("kaynak" to "lab", "eid" to "a".repeat(32), "ad" to "X"))
        )
        val metin = yol.readText(Charsets.UTF_8)
        assertFalse("Trailing newline olmamali", metin.endsWith("\n"))
        assertTrue(metin.contains("\"kayitlar\""))
        assertFalse("kaynak anahtari yazilmamali", metin.contains("\"kaynak\""))
        assertTrue("indent=2 olmali", metin.contains("  \"kayitlar\""))
    }

    @Test
    fun `bozuk veya uyusmaz json bos liste dondurur`() {
        assertTrue(InventoryStore.iceriktenOku("{bozuk").isEmpty())
        assertTrue(InventoryStore.iceriktenOku("").isEmpty())
        assertTrue(InventoryStore.iceriktenOku("null").isEmpty())
        assertTrue(InventoryStore.iceriktenOku("{\"kayitlar\": 5}").isEmpty())
        assertTrue(InventoryStore.iceriktenOku("{\"kayitlar\": [1, \"x\", null]}").isEmpty())
    }

    @Test
    fun `kok seviyesinde dizi de kabul edilir`() {
        val dizi = "[{\"eid\":\"" + "0".repeat(32) + "\",\"ad\":\"A\"}]"
        val kayitlar = InventoryStore.iceriktenOku(dizi)
        assertEquals(1, kayitlar.size)
        assertEquals("A", kayitlar[0]["ad"])
    }

    @Test
    fun `tumunuOku lab ve proje kayitlarini birlestirir`() {
        InventoryStore.dosyayaYaz(InventoryStore.hedefYolu("lab"), labKayitlari())
        InventoryStore.dosyayaYaz(InventoryStore.hedefYolu("a3f9c21b7e04"), projeKayitlari())
        val tum = InventoryStore.tumunuOku()
        assertEquals(7, tum.size)
        assertEquals("lab", tum["a1c4e7b902f3d5a6c8b1e4f7023d5a6c"]!!["kaynak"])
        assertEquals("projeler/a3f9c21b7e04", tum["e5a8c1f346d7b9e0a2f5c83b46d7b9e0"]!!["kaynak"])
        assertEquals(7, InventoryStore.tumunuOku(silinmis = true).size)
    }

    @Test
    fun `yerelHedefler ve yerelIcerik hedef listesini dogru verir`() {
        assertEquals(emptyList<String>(), InventoryStore.yerelHedefler())
        InventoryStore.dosyayaYaz(InventoryStore.hedefYolu("lab"), labKayitlari())
        InventoryStore.dosyayaYaz(InventoryStore.hedefYolu("a3f9c21b7e04"), emptyList())
        assertEquals(listOf("lab", "a3f9c21b7e04"), InventoryStore.yerelHedefler())
        assertNotNull(InventoryStore.yerelIcerik("lab"))
        assertNull(InventoryStore.yerelIcerik("olmayan-pid"))
        val icerik = String(InventoryStore.yerelIcerik("lab")!!, Charsets.UTF_8)
        assertEquals("Etil Alkol %96", InventoryStore.iceriktenOku(icerik)[0]["ad"])
    }

    @Test
    fun `ENV_ROOT disi yazim ve okuma reddedilir`() {
        val disari = File(tempFolder.newFolder("baska"), "envanter.json")
        hataBekle<IllegalArgumentException>("ENV_ROOT disi") { InventoryStore.dosyaKontrol(disari) }
        hataBekle<IllegalArgumentException>("ENV_ROOT disi") { InventoryStore.kaynagiHesapla(disari) }
    }

    @Test
    fun `kaynakYolu ve hedefYolu karsilikli calisir`() {
        assertEquals(InventoryStore.hedefYolu("lab"), InventoryStore.kaynakYolu("lab"))
        assertEquals(
            InventoryStore.hedefYolu("a3f9c21b7e04"),
            InventoryStore.kaynakYolu("projeler/a3f9c21b7e04")
        )
        hataBekle<IllegalArgumentException>("Gecersiz kaynak") { InventoryStore.kaynakYolu("kotu") }
    }

    // ── 4. ekle ──────────────────────────────────────────────────────────────

    @Test
    fun `ekle lab hedefe lab kapsamiyla yazar`() {
        val kayit = InventoryStore.ekle(basitKayit(), "lab")
        assertEquals("lab", kayit["kapsam"])
        assertEquals(emptyList<String>(), kayit["proje_ids"])
        assertEquals(100.0, kayit["miktar"] as Double, 0.0)
        assertTrue(InventoryStore.EID_DESI.matches(kayit["eid"] as String))
        assertEquals(LocalDate.now().toString(), kayit["tarih"])
        assertEquals(16, kayit.size)
        assertTrue(hedefVarMi("lab"))
        assertFalse(hedefVarMi("a3f9c21b7e04"))
    }

    @Test
    fun `ekle proje hedefe proje kapsamiyla yazar ve pid ekler`() {
        val kayit = InventoryStore.ekle(basitKayit(), "a3f9c21b7e04")
        assertEquals("proje", kayit["kapsam"])
        assertEquals(listOf("a3f9c21b7e04"), kayit["proje_ids"])
        assertTrue(hedefVarMi("a3f9c21b7e04"))
        val diskteki = InventoryStore.dosyadanOku(InventoryStore.hedefYolu("a3f9c21b7e04"))[0]
        assertEquals("proje", diskteki["kapsam"])
        assertEquals(listOf("a3f9c21b7e04"), diskteki["proje_ids"])
        assertEquals(kayit["eid"], diskteki["eid"])
    }

    @Test
    fun `ekle verilen eid korunur ve tekrarini reddeder`() {
        val eid = "0".repeat(31) + "1"
        val kayit = InventoryStore.ekle(basitKayit() + ("eid" to eid), "lab")
        assertEquals(eid, kayit["eid"])
        hataBekle<IllegalArgumentException>("zaten kayitli") {
            InventoryStore.ekle(basitKayit() + ("eid" to eid), "lab")
        }
    }

    @Test
    fun `ekle bos adi ve gecersiz sayiyi reddeder`() {
        hataBekle<IllegalArgumentException>("ad bos olamaz") {
            InventoryStore.ekle(basitKayit(ad = "   "), "lab")
        }
        hataBekle<IllegalArgumentException>("Sayisal deger okunamadi") {
            InventoryStore.ekle(basitKayit(miktar = "abc"), "lab")
        }
        hataBekle<IllegalArgumentException>("Gecersiz hedef") {
            InventoryStore.ekle(basitKayit(), "../kacis")
        }
    }

    @Test
    fun `ekle virgullu sayiyi float a cevirir ve damgalar`() {
        val kayit = InventoryStore.ekle(basitKayit(miktar = "12,5"), "lab")
        assertEquals(12.5, kayit["miktar"] as Double, 0.0)
        assertEquals(kayit["olusturma"], kayit["guncelleme"])
        assertTrue(
            Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}$")
                .matches(kayit["guncelleme"] as String)
        )
    }

    @Test
    fun `ekle yazim sonrasi dosya bicimi bozulmaz`() {
        InventoryStore.ekle(basitKayit(ad = "Ampul & <test> 'i'"), "lab")
        val metin = InventoryStore.hedefYolu("lab").readText(Charsets.UTF_8)
        assertTrue("HTML kacamagi olmamali", metin.contains("Ampul & <test> 'i'"))
        assertFalse(metin.contains("&amp;"))
        assertTrue(metin.trimEnd().startsWith("{"))
        assertFalse(metin.endsWith("\n"))
    }

    // ── 5. guncelle ──────────────────────────────────────────────────────────

    @Test
    fun `guncelle alani gunceller ve damgayi yeniler`() {
        val kayit = InventoryStore.ekle(basitKayit(), "lab")
        Thread.sleep(1100)
        val guncel = InventoryStore.guncelle(kayit["eid"] as String, mapOf("miktar" to 55.0), "lab")
        assertEquals(55.0, guncel["miktar"] as Double, 0.0)
        assertNotEquals(kayit["guncelleme"], guncel["guncelleme"])
        assertEquals(
            55.0,
            InventoryStore.tumunuOku()[guncel["eid"]]!!["miktar"] as Double,
            0.0
        )
    }

    @Test
    fun `guncelle degistirilemez alanlari reddeder`() {
        val eid = InventoryStore.ekle(basitKayit(), "lab")["eid"] as String
        for (alan in listOf("eid", "kaynak", "olusturma", "guncelleme")) {
            hataBekle<IllegalArgumentException>("Degistirilemez") {
                InventoryStore.guncelle(eid, mapOf(alan to "x"), "lab")
            }
        }
    }

    @Test
    fun `guncelle kapsam degisiminde kaydi baska dosyaya tasi`() {
        val eid = InventoryStore.ekle(basitKayit(), "a3f9c21b7e04")["eid"] as String
        val labYolu = InventoryStore.hedefYolu("lab")
        assertFalse(labYolu.isFile)

        val guncel = InventoryStore.guncelle(
            eid,
            mapOf("kapsam" to "lab", "proje_ids" to emptyList<String>()),
            "a3f9c21b7e04"
        )
        assertEquals("lab", guncel["kapsam"])
        assertTrue(labYolu.isFile)
        assertEquals("lab", InventoryStore.tumunuOku()[eid]!!["kaynak"])
        assertEquals(emptyList<String>(), InventoryStore.tumunuOku()[eid]!!["proje_ids"])
        assertFalse(
            InventoryStore.dosyadanOku(InventoryStore.hedefYolu("a3f9c21b7e04"))
                .any { it["eid"] == eid }
        )
    }

    @Test
    fun `guncelle bilinmeyen alani yok sayar ve gecersiz girdiyi reddeder`() {
        val eid = InventoryStore.ekle(basitKayit(), "lab")["eid"] as String
        val guncel = InventoryStore.guncelle(eid, mapOf("olmayan_alan" to "x"), "lab")
        assertFalse(guncel.containsKey("olmayan_alan"))

        hataBekle<IllegalArgumentException>("alanlar bos olamaz") {
            InventoryStore.guncelle(eid, emptyMap(), "lab")
        }
        hataBekle<IllegalArgumentException>("Gecersiz kapsam") {
            InventoryStore.guncelle(eid, mapOf("kapsam" to "uzay"), "lab")
        }
        hataBekle<IllegalArgumentException>("eid gerekli") {
            InventoryStore.guncelle("   ", mapOf("miktar" to 1.0), "lab")
        }
        hataBekle<IllegalArgumentException>("ad bos olamaz") {
            InventoryStore.guncelle(eid, mapOf("ad" to "  "), "lab")
        }
    }

    @Test
    fun `guncelle bulunamayan eid i reddeder`() {
        hataBekle<IllegalArgumentException>("bulunamadi") {
            InventoryStore.guncelle("f".repeat(32), mapOf("miktar" to 1.0), "lab")
        }
    }

    // ── 6. azalt ─────────────────────────────────────────────────────────────

    @Test
    fun `azalt miktarı dusurur ve kaydi gunceller`() {
        val eid = InventoryStore.ekle(basitKayit(miktar = 100.0), "lab")["eid"] as String
        val sonuc = InventoryStore.azalt(InventoryStore.hedefYolu("lab"), eid, 30.0, "mL")
        assertEquals(70.0, sonuc.yeniMiktar, 0.0)
        assertFalse(sonuc.kisitli)
        assertEquals(70.0, sonuc.kayit["miktar"] as Double, 0.0)
        assertEquals(70.0, InventoryStore.tumunuOku()[eid]!!["miktar"] as Double, 0.0)
    }

    @Test
    fun `azalt negatife duserse sifirlar ve isaretler`() {
        val eid = InventoryStore.ekle(basitKayit(miktar = 10.0), "lab")["eid"] as String
        val sonuc = InventoryStore.azalt(InventoryStore.hedefYolu("lab"), eid, 25.0, "mL")
        assertEquals(0.0, sonuc.yeniMiktar, 0.0)
        assertTrue(sonuc.kisitli)
        assertEquals(0.0, InventoryStore.tumunuOku()[eid]!!["miktar"] as Double, 0.0)
    }

    @Test
    fun `azalt birim donusumu uygular`() {
        val eid = InventoryStore.ekle(basitKayit(miktar = 1000.0, birim = "µL"), "lab")["eid"] as String
        val sonuc = InventoryStore.azalt(InventoryStore.hedefYolu("lab"), eid, 0.5, "mL")
        assertEquals(500.0, sonuc.yeniMiktar, 1e-9)
    }

    @Test
    fun `azalt gecersiz girdileri reddeder`() {
        val eid = InventoryStore.ekle(basitKayit(miktar = 10.0), "lab")["eid"] as String
        val yol = InventoryStore.hedefYolu("lab")
        hataBekle<IllegalArgumentException>("negatif") { InventoryStore.azalt(yol, eid, -1.0, "mL") }
        hataBekle<IllegalArgumentException>("Uyumsuz") { InventoryStore.azalt(yol, eid, 1.0, "kg") }
        hataBekle<IllegalArgumentException>("bulunamadi") {
            InventoryStore.azalt(yol, "e".repeat(32), 1.0, "mL")
        }
        hataBekle<IllegalArgumentException>("ENV_ROOT disi") {
            InventoryStore.azalt(File(tempFolder.root, "disari.json"), eid, 1.0, "mL")
        }
    }

    // ── 7. sil / tombstone ───────────────────────────────────────────────────

    @Test
    fun `sil kaydi dosyadan kaldirir`() {
        val a = InventoryStore.ekle(basitKayit(ad = "A"), "lab")["eid"] as String
        val b = InventoryStore.ekle(basitKayit(ad = "B"), "lab")["eid"] as String
        assertTrue(InventoryStore.sil(a))
        assertEquals(1, InventoryStore.dosyadanOku(InventoryStore.hedefYolu("lab")).size)
        assertFalse(InventoryStore.tumunuOku().containsKey(a))
        assertTrue(InventoryStore.tumunuOku().containsKey(b))
    }

    @Test
    fun `sil bulunamayan veya bos eid i false dondurur`() {
        assertFalse(InventoryStore.sil("0".repeat(32)))
        assertFalse(InventoryStore.sil("   "))
        InventoryStore.ekle(basitKayit(), "lab")
        assertFalse(InventoryStore.sil("0".repeat(32)))
    }

    @Test
    fun `tombstone silindi damgasi ekler ve kaydi gorunmez yapar`() {
        val eid = InventoryStore.ekle(basitKayit(), "lab")["eid"] as String
        assertTrue(InventoryStore.tombstone(eid))
        assertFalse(InventoryStore.tumunuOku().containsKey(eid))
        val silinmis = InventoryStore.tumunuOku(silinmis = true)
        assertTrue(silinmis.containsKey(eid))
        assertNotNull(silinmis[eid]!!["silindi"])
        assertNotNull(silinmis[eid]!!["guncelleme"])
        // idempotent
        assertTrue(InventoryStore.tombstone(eid))
    }

    @Test
    fun `tombstone bulunamayan eid i false dondurur`() {
        assertFalse(InventoryStore.tombstone("0".repeat(32)))
        assertFalse(InventoryStore.tombstone(""))
    }

    // ── 8. baglanti ──────────────────────────────────────────────────────────

    @Test
    fun `bagla ve cikarBag proje bagini idempotent yonetir`() {
        val eid = InventoryStore.ekle(basitKayit(), "lab")["eid"] as String
        assertEquals(listOf("p1"), InventoryStore.bagla(eid, "p1")["bagli_projeler"])
        assertEquals(listOf("p1"), InventoryStore.bagla(eid, "p1")["bagli_projeler"])
        assertEquals(listOf("p1", "p2"), InventoryStore.bagla(eid, "p2")["bagli_projeler"])
        assertEquals(listOf("p2"), InventoryStore.cikarBag(eid, "p1")["bagli_projeler"])
        assertEquals(emptyList<String>(), InventoryStore.cikarBag(eid, "p2")["bagli_projeler"])
        assertEquals(
            emptyList<String>(),
            InventoryStore.tumunuOku()[eid]!!["bagli_projeler"]
        )
    }

    @Test
    fun `bagla gecersiz pid i reddeder`() {
        val eid = InventoryStore.ekle(basitKayit(), "lab")["eid"] as String
        hataBekle<IllegalArgumentException>("Gecersiz") {
            InventoryStore.bagla(eid, "../tehlike")
        }
    }

    // ── 9. gorunurluk / uyari / dusme hedefi ────────────────────────────────

    @Test
    fun `gorunur lab kaydini kapsam disindaki projelerde de gosterir`() {
        val kayit = InventoryStore.ekle(basitKayit(), "lab")
        assertTrue(InventoryStore.gorunur(kayit, "baska-proje"))
        assertTrue(
            InventoryStore.gorunur(kayit, "baska-proje", kullanicininProjeleri = setOf("baska-proje"))
        )
        assertFalse(
            InventoryStore.gorunur(kayit, "baska-proje", kullanicininProjeleri = setOf("diger"))
        )
        assertFalse(InventoryStore.gorunur(kayit, ""))
        assertFalse(InventoryStore.gorunur("dizgi", "p1"))
    }

    @Test
    fun `gorunur proje kaydini yalniz bagli oldugu projelerde gosterir`() {
        val kayit = InventoryStore.ekle(basitKayit(), "a3f9c21b7e04")
        assertTrue(InventoryStore.gorunur(kayit, "a3f9c21b7e04"))
        assertFalse(InventoryStore.gorunur(kayit, "baska-proje"))
        val eid = kayit["eid"] as String
        InventoryStore.bagla(eid, "ortak-proje")
        assertTrue(InventoryStore.gorunur(InventoryStore.tumunuOku()[eid]!!, "ortak-proje"))
    }

    @Test
    fun `uyariGerekir esik mantigini uygular`() {
        assertTrue(InventoryStore.uyariGerekir(mapOf("miktar" to 5.0, "uyari_esigi" to 10.0)))
        assertTrue(InventoryStore.uyariGerekir(mapOf("miktar" to 10.0, "uyari_esigi" to 10.0)))
        assertFalse(InventoryStore.uyariGerekir(mapOf("miktar" to 11.0, "uyari_esigi" to 10.0)))
        assertFalse(InventoryStore.uyariGerekir(mapOf("miktar" to 100.0, "uyari_esigi" to 0.0)))
        assertFalse(InventoryStore.uyariGerekir("dizgi"))
        assertFalse(InventoryStore.uyariGerekir(emptyMap<String, Any?>()))
    }

    @Test
    fun `dusmeHedefi proje onceligini ve eid eslesmesini korur`() {
        val lab = InventoryStore.ekle(basitKayit(ad = "Etanol"), "lab")
        val proje = InventoryStore.ekle(basitKayit(ad = "Metanol"), "a3f9c21b7e04")

        // Ad eslesmesi: kapsam=proje onceliklidir (masaustu dusme_hedefi sirasi)
        val projeDusme = InventoryStore.dusmeHedefi("a3f9c21b7e04", null, "metanol")
        assertEquals(proje["eid"], projeDusme!!.kayit["eid"])

        // eid eslesmesi: proje grubunda eslesme yoksa lab kaydina duser
        val eidDusme =
            InventoryStore.dusmeHedefi("a3f9c21b7e04", lab["eid"] as String, "etanol")
        assertEquals(lab["eid"], eidDusme!!.kayit["eid"])

        assertNull(InventoryStore.dusmeHedefi("", null, "metanol"))
        assertNull(InventoryStore.dusmeHedefi("a3f9c21b7e04", null, "bulunmayan"))
        assertNull(
            InventoryStore.dusmeHedefi(
                "a3f9c21b7e04", null, "metanol", kullanicininProjeleri = setOf("diger")
            )
        )
    }

    @Test
    fun `dusmeHedefi yalniz gorunur kayitlari dikkate alir`() {
        InventoryStore.ekle(basitKayit(ad = "Sodyum Klorur"), "lab")
        val digerProje = InventoryStore.ekle(basitKayit(ad = "Sodyum Klorur"), "diger-proje")
        val sonuc = InventoryStore.dusmeHedefi("a3f9c21b7e04", null, "sodyum klorur")
        // lab kaydi kapsam disi pid'ye gorunur, diger-proje kaydi degil
        assertNotNull(sonuc)
        assertNotEquals(digerProje["eid"], sonuc!!.kayit["eid"])
        assertEquals("lab", sonuc.kayit["kapsam"])
    }

    // ── 10. Migration ────────────────────────────────────────────────────────

    private fun projeOlustur(pid: String): Project =
        Project(id = pid, ad = "Test Projesi").apply {
            inventory.add(
                InventoryItem(
                    id = UUID.randomUUID().toString(),
                    name = "Etil Alkol",
                    currentAmount = 450.0,
                    unit = "mL",
                    expiryDate = "2027-04-30",
                    storageCondition = "Oda Sıcaklığı",
                    location = "Dolap A",
                    extraInfo = "Yanıcı",
                    alertThreshold = 100.0
                )
            )
            inventory.add(
                InventoryItem(
                    id = UUID.randomUUID().toString(),
                    name = "Agaroz",
                    currentAmount = 5.0,
                    unit = "g"
                )
            )
        }

    @Test
    fun `migration eski inventory listesini 16 alana cevirir`() {
        val proje = projeOlustur("a3f9c21b7e04")
        assertEquals(2, InventoryStore.migrateProjectToStore(proje))
        assertTrue(proje.envanterMigrated)

        val kayitlar = InventoryStore.dosyadanOku(InventoryStore.hedefYolu("a3f9c21b7e04"))
        assertEquals(2, kayitlar.size)
        val ilk = kayitlar.first { it["ad"] == "Etil Alkol" }
        assertEquals(16, ilk.size)
        assertTrue(InventoryStore.EID_DESI.matches(ilk["eid"] as String))
        assertEquals(proje.inventory[0].id.replace("-", ""), ilk["eid"])
        assertEquals("proje", ilk["kapsam"])
        assertEquals(listOf("a3f9c21b7e04"), ilk["proje_ids"])
        assertEquals(emptyList<String>(), ilk["bagli_projeler"])
        assertEquals(450.0, ilk["miktar"] as Double, 0.0)
        assertEquals("mL", ilk["birim"])
        assertEquals("2027-04-30", ilk["skt"])
        assertEquals("Oda Sıcaklığı", ilk["saklama_kosulu"])
        assertEquals("Dolap A", ilk["lokasyon"])
        assertEquals(100.0, ilk["uyari_esigi"] as Double, 0.0)
        assertEquals("Yanıcı", ilk["notlar"])
        assertEquals(LocalDate.now().toString(), ilk["tarih"])
        assertEquals("", ilk["sahip"])
        assertNotNull(ilk["olusturma"])
        assertNotNull(ilk["guncelleme"])

        val ikinci = kayitlar.first { it["ad"] == "Agaroz" }
        assertEquals("Belirtilmemiş", ikinci["saklama_kosulu"])
        assertEquals(0.0, ikinci["uyari_esigi"] as Double, 0.0)
        assertEquals("", ikinci["skt"])
    }

    @Test
    fun `migration tekrar cagrilarda ayni eid leri yeniden eklemez`() {
        val proje = projeOlustur("a3f9c21b7e04")
        assertEquals(2, InventoryStore.migrateProjectToStore(proje))
        // flag kapaliyken tekrar: ayni eid'ler atlanir, yeni kayit eklenmez
        proje.envanterMigrated = false
        assertEquals(0, InventoryStore.migrateProjectToStore(proje))
        assertEquals(2, InventoryStore.dosyadanOku(InventoryStore.hedefYolu("a3f9c21b7e04")).size)
        assertEquals(2, InventoryStore.tumunuOku().size)
    }

    @Test
    fun `migration gecersiz kapsam ve gecersiz pid i reddeder`() {
        val proje = projeOlustur("a3f9c21b7e04")
        hataBekle<IllegalArgumentException>("Gecersiz kapsam") {
            InventoryStore.migrateProjectsToStore(mapOf(proje.id to proje), "uzay")
        }
        val bozuk = Project(id = "kok/yol", ad = "X").apply {
            inventory.add(InventoryItem(name = "A", currentAmount = 1.0, unit = "g"))
        }
        hataBekle<IllegalArgumentException>("Gecersiz") {
            InventoryStore.migrateProjectToStore(bozuk)
        }
    }

    @Test
    fun `migration bos envanterde dosya olusturmaz`() {
        val proje = Project(id = "bos-proje", ad = "Bos")
        assertEquals(0, InventoryStore.migrateProjectToStore(proje))
        assertTrue(proje.envanterMigrated)
        assertFalse(hedefVarMi("bos-proje"))
    }

    @Test
    fun `migration birden fazla projeyi ayni anda isler`() {
        val a = projeOlustur("proje-bir")
        val b = projeOlustur("proje-iki")
        assertEquals(4, InventoryStore.migrateProjectsToStore(mapOf("proje-bir" to a, "proje-iki" to b)))
        assertEquals(4, InventoryStore.tumunuOku().size)
        assertTrue(a.envanterMigrated)
        assertTrue(b.envanterMigrated)
    }

    // ── 11. Uzaktan birlestirme (LWW) ────────────────────────────────────────

    private fun uzakKayit(
        eid: String = "9".repeat(32),
        ad: String = "Uzak Kayit",
        miktar: Double = 1.0,
        guncelleme: String = "2026-09-26T12:00:00",
        silindi: String? = null
    ): Map<String, Any?> {
        val kayit = linkedMapOf<String, Any?>(
            "eid" to eid,
            "ad" to ad,
            "miktar" to miktar,
            "birim" to "mL",
            "skt" to "",
            "saklama_kosulu" to "",
            "lokasyon" to "",
            "uyari_esigi" to 0.0,
            "notlar" to "",
            "tarih" to "2026-09-26",
            "kapsam" to "lab",
            "sahip" to "",
            "proje_ids" to emptyList<String>(),
            "bagli_projeler" to emptyList<String>(),
            "olusturma" to "2026-09-26T12:00:00",
            "guncelleme" to guncelleme
        )
        if (silindi != null) kayit["silindi"] = silindi
        return kayit
    }

    @Test
    fun `uzaktanBirlestir olmayan uzak kaydi yerelde olusturur`() {
        val eid = "9".repeat(32)
        assertTrue(InventoryStore.uzaktanBirlestir("lab", listOf(uzakKayit())))
        val yerel = InventoryStore.tumunuOku()[eid]!!
        assertEquals("Uzak Kayit", yerel["ad"])
        assertEquals(1.0, yerel["miktar"] as Double, 0.0)
        assertEquals("lab", yerel["kaynak"])
        assertFalse(yerel.containsKey("silindi"))
        // ikinci ayni kayit: degisiklik yok
        assertFalse(InventoryStore.uzaktanBirlestir("lab", listOf(uzakKayit())))
    }

    @Test
    fun `uzaktanBirlestir eski damgali uzak kaydi yok sayar`() {
        val eid = InventoryStore.ekle(basitKayit(ad = "Yerel", miktar = 50.0), "lab")["eid"] as String
        assertFalse(
            InventoryStore.uzaktanBirlestir("lab", listOf(uzakKayit(eid = eid, ad = "Eski", miktar = 1.0)))
        )
        assertEquals("Yerel", InventoryStore.tumunuOku()[eid]!!["ad"])
        assertEquals(50.0, InventoryStore.tumunuOku()[eid]!!["miktar"] as Double, 0.0)
    }

    @Test
    fun `uzaktanBirlestir yeni damgali uzak kaydi gunceller`() {
        val eid = InventoryStore.ekle(basitKayit(ad = "Yerel", miktar = 50.0), "lab")["eid"] as String
        assertTrue(
            InventoryStore.uzaktanBirlestir(
                "lab",
                listOf(uzakKayit(eid = eid, ad = "Uzak Guncel", miktar = 7.5, guncelleme = gelecek()))
            )
        )
        val yerel = InventoryStore.tumunuOku()[eid]!!
        assertEquals("Uzak Guncel", yerel["ad"])
        assertEquals(7.5, yerel["miktar"] as Double, 0.0)
        assertFalse(yerel.containsKey("silindi"))
    }

    @Test
    fun `uzaktanBirlestir tombstone u yerelde yayilar`() {
        val eid = InventoryStore.ekle(basitKayit(), "lab")["eid"] as String
        assertTrue(
            InventoryStore.uzaktanBirlestir(
                "lab",
                listOf(
                    uzakKayit(
                        eid = eid,
                        guncelleme = gelecek(),
                        silindi = gelecek(6)
                    )
                )
            )
        )
        assertFalse(InventoryStore.tumunuOku().containsKey(eid))
        assertTrue(InventoryStore.tumunuOku(silinmis = true).containsKey(eid))
    }

    @Test
    fun `uzaktanBirlestir gecersiz eid ve gecersiz turu reddeder`() {
        val gecerli = InventoryStore.tumunuOku().size
        assertFalse(InventoryStore.uzaktanBirlestir("lab", listOf(uzakKayit(eid = "kisa"))))
        assertFalse(InventoryStore.uzaktanBirlestir("lab", listOf(uzakKayit(eid = "Z".repeat(32)))))
        assertFalse(
            InventoryStore.uzaktanBirlestir(
                "lab",
                listOf(mapOf("eid" to "0".repeat(32), "miktar" to "not-a-number"))
            )
        )
        assertEquals(gecerli, InventoryStore.tumunuOku().size)
    }

    @Test
    fun `uzaktanBirlestir proje hedefine proje kapsamiyla yazar`() {
        assertTrue(
            InventoryStore.uzaktanBirlestir(
                "a3f9c21b7e04",
                listOf(uzakKayit())
            )
        )
        val kayit = InventoryStore.tumunuOku()["9".repeat(32)]!!
        assertEquals("projeler/a3f9c21b7e04", kayit["kaynak"])
        assertEquals(listOf("a3f9c21b7e04"), kayit["proje_ids"])
    }

    @Test
    fun `uzaktanBirlestir toplu liste uzerinde calisir`() {
        val liste = listOf(
            uzakKayit(eid = "1".repeat(32), ad = "Bir"),
            uzakKayit(eid = "2".repeat(32), ad = "Iki"),
            uzakKayit(eid = "kisa", ad = "Atlanan"),
            uzakKayit(eid = "3".repeat(32), ad = "Uc")
        )
        assertTrue(InventoryStore.uzaktanBirlestir("lab", liste))
        val tum = InventoryStore.tumunuOku()
        assertEquals(3, tum.size)
        assertEquals("Bir", tum["1".repeat(32)]!!["ad"])
        assertEquals("Uc", tum["3".repeat(32)]!!["ad"])
    }
}
