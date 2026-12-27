# Contributing to LabMate / LabMate'e Katkı Sağlama

[🇹🇷 Türkçe bölüm aşağıdadır](#-labmatee-katkı-sağlama-türkçe)

---

## 🤝 Contributing (English)

Thank you for your interest in contributing to **LabMate**! LabMate is a multi-platform laboratory and research management suite built for students, researchers, and academic labs.

### License Notice (PolyForm Noncommercial 1.0.0)

LabMate is licensed under the **PolyForm Noncommercial License 1.0.0** ([`LICENSE`](LICENSE)).

- **Permitted:** Personal, educational, academic, and non-commercial research use, modification, and redistribution.
- **Not Permitted:** Commercial use, commercial modification, or commercial redistribution without a separate commercial license from the copyright holder.
- By submitting a Pull Request, you agree that your contribution will be licensed under the same **PolyForm Noncommercial License 1.0.0** terms.

### How to Contribute

1. **Fork** the repository and create a feature branch from `main`:
   ```bash
   git checkout -b feat/your-feature-name
   ```
2. **Never commit secrets or local config files:**
   - Do not commit `credentials.json`, `token*.json`, `ayarlar.json`, `local.properties`, `keystore.properties`, `*.jks`, `Local.xcconfig`, or `.env*`.
3. **Run tests before opening a PR:**
   - **Desktop:**
     ```bash
     cd desktop
     QT_QPA_PLATFORM=offscreen pytest tests/ -q
     ```
   - **Android:**
     ```bash
     cd mobile/android
     ./gradlew testDebugUnitTest
     ```
   - **iOS (macOS):**
     ```bash
     cd mobile/ios
     swift test
     ```
4. **Open a Pull Request** using the provided PR template, clearly describing what changed and how it was verified.

---

## 🤝 LabMate'e Katkı Sağlama (Türkçe)

**LabMate**'e katkı sağlama ilginiz için teşekkür ederiz! LabMate; öğrenciler, araştırmacılar ve akademik laboratuvarlar için geliştirilmiş çok platformlu bir laboratuvar ve araştırma yönetim platformudur.

### Lisans Notu (PolyForm Noncommercial 1.0.0)

LabMate, **PolyForm Noncommercial License 1.0.0** ([`LICENSE`](LICENSE)) ile lisanslanmıştır.

- **İzin Verilen:** Kişisel, eğitsel, akademik ve ticari olmayan araştırma amaçlı kullanım, geliştirme ve paylaşım.
- **Yasak Olan:** Telif hakkı sahibinden ayrı bir ticari lisans alınmaksızın ticari kullanım, ticari amaçlı değiştirme veya ticari yeniden dağıtım.
- Bir Pull Request göndererek katkınızın aynı **PolyForm Noncommercial License 1.0.0** koşulları altında lisanslanacağını kabul etmiş olursunuz.

### Nasıl Katkı Sağlayabilirsiniz?

1. Depoyu **Fork** edin ve `main` dalından yeni bir dal oluşturun:
   ```bash
   git checkout -b feat/ozellik-adi
   ```
2. **Asla gizli bilgi veya yerel yapılandırma dosyası eklemeyin:**
   - `credentials.json`, `token*.json`, `ayarlar.json`, `local.properties`, `keystore.properties`, `*.jks`, `Local.xcconfig` veya `.env*` dosyalarını commit etmeyin.
3. **PR açmadan önce ilgili platform testlerini çalıştırın:**
   - **Masaüstü:** `cd desktop && QT_QPA_PLATFORM=offscreen pytest tests/ -q`
   - **Android:** `cd mobile/android && ./gradlew testDebugUnitTest`
   - **iOS (macOS):** `cd mobile/ios && swift test`
4. Değişiklikleri ve doğrulama adımlarını açıklayarak **Pull Request** şablonu üzerinden PR açın.
