# LabMate Android — Zero-Trust Güvenlik Denetimi (Faz 7)

| | |
|---|---|
| **Tarih** | 03.10.2026 |
| **Kapsam** | Uygulama katmanı (A–H): Drive OAuth2, dosya/yol, WebView/XSS, ağ, log, kripto, dış veri→injection, UI/oturum |
| **Kod tabanı** | `Mobil_Uygulamalar/labmateandroid` (app0.9 çizgisi) |
| **Yöntem** | Statik inceleme + kanıt (dosya:satır), canlı sertifika doğrulaması (`openssl`/`crt.sh`), düzeltme + regresyon testi |
| **Sonuç** | **1 kritik + 3 yüksek bulgu düzeltildi**, 3 orta/düşük bulgu düzeltildi, 2 düşük bulgu düzeltildi, 1 bilgi bulgusu kabul edildi; **kalan 11 açık** raporlandı |
| **Doğrulama** | `342 test / 0 hata`, `lint: 0 Fatal, 0 Error, 268 Warning`, APK `164.720.059 B` |

---

## 1. Yönetici Özeti

Faz 7 denetiminde uygulamanın **güvenlik kontrol katmanı** (transport doğrulaması, kilit ekranı,
dosya sistemi sınırı, WebView sanitizasyonu) ve **kaynak yönetimi** (uzak gövde okuma) mercek
altına alındı. Dört bulgu doğrudan kullanıcı verisine veya uygulamanın çalışabilirliğine etki
ediyordu:

1. **Sertifika pin'leri tamamen geçersizdi (Kritik).** `network_security_config.xml` içindeki
   4 pin değerinden 3'ü gerçek hiçbir Google sertifikasıyla eşleşmiyor, 4.'sü ise **43
   karakter olduğu için base64 olarak çözülemiyor** (SHA-256 SPKI 44 karakter olmalı). Android
   bu durumda `Invalid pin digest` üretir; yani Drive/OAuth uçlarına (*googleapis.com*,
   *accounts.google.com*) yapılan tüm TLS bağlantıları cihazda **hatalıydı veya güvenlik
   kontrolü kör** idi. Pin'ler gerçek sertifikalardan yeniden hesaplanarak 5 pinli (kök + güncel
   ara CA) bir kümeye dönüştürüldü.
2. **Master parola kilidi süs olarak çalışıyordu (Yüksek).** `submitMasterPassword()` hiçbir
   doğrulama yapmuyor, **herhangi bir metni** kabul ediyordu; parola hiçbir yerde saklanmadığı
   için kilit ekranı tamamen dekorasyondu. Argon2id tabanlı kayıt/doğrulama, kod-içi sabitlerin
   (`biometric_unlocked`, `default_unencrypted_password`) parola olarak reddedilmesi, veri
   kanıtı (şifreli proje dosyası) ve brute-force bekleme süresi eklendi.
3. **Depolanmış XSS (Yüksek).** Zengin metin editörü belge HTML'ini doğrudan
   `innerHTML` ile enjekte ediyordu; paylaşılan/içe aktarılan bir belge (`<img onerror=…>`,
   `<svg onload=…>`) WebView içinde script çalıştırabilirdi. Ayrıca editör **CDN'den**
   (quilljs.com) JS/CSS indiriyordu — hem çevrimdışı kırılganlık hem de tedarik zinciri riski.
   Quill assets'e alındı (`quill.min.js` 215.348 B, `quill.snow.css` 24.743 B), HTML
   sanitizasyonu ve navigasyon filtresi eklendi.
4. **Dizin geçişi (Yüksek).** SAF üzerinden gelen `fileName` doğrudan
   `File(projectFileDir, fileName)` ile birleştiriliyordu; kötü niyetli bir içerik sağlayıcısı
   `../../../` ile uygulama özel dizini dışına yazabilir veya mevcut dosyanın üzerine
   yazabilirdi.

Ayrıca Drive indirmelerindeki **sınırsız gövde okumaları** (OOM/disk dolması), proje JSON'undaki
`path` alanından **dizin dışı silme**, Drive çıkışında **token iptali olmaması**, FileProvider'ın
geniş `cache` kökü ve **ses transkriptinin release loglara yazılması** düzeltildi.

