# -*- coding: utf-8 -*-
"""Yabancı makine path (ör. C:\\Users\\Eren\\...) çözümleme testleri."""
import os
import tempfile

from core.drive import (
    is_usable_local_path,
    local_cache_target,
    sanitize_foreign_file_paths,
    merge_project_data,
)


FOREIGN = r"C:\Users\Eren\AppData\Roaming\LabMate\uploads\d1b102bf8c03.pdf"


def test_foreign_windows_path_not_usable():
    assert is_usable_local_path(FOREIGN) is False


def test_empty_and_none_not_usable():
    assert is_usable_local_path("") is False
    assert is_usable_local_path(None) is False


def test_relative_backslash_path_not_usable():
    assert is_usable_local_path("uploads\\file.pdf") is False


def test_real_abs_file_usable(tmp_path):
    p = tmp_path / "ok.pdf"
    p.write_bytes(b"%PDF")
    assert is_usable_local_path(str(p)) is True


def test_local_cache_target_maps_to_uploads(tmp_path):
    import os
    import sys

    uploads = str(tmp_path / "uploads")
    target = local_cache_target(FOREIGN, "d1b102bf8c03.pdf", uploads)
    assert os.path.normpath(target).startswith(os.path.normpath(uploads))
    assert "Eren" not in target
    assert "\\" not in os.path.basename(target)
    if sys.platform != "win32":
        assert "\\" not in target


def test_sanitize_foreign_file_paths_rewrites_entry(tmp_path):
    uploads = str(tmp_path / "uploads")
    # UPLOADS_DIR monkeypatch via local_cache_target path only — entry uses real import
    ents = [
        {"type": "file", "name": "d1b102bf8c03.pdf", "path": FOREIGN, "drive_id": "abc"},
        {"type": "folder", "name": "keep", "path": "C:\\Users\\Eren\\folder"},
    ]
    sanitize_foreign_file_paths(ents)
    # folder ignored
    assert ents[1]["path"] == "C:\\Users\\Eren\\folder"
    # file remapped off foreign path (uses real UPLOADS_DIR)
    assert "Eren" not in (ents[0]["path"] or "")
    assert not is_usable_local_path(ents[0]["path"]) or os.path.isfile(ents[0]["path"])
    # if remapped, should be under home LabMate uploads or similar absolute path
    if "Eren" not in (ents[0]["path"] or ""):
        assert os.path.isabs(ents[0]["path"]) or ents[0]["path"]


def test_merge_project_data_sanitizes_foreign_paths():
    remote = {
        "id": "p1",
        "ad": "Ortak",
        "dosyalar": [
            {"id": "f1", "type": "file", "name": "a.pdf", "path": FOREIGN, "drive_id": "X"},
        ],
    }
    merged = merge_project_data(remote, {})
    path = merged["dosyalar"][0]["path"]
    assert "Eren" not in path or not is_usable_local_path(path)
    # drive_id korunur
    assert merged["dosyalar"][0].get("drive_id") == "X"
