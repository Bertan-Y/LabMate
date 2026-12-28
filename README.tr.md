<p align="center">
  <img src="assets/LabMate.png" alt="LabMate Logo" width="140" />
</p>

<h1 align="center">🧪 LabMate</h1>

<p align="center">
  <strong>Çok Platformlu Elektronik Laboratuvar Defteri (ELN), SOP Yönetimi, Envanter ve Bilimsel Araştırma Platformu</strong><br/>
  <em>Linux • macOS • Windows • Android • iOS</em>
</p>

<p align="center">
  <a href="README.md"><strong>🇬🇧 English Documentation</strong></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Lisans-PolyForm%20Noncommercial%201.0.0-blue.svg" alt="Lisans: PolyForm Noncommercial 1.0.0" />
  <img src="https://img.shields.io/badge/Masa%C3%BCst%C3%BC-Linux%20%7C%20macOS%20%7C%20Windows-informational.svg" alt="Masaüstü Platformlar" />
  <img src="https://img.shields.io/badge/Mobil-Android%20%7C%20iOS-success.svg" alt="Mobil Platformlar" />
  <img src="https://img.shields.io/badge/G%C3%BCvenlik-Zero--Trust%20%7C%20AES--256--GCM-critical.svg" alt="Zero-Trust Güvenlik" />
  <img src="https://img.shields.io/badge/Python-3.11%2B-3776AB?logo=python&logoColor=white" alt="Python 3.11+" />
  <img src="https://img.shields.io/badge/Kotlin-Compose%20%7C%20NDK-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin Android" />
  <img src="https://img.shields.io/badge/Swift-6%20%7C%20SwiftUI-F05138?logo=swift&logoColor=white" alt="Swift 6 iOS" />
  <img src="https://img.shields.io/badge/Rust-Yerel%20Crate%27ler-000000?logo=rust&logoColor=white" alt="Rust Crate'leri" />
  <img src="https://img.shields.io/badge/Built%20with-Vibe%20Coding-a855f7.svg" alt="Built with Vibe Coding" />
</p>

---

## 📖 Genel Bakış

**LabMate**, öğrenciler, araştırmacılar ve akademik laboratuvarlar için tasarlanmış yerel öncelikli (local-first) ve **Zero-Trust** güvenlik mimarisine sahip çok platformlu bir laboratuvar yönetim ekosistemidir. **Elektronik Laboratuvar Defteri (ELN)**, **Standart Operasyon Prosedürleri (SOP)**, **Kimyasal ve Ekipman Envanteri**, **Çözelti/Molarite Hesaplayıcı**, **QR Prosedür Paylaşımı**, **LaTeX Bilimsel Editör**, **Zotero Kaynakça Entegrasyonu**, **Çevrimdışı Sesli Notlar**, **Darwin AI Asistanı** ve **Şifreli Hibrit Yedekleme (Yerel + Google Drive)** özelliklerini masaüstü ve mobil cihazlarda tek çatıda birleştirir.

> [!NOTE]
> LabMate, yapay zeka destekli geliştirme (**Vibe Coding**) yaklaşımıyla, insan mimari yönlendirmesi ve 5 platformda otomatik CI testleriyle geliştirilmiş bir projedir. Topluluk incelemeleri, hata bildirimleri ve katkılar memnuniyetle karşılanır!

---

## 🌍 Platformlar ve Özellik Tablosu

