# -*- coding: utf-8 -*-
"""Deney düzenekleri (duzenek_helper, save_deney_html merge koruması, UI bütünlüğü)."""
import copy
import json
from pathlib import Path

import pytest

from core.duzenek_helper import normalize_duzenekler
from core.html_loader import build_index_html

_ROOT = Path(__file__).resolve().parent.parent


# ═══════════════════════════════════════════════════════════════════════════
# normalize_duzenekler birim testleri
# ═══════════════════════════════════════════════════════════════════════════
@pytest.mark.parametrize("deney", [None, {}, {"id": "d1"}])
def test_bos_veya_none_deney_dort_bos_liste_doner(deney):
    sonuc = normalize_duzenekler(deney)
    assert sonuc == {
        "siseler": [],
        "tupler": [],
        "plateler": [],
        "petriler": [],
        "erlenler": [],
    }


def test_mevcut_duzenekler_korunur_ve_mutasyon_olmaz():
    deney = {
        "id": "d1",
        "duzenekler": {
            "siseler": [{"id": "s1", "ad": "PBS"}],
            "tupler": [{"id": "t1", "ad": "Tüp A"}],
            "plateler": [{"id": "p1", "ad": "96-well"}],
            "petriler": [{"id": "pt1", "ad": "Agar"}],
            "erlenler": [{"id": "e1", "code": "E1", "label": "LB Kültür"}],
        },
    }
    orijinal_deney = copy.deepcopy(deney)

    sonuc = normalize_duzenekler(deney)

    assert sonuc == {
        "siseler": [{"id": "s1", "ad": "PBS"}],
        "tupler": [{"id": "t1", "ad": "Tüp A"}],
        "plateler": [{"id": "p1", "ad": "96-well"}],
        "petriler": [{"id": "pt1", "ad": "Agar"}],
        "erlenler": [{"id": "e1", "code": "E1", "label": "LB Kültür"}],
    }

    # Dönen dict ve listeler üzerinde yapılan değişiklik orijinali etkilememeli
    sonuc["siseler"].append({"id": "s2", "ad": "Yeni"})
    sonuc["plateler"][0]["ad"] = "Değişti"
    sonuc["petriler"].clear()
    sonuc["erlenler"].clear()
    assert deney == orijinal_deney


def test_setup_ids_ve_setups_dizisi_cozumlemesi():
    deney = {"id": "d2", "setup_ids": ["f_setups"]}
    dosyalar = [
        {
            "id": "f_setups",
            "ad": "Ana Düzenek",
            "experiment_setup": {
                "setups": [
                    {
                        "id": "pl_1",
                        "ad": "ELISA Plate",
                        "setup_type": "PLATE_96",
                        "format": "96",
                        "wells": {"A1": {"sample": "S1"}},
                        "layers": [{"name": "L1"}],
                    },
                    {
                        "id": "tb_1",
                        "ad": "PCR Tüp",
                        "setup_type": "TUBE",
                    },
                    {
                        "id": "pt_1",
                        "ad": "LB Agar",
                        "setup_type": "PETRI",
                    },
                    {
                        "id": "bt_1",
                        "ad": "Tampon Şişe",
                        "setup_type": "BOTTLE",
                    },
                ]
            },
        },
        {
            "id": "f_alakasiz",
            "ad": "Eşleşmeyen Dosya",
            "experiment_setup": {
                "setups": [{"id": "bt_x", "ad": "Gelmeyecek", "setup_type": "BOTTLE"}]
            },
        },
    ]
    orijinal_dosyalar = copy.deepcopy(dosyalar)

    sonuc = normalize_duzenekler(deney, dosyalar)

    assert len(sonuc["plateler"]) == 1
    plate = sonuc["plateler"][0]
    assert plate["id"] == "pl_1"
    assert plate["ad"] == "ELISA Plate"
    assert plate["format"] == "96"
    assert plate["wells"] == {"A1": {"sample": "S1"}}
    assert plate["layers"] == [{"name": "L1"}]

    assert [x["id"] for x in sonuc["tupler"]] == ["tb_1"]
    assert [x["id"] for x in sonuc["petriler"]] == ["pt_1"]
    assert [x["id"] for x in sonuc["siseler"]] == ["bt_1"]
    assert dosyalar == orijinal_dosyalar


