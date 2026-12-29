"""core/literature_map.py için birim ve sınır durum testleri."""

from __future__ import annotations

import pytest

from core.literature_map import (
    bibliyografik_eslesme_agi,
    bosluk_adaylari_bul,
    metin_kumele_tfidf,
    rakip_calismalari_bul,
)


class TestBibliyografikEslesmeAgi:
    """bibliyografik_eslesme_agi fonksiyonu testleri."""

    def test_bos_liste(self) -> None:
        sonuc = bibliyografik_eslesme_agi([])
        assert sonuc == {"dugumler": [], "kenarlar": [], "kumeler": []}

    def test_ortak_kaynakli_iki_ayri_kume_ve_izole_dugum(self) -> None:
        makaleler = [
            {
                "id": "K1",
                "baslik": "İmmünoterapi çalışması 1",
                "yil": 2022,
                "referenced_works": ["R1", "R2", "R3"],
            },
            {
                "id": "K2",
                "baslik": "İmmünoterapi çalışması 2",
                "yil": 2023,
                "referenced_works": ["R1", "R2", "R4"],
            },
            {
                "id": "K3",
                "baslik": "İmmünoterapi çalışması 3",
                "yil": 2024,
                "kaynaklar": ["R2", "R3", "R5"],
            },
            {
                "id": "B1",
                "baslik": "Batarya çalışması 1",
                "publication_year": 2021,
                "references": ["X1", "X2", "X3"],
            },
            {
                "id": "B2",
                "baslik": "Batarya çalışması 2",
                "year": 2023,
                "referenced_works": ["X1", "X2", "X4"],
            },
            {
                "id": "IZOLE",
                "baslik": "Tekil çalışma",
                "yil": 2020,
                "referenced_works": ["Z99"],
            },
        ]

        sonuc = bibliyografik_eslesme_agi(makaleler)

        assert len(sonuc["dugumler"]) == 6
        # K kümesinde 3 kenar (K1-K2:2, K1-K3:2, K2-K3:1), B kümesinde 1 kenar (B1-B2:2)
        assert len(sonuc["kenarlar"]) == 4

        dugum_haritasi = {d["id"]: d for d in sonuc["dugumler"]}
        # K1, K2, K3 aynı kümede olmalı
        assert dugum_haritasi["K1"]["kume_id"] == dugum_haritasi["K2"]["kume_id"]
        assert dugum_haritasi["K2"]["kume_id"] == dugum_haritasi["K3"]["kume_id"]
        # B1, B2 aynı kümede ve K kümesinden farklı olmalı
        assert dugum_haritasi["B1"]["kume_id"] == dugum_haritasi["B2"]["kume_id"]
        assert dugum_haritasi["K1"]["kume_id"] != dugum_haritasi["B1"]["kume_id"]
        # İzole düğüm kendi başına ayrı kümede olmalı
        assert dugum_haritasi["IZOLE"]["derece"] == 0
        assert dugum_haritasi["IZOLE"]["kume_id"] not in {
            dugum_haritasi["K1"]["kume_id"],
            dugum_haritasi["B1"]["kume_id"],
        }

        # Kümeler boyuta göre azalan sıralı olmalı (3, 2, 1)
        boyutlar = [k["boyut"] for k in sonuc["kumeler"]]
        assert boyutlar == [3, 2, 1]

        # Kenar ağırlığı kontrolü
        k1_k2 = next(
            k
            for k in sonuc["kenarlar"]
            if {k["kaynak"], k["hedef"]} == {"K1", "K2"}
        )
        assert k1_k2["agirlik"] == 2
        assert k1_k2["ortak_kaynak_sayisi"] == 2

    def test_ayrik_kume_etiket_yayilimi_moduler_bolunme(self) -> None:
        # İki sıkı alt topluluk arasında zayıf tek köprü olan bağlı bileşen
        makaleler = [
            {"id": "A1", "referenced_works": ["RA1", "RA2", "RA3", "KOPRU"]},
            {"id": "A2", "referenced_works": ["RA1", "RA2", "RA3"]},
            {"id": "A3", "referenced_works": ["RA1", "RA2", "RA4"]},
            {"id": "C1", "referenced_works": ["RC1", "RC2", "RC3", "KOPRU"]},
            {"id": "C2", "referenced_works": ["RC1", "RC2", "RC3"]},
            {"id": "C3", "referenced_works": ["RC1", "RC2", "RC4"]},
        ]

        sonuc = bibliyografik_eslesme_agi(makaleler)
        dugum_haritasi = {d["id"]: d for d in sonuc["dugumler"]}

        assert dugum_haritasi["A1"]["kume_id"] == dugum_haritasi["A2"]["kume_id"]
        assert dugum_haritasi["A2"]["kume_id"] == dugum_haritasi["A3"]["kume_id"]
        assert dugum_haritasi["C1"]["kume_id"] == dugum_haritasi["C2"]["kume_id"]
        assert dugum_haritasi["C2"]["kume_id"] == dugum_haritasi["C3"]["kume_id"]
        assert dugum_haritasi["A1"]["kume_id"] != dugum_haritasi["C1"]["kume_id"]


