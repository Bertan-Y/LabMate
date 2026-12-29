import json

from core import envanter_store as es
from core import freezer_lineage as fl
from core.briefing_providers import (
    GorevBriefingProvider,
    PetriBriefingProvider,
    tam_brifing_topla,
)


def test_petri_briefing_provider_tamamlanan_ve_yaklasan():
    now_ms = 1_700_000_000_000
    projeler = {
        "p1": {
            "ad": "Mikrobiyoloji",
            "deneyler": [
                {
                    "id": "d1",
                    "duzenekler": {
                        "petriler": [
                            {
                                "id": "pt_biten",
                                "code": "P1",
                                "status": "INCUBATING",
                                "incubation_start_millis": now_ms - 25 * 3_600_000,
                                "target_duration_hours": 24,
                            },
                            {
                                "id": "pt_yakin",
                                "code": "P2",
                                "status": "INCUBATING",
                                "incubation_start_millis": now_ms - 23 * 3_600_000,
                                "target_duration_hours": 24,
                            },
                            {
                                "id": "pt_uzak",
                                "code": "P3",
                                "status": "INCUBATING",
                                "incubation_start_millis": now_ms - 5 * 3_600_000,
                                "target_duration_hours": 24,
                            },
                            {
                                "id": "pt_tamam",
                                "code": "P4",
                                "status": "COMPLETED",
                                "incubation_start_millis": now_ms - 30 * 3_600_000,
                                "target_duration_hours": 24,
                            },
                        ]
                    },
                }
            ],
        },
        "p_arsiv": {
            "ad": "Arşiv",
            "arsivlendi": True,
            "deneyler": [
                {
                    "id": "d2",
                    "duzenekler": {
                        "petriler": [
                            {
                                "id": "pt_arsiv",
                                "code": "P9",
                                "status": "INCUBATING",
                                "incubation_start_millis": now_ms - 30 * 3_600_000,
                                "target_duration_hours": 24,
                            }
                        ]
                    },
                }
            ],
        },
    }

    ogeler = PetriBriefingProvider(projeler).items(now_ms=now_ms)
    idler = {o.id for o in ogeler}
    assert idler == {"petri:p1:pt_biten", "petri:p1:pt_yakin"}
    biten = next(o for o in ogeler if o.id == "petri:p1:pt_biten")
    assert biten.neden == "inkubasyon_tamamlandi"
    assert biten.ciddiyet == 1.0
    yakin = next(o for o in ogeler if o.id == "petri:p1:pt_yakin")
    assert yakin.neden == "inkubasyon_yaklasiyor"
    assert yakin.ciddiyet == 0.8


def test_gorev_briefing_provider_filtreleme():
    projeler = {
        "p1": {
            "ad": "Proje A",
            "todo_list": [
                {"id": "t1", "task": "Tamamlandı", "completed": True, "due_date": "2026-12-30"},
                {"id": "t2", "task": "Son tarihli", "completed": False, "due_date": "2026-12-30"},
                {"id": "t3", "task": "Yüksek öncelik", "completed": False, "priority": "high"},
                {"id": "t4", "task": "Normal", "completed": False},
            ],
        }
    }

    ogeler = GorevBriefingProvider(projeler).items()
    idler = {o.id for o in ogeler}
    assert idler == {"gorev:p1:t2", "gorev:p1:t3"}
    t3 = next(o for o in ogeler if o.id == "gorev:p1:t3")
    assert t3.ciddiyet == 0.9


def test_tam_brifing_topla_birlestirme():
    now_ms = 1_700_000_000_000
    projeler = {
        "p1": {
            "ad": "Proje A",
            "todo_list": [
                {"id": "t1", "task": "Acil İş", "completed": False, "priority": "high"},
            ],
            "deneyler": [
                {
                    "id": "d1",
                    "duzenekler": {
                        "petriler": [
                            {
                                "id": "pt1",
                                "code": "P1",
                                "status": "INCUBATING",
                                "incubation_start_millis": now_ms - 25 * 3_600_000,
                                "target_duration_hours": 24,
                            }
                        ]
                    },
                }
            ],
        }
    }
    env_kayitlar = {
        "e1": {
            "eid": "e1",
            "ad": "Etanol",
            "miktar": 1.0,
            "uyari_esigi": 5.0,
            "birim": "L",
            "kapsam": "lab",
        }
    }
    sonuc = tam_brifing_topla(projeler, envanter_kayitlar=env_kayitlar, now_ms=now_ms)
    kaynaklar = {s["kaynak"] for s in sonuc}
    assert kaynaklar == {"envanter", "petri", "gorev"}


def test_backend_yeni_slotlar(tmp_path, monkeypatch, isolate_envanter, app_module, mock_main_window):
    monkeypatch.setattr(fl, "FREEZER_ROOT", str(tmp_path / "freezer"))
    backend = app_module.WebBackend(mock_main_window)

    gs1_sonuc = json.loads(backend.gs1_barkod_ayristir("(01)04012345678901(10)LOT42"))
    assert gs1_sonuc["gtin"] == "04012345678901"
    assert gs1_sonuc["lot"] == "LOT42"

    backend.save_envanter_html(
        json.dumps(
            {
                "ad": "Aseton",
                "miktar": 1,
                "uyari_esigi": 5,
                "birim": "L",
                "kapsam": "lab",
            }
        )
    )
    siparis = json.loads(backend.envanter_siparis_listesi())
    assert len(siparis) == 1
    assert siparis[0]["ad"] == "Aseton"
    eid = siparis[0]["eid"]

    brifing = json.loads(backend.gunluk_brifing_getir())
    assert any(b["id"] == f"envanter:{eid}" for b in brifing)

    kutu = {
        "id": "kutu_1",
        "ad": "Kutu 1",
        "tip": "kutu",
        "satir_sayisi": 2,
        "sutun_sayisi": 2,
        "etiket_stili": "alfanum",
        "ebeveyn_id": None,
    }
    fl.KonteynerStore(kapsam="lab").kaydet([kutu], {})

    agac = json.loads(backend.dondurucu_agaci_getir())
    assert len(agac) == 1
    assert agac[0]["id"] == "kutu_1"

    pid = mock_main_window._active_pid
    mock_main_window.projeler[pid]["ornekler"] = [
        {"id": "o1", "ad": "Örnek 1", "konteyner_id": "kutu_1", "satir": 1, "sutun": 1},
        {"id": "o2", "ad": "Örnek 2", "konteyner_id": "kutu_1", "satir": 1, "sutun": 1},
    ]
    izgara = json.loads(backend.dondurucu_izgara_getir("kutu_1"))
    assert izgara["dolu_sayisi"] == 1
    assert len(izgara["konum_cakismalari"]) == 1
