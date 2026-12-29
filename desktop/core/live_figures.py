"""Canlı bağlı figür ve tablo üretim modülü.

Deterministik istatistiksel görselleştirme, Machado (2009) renk körlüğü
denetimi, dergi profili doğrulaması, atomik köken yan dosyası yazımı
ve LaTeX tablo/makro yardımcıları sağlar.
"""

from __future__ import annotations

from datetime import datetime, timezone
import json
import math
import os
from pathlib import Path
import re
import tempfile
from typing import Any

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

# ---------------------------------------------------------------------------
# Sabitler: Dergi profilleri ve renk körü dostu palet
# ---------------------------------------------------------------------------

DERGI_PROFILLERI: dict[str, dict[str, Any]] = {
    "elsevier_tek": {
        "ad": "Elsevier Tek Sütun",
        "genislik_mm": 85.0,
        "min_punto": 6.0,
        "min_dpi": 300,
    },
    "elsevier_cift": {
        "ad": "Elsevier Çift Sütun",
        "genislik_mm": 175.0,
        "min_punto": 6.0,
        "min_dpi": 300,
    },
    "nature_tek": {
        "ad": "Nature Tek Sütun",
        "genislik_mm": 89.0,
        "min_punto": 5.0,
        "min_dpi": 300,
    },
    "acs_tek": {
        "ad": "ACS Tek Sütun",
        "genislik_mm": 84.0,
        "min_punto": 6.0,
        "min_dpi": 600,
    },
}

OKABE_ITO_PALET: list[str] = [
    "#E69F00",
    "#56B4E9",
    "#009E73",
    "#F0E442",
    "#0072B2",
    "#D55E00",
    "#CC79A7",
    "#000000",
]

_ID_RE = re.compile(r"^[A-Za-z0-9_-]{1,64}$")
_HEX_RE = re.compile(r"^#?[0-9A-Fa-f]{6}$")
_FIG_MACRO_RE = re.compile(r"\\labmatefig\{([A-Za-z0-9_-]{1,64})\}")

# Machado, Oliveira & Fernandes (2009) lineer sRGB CVD simülasyon matrisleri (severity=1.0)
_CVD_MATRISLERI: dict[str, np.ndarray] = {
    "protanopi": np.array(
        [
            [0.152286, 1.052583, -0.204868],
            [0.114503, 0.786281, 0.099216],
            [-0.003882, -0.048116, 1.051998],
        ],
        dtype=float,
    ),
    "doteranopi": np.array(
        [
            [0.367322, 0.860646, -0.227968],
            [0.280085, 0.672501, 0.047413],
            [-0.011820, 0.042940, 0.968881],
        ],
        dtype=float,
    ),
    "tritanopi": np.array(
        [
            [1.255528, -0.076749, -0.178779],
            [-0.078411, 0.930809, 0.147602],
            [0.004733, 0.691367, 0.303900],
        ],
        dtype=float,
    ),
}

_SRGB_TO_XYZ = np.array(
    [
        [0.4124564, 0.3575761, 0.1804375],
        [0.2126729, 0.7151522, 0.0721750],
        [0.0193339, 0.1191920, 0.9503041],
    ],
    dtype=float,
)
_D65_REF = np.array([0.95047, 1.00000, 1.08883], dtype=float)
_MIN_LAB_DELTA_E = 12.0

_LATEX_KACIS: dict[str, str] = {
    "\\": r"\textbackslash{}",
    "&": r"\&",
    "%": r"\%",
    "$": r"\$",
    "#": r"\#",
    "_": r"\_",
    "{": r"\{",
    "}": r"\}",
    "~": r"\textasciitilde{}",
    "^": r"\textasciicircum{}",
}
_LATEX_KACIS_RE = re.compile(
    "|".join(re.escape(k) for k in _LATEX_KACIS.keys())
)


# ---------------------------------------------------------------------------
# Renk körlüğü ve dergi profili denetimleri
# ---------------------------------------------------------------------------

