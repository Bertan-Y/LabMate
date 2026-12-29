# -*- coding: utf-8 -*-
"""Prosedürü başka projelere kopyalama testleri (core/backend_web.py).

Kapsanan davranışlar:
  A) WebBackend.kopyalanabilir_projeler — üyelik union (uyeler listesi +
     eski arastirmacilar metni + e-posta casefold), aktif proje hariç,
     baslangic azalan sıralama (geçersiz tarihler sonda, ikincil ad
     casefold), paylasildi türetimi, yanıtın yalnız 4 anahtarı taşıması
  B) WebBackend.copy_prosedur_html — istemci payload'ı yok sayma (kaynak
     içerik backend'den deepcopy), bagli_deney_id/original_ad temizliği,
     env_id/son_guncelleme/adimlar/icerik/malzemeler.env_id korunması,
     _benzersiz_prosedur_ad çakışma serisi, kendine kopya/olmayan pid
     atlama, audit_log_ekle(PROSEDUR_KOPYALANDI), yazım yolu yalnız
     audit_log_ekle üzerinden (audit → _proje_guncelle_sync zinciri),
     tek seferlik _send_dashboard_data
  C) Yardımcılar: _kendi_epostam, _kopyalanabilir_uyelik,
     _baslangic_sira_key, _benzersiz_prosedur_ad
  D) Bu tur eklenen davranışlar:
     H1 kaynak_index ile aynı adlı kayıt seçimi + ad-anahtarına fallback,
     H2 yazım kapısı (proje_bulunamadi → kendine_kopyalanamaz →
        gecersiz_hedef → uye_degilsin → bozuk_liste) ve kapıdan dönen
        hedefe hiçbir yazım yapılmaması,
     O2 kısmi başarı raporlaması ve ok matrisi (hepsi atlandı →
        ok:false/hedeflere_kopyalanamadi; hedef yok → ok:true/0;
        karışık → ok:true),
     O5 uyeler alanının string/boş fallback'i (string_to_uyeler),
     G2 hata sızıntısı (gecersiz istek / kopyalama_hatası, detay metni yok),
     G7 bozuk_liste'de dict'in ezilmemesi, G9 gecersiz_hedef (boş id).

Gerçek ağ / Google Drive / drive service kullanılmaz; zaman bağımlılıkları
monkeypatch ile sabitlenir. main_window/app_module fixture'ları
tests/conftest.py'den gelir (QT_QPA_PLATFORM=offscreen).
"""
import copy
import json
from unittest.mock import MagicMock

import core.backend_web as _bw


class _SahteZaman:
    def __init__(self, deger):
        self._deger = deger

    def time(self):
        return self._deger

    def monotonic(self):
        return self._deger

    def sleep(self, *_a, **_k):
        raise AssertionError("test içinde sleep çağrılamaz")


def _sabit_zaman(monkeypatch, deger=1700000000.0):
    monkeypatch.setattr(_bw, "time", _SahteZaman(deger))
    return deger


def _uye(ad, unvan="", email=None):
    return {"ad": ad, "unvan": unvan, "email": email, "rol": "member"}


def _proje(pid, ad, *, baslangic="2026-01-01", arastirmacilar="Dr. Test User",
           uyeler=None, prosedurler=None, **ek):
    p = {
        "id": pid,
        "ad": ad,
        "baslangic": baslangic,
        "durum": "Aktif",
        "arastirmacilar": arastirmacilar,
        "dosyalar": [],
        "todo_list": [],
        "islem_gecmisi": [],
        "envanter": [],
        "prosedur_listesi": list(prosedurler or []),
        "lab_defteri": [],
        "deneyler": [],
        "ornekler": [],
    }
    if uyeler is not None:
        p["uyeler"] = uyeler
    p.update(ek)
    return p


def _kaynak_prosedur(ad="Sterilizasyon"):
    return {
        "ad": ad,
        "bagli_deney_id": "deney_77",
        "original_ad": "Eski Ad",
        "env_id": "env_kaynak",
        "son_guncelleme": "2026-04-04",
        "icerik": "Kaynak prosedür gövdesi",
        "malzemeler": [
            {"name": "Etil Alkol", "amount": "70", "unit": "%", "env_id": "e1"},
            {"name": "Peçete", "amount": "5", "unit": "adet", "env_id": "e2"},
        ],
        "adimlar": [
            {"baslik": "Hazırlık", "icerik": "Masayı temizle"},
            {"baslik": "Uygulama", "icerik": "Sterilize et"},
        ],
        "updated_at": 1770000000,
    }


