# LabMate Android — Zero-Trust Güvenlik Denetimi (Faz 12a — Faz 9–11)

| | |
|---|---|
| **Tarih** | 05.10.2026 |
| **Kapsam** | Faz 9 (Drive OAuth 9a/9b — parola ile yeniden deneme, şifreli yedek), Faz 10 (10c Git geçmişi, 10d prosedür paylaşımı), Faz 11 (kullanıcı profili) + Faz 7 regresyonu |
| **Kod tabanı** | `Mobil_Uygulamalar/labmateandroid` (Faz 9–11 diff'i, çalışma ağacında uncommitted) |
| **Yöntem** | Statik inceleme (dosya:satır kanıtı), grep ile negatif doğrulama (log/secret/sink), düzeltme + regresyon testi, Gradle doğrulama |
| **Sonuç** | **0 kritik, 0 yüksek**; **4 orta/düşük bulgu düzeltildi**; **11 kabul edilen risk** gerekçelendirildi; Faz 7'den **A-01 / K-01 / K-02 devri** teyit edildi |
| **Doğrulama** | `443 test / 0 hata` (baz 436), `lint: 0 Fatal, 0 Error, 275 Warning, 20 Information`, `assembleDebug` ✅ |

---

## 1. Yönetici Özeti

Faz 9–11 değişiklikleri **Zero-Trust ekseninde** incelendi: her istek doğrulanıyor mu,
en az yetki uygulanıyor mu, doğrulanmamış girdi arayüze/oturuma ulaşabiliyor mu,
hassas veri log/hata mesajına sızıyor mu.

**Kritik/yüksek bulgu çıkmadı.** Faz 7'de konan temel kontroller (sertifika pin'leri,
Argon2id kilit, path traversal koruması, WebView sanitizasyonu, uzak gövde limitleri,
`allowBackup=false`, `cleartextTrafficPermitted=false`) **regresyona uğramamış**:

- `network_security_config.xml` → 5 gerçek pin, `cleartextTrafficPermitted="false"` (satır 4, 26–34).
- `AndroidManifest.xml:8` → `allowBackup="false"`; Faz 9–11 diff'i yalnız **geniş `labmate://`
  BROWSABLE intent-filter'ını kaldırmış** (şu an yalnız `scheme=labmate host=oauth`) → yüzey
  daralmış; `allowBackup`/izin değişikliği yok.
- `backup_rules.xml` / `data_extraction_rules.xml` → `projects` **include'ları kalkmış, boş**;
  hassas başka include yok → yedek kapsamı uygulama-özel dizinle sınırlı.
- `addJavascriptInterface` yalnız `RichTextEditor.kt:91`; `Runtime.exec(String)`,
  `TrustAllX509TrustManager`, `HostnameVerifier` bypass → uygulama kodunda **0**.
- Gömülü sır taraması (`sk-`, `api_key =`, `Bearer `, `client_secret`, `AIza`) → yalnız
  çalışma-zamanı token kullanımları; `strings.xml`/repo içinde sır **yok**, `.gitignore`
  `local.properties`'i kapsıyor.
- Token/uri log sızıntısı: `Log.d(uri)` / `Log.d(authError)` → **0**; `authError` yalnız
  `MainActivity.kt:172-176` snackbar'a gidiyor; `SettingsScreen.kt:206-213` yalnız
  anahtar adını (`labmate.oauth.clientId`) gösteriyor, **değeri değil**.

**Düzeltilen 4 bulgu** doğrulanmamış girdi / çıktı kodlama ekseninde:

1. **Doğrulanmamış OAuth geri çağrısı** → sahte mesaj enjeksiyonu + süregelen PKCE
   oturumunun silinmesi (herhangi bir uygulama/sayfa `labmate://oauth?error=…` gönderebilir).
