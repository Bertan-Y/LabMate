"""Hakem yanıt yöneticisi (#22) ve ortak yazarlık/CRediT (#21) modülleri için pytest testleri."""

from __future__ import annotations

from unittest.mock import patch

import pytest

from core.coauthor_credit import (
    CREDIT_ROLLERI,
    BolumKilitYoneticisi,
    credit_onerisi_hesapla,
    orcid_dogrula,
    yazar_blogu_latex_uret,
)
from core.event_log import EventLogStore
from core.review_response import (
    hakem_raporunu_bol,
    kategori_oner,
    latex_degisiklik_bagla,
    latex_etiket_satirlari_bul,
    yanit_mektubu_uret,
)


# ---------------------------------------------------------------------------
# core/review_response.py testleri
# ---------------------------------------------------------------------------


def test_hakem_raporunu_bol_coklu_hakem_ve_isaretli_yorumlar() -> None:
    """Çoklu hakem başlıkları, numaralı ve madde işaretli yorumlar doğru ayrıştırılmalı."""
    rapor = """
Reviewer #1:
1. Please fix the typo in the abstract.
2) Clarify the p-value calculation
   for the ANOVA test.

--- Referee 2 ---
- Perform an additional experiment with western blot.
* Check the apparatus calibration protocol.

Hakem 1:
• Örneklem boyutu artırılmalı.
"""
    maddeler = hakem_raporunu_bol(rapor)

    assert len(maddeler) == 5
    assert [m["id"] for m in maddeler] == ["R1.1", "R1.2", "R2.1", "R2.2", "R1.1"]
    assert [m["hakem"] for m in maddeler] == [
        "Hakem 1",
        "Hakem 1",
        "Hakem 2",
        "Hakem 2",
        "Hakem 1",
    ]
    assert maddeler[0]["kategori"] == "editoryal"
    assert maddeler[1]["metin"] == "Clarify the p-value calculation for the ANOVA test."
    assert maddeler[1]["kategori"] == "istatistik"
    assert maddeler[2]["kategori"] == "ek_deney"
    assert maddeler[3]["kategori"] == "yontem"
    assert maddeler[4]["metin"] == "Örneklem boyutu artırılmalı."
    assert maddeler[4]["kategori"] == "istatistik"

    for m in maddeler:
        assert m["durum"] == "bekliyor"
        assert m["sorumlu"] == ""
        assert m["yanit"] == ""
        assert m["sayfa_satir"] == ""


def test_hakem_raporunu_bol_duz_paragraf_fallback_ve_bos_girdi() -> None:
    """Başlıksız ve işaretsiz metin paragraflara bölünmeli, boş metin [] dönmeli."""
    assert hakem_raporunu_bol("") == []
    assert hakem_raporunu_bol("   \n\n  ") == []

    duz_metin = (
        "Birinci paragraf genel bir değerlendirme içerir.\n"
        "İkinci satır aynı paragrafın devamıdır.\n\n"
        "İkinci paragraf yazım ve imla hatalarından bahseder."
    )
    maddeler = hakem_raporunu_bol(duz_metin)
    assert len(maddeler) == 2
    assert maddeler[0]["id"] == "R1.1"
    assert maddeler[0]["hakem"] == "Hakem 1"
    assert "Birinci paragraf" in maddeler[0]["metin"]
    assert "İkinci satır" in maddeler[0]["metin"]
    assert maddeler[1]["id"] == "R1.2"
    assert maddeler[1]["kategori"] == "editoryal"


@pytest.mark.parametrize(
    ("yorum", "beklenen"),
    [
        ("Please fix grammar, spelling and typo errors in caption.", "editoryal"),
        ("We suggest an additional experiment using western blot replicate.", "ek_deney"),
        ("Report the p-value, ANOVA, and confidence interval.", "istatistik"),
        ("Describe the protocol, apparatus calibration, and reagent concentration.", "yontem"),
        ("The manuscript addresses an interesting topic overall.", "genel"),
        ("", "genel"),
        ("   ", "genel"),
    ],
)
def test_kategori_oner_eslesmeleri(yorum: str, beklenen: str) -> None:
    """Tüm deterministik kategori anahtar kelime eşleşmeleri doğru çalışmalı."""
    assert kategori_oner(yorum) == beklenen