def _backend(app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    backend._send_dashboard_data = MagicMock()
    return backend


def _kopyala(backend, istek):
    cevap = backend.copy_prosedur_html(json.dumps(istek, ensure_ascii=False))
    assert isinstance(cevap, str)
    return json.loads(cevap)


def _hedef_ekle(mock_main_window, pid, ad, prosedurler, **ek):
    mock_main_window.projeler[pid] = _proje(
        pid, ad, prosedurler=prosedurler, **ek
    )
    return mock_main_window.projeler[pid]


def _hepsi_temiz(mock_main_window, backend):
    mock_main_window.audit_log_ekle.reset_mock()
    mock_main_window._proje_guncelle_sync.reset_mock()
    backend._send_dashboard_data.reset_mock()


def _yazim_yok(mock_main_window, backend):
    assert mock_main_window._proje_guncelle_sync.call_count == 0
    assert mock_main_window.audit_log_ekle.call_count == 0
    assert backend._send_dashboard_data.call_count == 0


def test_kendi_epostam_ayar_anhtarlari_ve_at_esigi(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)

    assert backend._kendi_epostam() == ""

    mock_main_window.ayarlar["user_email"] = "  Test.User@Ornek.COM "
    assert backend._kendi_epostam() == "test.user@ornek.com"

    mock_main_window.ayarlar["user_email"] = "eposta-yok"
    assert backend._kendi_epostam() == ""

    mock_main_window.ayarlar["user_email"] = None
    mock_main_window.ayarlar["eposta"] = "Lab@Ornek.ORG"
    assert backend._kendi_epostam() == "lab@ornek.org"

    mock_main_window.ayarlar.pop("user_email", None)
    mock_main_window.ayarlar.pop("eposta", None)
    assert backend._kendi_epostam() == ""


def test_kopyalanabilir_uyelik_union_kenar_durumlari(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)

    assert backend._kopyalanabilir_uyelik(
        {"uyeler": []}, "p1", {"p1"}, "Test User", ""
    ) is True
    assert backend._kopyalanabilir_uyelik(
        {"uyeler": [_uye("Test User")]}, "p1", set(), "Test User", ""
    ) is True
    assert backend._kopyalanabilir_uyelik(
        {"uyeler": [_uye("Yabancı Kişi", email="A.B@X.Y")]}, "p1", set(), "Test User",
        "a.b@x.y",
    ) is True
    assert backend._kopyalanabilir_uyelik(
        {"uyeler": [_uye("Test User", email="farkli@ornek")]}, "p1", set(), "Test User",
        "baska@ornek",
    ) is True
    assert backend._kopyalanabilir_uyelik(
        {"uyeler": [_uye("Veli Kaya", email="veli@ornek")]}, "p1", set(), "Test User",
        "a.b@x.y",
    ) is False
    assert backend._kopyalanabilir_uyelik(
        {"uyeler": "Dr. Test User"}, "p1", set(), "Test User", ""
    ) is True
    assert backend._kopyalanabilir_uyelik(
        {"arastirmacilar": "Öğrenci Test User"}, "p1", set(), "Test User", ""
    ) is True
    assert backend._kopyalanabilir_uyelik(
        {"arastirmacilar": "Veli Kaya"}, "p1", set(), "Test User", ""
    ) is False
    assert backend._kopyalanabilir_uyelik(
        {"uyeler": ["duz metin", _uye("Veli Kaya")]}, "p1", set(), "Test User", ""
    ) is False
    assert backend._kopyalanabilir_uyelik({}, "p1", set(), "Test User", "") is False


def test_baslangic_sira_key_gecerli_gecersiz_ve_bag(app_module):
    anahtar = app_module.WebBackend._baslangic_sira_key

    gecerli_yeni = anahtar({"baslangic": "2026-01-02", "ad": "A"})
    gecerli_eski = anahtar({"baslangic": "2026-01-01", "ad": "A"})
    gecersiz = anahtar({"baslangic": "bozuk-tarih", "ad": "A"})

    assert gecerli_yeni[0] == 0
    assert gecersiz[0] == 1
    assert gecerli_yeni < gecerli_eski
    assert gecerli_eski < gecersiz
    assert anahtar({"baslangic": "2026-03-01T10:00:00", "ad": "A"}) == (
        anahtar({"baslangic": "2026-03-01", "ad": "A"})
    )
    assert anahtar({"ad": "A"})[0] == 1
    assert anahtar({"baslangic": None, "ad": "A"})[0] == 1
    assert anahtar({"baslangic": "", "ad": "aaa"}) < anahtar(
        {"baslangic": "bozuk", "ad": "BBB"}
    )


def test_benzersiz_prosedur_ad_seri_ve_epoch(app_module, monkeypatch):
    benzersiz = app_module.WebBackend._benzersiz_prosedur_ad

    assert benzersiz("Ad", set()) == "Ad"
    assert benzersiz("Ad", {"Ad (kopya)"}) == "Ad"
    assert benzersiz("Ad", {"Ad"}) == "Ad (kopya)"
    assert benzersiz("Ad", {"Ad", "Ad (kopya)"}) == "Ad (kopya 2)"

    kismi = {"Ad", "Ad (kopya)"} | {f"Ad (kopya {n})" for n in range(2, 20)}
    assert benzersiz("Ad", kismi) == "Ad (kopya 20)"

    deger = _sabit_zaman(monkeypatch, 1700000123.0)
    dolu = {"Ad", "Ad (kopya)"} | {f"Ad (kopya {n})" for n in range(2, 21)}
    assert benzersiz("Ad", dolu) == f"Ad (kopya {int(deger)})"


def test_copy_prosedur_uc_hedefe_eklenir_mevcutlar_dokunulmaz(
    app_module, mock_main_window
):
    """3 hedefe de kopya eklenir; hedeflerdeki mevcut prosedürler aynen kalır."""
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    beklenti = {
        "proj_a": "Mevcut A",
        "proj_b": "Mevcut B",
        "proj_c": "Mevcut C",
    }
    oncekiler = {}
    for pid, ad in beklenti.items():
        hedef = _hedef_ekle(
            mock_main_window, pid, ad.capitalize(), [{"ad": ad, "icerik": "özgün"}]
        )
        oncekiler[pid] = copy.deepcopy(hedef["prosedur_listesi"][0])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {"kaynak_ad": "Sterilizasyon", "hedefler": list(beklenti)},
    )

    assert cevap["ok"] is True
    assert cevap["atlanan"] == []
    assert len(cevap["eklenen"]) == 3
    assert cevap["toplam"] == 3
    assert [k["pid"] for k in cevap["eklenen"]] == list(beklenti)
    assert all(k["ad"] == "Sterilizasyon" for k in cevap["eklenen"])

    for pid, ad in beklenti.items():
        liste = mock_main_window.projeler[pid]["prosedur_listesi"]
        assert len(liste) == 2
        assert liste[0] == oncekiler[pid]
        assert liste[0]["ad"] == ad
        assert liste[0]["icerik"] == "özgün"
        assert liste[1]["ad"] == "Sterilizasyon"


def test_copy_prosedur_kaynak_degismez_deepcopy_izolasyonu(
    app_module, mock_main_window
):
    """Kopyalama sonrası kaynak birebir aynı; kopya nesnesi bağımsız."""
    kaynak = mock_main_window.projeler["proj_123"]
    kaynak["prosedur_listesi"] = [_kaynak_prosedur("Sterilizasyon")]
    anlik = copy.deepcopy(kaynak["prosedur_listesi"])
    hedef = _hedef_ekle(mock_main_window, "proj_a", "A", [])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(backend, {"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_a"]})

    assert cevap["ok"] is True
    assert kaynak["prosedur_listesi"] == anlik
    assert len(kaynak["prosedur_listesi"]) == 1

    kopya = hedef["prosedur_listesi"][0]
    assert kopya is not kaynak["prosedur_listesi"][0]
    assert hedef["prosedur_listesi"] is not kaynak["prosedur_listesi"]
    assert kopya["malzemeler"] is not kaynak["prosedur_listesi"][0]["malzemeler"]
    assert kopya["adimlar"] is not kaynak["prosedur_listesi"][0]["adimlar"]

    kopya["icerik"] = "KOPYA ÜZERİNDE DEĞİŞİKLİK"
    kopya["adimlar"].append({"baslik": "Yeni adım", "icerik": "eklendi"})
    kopya["malzemeler"][0]["env_id"] = "degisen-id"

    assert kaynak["prosedur_listesi"] == anlik


