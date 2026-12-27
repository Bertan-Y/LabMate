# -*- coding: utf-8 -*-
"""Dosya/video yukleme ilerleme gostergesi (upload progress) testleri."""
import json
from unittest.mock import MagicMock

from core.backend_web import WebBackend
from core.drive import DriveManager
from core.html_loader import build_index_html


class _DummyStatus:
    """Resumable upload chunk durumunu taklit eder."""

    def __init__(self, frac, resumable_progress):
        self._frac = frac
        self.resumable_progress = resumable_progress

    def progress(self):
        return self._frac


class _DummyResumableRequest:
    """Mock miras almadan next_chunk() akisini simule eden dummy request."""

    def __init__(self, chunks):
        self._chunks = list(chunks)
        self._idx = 0

    def next_chunk(self):
        res = self._chunks[self._idx]
        self._idx += 1
        return res


def _fake_drive_service(request):
    files_api = MagicMock()
    files_api.create.return_value = request
    service = MagicMock()
    service.files.return_value = files_api
    return service


def test_upload_data_file_progress_callback_chunk_akisi(tmp_path):
    sample = tmp_path / "ornek_video.mp4"
    sample.write_bytes(b"A" * 1000)

    req = _DummyResumableRequest([
        (_DummyStatus(0.25, 250), None),
        (_DummyStatus(0.75, 750), None),
        (None, {"id": "drv_123"}),
    ])

    dm = DriveManager()
    dm.service = _fake_drive_service(req)

    events = []

    def _cb(uploaded, total, pct):
        events.append((uploaded, total, pct))

    result = dm.upload_data_file(str(sample), "folder_1", progress_callback=_cb)

    assert result == "drv_123"
    assert [e[2] for e in events] == [0, 25, 75, 100]
    assert events[0] == (0, 1000, 0)
    assert events[1] == (250, 1000, 25)
    assert events[2] == (750, 1000, 75)
    assert events[3] == (1000, 1000, 100)


def test_upload_data_file_progress_callback_none(tmp_path):
    sample = tmp_path / "ornek.bin"
    sample.write_bytes(b"B" * 512)

    req = _DummyResumableRequest([
        (_DummyStatus(0.50, 256), None),
        (None, {"id": "drv_123"}),
    ])

    dm = DriveManager()
    dm.service = _fake_drive_service(req)

    result = dm.upload_data_file(str(sample), "folder_1", progress_callback=None)

    assert result == "drv_123"


def test_web_backend_upload_progress_sinyali_ve_emit(mock_main_window):
    assert hasattr(WebBackend, "upload_progress")

    backend = WebBackend(mock_main_window)
    yakalanan = []
    backend.upload_progress.connect(yakalanan.append)

    payload = {"active": True, "stage": "uploading", "percent": 42}
    backend.emit_upload_progress(payload)

    assert len(yakalanan) == 1
    parsed = json.loads(yakalanan[0])
    assert parsed == payload


def test_dosya_kopya_bitti_uygula_drive_pasif_done(mock_main_window):
    mock_main_window.ayarlar["drive_api_aktif"] = False
    backend = WebBackend(mock_main_window)
    backend._send_dashboard_data = MagicMock()

    yayinlar = []
    backend.upload_progress.connect(lambda s: yayinlar.append(json.loads(s)))

    eklenecekler = [
        {"id": "f1", "type": "file", "name": "deney.csv", "path": "/tmp/deney.csv", "parent": ""},
    ]
    backend._dosya_kopya_bitti_uygula("proj_123", "", eklenecekler)

    proje = mock_main_window.projeler["proj_123"]
    assert len(proje["dosyalar"]) == 1
    assert proje["dosyalar"][0]["name"] == "deney.csv"
    mock_main_window._proje_guncelle_sync.assert_called_once_with(proje)
    backend._send_dashboard_data.assert_called_once_with("proj_123")

    assert len(yayinlar) == 1
    assert yayinlar[0]["stage"] == "done"
    assert yayinlar[0]["active"] is False
    assert yayinlar[0]["percent"] == 100
    assert yayinlar[0]["file_name"] == "deney.csv"


def test_dosya_kopya_bitti_uygula_drive_aktif_queued(mock_main_window):
    mock_main_window.ayarlar["drive_api_aktif"] = True
    backend = WebBackend(mock_main_window)
    backend._send_dashboard_data = MagicMock()

    yayinlar = []
    backend.upload_progress.connect(lambda s: yayinlar.append(json.loads(s)))

    eklenecekler = [
        {"id": "f2", "type": "file", "name": "video.mp4", "path": "/tmp/video.mp4", "parent": ""},
    ]
    backend._dosya_kopya_bitti_uygula("proj_123", "", eklenecekler)

    proje = mock_main_window.projeler["proj_123"]
    assert len(proje["dosyalar"]) == 1
    assert proje["dosyalar"][0]["name"] == "video.mp4"
    mock_main_window._proje_guncelle_sync.assert_called_once_with(proje)
    backend._send_dashboard_data.assert_called_once_with("proj_123")

    assert len(yayinlar) == 1
    assert yayinlar[0]["stage"] == "queued"
    assert yayinlar[0]["active"] is True
    assert yayinlar[0]["percent"] == 0
    assert yayinlar[0]["file_name"] == "video.mp4"


def test_build_index_html_upload_progress_ogeleri():
    html = build_index_html()
    for isaret in (
        "upload-progress-widget",
        "files-upload-banner",
        "handleUploadProgress",
        "upload_progress.connect",
    ):
        assert isaret in html, f"Eksik UI isareti: {isaret}"
