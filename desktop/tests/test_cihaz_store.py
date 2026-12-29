# -*- coding: utf-8 -*-
"""core/cihaz_store.py modülü için birim ve entegrasyon testleri."""
from __future__ import annotations

from datetime import date, datetime, timedelta, timezone
import itertools

import pytest

from core import cihaz_store as cs
from core.briefing import BriefingEngine
from core.event_log import EventLogStore


def _patch_cihaz_root(monkeypatch: pytest.MonkeyPatch, tmp_path) -> str:
    kok = str(tmp_path / "cihazlar")
    monkeypatch.setattr(cs, "CIHAZ_ROOT", kok)
    return kok


def _olay_olustur(
    event_id: str,
    rez_id: str,
    cihaz_id: str,
    bas_iso: str,
    bit_iso: str,
    wall_ms: int,
    counter: int = 0,
    node_id: str = "node-a",
    uid: str = "u1",
    amac: str = "Deney",
) -> dict:
    return {
        "event_id": event_id,
        "tip": "rez_olustur",
        "uid": uid,
        "hlc": {"wall_ms": wall_ms, "counter": counter, "node_id": node_id},
        "payload": {
            "rez_id": rez_id,
            "cihaz_id": cihaz_id,
            "uid": uid,
            "baslangic_iso": bas_iso,
            "bitis_iso": bit_iso,
            "amac": amac,
        },
    }


def _olay_iptal(
    event_id: str,
    rez_id: str,
    wall_ms: int,
    counter: int = 0,
    node_id: str = "node-a",
    uid: str = "u1",
) -> dict:
    return {
        "event_id": event_id,
        "tip": "rez_iptal",
        "uid": uid,
        "hlc": {"wall_ms": wall_ms, "counter": counter, "node_id": node_id},
        "payload": {
            "rez_id": rez_id,
            "uid": uid,
        },
    }


class TestCihazKatalogStore:
    """CihazKatalogStore CRUD, doğrulama ve güvenlik testleri."""

    def test_cihaz_ekle_getir_ve_tum_cihazlar(self, monkeypatch, tmp_path):
        _patch_cihaz_root(monkeypatch, tmp_path)
        store = cs.CihazKatalogStore()

        assert store.tum_cihazlar() == []

        eklenen = store.cihaz_ekle(
            ad="HPLC Sistemi",
            model="Agilent 1260",
            konum="Lab-204",
            kalibrasyon_periyot_gun=180,
            son_kalibrasyon_tarihi="2026-01-15",
        )
        assert eklenen["cihaz_id"].startswith("chz_")
        assert eklenen["ad"] == "HPLC Sistemi"
        assert eklenen["model"] == "Agilent 1260"
        assert eklenen["konum"] == "Lab-204"
        assert eklenen["durum"] == "musait"
        assert eklenen["kalibrasyon_periyot_gun"] == 180
        assert eklenen["son_kalibrasyon_tarihi"] == "2026-01-15"

        getirilen = store.cihaz_getir(eklenen["cihaz_id"])
        assert getirilen is not None
        assert getirilen["cihaz_id"] == eklenen["cihaz_id"]
        assert getirilen["ad"] == "HPLC Sistemi"

        assert store.cihaz_getir("olmayan_id") is None
        assert len(store.tum_cihazlar()) == 1

    def test_durum_ve_kalibrasyon_tarihi_guncelle(self, monkeypatch, tmp_path):
        _patch_cihaz_root(monkeypatch, tmp_path)
        store = cs.CihazKatalogStore()
        cihaz = store.cihaz_ekle(ad="Santrifüj", model="Eppendorf 5424")
        cid = cihaz["cihaz_id"]

        guncel = store.cihaz_durum_guncelle(cid, "kalibrasyon_disi")
        assert guncel["durum"] == "kalibrasyon_disi"

        kal_guncel = store.kalibrasyon_tarihi_guncelle(cid, "2026-11-20")
        assert kal_guncel["son_kalibrasyon_tarihi"] == "2026-11-20"
        # Kalibrasyon yenilendiğinde kalibrasyon_disi durumu otomatik musait olur
        assert kal_guncel["durum"] == "musait"

        with pytest.raises(ValueError):
            store.cihaz_durum_guncelle(cid, "bilinmeyen_durum")

        with pytest.raises(ValueError):
            store.cihaz_durum_guncelle("chz_yok", "musait")

        with pytest.raises(ValueError):
            store.kalibrasyon_tarihi_guncelle("chz_yok", "2026-11-20")

    @pytest.mark.parametrize(
        "kotu_id",
        [
            "../etc/passwd",
            "../../gizli",
            "chz/../diger",
            "chz/alt",
            "chz\\alt",
            "",
            ".gizli",
        ],
    )
    def test_path_traversal_reddi(self, monkeypatch, tmp_path, kotu_id):
        _patch_cihaz_root(monkeypatch, tmp_path)
        store = cs.CihazKatalogStore()

        with pytest.raises(ValueError):
            store.cihaz_getir(kotu_id)

        with pytest.raises(ValueError):
            store.cihaz_durum_guncelle(kotu_id, "musait")

        with pytest.raises(ValueError):
            store.kalibrasyon_tarihi_guncelle(kotu_id, "2026-05-01")

        with pytest.raises(ValueError):
            cs.rezervasyon_olustur(
                uid="u1",
                cihaz_id=kotu_id,
                baslangic_iso="2026-12-28T09:00:00",
                bitis_iso="2026-12-28T10:00:00",
            )

        with pytest.raises(ValueError):
            cs.kullanim_baslat(uid="u1", cihaz_id=kotu_id)

    def test_cihaz_ekle_gecersiz_girdiler(self, monkeypatch, tmp_path):
        _patch_cihaz_root(monkeypatch, tmp_path)
        store = cs.CihazKatalogStore()

        with pytest.raises(ValueError):
            store.cihaz_ekle(ad="", model="X")
        with pytest.raises(ValueError):
            store.cihaz_ekle(ad="X", model="  ")
        with pytest.raises(ValueError):
            store.cihaz_ekle(ad="X", model="Y", kalibrasyon_periyot_gun=0)


