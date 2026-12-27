# -*- coding: utf-8 -*-
"""LabMate şifresiz envanter deposu (Faz 0).

Dosya düzeni:
  ENV_ROOT/lab/envanter.json            -> lab kapsamı kayıtları
  ENV_ROOT/projeler/<pid>/envanter.json -> proje özel kayıtları

Her dosya {"kayitlar": [...]} dict'i; UTF-8, indent=2, atomik yazım
(temp + os.replace). ENV_ROOT modül seviyesinde patch edilebilir;
testlerde atandıktan sonra sifirla_cache() çağrılması gerekir.
Sadece stdlib kullanır, Qt/ağ bağımlılığı yoktur.
"""
from __future__ import annotations

import hashlib
import json
import math
import os
import re
import tempfile
import threading
import uuid
from datetime import date, datetime

APP_NAME = "LabMate"
if os.name == "nt":
    _appdata = os.getenv("APPDATA") or os.path.join(os.path.expanduser("~"), "AppData", "Roaming")
    BASE_DIR = os.path.join(_appdata, APP_NAME)
else:
    BASE_DIR = os.path.join(os.path.expanduser("~"), ".local", "share", APP_NAME)
ENV_ROOT = os.path.join(BASE_DIR, "envanter")

KAPSAM_LAB = "lab"
KAPSAM_PROJE = "proje"

_KILIT = threading.Lock()
_YAZ_KILIT = threading.Lock()
_cache = None

_GUVENLI_AD_DESI = re.compile(r"[/\\\x00\r\n\t]|\.\.")
_PID_DESI = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_-]{1,63}$")
_EID_DESI = re.compile(r"^[0-9a-f]{32}$")


def eid_normalize(eid: str) -> str:
    deger = str(eid or "").strip()
    if not deger:
        return uuid.uuid4().hex
    if _EID_DESI.fullmatch(deger):
        return deger
    return hashlib.md5(deger.encode("utf-8")).hexdigest()

GUNCELLE_ALANLARI = frozenset({
    "kapsam", "ad", "miktar", "birim", "skt", "saklama_kosulu", "lokasyon",
    "uyari_esigi", "notlar", "tarih", "proje_ids", "bagli_projeler", "silindi",
    "mol_agirligi", "formul", "cas",
})

_BIRIM_CARPAN = {
    "µl": ("hacim", 1e-6),
    "ml": ("hacim", 1e-3),
    "l": ("hacim", 1.0),
    "mg": ("kutle", 0.001),
    "g": ("kutle", 1.0),
    "kg": ("kutle", 1000.0),
    "adet": ("adet", 1.0),
    "tane": ("adet", 1.0),
}

_YOK = object()


def sifirla_cache() -> None:
    """In-memory önbelleği düşürür (sonraki okuma diske gider)."""
    global _cache
    with _KILIT:
        _cache = None


def _derin_kopya(veri):
    """dict/list yapısını özyinelemeli kopyalar."""
    if isinstance(veri, dict):
        return {k: _derin_kopya(v) for k, v in veri.items()}
    if isinstance(veri, list):
        return [_derin_kopya(v) for v in veri]
    return veri


def _sayi(deger, varsayilan=_YOK) -> float:
    """Değeri float'a çevirir; virgül ondalık kabul edilir.

    nan/inf reddedilir: varsayilan verilmişse ona düşülür, yoksa ValueError.
    """
    if isinstance(deger, bool):
        deger = int(deger)
    if isinstance(deger, (int, float)):
        sonuc = float(deger)
    else:
        metin = str(deger if deger is not None else "").strip().replace(",", ".")
        sonuc = None
        if metin:
            try:
                sonuc = float(metin)
            except ValueError:
                sonuc = None
        if sonuc is None:
            if varsayilan is _YOK:
                raise ValueError(f"Sayısal değer okunamadı: {deger!r}")
            return float(varsayilan)
    if not math.isfinite(sonuc):
        if varsayilan is _YOK:
            raise ValueError(f"Sayısal değer geçersiz (nan/inf): {deger!r}")
        return float(varsayilan)
    return sonuc


def _liste(deger) -> list[str]:
    """str listesini normalize eder (tekrarları atar, tek str kabul eder)."""
    if deger is None:
        return []
    if isinstance(deger, str):
        parcalar = [deger]
    elif isinstance(deger, (list, tuple, set)):
        parcalar = list(deger)
    else:
        raise ValueError(f"Liste bekleniyordu: {deger!r}")
    sonuc: list[str] = []
    for p in parcalar:
        s = str(p).strip()
        if s and s not in sonuc:
            sonuc.append(s)
    return sonuc


