# -*- coding: utf-8 -*-
"""P1-1 + P1-6 — dizin yazma kaybı (lost update) regresyon testleri.

* **P1-1** ``DriveManager.dizin_guncelle`` ve ``_drive_cek_is`` geri-yazımı
  artık ``_api_lock → _dizin_kilit`` sırasıyla **oku-birleştir-yaz** yapar.
  Kilit olmadan iki yazar eşzamanlı okursa birinin taze kaydı ezilir.
* **P1-6** ``LabMate_Members.json`` koşulsuz ``dizin_yaz`` ile değil,
  ``dizin_uyeleri_guncelle`` / ``uyeler_dizini_birlestir`` ile **union**
  birleştirilir; uzakta olan üye silinmez, yazma gereksizse atlanır.

Davranış testi: kaynak-metin okumaz, üretimi (uzak json içeriği / kilit
altında olduğu / yazma çağrı sayısı) gözlemler.
"""
import json
import threading
import time
from types import MethodType, SimpleNamespace
from unittest.mock import MagicMock, patch

from core import drive as drive_mod
from core.drive import (
    DIZIN_SURUM,
    DriveManager,
    dizin_girdisi_olustur,
    uyeler_dizini_birlestir,
    uyeler_dizini_olustur,
)


def _saf_dm():
    dm = DriveManager()
    dm.service = MagicMock()
    dm.folder_id = "KOK"
    return dm


# ═══════════════════════════════════════════════════════════════════════════
# P1-1 — kilitli oku-birleştir-yaz
# ═══════════════════════════════════════════════════════════════════════════
def test_dizin_guncelle_yazarken_iki_kilit_de_tutuluyor():
    """``dizin_guncelle`` kritik bölümündeyken ``_api_lock`` + ``_dizin_kilit``."""
    dm = _saf_dm()
    dm.dizin_oku = MagicMock(return_value={"surum": 1, "projeler": []})
    durum = {}

    def _yaz(*args, **kwargs):
        durum["dizin_kilit"] = drive_mod._dizin_kilit.locked()
        durum["api_kilit"] = dm._api_lock._is_owned()
        return True

    dm.dizin_yaz = _yaz
    girdi = dizin_girdisi_olustur({"id": "p1", "ad": "Proje"}, rol="member")

    assert dm.dizin_guncelle(girdi) is True
    assert durum == {"dizin_kilit": True, "api_kilit": True}


def test_eszamanli_dizin_guncelle_kritik_bolunmez():
    """İki thread eşzamanlı güncellerse kritik bölüm ATILMAZ (atomic oku-yaz).

    Kilit olmasa ``oku → (araya girme) → yaz`` iki thread'te çakışır ve
    ``olaylar`` dizisi T1/T2 arasında gidip gelirdi.
    """
    dm = _saf_dm()
    olaylar = []
    uzak = {"surum": 1, "projeler": []}
    uzak_kilit = threading.Lock()

    def _oku(*args, **kwargs):
        tid = threading.get_ident()
        olaylar.append((tid, "oku-bas"))
        time.sleep(0.02)
        with uzak_kilit:
            veri = json.loads(json.dumps(uzak))
        olaylar.append((tid, "oku-son"))
        return veri

    def _yaz(govde, *args, **kwargs):
        tid = threading.get_ident()
        olaylar.append((tid, "yaz-bas"))
        time.sleep(0.02)
        with uzak_kilit:
            uzak.clear()
            uzak.update(json.loads(json.dumps(govde)))
        olaylar.append((tid, "yaz-son"))
        return True

    dm.dizin_oku = _oku
    dm.dizin_yaz = _yaz

    girdi_a = dizin_girdisi_olustur({"id": "pa", "ad": "A"}, rol="member")
    girdi_b = dizin_girdisi_olustur({"id": "pb", "ad": "B"}, rol="member")

    t1 = threading.Thread(target=dm.dizin_guncelle, args=(girdi_a,))
    t2 = threading.Thread(target=dm.dizin_guncelle, args=(girdi_b,))
    t1.start(); t2.start()
    t1.join(10); t2.join(10)
    assert not t1.is_alive() and not t2.is_alive(), "dizin_guncelle kilitlendi"
    assert len(olaylar) == 8, olaylar

    # Kritik bölüm tek parça: en fazla TEK thread geçişi olabilir.
    tidler = [tid for tid, _ in olaylar]
    gecis = sum(1 for a, b in zip(tidler, tidler[1:]) if a != b)
    assert gecis <= 1, f"kritik bölüm bölündü: {olaylar}"

    # Sonuç: iki kayıp da uzakta duruyor (lost update yok).
    assert {p.get("pid") for p in uzak.get("projeler") or []} == {"pa", "pb"}