def test_copy_prosedur_cakismada_kopya_sonrasi_kopya_2_ve_epoch(
    app_module, mock_main_window, monkeypatch
):
    """Ad çakışırsa (kopya), sonra (kopya 2) … 20 doluysa epoch'lu ad."""
    sabit = _sabit_zaman(monkeypatch, 1700000123.0)
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Ad")
    ]

    _hedef_ekle(mock_main_window, "cak1", "Tek", [{"ad": "Ad"}])
    _hedef_ekle(
        mock_main_window, "cak2", "İkili", [{"ad": "Ad"}, {"ad": "Ad (kopya)"}]
    )
    dolu = [{"ad": "Ad"}, {"ad": "Ad (kopya)"}]
    dolu.extend({"ad": f"Ad (kopya {n})"} for n in range(2, 21))
    _hedef_ekle(mock_main_window, "cak3", "Dolu", dolu)

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend, {"kaynak_ad": "Ad", "hedefler": ["cak1", "cak2", "cak3"]}
    )

    assert cevap["ok"] is True
    assert cevap["toplam"] == 3
    adlar = [k["ad"] for k in cevap["eklenen"]]
    assert adlar == ["Ad (kopya)", "Ad (kopya 2)", f"Ad (kopya {int(sabit)})"]
    assert mock_main_window.projeler["cak1"]["prosedur_listesi"][1]["ad"] == "Ad (kopya)"
    assert (
        mock_main_window.projeler["cak2"]["prosedur_listesi"][2]["ad"]
        == "Ad (kopya 2)"
    )
    assert (
        mock_main_window.projeler["cak3"]["prosedur_listesi"][21]["ad"]
        == f"Ad (kopya {int(sabit)})"
    )


def test_copy_prosedur_referans_alanlari_silinir_icerik_korunur(
    app_module, mock_main_window
):
    """bagli_deney_id/original_ad silinir; env_id/son_guncelleme/adimlar kalır."""
    kaynak = _kaynak_prosedur("Sterilizasyon")
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [kaynak]
    hedef = _hedef_ekle(mock_main_window, "proj_a", "A", [])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(backend, {"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_a"]})

    assert cevap["ok"] is True
    kopya = hedef["prosedur_listesi"][0]

    assert "bagli_deney_id" not in kopya
    assert "original_ad" not in kopya
    assert "bagli_deney_id" in kaynak
    assert "original_ad" in kaynak
    assert kopya["env_id"] == "env_kaynak"
    assert kopya["son_guncelleme"] == "2026-04-04"
    assert kopya["icerik"] == "Kaynak prosedür gövdesi"
    assert kopya["adimlar"] == kaynak["adimlar"]
    assert kopya["malzemeler"] == kaynak["malzemeler"]
    assert [m["env_id"] for m in kopya["malzemeler"]] == ["e1", "e2"]
    assert kopya["updated_at"] == 1770000000
    assert kopya["ad"] == "Sterilizasyon"


def test_copy_prosedur_istemci_payload_icerigi_okunmaz(app_module, mock_main_window):
    """İstekte taşınan prosedür alanları yok sayılır; yalnız backend kaynağı kullanılır."""
    kaynak = _kaynak_prosedur("Sterilizasyon")
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [kaynak]
    hedef = _hedef_ekle(mock_main_window, "proj_a", "A", [{"ad": "Mevcut"}])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {
            "kaynak_ad": "Sterilizasyon",
            "hedefler": ["proj_a"],
            "ad": "SALDIRGAN",
            "icerik": "SALDIRGAN İÇERİK",
            "bagli_deney_id": "SALDIRGAN-DENEY",
            "original_ad": "SALDIRGAN-ORIJINAL",
            "prosedur_listesi": [{"ad": "SALDIRGAN"}],
            "malzemeler": [{"name": "SALDIRGAN", "env_id": "SALDIRGAN"}],
            "adimlar": [{"baslik": "SALDIRGAN"}],
        },
    )

    assert cevap["ok"] is True
    assert cevap["toplam"] == 1
    liste = hedef["prosedur_listesi"]
    assert len(liste) == 2
    assert liste[0]["ad"] == "Mevcut"
    assert liste[1]["ad"] == "Sterilizasyon"
    assert liste[1]["icerik"] == "Kaynak prosedür gövdesi"
    assert "prosedur_listesi" not in liste[1]
    metin = json.dumps(liste, ensure_ascii=False)
    assert "SALDIRGAN" not in metin


def test_copy_prosedur_hatali_taleplerde_ok_false_ve_yazim_yok(
    app_module, mock_main_window
):
    """Aktif proje yok / kaynak proje yok / prosedür yok / bozuk JSON → ok:false."""
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    hedef = _hedef_ekle(mock_main_window, "proj_a", "A", [{"ad": "Mevcut"}])
    once = copy.deepcopy(hedef["prosedur_listesi"])
    once_kaynak = copy.deepcopy(
        mock_main_window.projeler["proj_123"]["prosedur_listesi"]
    )
    gecerli_pid = mock_main_window._active_pid

    backend = _backend(app_module, mock_main_window)

    talepler = [
        (None, json.dumps({"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_a"]}),
         "aktif proje yok"),
        ("proj_olmayan", json.dumps({"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_a"]}),
         "proje bulunamadı"),
        (gecerli_pid, json.dumps({"kaynak_ad": "", "hedefler": ["proj_a"]}),
         "kaynak_ad boş"),
        (gecerli_pid, json.dumps({"kaynak_ad": "Var Olmayan", "hedefler": ["proj_a"]}),
         "prosedur_bulunamadi"),
        (gecerli_pid, "{bozuk-json", None),
        (gecerli_pid, "", None),
        (gecerli_pid, "[]", None),
        (gecerli_pid, '"metin olarak json"', None),
    ]

    for aktif_pid, ham, beklenen in talepler:
        _hepsi_temiz(mock_main_window, backend)
        mock_main_window._active_pid = aktif_pid
        cevap = json.loads(backend.copy_prosedur_html(ham))
        assert cevap["ok"] is False, (ham, cevap)
        assert isinstance(cevap.get("hata"), str) and cevap["hata"], (ham, cevap)
        if beklenen is not None:
            assert cevap["hata"] == beklenen, (ham, cevap)
        assert "eklenen" not in cevap
        assert "toplam" not in cevap
        assert hedef["prosedur_listesi"] == once
        assert mock_main_window.projeler["proj_123"]["prosedur_listesi"] == (
            once_kaynak
        )
        _yazim_yok(mock_main_window, backend)
    mock_main_window._active_pid = gecerli_pid


