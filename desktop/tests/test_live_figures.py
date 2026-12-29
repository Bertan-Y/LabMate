"""core.live_figures modülü için birim ve entegrasyon testleri."""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from core.live_figures import (
    OKABE_ITO_PALET,
    dergi_figur_denetle,
    figur_bayat_mi,
    figuru_uret,
    latex_figur_makrolarini_coz,
    renk_korlugu_denetle,
    tablo_latex_uret,
)


# ---------------------------------------------------------------------------
# renk_korlugu_denetle testleri
# ---------------------------------------------------------------------------


def test_renk_korlugu_okabe_ito_uygun():
    sonuc = renk_korlugu_denetle(OKABE_ITO_PALET)
    assert sonuc["uygun"] is True
    assert sonuc["min_mesafe"] >= 12.0
    assert sonuc["uyarilar"] == []


def test_renk_korlugu_kirmizi_yesil_uyari_uretir():
    # Eş-parlaklıklı kırmızı-yeşil çifti protanopi/doteranopide düşük ΔE (<12) verir
    sonuc = renk_korlugu_denetle(["#D00000", "#008500"])
    assert sonuc["uygun"] is False
    assert sonuc["min_mesafe"] < 12.0
    assert len(sonuc["uyarilar"]) >= 1
    assert any("protanopi" in u or "doteranopi" in u for u in sonuc["uyarilar"])

    # Saf #FF0000 ve #00FF00 parlaklık farkı nedeniyle >12 ΔE verse de normal sRGB mesafesinden düşüktür
    parlak_sonuc = renk_korlugu_denetle(["#FF0000", "#00FF00"])
    assert parlak_sonuc["min_mesafe"] < 30.0


@pytest.mark.parametrize("renkler", [[], ["#0072B2"]])
def test_renk_korlugu_tek_veya_bos_palet(renkler):
    sonuc = renk_korlugu_denetle(renkler)
    assert sonuc["uygun"] is True
    assert sonuc["min_mesafe"] == 100.0
    assert sonuc["uyarilar"] == []


@pytest.mark.parametrize("gecersiz_renk", ["kirmizi", "#12345", "#GGGGGG", 123])
def test_renk_korlugu_gecersiz_hex_hata(gecersiz_renk):
    with pytest.raises(ValueError, match="Geçersiz hex"):
        renk_korlugu_denetle([gecersiz_renk, "#000000"])  # type: ignore[list-item]


# ---------------------------------------------------------------------------
# dergi_figur_denetle testleri
# ---------------------------------------------------------------------------


def test_dergi_figur_denetle_elsevier_tek_uygun():
    tarif = {
        "genislik_mm": 85.0,
        "punto": 8.0,
        "dpi": 300,
        "cikti": ["pdf", "png@300dpi"],
        "renkler": OKABE_ITO_PALET[:3],
    }
    sonuc = dergi_figur_denetle(tarif, "elsevier_tek")
    assert sonuc["uygun"] is True
    assert sonuc["profil"] == "elsevier_tek"
    assert sonuc["uyarilar"] == []
    assert sonuc["renk_denetimi"]["uygun"] is True


def test_dergi_figur_denetle_elsevier_tek_ihlaller():
    tarif = {
        "genislik_mm": 120.0,  # maks 85.0
        "punto": 4.5,  # min 6.0
        "dpi": 150,  # min 300
        "cikti": ["png@200dpi"],  # min 300
        "renkler": ["#D00000", "#008500"],
    }
    sonuc = dergi_figur_denetle(tarif, "elsevier_tek")
    assert sonuc["uygun"] is False
    birlesik = "\n".join(sonuc["uyarilar"])
    assert "Genişlik" in birlesik
    assert "Yazı boyutu" in birlesik
    assert "150 dpi" in birlesik
    assert "200 dpi" in birlesik
    assert sonuc["renk_denetimi"]["uygun"] is False


