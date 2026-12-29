# -*- coding: utf-8 -*-
"""core/freezer_lineage.py için kapsamlı pytest birim ve entegrasyon testleri."""

from __future__ import annotations

import json
import math
import os
import pytest

import core.freezer_lineage as fl


@pytest.fixture
def freezer_root(tmp_path, monkeypatch):
    """FREEZER_ROOT sabitini izole geçici dizine yönlendirir."""
    kok = tmp_path / "freezer"
    monkeypatch.setattr(fl, "FREEZER_ROOT", str(kok))
    return kok


# ---------------------------------------------------------------------------
# 1. KonteynerStore ve Güvenlik (Path Traversal)
# ---------------------------------------------------------------------------


class TestKonteynerStore:
    def test_lab_kapsam_bos_yukle_ve_kaydet_yukle(self, freezer_root):
        store = fl.KonteynerStore(kapsam="lab")
        assert store.yukle() == ([], {})

        konteynerler = [{"id": "d1", "ad": "-80C Dondurucu", "tip": "dondurucu"}]
        ornekler = {"o1": {"id": "o1", "ad": "E. coli DH5a", "aktif": True}}

        yol = store.kaydet(konteynerler, ornekler)
        assert yol.startswith(str(freezer_root / "lab"))
        assert os.path.isfile(yol)

        yuklenen_k, yuklenen_o = store.yukle()
        assert yuklenen_k == konteynerler
        assert yuklenen_o == ornekler

    def test_proje_kapsam_kaydet_ve_yukle(self, freezer_root):
        store = fl.KonteynerStore(kapsam="proje", pid="proj_42-A")
        konteynerler = [{"id": "k1", "ad": "Kutu 1", "tip": "kutu"}]
        ornekler = {"o1": {"id": "o1", "ad": "Plazmid pUC19"}}

        yol = store.kaydet(konteynerler, ornekler, dosya_adi="ozel.json")
        assert os.path.dirname(yol) == str(freezer_root / "projeler" / "proj_42-A")

        yuklenen_k, yuklenen_o = store.yukle(dosya_adi="ozel.json")
        assert yuklenen_k == konteynerler
        assert yuklenen_o == ornekler

    @pytest.mark.parametrize(
        "kotu_pid",
        [
            "",
            "   ",
            "../etc",
            "a/b",
            "a\\b",
            "..",
            "proj..1",
            "-baslangic",
            "bosluk var",
        ],
    )
    def test_proje_gecersiz_pid_reddi(self, freezer_root, kotu_pid):
        with pytest.raises(ValueError):
            fl.KonteynerStore(kapsam="proje", pid=kotu_pid)

    def test_gecersiz_kapsam_reddi(self, freezer_root):
        with pytest.raises(ValueError):
            fl.KonteynerStore(kapsam="global")

    @pytest.mark.parametrize(
        "kotu_dosya",
        [
            "",
            "   ",
            "../kacis.json",
            "../../etc/passwd",
            "alt/dizin.json",
            "alt\\dizin.json",
            "gizli\x00.json",
        ],
    )
    def test_path_traversal_dosya_adi_reddi(self, freezer_root, kotu_dosya):
        store = fl.KonteynerStore(kapsam="lab")
        with pytest.raises(ValueError):
            store.dosya_yolu(kotu_dosya)
        with pytest.raises(ValueError):
            store.kaydet([], {}, dosya_adi=kotu_dosya)
        with pytest.raises(ValueError):
            store.yukle(dosya_adi=kotu_dosya)

    def test_bozuk_json_guvenli_yukle(self, freezer_root):
        store = fl.KonteynerStore(kapsam="lab")
        yol = store.dosya_yolu()
        os.makedirs(os.path.dirname(yol), exist_ok=True)
        with open(yol, "w", encoding="utf-8") as f:
            f.write("{bozuk json")
        assert store.yukle() == ([], {})

        with open(yol, "w", encoding="utf-8") as f:
            json.dump(["liste", "degil", "dict"], f)
        assert store.yukle() == ([], {})


