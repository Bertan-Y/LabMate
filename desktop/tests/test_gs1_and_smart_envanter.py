# -*- coding: utf-8 -*-
"""core/gs1.py ve core/envanter_store.py akıllı envanter / GS1 testleri."""
from datetime import date, datetime, timedelta

import pytest

from core import envanter_store as es
from core.briefing import BriefingEngine
from core.gs1 import gs1_ayristir, gs1_skt_coz, gtin_dogrula


# ── GS1: gtin_dogrula ────────────────────────────────────────────────────────


@pytest.mark.parametrize(
    "gtin",
    [
        "73513537",          # EAN-8
        "00000000",          # EAN-8 tümü sıfır (mod-10 = 0)
        "036000291452",      # UPC-A (12 hane)
        "4006381333931",     # EAN-13
        "04006381333931",    # GTIN-14
        " 4006381333931 ",   # Baş/son boşluklu geçerli EAN-13
    ],
)
def test_gtin_dogrula_gecerli(gtin):
    assert gtin_dogrula(gtin) is True


@pytest.mark.parametrize(
    "gtin",
    [
        "73513538",          # EAN-8 hatalı sağlama
        "036000291453",      # UPC-A hatalı sağlama
        "4006381333932",     # EAN-13 hatalı sağlama
        "04006381333939",    # GTIN-14 hatalı sağlama
    ],
)
def test_gtin_dogrula_hatali_saglama(gtin):
    assert gtin_dogrula(gtin) is False


@pytest.mark.parametrize(
    "gtin",
    [
        "",
        "   ",
        "400638133393A",
        "abcdefgh",
        "1234567",           # 7 hane
        "123456789",         # 9 hane
        "12345678901",       # 11 hane
        "123456789012345",   # 15 hane
        None,
        12345678,
    ],
)
def test_gtin_dogrula_gecersiz_giris(gtin):
    assert gtin_dogrula(gtin) is False


# ── GS1: gs1_skt_coz ─────────────────────────────────────────────────────────


def test_gs1_skt_coz_normal_tarihler():
    assert gs1_skt_coz("261231") == "2026-12-31"
    assert gs1_skt_coz("250101") == "2025-01-01"
    assert gs1_skt_coz(" 260715 ") == "2026-07-15"


def test_gs1_skt_coz_sifir_gun_kurali():
    # Şubat artık yıl (2024 -> 29) ve normal yıl (2025 -> 28)
    assert gs1_skt_coz("240200") == "2024-02-29"
    assert gs1_skt_coz("250200") == "2025-02-28"
    # Nisan 30 gün, Aralık 31 gün
    assert gs1_skt_coz("260400") == "2026-04-30"
    assert gs1_skt_coz("261200") == "2026-12-31"


@pytest.mark.parametrize(
    "yymmdd",
    [
        "260015",   # Ay 00
        "261301",   # Ay 13
        "250229",   # Artık olmayan yılda 29 Şubat
        "260431",   # Nisan 31
        "260132",   # Ocak 32
        "2612",     # Eksik hane
        "2612310",  # Fazla hane
        "26123a",   # Harf
        "",
        None,
    ],
)
def test_gs1_skt_coz_gecersiz(yymmdd):
    assert gs1_skt_coz(yymmdd) is None


# ── GS1: gs1_ayristir ────────────────────────────────────────────────────────


def test_gs1_ayristir_ham_fnc1():
    barkod = "]C1010400638133393110LOT123\x1d1726040021SERI99"
    sonuc = gs1_ayristir(barkod)

    assert sonuc["format"] == "gs1"
    assert sonuc["gtin"] == "04006381333931"
    assert sonuc["gtin_gecerli"] is True
    assert sonuc["lot"] == "LOT123"
    assert sonuc["skt"] == "2026-04-30"
    assert sonuc["seri_no"] == "SERI99"


def test_gs1_ayristir_ham_aim_oneksiz():
    barkod = "01040063813339311725020010ABC\x1d21SN01"
    sonuc = gs1_ayristir(barkod)

    assert sonuc["format"] == "gs1"
    assert sonuc["gtin"] == "04006381333931"
    assert sonuc["gtin_gecerli"] is True
    assert sonuc["skt"] == "2025-02-28"
    assert sonuc["lot"] == "ABC"
    assert sonuc["seri_no"] == "SN01"


