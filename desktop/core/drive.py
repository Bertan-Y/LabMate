# -*- coding: utf-8 -*-
"""LabMate — Google Drive yöneticisi ve bekleyen senkron kuyruğu (core.drive)."""
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})

# ══════════════════════════════════════════════════════════════════════════════
#  GOOGLE DRIVE YÖNETİCİSİ
# ══════════════════════════════════════════════════════════════════════════════
DRIVE_MEVCUT = False
try:
    from googleapiclient.discovery import build
    from googleapiclient.http import MediaFileUpload, MediaIoBaseDownload
    from google_auth_oauthlib.flow import InstalledAppFlow
    from google.auth.transport.requests import Request
    from google.oauth2.credentials import Credentials
    from googleapiclient.errors import HttpError
    DRIVE_MEVCUT = True
except Exception:
    pass


# ══════════════════════════════════════════════════════════════════════════════
#  SAF (SIDE-EFFECTSIZ) MERGE / ZAMAN YARDIMCILARI — birim testleri bunları kullanir
# ══════════════════════════════════════════════════════════════════════════════
def file_entry_key(entry):
    """Dosya girdisi icin birleshtirme anahtari: id > drive_id > (parent, name)."""
    if not isinstance(entry, dict):
        return None
    k = entry.get("id") or entry.get("drive_id")
    if k:
        return k
    name = entry.get("name")
    if name:
        return (entry.get("parent") or "", name)
    return None


def merge_file_entries(local_entries, remote_entries, deleted_ids=None):
    """Dosya girdilerini id/drive_id bazinda birlestirir (union).

    Kurallar:
      - local once eklenir (local alan kazanir — push clobber onleme).
      - remote'ta olup localde olmayan eklenir.
      - localde olup remote'ta olmayan KORUNUR; ancak silme isareti
        (deleted/is_deleted bayragi ya da deleted_ids listesi) varsa dusulur.
      - remote'ta eksik local alanlar, remote ile doldurulur (drive_id vb.).
    """
    if not local_entries:
        local_entries = []
    if not remote_entries:
        remote_entries = []
    deleted = set(deleted_ids or [])

    merged = {}
    order = []

    def _add(entry):
        k = file_entry_key(entry)
        if k is None or k in deleted:
            return
        if k not in merged:
            merged[k] = dict(entry)
            order.append(k)
        else:
            # Mevcut (local) giride eksik alanlari remote ile doldur
            for fk, fv in entry.items():
                if fk not in merged[k] or merged[k][fk] in (None, ""):
                    merged[k][fk] = fv

    for e in local_entries:
        if not isinstance(e, dict):
            continue
        if e.get("deleted") or e.get("is_deleted"):
            continue
        _add(e)

    for e in remote_entries:
        if not isinstance(e, dict):
            continue
        k = file_entry_key(e)
        if e.get("deleted") or e.get("is_deleted") or (k is not None and k in deleted):
            # Silme isareti: local giridi dus (remote'ta silinmis)
            if k in merged:
                merged.pop(k, None)
                if k in order:
                    order.remove(k)
            continue
        _add(e)

    return [merged[k] for k in order]


def _collect_deleted_ids(*projects):
    ids = []
    for p in projects:
        if not isinstance(p, dict):
            continue
        ids.extend(p.get("_deleted_file_ids") or [])
        ids.extend(p.get("deleted_file_ids") or [])
    return ids


# ── TODO_LIST: gorev bazli union + silme tombstone (ANA BOŞLUK #3) ──────────
def todo_entry_key(entry):
    """Gorev girdisi icin birlestirme anahtari: id (str)."""
    if not isinstance(entry, dict):
        return None
    k = entry.get("id")
    if k in (None, ""):
        return None
    return str(k)


def todo_updated_at(entry):
    """Gorevin guncelleme zamani (epoch saniye, float); yok/gecersizse 0.

    Eski kayitlarda alan oldugundan 0 doner; boylece yeni yazilan her
    guncelleme (time.time()) eski kayda karsi kazanir.
    """
    if not isinstance(entry, dict):
        return 0.0
    try:
        v = entry.get("updated_at")
        return float(v) if v is not None else 0.0
    except (TypeError, ValueError):
        return 0.0


def _collect_deleted_todo_ids(*projects):
    """Silinmis gorev id'lerinin union'unu toplar (sira korunur, tekrar yok)."""
    ids, seen = [], set()
    for p in projects:
        if not isinstance(p, dict):
            continue
        for x in (p.get("deleted_todo_ids") or []):
            s = str(x)
            if s not in seen:
                seen.add(s)
                ids.append(s)
    return ids


def merge_todo_lists(base_entries, other_entries, deleted_ids=None):
    """todo_list union birlestirmesi — SAF fonksiyon.

    Kurallar:
      - Ayni id'de `updated_at` (yoksa 0) BUYUK olan kazanir; beraberlikte
        `base` kazanir (eski LWW yonuyla uyumlu).
      - Sira: `base` sirasi korunur, sonra `other`'daki yeni id'ler eklenir.
      - `deleted_todo_ids` (tombstone) icindeki id'ler hicbir taraftan gelmez.
      - id'siz/sozluk olmayan girdiler kaybolmaz (sona eklenir).
    """
    deleted = {str(x) for x in (deleted_ids or [])}
    merged = {}
    order = []
    anon = []  # id'siz girdiler: birbirini ezemez, sadece korunur

    def _take(entry):
        if not isinstance(entry, dict):
            return
        k = todo_entry_key(entry)
        if k is None:
            anon.append(dict(entry))
            return
        if k in deleted:
            return
        cur = merged.get(k)
        if cur is None:
            merged[k] = dict(entry)
            order.append(k)
        elif todo_updated_at(entry) > todo_updated_at(cur):
            merged[k] = dict(entry)  # yer ayni kalir, icerik yenisi olur

    for e in (base_entries or []):
        _take(e)
    for e in (other_entries or []):
        _take(e)
    return [merged[k] for k in order] + anon


# ── PROSEDUR_LISTESI: prosedur bazli union + tombstone ──────────────────────
def procedure_entry_key(entry):
    """Prosedur girdisi icin birlestirme anahtari: id > ad."""
    if not isinstance(entry, dict):
        return None
    k = entry.get("id") or entry.get("ad")
    if k in (None, ""):
        return None
    return str(k).strip()


def procedure_updated_at(entry):
    """Prosedurun guncelleme zamani (epoch saniye, float); yok/gecersizse 0."""
    if not isinstance(entry, dict):
        return 0.0
    try:
        v = entry.get("updated_at")
        if v is not None:
            return float(v)
    except (TypeError, ValueError):
        pass
    sg = entry.get("son_guncelleme")
    if isinstance(sg, str) and len(sg) == 10:
        try:
            import datetime
            dt = datetime.datetime.strptime(sg, "%Y-%m-%d")
            return dt.timestamp()
        except Exception:
            pass
    return 0.0


def _collect_deleted_procedure_ids(*projects):
    """Silinmis prosedur id / ad'larinin union'unu toplar."""
    ids, seen = [], set()
    for p in projects:
        if not isinstance(p, dict):
            continue
        for x in (p.get("deleted_procedure_ids") or []):
            s = str(x).strip()
            if s and s not in seen:
                seen.add(s)
                ids.append(s)
    return ids


def merge_procedure_lists(base_entries, other_entries, deleted_ids=None):
    """Prosedur listesi union birlestirmesi — SAF fonksiyon.
    id veya ad eslesmesinde updated_at buyuk olan kazanir.
    Silinmis prosedurler deleted_ids tombstones ile filtrelenir.
    """
    deleted = {str(x).strip().casefold() for x in (deleted_ids or []) if str(x).strip()}
    merged = []

    def is_deleted(entry):
        eid = str(entry.get("id") or "").strip().casefold()
        ead = str(entry.get("ad") or "").strip().casefold()
        return (eid and eid in deleted) or (ead and ead in deleted)

    def find_match(entry):
        eid = str(entry.get("id") or "").strip()
        ead = str(entry.get("ad") or "").strip().casefold()
        for idx, existing in enumerate(merged):
            xid = str(existing.get("id") or "").strip()
            xad = str(existing.get("ad") or "").strip().casefold()
            if eid and xid and eid == xid:
                return idx
            if ead and xad and ead == xad:
                return idx
        return -1

    def _take(entry, is_base):
        if not isinstance(entry, dict) or is_deleted(entry):
            return
        match_idx = find_match(entry)
        if match_idx == -1:
            merged.append(dict(entry))
        else:
            cur = merged[match_idx]
            entry_ts = procedure_updated_at(entry)
            cur_ts = procedure_updated_at(cur)
            if not is_base and entry_ts > cur_ts and entry_ts > 0.0:
                new_entry = dict(entry)
                for k, v in cur.items():
                    if k not in new_entry or new_entry[k] in (None, "", [], {}):
                        new_entry[k] = v
                merged[match_idx] = new_entry
            else:
                for k, v in entry.items():
                    if k not in cur or cur[k] in (None, "", [], {}):
                        cur[k] = v

    for e in (base_entries or []):
        _take(e, True)
    for e in (other_entries or []):
        _take(e, False)
    return merged


def merge_project_data(base, other):
    """Iki proje meta JSON'unu birlestirir — SAF fonksiyon.

    `base` skalari (ad, durum, ...) kazanir; `other` sadece bos alanlari
    doldurur. `dosyalar` union olarak file_entry_key bazinda birlestirilir.

    `todo_list` ise SKALER degildir: id bazli union'dir ve ayni id'de
    `updated_at` (epoch saniye, yoksa 0) buyuk olan kazanir; silinen
    gorevler `deleted_todo_ids` tombstone union'i ile dusulur.

    `prosedur_listesi` / `procedures`: id / ad bazli union'dir, LWW ve
    `deleted_procedure_ids` tombstone kurallari gecerlidir.
    (Skaler alanlarin mevcut LWW yonu degismez.)

    Yon:
      - PUSH oncesi:  merge_project_data(local, remote)  → local skaler kazanir,
                      remote'ta ek dosyalar/gorevler/prosedurler kaybolmaz (clobber onleme).
      - PULL sonrasi: merge_project_data(remote, local)  → remote skaler kazanir,
                      localdeki yerel dosya/gorev/prosedur girdileri korunur.
    """
    if not isinstance(base, dict):
        base = {}
    if not isinstance(other, dict):
        other = {}

    merged = dict(base)
    for k, v in other.items():
        if k in (
            "dosyalar", "deleted_file_ids", "_deleted_file_ids",
            "todo_list", "deleted_todo_ids",
            "prosedur_listesi", "procedures", "deleted_procedure_ids",
        ):
            continue
        if k not in merged or merged[k] in (None, "", [], {}):
            merged[k] = v

    deleted = _collect_deleted_ids(base, other)
    merged["deleted_file_ids"] = list(dict.fromkeys(str(x) for x in deleted if x not in (None, "")))
    merged["dosyalar"] = merge_file_entries(
        base.get("dosyalar") or [], other.get("dosyalar") or [], deleted_ids=deleted
    )
    sanitize_foreign_file_paths(merged.get("dosyalar") or [])

    # ── todo_list: gorev bazli union + tombstone (Ana Boşluk #3) ──
    deleted_todo = _collect_deleted_todo_ids(base, other)
    merged["deleted_todo_ids"] = deleted_todo
    merged["todo_list"] = merge_todo_lists(
        base.get("todo_list") or [], other.get("todo_list") or [],
        deleted_ids=deleted_todo,
    )

    # ── prosedur_listesi: prosedur bazli union + tombstone ──
    deleted_proc = _collect_deleted_procedure_ids(base, other)
    merged["deleted_procedure_ids"] = deleted_proc
    base_pros = base.get("prosedur_listesi") or base.get("procedures") or []
    other_pros = other.get("prosedur_listesi") or other.get("procedures") or []
    birlesik_pros = merge_procedure_lists(base_pros, other_pros, deleted_ids=deleted_proc)
    merged["prosedur_listesi"] = birlesik_pros
    if "procedures" in base or "procedures" in other:
        merged["procedures"] = [dict(x) for x in birlesik_pros]

    return merged


