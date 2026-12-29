"""Klasik laboratuvar deney analizi ve eğri uydurma modülü.

Yapay zekâ bağımlılığı olmadan yalnızca NumPy, SciPy ve standart kütüphane
kullanarak plaka blank düzeltmesi, standart eğri uydurma (doğrusal / 4PL),
bilinmeyen konsantrasyon kestirimi ve qPCR 2^(-ddCt) analizini gerçekleştirir.
"""

from __future__ import annotations

import math
from collections import defaultdict
from typing import Any

import numpy as np
from scipy import optimize, stats


def plaka_blank_cikar(
    matris: list[list[float]],
    blank_degerler: list[float],
    sifira_kirp: bool = True,
) -> dict[str, Any]:
    """Plaka matrisinden blank ortalamasını çıkarır ve özet istatistik döner.

    Args:
        matris: 2B sayısal plaka okuma matrisi.
        blank_degerler: Blank kuyularından okunan değerler listesi.
        sifira_kirp: True ise negatif değerler 0.0'a kırpılır.

    Returns:
        Düzeltilmiş matris, blank ortalaması ve min/max/ortalama istatistikleri.
    """
    if not matris or not matris[0]:
        raise ValueError("Plaka matrisi boş olamaz.")
    if not blank_degerler:
        raise ValueError("Blank değerleri listesi boş olamaz.")

    blank_arr = np.asarray(blank_degerler, dtype=float)
    if not np.all(np.isfinite(blank_arr)):
        raise ValueError("Blank değerleri sonlu sayılar olmalıdır.")

    matris_arr = np.asarray(matris, dtype=float)
    if matris_arr.ndim != 2:
        raise ValueError("Plaka matrisi 2 boyutlu olmalıdır.")
    if not np.all(np.isfinite(matris_arr)):
        raise ValueError("Plaka matrisi sonlu sayılar içermelidir.")

    blank_ort = float(np.mean(blank_arr))
    duzeltilmis = matris_arr - blank_ort
    if sifira_kirp:
        duzeltilmis = np.clip(duzeltilmis, 0.0, None)

    return {
        "matris": duzeltilmis.tolist(),
        "blank_ortalama": blank_ort,
        "min": float(np.min(duzeltilmis)),
        "max": float(np.max(duzeltilmis)),
        "ortalama": float(np.mean(duzeltilmis)),
    }


def _dort_pl_fonksiyonu(x: np.ndarray, a: float, b: float, c: float, d: float) -> np.ndarray:
    """4 parametreli lojistik (4PL) eğri denklemi: d + (a - d) / (1 + (x / c)^b)."""
    x_arr = np.asarray(x, dtype=float)
    with np.errstate(divide="ignore", invalid="ignore", over="ignore"):
        oran = np.where(
            x_arr <= 0.0,
            np.where(b >= 0.0, 0.0, np.inf),
            np.power(x_arr / c, b),
        )
        return np.where(np.isinf(oran), d, d + (a - d) / (1.0 + oran))


def _dogrusal_egri_uydur(x_arr: np.ndarray, y_arr: np.ndarray) -> dict[str, Any]:
    """Doğrusal regresyon, R², LOD ve LOQ hesaplar."""
    if len(x_arr) < 2:
        raise ValueError("Doğrusal eğri uydurma için en az 2 nokta gereklidir.")
    if np.all(x_arr == x_arr[0]):
        raise ValueError("Tüm x değerleri aynı; doğrusal regresyon hesaplanamaz.")

    sonuc = stats.linregress(x_arr, y_arr)
    egim = float(sonuc.slope)
    kesim = float(sonuc.intercept)
    r2 = float(sonuc.rvalue**2)

    n = len(x_arr)
    if n > 2:
        y_tahmin = egim * x_arr + kesim
        sy = float(np.sqrt(np.sum((y_arr - y_tahmin) ** 2) / (n - 2)))
    else:
        sy = 0.0

    if abs(egim) > 0.0:
        lod: float | None = float(3.3 * sy / abs(egim))
        loq: float | None = float(10.0 * sy / abs(egim))
    else:
        lod = None
        loq = None

    sayisal_alanlar = [egim, kesim, r2, sy]
    if lod is not None:
        sayisal_alanlar.append(lod)
    if loq is not None:
        sayisal_alanlar.append(loq)
    if not all(math.isfinite(deger) for deger in sayisal_alanlar):
        raise ValueError("Doğrusal eğri uydurma sonucu sonlu olmayan (NaN/Inf) değer üretti.")

    return {
        "model": "linear",
        "egim": egim,
        "kesim": kesim,
        "r2": r2,
        "lod": lod,
        "loq": loq,
        "sy": sy,
    }


