package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FD-1-revize (Faz 19) — denetim izi ekranının saf birleşim katmanı testleri.
 */
class AuditMergeTest {

    private fun kayit(
        tarih: String,
        action: String,
        kim: String = "Ajan",
        target: String = "Hedef",
        detay: String = "Detay",
        cihaz: String = "Bilgisayar",
        isEmergency: Boolean = false,
        previousHash: String = IslemGecmisi.BASLANGIC_HASH
    ): JsonObject {
        val hash = IslemGecmisi.masaustuHash(tarih, action, kim, target, detay, previousHash, isEmergency)
        return JsonObject().apply {
            addProperty("tarih", tarih)
            addProperty("kim", kim)
            addProperty("action", action)
            addProperty("target", target)
            addProperty("detay", detay)
            addProperty("cihaz", cihaz)
            addProperty("previousHash", previousHash)
            addProperty("currentHash", hash)
            addProperty("isEmergency", isEmergency)
        }
    }

    private fun satir(
        tarih: String,
        action: String = "X",
        target: String = "H",
        detay: String = "D",
        kim: String = "Ajan",
        cihaz: String = IslemGecmisi.CIHAZ_TABLET,
        hash: String = "",
        hashGecerli: Boolean = true,
        kaynak: String = AuditSatir.KAYNAK_YEREL
    ) = AuditSatir(tarih, kim, action, target, detay, cihaz, IslemGecmisi.BASLANGIC_HASH, hash, false, kaynak, hashGecerli)

    // ── islem_gecmisi okuma + doğrulama ───────────────────────────────────────

    @Test
    fun fromIslemGecmisi_gecerliZincir_tumuDogrulanir() {
        val a = kayit("15.10.2026 10:00:00", "A1")
        val b = kayit("15.10.2026 10:00:01", "A2", previousHash = a.get("currentHash").asString)
        val c = kayit("15.10.2026 10:00:02", "A3", isEmergency = true, previousHash = b.get("currentHash").asString)
        val dizi = JsonArray().apply { add(a); add(b); add(c) }

        val satirlar = AuditMerge.fromIslemGecmisi(dizi)
        assertEquals(3, satirlar.size)
        assertTrue(satirlar.all { it.hashGecerli })
        assertEquals(AuditSatir.KAYNAK_ISLEM, satirlar[0].kaynak)
        assertTrue(satirlar[2].isEmergency)
    }

    @Test
    fun fromIslemGecmisi_bozukHash_kayitSilinmezIsaretlenir() {
        val a = kayit("15.10.2026 10:00:00", "A1")
        val b = kayit("15.10.2026 10:00:01", "A2", previousHash = a.get("currentHash").asString)
        // Manipülasyon: detay değiştirilir, hash aynı bırakılır
        b.addProperty("detay", "DEGISTIRILDI")
        val dizi = JsonArray().apply { add(a); add(b) }

        val satirlar = AuditMerge.fromIslemGecmisi(dizi)
        assertEquals(2, satirlar.size) // silinmedi
        assertTrue(satirlar[0].hashGecerli)
        assertFalse(satirlar[1].hashGecerli)
        assertEquals("DEGISTIRILDI", satirlar[1].detay)
    }

    @Test
    fun fromIslemGecmisi_kopukPreviousHashBaglantisi_isaretlenir() {
        val a = kayit("15.10.2026 10:00:00", "A1")
        val b = kayit("15.10.2026 10:00:01", "A2") // genesis'ten başlar → zincir kopuk
        val dizi = JsonArray().apply { add(a); add(b) }

        val satirlar = AuditMerge.fromIslemGecmisi(dizi)
        assertTrue(satirlar[0].hashGecerli)
        assertFalse(satirlar[1].hashGecerli) // hash doğru ama bağlantı kopuk
    }

    // ── Yerel zincir okuma ────────────────────────────────────────────────────

    @Test
    fun fromYerel_gecerliZincir_yerelHashFormuluyleDogrulanir() {
        val e1 = AuditLogger.AuditEntry(
            timestamp = "15.10.2026 10:00:00", action = "A1", user = "Tablet",
            target = "H", details = "D", previousHash = IslemGecmisi.BASLANGIC_HASH
        ).apply { currentHash = AuditLogger.entryHash(this) }
        val e2 = AuditLogger.AuditEntry(
            timestamp = "15.10.2026 10:00:01", action = "A2", user = "Tablet",
            target = "H", details = "D", previousHash = e1.currentHash
        ).apply { currentHash = AuditLogger.entryHash(this) }

        val satirlar = AuditMerge.fromYerel(listOf(e1, e2))
        assertEquals(2, satirlar.size)
        assertTrue(satirlar.all { it.hashGecerli })
        assertEquals(AuditSatir.KAYNAK_YEREL, satirlar[0].kaynak)
        assertEquals(IslemGecmisi.CIHAZ_TABLET, satirlar[0].cihaz)
    }

