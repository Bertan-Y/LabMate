# -*- coding: utf-8 -*-
"""Windows (PyInstaller frozen) uyumluluk testleri.

Kapsam:
- import.py: ``FROZEN`` / ``APP_PATH`` sabitleri (kaynak mod)
- ``_lazy_ensure``: frozen guard — ``python -m pip`` thread'i ATLANIR
- ``update_manager.restart_app``: frozen (argümansız exe) / kaynak (app0.9.py)
  komut ayrımı
"""
import importlib
import os
import subprocess
import sys
from types import SimpleNamespace
from unittest.mock import MagicMock

import pytest

_import_mod = importlib.import_module("import")


# ═══════════════════════════════════════════════════════════════════════════
#  1. import.py sabitleri (kaynak mod)
# ═══════════════════════════════════════════════════════════════════════════
def test_frozen_kaynak_modda_false():
    """Kaynak modda ``FROZEN`` bool ve ``False`` olmalı."""
    assert isinstance(_import_mod.FROZEN, bool)
    assert _import_mod.FROZEN is False


def test_app_path_kaynak_modda_dosya_dizini():
    """Kaynak modda ``APP_PATH``, import.py'nin bulunduğu dizin olmalı."""
    beklenen = os.path.dirname(os.path.abspath(_import_mod.__file__))
    assert _import_mod.APP_PATH == beklenen
    assert os.path.isfile(os.path.join(_import_mod.APP_PATH, "import.py"))


# ═══════════════════════════════════════════════════════════════════════════
#  2. _lazy_ensure frozen guard
# ═══════════════════════════════════════════════════════════════════════════
def test_lazy_ensure_frozen_pip_kurulumu_atlanir(monkeypatch, capsys):
    """Frozen modda eksik paket için pip thread'i START EDİLMEZ, False döner."""
    monkeypatch.setattr(_import_mod, "FROZEN", True)
    mock_thread = MagicMock()
    monkeypatch.setattr(_import_mod.threading, "Thread", mock_thread)

    paket_adi = "labmate-yok-paket"
    imp_adi = "labmate_yok_paket"
    _import_mod._installed_cache.discard(imp_adi)

    try:
        sonuc = _import_mod._lazy_ensure(paket_adi, imp_adi)
        assert sonuc is False
        mock_thread.assert_not_called()
        cikti = capsys.readouterr().out
        assert "frozen" in cikti
        assert paket_adi in cikti
    finally:
        # monkeypatch fixture'ı geri alır; ek garanti olarak bayrağı sıfırla
        _import_mod.FROZEN = bool(getattr(sys, "frozen", False))


def test_lazy_ensure_kaynak_modda_davranis_korunur(monkeypatch):
    """Kaynak modda frozen guard devre dışı: pip thread'i tetiklenir."""
    monkeypatch.setattr(_import_mod, "FROZEN", False)
    mock_find_spec = MagicMock(return_value=None)
    mock_thread = MagicMock()
    monkeypatch.setattr("importlib.util.find_spec", mock_find_spec)
    monkeypatch.setattr(_import_mod.threading, "Thread", mock_thread)

    _import_mod._installed_cache.discard("labmate_yok_paket2")
    sonuc = _import_mod._lazy_ensure("labmate-yok-paket2", "labmate_yok_paket2")

    assert sonuc is False
    mock_find_spec.assert_called_once()
    mock_thread.assert_called_once()


# ═══════════════════════════════════════════════════════════════════════════
#  3. update_manager.restart_app — frozen / kaynak komut ayrımı
# ═══════════════════════════════════════════════════════════════════════════
def _restarti_calistir(monkeypatch, frozen: bool):
    """restart_app'i sahte Popen/exit ile çağırır; (komut, exit kodları) döner."""
    import update_manager as um

    popen_cagrilari = []

    def _sahte_popen(cmd, **kwargs):
        popen_cagrilari.append((list(cmd), kwargs))
        return MagicMock()

    monkeypatch.setattr(
        um, "subprocess",
        SimpleNamespace(Popen=_sahte_popen, DEVNULL=subprocess.DEVNULL),
    )

    if frozen:
        monkeypatch.setattr(sys, "frozen", True, raising=False)
    else:
        monkeypatch.delattr(sys, "frozen", raising=False)

    exit_kodlari = []

    def _sahte_exit(kod=0):
        exit_kodlari.append(kod)
        raise SystemExit(kod)

    monkeypatch.setattr(sys, "exit", _sahte_exit)

    # Test ortamında gerçek QApplication.quit() çağrılmasın
    from PyQt5.QtWidgets import QApplication
    monkeypatch.setattr(QApplication, "instance", staticmethod(lambda: None))

    with pytest.raises(SystemExit) as exc:
        um.restart_app()
    assert exc.value.code == 0

    return popen_cagrilari, exit_kodlari


def test_restart_app_frozen_argumansiz_exe(monkeypatch):
    """Frozen'da komut tek elemanlı olmalı: [sys.executable]."""
    cagrilari, exit_kodlari = _restarti_calistir(monkeypatch, frozen=True)

    assert len(cagrilari) == 1
    komut, kwargs = cagrilari[0]
    assert komut == [sys.executable]
    assert exit_kodlari == [0]
    assert kwargs.get("stdout") is subprocess.DEVNULL
    assert kwargs.get("stderr") is subprocess.DEVNULL
    if sys.platform != "win32":
        assert kwargs.get("start_new_session") is True
    else:
        assert "start_new_session" not in kwargs


def test_restart_app_kaynak_mod_app09_scripti(monkeypatch):
    """Kaynak modda ikinci argüman app0.9.py yolunu içermeli."""
    import update_manager as um

    cagrilari, exit_kodlari = _restarti_calistir(monkeypatch, frozen=False)

    assert len(cagrilari) == 1
    komut, kwargs = cagrilari[0]
    assert len(komut) == 2
    assert komut[0] == sys.executable
    assert os.path.basename(komut[1]) == "app0.9.py"
    # update_manager.py DEĞİL, uygulama bootstrap'i başlatılmış olmalı
    assert os.path.basename(komut[1]) != os.path.basename(um.__file__)
    assert os.path.isfile(komut[1])
    assert exit_kodlari == [0]
