# -*- coding: utf-8 -*-
"""Lab envanter Drive senkronizasyonu — sağlamlık testleri (ağ YOK, sleep YOK).

Kapsanan davranışlar:
  1) Thread-güvenli tetikleme: QMetaObject.invokeMethod(..., Qt.QueuedConnection)
     Python threading.Thread'inden çağrıldığında slot ANA THREAD'de koşar
     (QCoreApplication + processEvents) — esitle_envanter / _dashboard_gonder /
     _drive_ui_guncelle slotları.
  2) Guard + bekleyen tetik: çalışan iş varken ikinci tetik `bekleyen_*`
     bayrağını set eder (senkron/arka_plan ezilmez); bitişte `_env_bekleyenleri_tetikle`
     bayrakları BİR KEZ okuyup sıfırlar ve invokeMethod ile yeniden tetikler
     (sonsuz döngü yok). Zaman aşımı bayrakları (senkron 90 sn, arka_plan 120 sn)
     yalnız LOG lanır — SİLİNMEZ (temizlik run finally'sinde); `_env_offline_isaretle`
     de `senkron`'u sıfırlamaz (bayrak yarışı yok) ve `son_esitleme` korunur.
  3) Pull hata izolasyonu: tek hedefin indirme hatası tüm pull'u düşürmez
     (lab atlanır, projeler toplanır; fonksiyon exception fırlatmaz) VE başarısız
     hedef `basarisiz_hedefler` kümesinde döner → push o hedefe YAZMAZ
     (kısmi pull → uzak kayıt silinmesin).
  4) Merge damga koruması: `es.ekle` uzak `guncelleme`/`silindi` alanını korur;
     `es.guncelle(..., guncelleme_zamani=...)` uzak damgayı korur (default → şimdi);
     `_env_remote_birlestir_kayit` yerelde olmayan tombstone'u diriltmez, yerelde
     varken uzak tombstone'u `alanlar`/`guncelle`'den bağımsız uygular.
  5) Kopya dosya/klasör koruması: listeleme `None` (timeout) → RuntimeError
     ("yok" sanılmaz, dosya/klasör OLUŞTURULMAZ); `files == []` gerçek yokluk →
     oluşturma devam eder; sorgularda `orderBy="createdTime desc"` mevcuttur.

Kalıp referansları: tests/conftest.py (qapp, mock_main_window, isolate_envanter),
tests/test_env_paylasim.py (drive mock'ları), tests/test_drive_push_pull_tetik.py
(sahte thread / Qt dialog kalıpları).
"""
import json
import os
import threading as gercek_threading
import time
import types
from unittest.mock import MagicMock

import pytest
from PyQt5.QtCore import Q_ARG, QMetaObject, Qt, QObject, pyqtSlot
from PyQt5.QtWidgets import QApplication

from core import backend_web
from core import envanter_store as es
from core.backend_web import WebBackend


# ═══════════════════════════════════════════════════════════════════════════
# Yardımcılar
# ═══════════════════════════════════════════════════════════════════════════
def _cw():
    """core.window'ı test anında (QApp sonrası) import eder."""
    import core.window as cw
    return cw


def _backend(mock_main_window):
    """Güncelleme payload'u sessiz (mock) WebBackend kurar."""
    backend = WebBackend(mock_main_window)
    backend._send_dashboard_data = MagicMock()
    return backend


def _ana_threadi_bosalt(adet=3):
    """Kuyrukta bekleyen invokeMethod teslimlerini ana thread'de işler."""
    app = QApplication.instance()
    for _ in range(adet):
        app.processEvents()


def _qmeta_kayitli():
    """QMetaObject.invokeMethod çağrılarını yakalayan sahte (Qt kuyruğu yok)."""
    cagrilar = []

    class _SahteQMetaObject:
        @staticmethod
        def invokeMethod(obj, slot, *args, **kwargs):
            cagrilar.append({"obj": obj, "slot": slot, "args": args})

    return _SahteQMetaObject, cagrilar


def _slotlar(cagrilar):
    return [c["slot"] for c in cagrilar]


def _sahte_threading(calistir=False):
    """core.backend_web.threading → Thread yalnız kaydedilir (senkron/async seçim).

    calistir=True  → hedef senkron çalışır (deterministik, gerçek thread yok)
    calistir=False → yalnızca kaydedilir, hedef asla çalışmaz
    """
    kayit = []

    class _SahteThread:
        def __init__(self, target=None, args=(), kwargs=None, daemon=None, **_):
            self._hedef = target
            self._arg = args or ()
            self._kwarg = kwargs or {}

        def start(self):
            kayit.append(self)
            if calistir and self._hedef:
                self._hedef(*self._arg, **self._kwarg)

        def join(self, timeout=None):
            return None

        def is_alive(self):
            return False

    ns = types.SimpleNamespace()
    for ad in dir(gercek_threading):
        if ad.startswith("__"):
            continue
        try:
            setattr(ns, ad, getattr(gercek_threading, ad))
        except Exception:
            pass
    ns.Thread = _SahteThread
    return ns, kayit


def _loglar(mock_main_window):
    return [c.args[0] for c in mock_main_window.log_ekle.call_args_list]


class _PidFirlatanPencere:
    """`_active_pid` okumada istisna fırlatan sahte pencere (diğer erişimler proxy)."""

    def __init__(self, pencere):
        self.__dict__["_pencere"] = pencere

    @property
    def _active_pid(self):
        raise RuntimeError("aktif proje okunamadi")

    def __getattr__(self, ad):
        return getattr(object.__getattribute__(self, "_pencere"), ad)


def _uzak_kayit(eid, ad, guncelleme="2026-01-01T00:00:00", **ek):
    kayit = {
        "eid": eid, "ad": ad, "miktar": 1.0, "birim": "adet",
        "kapsam": es.KAPSAM_LAB, "guncelleme": guncelleme,
    }
    kayit.update(ek)
    return kayit


# ═══════════════════════════════════════════════════════════════════════════
# 1) Thread-güvenli tetikleme (invokeMethod → ana thread)
# ═══════════════════════════════════════════════════════════════════════════
def test_invoke_method_queued_connection_ana_threade_tasinir(qapp):
    """Worker thread'den invokeMethod(..., QueuedConnection) slot'u ANA thread'e bırakır.

    Kilitlenen: kuyruk, çağrı thread'inde DEĞİL (processEvents öncesi slot koşmaz);
    processEvents sonrası slot tam ana thread kimliğiyle çalışır.
    """
    ana_thread = gercek_threading.get_ident()
    calisti = gercek_threading.Event()
    gorulen = []

    class Deneme(QObject):
        @pyqtSlot()
        def isimli_slot(self):
            gorulen.append(gercek_threading.get_ident())
            calisti.set()

    obj = Deneme()
    t = gercek_threading.Thread(
        target=lambda: QMetaObject.invokeMethod(
            obj, "isimli_slot", Qt.QueuedConnection
        ),
        daemon=True,
    )
    t.start()
    t.join(5)

    assert not calisti.is_set(), "kuyruk hemen koşmamalı (worker thread'de değil)"
    _ana_threadi_bosalt()

    assert calisti.is_set(), "processEvents sonrası slot koşmalı"
    assert gorulen == [ana_thread], "slot ana thread'de koşmalı"