def test_latex_degisiklik_bagla_ve_etiket_satirlari_bul() -> None:
    """%<ID> ... %</ID> bağlama ve satır numaralarını bulma 1-indeksli doğru çalışmalı."""
    tex = (
        "\\section{Giris}\n"
        "Ilk satir.\n"
        "Ikinci satir.\n"
        "Ucuncu satir.\n"
        "Dorduncu satir.\n"
    )
    bagli = latex_degisiklik_bagla(tex, "R1.1", 2, 3)
    assert bagli.endswith("\n")
    assert "%<R1.1>\nIlk satir.\nIkinci satir.\n%</R1.1>" in bagli

    # İkinci bir etiket daha ekleyelim (satırlar kaydığı için güncel satır numaralarıyla)
    satir_sayisi = len(bagli.splitlines())
    bagli2 = latex_degisiklik_bagla(bagli, "R2.1", satir_sayisi, satir_sayisi)

    bulunan = latex_etiket_satirlari_bul(bagli2)
    assert bulunan["R1.1"] == [3, 4]
    assert bulunan["R2.1"] == [bagli2.splitlines().index("Dorduncu satir.") + 1]


def test_latex_degisiklik_bagla_hata_durumlari_ve_bos_etiket() -> None:
    """Geçersiz ID veya satır aralıklarında ValueError fırlatılmalı."""
    with pytest.raises(ValueError):
        latex_degisiklik_bagla("satir 1\n", "", 1, 1)
    with pytest.raises(ValueError):
        latex_degisiklik_bagla("satir 1\n", "R1 1", 1, 1)
    with pytest.raises(ValueError):
        latex_degisiklik_bagla("", "R1.1", 1, 1)
    with pytest.raises(ValueError):
        latex_degisiklik_bagla("satir 1\nsatir 2\n", "R1.1", 0, 1)
    with pytest.raises(ValueError):
        latex_degisiklik_bagla("satir 1\nsatir 2\n", "R1.1", 2, 1)
    with pytest.raises(ValueError):
        latex_degisiklik_bagla("satir 1\nsatir 2\n", "R1.1", 1, 5)

    assert latex_etiket_satirlari_bul("") == {}
    assert latex_etiket_satirlari_bul("%<R1.1>\n%</R1.1>\n") == {}


def test_yanit_mektubu_uret_latex_ciktisi() -> None:
    """yanit_mektubu_uret geçerli LaTeX belgesi üretmeli ve özel karakterleri kaçırmalı."""
    maddeler = [
        {
            "id": "R1.1",
            "hakem": "Hakem 1",
            "kategori": "istatistik",
            "durum": "tamamlandi",
            "metin": "Check p < 0.05 & 100% CI_95.",
            "sayfa_satir": "s. 4, satır 12",
            "yanit": "Tablo 1 güncellendi (#2).",
        },
        {
            "id": "R2.1",
            "hakem": "Hakem 2",
            "kategori": "editoryal",
            "durum": "bekliyor",
            "metin": "Fix typo.",
            "sayfa_satir": "",
            "yanit": "",
        },
    ]
    cikti = yanit_mektubu_uret(maddeler, baslik="Revizyon Yanıtı #1")

    assert r"\documentclass[11pt]{article}" in cikti
    assert r"\title{Revizyon Yanıtı \#1}" in cikti
    assert r"\section*{Hakem 1}" in cikti
    assert r"\section*{Hakem 2}" in cikti
    assert r"\subsection*{R1.1 (istatistik -- tamamlandi)}" in cikti
    assert r"Check p < 0.05 \& 100\% CI\_95." in cikti
    assert r"\noindent\textbf{Konum:} s. 4, satır 12\\" in cikti
    assert r"Tablo 1 güncellendi (\#2)." in cikti
    assert r"\textit{[Yan\i t bekleniyor]}" in cikti
    assert cikti.strip().endswith(r"\end{document}")