def _hex_to_lineer_rgb(hex_renk: str) -> np.ndarray:
    """Hex renk kodunu [0, 1] aralığında lineer RGB vektörüne dönüştürür."""
    if not isinstance(hex_renk, str) or not _HEX_RE.fullmatch(hex_renk.strip()):
        raise ValueError(f"Geçersiz hex renk kodu: {hex_renk!r}")
    temiz = hex_renk.strip().lstrip("#")
    srgb = np.array(
        [int(temiz[i : i + 2], 16) / 255.0 for i in (0, 2, 4)],
        dtype=float,
    )
    return np.where(srgb <= 0.04045, srgb / 12.92, ((srgb + 0.055) / 1.055) ** 2.4)


def _lineer_rgb_to_lab(rgb: np.ndarray) -> np.ndarray:
    """Lineer RGB vektörünü CIE L*a*b* (D65) uzayına dönüştürür."""
    xyz = _SRGB_TO_XYZ @ np.clip(rgb, 0.0, 1.0)
    t = xyz / _D65_REF
    f = np.where(t > 0.008856, np.cbrt(t), 7.787 * t + 16.0 / 116.0)
    l_val = 116.0 * f[1] - 16.0
    a_val = 500.0 * (f[0] - f[1])
    b_val = 200.0 * (f[1] - f[2])
    return np.array([l_val, a_val, b_val], dtype=float)


def renk_korlugu_denetle(hex_renkler: list[str]) -> dict[str, Any]:
    """Renk listesini Machado (2009) matrisleriyle simüle edip Lab ΔE kontrolü yapar."""
    if len(hex_renkler) < 2:
        return {"uygun": True, "min_mesafe": 100.0, "uyarilar": []}

    lineerler = [_hex_to_lineer_rgb(r) for r in hex_renkler]
    en_kucuk = float("inf")
    uyarilar: list[str] = []

    for tip, matris in _CVD_MATRISLERI.items():
        lablar = [_lineer_rgb_to_lab(matris @ rgb) for rgb in lineerler]
        tip_min = float("inf")
        for i in range(len(lablar)):
            for j in range(i + 1, len(lablar)):
                mesafe = float(np.linalg.norm(lablar[i] - lablar[j]))
                if mesafe < tip_min:
                    tip_min = mesafe
                if mesafe < _MIN_LAB_DELTA_E:
                    uyarilar.append(
                        f"{tip}: {hex_renkler[i]} ve {hex_renkler[j]} "
                        f"ayırt edilebilirliği düşük (ΔE={mesafe:.2f} < {_MIN_LAB_DELTA_E:.1f})"
                    )
        if tip_min < en_kucuk:
            en_kucuk = tip_min

    return {
        "uygun": len(uyarilar) == 0,
        "min_mesafe": round(en_kucuk, 4),
        "uyarilar": uyarilar,
    }


def _cikti_dpilarini_cikar(tarif: dict[str, Any]) -> list[int]:
    """Tarifteki açık DPI değerini ve çıktı formatlarındaki @NNNdpi eklerini toplar."""
    dpilar: list[int] = []
    if "dpi" in tarif and tarif["dpi"] is not None:
        dpilar.append(int(tarif["dpi"]))
    for cikti in tarif.get("cikti", []):
        eslesme = re.search(r"@(\d+)dpi$", str(cikti).strip().lower())
        if eslesme:
            dpilar.append(int(eslesme.group(1)))
    return dpilar


