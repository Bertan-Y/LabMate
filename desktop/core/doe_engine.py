"""Deney Tasarımı (DoE), Güç Analizi ve Randomizasyon Motoru.

Bu modül yalnızca deterministik algoritmalar, klasik istatistik
(statsmodels, scipy) ve tekrarlanabilir PCG64 sözde rastgele sayı
üreteci (numpy.random.PCG64) kullanır. Yapay zekâ / LLM bağımlılığı içermez.
"""

from __future__ import annotations

from itertools import product
import math
from typing import Any

import numpy as np
from numpy.random import PCG64, Generator
from statsmodels.stats.power import (
    FTestAnovaPower,
    GofChisquarePower,
    NormalIndPower,
    TTestIndPower,
    TTestPower,
)


_TEST_ADLARI: dict[str, str] = {
    "t_ind": "Bağımsız Örneklemler t-Testi",
    "t_paired": "Eşleştirilmiş Örneklemler t-Testi",
    "anova": "Tek Yönlü Varyans Analizi (ANOVA)",
    "chi2": "Ki-Kare Uyum / Bağımsızlık Testi",
    "prop": "İki Oran Karşılaştırma Testi (z-Testi)",
}


def cohen_d_hesapla(
    ort1: float,
    ort2: float,
    sd1: float,
    sd2: float | None = None,
) -> float:
    """İki grup arasındaki Cohen's d etki büyüklüğünü hesaplar.

    ``sd2`` verilmezse ``sd1`` ortak standart sapma olarak kullanılır;
    verilirse eşit örneklem varsayımıyla birleştirilmiş standart sapma hesaplanır.
    """
    ort1_f = float(ort1)
    ort2_f = float(ort2)
    sd1_f = float(sd1)
    if not (math.isfinite(ort1_f) and math.isfinite(ort2_f) and math.isfinite(sd1_f)):
        raise ValueError("ort1, ort2 ve sd1 sonlu (finite) sayılar olmalıdır.")
    if sd1_f <= 0:
        raise ValueError("sd1 pozitif olmalıdır.")
    if sd2 is not None:
        sd2_f = float(sd2)
        if not math.isfinite(sd2_f):
            raise ValueError("sd2 sonlu (finite) bir sayı olmalıdır.")
        if sd2_f <= 0:
            raise ValueError("sd2 pozitif olmalıdır.")
        payda = math.sqrt((sd1_f ** 2 + sd2_f ** 2) / 2.0)
    else:
        payda = sd1_f

    return abs(ort1_f - ort2_f) / payda


def cohen_f_hesapla(grup_ortalamalari: list[float], ortak_sd: float) -> float:
    """ANOVA için çoklu grup ortalamalarından Cohen's f etki büyüklüğünü hesaplar."""
    if len(grup_ortalamalari) < 2:
        raise ValueError("En az 2 grup ortalaması gereklidir.")
    ortalamalar = [float(m) for m in grup_ortalamalari]
    ortak_sd_f = float(ortak_sd)
    if not math.isfinite(ortak_sd_f) or not all(math.isfinite(m) for m in ortalamalar):
        raise ValueError("Grup ortalamaları ve ortak_sd sonlu (finite) sayılar olmalıdır.")
    if ortak_sd_f <= 0:
        raise ValueError("ortak_sd pozitif olmalıdır.")

    genel_ort = sum(ortalamalar) / len(ortalamalar)
    varyans = sum((m - genel_ort) ** 2 for m in ortalamalar) / len(ortalamalar)
    return math.sqrt(varyans) / ortak_sd_f


