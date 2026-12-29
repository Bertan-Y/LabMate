"""core.instrument_import ve core.assay_analysis modülleri için kapsamlı birim ve entegrasyon testleri."""

from __future__ import annotations

import hashlib
import math
import os
import stat
from pathlib import Path

import openpyxl
import pytest

from core.assay_analysis import (
    bilinmeyen_hesapla,
    plaka_blank_cikar,
    qpcr_ddct_hesapla,
    standart_egri_uydur,
)
from core.instrument_import import (
    EslemeSablonu,
    dosya_ayristir,
    dosya_deney_esle,
    ham_veri_dogrula,
    ham_veri_kaydet,
    ondalik_donustur,
)


# ---------------------------------------------------------------------------
# ondalik_donustur testleri
# ---------------------------------------------------------------------------


class TestOndalikDonustur:
    def test_noktali_ve_sayisal_degerler(self):
        assert ondalik_donustur("12.34") == pytest.approx(12.34)
        assert ondalik_donustur("-0.5") == pytest.approx(-0.5)
        assert ondalik_donustur(42) == pytest.approx(42.0)
        assert ondalik_donustur(3.1415) == pytest.approx(3.1415)
        assert ondalik_donustur("1e-3") == pytest.approx(0.001)

    def test_virgullu_degerler(self):
        assert ondalik_donustur("12,34") == pytest.approx(12.34)
        assert ondalik_donustur("-0,75") == pytest.approx(-0.75)
        assert ondalik_donustur("  1 234,56  ") == pytest.approx(1234.56)
        assert ondalik_donustur("1\u00a0234,56") == pytest.approx(1234.56)

    def test_binlik_ayiricili_degerler(self):
        # Türkçe biçim: nokta binlik, virgül ondalık
        assert ondalik_donustur("1.234,56") == pytest.approx(1234.56)
        assert ondalik_donustur("12.345.678,9") == pytest.approx(12345678.9)
        # ABD biçim: virgül binlik, nokta ondalık
        assert ondalik_donustur("1,234.56") == pytest.approx(1234.56)
        assert ondalik_donustur("1,234,567") == pytest.approx(1234567.0)
        assert ondalik_donustur("1.234.567") == pytest.approx(1234567.0)

    def test_bos_ve_gecersiz_degerler(self):
        assert ondalik_donustur(None) is None
        assert ondalik_donustur("") is None
        assert ondalik_donustur("   ") is None
        assert ondalik_donustur(True) is None
        assert ondalik_donustur(False) is None
        assert ondalik_donustur(float("nan")) is None
        assert ondalik_donustur(float("inf")) is None
        assert ondalik_donustur(float("-inf")) is None
        assert ondalik_donustur("abc") is None
        assert ondalik_donustur("12,34,56", ondalik=",") is None
        assert ondalik_donustur("12.34.56", ondalik=".") is None


# ---------------------------------------------------------------------------
# dosya_ayristir testleri
# ---------------------------------------------------------------------------


