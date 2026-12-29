# -*- coding: utf-8 -*-
"""LabMate Numune Soy Ağacı (DAG) ve Dondurucu Haritası backend modülü.

Sadece Python standart kütüphanesi kullanır; yapay zekâ API'si veya Qt
bağımlılığı yoktur. Konteyner hiyerarşisi (dondurucu -> raf -> kutu),
kutu ızgara yerleşimi, konum çakışma tespiti, numune soy ağacı (DAG),
petri-cryo bağlantısı, arıza etki raporu ve atomik JSON depolama sağlar.
"""

from __future__ import annotations

import copy
import json
import math
import os
import re
import tempfile
import threading
import time
import uuid
from typing import Any

# ---------------------------------------------------------------------------
# Sabitler ve Depolama Kökü
# ---------------------------------------------------------------------------

APP_NAME = "LabMate"
if os.name == "nt":
    _appdata = os.getenv("APPDATA") or os.path.join(
        os.path.expanduser("~"), "AppData", "Roaming"
    )
    BASE_DIR = os.path.join(_appdata, APP_NAME)
else:
    BASE_DIR = os.path.join(os.path.expanduser("~"), ".local", "share", APP_NAME)

FREEZER_ROOT = os.path.join(BASE_DIR, "freezer")

KONTEYNER_TIPLERI: tuple[str, ...] = ("dondurucu", "raf", "kutu")
ETIKET_STILLERI: tuple[str, ...] = ("num", "alfanum")
TURETME_TIPLERI: tuple[str, ...] = ("alikot", "ekstraksiyon", "pasaj", "cryo")
_PASIF_DURUMLAR: frozenset[str] = frozenset({"tukendi", "imha", "arsiv_disi", "silindi"})

_GUVENLI_AD_DESI = re.compile(r"[/\\\x00\r\n\t]|\.\.")
_PID_DESI = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$")


# ---------------------------------------------------------------------------
# İç Yardımcılar (Doğrulama & Etiketleme)
# ---------------------------------------------------------------------------


def _guvenli_ad(ad: str, ne: str = "kimlik") -> str:
    """Kimlik veya dosya bileşeninin path traversal içermediğini doğrular."""
    temiz = str(ad or "").strip()
    if not temiz or _GUVENLI_AD_DESI.search(temiz) or not _PID_DESI.fullmatch(temiz):
        raise ValueError(f"Geçersiz {ne}: {ad!r}")
    return temiz


def _dosya_kontrol(dosya_yolu: str) -> str:
    """Verilen dosya yolunun FREEZER_ROOT altında kaldığını doğrular."""
    kok = os.path.realpath(os.path.abspath(FREEZER_ROOT))
    gercek = os.path.realpath(os.path.abspath(dosya_yolu))
    if gercek != kok and not gercek.startswith(kok + os.sep):
        raise ValueError(f"FREEZER_ROOT dışı yol reddedildi: {dosya_yolu}")
    return dosya_yolu


def _atomik_json_yaz(dosya_yolu: str, veri: Any) -> None:
    """Veriyi temp dosya + os.replace ile atomik olarak JSON dosyasına yazar."""
    _dosya_kontrol(dosya_yolu)
    dizin = os.path.dirname(dosya_yolu) or "."
    os.makedirs(dizin, exist_ok=True, mode=0o700)
    fd, gecici = tempfile.mkstemp(dir=dizin, suffix=".tmp")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(veri, f, ensure_ascii=False, indent=2, allow_nan=False)
            f.flush()
            os.fsync(f.fileno())
        os.replace(gecici, dosya_yolu)
    except BaseException:
        try:
            os.remove(gecici)
        except OSError:
            pass
        raise


def _satir_harf(satir: int) -> str:
    """1 tabanlı satır numarasını Excel tarzı harfe çevirir (1 -> A, 27 -> AA)."""
    n = satir
    parcalar: list[str] = []
    while n > 0:
        n, kalan = divmod(n - 1, 26)
        parcalar.append(chr(ord("A") + kalan))
    return "".join(reversed(parcalar))


