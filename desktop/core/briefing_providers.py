"""Petri ve görev kaynakları için deterministik özet (briefing) sağlayıcıları."""

from __future__ import annotations

from datetime import datetime
import time
from typing import Any

from core.briefing import BriefingEngine, BriefingItem
from core.cihaz_store import CihazBriefingProvider
from core.envanter_store import EnvanterBriefingProvider
from core.petri_logic import hesapla_petri_inkubasyon_durumu

_IKI_SAAT_MS = 2 * 3_600_000
_YUKSEK_ONCELIKLER = frozenset(
    {"high", "yuksek", "yüksek", "kritik", "critical", "urgent", "acil", "1"}
)


def _aktif_projeler(projeler: dict[str, Any] | None) -> list[tuple[str, dict[str, Any]]]:
    """Silinmemiş ve arşivlenmemiş projeleri `(pid, proje)` listesi olarak döner."""
    if not isinstance(projeler, dict):
        return []
    sonuc: list[tuple[str, dict[str, Any]]] = []
    for pid, proje in projeler.items():
        if not isinstance(proje, dict):
            continue
        if proje.get("silindi") or proje.get("arsivlendi") or proje.get("archived"):
            continue
        sonuc.append((str(pid), proje))
    return sonuc


def _proje_petrileri(proje: dict[str, Any]) -> list[dict[str, Any]]:
    """Projedeki deney düzeneklerinden tüm petri kayıtlarını toplar."""
    sonuc: list[dict[str, Any]] = []
    deneyler = proje.get("deneyler")
    deney_listesi = (
        list(deneyler.values())
        if isinstance(deneyler, dict)
        else (deneyler if isinstance(deneyler, list) else [])
    )
    for deney in deney_listesi:
        if not isinstance(deney, dict):
            continue
        duzenekler = deney.get("duzenekler")
        if not isinstance(duzenekler, dict):
            continue
        petriler = duzenekler.get("petriler")
        if not isinstance(petriler, list):
            continue
        for petri in petriler:
            if isinstance(petri, dict):
                sonuc.append(petri)
    return sonuc


def _tarih_str_ms(deger: Any) -> int | None:
    """Tarih veya ISO zaman metnini milisaniye epoch değerine çevirir."""
    metin = str(deger or "").strip()
    if not metin:
        return None
    try:
        dt = datetime.fromisoformat(metin.replace("Z", "+00:00"))
    except ValueError:
        try:
            dt = datetime.strptime(metin[:10], "%Y-%m-%d")
        except ValueError:
            return None
    return int(dt.timestamp() * 1000)


def _yuksek_oncelik_mi(gorev: dict[str, Any]) -> bool:
    """Görevin yüksek öncelikli olarak işaretlenip işaretlenmediğini döner."""
    if gorev.get("high_priority"):
        return True
    for alan in ("priority", "oncelik"):
        deger = str(gorev.get(alan) or "").strip().casefold()
        if deger in _YUKSEK_ONCELIKLER:
            return True
    return False


