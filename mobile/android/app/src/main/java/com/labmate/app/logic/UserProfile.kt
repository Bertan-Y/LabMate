package com.labmate.app.logic

import java.util.Locale

/**
 * Faz 11 — masaüstündeki profil (unvan, isim, ORCID, enstitü) **saf** modeli.
 *
 * Masaüstü kaynakları (salt okunur port):
 *  - `ui/views/ayarlar.html:27-56` → 4 alanlık düzenleme formu
 *  - `core/backend_web.py:1083-1089` `save_profile` → `user_title` / `user_name` /
 *    `user_orcid` / `user_institute`
 *  - `core/backend_web.py:1047-1050` → masaüstü varsayılanları
 *  - `core/window.py:716-730` `get_user_display_name` → `"{title} {name}"`
 *  - `export_tools.py:161-185` → LaTeX yazar satırı; `:124-137` → `_escape_latex`
 *  - `core/uyeler.py:2-19` → `UNVAN_ON_EKLERI`, `:71-76` → `canli_unvan`
 *
 * Bu dosya **safdır**: `Context`, `SharedPreferences`, ViewModel bağımlılığı yoktur.
 * Depolama `logic/preferences/SettingsManager` üzerindedir (masaüstünde de düz metin).
 */
data class UserProfile(
    val title: String = "",
    val name: String = "",
    val orcid: String = "",
    val institute: String = ""
)

/**
 * Profil alanı uzunluk sınırları (UI + `SettingsManager.profilYaz` boğazı).
 *
 * Alanlar düz `SharedPreferences`'a ve `.tex` yazar satırına/audit kaydına
 * aynen yazılır → sınırsız girdi depolama/enflasyon vektörüdür; boyut
 * sınırı veri **bütünlüğü** savunması olarak tek noktadan uygulanır.
 */
const val MAX_UNVAN = 32
const val MAX_ISIM = 120
const val MAX_ORCID = 32
const val MAX_ENSTITU = 120

/** Masaüstü unvan seçimi (`ayarlar.html` `<select id="profile-title">`) — 8 değer + boş. */
val UNVANLAR: List<String> = listOf(
    "", "Prof. Dr.", "Doç. Dr.", "Dr. Öğr. Üyesi", "Dr.", "Arş. Gör.", "Öğr. Gör.", "Uzm.", "Öğrenci"
)

/** Boş unvan seçiminin ekrandaki etiketi (`ayarlar.html` → `Seçiniz...`). */
const val UNVAN_SECIM = "Seçiniz..."

/** ORCID alanı ipucu (`ayarlar.html` placeholder). */
const val ORCID_IPUCU = "0000-0000-0000-0000"

private val ORCID_BICIM = Regex("""^\d{4}-\d{4}-\d{4}-\d{3}[\dX]$""")

/**
 * ORCID biçimi kontrolü — `ayarlar.html` placeholder'ı ile aynı desen.
 *
 * Masaüstünde **checksum doğrulaması yok** (`modals.js` yalnızca zorunlu alan
 * kontrolü yapar); bu nedenle burada yalnızca biçim sorulur ve sonuç **ne olursa
 * olsun kaydetmeyi engellemez** — yalnızca ince bir uyarı üretir.
 */
fun isValidOrcid(s: String): Boolean = ORCID_BICIM.matches(s.trim())

/**
 * ORCID ISO 7064 MOD 16-2 doğrulama basamağı (opsiyonel).
 *
 * Yalnızca uyarı metnini zenginleştirmek için kullanılır; kaydetmeye engel değildir.
 * Referans: `0000-0002-1825-0097` (ORCID'in örnek kimliği) → geçerli.
 */
fun orcidChecksumGecerli(s: String): Boolean {
    val ham = s.trim().replace("-", "")
    if (!Regex("""^\d{15}[\dX]$""").matches(ham)) return false
    var toplam = 0
    for (i in 0 until 15) toplam = (toplam + (ham[i] - '0')) * 2
    val sonuc = (12 - (toplam % 11)) % 11
    val beklenen = if (sonuc == 10) 'X' else ('0' + sonuc)
    return ham[15] == beklenen
}

/**
 * Masaüstü `core/window.py:716-730` `get_user_display_name` paritesi:
 * `"{title} {name}".trim()` → boşsa `null` (fallback zinciri çağıran taraftadır:
 * e-posta → varsayılan).
 */
fun displayName(profile: UserProfile): String? {
    val unvan = profile.title.trim()
    val isim = profile.name.trim()
    val gorunur = if (unvan.isEmpty()) isim else "$unvan $isim".trim()
    return gorunur.ifEmpty { null }
}

