# -*- coding: utf-8 -*-
import inspect
from types import SimpleNamespace
from unittest.mock import MagicMock

from PyQt5.QtWidgets import QDialog

import core.panels_proje as panels_proje
from core.panels_proje import ProjeDetayPanel, _gorev_adlari


class _SahteTodoDlg:
    veri = {}

    def __init__(self, *args, **kwargs):
        pass

    def exec_(self):
        return QDialog.Accepted

    def data(self):
        return dict(_SahteTodoDlg.veri)


class _SahteKisiDlg:
    secim = []

    def __init__(self, *args, **kwargs):
        pass

    def exec_(self):
        return QDialog.Accepted

    def secilen(self):
        return list(_SahteKisiDlg.secim)


class _SahteImzaDlg:
    def __init__(self, *args, **kwargs):
        pass

    def exec_(self):
        return QDialog.Accepted


def _sahte_panel(mock_main_window):
    panel = SimpleNamespace()
    panel.app = mock_main_window
    panel.p = dict(mock_main_window.projeler["proj_123"])
    panel._todo_listele = MagicMock()
    return panel


def _gorev(gid="t1", tamam=False):
    return {
        "id": gid,
        "task": "Deney tekrarı",
        "due_date": "2099-01-01 17:00",
        "assigned_to": ["Cem"],
        "reminders": [],
        "notified": [],
        "completed": tamam,
        "completed_by": "",
    }


def test_gorev_adlari_unvan_ben_ve_sirali_dedupe():
    assert _gorev_adlari(
        ["Öğrenci Test User", "Dr. Veli Kaya", "test USER", "Cem"], "Test User"
    ) == ["Test User", "Veli Kaya", "Cem"]
    assert _gorev_adlari("Dr. Veli Kaya, Ben, veli kaya", "Test User") == [
        "Veli Kaya",
        "Test User",
    ]
    assert _gorev_adlari(["Ben", "Cemre"], "") == ["Ben", "Cemre"]
    assert _gorev_adlari(["Ben", "Bertan yurteri"], "Bertan yurteri") == [
        "Bertan yurteri"
    ]


def test_gorev_adlari_tip_okumalari():
    assert _gorev_adlari('["Dr. Veli Kaya", "Cem"]', "Test User") == [
        "Veli Kaya",
        "Cem",
    ]
    assert _gorev_adlari("[]", "Test User") == []
    assert _gorev_adlari("[bozuk]", "Test User") == []
    assert _gorev_adlari("Cem", "Test User") == ["Cem"]
    assert _gorev_adlari(("Dr. Veli Kaya", "Cem"), "Test User") == ["Veli Kaya", "Cem"]
    for girdi in (None, "", [], {}, {"ad": "Veli"}, 7, 2.5, True):
        assert _gorev_adlari(girdi, "Test User") == []


def test_todo_ekle_assigned_to_web_kontratinda_yazilir(mock_main_window, monkeypatch):
    monkeypatch.setattr(panels_proje, "TodoEkleDialog", _SahteTodoDlg)
    _SahteTodoDlg.veri = {
        "task": "Deney tekrarı",
        "due_date": "2026-01-01 17:00",
        "reminders": [],
        "assigned_to": "Dr. Veli Kaya, Ben, veli kaya",
    }

    panel = _sahte_panel(mock_main_window)
    ProjeDetayPanel._todo_ekle(panel)

    assert len(panel.p["todo_list"]) == 1
    g = panel.p["todo_list"][0]
    assert isinstance(g["assigned_to"], list)
    assert g["assigned_to"] == ["Veli Kaya", "Test User"]
    assert "Ben" not in g["assigned_to"]
    assert g["completed_by"] == ""
    panel._todo_listele.assert_called_once()


def test_todo_ekle_atamasiz_gorev_bos_liste_yazilir(mock_main_window, monkeypatch):
    monkeypatch.setattr(panels_proje, "TodoEkleDialog", _SahteTodoDlg)
    _SahteTodoDlg.veri = {
        "task": "Atamasız görev",
        "due_date": "",
        "reminders": [],
        "assigned_to": "",
    }

    panel = _sahte_panel(mock_main_window)
    ProjeDetayPanel._todo_ekle(panel)

    assert panel.p["todo_list"][0]["assigned_to"] == []