def _dort_pl_egri_uydur(x_arr: np.ndarray, y_arr: np.ndarray) -> dict[str, Any]:
    """4 parametreli lojistik (4PL) eğri uydurma ve R² hesaplar."""
    if len(x_arr) < 4:
        raise ValueError("4PL eğri uydurma için en az 4 nokta gereklidir.")
    if np.any(x_arr < 0.0):
        raise ValueError("4PL modeli için x değerleri negatif olamaz.")

    pozitif_x = x_arr[x_arr > 0.0]
    if len(pozitif_x) == 0:
        raise ValueError("4PL modeli için en az bir pozitif x değeri gereklidir.")

    idx_min = int(np.argmin(x_arr))
    idx_max = int(np.argmax(x_arr))
    a0 = float(y_arr[idx_min])
    d0 = float(y_arr[idx_max])
    c0 = float(np.median(pozitif_x))
    b0 = 1.0

    alt_sinir = [-np.inf, -20.0, 1e-12, -np.inf]
    ust_sinir = [np.inf, 20.0, np.inf, np.inf]

    try:
        parametreler, _ = optimize.curve_fit(
            _dort_pl_fonksiyonu,
            x_arr,
            y_arr,
            p0=[a0, b0, c0, d0],
            bounds=(alt_sinir, ust_sinir),
            maxfev=10000,
        )
    except RuntimeError as exc:
        raise ValueError(f"4PL eğri uydurma yakınsamadı: {exc}") from exc

    a, b, c, d = (float(p) for p in parametreler)

    y_tahmin = _dort_pl_fonksiyonu(x_arr, a, b, c, d)
    ss_res = float(np.sum((y_arr - y_tahmin) ** 2))
    ss_tot = float(np.sum((y_arr - np.mean(y_arr)) ** 2))
    r2 = float(1.0 - (ss_res / ss_tot) if ss_tot > 0.0 else 1.0)

    if not all(math.isfinite(deger) for deger in (a, b, c, d, r2)):
        raise ValueError("4PL eğri uydurma sonucu sonlu olmayan (NaN/Inf) değer üretti.")

    return {
        "model": "4pl",
        "a": a,
        "b": b,
        "c": c,
        "d": d,
        "r2": r2,
    }


def standart_egri_uydur(x: list[float], y: list[float], model: str = "linear") -> dict[str, Any]:
    """Standart kalibrasyon verilerine doğrusal veya 4PL eğri uydurur.

    Args:
        x: Bilinen konsantrasyon değerleri.
        y: Ölçülen sinyal/absorbans değerleri.
        model: "linear" veya "4pl".

    Returns:
        Uydurulan model parametreleri ve R² (doğrusal modelde ayrıca LOD/LOQ).
    """
    if len(x) != len(y):
        raise ValueError("x ve y listeleri aynı uzunlukta olmalıdır.")

    x_arr = np.asarray(x, dtype=float)
    y_arr = np.asarray(y, dtype=float)
    if not (np.all(np.isfinite(x_arr)) and np.all(np.isfinite(y_arr))):
        raise ValueError("x ve y değerleri sonlu sayılar olmalıdır.")

    model_norm = model.strip().lower()
    if model_norm == "linear":
        return _dogrusal_egri_uydur(x_arr, y_arr)
    if model_norm == "4pl":
        return _dort_pl_egri_uydur(x_arr, y_arr)

    raise ValueError(f"Desteklenmeyen eğri modeli: '{model}'. 'linear' veya '4pl' kullanın.")


def _ters_dogrusal(egri: dict[str, Any], y_val: float) -> float | None:
    """Doğrusal eğriden ters konsantrasyon hesaplar."""
    egim = float(egri["egim"])
    kesim = float(egri["kesim"])
    if egim == 0.0:
        return None
    sonuc = (y_val - kesim) / egim
    return float(sonuc) if math.isfinite(sonuc) else None


def _ters_4pl(egri: dict[str, Any], y_val: float) -> float | None:
    """4PL eğrisinden ters konsantrasyon hesaplar."""
    a = float(egri["a"])
    b = float(egri["b"])
    c = float(egri["c"])
    d = float(egri["d"])

    if b == 0.0 or c <= 0.0:
        return None
    if y_val == a and b > 0.0:
        return 0.0

    payda = y_val - d
    if payda == 0.0:
        return None

    oran = (a - y_val) / payda
    if oran <= 0.0:
        return None

    try:
        sonuc = c * (oran ** (1.0 / b))
    except (OverflowError, ValueError):
        return None
    return float(sonuc) if math.isfinite(sonuc) else None