def _dogrula_guc_parametreleri(
    test_tipi: str,
    etki_buyuklugu: float,
    alpha: float,
    guc: float | None,
    n: int | None,
    grup_sayisi: int,
    df: int,
) -> None:
    """Güç analizi girdi parametrelerini doğrular."""
    if test_tipi not in _TEST_ADLARI:
        desteklenen = ", ".join(sorted(_TEST_ADLARI))
        raise ValueError(f"Desteklenmeyen test_tipi: {test_tipi}. Desteklenenler: {desteklenen}")
    if not math.isfinite(float(etki_buyuklugu)) or etki_buyuklugu <= 0:
        raise ValueError("etki_buyuklugu sonlu ve pozitif olmalıdır.")
    if not math.isfinite(float(alpha)) or not (0 < alpha < 1):
        raise ValueError("alpha sonlu ve 0 ile 1 arasında olmalıdır.")
    if (guc is None and n is None) or (guc is not None and n is not None):
        raise ValueError("guc ve n parametrelerinden tam olarak biri None olmalıdır.")
    if guc is not None and (not math.isfinite(float(guc)) or not (0 < guc < 1)):
        raise ValueError("guc sonlu ve 0 ile 1 arasında olmalıdır.")
    if n is not None and n < 2:
        raise ValueError("n en az 2 olmalıdır.")
    if test_tipi == "anova" and grup_sayisi < 2:
        raise ValueError("ANOVA için grup_sayisi en az 2 olmalıdır.")
    if test_tipi == "chi2" and df < 1:
        raise ValueError("Ki-Kare testi için df en az 1 olmalıdır.")


def guc_analizi_hesapla(
    test_tipi: str,
    etki_buyuklugu: float,
    alpha: float = 0.05,
    guc: float | None = 0.80,
    n: int | None = None,
    grup_sayisi: int = 2,
    df: int = 1,
) -> dict[str, Any]:
    """Klasik istatistiksel güç analizi ile örneklem büyüklüğü veya güç hesaplar.

    ``n`` None ise gereken örneklem büyüklüğünü (``n_per_group`` ve ``toplam_n``),
    ``guc`` None ise verilen örneklemle ulaşılan gücü hesaplar.
    """
    _dogrula_guc_parametreleri(test_tipi, etki_buyuklugu, alpha, guc, n, grup_sayisi, df)

    if test_tipi == "t_ind":
        return _coz_t_ind(etki_buyuklugu, alpha, guc, n, df)
    if test_tipi == "t_paired":
        return _coz_t_paired(etki_buyuklugu, alpha, guc, n, df)
    if test_tipi == "anova":
        return _coz_anova(etki_buyuklugu, alpha, guc, n, grup_sayisi, df)
    if test_tipi == "chi2":
        return _coz_chi2(etki_buyuklugu, alpha, guc, n, df)
    return _coz_prop(etki_buyuklugu, alpha, guc, n, df)


def _coz_t_ind(
    etki: float, alpha: float, guc: float | None, n: int | None, df: int
) -> dict[str, Any]:
    """Bağımsız iki örneklem t-testi için güç veya örneklem çözer."""
    cozucu = TTestIndPower()
    if n is None:
        ham_n = float(cozucu.solve_power(effect_size=etki, alpha=alpha, power=guc))
        n_per_group = math.ceil(ham_n)
        hesap_guc = float(guc)
    else:
        n_per_group = int(n)
        hesap_guc = float(cozucu.solve_power(effect_size=etki, nobs1=n_per_group, alpha=alpha))
    return _guc_sonuc_sozlugu("t_ind", etki, alpha, hesap_guc, n_per_group, n_per_group * 2, 2, df)


def _coz_t_paired(
    etki: float, alpha: float, guc: float | None, n: int | None, df: int
) -> dict[str, Any]:
    """Eşleştirilmiş t-testi için güç veya örneklem çözer."""
    cozucu = TTestPower()
    if n is None:
        ham_n = float(cozucu.solve_power(effect_size=etki, alpha=alpha, power=guc))
        n_per_group = math.ceil(ham_n)
        hesap_guc = float(guc)
    else:
        n_per_group = int(n)
        hesap_guc = float(cozucu.solve_power(effect_size=etki, nobs=n_per_group, alpha=alpha))
    return _guc_sonuc_sozlugu("t_paired", etki, alpha, hesap_guc, n_per_group, n_per_group, 1, df)


