package com.labmate.app.logic

import com.google.gson.Gson
import com.labmate.app.data.Project
import com.labmate.app.data.TodoItem
import com.labmate.app.data.captureUnknownFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Masaüstü `tests/test_yapilacak_atama.py` davranış kilitlerinin Android portu.
 * Kaynaklar: `core/backend_web.py`, `core/panels_proje.py`, `core/uyeler.py`.
 */
class AssignNormalizeTest {

    private val gson = Gson()
    private var sayac = 0

    // ── yardımcılar ──────────────────────────────────────────────────────────

    private fun uye(ad: String, unvan: String = "", email: String? = null): String {
        val e = if (email == null) "null" else "\"$email\""
        return """{"ad":"$ad","unvan":"$unvan","email":$e,"rol":"member"}"""
    }

    private fun proje(uyeler: String = "", arastirmacilar: String? = null): Project {
        val id = "p-${++sayac}"
        val ham = buildString {
            append("{\"id\":\"$id\",\"ad\":\"Deneme\"")
            if (arastirmacilar != null) append(",\"arastirmacilar\":\"").append(arastirmacilar).append("\"")
            if (uyeler.isNotEmpty()) append(",\"uyeler\":[").append(uyeler).append("]")
            append("}")
        }
        val p = gson.fromJson(ham, Project::class.java)
        captureUnknownFields(p, ham)
        return p
    }

    private fun gorev(
        id: String,
        atama: List<String> = emptyList(),
        assignee: String = "",
        tamamlandi: Boolean = false,
        tamamlayan: String = "",
    ) = TodoItem(
        id = id,
        task = "Görev $id",
        assignee = assignee,
        assignedTo = CopyOnWriteArrayList(atama),
        completedBy = tamamlayan,
        done = tamamlandi,
    )

    // ── 1) _metin_deger ──────────────────────────────────────────────────────

    @Test
    fun metinDegerSadeceStringKabulEder() {
        assertEquals("Veli", AssignNormalize.metinDeger("  Veli  "))
        assertEquals("", AssignNormalize.metinDeger(""))
        assertEquals("", AssignNormalize.metinDeger(null))
        assertEquals("", AssignNormalize.metinDeger(5))
        assertEquals("", AssignNormalize.metinDeger(mapOf("ad" to "x")))
    }

    // ── 2) _dedupe_adlar ─────────────────────────────────────────────────────

    @Test
    fun dedupeAdlarSiraKorunurBosAtlanir() {
        assertEquals(
            listOf("B", "A", "C"),
            AssignNormalize.dedupeAdlar(listOf<Any?>("B", "A", "b", null, "", "   ", "A", "C"))
        )
        assertEquals(emptyList<String>(), AssignNormalize.dedupeAdlar(null))
    }

    // ── 3) _unvansiz_metin ───────────────────────────────────────────────────

    @Test
    fun unvansizMetinUnvanVeTekrar() {
        assertEquals(
            "Veli Kaya, Cem",
            AssignNormalize.unvansizMetin("Dr. Veli Kaya, Prof. Dr. Veli Kaya, Öğrenci Cem")
        )
        assertEquals("", AssignNormalize.unvansizMetin(""))
        assertEquals("", AssignNormalize.unvansizMetin(null))
        assertEquals("", AssignNormalize.unvansizMetin(123))
    }

    // ── 4) _kisi_adlari ──────────────────────────────────────────────────────

    @Test
    fun kisiAdlariKendiVeBenHaric() {
        val kaynak = listOf(
            mapOf("ad" to "Test User", "unvan" to "Dr."),
            mapOf("ad" to "Veli Kaya", "unvan" to "Prof. Dr."),
            mapOf("ad" to "Ben"),
            mapOf("ad" to ""),
            "duz-string", // display_ad dict olmayanda ""
        )
        assertEquals(listOf("Veli Kaya"), AssignNormalize.kisiAdlari(kaynak, "Test User"))
        // kendi adı boşken yalnız "ben" ve boş kayıtlar düşer
        assertEquals(
            listOf("Test User", "Veli Kaya"),
            AssignNormalize.kisiAdlari(kaynak, "")
        )
    }

    // ── 5) _atanabilir_kisiler ───────────────────────────────────────────────

    @Test
    fun atanabilirKisilerStringFallbackVeYazimTekrari() {
        assertEquals(
            listOf("Veli Kaya"),
            AssignNormalize.atanabilirKisiler(
                listOf(mapOf("ad" to "Test User", "unvan" to "Dr.")),
                "Dr. Veli Kaya, veli kaya",
                "Test User"
            )
        )
        assertEquals(
            listOf("test user"),
            AssignNormalize.atanabilirKisiler(
                listOf(mapOf("ad" to "test user"), mapOf("ad" to "Dr. Test User"), mapOf("ad" to "Test User")),
                "",
                ""
            )
        )
        assertEquals(
            emptyList<String>(),
            AssignNormalize.atanabilirKisiler(emptyList<Map<String, String>>(), "", "")
        )
    }