def bilinmeyen_hesapla(egri: dict[str, Any], y_degerleri: list[float]) -> list[float | None]:
    """Uydurulan standart eğriden ölçülen y değerleri için konsantrasyon tahmin eder.

    Args:
        egri: `standart_egri_uydur` tarafından döndürülen model sözlüğü.
        y_degerleri: Konsantrasyonu hesaplanacak sinyal değerleri.

    Returns:
        Her y değeri için tahmin edilen konsantrasyon (aralık dışıysa None).
    """
    model = str(egri.get("model", "")).strip().lower()
    if model not in ("linear", "4pl"):
        raise ValueError(f"Geçersiz eğri modeli: '{model}'.")

    cozucu = _ters_dogrusal if model == "linear" else _ters_4pl
    sonuclar: list[float | None] = []

    for y in y_degerleri:
        if y is None or isinstance(y, bool):
            sonuclar.append(None)
            continue
        try:
            y_val = float(y)
        except (TypeError, ValueError):
            sonuclar.append(None)
            continue
        if not math.isfinite(y_val):
            sonuclar.append(None)
            continue
        sonuclar.append(cozucu(egri, y_val))

    return sonuclar


def qpcr_ddct_hesapla(
    olcumler: list[dict[str, Any]],
    kontrol_grubu: str,
    referans_gen: str,
) -> list[dict[str, Any]]:
    """qPCR ölçümleri için 2^(-ddCt) rölatif gen ekspresyonu hesaplar.

    Args:
        olcumler: [{"ornek": str, "grup": str, "gen": str, "ct": float}] listesi.
        kontrol_grubu: Kalibratör kontrol grubunun adı.
        referans_gen: Normalizasyon için housekeeping referans gen adı.

    Returns:
        Her (örnek, grup, gen) için ortalama Ct, delta_ct, delta_delta_ct ve kat_degisimi.
    """
    if not olcumler:
        return []

    kontrol_grubu = str(kontrol_grubu).strip()
    referans_gen = str(referans_gen).strip()

    tekrarlar: dict[tuple[str, str, str], list[float]] = defaultdict(list)
    for kayit in olcumler:
        ornek = str(kayit["ornek"]).strip()
        grup = str(kayit["grup"]).strip()
        gen = str(kayit["gen"]).strip()
        ct = float(kayit["ct"])
        if not math.isfinite(ct):
            raise ValueError(f"Geçersiz Ct değeri: {kayit}")
        tekrarlar[(ornek, grup, gen)].append(ct)

    ortalama_ct: dict[tuple[str, str, str], float] = {
        anahtar: float(np.mean(degerler)) for anahtar, degerler in tekrarlar.items()
    }

    delta_ct_kayitlari: list[dict[str, Any]] = []
    kontrol_delta_ct: dict[str, list[float]] = defaultdict(list)

    for (ornek, grup, gen), ct_ort in ortalama_ct.items():
        ref_anahtar = (ornek, grup, referans_gen)
        if ref_anahtar not in ortalama_ct:
            raise ValueError(f"'{ornek}' ({grup}) örneği için referans gen '{referans_gen}' bulunamadı.")
        delta_ct = ct_ort - ortalama_ct[ref_anahtar]
        delta_ct_kayitlari.append(
            {
                "ornek": ornek,
                "grup": grup,
                "gen": gen,
                "ortalama_ct": ct_ort,
                "delta_ct": float(delta_ct),
            }
        )
        if grup == kontrol_grubu:
            kontrol_delta_ct[gen].append(float(delta_ct))

    if not kontrol_delta_ct:
        raise ValueError(f"Kontrol grubu '{kontrol_grubu}' ölçümlerde bulunamadı.")

    kontrol_ort: dict[str, float] = {
        gen: float(np.mean(degerler)) for gen, degerler in kontrol_delta_ct.items()
    }

    sonuclar: list[dict[str, Any]] = []
    for kayit in delta_ct_kayitlari:
        gen = kayit["gen"]
        if gen not in kontrol_ort:
            raise ValueError(f"Kontrol grubu '{kontrol_grubu}' içinde '{gen}' geni bulunamadı.")
        ddct = kayit["delta_ct"] - kontrol_ort[gen]
        sinirli_neg_ddct = max(-500.0, min(500.0, -ddct))
        kat_degisimi = float(2.0 ** sinirli_neg_ddct)
        sonuclar.append(
            {
                **kayit,
                "delta_delta_ct": float(ddct),
                "kat_degisimi": kat_degisimi,
            }
        )

    return sonuclar