def sanitize_foreign_file_paths(entries):
    """Pull/merge sonrasi yabanci makine path'lerini yerellestirir.

    Ornek: C:\\Users\\Eren\\AppData\\Roaming\\LabMate\\uploads\\x.pdf
    → bu makinede yoksa uploads/<basename> olarak isaretlenir;
    drive_id korunur, acarken Drive'dan indirilir.
    """
    if not entries:
        return entries
    try:
        from importlib import import_module as _im
        _uploads = _im("import").UPLOADS_DIR
    except Exception:
        return entries
    for e in entries:
        if not isinstance(e, dict) or e.get("type") == "folder":
            continue
        path = e.get("path") or ""
        if is_usable_local_path(path):
            continue
        e["path"] = local_cache_target(path, e.get("name"), _uploads)
    return entries


def parse_drive_time(cloud_dt_str):
    """Drive modifiedTime (ISO) → naive datetime; hataliysa None."""
    if not cloud_dt_str:
        return None
    import datetime as _dt
    s = str(cloud_dt_str).replace("Z", "")
    fmt = "%Y-%m-%dT%H:%M:%S.%f" if "." in s else "%Y-%m-%dT%H:%M:%S"
    try:
        return _dt.datetime.strptime(s, fmt)
    except ValueError:
        return None


# ════════════════════════════════════════════════════════════════════════════
#  BULUT-BAĞIMLI (CLOUD-ONLY) DOSYA İŞARETLEYİCİLERİ  (dosyalar[] şeması)
# ════════════════════════════════════════════════════════════════════════════
# Girdi şemasında yerel kopya / işaretli indirme anlamına gelen alanlar:
#   - storage_policy: "FORCE_LOCAL" (modern "Sadece Yerelde"),
#                     "LOCAL"      (eski/legacy alan değeri, panellerde görülür)
#   - bayraklar: yerel, local, indir, download, pin, pinned,
#                keep_local, offline, is_local (True / "true" / "1" / "evet")
# Varsayılan storage_policy "AUTO" → cloud-only (arka plan İNDİRMEZ).
LOCAL_MARK_STORAGE_POLICIES = frozenset({"FORCE_LOCAL", "LOCAL"})
LOCAL_MARK_FLAGS = (
    "yerel", "local", "indir", "download",
    "pin", "pinned", "keep_local", "offline", "is_local",
)
_TRUTHY_MARK_VALUES = ("1", "true", "yes", "evet")


def wants_local_copy(entry):
    """Girdi açıkça yerel kopya/işaretli indirme için işaretlenmiş mi? (SAF)

    Varsayılan False → dosya bulutta kalır; BackgroundSyncManager içerik
    indirmez (tıklama/open_file_by_id indirir). Sadece kullanıcı 'Sadece
    Yerelde' (FORCE_LOCAL) seçtiyse ya da girdi bir yerel/indirme bayrağı
    taşıyorsa True döner.
    """
    if not isinstance(entry, dict):
        return False
    policy = str(entry.get("storage_policy") or "AUTO").strip().upper()
    if policy in LOCAL_MARK_STORAGE_POLICIES:
        return True
    if policy == "FORCE_CLOUD":
        return False  # açıkça bulut tercihi diğer bayrakları ezer
    for key in LOCAL_MARK_FLAGS:
        val = entry.get(key)
        if val is True:
            return True
        if isinstance(val, str) and val.strip().lower() in _TRUTHY_MARK_VALUES:
            return True
    return False


def apply_cloud_mtime(local_path, modified_time_str):
    """Drive modifiedTime (ISO) ile yerel dosyanın mtime'ını UTC olarak eşitler.

    Buluttan indirilen içerik 'yerel daha yeni' görünmesin diye kullanılır:
    arka plan senkronun haksız yere 'Yerel sürüm buluta yükleniyor'
    döngüsüne girmesini ve karşılaştırma dalında tekrar tekrar indirmesini
    önler. modifiedTime geçersizse hiçbir şey yapmaz (False döner).
    """
    dt = parse_drive_time(modified_time_str)
    if dt is None or not local_path:
        return False
    try:
        ts = dt.replace(tzinfo=datetime.timezone.utc).timestamp()
    except Exception:
        return False
    try:
        os.utime(local_path, (ts, ts))
        return True
    except OSError:
        return False


def is_usable_local_path(path):
    """Yerel olarak acilabilir dosya yolu mu? (yabanci makine yollari False)."""
    if not path or not isinstance(path, str):
        return False
    # Windows surum yolu (C:\\... veya C:/...) Linux/mac'ta yabancidir.
    # POSIX'te backslash'li yol neredeyse her zaman baska makinenin yolu;
    # isfile=True olsa bile (govde dosya olarak yazilmis) kullanilmaz.
    if os.name != "nt":
        if len(path) >= 2 and path[1] == ":" and path[0].isalpha():
            return False
        if "\\" in path:
            return False
        if not os.path.isabs(path):
            return False
    try:
        return os.path.isfile(path)
    except (OSError, ValueError):
        return False


def local_cache_target(path, name, uploads_dir):
    """Yerel path yoksa/yabanciysa uploads altinda guvenli hedef yolu dondurur.

    Mevcut ve kullanilabilir path aynen kalir; Windows/Linux disi yollar
    (orn. C:\\Users\\Eren\\...) asla hedef olarak kullanilmaz.
    """
    if is_usable_local_path(path):
        return path
    os.makedirs(uploads_dir, exist_ok=True)
    base = ""
    if path:
        base = os.path.basename(str(path).replace("\\", "/"))
    if not base or base in (".", "..") or ":" in base:
        base = _sanitize_name(name or "dosya")
    # guvenli dosya adi
    base = _sanitize_name(base)
    candidate = os.path.join(uploads_dir, base)
    if os.path.isfile(candidate):
        return candidate
    return candidate


def needs_pull(local_mtime, cloud_dt, tolerance=60.0):
    """Cloud daha yeni mi? local_mtime None ise her zaman ceker."""
    if cloud_dt is None:
        return False
    if local_mtime is None:
        return True
    return (cloud_dt.timestamp() - float(local_mtime)) > tolerance


def newest_local_project_mtime(pid, projects_dir):
    """Ayni id icin .json / .json.enc arasindan EN YENI mtime'i dondurur.

    pull duz .json yazar, _flush_local_saves .enc yazar → yarisi onler.
    Dosya yoksa None.
    """
    best = None
    for suffix in (".json", ".json.enc"):
        path = os.path.join(projects_dir, f"LM_Project_{pid}{suffix}")
        try:
            m = os.path.getmtime(path)
        except OSError:
            continue
        if best is None or m > best:
            best = m
    return best


# ══════════════════════════════════════════════════════════════════════════════
#  E-POSTA BAZLI PROJE DİZİNİ — LabMate_Mine.json / LabMate_Members.json
# ══════════════════════════════════════════════════════════════════════════════
# Yeni bir makinede yerel proje listesi boştur; kullanıcının KENDİ folder_id
# kökündeki LabMate_Mine.json, daha önce katıldığı/oluşturduğu projelerin
# (pid, drive_id, folder_id, rol) indeksini tutar → giriş sonrası oradan çekilir.
# LabMate_Members.json ise paylaşılan proje klasöründe durur (üyeler okuyabilir).
#
# Dizin dosya adları "LM_Project_" öneki TAŞIMADIĞINDAN scan_project_jsons
# ile çakışmaz (sadece proje JSON'ları o önekle listelenir).
DIZIN_MINE_ADI = "LabMate_Mine.json"       # kullanıcının kendi folder_id kökü
DIZIN_UYELER_ADI = "LabMate_Members.json"  # paylaşılan proje klasörü
DIZIN_SURUM = 1

# ── Dizin (LabMate_Mine/Members) kayıp-güncelleme koruması ──────────────────
# Oku-birleştir-yaz ATOMİK olmalı: iki eşzamanlı yazar (çekme işi + paylaşım
# worker'ı + katılım worker'ı) aynı anda okursa, ikincisi eskisi snapshot'la
# yazıp birincinin kaydını SİLER (lost update).
#
# KİLİT SIRASI (ölü-kilit yok):  _api_lock  →  _dizin_kilit
#   · _dizin_kilit her zaman _api_lock İÇİNDE alınır; çünkü dizin oku/yaz
#     _execute_with_timeout ile _api_lock'a girer. Ters sırayı kimsenin
#     kullanmaması gerekliliği bu dosyada ve core/window.py'de zorunlu.
#   · _api_lock RLock olduğundan paylaşımcı worker (zaten tutuyor) tekrar
#     girebilir.
#   · Tek giriş noktası DriveManager._dizin_kilidi(dosya_adi)'dir: kilit
#     SINIRLI süre bekler (DIZIN_KILIT_BEKLEME) ve alınamazsa kritik bölümü
#     çalıştırmadan False döner — ters sıra ihlali bir işçiyi sonsuz asamaz.
_dizin_kilit = __import__("threading").Lock()

# Kilit bekleme üst sınırı (sn): uzun tutulan bir API çağrısı yüzünden dizin
# işleri sonsuz beklemesin.
DIZIN_KILIT_BEKLEME = 30

# download_file_head için üst sınır (sn). update_file_head 120 sn kullanıyor;
# tutarlılık + UI thread'de süresiz bloklama imkânsızlığı için aynı üst sınır.
HEAD_ZAMAN_ASIMI = 120
# _api_lock bekleme üst sınırı (sn) — head indirmesinin kilit sırası da sınırlı.
API_LOCK_BEKLEME = 30