def test_dashboard_anathreade_worker_threaden_ana_threade_kuyruklar(
        mock_main_window, qapp):
    """`_dashboard_anathreade(pid)` worker thread'den çağrılır → `_dashboard_gonder`
    slot'u ana thread'de koşar (pid str olarak iletilir).

    Kilitlenen: worker'da hemen teslim YOK (invokeMethod kuyruklar), boşaltma
    sonrası slot tek kez ve ana thread'de çağrılır; hiç istisna yükselmez.
    """
    ana_thread = gercek_threading.get_ident()
    backend = _backend(mock_main_window)
    kayit = []
    backend._send_dashboard_data = lambda pid=None: kayit.append(
        (gercek_threading.get_ident(), pid)
    )

    hatalar = []

    def worker():
        try:
            backend._dashboard_anathreade("proj_123")
        except Exception as e:  # noqa: BLE001 — istisna sızarsa test düşer
            hatalar.append(e)

    t = gercek_threading.Thread(target=worker, daemon=True)
    t.start()
    t.join(5)

    assert hatalar == []
    assert kayit == [], "worker thread'de hemen koşmamalı (kuyrukta beklemeli)"

    _ana_threadi_bosalt()

    assert kayit == [(ana_thread, "proj_123")], (
        "slot ana thread'de ve pid korunarak çağrılmalı"
    )


def test_dashboard_anathreade_pid_yok_bosluk_gonderir(mock_main_window, qapp):
    """pid None/boşken slot `str(pid or '')` ile çağrılır; backend None → None gider."""
    backend = _backend(mock_main_window)
    kayit = []
    backend._send_dashboard_data = lambda pid=None: kayit.append(pid)

    t = gercek_threading.Thread(
        target=lambda: backend._dashboard_anathreade(None), daemon=True
    )
    t.start()
    t.join(5)
    _ana_threadi_bosalt()

    assert kayit == [None]   # "" → `pid or None` → genel dashboard


def test_drive_ui_guncelle_slot_invoke_method_ile_cagrilabilir(qapp):
    """`LabMateWindow._drive_ui_guncelle` pyqtSlot kayıtlıdır; worker thread'den
    invokeMethod ile ana thread'de koşar (web_backend + JS güncellemesi uygulanır).

    Kilitlenen: slot Qt meta-sistemine kayıtlı (pyqtSlot imzası var) ve teslim
    ana thread'de yapılır; processEvents öncesi hiç çağrılmaz.
    """
    cw = _cw()
    slot = cw.LabMateWindow._drive_ui_guncelle
    assert getattr(slot, "__pyqtSignature__", None) is not None, (
        "_drive_ui_guncelle pyqtSlot ile deklare edilmeli"
    )

    class Kabuk(QObject):
        _drive_ui_guncelle = slot

    obj = Kabuk()
    obj.web_backend = MagicMock()
    obj.web_view = MagicMock()
    obj._active_pid = "proj_123"

    t = gercek_threading.Thread(
        target=lambda: QMetaObject.invokeMethod(
            obj, "_drive_ui_guncelle", Qt.QueuedConnection
        ),
        daemon=True,
    )
    t.start()
    t.join(5)
    assert not obj.web_backend._send_dashboard_data.called
    assert not obj.web_view.page().runJavaScript.called

    _ana_threadi_bosalt()

    obj.web_backend._send_dashboard_data.assert_called_once_with("proj_123")
    js = obj.web_view.page().runJavaScript.call_args
    assert "updateDriveStatus(true)" in js.args[0]


def test_drive_ui_guncelle_mock_main_window_ile_cagrilabilir(mock_main_window):
    """Mock pencereyle doğrudan çağrı: dashboard + JS yollanır; None erişimlerde sessiz."""
    cw = _cw()

    cw.LabMateWindow._drive_ui_guncelle(mock_main_window)
    mock_main_window.web_backend._send_dashboard_data.assert_called_once_with(
        mock_main_window._active_pid
    )
    assert "updateDriveStatus(true)" in (
        mock_main_window.web_view.page().runJavaScript.call_args.args[0]
    )

    # web_backend / web_view None → istisna yok, JS çağrısı yok
    mock_main_window.web_backend = None
    mock_main_window.web_view = None
    cw.LabMateWindow._drive_ui_guncelle(mock_main_window)   # hata fırlatmamalı


# ═══════════════════════════════════════════════════════════════════════════
# 2) Guard / bekleyen tetik + bayrak sağlamlığı
# ═══════════════════════════════════════════════════════════════════════════
def test_esitle_envanter_guard_bekleyen_esitleme_set_eder(mock_main_window, monkeypatch):
    """senkron devam ederken ikinci `esitle_envanter` → `bekleyen_esitleme=True`;
    `senkron`/`senkron_baslangic`/`offline` EZİLMEZ ve yeni worker AÇILMAZ.

    Kilitlenen: guard tetiği yutmasın; ikinci çağrı kilit içinden erken döner.
    """
    sahte, ksayac = _sahte_threading(calistir=False)
    monkeypatch.setattr(backend_web, "threading", sahte)
    backend = _backend(mock_main_window)

    backend.esitle_envanter()
    assert backend._env_durum["senkron"] is True
    assert len(ksayac) == 1
    ilk_baslangic = backend._env_durum["senkron_baslangic"]

    # çalışma sırasında offline'a düşüldü → ikinci tetik bunu ezmemeli
    backend._env_durum["offline"] = True

    backend.esitle_envanter()

    assert backend._env_durum["senkron"] is True
    assert backend._env_durum["senkron_baslangic"] == ilk_baslangic
    assert backend._env_durum["offline"] is True
    assert backend._env_durum["bekleyen_esitleme"] is True
    assert len(ksayac) == 1, "ikinci tetik yeni worker açmamalı"
    backend._send_dashboard_data.assert_called_once()