def _coz_anova(
    etki: float, alpha: float, guc: float | None, n: int | None, grup_sayisi: int, df: int
) -> dict[str, Any]:
    """Tek yönlü ANOVA için güç veya örneklem çözer."""
    cozucu = FTestAnovaPower()
    if n is None:
        ham_toplam = float(
            cozucu.solve_power(effect_size=etki, alpha=alpha, power=guc, k_groups=grup_sayisi)
        )
        n_per_group = math.ceil(ham_toplam / grup_sayisi)
        toplam_n = n_per_group * grup_sayisi
        hesap_guc = float(guc)
    else:
        n_per_group = int(n)
        toplam_n = n_per_group * grup_sayisi
        hesap_guc = float(
            cozucu.solve_power(effect_size=etki, nobs=toplam_n, alpha=alpha, k_groups=grup_sayisi)
        )
    return _guc_sonuc_sozlugu("anova", etki, alpha, hesap_guc, n_per_group, toplam_n, grup_sayisi, df)


def _coz_chi2(
    etki: float, alpha: float, guc: float | None, n: int | None, df: int
) -> dict[str, Any]:
    """Ki-Kare testi için güç veya örneklem çözer."""
    cozucu = GofChisquarePower()
    n_bins = df + 1
    if n is None:
        ham_toplam = float(
            cozucu.solve_power(effect_size=etki, alpha=alpha, power=guc, n_bins=n_bins)
        )
        toplam_n = math.ceil(ham_toplam)
        hesap_guc = float(guc)
    else:
        toplam_n = int(n)
        hesap_guc = float(
            cozucu.solve_power(effect_size=etki, nobs=toplam_n, alpha=alpha, n_bins=n_bins)
        )
    return _guc_sonuc_sozlugu("chi2", etki, alpha, hesap_guc, toplam_n, toplam_n, 1, df)


def _coz_prop(
    etki: float, alpha: float, guc: float | None, n: int | None, df: int
) -> dict[str, Any]:
    """İki oran testi için güç veya örneklem çözer."""
    cozucu = NormalIndPower()
    if n is None:
        ham_n = float(cozucu.solve_power(effect_size=etki, alpha=alpha, power=guc))
        n_per_group = math.ceil(ham_n)
        hesap_guc = float(guc)
    else:
        n_per_group = int(n)
        hesap_guc = float(cozucu.solve_power(effect_size=etki, nobs1=n_per_group, alpha=alpha))
    return _guc_sonuc_sozlugu("prop", etki, alpha, hesap_guc, n_per_group, n_per_group * 2, 2, df)


def _guc_sonuc_sozlugu(
    test_tipi: str,
    etki: float,
    alpha: float,
    guc: float,
    n_per_group: int,
    toplam_n: int,
    grup_sayisi: int,
    df: int,
) -> dict[str, Any]:
    """Standart güç analizi sonuç sözlüğü oluşturur."""
    return {
        "test_tipi": test_tipi,
        "etki_buyuklugu": float(etki),
        "alpha": float(alpha),
        "guc": float(guc),
        "n_per_group": int(n_per_group),
        "toplam_n": int(toplam_n),
        "grup_sayisi": int(grup_sayisi),
        "df": int(df),
    }


def tam_faktoriyel(faktorler: dict[str, list[Any]]) -> list[dict[str, Any]]:
    """Verilen faktör ve seviyelerin tam Kartezyen çarpımını üretir."""
    if not faktorler:
        return []
    isimler = list(faktorler.keys())
    seviye_listeleri = [faktorler[k] for k in isimler]
    if any(len(s) == 0 for s in seviye_listeleri):
        raise ValueError("Her faktör en az bir seviye içermelidir.")
    return [dict(zip(isimler, kombinasyon)) for kombinasyon in product(*seviye_listeleri)]