    @Test
    fun fromYerel_yerelVeMasaustuHashFarkliAyrilir() {
        // Aynı mantıksal kayıt: yerel formül ("true", Build.MODEL) ≠ masaüstü formül ("True", kim)
        val tarih = "15.10.2026 10:00:00"
        val yerelHash = AuditLogger.entryHash(
            AuditLogger.AuditEntry(
                timestamp = tarih, action = "A1", user = "Pixel Tablet",
                target = "H", details = "D", previousHash = IslemGecmisi.BASLANGIC_HASH
            ).apply { currentHash = "" }
        )
        val masaustu = kayit(tarih, "A1", kim = "Dr. X")
        assertFalse(yerelHash == masaustu.get("currentHash").asString)
    }

    // ── Union ─────────────────────────────────────────────────────────────────

    @Test
    fun union_ayniCurrentHash_tekKayit_islemOncelikli() {
        val hash = "abc123"
        val islem = listOf(satir("15.10.2026 10:00:00", hash = hash, kaynak = AuditSatir.KAYNAK_ISLEM))
        val yerel = listOf(satir("15.10.2026 10:00:00", hash = hash, kaynak = AuditSatir.KAYNAK_YEREL))

        val birlesik = AuditMerge.union(islem, yerel)
        assertEquals(1, birlesik.size)
        assertEquals(AuditSatir.KAYNAK_ISLEM, birlesik[0].kaynak)
    }

    @Test
    fun union_ayniIcerikFarkliHash_tekKayit_islemOncelikli() {
        // logAction aynı tarih/action/target/detay'la iki kayıt üretir ama kim/zincir farklı
        val islem = listOf(
            satir("15.10.2026 10:00:00", action = "A1", kim = "Dr. X", hash = "h-masaustu", kaynak = AuditSatir.KAYNAK_ISLEM)
        )
        val yerel = listOf(
            satir("15.10.2026 10:00:00", action = "A1", kim = "Pixel Tablet", hash = "h-yerel", kaynak = AuditSatir.KAYNAK_YEREL)
        )

        val birlesik = AuditMerge.union(islem, yerel)
        assertEquals(1, birlesik.size)
        assertEquals("Dr. X", birlesik[0].kim)
    }

    @Test
    fun union_farkliKayitlar_korunur() {
        val islem = listOf(satir("15.10.2026 10:00:00", action = "A1", hash = "h1"))
        val yerel = listOf(satir("15.10.2026 11:00:00", action = "B1", hash = "h2"))

        val birlesik = AuditMerge.union(islem, yerel)
        assertEquals(2, birlesik.size)
    }

    @Test
    fun union_tarihDescSiralamasi() {
        val islem = listOf(
            satir("15.10.2026 09:00:00", action = "ESKI"),
            satir("15.10.2026 12:00:00", action = "ORTA")
        )
        val yerel = listOf(satir("15.10.2026 15:00:00", action = "YENI"))

        val birlesik = AuditMerge.union(islem, yerel)
        assertEquals(listOf("YENI", "ORTA", "ESKI"), birlesik.map { it.action })
    }

    @Test
    fun union_parseEdilemeyenTarih_sonaDuser() {
        val islem = listOf(
            satir("bozuk-tarih", action = "BOZUK"),
            satir("15.10.2026 10:00:00", action = "GECERLI")
        )
        val birlesik = AuditMerge.union(islem, emptyList())
        assertEquals(listOf("GECERLI", "BOZUK"), birlesik.map { it.action })
    }

    @Test
    fun parseTarihEpoch_bicimler() {
        val epoch = AuditMerge.parseTarihEpoch("15.10.2026 10:00:00")
        assertTrue(epoch != null && epoch > 0)
        assertEquals(null, AuditMerge.parseTarihEpoch("2026-10-15T10:00:00"))
        assertEquals(null, AuditMerge.parseTarihEpoch(""))
        assertEquals(null, AuditMerge.parseTarihEpoch(null))
    }

    @Test
    fun icerikAnahtari_alanlarKatilir() {
        val s = satir("15.10.2026 10:00:00", action = "A", target = "T", detay = "D")
        assertEquals("15.10.2026 10:00:00|A|T|D", AuditMerge.icerikAnahtari(s))
    }
}