def test_esitle_envanter_calistir_finally_bekleyenleri_invoke_method_ile_tetikler(
        mock_main_window, monkeypatch):
    """`_esitle_envanter_calistir` finally'si: senkron bırakılır, bekleyen bayraklar
    BİR KEZ okunup sıfırlanır ve invokeMethod ile ana thread'e yeniden tetiklenir.

    Kilitlenen: `bekleyen_esitleme` + `bekleyen_arka_plan` ikisi de kuyruğa alınır
    (sıra: esitle → arka_plan), `_dashboard_anathreade` de kuyruklanır; bayraklar
    pop edildiği için ikinci kez tetiklenmez (sonsuz döngü yok).
    """
    sahte_qmeta, cagrilar = _qmeta_kayitli()
    monkeypatch.setattr(backend_web, "QMetaObject", sahte_qmeta)
    backend = _backend(mock_main_window)
    mock_main_window.drive = None   # çevrimdışı → offline yolu

    backend._env_durum.update({
        "senkron": True,
        "bekleyen_esitleme": True,
        "bekleyen_arka_plan": True,
        "son_esitleme": "2026-01-01T00:00:00",
    })

    backend._esitle_envanter_calistir()

    durum = backend._env_durum
    assert durum["senkron"] is False
    assert durum["offline"] is True
    assert durum["son_esitleme"] == "2026-01-01T00:00:00", "offline son_esitlemeyi silmez"
    assert not durum.get("bekleyen_esitleme")
    assert not durum.get("bekleyen_arka_plan")
    assert _slotlar(cagrilar) == [
        "_dashboard_gonder", "esitle_envanter", "envanter_arka_plan_cek",
    ]


def test_esitle_envanter_calistir_pid_istisnasi_senkronu_ve_bekleyeni_birakir(
        mock_main_window, monkeypatch):
    """`main_window._active_pid` fırlatılsa bile finally senkronu bırakır ve
    bekleyen tetiki invokeMethod ile kuyruklar (bayrak takılmaz).

    Kilitlenen: pid okuması try İÇİNDE; istisna yükselse de `senkron=False`,
    bekleyen bayrak pop edilir, yeniden tetik kuyruğa alınır.
    """
    sahte_qmeta, cagrilar = _qmeta_kayitli()
    monkeypatch.setattr(backend_web, "QMetaObject", sahte_qmeta)
    backend = _backend(mock_main_window)
    backend.main_window = _PidFirlatanPencere(mock_main_window)
    backend._env_durum.update({"senkron": True, "bekleyen_esitleme": True})

    with pytest.raises(RuntimeError, match="aktif proje okunamadi"):
        backend._esitle_envanter_calistir()

    assert backend._env_durum["senkron"] is False
    assert not backend._env_durum.get("bekleyen_esitleme")
    assert _slotlar(cagrilar) == ["_dashboard_gonder", "esitle_envanter"]


def test_envanter_arka_plan_cek_guard_bekleyen_arka_plan_set_eder(
        mock_main_window, monkeypatch):
    """Çevrimdışıda hiç dokunmaz; çalışan işte `bekleyen_arka_plan=True` set eder
    ve `arka_plan`/`senkron` ezilmez; ikisi de serbestken worker açılır."""
    sahte, ksayac = _sahte_threading(calistir=False)
    monkeypatch.setattr(backend_web, "threading", sahte)
    backend = _backend(mock_main_window)

    # (a) çevrimdışı → guard öncesi erken dönüş, hiçbir bayrak değişmez
    mock_main_window.drive = None
    backend.envanter_arka_plan_cek()
    assert backend._env_durum["arka_plan"] is False
    assert not backend._env_durum.get("bekleyen_arka_plan")
    assert ksayac == []

    # (b) çevrimiçi ama senkron devam ediyor → bekleyen set edilir
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()
    backend._env_durum["senkron"] = True
    backend.envanter_arka_plan_cek()
    assert backend._env_durum["senkron"] is True
    assert backend._env_durum["arka_plan"] is False
    assert backend._env_durum["bekleyen_arka_plan"] is True
    assert ksayac == []

    # (c) senkron bitti ama arka_plan devam ediyor → yine guard
    backend._env_durum["senkron"] = False
    backend._env_durum["arka_plan"] = True
    backend.envanter_arka_plan_cek()
    assert backend._env_durum["arka_plan"] is True
    assert backend._env_durum["bekleyen_arka_plan"] is True
    assert ksayac == []

    # (d) ikisi de serbest → worker açılır, arka_plan set edilir
    backend._env_durum["arka_plan"] = False
    backend.envanter_arka_plan_cek()
    assert backend._env_durum["arka_plan"] is True
    assert backend._env_durum.get("arka_plan_baslangic")
    assert len(ksayac) == 1


def test_env_arka_plan_calistir_pid_istisnasi_bayrak_takilmaz(
        mock_main_window, monkeypatch):
    """`main_window._active_pid` property'si raise etse bile finally
    `arka_plan=False` yapar (bayrak takılmaz) ve istisna yutulur."""
    sahte_qmeta, cagrilar = _qmeta_kayitli()
    monkeypatch.setattr(backend_web, "QMetaObject", sahte_qmeta)
    backend = _backend(mock_main_window)
    backend.main_window = _PidFirlatanPencere(mock_main_window)
    backend._env_durum["arka_plan"] = True

    backend._env_arka_plan_calistir()   # istisna yükselmemeli

    assert backend._env_durum["arka_plan"] is False
    assert any("[EnvPull]" in m for m in _loglar(mock_main_window))
    assert cagrilar == [], "bekleyen yokken invokeMethod çağrılmamalı"


def test_env_durum_al_arka_plan_120_ve_senkron_90_zaman_asimi(mock_main_window):
    """arka_plan 120 sn'den, senkron 90 sn'den eskiyse yalnız LOG atılır;
    bayraklar SİLİNMEZ (temizlik çalışan run'ın finally'sinde — erken sıfırlama
    koşan işi yarıştırır). Sürenin altındakiler loglanmaz (eşikler bağımsız)."""
    backend = _backend(mock_main_window)
    simdi = time.time()

    # arka_plan eski (121 sn) → log; senkron taze (60 sn) → log yok
    backend._env_durum.update({
        "arka_plan": True, "arka_plan_baslangic": simdi - 121,
        "senkron": True, "senkron_baslangic": simdi - 60,
    })
    d = backend._env_durum_al()
    assert d["arka_plan"] is True, "zaman aşımı bayrağı silmemeli"
    assert d["senkron"] is True
    assert backend._env_durum["arka_plan"] is True
    assert backend._env_durum["senkron"] is True

    # arka_plan taze (119 sn) → log yok; senkron eski (91 sn) → log
    backend._env_durum.update({
        "arka_plan": True, "arka_plan_baslangic": time.time() - 119,
        "senkron": True, "senkron_baslangic": time.time() - 91,
        "senkron_asim_loglandi": False,
    })
    d = backend._env_durum_al()
    assert d["arka_plan"] is True
    assert d["senkron"] is True, "zaman aşımı bayrağı silmemeli (run finally'si temizler)"
    assert any("Arka plan cekme zaman asimi" in m
               for m in _loglar(mock_main_window))
    assert any("senkron zaman asimi" in m for m in _loglar(mock_main_window))

    # bayrak takılıyken tekrar okuma → log SPAM YOK (bayrak başına bir kez)
    onceki_log_sayisi = len(_loglar(mock_main_window))
    backend._env_durum_al()
    assert len(_loglar(mock_main_window)) == onceki_log_sayisi