def dergi_figur_denetle(
    tarif: dict[str, Any], dergi_profili: str = "elsevier_tek"
) -> dict[str, Any]:
    """Figür tarifini seçilen dergi profilinin genişlik, punto, DPI ve renk kurallarına göre denetler."""
    if dergi_profili not in DERGI_PROFILLERI:
        raise ValueError(f"Bilinmeyen dergi profili: {dergi_profili!r}")

    profil = DERGI_PROFILLERI[dergi_profili]
    uyarilar: list[str] = []

    genislik_mm = float(tarif.get("genislik_mm", profil["genislik_mm"]))
    if genislik_mm <= 0 or genislik_mm > float(profil["genislik_mm"]):
        uyarilar.append(
            f"Genişlik ({genislik_mm:.1f} mm) profil sınırını aşıyor "
            f"(maks {profil['genislik_mm']:.1f} mm)."
        )

    punto = float(tarif.get("punto", tarif.get("font_pt", profil["min_punto"])))
    if punto < float(profil["min_punto"]):
        uyarilar.append(
            f"Yazı boyutu ({punto:.1f} pt) minimumun altında "
            f"(min {profil['min_punto']:.1f} pt)."
        )

    dpilar = _cikti_dpilarini_cikar(tarif)
    for dpi in dpilar:
        if dpi < int(profil["min_dpi"]):
            uyarilar.append(
                f"Çözünürlük ({dpi} dpi) minimumun altında "
                f"(min {profil['min_dpi']} dpi)."
            )

    renk_denetimi: dict[str, Any] | None = None
    renkler = tarif.get("renkler") or tarif.get("palet")
    if renkler:
        renk_denetimi = renk_korlugu_denetle(list(renkler))
        if not renk_denetimi["uygun"]:
            uyarilar.extend(renk_denetimi["uyarilar"])

    return {
        "uygun": len(uyarilar) == 0,
        "profil": dergi_profili,
        "uyarilar": uyarilar,
        "renk_denetimi": renk_denetimi,
    }


def figur_bayat_mi(tarif: dict[str, Any], guncel_sha256: str) -> bool:
    """Tarif içindeki kaynak veri SHA-256 özeti güncel özetle uyuşmuyorsa True döner."""
    kaynak = tarif.get("kaynak")
    if not isinstance(kaynak, dict):
        return True
    return kaynak.get("veri_sha256") != guncel_sha256


# ---------------------------------------------------------------------------
# Yol güvenliği ve atomik dosya yazımı
# ---------------------------------------------------------------------------

def _figur_id_dogrula(figur_id: Any) -> str:
    """Figür kimliğini path traversal ve geçersiz karakterlere karşı doğrular."""
    if not isinstance(figur_id, str) or not _ID_RE.fullmatch(figur_id):
        raise ValueError(
            f"Geçersiz figür kimliği: {figur_id!r}. "
            "Yalnızca [A-Za-z0-9_-] ve 1-64 karakter izin verilir."
        )
    return figur_id


def _guvenli_dizin_hazirla(cikti_dizini: str) -> Path:
    """Çıktı dizinini path traversal kontrolünden geçirir ve oluşturur."""
    if not isinstance(cikti_dizini, str) or not cikti_dizini.strip() or "\x00" in cikti_dizini:
        raise ValueError(f"Geçersiz çıktı dizini: {cikti_dizini!r}")
    if ".." in Path(cikti_dizini).parts:
        raise ValueError(f"Güvenli olmayan göreceli yol ('..'): {cikti_dizini!r}")
    hedef = Path(cikti_dizini).resolve()
    hedef.mkdir(parents=True, exist_ok=True)
    return hedef


def _guvenli_hedef_yol(taban: Path, dosya_adi: str) -> Path:
    """Hedef dosyanın kesinlikle taban dizin içinde kaldığını doğrular."""
    hedef = (taban / dosya_adi).resolve()
    if not hedef.is_relative_to(taban):
        raise ValueError(f"Hedef yol taban dizin dışına çıkıyor: {hedef}")
    return hedef


def _atomik_metin_yaz(hedef: Path, icerik: str) -> None:
    """Metin dosyasını geçici dosya + os.replace ile atomik olarak yazar."""
    fd, gecici_yol = tempfile.mkstemp(
        dir=str(hedef.parent), prefix=".tmp_", suffix=hedef.suffix
    )
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            fh.write(icerik)
            fh.flush()
            os.fsync(fh.fileno())
        os.replace(gecici_yol, hedef)
    except Exception:
        if os.path.exists(gecici_yol):
            os.unlink(gecici_yol)
        raise