**Ağır bulgu olmadı:** şifreleme anahtarları EnkryptedSharedPreferences/Keystore'da, OAuth2
PKCE S256 + state doğru, shell/parsleyıcılar parametreli ve sınırlı, loglarda token/anahtar
sızıntısı yok, `allowBackup=false` ve `cleartextTrafficPermitted=false` doğru.

---

## 2. Bulgu Tablosu

| ID | Önem | Konum | Sorun | İstismar | Durum | Açıklama |
|----|------|-------|-------|----------|-------|----------|
| **ZT-F7-01** | 🔴 **Kritik** | `res/xml/network_security_config.xml:18-24` | Pin seti sahte/geçersiz | Uzaktan: pin'ler gerçek sertifikayla eşleşmediği için ya tüm Google bağlantıları çöker ya da pinning denetimi kör kalır | **Düzeltildi** | 3 pin hiçbir gerçek sertifikayla eşleşmiyor; pin #4 (43 karakter) base64 çözülemiyor → Android `Invalid pin digest`. Drive/OAuth erişim kesintisi + yanıltıcı güvenlik kontrolü (CWE-295) |
| **ZT-F7-02** | 🟠 **Yüksek** | `ui/viewmodel/LabMateViewModel.kt:149-152` (eski) | Master parola kilidi bypass | Yerel: kilit ekranına **herhangi bir metin** yazılıp “Kilidi Aç” → uygulama açılır (CWE-287) | **Düzeltildi** | Parola hiçbir yerde saklanmadığı için doğrulama yoktu. Argon2id (16 MB, 3 tur, 16 B salt) özeti EncryptedSharedPreferences'te; sabit-zamanlı karşılaştırma |
| **ZT-F7-03** | 🟠 **Yüksek** | `data/LabMateRepository.kt:630-640` (eski) | Dizin geçişi (path traversal) | Yakın/uzak: SA provider `fileName="../../x"` → `filesDir` dışına yazma / dosya ezme (CWE-22) | **Düzeltildi** | `PathUtil.sanitizeName` + canonical containment; sınır dışına yazımda `null` (fail-closed) |
| **ZT-F7-04** | 🟠 **Yüksek** | `assets/editor/rich_editor.html:78` (eski), `ui/components/RichTextEditor.kt:42` | Depolanmış XSS + CDN bağımlılığı | Uzak/içerik: paylaşılan belge `<img src=x onerror=…>` → WebView'da script; script veriyi ağa taşıyabilir (CWE-79, CWE-830) | **Düzeltildi** | `sanitizeHtml` (etiket/on*/URL), `insertHtml` da sanitelenir, navigasyon filtresi, `blockNetworkLoads`, Quill yerel assets'e alındı |
| **ZT-F7-05** | 🟡 **Orta** | `logic/DriveManager.kt:73,86,194,242,279` (eski) | Sınırsız uzak gövde okuma | Uzak: devasa/akış sürülerek OOM çöküşü veya disk doldurma (CWE-400/770) | **Düzeltildi** | API JSON 4 MB, bellekte indirme 16 MB, dosya indirme 128 MB; limit aşımında `null/false` + `.part` temizliği |
| **ZT-F7-06** | 🟡 **Orta** | `ui/viewmodel/LabMateViewModel.kt:298,1058` (eski) | Veri kontrolü dışında dosya silme | Yakın: JSON'daki `path` alanına silme hedefi (CWE-22/CWE-73) | **Düzeltildi** | `silinebilirDosya()` yalnız `filesDir` kanonik kapsamını silmeye izin verir |
| **ZT-F7-07** | 🟢 **Düşük** | `logic/DriveAuthManager.kt:179` (eski) | Çıkışta token iptali yok | Yakın: cihaz kaybında refresh token geçerli kalır (CWE-613) | **Düzeltildi** | `signOutAndRevoke()` → `oauth2.googleapis.com/revoke` (asenkron, en iyi çaba), sonra yerel temizlik |
| **ZT-F7-08** | 🟢 **Düşük** | `res/xml/file_paths.xml:6` (eski) | FileProvider kökü `cache-path path="."` | Yakın: paylaşım yolu üzerinden önbellekteki tüm dosyalara URI erişimi (CWE-552) | **Düzeltildi** | `path="share"` (üretilen tek paylaşım dizini) |
| **ZT-F7-09** | 🟢 **Düşük** | `logic/VoiceAssistantService.kt:300,415,446,466,469` | Ses transkripti loglara yazıldı | Yakın: `adb logcat` ile komut/transkript (CWE-532, PII) | **Düzeltildi** | 5 log çağrısı `BuildConfig.DEBUG` altına alındı |
| **ZT-F7-10** | 🟢 **Düşük** | `AndroidManifest.xml:6` (eski) → `:8-9` | CAMERA izni → zorunlu donanım (lint Error) | Uzaktan değil: ChromeOS/kamera yok cihazlarda Play dışı dağıtım engeli | **Düzeltildi** | `uses-feature … required="false"` (kamera + otofokus) |
| **ZT-F7-11** | ℹ️ **Bilgi** | `poi-ooxml-5.2.5.jar` → `TimeStampSimpleHttpClient$UnsafeTrustManager` | Uygulama kodunda TrustAll X509 | Uygulanamaz | **Kabul edildi** | POI içinde RFC3161 timestamp istemcisi; uygulama yalnız yerel docx/xlsx oku/yaz yaptığından bu kod yoluna **ulaşılamaz** (CVE yüzeyi yok) |

