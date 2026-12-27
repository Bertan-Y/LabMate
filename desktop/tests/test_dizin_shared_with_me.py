# -*- coding: utf-8 -*-
"""E-posta dizini (LabMate_Mine/Members) + sharedWithMe keşfi testleri.

Kapsanan davranışlar:
  - pid_from_project_json_name: LM_Project_{pid}.json ayrıştırma (dizin adları
    bu önekle başlamadığından scan_project_jsons ile çakışmaz)
  - dizin_girdisi_olustur / dizin_girdisi_ekle: round-trip + SAF upsert
  - uyeler_dizini_olustur: LabMate_Members.json gövdesi
  - DriveManager.scan_shared_with_me_project_jsons: pageToken sayfalama
  - dizin_oku/yaz/guncelle: yokken {} , hatada None (clobber koruması)
  - LabMateWindow.drive_projeleri_cek: re-entrancy kilidi + davranış bağı
  - _do_join_project: zarf SİLİNMEZ + Mine dizini yazılır

Ağ YOK, Drive YOK, gerçek pencere YOK — sahte servis/thread ile.
"""
import json
import threading
from types import MethodType, SimpleNamespace
from unittest.mock import MagicMock, patch

import pytest

from core.drive import (
    DIZIN_MINE_ADI,
    DIZIN_SURUM,
    DIZIN_UYELER_ADI,
    DriveManager,
    dizin_girdisi_ekle,
    dizin_girdisi_olustur,
    pid_from_project_json_name,
    uyeler_dizini_olustur,
)
from share import ShareMixin


# ═══════════════════════════════════════════════════════════════════════════
# Yardımcılar
# ═══════════════════════════════════════════════════════════════════════════
def _cw():
    """core.window'ı test anında (QApp sonrası) import eder."""
    import core.window as cw
    return cw


class _SenkronThread:
    """Başlatınca hedefi hemen çalıştıran thread sahtesi (sleep/thread yasak)."""

    def __init__(self, target=None, args=(), kwargs=None, daemon=None, **_):
        self._hedef = target
        self._arg = args or ()
        self._kwarg = kwargs or {}

    def start(self):
        if self._hedef:
            self._hedef(*self._arg, **self._kwarg)

    def join(self, timeout=None):
        return None

    def is_alive(self):
        return False


def _senkron_thread_kur(monkeypatch):
    """core.window.threading.Thread → senkron sahte (diğer adlar korunur)."""
    ns = SimpleNamespace()
    for ad in dir(threading):
        if ad.startswith("__"):
            continue
        try:
            setattr(ns, ad, getattr(threading, ad))
        except Exception:
            pass
    ns.Thread = _SenkronThread
    monkeypatch.setattr(_cw(), "threading", ns)


def _sahte_servis(sayfalar, kayit=None):
    """files().list çağrılarını sırayla (pageToken dahil) karşılayan servis."""
    durum = {"i": 0}

    class _Files:
        def list(self, **kw):
            if kayit is not None:
                kayit.append(kw)
            i = durum["i"]
            durum["i"] += 1
            cevap = sayfalar[min(i, len(sayfalar) - 1)]

            class _Req:
                def execute(self):
                    if isinstance(cevap, Exception):
                        raise cevap
                    return cevap
            return _Req()

    class _Svc:
        def files(self):
            return _Files()

    return _Svc()


# ═══════════════════════════════════════════════════════════════════════════
# 1) pid_from_project_json_name — dosya adı ayrıştırma
# ═══════════════════════════════════════════════════════════════════════════
@pytest.mark.parametrize("ad,beklenen", [
    ("LM_Project_p1.json", "p1"),
    ("LM_Project_abc-123.json", "abc-123"),
    ("LM_Project_.json", None),            # pid boş
    ("LM_Project_p1.json.enc", None),      # uzantı .json değil
    ("LabMate_Mine.json", None),           # dizin dosyası asla proje değildir
    ("LabMate_Members.json", None),
    ("p1.json", None),
    ("", None),
    (None, None),
    (12345, None),
])
def test_pid_from_project_json_name(ad, beklenen):
    assert pid_from_project_json_name(ad) == beklenen


