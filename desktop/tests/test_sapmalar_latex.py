# -*- coding: utf-8 -*-
r"""LaTeXExporter — Protokol Sapmaları (Deviations) bölümü.

Kurallar:
  - deneyler[].sapmalar varsa \section{Protokol Sapmaları (Deviations)} + tablo.
  - deneyler yoksa experiments anahtarı fallback olarak okunur.
  - Hiç sapma yoksa bölüm üretilmez.
  - LaTeX özel karakterleri _escape_latex ile kaçırılır (örn. "% & %").
"""
from export_tools import LaTeXExporter


def _export(tmp_path, proje, user_profile=None) -> str:
    yol = str(tmp_path / "out.tex")
    LaTeXExporter.export(proje, yol, user_profile=user_profile)
    with open(yol, encoding="utf-8") as f:
        return f.read()


def _sapma(**ek):
    sapma = {
        "kategori": "Malzeme",
        "ciddiyet": "Düşük",
        "aciklama": "Yedek tampon kullanıldı",
        "zaman": "03.11.2026",
    }
    sapma.update(ek)
    return sapma


# ═══════════════════════════════════════════════════════════════════════════
# Sapma bölümü üretimi
# ═══════════════════════════════════════════════════════════════════════════
def test_sapma_varsa_bolum_uretilir(tmp_path):
    proje = {
        "ad": "Sapmalı Proje",
        "deneyler": [
            {"ad": "Deney A", "sapmalar": [_sapma()]},
        ],
    }

    tex = _export(tmp_path, proje)

    assert "Protokol Sapmaları (Deviations)" in tex
    assert "\\section{Protokol Sapmaları (Deviations)}" in tex
    # Tablo başlıkları ve sapma satırı
    assert "Deney & Kategori & Ciddiyet & Açıklama & Zaman" in tex
    assert "Deney A" in tex
    assert "Yedek tampon kullanıldı" in tex
    assert "\\begin{tabular}" in tex


def test_experiments_anahtari_fallback(tmp_path):
    """deneyler yoksa (boşsa) experiments anahtarındaki sapmalar okunur."""
    proje = {
        "ad": "Mobil Köprü Projesi",
        "experiments": [
            {"ad": "Deney B", "sapmalar": [_sapma(aciklama="Sıcaklık sapması")]},
        ],
    }

    tex = _export(tmp_path, proje)

    assert "Protokol Sapmaları (Deviations)" in tex
    assert "Deney B" in tex
    assert "Sıcaklık sapması" in tex


def test_sapma_yoksa_bolum_uretilmez(tmp_path):
    # Deney var ama sapma yok
    tex = _export(tmp_path, {
        "ad": "Sapmasız Proje",
        "deneyler": [{"ad": "Deney A", "sapmalar": []}],
    })
    assert "Protokol Sapmaları" not in tex

    # Deneyler tamamen boş
    tex = _export(tmp_path, {"ad": "Boş Proje", "deneyler": []})
    assert "Protokol Sapmaları" not in tex

    # experiments da yok
    tex = _export(tmp_path, {"ad": "Hiç Deney Yok"})
    assert "Protokol Sapmaları" not in tex


def test_sapmadaki_latex_ozel_karakterleri_escape_edilir(tmp_path):
    proje = {
        "ad": "Escape Projesi",
        "deneyler": [
            {"ad": "Deney %1", "sapmalar": [_sapma(aciklama="% & % _x")]},
        ],
    }

    tex = _export(tmp_path, proje)

    # Kaçırılmış hâl dosyada görünür, ham hâl görünmez
    assert r"\% \& \% \_x" in tex
    assert "% & % _x" not in tex
    # Deney adındaki '%' de kaçırılmış
    assert r"Deney \%1" in tex


# ═══════════════════════════════════════════════════════════════════════════
# _escape_latex doğrudan
# ═══════════════════════════════════════════════════════════════════════════
def test_escape_latex_tum_ozel_karakterler():
    esc = LaTeXExporter._escape_latex

    assert esc("% & %") == r"\% \& \%"
    assert esc("a_b") == r"a\_b"
    assert esc("{$}#") == r"\{\$\}\#"
    assert esc("~x^y") == r"\textasciitilde{}x\textasciicircum{}y"
    assert esc("") == ""
    assert esc(None) == ""


def test_escape_latex_coklu_satir_korunur():
    esc = LaTeXExporter._escape_latex

    assert esc("satır1 & satır2\n% yorum") == "satır1 \\& satır2\n\\% yorum"