| Platform | Teknoloji Yığını | Temel Yetenekler | Paketleme / Dağıtım |
|---|---|---|---|
| **Linux** | Python 3.11+, PyQt5 + QtWebEngine, Rust crate'leri | Tam ELN, SOP, Envanter, LaTeX editörü, PDF.js, Zotero, Darwin AI, Faster-Whisper STT, Google Drive senkronizasyonu, Git anlık görüntüleri | Taşınabilir başlatıcı ve PyInstaller `onedir` paketi |
| **macOS** | Python 3.11+, PyQt5 + QtWebEngine, Keychain, Rust crate'leri | Yerel macOS Keychain gizli anahtar saklama ile tam masaüstü özellik paritesi | PyInstaller `.app` paketi (`LabMate.icns`) |
| **Windows** | Python 3.11+, PyQt5 + QtWebEngine, Credential Locker | Windows Credential Locker desteği ile tam masaüstü özellik paritesi | PyInstaller + Inno Setup kurulum sihirbazı (`LabMateSetup.iss`) |
| **Android** | Kotlin, Jetpack Compose (M3), Room, CameraX, Vosk, C++ NDK | Mobil ELN, SOP kontrol listeleri, eller serbest kamera/ses akışı, QR/barkod tarama, OCR, C++ NDK güvenlik çekirdeği, OAuth2 REST Drive senkronizasyonu | Gradle APK / AAB (`minSdk 26`, `targetSdk 34`) |
| **iOS** | Swift 6, SwiftUI, WidgetKit, SwiftPM, C++ Native Core | **Tam Yerel Swift 6 / SwiftUI (Faz 1–6):** 56 Swift dosyası (~25.7k satır), ELN/SOP/Microplate/Petri/Calc/Writer/Sesli Asistan, 5 WidgetKit widget'ı, C ABI güvenlik çekirdeği, Face ID / Keychain, OAuth2 PKCE Drive senkronizasyonu (`labmate://oauth`) | XcodeGen (`project.yml`) ve Swift Package Manager |

---

## 🗂️ Monorepo Klasör Yapısı

```text
LabMate/
├── assets/                          # Ortak marka varlıkları (LabMate.png)
├── desktop/                         # Çok platformlu Masaüstü Uygulaması (Linux / macOS / Windows)
│   ├── app0.9.py                    # Ana masaüstü giriş noktası
│   ├── core/                        # Çekirdek Python modülleri (pencere, diyaloglar, senkronizasyon, planlayıcı vb.)
│   ├── ui/                          # Modüler HTML/CSS/JS görünümleri
│   ├── latex/ & pdfjs/              # Yerleşik LaTeX ve PDF görüntüleyici varlıkları
│   ├── rust/                        # 7 adet yüksek performanslı opsiyonel Rust crate'i (PyO3/FFI)
│   │   ├── drive-rs/
│   │   ├── envanter-store-rs/
│   │   ├── planner-logic-rs/
│   │   ├── qr-procedure-share-rs/
│   │   ├── rag-index-rs/
│   │   ├── search-matcher-rs/
│   │   └── solution-calc-rs/
│   ├── packaging/
│   │   ├── linux/                   # LabMate.spec, labmate_launcher.sh, build_linux.sh
│   │   ├── macos/                   # LabMate_macOS.spec, build_macos.sh
│   │   └── windows/                 # build_windows.bat, labmate_windows.spec, LabMateSetup.iss
│   ├── tests/                       # Pytest test paketi
│   ├── requirements.txt             # Çapraz platform temiz Python bağımlılık listesi
│   ├── credentials.json.example     # Google OAuth Masaüstü şablonu
│   └── ayarlar.json.example         # Varsayılan ayarlar şablonu
├── mobile/
│   ├── android/                     # Yerel Android uygulaması (Kotlin / Compose / C++ NDK)
│   │   ├── app/                     # Uygulama kaynak kodu, Room DB, CameraX, Vosk, C++ güvenlik çekirdeği
│   │   ├── local.properties.example # SDK ve Android OAuth Client ID şablonu
│   │   ├── keystore.properties.example # Release imzalama keystore şablonu
│   │   └── README.md
│   └── ios/                         # Yerel iOS uygulaması (Swift 6 / SwiftUI / C++ Core)
│       ├── Sources/                 # LabMateApp, LabMateUI, LabMateCore, LabMateNativeCore, Widgets
│       ├── Tests/                   # SwiftPM birim testleri
│       ├── Config/Local.xcconfig.example # Apple Team ID ve Bundle ID şablonu
│       ├── Package.swift
│       └── project.yml              # XcodeGen proje tanımı
├── .github/workflows/               # CI iş akışları (Desktop Linux/macOS/Windows, Android, iOS)
├── LICENSE                          # PolyForm Noncommercial License 1.0.0
├── SECURITY.md                      # Çift dilli Zero-Trust güvenlik politikası
└── CONTRIBUTING.md                  # Çift dilli katkı rehberi
```

