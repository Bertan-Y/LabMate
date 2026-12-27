# -*- coding: utf-8 -*-
"""Faz 5.5 — Drive dosya senkron bug düzeltmeleri birim testleri.

Kapsam:
  - DriveManager saf merge fonksiyonları (union, silme işareti, yön)
  - .json / .json.enc yerel yarışı (en yeni mtime kazanır) + PMK log
  - scan_project_jsons / projeyi_yukle_veya_guncelle pull-then-push
  - WebBackend.sync_drive pull→push sırası (Google API canlı DEĞİL — mock)
  - open_project_detail / download_file / _pull_proje_json_sync tetikleyicileri
"""
import json
import os
import time
import threading
from unittest.mock import patch, MagicMock

import pytest

from core.drive import (
    DriveManager,
    merge_file_entries,
    merge_project_data,
    merge_todo_lists,
    todo_updated_at,
    file_entry_key,
    newest_local_project_mtime,
    needs_pull,
    parse_drive_time,
)


# ═══════════════════════════════════════════════════════════════════════════
# 1) SAF MERGE FONKSİYONLARI
# ═══════════════════════════════════════════════════════════════════════════
def test_merge_file_entries_union_keeps_local_adds_remote():
    """Remote'ta olup localde olmayan eklenir; localde olup remote'ta
    olmayan silme işareti yoksa korunur."""
    local = [
        {"id": "f_local", "type": "file", "name": "l.txt", "path": "/tmp/l.txt"},
    ]
    remote = [
        {"id": "f_remote", "type": "file", "name": "r.txt"},
    ]
    merged = merge_file_entries(local, remote)
    ids = {e["id"] for e in merged}
    assert ids == {"f_local", "f_remote"}


def test_merge_file_entries_local_fields_win_remote_fills_gaps():
    """Aynı id'de local alan kazanır (push clobber önleme); localde olmayan
    drive_id remote'tan doldurulur."""
    local = [{"id": "f1", "type": "file", "name": "a.txt", "path": "/new/path.txt"}]
    remote = [{"id": "f1", "type": "file", "name": "a.txt", "path": "/old/path.txt",
               "drive_id": "drv_1", "last_opened_at": "2026-01-01"}]
    merged = merge_file_entries(local, remote)
    assert len(merged) == 1
    e = merged[0]
    assert e["path"] == "/new/path.txt"       # local kazanır
    assert e["drive_id"] == "drv_1"           # remote doldurur
    assert e["last_opened_at"] == "2026-01-01"


def test_merge_file_entries_delete_marker_drops_local():
    """Silme işareti (entry.deleted / deleted_ids) varsa local girdi düşer;
    işaretsiz local-only korunur."""
    local = [
        {"id": "keep", "type": "file", "name": "k.txt"},
        {"id": "gone", "type": "file", "name": "g.txt"},
        {"id": "flagged", "type": "file", "name": "f.txt", "deleted": True},
    ]
    remote = []  # remote'ta hiçbiri yok — union kuralı normalde korur
    merged = merge_file_entries(local, remote, deleted_ids=["gone"])
    ids = {e["id"] for e in merged}
    assert ids == {"keep"}  # "gone" listeden, "flagged" bayraktan düştü


def test_merge_file_entries_remote_delete_marker_removes_local():
    """Remote girdisi deleted bayrağı taşıyorsa local karşılığı düşer."""
    local = [{"id": "f1", "name": "a.txt"}, {"id": "f2", "name": "b.txt"}]
    remote = [{"id": "f1", "name": "a.txt", "deleted": True}]
    merged = merge_file_entries(local, remote)
    assert {e["id"] for e in merged} == {"f2"}


def test_merge_project_data_push_direction_local_scalars_win():
    """PUSH öncesi: merge_project_data(local, remote) → local skaler kazanır,
    remote-only dosyalar eklenir (clobber önlenir)."""
    local = {"id": "p1", "ad": "Benim Projem", "durum": "Aktif",
             "dosyalar": [{"id": "f1", "name": "l.txt"}]}
    remote = {"id": "p1", "ad": "Uzak Proje", "durum": "Tamamlandı",
              "drive_id": "drv1",
              "dosyalar": [{"id": "f2", "name": "r.txt"}]}
    merged = merge_project_data(local, remote)
    assert merged["ad"] == "Benim Projem"
    assert merged["durum"] == "Aktif"
    assert merged["drive_id"] == "drv1"          # local boştu → remote doldu
    assert {e["id"] for e in merged["dosyalar"]} == {"f1", "f2"}


