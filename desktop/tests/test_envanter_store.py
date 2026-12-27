import hashlib
import json
import os
import re

import pytest

from core import envanter_store as es


def _kayit(**alanlar):
    temel = {
        "eid": "e1",
        "ad": "M",
        "miktar": 1.0,
        "birim": "adet",
        "kapsam": "proje",
        "proje_ids": [],
        "bagli_projeler": [],
    }
    temel.update(alanlar)
    return temel


def test_ekle_lab_hedefi_kapsam_ve_yol(isolate_envanter):
    k = es.ekle({"ad": "Kir", "miktar": 1.5, "birim": "adet"}, "lab")

    assert k["kapsam"] == es.KAPSAM_LAB
    assert k["proje_ids"] == []
    assert isinstance(k["miktar"], float)
    assert os.path.isfile(os.path.join(isolate_envanter, "lab", "envanter.json"))
    assert es.tumunu_oku()[k["eid"]]["kaynak"] == "lab"


def test_ekle_proje_hedefi_kapsam_ve_proje_ids(isolate_envanter):
    k = es.ekle({"ad": "Metanol", "miktar": 10, "birim": "ml"}, "proj_a")

    assert k["kapsam"] == es.KAPSAM_PROJE
    assert k["proje_ids"] == ["proj_a"]
    assert os.path.isfile(
        os.path.join(isolate_envanter, "projeler", "proj_a", "envanter.json")
    )


def test_ekle_eid_uretilir_ve_tekrarlanamaz():
    k1 = es.ekle({"ad": "X", "miktar": 1, "birim": "adet"}, "lab")

    assert re.fullmatch(r"[0-9a-f]{32}", k1["eid"])
    with pytest.raises(ValueError):
        es.ekle({"eid": k1["eid"], "ad": "Y", "miktar": 1, "birim": "adet"}, "lab")
    assert len(es.tumunu_oku()) == 1


def test_ekle_girdi_dogrulama():
    with pytest.raises(ValueError):
        es.ekle("dict degil", "lab")
    with pytest.raises(ValueError):
        es.ekle({"miktar": 1, "birim": "adet"}, "lab")
    with pytest.raises(ValueError):
        es.ekle({"ad": "X", "birim": "adet"}, "lab")
    with pytest.raises(ValueError):
        es.ekle({"ad": "X", "miktar": "sayi degil", "birim": "adet"}, "lab")


def test_hedef_yolu_lab_ve_proje(isolate_envanter):
    assert es.hedef_yolu("lab") == os.path.join(isolate_envanter, "lab", "envanter.json")
    assert es.hedef_yolu("p1") == os.path.join(
        isolate_envanter, "projeler", "p1", "envanter.json"
    )


def test_gorunur_lab_proje_ids():
    k = _kayit(kapsam="lab", proje_ids=["p1"])

    assert es.gorunur(k, "p1", kullanicinin_projeleri={"p9"}) is True
    assert es.gorunur(k, "p2", kullanicinin_projeleri={"p1"}) is False
    assert es.gorunur(k, "p2", kullanicinin_projeleri=None) is True


def test_gorunur_lab_bagli_projeler():
    k = _kayit(kapsam="lab", bagli_projeler=["p1"])

    assert es.gorunur(k, "p1", kullanicinin_projeleri=set()) is True
    assert es.gorunur(k, "p2", kullanicinin_projeleri={"p9"}) is False
    assert es.gorunur(k, "p2", kullanicinin_projeleri=None) is True


def test_gorunur_lab_kullanici_projeleri_kumesi():
    k = _kayit(kapsam="lab")

    assert es.gorunur(k, "p1", kullanicinin_projeleri={"p1"}) is True
    assert es.gorunur(k, "p2", kullanicinin_projeleri={"p1"}) is False


def test_gorunur_lab_kumesi_verilmezse_sinirsiz():
    k = _kayit(kapsam="lab")

    assert es.gorunur(k, "herhangi", kullanicinin_projeleri=None) is True


def test_gorunur_proje_kapsaminda_kullanici_kumesi_etersiz():
    k = _kayit(kapsam="proje")

    assert es.gorunur(k, "p1", kullanicinin_projeleri={"p1"}) is False


