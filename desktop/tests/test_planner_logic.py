# -*- coding: utf-8 -*-
"""planner_logic — görev atama / durum / erteleme onay akışı.

Kurallar:
  - normalize_name: Türkçe karakter + büyük/küçük harf duyarsız ad eşleşmesi.
  - Durum değişikliği ve erteleme talebi: yalnız göreve atanan kişi.
  - Erteleme kararı: deney sorumlusu, görevi oluşturan (created_by) veya
    postpone_request.approver — üçü de onaylayabilir/reddedebilir.
  - Onay: plan_date/due_date yeni tarihe; red: eski tarihler korunur.
  - Talep açıkken plan_date asla değişmez.
"""
import pytest

from planner_logic import (
    erteleme_talebi_olustur,
    erteleme_talebini_karara_bagla,
    gorev_durumu_degistir,
    kullanici_goreve_atanmis_mi,
    normalize_name,
)

ESKI_TARIH = "2026-11-01"
YENI_TARIH = "2026-11-15"
SORUMLU = {"sorumlu": "Dr. Mehmet Kaya"}


def _todo(atananlar=None, created_by="Ayşe Demir", plan_date=ESKI_TARIH, **ek):
    todo = {
        "id": "t1",
        "task": "PCR çalıştır",
        "assigned_to": ["Bertan Yurteri"] if atananlar is None else atananlar,
        "created_by": created_by,
        "plan_date": plan_date,
        "due_date": plan_date,
        "task_status": "PLANNED",
        "completed": False,
    }
    todo.update(ek)
    return todo


def _talep_li_todo(**kwargs):
    todo = _todo(**kwargs)
    erteleme_talebi_olustur(todo, SORUMLU, "bertan yurteri", YENI_TARIH, "Kongre kaydı")
    return todo


# ═══════════════════════════════════════════════════════════════════════════
# normalize_name
# ═══════════════════════════════════════════════════════════════════════════
def test_normalize_name_turkce_unvanli_adlar():
    assert normalize_name("  Dr. ŞULE Öztürk ") == "dr. sule ozturk"
    assert normalize_name("Doç. Dr. Gülnur Baş") == "doc. dr. gulnur bas"
    assert normalize_name("İlker Çınar") == "ilker cinar"


def test_normalize_name_bos():
    assert normalize_name("") == ""
    assert normalize_name(None) == ""


# ═══════════════════════════════════════════════════════════════════════════
# kullanici_goreve_atanmis_mi
# ═══════════════════════════════════════════════════════════════════════════
def test_atanmis_kisi_buyuk_kucuk_harf_duyarsiz():
    todo = _todo(atananlar=["Bertan Yurteri"])

    assert kullanici_goreve_atanmis_mi(todo, "bertan yurteri") is True
    assert kullanici_goreve_atanmis_mi(todo, "BERTAN YURTERI") is True


def test_atanmis_kisi_turkce_karakter_eslesmesi():
    todo = _todo(atananlar=["Büşra Çelik"])

    assert kullanici_goreve_atanmis_mi(todo, "busra celik") is True
    assert kullanici_goreve_atanmis_mi(todo, "Büşra Çelik") is True
    assert kullanici_goreve_atanmis_mi(todo, "BÜŞRA çelik") is True


def test_atanmamis_kisi_eslesmez():
    todo = _todo(atananlar=["Ali Veli"])

    assert kullanici_goreve_atanmis_mi(todo, "Veli Yılmaz") is False


def test_bos_kullanici_atanmamis_sayilir():
    assert kullanici_goreve_atanmis_mi(_todo(), "") is False
    assert kullanici_goreve_atanmis_mi(_todo(atananlar=[]), "bertan") is False


# ═══════════════════════════════════════════════════════════════════════════
# gorev_durumu_degistir
# ═══════════════════════════════════════════════════════════════════════════
def test_durum_done_atanmis_kisi_degistirir():
    todo = _todo()

    sonuc = gorev_durumu_degistir(todo, "DONE", "bertan yurteri")

    assert sonuc is True
    assert todo["task_status"] == "DONE"
    assert todo["completed"] is True
    assert todo["cancelled_by"] is None


def test_durum_cancelled_cancelled_by_yazilir():
    todo = _todo()

    gorev_durumu_degistir(todo, "CANCELLED", "Bertan Yurteri")

    assert todo["task_status"] == "CANCELLED"
    assert todo["completed"] is False
    assert todo["cancelled_by"] == "Bertan Yurteri"


def test_durum_planned_geri_alinabilir():
    todo = _todo()
    gorev_durumu_degistir(todo, "DONE", "bertan yurteri")

    gorev_durumu_degistir(todo, "PLANNED", "bertan yurteri")

    assert todo["task_status"] == "PLANNED"
    assert todo["completed"] is False
    assert todo["cancelled_by"] is None