def _guvenli_ad(ad, ne: str = "pid") -> str:
    """Adın yol içinde güvenli olduğunu doğrular (traversal reddi).

    Hedef/pid kimlikleri ^[A-Za-z0-9][A-Za-z0-9_-]{1,63}$ desenine uymalı;
    'lab' pid olarak rezervdir (hedef olarak kullanılabilir).
    """
    sonuc = str(ad or "").strip()
    if not sonuc or _GUVENLI_AD_DESI.search(sonuc) or not _PID_DESI.fullmatch(sonuc):
        raise ValueError(f"Geçersiz {ne}: {ad!r}")
    if ne == "pid" and sonuc == KAPSAM_LAB:
        raise ValueError(f"Rezerv {ne} reddedildi: {ad!r}")
    return sonuc


def _birim_anahtar(birim: str) -> str:
    """Birim adını eşleştirme için normalize eder (µ varyantları dahil)."""
    return str(birim or "").strip().casefold().replace("μ", "µ")


def _birim_donusumu(miktar: float, kaynak_birim: str, hedef_birim: str) -> float:
    """Aynı ailede (hacim/kütle/adet) birimleri basit çarpanla dönüştürür."""
    anahtar_k = _birim_anahtar(kaynak_birim)
    anahtar_h = _birim_anahtar(hedef_birim)
    if anahtar_k == anahtar_h:
        return miktar
    carpan_k = _BIRIM_CARPAN.get(anahtar_k)
    carpan_h = _BIRIM_CARPAN.get(anahtar_h)
    if carpan_k is None or carpan_h is None or carpan_k[0] != carpan_h[0]:
        raise ValueError(f"Uyumsuz birim: {kaynak_birim!r} -> {hedef_birim!r}")
    return miktar * carpan_k[1] / carpan_h[1]


def hedef_yolu(hedef: str) -> str:
    """hedef ('lab' | pid) için envanter dosya yolunu döndürür."""
    ad = _guvenli_ad(hedef, "hedef")
    if ad == KAPSAM_LAB:
        return os.path.join(ENV_ROOT, "lab", "envanter.json")
    return os.path.join(ENV_ROOT, "projeler", ad, "envanter.json")


def _kaynak_yolu(kaynak: str) -> str:
    """kaynak alanı ('lab' | 'projeler/<pid>') için dosya yolunu döndürür."""
    if kaynak == KAPSAM_LAB:
        return hedef_yolu(KAPSAM_LAB)
    if str(kaynak or "").startswith("projeler/"):
        return hedef_yolu(kaynak.split("/", 1)[1])
    raise ValueError(f"Geçersiz kaynak: {kaynak!r}")


def _kaynagi_hesapla(dosya_yolu: str) -> str:
    """Dosya yolundan kaynak alanını hesaplar."""
    relativ = os.path.relpath(os.path.abspath(dosya_yolu), os.path.abspath(ENV_ROOT))
    parcalar = relativ.split(os.sep)
    if parcalar and parcalar[0] == "lab":
        return KAPSAM_LAB
    if len(parcalar) >= 2 and parcalar[0] == "projeler":
        return f"projeler/{parcalar[1]}"
    raise ValueError(f"ENV_ROOT dışı envanter dosyası: {dosya_yolu}")


def _dosya_kontrol(dosya_yolu: str) -> str:
    """Yolun ENV_ROOT altında olduğunu doğrular; değilse ValueError."""
    kok = os.path.realpath(os.path.abspath(ENV_ROOT))
    gercek = os.path.realpath(os.path.abspath(dosya_yolu))
    if gercek != kok and not gercek.startswith(kok + os.sep):
        raise ValueError(f"ENV_ROOT dışı yol reddedildi: {dosya_yolu}")
    return dosya_yolu


def _dosyadan_oku(dosya_yolu: str) -> list[dict]:
    """envanter.json dosyasından kayıt listesini okur; yok/hatalıysa []."""
    _dosya_kontrol(dosya_yolu)
    if not os.path.isfile(dosya_yolu):
        return []
    try:
        with open(dosya_yolu, encoding="utf-8") as f:
            veri = json.load(f)
    except (OSError, ValueError):
        return []
    if isinstance(veri, dict):
        veri = veri.get("kayitlar") or []
    if not isinstance(veri, list):
        return []
    return [k for k in veri if isinstance(k, dict)]