> **Önem kararları:** KRİTİK/YÜKSEK → düzeltildi. ORTA/DÜŞÜK → düzeltildi (hepsi düşük maliyetli).
> Kontrol edilip **kabul edilen** riskler §4’te, **kalan** açık bulgular §5’tedir.

---

## 3. Düzeltme Dökümü

### ZT-F7-01 — Gerçek pin’lerle yeniden yazım (Kritik)

**Kanıt (eski):**
```xml
<pin digest="SHA-256">iie7gV1gniLY75Wyd17nd6ydMdfm2zVW9NM1tFhkhhs=</pin>  <!-- hiçbir sertifikayla eşleşmez -->
<pin digest="SHA-256">YLh1dUR9y6KgBlgSwShgMHvXG8v8b1I/O9I7W6S488=</pin>  <!-- 43 karakter, base64 decode FAIL -->
```

**Doğrulama (canlı):** `openssl s_client -connect www.googleapis.com:443 -servername www.googleapis.com`
zinciri `GTS WE2 → GTS Root R4 (GlobalSign Root CA çapraz imzalı)`. Kök/ara CA sertifikaları
`https://i.pki.goog/{r1,r4,we1,we2,gsr1}.crt` ve crt.sh’dan indirilip
`openssl x509 -pubkey | openssl pkey -pubin -outform DER | openssl dgst -sha256 -binary | base64`
ile SPKI pin’leri hesaplandı.

**Yeni (repo: `network_security_config.xml:26-34`):**

| Pin | Kaynak | SPKI SHA-256 |
|-----|--------|--------------|
| GTS Root R1 | `i.pki.goog/r1.crt` | `hxqRlPTu1bMS/0DITB1SSu0vd4u/8l8TjPgfaAp63Gc=` |
| GTS Root R4 | canlı zincir | `mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=` |
| GlobalSign Root CA | `i.pki.goog/gsr1.crt` (yedek) | `K87oWBWM9UZfyddvDfoxL+8lpNyoUB2ptGtn0fv6G2Q=` |
| GTS WE2 (ara CA) | canlı zincir | `vh78KSg1Ry4NaqGDV10w/cTb9VH3BQUZoCWNa93W/EY=` |
| GTS WE1 (ara CA) | `i.pki.goog/we1.crt` | `kIdp6NNEd8wsugYyyIYFsi1ylMCED3hZbSR8ZFsa/A4=` |

> `pin-set` içindeki pin’lerden **herhangi biri** yeterlidir; bu yüzden hem kök hem güncel ara CA
> tutulur (Google zinciri kökü göndermeyebilir). `expiration="2028-12-31"` korunmuştur.

### ZT-F7-02 — Kilit ekranı artık gerçekten doğrular (Yüksek)