def hucre_etiketi(satir: int, sutun: int, etiket_stili: str = "alfanum") -> str:
    """Satır ve sütun koordinatını kutu etiket stiline göre biçimlendirir."""
    if satir < 1 or sutun < 1:
        raise ValueError(f"Geçersiz hücre koordinatı: ({satir}, {sutun})")
    if etiket_stili == "num":
        return f"{satir}-{sutun}"
    if etiket_stili == "alfanum":
        return f"{_satir_harf(satir)}{sutun}"
    raise ValueError(f"Geçersiz etiket stili: {etiket_stili!r}")


def _ornek_aktif_mi(ornek: dict[str, Any]) -> bool:
    """Numunenin aktif konum işgal edip etmediğini döndürür."""
    if bool(ornek.get("silindi")):
        return False
    if ornek.get("aktif") is False:
        return False
    durum = str(ornek.get("durum") or "").strip().casefold()
    return durum not in _PASIF_DURUMLAR


def _ornek_konumu(ornek: dict[str, Any]) -> tuple[str, int, int] | None:
    """Numuneden normalize edilmiş (konteyner_id, satir, sutun) bilgisini okur."""
    konum = ornek.get("konum")
    kaynak = konum if isinstance(konum, dict) else ornek
    kid = kaynak.get("konteyner_id")
    satir = kaynak.get("satir")
    sutun = kaynak.get("sutun")
    if not kid or satir is None or sutun is None:
        return None
    try:
        r = int(satir)
        c = int(sutun)
    except (TypeError, ValueError):
        return None
    if r < 1 or c < 1:
        return None
    return (str(kid), r, c)


# ---------------------------------------------------------------------------
# 1. Konteyner Hiyerarşisi ve Kutu Izgarası
# ---------------------------------------------------------------------------


def konteyner_ekle(
    konteynerler: list[dict[str, Any]],
    *,
    ad: str,
    tip: str,
    id: str | None = None,
    sicaklik: float | None = None,
    ebeveyn_id: str | None = None,
    satir_sayisi: int | None = None,
    sutun_sayisi: int | None = None,
    etiket_stili: str = "alfanum",
) -> dict[str, Any]:
    """Yeni bir konteyner oluşturur, doğrular, listeye ekler ve döndürür."""
    temiz_ad = str(ad or "").strip()
    if not temiz_ad:
        raise ValueError("Konteyner adı boş olamaz.")
    if tip not in KONTEYNER_TIPLERI:
        raise ValueError(f"Geçersiz konteyner tipi: {tip!r}")
    if etiket_stili not in ETIKET_STILLERI:
        raise ValueError(f"Geçersiz etiket stili: {etiket_stili!r}")

    kid = str(id).strip() if id else str(uuid.uuid4())
    mevcut_idler = {str(k.get("id")) for k in konteynerler}
    if kid in mevcut_idler:
        raise ValueError(f"Yinelenen konteyner id: {kid!r}")

    if ebeveyn_id is not None:
        if ebeveyn_id == kid:
            raise ValueError("Konteyner kendi ebeveyni olamaz.")
        if ebeveyn_id not in mevcut_idler:
            raise ValueError(f"Ebeveyn konteyner bulunamadı: {ebeveyn_id!r}")

    sicaklik_val: float | None = None
    if sicaklik is not None:
        sicaklik_val = float(sicaklik)
        if not math.isfinite(sicaklik_val):
            raise ValueError(f"Geçersiz sıcaklık değeri: {sicaklik!r}")

    satir_val = int(satir_sayisi) if satir_sayisi is not None else None
    sutun_val = int(sutun_sayisi) if sutun_sayisi is not None else None
    if tip == "kutu":
        satir_val = 9 if satir_val is None else satir_val
        sutun_val = 9 if sutun_val is None else sutun_val
        if satir_val < 1 or sutun_val < 1:
            raise ValueError("Kutu satır ve sütun sayıları en az 1 olmalıdır.")

    yeni: dict[str, Any] = {
        "id": kid,
        "ad": temiz_ad,
        "tip": tip,
        "sicaklik": sicaklik_val,
        "ebeveyn_id": ebeveyn_id,
        "satir_sayisi": satir_val,
        "sutun_sayisi": sutun_val,
        "etiket_stili": etiket_stili,
    }
    konteynerler.append(yeni)
    return yeni


