# -*- coding: utf-8 -*-
"""Ortak cihaz rezervasyonu, bakım, arıza ve kalibrasyon deposu.

Dosya düzeni:
  CIHAZ_ROOT/cihazlar.json               -> Cihaz kataloğu
  CIHAZ_ROOT/cihaz/olaylar/<uid>.jsonl   -> HLC sıralı append-only olay günlüğü

Sadece Python stdlib ile `core.event_log` ve `core.briefing` modüllerini kullanır.
AI modülü veya Qt bağımlılığı içermez.
"""
from __future__ import annotations

import copy
from datetime import date, datetime, time as dt_time, timedelta, timezone
import json
import os
import re
import tempfile
import threading
import time
from typing import Any
import uuid

from core.briefing import BriefingItem
from core.event_log import EventLogStore, hlc_compare

APP_NAME = "LabMate"
if os.name == "nt":
    _appdata = os.getenv("APPDATA") or os.path.join(
        os.path.expanduser("~"), "AppData", "Roaming"
    )
    _BASE_DIR = os.path.join(_appdata, APP_NAME)
else:
    _BASE_DIR = os.path.join(os.path.expanduser("~"), ".local", "share", APP_NAME)

CIHAZ_ROOT = os.path.join(_BASE_DIR, "cihazlar")

_CIHAZ_ALT_ALAN = "cihaz"
_KATALOG_DOSYA = "cihazlar.json"
_GECERLI_DURUMLAR = frozenset(
    {"musait", "kullanimda", "arizali", "bakimda", "kalibrasyon_disi"}
)
_GUVENLI_ID_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$")
_KATALOG_KILIT = threading.Lock()


def _etkin_kok(kok_dizin: str | None) -> str:
    """Kullanılacak kök dizini döner; None ise modül seviyesindeki CIHAZ_ROOT okunur."""
    return kok_dizin if kok_dizin is not None else CIHAZ_ROOT


def _guvenli_id(deger: str, alan: str = "kimlik") -> str:
    """Kimlik değerini path traversal saldırılarına karşı doğrular."""
    if not isinstance(deger, str) or not _GUVENLI_ID_RE.match(deger):
        raise ValueError(f"Geçersiz {alan}: {deger!r}")
    if ".." in deger or "/" in deger or "\\" in deger:
        raise ValueError(f"Güvensiz {alan}: {deger!r}")
    return deger


def _katalog_yolu(kok_dizin: str | None) -> tuple[str, str]:
    """Doğrulanmış kök dizin ve cihazlar.json tam dosya yolunu döner."""
    kok_ham = _etkin_kok(kok_dizin)
    kok_real = os.path.realpath(kok_ham)
    hedef = os.path.realpath(os.path.join(kok_real, _KATALOG_DOSYA))
    if os.path.commonpath([kok_real, hedef]) != kok_real:
        raise ValueError("Kök dizin dışına erişim engellendi.")
    return kok_real, hedef


def _atomik_json_yaz(dizin: str, hedef_yol: str, veri: dict[str, Any]) -> None:
    """Veriyi 0o700 dizin altında mkstemp + fsync + os.replace ile atomik yazar."""
    os.makedirs(dizin, mode=0o700, exist_ok=True)
    os.chmod(dizin, 0o700)
    fd, tmp_yol = tempfile.mkstemp(prefix=".cihazlar_", suffix=".tmp", dir=dizin)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(veri, fh, ensure_ascii=False, indent=2)
            fh.flush()
            os.fsync(fh.fileno())
        os.replace(tmp_yol, hedef_yol)
    except Exception:
        if os.path.exists(tmp_yol):
            try:
                os.unlink(tmp_yol)
            except OSError:
                pass
        raise


def _parse_iso_dt(deger: str | datetime, alan: str = "tarih") -> datetime:
    """ISO 8601 tarih/saat metnini datetime nesnesine çevirir."""
    if isinstance(deger, datetime):
        return deger
    metin = str(deger or "").strip()
    if not metin:
        raise ValueError(f"{alan} boş olamaz.")
    try:
        return datetime.fromisoformat(metin.replace("Z", "+00:00"))
    except ValueError as exc:
        raise ValueError(f"Geçersiz {alan} biçimi: {deger!r}") from exc