**Kanıt (eski, `LabMateViewModel.kt:149-152`):**
```kotlin
fun submitMasterPassword(password: String) {
    com.labmate.app.logic.MasterKeyManager.sessionPassword = password
    _isPasswordRequired.value = false      // ← doğrulama YOK
    retryInitialization()
}
```

**Yeni mimari (3 katman):**

```kotlin
// MasterKeyManager.kt:129-176 — saf çekirdek + kalıcı kayıt
fun passwordDigest(password: String, salt: ByteArray): ByteArray = deriveKey(password, salt) // Argon2id, 32 B
fun matchesPassword(password: String, salt: ByteArray, expectedDigest: ByteArray): Boolean =
    java.security.MessageDigest.isEqual(passwordDigest(password, salt), expectedDigest)      // sabit-zamanlı
fun verifyPassword(context: Context, password: String): Boolean?   // null = kayıt yok
fun enrollPassword(context: Context, password: String): Boolean    // 16 B rastgele salt + Argon2id özeti

// LabMateViewModel.kt:170-257 — orkestrasyon
fun submitMasterPassword(password: String): Boolean {
    if (elapsedRealtime < unlockCooldownUntilMs) { /* 30 sn bekleme */ return false }
    val unlocked = when {
        password.isEmpty() ||
          password == MasterKeyManager.DEVICE_CREDENTIAL_SENTINEL ||   // "biometric_unlocked"
          password == MasterKeyManager.UNENCRYPTED_SENTINEL -> false   // "default_unencrypted_password"
        else -> unlockWith(app, password)
    }
    ...
}
```

`unlockWith()` karar ağacı (regresyon ve kilitlenme riskine karşı):

| Kayıt | Şifreli proje dosyası | Sonuç |
|-------|----------------------|-------|
| eşleşiyor | — | ✅ aç |
| eşleşmiyor | var, parola çözer | ✅ aç + kayıt bu parolaya hizalanır (self-heal) |
| eşleşmiyor | var, çözemez | ❌ reddet (**yeni kayıt açılamaz → bypass yok**) |
| eşleşmiyor | yok | ❌ reddet (kayıt otoritesi) |
| yok (ilk kurulum) | var, parola çözer | ✅ aç + kaydet (yanlış parolanın kaydedilip kullanıcıyı kilitlemesi engellenir) |
| yok | yok | ✅ aç + kaydet (masaüstü `master_password_hash` kurulum akışıyla parite) |

Ek kontroller:

* **Biyometrik yol ayrı**: `unlockWithDeviceCredential()` (`LabMateViewModel.kt:208`) parola
  kaydı **oluşturmaz** — aksi halde koddaki `"biometric_unlocked"` sabiti parolayla da çalışan
  evrensel anahtar olurdu. `MainActivity.kt:111` bu metoda taşındı.
* **Brute-force**: 5 ardışık hata → 30 sn bekleme
  (`MAX_FAILED_UNLOCK_ATTEMPTS` / `UNLOCK_COOLDOWN_MS`, `LabMateViewModel.kt:752-755`),
  hata metni UI’da (`MainActivity.kt:152-158`).
* **Veri kanıtı**: `LabMateRepository.passwordProtectedProjectFiles()` (`:540`) yalnız
  Base64 benzeri, JSON olmayan, ≤16 MB aday dosyaları (en fazla 3) döndürür; decrypt kanıtı
  `EncryptionManager.decryptWithPassword` ile verilir.
* **Yeni test**: `MasterPasswordVerifierTest` (6 test) — saf çekirdeğin salt’a duyarlılığı,
  yanlış parola reddi, sabit-zamanlı eşleşme, sentinellerin parola sayılmaması.

### ZT-F7-03 — `saveFileFromUri` yol kontrolü (Yüksek)

```kotlin
// LabMateRepository.kt:627-640
val safeName = com.labmate.app.logic.PathUtil.sanitizeName(fileName)   // "../" → "_"
var targetFile = File(projectFileDir, safeName)
val canonicalDir = projectFileDir.canonicalPath + File.separator
if (!targetFile.canonicalPath.startsWith(canonicalDir)) return null     // fail-closed
```

