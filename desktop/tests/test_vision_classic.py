"""core/vision_classic.py modülü için kapsamlı birim ve entegrasyon testleri."""

from __future__ import annotations

import hashlib
from pathlib import Path

import numpy as np
import pytest
from PIL import Image

from core.vision_classic import (
    goruntu_sha256,
    goruntu_yukle_gri,
    jel_bant_analiz,
    perspektif_duzelt,
    yedi_segment_oku,
)

# 7-bit segment haritası: (a, b, c, d, e, f, g)
_RAKAM_SEGMENTLERI: dict[str, tuple[int, int, int, int, int, int, int]] = {
    "0": (1, 1, 1, 1, 1, 1, 0),
    "1": (0, 1, 1, 0, 0, 0, 0),
    "2": (1, 1, 0, 1, 1, 0, 1),
    "3": (1, 1, 1, 1, 0, 0, 1),
    "4": (0, 1, 1, 0, 0, 1, 1),
    "5": (1, 0, 1, 1, 0, 1, 1),
    "6": (1, 0, 1, 1, 1, 1, 1),
    "7": (1, 1, 1, 0, 0, 0, 0),
    "8": (1, 1, 1, 1, 1, 1, 1),
    "9": (1, 1, 1, 1, 0, 1, 1),
}


def _sentetik_yedi_segment_ciz(
    metin: str,
    yukseklik: int = 80,
    rakam_genislik: int = 36,
    bosluk: int = 14,
    ters_polarite: bool = False,
) -> np.ndarray:
    """Testler için deterministik sentetik 7-segment ekran görüntüsü üretir."""
    arkaplan = 240 if ters_polarite else 15
    onplan = 20 if ters_polarite else 245

    tahmini_genislik = bosluk * 2
    for ch in metin:
        if ch == ".":
            tahmini_genislik += 8 + bosluk
        elif ch == "-":
            tahmini_genislik += 24 + bosluk
        else:
            tahmini_genislik += rakam_genislik + bosluk

    tuval = np.full((yukseklik, tahmini_genislik), arkaplan, dtype=np.uint8)
    ust = 10
    alt = yukseklik - 10
    h = alt - ust
    kalinlik = max(6, h // 6)
    x_imlec = bosluk

    for ch in metin:
        if ch == ".":
            nokta_boy = max(5, kalinlik)
            tuval[alt - nokta_boy : alt, x_imlec : x_imlec + nokta_boy] = onplan
            x_imlec += nokta_boy + bosluk
            continue

        if ch == "-":
            orta_y = ust + h // 2
            y1 = orta_y - kalinlik // 2
            y2 = y1 + kalinlik
            tuval[y1:y2, x_imlec : x_imlec + 24] = onplan
            x_imlec += 24 + bosluk
            continue

        seg = _RAKAM_SEGMENTLERI[ch]
        w = rakam_genislik
        kutu = np.full((h, w), arkaplan, dtype=np.uint8)
        # a: üst yatay
        if seg[0]:
            kutu[0:kalinlik, kalinlik : w - kalinlik] = onplan
        # b: sağ üst dikey
        if seg[1]:
            kutu[kalinlik : h // 2, w - kalinlik : w] = onplan
        # c: sağ alt dikey
        if seg[2]:
            kutu[h // 2 : h - kalinlik, w - kalinlik : w] = onplan
        # d: alt yatay
        if seg[3]:
            kutu[h - kalinlik : h, kalinlik : w - kalinlik] = onplan
        # e: sol alt dikey
        if seg[4]:
            kutu[h // 2 : h - kalinlik, 0:kalinlik] = onplan
        # f: sol üst dikey
        if seg[5]:
            kutu[kalinlik : h // 2, 0:kalinlik] = onplan
        # g: orta yatay
        if seg[6]:
            orta = h // 2 - kalinlik // 2
            kutu[orta : orta + kalinlik, kalinlik : w - kalinlik] = onplan

        tuval[ust:alt, x_imlec : x_imlec + w] = kutu
        x_imlec += w + bosluk

    return tuval


# ---------------------------------------------------------------------------
# goruntu_yukle_gri ve goruntu_sha256 testleri
# ---------------------------------------------------------------------------


def test_goruntu_yukle_gri_gecici_png_okuma(tmp_path: Path) -> None:
    """Geçici PNG dosyasını 2D uint8 gri ton matrisi olarak okumalı."""
    rgb = np.zeros((24, 32, 3), dtype=np.uint8)
    rgb[:, :, 0] = 100
    rgb[:, :, 1] = 150
    rgb[:, :, 2] = 200
    png_yolu = tmp_path / "ornek.png"
    Image.fromarray(rgb, mode="RGB").save(png_yolu)

    gri = goruntu_yukle_gri(str(png_yolu))
    assert gri.shape == (24, 32)
    assert gri.dtype == np.uint8
    assert 130 <= int(gri[0, 0]) <= 150


def test_goruntu_yukle_gri_numpy_tipleri() -> None:
    """2D, tek kanallı 3D ve RGB numpy dizilerini gri tona dönüştürmeli."""
    arr2d = np.full((10, 12), 77, dtype=np.uint8)
    sonuc2d = goruntu_yukle_gri(arr2d)
    assert sonuc2d.shape == (10, 12)
    assert np.array_equal(sonuc2d, arr2d)
    assert sonuc2d is not arr2d

    arr3d_tek = np.full((10, 12, 1), 55, dtype=np.uint8)
    sonuc_tek = goruntu_yukle_gri(arr3d_tek)
    assert sonuc_tek.shape == (10, 12)
    assert np.all(sonuc_tek == 55)

    arr3d_rgb = np.zeros((8, 8, 3), dtype=np.uint8)
    arr3d_rgb[:, :, 0] = 100
    arr3d_rgb[:, :, 1] = 200
    arr3d_rgb[:, :, 2] = 50
    sonuc_rgb = goruntu_yukle_gri(arr3d_rgb)
    beklenen = 0.299 * 100 + 0.587 * 200 + 0.114 * 50
    assert sonuc_rgb.shape == (8, 8)
    assert np.allclose(sonuc_rgb, beklenen)


def test_goruntu_sha256_dogrulama(tmp_path: Path) -> None:
    """Geçici PNG dosyasının SHA-256 özetini doğru hesaplamalı."""
    img = Image.fromarray(np.arange(64, dtype=np.uint8).reshape(8, 8), mode="L")
    png_yolu = tmp_path / "kanit.png"
    img.save(png_yolu)

    beklenen_hash = hashlib.sha256(png_yolu.read_bytes()).hexdigest()
    hesaplanan_hash = goruntu_sha256(str(png_yolu))

    assert len(hesaplanan_hash) == 64
    assert hesaplanan_hash == beklenen_hash


@pytest.mark.parametrize(
    "kotu_yol",
    [
        "../gizli.png",
        "alt/../../etc/passwd",
        "ornek\x00.png",
        "\x00",
        "",
        "   ",
    ],
)
def test_yol_guvenlik_reddi(kotu_yol: str) -> None:
    """Path traversal ('../'), null bayt ('\\x00') ve boş yolları ValueError ile reddetmeli."""
    with pytest.raises(ValueError):
        goruntu_yukle_gri(kotu_yol)

    with pytest.raises(ValueError):
        goruntu_sha256(kotu_yol)


def test_goruntu_yukle_gri_gecersiz_girdi_hatalari(tmp_path: Path) -> None:
    """Var olmayan dosya FileNotFoundError, geçersiz tip/boyut TypeError/ValueError vermeli."""
    with pytest.raises(FileNotFoundError):
        goruntu_yukle_gri(str(tmp_path / "yok.png"))

    with pytest.raises(TypeError):
        goruntu_yukle_gri(12345)  # type: ignore[arg-type]

    with pytest.raises(ValueError):
        goruntu_yukle_gri(np.zeros((4, 4, 2), dtype=np.uint8))

    with pytest.raises(ValueError):
        goruntu_yukle_gri(np.zeros((2, 2, 2, 2), dtype=np.uint8))


# ---------------------------------------------------------------------------
# perspektif_duzelt testleri
# ---------------------------------------------------------------------------


def test_perspektif_duzelt_egik_dortgen_boyut_ve_icerik() -> None:
    """Yamuk/eğik sentetik 4 köşeli görüntüyü hedef boyuta düzeltmeli."""
    # 200x200 tuval üzerinde yamuk (trapezoid) bir beyaz bölge oluştur
    tuval = np.zeros((200, 200), dtype=np.uint8)
    # Yamuk köşeler: sol-üst=(40,30), sağ-üst=(170,40), sağ-alt=(185,150), sol-alt=(25,140)
    # İç alanı basitçe doldur (poligon tarama)
    yy, xx = np.mgrid[0:200, 0:200]
    sol_sinir = 40.0 + (25.0 - 40.0) * ((yy - 30.0) / 110.0)
    sag_sinir = 170.0 + (185.0 - 170.0) * ((yy - 40.0) / 110.0)
    ust_sinir = 30.0 + (40.0 - 30.0) * ((xx - 40.0) / 130.0)
    alt_sinir = 140.0 + (150.0 - 140.0) * ((xx - 25.0) / 160.0)
    maske = (xx >= sol_sinir) & (xx <= sag_sinir) & (yy >= ust_sinir) & (yy <= alt_sinir)
    tuval[maske] = 240

    koseler = [(40.0, 30.0), (170.0, 40.0), (185.0, 150.0), (25.0, 140.0)]
    duz = perspektif_duzelt(tuval, koseler, hedef_boyut=(320, 120))

    assert duz.shape == (120, 320)
    assert duz.dtype == np.uint8
    # Düzeltilmiş görüntünün merkez bölgesi beyaz (yamuk içi) olmalı
    assert float(np.mean(duz[10:-10, 10:-10])) > 200.0


def test_perspektif_duzelt_hatali_parametreler() -> None:
    """Eksik köşe, sıfır/negatif boyut veya tekil köşelerde ValueError fırlatmalı."""
    tuval = np.zeros((50, 50), dtype=np.uint8)

    with pytest.raises(ValueError):
        perspektif_duzelt(tuval, [(0, 0), (10, 0), (10, 10)])

    with pytest.raises(ValueError):
        perspektif_duzelt(tuval, [(0, 0), (10, 0), (10, 10), (0, 10)], hedef_boyut=(0, 50))

    # Doğrusal bağımlı (tekil) köşeler
    with pytest.raises(ValueError):
        perspektif_duzelt(tuval, [(0, 0), (10, 0), (20, 0), (30, 0)], hedef_boyut=(40, 20))


# ---------------------------------------------------------------------------
# yedi_segment_oku testleri
# ---------------------------------------------------------------------------


@pytest.mark.parametrize("beklenen_metin", ["12.3", "-45", "809", "76"])
def test_yedi_segment_oku_sentetik_rakamlar(beklenen_metin: str) -> None:
    """Sentetik 7-segment çizimlerini doğru okumalı ve insan_onayi_gerekli == True dönmeli."""
    img = _sentetik_yedi_segment_ciz(beklenen_metin)
    sonuc = yedi_segment_oku(img)

    assert sonuc["okuma"] == beklenen_metin
    assert sonuc["insan_onayi_gerekli"] is True
    assert sonuc["guven"] > 0.5
    beklenen_rakam_sayisi = sum(1 for c in beklenen_metin if c.isdigit())
    assert sonuc["rakam_sayisi"] == beklenen_rakam_sayisi


def test_yedi_segment_oku_ters_polarite_ve_roi(tmp_path: Path) -> None:
    """Açık zemin üzerinde koyu segmentleri ve ROI + dosya yolundan okumayı desteklemeli."""
    ic = _sentetik_yedi_segment_ciz("12.3", ters_polarite=True)
    cerceve = np.full((ic.shape[0] + 40, ic.shape[1] + 40), 240, dtype=np.uint8)
    cerceve[20 : 20 + ic.shape[0], 20 : 20 + ic.shape[1]] = ic

    png_yolu = tmp_path / "ekran.png"
    Image.fromarray(cerceve, mode="L").save(png_yolu)

    roi = (20, 20, ic.shape[1], ic.shape[0])
    sonuc = yedi_segment_oku(str(png_yolu), roi=roi)

    assert sonuc["okuma"] == "12.3"
    assert sonuc["insan_onayi_gerekli"] is True


def test_yedi_segment_oku_bos_ve_gecersiz_roi() -> None:
    """Boş görüntüde boş okuma + insan_onayi_gerekli=True; geçersiz ROI'de ValueError dönmeli."""
    bos = np.zeros((40, 80), dtype=np.uint8)
    sonuc = yedi_segment_oku(bos)
    assert sonuc == {"okuma": "", "guven": 0.0, "rakam_sayisi": 0, "insan_onayi_gerekli": True}

    with pytest.raises(ValueError):
        yedi_segment_oku(bos, roi=(0, 0, 0, 20))


# ---------------------------------------------------------------------------
# jel_bant_analiz testleri
# ---------------------------------------------------------------------------


def _sentetik_jel_olustur(doygun_ekle: bool = False) -> np.ndarray:
    """2 şeritli ve her şeritte 2 Gaussian bantlı sentetik jel görüntüsü üretir."""
    h, w = 160, 120
    yy = np.arange(h, dtype=np.float64)[:, None]
    tuval = np.full((h, w), 10.0, dtype=np.float64)

    # Şerit 1 (x: 15..45) -> 2 bant (y=45, y=105)
    bant1_1 = 150.0 * np.exp(-0.5 * ((yy - 45.0) / 5.0) ** 2)
    bant1_2 = 90.0 * np.exp(-0.5 * ((yy - 105.0) / 5.0) ** 2)
    tuval[:, 15:45] += bant1_1 + bant1_2

    # Şerit 2 (x: 75..105) -> 2 bant (y=55, y=115)
    bant2_1 = 120.0 * np.exp(-0.5 * ((yy - 55.0) / 5.0) ** 2)
    bant2_2 = 120.0 * np.exp(-0.5 * ((yy - 115.0) / 5.0) ** 2)
    tuval[:, 75:105] += bant2_1 + bant2_2

    u8 = np.clip(tuval, 0, 250).astype(np.uint8)
    if doygun_ekle:
        # Görüntünün %1'inden fazlasını doygun (255) yap
        u8[0:20, 0:20] = 255
    return u8


def test_jel_bant_analiz_iki_serit_ve_yuzde_toplami() -> None:
    """2 şeritli jel görüntüsünde şerit/bantları bulmalı ve yüzdeler toplamı ~100 olmalı."""
    jel = _sentetik_jel_olustur(doygun_ekle=False)

    for param in (2, None):
        sonuc = jel_bant_analiz(jel, serit_sayisi=param)
        assert sonuc["doygun_piksel_var"] is False
        assert len(sonuc["seritler"]) == 2

        for serit in sonuc["seritler"]:
            bantlar = serit["bantlar"]
            assert len(bantlar) == 2
            toplam_yuzde = sum(b["yuzde"] for b in bantlar)
            assert toplam_yuzde == pytest.approx(100.0, abs=0.2)


def test_jel_bant_analiz_doygun_piksel_ve_gecersiz_serit() -> None:
    """Doygun piksel (255) eklendiğinde doygun_piksel_var == True dönmeli."""
    doygun_jel = _sentetik_jel_olustur(doygun_ekle=True)
    sonuc = jel_bant_analiz(doygun_jel, serit_sayisi=2)
    assert sonuc["doygun_piksel_var"] is True

    with pytest.raises(ValueError):
        jel_bant_analiz(doygun_jel, serit_sayisi=0)
