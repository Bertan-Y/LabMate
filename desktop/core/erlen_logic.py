# -*- coding: utf-8 -*-
"""LabMate Desktop Sıvı Besiyeri Erlen Düzeneği saf iş mantığı ve matematik motoru.

Android tarafındaki `Models.kt` (`ErlenFlask`, `ErlenMediaComponent`,
`ErlenComponentSnapshot`, `ErlenMediaEvent`, `ErlenPopulationRecord`) ve
`ErlenKulturMantigi.kt` ile %100 JSON şema ve matematik paritesi sağlayan
dict tabanlı saf Python modülüdür.

Tüm mutasyon fonksiyonları saf (pure) çalışır: girdi sözlüğünü mutasyona
uğratmadan derin kopya üzerinde işlem yapar ve bilinmeyen JSON ek alanlarını
(round-trip) eksiksiz korur.
"""
from __future__ import annotations

import copy
import math
import re
import time
import uuid
from typing import Any

# ---------------------------------------------------------------------------
# Sabitler ve Hazır Besiyeri / Format / Olay / Durum Tanımları
# ---------------------------------------------------------------------------

DEFAULT_OD_TO_CFU_FACTOR: float = 8.0e8
MCFARLAND_TO_CFU_FACTOR: float = 3.0e8
DCW_TO_OD600_FACTOR: float = 3.0
DEFAULT_COLOR_HEX: str = "#38BDF8"
_EPS: float = 1e-6

ERLEN_MEDIA_CATEGORIES: tuple[str, ...] = (
    "BASE_MEDIA",
    "SUPPLEMENT",
    "CUSTOM",
    "INVENTORY",
)

ERLEN_EVENT_TYPES: tuple[str, ...] = (
    "INITIAL_FILL",
    "WITHDRAW",
    "ADD_MEDIA",
    "AUTO_REPLENISH",
    "TOP_UP",
)

ERLEN_EVENT_TITLES: dict[str, str] = {
    "INITIAL_FILL": "Başlangıç Dolumu",
    "WITHDRAW": "Hacim / Örnek Çekimi",
    "ADD_MEDIA": "Besiyeri / Takviye Ekleme",
    "AUTO_REPLENISH": "Çekim + Otomatik Tamamlama",
    "TOP_UP": "Hedef Hacme Tamamlama",
}

HAZIR_SIVI_BESIYERLERI: list[dict[str, str]] = [
    {"name": "LB Broth", "color_hex": "#EAB308", "category": "BASE_MEDIA"},
    {"name": "M9 Minimal", "color_hex": "#38BDF8", "category": "BASE_MEDIA"},
    {"name": "Terrific Broth (TB)", "color_hex": "#D97706", "category": "BASE_MEDIA"},
    {"name": "TSB", "color_hex": "#F59E0B", "category": "BASE_MEDIA"},
    {"name": "Nutrient Broth", "color_hex": "#CA8A04", "category": "BASE_MEDIA"},
    {"name": "PBS Tampon (pH 7.4)", "color_hex": "#60A5FA", "category": "BASE_MEDIA"},
    {"name": "Glukoz %20", "color_hex": "#34D399", "category": "SUPPLEMENT"},
    {"name": "MRS Broth", "color_hex": "#F97316", "category": "BASE_MEDIA"},
    {"name": "YPD Broth", "color_hex": "#A855F7", "category": "BASE_MEDIA"},
]

_HAZIR_MAP: dict[str, dict[str, str]] = {
    item["name"].casefold(): item for item in HAZIR_SIVI_BESIYERLERI
}

POPULATION_FORMATS: tuple[str, ...] = (
    "OD600",
    "CFU_ML",
    "CELLS_ML",
    "LOG10_CFU",
    "MCFARLAND",
    "DCW_GL",
)

POPULATION_FORMAT_TITLES: dict[str, str] = {
    "OD600": "OD600",
    "CFU_ML": "CFU/mL",
    "CELLS_ML": "Hücre/mL",
    "LOG10_CFU": "log10(CFU/mL)",
    "MCFARLAND": "McFarland",
    "DCW_GL": "Kuru Hücre Ağırlığı (g/L)",
}

ERLEN_STATUSES: tuple[str, ...] = (
    "PREPARED",
    "INCUBATING",
    "PAUSED",
    "COMPLETED",
    "CONTAMINATED",
)

ERLEN_STATUS_TITLES: dict[str, str] = {
    "PREPARED": "Hazırlandı",
    "INCUBATING": "İnkübasyonda",
    "PAUSED": "Duraklatıldı",
    "COMPLETED": "Tamamlandı",
    "CONTAMINATED": "Kontamine",
}

_SONRAKI_KOD_RE = re.compile(r"(\d+)$")
_HEX_RE = re.compile(r"^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")


# ---------------------------------------------------------------------------
# İç Yardımcılar
# ---------------------------------------------------------------------------


def _now_ms(now_ms: int | None = None) -> int:
    return int(time.time() * 1000) if now_ms is None else int(now_ms)


def _safe_float(value: Any, default: float = 0.0) -> float:
    if value is None or isinstance(value, bool):
        return default
    try:
        f = float(value)
    except (TypeError, ValueError):
        return default
    return f if math.isfinite(f) else default


def _safe_opt_float(value: Any) -> float | None:
    if value is None or value == "" or isinstance(value, bool):
        return None
    try:
        f = float(value)
    except (TypeError, ValueError):
        return None
    return f if math.isfinite(f) else None


def _safe_opt_int(value: Any) -> int | None:
    if value is None or value == "" or isinstance(value, bool):
        return None
    try:
        f = float(value)
        if not math.isfinite(f):
            return None
        return int(round(f))
    except (TypeError, ValueError):
        return None


