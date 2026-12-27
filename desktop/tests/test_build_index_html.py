# -*- coding: utf-8 -*-
"""core/html_loader.build_index_html() build regresyon testleri.

Kapsanan değişiklikler:
  B) build_index_html() ui/ kaynaklarından tek HTML üretir; index.html bu
     çıktının byte-eşit kopyasıdır (build ↔ index senkron kilidi).
  C) ui/views/modal-yap-context-menu.html shell'deki
     <!-- @@VIEW:modal-yap-context-menu@@ --> yer tutucusundan build'e girer;
     id'ler mevcut, shell <div>/</div> dengesi 0.
  D) Kullanım kılavuzu (modals.js::guideContent) build'e gömülüdür: 8 başlık,
     tek "Envanter" girdisi, girdi-8 içinde 7 <h4>, </script> sızıntısı yok,
     arama (filterGuide / debouncedFilterGuide) window'a bağlı.
"""
import re
from pathlib import Path

from core.html_loader import build_index_html

_KOK = Path(__file__).resolve().parent.parent
_UI = _KOK / "ui"
_INDEX = _KOK / "index.html"

YAP_MENU_IDLERI = (
    'id="yap-context-menu"',
    'id="ctx-tamamla"',
    'id="ctx-ertele"',
    'id="ctx-ertele-submenu"',
    'id="ctx-iptal"',
)


def test_build_index_html_yap_context_menu_icerir():
    html = build_index_html()
    for isaret in YAP_MENU_IDLERI:
        assert isaret in html, isaret


def test_build_index_html_yer_tutucu_kalmaz():
    html = build_index_html()
    assert "@@VIEW:" not in html
    assert "@@SCRIPTS@@" not in html
    assert not re.search(r"<!--\s*@@", html)


def test_build_index_html_div_dengesi_sifir():
    html = build_index_html()
    assert html.count("<div") == html.count("</div>")


def test_build_index_html_fallback_degil_gercek_build(monkeypatch):
    """ui/ build'i düşerse sessiz index.html fallback'ine razı olma."""
    from core import html_loader as hl

    monkeypatch.setattr(hl, "_fallback_html", lambda: "<!-- FALLBACK-SIGNAL -->")
    html = hl.build_index_html()
    assert "FALLBACK-SIGNAL" not in html
    for isaret in YAP_MENU_IDLERI:
        assert isaret in html, isaret


def test_build_index_html_index_html_esit():
    """index.html ↔ build_index_html() byte eşitliği (regresyon kilidi)."""
    assert build_index_html() == _INDEX.read_text(encoding="utf-8")


def test_shell_html_div_dengesi_regresyon():
    """Yetim kapanış div'i geri gelmesin: <div - </div == 0."""
    shell = (_UI / "shell.html").read_text(encoding="utf-8")
    assert shell.count("<div") - shell.count("</div") == 0


def test_shell_html_yap_context_menu_yer_tutucusu_var():
    shell = (_UI / "shell.html").read_text(encoding="utf-8")
    assert "<!-- @@VIEW:modal-yap-context-menu@@ -->" in shell


def test_modal_yap_context_menu_kaynak_id_ve_denge():
    view = (_UI / "views" / "modal-yap-context-menu.html").read_text(encoding="utf-8")
    for isaret in YAP_MENU_IDLERI:
        assert isaret in view, isaret
    assert view.count("<div") - view.count("</div") == 0


PROS_KOPYA_IDLERI = (
    'id="pros-context-menu"',
    'id="pros-kopya-modal"',
)

SATIR_ICI_EVENT = re.compile(
    r"\son(?:click|contextmenu|change|input|mouseover|error|focus|load|submit|keydown)"
    r"\s*=",
    re.IGNORECASE,
)


def test_build_index_html_prosedur_kopya_viewlari_icerir():
    """pros-context-menu + pros-kopya-modal build'e girer, yer tutucu kalmaz."""
    html = build_index_html()
    for isaret in PROS_KOPYA_IDLERI:
        assert isaret in html, isaret
    assert "@@VIEW:" not in html
    assert "@@SCRIPTS@@" not in html


def test_shell_html_yeni_yer_tutuculari_var():
    shell = (_UI / "shell.html").read_text(encoding="utf-8")
    assert "<!-- @@VIEW:modal-prosedur-context-menu@@ -->" in shell
    assert "<!-- @@VIEW:modal-kopyala-prosedur@@ -->" in shell


def test_yeni_view_larda_satir_ici_event_yok():
    """Yeni view dosyalarında satır içi onclick/oncontextmenu/onerror/… bulunmaz.

    Regex bu tur genişletildi: onerror|onfocus|onload|onmouseover|onsubmit|
    onkeydown da satır içi event sayılır (yalnız regex değişti, dosya listesi aynı).
    """
    for ad in ("modal-prosedur-context-menu.html", "modal-kopyala-prosedur.html"):
        icerik = (_UI / "views" / ad).read_text(encoding="utf-8")
        eslesme = SATIR_ICI_EVENT.search(icerik)
        assert eslesme is None, "%s içinde satır içi event: %s" % (
            ad,
            eslesme.group(0),
        )