def _parse_iso_date(deger: str | date, alan: str = "tarih") -> date:
    """ISO tarih veya datetime metnini date nesnesine çevirir."""
    if isinstance(deger, datetime):
        return deger.date()
    if isinstance(deger, date):
        return deger
    metin = str(deger or "").strip()
    if not metin:
        raise ValueError(f"{alan} boş olamaz.")
    try:
        return date.fromisoformat(metin[:10])
    except ValueError as exc:
        raise ValueError(f"Geçersiz {alan} biçimi: {deger!r}") from exc


def _naive_karsilastir_dt(dt: datetime, ref_tz: Any) -> datetime:
    """İki datetime'ı aynı timezone farkındalığına (naive veya aware) getirir."""
    if ref_tz is None and dt.tzinfo is not None:
        return dt.replace(tzinfo=None)
    if ref_tz is not None and dt.tzinfo is None:
        return dt.replace(tzinfo=ref_tz)
    return dt


def _guvenli_int(deger: Any, varsayilan: int = 0) -> int:
    """Değeri güvenli şekilde int'e çevirir; bozuksa varsayılanı döner."""
    if deger is None:
        return varsayilan
    try:
        return int(deger)
    except (TypeError, ValueError):
        return varsayilan


def _olay_sirala_anahtar(olay: dict[str, Any]) -> tuple[int, int, str, str]:
    """Olayları HLC ve event_id sırasına göre deterministik sıralama anahtarı üretir."""
    ham_hlc = olay.get("hlc")
    hlc = ham_hlc if isinstance(ham_hlc, dict) else {}
    return (
        _guvenli_int(hlc.get("wall_ms", 0), 0),
        _guvenli_int(hlc.get("counter", 0), 0),
        str(hlc.get("node_id") or ""),
        str(olay.get("event_id") or ""),
    )


