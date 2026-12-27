# -*- coding: utf-8 -*-
"""Medya yükleme kilit izolasyonu (_media_lock / _media_service) testleri."""
import threading
import time
from unittest.mock import patch

from core.drive import DriveManager


class _Req:
    def __init__(self, result=None, delay=0.0):
        self._result = result
        self._delay = delay

    def execute(self):
        if self._delay:
            time.sleep(self._delay)
        return self._result


class _ResumableUploadReq:
    def __init__(self, chunks, started_event=None):
        self._chunks = list(chunks)
        self._idx = 0
        self._started_event = started_event

    def next_chunk(self):
        if self._started_event is not None:
            self._started_event.set()
        delay, status, response = self._chunks[self._idx]
        self._idx += 1
        if delay:
            time.sleep(delay)
        return status, response


class _DummyStatus:
    def __init__(self, prog=0.5, uploaded=5):
        self._prog = prog
        self.resumable_progress = uploaded

    def progress(self):
        return self._prog


def test_upload_does_not_starve_api_lock_metadata(tmp_path):
    """upload_data_file _media_lock tutarken get_file_metadata (_api_lock) beklemeden tamamlanmalı."""
    f = tmp_path / "sample.bin"
    f.write_bytes(b"labmate-test-data")

    logs = []
    dm = DriveManager(log_callback=logs.append)

    chunk_started = threading.Event()
    upload_req = _ResumableUploadReq(
        chunks=[
            (0.4, _DummyStatus(0.5, 8), None),
            (0.0, None, {"id": "drv_up_1"}),
        ],
        started_event=chunk_started,
    )

    class _MediaFiles:
        def create(self, **kw):
            return upload_req

    class _MediaSvc:
        def files(self):
            return _MediaFiles()

    class _ApiFiles:
        def get(self, **kw):
            return _Req(result={"id": kw["fileId"], "modifiedTime": "2026-01-01T00:00:00Z"})

    class _ApiSvc:
        def files(self):
            return _ApiFiles()

    dm.service = _ApiSvc()
    dm._media_service = _MediaSvc()

    upload_res = {}

    def _run_upload():
        upload_res["id"] = dm.upload_data_file(str(f), "fld_1")

    t_up = threading.Thread(target=_run_upload)
    t_up.start()

    assert chunk_started.wait(timeout=2.0), "upload next_chunk baslamadi"

    t0 = time.monotonic()
    meta = dm.get_file_metadata("drv_meta_1")
    elapsed = time.monotonic() - t0

    t_up.join(timeout=3.0)

    assert meta == {"id": "drv_meta_1", "modifiedTime": "2026-01-01T00:00:00Z"}
    assert elapsed < 0.2, f"get_file_metadata _media_lock nedeniyle bekledi: {elapsed:.3f}s"
    assert upload_res.get("id") == "drv_up_1"
    assert not any("API kilidi zaman asimi" in m for m in logs)


def test_ensure_and_reset_media_service_isolated_from_main_service():
    """_ensure_media_service ayrı service kurar; _reset_media_service ana service'e dokunmaz."""
    dm = DriveManager()
    main_svc = object()
    media_svc_1 = object()
    media_svc_2 = object()
    dm.service = main_svc
    dm._creds = object()

    with patch("core.drive.DRIVE_MEVCUT", True), \
         patch("core.drive.build", side_effect=[media_svc_1, media_svc_2]) as m_build:
        s1 = dm._ensure_media_service()
        s1_cached = dm._ensure_media_service()

        assert s1 is media_svc_1
        assert s1_cached is media_svc_1
        assert s1 is not dm.service
        assert dm._media_service is media_svc_1
        assert m_build.call_count == 1

        dm._reset_media_service()
        assert dm._media_service is None
        assert dm.service is main_svc

        s2 = dm._ensure_media_service()
        assert s2 is media_svc_2
        assert s2 is not dm.service
        assert m_build.call_count == 2


def test_ensure_media_service_fallback_when_creds_none(tmp_path):
    """_creds None iken _ensure_media_service self.service döndürür ve upload_data_file çalışır."""
    f = tmp_path / "fallback.txt"
    f.write_text("hello", encoding="utf-8")

    dm = DriveManager()
    dm._creds = None

    upload_req = _ResumableUploadReq(
        chunks=[(0.0, None, {"id": "drv_fallback_1"})],
    )

    class _Files:
        def create(self, **kw):
            return upload_req

    class _Svc:
        def files(self):
            return _Files()

    svc = _Svc()
    dm.service = svc

    assert dm._ensure_media_service() is svc
    file_id = dm.upload_data_file(str(f), "fld_1")
    assert file_id == "drv_fallback_1"


def test_next_chunk_conn_error_resets_only_media_service():
    """Chunk bağlantı hatasında yalnızca _media_service sıfırlanır, self.service korunur."""
    dm = DriveManager()
    main_svc = object()
    dm.service = main_svc
    dm._media_service = object()
    dm._creds = None

    class _FailingChunkReq:
        def next_chunk(self):
            raise Exception("[SSL: DECRYPTION_FAILED_OR_BAD_RECORD_MAC]")

    res, failed = dm._next_chunk_with_timeout(_FailingChunkReq(), timeout_seconds=2)
    assert res is None
    assert failed is True
    assert dm._media_service is None
    assert dm.service is main_svc