2. **Token ucu ham hata gövdesinin UI'a yansıması** → olası jeton sızıntısı.
3. **`escLatex` `\` karakterini kaçırmıyordu** → profil alanlarından LaTeX komut enjeksiyonu
   (aynı uygulamanın `LatexManager.escapeLatex` ile iç tutarsızlık).
4. **Profil alanlarında uzunluk sınırı yoktu** → SharedPreferences/audit/`.tex` şişmesi.

**Kabul edilen riskler** (§4) ağırlıkla **masaüstü paritesi** kaynaklı: en önemlileri
**paylaşımda üyelik kapısının ad-eşleşmesine dayanması** (kimlik alanı kullanıcı
kontrollü) ve **Faz 7'den devreden şifreli→düz JSON migrasyonu (K-01)**.

---

## 2. Bulgular

### 2.1 Düzeltilen

| ID | Önem | Konum | Sorun | İstismar | Durum | Açıklama |
|----|------|-------|-------|----------|-------|----------|
| **ZT-F12-01** | 🟡 **Orta** | `logic/DriveAuthManager.kt:202-216` | Doğrulanmamış OAuth geri çağrısı girdisi | Yakın/ağ: herhangi bir uygulama veya web sayfası `labmate://oauth?error=<metin>` gönderir → (a) snackbar'a **sahte mesaj** basılır, (b) `clearPending()` state doğrulaması **öncesinde** çalıştığı için **devam eden yetkilendirme iptal edilir** (CWE-345 / CWE-862) | **Düzeltildi** | `clearPending()` yalnız **state eşleşiyorsa**; bilinmeyen `error` değeri güvenli alfebe (`^[A-Za-z_]{1,64}$`) dışındaysa **yansıtılmıyor** |
| **ZT-F12-02** | 🟡 **Orta** | `logic/DriveAuthManager.kt:382-419` | Token ucu **JSON olmayan** ham hata gövdesi UI'a aynen yazıldı | Uzak: proxy/CDN/arayüz hatası gövdesi jeton içerirse (`access_token=…`, `ya29.…`) kullanıcı arayüzüne/ekran görüntüsüne sızar (CWE-209 / CWE-532) | **Düzeltildi** | `redactSecrets()` → `ya29.*`, `1//*`, `*_token[=:]*` parçaları `[jeton gizlendi]` ile maskelenir; JSON/HTML dalları (mevcut test beklentileri) değişmedi |
| **ZT-F12-03** | 🟡 **Orta** | `logic/UserProfile.kt:107-134` `escLatex` | `\` LaTeX kaçışı yok | Yakın: profil alanına yazılan `\input{...}` / `\write18{...}` üretilen `.tex` dosyasında **ham komut** olarak kalır; ayrıca `LatexManager.escapeLatex` kaçırırken `escLatex` kaçırmıyordu → **iç tutarsızlık** (CWE-94 / CWE-116) | **Düzeltildi** | Tek geçişli kaçış: `\` → `\textbackslash{}`; chained `replace` yerine tek döngü (eklenen kaçışın ikinci kez kaçması engelli) |
| **ZT-F12-04** | 🟢 **Düşük** | `ui/screens/ProfileScreen.kt:159,173,190` + `logic/preferences/SettingsManager.kt:44-52` | Profil alanlarında uzunluk sınırı yok | Yakın: sınırsız isim/enstitü → SharedPreferences şişmesi, audit kaydı ve `.tex` yazar satırı enflasyonu (CWE-770) | **Düzeltildi** | Yazma boğazında `profilYaz` + UI `onValueChange` → `MAX_UNVAN=32 / MAX_ISIM=120 / MAX_ORCID=32 / MAX_ENSTITU=120` |

> **Önem kararları:** KRİTİK/YÜKSEK → bulunamadı. ORTA/DÜŞÜK → dördü de düşük maliyetle
> düzeltildi. Parite/gerekçe ile **düzeltmeyip gerekçelendirdiğim** riskler §4'tedir.

### 2.2 Temiz çıkan kontroller (negatif bulgu)

| Alan | Kanıt | Sonuç |
|------|-------|-------|
| OAuth PKCE + state | `handleRedirectDetailed` (`DriveAuthManager.kt:195-244`): `NOT_OUR_REDIRECT` → `STATE_MISMATCH` → `MISSING_CODE` → `MISSING_VERIFIER`, **fail-closed** | ✅ |
| Token/uri log sızıntısı | `Log.d(uri)` / `Log.d(authError)` → 0; `SettingsScreen.kt:206-213` yalnız anahtar adı | ✅ |
| 9b parola hata mesajı | `ProjectFileLoader` → `"Parola girilmedi"` nötr; `EncryptionManager.decryptWithPassword:87-98` istisnalarında parola/şifreli içerik yok; `diagnoseContent` yalnız format sınıflandırması | ✅ |
| 9b parola log/UI | `PasswordVisualTransformation` (`HomeScreen.kt:411-593`), `retryProjectWithPassword` (`LabMateViewModel.kt:145-160`) → log yok, deneme sayacı yalnız UI | ✅ |
| 9b yedek kapsamı | `LabMateRepository.MigrationBackup:934-960` → orijinal dosyanın **bayt kopyası**; migration yalnız `!readAsPlaintext` (şifreli kaynak) → yedek şifreli kalır; `versions_<id>/` = `filesDir/projects/` **içinde (app-private)** | ✅ |
| 9b ham bayt yolu | `SecureDriveWrapper.kt:42-46` → ham `.enc` bayt indirme yolu `return false` + yorumla kapatıldı | ✅ |
| 10c shell | `GitHistoryRunner.kt` → `ProcessBuilder(List<String>)`, `--` ayrıacığı, `-`/`:` girdi redi, `isSafeHash`, `repoDirFor:41` kökte durur, `MAX_OUTPUT_CHARS=512KB`, `TIMEOUT_MS=8000` | ✅ |
| 10c HTML/XSS | `LatexDialogs.kt:760-1150` geçmiş görünümü **tümü Compose `Text()`** (HTML sink'i yok); `RevisionDiff` `MAX_LINES=10_000 / MAX_ROWS=20_000`; `DriveRevisionClient` `HttpGuard.readBounded` (liste 512 KB, içerik 1 MB) + `requireHttps` | ✅ |
| 10d üyelik kapısı | `ProcedureShare.kt:140` `kopyalanabilirUyelik` + **mantık katmanında ikinci kontrol** `kopyalamaCalistir:294-340`; UI aday listesi de filtreli (`ProcedureScreen.kt:164-170, 988-992`) → derin savunma | ✅ |
| 10d derin kopya | `Procedure.adimlar` = String, `malzemeler/beklemeler/protocolSteps` = `.copy()` (`Models.kt:119-127`) → **paylaşılan mutable referans yok**, amplifikasyon yok | ✅ |
| 10d sahte e-posta | `ProfileIdentity.email` yalnız `DriveManager.fetchAccountEmail:183-204` (`about?fields=user(emailAddress)` + **bearer**) veya `repository.currentUserEmail` → elle sahte lenemez | ✅ |
| 11 log/PII | `UserProfileTest` / `ProfileScreen` / `ProcedureShare` / `GitHistoryRunner` dosyalarında `Log.*` **0**; profil düz SharedPreferences (parite kararı kod yorumunda belgeli, §4-KAB-03) | ✅ |
| Kopya derinliği | `proseduruProjelereKopyala` (`LabMateViewModel.kt:1104+`) `hedefIdleri` yalnız plan `eklenen` listesinden geçer; `env_id` kopyası yalnız lookup (`ProcedureScreen.kt:648`) → veri sızıntısı yok | ✅ |
| Ayrıştırma sınırları | `ProjectFileLoader` `DataCorruptionException` mesajları içerik **taşımaz**; `ProjectScanMigrationTest` / `ProjectFileLoaderTest` kapsamış | ✅ |

---

## 3. Düzeltme Dökümü

### ZT-F12-01 — Doğrulanmamış geri çağrısı girdisi (Orta)

**Kanıt (eski):**

```kotlin
val googleError = uri.getQueryParameter("error")
if (!googleError.isNullOrEmpty()) {
    clearPending()                                    // state doğrulaması ÖNCESİ
    val message = turkishTokenError(googleError)
        ?: "Drive yetkilendirme hatası: ${googleError.take(200)}"  // ham yansıtma
    publishAuthError(message)
    return RedirectResult.Failure(RedirectFailure.GOOGLE_ERROR, message)
}
```

**Sorun:** `labmate://oauth` intent-filter'ı `BROWSABLE` → herhangi bir web sayfası/uygulama
gönderebilir. İki etki: (1) `error` değeri doğrudan snackbar metnine girer (boşluk/URL
içerirse **sahte yönlendirme mesajı**), (2) `clearPending()` state kontrolünden **önce**
çalıştığı için saldırgan, kullanıcı tam Google izin ekranındayken **süregelen PKCE
oturumunu silebilir** (yetkilendirme iptali).