def konteyner_agaci(konteynerler: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Düz konteyner listesinden `alt_konteynerler` içeren hiyerarşik ağaç kurar."""
    dugumler: dict[str, dict[str, Any]] = {}
    sira: list[str] = []
    for k in konteynerler:
        kid = str(k.get("id") or "")
        if not kid or kid in dugumler:
            continue
        kopya = copy.deepcopy(k)
        kopya["alt_konteynerler"] = []
        dugumler[kid] = kopya
        sira.append(kid)

    kokler: list[dict[str, Any]] = []
    for kid in sira:
        dugum = dugumler[kid]
        eb_id = dugum.get("ebeveyn_id")
        if eb_id and str(eb_id) in dugumler and str(eb_id) != kid:
            dugumler[str(eb_id)]["alt_konteynerler"].append(dugum)
        else:
            kokler.append(dugum)
    return kokler


def konum_cakismalari(ornekler: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Aynı (konteyner_id, satir, sutun) hücresindeki aktif çakışmaları döndürür."""
    gruplar: dict[tuple[str, int, int], list[dict[str, Any]]] = {}
    for ornek in ornekler:
        if not _ornek_aktif_mi(ornek):
            continue
        poz = _ornek_konumu(ornek)
        if poz is None:
            continue
        gruplar.setdefault(poz, []).append(ornek)

    cakismalar: list[dict[str, Any]] = []
    for (kid, satir, sutun), liste in gruplar.items():
        if len(liste) > 1:
            cakismalar.append(
                {
                    "konteyner_id": kid,
                    "satir": satir,
                    "sutun": sutun,
                    "ornek_ids": [str(o.get("id", "")) for o in liste],
                    "ornekler": list(liste),
                }
            )
    return cakismalar


def kutu_izgarasi(
    konteyner: dict[str, Any],
    ornekler: list[dict[str, Any]],
) -> dict[str, Any]:
    """Kutu için satır×sütun matrisi, boş hücre listesi ve çakışmaları döndürür."""
    kid = str(konteyner.get("id") or "")
    satir_sayisi = int(konteyner.get("satir_sayisi") or 0)
    sutun_sayisi = int(konteyner.get("sutun_sayisi") or 0)
    if not (1 <= satir_sayisi <= 100) or not (1 <= sutun_sayisi <= 100):
        raise ValueError(
            f"Geçersiz kutu boyutları (1-100 arası olmalı): {satir_sayisi}x{sutun_sayisi}"
        )
    etiket_stili = str(konteyner.get("etiket_stili") or "alfanum")
    if etiket_stili not in ETIKET_STILLERI:
        raise ValueError(f"Geçersiz etiket stili: {etiket_stili!r}")

    matris: list[list[dict[str, Any] | None]] = [
        [None for _ in range(sutun_sayisi)] for _ in range(satir_sayisi)
    ]
    hucre_ornekleri: dict[tuple[int, int], list[dict[str, Any]]] = {}

    for ornek in ornekler:
        if not _ornek_aktif_mi(ornek):
            continue
        poz = _ornek_konumu(ornek)
        if poz is None or poz[0] != kid:
            continue
        _, r, c = poz
        if 1 <= r <= satir_sayisi and 1 <= c <= sutun_sayisi:
            hucre_ornekleri.setdefault((r, c), []).append(ornek)

    cakismalar: list[dict[str, Any]] = []
    dolu_sayisi = 0
    bos_hucreler: list[dict[str, Any]] = []

    for r in range(1, satir_sayisi + 1):
        for c in range(1, sutun_sayisi + 1):
            liste = hucre_ornekleri.get((r, c))
            if not liste:
                bos_hucreler.append(
                    {
                        "satir": r,
                        "sutun": c,
                        "etiket": hucre_etiketi(r, c, etiket_stili),
                    }
                )
                continue
            dolu_sayisi += 1
            matris[r - 1][c - 1] = liste[0]
            if len(liste) > 1:
                cakismalar.append(
                    {
                        "konteyner_id": kid,
                        "satir": r,
                        "sutun": c,
                        "etiket": hucre_etiketi(r, c, etiket_stili),
                        "ornek_ids": [str(o.get("id", "")) for o in liste],
                        "ornekler": list(liste),
                    }
                )

    toplam = satir_sayisi * sutun_sayisi
    return {
        "konteyner_id": kid,
        "satir_sayisi": satir_sayisi,
        "sutun_sayisi": sutun_sayisi,
        "etiket_stili": etiket_stili,
        "hucreler": matris,
        "bos_hucreler": bos_hucreler,
        "dolu_sayisi": dolu_sayisi,
        "bos_sayisi": toplam - dolu_sayisi,
        "toplam_hucre": toplam,
        "cakismalar": cakismalar,
    }


# ---------------------------------------------------------------------------
# 2. Numune Soy Ağacı (DAG)
# ---------------------------------------------------------------------------


def dag_dongu_var_mi(
    ornekler: dict[str, dict[str, Any]],
    cocuk_id: str,
    yeni_ebeveyn_id: str,
) -> bool:
    """cocuk_id -> yeni_ebeveyn_id bağı eklendiğinde DAG döngüsü oluşur mu (DFS)."""
    if cocuk_id == yeni_ebeveyn_id:
        return True

    ziyaret_edilen: set[str] = set()
    yigin: list[str] = [yeni_ebeveyn_id]

    while yigin:
        mevcut_id = yigin.pop()
        if mevcut_id == cocuk_id:
            return True
        if mevcut_id in ziyaret_edilen:
            continue
        ziyaret_edilen.add(mevcut_id)
        kayit = ornekler.get(mevcut_id)
        if not kayit:
            continue
        for eb_id in kayit.get("ebeveyn_ids") or ():
            eb_str = str(eb_id)
            if eb_str not in ziyaret_edilen:
                yigin.append(eb_str)

    return False


def ebeveyn_bagla(
    ornekler: dict[str, dict[str, Any]],
    cocuk_id: str,
    ebeveyn_id: str,
) -> None:
    """Örnekler arasında ebeveyn-çocuk bağı kurar; döngü varsa ValueError fırlatır."""
    if cocuk_id not in ornekler:
        raise ValueError(f"Çocuk örnek bulunamadı: {cocuk_id!r}")
    if ebeveyn_id not in ornekler:
        raise ValueError(f"Ebeveyn örnek bulunamadı: {ebeveyn_id!r}")
    if dag_dongu_var_mi(ornekler, cocuk_id, ebeveyn_id):
        raise ValueError(
            f"DAG döngüsü tespit edildi: {cocuk_id!r} -> {ebeveyn_id!r}"
        )

    cocuk = ornekler[cocuk_id]
    ebeveynler = list(cocuk.get("ebeveyn_ids") or [])
    if ebeveyn_id not in ebeveynler:
        ebeveynler.append(ebeveyn_id)
    cocuk["ebeveyn_ids"] = ebeveynler


def turet_ornek(
    ana_ornek: dict[str, Any],
    turetme_tipi: str,
    yeni_id: str,
    hacim_ul: float | None = None,
    konum: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Ana örnekten alikot/ekstraksiyon/pasaj/cryo tipinde yeni örnek türetir."""
    if turetme_tipi not in TURETME_TIPLERI:
        raise ValueError(f"Geçersiz türetme tipi: {turetme_tipi!r}")
    temiz_id = str(yeni_id or "").strip()
    if not temiz_id:
        raise ValueError("yeni_id boş olamaz.")

    ana_id = str(ana_ornek.get("id") or "").strip()
    if not ana_id:
        raise ValueError("Ana örneğin 'id' alanı zorunludur.")
    if temiz_id == ana_id:
        raise ValueError("Türetilen örnek id'si ana örnek ile aynı olamaz.")

    alinan_hacim: float | None = None
    if hacim_ul is not None:
        alinan_hacim = float(hacim_ul)
        if not math.isfinite(alinan_hacim) or alinan_hacim <= 0:
            raise ValueError(f"Geçersiz hacim_ul değeri: {hacim_ul!r}")

        mevcut_hacim = ana_ornek.get("hacim_ul")
        if mevcut_hacim is not None:
            mevcut_f = float(mevcut_hacim)
            if mevcut_f < alinan_hacim:
                raise ValueError(
                    f"Yetersiz ana örnek hacmi: mevcut={mevcut_f} uL, istenen={alinan_hacim} uL"
                )
            ana_ornek["hacim_ul"] = mevcut_f - alinan_hacim

    ana_ad = str(ana_ornek.get("ad") or ana_id).strip()
    yeni_ornek: dict[str, Any] = {
        "id": temiz_id,
        "ad": f"{ana_ad} ({turetme_tipi})",
        "turetme_tipi": turetme_tipi,
        "ebeveyn_ids": [ana_id],
        "donma_cozulme": 0,
        "hacim_ul": alinan_hacim,
        "konum": copy.deepcopy(konum) if konum is not None else None,
        "aktif": True,
        "olusturma_zamani_ms": int(time.time() * 1000),
    }
    return yeni_ornek


def donma_cozulme_artir(ornek: dict[str, Any], miktar: int = 1) -> dict[str, Any]:
    """Numunenin donma-çözülme döngü sayacını artırır."""
    artis = int(miktar)
    if artis < 0:
        raise ValueError(f"Donma-çözülme artışı negatif olamaz: {miktar!r}")
    mevcut = int(ornek.get("donma_cozulme") or 0)
    ornek["donma_cozulme"] = mevcut + artis
    return ornek


def _katmanli_tarama(
    baslangic_ids: list[str],
    komsu_getir: Any,
    ornekler: dict[str, dict[str, Any]],
    haric_id: str,
) -> list[list[dict[str, Any]]]:
    """BFS ile katmanlı DAG düğümleri toplar (döngü korumalı)."""
    katmanlar: list[list[dict[str, Any]]] = []
    ziyaret: set[str] = {haric_id}
    mevcut_seviye = [sid for sid in baslangic_ids if sid not in ziyaret and sid in ornekler]
    for sid in mevcut_seviye:
        ziyaret.add(sid)

    while mevcut_seviye:
        katman: list[dict[str, Any]] = []
        sonraki_seviye: list[str] = []
        for oid in mevcut_seviye:
            katman.append(copy.deepcopy(ornekler[oid]))
            for komsu_id in komsu_getir(oid):
                if komsu_id not in ziyaret and komsu_id in ornekler:
                    ziyaret.add(komsu_id)
                    sonraki_seviye.append(komsu_id)
        if katman:
            katmanlar.append(katman)
        mevcut_seviye = sonraki_seviye

    return katmanlar


def soy_agaci_getir(
    ornekler: dict[str, dict[str, Any]],
    kok_id: str,
) -> dict[str, Any]:
    """Verilen örnek için katmanlı atalar ve torunlar DAG özetini döndürür."""
    if kok_id not in ornekler:
        raise ValueError(f"Örnek bulunamadı: {kok_id!r}")

    cocuk_haritasi: dict[str, list[str]] = {}
    for oid, kayit in ornekler.items():
        for eb_id in kayit.get("ebeveyn_ids") or ():
            cocuk_haritasi.setdefault(str(eb_id), []).append(oid)

    ilk_atalar = [str(eb) for eb in (ornekler[kok_id].get("ebeveyn_ids") or ())]
    ilk_torunlar = cocuk_haritasi.get(kok_id, [])

    atalar = _katmanli_tarama(
        ilk_atalar,
        lambda oid: [str(eb) for eb in (ornekler[oid].get("ebeveyn_ids") or ())],
        ornekler,
        kok_id,
    )
    torunlar = _katmanli_tarama(
        ilk_torunlar,
        lambda oid: cocuk_haritasi.get(oid, []),
        ornekler,
        kok_id,
    )

    return {
        "kok_id": kok_id,
        "kok": copy.deepcopy(ornekler[kok_id]),
        "atalar": atalar,
        "torunlar": torunlar,
        "toplam_ata": sum(len(k) for k in atalar),
        "toplam_torun": sum(len(k) for k in torunlar),
    }


def petri_cryo_bagla(
    petri_kayit: dict[str, Any],
    ornek_kayit: dict[str, Any],
) -> dict[str, Any]:
    """core/petri_logic.py petri kaydı ile örnek kaydı arasında cryo bağı kurar."""
    petri_id = str(petri_kayit.get("id") or "").strip()
    if not petri_id:
        raise ValueError("Petri kaydının 'id' alanı zorunludur.")

    ornek_kayit["kaynak_petri_id"] = petri_id
    ornek_id = str(ornek_kayit.get("id") or "").strip()
    if ornek_id:
        cryo_ids = list(petri_kayit.get("cryo_sample_ids") or [])
        if ornek_id not in cryo_ids:
            cryo_ids.append(ornek_id)
        petri_kayit["cryo_sample_ids"] = cryo_ids
    return ornek_kayit


# ---------------------------------------------------------------------------
# 3. Arıza Etki Raporu
# ---------------------------------------------------------------------------


def dondurucu_etkilenen_ornekler(
    konteynerler: list[dict[str, Any]],
    ornekler: list[dict[str, Any]],
    konteyner_id: str,
) -> list[dict[str, Any]]:
    """Verilen dondurucu/raf altındaki tüm aktif numuneleri rekürsif bulur."""
    mevcut_idler = {str(k.get("id") or "") for k in konteynerler}
    if konteyner_id not in mevcut_idler:
        return []

    alt_harita: dict[str, list[str]] = {}
    for k in konteynerler:
        kid = str(k.get("id") or "")
        eb = k.get("ebeveyn_id")
        if eb is not None and kid:
            alt_harita.setdefault(str(eb), []).append(kid)

    etkilenen_konteynerler: set[str] = set()
    kuyruk: list[str] = [konteyner_id]
    while kuyruk:
        mevcut = kuyruk.pop(0)
        if mevcut in etkilenen_konteynerler:
            continue
        etkilenen_konteynerler.add(mevcut)
        for alt_id in alt_harita.get(mevcut, []):
            if alt_id not in etkilenen_konteynerler:
                kuyruk.append(alt_id)

    sonuc: list[dict[str, Any]] = []
    for ornek in ornekler:
        if not _ornek_aktif_mi(ornek):
            continue
        poz = _ornek_konumu(ornek)
        if poz is not None and poz[0] in etkilenen_konteynerler:
            sonuc.append(ornek)
    return sonuc


# ---------------------------------------------------------------------------
# 4. Atomik JSON Depolama (KonteynerStore)
# ---------------------------------------------------------------------------


class KonteynerStore:
    """Konteyner ve numune soy ağacı verileri için atomik JSON deposu."""

    def __init__(self, kapsam: str = "lab", pid: str | None = None) -> None:
        self._kilit = threading.Lock()
        if kapsam == "lab":
            self._dizin = os.path.join(FREEZER_ROOT, "lab")
        elif kapsam == "proje":
            temiz_pid = _guvenli_ad(pid or "", "pid")
            self._dizin = os.path.join(FREEZER_ROOT, "projeler", temiz_pid)
        else:
            raise ValueError(f"Geçersiz kapsam: {kapsam!r}")

    def dosya_yolu(self, dosya_adi: str = "freezer_lineage.json") -> str:
        """Kapsam içindeki JSON dosya yolunu path traversal kontrolüyle döndürür."""
        temiz_ad = str(dosya_adi or "").strip()
        if not temiz_ad or _GUVENLI_AD_DESI.search(temiz_ad):
            raise ValueError(f"Geçersiz dosya adı: {dosya_adi!r}")
        yol = os.path.join(self._dizin, temiz_ad)
        return _dosya_kontrol(yol)

    def yukle(
        self,
        dosya_adi: str = "freezer_lineage.json",
    ) -> tuple[list[dict[str, Any]], dict[str, dict[str, Any]]]:
        """Konteyner listesini ve örnekler sözlüğünü diskten okur."""
        yol = self.dosya_yolu(dosya_adi)
        with self._kilit:
            if not os.path.isfile(yol):
                return [], {}
            try:
                with open(yol, encoding="utf-8") as f:
                    veri = json.load(f)
            except (OSError, ValueError):
                return [], {}

        if not isinstance(veri, dict):
            return [], {}
        konteynerler = veri.get("konteynerler") or []
        ornekler = veri.get("ornekler") or {}
        if not isinstance(konteynerler, list):
            konteynerler = []
        if not isinstance(ornekler, dict):
            ornekler = {}
        return (
            [k for k in konteynerler if isinstance(k, dict)],
            {str(k): v for k, v in ornekler.items() if isinstance(v, dict)},
        )

    def kaydet(
        self,
        konteynerler: list[dict[str, Any]],
        ornekler: dict[str, dict[str, Any]],
        dosya_adi: str = "freezer_lineage.json",
    ) -> str:
        """Konteyner ve örnek verilerini atomik olarak diske yazar."""
        yol = self.dosya_yolu(dosya_adi)
        veri = {
            "konteynerler": konteynerler,
            "ornekler": ornekler,
        }
        with self._kilit:
            _atomik_json_yaz(yol, veri)
        return yol