class TestDosyaAyristir:
    def test_turkce_noktali_virgullu_csv(self, tmp_path: Path):
        csv_dosya = tmp_path / "turkce_olcum.csv"
        csv_dosya.write_text(
            "Kuyu;Örnek Kodu;Absorbans;Konsantrasyon\n"
            "A1;001;0,452;12,50\n"
            "A2;ORNEK-2;1234,56;100,00\n",
            encoding="utf-8",
        )

        sonuc = dosya_ayristir(str(csv_dosya))
        assert sonuc["kolonlar"] == ["Kuyu", "Örnek Kodu", "Absorbans", "Konsantrasyon"]
        assert len(sonuc["satirlar"]) == 2

        ilk = sonuc["satirlar"][0]
        assert ilk["Kuyu"] == "A1"
        assert ilk["Örnek Kodu"] == "001"  # Baştaki sıfır korunur
        assert ilk["Absorbans"] == pytest.approx(0.452)
        assert ilk["Konsantrasyon"] == pytest.approx(12.5)

        ikinci = sonuc["satirlar"][1]
        assert ikinci["Absorbans"] == pytest.approx(1234.56)
        assert ikinci["Konsantrasyon"] == pytest.approx(100.0)

        # Şablon ile binlik ayırıcılı değer kolonu dönüştürülür
        csv_binlik = tmp_path / "turkce_binlik.csv"
        csv_binlik.write_text(
            "Kuyu;Absorbans\n"
            "A1;1.234,56\n",
            encoding="utf-8",
        )
        sablon = {"ad": "TR", "ayirici": ";", "ondalik": ",", "deger_kolonlari": ["Absorbans"]}
        sonuc_sablon = dosya_ayristir(str(csv_binlik), sablon=sablon)
        assert sonuc_sablon["satirlar"][0]["Absorbans"] == pytest.approx(1234.56)

    def test_xlsx_ayristir_openpyxl(self, tmp_path: Path):
        xlsx_dosya = tmp_path / "plaka.xlsx"
        kitap = openpyxl.Workbook()
        sayfa = kitap.active
        sayfa.title = "Sonuclar"
        sayfa.append(["Kuyu", "Ornek", "OD450"])
        sayfa.append(["B1", "EXP-101", 0.315])
        sayfa.append(["B2", "EXP-102", "0,625"])
        kitap.save(xlsx_dosya)
        kitap.close()

        sablon = EslemeSablonu(
            ad="Plaka",
            ondalik=",",
            kuyu_kolonu="Kuyu",
            ornek_kolonu="Ornek",
            deger_kolonlari=["OD450"],
        )
        sonuc = dosya_ayristir(str(xlsx_dosya), sablon=sablon)
        assert sonuc["kolonlar"] == ["Kuyu", "Ornek", "OD450"]
        assert len(sonuc["satirlar"]) == 2
        assert sonuc["satirlar"][0] == {"Kuyu": "B1", "Ornek": "EXP-101", "OD450": pytest.approx(0.315)}
        assert sonuc["satirlar"][1] == {"Kuyu": "B2", "Ornek": "EXP-102", "OD450": pytest.approx(0.625)}

    def test_path_traversal_ve_guvenlik_reddi(self, tmp_path: Path):
        with pytest.raises(ValueError, match="Güvenlik ihlali"):
            dosya_ayristir(str(tmp_path / ".." / "gizli.csv"))

        with pytest.raises(ValueError, match="Güvenlik ihlali"):
            dosya_ayristir("../etc/passwd")

        with pytest.raises(ValueError, match="null bayt"):
            dosya_ayristir("dosya\x00.csv")

        with pytest.raises(ValueError, match="boş"):
            dosya_ayristir("   ")

    def test_olmayan_dosya_ve_desteklenmeyen_uzanti(self, tmp_path: Path):
        with pytest.raises(FileNotFoundError):
            dosya_ayristir(str(tmp_path / "yok.csv"))

        bilinmeyen = tmp_path / "veri.json"
        bilinmeyen.write_text("{}", encoding="utf-8")
        with pytest.raises(ValueError, match="Desteklenmeyen dosya uzantısı"):
            dosya_ayristir(str(bilinmeyen))


# ---------------------------------------------------------------------------
# dosya_deney_esle testleri
# ---------------------------------------------------------------------------


class TestDosyaDeneyEsle:
    def test_dosya_adindan_buyuk_kucuk_harf_duyarsiz_tam_token(self):
        kodlar = ["EXP1", "EXP10", "PCR-2026"]
        assert dosya_deney_esle("cihaz_exp10_sonuc.csv", [], kodlar) == "EXP10"
        assert dosya_deney_esle("/tmp/pcr-2026.xlsx", [], kodlar) == "PCR-2026"
        # Tam token olmayan alt-dizge eşleşmemeli
        assert dosya_deney_esle("EXP100_sonuc.csv", [], kodlar) is None

    def test_satir_iceriginden_tam_token_eslesmesi(self):
        satirlar = [
            {"Kuyu": "A1", "Not": "kalibrasyon"},
            {"Kuyu": "A2", "Not": "Deney: lab-042 tekrar"},
        ]
        kodlar = ["LAB-04", "LAB-042"]
        assert dosya_deney_esle("bilinmeyen.csv", satirlar, kodlar) == "LAB-042"

    def test_eslesme_yok_veya_bos_liste(self):
        assert dosya_deney_esle("dosya.csv", [{"a": "EXP999"}], ["EXP99"]) is None
        assert dosya_deney_esle("EXP1.csv", [], []) is None