def _dosyaya_yaz(dosya_yolu: str, kayitlar: list[dict]) -> None:
    """Kayıtları atomik yazar ve önbelleği düşürür (dizin mode 0o700)."""
    _dosya_kontrol(dosya_yolu)
    dizin = os.path.dirname(dosya_yolu) or "."
    os.makedirs(dizin, exist_ok=True, mode=0o700)
    fd, gecici = tempfile.mkstemp(dir=dizin, suffix=".tmp")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            yazilacak = [
                {k: v for k, v in kayit.items() if k != "kaynak"}
                for kayit in kayitlar
            ]
            json.dump(
                {"kayitlar": yazilacak}, f,
                ensure_ascii=False, indent=2, allow_nan=False,
            )
            f.flush()
            os.fsync(f.fileno())
        os.replace(gecici, dosya_yolu)
    except BaseException:
        try:
            os.remove(gecici)
        except OSError:
            pass
        raise
    sifirla_cache()


def _disktenoku() -> dict[str, dict]:
    """Lab ve tüm proje dosyalarını eid -> kaynak dolu kayıt olarak birleştirir."""
    sonuc: dict[str, dict] = {}
    for kayit in _dosyadan_oku(hedef_yolu(KAPSAM_LAB)):
        eid = str(kayit.get("eid") or "").strip()
        if eid:
            kayit["kaynak"] = KAPSAM_LAB
            sonuc[eid] = kayit
    proje_kok = os.path.join(ENV_ROOT, "projeler")
    if os.path.isdir(proje_kok):
        for pid in sorted(os.listdir(proje_kok)):
            yol = os.path.join(proje_kok, pid, "envanter.json")
            if not os.path.isfile(yol):
                continue
            for kayit in _dosyadan_oku(yol):
                eid = str(kayit.get("eid") or "").strip()
                if eid:
                    kayit["kaynak"] = f"projeler/{pid}"
                    sonuc[eid] = kayit
    return sonuc


def tumunu_oku(silinmis: bool = False) -> dict[str, dict]:
    """Lab + tüm proje dosyalarını birleştirir; 'kaynak' dolu kopya döndürür.

    silinmis=False (varsayılan): 'silindi' tombstone'lu kayıtlar atlanır.
    silinmis=True: merge/tombstone işlemleri için tüm kayıtlar döner.
    """
    global _cache
    with _KILIT:
        if _cache is None:
            _cache = _disktenoku()
        kopya = _derin_kopya(_cache)
    if silinmis:
        return kopya
    return {eid: k for eid, k in kopya.items() if not k.get("silindi")}


def _eid_bul(eid: str, hedef: str | None = None) -> tuple[str, list[dict], dict]:
    """eid kaydını (dosya_yolu, dosya_listesi, kayıt) üçlüsü olarak bulur."""
    temiz = str(eid or "").strip()
    if not temiz:
        raise ValueError("eid gerekli")
    kayit_map = tumunu_oku()
    if temiz not in kayit_map:
        raise ValueError(f"Kayıt bulunamadı: {temiz}")
    if hedef is not None:
        yol = hedef_yolu(hedef)
    else:
        yol = _kaynak_yolu(kayit_map[temiz].get("kaynak") or "")
    kayitlar = _dosyadan_oku(yol)
    for kayit in kayitlar:
        if str(kayit.get("eid") or "") == temiz:
            return yol, kayitlar, kayit
    raise ValueError(f"Kayıt {temiz} hedef dosyada yok: {yol}")


def gorunur(
    kayit: dict,
    proje_pid: str,
    user_name: str = "",
    kullanicinin_projeleri: set[str] | None = None,
) -> bool:
    """kayit'in proje_pid kapsamında görünür olup olmadığını söyler.

    Sahip/üyelik kontrolü bu fonksiyonun dışındadır; user_name yalnızca
    imza uyumluluğu içindir. kapsam=lab kayıtları, pid kaydın
    proje_ids/bagli_projeler listelerindeyse veya kullanicinin_projeleri
    içindeyse görünür; küme verilmezse lab kayıtları sınırsız görünür.
    kapsam=proje kayıtları yalnızca proje_ids ∪ bagli_projeler ile sınırlı.
    """
    if not isinstance(kayit, dict) or not proje_pid:
        return False
    bagli = set(_liste(kayit.get("proje_ids"))) | set(_liste(kayit.get("bagli_projeler")))
    if proje_pid in bagli:
        return True
    if (kayit.get("kapsam") or KAPSAM_PROJE) == KAPSAM_LAB:
        if kullanicinin_projeleri is None:
            return True
        return proje_pid in kullanicinin_projeleri
    return False


