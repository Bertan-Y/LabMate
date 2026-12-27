# LabMate v0.9 Modüler Geçiş Haritası — `0.8.2/app0.8.2.py`

**Kaynak:** `0.8.2/app0.8.2.py` (12.795 satır, 74 üst düzey class/def, 80 pyqtSlot)
**Karar dokümanı:** v0.9 `core/` + `ui/` + `import.py` + `app0.9.py` yapısı için.

---

## 1. Bölüm / Sınıf Satır Aralıkları

| Bölüm | Sınıf/Fonksiyon | Aralık |
|---|---|---|
| Boot/imports | SSL, sys.path, platform bayrakları, `_ICONS`, `_ico` | 1-115 |
| | `_lazy_ensure` | 109-150 |
| | `_check_pyaudio/_check_whisper/_check_argon2` | 148-190 |
| | Linux `PatchedQFileDialog` | 191-267 |
| | PyQt5 WebEngine + `FilteredWebEnginePage` | 269-282 |
| Web arka yüz | `WebBackend(QObject, ShareMixin)` — 80 metod, 76 pyqtSlot | **283-2457** |
| | ⚠️ Orta-dosya PyQt import bloğu | **2459-2475** |
| Dialog widget | `ModernMessageBox`, `ModernInputDialog`, `SmoothScrollHelper`, `AnimatedStackedWidget` | 2477-3104 |
| Tema | `ACCENT/DARK/LIGHT`, `build_style`, `get_style`, `set_theme` | 3106-3231 |
| Sistem sabitleri | `APP_NAME/APP_VERSION/DEV_NAME/DEV_MAIL/APP_PATH/PROJECTS_DIR` | 3233-3248 |
| Güvenlik/FS | `_sanitize_name`, `_safe_open`, `_secure_token_perms` + yol sabitleri | 3250-3317 |
| Ayar/Yükleyici | `_ensure_dirs`, `ayarlari_yukle/kaydet`, `yerel_projeleri_yukle`, `proje_yerel_kaydet` | 3318-3507 |
| UI fabrikaları | `make_btn/sep/label`, `InfoCard`, `ProjectCard` | 3509-3617 |
| Drive | `DRIVE_MEVCUT`, `PendingSyncQueue`, `DriveManager` | 3619-4270 |
| Audio/Whisper | `AudioRecorder`, `WhisperManager` | 4272-4349 |
| Diff/Metadata | yetim başlık 4351-4353, `DiffDialog`, `FileMetadataPanel` | 4354-4713 |
| Monitor/Onboarding | `ExternalAppMonitor`, `ThemePreviewCard`, `OnboardingWizard` | 4714-5169 |
| Diyaloglar | `BaseDialog`…`EmergencyDialog` (Ayarlar update UI 7609-7917 dahil) | 5170-7947 |
| Taşı | `MoveDialog` | 7948-7996 |
| Deney/Lab görsel | `LabTube/Bottle/Microplate`, `DeneyEkleDialog`, `DeneyDetayPanel` | 7997-8415 |
| Proje paneli | `ProjeDetayPanel` (80 metod) | 8416-10251 |
| Dosya yöneticisi | `DosyaYoneticisiDialog` | 10252-10634 |
| RAG | `RAGIndexerThread` (başlıksız) | 10636-10664 |
| Ana pencere | `BackgroundSyncManager`, `LabMateWindow` (52 metod) | 10666-12771 |
| Giriş noktası | `if __name__ == "__main__"` | 12773-12795 |

### Alt-bölümler (ilk planda atlananlar)
- 5879-6440: Yerel sürüm geçmişi (`LocalRevisionManager`, `DosyaGecmisiDialog`)
- 5391-5878: Yorum bileşenleri
- 6441-7219: Proje oluşturma/paylaşma diyalogları

---

## 2. Çapraz Bağımlılıklar (kritik)

