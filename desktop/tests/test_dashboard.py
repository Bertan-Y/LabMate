import json


def test_dashboard_no_active_project(app_module, mock_main_window):
    mock_main_window._active_pid = None
    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    backend.request_data()

    assert len(emitted_data) == 1
    data = emitted_data[0]
    assert data["active_pid"] is None
    assert data["stats"]["active_project_name"] == "Genel Çalışma Alanı"


def test_dashboard_with_files(app_module, mock_main_window, tmp_path):
    p = mock_main_window.projeler["proj_123"]
    notlar_path = tmp_path / "notlar.txt"
    notlar_path.write_text("test", encoding="utf-8")
    p["dosyalar"] = [
        {"id": "f1", "type": "file", "name": "notlar.txt", "path": str(notlar_path)},
        {"id": "f2", "type": "folder", "name": "Veriler", "path": ""},
    ]

    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    backend.request_data()

    assert len(emitted_data) == 1
    data = emitted_data[0]
    assert data["stats"]["total_files"] == 2
    assert len(data["recent_files"]) == 1


def test_dashboard_active_project_uyeler_string_fallback(app_module, mock_main_window):
    """proj_123'te `uyeler` yok → arastirmacilar string'inden dönüştürülür."""
    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    backend.request_data()

    ap = emitted_data[0]["active_project"]
    assert ap["uyeler"] == [
        {"ad": "Test User", "unvan": "Dr.", "email": None, "rol": "member"},
    ]
    # Kural 1: display `arastirmacilar` title'sız (conftest mock: "Test User")
    assert ap["arastirmacilar"] == "Test User"
    assert "Dr." not in ap["arastirmacilar"]
    assert "Öğrenci" not in ap["arastirmacilar"]


def test_dashboard_active_project_uyeler_alani_passthrough(app_module, mock_main_window):
    """Mevcut `uyeler` listesi backend tarafından değiştirilmeden geçer."""
    p = mock_main_window.projeler["proj_123"]
    uyeler = [
        {"ad": "Ayşe Yılmaz", "unvan": "Prof. Dr.", "email": None, "rol": "owner"},
        {"ad": "Hakan Öz", "unvan": "Öğrenci", "email": None, "rol": "member"},
    ]
    p["uyeler"] = uyeler

    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    backend.request_data()

    ap = emitted_data[0]["active_project"]
    assert ap["uyeler"] == uyeler
    assert ap["arastirmacilar"] == "Ayşe Yılmaz, Hakan Öz"
    assert "Prof. Dr." not in ap["arastirmacilar"]
    assert "Öğrenci" not in ap["arastirmacilar"]


def test_dashboard_no_active_pid_with_multiple_projects(app_module, mock_main_window):
    mock_main_window._active_pid = None
    mock_main_window.projeler = {
        "proj_1": {"id": "proj_1", "ad": "Proje A", "baslangic": "2026-01-01", "durum": "Aktif", "dosyalar": [{"id": "f1", "type": "file", "name": "a.txt"}], "todo_list": [], "arastirmacilar": "", "envanter": [], "prosedur_listesi": [], "lab_defteri": [], "deneyler": [], "ornekler": []},
        "proj_2": {"id": "proj_2", "ad": "Proje B", "baslangic": "2026-02-01", "durum": "Aktif", "dosyalar": [{"id": "f2", "type": "file", "name": "b.txt"}, {"id": "f3", "type": "file", "name": "c.txt"}], "todo_list": [{"completed": False}], "arastirmacilar": "", "envanter": [], "prosedur_listesi": [], "lab_defteri": [], "deneyler": [], "ornekler": []},
    }

    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    backend.request_data()

    assert len(emitted_data) == 1
    data = emitted_data[0]
    assert data["stats"]["total_files"] == 3
    assert data["stats"]["pending_tasks"] == 1
    assert len(data["projects"]) == 2