def test_dizin_guncelle_okuma_basarisizsa_yazmaz():
    """Uzak okuma ``None`` → yazma yok (yarım dizin yazıp diğerini silmez)."""
    dm = _saf_dm()
    dm.dizin_oku = MagicMock(return_value=None)
    dm.dizin_yaz = MagicMock()

    girdi = dizin_girdisi_olustur({"id": "p1", "ad": "Proje"}, rol="member")
    assert dm.dizin_guncelle(girdi) is False
    dm.dizin_yaz.assert_not_called()


def test_dizin_oku_coplarda_en_yeniyi_secer():
    """Aynı adla birden fazla dosya → ``modifiedTime`` en yeni olan seçilir."""
    dm = _saf_dm()
    dm._execute_with_timeout = MagicMock(return_value={
        "files": [
            {"id": "eski", "modifiedTime": "2026-01-01T00:00:00Z"},
            {"id": "yeni", "modifiedTime": "2026-06-01T00:00:00Z"},
        ],
    })
    dm.download_json_by_file_id = MagicMock(
        return_value={"surum": 1, "projeler": [{"id": "p1"}]}
    )
    loglar = []
    dm._log = loglar.append

    veri = dm.dizin_oku()

    assert veri["projeler"][0]["id"] == "p1"
    dm.download_json_by_file_id.assert_called_once_with("yeni")
    assert any("carpti" in m for m in loglar), loglar
    # Sorgu da en yeniyi getirecek şekilde sıralı istenir.
    _, kwargs = dm.service.files().list.call_args
    assert kwargs.get("orderBy") == "modifiedTime desc"


# ═══════════════════════════════════════════════════════════════════════════
# P1-6 — Members union
# ═══════════════════════════════════════════════════════════════════════════
def test_uyeler_dizini_birlestir_uzaktaki_uyeyi_silmez():
    uzak = uyeler_dizini_olustur([{"ad": "Ali", "email": "ali@x.com"}])
    biz = uyeler_dizini_olustur([{"ad": "Ayse", "email": "ayse@x.com"}])

    govde, fark = uyeler_dizini_birlestir(uzak, biz)

    assert fark is True
    assert {u["email"] for u in govde["uyeler"]} == {"ali@x.com", "ayse@x.com"}


def test_uyeler_dizini_birlestir_email_kucuk_buyuk_duyarsiz():
    """Eşleşme büyük/küçük harf duyarsız yapılır; tekrar ekleme olmaz.

    Boş alan (``rol``) yeniden doldurulur, DOLU alanlar (``email``) silinmez.
    """
    uzak = {"uyeler": [{"ad": "Ali", "email": "ali@x.com",
                        "unvan": "", "rol": ""}]}
    biz = uyeler_dizini_olustur([{"ad": "Ali", "email": "ALI@x.com",
                                  "rol": "owner"}])

    govde, fark = uyeler_dizini_birlestir(uzak, biz)

    assert fark is True
    assert len(govde["uyeler"]) == 1, govde          # tekrar yok
    assert govde["uyeler"][0]["rol"] == "owner"      # boş alan doldu
    assert govde["uyeler"][0]["email"] == "ali@x.com"  # dolu alan ezilmedi


def test_uyeler_dizini_birlestir_degisiklik_yoksa_fark_false():
    uzak = uyeler_dizini_olustur([{"ad": "Ali", "email": "ali@x.com"}])
    govde, fark = uyeler_dizini_birlestir(uzak, dict(uzak))

    assert fark is False
    assert govde["uyeler"] == uzak["uyeler"]


def test_dizin_uyeleri_guncelle_uzagin_uzerine_yazmaz():
    """Uzakta olan üye korunur; yazılan payload union'dır (ezme yok)."""
    dm = _saf_dm()
    uzak = uyeler_dizini_olustur([{"ad": "Uzak", "email": "uzak@x.com"}])
    dm.dizin_oku = MagicMock(return_value=json.loads(json.dumps(uzak)))
    yazilan = {}

    def _yaz(govde, *args, **kwargs):
        yazilan.update(json.loads(json.dumps(govde)))
        return True

    dm.dizin_yaz = _yaz
    bizim = [{"ad": "Yerel", "email": "yerel@x.com"}]

    assert dm.dizin_uyeleri_guncelle(bizim, "FID") is True
    dm.dizin_oku.assert_called_once_with(drive_mod.DIZIN_UYELER_ADI, "FID")
    assert {u["email"] for u in yazilan["uyeler"]} == {"uzak@x.com", "yerel@x.com"}


