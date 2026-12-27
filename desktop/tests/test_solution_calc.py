# -*- coding: utf-8 -*-
"""solution_calc — cozelti_hazirlama_hesapla hesap kuralları.

Kurallar:
  - Molarite: gram = derişim × birim çarpanı × (hacim_mL/1000) × MW;
    gram < 0.01 ise sonuç mg birimine düşer.
  - %w/v: 100 mL çözeltideki gram miktarı.
  - %v/v: 100 mL çözeltideki sıvı mL miktarı (< 1 mL → µL).
  - derişim/hacim ≤ 0, molarite için MW eksik veya desteklenmeyen birim → ValueError.
  - µM ve uM aynı çarpanı (1e-6) paylaşır.
"""
import pytest

from solution_calc import cozelti_hazirlama_hesapla


# ═══════════════════════════════════════════════════════════════════════════
# Molarite
# ═══════════════════════════════════════════════════════════════════════════
def test_molarite_mM_tris_tartimi():
    # 50 mM, 100 mL, MW 121.14 → 0.05 × 0.1 L × 121.14 = 0.6057 g
    sonuc = cozelti_hazirlama_hesapla(50, "mM", 100, 121.14)

    assert sonuc["sonuc_birimi"] == "g"
    assert sonuc["miktar"] == pytest.approx(0.6057, abs=1e-4)
    assert "tart" in sonuc["ozet"]


def test_molarite_M_gram_basinda():
    # 1 M, 500 mL, MW 58.44 (NaCl) → 1 × 0.5 × 58.44 = 29.22 g
    sonuc = cozelti_hazirlama_hesapla(1, "M", 500, 58.44)

    assert sonuc["sonuc_birimi"] == "g"
    assert sonuc["miktar"] == pytest.approx(29.22, abs=1e-4)


def test_kucuk_miktar_mg_birimine_duser():
    # 1 µM, 10 mL, MW 1000 → 1e-6 × 0.01 × 1000 = 1e-5 g = 0.01 mg
    sonuc = cozelti_hazirlama_hesapla(1, "µM", 10, 1000)

    assert sonuc["sonuc_birimi"] == "mg"
    assert sonuc["miktar"] == pytest.approx(0.01, abs=1e-6)


def test_um_ve_um_esdeger():
    # µM (mikro) ve uM (ascii) aynı çarpanı (1e-6) paylaşır
    mikro = cozelti_hazirlama_hesapla(2, "µM", 10, 500)
    ascii_um = cozelti_hazirlama_hesapla(2, "uM", 10, 500)

    assert mikro["miktar"] == ascii_um["miktar"]
    assert mikro["sonuc_birimi"] == ascii_um["sonuc_birimi"]


# ═══════════════════════════════════════════════════════════════════════════
# Yüzde derişimler
# ═══════════════════════════════════════════════════════════════════════════
def test_yuzde_w_v_gram():
    # %10 w/v, 200 mL → (10/100) × 200 = 20 g
    sonuc = cozelti_hazirlama_hesapla(10, "%w/v", 200)

    assert sonuc["sonuc_birimi"] == "g"
    assert sonuc["miktar"] == pytest.approx(20.0)


def test_yuzde_v_v_kucuk_miktar_ul():
    # %0.5 v/v, 100 mL → 0.5 mL < 1 mL → 500 µL
    sonuc = cozelti_hazirlama_hesapla(0.5, "%v/v", 100)

    assert sonuc["sonuc_birimi"] == "µL"
    assert sonuc["miktar"] == pytest.approx(500.0)


def test_yuzde_v_v_buyuk_miktar_ml():
    # %50 v/v, 100 mL → 50 mL
    sonuc = cozelti_hazirlama_hesapla(50, "%v/v", 100)

    assert sonuc["sonuc_birimi"] == "mL"
    assert sonuc["miktar"] == pytest.approx(50.0)


# ═══════════════════════════════════════════════════════════════════════════
# Hata durumları
# ═══════════════════════════════════════════════════════════════════════════
def test_hata_dericim_sifir_veya_negatif():
    with pytest.raises(ValueError):
        cozelti_hazirlama_hesapla(0, "mM", 100, 121.14)
    with pytest.raises(ValueError):
        cozelti_hazirlama_hesapla(-5, "mM", 100, 121.14)


def test_hata_hacim_sifir_veya_negatif():
    with pytest.raises(ValueError):
        cozelti_hazirlama_hesapla(50, "mM", 0, 121.14)
    with pytest.raises(ValueError):
        cozelti_hazirlama_hesapla(50, "mM", -10, 121.14)


@pytest.mark.parametrize("mw", [None, 0, -1])
def test_hata_molarite_icin_mw_gerekli(mw):
    with pytest.raises(ValueError):
        cozelti_hazirlama_hesapla(50, "mM", 100, mw)


@pytest.mark.parametrize("birim", ["g/L", "%", "mol", "nm", "%w/w"])
def test_hata_desteklenmeyen_birim(birim):
    with pytest.raises(ValueError):
        cozelti_hazirlama_hesapla(10, birim, 100, 100)


def test_birim_cevrevesi_bosluklar_kirpilir():
    # " mM " gibi boşluklu birim strip edilerek kabul edilir
    sonuc = cozelti_hazirlama_hesapla(50, " mM ", 100, 121.14)

    assert sonuc["sonuc_birimi"] == "g"


def test_hata_nan_inf_overflow():
    import math
    for val in [float('nan'), float('inf'), float('-inf')]:
        with pytest.raises(ValueError):
            cozelti_hazirlama_hesapla(val, "mM", 100, 121.14)
        with pytest.raises(ValueError):
            cozelti_hazirlama_hesapla(50, "mM", val, 121.14)
        with pytest.raises(ValueError):
            cozelti_hazirlama_hesapla(50, "mM", 100, val)

    with pytest.raises(ValueError):
        cozelti_hazirlama_hesapla(1e300, "M", 1e300, 1e300)

