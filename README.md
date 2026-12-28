<p align="center">
  <img src="assets/LabMate.png" alt="LabMate Logo" width="140" />
</p>

<h1 align="center">🧪 LabMate</h1>

<p align="center">
  <strong>Multi-Platform Electronic Lab Notebook (ELN), SOP Manager, Inventory & Scientific Research Suite</strong><br/>
  <em>Linux • macOS • Windows • Android • iOS</em>
</p>

<p align="center">
  <a href="README.tr.md"><strong>🇹🇷 Türkçe Dokümantasyon</strong></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/License-PolyForm%20Noncommercial%201.0.0-blue.svg" alt="License: PolyForm Noncommercial 1.0.0" />
  <img src="https://img.shields.io/badge/Desktop-Linux%20%7C%20macOS%20%7C%20Windows-informational.svg" alt="Desktop Platforms" />
  <img src="https://img.shields.io/badge/Mobile-Android%20%7C%20iOS-success.svg" alt="Mobile Platforms" />
  <img src="https://img.shields.io/badge/Security-Zero--Trust%20%7C%20AES--256--GCM-critical.svg" alt="Zero-Trust Security" />
  <img src="https://img.shields.io/badge/Python-3.11%2B-3776AB?logo=python&logoColor=white" alt="Python 3.11+" />
  <img src="https://img.shields.io/badge/Kotlin-Compose%20%7C%20NDK-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin Android" />
  <img src="https://img.shields.io/badge/Swift-6%20%7C%20SwiftUI-F05138?logo=swift&logoColor=white" alt="Swift 6 iOS" />
  <img src="https://img.shields.io/badge/Rust-Native%20Crates-000000?logo=rust&logoColor=white" alt="Rust Crates" />
  <img src="https://img.shields.io/badge/Built%20with-Vibe%20Coding-a855f7.svg" alt="Built with Vibe Coding" />
</p>

---

## 📖 Overview

**LabMate** is a local-first, Zero-Trust laboratory and scientific research management platform built for students, researchers, and academic labs. It unifies **Electronic Lab Notebooks (ELN)**, **Standard Operating Procedures (SOPs)**, **Chemical & Equipment Inventory**, **Solution & Molarity Calculators**, **QR Procedure Sharing**, **LaTeX Scientific Authoring**, **Zotero Citation Integration**, **Offline Voice Notes**, **Darwin AI Assistance**, and **Encrypted Hybrid Backup (Local + Google Drive)** across desktop and mobile devices.

> [!NOTE]
> LabMate is a **vibe-coded** project built with AI-assisted development workflows, human architectural direction, and automated CI testing across all 5 platforms. Community reviews, bug reports, and contributions are very welcome!

---

## 🌍 Platforms & Feature Matrix

| Platform | Tech Stack | Core Capabilities | Packaging / Distribution |
|---|---|---|---|
| **Linux** | Python 3.11+, PyQt5 + QtWebEngine, Rust crates | Full ELN, SOP, Inventory, LaTeX editor, PDF.js, Zotero, Darwin AI, Faster-Whisper STT, Google Drive sync, Git snapshots | Portable launcher & PyInstaller `onedir` bundle |
| **macOS** | Python 3.11+, PyQt5 + QtWebEngine, Keychain, Rust crates | Full Desktop feature parity with native macOS Keychain secret storage | PyInstaller `.app` bundle (`LabMate.icns`) |
| **Windows** | Python 3.11+, PyQt5 + QtWebEngine, Credential Locker | Full Desktop feature parity with Windows Credential Locker | PyInstaller + Inno Setup installer (`LabMateSetup.iss`) |
| **Android** | Kotlin, Jetpack Compose (M3), Room, CameraX, Vosk, C++ NDK | Mobile ELN, SOP checklists, hands-free camera/voice workflows, QR/barcode scan, OCR, C++ NDK security core, OAuth2 REST Drive sync | Gradle APK / AAB (`minSdk 26`, `targetSdk 34`) |
| **iOS** | Swift 6, SwiftUI, WidgetKit, SwiftPM, C++ Native Core | **Full Native Swift 6 / SwiftUI (Phases 1–6):** 56 Swift files (~25.7k LOC), ELN/SOP/Microplate/Petri/Calc/Writer/Voice, 5 WidgetKit widgets, C ABI security core, Face ID / Keychain, OAuth2 PKCE Drive sync (`labmate://oauth`) | XcodeGen (`project.yml`) & Swift Package Manager |

---

## 🗂️ Monorepo Structure

