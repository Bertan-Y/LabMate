"""Yerel literatür haritası, konu kümeleme, rakip çalışma ve boşluk adayı analizi (#12).

OpenAlex veya yerel Zotero JSON listeleri üzerinde harici ağ/AI API çağrısı
olmadan yalnızca stdlib, numpy ve scikit-learn ile deterministik çalışır.
"""

from __future__ import annotations

from collections import Counter, defaultdict, deque
import math
import re
from typing import Any

import numpy as np
from sklearn.cluster import KMeans
from sklearn.decomposition import NMF
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.metrics.pairwise import cosine_similarity

_TOKEN_RE = re.compile(r"[a-zA-ZçğıöşüÇĞİÖŞÜ0-9]{2,}")
_YIL_RE = re.compile(r"\b(19\d{2}|20\d{2})\b")

_STOP_WORDS: frozenset[str] = frozenset(
    {
        # Türkçe
        "ve", "veya", "ile", "bir", "bu", "şu", "o", "da", "de", "ki", "mi",
        "mı", "mu", "mü", "için", "gibi", "kadar", "olan", "olarak", "daha",
        "en", "çok", "az", "her", "tüm", "bazı", "ama", "fakat", "ancak",
        "çünkü", "eğer", "ise", "ya", "hem", "ne", "nasıl", "neden", "nerede",
        "üzerinde", "üzerine", "arasında", "sonra", "önce", "karşı", "göre",
        "bulunan", "edilen", "yapılan", "elde", "yüksek", "düşük", "yöntem",
        "çalışma", "çalışmada", "sonuç", "sonuçlar", "analiz", "veri",
        # İngilizce
        "the", "and", "or", "of", "to", "in", "a", "an", "is", "are", "was",
        "were", "be", "been", "being", "for", "with", "on", "at", "by", "from",
        "as", "that", "this", "these", "those", "it", "its", "into", "about",
        "than", "then", "also", "such", "can", "may", "might", "could", "would",
        "should", "using", "used", "use", "based", "between", "through", "over",
        "under", "after", "before", "during", "while", "where", "when", "which",
        "who", "whom", "whose", "what", "how", "why", "all", "both", "each",
        "few", "more", "most", "other", "some", "no", "not", "only", "own",
        "same", "so", "too", "very", "we", "our", "they", "their", "study",
        "results", "method", "methods", "data", "analysis", "paper", "showed",
    }
)


def _makale_id(makale: dict[str, Any], indeks: int) -> str:
    """Makale sözlüğünden benzersiz kimlik üretir."""
    for anahtar in ("id", "key", "doi", "pmid"):
        deger = makale.get(anahtar)
        if deger is not None and str(deger).strip():
            return str(deger).strip()
    return f"makale_{indeks}"


def _makale_baslik(makale: dict[str, Any]) -> str:
    """Makale başlığını döndürür."""
    for anahtar in ("baslik", "title"):
        deger = makale.get(anahtar)
        if isinstance(deger, str) and deger.strip():
            return deger.strip()
    return ""


def _inverted_index_coz(indeks_haritasi: dict[str, Any]) -> str:
    """OpenAlex abstract_inverted_index yapısını düz metne dönüştürür."""
    if not isinstance(indeks_haritasi, dict) or not indeks_haritasi:
        return ""
    konumlar: list[tuple[int, str]] = []
    for kelime, pos_list in indeks_haritasi.items():
        if not isinstance(pos_list, list):
            continue
        for pos in pos_list:
            if isinstance(pos, int):
                konumlar.append((pos, str(kelime)))
    konumlar.sort(key=lambda x: x[0])
    return " ".join(k for _, k in konumlar)


def _makale_ozet(makale: dict[str, Any]) -> str:
    """Makale özetini yerel alanlardan veya OpenAlex ters indeksinden çıkarır."""
    for anahtar in ("ozet", "abstract", "abstractNote"):
        deger = makale.get(anahtar)
        if isinstance(deger, str) and deger.strip():
            return deger.strip()
    ters_indeks = makale.get("abstract_inverted_index")
    if isinstance(ters_indeks, dict):
        return _inverted_index_coz(ters_indeks)
    return ""