class CihazKatalogStore:
    """Ortak cihaz kataloğunu atomik JSON dosyasında yöneten depo sınıfı."""

    def __init__(self, kok_dizin: str | None = None) -> None:
        """İsteğe bağlı özel kök dizin ile katalog deposunu başlatır."""
        self._kok_dizin = kok_dizin

    def _oku_kilitsiz(self) -> list[dict[str, Any]]:
        """Katalog dosyasını okur; dosya yoksa boş liste döner."""
        _, hedef = _katalog_yolu(self._kok_dizin)
        if not os.path.exists(hedef):
            return []
        with open(hedef, "r", encoding="utf-8") as fh:
            icerik = json.load(fh)
        if isinstance(icerik, dict):
            kayitlar = icerik.get("cihazlar", [])
            return copy.deepcopy(kayitlar) if isinstance(kayitlar, list) else []
        if isinstance(icerik, list):
            return copy.deepcopy(icerik)
        return []

    def _yaz_kilitsiz(self, cihazlar: list[dict[str, Any]]) -> None:
        """Cihaz listesini atomik olarak diske yazar."""
        kok, hedef = _katalog_yolu(self._kok_dizin)
        _atomik_json_yaz(kok, hedef, {"cihazlar": cihazlar})

    def tum_cihazlar(self) -> list[dict[str, Any]]:
        """Katalogdaki tüm cihaz kayıtlarının kopyasını döner."""
        with _KATALOG_KILIT:
            return self._oku_kilitsiz()

    def cihaz_getir(self, cihaz_id: str) -> dict[str, Any] | None:
        """Belirtilen kimliğe sahip cihazı döner; bulunamazsa None döner."""
        hedef_id = _guvenli_id(cihaz_id, "cihaz_id")
        with _KATALOG_KILIT:
            for cihaz in self._oku_kilitsiz():
                if cihaz.get("cihaz_id") == hedef_id:
                    return cihaz
        return None

    def cihaz_ekle(
        self,
        ad: str,
        model: str,
        konum: str = "",
        kalibrasyon_periyot_gun: int = 365,
        son_kalibrasyon_tarihi: str | None = None,
    ) -> dict[str, Any]:
        """Kataloğa yeni bir cihaz ekler ve oluşturulan kaydı döner."""
        temiz_ad = str(ad or "").strip()
        temiz_model = str(model or "").strip()
        if not temiz_ad:
            raise ValueError("Cihaz adı boş olamaz.")
        if not temiz_model:
            raise ValueError("Cihaz modeli boş olamaz.")

        periyot = int(kalibrasyon_periyot_gun)
        if periyot <= 0:
            raise ValueError("Kalibrasyon periyodu pozitif olmalıdır.")

        norm_kal_tarihi: str | None = None
        if son_kalibrasyon_tarihi is not None and str(son_kalibrasyon_tarihi).strip():
            norm_kal_tarihi = _parse_iso_date(
                son_kalibrasyon_tarihi, "son_kalibrasyon_tarihi"
            ).isoformat()

        simdi_iso = datetime.now(timezone.utc).isoformat()
        yeni_cihaz: dict[str, Any] = {
            "cihaz_id": f"chz_{uuid.uuid4().hex[:12]}",
            "ad": temiz_ad,
            "model": temiz_model,
            "konum": str(konum or "").strip(),
            "durum": "musait",
            "kalibrasyon_periyot_gun": periyot,
            "son_kalibrasyon_tarihi": norm_kal_tarihi,
            "olusturma_tarihi": simdi_iso,
            "guncelleme_tarihi": simdi_iso,
        }

        with _KATALOG_KILIT:
            cihazlar = self._oku_kilitsiz()
            cihazlar.append(yeni_cihaz)
            self._yaz_kilitsiz(cihazlar)

        return copy.deepcopy(yeni_cihaz)

    def cihaz_durum_guncelle(self, cihaz_id: str, durum: str) -> dict[str, Any]:
        """Mevcut cihazın durumunu günceller ve güncel kaydı döner."""
        hedef_id = _guvenli_id(cihaz_id, "cihaz_id")
        temiz_durum = str(durum or "").strip()
        if temiz_durum not in _GECERLI_DURUMLAR:
            raise ValueError(f"Geçersiz cihaz durumu: {durum!r}")

        with _KATALOG_KILIT:
            cihazlar = self._oku_kilitsiz()
            for cihaz in cihazlar:
                if cihaz.get("cihaz_id") == hedef_id:
                    cihaz["durum"] = temiz_durum
                    cihaz["guncelleme_tarihi"] = datetime.now(timezone.utc).isoformat()
                    self._yaz_kilitsiz(cihazlar)
                    return copy.deepcopy(cihaz)

        raise ValueError(f"Cihaz bulunamadı: {hedef_id}")

    def kalibrasyon_tarihi_guncelle(
        self, cihaz_id: str, tarih_iso: str
    ) -> dict[str, Any]:
        """Cihazın son kalibrasyon tarihini günceller ve güncel kaydı döner."""
        hedef_id = _guvenli_id(cihaz_id, "cihaz_id")
        norm_tarih = _parse_iso_date(tarih_iso, "tarih_iso").isoformat()

        with _KATALOG_KILIT:
            cihazlar = self._oku_kilitsiz()
            for cihaz in cihazlar:
                if cihaz.get("cihaz_id") == hedef_id:
                    cihaz["son_kalibrasyon_tarihi"] = norm_tarih
                    if cihaz.get("durum") == "kalibrasyon_disi":
                        cihaz["durum"] = "musait"
                    cihaz["guncelleme_tarihi"] = datetime.now(timezone.utc).isoformat()
                    self._yaz_kilitsiz(cihazlar)
                    return copy.deepcopy(cihaz)

        raise ValueError(f"Cihaz bulunamadı: {hedef_id}")


def kalibrasyon_durumu(
    cihaz: dict[str, Any], bugun: date | None = None
) -> dict[str, Any]:
    """Cihazın kalibrasyon tarihine göre kalan gün ve uyarı seviyesini hesaplar."""
    son_kal = cihaz.get("son_kalibrasyon_tarihi") if isinstance(cihaz, dict) else None
    if not son_kal or not str(son_kal).strip():
        return {"sonraki_tarih": None, "kalan_gun": None, "seviye": "yok"}

    periyot = int(cihaz.get("kalibrasyon_periyot_gun") or 365)
    son_tarih = _parse_iso_date(str(son_kal), "son_kalibrasyon_tarihi")
    sonraki_tarih = son_tarih + timedelta(days=periyot)
    etkin_bugun = bugun if bugun is not None else date.today()
    kalan_gun = (sonraki_tarih - etkin_bugun).days

    if kalan_gun < 0:
        seviye = "gecmis"
    elif kalan_gun <= 30:
        seviye = "uyari_30"
    else:
        seviye = "normal"

    return {
        "sonraki_tarih": sonraki_tarih.isoformat(),
        "kalan_gun": kalan_gun,
        "seviye": seviye,
    }