**Güvenli (Zero-Trust uyumlu):**

```kotlin
val googleError = uri.getQueryParameter("error")
if (!googleError.isNullOrEmpty()) {
    // Zero-Trust: geri çağrısı doğrulanmadan bekleyen PKCE oturumu silinmez;
    // state eşleşiyorsa tek kullanım kuralı korunur.
    val beklenenState = read(KEY_STATE)
    if (!beklenenState.isNullOrEmpty() && uri.getQueryParameter("state") == beklenenState) {
        clearPending()
    }
    val message = turkishTokenError(googleError)
        ?: "Drive yetkilendirme hatası: ${safeErrorCode(googleError)}"
    publishAuthError(message)
    return RedirectResult.Failure(RedirectFailure.GOOGLE_ERROR, message)
}
// ...
/** Tanımlanmayan OAuth `error` değerinin UI'a yansıtılabilir özeti. */
private fun safeErrorCode(error: String): String =
    if (GUVENLI_HATA_KODU.matches(error)) error else "tanımlanmayan hata"
```

`GUVENLI_HATA_KODU = ^[A-Za-z_]{1,64}$` — OAuth hata kodu alfabesi; **boşluk, nokta,
süreç, satır sonu** girmez → URL/cümle enjeksiyonu imkânsız; tanınmayan kodlar (örn.
`server_error`) yine görünür (destek/hızlandırıcı için).

