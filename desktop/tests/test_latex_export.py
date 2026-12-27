# -*- coding: utf-8 -*-
"""LaTeXExporter — uyeler/title kuralları + AbstractGenerator display_liste.

Kurallar:
  - Üye: unvan + ad (ör. "Dr. Ali"); unvan boş veya "öğrenci" → sadece ad.
  - Duplike author yok (profil == üye, veya üye listesinde tekrar).
  - Eski proje (uyeler yok) → arastirmacilar string korunur (unvanlar dâhil).
  - Profil unvanı "öğrenci" ise profile author title'sız.
  - AbstractGenerator: Araştırmacılar satırı title'sız (display_liste).
"""
import re

from export_tools import AbstractGenerator, LaTeXExporter


def _author(yaz: str) -> str:
    m = re.search(r"\\author\{(.*)\}", yaz)
    assert m, "\\author satırı bulunamadı"
    return m.group(1)


def _export(tmp_path, proje, user_profile=None) -> str:
    yol = str(tmp_path / "out.tex")
    LaTeXExporter.export(proje, yol, user_profile=user_profile)
    with open(yol, encoding="utf-8") as f:
        return f.read()


# ═══════════════════════════════════════════════════════════════════════════
# LaTeXExporter.export
# ═══════════════════════════════════════════════════════════════════════════
def test_latex_uyeler_unvanli_ve_unvansiz(tmp_path):
    proje = {
        "ad": "Proje A",
        "uyeler": [
            {"ad": "Ali Veli", "unvan": "Dr."},
            {"ad": "Ayşe Yılmaz", "unvan": ""},
            {"ad": "Hakan Öz", "unvan": "Öğrenci"},
        ],
    }

    author = _author(_export(tmp_path, proje))

    assert "Dr. Ali Veli" in author
    assert "Ayşe Yılmaz" in author
    # Unvan boş / öğrenci → sadece ad; "Öğrenci" metni author'da görünmez
    assert "Hakan Öz" in author
    assert "Öğrenci" not in author
    assert " \\and " in author


def test_latex_ogrenci_unvani_yazdirilmaz(tmp_path):
    proje = {
        "ad": "P",
        "uyeler": [{"ad": "Can Demir", "unvan": "Öğrenci"}],
    }

    author = _author(_export(tmp_path, proje, user_profile=None))

    assert author == "Can Demir"
    assert "Öğrenci" not in author


def test_latex_duplike_author_eklenmez(tmp_path):
    """Aynı ad iki kez (farklı unvanla) listelenmişse tek author yazar."""
    proje = {
        "ad": "P",
        "uyeler": [
            {"ad": "Ali Veli", "unvan": "Dr."},
            {"ad": "ali veli", "unvan": "Prof. Dr."},
        ],
    }

    author = _author(_export(tmp_path, proje, user_profile=None))

    assert author.count("Ali Veli") == 1
    assert "Prof. Dr. Ali Veli" not in author


def test_latex_profil_uye_ayni_kisi_duplike_olmaz(tmp_path):
    """Profil adı üye listesindeyse: profil ayrı girilmez, canlı unvan kullanılır."""
    proje = {
        "ad": "P",
        "uyeler": [{"ad": "Ali Veli", "unvan": "Doç. Dr."}],
    }
    profil = {"title": "Dr.", "name": "Ali Veli", "institute": "", "orcid": ""}

    author = _author(_export(tmp_path, proje, user_profile=profil))

    assert author.count("Ali Veli") == 1
    # Canlı unvan (profil) üye kaydındaki eski unvanı ezmez → "Dr. Ali Veli"
    assert "Dr. Ali Veli" in author
    assert "Doç. Dr." not in author


def test_latex_eski_path_arastirmacilar_string_korunur(tmp_path):
    """uyeler alanı yoksa eski arastirmacilar string'i unvanlarıyla birlikte yazar."""
    proje = {
        "ad": "Eski Proje",
        "uyeler": None,
        "arastirmacilar": "Prof. Dr. Ali Veli, Yrd. Doç. Dr. Ayşe Yılmaz, Ben",
    }

    author = _author(_export(tmp_path, proje))

    assert "Prof. Dr. Ali Veli" in author
    assert "Yrd. Doç. Dr. Ayşe Yılmaz" in author
    assert "Ben" not in author.split("\\and")  # sadece author listesinde değil, parçalarda da yok
    # "Ben" tek başına bir parça olmamalı
    parcalar = [x.strip() for x in author.split("\\and")]
    assert "Ben" not in parcalar


def test_latex_profil_ogrenci_unvanı_title_siz(tmp_path):
    proje = {"ad": "P", "uyeler": [], "arastirmacilar": ""}
    profil = {"title": "Öğrenci", "name": "Can Öztürk", "institute": "", "orcid": ""}

    author = _author(_export(tmp_path, proje, user_profile=profil))

    assert author == "Can Öztürk"
    assert "Öğrenci" not in author


def test_latex_yazar_yok_belirtilmemis(tmp_path):
    proje = {"ad": "P", "uyeler": [], "arastirmacilar": ""}

    author = _author(_export(tmp_path, proje, user_profile=None))

    assert author == "Belirtilmemiş"


def test_latex_unvanli_profil_uye_olmayan(tmp_path):
    """Profil üye listesinde değilse profil (unvanlı) ilk author olur."""
    proje = {"ad": "P", "uyeler": [{"ad": "Ayşe", "unvan": "Dr."}]}
    profil = {"title": "Prof. Dr.", "name": "Mehmet Kaya",
              "institute": "ITÜ", "orcid": "0000-0001"}

    author = _author(_export(tmp_path, proje, user_profile=profil))

    parcalar = [x.strip() for x in author.split("\\and")]
    assert parcalar[0].startswith("Prof. Dr. Mehmet Kaya")
    assert "ITÜ" in parcalar[0]
    assert "ORCID: 0000-0001" in parcalar[0]
    assert "Dr. Ayşe" in parcalar


# ═══════════════════════════════════════════════════════════════════════════
# AbstractGenerator.collect_project_data — Araştırmacılar satırı title'sız
# ═══════════════════════════════════════════════════════════════════════════
def test_abstract_uyeler_varsa_display_liste_titlesiz():
    proje = {
        "ad": "P",
        "uyeler": [
            {"ad": "Ayşe Yılmaz", "unvan": "Prof. Dr."},
            {"ad": "Hakan Öz", "unvan": "Öğrenci"},
        ],
    }

    ctx = AbstractGenerator.collect_project_data(proje)

    assert "Araştırmacılar: Ayşe Yılmaz, Hakan Öz" in ctx
    assert "Prof. Dr." not in ctx
    assert "Öğrenci" not in ctx


def test_abstract_uyeler_yoksa_eski_string_unvan_temizlenir():
    proje = {"ad": "P", "arastirmacilar": "Prof. Dr. Ali Veli, Öğrenci Ayşe Yılmaz"}

    ctx = AbstractGenerator.collect_project_data(proje)

    assert "Araştırmacılar: Ali Veli, Ayşe Yılmaz" in ctx
    assert "Prof. Dr." not in ctx
    assert "Öğrenci" not in ctx


def test_abstract_arastirmacilar_yok_belirtilmemis():
    ctx = AbstractGenerator.collect_project_data({"ad": "P"})

    assert "Araştırmacılar: Belirtilmemiş" in ctx
