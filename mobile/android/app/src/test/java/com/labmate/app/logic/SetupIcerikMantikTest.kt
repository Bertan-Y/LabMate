package com.labmate.app.logic

import com.labmate.app.data.OlcumKaydi
import com.labmate.app.data.SubstanceType
import com.labmate.app.data.WellEntry
import com.labmate.app.data.WellEntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 23 — Tüp/kuyu/şişe adlandırma ve giriş düzenleme saf mantığı testleri.
 */
class SetupIcerikMantikTest {

    private fun entry(id: String, ad: String = "Etanol", miktar: Double = 10.0, birim: String = "µL") =
        WellEntry(
            id = id, timestamp = "01.01.2026 10:00", addedBy = "TestCihaz",
            type = WellEntryType.MEASUREMENT, substanceName = ad, amount = miktar, unit = birim
        )

    // ── Ad doğrulama ──────────────────────────────────────────────────────────

    @Test
    fun `bIsim bos veya yalniz boslukken reddedilir`() {
        assertNotNull(SetupIcerikMantik.adDogrulamaHatasi("", emptyList()))
        assertNotNull(SetupIcerikMantik.adDogrulamaHatasi("   ", emptyList()))
        assertNotNull(SetupIcerikMantik.adDogrulamaHatasi("\t\n", emptyList()))
    }

    @Test
    fun `gecerli farkliIsim kabul edilir`() {
        assertNull(SetupIcerikMantik.adDogrulamaHatasi("Kontrol-1", listOf("Tüp 1", "Tüp 2")))
    }

    @Test
    fun `ayni listede cakisanIsim case-insensitive reddedilir`() {
        assertNotNull(SetupIcerikMantik.adDogrulamaHatasi("kontrol-1", listOf("Tüp 1", "Kontrol-1")))
        // Türkçe büyük harf İ ("TÜP") küçük harf tüp'e eşlenir:
        assertNotNull(SetupIcerikMantik.adDogrulamaHatasi("tüp 1", listOf("TÜP 1")))
    }

    @Test
    fun `yeniden adlandirmada kendiIsmi ile cakisma serbest`() {
        // Kullanıcı "Tüp 1"i kendi adıyla (kısmen farklı yazım) doğrularken engellenmemeli:
        assertNull(SetupIcerikMantik.adDogrulamaHatasi("Tüp 1 ", listOf("Tüp 1", "Tüp 2"), kendiAdi = "Tüp 1"))
        // Ancak başkasının adıyla çakışma hâlâ engellenir:
        assertNotNull(SetupIcerikMantik.adDogrulamaHatasi("Tüp 2", listOf("Tüp 1", "Tüp 2"), kendiAdi = "Tüp 1"))
    }

    @Test
    fun `cakisma mesaji cakisan adi icerir`() {
        val hata = SetupIcerikMantik.adDogrulamaHatasi("Tüp 1", listOf("ABC", "Tüp 1"))
        assertTrue(hata!!.contains("Tüp 1"))
    }

    // ── Entry silme ───────────────────────────────────────────────────────────

    @Test
    fun `entrySil kimlikli girisi siler digerlerini korur`() {
        val liste = listOf(entry("a"), entry("b", "Metanol"), entry("c", "Su"))
        val sonuc = SetupIcerikMantik.entrySil(liste, "b")
        assertEquals(listOf("a", "c"), sonuc.map { it.id })
        assertEquals(3, liste.size) // orijinal liste değişmez
    }

    @Test
    fun `entrySil bulunmayan kimlikte degisiklik yapmaz`() {
        val liste = listOf(entry("a"), entry("b"))
        assertEquals(liste, SetupIcerikMantik.entrySil(liste, "yok"))
    }

    // ── Entry güncelleme ──────────────────────────────────────────────────────

    @Test
    fun `entryGuncelle ad miktar birim gunceller`() {
        val liste = listOf(entry("a"), entry("b", "Metanol", 5.0, "mL"))
        val sonuc = SetupIcerikMantik.entryGuncelle(liste, "b", "İzopropil", 12.5, "µL")
        val guncel = sonuc.first { it.id == "b" }
        assertEquals("İzopropil", guncel.substanceName)
        assertEquals(12.5, guncel.amount, 1e-9)
        assertEquals("µL", guncel.unit)
        assertEquals("Metanol", liste.first { it.id == "b" }.substanceName) // orijinal korunur
    }

