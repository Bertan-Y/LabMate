# -*- coding: utf-8 -*-
"""P1-3 — diyalog watchdog ZAMAN AŞIMI izi.

``_guvenli_bekle`` süresi dolduğunda varsayılan cevaba (Hayır / Ok / boş)
düşülüyor ama bu hiçbir yere yazılmıyordu: kullanıcı "Hayır" dediğinde bunun
gerçek bir tercih mi yoksa sessiz bir zaman aşımı mı olduğu anlaşılamıyordu.

Artık ``_zaman_asimi_izi`` ``PENDING_ALERTS`` kaydını ``pop`` ederken
``timed_out`` varsa ``log_ekle`` (yoksa ``print``) kanalına açıklayıcı mesaj
yazar. Davranış testi: kaynak-metin okumaz, log içeriğini gözlemler.
"""
import re

from PyQt5.QtCore import QTimer
from PyQt5.QtWidgets import QApplication, QMessageBox

from core import dialogs_common as dc


# ── Sahteler ────────────────────────────────────────────────────────────────
class _SahteSayfa:
    """JS'e cevap VERMEYEN sayfa → watchdog senaryosu."""

    def __init__(self):
        self.js = []

    def runJavaScript(self, js, *args):
        self.js.append(js)


class _CevapliSayfa:
    """JS cevabını anında döndüren sayfa → normal yol."""

    def __init__(self, cevap=True):
        self.cevap = cevap
        self.js = []

    def runJavaScript(self, js, *args):
        self.js.append(js)
        m = re.search(r"handlePyAlert\('([^']+)'", js)
        if not m:
            return
        alert_id = m.group(1)

        def _ver():
            kayit = dc.PENDING_ALERTS.get(alert_id)
            if kayit is None:
                return
            kayit["response"] = self.cevap
            kayit["loop"].quit()

        QTimer.singleShot(0, _ver)


class _SahteGorunum:
    def __init__(self, sayfa):
        self._sayfa = sayfa

    def page(self):
        return self._sayfa


class _Pencere:
    """``web_view`` (JS yolu) + ``log_ekle`` (log kanalı) olan sahte pencere."""

    def __init__(self, sayfa):
        self.web_view = _SahteGorunum(sayfa)
        self.kayitlar = []

    def log_ekle(self, mesaj):
        self.kayitlar.append(str(mesaj))


class _AktifPencere:
    def __init__(self, pencere):
        self._pencere = pencere

    def __enter__(self):
        self._orijinal = QApplication.activeWindow
        QApplication.activeWindow = staticmethod(lambda: self._pencere)
        return self

    def __exit__(self, *exc):
        QApplication.activeWindow = staticmethod(self._orijinal)
        return False


def _alert_id_js(sayfa):
    m = re.search(r"handlePyAlert\('([^']+)'", sayfa.js[0])
    assert m, sayfa.js
    return m.group(1)


# ── Zaman aşımı → log ───────────────────────────────────────────────────────
def test_question_zaman_asiminda_aciklayici_log_birakir(monkeypatch):
    monkeypatch.setattr(dc, "ALERT_LOOP_TIMEOUT_MS", 60)
    sayfa = _SahteSayfa()
    pencere = _Pencere(sayfa)

    with _AktifPencere(pencere):
        sonuc = dc.ModernMessageBox.question(None, "Silinsin mi?",
                                             "Bu proje silinecek.")

    assert sonuc == QMessageBox.No, "varsayilan cevap korunmali"
    assert pencere.kayitlar, "zaman asimi hic loglanmadi"
    mesaj = pencere.kayitlar[0]
    assert "Silinsin mi?" in mesaj          # hangi diyalog?
    assert "Zaman asimi" in mesaj           # ne oldu?
    assert "varsayilan" in mesaj            # ne cevaplandi?
    # kayit pop edildi → sızıntı yok
    assert _alert_id_js(sayfa) not in dc.PENDING_ALERTS


def test_question_normal_cevapta_log_yazmaz(monkeypatch):
    """Cevap normal yoldan gelirse ek log yazılmaz (gereksiz gürültü yok)."""
    monkeypatch.setattr(dc, "ALERT_LOOP_TIMEOUT_MS", 5000)
    sayfa = _CevapliSayfa(cevap=True)
    pencere = _Pencere(sayfa)

    with _AktifPencere(pencere):
        sonuc = dc.ModernMessageBox.question(None, "Silinsin mi?",
                                             "Bu proje silinecek.")

    assert sonuc == QMessageBox.Yes
    assert pencere.kayitlar == []


def test_information_zaman_asiminda_log_birakir(monkeypatch):
    monkeypatch.setattr(dc, "ALERT_LOOP_TIMEOUT_MS", 60)
    sayfa = _SahteSayfa()
    pencere = _Pencere(sayfa)

    with _AktifPencere(pencere):
        sonuc = dc.ModernMessageBox.information(None, "Drive Baglantisi",
                                                "Bilgilendirme")

    assert sonuc == dc.ModernMessageBox.Ok, "varsayilan cevap korunmali"
    assert pencere.kayitlar, "zaman asimi hic loglanmadi"
    assert "Drive Baglantisi" in pencere.kayitlar[0]
    assert "Zaman asimi" in pencere.kayitlar[0]


def test_get_text_zaman_asiminda_bos_cevap_ve_log(monkeypatch):
    monkeypatch.setattr(dc, "ALERT_LOOP_TIMEOUT_MS", 60)
    sayfa = _SahteSayfa()
    pencere = _Pencere(sayfa)

    with _AktifPencere(pencere):
        metin, kabul = dc.ModernInputDialog.getText(None, "Proje Adi",
                                                    "Ad girin")

    assert (metin, kabul) == ("", False), "varsayilan cevap korunmali"
    assert pencere.kayitlar, "zaman asimi hic loglanmadi"
    assert "Proje Adi" in pencere.kayitlar[0]
    assert "Zaman asimi" in pencere.kayitlar[0]


def test_zaman_asimi_izi_log_kanali_yoksa_konsola_duser(capsys, monkeypatch):
    """``log_ekle`` olmayan pencere → ``print`` (test asla sessiz kalmaz)."""
    class _Logsuz:
        web_view = None

    kayit = {"timed_out": True, "response": False}
    monkeypatch.setitem(dc.PENDING_ALERTS, "zaman-asimi-iz", kayit)

    with _AktifPencere(_Logsuz()):
        son = dc._zaman_asimi_izi("zaman-asimi-iz", "Test Basligi")

    assert son == kayit
    cikti = capsys.readouterr().out
    assert "Zaman asimi" in cikti and "Test Basligi" in cikti


def test_zaman_asimi_olmayan_kayit_log_yazmaz(capsys):
    """Normal kapanan diyalog için tek bir bayt bile yazılmaz."""
    kayit = {"response": True}
    dc.PENDING_ALERTS["normal-kayit"] = kayit
    son = dc._zaman_asimi_izi("normal-kayit", "Normal")

    assert son == kayit
    assert capsys.readouterr().out == ""