@pytest.mark.parametrize(
    "setup_type,beklenen_kategori",
    [
        ("MICROPLATE", "plateler"),
        ("TUBERACK", "tupler"),
        ("BOTTLE", "siseler"),
        ("FLASK", "siseler"),
        ("PETRI", "petriler"),
        ("ERLEN", "erlenler"),
        ("ERLENMEYER", "erlenler"),
        ("ERLEN_FLASK", "erlenler"),
    ],
)
def test_tekil_setup_type_cozumlemesi(setup_type, beklenen_kategori):
    deney = {"id": "d3", "setup_ids": ["f_tek"]}
    dosyalar = [
        {
            "id": "f_tek",
            "ad": f"Tekil {setup_type}",
            "experiment_setup": {
                "setup_type": setup_type,
            },
        }
    ]

    sonuc = normalize_duzenekler(deney, dosyalar)

    assert len(sonuc[beklenen_kategori]) == 1
    assert sonuc[beklenen_kategori][0]["id"] == "f_tek"
    assert sonuc[beklenen_kategori][0]["ad"] == f"Tekil {setup_type}"
    for k, liste in sonuc.items():
        if k != beklenen_kategori:
            assert liste == []


def test_deduplication_ayni_id_iki_kez_eklenmez():
    deney = {
        "id": "d4",
        "duzenekler": {
            "plateler": [{"id": "dup_1", "ad": "Masaüstü Plate"}],
            "tupler": [],
            "siseler": [],
            "petriler": [{"id": "pt_dup", "ad": "Masaüstü Petri"}],
        },
        "setup_ids": ["f_dup"],
    }
    dosyalar = [
        {
            "id": "f_dup",
            "ad": "Mobil Dosya",
            "experiment_setup": {
                "setups": [
                    {"id": "dup_1", "ad": "Mobil Plate", "setup_type": "PLATE_96"},
                    {"id": "new_1", "ad": "Yeni Plate", "setup_type": "PLATE_96"},
                    {"id": "pt_dup", "ad": "Mobil Petri", "setup_type": "PETRI"},
                ]
            },
        }
    ]

    sonuc = normalize_duzenekler(deney, dosyalar)

    assert [p["id"] for p in sonuc["plateler"]] == ["dup_1", "new_1"]
    assert sonuc["plateler"][0]["ad"] == "Masaüstü Plate"
    assert [p["id"] for p in sonuc["petriler"]] == ["pt_dup"]
    assert sonuc["petriler"][0]["ad"] == "Masaüstü Petri"


# ═══════════════════════════════════════════════════════════════════════════
# save_deney_html anahtar bazlı duzenekler merge koruması
# ═══════════════════════════════════════════════════════════════════════════
def test_save_deney_html_duzenekler_merge_petrileri_korur(app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    p = mock_main_window.projeler["proj_123"]
    p["deneyler"] = [
        {
            "id": "den_duz",
            "ad": "Kültür Deneyi",
            "durum": "RUNNING",
            "duzenekler": {
                "siseler": [{"id": "s1", "ad": "Eski Şişe"}],
                "tupler": [],
                "plateler": [],
                "petriler": [{"id": "pt1", "ad": "Mevcut Petri"}],
            },
        }
    ]

    # Gelen payload içinde "petriler" anahtarı yok
    backend.save_deney_html(
        json.dumps(
            {
                "id": "den_duz",
                "ad": "Kültür Deneyi",
                "duzenekler": {
                    "siseler": [{"id": "s2", "ad": "Güncel Şişe"}],
                },
            },
            ensure_ascii=False,
        )
    )

    kayit = p["deneyler"][0]
    assert kayit["duzenekler"]["siseler"] == [{"id": "s2", "ad": "Güncel Şişe"}]
    assert kayit["duzenekler"]["petriler"] == [{"id": "pt1", "ad": "Mevcut Petri"}]
    assert kayit["duzenekler"]["tupler"] == []
    assert kayit["duzenekler"]["plateler"] == []


# ═══════════════════════════════════════════════════════════════════════════
# Desktop Web UI bütünlük kontrolü
# ═══════════════════════════════════════════════════════════════════════════
def test_desktop_web_ui_petri_butunluk():
    detail_html = (_ROOT / "ui" / "views" / "detail-deney.html").read_text(encoding="utf-8")
    deneyler_js = (_ROOT / "ui" / "js" / "deneyler.js").read_text(encoding="utf-8")

    assert "petriler" in detail_html
    assert "duz-btn-petriler" in detail_html
    assert "duz-tab-petriler" in detail_html

    for sembol in (
        "petriler",
        "deneyPetriKarti",
        "saveDuzenekFromDetail",
        "deleteDuzenekFromDetail",
    ):
        assert sembol in deneyler_js, f"ui/js/deneyler.js içinde eksik: {sembol}"

    disk_html = (_ROOT / "index.html").read_text(encoding="utf-8")
    assert build_index_html() == disk_html
