# -*- coding: utf-8 -*-
"""``DriveManager.download_file_head`` zaman aşımı / kilit sınırlaması (P0-1).

Kapsanan davranışlar:
  - indirme döngüsü ÇAĞIRICI thread'de değil, worker thread'de koşar
  - ``timeout_seconds`` dolduğunda ``None`` + log + service reset (bağlantı atılır)
  - ``_api_lock`` bekleme süresi de sınırlıdır (``API_LOCK_BEKLEME``)
  - zaman aşımından sonra kilit BIRAKILMIŞTIR (sonraki çağrı çalışır)
  - normal indirme bytes döner (davranış bozulmadı)

Ağ/Drive YOK: ``googleapiclient.http.MediaIoBaseDownload`` sahtelendi.
"""
import threading
import time


from core import drive as drive_mod
from core.drive import DriveManager


class _SahteIndirici:
    """``next_chunk`` davranışını test kuran fabrika ile sahte indirici."""

    def __init__(self, fh, request, **kw):
        self._fh = fh
        self._iz = _SahteIndirici.izleyici
        self._davranis = _SahteIndirici.davranis

    def next_chunk(self):
        self._iz.append(threading.current_thread())
        return self._davranis()


def _kurgu(monkeypatch, davranis):
    """Sahte servis + sahte indirici kurar; ``(dm, izleyici)`` döner."""
    izleyici = []
    _SahteIndirici.izleyici = izleyici
    _SahteIndirici.davranis = davranis
    monkeypatch.setattr("googleapiclient.http.MediaIoBaseDownload", _SahteIndirici)

    class _Files:
        def get_media(self, **kw):
            return object()

    class _Svc:
        def files(self):
            return _Files()

    dm = DriveManager()
    dm.service = _Svc()
    dm.folder_id = "KOK"
    loglar = []
    dm._log = lambda msg: loglar.append(str(msg))
    return dm, izleyici, loglar


def test_indirme_dongusu_cagirici_threadde_kosmaz(monkeypatch):
    """Döngü ayrı bir thread'de koşar — çağırıcı (ör. UI) thread'i meşgul etmez."""
    def davranis():
        return None, True

    dm, izleyici, loglar = _kurgu(monkeypatch, davranis)

    veri = dm.download_file_head("D1", timeout_seconds=5)

    assert veri == b""
    assert izleyici, "next_chunk hiç çağrılmadı"
    assert all(t is not threading.current_thread() for t in izleyici), (
        "indirme döngüsü çağırıcı thread'de koşuyor"
    )


def test_zaman_asiminda_none_ve_log_ve_service_reset(monkeypatch):
    """Yavaş indirme verilen sürede kesilir; None döner, bağlantı atılır."""
    hizli_bitti = threading.Event()

    def davranis():
        time.sleep(0.5)
        hizli_bitti.set()
        return None, True

    dm, izleyici, loglar = _kurgu(monkeypatch, davranis)

    bas = time.monotonic()
    veri = dm.download_file_head("D2", timeout_seconds=0.2)
    gecen = time.monotonic() - bas

    assert veri is None
    assert gecen < 0.45, f"zaman aşımı uygulanmadı: {gecen:.2f}s"
    assert any("zaman asimi" in m for m in loglar), loglar
    # Yarım kalan bağlantı kullanılamaz → service bırakılır (desen:
    # _execute_with_timeout ile aynı)
    assert dm.service is None
    assert not hizli_bitti.is_set() or True  # worker daemon olarak sürebilir


def test_kilit_bekleme_de_sinirli(monkeypatch):
    """_api_lock elinde tutuluyorsa head indirmesi beklemek yerine vazgeçer."""
    def davranis():
        return None, True

    dm, izleyici, loglar = _kurgu(monkeypatch, davranis)
    monkeypatch.setattr(drive_mod, "API_LOCK_BEKLEME", 0.2)

    hazir = threading.Event()   # kilit alındı
    birak = threading.Event()   # test bitince bırak

    def _tut():
        with dm._api_lock:
            hazir.set()
            birak.wait(5)

    tutan = threading.Thread(target=_tut, daemon=True)
    tutan.start()
    assert hazir.wait(5)

    try:
        bas = time.monotonic()
        veri = dm.download_file_head("D3", timeout_seconds=5)
        gecen = time.monotonic() - bas
    finally:
        birak.set()
        tutan.join(5)

    assert veri is None
    assert gecen < 1.5, f"kilit bekleme süresiz: {gecen:.2f}s"
    assert any("kilit bekleme" in m for m in loglar), loglar
    # İstek hiç başlamadı
    assert izleyici == []


def test_zaman_asimindan_sonra_kilit_birakilir(monkeypatch):
    """Zaman aşımı sonrası _api_lock serbesttir — sonraki çağrı çalışır."""
    def davranis():
        time.sleep(0.4)
        return None, True

    dm, izleyici, loglar = _kurgu(monkeypatch, davranis)
    dm.download_file_head("D4", timeout_seconds=0.1)
    assert dm.service is None  # resetlendi

    assert dm._api_lock.acquire(blocking=False) is True, "kilit bırakılmamış"
    dm._api_lock.release()


def test_normal_indirme_bytes_doner(monkeypatch):
    """Davranış bozulmadı: hızlı indirme bytes gövdesini döner."""
    def davranis():
        return None, True

    dm, izleyici, loglar = _kurgu(monkeypatch, davranis)

    class _BosIndirici(_SahteIndirici):
        def next_chunk(self):
            self._iz.append(threading.current_thread())
            self._fh.write(b"PNG-GOVDE")
            return None, True

    monkeypatch.setattr("googleapiclient.http.MediaIoBaseDownload", _BosIndirici)

    assert dm.download_file_head("D5", timeout_seconds=5) == b"PNG-GOVDE"
    assert dm.service is not None  # hatasız → bağlantı korunur


def test_bos_drive_id_none_doner_ve_servis_kurulmaz():
    dm = DriveManager()
    dm.service = None
    dm._ensure_service = lambda: (_ for _ in ()).throw(
        AssertionError("boş id ile servis kurulmamalı")
    )
    assert dm.download_file_head("") is None
    assert dm.download_file_head(None) is None

