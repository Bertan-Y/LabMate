# -*- coding: utf-8 -*-
"""v0.9 Bulut-bağımlı (cloud-only) dosya senkron testleri.

Davranış sözleşmesi:
  - Varsayılan: cloud-only — BackgroundSyncManager işaretsiz dosyanın
    içeriğini toplu indirmez ([Sync-Bg] Yerel olmayan dosya ... döngüsü yok).
  - Sadece açıkça yerel/işaretli girdiler (storage_policy FORCE_LOCAL/LOCAL
    ya da yerel/indir/pin bayrakları) arka planda indirilir.
  - open_file_by_id tıklamada yine de Drive'dan indirir.
  - Tıklama ile yapılan indirme cloud mtime'ı korur; arka plan senkron
    hemen 'Yerel sürüm buluta yükleniyor' döngüsüne girmez.
"""
import calendar
import datetime as _dt
import importlib
import os
from unittest.mock import MagicMock, patch

import pytest
from PyQt5.QtTest import QTest

from core.drive import wants_local_copy, apply_cloud_mtime


# ═══════════════════════════════════════════════════════════════════════════
# Yardımcılar
# ═══════════════════════════════════════════════════════════════════════════
def _point_uploads_to(tmp_path, monkeypatch):
    """import.UPLOADS_DIR → test tmp (gerçek uploads dizinine yazma)."""
    imp = importlib.import_module("import")
    uploads = str(tmp_path / "uploads")
    os.makedirs(uploads, exist_ok=True)
    monkeypatch.setattr(imp, "UPLOADS_DIR", uploads)
    return uploads


def _fake_app():
    app = MagicMock()
    app.drive = MagicMock()
    app.drive.service = MagicMock()
    app.projeler = {"p1": {"id": "p1", "ad": "P", "dosyalar": []}}
    app.log_ekle = MagicMock()
    return app


def _cloud_meta(file_id="drv_x", modified="2026-01-01T10:00:00.000Z"):
    return {"id": file_id, "modifiedTime": modified}


def _logs_contain(app, needle):
    return any(needle in str(c) for c in app.log_ekle.call_args_list)


# ═══════════════════════════════════════════════════════════════════════════
# 1) Şema işaretleyicileri — wants_local_copy
# ═══════════════════════════════════════════════════════════════════════════
def test_wants_local_copy_defaults_false_for_auto_and_missing():
    assert wants_local_copy({"storage_policy": "AUTO"}) is False
    assert wants_local_copy({}) is False
    assert wants_local_copy({"storage_policy": None}) is False
    assert wants_local_copy(None) is False
    assert wants_local_copy("not-a-dict") is False


def test_wants_local_copy_true_for_marked_policies_and_flags():
    # modern + legacy politika alanları
    assert wants_local_copy({"storage_policy": "FORCE_LOCAL"}) is True
    assert wants_local_copy({"storage_policy": "LOCAL"}) is True
    # bayrak alanları (girdi şemasında görülen yerel/indir/pin ailesi)
    assert wants_local_copy({"indir": True}) is True
    assert wants_local_copy({"download": True}) is True
    assert wants_local_copy({"pin": True}) is True
    assert wants_local_copy({"pinned": "true"}) is True
    assert wants_local_copy({"keep_local": "1"}) is True
    assert wants_local_copy({"yerel": "evet"}) is True
    assert wants_local_copy({"local": True}) is True
    assert wants_local_copy({"is_local": True}) is True


def test_wants_local_copy_force_cloud_wins_over_flags():
    assert wants_local_copy({"storage_policy": "FORCE_CLOUD"}) is False
    # açıkça bulut tercihi, zayıf bayrakları ezer
    assert wants_local_copy({"storage_policy": "FORCE_CLOUD", "indir": True}) is False


def test_apply_cloud_mtime_sets_utc_epoch(tmp_path):
    f = tmp_path / "x.bin"
    f.write_bytes(b"abc")
    ok = apply_cloud_mtime(str(f), "2026-01-01T10:00:00.000Z")
    assert ok is True
    expected = calendar.timegm(_dt.datetime(2026, 1, 1, 10, 0, 0).timetuple())
    assert os.path.getmtime(str(f)) == pytest.approx(expected, abs=1)
    # geçersiz girdi → False, dosya değişmez
    assert apply_cloud_mtime(str(f), "bozuk") is False
    assert apply_cloud_mtime(str(tmp_path / "yok.bin"), "2026-01-01T10:00:00Z") is False