# ---------------------------------------------------------------------------
# 2. Konteyner Hiyerarşisi (konteyner_ekle & konteyner_agaci)
# ---------------------------------------------------------------------------


class TestKonteynerHiyerarsi:
    def test_dondurucu_raf_kutu_hiyerarsisi(self):
        konteynerler = []
        d = fl.konteyner_ekle(
            konteynerler,
            id="d1",
            ad="Ana -80C",
            tip="dondurucu",
            sicaklik=-80.0,
        )
        r = fl.konteyner_ekle(
            konteynerler,
            id="r1",
            ad="Raf 1",
            tip="raf",
            ebeveyn_id="d1",
        )
        k = fl.konteyner_ekle(
            konteynerler,
            id="k1",
            ad="Cryo Kutu A",
            tip="kutu",
            ebeveyn_id="r1",
            satir_sayisi=8,
            sutun_sayisi=12,
            etiket_stili="alfanum",
        )

        assert d["sicaklik"] == -80.0
        assert r["ebeveyn_id"] == "d1"
        assert k["satir_sayisi"] == 8
        assert k["sutun_sayisi"] == 12

        agac = fl.konteyner_agaci(konteynerler)
        assert len(agac) == 1
        assert agac[0]["id"] == "d1"
        assert len(agac[0]["alt_konteynerler"]) == 1
        assert agac[0]["alt_konteynerler"][0]["id"] == "r1"
        assert agac[0]["alt_konteynerler"][0]["alt_konteynerler"][0]["id"] == "k1"
        # Orijinal liste mutasyona uğramamalı
        assert "alt_konteynerler" not in konteynerler[0]

    def test_kutu_varsayilan_boyut_ve_otomatik_id(self):
        konteynerler = []
        k = fl.konteyner_ekle(konteynerler, ad="Varsayılan Kutu", tip="kutu")
        assert k["id"]
        assert k["satir_sayisi"] == 9
        assert k["sutun_sayisi"] == 9
        assert k["etiket_stili"] == "alfanum"

    def test_konteyner_ekle_hata_durumlari(self):
        konteynerler = []
        fl.konteyner_ekle(konteynerler, id="d1", ad="D1", tip="dondurucu")

        with pytest.raises(ValueError):
            fl.konteyner_ekle(konteynerler, ad="  ", tip="dondurucu")
        with pytest.raises(ValueError):
            fl.konteyner_ekle(konteynerler, ad="X", tip="dolap")
        with pytest.raises(ValueError):
            fl.konteyner_ekle(konteynerler, ad="X", tip="kutu", etiket_stili="roma")
        with pytest.raises(ValueError):
            fl.konteyner_ekle(konteynerler, id="d1", ad="Tekrar", tip="dondurucu")
        with pytest.raises(ValueError):
            fl.konteyner_ekle(
                konteynerler, id="r_self", ad="Self", tip="raf", ebeveyn_id="r_self"
            )
        with pytest.raises(ValueError):
            fl.konteyner_ekle(
                konteynerler, ad="Yetim", tip="raf", ebeveyn_id="olmayan"
            )
        with pytest.raises(ValueError):
            fl.konteyner_ekle(
                konteynerler, ad="NaN", tip="dondurucu", sicaklik=math.nan
            )
        with pytest.raises(ValueError):
            fl.konteyner_ekle(
                konteynerler, ad="Kotu Kutu", tip="kutu", satir_sayisi=0, sutun_sayisi=5
            )


# ---------------------------------------------------------------------------
# 3. Kutu Izgarası ve Konum Çakışmaları
# ---------------------------------------------------------------------------


