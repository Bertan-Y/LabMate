"""Klasik görüntü işleme modülü (AI/LLM bağımlılığı olmadan deterministik analiz).

7-segment ekran okuma, perspektif düzeltme, jel/blot bant yoğunluk analizi
ve kanıt fotoğrafı SHA-256 bütünlük doğrulaması sağlar.
"""

from __future__ import annotations

import hashlib
import math
import re
from pathlib import Path
from typing import Union

import numpy as np
from PIL import Image
from scipy import ndimage, signal

# 7-bit segment desenleri: (a, b, c, d, e, f, g)
#  aaa
# f   b
#  ggg
# e   c
#  ddd
_YEDI_SEGMENT_TABLO: dict[tuple[int, int, int, int, int, int, int], str] = {
    (1, 1, 1, 1, 1, 1, 0): "0",
    (0, 1, 1, 0, 0, 0, 0): "1",
    (1, 1, 0, 1, 1, 0, 1): "2",
    (1, 1, 1, 1, 0, 0, 1): "3",
    (0, 1, 1, 0, 0, 1, 1): "4",
    (1, 0, 1, 1, 0, 1, 1): "5",
    (1, 0, 1, 1, 1, 1, 1): "6",
    (1, 1, 1, 0, 0, 0, 0): "7",
    (1, 1, 1, 1, 1, 1, 1): "8",
    (1, 1, 1, 1, 0, 1, 1): "9",
    (0, 0, 0, 0, 0, 0, 1): "-",
}


_MAX_DOSYA_BOYUTU_BAYT = 50 * 1024 * 1024
_MAX_PIKSEL_SAYISI = 25_000_000


def _yol_guvenli_dogrula(dosya_yolu: str) -> Path:
    """Dosya yolunu path traversal ve null byte saldırılarına karşı doğrular."""
    if not isinstance(dosya_yolu, str) or not dosya_yolu.strip():
        raise ValueError("Geçersiz dosya yolu: boş veya metin değil.")
    if "\x00" in dosya_yolu:
        raise ValueError("Geçersiz dosya yolu: null bayt (\\x00) içeriyor.")
    if ".." in re.split(r"[\\/]", str(dosya_yolu)):
        raise ValueError("Güvenlik ihlali: dosya yolunda '..' kullanılamaz.")
    yol = Path(dosya_yolu)
    if not yol.is_file():
        raise FileNotFoundError(f"Görüntü dosyası bulunamadı: {dosya_yolu}")
    return yol


def goruntu_yukle_gri(kaynak: Union[str, np.ndarray]) -> np.ndarray:
    """Dosya yolundan veya numpy dizisinden 2D gri ton matrisi döner.

    Dosya yolu verildiğinde path traversal ('..'), null bayt ('\\x00'),
    dosya boyutu (max 50 MB) ve piksel sayısı (max 25M) denetimi uygulanır.
    Çıktı 2 boyutlu float64 veya uint8 dizisidir.
    """
    if isinstance(kaynak, str):
        guvenli_yol = _yol_guvenli_dogrula(kaynak)
        if guvenli_yol.stat().st_size > _MAX_DOSYA_BOYUTU_BAYT:
            raise ValueError("Görüntü dosyası çok büyük (maksimum 50 MB).")
        try:
            with Image.open(guvenli_yol) as img:
                if img.width * img.height > _MAX_PIKSEL_SAYISI:
                    raise ValueError(
                        "Görüntü piksel sayısı sınırı aşıldı (maksimum 25.000.000 piksel)."
                    )
                gri = img.convert("L")
                return np.asarray(gri, dtype=np.uint8)
        except Image.DecompressionBombError as exc:
            raise ValueError("Görüntü sıkıştırma bombası sınırını aşıyor.") from exc

    if isinstance(kaynak, np.ndarray):
        if not np.all(np.isfinite(kaynak)):
            raise ValueError("Görüntü dizisi NaN veya sonsuz (Inf) değer içeremez.")
        if kaynak.ndim == 2:
            return np.array(kaynak, copy=True)
        if kaynak.ndim == 3:
            if kaynak.shape[2] == 1:
                return np.array(kaynak[:, :, 0], copy=True)
            if kaynak.shape[2] >= 3:
                rgb = kaynak[:, :, :3].astype(np.float64)
                gri = 0.299 * rgb[:, :, 0] + 0.587 * rgb[:, :, 1] + 0.114 * rgb[:, :, 2]
                return gri
        raise ValueError(f"Desteklenmeyen dizi boyutu: ndim={kaynak.ndim}")

    raise TypeError("Kaynak bir dosya yolu (str) veya numpy.ndarray olmalıdır.")


