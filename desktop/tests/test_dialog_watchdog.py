# -*- coding: utf-8 -*-
"""Donma düzeltmeleri: event-loop watchdog + JS diyalog override + NoContextMenu.

Kapsanan değişiklikler:
  D1  core/dialogs_common.py — ``_guvenli_bekle()`` watchdog'i
      (``ALERT_LOOP_TIMEOUT_MS``): JS cevabı hiç gelmezse ``loop.exec_()``
      sonsuza dönemez → WebChannel tıkanması / kalıcı donma önlenir.
  D3b core/boot.py — ``javaScriptAlert`` / ``javaScriptConfirm`` /
      ``javaScriptPrompt`` savunmacı override'ları (PyQt5 5.15.10 imzası ile).
  D4  Qt native sağ-tık menüsü: ``Qt.NoContextMenu`` politikası
      (core/window.py `_lazy_load_webengine` + core/boot.py `__init__`).

Not: Qt 5.15'te ``QWebEnginePage`` bir QObject'tir ve ``contextMenuEvent``
virtual'ine SAHİP DEĞİLDİR; menü kararını ``QWebEnginePagePrivate::
contextMenuRequested`` sayfanın bağlı olduğu **view'ın** `contextMenuPolicy`'sine
göre verir (kaynak: qtwebengine 5.15 `qwebenginepage.cpp`). Bu yüzden engel
view politikasında kurulur; sayfa `__init__`'i parent view'ın politasını da
kapatır.
"""
import inspect
import json
import re
import time

import pytest
from PyQt5.QtCore import QEventLoop, Qt, QTimer, QUrl
from PyQt5.QtWidgets import QApplication, QMessageBox

from core import dialogs_common as dc
from core.boot import FilteredWebEnginePage

# ── Yardımcılar ──────────────────────────────────────────────────────────────


class _WebGorunumluPencere:
    """``hasattr(pencere, 'web_view')`` kontrolünü karşılayan sahte pencere."""

    def __init__(self, gorunum):
        self.web_view = gorunum


class _SahteSayfa:
    """Yalnızca ``runJavaScript`` çağıran sahte WebEngine sayfası.

    JS'e cevap ASLA dönmez → watchdog senaryosunu taklit eder.
    """

    def __init__(self):
        self.js = []

    def runJavaScript(self, js, *args):
        self.js.append(js)


class _SahteGorunum:
    def __init__(self):
        self._sayfa = _SahteSayfa()

    def page(self):
        return self._sayfa


def _aktif_pencereyi_degistir(pencere):
    """``QApplication.activeWindow()`` sonucunu test boyunca değiştirir.

    offscreen platformda gerçek ``activeWindow()`` None döndürdüğü için
    ModernMessageBox sınıf metotlarının JS yolunu (web_view) seçmesi ancak bu
    şekilde sağlanabilir. ``staticmethod`` ile sarılarak sınıf/örnek erişimi
    bozulmadan geri alınır.
    """
    class _Degistirici:
        def __enter__(self):
            self._orijinal = QApplication.activeWindow
            QApplication.activeWindow = staticmethod(lambda: pencere)
            return self

        def __exit__(self, *exc):
            QApplication.activeWindow = staticmethod(self._orijinal)
            return False

    return _Degistirici()


def _temizle(*nesneler):
    """WebEngine nesnelerini anında yok eder.

    Sayfalar süreç sonuna kadar yaşarsa ``QWebEngineProfile`` kapanışında
    "Release of profile requested but WebEnginePage still not deleted" uyarısı
    basılır; bu yüzden her test kendi nesnesini temizler.
    """
    from PyQt5 import sip

    for nesne in nesneler:
        if nesne is None:
            continue
        try:
            sip.delete(nesne)
        except (RuntimeError, TypeError):
            pass


def _mesaj_kutusu_siniifi(sonuc, kayit=None):
    """``ModernMessageBox`` taklidi — modal açmadan sabit cevap üretir."""
    class _Kutu:
        Yes = 1
        No = 2
        Ok = 4

        def __init__(self, parent=None, title="", text="", msg_type="info",
                     buttons=4):
            self.result_btn = sonuc
            if kayit is not None:
                kayit.append({"title": title, "text": text,
                              "msg_type": msg_type, "buttons": buttons})

        def exec_(self):
            return None

    return _Kutu


