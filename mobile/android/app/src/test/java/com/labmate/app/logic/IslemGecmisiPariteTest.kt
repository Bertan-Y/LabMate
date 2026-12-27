package com.labmate.app.logic

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.labmate.app.data.Project
import com.labmate.app.data.mergeUnknownFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * FD-1-revize (Faz 19) — hash portu paritesi ve `islem_gecmisi` yazım köprüsü testleri.
 *
 * Beklenen hex'ler, masaüstü `core/window.py:771-772` formülünün **bağımsız**
 * Python `hashlib.sha256` uygulamasıyla (aynı girdi dizisi) hesaplanıp literal
 * olarak yazıldığı değerlerdir — kaynak kod referansı değil, formülün kendisi
 * doğrulanır:
 *
 *   V1 data: '15.10.2026 14:30:00PROJE_GUNCELLEMEDr. Test KullanıcıDeney-1Not guncellendi0000000000000000False'
 *   V1 hash: f6c1ecc5ff47115aa8ea64ac0effb342333204045c260c56dfcfbc9d515789e0
 *   V2 data: '15.10.2026 14:30:05ACİL_DURUMTest KullanıcıBaşlıkDetay metnif6c1ecc5ff47115aa8ea64ac0effb342333204045c260c56dfcfbc9d515789e0True'
 *   V2 hash: b0a45df7edbdfe6a304b6d8ef5cc1f5cfa5524297434602fdad310ea44eee970
 *   V3 (fixture, genesis): 0d717502d7a1eacdaf41b2d88c28fe14c89fef8a4da45c5a4f067cbf4a2b6adb
 */
class IslemGecmisiPariteTest {

    private fun yeniProject() = Project(ad = "Parite-${UUID.randomUUID()}")

    // ── Hash paritesi ─────────────────────────────────────────────────────────

    @Test
    fun masaustuHash_bilinenGirdi_masaustuCiktiylaAyni() {
        val hash = IslemGecmisi.masaustuHash(
            tarih = "15.10.2026 14:30:00",
            action = "PROJE_GUNCELLEME",
            kim = "Dr. Test Kullanıcı",
            target = "Deney-1",
            detay = "Not guncellendi",
            previousHash = "0000000000000000",
            isEmergency = false
        )
        assertEquals("f6c1ecc5ff47115aa8ea64ac0effb342333204045c260c56dfcfbc9d515789e0", hash)
    }

    @Test
    fun masaustuHash_trueBoolVeZincirliHash_masaustuCiktiylaAyni() {
        // is_emergency=True → f-string "True"; previousHash zincirin önceki currentHash'i
        val hash = IslemGecmisi.masaustuHash(
            tarih = "15.10.2026 14:30:05",
            action = "ACİL_DURUM",
            kim = "Test Kullanıcı",
            target = "Başlık",
            detay = "Detay metni",
            previousHash = "f6c1ecc5ff47115aa8ea64ac0effb342333204045c260c56dfcfbc9d515789e0",
            isEmergency = true
        )
        assertEquals("b0a45df7edbdfe6a304b6d8ef5cc1f5cfa5524297434602fdad310ea44eee970", hash)
    }

    @Test
    fun masaustuHash_fixtureUretimi_masaustuCiktiylaAyni() {
        // desktop_project_bridges.json islem_gecmisi[0] alanlarıyla aynı girdi
        val hash = IslemGecmisi.masaustuHash(
            tarih = "01.10.2026 09:00:00",
            action = "PROJE_OLUSTURULDU",
            kim = "Dr. Test Kullanıcı",
            target = "Köprü Faz 18",
            detay = "Faz 18 köprü fixture",
            previousHash = "0000000000000000",
            isEmergency = false
        )
        assertEquals("0d717502d7a1eacdaf41b2d88c28fe14c89fef8a4da45c5a4f067cbf4a2b6adb", hash)
    }

    @Test
    fun pythonBool_kucukHarfDegilPythonKarsiligi() {
        // Kotlin Boolean.toString() "true"/"false" verir; masaüstü f-string "True"/"False"
        assertEquals("True", IslemGecmisi.pythonBool(true))
        assertEquals("False", IslemGecmisi.pythonBool(false))
        assertFalse("true" == IslemGecmisi.pythonBool(true))
    }

    // ── Zincir ────────────────────────────────────────────────────────────────

