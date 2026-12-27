"""LabMate Desktop Petri düzeneği saf iş mantığı ve geometri modülü.

Android tarafındaki `PetriMantik.kt`, `PetriGeometri.kt` ve `Models.kt` içindeki
Petri sabitleri ile birebir uyumlu dict tabanlı Python karşılığıdır.
"""

from __future__ import annotations

import copy
import math
import re
import time
import uuid
from typing import Any

# ---------------------------------------------------------------------------
# Sabitler ve Türkçe Başlıklar
# ---------------------------------------------------------------------------

PETRI_CAP_MM: float = 90.0
PETRI_YARICAP_MM: float = 45.0
KENAR_GUVENLIK_PAYI_MM: float = 3.5
STANDART_DISK_CAP_MM: float = 6.0

INOCULATION_TYPES: tuple[str, ...] = (
    "SPREAD",
    "STREAK",
    "SPLASH",
    "DENSE_LAWN",
    "POUR",
    "SPOT",
    "STAB",
    "WELL_DIFFUSION",
    "OTHER",
)

_INOCULATION_TITLES: dict[str, str] = {
    "SPREAD": "Yayma Ekim",
    "STREAK": "Azaltma Ekim",
    "SPLASH": "Sıçratma Ekim",
    "DENSE_LAWN": "Sık Ekim",
    "POUR": "Dökme Ekim",
    "SPOT": "Damlatma / Spot Ekim",
    "STAB": "Delme Ekim",
    "WELL_DIFFUSION": "Kuyucuk Difüzyon (MİK/MBK)",
    "OTHER": "Diğer",
}

INCUBATION_STATUSES: tuple[str, ...] = (
    "PREPARED",
    "INCUBATING",
    "PAUSED",
    "COMPLETED",
    "SUBCULTURED",
    "CRYO_ARCHIVED",
    "CONTAMINATED",
)

_STATUS_TITLES: dict[str, str] = {
    "PREPARED": "Hazırlandı",
    "INCUBATING": "İnkübasyonda",
    "PAUSED": "Duraklatıldı",
    "COMPLETED": "Tamamlandı",
    "SUBCULTURED": "Pasajlandı",
    "CRYO_ARCHIVED": "Cryo Stoğa Alındı",
    "CONTAMINATED": "Kontamine",
}

_SONRAKI_KOD_RE = re.compile(r"(\d+)$")


def inoculation_title(tip: str) -> str:
    """Ekim tipi kodu için Türkçe başlığı döndürür; bilinmeyenler 'Diğer' olur."""
    return _INOCULATION_TITLES.get(tip, _INOCULATION_TITLES["OTHER"])


def status_title(durum: str) -> str:
    """İnkübasyon durumu kodu için Türkçe başlığı döndürür; bilinmeyen ham döner."""
    return _STATUS_TITLES.get(durum, durum)


# ---------------------------------------------------------------------------
# Yardımcı Biçimlendirme & Üreticiler
# ---------------------------------------------------------------------------


def _now_ms(now_ms: int | None) -> int:
    return int(time.time() * 1000) if now_ms is None else int(now_ms)


def _sayi_metni(deger: float) -> str:
    tam = int(deger)
    return str(tam) if deger == float(tam) else str(deger)


def yeni_kuyucuk_dict(
    well_code: str = "K1",
    substance_name: str = "",
    concentration: str = "",
    volume_ul: float | None = 50.0,
    well_diameter_mm: float = 6.0,
    test_purpose: str = "MİK",
    zone_diameter_mm: float | None = None,
    growth_observed: bool | None = None,
    notes: str = "",
    logged_to_notebook: bool = False,
    well_id: str | None = None,
) -> dict[str, Any]:
    """Yeni bir MİK/MBK agar kuyucuğu sözlüğü oluşturur."""
    return {
        "id": well_id or str(uuid.uuid4()),
        "well_code": well_code,
        "substance_name": substance_name,
        "concentration": concentration,
        "volume_ul": volume_ul,
        "well_diameter_mm": float(well_diameter_mm),
        "test_purpose": test_purpose,
        "zone_diameter_mm": zone_diameter_mm,
        "growth_observed": growth_observed,
        "notes": notes,
        "logged_to_notebook": logged_to_notebook,
    }


