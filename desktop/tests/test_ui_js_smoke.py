# -*- coding: utf-8 -*-
"""ui/js saf fonksiyonları için node vm smoke testi.

Kapsanan değişiklikler (ui/js/core.js, ui/js/yapilacaklar.js,
ui/js/prosedurler.js, ui/js/lab-defteri.js, ui/js/modals.js):
  A) esc() HTML entity kaçışı (XSS temel koruması)
  A) adTemizAd / adListeTemizle unvan temizliği + tekilleştirme
  A) yapNormalizeListe kendi adını yalnız JS görünümünde "Ben" yapar
  A) AD_UNVAN_PREFIX ↔ core/uyeler.py::UNVAN_ON_EKLERI uzunluğu eşit
  A) prosAktifProsedurler / prosCtxNesneBul — prosedür arama (DOM'suz)
  A) kopyaOnayla boş seçimde backend'e istek atmaz; kopyaModalAc prosCtxAd'i
     girdiden kurar, kopyalanabilir_projeler slotunu bir kez çağırır
  B) kopyaBulutRozetiVar(kayit) — paylasildi rozetinin saf bool türetimi
  B) prosCtx köprüsü: window.prosCtxAd ↔ prosCtx.ad tek yönlü değil çift yönlü
  B) showProsedurContextMenu — prosCtx'i DOM'suz (getElementById null iken)
     kurar; DOM'suz çağrılamazsa test atlanır (zorlama/yanlış yeşil yok)
  C) debounce — son çağrıyı uygular, this referansını korur (core.js)
   C) ldEkYoluCoz / ldUrlGecerli / renderLDEkler — lab defteri ek zarfı,
      yerel-görüntüleme URL beyaz listesi, gör/düzenle render farkı
   C) ldDriveListeCoz — Adım B2 Drive resim liste zarfı (ok/hata, satır filtresi)
  C) guideContent araması (filterGuide) + showGuideDetail önbelleği
  C) updateUI — aynı payload ile ikinci render çağırmaz, force ile çağırır

Harness (tests/js_smoke.js) node:vm ile gerçek kaynak dosyaları yükler;
node yoksa (Windows/CI) test atlanır.
"""
import json
import re
import shutil
import subprocess
from pathlib import Path

import pytest

from core.uyeler import UNVAN_ON_EKLERI

_KOK = Path(__file__).resolve().parent.parent
_HARNESS = Path(__file__).resolve().parent / "js_smoke.js"
_CORE_JS = _KOK / "ui" / "js" / "core.js"

NODE = shutil.which("node")

pytestmark = pytest.mark.skipif(
    NODE is None, reason="node yok (Windows/CI) — JS smoke atlanır"
)


@pytest.fixture(scope="module")
def js_smoke():
    proc = subprocess.run(
        [NODE, str(_HARNESS)],
        capture_output=True,
        text=True,
        cwd=str(_KOK),
        timeout=120,
    )
    if proc.returncode != 0:
        raise AssertionError(
            "js_smoke.js başarısız (returncode=%s)\nSTDOUT:\n%s\nSTDERR:\n%s"
            % (proc.returncode, proc.stdout, proc.stderr)
        )
    veri = json.loads(proc.stdout)
    assert veri["yukleme_hatalari"] == [], veri["yukleme_hatalari"]
    return veri


def _deger(veri, anahtar):
    kayit = veri[anahtar]
    assert "hata" not in kayit, "%s hata verdi: %s" % (anahtar, kayit.get("hata"))
    return kayit["deger"]


def test_js_esc_html_entity_kacisi_veriyor(js_smoke):
    cikti = _deger(js_smoke, "esc")
    assert "&lt;img src=x onerror=alert(1)&gt;" == cikti
    assert "<img" not in cikti
    assert ">" not in cikti.replace("&gt;", "")


def test_js_ad_liste_temizle_unvan_temizler_ve_tekrar_atar(js_smoke):
    assert _deger(js_smoke, "ad_liste_temizle") == ["Cem", "Bertan yurteri"]


def test_js_yap_normalize_liste_kendi_adi_ben_yapar(js_smoke):
    assert _deger(js_smoke, "yap_normalize_liste") == [
        "Ben",
        "Veli Kaya",
        "Cemre",
    ]


def test_js_ad_temiz_ad_unvan_temizler_den_temiz_ad_kalkti(js_smoke):
    assert _deger(js_smoke, "ad_temiz_ad") == "Bertan yurteri"
    assert _deger(js_smoke, "den_temiz_ad_typeof") == "undefined"