### ZT-F12-02 — Ham hata gövdesinde jeton maskeleme (Orta)

```kotlin
val ham = when {
    !code.isNullOrEmpty() -> code
    looksHtml -> "HTML yanıt gövdesi"
    // JSON olmayan gövdeler (proxy/CDN hata sayfaları) olası jeton
    // parçaları içerebilir → maskelenmeden UI'a yazılmaz.
    else -> redactSecrets(trimmed.take(200))
}
val ek = if (desc.isNullOrBlank()) "" else " (${redactSecrets(desc.take(200))})"
```

```kotlin
private val JETON_PARCASI = Regex(
    """(?i)(ya29\.[A-Za-z0-9._~\-]+|1//[A-Za-z0-9._~\-]+|(?:access|refresh|id)_token\s*[=:]\s*["']?[^\s"',&]+)"""
)
private fun redactSecrets(metin: String): String = JETON_PARCASI.replace(metin, "[jeton gizlendi]")
```

`HTML gövde` ve `bilinen kod` dalları (mevcut `DriveAuthUrlTest` beklentileri) **aynen
korunur**; yalnız JSON olmayan ham dal maskelenir.

### ZT-F12-03 — `escLatex` tek geçişli `\` kaçışı (Orta)

```kotlin
// Güvensiz (chained replace — `\` hiç kaçmıyordu)
return text.replace("&", "\\&").replace("%", "\\%") /* … */ .replace("^", "\\textasciicircum{}")

// Güvenli (tek geçiş; eklenen kaçış `{`/`}`'leri sonraki kuralla tekrar kaçmaz)
fun escLatex(text: String): String {
    val sb = StringBuilder(text.length + 8)
    for (ch in text) when (ch) {
        '&' -> sb.append("\\&");  '%' -> sb.append("\\%");  '$' -> sb.append("\\$")
        '#' -> sb.append("\\#");  '_' -> sb.append("\\_")
        '{' -> sb.append("\\{");  '}' -> sb.append("\\}")
        '~' -> sb.append("\\textasciitilde{}")
        '^' -> sb.append("\\textasciicircum{}")
        '\\' -> sb.append("\\textbackslash{}")
        else -> sb.append(ch)
    }
    return sb.toString()
}
```

Çıktı **yalnızca `\` içeren profil alanlarında** masaüstünden farklılaşır; tüm diğer
parite karakterleri (`& % $ # _ { } ~ ^`) birebir aynı kalır. Hedef biçim
`LatexManager.escapeLatex` ile aynıdır (`\textbackslash{}`).

### ZT-F12-04 — Profil alan uzunluk sınırları (Düşük)

```kotlin
// UserProfile.kt — tek kaynak
const val MAX_UNVAN = 32; const val MAX_ISIM = 120
const val MAX_ORCID = 32; const val MAX_ENSTITU = 120

// SettingsManager.kt — yazma boğazı (tüm yazıcılar için)
fun profilYaz(profil: UserProfile) {
    userTitle = sinirli(profil.title, MAX_UNVAN)
    userName  = sinirli(profil.name,  MAX_ISIM)
    userOrcid = sinirli(profil.orcid, MAX_ORCID)
    userInstitute = sinirli(profil.institute, MAX_ENSTITU)
}

// ProfileScreen.kt — anında geri bildirim
isim = it.take(MAX_ISIM);  orcid = it.take(MAX_ORCID);  enstitu = it.take(MAX_ENSTITU)
```

**Eklenen regresyon testleri (7 yeni test, toplam 436 → 443):**

| Dosya | Test |
|-------|------|
| `DriveAuthSessionTest.kt:335+` | bilinmeyen `error` UI'a ham yansıtılmaz; **yanlış state bekleyen oturumu silmez**; doğru state temizler |
| `DriveAuthUrlTest.kt:157+` | JSON olmayan gövdede `ya29.*` maskelenir; `access_token=` maskelenir |
| `UserProfileTest.kt:334+` | `escLatex` tersbaktış kaçışı + tek geçiş (ikinci kaçış yok); `profilYaz` 4 alanı da uzunlukla sınırlar |

