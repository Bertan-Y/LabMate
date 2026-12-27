import json
from unittest.mock import MagicMock

from core import envanter_store as es


def _backend(app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    backend._envanter_guncelle_sync = MagicMock()
    return backend


def test_stok_dus_proje_kapsami_labdan_once(app_module, mock_main_window):
    lab = es.ekle({"ad": "Etanol", "miktar": 100, "birim": "ml"}, "lab")
    pr = es.ekle({"ad": "Etanol", "miktar": 10, "birim": "ml"}, "proj_123")
    backend = _backend(app_module, mock_main_window)

    son = backend.prosedur_stok_dus(
        "proj_123", [{"name": "Etanol", "amount": 4, "unit": "ml"}]
    )

    assert son == [
        {
            "ad": "Etanol",
            "dusulen": 4.0,
            "kalan": 6.0,
            "kisitli": False,
            "bulunamadi": False,
        }
    ]
    tum = es.tumunu_oku()
    assert tum[pr["eid"]]["miktar"] == 6.0
    assert tum[lab["eid"]]["miktar"] == 100.0
    backend._envanter_guncelle_sync.assert_called_once()


def test_stok_dus_bulunamadi_ve_girdi_eleme(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)

    son = backend.prosedur_stok_dus(
        "proj_123",
        [
            {"name": "Olmayan", "amount": 1, "unit": "g"},
            {"name": "", "env_id": "", "amount": 1},
            "dict degil",
        ],
    )

    assert son == [
        {
            "ad": "Olmayan",
            "dusulen": 0.0,
            "kalan": None,
            "kisitli": False,
            "bulunamadi": True,
        }
    ]
    backend._envanter_guncelle_sync.assert_not_called()


def test_stok_dus_kisitlama_sifirlanir(app_module, mock_main_window):
    k = es.ekle({"ad": "Az", "miktar": 2, "birim": "g"}, "proj_123")
    backend = _backend(app_module, mock_main_window)

    son = backend.prosedur_stok_dus(
        "proj_123", [{"name": "Az", "amount": 5, "unit": "g"}]
    )

    assert son[0]["bulunamadi"] is False
    assert son[0]["kisitli"] is True
    assert son[0]["kalan"] == 0.0
    assert son[0]["dusulen"] == 2.0
    assert es.tumunu_oku()[k["eid"]]["miktar"] == 0.0
    backend._envanter_guncelle_sync.assert_called_once()


def test_stok_dus_uyumsuz_birim_ailesi_bulunamadi_olarak_doner(
    app_module, mock_main_window
):
    k = es.ekle({"ad": "Toz", "miktar": 5, "birim": "g"}, "proj_123")
    backend = _backend(app_module, mock_main_window)

    son = backend.prosedur_stok_dus(
        "proj_123", [{"name": "Toz", "amount": 1, "unit": "ml"}]
    )

    assert son[0]["bulunamadi"] is True
    assert son[0]["kalan"] == 5.0
    assert son[0]["dusulen"] == 0.0
    assert son[0]["kisitli"] is False
    assert es.tumunu_oku()[k["eid"]]["miktar"] == 5.0
    backend._envanter_guncelle_sync.assert_not_called()


def test_stok_dus_birim_donusumu(app_module, mock_main_window):
    k = es.ekle({"ad": "Tuz", "miktar": 10, "birim": "g"}, "proj_123")
    backend = _backend(app_module, mock_main_window)

    son = backend.prosedur_stok_dus(
        "proj_123", [{"name": "Tuz", "amount": "1000", "unit": "mg"}]
    )

    assert son[0]["bulunamadi"] is False
    assert son[0]["kalan"] == 9.0
    assert son[0]["dusulen"] == 1.0

    son2 = backend.prosedur_stok_dus(
        "proj_123", [{"name": "Tuz", "amount": "0,5", "unit": "g"}]
    )
    assert son2[0]["kalan"] == 8.5
    assert son2[0]["dusulen"] == 0.5
    assert es.tumunu_oku()[k["eid"]]["miktar"] == 8.5


def test_stok_dus_env_id_ile_eslesme(app_module, mock_main_window):
    k = es.ekle({"ad": "Dogru Ad", "miktar": 5, "birim": "g"}, "proj_123")
    backend = _backend(app_module, mock_main_window)

    son = backend.prosedur_stok_dus(
        "proj_123",
        [{"name": "Yanlis Ad", "env_id": k["eid"], "amount": 1, "unit": "g"}],
    )

    assert son[0]["bulunamadi"] is False
    assert son[0]["ad"] == "Dogru Ad"
    assert son[0]["kalan"] == 4.0


def test_stok_dus_kullanici_projeleri_liste_ve_tuple(app_module, mock_main_window):
    es.ekle({"ad": "Metanol", "miktar": 5, "birim": "ml"}, "lab")
    backend = _backend(app_module, mock_main_window)

    son = backend.prosedur_stok_dus(
        "proj_123",
        [{"name": "Metanol", "amount": 1, "unit": "ml"}],
        kullanici_projeleri=("proj_123",),
    )
    assert son[0]["bulunamadi"] is False
    assert son[0]["kalan"] == 4.0

    son2 = backend.prosedur_stok_dus(
        "proj_123",
        [{"name": "Metanol", "amount": 1, "unit": "ml"}],
        kullanici_projeleri=[],
    )
    assert son2[0]["bulunamadi"] is True
    assert any(v["miktar"] == 4.0 for v in es.tumunu_oku().values())


def test_stok_dus_kullanici_kumesi_varsayilani(app_module, mock_main_window):
    es.ekle({"ad": "Metanol", "miktar": 5, "birim": "ml"}, "lab")
    backend = _backend(app_module, mock_main_window)

    son = backend.prosedur_stok_dus(
        "proj_123", [{"name": "Metanol", "amount": 1, "unit": "ml"}]
    )

    assert son[0]["bulunamadi"] is False
    backend._envanter_guncelle_sync.assert_called_once()


def test_stok_dus_girdi_dogrulama(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)

    assert backend.prosedur_stok_dus("", [{"name": "x"}]) == []
    assert backend.prosedur_stok_dus("proj_123", "liste degil") == []
    backend._envanter_guncelle_sync.assert_not_called()


def test_stok_dus_html_json_katmani(app_module, mock_main_window):
    es.ekle({"ad": "Tuz", "miktar": 10, "birim": "g"}, "proj_123")
    backend = _backend(app_module, mock_main_window)

    cikti = backend.prosedur_stok_dus_html(
        "proj_123", json.dumps([{"name": "Tuz", "amount": 1, "unit": "g"}])
    )

    assert isinstance(cikti, str)
    veri = json.loads(cikti)
    assert veri[0]["bulunamadi"] is False
    assert veri[0]["kalan"] == 9.0
    assert json.loads(backend.prosedur_stok_dus_html("proj_123", "bozuk json")) == []
    assert (
        json.loads(backend.prosedur_stok_dus_html("proj_123", json.dumps({"a": 1})))
        == []
    )
    backend._envanter_guncelle_sync.assert_called_once()