def yeni_disk_dict(
    disc_code: str = "D1",
    antibiotic_name: str = "",
    dose: str = "",
    disc_diameter_mm: float = STANDART_DISK_CAP_MM,
    zone_diameter_mm: float | None = None,
    interpretation: str | None = None,
    notes: str = "",
    logged_to_notebook: bool = False,
    disc_id: str | None = None,
) -> dict[str, Any]:
    """Yeni bir antibiyotik diski sözlüğü oluşturur."""
    return {
        "id": disc_id or str(uuid.uuid4()),
        "disc_code": disc_code,
        "antibiotic_name": antibiotic_name,
        "dose": dose,
        "disc_diameter_mm": float(disc_diameter_mm),
        "zone_diameter_mm": zone_diameter_mm,
        "interpretation": interpretation,
        "notes": notes,
        "logged_to_notebook": logged_to_notebook,
    }


def yeni_petri_dict(
    code: str = "P1",
    label: str = "",
    inoculation_type: str = "STREAK",
    sample_id: str | None = None,
    sample_name: str = "",
    media_name: str = "",
    media_inventory_id: str | None = None,
    incubation_temp_c: float | None = 37.0,
    incubation_condition: str = "Aerobik",
    target_duration_hours: int = 24,
    incubation_start_millis: int | None = None,
    incubation_end_millis: int | None = None,
    paused_elapsed_millis: int = 0,
    target_notification_sent: bool = False,
    status: str = "PREPARED",
    agar_wells: list[dict[str, Any]] | None = None,
    antibiotic_discs: list[dict[str, Any]] | None = None,
    passage_number: int = 1,
    parent_ref: dict[str, Any] | None = None,
    child_refs: list[dict[str, Any]] | None = None,
    cryo_sample_ids: list[str] | None = None,
    colony_count: int | None = None,
    stab_count: int = 1,
    morphology_notes: str = "",
    entries: list[dict[str, Any]] | None = None,
    petri_id: str | None = None,
) -> dict[str, Any]:
    """Android `PetriDish` `@SerializedName` şemasıyla uyumlu yeni petri sözlüğü üretir."""
    return {
        "id": petri_id or str(uuid.uuid4()),
        "code": code,
        "label": label,
        "inoculation_type": inoculation_type,
        "sample_id": sample_id,
        "sample_name": sample_name,
        "media_name": media_name,
        "media_inventory_id": media_inventory_id,
        "incubation_temp_c": incubation_temp_c,
        "incubation_condition": incubation_condition,
        "target_duration_hours": int(target_duration_hours),
        "incubation_start_millis": incubation_start_millis,
        "incubation_end_millis": incubation_end_millis,
        "paused_elapsed_millis": int(paused_elapsed_millis),
        "target_notification_sent": target_notification_sent,
        "status": status,
        "agar_wells": list(agar_wells) if agar_wells is not None else [],
        "antibiotic_discs": list(antibiotic_discs) if antibiotic_discs is not None else [],
        "passage_number": int(passage_number),
        "parent_ref": copy.deepcopy(parent_ref) if parent_ref is not None else None,
        "child_refs": list(child_refs) if child_refs is not None else [],
        "cryo_sample_ids": list(cryo_sample_ids) if cryo_sample_ids is not None else [],
        "colony_count": colony_count,
        "stab_count": int(stab_count),
        "morphology_notes": morphology_notes,
        "entries": list(entries) if entries is not None else [],
    }