/**
 * Masaüstü `core/uyeler.py:2-19` `unvani_temizle` portu — sıra masaüstüyle birebirdir
 * (`"Dr. Öğr. Üyesi "` → `"Dr. "` sözlüğü tetikler; tersi olsaydı unvan yarım kalırdı).
 */
fun unvaniTemizle(ad: String): String {
    if (ad.isEmpty()) return ad
    var temiz = ad
    val kucuk = ad.lowercase(Locale.ROOT)
    for (onEk in UNVAN_ON_EKLERI) {
        if (kucuk.startsWith(onEk.lowercase(Locale.ROOT))) {
            temiz = ad.substring(onEk.length).trim()
            break
        }
    }
    return temiz
}

/** `core/uyeler.py:2-7` `UNVAN_ON_EKLERI` — sıra korunmuştur. */
private val UNVAN_ON_EKLERI = listOf(
    "Prof. Dr. ", "Doç. Dr. ", "Dr. Öğr. Üyesi ", "Yrd. Doç. Dr. ",
    "Prof. ", "Doç. ", "Yrd. Doç. ",
    "Arş. Gör. ", "Öğr. Gör. ", "Uzm. ", "Dr. ", "Öğrenci ",
    "Prof. Dr.", "Doç. Dr.", "Dr. Öğr. Üyesi", "Yrd. Doç. Dr.",
    "Arş. Gör.", "Öğr. Gör.", "Uzm.", "Dr.", "Öğrenci"
)

/**
 * Masaüstü `export_tools.py:124-137` `LaTeXExporter._escape_latex` portu.
 *
 * Tek geçişli (chained `replace` değil) — aksi halde eklenen kaçış karakterleri
 * sonraki kurallarla ikinci kez kaçar. Sözlük sırası (Python 3 dict) korunur.
 *
 * **Bilinçli parite sapması:** masaüstü `\` karakterini kaçırır (ham LaTeX
 * komut enjeksiyonu, `_escape_latex` açığı); burada `\` → `\textbackslash{}`
 * ile kaçırılır — çıktı yalnızca `\` içeren profil alanlarında masaüstünden
 * farklılaşır ve güvenlik lehinedir (`LatexManager.escapeLatex` ile aynı
 * hedef biçim).
 */
fun escLatex(text: String): String {
    if (text.isEmpty()) return ""
    val sb = StringBuilder(text.length + 8)
    for (ch in text) {
        when (ch) {
            '&' -> sb.append("\\&")
            '%' -> sb.append("\\%")
            '$' -> sb.append("\\$")
            '#' -> sb.append("\\#")
            '_' -> sb.append("\\_")
            '{' -> sb.append("\\{")
            '}' -> sb.append("\\}")
            '~' -> sb.append("\\textasciitilde{}")
            '^' -> sb.append("\\textasciicircum{}")
            '\\' -> sb.append("\\textbackslash{}")
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

/**
 * Masaüstünün `\author{...}` için ürettiği **profil yazar satırı**
 * (`export_tools.py:174-185`):
 *
 *  - `title == "Öğrenci"` → ünvan yazılmaz
 *  - `institute` doluysa → `\\ <enstitü>`
 *  - `orcid` doluysa → `\\ ORCID: <orcid>`
 *  - `\\` iki gerçek tersbaktıştır (LaTeX satır sonu)
 *
 * `null` → profilin adı da unvanı da boş; çağıran taraf varsayılan yazıyı kullanır
 * (Android'de `"LabMate Araştırmacısı"`, masaüstünde üye listesinden sonra
 * `"Belirtilmemiş"`). Üyelik listesiyle mükerrer elenmesi (`:166-171`) bu katmanın
 * değil, LaTeX çıktısında `uyeler` zaten bulunmadığı için kapsam dışıdır.
 */
fun authorLatex(profile: UserProfile): String? {
    val profilVar = profile.name.isNotBlank() || profile.title.isNotBlank()
    if (!profilVar) return null

    val benimAdim =
        if (profile.title.trim().lowercase(Locale.ROOT) == "öğrenci") profile.name.trim()
        else "${profile.title} ${profile.name}".trim()

    var satir = escLatex(benimAdim)
    if (profile.institute.isNotEmpty()) satir += "\\\\ ${escLatex(profile.institute)}"
    if (profile.orcid.isNotEmpty()) satir += "\\\\ ORCID: ${escLatex(profile.orcid)}"
    return satir
}