def test_js_ad_unvan_prefix_uyeler_py_ile_esit(js_smoke):
    kaynak = _CORE_JS.read_text(encoding="utf-8")
    eslesme = re.search(r"const\s+AD_UNVAN_PREFIX\s*=\s*\[(.*?)\];", kaynak, re.S)
    assert eslesme is not None, "AD_UNVAN_PREFIX dizisi core.js içinde yok"
    kaynak_on_ekler = re.findall(r'"([^"]*)"', eslesme.group(1))

    node_uzunluk = _deger(js_smoke, "ad_unvan_prefix_uzunluk")

    assert 21 == len(UNVAN_ON_EKLERI)
    assert len(kaynak_on_ekler) == 21
    assert node_uzunluk == 21
    assert list(UNVAN_ON_EKLERI) == kaynak_on_ekler
    assert node_uzunluk == len(kaynak_on_ekler) == len(UNVAN_ON_EKLERI)


def test_js_prosedur_arama_ve_ctx_nesne_bulma(js_smoke):
    """prosAktifProsedurler / prosCtxNesneBul DOM'suz ve yalnız aktif veriye bakar."""
    sonuc = _deger(js_smoke, "pros_arama")
    assert sonuc["uzunluk"] == 2
    assert sonuc["bulunan_ad"] == "Dezenfeksiyon"
    assert sonuc["yanlis_bulundu"] is False
    assert sonuc["bos_ad_null"] is True
    assert sonuc["alan_yok_bos"] is True
    assert sonuc["veri_yok_bos"] is True


def test_js_kopya_akisi_bos_secim_guvenligi_ve_prosctxad(js_smoke):
    """Boş seçimde kopyalama isteği gitmez; modal açılışında prosCtxAd girdiden gelir."""
    sonuc = _deger(js_smoke, "kopya_akisi")
    assert sonuc["bos_secimde_kopya_cagrisi"] == 0
    assert sonuc["modal_sonrasi_ad"] == "Sterilizasyon"
    assert sonuc["modal_liste_cagrisi"] == 1
    assert sonuc["undefined_sonrasi_ad"] == ""


def test_js_kopya_bulut_rozeti_saf_bool_turetiyor(js_smoke):
    """kopyaBulutRozetiVar yalnız paylasildi alanına bakar; DOM'suz saf bool döner."""
    rozet = _deger(js_smoke, "kopya_bulut_rozeti")
    assert rozet == {
        "paylasildi_true": True,
        "paylasildi_false": True,
        "bos_nesne": True,
        "null_kayit": True,
        "undefined_kayit": True,
    }, rozet


def test_js_prosctx_koprusu_ve_context_menu_dom_usu(js_smoke):
    """prosCtxAd ↔ prosCtx.ad köprüsü çift yönlü; showProsedurContextMenu DOM'suz kurar.

    Köprü: window.prosCtxAd'e yazılan değer prosCtx.ad okumasında görünmeli.
    Menü: prosedür adı prosCtx'e taşınır, nesne referansı sıfırlandığında bile
    ad-anahtarından (prosCtxNesneBul) aynı nesne bulunur; DOM'suz çağrılamazsa
    test atlanır.
    """
    kopru = _deger(js_smoke, "prosctx_koprusu")
    assert kopru["yazilan"] == "Yeni Ad"
    assert kopru["okunan"] == "Yeni Ad"
    assert kopru["pencere_esit"] is True

    menu = _deger(js_smoke, "pros_context_menu_dom_usu")
    if not menu.get("calisti"):
        pytest.skip(
            "showProsedurContextMenu DOM'suz çağrılamadı: %s" % menu.get("hata")
        )
    assert menu["prosctx_ad"] == "Yeni Ad"
    assert menu["ad_ile_bulundu"] is True
    assert menu["indeks"] == 0


def test_js_debounce_son_cagriyi_ve_this_korur(js_smoke):
    """debounce hızlı çağrıları birleştirir; yalnız son argümanla ve doğru this ile çalışır."""
    sonuc = _deger(js_smoke, "debounce")

    assert sonuc["aninda"] == 0, "debounce hiç hemen çağırmamalı"
    assert sonuc["ilk_toplam"] == 1, "3 çağrı tek invokasyona inmeli"
    assert sonuc["ilk_argumanlar"] == ["c", 3], "son çağrı kazanmalı"
    assert sonuc["toplam"] == 2, "ikinci dalga da tek invokasyon"
    assert sonuc["son_argumanlar"] == ["d", 4]
    assert sonuc["bu_korundu"] is True, "this referansı korunmalı"