def _petri_lineage_ref(
    petri: dict[str, Any],
    baglam: dict[str, Any] | None = None,
    now_ms: int | None = None,
) -> dict[str, Any]:
    ctx = baglam or {}
    return {
        "petri_id": petri.get("id", ""),
        "petri_code": petri.get("code", ""),
        "setup_file_id": ctx.get("setup_file_id", ""),
        "setup_name": ctx.get("setup_name", ""),
        "experiment_id": ctx.get("experiment_id", ""),
        "experiment_title": ctx.get("experiment_title", ""),
        "passage_number": int(petri.get("passage_number") or 1),
        "timestamp": _now_ms(now_ms),
    }


# ---------------------------------------------------------------------------
# İnkübasyon & Büyüme Hesaplamaları
# ---------------------------------------------------------------------------


def hesapla_petri_inkubasyon_durumu(
    petri: dict[str, Any],
    now_ms: int | None = None,
) -> dict[str, Any]:
    """Petri için bağımsız geçen inkübasyon süresini ve hedef durumunu hesaplar."""
    su_an = _now_ms(now_ms)
    status = petri.get("status", "PREPARED")
    baslangic = petri.get("incubation_start_millis")
    paused_elapsed = max(0, int(petri.get("paused_elapsed_millis") or 0))

    if status == "INCUBATING" and baslangic is not None:
        gecen_millis = max(0, su_an - int(baslangic)) + paused_elapsed
    else:
        gecen_millis = paused_elapsed

    dakika_toplam = gecen_millis // 60_000
    saat = dakika_toplam // 60
    dakika_kismi = dakika_toplam % 60

    raw_hedef = petri.get("target_duration_hours")
    hedef_saat = int(raw_hedef) if raw_hedef is not None else 24
    hedef_doldu = hedef_saat > 0 and gecen_millis >= hedef_saat * 3_600_000

    taban_metin = (
        f"{saat} sa {dakika_kismi} dk geçti" if saat > 0 else f"{dakika_kismi} dk geçti"
    )
    formatted_elapsed = (
        f"{taban_metin} (Hedef {hedef_saat} sa doldu)" if hedef_doldu else taban_metin
    )

    if hedef_saat <= 0:
        progress = 1.0 if gecen_millis > 0 else 0.0
    else:
        progress = min(1.0, max(0.0, gecen_millis / (hedef_saat * 3_600_000.0)))

    return {
        "petri_id": petri.get("id", ""),
        "status": status,
        "elapsed_millis": gecen_millis,
        "elapsed_hours": saat,
        "elapsed_minutes": dakika_toplam,
        "formatted_elapsed": formatted_elapsed,
        "target_duration_hours": hedef_saat,
        "is_target_reached": hedef_doldu,
        "progress": progress,
    }


def buyume_seviyesi(petri: dict[str, Any], now_ms: int | None = None) -> float:
    """Petrinin durum ve geçen süresine göre 0.0..1.0 arası büyüme seviyesini döndürür."""
    status = petri.get("status", "PREPARED")
    if status == "PREPARED":
        return 0.0
    if status in ("COMPLETED", "SUBCULTURED", "CRYO_ARCHIVED", "CONTAMINATED"):
        return 1.0

    raw_hedef = petri.get("target_duration_hours")
    hedef_saat = max(1, int(raw_hedef) if raw_hedef is not None else 24)
    target_millis = hedef_saat * 3_600_000.0
    paused_elapsed = max(0, int(petri.get("paused_elapsed_millis") or 0))

    if status == "INCUBATING":
        start = petri.get("incubation_start_millis")
        if start is None:
            return 0.1
        elapsed = max(0, _now_ms(now_ms) - int(start)) + paused_elapsed
        return min(1.0, max(0.10, elapsed / target_millis))

    if status == "PAUSED":
        return min(1.0, max(0.05, paused_elapsed / target_millis))

    return 0.5


# ---------------------------------------------------------------------------
# Kodlama, Başlangıç Üretimi, Pasaj & Cryo
# ---------------------------------------------------------------------------


