package com.labmate.app.logic

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.labmate.app.data.JsonExtras
import com.labmate.app.data.Procedure
import com.labmate.app.data.Project
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Faz 10d — Kayıtlı prosedürü başka projelere kopyalama (paylaşım) mantığı.
 *
 * Masaüstü birebir portu:
 *  - `core/backend_web.py:2419-2446` `kopyalanabilir_projeler()`
 *  - `core/backend_web.py:2449-2581` `copy_prosedur_html()`
 *  - `core/backend_web.py:2373-2391` `_kopyalanabilir_uyelik()` (üyelik kapısı)
 *  - `core/backend_web.py:2408-2416` `_benzersiz_prosedur_ad()`
 *  - `core/backend_web.py:2351-2361` audit `PROSEDUR_KOPYALANDI`
 *
 * Bu dosya **safdır**: ağ, dosya, Context, ViewModel bağımlılığı yoktur.
 * Yazım (kaydetme + audit) çağıran katmanın (LabMateViewModel) sorumluluğundadır.
 */

/** Oturum kimliği. `ad` ünvan temizlenmiş; `email` casefold edilerek karşılaştırılır. */
data class ProfileIdentity(
    val ad: String = "",
    val email: String = ""
)

/**
 * Başarıyla kopyalanan bir hedef.
 * [ad] kopyanın hedefteki benzersiz adı, [kopya] hedefe eklenecek Prosedür nesnesi.
 */
data class ShareTarget(
    val projectId: String,
    val ad: String,
    val kopya: Procedure
)

/**
 * Kapıdan dönemeyen hedef.
 * [sebep] masaüstündeki sebep anahtarlarıyla aynıdır (bkz. [ShareSebep]).
 */
data class Skipped(
    val projectId: String,
    val sebep: String,
    val detay: String? = null
)

/**
 * Kopyalama sonucu — masaüstü `copy_prosedur_html` yanıt şemasının karşılığı.
 * `ok` matrisi (masaüstü O2): tüm hedefler atlandı → false; hiç hedef yok → true;
 * karışık → true.
 */
data class ShareOutcome(
    val eklenen: List<ShareTarget> = emptyList(),
    val atlanan: List<Skipped> = emptyList()
) {
    val toplam: Int get() = eklenen.size
    val ok: Boolean get() = eklenen.isNotEmpty() || atlanan.isEmpty()
    val hata: String? get() = if (ok) null else "hedeflere_kopyalanamadi"
}

/** Masaüstündeki `atlanan[].sebep` anahtarları (değiştirilmez). */
object ShareSebep {
    const val PROJE_BULUNAMADI = "proje_bulunamadi"
    const val KENDINE_KOPYALANAMAZ = "kendine_kopyalanamaz"
    const val GECERSIZ_HEDEF = "gecersiz_hedef"
    const val UYE_DEGILSIN = "uye_degilsin"
    const val BOZUK_LISTE = "bozuk_liste"
    const val HATA = "hata"
}

/** Masaüstündeki `audit_log_ekle(..., action=...)` aksiyon kodu. */
const val AUDIT_PROSEDUR_KOPYALANDI = "PROSEDUR_KOPYALANDI"

/**
 * Masaüstündeki `uyeler` alanını okur.
 *
 * `null` dönerse **alan hiç yoktur** (Android'in kendi şeması); dolu liste
 * dönerse alan vardır — ister boş ister dolu olsun masaüstü semantiği uygulanır.
 * Android'de `uyeler` bilinmeyen bir alandır ve `JsonExtras` içinde saklanır.
 */
private fun uyeleriOku(proje: Project): List<Map<String, String>>? {
    val ham: JsonElement = proje.getExtra()["uyeler"] ?: return null
    return when (ham) {
        is JsonArray -> ham.mapNotNull { oge ->
            val nesne = oge as? JsonObject ?: return@mapNotNull null
            mapOf(
                "ad" to nesne.alanMetni("ad"),
                "unvan" to nesne.alanMetni("unvan"),
                "email" to nesne.alanMetni("email"),
                "rol" to nesne.alanMetni("rol")
            )
        }
        // Masaüstü: string ise `string_to_uyeler` ile ayrılır.
        is JsonPrimitive -> if (ham.isString) {
            AssignNormalize.stringToUyeler(ham.asString)
        } else {
            emptyList()
        }
        // Masaüstü: liste değilse `[]`.
        else -> emptyList()
    }
}