def test_env_offline_isaretle_son_esitlemeyi_ve_senkronu_korur(mock_main_window):
    """`_env_offline_isaretle` → offline=True, `son_esitleme` ÖNCEKİ değerini
    korur (silinmez) ama `senkron` SIFIRLANMAZ: bu çağrı çalışan run'ın içinden
    gelir; bayrak temizliği yalnız `_esitle_envanter_calistir` finally'sinde.

    Kilitlenen: erken sıfırlama koşan işi yarıştırır (bayrak yarışı) → kaldırıldı.
    """
    backend = _backend(mock_main_window)
    backend._env_durum.update({
        "senkron": True, "offline": False,
        "son_esitleme": "2026-01-01T00:00:00",
    })

    backend._env_offline_isaretle("[EnvSync] baglanti yok")

    assert backend._env_durum["offline"] is True
    assert backend._env_durum["senkron"] is True, (
        "offline işareti senkron bayrağını sıfırlamamalı (yarış riski)"
    )
    assert backend._env_durum["son_esitleme"] == "2026-01-01T00:00:00"

    d = backend._env_durum_al()
    assert d["offline"] is True
    assert d["senkron"] is True
    assert d["son_esitleme"] == "2026-01-01T00:00:00"
    assert any("baglanti yok" in m for m in _loglar(mock_main_window))

    # run bitişi → finally temizler (offline işareti bayrağı ezmese bile)
    backend._env_durum["senkron"] = True
    backend.main_window.drive = None   # çevrimdışı yol
    backend._esitle_envanter_calistir()
    assert backend._env_durum["senkron"] is False, "finally her yolda bayrağı bırakır"


def test_env_bekleyenleri_tetikle_bayraklari_bir_kez_okuyup_sifirlar(
        mock_main_window, monkeypatch):
    """Bekleyen bayraklar True iken → invokeMethod (esitle + arka_plan, doğru sıra)
    ve bayraklar pop edilir; ikinci çağrıda invokeMethod TEKRAR ÇAĞRILMAZ."""
    sahte_qmeta, cagrilar = _qmeta_kayitli()
    monkeypatch.setattr(backend_web, "QMetaObject", sahte_qmeta)
    backend = _backend(mock_main_window)
    backend._env_durum["bekleyen_esitleme"] = True
    backend._env_durum["bekleyen_arka_plan"] = True

    backend._env_bekleyenleri_tetikle()

    assert _slotlar(cagrilar) == ["esitle_envanter", "envanter_arka_plan_cek"]
    assert all(c["args"] and c["args"][0] == Qt.QueuedConnection
               for c in cagrilar)
    assert not backend._env_durum.get("bekleyen_esitleme")
    assert not backend._env_durum.get("bekleyen_arka_plan")

    # ikinci çağrı: bayraklar zaten okunup sıfırlandı → çağrı yok (sonsuz döngü yok)
    backend._env_bekleyenleri_tetikle()
    assert len(cagrilar) == 2


def test_env_bekleyenleri_tetikle_gercek_invoke_method_ile_esitle_envanter_cagirir(
        mock_main_window, monkeypatch, qapp):
    """Gerçek Qt ile: worker thread'den `_env_bekleyenleri_tetikle` çağrılınca
    bekleyen tetik ana thread'de `esitle_envanter` slotunu GERÇEKTEN çalıştırır.

    Kilitlenen: worker → invokeMethod (QueuedConnection) → processEvents →
    senkron bayrağı set edilir; bayrak pop edildiği için yeniden tetiklenmez.
    """
    sahte, ksayac = _sahte_threading(calistir=False)
    monkeypatch.setattr(backend_web, "threading", sahte)
    backend = _backend(mock_main_window)
    backend._env_durum["bekleyen_esitleme"] = True

    t = gercek_threading.Thread(target=backend._env_bekleyenleri_tetikle, daemon=True)
    t.start()
    t.join(5)

    assert not backend._env_durum.get("bekleyen_esitleme"), "bayrak okunup sıfırlanmalı"
    assert backend._env_durum["senkron"] is False, "kuyruk henüz işlenmedi"

    _ana_threadi_bosalt()

    assert backend._env_durum["senkron"] is True, (
        "esitle_envanter ana thread'de koşmuş olmalı"
    )
    assert len(ksayac) == 1, "tek worker tetiklenmeli"
    backend._send_dashboard_data.assert_called_once()


# ═══════════════════════════════════════════════════════════════════════════
# 3) Pull hata izolasyonu (_env_remote_hedefleri)
# ═══════════════════════════════════════════════════════════════════════════
def test_env_remote_hedefleri_lab_indirme_hatasi_projeleri_etkilemez(
        mock_main_window):
    """lab klasöründeki `_env_drive_json_indir` RuntimeError fırlatırsa fonksiyon
    GENEL OLARAK exception fırlatmaz: lab hedefi atlanır, projeler toplanmaya devam eder.

    Kilitlenen: tek hedefin hatası tüm pull'u offline'a çekmez (paylaşımlı kaynak
    deseniyle aynı izolasyon), hata loglanır VE başarısız hedef
    `basarisiz_hedefler` kümesinde döner (push o hedefe yazmaz).
    """
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive.folder_id = "KOK_BEN"

    klasorler = {
        ("KOK_BEN", "envanter"): "ENV",
        ("ENV", "lab"): "LAB",
        ("ENV", "projeler"): "PRJ",
        ("PRJ", "proj_123"): "PDIR_123",
        ("PRJ", "proj_456"): "PDIR_456",
    }
    backend._env_drive_klasor_bul = lambda d, parent, ad: klasorler.get((parent, ad))
    backend._env_drive_alt_klasorler = lambda d, parent: ["proj_123", "proj_456"]

    uzak_klasor = {
        "PDIR_123": [_uzak_kayit("a" * 32, "ProjeA")],
        "PDIR_456": [_uzak_kayit("b" * 32, "ProjeB", "2026-02-02T00:00:00")],
    }

    def indir(d, parent, ad):
        if parent == "LAB":
            raise RuntimeError("envanter dosyasi listelenemedi")
        return uzak_klasor[parent]

    backend._env_drive_json_indir = indir

    sonuc, basarisiz = backend._env_remote_hedefleri(drive)   # exception fırlatmamalı

    assert es.KAPSAM_LAB not in sonuc, "hatalı lab hedefi atlanmalı"
    assert basarisiz == {es.KAPSAM_LAB}, (
        "başarısız hedef (lab) basarisiz kümesinde dönmeli → push yazmaz"
    )
    assert sonuc == {
        "proj_123": uzak_klasor["PDIR_123"],
        "proj_456": uzak_klasor["PDIR_456"],
    }, "diğer hedefler (projeler) aynen toplanmalı"
    assert any("Lab envanteri okunamadi" in m for m in _loglar(mock_main_window))