def _perspektif_katsayilari(
    kaynak_koseler: list[tuple[float, float]],
    hedef_boyut: tuple[int, int],
) -> tuple[float, ...]:
    """4 köşe noktasından PIL PERSPECTIVE dönüşümü için 8 katsayıyı hesaplar."""
    w, h = hedef_boyut
    hedef_koseler = [(0.0, 0.0), (float(w), 0.0), (float(w), float(h)), (0.0, float(h))]

    matris: list[list[float]] = []
    sag_taraf: list[float] = []
    for (x, y), (X, Y) in zip(hedef_koseler, kaynak_koseler):
        matris.append([x, y, 1.0, 0.0, 0.0, 0.0, -X * x, -X * y])
        matris.append([0.0, 0.0, 0.0, x, y, 1.0, -Y * x, -Y * y])
        sag_taraf.append(X)
        sag_taraf.append(Y)

    a_mat = np.asarray(matris, dtype=np.float64)
    b_vec = np.asarray(sag_taraf, dtype=np.float64)
    try:
        katsayilar = np.linalg.solve(a_mat, b_vec)
    except np.linalg.LinAlgError as exc:
        raise ValueError("Köşe noktaları tekil (doğrusal bağımlı), perspektif çözülemedi.") from exc

    return tuple(float(k) for k in katsayilar)


def perspektif_duzelt(
    goruntu: str | np.ndarray,
    koseler: list[tuple[float, float]],
    hedef_boyut: tuple[int, int] = (320, 120),
) -> np.ndarray:
    """4 köşe noktasından perspektif dönüşüm katsayılarını çözüp görüntüyü düzeltir."""
    if len(koseler) != 4:
        raise ValueError("Perspektif düzeltme için tam olarak 4 köşe noktası gereklidir.")
    for x, y in koseler:
        if not (math.isfinite(x) and math.isfinite(y)):
            raise ValueError("Köşe koordinatları sonlu (finite) sayılar olmalıdır.")
    w, h = hedef_boyut
    if not (1 <= w <= 4096 and 1 <= h <= 4096):
        raise ValueError("Hedef boyut 1x1 ile 4096x4096 arasında olmalıdır.")

    gri = goruntu_yukle_gri(goruntu)
    gri_u8 = np.clip(gri, 0, 255).astype(np.uint8)
    katsayilar = _perspektif_katsayilari(koseler, hedef_boyut)

    pil_img = Image.fromarray(gri_u8, mode="L")
    duzeltilmis = pil_img.transform(
        hedef_boyut,
        Image.Transform.PERSPECTIVE,
        katsayilar,
        resample=Image.Resampling.BILINEAR,
    )
    return np.asarray(duzeltilmis, dtype=np.uint8)


def _otsu_esik_degeri(gri: np.ndarray) -> float:
    """Gri ton görüntü için Otsu eşik değerini deterministik olarak hesaplar."""
    u8 = np.clip(gri, 0, 255).astype(np.uint8)
    hist, _ = np.histogram(u8.ravel(), bins=256, range=(0, 256))
    hist = hist.astype(np.float64)
    toplam = hist.sum()
    if toplam == 0:
        return 127.0

    olasilik = hist / toplam
    seviyeler = np.arange(256, dtype=np.float64)
    w1 = np.cumsum(olasilik)
    w2 = 1.0 - w1
    mu1 = np.cumsum(olasilik * seviyeler)
    mu_toplam = mu1[-1]

    gecerli = (w1 > 0) & (w2 > 0)
    varyans = np.zeros(256, dtype=np.float64)
    varyans[gecerli] = (
        (mu_toplam * w1[gecerli] - mu1[gecerli]) ** 2
    ) / (w1[gecerli] * w2[gecerli])

    return float(np.argmax(varyans))


def _on_plan_ikili_maske(gri: np.ndarray) -> np.ndarray:
    """Otsu eşiği ile segmentleri True (1) yapacak şekilde ikili maske üretir."""
    esik = _otsu_esik_degeri(gri)
    ikili = gri > esik
    # Açık zemin üzerinde koyu segmentler varsa polariteyi ters çevir
    if np.mean(ikili) > 0.5:
        ikili = ~ikili
    return ikili