def test_gorunur_proje_kapsam_uyelik_yeterli():
    k = _kayit(kapsam="proje", proje_ids=["p1"])

    assert es.gorunur(k, "p1", kullanicinin_projeleri=set()) is True
    assert es.gorunur(k, "p2", kullanicinin_projeleri={"p1", "p2"}) is False


def test_gorunur_kapsamsiz_kayit_proje_varsayilir_ve_gecersiz_girdi():
    kapsamsiz = {"eid": "e", "ad": "M", "proje_ids": ["p1"]}

    assert es.gorunur(kapsamsiz, "p1") is True
    assert es.gorunur({"eid": "e", "ad": "M"}, "p1") is False
    assert es.gorunur(None, "p1") is False
    assert es.gorunur(kapsamsiz, "") is False
    assert es.gorunur("dict degil", "p1") is False


def test_dusme_hedefi_ayni_ad_proje_kazanir():
    pr = es.ekle({"ad": "Etanol", "miktar": 10, "birim": "ml"}, "p1")
    lab = es.ekle({"ad": "Etanol", "miktar": 99, "birim": "ml"}, "lab")

    hedef = es.dusme_hedefi("p1", None, "ETANOL", None)

    assert hedef is not None
    kayit, yol = hedef
    assert kayit["eid"] == pr["eid"]
    assert kayit["eid"] != lab["eid"]
    assert yol == es.hedef_yolu("p1")


def test_dusme_hedefi_yalniz_lab_kaydi():
    lab = es.ekle({"ad": "Metanol", "miktar": 5, "birim": "ml"}, "lab")

    hedef = es.dusme_hedefi("p1", None, "Metanol", {"p1"})
    assert hedef is not None
    assert hedef[0]["eid"] == lab["eid"]
    assert hedef[1] == es.hedef_yolu("lab")

    assert es.dusme_hedefi("p1", None, "Metanol", set()) is None
    assert es.dusme_hedefi("p1", None, "Olmayan", {"p1"}) is None


def test_dusme_hedefi_env_id_ayni_kapsamda_oncelikli():
    a = es.ekle({"ad": "Etanol", "miktar": 10, "birim": "ml"}, "p1")
    b = es.ekle({"ad": "Buf", "miktar": 3, "birim": "g"}, "p1")

    hedef = es.dusme_hedefi("p1", b["eid"], "Etanol", None)

    assert hedef is not None
    assert hedef[0]["eid"] == b["eid"]


def test_dusme_hedefi_kapsam_onceligi_env_idden_once():
    pr = es.ekle({"ad": "Etanol", "miktar": 1, "birim": "ml"}, "p1")
    lab = es.ekle({"ad": "Lab Kaydi", "miktar": 9, "birim": "ml"}, "lab")

    hedef = es.dusme_hedefi("p1", lab["eid"], "Etanol", None)

    assert hedef is not None
    assert hedef[0]["eid"] == pr["eid"]


def test_dusme_hedefi_bos_girdi():
    es.ekle({"ad": "M", "miktar": 1, "birim": "adet"}, "p1")

    assert es.dusme_hedefi("", "e", "ad", None) is None
    assert es.dusme_hedefi("p1", None, "", None) is None
    assert es.dusme_hedefi("p1", None, "   ", None) is None


def test_azalt_birim_donusumu_kutle():
    k = es.ekle({"ad": "Tuz", "miktar": 10, "birim": "g"}, "lab")

    s = es.azalt(es.hedef_yolu("lab"), k["eid"], 1000, "mg")

    assert s["yeni_miktar"] == pytest.approx(9.0)
    assert s["kisitli"] is False
    assert es.tumunu_oku()[k["eid"]]["miktar"] == pytest.approx(9.0)


def test_azalt_birim_donusumu_hacim():
    k = es.ekle({"ad": "Su", "miktar": 5, "birim": "ml"}, "lab")

    s = es.azalt(es.hedef_yolu("lab"), k["eid"], 2000, "µL")

    assert s["yeni_miktar"] == pytest.approx(3.0)


def test_azalt_birim_donusumu_adet_tane():
    k = es.ekle({"ad": "Bardak", "miktar": 10, "birim": "adet"}, "lab")

    s = es.azalt(es.hedef_yolu("lab"), k["eid"], 4, "tane")

    assert s["yeni_miktar"] == pytest.approx(6.0)


