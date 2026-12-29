import json
from unittest.mock import patch, MagicMock
from PyQt5.QtWidgets import QMessageBox


@patch("core.backend_web.ModernMessageBox.warning")
@patch("PyQt5.QtWidgets.QInputDialog.getText", return_value=("Yeni Klasör", True))
def test_add_folder(mock_gettext, mock_warning, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)

    backend.add_folder()

    p = mock_main_window.projeler["proj_123"]
    folders = [d for d in p["dosyalar"] if d["type"] == "folder"]
    assert len(folders) == 1
    assert folders[0]["name"] == "Yeni Klasör"
    mock_main_window._proje_guncelle_sync.assert_called_once_with(p)


@patch("core.backend_web.ModernMessageBox.information")
def test_download_file(mock_info, app_module, mock_main_window, tmp_path, monkeypatch):
    out = str(tmp_path / "test_output.txt")
    monkeypatch.setattr(
        "PyQt5.QtWidgets.QFileDialog.getSaveFileName",
        lambda *a, **kw: (out, ""),
    )
    p = mock_main_window.projeler["proj_123"]
    src = tmp_path / "test_source.txt"
    src.write_text("test content")
    p["dosyalar"] = [
        {"id": "f1", "type": "file", "name": "test_source.txt", "path": str(src)},
    ]

    backend = app_module.WebBackend(mock_main_window)
    backend.download_file("f1")

    mock_info.assert_called_once()
    assert "Başarılı" in mock_info.call_args[0]


@patch("core.backend_web.ModernMessageBox.warning")
def test_open_project_detail_nonexistent(mock_warning, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    
    backend.open_project_detail("nonexistent_pid")
    
    assert mock_main_window._active_pid == "proj_123", "Should keep previous active pid"


@patch("core.backend_web.ayarlari_kaydet")
def test_save_profile_no_name_change(mock_ayarlari_kaydet, app_module, mock_main_window):
    mock_main_window.ayarlar["user_name"] = ""
    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    backend.save_profile("Prof.", "New User", "0000-0003", "Inst")
    mock_ayarlari_kaydet.assert_called_once_with(mock_main_window.ayarlar)

    assert mock_main_window.ayarlar["user_name"] == "New User"
    assert len(emitted_data) == 1


def test_delete_envanter(app_module, mock_main_window, tmp_path, monkeypatch):
    from core import envanter_store as es
    monkeypatch.setattr(es, "ENV_ROOT", str(tmp_path / "envanter"))
    es.sifirla_cache()

    k1 = es.ekle({"ad": "Mikroskop", "miktar": 1, "birim": "adet"}, "proj_123")
    k2 = es.ekle({"ad": "Pipet", "miktar": 5, "birim": "adet"}, "proj_123")

    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    with patch("core.backend_web.ModernMessageBox.question", return_value=QMessageBox.Yes):
        backend.delete_envanter(k1["eid"])

    kalan = es.tumunu_oku()
    assert k1["eid"] not in kalan
    assert k2["eid"] in kalan
    assert kalan[k2["eid"]]["ad"] == "Pipet"
    assert emitted_data, "dashboard push bekleniyor"
    es.sifirla_cache()


def test_trigger_emergency_creates_undeletable_entry(app_module, mock_main_window):
    with patch("core.backend_web.ModernMessageBox.warning"):
        backend = app_module.WebBackend(mock_main_window)
        backend.trigger_emergency("Deprem", "Sarsıntı hissedildi, tahliye ediliyor.")

    p = mock_main_window.projeler["proj_123"]
    entry = p["lab_defteri"][0]
    assert entry["undeletable"] is True
    assert entry["is_emergency"] is True
    assert "Deprem" in entry["icerik"]
