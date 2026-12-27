# -*- coding: utf-8 -*-
"""P1-7 — katılım worker'ı ``QWidget.parent()``'ı UI thread'inde alır.

``QWidget.parent()`` başka bir thread'den çağrılamaz (Qt nesne güvenliği).
Eski kod ``parent_window = self.parent()`` satırını ``def worker():`` içine,
yani daemon thread'e koymuştu. Ayrıca değişken yalnızca ``if files:`` dalında
atanıyordu → zarf bulunamadığında ``hasattr(parent_window, ...)`` NameError
fırlatıp katılım SESSİZCE başarısız oluyordu.

Davranış testi: ``parent()`` çağrısının thread kimliğini ve worker'ın thread
kimliğini gözlemler — kaynak-metin okumaz.
"""
import base64
import threading
import time
from unittest.mock import MagicMock, patch

from PyQt5.QtWidgets import QWidget

from core.dialogs_settings import AyarlarDialog


def _bekle(kosul, sure=5.0):
    son = time.monotonic() + sure
    while time.monotonic() < son:
        if kosul():
            return True
        time.sleep(0.01)
    return False


class _KayitliAyarlar(AyarlarDialog):
    """``parent()`` çağrısının hangi thread'te yapıldığını kaydeder."""

    def __init__(self, *args, olaylar=None, **kwargs):
        super().__init__(*args, **kwargs)
        self._olaylar = olaylar

    def parent(self):
        kayit = getattr(self, "_olaylar", None)
        if kayit is not None:
            kayit.append(("parent", threading.current_thread()))
        return super().parent()


def _katilim_kur():
    olaylar = []
    ana = QWidget()
    drive = MagicMock()
    drive.service = MagicMock()

    def _is(*args, **kwargs):
        olaylar.append(("is", threading.current_thread()))
        return None   # dosya yok → worker hizli biter

    drive.get_shared_project_json.side_effect = _is

    dlg = _KayitliAyarlar({}, drive, parent=ana, olaylar=olaylar)
    dlg.ent_join_code.setText(base64.b64encode(b"FID1::OTP1").decode())
    return dlg, ana, drive, olaylar


def test_katilim_parent_window_ui_threadinde_alinir():
    dlg, ana, drive, olaylar = _katilim_kur()
    assert dlg.parent() is ana   # dogrulama + yapim sirasinda cagrilanlari temizle
    olaylar.clear()

    with patch("core.dialogs_settings.sistem_bildirimi"):
        dlg.btn_join.click()

    assert _bekle(lambda: any(t == "is" for t, _ in olaylar)), "worker calismadi"

    parent_olaylari = [th for t, th in olaylar if t == "parent"]
    assert parent_olaylari, "parent pencere join akisinda alinmadi"
    assert all(th is threading.main_thread() for th in parent_olaylari), (
        "QWidget.parent() worker thread'inden cagirildi"
    )

    is_olaylari = [th for t, th in olaylar if t == "is"]
    assert is_olaylari and all(
        th is not threading.main_thread() for th in is_olaylari
    ), "worker gercekten ayri thread'de calismali"

    # erken return (dosya bulunamadi) NameError ile patlamadi
    assert not any(t == "parent" and th is not threading.main_thread()
                   for t, th in olaylar)


def test_katilim_worker_zarf_yokken_sessizce_biter():
    """``parent`` penceresi worker boyunca erişilebilir kalır (NameError yok)."""
    dlg, ana, drive, olaylar = _katilim_kur()
    olaylar.clear()

    with patch("core.dialogs_settings.sistem_bildirimi"), \
         patch("builtins.print") as mock_print:
        dlg.btn_join.click()
        assert _bekle(lambda: any(t == "is" for t, _ in olaylar))

        # Koşullu bekleme: zarf yokken worker _log → print("[Katılım] ...")
        # basar (parent_window = QWidget'te log_ekle yok → konsola düşer).
        # Bu satır worker bitişini senkronize eder; kör sleep yok.
        assert _bekle(lambda: any(
            isinstance(a, str) and "[Katılım]" in a
            for c in mock_print.call_args_list for a in c.args
        )), "worker 'Erişim koduna ait dosya bulunamadı...' log satırını basmadı"

    # worker gövdesinde exception olursa thread hata bastırır
    hatalar = [a for c in mock_print.call_args_list for a in c.args
               if isinstance(a, str) and ("NameError" in a or "Traceback" in a)]
    assert not hatalar, hatalar