def _clean_color(color_hex: Any, media_name: str = "", default: str = DEFAULT_COLOR_HEX) -> str:
    s = str(color_hex or "").strip()
    if s and _HEX_RE.match(s):
        return s.upper()
    if media_name:
        preset = _HAZIR_MAP.get(media_name.strip().casefold())
        if preset:
            return preset["color_hex"]
    return default


def _kategori_belirle(media_name: str, inventory_id: str | None) -> str:
    if inventory_id is not None and str(inventory_id).strip():
        return "INVENTORY"
    preset = _HAZIR_MAP.get(str(media_name or "").strip().casefold())
    return preset["category"] if preset else "CUSTOM"


def _to_sci_parts(value: float) -> tuple[float, int]:
    """Pozitif sayıyı `(mantissa, exponent)` bilimsel gösterim çiftine ayırır."""
    if not math.isfinite(value) or value <= 0.0:
        return (0.0, 0)
    exp = int(math.floor(math.log10(value)))
    mantissa = round(value / (10.0 ** exp), 3)
    if mantissa >= 10.0:
        mantissa = round(mantissa / 10.0, 3)
        exp += 1
    return (mantissa, exp)


def _bilesim_snapshot_olustur(components: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Android `ErlenComponentSnapshot` şemasında yüzde + hacim anlık görüntüsü üretir."""
    pozitifler = [
        c for c in components
        if isinstance(c, dict) and _safe_float(c.get("volume_ml"), 0.0) > _EPS
    ]
    toplam = sum(_safe_float(c.get("volume_ml"), 0.0) for c in pozitifler)
    if toplam <= _EPS:
        return []
    return [
        {
            "media_name": str(c.get("media_name") or c.get("name") or "Besiyeri"),
            "volume_ml": round(_safe_float(c.get("volume_ml"), 0.0), 4),
            "percent": round((_safe_float(c.get("volume_ml"), 0.0) / toplam) * 100.0, 2),
            "color_hex": _clean_color(c.get("color_hex"), media_name=str(c.get("media_name") or "")),
        }
        for c in pozitifler
    ]


def _normalize_component(raw: Any) -> dict[str, Any]:
    d = copy.deepcopy(raw) if isinstance(raw, dict) else {}
    media_name = str(d.get("media_name") or d.get("name") or d.get("ad") or "").strip() or "Besiyeri"
    vol = max(0.0, _safe_float(d.get("volume_ml"), 0.0))
    inv_id = d.get("inventory_id")
    inv_clean = str(inv_id).strip() if inv_id not in (None, "") else None
    cat = str(d.get("category") or "").strip().upper()
    if cat not in ERLEN_MEDIA_CATEGORIES:
        cat = _kategori_belirle(media_name, inv_clean)

    d["id"] = str(d.get("id") or "").strip() or str(uuid.uuid4())
    d["media_name"] = media_name
    d["inventory_id"] = inv_clean
    d["volume_ml"] = round(vol, 4)
    d["color_hex"] = _clean_color(d.get("color_hex"), media_name=media_name)
    d["category"] = cat
    return d


def _normalize_snapshot_item(raw: Any) -> dict[str, Any]:
    d = copy.deepcopy(raw) if isinstance(raw, dict) else {}
    media_name = str(d.get("media_name") or d.get("name") or "").strip() or "Besiyeri"
    d["media_name"] = media_name
    d["volume_ml"] = max(0.0, round(_safe_float(d.get("volume_ml"), 0.0), 4))
    d["percent"] = max(0.0, round(_safe_float(d.get("percent"), 0.0), 2))
    d["color_hex"] = _clean_color(d.get("color_hex"), media_name=media_name)
    return d


def _normalize_media_event(raw: Any) -> dict[str, Any]:
    d = copy.deepcopy(raw) if isinstance(raw, dict) else {}
    d["id"] = str(d.get("id") or "").strip() or str(uuid.uuid4())
    ts = _safe_opt_int(d.get("timestamp"))
    if ts is None:
        ts = _safe_opt_int(d.get("timestamp_millis")) or _now_ms()
    d["timestamp"] = ts
    d["elapsed_hours"] = max(0.0, round(_safe_float(d.get("elapsed_hours"), 0.0), 4))

    ev_type = str(d.get("event_type") or "ADD_MEDIA").strip().upper()
    if ev_type == "INITIAL":
        ev_type = "INITIAL_FILL"
    elif ev_type == "WITHDRAW_AND_REPLENISH":
        ev_type = "AUTO_REPLENISH"
    d["event_type"] = ev_type

    d["volume_before_ml"] = max(0.0, round(_safe_float(d.get("volume_before_ml"), 0.0), 4))
    dw = d["delta_withdraw_ml"] if "delta_withdraw_ml" in d else d.get("withdraw_ml", 0.0)
    da = d["delta_add_ml"] if "delta_add_ml" in d else d.get("added_ml", 0.0)
    d["delta_withdraw_ml"] = max(0.0, round(_safe_float(dw, 0.0), 4))
    d["delta_add_ml"] = max(0.0, round(_safe_float(da, 0.0), 4))
    d["volume_after_ml"] = max(0.0, round(_safe_float(d.get("volume_after_ml"), 0.0), 4))

    raw_media = d.get("added_media_name") if "added_media_name" in d else d.get("media_name")
    d["added_media_name"] = str(raw_media).strip() if raw_media not in (None, "") else None

    raw_inv = d.get("added_inventory_id") if "added_inventory_id" in d else d.get("inventory_id")
    d["added_inventory_id"] = str(raw_inv).strip() if raw_inv not in (None, "") else None

    d["purpose"] = str(d.get("purpose") or "").strip()
    d["dilution_ratio"] = max(0.0, round(_safe_float(d.get("dilution_ratio"), 1.0), 6))
    d["note"] = str(d.get("note") or "").strip()

    snap = d.get("composition_snapshot")
    if snap is None:
        snap = d.get("snapshot_components")
    d["composition_snapshot"] = (
        [_normalize_snapshot_item(c) for c in snap if isinstance(c, dict)]
        if isinstance(snap, list)
        else []
    )
    return d


def _normalize_pop_record(raw: Any, od_to_cfu: float = DEFAULT_OD_TO_CFU_FACTOR) -> dict[str, Any]:
    d = copy.deepcopy(raw) if isinstance(raw, dict) else {}
    d["id"] = str(d.get("id") or "").strip() or str(uuid.uuid4())
    ts = _safe_opt_int(d.get("timestamp"))
    if ts is None:
        ts = _safe_opt_int(d.get("timestamp_millis")) or _now_ms()
    d["timestamp"] = ts
    d["elapsed_hours"] = max(0.0, round(_safe_float(d.get("elapsed_hours"), 0.0), 4))

    fmt = str(d.get("format") or d.get("input_format") or "OD600").strip().upper()
    if fmt not in POPULATION_FORMATS:
        fmt = "OD600"
    d["format"] = fmt

    raw_val = _safe_float(d.get("raw_value"), 0.0)
    d["raw_value"] = raw_val
    mantissa = _safe_opt_float(d.get("mantissa"))
    exponent = _safe_opt_int(d.get("exponent"))
    d["mantissa"] = mantissa
    d["exponent"] = exponent

    norm_existing = _safe_opt_float(d.get("normalized_cfu_ml"))
    if norm_existing is not None and norm_existing >= 0.0:
        d["normalized_cfu_ml"] = norm_existing
    else:
        d["normalized_cfu_ml"] = normalize_to_cfu_ml(
            fmt,
            raw_val,
            mantissa=mantissa,
            exponent=exponent,
            od_to_cfu=od_to_cfu,
        )
    d["is_estimated"] = bool(d.get("is_estimated", False))
    d["is_edited"] = bool(d.get("is_edited", False))
    linked = d.get("linked_media_event_id")
    d["linked_media_event_id"] = str(linked).strip() if linked not in (None, "") else None
    d["note"] = str(d.get("note") or "").strip()
    return d


def _gecen_saat_hesapla(erlen: dict[str, Any], ts_ms: int) -> float:
    baslangic = _safe_opt_int(erlen.get("incubation_start_millis"))
    if baslangic is not None and baslangic > 0:
        return round(max(0.0, (ts_ms - baslangic) / 3_600_000.0), 4)
    max_olay = max(
        (_safe_float(e.get("elapsed_hours"), 0.0) for e in (erlen.get("media_history") or []) if isinstance(e, dict)),
        default=0.0,
    )
    max_pop = max(
        (_safe_float(r.get("elapsed_hours"), 0.0) for r in (erlen.get("population_history") or []) if isinstance(r, dict)),
        default=0.0,
    )
    return round(max(max_olay, max_pop, 0.0), 4)


# ---------------------------------------------------------------------------
# Oluşturma, Normalizasyon ve Kodlama
# ---------------------------------------------------------------------------


def yeni_erlen_dict(
    code: str = "E1",
    label: str = "",
    capacity_ml: float = 250.0,
    initial_volume_ml: float = 0.0,
    media_name: str = "",
    color_hex: str = "#EAB308",
    inventory_id: str | None = None,
    temperature_c: float | None = 37.0,
    shaking_rpm: int | None = 180,
    organism_name: str = "",
    sample_id: str | None = None,
    target_working_volume_ml: float | None = None,
    status: str = "INCUBATING",
    od_to_cfu_factor: float = DEFAULT_OD_TO_CFU_FACTOR,
    incubation_start_millis: int | None = None,
    notes: str = "",
    erlen_id: str | None = None,
    now_ms: int | None = None,
) -> dict[str, Any]:
    """Android `ErlenFlask` `@SerializedName` şemasıyla %100 uyumlu erlen sözlüğü üretir."""
    cap = _safe_float(capacity_ml, 0.0)
    if cap <= 0.0:
        raise ValueError("Erlen kapasitesi (capacity_ml) 0'dan büyük olmalıdır.")

    init_vol = _safe_float(initial_volume_ml, 0.0)
    if init_vol < 0.0:
        raise ValueError("Başlangıç hacmi negatif olamaz.")
    if init_vol > cap + _EPS:
        raise ValueError(
            f"Başlangıç hacmi ({init_vol:.2f} mL) erlen kapasitesini ({cap:.2f} mL) aşamaz."
        )

    od_factor = _safe_float(od_to_cfu_factor, DEFAULT_OD_TO_CFU_FACTOR)
    if od_factor <= 0.0:
        od_factor = DEFAULT_OD_TO_CFU_FACTOR

    st = str(status or "INCUBATING").strip().upper()
    if st not in ERLEN_STATUSES:
        st = "INCUBATING"

    ts = _now_ms(now_ms)
    inc_start = _safe_opt_int(incubation_start_millis)
    if st == "INCUBATING" and inc_start is None:
        inc_start = ts

    target_vol = _safe_opt_float(target_working_volume_ml)
    if target_vol is None or target_vol <= 0.0:
        target_vol = round(init_vol, 4) if init_vol > _EPS else round(cap * 0.4, 2)
    target_vol = min(target_vol, cap)

    inv_clean = str(inventory_id).strip() if inventory_id not in (None, "") else None
    sample_clean = str(sample_id).strip() if sample_id not in (None, "") else None
    m_name = str(media_name or "").strip()
    resolved_color = _clean_color(color_hex, media_name=m_name, default="#EAB308")

    components: list[dict[str, Any]] = []
    media_history: list[dict[str, Any]] = []
    if init_vol > _EPS:
        comp_name = m_name or "LB Broth"
        comp = {
            "id": str(uuid.uuid4()),
            "media_name": comp_name,
            "inventory_id": inv_clean,
            "volume_ml": round(init_vol, 4),
            "color_hex": resolved_color,
            "category": _kategori_belirle(comp_name, inv_clean),
        }
        components.append(comp)
        media_history.append(
            {
                "id": str(uuid.uuid4()),
                "timestamp": ts,
                "elapsed_hours": 0.0,
                "event_type": "INITIAL_FILL",
                "volume_before_ml": 0.0,
                "delta_withdraw_ml": 0.0,
                "delta_add_ml": round(init_vol, 4),
                "volume_after_ml": round(init_vol, 4),
                "added_media_name": comp_name,
                "added_inventory_id": inv_clean,
                "purpose": "Başlangıç dolumu",
                "dilution_ratio": 1.0,
                "note": "",
                "composition_snapshot": _bilesim_snapshot_olustur(components),
            }
        )

    return {
        "id": str(erlen_id or "").strip() or str(uuid.uuid4()),
        "code": str(code or "E1").strip() or "E1",
        "label": str(label or "").strip(),
        "capacity_ml": round(cap, 4),
        "target_working_volume_ml": round(target_vol, 4),
        "temperature_c": _safe_float(temperature_c, 37.0) if temperature_c is not None else 37.0,
        "shaking_rpm": max(0, _safe_opt_int(shaking_rpm) if shaking_rpm is not None else 180),
        "organism_name": str(organism_name or "").strip(),
        "sample_id": sample_clean,
        "status": st,
        "od_to_cfu_factor": od_factor,
        "incubation_start_millis": inc_start,
        "components": components,
        "media_history": media_history,
        "population_history": [],
        "notes": str(notes or "").strip(),
    }


def normalize_erlen_dict(raw: dict[str, Any] | None) -> dict[str, Any]:
    """Eksik alanları güvenli varsayılanlarla tamamlar; bilinmeyen ek alanları KORUR."""
    result = copy.deepcopy(raw) if isinstance(raw, dict) else {}

    cap = _safe_float(result.get("capacity_ml"), 250.0)
    if cap <= 0.0:
        cap = 250.0

    od_factor = _safe_float(result.get("od_to_cfu_factor"), DEFAULT_OD_TO_CFU_FACTOR)
    if od_factor <= 0.0:
        od_factor = DEFAULT_OD_TO_CFU_FACTOR

    raw_components = result.get("components")
    components = (
        [_normalize_component(c) for c in raw_components if isinstance(c, dict)]
        if isinstance(raw_components, list)
        else []
    )
    total_v = sum(c["volume_ml"] for c in components)

    target_vol = _safe_opt_float(result.get("target_working_volume_ml"))
    if target_vol is None or target_vol <= 0.0:
        target_vol = round(total_v, 4) if total_v > _EPS else round(cap * 0.4, 2)

    st = str(result.get("status") or "INCUBATING").strip().upper()
    if st not in ERLEN_STATUSES:
        st = "INCUBATING"

    raw_history = result.get("media_history")
    media_history = (
        [_normalize_media_event(ev) for ev in raw_history if isinstance(ev, dict)]
        if isinstance(raw_history, list)
        else []
    )

    raw_pop = result.get("population_history")
    pop_history = (
        [_normalize_pop_record(rec, od_to_cfu=od_factor) for rec in raw_pop if isinstance(rec, dict)]
        if isinstance(raw_pop, list)
        else []
    )

    label = str(result.get("label") or "").strip()
    if not label:
        label = str(result.get("ad") or result.get("name") or "").strip()

    sample_id = result.get("sample_id")
    sample_clean = str(sample_id).strip() if sample_id not in (None, "") else None

    result["id"] = str(result.get("id") or "").strip() or str(uuid.uuid4())
    result["code"] = str(result.get("code") or "E1").strip() or "E1"
    result["label"] = label
    result["capacity_ml"] = round(cap, 4)
    result["target_working_volume_ml"] = round(target_vol, 4)
    result["temperature_c"] = _safe_float(result.get("temperature_c"), 37.0)
    rpm_val = _safe_opt_int(result.get("shaking_rpm"))
    result["shaking_rpm"] = max(0, rpm_val) if rpm_val is not None else 180
    result["organism_name"] = str(result.get("organism_name") or "").strip()
    result["sample_id"] = sample_clean
    result["status"] = st
    result["od_to_cfu_factor"] = od_factor
    result["incubation_start_millis"] = _safe_opt_int(result.get("incubation_start_millis"))
    result["components"] = components
    result["media_history"] = media_history
    result["population_history"] = pop_history
    result["notes"] = str(result.get("notes") or "").strip()
    return result


def sonraki_erlen_kodu(erlens: list[dict[str, Any]] | None) -> str:
    """Mevcut listede bulunmayan bir sonraki erlen kodunu üretir (`E1`, `E2`, ...)."""
    numaralar: list[int] = []
    kullanilan: set[str] = set()
    for erlen in erlens or []:
        if not isinstance(erlen, dict):
            continue
        kod = str(erlen.get("code") or "").strip()
        if kod:
            kullanilan.add(kod.upper())
            eslesme = _SONRAKI_KOD_RE.search(kod)
            if eslesme:
                numaralar.append(int(eslesme.group(1)))

    aday = (max(numaralar) + 1) if numaralar else 1
    while f"E{aday}" in kullanilan:
        aday += 1
    return f"E{aday}"


# ---------------------------------------------------------------------------
# Hacim ve Kesik Koni Geometrisi
# ---------------------------------------------------------------------------


def toplam_hacim_ml(erlen: dict[str, Any] | None) -> float:
    """Erlendeki tüm sıvı bileşenlerin toplam hacmini (mL) döner."""
    if not isinstance(erlen, dict):
        return 0.0
    comps = erlen.get("components")
    if not isinstance(comps, list):
        return 0.0
    toplam = sum(
        max(0.0, _safe_float(c.get("volume_ml"), 0.0))
        for c in comps
        if isinstance(c, dict)
    )
    return round(toplam, 4)


def konik_doluluk_yuksekligi(
    vol_ratio: float,
    r_bottom: float = 1.0,
    r_top: float = 0.28,
) -> float:
    """Kesik koni (erlen gövdesi) hacim oranını (0..1) sıvı yükseklik oranına (0..1) çevirir.

    Kesik koni hacmi:
        V(h) / V(1) = (R0^3 - r(h)^3) / (R0^3 - R1^3),  r(h) = R0 + (R1 - R0) * h
    Ters çözümü:
        h(v) = (cbrt(R0^3 + v * (R1^3 - R0^3)) - R0) / (R1 - R0)
    """
    v = _safe_float(vol_ratio, 0.0)
    if v <= 0.0:
        return 0.0
    if v >= 1.0:
        return 1.0

    r0 = _safe_float(r_bottom, 1.0)
    r1 = _safe_float(r_top, 0.28)
    if r0 <= 0.0 or r1 < 0.0:
        return v
    if abs(r0 - r1) < 1e-5:
        return v

    r0_cubed = r0 ** 3
    r1_cubed = r1 ** 3
    r_h_cubed = max(0.0, r0_cubed + v * (r1_cubed - r0_cubed))
    r_h = math.cbrt(r_h_cubed) if hasattr(math, "cbrt") else (r_h_cubed ** (1.0 / 3.0))
    h = (r_h - r0) / (r1 - r0)
    return max(0.0, min(1.0, h))


# ---------------------------------------------------------------------------
# Bileşen Birleştirme ve Tahmini Popülasyon Yardımcıları
# ---------------------------------------------------------------------------


def _bilesen_ekle_veya_birlestir(
    components: list[dict[str, Any]],
    media_name: str,
    volume_ml: float,
    color_hex: str,
    inventory_id: str | None,
) -> None:
    """Android `bilesenEkleVeyaBirles` ile aynı birleştirme kuralı."""
    inv_clean = str(inventory_id).strip() if inventory_id not in (None, "") else None
    temiz_ad = media_name.strip()

    for comp in components:
        c_inv = str(comp.get("inventory_id") or "").strip() or None
        c_ad = str(comp.get("media_name") or "").strip()
        if inv_clean and c_inv:
            eslesir = c_inv.casefold() == inv_clean.casefold()
        else:
            eslesir = (c_ad.casefold() == temiz_ad.casefold()) and (inv_clean is None or c_inv is None)
        if eslesir:
            comp["volume_ml"] = round(comp["volume_ml"] + volume_ml, 4)
            if not comp.get("inventory_id") and inv_clean:
                comp["inventory_id"] = inv_clean
                comp["category"] = "INVENTORY"
            return

    components.append(
        {
            "id": str(uuid.uuid4()),
            "media_name": temiz_ad,
            "inventory_id": inv_clean,
            "volume_ml": round(volume_ml, 4),
            "color_hex": _clean_color(color_hex, media_name=temiz_ad),
            "category": _kategori_belirle(temiz_ad, inv_clean),
        }
    )


def _sirali_populasyon(pop_history: list[dict[str, Any]]) -> list[dict[str, Any]]:
    def _sort_key(rec: dict[str, Any]) -> tuple[float, int]:
        eh = _safe_float(rec.get("elapsed_hours"), 0.0)
        ts = int(rec.get("timestamp") or 0)
        return (eh, ts)

    return sorted(pop_history, key=_sort_key)


def _tahmini_populasyon_ekle(
    erlen: dict[str, Any],
    dilution_ratio: float,
    ts: int,
    elapsed_hours: float,
    linked_media_event_id: str | None = None,
    note: str = "",
) -> dict[str, Any] | None:
    """Seyrelme sonrası önceki son ölçümden tahmini popülasyon kaydı ekler."""
    if dilution_ratio >= 1.0 - _EPS or dilution_ratio < 0.0:
        return None
    pop_list = erlen.get("population_history") or []
    if not pop_list:
        return None

    sirali = _sirali_populasyon(pop_list)
    son = sirali[-1]
    prev_cfu = _safe_float(son.get("normalized_cfu_ml"), 0.0)
    if prev_cfu <= 0.0:
        return None

    od_factor = _safe_float(erlen.get("od_to_cfu_factor"), DEFAULT_OD_TO_CFU_FACTOR)
    if od_factor <= 0.0:
        od_factor = DEFAULT_OD_TO_CFU_FACTOR

    est_cfu = prev_cfu * dilution_ratio
    fmt = str(son.get("format") or "OD600").strip().upper()
    if fmt not in POPULATION_FORMATS:
        fmt = "OD600"

    mantissa: float | None = None
    exponent: int | None = None
    if fmt == "OD600":
        raw_val = round(est_cfu / od_factor, 6)
    elif fmt == "LOG10_CFU":
        raw_val = round(math.log10(est_cfu), 6) if est_cfu > 0.0 else 0.0
    elif fmt == "MCFARLAND":
        raw_val = round(est_cfu / MCFARLAND_TO_CFU_FACTOR, 6)
    elif fmt == "DCW_GL":
        raw_val = round(est_cfu / (DCW_TO_OD600_FACTOR * od_factor), 6)
    else:
        raw_val = est_cfu
        mantissa, exponent = _to_sci_parts(est_cfu)

    not_parca = f"Seyrelme tahmini (×{dilution_ratio:.3f})"
    temiz_not = str(note or "").strip()
    if temiz_not:
        not_parca = f"{not_parca} — {temiz_not}"

    rec = {
        "id": str(uuid.uuid4()),
        "timestamp": ts,
        "elapsed_hours": round(max(0.0, elapsed_hours), 4),
        "format": fmt,
        "raw_value": raw_val,
        "mantissa": mantissa,
        "exponent": exponent,
        "normalized_cfu_ml": est_cfu,
        "is_estimated": True,
        "is_edited": False,
        "linked_media_event_id": linked_media_event_id,
        "note": not_parca,
    }
    erlen["population_history"].append(rec)
    return rec


# ---------------------------------------------------------------------------
# Sıvı İşlemleri: Homojen Çekim + Tamamlama / Besiyeri Ekleme
# ---------------------------------------------------------------------------


def homojen_cekim_ve_tamamla(
    erlen: dict[str, Any],
    withdraw_ml: float,
    purpose: str = "",
    auto_replenish: bool = False,
    media_name: str = "",
    color_hex: str = DEFAULT_COLOR_HEX,
    inventory_id: str | None = None,
    add_estimated_pop: bool = True,
    elapsed_hours: float | None = None,
    note: str = "",
    now_ms: int | None = None,
) -> tuple[dict[str, Any], dict[str, Any]]:
    """Genel hacimden homojen çekim yapar ve opsiyonel olarak taze besiyeriyle tamamlar.

    Homojen çekim:
        r = (V0 - withdraw_ml) / V0
        Her bileşenin `volume_ml` değeri `r` ile çarpılır (bileşim oranı korunur).
    Otomatik tamamlama (`auto_replenish=True`):
        Çekilen hacim kadar `media_name` (hazır, özel ad veya envanter kaydı) eklenir;
        seyrelme oranı `dilution_ratio = V_rem / V_after` hesaplanır ve opsiyonel
        tahmini popülasyon kaydı eklenir.
    """
    yeni = normalize_erlen_dict(erlen)
    w_ml = _safe_float(withdraw_ml, -1.0)
    if w_ml <= 0.0:
        raise ValueError("Çekilecek hacim (withdraw_ml) 0'dan büyük olmalıdır.")

    v0 = toplam_hacim_ml(yeni)
    if v0 <= _EPS:
        raise ValueError("Erlen boş; sıvı çekimi yapılamaz.")
    if w_ml > v0 + _EPS:
        raise ValueError(
            f"Çekim hacmi ({w_ml:.2f} mL) mevcut toplam hacmi ({v0:.2f} mL) aşamaz."
        )

    w_clamped = min(w_ml, v0)
    v_rem = max(0.0, v0 - w_clamped)
    r = v_rem / v0

    dominant = max(yeni["components"], key=lambda c: c["volume_ml"]) if yeni["components"] else None

    new_components: list[dict[str, Any]] = []
    for comp in yeni["components"]:
        scaled = comp["volume_ml"] * r
        if scaled > _EPS:
            c_copy = copy.deepcopy(comp)
            c_copy["volume_ml"] = round(scaled, 4)
            new_components.append(c_copy)

    added_ml = 0.0
    resolved_media_name: str | None = None
    resolved_inv_id: str | None = None

    if auto_replenish:
        m_name = str(media_name or "").strip()
        if not m_name:
            if dominant is not None:
                m_name = dominant["media_name"]
                if not color_hex or color_hex == DEFAULT_COLOR_HEX:
                    color_hex = dominant["color_hex"]
                if inventory_id is None:
                    inventory_id = dominant.get("inventory_id")
            else:
                m_name = "LB Broth"

        cap = float(yeni["capacity_ml"])
        if v_rem + w_clamped > cap + _EPS:
            raise ValueError(
                f"Tamamlama sonrası hacim ({v_rem + w_clamped:.2f} mL) kapasiteyi ({cap:.2f} mL) aşıyor."
            )

        added_ml = w_clamped
        resolved_media_name = m_name
        resolved_color = _clean_color(color_hex, media_name=m_name)
        resolved_inv_id = str(inventory_id).strip() if inventory_id not in (None, "") else None
        _bilesen_ekle_veya_birlestir(
            new_components,
            media_name=m_name,
            volume_ml=added_ml,
            color_hex=resolved_color,
            inventory_id=resolved_inv_id,
        )

    v_after = round(sum(c["volume_ml"] for c in new_components), 4)
    if v_after <= _EPS:
        dilution_ratio = 1.0
    elif auto_replenish:
        dilution_ratio = max(0.0, min(1.0, v_rem / v_after))
    else:
        dilution_ratio = 1.0

    ts = _now_ms(now_ms)
    eh_val = _safe_opt_float(elapsed_hours)
    saat = round(max(0.0, eh_val), 4) if eh_val is not None else _gecen_saat_hesapla(yeni, ts)

    event = {
        "id": str(uuid.uuid4()),
        "timestamp": ts,
        "elapsed_hours": saat,
        "event_type": "AUTO_REPLENISH" if auto_replenish else "WITHDRAW",
        "volume_before_ml": round(v0, 4),
        "delta_withdraw_ml": round(w_clamped, 4),
        "delta_add_ml": round(added_ml, 4),
        "volume_after_ml": v_after,
        "added_media_name": resolved_media_name,
        "added_inventory_id": resolved_inv_id,
        "purpose": str(purpose or "").strip(),
        "dilution_ratio": round(dilution_ratio, 6),
        "note": str(note or "").strip(),
        "composition_snapshot": _bilesim_snapshot_olustur(new_components),
    }

    yeni["components"] = new_components
    yeni["media_history"].append(event)

    if add_estimated_pop and auto_replenish and added_ml > 0.0 and dilution_ratio < 1.0 - _EPS:
        _tahmini_populasyon_ekle(
            yeni,
            dilution_ratio=dilution_ratio,
            ts=ts,
            elapsed_hours=saat,
            linked_media_event_id=event["id"],
            note=purpose or note,
        )

    return yeni, event


def besiyeri_ekle_veya_tamamla(
    erlen: dict[str, Any],
    media_name: str,
    color_hex: str = DEFAULT_COLOR_HEX,
    inventory_id: str | None = None,
    amount_or_target_ml: float = 0.0,
    is_top_up: bool = False,
    add_estimated_pop: bool = False,
    elapsed_hours: float | None = None,
    note: str = "",
    now_ms: int | None = None,
) -> tuple[dict[str, Any], dict[str, Any]]:
    """Erlene manuel hacim ekler veya hedef hacme tamamlar (`is_top_up=True`)."""
    yeni = normalize_erlen_dict(erlen)
    m_name = str(media_name or "").strip()
    if not m_name:
        raise ValueError("Besiyeri adı boş olamaz.")

    v0 = toplam_hacim_ml(yeni)
    cap = float(yeni["capacity_ml"])
    val = _safe_float(amount_or_target_ml, -1.0)

    if is_top_up:
        if val <= v0 + _EPS:
            raise ValueError(
                f"Hedef hacim ({val:.2f} mL) mevcut hacimden ({v0:.2f} mL) büyük olmalıdır."
            )
        added_ml = val - v0
    else:
        if val <= 0.0:
            raise ValueError("Eklenecek hacim 0'dan büyük olmalıdır.")
        added_ml = val

    if v0 + added_ml > cap + _EPS:
        raise ValueError(
            f"Kapasite aşımı: mevcut {v0:.2f} mL + {added_ml:.2f} mL > {cap:.2f} mL kapasite."
        )

    resolved_color = _clean_color(color_hex, media_name=m_name)
    resolved_inv_id = str(inventory_id).strip() if inventory_id not in (None, "") else None

    _bilesen_ekle_veya_birlestir(
        yeni["components"],
        media_name=m_name,
        volume_ml=added_ml,
        color_hex=resolved_color,
        inventory_id=resolved_inv_id,
    )

    v_after = toplam_hacim_ml(yeni)
    dilution_ratio = (v0 / v_after) if (v0 > _EPS and v_after > _EPS) else 1.0

    ts = _now_ms(now_ms)
    eh_val = _safe_opt_float(elapsed_hours)
    saat = round(max(0.0, eh_val), 4) if eh_val is not None else _gecen_saat_hesapla(yeni, ts)

    event = {
        "id": str(uuid.uuid4()),
        "timestamp": ts,
        "elapsed_hours": saat,
        "event_type": "TOP_UP" if is_top_up else "ADD_MEDIA",
        "volume_before_ml": round(v0, 4),
        "delta_withdraw_ml": 0.0,
        "delta_add_ml": round(added_ml, 4),
        "volume_after_ml": v_after,
        "added_media_name": m_name,
        "added_inventory_id": resolved_inv_id,
        "purpose": "Hedef hacme tamamlama" if is_top_up else "Besiyeri ekleme",
        "dilution_ratio": round(dilution_ratio, 6),
        "note": str(note or "").strip(),
        "composition_snapshot": _bilesim_snapshot_olustur(yeni["components"]),
    }
    yeni["media_history"].append(event)

    if add_estimated_pop and v0 > _EPS and dilution_ratio < 1.0 - _EPS:
        _tahmini_populasyon_ekle(
            yeni,
            dilution_ratio=dilution_ratio,
            ts=ts,
            elapsed_hours=saat,
            linked_media_event_id=event["id"],
            note=note or ("Tamamlama" if is_top_up else "Besiyeri ekleme"),
        )

    return yeni, event


# ---------------------------------------------------------------------------
# Popülasyon Ölçümleri ve Büyüme Kinetiği
# ---------------------------------------------------------------------------


def normalize_to_cfu_ml(
    fmt: str,
    raw_value: float,
    mantissa: float | None = None,
    exponent: int | None = None,
    od_to_cfu: float = DEFAULT_OD_TO_CFU_FACTOR,
) -> float:
    """Farklı popülasyon ölçüm formatlarını kanonik `CFU/mL` değerine dönüştürür."""
    norm_fmt = str(fmt or "OD600").strip().upper()
    if norm_fmt not in POPULATION_FORMATS:
        raise ValueError(f"Desteklenmeyen popülasyon formatı: {fmt}")

    od_factor = _safe_float(od_to_cfu, DEFAULT_OD_TO_CFU_FACTOR)
    if od_factor <= 0.0:
        od_factor = DEFAULT_OD_TO_CFU_FACTOR

    val = _safe_float(raw_value, 0.0)
    m_val = _safe_opt_float(mantissa)
    e_val = _safe_opt_int(exponent)

    if norm_fmt == "OD600":
        return max(0.0, val) * od_factor

    if norm_fmt in ("CFU_ML", "CELLS_ML"):
        if m_val is not None and e_val is not None:
            clamped_exp = max(-30, min(30, e_val))
            return max(0.0, m_val) * (10.0 ** clamped_exp)
        return max(0.0, val)

    if norm_fmt == "LOG10_CFU":
        clamped = max(-30.0, min(30.0, val))
        return 10.0 ** clamped

    if norm_fmt == "MCFARLAND":
        return max(0.0, val) * MCFARLAND_TO_CFU_FACTOR

    if norm_fmt == "DCW_GL":
        return max(0.0, val) * DCW_TO_OD600_FACTOR * od_factor

    return max(0.0, val)


def populasyon_ekle_veya_guncelle(
    erlen: dict[str, Any],
    record_id: str | None = None,
    fmt: str = "OD600",
    raw_value: float = 0.0,
    mantissa: float | None = None,
    exponent: int | None = None,
    elapsed_hours: float | None = None,
    note: str = "",
    is_estimated: bool = False,
    now_ms: int | None = None,
) -> tuple[dict[str, Any], dict[str, Any]]:
    """Erlene yeni popülasyon kaydı ekler veya `record_id` ile mevcut kaydı günceller."""
    yeni = normalize_erlen_dict(erlen)
    norm_fmt = str(fmt or "OD600").strip().upper()
    if norm_fmt not in POPULATION_FORMATS:
        raise ValueError(f"Desteklenmeyen popülasyon formatı: {fmt}")

    val = _safe_float(raw_value, 0.0)
    m_val = _safe_opt_float(mantissa)
    e_val = _safe_opt_int(exponent)
    if norm_fmt in ("CFU_ML", "CELLS_ML") and m_val is not None and e_val is not None and val == 0.0:
        val = max(0.0, m_val) * (10.0 ** max(-30, min(30, e_val)))

    od_factor = float(yeni.get("od_to_cfu_factor") or DEFAULT_OD_TO_CFU_FACTOR)
    norm_cfu = normalize_to_cfu_ml(
        norm_fmt,
        val,
        mantissa=m_val,
        exponent=e_val,
        od_to_cfu=od_factor,
    )

    ts = _now_ms(now_ms)
    eh_val = _safe_opt_float(elapsed_hours)
    rid = str(record_id or "").strip()

    if rid:
        for idx, existing in enumerate(yeni["population_history"]):
            if existing.get("id") == rid:
                updated = copy.deepcopy(existing)
                updated["format"] = norm_fmt
                updated["raw_value"] = val
                updated["mantissa"] = m_val
                updated["exponent"] = e_val
                updated["normalized_cfu_ml"] = norm_cfu
                if eh_val is not None:
                    updated["elapsed_hours"] = round(max(0.0, eh_val), 4)
                updated["note"] = str(note or "").strip()
                updated["is_estimated"] = bool(is_estimated)
                updated["is_edited"] = True
                yeni["population_history"][idx] = updated
                return yeni, copy.deepcopy(updated)

    saat = round(max(0.0, eh_val), 4) if eh_val is not None else _gecen_saat_hesapla(yeni, ts)
    rec = {
        "id": rid or str(uuid.uuid4()),
        "timestamp": ts,
        "elapsed_hours": saat,
        "format": norm_fmt,
        "raw_value": val,
        "mantissa": m_val,
        "exponent": e_val,
        "normalized_cfu_ml": norm_cfu,
        "is_estimated": bool(is_estimated),
        "is_edited": False,
        "linked_media_event_id": None,
        "note": str(note or "").strip(),
    }
    yeni["population_history"].append(rec)
    return yeni, copy.deepcopy(rec)


def populasyon_sil(erlen: dict[str, Any], record_id: str) -> tuple[dict[str, Any], bool]:
    """Verilen `record_id` popülasyon kaydını siler; `(yeni_erlen, silindi_mi)` döner."""
    yeni = normalize_erlen_dict(erlen)
    rid = str(record_id or "").strip()
    if not rid:
        return yeni, False
    eski_len = len(yeni["population_history"])
    yeni["population_history"] = [
        rec for rec in yeni["population_history"] if rec.get("id") != rid
    ]
    return yeni, len(yeni["population_history"]) < eski_len


def hesapla_buyume_kinetigi(erlen: dict[str, Any] | None) -> dict[str, float | None]:
    """Popülasyon geçmişinden spesifik büyüme hızı (µ), ikilenme süresi ve son değerleri hesaplar.

    Dönen anahtarlar:
        - `mu_per_hour`: Spesifik büyüme hızı µ = (ln(N2) - ln(N1)) / Δt (saat^-1)
        - `doubling_time_min`: İkilenme süresi t_d = (ln(2) / µ) * 60 (dakika, yalnız µ > 0)
        - `latest_cfu_ml`: Son kaydın normalize CFU/mL değeri
        - `latest_od600`: Son kaydın eşdeğer OD600 değeri
        - `total_cells`: `latest_cfu_ml * toplam_hacim_ml(erlen)`
    """
    bos: dict[str, float | None] = {
        "mu_per_hour": None,
        "doubling_time_min": None,
        "latest_cfu_ml": None,
        "latest_od600": None,
        "total_cells": None,
    }
    if not isinstance(erlen, dict):
        return bos

    yeni = normalize_erlen_dict(erlen)
    pop_list = yeni.get("population_history") or []
    if not pop_list:
        return bos

    sirali = _sirali_populasyon(pop_list)
    son = sirali[-1]
    od_factor = float(yeni.get("od_to_cfu_factor") or DEFAULT_OD_TO_CFU_FACTOR)
    latest_cfu = _safe_float(son.get("normalized_cfu_ml"), 0.0)
    if son.get("format") == "OD600":
        latest_od: float | None = _safe_float(son.get("raw_value"), 0.0)
    else:
        latest_od = (latest_cfu / od_factor) if od_factor > 0.0 else None
    total_vol = toplam_hacim_ml(yeni)
    total_cells = latest_cfu * total_vol

    pozitif_olcum = [
        r for r in sirali
        if not r.get("is_estimated") and _safe_float(r.get("normalized_cfu_ml"), 0.0) > 0.0
    ]
    adaylar = pozitif_olcum if len(pozitif_olcum) >= 2 else [
        r for r in sirali if _safe_float(r.get("normalized_cfu_ml"), 0.0) > 0.0
    ]

    mu: float | None = None
    doubling_min: float | None = None
    if len(adaylar) >= 2:
        p2 = adaylar[-1]
        for p1 in reversed(adaylar[:-1]):
            dt = _safe_float(p2.get("elapsed_hours"), 0.0) - _safe_float(p1.get("elapsed_hours"), 0.0)
            if dt <= _EPS:
                dt = (int(p2.get("timestamp") or 0) - int(p1.get("timestamp") or 0)) / 3_600_000.0
            if dt > _EPS:
                n1 = float(p1["normalized_cfu_ml"])
                n2 = float(p2["normalized_cfu_ml"])
                mu_val = math.log(n2 / n1) / dt
                if math.isfinite(mu_val):
                    mu = round(mu_val, 4)
                    if mu_val > _EPS:
                        td = (math.log(2.0) / mu_val) * 60.0
                        if math.isfinite(td):
                            doubling_min = round(td, 2)
                break

    return {
        "mu_per_hour": mu,
        "doubling_time_min": doubling_min,
        "latest_cfu_ml": latest_cfu,
        "latest_od600": round(latest_od, 4) if latest_od is not None else None,
        "total_cells": total_cells,
    }