---

## 4. Kabul Edilen Riskler (bilinçli)

| # | Önem | Risk | Gerekçe |
|---|------|------|---------|
| **KAB-01** | 🟠 **Yüksek** | **Paylaşımda üyelik kapısı kimlik adının kendisine dayanıyor**: `LabMateViewModel.kendiAdim:1085-1091` profil adını (`SettingsManager` → kullanıcı kontrollü) tercih ediyor, e-posta yolunu yalnız profil boşken kullanıyor → **ad-eşleşmesi ile yetki kontrolü** | **Masaüstü paritesi**: `core/backend_web.py:51-62` aynı öncelik sırası. Yan etki sınırlandırılmış: `kopyalanabilirUyelik` mantıkta **yeniden** uygulanıyor + UI aday listesi filtreli (derin savunma); üyelik yalnız **kopya ekleme** kapısı — okuma/yazma zaten cihaz üzerinde. **Karar:** parite korunur; sunucu tarafı fazında e-posta tek doğruluk kaynağı yapılmalı (§6-K-13) |
| **KAB-02** | 🟠 **Yüksek** | **Faz 7 K-01/A-01 devri**: `migrateProjectToNewSystem:430` şifreli kaynağı `saveSingleProject` ile **düz JSON'a** çeviriyor; `isEncryptionEnabled` yalnız kilit ekranını açıyor | At-rest şifreleme mimari kararı (şifre anahtarı paroladan değil Keystore'dan geliyor). 9b ile **migrasyon öncesi byte-yedek** (`MigrationBackup`, app-private `filesDir/projects/versions_<id>/`) eklendi → **veri kaybı** kapandı, **düz JSON** riski duruyor (§6-K-01) |
| **KAB-03** | 🟡 **Orta** | **Profil düz `SharedPreferences` (`labmate_settings`)** — şifreli değil | `SettingsManager.kt:11-12` kod yorumunda **bilinçli parite kararı** yazılı: masaüstünde de `ayarlar.json` düz metin. `allowBackup=false` + `data_extraction_rules` boş → cihaz yedeği kapsamıyor; uygulama özel dizin uygulama/kullanıcı koruması altında. Şifrelemek `user_name` paritesini kırar |
| **KAB-04** | 🟡 **Orta** | **`Models.captureList:460 / mergeList:468`** `i$index` fallback → proje id **içermeyen** `lab_notebook[]` (id'siz) extras `JsonExtras.store` üzerinden **çapraz-proje kayabilir** (bütünlük/doğruluk) | Amaçsal id'li tüm listeler id anahtarıyla tutuluyor (regresyon testleri kapsamış); etki yalnız id'siz `lab_notebook[]` girdileri — veri **açığa çıkmıyor**, yalnız yanlış projeye atanabilir. Düzeltme JSON şema/scope sürümlemesi gerektirir → bu fazın dışında (§6-K-12). *Not: bu madde görev gereği yalnızca raporlandı, kod değiştirilmedi* |
| **KAB-05** | 🟡 **Orta** | **9b parola denemesinde lockout yok** — sayaç yalnız UI state (`LabMateViewModel.kt:145-160`), ekran kapanınca sıfırlanır | Argon2id maliyeti (Faz 7: 16 MB / 3 tur) deneme hızını sınırlar; saldırganın zaten hedef dosyaya **fiziksel erişimi** varsa kilidi uygulamada kırmak yerine dosyanın kendi kopyasında kırmayı tercih eder (offline). Kilit ekranı cihaz-özel, yedekler kapalı |
| **KAB-06** | 🟢 **Düşük** | **`GitHistoryRunner` yan etki ve ölü kod**: `ensureRepo:60` dosyanın dizininde `git init` çalıştırır; Android'de `git` yoksa (`isGitInstalled:71` kapısı) modül **ölü kod**; kötü niyetle yerleştirilmiş `.git/config` → `diff.external` / `fsmonitor` komut çalıştırabilir | Uygulama **kendi** proje dizininde çalışır; `git` bulunmayan cihazda yol hiç açılmaz; `.git` yalnız uygulama verisiyle yazılabildiğinden gerçekçi yüzey dar. Öneri: `GIT_CONFIG_NOSYSTEM` + `--no-optional-locks` + `core.fsmonitor=false` |
| **KAB-07** | 🟢 **Düşük** | **Yol doğrulama ayracsız prefix**: `LabMateRepository.validateSafePath:686` `startsWith(filesDir)` → klasik prefix bypass; ayrıca `deleteProject:584` bu kontrolü **çağırmıyor** | Hedef yol proje id'den `PathUtil.sanitizeName` ile üretiliyor (`File(projectFileDir, "$id.json")`) → bypass uygulanamaz; `filesDir` uygulama-özel, bitişik uygulama adı sabit (`com.labmate.app`). Öneri: `canonicalPath + separator` karşılaştırması (§6-K-14) |
| **KAB-08** | 🟢 **Düşük** | **Hata mesajında yol/host bilgisi**: `DataCorruptionException` mesajları dosya yolunu, `LatexDialogs` `detailNote = e.message` Drive host/URL'ini içerebilir | Yalnız kullanıcıya gösterilen metin (logcat'e basılmıyor); yol zaten kullanıcının kendi cihaz yolu. Öneri: mesajlarda yalnız dosya **adı** |
| **KAB-09** | 🟢 **Düşük** | **`LatexDialogs` diff `scope.launch` ana thread'de** → büyük geçmişte jank/ANR riski | `RevisionDiff` `MAX_LINES/MAX_ROWS` ile sınır altında; ağ verisi `HttpGuard` ile sınırlı (512 KB / 1 MB) → ANR eşiği (5 sn) pratikte aşılmaz. Performans işi güvenlik fazı dışında |
| **KAB-10** | 🟢 **Düşük** | **`postToken`: `response.body?.string()` sınırsız okuma** (`DriveAuthManager.kt:436+`), `HttpGuard` kullanılmıyor | Hedef `oauth2.googleapis.com` (pin'li sabit uç), token yanıtı yüzlerce bayt; tek koruma `OkHttp` timeout'u (15/60 sn) → bellek taşması pratikte kapalı. Öneri: `readBounded(64 KB)` |
| **KAB-11** | 🟢 **Düşük** | **`translateTokenError` bilinmeyen `error` kodunu ham yansıtır** (bilinen 7 kod harici) | Kod yalnız Google'ın **JSON** yanıtından gelir (sunucu kontrollü), yalnız snackbar'da gösterilir. Bilinçli **hızlandırıcı** kararı: bilinmeyen kodlar tamamen gizlenirse destek kör kalır (ZT-F12-02 bu daldaki **jeton** sızıntısını kapattı) |

---

## 5. Faz 7 Devri — Durum Teyidi

`docs/guvenlik-denetimi-faz7.md` (11 kalan açık + 9 kabul edilen risk) bu denetimde
**yeniden taranmadı**; aşağıdaki maddeler Faz 9–11 diff'i veya regresyon kontrolü ile
**teyit edildi**:

| Faz 7 # | Konu | Faz 12a durumu | Kanıt |
|---------|------|----------------|-------|
| **A-01 / K-01** | Şifreleme açıkken düz JSON yazımı + şifreli→plaintext migrasyon | 🔴 **DEVAM (kabul)** | `LabMateRepository.kt:430` (`migrateProjectToNewSystem`); 9b yedek eklendi → **veri kaybı** kapandı, **düz JSON** duruyor (§4-KAB-02) |
| **K-02** | `SecureDriveWrapper.downloadSecureProject` ölü kod | 🟠 **DEVAM (kabul)** | `SecureDriveWrapper.kt:17` — hâlâ **çağıran yok**; ham `.enc` bayt indirme yolu (`:42-46`) `return false` ile kapatıldı |
| **K-07** | `PBKDF2_ITERATIONS` sabiti kullanılmıyor | ✅ **KAPANDI** | `EncryptionManager.kt:100-103` `deriveKeyFromOTP` → `:40,52` çağrıları |
| **K-05 / K-06** | `WRITE_EXTERNAL_STORAGE`, `USE_FULL_SCREEN_INTENT`, `SCHEDULE_EXACT_ALARM` | 🔴 **DEVAM** | `AndroidManifest.xml:14,16,17` — Faz 9–11 diff'inde izin değişikliği **yok** |
| **K-04** | `FLAG_SECURE` hiçbir pencerede yok | 🔴 **DEVAM** | `grep FLAG_SECURE` → 0 |
| **K-11** | `file_paths.xml` external-path açık | 🔴 **DEVAM** | `file_paths.xml:3-4` (`my_images`, `my_cache_images`) |
| **K-10** | `apply()` lint (`ApplySharedPref`) | 🔴 **DEVAM** | lint raporunda `DriveAuthManager.kt` üzerinde tek uyaran (bilgi düzeyi) |
| **A-08** | POI `TrustAllX509TrustManager` | ✅ **Kabul korunur** | Uygulama kodu taraması `TrustAllX509TrustManager` → **0** (yalnız POI kavanozu) |
| **K-03 / K-08 / K-09** | Sesli asistan ekran güvenliği, Drive sorgu kaçışı, KaTeX `trust` | ⚪ **Kapsam dışı** | Faz 9–11'de değiştirilmedi; `assets/katex/preview.html:250` `katex.render(...)` için `trust` vermiyor → **KaTeX varsayılanı `false`** (güvenli). K-03/K-08 bu denetimde yeniden doğrulanmadı |

---

## 6. Kalan Açık Bulgular (sahip bekliyor)

| # | Önem | Konum | Açıklama | Öneri |
|---|------|-------|----------|-------|
| **K-01** | 🟠 **Yüksek** | `LabMateRepository.kt:430` | Şifreleme “açık” iken şifreli proje düz JSON'a migrasyon ediliyor (Faz 7'den devir) | `encryptWithPassword(sessionPassword)` ile yaz; plaintext okuma yalnız “import” modu |
| **K-02** | 🟡 **Orta** | `SecureDriveWrapper.kt:17` | Ölü kod — ileride kimlik doğrulamasız bağlanırsa uzaktan indirme yüzeyi | Kaldır veya `DriveManager` üzerinden zorunlu auth ile geri getir |
| **K-04** | 🟡 **Orta** | genel | `FLAG_SECURE` hiçbir pencerede yok (tablet paylaşım senaryosu) | Kilit + editör ekranlarında `FLAG_SECURE` |
| **K-05** | 🟢 **Düşük** | `AndroidManifest.xml:14` | `WRITE_EXTERNAL_STORAGE` artık kullanılmıyor | Kaldırma değerlendirmesi (yalnız izin değişikliği olduğu için raporlandı) |
| **K-06** | 🟢 **Düşük** | `AndroidManifest.xml:16-17` | `SCHEDULE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT` kodda kullanılmıyor | Kullanılmayan izinleri kaldır |
| **K-11** | 🟢 **Düşük** | `file_paths.xml:3-4` | `external-path` / `external-cache-path` açık | Yalnız paylaşım alt dizinlerine indirin |
| **K-12** | 🟡 **Orta** | `Models.kt:460-468` | `i$index` fallback → `lab_notebook[]` extras çapraz-proje kayması (§4-KAB-04) | Scope anahtarına proje id ekle — JSON şema sürümlemesiyle |
| **K-13** | 🟢 **Düşük** | `LabMateViewModel.kt:1085-1091` | Üyelik kapısında profil adı tercihi (masaüstü paritesi) → e-posta kaynağı devre dışı | Parite kararı: sunucu tarafı kimliği tek doğruluk kaynağı yapın |
| **K-14** | 🟢 **Düşük** | `LabMateRepository.kt:686,584` | `validateSafePath` ayracsız prefix + `deleteProject` kontrolü çağırmıyor | `canonicalPath` + separator karşılaştırması; `deleteProject` yolu da doğrulasın |