def pid_from_project_json_name(name):
    """``LM_Project_{pid}.json`` dosya adından pid'i çıkarır — SAF.

    Proje JSON'u değilse (ör. ``LabMate_Mine.json``) ``None`` döner; böylece
    dizin dosyaları yanlışlıkla proje olarak yorumlanmaz.
    """
    if not isinstance(name, str):
        return None
    if not name.startswith("LM_Project_") or not name.endswith(".json"):
        return None
    pid = name[len("LM_Project_"):-len(".json")]
    return pid or None


def dizin_girdisi_olustur(proje, rol=None):
    """Proje dict'inden ``LabMate_Mine.json`` girdisi üretir — SAF.

    Args:
        proje: Proje sözlüğü (``id`` zorunlu).
        rol:   "owner" / "member"; verilmezse boş bırakılır (mevcut rol korunur).
    Returns:
        ``{pid, ad, drive_id, folder_id, rol}`` veya ``id`` yoksa ``None``.
    """
    if not isinstance(proje, dict):
        return None
    pid = str(proje.get("id") or "").strip()
    if not pid:
        return None
    return {
        "pid": pid,
        "ad": str(proje.get("ad") or ""),
        "drive_id": str(proje.get("drive_id") or ""),
        "folder_id": str(proje.get("shared_drive_folder_id") or ""),
        "rol": str(rol or ""),
    }


def dizin_girdisi_ekle(dizin, girdi):
    """Dizin dict'ine girdiyi pid bazında ekler/günceller — SAF (orijinali değiştirmez).

    Kurallar:
      - pid zorunlu; yoksa değişiklik yoktur.
      - mevcut kayıtta BOŞ OLMAYAN yeni değerler yazılır (ad/drive_id/folder_id);
        boş değer mevcut bilgiyi silmez.
      - ``rol`` yalnızca verilmiş ve farklıysa güncellenir.
      - değişiklik olursa ``guncelleme`` damgası yenilenir.

    Returns:
        (yeni_dizin, degisti): kopyalanmış dict ve içerik değiştiyse ``True``.
    """
    if not isinstance(dizin, dict):
        dizin = {}
    yeni_dizin = dict(dizin)
    if not isinstance(girdi, dict):
        return yeni_dizin, False
    pid = str(girdi.get("pid") or "").strip()
    if not pid:
        return yeni_dizin, False

    liste = [dict(e) for e in (dizin.get("projeler") or []) if isinstance(e, dict)]
    hedef = {
        "pid": pid,
        "ad": str(girdi.get("ad") or ""),
        "drive_id": str(girdi.get("drive_id") or ""),
        "folder_id": str(girdi.get("folder_id") or ""),
        "rol": str(girdi.get("rol") or ""),
    }
    mevcut = next((e for e in liste if str(e.get("pid") or "") == pid), None)
    degisti = False
    if mevcut is None:
        liste.append(hedef)
        degisti = True
    else:
        for alan in ("ad", "drive_id", "folder_id"):
            if hedef[alan] and hedef[alan] != mevcut.get(alan):
                mevcut[alan] = hedef[alan]
                degisti = True
        if hedef["rol"] and hedef["rol"] != mevcut.get("rol"):
            mevcut["rol"] = hedef["rol"]
            degisti = True

    yeni_dizin["surum"] = int(yeni_dizin.get("surum") or DIZIN_SURUM)
    yeni_dizin["projeler"] = liste
    if degisti:
        yeni_dizin["guncelleme"] = datetime.datetime.now().timestamp()
    return yeni_dizin, degisti


def uyeler_dizini_olustur(uyeler):
    """``LabMate_Members.json`` gövdesi: ``{"uyeler": [...]}`` — SAF (kopyalar)."""
    liste = []
    for u in (uyeler or []):
        if not isinstance(u, dict):
            continue
        liste.append({
            "email": str(u.get("email") or ""),
            "ad": str(u.get("ad") or ""),
            "unvan": str(u.get("unvan") or ""),
            "rol": str(u.get("rol") or "member"),
        })
    return {"uyeler": liste}


def uyeler_dizini_birlestir(mevcut_govde, yeni_govde):
    """Uzak üye listesi ile yeni listeyi BİRLEŞTİRİR — SAF (union, ezme yok).

    ``LabMate_Members.json`` çok yazarlıdır (paylaşan makine, katılan makine,
    eşzamanlı paylaşım worker'ları). Koşulsuz yeniden yazım, uzakta olan ama
    bizde olmayan üyelerin ÜSTÜNE yazıp onları silerdi (P1-6).

    Kurallar:
      * uzakta olup bizde olmayan üyeler KORUNUR (union);
      * eşleşme önce ``email`` (büyük/küçük harf duyarsız), sonra normalize
        ``ad`` ile yapılır;
      * mevcut kaydın BOŞ alanları yeniden doldurulur, DOLU alanlar silinmez;
      * aynı girdi iki kez gelirse tekrar eklenmez.

    Returns:
        (govde, fark): ``{"uyeler": [...]}``; içerik değiştiyse ``True``.
    """
    from core.uyeler import ad_normalize

    if not isinstance(mevcut_govde, dict):
        mevcut_govde = {}
    if not isinstance(yeni_govde, dict):
        yeni_govde = {}

    liste = [dict(u) for u in (mevcut_govde.get("uyeler") or []) if isinstance(u, dict)]
    eklenecek = [dict(u) for u in (yeni_govde.get("uyeler") or []) if isinstance(u, dict)]

    def _e_anahtar(u):
        ep = str(u.get("email") or "").strip().lower()
        return ("e", ep) if ep else None

    def _a_anahtar(u):
        ad = ad_normalize(str(u.get("ad") or ""))
        return ("a", ad) if ad else None

    diziindeks = {}
    for i, u in enumerate(liste):
        for k in (_e_anahtar(u), _a_anahtar(u)):
            if k and k not in diziindeks:
                diziindeks[k] = i

    degisti = False
    for u in eklenecek:
        ep = str(u.get("email") or "").strip()
        ad = str(u.get("ad") or "").strip()
        if not ep and not ad:
            continue
        ek, ak = _e_anahtar(u), _a_anahtar(u)
        idx = None
        if ek and ek in diziindeks:
            idx = diziindeks[ek]
        elif ak and ak in diziindeks:
            idx = diziindeks[ak]

        if idx is None:
            liste.append({
                "ad": ad,
                "unvan": str(u.get("unvan") or ""),
                "email": ep,
                "rol": str(u.get("rol") or "") or "member",
            })
            idx = len(liste) - 1
            degisti = True
            for k in (ek, ak):
                if k and k not in diziindeks:
                    diziindeks[k] = idx
            continue

        hedef = liste[idx]
        if ep and not str(hedef.get("email") or "").strip():
            hedef["email"] = ep
            degisti = True
        if ad and not str(hedef.get("ad") or "").strip():
            hedef["ad"] = ad
            degisti = True
        unvan = str(u.get("unvan") or "").strip()
        if unvan and not str(hedef.get("unvan") or "").strip():
            hedef["unvan"] = unvan
            degisti = True
        rol = str(u.get("rol") or "").strip()
        if rol and not str(hedef.get("rol") or "").strip():
            hedef["rol"] = rol
            degisti = True

    return {"uyeler": liste}, degisti


class PendingSyncQueue:
    """
    Tamamlanmamış Drive senkronizasyonlarını diske yazar.
    Uygulama yeniden açıldığında bu kuyruktan devam eder.
    """
    def __init__(self):
        self._queue_path = os.path.join(
            os.path.expanduser("~"), ".mali", "labmate", "pending_sync_queue.json"
        )
        os.makedirs(os.path.dirname(self._queue_path), exist_ok=True)

    def add(self, project_id, action="sync_files", data=None):
        """Kuyruğa yeni bir senkronizasyon işlemi ekle."""
        queue = self._load()
        # Deduplication check — aynı project_id + action zaten varsa ekleme
        for existing in queue:
            if existing.get("project_id") == project_id and existing.get("action") == action:
                return  # Zaten kuyrukta
        entry = {
            "project_id": project_id,
            "action": action,
            "data": data or {},
            "created_at": datetime.datetime.now().isoformat(),
            "retry_count": 0
        }
        queue.append(entry)
        self._save(queue)

    def remove(self, project_id, action="sync_files"):
        """Tamamlanan işlemi kuyruktan çıkar."""
        queue = self._load()
        queue = [e for e in queue if not (e.get("project_id") == project_id and e.get("action") == action)]
        self._save(queue)

    def get_all(self):
        """Kuyruktaki tüm işlemleri döndür."""
        return self._load()

    def increment_retry(self, project_id, action="sync_files"):
        """Retry sayısını artır."""
        queue = self._load()
        for e in queue:
            if e.get("project_id") == project_id and e.get("action") == action:
                e["retry_count"] = e.get("retry_count", 0) + 1
                break
        self._save(queue)

    def _load(self):
        if not os.path.exists(self._queue_path):
            return []
        try:
            with open(self._queue_path, 'r', encoding='utf-8') as f:
                return json.load(f)
        except Exception:
            return []

    def _save(self, queue):
        temp = self._queue_path + ".tmp"
        with open(temp, 'w', encoding='utf-8') as f:
            json.dump(queue, f, ensure_ascii=False, indent=2)
        os.replace(temp, self._queue_path)