# ═══════════════════════════════════════════════════════════════════════════
# 2) BackgroundSyncManager — GATE: işaretsiz cloud dosya İNDİRİLMEZ
# ═══════════════════════════════════════════════════════════════════════════
@pytest.mark.parametrize("extras", [
    {},                                  # hiçbir işaret yok
    {"storage_policy": "AUTO"},          # varsayılan
    {"storage_policy": "FORCE_CLOUD"},   # açıkça bulut
    {"storage_policy": "FORCE_CLOUD", "indir": True},  # bulut tercihi bayrağı ezer
])
def test_background_sync_skips_unmarked_cloud_file(tmp_path, monkeypatch, extras):
    """Yerel olmayan + işaretsiz girdi bulutta kalır; bayt inmez."""
    from core.sync import BackgroundSyncManager

    uploads = _point_uploads_to(tmp_path, monkeypatch)
    app = _fake_app()
    entry = {
        "id": "f1", "type": "file", "name": "cloud_only.txt",
        "path": str(tmp_path / "foreign_or_missing" / "cloud_only.txt"),
        "drive_id": "drv_cloud",
    }
    entry.update(extras)
    app.projeler["p1"]["dosyalar"].append(entry)
    original_path = entry["path"]

    mgr = BackgroundSyncManager(app)
    mgr._scan_all_projects()

    app.drive.download_file_head.assert_not_called()
    app.drive.update_file_head.assert_not_called()
    assert entry["path"] == original_path  # placeholder aynen kalır
    assert not os.path.exists(os.path.join(uploads, "cloud_only.txt"))
    assert not _logs_contain(app, "indirildi")
    assert not _logs_contain(app, "buluta yükleniyor")


def test_background_sync_skips_evicted_unmarked_file(tmp_path, monkeypatch):
    """is_evicted + işaretsiz → bulutta kalır (indirme tetiklenmez)."""
    from core.sync import BackgroundSyncManager

    _point_uploads_to(tmp_path, monkeypatch)
    app = _fake_app()
    entry = {
        "id": "f1", "type": "file", "name": "evicted.txt",
        "path": str(tmp_path / "uploads" / "evicted.txt"),
        "drive_id": "drv_ev", "storage_policy": "AUTO", "is_evicted": True,
    }
    app.projeler["p1"]["dosyalar"].append(entry)

    mgr = BackgroundSyncManager(app)
    mgr._scan_all_projects()

    app.drive.download_file_head.assert_not_called()
    assert entry["is_evicted"] is True


def test_background_sync_no_pull_when_unmarked_local_exists_and_cloud_newer(
        tmp_path, monkeypatch):
    """İşaretsiz + yerel kopya var + bulut daha yeni → pull YOK.

    Kullanıcı sözleşmesi: görünsün ama indirmesin; içerik indirme
    yalnız açıkça işaretli girdilerde (ya da tıklamada) olur.
    """
    from core.sync import BackgroundSyncManager

    _point_uploads_to(tmp_path, monkeypatch)
    app = _fake_app()
    local = tmp_path / "existing_auto.txt"
    local.write_text("local-copy")
    # yerel mtime eski (2020), cloud 2026 → diff > 10 (pull tetiklerdi)
    os.utime(local, (1577836800, 1577836800))
    entry = {
        "id": "f1", "type": "file", "name": "existing_auto.txt",
        "path": str(local), "drive_id": "drv_auto_local",
        "storage_policy": "AUTO",
    }
    app.projeler["p1"]["dosyalar"].append(entry)
    app.drive.get_file_metadata.return_value = _cloud_meta(
        "drv_auto_local", "2026-06-01T12:00:00.000Z")

    mgr = BackgroundSyncManager(app)
    mgr._scan_all_projects()

    app.drive.download_file_head.assert_not_called()
    app.drive.update_file_head.assert_not_called()
    assert local.read_text() == "local-copy"  # içerik bozulmadı
    assert not _logs_contain(app, "Buluttan güncel sürüm")