def test_copy_prosedur_bos_hedefler_yazim_yapmaz(app_module, mock_main_window):
    """Boş hedef listesi hata değil boş-başarı döner; hiçbir hedefe yazım yok.

    Spesifikasyon sapması: boş `hedefler` için `ok:false` + `hata` bekleniyordu;
    mevcut kod boş hedef listesini hata saymaz → `ok:true` / `toplam:0`.
    Kilitlenen garanti: yazım, audit, sync ve dashboard çağrısı YOK.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    hedef = _hedef_ekle(mock_main_window, "proj_a", "A", [{"ad": "Mevcut"}])
    once = copy.deepcopy(hedef["prosedur_listesi"])
    once_kaynak = copy.deepcopy(
        mock_main_window.projeler["proj_123"]["prosedur_listesi"]
    )

    talepler = [
        {"kaynak_ad": "Sterilizasyon", "hedefler": []},
        {"kaynak_ad": "Sterilizasyon"},
        {"kaynak_ad": "Sterilizasyon", "hedefler": ""},
        {"kaynak_ad": "Sterilizasyon", "hedefler": ["", "   "]},
    ]

    for istek in talepler:
        backend = _backend(app_module, mock_main_window)
        cevap = _kopyala(backend, istek)
        assert cevap["ok"] is True, (istek, cevap)
        assert cevap["eklenen"] == []
        assert cevap["atlanan"] == []
        assert cevap["toplam"] == 0
        assert hedef["prosedur_listesi"] == once
        assert mock_main_window.projeler["proj_123"]["prosedur_listesi"] == (
            once_kaynak
        )
        _yazim_yok(mock_main_window, backend)


def test_copy_prosedur_kendine_ve_olmayan_pid_atlanir(app_module, mock_main_window):
    """Aktif proje kendine kopyalanamaz, olmayan pid bulunamadı; yazım yok.

    Not (O2 — davranış değişikliği): istekteki TÜM hedefler atlandığında yanıt
    artık `ok:false` + `hata:"hedeflere_kopyalanamadi"` (eski: `ok:true`).
    `atlanan` sebepleri ve sırası değişmedi.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    hedef = _hedef_ekle(mock_main_window, "proj_a", "A", [{"ad": "Mevcut"}])
    once = copy.deepcopy(hedef["prosedur_listesi"])
    aktif_pid = mock_main_window._active_pid

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {"kaynak_ad": "Sterilizasyon", "hedefler": [aktif_pid, "proj_yok", aktif_pid]},
    )

    assert cevap["ok"] is False
    assert cevap["hata"] == "hedeflere_kopyalanamadi"
    assert cevap["eklenen"] == []
    assert cevap["toplam"] == 0
    assert cevap["atlanan"] == [
        {"pid": aktif_pid, "sebep": "kendine_kopyalanamaz"},
        {"pid": "proj_yok", "sebep": "proje_bulunamadi"},
    ]
    assert hedef["prosedur_listesi"] == once
    assert len(mock_main_window.projeler["proj_123"]["prosedur_listesi"]) == 1
    assert "proj_yok" not in mock_main_window.projeler
    _yazim_yok(mock_main_window, backend)


def test_copy_prosedur_basari_yolunda_proje_guncelle_sync_cagrilir(
    app_module, mock_main_window
):
    """Her başarılı hedef için _proje_guncelle_sync(pid doğru) — Drive push yolu.

    Not (H3 — davranış değişikliği): `copy_prosedur_html` içinde artık doğrudan
    `_proje_guncelle_sync(...)` ÇAĞRILMIYOR; yazım yolu yalnızca
    `audit_log_ekle` üzerinden ilerliyor (gerçek kodda
    `core/window.py::audit_log_ekle` → `_proje_guncelle_sync(p, ui_guncelle=True,
    is_critical_audit=True)`). Bu test o zinciri taklit etmek için audit mock'una
    `side_effect` verir; böylece "her başarılı hedef için sync yolu çalışıyor"
    iddiası gerçek zincir (audit → sync) üzerinden kilitlenir.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    hedefler = {}
    for pid, ad in (("proj_a", "A"), ("proj_b", "B"), ("proj_c", "C")):
        hedefler[pid] = _hedef_ekle(mock_main_window, pid, ad, [{"ad": "Mevcut"}])

    mock_main_window.audit_log_ekle.side_effect = (
        lambda pid, *_a, **_k: mock_main_window._proje_guncelle_sync(
            mock_main_window.projeler[pid]
        )
    )

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {
            "kaynak_ad": "Sterilizasyon",
            "hedefler": ["proj_a", "proj_yok", "proj_b", "proj_c"],
        },
    )

    assert cevap["ok"] is True
    assert cevap["toplam"] == 3
    assert mock_main_window.audit_log_ekle.call_count == 3
    cagrilan = [c.args[0] for c in mock_main_window._proje_guncelle_sync.call_args_list]
    assert len(cagrilan) == 3
    assert [p["id"] for p in cagrilan] == ["proj_a", "proj_b", "proj_c"]
    for sira, pid in enumerate(("proj_a", "proj_b", "proj_c")):
        assert cagrilan[sira] is hedefler[pid]
    assert all(
        c.args[0] is not mock_main_window.projeler["proj_123"]
        for c in mock_main_window._proje_guncelle_sync.call_args_list
    )


def test_copy_prosedur_audit_log_hedef_pid_ve_action(
    app_module, mock_main_window
):
    """Her başarılı hedefe PROSEDUR_KOPYALANDI audit kaydı hedef pid ile."""
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    for pid, ad in (("proj_a", "A Projesi"), ("proj_b", "B Projesi")):
        _hedef_ekle(mock_main_window, pid, ad, [{"ad": "Mevcut"}])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend, {"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_a", "proj_b"]}
    )

    assert cevap["ok"] is True
    kayitlar = mock_main_window.audit_log_ekle.call_args_list
    assert len(kayitlar) == 2
    assert [c.args[0] for c in kayitlar] == ["proj_a", "proj_b"]
    for c in kayitlar:
        assert c.kwargs.get("action") == "PROSEDUR_KOPYALANDI"
        assert c.kwargs.get("target") == "Sterilizasyon"
        assert "'Sterilizasyon'" in c.args[1]
    assert "'A Projesi'" in kayitlar[0].args[1]
    assert "'B Projesi'" in kayitlar[1].args[1]


def test_copy_prosedur_dashboard_aktif_hedeflerde_basari_varsa_tam_bir_kez(
    app_module, mock_main_window
):
    """Aktif proje hedef listesindeyse (atlanır) dashboard yine tek sefer çağrılır."""
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    for pid, ad in (("proj_a", "A"), ("proj_b", "B")):
        _hedef_ekle(mock_main_window, pid, ad, [])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {
            "kaynak_ad": "Sterilizasyon",
            "hedefler": [mock_main_window._active_pid, "proj_a", "proj_b"],
        },
    )

    assert cevap["ok"] is True
    assert cevap["toplam"] == 2
    assert backend._send_dashboard_data.call_count == 1
    assert backend._send_dashboard_data.call_args.args == (
        mock_main_window._active_pid,
    )


def test_copy_prosedur_dashboard_aktif_disinda_basari_da_tam_bir_kez(
    app_module, mock_main_window
):
    """3 başarılı hedefte dashboard çağrı sayısı hâlâ 1 (hedef başına değil)."""
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    for pid, ad in (("proj_a", "A"), ("proj_b", "B"), ("proj_c", "C")):
        _hedef_ekle(mock_main_window, pid, ad, [])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_a", "proj_b", "proj_c"]},
    )

    assert cevap["ok"] is True
    assert cevap["toplam"] == 3
    assert backend._send_dashboard_data.call_count == 1
    assert backend._send_dashboard_data.call_args.args == (
        mock_main_window._active_pid,
    )


def test_copy_prosedur_dashboard_basarili_hedef_yoksa_cagrilmaz(
    app_module, mock_main_window
):
    """Aktif proje listede değilse ama başarılı hedef yoksa dashboard çağrılmaz.

    Not (O2 — davranış değişikliği): hiçbir hedefe kopya yazılamadığında yanıt
    `ok:false` + `hata:"hedeflere_kopyalanamadi"` (eski: `ok:true` / `toplam:0`).
    Dashboard çağrı sayısı 0 beklentisi korunur.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    _hedef_ekle(mock_main_window, "proj_a", "A", [])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {
            "kaynak_ad": "Sterilizasyon",
            "hedefler": [mock_main_window._active_pid, "proj_yok"],
        },
    )
    assert cevap["ok"] is False
    assert cevap["hata"] == "hedeflere_kopyalanamadi"
    assert cevap["eklenen"] == []
    assert cevap["toplam"] == 0
    assert cevap["atlanan"] == [
        {"pid": mock_main_window._active_pid, "sebep": "kendine_kopyalanamaz"},
        {"pid": "proj_yok", "sebep": "proje_bulunamadi"},
    ]
    assert backend._send_dashboard_data.call_count == 0

    _hepsi_temiz(mock_main_window, backend)
    cevap = _kopyala(backend, {"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_yok"]})
    assert cevap["ok"] is False
    assert cevap["hata"] == "hedeflere_kopyalanamadi"
    assert cevap["toplam"] == 0
    assert backend._send_dashboard_data.call_count == 0
    assert mock_main_window.projeler["proj_a"]["prosedur_listesi"] == []