def test_durum_degistir_atanmamis_permission_error():
    todo = _todo(atananlar=["Ali Veli"])

    with pytest.raises(PermissionError):
        gorev_durumu_degistir(todo, "DONE", "bertan yurteri")
    assert todo["task_status"] == "PLANNED"  # hata sonrası durum bozulmadı


# ═══════════════════════════════════════════════════════════════════════════
# erteleme_talebi_olustur
# ═══════════════════════════════════════════════════════════════════════════
def test_erteleme_talebi_postpone_pending_ve_tarih_degismez():
    todo = _todo()

    erteleme_talebi_olustur(todo, SORUMLU, "bertan yurteri", YENI_TARIH, "  Hastalık  ")

    # Talep açıkken tarihler ASLA değişmez
    assert todo["plan_date"] == ESKI_TARIH
    assert todo["due_date"] == ESKI_TARIH
    assert todo["task_status"] == "POSTPONE_PENDING"

    req = todo["postpone_request"]
    assert req["id"]
    assert req["requested_by"] == "bertan yurteri"
    assert req["requested_at"]
    assert req["previous_date"] == ESKI_TARIH
    assert req["requested_date"] == YENI_TARIH
    assert req["reason"] == "Hastalık"  # boşluklar kırpıldı
    assert req["approver"] == "Dr. Mehmet Kaya"  # onaylayıcı = sorumlu
    assert req["status"] == "PENDING"
    assert req["decided_by"] is None
    assert req["decided_at"] is None


def test_erteleme_talebi_sorumlu_yoksa_created_by_onaylayici():
    todo = _todo(created_by="Ayşe Demir")

    erteleme_talebi_olustur(todo, None, "bertan yurteri", YENI_TARIH, "Arıza")

    assert todo["postpone_request"]["approver"] == "Ayşe Demir"


def test_erteleme_talebi_atanmamis_permission_error():
    todo = _todo(atananlar=["Ali Veli"])

    with pytest.raises(PermissionError):
        erteleme_talebi_olustur(todo, SORUMLU, "bertan yurteri", YENI_TARIH, "Neden")
    assert "postpone_request" not in todo


# ═══════════════════════════════════════════════════════════════════════════
# erteleme_talebini_karara_bagla
# ═══════════════════════════════════════════════════════════════════════════
def test_karar_yetkisiz_permission_error():
    todo = _talep_li_todo()

    with pytest.raises(PermissionError):
        erteleme_talebini_karara_bagla(todo, SORUMLU, "Ali Veli", True)
    assert todo["postpone_request"]["status"] == "PENDING"
    assert todo["plan_date"] == ESKI_TARIH


def test_karar_onayli_sorumlu_tarihi_gunceller():
    todo = _talep_li_todo()

    sonuc = erteleme_talebini_karara_bagla(todo, SORUMLU, "Dr. Mehmet Kaya", True)

    assert sonuc is True
    req = todo["postpone_request"]
    assert req["status"] == "APPROVED"
    assert req["decided_by"] == "Dr. Mehmet Kaya"
    assert req["decided_at"]
    assert todo["plan_date"] == YENI_TARIH
    assert todo["due_date"] == YENI_TARIH
    assert todo["task_status"] == "PLANNED"


def test_karar_red_eski_tarihler_korunur():
    todo = _talep_li_todo()

    sonuc = erteleme_talebini_karara_bagla(todo, SORUMLU, "Dr. Mehmet Kaya", False)

    assert sonuc is True
    req = todo["postpone_request"]
    assert req["status"] == "REJECTED"
    assert req["decided_by"] == "Dr. Mehmet Kaya"
    assert todo["plan_date"] == ESKI_TARIH
    assert todo["due_date"] == ESKI_TARIH
    assert todo["task_status"] == "PLANNED"


@pytest.mark.parametrize("rol,kullanici", [
    ("sorumlu", "Dr. Mehmet Kaya"),
    ("created_by", "Ayşe Demir"),
    ("approver", "Ali Veli"),
])
def test_uc_onaylayici_da_karar_verebilir(rol, kullanici):
    """Deney sorumlusu, görevi oluşturan ve talep üzerindeki onaylayıcı
    — üçü de kararı uygulayabilir."""
    todo = _todo(created_by="Ayşe Demir")
    experiment = dict(SORUMLU)
    erteleme_talebi_olustur(todo, experiment, "bertan yurteri", YENI_TARIH, "Saha çalışması")

    if rol == "created_by":
        experiment = None  # sorumlu erişilemez → created_by yetkilidir
    elif rol == "approver":
        experiment = None
        todo["created_by"] = ""
        todo["postpone_request"]["approver"] = "Ali Veli"

    sonuc = erteleme_talebini_karara_bagla(todo, experiment, kullanici, True)

    assert sonuc is True
    assert todo["postpone_request"]["status"] == "APPROVED"
    assert todo["postpone_request"]["decided_by"] == kullanici
    assert todo["plan_date"] == YENI_TARIH
    assert todo["due_date"] == YENI_TARIH
