"""core/doe_engine.py modülü için kapsamlı birim ve sınır durum testleri."""

from __future__ import annotations

from collections import Counter
import math

import pytest

from core.doe_engine import (
    cohen_d_hesapla,
    cohen_f_hesapla,
    etik_gerekce_metni,
    guc_analizi_hesapla,
    korleme_kodu_uret,
    plaka_yerlesimi_olustur,
    randomize_blok,
    tam_faktoriyel,
)


# ---------------------------------------------------------------------------
# Etki büyüklüğü testleri: cohen_d_hesapla & cohen_f_hesapla
# ---------------------------------------------------------------------------


class TestEtkiBuyuklugu:
    def test_cohen_d_tek_sd(self) -> None:
        assert cohen_d_hesapla(10.0, 12.0, 2.0) == pytest.approx(1.0)
        assert cohen_d_hesapla(12.0, 10.0, 2.0) == pytest.approx(1.0)
        assert cohen_d_hesapla(5.0, 5.0, 1.5) == pytest.approx(0.0)

    def test_cohen_d_iki_sd_birlesik(self) -> None:
        # payda = sqrt((3^2 + 4^2) / 2) = sqrt(12.5)
        beklenen = 5.0 / math.sqrt(12.5)
        assert cohen_d_hesapla(15.0, 10.0, 3.0, 4.0) == pytest.approx(beklenen)

    @pytest.mark.parametrize(
        "sd1, sd2",
        [
            (0.0, None),
            (-1.0, None),
            (2.0, 0.0),
            (2.0, -0.5),
        ],
    )
    def test_cohen_d_gecersiz_sd_value_error(self, sd1: float, sd2: float | None) -> None:
        with pytest.raises(ValueError):
            cohen_d_hesapla(10.0, 12.0, sd1, sd2)

    def test_cohen_f_hesaplama(self) -> None:
        # Ortalamalar [10, 12, 14] -> genel=12, var = (4 + 0 + 4)/3 = 8/3
        beklenen = math.sqrt(8.0 / 3.0) / 2.0
        assert cohen_f_hesapla([10.0, 12.0, 14.0], 2.0) == pytest.approx(beklenen)
        assert cohen_f_hesapla([7.0, 7.0, 7.0], 1.2) == pytest.approx(0.0)

    @pytest.mark.parametrize(
        "ortalamalar, ortak_sd",
        [
            ([], 1.0),
            ([10.0], 1.0),
            ([10.0, 12.0], 0.0),
            ([10.0, 12.0], -2.0),
        ],
    )
    def test_cohen_f_gecersiz_girdi_value_error(
        self, ortalamalar: list[float], ortak_sd: float
    ) -> None:
        with pytest.raises(ValueError):
            cohen_f_hesapla(ortalamalar, ortak_sd)


# ---------------------------------------------------------------------------
# Güç analizi testleri: guc_analizi_hesapla
# ---------------------------------------------------------------------------