def test_background_sync_pushes_unmarked_when_local_newer(tmp_path, monkeypatch):
    """İşaretsiz + yerel daha yeni → push (yükleme) yapılır; indirme yok."""
    from core.sync import BackgroundSyncManager

    _point_uploads_to(tmp_path, monkeypatch)
    app = _fake_app()
    local = tmp_path / "edited_auto.txt"
    local.write_text("user-edited")
    # yerel mtime çok yeni (2100), cloud 2020 → diff < -10
    os.utime(local, (4102444800, 4102444800))
    entry = {
        "id": "f1", "type": "file", "name": "edited_auto.txt",
        "path": str(local), "drive_id": "drv_push",
        "storage_policy": "AUTO",
    }
    app.projeler["p1"]["dosyalar"].append(entry)
    app.drive.get_file_metadata.return_value = _cloud_meta(
        "drv_push", "2020-01-01T10:00:00.000Z")

    mgr = BackgroundSyncManager(app)
    mgr._scan_all_projects()

    app.drive.download_file_head.assert_not_called()
    app.drive.update_file_head.assert_called_once_with("drv_push", str(local))
    assert _logs_contain(app, "buluta yükleniyor")


# ═══════════════════════════════════════════════════════════════════════════
# 3) BackgroundSyncManager — işaretli girdi İNDİRİLİR (davranış korunur)
# ═══════════════════════════════════════════════════════════════════════════
@pytest.mark.parametrize("mark", [
    {"storage_policy": "FORCE_LOCAL"},   # modern "Sadece Yerelde"
    {"storage_policy": "LOCAL"},         # legacy alan değeri
    {"indir": True},                     # explicit indirme bayrağı
    {"pin": "true"},                     # pin bayrağı
    {"is_local": True},                  # yerel işareti
])
def test_background_sync_downloads_marked_local_file(tmp_path, monkeypatch, mark):
    """Açıkça yerel/işaretli girdi eksik yerel kopya için indirilir."""
    from core.sync import BackgroundSyncManager

    uploads = _point_uploads_to(tmp_path, monkeypatch)
    app = _fake_app()
    entry = {
        "id": "f2", "type": "file", "name": "marked.bin",
        "path": str(tmp_path / "missing_elsewhere" / "marked.bin"),
        "drive_id": "drv_marked",
    }
    entry.update(mark)
    app.projeler["p1"]["dosyalar"].append(entry)
    app.drive.download_file_head.return_value = b"marked-bytes"
    app.drive.get_file_metadata.return_value = _cloud_meta("drv_marked")

    mgr = BackgroundSyncManager(app)
    mgr._scan_all_projects()

    app.drive.download_file_head.assert_called_once_with("drv_marked")
    target = os.path.join(uploads, "marked.bin")
    assert entry["path"] == target
    with open(target, "rb") as f:
        assert f.read() == b"marked-bytes"
    assert entry["is_evicted"] is False
    assert _logs_contain(app, "indirildi")
    # indirme sonrası mtime = cloud modifiedTime → bir sonraki taramada
    # ne tekrar indirme ne de 'buluta yükleniyor' döngüsü olur
    app.drive.download_file_head.reset_mock()
    app.drive.get_file_metadata.return_value = _cloud_meta("drv_marked")
    mgr._scan_all_projects()
    app.drive.download_file_head.assert_not_called()
    app.drive.update_file_head.assert_not_called()


def test_background_sync_downloads_marked_even_if_evicted(tmp_path, monkeypatch):
    """is_evicted + FORCE_LOCAL → yine de indirilir (işaretli istisna)."""
    from core.sync import BackgroundSyncManager

    uploads = _point_uploads_to(tmp_path, monkeypatch)
    app = _fake_app()
    entry = {
        "id": "f3", "type": "file", "name": "evicted_marked.bin",
        "path": str(tmp_path / "uploads" / "evicted_marked.bin"),
        "drive_id": "drv_em", "storage_policy": "FORCE_LOCAL", "is_evicted": True,
    }
    app.projeler["p1"]["dosyalar"].append(entry)
    app.drive.download_file_head.return_value = b"back-local"
    app.drive.get_file_metadata.return_value = _cloud_meta("drv_em")

    mgr = BackgroundSyncManager(app)
    mgr._scan_all_projects()

    app.drive.download_file_head.assert_called_once_with("drv_em")
    assert os.path.isfile(entry["path"])
    assert entry["is_evicted"] is False