def _dikey_projeksiyon_kutulari(ikili: np.ndarray) -> list[tuple[int, int]]:
    """Dikey projeksiyon üzerinden aktif karakter x-aralıklarını bulur."""
    sutun_toplami = ikili.sum(axis=0)
    aktif = sutun_toplami > 0
    kutular: list[tuple[int, int]] = []
    baslangic: int | None = None

    for idx, var in enumerate(aktif):
        if var and baslangic is None:
            baslangic = idx
        elif not var and baslangic is not None:
            kutular.append((baslangic, idx))
            baslangic = None

    if baslangic is not None:
        kutular.append((baslangic, len(aktif)))

    return kutular


def _yedi_segment_eslestir(kutu: np.ndarray) -> tuple[str, float]:
    """Tek bir karakter kutusundaki 7 segment doluluk oranından rakam eşler."""
    h, w = kutu.shape
    if h == 0 or w == 0:
        return "?", 0.0

    # Çok dar dikey çubuk doğrudan '1' rakamını temsil eder
    if w < 0.42 * h:
        doluluk = float(np.mean(kutu))
        if doluluk >= 0.45:
            return "1", round(min(1.0, doluluk), 4)

    bolgeler = [
        kutu[0 : max(1, int(0.20 * h)), int(0.20 * w) : max(1, int(0.80 * w))],            # a
        kutu[int(0.10 * h) : max(1, int(0.50 * h)), int(0.70 * w) : w],                    # b
        kutu[int(0.50 * h) : max(1, int(0.90 * h)), int(0.70 * w) : w],                    # c
        kutu[int(0.80 * h) : h, int(0.20 * w) : max(1, int(0.80 * w))],                    # d
        kutu[int(0.50 * h) : max(1, int(0.90 * h)), 0 : max(1, int(0.30 * w))],            # e
        kutu[int(0.10 * h) : max(1, int(0.50 * h)), 0 : max(1, int(0.30 * w))],            # f
        kutu[int(0.40 * h) : max(1, int(0.60 * h)), int(0.20 * w) : max(1, int(0.80 * w))], # g
    ]

    oranlar = [float(np.mean(b)) if b.size > 0 else 0.0 for b in bolgeler]
    desen = tuple(1 if o >= 0.45 else 0 for o in oranlar)

    if desen in _YEDI_SEGMENT_TABLO:
        guven = float(np.mean([abs(o - 0.5) * 2.0 for o in oranlar]))
        return _YEDI_SEGMENT_TABLO[desen], round(min(1.0, max(0.0, guven)), 4)

    # Tam eşleşme yoksa en düşük Hamming mesafeli deseni seç
    en_yakin_karakter = "?"
    en_az_hata = 8
    for aday_desen, karakter in _YEDI_SEGMENT_TABLO.items():
        hata = sum(a != b for a, b in zip(desen, aday_desen))
        if hata < en_az_hata:
            en_az_hata = hata
            en_yakin_karakter = karakter

    guven = max(0.0, 1.0 - (en_az_hata / 7.0))
    return en_yakin_karakter, round(guven, 4)


def _ayrik_ondalik_nokta_mi(
    alt_maske: np.ndarray,
    max_yukseklik: int,
    ondalik_esik: float,
) -> bool:
    """Kısa bir kutunun alt-sağ/alt bölgede yer alan ayrık ondalık nokta olup olmadığını kontrol eder."""
    satirlar = np.where(alt_maske.any(axis=1))[0]
    if satirlar.size == 0:
        return False
    kutu_h = int(satirlar[-1] - satirlar[0] + 1)
    y_merkez = float((satirlar[0] + satirlar[-1]) / 2.0)
    h_toplam = alt_maske.shape[0]
    doluluk = float(np.mean(alt_maske[satirlar[0] : satirlar[-1] + 1, :]))
    return kutu_h <= 0.30 * max_yukseklik and y_merkez >= 0.65 * h_toplam and doluluk >= ondalik_esik