class TestMetinKumeleTfidf:
    """metin_kumele_tfidf fonksiyonu testleri."""

    def test_bos_liste(self) -> None:
        sonuc = metin_kumele_tfidf([])
        assert sonuc == {"kumeler": [], "yillik_egilim": {}, "makale_kume_eslesmesi": {}}

    def test_iki_konulu_sentetik_set_ve_yillik_egilim(self) -> None:
        makaleler = [
            {
                "id": "M1",
                "baslik": "Kanser immünoterapi ve T hücre yanıtı",
                "ozet": "Tümör mikroçevresinde kontrol noktası inhibitörü immünoterapi etkinliği incelendi.",
                "yil": 2021,
            },
            {
                "id": "M2",
                "baslik": "Melanom hastalarında kanser immünoterapi",
                "ozet": "PD-1 blokajı ve immünoterapi sonrası kanser sağkalım oranları değerlendirildi.",
                "publication_year": 2022,
            },
            {
                "id": "M3",
                "title": "Solid tümörlerde kanser immünoterapi yaklaşımları",
                "abstract": "CAR-T hücresi ve kanser immünoterapi kombinasyonları klinik fazda test edildi.",
                "year": 2022,
            },
            {
                "id": "M4",
                "baslik": "Lityum iyon batarya katot malzemeleri",
                "ozet": "Yüksek kapasiteli lityum batarya elektrot tasarımı ve çevrim kararlılığı ölçüldü.",
                "yil": 2023,
            },
            {
                "id": "M5",
                "baslik": "Katı hal lityum batarya elektrolitleri",
                "ozet": "Sülfür bazlı lityum batarya hücrelerinde iyonik iletkenlik ve anot kararlılığı.",
                "date": "2023-06-15",
            },
            {
                "id": "M6",
                "title": "Elektrikli araçlar için lityum batarya termal yönetimi",
                "abstract_inverted_index": {
                    "Lityum": [0],
                    "batarya": [1],
                    "paketlerinde": [2],
                    "hızlı": [3],
                    "şarj": [4],
                    "ve": [5],
                    "soğutma": [6],
                },
                "yil": 2024,
            },
        ]

        sonuc = metin_kumele_tfidf(makaleler, kume_sayisi=2, tohum=42)

        assert len(sonuc["kumeler"]) == 2
        assert sonuc["yillik_egilim"] == {2021: 1, 2022: 2, 2023: 2, 2024: 1}
        assert list(sonuc["yillik_egilim"].keys()) == [2021, 2022, 2023, 2024]

        eslesme = sonuc["makale_kume_eslesmesi"]
        assert set(eslesme.keys()) == {"M1", "M2", "M3", "M4", "M5", "M6"}

        # Kanser grubu ve lityum grubu birbirinden ayrılmalı
        assert eslesme["M1"] == eslesme["M2"] == eslesme["M3"]
        assert eslesme["M4"] == eslesme["M5"] == eslesme["M6"]
        assert eslesme["M1"] != eslesme["M4"]

        # Her kümede anlamlı etiket_terimleri bulunmalı
        kume_haritasi = {k["kume_id"]: k for k in sonuc["kumeler"]}
        kanser_terimleri = set(kume_haritasi[eslesme["M1"]]["etiket_terimleri"])
        batarya_terimleri = set(kume_haritasi[eslesme["M4"]]["etiket_terimleri"])
        assert kanser_terimleri & {"kanser", "immünoterapi"}
        assert batarya_terimleri & {"lityum", "batarya"}

    def test_az_belge_kmeans_fallback_ve_bos_sozluk(self) -> None:
        # 2 belge -> KMeans yolu
        az_makale = [
            {"id": "A", "baslik": "Kuantum hesaplama kübit kapıları", "yil": 2023},
            {"id": "B", "baslik": "Protein katlanma moleküler dinamik", "yil": 2024},
        ]
        sonuc = metin_kumele_tfidf(az_makale, kume_sayisi=2, tohum=42)
        assert len(sonuc["kumeler"]) == 2
        assert sonuc["makale_kume_eslesmesi"]["A"] != sonuc["makale_kume_eslesmesi"]["B"]

        # Yalnızca stop-word içeren metin -> güvenli tek küme
        stop_makale = [{"id": "S1", "baslik": "ve ile bu", "ozet": "the and of"}]
        sonuc_stop = metin_kumele_tfidf(stop_makale, kume_sayisi=2)
        assert len(sonuc_stop["kumeler"]) == 1
        assert sonuc_stop["kumeler"][0]["etiket_terimleri"] == []