def _giris_kutusu_siniifi(kabul, metin, kayit=None):
    """``ModernInputDialog`` taklidi — modal açmadan sabit giriş üretir."""
    class _Kutu:
        def __init__(self, parent=None, title="", text="", placeholder="",
                     default_text=""):
            self.is_accepted = kabul
            self.input_text = metin
            if kayit is not None:
                kayit.append({"title": title, "text": text,
                              "placeholder": placeholder,
                              "default_text": default_text})

        def exec_(self):
            return None

    return _Kutu


# ── D1: watchdog ─────────────────────────────────────────────────────────────


def test_watchdog_kisa_timeout_donguyu_kapatir(monkeypatch):
    """JS cevabı hiç gelmezse döngü süre sonunda kapanır (sonsuz donma yok)."""
    monkeypatch.setattr(dc, "ALERT_LOOP_TIMEOUT_MS", 60)

    dongu = QEventLoop()
    alert_id = "watchdog-1"
    dc.PENDING_ALERTS[alert_id] = {"loop": dongu, "response": False}
    # Güvenlik ağı: watchdog bozulursa test asansörde kalmasın
    QTimer.singleShot(3000, dongu.quit)

    bas = time.monotonic()
    dc._guvenli_bekle(dongu, alert_id)
    gecen = time.monotonic() - bas

    assert 0.03 <= gecen < 2.5, f"watchdog beklenen aralıkta dönmedi: {gecen:.2f}s"
    kayit = dc.PENDING_ALERTS.pop(alert_id)
    assert kayit["timed_out"] is True
    assert kayit["response"] is False  # question için varsayılan: Hayır


def test_watchdog_normal_cevap_zaman_asimi_isaretlemez(monkeypatch):
    """Cevap watchdog süresinden önce gelirse döngü normal kapanır."""
    monkeypatch.setattr(dc, "ALERT_LOOP_TIMEOUT_MS", 5000)

    dongu = QEventLoop()
    alert_id = "watchdog-2"
    dc.PENDING_ALERTS[alert_id] = {"loop": dongu, "response": False}
    QTimer.singleShot(3000, dongu.quit)  # güvenlik ağı

    def cevap_ver():
        dc.PENDING_ALERTS[alert_id]["response"] = True
        dongu.quit()

    QTimer.singleShot(20, cevap_ver)  # "JS alert_response"

    dc._guvenli_bekle(dongu, alert_id)

    kayit = dc.PENDING_ALERTS.pop(alert_id)
    assert kayit.get("timed_out") is None  # timeout işareti KONMADI
    assert kayit["response"] is True


def test_question_cevap_gelmezse_varsayilan_hayir(monkeypatch):
    """ModernMessageBox.question → JS cevabı yoksa varsayılan Hayır + temizlik."""
    monkeypatch.setattr(dc, "ALERT_LOOP_TIMEOUT_MS", 60)
    gorunum = _SahteGorunum()

    with _aktif_pencereyi_degistir(_WebGorunumluPencere(gorunum)):
        bas = time.monotonic()
        sonuc = dc.ModernMessageBox.question(None, "Silinsin mi?", "Emin misiniz?")
        gecen = time.monotonic() - bas

    assert sonuc == QMessageBox.No
    assert gecen < 2.5, f"question donması çözülmedi: {gecen:.2f}s"
    assert dc.PENDING_ALERTS == {}  # kayıt temizlendi (geç cevap için pop)
    assert len(gorunum._sayfa.js) == 1
    assert "handlePyAlert" in gorunum._sayfa.js[0]


def test_gec_gelen_alert_response_zararsiz(monkeypatch):
    """Zaman aşımı sonrası pop edilen id'ye gelen geç cevap no-op'tur."""
    from core.backend_web import WebBackend

    monkeypatch.setattr(dc, "ALERT_LOOP_TIMEOUT_MS", 60)
    gorunum = _SahteGorunum()

    with _aktif_pencereyi_degistir(_WebGorunumluPencere(gorunum)):
        sonuc = dc.ModernMessageBox.information(None, "Bilgi", "İşlem bitti")

    assert sonuc == dc.ModernMessageBox.Ok
    assert dc.PENDING_ALERTS == {}

    eslesme = re.search(r"handlePyAlert\('([^']+)'", gorunum._sayfa.js[0])
    assert eslesme, "alert_id JS çağrısında yok"
    gec_id = eslesme.group(1)

    # Geç cevap: slot id'yi bulamaz → hata/freeze üretmez
    WebBackend.alert_response(None, gec_id, True)
    assert dc.PENDING_ALERTS == {}