def test_env_remote_hedefleri_kok_listeleme_hatasi_bos_donderir(mock_main_window):
    """Kök `envanter` klasörü listelenemezse (RuntimeError) pull hiç başlamaz;
    fonksiyon exception fırlatmadan boş hedef dict'i döner, hata loglanır VE
    kendi hedeflerin hiçbiri tutulamadı sayılır (`basarisiz` = yerel hedefler).

    Kilitlenen: kök hatasında push kendi hedeflere yazmaz (ezme riski yok).
    """
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive.folder_id = "KOK_BEN"

    def hata_firlat(d, parent, ad):
        raise RuntimeError("klasör listelenemedi")

    backend._env_drive_klasor_bul = hata_firlat

    sonuc, basarisiz = backend._env_remote_hedefleri(drive)

    assert sonuc == {}
    assert basarisiz == set(backend._env_yerel_hedefler()), (
        "kök pull edilemedi → kendi hedeflerin hiçbiri tutulamadı"
    )
    assert any("Envanter kok klasoru listelenemedi" in m
               for m in _loglar(mock_main_window))


# ═══════════════════════════════════════════════════════════════════════════
# 4) Merge damga koruması (envanter_store.ekle + _env_remote_birlestir_kayit)
# ═══════════════════════════════════════════════════════════════════════════
def test_esitle_ekle_guncelleme_damgasi_korunur():
    """Geçerli ISO `guncelleme` verilmişse kayıt O damgayla yazılır (şimdi DEĞİL).

    Kilitlenen: pull'da ekleme anına sıfırlanırsa LWW (newest-wins) bozulur.
    """
    damga = "2020-05-05T10:30:00"
    k = es.ekle(
        {"ad": "Rejans", "miktar": 4, "birim": "adet", "guncelleme": damga},
        "lab",
    )

    assert k["guncelleme"] == damga
    assert es.tumunu_oku()[k["eid"]]["guncelleme"] == damga


def test_esitle_ekle_gecersiz_damga_simdiye_duser():
    """Geçersiz ISO damga → `simdi`'ye düşülür (geçersiz değer kayda yazılmaz)."""
    k = es.ekle(
        {"ad": "Kir", "miktar": 1, "birim": "adet", "guncelleme": "bozuk-damga"},
        "lab",
    )

    assert k["guncelleme"] != "bozuk-damga"
    import datetime as _dt
    _dt.datetime.fromisoformat(k["guncelleme"])   # geçerli ISO olmalı
    assert k["guncelleme"].startswith(_dt.date.today().isoformat())


def test_esitle_ekle_silindi_alani_kopyalanir():
    """Uzak tombstone `silindi` alanı kayda kopyalanır; default okumada ATLANIR."""
    silinme = "2026-03-03T00:00:00"
    k = es.ekle(
        {"ad": "Silinmis", "miktar": 1, "birim": "adet", "silindi": silinme},
        "lab",
    )

    assert k["silindi"] == silinme
    disk = es.tumunu_oku(silinmis=True)[k["eid"]]
    assert disk["silindi"] == silinme
    assert k["eid"] not in es.tumunu_oku(), "tombstone default okumada atlanmalı"


def test_env_remote_birlestir_yerelde_yok_uzak_tombstone_eklenmez(mock_main_window):
    """Yerelde kayıt YOK + uzak kayıt `silindi` içeriyorsa → False ve kayıt EKLENMEZ
    (tombstone dirilmez; silinecek bir şey yoktur)."""
    backend = _backend(mock_main_window)
    eid = "c" * 32
    uzak = _uzak_kayit(
        eid, "UzakSilinmis", "2026-01-01T00:00:00", silindi="2026-01-01T00:00:00"
    )
    tum = {}

    sonuc = backend._env_remote_birlestir_kayit("lab", uzak, tum)

    assert sonuc is False
    assert tum == {}
    assert eid not in es.tumunu_oku(silinmis=True)


def test_env_remote_birlestir_yerelde_yok_uzak_canli_damga_ile_eklenir(
        mock_main_window):
    """Yerelde kayıt YOK + uzak canlı kayıt → eklenir ve `guncelleme` uzak değeri
    KORUNUR (ekleme anının damgası yazılmaz)."""
    backend = _backend(mock_main_window)
    eid = "d" * 32
    uzak_damga = "2020-01-01T00:00:00"
    uzak = _uzak_kayit(eid, "UzakCanli", uzak_damga, miktar=9.0)
    tum = {}

    sonuc = backend._env_remote_birlestir_kayit("lab", uzak, tum)

    assert sonuc is True
    assert tum[eid]["guncelleme"] == uzak_damga
    assert es.tumunu_oku()[eid]["ad"] == "UzakCanli"
    assert es.tumunu_oku()[eid]["guncelleme"] == uzak_damga


# ═══════════════════════════════════════════════════════════════════════════
# 5) Kopya dosya/klasör koruması (_env_drive_klasor_bul / _env_drive_json_yukle)
# ═══════════════════════════════════════════════════════════════════════════
def test_env_drive_klasor_bul_listeleme_none_runtimeerror_firlatir(mock_main_window):
    """`_execute_with_timeout` None dönerse (timeout/hata) → RuntimeError fırlatır;
    None DÖNMEZ (yani "klasör yok" sanılmaz → kopya klasör oluşumu önlenir)."""
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive._execute_with_timeout.return_value = None

    with pytest.raises(RuntimeError):
        backend._env_drive_klasor_bul(drive, "KOK", "lab")

    kwargs = drive.service.files().list.call_args.kwargs
    assert kwargs["orderBy"] == "createdTime desc"
    assert "name='lab'" in kwargs["q"]
    assert "'KOK' in parents" in kwargs["q"]
    assert "mimeType='application/vnd.google-apps.folder'" in kwargs["q"]
    assert kwargs["fields"] == "files(id, name, createdTime)"


def test_env_drive_klasor_bul_en_yeni_klasor_ve_orderby(mock_main_window):
    """`files == []` gerçek "yok" durumudur → None döner (istisna DEĞİL);
    çoklu eşleşmede createdTime'ı EN YENİ olan seçilir."""
    backend = _backend(mock_main_window)
    drive = MagicMock()

    drive._execute_with_timeout.return_value = {"files": []}
    assert backend._env_drive_klasor_bul(drive, "KOK", "lab") is None
    drive.create_drive_folder.assert_not_called()

    drive._execute_with_timeout.return_value = {"files": [
        {"id": "eski", "name": "lab", "createdTime": "2024-01-01T00:00:00Z"},
        {"id": "yeni", "name": "lab", "createdTime": "2026-01-01T00:00:00Z"},
    ]}
    assert backend._env_drive_klasor_bul(drive, "KOK", "lab") == "yeni"

    tum = drive.service.files().list.call_args_list
    assert all(c.kwargs.get("orderBy") == "createdTime desc" for c in tum)