def _atomik_figur_kaydet(fig: plt.Figure, hedef: Path, ext: str, dpi: int) -> None:
    """Matplotlib figürünü geçici dosya + os.replace ile atomik olarak kaydeder."""
    fd, gecici_yol = tempfile.mkstemp(
        dir=str(hedef.parent), prefix=".tmp_", suffix=f".{ext}"
    )
    os.close(fd)
    try:
        fig.savefig(gecici_yol, format=ext, dpi=dpi, bbox_inches="tight")
        os.replace(gecici_yol, hedef)
    except Exception:
        if os.path.exists(gecici_yol):
            os.unlink(gecici_yol)
        raise


# ---------------------------------------------------------------------------
# Çizim yardımcıları (tek sorumluluklu)
# ---------------------------------------------------------------------------

def _gruplari_topla(
    satirlar: list[dict[str, Any]], x_alan: str, y_alan: str
) -> tuple[list[str], list[list[float]]]:
    """Satırları kategorik x alanına göre gruplayıp sayısal y listeleri döndürür."""
    gruplar: dict[str, list[float]] = {}
    for satir in satirlar:
        if x_alan not in satir or y_alan not in satir:
            continue
        anahtar = str(satir[x_alan])
        gruplar.setdefault(anahtar, []).append(float(satir[y_alan]))
    etiketler = list(gruplar.keys())
    return etiketler, [gruplar[k] for k in etiketler]


def _ciz_bar_nokta(
    ax: plt.Axes,
    satirlar: list[dict[str, Any]],
    x_alan: str,
    y_alan: str,
    palet: list[str],
) -> None:
    """Ortalama sütun + standart sapma hata çubuğu + bireysel noktalar çizer."""
    etiketler, degerler = _gruplari_topla(satirlar, x_alan, y_alan)
    if not etiketler:
        return
    konumlar = np.arange(len(etiketler), dtype=float)
    ortalamalar = [float(np.mean(v)) for v in degerler]
    sapmalar = [float(np.std(v, ddof=1)) if len(v) > 1 else 0.0 for v in degerler]
    renkler = [palet[i % len(palet)] for i in range(len(etiketler))]

    ax.bar(
        konumlar,
        ortalamalar,
        yerr=sapmalar,
        capsize=3,
        color=renkler,
        alpha=0.65,
        edgecolor="#222222",
        linewidth=0.7,
    )
    rng = np.random.default_rng(42)
    for idx, grup_degerleri in enumerate(degerler):
        if len(grup_degerleri) == 1:
            xs = np.array([konumlar[idx]])
        else:
            xs = konumlar[idx] + rng.uniform(-0.14, 0.14, size=len(grup_degerleri))
        ax.scatter(xs, grup_degerleri, color="#111111", s=16, zorder=3, alpha=0.85)

    ax.set_xticks(konumlar)
    ax.set_xticklabels(etiketler)


def _ciz_kutu(
    ax: plt.Axes,
    satirlar: list[dict[str, Any]],
    x_alan: str,
    y_alan: str,
    palet: list[str],
) -> None:
    """Kutu grafiği (boxplot) çizer."""
    etiketler, degerler = _gruplari_topla(satirlar, x_alan, y_alan)
    if not etiketler:
        return
    try:
        kutu = ax.boxplot(degerler, tick_labels=etiketler, patch_artist=True)
    except TypeError:
        kutu = ax.boxplot(degerler, labels=etiketler, patch_artist=True)
    for idx, yama in enumerate(kutu["boxes"]):
        yama.set_facecolor(palet[idx % len(palet)])
        yama.set_alpha(0.7)


