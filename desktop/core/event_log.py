"""Hibrit Mantıksal Saat (HLC) ve kullanıcı bazlı append-only olay günlüğü."""

from __future__ import annotations

import copy
from dataclasses import dataclass
from functools import cmp_to_key
import json
import os
import re
import threading
import time
from typing import Any, Mapping
import uuid

try:
    import fcntl
except ImportError:  # pragma: no cover - yalnızca POSIX dışı platformlar
    fcntl = None  # type: ignore[assignment]


_GUVENLI_AD_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$")


def _guvenli_ad(ad: str, alan: str = "ad") -> str:
    """Dizin veya dosya adı bileşenini path traversal'a karşı doğrular."""
    if not isinstance(ad, str) or not _GUVENLI_AD_RE.match(ad):
        raise ValueError(f"Geçersiz {alan}: {ad!r}")
    if ".." in ad or "/" in ad or "\\" in ad:
        raise ValueError(f"Güvensiz {alan}: {ad!r}")
    return ad


def _simdi_ms() -> int:
    """Geçerli duvar saatini milisaniye cinsinden döner."""
    return time.time_ns() // 1_000_000


@dataclass(frozen=True)
class HLCTimestamp:
    """Hibrit Mantıksal Saat (HLC) zaman damgası."""

    wall_ms: int
    counter: int
    node_id: str

    def to_dict(self) -> dict[str, Any]:
        """Zaman damgasını sözlük biçimine dönüştürür."""
        return {
            "wall_ms": int(self.wall_ms),
            "counter": int(self.counter),
            "node_id": str(self.node_id),
        }

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> "HLCTimestamp":
        """Sözlükten HLCTimestamp örneği oluşturur."""
        return cls(
            wall_ms=int(data["wall_ms"]),
            counter=int(data["counter"]),
            node_id=str(data["node_id"]),
        )


_DOSYA_KILIDI = threading.Lock()


def _guvenli_int(deger: Any, varsayilan: int = 0) -> int:
    """Değeri güvenli biçimde int'e çevirir; bozuk veya eksik tipte varsayılan döner."""
    if isinstance(deger, bool) or deger is None:
        return varsayilan
    try:
        return int(deger)
    except (TypeError, ValueError):
        return varsayilan


def _hlc_tuple(ts: Mapping[str, Any] | HLCTimestamp) -> tuple[int, int, str]:
    """HLC nesnesini veya sözlüğünü karşılaştırılabilir demete çevirir."""
    if isinstance(ts, HLCTimestamp):
        return (
            _guvenli_int(ts.wall_ms, 0),
            _guvenli_int(ts.counter, 0),
            str(ts.node_id or ""),
        )
    if not isinstance(ts, Mapping):
        return (0, 0, "")
    ham_node = ts.get("node_id")
    node_id = "" if ham_node is None else str(ham_node)
    return (
        _guvenli_int(ts.get("wall_ms"), 0),
        _guvenli_int(ts.get("counter"), 0),
        node_id,
    )


def hlc_now(prev: dict[str, Any] | None, node_id: str) -> dict[str, Any]:
    """Yerel fiziksel saat ve önceki HLC değerine göre yeni HLC üretir."""
    now_ms = _simdi_ms()
    nid = str(node_id)
    if prev is None:
        return {"wall_ms": now_ms, "counter": 0, "node_id": nid}

    prev_wall = _guvenli_int(prev.get("wall_ms"), 0)
    prev_counter = _guvenli_int(prev.get("counter"), 0)
    if now_ms > prev_wall:
        return {"wall_ms": now_ms, "counter": 0, "node_id": nid}
    return {"wall_ms": prev_wall, "counter": prev_counter + 1, "node_id": nid}


def hlc_compare(a: dict[str, Any] | HLCTimestamp, b: dict[str, Any] | HLCTimestamp) -> int:
    """İki HLC zaman damgasını wall_ms -> counter -> node_id sırasıyla karşılaştırır."""
    ta = _hlc_tuple(a)
    tb = _hlc_tuple(b)
    if ta < tb:
        return -1
    if ta > tb:
        return 1
    return 0