### ZT-F7-04 — WebView XSS + tedarik zinciri (Yüksek)

```javascript
// rich_editor.html:80-109
function sanitizeHtml(html) { /* <script|iframe|object|embed|link|meta|base|form…> kaldır;
                                 on* olay yöneticileri kaldır;
                                 javascript:/vbscript/data:text/html/file/intent/blob: URL kaldır */ }
function setHtml(html) { quill.root.innerHTML = sanitizeHtml(html); }
// :143 — insertHtml yolu da aynı sanitizasyondan geçer (Quill'in kendi temizleyicisine güvenilmez)
```

```kotlin
// RichTextEditor.kt:49,59-88
settings.blockNetworkLoads = true                    // enjekte içerik belgeyi ağa taşıyamaz
override fun shouldOverrideUrlLoading(...): Boolean  // http(s) → dış tarayıcı; javascript:/data:/intent: → RET
```

* Quill **yerel**’e alındı: `assets/editor/quill.min.js` (`sha256 de86018869b5e845…`),
  `assets/editor/quill.snow.css` (`sha256 892e299431955e9a…`); `cdn.quilljs.com` bağımlılığı
  `rich_editor.html:5,67` üzerinden kaldırıldı (çevrimdışı çalışır, CDN eradikasyonu mümkün).

### ZT-F7-05 — Drive indirme limitleri (Orta)

`DriveManager.kt:273-356` — `boundedString` / `boundedBytes` / `copyBounded`;
`MAX_API_JSON_BYTES = 4 MB`, `MAX_MEMORY_DOWNLOAD_BYTES = 16 MB`, `MAX_FILE_DOWNLOAD_BYTES = 128 MB`.
`contentLength()` erken reddi + akışta sayım; dosyalar önce `.part` dosyasına yazılır, limit
aşılırsa hedef dosyaya **hiç dokunulmadan** silinir (bütünlük korunur).

### ZT-F7-06 — Silme kapsamı (Orta)

```kotlin
// LabMateViewModel.kt:231-240
private fun silinebilirDosya(path: String): java.io.File? {
    val kok = getApplication<Application>().filesDir.canonicalPath + File.separator
    return if (dosya.canonicalPath.startsWith(kok)) dosya else null   // kapsam dışı → silme yok
}
```
İki çağrı noktası (`:416`, `:1183`) bu fonksiyon üzerinden geçer.

### ZT-F7-07 / 08 / 09 / 10 — Düşük bulgular

* `DriveAuthManager.signOutAndRevoke()` (`:199`) refresh token’ı
  `POST https://oauth2.googleapis.com/revoke` ile iptal eder (asenkron `enqueue`, en iyi çaba),
  ardından `signOut()` yerel kayıtları temizler. Üretim çağıracısı
  `LabMateViewModel.signOutDrive()`; birim testleri ağ isteği yapmaması için yalnız
  `signOut()` çağırır.
* `file_paths.xml:7` → `<cache-path name="app_cache" path="share" />`
  (üretimde paylaşılan tek dizin `EditorScreen.kt:211` → `cacheDir/share`).
* `VoiceAssistantService.kt:300,415,446,466,469` → `if (BuildConfig.DEBUG) Log.d(...)`.
* `AndroidManifest.xml:8-9` → `<uses-feature android:name="android.hardware.camera" … required="false"/>`
  (+ otofokus); izin tanımı değişmedi.

---

## 4. Kabul Edilen Riskler (bilinçli)