def test_azalt_kisitlama_negatif_sifirlanir():
    k = es.ekle({"ad": "Az", "miktar": 2, "birim": "g"}, "lab")

    s = es.azalt(es.hedef_yolu("lab"), k["eid"], 5, "g")

    assert s["yeni_miktar"] == 0.0
    assert s["kisitli"] is True
    assert s["kayit"]["miktar"] == 0.0
    assert es.tumunu_oku()[k["eid"]]["miktar"] == 0.0


def test_azalt_uyumsuz_birim_ailesi_ve_bilinmeyen_birim():
    k = es.ekle({"ad": "Toz", "miktar": 5, "birim": "g"}, "lab")

    with pytest.raises(ValueError):
        es.azalt(es.hedef_yolu("lab"), k["eid"], 1, "ml")
    with pytest.raises(ValueError):
        es.azalt(es.hedef_yolu("lab"), k["eid"], 1, "birimyok")
    assert es.tumunu_oku()[k["eid"]]["miktar"] == 5.0


def test_azalt_negatif_miktar_ve_eksik_eid():
    k = es.ekle({"ad": "X", "miktar": 5, "birim": "g"}, "lab")

    with pytest.raises(ValueError):
        es.azalt(es.hedef_yolu("lab"), k["eid"], -1, "g")
    with pytest.raises(ValueError):
        es.azalt(es.hedef_yolu("lab"), "olmayan-eid", 1, "g")
    assert es.tumunu_oku()[k["eid"]]["miktar"] == 5.0


def test_azalt_env_root_disi_yol_reddedilir(tmp_path):
    dis = tmp_path / "disari" / "envanter.json"

    with pytest.raises(ValueError):
        es.azalt(str(dis), "e", 1, "g")


def test_uyari_gerekir_esik_kurallari():
    assert es.uyari_gerekir({"miktar": 0, "uyari_esigi": 0}) is False
    assert es.uyari_gerekir({"miktar": 5, "uyari_esigi": 5}) is True
    assert es.uyari_gerekir({"miktar": 5.1, "uyari_esigi": 5}) is False
    assert es.uyari_gerekir({"miktar": 4, "uyari_esigi": 5}) is True
    assert es.uyari_gerekir({"miktar": 1}) is False
    assert es.uyari_gerekir({"miktar": "4,0", "uyari_esigi": "4"}) is True
    assert es.uyari_gerekir("dict degil") is False
    assert es.uyari_gerekir(None) is False


def test_bagla_cikar_bag_idempotent():
    k = es.ekle({"ad": "M", "miktar": 1, "birim": "adet"}, "lab")

    r1 = es.bagla(k["eid"], "p1")
    r2 = es.bagla(k["eid"], "p1")
    assert r1["bagli_projeler"] == ["p1"]
    assert r2["bagli_projeler"] == ["p1"]
    assert es.tumunu_oku()[k["eid"]]["bagli_projeler"] == ["p1"]

    r3 = es.cikar_bag(k["eid"], "p1")
    r4 = es.cikar_bag(k["eid"], "p1")
    assert r3["bagli_projeler"] == []
    assert r4["bagli_projeler"] == []
    assert es.tumunu_oku()[k["eid"]]["bagli_projeler"] == []


def test_bagla_eksik_ve_guvenli_ad_kontrolu():
    k = es.ekle({"ad": "M", "miktar": 1, "birim": "adet"}, "lab")

    with pytest.raises(ValueError):
        es.bagla("olmayan-eid", "p1")
    with pytest.raises(ValueError):
        es.bagla(k["eid"], "../kotu")
    with pytest.raises(ValueError):
        es.cikar_bag(k["eid"], "p1/../p2")


def test_sil():
    k = es.ekle({"ad": "M", "miktar": 1, "birim": "adet"}, "lab")

    assert es.sil(k["eid"]) is True
    assert es.sil(k["eid"]) is False
    assert es.sil("") is False
    assert es.tumunu_oku() == {}