def test_todo_tick_completed_by_normalize_ve_belirtilmedi(
    mock_main_window, monkeypatch
):
    monkeypatch.setattr(panels_proje, "KisiSorDialog", _SahteKisiDlg)
    monkeypatch.setattr(panels_proje, "CFR21_SignatureDialog", _SahteImzaDlg)
    _SahteKisiDlg.secim = ["Dr. Veli Kaya", "Ben", "veli kaya"]

    panel = _sahte_panel(mock_main_window)
    panel.p["todo_list"] = [_gorev()]
    ProjeDetayPanel._todo_tick(panel, SimpleNamespace(data=lambda *a: "t1"), None)

    g = panel.p["todo_list"][0]
    assert g["completed"] is True
    assert isinstance(g["completed_by"], str)
    assert g["completed_by"] == "Veli Kaya, Test User"
    assert "Ben" not in g["completed_by"]
    mock_main_window.audit_logger.log_action.assert_called_once_with(
        "GOREV_TAMAMLANDI", "Veli Kaya, Test User", "Görev: Deney tekrarı"
    )


def test_todo_tick_secim_yoksa_belirtilmedi(mock_main_window, monkeypatch):
    monkeypatch.setattr(panels_proje, "KisiSorDialog", _SahteKisiDlg)
    monkeypatch.setattr(panels_proje, "CFR21_SignatureDialog", _SahteImzaDlg)
    _SahteKisiDlg.secim = []

    panel = _sahte_panel(mock_main_window)
    panel.p["todo_list"] = [_gorev()]
    ProjeDetayPanel._todo_tick(panel, SimpleNamespace(data=lambda *a: "t1"), None)

    assert panel.p["todo_list"][0]["completed_by"] == "Belirtilmedi"


def test_todo_tick_yalniz_ben_secimi_belirtilmedi_degil(mock_main_window, monkeypatch):
    monkeypatch.setattr(panels_proje, "KisiSorDialog", _SahteKisiDlg)
    monkeypatch.setattr(panels_proje, "CFR21_SignatureDialog", _SahteImzaDlg)
    _SahteKisiDlg.secim = ["Ben"]

    panel = _sahte_panel(mock_main_window)
    panel.p["todo_list"] = [_gorev()]
    ProjeDetayPanel._todo_tick(panel, SimpleNamespace(data=lambda *a: "t1"), None)

    assert panel.p["todo_list"][0]["completed_by"] == "Test User"


def test_todo_tick_geri_alinda_completed_by_bosalir(mock_main_window, monkeypatch):
    monkeypatch.setattr(panels_proje, "KisiSorDialog", _SahteKisiDlg)
    monkeypatch.setattr(panels_proje, "CFR21_SignatureDialog", _SahteImzaDlg)

    panel = _sahte_panel(mock_main_window)
    panel.p["todo_list"] = [_gorev(tamam=True)]
    panel.p["todo_list"][0]["completed_by"] = "Veli Kaya"
    ProjeDetayPanel._todo_tick(panel, SimpleNamespace(data=lambda *a: "t1"), None)

    g = panel.p["todo_list"][0]
    assert g["completed"] is False
    assert g["completed_by"] == ""
    mock_main_window.audit_logger.log_action.assert_not_called()


def test_todo_listele_liste_assigned_to_gosterir(mock_main_window):
    panel = SimpleNamespace()
    panel.app = mock_main_window
    panel.p = {
        "todo_list": [
            _gorev("t1"),
            dict(_gorev("t2"), assigned_to=["Dr. Veli Kaya", "Ben"]),
            dict(_gorev("t3", tamam=True), completed_by="Veli Kaya"),
            dict(_gorev("t4"), assigned_to="Dr. Veli Kaya, Cem"),
        ]
    }
    panel.ent_todo_ara = SimpleNamespace(text=lambda: "")
    panel._late = lambda d: ProjeDetayPanel._late(panel, d)
    tree = MagicMock()
    panel.tree_todo = tree

    ProjeDetayPanel._todo_listele(panel)

    sutun = [
        tree.addTopLevelItem.call_args_list[i][0][0].text(3)
        for i in range(len(tree.addTopLevelItem.call_args_list))
    ]
    assert sutun == ["Veli Kaya, Cem", "Veli Kaya", "Veli Kaya, Test User", "Cem"]


def test_todo_listele_bos_atanan_formol_gosterir(mock_main_window):
    panel = SimpleNamespace()
    panel.app = mock_main_window
    panel.p = {"todo_list": [dict(_gorev("t1"), assigned_to=[])]}
    panel.ent_todo_ara = SimpleNamespace(text=lambda: "")
    panel._late = lambda d: ProjeDetayPanel._late(panel, d)
    tree = MagicMock()
    panel.tree_todo = tree

    ProjeDetayPanel._todo_listele(panel)

    assert tree.addTopLevelItem.call_args[0][0].text(3) == "-"


def test_todo_yontemleri_gorev_adlari_kullanir():
    for ad in ("_todo_ekle", "_todo_tick", "_todo_listele"):
        kaynak = inspect.getsource(getattr(ProjeDetayPanel, ad))
        assert "_gorev_adlari(" in kaynak, ad