def test_merge_project_data_pull_direction_remote_scalars_win():
    """PULL sonrası: merge_project_data(remote, local) → remote skaler kazanır
    (başka araştırmacı adı/durumu güncellemiş), local-only dosyalar korunur."""
    remote = {"id": "p1", "ad": "Paylaşılan Ad", "durum": "Paylaşıldı",
              "dosyalar": [{"id": "f_remote", "name": "r.txt"}]}
    local = {"id": "p1", "ad": "Eski Ad", "durum": "Aktif",
             "shared_drive_folder_id": "sf1",
             "dosyalar": [{"id": "f_local", "name": "l.txt"}]}
    merged = merge_project_data(remote, local)
    assert merged["ad"] == "Paylaşılan Ad"
    assert merged["durum"] == "Paylaşıldı"
    assert merged["shared_drive_folder_id"] == "sf1"
    assert {e["id"] for e in merged["dosyalar"]} == {"f_remote", "f_local"}


def test_file_entry_key_fallbacks():
    assert file_entry_key({"id": "a", "drive_id": "b"}) == "a"
    assert file_entry_key({"drive_id": "b", "name": "n"}) == "b"
    assert file_entry_key({"parent": "root", "name": "n"}) == ("root", "n")
    assert file_entry_key({"name": "n"}) == ("", "n")
    assert file_entry_key({}) is None
    assert file_entry_key("not-a-dict") is None


# ═══════════════════════════════════════════════════════════════════════════
# 1b) todo_list — gorev bazli union + silme tombstone (Ana Boşluk #3)
# ═══════════════════════════════════════════════════════════════════════════
def test_merge_todo_lists_union_ve_updated_at_lww():
    """Ayni id'de updated_at BUYUK olan kazanir; sira base + diger'in yenileri."""
    base = [
        {"id": "t1", "task": "eski", "updated_at": 100.0},
        {"id": "t2", "task": "yalniz base'de"},
    ]
    other = [
        {"id": "t1", "task": "yeni", "updated_at": 200.0},
        {"id": "t3", "task": "yalniz other'da"},
    ]
    merged = merge_todo_lists(base, other)
    # base sirasi korunur, other'daki yeni id sona eklenir
    assert [t["id"] for t in merged] == ["t1", "t2", "t3"]
    assert merged[0]["task"] == "yeni"
    # yon degistirse de (LWW oldugu icin) ayni gorev kazanir
    rev = merge_todo_lists(other, base)
    assert rev[0]["task"] == "yeni"
    assert [t["id"] for t in rev] == ["t1", "t3", "t2"]


def test_merge_todo_lists_eksik_updated_at_sifir_beraberlikte_base():
    """Eski kayitta updated_at yok → 0; beraberlikte base kazanir (eski LWW)."""
    assert todo_updated_at({"id": "t"}) == 0.0
    assert todo_updated_at({"id": "t", "updated_at": "bozuk"}) == 0.0
    assert todo_updated_at({"id": "t", "updated_at": "12.5"}) == 12.5

    # beraberlikte ilk arguman (base) kazanir — her iki yonde de
    assert merge_todo_lists(
        [{"id": "t1", "task": "B"}], [{"id": "t1", "task": "A"}]
    )[0]["task"] == "B"
    assert merge_todo_lists(
        [{"id": "t1", "task": "A"}], [{"id": "t1", "task": "B"}]
    )[0]["task"] == "A"
    # damgasi (updated_at) OLAN yeni kayit, eski (damgasiz) kayda karsi kazanir
    assert merge_todo_lists(
        [{"id": "t1", "task": "eski"}],
        [{"id": "t1", "task": "yeni", "updated_at": 1.0}],
    )[0]["task"] == "yeni"


def test_merge_todo_lists_tombstone_iki_tarafa_da_uygulanir():
    base = [{"id": "t1", "task": "silen tarafta"}]
    other = [
        {"id": "t1", "task": "duzenleyen tarafta", "updated_at": 999.0},
        {"id": "t2", "task": "kalan gorev"},
    ]
    # silinen gorev, updated_at'i cok buyuk olsa bile geri gelmez
    assert [t["id"] for t in merge_todo_lists(base, other, deleted_ids=["t1"])] == ["t2"]
    assert [t["id"] for t in merge_todo_lists(other, base, deleted_ids=["t1"])] == ["t2"]


def test_merge_project_data_todo_union_ve_deleted_todo_ids_union():
    """A siler / B duzenler: silme her iki yonunde de kazanir; B'nin diger
    gorevleri kaybolmaz; skaler LWW yonleri aynen korunur."""
    local = {
        "id": "p1", "ad": "Yerel", "durum": "Aktif",
        "todo_list": [{"id": "t1", "task": "A sildi"}],
        "deleted_todo_ids": ["t1"],
        "dosyalar": [{"id": "f1", "name": "l.txt"}],
    }
    remote = {
        "id": "p1", "ad": "Uzak", "durum": "Tamamlandı",
        "todo_list": [
            {"id": "t1", "task": "B düzenledi", "updated_at": 500.0},
            {"id": "t2", "task": "B ekledi", "updated_at": 500.0},
        ],
        "deleted_todo_ids": [],
        "dosyalar": [{"id": "f2", "name": "r.txt"}],
    }

    for merged in (merge_project_data(local, remote),
                   merge_project_data(remote, local)):
        assert [t["id"] for t in merged["todo_list"]] == ["t2"]
        assert merged["deleted_todo_ids"] == ["t1"]      # union yazildi

    # mevcut skaler yonler BOZULMADI (push: local, pull: remote kazanir)
    push = merge_project_data(local, remote)
    pull = merge_project_data(remote, local)
    assert (push["ad"], push["durum"]) == ("Yerel", "Aktif")
    assert (pull["ad"], pull["durum"]) == ("Uzak", "Tamamlandı")
    assert {e["id"] for e in push["dosyalar"]} == {"f1", "f2"}
    assert {e["id"] for e in pull["dosyalar"]} == {"f1", "f2"}