def test_guncelle_ve_degistirilemez_alanlar():
    k = es.ekle({"ad": "M", "miktar": 5, "birim": "g", "kapsam": "lab"}, "lab")

    g = es.guncelle(k["eid"], {"miktar": "3,5", "ad": "M2", "kapsam": es.KAPSAM_PROJE})
    assert g["miktar"] == 3.5
    assert g["ad"] == "M2"
    assert g["kapsam"] == es.KAPSAM_PROJE
    assert g["olusturma"] == k["olusturma"]

    for gasp in ("eid", "kaynak", "olusturma", "guncelleme"):
        with pytest.raises(ValueError):
            es.guncelle(k["eid"], {gasp: "x"})
    with pytest.raises(ValueError):
        es.guncelle(k["eid"], {})
    with pytest.raises(ValueError):
        es.guncelle("", {"ad": "x"})
    with pytest.raises(ValueError):
        es.guncelle("olmayan", {"ad": "x"})
    with pytest.raises(ValueError):
        es.guncelle(k["eid"], {"ad": "   "})
    with pytest.raises(ValueError):
        es.guncelle(k["eid"], {"kapsam": "takim"})


def test_migration_temel_ve_idempotent():
    projeler = {
        "p1": {
            "id": "p1",
            "ad": "P1",
            "envanter": [
                {
                    "ad": "Asit",
                    "miktar": "2,5",
                    "birim": "mg",
                    "eid": "E1",
                    "uyari_esigi": "1,5",
                    "saklama_kosulu": "Serin",
                },
                {"ad": "Baz", "miktar": 3, "birim": "adet"},
            ],
        },
        "p2": {"id": "p2", "envanter": []},
        "bozuk": "dict degil",
    }

    n = es.migrate_projects_to_store(projeler)

    assert n == 2
    assert "envanter" not in projeler["p1"]
    assert projeler["p1"]["envanter_migrated"] is True
    assert projeler["p2"]["envanter_migrated"] is True
    assert projeler["bozuk"] == "dict degil"

    with open(es.hedef_yolu("p1"), encoding="utf-8") as f:
        kayitlar = json.load(f)["kayitlar"]
    assert len(kayitlar) == 2

    e1_eid = hashlib.md5(b"E1").hexdigest()
    e1 = next(k for k in kayitlar if k["eid"] == e1_eid)
    assert e1["miktar"] == 2.5
    assert e1["uyari_esigi"] == 1.5
    assert e1["birim"] == "mg"
    assert e1["ad"] == "Asit"
    assert e1["saklama_kosulu"] == "Serin"
    assert e1["kapsam"] == "proje"
    assert e1["proje_ids"] == ["p1"]

    diger = next(k for k in kayitlar if k["eid"] != e1_eid)
    assert re.fullmatch(r"[0-9a-f]{32}", diger["eid"])
    assert diger["miktar"] == 3.0

    assert es.migrate_projects_to_store(projeler) == 0


def test_migration_tekrar_cagriliginda_ayni_eid_atlanir():
    projeler = {
        "p1": {"id": "p1", "envanter": [{"ad": "A", "miktar": 1, "birim": "adet", "eid": "E9"}]}
    }
    assert es.migrate_projects_to_store(projeler) == 1

    projeler["p1"]["envanter_migrated"] = False
    projeler["p1"]["envanter"] = [
        {"ad": "A", "miktar": 99, "birim": "adet", "eid": "E9"}
    ]
    assert es.migrate_projects_to_store(projeler) == 0

    with open(es.hedef_yolu("p1"), encoding="utf-8") as f:
        kayitlar = json.load(f)["kayitlar"]
    assert len(kayitlar) == 1
    assert kayitlar[0]["miktar"] == 1.0
    assert projeler["p1"]["envanter_migrated"] is True
    assert "envanter" not in projeler["p1"]