def uyari_gerekir(kayit: dict) -> bool:
    """Eşik açık (0 < uyari_esigi) ve miktar eşikte/in altındaysa True."""
    if not isinstance(kayit, dict):
        return False
    esik = _sayi(kayit.get("uyari_esigi"), varsayilan=0.0)
    if not esik > 0:
        return False
    return _sayi(kayit.get("miktar"), varsayilan=0.0) <= esik


def dusme_hedefi(
    proje_pid: str,
    malzeme_env_id: str | None,
    malzeme_ad: str,
    kullanicinin_projeleri: set[str] | None = None,
) -> tuple[dict, str] | None:
    """Düşülecek (kayit, dosya_yolu) çiftini bulur; bulunamazsa None.

    Arama sırası: görünür kapsam=proje (eid öncelik, sonra ad casefold),
    ardından görünür kapsam=lab aynı sırayla. Kümeler verilmişse proje_pid
    üyelik kontrolünden de geçmelidir (üyelik yoksa None).
    """
    if not proje_pid:
        return None
    if kullanicinin_projeleri is not None and str(proje_pid) not in {
        str(x) for x in kullanicinin_projeleri
    }:
        return None
    eslesmeler: list[tuple[dict, str]] = []
    for kayit in tumunu_oku().values():
        kaynak = str(kayit.get("kaynak") or "")
        if not kaynak:
            continue
        if gorunur(kayit, proje_pid, kullanicinin_projeleri=kullanicinin_projeleri):
            eslesmeler.append((kayit, _kaynak_yolu(kaynak)))
    eid_hedef = str(malzeme_env_id or "").strip()
    ad_hedef = str(malzeme_ad or "").strip().casefold()
    for kapsam in (KAPSAM_PROJE, KAPSAM_LAB):
        grup = [x for x in eslesmeler if (x[0].get("kapsam") or KAPSAM_PROJE) == kapsam]
        if eid_hedef:
            for kayit, yol in grup:
                if str(kayit.get("eid") or "") == eid_hedef:
                    return kayit, yol
        if ad_hedef:
            for kayit, yol in grup:
                if str(kayit.get("ad") or "").strip().casefold() == ad_hedef:
                    return kayit, yol
    return None


def azalt(dosya_yolu: str, eid: str, miktar: float, birim: str) -> dict:
    """Kaydın miktarını düşürür; negatife düşerse 0.0'a kısıtlar.

    Birim yalnızca aynı ailede dönüştürülür (adet/tane, mg/g/kg,
    µL/mL/L); aileler arası geçiş ValueError. Döner dict:
    {"yeni_miktar": float, "kisitli": bool, "kayit": dict}
    """
    _dosya_kontrol(dosya_yolu)
    with _YAZ_KILIT:
        kayitlar = _dosyadan_oku(dosya_yolu)
        hedef = next(
            (k for k in kayitlar if str(k.get("eid") or "") == str(eid).strip()), None
        )
        if hedef is None:
            raise ValueError(f"Kayıt bulunamadı: {eid}")
        dusulecek = _sayi(miktar)
        if dusulecek < 0:
            raise ValueError("miktar negatif olamaz")
        donusumlu = _birim_donusumu(dusulecek, birim, hedef.get("birim") or "")
        yeni = _sayi(hedef.get("miktar"), varsayilan=0.0) - donusumlu
        kisitli = yeni < 0
        if kisitli:
            yeni = 0.0
        hedef["miktar"] = yeni
        hedef["guncelleme"] = datetime.now().isoformat(timespec="seconds")
        _dosyaya_yaz(dosya_yolu, kayitlar)
        return {"yeni_miktar": yeni, "kisitli": kisitli, "kayit": _derin_kopya(hedef)}


