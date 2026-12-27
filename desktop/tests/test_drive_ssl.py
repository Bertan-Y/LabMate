# -*- coding: utf-8 -*-
"""Drive SSL/keep-alive bozulması ve eşzamanlı yarış testleri."""
import threading
import time
from unittest.mock import patch

from core.drive import DriveManager


class _ErrReq:
    def __init__(self, err=None, ok=None, delay=0.0):
        self.err, self.ok, self.delay = err, ok, delay

    def execute(self):
        if self.delay:
            time.sleep(self.delay)
        if self.err:
            raise self.err
        return self.ok


def test_is_conn_error_matches_ssl_and_transport():
    dm = DriveManager()
    assert dm._is_conn_error(Exception("[SSL: DECRYPTION_FAILED_OR_BAD_RECORD_MAC]"))
    assert dm._is_conn_error(Exception("IncompleteRead(0 bytes read)"))
    assert dm._is_conn_error(Exception("Connection reset by peer"))
    assert dm._is_conn_error(Exception("BadStatusLine"))
    assert not dm._is_conn_error(Exception("File not found"))


def test_execute_ssl_error_resets_service():
    dm = DriveManager()
    dm.service = object()
    dm._creds = None
    res = dm._execute_with_timeout(
        _ErrReq(err=Exception("[SSL: DECRYPTION_FAILED_OR_BAD_RECORD_MAC]")),
        timeout_seconds=5,
    )
    assert res is None
    assert dm.service is None
    assert dm._http_poisoned is True


def test_execute_timeout_resets_service():
    dm = DriveManager()
    dm.service = object()
    res = dm._execute_with_timeout(_ErrReq(delay=2.0, ok={}), timeout_seconds=0.2)
    assert res is None
    assert dm.service is None


def test_execute_serializes_concurrent_calls():
    """_api_lock sayesinde iki execute asla aynı anda çalışmaz."""
    dm = DriveManager()
    dm.service = object()
    active = []
    peaks = []

    class _Track:
        def execute(self):
            active.append(1)
            peaks.append(len(active))
            time.sleep(0.05)
            active.pop()
            return {"ok": True}

    results = []

    def run():
        results.append(dm._execute_with_timeout(_Track(), timeout_seconds=5))

    threads = [threading.Thread(target=run) for _ in range(3)]
    for t in threads:
        t.start()
    for t in threads:
        t.join(timeout=5)
    assert results == [{"ok": True}] * 3
    assert max(peaks) == 1


def test_scan_project_jsons_retries_after_ssl_reset():
    dm = DriveManager()
    calls = {"n": 0}

    class _Svc:
        def files(self):
            return self

        def list(self, **kw):
            calls["n"] += 1
            if calls["n"] == 1:
                return _ErrReq(err=Exception("SSL: bad record mac"))
            return _ErrReq(ok={"files": [
                {"id": "1", "name": "LM_Project_a.json", "modifiedTime": "2026-01-01T00:00:00Z"}
            ]})

    dm.service = _Svc()

    def ensure():
        if dm.service is None:
            dm.service = _Svc()
            return True
        return True

    dm._ensure_service = ensure
    files = dm.scan_project_jsons("folder1")
    assert calls["n"] >= 2
    assert isinstance(files, list)
    assert files and files[0]["id"] == "1"


def test_giris_yap_sets_folder_id_only_after_about():
    """folder_id, about() tamamlanmadan atanmaz (_sync_all yarışı yok)."""
    dm = DriveManager()
    order = []

    class _Files:
        def list(self, **kw):
            class R:
                def execute(self):
                    order.append("list")
                    return {"files": [{"id": "fld1"}]}
            return R()

        def create(self, **kw):
            raise AssertionError("folder exists")

    class _About:
        def get(self, **kw):
            class R:
                def execute(self):
                    order.append("about")
                    assert dm.folder_id is None
                    return {"user": {"emailAddress": "a@b.c"}}
            return R()

    class _Svc:
        def files(self):
            return _Files()

        def about(self):
            return _About()

    dm._creds = object()
    with patch("core.drive.DRIVE_MEVCUT", True), \
         patch("core.drive.build", return_value=_Svc()), \
         patch("core.drive.os.path.exists", return_value=True), \
         patch("core.drive.Credentials.from_authorized_user_file") as mcred:
        mcred.return_value = type(
            "C", (), {"valid": True, "expired": False, "refresh_token": None}
        )()
        ok = dm.giris_yap()

    assert ok is True
    assert order == ["list", "about"]
    assert dm.folder_id == "fld1"
    assert dm._cached_email == "a@b.c"