class TestGucAnalizi:
    @pytest.mark.parametrize(
        "test_tipi, ekstra, beklenen_carpan",
        [
            ("t_ind", {}, 2),
            ("t_paired", {}, 1),
            ("anova", {"grup_sayisi": 4}, 4),
            ("chi2", {"df": 3}, 1),
            ("prop", {}, 2),
        ],
    )
    def test_n_hesaplama_tum_testler(
        self, test_tipi: str, ekstra: dict, beklenen_carpan: int
    ) -> None:
        sonuc = guc_analizi_hesapla(
            test_tipi=test_tipi,
            etki_buyuklugu=0.5,
            alpha=0.05,
            guc=0.80,
            n=None,
            **ekstra,
        )
        assert sonuc["test_tipi"] == test_tipi
        assert sonuc["guc"] == pytest.approx(0.80)
        assert isinstance(sonuc["n_per_group"], int)
        assert sonuc["n_per_group"] >= 2
        assert sonuc["toplam_n"] == sonuc["n_per_group"] * beklenen_carpan

        # Bulunan n ile geri beslemede hedef güce ulaşılmalı
        kontrol = guc_analizi_hesapla(
            test_tipi=test_tipi,
            etki_buyuklugu=0.5,
            alpha=0.05,
            guc=None,
            n=sonuc["n_per_group"],
            **ekstra,
        )
        assert kontrol["guc"] >= 0.80 - 1e-9

    @pytest.mark.parametrize(
        "test_tipi, ekstra",
        [
            ("t_ind", {}),
            ("t_paired", {}),
            ("anova", {"grup_sayisi": 3}),
            ("chi2", {"df": 2}),
            ("prop", {}),
        ],
    )
    def test_guc_hesaplama_tum_testler(self, test_tipi: str, ekstra: dict) -> None:
        sonuc = guc_analizi_hesapla(
            test_tipi=test_tipi,
            etki_buyuklugu=0.5,
            alpha=0.05,
            guc=None,
            n=30,
            **ekstra,
        )
        assert sonuc["test_tipi"] == test_tipi
        assert 0.0 < sonuc["guc"] < 1.0
        assert sonuc["n_per_group"] == 30

    def test_buyuk_etki_daha_kucuk_n_gerektirir(self) -> None:
        kucuk_etki = guc_analizi_hesapla("t_ind", etki_buyuklugu=0.3, guc=0.80, n=None)
        buyuk_etki = guc_analizi_hesapla("t_ind", etki_buyuklugu=0.8, guc=0.80, n=None)
        assert buyuk_etki["n_per_group"] < kucuk_etki["n_per_group"]

    @pytest.mark.parametrize(
        "kwargs",
        [
            {"test_tipi": "bilinmeyen", "etki_buyuklugu": 0.5, "guc": 0.8, "n": None},
            {"test_tipi": "t_ind", "etki_buyuklugu": 0.0, "guc": 0.8, "n": None},
            {"test_tipi": "t_ind", "etki_buyuklugu": -0.4, "guc": 0.8, "n": None},
            {"test_tipi": "t_ind", "etki_buyuklugu": 0.5, "alpha": 0.0, "guc": 0.8, "n": None},
            {"test_tipi": "t_ind", "etki_buyuklugu": 0.5, "alpha": 1.0, "guc": 0.8, "n": None},
            {"test_tipi": "t_ind", "etki_buyuklugu": 0.5, "guc": None, "n": None},
            {"test_tipi": "t_ind", "etki_buyuklugu": 0.5, "guc": 0.8, "n": 20},
            {"test_tipi": "t_ind", "etki_buyuklugu": 0.5, "guc": 0.0, "n": None},
            {"test_tipi": "t_ind", "etki_buyuklugu": 0.5, "guc": 1.0, "n": None},
            {"test_tipi": "t_ind", "etki_buyuklugu": 0.5, "guc": None, "n": 1},
            {"test_tipi": "anova", "etki_buyuklugu": 0.5, "guc": 0.8, "n": None, "grup_sayisi": 1},
            {"test_tipi": "chi2", "etki_buyuklugu": 0.5, "guc": 0.8, "n": None, "df": 0},
        ],
    )
    def test_gecersiz_girdiler_value_error(self, kwargs: dict) -> None:
        with pytest.raises(ValueError):
            guc_analizi_hesapla(**kwargs)


# ---------------------------------------------------------------------------
# Tam faktöriyel testleri
# ---------------------------------------------------------------------------


class TestTamFaktoriyel:
    def test_kombinasyon_sayisi_ve_icerik(self) -> None:
        faktorler = {
            "doz": ["10uM", "50uM"],
            "sure": [24, 48, 72],
            "ortam": ["A", "B"],
        }
        sonuc = tam_faktoriyel(faktorler)
        assert len(sonuc) == 2 * 3 * 2
        # Tüm kombinasyonlar benzersiz ve beklenen anahtarlara sahip olmalı
        anahtarlar = set(faktorler.keys())
        gorulen = set()
        for satir in sonuc:
            assert set(satir.keys()) == anahtarlar
            assert satir["doz"] in faktorler["doz"]
            assert satir["sure"] in faktorler["sure"]
            assert satir["ortam"] in faktorler["ortam"]
            gorulen.add((satir["doz"], satir["sure"], satir["ortam"]))
        assert len(gorulen) == 12

    def test_bos_faktor_sozlugu(self) -> None:
        assert tam_faktoriyel({}) == []

    def test_bos_seviye_listesi_value_error(self) -> None:
        with pytest.raises(ValueError):
            tam_faktoriyel({"doz": ["10uM"], "sure": []})


# ---------------------------------------------------------------------------
# Blok randomizasyonu & körleme kodu testleri
# ---------------------------------------------------------------------------


class TestRandomizasyonVeKorleme:
    def test_randomize_blok_tekrarlanabilirlik_ve_denge(self) -> None:
        gruplar = ["Kontrol", "Doz_1", "Doz_2", "Doz_3"]
        s1 = randomize_blok(gruplar, blok_sayisi=5, tohum=123)
        s2 = randomize_blok(gruplar, blok_sayisi=5, tohum=123)
        s_farkli = randomize_blok(gruplar, blok_sayisi=5, tohum=999)

        assert s1 == s2
        assert [x["grup"] for x in s1] != [x["grup"] for x in s_farkli]
        assert len(s1) == 4 * 5
        assert [x["sira"] for x in s1] == list(range(1, 21))

        # Her blok dengeli olmalı
        for blok_no in range(1, 6):
            blok_ogeleri = [x for x in s1 if x["blok"] == blok_no]
            assert [x["blok_ici_sira"] for x in blok_ogeleri] == [1, 2, 3, 4]
            assert Counter(x["grup"] for x in blok_ogeleri) == Counter(gruplar)

    def test_randomize_blok_gecersiz_girdi(self) -> None:
        with pytest.raises(ValueError):
            randomize_blok([], blok_sayisi=3)
        with pytest.raises(ValueError):
            randomize_blok(["A", "B"], blok_sayisi=0)

    def test_korleme_kodu_uret_tekrarlanabilir_ve_benzersiz(self) -> None:
        k1 = korleme_kodu_uret(20, tohum=77, onek="LAB")
        k2 = korleme_kodu_uret(20, tohum=77, onek="LAB")
        k_farkli = korleme_kodu_uret(20, tohum=88, onek="LAB")

        assert k1 == k2
        assert [x["kod"] for x in k1] != [x["kod"] for x in k_farkli]
        assert [x["sira"] for x in k1] == list(range(1, 21))
        kodlar = [x["kod"] for x in k1]
        assert len(set(kodlar)) == 20
        assert all(kod.startswith("LAB-") for kod in kodlar)

    def test_korleme_kodu_gecersiz_n(self) -> None:
        with pytest.raises(ValueError):
            korleme_kodu_uret(0)