# ---------------------------------------------------------------------------
# ham_veri_kaydet ve ham_veri_dogrula testleri
# ---------------------------------------------------------------------------


class TestHamVeriArsivleme:
    def test_kaydet_salt_okunur_ve_sha256_dogrula(self, tmp_path: Path):
        kaynak = tmp_path / "ornek cihaz.csv"
        icerik = b"Kuyu;Deger\nA1;1,23\n"
        kaynak.write_bytes(icerik)
        arsiv_dizini = tmp_path / "arsiv"

        sonuc = ham_veri_kaydet(str(arsiv_dizini), str(kaynak))
        arsiv_dosya = Path(sonuc["dosya"])

        beklenen_hash = hashlib.sha256(icerik).hexdigest()
        assert sonuc["sha256"] == beklenen_hash
        assert sonuc["boyut"] == len(icerik)
        assert arsiv_dosya.exists()
        assert stat.S_IMODE(os.stat(arsiv_dosya).st_mode) == 0o444
        assert ham_veri_dogrula(str(arsiv_dosya), beklenen_hash) is True
        assert ham_veri_dogrula(str(arsiv_dosya), beklenen_hash.upper()) is True

        # Aynı dosya tekrar kaydedildiğinde mevcut arşiv kaydı korunur
        tekrar = ham_veri_kaydet(str(arsiv_dizini), str(kaynak))
        assert tekrar == sonuc

    def test_bozulmus_dosya_dogrulama_false(self, tmp_path: Path):
        kaynak = tmp_path / "olcum.csv"
        kaynak.write_bytes(b"A1;0.5\n")
        arsiv_dizini = tmp_path / "arsiv"

        sonuc = ham_veri_kaydet(str(arsiv_dizini), str(kaynak))
        arsiv_dosya = Path(sonuc["dosya"])

        # Salt okunur izni geçici açıp içeriği boz
        os.chmod(arsiv_dosya, 0o600)
        arsiv_dosya.write_bytes(b"A1;9.9\n")
        os.chmod(arsiv_dosya, 0o444)

        assert ham_veri_dogrula(str(arsiv_dosya), sonuc["sha256"]) is False
        assert ham_veri_dogrula(str(arsiv_dosya), "") is False
        assert ham_veri_dogrula(str(tmp_path / ".." / "x"), sonuc["sha256"]) is False
        assert ham_veri_dogrula(str(tmp_path / "olmayan.csv"), sonuc["sha256"]) is False


# ---------------------------------------------------------------------------
# plaka_blank_cikar testleri
# ---------------------------------------------------------------------------


class TestPlakaBlankCikar:
    def test_sifira_kirpma_acik_ve_kapali(self):
        matris = [
            [0.05, 0.20],
            [0.10, 0.50],
        ]
        blanklar = [0.08, 0.12]  # ortalama = 0.10

        kirpili = plaka_blank_cikar(matris, blanklar, sifira_kirp=True)
        assert kirpili["blank_ortalama"] == pytest.approx(0.10)
        assert kirpili["matris"][0] == pytest.approx([0.0, 0.10])
        assert kirpili["matris"][1] == pytest.approx([0.0, 0.40])
        assert kirpili["min"] == pytest.approx(0.0)
        assert kirpili["max"] == pytest.approx(0.40)
        assert kirpili["ortalama"] == pytest.approx((0.0 + 0.10 + 0.0 + 0.40) / 4.0)

        kirpisiz = plaka_blank_cikar(matris, blanklar, sifira_kirp=False)
        assert kirpisiz["matris"][0] == pytest.approx([-0.05, 0.10])
        assert kirpisiz["min"] == pytest.approx(-0.05)
        assert kirpisiz["max"] == pytest.approx(0.40)
        assert kirpisiz["ortalama"] == pytest.approx((-0.05 + 0.10 + 0.0 + 0.40) / 4.0)

    def test_gecersiz_girdiler(self):
        with pytest.raises(ValueError):
            plaka_blank_cikar([], [0.1])
        with pytest.raises(ValueError):
            plaka_blank_cikar([[0.1]], [])
        with pytest.raises(ValueError):
            plaka_blank_cikar([[float("nan")]], [0.1])