def test_dergi_figur_denetle_acs_tek_ihlaller():
    tarif_uygun = {
        "genislik_mm": 84.0,
        "font_pt": 7.0,
        "cikti": ["png@600dpi"],
    }
    assert dergi_figur_denetle(tarif_uygun, "acs_tek")["uygun"] is True

    tarif_ihlal = {
        "genislik_mm": 90.0,  # maks 84.0
        "font_pt": 5.0,  # min 6.0
        "cikti": ["png@300dpi"],  # min 600
    }
    sonuc = dergi_figur_denetle(tarif_ihlal, "acs_tek")
    assert sonuc["uygun"] is False
    birlesik = "\n".join(sonuc["uyarilar"])
    assert "Genişlik" in birlesik
    assert "Yazı boyutu" in birlesik
    assert "300 dpi" in birlesik


def test_dergi_figur_denetle_bilinmeyen_profil():
    with pytest.raises(ValueError, match="Bilinmeyen dergi profili"):
        dergi_figur_denetle({}, "bilinmeyen_dergi")


# ---------------------------------------------------------------------------
# figur_bayat_mi testleri
# ---------------------------------------------------------------------------


def test_figur_bayat_mi_ayni_ve_farkli_hash():
    tarif = {"kaynak": {"veri_sha256": "abc123def456"}}
    assert figur_bayat_mi(tarif, "abc123def456") is False
    assert figur_bayat_mi(tarif, "farkli_hash") is True


@pytest.mark.parametrize("tarif", [{}, {"kaynak": None}, {"kaynak": "gecersiz"}])
def test_figur_bayat_mi_eksik_kaynak(tarif):
    assert figur_bayat_mi(tarif, "abc123") is True


# ---------------------------------------------------------------------------
# figuru_uret testleri
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    "tip,satirlar,ek_tarif",
    [
        (
            "bar+nokta",
            [
                {"grup": "Kontrol", "deger": 10.2},
                {"grup": "Kontrol", "deger": 11.4},
                {"grup": "Tedavi", "deger": 15.8},
                {"grup": "Tedavi", "deger": 16.5},
            ],
            {"x": "grup", "y": "deger"},
        ),
        (
            "kutu",
            [
                {"grup": "A", "deger": 1.1},
                {"grup": "A", "deger": 2.3},
                {"grup": "B", "deger": 3.4},
                {"grup": "B", "deger": 4.8},
            ],
            {"x": "grup", "y": "deger"},
        ),
        (
            "sacilim+regresyon",
            [
                {"x": 1.0, "y": 2.1},
                {"x": 2.0, "y": 4.0},
                {"x": 3.0, "y": 6.2},
            ],
            {"x": "x", "y": "y"},
        ),
        (
            "cizgi",
            [
                {"zaman": 0, "olcum": 1.0, "seri": "S1"},
                {"zaman": 1, "olcum": 2.5, "seri": "S1"},
                {"zaman": 0, "olcum": 1.5, "seri": "S2"},
                {"zaman": 1, "olcum": 3.0, "seri": "S2"},
            ],
            {"x": "zaman", "y": "olcum", "seri": "seri"},
        ),
        (
            "isi_haritasi",
            [
                {"x": "C1", "y": "R1", "z": 0.2},
                {"x": "C2", "y": "R1", "z": 0.8},
                {"x": "C1", "y": "R2", "z": 0.5},
                {"x": "C2", "y": "R2", "z": 0.9},
            ],
            {"x": "x", "y": "y", "z": "z"},
        ),
    ],
)
def test_figuru_uret_bes_tip_ve_ciktilar(tmp_path: Path, tip, satirlar, ek_tarif):
    figur_id = f"fig_{tip.replace('+', '_')}"
    tarif = {
        "id": figur_id,
        "tip": tip,
        "baslik": f"Test {tip}",
        "cikti": ["pdf", "png@150dpi", "svg"],
        "kaynak": {"veri_sha256": "deadbeef"},
        **ek_tarif,
    }
    sonuc = figuru_uret(tarif, satirlar, str(tmp_path))

    assert sonuc["id"] == figur_id
    assert sonuc["satir_sayisi"] == len(satirlar)
    assert len(sonuc["dosyalar"]) == 3

    for uzanti in ("pdf", "png", "svg"):
        dosya = tmp_path / f"{figur_id}.{uzanti}"
        assert dosya.exists()
        assert dosya.stat().st_size > 0

    koken_dosyasi = tmp_path / f"{figur_id}.labmate.json"
    assert koken_dosyasi.exists()
    assert Path(sonuc["koken_dosyasi"]) == koken_dosyasi

    koken = json.loads(koken_dosyasi.read_text(encoding="utf-8"))
    assert koken["id"] == figur_id
    assert koken["tip"] == tip
    assert koken["kaynak"] == {"veri_sha256": "deadbeef"}
    assert koken["satir_sayisi"] == len(satirlar)
    assert len(koken["uretilen_dosyalar"]) == 3