def test_get_text_cevap_gelmezse_iptal_doner(monkeypatch):
    """ModernInputDialog.getText zaman aşımında ('', False) ile döner."""
    monkeypatch.setattr(dc, "ALERT_LOOP_TIMEOUT_MS", 60)
    gorunum = _SahteGorunum()

    with _aktif_pencereyi_degistir(_WebGorunumluPencere(gorunum)):
        bas = time.monotonic()
        metin, kabul = dc.ModernInputDialog.getText(
            None, "Giriş", "Değer giriniz", "", "varsayilan"
        )
        gecen = time.monotonic() - bas

    assert (metin, kabul) == ("", False)
    assert gecen < 2.5, f"getText donması çözülmedi: {gecen:.2f}s"
    assert dc.PENDING_ALERTS == {}
    assert "showCustomInput" in gorunum._sayfa.js[0]


# ── D3-b: JS diyalog override ────────────────────────────────────────────────


def test_js_dialog_override_imzalari_pyqt5_ile_uyumlu():
    """Override'lar PyQt5 5.15 dispatch'inin beklediği imzayla tanımlı.

    PyQt5'te ``javaScriptPrompt``'un C++ ``QString* result`` çıktısı Python'a
    GEÇMEZ; ``(bool, str)`` dönüşü olarak sunulur (``help(QWebEnginePage
    .javaScriptPrompt)`` ile doğrulanmış imza).
    """
    assert list(inspect.signature(
        FilteredWebEnginePage.javaScriptAlert).parameters
    ) == ["self", "securityOrigin", "msg"]
    assert list(inspect.signature(
        FilteredWebEnginePage.javaScriptConfirm).parameters
    ) == ["self", "securityOrigin", "msg"]
    assert list(inspect.signature(
        FilteredWebEnginePage.javaScriptPrompt).parameters
    ) == ["self", "securityOrigin", "msg", "defaultValue"]

    # Bilinçli olarak EK parametre (result/frame) yok — PyQt5 5.15.10'da hata verir
    assert "result" not in inspect.signature(
        FilteredWebEnginePage.javaScriptPrompt).parameters


def test_javaScriptConfirm_evet_ve_hayir(monkeypatch):
    kayit = []
    monkeypatch.setattr(dc, "ModernMessageBox",
                        _mesaj_kutusu_siniifi(dc.ModernMessageBox.Yes, kayit))
    evet = FilteredWebEnginePage.javaScriptConfirm(None, QUrl("file:///"), "Sil?")
    assert evet is True
    assert kayit[0]["msg_type"] == "question"

    kayit.clear()
    monkeypatch.setattr(dc, "ModernMessageBox",
                        _mesaj_kutusu_siniifi(dc.ModernMessageBox.No, kayit))
    hayir = FilteredWebEnginePage.javaScriptConfirm(None, QUrl("file:///"), "Sil?")
    assert hayir is False


def test_javaScriptPrompt_kabul_ve_iptal(monkeypatch):
    kabul_kayit = []
    monkeypatch.setattr(dc, "ModernInputDialog",
                        _giris_kutusu_siniifi(True, "girilen deger", kabul_kayit))
    ok, deger = FilteredWebEnginePage.javaScriptPrompt(
        None, QUrl("file:///"), "Ad giriniz", "varsayilan"
    )
    assert (ok, deger) == (True, "girilen deger")
    assert kabul_kayit[0]["default_text"] == "varsayilan"

    iptal_kayit = []
    monkeypatch.setattr(dc, "ModernInputDialog",
                        _giris_kutusu_siniifi(False, "", iptal_kayit))
    ok2, deger2 = FilteredWebEnginePage.javaScriptPrompt(
        None, QUrl("file:///"), "Ad giriniz", ""
    )
    assert (ok2, deger2) == (False, "")


def test_javaScriptAlert_yerel_modal_acar(monkeypatch):
    """Alert, JS yoluna (WebChannel) düşmeden yerel modal ile karşılanır."""
    kayit = []
    monkeypatch.setattr(dc, "ModernMessageBox",
                        _mesaj_kutusu_siniifi(dc.ModernMessageBox.Ok, kayit))
    donus = FilteredWebEnginePage.javaScriptAlert(None, QUrl("file:///"), "Dikkat")
    assert donus is None  # C++ virtual'ı void döner
    assert kayit == [{"title": "Bilgi", "text": "Dikkat",
                      "msg_type": "info", "buttons": dc.ModernMessageBox.Ok}]


