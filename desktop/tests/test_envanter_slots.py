import json
import os
from unittest.mock import patch

from PyQt5.QtWidgets import QMessageBox

from core import envanter_store as es


def _backend(app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    payloadlar = []
    backend.update_data.connect(lambda d: payloadlar.append(json.loads(d)))
    return backend, payloadlar


def _son_uyari_ids(payloadlar):
    return [u["eid"] for u in payloadlar[-1]["envanter_uyarilari"]]


def test_save_envanter_html_ekle(app_module, mock_main_window):
    backend, payloadlar = _backend(app_module, mock_main_window)

    backend.save_envanter_html(
        json.dumps(
            {
                "ad": "Kir",
                "miktar": 12,
                "birim": "adet",
                "kapsam": "proje",
                "uyari_esigi": 3,
                "notlar": "Faz 6a",
            }
        )
    )

    tum = es.tumunu_oku()
    assert len(tum) == 1
    k = next(iter(tum.values()))
    assert k["ad"] == "Kir"
    assert k["miktar"] == 12.0
    assert k["uyari_esigi"] == 3.0
    assert k["kapsam"] == "proje"
    assert "proj_123" in k["proje_ids"]
    assert payloadlar, "kayıttan sonra dashboard push bekleniyor"


def test_save_envanter_html_lab_kapsami(isolate_envanter, app_module, mock_main_window):
    backend, payloadlar = _backend(app_module, mock_main_window)

    backend.save_envanter_html(
        json.dumps({"ad": "Rejans", "miktar": 4, "birim": "adet", "kapsam": "lab"})
    )

    assert os.path.isfile(os.path.join(isolate_envanter, "lab", "envanter.json"))
    tum = es.tumunu_oku()
    assert len(tum) == 1
    k = next(iter(tum.values()))
    assert k["kapsam"] == "lab"
    # P5: lab kapsamına zorunlu proje_ids eklenmez (gelen liste korunur)
    assert k["proje_ids"] == []
    assert payloadlar


def test_save_envanter_html_guncelle_eid(app_module, mock_main_window):
    k = es.ekle({"ad": "Kir", "miktar": 12, "birim": "adet"}, "proj_123")
    backend, payloadlar = _backend(app_module, mock_main_window)

    backend.save_envanter_html(
        json.dumps(
            {
                "eid": k["eid"],
                "ad": "Kir",
                "miktar": 7,
                "birim": "adet",
                "kapsam": "proje",
            }
        )
    )

    tum = es.tumunu_oku()
    assert len(tum) == 1
    assert tum[k["eid"]]["miktar"] == 7.0
    assert tum[k["eid"]]["olusturma"] == k["olusturma"]
    assert payloadlar


def test_save_envanter_html_bilinmeyen_eid_yeni_kayit_acar(app_module, mock_main_window):
    backend, _ = _backend(app_module, mock_main_window)

    backend.save_envanter_html(
        json.dumps(
            {
                "eid": "olmayan",
                "ad": "Yeni",
                "miktar": 1,
                "birim": "adet",
                "kapsam": "proje",
            }
        )
    )

    tum = es.tumunu_oku()
    assert len(tum) == 1
    assert "olmayan" not in tum
    assert next(iter(tum.values()))["ad"] == "Yeni"


def test_save_envanter_html_aktif_proje_yok(app_module, mock_main_window):
    mock_main_window._active_pid = None
    backend, _ = _backend(app_module, mock_main_window)

    yanit = backend.save_envanter_html(json.dumps({"ad": "X", "miktar": 1, "birim": "adet"}))

    assert isinstance(yanit, str)
    assert json.loads(yanit)["ok"] is False
    assert es.tumunu_oku() == {}


def test_save_envanter_html_pid_yok_lab_kaydedilir(isolate_envanter, app_module, mock_main_window):
    mock_main_window._active_pid = None
    backend, _ = _backend(app_module, mock_main_window)

    yanit = backend.save_envanter_html(
        json.dumps({"ad": "Rejans", "miktar": 4, "birim": "adet", "kapsam": "lab"})
    )

    assert json.loads(yanit)["ok"] is True
    assert os.path.isfile(os.path.join(isolate_envanter, "lab", "envanter.json"))
    tum = es.tumunu_oku()
    assert len(tum) == 1
    k = next(iter(tum.values()))
    assert k["kapsam"] == "lab"
    assert k["proje_ids"] == []


def test_save_envanter_html_pid_yok_proje_reddedilir(app_module, mock_main_window):
    mock_main_window._active_pid = None
    backend, _ = _backend(app_module, mock_main_window)

    yanit = backend.save_envanter_html(
        json.dumps({"ad": "Kir", "miktar": 1, "birim": "adet", "kapsam": "proje"})
    )

    assert json.loads(yanit)["ok"] is False
    assert es.tumunu_oku() == {}


def test_gorunur_mu_pid_yok(app_module, mock_main_window):
    lab = es.ekle({"ad": "Rejans", "miktar": 5, "birim": "adet", "kapsam": "lab"}, "lab")
    proje = es.ekle(
        {"ad": "Kir", "miktar": 1, "birim": "adet", "kapsam": "proje",
         "proje_ids": ["proj_123"]},
        "proj_123",
    )
    backend, _ = _backend(app_module, mock_main_window)
    mock_main_window._active_pid = None

    assert backend._gorunur_mu(lab) is True
    assert backend._gorunur_mu(proje) is False
    gorunur = backend._gorunur_envanterler(None)
    assert [k["eid"] for k in gorunur] == [lab["eid"]]
    assert [k["ad"] for k in gorunur] == ["Rejans"]


def test_dashboard_pid_yok_envanter_alani(app_module, mock_main_window):
    es.ekle({"ad": "Rejans", "miktar": 5, "birim": "adet", "kapsam": "lab"}, "lab")
    es.ekle(
        {"ad": "Kir", "miktar": 1, "birim": "adet", "kapsam": "proje",
         "proje_ids": ["proj_123"]},
        "proj_123",
    )
    backend, payloadlar = _backend(app_module, mock_main_window)
    mock_main_window._active_pid = None

    backend.request_data()
    d = payloadlar[-1]

    assert "envanter" in d
    assert d["active_project"] is None
    assert [k["ad"] for k in d["envanter"]] == ["Rejans"]
    assert all(k["kapsam"] == "lab" for k in d["envanter"])


def test_detay_temizleme_pid_yok(app_module, mock_main_window):
    lab = es.ekle({"ad": "Rejans", "miktar": 5, "birim": "adet", "kapsam": "lab"}, "lab")
    proje = es.ekle(
        {"ad": "Kir", "miktar": 1, "birim": "adet", "kapsam": "proje",
         "proje_ids": ["proj_123"]},
        "proj_123",
    )
    backend, payloadlar = _backend(app_module, mock_main_window)

    mock_main_window._active_pid = "proj_123"
    backend.envanter_detay(proje["eid"])
    assert backend._son_envanter_detay is not None

    mock_main_window._active_pid = None
    backend.request_data()
    assert payloadlar[-1]["envanter_detay"] is None
    assert backend._son_envanter_detay is None

    backend.envanter_detay(lab["eid"])
    assert backend._son_envanter_detay is not None
    backend.request_data()
    assert payloadlar[-1]["envanter_detay"] is not None
    assert payloadlar[-1]["envanter_detay"]["kayit"]["eid"] == lab["eid"]


def test_save_envanter_html_gecersiz_girdi(app_module, mock_main_window):
    backend, _ = _backend(app_module, mock_main_window)

    backend.save_envanter_html("bozuk json {")
    backend.save_envanter_html(json.dumps({"miktar": 1, "birim": "adet"}))
    assert es.tumunu_oku() == {}

    with patch("core.backend_web.ModernMessageBox.warning") as mock_warning:
        backend.save_envanter_html(
            json.dumps({"ad": "   ", "miktar": 1, "birim": "adet"})
        )
    assert mock_warning.called
    assert es.tumunu_oku() == {}


def test_bagla_cikar_bag_html_idempotent(app_module, mock_main_window):
    k = es.ekle({"ad": "Rejans", "miktar": 5, "birim": "adet"}, "lab")
    backend, _ = _backend(app_module, mock_main_window)

    # Yetkisiz hedef pid (kullanıcı kümelerinde değil) — ret
    backend.bagla_envanter_html(k["eid"], "proj_9")
    assert es.tumunu_oku()[k["eid"]]["bagli_projeler"] == []

    backend.bagla_envanter_html(k["eid"], "proj_123")
    backend.bagla_envanter_html(k["eid"], "proj_123")
    assert es.tumunu_oku()[k["eid"]]["bagli_projeler"] == ["proj_123"]

    backend.cikar_bag_envanter_html(k["eid"], "proj_123")
    backend.cikar_bag_envanter_html(k["eid"], "proj_123")
    assert es.tumunu_oku()[k["eid"]]["bagli_projeler"] == []


def test_bagla_cikar_bag_html_yetkisiz_kayit(app_module, mock_main_window):
    # proj_123 kullanıcısına ait olmayan kayda bağlama/çıkarma reddi
    k = es.ekle(
        {"ad": "Gizli", "miktar": 5, "birim": "adet", "kapsam": "proje",
         "proje_ids": ["proj_999"]},
        "proj_999",
    )
    backend, _ = _backend(app_module, mock_main_window)

    backend.bagla_envanter_html(k["eid"], "proj_123")
    backend.cikar_bag_envanter_html(k["eid"], "proj_123")

    assert es.tumunu_oku(silinmis=True)[k["eid"]]["bagli_projeler"] == []


def test_bagla_cikar_bag_html_hatali_girdi_sessiz(app_module, mock_main_window):
    k = es.ekle({"ad": "Rejans", "miktar": 5, "birim": "adet"}, "lab")
    backend, _ = _backend(app_module, mock_main_window)

    backend.bagla_envanter_html("", "proj_123")
    backend.cikar_bag_envanter_html(k["eid"], "")
    backend.bagla_envanter_html("olmayan-eid", "proj_123")
    backend.cikar_bag_envanter_html("olmayan-eid", "proj_123")
    backend.bagla_envanter_html(k["eid"], "../kotu")

    assert es.tumunu_oku()[k["eid"]]["bagli_projeler"] == []


def test_envanter_detay_payload(app_module, mock_main_window):
    k = es.ekle({"ad": "Rejans", "miktar": 5, "birim": "adet"}, "lab")
    backend, payloadlar = _backend(app_module, mock_main_window)
    backend.bagla_envanter_html(k["eid"], "proj_123")

    backend.envanter_detay(k["eid"])

    d = backend._son_envanter_detay
    assert d["kayit"]["eid"] == k["eid"]
    assert d["baglanabilir_projeler"] == [{"id": "proj_123", "ad": "Test Project"}]
    assert d["bagli_projeler"] == ["proj_123"]
    son = payloadlar[-1]
    assert son["envanter_detay"] is not None
    assert son["envanter_detay"]["baglanabilir_projeler"] == [
        {"id": "proj_123", "ad": "Test Project"}
    ]

    backend.envanter_detay("olmayan-eid")
    assert backend._son_envanter_detay is None
    assert payloadlar[-1]["envanter_detay"] is None

    backend.envanter_detay("")
    assert payloadlar[-1]["envanter_detay"] is None


def test_delete_envanter_ad_yolu(app_module, mock_main_window):
    k = es.ekle({"ad": "Pipet Ucu", "miktar": 5, "birim": "adet"}, "proj_123")
    backend, payloadlar = _backend(app_module, mock_main_window)

    with patch(
        "core.backend_web.ModernMessageBox.question", return_value=QMessageBox.Yes
    ):
        backend.delete_envanter("Pipet Ucu")

    assert k["eid"] not in es.tumunu_oku()
    assert payloadlar, "silme sonrası dashboard push bekleniyor"


def test_delete_envanter_ad_yolu_vazgec(app_module, mock_main_window):
    k = es.ekle({"ad": "Pipet Ucu", "miktar": 5, "birim": "adet"}, "proj_123")
    backend, _ = _backend(app_module, mock_main_window)

    with patch(
        "core.backend_web.ModernMessageBox.question", return_value=QMessageBox.No
    ):
        backend.delete_envanter("Pipet Ucu")

    assert k["eid"] in es.tumunu_oku()


def test_delete_envanter_bulunamadi_soru_sormaz(app_module, mock_main_window):
    k = es.ekle({"ad": "Pipet Ucu", "miktar": 5, "birim": "adet"}, "proj_123")
    backend, _ = _backend(app_module, mock_main_window)

    with patch("core.backend_web.ModernMessageBox.question") as mock_question:
        backend.delete_envanter("Olmayan Ad")
    mock_question.assert_not_called()

    assert k["eid"] in es.tumunu_oku()


def test_envanter_uyarilari_tetikle_kapat_ve_sifirlama(app_module, mock_main_window):
    k = es.ekle(
        {"ad": "Enzim", "miktar": 5, "birim": "adet", "uyari_esigi": 10},
        "proj_123",
    )
    backend, payloadlar = _backend(app_module, mock_main_window)

    backend.envanter_uyarilari_al()
    assert k["eid"] in _son_uyari_ids(payloadlar)

    backend.envanter_uyarisini_kapat(k["eid"])
    assert mock_main_window.ayarlar["envanter_bastirildi"][k["eid"]] is True
    assert k["eid"] not in _son_uyari_ids(payloadlar)

    backend.envanter_uyarisini_kapat(k["eid"])
    assert mock_main_window.ayarlar["envanter_bastirildi"] == {k["eid"]: True}

    backend._env_bastirma_sifirla({"eid": k["eid"], "miktar": 4, "uyari_esigi": 10})
    assert mock_main_window.ayarlar["envanter_bastirildi"][k["eid"]] is True

    backend._env_bastirma_sifirla(None)
    backend._env_bastirma_sifirla({"eid": k["eid"], "miktar": "sayi degil"})
    assert mock_main_window.ayarlar["envanter_bastirildi"][k["eid"]] is True

    backend.save_envanter_html(
        json.dumps(
            {
                "eid": k["eid"],
                "ad": "Enzim",
                "miktar": 50,
                "birim": "adet",
                "uyari_esigi": 10,
                "kapsam": "proje",
            }
        )
    )
    backend._env_bastirma_sifirla({"eid": k["eid"], "miktar": 45, "uyari_esigi": 10})
    assert k["eid"] not in mock_main_window.ayarlar.get("envanter_bastirildi", {})
    backend.envanter_uyarilari_al()
    assert _son_uyari_ids(payloadlar) == []

    es.guncelle(k["eid"], {"miktar": 5})
    backend.envanter_uyarilari_al()
    assert k["eid"] in _son_uyari_ids(payloadlar)


def test_envanter_uyarilari_al_bos_eid_kapatma(app_module, mock_main_window):
    backend, _ = _backend(app_module, mock_main_window)

    backend.envanter_uyarisini_kapat("   ")

    assert "envanter_bastirildi" not in mock_main_window.ayarlar


def test_dashboard_envanter_anahtarlari(app_module, mock_main_window):
    es.ekle(
        {"ad": "Enzim", "miktar": 1, "birim": "adet", "uyari_esigi": 10},
        "proj_123",
    )
    backend, payloadlar = _backend(app_module, mock_main_window)

    backend.request_data()
    d = payloadlar[-1]

    assert set(d["envanter_durum"]) == {
        "senkron",
        "son_esitleme",
        "offline",
        "arka_plan",
    }
    assert d["envanter_durum"] == {
        "senkron": False,
        "son_esitleme": None,
        "offline": False,
        "arka_plan": False,
    }
    assert d["envanter_guncel"] is False
    assert isinstance(d["envanter_uyarilari"], list)
    assert [u["ad"] for u in d["envanter_uyarilari"]] == ["Enzim"]
    assert d["envanter_detay"] is None
    assert any(e["ad"] == "Enzim" for e in d["active_project"]["envanter"])

    backend._env_durum["son_esitleme"] = "2026-09-23T00:00:00"
    backend.request_data()
    assert payloadlar[-1]["envanter_guncel"] is True

    backend._env_durum["offline"] = True
    backend.request_data()
    assert payloadlar[-1]["envanter_guncel"] is False


def test_ensure_migrated_bayrakla_envanter_yeniden_tasir(app_module, mock_main_window):
    from core import backend_web

    p = mock_main_window.projeler["proj_123"]
    p["envanter_migrated"] = True
    p["envanter"] = [{"ad": "Sonradan", "miktar": 2, "birim": "adet"}]

    n = backend_web.ensure_migrated(mock_main_window.projeler)

    assert n == 1
    assert "envanter" not in p
    assert p["envanter_migrated"] is True
    assert any(k["ad"] == "Sonradan" for k in es.tumunu_oku().values())


def test_save_prosedur_html_bagli_deney_id_kaliciligi(app_module, mock_main_window):
    backend, _ = _backend(app_module, mock_main_window)
    p = mock_main_window.projeler["proj_123"]

    backend.save_prosedur_html(
        json.dumps({"ad": "P1", "icerik": "adim icerik", "bagli_deney_id": "d1"})
    )
    assert len(p["prosedur_listesi"]) == 1
    assert p["prosedur_listesi"][0]["bagli_deney_id"] == "d1"
    mock_main_window._proje_guncelle_sync.assert_called_with(p)

    backend.save_prosedur_html(
        json.dumps({"ad": "P2", "icerik": "x", "bagli_deney_id": None})
    )
    assert len(p["prosedur_listesi"]) == 2
    assert "bagli_deney_id" not in p["prosedur_listesi"][1]

    backend.save_prosedur_html(
        json.dumps(
            {
                "ad": "P1degisti",
                "original_ad": "P1",
                "icerik": "y",
                "bagli_deney_id": "d2",
            }
        )
    )
    assert len(p["prosedur_listesi"]) == 2
    guncel = p["prosedur_listesi"][0]
    assert guncel["ad"] == "P1degisti"
    assert guncel["bagli_deney_id"] == "d2"
    assert "original_ad" not in guncel

    backend.save_prosedur_html(
        json.dumps(
            {
                "ad": "P1degisti",
                "original_ad": "P1degisti",
                "icerik": "z",
                "bagli_deney_id": None,
            }
        )
    )
    assert len(p["prosedur_listesi"]) == 2
    assert "bagli_deney_id" not in p["prosedur_listesi"][0]
    assert p["prosedur_listesi"][0]["icerik"] == "z"


def test_save_prosedur_html_ad_zorunlu_ve_bulunamayan_original_ad(
    app_module, mock_main_window
):
    backend, _ = _backend(app_module, mock_main_window)
    p = mock_main_window.projeler["proj_123"]

    backend.save_prosedur_html(json.dumps({"icerik": "adsiz", "bagli_deney_id": "d1"}))
    assert p["prosedur_listesi"] == []

    backend.save_prosedur_html(
        json.dumps(
            {"ad": "P3", "original_ad": "Yok Boyle", "icerik": "i", "bagli_deney_id": None}
        )
    )
    assert len(p["prosedur_listesi"]) == 1
    assert p["prosedur_listesi"][0]["ad"] == "P3"
    assert "original_ad" not in p["prosedur_listesi"][0]


def test_save_lab_defteri_html_result_str_ve_stok_dustu_gecisi(
    app_module, mock_main_window
):
    backend, _ = _backend(app_module, mock_main_window)
    p = mock_main_window.projeler["proj_123"]
    ham = {
        "icerik": "Prosedür çalıştırıldı",
        "ekler": [
            {
                "type": "prosedur",
                "ad": "P1",
                "stok_dus": True,
                "stok_dustu": True,
                "stok_dus_kayit": {"tarih": "2026-09-23", "ozet": "Stok düştü ✓"},
            }
        ],
        "kimler": "Test User",
    }

    yanit = backend.save_lab_defteri_html(json.dumps(ham))

    assert isinstance(yanit, str)
    cevap = json.loads(yanit)
    assert cevap["ok"] is True
    assert cevap["id"]
    assert cevap["tarih"]
    assert len(p["lab_defteri"]) == 1
    kayit = p["lab_defteri"][0]
    assert kayit["ekler"][0]["stok_dustu"] is True
    assert kayit["ekler"][0]["stok_dus_kayit"]["ozet"].startswith("Stok düştü")

    ham2 = dict(ham)
    ham2["id"] = cevap["id"]
    ham2["original_tarih"] = kayit["tarih"]
    ham2["icerik"] = "Güncellendi"
    ham2["ekler"] = [{"type": "prosedur", "stok_dus": True, "stok_dustu": True}]
    yanit2 = backend.save_lab_defteri_html(json.dumps(ham2))

    assert isinstance(yanit2, str)
    assert json.loads(yanit2)["ok"] is True
    assert len(p["lab_defteri"]) == 1
    guncel = p["lab_defteri"][0]
    assert guncel["icerik"] == "Güncellendi"
    assert guncel["ekler"][0]["stok_dustu"] is True
    assert "original_tarih" not in guncel


def test_save_lab_defteri_html_hata_yollari(app_module, mock_main_window):
    backend, _ = _backend(app_module, mock_main_window)

    yanit = backend.save_lab_defteri_html("bozuk json {")
    assert isinstance(yanit, str)
    assert json.loads(yanit)["ok"] is False

    mock_main_window._active_pid = None
    yanit = backend.save_lab_defteri_html("{}")
    assert json.loads(yanit) == {"ok": False, "hata": "aktif proje yok"}

    mock_main_window._active_pid = "olmayan_proje"
    yanit = backend.save_lab_defteri_html("{}")
    assert json.loads(yanit) == {"ok": False, "hata": "proje bulunamadı"}