def test_gs1_ayristir_parantezli():
    barkod = "(01)04006381333931(10)LOT42(17)240200(21)SN12345"
    sonuc = gs1_ayristir(barkod)

    assert sonuc["format"] == "gs1"
    assert sonuc["gtin"] == "04006381333931"
    assert sonuc["gtin_gecerli"] is True
    assert sonuc["lot"] == "LOT42"
    assert sonuc["skt"] == "2024-02-29"
    assert sonuc["seri_no"] == "SN12345"


def test_gs1_ayristir_duz_ean13():
    gecerli = gs1_ayristir("4006381333931")
    assert gecerli["format"] == "ean"
    assert gecerli["gtin"] == "4006381333931"
    assert gecerli["gtin_gecerli"] is True
    assert gecerli["lot"] is None
    assert gecerli["skt"] is None
    assert gecerli["seri_no"] is None

    hatali = gs1_ayristir("4006381333932")
    assert hatali["format"] == "ean"
    assert hatali["gtin"] == "4006381333932"
    assert hatali["gtin_gecerli"] is False


@pytest.mark.parametrize("metin", ["MERHABA-123", "", "   ", None, "(9999)BILINMEYEN"])
def test_gs1_ayristir_bilinmeyen(metin):
    sonuc = gs1_ayristir(metin)
    assert sonuc["format"] == "bilinmeyen"
    assert sonuc["gtin"] is None
    assert sonuc["gtin_gecerli"] is False
    assert sonuc["lot"] is None
    assert sonuc["skt"] is None
    assert sonuc["seri_no"] is None


# ── envanter_store: SKT ve uyarı uyumluluğu ──────────────────────────────────


def test_etkin_skt_secimi():
    assert es.etkin_skt({"skt": "2026-10-01"}) == "2026-10-01"
    assert (
        es.etkin_skt({"acilis_tarihi": "2026-01-01", "acildiktan_sonra_omur_gun": 30})
        == "2026-01-31"
    )
    # İkisi de varsa erken olan seçilir
    assert (
        es.etkin_skt(
            {
                "skt": "2026-06-01",
                "acilis_tarihi": "2026-01-01",
                "acildiktan_sonra_omur_gun": 30,
            }
        )
        == "2026-01-31"
    )
    assert (
        es.etkin_skt(
            {
                "skt": "2026-01-15",
                "acilis_tarihi": "2026-01-01",
                "acildiktan_sonra_omur_gun": 30,
            }
        )
        == "2026-01-15"
    )
    assert es.etkin_skt({}) is None
    assert es.etkin_skt({"acilis_tarihi": "2026-01-01", "acildiktan_sonra_omur_gun": 0}) is None
    assert es.etkin_skt("dict_degil") is None


def test_skt_durumu_seviyeleri():
    bugun = date(2026, 6, 1)

    assert es.skt_durumu({}, bugun=bugun) == {
        "etkin_skt": None,
        "kalan_gun": None,
        "seviye": "yok",
    }

    normal = es.skt_durumu({"skt": (bugun + timedelta(days=31)).isoformat()}, bugun=bugun)
    assert normal["seviye"] == "normal"
    assert normal["kalan_gun"] == 31

    uyari_30_ust = es.skt_durumu({"skt": (bugun + timedelta(days=30)).isoformat()}, bugun=bugun)
    assert uyari_30_ust["seviye"] == "uyari_30"

    uyari_30_alt = es.skt_durumu({"skt": (bugun + timedelta(days=8)).isoformat()}, bugun=bugun)
    assert uyari_30_alt["seviye"] == "uyari_30"

    kritik_7_ust = es.skt_durumu({"skt": (bugun + timedelta(days=7)).isoformat()}, bugun=bugun)
    assert kritik_7_ust["seviye"] == "kritik_7"

    kritik_7_sifir = es.skt_durumu({"skt": bugun.isoformat()}, bugun=bugun)
    assert kritik_7_sifir["seviye"] == "kritik_7"
    assert kritik_7_sifir["kalan_gun"] == 0

    dolmus = es.skt_durumu({"skt": (bugun - timedelta(days=1)).isoformat()}, bugun=bugun)
    assert dolmus["seviye"] == "dolmus"
    assert dolmus["kalan_gun"] == -1