def test_dizin_dosya_adi_lm_project_ile_baslamaz():
    """Dizin adları scan_project_jsons sorgusuna girmez (çakışma yok)."""
    for ad in (DIZIN_MINE_ADI, DIZIN_UYELER_ADI):
        assert not ad.startswith("LM_Project_")
        assert pid_from_project_json_name(ad) is None


# ═══════════════════════════════════════════════════════════════════════════
# 2) dizin_girdisi_olustur / dizin_girdisi_ekle — round-trip
# ═══════════════════════════════════════════════════════════════════════════
def test_dizin_girdisi_olustur_alanlar():
    girdi = dizin_girdisi_olustur(
        {"id": "p1", "ad": "Proje", "drive_id": "f1",
         "shared_drive_folder_id": "kl1"},
        rol="owner",
    )
    assert girdi == {
        "pid": "p1", "ad": "Proje", "drive_id": "f1",
        "folder_id": "kl1", "rol": "owner",
    }
    # eksik alanlar boş dolar
    assert dizin_girdisi_olustur({"id": "p2"}) == {
        "pid": "p2", "ad": "", "drive_id": "", "folder_id": "", "rol": "",
    }
    # id yoksa None
    assert dizin_girdisi_olustur({"ad": "Ad'siz"}) is None
    assert dizin_girdisi_olustur("dict degil") is None


def test_dizin_girdisi_ekle_yeni_kayit_ve_degisiklik_yok():
    bos = {}
    yeni, degisti = dizin_girdisi_ekle(bos, dizin_girdisi_olustur(
        {"id": "p1", "ad": "P1"}, rol="member"))

    assert degisti is True
    assert yeni["surum"] == DIZIN_SURUM
    assert "guncelleme" in yeni
    assert [g["pid"] for g in yeni["projeler"]] == ["p1"]

    # aynı girdi tekrar → değişiklik yok, ikinci yazma gerekmez
    tekrar, degisti2 = dizin_girdisi_ekle(yeni, dict(yeni["projeler"][0]))
    assert degisti2 is False
    assert [g["pid"] for g in tekrar["projeler"]] == ["p1"]


def test_dizin_girdisi_ekle_saf_ve_alan_guncelleme():
    """Orijinal dict değişmez; boş değer mevcut bilgiyi silmez."""
    taban = {
        "surum": 1, "guncelleme": 1.0,
        "projeler": [{"pid": "p1", "ad": "Eski", "drive_id": "f1",
                      "folder_id": "k1", "rol": "member"}],
    }
    kopya = json.loads(json.dumps(taban))

    yeni, degisti = dizin_girdisi_ekle(taban, {
        "pid": "p1", "ad": "Yeni", "drive_id": "", "folder_id": "", "rol": "",
    })

    assert degisti is True
    assert taban == kopya, "dizin_girdisi_ekle orijinali değiştirmemeli"
    assert yeni["projeler"][0]["ad"] == "Yeni"
    # boş drive_id/folder_id mevcut değeri EZMEZ
    assert yeni["projeler"][0]["drive_id"] == "f1"
    assert yeni["projeler"][0]["folder_id"] == "k1"
    # rol boş verildi → korunur
    assert yeni["projeler"][0]["rol"] == "member"


def test_dizin_girdisi_ekle_pid_zorunlu():
    taban = {"projeler": []}
    yeni, degisti = dizin_girdisi_ekle(taban, {"ad": "pidsiz"})
    assert degisti is False
    assert yeni["projeler"] == []


def test_uyeler_dizini_olustur_govdesi():
    govde = uyeler_dizini_olustur([
        {"ad": "Ayşe", "unvan": "Dr.", "email": "a@b.c", "rol": "owner"},
        {"ad": "Ali", "unvan": "", "email": None, "rol": "member"},
        "gecersiz",
    ])
    assert govde == {"uyeler": [
        {"ad": "Ayşe", "unvan": "Dr.", "email": "a@b.c", "rol": "owner"},
        {"ad": "Ali", "unvan": "", "email": "", "rol": "member"},
    ]}
    assert set(govde["uyeler"][0]) == {"ad", "unvan", "email", "rol"}
    assert uyeler_dizini_olustur(None) == {"uyeler": []}