def ekle(kayit: dict, hedef: str) -> dict:
    """kayit'ı hedef ('lab' | pid) dosyasına ekler; normalize edilmiş kaydı döndürür.

    eid verilmemişse üretilir; kapsam hedeften türetilir; hedef pid ise
    proje_ids'e eklenir. Aynı eid ikinci kez eklenemez.
    """
    if not isinstance(kayit, dict):
        raise ValueError("kayit dict olmalı")
    hedef_ad = _guvenli_ad(hedef, "hedef")
    yol = hedef_yolu(hedef_ad)
    ad = str(kayit.get("ad") or "").strip()
    if not ad:
        raise ValueError("ad boş olamaz")
    eid = str(kayit.get("eid") or "").strip() or uuid.uuid4().hex
    kapsam = kayit.get("kapsam")
    if kapsam not in (KAPSAM_LAB, KAPSAM_PROJE):
        kapsam = KAPSAM_LAB if hedef_ad == KAPSAM_LAB else KAPSAM_PROJE
    proje_ids = _liste(kayit.get("proje_ids"))
    if hedef_ad != KAPSAM_LAB and hedef_ad not in proje_ids:
        proje_ids.append(hedef_ad)
    simdi = datetime.now().isoformat(timespec="seconds")
    # Uzak/aktarılan kaydın guncelleme damgası korunur: pull'da ekleme anına
    # sıfırlanırsa LWW (newest-wins) bozulur, uzak silme/güncelleme kaybedilir.
    guncelleme = str(kayit.get("guncelleme") or "").strip()
    if guncelleme:
        try:
            datetime.fromisoformat(guncelleme)
        except ValueError:
            guncelleme = ""
    yeni = {
        "eid": eid,
        "ad": ad,
        "miktar": _sayi(kayit.get("miktar")),
        "birim": str(kayit.get("birim") or ""),
        "skt": str(kayit.get("skt") or ""),
        "saklama_kosulu": str(kayit.get("saklama_kosulu") or ""),
        "lokasyon": str(kayit.get("lokasyon") or ""),
        "uyari_esigi": _sayi(kayit.get("uyari_esigi"), varsayilan=0.0),
        "notlar": str(kayit.get("notlar") or ""),
        "tarih": str(kayit.get("tarih") or "").strip() or date.today().isoformat(),
        "kapsam": kapsam,
        "sahip": str(kayit.get("sahip") or ""),
        "proje_ids": proje_ids,
        "bagli_projeler": _liste(kayit.get("bagli_projeler")),
        "olusturma": str(kayit.get("olusturma") or "").strip() or simdi,
        "guncelleme": guncelleme or simdi,
    }
    # Uzak tombstone (silindi) alanı da kopyalanır; aksi halde uzak silme
    # kaybedilir ve silinmiş kayıt pull'da yeniden dirilir.
    silindi = str(kayit.get("silindi") or "").strip()
    if silindi:
        yeni["silindi"] = silindi
    # Opsiyonel kimyasal alanları (guncelle_allowlist ile uyumlu): yalnız
    # dolu gelirse kayda eklenir; boş/null kayıt şişirilmez.
    for _ek_alan in ("mol_agirligi", "formul", "cas"):
        _deger = kayit.get(_ek_alan)
        if _deger is not None and str(_deger).strip() != "":
            yeni[_ek_alan] = _deger
    with _YAZ_KILIT:
        if eid in tumunu_oku():
            raise ValueError(f"eid zaten kayıtlı: {eid}")
        kayitlar = _dosyadan_oku(yol)
        kayitlar.append(yeni)
        _dosyaya_yaz(yol, kayitlar)
    return _derin_kopya(yeni)