def test_merge_project_data_bos_ve_eksik_todo_alanlari():
    merged = merge_project_data({"id": "p1", "ad": "A"}, {"id": "p1", "ad": "B"})
    assert merged["todo_list"] == []
    assert merged["deleted_todo_ids"] == []
    # todo_list hic yoksa union yine bos doner, tombstone uygulanir
    merged2 = merge_project_data(
        {"id": "p1"}, {"id": "p1", "deleted_todo_ids": ["x"],
                       "todo_list": [{"id": "x", "task": "silinen"}]}
    )
    assert merged2["todo_list"] == []
    assert merged2["deleted_todo_ids"] == ["x"]


def test_delete_yapilacak_tombstone_yazar_ve_merge_de_dusurur(app_module, mock_main_window):
    """Web'den silinen gorev `deleted_todo_ids` yazar; birlesmede geri gelmez."""
    from PyQt5.QtWidgets import QMessageBox

    p = mock_main_window.projeler["proj_123"]
    p["todo_list"] = [{"id": "t1", "task": "Silinecek"},
                      {"id": "t2", "task": "Kalan"}]
    backend = app_module.WebBackend(mock_main_window)

    with patch("core.backend_web.ModernMessageBox.question", return_value=QMessageBox.Yes):
        backend.delete_yapilacak_html("t1")

    assert [t["id"] for t in p["todo_list"]] == ["t2"]
    assert p["deleted_todo_ids"] == ["t1"]
    mock_main_window._proje_guncelle_sync.assert_called_with(p)

    # uzak makine hala t1 iceriyor (cok yeni updated_at ile) → yine de dusmemeli
    uzak = {"id": "proj_123",
            "todo_list": [{"id": "t1", "task": "uzakta kaldi", "updated_at": time.time() + 999}],
            "deleted_todo_ids": []}
    merged = merge_project_data(p, uzak)
    assert [t["id"] for t in merged["todo_list"]] == ["t2"]
    assert merged["deleted_todo_ids"] == ["t1"]


# ═══════════════════════════════════════════════════════════════════════════
# 2) ZAMAN / needs_pull YARDIMCILARI
# ═══════════════════════════════════════════════════════════════════════════
def test_parse_drive_time_and_needs_pull():
    dt = parse_drive_time("2026-01-02T10:00:00.000Z")
    assert dt is not None and dt.year == 2026
    assert parse_drive_time("2026-01-02T10:00:00") is not None  # Z'siz
    assert parse_drive_time(None) is None
    assert parse_drive_time("bozuk") is None

    assert needs_pull(None, dt) is True                    # local yok → çek
    assert needs_pull(dt.timestamp() - 100, dt) is True    # local 100s eski
    assert needs_pull(dt.timestamp() + 100, dt) is False   # local daha yeni
    assert needs_pull(None, None) is False                 # cloud yok → çekme


def test_newest_local_project_mtime_json_enc_race(tmp_path):
    """.json / .json.enc yarışında en yeni mtime kazanır."""
    assert newest_local_project_mtime("x", str(tmp_path)) is None

    plain = tmp_path / "LM_Project_x.json"
    plain.write_text("{}", encoding="utf-8")
    old = time.time() - 500
    os.utime(plain, (old, old))
    m_plain = newest_local_project_mtime("x", str(tmp_path))
    assert m_plain == pytest.approx(old, abs=1)

    enc = tmp_path / "LM_Project_x.json.enc"
    enc.write_bytes(b"{}")  # şimdi (daha yeni)
    m_enc = newest_local_project_mtime("x", str(tmp_path))
    assert m_enc > m_plain


# ═══════════════════════════════════════════════════════════════════════════
# 3) yerel_projeleri_yukle — .json/.enc yarışı + PMK log (import.py)
# ═══════════════════════════════════════════════════════════════════════════
def _patch_import_dir(monkeypatch, tmp_path):
    import importlib
    imp = importlib.import_module("import")
    monkeypatch.setattr(imp, "PROJECTS_DIR", str(tmp_path))
    monkeypatch.setattr(imp, "AYAR_DOSYASI", str(tmp_path / "ayarlar_yok.json"))
    return imp