```text
LabMate/
├── assets/                          # Shared brand assets (LabMate.png)
├── desktop/                         # Cross-platform Desktop App (Linux / macOS / Windows)
│   ├── app0.9.py                    # Main desktop entry point
│   ├── core/                        # Core Python modules (window, dialogs, sync, planner, etc.)
│   ├── ui/                          # Modular HTML/CSS/JS views
│   ├── latex/ & pdfjs/              # Built-in LaTeX & PDF viewer assets
│   ├── rust/                        # 7 optional high-performance Rust crates (PyO3/FFI)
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
│   ├── tests/                       # Pytest test suite
│   ├── requirements.txt             # Clean cross-platform Python dependencies
│   ├── credentials.json.example     # Google OAuth Desktop template
│   └── ayarlar.json.example         # Default settings template
├── mobile/
│   ├── android/                     # Native Android app (Kotlin / Compose / C++ NDK)
│   │   ├── app/                     # App source, Room DB, CameraX, Vosk, C++ security core
│   │   ├── local.properties.example # SDK & Android OAuth Client ID template
│   │   ├── keystore.properties.example # Release signing keystore template
│   │   └── README.md
│   └── ios/                         # Native iOS app (Swift 6 / SwiftUI / C++ Core)
│       ├── Sources/                 # LabMateApp, LabMateUI, LabMateCore, LabMateNativeCore, Widgets
│       ├── Tests/                   # SwiftPM unit tests
│       ├── Config/Local.xcconfig.example # Apple Team ID & Bundle ID override template
│       ├── Package.swift
│       └── project.yml              # XcodeGen specification
├── .github/workflows/               # CI pipelines (Desktop Linux/macOS/Windows, Android, iOS)
├── LICENSE                          # PolyForm Noncommercial License 1.0.0
├── SECURITY.md                      # Bilingual Zero-Trust security policy
└── CONTRIBUTING.md                  # Bilingual contribution guide
```

---

## 🔐 Excluded Sensitive Files & How to Create Your Own Configuration

> **Why are these files excluded?**  
> Following **Zero-Trust** and open-source security best practices, **no OAuth client secrets, access tokens, API keys, release signing keystores, or personal settings** are ever committed to this repository or bundled into builds. Every user/lab generates and owns their own credentials locally.

### 1. Desktop — Google Drive Sync (`desktop/credentials.json` & `token.json`)

Google Drive sync is **optional**. LabMate works 100% offline without it. To enable Google Drive backup/sync with your own Google account:

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create (or select) a project.
2. Go to **APIs & Services → Library**, search for **Google Drive API**, and click **Enable**.
3. Go to **APIs & Services → OAuth consent screen**, configure it as **External** (or Internal for Workspace), and add your Google account under **Test users**.
4. Go to **APIs & Services → Credentials → Create Credentials → OAuth client ID**.
5. Choose **Application type: Desktop app**, give it a name (e.g., `LabMate Desktop`), and click **Create**.
6. Download the JSON file and save it as `desktop/credentials.json` (or copy [`desktop/credentials.json.example`](desktop/credentials.json.example) to `desktop/credentials.json` and fill in `client_id`, `project_id`, and `client_secret`).
7. On first sign-in inside LabMate, a browser OAuth flow runs and automatically creates `token.json` locally with strict `0o600` (owner-read/write only) permissions.

### 2. Desktop — User Settings (`desktop/ayarlar.json`)

- `ayarlar.json` is **automatically created** on first launch with safe defaults.
- If you want to pre-configure theme, language, GPU mode, or backup directory before first launch, copy [`desktop/ayarlar.json.example`](desktop/ayarlar.json.example) to `desktop/ayarlar.json` and edit it locally.

### 3. Desktop — Darwin AI / LLM API Keys

- **No manual config file is needed.**
- Open **Settings → Darwin AI** inside the application and enter your provider API key (OpenAI, Gemini, Anthropic, or local Ollama endpoint).
- Keys are encrypted using **AES-256-GCM + Argon2id** and stored securely in your **OS Keyring** and/or encrypted local vault (`~/.mali/labmate/ai_vault.enc`).

### 4. Desktop — Zotero Citation Integration

- **No API key file is required for local Zotero.**
- LabMate automatically detects a running **Better BibTeX JSON-RPC** endpoint or reads your local Zotero SQLite database (`~/Zotero/zotero.sqlite`) in read-only mode.

### 5. Android — `local.properties` & Release Keystore (`keystore.properties`)

> **No Firebase / `google-services.json` is required.** Android uses standard OAuth 2.0 via Custom Tabs and pure OkHttp REST.

