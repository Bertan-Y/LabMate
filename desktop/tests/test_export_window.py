from pathlib import Path
from unittest.mock import MagicMock

from export_tools import AbstractGenerator
from core import envanter_store as es


def test_collect_project_data_prosedur_listesi_gercek_sema():
    proje = {
        "ad": "Deneme Projesi",
        "prosedur_listesi": [
            {"ad": "Karistir", "icerik": "Ornek icerik metni"},
            {"name": "EskiSema", "content": "Eski content metni"},
        ],
    }

    ctx = AbstractGenerator.collect_project_data(proje)

    assert "--- PROSEDÜRLER ---" in ctx
    assert "- Karistir: Ornek icerik metni" in ctx
    assert "- EskiSema: Eski content metni" in ctx


def test_collect_project_data_prosedur_yok_bolum_acmaz():
    ctx = AbstractGenerator.collect_project_data({"ad": "Proje"})

    assert "PROSEDÜRLER" not in ctx
    assert "LAB DEFTERİ" not in ctx
    assert "MATERYAL VE METOTLAR" not in ctx


def test_collect_project_data_son_uc_proseduru_alir():
    proje = {
        "ad": "P",
        "prosedur_listesi": [
            {"ad": f"P{i}", "icerik": "ic"} for i in range(5)
        ],
    }

    ctx = AbstractGenerator.collect_project_data(proje)

    assert "- P2: ic" in ctx
    assert "- P3: ic" in ctx
    assert "- P4: ic" in ctx
    assert "- P0: ic" not in ctx
    assert "- P1: ic" not in ctx


def test_collect_project_data_lab_defteri_son_bes_not():
    proje = {
        "ad": "P",
        "lab_defteri": [{"tarih": f"2026-09-0{i}", "icerik": f"not {i}"} for i in range(7)],
    }

    ctx = AbstractGenerator.collect_project_data(proje)

    assert "not 6" in ctx
    assert "not 2" in ctx
    assert "not 0" not in ctx


def test_on_projeler_yuklendi_migration_cagirir(app_module, mock_main_window):
    projeler = {
        "p1": {
            "id": "p1",
            "ad": "P1",
            "envanter": [{"ad": "Enzim", "miktar": 4, "birim": "adet"}],
        }
    }
    sahte = MagicMock()

    app_module.LabMateWindow._on_projeler_yuklendi(sahte, projeler)

    assert sahte.projeler is projeler
    assert "envanter" not in projeler["p1"]
    assert projeler["p1"]["envanter_migrated"] is True
    assert any(v["ad"] == "Enzim" for v in es.tumunu_oku().values())
    sahte._refresh_cards.assert_called_once()
    sahte.log_ekle.assert_called_once()


def test_env_pull_timer_60_saniye_ve_migration_kaynagi():
    kaynak = (Path(__file__).resolve().parents[1] / "core" / "window.py").read_text(
        encoding="utf-8"
    )

    assert "self._env_pull_timer.start(60_000)" in kaynak
    assert "migrate_projects_to_store(projeler)" in kaynak
