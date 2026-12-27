# -*- coding: utf-8 -*-
"""Drive proje-JSON push/pull tetikleyici testleri — ağ YOK, Drive YOK, sleep YOK.

Kapsanan davranışlar (core/window.py, core/backend_web.py, core/panels_proje.py):
  1) save_yapilacak_html → gerçek _proje_guncelle_sync → _schedule_project_json_push
  2) Debounce/coalesce: 3 istek → 1 kuyruk girdisi → tek worker, timer yeniden kurulur
  3) Guard'lar: drive_api_aktif / drive.service / drive_id|shared_drive_folder_id
  4) _tick_project_json_pull hedefleme: aktif, pending skip, round-robin ≤ 2, guard'lar
  5) Web damgaları: save (yeni/güncelle), toggle, postpone → updated_at
  6) Qt damgaları: _todo_ekle, _todo_tick (tamamla / geri al / iptal dalları)
  7) Eşzamanlı senaryo: A siler + B düzenler → merge iki yönde de aynı todo_list

Bu dosya mevcut testleri DEĞİŞTİRMEZ; tests/test_drive_sync.py ve
tests/test_panels_todo_normalize.py yalnızca kalıp referansıdır.
"""
import json
from types import MethodType, SimpleNamespace
from unittest.mock import MagicMock, patch

from PyQt5.QtWidgets import QDialog, QMessageBox

import core.panels_proje as panels_proje
from core.backend_web import WebBackend
from core.drive import merge_project_data, todo_updated_at
from core.panels_proje import ProjeDetayPanel


# ═══════════════════════════════════════════════════════════════════════════
# Yardımcılar
# ═══════════════════════════════════════════════════════════════════════════
def _cw():
    """core.window'ı test anında (QApp sonrası) import eder."""
    import core.window as cw
    return cw


def _sahte_zaman(monkeypatch, modul_adi, deger):
    """modul.time → sabit değerli sahte (deterministik damga, sleep yasak)."""
    import importlib
    mod = importlib.import_module(modul_adi)

    class _Zaman:
        def time(self):
            return deger

        def monotonic(self):
            return deger

        def sleep(self, *_a, **_k):
            raise AssertionError("test içinde sleep çağrılamaz")

    monkeypatch.setattr(mod, "time", _Zaman())
    return mod


def _thread_kayitli(monkeypatch, calistir=True):
    """core.window.threading.Thread'ini değiştirir; başlatılan thread'leri listeler.

    calistir=True  → hedef senkron çalışır (deterministik, gerçek thread yok)
    calistir=False → yalnızca kaydedilir, hedef asla çalışmaz (sayaç testleri)
    """
    import threading as gercek_threading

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

    ns = SimpleNamespace()
    for ad in dir(gercek_threading):
        if ad.startswith("__"):
            continue
        try:
            setattr(ns, ad, getattr(gercek_threading, ad))
        except Exception:
            pass
    ns.Thread = _SahteThread
    monkeypatch.setattr(_cw(), "threading", ns)
    return kayit


def _push_zemini(win, *, api_aktif=True, service_dolu=True, drive_id="drv1",
                 shared=None):
    """Pencereyi GERÇEK push yoluna bağlar: sinyal → debounce → kuyruk → timer.

    LabMateWindow'ın gerçek metotları MagicMock örnekine bağlanır; QTimer ve
    sinyal sahtelere (MagicMock) çevrilir — Qt event loop / gerçek thread yok.
    """
    cw = _cw()
    win.ayarlar = dict(win.ayarlar)
    win.ayarlar["drive_api_aktif"] = api_aktif

    p = win.projeler["proj_123"]
    if drive_id:
        p["drive_id"] = drive_id
    else:
        p.pop("drive_id", None)
    if shared:
        p["shared_drive_folder_id"] = shared
    else:
        p.pop("shared_drive_folder_id", None)

    win.drive = MagicMock()
    win.drive.service = MagicMock() if service_dolu else None

    win._push_json_pids = set()
    win._push_in_progress = False
    win._push_json_timer = MagicMock()
    win._local_save_timer = MagicMock()
    win._pending_saves = set()
    win._json_push_requested = MagicMock()

    win._schedule_project_json_push = MethodType(
        cw.LabMateWindow._schedule_project_json_push, win)
    win._debounce_project_json_push = MethodType(
        cw.LabMateWindow._debounce_project_json_push, win)
    win._run_project_json_push = MethodType(
        cw.LabMateWindow._run_project_json_push, win)
    win._proje_guncelle_sync = MethodType(
        cw.LabMateWindow._proje_guncelle_sync, win)

    # Gerçek kodda sinyal → _debounce_project_json_push bağlantısı vardır.
    win._json_push_requested.emit.side_effect = \
        lambda pid: win._debounce_project_json_push(pid)
    return win