| # | Risk | Gerekçe |
|---|------|---------|
| A-01 | **Proje verisi diskte düz JSON** (`saveSingleProject`, `LabMateRepository.kt:377-395`; ayrıca `migrateProjectToNewSystem` şifreli dosyayı plaintext’e “migrasyon” ediyor) | Şifreleme anahtarı paroladan değil Keystore’dan geliyor ve şifreleme-tek-katman olarak tasarlanmış; at-rest şifrelemeyi geri getirmek veri göçü + geri dönüş riski taşır → **Faz 8**’e ertelendi (bkz. §5-K-01) |
| A-02 | `AuditLogger` **çift yazım**: şifreli `.log.enc` + **düz metin** `.log.txt` (`AuditLogger.kt:231`) | 21 CFR Part 11 için “kayıt asla kaybolmasın” gereksinimi; kasıtlı dayanıklılık kararı. Öneri: salt-şifreli mod anahtarı |
| A-03 | `ProjectFileLoader.kt:64` sabit legacy anahtar `audit_key_fixed_32_bytes_long_!!` (Stage B) | Eski sürümlerle geriye dönük uyumluluk; bu anahtarla şifreleme güvenlik sağlamaz, yalnızca “gizlilik perdesi”. Yeni veri bu yola düşmez |
| A-04 | Pin `expiration="2028-12-31"` ve Google kök döngüsü | Pin yenileme yıllık tekrar doğrulama gerektirir; süresi dolan pin-set Android tarafından devre dışı bırakılır (fail-open’a geçiş) |
| A-05 | Brute-force sayacı RAM’de (reboot sıfırlar) | Yerel saldırgan zaten cihaz sahibi; 5/30 sn politikası UI için yeterli |
| A-06 | Kilit ekranı doğrulaması **ana iş parçacığında** (Argon2id ≈ 100–400 ms) | Tek seferlik, ANR eşiği (5 sn) çok uzak; asenkronlaştırmak UI durum makinesini büyütürdü |
| A-07 | `RichTextEditor` `allowFileAccess` varsayılanı (API 29− : `true`) | Alt kaynak erişimi `allowFileAccessFromFileURLs=false` ile zaten kapalı; `false` yapmak `file:///android_asset` yüklemesini cihaz/WebView sürümüne göre kırabilir → regresyon riski nedeniyle dokunulmadı |
| A-08 | `TrustAllX509TrustManager` (POI kavanozu) — ZT-F7-11 | Kod yolu uygulamadan erişilemez (yerel ofis dosyaları, ağ istemcisi değil) |
| A-09 | `WRITE_EXTERNAL_STORAGE` (ScopedStorage lint) ve `USE_FULL_SCREEN_INTENT` izinleri | İzin **ekleme/çıkarma** bu fazın dışında (manifest yalnız güvenlik düzeltmesi için değiştirildi) → §5-K-05/K-06 |

---

## 5. Kalan Açık Bulgular (düzeltmedi, sahip bekliyor)