private fun JsonObject.alanMetni(anahtar: String): String {
    val el = get(anahtar) ?: return ""
    return if (el.isJsonPrimitive) el.asString ?: "" else ""
}

private fun extrasMetin(proje: Project, anahtar: String): String {
    val el = proje.getExtra()[anahtar] ?: return ""
    return if (el.isJsonPrimitive) el.asString ?: "" else ""
}

/**
 * Masaüstü `WebBackend._kopyalanabilir_uyelik` portu — üyelik kapısı.
 *
 * Üç kriterden biri yeterli:
 *  1. `eskiKume` içinde pid (masaüstü `_kullanici_proje_kumeleri` karşılığı)
 *  2. `uyeler[].ad` ünvan temizlenmiş + `adEslesir` ile kimlik.ad ile eşleşiyor
 *  3. `uyeler[].email` casefold eşit
 *
 * **Android kararı — bilinçli genişletme:** `uyeler` alanı **hiç yoksa** Android
 * tek cihaz / tek kullanıcı modelindedir; her proje kullanıcıya ait sayılır ve
 * kapı `true` döner. `uyeler` masaüstünden gelmişse (JsonExtras) kapı aynen
 * masaüstündeki gibi uygulanır — yani `uye_degilsin` yalnızca masaüstünden
 * senkronlanmış projelerde tetiklenebilir.
 *
 * `uyeler == []` ise masaüstünde olduğu gibi `arastirmacilar` metnine düşülür.
 * `rol` alanı okunur; `owner` her koşulda geçer (Android eki), `member` ise
 * yalnız ad/e-posta kriterleriyle geçer — masaüstü de rol ayırmaz.
 */
fun kopyalanabilirUyelik(
    hedef: Project,
    kimlik: ProfileIdentity,
    eskiKume: Set<String> = emptySet()
): Boolean {
    if (hedef.id.isNotEmpty() && hedef.id in eskiKume) return true

    val kayitlar = uyeleriOku(hedef) ?: return true // alan yok → tek-kullanıcı modeli

    val adaylar: List<Map<String, String>> = if (kayitlar.isNotEmpty()) {
        kayitlar
    } else {
        AssignNormalize.stringToUyeler(extrasMetin(hedef, "arastirmacilar"))
    }

    val emailim = kimlik.email.trim()
    val adim = kimlik.ad.trim()

    for (uye in adaylar) {
        if (uye["rol"].orEmpty().equals("owner", ignoreCase = true)) return true
        val uyeAd = uye["ad"].orEmpty()
        if (adim.isNotEmpty() && AssignNormalize.adEslesir(uyeAd, adim)) return true
        val uyeEposta = uye["email"].orEmpty().trim()
        if (emailim.isNotEmpty() && uyeEposta.isNotEmpty() &&
            uyeEposta.equals(emailim, ignoreCase = true)
        ) {
            return true
        }
    }
    return false
}

/** Masaüstü `_baslangic_sira_key` karşılığı: geçerli tarih (0) önce, ikincil ad. */
data class BaslangicSira(
    val gecerlilik: Int,
    val eksiGun: Long,
    val ad: String
) : Comparable<BaslangicSira> {
    override fun compareTo(other: BaslangicSira): Int {
        if (gecerlilik != other.gecerlilik) return gecerlilik.compareTo(other.gecerlilik)
        if (eksiGun != other.eksiGun) return eksiGun.compareTo(other.eksiGun)
        return ad.compareTo(other.ad)
    }
}

/**
 * Masaüstündeki `baslangic` azalan sıralaması (geçersiz tarihler sonda, ikincil ad
 * casefold). Android `baslangic` biçimi `dd.MM.yyyy HH:mm`; ISO kökenli
 * değerler de kabul edilir.
 */
fun baslangicSiraAnahtari(proje: Project): BaslangicSira {
    val gunluk = proje.baslangic.trim().take(10)
    val gun: Long? =
        runCatching {
            LocalDate.parse(gunluk, DateTimeFormatter.ofPattern("dd.MM.yyyy")).toEpochDay()
        }.getOrNull()
            ?: runCatching { LocalDate.parse(gunluk).toEpochDay() }.getOrNull()
    val ad = proje.ad.lowercase(Locale.ROOT)
    return if (gun == null) BaslangicSira(1, 0L, ad) else BaslangicSira(0, -gun, ad)
}

/**
 * Masaüstü `kopyalanabilir_projeler()` portu — kaynak proje hariç, üyelik
 * kapısından geçen hedefler, `baslangic` azalan sıralı.
 */