def _pull_zemini(projeler, *, aktif=None, bekleyen=(), rrb=0, api_aktif=True):
    """_tick_project_json_pull için sahte pencere (gerçek dict'ler, net guard'lar)."""
    w = MagicMock()
    w.ayarlar = {"drive_api_aktif": api_aktif}
    w.drive = MagicMock()
    w.drive.service = MagicMock()
    w.projeler = projeler
    w._active_pid = aktif
    w._pending_saves = set(bekleyen)
    w._pull_busy = False
    w._push_in_progress = False
    w._sync_in_progress = False   # MagicMock getattr'ı truthful dönerdi
    w._pull_round_robin = rrb
    w._pull_proje_json_sync = MagicMock()
    w.log_ekle = MagicMock()
    return w


def _cekilenler(w):
    return [c.args[0] for c in w._pull_proje_json_sync.call_args_list]


# ── Qt dialog taklitleri (tests/test_panels_todo_normalize.py kalıbı) ──────
class _KabulTodoDlg:
    veri = {"task": "", "due_date": "", "reminders": [], "assigned_to": ""}

    def __init__(self, *args, **kwargs):
        pass

    def exec_(self):
        return QDialog.Accepted

    def data(self):
        return dict(_KabulTodoDlg.veri)


class _KabulKisiDlg:
    secim = ["Cem"]

    def __init__(self, *args, **kwargs):
        pass

    def exec_(self):
        return QDialog.Accepted

    def secilen(self):
        return list(_KabulKisiDlg.secim)


class _RedKisiDlg:
    def __init__(self, *args, **kwargs):
        pass

    def exec_(self):
        return QDialog.Rejected


class _KabulImzaDlg:
    def __init__(self, *args, **kwargs):
        pass

    def exec_(self):
        return QDialog.Accepted


class _RedImzaDlg:
    def __init__(self, *args, **kwargs):
        pass

    def exec_(self):
        return QDialog.Rejected


class _AcilmazDlg:
    def __init__(self, *args, **kwargs):
        raise AssertionError("bu testte dialog açılmamalı")


def _sahte_panel(win):
    panel = SimpleNamespace()
    panel.app = win
    panel.p = dict(win.projeler["proj_123"])
    panel._todo_listele = MagicMock()
    return panel


def _qt_gorev(gid="t1", tamam=False, updated_at=None):
    g = {"id": gid, "task": "Deney tekrarı", "due_date": "2099-01-01 17:00",
         "assigned_to": ["Cem"], "reminders": [], "notified": [],
         "completed": tamam, "completed_by": ""}
    if updated_at is not None:
        g["updated_at"] = updated_at
    return g


def _makine_penceresi():
    """İkinci senaryo makinesi (B) için conftest mock_main_window kalıbı."""
    w = MagicMock()
    w._active_pid = "proj_123"
    w.ayarlar = {"user_title": "Dr.", "user_name": "Test User",
                 "user_orcid": "0000-0001", "user_institute": "Test Lab"}
    w.projeler = {
        "proj_123": {
            "id": "proj_123", "ad": "B Makinesi", "baslangic": "2026-01-01",
            "durum": "Aktif", "arastirmacilar": "Dr. Test User",
            "dosyalar": [], "todo_list": [], "islem_gecmisi": [],
            "envanter": [], "prosedur_listesi": [], "lab_defteri": [],
            "deneyler": [], "ornekler": [],
        }
    }
    w.drive = None
    w.audit_log_ekle = MagicMock()
    w._proje_guncelle_sync = MagicMock()
    w.get_user_name_plain = MagicMock(return_value="Test User")
    w.get_user_display_name = MagicMock(return_value="Dr. Test User")
    return w