# ---------------------------------------------------------------------------
# core/coauthor_credit.py testleri
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    ("orcid", "beklenen"),
    [
        ("0000-0002-1825-0097", True),
        ("0000-0002-1694-233X", True),
        (" 0000-0002-1825-0097 ", True),
        ("0000-0002-1825-0098", False),  # yanlış sağlama basamağı
        ("0000-0002-1694-2339", False),  # X olmalıydı
        ("0000000218250097", False),  # tire eksik
        ("0000-0002-1825-009", False),  # kısa
        ("0000-0002-1825-009A", False),  # geçersiz son karakter
        ("", False),
    ],
)
def test_orcid_dogrula(orcid: str, beklenen: bool) -> None:
    """ORCID biçimi ve ISO 7064 Mod 11-2 sağlama basamağı doğrulanmalı."""
    assert orcid_dogrula(orcid) is beklenen


def test_orcid_dogrula_none_ve_hatali_tip() -> None:
    """String olmayan ORCID değerleri False dönmeli."""
    assert orcid_dogrula(None) is False  # type: ignore[arg-type]
    assert orcid_dogrula(123456) is False  # type: ignore[arg-type]


def test_yazar_blogu_latex_uret_authblk_tekillestirme_ve_sorumlu() -> None:
    """authblk formatı, ortak kurum tekilleştirme, ORCID ve sorumlu yazar üretilmeli."""
    assert yazar_blogu_latex_uret([]) == ""

    yazarlar = [
        {
            "ad": "Ayşe Yılmaz",
            "kurumlar": ["İTÜ Kimya", "BioLab"],
            "orcid": "0000-0002-1825-0097",
            "sorumlu": True,
            "eposta": "ayse@itu.edu.tr",
        },
        {
            "ad": "Mehmet Demir",
            "kurum": "İTÜ Kimya",
            "orcid": "0000-0002-1694-233X",
        },
        {
            "ad": "",  # adsız kayıt için \author satırı üretilmemeli
        },
    ]

    latex = yazar_blogu_latex_uret(yazarlar)
    assert r"% Gereksinim: \usepackage{authblk}" in latex
    assert (
        r"\author[1,2,*]{Ayşe Yılmaz\thanks{ORCID: 0000-0002-1825-0097}}"
        in latex
    )
    assert (
        r"\author[1]{Mehmet Demir\thanks{ORCID: 0000-0002-1694-233X}}"
        in latex
    )
    assert latex.count(r"\author") == 2
    assert latex.count(r"\affil[1]{İTÜ Kimya}") == 1
    assert r"\affil[2]{BioLab}" in latex
    assert r"\affil[*]{Sorumlu yazar: Ayşe Yılmaz (ayse@itu.edu.tr)}" in latex


def test_bolum_kilit_yoneticisi_kilit_ve_durum_akisi(tmp_path) -> None:
    """Kilit alma, çakışma engelleme, bırakma, süre dolumu ve durum güncelleme çalışmalı."""
    yonetici = BolumKilitYoneticisi(str(tmp_path), alt_alan="makale_test")

    with patch("core.coauthor_credit._simdi_ms", return_value=1_000_000):
        al1 = yonetici.kilit_al("u1", "giris", sure_sn=60)
        assert al1["basarili"] is True
        assert al1["bitis_ms"] == 1_060_000

        # Başka kullanıcı aynı bölümü kilitli iken alamamalı
        al2 = yonetici.kilit_al("u2", "giris", sure_sn=60)
        assert al2["basarili"] is False
        assert al2["sahip"] == "u1"

        # Aynı kullanıcı kilidi yenileyebilmeli
        al1_yenile = yonetici.kilit_al("u1", "giris", sure_sn=120)
        assert al1_yenile["basarili"] is True
        assert al1_yenile["bitis_ms"] == 1_120_000

        # Başka kullanıcı bırakamaz; sadece sahibi bırakınca serbest kalır
        yonetici.kilit_birak("u2", "giris")
        assert "giris" in yonetici.aktif_kilitler(now_ms=1_010_000)

        yonetici.kilit_birak("u1", "giris")
        assert "giris" not in yonetici.aktif_kilitler(now_ms=1_010_000)

        # Süre dolumu testi: u2 kilidi alır, süre geçince u1 alabilir
        yonetici.kilit_al("u2", "yontem", sure_sn=10)
        assert "yontem" in yonetici.aktif_kilitler(now_ms=1_005_000)
        assert "yontem" not in yonetici.aktif_kilitler(now_ms=1_010_000)

    # Gerçek zaman ilerlediğinde (now_ms >= bitis_ms) u1 kilidi devralabilmeli
    with patch("core.coauthor_credit._simdi_ms", return_value=1_020_000):
        al_devir = yonetici.kilit_al("u1", "yontem", sure_sn=30)
        assert al_devir["basarili"] is True
        assert al_devir["uid"] == "u1"

    # Bölüm durumu güncellemeleri: taslak -> incelemede -> onaylandi
    for durum in ("taslak", "incelemede", "onaylandi"):
        sonuc = yonetici.bolum_durum_guncelle("u1", "giris", durum)
        assert sonuc["basarili"] is True
        assert sonuc["durum"] == durum

    olaylar = EventLogStore.tum_olaylari_oku(str(tmp_path), "makale_test")
    durum_olaylari = [
        o["payload"]["durum"]
        for o in olaylar
        if o.get("tip") == "bolum_durum_guncelle"
    ]
    assert durum_olaylari == ["taslak", "incelemede", "onaylandi"]


