# -*- coding: utf-8 -*-
"""search_matcher — normalize_search_text + esnek_eslesir_mi.

Kurallar:
  - Türkçe karakterler ASCII'ye indirgenir (İ/I/ı→i, Ş→s, Ğ→g, Ü→u, Ö→o, Ç→c).
  - µ ve Yunan mikron (μ) → u; NFD ayrıştırmada Mn diakritikleri silinir
    ("TRİS" → "tris", "café" → "cafe").
  - Fazla boşluklar tek boşluğa indirgenir; boş/None string → "".
  - esnek_eslesir_mi: kelime sırası bağımsız, büyük/küçük harf duyarsız;
    boş sorgu → True, boş hedef → False, kelimeler birden çok alana dağılabilir.
"""
from search_matcher import esnek_eslesir_mi, normalize_search_text


# ═══════════════════════════════════════════════════════════════════════════
# normalize_search_text
# ═══════════════════════════════════════════════════════════════════════════
def test_normalize_turkcekarakterleri_asciiye_indirger():
    assert normalize_search_text("İıŞşĞğÜüÖöÇç") == "iissgguuoocc"


def test_normalize_mikro_isareti_u_olur():
    assert normalize_search_text("50 µM") == "50 um"
    assert normalize_search_text("50 μM") == "50 um"  # Yunan mikron varyantı


def test_normalize_nfd_diakritik_silinir():
    assert normalize_search_text("TRİS") == "tris"
    assert normalize_search_text("café") == "cafe"
    assert normalize_search_text("naïve") == "naive"


def test_normalize_fazla_bosluklar_kirpilir():
    assert normalize_search_text("  Escherichia   coli  ") == "escherichia coli"


def test_normalize_bos_string_ve_none():
    assert normalize_search_text("") == ""
    assert normalize_search_text(None) == ""


# ═══════════════════════════════════════════════════════════════════════════
# esnek_eslesir_mi
# ═══════════════════════════════════════════════════════════════════════════
def test_eslesme_kelime_sirasi_bagimsiz():
    assert esnek_eslesir_mi("coli esch", "Escherichia coli DH5α") is True
    assert esnek_eslesir_mi("esch coli", "Escherichia coli DH5α") is True


def test_eslesme_buyuk_kucuk_harf_duyarsiz():
    assert esnek_eslesir_mi("ESCHERICHIA", "escherichia coli") is True
    assert esnek_eslesir_mi("coli", "Escherichia COLI DH5α") is True


def test_bos_sorgu_her_zaman_eslesir():
    assert esnek_eslesir_mi("", "Escherichia coli") is True
    assert esnek_eslesir_mi("   ", "Escherichia coli") is True
    assert esnek_eslesir_mi("") is True  # sorgu boşken hedef aranmaz


def test_bos_hedef_eslesmez():
    assert esnek_eslesir_mi("coli", "") is False
    assert esnek_eslesir_mi("coli") is False  # hiç alan verilmedi
    assert esnek_eslesir_mi("coli", None) is False  # None alan


def test_coklu_alan_birlesiminde_eslesir():
    # Kelimeler tek tek alanlara dağılırsa bile birleşim üzerinden eşleşme
    assert esnek_eslesir_mi("coli broth", "Escherichia coli", "LB broth") is True
    # Bir kelime alandan yoksa False
    assert esnek_eslesir_mi("coli agar", "Escherichia coli", "LB broth") is False


def test_bulunamayan_sorgu_eslesmez():
    assert esnek_eslesir_mi("vakum", "Escherichia coli DH5α") is False


def test_turkce_sorgu_hedefle_eslesir():
    # Sorgu ve hedef Türkçe karakter farklılıkları aşarak eşleşir
    assert esnek_eslesir_mi("busra celik", "Büşra Çelik") is True
    assert esnek_eslesir_mi("BÜŞRA", "busra celik") is True