def test_js_ld_ek_yolu_coz_json_ve_duz_yol_ayristirma(js_smoke):
    """Zarf JSON'u, düz yol, bozuk JSON ve boş girdi için ayrıştırma sözleşmesi."""
    sonuc = _deger(js_smoke, "ld_ek_yolu_coz")

    assert sonuc["gecerli"] == {
        "path": "/tmp/kayit.png",
        "drive_id": "DRIVE1",
        "name": "kayit.png",
        "ext": ".png",
    }
    assert sonuc["gecerli_drive"] == "DRIVE1"
    assert sonuc["duz"]["path"] == "/tmp/duz yol.png"
    assert sonuc["duz_drive_bos"] is True
    assert sonuc["duz"]["drive_id"] == "", "yok drive_id null değil boş dönmeli"
    assert sonuc["bozuk"]["path"] == "{bozuk json"
    assert sonuc["bos"] is None
    assert sonuc["null_girdi"] is None


def test_js_ld_url_gecerli_yalniz_yerel_ve_resim_data_kabul_eder(js_smoke):
    """URL beyaz listesi: file:// + data:image/; uzak ve script URL'leri reddedilir."""
    sonuc = _deger(js_smoke, "ld_url_gecerli")

    assert sonuc == {
        "javascript": False,
        "http": False,
        "https": False,
        "file": True,
        "data_resim": True,
        "data_html": False,
        "sayi": False,
    }


def test_js_ld_drive_liste_coz_zarf_sozlesmesi(js_smoke):
    """ldDriveListeCoz: ok zarfı + id'siz/bozuk satır atlaması + hata/bozuk girdi."""
    sonuc = _deger(js_smoke, "ld_drive_liste_coz")

    assert sonuc["gecerli_ok"] is True
    assert sonuc["gecerli_sayi"] == 2, "id'siz ve bozuk satırlar atlanmalı"
    assert sonuc["gecerli_ilk_id"] == "D1"
    assert sonuc["gecerli_ilk_ad"] == "kayit.png"
    assert sonuc["gecerli_boyut"] == "1024"
    assert sonuc["gecerli_hata"] == ""
    assert sonuc["hatali_ok"] is False
    assert sonuc["hatali_hata"] == "drive bağlantısı yok"
    assert sonuc["hatali_bos_liste"] is True
    assert sonuc["bozuk_ok"] is False
    assert sonuc["bos_ok"] is False
    assert sonuc["sayi_ok"] is False


def test_js_ld_ekler_render_goruntuleme_ve_duzenleme_farki(js_smoke):
    """gör modu silme butonu koymaz; düzenle modu silme + sıra indeksi koyar."""
    sonuc = _deger(js_smoke, "ld_ekler_render")

    assert sonuc["goruntu_sayisi"] == 2
    assert sonuc["duzenle_sayisi"] == 2
    assert sonuc["goruntu_resim_tip"] == "resim"
    assert sonuc["duzenle_resim_tip"] == "resim"
    assert sonuc["goruntu_resim_cursor"] is True
    assert sonuc["goruntu_resim_role"] == "button"
    assert sonuc["goruntu_pros_role"] is None
    assert sonuc["goruntu_resim_silme"] == 0
    assert sonuc["goruntu_pros_silme"] == 0
    assert sonuc["duzenle_resim_role"] is None
    assert sonuc["duzenle_resim_silme"] == 1
    assert sonuc["duzenle_pros_silme"] == 1
    assert sonuc["duzenle_resim_idx"] == "0"


def test_js_rehber_arama_envanter_bolumunu_acar_ve_digerlerini_gizler(js_smoke):
    """filterGuide("envanter") yalnız 8. bölümü görünür bırakır ve detayı ona kurar."""
    sonuc = _deger(js_smoke, "guide_arama")

    assert sonuc["toplam"] == 8
    assert sonuc["gorunur"] == ["8. Envanter (Lab & Proje)"]
    assert sonuc["gizli"] == 7
    assert sonuc["detayda_anahtar"] is True
    assert sonuc["yazim"] >= 1