def test_bolum_kilit_yoneticisi_gecersiz_parametreler(tmp_path) -> None:
    """Boş bolum_id, sure_sn <= 0 veya boş durum ValueError fırlatmalı."""
    yonetici = BolumKilitYoneticisi(str(tmp_path))
    with pytest.raises(ValueError):
        yonetici.kilit_al("u1", "")
    with pytest.raises(ValueError):
        yonetici.kilit_al("u1", "giris", sure_sn=0)
    with pytest.raises(ValueError):
        yonetici.kilit_birak("u1", "   ")
    with pytest.raises(ValueError):
        yonetici.bolum_durum_guncelle("u1", "", "taslak")
    with pytest.raises(ValueError):
        yonetici.bolum_durum_guncelle("u1", "giris", "")


def test_credit_onerisi_hesapla_rol_matrisi() -> None:
    """Etkinliklerden yazar bazlı CRediT rol matrisi ve sıralı öneriler çıkarılmalı."""
    yazarlar = [
        {"uid": "u1", "ad": "Dr. A"},
        {"uid": "u2", "ad": "Dr. B"},
    ]
    etkinlikler = [
        {"uid": "u1", "tip": "hipotez_olustur"},
        {"uid": "u1", "tip": "istatistik_analiz"},
        {"uid": "u1", "tip": "doe_analiz"},
        {"uid": "u1", "tip": "kod_yaz"},
        {"yazar_id": "u2", "tur": "deney_yap"},
        {"yazar_id": "u2", "eylem": "taslak_yaz"},
        {"kullanici": "u2", "tip": "ozel_revizyon_islemi"},  # anahtar kelime fallback: reviz
        {"uid": "bilinmeyen", "tip": "deney_yap"},  # yazarlar dışında, yoksayılmalı
    ]

    sonuc = credit_onerisi_hesapla(etkinlikler, yazarlar)

    assert set(sonuc["matris"]["u1"].keys()) == set(CREDIT_ROLLERI)
    assert sonuc["matris"]["u1"]["Formal analysis"] == 2
    assert sonuc["matris"]["u1"]["Conceptualization"] == 1
    assert sonuc["matris"]["u1"]["Software"] == 1
    assert sonuc["yazarlar"]["u1"]["toplam_kanit"] == 4
    assert sonuc["yazarlar"]["u1"]["onerilen_roller"] == [
        "Formal analysis",
        "Conceptualization",
        "Software",
    ]

    assert sonuc["matris"]["u2"]["Investigation"] == 1
    assert sonuc["matris"]["u2"]["Writing - original draft"] == 1
    assert sonuc["matris"]["u2"]["Writing - review & editing"] == 1
    assert sonuc["yazarlar"]["u2"]["toplam_kanit"] == 3
    assert sonuc["yazarlar"]["u2"]["onerilen_roller"] == [
        "Investigation",
        "Writing - original draft",
        "Writing - review & editing",
    ]