# ---------------------------------------------------------------------------
# standart_egri_uydur ve bilinmeyen_hesapla testleri
# ---------------------------------------------------------------------------


class TestStandartEgriVeBilinmeyen:
    def test_sentetik_dogrusal_egri_ve_lod_loq(self):
        x = [0.0, 1.0, 2.0, 4.0, 8.0, 16.0]
        # Küçük gürültülü doğrusal veri: y ≈ 2.5*x + 0.1
        y = [0.10, 2.61, 5.09, 10.12, 20.08, 40.11]

        egri = standart_egri_uydur(x, y, model="linear")
        assert egri["model"] == "linear"
        assert egri["r2"] > 0.999
        assert egri["egim"] == pytest.approx(2.5, abs=0.02)
        assert egri["kesim"] == pytest.approx(0.1, abs=0.05)
        assert egri["lod"] is not None and egri["lod"] > 0.0
        assert egri["loq"] == pytest.approx(egri["lod"] * (10.0 / 3.3), rel=1e-6)

        tahminler = bilinmeyen_hesapla(egri, [2.60, 10.10, 20.10])
        assert tahminler[0] == pytest.approx(1.0, abs=0.05)
        assert tahminler[1] == pytest.approx(4.0, abs=0.05)
        assert tahminler[2] == pytest.approx(8.0, abs=0.05)

    def test_sentetik_4pl_egri_ve_geri_tahmin(self):
        # Gerçek 4PL parametreleri: a=0.05, b=1.5, c=50.0, d=2.5
        a, b, c, d = 0.05, 1.5, 50.0, 2.5
        x = [0.0, 1.0, 5.0, 15.0, 50.0, 150.0, 500.0, 1500.0]
        y = [d + (a - d) / (1.0 + (xi / c) ** b) if xi > 0 else a for xi in x]

        egri = standart_egri_uydur(x, y, model="4pl")
        assert egri["model"] == "4pl"
        assert egri["r2"] > 0.99

        test_konsantrasyonlar = [5.0, 25.0, 50.0, 200.0]
        test_y = [d + (a - d) / (1.0 + (xi / c) ** b) for xi in test_konsantrasyonlar]
        tahminler = bilinmeyen_hesapla(egri, test_y)

        for beklenen, bulunan in zip(test_konsantrasyonlar, tahminler):
            assert bulunan is not None
            assert bulunan == pytest.approx(beklenen, rel=1e-3)

        # Aralık dışı ve geçersiz değerler None dönmeli
        aralik_disi = bilinmeyen_hesapla(egri, [3.0, None, float("nan")])
        assert aralik_disi == [None, None, None]

    def test_egri_hata_durumlari(self):
        with pytest.raises(ValueError):
            standart_egri_uydur([1.0, 2.0], [1.0], model="linear")
        with pytest.raises(ValueError):
            standart_egri_uydur([1.0], [2.0], model="linear")
        with pytest.raises(ValueError):
            standart_egri_uydur([1.0, 2.0, 3.0], [0.1, 0.2, 0.3], model="4pl")
        with pytest.raises(ValueError):
            standart_egri_uydur([-1.0, 1.0, 2.0, 3.0], [0.1, 0.2, 0.3, 0.4], model="4pl")
        with pytest.raises(ValueError):
            standart_egri_uydur([1.0, 2.0], [1.0, 2.0], model="kuadratik")