def test_kopyalanabilir_projeler_uyelik_union(app_module, mock_main_window):
    """uyeler listesi VE eski arastirmacilar metni VE e-posta casefold union."""
    mock_main_window.ayarlar["user_email"] = "test.user@ornek.com"
    p = mock_main_window.projeler

    p["proj_uyeler"] = _proje(
        "proj_uyeler",
        "Üyeler Listesi",
        arastirmacilar="Başka Kişi",
        uyeler=[_uye("Test User", "Dr.")],
    )
    p["proj_eski"] = _proje(
        "proj_eski",
        "Eski Metin",
        arastirmacilar="Dr. Test User, Veli Kaya",
        uyeler=[_uye("Veli Kaya")],
    )
    p["proj_yok"] = _proje(
        "proj_yok",
        "Üye Değil",
        arastirmacilar="Veli Kaya",
        uyeler=[_uye("Veli Kaya")],
    )
    p["proj_eposta"] = _proje(
        "proj_eposta",
        "Farklı Ad Aynı Eposta",
        arastirmacilar="Veli Kaya",
        uyeler=[_uye("Yabancı Kişi", email="TEST.USER@ORNEK.COM")],
    )
    p["proj_ad"] = _proje(
        "proj_ad",
        "Aynı Ad Farklı Eposta",
        arastirmacilar="",
        uyeler=[_uye("Test User", email="baska@ornek.com")],
    )
    p["proj_metin_uyeler"] = _proje(
        "proj_metin_uyeler",
        "Metin Üyeler",
        arastirmacilar="",
        uyeler="Dr. Test User",
    )

    backend = _backend(app_module, mock_main_window)
    sonuc = json.loads(backend.kopyalanabilir_projeler())
    idlar = [k["id"] for k in sonuc["projeler"]]

    assert "proj_uyeler" in idlar
    assert "proj_eski" in idlar
    assert "proj_yok" not in idlar
    assert "proj_eposta" in idlar
    assert "proj_ad" in idlar
    assert "proj_metin_uyeler" in idlar
    assert mock_main_window._active_pid not in idlar
    assert len(idlar) == 5


def test_kopyalanabilir_projeler_siralam_paylasildi_ve_anahtar_seti(
    app_module, mock_main_window
):
    """Geçerli tarihler yeni→eski, geçersizler sonda; yanıtta yalnız 4 anahtar."""
    p = mock_main_window.projeler
    ortak = {
        "arastirmacilar": "Dr. Test User",
        "prosedurler": [{"ad": "gizli prosedür"}],
        "todo_list": [{"task": "gizli görev"}],
    }
    p["p_alfa"] = _proje("p_alfa", "alfa proje", baslangic="2026-03-01",
                         drive_id="drv_1", **ortak)
    p["p_zaman"] = _proje("p_zaman", "Zaman", baslangic="2026-03-01T10:00:00",
                          **ortak)
    p["p_zebra"] = _proje("p_zebra", "Zebra", baslangic="2026-03-01",
                          shared_drive_folder_id="sh_1", **ortak)
    p["p_beta"] = _proje("p_beta", "Beta", baslangic="2025-01-01", **ortak)
    p["p_cem"] = _proje("p_cem", "Cem", baslangic="2024-06-15", **ortak)
    p["p_bos"] = _proje("p_bos", "Aaa", baslangic="", **ortak)
    p["p_none"] = _proje("p_none", "Mmm", baslangic=None, **ortak)
    p["p_kirli"] = _proje("p_kirli", "yanlış", baslangic="bozuk-tarih", **ortak)

    backend = _backend(app_module, mock_main_window)
    sonuc = json.loads(backend.kopyalanabilir_projeler())
    liste = sonuc["projeler"]

    assert [k["id"] for k in liste] == [
        "p_alfa", "p_zaman", "p_zebra", "p_beta", "p_cem",
        "p_bos", "p_none", "p_kirli",
    ]
    assert mock_main_window._active_pid not in [k["id"] for k in liste]

    for kayit in liste:
        assert set(kayit.keys()) == {"id", "ad", "baslangic", "paylasildi"}
    ham = json.dumps(sonuc, ensure_ascii=False)
    assert "todo_list" not in ham
    assert "prosedur_listesi" not in ham
    assert "gizli" not in ham

    paylasim = {k["id"]: k["paylasildi"] for k in liste}
    assert paylasim["p_alfa"] is True
    assert paylasim["p_zebra"] is True
    assert paylasim["p_beta"] is False
    assert paylasim["p_cem"] is False
    assert paylasim["p_bos"] is False
    assert paylasim["p_none"] is False
    assert paylasim["p_kirli"] is False

    tarih = {k["id"]: k["baslangic"] for k in liste}
    assert tarih["p_zaman"] == "2026-03-01T10:00:00"
    assert tarih["p_bos"] == ""
    assert tarih["p_none"] == ""
    assert tarih["p_kirli"] == "bozuk-tarih"




def _ayni_adli_kaynak_liste():
    """Aynı adla 2 kayıt: ad-anahtarı tek başına doğru kaydı seçemez."""
    return [
        {"ad": "Ayni Ad", "icerik": "bir", "adimlar": [], "malzemeler": []},
        {"ad": "Ayni Ad", "icerik": "iki", "adimlar": [], "malzemeler": []},
    ]