    @Test
    fun ekle_ucKayit_zincirBaglantisiKurulur() {
        val project = yeniProject()
        val kayit1 = IslemGecmisi.ekle(
            project, "15.10.2026 10:00:00", "A1", "Ajan", "H1", "D1", isEmergency = false
        )
        val kayit2 = IslemGecmisi.ekle(
            project, "15.10.2026 10:00:01", "A2", "Ajan", "H2", "D2", isEmergency = false
        )
        val kayit3 = IslemGecmisi.ekle(
            project, "15.10.2026 10:00:02", "A3", "Ajan", "H3", "D3", isEmergency = true
        )

        assertEquals(IslemGecmisi.BASLANGIC_HASH, kayit1.get("previousHash").asString)
        assertEquals(kayit1.get("currentHash").asString, kayit2.get("previousHash").asString)
        assertEquals(kayit2.get("currentHash").asString, kayit3.get("previousHash").asString)

        val dizi = IslemGecmisi.oku(project)
        assertEquals(3, dizi.size())
        assertEquals(kayit3.get("currentHash").asString, dizi[2].asJsonObject.get("currentHash").asString)

        // Zincir yeniden hesapla tutarlı
        val satirlar = AuditMerge.fromIslemGecmisi(dizi)
        assertEquals(3, satirlar.size)
        assertTrue(satirlar.all { it.hashGecerli })
    }

    @Test
    fun sonHash_bosProje_genesisDoner() {
        assertEquals(IslemGecmisi.BASLANGIC_HASH, IslemGecmisi.sonHash(yeniProject()))
    }

    @Test
    fun ekle_alanSirasi_masaustuDictIleAyni() {
        val project = yeniProject()
        val kayit = IslemGecmisi.ekle(
            project, "15.10.2026 11:00:00", "X", "Kim", "H", "D", isEmergency = false
        )
        val anahtarlar = kayit.entrySet().map { it.key }
        assertEquals(
            listOf("tarih", "kim", "action", "target", "detay", "cihaz", "previousHash", "currentHash", "isEmergency"),
            anahtarlar
        )
        assertEquals("Tablet", kayit.get("cihaz").asString)
        assertTrue(kayit.get("isEmergency").isJsonPrimitive)
        assertFalse(kayit.get("isEmergency").asBoolean) // JSON bool, string değil
    }

    // ── Yazım akışı: extras → JSON (saveSingleProject yolu) ──────────────────

    @Test
    fun ekle_projectCopy_uzerindeGorunur() {
        val project = yeniProject()
        IslemGecmisi.ekle(project, "15.10.2026 12:00:00", "X", "Kim", "H", "D", isEmergency = false)
        val kopya = project.copy(ad = "Kopya")
        assertEquals(1, IslemGecmisi.oku(kopya).size())
    }

    @Test
    fun ekle_mergeUnknownFields_ileJsonKokuneYazilir() {
        val project = yeniProject()
        IslemGecmisi.ekle(project, "15.10.2026 13:00:00", "PROJE_GUNCELLEME", "Kim", "H", "D", isEmergency = false)

        val gson = Gson()
        val root = mergeUnknownFields(project, gson.toJsonTree(project).asJsonObject)
        val dizi = root.get("islem_gecmisi") as? JsonArray
        assertTrue(dizi != null && dizi.size() == 1)
        val ilk = dizi!![0].asJsonObject
        assertEquals("15.10.2026 13:00:00", ilk.get("tarih").asString)
        assertEquals("Tablet", ilk.get("cihaz").asString)
        // Tek yazım: extras + tipli alan çakışması yok
        assertEquals(1, root.entrySet().count { it.key == "islem_gecmisi" })
    }

    @Test
    fun ekle_mevcutMasaustuKayitlarinUzerineSuzulur() {
        val project = yeniProject()
        // Diskten gelmiş varsayılan masaüstü kaydı (bilinen fixture hash'i)
        val masaustu = JsonObject().apply {
            addProperty("tarih", "01.10.2026 09:00:00")
            addProperty("kim", "Dr. Test Kullanıcı")
            addProperty("action", "PROJE_OLUSTURULDU")
            addProperty("target", "Köprü Faz 18")
            addProperty("detay", "Faz 18 köprü fixture")
            addProperty("cihaz", "Bilgisayar")
            addProperty("previousHash", "0000000000000000")
            addProperty("currentHash", "0d717502d7a1eacdaf41b2d88c28fe14c89fef8a4da45c5a4f067cbf4a2b6adb")
            addProperty("isEmergency", false)
        }
        val dizi = JsonArray().apply { add(masaustu) }
        project.setExtra(IslemGecmisi.ALAN, dizi)

        val yeni = IslemGecmisi.ekle(
            project, "15.10.2026 14:00:00", "YENI", "Kim", "H", "D", isEmergency = false
        )
        assertEquals(
            "0d717502d7a1eacdaf41b2d88c28fe14c89fef8a4da45c5a4f067cbf4a2b6adb",
            yeni.get("previousHash").asString
        )
        val okunan = IslemGecmisi.oku(project)
        assertEquals(2, okunan.size())
        assertTrue(okunan[0].asJsonObject.get("cihaz").asString == "Bilgisayar")
    }
}