# ═══════════════════════════════════════════════════════════════════════════
# 1) save_yapilacak_html → push tetiği
# ═══════════════════════════════════════════════════════════════════════════
def test_save_yapilacak_html_push_tetikler_pid_dogru_ve_ag_cagirmaz(
        mock_main_window, monkeypatch):
    """Yeni görev kaydı GERÇEK _proje_guncelle_sync üzerinden push ister.

    Kilitlenen: istek `proj_123` pid'i ile yollanır, debounce kuyruğa alır ve
    5 sn'lik tek timer'ı kurar; kaydetme anında senkron Drive (ağ) çağrısı YOKTUR.
    """
    win = _push_zemini(mock_main_window)
    backend = WebBackend(win)

    backend.save_yapilacak_html(
        json.dumps({"task": "Drive'a gidecek görev", "assigned_to": ""}))

    p = win.projeler["proj_123"]
    assert len(p["todo_list"]) == 1
    # zincir: save → _proje_guncelle_sync → _schedule_project_json_push → sinyal
    win._json_push_requested.emit.assert_called_once_with("proj_123")
    # debounce: aynı proje tek girdi, tek timer (5 sn pencere)
    assert win._push_json_pids == {"proj_123"}
    win._push_json_timer.start.assert_called_once_with(5000)
    # ağ YOK: worker hiç tetiklenmedi → Drive'a yükleme çağrısı yok
    win.drive.projeyi_yukle_veya_guncelle.assert_not_called()


def test_save_yapilacak_html_service_yokken_push_planlanmaz_ve_ag_yok(
        mock_main_window, monkeypatch):
    """drive.service None → debounce kuyruğa ALMAZ; zorlanan run da ağ çağırmaz.

    Kilitlenen: iki savunma katmanı — (a) planlama aşamasında servis yoksa
    timer hiç kurulmaz, (b) kuyrukta proje olsa bile worker Drive'a gitmez ve
    kuyruğu temizleyip çıkar (asla `projeyi_yukle_veya_guncelle`'ye uğramaz).
    """
    win = _push_zemini(mock_main_window, service_dolu=False)
    backend = WebBackend(win)

    backend.save_yapilacak_html(json.dumps({"task": "Servissiz kayıt"}))

    win._json_push_requested.emit.assert_called_once_with("proj_123")  # istek gitti
    assert win._push_json_pids == set()          # ama kuyruğa alınmadı
    win._push_json_timer.start.assert_not_called()
    win.drive.projeyi_yukle_veya_guncelle.assert_not_called()

    # yarış durumu: kuyruk elle dolmuş olsa bile (b) katmanı ağ çağırmaz
    kayit = _thread_kayitli(monkeypatch, calistir=True)
    win._push_json_pids.add("proj_123")
    win._run_project_json_push()

    assert kayit == []                            # worker bile kurulmadı
    assert win._push_json_pids == set()
    win.drive.projeyi_yukle_veya_guncelle.assert_not_called()


# ═══════════════════════════════════════════════════════════════════════════
# 2) Debounce / coalesce
# ═══════════════════════════════════════════════════════════════════════════
def test_schedule_project_json_push_uc_istek_tek_kuyruk_ve_tek_worker(
        mock_main_window, monkeypatch):
    """3 hızlı istek → 1 kuyruk girdisi + tek worker; timer yalnız yeniden kurulur.

    Kilitlenen: coalesce (set kuyruk) sayesinde 3 istek worker'ı 3 kez
    başlatmaz; push devam ederken gelen ateşleme yeni thread açmaz, yalnız
    timer'ı yeniden kurar (deterministik — sayaçlarla, sleep/yarış yok).
    """
    win = _push_zemini(mock_main_window)

    for _ in range(3):
        win._schedule_project_json_push("proj_123")

    # 3 istek → 1 kuyruk girdisi; timer nesnesi tek, pencere her sefer yeniden
    assert win._push_json_pids == {"proj_123"}
    assert win._push_json_timer.start.call_count == 3
    assert all(c.args == (5000,) for c in win._push_json_timer.start.call_args_list)

    kayit = _thread_kayitli(monkeypatch, calistir=False)
    win._run_project_json_push()          # debounce doldu → tek ateşleme
    assert len(kayit) == 1                # TEK worker
    assert win._push_json_pids == set()
    assert win._push_in_progress is True

    # push devam ederken ikinci ateşleme → yeni worker YOK, timer yeniden kurulur
    win._run_project_json_push()
    assert len(kayit) == 1
    assert win._push_json_timer.start.call_count == 4


