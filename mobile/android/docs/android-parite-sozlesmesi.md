# LabMate — Android Parite Sözleşmesi (Faz 0)

> **Belge:** `docs/android-parite-sozlesmesi.md`
> **Tarih:** 30 Eylül 2026
> **Durum:** Faz-0 teslimatı — kod yazılmadı, yalnızca sözleşmedir.
> **Diller:** Masaüstü = Python 3.12 / PyQt5 / QWebEngine · Android = Kotlin / Jetpack Compose / Gson 2.11
>
> **Kural:** Bu belgedeki **her iddia `dosya:satır` ile kanıtlanmıştır**. Kanıtsız iddia geçersizdir.
> Masaüstü kaynağı **salt okunurdur** (`LabMate_Projesi/`), Android hedefidir (`labmateandroid/`).

---

## §0 Kapsam, Kararlar, Kaynaklar

### §0.1 Amaç

LabMate masaüstü sürümü ile Android sürümü aynı **proje JSON'unu** paylaşır
(`LM_Project_<pid>.json` → Google Drive). Bu belge, paylaşılan veri sözleşmesini
tek bir kaynaktan tanımlar; Android tarafındaki her değişiklik önce buraya uymak
zorundadır.

Amaç **birebir kod kopyalaması** değil; *semantik parite*tir:

1. Aynı alan adları ya da belgelenmiş bir köprü.
2. Bir platformun yazdığı JSON, diğer platformda **sessiz veri kaybı** olmadan okunup geri yazılabilir.
3. Fark kasıtlı ise bu belgede **bilinçli fark** olarak kayıtlıdır.

### §0.2 Zorunlu kararlar

| # | Karar | Gerekçe | Mevcut durum (kanıt) |
|---|---|---|---|
| **K-1** | **OAuth2 + Google API REST** kullanılacak; Drive veri yolu Play Services *Drive* API'sine bağlanmayacak. | Play Services Drive SDK'sı emekliye ayrıldı; REST (`google-api-services-drive`) sürdürülebilir ve test edilebilir. | Uyumlu: `DriveManager.kt:28-34` → `Drive.Builder(NetHttpTransport(), GsonFactory(), credential)` = saf REST. **Açık nokta:** giriş hâlâ `play-services-auth` (`app/build.gradle.kts:83`) ve `GoogleSignInAccount` (`DriveManager.kt:3-23`) üzerinden — bkz. §9-B3. |
| **K-2** | **Düz (plain) JSON** ana formattır; şifreleme opsiyonel katmandır. | Her iki platform da önce düz JSON okuyabilmeli; şifreli sürüm opsiyonel bir dış kabuktur. | Uyumlu: `LabMateRepository.kt:155-176` (`tempFile.writeText`) düz yazar; okuma `ProjectFileLoader.kt:43-88` (A: Argon2id/EncryptedFile → B: eski sabit anahtar → C: düz JSON) önce şifreli dener, düz JSON'a düşer. Masaüstü: `import.py:687-690` düz / `:691-695` parola-şifreli (`.json` içinde metin) / `:696-720` PMK-şifreli (`.json.enc` binary). |
| **K-3** | **Yalnız istenen kapsam**: Drive için en az yetki (`drive.file`) — bkz. §5.1. | Az yetki ilkesi. | **KARŞILANMIYOR (kasıtlı fark)**: Android `DriveScopes.DRIVE_FILE` (`DriveManager.kt:24`) = `.../auth/drive.file`; masaüstü `SCOPES = ["https://www.googleapis.com/auth/drive"]` (`core/drive.py:460`) = tam yetki. Ayrıntı §5.1 + §9-B1. |
| **K-4** | Alan adı kaynağı **her zaman masaüstü kodudur**. Android model adları köprüdür, kaynak değildir. | Veri masada üretilir; Android ikincil okuyucudur. | İhlal tespit edildi → §3.1 köprü tablosu. |
| **K-5** | **Bilinmeyen alan koruması zorunludur** (§2). | Alan seti iki platformda farklı büyür; yeni alan eklemek veri kaybına yol açmamalı. | Kısmen var: `Models.kt:388-424` (yalnız proje kökü + `dosyalar[]`) → §2.3 boşluklar. |

### §0.3 Kaynaklar (salt okunur)

**Masaüstü** — `/home/bertanyurteri/python projeler/vibe coding app/LabMate_Projesi/`

| Kaynak | Rol |
|---|---|
| `core/drive.py` (1285 satır) | Drive senkron çekirdeği: scope, dosya adı, birleştirme, yol kuralları, kilitleme, sorgular |
| `core/backend_web.py` (4050 satır) | Web/Qt yuvaları: dosya girdisi üretimi, dosya açma, envanter slotları, görev/prosedür kaydı |
| `core/envanter_store.py` (631 satır) | Envanter sözleşmesinin tam kaynağı |
| `import.py` | Sistem sabitleri + yerel proje okuma/yazma |
| `core/window.py` | `_proje_guncelle_sync` / `_flush_local_saves` / `audit_log_ekle` |
| `core/file_manager.py`, `core/dialogs_project.py`, `core/panels_proje.py`, `core/panels_deney.py`, `core/uyeler.py`, `share.py`, `export_tools.py` | Alt şema üreticileri |
| `2026-09-26_windows-gorev-xss-port.md` | §2/§3 yeni-değişen dosya listesi, §6 veri uyumluluğu, §9 Drive görev paylaşımı, §10 prosedür kopyalama, §11.6 takip |
| `cross-platform.md` | §Yeni dosyalar (`:27`) · §Değişen dosyalar (`:36`) · §Windows'a özel (`:40`) · §Drive paylaşımı (`:48`) · 2026-09-19 tablosu (`:74-91`) |
| `progress.md`, `docs/v09-module-map.md` | Mimari referans |

**Android** — `/home/bertanyurteri/python projeler/vibe coding app/Mobil_Uygulamalar/labmateandroid/`

`data/Models.kt`, `data/LabMateRepository.kt`, `data/ProjectFileLoader.kt`,
`logic/DriveManager.kt`, `logic/SecureDriveWrapper.kt`, `logic/EncryptionManager.kt`,
`logic/MasterKeyManager.kt`, `ui/viewmodel/LabMateViewModel.kt`,
`ui/screens/EditorScreen.kt`, `ui/components/FileTab.kt`, `PROGRESS_ANDROID.md`.

### §0.4 Terminoloji

| Terim | Anlam |
|---|---|
| **Proje JSON'u** | `LM_Project_<pid>.json` / `.json.enc` — paylaşılan üst düzey belge |
| **Dosya girdisi** | `dosyalar[]` içindeki tek bir `file`/`folder` kaydı |
| **Kaynak** | Masaüstü kodunun yazdığı biçim (tek doğruluk kaynağı) |
| **Köprü** | Android'in farklı adla okuduğu alan |
| **Bilinmeyen alan** | Okuyucunun modelinde tanımlı olmayan, ama geri yazılması gereken JSON anahtarı |
| **Bilinçli fark** | Bu belgede gerekçesiyle kayıtlı, kasıtlı uyumsuzluk |

---

## §1 K1–K7 Kanıtları

Yedi parite iddiası, her biri iki yönlü kod kanıtıyla sınandı.