def hlc_merge(
    local: dict[str, Any],
    remote: dict[str, Any],
    node_id: str,
) -> dict[str, Any]:
    """Yerel ve uzak HLC zaman damgalarını monotonik olarak birleştirir."""
    now_ms = _simdi_ms()
    l_wall, l_cnt, _ = _hlc_tuple(local)
    r_wall, r_cnt, _ = _hlc_tuple(remote)
    max_wall = max(now_ms, l_wall, r_wall)

    if max_wall == l_wall == r_wall:
        counter = max(l_cnt, r_cnt) + 1
    elif max_wall == l_wall:
        counter = l_cnt + 1
    elif max_wall == r_wall:
        counter = r_cnt + 1
    else:
        counter = 0

    return {"wall_ms": max_wall, "counter": counter, "node_id": str(node_id)}


def _olaylar_dizini(kok_dizin: str, alt_alan: str) -> str:
    """Doğrulanmış olaylar dizini yolunu döner."""
    guvenli_alt = _guvenli_ad(alt_alan, "alt_alan")
    kok_real = os.path.realpath(kok_dizin)
    hedef = os.path.realpath(os.path.join(kok_real, guvenli_alt, "olaylar"))
    if os.path.commonpath([kok_real, hedef]) != kok_real:
        raise ValueError("Kök dizin dışına erişim engellendi.")
    return hedef


def _kullanici_dosya_yolu(kok_dizin: str, alt_alan: str, uid: str) -> tuple[str, str, str]:
    """Kullanıcı olay dosyası yolunu ve doğrulanmış kimlikleri döner."""
    guvenli_alt = _guvenli_ad(alt_alan, "alt_alan")
    guvenli_uid = _guvenli_ad(uid, "uid")
    dizin = _olaylar_dizini(kok_dizin, guvenli_alt)
    dosya = os.path.realpath(os.path.join(dizin, f"{guvenli_uid}.jsonl"))
    if os.path.commonpath([dizin, dosya]) != dizin:
        raise ValueError("Olaylar dizini dışına erişim engellendi.")
    return guvenli_alt, guvenli_uid, dosya


def _son_hlc_satirlardan(metin: str) -> dict[str, Any] | None:
    """JSONL metnindeki son geçerli olayın HLC değerini döner."""
    son_hlc: dict[str, Any] | None = None
    for satir in metin.splitlines():
        temiz = satir.strip()
        if not temiz:
            continue
        try:
            kayit = json.loads(temiz)
        except json.JSONDecodeError:
            continue
        if isinstance(kayit, dict) and isinstance(kayit.get("hlc"), dict):
            son_hlc = kayit["hlc"]
    return son_hlc


def _son_hlc_oku(dosya_yolu: str) -> dict[str, Any] | None:
    """Mevcut JSONL dosyasındaki son geçerli olayın HLC değerini döner."""
    if not os.path.exists(dosya_yolu):
        return None
    with open(dosya_yolu, "r", encoding="utf-8") as fh:
        return _son_hlc_satirlardan(fh.read())


def _fd_tumunu_oku(fd: int) -> str:
    """Açık dosya tanımlayıcısının başından sonuna kadar UTF-8 metin okur."""
    os.lseek(fd, 0, os.SEEK_SET)
    parcalar: list[bytes] = []
    while True:
        parca = os.read(fd, 65536)
        if not parca:
            break
        parcalar.append(parca)
    return b"".join(parcalar).decode("utf-8", errors="replace")


def _fd_tam_yaz(fd: int, veri: bytes) -> None:
    """Verinin tamamını dosya tanımlayıcısına yazar."""
    toplam = 0
    while toplam < len(veri):
        yazilan = os.write(fd, veri[toplam:])
        if yazilan <= 0:
            raise OSError("Olay günlüğüne yazma tamamlanamadı.")
        toplam += yazilan


def _satir_ekle_kilitli(dosya_yolu: str, satir: str) -> None:
    """JSONL dosyasına dosya kilidi ve fsync ile atomik olarak satır ekler."""
    os.makedirs(os.path.dirname(dosya_yolu), mode=0o700, exist_ok=True)
    bayraklar = os.O_WRONLY | os.O_CREAT | os.O_APPEND
    with _DOSYA_KILIDI:
        fd = os.open(dosya_yolu, bayraklar, 0o600)
        try:
            if fcntl is not None:
                fcntl.flock(fd, fcntl.LOCK_EX)
            _fd_tam_yaz(fd, (satir + "\n").encode("utf-8"))
            os.fsync(fd)
        finally:
            if fcntl is not None:
                try:
                    fcntl.flock(fd, fcntl.LOCK_UN)
                except OSError:
                    pass
            os.close(fd)