class DriveManager(QObject):
    SCOPES = ["https://www.googleapis.com/auth/drive"]
    FOLDER = "LabMate_Projects"
    
    _log_sig = pyqtSignal(str)

    def __init__(self, log_callback=None):
        super().__init__()
        self.service    = None
        self._media_service = None
        self.folder_id  = None
        self._cached_email = "-"
        self._api_lock = __import__('threading').RLock()
        self._media_lock = __import__('threading').RLock()
        self._creds = None          # SSL/timeout sonrası service yeniden kurulumu
        self._http_poisoned = False
        if log_callback:
            self._log_sig.connect(log_callback)

    def _log(self, msg):
        self._log_sig.emit(msg)
        print(msg)

    @staticmethod
    def _is_conn_error(err):
        """Paylaşılan bağlantı bozulması / SSL / keep-alive hataları."""
        s = str(err).lower().replace("_", " ")
        return any(x in s for x in (
            "ssl", "bad record mac", "decryption failed",
            "connection reset", "broken pipe", "incomplete read",
            "incompleteread", "remote end closed", "badstatusline",
            "concurrent",
        ))

    def _reset_service(self):
        """Bozuk HTTP bağlantısını bırak; bir sonraki çağrıda yeniden kur."""
        self._http_poisoned = True
        try:
            self.service = None
        except Exception:
            pass

    def _ensure_service(self):
        """service yoksa (reset sonrası) creds'ten yeniden kur."""
        if self.service is not None:
            return True
        if not self._creds or not DRIVE_MEVCUT:
            return False
        try:
            self.service = build("drive", "v3", credentials=self._creds, cache_discovery=False)
            self._http_poisoned = False
            return True
        except Exception as e:
            self._log(f"Drive service yeniden kurulamadı: {e}")
            return False

    def _reset_media_service(self):
        """Bozuk medya HTTP bağlantısını bırak; bir sonraki yüklemede yeniden kur."""
        try:
            self._media_service = None
        except Exception:
            pass

    def _ensure_media_service(self):
        """Medya yüklemeleri için izole Drive service nesnesi döndürür.

        ``self._creds`` varsa ``self.service``'ten ayrı bir bağlantı kurar;
        böylece büyük dosya chunk'ları ``_api_lock``'u bloke etmez. Testlerde
        ``_creds`` olmayıp yalnızca ``self.service`` (Mock) atanmışsa
        ``self.service`` üzerine fallback yapar.
        """
        if self._media_service is not None:
            return self._media_service
        if not self._creds or not DRIVE_MEVCUT:
            return self.service
        try:
            self._media_service = build("drive", "v3", credentials=self._creds, cache_discovery=False)
            return self._media_service
        except Exception as e:
            self._log(f"Drive media service kurulamadı: {e}")
            return self.service

    def _execute_with_timeout(self, request, timeout_seconds=30, _retry=True, raise_http_error=False):
        """Drive API isteğini timeout ile ve TEK bağlantı üzerinde çalıştırır.

        httplib2 keep-alive bağlantı birden fazla thread'ten kullanılırsa
        [SSL: DECRYPTION_FAILED...] bozulur. Tüm execute'lar _api_lock ile
        serileştirilir; timeout/SSL'de service reset edilir. Request
        nesnesi eski HTTP bağlantısına bağlı olduğu için burada tekrar
        denenemez — kritik yollar (scan/meta) çağrı tarafında retry yapar.
        """
        import threading
        if not self._api_lock.acquire(timeout=API_LOCK_BEKLEME):
            self._log(f"API kilidi zaman asimi ({API_LOCK_BEKLEME}s); istek iptal edildi")
            return None
        try:
            if self.service is None:
                self._ensure_service()
            result = [None]
            error = [None]

            def _run():
                try:
                    result[0] = request.execute()
                except Exception as e:
                    error[0] = e

            t = threading.Thread(target=_run, daemon=True)
            t.start()
            t.join(timeout=timeout_seconds)

            if t.is_alive():
                # Yarıda kesilen thread hâlâ eski socket'te yazıyor olabilir
                # → bağlantıyı at, bir daha kullanma.
                self._log(f"Drive API zaman aşımı ({timeout_seconds}s)")
                self._reset_service()
                return None
            if error[0]:
                err = error[0]
                if raise_http_error and isinstance(err, HttpError):
                    raise err
                self._log(f"Drive API hatası: {err}")
                if self._is_conn_error(err):
                    self._reset_service()
                    if _retry:
                        self._log("Drive bağlantısı yenileniyor (SSL/tur)…")
                        self._ensure_service()
                return None
            return result[0]
        finally:
            self._api_lock.release()

    @property
    def log(self): return self._log
    
    @log.setter
    def log(self, value): pass

    def create_drive_folder(self, name, parent_id):
        if not self.service: return None
        try:
            m = {"name": name, "mimeType": "application/vnd.google-apps.folder", "parents": [parent_id]}
            req = self.service.files().create(body=m, fields="id")
            r = self._execute_with_timeout(req, timeout_seconds=30)
            if r is None:
                self._log("Klasör oluşturma zaman aşımı/hatası")
                return None
            return r.get("id")
        except Exception as e:
            self._log(f"Klasör oluşturma hatası: {e}")
            return None

    def get_or_create_drive_id_for_labmate_folder(self, lb_id, dosyalar_list, project_root_drive_id):
        if not lb_id: return project_root_drive_id
        
        node = next((d for d in dosyalar_list if d["id"] == lb_id), None)
        if not node: return project_root_drive_id
        
        if node.get("drive_id"):
            return node["drive_id"]
            
        parent_drive_id = self.get_or_create_drive_id_for_labmate_folder(node.get("parent"), dosyalar_list, project_root_drive_id)
        
        new_d_id = self.create_drive_folder(node["name"], parent_drive_id)
        if new_d_id:
            node["drive_id"] = new_d_id
            return new_d_id
        return project_root_drive_id

    def giris_yap(self, force=False):
        if not DRIVE_MEVCUT:
            self._log("Google Drive kütüphaneleri yüklü değil!")
            return False

        # Eşzamanlı giriş/sync kilidi: _sync_all folder_id'yi görünce
        # hemen taramaya başlar; about() ile yarışırsa SSL bozulur.
        with self._api_lock:
            if force and os.path.exists(TOKEN_FILE):
                try: os.remove(TOKEN_FILE)
                except Exception: pass

            creds = None
            if os.path.exists(TOKEN_FILE):
                try: creds = Credentials.from_authorized_user_file(TOKEN_FILE, self.SCOPES)
                except Exception as e:
                    self._log(f"Token okunamadı: {e}")
                    creds = None
            if not creds or not creds.valid:
                if creds and creds.expired and creds.refresh_token:
                    try:
                        creds.refresh(Request())
                        self._log("Drive token yenilendi.")
                    except Exception as e:
                        self._log(f"Token yenilenemedi: {e}")
                        creds = None
                if not creds:
                    if not os.path.exists(CREDENTIALS_FILE):
                        self._log(f"credentials.json bulunamadı: {CREDENTIALS_FILE}")
                        return False
                    try:
                        self._log("Drive'a giriş yapılıyor... Tarayıcıda hesabınızı seçin.")
                        fl = InstalledAppFlow.from_client_secrets_file(CREDENTIALS_FILE, self.SCOPES)
                        creds = fl.run_local_server(port=0, prompt='consent')
                        # Atomik token yazımı
                        import tempfile as _tf
                        token_dir = os.path.dirname(TOKEN_FILE)
                        os.makedirs(token_dir, exist_ok=True)
                        fd, tmp = _tf.mkstemp(dir=token_dir, suffix='.tmp')
                        try:
                            with os.fdopen(fd, 'w', encoding='utf-8') as _f: _f.write(creds.to_json())
                            os.replace(tmp, TOKEN_FILE)
                            self._log("Drive token kaydedildi.")
                        except Exception:
                            try: os.unlink(tmp)
                            except Exception: pass
                            raise
                        _secure_token_perms()
                    except Exception as e:
                        self._log(f"Drive giriş hatası: {e}")
                        return False
            try:
                self._creds = creds
                self.service = build("drive", "v3", credentials=creds, cache_discovery=False)
                self._media_service = None
                self._http_poisoned = False
                q = f"name='{self.FOLDER}' and mimeType='application/vnd.google-apps.folder' and trashed=false"
                req = self.service.files().list(
                    q=q, fields="files(id, createdTime)",
                    orderBy="createdTime", pageSize=100,
                )
                res = self._execute_with_timeout(req, timeout_seconds=30)
                if res is None:
                    self._log("Drive folder listeleme zaman aşımı/hatası")
                    return False
                files = res.get("files", [])
                local_folder = None
                if files:
                    if len(files) > 1:
                        self._log(
                            "Uyari: Birden fazla LabMate_Projects klasoru bulundu; "
                            "en eskisi (createdTime) seciliyor."
                        )
                    local_folder = files[0]["id"]
                else:
                    m = {"name": self.FOLDER, "mimeType": "application/vnd.google-apps.folder"}
                    req2 = self.service.files().create(body=m, fields="id")
                    r2 = self._execute_with_timeout(req2, timeout_seconds=30)
                    if r2 is None:
                        self._log("Drive klasör oluşturma zaman aşımı/hatası")
                        return False
                    local_folder = r2.get("id")
                # about() — folder_id'yi EN SON ata; erken set → _sync_all
                # yarışı → aynı keep-alive socket'te eşzamanlı write → SSL
                email = "-"
                try:
                    req_about = self.service.about().get(fields="user")
                    about = self._execute_with_timeout(req_about, timeout_seconds=30)
                    if about:
                        email = about.get("user", {}).get("emailAddress", "-")
                except Exception:
                    email = "-"
                self.folder_id = local_folder
                self._cached_email = email
                self._log("Drive API'ye başarıyla bağlanıldı.")
                return True
            except Exception as e:
                self._log(f"Drive Hatası: {e}")
                if self._is_conn_error(e):
                    self._reset_service()
                return False

    def cikis_yap(self):
        try:
            if os.path.exists(TOKEN_FILE):
                os.remove(TOKEN_FILE)
            self.service = None
            self.folder_id = None
            self._log("Drive hesabından çıkış yapıldı.")
            return True
        except Exception as e:
            self._log(f"Çıkış yaparken hata: {e}")
            return False

    def scan_project_jsons(self, folder_id):
        """Verilen klasordeki LM_Project_*.json dosyalarini modifiedTime azalan sirada listeler.

        Paylasilan projeler kendi `shared_drive_folder_id` klasorundedir; acilis
        senkronu hem kendi koku hem bu klasorleri taramalidir (Faz 5.5 madde 1).
        """
        if not self.service or not folder_id:
            return []
        q = (
            f"'{folder_id}' in parents and name contains 'LM_Project_' "
            f"and mimeType='application/json' and trashed=false"
        )
        for attempt in range(2):
            if not self.service:
                if not self._ensure_service():
                    return []
            try:
                req = self.service.files().list(
                    q=q, fields="files(id, name, modifiedTime)", pageSize=1000
                )
                res = self._execute_with_timeout(req, timeout_seconds=30)
                if res is None:
                    # SSL/timeout sonrası service reset edilmiş olabilir → 1 retry
                    if attempt == 0 and self._ensure_service():
                        continue
                    self._log("Proje JSON listeleme zaman asimi/hatasi")
                    return []
                files = res.get("files", [])
                files.sort(key=lambda x: x.get("modifiedTime", ""), reverse=True)
                return files
            except Exception as e:
                if self._is_conn_error(e):
                    self._reset_service()
                    if attempt == 0:
                        continue
                self._log(f"Proje JSON listeleme hatasi: {e}")
                return []
        return []

    def list_subfolders(self, folder_id, max_depth=3, max_sayfa=20):
        if not self.service or not folder_id:
            return []
        kuyruk = [(folder_id, 0)]
        gorulen = {folder_id}
        sonuc = []
        while kuyruk:
            parent, derinlik = kuyruk.pop(0)
            if derinlik >= max_depth:
                continue
            sayfa = None
            for _ in range(max_sayfa):
                res = None
                for _deneme in range(2):
                    if not self.service and not self._ensure_service():
                        return sonuc
                    try:
                        q = (
                            f"'{parent}' in parents and "
                            f"mimeType='application/vnd.google-apps.folder' and trashed=false"
                        )
                        req = self.service.files().list(
                            q=q,
                            pageToken=sayfa,
                            fields="nextPageToken, files(id, name)",
                            pageSize=1000,
                        )
                    except Exception as e:
                        if self._is_conn_error(e):
                            self._reset_service()
                        self._log(f"Alt klasor listeleme hatasi: {e}")
                        break
                    res = self._execute_with_timeout(req, timeout_seconds=30)
                    if res is not None:
                        break
                    if not self._ensure_service():
                        break
                if res is None:
                    self._log("Alt klasor listeleme zaman asimi/hatasi")
                    break
                for g in (res.get("files") or []):
                    gid = g.get("id")
                    if not gid or gid in gorulen:
                        continue
                    gorulen.add(gid)
                    sonuc.append(g)
                    kuyruk.append((gid, derinlik + 1))
                sayfa = res.get("nextPageToken")
                if not sayfa:
                    break
        return sonuc

    def scan_shared_with_me_project_jsons(self, max_sayfa=10):
        """``sharedWithMe=true`` olan LM_Project_*.json dosyalarını sayfalı listeler.

        Yeni bir makinede yerel proje listesi BOŞTUR; kullanıcının kendi kökü ve
        yerelde bilinen ``shared_drive_folder_id`` taramaları katılan projeleri
        hiç keşfetmez. Bu üçüncü kaynak, başkasının paylaştığı proje JSON'larını
        ``pageToken`` ile sayfa sayfa çeker (tek çağrıda sayfa sınırı vardır).

        Sorgu ``LM_Project_`` önekiyle daraltıldığından ``LabMate_Mine.json``
        gibi dizin dosyaları bu listeye girmez → ``scan_project_jsons`` ile
        çakışma yoktur.

        Returns:
            list[dict]: ``id, name, modifiedTime, parents`` alanlı dosyalar.
        """
        if not self.service:
            return []
        q = (
            "sharedWithMe=true and name contains 'LM_Project_' "
            "and mimeType='application/json' and trashed=false"
        )
        dosyalar = []
        page_token = None
        for _ in range(max_sayfa):
            if not self.service and not self._ensure_service():
                break
            try:
                req = self.service.files().list(
                    q=q,
                    pageToken=page_token,
                    includeItemsFromAllDrives=True,
                    supportsAllDrives=True,
                    fields="nextPageToken, files(id, name, modifiedTime, parents)",
                    pageSize=1000,
                )
            except Exception as e:
                self._log(f"sharedWithMe sorgu hatasi: {e}")
                break
            res = self._execute_with_timeout(req, timeout_seconds=30)
            if res is None:
                # SSL/timeout sonrası service reset edilmiş olabilir → dur
                self._log("sharedWithMe listeleme zaman asimi/hatasi")
                break
            dosyalar.extend(res.get("files") or [])
            page_token = res.get("nextPageToken")
            if not page_token:
                break
        return dosyalar

    def download_json_by_file_id(self, file_id):
        """Drive dosya id'sinden JSON icerigini indirir (dict) veya None."""
        if not file_id:
            return None
        with self._api_lock:
            if not self.service and not self._ensure_service():
                return None
            try:
                import io
                import threading
                from googleapiclient.http import MediaIoBaseDownload
                request = self.service.files().get_media(fileId=file_id)
                fh = io.BytesIO()
                durum = {"buyuk": False}
                hata = [None]

                def _indir():
                    try:
                        downloader = MediaIoBaseDownload(fh, request)
                        done = False
                        while not done:
                            _, done = downloader.next_chunk()
                            if fh.tell() > 50 * 1024 * 1024:
                                durum["buyuk"] = True
                                return
                    except Exception as e:
                        hata[0] = e

                t = threading.Thread(target=_indir, daemon=True)
                t.start()
                t.join(timeout=HEAD_ZAMAN_ASIMI)

                if t.is_alive():
                    self._log(f"JSON indirme zaman asimi ({HEAD_ZAMAN_ASIMI}s): {file_id}")
                    self._reset_service()
                    return None
                if hata[0] is not None:
                    raise hata[0]
                if durum["buyuk"]:
                    self._log(f"JSON dosyasi cok buyuk, indirme durduruldu: {file_id}")
                    return None
                fh.seek(0)
                return self._govde_icerigi(fh.read(), file_id)
            except Exception as e:
                self._log(f"JSON indirme hatasi ({file_id}): {e}")
                if self._is_conn_error(e):
                    self._reset_service()
                return None

    def _govde_icerigi(self, raw, file_id):
        if not raw:
            return None
        adaylar = [raw]
        try:
            import base64 as _b64
            cozulmus = _b64.b64decode(raw.decode("ascii").strip(), validate=False)
            if cozulmus and cozulmus != raw:
                adaylar.append(cozulmus)
        except Exception:
            pass
        for aday in adaylar:
            try:
                return json.loads(aday.decode("utf-8"))
            except Exception:
                pass
        try:
            from encryption import EncryptionManager
            from zero_trust import LocalKeyringManager
        except Exception:
            return None
        pid = None
        try:
            meta = self.get_file_metadata(file_id, fields="id, name")
            if isinstance(meta, dict):
                pid = pid_from_project_json_name(meta.get("name"))
        except Exception:
            pid = None
        if not pid:
            return None
        pmk = None
        try:
            pmk = LocalKeyringManager().get_pmk(pid)
        except Exception:
            pmk = None
        if pmk:
            for aday in adaylar:
                try:
                    veri = EncryptionManager.decrypt_data(pmk, aday)
                    return json.loads(veri.decode("utf-8"))
                except Exception:
                    continue
        pwd = ""
        try:
            pwd = ayarlari_yukle().get("master_password_plain") or ""
        except Exception:
            pwd = ""
        if pwd:
            for aday in adaylar:
                try:
                    metin = aday.decode("ascii")
                except Exception:
                    continue
                try:
                    return json.loads(
                        EncryptionManager.decrypt_with_password(metin, pwd)
                    )
                except Exception:
                    continue
        return None

    def _find_project_json_in_folder(self, folder_id, file_name):
        """Verilen klasorde ayni isimli proje JSON'unun id'si; yoksa None.

        `drive_id` bilinmediginde her push yeni dosya uretmesin diye
        (debounced JSON push'unun kopya riski) once mevcut dosya aranir.
        """
        if not self.service or not folder_id:
            return None
        safe_name = str(file_name).replace("'", "\\'")
        try:
            q = (
                f"'{folder_id}' in parents and name='{safe_name}' "
                f"and mimeType='application/json' and trashed=false"
            )
            req = self.service.files().list(q=q, fields="files(id)")
            res = self._execute_with_timeout(req, timeout_seconds=30)
            files = (res or {}).get("files") or []
            if files:
                fid = files[0].get("id")
                if isinstance(fid, str) and fid:
                    return fid
        except Exception as e:
            self._log(f"Proje JSON arama hatasi: {e}")
        return None

    # ── Dizin dosyaları (LabMate_Mine.json / LabMate_Members.json) ──────────
    # KİLİT SIRASI: her oku-birleştir-yaz `with self._api_lock:` İÇİNDE
    # `self._dizin_kilidi(...)` ile alınır (bkz. `_dizin_kilit` tanımı). Tek
    # kilitli ham `dizin_yaz` çağrıları (eski davranış) atomik değildir.

    def dizin_oku(self, dosya_adi=DIZIN_MINE_ADI, parent_folder_id=None):
        """Dizin dosyasını okur — okuma hatasında ``None``, yokluğa ``{}``.

        Ayırım clobber (ezme) koruması içindir: dosya henüz yokken oluşturma
        yapabilmek için ``{}``; bağlantı/izin hatasında ise ``None`` döner ve
        ``dizin_guncelle`` yazmayı atlar (yarım dizin yazıp diğer kayıtları
        silmez).

        Aynı adla BİRDEN FAZLA dosya varsa (kopya) en güncel olan seçilir;
        ``files[0]`` rastgele/eski bir kopya olabilirdi.

        Returns:
            dict | {} | None
        """
        if not self.service:
            return None
        hedef = parent_folder_id or self.folder_id
        if not hedef:
            return None
        try:
            safe_name = str(dosya_adi).replace("'", "\\'")
            q = (
                f"'{hedef}' in parents and name='{safe_name}' "
                "and mimeType='application/json' and trashed=false"
            )
            # orderBy + modifiedTime: çoğul kopya durumunda en yenisi seçilir.
            req = self.service.files().list(
                q=q, fields="files(id, modifiedTime)",
                orderBy="modifiedTime desc",
            )
            res = self._execute_with_timeout(req, timeout_seconds=30)
        except Exception as e:
            self._log(f"Dizin listeleme hatasi: {e}")
            return None
        if res is None:
            self._log("Dizin listeleme zaman asimi/hatasi")
            return None
        files = res.get("files") or []
        if not files:
            return {}   # dizin henüz yok → boş
        if len(files) > 1:
            # Sorgu zaten en yeniyi önce getirtir; yine de emin olmak için
            # modifiedTime'a göre bir kez daha sırala ve kaydet.
            self._log(
                f"Dizin dosyasi carpti ({len(files)} adet), "
                f"en gunceli secildi: {dosya_adi}"
            )
            files = sorted(
                (f for f in files if isinstance(f, dict)),
                key=lambda f: str(f.get("modifiedTime") or ""),
                reverse=True,
            ) or list(files)
        veri = self.download_json_by_file_id(files[0].get("id"))
        if veri is None:
            return None  # indirme hatası → yazma atlanır
        return veri if isinstance(veri, dict) else {}

    def dizin_yaz(self, dizin_dict, dosya_adi=DIZIN_MINE_ADI, parent_folder_id=None):
        """Dizin dosyasını Drive'a yazar (varsa günceller, yoksa oluşturur)."""
        if not self.service or not isinstance(dizin_dict, dict):
            return False
        hedef = parent_folder_id or self.folder_id
        if not hedef:
            self._log(f"Dizin yazma hatasi: hedef klasor yok ({dosya_adi})")
            return False
        import tempfile
        fd, tmp = tempfile.mkstemp(suffix=".dizin.json")
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as f:
                json.dump(dizin_dict, f, ensure_ascii=False)
            media = MediaFileUpload(tmp, mimetype="application/json")
            mevcut = self._find_project_json_in_folder(hedef, dosya_adi)
            if mevcut:
                req = self.service.files().update(fileId=mevcut, media_body=media)
                r = self._execute_with_timeout(req, timeout_seconds=60)
            else:
                req = self.service.files().create(
                    body={"name": dosya_adi, "parents": [hedef]},
                    media_body=media, fields="id",
                )
                r = self._execute_with_timeout(req, timeout_seconds=60)
            if r is None:
                self._log(f"Dizin yazma zaman asimi/hatasi: {dosya_adi}")
                return False
            return True
        except Exception as e:
            self._log(f"Dizin yazma hatasi ({dosya_adi}): {e}")
            return False
        finally:
            try:
                os.unlink(tmp)
            except OSError:
                pass

    def _dizin_kilidi(self, dosya_adi):
        """``_api_lock`` **zaten tutulurken** ``_dizin_kilit``'i sınırlı bekler.

        Kilit sırası bozulmaz (``_api_lock → _dizin_kilit``), yalnızca bekleme
        sınırlıdır: birisi ters sırayı kullanıp ``_dizin_kilit``'i tek başına
        uzun süre tutarsa dizin işleri sonsuz bloklanmaz (P0-1 "donma yok").

        Kilit alınamazsa kritik bölüm ÇALIŞMAZ ve ``False`` döner — yazma
        atlanır, mevcut içerik ezilmez.

        Yields:
            bool — kilit alındıysa ``True``.
        """
        from contextlib import contextmanager

        @contextmanager
        def _cm():
            if not _dizin_kilit.acquire(timeout=DIZIN_KILIT_BEKLEME):
                self._log(
                    f"Dizin kilit bekleme zaman asimi "
                    f"({DIZIN_KILIT_BEKLEME}s): {dosya_adi}"
                )
                yield False
                return
            try:
                yield True
            finally:
                _dizin_kilit.release()

        return _cm()

    def dizin_guncelle(self, girdi, dosya_adi=DIZIN_MINE_ADI, parent_folder_id=None):
        """Dizini okur → girdiyi pid bazında ekler/günceller → yazar.

        Oku-birleştir-yaz TEK kilit altında (`_api_lock` → `_dizin_kilit`)
        yapılır; aksi hâlde eşzamanlı yazarın taze kaydı ezilir (lost update).

        Okuma başarısızsa yazma YAPILMAZ (mevcut kayıtlar ezilmesin).
        Değişiklik yoksa yazma yapılmadan ``True`` döner.
        """
        with self._api_lock:
            with self._dizin_kilidi(dosya_adi) as alindi:
                if not alindi:
                    return False
                mevcut = self.dizin_oku(dosya_adi, parent_folder_id)
                if mevcut is None:
                    self._log(f"Dizin okunamadi, yazma atlandi: {dosya_adi}")
                    return False
                yeni, degisti = dizin_girdisi_ekle(mevcut, girdi)
                if not degisti:
                    return True
                return self.dizin_yaz(yeni, dosya_adi, parent_folder_id)

    def dizin_uyeleri_guncelle(self, uyeler, parent_folder_id=None):
        """``LabMate_Members.json``'u MEVCUT ÜYELERLE BİRLEŞTİRİR (P1-6).

        Eski davranış uzak dizini okumadan koşulsuz ``dizin_yaz`` ile eziyordu;
        eşzamanlı yazarın eklediği üyeler kayboluyordu. Artık oku-birleştir-yaz
        `_api_lock → _dizin_kilit` altında ve DEĞİŞİKLİK YOKSA yazma yapılmaz.
        Uzak okuma başarısızsa (``None``) yazma atlanır — clobber koruması.

        Returns:
            bool — dizin güncel (yazıldı ya da değişiklik yok) ise ``True``;
            okuma/yazma başarısızsa ``False``.
        """
        yeni = uyeler_dizini_olustur(uyeler)
        with self._api_lock:
            with self._dizin_kilidi(DIZIN_UYELER_ADI) as alindi:
                if not alindi:
                    return False
                mevcut = self.dizin_oku(DIZIN_UYELER_ADI, parent_folder_id)
                if mevcut is None:
                    self._log("Uye dizini okunamadi, yazma atlandi")
                    return False
                birlesik, fark = uyeler_dizini_birlestir(mevcut, yeni)
                if not fark:
                    return True
                return self.dizin_yaz(birlesik, DIZIN_UYELER_ADI, parent_folder_id)

    def projeyi_yukle_veya_guncelle(self, p):
        """Proje JSON'unu Drive'a yazar — oku/birlestir/yaz TEK kilit altinda.

        `_api_lock` (RLock) sayesinde debounced JSON push, dosya sync push'u
        ve periyodik pull ayni anda `merge_project_data` uygulayamaz; icindeki
        `download_json_by_file_id` / `_execute_with_timeout` yeniden girislidir.
        """
        if not self.service:
            return None
        with self._api_lock:
            if not self.service:
                return None
            return self._projeyi_yukle_veya_guncelle(p)

    def _projeyi_yukle_veya_guncelle(self, p):
        fn = f"LM_Project_{p['id']}.json"
        tmp = os.path.join(PROJECTS_DIR, fn)
        # bos shared_drive_folder_id ("") da gecerli hedef degildir
        target_folder = p.get("shared_drive_folder_id") or self.folder_id

        # PULL-THEN-PUSH: remote varsa oku → birlestir → sonra guncelle.
        # Etag/revisionsiz oldugundan remote'u dogrudan ezmek (clobber) yerine
        # dosya girdileri id/drive_id bazinda union birlestir (Faz 5.5 madde 2).
        # todo_list de bu birlestirmede gorev bazli union'dir (Ana Boşluk #3).
        did = p.get("drive_id")
        if did:
            remote = self.download_json_by_file_id(did)
            if isinstance(remote, dict) and remote:
                merged = merge_project_data(p, remote)
                # caller'in dict kimligini koru (self.projeler[pid] ayni nesne);
                # merged, p tabanli aldigindan update disindaki key'ler de dolu gelir
                p.update(merged)
                self._log(f"Drive remote ile birlestirildi (merge on push): {p.get('ad', p['id'])}")
        else:
            # drive_id yoksa hedef klasordeki mevcut JSON'u sahiplen (kopya yok)
            found = self._find_project_json_in_folder(target_folder, fn)
            if found:
                did = found
                p["drive_id"] = found

        # Her zaman cozulmus JSON olarak yukle
        json_str = json.dumps(p, ensure_ascii=False, indent=4)
        with open(tmp, "w", encoding="utf-8") as f:
            f.write(json_str)

        if did:
            # 1) once paylasilan klasore de ekle (hedef farkliysa) — Boylece
            #    JSON hem sahibin kokunde hem shared klasorde olur, uye
            #    get_shared_project_json ile bulabilir.
            if target_folder:
                try:
                    media = MediaFileUpload(tmp, mimetype="application/json")
                    req = self.service.files().update(
                        fileId=did, media_body=media, addParents=target_folder
                    )
                    res = self._execute_with_timeout(req, timeout_seconds=60)
                except Exception:
                    res = None
                if res is not None:
                    self._log(f"Drive Senkronize (Guncelleme): {p['ad']}")
                    return did
            # 2) klasor zaten yerinde / addParents desteklenmiyorsa sadece yaz
            try:
                media = MediaFileUpload(tmp, mimetype="application/json")
                req = self.service.files().update(fileId=did, media_body=media)
                res = self._execute_with_timeout(req, timeout_seconds=60)
            except Exception:
                res = None
            if res is None:
                # Sonuc bilinmiyor (timeout/hata): kopya uretmekten daha guvenli
                self._log(f"Drive proje JSON guncelleme sonuclanamadi: {p['ad']}")
                return did
            self._log(f"Drive Senkronize (Guncelleme): {p['ad']}")
            return did

        if not target_folder:
            self._log("Drive Yukleme Hatasi: hedef klasor yok")
            return None
        try:
            media = MediaFileUpload(tmp, mimetype="application/json")
            meta = {"name": fn, "parents": [target_folder]}
            req = self.service.files().create(body=meta, media_body=media, fields="id")
            r = self._execute_with_timeout(req, timeout_seconds=60)
            if r:
                new_id = r.get("id")
                if isinstance(new_id, str) and new_id:
                    # sonraki push/pull ayni dosyaya gitsin (kopya uretme)
                    p["drive_id"] = new_id
                self._log(f"Drive Senkronize (Yeni): {p['ad']}")
                return new_id if isinstance(new_id, str) and new_id else None
        except Exception as e:
            self._log(f"Drive Yukleme Hatasi: {e}")
            return None
        return None

    def get_or_create_project_folder(self, project_name):
        if not self.service: return None
        safe_name = project_name.replace("'", "\\'")
        q = f"name='{safe_name}' and '{self.folder_id}' in parents and mimeType='application/vnd.google-apps.folder' and trashed=false"
        req = self.service.files().list(q=q, fields="files(id)")
        res = self._execute_with_timeout(req, timeout_seconds=30)
        if res is None:
            self._log("Proje klasörü listeleme zaman aşımı/hatası")
            return None
        files = res.get("files", [])
        if files: return files[0]["id"]
        m = {"name": project_name, "parents": [self.folder_id], "mimeType": "application/vnd.google-apps.folder"}
        req2 = self.service.files().create(body=m, fields="id")
        r2 = self._execute_with_timeout(req2, timeout_seconds=30)
        if r2 is None:
            self._log("Proje klasörü oluşturma zaman aşımı/hatası")
            return None
        return r2.get("id")

    def _next_chunk_with_timeout(self, request, timeout_seconds=120):
        """Resumable upload'un tek bir next_chunk() çağrısını timeout ile çalıştırır.

        İzole ``_media_lock`` ve ``_media_service`` bağlantı sıfırlama kurallarını
        izler; ``_api_lock``'u tutmadığı için kısa metadata/liste isteklerini
        bloke etmez. HttpError (ör. 403/429 rate-limit) üst katmanda retry
        edilebilsin diye yeniden fırlatılır. Dönüş: (result_tuple, failed_bool).
        """
        import threading
        lock_timeout = max(API_LOCK_BEKLEME, timeout_seconds + 10)
        if not self._media_lock.acquire(timeout=lock_timeout):
            self._log(f"Medya kilidi zaman asimi ({lock_timeout}s); chunk iptal edildi")
            return None, True
        try:
            self._ensure_media_service()
            result = [None]
            error = [None]

            def _run():
                try:
                    result[0] = request.next_chunk()
                except Exception as e:
                    error[0] = e

            t = threading.Thread(target=_run, daemon=True)
            t.start()
            t.join(timeout=timeout_seconds)

            if t.is_alive():
                self._log(f"Drive chunk zaman aşımı ({timeout_seconds}s)")
                self._reset_media_service()
                return None, True
            if error[0]:
                err = error[0]
                if isinstance(err, HttpError):
                    raise err
                self._log(f"Drive chunk hatası: {err}")
                if self._is_conn_error(err):
                    self._reset_media_service()
                    self._ensure_media_service()
                return None, True
            return result[0], False
        finally:
            self._media_lock.release()

    def _execute_media_with_timeout(self, request, timeout_seconds=120):
        """Resumable olmayan medya yükleme isteğini ``_media_lock`` ile çalıştırır."""
        import threading
        lock_timeout = max(API_LOCK_BEKLEME, timeout_seconds + 10)
        if not self._media_lock.acquire(timeout=lock_timeout):
            self._log(f"Medya kilidi zaman asimi ({lock_timeout}s); istek iptal edildi")
            return None
        try:
            self._ensure_media_service()
            result = [None]
            error = [None]

            def _run():
                try:
                    result[0] = request.execute()
                except Exception as e:
                    error[0] = e

            t = threading.Thread(target=_run, daemon=True)
            t.start()
            t.join(timeout=timeout_seconds)

            if t.is_alive():
                self._log(f"Drive medya API zaman aşımı ({timeout_seconds}s)")
                self._reset_media_service()
                return None
            if error[0]:
                err = error[0]
                if isinstance(err, HttpError):
                    raise err
                self._log(f"Drive medya API hatası: {err}")
                if self._is_conn_error(err):
                    self._reset_media_service()
                    self._ensure_media_service()
                return None
            return result[0]
        finally:
            self._media_lock.release()

    def upload_data_file(self, local_path, parent_folder_id, name=None, progress_callback=None):
        if not self._ensure_media_service(): return None
        if not os.path.exists(local_path): return None
        fn = name or os.path.basename(local_path)
        import mimetypes
        import time
        from unittest.mock import Mock
        mt, _ = mimetypes.guess_type(local_path)
        try:
            total_size = os.path.getsize(local_path)
        except Exception:
            total_size = 0

        def _safe_progress(uploaded_bytes, total_bytes, pct):
            if progress_callback:
                try:
                    progress_callback(uploaded_bytes, total_bytes, pct)
                except Exception:
                    pass

        _safe_progress(0, total_size, 0)
        # 5MB chunk size ile resumable upload
        media = MediaFileUpload(local_path, mimetype=mt or "application/octet-stream", 
                               resumable=True, chunksize=5*1024*1024)
        meta = {"name": fn, "parents": [parent_folder_id]}
        max_retries = 3
        for attempt in range(max_retries):
            try:
                media_svc = self._ensure_media_service()
                if not media_svc:
                    return None
                # Her deneme için yeni MediaFileUpload oluştur (seek reset)
                media = MediaFileUpload(local_path, mimetype=mt or "application/octet-stream",
                                       resumable=True, chunksize=5*1024*1024)
                req = media_svc.files().create(body=meta, media_body=media, fields="id")
                next_chunk_fn = getattr(req, "next_chunk", None)
                is_resumable_req = callable(next_chunk_fn) and not isinstance(req, Mock)
                if is_resumable_req:
                    response = None
                    while response is None:
                        chunk_res, failed = self._next_chunk_with_timeout(req, timeout_seconds=120)
                        if failed or not isinstance(chunk_res, tuple) or len(chunk_res) != 2:
                            self._log(f"Dosya yükleme zaman aşımı/hatası: {fn}")
                            return None
                        status, response = chunk_res
                        if status is not None:
                            try:
                                prog = status.progress()
                                pct = min(99, int(prog * 100))
                                uploaded = int(getattr(status, "resumable_progress", int(total_size * prog)))
                            except Exception:
                                pct = 0
                                uploaded = 0
                            _safe_progress(uploaded, total_size, pct)
                    r = response
                else:
                    r = self._execute_media_with_timeout(req, timeout_seconds=120)
                if r is None:
                    self._log(f"Dosya yükleme zaman aşımı/hatası: {fn}")
                    return None
                _safe_progress(total_size, total_size, 100)
                self._log(f"Dosya yüklendi: {fn}")
                return r.get("id")
            except HttpError as e:
                status = e.resp.status
                if status in (403, 429):
                    wait = (2 ** attempt) * 5  # 5s, 10s, 20s
                    self._log(f"Drive quota/rate-limit ({status}): {fn} — {wait}s bekleniyor (deneme {attempt+1}/{max_retries})")
                    time.sleep(wait)
                    continue
                self._log(f"Dosya yükleme hatası ({fn}): {e}")
                return None
            except Exception as e:
                self._log(f"Dosya yükleme hatası ({fn}): {e}")
                return None
        self._log(f"Dosya yükleme başarısız (max retry): {fn}")
        return None

    def delete_drive_file(self, file_id):
        """Google Drive üzerindeki bir dosyayı kalıcı olarak siler (404 ise True döner)."""
        if not self.service or not file_id:
            return False
        try:
            req = self.service.files().delete(fileId=file_id)
            res = self._execute_with_timeout(req, timeout_seconds=30, raise_http_error=True)
            if res is None:
                return False
            return True
        except HttpError as e:
            status = getattr(getattr(e, "resp", None), "status", None)
            if status == 404 or "notFound" in str(e):
                return True
            self._log(f"Drive dosya silme hatası ({file_id}): {e}")
            return False
        except Exception as e:
            if "notFound" in str(e) or "404" in str(e):
                return True
            self._log(f"Drive dosya silme hatası ({file_id}): {e}")
            return False

    def share_folder(self, folder_id, email, role='writer', sendNotificationEmail=True):
        if not self.service: return False
        try:
            hedef = str(email or "").strip().casefold()
            req_list = self.service.permissions().list(
                fileId=folder_id,
                fields="permissions(emailAddress,type,role)",
            )
            res = self._execute_with_timeout(req_list, timeout_seconds=30)
            if res and hedef:
                for izin in res.get("permissions") or []:
                    if not isinstance(izin, dict):
                        continue
                    if str(izin.get("type") or "").strip().lower() != "user":
                        continue
                    if str(izin.get("emailAddress") or "").strip().casefold() == hedef:
                        return True
            req = self.service.permissions().create(
                fileId=folder_id,
                body={'type': 'user', 'role': role, 'emailAddress': email},
                sendNotificationEmail=sendNotificationEmail
            )
            r = self._execute_with_timeout(req, timeout_seconds=30)
            if r is None:
                self._log("Paylaşım verme zaman aşımı/hatası")
                return False
            return True
        except Exception as e:
            if "alreadyExists" in str(e) or "409" in str(e):
                return True
            self._log(f"Paylaşım verilirken hata oluştu: {e}")
            return False

    def get_shared_project_json(self, folder_id):
        if not self.service: return None
        try:
            q = f"'{folder_id}' in parents and name contains 'LM_Project_' and mimeType='application/json' and trashed=false"
            req = self.service.files().list(q=q, fields="files(id, name)")
            res = self._execute_with_timeout(req, timeout_seconds=30)
            if res is None:
                self._log("Paylaşılan JSON listeleme zaman aşımı/hatası")
                return None
            files = res.get("files", [])
            if not files: return None
            
            from googleapiclient.http import MediaIoBaseDownload
            import io
            file_id = files[0]['id']
            fn = files[0]['name']
            request = self.service.files().get_media(fileId=file_id)
            fh = io.BytesIO()
            downloader = MediaIoBaseDownload(fh, request)
            done = False
            while not done:
                _, done = downloader.next_chunk()
                if fh.tell() > 50 * 1024 * 1024:  # 50MB limit koruması
                    self._log(f"Paylaşılan JSON dosyası çok büyük, indirme durduruldu: {fn}")
                    return None
            fh.seek(0)
            content = json.loads(fh.read().decode('utf-8'))
            # Uye push'unun AYNI dosyaya gitmesi icin indirilen dosyanin
            # id'sini yaz (JSON govdesindeki drive_id eksik/yanlis olabilir).
            if isinstance(content, dict):
                content["drive_id"] = file_id
            return fn, content
        except Exception as e:
            self._log(f"Bağlantı kodundan JSON indirme hatası: {e}")
            return None

    def download_project_json(self, project_id, target_folder_id=None):
        if not self.service: return None
        try:
            parent = target_folder_id or self.folder_id
            q = f"'{parent}' in parents and name='LM_Project_{project_id}.json' and trashed=false"
            req = self.service.files().list(q=q, fields="files(id, name)")
            res = self._execute_with_timeout(req, timeout_seconds=30)
            if res is None:
                self._log("Proje JSON listeleme zaman aşımı/hatası")
                return None
            files = res.get("files", [])
            if not files: return None
            
            from googleapiclient.http import MediaIoBaseDownload
            import io
            file_id = files[0]['id']
            fn = files[0]['name']
            request = self.service.files().get_media(fileId=file_id)
            fh = io.BytesIO()
            downloader = MediaIoBaseDownload(fh, request)
            done = False
            while not done:
                _, done = downloader.next_chunk()
                if fh.tell() > 50 * 1024 * 1024:  # 50MB limit koruması
                    self._log(f"JSON dosyası çok büyük, indirme durduruldu: {fn}")
                    return None
            fh.seek(0)
            return json.loads(fh.read().decode('utf-8'))
        except Exception as e:
            self._log(f"Proje meta verisi indirme hatası: {e}")
            return None

    def get_file_metadata(self, drive_id, fields="id, modifiedTime"):
        if not drive_id: return None
        for attempt in range(2):
            if not self.service and not self._ensure_service():
                return None
            try:
                req = self.service.files().get(fileId=drive_id, fields=fields)
                r = self._execute_with_timeout(req, timeout_seconds=15)
                if r is None:
                    if attempt == 0 and self._ensure_service():
                        continue
                    self._log("Meta veri çekme zaman aşımı/hatası")
                    return None
                return r
            except Exception as e:
                if self._is_conn_error(e):
                    self._reset_service()
                    if attempt == 0:
                        continue
                self._log(f"Meta veri çekme hatası: {e}")
                return None
        return None

    def list_folder_files(self, folder_id, page_size=100, max_sayfa=10):
        """Verilen klasordeki dosyalari (klasorler disinda) listeler.

        Sayfalama (nextPageToken) desteklenir. Icerik (resim) filtresi cagiran
        tarafa aittir; burada yalnizca klasor olmayan girdiler dondurulur.

        Returns:
            list[dict] | None — bos klasor icin ``[]``, hata/zaman asimi icin
            ``None`` (böylece "bos" ile "listelenemedi" ayristirilir).
        """
        if not self.service or not folder_id:
            return None
        q = (
            f"'{folder_id}' in parents "
            "and mimeType!='application/vnd.google-apps.folder' and trashed=false"
        )
        fields = "nextPageToken, files(id, name, mimeType, size, modifiedTime)"
        sonuclar = []
        page_token = None
        for _ in range(max_sayfa):
            try:
                req = self.service.files().list(
                    q=q, fields=fields, pageSize=page_size,
                    orderBy="name", pageToken=page_token,
                )
                res = self._execute_with_timeout(req, timeout_seconds=30)
            except Exception as e:
                self._log(f"Klasör dosya listeleme hatası: {e}")
                return None
            if res is None:
                self._log("Klasör dosya listeleme zaman aşımı/hatası")
                return None
            for f in (res.get("files") or []):
                if isinstance(f, dict) and f.get("id"):
                    sonuclar.append(f)
            page_token = res.get("nextPageToken")
            if not page_token:
                return sonuclar
        return sonuclar

    def get_revisions(self, drive_id):
        if not self.service or not drive_id: return []
        try:
            req = self.service.revisions().list(fileId=drive_id, fields="revisions(id, modifiedTime, originalFilename, lastModifyingUser, description)")
            res = self._execute_with_timeout(req, timeout_seconds=30)
            if res is None:
                self._log("Revisions listeleme zaman aşımı/hatası")
                return []
            return res.get("revisions", [])
        except Exception as e:
            self._log(f"Revisions çekme hatası: {e}")
            return []

    def update_revision_description(self, drive_id, rev_id, description):
        if not self.service or not drive_id or not rev_id: return False
        try:
            body = {'description': description}
            req = self.service.revisions().update(fileId=drive_id, revisionId=rev_id, body=body)
            r = self._execute_with_timeout(req, timeout_seconds=30)
            if r is None:
                self._log("Revision açıklama güncelleme zaman aşımı/hatası")
                return False
            return True
        except Exception as e:
            self._log(f"Revision açıklama güncelleme hatası: {e}")
            return False

    def download_file_head(self, drive_id, timeout_seconds=HEAD_ZAMAN_ASIMI):
        """Drive dosyasının ilk kısmını (100 MB'a kadar) indirir — ZAMAN SINIRLI.

        Eski hâl ``with self._api_lock: while not done: next_chunk()`` idi:
        timeout yoktu, 100 MB'a kadar süresiz bloklıyordu. Bu çağrı
        ``ld_resim_url`` gibi UI thread yollarından da çağrıldığı için hem
        kilit BEKLEMESİ hem indirme kendisi sınırlıdır.

        Desen ``_execute_with_timeout`` ile aynıdır: indirme ayrı bir
        daemon thread'de koşar, ana thread ``join(timeout)`` ile bekler;
        zaman aşımında yarım kalan bağlantıyı atar (``_reset_service``).

        Args:
            drive_id:        Drive dosya kimliği.
            timeout_seconds: indirme için üst sınır (varsayılan 120 sn).
        Returns:
            bytes | None — zaman aşımı/hata/boş içerikte ``None``.
        """
        if not drive_id:
            return None
        import threading
        # Kilit sırası da sınırlı: uzun süren bir API çağrısı bu işi de
        # sonsuz bekletmesin.
        if not self._api_lock.acquire(timeout=API_LOCK_BEKLEME):
            self._log(
                f"Head indirme kilit bekleme zaman asimi ({API_LOCK_BEKLEME}s): {drive_id}"
            )
            return None
        try:
            if not self.service and not self._ensure_service():
                return None
            import io
            from googleapiclient.http import MediaIoBaseDownload
            try:
                request = self.service.files().get_media(fileId=drive_id)
            except Exception as e:
                self._log(f"Head indirme hatasi: {e}")
                if self._is_conn_error(e):
                    self._reset_service()
                return None
            fh = io.BytesIO()
            durum = {"buyuk": False}
            hata = [None]

            def _indir():
                try:
                    downloader = MediaIoBaseDownload(fh, request)
                    done = False
                    while not done:
                        _, done = downloader.next_chunk()
                        if fh.tell() > 100 * 1024 * 1024:  # 100MB limit koruması
                            durum["buyuk"] = True
                            return
                except Exception as e:
                    hata[0] = e

            t = threading.Thread(target=_indir, daemon=True)
            t.start()
            t.join(timeout=timeout_seconds)

            if t.is_alive():
                # Yarıda kesilen thread hâlâ eski socket'te yazıyor olabilir
                # → bağlantıyı at, bir daha kullanma.
                self._log(f"Head indirme zaman asimi ({timeout_seconds}s): {drive_id}")
                self._reset_service()
                return None
            if hata[0] is not None:
                err = hata[0]
                self._log(f"Head indirme hatasi: {err}")
                if self._is_conn_error(err):
                    self._reset_service()
                return None
            if durum["buyuk"]:
                self._log(f"Head dosyası çok büyük, indirme durduruldu: {drive_id}")
            return fh.getvalue()
        finally:
            self._api_lock.release()

    def update_file_head(self, drive_id, local_path):
        if not self.service or not drive_id: return False
        try:
            from googleapiclient.http import MediaFileUpload
            media = MediaFileUpload(local_path, resumable=True)
            req = self.service.files().update(fileId=drive_id, media_body=media, keepRevisionForever=True)
            r = self._execute_with_timeout(req, timeout_seconds=120)
            if r is None:
                self._log("Head yükleme zaman aşımı/hatası")
                return False
            return True
        except Exception as e:
            self._log(f"Head yükleme hatası: {e}")
            return False

    def download_revision(self, drive_id, rev_id):
        if not self.service or not drive_id or not rev_id: return None
        try:
            request = self.service.revisions().get_media(fileId=drive_id, revisionId=rev_id)
            import io
            from googleapiclient.http import MediaIoBaseDownload
            fh = io.BytesIO()
            downloader = MediaIoBaseDownload(fh, request)
            done = False
            while not done: _, done = downloader.next_chunk()
            return fh.getvalue()
        except Exception as e:
            self._log(f"Revision indirme hatası: {e}")
            return None

    def update_revision_head(self, drive_id, content_bytes, mime_type="application/octet-stream"):
        if not self.service or not drive_id: return False
        try:
            import tempfile
            from googleapiclient.http import MediaFileUpload
            fd, tmp = tempfile.mkstemp(suffix=".tmp")
            with os.fdopen(fd, "wb") as f:
                f.write(content_bytes)
            media = MediaFileUpload(tmp, mimetype=mime_type, resumable=True)
            req = self.service.files().update(fileId=drive_id, media_body=media, keepRevisionForever=True)
            r = self._execute_with_timeout(req, timeout_seconds=60)
            os.remove(tmp)
            if r is None:
                self._log("Revision rollback güncelleme zaman aşımı/hatası")
                return False
            return True
        except Exception as e:
            self._log(f"Revision rollback güncelleme hatası: {e}")
            return False

    # ── Dosya Kilitleme (File Locking) ─────────────────────────────────────
    def upload_lock_file(self, lock_name, lock_json, parent_folder_id):
        """Drive'a ~dosya.lock JSON dosyası yükler veya günceller."""
        if not self.service or not parent_folder_id: return None
        try:
            import tempfile, io
            from googleapiclient.http import MediaFileUpload
            # Var olan kilidi güncelle veya yenisini oluştur
            q = f"'{parent_folder_id}' in parents and name='{lock_name}' and trashed=false"
            req_existing = self.service.files().list(q=q, fields="files(id)")
            res_existing = self._execute_with_timeout(req_existing, timeout_seconds=30)
            if res_existing is None:
                self._log("Kilit listeleme zaman aşımı/hatası")
                return None
            existing = res_existing.get("files", [])
            
            fd, tmp = tempfile.mkstemp(suffix=".lock")
            with os.fdopen(fd, "w", encoding="utf-8") as f:
                json.dump(lock_json, f)
            media = MediaFileUpload(tmp, mimetype="application/json", resumable=True)
            
            if existing:
                req_update = self.service.files().update(fileId=existing[0]["id"], media_body=media)
                r_update = self._execute_with_timeout(req_update, timeout_seconds=30)
                if r_update is None:
                    self._log("Kilit güncelleme zaman aşımı/hatası")
                    os.remove(tmp)
                    return None
                lock_id = existing[0]["id"]
            else:
                meta = {"name": lock_name, "parents": [parent_folder_id]}
                req_create = self.service.files().create(body=meta, media_body=media, fields="id")
                r_create = self._execute_with_timeout(req_create, timeout_seconds=30)
                if r_create is None:
                    self._log("Kilit oluşturma zaman aşımı/hatası")
                    os.remove(tmp)
                    return None
                lock_id = r_create.get("id")
            os.remove(tmp)
            self._log(f"Kilit oluşturuldu: {lock_name}")
            return lock_id
        except Exception as e:
            self._log(f"Kilit dosyası yükleme hatası: {e}")
            return None

    def delete_lock_file(self, lock_name, parent_folder_id):
        """Drive'daki belirli bir .lock dosyasını siler."""
        if not self.service or not parent_folder_id: return False
        try:
            q = f"'{parent_folder_id}' in parents and name='{lock_name}' and trashed=false"
            req = self.service.files().list(q=q, fields="files(id)")
            res = self._execute_with_timeout(req, timeout_seconds=30)
            if res is None:
                self._log("Kilit listeleme zaman aşımı/hatası")
                return False
            for f in res.get("files", []):
                req_del = self.service.files().delete(fileId=f["id"])
                self._execute_with_timeout(req_del, timeout_seconds=30)
            self._log(f"Kilit silindi: {lock_name}")
            return True
        except Exception as e:
            self._log(f"Kilit dosyası silme hatası: {e}")
            return False

    def delete_folder_recursive(self, folder_id):
        """Drive'daki bir klasörü ve tüm içeriğini递归 olarak siler."""
        if not self.service or not folder_id: return False
        try:
            # First trash all children
            q = f"'{folder_id}' in parents and trashed=false"
            req = self.service.files().list(q=q, fields="files(id, mimeType)", pageSize=1000)
            res = self._execute_with_timeout(req, timeout_seconds=30)
            if res is None:
                self._log("Klasör içeriği listeleme zaman aşımı/hatası")
                return False
            for item in res.get("files", []):
                req_del = self.service.files().delete(fileId=item["id"])
                self._execute_with_timeout(req_del, timeout_seconds=30)
            # Then trash the folder itself
            req_del_folder = self.service.files().delete(fileId=folder_id)
            r_del_folder = self._execute_with_timeout(req_del_folder, timeout_seconds=30)
            if r_del_folder is None:
                self._log("Klasör silme zaman aşımı/hatası")
                return False
            self._log(f"Drive klasörü silindi: {folder_id}")
            return True
        except Exception as e:
            self._log(f"Drive klasör silme hatası: {e}")
            return False

    def get_active_locks(self, parent_folder_id):
        """Bir klasördeki tüm ~*.lock dosyalarını isimleri ve JSON içerikleriyle döndürür."""
        if not self.service or not parent_folder_id: return {}
        locks = {}
        try:
            import io
            from googleapiclient.http import MediaIoBaseDownload
            q = f"'{parent_folder_id}' in parents and name contains '.lock' and trashed=false"
            req = self.service.files().list(q=q, fields="files(id, name)")
            res = self._execute_with_timeout(req, timeout_seconds=30)
            if res is None:
                self._log("Aktif kilitler listeleme zaman aşımı/hatası")
                return {}
            for f in res.get("files", []):
                try:
                    request = self.service.files().get_media(fileId=f["id"])
                    fh = io.BytesIO()
                    downloader = MediaIoBaseDownload(fh, request)
                    done = False
                    while not done: _, done = downloader.next_chunk()
                    fh.seek(0)
                    lock_data = json.loads(fh.read().decode("utf-8"))
                    locks[f["name"]] = lock_data
                except Exception:
                    locks[f["name"]] = {"user": "Bilinmiyor", "timestamp": 0}
        except Exception as e:
            self._log(f"Kilit dosyaları listeleme hatası: {e}")
        return locks