def _makale_yil(makale: dict[str, Any]) -> int | None:
    """Makalenin yayın yılını tamsayı olarak çıkarır."""
    for anahtar in ("yil", "publication_year", "year"):
        deger = makale.get(anahtar)
        if isinstance(deger, int) and 1800 <= deger <= 2100:
            return deger
        if isinstance(deger, str) and deger.strip().isdigit():
            yil = int(deger.strip())
            if 1800 <= yil <= 2100:
                return yil
    tarih = makale.get("date")
    if isinstance(tarih, str):
        eslesme = _YIL_RE.search(tarih)
        if eslesme:
            return int(eslesme.group(1))
    return None


def _makale_kaynaklar(makale: dict[str, Any]) -> set[str]:
    """Makalenin atıf yaptığı kaynak kimliklerini küme olarak döndürür."""
    for anahtar in ("referenced_works", "kaynaklar", "references"):
        deger = makale.get(anahtar)
        if isinstance(deger, (list, tuple, set)):
            return {str(x).strip() for x in deger if x is not None and str(x).strip()}
    return set()


def _makale_metin(makale: dict[str, Any]) -> str:
    """Başlık ve özeti tek metin olarak birleştirir."""
    baslik = _makale_baslik(makale)
    ozet = _makale_ozet(makale)
    if baslik and ozet:
        return f"{baslik} {ozet}"
    return baslik or ozet


def _terimleri_cikar(metin: str) -> list[str]:
    """Metinden küçük harfli, stop-word filtrelenmiş terimleri çıkarır."""
    if not metin:
        return []
    ham = _TOKEN_RE.findall(metin.lower())
    return [t for t in ham if t not in _STOP_WORDS and not t.isdigit()]


def _bagli_bilesenler(
    dugum_idleri: list[str],
    komsuluk: dict[str, dict[str, int]],
) -> list[list[str]]:
    """Graf üzerindeki bağlı bileşenleri deterministik BFS ile bulur."""
    ziyaret: set[str] = set()
    bilesenler: list[list[str]] = []

    for baslangic in dugum_idleri:
        if baslangic in ziyaret:
            continue
        kuyruk = deque([baslangic])
        ziyaret.add(baslangic)
        bilesen: list[str] = []
        while kuyruk:
            mevcut = kuyruk.popleft()
            bilesen.append(mevcut)
            for komsu in sorted(komsuluk[mevcut]):
                if komsu not in ziyaret:
                    ziyaret.add(komsu)
                    kuyruk.append(komsu)
        bilesenler.append(sorted(bilesen))
    return bilesenler


def _etiket_yayilimi(
    bilesen: list[str],
    komsuluk: dict[str, dict[str, int]],
    maks_iter: int = 20,
) -> dict[str, int]:
    """Bir bağlı bileşen içinde deterministik ağırlıklı etiket yayılımı uygular."""
    etiketler: dict[str, int] = {d_id: idx for idx, d_id in enumerate(bilesen)}
    if len(bilesen) <= 2:
        return etiketler

    for _ in range(maks_iter):
        degisti = False
        for d_id in bilesen:
            komsular = komsuluk[d_id]
            if not komsular:
                continue
            oylar: dict[int, int] = defaultdict(int)
            for komsu, agirlik in komsular.items():
                oylar[etiketler[komsu]] += agirlik
            en_iyi_etiket = min(
                oylar,
                key=lambda et: (-oylar[et], et),
            )
            if etiketler[d_id] != en_iyi_etiket:
                etiketler[d_id] = en_iyi_etiket
                degisti = True
        if not degisti:
            break
    return etiketler


def _modulerlik_hesapla(
    bilesen: list[str],
    etiketler: dict[str, int],
    komsuluk: dict[str, dict[str, int]],
) -> float:
    """Verilen bölümleme için ağırlıklı Newman-Girvan modülarite değerini hesaplar."""
    toplam_agirlik = sum(
        sum(komsuluk[d].values()) for d in bilesen
    )
    if toplam_agirlik == 0:
        return 0.0
    m2 = float(toplam_agirlik)
    derece = {d: float(sum(komsuluk[d].values())) for d in bilesen}

    q = 0.0
    for u in bilesen:
        for v in bilesen:
            if etiketler[u] != etiketler[v]:
                continue
            a_uv = float(komsuluk[u].get(v, 0))
            q += a_uv - (derece[u] * derece[v]) / m2
    return q / m2