# ---------------------------------------------------------------------------
# qpcr_ddct_hesapla testleri
# ---------------------------------------------------------------------------


class TestQpcrDdctHesapla:
    def test_bilinen_ct_degerleriyle_kat_degisimi(self):
        # Kontrol: GAPDH Ct=20.0, HedefGen Ct=25.0 -> dCt = 5.0
        # Tedavi1: GAPDH Ct=20.0, HedefGen Ct=24.0 -> dCt = 4.0 -> ddCt = -1.0 -> 2^1 = 2.0 kat
        # Tedavi2: GAPDH Ct=20.0, HedefGen Ct=26.0 -> dCt = 6.0 -> ddCt = +1.0 -> 2^-1 = 0.5 kat
        olcumler = [
            {"ornek": "K1", "grup": "Kontrol", "gen": "GAPDH", "ct": 19.5},
            {"ornek": "K1", "grup": "Kontrol", "gen": "GAPDH", "ct": 20.5},  # ort = 20.0
            {"ornek": "K1", "grup": "Kontrol", "gen": "HedefGen", "ct": 25.0},
            {"ornek": "T1", "grup": "Tedavi", "gen": "GAPDH", "ct": 20.0},
            {"ornek": "T1", "grup": "Tedavi", "gen": "HedefGen", "ct": 24.0},
            {"ornek": "T2", "grup": "Tedavi", "gen": "GAPDH", "ct": 20.0},
            {"ornek": "T2", "grup": "Tedavi", "gen": "HedefGen", "ct": 26.0},
        ]

        sonuclar = qpcr_ddct_hesapla(olcumler, kontrol_grubu="Kontrol", referans_gen="GAPDH")
        indeks = {(s["ornek"], s["gen"]): s for s in sonuclar}

        assert indeks[("K1", "GAPDH")]["ortalama_ct"] == pytest.approx(20.0)
        assert indeks[("K1", "HedefGen")]["delta_ct"] == pytest.approx(5.0)
        assert indeks[("K1", "HedefGen")]["delta_delta_ct"] == pytest.approx(0.0)
        assert indeks[("K1", "HedefGen")]["kat_degisimi"] == pytest.approx(1.0)

        assert indeks[("T1", "HedefGen")]["delta_ct"] == pytest.approx(4.0)
        assert indeks[("T1", "HedefGen")]["delta_delta_ct"] == pytest.approx(-1.0)
        assert indeks[("T1", "HedefGen")]["kat_degisimi"] == pytest.approx(2.0)

        assert indeks[("T2", "HedefGen")]["delta_ct"] == pytest.approx(6.0)
        assert indeks[("T2", "HedefGen")]["delta_delta_ct"] == pytest.approx(1.0)
        assert indeks[("T2", "HedefGen")]["kat_degisimi"] == pytest.approx(0.5)

    def test_bos_ve_hatali_qpcr_girdileri(self):
        assert qpcr_ddct_hesapla([], kontrol_grubu="Kontrol", referans_gen="GAPDH") == []

        with pytest.raises(ValueError, match="referans gen"):
            qpcr_ddct_hesapla(
                [{"ornek": "S1", "grup": "Kontrol", "gen": "Hedef", "ct": 22.0}],
                kontrol_grubu="Kontrol",
                referans_gen="GAPDH",
            )

        with pytest.raises(ValueError, match="Kontrol grubu"):
            qpcr_ddct_hesapla(
                [{"ornek": "S1", "grup": "Tedavi", "gen": "GAPDH", "ct": 20.0}],
                kontrol_grubu="Kontrol",
                referans_gen="GAPDH",
            )

        with pytest.raises(ValueError, match="Geçersiz Ct"):
            qpcr_ddct_hesapla(
                [{"ornek": "S1", "grup": "Kontrol", "gen": "GAPDH", "ct": float("nan")}],
                kontrol_grubu="Kontrol",
                referans_gen="GAPDH",
            )