def test_uyari_gerekir_geriye_uyumluluk():
    bugun = date.today()
    # Sadece stok eşiği
    assert es.uyari_gerekir({"miktar": 2, "uyari_esigi": 2}) is True
    assert es.uyari_gerekir({"miktar": 5, "uyari_esigi": 2}) is False
    # Stok normal ama SKT kritik_7 / dolmuş -> True
    assert (
        es.uyari_gerekir(
            {"miktar": 10, "uyari_esigi": 1, "skt": (bugun + timedelta(days=5)).isoformat()}
        )
        is True
    )
    assert (
        es.uyari_gerekir(
            {"miktar": 10, "uyari_esigi": 1, "skt": (bugun - timedelta(days=1)).isoformat()}
        )
        is True
    )
    # Stok normal ve SKT uyari_30 veya normal -> False (geriye uyumluluk)
    assert (
        es.uyari_gerekir(
            {"miktar": 10, "uyari_esigi": 1, "skt": (bugun + timedelta(days=20)).isoformat()}
        )
        is False
    )
    assert es.uyari_gerekir("gecersiz") is False


# ── envanter_store: tüketim geçmişi ve bitiş tahmini ────────────────────────


def test_tuketim_kaydi_ekle_ve_gecmis(isolate_envanter):
    kayit = es.ekle({"ad": "Tampon", "miktar": 2.0, "birim": "l"}, "lab")
    yol = es.hedef_yolu("lab")

    sonuc1 = es.tuketim_kaydi_ekle(yol, kayit["eid"], 500, "ml", kaynak="deney_1")
    assert sonuc1["kisitli"] is False
    assert sonuc1["yeni_miktar"] == pytest.approx(1.5)
    gecmis = sonuc1["kayit"]["tuketim_gecmisi"]
    assert len(gecmis) == 1
    assert gecmis[0]["miktar"] == pytest.approx(-0.5)
    assert gecmis[0]["birim"] == "l"
    assert gecmis[0]["kaynak"] == "deney_1"
    assert gecmis[0]["id"]

    # Sıfırın altına düşme -> kisitli=True
    sonuc2 = es.tuketim_kaydi_ekle(yol, kayit["eid"], 3.0, "l", kaynak="deney_2")
    assert sonuc2["kisitli"] is True
    assert sonuc2["yeni_miktar"] == 0.0
    assert len(sonuc2["kayit"]["tuketim_gecmisi"]) == 2

    with pytest.raises(ValueError):
        es.tuketim_kaydi_ekle(yol, "olmayan_eid", 1, "l")
    with pytest.raises(ValueError):
        es.tuketim_kaydi_ekle(yol, kayit["eid"], -1, "l")


def test_bitis_tahmini_gun():
    bugun = date(2026, 6, 30)
    kayit = {
        "miktar": 100.0,
        "birim": "ml",
        "tuketim_gecmisi": [
            # Pencere içinde (10 gün önce 20 ml, bugün 30 ml -> toplam 50 ml / 10 gün = 5 ml/gün)
            {"t": (bugun - timedelta(days=10)).isoformat(), "miktar": -20.0, "birim": "ml"},
            {"t": bugun.isoformat(), "miktar": -30.0, "birim": "ml"},
            # Pencere dışı (45 gün önce) -> hariç
            {"t": (bugun - timedelta(days=45)).isoformat(), "miktar": -500.0, "birim": "ml"},
            # Pozitif stok girişi -> hariç
            {"t": (bugun - timedelta(days=2)).isoformat(), "miktar": 100.0, "birim": "ml"},
        ],
    }
    assert es.bitis_tahmini_gun(kayit, pencere_gun=30, bugun=bugun) == 20.0

    # Stok sıfırsa 0.0
    assert es.bitis_tahmini_gun({**kayit, "miktar": 0.0}, pencere_gun=30, bugun=bugun) == 0.0
    # Geçmiş yoksa veya pencere <= 0 ise None
    assert es.bitis_tahmini_gun({"miktar": 10.0, "birim": "ml"}, bugun=bugun) is None
    assert es.bitis_tahmini_gun(kayit, pencere_gun=0, bugun=bugun) is None


# ── envanter_store: sipariş listesi ve Briefing entegrasyonu ─────────────────