REHBER_BASLANGIC = "const guideContent = {"
REHBER_BITIS = "let guideNodes = null;"
REHBER_ANAHTAR = re.compile(r'^\s*"(\d+\.[^"]+)"\s*:', re.M)
ENVANTER_GIRDISI = "8. Envanter (Lab & Proje)"


def _rehber_bolgesi(html):
    """guideContent nesnesini (kurulum/bitiş dahil) build çıktısından ayırır."""
    bas = html.index(REHBER_BASLANGIC)
    son = html.index(REHBER_BITIS, bas)
    return html[bas:son]


def _envanter_girdisi(bolge):
    bas = bolge.index('"%s"' % ENVANTER_GIRDISI)
    acilis = bolge.index("`", bas) + 1
    kapanis = bolge.rindex("`")
    assert kapanis > acilis
    assert bolge[kapanis + 1 :].lstrip().startswith("};")
    return bolge[acilis:kapanis]


def test_build_index_html_rehber_bolumu_icerir():
    """guideContent build'e gömülüdür ve </script etiketi ile kapanmaz."""
    html = build_index_html()
    bolge = _rehber_bolgesi(html)

    assert ENVANTER_GIRDISI in bolge
    assert "</script" not in bolge.casefold()
    for isaret in (
        "Lab Envanteri Nedir",
        "Proje Envanteri Nedir",
        "Nasıl Eklenir",
        "Proje Bağla",
        "Nasıl Paylaşılır",
        "Stok Düşme",
        "Uyarı Eşiği",
    ):
        assert isaret in bolge, isaret


def test_build_index_html_rehber_sekiz_baslik_ve_tek_envanter():
    """Kılavuzda 8 bölüm var; yalnız biri "envanter" adını taşır (sıra dahil)."""
    html = build_index_html()
    bolge = _rehber_bolgesi(html)

    anahtarlar = REHBER_ANAHTAR.findall(bolge)

    assert len(anahtarlar) == 8, anahtarlar
    assert anahtarlar == [
        "1. Genel Bakış",
        "2. To-Do Yönetimi",
        "3. Lab Defteri & Ses",
        "4. Prosedürler (SOP)",
        "5. Dosyalar & Tablolar",
        "6. Ayarlar & Senkron",
        "7. LaTeX Quantum Editörü",
        ENVANTER_GIRDISI,
    ]
    envanterler = [a for a in anahtarlar if "envanter" in a.casefold()]
    assert envanterler == [ENVANTER_GIRDISI]


def test_build_index_html_envanter_girdisi_yedi_baslik_icerir():
    """Girdi-8 içinde tam 7 <h4> alt başlığı vardır (bölüm bütünlüğü kilidi)."""
    html = build_index_html()
    girdi = _envanter_girdisi(_rehber_bolgesi(html))

    assert len(re.findall(r"<h4[\s>]", girdi)) == 7
    assert "<h3" not in girdi
    assert "🔒 Proje envanteri" in girdi
    assert "🌐 Laboratuvar envanteri" in girdi
    assert "stok_dustu" in girdi


def test_build_index_html_rehber_arama_pencereye_baglanir():
    """filterGuide + debounce sarmalayıcısı window'a çıkar (arama kutusu çalışır)."""
    html = build_index_html()

    assert "window.showGuideModal = showGuideModal;" in html
    assert "window.filterGuide = filterGuide;" in html
    assert "window.showGuideDetail = showGuideDetail;" in html
    assert "window.debouncedFilterGuide = debounce(" in html
    assert "function filterGuide(q)" in html
    assert "function showGuideDetail(key)" in html


def test_shell_html_rehber_view_yer_tutucusu_var():
    shell = (_UI / "shell.html").read_text(encoding="utf-8")
    assert "<!-- @@VIEW:modal-guide@@ -->" in shell


def test_build_index_html_rehber_dom_kutulari_icerir():
    html = build_index_html()
    for isaret in (
        'id="guide-modal"',
        'id="guide-search"',
        'id="guide-list"',
        'id="guide-detail"',
        'oninput="debouncedFilterGuide()"',
    ):
        assert isaret in html, isaret
    assert "@@VIEW:modal-guide@@" not in html


def test_build_index_html_guncelleme_modulu_icerir():
    """Ayarlar görünümündeki güncelleme kartı elemanları ve JS köprüleri eksiksizdir."""
    html = build_index_html()
    for isaret in (
        'id="current-version"',
        'V0.9',
        'id="btn-select-zip"',
        'onclick="selectUpdateZip()"',
        '.tar.gz',
        'id="lbl-selected-zip"',
        'id="file-input-zip"',
        'id="btn-manual-update"',
        'id="btn-auto-update"',
        'id="update-status-area"',
        'id="update-status-text"',
        'id="update-progress-bar"',
        'function selectUpdateZip()',
        'function loadCurrentVersion()',
        'function onUpdateProgress(',
        'function onUpdateComplete(',
        'function showRestartDialog()',
        'function restartNow()',
        'window.selectUpdateZip = selectUpdateZip;',
        'window.loadCurrentVersion = loadCurrentVersion;',
        'window.onUpdateProgress = onUpdateProgress;',
        'window.onUpdateComplete = onUpdateComplete;',
        'window.restartNow = restartNow;',
    ):
        assert isaret in html, f"Eksik güncelleme bileşeni: {isaret}"