def rezervasyon_olustur(
    uid: str,
    cihaz_id: str,
    baslangic_iso: str,
    bitis_iso: str,
    amac: str = "",
    kok_dizin: str | None = None,
    node_id: str | None = None,
) -> dict[str, Any]:
    """Cihaz için yeni rezervasyon oluşturma olayını günlüğe yazar."""
    guvenli_cihaz = _guvenli_id(cihaz_id, "cihaz_id")
    bas_dt = _parse_iso_dt(baslangic_iso, "baslangic_iso")
    bit_dt = _parse_iso_dt(bitis_iso, "bitis_iso")
    if _naive_karsilastir_dt(bit_dt, bas_dt.tzinfo) <= bas_dt:
        raise ValueError("Bitiş zamanı başlangıç zamanından sonra olmalıdır.")

    rez_id = f"rez_{uuid.uuid4().hex[:12]}"
    payload = {
        "rez_id": rez_id,
        "cihaz_id": guvenli_cihaz,
        "uid": str(uid),
        "baslangic_iso": bas_dt.isoformat(),
        "bitis_iso": bit_dt.isoformat(),
        "amac": str(amac or "").strip(),
    }
    kayit = EventLogStore.olay_ekle(
        kok_dizin=_etkin_kok(kok_dizin),
        alt_alan=_CIHAZ_ALT_ALAN,
        uid=uid,
        tip="rez_olustur",
        payload=payload,
        node_id=node_id,
    )
    kayit["rez_id"] = rez_id
    return kayit


def rezervasyon_iptal(
    uid: str,
    rez_id: str,
    kok_dizin: str | None = None,
    node_id: str | None = None,
) -> dict[str, Any]:
    """Var olan bir rezervasyonu iptal etme olayını günlüğe yazar."""
    guvenli_rez = _guvenli_id(rez_id, "rez_id")
    payload = {"rez_id": guvenli_rez, "uid": str(uid)}
    kayit = EventLogStore.olay_ekle(
        kok_dizin=_etkin_kok(kok_dizin),
        alt_alan=_CIHAZ_ALT_ALAN,
        uid=uid,
        tip="rez_iptal",
        payload=payload,
        node_id=node_id,
    )
    kayit["rez_id"] = guvenli_rez
    return kayit


def kullanim_baslat(
    uid: str,
    cihaz_id: str,
    deney_id: str = "",
    kok_dizin: str | None = None,
    node_id: str | None = None,
) -> dict[str, Any]:
    """Cihaz kullanımını başlatır; kalibrasyonu geçmişse GLP uyarı bayrağı yazar."""
    guvenli_cihaz = _guvenli_id(cihaz_id, "cihaz_id")
    kok = _etkin_kok(kok_dizin)
    katalog = CihazKatalogStore(kok)
    cihaz = katalog.cihaz_getir(guvenli_cihaz)

    kal_gecmis = False
    kal_seviye = "yok"
    if cihaz is not None:
        kal_bilgi = kalibrasyon_durumu(cihaz)
        kal_seviye = str(kal_bilgi["seviye"])
        kal_gecmis = kal_seviye == "gecmis"
        katalog.cihaz_durum_guncelle(guvenli_cihaz, "kullanimda")

    payload = {
        "cihaz_id": guvenli_cihaz,
        "uid": str(uid),
        "deney_id": str(deney_id or "").strip(),
        "kalibrasyon_gecmis": kal_gecmis,
        "kalibrasyon_seviye": kal_seviye,
        "baslangic_iso": datetime.now(timezone.utc).isoformat(),
    }
    kayit = EventLogStore.olay_ekle(
        kok_dizin=kok,
        alt_alan=_CIHAZ_ALT_ALAN,
        uid=uid,
        tip="kullanim_baslat",
        payload=payload,
        node_id=node_id,
    )
    kayit["kalibrasyon_gecmis"] = kal_gecmis
    return kayit


