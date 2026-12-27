# Parite Sabit Verileri (Fixtures) — LabMate Masaüstü ↔ Android

Bu dizin, **Faz 0 — Parite Sözleşmesi** kapsamında masaüstü (Python/PyQt5) LabMate'in
gerçekten yazdığı JSON biçimlerini **kılavuz** olarak saklar. Android tarafı
(`app/src/test/...`) bu dosyaları okuyup kendi Gson modeli ile **round-trip**
(yükle → yaz) testi yapar; format farkları bu sayede testte patlar, üretilmiş
veride sessiz kayba dönüşmez.

> **Kaynak repo salt okunurdur.** Hiçbir fixture `~/.local/share/LabMate/` veya
> `~/AppData/Roaming/LabMate/` altındaki gerçek kullanıcı verisinden kopyalanmamıştır.
> Tüm içerik, masaüstü kodundaki alan adları + testlerdeki gerçekçi değerlerle
> **elle** kurulmuştur (`kurgu alan adı yok`).

---

## 1. Dosyalar

| Dosya | Ne temsil eder | Byte biçimi |
|---|---|---|
| `desktop_project_full.json` | Masaüstünün **en dolu** proje JSON'u: tüm alt listeler + paylasım/tombstone/audit alanları | `json.dumps(..., ensure_ascii=False, indent=4)`, **trailing newline YOK** |
| `desktop_project_minimal.json` | `create_project_html` çıktısına dayanan **en minimal** proje JSON'u | aynı (indent=4, newline yok) |
| `desktop_envanter_lab.json` | `ENV_ROOT/lab/envanter.json` — laboratuvar envanteri | `json.dump({"kayitlar": ...}, ensure_ascii=False, indent=2, allow_nan=False)`, newline YOK |
| `desktop_envanter_proje.json` | `ENV_ROOT/projeler/<pid>/envanter.json` — proje envanteri | aynı (indent=2, newline yok) |

**Neden trailing newline yok?** Masaüstü iki yazıcısı da `f.write(json_str)`
şeklinde yazar ve sonuna `"\n"` **eklemez**:

- `import.py:679` → `json.dumps(p, ensure_ascii=False, indent=4)`
- `core/window.py:2370` → `json.dumps(proje_data, ensure_ascii=False)` (COMPACT)
- `core/drive.py:830` → `json.dumps(p, ensure_ascii=False, indent=4)`
- `core/envanter_store.py:209-222` → `json.dump(..., ensure_ascii=False, indent=2, allow_nan=False)`

Fixture'lar bu nedenle **byte-birebir** üretim tekrarı yapacak şekilde yazıldı.
Kendiniz yeniden üretmek için:

```bash
python3 - <<'PY'
import json
plan = [("desktop_project_full.json",4), ("desktop_project_minimal.json",4),
        ("desktop_envanter_lab.json",2), ("desktop_envanter_proje.json",2)]
for n,i in plan:
    o = json.loads(open(n, encoding="utf-8").read())
    open(n,"w",encoding="utf-8").write(json.dumps(o, ensure_ascii=False, indent=i))
PY
```

---

## 2. `desktop_project_full.json` — alan kökeni

Bu dosyadaki **her** anahtar masaüstü kodundan gelir. Bazıları:

| Alan | Köken (`dosya:satır`) |
|---|---|
| `id, ad, arastirmacilar, baslangic, lab_defteri, prosedur_listesi, dosyalar, todo_list, drive_id, uyeler` | `core/backend_web.py:2781-2783` (`create_project_html`) |
| `durum` | `core/backend_web.py:1299` |
| `son_guncelleme` | `core/dialogs_project.py:1427` |
| `shared_drive_folder_id` | `core/drive.py:808`, `share.py` join |
| `dosyalar[].{last_opened_at, access_count, storage_policy, is_evicted, metadata{...}}` | `core/file_manager.py:358-371`; `core/backend_web.py:1483` |
| `metadata.uploaded_by / device_type / uploaded_at / last_modified_by / tags / references / comments` | `core/file_manager.py:363-370`, `core/backend_web.py:3863-3871, 3947-3949` |
| `todo_list[].{id, task, desc, due_date, reminders, assigned_to, completed, completed_by, notified, updated_at}` | `core/backend_web.py:2671-2712` (`save_yapilacak_html`), `core/panels_proje.py:311-316` |
| `deleted_todo_ids` (tombstone) | `core/backend_web.py` (`delete_yapilacak_html`), `core/drive.py:136` |
| `_deleted_file_ids` (tombstone) | `core/drive.py:99` |
| `lab_defteri[].{id, tur, icerik, kimler, tarih, undeletable, is_emergency}` | `core/backend_web.py:1517-1527` (acil kayıt), `save_lab_defteri_html` |
| `prosedur_listesi[].{ad, bagli_deney_id, env_id, icerik, malzemeler, adimlar, updated_at}` | `core/backend_web.py:2273-2311`, `tests/test_copy_prosedur.py:64-85` |
| `deneyler[].{id, ad, planlananBitis, arastirmacilar, duzenekler, bagli_ornekler, prosedur_listesi, defter}` | `core/dialogs_project.py` (`DeneyEkleDialog.get_data`), `core/backend_web.py:save_deney_html`, `core/panels_deney.py:252,309` |
| `ornekler[].{id, ad, kod, tip, miktar, birim, saklama_kosulu, lokasyon, ph, tuzluluk, sicaklik, oksijen, notlar, tarih}` | `core/dialogs_project.py:1025, 1093-1107` (`OrnekDialog.get_data`), `core/backend_web.py:1989-2019` |
| `islem_gecmisi[].{tarih, kim, action, target, detay, cihaz, previousHash, currentHash, isEmergency}` | `core/window.py:581-606` (`audit_log_ekle`) — **hash zinciri** |
| `generated_protocols[].{text, timestamp}` / `generated_abstracts[].{text}` | `export_tools.py:54-58`, `export_tools.py:222-224` |
| `envanter_migrated` | `core/envanter_store.py:631` (`migrate_projects_to_store`) |
| `envanter_paylasim.{lab_klasor_id, proje_klasor_id, envanter_kok_id}` | `tests/test_env_paylasim.py:100-104`, `core/backend_web.py:578` |

### KASTEN YOK (bilinçli çıkarım — bu alanlar masaüstünde **üretilmez**)

| Alan | Neden yok |
|---|---|
| `envanter` | `core/backend_web.py:33-44` (`ensure_migrated`) startup'ta `p.pop("envanter", None)` ile **silinir**; veri artık ayrı `envanter.json` dosyalarında. |
| `lab_notebook`, `procedures`, `logs`, `ortaklar`, `samples`, `inventory`, `experiments` | Android `Project` modeline ait adlar (`Models.kt:8-35`). Masaüstünde karşılığı **yok**. |
| Dosya girdisinde üst-sayı `uploaded_by`, `uploaded_date`, `last_edited_by`, `last_edited_date`, `versions`, `activities`, `comments`, `tags`, `related_file_ids`, `experiment_setup` | Masaüstü bu verileri `metadata` **alt** nesnesinde tutar (`file_manager.py:363-370`) veya JSON'da **tutmaz** (`versions` → diske ayrı dosya: `core/backend_web.py:3395`; `activities` → audit log). Bkz. §3 alan matrisi. |

---

## 3. `desktop_project_minimal.json` — not

Kullanıcı tanımı gereği dokuz yuva içerir; anahtar adları **masaüstü kodundan**
alınmıştır. Karşılık tablosu:

| İstenen yuva | Bu dosyadaki masaüstü anahtarı | Not |
|---|---|---|
| `id` | `id` | |
| `ad` | `ad` | |
| `baslangic` | `baslangic` | Format `YYYY-MM-DD` (`str(datetime.date.today())`) |
| `dosyalar` | `dosyalar` | Boş liste |
| `todo_list` | `todo_list` | Boş liste |
| `lab_notebook` | **`lab_defteri`** | Android `lab_notebook` masaüstünde **yok** |
| `procedures` | **`prosedur_listesi`** | Android `procedures` masaüstünde **yok** |
| `logs` | `islem_gecmisi` | **Eşdeğer DEĞİL**: masaüstü `List<dict>` (hash zincirli audit), Android `logs` `List<String>` (`Models.kt:17`) |
| `ortaklar` | **`uyeler`** | **Eşdeğer DEĞİL**: masaüstü `List<{ad,unvan,email,rol}>`, Android `ortaklar` `List<String>` (`Models.kt:20`) |