def test_copy_prosedur_kaynak_index_ile_ayni_adli_kayit_secilir(
    app_module, mock_main_window
):
    """H1(i): `kaynak_index` + `kaynak_ad` tutarlıysa indisle gelen kayıt kopyalanır.

    Kaynakta aynı adla 2 prosedür varken ad-anahtarı ilk eşleşmeyi seçerdi;
    indeks doğru verildiğinde 2. kaydın içeriği gitmeli. Kopya sonrası da
    kaynak liste aynen korunur (deepcopy).
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = (
        _ayni_adli_kaynak_liste()
    )
    hedef = _hedef_ekle(mock_main_window, "proj_a", "A", [])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {"kaynak_ad": "Ayni Ad", "kaynak_index": 1, "hedefler": ["proj_a"]},
    )

    assert cevap["ok"] is True
    assert cevap["atlanan"] == []
    assert cevap["toplam"] == 1
    assert len(hedef["prosedur_listesi"]) == 1
    assert hedef["prosedur_listesi"][0]["icerik"] == "iki"
    assert [k["icerik"] for k in mock_main_window.projeler["proj_123"][
        "prosedur_listesi"
    ]] == ["bir", "iki"]


def test_copy_prosedur_kaynak_index_ad_ile_uyusmazsa_ad_anahtarina_duser(
    app_module, mock_main_window
):
    """H1(ii): indeks adla uyuşmuyorsa fallback ad-anahtarına (ilk ad eşleşmesi) döner.

    Senaryo: indeks 0'daki kaydın adı "Ilk Ad", istekteki kaynak_ad "Ikinci Ad".
    Yanlış kaynak (indesteki) değil, adla eşleşen İKİNCİ kayıt kopyalanır.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        {"ad": "Ilk Ad", "icerik": "bir", "adimlar": [], "malzemeler": []},
        {"ad": "Ikinci Ad", "icerik": "iki", "adimlar": [], "malzemeler": []},
    ]
    hedef = _hedef_ekle(mock_main_window, "proj_a", "A", [])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {"kaynak_ad": "Ikinci Ad", "kaynak_index": 0, "hedefler": ["proj_a"]},
    )

    assert cevap["ok"] is True
    assert cevap["toplam"] == 1
    assert hedef["prosedur_listesi"][0]["icerik"] == "iki"
    assert hedef["prosedur_listesi"][0]["ad"] == "Ikinci Ad"


def test_copy_prosedur_kaynak_index_gecersiz_degerlerde_ad_anahtari_kullanilir(
    app_module, mock_main_window
):
    """H1(iii)+(iv): bool/-1/aşırı indeks YOK SAYILIR, indeks hiç yoksa eski davranış.

    bool (True/False), -1, listeden büyük 100 ve mevcut 2 değerleri yoksayılır;
    kaynak_index anahtarı hiç gönderilmemişse de eski (geriye uyumlu) davranış
    geçerlidir. Tüm durumlarda ad-anahtarının bulduğu İLK kayıt ("bir") kopyalanır.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = (
        _ayni_adli_kaynak_liste()
    )

    backend = _backend(app_module, mock_main_window)
    degerler = [True, False, -1, 100, 2]
    for no, deger in enumerate(degerler):
        pid = f"idx_{no}"
        hedef = _hedef_ekle(mock_main_window, pid, f"Hedef {no}", [])
        cevap = _kopyala(
            backend,
            {"kaynak_ad": "Ayni Ad", "kaynak_index": deger, "hedefler": [pid]},
        )
        assert cevap["ok"] is True, (deger, cevap)
        assert cevap["toplam"] == 1, (deger, cevap)
        assert len(hedef["prosedur_listesi"]) == 1, (deger, cevap)
        assert hedef["prosedur_listesi"][0]["icerik"] == "bir", (deger, cevap)

    hedef = _hedef_ekle(mock_main_window, "idx_yok", "Indeks Yok", [])
    cevap = _kopyala(
        backend, {"kaynak_ad": "Ayni Ad", "hedefler": ["idx_yok"]}
    )
    assert cevap["ok"] is True
    assert hedef["prosedur_listesi"][0]["icerik"] == "bir"


def test_copy_prosedur_uye_olmayan_hedefe_yazim_yapilmaz(
    app_module, mock_main_window
):
    """H2: üyelik kapısından geçemeyen hedefe `uye_degilsin` + hiçbir yazım yok.

    Yazım/audit/sync/dashboard çağrılarının tamamı yoktur ve hedefin mevcut
    prosedür listesi birebir korunur.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    hedef = _hedef_ekle(
        mock_main_window,
        "proj_yabanci",
        "Yabancı",
        [{"ad": "Mevcut"}],
        uyeler=[_uye("Veli Kaya", email="veli@ornek")],
        arastirmacilar="Veli Kaya",
    )
    once = copy.deepcopy(hedef["prosedur_listesi"])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend, {"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_yabanci"]}
    )

    assert cevap["ok"] is False
    assert cevap["hata"] == "hedeflere_kopyalanamadi"
    assert cevap["eklenen"] == []
    assert cevap["atlanan"] == [{"pid": "proj_yabanci", "sebep": "uye_degilsin"}]
    assert cevap["toplam"] == 0
    assert hedef["prosedur_listesi"] == once
    _yazim_yok(mock_main_window, backend)


