import os
import sys
import importlib
import importlib.util
import pytest
from unittest.mock import MagicMock

# Sandbox / read-only HOME izolasyonu: ~/.local yazılamıyorsa /tmp'ye yönlendir
try:
    _probe = os.path.join(os.path.expanduser("~"), ".local", "share", "LabMate")
    os.makedirs(_probe, exist_ok=True)
except OSError:
    os.environ["HOME"] = "/tmp"

# Açıkça belirtilmiş QT_QPA_PLATFORM (örn. offscreen) varsa Wayland tespiti ezmesin
_explicit_qpa = os.environ.get("QT_QPA_PLATFORM")
if _explicit_qpa:
    os.environ.pop("WAYLAND_DISPLAY", None)

# google_auth_oauthlib çevrimdışı/minimal test ortamında eksikse stub'la
if "google_auth_oauthlib" not in sys.modules:
    try:
        import google_auth_oauthlib  # noqa: F401
    except ImportError:
        sys.modules["google_auth_oauthlib"] = MagicMock()
        sys.modules["google_auth_oauthlib.flow"] = MagicMock()

# Import PyQt5 QApplication for QObject signals / slots
from PyQt5.QtWidgets import QApplication

# ── Gerçek ~/.local/share/LabMate/.gpu_* kalkanı ────────────────────────────
# import.py modül seviyesinde `_gpu_modunu_belirle()` çalıştırır; crash-marker
# varsa onu tüketir ve 12 saatlik cooldown dosyası yazar. Test süreci gerçek
# kullanıcı verisine dokunmamalı: ilk import sırasında bu dosyalar geçici olarak
# kaldırılır, import biter bitmez (başarı ya da hata) aynı içerik/mtime ile
# geri konur. Süreç boyunca üretilen geçici dosyalar temizlenir.
_ATLA = object()
_GPU_KALKAN_DOSYALARI = (
    os.path.join(os.path.expanduser("~"), ".local", "share", "LabMate", ".gpu_crash_marker"),
    os.path.join(os.path.expanduser("~"), ".local", "share", "LabMate", ".gpu_fallback_until"),
)


def _gpu_dosyalarini_kalkana_al():
    durum = []
    for yol in _GPU_KALKAN_DOSYALARI:
        try:
            if not os.path.exists(yol):
                durum.append((yol, None, None))
                continue
            with open(yol, "rb") as f:
                veri = f.read()
            mtime = os.stat(yol).st_mtime_ns
            os.remove(yol)
            durum.append((yol, veri, mtime))
        except OSError:
            durum.append((yol, _ATLA, None))
    return durum


def _gpu_dosyalarini_geri_koy(durum):
    for yol, veri, mtime in durum:
        try:
            if veri is _ATLA:
                continue
            if veri is None:
                if os.path.exists(yol):
                    os.remove(yol)
                continue
            if os.path.exists(yol):
                os.remove(yol)
            with open(yol, "wb") as f:
                f.write(veri)
            os.utime(yol, ns=(mtime, mtime))
        except OSError:
            pass


_GPU_KALKAN = _gpu_dosyalarini_kalkana_al()
try:
    importlib.import_module("import")
finally:
    _gpu_dosyalarini_geri_koy(_GPU_KALKAN)

@pytest.fixture(scope="session", autouse=True)
def qapp():
    app = QApplication.instance()
    if app is None:
        app = QApplication(sys.argv)
    yield app

@pytest.fixture(autouse=True)
def isolate_ayarlar(tmp_path, monkeypatch):
    """Point every ayarlar.json writer at a per-test temp file.

    Tests that call save_profile / complete_onboarding must never touch the
    real ~/.local/share/LabMate/ayarlar.json (wipes onboarding_done etc.).
    """
    fake = str(tmp_path / "ayarlar.json")
    with open(fake, "w", encoding="utf-8") as f:
        f.write("{}")

    import importlib as _importlib
    try:
        labmate_import = _importlib.import_module("import")
        monkeypatch.setattr(labmate_import, "AYAR_DOSYASI", fake)
    except Exception:
        pass

    yield fake

    # If app_module was already in sys.modules, keep it isolated too
    mod = sys.modules.get("app_module")
    if mod is not None and hasattr(mod, "AYAR_DOSYASI"):
        monkeypatch.setattr(mod, "AYAR_DOSYASI", fake, raising=False)


