"""Lab Defteri tarih ayrıştırma, normalleştirme ve kronolojik sıralama yardımcıları."""

from __future__ import annotations

import re
from datetime import datetime
from typing import Optional

KANONIK_TARIH_BICIMI = "%d.%m.%Y %H:%M:%S"

_DESTEKLENEN_BICIMLER = (
    "%Y-%m-%d %H:%M:%S",
    "%Y-%m-%d %H:%M",
    "%Y-%m-%dT%H:%M:%S",
    "%Y-%m-%dT%H:%M",
    "%Y-%m-%d",
    "%d.%m.%Y %H:%M:%S",
    "%d.%m.%Y %H:%M",
    "%d.%m.%Y",
    "%d/%m/%Y %H:%M:%S",
    "%d/%m/%Y %H:%M",
    "%d/%m/%Y",
)

_KESIR_RE = re.compile(r"(\d{2}:\d{2}:\d{2})\.\d+")
_TZ_RE = re.compile(r"(Z|[+-]\d{2}:?\d{2})$", re.IGNORECASE)


def parse_lab_tarih(metin: str) -> Optional[datetime]:
    """Desteklenen masaüstü/mobil/ISO tarih metinlerini datetime nesnesine dönüştürür."""
    if not metin or not isinstance(metin, str):
        return None
    ham = metin.strip()
    if not ham:
        return None

    temiz = _TZ_RE.sub("", ham).strip()
    temiz = _KESIR_RE.sub(r"\1", temiz).strip()

    for bicim in _DESTEKLENEN_BICIMLER:
        try:
            return datetime.strptime(temiz, bicim)
        except ValueError:
            continue
    return None


def normalize_lab_tarih(metin: str) -> str:
    """Tarih metnini kanonik '%d.%m.%Y %H:%M:%S' biçimine çevirir; çözülemezse strip edilmiş halini döner."""
    if not metin or not isinstance(metin, str):
        return "" if metin is None else str(metin).strip()
    ham = metin.strip()
    dt = parse_lab_tarih(ham)
    if dt is not None:
        return dt.strftime(KANONIK_TARIH_BICIMI)
    return ham


def lab_defteri_sirala_ve_duzelt(notlar: list) -> bool:
    """Lab defteri notlarının tarih/timestamp alanlarını kanonik biçime çeker ve kronolojik sıralar.

    Herhangi bir tarih/timestamp alanı güncellendiyse veya liste sırası değiştiyse True döner.
    """
    if not isinstance(notlar, list) or not notlar:
        return False

    degisti = False
    for not_kaydi in notlar:
        if not isinstance(not_kaydi, dict):
            continue
        ham_tarih = not_kaydi.get("tarih")
        ham_ts = not_kaydi.get("timestamp")
        kaynak = ham_tarih if (isinstance(ham_tarih, str) and ham_tarih.strip()) else ham_ts
        if not isinstance(kaynak, str):
            kaynak = "" if kaynak is None else str(kaynak)
        if not kaynak.strip():
            continue

        norm = normalize_lab_tarih(kaynak)
        if not_kaydi.get("tarih") != norm:
            not_kaydi["tarih"] = norm
            degisti = True
        if "timestamp" in not_kaydi and not_kaydi.get("timestamp") != norm:
            not_kaydi["timestamp"] = norm
            degisti = True

    onceki_sira = [id(item) for item in notlar]

    def _sirala_anahtari(item) -> datetime:
        if not isinstance(item, dict):
            return datetime.min
        t_str = item.get("tarih") or item.get("timestamp") or ""
        return parse_lab_tarih(t_str) or datetime.min

    sirali = sorted(notlar, key=_sirala_anahtari)
    if [id(item) for item in sirali] != onceki_sira:
        notlar[:] = sirali
        degisti = True

    return degisti
