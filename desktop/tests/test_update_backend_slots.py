# -*- coding: utf-8 -*-
"""Test update_manager backend functions and WebBackend update slots."""
import os
import sys
import json
import tempfile
import hashlib
import zipfile
from unittest.mock import MagicMock, patch

import pytest
import update_manager as um


def test_google_drive_bilgi_coz():
    # Folder URL formats
    url_f1 = "https://drive.google.com/drive/folders/FOLDER_ID_1?usp=sharing"
    item_id, is_folder = um._google_drive_bilgi_coz(url_f1)
    assert item_id == "FOLDER_ID_1"
    assert is_folder is True

    url_f2 = "https://drive.google.com/drive/u/0/folders/FOLDER_ID_2"
    item_id, is_folder = um._google_drive_bilgi_coz(url_f2)
    assert item_id == "FOLDER_ID_2"
    assert is_folder is True

    # File URL formats
    url_file1 = "https://drive.google.com/file/d/FILE_ID_1/view?usp=sharing"
    item_id, is_folder = um._google_drive_bilgi_coz(url_file1)
    assert item_id == "FILE_ID_1"
    assert is_folder is False

    url_file2 = "https://drive.google.com/uc?id=FILE_ID_2&export=download"
    item_id, is_folder = um._google_drive_bilgi_coz(url_file2)
    assert item_id == "FILE_ID_2"
    assert is_folder is False

    url_file3 = "https://drive.google.com/open?id=FILE_ID_3"
    item_id, is_folder = um._google_drive_bilgi_coz(url_file3)
    assert item_id == "FILE_ID_3"
    assert is_folder is False

    # Direct ID string
    item_id, is_folder = um._google_drive_bilgi_coz("PLAIN_ID_123")
    assert item_id == "PLAIN_ID_123"
    assert is_folder is False

    # Backward compatibility
    assert um._google_drive_id_coz(url_f1) == "FOLDER_ID_1"
    assert um._google_drive_id_coz(url_file1) == "FILE_ID_1"


def test_gdown_frozen_guard(monkeypatch):
    monkeypatch.setattr(sys, "frozen", True, raising=False)
    # gdown import edilemezse
    with patch.dict(sys.modules, {"gdown": None}):
        with pytest.raises(RuntimeError) as exc_info:
            um.guncelleme_paketi_indir("https://drive.google.com/uc?id=123", "/tmp")
        assert "frozen" in str(exc_info.value).lower()


def test_guncelleme_yukle_regex_fallback():
    pwd = "testpwd"
    h = hashlib.sha256(pwd.encode("utf-8")).hexdigest()

    with tempfile.TemporaryDirectory() as td:
        app_dir = os.path.join(td, "app")
        os.makedirs(app_dir, exist_ok=True)
        with open(os.path.join(app_dir, "import.py"), "w", encoding="utf-8") as f:
            f.write('APP_VERSION = "0.9.0"\n')

        zip_path = os.path.join(td, "pkg.zip")
        with zipfile.ZipFile(zip_path, "w") as zf:
            zf.writestr("update.md", f"# Notlar\n---\nHASH:sha256:{h}\n")
            zf.writestr("linux/import.py", 'APP_VERSION = "0.9.5"\n')

        res = um.guncelleme_yukle(
            zip_yolu=zip_path,
            mevcut_app_path=app_dir,
            update_sifresi=pwd
        )
        assert res["basarili"] is True
        assert res["yeni_versiyon"] == "0.9.5"
        assert res["python_changed"] is True


def test_webbackend_update_slots():
    from core.backend_web import WebBackend
    mock_win = MagicMock()
    mock_win.app_path = "/tmp"
    mock_win.ayarlar = {}

    wb = WebBackend(mock_win)

    # get_current_version_html
    ver = wb.get_current_version_html()
    assert isinstance(ver, str)
    assert len(ver) > 0

    # select_update_zip_html with mock
    with patch("PyQt5.QtWidgets.QFileDialog.getOpenFileName", return_value=("/tmp/fake.zip", "All Files")):
        selected = wb.select_update_zip_html()
        assert selected == "/tmp/fake.zip"

    # notify helpers exist
    assert hasattr(wb, "_notify_update_progress")
    assert hasattr(wb, "_notify_update_complete")