---

## 7. Tablet Elle Penetrasyon Test Listesi (Faz 12a doğrulaması)

| # | Test | Adım | Beklenen |
|---|------|------|----------|
| **P-01** | **Sahte OAuth mesajı** | Tarayıcıdan `<a href="labmate://oauth?error=Siteye%20giris%20yapin%20https://evil.example">` tıkla | Snackbar **“tanımlanmayan hata”** gösterir; `evil.example` **geçmez** |
| **P-02** | **Süregelen yetkilendirmeyi iptal** | Drive “Bağla” → Google izin ekranındayken **aynı anda** `labmate://oauth?error=access_denied&state=yanlis` gönder | Oturum **iptal edilmez** (bekleyen state/verifier korunur); kullanıcı dönünce akış **devam eder** |
| **P-03** | **Bekleyen akış yokken hata** | Drive bağlamadan yalnız `labmate://oauth?error=access_denied` | Türkçe “Erişim reddedildi” mesajı, uygulama sağlam |
| **P-04** | **Hata gövdesinde jeton maskeleme** | Token ucu isteğini aracı (mitmproxy/Charles) ile `HTTP 500` + gövde `... access_token=ya29.a0Af...` döndürecek şekilde boz | Snackbar'da **`[jeton gizlendi]`**, ham jeton **yok**; `HTTP 500` görünür |
| **P-05** | **LaTeX komut enjeksiyonu** | Profil → Araştırmacı Adı: `A\input{/etc/passwd}` (veya `\write18{id}`), kaydet, `.tex` dışa aktar ve derle | Yazar satırında **`\textbackslash{}input\{...\}`**; derleyici dosyayı **okumaz** |
| **P-06** | **Parite regresyonu** | Profil: `Dr. Ayşe & Fatih_%_#1` + `Üni. #1 & Lab_%` → dışa aktar | Çıktı **birebir**: `Dr. Ayşe \& Fatih\_\%\_\#1\\ Üni. \#1 \& Lab\_\%` |
| **P-07** | **Uzunluk sınırı** | İsim/enstitü alanına 5.000 karakter yapıştır | Alan **120** karakterde durur; kaydet → SharedPreferences/audit **şişmez** |
| **P-08** | **Yedek kapsamı** | `filesDir/projects/versions_*` içindeki yedeği ve Android yedeğini (`adb backup`/Google) incele | Yedekte proje/`versions_*` **yok**; `backup_rules.xml` boş |
| **P-09** | **Paylaşım yetkisi** | Üye olmadığın bir hedef projeye prosedür kopyalamayı dene | Hedef aday listede **yok**; `kopyalamaCalistir` `atlanan` ile döner; `PROSEDUR_KOPYALANDI` audit kaydı **yazılmaz** |
| **P-10** | **Log/ekran sızıntısı** | Drive bağla/ayrıl, şifreli dosya parolasını **yanlış** gir, profil kaydet → `adb logcat -d \| grep -i "labmate\|ya29\|parola"` | Token/parola/profil değeri **yok** |