# ---------------------------------------------------------------------------
# Plaka yerleşimi testleri
# ---------------------------------------------------------------------------


class TestPlakaYerlesimi:
    def test_kenar_bos_dis_ceper_none_ve_tekrarlanabilirlik(self) -> None:
        grup_sayilari = {"Kontrol": 12, "Tedavi_A": 12, "Tedavi_B": 12}
        p1 = plaka_yerlesimi_olustur(
            grup_sayilari, satir=8, sutun=12, kenar_bos=True, tohum=42, deneme_sayisi=20
        )
        p2 = plaka_yerlesimi_olustur(
            grup_sayilari, satir=8, sutun=12, kenar_bos=True, tohum=42, deneme_sayisi=20
        )
        assert p1 == p2
        assert len(p1["hucreler"]) == 8 * 12

        # Dış çeper hücreleri (satır 1/8 veya sütun 1/12) None olmalı
        for hucre in p1["hucreler"]:
            if (
                hucre["satir"] in (1, 8)
                or hucre["sutun"] in (1, 12)
            ):
                assert hucre["grup"] is None

        # Toplam atanan grup sayıları korunmalı
        sayim = Counter(h["grup"] for h in p1["hucreler"] if h["grup"] is not None)
        assert dict(sayim) == grup_sayilari

    def test_kenar_bos_false_tam_kapasite(self) -> None:
        p = plaka_yerlesimi_olustur(
            {"A": 6, "B": 6}, satir=3, sutun=4, kenar_bos=False, tohum=10, deneme_sayisi=5
        )
        sayim = Counter(h["grup"] for h in p["hucreler"])
        assert sayim["A"] == 6
        assert sayim["B"] == 6
        assert sayim[None] == 0

    def test_kapasite_asimi_value_error(self) -> None:
        # 8x12 plakada kenar_bos=True iken 6*10 = 60 kuyu kullanılabilir
        with pytest.raises(ValueError):
            plaka_yerlesimi_olustur(
                {"A": 31, "B": 30}, satir=8, sutun=12, kenar_bos=True
            )

    @pytest.mark.parametrize(
        "kwargs",
        [
            {"grup_sayilari": {"A": 1}, "satir": 0, "sutun": 4},
            {"grup_sayilari": {"A": 1}, "satir": 4, "sutun": 0},
            {"grup_sayilari": {"A": 1}, "deneme_sayisi": 0},
            {"grup_sayilari": {"A": -1}, "satir": 4, "sutun": 4},
        ],
    )
    def test_plaka_gecersiz_parametreler(self, kwargs: dict) -> None:
        with pytest.raises(ValueError):
            plaka_yerlesimi_olustur(**kwargs)


# ---------------------------------------------------------------------------
# Etik gerekçe metni testi
# ---------------------------------------------------------------------------


class TestEtikGerekceMetni:
    def test_etik_gerekce_icerik(self) -> None:
        sonuc = guc_analizi_hesapla("anova", etki_buyuklugu=0.4, alpha=0.05, guc=0.80, grup_sayisi=3)
        metin = etik_gerekce_metni(sonuc, "anova", alpha=0.05, guc=0.80, etki=0.4)

        assert "Tek Yönlü Varyans Analizi (ANOVA)" in metin
        assert "α = 0.050" in metin
        assert "1 - β) = 0.80" in metin
        assert "%80" in metin
        assert "0.400" in metin
        assert f"n = {sonuc['n_per_group']}" in metin
        assert f"N = {sonuc['toplam_n']}" in metin
        assert "3 grup" in metin
        assert "3R" in metin

    def test_etik_gerekce_bilinmeyen_test_tipi_fallback(self) -> None:
        metin = etik_gerekce_metni(
            {"n_per_group": 10, "toplam_n": 20, "grup_sayisi": 2},
            test_tipi="ozel_test",
            alpha=0.01,
            guc=0.90,
            etki=0.5,
        )
        assert "ozel_test" in metin
        assert "α = 0.010" in metin