@pytest.mark.parametrize(
    "gecersiz_id",
    ["../bad", "..\\bad", "alt/dizin", "", None, "a" * 65, "bosluk lu"],
)
def test_figuru_uret_gecersiz_id_reddi(tmp_path: Path, gecersiz_id):
    tarif = {"id": gecersiz_id, "tip": "bar+nokta"}
    with pytest.raises(ValueError, match="Geçersiz figür kimliği"):
        figuru_uret(tarif, [{"x": "A", "y": 1}], str(tmp_path))


def test_figuru_uret_path_traversal_dizin_reddi(tmp_path: Path):
    tarif = {"id": "fig1", "tip": "bar+nokta"}
    with pytest.raises(ValueError, match="Güvenli olmayan"):
        figuru_uret(tarif, [{"x": "A", "y": 1}], str(tmp_path / ".." / "disari"))


def test_figuru_uret_desteklenmeyen_tip_ve_format(tmp_path: Path):
    with pytest.raises(ValueError, match="Desteklenmeyen figür tipi"):
        figuru_uret({"id": "fig1", "tip": "pasta"}, [], str(tmp_path))

    with pytest.raises(ValueError, match="Desteklenmeyen çıktı formatı"):
        figuru_uret({"id": "fig1", "tip": "kutu", "cikti": ["bmp"]}, [], str(tmp_path))


# ---------------------------------------------------------------------------
# tablo_latex_uret testleri
# ---------------------------------------------------------------------------


def test_tablo_latex_uret_booktabs_ve_kacislar():
    kolonlar = ["Ornek_Adi", "Oran %", "A & B"]
    satirlar = [
        ["numune_1", 42.5, "x_1 & y_2"],
        ["%100_saf", 100, "a$b#c"],
    ]
    latex = tablo_latex_uret(
        kolonlar,
        satirlar,
        baslik="Deney_Sonuclari %10",
        etiket="tab:sonuc_1",
    )

    assert r"\begin{table}[htbp]" in latex
    assert r"\toprule" in latex
    assert r"\midrule" in latex
    assert r"\bottomrule" in latex
    assert r"\end{table}" in latex
    assert r"\begin{tabular}{lrl}" in latex
    assert r"\caption{Deney\_Sonuclari \%10}" in latex
    assert r"\label{tab:sonuc\_1}" in latex
    assert r"Ornek\_Adi & Oran \% & A \& B \\" in latex
    assert r"numune\_1 & 42.5 & x\_1 \& y\_2 \\" in latex
    assert r"\%100\_saf & 100 & a\$b\#c \\" in latex


def test_tablo_latex_uret_bos_kolon_hata():
    with pytest.raises(ValueError, match="En az bir kolon"):
        tablo_latex_uret([], [])


# ---------------------------------------------------------------------------
# latex_figur_makrolarini_coz testleri
# ---------------------------------------------------------------------------


def test_latex_figur_makrolarini_coz_varsayilan_ve_ozel_klasor():
    metin = r"Sonuçlar \labmatefig{fig1} ve \labmatefig{fig_2-a} içinde."
    cozulmus = latex_figur_makrolarini_coz(metin)
    assert cozulmus == (
        r"Sonuçlar \includegraphics{figures/fig1.pdf} ve "
        r"\includegraphics{figures/fig_2-a.pdf} içinde."
    )

    ozel = latex_figur_makrolarini_coz(r"\labmatefig{fig1}", figur_klasoru="img/")
    assert ozel == r"\includegraphics{img/fig1.pdf}"

    klasorsuz = latex_figur_makrolarini_coz(r"\labmatefig{fig1}", figur_klasoru="")
    assert klasorsuz == r"\includegraphics{fig1.pdf}"


def test_latex_figur_makrolarini_coz_gecersiz_id_dokunulmaz():
    metin = r"\labmatefig{../bad}"
    assert latex_figur_makrolarini_coz(metin) == metin