    // ── 6) _normalize_assigned_to ────────────────────────────────────────────

    @Test
    fun normalizeBenSiraVeTekrar() {
        assertEquals(
            listOf("Test User", "Veli Kaya", "Cem"),
            AssignNormalize.normalizeAssignedTo(
                listOf("Öğrenci Test User", "Dr. Veli Kaya", "test USER", "Cem"), "Test User"
            )
        )
        assertEquals(
            listOf("Test User"),
            AssignNormalize.normalizeAssignedTo(listOf("Ben", "Test User"), "Test User")
        )
    }

    @Test
    fun normalizeKendiAdimYoksaBenYok() {
        assertEquals(
            listOf("Veli Kaya", "Cem"),
            AssignNormalize.normalizeAssignedTo(listOf("Dr. Veli Kaya", "Öğrenci Cem"), "")
        )
    }

    @Test
    fun normalizeSiraKorunurTekrarTekSatir() {
        assertEquals(
            listOf("Cem", "Veli Kaya", "Ayşe"),
            AssignNormalize.normalizeAssignedTo(listOf("Cem", "Dr. Veli Kaya", "veli kaya", "Ayşe"), "Test User")
        )
        assertEquals(
            listOf("Veli Kaya", "Cem"),
            AssignNormalize.normalizeAssignedTo("Dr. Veli Kaya, Cem", "Test User")
        )
        assertEquals(
            listOf("Cem"),
            AssignNormalize.normalizeAssignedTo(listOf(null, 5, mapOf("ad" to "x"), "Cem"), "Test User")
        )
    }

    @Test
    fun normalizeAlakasizGirdiBos() {
        val girdiler = listOf<Any?>(
            null, "", emptyList<Any?>(), emptyMap<String, Any>(), mapOf("ad" to "Veli"), 7, 2.5, true
        )
        for (g in girdiler) {
            assertEquals("girdi: $g", emptyList<String>(), AssignNormalize.normalizeAssignedTo(g, "Test User"))
        }
    }

    @Test
    fun normalizeKendiAdimBoskenBenKaybolmaz() {
        assertEquals(listOf("Ben", "Cemre"), AssignNormalize.normalizeAssignedTo(listOf("Ben", "Cemre"), ""))
        assertEquals(listOf("Ben", "Cemre"), AssignNormalize.normalizeAssignedTo("Ben, Cemre", ""))
    }

    @Test
    fun normalizePaylasimliKendiGercekAdiBenYapilmaz() {
        val sonuc = AssignNormalize.normalizeAssignedTo(listOf("Ben", "Cemre"), "Bertan yurteri")
        assertEquals(listOf("Bertan yurteri", "Cemre"), sonuc)
        assertTrue(!sonuc.contains("Ben"))
        assertEquals(
            listOf("Bertan yurteri"),
            AssignNormalize.normalizeAssignedTo(listOf("Ben", "Bertan yurteri"), "Bertan yurteri")
        )
    }

    @Test
    fun normalizePaylasimliCoguKisiGercekAdla() {
        val sonuc = AssignNormalize.normalizeAssignedTo(
            listOf("Ben", "Öğrenci Test User", "Dr. Veli Kaya", "test USER", "Cem"), "Test User"
        )
        assertEquals(listOf("Test User", "Veli Kaya", "Cem"), sonuc)
        assertTrue(!sonuc.contains("Ben"))
    }

    // ── 7) _gorev_adlari (JSON-dizi-string) ──────────────────────────────────

    @Test
    fun gorevAdlariJsonDizgiMetniAcilir() {
        assertEquals(listOf("Veli Kaya", "Cem"), AssignNormalize.gorevAdlari("""["Dr. Veli Kaya", "Cem"]""", ""))
        assertEquals(emptyList<String>(), AssignNormalize.gorevAdlari("[]", ""))
        // masaüstü json.loads başarısız → None → [] (Gson lenient kabul etmesin)
        assertEquals(emptyList<String>(), AssignNormalize.gorevAdlari("[abc]", ""))
        assertEquals(emptyList<String>(), AssignNormalize.gorevAdlari("", ""))
        assertEquals(listOf("Veli Kaya"), AssignNormalize.gorevAdlari("Dr. Veli Kaya", ""))
    }

