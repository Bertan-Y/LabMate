# -*- coding: utf-8 -*-
"""Dosya silme kaliciligi (tombstone), yerel temizlik ve Drive silme testleri."""
import os
import threading
from types import SimpleNamespace
from unittest.mock import MagicMock

from googleapiclient.errors import HttpError

from core import backend_web
from core.backend_web import WebBackend
from core.drive import DriveManager, merge_project_data
from core.html_loader import build_index_html


def test_merge_project_data_tombstone_silinen_dosyayi_engeller():
    base = {
        "id": "p1",
        "deleted_file_ids": ["f1"],
        "dosyalar": [],
    }
    other = {
        "id": "p1",
        "dosyalar": [
            {"id": "f1", "type": "file", "name": "silinen.txt"},
            {"id": "f2", "type": "file", "name": "kalan.txt"},
        ],
    }

    merged = merge_project_data(base, other)

    ids = [d["id"] for d in merged["dosyalar"]]
    assert "f1" not in ids
    assert ids == ["f2"]
    assert "f1" in merged["deleted_file_ids"]


def test_delete_drive_file_basarili_cagri():
    dm = DriveManager()
    req = MagicMock()
    req.execute.return_value = {}
    files_api = MagicMock()
    files_api.delete.return_value = req
    service = MagicMock()
    service.files.return_value = files_api
    dm.service = service

    ok = dm.delete_drive_file("drv_999")

    assert ok is True
    files_api.delete.assert_called_once_with(fileId="drv_999")


def test_delete_drive_file_404_true_doner():
    dm = DriveManager()
    resp = SimpleNamespace(status=404, reason="Not Found")
    err = HttpError(resp=resp, content=b'{"error": {"message": "File not found"}}')

    req = MagicMock()
    req.execute.side_effect = err
    files_api = MagicMock()
    files_api.delete.return_value = req
    service = MagicMock()
    service.files.return_value = files_api
    dm.service = service

    ok = dm.delete_drive_file("drv_yok")

    assert ok is True
    files_api.delete.assert_called_once_with(fileId="drv_yok")


def test_delete_file_html_tombstone_yerel_temizlik_ve_drive_silme(
    tmp_path, monkeypatch, mock_main_window
):
    monkeypatch.setattr(backend_web, "BASE_DIR", str(tmp_path))
    uploads_dir = tmp_path / "uploads"
    uploads_dir.mkdir(parents=True, exist_ok=True)
    yerel_dosya = uploads_dir / "alt_veri.csv"
    yerel_dosya.write_bytes(b"col1,col2\n1,2\n")
    korunan_dosya = uploads_dir / "baska.csv"
    korunan_dosya.write_bytes(b"keep\n")

    silinen_drive_idler = []
    cagri_event = threading.Event()

    def _fake_delete_drive_file(did):
        silinen_drive_idler.append(did)
        cagri_event.set()
        return True

    drive_mgr = MagicMock()
    drive_mgr.service = object()
    drive_mgr.delete_drive_file.side_effect = _fake_delete_drive_file

    mock_main_window.ayarlar["drive_api_aktif"] = True
    mock_main_window.drive = drive_mgr

    proje = mock_main_window.projeler["proj_123"]
    proje["dosyalar"] = [
        {"id": "fld_1", "type": "folder", "name": "Ham Veriler", "parent": ""},
        {
            "id": "file_1",
            "type": "file",
            "name": "alt_veri.csv",
            "path": str(yerel_dosya),
            "parent": "fld_1",
            "drive_id": "drv_file_1",
        },
        {
            "id": "file_2",
            "type": "file",
            "name": "baska.csv",
            "path": str(korunan_dosya),
            "parent": "",
            "drive_id": "drv_file_2",
        },
    ]

    backend = WebBackend(mock_main_window)
    backend._send_dashboard_data = MagicMock()

    backend.delete_file_html("fld_1")

    assert cagri_event.wait(timeout=2.0), "drive.delete_drive_file arka planda cagrilmadi"
    assert [d["id"] for d in proje["dosyalar"]] == ["file_2"]
    for beklenen_id in ("fld_1", "file_1", "drv_file_1"):
        assert beklenen_id in proje["deleted_file_ids"]
    assert not os.path.exists(str(yerel_dosya))
    assert os.path.exists(str(korunan_dosya))
    assert silinen_drive_idler == ["drv_file_1"]
    mock_main_window._proje_guncelle_sync.assert_called_once_with(proje)
    backend._send_dashboard_data.assert_called_once_with("proj_123")


def test_build_index_html_data_sil_butonu_icerir():
    html = build_index_html()
    assert "data-sil" in html