def kullanim_bitir(
    uid: str,
    cihaz_id: str,
    kok_dizin: str | None = None,
    node_id: str | None = None,
) -> dict[str, Any]:
    """Cihaz kullanımını sonlandırır ve cihazı uygun durumuna döndürür."""
    guvenli_cihaz = _guvenli_id(cihaz_id, "cihaz_id")
    kok = _etkin_kok(kok_dizin)
    katalog = CihazKatalogStore(kok)
    cihaz = katalog.cihaz_getir(guvenli_cihaz)
    if cihaz is not None and cihaz.get("durum") == "kullanimda":
        katalog.cihaz_durum_guncelle(guvenli_cihaz, "musait")

    payload = {
        "cihaz_id": guvenli_cihaz,
        "uid": str(uid),
        "bitis_iso": datetime.now(timezone.utc).isoformat(),
    }
    return EventLogStore.olay_ekle(
        kok_dizin=kok,
        alt_alan=_CIHAZ_ALT_ALAN,
        uid=uid,
        tip="kullanim_bitir",
        payload=payload,
        node_id=node_id,
    )


def ariza_bildir(
    uid: str,
    cihaz_id: str,
    aciklama: str,
    kok_dizin: str | None = None,
    node_id: str | None = None,
) -> dict[str, Any]:
    """Cihaz için arıza bildirimi olayını kaydeder ve cihazı arızalı işaretler."""
    guvenli_cihaz = _guvenli_id(cihaz_id, "cihaz_id")
    temiz_aciklama = str(aciklama or "").strip()
    if not temiz_aciklama:
        raise ValueError("Arıza açıklaması boş olamaz.")

    kok = _etkin_kok(kok_dizin)
    katalog = CihazKatalogStore(kok)
    if katalog.cihaz_getir(guvenli_cihaz) is not None:
        katalog.cihaz_durum_guncelle(guvenli_cihaz, "arizali")

    payload = {
        "cihaz_id": guvenli_cihaz,
        "uid": str(uid),
        "aciklama": temiz_aciklama,
        "bildirim_iso": datetime.now(timezone.utc).isoformat(),
    }
    return EventLogStore.olay_ekle(
        kok_dizin=kok,
        alt_alan=_CIHAZ_ALT_ALAN,
        uid=uid,
        tip="ariza_bildir",
        payload=payload,
        node_id=node_id,
    )


def kalibrasyon_kaydet(
    uid: str,
    cihaz_id: str,
    tarih_iso: str,
    kok_dizin: str | None = None,
    node_id: str | None = None,
) -> dict[str, Any]:
    """Cihaz kalibrasyonunu günceller ve GLP olay günlüğüne işler."""
    guvenli_cihaz = _guvenli_id(cihaz_id, "cihaz_id")
    norm_tarih = _parse_iso_date(tarih_iso, "tarih_iso").isoformat()

    kok = _etkin_kok(kok_dizin)
    katalog = CihazKatalogStore(kok)
    if katalog.cihaz_getir(guvenli_cihaz) is not None:
        katalog.kalibrasyon_tarihi_guncelle(guvenli_cihaz, norm_tarih)

    payload = {
        "cihaz_id": guvenli_cihaz,
        "uid": str(uid),
        "tarih_iso": norm_tarih,
    }
    return EventLogStore.olay_ekle(
        kok_dizin=kok,
        alt_alan=_CIHAZ_ALT_ALAN,
        uid=uid,
        tip="kalibrasyon_kaydet",
        payload=payload,
        node_id=node_id,
    )


def _aralik_cakisiyor_mu(
    bas_a: datetime, bit_a: datetime, bas_b: datetime, bit_b: datetime
) -> bool:
    """İki yarı-açık zaman aralığının [bas, bit) kesişip kesişmediğini döner."""
    b_bas = _naive_karsilastir_dt(bas_b, bas_a.tzinfo)
    b_bit = _naive_karsilastir_dt(bit_b, bas_a.tzinfo)
    return bas_a < b_bit and b_bas < bit_a


