package com.labmate.app.logic

import com.labmate.app.data.ExperimentSetupContainer
import com.labmate.app.data.OlcumKaydi
import com.labmate.app.data.Substance
import com.labmate.app.data.SubstanceType
import com.labmate.app.data.WellData
import com.labmate.app.data.WellEntry

/**
 * Faz 23 — Tüp/kuyu/şişe adlandırma ve giriş (entry) düzenleme saf mantığı.
 *
 * Saf fonksiyonlar: repository/UI bağımlılığı yok, JVM unit testleri ile doğrulanır.
 */
object SetupIcerikMantik {

    /**
     * Yeniden adlandırma doğrulaması.
     * - Boş / yalnız boşluk: reddedilir (hata döner).
     * - Aynı listede (case-insensitive) başka bir adla çakışma: reddedilir.
     * - `kendiAdi` verilirse (yeniden adlandırmada) kendi adıyla çakışma serbesttir.
     * Geçerliyse `null` döner.
     */
    fun adDogrulamaHatasi(
        yeniAd: String,
        mevcutAdlar: List<String>,
        kendiAdi: String? = null
    ): String? {
        val temiz = yeniAd.trim()
        if (temiz.isEmpty()) return "Ad boş olamaz."
        val kendiKucuk = kendiAdi?.trim()?.lowercase()
        val cakisan = mevcutAdlar.firstOrNull {
            val k = it.trim().lowercase()
            k == temiz.lowercase() && k != kendiKucuk
        }
        if (cakisan != null) return "Bu ad zaten kullanılıyor: $cakisan"
        return null
    }

    /** [entryId] kimlikli girişi listeden çıkarır; orijinal liste değiştirilmez (immutable). */
    fun entrySil(entries: List<WellEntry>, entryId: String): List<WellEntry> =
        entries.filterNot { it.id == entryId }

    /** [entryId] kimlikli girişi ad/miktar/birim alanlarından günceller; bulunamazsa liste aynen döner. */
    fun entryGuncelle(
        entries: List<WellEntry>,
        entryId: String,
        yeniAd: String,
        yeniMiktar: Double,
        yeniBirim: String
    ): List<WellEntry> = entries.map { e ->
        if (e.id == entryId) {
            e.copy(substanceName = yeniAd, amount = yeniMiktar, unit = yeniBirim)
        } else e
    }

    /**
     * [WellEntry] → UI katmanı ([Substance]) köprüsü.
     * `id` korunur (silme/düzenleme kimliği); zaman damgası "dd.MM.yyyy HH:mm" metninden
     * en iyi çabayla millisaneye çevrilir (çevrim başarısızsa "şimdi").
     */
    fun wellEntryToSubstance(entry: WellEntry): Substance = Substance(
        id = entry.id,
        name = entry.substanceName,
        // Madde tipi yoksa varsayılan Sıvı (eski kayıtlar substance_type=null).
        type = entry.substanceType ?: SubstanceType.LIQUID,
        addedBy = entry.addedBy,
        timestamp = zamanDamgasiMillis(entry.timestamp)
    )