# ═══════════════════════════════════════════════════════════════════════════
# 3) scan_shared_with_me_project_jsons — sayfalama
# ═══════════════════════════════════════════════════════════════════════════
def test_scan_shared_with_me_sayfalama_ve_sorgu():
    dm = DriveManager()
    kayit = []
    dm.service = _sahte_servis([
        {"nextPageToken": "T1",
         "files": [{"id": "a", "name": "LM_Project_a.json",
                    "modifiedTime": "2026-01-01T00:00:00Z"}]},
        {"files": [{"id": "b", "name": "LM_Project_b.json",
                    "modifiedTime": "2026-01-02T00:00:00Z"}]},
    ], kayit=kayit)

    dosyalar = dm.scan_shared_with_me_project_jsons()

    assert [d["id"] for d in dosyalar] == ["a", "b"]
    assert len(kayit) == 2
    # ilk çağrı pageToken=None, ikinci çağrı T1 ile
    assert kayit[0]["pageToken"] is None
    assert kayit[1]["pageToken"] == "T1"
    q = kayit[0]["q"]
    assert "sharedWithMe=true" in q
    assert "LM_Project_" in q
    assert "trashed=false" in q
    assert kayit[0]["includeItemsFromAllDrives"] is True
    assert kayit[0]["supportsAllDrives"] is True
    assert "nextPageToken" in kayit[0]["fields"]


def test_scan_shared_with_me_hatada_bos_liste():
    """Timeout/hata → sonsuz döngü yok, boş liste."""
    dm = DriveManager()
    dm.service = _sahte_servis([None])  # _execute_with_timeout None dönerse
    dm._execute_with_timeout = lambda *a, **k: None
    assert dm.scan_shared_with_me_project_jsons() == []


def test_scan_shared_with_me_servis_yok():
    dm = DriveManager()
    assert dm.scan_shared_with_me_project_jsons() == []


# ═══════════════════════════════════════════════════════════════════════════
# 4) dizin_oku / dizin_yaz / dizin_guncelle
# ═══════════════════════════════════════════════════════════════════════════
def test_dizin_oku_dosya_yoksa_bos_dict():
    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "KOK"
    dm._execute_with_timeout = lambda *a, **k: {"files": []}

    assert dm.dizin_oku() == {}


def test_dizin_oku_okuma_hatada_none_clobber_korur():
    """Bağlantı hatası None → dizin_guncelle yazmaz (kayıtlar ezilmesin)."""
    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "KOK"
    dm._execute_with_timeout = lambda *a, **k: None  # timeout/hata

    assert dm.dizin_oku() is None

    dm.dizin_yaz = MagicMock()
    ok = dm.dizin_guncelle({"pid": "p1", "ad": "X", "drive_id": "f",
                            "folder_id": "", "rol": "member"})
    assert ok is False
    dm.dizin_yaz.assert_not_called()


def test_dizin_oku_icerigi_indirir():
    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "KOK"
    dm._execute_with_timeout = lambda *a, **k: {"files": [{"id": "dosya1"}]}
    dm.download_json_by_file_id = MagicMock(return_value={"projeler": []})

    veri = dm.dizin_oku()

    assert veri == {"projeler": []}
    dm.download_json_by_file_id.assert_called_once_with("dosya1")


def test_dizin_yaz_yeni_dosya_olusturur():
    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "KOK"
    dm._find_project_json_in_folder = MagicMock(return_value=None)
    dm._execute_with_timeout = MagicMock(return_value={"id": "yeni1"})
    with patch("core.drive.MediaFileUpload", return_value=MagicMock()):
        ok = dm.dizin_yaz({"projeler": []}, dosya_adi=DIZIN_MINE_ADI)

    assert ok is True
    kwargs = dm.service.files().create.call_args.kwargs
    assert kwargs["body"]["name"] == DIZIN_MINE_ADI
    assert kwargs["body"]["parents"] == ["KOK"]


def test_dizin_yaz_mevcut_dosyayi_gunceller():
    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "KOK"
    dm._find_project_json_in_folder = MagicMock(return_value="mevcut1")
    dm._execute_with_timeout = MagicMock(return_value={"id": "mevcut1"})
    with patch("core.drive.MediaFileUpload", return_value=MagicMock()):
        ok = dm.dizin_yaz({"uyeler": []}, dosya_adi=DIZIN_UYELER_ADI,
                          parent_folder_id="PAYLASILAN")

    assert ok is True
    kwargs = dm.service.files().update.call_args.kwargs
    assert kwargs["fileId"] == "mevcut1"
    dm.service.files().create.assert_not_called()
    assert dm._find_project_json_in_folder.call_args.args == (
        "PAYLASILAN", DIZIN_UYELER_ADI,
    )