def _ciz_sacilim_regresyon(
    ax: plt.Axes,
    satirlar: list[dict[str, Any]],
    x_alan: str,
    y_alan: str,
    palet: list[str],
) -> None:
    """Saçılım grafiği ve doğrusal regresyon eğrisi (R^2 ile) çizer."""
    xs = np.array([float(s[x_alan]) for s in satirlar if x_alan in s and y_alan in s])
    ys = np.array([float(s[y_alan]) for s in satirlar if x_alan in s and y_alan in s])
    if len(xs) == 0:
        return
    ax.scatter(xs, ys, color=palet[0], s=22, alpha=0.85, edgecolors="#222222", linewidths=0.4)
    if len(xs) >= 2 and np.ptp(xs) > 0:
        egim, kesisim = np.polyfit(xs, ys, 1)
        x_cizgi = np.linspace(float(np.min(xs)), float(np.max(xs)), 100)
        y_tahmin = egim * xs + kesisim
        ss_res = float(np.sum((ys - y_tahmin) ** 2))
        ss_tot = float(np.sum((ys - np.mean(ys)) ** 2))
        r2 = 1.0 - (ss_res / ss_tot) if ss_tot > 0 else 1.0
        ax.plot(
            x_cizgi,
            egim * x_cizgi + kesisim,
            color=palet[1 % len(palet)],
            linewidth=1.5,
            label=f"$R^2 = {r2:.3f}$",
        )
        ax.legend(frameon=False)


def _ciz_cizgi(
    ax: plt.Axes,
    satirlar: list[dict[str, Any]],
    x_alan: str,
    y_alan: str,
    seri_alan: str,
    palet: list[str],
) -> None:
    """Tek veya çok serili çizgi grafiği çizer."""
    seriler: dict[str, list[tuple[float, float]]] = {}
    for satir in satirlar:
        if x_alan not in satir or y_alan not in satir:
            continue
        seri_ad = str(satir.get(seri_alan, "seri"))
        seriler.setdefault(seri_ad, []).append((float(satir[x_alan]), float(satir[y_alan])))

    for idx, (seri_ad, noktalar) in enumerate(seriler.items()):
        noktalar.sort(key=lambda p: p[0])
        xs = [p[0] for p in noktalar]
        ys = [p[1] for p in noktalar]
        ax.plot(
            xs,
            ys,
            marker="o",
            markersize=4,
            linewidth=1.4,
            color=palet[idx % len(palet)],
            label=seri_ad,
        )
    if len(seriler) > 1:
        ax.legend(frameon=False)


def _ciz_isi_haritasi(
    fig: plt.Figure,
    ax: plt.Axes,
    satirlar: list[dict[str, Any]],
    x_alan: str,
    y_alan: str,
    z_alan: str,
) -> None:
    """x, y, z alanlarından 2B ısı haritası (heatmap) üretir."""
    x_etiketler = list(dict.fromkeys(str(s[x_alan]) for s in satirlar if x_alan in s))
    y_etiketler = list(dict.fromkeys(str(s[y_alan]) for s in satirlar if y_alan in s))
    if not x_etiketler or not y_etiketler:
        return
    matris = np.full((len(y_etiketler), len(x_etiketler)), np.nan, dtype=float)
    x_idx = {k: i for i, k in enumerate(x_etiketler)}
    y_idx = {k: i for i, k in enumerate(y_etiketler)}
    for s in satirlar:
        if x_alan in s and y_alan in s and z_alan in s:
            matris[y_idx[str(s[y_alan])], x_idx[str(s[x_alan])]] = float(s[z_alan])

    goruntu = ax.imshow(matris, aspect="auto", cmap="viridis")
    ax.set_xticks(np.arange(len(x_etiketler)))
    ax.set_xticklabels(x_etiketler)
    ax.set_yticks(np.arange(len(y_etiketler)))
    ax.set_yticklabels(y_etiketler)
    fig.colorbar(goruntu, ax=ax, shrink=0.85)


def _format_ayristir(cikti_ogesi: str, varsayilan_dpi: int) -> tuple[str, int]:
    """'png@600dpi' veya 'pdf' biçimindeki çıktı tanımını (uzantı, dpi) olarak çözer."""
    parcalar = str(cikti_ogesi).strip().lower().split("@", 1)
    uzanti = parcalar[0]
    if uzanti not in {"pdf", "png", "svg"}:
        raise ValueError(f"Desteklenmeyen çıktı formatı: {cikti_ogesi!r}")
    dpi = varsayilan_dpi
    if len(parcalar) == 2:
        eslesme = re.fullmatch(r"(\d+)dpi", parcalar[1])
        if not eslesme:
            raise ValueError(f"Geçersiz DPI eki: {cikti_ogesi!r}")
        dpi = int(eslesme.group(1))
    if not (72 <= dpi <= 1200):
        raise ValueError(f"dpi 72 ile 1200 arasında olmalıdır: {dpi}")
    return uzanti, dpi