    private fun zamanDamgasiMillis(metin: String): Long = try {
        java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault())
            .parse(metin)?.time ?: System.currentTimeMillis()
    } catch (e: Exception) {
        System.currentTimeMillis()
    }

    // ── Katman rozeti / kontrast (görsel ayrım) ───────────────────────────────

    /** Rozet zemin + metin renkleri (ARGB int; Compose bağımlılığı yok → JVM testi). */
    data class RozetRenkleri(val zeminArgb: Int, val metinArgb: Int)

    /** Madde adının ilk 3 harfi (büyük harf); boş/yalnız boşluk → "". */
    fun uckHarfRozet(metin: String): String = metin.trim().take(3).uppercase()

    /** YIQ luminans (0..255); segment renginin okunabilirlik ölçütü. */
    fun yiqLuminansi(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    /**
     * Segment luminansı > 128 → siyah metin, değilse beyaz metin (WCAG benzeri YIQ).
     * [com.labmate.app.ui.components.TubeRackViewer] ve LabGlassware rozet metni bunu kullanır.
     */
    fun siyahMetinMi(segmentArgb: Int): Boolean = yiqLuminansi(segmentArgb) > 128

    /**
     * Rozet renkleri: metin segmentin kontrastı (YIQ), zemin bunun tersi (chip)
     * → hem açık hem koyu segmentte WCAG benzeri okunabilirlik.
     */
    fun rozetRenkleri(segmentArgb: Int): RozetRenkleri =
        if (siyahMetinMi(segmentArgb)) {
            RozetRenkleri(zeminArgb = 0xFFFFFFFF.toInt(), metinArgb = 0xFF000000.toInt())
        } else {
            RozetRenkleri(zeminArgb = 0xFF000000.toInt(), metinArgb = 0xFFFFFFFF.toInt())
        }

    /** Rozet yalnız okunabilir (yeterince yüksek) segmentte çizilir; varsayılan eşik 20dp. */
    fun rozetCizilirMi(yukseklikDp: Float, esikDp: Float = 20f): Boolean = yukseklikDp >= esikDp

    /** Katmanlar arası sınır çizgisi: koyu temada beyaz, açık temada siyah. */
    fun ayiriciRenk(koyuTema: Boolean): Int =
        if (koyuTema) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()

    /** Tema karanlığını arka plan luminansından kestirir (MaterialTheme.colorScheme.background). */
    fun koyuTemaMi(arkaplanArgb: Int): Boolean = !siyahMetinMi(arkaplanArgb)

    /** Arka plana göre katman sınırı rengi (tek çağrıda koyu/açık tema tespiti). */
    fun ayiriciRenkArkaplandan(arkaplanArgb: Int): Int = ayiriciRenk(koyuTemaMi(arkaplanArgb))

    /** Popup satırı için "miktar + birim" metni (WellEntry alanlarından). */
    fun miktarBirimMetni(entry: WellEntry): String = "${entry.amount} ${entry.unit}".trim()

    // ── Mikroplaka: kuyu kimliği, görsel kısaltma, plaka teması ──────────────

    /**
     * Grid kimliği normalizasyonu: `"A01"` → `"A1"` (dolgusuz sütun rakamı).
     *
     * Eski `generateEmptyWells` dolgulu id üretiyordu; `LabState.wellStates`/
     * `wellEntries` anahtarları ise `"A1"` biçimindedir. Grid kimliği olmayan
     * anahtarlar (`BOTTLE_MAIN`, tüp adları) aynen döner.
     */
    fun kuyuKimliginiNormalizele(anahtar: String): String {
        if (anahtar.length < 2) return anahtar
        val harf = anahtar.first()
        if (harf !in 'A'..'Z' && harf !in 'a'..'z') return anahtar
        val kuyruk = anahtar.substring(1)
        if (kuyruk.any { it !in '0'..'9' }) return anahtar
        val sutun = kuyruk.toIntOrNull() ?: return anahtar
        return "${harf.uppercaseChar()}$sutun"
    }

    /**
     * Eski dolgulu (`"A01"`) kuyu anahtarlarını `"A1"` biçimine taşır.
     *
     * - Yalnız `wells` haritasının **anahtarları** değişir (`tubes` tüp adıdır,
     *   kimlik değildir); `WellData.name` eski anahtarla aynıysa yeni anahtara
     *   eşitlenir, kullanıcı adı (kuyu adı) korunur.
     * - Aynı normalize anahtara düşen iki kayıt varsa girişler `entry.id`
     *   üzerinden birleştirilir (kopya üretilmez).
     * - Değişiklik yoksa **aynı instance** döner (gereksiz kopya/serialization yok).
     */
    fun kuyuKimlikGocu(container: ExperimentSetupContainer): ExperimentSetupContainer {
        val wells = container.wells ?: return container
        var degisti = false
        val sonuc = LinkedHashMap<String, WellData>(wells.size)
        for ((anahtar, veri) in wells) {
            val yeniAnahtar = kuyuKimliginiNormalizele(anahtar)
            if (yeniAnahtar != anahtar) degisti = true
            val veriAdi = if (veri.name == anahtar) yeniAnahtar else veri.name
            val onceki = sonuc[yeniAnahtar]
            if (onceki == null) {
                sonuc[yeniAnahtar] = if (veriAdi == veri.name) veri else veri.copy(name = veriAdi)
            } else {
                degisti = true
                val birlesik = (onceki.entries + veri.entries).distinctBy { it.id }
                sonuc[yeniAnahtar] = onceki.copy(
                    name = if (onceki.name == yeniAnahtar) veriAdi else onceki.name,
                    entries = java.util.concurrent.CopyOnWriteArrayList(birlesik)
                )
            }
        }
        if (!degisti) return container
        return container.copy(wells = sonuc)
    }

    /** Proje dosyalarındaki düzeneklerin kuyu kimliklerini normalize eder (göç). */
    fun kuyuKimlikGocuDosyalari(dosyalar: List<com.labmate.app.data.ProjectFile>): List<com.labmate.app.data.ProjectFile> {
        var degisti = false
        val sonuc = dosyalar.map { dosya ->
            val container = dosya.experimentSetupContainer ?: return@map dosya
            val yeni = kuyuKimlikGocu(container)
            if (yeni === container) dosya else {
                degisti = true
                dosya.copy(experimentSetupContainer = yeni)
            }
        }
        return if (degisti) sonuc else dosyalar
    }

    /**
     * Kuyu adı görsel kısaltma (kuyunun içine yazılan metin).
     * 10+ karakter → ilk 9 karakter + `…`; daha kısalar aynen döner.
     */
    fun kuyuAdiKisalt(ad: String, sinir: Int = 9): String =
        if (ad.length <= sinir) ad else ad.take(sinir) + "…"

    /** Plaka çizinme renkleri (ARGB; Compose bağımlılığı yok → JVM testi). */
    data class PlakaRenkleri(
        val plakaArgb: Int,     // plaka zemini
        val cerperArgb: Int,    // kuyu çeperi / plaka sınırları
        val yaziArgb: Int,      // satır/sütun/kuyu yazısı
        val golgeArgb: Int,     // boş kuyu iç gölgesi (alpha gömülü)
        val parlaklikArgb: Int  // dolum yüzeyi parlaklık çerçevesi
    )

    /**
     * Tema kuralı (Madde 10b):
     * - **koyu tema**: plaka mevcut koyu zemin, çeper/sınırlar **beyaz**, yazı beyaz,
     * - **açık tema**: plaka **krem** (`0xFFFFF8E7`), sınırlar ve yazılar **siyah**.
     *
     * [arkaplanArgb] `MaterialTheme.colorScheme.background` → YIQ luminans > 128
     * açık temadır ([koyuTemaMi] ile aynı eşik).
     */
    fun plakaRenkleri(arkaplanArgb: Int): PlakaRenkleri =
        if (koyuTemaMi(arkaplanArgb)) {
            PlakaRenkleri(
                plakaArgb = 0xFF1B2028.toInt(),      // tema SurfaceContainer (mevcut koyu plaka)
                cerperArgb = 0xFFFFFFFF.toInt(),
                yaziArgb = 0xFFFFFFFF.toInt(),
                golgeArgb = 0xCC000000.toInt(),
                parlaklikArgb = 0xFFFFFFFF.toInt()
            )
        } else {
            PlakaRenkleri(
                plakaArgb = 0xFFFFF8E7.toInt(),      // krem plaka
                cerperArgb = 0xFF000000.toInt(),
                yaziArgb = 0xFF000000.toInt(),
                golgeArgb = 0x40000000.toInt(),
                parlaklikArgb = 0xFFFFFFFF.toInt()
            )
        }

    // ── Plaka hızlı seçimi (satır/sütun/tüm başlığı ve çipleri) ─────────────

    /** Geçerli tüm kuyu kimlikleri (`"A1"`…`"H12"`). */
    fun kuyuKimlikleri(rows: Int, cols: Int): Set<String> {
        if (rows <= 0 || cols <= 0) return emptySet()
        return buildSet {
            for (r in 0 until rows) {
                val harf = ('A' + r).toChar()
                for (c in 1..cols) add("$harf$c")
            }
        }
    }

    /** `"A1"` → ('A', 1); grid kimliği değilse `null`. */
    fun kimligiCoz(kimlik: String): Pair<Char, Int>? {
        if (kimlik.length < 2) return null
        val harf = kimlik.first().uppercaseChar()
        if (harf !in 'A'..'Z') return null
        val sutun = kimlik.substring(1).toIntOrNull() ?: return null
        return harf to sutun
    }

    /** [row] satırı tam seçili değilse tamamlar, tam seçiliyse seçime alır. */
    fun satirSeciminiDegistir(secim: Set<String>, row: Char, cols: Int): Set<String> {
        val satir = (1..cols).map { "$row$it" }.toSet()
        if (satir.isEmpty()) return secim
        return if (satir.all { it in secim }) secim - satir else secim + satir
    }

    /** [col] sütunu tam seçili değilse tamamlar, tam seçiliyse seçime alır. */
    fun sutunSeciminiDegistir(secim: Set<String>, col: Int, rows: Int): Set<String> {
        val sutun = (0 until rows).map { "${('A' + it).toChar()}$col" }.toSet()
        if (sutun.isEmpty()) return secim
        return if (sutun.all { it in secim }) secim - sutun else secim + sutun
    }

    /** Seçimdeki kuyuların satırlarını tam seçime genişletir (çıkarma yapmaz). */
    fun satirlariGenislet(secim: Set<String>, rows: Int, cols: Int): Set<String> = buildSet {
        addAll(secim)
        for (kimlik in secim) {
            val (row, _) = kimligiCoz(kimlik) ?: continue
            if (row - 'A' !in 0 until rows) continue
            for (c in 1..cols) add("$row$c")
        }
    }

    /** Seçimdeki kuyuların sütunlarını tam seçime genişletir (çıkarma yapmaz). */
    fun sutunlariGenislet(secim: Set<String>, rows: Int, cols: Int): Set<String> = buildSet {
        addAll(secim)
        for (kimlik in secim) {
            val (_, col) = kimligiCoz(kimlik) ?: continue
            if (col !in 1..cols) continue
            for (r in 0 until rows) add("${('A' + r).toChar()}$col")
        }
    }

    /** Seçim zaten yalnız tam satırlardan oluşuyorsa "Satır" çipi uygulanmış sayılır. */
    fun satirlarSeciliMi(secim: Set<String>, rows: Int, cols: Int): Boolean =
        secim.isNotEmpty() && satirlariGenislet(secim, rows, cols) == secim

    /** Seçim zaten yalnız tam sütunlardan oluşuyorsa "Sütun" çipi uygulanmış sayılır. */
    fun sutunlarSeciliMi(secim: Set<String>, rows: Int, cols: Int): Boolean =
        secim.isNotEmpty() && sutunlariGenislet(secim, rows, cols) == secim

    /** Tüm kuyular seçiliyse "Tümü" çipi uygulanmış sayılır. */
    fun tumSeciliMi(secim: Set<String>, rows: Int, cols: Int): Boolean =
        secim.isNotEmpty() && kuyuKimlikleri(rows, cols).all { it in secim }

    // ── Ölçüm sistemi (Madde 5) ───────────────────────────────────────────────

    /** Yürütücü hızlı ölçüm kısayolları (hedef başına hazır düğmeler). */
    val OLCUM_KISAYOLLARI = listOf("pH", "Sıcaklık", "Tuzluluk", "Oksijen", "OD")

    /** Kısayol → varsayılan birim (adımın birimi boşsa kısayol birimi yazılır). */
    fun olcumKisayolBirimi(ad: String): String = when (ad.trim()) {
        "Sıcaklık" -> "°C"
        "Tuzluluk" -> "mS/cm"
        "Oksijen" -> "mg/L"
        else -> ""
    }

    /** Ölçüm kaydı üretir: [tarih] = şimdi, ISO-8601 yerel biçim (metinsel = kronolojik sıralama). */
    fun olcumOlustur(
        hedef: String,
        ad: String,
        deger: String,
        birim: String = "",
        prosedurId: String? = null,
        adim: Int? = null
    ): OlcumKaydi = OlcumKaydi(
        hedef = hedef.trim(),
        ad = ad.trim(),
        deger = deger.trim(),
        birim = birim.trim(),
        tarih = java.time.LocalDateTime.now()
            .format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME),
        prosedurId = prosedurId,
        adim = adim
    )

    /**
     * Her ölçüm adı için en güncel kayıt (ISO tarih metinsel olarak da kronolojiktir).
     * Sonuç ad adına göre sıralıdır (tutarlı gösterim).
     */
    fun enGuncelOlcumler(olcumler: List<OlcumKaydi>): List<OlcumKaydi> =
        olcumler
            .groupBy { it.ad }
            .mapNotNull { (_, kayitlar) -> kayitlar.maxByOrNull { it.tarih } }
            .sortedBy { it.ad }

    /** [ad] ölçümünün hedefe ait tüm kayıtları — en yeni önce. */
    fun olcumGecmisi(olcumler: List<OlcumKaydi>, ad: String): List<OlcumKaydi> =
        olcumler.filter { it.ad == ad }.sortedByDescending { it.tarih }

    /** Özet satırı: "pH 7.2 · OD 0.45" (her ad için en güncel kayıt). */
    fun olcumOzetiSatiri(olcumler: List<OlcumKaydi>): String =
        enGuncelOlcumler(olcumler)
            .joinToString(" · ") { "${it.ad} ${it.deger}".trim() }

    /** ISO tarih → "dd.MM.yyyy HH:mm" gösterimi (çevrim başarısızsa ham metin döner). */
    fun tarihGosterimi(iso: String): String = try {
        java.time.LocalDateTime.parse(iso, java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    } catch (e: Exception) {
        iso
    }
}