    @Test
    fun gorevAdlariJsonOgesiSayiVeNullBos() {
        assertEquals(emptyList<String>(), AssignNormalize.gorevAdlari("[5]", ""))
        assertEquals(emptyList<String>(), AssignNormalize.gorevAdlari("[null]", ""))
        assertEquals(emptyList<String>(), AssignNormalize.gorevAdlari("[true]", ""))
        assertEquals(emptyList<String>(), AssignNormalize.gorevAdlari("""[{"ad":"Veli"}]""", ""))
    }

    // ── 8) _todo_listele / _todo_tick görünümü ───────────────────────────────

    @Test
    fun listeGorunumuBosLubTire() {
        assertEquals("Veli Kaya, Cem", AssignNormalize.listeGorunumu(listOf("Dr. Veli Kaya", "Cem"), ""))
        assertEquals(AssignNormalize.BOS_GORUNUM, AssignNormalize.listeGorunumu(emptyList<String>(), ""))
        assertEquals(AssignNormalize.BOS_GORUNUM, AssignNormalize.listeGorunumu("", ""))
        assertEquals(AssignNormalize.BEN, AssignNormalize.listeGorunumu(listOf("Ben"), ""))
    }

    @Test
    fun tamamlayanMetniBosBelirtilmedi() {
        assertEquals(AssignNormalize.BELIRTILMEDI, AssignNormalize.tamamlayanMetni("", ""))
        assertEquals(AssignNormalize.BELIRTILMEDI, AssignNormalize.tamamlayanMetni(listOf<Any?>(), ""))
        assertEquals("Test User", AssignNormalize.tamamlayanMetni("Ben", "Test User"))
        assertEquals("Veli Kaya", AssignNormalize.tamamlayanMetni("Dr. Veli Kaya", ""))
    }

    @Test
    fun gorevGorunumuTamamlandiysaCompletedBy() {
        val g = gorev("t1", atama = listOf("Cem"), tamamlandi = false)
        assertEquals("Cem", AssignNormalize.gorevGorunumu(g, "Test User"))
        assertEquals("Test User", AssignNormalize.gorevGorunumu(g.copy(done = true, completedBy = "Test User"), "Test User"))
        // masaüstü _todo_listele: tamamlandıysa completed_by boşsa "-"
        assertEquals(AssignNormalize.BOS_GORUNUM, AssignNormalize.gorevGorunumu(g.copy(done = true, completedBy = ""), "Test User"))
    }

    // ── 9) atama köprüsü (assignee ↔ assigned_to) ────────────────────────────

    @Test
    fun atamaKaynagiBosIkenAssigneeTuretilir() {
        val g = gorev("t1", atama = emptyList(), assignee = "Dr. Veli Kaya, Cem")
        assertEquals(listOf("Veli Kaya", "Cem"), AssignNormalize.gorevAdlari(AssignNormalize.atamaKaynagi(g), ""))
        val h = gorev("t1", atama = listOf("Ayşe"), assignee = "Cem")
        assertEquals(listOf("Ayşe"), AssignNormalize.gorevAdlari(AssignNormalize.atamaKaynagi(h), ""))
    }

    @Test
    fun goreviNormalizeEtYansiyiEszamanlar() {
        val g = gorev("t1", atama = emptyList(), assignee = "Dr. Veli Kaya")
        val sonuc = AssignNormalize.goreviNormalizeEt(g, "")
        assertEquals(listOf("Veli Kaya"), sonuc.assignedTo.toList())
        assertEquals("Veli Kaya", sonuc.assignee)

        val temiz = gorev("t2", atama = listOf("Cem"), assignee = "Cem")
        assertEquals(temiz, AssignNormalize.goreviNormalizeEt(temiz, ""))
    }

    @Test
    fun gorevListesiniNormalizeEtTamamlamaGecisi() {
        val eski = listOf(gorev("t1", atama = listOf("Cem")), gorev("t2", atama = listOf("Ayşe")))
        val yeni = listOf(
            gorev("t1", atama = listOf("Cem"), tamamlandi = true),
            gorev("t2", atama = listOf("Ayşe"), tamamlandi = true, tamamlayan = "Ben"),
        )
        val sonuc = AssignNormalize.gorevListesiniNormalizeEt(yeni, eski, "Test User")
        assertEquals("Test User", sonuc[0].completedBy)
        assertEquals("Test User", sonuc[1].completedBy)

        // geri alma → completed_by boşalır (masaüstü toggle geri dalı)
        val geri = sonuc.map { it.copy(done = false) }
        assertEquals(
            listOf("", ""),
            AssignNormalize.gorevListesiniNormalizeEt(geri, sonuc, "Test User").map { it.completedBy }
        )
    }