class PetriBriefingProvider:
    """Aktif projelerdeki inkübasyonu bitmiş veya 2 saat içinde bitecek petrileri sunar."""

    def __init__(self, projeler: dict[str, Any] | None = None) -> None:
        """Sağlayıcıyı proje sözlüğüyle başlatır."""
        self._projeler = projeler or {}

    def items(self, now_ms: int | None = None) -> list[BriefingItem]:
        """Belirtilen zaman için petri inkübasyon özet öğelerini döner."""
        etkin_now = int(now_ms) if now_ms is not None else (time.time_ns() // 1_000_000)
        ogeler: list[BriefingItem] = []

        for pid, proje in _aktif_projeler(self._projeler):
            proje_ad = str(proje.get("ad") or pid)
            for idx, petri in enumerate(_proje_petrileri(proje)):
                if petri.get("status") != "INCUBATING":
                    continue
                durum = hesapla_petri_inkubasyon_durumu(petri, now_ms=etkin_now)
                hedef_ms = int(durum["target_duration_hours"]) * 3_600_000
                kalan_ms = hedef_ms - int(durum["elapsed_millis"])
                tamamlandi = bool(durum["is_target_reached"])

                if not tamamlandi and kalan_ms > _IKI_SAAT_MS:
                    continue

                petri_id = str(petri.get("id") or idx)
                kod = str(petri.get("code") or petri_id)
                neden = "inkubasyon_tamamlandi" if tamamlandi else "inkubasyon_yaklasiyor"
                ciddiyet = 1.0 if tamamlandi else 0.8
                if tamamlandi:
                    aciklama = f"{proje_ad} • {durum['formatted_elapsed']}"
                else:
                    kalan_dk = max(1, (kalan_ms + 59_999) // 60_000)
                    aciklama = f"{proje_ad} • Bitmesine {kalan_dk} dk kaldı"

                ogeler.append(
                    BriefingItem(
                        id=f"petri:{pid}:{petri_id}",
                        kaynak="petri",
                        baslik=kod,
                        aciklama=aciklama,
                        neden=neden,
                        ciddiyet=ciddiyet,
                        hedef_zaman_ms=etkin_now + kalan_ms,
                        etiket="Petri",
                        eylem_rotasi="deneyler",
                    )
                )
        return ogeler


class GorevBriefingProvider:
    """Aktif projelerdeki son tarihli veya yüksek öncelikli açık görevleri sunar."""

    def __init__(self, projeler: dict[str, Any] | None = None) -> None:
        """Sağlayıcıyı proje sözlüğüyle başlatır."""
        self._projeler = projeler or {}

    def items(self, now_ms: int | None = None) -> list[BriefingItem]:
        """Belirtilen zaman için görev özet öğelerini döner."""
        _ = now_ms
        ogeler: list[BriefingItem] = []

        for pid, proje in _aktif_projeler(self._projeler):
            proje_ad = str(proje.get("ad") or pid)
            todo_list = proje.get("todo_list")
            if not isinstance(todo_list, list):
                continue
            for idx, gorev in enumerate(todo_list):
                if not isinstance(gorev, dict) or gorev.get("completed"):
                    continue
                durum = str(gorev.get("task_status") or "").strip().upper()
                if durum in ("DONE", "CANCELLED"):
                    continue

                son_tarih_str = str(
                    gorev.get("due_date") or gorev.get("plan_date") or ""
                ).strip()
                yuksek = _yuksek_oncelik_mi(gorev)
                if not son_tarih_str and not yuksek:
                    continue

                nedenler: list[str] = []
                if yuksek:
                    nedenler.append("yuksek_oncelik")
                if son_tarih_str:
                    nedenler.append("son_tarih")

                gorev_id = str(gorev.get("id") or idx)
                baslik = str(gorev.get("task") or "Görev")
                detay_parca = [proje_ad]
                if son_tarih_str:
                    detay_parca.append(f"Son tarih: {son_tarih_str}")

                ogeler.append(
                    BriefingItem(
                        id=f"gorev:{pid}:{gorev_id}",
                        kaynak="gorev",
                        baslik=baslik,
                        aciklama=" • ".join(detay_parca),
                        neden=", ".join(nedenler),
                        ciddiyet=0.9 if yuksek else 0.65,
                        hedef_zaman_ms=_tarih_str_ms(son_tarih_str),
                        etiket="Görev",
                        eylem_rotasi="gorevler",
                    )
                )
        return ogeler


class _GuvenliCihazProvider:
    """Cihaz özet sağlayıcısını dosya/biçim hatalarına karşı izole eder."""

    def __init__(self, kok_dizin: str | None = None) -> None:
        """İsteğe bağlı cihaz kök diziniyle sarmalayıcıyı başlatır."""
        self._provider = CihazBriefingProvider(kok_dizin=kok_dizin)

    def items(self, now_ms: int | None = None) -> list[BriefingItem]:
        """Cihaz özet öğelerini okur; okuma/biçim hatasında boş liste döner."""
        try:
            return self._provider.items(now_ms=now_ms)
        except Exception:
            return []


def tam_brifing_topla(
    projeler: dict[str, Any],
    envanter_kayitlar: dict[str, Any] | None = None,
    now_ms: int | None = None,
    cihaz_root: str | None = None,
) -> list[dict[str, Any]]:
    """Envanter, petri, görev ve cihaz sağlayıcılarını birleştirip sıralı özet döner."""
    motor = BriefingEngine()
    motor.register(EnvanterBriefingProvider(envanter_kayitlar))
    motor.register(PetriBriefingProvider(projeler))
    motor.register(GorevBriefingProvider(projeler))
    motor.register(_GuvenliCihazProvider(kok_dizin=cihaz_root))
    return motor.collect(now_ms=now_ms)