def test_env_drive_klasor_veya_olustur_timeout_klasor_olusturmaz(mock_main_window):
    """Listeleme None (timeout) → RuntimeError yükselir ve `create_drive_folder`
    ÇAĞRILMAZ (yok sanılıp ikinci klasör oluşturulmaz)."""
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive._execute_with_timeout.return_value = None

    with pytest.raises(RuntimeError):
        backend._env_drive_klasor_veya_olustur(drive, "KOK", "lab")

    drive.create_drive_folder.assert_not_called()


def test_env_drive_klasor_veya_olustur_bos_listede_klasor_olusturulur(mock_main_window):
    """Gerçekten yoksa (`files == []`) davranış korunur: klasör oluşturulur."""
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive._execute_with_timeout.return_value = {"files": []}
    drive.create_drive_folder.return_value = "YENI_KLASOR"

    sonuc = backend._env_drive_klasor_veya_olustur(drive, "KOK", "lab")

    assert sonuc == "YENI_KLASOR"
    drive.create_drive_folder.assert_called_once_with("lab", "KOK")


def test_env_drive_json_yukle_listeleme_none_runtimeerror_ve_yazim_yok(mock_main_window):
    """Listeleme None → RuntimeError; dosya oluşturma/güncelleme/tekrar adlandırma
    HİÇ yapılmaz (tmp kopya üzerinden ikinci dosya riski yok)."""
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive._execute_with_timeout.return_value = None

    with pytest.raises(RuntimeError):
        backend._env_drive_json_yukle(drive, "P", "envanter.json", '{"kayitlar": []}')

    drive.service.files().create.assert_not_called()
    drive.service.files().update.assert_not_called()
    drive.upload_data_file.assert_not_called()
    drive.update_file_head.assert_not_called()


def test_env_drive_json_yukle_tmp_listeleme_none_yazim_yok(mock_main_window):
    """Ana liste boş + tmp listesi None → dosya 'yok' sanılmaz, RuntimeError
    yükselir ve yazım yapılmaz."""
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive._execute_with_timeout.side_effect = [{"files": []}, None]

    with pytest.raises(RuntimeError):
        backend._env_drive_json_yukle(drive, "P", "envanter.json", '{"kayitlar": []}')

    drive.service.files().create.assert_not_called()
    drive.service.files().update.assert_not_called()
    drive.upload_data_file.assert_not_called()
    drive.update_file_head.assert_not_called()


def test_env_drive_json_yukle_dosya_yokken_olusturulur(mock_main_window):
    """Gerçekten yoksa (`files == []`) davranış korunur: dosya oluşturulur,
    geçici dosya temizlenir ve tüm sorgularda `orderBy=createdTime desc` vardır."""
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive._execute_with_timeout.return_value = {"files": []}
    drive.upload_data_file.return_value = True

    backend._env_drive_json_yukle(drive, "P", "envanter.json", '{"kayitlar": []}')

    cagri = drive.upload_data_file.call_args
    tmp_yolu = cagri.args[0]
    assert cagri.args[1] == "P"
    assert cagri.kwargs.get("name") == "envanter.json"
    assert not os.path.exists(tmp_yolu), "geçici dosya finally'de temizlenmeli"
    drive.update_file_head.assert_not_called()
    drive.service.files().create.assert_not_called()   # yükleme upload_data_file içinde

    tum = drive.service.files().list.call_args_list
    assert len(tum) == 2                       # ana arama + tmp araması
    assert all(c.kwargs.get("orderBy") == "createdTime desc" for c in tum)


def test_env_drive_json_yukle_mevcut_dosyayi_gunceller_orderby(mock_main_window):
    """Mevcut dosya en yenisiyle seçilir (orderBy) → ONU günceller, yenisini oluşturmaz."""
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive._execute_with_timeout.return_value = {"files": [
        {"id": "eski", "name": "envanter.json", "createdTime": "2024-01-01T00:00:00Z"},
        {"id": "yeni", "name": "envanter.json", "createdTime": "2026-01-01T00:00:00Z"},
    ]}
    drive.update_file_head.return_value = True

    backend._env_drive_json_yukle(drive, "P", "envanter.json", '{"kayitlar": []}')

    cagri = drive.update_file_head.call_args
    assert cagri.args[0] == "yeni"
    assert cagri.args[1].endswith(".json")
    drive.upload_data_file.assert_not_called()
    drive.service.files().create.assert_not_called()
    assert drive.service.files().list.call_args.kwargs.get("orderBy") == \
        "createdTime desc"


def test_env_drive_json_indir_listeleme_none_runtimeerror(mock_main_window):
    """Listeleme None → RuntimeError ("dosya yok" sanılıp sessiz offline'a düşülmez);
    gerçek varlıkta `orderBy=createdTime desc` ile sorgulanır ve içerik döner."""
    backend = _backend(mock_main_window)
    drive = MagicMock()

    drive._execute_with_timeout.return_value = None
    with pytest.raises(RuntimeError):
        backend._env_drive_json_indir(drive, "P", "envanter.json")
    drive.download_json_by_file_id.assert_not_called()

    drive = MagicMock()
    drive._execute_with_timeout.return_value = {"files": [
        {"id": "F1", "name": "envanter.json", "createdTime": "2026-01-01T00:00:00Z"},
    ]}
    drive.download_json_by_file_id.return_value = {
        "kayitlar": [{"eid": "e" * 32, "ad": "Uzak"}],
    }

    sonuc = backend._env_drive_json_indir(drive, "P", "envanter.json")

    assert sonuc == [{"eid": "e" * 32, "ad": "Uzak"}]
    drive.download_json_by_file_id.assert_called_once_with("F1")
    assert drive.service.files().list.call_args.kwargs.get("orderBy") == \
        "createdTime desc"


def test_env_drive_json_indir_gecersiz_icerik_runtimeerror(mock_main_window):
    """İndirilen içerik dict/liste DIŞERİSİ → RuntimeError ("kayıt yok"
    muamelesi yapılmaz); aksi halde uzak içerik okunamadı sayılır ve push
    dosyayı yerel içerikle ezer (veri kaybı sınıfı hata)."""
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive._execute_with_timeout.return_value = {"files": [
        {"id": "F1", "name": "envanter.json", "createdTime": "2026-01-01T00:00:00Z"},
    ]}
    drive.download_json_by_file_id.return_value = "bozuk-icerik"

    with pytest.raises(RuntimeError, match="gecersiz icerik"):
        backend._env_drive_json_indir(drive, "P", "envanter.json")