def test_dizin_guncelle_guncelleme_yazdirir():
    """Mevcut dizinde pid aynıysa alan güncellenir → yazma yapılır."""
    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "KOK"
    dm.dizin_oku = MagicMock(return_value={
        "surum": 1,
        "projeler": [{"pid": "p1", "ad": "Eski", "drive_id": "f1",
                      "folder_id": "k1", "rol": "member"}],
    })
    dm.dizin_yaz = MagicMock(return_value=True)

    ok = dm.dizin_guncelle({"pid": "p1", "ad": "Yeni", "drive_id": "f2",
                            "folder_id": "k1", "rol": "member"})

    assert ok is True
    yazilan = dm.dizin_yaz.call_args.args[0]
    assert yazilan["projeler"][0]["ad"] == "Yeni"
    assert yazilan["projeler"][0]["drive_id"] == "f2"


def test_dizin_guncelle_degisiklik_yoksa_yazmaz():
    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "KOK"
    girdi = {"pid": "p1", "ad": "A", "drive_id": "f", "folder_id": "k",
             "rol": "member"}
    dm.dizin_oku = MagicMock(return_value={"surum": 1, "projeler": [girdi]})
    dm.dizin_yaz = MagicMock(return_value=True)

    ok = dm.dizin_guncelle(dict(girdi))

    assert ok is True
    dm.dizin_yaz.assert_not_called()


# ═══════════════════════════════════════════════════════════════════════════
# 5) LabMateWindow.drive_projeleri_cek — re-entrancy + davranış bağı
# ═══════════════════════════════════════════════════════════════════════════
def _pencere(api_aktif=True):
    """Gerçek drive_projeleri_cek ile hafif pencere sahtesi."""
    cw = _cw()
    w = MagicMock()
    w.ayarlar = {"drive_api_aktif": api_aktif}
    w.drive = MagicMock()
    w.drive.folder_id = "KOK"
    w.drive.service = MagicMock()
    w._drive_cek_kilit = threading.Lock()
    w.log_ekle = MagicMock()
    w._drive_cek_is = MagicMock()
    w.drive_projeleri_cek = MethodType(cw.LabMateWindow.drive_projeleri_cek, w)
    return w


def test_drive_projeleri_cek_thread_baslatir_ve_kilit_birakir(monkeypatch):
    _senkron_thread_kur(monkeypatch)
    w = _pencere()

    assert w.drive_projeleri_cek() is True

    w._drive_cek_is.assert_called_once_with()
    # kilit bırakılmış → ikinci çağrı da çalışabilir
    assert w._drive_cek_kilit.acquire(blocking=False) is True
    w._drive_cek_kilit.release()


def test_drive_projeleri_cek_eszamanli_ikinci_cagri_atlanir(monkeypatch):
    """Çalışan çekme varken ikinci çağrı thread başlatmaz (re-entrancy yok)."""
    _senkron_thread_kur(monkeypatch)
    w = _pencere()
    assert w._drive_cek_kilit.acquire(blocking=False) is True  # çalışan çağrı
    try:
        assert w.drive_projeleri_cek() is False
        w._drive_cek_is.assert_not_called()
    finally:
        w._drive_cek_kilit.release()


def test_drive_projeleri_cek_drive_kapaliyken_atlanir(monkeypatch):
    _senkron_thread_kur(monkeypatch)
    w = _pencere(api_aktif=False)

    assert w.drive_projeleri_cek() is False
    w._drive_cek_is.assert_not_called()


def test_drive_projeleri_cek_hata_sonrasi_kilit_boskalir(monkeypatch):
    """İşçi gövdesi patlasa bile kilit bırakılır — sonraki çağrı çalışır."""
    _senkron_thread_kur(monkeypatch)
    w = _pencere()
    w._drive_cek_is.side_effect = RuntimeError("patladı")

    assert w.drive_projeleri_cek() is True
    w.log_ekle.assert_called()          # hata loglandı
    assert w._drive_cek_kilit.acquire(blocking=False) is True
    w._drive_cek_kilit.release()