def test_dizin_uyeleri_guncelle_degisiklik_yoksa_yazmaz():
    dm = _saf_dm()
    uyeler = [{"ad": "Ali", "email": "ali@x.com"}]
    uzak = uyeler_dizini_olustur(uyeler)
    dm.dizin_oku = MagicMock(return_value=json.loads(json.dumps(uzak)))
    dm.dizin_yaz = MagicMock()

    assert dm.dizin_uyeleri_guncelle(uyeler, "FID") is True
    dm.dizin_yaz.assert_not_called()


def test_dizin_uyeleri_guncelle_okuma_basarisizsa_yazmaz():
    """Uzak okuma ``None`` (bağlantı/izin hatası) → koşulsuz ezmek yok."""
    dm = _saf_dm()
    dm.dizin_oku = MagicMock(return_value=None)
    dm.dizin_yaz = MagicMock()

    assert dm.dizin_uyeleri_guncelle([{"ad": "Ali"}], "FID") is False
    dm.dizin_yaz.assert_not_called()


# ═══════════════════════════════════════════════════════════════════════════
# P1-1 — `_drive_cek_is` geri yazımı UZAK dizini yeniden okur
# ═══════════════════════════════════════════════════════════════════════════
class _SenkronThread:
    """Başlatınca hedefi hemen çalıştıran thread sahtesi."""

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
    import core.window as cw
    ns = SimpleNamespace()
    for ad in dir(threading):
        if ad.startswith("__"):
            continue
        try:
            setattr(ns, ad, getattr(threading, ad))
        except Exception:
            pass
    ns.Thread = _SenkronThread
    monkeypatch.setattr(cw, "threading", ns)


def _cek_is_penceresi(dizin_oku_sonuclari, download=None):
    """``drive_projeleri_cek`` + ``_drive_cek_is`` için sahte pencere kurar.

    ``dizin_oku`` sırayla çağrılmak üzere ``side_effect`` listesi alır:
    [0] kaynak-4 okuması, [1] geri-yazım okuması.
    """
    import core.window as cw

    w = MagicMock()
    w.ayarlar = {"drive_api_aktif": True}
    w.projeler = {}
    w._active_pid = None
    w.web_backend = MagicMock()      # envanter bekleme döngüsünü kırar
    w.log_ekle = MagicMock()
    w.drive = MagicMock()
    w.drive.folder_id = "KOK"
    w.drive.service = MagicMock()
    w.drive._api_lock = threading.RLock()
    w._drive_cek_kilit = threading.Lock()
    w.drive.scan_project_jsons.return_value = []
    w.drive.scan_shared_with_me_project_jsons.return_value = []
    w.drive.dizin_oku = MagicMock(side_effect=list(dizin_oku_sonuclari))
    w.drive.dizin_yaz = MagicMock(return_value=True)
    w.drive.download_json_by_file_id = MagicMock(
        side_effect=download or (lambda fid: {
            "id": "t_dizin", "ad": "Dizin Projesi", "dosyalar": []})
    )
    w.drive_projeleri_cek = MethodType(cw.LabMateWindow.drive_projeleri_cek, w)
    w._drive_cek_is = MethodType(cw.LabMateWindow._drive_cek_is, w)
    return w


_ESKI_SNAPSHOT = {
    "surum": DIZIN_SURUM,
    "projeler": [
        {"pid": "t_dizin", "ad": "Eski Ad", "drive_id": "f4",
         "folder_id": "", "rol": "member"},
    ],
}


def _calistir(monkeypatch, dizin_oku_sonuclari):
    _senkron_thread_kur(monkeypatch)
    w = _cek_is_penceresi(dizin_oku_sonuclari)
    with patch("core.window.yerel_projeleri_yukle", return_value={}), \
         patch("core.window.proje_yerel_kaydet"):
        assert w.drive_projeleri_cek() is True
    return w


def test_drive_cek_is_geri_yazimi_uzagi_yeniden_okur(monkeypatch):
    """Geri yazım eski snapshot'ı değil, UZAKTAKİ TAZE İÇERİĞİ birleştirir.

    Eski davranış snapshot'ı doğrudan geri yazıyordu → bu arada başka bir
    yazarın (makinenin/katılım worker'ının) eklediği kayıt EZİLİYORDU.
    """
    taze_uzak = {
        "surum": DIZIN_SURUM,
        "projeler": [
            {"pid": "baska_makine", "ad": "Baska Makine", "drive_id": "f9",
             "folder_id": "", "rol": "owner"},
        ],
    }
    w = _calistir(monkeypatch, [_ESKI_SNAPSHOT, taze_uzak])

    assert w.drive.dizin_oku.call_count == 2, "geri yazım uzagi yeniden okumali"
    w.drive.dizin_yaz.assert_called_once()
    yazilan = w.drive.dizin_yaz.call_args.args[0]
    pidler = {g.get("pid") for g in yazilan["projeler"]}

    # başkasının eklediği kayıt EZİLMEDİ (union)
    assert "baska_makine" in pidler, yazilan
    # bizim düzelttiğimiz ad da yerinde
    bizim = next(g for g in yazilan["projeler"] if g.get("pid") == "t_dizin")
    assert bizim["ad"] == "Dizin Projesi"