def test_migration_eid_32hex_normalize_ve_idempotent(isolate_envanter):
    tireli = "c0978e01-a6e0-4f3d-9b12-1234567890ab"
    kisa = "15dbef38"
    gecerli = "a" * 32
    ham = [
        {"ad": "A", "miktar": 1, "birim": "adet", "eid": tireli},
        {"ad": "B", "miktar": 2, "birim": "adet", "eid": kisa},
        {"ad": "C", "miktar": 3, "birim": "adet", "eid": gecerli},
    ]
    projeler = {"p1": {"id": "p1", "envanter": list(ham)}}

    assert es.migrate_projects_to_store(projeler) == 3

    with open(es.hedef_yolu("p1"), encoding="utf-8") as f:
        kayitlar = json.load(f)["kayitlar"]
    eids = {k["eid"] for k in kayitlar}
    assert hashlib.md5(tireli.encode("utf-8")).hexdigest() in eids
    assert hashlib.md5(kisa.encode("utf-8")).hexdigest() in eids
    assert gecerli in eids
    assert all(re.fullmatch(r"[0-9a-f]{32}", e) for e in eids)

    projeler["p1"]["envanter_migrated"] = False
    projeler["p1"]["envanter"] = list(ham)
    assert es.migrate_projects_to_store(projeler) == 0
    with open(es.hedef_yolu("p1"), encoding="utf-8") as f:
        assert len(json.load(f)["kayitlar"]) == 3


def test_migration_lab_kapsami_ve_kontroller():
    projeler = {"p1": {"id": "p1", "envanter": [{"ad": "A", "miktar": 1, "birim": "adet"}]}}
    assert es.migrate_projects_to_store(projeler, kime_ait_kapsam="lab") == 1

    with open(es.hedef_yolu("p1"), encoding="utf-8") as f:
        kayitlar = json.load(f)["kayitlar"]
    assert kayitlar[0]["kapsam"] == "lab"

    with pytest.raises(ValueError):
        es.migrate_projects_to_store(projeler, kime_ait_kapsam="takim")
    with pytest.raises(ValueError):
        es.migrate_projects_to_store([])
    with pytest.raises(ValueError):
        es.migrate_projects_to_store(
            {"../kotu": {"envanter": [{"ad": "A", "miktar": 1, "birim": "adet"}]}}
        )


def test_path_traversal_hedef_ve_pid_reddi():
    with pytest.raises(ValueError):
        es.hedef_yolu("../disari")
    with pytest.raises(ValueError):
        es.hedef_yolu("a/b")
    with pytest.raises(ValueError):
        es.hedef_yolu("")
    with pytest.raises(ValueError):
        es.ekle({"ad": "X", "miktar": 1, "birim": "adet"}, "../../x")

    k = es.ekle({"ad": "X", "miktar": 1, "birim": "adet"}, "lab")
    with pytest.raises(ValueError):
        es.bagla(k["eid"], "p1/../p2")
    with pytest.raises(ValueError):
        es.cikar_bag(k["eid"], "..")
    assert es.tumunu_oku()[k["eid"]]["bagli_projeler"] == []


def test_env_root_tmp_izolasyonu_gercek_ev_yazilmaz(isolate_envanter):
    gercek = os.path.join(os.path.expanduser("~"), ".local", "share", "LabMate", "envanter")
    onceden_var = os.path.exists(gercek)

    k = es.ekle({"ad": "YalnizTmp", "miktar": 1, "birim": "adet"}, "lab")

    assert es.ENV_ROOT == isolate_envanter
    assert es.hedef_yolu("lab").startswith(isolate_envanter)
    assert os.path.isfile(os.path.join(isolate_envanter, "lab", "envanter.json"))
    assert k["eid"] in es.tumunu_oku()
    if not onceden_var:
        assert not os.path.exists(gercek)


def test_tumunu_oku_derin_kopya_ve_cache_sifirlama():
    k = es.ekle({"ad": "A", "miktar": 1, "birim": "adet"}, "lab")

    alinan = es.tumunu_oku()
    alinan[k["eid"]]["ad"] = "DEGISIK"
    assert es.tumunu_oku()[k["eid"]]["ad"] == "A"

    es.sifirla_cache()
    assert es.tumunu_oku()[k["eid"]]["ad"] == "A"


def test_tumunu_oku_lab_ve_proje_kaynaklarini_birlestirir():
    es.ekle({"ad": "L", "miktar": 1, "birim": "adet"}, "lab")
    es.ekle({"ad": "P", "miktar": 1, "birim": "adet"}, "p1")
    es.ekle({"ad": "Q", "miktar": 1, "birim": "adet"}, "p2")

    tum = es.tumunu_oku()
    kaynaklar = sorted(v["kaynak"] for v in tum.values())

    assert kaynaklar == ["lab", "projeler/p1", "projeler/p2"]