def test_projeler_bg_yukle_drive_projeleri_cek_cagirir(monkeypatch):
    """Davranış bağı: açılış çekmesi artık drive_projeleri_cek üzerinden."""
    cw = _cw()
    _senkron_thread_kur(monkeypatch)

    w = MagicMock()
    w.ayarlar = {"drive_api_aktif": True}
    w.projeler = {}
    w.drive = MagicMock()
    w.drive.folder_id = "KOK"        # pending-sync bekleme döngüsü hemen bitsin
    w.drive.service = MagicMock()
    w.pending_sync_queue = MagicMock()
    w.pending_sync_queue.get_all.return_value = []
    w.log_ekle = MagicMock()
    w._projeler_yuklendi = MagicMock()
    w.drive_projeleri_cek = MagicMock()
    w._projeler_bg_yukle = MethodType(cw.LabMateWindow._projeler_bg_yukle, w)

    with patch("core.window.yerel_projeleri_yukle", return_value={}):
        w._projeler_bg_yukle()

    w.drive_projeleri_cek.assert_called_once_with()
    w._projeler_yuklendi.emit.assert_called_once_with({})


# ═══════════════════════════════════════════════════════════════════════════
# 6) _drive_cek_is — 4 kaynaklı pull (kök + sfid + sharedWithMe + Mine dizini)
# ═══════════════════════════════════════════════════════════════════════════
def test_drive_cek_is_dort_kaynakli_cekme(monkeypatch):
    cw = _cw()
    _senkron_thread_kur(monkeypatch)

    indirmeler = []

    def _indir(f_id):
        indirmeler.append(f_id)
        return {
            "f3": {"id": "t_paylasilan", "ad": "Paylasilan Proje", "dosyalar": []},
            "f4": {"id": "t_dizin", "ad": "Dizin Projesi", "dosyalar": []},
        }[f_id]

    w = MagicMock()
    w.ayarlar = {"drive_api_aktif": True}
    w.projeler = {}
    w._active_pid = None
    w.web_backend = MagicMock()      # envanter tetikleyici bekleme döngüsü kırar
    w.log_ekle = MagicMock()
    w.drive = MagicMock()
    w.drive.folder_id = "KOK"
    w.drive.service = MagicMock()
    w.drive._api_lock = threading.RLock()
    # Gerçek kilit — re-entrancy korumasının gerçekten bırakıldığını doğrular
    w._drive_cek_kilit = threading.Lock()
    # Kaynak 1: kendi kökü — sharedWithMe ile AYNI dosya (dedup)
    w.drive.scan_project_jsons.return_value = [
        {"id": "f3", "name": "LM_Project_t_paylasilan.json",
         "modifiedTime": "2026-01-01T00:00:00Z"},
    ]
    # Kaynak 3: sharedWithMe — tekrar eden id + aynı pid'li ikinci dosya
    w.drive.scan_shared_with_me_project_jsons.return_value = [
        {"id": "f3", "name": "LM_Project_t_paylasilan.json",
         "modifiedTime": "2026-01-01T00:00:00Z"},
        {"id": "f3b", "name": "LM_Project_t_paylasilan.json",
         "modifiedTime": "2026-01-03T00:00:00Z"},
    ]
    # Kaynak 4: Mine dizini — YERELDE OLMAYAN proje; ad'ı diskte eskimiş,
    # drive_id üzerinden indirilip ad güncellenmeli ve dizine geri yazılmalı.
    w.drive.dizin_oku.return_value = {
        "surum": DIZIN_SURUM,
        "projeler": [
            {"pid": "t_dizin", "ad": "Eski Ad",
             "drive_id": "f4", "folder_id": "", "rol": "member"},
        ],
    }
    w.drive.download_json_by_file_id.side_effect = _indir
    w.drive.dizin_yaz = MagicMock(return_value=True)
    w.drive_projeleri_cek = MethodType(cw.LabMateWindow.drive_projeleri_cek, w)
    w._drive_cek_is = MethodType(cw.LabMateWindow._drive_cek_is, w)

    with patch("core.window.proje_yerel_kaydet") as mock_kaydet:
        assert w.drive_projeleri_cek() is True

    # indirme: f3 tekil (id tekrarı + pid tekrarı elendi), f4 dizinden geldi
    assert indirmeler == ["f3", "f4"]
    assert set(w.projeler) == {"t_paylasilan", "t_dizin"}
    assert w.projeler["t_dizin"]["drive_id"] == "f4"
    assert mock_kaydet.call_count == 2
    # pull sonrası liste yenilendi
    w._projeler_yuklendi.emit.assert_called_once_with(w.projeler)
    # dizin geri yazımı: ad "Eski Ad" → "Dizin Projesi" oldu
    w.drive.dizin_yaz.assert_called_once()
    yazilan = w.drive.dizin_yaz.call_args.args[0]
    assert yazilan["projeler"][0]["ad"] == "Dizin Projesi"
    assert yazilan["projeler"][0]["rol"] == "member"
    # kilit bırakıldı
    assert w._drive_cek_kilit.acquire(blocking=False) is True
    w._drive_cek_kilit.release()