def test_js_rehber_detay_onbelligi_tekrar_yazdirmaz(js_smoke):
    """showGuideDetail: aynı anahtar yazmaz, yeni anahtar onbelleğe girer,
    onbellekten html tazeleme yazımı güncellemez."""
    sonuc = _deger(js_smoke, "guide_onbellek")

    assert sonuc["ilk_yazim"] == 1, "soğuk render tam bir yazım yapar"
    assert sonuc["ayni_yazim"] == sonuc["ilk_yazim"], "aynı anahtar ikinci kez yazılmaz"
    assert sonuc["boyut_once"] == 1
    assert sonuc["boyut_sonra"] == sonuc["boyut_once"] + 1
    assert sonuc["yeni_yazim"] == sonuc["ilk_yazim"] + 1
    assert sonuc["tekrar_yazim"] == sonuc["yeni_yazim"] + 1, "renderedKey sıfırlanınca onbellekten html yazılır"
    assert sonuc["html_esit"] is True, "onbellek aynı html'i döndürmeli"
    assert sonuc["anahtar_1_var"] is True
    assert sonuc["anahtar_8_onbellekte"] is True


def test_js_updateui_degismeyen_payload_ikinci_kez_render_etmez(js_smoke):
    """Aynı payload ile ikinci updateUI render çağırmaz; force ile her seferinde çağırır."""
    sonuc = _deger(js_smoke, "updateUI_ayni_payload")
    beklenen = {
        "files": 1,
        "envanter": 1,
        "prosedurler": 1,
        "lab": 1,
        "deneyler": 1,
        "yapilacaklar": 1,
    }

    assert sonuc["ilk"] == beklenen, "ilk çağrı her görünümü bir kez çizer"
    assert sonuc["ayni"] == beklenen, "aynı payload render tetiklememeli"
    assert sonuc["tekrar"] == {k: v + 1 for k, v in beklenen.items()}, "force=true render'ı tetikler"
    assert sonuc["veri_baglandi"] is True


def test_js_signature_modal_submit_closes_and_invokes_callback(js_smoke):
    """submitSignature hem pyBackend onayında hem pyBackend yokken modalı kapatır ve callback'i çağırır."""
    sonuc = _deger(js_smoke, "signature_modal_callback")

    assert sonuc["acildi_backend"] is True
    assert sonuc["aciklama_metni"] == "Görevi Tamamlama"
    assert sonuc["girilen_sifre"] == "gizli123"
    assert sonuc["kapandi_backend"] is True
    assert sonuc["callback_backend"] == 1
    assert sonuc["acildi_yokken"] is True
    assert sonuc["kapandi_yokken"] is True
    assert sonuc["callback_yokken"] == 1


def test_js_ld_not_sil_onayla_undeletable_ve_confirm_akisi(js_smoke):
    """ldNotSilOnayla undeletable notta uyarı gösterir; normal notta onay sonrası backend'i çağırır."""
    sonuc = _deger(js_smoke, "ld_not_sil_onayla")

    assert sonuc["uyari_sayisi"] == 1
    assert sonuc["uyari_baslik"] == "Hata"
    assert sonuc["acil_sonrasi_silinen"] == 0
    assert sonuc["acil_sonrasi_onay"] == 0
    assert sonuc["red_sonrasi_silinen"] == 0
    assert sonuc["onay_sayisi"] == 2
    assert sonuc["silinen_idler"] == ["not-42"]


def test_js_envanter_sekme_ayrimi_proje_ve_lab_filtreler(js_smoke):
    """setEnvanterSekme('proje'/'lab') #project-envanter-list içeriğini ve sayaçları doğru günceller."""
    sonuc = _deger(js_smoke, "envanter_sekme_ayrimi")

    assert sonuc["count_proje"] == "1"
    assert sonuc["count_lab"] == "1"
    assert sonuc["proje_sekme_satir"] == 1
    assert sonuc["proje_sekme_proje_var"] is True
    assert sonuc["proje_sekme_lab_yok"] is True
    assert sonuc["lab_sekme_satir"] == 1
    assert sonuc["lab_sekme_lab_var"] is True
    assert sonuc["lab_sekme_proje_yok"] is True


def test_js_gorev_siralama_kronolojik_yeniden_eskiye(js_smoke):
    """plannerGorevSirala, renderYapilacaklar ve deneyPlanlamaGorevleri yeniden eskiye sıralar."""
    sonuc = _deger(js_smoke, "gorev_siralama")

    assert sonuc["orijinal_korundu"] is True
    assert sonuc["sirali_idler"] == [
        "ayni_yeni",
        "plan_yeni",
        "eski",
        "tarihsiz2",
        "tarihsiz1",
    ]
    assert sonuc["render_sirasi"] == [
        "Başka Deney",
        "Görev Aynı Yeni",
        "Görev Yeni",
        "Görev Eski",
        "Görev Tarihsiz",
    ]
    assert sonuc["deney_sirasi"] == ["t4", "t3", "t1", "t2"]