> Bu dosya Android modeline **doğrudan** Gson ile bindirilirse dört alan
> (`lab_notebook`, `procedures`, `logs`, `ortaklar`) boş kalır, `lab_defteri`,
> `prosedur_listesi`, `islem_gecmisi`, `uyeler` ise **sessizce düşer**.
> Sözleşmenin §2 (bilinmeyen alan koruması) ve §3 (alan matrisi) tam bunun için vardır.

---

## 4. Envanter fixture'ları

Masaüstü şeması `core/envanter_store.py:399-440` (`ekle()`) ile **birebir** aynı
16 alan, aynı sırada:

```
eid, ad, miktar, birim, skt, saklama_kosulu, lokasyon, uyari_esigi,
notlar, tarih, kapsam, sahip, proje_ids, bagli_projeler, olusturma, guncelleme
```

Kurallar (kaynak: `core/envanter_store.py`):

| Kural | Kaynak |
|---|---|
| `eid` = `uuid.uuid4().hex` → **32 küçük harf hex** | `:412` |
| `miktar` / `uyari_esigi` → her zaman **float** (`_sayi`) | `:423`, `:428` |
| `tarih` yoksa `date.today().isoformat()` → `YYYY-MM-DD` | `:430` |
| `olusturma` / `guncelleme` → `datetime.now().isoformat(timespec="seconds")` → `2026-09-26T10:03:11` | `:435-436` |
| `kapsam` hedeften türetilir (`lab` \| `proje`); hedef pid ise `proje_ids`'e pid eklenir | `:413-420` |
| `skt` / `saklama_kosulu` / `lokasyon` / `notlar` / `sahip` → **string** (boşsa `""`) | `:424-429` |
| Yazım: `{"kayitlar": [...]}`, `ensure_ascii=False, indent=2, allow_nan=False`, `kaynak` anahtarı **yazılmaz** | `:209-234` |
| `ENV_ROOT` → NT: `%APPDATA%\LabMate\envanter`; POSIX: `~/.local/share/LabMate/envanter` | `:25-30` |

**Birim notu:** arayüz seçenekleri `µL, mL, L, mg, g, kg, adet` (`ui/views/modal-envanter.html:41`).
`µ` = U+00B5 (MICRO SIGN). `_birim_anahtar()` casefold + `μ`(U+03BC)→`µ`(U+00B5)
dönüşümü yaptığı için `µl`/`µL`/`ML`/`ml` hepsi aynı anahtara iner
(`core/envanter_store.py:137-139`). Çarpanlar `_BIRIM_CARPAN` (`:47-56`).

**Kapsam farkı:**
- `desktop_envanter_lab.json` → `kapsam: "lab"`, `proje_ids: []`
- `desktop_envanter_proje.json` → `kapsam: "proje"`, `proje_ids: ["a3f9c21b7e04"]`
  (pid `^[A-Za-z0-9][A-Za-z0-9_-]{1,63}$` — `_PID_DESI`, `:40`)

---

## 5. Bu fixture'larla kilitlenen parite riskleri

1. **Alan adı köprüsü** — `lab_defteri`/`prosedur_listesi` ↔ `lab_notebook`/`procedures`.
2. **Görev şeması** — masaüstü `desc/completed/assigned_to(list)/updated_at` ↔
   Android `description/done/assignee(String)` (`Models.kt:36-46`).
3. **Tarih formatı** — masaüstü `baslangic = YYYY-MM-DD` ↔ Android
   `dd.MM.yyyy HH:mm` (`Models.kt:11`).
4. **Dosya girdisi** — masaüstü `metadata{}` alt-nesnesi ↔ Android üst-sayı alanlar
   (`Models.kt:139-157`).
5. **Yazım biçimi** — indent (4 vs 2 vs COMPACT) ve trailing newline farkları.
   Doğru davranış: **semantic** round-trip (JSON eşitliği), byte eşitliği değil.
6. **Şifreleme** — Android `LabMateRepository.saveSingleProject` (`:155-159`) her
   yazımday **EncryptedFile** üretir; masaüstü `.json` (plain) `.json.enc`
   (AES, `encryption.py`) ikilisini ayrı ayrı yönetir.

Bu dosyalar bu risklerin **hepsini** en az bir kez tetikler.