def test_env_drive_alt_klasorler_listeleme_none_runtimeerror(mock_main_window):
    """Listeleme None (timeout/hata) → RuntimeError ("yok" SANILMAZ — projeler
    listesi boş sanılıp pull tutulamazdı); gerçek varlıkta isim listesi döner."""
    backend = _backend(mock_main_window)
    drive = MagicMock()

    drive._execute_with_timeout.return_value = None
    with pytest.raises(RuntimeError, match="proje klasorleri listelenemedi"):
        backend._env_drive_alt_klasorler(drive, "PRJ")

    drive._execute_with_timeout.return_value = {"files": [
        {"id": "1", "name": "proj_1"},
        {"id": "2", "name": ""},   # adsız klasör atlanır
    ]}
    assert backend._env_drive_alt_klasorler(drive, "PRJ") == ["proj_1"]


# ═══════════════════════════════════════════════════════════════════════════
# 6) Kısmi pull → push ezmesi (veri kaybı koruması)
# ═══════════════════════════════════════════════════════════════════════════
def test_kismi_pull_sonrasi_basarisiz_hedefe_yazim_yapilmaz(mock_main_window):
    """Bir hedefte indirme RuntimeError → O hedefe (kendi lab + paylaşımlı lab)
    YAZIM YOK; başarılı hedefe (proje) yazılıyor.

    Kilitlenen: `_env_remote_hedefleri` başarısız hedefi `basarisiz` kümesinde
    döndürür, `_env_remote_yukle` o hedefi atlar → uzak dosya yerel içerikle
    ezilmez; başarılı hedef ve (başarılı + atlanan) sayımı korunur.
    """
    backend = _backend(mock_main_window)
    drive = MagicMock()
    drive.folder_id = "KOK_BEN"
    drive.service = MagicMock()

    klasorler = {
        ("KOK_BEN", "envanter"): "ENV",
        ("ENV", "lab"): "LAB",
        ("ENV", "projeler"): "PRJ",
        ("PRJ", "proj_123"): "PDIR",
    }
    backend._env_drive_klasor_bul = lambda d, parent, ad: klasorler.get((parent, ad))
    backend._env_drive_alt_klasorler = lambda d, parent: ["proj_123"]

    def indir(d, parent, ad):
        if parent == "LAB":
            raise RuntimeError("envanter dosyasi listelenemedi")
        return [_uzak_kayit("a" * 32, "UzakP")]

    backend._env_drive_json_indir = indir

    # ── Kısmi pull: lab başarısız, proje başarılı ──
    hedefler, basarisiz = backend._env_remote_hedefleri(drive)

    assert basarisiz == {es.KAPSAM_LAB}
    assert es.KAPSAM_LAB not in hedefler
    assert hedefler.get("proj_123"), "başarılı hedef verisi toplanmalı"

    # ── Push: başarısız hedefe yazılmaz, başarılı hedefe yazılır ──
    backend._env_yerel_hedefler = lambda: [es.KAPSAM_LAB, "proj_123"]
    backend._env_yerel_icerik = lambda h: '{"kayitlar": []}'
    backend._env_paylasim_hedefleri = lambda: [("REF_LAB", es.KAPSAM_LAB)]
    # sıralama: env_kok → (lab ATLANDI → vya çağrılmaz) → projeler → pid
    backend._env_drive_klasor_veya_olustur = MagicMock(
        side_effect=["ENV", "PRJ", "PDIR"],
    )
    yazilan = []
    backend._env_drive_json_yukle = (
        lambda _d, parent, _ad, _icerik: yazilan.append(parent)
    )

    basarili, toplam = backend._env_remote_yukle(drive, basarisiz)

    assert yazilan == ["PDIR"], (
        "başarısız lab hedefine (kendi + paylaşımlı) yazılmamalı"
    )
    assert (basarili, toplam) == (1, 3), (
        "1 başarılı yazılabildi; 2 hedef (kendi lab + paylaşımlı) atlandı"
    )
    assert any("Pull tutulamadi, yazim atlandi" in m
               for m in _loglar(mock_main_window))


# ═══════════════════════════════════════════════════════════════════════════
# 7) guncelle damga parametresi (LWW koruması)
# ═══════════════════════════════════════════════════════════════════════════
def test_esitle_guncelle_guncelleme_zamani_parametresi():
    """`guncelleme_zamani` geçerli ISO ise O değer yazılır ("şimdi" DEĞİL);
    verilmezse davranış değişmez; gasp kontrolü parametreyi KAPSAMAZ."""
    import datetime as _dt

    k = es.ekle({"ad": "Damga", "miktar": 1, "birim": "adet"}, "lab")
    uzak = "2020-05-05T10:30:00"

    g = es.guncelle(k["eid"], {"miktar": 5}, guncelleme_zamani=uzak)
    assert g["guncelleme"] == uzak
    assert es.tumunu_oku()[k["eid"]]["guncelleme"] == uzak

    # varsayilan davranış değişmedi → şimdi (bugünün damgası)
    g2 = es.guncelle(k["eid"], {"miktar": 6})
    _dt.datetime.fromisoformat(g2["guncelleme"])
    assert g2["guncelleme"] != uzak
    assert g2["guncelleme"].startswith(_dt.date.today().isoformat())

    # geçersiz damga → şimdiye düşer (kayıt bozulmaz)
    g3 = es.guncelle(k["eid"], {"miktar": 7}, guncelleme_zamani="bozuk-damga")
    _dt.datetime.fromisoformat(g3["guncelleme"])
    assert g3["guncelleme"] != "bozuk-damga"

    # gasp: `alanlar` üzerinden guncelleme yazımı yine reddedilir
    with pytest.raises(ValueError):
        es.guncelle(k["eid"], {"guncelleme": "2020-01-01T00:00:00"})


def test_env_remote_birlestir_guncelle_yolunda_uzak_damga_korunur(mock_main_window):
    """Uzak kayıt daha yeni → yerel güncellenir ve `guncelleme` O uzak damgada
    kalır ("şimdi"ye çekilmez → pull'da LWW/newest-wins bozulmaz)."""
    backend = _backend(mock_main_window)
    eid = "f" * 32
    uzak_damga = "2026-06-01T00:00:00"
    es.ekle(
        {"eid": eid, "ad": "Yerel", "miktar": 1.0, "birim": "adet",
         "kapsam": es.KAPSAM_LAB, "guncelleme": "2026-01-01T00:00:00"},
        "lab",
    )
    uzak = _uzak_kayit(eid, "Uzak", uzak_damga, miktar=9.0)
    tum = {eid: es.tumunu_oku()[eid]}

    sonuc = backend._env_remote_birlestir_kayit("lab", uzak, tum)

    assert sonuc is True
    kayit = es.tumunu_oku()[eid]
    assert kayit["ad"] == "Uzak"
    assert kayit["miktar"] == 9.0
    assert kayit["guncelleme"] == uzak_damga, "uzak damga korunmalı (şimdi DEĞİL)"