    @Test
    fun gorevListesiniNormalizeEtZatenTamamliKayitSilmmez() {
        val eski = listOf(gorev("t1", atama = listOf("Cem"), tamamlandi = true, tamamlayan = "Masaüstü Kişi"))
        val sonuc = AssignNormalize.gorevListesiniNormalizeEt(eski, eski, "Test User")
        assertEquals("Masaüstü Kişi", sonuc[0].completedBy)
    }

    @Test
    fun gorevListesiniNormalizeEtDegisiklikYoksaAyniNesne() {
        val liste = listOf(gorev("t1", atama = listOf("Cem"), assignee = "Cem"))
        val sonuc = AssignNormalize.gorevListesiniNormalizeEt(liste, null, "Test User")
        assertEquals(liste, sonuc)
        assertEquals(liste[0], sonuc[0])
    }

    // ── 10) kendi adı (§7.3) ─────────────────────────────────────────────────

    @Test
    fun kendiAdimUyelerEmailiIleCozulur() {
        val p = proje(uyeler = uye("Dr. Ayşe Demir", "Dr.", "ayse@lab.com") + "," + uye("Veli Kaya", "", "veli@lab.com"))
        assertEquals("Ayşe Demir", AssignNormalize.kendiAdim(p, "AYSE@LAB.COM"))
        assertEquals("Veli Kaya", AssignNormalize.kendiAdim(p, "veli@lab.com"))
    }

    @Test
    fun kendiAdimEpostaYerelKismiFallback() {
        val p = proje()
        assertEquals("bertan", AssignNormalize.kendiAdim(p, "bertan@lab.org"))
        assertEquals("", AssignNormalize.kendiAdim(p, null))
        assertEquals("", AssignNormalize.kendiAdim(p, "   "))
    }

    @Test
    fun kendiAdimEpostaYerelKismiUnvandanArinmaz() {
        val p = proje()
        assertEquals("ayse.dr", AssignNormalize.kendiAdim(p, "ayse.dr@x.com"))
    }

    // ── 11) atanabilir_kisiler payload (§7.3) ────────────────────────────────

    @Test
    fun payloadTekKisiKendiAdiListeBos() {
        val p = proje(uyeler = uye("Test User", "Dr.", "test@lab.com"))
        assertEquals(emptyList<String>(), AssignNormalize.atanabilirKisilerPayload(p, "Test User"))
        assertEquals("Test User", AssignNormalize.arastirmacilarGorunumu(p))
    }

    @Test
    fun payloadDigerUyelerListedeVeUnvansiz() {
        val p = proje(
            uyeler = uye("Test User", "Dr.", "t@x") + "," + uye("Veli Kaya", "Prof. Dr.") + "," + uye("Hakan Öz", "Öğrenci")
        )
        assertEquals(
            listOf("Veli Kaya", "Hakan Öz"),
            AssignNormalize.atanabilirKisilerPayload(p, "Test User")
        )
        assertEquals("Test User, Veli Kaya, Hakan Öz", AssignNormalize.arastirmacilarGorunumu(p))
    }

    @Test
    fun payloadYazimVariantlariTekSatiraDuser() {
        val p = proje(
            uyeler = uye("test user") + "," + uye("Dr. Test User") + "," + uye("Dr. Veli Kaya") + "," + uye("veli kaya")
        )
        assertEquals(listOf("Veli Kaya"), AssignNormalize.atanabilirKisilerPayload(p, "Test User"))
        assertEquals("test user, Veli Kaya", AssignNormalize.arastirmacilarGorunumu(p))
    }

    @Test
    fun payloadArastirmacilarFallbackUnvansiz() {
        val p = proje(uyeler = "", arastirmacilar = "Dr. Ayşe Demir")
        assertEquals(listOf("Ayşe Demir"), AssignNormalize.atanabilirKisilerPayload(p, ""))
        assertEquals("Ayşe Demir", AssignNormalize.arastirmacilarGorunumu(p))
    }

    @Test
    fun payloadArastirmacilarYoksaBos() {
        val p = proje()
        assertEquals(emptyList<String>(), AssignNormalize.atanabilirKisilerPayload(p, "Test User"))
        assertEquals("", AssignNormalize.arastirmacilarGorunumu(p))
    }

    @Test
    fun payloadOrtaklarBirlesimiAdaylaraDuser() {
        val p = proje(uyeler = uye("Test User", "Dr.", "t@x"))
        p.ortaklar = CopyOnWriteArrayList(listOf("Cem Doğan", "Dr. Ayşe Demir"))
        assertEquals(
            listOf("Cem Doğan", "Ayşe Demir"),
            AssignNormalize.atanabilirKisilerPayload(p, "Test User")
        )
    }
}
