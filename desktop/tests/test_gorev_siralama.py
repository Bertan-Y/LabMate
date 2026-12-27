# -*- coding: utf-8 -*-
"""Görevlerin (`todo_list`) kronolojik yeniden eskiye sıralanması testleri.

Kapsananlar:
  - `core.planner_share.gorevleri_sirala`:
    * `plan_date` ve `due_date` alanları (YYYY-MM-DD, YYYY-MM-DD HH:MM, DD.MM.YYYY HH:MM)
    * `plan_date` varsa `due_date` yerine `plan_date` önceliği
    * Tarihsiz görevlerin (`None` / `""`) tarihli görevlerin altında kalması
    * Aynı tarihli veya tarihsiz görevlerde `updated_at`/`created_at` ve indeks tie-break
    * Orijinal listenin mutate edilmemesi
  - `ProjeDetayPanel._todo_listele` entegrasyonu
  - `DeneyDetayPanel._plan_gorevler` entegrasyonu
"""
from types import SimpleNamespace
from unittest.mock import MagicMock

from core.panels_deney import DeneyDetayPanel
from core.panels_proje import ProjeDetayPanel
from core.planner_share import gorevleri_sirala


def test_gorevleri_sirala_farkli_tarih_formatlari_yeniden_eskiye():
    gorevler = [
        {"id": "eski_ymd", "task": "Eski YMD", "due_date": "2026-01-10"},
        {"id": "orta_dmy_hm", "task": "Orta DMY HM", "due_date": "15.05.2026 09:30"},
        {"id": "yeni_ymd_hm", "task": "Yeni YMD HM", "plan_date": "2026-11-20 14:00"},
        {"id": "cok_eski", "task": "Çok Eski", "plan_date": "2025-12-01"},
    ]

    sirali = gorevleri_sirala(gorevler)

    assert [g["id"] for g in sirali] == [
        "yeni_ymd_hm",
        "orta_dmy_hm",
        "eski_ymd",
        "cok_eski",
    ]


def test_gorevleri_sirala_plan_date_due_date_onceligi():
    gorevler = [
        {
            "id": "a",
            "task": "Due yeni ama plan eski",
            "plan_date": "2026-02-01",
            "due_date": "2026-12-31",
        },
        {
            "id": "b",
            "task": "Plan yeni ama due eski",
            "plan_date": "2026-10-01",
            "due_date": "2026-01-01",
        },
        {
            "id": "c",
            "task": "Yalnız due",
            "due_date": "2026-06-15",
        },
    ]

    sirali = gorevleri_sirala(gorevler)

    assert [g["id"] for g in sirali] == ["b", "c", "a"]


def test_gorevleri_sirala_tarihsiz_gorevler_sonda():
    gorevler = [
        {"id": "tarihsiz_none", "task": "Tarihsiz None", "due_date": None, "plan_date": None},
        {"id": "tarihli_eski", "task": "Tarihli Eski", "due_date": "2024-01-01"},
        {"id": "tarihsiz_bos", "task": "Tarihsiz Boş", "due_date": "", "plan_date": ""},
        {"id": "tarihli_yeni", "task": "Tarihli Yeni", "plan_date": "2026-03-10"},
    ]

    sirali = gorevleri_sirala(gorevler)

    assert [g["id"] for g in sirali[:2]] == ["tarihli_yeni", "tarihli_eski"]
    assert set(g["id"] for g in sirali[2:]) == {"tarihsiz_none", "tarihsiz_bos"}
    # Tarihsizlerde son eklenen (indeksi büyük) üstte
    assert [g["id"] for g in sirali[2:]] == ["tarihsiz_bos", "tarihsiz_none"]


def test_gorevleri_sirala_ayni_tarihte_zaman_damgasi_ve_indeks():
    tarihli_ayni = [
        {"id": "t1", "task": "İlk", "due_date": "2026-08-01"},
        {"id": "t2", "task": "Son eklenen", "due_date": "2026-08-01"},
        {"id": "t3", "task": "Created büyük", "due_date": "2026-08-01", "created_at": 100.0},
        {"id": "t4", "task": "Updated en büyük", "due_date": "2026-08-01", "created_at": 50.0, "updated_at": 200.0},
    ]

    sirali_tarihli = gorevleri_sirala(tarihli_ayni)
    assert [g["id"] for g in sirali_tarihli] == ["t4", "t3", "t2", "t1"]

    tarihsiz_ayni = [
        {"id": "n1", "task": "Tarihsiz 1"},
        {"id": "n2", "task": "Tarihsiz 2"},
        {"id": "n3", "task": "Tarihsiz updated", "updated_at": 500},
    ]

    sirali_tarihsiz = gorevleri_sirala(tarihsiz_ayni)
    assert [g["id"] for g in sirali_tarihsiz] == ["n3", "n2", "n1"]


def test_gorevleri_sirala_orijinal_listeyi_mutate_etmez():
    orijinal = [
        {"id": "1", "due_date": "2025-01-01"},
        {"id": "2", "due_date": "2026-01-01"},
        {"id": "3", "due_date": ""},
    ]
    kopya = list(orijinal)

    sonuc = gorevleri_sirala(orijinal)

    assert orijinal == kopya
    assert [g["id"] for g in orijinal] == ["1", "2", "3"]
    assert [g["id"] for g in sonuc] == ["2", "1", "3"]


def test_proje_detay_panel_todo_listele_kronolojik_yeniden_eskiye(mock_main_window):
    panel = SimpleNamespace()
    panel.app = mock_main_window
    panel.p = {
        "todo_list": [
            {"id": "g1", "task": "Eski görev", "due_date": "2025-02-01", "assigned_to": ["Cem"]},
            {"id": "g2", "task": "Tarihsiz görev", "due_date": "", "assigned_to": ["Cem"]},
            {"id": "g3", "task": "Yeni görev", "plan_date": "2026-11-15", "due_date": "2025-01-01", "assigned_to": ["Cem"]},
            {"id": "g4", "task": "Aynı yeni 2", "plan_date": "2026-11-15", "assigned_to": ["Cem"]},
        ]
    }
    panel.ent_todo_ara = SimpleNamespace(text=lambda: "")
    panel._late = lambda d: ProjeDetayPanel._late(panel, d)
    tree = MagicMock()
    panel.tree_todo = tree

    ProjeDetayPanel._todo_listele(panel)

    eklenen_gorevler = [
        c[0][0].text(1) for c in tree.addTopLevelItem.call_args_list
    ]
    assert eklenen_gorevler == [
        "Aynı yeni 2",
        "Yeni görev",
        "Eski görev",
        "Tarihsiz görev",
    ]


def test_deney_detay_panel_plan_gorevler_kronolojik_yeniden_eskiye():
    panel = SimpleNamespace()
    panel.deney = {"id": "exp-1", "ad": "PCR Deneyi"}
    panel.proje = {
        "todo_list": [
            {"id": "d1", "experiment_id": "exp-1", "task": "Eski", "due_date": "2025-03-01"},
            {"id": "d_baska", "experiment_id": "exp-2", "task": "Başka deney", "due_date": "2099-01-01"},
            {"id": "d2", "experiment_id": "exp-1", "task": "Tarihsiz", "due_date": ""},
            {"id": "d3", "experiment_id": "exp-1", "task": "Yeni", "plan_date": "2026-09-20"},
            {"id": "d4", "experiment_id": "exp-1", "task": "Yeni son eklenen", "plan_date": "2026-09-20"},
        ]
    }

    sonuc = DeneyDetayPanel._plan_gorevler(panel)

    assert [g["id"] for g in sonuc] == ["d4", "d3", "d1", "d2"]