class TestKutuIzgarasiVeCakismalar:
    def test_hucre_etiketi_num_ve_alfanum(self):
        assert fl.hucre_etiketi(1, 1, "alfanum") == "A1"
        assert fl.hucre_etiketi(2, 9, "alfanum") == "B9"
        assert fl.hucre_etiketi(27, 3, "alfanum") == "AA3"
        assert fl.hucre_etiketi(2, 4, "num") == "2-4"

        with pytest.raises(ValueError):
            fl.hucre_etiketi(0, 1)
        with pytest.raises(ValueError):
            fl.hucre_etiketi(1, 1, "gecersiz")

    def test_kutu_izgarasi_dolu_bos_ve_etiketler(self):
        kutu = {
            "id": "k1",
            "ad": "Kutu 2x3",
            "tip": "kutu",
            "satir_sayisi": 2,
            "sutun_sayisi": 3,
            "etiket_stili": "num",
        }
        ornekler = [
            {"id": "o1", "konum": {"konteyner_id": "k1", "satir": 1, "sutun": 1}},
            {"id": "o2", "konum": {"konteyner_id": "k1", "satir": 2, "sutun": 3}},
            # Başka kutudaki örnek hariç tutulmalı
            {"id": "o_other", "konum": {"konteyner_id": "k2", "satir": 1, "sutun": 2}},
            # Sınır dışı pozisyon matrise girmemeli
            {"id": "o_out", "konum": {"konteyner_id": "k1", "satir": 5, "sutun": 1}},
        ]

        izgara = fl.kutu_izgarasi(kutu, ornekler)
        assert izgara["toplam_hucre"] == 6
        assert izgara["dolu_sayisi"] == 2
        assert izgara["bos_sayisi"] == 4
        assert izgara["cakismalar"] == []
        assert izgara["hucreler"][0][0]["id"] == "o1"
        assert izgara["hucreler"][1][2]["id"] == "o2"
        assert izgara["hucreler"][0][1] is None

        bos_etiketler = [h["etiket"] for h in izgara["bos_hucreler"]]
        assert bos_etiketler == ["1-2", "1-3", "2-1", "2-2"]

    def test_konum_cakismalari_aktif_ve_pasif_filtreleme(self):
        kutu = {
            "id": "k1",
            "satir_sayisi": 3,
            "sutun_sayisi": 3,
            "etiket_stili": "alfanum",
        }
        ornekler = [
            # Aynı hücrede iki aktif numune -> çakışma
            {"id": "o1", "konum": {"konteyner_id": "k1", "satir": 1, "sutun": 2}},
            {"id": "o2", "konum": {"konteyner_id": "k1", "satir": 1, "sutun": 2}},
            # Aynı hücrede biri silinmiş / pasif -> çakışma yok
            {"id": "o3", "konum": {"konteyner_id": "k1", "satir": 2, "sutun": 1}},
            {
                "id": "o4_silindi",
                "silindi": True,
                "konum": {"konteyner_id": "k1", "satir": 2, "sutun": 1},
            },
            {
                "id": "o5_pasif",
                "aktif": False,
                "konum": {"konteyner_id": "k1", "satir": 2, "sutun": 1},
            },
            {
                "id": "o6_tukendi",
                "durum": "tukendi",
                "konum": {"konteyner_id": "k1", "satir": 2, "sutun": 1},
            },
        ]

        cakismalar = fl.konum_cakismalari(ornekler)
        assert len(cakismalar) == 1
        assert cakismalar[0]["konteyner_id"] == "k1"
        assert (cakismalar[0]["satir"], cakismalar[0]["sutun"]) == (1, 2)
        assert cakismalar[0]["ornek_ids"] == ["o1", "o2"]

        izgara = fl.kutu_izgarasi(kutu, ornekler)
        assert len(izgara["cakismalar"]) == 1
        assert izgara["cakismalar"][0]["etiket"] == "A2"
        assert izgara["dolu_sayisi"] == 2  # (1,2) ve (2,1)

    def test_kutu_izgarasi_gecersiz_boyut_ve_stil(self):
        with pytest.raises(ValueError):
            fl.kutu_izgarasi({"id": "k1", "satir_sayisi": 0, "sutun_sayisi": 3}, [])
        with pytest.raises(ValueError):
            fl.kutu_izgarasi(
                {"id": "k1", "satir_sayisi": 2, "sutun_sayisi": 2, "etiket_stili": "x"},
                [],
            )


# ---------------------------------------------------------------------------
# 4. DAG İşlemleri (Soy Ağacı, Türetme, Donma-Çözülme)
# ---------------------------------------------------------------------------