def test_yerel_projeleri_yukle_plain_newer_wins(tmp_path, monkeypatch):
    """Düz .json daha yeniyse (pull sonrası) onu alır — eski .enc geride kalır."""
    imp = _patch_import_dir(monkeypatch, tmp_path)

    enc = tmp_path / "LM_Project_p1.json.enc"
    enc.write_bytes(b"eski-sifreli-blob")
    old = time.time() - 5000
    os.utime(enc, (old, old))

    plain = tmp_path / "LM_Project_p1.json"
    plain.write_text(json.dumps({"id": "p1", "ad": "PLAIN"}), encoding="utf-8")

    res = imp.yerel_projeleri_yukle()
    assert res["p1"]["ad"] == "PLAIN"


def test_yerel_projeleri_yukle_enc_newer_wins(tmp_path, monkeypatch):
    """.enc daha yeniyse (PMK ile flush sonrası) onu alır — düz .json geride kalır."""
    imp = _patch_import_dir(monkeypatch, tmp_path)

    plain = tmp_path / "LM_Project_p1.json"
    plain.write_text(json.dumps({"id": "p1", "ad": "PLAIN"}), encoding="utf-8")
    old = time.time() - 5000
    os.utime(plain, (old, old))

    enc = tmp_path / "LM_Project_p1.json.enc"
    enc.write_bytes(b"ENCBLOB")

    decrypted = json.dumps({"id": "p1", "ad": "ENC"}).encode("utf-8")
    with patch("zero_trust.LocalKeyringManager") as mock_kr, \
         patch("encryption.EncryptionManager") as mock_enc:
        mock_kr.return_value.get_pmk.return_value = b"pmk"
        mock_enc.decrypt_data.return_value = decrypted
        res = imp.yerel_projeleri_yukle()

    assert res["p1"]["ad"] == "ENC"


def test_yerel_projeleri_yukle_pmksiz_enc_logs_warning(tmp_path, monkeypatch, capsys):
    """PMK yoksa sessiz continue değil — log yazılır, proje yüklenmez."""
    imp = _patch_import_dir(monkeypatch, tmp_path)

    enc = tmp_path / "LM_Project_p1.json.enc"
    enc.write_bytes(b"ENCBLOB")

    with patch("zero_trust.LocalKeyringManager") as mock_kr, \
         patch("encryption.EncryptionManager"):
        mock_kr.return_value.get_pmk.return_value = None
        res = imp.yerel_projeleri_yukle()

    out = capsys.readouterr().out
    assert "PMK" in out
    assert "LM_Project_p1.json.enc" in out
    assert "p1" not in res


# ═══════════════════════════════════════════════════════════════════════════
# 4) DriveManager — scan + pull-then-push (mock service, Google API canlı DEĞİL)
# ═══════════════════════════════════════════════════════════════════════════
def test_scan_project_jsons_sorted_and_guards():
    dm = DriveManager()
    dm.service = MagicMock()
    dm.service.files.return_value.list.return_value.execute.return_value = {
        "files": [
            {"id": "a", "name": "LM_Project_a.json", "modifiedTime": "2026-01-01T10:00:00.000Z"},
            {"id": "b", "name": "LM_Project_b.json", "modifiedTime": "2026-01-02T10:00:00.000Z"},
        ]
    }
    res = dm.scan_project_jsons("folder1")
    # modifiedTime azalan (en yeni önce)
    assert [f["id"] for f in res] == ["b", "a"]
    # sorgu paylaşılan klasöre göre kurulmuş olmalı
    q = dm.service.files.return_value.list.call_args.kwargs.get("q") or \
        dm.service.files.return_value.list.call_args.args[0]
    assert "'folder1' in parents" in q
    assert "LM_Project_" in q

    # guards
    dm2 = DriveManager()
    assert dm2.scan_project_jsons("f") == []          # service yok
    assert dm.scan_project_jsons(None) == []          # folder_id yok


def test_projeyi_yukle_veya_guncelle_merges_remote_before_push(tmp_path, monkeypatch):
    """Push öncesi remote okunup birleştirilir; remote'taki dosya kaybolmaz."""
    import core.drive as core_drive
    monkeypatch.setattr(core_drive, "PROJECTS_DIR", str(tmp_path))

    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "root1"

    p = {
        "id": "p1", "ad": "Local Proje", "drive_id": "drv1",
        "dosyalar": [{"id": "f_local", "type": "file", "name": "l.txt"}],
    }
    remote = {
        "id": "p1", "ad": "Uzak Proje",
        "dosyalar": [
            {"id": "f_remote", "type": "file", "name": "r.txt", "drive_id": "drv_r"},
            {"id": "f_local", "type": "file", "name": "l.txt", "drive_id": "drv_l"},
        ],
    }

    with patch.object(DriveManager, "download_json_by_file_id", return_value=remote), \
         patch("core.drive.MediaFileUpload") as mock_media:
        result = dm.projeyi_yukle_veya_guncelle(p)

    # caller dict kimliği korundu + union merge uygulandı
    assert result == "drv1"
    ids = {e["id"] for e in p["dosyalar"]}
    assert ids == {"f_local", "f_remote"}
    assert next(e for e in p["dosyalar"] if e["id"] == "f_local")["drive_id"] == "drv_l"

    # update çağrıldı (clobber yerine merge sonrası yazım)
    assert dm.service.files.return_value.update.called
    # yüklenen dosya birleştirilmiş içeriği taşıyor
    uploaded = (tmp_path / "LM_Project_p1.json").read_text(encoding="utf-8")
    up_data = json.loads(uploaded)
    assert {e["id"] for e in up_data["dosyalar"]} == {"f_local", "f_remote"}
    assert mock_media.called