---

## 8. Doğrulama Sonuçları

```bash
cd Mobil_Uygulamalar/labmateandroid
./gradlew compileDebugKotlin            # ✅ BUILD SUCCESSFUL (tek uyarı: mevcut menuAnchor deprec.)
./gradlew testDebugUnitTest             # ✅ BUILD SUCCESSFUL
./gradlew assembleDebug                 # ✅ BUILD SUCCESSFUL
./gradlew lintDebug                     # ✅ BUILD SUCCESSFUL
```

| Metrik | Baz (Faz 9–11 öncesi) | Faz 12a (sonrası) | Hedef |
|--------|----------------------|-------------------|-------|
| Birim test | 436 / 0 hata | **443 / 0 hata** (`failures=0 errors=0 skipped=0`) | ≥436, 0 hata ✅ |
| Lint Fatal | 0 | **0** | 0 ✅ |
| Lint Error | 0 | **0** | 0 ✅ |
| Lint Warning | 275 | 275 (değişiklik dosyalarında **yeni uyaran yok**; tek uyarı mevcut `ApplySharedPref`) | yeni uyarı yok ✅ |
| Lint Information | 20 | 20 | bilgi |
| Yeni regresyon testi | — | +7 (`DriveAuthSessionTest` +3, `DriveAuthUrlTest` +2, `UserProfileTest` +2) | — |

