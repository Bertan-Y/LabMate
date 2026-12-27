import json
from datetime import datetime

from core.lab_defteri_tarih import (
    KANONIK_TARIH_BICIMI,
    lab_defteri_sirala_ve_duzelt,
    normalize_lab_tarih,
    parse_lab_tarih,
)


def _backend(app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    payloadlar = []
    backend.update_data.connect(lambda d: payloadlar.append(json.loads(d)))
    return backend, payloadlar


def test_parse_ve_normalize_karisik_formatlar():
    ornekler = [
        ("22.11.2026 14:30", datetime(2026, 11, 22, 14, 30, 0), "22.11.2026 14:30:00"),
        ("22/11/2026 14:30", datetime(2026, 11, 22, 14, 30, 0), "22.11.2026 14:30:00"),
        ("2026-11-22 14:30:05", datetime(2026, 11, 22, 14, 30, 5), "22.11.2026 14:30:05"),
        ("2026-11-22T14:30:05.123Z", datetime(2026, 11, 22, 14, 30, 5), "22.11.2026 14:30:05"),
        ("2026-11-22", datetime(2026, 11, 22, 0, 0, 0), "22.11.2026 00:00:00"),
        ("22.11.2026", datetime(2026, 11, 22, 0, 0, 0), "22.11.2026 00:00:00"),
        ("22/11/2026 09:05:07", datetime(2026, 11, 22, 9, 5, 7), "22.11.2026 09:05:07"),
    ]
    for ham, beklenen_dt, beklenen_str in ornekler:
        dt = parse_lab_tarih(ham)
        assert dt == beklenen_dt, f"parse_lab_tarih başarısız: {ham}"
        norm = normalize_lab_tarih(ham)
        assert norm == beklenen_str, f"normalize_lab_tarih başarısız: {ham}"
        assert datetime.strptime(norm, KANONIK_TARIH_BICIMI) == beklenen_dt


def test_parse_ve_normalize_gecersiz_girdiler():
    assert parse_lab_tarih("") is None
    assert parse_lab_tarih("   ") is None
    assert parse_lab_tarih(None) is None
    assert parse_lab_tarih("gecersiz-tarih") is None

    assert normalize_lab_tarih(None) == ""
    assert normalize_lab_tarih("  gecersiz  ") == "gecersiz"


def test_lab_defteri_sirala_ve_duzelt_karisik_ve_sirasiz():
    notlar = [
        {"id": "n3", "tarih": "2026-11-22T14:30:05.123Z", "timestamp": "2026-11-22T14:30:05.123Z", "icerik": "ucuncu"},
        {"id": "n1", "tarih": "20.11.2026 08:15", "timestamp": "20.11.2026 08:15", "icerik": "birinci"},
        {"id": "n2", "tarih": "21/11/2026 12:00", "icerik": "ikinci"},
        {"id": "n0", "timestamp": "2026-11-19", "icerik": "sifirinci"},
    ]

    degisti = lab_defteri_sirala_ve_duzelt(notlar)

    assert degisti is True
    assert [n["id"] for n in notlar] == ["n0", "n1", "n2", "n3"]
    assert notlar[0]["tarih"] == "19.11.2026 00:00:00"
    assert notlar[0]["timestamp"] == "19.11.2026 00:00:00"
    assert notlar[1]["tarih"] == "20.11.2026 08:15:00"
    assert notlar[1]["timestamp"] == "20.11.2026 08:15:00"
    assert notlar[2]["tarih"] == "21.11.2026 12:00:00"
    assert "timestamp" not in notlar[2]
    assert notlar[3]["tarih"] == "22.11.2026 14:30:05"
    assert notlar[3]["timestamp"] == "22.11.2026 14:30:05"


def test_lab_defteri_sirala_ve_duzelt_temiz_listede_false_doner():
    temiz_notlar = [
        {"id": "n1", "tarih": "20.11.2026 08:15:00", "timestamp": "20.11.2026 08:15:00"},
        {"id": "n2", "tarih": "21.11.2026 12:00:00", "timestamp": "21.11.2026 12:00:00"},
    ]

    assert lab_defteri_sirala_ve_duzelt(temiz_notlar) is False
    assert lab_defteri_sirala_ve_duzelt([]) is False


def test_send_dashboard_data_eski_notlari_duzeltir_ve_kaydeder(app_module, mock_main_window):
    proje = mock_main_window.projeler["proj_123"]
    proje["lab_defteri"] = [
        {"id": "gec", "tarih": "22/11/2026 14:30", "timestamp": "22/11/2026 14:30", "icerik": "Yeni not"},
        {"id": "erken", "tarih": "20.11.2026 09:00", "timestamp": "20.11.2026 09:00", "icerik": "Eski not"},
    ]
    backend, payloadlar = _backend(app_module, mock_main_window)

    backend._send_dashboard_data("proj_123")

    assert [n["id"] for n in proje["lab_defteri"]] == ["erken", "gec"]
    assert proje["lab_defteri"][0]["tarih"] == "20.11.2026 09:00:00"
    assert proje["lab_defteri"][0]["timestamp"] == "20.11.2026 09:00:00"
    assert proje["lab_defteri"][1]["tarih"] == "22.11.2026 14:30:00"
    assert proje["lab_defteri"][1]["timestamp"] == "22.11.2026 14:30:00"
    mock_main_window._proje_guncelle_sync.assert_called_once_with(proje)
    assert payloadlar, "dashboard payload gönderilmeli"


def test_save_lab_defteri_html_tarihi_normalize_eder_ve_siralar(app_module, mock_main_window):
    proje = mock_main_window.projeler["proj_123"]
    proje["lab_defteri"] = [
        {"id": "mevcut-sonra", "tarih": "25.11.2026 10:00", "icerik": "Sonraki not"},
    ]
    backend, payloadlar = _backend(app_module, mock_main_window)

    yanit = json.loads(
        backend.save_lab_defteri_html(
            json.dumps(
                {
                    "id": "yeni-once",
                    "tarih": "22/11/2026 14:30",
                    "icerik": "Orta not",
                }
            )
        )
    )

    assert yanit["ok"] is True
    assert yanit["tarih"] == "22.11.2026 14:30:00"
    assert [n["id"] for n in proje["lab_defteri"]] == ["yeni-once", "mevcut-sonra"]
    assert [n["tarih"] for n in proje["lab_defteri"]] == [
        "22.11.2026 14:30:00",
        "25.11.2026 10:00:00",
    ]
    assert mock_main_window._proje_guncelle_sync.called
    assert payloadlar
