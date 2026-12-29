"""Deterministik günlük özet (briefing) motoru ve önceliklendirme."""

from __future__ import annotations

from dataclasses import asdict, dataclass
import time
from typing import Any, Protocol, runtime_checkable

_SAAT_MS = 3_600_000
_GUN_MS = 24 * _SAAT_MS

_ACILIYET_ESIKLERI: tuple[tuple[int, float], ...] = (
    (0, 1.0),
    (24 * _SAAT_MS, 0.85),
    (72 * _SAAT_MS, 0.65),
    (7 * _GUN_MS, 0.40),
    (30 * _GUN_MS, 0.20),
)


@dataclass
class BriefingItem:
    """Özet akışında gösterilecek tekil bildirim/öğe kaydı."""

    id: str
    kaynak: str
    baslik: str
    aciklama: str
    neden: str
    ciddiyet: float
    hedef_zaman_ms: int | None
    sabitlenmis: bool = False
    etiket: str = ""
    eylem_rotasi: str = ""


@runtime_checkable
class BriefingProvider(Protocol):
    """Özet öğeleri üreten kaynak protokolü."""

    def items(self, now_ms: int | None = None) -> list[BriefingItem]:
        """Belirtilen zaman için özet öğelerini döner."""
        ...


def aciliyet_puani(hedef_zaman_ms: int | None, now_ms: int) -> float:
    """Hedef zamana kalan süreye göre deterministik aciliyet puanı döner."""
    if hedef_zaman_ms is None:
        return 0.10

    fark_ms = int(hedef_zaman_ms) - int(now_ms)
    if fark_ms <= 0:
        return 1.0

    for esik_ms, puan in _ACILIYET_ESIKLERI[1:]:
        if fark_ms < esik_ms:
            return puan
    return 0.10


def oncelik_hesapla(item: BriefingItem, now_ms: int) -> float:
    """Öğe ciddiyeti, aciliyet puanı ve sabitleme durumuna göre öncelik hesaplar."""
    taban = float(item.ciddiyet) * aciliyet_puani(item.hedef_zaman_ms, now_ms)
    bonus = 0.5 if item.sabitlenmis else 0.0
    return taban + bonus


class BriefingEngine:
    """Kayıtlı kaynaklardan özet öğelerini toplayıp sıralayan motor."""

    def __init__(self) -> None:
        """Boş bir özet motoru başlatır."""
        self._providers: list[BriefingProvider] = []

    def register(self, provider: BriefingProvider) -> None:
        """Yeni bir özet kaynağı kaydeder."""
        self._providers.append(provider)

    def collect(self, now_ms: int | None = None) -> list[dict[str, Any]]:
        """Tüm kaynaklardan öğeleri toplar, puanlar ve deterministik sıralar."""
        etkin_now = int(now_ms) if now_ms is not None else (time.time_ns() // 1_000_000)
        sonuclar: list[dict[str, Any]] = []

        for provider in self._providers:
            for oge in provider.items(now_ms=etkin_now):
                veri = asdict(oge)
                veri["puan"] = oncelik_hesapla(oge, etkin_now)
                sonuclar.append(veri)

        sonuclar.sort(key=lambda x: (-float(x["puan"]), str(x["id"])))
        return sonuclar