Test sayacı XML'den hesaplandı:

```python
# app/build/test-results/testDebugUnitTest/*.xml → tests=443 failures=0 errors=0 skipped=0
```

**Faz 12a'da düzenlenen dosyalar:**

```
java/.../logic/DriveAuthManager.kt           # ZT-F12-01 (state gate + safeErrorCode)
                                              #           ZT-F12-02 (redactSecrets)
java/.../logic/UserProfile.kt                # ZT-F12-03 (tek geçişli escLatex)
                                              #           ZT-F12-04 (MAX_* sabitleri)
java/.../logic/preferences/SettingsManager.kt# ZT-F12-04 (profilYaz boğazında clamp)
java/.../ui/screens/ProfileScreen.kt         # ZT-F12-04 (alan başı take(...))
java/.../test/.../DriveAuthSessionTest.kt    # +3 test
java/.../test/.../DriveAuthUrlTest.kt        # +2 test
java/.../test/.../UserProfileTest.kt         # +2 test
docs/guvenlik-denetimi-faz12.md              # YENİ (bu rapor)
```

**Dokunulmayanlar (bilerek):** `network_security_config.xml`, `AndroidManifest.xml`,
`backup_rules.xml`, `data_extraction_rules.xml` (yalnız güvenlik düzeltmesi için
değiştirilebilir; bu fazda gerek kalmadı), `docs/guvenlik-denetimi-faz7.md`
(salt okunur atıf kaynağı), `0.8.2/`, `latex/` (kaynak).

> **Not:** Depoda Faz 9–11'e ait henüz commit'lenmemiş değişiklikler bulunuyor;
> bu rapor yalnız güvenlik denetimini kapsar. **Commit alınmadı** (kullanıcı
> talebi olmadıkça).

