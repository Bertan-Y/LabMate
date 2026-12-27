# -*- coding: utf-8 -*-
"""RAG otomatik eğitim (rag_otomatik_egitim) kilit testleri.

Sözleşme: anahtar varsayılan False; kullanıcı açıkça açmadan hiçbir
tetikleyici (proje açılışı, web open_project_detail, dosya değişikliği,
engine init, konuşma kaydı) eğitim/indeksleme başlatmaz.
"""
import importlib
from unittest.mock import MagicMock, patch

# ═══════════════════════════════════════════════════════════════════════════
# 1) Varsayılan: False
# ═══════════════════════════════════════════════════════════════════════════
def test_rag_otomatik_egitim_defaults_false_when_missing(isolate_ayarlar):
    """ayarlar.json anahtarı içermiyorsa ayarlari_yukle False döndürür."""
    imp = importlib.import_module("import")
    # isolate_ayarlar her test için "{}" yazar
    a = imp.ayarlari_yukle()
    assert a.get("rag_otomatik_egitim") is False
    assert a["rag_otomatik_egitim"] is False


def test_rag_otomatik_egitim_explicit_false_persists(isolate_ayarlar, tmp_path):
    """Açık false yazılır → okunurken False kalır (toggle kapalı kalıcı)."""
    imp = importlib.import_module("import")
    a = imp.ayarlari_yukle()
    a["rag_otomatik_egitim"] = False
    imp.ayarlari_kaydet(a)
    assert imp.ayarlari_yukle().get("rag_otomatik_egitim") is False


def test_settings_dialog_checkbox_defaults_off_and_persists():
    """Ayarlar diyaloğu toggle'ı: eksik anahtarda işaretsiz (off) açılır;
    get_data üzerinden ayarlari_kaydet'e False yazar."""
    from core.dialogs_settings import AyarlarDialog
    from unittest.mock import MagicMock

    dlg = AyarlarDialog({}, MagicMock())  # anahtar yok
    assert dlg.chk_rag_otomatik.isChecked() is False
    assert dlg.get_data()["rag_otomatik_egitim"] is False

    # kullanıcı açıkça açarsa → True yazılır (tek yol: açık seçim)
    dlg.chk_rag_otomatik.setChecked(True)
    assert dlg.get_data()["rag_otomatik_egitim"] is True

    # kayıtlı True ise toggle işaretli gelir (geri dönüş yok)
    dlg2 = AyarlarDialog({"rag_otomatik_egitim": True}, MagicMock())
    assert dlg2.chk_rag_otomatik.isChecked() is True


# ═══════════════════════════════════════════════════════════════════════════
# 2) Tetikleyici kapıları
# ═══════════════════════════════════════════════════════════════════════════
def _doc_project(tmp_path, name="doc.txt"):
    doc = tmp_path / name
    doc.write_text("içerik", encoding="utf-8")
    p = {
        "id": "p1", "ad": "P",
        "dosyalar": [{"id": "f1", "type": "file", "name": name, "path": str(doc)}],
    }
    return p, str(doc)


def test_bg_index_project_docs_blocked_when_setting_off(tmp_path):
    """_bg_index_project_docs: anahtar yoksa (varsayılan False) indekslemez."""
    from core.window import LabMateWindow
    p, fp = _doc_project(tmp_path)
    fake = MagicMock()
    fake.ayarlar = {}  # rag_otomatik_egitim eksik → False

    LabMateWindow._bg_index_project_docs(fake, p)

    fake._run_indexer.assert_not_called()


def test_bg_index_project_docs_blocked_when_setting_false(tmp_path):
    """Anahtar açıkça false ise de indekslemez."""
    from core.window import LabMateWindow
    p, fp = _doc_project(tmp_path)
    fake = MagicMock()
    fake.ayarlar = {"rag_otomatik_egitim": False}

    LabMateWindow._bg_index_project_docs(fake, p)

    fake._run_indexer.assert_not_called()


def test_bg_index_project_docs_runs_when_enabled(tmp_path):
    """Kullanıcı açıkça açarsa davranış değişir (düğme etkili)."""
    from core.window import LabMateWindow
    p, fp = _doc_project(tmp_path)
    fake = MagicMock()
    fake.ayarlar = {"rag_otomatik_egitim": True}

    LabMateWindow._bg_index_project_docs(fake, p)

    fake._run_indexer.assert_called_once()
    assert fake._run_indexer.call_args[0][1] == fp


def test_run_indexer_blocked_when_setting_off(tmp_path, monkeypatch):
    """_run_indexer savunma hattı: RAGIndexerThread hiç başlamaz."""
    from core import window as core_window
    p, fp = _doc_project(tmp_path)
    fake = MagicMock()
    fake.ayarlar = {}

    with patch.object(core_window, "RAGIndexerThread") as mock_thread:
        core_window.LabMateWindow._run_indexer(fake, p, fp)

    mock_thread.assert_not_called()


def test_open_project_detail_web_skips_index_when_off(mock_main_window):
    """Web open_project_detail: toggle kapalıyken _bg_index_project_docs çağrılmaz."""
    from core.backend_web import WebBackend
    # conftest mock_main_window.ayarlar anahtarı içermez → False
    backend = WebBackend(mock_main_window)
    mock_main_window._bg_index_project_docs = MagicMock()
    mock_main_window._bg_fetch_locks = MagicMock()
    mock_main_window._pull_proje_json_async = MagicMock()

    backend.open_project_detail("proj_123")

    mock_main_window._bg_index_project_docs.assert_not_called()


def test_open_project_detail_web_indexes_when_on(mock_main_window):
    """Toggle açıkken web proje açılışı indekslemeyi tetikler."""
    from core.backend_web import WebBackend
    mock_main_window.ayarlar["rag_otomatik_egitim"] = True
    backend = WebBackend(mock_main_window)
    mock_main_window._bg_index_project_docs = MagicMock()
    mock_main_window._bg_fetch_locks = MagicMock()
    mock_main_window._pull_proje_json_async = MagicMock()

    backend.open_project_detail("proj_123")

    mock_main_window._bg_index_project_docs.assert_called_once_with(
        mock_main_window.projeler["proj_123"]
    )