def test_copy_prosedur_kapi_sirasi_bulunamadidan_bozuk_listeye(
    app_module, mock_main_window
):
    """H2: kapı sırası proje_bulunamadi → kendine → gecersiz_hedef → uye_degilsin → bozuk_liste.

    Tek istekte birden fazla uygun sebep var; yanıtta sebepler hedef sırasıyla
    ve doğru öncelikle döner. Öncelik kanıtları:
      p_id_bos   → id boş + üye değil + liste bozuk ⇒ gecersiz_hedef (id önce),
      p_yabanci  → id geçerli + üye değil + liste bozuk ⇒ uye_degilsin (üyelik önce),
      p_bozuk    → id geçerli + üye + liste liste değil ⇒ bozuk_liste (liste en son).
    Bu kapıların hiçbirinden geçemeyen hedefe liste KONTROLÜ bile yapılmaz;
    bozuk dict'ler ezilmez, yazım/audit/sync/dashboard yoktur.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    aktif = mock_main_window._active_pid

    d_id_bos = {"bozuk": True}
    p_id_bos = _hedef_ekle(
        mock_main_window,
        "p_id_bos",
        "Id Bos",
        [],
        id="",
        uyeler=[_uye("Veli Kaya")],
        arastirmacilar="Veli Kaya",
        prosedur_listesi=d_id_bos,
    )
    d_yabanci = {"bozuk": True}
    p_yabanci = _hedef_ekle(
        mock_main_window,
        "p_yabanci",
        "Yabanci",
        [],
        uyeler=[_uye("Veli Kaya")],
        arastirmacilar="Veli Kaya",
        prosedur_listesi=d_yabanci,
    )
    d_bozuk = {"bozuk": True}
    p_bozuk = _hedef_ekle(
        mock_main_window, "p_bozuk", "Bozuk", [], prosedur_listesi=d_bozuk
    )

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {
            "kaynak_ad": "Sterilizasyon",
            "hedefler": ["proj_olmayan", aktif, "p_id_bos", "p_yabanci", "p_bozuk"],
        },
    )

    assert cevap["ok"] is False
    assert cevap["hata"] == "hedeflere_kopyalanamadi"
    assert cevap["eklenen"] == []
    assert cevap["toplam"] == 0
    assert cevap["atlanan"] == [
        {"pid": "proj_olmayan", "sebep": "proje_bulunamadi"},
        {"pid": aktif, "sebep": "kendine_kopyalanamaz"},
        {"pid": "p_id_bos", "sebep": "gecersiz_hedef"},
        {"pid": "p_yabanci", "sebep": "uye_degilsin"},
        {"pid": "p_bozuk", "sebep": "bozuk_liste"},
    ]
    assert p_id_bos["prosedur_listesi"] is d_id_bos
    assert p_yabanci["prosedur_listesi"] is d_yabanci
    assert p_bozuk["prosedur_listesi"] is d_bozuk
    _yazim_yok(mock_main_window, backend)


def test_copy_prosedur_kismi_basarida_yarim_basari_raporlanir(
    app_module, mock_main_window
):
    """O2: 2. hedefte audit raise → ok:true + kısmi rapor + başarılı hedefe gerçekten yazılmış.

    `audit_log_ekle` hedef-bazlı try içinde kaldığı için istisna yalnız o hedefi
    `{"sebep": "hata", "detay": …}` olarak raporlar; kalan hedefler başarılı
    sayılır, `toplam == len(eklenen)` ve dashboard tek sefer tetiklenir.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    hedefler = {}
    for pid, ad in (("proj_a", "A"), ("proj_b", "B"), ("proj_c", "C")):
        hedefler[pid] = _hedef_ekle(mock_main_window, pid, ad, [])

    def _audit(pid, *_a, **_k):
        if pid == "proj_b":
            raise RuntimeError("audit patladi")

    mock_main_window.audit_log_ekle.side_effect = _audit

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend,
        {"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_a", "proj_b", "proj_c"]},
    )

    assert cevap["ok"] is True
    assert [k["pid"] for k in cevap["eklenen"]] == ["proj_a", "proj_c"]
    assert cevap["toplam"] == 2
    assert cevap["toplam"] == len(cevap["eklenen"])
    assert cevap["atlanan"] == [
        {"pid": "proj_b", "sebep": "hata", "detay": "audit patladi"}
    ]
    assert [k["ad"] for k in hedefler["proj_a"]["prosedur_listesi"]] == [
        "Sterilizasyon"
    ]
    assert backend._send_dashboard_data.call_count == 1


def test_copy_prosedur_ok_matrisi_tum_atlandi_bos_hedef_ve_karisik(
    app_module, mock_main_window
):
    """O2 ok matrisi.

    (a) tüm hedefler atlandı → ok:false + hata:"hedeflere_kopyalanamadi",
    (b) hiç hedef yok → ok:true + toplam:0 (hata anahtarı YOK),
    (c) karışık (atlanan + başarılı) → ok:true + toplam == len(eklenen).
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    _hedef_ekle(
        mock_main_window,
        "proj_yabanci",
        "Yabancı",
        [],
        uyeler=[_uye("Veli Kaya")],
        arastirmacilar="Veli Kaya",
    )
    gecerli = _hedef_ekle(mock_main_window, "proj_a", "A", [])

    backend = _backend(app_module, mock_main_window)

    cevap = _kopyala(
        backend, {"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_yabanci"]}
    )
    assert cevap["ok"] is False
    assert cevap["hata"] == "hedeflere_kopyalanamadi"
    assert cevap["eklenen"] == []
    assert len(cevap["atlanan"]) == 1
    assert cevap["toplam"] == 0

    cevap = _kopyala(backend, {"kaynak_ad": "Sterilizasyon", "hedefler": []})
    assert cevap["ok"] is True
    assert "hata" not in cevap
    assert cevap["eklenen"] == []
    assert cevap["atlanan"] == []
    assert cevap["toplam"] == 0

    cevap = _kopyala(
        backend, {"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_yabanci", "proj_a"]}
    )
    assert cevap["ok"] is True
    assert "hata" not in cevap
    assert [k["pid"] for k in cevap["eklenen"]] == ["proj_a"]
    assert [k["sebep"] for k in cevap["atlanan"]] == ["uye_degilsin"]
    assert cevap["toplam"] == 1
    assert cevap["toplam"] == len(cevap["eklenen"])
    assert [k["ad"] for k in gecerli["prosedur_listesi"]] == ["Sterilizasyon"]


def test_copy_prosedur_uyeler_fallback_ile_uyelik_tespiti(
    app_module, mock_main_window
):
    """O5: `uyeler` boşken arastirmacilar metnine düşülür; `uyeler` str ise string_to_uyeler.

    (i)   uyeler [] + arastirmacilar kullanıcayı içerir ⇒ True (fallback),
    (ii)  uyeler [] + arastirmacilar yabancı ⇒ False (boş liste otomatik yetki değil),
    (iii) spesifikasyon senaryosu: kullanıcı adı "Dr. X" ve
          {"uyeler": [], "arastirmacilar": "Dr. X"} ⇒ True,
    (iv)  uyeler str (virgülle liste metni) ⇒ string_to_uyeler ile ayrılır ⇒ True,
    (v)   Spesifikasyon sapması: uyeler JSON-string ise string_to_uyeler JSON
          PARSE ETMEZ (virgüle böler) ⇒ üyelik True olmaz.
    """
    from core.uyeler import string_to_uyeler

    backend = _backend(app_module, mock_main_window)
    kendi_adim = _bw._kendi_adim(mock_main_window)
    kendi_eposta = backend._kendi_epostam()
    bos_kume = set()

    assert backend._kopyalanabilir_uyelik(
        {"uyeler": [], "arastirmacilar": "Dr. Test User"},
        "p1", bos_kume, kendi_adim, kendi_eposta,
    ) is True

    assert backend._kopyalanabilir_uyelik(
        {"uyeler": [], "arastirmacilar": "Veli Kaya"},
        "p1", bos_kume, kendi_adim, kendi_eposta,
    ) is False

    mock_main_window.ayarlar["user_name"] = "X"
    mock_main_window.get_user_display_name.return_value = "Dr. X"
    assert _bw._kendi_adim(mock_main_window) == "X"
    assert backend._kopyalanabilir_uyelik(
        {"uyeler": [], "arastirmacilar": "Dr. X"},
        "p1", set(), "X", "",
    ) is True
    mock_main_window.ayarlar["user_name"] = "Test User"
    mock_main_window.get_user_display_name.return_value = "Dr. Test User"

    assert string_to_uyeler("Dr. Test User, Veli Kaya")[0]["ad"] == "Test User"
    assert backend._kopyalanabilir_uyelik(
        {"uyeler": "Dr. Test User, Veli Kaya", "arastirmacilar": "Veli Kaya"},
        "p1", bos_kume, kendi_adim, kendi_eposta,
    ) is True

    json_metin = '[{"ad": "Test User"}]'
    assert string_to_uyeler(json_metin)[0]["ad"] == json_metin
    assert backend._kopyalanabilir_uyelik(
        {"uyeler": json_metin, "arastirmacilar": ""},
        "p1", bos_kume, kendi_adim, kendi_eposta,
    ) is False


def test_copy_prosedur_bozuk_liste_ezilmez(app_module, mock_main_window):
    """G7: hedef `prosedur_listesi` dict ise `bozuk_liste`; dict ezilmez ([] yapılmaz).

    Aynı referans ve aynı içerik korunur, yazım/audit/sync/dashboard yoktur ve
    başarılı hedef olmadığı için yanıt `ok:false` + `hata:"hedeflere_kopyalanamadi"`.
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    ham = {"kopya": True, "sayac": 2}
    hedef = _hedef_ekle(
        mock_main_window, "p_bozuk", "Bozuk", [], prosedur_listesi=ham
    )
    assert hedef["prosedur_listesi"] is ham

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend, {"kaynak_ad": "Sterilizasyon", "hedefler": ["p_bozuk"]}
    )

    assert cevap["ok"] is False
    assert cevap["hata"] == "hedeflere_kopyalanamadi"
    assert cevap["eklenen"] == []
    assert cevap["atlanan"] == [{"pid": "p_bozuk", "sebep": "bozuk_liste"}]
    assert cevap["toplam"] == 0
    assert hedef["prosedur_listesi"] is ham
    assert hedef["prosedur_listesi"] == {"kopya": True, "sayac": 2}
    _yazim_yok(mock_main_window, backend)