class TestRezervasyonBirlestir:
    """rezervasyonlari_birlestir CRDT/HLC determinizm ve çakışma testleri."""

    def test_cakismayan_rezervasyonlar_ikisi_de_onaylandi(self):
        o1 = _olay_olustur(
            "e1", "r1", "chz_1", "2026-12-28T09:00:00", "2026-12-28T10:00:00", wall_ms=1000
        )
        o2 = _olay_olustur(
            "e2", "r2", "chz_1", "2026-12-28T10:00:00", "2026-12-28T11:00:00", wall_ms=2000
        )
        sonuc = cs.rezervasyonlari_birlestir([o1, o2])
        durumlar = {r["rez_id"]: r["durum"] for r in sonuc}
        assert durumlar == {"r1": "onaylandi", "r2": "onaylandi"}

    def test_cakisanlarda_kucuk_hlc_kazanir_buyuk_hlc_cakisti(self):
        kucuk_hlc = _olay_olustur(
            "e1", "r_kucuk", "chz_1", "2026-12-28T09:00:00", "2026-12-28T11:00:00",
            wall_ms=1000, counter=0, node_id="node-b"
        )
        buyuk_hlc = _olay_olustur(
            "e2", "r_buyuk", "chz_1", "2026-12-28T10:00:00", "2026-12-28T12:00:00",
            wall_ms=1000, counter=1, node_id="node-a"
        )
        sonuc = cs.rezervasyonlari_birlestir([buyuk_hlc, kucuk_hlc])
        durumlar = {r["rez_id"]: r["durum"] for r in sonuc}
        assert durumlar["r_kucuk"] == "onaylandi"
        assert durumlar["r_buyuk"] == "cakisti"

    def test_iptal_edilen_rezervasyon_cakisma_yaratmaz(self):
        erken = _olay_olustur(
            "e1", "r_iptal", "chz_1", "2026-12-28T09:00:00", "2026-12-28T11:00:00", wall_ms=1000
        )
        iptal = _olay_iptal("e2", "r_iptal", wall_ms=1500)
        sonraki = _olay_olustur(
            "e3", "r_yeni", "chz_1", "2026-12-28T09:30:00", "2026-12-28T10:30:00", wall_ms=2000
        )
        sonuc = cs.rezervasyonlari_birlestir([erken, iptal, sonraki])
        durumlar = {r["rez_id"]: r["durum"] for r in sonuc}
        assert durumlar["r_iptal"] == "iptal"
        assert durumlar["r_yeni"] == "onaylandi"

    def test_farkli_cihazlar_cakismaz(self):
        o1 = _olay_olustur(
            "e1", "r1", "chz_1", "2026-12-28T09:00:00", "2026-12-28T11:00:00", wall_ms=1000
        )
        o2 = _olay_olustur(
            "e2", "r2", "chz_2", "2026-12-28T09:00:00", "2026-12-28T11:00:00", wall_ms=2000
        )
        sonuc = cs.rezervasyonlari_birlestir([o1, o2])
        assert all(r["durum"] == "onaylandi" for r in sonuc)

    def test_permutasyon_bagimsiz_determinizm(self):
        olaylar = [
            _olay_olustur("e1", "r1", "chz_1", "2026-12-28T09:00:00", "2026-12-28T10:30:00", wall_ms=100),
            _olay_olustur("e2", "r2", "chz_1", "2026-12-28T10:00:00", "2026-12-28T11:30:00", wall_ms=200),
            _olay_olustur("e3", "r3", "chz_1", "2026-12-28T11:00:00", "2026-12-28T12:00:00", wall_ms=300),
            _olay_iptal("e4", "r1", wall_ms=400),
        ]
        referans = cs.rezervasyonlari_birlestir(olaylar)
        for perm in itertools.permutations(olaylar):
            assert cs.rezervasyonlari_birlestir(list(perm)) == referans