    @Test
    fun `entryGuncelle bulunmayan kimlikte degisiklik yapmaz`() {
        val liste = listOf(entry("a"))
        assertEquals(liste, SetupIcerikMantik.entryGuncelle(liste, "yok", "X", 1.0, "g"))
    }

    // ── WellEntry → Substance köprüsü ─────────────────────────────────────────

    @Test
    fun `wellEntryToSubstance id ve alanlari kopyalar`() {
        val e = entry("kimlik-9", "Glukoz", 42.0, "mg").copy(substanceType = SubstanceType.SOLID)
        val s = SetupIcerikMantik.wellEntryToSubstance(e)
        assertEquals("kimlik-9", s.id)
        assertEquals("Glukoz", s.name)
        assertEquals(SubstanceType.SOLID, s.type)
        assertEquals("TestCihaz", s.addedBy)
        assertTrue(s.timestamp > 0L)
    }

    @Test
    fun `wellEntryToSubstance substanceType nullken varsayilan sividir`() {
        val e = entry("k-1", "Su") // substanceType = null (eski kayıt)
        val s = SetupIcerikMantik.wellEntryToSubstance(e)
        assertEquals(SubstanceType.LIQUID, s.type)
    }

    // ── 3 harf rozeti ─────────────────────────────────────────────────────────

    @Test
    fun `uckHarfRozet ilkUcHarfiBuyukHarfDondurur`() {
        // Kural: adın İLK 3 karakteri büyük harf ("Etanol" → E-t-a → "ETA").
        assertEquals("ETA", SetupIcerikMantik.uckHarfRozet("Etanol"))
        assertEquals("MET", SetupIcerikMantik.uckHarfRozet("  Metanol  "))
        assertEquals("ASP", SetupIcerikMantik.uckHarfRozet("aspirin"))
        assertEquals("SU", SetupIcerikMantik.uckHarfRozet("Su"))
        assertEquals("İZO", SetupIcerikMantik.uckHarfRozet("İzopropil"))
    }

    @Test
    fun `uckHarfRozet bos veya yalniz boslukken bosDondurur`() {
        assertEquals("", SetupIcerikMantik.uckHarfRozet(""))
        assertEquals("", SetupIcerikMantik.uckHarfRozet("   "))
    }

    // ── Kontrast (YIQ luminans) ───────────────────────────────────────────────

    @Test
    fun `yiqLuminansi bilinen renklerde dogru`() {
        assertEquals(255, SetupIcerikMantik.yiqLuminansi(0xFFFFFFFF.toInt()))
        assertEquals(0, SetupIcerikMantik.yiqLuminansi(0xFF000000.toInt()))
        // Mavi segment (0xFF378ADD): (55*299 + 138*587 + 221*114) / 1000 = 122
        assertEquals(122, SetupIcerikMantik.yiqLuminansi(0xFF378ADD.toInt()))
    }

    @Test
    fun `siyahMetinMi esigin ustunde siyah altinda beyaz`() {
        assertTrue(SetupIcerikMantik.siyahMetinMi(0xFFFFFFFF.toInt()))
        assertTrue("açık segmentte metin siyah olmalı", SetupIcerikMantik.siyahMetinMi(0xFFFAE3B0.toInt()))
        assertTrue(!SetupIcerikMantik.siyahMetinMi(0xFF000000.toInt()))
        assertTrue("koyu mavi segmentte metin beyaz olmalı", !SetupIcerikMantik.siyahMetinMi(0xFF378ADD.toInt()))
        // Tam eşik (128) siyah sayılmaz (yalnız > 128):
        assertTrue(!SetupIcerikMantik.siyahMetinMi(0xFF808080.toInt()))
    }

    @Test
    fun `rozetRenkleri zemin metnin tersidir`() {
        val acik = SetupIcerikMantik.rozetRenkleri(0xFFFAE3B0.toInt())
        assertEquals(0xFF000000.toInt(), acik.metinArgb)
        assertEquals(0xFFFFFFFF.toInt(), acik.zeminArgb)

        val koyu = SetupIcerikMantik.rozetRenkleri(0xFF378ADD.toInt())
        assertEquals(0xFFFFFFFF.toInt(), koyu.metinArgb)
        assertEquals(0xFF000000.toInt(), koyu.zeminArgb)

        assertTrue("metin zeminden daima farklı olmalı", acik.metinArgb != acik.zeminArgb)
        assertTrue(koyu.metinArgb != koyu.zeminArgb)
    }