def sonraki_petri_kodu(mevcut: list[dict[str, Any]]) -> str:
    """Mevcut listede bulunmayan bir sonraki petri kodunu üretir (`P1`, `P2`, ...)."""
    numaralar: list[int] = []
    kullanilan: set[str] = set()
    for petri in mevcut:
        kod = str(petri.get("code", ""))
        kullanilan.add(kod)
        eslesme = _SONRAKI_KOD_RE.search(kod.strip())
        if eslesme:
            numaralar.append(int(eslesme.group(1)))

    aday = (max(numaralar) if numaralar else 0) + 1
    while f"P{aday}" in kullanilan:
        aday += 1
    return f"P{aday}"


def olustur_baslangic_petrileri(
    adet: int,
    inoculation_type: str,
    media_name: str,
    temp_c: float | None,
    condition: str,
    target_hours: int,
    ornek: dict[str, Any] | None = None,
) -> list[dict[str, Any]]:
    """Verilen adet kadar başlangıç petrisi (`P1`..`Pn`) üretir."""
    sayi = max(0, int(adet))
    if sayi == 0:
        return []

    cryo_kaynak = ornek is not None and (
        bool(ornek.get("is_cryo")) or ornek.get("passage_number") is not None
    )
    yeni_pasaj = (int(ornek.get("passage_number") or 0) + 1) if cryo_kaynak else 1
    parent_ref = ornek.get("source_petri_ref") if cryo_kaynak else None
    sample_id = ornek.get("id") if ornek is not None else None
    sample_name = (ornek.get("description") or ornek.get("ad") or "") if ornek else ""

    return [
        yeni_petri_dict(
            code=f"P{i}",
            inoculation_type=inoculation_type,
            sample_id=sample_id,
            sample_name=sample_name,
            media_name=media_name,
            incubation_temp_c=temp_c,
            incubation_condition=condition,
            target_duration_hours=target_hours,
            passage_number=yeni_pasaj,
            parent_ref=parent_ref,
        )
        for i in range(1, sayi + 1)
    ]


def hazirla_petri_pasaj(
    kaynak: dict[str, Any],
    hedef_kod: str,
    yeni_ekim_tipi: str,
    yeni_besiyeri: str,
    hedef_baglam: dict[str, Any] | None = None,
    mevcut_baglam: dict[str, Any] | None = None,
    now_ms: int | None = None,
    yeni_sicaklik_c: float | None = None,
    yeni_kosul: str | None = None,
    yeni_hedef_saat: int | None = None,
    yeni_etiket: str = "",
) -> tuple[dict[str, Any], dict[str, Any], str]:
    """Kaynak petriden yeni pasaj petrisi üretir ve çift yönlü lineage bağı kurar."""
    zaman = _now_ms(now_ms)
    hedef_ctx = hedef_baglam or {}
    kaynak_ctx = mevcut_baglam if mevcut_baglam is not None else hedef_ctx

    kaynak_pasaj = int(kaynak.get("passage_number") or 1)
    yeni_pasaj = kaynak_pasaj + 1
    kaynak_ref = _petri_lineage_ref(kaynak, kaynak_ctx, zaman)

    sicaklik = (
        yeni_sicaklik_c
        if yeni_sicaklik_c is not None
        else kaynak.get("incubation_temp_c")
    )
    kosul = (
        yeni_kosul
        if yeni_kosul is not None
        else str(kaynak.get("incubation_condition") or "Aerobik")
    )
    hedef_saat = (
        int(yeni_hedef_saat)
        if yeni_hedef_saat is not None
        else int(kaynak.get("target_duration_hours") or 24)
    )

    yeni_petri = yeni_petri_dict(
        code=hedef_kod,
        label=yeni_etiket,
        inoculation_type=yeni_ekim_tipi,
        sample_id=kaynak.get("sample_id"),
        sample_name=str(kaynak.get("sample_name") or ""),
        media_name=yeni_besiyeri,
        media_inventory_id=kaynak.get("media_inventory_id"),
        incubation_temp_c=sicaklik,
        incubation_condition=kosul,
        target_duration_hours=hedef_saat,
        passage_number=yeni_pasaj,
        parent_ref=kaynak_ref,
    )

    yeni_ref = _petri_lineage_ref(yeni_petri, hedef_ctx, zaman)
    guncel_kaynak = copy.deepcopy(kaynak)
    guncel_kaynak.setdefault("child_refs", []).append(yeni_ref)

    kaynak_kod = str(kaynak.get("code") or "")
    kaynak_etiket = str(kaynak.get("label") or "").strip() or kaynak_kod
    ekim_baslik = inoculation_title(yeni_ekim_tipi)
    besiyeri_metin = yeni_besiyeri.strip() or "belirtilmeyen"
    sicaklik_metin = (
        f"{_sayi_metni(float(sicaklik))} °C"
        if sicaklik is not None
        else "sıcaklık belirtilmemiş"
    )
    kosul_metin = kosul.strip() or "koşul belirtilmemiş"
    hedef_ad = (
        str(hedef_ctx.get("setup_name") or "").strip()
        or str(hedef_ctx.get("experiment_title") or "").strip()
    )
    hedef_bilgi = f" → {hedef_ad}" if hedef_ad else ""

    defter_metni = (
        f"📋 [Petri {kaynak_kod} - Pasaj #{kaynak_pasaj}] "
        f"{kaynak_etiket} kaynağından yeni petri pasajlandı{hedef_bilgi}: "
        f"{yeni_petri['code']} (Pasaj #{yeni_pasaj}) · {ekim_baslik} · "
        f"{besiyeri_metin} besiyeri · {sicaklik_metin}, {kosul_metin} "
        f"koşullarında {hedef_saat} sa hedef inkübasyon."
    )
    return yeni_petri, guncel_kaynak, defter_metni