@pytest.fixture(autouse=True)
def isolate_envanter(tmp_path, monkeypatch):
    """Her testi kendi tmp ENV_ROOT'unda çalıştır; cache'i düşür.

    Gerçek ~/.local/share/LabMate/envanter ASLA yazılmaz; ENV_ROOT her
    çağrıda okunduğu için monkeypatch doğrudan çalışır.
    """
    from core import envanter_store as es

    kok = str(tmp_path / "envanter")
    monkeypatch.setattr(es, "ENV_ROOT", kok)
    es.sifirla_cache()
    yield kok
    es.sifirla_cache()

@pytest.fixture(autouse=True)
def isolate_projects(tmp_path, monkeypatch):
    """Her testi kendi tmp PROJECTS_DIR'ında çalıştır; gerçek projects dizinine yazma."""
    fake_projects = str(tmp_path / "projects")
    os.makedirs(fake_projects, exist_ok=True)

    try:
        labmate_import = importlib.import_module("import")
        monkeypatch.setattr(labmate_import, "PROJECTS_DIR", fake_projects, raising=False)
    except Exception:
        pass

    for mod_name in ("core.window", "core.backend_web", "core.drive", "core.panels_proje", "app_module"):
        mod = sys.modules.get(mod_name)
        if mod is not None:
            monkeypatch.setattr(mod, "PROJECTS_DIR", fake_projects, raising=False)

    yield fake_projects

    for mod_name in ("core.window", "core.backend_web", "core.drive", "core.panels_proje", "app_module"):
        mod = sys.modules.get(mod_name)
        if mod is not None and hasattr(mod, "PROJECTS_DIR"):
            monkeypatch.setattr(mod, "PROJECTS_DIR", fake_projects, raising=False)


@pytest.fixture
def app_module(isolate_ayarlar, isolate_projects):
    from pathlib import Path
    app_path = Path(__file__).resolve().parent.parent / "app0.9.py"
    spec = importlib.util.spec_from_file_location("app_module", str(app_path))
    module = importlib.util.module_from_spec(spec)
    sys.modules["app_module"] = module
    spec.loader.exec_module(module)
    # Redirect this monolith's settings and projects paths to isolated temp paths
    module.AYAR_DOSYASI = isolate_ayarlar
    module.PROJECTS_DIR = isolate_projects
    return module

@pytest.fixture
def mock_main_window():
    main_window = MagicMock()
    main_window._active_pid = "proj_123"
    main_window.ayarlar = {
        "user_title": "Dr.",
        "user_name": "Test User",
        "user_orcid": "0000-0001",
        "user_institute": "Test Lab"
    }
    main_window.projeler = {
        "proj_123": {
            "id": "proj_123",
            "ad": "Test Project",
            "baslangic": "2026-01-01",
            "durum": "Aktif",
            "arastirmacilar": "Dr. Test User",
            "dosyalar": [],
            "todo_list": [],
            "islem_gecmisi": [],
            "envanter": [],
            "prosedur_listesi": [],
            "lab_defteri": [],
            "deneyler": [],
            "ornekler": []
        }
    }
    main_window.drive = None
    main_window.active_locks = {}
    main_window.get_user_name_plain = MagicMock(return_value="Test User")
    main_window.get_user_display_name = MagicMock(return_value="Dr. Test User")
    main_window.get_dynamic_arastirmacilar = MagicMock(return_value="Test User")
    main_window.audit_log_ekle = MagicMock()
    main_window._proje_guncelle_sync = MagicMock()
    return main_window