def guncelle(
    eid: str,
    alanlar: dict,
    hedef: str | None = None,
    guncelleme_zamani: str | None = None,
) -> dict:
    """eid kaydını alanlar ile günceller; hedef verilmezse kaynak dosyadan bulur.

    eid, kaynak, olusturma ve guncelleme alanları değiştirilemez (ValueError);
    allowlist dışındaki bilinmeyen alanlar yazılmaz. kapsam değişirse kayıt
    yeni kapsamın dosyasına taşınır (aynı eid, atomik dosya yazımlarıyla).

    guncelleme_zamani: verilirse ve geçerli ISO ise `guncelleme` alanına O
    değer yazılır (merge'de uzak damga korunur → LWW bozulmaz); None/geçersiz
    → şimdi. `gasp` kontrolü yalnız `alanlar` dict'ine bakar (bu parametre
    kapsam dışıdır); varsayılan davranış (None → şimdi) değişmez.
    """
    if not str(eid or "").strip():
        raise ValueError("eid gerekli")
    if not isinstance(alanlar, dict) or not alanlar:
        raise ValueError("alanlar boş olamaz")
    gasp = {"eid", "kaynak", "olusturma", "guncelleme"} & set(alanlar)
    if gasp:
        raise ValueError(f"Değiştirilemez alanlar: {sorted(gasp)}")
    damga = str(guncelleme_zamani or "").strip()
    if damga:
        try:
            datetime.fromisoformat(damga)
        except ValueError:
            damga = ""   # geçersiz uzak damga → şimdiye düş (ekle ile aynı)
    with _YAZ_KILIT:
        yol, kayitlar, hedef_k = _eid_bul(eid, hedef)
        kapsam_degisti = "kapsam" in alanlar
        for alan, deger in alanlar.items():
            if alan not in GUNCELLE_ALANLARI:
                continue
            if alan in ("miktar", "uyari_esigi"):
                hedef_k[alan] = _sayi(deger, varsayilan=0.0) if alan == "uyari_esigi" else _sayi(deger)
            elif alan == "ad":
                ad = str(deger or "").strip()
                if not ad:
                    raise ValueError("ad boş olamaz")
                hedef_k[alan] = ad
            elif alan in ("proje_ids", "bagli_projeler"):
                hedef_k[alan] = _liste(deger)
            elif alan == "kapsam":
                if deger not in (KAPSAM_LAB, KAPSAM_PROJE):
                    raise ValueError(f"Geçersiz kapsam: {deger!r}")
                hedef_k[alan] = deger
            else:
                hedef_k[alan] = deger
        # Uzak damga (guncelleme_zamani) korunur: merge'de "şimdi"ye çekmek
        # LWW (newest-wins) kaybına yol açar; verilmediyse davranış eskisi gibi.
        hedef_k["guncelleme"] = damga or datetime.now().isoformat(timespec="seconds")
        yeni_yol = yol
        if kapsam_degisti:
            if (hedef_k.get("kapsam") or KAPSAM_PROJE) == KAPSAM_LAB:
                yeni_yol = hedef_yolu(KAPSAM_LAB)
            else:
                pid_ilk = _liste(hedef_k.get("proje_ids"))
                if pid_ilk:
                    yeni_yol = hedef_yolu(pid_ilk[0])
        if yeni_yol != yol:
            _dosya_kontrol(yeni_yol)
            diger = _dosyadan_oku(yeni_yol)
            if not any(str(k.get("eid") or "") == eid for k in diger):
                diger.append({k: v for k, v in hedef_k.items() if k != "kaynak"})
            _dosyaya_yaz(yeni_yol, diger)
            kalan = [k for k in kayitlar if str(k.get("eid") or "") != eid]
            _dosyaya_yaz(yol, kalan)
        else:
            _dosyaya_yaz(yol, kayitlar)
        return _derin_kopya(hedef_k)


def sil(eid: str) -> bool:
    """eid kaydını dosyasından siler; kayıt yoksa False döndürür."""
    temiz = str(eid or "").strip()
    if not temiz:
        return False
    with _YAZ_KILIT:
        kayit_map = tumunu_oku()
        if temiz not in kayit_map:
            return False
        yol = _kaynak_yolu(kayit_map[temiz].get("kaynak") or "")
        kayitlar = _dosyadan_oku(yol)
        kalan = [k for k in kayitlar if str(k.get("eid") or "") != temiz]
        if len(kalan) == len(kayitlar):
            return False
        _dosyaya_yaz(yol, kalan)
        return True


def tombstone(eid: str) -> bool:
    """Kayda 'silindi: ISO' yazar (senkron merge'in görmesi için).

    Kayıt yoksa False; zaten tombstone'lusa zaman damgasını günceller (True).
    tumunu_oku() varsayılan olarak tombstone'ları atlar.
    """
    temiz = str(eid or "").strip()
    if not temiz:
        return False
    with _YAZ_KILIT:
        kayit_map = tumunu_oku(silinmis=True)
        if temiz not in kayit_map:
            return False
        yol = _kaynak_yolu(kayit_map[temiz].get("kaynak") or "")
        kayitlar = _dosyadan_oku(yol)
        hedef_k = next(
            (k for k in kayitlar if str(k.get("eid") or "") == temiz), None
        )
        if hedef_k is None:
            return False
        simdi = datetime.now().isoformat(timespec="seconds")
        hedef_k["silindi"] = simdi
        hedef_k["guncelleme"] = simdi
        _dosyaya_yaz(yol, kayitlar)
        return True