class TestRakipCalismalariBul:
    """rakip_calismalari_bul fonksiyonu testleri."""

    def test_en_alakali_makale_ilk_sirada(self) -> None:
        proje_ozeti = (
            "CRISPR-Cas9 gen düzenleme teknolojisi kullanılarak beta talasemi "
            "mutasyonlarının hematopoietik kök hücrelerde düzeltilmesi."
        )
        makaleler = [
            {
                "id": "M_BATARYA",
                "baslik": "Lityum iyon batarya elektrolit optimizasyonu",
                "ozet": "Katı hal elektrolitlerde iyon iletkenliği artırıldı.",
                "yil": 2023,
            },
            {
                "id": "M_RAKIP",
                "baslik": "Hematopoietik kök hücrelerde CRISPR-Cas9 ile beta talasemi tedavisi",
                "ozet": "CRISPR-Cas9 gen düzenleme yaklaşımı beta talasemi mutasyonlarını hedefledi.",
                "yil": 2024,
            },
            {
                "id": "M_GENEL",
                "baslik": "Genomik dizileme yöntemleri",
                "ozet": "Yeni nesil dizileme ile mutasyon taraması yapıldı.",
                "yil": 2022,
            },
        ]

        sonuclar = rakip_calismalari_bul(proje_ozeti, makaleler, ust_n=2)

        assert len(sonuclar) == 2
        assert sonuclar[0]["id"] == "M_RAKIP"
        assert sonuclar[0]["benzerlik_puani"] > sonuclar[1]["benzerlik_puani"]
        assert sonuclar[0]["yil"] == 2024

    def test_gecersiz_girdilerde_bos_donus(self) -> None:
        makale = [{"id": "M1", "baslik": "Test"}]
        assert rakip_calismalari_bul("", makale) == []
        assert rakip_calismalari_bul("   ", makale) == []
        assert rakip_calismalari_bul("özet", []) == []
        assert rakip_calismalari_bul("özet", makale, ust_n=0) == []


class TestBoslukAdaylariBul:
    """bosluk_adaylari_bul fonksiyonu testleri."""

    def test_yetersiz_belge_veya_gecersiz_limit(self) -> None:
        assert bosluk_adaylari_bul([]) == []
        assert bosluk_adaylari_bul([{"id": "1", "baslik": "Tek makale"}]) == []
        assert bosluk_adaylari_bul(
            [{"id": "1", "baslik": "A B"}, {"id": "2", "baslik": "A B"}],
            ust_n=0,
        ) == []

    def test_beklenen_ve_gozlenen_terim_ciftleri_aday_durumu(self) -> None:
        # İlk 3 makale sadece grafen+sensör, sonraki 3 makale sadece mikroakışkan+kanser içeriyor.
        # Bu nedenle iki grubun sık terimleri arasında birlikte geçiş 0 < beklenen olur.
        makaleler = [
            {"id": "1", "baslik": "grafen biyosensör elektrot tasarımı"},
            {"id": "2", "baslik": "grafen biyosensör hassasiyet artışı"},
            {"id": "3", "baslik": "grafen biyosensör yüzey modifikasyonu"},
            {"id": "4", "baslik": "mikroakışkan çip tümör teşhisi"},
            {"id": "5", "baslik": "mikroakışkan çip dolaşan hücre yakalama"},
            {"id": "6", "baslik": "mikroakışkan çip plazma ayrıştırma"},
        ]

        adaylar = bosluk_adaylari_bul(makaleler, ust_n=10)

        assert len(adaylar) > 0
        for aday in adaylar:
            assert aday["durum"] == "aday"
            assert aday["beklenen_birlikte_gecis"] > aday["birlikte_gecis_sayisi"]
            assert aday["es_gecis_orani"] < 1.0
            assert aday["bosluk_skoru"] > 0.0
            assert aday["toplam_belge"] == 6

        # En az bir çapraz alan çifti (ör. grafen/biyosensör ile mikroakışkan/çip) olmalı
        ciftler = {(a["terim_1"], a["terim_2"]) for a in adaylar}
        beklenen_ciftler = {
            ("biyosensör", "mikroakışkan"),
            ("biyosensör", "çip"),
            ("grafen", "mikroakışkan"),
            ("grafen", "çip"),
        }
        assert ciftler & beklenen_ciftler

        # Azalan bosluk_skoru sıralaması kontrolü
        skorlar = [a["bosluk_skoru"] for a in adaylar]
        assert skorlar == sorted(skorlar, reverse=True)
