# -*- coding: utf-8 -*-
"""GS1 barkod, GTIN ve son kullanma tarihi (SKT) ayrıştırıcı.

Sadece Python stdlib kullanır; ağ veya harici bağımlılık yoktur.
Desteklenen biçimler:
- FNC1 (\\x1d) ayraçlı ham GS1-128 / GS1 DataMatrix string'leri
- Parantezli insan-okunur GS1 biçimi: (01)...(10)...(17)...(21)...
- Düz EAN-8, UPC-A (12), EAN-13, GTIN-14 barkodları
"""
from __future__ import annotations

import calendar
import re
from datetime import date

_GTIN_UZUNLUKLARI = frozenset({8, 12, 13, 14})
_AIM_ONEKLERI = ("]C1", "]d2", "]Q3", "]e0")

# Sabit uzunluklu GS1 Uygulama Tanımlayıcıları (AI -> karakter sayısı)
_SABIT_AI_UZUNLUKLARI: dict[str, int] = {
    "00": 18,
    "01": 14,
    "02": 14,
    "11": 6,
    "12": 6,
    "13": 6,
    "15": 6,
    "16": 6,
    "17": 6,
    "20": 2,
}

# Değişken uzunluklu (FNC1 veya string sonu ile biten) bilinen AI'lar
_DEGISKEN_AI_2 = frozenset({"10", "21", "22", "30", "37"})
_DEGISKEN_AI_3 = frozenset({"240", "241", "242", "250", "251", "253", "254"})
_PARANTEZLI_AI_DESI = re.compile(r"\((\d{2,4})\)([^()]*)")


def gtin_dogrula(gtin: str) -> bool:
    """GS1 Mod-10 sağlama basamağı doğrulaması (8, 12, 13, 14 hane)."""
    if not isinstance(gtin, str):
        return False
    temiz = gtin.strip()
    if len(temiz) not in _GTIN_UZUNLUKLARI or not temiz.isdigit():
        return False
    govde = temiz[:-1]
    saglama = int(temiz[-1])
    toplam = sum(
        int(hane) * (3 if indeks % 2 == 0 else 1)
        for indeks, hane in enumerate(reversed(govde))
    )
    beklenen = (10 - (toplam % 10)) % 10
    return saglama == beklenen


def gs1_skt_coz(yymmdd: str) -> str | None:
    """YYMMDD formatındaki GS1 tarihini YYYY-MM-DD'ye çevirir.

    GS1 kuralı gereği gün '00' ise ilgili ayın son günü hesaplanır.
    Geçersiz tarihlerde None döner.
    """
    if not isinstance(yymmdd, str):
        return None
    temiz = yymmdd.strip()
    if len(temiz) != 6 or not temiz.isdigit():
        return None
    yil = 2000 + int(temiz[0:2])
    ay = int(temiz[2:4])
    gun = int(temiz[4:6])
    if not 1 <= ay <= 12:
        return None
    ay_sonu = calendar.monthrange(yil, ay)[1]
    if gun == 0:
        gun = ay_sonu
    elif not 1 <= gun <= ay_sonu:
        return None
    return date(yil, ay, gun).isoformat()


def _bos_sonuc(ham: str) -> dict:
    """Varsayılan boş ayrıştırma sözlüğü üretir."""
    return {
        "ham": ham,
        "format": "bilinmeyen",
        "gtin": None,
        "gtin_gecerli": False,
        "lot": None,
        "skt": None,
        "seri_no": None,
    }


def _ai_uygula(sonuc: dict, ai: str, deger: str) -> None:
    """Ayrıştırılan AI-değer çiftini sonuç sözlüğüne işler."""
    if ai == "01" or (ai == "02" and sonuc["gtin"] is None):
        temiz = deger.strip()
        sonuc["gtin"] = temiz or None
        sonuc["gtin_gecerli"] = gtin_dogrula(temiz)
    elif ai == "10":
        sonuc["lot"] = deger.strip() or None
    elif ai == "17":
        sonuc["skt"] = gs1_skt_coz(deger)
    elif ai == "21":
        sonuc["seri_no"] = deger.strip() or None