class TestDagVeTuretme:
    def test_dag_dongu_var_mi_ve_ebeveyn_bagla(self):
        ornekler = {
            "a": {"id": "a", "ebeveyn_ids": []},
            "b": {"id": "b", "ebeveyn_ids": ["a"]},
            "c": {"id": "c", "ebeveyn_ids": ["a"]},
            "d": {"id": "d", "ebeveyn_ids": ["b"]},
        }

        # Kendi kendine döngü
        assert fl.dag_dongu_var_mi(ornekler, "a", "a") is True
        # Dolaylı döngü: a -> d (d -> b -> a olduğu için)
        assert fl.dag_dongu_var_mi(ornekler, "a", "d") is True
        # Geçerli elmas DAG: d -> c (c -> a) döngü oluşturmaz
        assert fl.dag_dongu_var_mi(ornekler, "d", "c") is False

        fl.ebeveyn_bagla(ornekler, "d", "c")
        assert ornekler["d"]["ebeveyn_ids"] == ["b", "c"]
        # Aynı bağı tekrar eklemek yinelemez
        fl.ebeveyn_bagla(ornekler, "d", "c")
        assert ornekler["d"]["ebeveyn_ids"] == ["b", "c"]

        with pytest.raises(ValueError):
            fl.ebeveyn_bagla(ornekler, "a", "d")
        with pytest.raises(ValueError):
            fl.ebeveyn_bagla(ornekler, "yok", "a")
        with pytest.raises(ValueError):
            fl.ebeveyn_bagla(ornekler, "a", "yok")

    @pytest.mark.parametrize("tip", ["alikot", "ekstraksiyon", "pasaj", "cryo"])
    def test_turet_ornek_tipleri_ve_hacim_dusumu(self, tip):
        ana = {"id": "ana1", "ad": "HeLa", "hacim_ul": 100.0}
        konum = {"konteyner_id": "k1", "satir": 1, "sutun": 1}

        yeni = fl.turet_ornek(ana, tip, "t1", hacim_ul=25.0, konum=konum)
        assert ana["hacim_ul"] == pytest.approx(75.0)
        assert yeni["id"] == "t1"
        assert yeni["turetme_tipi"] == tip
        assert yeni["ebeveyn_ids"] == ["ana1"]
        assert yeni["donma_cozulme"] == 0
        assert yeni["hacim_ul"] == 25.0
        assert yeni["konum"] == konum
        assert yeni["aktif"] is True
        # Konum derin kopyalanmalı
        konum["satir"] = 99
        assert yeni["konum"]["satir"] == 1

    def test_turet_ornek_hata_durumlari(self):
        ana = {"id": "ana1", "ad": "HeLa", "hacim_ul": 20.0}
        with pytest.raises(ValueError):
            fl.turet_ornek(ana, "gecersiz", "t1")
        with pytest.raises(ValueError):
            fl.turet_ornek(ana, "alikot", "")
        with pytest.raises(ValueError):
            fl.turet_ornek(ana, "alikot", "ana1")
        with pytest.raises(ValueError):
            fl.turet_ornek(ana, "alikot", "t1", hacim_ul=0)
        with pytest.raises(ValueError):
            fl.turet_ornek(ana, "alikot", "t1", hacim_ul=-5)
        with pytest.raises(ValueError):
            fl.turet_ornek(ana, "alikot", "t1", hacim_ul=25.0)
        with pytest.raises(ValueError):
            fl.turet_ornek({"ad": "idsiz"}, "alikot", "t1")

    def test_donma_cozulme_artir(self):
        ornek = {"id": "o1", "donma_cozulme": 1}
        fl.donma_cozulme_artir(ornek)
        assert ornek["donma_cozulme"] == 2
        fl.donma_cozulme_artir(ornek, miktar=3)
        assert ornek["donma_cozulme"] == 5

        with pytest.raises(ValueError):
            fl.donma_cozulme_artir(ornek, miktar=-1)

    def test_soy_agaci_getir(self):
        ornekler = {
            "kok_ata": {"id": "kok_ata", "ebeveyn_ids": []},
            "ebeveyn": {"id": "ebeveyn", "ebeveyn_ids": ["kok_ata"]},
            "hedef": {"id": "hedef", "ebeveyn_ids": ["ebeveyn"]},
            "cocuk1": {"id": "cocuk1", "ebeveyn_ids": ["hedef"]},
            "cocuk2": {"id": "cocuk2", "ebeveyn_ids": ["hedef"]},
            "torun": {"id": "torun", "ebeveyn_ids": ["cocuk1"]},
        }

        ozet = fl.soy_agaci_getir(ornekler, "hedef")
        assert ozet["kok_id"] == "hedef"
        assert ozet["toplam_ata"] == 2
        assert ozet["toplam_torun"] == 3
        assert [o["id"] for o in ozet["atalar"][0]] == ["ebeveyn"]
        assert [o["id"] for o in ozet["atalar"][1]] == ["kok_ata"]
        assert {o["id"] for o in ozet["torunlar"][0]} == {"cocuk1", "cocuk2"}
        assert [o["id"] for o in ozet["torunlar"][1]] == ["torun"]

        with pytest.raises(ValueError):
            fl.soy_agaci_getir(ornekler, "olmayan")