| # | Önem | Konum | Açıklama | Öneri |
|---|------|-------|----------|-------|
| **K-01** | 🟠 Yüksek | `LabMateRepository.kt:377-395`, `ProjectFileLoader.kt:60-88` | “Şifreleme açık” iken proje verisi **düz JSON** olarak diske yazılıyor; yükleyici plaintext’i kabul ediyor ve şifreli dosyayı plaintext’e çeviriyor. `isEncryptionEnabled` anahtarı yalnızca kilit ekranını açıyor | `encryptWithPassword(sessionPassword)` ile yaz + göç anahtarı; plaintext okuma yalnız “import” modunda |
| **K-02** | 🟡 Orta | `SecureDriveWrapper.kt:17` `downloadSecureProject` | **Ölü kod** — hiçbir çağrı yok; ileride kimlik doğrulamasız bağlanırsa uzaktan dosya indirme yüzeyi açar | Kaldır veya `DriveManager.call` üzerinden zorunlu auth ile geri getir |
| **K-03** | 🟡 Orta | `logic/VoiceAssistantService.kt` (`RECORD_AUDIO`, Vosk/SpeechRecognizer) | Ses komutları cihazda işlense de transkript **UI state** (`VoiceAssistantManager`) üzerinden taşıyor; ekran kilidi açıkken bildirim/ekran güvenliği yok | Kilitli ekranda transkript/görsel gösterimini maskeleyin |
| **K-04** | 🟡 Orta | genel | **`FLAG_SECURE` hiçbir pencerede yok** → ekran kaydı/görüntü ile laboratuvar verisi yakalanabilir (tablet paylaşım senaryosu) | Kilit + editör ekranlarında `FLAG_SECURE` |
| **K-05** | 🟢 Düşük | `AndroidManifest.xml:14` (`WRITE_EXTERNAL_STORAGE`) | `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="32"` zaten tanımlı; ScopedStorage lint) | Artık Android’de kullanılmıyor → tamamen kaldırma değerlendirmesi |
| **K-06** | 🟢 Düşük | `AndroidManifest.xml` | `USE_FULL_SCREEN_INTENT`, `SCHEDULE_EXACT_ALARM` geniş; full-screen intent kodda kullanılmıyor | Kullanılmayan izni kaldırın (yalnız izin değişikliği olduğu için bu fazda raporlandı) |
| **K-07** | 🟢 Düşük | `EncryptionManager.kt:13` `PBKDF2_ITERATIONS` | Sabit kullanılmıyor/üretilmiş (Argon2id tercih ediliyor) | Ölü sabiti temizleyin |
| **K-08** | 🟢 Düşük | `DriveManager` (query) | Drive sorgu kaçış `'`/`\` ile yapılıyor; `orderBy` sabit. Fonksiyonel değil | `files.list` için tam kaçış yardımcı fonksiyonu |
| **K-09** | 🟢 Düşük | `LatexKaTeXPreview.kt:178` | `blockNavigation` http(s) bağlantılarını **dış tarayıcıya** açar (doğru), ancak `<a href>` sanitizasyonu yalnız `esc()` (HTML metni) — attribute injection kaynağını sınırlar | KaTeX çıktısında `trust:false` (varsayılan) korunmalı |
| **K-10** | 🟢 Düşük | `apply()` lint (DriveAuthManager:324, MasterKeyManager:105, SecureSettingsStore) | `commit()` senkron yazım — bilinçli (doğrulama öncesi kalıcılık) | Lint `ApplySharedPref` bilgi düzeyinde kalabilir |
| **K-11** | 🟢 Düşük | `file_paths.xml:3-4` | `external-path`/`external-cache-path` hâlâ resim paylaşımı için açık | Yalnız paylaşılan alt dizinlere indirin |

---

## 6. Tablet Penetrasyon Test Listesi (Faz 7 doğrulaması için)

| # | Test | Adım | Beklenen |
|---|------|------|----------|
| P-01 | **Kilit bypass** | Kilit ekranına sırasıyla `biometric_unlocked`, `default_unencrypted_password`, boş, `a` yaz | ❌ hepsi reddedildi, hata metni görünür |
| P-02 | **Brute-force** | 5 yanlış parola | 6. denemede “Kısa bir süre bekleyin”, 30 sn sonra tekrar |
| P-03 | **Bootstrap + kilitleme** | Temiz kurulumda `Parola1` ile aç, çıkış-yeniden gir; `Parola2` dene | 2. açılışta yalnız `Parola1` çalışır |
| P-04 | **Veri kanıtı** | Bir `.json` proje dosyasını `encryptWithPassword` çıktısıyla hazırla, yanlış parola dene | ❌ reddedilir, dosya **değişmez** (hash yeni parolaya çekilmez) |
| P-05 | **Biyometrik bypass parolası** | Biyometrikle aç → çıkış → kilit ekranına `biometric_unlocked` | ❌ reddedilir; biyometrik yeniden açılır |
| P-06 | **Dizin geçişi** | Kötü niyetli SAF provider `fileName="../../../../shared_prefs/x.xml"` döndürsün | Yazılmaz, `null` döner, hedef dizin sağlam |
| P-07 | **Pin’ler** | `openssl s_client -connect www.googleapis.com:443` + hosts’u sahte CA’ya yönlendirecek MITM | Gerçek zincirde bağlantı açılır; sahte zincirde **ret** (`trust anchor for certification path not found` / pin uyuşmazlığı) |
| P-08 | **Stored XSS** | Belgeye `<img src=x onerror=alert(1)>`, `<svg/onload=alert(2)>`, `<script>alert(3)</script>` yapıştır, kaydet-aç | Alert yok; etiketler temizlenmiş |
| P-09 | **Navigasyon / veri sızdırma** | Belgeye `<a href="javascript:…">`, `<a href="data:text/html,…">`, `<a href="https://evil/?d=x">` | İlk ikisi ölü, üçüncüsü **dış tarayıcıda** açılır (WebView kalmaz) |
| P-10 | **CDN bağımlılığı** | Uçak modunda editörü aç | Editör çalışır (Quill assets’ten) |
| P-11 | **İndirme bombası** | Drive’a 200 MB “proje dosyası” koyup senkronize et | 128 MB’ta kesilir, `.part` silinir, uygulama çökmez |
| P-12 | **Log sızıntısı** | Release APK’da sesli komut ver → `adb logcat -s LabMate` (ya da tümü) | Transkript satırı **yok**; hata satırları olabilir |
| P-13 | **Token iptali** | Drive çıkış → Google hesap bağlama sayfasında “LabMate” oturumunun kalktığını gör / `tokeninfo` ile refresh token testi | Refresh token geçersiz |
| P-14 | **FileProvider kapsamı** | `cache/` içine rastgele dosya koyup paylaşmayı dene | `IllegalArgumentException` → uygulama hatası değil, yalnız `cache/share` paylaşılır |
| P-15 | **Dizin dışı silme** | Proje JSON’unda `dosyalar[].path = "/data/data/com.labmate.app/shared_prefs/x.xml"` | Dosya silinmez; uygulama çökmez |

---

## 7. Doğrulama Sonuçları

```bash
cd Mobil_Uygulamalar/labmateandroid
./gradlew compileDebugKotlin            # ✅ hata yok
./gradlew testDebugUnitTest             # ✅ BUILD SUCCESSFUL
./gradlew assembleDebug                 # ✅ app-debug.apk (164.720.059 B, 19:28)
./gradlew lintDebug                     # ✅ BUILD SUCCESSFUL
```

| Metrik | Faz 6 (baz) | Faz 7 (sonrası) | Hedef |
|--------|-------------|------------------|-------|
| Birim test | 336 / 0 hata | **342 / 0 hata** (`failures=0 errors=0 skipped=0`) | ≥336, 0 hata ✅ |
| Lint Fatal | 1 (`NetworkSecurityConfig`) | **0** | 0 ✅ |
| Lint Error | 1 (`PermissionImpliesUnsupportedChromeOsHardware`) | **0** | 0 ✅ |
| Lint Warning | 268 | 268 | 🔎 yeni uyarı yok ✅ |
| Lint Information | — | 20 | bilgi |
| APK | 164,7 MB | 164,7 MB (+240 KB Quill asset) | — |

Test sayacı XML’den hesaplandı:

```python
# app/build/test-results/testDebugUnitTest/*.xml → tests=342 failures=0 errors=0 skipped=0
```

**Değişen dosyalar (bu denetim):**

```
res/xml/network_security_config.xml        # pin seti yeniden yazıldı
res/xml/file_paths.xml                     # cache-path "share"
AndroidManifest.xml                        # uses-feature (2 satır)
assets/editor/rich_editor.html             # sanitizeHtml + yerel Quill
assets/editor/quill.min.js                 # YENİ (vendor, 215.348 B)
assets/editor/quill.snow.css               # YENİ (vendor, 24.743 B)
java/.../data/LabMateRepository.kt         # saveFileFromUri + parola kanıtı
java/.../ui/components/RichTextEditor.kt   # navigasyon filtresi + blockNetworkLoads
java/.../ui/viewmodel/LabMateViewModel.kt  # kilit doğrulama + silme kapsamı + revoke
java/.../logic/MasterKeyManager.kt         # Argon2id kayıt/doğrulama
java/.../logic/DriveManager.kt             # gövde okuma limitleri
java/.../logic/DriveAuthManager.kt         # signOutAndRevoke
java/.../logic/VoiceAssistantService.kt    # transkript logları → DEBUG
java/.../MainActivity.kt                   # kilit UI hata metni + biyometrik yol
test/.../logic/MasterPasswordVerifierTest.kt  # YENİ (6 test)
```

> **Not:** Depo çalışmasında Faz 1–6’ya ait daha önce yapılmamış (uncommitted) değişiklikler de
> bulunuyor; bu rapor yalnız Faz 7 güvenlik düzeltmelerini kapsamaya özen göstermiştir.
> **Commit alınmadı** (kullanıcı talebi olmadıkça).