def olustur_petri_cryo_sample(
    petri: dict[str, Any],
    kod: str,
    baglam: dict[str, Any] | None = None,
    lokasyon: str = "",
    notlar: str = "",
    now_ms: int | None = None,
    description: str = "",
    cryoprotectant: str = "%15 Gliserol",
    vial_count: int = 1,
    storage_environment: str = "-80 °C",
) -> tuple[dict[str, Any], str]:
    """Kaynak petriden cryo stok örneği ve deney defteri adımı üretir."""
    zaman = _now_ms(now_ms)
    ctx = baglam or {}
    ref = _petri_lineage_ref(petri, ctx, zaman)
    pasaj = int(petri.get("passage_number") or 1)
    vial = max(0, int(vial_count))
    aciklama = description or str(petri.get("sample_name") or petri.get("label") or kod)

    sample_dict: dict[str, Any] = {
        "id": str(uuid.uuid4()),
        "description": aciklama,
        "sample_code": kod,
        "location": lokasyon,
        "storage_environment": storage_environment,
        "type": "Cryo",
        "amount": float(vial),
        "initial_amount": float(vial),
        "current_amount": float(vial),
        "unit": "vial",
        "process_note": notlar,
        "is_cryo": True,
        "cryoprotectant": cryoprotectant,
        "vial_count": vial,
        "passage_number": pasaj,
        "source_petri_ref": ref,
    }

    ornek_metin = aciklama.strip() or kod
    kriyo_metin = cryoprotectant.strip() or "kriyoprotektan belirtilmemiş"
    ortam_metin = storage_environment.strip() or "saklama ortamı belirtilmemiş"
    konum_metin = f" ({lokasyon.strip()})" if lokasyon.strip() else ""
    hedef_ad = (
        str(ctx.get("setup_name") or "").strip()
        or str(ctx.get("experiment_title") or "").strip()
    )
    hedef_bilgi = f" [{hedef_ad}]" if hedef_ad else ""

    defter_metni = (
        f"📋 [Petri {petri.get('code', '')} - Pasaj #{pasaj}]{hedef_bilgi} "
        f"{ornek_metin} petrisinden cryo stok üretildi: {kod} kodlu {vial} vial, "
        f"{kriyo_metin} kriyoprotektan ile {ortam_metin}{konum_metin} koşullarında saklanacak."
    )
    return sample_dict, defter_metni