class TestAlternatifSaatOner:
    """alternatif_saat_oner testleri."""

    def test_dolu_araliklari_atlayip_ilk_3_bos_araligi_onerir(self):
        mevcut_rezler = [
            {
                "rez_id": "r1",
                "cihaz_id": "chz_1",
                "baslangic_iso": "2026-12-28T09:00:00",
                "bitis_iso": "2026-12-28T10:00:00",
                "durum": "onaylandi",
            },
            {
                "rez_id": "r2",
                "cihaz_id": "chz_1",
                "baslangic_iso": "2026-12-28T10:30:00",
                "bitis_iso": "2026-12-28T12:00:00",
                "durum": "onaylandi",
            },
            # İptal ve çakıştı olanlar dolu sayılmamalı
            {
                "rez_id": "r3",
                "cihaz_id": "chz_1",
                "baslangic_iso": "2026-12-28T12:00:00",
                "bitis_iso": "2026-12-28T13:00:00",
                "durum": "iptal",
            },
            {
                "rez_id": "r4",
                "cihaz_id": "chz_1",
                "baslangic_iso": "2026-12-28T12:00:00",
                "bitis_iso": "2026-12-28T13:00:00",
                "durum": "cakisti",
            },
            # Başka cihazın rezervasyonu etkilememeli
            {
                "rez_id": "r5",
                "cihaz_id": "chz_2",
                "baslangic_iso": "2026-12-28T12:00:00",
                "bitis_iso": "2026-12-28T15:00:00",
                "durum": "onaylandi",
            },
        ]

        oneriler = cs.alternatif_saat_oner(
            mevcut_rezler=mevcut_rezler,
            cihaz_id="chz_1",
            sure_dk=60,
            baslangic_dt="2026-12-28T09:00:00",
        )
        assert len(oneriler) == 3
        # 09:00-10:00 dolu -> 10:00-11:00 arası 10:30-12:00 ile çakışır -> 12:00'dan itibaren 3 slot
        assert oneriler == [
            {
                "baslangic_iso": "2026-12-28T12:00:00",
                "bitis_iso": "2026-12-28T13:00:00",
                "sure_dk": 60,
            },
            {
                "baslangic_iso": "2026-12-28T13:00:00",
                "bitis_iso": "2026-12-28T14:00:00",
                "sure_dk": 60,
            },
            {
                "baslangic_iso": "2026-12-28T14:00:00",
                "bitis_iso": "2026-12-28T15:00:00",
                "sure_dk": 60,
            },
        ]

    def test_gecersiz_sure_hatasi(self):
        with pytest.raises(ValueError):
            cs.alternatif_saat_oner([], "chz_1", 0, "2026-12-28T09:00:00")