def randomize_blok(gruplar: list[str], blok_sayisi: int, tohum: int = 42) -> list[dict[str, Any]]:
    """PCG64 tohumlu deterministik blok randomizasyonu üretir.

    Her blokta ``gruplar`` listesindeki tüm öğeler dengeli (eşit sayıda) yer alır.
    """
    if not gruplar:
        raise ValueError("gruplar listesi boş olamaz.")
    if blok_sayisi < 1:
        raise ValueError("blok_sayisi en az 1 olmalıdır.")

    rng = Generator(PCG64(tohum))
    sonuclar: list[dict[str, Any]] = []
    global_sira = 1

    for blok_no in range(1, blok_sayisi + 1):
        indeksler = rng.permutation(len(gruplar))
        for blok_ici_sira, idx in enumerate(indeksler, start=1):
            sonuclar.append(
                {
                    "blok": blok_no,
                    "sira": global_sira,
                    "blok_ici_sira": blok_ici_sira,
                    "grup": gruplar[int(idx)],
                }
            )
            global_sira += 1

    return sonuclar


def korleme_kodu_uret(n: int, tohum: int = 42, onek: str = "K") -> list[dict[str, Any]]:
    """Tekrarlanabilir, benzersiz körleme kodları (``sira``, ``kod``) üretir."""
    if n < 1 or n > 10000:
        raise ValueError("n 1 ile 10000 arasında olmalıdır.")

    rng = Generator(PCG64(tohum))
    havuz_boyutu = max(n * 10, 1000)
    basamak = max(4, len(str(havuz_boyutu)))
    secilenler = rng.choice(havuz_boyutu, size=n, replace=False)

    return [
        {"sira": i + 1, "kod": f"{onek}-{int(num):0{basamak}d}"}
        for i, num in enumerate(secilenler)
    ]


def _satir_etiketi(indeks: int) -> str:
    """0-tabanlı satır indeksini Excel/plaka harf etiketine (A, B, ..., AA) çevirir."""
    etiket = ""
    deger = indeks
    while True:
        etiket = chr(ord("A") + (deger % 26)) + etiket
        deger = deger // 26 - 1
        if deger < 0:
            break
    return etiket


def _dengesizlik_puani_hesapla(
    izgara: list[list[str | None]],
    gruplar: list[str],
    satir: int,
    sutun: int,
) -> float:
    """Satır ve sütun bazlı grup dağılım varyanslarının toplamını hesaplar."""
    if not gruplar:
        return 0.0

    toplam_varyans = 0.0
    for grup in gruplar:
        satir_sayimlari = [sum(1 for c in range(sutun) if izgara[r][c] == grup) for r in range(satir)]
        sutun_sayimlari = [sum(1 for r in range(satir) if izgara[r][c] == grup) for c in range(sutun)]
        toplam_varyans += float(np.var(satir_sayimlari)) + float(np.var(sutun_sayimlari))

    return toplam_varyans


def _kullanilabilir_kuyular(satir: int, sutun: int, kenar_bos: bool) -> list[tuple[int, int]]:
    """Plaka üzerinde örnek yerleştirilebilecek (r, c) kuyu koordinatlarını döndürür."""
    kuyular: list[tuple[int, int]] = []
    for r in range(satir):
        for c in range(sutun):
            kenar_mi = r == 0 or r == satir - 1 or c == 0 or c == sutun - 1
            if kenar_bos and kenar_mi:
                continue
            kuyular.append((r, c))
    return kuyular


