package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.labmate.app.data.Ingredient
import com.labmate.app.data.JsonExtras
import com.labmate.app.data.Procedure
import com.labmate.app.data.ProcedureStep
import com.labmate.app.data.Project
import com.labmate.app.data.TimerStep
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Faz 10d — Prosedür paylaşım/kopyalama testleri.
 *
 * Masaüstü karşılığı: `LabMate_Projesi/tests/test_copy_prosedur.py`
 * (engel sebepleri, kapı sırası, `_benzersiz_prosedur_ad` serisi, deep copy
 * izolasyonu, üyelik union'ı ve `ok` matrisi birebir parite hedeflenir).
 */
class ProcedureShareTest {

    @After
    fun temizle() {
        JsonExtras.forget(JsonExtras.PROJECT, "kaynak")
        JsonExtras.forget(JsonExtras.PROJECT, "hedef")
    }

    // ── yardımcılar ─────────────────────────────────────────────────────────

    private fun proje(
        id: String,
        ad: String = "Proje $id",
        prosedurler: List<Procedure> = emptyList(),
        baslangic: String = "01.01.2026 10:00"
    ): Project = Project(
        id = id,
        ad = ad,
        baslangic = baslangic,
        procedures = CopyOnWriteArrayList(prosedurler)
    )

    private fun kaynakProsedur(ad: String = "Sterilizasyon"): Procedure = Procedure(
        ad = ad,
        malzemeler = CopyOnWriteArrayList(listOf(Ingredient("Etil Alkol", "70", "%"))),
        beklemeler = CopyOnWriteArrayList(listOf(TimerStep(label = "Bekle", durationSeconds = 60))),
        adimlar = "Masayı temizle",
        protocolSteps = CopyOnWriteArrayList(listOf(ProcedureStep(type = "ACTION", action = "Sterilize et"))),
        experimentId = "deney_77"
    )

    private fun uye(vararg kayitlar: Triple<String, String, String>): JsonArray {
        val dizi = JsonArray()
        for ((ad, email, rol) in kayitlar) {
            val o = JsonObject()
            o.addProperty("ad", ad)
            o.addProperty("email", email)
            o.addProperty("rol", rol)
            dizi.add(o)
        }
        return dizi
    }

    private fun uyeleriAyarla(p: Project, dizi: JsonArray) {
        p.setExtra("uyeler", dizi)
    }

    // ── 1) benzersizProsedurAd — `_benzersiz_prosedur_ad` paritesi ─────────

    @Test
    fun benzersizProsedurAd_yoklama_ve_kopya_sirasi() {
        assertEquals("X", benzersizProsedurAd(emptySet(), "X"))
        assertEquals("Ad", benzersizProsedurAd(setOf("Ad (kopya)"), "Ad"))

        assertEquals("X (kopya)", benzersizProsedurAd(setOf("X"), "X"))
        assertEquals("X (kopya 2)", benzersizProsedurAd(setOf("X", "X (kopya)"), "X"))
        assertEquals(
            "X (kopya 3)",
            benzersizProsedurAd(setOf("X", "X (kopya)", "X (kopya 2)"), "X")
        )
    }

    @Test
    fun benzersizProsedurAd_yirminci_kadar_ve_sonunda_epoch() {
        val kismi = setOf("Ad", "Ad (kopya)") + (2..19).map { "Ad (kopya $it)" }
        assertEquals("Ad (kopya 20)", benzersizProsedurAd(kismi, "Ad"))

        val dolu = setOf("Ad", "Ad (kopya)") + (2..20).map { "Ad (kopya $it)" }
        val sonuc = benzersizProsedurAd(dolu, "Ad")
        assertTrue("epoch'lu ad beklenir: $sonuc", Regex("^Ad \\(kopya \\d{10,}\\)$").matches(sonuc))
        assertTrue(
            sonuc.removePrefix("Ad (kopya ").removeSuffix(")")
                .toLong() >= System.currentTimeMillis() / 1000 - 60
        )
    }

    // ── 2) kopyalamaCalistir — engel sebepleri (her biri ayrı test) ────────

    @Test
    fun kopyalamaCalistir_kendine_kopyalanamaz() {
        val kaynak = proje("kaynak")
        val sonuc = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynakProsedur(),
            hedefIdleri = listOf("kaynak"),
            tumProjeler = listOf(kaynak),
            benimKimligim = ProfileIdentity()
        )
        assertEquals(listOf("kendine_kopyalanamaz"), sonuc.atlanan.map { it.sebep })
        assertTrue(sonuc.eklenen.isEmpty())
        assertFalse(sonuc.ok)
        assertEquals("hedeflere_kopyalanamadi", sonuc.hata)
    }

    @Test
    fun kopyalamaCalistir_gecersiz_hedef_bos_id() {
        val kaynak = proje("kaynak")
        val bos = proje("", ad = "Id Bos")
        val sonuc = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynakProsedur(),
            hedefIdleri = listOf(""),
            tumProjeler = listOf(kaynak, bos),
            benimKimligim = ProfileIdentity()
        )
        assertEquals(listOf("gecersiz_hedef"), sonuc.atlanan.map { it.sebep })
        assertTrue(sonuc.eklenen.isEmpty())
    }

    @Test
    fun kopyalamaCalistir_proje_bulunamadi() {
        val kaynak = proje("kaynak")
        val sonuc = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynakProsedur(),
            hedefIdleri = listOf("proj_yok"),
            tumProjeler = listOf(kaynak),
            benimKimligim = ProfileIdentity()
        )
        assertEquals(listOf("proje_bulunamadi"), sonuc.atlanan.map { it.sebep })
        assertTrue(sonuc.eklenen.isEmpty())
    }

    @Test
    fun kopyalamaCalistir_uye_degilsin() {
        val kaynak = proje("kaynak")
        val yabanci = proje("yabanci")
        uyeleriAyarla(yabanci, uye(Triple("Veli Kaya", "veli@ornek", "member")))

        val sonuc = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynakProsedur(),
            hedefIdleri = listOf("yabanci"),
            tumProjeler = listOf(kaynak, yabanci),
            benimKimligim = ProfileIdentity(ad = "Test User", email = "test.user@ornek.com")
        )
        assertEquals(listOf("uye_degilsin"), sonuc.atlanan.map { it.sebep })
        assertTrue(sonuc.eklenen.isEmpty())
        assertTrue(yabanci.procedures.isEmpty())
    }

    @Test
    fun kopyalamaCalistir_bozuk_liste_okunamayan_proje() {
        val kaynak = proje("kaynak")
        val bozuk = proje("bozuk")
        bozuk.loadError = "şifre çözülemedi"

        val sonuc = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynakProsedur(),
            hedefIdleri = listOf("bozuk"),
            tumProjeler = listOf(kaynak, bozuk),
            benimKimligim = ProfileIdentity()
        )
        assertEquals(listOf("bozuk_liste"), sonuc.atlanan.map { it.sebep })
        assertTrue(sonuc.eklenen.isEmpty())
        assertTrue(bozuk.procedures.isEmpty())
    }

    @Test
    fun kopyalamaCalistir_kapi_sirasi_masaustu_ile_ayni() {
        val kaynak = proje("kaynak")

        val bosId = proje("", ad = "Id Bos")
        uyeleriAyarla(bosId, uye(Triple("Veli Kaya", "", "member")))

        val yabanci = proje("yabanci")
        uyeleriAyarla(yabanci, uye(Triple("Veli Kaya", "", "member")))
        yabanci.loadError = "liste de bozuk" // kapı sırası: üyelik listeden önce

        val bozuk = proje("bozuk")
        bozuk.loadError = "bozuk"

        val sonuc = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynakProsedur(),
            hedefIdleri = listOf("proj_olmayan", "kaynak", "", "yabanci", "bozuk"),
            tumProjeler = listOf(kaynak, bosId, yabanci, bozuk),
            benimKimligim = ProfileIdentity(ad = "Test User", email = "test@ornek")
        )

        assertEquals(
            listOf(
                "proje_bulunamadi",
                "kendine_kopyalanamaz",
                "gecersiz_hedef",
                "uye_degilsin",
                "bozuk_liste"
            ),
            sonuc.atlanan.map { it.sebep }
        )
        assertTrue(sonuc.eklenen.isEmpty())
        assertTrue(bozuk.procedures.isEmpty())
    }

    // ── 3) Deep copy izolasyonu + referans temizliği ────────────────────────

    @Test
    fun proseduruKopyala_deep_copy_kaynak_degismez() {
        val kaynak = kaynakProsedur()
        JsonExtras.put(JsonExtras.PROCEDURE, kaynak.id, "original_ad", JsonPrimitive("Eski Ad"))
        val hedef = proje("hedef")

        val kopya = proseduruKopyala(kaynak, hedef)

        assertNotEquals(kaynak.id, kopya.id)
        assertEquals("Sterilizasyon", kopya.ad)
        assertNull("experiment_id temizlenir (masaüstü bagli_deney_id)", kopya.experimentId)
        assertEquals("deney_77", kaynak.experimentId)
        assertFalse(
            JsonExtras.snapshot(JsonExtras.PROCEDURE, kopya.id).containsKey("original_ad")
        )
        assertTrue(
            JsonExtras.snapshot(JsonExtras.PROCEDURE, kaynak.id).containsKey("original_ad")
        )

        // Kopya üzerinde değişiklik → kaynak ETKİLENMEMELİ
        kopya.ad = "Kopya Adı"
        kopya.adimlar = "DEĞİŞTİ"
        kopya.malzemeler[0].miktar = "99"
        kopya.protocolSteps[0] = kopya.protocolSteps[0].copy(action = "DEĞİŞTİ")
        kopya.beklemeler[0].durationSeconds = 5

        assertEquals("Sterilizasyon", kaynak.ad)
        assertEquals("Masayı temizle", kaynak.adimlar)
        assertEquals("70", kaynak.malzemeler[0].miktar)
        assertEquals("Sterilize et", kaynak.protocolSteps[0].action)
        assertEquals(60, kaynak.beklemeler[0].durationSeconds)
        assertNotEquals(kopya.malzemeler[0], kaynak.malzemeler[0])
        assertNotEquals(kopya.protocolSteps[0], kaynak.protocolSteps[0])
    }

    // ── Madde 7 — kopyada kaynak deney adı ──────────────────────────────────

    @Test
    fun kopyada_kaynak_deney_adi_korunur() {
        val kaynak = proje("kaynak", prosedurler = listOf(kaynakProsedur()))
        kaynak.experiments.add(
            com.labmate.app.data.Experiment(id = "deney_77", ad = "PCR Deneyi", planlananBitis = "01.01.2026")
        )
        val hedef = proje("hedef")

        val sonuc = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynak.procedures[0],
            hedefIdleri = listOf("hedef"),
            tumProjeler = listOf(kaynak, hedef),
            benimKimligim = ProfileIdentity()
        )

        assertEquals(1, sonuc.eklenen.size)
        val kopya = sonuc.eklenen[0].kopya
        assertNull("masaüstü bagli_deney_id temizliği sürüyor", kopya.experimentId)
        assertEquals("PCR Deneyi", kopya.sourceExperimentName)
        assertNull(kaynak.procedures[0].sourceExperimentName)
    }

    @Test
    fun kopyada_kaynak_deney_adi_deney_yokken_kendi_degerini_korur() {
        val hedef = proje("hedef")

        // kaynak zaten bir kopyaysa (experiment_id yok) etiket kaybolmaz
        val kopyaninKopyasi = proseduruKopyala(
            Procedure(ad = "Kopyanın Kopyası", sourceExperimentName = "Önceki Deney"),
            hedef,
            kaynakProje = Project(id = "bos-kaynak", ad = "Kaynak")
        )
        assertEquals("Önceki Deney", kopyaninKopyasi.sourceExperimentName)

        // experiment_id var ama kaynak projede öyle bir deney yoksa etiket üretilmez
        val deneyiOlmayan = proseduruKopyala(
            Procedure(ad = "P", experimentId = "olmayan-deney"),
            hedef,
            kaynakProje = Project(id = "k2", ad = "K2")
        )
        assertNull(deneyiOlmayan.sourceExperimentName)
    }

    @Test
    fun proseduruKopyala_hedefteki_ad_cakisirsa_benzersiz_ad() {
        val kaynak = kaynakProsedur("Sterilizasyon")
        val hedef = proje("hedef", prosedurler = listOf(kaynakProsedur("Sterilizasyon")))

        val kopya = proseduruKopyala(kaynak, hedef)
        assertEquals("Sterilizasyon (kopya)", kopya.ad)
        // saf fonksiyon hedefe kendisi eklemez
        assertEquals(listOf("Sterilizasyon"), hedef.procedures.map { it.ad })
    }

    @Test
    fun proseduruKopyala_kaynak_listede_degil_hedefe_planlanir() {
        val kaynak = kaynakProsedur()
        val hedef = proje("hedef", prosedurler = listOf(kaynakProsedur("Mevcut")))

        val plan = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynak,
            hedefler = listOf(hedef),
            benimKimligim = ProfileIdentity()
        )

        assertTrue(plan.ok)
        assertEquals(1, plan.toplam)
        assertEquals("hedef", plan.eklenen[0].projectId)
        assertEquals("Sterilizasyon", plan.eklenen[0].ad)
        // saf fonksiyon yazım yapmaz → hedef hâlâ 1 prosedür
        assertEquals(listOf("Mevcut"), hedef.procedures.map { it.ad })
        assertEquals(listOf("Sterilizasyon"), listOf(plan.eklenen[0].kopya.ad))
    }

    // ── 4) Üyelik kapısı ────────────────────────────────────────────────────

    @Test
    fun uyelik_kapisi_uyeler_yoksa_tek_kullanici_modeli_gecer() {
        // Android'de `uyeler` alanı hiç yok → bilinçli genişletme: üye varsayılır.
        val p = proje("hedef")
        assertTrue(kopyalanabilirUyelik(p, ProfileIdentity()))
        assertTrue(
            kopyalanabilirUyelik(p, ProfileIdentity(ad = "Yabancı Kişi", email = "baskasi@ornek"))
        )
    }

    @Test
    fun uyelik_kapisi_uc_kriter_rol_ad_eposta() {
        val kimlik = ProfileIdentity(ad = "Test User", email = "test.user@ornek.com")

        val rol = proje("rol")
        uyeleriAyarla(rol, uye(Triple("Bambaşka Kişi", "olmaz@ornek", "owner")))
        assertTrue(kopyalanabilirUyelik(rol, kimlik))

        val ad = proje("ad")
        uyeleriAyarla(ad, uye(Triple("Dr. Test User", "farkli@ornek.com", "member")))
        assertTrue(kopyalanabilirUyelik(ad, kimlik))

        val eposta = proje("eposta")
        uyeleriAyarla(eposta, uye(Triple("Yabancı Kişi", "TEST.USER@ORNEK.COM", "member")))
        assertTrue(kopyalanabilirUyelik(eposta, kimlik))

        val hayir = proje("hayir")
        uyeleriAyarla(hayir, uye(Triple("Veli Kaya", "veli@ornek", "member")))
        assertFalse(kopyalanabilirUyelik(hayir, kimlik))
    }

    /**
     * Faz 10d kararı (b): `rol == "owner"` **otomatik üyelik sayılır.**
     *
     * Gerekçe: talep birebir "katılımcısı **veya sahibi** olduğum projeler".
     * Android'de `owner` olduğu hâlde `uyeler` listesinde `ad`/`email`
     * eşleşmeyen bir kayıt mantıksızdır → sahip her koşulda kopyalanabilir.
     * Ad/e-posta **hiç** uyuşmuyorken yalnızca rolden geçtiği için bu test
     * kuralı tek başına kanıtlar (masaüstündeki 2 kriterden bilinçli genişletme).
     */
    @Test
    fun uyelik_kapisi_owner_rolu_ad_eposta_uyusmasa_bile_gecer() {
        // Ad: "Veli Kaya" ≠ "Test User", eposta: "veli@ornek" ≠ "test.user@ornek.com"
        val p = proje("sahip")
        uyeleriAyarla(p, uye(Triple("Veli Kaya", "veli@ornek", "owner")))
        assertTrue(kopyalanabilirUyelik(p, ProfileIdentity(ad = "Test User", email = "test.user@ornek.com")))

        // Aynı kayıt `member` olsaydı geçmezdi → kriter gerçekten rol.
        val uyeOlan = proje("uye-olan")
        uyeleriAyarla(uyeOlan, uye(Triple("Veli Kaya", "veli@ornek", "member")))
        assertFalse(kopyalanabilirUyelik(uyeOlan, ProfileIdentity(ad = "Test User", email = "test.user@ornek.com")))
    }

    @Test
    fun uyelik_kapisi_bos_uyeler_arastirmacilar_metnine_duser() {
        val kimlik = ProfileIdentity(ad = "Test User", email = "")

        val uyeleriYokAmaArastirmacilarVar = proje("p1")
        uyeleriYokAmaArastirmacilarVar.setExtra("uyeler", JsonArray())
        uyeleriYokAmaArastirmacilarVar.setExtra("arastirmacilar", JsonPrimitive("Dr. Test User"))
        assertTrue(kopyalanabilirUyelik(uyeleriYokAmaArastirmacilarVar, kimlik))

        val yabanciMetin = proje("p2")
        yabanciMetin.setExtra("uyeler", JsonArray())
        yabanciMetin.setExtra("arastirmacilar", JsonPrimitive("Veli Kaya"))
        assertFalse(kopyalanabilirUyelik(yabanciMetin, kimlik))
    }

    @Test
    fun uyelik_kapisi_eski_proje_kumesi_union() {
        val p = proje("p1")
        uyeleriAyarla(p, uye(Triple("Veli Kaya", "veli@ornek", "member")))
        assertFalse(kopyalanabilirUyelik(p, ProfileIdentity(ad = "Test User")))
        assertTrue(
            kopyalanabilirUyelik(
                p,
                ProfileIdentity(ad = "Test User"),
                eskiKume = setOf("p1")
            )
        )
    }

    // ── kopyalanabilirProjeler ──────────────────────────────────────────────

    @Test
    fun kopyalanabilirProjeler_kaynak_haric_ve_sirali() {
        val kaynak = proje("kaynak", ad = "Kaynak", baslangic = "01.05.2026 00:00")
        val alfa = proje("p_alfa", ad = "alfa", baslangic = "01.03.2026 00:00")
        val zeta = proje("p_zeta", ad = "zeta", baslangic = "01.03.2026 00:00")
        val beta = proje("p_beta", ad = "Beta", baslangic = "01.01.2026 00:00")
        val kirli = proje("p_kirli", ad = "yanlış", baslangic = "bozuk-tarih")

        val sonuc = kopyalanabilirProjeler(
            tumProjeler = listOf(kirli, beta, kaynak, zeta, alfa),
            kaynakProjectId = "kaynak",
            benimKimligim = ProfileIdentity()
        )

        assertEquals(listOf("p_alfa", "p_zeta", "p_beta", "p_kirli"), sonuc.map { it.id })
        assertFalse(sonuc.any { it.id == "kaynak" })
    }

    @Test
    fun kopyalanabilirProjeler_uyelik_kapisiyla_filtreler() {
        val kaynak = proje("kaynak")
        val uyeProje = proje("uye")
        uyeleriAyarla(uyeProje, uye(Triple("Test User", "", "member")))
        val yabanci = proje("yabanci")
        uyeleriAyarla(yabanci, uye(Triple("Veli Kaya", "veli@ornek", "member")))

        val sonuc = kopyalanabilirProjeler(
            tumProjeler = listOf(kaynak, uyeProje, yabanci),
            kaynakProjectId = "kaynak",
            benimKimligim = ProfileIdentity(ad = "Test User")
        )
        assertEquals(listOf("uye"), sonuc.map { it.id })
    }

    // ── seciliHedefProjeler — paylaş diyaloğu onay filtresi (Faz 10d kararı 3) ──

    @Test
    fun seciliHedefProjeler_isaretlenenleri_aday_sirasiyla_dondurur() {
        val adaylar = listOf(proje("p1"), proje("p2"), proje("p3"), proje("p4"))

        val sonuc = seciliHedefProjeler(adaylar, setOf("p4", "p2"))

        // Sıra: seçim setinin değil, aday listesinin sırası korunur (UI'daki satır sırası).
        assertEquals(listOf("p2", "p4"), sonuc.map { it.id })
    }

    @Test
    fun seciliHedefProjeler_bos_secim_ve_guncelde_olmayan_id_bos_birakir() {
        val adaylar = listOf(proje("p1"), proje("p2"))

        assertTrue(seciliHedefProjeler(adaylar, emptySet()).isEmpty())
        // Diyaloğun aday listesi yeniden hesaplandığında seçimde kalan artık id'ler
        // sessizce elenir → buton metni/sonuç sayımı şişmez.
        assertTrue(seciliHedefProjeler(adaylar, setOf("silinmis", "p1")).map { it.id } == listOf("p1"))
        assertTrue(seciliHedefProjeler(emptyList(), setOf("p1")).isEmpty())
    }

    @Test
    fun seciliHedefProjeler_onay_sonrasindaki_hedefSayisiShareOutcomeToplamiIleAyni() {
        val kaynak = proje("kaynak")
        val a = proje("proj_a")
        val b = proje("proj_b")
        val adaylar = kopyalanabilirProjeler(
            tumProjeler = listOf(kaynak, a, b),
            kaynakProjectId = "kaynak",
            benimKimligim = ProfileIdentity()
        )
        val secili = seciliHedefProjeler(adaylar, setOf("proj_b"))

        val sonuc = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynakProsedur(),
            hedefler = secili,
            benimKimligim = ProfileIdentity()
        )

        // Diyaloğun "Kopyala (N)" metni ile sonuçtaki "N proje" sayısı aynı olmalı.
        assertEquals(secili.size, 1)
        assertEquals(secili.size, sonuc.toplam)
        assertEquals(1, sonuc.eklenen.size)
        assertTrue(sonuc.ok)
    }

    // ── 5) Kısmi başarı + ok matrisi ────────────────────────────────────────

    @Test
    fun kopyalamaCalistir_uc_hedeften_biri_engelli_kismi_basari() {
        val kaynak = proje("kaynak")
        val a = proje("proj_a", prosedurler = listOf(kaynakProsedur("Mevcut A")))
        val b = proje("proj_b")
        uyeleriAyarla(b, uye(Triple("Veli Kaya", "veli@ornek", "member")))
        val c = proje("proj_c")

        val sonuc = kopyalamaCalistir(
            kaynakProjectId = "kaynak",
            kaynakProcedure = kaynakProsedur(),
            hedefIdleri = listOf("proj_a", "proj_b", "proj_c"),
            tumProjeler = listOf(kaynak, a, b, c),
            benimKimligim = ProfileIdentity(ad = "Test User", email = "test.user@ornek.com")
        )

        assertEquals(2, sonuc.eklenen.size)
        assertEquals(2, sonuc.toplam)
        assertEquals(1, sonuc.atlanan.size)
        assertEquals(listOf("proj_a", "proj_c"), sonuc.eklenen.map { it.projectId })
        assertEquals(listOf("proj_b"), sonuc.atlanan.map { it.projectId })
        assertEquals(listOf("uye_degilsin"), sonuc.atlanan.map { it.sebep })
        assertTrue("karışık sonuç ok=true", sonuc.ok)
        assertNull(sonuc.hata)

        // Saf fonksiyon yazım yapmaz → hedef listeleri değişmez; kopyalar plandadır.
        assertEquals(listOf("Mevcut A"), a.procedures.map { it.ad })
        assertTrue(b.procedures.isEmpty())
        assertTrue(c.procedures.isEmpty())
        assertEquals(listOf("Sterilizasyon", "Sterilizasyon"), sonuc.eklenen.map { it.kopya.ad })

        // ViewModel'in yaptığı yazım: plan hedeflere uygulanır → mevcutlar korunur.
        sonuc.eklenen.forEach { h ->
            val p = listOf(a, b, c).first { it.id == h.projectId }
            p.procedures.add(h.kopya)
        }
        assertEquals(listOf("Mevcut A", "Sterilizasyon"), a.procedures.map { it.ad })
        assertEquals(listOf("Sterilizasyon"), c.procedures.map { it.ad })
        assertTrue(b.procedures.isEmpty())
        assertNotEquals(a.procedures[1].id, c.procedures[0].id)
    }

    @Test
    fun shareOutcome_ok_matrisi_masaustu_ile_ayni() {
        // (a) tüm hedefler atlandı → ok=false + hata
        val hepsiAtlandi = ShareOutcome(
            eklenen = emptyList(),
            atlanan = listOf(Skipped("x", ShareSebep.UYE_DEGILSIN))
        )
        assertFalse(hepsiAtlandi.ok)
        assertEquals("hedeflere_kopyalanamadi", hepsiAtlandi.hata)

        // (b) hiç hedef yok → ok=true, hata anahtarı yok
        val bos = ShareOutcome()
        assertTrue(bos.ok)
        assertNull(bos.hata)
        assertEquals(0, bos.toplam)

        // (c) karışık → ok=true, toplam == len(eklenen)
        val karisik = ShareOutcome(
            eklenen = listOf(
                ShareTarget("a", "Ad", Procedure(ad = "Ad")),
                ShareTarget("b", "Ad", Procedure(ad = "Ad"))
            ),
            atlanan = listOf(Skipped("c", ShareSebep.BOZUK_LISTE))
        )
        assertTrue(karisik.ok)
        assertNull(karisik.hata)
        assertEquals(2, karisik.toplam)
        assertEquals(karisik.eklenen.size, karisik.toplam)
    }

    // ── 6) Salt okunur açılış + paylaş butonu konumu (kaynak kilidi) ────────

    private fun ekranKaynagi(): String {
        val nispeti = "src/main/java/com/labmate/app/ui/screens/ProcedureScreen.kt"
        var dizin: File? = File(".").absoluteFile
        while (dizin != null) {
            val mevcut = dizin
            for (aday in listOf(nispeti, "app/$nispeti")) {
                val dosya = File(mevcut, aday)
                if (dosya.isFile) return dosya.readText()
            }
            dizin = mevcut.parentFile
        }
        throw IllegalStateException(
            "ProcedureScreen.kt bulunamadı (cwd=${File(".").absolutePath})"
        )
    }

    @Test
    fun salt_okunur_acilis_ve_bos_prosedur_istisnasi_kilitli() {
        val kaynak = ekranKaynagi()
        assertTrue(
            "dolu prosedür salt okunur açılmalı (isEditing başlangıç değeri false)",
            kaynak.contains("var isEditing by remember { mutableStateOf(false) }")
        )
        assertTrue(
            "yeni prosedür istisnası korunmalı",
            kaynak.contains(
                "if (proc.ad == \"Yeni Prosedür\" && proc.adimlar.isNullOrEmpty() && " +
                    "proc.malzemeler.isNullOrEmpty() && protocolSteps.isEmpty())"
            )
        )
    }

    @Test
    fun paylas_butonu_yalniz_salt_okunur_modda() {
        val kaynak = ekranKaynagi()
        val actionsBas = kaynak.indexOf("actions = {")
        assertTrue("TopAppBar actions bloğu bulunamadı", actionsBas > 0)
        val actionsSon = kaynak.indexOf("colors = TopAppBarDefaults", actionsBas)
        assertTrue("actions bloğu kapatılamadı", actionsSon > actionsBas)
        val actions = kaynak.substring(actionsBas, actionsSon)

        val dallanma = actions.indexOf("else if (!isEditing)")
        assertTrue("salt okunur dalı bulunamadı", dallanma > 0)

        val duzenlemeDali = actions.substring(0, dallanma)
        val saltOkunurDali = actions.substring(dallanma)

        assertFalse(
            "paylaş butonu düzenleme modunda GÖRÜNMEMELİ",
            duzenlemeDali.contains("Icons.Rounded.Share")
        )
        assertTrue(
            "kalem salt okunur dalında kalmalı",
            saltOkunurDali.contains("Icons.Rounded.Edit")
        )
        assertTrue(
            "paylaş butonu kalemin yanında (salt okunur dalında) olmalı",
            saltOkunurDali.contains("Icons.Rounded.Share")
        )
        val kalem = saltOkunurDali.indexOf("Icons.Rounded.Edit")
        val paylasim = saltOkunurDali.indexOf("Icons.Rounded.Share")
        assertTrue("kalem paylaş butonundan önce gelmeli", kalem in 0 until paylasim)
    }
}