# ═══════════════════════════════════════════════════════════════════════════
# 3) Guard'lar
# ═══════════════════════════════════════════════════════════════════════════
def test_drive_api_kapaliyken_push_planlanmaz(mock_main_window, monkeypatch):
    """drive_api_aktif=False → debounce kuyruğa almaz, run kuyruğu boşaltır.

    Kilitlenen: ayar kapalıyken ne planlama ne de çalıştırma yolu Drive'a açılır.
    """
    win = _push_zemini(mock_main_window, api_aktif=False)

    win._debounce_project_json_push("proj_123")
    assert win._push_json_pids == set()
    win._push_json_timer.start.assert_not_called()

    kayit = _thread_kayitli(monkeypatch, calistir=True)
    win._push_json_pids.add("proj_123")   # yarış: kuyrukta kalmış olsa bile
    win._run_project_json_push()

    assert kayit == []
    assert win._push_json_pids == set()
    win.drive.projeyi_yukle_veya_guncelle.assert_not_called()


def test_drive_id_yoksa_debounce_ve_worker_atlar(mock_main_window, monkeypatch):
    """p'de drive_id ve shared_drive_folder_id yoksa hem debounce hem worker atlar.

    Kilitlenen: paylaşım yok proje asla Drive'a itilmez; worker kurulsa bile
    `projeyi_yukle_veya_guncelle` hiç çağrılmaz ve `_push_in_progress` temiz kapanır.
    """
    win = _push_zemini(mock_main_window, drive_id="", shared=None)

    win._debounce_project_json_push("proj_123")
    assert win._push_json_pids == set()
    win._push_json_timer.start.assert_not_called()

    kayit = _thread_kayitli(monkeypatch, calistir=True)
    win._push_json_pids.add("proj_123")
    win._run_project_json_push()

    assert len(kayit) == 1                                   # worker kuruldu
    win.drive.projeyi_yukle_veya_guncelle.assert_not_called()  # ama yükleme YOK
    assert win._push_in_progress is False                    # temiz kapandı


# ═══════════════════════════════════════════════════════════════════════════
# 4) _tick_project_json_pull hedefleme
# ═══════════════════════════════════════════════════════════════════════════
def test_tick_aktif_proje_hedefler(monkeypatch):
    """Periyodik pull, aktif projeyi (`_active_pid`) hedef alır."""
    cw = _cw()
    w = _pull_zemini({"p_aktif": {"id": "p_aktif", "ad": "Aktif"}},
                     aktif="p_aktif")
    kayit = _thread_kayitli(monkeypatch, calistir=True)

    cw.LabMateWindow._tick_project_json_pull(w)

    assert len(kayit) == 1
    w._pull_proje_json_sync.assert_called_once_with("p_aktif", refresh_ui=True)
    assert w._pull_busy is False   # worker senkron bitip bayrağı bıraktı


def test_tick_bekleyen_kayitli_proje_atlanir(monkeypatch):
    """Yerelde bekleyen kaydı olan proje pull'da ATLANIR (yerel ezilmesin).

    Kilitlenen: hem aktif hem paylaşımlı proje pending ise hedef listesine
    girmez; hepsi pending ise hiç thread açılmaz.
    """
    cw = _cw()
    projeler = {
        "p_aktif": {"id": "p_aktif", "ad": "Aktif"},
        "s1": {"id": "s1", "ad": "S1", "shared_drive_folder_id": "sf1"},
        "s2": {"id": "s2", "ad": "S2", "shared_drive_folder_id": "sf2"},
    }
    kayit = _thread_kayitli(monkeypatch, calistir=True)

    # aktif + s2 bekleyen kayıtlı → yalnız s1 hedeflenir
    w = _pull_zemini(projeler, aktif="p_aktif", bekleyen={"p_aktif", "s2"})
    cw.LabMateWindow._tick_project_json_pull(w)
    assert _cekilenler(w) == ["s1"]

    # hepsi bekleyen kayıtlı → hiç hedef yok, thread bile açılmaz
    w2 = _pull_zemini(projeler, aktif="p_aktif", bekleyen={"p_aktif", "s1", "s2"})
    cw.LabMateWindow._tick_project_json_pull(w2)
    w2._pull_proje_json_sync.assert_not_called()
    assert len(kayit) == 1   # yalnız ilk tick'te tek thread açıldı