def _olay_ekle_kilitli(
    dosya_yolu: str,
    guvenli_alt: str,
    guvenli_uid: str,
    tip: str,
    payload: dict[str, Any],
    etkin_node: str,
) -> dict[str, Any]:
    """Son HLC okuma, yeni HLC üretimi ve satır yazımını tek kilit altında yapar."""
    os.makedirs(os.path.dirname(dosya_yolu), mode=0o700, exist_ok=True)
    bayraklar = os.O_RDWR | os.O_CREAT | os.O_APPEND
    with _DOSYA_KILIDI:
        fd = os.open(dosya_yolu, bayraklar, 0o600)
        try:
            if fcntl is not None:
                fcntl.flock(fd, fcntl.LOCK_EX)
            prev_hlc = _son_hlc_satirlardan(_fd_tumunu_oku(fd))
            yeni_hlc = hlc_now(prev_hlc, etkin_node)
            kayit: dict[str, Any] = {
                "event_id": uuid.uuid4().hex,
                "uid": guvenli_uid,
                "alt_alan": guvenli_alt,
                "tip": tip.strip(),
                "hlc": yeni_hlc,
                "payload": copy.deepcopy(payload),
            }
            satir = json.dumps(kayit, ensure_ascii=False, separators=(",", ":"))
            _fd_tam_yaz(fd, (satir + "\n").encode("utf-8"))
            os.fsync(fd)
            return kayit
        finally:
            if fcntl is not None:
                try:
                    fcntl.flock(fd, fcntl.LOCK_UN)
                except OSError:
                    pass
            os.close(fd)


def _olay_sirala_anahtar(a: dict[str, Any], b: dict[str, Any]) -> int:
    """İki olay kaydını HLC ve event_id ile deterministik sıralar."""
    sonuc = hlc_compare(a["hlc"], b["hlc"])
    if sonuc != 0:
        return sonuc
    id_a = str(a.get("event_id", ""))
    id_b = str(b.get("event_id", ""))
    if id_a < id_b:
        return -1
    if id_a > id_b:
        return 1
    return 0


class EventLogStore:
    """Kullanıcı bazlı append-only JSONL olay günlüğü deposu."""

    @staticmethod
    def olay_ekle(
        kok_dizin: str,
        alt_alan: str,
        uid: str,
        tip: str,
        payload: dict[str, Any],
        node_id: str | None = None,
    ) -> dict[str, Any]:
        """Kullanıcının olay günlüğüne yeni bir olay ekler ve kaydı döner."""
        if not isinstance(tip, str) or not tip.strip():
            raise ValueError("Olay tipi boş olamaz.")
        if not isinstance(payload, dict):
            raise TypeError("payload bir dict olmalıdır.")

        guvenli_alt, guvenli_uid, dosya_yolu = _kullanici_dosya_yolu(
            kok_dizin, alt_alan, uid
        )
        etkin_node = str(node_id) if node_id else guvenli_uid
        return _olay_ekle_kilitli(
            dosya_yolu=dosya_yolu,
            guvenli_alt=guvenli_alt,
            guvenli_uid=guvenli_uid,
            tip=tip,
            payload=payload,
            etkin_node=etkin_node,
        )

    @staticmethod
    def tum_olaylari_oku(kok_dizin: str, alt_alan: str) -> list[dict[str, Any]]:
        """Alt alandaki tüm kullanıcı günlüklerini okur, tekilleştirir ve sıralar."""
        dizin = _olaylar_dizini(kok_dizin, alt_alan)
        if not os.path.isdir(dizin):
            return []

        gorulen_idler: set[str] = set()
        olaylar: list[dict[str, Any]] = []

        for ad in sorted(os.listdir(dizin)):
            if not ad.endswith(".jsonl"):
                continue
            dosya_yolu = os.path.join(dizin, ad)
            if not os.path.isfile(dosya_yolu):
                continue
            with open(dosya_yolu, "r", encoding="utf-8") as fh:
                for satir in fh:
                    temiz = satir.strip()
                    if not temiz:
                        continue
                    try:
                        kayit = json.loads(temiz)
                    except json.JSONDecodeError:
                        continue
                    if not isinstance(kayit, dict):
                        continue
                    event_id = kayit.get("event_id")
                    hlc = kayit.get("hlc")
                    if not isinstance(event_id, str) or not isinstance(hlc, dict):
                        continue
                    if event_id in gorulen_idler:
                        continue
                    gorulen_idler.add(event_id)
                    olaylar.append(kayit)

        olaylar.sort(key=cmp_to_key(_olay_sirala_anahtar))
        return olaylar
