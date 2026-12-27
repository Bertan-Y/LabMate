# Security Policy / Güvenlik Politikası

[🇹🇷 Türkçe bölüm aşağıdadır](#-güvenlik-politikası-türkçe)

---

## 🔒 Security Policy (English)

### Zero-Trust Architecture Summary

LabMate is built with a **Zero-Trust, local-first security model** across Desktop, Android, and iOS:

- **No Bundled Secrets:** OAuth client credentials (`credentials.json`, `local.properties`), tokens (`token*.json`), release keystores (`*.jks`), and API keys are strictly excluded from version control and release artifacts.
- **Encrypted Credential Storage:**
  - **Desktop:** Darwin AI / LLM API keys and sensitive secrets are stored using OS Keyring (`SecretService` / `macOS Keychain` / `Windows Credential Locker`) with an **AES-256-GCM + Argon2id** encrypted vault (`~/.mali/labmate/ai_vault.enc`). OAuth tokens are written with `0o600` file permissions.
  - **Android:** Uses Android Keystore (`androidx.security:security-crypto`), Biometric authentication, and a C++ NDK native security core (`app/src/main/cpp`) for integrity checks and volatile memory zeroing.
  - **iOS:** Uses iOS Keychain, Face ID / Touch ID (`LocalAuthentication`), and a Swift 6 / C++ native core (`LabMateNativeCore`) with secure memory zeroing.
- **No Telemetry:** LabMate does not send telemetry, crash dumps, or laboratory data to any third-party server without explicit user action (such as user-configured Google Drive backup or user-selected LLM provider).

### Reporting a Vulnerability

If you discover a security vulnerability in LabMate:

1. **Do NOT open a public GitHub issue** with exploit details.
2. Use **GitHub Security Advisories** (Private Vulnerability Reporting) on this repository:
   - Navigate to the **Security** tab → **Advisories** → **Report a vulnerability**.
3. Include:
   - Affected platform(s) (Linux, macOS, Windows, Android, iOS) and version
   - Steps to reproduce or proof-of-concept
   - Potential impact and suggested remediation (if any)

We aim to acknowledge reports within **72 hours** and provide a coordinated disclosure timeline.

---

## 🔒 Güvenlik Politikası (Türkçe)

### Zero-Trust Mimari Özeti

LabMate, Masaüstü, Android ve iOS platformlarında **Zero-Trust (Sıfır Güven) ve yerel öncelikli (local-first)** bir güvenlik modeliyle geliştirilmiştir:

- **Gömülü Gizli Bilgi Yoktur:** OAuth istemci kimlik bilgileri (`credentials.json`, `local.properties`), oturum anahtarları (`token*.json`), imzalama depoları (`*.jks`) ve API anahtarları kaynak kod deposuna ve dağıtım paketlerine kesinlikle dahil edilmez.
- **Şifreli Anahtar Saklama:**
  - **Masaüstü:** Darwin AI / LLM API anahtarları ve hassas sırlar işletim sistemi anahtarlığında (`SecretService` / `macOS Keychain` / `Windows Credential Locker`) ve **AES-256-GCM + Argon2id** şifreli kasada (`~/.mali/labmate/ai_vault.enc`) tutulur. OAuth token dosyaları `0o600` izinle yazılır.
  - **Android:** Android Keystore (`androidx.security:security-crypto`), biyometrik doğrulama ve bütünlük kontrolü ile güvenli bellek sıfırlama sağlayan C++ NDK çekirdeği (`app/src/main/cpp`) kullanılır.
  - **iOS:** iOS Keychain, Face ID / Touch ID ve güvenli bellek sıfırlamalı Swift 6 / C++ çekirdeği (`LabMateNativeCore`) kullanılır.
- **Telemetri Yoktur:** LabMate, kullanıcının açıkça yapılandırdığı servisler (kendi Google Drive hesabı veya kendi LLM API anahtarı) dışında hiçbir üçüncü taraf sunucuya veri göndermez.

### Güvenlik Açığı Bildirimi

LabMate'de bir güvenlik açığı tespit ederseniz:

1. İstismar ayrıntılarını içeren **herkese açık bir GitHub Issue AÇMAYIN**.
2. Bu depodaki **GitHub Security Advisories** (Özel Güvenlik Açığı Bildirimi) özelliğini kullanın:
   - **Security** sekmesi → **Advisories** → **Report a vulnerability**.
3. Bildiriminizde şu bilgileri paylaşın:
   - Etkilenen platform(lar) (Linux, macOS, Windows, Android, iOS) ve sürüm
   - Yeniden üretme adımları veya kavram kanıtı (PoC)
   - Olası etki ve varsa çözüm önerisi

Bildirimlere **72 saat** içinde geri dönüş yapılması ve koordineli bir düzeltme takvimi paylaşılması hedeflenir.