    // ── Rozet eşiği ───────────────────────────────────────────────────────────

    @Test
    fun `rozetCizilirMi esik altinda cizilmez ustunde cizilir`() {
        assertTrue(!SetupIcerikMantik.rozetCizilirMi(19.9f))
        assertTrue(SetupIcerikMantik.rozetCizilirMi(20f))
        assertTrue(SetupIcerikMantik.rozetCizilirMi(64f))
        assertTrue(SetupIcerikMantik.rozetCizilirMi(12f, esikDp = 10f))
        assertTrue(!SetupIcerikMantik.rozetCizilirMi(9f, esikDp = 10f))
    }

    // ── Katman sınırı (kontrast çizgi) ───────────────────────────────────────

    @Test
    fun `ayiriciRenk koyu temada beyaz acik temada siyah`() {
        assertEquals(0xFFFFFFFF.toInt(), SetupIcerikMantik.ayiriciRenk(koyuTema = true))
        assertEquals(0xFF000000.toInt(), SetupIcerikMantik.ayiriciRenk(koyuTema = false))
    }

    @Test
    fun `ayiriciRenkArkaplandan tema luminansindan tespit edilir`() {
        assertTrue(SetupIcerikMantik.koyuTemaMi(0xFF121212.toInt()))
        assertTrue(!SetupIcerikMantik.koyuTemaMi(0xFFFFFFFF.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), SetupIcerikMantik.ayiriciRenkArkaplandan(0xFF121212.toInt()))
        assertEquals(0xFF000000.toInt(), SetupIcerikMantik.ayiriciRenkArkaplandan(0xFFFFFFFF.toInt()))
    }

    // ── Popup satır metni ─────────────────────────────────────────────────────

    @Test
    fun `miktarBirimMetni entry alanlarini birlestirir`() {
        assertEquals("10.0 µL", SetupIcerikMantik.miktarBirimMetni(entry("a", "Etanol", 10.0, "µL")))
        assertEquals("0.0", SetupIcerikMantik.miktarBirimMetni(entry("b", "Gözlem", 0.0, "")))
    }

    // ── Madde 10 — kuyu kimliği normalizasyonu ve göçü ───────────────────────

    @Test
    fun `kuyuKimliginiNormalizele dolgulu sutun rakamini dusurur`() {
        assertEquals("A1", SetupIcerikMantik.kuyuKimliginiNormalizele("A01"))
        assertEquals("B9", SetupIcerikMantik.kuyuKimliginiNormalizele("B09"))
        assertEquals("H12", SetupIcerikMantik.kuyuKimliginiNormalizele("H12"))
        assertEquals("A1", SetupIcerikMantik.kuyuKimliginiNormalizele("A1"))
        assertEquals("A1", SetupIcerikMantik.kuyuKimliginiNormalizele("a01"))
    }

    @Test
    fun `kuyuKimliginiNormalizele grid olmayan anahtarlari degistirmez`() {
        assertEquals("BOTTLE_MAIN", SetupIcerikMantik.kuyuKimliginiNormalizele("BOTTLE_MAIN"))
        assertEquals("Tüp 1", SetupIcerikMantik.kuyuKimliginiNormalizele("Tüp 1"))
        assertEquals("A", SetupIcerikMantik.kuyuKimliginiNormalizele("A"))
        assertEquals("", SetupIcerikMantik.kuyuKimliginiNormalizele(""))
        assertEquals("1A", SetupIcerikMantik.kuyuKimliginiNormalizele("1A"))
        assertEquals("A0", SetupIcerikMantik.kuyuKimliginiNormalizele("A0"))
    }

    @Test
    fun `kuyuKimlikGocu eski anahtarlari A1 bicimine tasir ve adi korur`() {
        val container = com.labmate.app.data.ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = com.labmate.app.data.PlateType.WELL_96,
            wells = mapOf(
                "A01" to com.labmate.app.data.WellData("A01"),
                "B02" to com.labmate.app.data.WellData("Kontrol")
            )
        )

        val sonuc = SetupIcerikMantik.kuyuKimlikGocu(container)