def yedi_segment_oku(
    kaynak: Union[str, np.ndarray],
    roi: tuple[int, int, int, int] | None = None,
    ondalik_esik: float = 0.35,
) -> dict:
    """Deterministik 7-segment ekran okuyucu (Otsu + dikey projeksiyon + 7-bit desen).

    Her zaman insan doğrulaması zorunlu olduğu için 'insan_onayi_gerekli' True döner.
    """
    gri = goruntu_yukle_gri(kaynak)
    if roi is not None:
        x, y, w, h = roi
        if w <= 0 or h <= 0:
            raise ValueError("ROI genişlik ve yüksekliği pozitif olmalıdır.")
        gri = gri[max(0, y) : y + h, max(0, x) : x + w]

    if gri.size == 0:
        return {"okuma": "", "guven": 0.0, "rakam_sayisi": 0, "insan_onayi_gerekli": True}

    ikili = _on_plan_ikili_maske(gri)
    x_kutulari = _dikey_projeksiyon_kutulari(ikili)
    if not x_kutulari:
        return {"okuma": "", "guven": 0.0, "rakam_sayisi": 0, "insan_onayi_gerekli": True}

    # Referans maksimum karakter yüksekliğini hesapla
    yukseklikler = []
    for x1, x2 in x_kutulari:
        satirlar = np.where(ikili[:, x1:x2].any(axis=1))[0]
        if satirlar.size > 0:
            yukseklikler.append(int(satirlar[-1] - satirlar[0] + 1))
    max_h = max(yukseklikler) if yukseklikler else ikili.shape[0]

    karakterler: list[str] = []
    guvenler: list[float] = []
    rakam_sayisi = 0

    for idx, (x1, x2) in enumerate(x_kutulari):
        dilim = ikili[:, x1:x2]
        if _ayrik_ondalik_nokta_mi(dilim, max_h, ondalik_esik):
            if karakterler and "." not in karakterler[-1]:
                karakterler.append(".")
            continue

        satirlar = np.where(dilim.any(axis=1))[0]
        if satirlar.size == 0:
            continue
        y1, y2 = int(satirlar[0]), int(satirlar[-1] + 1)
        kutu = dilim[y1:y2, :]

        # Eksi işareti: yatay olarak geniş ve dikey merkezde kısa çubuk
        if (y2 - y1) <= 0.30 * max_h and (x2 - x1) > (y2 - y1):
            karakterler.append("-")
            guvenler.append(0.85)
            continue

        karakter, guven = _yedi_segment_eslestir(kutu)
        karakterler.append(karakter)
        guvenler.append(guven)
        if karakter.isdigit():
            rakam_sayisi += 1

        # Kutu içi veya hemen sağındaki alt-sağ nokta bölgesinde ondalık nokta kontrolü
        sonraki_x = x_kutulari[idx + 1][0] if idx + 1 < len(x_kutulari) else min(ikili.shape[1], x2 + max(2, (x2 - x1) // 3))
        nokta_x1 = max(x1, x2 - max(1, (x2 - x1) // 5))
        nokta_x2 = min(ikili.shape[1], max(x2, sonraki_x))
        nokta_y1 = max(0, int(y1 + 0.80 * (y2 - y1)))
        nokta_bolge = ikili[nokta_y1:y2, nokta_x1:nokta_x2]
        if nokta_bolge.size > 0 and float(np.mean(nokta_bolge)) >= ondalik_esik:
            # Sadece bir sonraki kutu ayrık nokta değilse ekle
            if idx + 1 >= len(x_kutulari) or not _ayrik_ondalik_nokta_mi(
                ikili[:, x_kutulari[idx + 1][0] : x_kutulari[idx + 1][1]], max_h, ondalik_esik
            ):
                if karakterler and karakterler[-1] != ".":
                    karakterler.append(".")

    ort_guven = round(float(np.mean(guvenler)), 4) if guvenler else 0.0
    return {
        "okuma": "".join(karakterler),
        "guven": ort_guven,
        "rakam_sayisi": rakam_sayisi,
        "insan_onayi_gerekli": True,
    }


def _serit_araliklarini_belirle(
    sinyal: np.ndarray,
    serit_sayisi: int | None,
) -> list[tuple[int, int]]:
    """Kolon yoğunluk profilinden şerit x-aralıklarını tespit eder."""
    genislik = sinyal.shape[1]
    if serit_sayisi is not None:
        if serit_sayisi < 1 or serit_sayisi > 256:
            raise ValueError("Şerit sayısı 1 ile 256 arasında bir tam sayı olmalıdır.")
        sinirlar = np.linspace(0, genislik, serit_sayisi + 1, dtype=int)
        return [(int(sinirlar[i]), int(sinirlar[i + 1])) for i in range(serit_sayisi)]

    kolon_profil = ndimage.gaussian_filter1d(sinyal.mean(axis=0), sigma=max(1.0, genislik / 100.0))
    menzil = float(np.max(kolon_profil) - np.min(kolon_profil))
    tepeler, _ = signal.find_peaks(
        kolon_profil,
        prominence=max(1e-6, menzil * 0.12),
        distance=max(5, genislik // 20),
    )

    if len(tepeler) == 0:
        return [(0, genislik)]

    araliklar: list[tuple[int, int]] = []
    for i, tepe in enumerate(tepeler):
        sol = 0 if i == 0 else int((tepeler[i - 1] + tepe) // 2)
        sag = genislik if i == len(tepeler) - 1 else int((tepe + tepeler[i + 1]) // 2)
        araliklar.append((sol, sag))
    return araliklar


def _rolling_baseline_cikar(profil: np.ndarray) -> np.ndarray:
    """Morfolojik minimum taban çizgisi (rolling baseline) ile arka planı çıkarır."""
    pencere = max(15, len(profil) // 4)
    if pencere % 2 == 0:
        pencere += 1
    taban = ndimage.minimum_filter1d(profil, size=pencere, mode="nearest")
    taban = ndimage.uniform_filter1d(taban, size=max(3, pencere // 2), mode="nearest")
    return np.maximum(0.0, profil - taban)


def _serit_bantlarini_bul(temiz_profil: np.ndarray) -> list[dict]:
    """Temizlenmiş şerit profilinden bant tepelerini, alanlarını ve yüzdelerini çıkarır."""
    maks = float(np.max(temiz_profil))
    if maks <= 1e-9:
        return []

    yumusak = ndimage.gaussian_filter1d(temiz_profil, sigma=1.2)
    tepeler, _ = signal.find_peaks(
        yumusak,
        prominence=float(np.max(yumusak)) * 0.08,
        distance=max(3, len(temiz_profil) // 40),
    )
    if len(tepeler) == 0:
        return []

    _, sol_tabanlar, sag_tabanlar = signal.peak_prominences(yumusak, tepeler)
    trapez_fn = getattr(np, "trapezoid", None) or np.trapz
    bantlar: list[dict] = []
    for tepe, sol, sag in zip(tepeler, sol_tabanlar, sag_tabanlar):
        s_idx = int(sol)
        e_idx = int(sag) + 1
        alan = float(trapez_fn(temiz_profil[s_idx:e_idx]))
        bantlar.append({"konum_y": int(tepe), "alan": round(alan, 4), "yuzde": 0.0})

    toplam_alan = sum(b["alan"] for b in bantlar)
    if toplam_alan > 0:
        for b in bantlar:
            b["yuzde"] = round((b["alan"] / toplam_alan) * 100.0, 2)

    return bantlar


def jel_bant_analiz(
    kaynak: Union[str, np.ndarray],
    serit_sayisi: int | None = None,
) -> dict:
    """ImageJ yöntemiyle jel/blot şerit ve bant yoğunluk analizi yapar.

    Doygun piksel (>= 254) oranı %1'i aşarsa 'doygun_piksel_var' True döner.
    """
    gri = goruntu_yukle_gri(kaynak)
    doygun_oran = float(np.mean(gri >= 254))
    doygun_piksel_var = doygun_oran > 0.01

    f64 = gri.astype(np.float64)
    # Açık zemin üzerinde koyu bantlar varsa sinyali ters çevir
    sinyal = (255.0 - f64) if float(np.median(f64)) > 127.0 else f64

    araliklar = _serit_araliklarini_belirle(sinyal, serit_sayisi)
    seritler: list[dict] = []
    for idx, (x1, x2) in enumerate(araliklar, start=1):
        if x2 <= x1:
            seritler.append({"serit": idx, "bantlar": []})
            continue
        profil = sinyal[:, x1:x2].mean(axis=1)
        temiz = _rolling_baseline_cikar(profil)
        bantlar = _serit_bantlarini_bul(temiz)
        seritler.append({"serit": idx, "bantlar": bantlar})

    return {
        "seritler": seritler,
        "doygun_piksel_var": doygun_piksel_var,
    }


def goruntu_sha256(dosya_yolu: str) -> str:
    """Kanıt fotoğrafının SHA-256 özetini hesaplar."""
    guvenli_yol = _yol_guvenli_dogrula(dosya_yolu)
    ozet = hashlib.sha256()
    with open(guvenli_yol, "rb") as fh:
        while True:
            blok = fh.read(65536)
            if not blok:
                break
            ozet.update(blok)
    return ozet.hexdigest()