def bibliyografik_eslesme_agi(makaleler: list[dict[str, Any]]) -> dict[str, Any]:
    """Ortak kaynak sayısına dayalı bibliyografik eşleşme ağı ve küme tespiti oluşturur."""
    if not makaleler:
        return {"dugumler": [], "kenarlar": [], "kumeler": []}

    kayitlar: list[tuple[str, dict[str, Any], set[str]]] = []
    gorulen_idler: set[str] = set()
    for idx, makale in enumerate(makaleler):
        m_id = _makale_id(makale, idx)
        if m_id in gorulen_idler:
            m_id = f"{m_id}_{idx}"
        gorulen_idler.add(m_id)
        kayitlar.append((m_id, makale, _makale_kaynaklar(makale)))

    kayitlar.sort(key=lambda x: x[0])
    komsuluk: dict[str, dict[str, int]] = {m_id: {} for m_id, _, _ in kayitlar}
    kenarlar: list[dict[str, Any]] = []

    n = len(kayitlar)
    for i in range(n):
        id_i, _, kay_i = kayitlar[i]
        if not kay_i:
            continue
        for j in range(i + 1, n):
            id_j, _, kay_j = kayitlar[j]
            ortak_sayisi = len(kay_i & kay_j)
            if ortak_sayisi > 0:
                komsuluk[id_i][id_j] = ortak_sayisi
                komsuluk[id_j][id_i] = ortak_sayisi
                kenarlar.append(
                    {
                        "kaynak": id_i,
                        "hedef": id_j,
                        "agirlik": ortak_sayisi,
                        "ortak_kaynak_sayisi": ortak_sayisi,
                    }
                )

    dugum_idleri = [m_id for m_id, _, _ in kayitlar]
    bilesenler = _bagli_bilesenler(dugum_idleri, komsuluk)

    kume_gruplari: list[list[str]] = []
    for bilesen in bilesenler:
        if len(bilesen) <= 2:
            kume_gruplari.append(bilesen)
            continue
        etiketler = _etiket_yayilimi(bilesen, komsuluk)
        q_degeri = _modulerlik_hesapla(bilesen, etiketler, komsuluk)
        alt_gruplar: dict[int, list[str]] = defaultdict(list)
        for d_id in bilesen:
            alt_gruplar[etiketler[d_id]].append(d_id)
        if q_degeri > 0.0 and len(alt_gruplar) > 1:
            for alt_key in sorted(alt_gruplar):
                kume_gruplari.append(sorted(alt_gruplar[alt_key]))
        else:
            kume_gruplari.append(bilesen)

    kume_gruplari.sort(key=lambda uyeler: (-len(uyeler), uyeler[0]))
    dugum_kume_haritasi: dict[str, int] = {}
    kumeler: list[dict[str, Any]] = []
    for kume_id, uyeler in enumerate(kume_gruplari):
        for uye in uyeler:
            dugum_kume_haritasi[uye] = kume_id
        kumeler.append(
            {
                "kume_id": kume_id,
                "uyeler": uyeler,
                "boyut": len(uyeler),
            }
        )

    dugumler: list[dict[str, Any]] = []
    for m_id, makale, kaynaklar in kayitlar:
        dugumler.append(
            {
                "id": m_id,
                "baslik": _makale_baslik(makale),
                "yil": _makale_yil(makale),
                "kaynak_sayisi": len(kaynaklar),
                "derece": len(komsuluk[m_id]),
                "kume_id": dugum_kume_haritasi[m_id],
            }
        )

    return {
        "dugumler": dugumler,
        "kenarlar": kenarlar,
        "kumeler": kumeler,
    }


def _yillik_egilim_hesapla(makaleler: list[dict[str, Any]]) -> dict[int, int]:
    """Makalelerin yıllara göre yayın dağılımını artan yıl sırasıyla döndürür."""
    sayac: Counter[int] = Counter()
    for makale in makaleler:
        yil = _makale_yil(makale)
        if yil is not None:
            sayac[yil] += 1
    return {yil: sayac[yil] for yil in sorted(sayac)}