- **`self.main_window`** → WebBackend: **431 referans** (`projeler` 62, `_active_pid` 49, `_proje_guncelle_sync` 46, `drive` 43, `ayarlar` 35...)
- **`self.app`** → Paneller/Diyaloglar: **268 referans** (`_proje_guncelle_sync` 55, `drive` 50, `audit_log_ekle` 48...)
- **`_CURRENT_THEME` / `get_style`**: tema global'ı, 25+ sınıf okur
- **`ayarlar`**: modül global'ı DEĞİL — `LabMateWindow.ayarlar` gerçek kayıt; v0.9'da `SettingsStore`/`AppContext`
- **Sinyal köprüsü:** `WebBackend.share_signals` → `_proje_update_requested`, `join_ready → _apply_joined_shared_project`
- **Ölü kod:** `labmate_ui.ChatPanel` import (@30), `self.app.engine` (@6819), `BackgroundSyncManager.trigger_scan` (çağrı yok)

---

## 3. Mevcut Ayrı Modüller (yön: app → modül)

| Modül | Import tipi | Not |
|---|---|---|
| labmate_engine | eager | |
| labmate_ui | eager | **ölü import** (ChatPanel kullanılmıyor) |
| assistant_ui | eager | |
| share | eager | ShareMixin WebBackend+LabMateWindow'da |
| encryption | lazy | |
| zero_trust | eager | |
| export_tools | eager | |
| git_manager, mali_core | lazy | |
| ui_utils | eager | 32× kullanım |
| update_manager | lazy | ⚠️ dosya adı bağımlılığı app0.8.2.py → app0.9.py güncellendi |
| latex_editor | lazy | zotero_connector, git_manager, table_importer kullanır |
| zotero_connector, table_importer | — | sadece latex_editor |

**Test bağımlılığı:** `tests/conftest.py`, `tests/test_lazy_loader.py` → `0.8.2/app0.8.2.py` yolu güncellendi.

---

## 4. Önerilen `core/` Dosya Listesi

İlke: `constants → theme/settings → ui_kit → alt sistemler → dialogs → panels → backend_web → window → main`

