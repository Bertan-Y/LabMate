# -*- coding: utf-8 -*-
"""Deney düzeneklerini (şişeler, tüpler, plateler, petriler, erlenler) tek biçime çözen yardımcı.

Hem masaüstü ``deney["duzenekler"]`` yapısını hem de mobil/Drive kaynaklı
``deney["setup_ids"]`` + ``dosyalar[*]["experiment_setup"]`` yapısını
orijinal nesneleri mutasyona uğratmadan birleştirir.
"""
from __future__ import annotations

from typing import Any


_DUZENEK_KEYS = ("siseler", "tupler", "plateler", "petriler", "erlenler")


def _hedef_kategori(setup_type: Any) -> str | None:
    st = str(setup_type or "").strip().upper()
    if not st:
        return None
    if "PETRI" in st:
        return "petriler"
    if "ERLEN" in st:
        return "erlenler"
    if "MICROPLATE" in st or st.startswith("PLATE") or "PLATE" in st:
        return "plateler"
    if "TUBERACK" in st or "TUBE" in st or "TUP" in st:
        return "tupler"
    if "BOTTLE" in st or "SISE" in st or "FLACON" in st or "FLASK" in st:
        return "siseler"
    return None


def _item_id(item: Any) -> str:
    if isinstance(item, dict):
        return str(item.get("id") or "").strip()
    return ""


def _ekle_dedup(hedef: list[Any], seen: set[str], item: Any) -> None:
    item_id = _item_id(item)
    if item_id and item_id in seen:
        return
    hedef.append(dict(item) if isinstance(item, dict) else item)
    if item_id:
        seen.add(item_id)


def _setup_ogesini_ekle(
    sonuc: dict[str, list[Any]],
    seen_map: dict[str, set[str]],
    raw: dict[str, Any],
    fallback_id: str = "",
    fallback_ad: str = "",
) -> None:
    if not isinstance(raw, dict):
        return

    kategori = _hedef_kategori(raw.get("setup_type") or raw.get("type") or raw.get("tip"))
    if not kategori:
        # Eğer açık setup_type yoksa petri/erlen/wells/format ipuçlarına bak
        if isinstance(raw.get("petri_setup"), dict) or isinstance(raw.get("petri_dishes"), list) or isinstance(raw.get("petris"), list):
            kategori = "petriler"
        elif isinstance(raw.get("erlen_setup"), dict) or isinstance(raw.get("erlens"), list) or isinstance(raw.get("erlen_flasks"), list):
            kategori = "erlenler"
        elif "wells" in raw or "format" in raw:
            kategori = "plateler"
        else:
            return

    if kategori == "petriler":
        petri_list: list[Any] | None = None
        petri_setup = raw.get("petri_setup")
        if isinstance(petri_setup, dict):
            dishes = petri_setup.get("petri_dishes")
            if isinstance(dishes, list):
                petri_list = dishes
            elif isinstance(petri_setup.get("petris"), list):
                petri_list = petri_setup["petris"]
        if petri_list is None:
            if isinstance(raw.get("petri_dishes"), list):
                petri_list = raw["petri_dishes"]
            elif isinstance(raw.get("petris"), list):
                petri_list = raw["petris"]

        if petri_list is not None:
            for dish in petri_list:
                if not isinstance(dish, dict):
                    continue
                kopya = dict(dish)
                if not kopya.get("ad") and kopya.get("name"):
                    kopya["ad"] = kopya["name"]
                _ekle_dedup(sonuc["petriler"], seen_map["petriler"], kopya)
            return

    if kategori == "erlenler":
        erlen_list: list[Any] | None = None
        erlen_setup = raw.get("erlen_setup")
        if isinstance(erlen_setup, dict):
            flasks = erlen_setup.get("erlens")
            if isinstance(flasks, list):
                erlen_list = flasks
            elif isinstance(erlen_setup.get("erlen_flasks"), list):
                erlen_list = erlen_setup["erlen_flasks"]
        if erlen_list is None:
            if isinstance(raw.get("erlens"), list):
                erlen_list = raw["erlens"]
            elif isinstance(raw.get("erlen_flasks"), list):
                erlen_list = raw["erlen_flasks"]

        if erlen_list is not None:
            for flask in erlen_list:
                if not isinstance(flask, dict):
                    continue
                kopya = dict(flask)
                if not kopya.get("ad") and (kopya.get("label") or kopya.get("name")):
                    kopya["ad"] = kopya.get("label") or kopya.get("name")
                _ekle_dedup(sonuc["erlenler"], seen_map["erlenler"], kopya)
            return

    kopya = dict(raw)
    if not str(kopya.get("id") or "").strip() and fallback_id:
        kopya["id"] = fallback_id
    if not kopya.get("ad"):
        ad = kopya.get("label") or kopya.get("name") or fallback_ad
        if ad:
            kopya["ad"] = ad
    _ekle_dedup(sonuc[kategori], seen_map[kategori], kopya)


def normalize_duzenekler(deney: dict[str, Any] | None, dosyalar: list[dict[str, Any]] | None = None) -> dict[str, list[Any]]:
    """Deneyin düzeneklerini her zaman 5 anahtarlı yeni bir dict olarak döndürür.

    Dönen anahtarlar: ``siseler``, ``tupler``, ``plateler``, ``petriler``, ``erlenler``.
    Orijinal ``deney`` ve ``dosyalar`` nesneleri mutasyona uğratılmaz.
    """
    sonuc: dict[str, list[Any]] = {k: [] for k in _DUZENEK_KEYS}
    seen_map: dict[str, set[str]] = {k: set() for k in _DUZENEK_KEYS}

    if not isinstance(deney, dict):
        return sonuc

    mevcut = deney.get("duzenekler")
    if isinstance(mevcut, dict):
        for k in _DUZENEK_KEYS:
            raw_list = mevcut.get(k)
            if isinstance(raw_list, list):
                for item in raw_list:
                    _ekle_dedup(sonuc[k], seen_map[k], item)

    setup_ids_raw = deney.get("setup_ids")
    if not setup_ids_raw or not isinstance(dosyalar, list):
        return sonuc

    if isinstance(setup_ids_raw, (list, tuple, set)):
        setup_ids = {str(sid).strip() for sid in setup_ids_raw if sid is not None and str(sid).strip()}
    else:
        return sonuc

    if not setup_ids:
        return sonuc

    for dosya in dosyalar:
        if not isinstance(dosya, dict):
            continue
        dosya_id = str(dosya.get("id") or "").strip()
        if not dosya_id or dosya_id not in setup_ids:
            continue
        exp_setup = dosya.get("experiment_setup")
        if not isinstance(exp_setup, dict):
            continue

        dosya_ad = str(dosya.get("ad") or dosya.get("name") or exp_setup.get("ad") or exp_setup.get("name") or "")

        setups = exp_setup.get("setups")
        if isinstance(setups, list):
            for s in setups:
                if isinstance(s, dict):
                    _setup_ogesini_ekle(sonuc, seen_map, s, fallback_ad=dosya_ad)

        if (
            exp_setup.get("setup_type")
            or exp_setup.get("type")
            or isinstance(exp_setup.get("petri_setup"), dict)
            or isinstance(exp_setup.get("petri_dishes"), list)
            or isinstance(exp_setup.get("petris"), list)
            or isinstance(exp_setup.get("erlen_setup"), dict)
            or isinstance(exp_setup.get("erlens"), list)
            or isinstance(exp_setup.get("erlen_flasks"), list)
        ):
            _setup_ogesini_ekle(sonuc, seen_map, exp_setup, fallback_id=dosya_id, fallback_ad=dosya_ad)

    return sonuc