# ═══════════════════════════════════════════════════════════════════════════
# 4) open_file_by_id — tıklamada İNDİRİR (davranış korunur)
# ═══════════════════════════════════════════════════════════════════════════
def test_open_file_by_id_downloads_on_click(mock_main_window, tmp_path, monkeypatch):
    """Tıklama/open: yerel yoksa Drive'dan indirir (cloud-only olsa bile)."""
    import core.backend_web as backend_mod
    uploads = str(tmp_path / "uploads")
    os.makedirs(uploads, exist_ok=True)
    monkeypatch.setattr(backend_mod, "UPLOADS_DIR", uploads, raising=False)

    p = mock_main_window.projeler["proj_123"]
    missing = tmp_path / "never_downloaded.pdf"
    entry = {
        "id": "f1", "type": "file", "name": "never_downloaded.pdf",
        "path": str(missing), "drive_id": "drv_click",
        "storage_policy": "AUTO",  # işaretsiz — ama tıklama indirir
    }
    p["dosyalar"] = [entry]
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()
    mock_main_window.drive.download_file_head.return_value = b"%PDF-click-bytes"
    mock_main_window.drive.get_file_metadata.return_value = _cloud_meta("drv_click")

    from core.backend_web import WebBackend
    backend = WebBackend(mock_main_window)

    if os.name == "nt":
        with patch("core.backend_web.ModernMessageBox.warning") as mock_warn, \
             patch("os.startfile", create=True) as mock_startfile:
            backend.open_file_by_id("f1")
            QTest.qWait(200)  # QTimer.singleShot(0, _resolve_and_open)
        mock_startfile.assert_called()
    else:
        with patch("core.backend_web.ModernMessageBox.warning") as mock_warn, \
             patch("subprocess.Popen") as mock_popen:
            backend.open_file_by_id("f1")
            QTest.qWait(200)  # QTimer.singleShot(0, _resolve_and_open)
        mock_popen.assert_called()          # açma denemesi yapıldı

    mock_main_window.drive.download_file_head.assert_called_once_with("drv_click")
    target = os.path.join(uploads, "never_downloaded.pdf")
    assert entry["path"] == target
    with open(target, "rb") as f:
        assert f.read() == b"%PDF-click-bytes"
    mock_warn.assert_not_called()       # hata yok
    assert not missing.exists()         # yabancı/eksik path'e yazılmadı


def test_open_download_does_not_force_immediate_background_upload(
        mock_main_window, tmp_path, monkeypatch):
    """Tıklama indirmesi sonrası arka plan senkron push yapmaz (döngü yok)."""
    import core.backend_web as backend_mod
    uploads = str(tmp_path / "uploads")
    os.makedirs(uploads, exist_ok=True)
    monkeypatch.setattr(backend_mod, "UPLOADS_DIR", uploads, raising=False)

    p = mock_main_window.projeler["proj_123"]
    entry = {
        "id": "f1", "type": "file", "name": "opened.txt",
        "path": str(tmp_path / "missing" / "opened.txt"),
        "drive_id": "drv_open", "storage_policy": "AUTO",
    }
    p["dosyalar"] = [entry]
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()
    mock_main_window.drive.download_file_head.return_value = b"cloud-content"
    mock_main_window.drive.get_file_metadata.return_value = _cloud_meta("drv_open")

    from core.backend_web import WebBackend
    backend = WebBackend(mock_main_window)
    with patch("core.backend_web.ModernMessageBox.warning"), \
         patch("subprocess.Popen"):
        backend.open_file_by_id("f1")
        QTest.qWait(200)

    assert os.path.isfile(entry["path"])
    mock_main_window.drive.download_file_head.assert_called_once_with("drv_open")

    # arka plan taraması: içerik cloud ile aynı → indirme YOK, push YOK
    from core.sync import BackgroundSyncManager
    mgr = BackgroundSyncManager(mock_main_window)
    mgr._scan_all_projects()

    mock_main_window.drive.download_file_head.assert_called_once_with("drv_open")
    mock_main_window.drive.update_file_head.assert_not_called()
    assert not any("buluta yükleniyor" in str(c)
                   for c in mock_main_window.log_ekle.call_args_list)