class TestKullanimVeKalibrasyon:
    """kullanim_baslat, kullanim_bitir ve kalibrasyon_durumu testleri."""

    def test_kalibrasyon_durumu_seviyeleri(self):
        bugun = date(2026, 12, 28)

        assert cs.kalibrasyon_durumu({"kalibrasyon_periyot_gun": 365}, bugun=bugun) == {
            "sonraki_tarih": None,
            "kalan_gun": None,
            "seviye": "yok",
        }

        gecmis = cs.kalibrasyon_durumu(
            {"son_kalibrasyon_tarihi": "2025-12-01", "kalibrasyon_periyot_gun": 365},
            bugun=bugun,
        )
        assert gecmis["seviye"] == "gecmis"
        assert gecmis["kalan_gun"] < 0

        uyari = cs.kalibrasyon_durumu(
            {"son_kalibrasyon_tarihi": "2026-01-10", "kalibrasyon_periyot_gun": 365},
            bugun=bugun,
        )
        assert uyari["seviye"] == "uyari_30"
        assert 0 <= uyari["kalan_gun"] <= 30

        normal = cs.kalibrasyon_durumu(
            {"son_kalibrasyon_tarihi": "2026-10-01", "kalibrasyon_periyot_gun": 365},
            bugun=bugun,
        )
        assert normal["seviye"] == "normal"
        assert normal["kalan_gun"] > 30

    def test_kullanim_baslat_kalibrasyon_gecmis_uyarisi_ve_glp_izi(self, monkeypatch, tmp_path):
        kok = _patch_cihaz_root(monkeypatch, tmp_path)
        store = cs.CihazKatalogStore()
        eski_tarih = (date.today() - timedelta(days=400)).isoformat()
        cihaz = store.cihaz_ekle(
            ad="pH Metre",
            model="Mettler S220",
            kalibrasyon_periyot_gun=365,
            son_kalibrasyon_tarihi=eski_tarih,
        )
        cid = cihaz["cihaz_id"]

        kayit = cs.kullanim_baslat(uid="arastirmaci_1", cihaz_id=cid, deney_id="deney_42")
        assert kayit["kalibrasyon_gecmis"] is True
        assert kayit["tip"] == "kullanim_baslat"
        assert kayit["payload"]["kalibrasyon_gecmis"] is True
        assert kayit["payload"]["kalibrasyon_seviye"] == "gecmis"
        assert kayit["payload"]["deney_id"] == "deney_42"

        guncel_cihaz = store.cihaz_getir(cid)
        assert guncel_cihaz is not None
        assert guncel_cihaz["durum"] == "kullanimda"

        # GLP olay günlüğüne yazıldığını doğrula
        olaylar = EventLogStore.tum_olaylari_oku(kok, "cihaz")
        assert len(olaylar) == 1
        assert olaylar[0]["tip"] == "kullanim_baslat"
        assert olaylar[0]["payload"]["kalibrasyon_gecmis"] is True

        # Kullanım bitince cihaz tekrar müsait olmalı
        cs.kullanim_bitir(uid="arastirmaci_1", cihaz_id=cid)
        assert store.cihaz_getir(cid)["durum"] == "musait"

    def test_kullanim_baslat_kalibrasyon_gecerli(self, monkeypatch, tmp_path):
        _patch_cihaz_root(monkeypatch, tmp_path)
        store = cs.CihazKatalogStore()
        yeni_tarih = (date.today() - timedelta(days=10)).isoformat()
        cihaz = store.cihaz_ekle(
            ad="Terazi",
            model="Sartorius",
            kalibrasyon_periyot_gun=365,
            son_kalibrasyon_tarihi=yeni_tarih,
        )

        kayit = cs.kullanim_baslat(uid="u1", cihaz_id=cihaz["cihaz_id"])
        assert kayit["kalibrasyon_gecmis"] is False
        assert kayit["payload"]["kalibrasyon_seviye"] == "normal"