# ---------------------------------------------------------------------------
# Geometri & Zon Yorumlama
# ---------------------------------------------------------------------------


def mm_to_px(mm: float, agar_radius_px: float) -> float:
    """Milimetre değerini verilen agar yarıçapı pikseline ölçekler."""
    if agar_radius_px <= 0.0:
        return 0.0
    return (float(mm) / PETRI_YARICAP_MM) * float(agar_radius_px)


def yerlesim_hesapla(
    agar_wells: list[dict[str, Any]],
    antibiotic_discs: list[dict[str, Any]],
) -> list[dict[str, Any]]:
    """90 mm petri üzerinde kuyucuk ve diskler için çakışmasız (x_mm, y_mm) hesaplar."""
    toplam: list[dict[str, Any]] = []
    for w in agar_wells:
        toplam.append(
            {
                "id": w.get("id", ""),
                "code": w.get("well_code") or w.get("code") or "K1",
                "diameter_mm": float(w.get("well_diameter_mm") or 6.0),
                "zone_mm": (
                    float(w["zone_diameter_mm"])
                    if w.get("zone_diameter_mm") is not None
                    else None
                ),
                "is_well": True,
            }
        )
    for d in antibiotic_discs:
        toplam.append(
            {
                "id": d.get("id", ""),
                "code": d.get("disc_code") or d.get("code") or "D1",
                "diameter_mm": float(d.get("disc_diameter_mm") or STANDART_DISK_CAP_MM),
                "zone_mm": (
                    float(d["zone_diameter_mm"])
                    if d.get("zone_diameter_mm") is not None
                    else None
                ),
                "is_well": False,
            }
        )

    adet = len(toplam)
    if adet == 0:
        return []

    sonuclar: list[dict[str, Any]] = []

    if adet == 1:
        item = dict(toplam[0])
        item["x_mm"] = 0.0
        item["y_mm"] = 0.0
        sonuclar.append(item)
        return sonuclar

    if adet <= 6:
        halka_yaricap = 24.5
        for i, raw in enumerate(toplam):
            aci = -math.pi / 2.0 + (2.0 * math.pi * i / adet)
            item = dict(raw)
            item["x_mm"] = math.cos(aci) * halka_yaricap
            item["y_mm"] = math.sin(aci) * halka_yaricap
            sonuclar.append(item)
        return sonuclar

    ic_halka_adet = 1 if adet <= 8 else (2 if adet <= 10 else 3)
    dis_halka_adet = adet - ic_halka_adet
    dis_yaricap = 28.5
    ic_yaricap = 0.0 if ic_halka_adet == 1 else 11.5

    for i in range(dis_halka_adet):
        aci = -math.pi / 2.0 + (2.0 * math.pi * i / dis_halka_adet)
        item = dict(toplam[i])
        item["x_mm"] = math.cos(aci) * dis_yaricap
        item["y_mm"] = math.sin(aci) * dis_yaricap
        sonuclar.append(item)

    for i in range(ic_halka_adet):
        item = dict(toplam[dis_halka_adet + i])
        if ic_halka_adet == 1:
            item["x_mm"] = 0.0
            item["y_mm"] = 0.0
        else:
            aci = -math.pi / 2.0 + (2.0 * math.pi * i / ic_halka_adet)
            item["x_mm"] = math.cos(aci) * ic_yaricap
            item["y_mm"] = math.sin(aci) * ic_yaricap
        sonuclar.append(item)

    return sonuclar


def yorumla_zon(
    zone_mm: float | None,
    interpretation: str | None = None,
) -> str | None:
    """Mevcut yorum varsa korur; yoksa zon çapına (mm) göre S/I/R döndürür."""
    if interpretation is not None and str(interpretation).strip():
        return str(interpretation).strip()
    if zone_mm is None:
        return None
    cap = float(zone_mm)
    if cap >= 20.0:
        return "S"
    if cap >= 14.0:
        return "I"
    return "R"
