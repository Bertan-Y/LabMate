# -*- coding: utf-8 -*-
# planner_logic.py — LabMate Haftalık Deney Planlayıcı İş Mantığı
# Görev atama/erteleme onay akışı için saf (stateless-yan etkili) fonksiyonlar:
# - normalize_name()
# - kullanici_goreve_atanmis_mi()
# - kullanici_erteleme_onaylayabilir_mi()
# - gorev_durumu_degistir()
# - erteleme_talebi_olustur()
# - erteleme_talebini_karara_bagla()
#
# Yetki kuralları:
# - Durum değişikliği ve erteleme talebi: yalnızca göreve atanan araştırmacı.
# - Erteleme kararı: deney sorumlusu, görevi oluşturan veya talep üzerindeki
#   onaylayıcı.
#
# Gelistirici: Bertan Yurteri

import uuid
from datetime import datetime


def normalize_name(name: str) -> str:
    """Kişi adını karşılaştırma için normalize eder (Türkçe karakter → ASCII)."""
    if not name:
        return ""
    tr_map = str.maketrans("İIıŞşĞğÜüÖöÇç", "iiissgguuoocc")
    return name.strip().translate(tr_map).lower()


def kullanici_goreve_atanmis_mi(todo: dict, kullanici_adi: str) -> bool:
    """Kullanıcının todo üzerindeki assigned_to listesinde olup olmadığını söyler."""
    hedef = normalize_name(kullanici_adi)
    if not hedef:
        return False
    atananlar = todo.get("assigned_to") or []
    return any(normalize_name(kisi) == hedef for kisi in atananlar)


def kullanici_erteleme_onaylayabilir_mi(todo: dict, experiment: dict | None, kullanici_adi: str) -> bool:
    """Kullanıcının erteleme talebini onaylayabilme yetkisine sahip olup olmadığını söyler."""
    hedef = normalize_name(kullanici_adi)
    if not hedef:
        return False
    sorumlu = normalize_name((experiment or {}).get("sorumlu", ""))
    olusturan = normalize_name(todo.get("created_by", ""))
    req = todo.get("postpone_request") or {}
    onaylayici = normalize_name(req.get("approver", ""))
    return hedef in (sorumlu, olusturan, onaylayici) and hedef != ""


def gorev_durumu_degistir(todo: dict, yeni_durum: str, kullanici_adi: str) -> bool:
    """
    yeni_durum: 'PLANNED' | 'DONE' | 'CANCELLED'
    Yalnızca göreve atanan kişiler durumu değiştirebilir.
    """
    if not isinstance(todo, dict):
        raise ValueError("Geçersiz görev")
    if not kullanici_goreve_atanmis_mi(todo, kullanici_adi):
        raise PermissionError("Yalnızca göreve atanan araştırmacılar görev durumunu değiştirebilir.")
    todo["task_status"] = yeni_durum
    todo["completed"] = (yeni_durum == "DONE")
    todo["cancelled_by"] = kullanici_adi if yeni_durum == "CANCELLED" else None
    return True


def erteleme_talebi_olustur(todo: dict, experiment: dict | None, kullanici_adi: str, yeni_tarih: str, neden: str):
    """
    Göreve atanan kişi yeni tarih ve mazeret ile erteleme talebi açar.
    Onaylanana kadar todo['plan_date'] ve todo['due_date'] ESKİ TARİHTE KALIR.
    """
    if not kullanici_goreve_atanmis_mi(todo, kullanici_adi):
        raise PermissionError("Yalnızca göreve atanan araştırmacı erteleme talep edebilir.")
    mevcut_tarih = todo.get("plan_date") or todo.get("due_date") or ""
    onaylayici = (experiment or {}).get("sorumlu") or todo.get("created_by") or ""
    todo["task_status"] = "POSTPONE_PENDING"
    todo["postpone_request"] = {
        "id": str(uuid.uuid4()),
        "requested_by": kullanici_adi,
        "requested_at": datetime.now().strftime("%d.%m.%Y %H:%M"),
        "previous_date": mevcut_tarih,
        "requested_date": yeni_tarih,
        "reason": neden.strip(),
        "approver": onaylayici,
        "status": "PENDING",
        "decided_by": None,
        "decided_at": None,
    }


def erteleme_talebini_karara_bagla(todo: dict, experiment: dict | None, kullanici_adi: str, onayla: bool):
    """
    Deney sorumlusu veya görevi oluşturan kişi talebi onaylar veya reddeder.
    Onaylanırsa plan_date ve due_date yeni tarihe güncellenir.
    """
    if not kullanici_erteleme_onaylayabilir_mi(todo, experiment, kullanici_adi):
        raise PermissionError("Bu erteleme talebini yalnızca deney sorumlusu veya görevi atayan onaylayabilir.")
    req = todo.get("postpone_request")
    if not req or req.get("status") != "PENDING":
        return False

    simdi = datetime.now().strftime("%d.%m.%Y %H:%M")
    req["decided_by"] = kullanici_adi
    req["decided_at"] = simdi
    if onayla:
        req["status"] = "APPROVED"
        yeni_tarih = req.get("requested_date") or todo.get("plan_date")
        todo["plan_date"] = yeni_tarih
        todo["due_date"] = yeni_tarih
        todo["task_status"] = "PLANNED"
    else:
        req["status"] = "REJECTED"
        todo["task_status"] = "PLANNED"
    return True
# >>> rust-anything: planner-logic-rs is on. `rust-anything disable ./rust/planner-logic-rs` removes this block.
# While this block is here, callers get the Rust port: edits to the functions it lists have no effect until the port changes too. `rust-anything map --check` tells when the original changed.
def _rust_anything_planner_logic_rs():
    import importlib, os, sys
    mode = os.environ.get("RUST_ANYTHING_MODE")
    if mode == "old" or os.environ.get("RUST_ANYTHING_UNIT_PLANNER_LOGIC") == "original":
        return
    at = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "./rust/planner-logic-rs/python"))
    sys.path.insert(0, at)
    try:
        native = importlib.import_module("planner_logic_rs")
        missing = [name for name in ["normalize_name", "kullanici_goreve_atanmis_mi", "kullanici_erteleme_onaylayabilir_mi"] if not callable(getattr(native, name, None))]
        if missing:
            raise ImportError("the Rust module does not provide " + ", ".join(missing))
    except ImportError:
        if mode == "new":
            raise
        return
    finally:
        sys.path.remove(at)
    globals().update({name: getattr(native, name) for name in ["normalize_name", "kullanici_goreve_atanmis_mi", "kullanici_erteleme_onaylayabilir_mi"]})


_rust_anything_planner_logic_rs()
del _rust_anything_planner_logic_rs
# <<< rust-anything: planner-logic-rs