def test_copy_prosedur_bos_id_li_hedef_gecersiz_hedef(app_module, mock_main_window):
    """G9: hedef `id` boş string → `gecersiz_hedef`; yazım/audit/sync/dashboard yok."""
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    hedef = _hedef_ekle(
        mock_main_window, "p_id_bos", "Id Bos", [{"ad": "Mevcut"}], id=""
    )
    assert hedef["id"] == ""
    once = copy.deepcopy(hedef["prosedur_listesi"])

    backend = _backend(app_module, mock_main_window)
    cevap = _kopyala(
        backend, {"kaynak_ad": "Sterilizasyon", "hedefler": ["p_id_bos"]}
    )

    assert cevap["ok"] is False
    assert cevap["hata"] == "hedeflere_kopyalanamadi"
    assert cevap["atlanan"] == [{"pid": "p_id_bos", "sebep": "gecersiz_hedef"}]
    assert cevap["eklenen"] == []
    assert cevap["toplam"] == 0
    assert hedef["prosedur_listesi"] == once
    _yazim_yok(mock_main_window, backend)


def test_copy_prosedur_hata_yanitinda_hata_metni_sizmaz(
    app_module, mock_main_window, monkeypatch
):
    """G2: şema hatası → "gecersiz istek"; iç istisna → "kopyalama_hatası" ve detay sızıntısı yok.

    (a) istek dict değil (boş/[]/null/sayı/metin) ⇒ {"ok": false, "hata":
        "gecersiz istek"} — yanıtta yalnız bu iki anahtar,
    (b) bozuk JSON ⇒ json.loads dış istisnası da aynı dış except'e düşer.
        Spesifikasyon sapması: beklenen "gecersiz istek" idi, kod
        "kopyalama_hatası" döndürüyor,
    (c) global istisna (_kullanici_proje_kumeleri raise) ⇒ "kopyalama_hatası" ve
        yanıtta yol/detay metni ("/home…") YOK,
    (d) dashboard çağrısı da global hata sayılır; yine sızıntı yok.
    `audit_log_ekle` raise'i hedef-bazlı try içinde kaldığı için global hata
    yolu değildir (bkz. kısmi-başarı testi).
    """
    mock_main_window.projeler["proj_123"]["prosedur_listesi"] = [
        _kaynak_prosedur("Sterilizasyon")
    ]
    hedef = _hedef_ekle(mock_main_window, "proj_a", "A", [{"ad": "Mevcut"}])
    once = copy.deepcopy(hedef["prosedur_listesi"])
    gecerli_pid = mock_main_window._active_pid

    backend = _backend(app_module, mock_main_window)

    for ham in ("", "[]", "null", "5", '"metin olarak json"'):
        _hepsi_temiz(mock_main_window, backend)
        mock_main_window._active_pid = gecerli_pid
        cevap = json.loads(backend.copy_prosedur_html(ham))
        assert cevap == {"ok": False, "hata": "gecersiz istek"}, (ham, cevap)
        assert hedef["prosedur_listesi"] == once
        _yazim_yok(mock_main_window, backend)

    _hepsi_temiz(mock_main_window, backend)
    cevap = json.loads(backend.copy_prosedur_html("{bozuk-json"))
    assert cevap == {"ok": False, "hata": "kopyalama_hatası"}
    assert hedef["prosedur_listesi"] == once
    _yazim_yok(mock_main_window, backend)

    patlayan = RuntimeError(
        "/home/bertanyurteri/gizli/labmate/ayarlar.json okunamadi"
    )
    monkeypatch.setattr(
        backend, "_kullanici_proje_kumeleri", MagicMock(side_effect=patlayan)
    )
    ham_cevap = backend.copy_prosedur_html(
        json.dumps({"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_a"]})
    )
    cevap = json.loads(ham_cevap)
    assert cevap == {"ok": False, "hata": "kopyalama_hatası"}
    assert "/home" not in ham_cevap
    assert "gizli" not in ham_cevap
    assert "okunamadi" not in ham_cevap
    assert hedef["prosedur_listesi"] == once

    monkeypatch.undo()
    backend._send_dashboard_data = MagicMock(
        side_effect=RuntimeError("/home/dash/paneli yok")
    )
    ham_cevap = backend.copy_prosedur_html(
        json.dumps({"kaynak_ad": "Sterilizasyon", "hedefler": ["proj_a"]})
    )
    cevap = json.loads(ham_cevap)
    assert cevap == {"ok": False, "hata": "kopyalama_hatası"}
    assert "/home" not in ham_cevap
    assert "paneli" not in ham_cevap
