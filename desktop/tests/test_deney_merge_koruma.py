# -*- coding: utf-8 -*-
"""WebBackend.save_deney_html — veri koruma + whitelist merge.

Kurallar:
  - Güncelleme: formdan gelmeyen alanlar (defter, prosedur_listesi, tarih,
    sapmalar, duzenekler, bagli_ornekler, procedure_ids, ornek_kodlari vb.)
    existing nesneden AYNEN korunur.
  - Whitelist alanları (ad, planlananBitis, arastirmacilar, durum, sorumlu,
    tarih) formda gelirse güncellenir.
  - COMPLETED → FINISHED normalizasyonu (PAUSED/CANCELLED aynen yazılır).
  - Yeni deney: sapmalar default [] (+ duzenekler/bagli_ornekler default).
  - experiments fallback: deneyler yoksa experiments anahtarı üzerinde merge.
"""
import json

import pytest


@pytest.fixture
def backend(app_module, mock_main_window):
    return app_module.WebBackend(mock_main_window)


def _mevcut_deney(**ek):
    deney = {
        "id": "den_1",
        "ad": "PCR Deneyi",
        "sorumlu": "Test User",
        "durum": "RUNNING",
        "tarih": "15.10.2026",
        "defter": "Not defteri kaydı",
        "prosedur_listesi": ["proc_1", "proc_2"],
        "sapmalar": [{"kategori": "Malzeme", "aciklama": "Eski sapma"}],
        "duzenekler": {"siseler": ["s1"], "tupler": [], "plateler": []},
        "bagli_ornekler": ["orn_1"],
        "ornek_kodlari": ["KOD-1"],
        "procedure_ids": ["proc_1"],
    }
    deney.update(ek)
    return deney


def _kaydet(backend, data: dict):
    backend.save_deney_html(json.dumps(data, ensure_ascii=False))


# ═══════════════════════════════════════════════════════════════════════════
# Veri koruma (merge)
# ═══════════════════════════════════════════════════════════════════════════
def test_guncelleme_formda_olmayan_alanlar_korunur(backend, mock_main_window):
    p = mock_main_window.projeler["proj_123"]
    mevcut = _mevcut_deney()
    p["deneyler"] = [dict(mevcut)]

    # Form yalnız whitelist alanlarını gönderir; tarih/sapmalar GÖNDERİLMEZ
    _kaydet(backend, {
        "id": "den_1",
        "ad": "PCR Deneyi v2",
        "sorumlu": "Yeni Sorumlu",
        "durum": "FINISHED",
    })

    kayit = p["deneyler"][0]
    # Whitelist alanları güncellendi
    assert kayit["ad"] == "PCR Deneyi v2"
    assert kayit["sorumlu"] == "Yeni Sorumlu"
    assert kayit["durum"] == "FINISHED"
    # Formda olmayan alanlar korundu
    assert kayit["tarih"] == "15.10.2026"
    assert kayit["defter"] == "Not defteri kaydı"
    assert kayit["prosedur_listesi"] == ["proc_1", "proc_2"]
    assert kayit["sapmalar"] == mevcut["sapmalar"]
    assert kayit["duzenekler"] == mevcut["duzenekler"]
    assert kayit["bagli_ornekler"] == ["orn_1"]
    assert kayit["ornek_kodlari"] == ["KOD-1"]
    assert kayit["procedure_ids"] == ["proc_1"]
    assert len(p["deneyler"]) == 1  # yeni kayıt açılmadı
    mock_main_window._proje_guncelle_sync.assert_called_once_with(p)


def test_whitelist_tarih_formdan_guncellenir(backend, mock_main_window):
    """tarih whitelist'tedir: formda gelirse güncellenir, gelmezse korunur."""
    p = mock_main_window.projeler["proj_123"]
    p["deneyler"] = [_mevcut_deney()]

    _kaydet(backend, {"id": "den_1", "ad": "PCR", "tarih": "20.10.2026"})

    assert p["deneyler"][0]["tarih"] == "20.10.2026"