def test_tick_paylasimli_projeler_round_robin_en_fazla_iki(monkeypatch):
    """Paylaşımlı projeler round-robin gezilir; her tikte EN FAZLA 2 tanesi.

    Kilitlenen: 4 paylaşımlı projede ilk tik [s1, s2], ikinci tik [s2, s3]
    (round-robin ilerler) — 3. hedef asla eklenmez.
    """
    cw = _cw()
    projeler = {
        f"s{i}": {"id": f"s{i}", "ad": f"P{i}",
                  "shared_drive_folder_id": f"sf{i}"}
        for i in range(1, 5)
    }
    w = _pull_zemini(projeler, aktif=None)
    kayit = _thread_kayitli(monkeypatch, calistir=True)

    cw.LabMateWindow._tick_project_json_pull(w)
    ilk = _cekilenler(w)
    assert ilk == ["s1", "s2"] and len(ilk) == 2
    assert w._pull_round_robin == 1

    w._pull_proje_json_sync.reset_mock()
    cw.LabMateWindow._tick_project_json_pull(w)
    ikinci = _cekilenler(w)
    assert ikinci == ["s2", "s3"] and len(ikinci) == 2
    assert w._pull_round_robin == 2
    assert len(kayit) == 2   # tik başına tek worker


def test_tick_aktif_ve_paylasimli_birlikte_en_fazla_uc(monkeypatch):
    """Aktif proje + en fazla 2 paylaşımlı = toplam en fazla 3 hedef."""
    cw = _cw()
    projeler = {"p_aktif": {"id": "p_aktif", "ad": "Aktif"}}
    projeler.update({
        f"s{i}": {"id": f"s{i}", "ad": f"P{i}",
                  "shared_drive_folder_id": f"sf{i}"}
        for i in range(1, 5)
    })
    w = _pull_zemini(projeler, aktif="p_aktif")
    _thread_kayitli(monkeypatch, calistir=True)

    cw.LabMateWindow._tick_project_json_pull(w)

    hedefler = _cekilenler(w)
    assert hedefler == ["p_aktif", "s1", "s2"]
    assert len(hedefler) == 3


def test_tick_guardlar_cekim_yapmaz(monkeypatch):
    """Guard'larda (ayar/servis/push/pull/sync) hiç çekim yapılmaz.

    Kilitlenen: drive_api_aktif kapalı, drive yok, servis yok, _pull_busy,
    _push_in_progress, _sync_in_progress → hiçbirinde hedeflenme olmaz.
    """
    cw = _cw()
    projeler = {"p_aktif": {"id": "p_aktif", "ad": "Aktif"}}
    kayit = _thread_kayitli(monkeypatch, calistir=True)
    haller = []

    w = _pull_zemini(projeler, aktif="p_aktif", api_aktif=False)
    haller.append(("drive_api_aktif kapali", w))

    w = _pull_zemini(projeler, aktif="p_aktif")
    w.drive = None
    haller.append(("drive yok", w))

    w = _pull_zemini(projeler, aktif="p_aktif")
    w.drive.service = None
    haller.append(("drive.service yok", w))

    w = _pull_zemini(projeler, aktif="p_aktif")
    w._pull_busy = True
    haller.append(("_pull_busy", w))

    w = _pull_zemini(projeler, aktif="p_aktif")
    w._push_in_progress = True
    haller.append(("_push_in_progress", w))

    w = _pull_zemini(projeler, aktif="p_aktif")
    w._sync_in_progress = True
    haller.append(("_sync_in_progress", w))

    for ad, hedef in haller:
        cw.LabMateWindow._tick_project_json_pull(hedef)
        hedef._pull_proje_json_sync.assert_not_called()

    assert kayit == []   # tek bir worker/thread bile başlamadı