fun kopyalanabilirProjeler(
    tumProjeler: List<Project>,
    kaynakProjectId: String,
    benimKimligim: ProfileIdentity,
    eskiKume: Set<String> = emptySet()
): List<Project> =
    tumProjeler
        .filter { it.id != kaynakProjectId }
        .filter { kopyalanabilirUyelik(it, benimKimligim, eskiKume) }
        .sortedWith(compareBy { baslangicSiraAnahtari(it) })

/**
 * Paylaş diyaloğunun **onay** anındaki filtresi: işaretlenen kimliklere karşılık
 * gelen hedef projeler, aday listesindeki **sıra korunarak**.
 *
 * Diyaloğun seçilebilirliği (`enabled = seciliIdler.isNotEmpty()`), satır sayısı
 * (`seciliIdler.size`) ve kopya sonucu (`ShareOutcome`) zaten saf tiplerle
 * ifade edilir; bu fonksiyon arayüz ile çekirdek arasındaki tek adımı kapatır.
 * Arayüz katmanında döngü/filtre **yazmaz**, yalnızca bunu çağırır.
 */
fun seciliHedefProjeler(
    adaylar: List<Project>,
    seciliIdler: Set<String>
): List<Project> =
    if (seciliIdler.isEmpty()) emptyList() else adaylar.filter { seciliIdler.contains(it.id) }

/**
 * Masaüstü `_benzersiz_prosedur_ad` portu:
 * `Ad` → `Ad (kopya)`, doluysa `Ad (kopya 2)` … `Ad (kopya 20)`, o da doluysa
 * epoch saniye (`Ad (kopya <epoch>)`).
 */
fun benzersizProsedurAd(mevcut: Set<String>, ad: String): String {
    if (ad !in mevcut) return ad
    val adaylar = ArrayList<String>(21)
    adaylar.add("$ad (kopya)")
    for (n in 2..20) adaylar.add("$ad (kopya $n)")
    for (aday in adaylar) if (aday !in mevcut) return aday
    return "$ad (kopya ${System.currentTimeMillis() / 1000})"
}

/** Hedefin prosedür listesi kullanılabilir mi? (masaüstü `bozuk_liste` kapısı) */
private fun listeBozukMu(hedef: Project): Boolean {
    if (!hedef.isReadable) return true
    val liste: List<Procedure?>? = hedef.procedures
    if (liste == null) return true
    return liste.any { it == null }
}

/**
 * Masaüstü `copy_prosedur_html` kopya üretimi: deep copy + referans temizliği +
 * benzersiz ad.
 *
 *  - `malzemeler` / `beklemeler` / `protocolSteps` eleman eleman kopyalanır
 *    (deep copy); kopya üzerinde değişiklik kaynağı **etkilemez**.
 *  - `experimentId` → `null` (masaüstü `bagli_deney_id` temizliği); kaynak
 *    deneyin adı [Procedure.sourceExperimentName] alanında korunur
 *    ([kaynakDeneyAdi]) — arayüzde kopya rozetinin altında "Kaynak: …" satırı.
 *  - `original_ad` masaüstünde bilinmeyen bir alandır; Android'de `JsonExtras`
 *    içinde yaşar. Kopyaya **yeni bir id** verildiği için kopyanın extras
 *    kovası boş başlar → `original_ad` kopyaya taşınmaz (masaüstü `pop` eşdeğeri).
 *  - Yeni id, JsonExtras anahtar çakışmasını da engeller.
 *
 * [kaynakProje] verilirse orijinal `experiment_id` üzerinden deney adı çözülür;
 * verilmezse (veya deney listede yoksa) kaynağın kendi `sourceExperimentName`
 * değeri korunur — böylece kopyanın kopyası da kaynak etiketini yitirmez.
 */
fun proseduruKopyala(
    kaynak: Procedure,
    hedefProje: Project,
    kaynakProje: Project? = null
): Procedure {
    val mevcutAdlar = hedefProje.procedures.filterNotNull().map { it.ad }.toSet()
    val kopya = Procedure(
        id = UUID.randomUUID().toString(),
        ad = benzersizProsedurAd(mevcutAdlar, kaynak.ad),
        malzemeler = java.util.concurrent.CopyOnWriteArrayList(
            kaynak.malzemeler.filterNotNull().map { it.copy() }
        ),
        beklemeler = java.util.concurrent.CopyOnWriteArrayList(
            kaynak.beklemeler.filterNotNull().map { it.copy() }
        ),
        adimlar = kaynak.adimlar,
        protocolSteps = java.util.concurrent.CopyOnWriteArrayList(
            kaynak.protocolSteps.filterNotNull().map { it.copy() }
        ),
        experimentId = null,
        sourceExperimentName = kaynakDeneyAdi(kaynak, kaynakProje)
    )
    JsonExtras.forget(JsonExtras.PROCEDURE, kopya.id)
    return kopya
}