class TestRezervasyonIcsUret:
    """rezervasyon_ics_uret RFC 5545 format testleri."""

    def test_ics_temel_yapisi_ve_iptal_durumu(self):
        rez = {
            "rez_id": "rez_abc123",
            "cihaz_id": "chz_hplc",
            "uid": "dr_ayse",
            "baslangic_iso": "2026-12-28T09:00:00+00:00",
            "bitis_iso": "2026-12-28T11:30:00+00:00",
            "amac": "Numune analizi; faz 1, test",
            "durum": "onaylandi",
        }
        ics = cs.rezervasyon_ics_uret(rez, cihaz_ad="HPLC Agilent")

        assert "BEGIN:VCALENDAR\r\n" in ics
        assert "BEGIN:VEVENT\r\n" in ics
        assert "END:VEVENT\r\n" in ics
        assert "END:VCALENDAR\r\n" in ics
        assert "UID:rez_abc123@labmate.local\r\n" in ics
        assert "DTSTART:20261228T090000Z\r\n" in ics
        assert "DTEND:20261228T113000Z\r\n" in ics
        assert "STATUS:CONFIRMED\r\n" in ics
        assert r"SUMMARY:HPLC Agilent - Numune analizi\; faz 1\, test" in ics

        rez_iptal = dict(rez, durum="iptal")
        ics_iptal = cs.rezervasyon_ics_uret(rez_iptal, cihaz_ad="HPLC Agilent")
        assert "STATUS:CANCELLED\r\n" in ics_iptal


class TestCihazBriefingIntegration:
    """CihazBriefingProvider + BriefingEngine.collect entegrasyon testleri."""

    def test_briefing_engine_collect_entegrasyonu(self, monkeypatch, tmp_path):
        _patch_cihaz_root(monkeypatch, tmp_path)
        store = cs.CihazKatalogStore()

        # Referans zaman: 2026-12-28 10:00:00 (yerel)
        ref_dt = datetime(2026, 12, 28, 10, 0, 0)
        now_ms = int(ref_dt.timestamp() * 1000)

        # 1) Kalibrasyonu geçmiş cihaz (periyot 365, son 2025-12-01 -> 2026-12-01 geçmiş)
        c_gecmis = store.cihaz_ekle(
            ad="Spektrofotometre",
            model="UV-1800",
            kalibrasyon_periyot_gun=365,
            son_kalibrasyon_tarihi="2025-12-01",
        )
        # 2) Kalibrasyonu 30 gün içinde dolacak cihaz (son 2026-01-10 -> 2027-01-10, 13 gün var)
        c_uyari = store.cihaz_ekle(
            ad="Otoklav",
            model="Hirayama",
            kalibrasyon_periyot_gun=365,
            son_kalibrasyon_tarihi="2026-01-10",
        )
        # 3) Bugün için onaylı rezervasyon ve yarın için onaylı rezervasyon
        cs.rezervasyon_olustur(
            uid="u1",
            cihaz_id=c_uyari["cihaz_id"],
            baslangic_iso="2026-12-28T14:00:00",
            bitis_iso="2026-12-28T15:00:00",
            amac="Sterilizasyon",
        )
        cs.rezervasyon_olustur(
            uid="u1",
            cihaz_id=c_uyari["cihaz_id"],
            baslangic_iso="2026-12-29T14:00:00",
            bitis_iso="2026-12-29T15:00:00",
            amac="Yarinki Is",
        )

        engine = BriefingEngine()
        engine.register(cs.CihazBriefingProvider())
        sonuclar = engine.collect(now_ms=now_ms)

        idler = {item["id"] for item in sonuclar}
        assert f"cihaz_kalibrasyon:{c_gecmis['cihaz_id']}" in idler
        assert f"cihaz_kalibrasyon:{c_uyari['cihaz_id']}" in idler
        rez_items = [i for i in sonuclar if i["id"].startswith("cihaz_rezervasyon:")]
        assert len(rez_items) == 1
        assert rez_items[0]["kaynak"] == "cihaz"
        assert "14:00-15:00 (Sterilizasyon)" in rez_items[0]["aciklama"]
        assert rez_items[0]["eylem_rotasi"] == "cihazlar"

        # Sıralama: puanlara göre azalan
        puanlar = [float(i["puan"]) for i in sonuclar]
        assert puanlar == sorted(puanlar, reverse=True)