def _tfidf_vektorlestir(metinler: list[str]) -> tuple[TfidfVectorizer, Any] | None:
    """Metin listesini TF-IDF matrisine dönüştürür; boş sözlükte None döner."""
    vektorlestirici = TfidfVectorizer(
        lowercase=True,
        stop_words=list(_STOP_WORDS),
        token_pattern=r"(?u)\b[a-zA-ZçğıöşüÇĞİÖŞÜ0-9]{2,}\b",
        max_features=2000,
    )
    try:
        matris = vektorlestirici.fit_transform(metinler)
    except ValueError:
        return None
    if matris.shape[1] == 0:
        return None
    return vektorlestirici, matris


def metin_kumele_tfidf(
    makaleler: list[dict[str, Any]],
    kume_sayisi: int = 4,
    tohum: int = 42,
) -> dict[str, Any]:
    """Başlık ve özet metinlerini TF-IDF + NMF/KMeans ile kümeler ve yıllık eğilim üretir."""
    if not makaleler:
        return {"kumeler": [], "yillik_egilim": {}, "makale_kume_eslesmesi": {}}

    yillik_egilim = _yillik_egilim_hesapla(makaleler)
    makale_idleri: list[str] = []
    gorulen_idler: set[str] = set()
    for idx, m in enumerate(makaleler):
        m_id = _makale_id(m, idx)
        if m_id in gorulen_idler:
            m_id = f"{m_id}_{idx}"
        gorulen_idler.add(m_id)
        makale_idleri.append(m_id)
    metinler = [_makale_metin(m) for m in makaleler]

    vektor_sonuc = _tfidf_vektorlestir(metinler)
    if vektor_sonuc is None:
        return {
            "kumeler": [
                {
                    "kume_id": 0,
                    "etiket_terimleri": [],
                    "makale_idleri": makale_idleri,
                    "boyut": len(makale_idleri),
                }
            ],
            "yillik_egilim": yillik_egilim,
            "makale_kume_eslesmesi": {m_id: 0 for m_id in makale_idleri},
        }

    vektorlestirici, matris = vektor_sonuc
    terim_adlari = vektorlestirici.get_feature_names_out()
    n_belge, n_terim = matris.shape
    etkin_k = max(1, min(kume_sayisi, n_belge, n_terim))

    if etkin_k == 1:
        ortalama = np.asarray(matris.mean(axis=0)).ravel()
        sirali_idx = np.argsort(-ortalama)[:8]
        etiketler = [str(terim_adlari[i]) for i in sirali_idx if ortalama[i] > 0]
        return {
            "kumeler": [
                {
                    "kume_id": 0,
                    "etiket_terimleri": etiketler,
                    "makale_idleri": makale_idleri,
                    "boyut": len(makale_idleri),
                }
            ],
            "yillik_egilim": yillik_egilim,
            "makale_kume_eslesmesi": {m_id: 0 for m_id in makale_idleri},
        }

    if n_belge >= 4 and n_terim >= etkin_k:
        nmf = NMF(
            n_components=etkin_k,
            random_state=tohum,
            init="nndsvda",
            max_iter=400,
        )
        w_mat = nmf.fit_transform(matris)
        atamalar = np.argmax(w_mat, axis=1)
        bilesen_agirliklari = nmf.components_
    else:
        kmeans = KMeans(n_clusters=etkin_k, random_state=tohum, n_init=10)
        atamalar = kmeans.fit_predict(matris)
        bilesen_agirliklari = kmeans.cluster_centers_

    kume_uyeleri: dict[int, list[str]] = defaultdict(list)
    makale_kume_eslesmesi: dict[str, int] = {}
    for m_id, k_id_raw in zip(makale_idleri, atamalar):
        k_id = int(k_id_raw)
        kume_uyeleri[k_id].append(m_id)
        makale_kume_eslesmesi[m_id] = k_id

    kumeler: list[dict[str, Any]] = []
    for k_id in sorted(kume_uyeleri):
        agirliklar = bilesen_agirliklari[k_id]
        en_yuksek = np.argsort(-agirliklar)[:8]
        terimler = [str(terim_adlari[i]) for i in en_yuksek if agirliklar[i] > 0]
        uyeler = kume_uyeleri[k_id]
        kumeler.append(
            {
                "kume_id": k_id,
                "etiket_terimleri": terimler,
                "makale_idleri": uyeler,
                "boyut": len(uyeler),
            }
        )

    return {
        "kumeler": kumeler,
        "yillik_egilim": yillik_egilim,
        "makale_kume_eslesmesi": makale_kume_eslesmesi,
    }