/**
 * Kaynak prosedürün bağlı olduğu deneyin adı (kopyada rozet altına yazılır).
 * `experiment_id` yoksa ya da kaynak projede deney bulunamazsa kaynağın kendi
 * `sourceExperimentName` değeri (kopya-için-kopya) geri gelir.
 */
fun kaynakDeneyAdi(kaynak: Procedure, kaynakProje: Project?): String? =
    kaynak.experimentId
        ?.let { id -> kaynakProje?.experiments?.firstOrNull { it.id == id }?.ad }
        ?: kaynak.sourceExperimentName

/**
 * Kopyalama döngüsü — yazım **yapmaz**, yalnızca planı döndürür.
 *
 * Kapı sırası masaüstü ile birebir aynıdır:
 * `proje_bulunamadi → kendine_kopyalanamaz → gecersiz_hedef → uye_degilsin → bozuk_liste`.
 *
 * Bir hedefte hata çıksa bile diğer hedeflere devam edilir (kısmi başarı).
 */
fun kopyalamaCalistir(
    kaynakProjectId: String,
    kaynakProcedure: Procedure,
    hedefIdleri: List<String>,
    tumProjeler: List<Project>,
    benimKimligim: ProfileIdentity,
    eskiKume: Set<String> = emptySet()
): ShareOutcome {
    val harita = LinkedHashMap<String, Project>(tumProjeler.size)
    for (proje in tumProjeler) harita[proje.id] = proje

    val eklenen = ArrayList<ShareTarget>()
    val atlanan = ArrayList<Skipped>()

    for (pid in hedefIdleri) {
        val hedef = harita[pid]
        if (hedef == null) {
            atlanan.add(Skipped(pid, ShareSebep.PROJE_BULUNAMADI))
            continue
        }
        if (pid == kaynakProjectId) {
            atlanan.add(Skipped(pid, ShareSebep.KENDINE_KOPYALANAMAZ))
            continue
        }
        if (hedef.id.trim().isEmpty()) {
            atlanan.add(Skipped(pid, ShareSebep.GECERSIZ_HEDEF))
            continue
        }
        if (!kopyalanabilirUyelik(hedef, benimKimligim, eskiKume)) {
            atlanan.add(Skipped(pid, ShareSebep.UYE_DEGILSIN))
            continue
        }
        if (listeBozukMu(hedef)) {
            atlanan.add(Skipped(pid, ShareSebep.BOZUK_LISTE))
            continue
        }
        try {
            val kopya = proseduruKopyala(kaynakProcedure, hedef, harita[kaynakProjectId])
            eklenen.add(ShareTarget(pid, kopya.ad, kopya))
        } catch (e: Exception) {
            // Masaüstü: `" ".joinToString(str(e).split())[:120]` — metin sızdırmaz.
            val detay = (e.toString())
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .take(120)
                .ifEmpty { e.javaClass.simpleName }
            atlanan.add(Skipped(pid, ShareSebep.HATA, detay))
        }
    }
    return ShareOutcome(eklenen, atlanan)
}

/**
 * Nesne tabanlı köprü: UI seçimi `List<Project>` olarak tutar.
 * Verilen nesneler zaten elde olduğundan `proje_bulunamadi` üretilmez.
 * [kaynakProje] hedef listesinde olmadığı için ayrıca verilir
 * (kopyanın `sourceExperimentName` alanı ondan çözülür).
 */
fun kopyalamaCalistir(
    kaynakProjectId: String,
    kaynakProcedure: Procedure,
    hedefler: List<Project>,
    benimKimligim: ProfileIdentity,
    eskiKume: Set<String> = emptySet(),
    kaynakProje: Project? = null
): ShareOutcome = kopyalamaCalistir(
    kaynakProjectId = kaynakProjectId,
    kaynakProcedure = kaynakProcedure,
    hedefIdleri = hedefler.map { it.id },
    tumProjeler = if (kaynakProje == null) hedefler else hedefler + kaynakProje,
    benimKimligim = benimKimligim,
    eskiKume = eskiKume
)