1. Copy [`mobile/android/local.properties.example`](mobile/android/local.properties.example) to `mobile/android/local.properties`:
   ```bash
   cp mobile/android/local.properties.example mobile/android/local.properties
   ```
2. Set `sdk.dir` to your local Android SDK path (Android Studio fills this automatically).
3. *(Optional, for Google Drive sync)* In Google Cloud Console → **Credentials → Create OAuth client ID → Android**:
   - **Package name:** `com.labmate.app`
   - **SHA-1 certificate fingerprint:** run `./gradlew signingReport` inside `mobile/android/`
   - Enable **Google Drive API**, then paste the generated Client ID into `mobile/android/local.properties` as `labmate.oauth.clientId=...`.
4. *(Optional, for Release APK/AAB signing)* Generate your own keystore and create `keystore.properties`:
   ```bash
   cd mobile/android
   keytool -genkey -v -keystore labmate-release.jks -alias labmate \
     -keyalg RSA -keysize 4096 -validity 10000
   cp keystore.properties.example keystore.properties
   # Edit keystore.properties with your own passwords (never commit it)
   ```

### 6. iOS — Apple Development Team, Bundle ID & XcodeGen (`Local.xcconfig`)

1. Copy [`mobile/ios/Config/Local.xcconfig.example`](mobile/ios/Config/Local.xcconfig.example) to `mobile/ios/Config/Local.xcconfig`:
   ```bash
   cp mobile/ios/Config/Local.xcconfig.example mobile/ios/Config/Local.xcconfig
   ```
2. Set your own `DEVELOPMENT_TEAM` and `PRODUCT_BUNDLE_IDENTIFIER` (for physical devices, also select your Team under **Signing & Capabilities** for both `LabMate` and `LabMateWidgetsExtension` targets in Xcode).
3. Generate the Xcode project with `xcodegen generate`.

---

## 🚀 Installation & Build Guides (All 5 Platforms)

### 🐧 Linux (Desktop)

```bash
git clone https://github.com/Bertan-Y/LabMate.git
cd LabMate/desktop

# System dependencies (Debian/Ubuntu example)
sudo apt-get update
sudo apt-get install -y python3-venv python3-dev portaudio19-dev libgl1 libxkbcommon-x11-0

# Python virtual environment
python3 -m venv venv
source venv/bin/activate
pip install --upgrade pip
pip install -r requirements.txt

# Run from source
./labmate_launcher.sh
# Or directly:
python3 app0.9.py

# Run test suite (headless)
QT_QPA_PLATFORM=offscreen pytest tests/ -q

# Build standalone Linux bundle (PyInstaller)
./packaging/linux/build_linux.sh
```

### 🍎 macOS (Desktop)

```bash
git clone https://github.com/Bertan-Y/LabMate.git
cd LabMate/desktop

# Optional: PortAudio for microphone/voice notes
brew install portaudio

python3 -m venv venv
source venv/bin/activate
pip install --upgrade pip
pip install -r requirements.txt

# Run from source
python3 app0.9.py

# Build macOS .app bundle
./packaging/macos/build_macos.sh
# Output: desktop/dist/LabMate.app
```

### 🪟 Windows (Desktop)

```powershell
git clone https://github.com/Bertan-Y/LabMate.git
cd LabMate\desktop

python -m venv venv
venv\Scripts\activate
python -m pip install --upgrade pip
pip install -r packaging\windows\requirements.txt

# Run from source
python app0.9.py

# Build Windows executable & Inno Setup installer
packaging\windows\build_windows.bat
# Optional: compile packaging\windows\LabMateSetup.iss with Inno Setup
```

### 🤖 Android (Mobile)

**Prerequisites:** JDK 17, Android SDK 34, Android NDK & CMake 3.22.1.

```bash
cd LabMate/mobile/android
cp local.properties.example local.properties
# Edit local.properties with your sdk.dir (and optional labmate.oauth.clientId)

# Run unit tests
./gradlew testDebugUnitTest

# Build Debug APK
./gradlew assembleDebug

# Build Release APK
./gradlew assembleRelease
```

### 📱 iOS (Mobile — macOS + Xcode 16+)