def test_sapma_formdan_guncellenir_ve_audit_yazilir(backend, mock_main_window):
    """Form sapma listesi gönderirse existing ezilir + SAPMA_KAYDEDILDI logu."""
    p = mock_main_window.projeler["proj_123"]
    p["deneyler"] = [_mevcut_deney()]
    yeni_sapmalar = [
        {"kategori": "Sıcaklık", "aciklama": "Fırın 2°C düştü"},
        {"kategori": "Zaman", "aciklama": "10 dk gecikme"},
    ]

    _kaydet(backend, {
        "id": "den_1",
        "ad": "PCR",
        "arastirmacilar": ["Bertan"],
        "sapmalar": yeni_sapmalar,
    })

    assert p["deneyler"][0]["sapmalar"] == yeni_sapmalar
    mock_main_window.audit_logger.log_action.assert_called_once_with(
        "SAPMA_KAYDEDILDI", "Bertan", "Deney: PCR — 2 sapma kaydı"
    )


# ═══════════════════════════════════════════════════════════════════════════
# Durum normalizasyonu
# ═══════════════════════════════════════════════════════════════════════════
def test_completed_finished_normalizasyonu(backend, mock_main_window):
    p = mock_main_window.projeler["proj_123"]

    # Yeni kayıtta COMPLETED → FINISHED
    _kaydet(backend, {"ad": "Yeni Deney", "durum": "COMPLETED",
                      "arastirmacilar": ["Test User"]})
    assert p["deneyler"][0]["durum"] == "FINISHED"

    # Güncellemede de COMPLETED → FINISHED
    yeni_id = p["deneyler"][0]["id"]
    _kaydet(backend, {"id": yeni_id, "ad": "Yeni Deney", "durum": "COMPLETED"})
    assert p["deneyler"][0]["durum"] == "FINISHED"

    # PAUSED / CANCELLED aynen yazılır
    _kaydet(backend, {"id": yeni_id, "ad": "Yeni Deney", "durum": "PAUSED"})
    assert p["deneyler"][0]["durum"] == "PAUSED"
    _kaydet(backend, {"id": yeni_id, "ad": "Yeni Deney", "durum": "CANCELLED"})
    assert p["deneyler"][0]["durum"] == "CANCELLED"


# ═══════════════════════════════════════════════════════════════════════════
# Yeni deney kaydı
# ═══════════════════════════════════════════════════════════════════════════
def test_yeni_deney_sapmalar_default_bos(backend, mock_main_window):
    p = mock_main_window.projeler["proj_123"]

    _kaydet(backend, {"ad": "İlk Deney", "arastirmacilar": ["Test User"]})

    assert len(p["deneyler"]) == 1
    kayit = p["deneyler"][0]
    assert kayit["id"]  # uuid otomatik atandı
    assert kayit["sapmalar"] == []
    assert kayit["duzenekler"] == {"siseler": [], "tupler": [], "plateler": [], "petriler": [], "erlenler": []}
    assert kayit["bagli_ornekler"] == []
    mock_main_window._proje_guncelle_sync.assert_called_once_with(p)


# ═══════════════════════════════════════════════════════════════════════════
# experiments fallback
# ═══════════════════════════════════════════════════════════════════════════
def test_experiments_anahtarinda_merge(backend, mock_main_window):
    """deneyler boşsa merge experiments anahtarı üzerinde yapılır (kopya açılmaz)."""
    p = mock_main_window.projeler["proj_123"]
    p["deneyler"] = []
    p["experiments"] = [_mevcut_deney()]

    _kaydet(backend, {"id": "den_1", "ad": "Güncel Ad", "durum": "FINISHED"})

    assert len(p["experiments"]) == 1
    kayit = p["experiments"][0]
    assert kayit["ad"] == "Güncel Ad"
    assert kayit["durum"] == "FINISHED"
    assert kayit["defter"] == "Not defteri kaydı"  # korundu
    assert p["deneyler"] == []  # yanlış anahtara kopyalanmadı