def test_projeyi_yukle_remote_download_fail_still_pushes(tmp_path, monkeypatch):
    """Remote okunamazsa (None) push yine de yapılır — sessiz kayıp yok."""
    import core.drive as core_drive
    monkeypatch.setattr(core_drive, "PROJECTS_DIR", str(tmp_path))

    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "root1"
    p = {"id": "p1", "ad": "Proje", "drive_id": "drv1",
         "dosyalar": [{"id": "f1", "name": "a.txt"}]}

    with patch.object(DriveManager, "download_json_by_file_id", return_value=None), \
         patch("core.drive.MediaFileUpload"):
        result = dm.projeyi_yukle_veya_guncelle(p)

    assert result == "drv1"
    assert dm.service.files.return_value.update.called
    assert p["dosyalar"] == [{"id": "f1", "name": "a.txt"}]


# ═══════════════════════════════════════════════════════════════════════════
# 5) LabMateWindow._pull_proje_json_sync — shared klasör kapsamı (madde 1)
# ═══════════════════════════════════════════════════════════════════════════
def test_pull_proje_json_sync_scans_shared_folder(tmp_path, monkeypatch):
    """Kendi kök + shared_drive_folder_id taranır; pull merge + yerel kayıt +
    _projeler_yuklendi (dashboard tetikleyicisi) yapılır."""
    from core.window import LabMateWindow
    import core.window as core_window

    monkeypatch.setattr(core_window, "PROJECTS_DIR", str(tmp_path))
    written = {}
    monkeypatch.setattr(
        core_window, "proje_yerel_kaydet",
        lambda proj: written.update({"proj": json.loads(json.dumps(proj))}),
    )

    fake = MagicMock()
    fake.drive.service = MagicMock()
    fake.drive.folder_id = "own_root"
    fake.projeler = {
        "p1": {
            "id": "p1", "ad": "Yerel", "shared_drive_folder_id": "shared1",
            "dosyalar": [{"id": "f_local", "type": "file", "name": "l.txt"}],
        }
    }
    fake._active_pid = "p1"

    def fake_scan(folder):
        if folder == "shared1":
            return [{"id": "drv1", "name": "LM_Project_p1.json",
                     "modifiedTime": "2030-01-01T00:00:00.000Z"}]
        return []  # kendi kökünde dosya yok

    fake.drive.scan_project_jsons.side_effect = fake_scan
    fake.drive.download_json_by_file_id.return_value = {
        "id": "p1", "ad": "Paylaşılan Ad", "shared_drive_folder_id": "shared1",
        "dosyalar": [{"id": "f_remote", "type": "file", "name": "r.txt"}],
    }

    changed = LabMateWindow._pull_proje_json_sync(fake, "p1", refresh_ui=False)

    assert changed is True
    # madde 1: hem kendi kökü hem shared klasör tarandı
    scanned = [c.args[0] for c in fake.drive.scan_project_jsons.call_args_list]
    assert "own_root" in scanned
    assert "shared1" in scanned
    # pull merge: remote skaler kazandı, local-only dosya korundu
    assert "proj" in written
    merged = written["proj"]
    assert merged["ad"] == "Paylaşılan Ad"
    assert {e["id"] for e in merged["dosyalar"]} == {"f_local", "f_remote"}
    assert merged["drive_id"] == "drv1"
    # RAM'e yansıdı + dashboard tetikleyicisi sinyali gönderildi
    assert fake.projeler["p1"]["ad"] == "Paylaşılan Ad"
    fake._projeler_yuklendi.emit.assert_called_once()