# ---------------------------------------------------------------------------
# 5. Petri-Cryo Bağlantısı ve Arıza Etki Raporu
# ---------------------------------------------------------------------------


class TestPetriCryoVeArizaEtki:
    def test_petri_cryo_bagla(self):
        petri = {"id": "petri_7"}
        ornek = {"id": "cryo_1", "ad": "Stok 1"}

        sonuc = fl.petri_cryo_bagla(petri, ornek)
        assert sonuc["kaynak_petri_id"] == "petri_7"
        assert petri["cryo_sample_ids"] == ["cryo_1"]

        # Tekrar bağlandığında cryo_sample_ids yinelenmemeli
        fl.petri_cryo_bagla(petri, ornek)
        assert petri["cryo_sample_ids"] == ["cryo_1"]

        with pytest.raises(ValueError):
            fl.petri_cryo_bagla({"id": ""}, ornek)

    def test_dondurucu_etkilenen_ornekler_rekursif(self):
        konteynerler = []
        fl.konteyner_ekle(konteynerler, id="d1", ad="Dondurucu 1", tip="dondurucu")
        fl.konteyner_ekle(konteynerler, id="r1", ad="Raf 1", tip="raf", ebeveyn_id="d1")
        fl.konteyner_ekle(konteynerler, id="k1", ad="Kutu 1", tip="kutu", ebeveyn_id="r1")
        fl.konteyner_ekle(konteynerler, id="k2", ad="Kutu 2", tip="kutu", ebeveyn_id="d1")
        # Farklı dondurucu
        fl.konteyner_ekle(konteynerler, id="d2", ad="Dondurucu 2", tip="dondurucu")
        fl.konteyner_ekle(konteynerler, id="k3", ad="Kutu 3", tip="kutu", ebeveyn_id="d2")

        ornekler = [
            {"id": "o1", "konum": {"konteyner_id": "k1", "satir": 1, "sutun": 1}},
            {"id": "o2", "konum": {"konteyner_id": "k2", "satir": 1, "sutun": 1}},
            {
                "id": "o3_silindi",
                "silindi": True,
                "konum": {"konteyner_id": "k1", "satir": 1, "sutun": 2},
            },
            {
                "id": "o4_tukendi",
                "durum": "tukendi",
                "konum": {"konteyner_id": "k1", "satir": 1, "sutun": 3},
            },
            {"id": "o5_diger", "konum": {"konteyner_id": "k3", "satir": 1, "sutun": 1}},
        ]

        d1_etkilenen = fl.dondurucu_etkilenen_ornekler(konteynerler, ornekler, "d1")
        assert [o["id"] for o in d1_etkilenen] == ["o1", "o2"]

        r1_etkilenen = fl.dondurucu_etkilenen_ornekler(konteynerler, ornekler, "r1")
        assert [o["id"] for o in r1_etkilenen] == ["o1"]

        assert fl.dondurucu_etkilenen_ornekler(konteynerler, ornekler, "yok") == []