def test_siparis_listesi_olustur_siralama_ve_filtre():
    bugun = date(2026, 6, 1)
    kayitlar = [
        {
            "eid": "e_normal",
            "ad": "Normal Madde",
            "miktar": 100,
            "birim": "ml",
            "uyari_esigi": 10,
            "skt": (bugun + timedelta(days=90)).isoformat(),
        },
        {
            "eid": "e_silindi",
            "ad": "Silinmiş",
            "miktar": 0,
            "birim": "ml",
            "uyari_esigi": 10,
            "silindi": True,
        },
        {
            "eid": "e_uyari30",
            "ad": "Uyari30",
            "tedarikci": "Sigma",
            "miktar": 50,
            "birim": "ml",
            "uyari_esigi": 5,
            "skt": (bugun + timedelta(days=20)).isoformat(),
        },
        {
            "eid": "e_stok",
            "ad": "Kritik Stok",
            "tedarikci": "Merck",
            "miktar": 2,
            "birim": "adet",
            "uyari_esigi": 5,
        },
        {
            "eid": "e_kritik7",
            "ad": "Kritik7",
            "tedarikci": "Sigma",
            "miktar": 50,
            "birim": "ml",
            "uyari_esigi": 5,
            "skt": (bugun + timedelta(days=3)).isoformat(),
        },
        {
            "eid": "e_dolmus",
            "ad": "Dolmus",
            "tedarikci": "Alfa",
            "miktar": 50,
            "birim": "ml",
            "uyari_esigi": 5,
            "skt": (bugun - timedelta(days=2)).isoformat(),
        },
    ]

    liste = es.siparis_listesi_olustur(kayitlar, bugun=bugun)
    assert [x["eid"] for x in liste] == [
        "e_dolmus",
        "e_kritik7",
        "e_stok",
        "e_uyari30",
    ]
    assert liste[0]["neden"] == ["skt_dolmus"]
    assert liste[2]["neden"] == ["kritik_stok"]

    with pytest.raises(ValueError):
        es.siparis_listesi_olustur("gecersiz")


def test_envanter_briefing_provider_ve_engine_collect(isolate_envanter):
    bugun = date(2026, 6, 1)
    now_ms = int(datetime(2026, 6, 1, 12, 0).timestamp() * 1000)

    k_dolmus = es.ekle(
        {
            "ad": "Süresi Dolmuş Reaktif",
            "miktar": 10,
            "birim": "ml",
            "uyari_esigi": 1,
            "skt": (bugun - timedelta(days=1)).isoformat(),
        },
        "lab",
    )
    k_uyari30 = es.ekle(
        {
            "ad": "Yaklaşan Tampon",
            "miktar": 50,
            "birim": "ml",
            "uyari_esigi": 5,
            "skt": (bugun + timedelta(days=20)).isoformat(),
        },
        "lab",
    )
    k_stok = es.ekle(
        {
            "ad": "Azalan Pipet",
            "miktar": 1,
            "birim": "kutu",
            "uyari_esigi": 3,
        },
        "lab",
    )
    es.ekle(
        {
            "ad": "Sorunsuz Su",
            "miktar": 100,
            "birim": "l",
            "uyari_esigi": 5,
            "skt": (bugun + timedelta(days=120)).isoformat(),
        },
        "lab",
    )

    engine = BriefingEngine()
    engine.register(es.EnvanterBriefingProvider())
    sonuclar = engine.collect(now_ms=now_ms)

    idler = [x["id"] for x in sonuclar]
    assert f"envanter:{k_dolmus['eid']}" in idler
    assert f"envanter:{k_uyari30['eid']}" in idler
    assert f"envanter:{k_stok['eid']}" in idler
    assert len(sonuclar) == 3

    # Süresi dolmuş öğe en yüksek puana (1.0) sahip olmalı
    assert sonuclar[0]["id"] == f"envanter:{k_dolmus['eid']}"
    assert sonuclar[0]["kaynak"] == "envanter"
    assert sonuclar[0]["etiket"] == "SKT"
    assert sonuclar[0]["eylem_rotasi"] == "envanter"
    assert sonuclar[0]["ciddiyet"] == 1.0
    assert sonuclar[0]["puan"] == pytest.approx(1.0)

    stok_oge = next(x for x in sonuclar if x["id"] == f"envanter:{k_stok['eid']}")
    assert stok_oge["etiket"] == "Stok"
    assert stok_oge["ciddiyet"] == 1.0
    assert "kritik_stok" in stok_oge["neden"]