def test_pull_proje_json_sync_no_op_when_cloud_not_newer(tmp_path, monkeypatch):
    """Cloud yerel kadar yeni değilse indirme yapılmaz."""
    from core.window import LabMateWindow
    import core.window as core_window

    monkeypatch.setattr(core_window, "PROJECTS_DIR", str(tmp_path))
    # local dosya (çok yeni)
    plain = tmp_path / "LM_Project_p1.json"
    plain.write_text(json.dumps({"id": "p1", "ad": "Local"}), encoding="utf-8")

    fake = MagicMock()
    fake.drive.service = MagicMock()
    fake.drive.folder_id = "own_root"
    fake.projeler = {"p1": {"id": "p1", "ad": "Local", "dosyalar": []}}
    fake._active_pid = "p1"
    fake.drive.scan_project_jsons.return_value = [
        {"id": "drv1", "name": "LM_Project_p1.json",
         "modifiedTime": "2000-01-01T00:00:00.000Z"},  # cloud çok eski
    ]

    changed = LabMateWindow._pull_proje_json_sync(fake, "p1", refresh_ui=False)

    assert changed is False
    fake.drive.download_json_by_file_id.assert_not_called()
    fake._projeler_yuklendi.emit.assert_not_called()


# ═══════════════════════════════════════════════════════════════════════════
# 6) WebBackend — sync_drive pull→push, open pull tetik, download fallback
# ═══════════════════════════════════════════════════════════════════════════
class _ImmediateThread:
    """threading.Thread yerine geçer: start anında hedefi çalıştırır."""
    def __init__(self, target=None, args=(), kwargs=None, daemon=None, **_):
        self._target = target
        self._args = args
        self._kwargs = kwargs or {}

    def start(self):
        if self._target:
            self._target(*self._args, **self._kwargs)

    def join(self, timeout=None):
        pass

    def is_alive(self):
        return False


def test_sync_drive_pull_then_push_order(mock_main_window):
    """Web 🔄 butonu artık ÖNCE pull (merge), SONRA push yapar (madde 2+4)."""
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()
    mock_main_window._sync_in_progress = False

    call_order = []
    mock_main_window._pull_proje_json_sync.side_effect = \
        lambda *a, **k: call_order.append("pull")
    mock_main_window._sync_project_files_and_json.side_effect = \
        lambda *a, **k: call_order.append("push")

    with patch("threading.Thread", _ImmediateThread):
        backend.sync_drive()

    assert call_order == ["pull", "push"]


def test_sync_drive_skips_without_drive(mock_main_window):
    """Drive bağlı değilse sync_drive hiçbir şey çağırmaz."""
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    mock_main_window.drive = None
    mock_main_window._sync_in_progress = False
    mock_main_window._pull_proje_json_sync = MagicMock()
    mock_main_window._sync_project_files_and_json = MagicMock()

    with patch("threading.Thread", _ImmediateThread):
        backend.sync_drive()

    mock_main_window._pull_proje_json_sync.assert_not_called()
    mock_main_window._sync_project_files_and_json.assert_not_called()


def test_open_project_detail_triggers_async_pull(mock_main_window):
    """Web'den proje detayı açılışında async JSON pull tetiklenir (madde 4)."""
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    mock_main_window._bg_index_project_docs = MagicMock()
    mock_main_window._bg_fetch_locks = MagicMock()
    mock_main_window._pull_proje_json_async = MagicMock()

    backend.open_project_detail("proj_123")

    assert mock_main_window._active_pid == "proj_123"
    mock_main_window._pull_proje_json_async.assert_called_once()
    assert mock_main_window._pull_proje_json_async.call_args[0][0] == "proj_123"


def test_open_project_detail_nonexistent_skips_pull(mock_main_window):
    """Olmayan projede pull tetiklenmez."""
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    mock_main_window._pull_proje_json_async = MagicMock()
    mock_main_window._bg_index_project_docs = MagicMock()
    mock_main_window._bg_fetch_locks = MagicMock()

    backend.open_project_detail("nonexistent_pid")

    assert mock_main_window._active_pid == "proj_123"  # korunur
    mock_main_window._pull_proje_json_async.assert_not_called()


@patch("core.backend_web.ModernMessageBox.information")
@patch("PyQt5.QtWidgets.QFileDialog.getSaveFileName",
       return_value=("/tmp/labmate_drive_fallback_out.txt", ""))
def test_download_file_drive_fallback_on_local_miss(mock_save, mock_info, mock_main_window):
    """Yerel path yoksa drive_id üzerinden DriveManager indirmesi yapılır (madde 5)."""
    from core.backend_web import WebBackend

    p = mock_main_window.projeler["proj_123"]
    missing_path = "/tmp/labmate_should_not_exist_foreign_file.bin"
    if os.path.exists(missing_path):
        os.remove(missing_path)
    p["dosyalar"] = [{
        "id": "f1", "type": "file", "name": "yabanci.bin",
        "path": missing_path, "drive_id": "drv_foreign",
    }]

    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()
    mock_main_window.drive.download_file_head.return_value = b"cloud-bytes"

    backend = WebBackend(mock_main_window)
    try:
        backend.download_file("f1")

        mock_main_window.drive.download_file_head.assert_called_once_with("drv_foreign")
        out = "/tmp/labmate_drive_fallback_out.txt"
        assert os.path.exists(out)
        with open(out, "rb") as f:
            assert f.read() == b"cloud-bytes"
        mock_info.assert_called_once()
    finally:
        for fp in ("/tmp/labmate_drive_fallback_out.txt", missing_path):
            if os.path.exists(fp):
                os.remove(fp)