def test_drive_cek_is_geri_yaziminda_okuma_basarisizsa_yazmaz(monkeypatch):
    """İkinci (taze) okuma başarısız → ``None`` → koşulsuz ezme yok."""
    w = _calistir(monkeypatch, [_ESKI_SNAPSHOT, None])

    w.drive.dizin_yaz.assert_not_called()
    mesajlar = [c.args[0] for c in w.log_ekle.call_args_list]
    assert any("okunamadı" in m for m in mesajlar), mesajlar
    # yazma denenmedi → "yazılamadı" logu da OLAMAZ
    assert not any("yazılamadı" in m for m in mesajlar), mesajlar


def test_drive_cek_is_fark_yoksa_geri_yazim_yapmaz(monkeypatch):
    """Uzak zaten güncelse (başkası düzeltmiş) gereksiz yazma yapılmaz."""
    guncel_uzak = {
        "surum": DIZIN_SURUM,
        "projeler": [
            {"pid": "t_dizin", "ad": "Dizin Projesi", "drive_id": "f4",
             "folder_id": "", "rol": "member"},
        ],
    }
    w = _calistir(monkeypatch, [_ESKI_SNAPSHOT, guncel_uzak])

    w.drive.dizin_yaz.assert_not_called()


# ═══════════════════════════════════════════════════════════════════════════
# P0-1 — dizin kilit bekleme SINIRLI (sonsuz bloklanma yok)
# ═══════════════════════════════════════════════════════════════════════════
def test_dizin_kilidi_bekleme_sinirli_ve_kilit_birakilir(monkeypatch):
    """``_dizin_kilit`` birisi tarafından uzun tutulursa iş sonsuz beklemez."""
    dm = _saf_dm()
    monkeypatch.setattr(drive_mod, "DIZIN_KILIT_BEKLEME", 0.15)
    dm.dizin_oku = MagicMock()
    dm.dizin_yaz = MagicMock()
    loglar = []
    dm._log = loglar.append

    drive_mod._dizin_kilit.acquire()
    try:
        bas = time.monotonic()
        sonuc = dm.dizin_guncelle(
            dizin_girdisi_olustur({"id": "p1", "ad": "Proje"}, rol="member"))
        gecen = time.monotonic() - bas
    finally:
        drive_mod._dizin_kilit.release()

    assert sonuc is False, "kilit alinamadiysa is calismamali"
    assert gecen < 2.0, f"bekleme sinirli degil: {gecen:.2f}s"
    # kritik bölüm hiç başlamadı → uzak okuma/yazma yok (ezme riski yok)
    dm.dizin_oku.assert_not_called()
    dm.dizin_yaz.assert_not_called()
    assert any("kilit bekleme zaman asimi" in m for m in loglar), loglar

    # kilit + _api_lock bırakıldı → sonraki çağrı çalışabilir
    assert drive_mod._dizin_kilit.acquire(blocking=False) is True
    drive_mod._dizin_kilit.release()
    assert dm._api_lock.acquire(blocking=False) is True
    dm._api_lock.release()

    # ve kilit gelince normal yol yeniden çalışır
    dm.dizin_oku = MagicMock(return_value={"surum": 1, "projeler": []})
    dm.dizin_yaz = MagicMock(return_value=True)
    assert dm.dizin_guncelle(
        dizin_girdisi_olustur({"id": "p1", "ad": "Proje"}, rol="member")) is True
    dm.dizin_yaz.assert_called_once()


def test_dizin_uyeleri_kilit_zaman_asiminda_yazmaz(monkeypatch):
    dm = _saf_dm()
    monkeypatch.setattr(drive_mod, "DIZIN_KILIT_BEKLEME", 0.15)
    dm.dizin_oku = MagicMock()
    dm.dizin_yaz = MagicMock()
    loglar = []
    dm._log = loglar.append

    drive_mod._dizin_kilit.acquire()
    try:
        sonuc = dm.dizin_uyeleri_guncelle([{"ad": "Ali"}], "FID")
    finally:
        drive_mod._dizin_kilit.release()

    assert sonuc is False
    dm.dizin_yaz.assert_not_called()
    assert any("kilit bekleme zaman asimi" in m for m in loglar), loglar