# ═══════════════════════════════════════════════════════════════════════════
# 5) Web backend damgaları (updated_at)
# ═══════════════════════════════════════════════════════════════════════════
def test_save_yapilacak_html_yeni_gorev_damga_yazar(mock_main_window, monkeypatch):
    """Yeni görevde `updated_at` float ve > 0 olarak yazılır."""
    _sahte_zaman(monkeypatch, "core.backend_web", 1000.5)
    backend = WebBackend(mock_main_window)

    backend.save_yapilacak_html(json.dumps({"task": "Yeni görev"}))

    t = mock_main_window.projeler["proj_123"]["todo_list"][0]
    assert isinstance(t["updated_at"], float)
    assert t["updated_at"] == 1000.5
    assert t["updated_at"] > 0


def test_save_yapilacak_html_guncelleme_damgasi_artar(mock_main_window, monkeypatch):
    """Güncelleme dalında `updated_at` her kayıtta artar (LWW için)."""
    p = mock_main_window.projeler["proj_123"]
    p["todo_list"] = [{"id": "t1", "task": "Eski görev", "assigned_to": [],
                       "reminders": [], "notified": [], "completed": False,
                       "updated_at": 100.0}]
    backend = WebBackend(mock_main_window)

    _sahte_zaman(monkeypatch, "core.backend_web", 300.0)
    backend.save_yapilacak_html(json.dumps({"id": "t1", "task": "Birinci düzenleme"}))
    orta = p["todo_list"][0]["updated_at"]

    _sahte_zaman(monkeypatch, "core.backend_web", 500.0)
    backend.save_yapilacak_html(json.dumps({"id": "t1", "task": "İkinci düzenleme"}))
    yeni = p["todo_list"][0]["updated_at"]

    assert (p["todo_list"][0]["updated_at"], orta, yeni) == (500.0, 300.0, 500.0)
    assert 100.0 < orta < yeni
    assert p["todo_list"][0]["task"] == "İkinci düzenleme"


def test_toggle_yapilacak_confirmed_her_iki_yonde_damga_yazar(
        mock_main_window, monkeypatch):
    """toggle hem tamamlamada hem geri almada görevi damgar (updated_at artar)."""
    p = mock_main_window.projeler["proj_123"]
    p["todo_list"] = [{"id": "t1", "task": "Damgalanacak", "assigned_to": [],
                       "reminders": [], "notified": [], "completed": False,
                       "completed_by": "", "updated_at": 100.0}]
    backend = WebBackend(mock_main_window)

    _sahte_zaman(monkeypatch, "core.backend_web", 700.0)
    backend.toggle_yapilacak_confirmed("t1", "Test User")
    tamamla = p["todo_list"][0]
    assert tamamla["completed"] is True
    assert tamamla["updated_at"] == 700.0

    _sahte_zaman(monkeypatch, "core.backend_web", 800.0)
    backend.toggle_yapilacak_confirmed("t1", "Test User")
    geri_al = p["todo_list"][0]
    assert geri_al["completed"] is False
    assert geri_al["updated_at"] == 800.0
    assert 700.0 < geri_al["updated_at"]


def test_postpone_yapilacak_html_damga_yazar(mock_main_window, monkeypatch):
    """Erteleme hem due_date'i değiştirir hem `updated_at` yazar."""
    p = mock_main_window.projeler["proj_123"]
    p["todo_list"] = [{"id": "t1", "task": "Ertelenecek",
                       "due_date": "2026-01-01 10:00", "assigned_to": [],
                       "reminders": [], "notified": ["kisi"],
                       "completed": False, "updated_at": 100.0}]
    backend = WebBackend(mock_main_window)

    _sahte_zaman(monkeypatch, "core.backend_web", 900.0)
    backend.postpone_yapilacak_html("t1", 3, None)

    t = p["todo_list"][0]
    assert t["updated_at"] == 900.0
    assert t["due_date"] == "2026-01-04 10:00:00"
    assert t["notified"] == []


# ═══════════════════════════════════════════════════════════════════════════
# 6) Qt panel damgaları (core/panels_proje.py)
# ═══════════════════════════════════════════════════════════════════════════
def test_todo_ekle_updated_at_yazar(mock_main_window, monkeypatch):
    """_todo_ekle yeni göreve `updated_at` yazar ve senkronu çağırır."""
    monkeypatch.setattr(panels_proje, "TodoEkleDialog", _KabulTodoDlg)
    _KabulTodoDlg.veri = {"task": "Qt görevi", "due_date": "2099-01-01 17:00",
                          "reminders": [], "assigned_to": ""}
    _sahte_zaman(monkeypatch, "core.panels_proje", 1000.0)

    panel = _sahte_panel(mock_main_window)
    ProjeDetayPanel._todo_ekle(panel)

    g = panel.p["todo_list"][0]
    assert g["task"] == "Qt görevi"
    assert isinstance(g["updated_at"], float)
    assert g["updated_at"] == 1000.0
    panel.app._proje_guncelle_sync.assert_called_once_with(panel.p)