@patch("core.backend_web.ModernMessageBox.warning")
def test_download_file_local_miss_and_drive_fail_warns(mock_warning, mock_main_window):
    """Yerel de yok Drive da yoksa kullanıcı uyarılır (sessiz kayıp yok)."""
    from core.backend_web import WebBackend

    p = mock_main_window.projeler["proj_123"]
    p["dosyalar"] = [{
        "id": "f1", "type": "file", "name": "yok.bin",
        "path": "/tmp/labmate_missing_nope.bin", "drive_id": "drv_x",
    }]
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()
    mock_main_window.drive.download_file_head.return_value = None

    backend = WebBackend(mock_main_window)
    backend.download_file("f1")

    mock_main_window.drive.download_file_head.assert_called_once_with("drv_x")
    mock_warning.assert_called_once()


# ═══════════════════════════════════════════════════════════════════════════
# 7) Faz 3 (Drive senkron) — boşluk A/B/D/F/G/H
# ═══════════════════════════════════════════════════════════════════════════
def test_needs_pull_saat_farki_toleransi_60sn():
    dt = parse_drive_time("2026-01-02T10:00:00.000Z")
    assert needs_pull(dt.timestamp() - 30, dt) is False    # 30sn → atla
    assert needs_pull(dt.timestamp() - 61, dt) is True     # 61sn → çek


def test_giris_yap_coklu_kok_klasorde_en_eskisini_secer(capsys):
    """orderBy=createdTime → en eski LabMate_Projects seçilir + uyarı logu."""
    dm = DriveManager()
    kayit = {}

    class _Files:
        def list(self, **kw):
            kayit.update(kw)

            class R:
                def execute(self):
                    return {"files": [
                        {"id": "eski", "createdTime": "2024-01-01T00:00:00Z"},
                        {"id": "yeni", "createdTime": "2026-01-01T00:00:00Z"},
                    ]}
            return R()

        def create(self, **kw):
            raise AssertionError("klasör zaten varken oluşturulmamalı")

    class _About:
        def get(self, **kw):
            class R:
                def execute(self):
                    return {"user": {"emailAddress": "a@b.c"}}
            return R()

    class _Svc:
        def files(self):
            return _Files()

        def about(self):
            return _About()

    with patch("core.drive.DRIVE_MEVCUT", True), \
         patch("core.drive.build", return_value=_Svc()), \
         patch("core.drive.os.path.exists", return_value=True), \
         patch("core.drive.Credentials.from_authorized_user_file") as mcred:
        mcred.return_value = type(
            "C", (), {"valid": True, "expired": False, "refresh_token": None}
        )()
        ok = dm.giris_yap()

    assert ok is True
    assert kayit.get("orderBy") == "createdTime"
    assert dm.folder_id == "eski"
    cikti = capsys.readouterr().out
    assert "Birden fazla LabMate_Projects" in cikti


def test_list_subfolders_derinlik_sayfalama_ve_guards():
    dm = DriveManager()
    assert dm.list_subfolders("kok") == []          # service yok
    assert dm.list_subfolders(None) == []           # folder_id yok

    sayfalar = {
        ("kok", None): ({"files": [{"id": "a", "name": "A"}]}, "T1"),
        ("kok", "T1"): ({"files": [{"id": "b", "name": "B"}]}, None),
        ("a", None):   ({"files": [{"id": "c", "name": "C"}]}, None),
        ("b", None):   ({"files": []}, None),
        ("c", None):   ({"files": [{"id": "d", "name": "D"}]}, None),
    }
    cagri = []

    class _Files:
        def list(self, **kw):
            q = kw.get("q", "")
            parent = q.split("'")[1]
            page = kw.get("pageToken")
            cagri.append((parent, page, kw.get("orderBy")))
            veri, token = sayfalar[(parent, page)]
            cevap = dict(veri)
            if token:
                cevap["nextPageToken"] = token

            class R:
                def execute(self):
                    return cevap
            return R()

    class _Svc:
        def files(self):
            return _Files()

    dm.service = _Svc()
    sonuc = dm.list_subfolders("kok", max_depth=2)

    assert [g["id"] for g in sonuc] == ["a", "b", "c"]
    assert ("kok", "T1") in [(p, t) for p, t, _ in cagri]   # sayfalama
    assert dm.list_subfolders("kok", max_depth=0) == []