        assertEquals(setOf("A1", "B2"), sonuc.wells!!.keys)
        assertEquals("A1", sonuc.wells!!["A1"]!!.name)   // kimlik = varsayılan ad
        assertEquals("Kontrol", sonuc.wells!!["B2"]!!.name) // kullanıcı adı korunur
        // Orijinal container yerinde değişmez (copy-on-write):
        assertEquals(setOf("A01", "B02"), container.wells!!.keys)
    }

    @Test
    fun `kuyuKimlikGocu degisiklik yoksa ayni instance i dondurur`() {
        val container = com.labmate.app.data.ExperimentSetupContainer(
            setupType = "MICROPLATE",
            plateType = com.labmate.app.data.PlateType.WELL_96,
            wells = mapOf("A1" to com.labmate.app.data.WellData("A1"))
        )
        assertSame("gereksiz kopya üretilmemeli", container, SetupIcerikMantik.kuyuKimlikGocu(container))
    }

    @Test
    fun `kuyuKimlikGocu bos veya sutun olmayan duzenekte degisiklik yapmaz`() {
        val bos = com.labmate.app.data.ExperimentSetupContainer(setupType = "MICROPLATE")
        assertSame(bos, SetupIcerikMantik.kuyuKimlikGocu(bos))

        val tupler = com.labmate.app.data.ExperimentSetupContainer(
            setupType = "TUBERACK",
            tubes = java.util.concurrent.CopyOnWriteArrayList(
                listOf(com.labmate.app.data.WellData("Tüp 1"))
            )
        )
        assertSame("tüp adları kimlik değildir", tupler, SetupIcerikMantik.kuyuKimlikGocu(tupler))
    }

    @Test
    fun `kuyuKimlikGocu cakisan anahtarlari girislerle birlestirir`() {
        val e1 = entry("g1", "Etanol")
        val e2 = entry("g2", "Su")
        val container = com.labmate.app.data.ExperimentSetupContainer(
            setupType = "MICROPLATE",
            wells = mapOf(
                "A01" to com.labmate.app.data.WellData(
                    "A01", java.util.concurrent.CopyOnWriteArrayList(listOf(e1))
                ),
                "A1" to com.labmate.app.data.WellData(
                    "A1", java.util.concurrent.CopyOnWriteArrayList(listOf(e2))
                )
            )
        )

        val sonuc = SetupIcerikMantik.kuyuKimlikGocu(container)

        assertEquals(setOf("A1"), sonuc.wells!!.keys)
        assertEquals(listOf("g1", "g2"), sonuc.wells!!["A1"]!!.entries.map { it.id })
    }

    @Test
    fun `kuyuKimlikGocuDosyalari yalniz icerigi degisen dosyayi degistirir`() {
        val eskiDosya = com.labmate.app.data.ProjectFile(
            id = "f1", name = "setup.json", type = "file",
            uploadedBy = "Test", lastEditedBy = "Test",
            experimentSetupContainer = com.labmate.app.data.ExperimentSetupContainer(
                setupType = "MICROPLATE",
                wells = mapOf("A01" to com.labmate.app.data.WellData("A01"))
            )
        )
        val yeniDosya = com.labmate.app.data.ProjectFile(
            id = "f2", name = "setup2.json", type = "file",
            uploadedBy = "Test", lastEditedBy = "Test",
            experimentSetupContainer = com.labmate.app.data.ExperimentSetupContainer(
                setupType = "MICROPLATE",
                wells = mapOf("A1" to com.labmate.app.data.WellData("A1"))
            )
        )
        val kurulumOlmayan = com.labmate.app.data.ProjectFile(
            id = "f3", name = "not.json", type = "file",
            uploadedBy = "Test", lastEditedBy = "Test"
        )

        val liste = listOf(eskiDosya, yeniDosya, kurulumOlmayan)
        val sonuc = SetupIcerikMantik.kuyuKimlikGocuDosyalari(liste)

        assertEquals(setOf("A1"), sonuc[0].experimentSetupContainer!!.wells!!.keys)
        assertSame("içeriği değişmeyen dosya aynen kalmalı", yeniDosya, sonuc[1])
        assertSame("kurulumu olmayan dosya aynen kalmalı", kurulumOlmayan, sonuc[2])

        // Hiçbir dosya değişmiyorsa liste instance'ı korunur:
        val degismeyenListe = listOf(yeniDosya, kurulumOlmayan)
        assertSame(degismeyenListe, SetupIcerikMantik.kuyuKimlikGocuDosyalari(degismeyenListe))
    }

    // ── Madde 11 — kuyu adı kısaltma ─────────────────────────────────────────

    @Test
    fun `kuyuAdiKisalt dokuz karaktere kadar ayni kalir`() {
        assertEquals("Kontrol", SetupIcerikMantik.kuyuAdiKisalt("Kontrol"))
        assertEquals("KontrolAB", SetupIcerikMantik.kuyuAdiKisalt("KontrolAB")) // 9
        assertEquals("", SetupIcerikMantik.kuyuAdiKisalt(""))
        assertEquals("A1", SetupIcerikMantik.kuyuAdiKisalt("A1"))
    }

    @Test
    fun `kuyuAdiKisalt on ve daha uzun adlari dokuz arti elipsis yapar`() {
        assertEquals("KontrolAB…", SetupIcerikMantik.kuyuAdiKisalt("KontrolABC"))       // 10
        assertEquals("123456789…", SetupIcerikMantik.kuyuAdiKisalt("1234567890123"))   // 13
        assertEquals("Kontrol…", SetupIcerikMantik.kuyuAdiKisalt("KontrolDeneme", sinir = 7))
    }

    // ── Madde 10b — plaka teması (koyu/açık tema) ────────────────────────────

    @Test
    fun `plakaRenkleri koyu temada beyaz cerper ve beyaz yazi verir`() {
        val koyu = SetupIcerikMantik.plakaRenkleri(0xFF070C14.toInt()) // LabMateTheme DarkBg
        assertEquals(0xFF1B2028.toInt(), koyu.plakaArgb)
        assertEquals(0xFFFFFFFF.toInt(), koyu.cerperArgb)
        assertEquals(0xFFFFFFFF.toInt(), koyu.yaziArgb)
        assertEquals(0xFFFFFFFF.toInt(), koyu.parlaklikArgb)
        assertEquals(0xCC000000.toInt(), koyu.golgeArgb)
    }

    @Test
    fun `plakaRenkleri acik temada krem plaka ve siyah cerper verir`() {
        val acik = SetupIcerikMantik.plakaRenkleri(0xFFEEF4FA.toInt()) // LabMateTheme LightBg
        assertEquals(0xFFFFF8E7.toInt(), acik.plakaArgb)
        assertEquals(0xFF000000.toInt(), acik.cerperArgb)
        assertEquals(0xFF000000.toInt(), acik.yaziArgb)
        assertEquals("dolum parlaklık çerçevesi her iki temada beyaz", 0xFFFFFFFF.toInt(), acik.parlaklikArgb)
        assertEquals(0x40000000.toInt(), acik.golgeArgb)
    }

    @Test
    fun `plakaRenkleri iki temada birbirinden farklidir`() {
        val koyu = SetupIcerikMantik.plakaRenkleri(0xFF070C14.toInt())
        val acik = SetupIcerikMantik.plakaRenkleri(0xFFEEF4FA.toInt())
        assertTrue(koyu.plakaArgb != acik.plakaArgb)
        assertTrue(koyu.cerperArgb != acik.cerperArgb)
        assertTrue(koyu.yaziArgb != acik.yaziArgb)
    }

    // ── Madde 10 — satır/sütun hızlı seçimi ──────────────────────────────────

    @Test
    fun `kuyuKimlikleri format boyutunca ve dolgusuz uretir`() {
        val kimlikler = SetupIcerikMantik.kuyuKimlikleri(3, 4)
        assertEquals(12, kimlikler.size)
        assertTrue(kimlikler.containsAll(setOf("A1", "A4", "C1", "C4")))
        assertTrue(!kimlikler.contains("A01"))

        val buyuk = SetupIcerikMantik.kuyuKimlikleri(8, 12)
        assertEquals(96, buyuk.size)
        assertTrue(buyuk.contains("H12"))
        assertTrue(SetupIcerikMantik.kuyuKimlikleri(0, 12).isEmpty())
    }

    @Test
    fun `satirSeciminiDegistir tam satiri ekler ikinci dokunusta kaldirir`() {
        val bos = emptySet<String>()
        val dolu = SetupIcerikMantik.satirSeciminiDegistir(bos, 'A', 4)
        assertEquals(setOf("A1", "A2", "A3", "A4"), dolu)
        assertTrue(SetupIcerikMantik.satirlarSeciliMi(dolu, 3, 4))
        assertEquals("ikinci dokunuş kaldırmalı", bos, SetupIcerikMantik.satirSeciminiDegistir(dolu, 'A', 4))
    }

    @Test
    fun `sutunSeciminiDegistir tam sutunu ekler ikinci dokunusta kaldirir`() {
        val dolu = SetupIcerikMantik.sutunSeciminiDegistir(emptySet(), 3, 3)
        assertEquals(setOf("A3", "B3", "C3"), dolu)
        assertTrue(SetupIcerikMantik.sutunlarSeciliMi(dolu, 3, 4))
        assertEquals(emptySet<String>(), SetupIcerikMantik.sutunSeciminiDegistir(dolu, 3, 3))
    }

    @Test
    fun `satirlariGenislet secimdeki kuyularin satirini tamamlar`() {
        val sonuc = SetupIcerikMantik.satirlariGenislet(setOf("B3"), rows = 3, cols = 4)
        assertEquals(setOf("B1", "B2", "B3", "B4"), sonuc)
        // Geçersiz satır genişlemez ama seçime dahil olduğu için silinmez:
        assertEquals(
            setOf("A1", "A2", "A3", "A4", "Z3"),
            SetupIcerikMantik.satirlariGenislet(setOf("A1", "Z3"), rows = 3, cols = 4)
        )
    }

    @Test
    fun `sutunlariGenislet secimdeki kuyularin sutununu tamamlar`() {
        val sonuc = SetupIcerikMantik.sutunlariGenislet(setOf("B3", "C3"), rows = 3, cols = 4)
        assertEquals(setOf("A3", "B3", "C3"), sonuc)
        // Format dışı sütun genişlemez ama seçime dahil olduğu için silinmez:
        assertEquals(
            setOf("A1", "B1", "C1", "B9"),
            SetupIcerikMantik.sutunlariGenislet(setOf("A1", "B9"), rows = 3, cols = 4)
        )
    }

    @Test
    fun `tumSeciliMi tum kuyular seciliyken true`() {
        val tumu = SetupIcerikMantik.kuyuKimlikleri(3, 4)
        assertTrue(SetupIcerikMantik.tumSeciliMi(tumu, 3, 4))
        assertTrue(!SetupIcerikMantik.tumSeciliMi(tumu - "C4", 3, 4))
        assertTrue(!SetupIcerikMantik.tumSeciliMi(emptySet(), 3, 4))
        assertTrue(!SetupIcerikMantik.satirlarSeciliMi(emptySet(), 3, 4))
        assertTrue(!SetupIcerikMantik.sutunlarSeciliMi(emptySet(), 3, 4))
    }

    @Test
    fun `kimligiCoz grid kimligini satir sutun olarak cozer`() {
        assertEquals('A' to 1, SetupIcerikMantik.kimligiCoz("A1"))
        assertEquals('H' to 12, SetupIcerikMantik.kimligiCoz("H12"))
        assertNull(SetupIcerikMantik.kimligiCoz("BOTTLE_MAIN"))
        assertNull(SetupIcerikMantik.kimligiCoz("A"))
        assertNull(SetupIcerikMantik.kimligiCoz(""))
    }

    // ── Madde 5 — ölçüm sistemi ──────────────────────────────────────────────

    private fun olcum(
        hedef: String = "Tüp 1",
        ad: String = "pH",
        deger: String = "7.2",
        birim: String = "",
        tarih: String = "2026-10-15T10:00:00"
    ) = OlcumKaydi(hedef = hedef, ad = ad, deger = deger, birim = birim, tarih = tarih)

    @Test
    fun `olcumKisayollari sabit liste`() {
        assertEquals(listOf("pH", "Sıcaklık", "Tuzluluk", "Oksijen", "OD"), SetupIcerikMantik.OLCUM_KISAYOLLARI)
    }

    @Test
    fun `kisayol birimleri maplenir bos ve bilinmeyen bos kalir`() {
        assertEquals("°C", SetupIcerikMantik.olcumKisayolBirimi("Sıcaklık"))
        assertEquals("mS/cm", SetupIcerikMantik.olcumKisayolBirimi("Tuzluluk"))
        assertEquals("mg/L", SetupIcerikMantik.olcumKisayolBirimi("Oksijen"))
        assertEquals("", SetupIcerikMantik.olcumKisayolBirimi("pH"))
        assertEquals("", SetupIcerikMantik.olcumKisayolBirimi("OD"))
        assertEquals("", SetupIcerikMantik.olcumKisayolBirimi("Bilinmeyen"))
    }

    @Test
    fun `olcumOlustur tarih ve alanlari dogru uretir`() {
        val kayit = SetupIcerikMantik.olcumOlustur(
            hedef = " A1 ", ad = " pH ", deger = " 7,2 ", birim = "",
            prosedurId = "p1", adim = 2
        )
        assertEquals("A1", kayit.hedef)
        assertEquals("pH", kayit.ad)
        assertEquals("7,2", kayit.deger)
        assertTrue(kayit.tarih.isNotBlank())
        assertEquals("p1", kayit.prosedurId)
        assertEquals(2, kayit.adim)
        // ISO biçim: LocalDateTime ile çözülebilir.
        assertNotNull(java.time.LocalDateTime.parse(kayit.tarih, java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME))
    }

    @Test
    fun `enGuncelOlcumler her ad icin son kaydi secer`() {
        val kayitlar = listOf(
            olcum(ad = "pH", deger = "6.8", tarih = "2026-10-15T09:00:00"),
            olcum(ad = "pH", deger = "7.2", tarih = "2026-10-15T10:00:00"),
            olcum(ad = "OD", deger = "0.45", tarih = "2026-10-15T09:30:00")
        )
        val gunceller = SetupIcerikMantik.enGuncelOlcumler(kayitlar)
        assertEquals(2, gunceller.size)
        val ph = gunceller.first { it.ad == "pH" }
        assertEquals("7.2", ph.deger)
        assertEquals("0.45", gunceller.first { it.ad == "OD" }.deger)
    }

    @Test
    fun `olcumGecmisi tarihe gore azalan siralanir`() {
        val kayitlar = listOf(
            olcum(ad = "pH", deger = "6.8", tarih = "2026-10-15T09:00:00"),
            olcum(ad = "OD", deger = "0.45", tarih = "2026-10-15T09:30:00"),
            olcum(ad = "pH", deger = "7.2", tarih = "2026-10-15T10:00:00")
        )
        val gecmis = SetupIcerikMantik.olcumGecmisi(kayitlar, "pH")
        assertEquals(listOf("7.2", "6.8"), gecmis.map { it.deger })
        assertTrue(SetupIcerikMantik.olcumGecmisi(kayitlar, "OD").size == 1)
        assertTrue(SetupIcerikMantik.olcumGecmisi(kayitlar, "Tuzluluk").isEmpty())
    }

    @Test
    fun `ayni hedefe birden fazla kayit korunur en guncel one cikar`() {
        val kayitlar = listOf(
            olcum(hedef = "Tüp 1", ad = "pH", deger = "6.9", tarih = "2026-10-14T10:00:00"),
            olcum(hedef = "Tüp 1", ad = "pH", deger = "7.4", tarih = "2026-10-15T10:00:00"),
            olcum(hedef = "Tüp 2", ad = "pH", deger = "7.0", tarih = "2026-10-15T10:00:00")
        )
        assertEquals(3, kayitlar.size)
        val gruplu = kayitlar.groupBy { it.hedef }
        assertEquals(2, gruplu["Tüp 1"]!!.size)
        assertEquals("7.4", SetupIcerikMantik.enGuncelOlcumler(gruplu["Tüp 1"]!!).single().deger)
    }

    @Test
    fun `olcumOzetiSatiri en guncel kayitlarla kurulur`() {
        val kayitlar = listOf(
            olcum(ad = "pH", deger = "7.2", tarih = "2026-10-15T10:00:00"),
            olcum(ad = "OD", deger = "0.45", birim = "", tarih = "2026-10-15T09:30:00"),
            olcum(ad = "pH", deger = "6.8", tarih = "2026-10-14T10:00:00")
        )
        assertEquals("OD 0.45 · pH 7.2", SetupIcerikMantik.olcumOzetiSatiri(kayitlar))
        assertEquals("", SetupIcerikMantik.olcumOzetiSatiri(emptyList()))
    }

    @Test
    fun `tarihGosterimi iso yu okunabilir bicime cevirir`() {
        assertEquals("15.10.2026 10:30", SetupIcerikMantik.tarihGosterimi("2026-10-15T10:30:00"))
        // Çözülemeyen metin aynen döner (UI kırılmaz):
        assertEquals("bozuk", SetupIcerikMantik.tarihGosterimi("bozuk"))
    }
}