---

## 🔐 Dışlanan Hassas Dosyalar ve Kendi Yapılandırmanızı Oluşturma Rehberi

> **Bu dosyalar neden repoda yer almıyor?**  
> **Zero-Trust** ve açık kaynak gizlilik ilkeleri gereği hiçbir OAuth istemci sırrı, erişim token'ı, API anahtarı, release imzalama keystore'u veya kişisel ayar dosyası depoya dahil edilmez. Her kullanıcı ve laboratuvar kendi kimlik bilgilerini yalnızca kendi cihazında oluşturur ve saklar.

### 1. Masaüstü — Google Drive Senkronizasyonu (`desktop/credentials.json` ve `token.json`)

Google Drive senkronizasyonu **opsiyoneldir**; LabMate bu dosya olmadan %100 çevrimdışı çalışır. Kendi Google hesabınızla Drive yedeklemesini etkinleştirmek için:

1. [Google Cloud Console](https://console.cloud.google.com/) adresine girin ve yeni bir proje oluşturun (veya mevcut projenizi seçin).
2. **APIs & Services → Library** bölümünden **Google Drive API** servisini arayıp **Enable (Etkinleştir)** deyin.
3. **APIs & Services → OAuth consent screen** adımında uygulamayı yapılandırın ve kendi Google e-posta adresinizi **Test users** listesine ekleyin.
4. **APIs & Services → Credentials → Create Credentials → OAuth client ID** yolunu izleyin.
5. **Application type** olarak **Desktop app** seçin ve oluşturun.
6. İndirdiğiniz JSON dosyasını `desktop/credentials.json` adıyla kaydedin (veya [`desktop/credentials.json.example`](desktop/credentials.json.example) dosyasını `desktop/credentials.json` olarak kopyalayıp `client_id`, `project_id` ve `client_secret` alanlarını doldurun).
7. LabMate içinde ilk Google Drive girişini yaptığınızda tarayıcı üzerinden OAuth akışı tamamlanır ve `token.json` dosyası otomatik olarak **`0o600`** (yalnızca dosya sahibi okuyup yazabilir) izinleriyle yerel olarak oluşturulur.

### 2. Masaüstü — Kullanıcı Ayarları (`desktop/ayarlar.json`)

- `ayarlar.json` ilk çalıştırmada güvenli varsayılanlarla **otomatik oluşturulur**.
- İlk açılıştan önce tema, dil, GPU modu veya yedek klasörünü özelleştirmek isterseniz [`desktop/ayarlar.json.example`](desktop/ayarlar.json.example) dosyasını `desktop/ayarlar.json` olarak kopyalayıp düzenleyebilirsiniz.

### 3. Masaüstü — Darwin AI / LLM API Anahtarları

- **Herhangi bir yapılandırma dosyası oluşturmanıza gerek yoktur.**
- Uygulama içinde **Ayarlar → Darwin AI** bölümünden kendi API anahtarınızı (OpenAI, Gemini, Anthropic veya yerel Ollama uç noktası) girebilirsiniz.
- Anahtarlarınız işletim sistemi anahtarlığında (**OS Keyring**) ve/veya **AES-256-GCM + Argon2id** ile şifrelenmiş yerel kasada (`~/.mali/labmate/ai_vault.enc`) saklanır.

### 4. Masaüstü — Zotero Entegrasyonu

- **Yerel Zotero için ayrı bir API anahtarı dosyası gerekmez.**
- LabMate, çalışan **Better BibTeX JSON-RPC** uç noktasını veya yerel Zotero veritabanınızı (`~/Zotero/zotero.sqlite`) salt okunur modda otomatik olarak algılar.

### 5. Android — `local.properties` ve Release Keystore (`keystore.properties`)

> **Firebase veya `google-services.json` gerekmez.** Android istemcisi Custom Tabs üzerinden standart OAuth 2.0 ve saf OkHttp REST kullanır.

1. [`mobile/android/local.properties.example`](mobile/android/local.properties.example) dosyasını `mobile/android/local.properties` olarak kopyalayın:
   ```bash
   cp mobile/android/local.properties.example mobile/android/local.properties
   ```
2. `sdk.dir` değerine kendi Android SDK yolunuzu yazın (Android Studio projeyi açtığında bunu otomatik doldurur).
3. *(Opsiyonel — Google Drive senkronizasyonu için)* Google Cloud Console → **Credentials → Create OAuth client ID → Android** adımında:
   - **Paket adı:** `com.labmate.app`
   - **SHA-1 parmak izi:** `mobile/android/` içinde `./gradlew signingReport` komutuyla elde edilir
   - **Google Drive API**'yi etkinleştirip oluşturulan Client ID'yi `local.properties` içine `labmate.oauth.clientId=...` olarak ekleyin.
4. *(Opsiyonel — Release APK/AAB imzalama için)* Kendi `.jks` keystore dosyanızı oluşturup `keystore.properties.example` şablonunu kullanın:
   ```bash
   cd mobile/android
   keytool -genkey -v -keystore labmate-release.jks -alias labmate \
     -keyalg RSA -keysize 4096 -validity 10000
   cp keystore.properties.example keystore.properties
   # keystore.properties içindeki parolaları kendi değerlerinizle güncelleyin (asla git'e eklemeyin)
   ```

### 6. iOS — `Development Team`, `Bundle ID` ve XcodeGen (`Local.xcconfig`)

1. [`mobile/ios/Config/Local.xcconfig.example`](mobile/ios/Config/Local.xcconfig.example) dosyasını `mobile/ios/Config/Local.xcconfig` olarak kopyalayın:
   ```bash
   cp mobile/ios/Config/Local.xcconfig.example mobile/ios/Config/Local.xcconfig
   ```
2. Kendi Apple `DEVELOPMENT_TEAM` ve `PRODUCT_BUNDLE_IDENTIFIER` bilgilerinizi girin (fiziksel cihaz derlemelerinde Xcode'da hem `LabMate` hem `LabMateWidgetsExtension` hedefleri için **Signing & Capabilities** altından Team seçimi yapın).
3. `xcodegen generate` komutuyla Xcode projesini oluşturun.

---

## 🚀 Kurulum ve Derleme Rehberi (Tüm 5 Platform)

### 🐧 Linux (Masaüstü)

```bash
git clone https://github.com/Bertan-Y/LabMate.git
cd LabMate/desktop

# Sistem bağımlılıkları (Debian/Ubuntu örneği)
sudo apt-get update
sudo apt-get install -y python3-venv python3-dev portaudio19-dev libgl1 libxkbcommon-x11-0

# Python sanal ortamı
python3 -m venv venv
source venv/bin/activate
pip install --upgrade pip
pip install -r requirements.txt

# Kaynak koddan çalıştırma
./labmate_launcher.sh
# veya doğrudan:
python3 app0.9.py

# Test paketini çalıştırma (ekransız/offscreen)
QT_QPA_PLATFORM=offscreen pytest tests/ -q

# Linux dağıtım paketi derleme (PyInstaller)
./packaging/linux/build_linux.sh
```

### 🍎 macOS (Masaüstü)

```bash
git clone https://github.com/Bertan-Y/LabMate.git
cd LabMate/desktop

# Opsiyonel: Mikrofon / sesli notlar için PortAudio
brew install portaudio

python3 -m venv venv
source venv/bin/activate
pip install --upgrade pip
pip install -r requirements.txt

# Kaynak koddan çalıştırma
python3 app0.9.py

# macOS .app paketi derleme
./packaging/macos/build_macos.sh
# Çıktı: desktop/dist/LabMate.app
```

### 🪟 Windows (Masaüstü)

```powershell
git clone https://github.com/Bertan-Y/LabMate.git
cd LabMate\desktop

python -m venv venv
venv\Scripts\activate
python -m pip install --upgrade pip
pip install -r packaging\windows\requirements.txt

# Kaynak koddan çalıştırma
python app0.9.py

# Windows çalıştırılabilir paket ve Inno Setup kurulum derleme
packaging\windows\build_windows.bat
# Opsiyonel: Inno Setup ile packaging\windows\LabMateSetup.iss dosyasını derleyin
```

### 🤖 Android (Mobil)

**Gereksinimler:** JDK 17, Android SDK 34, Android NDK ve CMake 3.22.1.

```bash
cd LabMate/mobile/android
cp local.properties.example local.properties
# local.properties içine kendi sdk.dir (ve opsiyonel labmate.oauth.clientId) değerlerinizi yazın

# Birim testleri çalıştırma
./gradlew testDebugUnitTest

# Debug APK derleme
./gradlew assembleDebug

# Release APK derleme
./gradlew assembleRelease
```

### 📱 iOS (Mobil — macOS + Xcode 16+)

**Gereksinimler:** Xcode 16+ (iOS 17+ SDK, Swift 6) yüklü macOS ve [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`).

```bash
cd LabMate/mobile/ios
cp Config/Local.xcconfig.example Config/Local.xcconfig

# Xcode projesini üretip açma
xcodegen generate
open LabMate.xcodeproj

# Komut satırından simülatör derlemesi
xcodebuild -project LabMate.xcodeproj \
  -scheme LabMate \
  -destination 'platform=iOS Simulator,name=iPhone 16' \
  build

# SwiftPM yerel çekirdek ve birim testleri
swift build --target LabMateNativeCore
swift test
```

---

## 📦 İndirme ve Hazır Paketler (Releases)

**Linux** (`.tar.gz`), **macOS** (`.app.zip`), **Windows** (`.zip` ve Inno Setup `.exe`), **Android** (`.apk`) ve **iOS Simulator** (`.app.zip`) için hazır paketler GitHub Actions ([`release.yml`](.github/workflows/release.yml)) tarafından otomatik olarak derlenir:

- **En Güncel Sürüm (`v0.10`):** Hazır paketleri **[GitHub Releases — v0.10](https://github.com/Bertan-Y/LabMate/releases/tag/v0.10)** sayfasından doğrudan indirebilirsiniz (tüm sürümler: [GitHub Releases](https://github.com/Bertan-Y/LabMate/releases)).
- **Tek Tıkla Manuel Paketleme:** GitHub'da **Actions → Multi-Platform Release & Packaging → Run workflow** düğmesiyle etiket atmadan da tüm platformlar için indirilebilir artifact üretebilirsiniz.
- **Yeni Sürüm Yayınlama (Bakımcılar):**
  ```bash
  git tag -a v0.10 -m "LabMate v0.10"
  git push origin v0.10
  ```
  `v*` biçiminde bir etiket gönderildiğinde 5 platform paralel olarak derlenir ve oluşan tüm paketler otomatik sürüm notlarıyla yeni bir GitHub Release'e eklenir.

> [!IMPORTANT]
> **Sıfır-Sır (Zero-Secret) ve Doğrudan Çevrimdışı Çalışan Paketler**  
> GitHub Releases (`v0.10`) üzerinden indirilen tüm paketler güvenlik ve gizlilik nedeniyle **sıfır-sır (zero-secret)** olarak derlenmiştir. Herhangi bir hesap, API anahtarı veya internet bağlantısı gerektirmeden **doğrudan çevrimdışı (offline)** olarak çalışır (yerel ELN, SOP, Envanter, LaTeX, hesaplayıcılar ve yerel yedekleme).
>
> **Online Google Drive yedekleme ve cihazlar arası senkronizasyon** kullanmak isterseniz, kendi ücretsiz Google Cloud hesabınızdan aşağıdaki 4 adımda kendi Drive API anahtarınızı oluşturabilirsiniz:

#### Adım Adım: Kendi Google Drive API Anahtarınızı Oluşturma (Ücretsiz)

1. [Google Cloud Console](https://console.cloud.google.com/) adresine girin ve yeni bir proje oluşturun (`LabMate`).
2. **APIs & Services → Library** bölümüne gidin, **Google Drive API** servisini arayıp **Enable (Etkinleştir)** deyin.
3. **APIs & Services → OAuth consent screen → External** seçeneğini yapılandırın ve **Test users** listesine kendi Gmail adresinizi ekleyin.
4. **APIs & Services → Credentials → Create Credentials → OAuth client ID** yolunu izleyin:
   - **Masaüstü (Windows / macOS / Linux):** **Desktop app** seçin → JSON dosyasını indirin → adını `credentials.json` yapın.
   - **Android:** **Android** seçin (Paket adı: `com.labmate.app` + `./gradlew signingReport` ile elde edilen SHA-1 parmak izi).
   - **iOS:** **iOS** seçin (Bundle ID: `com.labmate.app`).

#### Dosyayı / Client ID'yi Nereye Koymalısınız? (Platform Bazlı)

| Platform / Paket | Tam Konum |
|---|---|
| **Windows (`.exe` kurulum)** | `LabMate.exe` dosyasının yanına (varsayılan: `%LOCALAPPDATA%\Programs\LabMate\credentials.json`) |
| **Windows (Portable `.zip`)** | Çıkarılan klasörde `LabMate.exe` yanına (`LabMate\credentials.json`) |
| **Linux (`.tar.gz`)** | Çıkarılan klasörde `LabMate` yanına (`LabMate/credentials.json`) |
| **macOS (`.app`)** | `LabMate.app/Contents/MacOS/credentials.json` (veya `LabMate.app`'in bulunduğu dizine) |
| **Android (Kaynaktan Derleme)** | `mobile/android/local.properties` → `labmate.oauth.clientId=CLIENT_ID_DEGERINIZ` |
| **iOS** | Uygulama içi **Ayarlar → Google Drive OAuth Client ID** (cihaz Keychain'inde güvenle saklanır) |

> **Güvenlik Notu:** İlk Google Drive girişinizde `token.json` dosyası cihazınızda otomatik olarak (POSIX'te `0o600` izinle) oluşturulur. **`credentials.json` ve `token.json` dosyalarını kesinlikle kimseyle paylaşmayın ve herkese açık depolara yüklemeyin.**

---

## 📜 Lisans ve Ticari Kullanım Koşulları

LabMate, **PolyForm Noncommercial License 1.0.0** ([`LICENSE`](LICENSE), SPDX: `PolyForm-Noncommercial-1.0.0`) ile lisanslanmıştır.

- ✅ **Serbest (Ücretsiz):** Kişisel kullanım, eğitim, akademik araştırma, üniversite laboratuvarları, kâr amacı gütmeyen araştırmalar, kaynak kodu inceleme, değiştirme ve ticari olmayan yeniden paylaşım.
- ❌ **Yasak:** Telif hakkı sahibinden (**Bertan Yurteri**) ayrı bir ticari lisans alınmaksızın **ticari kullanım, ticari amaçla değiştirme, ticari SaaS sunumu veya ticari yeniden dağıtım kesinlikle yasaktır**.

Ticari lisans, kurumsal kullanım veya iş birliği talepleri için proje sahibinin GitHub profili üzerinden iletişime geçebilirsiniz: **[Bertan-Y](https://github.com/Bertan-Y)**.

---

<p align="center">
  Açık bilimsel araştırma için <strong>Bertan Yurteri</strong> tarafından özenle geliştirilmiştir.
</p>