def test_govde_icerigi_sifreli_govde_pmk_ile_cozulur(monkeypatch):
    """Ham json.loads → base64 → PMK (LabMate servisi) → None sırası."""
    import base64 as _b64
    from encryption import EncryptionManager

    dm = DriveManager()
    govde = {"id": "p7", "ad": "Sifreli Proje", "dosyalar": []}
    duz = json.dumps(govde, ensure_ascii=False).encode("utf-8")

    assert dm._govde_icerigi(duz, "f1") == govde
    assert dm._govde_icerigi(_b64.b64encode(duz), "f1") == govde
    assert dm._govde_icerigi(b"", "f1") is None

    pmk = EncryptionManager.generate_pmk()
    sifreli = EncryptionManager.encrypt_data(pmk, duz)

    monkeypatch.setattr(
        DriveManager, "get_file_metadata",
        lambda self, fid, fields="": {"id": fid, "name": "LM_Project_p7.json"},
    )
    with patch("zero_trust.LocalKeyringManager") as mock_kr:
        mock_kr.return_value.get_pmk.return_value = pmk
        assert dm._govde_icerigi(sifreli, "f1") == govde

        mock_kr.return_value.get_pmk.return_value = None
        assert dm._govde_icerigi(sifreli, "f1") is None


def test_drive_cek_is_alt_klasor_taramasi_ve_sfid(monkeypatch, tmp_path):
    """Kök altındaki per-proje klasöründeki JSON keşfedilir + sfid kaydedilir."""
    import core.window as cw

    monkeypatch.setattr(cw, "PROJECTS_DIR", str(tmp_path))
    kaydedilen = []
    monkeypatch.setattr(cw, "proje_yerel_kaydet",
                        lambda p: kaydedilen.append(p["id"]))

    w = MagicMock()
    w.ayarlar = {"drive_api_aktif": True}
    w.projeler = {}
    w._active_pid = None
    w.web_backend = MagicMock()
    w.log_ekle = MagicMock()
    w.drive = MagicMock()
    w.drive.folder_id = "KOK"
    w.drive.service = MagicMock()
    w.drive._api_lock = threading.RLock()
    w.drive.list_subfolders.return_value = [{"id": "ALT1", "name": "Proje"}]
    w.drive.scan_shared_with_me_project_jsons.return_value = []
    w.drive.dizin_oku.return_value = MagicMock()

    def _tara(folder):
        if folder == "KOK":
            return []
        return [{"id": "f_alt", "name": "LM_Project_z_alt.json",
                 "modifiedTime": "2030-01-01T00:00:00.000Z"}]

    w.drive.scan_project_jsons.side_effect = _tara
    w.drive.download_json_by_file_id.return_value = {
        "id": "z_alt", "ad": "Alt Proje", "dosyalar": [],
    }

    cw.LabMateWindow._drive_cek_is(w)

    w.drive.list_subfolders.assert_called_once_with("KOK")
    w.drive.scan_project_jsons.assert_any_call("ALT1")
    assert "z_alt" in w.projeler
    assert w.projeler["z_alt"]["shared_drive_folder_id"] == "ALT1"
    assert kaydedilen == ["z_alt"]
    w._projeler_yuklendi.emit.assert_called_once_with(w.projeler)


def test_sync_drive_tam_kesif_tetikler(mock_main_window):
    """Dashboard 🔄 butonu tam keşfi (drive_projeleri_cek) de tetikler."""
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()
    mock_main_window._sync_in_progress = False
    mock_main_window.drive_projeleri_cek = MagicMock()
    mock_main_window._pull_proje_json_sync = MagicMock()
    mock_main_window._sync_project_files_and_json = MagicMock()

    with patch("threading.Thread", _ImmediateThread):
        backend.sync_drive()

    mock_main_window.drive_projeleri_cek.assert_called_once_with()
    mock_main_window._pull_proje_json_sync.assert_called_once()
    mock_main_window._sync_project_files_and_json.assert_called_once()


def test_tick_besinci_tikte_tam_kesif_tetikler():
    """Periyodik pull timer'ı her 5. tikte bilinmeyen projeleri de tarar."""
    from core.window import LabMateWindow

    w = MagicMock()
    w.ayarlar = {"drive_api_aktif": True}
    w.drive = MagicMock()
    w.drive.service = MagicMock()
    w.drive.folder_id = "KOK"
    w.projeler = {}
    w._active_pid = None
    w._pending_saves = set()
    w._pull_busy = False
    w._push_in_progress = False
    w._sync_in_progress = False
    w._pull_round_robin = 0
    w._kesif_sayaci = 0
    w._pull_proje_json_sync = MagicMock()
    w.drive_projeleri_cek = MagicMock()
    w.log_ekle = MagicMock()

    for _ in range(4):
        LabMateWindow._tick_project_json_pull(w)
        w.drive_projeleri_cek.assert_not_called()

    LabMateWindow._tick_project_json_pull(w)

    w.drive_projeleri_cek.assert_called_once_with()
    assert w._kesif_sayaci == 0

    LabMateWindow._tick_project_json_pull(w)
    assert w.drive_projeleri_cek.call_count == 1
    assert w._kesif_sayaci == 1