def figuru_uret(
    tarif: dict[str, Any], satirlar: list[dict[str, Any]], cikti_dizini: str
) -> dict[str, Any]:
    """Tarife göre matplotlib figürü ve atomik köken yan dosyası üretir."""
    figur_id = _figur_id_dogrula(tarif.get("id"))
    hedef_dizin = _guvenli_dizin_hazirla(cikti_dizini)
    tip = str(tarif.get("tip", "bar+nokta"))

    desteklenen = {"bar+nokta", "kutu", "sacilim+regresyon", "cizgi", "isi_haritasi"}
    if tip not in desteklenen:
        raise ValueError(f"Desteklenmeyen figür tipi: {tip!r}")

    genislik_mm = float(tarif.get("genislik_mm", 85.0))
    yukseklik_mm = float(tarif.get("yukseklik_mm", genislik_mm * 0.72))
    punto = float(tarif.get("punto", tarif.get("font_pt", 8.0)))
    varsayilan_dpi = int(tarif.get("dpi", 300))

    if not (0 < genislik_mm <= 1000):
        raise ValueError(f"genislik_mm (0, 1000] aralığında olmalıdır: {genislik_mm}")
    if not (0 < yukseklik_mm <= 1000):
        raise ValueError(f"yukseklik_mm (0, 1000] aralığında olmalıdır: {yukseklik_mm}")
    if not (72 <= varsayilan_dpi <= 1200):
        raise ValueError(f"dpi 72 ile 1200 arasında olmalıdır: {varsayilan_dpi}")

    palet = list(tarif.get("renkler") or OKABE_ITO_PALET)

    x_alan = str(tarif.get("x", "x"))
    y_alan = str(tarif.get("y", "y"))
    z_alan = str(tarif.get("z", "z"))
    seri_alan = str(tarif.get("seri", "seri"))

    uretilen_dosyalar: list[str] = []
    with plt.rc_context({"font.size": punto}):
        fig, ax = plt.subplots(figsize=(genislik_mm / 25.4, yukseklik_mm / 25.4))
        try:
            if tip == "bar+nokta":
                _ciz_bar_nokta(ax, satirlar, x_alan, y_alan, palet)
            elif tip == "kutu":
                _ciz_kutu(ax, satirlar, x_alan, y_alan, palet)
            elif tip == "sacilim+regresyon":
                _ciz_sacilim_regresyon(ax, satirlar, x_alan, y_alan, palet)
            elif tip == "cizgi":
                _ciz_cizgi(ax, satirlar, x_alan, y_alan, seri_alan, palet)
            elif tip == "isi_haritasi":
                _ciz_isi_haritasi(fig, ax, satirlar, x_alan, y_alan, z_alan)

            if tarif.get("baslik"):
                ax.set_title(str(tarif["baslik"]))
            ax.set_xlabel(str(tarif.get("x_etiket", x_alan)))
            ax.set_ylabel(str(tarif.get("y_etiket", y_alan)))
            ax.spines["top"].set_visible(False)
            ax.spines["right"].set_visible(False)
            fig.tight_layout()

            ciktilar = list(tarif.get("cikti") or ["pdf"])
            for oge in ciktilar:
                ext, dpi = _format_ayristir(str(oge), varsayilan_dpi)
                hedef = _guvenli_hedef_yol(hedef_dizin, f"{figur_id}.{ext}")
                _atomik_figur_kaydet(fig, hedef, ext, dpi)
                uretilen_dosyalar.append(str(hedef))
        finally:
            plt.close(fig)

    koken_yolu = _guvenli_hedef_yol(hedef_dizin, f"{figur_id}.labmate.json")
    koken_verisi = {
        "id": figur_id,
        "tip": tip,
        "baslik": tarif.get("baslik", ""),
        "kaynak": tarif.get("kaynak", {}),
        "uretilen_dosyalar": uretilen_dosyalar,
        "satir_sayisi": len(satirlar),
        "olusturulma_zamani": datetime.now(timezone.utc).isoformat(),
    }
    _atomik_metin_yaz(
        koken_yolu, json.dumps(koken_verisi, ensure_ascii=False, indent=2)
    )

    return {
        "id": figur_id,
        "dosyalar": uretilen_dosyalar,
        "koken_dosyasi": str(koken_yolu),
        "satir_sayisi": len(satirlar),
    }