def test_drive_cek_is_folder_id_yokken_erken_cikar(monkeypatch):
    """15 sn bekleme sonrası folder_id yoksa hiçbir çekme yapılmaz."""
    import time
    monkeypatch.setattr(time, "sleep", lambda *_: None)  # 15 sn bekleme yasak

    cw = _cw()
    _senkron_thread_kur(monkeypatch)

    w = MagicMock()
    w.ayarlar = {"drive_api_aktif": True}
    w.projeler = {}
    w.log_ekle = MagicMock()
    w.drive = MagicMock()
    w.drive.folder_id = None
    w.drive.service = MagicMock()
    w.drive.scan_project_jsons.return_value = []

    cw.LabMateWindow._drive_cek_is(w)

    w.drive.scan_project_jsons.assert_not_called()
    w._projeler_yuklendi.emit.assert_not_called()


# ═══════════════════════════════════════════════════════════════════════════
# 7) share.py — zarf korunur + katılım Mine dizinine yazılır
# ═══════════════════════════════════════════════════════════════════════════
def test_do_join_project_zarf_silinmez(monkeypatch):
    drive = MagicMock()
    drive.get_shared_project_json.return_value = (
        "LM_Project_p1.json", {"id": "p1", "ad": "P1"},
    )
    drive._execute_with_timeout.side_effect = [
        {"files": []},                   # envanter ref listesi
        {"files": [{"id": "env1"}]},     # zarf listesi
    ]

    class _SahteIndirici:
        def __init__(self, fh, request, **kw):
            self._fh = fh
            self._fh.write(json.dumps({"sarmalanan": "x"}).encode())

        def next_chunk(self):
            return None, True

    monkeypatch.setattr("googleapiclient.http.MediaIoBaseDownload", _SahteIndirici)
    with patch("encryption.EncryptionManager.unwrap_key", return_value=b"k" * 32):
        sonuc = ShareMixin._do_join_project(
            "P1::fid1::otp1", drive, MagicMock(), lambda m: None, {},
        )

    assert sonuc is not None
    drive.service.files().delete.assert_not_called()
    # PMK çözüldü ve zarf korundu (silme çağrısı yok)
    assert sonuc["shared_drive_folder_id"] == "fid1"


def test_do_join_project_mine_dizinine_yazar():
    drive = MagicMock()
    drive.get_shared_project_json.return_value = (
        "LM_Project_p9.json", {"id": "p9", "ad": "Katilin Projesi"},
    )
    drive._execute_with_timeout.side_effect = [{"files": []}, {"files": []}]

    sonuc = ShareMixin._do_join_project(
        "P9::fid9::otp9", drive, None, lambda m: None, {},
    )

    assert sonuc is not None
    drive.dizin_guncelle.assert_called_once()
    girdi = drive.dizin_guncelle.call_args.args[0]
    assert girdi["pid"] == "p9"
    assert girdi["rol"] == "member"
    assert girdi["folder_id"] == "fid9"


def test_do_join_project_zarf_yokken_katilim_surer():
    """Zarf listesi boşken NameError yok; katılım JSON indirmeyle tamamlanır."""
    drive = MagicMock()
    drive.get_shared_project_json.return_value = (
        "LM_Project_p8.json", {"id": "p8", "ad": "Zarfsiz"},
    )
    drive._execute_with_timeout.side_effect = [{"files": []}, {"files": []}]

    sonuc = ShareMixin._do_join_project(
        "P8::fid8::otp8", drive, None, lambda m: None, {},
    )

    assert sonuc is not None
    assert sonuc["id"] == "p8"
    drive.service.files().delete.assert_not_called()