def _parantezli_ayristir(ham: str) -> dict | None:
    """(01)...(10)... biçimindeki insan-okunur GS1 string'ini ayrıştırır."""
    if not ham.startswith("("):
        return None
    eslesmeler = _PARANTEZLI_AI_DESI.findall(ham)
    if not eslesmeler:
        return None
    sonuc = _bos_sonuc(ham)
    gecerli_sayisi = 0
    for ai, deger in eslesmeler:
        if ai in _SABIT_AI_UZUNLUKLARI or ai in _DEGISKEN_AI_2 or ai in _DEGISKEN_AI_3:
            _ai_uygula(sonuc, ai, deger)
            gecerli_sayisi += 1
    if gecerli_sayisi == 0:
        return None
    sonuc["format"] = "gs1"
    return sonuc


def _sonraki_ai_bul(metin: str, konum: int) -> tuple[str, int, bool] | None:
    """Konumdaki AI'yı, veri uzunluğunu (değişkense -1) ve sabitlik bilgisini döner."""
    kalan = metin[konum:]
    if len(kalan) < 2:
        return None
    ai2 = kalan[:2]
    if ai2 in _SABIT_AI_UZUNLUKLARI:
        return ai2, _SABIT_AI_UZUNLUKLARI[ai2], True
    if ai2 in _DEGISKEN_AI_2:
        return ai2, -1, False
    if len(kalan) >= 3 and kalan[:3] in _DEGISKEN_AI_3:
        return kalan[:3], -1, False
    if len(kalan) >= 4 and kalan[:3].isdigit() and kalan[:3] in {"310", "320", "392", "393"}:
        return kalan[:4], 6, True
    return None


def _ham_gs1_ayristir(ham: str) -> dict | None:
    """FNC1 (\\x1d) içeren veya AI önekli ham GS1 barkodunu ayrıştırır."""
    metin = ham
    for onek in _AIM_ONEKLERI:
        if metin.startswith(onek):
            metin = metin[len(onek):]
            break
    metin = metin.lstrip("\x1d")
    if not metin:
        return None

    sonuc = _bos_sonuc(ham)
    konum = 0
    uzunluk = len(metin)
    bulunan_ai = 0

    while konum < uzunluk:
        if metin[konum] == "\x1d":
            konum += 1
            continue
        bilgi = _sonraki_ai_bul(metin, konum)
        if bilgi is None:
            sonraki_gs = metin.find("\x1d", konum)
            if sonraki_gs == -1:
                break
            konum = sonraki_gs + 1
            continue

        ai, veri_uzunluk, sabit = bilgi
        konum += len(ai)
        if sabit:
            if konum + veri_uzunluk > uzunluk:
                break
            deger = metin[konum:konum + veri_uzunluk]
            konum += veri_uzunluk
        else:
            sonraki_gs = metin.find("\x1d", konum)
            bitis = sonraki_gs if sonraki_gs != -1 else uzunluk
            deger = metin[konum:bitis]
            konum = bitis + 1 if sonraki_gs != -1 else bitis

        _ai_uygula(sonuc, ai, deger)
        bulunan_ai += 1

    if bulunan_ai == 0:
        return None
    sonuc["format"] = "gs1"
    return sonuc


def gs1_ayristir(barkod: str) -> dict:
    """GS1-128 / DataMatrix, parantezli GS1 veya düz EAN/UPC barkodunu ayrıştırır."""
    ham = str(barkod or "").strip()
    if not ham:
        return _bos_sonuc(ham)

    parantezli = _parantezli_ayristir(ham)
    if parantezli is not None:
        return parantezli

    if ham.isdigit() and len(ham) in _GTIN_UZUNLUKLARI:
        sonuc = _bos_sonuc(ham)
        sonuc["format"] = "ean"
        sonuc["gtin"] = ham
        sonuc["gtin_gecerli"] = gtin_dogrula(ham)
        return sonuc

    ham_gs1 = _ham_gs1_ayristir(ham)
    if ham_gs1 is not None:
        return ham_gs1

    return _bos_sonuc(ham)