# ---------------------------------------------------------------------------
# LaTeX tablo ve makro yardımcıları
# ---------------------------------------------------------------------------

def _latex_kacis(deger: Any) -> str:
    """Metni LaTeX özel karakterlerinden güvenli şekilde kaçışlar."""
    metin = "" if deger is None else str(deger)
    return _LATEX_KACIS_RE.sub(lambda m: _LATEX_KACIS[m.group(0)], metin)


def _sayisal_mi(deger: Any) -> bool:
    """Değerin sonlu bir sayı olup olmadığını kontrol eder."""
    if isinstance(deger, bool) or deger is None:
        return False
    if isinstance(deger, (int, float)):
        return math.isfinite(float(deger))
    return False


def tablo_latex_uret(
    kolonlar: list[str],
    satirlar: list[list[Any]],
    baslik: str = "",
    etiket: str = "",
) -> str:
    """LaTeX özel karakter kaçışıyla booktabs formatında tablo üretir."""
    if not kolonlar:
        raise ValueError("En az bir kolon gereklidir.")

    hizalamalar: list[str] = []
    for col_idx in range(len(kolonlar)):
        kolon_degerleri = [s[col_idx] for s in satirlar if col_idx < len(s)]
        if kolon_degerleri and all(_sayisal_mi(v) for v in kolon_degerleri):
            hizalamalar.append("r")
        else:
            hizalamalar.append("l")

    sutun_spec = "".join(hizalamalar)
    satir_listesi: list[str] = [r"\begin{table}[htbp]", r"\centering"]
    if baslik:
        satir_listesi.append(rf"\caption{{{_latex_kacis(baslik)}}}")
    if etiket:
        satir_listesi.append(rf"\label{{{_latex_kacis(etiket)}}}")

    satir_listesi.append(rf"\begin{{tabular}}{{{sutun_spec}}}")
    satir_listesi.append(r"\toprule")
    baslik_hucreleri = " & ".join(_latex_kacis(k) for k in kolonlar)
    satir_listesi.append(f"{baslik_hucreleri} \\\\")
    satir_listesi.append(r"\midrule")

    for satir in satirlar:
        hucreler = [
            _latex_kacis(satir[i]) if i < len(satir) else ""
            for i in range(len(kolonlar))
        ]
        satir_listesi.append(f"{' & '.join(hucreler)} \\\\")

    satir_listesi.append(r"\bottomrule")
    satir_listesi.append(r"\end{tabular}")
    satir_listesi.append(r"\end{table}")
    return "\n".join(satir_listesi)


def latex_figur_makrolarini_coz(
    tex_metni: str, figur_klasoru: str = "figures"
) -> str:
    """\\labmatefig{id} makrolarını \\includegraphics{klasor/id.pdf} olarak çözer."""
    if not isinstance(figur_klasoru, str):
        raise ValueError("figur_klasoru metin olmalıdır.")
    ham_klasor = figur_klasoru.strip()
    if ham_klasor:
        if ".." in ham_klasor or not re.fullmatch(r"[A-Za-z0-9_/-]+", ham_klasor):
            raise ValueError(f"Geçersiz figur_klasoru: {figur_klasoru!r}")
        temiz_klasor = ham_klasor.rstrip("/")
        if not temiz_klasor:
            raise ValueError(f"Geçersiz figur_klasoru: {figur_klasoru!r}")
    else:
        temiz_klasor = ""
    on_ek = f"{temiz_klasor}/" if temiz_klasor else ""
    return _FIG_MACRO_RE.sub(
        lambda m: rf"\includegraphics{{{on_ek}{m.group(1)}.pdf}}",
        tex_metni,
    )