def test_todo_tick_tamamlandiginda_damga_yazar(mock_main_window, monkeypatch):
    """Tamamlama (tamamlandı yapma) dalında `updated_at` yazılır ve artar."""
    monkeypatch.setattr(panels_proje, "KisiSorDialog", _KabulKisiDlg)
    monkeypatch.setattr(panels_proje, "CFR21_SignatureDialog", _KabulImzaDlg)
    _sahte_zaman(monkeypatch, "core.panels_proje", 500.0)

    panel = _sahte_panel(mock_main_window)
    panel.p["todo_list"] = [_qt_gorev(updated_at=100.0)]
    ProjeDetayPanel._todo_tick(panel, SimpleNamespace(data=lambda *a: "t1"), None)

    g = panel.p["todo_list"][0]
    assert g["completed"] is True
    assert g["updated_at"] == 500.0
    assert 100.0 < g["updated_at"]
    panel.app._proje_guncelle_sync.assert_called_once_with(panel.p)


def test_todo_tick_geri_almada_damga_yazar(mock_main_window, monkeypatch):
    """Tamamlandı → geri al: `degisti=True` olduğu için damga YAZILIR, dialog açılmaz."""
    monkeypatch.setattr(panels_proje, "KisiSorDialog", _AcilmazDlg)
    monkeypatch.setattr(panels_proje, "CFR21_SignatureDialog", _AcilmazDlg)
    _sahte_zaman(monkeypatch, "core.panels_proje", 600.0)

    panel = _sahte_panel(mock_main_window)
    panel.p["todo_list"] = [_qt_gorev(tamam=True, updated_at=100.0)]
    panel.p["todo_list"][0]["completed_by"] = "Cem"
    ProjeDetayPanel._todo_tick(panel, SimpleNamespace(data=lambda *a: "t1"), None)

    g = panel.p["todo_list"][0]
    assert g["completed"] is False
    assert g["completed_by"] == ""
    assert g["updated_at"] == 600.0
    panel.app._proje_guncelle_sync.assert_called_once_with(panel.p)


def test_todo_tick_kisi_secimi_iptalinde_damga_yazilmaz(mock_main_window, monkeypatch):
    """Kişi seçimi reddedilirse `degisti` False kalır → damga ve senkron YOK."""
    monkeypatch.setattr(panels_proje, "KisiSorDialog", _RedKisiDlg)
    monkeypatch.setattr(panels_proje, "CFR21_SignatureDialog", _KabulImzaDlg)
    _sahte_zaman(monkeypatch, "core.panels_proje", 700.0)

    panel = _sahte_panel(mock_main_window)
    panel.p["todo_list"] = [_qt_gorev(updated_at=100.0)]
    ProjeDetayPanel._todo_tick(panel, SimpleNamespace(data=lambda *a: "t1"), None)

    g = panel.p["todo_list"][0]
    assert g["completed"] is False
    assert g["updated_at"] == 100.0            # değişiklik yok → damga yok
    panel.app._proje_guncelle_sync.assert_not_called()
    panel._todo_listele.assert_not_called()


def test_todo_tick_imza_iptalinde_damga_yazilmaz(mock_main_window, monkeypatch):
    """CFR21 imzası reddedilirse erken `return` → damga ve senkron YOK."""
    monkeypatch.setattr(panels_proje, "KisiSorDialog", _KabulKisiDlg)
    monkeypatch.setattr(panels_proje, "CFR21_SignatureDialog", _RedImzaDlg)
    _sahte_zaman(monkeypatch, "core.panels_proje", 800.0)

    panel = _sahte_panel(mock_main_window)
    panel.p["todo_list"] = [_qt_gorev(updated_at=100.0)]
    ProjeDetayPanel._todo_tick(panel, SimpleNamespace(data=lambda *a: "t1"), None)

    g = panel.p["todo_list"][0]
    assert g["completed"] is False
    assert g["updated_at"] == 100.0
    panel.app._proje_guncelle_sync.assert_not_called()