def plaka_yerlesimi_olustur(
    grup_sayilari: dict[str, int],
    satir: int = 8,
    sutun: int = 12,
    kenar_bos: bool = True,
    tohum: int = 42,
    deneme_sayisi: int = 50,
) -> dict[str, Any]:
    """Mikroplaka için kenar etkisinden arındırılmış, en dengeli yerleşimi seçer.

    ``deneme_sayisi`` kadar PCG64 tohumlu aday yerleşim içinden satır/sütun
    grup dağılım varyansı en düşük olanı döndürür.
    """
    if satir < 1 or satir > 64 or sutun < 1 or sutun > 64:
        raise ValueError("satir ve sutun 1 ile 64 arasında olmalıdır.")
    if deneme_sayisi < 1 or deneme_sayisi > 500:
        raise ValueError("deneme_sayisi 1 ile 500 arasında olmalıdır.")
    if any(adet < 0 for adet in grup_sayilari.values()):
        raise ValueError("Grup sayıları negatif olamaz.")

    kuyular = _kullanilabilir_kuyular(satir, sutun, kenar_bos)
    ornek_havuzu: list[str | None] = []
    for grup, adet in grup_sayilari.items():
        ornek_havuzu.extend([grup] * adet)

    if len(ornek_havuzu) > len(kuyular):
        raise ValueError(
            f"Plaka kapasitesi yetersiz: {len(ornek_havuzu)} örnek, "
            f"{len(kuyular)} kullanılabilir kuyu."
        )

    ornek_havuzu.extend([None] * (len(kuyular) - len(ornek_havuzu)))
    gruplar = [g for g, adet in grup_sayilari.items() if adet > 0]

    en_iyi_izgara: list[list[str | None]] | None = None
    en_iyi_puan = math.inf
    en_iyi_tohum = tohum

    for deneme in range(deneme_sayisi):
        aday_tohum = tohum + deneme
        rng = Generator(PCG64(aday_tohum))
        perm = rng.permutation(len(kuyular))
        izgara: list[list[str | None]] = [[None for _ in range(sutun)] for _ in range(satir)]

        for kuyu_idx, havuz_idx in enumerate(perm):
            r, c = kuyular[kuyu_idx]
            izgara[r][c] = ornek_havuzu[int(havuz_idx)]

        puan = _dengesizlik_puani_hesapla(izgara, gruplar, satir, sutun)
        if puan < en_iyi_puan:
            en_iyi_puan = puan
            en_iyi_izgara = izgara
            en_iyi_tohum = aday_tohum

    if en_iyi_izgara is None:
        raise RuntimeError("Geçerli bir plaka yerleşimi oluşturulamadı.")
    hucreler = [
        {
            "satir": r + 1,
            "sutun": c + 1,
            "etiket": f"{_satir_etiketi(r)}{c + 1}",
            "grup": en_iyi_izgara[r][c],
        }
        for r in range(satir)
        for c in range(sutun)
    ]

    return {
        "satir": satir,
        "sutun": sutun,
        "tohum": en_iyi_tohum,
        "dengesizlik_puani": float(en_iyi_puan),
        "hucreler": hucreler,
    }


def etik_gerekce_metni(
    sonuc: dict[str, Any],
    test_tipi: str,
    alpha: float,
    guc: float,
    etki: float,
) -> str:
    """Etik kurul başvurusu için deterministik örneklem gerekçesi metni üretir."""
    test_adi = _TEST_ADLARI.get(test_tipi, test_tipi)
    n_per_group = sonuc.get("n_per_group", 0)
    toplam_n = sonuc.get("toplam_n", 0)
    grup_sayisi = sonuc.get("grup_sayisi", 2)
    guc_yuzde = round(guc * 100, 1)

    return (
        f"Örneklem Büyüklüğü Gerekçesi (Güç Analizi):\n"
        f"Bu çalışmada birincil hipotez testi olarak {test_adi} planlanmıştır. "
        f"İki yönlü anlamlılık düzeyi α = {alpha:.3f}, istatistiksel güç (1 - β) = {guc:.2f} "
        f"(%{guc_yuzde:g}) ve beklenen standartlaştırılmış etki büyüklüğü {etki:.3f} olarak "
        f"belirlenmiştir. Klasik parametrik güç analizi sonucunda {grup_sayisi} grup için "
        f"grup başına en az n = {n_per_group} olmak üzere toplam N = {toplam_n} örneklem/denek "
        f"ile çalışılması bilimsel olarak yeterli bulunmuştur. Hesaplanan bu örneklem sayısı, "
        f"3R (Azaltma/Reduction) ilkesi doğrultusunda istatistiksel gücü koruyarak gereksiz "
        f"ek örneklem kullanımını önleyecek en küçük yeterli sayıdır."
    )