def rezervasyonlari_birlestir(olaylar: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Rezervasyon olaylarını HLC sırasıyla deterministik olarak birleştirir."""
    sirali = sorted(olaylar, key=_olay_sirala_anahtar)
    rez_map: dict[str, dict[str, Any]] = {}
    iptal_idler: set[str] = set()

    for olay in sirali:
        tip = olay.get("tip")
        payload = olay.get("payload") or {}
        rez_id = str(payload.get("rez_id") or "").strip()
        if not rez_id:
            continue

        if tip == "rez_olustur":
            bas_iso = str(payload.get("baslangic_iso") or "")
            bit_iso = str(payload.get("bitis_iso") or "")
            try:
                bas_dt = _parse_iso_dt(bas_iso, "baslangic_iso")
                bit_dt = _parse_iso_dt(bit_iso, "bitis_iso")
            except ValueError:
                continue
            rez_map[rez_id] = {
                "rez_id": rez_id,
                "cihaz_id": str(payload.get("cihaz_id") or ""),
                "uid": str(payload.get("uid") or olay.get("uid") or ""),
                "baslangic_iso": bas_dt.isoformat(),
                "bitis_iso": bit_dt.isoformat(),
                "amac": str(payload.get("amac") or ""),
                "hlc": copy.deepcopy(olay.get("hlc") or {}),
                "event_id": str(olay.get("event_id") or ""),
                "durum": "onaylandi",
                "_bas_dt": bas_dt,
                "_bit_dt": bit_dt,
            }
        elif tip == "rez_iptal":
            iptal_idler.add(rez_id)

    for rez_id in iptal_idler:
        if rez_id in rez_map:
            rez_map[rez_id]["durum"] = "iptal"

    aktifler = [r for r in rez_map.values() if r["durum"] != "iptal"]
    aktifler.sort(key=_olay_sirala_anahtar)

    onaylananlar_by_cihaz: dict[str, list[dict[str, Any]]] = {}
    for rez in aktifler:
        cid = rez["cihaz_id"]
        mevcut_onaylilar = onaylananlar_by_cihaz.setdefault(cid, [])
        cakisti = False
        for onayli in mevcut_onaylilar:
            if _aralik_cakisiyor_mu(
                rez["_bas_dt"], rez["_bit_dt"], onayli["_bas_dt"], onayli["_bit_dt"]
            ):
                if hlc_compare(onayli["hlc"], rez["hlc"]) <= 0:
                    cakisti = True
                    break
        if cakisti:
            rez["durum"] = "cakisti"
        else:
            rez["durum"] = "onaylandi"
            mevcut_onaylilar.append(rez)

    sonuc: list[dict[str, Any]] = []
    for rez in rez_map.values():
        temiz = {k: v for k, v in rez.items() if not k.startswith("_")}
        sonuc.append(temiz)

    sonuc.sort(key=lambda r: (r["baslangic_iso"], r["cihaz_id"], r["rez_id"]))
    return sonuc


def alternatif_saat_oner(
    mevcut_rezler: list[dict[str, Any]],
    cihaz_id: str,
    sure_dk: int,
    baslangic_dt: datetime | str,
) -> list[dict[str, Any]]:
    """Çakışma durumunda aynı gün veya sonraki gün içindeki ilk 3 boş aralığı önerir."""
    sure = int(sure_dk)
    if sure <= 0:
        raise ValueError("Süre (dakika) pozitif olmalıdır.")

    bas_dt = _parse_iso_dt(baslangic_dt, "baslangic_dt")
    sonraki_gun_sonu = datetime.combine(
        bas_dt.date() + timedelta(days=2), dt_time.min, tzinfo=bas_dt.tzinfo
    )
    sure_delta = timedelta(minutes=sure)

    dolu_araliklar: list[tuple[datetime, datetime]] = []
    for rez in mevcut_rezler:
        if rez.get("cihaz_id") != cihaz_id:
            continue
        if rez.get("durum") in ("iptal", "cakisti"):
            continue
        try:
            r_bas = _naive_karsilastir_dt(
                _parse_iso_dt(rez["baslangic_iso"], "baslangic_iso"), bas_dt.tzinfo
            )
            r_bit = _naive_karsilastir_dt(
                _parse_iso_dt(rez["bitis_iso"], "bitis_iso"), bas_dt.tzinfo
            )
        except (KeyError, ValueError):
            continue
        if r_bit > bas_dt and r_bas < sonraki_gun_sonu:
            dolu_araliklar.append((r_bas, r_bit))

    dolu_araliklar.sort(key=lambda x: (x[0], x[1]))

    oneriler: list[dict[str, Any]] = []
    aday_bas = bas_dt

    while len(oneriler) < 3 and aday_bas + sure_delta <= sonraki_gun_sonu:
        aday_bit = aday_bas + sure_delta
        cakisan_bitis: datetime | None = None
        for d_bas, d_bit in dolu_araliklar:
            if aday_bas < d_bit and d_bas < aday_bit:
                cakisan_bitis = d_bit
                break
        if cakisan_bitis is not None:
            aday_bas = max(aday_bas + timedelta(minutes=1), cakisan_bitis)
            continue
        oneriler.append(
            {
                "baslangic_iso": aday_bas.isoformat(),
                "bitis_iso": aday_bit.isoformat(),
                "sure_dk": sure,
            }
        )
        aday_bas = aday_bit

    return oneriler


def _ics_metin_kacis(metin: str) -> str:
    """RFC 5545 metin alanları için özel karakterleri kaçırır."""
    return (
        str(metin or "")
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\r\n", "\\n")
        .replace("\r", "\\n")
        .replace("\n", "\\n")
    )


def _ics_tarih_bicimle(dt: datetime) -> str:
    """Datetime nesnesini RFC 5545 DTSTART/DTEND biçimine çevirir."""
    if dt.tzinfo is not None:
        return dt.astimezone(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    return dt.strftime("%Y%m%dT%H%M%S")


def rezervasyon_ics_uret(rez: dict[str, Any], cihaz_ad: str = "") -> str:
    """Rezervasyon kaydından RFC 5545 geçerli .ics takvim metni üretir."""
    rez_id = str(rez.get("rez_id") or uuid.uuid4().hex[:12])
    cihaz_id = str(rez.get("cihaz_id") or "")
    bas_dt = _parse_iso_dt(rez["baslangic_iso"], "baslangic_iso")
    bit_dt = _parse_iso_dt(rez["bitis_iso"], "bitis_iso")
    dtstamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")

    etkin_ad = str(cihaz_ad or "").strip() or cihaz_id or "Cihaz"
    amac = str(rez.get("amac") or "").strip()
    ozet = f"{etkin_ad} - {amac}" if amac else f"{etkin_ad} Rezervasyonu"
    aciklama = (
        f"Cihaz: {etkin_ad} ({cihaz_id}) | "
        f"Kullanici: {rez.get('uid', '')} | "
        f"Durum: {rez.get('durum', 'onaylandi')}"
    )
    if amac:
        aciklama += f" | Amac: {amac}"

    ics_durum = "CANCELLED" if rez.get("durum") == "iptal" else "CONFIRMED"
    satirlar = [
        "BEGIN:VCALENDAR",
        "VERSION:2.0",
        "PRODID:-//LabMate//Cihaz Rezervasyon//TR",
        "CALSCALE:GREGORIAN",
        "BEGIN:VEVENT",
        f"UID:{_ics_metin_kacis(rez_id)}@labmate.local",
        f"DTSTAMP:{dtstamp}",
        f"DTSTART:{_ics_tarih_bicimle(bas_dt)}",
        f"DTEND:{_ics_tarih_bicimle(bit_dt)}",
        f"SUMMARY:{_ics_metin_kacis(ozet)}",
        f"DESCRIPTION:{_ics_metin_kacis(aciklama)}",
        f"STATUS:{ics_durum}",
        "END:VEVENT",
        "END:VCALENDAR",
        "",
    ]
    return "\r\n".join(satirlar)


class CihazBriefingProvider:
    """Kalibrasyon uyarıları ve bugünkü onaylı rezervasyonlar için BriefingItem üretir."""

    def __init__(
        self,
        cihazlar: list[dict[str, Any]] | None = None,
        rezervasyonlar: list[dict[str, Any]] | None = None,
        kok_dizin: str | None = None,
    ) -> None:
        """İsteğe bağlı bellek içi listeler veya kök dizin ile sağlayıcıyı başlatır."""
        self._cihazlar = cihazlar
        self._rezervasyonlar = rezervasyonlar
        self._kok_dizin = kok_dizin

    def _cihaz_listesi(self) -> list[dict[str, Any]]:
        """Değerlendirilecek cihaz listesini döner."""
        if self._cihazlar is not None:
            return self._cihazlar
        return CihazKatalogStore(self._kok_dizin).tum_cihazlar()

    def _rezervasyon_listesi(self) -> list[dict[str, Any]]:
        """Değerlendirilecek birleştirilmiş rezervasyon listesini döner."""
        if self._rezervasyonlar is not None:
            return self._rezervasyonlar
        olaylar = EventLogStore.tum_olaylari_oku(
            _etkin_kok(self._kok_dizin), _CIHAZ_ALT_ALAN
        )
        return rezervasyonlari_birlestir(olaylar)

    def items(self, now_ms: int | None = None) -> list[BriefingItem]:
        """Belirtilen zaman (ms) için cihaz kalibrasyon ve rezervasyon öğelerini döner."""
        etkin_now = int(now_ms) if now_ms is not None else (time.time_ns() // 1_000_000)
        bugun = datetime.fromtimestamp(etkin_now / 1000.0).date()
        ogeler: list[BriefingItem] = []

        cihaz_ad_map: dict[str, str] = {}
        for cihaz in self._cihaz_listesi():
            cid = str(cihaz.get("cihaz_id") or "")
            ad = str(cihaz.get("ad") or cid or "Cihaz")
            if cid:
                cihaz_ad_map[cid] = ad

            kal = kalibrasyon_durumu(cihaz, bugun=bugun)
            seviye = kal["seviye"]
            if seviye in ("gecmis", "uyari_30"):
                sonraki_dt = datetime.combine(
                    date.fromisoformat(kal["sonraki_tarih"]), dt_time.min
                )
                ciddiyet = 1.0 if seviye == "gecmis" else 0.7
                neden = (
                    f"Kalibrasyon süresi geçti ({kal['kalan_gun']} gün)"
                    if seviye == "gecmis"
                    else f"Kalibrasyona {kal['kalan_gun']} gün kaldı"
                )
                ogeler.append(
                    BriefingItem(
                        id=f"cihaz_kalibrasyon:{cid}",
                        kaynak="cihaz",
                        baslik=f"{ad} — Kalibrasyon",
                        aciklama=f"Sonraki kalibrasyon: {kal['sonraki_tarih']}",
                        neden=neden,
                        ciddiyet=ciddiyet,
                        hedef_zaman_ms=int(sonraki_dt.timestamp() * 1000),
                        etiket="Kalibrasyon",
                        eylem_rotasi="cihazlar",
                    )
                )

        for rez in self._rezervasyon_listesi():
            if rez.get("durum") != "onaylandi":
                continue
            try:
                bas_dt = _parse_iso_dt(rez["baslangic_iso"], "baslangic_iso")
                bit_dt = _parse_iso_dt(rez["bitis_iso"], "bitis_iso")
            except (KeyError, ValueError):
                continue

            if not (bas_dt.date() <= bugun <= bit_dt.date()):
                continue

            cid = str(rez.get("cihaz_id") or "")
            rez_id = str(rez.get("rez_id") or "")
            ad = cihaz_ad_map.get(cid, cid or "Cihaz")
            amac = str(rez.get("amac") or "").strip()
            saat_aralik = f"{bas_dt.strftime('%H:%M')}-{bit_dt.strftime('%H:%M')}"
            aciklama = f"{saat_aralik} ({amac})" if amac else saat_aralik

            ogeler.append(
                BriefingItem(
                    id=f"cihaz_rezervasyon:{rez_id}",
                    kaynak="cihaz",
                    baslik=f"{ad} — Rezervasyon",
                    aciklama=aciklama,
                    neden="Bugünkü onaylı cihaz rezervasyonu",
                    ciddiyet=0.5,
                    hedef_zaman_ms=int(bas_dt.timestamp() * 1000),
                    etiket="Rezervasyon",
                    eylem_rotasi="cihazlar",
                )
            )

        return ogeler