# ═══════════════════════════════════════════════════════════════════════════
# 8) Tombstone sırası (uzak silme her koşulda uygulanır)
# ═══════════════════════════════════════════════════════════════════════════
def test_env_remote_birlestir_tombstone_only_alandan_bagimsiz(mock_main_window):
    """Uzak kayıt yalnız `eid+guncelleme+silindi` içeriyorsa (`alanlar` BOŞ)
    bile tombstone uygulanır; `guncelle` çağrısı gerekmez.

    Kilitlenen: eski akışta `if not alanlar: return False` tombstone'u yutuyordu
    → uzak silme push'ta ezilip geri geliyordu.
    """
    backend = _backend(mock_main_window)
    eid = "1" * 32
    es.ekle(
        {"eid": eid, "ad": "Yerel", "miktar": 1.0, "birim": "adet",
         "kapsam": es.KAPSAM_LAB, "guncelleme": "2026-05-01T00:00:00"},
        "lab",
    )
    uzak = {
        "eid": eid, "guncelleme": "2026-06-01T00:00:00",
        "silindi": "2026-06-01T00:00:00",
    }
    tum = {eid: es.tumunu_oku()[eid]}

    sonuc = backend._env_remote_birlestir_kayit("lab", uzak, tum)

    assert sonuc is True
    assert eid not in es.tumunu_oku(), "yerel kayıt default okumada silinmiş olmalı"
    kayit = es.tumunu_oku(silinmis=True)[eid]
    assert kayit.get("silindi"), "tombstone diske yazılmış olmalı"
    assert tum[eid].get("silindi") == "2026-06-01T00:00:00"


def test_env_remote_birlestir_uzak_tombstone_zamandan_bagimsiz(mock_main_window):
    """Uzak tombstone, yerel `guncelleme`'den ESKİ olsa bile uygulanır
    ("yerelde kayıt varken uzak tombstone her koşulda")."""
    backend = _backend(mock_main_window)
    eid = "2" * 32
    es.ekle(
        {"eid": eid, "ad": "YeniDuzenlenmis", "miktar": 1.0, "birim": "adet",
         "kapsam": es.KAPSAM_LAB, "guncelleme": "2026-06-01T00:00:00"},
        "lab",
    )
    uzak = {
        "eid": eid, "guncelleme": "2026-01-01T00:00:00",
        "silindi": "2026-01-01T00:00:00",
    }
    tum = {eid: es.tumunu_oku()[eid]}

    sonuc = backend._env_remote_birlestir_kayit("lab", uzak, tum)

    assert sonuc is True
    assert eid not in es.tumunu_oku()


# ═══════════════════════════════════════════════════════════════════════════
# 9) Thread.start hata yolu → bekleyen tetik + dashboard tek snapshot
# ═══════════════════════════════════════════════════════════════════════════
def _start_hatasi_threading():
    """threading Namespace; `Thread.start()` her zaman istisna fırlatır."""
    ns, _ = _sahte_threading(calistir=False)

    class _HataliThread:
        def __init__(self, *args, **kwargs):
            pass

        def start(self):
            raise RuntimeError("yetersiz kaynak")

    ns.Thread = _HataliThread
    return ns


def test_esitle_envanter_thread_start_hatasi_bekleyeni_tetikler(
        mock_main_window, monkeypatch):
    """Thread.start istisnasında senkron bırakılır, loglanır VE bekleyen tetik
    yutulmaz: `_env_bekleyenleri_tetikle` invokeMethod ile kuyruğa alınır."""
    sahte_qmeta, cagrilar = _qmeta_kayitli()
    monkeypatch.setattr(backend_web, "QMetaObject", sahte_qmeta)
    monkeypatch.setattr(backend_web, "threading", _start_hatasi_threading())
    backend = _backend(mock_main_window)
    backend._env_durum["bekleyen_esitleme"] = True

    backend.esitle_envanter()

    assert backend._env_durum["senkron"] is False, "bayrak bırakılmış olmalı"
    assert not backend._env_durum.get("bekleyen_esitleme"), (
        "bekleyen okunup sıfırlanmış olmalı (yutulmamalı)"
    )
    assert _slotlar(cagrilar) == ["esitle_envanter"]
    assert any("Thread baslatma hatasi" in m for m in _loglar(mock_main_window))


def test_envanter_arka_plan_cek_thread_start_hatasi_bekleyeni_tetikler(
        mock_main_window, monkeypatch):
    """Arka plan için aynı: start hatasında arka_plan bırakılır, loglanır ve
    bekleyen tetik invokeMethod ile kuyruğa alınır."""
    sahte_qmeta, cagrilar = _qmeta_kayitli()
    monkeypatch.setattr(backend_web, "QMetaObject", sahte_qmeta)
    monkeypatch.setattr(backend_web, "threading", _start_hatasi_threading())
    backend = _backend(mock_main_window)
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()
    backend._env_durum["bekleyen_arka_plan"] = True

    backend.envanter_arka_plan_cek()

    assert backend._env_durum["arka_plan"] is False
    assert not backend._env_durum.get("bekleyen_arka_plan")
    assert _slotlar(cagrilar) == ["envanter_arka_plan_cek"]
    assert any("Thread baslatma hatasi" in m for m in _loglar(mock_main_window))


def test_send_dashboard_data_env_durum_tek_snapshot(mock_main_window):
    """`_send_dashboard_data` içinde `_env_durum_al` TEK KEZ çağrılır; hem
    `envanter_durum` hem `envanter_guncel` aynı snapshot'tan türetilir
    (üç ayrı okuma bayraklar arasında tutarsızlık yaratır)."""
    backend = WebBackend(mock_main_window)   # _send_dashboard_data GERÇEK
    backend._env_durum.update({
        "son_esitleme": "2026-09-23T00:00:00", "offline": False,
    })
    cagri_sayisi = {"n": 0}
    orijinal = backend._env_durum_al

    def sayan_durum_al():
        cagri_sayisi["n"] += 1
        return orijinal()

    backend._env_durum_al = sayan_durum_al
    payloadlar = []
    backend.update_data.connect(lambda s: payloadlar.append(json.loads(s)))

    backend._send_dashboard_data("proj_123")

    assert cagri_sayisi["n"] == 1, "_env_durum_al tek kez çağrılmalı"
    d = payloadlar[-1]
    assert d["envanter_durum"]["son_esitleme"] == "2026-09-23T00:00:00"
    assert d["envanter_guncel"] is True
    assert d["envanter_durum"]["offline"] is False