# ═══════════════════════════════════════════════════════════════════════════
# 7) Eşzamanlı senaryo (entegrasyon): silme + düzenleme → merge iki yön
# ═══════════════════════════════════════════════════════════════════════════
def test_eszamanli_silme_ve_duzenleme_merge_iki_yonde(
        mock_main_window, tmp_path, monkeypatch):
    """A t1'i siler (tombstone) + B t2'yi updated_at=500 ile düzenler.

    Push/pull çağrı zinciri: web kaydı → yerel dosyaya yazım (json round-trip)
    → merge_project_data(A, B) ve merge_project_data(B, A) → iki yönde de
    sonuç aynı: t2 var, t1 yok, deleted_todo_ids == ["t1"].
    """
    # ── Makine A: web'den silme (tombstone yazar) ──
    p_a = mock_main_window.projeler["proj_123"]
    p_a["ad"] = "A Makinesi"
    p_a["todo_list"] = [
        {"id": "t1", "task": "A sildi", "assigned_to": [], "reminders": [],
         "notified": [], "completed": False},
        {"id": "t2", "task": "Ortak görev", "assigned_to": [], "reminders": [],
         "notified": [], "completed": False},
    ]
    backend_a = WebBackend(mock_main_window)
    with patch("core.backend_web.ModernMessageBox.question",
               return_value=QMessageBox.Yes):
        backend_a.delete_yapilacak_html("t1")

    assert [t["id"] for t in p_a["todo_list"]] == ["t2"]
    assert p_a["deleted_todo_ids"] == ["t1"]

    # ── Makine B: t2'yi updated_at=500 ile düzenler (B'de t1 hâlâ durur) ──
    win_b = _makine_penceresi()
    p_b = win_b.projeler["proj_123"]
    p_b["todo_list"] = [
        {"id": "t1", "task": "A sildi", "assigned_to": [], "reminders": [],
         "notified": [], "completed": False},
        {"id": "t2", "task": "Ortak görev", "assigned_to": [], "reminders": [],
         "notified": [], "completed": False, "updated_at": 10.0},
    ]
    _sahte_zaman(monkeypatch, "core.backend_web", 500.0)
    backend_b = WebBackend(win_b)
    backend_b.save_yapilacak_html(
        json.dumps({"id": "t2", "task": "B düzenledi"}))

    assert p_b["todo_list"][1]["updated_at"] == 500.0
    assert "deleted_todo_ids" not in p_b     # B silme işlemini bilmiyor

    # ── Yerel kayıt: her iki makine kendi dosyasını yazar, onu okuruz ──
    dosya_a = tmp_path / "LM_Project_proj_123_A.json"
    dosya_a.write_text(json.dumps(p_a, ensure_ascii=False), encoding="utf-8")
    dosya_b = tmp_path / "LM_Project_proj_123_B.json"
    dosya_b.write_text(json.dumps(p_b, ensure_ascii=False), encoding="utf-8")
    yerel_a = json.loads(dosya_a.read_text(encoding="utf-8"))
    yerel_b = json.loads(dosya_b.read_text(encoding="utf-8"))

    assert [t["id"] for t in yerel_a["todo_list"]] == ["t2"]
    assert yerel_a["deleted_todo_ids"] == ["t1"]
    assert [t["id"] for t in yerel_b["todo_list"]] == ["t1", "t2"]

    # ── Push yönü (A → B) ve pull yönü (B → A) ──
    push = merge_project_data(yerel_a, yerel_b)
    pull = merge_project_data(yerel_b, yerel_a)

    for yon, merged in (("push", push), ("pull", pull)):
        idler = [t["id"] for t in merged["todo_list"]]
        assert idler == ["t2"], yon                 # t2 var, t1 yok
        assert "t1" not in idler, yon
        assert merged["deleted_todo_ids"] == ["t1"], yon
        t2 = next(t for t in merged["todo_list"] if t["id"] == "t2")
        assert t2["task"] == "B düzenledi", yon      # en yeni damga kazandı
        assert todo_updated_at(t2) == 500.0, yon

    # skaler LWW yönleri bozulmadı (push: A, pull: B kazanır)
    assert push["ad"] == "A Makinesi"
    assert pull["ad"] == "B Makinesi"