def bagla(eid: str, pid: str) -> dict:
    """kayda pid'i bagli_projeler üzerinden bağlar (tekrarsız); kaydı döndürür."""
    guvenli = _guvenli_ad(pid, "pid")
    with _YAZ_KILIT:
        yol, kayitlar, kayit = _eid_bul(eid)
        bagli = _liste(kayit.get("bagli_projeler"))
        if guvenli not in bagli:
            bagli.append(guvenli)
            kayit["bagli_projeler"] = bagli
            kayit["guncelleme"] = datetime.now().isoformat(timespec="seconds")
            _dosyaya_yaz(yol, kayitlar)
        return _derin_kopya(kayit)


def cikar_bag(eid: str, pid: str) -> dict:
    """kayıttan pid'i bagli_projeler listesinden çıkarır; kaydı döndürür."""
    guvenli = _guvenli_ad(pid, "pid")
    with _YAZ_KILIT:
        yol, kayitlar, kayit = _eid_bul(eid)
        bagli = _liste(kayit.get("bagli_projeler"))
        if guvenli in bagli:
            bagli.remove(guvenli)
            kayit["bagli_projeler"] = bagli
            kayit["guncelleme"] = datetime.now().isoformat(timespec="seconds")
            _dosyaya_yaz(yol, kayitlar)
        return _derin_kopya(kayit)


def migrate_projects_to_store(projeler: dict, kime_ait_kapsam: str = "proje") -> int:
    """Eski p['envanter'] listelerini yeni şemaya taşır; taşınan kayıt sayısı.

    Idempotent: eid yoksa üretir, p['envanter_migrated'] işaretli projeleri
    atlar, taşınan kaydı p['envanter'] listesinden siler.
    """
    if kime_ait_kapsam not in (KAPSAM_LAB, KAPSAM_PROJE):
        raise ValueError(f"Geçersiz kapsam: {kime_ait_kapsam!r}")
    if not isinstance(projeler, dict):
        raise ValueError("projeler dict olmalı")
    toplam = 0
    simdi = datetime.now().isoformat(timespec="seconds")
    bugun = date.today().isoformat()
    with _YAZ_KILIT:
        for anahtar, p in projeler.items():
            if not isinstance(p, dict) or p.get("envanter_migrated"):
                continue
            pid = _guvenli_ad(str(p.get("id") or anahtar), "proje id")
            eski = p.get("envanter")
            eski = eski if isinstance(eski, list) else []
            yol = hedef_yolu(pid)
            mevcut = _dosyadan_oku(yol)
            mevcut_eids = {str(k.get("eid") or "") for k in mevcut}
            eklenen = []
            for kayit in eski:
                if not isinstance(kayit, dict):
                    continue
                eid = eid_normalize(kayit.get("eid"))
                if eid in mevcut_eids:
                    continue
                mevcut_eids.add(eid)
                eklenen.append({
                    "eid": eid,
                    "ad": str(kayit.get("ad") or "").strip(),
                    "miktar": _sayi(kayit.get("miktar"), varsayilan=0.0),
                    "birim": str(kayit.get("birim") or ""),
                    "skt": str(kayit.get("skt") or ""),
                    "saklama_kosulu": str(kayit.get("saklama_kosulu") or "Belirtilmemiş"),
                    "lokasyon": str(kayit.get("lokasyon") or ""),
                    "uyari_esigi": _sayi(kayit.get("uyari_esigi"), varsayilan=0.0),
                    "notlar": str(kayit.get("notlar") or ""),
                    "tarih": str(kayit.get("tarih") or "").strip() or bugun,
                    "kapsam": kime_ait_kapsam,
                    "sahip": str(kayit.get("sahip") or ""),
                    "proje_ids": [pid],
                    "bagli_projeler": _liste(kayit.get("bagli_projeler")),
                    "olusturma": str(kayit.get("olusturma") or "").strip() or simdi,
                    "guncelleme": simdi,
                })
            if eklenen:
                _dosyaya_yaz(yol, mevcut + eklenen)
                toplam += len(eklenen)
            p.pop("envanter", None)
            p["envanter_migrated"] = True
    return toplam