def test_gercek_webengine_js_dialog_dispatch(monkeypatch):
    """Gerçek QtWebEngine dispatch'i: alert/confirm/prompt override'lara ulaşır.

    PyQt5 imza uyumsuzluğu olsaydı sip virtual handler TypeError basar ve
    override hiç çalışmazdı → kayıt boş kalırdı. WebEngine başlatılamayan
    ortamlarda (offscreen/CI) test atlanır.
    """
    import os
    if os.environ.get("CI") and os.environ.get("QT_QPA_PLATFORM") == "offscreen":
        pytest.skip("Headless CI offscreen ortaminda QWebEnginePage segfault/abort riski")
    mesaj_kayit, giris_kayit = [], []
    monkeypatch.setattr(dc, "ModernMessageBox",
                        _mesaj_kutusu_siniifi(dc.ModernMessageBox.Yes, mesaj_kayit))
    monkeypatch.setattr(dc, "ModernInputDialog",
                        _giris_kutusu_siniifi(True, "cevaplanan", giris_kayit))

    sayfa = FilteredWebEnginePage()
    html = (
        "<html><body><script>"
        "window.__c = {};"
        "try { alert('A1'); window.__c.alert = 'ok'; }"
        "catch (e) { window.__c.alert = 'err:' + e; }"
        "try { window.__c.confirm = String(confirm('C1')); }"
        "catch (e) { window.__c.confirm = 'err:' + e; }"
        "try { window.__c.prompt = String(prompt('P1', 'varsayilan')); }"
        "catch (e) { window.__c.prompt = 'err:' + e; }"
        "</script></body></html>"
    )

    dongu = QEventLoop()
    yuklendi = {}

    try:
        def on_load(ok):
            yuklendi["ok"] = ok
            dongu.quit()

        sayfa.loadFinished.connect(on_load)
        QTimer.singleShot(15000, dongu.quit)  # test watchdog'i
        sayfa.setHtml(html, QUrl("file:///dialog-dispatch-test.html"))
        dongu.exec_()

        if not yuklendi.get("ok"):
            pytest.skip("WebEngine loadFinished alinamadi (offscreen ortam)")

        sonuc = {}

        def on_js(deger):
            sonuc["deger"] = deger
            dongu.quit()

        QTimer.singleShot(15000, dongu.quit)
        sayfa.runJavaScript("JSON.stringify(window.__c)", on_js)
        dongu.exec_()

        assert sonuc.get("deger"), "JS sonucu alinamadi"
        veri = json.loads(sonuc["deger"])
        assert veri["alert"] == "ok"
        assert veri["confirm"] == "true"          # evet seçildi
        assert veri["prompt"] == "cevaplanan"     # (True, str) doğru aktarıldı
        assert mesaj_kayit[0]["msg_type"] == "info"      # javaScriptAlert
        assert any(m["msg_type"] == "question" for m in mesaj_kayit)  # Confirm
        assert giris_kayit and giris_kayit[0]["default_text"] == "varsayilan"
    finally:
        _temizle(sayfa)


# ── D4: native sağ-tık menüsü ────────────────────────────────────────────────


def test_filtreli_sayfa_parent_view_politikasini_kapatir():
    """FilteredWebEnginePage(parent=view) → view Qt.NoContextMenu olur."""
    import os
    if os.environ.get("CI") and os.environ.get("QT_QPA_PLATFORM") == "offscreen":
        pytest.skip("Headless CI offscreen ortaminda QWebEnginePage segfault/abort riski")
    from PyQt5.QtWebEngineWidgets import QWebEngineView

    gorunum = QWebEngineView()
    sayfa = None
    try:
        assert gorunum.contextMenuPolicy() != Qt.NoContextMenu
        sayfa = FilteredWebEnginePage(gorunum)
        assert sayfa is not None
        assert gorunum.contextMenuPolicy() == Qt.NoContextMenu
    finally:
        _temizle(sayfa, gorunum)


def test_filtreli_sayfa_create_standard_context_menu_uretmez():
    """Python seviyesinde standart menü isteği boş menü ile sonuçlanır."""
    import os
    if os.environ.get("CI") and os.environ.get("QT_QPA_PLATFORM") == "offscreen":
        pytest.skip("Headless CI offscreen ortaminda QWebEnginePage segfault/abort riski")
    sayfa = FilteredWebEnginePage()
    try:
        assert sayfa.createStandardContextMenu() is None
    finally:
        _temizle(sayfa)