def rakip_calismalari_bul(
    ozet: str,
    makaleler: list[dict[str, Any]],
    ust_n: int = 10,
) -> list[dict[str, Any]]:
    """Proje özeti ile makaleler arasında TF-IDF kosinüs benzerliğiyle en yakın çalışmaları bulur."""
    if not ozet or not ozet.strip() or not makaleler or ust_n <= 0:
        return []

    makale_metinleri = [_makale_metin(m) for m in makaleler]
    vektor_sonuc = _tfidf_vektorlestir([ozet.strip(), *makale_metinleri])
    if vektor_sonuc is None:
        return []

    _, matris = vektor_sonuc
    benzerlikler = cosine_similarity(matris[0:1], matris[1:]).ravel()

    sonuclar: list[dict[str, Any]] = []
    for idx, makale in enumerate(makaleler):
        puan = float(benzerlikler[idx])
        sonuclar.append(
            {
                "id": _makale_id(makale, idx),
                "baslik": _makale_baslik(makale),
                "yil": _makale_yil(makale),
                "benzerlik_puani": round(puan, 6),
            }
        )

    sonuclar.sort(key=lambda r: (-r["benzerlik_puani"], r["id"]))
    return sonuclar[:ust_n]


def bosluk_adaylari_bul(
    makaleler: list[dict[str, Any]],
    ust_n: int = 10,
) -> list[dict[str, Any]]:
    """Sık terimlerin beklenen ve gözlenen eş-geçiş oranına göre boşluk adaylarını bulur."""
    if len(makaleler) < 2 or ust_n <= 0:
        return []

    belge_terimleri: list[set[str]] = []
    terim_df: Counter[str] = Counter()
    for makale in makaleler:
        terimler = set(_terimleri_cikar(_makale_metin(makale)))
        belge_terimleri.append(terimler)
        for terim in terimler:
            terim_df[terim] += 1

    n_belge = len(belge_terimleri)
    sik_terimler = [
        terim
        for terim, df in sorted(terim_df.items(), key=lambda x: (-x[1], x[0]))
        if df >= 2
    ][:40]
    if len(sik_terimler) < 2:
        return []

    sik_kume = set(sik_terimler)
    es_gecis: Counter[tuple[str, str]] = Counter()
    for terimler in belge_terimleri:
        ortak = sorted(terimler & sik_kume)
        for i in range(len(ortak)):
            for j in range(i + 1, len(ortak)):
                es_gecis[(ortak[i], ortak[j])] += 1

    adaylar: list[dict[str, Any]] = []
    sik_sirali = sorted(sik_terimler)
    for i in range(len(sik_sirali)):
        t1 = sik_sirali[i]
        df1 = terim_df[t1]
        for j in range(i + 1, len(sik_sirali)):
            t2 = sik_sirali[j]
            df2 = terim_df[t2]
            beklenen = (df1 * df2) / float(n_belge)
            gozlenen = es_gecis.get((t1, t2), 0)
            if beklenen <= 0.0 or gozlenen >= beklenen:
                continue

            es_gecis_orani = gozlenen / beklenen
            duzeltilmis_gozlenen = gozlenen if gozlenen > 0 else 0.5
            pmi = math.log2((duzeltilmis_gozlenen * n_belge) / (df1 * df2))
            bosluk_skoru = (1.0 - es_gecis_orani) * math.log1p(min(df1, df2))

            adaylar.append(
                {
                    "terim_1": t1,
                    "terim_2": t2,
                    "durum": "aday",
                    "terim_1_belge_sayisi": df1,
                    "terim_2_belge_sayisi": df2,
                    "birlikte_gecis_sayisi": gozlenen,
                    "beklenen_birlikte_gecis": round(beklenen, 4),
                    "es_gecis_orani": round(es_gecis_orani, 4),
                    "pmi": round(pmi, 4),
                    "bosluk_skoru": round(bosluk_skoru, 4),
                    "toplam_belge": n_belge,
                }
            )

    adaylar.sort(key=lambda x: (-x["bosluk_skoru"], x["terim_1"], x["terim_2"]))
    return adaylar[:ust_n]