| # | İddia | Kaynak | Sonuç |
|---|---|---|---|
| **K1** | Proje dosyası adı ve tarama deseni iki platformda aynıdır. | Masa: `core/drive.py:804` `f"LM_Project_{p['id']}.json"`; `import.py` (`LM_Project_*.json` + `LM_Project_*.json.enc`, `yerel_projeleri_yukle`) · Android: `LabMateRepository.kt:58-60` `name.startsWith("LM_Project_") && name.endsWith(".json")`, `:291` | ✅ **UYUMLU** — desen aynı. **Kısmi fark:** masaüstü `.json.enc` adaylarını da tarar (`import.py:594-612`), Android `.json` **yalnız** → §6.3. |
| **K2** | Üst düzey alan adları birebir aynıdır. | Masa: `core/backend_web.py:2782-2784` (`lab_defteri`, `prosedur_listesi`) · Android: `Models.kt:20-21` (`@SerializedName("lab_defteri"/"prosedur_listesi", alternate=[eski])`) | ✅ **UYUMLU (Faz 18)** — köprü uygulandı: masaüstü anahtarı birincil, eski Android anahtarları `alternate` ile okunur; yazım çift anahtarı `DesktopBridge.kt:92-163`. `islem_gecmisi`↔`logs` tip uyuşmazlığı bilinçli fark; **FD-1-revize (Faz 19)** ile `islem_gecmisi` artık ortak yazım alanı — §4.6. |
| **K3** | Görev (`todo_list[]`) girdi şeması aynıdır. | Masa: `core/backend_web.py:2671-2707` + `core/panels_proje.py:311-316` → `{id, task, desc, due_date, reminders, assigned_to[], completed, completed_by, notified, updated_at}` · Android: `Models.kt:69-90` + `DesktopBridge.kt:92-126` | ✅ **UYUMLU (Faz 18)** — `desc`↔`description` ve `completed`↔`done` çift anahtar (`Models.kt:75-76`), `assigned_to[]`↔`assignee` liste↔metin köprüsü (`Models.kt:293-300`, `DesktopBridge.kt:110-124`); `notified`/`updated_at` extras'tan korunur. §2.4/§4.1. |
| **K4** | Dosya girdisi alanları aynıdır. | Masa: `core/file_manager.py:359-371` → `{id,type,name,path,parent,last_opened_at,access_count,storage_policy,is_evicted, metadata{uploaded_by,device_type,uploaded_at,last_modified_by,tags,references,comments}}` · Android: `Models.kt:152-172` → 20 üst-sayı alan (`uploaded_by`, `uploaded_date`, `last_edited_by`, `last_edited_date`, `versions`, `activities`, `comments`, `tags`, `related_file_ids`, `experiment_setup`, …) | ⚠️ **KISMİ** — `metadata` alt-nesnesi bilinmeyen alan olarak korunuyor (`Models.kt:395-400` dosya kapsamı), ama Android yazarken masaüstünde olmayan 4 alanı **ekliyor**. §3.2. |
| **K5** | Envanter aynı yerde tutulur. | Masa: ayrı dosyalar `ENV_ROOT/lab/envanter.json` + `ENV_ROOT/projeler/<pid>/envanter.json` (`core/envanter_store.py:155`, `:25-30`) · Android: **aynı düzen** `filesDir/envanter/lab/envanter.json` + `filesDir/envanter/projeler/<pid>/envanter.json` (`InventoryStore.kt:30-35,208`) | ✅ **UYUMLU (Faz 20, FD-2)** — yapısal fark kapatıldı: konum/kök/şema/yazım parite; hedef eşleşmesi `envanter_paylasim` üzerinden Drive'a taşındı. Kalan bilinçli farklar §4.7'de. |
| **K6** | Drive senkron davranışı aynıdır. | Masa: tam yetki (`core/drive.py:460`), `LabMate_Projects` (`:461`), hedef `shared_drive_folder_id \|\| folder_id` (`:807`), 5 sn debounce push + 60 sn pull (`2026-09-26_...md:211-219`) · Android: `drive.file` (`DriveManager.kt:24`), `LabMate_Projects` (`:20`), hedef **yok** (`:48-51` → Drive kökü), debounce/pull **yok** | ❌ **UYUMSUZ** — 4 ayrı sapma. §5. |
| **K7** | Şifreleme ve yazım biçimi aynıdır. | Şifreleme: Argon2id (t=3, m=16384 KB, p=1, 32 B) + AES-256-GCM, `[16B salt][12B nonce][cipher+tag]` base64 → `encryption.py:67-108` ↔ `MasterKeyManager.kt:23-43` + `EncryptionManager.kt:70-97` (masaüstü docstring'i "Android uyumlu") · Yazım biçimi: `import.py:679` / `window.py:2370` / `drive.py:830` ↔ `LabMateRepository.kt:161` | ⚠️ **KISMİ** — şifreleme **UYUMLU**, yazım biçimi **FARKLI** (indent=4 ↔ COMPACT ↔ tek satır). §6.4. |

**Özet (7 madde):** 4 ✅ uyumlu (K1, K2*, K3*, K5* — *Faz 18/20 köprüsü) · 1 ⚠️ kısmi (K4) · 1 ❌ uyumsuz (K6) · 1 ⚠️ kısmi (K7 — şifreleme uyumlu, yazım biçimi farklı).

---

## §2 JSON Round-Trip ve Bilinmeyen Alan Koruması

### §2.1 Kural (zorunlu)

Bir platformda yazılmış bir proje JSON'u, diğer platformda **açıldıktan sonra tekrar
yazıldığında**, o platformun modelinde tanımlı olmayan **tüm** anahtarlar aynen korunmalıdır.

Kural iki biçimde uygulanabilir:

- **(a) Gson native** — bilinmeyen alanlar için `@JsonAnySetter` / `@JsonAnyGetter`.
- **(b) Ham JSON birleştirme** — okumada ham `JsonObject`'dan bilinmeyen anahtarları çekip yazmada geri ekleme.

Android **(b)** kullanıyor ve bu yeterli bir stratejidir. Ancak kapsamı dar → §2.3.

### §2.2 Mevcut mekanizma (kanıt)

```
Models.kt:368-386   knownJsonKeys(type)         → sınıf alan adları kümesi (SerializedName + alternate)
Models.kt:413-421   captureInto(...)            → bilinmeyen anahtarları JsonExtras'a kaydeder
Models.kt:388-401   captureUnknownFields(...)   → YALNIZ proje kökü + dosyalar[]
Models.kt:403-411   mergeUnknownFields(...)     → yazmada geri ekler (yalnız kök + dosyalar[])
Models.kt:332-364   JsonExtras                  → bellek içi ConcurrentHashMap (süreç yaşam döngüsü)
Models.kt:423-428   addExtras(...)              → "varsa ekleme" (`if (!target.has(key))`)
ProjectFileLoader.kt:137-141                    → parse sonrası capture çağrısı
LabMateRepository.kt:161                        → saveSingleProject sırasında merge çağrısı
```

Ek anahtarlar ayrıca `ProjectFile.setExtra/getExtra` (`Models.kt:174-178`) ile tekil erişilebilir.

### §2.3 Kapsam boşlukları (kapatılacak)

`captureUnknownFields` yalnız **iki** yeri tarar:

| Kapsam | Korunuyor mu? | Sonuç |
|---|---|---|
| Proje kökü (`lab_defteri`, `prosedur_listesi`, `islem_gecmisi`, `uyeler`, `durum`, `son_guncelleme`, `arastirmacilar`, `deleted_todo_ids`, `_deleted_file_ids`, `shared_drive_folder_id`, `envanter_migrated`, `envanter_paylasim`, `generated_protocols`, `generated_abstracts`) | ✅ Evet | Android bunları **okumaz ama silmez** — masaüstü verisi sağ kalır. |
| `dosyalar[]` girdileri (masaüstü `metadata` alt-nesnesi) | ✅ Evet | `metadata` aynen geri yazılır. |
| **`todo_list[]` girdileri** | ❌ Hayır | `desc`, `completed`, `completed_by`, `assigned_to`, `notified`, `updated_at` **kaybolur**. |
| `lab_defteri[]`, `prosedur_listesi[]`, `deneyler[]`, `ornekler[]`, `islem_gecmisi[]`, `uyeler[]` girdileri | (n/a) | Kök anahtar bilinmediği için tüm liste zaten bilinmeyen alan → **dokunulmadan** korunur. |
| `envanter_paylasim{...}` içi | ✅ (kök üzerinden) | Korunur. |

> **Yapısal not:** `JsonExtras` **bellek içidir**; kalıcı değildir. Kalıcılık, her yüklemede
> yeniden `capture` edilmesinden gelir (`ProjectFileLoader.kt:140`). Bu, "proje hiç
> yüklenmeden yeni nesneyle yazma" senaryosunda ek anahtarların **düşmesine** yol açar.
> Kural: proje nesnesi **her zaman diskten yüklenmeli**, sıfırdan kurulmamalı.

### §2.4 En kritik veri kaybı: `todo_list[]`

`ProjectFileLoader.parseProjectJson` (`:136-142`) bilinmeyen anahtarları **yalnız kök ve
`dosyalar`** için çeker. `todo_list` bir **tanımlı** anahtar olduğu için girdileri
`TodoItem`'a parse edilir; `TodoItem`'ta olmayan masaüstü alanları Gson tarafından
**sessizce atılır** ve `mergeUnknownFields` onları geri getirmez.

| Masaüstü alanı (`core/backend_web.py:2683-2706`) | Android'de | Android yazımında |
|---|---|---|
| `task` | `TodoItem.task` (`Models.kt:67`) | ✅ korunur |
| `id` | `TodoItem.id` (`:36`) | ✅ korunur |
| `due_date` | `TodoItem.dueDate` (`:41`) | ✅ korunur |
| `reminders` (ISO tarih dizisi) | `TodoItem.reminders` (`:42`, `List<String>`) | ✅ tip uyumlu, içerik aynen geçer |
| **`desc`** | — (`description`) | ❌ **kaybolur** |
| **`completed`** (bool) | — (`done`) | ❌ **kaybolur → `done=false`** |
| **`completed_by`** | — | ❌ **kaybolur** |
| **`assigned_to`** (`List<String>`) | — (`assignee`, tekil `String`) | ❌ **kaybolur** |
| **`notified`** | — | ❌ **kaybolur** |
| **`updated_at`** (LWW zaman damgası) | — | ❌ **kaybolur → merge LWW kırılır** |

**Etki:** Android bir masaüstü projesini açıp kaydettiğinde görevlerin
**tamamlanma durumu ve ataması sıfırlanır**; `updated_at` düştüğü için sonraki
Drive birleştirmesinde masaüstündeki güncel değer **eski damgayla ezilebilir**.

**Zorunlu çözüm (§9-A1):** ya `TodoItem` alanlarını masaüstü adlarıyla **çift anahtar**
(`@SerializedName(value="desc", alternate=["description"])` gibi) tanımla, ya da
`captureUnknownFields` kapsamını `todo_list[]`, `lab_defteri[]`, `prosedur_listesi[]`,
`deneyler[]`, `ornekler[]`, `islem_gecmisi[]`, `uyeler[]` girdilerine genişlet.

### §2.5 Test kuralı

Her iki yönde de **semantik** round-trip testi zorunludur:

```
json  →  model  →  json'   →   json-parse(json')  ==  json-parse(json)
```

- **Doğru ölçüt:** JSON eşitliği (veya belgelenmiş alan birliliği).
- **Yanlış ölçüt:** byte eşitliği (indent ve trailing newline farkları kasıtlıdır → §6.4).
- Girdi: `app/src/test/resources/fixtures/*.json`.

---

## §3 Proje Şeması ve Dosya Girdisi Alan Matrisi

**Durum sütunu:** `VAR` = Android'de tanımlı ve eşleşiyor · `KÖPRÜ` = farklı ad/tip, köprü gerekli · `EKLE` = Android'de yok, eklenmeli · `YOK` = Android'de olmalı ama yok (kasıtlı veya ihmal) · `BİLİNMEYEN` = Android modelinde yok, bilinmeyen alan olarak korunuyor (işlevsel boşluk).

### §3.1 Proje kökü — alan matrisi

| Alan (kaynak = masaüstü) | Köken | Android (`Models.kt`) | Durum |
|---|---|---|---|
| `id` | `backend_web.py:2782` | `Project.id` `:13` | VAR |
| `ad` | `:2782` | `Project.ad` `:14` | VAR |
| `baslangic` (=`YYYY-MM-DD`) | `:2782` (`str(datetime.date.today())`) | `Project.baslangic` `:15` (varsayılan `dd.MM.yyyy HH:mm`) | **KÖPRÜ (format)** — mevcut değeri aynen taşır; **yeni proje** Android'de farklı format üretir. §9-A2. |
| `durum` | `backend_web.py:1299` | — | BİLİNMEYEN (korunur, görünmez) |
| `son_guncelleme` | `dialogs_project.py:1427` | — | BİLİNMEYEN (korunur, görünmez) |
| `arastirmacilar` (virgül-string) | `backend_web.py:2782` | — | BİLİNMEYEN (korunur) |
| `uyeler[] {ad,unvan,email,rol}` | `backend_web.py:2784`, `core/uyeler.py:97-116` | — | BİLİNMEYEN (korunur) · Android'in `ortaklar: List<String>` (`Models.kt:23`) ile **eşdeğer değil** |
| `dosyalar[]` | `backend_web.py:2783` | `Project.dosyalar` `:16` | VAR |
| `todo_list[]` | `:2783` | `Project.todoList` `:17` | VAR (ama girdi şeması §2.4) |
| `lab_defteri[]` | `:2783` | **`lab_notebook`** `:18` | **KÖPRÜ** — anahtar adı farklı |
| `prosedur_listesi[]` | `:2783` | **`procedures`** `:19` | **KÖPRÜ** — anahtar adı farklı |
| `islem_gecmisi[]` (audit, dict) | `window.py:756-788` | **`logs: List<String>`** `:22` + extras köprüsü | **FD-1-revize (Faz 19)** — `logs` ayrı kalır; Android `islem_gecmisi`'ne masaüstü formatında **yazar** (`logic/IslemGecmisi.kt`); bkz. §4.6 |
| `drive_id` | `:2783` | `Project.driveId` `:22` | VAR |
| `shared_drive_folder_id` | `drive.py:807` | — | BİLİNMEYEN (korunur) — §5.4 |
| `deleted_todo_ids[]` | `backend_web.py:2727`, `drive.py:136` | — | BİLİNMEYEN (korunur) — §7.1 |
| `_deleted_file_ids[]` | `drive.py:99` | — | BİLİNMEYEN (korunur) |
| `envanter_migrated` | `envanter_store.py:630` | — | BİLİNMEYEN (korunur) |
| `envanter_paylasim{lab_klasor_id,proje_klasor_id,envanter_kok_id}` | `backend_web.py:578`, `tests/test_env_paylasim.py:100-104` | — | BİLİNMEYEN (korunur) |
| `generated_protocols[]`, `generated_abstracts[]` | `export_tools.py:54-58`, `:222-224` | — | BİLİNMEYEN (korunur) |
| *(eklenen)* `sync_enabled` | — | `Project.syncEnabled` `:21` | Android-özel; masaüstü yok sayar |
| *(eklenen)* `ortaklar`, `samples`, `inventory`, `experiments`, `owner_email`, `is_encrypted` | — | `Models.kt:23,25,26,28,27,24` | Android-özel; masaüstü yok sayar |
| ~~`envanter`~~ | — | — | **YOK (kasıtlı)** — masaüstü startup'ta siler: `backend_web.py:34-44` |

### §3.2 Dosya girdisi — alan matrisi

Masaüstü kaynağı: `core/file_manager.py:359-371`, `core/backend_web.py:1483`,
`:1564-1567` (klasör), `:1583-1586`, `:1619-1623`, `:2934-2937`.
Android kaynağı: `Models.kt:152-172`.

| Alan | Masaüstü | Android | Durum |
|---|---|---|---|
| `id` | `file_manager.py:359` | `:153` | VAR |
| `type` (`file`\|`folder`) | `:360` | `:155` | VAR |
| `name` | `:361` | `:154` | VAR |
| `path` | `:361` | `:156` | VAR |
| `parent` | `:361` | `:158` | VAR |
| `drive_id` | senkron sırasında (`drive.py`) | `:157` | VAR |
| `last_opened_at` | `:362`, `backend_web.py:1483` | `:169` | VAR |
| `access_count` | `:362` | `:170` | VAR |
| `storage_policy` (`AUTO`\|`FORCE_LOCAL`\|`FORCE_CLOUD`) | `:362`, `sync.py:47,75,112` | `:171` | VAR |
| `is_evicted` | `:362`, `window.py:1079,2111,2532` | `:172` | VAR |
| **`metadata` alt-nesnesi** | `:363-371` | — | **BİLİNMEYEN → korunur** (`Models.kt:395-400`) |
| ↳ `metadata.uploaded_by` | `:364` | üst-sayı `uploaded_by` `:159` | **KÖPRÜ (konum farkı)** |
| ↳ `metadata.uploaded_at` (`%d.%m.%Y %H:%M`) | `:366` | üst-sayı `uploaded_date` (`dd.MM.yyyy HH:mm`) `:160` | **KÖPRÜ (ad + konum + format)** |
| ↳ `metadata.last_modified_by` | `:367` | üst-sayı `last_edited_by` `:161` | **KÖPRÜ (ad)** |
| ↳ `metadata.device_type` | `:365` | — | BİLİNMEYEN (korunur) |
| ↳ `metadata.tags[]` | `:368`, `backend_web.py:3949` | üst-sayı `tags` `:166` | **KÖPRÜ (çift yazım riski)** |
| ↳ `metadata.comments[] {author,text,date,status}` | `:370`, `backend_web.py:3863-3871` | üst-sayı `comments` `:165` (farklı `FileComment` şeması) | **KÖPRÜ (çift yazım riski)** |
| ↳ `metadata.references[]` | `:369` | — | BİLİNMEYEN (korunur) |
| ↳ `metadata.description` | `backend_web.py:3948` | — | BİLİNMEYEN (korunur) |
| **`last_edited_date`** | **yok** | `:162` | **EKLE (yalnız Android)** — masaüstü bunu yazmaz |
| **`versions[]`** | JSON'da **yok**; diskte `PROJECTS_DIR/<pid>/versions/<file_id>_v*.bin` (`backend_web.py:3394`) | `:163` (JSON içi `FileVersion` listesi) | **YAPI FARKI** — §6.5 |
| **`activities[]`** | JSON'da yok; `islem_gecmisi` (proje kökü) | `:164` | **YAPI FARKI** |
| **`related_file_ids[]`** | yok | `:167` | EKLE (yalnız Android) |
| **`experiment_setup`** | yok | `:168` | EKLE (yalnız Android) |

**Çıkarım (D-1):** Android bir masaüstü dosya girdisini okuyup yazdığında girdiye
`uploaded_by`, `uploaded_date`, `last_edited_by`, `last_edited_date`, `versions[]`,
`activities[]`, `comments[]`, `tags[]`, `related_file_ids[]`, `experiment_setup`
**10 yeni alan ekler**. Masaüstü bunları `.get()` ile okuduğu için **çökmez**, ama
desktop→Android→desktop round-trip'i girdiyi genişletir. Bu **kasıtlı kabul** edilmiştir
yeter ki `metadata` aynen geri gelsin (§2.2 — geliyor).

**Çıkarım (D-2):** `comments`/`tags` iki yerde bulunabilir (masaüstünde `metadata.altında`,
Android'de üst sâyıda). **Tek doğruluk kaynağı kararı gerekli** → §9-A3.

### §3.3 Ad köprü tablosu (K2 çözümü)

| Masaüstü anahtarı (kaynak) | Android anahtarı | Öneri |
|---|---|---|
| `lab_defteri` | `lab_notebook` | `@SerializedName(value = "lab_notebook", alternate = ["lab_defteri"])` |
| `prosedur_listesi` | `procedures` | `@SerializedName(value = "procedures", alternate = ["prosedur_listesi"])` |
| `islem_gecmisi` (List<dict>) | `logs` (List<String>) | **FD-1-revize** — `logs` ayrı alan; `islem_gecmisi` Android'in de yazdığı ortak audit alanı (`logic/IslemGecmisi.kt`); §4.6 |
| `uyeler` (List<dict>) | `ortaklar` (List<String>) | **Köprü YOK** — Android `ortaklar` yalnız ad/eposta listesidir |

> `alternate` kullanılmadan önce `knownJsonKeys` (`Models.kt:368-386`) zaten
> `alternate` anahtarlarını **bilinen** saydığı için bilinmeyen-alan yakalayıcı
> bu adları "bilinmeyen" olarak **görmez** → köprü + bilinmeyen-alan çakışması yoktur. ✅

---

## §4 Alt Şemalar

### §4.1 Görev (`todo_list[]`)

| Alan | Masaüstü | Android | Durum |
|---|---|---|---|
| `id` | `backend_web.py:2683` (`uuid4()[:12]`) | `Models.kt:66` (`UUID.randomUUID()`) | VAR (format serbest) |
| `task` | `:2677` | `:37` | VAR |
| `desc` | `:2681` | `description` `:38` | **KÖPRÜ** + veri kaybı (§2.4) |
| `completed` | `:2680` | `done` `:39` | **KÖPRÜ** + veri kaybı |
| `completed_by` | `:2681`, `:2705` | `completedBy` `Models.kt:77` | ✅ **EKLE** (Faz 5 — geçiş bazlı, bkz. §7.3) |
| `assigned_to` (`List<String>`, unvansız) | `:2682`, `_normalize_assigned_to` `:104-117` | `assignee` `Models.kt:74` + `assignedTo` `Models.kt:76` (`AssignedToListAdapter` String\|Array) | ✅ **KÖPRÜ (tip)** (Faz 5) |
| `notified` | `:2681` | — | **EKLE** |
| `updated_at` (`time.time()`) | `:2684`, `panels_proje.py:316,334` | — | **EKLE — LWW için zorunlu** |
| `due_date` | `backend_web.py:2699`, `panels_proje.py:311` | `:71` | VAR |
| `reminders` (`List<String>` ISO) | `:2683` | `:42` (`List<String>` "10m"/"1h") | VAR (tip) / **içerik biçimi farklı** → §9-A4 |
| `date` | yok | `:40` | Android-özel |
| `attached_procedures`, `attachments` | yok | `:43-44` | Android-özel |

**Unvan kuralları (G1–G6)** — `2026-09-26_windows-gorev-xss-port.md:24-30`:
- G3: **Depoda kimlik gerçek ad; `Ben` yalnızca görünümde.** Kaynak: `_normalize_assigned_to` (`backend_web.py:104-117`), `panels_proje.py` (`_gorev_adlari`).
- G4: `assigned_to`/`completed_by` kayıt anında normalize edilir (unvan temizle → `Ben`→gerçek ad → sıralı dedupe; alakasız tip → `[]`).
- G5: Unvan önek listesi **tek kaynak**: `core/uyeler.py::UNVAN_ON_EKLERI` ↔ `ui/js/core.js::AD_UNVAN_PREFIX` (21 öğe, byte-esit kilitli — `test_ui_js_smoke`).
- **Android karşılığı**: `logic/AssignNormalize.kt` + `ui/components/AtamaSecici.kt` (Faz 5) → §7.3.

### §4.2 Laboratuvar defteri (`lab_defteri[]`)

| Alan | Masaüstü | Android `NotebookEntry` (`Models.kt:78-91`) | Durum |
|---|---|---|---|
| `id` (uuid4) | `backend_web.py:2568` | — | **EKLE** |
| `tarih` (`%Y-%m-%d %H:%M:%S`) | `:2565`, `:1523` | `timestamp` (`dd.MM.yyyy HH:mm`) `:79` | **KÖPRÜ (ad + format)** |
| `icerik` | `:1521` (acil) · `:2550-2590` (normal, istemciden) | `note` `:80` | **KÖPRÜ** |
| `kimler` | `:1522` (acil) · `:2586` (varsayılan `"Sistem"`) | `yapanlar: List<String>` `:81` | **KÖPRÜ (ad + tip)** |
| `tur` (`"text"`) | `:1520` | — | BİLİNMEYEN |
| `undeletable` | `:1524`, silme kapısı `:2605` | — | **EKLE — silme kapısı için zorunlu** |
| `is_emergency` | `:1525`, `panels_proje.py` acil kayıt | `is_emergency` `:89` | VAR |
| `ekler[]` (JSON zarf `{path,drive_id,name,ext}`) | `backend_web.py:274-331` (`_ld_ekleri_yerellestir`) | `images: List<String>` `:82` | **KÖPRÜ (zarf ↔ düz yol)** |
| `original_tarih` | `:2576-2578` (geçici, silinir) | — | yazma kapısı |

### §4.3 Prosedür (`prosedur_listesi[]`)

| Alan | Masaüstü (`backend_web.py:2273-2311`, `tests/test_copy_prosedur.py:72-87`) | Android `Procedure` (`Models.kt:114-122`) | Durum |
|---|---|---|---|
| `ad` | `:2282` | `:116` | VAR |
| `icerik` (serbest metin) | `test_copy_prosedur.py:78` | `adimlar: String` | **KÖPRÜ** |
| `adimlar[] {baslik, icerik}` | `:81-84` | — (Android `protocol_steps[]` kullanır) | **KÖPRÜ (yapı)** |
| `malzemeler[] {name, amount, unit, env_id}` | `:79-80` | `malzemeler` (`Ingredient`) | VAR (alan adları doğrulanmalı) |
| `bagli_deney_id` | `:2284-2285` (kopyalamada **atılır**) | — | BİLİNMEYEN |
| `env_id` | `:77` (**korunur** — `2026-09-26_...md:240`) | — | BİLİNMEYEN |
| `son_guncelleme` | `:79` | — | BİLİNMEYEN |
| `updated_at` | `:86` | — | BİLİNMEYEN |
| `original_ad` | `:2288-2302` (geçici, silinir) | — | yazma kapısı |
| `protocol_steps[]`, `beklemeler[]` | yok | `:120,118` | Android-özel |
| `protocol_steps[].type = "MEASUREMENT"` + `measured_value`, `unit` (açıklama `description`) | yok | `ProcedureStep` (`Models.kt`) | **MEASUREMENT Android-özel adım tipi** — masaüstü bilmediği için bilinmeyen alan kuralı korunur |

### §4.4 Deney (`deneyler[]`)

| Alan | Masaüstü | Android `Experiment` (`Models.kt:53-62`) | Durum |
|---|---|---|---|
| `id`, `ad` | `backend_web.py:2626` | `:54-55` | VAR |
| `planlananBitis` (kamuflaçlı, `20.05.2026`) | `dialogs_project.py::DeneyEkleDialog.get_data` | `planlanan_bitis` `:57` | **KÖPRÜ (ad + format)** |
| `arastirmacilar[]` | aynı | `:59` | VAR |
| `duzenekler{siseler,tupler,plateler}` | `backend_web.py:2643-2644` | — | BİLİNMEYEN (korunur) |
| `bagli_ornekler[]` | `:2644` | `sample_ids` `:60` | **KÖPRÜ** |
| `prosedur_listesi[]` (deney-içi) | `panels_deney.py:252,259` | `procedure_ids` `:61` | **KÖPRÜ (yapı)** |
| `defter[] {tarih,kimler,icerik}` | `panels_deney.py:309` | — | BİLİNMEYEN |
| `baslangic_zamani`, `durum`, `setup_ids` | yok | `:56,58,62` | Android-özel |
| `ornek_kodlari{sampleId: kod}` | yok | `ornek_kodlari` (`Models.kt:71`) | Android-özel (deneye özel kod — İstek 14; bilinen alan, extras'a düşmez) |

### §4.5 Örnek (`ornekler[]`)

Kaynak: `dialogs_project.py:1025-1107` (`OrnekDialog.get_data`), `backend_web.py:1989-2019`.

`{id, ad, kod, tip, miktar(String!), birim, saklama_kosulu, lokasyon, ph, tuzluluk, sicaklik, oksijen, notlar, tarih}`

Android karşılığı `SampleMaster` (`Models.kt:438-465`): `{id, description, sample_code, location, date, collector, amount, initial_amount, current_amount, unit, storage_environment, type, needs_processing, process_note, measurements}`.

`sample_code` biçimi (İstek 14): **yeni kayıtlarda** 4 haneli `[A-Z0-9]` kısa kod
(`logic/OrnekKodUretici`, proje içi benzersiz; 4 hane doluysa 6 hane). Eski
`SMP-<UUID>` kodları dosyadan aynen okunur — göç yok, yalnız yeni kayıt kısa kod alır.

**Durum:** ❌ **UYUMSUZ** — neredeyse tamamı farklı ad/tip.
`ornekler` anahtarı Android'de **tanımlı değil** → kök bilinmeyen alan olarak korunur → **veri kaybı yok, işlevsellik boşluğu var**. Ayrıntı §9-A5.

### §4.6 İşlem geçmişi (`islem_gecmisi[]`) — hash zincirli audit

Kaynak: `core/window.py:756-788` (`audit_log_ekle`); hash zinciri `:767-772`.

```
{tarih, kim, action, target, detay, cihaz, previousHash, currentHash, isEmergency}
```

- `currentHash = sha256(tarih+action+kim+target+detay+previousHash+is_emergency)`
  (`window.py:771-772`) — `is_emergency` **Python bool** → f-string `"True"/"False"`.
- Zincir bozulursa **21 CFR Part 11** uyumu kırılır.
- Android `logs: List<String>` (`Models.kt:22`) ile **hiçbir alakası yoktur** (kalır).

> **⚠ FD-1 → FD-1-revize (Faz 19).** Önceki karar "iki ayrı sistem" idi; FD-1
> **revize edildi**: Android artık `islem_gecmisi`'ne **yazar** (aşağıda) ve denetim
> ekranı **iki kaynağı birleşik** gösterir. Yerel `.log.enc`/`.log.txt` dual-write
> zinciri 21 CFR gereği **korunur** (silinmez, bozulmaz).

**FD-1-revize kararı — yazım paritesi:**

| | Masaüstü (`window.py:756-788`) | Android (`logic/AuditLogger.kt` + `logic/IslemGecmisi.kt`) |
|---|---|---|
| `tarih` | `%d.%m.%Y %H:%M:%S` (`:764`) | aynı biçim (`dd.MM.yyyy HH:mm:ss`) |
| `kim` | `get_user_display_name()` (`:760`) | profil görünür adı (`SettingsManager.profilOku` → `displayName`), boşsa `Build.MODEL` (`AuditLogger.kt` `gorunurAd`) |
| `cihaz` | `"Bilgisayar"` (`:765`) | **`"Tablet"`** (`IslemGecmisi.CIHAZ_TABLET`) |
| `previousHash` | son `currentHash`, yoksa `"0000000000000000"` (`:767-769`) | birebir aynı (`IslemGecmisi.sonHash`) |
| `currentHash` | `sha256(tarih+action+kim+target+detay+previousHash+is_emergency)` (`:771-772`) | **birebir aynı girdi dizisi** (`IslemGecmisi.masaustuHash`); bool `"True"/"False"` (`pythonBool`) |
| Yazım yeri | `p["islem_gecmisi"].append(...)` | `Project` extras'ı (`JsonExtras.PROJECT`) → `islem_gecmisi` bilinmeyen-alan korumasıyla JSON'a yazılır (`saveSingleProject` → `mergeUnknownFields`) |
| Kalıcılık | `_proje_guncelle_sync` (`:788`) | `logAction` çağırıcıların `saveProject` akışı + `LabMateRepository.saveProject`/`addWellEntry` FD-1-revize yeniden-yazım koruması (logAction save'ten sonra çalıştığında boyut farkıyla tek ek `saveSingleProject`) |
| Yerel dosya | — | `audit_<id>.log.enc` + `.log.txt` (AES-GCM + JSONL) **korunur**; yerel zincir formülü bilinçli olarak ayrı kalır (`user = Build.MODEL`, bool `"true"/"false"`) → eski kayıtların doğrulaması bozulmaz |

**Okuma birleşimi (`logic/AuditMerge.kt` + `ui/screens/AuditLogScreen.kt`):**

- Kaynak 1: proje `islem_gecmisi` (masaüstü + Android-eklenenler).
- Kaynak 2: yerel `.log.enc/.txt` zinciri.
- Dedupe: aynı `currentHash` tek görünür; ayrıca aynı `(tarih, action, target, detay)`
  içerik-anaharı da eşleşme sayılır (aynı `logAction` çağrısı iki kaydı da üretir,
  `kim`/zincir farklı → hash farklıdır). Öncelik: `islem_gecmisi`.
- Sıralama: `tarih` (dd.MM.yyyy HH:mm:ss) parse edilerek **DESC**.
- Doğrulama: `islem_gecmisi` kayıtlarında yeniden-hesap + önceki `currentHash` ↔
  `previousHash` bağlantısı; bozuk kayıt **silinmez**, "⚠ doğrulanamıyor" rozeti alır.
- UI: `cihaz` sütunu "Bilgisayar"/"Tablet" ayrımı görünür.

**FD-1b — bilinen sapma (Drive merge):** Masaüstü `merge_project_data`
(`core/drive.py:182-224`) `islem_gecmisi`'ni **skaler/LWW** sayar (`:206-209`: base
kazanır, other yalnız boşsa doldurur) → **kayıp yalnız masaüstü kazanan tarafta
olur** (Android'in eklediği kayıtlar masaüstü tarafının birleşiminde düşebilir).
Android `DriveMerge.mergeProjectData` (`logic/DriveMerge.kt`) bunu **union** olarak
portlar: `MERGE_OZEL_ALANLAR`'a `islem_gecmisi` eklendi; girdi anahtarı
`currentHash` (yoksa `sha256(tarih+action+detay)`), dedupe by key, sıra korunur
(base önce, sadece diğer taraftaki kayıtlar sona). Böylece Android birleşimi iki
tarafın denetim kayıtlarını da korur. Masaüstü kodu değiştirilemez → sapma
**kayıtlı ve kasıtlıdır**.

**Kanıt dosya:satır özeti:** yazım `logic/AuditLogger.kt` (`logAction` §4 FD-1-revize
bloğu), `logic/IslemGecmisi.kt` (hash portu + `ekle`); birleşim `logic/AuditMerge.kt`
(`fromIslemGecmisi`/`fromYerel`/`union`), `ui/screens/AuditLogScreen.kt`; merge
`logic/DriveMerge.kt` (`islemGecmisiEntryKey`/`mergeIslemGecmisi`/`mergeProjectData`);
kalıcılık `data/LabMateRepository.kt` (`saveProject`, `addWellEntry`); testler
`logic/IslemGecmisiPariteTest.kt`, `logic/AuditMergeTest.kt`,
`logic/DriveMergeIslemGecmisiTest.kt`.


### §4.7 Envanter (FD-2 — Faz 20'de kapatıldı)

**Karar (A8 → (a)):** Android ayrı `envanter.json` dosyalarına geçti; eski
`Project.inventory` alanı emekli (migration, aşağıda). Hedef eşleşmesi
`envanter_paylasim` üzerinden Drive'a taşındı (`envanter_migrated` artık yazılmaz).

| | Masaüstü | Android (Faz 20) | Durum |
|---|---|---|---|
| Konum | `ENV_ROOT/lab/envanter.json`, `ENV_ROOT/projeler/<pid>/envanter.json` (`envanter_store.py:155`) | **Aynı düzen** `filesDir/envanter/<lab\|projeler/<pid>>/envanter.json` (`InventoryStore.kt:30-35,208`) | ✅ PARİTE |
| Kök | `BASE_DIR/envanter` → `%APPDATA%\LabMate\envanter` (NT) / `~/.local/share/LabMate/envanter` (`:25-30`) | `filesDir/envanter` (`InventoryStore.kt:82-89`) | ✅ PARİTE (kapsam içi aynı göreli düzen) |
| Şema | 16 alan, `ekle()` (`:420-437`) | 16 alan birebir aynı, `ekle()` (`InventoryStore.kt:528-569`; köprü tablosu `EnvanterSemaPariteTest.kt:31-35`) | ✅ PARİTE |
| Yazım | `{"kayitlar":[...]}`, `indent=2`, `allow_nan=False` (`:209-234`) | `{"kayitlar":[...]}`, `indent=2`, NaN/Inf → `IllegalArgumentException` (`InventoryStore.kt:264-281`) | ✅ PARİTE |
| Kapsam | `kapsam: "lab" \| "proje"` + `proje_ids[]` + `bagli_projeler[]` + `sahip` + `olusturma`/`guncelleme` | Aynı (`InventoryStore.kt:535-560`) | ✅ PARİTE |
| Drive hedefi | `<envanter_kok>/...` kendi ağaç + `envanter_paylasim` ref'leri (`backend_web.py:592-620`) | Aynı (`EnvanterDriveHedefleri.kt` + `LabMateRepository.kt:223-333`) | ✅ PARİTE |
| Birleştirme | `eid` union + `guncelleme`/`silindi` LWW (`backend_web.py:681-716`) | Aynı (`InventoryStore.kt:790-834`) | ✅ PARİTE |

**Alan köprüsü:** yok — dosya şeması masaüstüyle birebir aynı 16 alan; eski
`InventoryItem` köprüsü (`Models.kt` inventory) **emekli**.

**Drive hedef eşleşmesi (Faz 20, `EnvanterDriveHedefleri.kt`):**

| Kural | Kaynak (dosya:satır) |
|---|---|
| `envanter_paylasim` proje JSON koku extras'ından okunur (bilinmeyen alan) | `EnvanterDriveHedefleri.kt:61-88`, `LabMateRepository.kt:223-250` |
| `lab_klasor_id` → yerel `lab`; `proje_klasor_id` → yerel `<pid>` | `EnvanterDriveHedefleri.kt:99-114` (masa: `backend_web.py:608-620`) |
| `envanter_kok_id` **dosya parent'ı yapılmaz** — sadece kendi ağaç arama yedeği | `EnvanterDriveHedefleri.kt:96-97,120-121` (masa: `share.py:500-504`) |
| Push: önce kendi hedefler, sonra paylaşımlı; aynı klasöre ikinci yazım yok (`gorulen` dedup) | `EnvanterDriveHedefleri.kt:132-140` (masa: `backend_web.py:762-770`) |
| Pull: kendi ağaç kaynakları **hata yayar**; paylaşımlı kaynaklar tek tek try/catch | `LabMateRepository.kt:356-395` (masa: `:622-661`) |
| Dosya yok → indirme `null`; dosya var ama indirilemedi → `IllegalStateException` | `LabMateRepository.kt:420-425` (masa: `_env_drive_json_indir`) |
| İcerik kök anahtarı `kayitlar`; `kaynak` alanı yazılmaz | `InventoryStore.kt:312-` (masa: `:217-219`) |

**Kalan bilinçli farklar:**

| # | Fark | Gerekçe |
|---|---|---|
| D1 | Eski `Project.inventory` alanı projede kaldıysa **okunmaz**; `envanter_migrated` yok. | Masaüstü de `p.pop("envanter")` ile bırakıyor; çift kayıt riski yok. |
| D2 | Paylaşımlı projede `.enc` ref varsa (`.json` yok) ref **okunamaz** | Ref, `.enc` çözülmeden okunamaz (K6-1). |
| D3 | Paylaşımlı klasörün alt klasörleri (daha derin pid) listelenmez | Masaüstü de tek klasör seviyesi okur (`_env_remote_hedefleri`). |
| D4 | `drive.file` kapsamı paylaşımlı envanter klasörlerine erişimi reddedebilir | K-3 ↔ K6 çelişkisi (§9.3 B1); hedef klasörler `drive.file` ile de mevcut olabilir. |
| D5 | Çekme/yükleme hatası → yönler **bağımsız**; yalnız ikisi birden başarısızsa `offline=true` (masaüstü: çekme hatasında push iptal). | Mobil ağ kararsızlığı; kismi başarı kullanıcıya faydalı (`LabMateRepository.kt:157-221`). |
| D6 | Arka plan **periyodik** pull yok (masaüstü 60 sn); yalnız lokal değişimde 800 ms debounce push + manuel `esitleEnvanter()`. | Pil/veri tasarrufu; iş modeli "anlık senkron" değil. |

**Migration:** İlk senkron öncesi, projede eski `Project.inventory: []` varsa ve
`envanter_migrated` **yoksa**, proje id'li `projeler/<pid>/envanter.json` hedefine
**tek seferlik** taşınır ve `envanter_migrated=true` yazılır
(`InventoryStore.kt:705-768`, masa: `envanter_store.py:630-631`).

**Testler:** `logic/EnvanterSemaPariteTest.kt` (16↔16, yazım biçimi, NaN atomik),
`logic/EnvanterDriveHedefleriTest.kt` (hedef seçimi, dedup — saf),
`data/EnvanterDriveSyncTest.kt` (push/pull/LWW/tombstone/hata dayanıklılığı — sahte `DriveApi`),
`logic/InventoryStoreTest.kt` (16 alan byte-parite, GUNCELLE allowlist).

**Bu fixture'lar:** `desktop_envanter_lab.json` (4 kayıt, `µL`/`mL`/`mg`/`adet`),
`desktop_envanter_proje.json` (3 kayıt, `kapsam:"proje"`, `proje_ids:["a3f9c21b7e04"]`).

---

## §5 Kimlik Doğrulama ve Drive Sözleşmesi

### §5.1 Kapsam (scope)

| | Scope | Kaynak |
|---|---|---|
| Masaüstü | `https://www.googleapis.com/auth/drive` (tam) | `core/drive.py:460` |
| Android | `https://www.googleapis.com/auth/drive.file` (`DriveScopes.DRIVE_FILE`) | `DriveManager.kt:24` |

**Sonuç (K6-1):** ❌ UYUMSUZ. `drive.file` yalnızca **bu uygulama tarafından
yaratılmış** dosyaları görür.

- Masaüstünde yaratılmış bir `LM_Project_*.json` Android'den **görünmez ve okunamaz**.
- Klasör araması `DriveManager.kt:103` (`name = 'LabMate_Projects' ...`) masada yaratılmış
  klasörü **bulamaz**.
- Ortak proje senkronu **çalışmaz**.

**Karar (§9-B1):** K-3 "yalnız istenen kapsam" ilkesi ile K6 gerçeği çelişiyor.
Çözüm seçenekleri: (a) Android'de `drive` kapsamına geç (masayla eşit, az yetki ilkesinden
vazgeç), (b) proje dosyalarını `appDataFolder`'a taşı (iki platform da paylaşır ama
kullanıcı görünmez), (c) masaüstünü `drive.file`'a çek (imkânsız — masaüstü mevcut
kullanıcı dosyalarını görmeli).

### §5.2 Klasör düzeni ve adlandırma

| Öğe | Masaüstü | Android | Durum |
|---|---|---|---|
| Kök klasör adı | `FOLDER = "LabMate_Projects"` (`drive.py:461`) | `rootFolderName = "LabMate_Projects"` (`DriveManager.kt:20`) | ✅ VAR |
| Proje JSON adı | `LM_Project_<pid>.json` (`drive.py:804`) | `LM_Project_<pid>.json` (`LabMateRepository.kt:156,291`) | ✅ VAR |
| Yükleme hedefi | `p.get("shared_drive_folder_id") or self.folder_id` (`drive.py:807`) | `driveFolderId=null` → **Drive kökü** (`DriveManager.kt:48-51`) | ❌ **UYUMSUZ (K6-2)** |
| Kilif dosyası | `~<ad>.lock` (`drive.py:1168-1210`, üretim: `window.py:1458`, `backend_web.py:3993`, `file_manager.py:215`, `panels_proje.py:1377,1513`) | `~$fileName.lock` (`DriveManager.kt:128`) | ✅ VAR |
| Sorgu kaçış güvenliği | — | `'` ve `\` temizliği (`DriveManager.kt:102,130,149`) | ✅ Android'de var (HIGH-03) |

### §5.3 Sorgular

| İş | Masaüstü | Android |
|---|---|---|
| Kök klasör bul | `drive.py` (`_drive_folder_bul`) | `DriveManager.kt:103` `name = '...' and mimeType = 'application/vnd.google-apps.folder' and trashed = false` |
| Proje JSON listesi | `drive.py:978` `name contains 'LM_Project_' and mimeType='application/json' and trashed=false` | **yok** |
| Tekil proje JSON | `drive.py:1015` (tekil sorgu) → `json.loads :1038` | **yok** (`findFileByName` genel, `:145-164`) |
| Kilif kontrolü | `get_active_locks` `drive.py:1257-1284` (sorgu `:1264`) | `isFileLockedOnDrive` `DriveManager.kt:125-140` |

### §5.4 Senkron akışları

| | Masaüstü | Android |
|---|---|---|
| **Push** | 5 sn debounce → `_run_project_json_push(pid)` → `projeyi_yukle_veya_guncelle(p)` (`2026-09-26_...md:214`) | `LabMateViewModel.syncProject()` `:759-771` — **manuel tetikli**, otomatik **yok** |
| **Pull** | 60 sn periyodik `_tick_project_json_pull()` + aktif proje + round-robin max 2 paylaşımlı (`:214`) | **YOK** — `downloadSecureProject` (`SecureDriveWrapper.kt:17`) **hiçbir yerden çağrılmıyor** |
| **Birleştirme** | `merge_project_data` + `merge_todo_lists` (union, `updated_at` LWW, `deleted_todo_ids` tombstone) (`drive.py:39-90, 182-226`) | **YOK** — Android son yazan kazanır (clobber) |
| **Katılım (join)** | `share.py::_do_join_project` → `envanter_ref.json` → `envanter_paylasim` (`tests/test_env_paylasim.py:80-104`) | **YOK** |
| **Dosya kilidi** | `upload_lock_file`/`delete_lock_file` (`drive.py:1168-1210`) | yalnız **okuma** (`isFileLockedOnDrive`); kilitleme **yok** |

**Sonuç (K6-3/K6-4):** ❌ UYUMSUZ. Android'in Drive katmanı "yükle / indir / sil" düzeyinde
kalmış; birleştirme, periyodik pull, kilitleme ve katılım **implement edilmemiştir**.

### §5.5 Kimlik doğrulama akışı

| | Masaüstü | Android |
|---|---|---|
| Akış | `InstalledAppFlow.run_local_server(port=0, prompt='consent')` (`drive.py:625`) | `GoogleSignInAccount` → `onDriveAccountSetup` (`LabMateViewModel.kt:742-752`) |
| Token yenileme | `drive.py:612-615` | `GoogleAccountCredential` (kütüphane) |
| 401 sıfırlama | `_reset_service` `:491`, `_ensure_service` `:499` | **yok** |
| Hata ayrıştırma | `_is_conn_error` `:481` | `catch (e: Exception) → null` (`DriveManager.kt:59-62` vb.) — **sessiz başarısızlık** |
| 403/429 backoff | `:927-931` (retry) | **yok** |
| Gateway | token dosyası `TOKEN_FILE` (`import.py:48`) | Play Services `GoogleSignIn` |

**Ölü bağlantı (D-3):** `MainActivity.kt:178` → `onDriveSignIn = { }` (boş) ve
`LabMateViewModel.onDriveAccountSetup` **çağrılmıyor** (tek tanım, kullanımsız).
Yani Android UI'ından Drive girişi **başlatılamıyor**. → §9-B3.

---

## §6 Yerel Depolama, Şifreleme, Yazım Biçimi

### §6.1 Dizin düzeni

| | Masaüstü (`import.py:36-48`) | Android |
|---|---|---|
| Kök | POSIX `~/.local/share/LabMate` · NT `%APPDATA%\LabMate` | `context.filesDir` (`LabMateRepository.kt`) |
| Proje | `PROJECTS_DIR = BASE_DIR/projects` | `projectsDir` |
| Dosya eki | `UPLOADS_DIR = BASE_DIR/uploads` (düz, `<12hex><uzantı>`) | `files_<pid>/` (`LabMateRepository.kt:294-298`) |
| Sürüm | `PROJECTS_DIR/<pid>/versions/<file_id>_v<N>.bin` (`backend_web.py:3394`) | `versions_<pid>/<fileId>_<yyyyMMdd_HHmmss>.<uzantı>` (`LabMateRepository.kt:300-321`) |
| Envanter | `BASE_DIR/envanter/{lab,projeler/<pid>}/envanter.json` | (yok — proje içinde) |
| Ayarlar | `ayarlar.json` | `SettingsManager` / DataStore |

**Durum:** ❌ Yapısal fark (FD-3). `path` alanı birbirinin yolunu ifade **edemez**; bu
§6.2 ile çözülür.

### §6.2 Yol kuralları

| | Masaüstü | Android |
|---|---|---|
| Yerel yol sayma | `is_usable_local_path` (`drive.py:327-344`): NT'de `X:\` reddi, `\\` reddi, `isabs` + `os.path.isfile` | `validateSafePath` (`LabMateRepository.kt:327-333`): `canonicalPath` **`filesDir` altı olmalı**, aksi halde `SecurityException` |
| Yabancı yol yerelleştirme | `local_cache_target` (`drive.py:347-366`) → `UPLOADS_DIR/<basename>` | (yok — yol geçersizse açılamaz) |
| Pull sonrası temizlik | `sanitize_foreign_file_paths` (`drive.py:227-248`) | (yok) |
| Ad temizliği | `_sanitize_name` (`import.py:452-461`): `[/\\\x00\r\n\t]|\.\.` → `_`, max 240 | `ProjectFileLoader` / `Repository` içinde ad temizliği **görülmedi** |

**Kabul edilen fark (FD-4):** Masaüstü projesindeki `/home/...` veya `C:\...` yolları
Android'de `SecurityException` ile **reddedilir** (doğru davranış — bkz. §9-B4 CRITICAL).
Android'in `files_<pid>/` yolları masaüstünde `is_usable_local_path` → False →
`local_cache_target` ile `uploads/` altına **kopyalanır**. Bu asimetri **kasıtlı ve güvenlidir**.

> ⚠️ **CRITICAL (masaüstü, Android'i de etkiler):** `sanitize_foreign_file_paths`
> mutlak yolları aynen bırakır; `os.path.isfile` olan her gerçek yerel dosya
> (`~/.bashrc` vb.) korunur → `sync.py:53/148/155` üzerinden **silme/ezme/Drive'a yükleme**.
> Kaynak: `2026-09-26_windows-gorev-xss-port.md:401` (§11.6 madde 1).
> Paylaşılan proje JSON'u üzerinden RCE zinciri. → §9-B4.

### §6.3 Şifreleme varyantları

**Masaüstü — 3 biçim (`import.py:666-727`):**

| # | Koşul | Dosya | Biçim |
|---|---|---|---|
| 1 | Şifreleme kapalı ya da `EncryptionManager` yok | `LM_Project_<pid>.json` | düz UTF-8 JSON (`:687-690`) |
| 2 | `sifreleme_aktif` + `master_password_plain` | `LM_Project_<pid>.json` | **metin** = base64(`[16B salt][12B nonce][AES-GCM]`) (`:691-695`) |
| 3 | `sifreleme_aktif` + PMK (keyring) | `LM_Project_<pid>.json.enc` | **binary** (`encrypt_data(pmk, ...)`), `.json` silinir (`:696-720`) |

Okuma (`import.py:572-650`): `.json` ve `.json.enc` adayları **mtime azalan** sırayla;
`.json` önce `{` ise düz, değilse parola ile dener; `.enc` PMK ile çözülür.

**Android — 3 aşama (`ProjectFileLoader.kt:43-88`):**

| Aşama | Yöntem | Kaynak |
|---|---|---|
| A | `EncryptionManager.decryptWithPassword(content, sessionPwd)` (Argon2id) → başarısızsa `EncryptedFile` (Tink) | `:45-59`, `:106-119` |
| B | Eski sabit anahtar `audit_key_fixed_32_bytes_long_!!` | `:63-68` |
| C | **Düz JSON** (`looksLikeJson` = `{`…`}`) + `needsMigration=true` | `:69-88` |

**Uyumluluk matrisi:**

| Biçim | Masaüstü okur | Android okur |
|---|---|---|
| Düz JSON | ✅ `import.py:637-640` | ✅ aşama C |
| Parola-şifreli (Argon2id + AES-256-GCM, base64) | ✅ `encryption.py:97-108` | ✅ aşama A |
| PMK binary `.json.enc` | ✅ `import.py:619-627` | ❌ **okunamaz** (`.json` deseni tutmaz, aşama A/B başarısız) |
| Android `EncryptedFile` (Tink AES256_GCM_HKDF_4KB) | ❌ **okunamaz** | ✅ aşama A yedeği |

**Argon2id parametreleri — UYUMLU:** `t=3, m=16384 KB, p=1, len=32, type=ID, v=13`
→ `encryption.py:67-81` ↔ `MasterKeyManager.kt:23-43`. Kapsayıcı: `[16B salt][12B nonce][cipher+tag]`
→ `encryption.py:83-96` ↔ `EncryptionManager.kt:70-97`. ✅ **K7 şifreleme yarısı uyumlu.**

**Tarama deseni (K1):** Android yalnız `*.json` tarar (`LabMateRepository.kt:58-60`) →
`.json.enc` (biçim 3) Android'de **görünmez**. Masaüstü `.json` + `.json.enc` tarar.

### §6.4 Yazım biçimi (indent / newline / atomiklik)

| Yazıcı | Biçim | Kaynak |
|---|---|---|
| Yerel kayıt | `json.dumps(p, ensure_ascii=False, indent=4)` → `f.write(str)` — **trailing newline YOK** | `import.py:679,687-690` |
| `_flush_local_saves` | `json.dumps(proje_data, ensure_ascii=False)` — **COMPACT** | `core/window.py:2370` |
| Drive push | `json.dumps(p, ensure_ascii=False, indent=4)` → `f.write(json_str)` — newline YOK | `core/drive.py:830-832` |
| Envanter | `json.dump({"kayitlar": ...}, ensure_ascii=False, indent=2, allow_nan=False)` — newline YOK | `core/envanter_store.py:221-224` |
| PendingSyncQueue | `json.dump(..., indent=2, ensure_ascii=False)` + `os.replace` | `core/drive.py:455-456` |
| **Android** | `gson.toJsonTree(project)` → `JsonObject.toString()` (Gson default: **tek satır**, newline yok) | `LabMateRepository.kt:161` |

**Karar (K-6):** İndent ve satır sonu **sözleşmenin parçası DEĞİLDİR.**
Masaüstünün **kendisi** iki farklı yazıcı kullanıyor (indent=4 ve COMPACT).
Doğru davranış: **semantic** round-trip (§2.5). Byte eşitliği test edilmez.

**Atomiklik:** her iki platform da tmp + rename kullanır →
masa: `os.replace` (`envanter_store.py:227`, `drive.py:456`, `import.py` `.enc`),
Android: `tempFile.renameTo(file)` (`LabMateRepository.kt:164-172`). ✅ UYUMLU.

### §6.5 Yardımcı depolama

| | Masaüstü | Android |
|---|---|---|
| Dosya versiyonları | diske ayrı `.bin` (`backend_web.py:3394`) + Drive revisions (`core/revisions.py:72,110`) | JSON içi `FileVersion[]` (`Models.kt:163`) + disk `versions_<pid>/` |
| Kilitler | `~<ad>.lock` yerel + Drive (`drive.py:1168-1210`) | yalnız Drive okuma |
| Audit | proje JSON'u içinde `islem_gecmisi` (hash zinciri) | `logic/AuditLogger.kt` (bağımsız) |
| Anahtar senkronu | `keys_sync.json` @ `appDataFolder` (`encryption.py:111-136`) | `logic/KeySyncManager.kt:65-75` | ✅ aynı dosya adı |
| Acil durum | proje JSON'u `lab_defteri` + `islem_gecmisi` (`backend_web.py:1508-1532`) | Drive `alerts.json` (`logic/emergency/EmergencySyncManager.kt:65-140`) | ❌ farklı kanal |

---

## §7 Senkronizasyon ve Birleştirme

### §7.1 Birleştirme kuralları (masaüstü — Android'de karşılığı yok)

Kaynak: `core/drive.py`.

| Kural | Satır |
|---|---|
| Dosya girdisi birleştirme: `id` > `drive_id` > `(parent,name)` anahtarı ile union | `:26` |
| `merge_file_entries` — bayrak alanları koru, union | `:39-90` |
| `merge_project_data` — union; **`dosyalar`, `todo_list`, `deleted_todo_ids` istisna** | `:182-226` (istisna `:206-221`) |
| `merge_todo_lists` — görev bazlı union, `updated_at` **LWW**, beraberlikte `base` | `:144-180` (bkz. port dokümanı §9) |
| `deleted_todo_ids` tombstone union → silinen geri gelmez | `:130-136`, `:218-219` |
| `_deleted_file_ids` tombstone | `:99` |
| Skaler alanlar → LWW | `:182+` |
| Yabancı yol temizliği | `sanitize_foreign_file_paths` `:227-248` |
| `wants_local_copy` / `apply_cloud_mtime` | `:281`, `:305` |

### §7.2 Android mevcut durumu

| İş | Durum | Kanıt |
|---|---|---|
| Proje JSON Drive'a yükleme | ✅ var (manuel) | `LabMateViewModel.kt:759-771`, `:844-851` |
| Proje JSON Drive'dan indirme | ❌ **yok** | `SecureDriveWrapper.kt:17` çağrılmıyor |
| Birleştirme | ❌ **yok** | `LabMateRepository` içinde `merge` yok |
| Periyodik pull | ❌ **yok** | — |
| Debounced push | ❌ **yok** | — |
| Tombstone | ❌ **yok** | `deleted_todo_ids`/`_deleted_file_ids` yalnız korunur (bilinmeyen alan) |
| Hedef klasör | ❌ Drive kökü | `DriveManager.kt:48-51` |
| Çakışma stratejisi | **clobber (son yazan)** | `saveSingleProject` `LabMateRepository.kt:155-176` |

**Sonuç:** Android Drive senkronu **tek yöneldir ve çakışmasızdır**. İki platform aynı
projeyi düzenlerse **veri kaybı kaçınılmazdır** → §9-A7.

### §7.3 Atama / unvan normalizasyonu (G1–G6)

| | Masaüstü | Android |
|---|---|---|
| Normalizasyon | `_normalize_assigned_to` (`backend_web.py:104-117`), `_kendi_adim` `:51`, `_dedupe_adlar` `:64`, `_unvansiz_metin` `:77`, `_kisi_adlari` `:85`, `_atanabilir_kisiler` `:97` | ✅ `logic/AssignNormalize.kt` (birebir port) — tek nokta `LabMateViewModel.updateProject` |
| Payload | `active_project["atanabilir_kisiler"]` (`backend_web.py:1014`) | ✅ `AssignNormalize.atanabilirKisilerPayload` / `LabMateViewModel.atanabilirKisiler` — **yalnız arayüz, JSON'a yazılmaz** |
| Qt tarafı | `_gorev_adlari` + `_todo_ekle`/`_todo_tick` (`panels_proje.py:311-334`) | ✅ `AssignNormalize.gorevAdlari`/`goreviNormalizeEt`/`gorevListesiniNormalizeEt` + `AtamaSecici` |
| Unvan tek kaynak | `core/uyeler.py::UNVAN_ON_EKLERI` ↔ `ui/js/core.js::AD_UNVAN_PREFIX` (21 öğe) | ✅ `AssignNormalize.AD_UNVAN_PREFIX` (21, sıra duyarlı) |
| Test kilidi | `test_yapilacak_atama.py` (35), `test_panels_todo_normalize.py` (11), `test_ui_js_smoke.py` (9) | ✅ `AssignNormalizeTest` (31), `HtmlEscapeTest` (13), `AssignedToListAdapterTest` (7) |

**Durum:** ✅ UYUMLU (Faz 5). Android `assigned_to`/`completed_by` alanlarını normalize ederek
yazar; görünüm `Ben` gösterir, depo gerçek ad tutar → G3 sağlandı.

**Bilinçli sapmalar:** (1) `kendiAdim` kaynağı `uyeler[].email` ↔ oturum e-postası,
fallback e-posta yerel kısmı (masaüstünde `ayarlar["user_name"]`). (2) `uyeler`
bilinmeyen alan olduğundan Android `ortaklar` adaylarına birleştirilir. (3) Payload
JSON'a **yazılmaz** (masaüstünde de yazılmaz; tek yazan = sürüklenme riski).
(4) `desc`/`completed`/`notified`/`updated_at` **hâlâ eklenmedi** → §9-A1.

### §7.4 Dosya kilidi

| | Masaüstü | Android |
|---|---|---|
| Kilitleme | `upload_lock_file` (`drive.py:1168-1210`), yerel `active_locks` (`window.py`) | **yok** |
| Kilif kontrolü | `get_active_locks` (`:1257-1284`) | ✅ `isFileLockedOnDrive` (`DriveManager.kt:125-140`) |
| Zorla kırma | `backend_web.py:3983-4030` (audit + `lab_defteri` kaydı `:4025-4029`) | **yok** |
| Ad üretimi | `f"~{fname}.lock"` | `"~$fileName.lock"` | ✅ aynı desen |

---

## §8 Uygulanır / Uygulanmaz Matrisi

Kaynak: `cross-platform.md` (§Yeni dosyalar `:27`, §Değişen dosyalar `:36`, §Windows'a özel `:40`,
§Drive paylaşımı `:48`, 2026-09-19 tablosu `:74-91`) ve `2026-09-26_windows-gorev-xss-port.md`
(§2 `:33`, §3 `:50`, §11.1 `:273`, §11.2 `:280`).

**Legend:** 🟢 **UYGULA** = Android'e taşınmalı · 🔴 **UYGULANMAZ** = Qt/Windows/Web'e özgü, Android'de karşılığı yok · 🟡 **KISMİ** = iş kuralı uygulanır, mekanizma farklı olur.

**Sayım kuralı:** §8.1–§8.8 arasındaki **73 veri satırının** her biri, "Karar" sütunundaki
**ilk** emoji ile tek sınıfa girer (🟢+🟡 birlikte tek 🟡 sayılır; 🔴+🟡 karışık satırlarda 🔴
birincildir — not 🟡 olarak kalır). Bölüm başlıkları ve sütun başlıkları sayım dışıdır.
§8 içinde 🟢 ile işaretlenmiş satır **yoktur**; tüm "uygula" kararları 🟡 (kısmi/iş kuralı) düzeyinde.

### §8.1 `cross-platform.md` — 2026-09-23 · Yeni dosyalar (`:27`)

| Dosya | Android | Karar |
|---|---|---|
| `core/envanter_store.py` | Envanter ayrı store olarak yok; `Project.inventory` içinde | 🟡 **KISMİ** — iş kuralı (kapsam/tombstone/uyarı) uygulanır, dosya düzeni farklı. §4.7. |
| `core/dialogs_run.py` (ProsedurGuncelle/Run/CokluOnay) | `ProcedureScreen` / onay dialogları | 🟡 **KISMİ** — ekranlar var, alan köprüsü gerekli. §4.3. |
| `ui/views/detail-envanter.html`, `modal-pros-guncelseme.html`, `run-prosedur.html` | Compose ekranları | 🔴 **UYGULANMAZ** — Web görünümü. |
| `tests/test_envanter_store.py` (47) vb. (200 vaka) | JUnit/Roboercule eşdeğerleri | 🟡 **KISMİ** — davranış kilitleri taşınır, framework farklı. |

### §8.2 `cross-platform.md` — 2026-09-23 · Değişen dosyalar (`:36`)

| Dosya | Android | Karar |
|---|---|---|
| `core/backend_web.py` (envanter slotları + senkron + Drive ref) | ViewModel + Repository | 🟡 **KISMİ** — slot **adları** değil, **iş kuralları** uygulanır. |
| `core/window.py` (migration + 60 sn pull) | — | 🟡 **KISMİ** — migration + periyodik pull **gerekli** (§7.2), mekanizma `Worker` olur. |
| `core/dialogs_project.py` | Compose dialogları | 🔴 **UYGULANMAZ** (Qt), ama alan üretimi 🟡 taşınır. |
| `core/panels_proje.py` (Qt) | — | 🔴 **UYGULANMAZ** |
| `core/drive.py` (`share_folder` idempotent + `sendNotificationEmail`) | `DriveManager` | 🟡 **KISMİ** — idempotent paylaşım gerekiyor; e-posta bildirimi platform-özel. |
| `share.py` (envanter paylaşım hook + `envanter_ref.json` join) | — | 🟡 **KISMİ** — join akışı yok (§5.4). |
| `export_tools.py` | — | 🔴 **UYGULANMAZ** şimdilik (`generated_protocols`/`generated_abstracts` bilinmeyen alan olarak korunur). |
| `import.py` (`IS_WINDOWS`/`APPDATA` korunur) | — | 🔴 **UYGULANMAZ** |
| `ui/**`, `index.html` | — | 🔴 **UYGULANMAZ** |
| `tests/**` | Android testleri | 🟡 **KISMİ** |

### §8.3 `cross-platform.md` — Windows'a özel, korunacaklar (`:40`)

| Öğe | Android | Karar |
|---|---|---|
| `IS_WINDOWS` bayrağı | — | 🔴 **UYGULANMAZ** |
| `os.startfile` dalları | Android `Intent.ACTION_VIEW` | 🔴 **UYGULANMAZ** (karşılığı farklı API) |
| UTF-8 stdout reconfigure, GPU fix, Zotero `%APPDATA%`, update hedefi | — | 🔴 **UYGULANMAZ** |
| `SetFileAttributesW(READONLY)` | — | 🔴 **UYGULANMAZ** |
| Envanter kökü `os.name == "nt"` → `%APPDATA%\LabMate\envanter` | — | 🔴 **UYGULANMAZ** |

### §8.4 `cross-platform.md` — Drive paylaşımı (`:48`)

| Öğe | Android | Karar |
|---|---|---|
| Şifresiz plain JSON `envanter/lab`, `envanter/projeler/<pid>` | — | 🔴 **UYGULANMAZ** (ayrı envanter store Android'de yok) |
| Üyeye idempotent writer (`notify=False`) | — | 🟡 **KISMİ** — paylaşım daveti gerekli, mekanizma farklı |
| Join `envanter_ref.json` → `envanter_paylasim` | — | 🟡 **KISMİ** — katılım akışı gerekli (§5.4) |
| Drive'a **yalnız göreli yol** gider, `%APPDATA%` asla yazılmaz | `validateSafePath` (filesDir) | ✅ **UYGULA (prensip)** — FD-4 ile tutarlı |
| **Aynı Google hesabı şart** | aynı | 🟡 **UYGULA** + scope kararı §5.1 |

### §8.5 `cross-platform.md` — 2026-09-19 değişiklik listesi (`:74-91`)

| # | Değişiklik | Android | Karar |
|---|---|---|---|
| 1 | Lock türü `RLock` (deadlock) | Kotlin `Mutex`/`synchronized` | 🔴 UYGULANMAZ (dil mekanizması) |
| 2 | Drive API timeout (`_execute_with_timeout`) | **yok** | 🟡 **UYGULA** — coroutine `withTimeout` ekle |
| 3 | Dış API çağrı koruması (lock) | **yok** | 🟡 **UYGULA** |
| 4 | `runJavaScript` thread güvenliği | — | 🔴 UYGULANMAZ (WebEngine yok) |
| 5 | Upload lock | **yok** | 🟡 **UYGULA** |
| 6 | Quota/Rate-limit algılama + exponential backoff | **yok** (sessiz `catch → null`) | 🟡 **UYGULA** — §5.5 |
| 7 | Thread patlaması düzeltmesi (sequential thread) | coroutine scope | 🔴 UYGULANMAZ |
| 8 | Klasör upload throttling | **yok** | 🟡 **UYGULA** |
| 9 | Dead code düzeltmesi | `LatexManager.kt` ölü kod | 🟡 **UYGULA** (bakım) |
| 10 | Queue deduplication | **yok** | 🟡 **UYGULA** (senkron kuyruğu) |
| 11 | `closeEvent` join timeout | `onCleared`/WorkManager | 🔴 UYGULANMAZ |
| 12 | `share.py` upload throttling | — | 🔴 UYGULANMAZ (paylaşım yok) |
| 13 | `encryption.py` batch throttling | — | 🔴 UYGULANMAZ |
| 14 | RAG otomatik eğitim toggle | — | 🔴 UYGULANMAZ |

### §8.6 `2026-09-26_...md` §2 — Yeni dosyalar (`:33`)

| Dosya | Android | Karar |
|---|---|---|
| `ui/views/modal-yap-context-menu.html` | Compose `DropdownMenu` | 🔴 **UYGULANMAZ** (UI), 🟡 davranış (kısayol menüsü eylemleri) |
| `ui/views/modal-prosedur-context-menu.html` | — | 🔴 / 🟡 aynı |
| `ui/views/modal-kopyala-prosedur.html` | — | 🔴 / 🟡 (§10 kopyalama iş kuralı 🟡) |
| `tests/test_yapilacak_atama.py` (35) | eşdeğer | 🟡 **UYGULA** (davranış kilidi) |
| `tests/test_build_index_html.py` (11) | — | 🔴 **UYGULANMAZ** (index.html yok) |
| `tests/test_ui_js_smoke.py` + `js_smoke.js` | — | 🔴 **UYGULANMAZ** (JS yok) |
| `tests/test_panels_todo_normalize.py` (11) | eşdeğer | 🟡 **UYGULA** (G3–G5 kilidi) |
| `tests/test_drive_push_pull_tetik.py` (20) | eşdeğer | 🟡 **UYGULA** (§7.2 boşlukları) |
| `tests/test_copy_prosedur.py` (30) | eşdeğer | 🟡 **UYGULA** (§4.3) |

### §8.7 `2026-09-26_...md` §3 — Değişen dosyalar (`:50`)

| Dosya | Android | Karar |
|---|---|---|
| `ui/shell.html` (div dengesi) | — | 🔴 **UYGULANMAZ** |
| `ui/js/yapilacaklar.js` (null-guard, `Ben` filtresi, closure) | ViewModel + Compose | 🟡 **UYGULA (davranış)**, 🔴 mekanizma |
| `ui/js/deneyler.js` | `DeneyScreen` | 🟡 / 🔴 aynı |
| `ui/js/core.js` (`esc`, `AD_UNVAN_PREFIX`, `adListeTemizle`) | — | 🟡 **UYGULA (iş kuralı)** — `esc()` Compose'da gereksiz, unvan listesi **gerekli** |
| `core/backend_web.py` (`_normalize_assigned_to` + slotlar) | ViewModel | 🟡 **UYGULA** — §7.3 |
| `ui/js/ornekler.js`, `ui/js/audit.js`, `ui/js/files.js` (inline `onclick` → closure + `esc`) | Compose | 🔴 **UYGULANMAZ** — XSS sınıfı yok |
| `core/panels_proje.py` (Qt `_gorev_adlari`) | — | 🔴 **UYGULANMAZ** ama kural 🟡 |
| `ui/js/prosedurler.js` (contextmenu, kopya akışı) | Compose | 🟡 / 🔴 |
| `index.html` (elle değiştirme, yeniden üret) | — | 🔴 **UYGULANMAZ** |

### §8.8 `2026-09-26_...md` §11.1 / §11.2 — 2026-09-27 (`:273`, `:280`)

| Dosya / değişiklik | Android | Karar |
|---|---|---|
| `tests/test_gpu_hizlandirma.py` (34), `test_lab_defteri_resim.py` (24) | — | 🔴 **UYGULANMAZ** (GPU/QtWebEngine yok) · resim testi 🟡 |
| `import.py` GPU katmanı (`GPU_MOD`, marker, fallback) | — | 🔴 **UYGULANMAZ** |
| `core/window.py` `signal.set_wakeup_fd` + `QSocketNotifier` | — | 🔴 **UYGULANMAZ** |
| `core/window.py` `log_ekle` (`\r`/`\n` temizliği + 500 kr) | Android log | 🟡 **UYGULA** (benzer temizlik) |
| `core/backend_web.py` `upload_image_html` JSON zarf `{path,drive_id,name,ext}` + uzantı allowlist + arka plan thread | `NotebookDetailScreen` resim eki | 🟡 **UYGULA** — zarf formatı **veri sözleşmesi**; §4.2 `ekler` |
| `_ld_izinli_kokler` allowlist (`UPLOADS_DIR`+`PROJECTS_DIR`+tmp) | `validateSafePath` (filesDir) | ✅ **UYGULA (prensip)** |
| `ld_resim_url`, `download_image_html` slotları | Coil + `FileProvider` | 🟡 **UYGULA** |
| `core/dialogs_settings.py` GPU kartı | — | 🔴 **UYGULANMAZ** |
| `ui/shell.html` + `theme.css` `content-visibility` / `prefers-reduced-motion` | Compose `MotionDurationScale` | 🟡 **UYGULA (erişilebilirlik prensibi)** |
| `ui/js/core.js` `debounce` + aynı-payload guard | ViewModel `distinctUntilChanged` | 🟡 **UYGULA** |
| `ui/js/lab-defteri.js` (zarf çözme, allowlist, lightbox, `file://` URL) | Compose galeri | 🟡 **UYGULA (veri kuralları)**, 🔴 DOM |
| `ui/js/modals.js` kılavuz "8. Envanter" | `HelpScreen` | 🟡 **UYGULA (içerik)** |
| `ui/js/ornekler.js` delegation | — | 🔴 UYGULANMAZ |
| `ui/js/ayarlar.js` + `ayarlar.html` (GPU kartı) | `SettingsScreen` | 🔴 (GPU) / 🟡 (ayar kaydetme akışı) |
| `ui/views/*` (`oninput` debounce, blur kaldırma) | — | 🔴 UYGULANMAZ |
| `tests/conftest.py` GPU dosya kalkanı | Android test ortamı | 🔴 (GPU) / 🟡 (gerçek kullanıcı verisine dokunmama prensibi ✅) |
| `index.html` yeniden üret | — | 🔴 UYGULANMAZ |

### §8.9 Özet sayımı

**§8.1–§8.8 (73 veri satırı, birincil karara göre):**

| Karar | Adet |
|---|---|
| 🟡 **UYGULA — kısmi** (iş kuralı taşınır, mekanizma değişir) | 34 |
| 🔴 **UYGULANMAZ** (Qt / WebEngine / Windows / DOM / GPU / dil mekanizması) | 37 |
| ✅ **zaten uygulanmış** (§8 içinde) | 2 |

**§8 dışı — zaten uygulanmış 5 madde (§1 K1/K6/K7 doğrulaması):** kilit deseni (`~<ad>.lock`),
kök klasör adı (`LabMate_Projects`), dosya adı (`LM_Project_<pid>.json`), atomik yazım
(tmp + rename), Argon2id parametreleri (`t=3, m=16384, p=1, 32B`).

**§1 K matrisi (7 madde):** 1 ✅ UYUMLU (K1) · 1 ⚠️ KISMİ (K4) · 1 ⚠️ KISMİ/KARŞILANMADI (K7 —
şifreleme uyumlu, yazım biçimi farklı) · 4 ❌ UYUMSUZ (K2, K3, K5, K6).

---

## §9 Test Stratejisi, Karar Noktaları, Belirsizlikler

### §9.1 Fixtures

`app/src/test/resources/fixtures/` — 4 JSON + `README.md`.

| Dosya | İçerik | Kaynak |
|---|---|---|
| `desktop_project_full.json` | En dolu masaüstü proje: 4 dosya girdisi (klasör + POSIX yol + Windows yabancı yol + `FORCE_CLOUD`), 2 görev (1 tamamlı), 2 `lab_defteri` (1 acil), 1 prosedür, 1 deney, 1 örnek, 2 `islem_gecmisi` (hash zincirli), tombstone'lar, `envanter_paylasim` | masaüstü kodu |
| `desktop_project_minimal.json` | `create_project_html` çıktısına dayanan minimal set (9 yuva) | `backend_web.py:2782-2784` |
| `desktop_envanter_lab.json` | `{"kayitlar":[...]}`, 4 kayıt (`µL`/`mL`/`mg`/`adet`), 16 alan | `envanter_store.py:420-437` |
| `desktop_envanter_proje.json` | 3 kayıt, `kapsam:"proje"`, `proje_ids:["a3f9c21b7e04"]` | aynı |

**Format:** proje = `indent=4`, envanter = `indent=2`; ikisi de `ensure_ascii=False` ve
**trailing newline yok** (masaüstü yazıcılarıyla byte-birebir — `import.py:679`,
`core/drive.py:830`, `core/envanter_store.py:221-224`).

**Beklenen testler:**

1. **Yükle-geçir (her iki yön):** fixture → `Project`/`InventoryItem` → JSON →
   `json.equals` (bilinen + bilinmeyen alanların tamamı).
2. **Bilinmeyen alan:** `lab_defteri`, `prosedur_listesi`, `islem_gecmisi`, `uyeler`,
   `metadata`, `deleted_todo_ids`, `_deleted_file_ids`, `envanter_paylasim` yazıldıktan
   sonra **aynen geri gelmeli**.
3. **Görev bütünlüğü:** `completed`, `assigned_to`, `desc`, `updated_at` korunmalı (§2.4 —
   şu an **başarısız**).
4. **Yol güvenliği:** Windows yabancı yol `C:\...` ve mutlak `/home/...`
   `validateSafePath` ile reddedilmeli (§6.2).
5. **Şifreleme:** parola-şifreli fixture (Argon2id) Android'de çözülebilmeli (§6.3).
6. **Envanter:** 16 alan + float tipi + eid 32 hex + ISO damga (§4.7) — ✅ **Faz 20'de karşılanır**.

### §9.2 Karar noktaları (Açık — onay bekliyor)

| # | Konu | Seçenekler | Etki |
|---|---|---|---|
| **A1** | `todo_list` alan köprüsü (§2.4) | (a) `@SerializedName(alternate=[...])` ile çift anahtar, (b) `captureUnknownFields` kapsamını genişlet | **Veri kaybı** — P0 |
| **A2** | `baslangic` formatı (§3.1) | (a) Android'i `YYYY-MM-DD`'ye çek (öneri), (b) masaüstü formatını genişlet | Yeni proje tutarsızlığı |
| **A3** | Dosya `comments`/`tags` tek doğruluk kaynağı (§3.2 D-2) | (a) `metadata` (masaüstü), (b) üst-sayı (Android), (c) iki yönlü kopya | Yorum/etiket kayması |
| **A4** | `reminders` içerik biçimi (§4.1) | ISO tarih (masa) ↔ süre string ("10m") (Android) | Hatırlatıcı eşleşmesi |
| **A5** | `ornekler[]` köprüsü (§4.5) | (a) `alternate` + alan köprüsü, (b) bilinmeyen alan olarak bırak (işlevsiz) | Örnek işlevselliği |
| **A6** | Audit birleştirme (§4.6 FD-1) | ~~(a) iki sistem kalsın~~ · **(b) Android `islem_gecmisi`'ne yazsın — SEÇİLDİ (Faz 19, FD-1-revize)** | CFR 11 tutarlılığı — FD-1b sapması §4.6'da kayıtlı |
| **A7** | Drive çakışma stratejisi (§7.2) | (a) masaüstü `merge_project_data` davranışını birebir port et (öneri), (b) alan-bazlı son-yazan | **Veri kaybı** — P0 |
| **A8** | Envanter yapısal fark (§4.7 FD-2) | ~~(a) Android ayrı `envanter.json`'a geçsin~~ · **(a) SEÇİLDİ (Faz 20, FD-2)** — Android ayrı `envanter.json` dosyalarına geçti; şema/yazım/hedef eşleşmesi parite, `envanter_paylasim` Drive hedefleri port edildi | Ortak envanter — FD-2 kapatıldı; §4.7 D1-D6 bilinçli farklar |

### §9.3 Belirsizlikler (kanıt sınırları)

| # | Belirsizlik |
|---|---|
| **B1** | **K-3 ↔ K6 çelişkisi**: "yalnız istenen kapsam" kararı `drive.file`'ı, ortak proje senkronu `drive`'ı gerektiriyor. Hangisi üstün? (§5.1) |
| **B2** | §0-§9 şablon metni bu oturum bağlamında mevcut değildi; bölüm başlıkları gereksinimden türetildi. Şablon varsa başlıklar ona göre hizalanmalı. |
| **B3** | `onDriveAccountSetup` çağrısız (`LabMateViewModel.kt:742`), `MainActivity.kt:178` `onDriveSignIn = { }` boş — Drive girişi **ölü**. Kasıtlı mı, eksik mi? |
| **B4** | **CRITICAL**: `sanitize_foreign_file_paths` (`drive.py:227-248`) mutlak gerçek yerel yolları aynen bırakır → `core/sync.py:53/148/155` üzerinden silme/ezme/Drive'a yükleme (`2026-09-26_...md:401`). Paylaşılan proje JSON'u üzerinden RCE zinciri. Android `validateSafePath` ile korunuyor ama **masaüstü korunmuyor**. |
| **B5** | `desktop_project_minimal.json` içindeki dokuz yuvanın 4'ü (`lab_notebook`, `procedures`, `logs`, `ortaklar`) masaüstü kodunda **üretilmiyor**; README §3'te köprü tablosuyla belirtildi. İstenen setin masaüstü adlarıyla mı, Android adlarıyla mı olduğu teyit edilmeli. |
| **B6** | `LatexManager.kt` ölü kod (`grep LatexManager` → yalnız kendisi). Silinmeli mi, yoksa `.tex` zincirine mi bağlanacak? |
| **B7** | `JsonExtras` bellek içi (§2.3) — proje nesnesi diskten yüklenmeden sıfırdan yazılırsa bilinmeyen alanlar düşer. Garanti mekanizması gerekli. |

### §9.4 Sıradaki adımlar (öncelik sırasıyla)

1. **P0 — Veri kaybı:** A1 (`todo_list` köprüsü) ve A7 (Drive birleştirme) — §2.4, §7.2.
2. **P0 — Güvenlik:** B4 (`sanitize_foreign_file_paths` allowlist).
3. **P1 — Drive kapsamı:** B1 kararı + hedef klasör düzeltmesi (`DriveManager.kt:48-51`) — §5.2.
4. **P1 — Drive giriş ölü bağlantı:** B3.
5. **P2 — Kapsam genişletmesi:** `captureUnknownFields` → alt listeler (§2.3).
6. **P2 — Alan köprüleri:** K2 (§3.3), §4.2–§4.5. ~~K5/§4.7~~ — **Faz 20'de kapatıldı (FD-2)**.
7. **P3 — Hata/backoff/throttle:** §8.5 maddeleri 2, 3, 5, 6, 8, 10.
8. **P3 — Test:** §9.1 altı test grubu.

### §9.5 Doğrulama (değişiklikten sonra)

```bash
# Masaüstü (salt okunur — yalnız koşturma)
QT_QPA_PLATFORM=offscreen venv/bin/python -m pytest tests/ -q
QT_QPA_PLATFORM=offscreen timeout 8 venv/bin/python app0.9.py
# Beklenen: 495 passed · boot EXIT=124, 0 traceback · build_index_html() == index.html → True

# Android
cd /home/bertanyurteri/python\ projeler/vibe\ coding\ app/Mobil_Uygulamalar/labmateandroid
./gradlew compileDebugKotlin testDebugUnitTest assembleDebug lintDebug
# Beklenen: testDebugUnitTest → tests ≥ 687, failures=0, errors=0 (Faz 20: 687)
```

---

## Ek A — Hızlı başvuru

```
Proje JSON'u        LM_Project_<pid>.json            drive.py:804 · LabMateRepository.kt:291
Kök klasör          LabMate_Projects                 drive.py:461 · DriveManager.kt:20
Kilif               ~<ad>.lock                       drive.py:1168-1210 · DriveManager.kt:128
Tombstone (görev)   deleted_todo_ids                 backend_web.py:2727 · drive.py:136
Tombstone (dosya)   _deleted_file_ids                drive.py:99
LWW                 todo_list.updated_at             drive.py:144-180
Audit hash zinciri  islem_gecmisi[].currentHash      window.py:595-606
Şifre (ortak)       Argon2id t3 m16384 p1 + AES-GCM  encryption.py:67-108 · MasterKeyManager.kt:23-43
Envanter şeması     16 alan                          envanter_store.py:420-437 · InventoryStore.kt:41-44,528-569
Envanter Drive hedef  envanter_paylasim               share.py:500-504 · EnvanterDriveHedefleri.kt:61-140
Bilinmeyen alan     kök + dosyalar[]                 Models.kt:388-424
Fixture'lar         4 JSON + README                  app/src/test/resources/fixtures/
```


---

## §11 Yeni Veri Alanları ve Desktop Parite Sözleşmesi (Faz 26 - Ekim 2026)

Bu bölüm, Android ve Desktop sürümleri arasındaki yeni kimyasal, çözelti ve widget alanlarının veri kontratını belgeler.

### §11.1 Kimyasal Envanter Alanları (InventoryItem / EnvanterKayit)
* **`mol_agirligi`** (`mw`, `molecular_weight` alternatifleri ile okunabilir):
  * Tür: `Double` (g/mol).
  * Açıklama: Kimyasalın bir molünün gram cinsinden kütlesi. Çözelti ve molarite hesaplamalarında doğrudan kullanılır.
  * Desktop Paritesi: Desktop `import.py` / `labmate_engine.py` envanter sözlüğünde `mol_agirligi` anahtarı saklanır.

### §11.2 Prosedür Malzeme Çözelti Alanları (Ingredient)
* **`derisim_birimi`** (`concentration_unit`):
  * Tür: `String?` ("M", "mM", "µM", "% w/v", "% v/v").
  * Açıklama: Malzemenin standart kütle yerine hedef çözelti derişimi olarak tanımlandığını belirtir.
* **`hazirlama_hacmi_ml`** (`target_volume_ml`):
  * Tür: `Double?` (mL cinsinden).
  * Açıklama: Prosedür için varsayılan hazırlanacak tampon/çözelti hacmi (örn. 100 mL).
* **`mol_agirligi`** (`mw`):
  * Tür: `Double?` (g/mol cinsinden).
  * Açıklama: Envantere bağlı olmasa bile malzemenin yerel molekül ağırlığı.

### §11.3 Desktop Arayüz Geliştirme Gereksinimleri
1. Prosedür malzeme ekleme dialog'unda "Çözelti / Derişim" onay kutusu ve M, mM, µM, % w/v, % v/v açılır menüsü.
2. Malzeme listesinde çözelti maddelerinin farklı renkte/rozetle vurgulanması ve tıklandığında dinamik C1*V1 / Molarite kütle reçetesinin gösterilmesi.
3. Envanter kartlarına isteğe bağlı "Molekül Ağırlığı (g/mol)" ve "1 M için kütle/hacim" türetme alanlarının eklenmesi.

---

## §12 Haftalık Deney Planlayıcı, Erteleme Onay Akışı ve Alan Adsız QR Prosedür Paylaşımı (Faz 27 - Ekim 2026)

### §12.1 Deney Sorumlusu (`Experiment` / `deneyler[]`)
* **`sorumlu`** (`responsible` alternatif anahtarıyla da okunur):
  * Tür: `String?` (Opsiyonel).
  * Açıklama: Deneyin sorumlu araştırmacısı. Belirtildiğinde bu deney altındaki görevlerin erteleme talepleri öncelikle bu kişiye düşer; boşsa görevi oluşturan kişiye (`created_by`) yönlendirilir.

### §12.2 Planlı Görev ve Erteleme Talebi Alanları (`TodoItem` / `todo_list[]`)
* **`experiment_id`** (`bagli_deney_id` ile çift yönlü senkron):
  * Tür: `String?`. Görevin bağlı olduğu deneyin kimliği. Görev hem proje `todo_list` içinde hem de ilgili deneyin Haftalık Planlayıcısında görünür.
* **`plan_date`**:
  * Tür: `String?` (`dd.MM.yyyy`). Haftalık planlayıcıdaki hedef gün (`due_date` ile senkronize).
* **`task_status`**:
  * Tür: `String?` (`"PLANNED"`, `"DONE"`, `"CANCELLED"`, `"POSTPONE_PENDING"`).
  * Yetki Kuralı: Bir görevi yalnızca görevin atandığı araştırmacılar (`assigned_to` / `assignee`) `"DONE"` (Tamamlandı) veya `"CANCELLED"` (İptal) olarak işaretleyebilir.
* **`created_by`** / **`cancelled_by`**:
  * Tür: `String?`. Görevi oluşturan ve iptal eden araştırmacı adları.
* **`postpone_request`** (`PostponeRequest`):
  * Alanlar: `id`, `requested_by`, `previous_date`, `requested_date`, `reason`, `approver`, `status` (`"PENDING"` | `"APPROVED"` | `"REJECTED"`), `decided_by`, `decided_at`.
  * Onaylandığında `plan_date` ve `due_date` `requested_date` değerine güncellenir; reddedildiğinde eski tarihte (`previous_date`) kalır ve bildirim gönderilir.

### §12.3 Alan Adsız (Domain-less) QR Prosedür Paylaşımı
* **URI Şeması:** `labmate://procedure-import?v=1&d=<Base64Url_NoPadding(GZIP(UTF8_JSON))>`
* **Özellikler:** Herhangi bir alan adı veya sunucu gerektirmez; telefonun yerel kamerası veya uygulama içi tarayıcı ile okutulduğunda doğrudan LabMate'i açar, hedef projeleri seçtirir ve seçilen projelerin `procedures` listesine yapıştırır (`experiment_id` ve yerel `inventory_id` bağları temizlenerek).