| Dosya | İçerik (kaynak aralık) |
|---|---|
| `core/boot.py` | 1-282: SSL, platform, lazy, patches, FilteredWebEnginePage |
| `core/constants.py` | 3233-3248 + 3303-3310: APP_* sabitleri |
| `core/theme.py` | 3106-3231 |
| `core/settings.py` | 3317-3387 + SettingsStore/AppContext |
| `core/fs_security.py` | 3250-3316 |
| `core/project_store.py` | 3388-3507 |
| `core/ui_kit.py` | 2936-3104 + 3509-3617 |
| `core/dialogs_common.py` | 2477-2937 + 5173-5191 |
| `core/drive.py` | 3619-4270 |
| `core/audio.py` | 4272-4349 |
| `core/metadata.py` | 4354-4713 |
| `core/monitor.py` | 4714-4815 |
| `core/onboarding.py` | 4817-5169 |
| `core/revisions.py` | 5879-6440 |
| `core/comments.py` | 5391-5878 + DosyaDetayDialog |
| `core/dialogs_project.py` | 6441-7219 |
| `core/dialogs_settings.py` | 7220-7947 |
| `core/dialogs_file.py` | 7948-7996 |
| `core/lab_widgets.py` | 7997-8071 |
| `core/panels_deney.py` | 8072-8415 |
| `core/panels_proje.py` | 8416-10251 |
| `core/file_manager.py` | 10252-10634 |
| `core/rag_thread.py` | 10636-10664 |
| `core/sync.py` | 10666-10751 |
| `core/backend_web.py` | 283-2457 |
| `core/window.py` | 10752-12771 |
| `core/main.py` | 12773-12795 (veya app0.9.py'ye ince) |

## 5. HTML Haritası (`index.html`)

| View | HTML | JS fonksiyonları |
|---|---|---|
| shell (head/nav/sidebar) | 1-168 | QWebChannel 2369-2408, switchView 2648 |
| dashboard | 169-277 | updateUI 2409, render 2411+ |
| files | 278-342 | renderProjectFiles 2695, download 3197 |
| envanter | 343-380 | renderEnvanter 2808, modallar 3395+ |
| prosedurler | 381-416 | 2858-3196 |
| lab-defteri | 417-453 | 3446-3710 |
| deneyler | 454-545 (+detail 1390+) | 4034-4470 |
| yapilacaklar | 481-545 | 3710-4033 |
| ornekler | 546-607 (+detail 871+) | 4471-4965 |
| ayarlar | 608-870 | 5318+, update 7800s |
| modallar/global | — | onboarding 4966, proje 5027, share 5049, tablo 5089, guide 5174, güvenlik 5318 |

## 6. Drive Senkron Bug (Faz 5.5 özeti)

1. Pull kapsam: sadece kendi kök (`_sync_all` 10932) — shared folder pull yok
2. Push clobber: etag yok (`projeyi_yukle_veya_guncelle` 3872-3903); web sync push-only (979)
3. `.enc`/`.json` yarışı: 3407-3446, 10963, 12623-12630
4. Yabancı dosya content pull yok: 10730-10731, 956-960
5. Eksik tetikleyiciler: proje açılışı, join sonrası, web pull

---

## 7. Uygulanan Durum (Faz 0–6 kapanış)

### 7.1 Giriş ve koruma

| Dosya | Rol |
|---|---|
| `app0.9.py` | 37 satır ince bootstrap; `update_manager.KORUNAN_DOSYALAR` içinde |
| `import.py` | Updatable sabitler/store (`_lazy_ensure`, `AYAR_DOSYASI`, `proje_yerel_kaydet` …) |
| `core/**`, `ui/**`, `latex/**` | Updatable; HTML/JS live-reload, Python restart |
| `0.8.2/` | `KORUNAN_KLASORLER` — legacy monolit referansı |
| `index.html` | Fallback (`html_loader` ui/ okunamazsa); runtime birincil kaynak `ui/` |

### 7.2 Uygulanan sözleşmeler

| Sözleşme | Durum | Konum |
|---|---|---|
| Cloud-only sync (işaretsiz AUTO indirme yok) | ✅ | `core/drive.py` `wants_local_copy`, `core/sync.py`, `core/panels_proje.py` open-gate |
| RAG otomatik eğitim varsayılan kapalı | ✅ | `import.py` `rag_otomatik_egitim: False` + `window.py`/`backend_web.py` guard |
| Format ikonları case-insensitive, local/shared aynı | ✅ | `ui/js/core.js` `getFileMeta`/`fileIconHtml`; `index.html` fallback senkron; `panels_proje._fmt_colors` |
| Drive SSL / keep-alive yarışı | ✅ | `folder_id` en son; `_api_lock`; timeout/SSL → `_reset_service` |
| Update: sadece `app0.9.py` korunur | ✅ | `update_manager.py` `KORUNAN_DOSYALAR` |
| Commit yok (kullanıcı istemedikçe) | ✅ | `git log d45b24a..HEAD` boş |
| GPU kademeli açılış (3 mod + crash fallback) | ✅ | `import.py` `GPU_MOD/GPU_MODLER/gpu_marker_yaz/gpu_temiz_cikis`; öncelik `LABMATE_GPU` env → `ayarlar.json["gpu_hizlandirma"]` → crash-marker (12 sa cooldown); `core/window.py` `gpu_wakeup_kur` (SIGTERM/SIGHUP → `set_wakeup_fd`+`QSocketNotifier`) + `aboutToQuit`; slot `gpu_hizlandirma` (`HATA:` sözleşmesi); UI `ui/views/ayarlar.html` |
| Resim: yerel `file://` + Drive `drive_id` bağlama + uzantı allowlist | ✅ | `core/backend_web.py` `ld_resim_url` / `upload_image_html` / `download_image_html` / `_ld_yol_izinli` / `_ld_bilinen_drive_idler`; UI `ui/js/lab-defteri.js` `ldOnizleme*` + `ldLightbox*` |

### 7.3 HTML birleştirme (`core/html_loader.py`)

- `ui/shell.html` + `ui/views/*.html` + `ui/js/*.js` → runtime `build_index_html()`
- Head: inline `<style>` (Inter + glass/neon/scrollbar) — `index.html` ile eşit
- `index.html` yalnızca fallback; asıl UI kaynağı `ui/`
- JS: `core.js` ilk, ardından sabit alfabetik sıra (`JS_ORDER`)

### 7.4 Testler (`tests/`)

| Dosya | Kapsam |
|---|---|
| `conftest.py` | `isolate_ayarlar` (gerçek `~/.local/share/LabMate/ayarlar.json` kirletilmez); `app_module` → `app0.9.py` (göreli path) |
| `test_web_backend*.py` | Patch hedefleri `core.backend_web.*` |
| `test_lazy_loader.py` | `_lazy_ensure`/`_installed_cache` → `import` modülü |
| `test_drive_sync.py` | Drive scan/pull/push, shared klasör |
| `test_drive_ssl.py` | SSL reset, lock serializasyonu, `folder_id` sırası |
| `test_cloud_only_sync.py` | İşaretsiz dosya indirilmez/pull edilmez |
| `test_foreign_paths.py` | Yabancı `C:\…` path temizliği |
| `test_rag_auto_train.py` | RAG guard |
| `test_update_manager_v09.py` / `test_update_flow.py` | Korumalı dosya + staged update |

**Son doğrulama (2026-09-27):** `pytest -q` → **495 passed**; `timeout --kill-after=5 8 app0.9.py` → EXIT=124, traceback yok (5/5); `build_index_html() == index.html` → True; `node tests/js_smoke.js` → EXIT 0.
*(Önceki turlar: 113 passed.)*

### 7.5 Bilinen sapmalar / Tech Debt

- `index.html` / `0.8.2/` başlangıçta salt-okunur varsayıldı; çalışma sırasında fallback senkronu ve ShareMixin taşıması için değiştirildi (referans ≠ baseline commit).
- `encryption.py` içinde `async def` + senkron `time.sleep` (Medium).
- İkon/renk haritası 4 kopya: `ui/js/core.js`, `index.html`, `panels_proje._fmt_colors`, `file_manager.FILE_ICONS` (içerik hizalandı; tek kaynak değil).
- Scope creep: `labmate windows/*` silinimi, `export_tools`/`zotero_connector`/`modern_latex_editor` düzenlemeleri Faz 0–6 tanımı dışı.
- `venv/`, `LabMate_Update_*.zip`, `l/` artık `.gitignore` içinde.
- **[CRITICAL, diff-dışı, açık]** `core/drive.py::sanitize_foreign_file_paths` mutlak yerel yolları aynen bırakır; `core/sync.py:53/148/155` bu yolla mevcut yerel dosyayı siler/ezer/Drive'a yükler (`~/.bashrc` vb.) → paylaşılan proje JSON'u üzerinden RCE zinciri. Ayrı öncelikli iş kalemi.
- `core/window.py` `LocalContentCanAccessRemoteUrls=True` + `--no-sandbox` (XSS'i dosya-oku+exfil'e çeviren amplifier; bilinçli).
- `core/dialogs_settings.py` Qt `AyarlarDialog` GPU kartı üretimde çağrılmıyor (yalnız test) → çift UI/tech-debt; asıl yüzey `ui/views/ayarlar.html`.
- `upload_image_html` hâlâ senkron `QFileDialog` (ana thread); 24 modal overlay'de `backdrop-blur` kaldı (yalnız 5'i sadeleştirildi).