**Prerequisites:** macOS with Xcode 16+ (iOS 17+ SDK, Swift 6) and [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`).

```bash
cd LabMate/mobile/ios
cp Config/Local.xcconfig.example Config/Local.xcconfig

# Generate Xcode project & open in Xcode
xcodegen generate
open LabMate.xcodeproj

# Command-line simulator build
xcodebuild -project LabMate.xcodeproj \
  -scheme LabMate \
  -destination 'platform=iOS Simulator,name=iPhone 16' \
  build

# SwiftPM native core & unit tests
swift build --target LabMateNativeCore
swift test
```

---

## 📦 Downloads & Releases

Pre-built packages for **Linux** (`.tar.gz`), **macOS** (`.app.zip`), **Windows** (`.zip` & Inno Setup `.exe`), **Android** (`.apk`), and **iOS Simulator** (`.app.zip`) are built automatically via GitHub Actions ([`release.yml`](.github/workflows/release.yml)):

- **Latest Release (`v0.10`):** Download ready-to-run binaries from **[GitHub Releases — v0.10](https://github.com/Bertan-Y/LabMate/releases/tag/v0.10)** (all releases: [GitHub Releases](https://github.com/Bertan-Y/LabMate/releases)).
- **Manual / On-Demand Builds:** Trigger **Actions → Multi-Platform Release & Packaging → Run workflow** to generate downloadable artifacts without creating a tag.
- **Publish a New Release (Maintainers):**
  ```bash
  git tag -a v0.10 -m "LabMate v0.10"
  git push origin v0.10
  ```
  Pushing any `v*` tag automatically builds all 5 platforms in parallel and attaches the packages to a new GitHub Release with generated release notes.

> [!IMPORTANT]
> **Zero-Secret & Offline-First Release Packages**  
> All pre-built packages published under GitHub Releases (`v0.10`) are compiled with **zero embedded secrets** for security and privacy. They work **100% offline out of the box** — no account, API key, or internet connection is required for local ELN, SOP, Inventory, LaTeX, calculators, or local backups.
>
> **Want online Google Drive backup & cross-device sync?** Create your own free Google Drive API credentials in 4 steps below:

#### Step-by-Step: Creating Your Own Google Drive API Credentials (Free)

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create a new project (e.g., `LabMate`).
2. Go to **APIs & Services → Library**, search for **Google Drive API**, and click **Enable**.
3. Go to **APIs & Services → OAuth consent screen → External**, complete the app name/email fields, and add your own Gmail address under **Test users**.
4. Go to **APIs & Services → Credentials → Create Credentials → OAuth client ID**:
   - **Desktop (Windows / macOS / Linux):** Select **Desktop app** → Download the JSON file → rename it to `credentials.json`.
   - **Android:** Select **Android** (Package name: `com.labmate.app` + your SHA-1 fingerprint from `./gradlew signingReport`).
   - **iOS:** Select **iOS** (Bundle ID: `com.labmate.app`).

#### Where to Place `credentials.json` / Client ID (By Platform)

| Platform / Package | Exact Location |
|---|---|
| **Windows (`.exe` installer)** | Next to `LabMate.exe` (default: `%LOCALAPPDATA%\Programs\LabMate\credentials.json`) |
| **Windows (Portable `.zip`)** | Next to `LabMate.exe` in the extracted folder (`LabMate\credentials.json`) |
| **Linux (`.tar.gz`)** | Next to `LabMate` in the extracted folder (`LabMate/credentials.json`) |
| **macOS (`.app`)** | `LabMate.app/Contents/MacOS/credentials.json` (or in the same folder as `LabMate.app`) |
| **Android (Source Build)** | `mobile/android/local.properties` → `labmate.oauth.clientId=YOUR_CLIENT_ID` |
| **iOS** | In-app **Settings → Google Drive OAuth Client ID** (stored securely in device Keychain) |

> **Security Note:** On your first Google Drive sign-in, LabMate automatically creates `token.json` locally (with `0o600` permissions on POSIX). **Never share `credentials.json` or `token.json` with anyone or upload them to public repositories.**

---

## 📜 License & Commercial Use

LabMate is distributed under the **PolyForm Noncommercial License 1.0.0** ([`LICENSE`](LICENSE), SPDX: `PolyForm-Noncommercial-1.0.0`).

- ✅ **Allowed (Free):** Personal use, educational use, academic research, university laboratories, non-profit research, studying, modifying, and sharing non-commercial derivatives.
- ❌ **Prohibited:** **Commercial use, commercial modification, commercial SaaS hosting, or commercial redistribution** is strictly prohibited without a separate commercial license from the copyright holder (**Bertan Yurteri**).

For commercial licensing inquiries, institutional enterprise agreements, or partnership requests, please open a discussion or reach out via the repository owner's GitHub profile: **[Bertan-Y](https://github.com/Bertan-Y)**.

---

<p align="center">
  Built with care for open scientific research by <strong>Bertan Yurteri</strong>.
</p>
