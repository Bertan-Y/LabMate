# -*- coding: utf-8 -*-
"""Görev atama (assigned_to) ve dashboard payload testleri.

Kapsanan değişiklikler (core/backend_web.py):
  A) Modül-yerel yardımcılar: _metin_deger, _kendi_adim, _dedupe_adlar,
     _unvansiz_metin, _kisi_adlari, _atanabilir_kisiler, _normalize_assigned_to
  A) WebBackend._normalize_assigned_to sarmalayıcısı (self.main_window kendi adı)
  A) _send_dashboard_data → active_project["atanabilir_kisiler"] (title'sız,
     dedupe, kendi adı hariç) + title'sız active_project["arastirmacilar"]
  A) save_yapilacak_html → yeni görev ve güncelleme dalında assigned_to
     normalizasyonu
  A) Atama kuralı: literal "Ben" → kendi gerçek adı (kimlik koruması);
     kendi gerçek adı saklanır, "Ben" yapılmaz; kendi adı boşsa "Ben"
     aynen kalır; toggle_yapilacak_confirmed → completed_by normalize + string
"""
import json
from unittest.mock import MagicMock

import pytest

from core.backend_web import (
    _atanabilir_kisiler,
    _dedupe_adlar,
    _kendi_adim,
    _kisi_adlari,
    _metin_deger,
    _normalize_assigned_to,
    _unvansiz_metin,
)


def _dashboard(app_module, mock_main_window):
    """request_data → tek update_data payload'u döndürür."""
    backend = app_module.WebBackend(mock_main_window)
    cikan = []
    backend.update_data.connect(lambda d: cikan.append(json.loads(d)))
    backend.request_data()
    assert len(cikan) == 1, "tek dashboard push bekleniyor"
    return backend, cikan[0]


def _uye(ad, unvan="", rol="member"):
    return {"ad": ad, "unvan": unvan, "email": None, "rol": rol}


# ═══════════════════════════════════════════════════════════════════════════
# 1) Payload: active_project["atanabilir_kisiler"] / ["arastirmacilar"]
# ═══════════════════════════════════════════════════════════════════════════
def test_payload_kendi_adim_ve_unvanli_isim_yok(app_module, mock_main_window):
    """conftest projesi: tek kişi kendi adı → liste boş, unvan yok."""
    _, veri = _dashboard(app_module, mock_main_window)
    ap = veri["active_project"]

    adlar = ap["atanabilir_kisiler"]
    assert adlar == []
    assert not any("Test User" in a for a in adlar)
    assert not any(a.startswith(("Dr.", "Prof.", "Öğrenci")) for a in adlar)
    # arastirmacilar alanı da title'sız (fallback: string_to_uyeler → display_liste)
    assert ap["arastirmacilar"] == "Test User"
    assert "Dr." not in ap["arastirmacilar"]


def test_payload_diger_uyeler_listede_ve_unvansiz(app_module, mock_main_window):
    p = mock_main_window.projeler["proj_123"]
    p["uyeler"] = [
        _uye("Test User", "Dr.", rol="owner"),
        _uye("Veli Kaya", "Prof. Dr."),
        _uye("Hakan Öz", "Öğrenci"),
    ]

    _, veri = _dashboard(app_module, mock_main_window)
    ap = veri["active_project"]

    # sıra korunur, kendi adı hariç, unvanlar temizlenir
    assert ap["atanabilir_kisiler"] == ["Veli Kaya", "Hakan Öz"]
    assert "Test User" not in ap["atanabilir_kisiler"]
    assert ap["arastirmacilar"] == "Test User, Veli Kaya, Hakan Öz"
    for unvan in ("Dr.", "Prof. Dr.", "Öğrenci"):
        assert unvan not in ap["arastirmacilar"]


def test_payload_yazim_variantlari_tek_satira_duser(app_module, mock_main_window):
    """kendi adının yazımları tamamen düşer; başka kişinin yazımları tek satır."""
    p = mock_main_window.projeler["proj_123"]
    p["uyeler"] = [
        _uye("test user"),
        _uye("Dr. Test User"),
        _uye("Dr. Veli Kaya"),
        _uye("veli kaya"),
    ]

    _, veri = _dashboard(app_module, mock_main_window)
    ap = veri["active_project"]

    assert ap["atanabilir_kisiler"] == ["Veli Kaya"]
    assert ap["arastirmacilar"] == "test user, Veli Kaya"


def test_payload_arastirmacilar_fallback_unvansiz(app_module, mock_main_window):
    """uyeler boş → get_dynamic_arastirmacilar unvanlı döndürse bile title'sız."""
    p = mock_main_window.projeler["proj_123"]
    p["uyeler"] = []
    p["arastirmacilar"] = ""
    mock_main_window.get_dynamic_arastirmacilar.return_value = "Dr. Ayşe Demir"

    _, veri = _dashboard(app_module, mock_main_window)
    ap = veri["active_project"]

    assert ap["arastirmacilar"] == "Ayşe Demir"
    assert "Dr." not in ap["arastirmacilar"]
    assert ap["atanabilir_kisiler"] == ["Ayşe Demir"]
    # uyeler alanı hâlâ boş (fallback yalnız display/atanabilir üretiminde kullanılır)
    assert ap["uyeler"] == []


def test_payload_fallback_magicmock_metin_deger_bos_yapar(app_module, mock_main_window):
    """get_dynamic_arastirmacilar str olmayan değer döndürürse çökmez, "" olur."""
    p = mock_main_window.projeler["proj_123"]
    p["uyeler"] = []
    p["arastirmacilar"] = ""
    mock_main_window.get_dynamic_arastirmacilar = MagicMock()

    _, veri = _dashboard(app_module, mock_main_window)
    ap = veri["active_project"]

    assert ap["arastirmacilar"] == ""
    assert ap["atanabilir_kisiler"] == []


def test_payload_send_dashboard_data_dogrudan_cagrilir(app_module, mock_main_window):
    """_send_dashboard_data(pid) doğrudan çağrıldığında da alanlar üretilir."""
    p = mock_main_window.projeler["proj_123"]
    p["uyeler"] = [_uye("Test User", "Dr.", rol="owner"), _uye("Cem Doğan")]

    backend = app_module.WebBackend(mock_main_window)
    cikan = []
    backend.update_data.connect(lambda d: cikan.append(json.loads(d)))
    backend._send_dashboard_data("proj_123")

    assert len(cikan) == 1
    ap = cikan[0]["active_project"]
    assert ap["atanabilir_kisiler"] == ["Cem Doğan"]
    assert ap["arastirmacilar"] == "Test User, Cem Doğan"


# ═══════════════════════════════════════════════════════════════════════════
# 2) Yardımcılar (modül düzeyi)
# ═══════════════════════════════════════════════════════════════════════════
def test_metin_deger_sadece_str_kabul_eder():
    assert _metin_deger("  Veli  ") == "Veli"
    assert _metin_deger("") == ""
    assert _metin_deger(None) == ""
    assert _metin_deger(5) == ""
    assert _metin_deger({"ad": "x"}) == ""
    assert _metin_deger(MagicMock()) == ""


def test_kendi_adim_ayarlar_unvan_ve_fallback(mock_main_window):
    assert _kendi_adim(mock_main_window) == "Test User"

    mock_main_window.ayarlar["user_name"] = ""
    assert _kendi_adim(mock_main_window) == "Test User"  # get_user_name_plain

    mock_main_window.ayarlar["user_name"] = "Prof. Dr. Ayşe Demir"
    assert _kendi_adim(mock_main_window) == "Ayşe Demir"  # unvan temizlenir


def test_kendi_adim_ayarlar_dict_degil_ve_hata():
    mw = MagicMock()
    mw.ayarlar = None
    mw.get_user_name_plain.return_value = " Zeynep "
    assert _kendi_adim(mw) == "Zeynep"

    mw.get_user_name_plain.side_effect = RuntimeError("bozuk")
    assert _kendi_adim(mw) == ""


def test_dedupe_adlar_sira_korunur_bos_atlanir():
    assert _dedupe_adlar(["B", "A", "b", None, "", "   ", "A", "C"]) == ["B", "A", "C"]
    assert _dedupe_adlar(None) == []


def test_unvansiz_metin_unvan_ve_tekrar():
    assert (
        _unvansiz_metin("Dr. Veli Kaya, Prof. Dr. Veli Kaya, Öğrenci Cem")
        == "Veli Kaya, Cem"
    )
    assert _unvansiz_metin("") == ""
    assert _unvansiz_metin(None) == ""
    assert _unvansiz_metin(123) == ""


def test_kisi_adlari_kendi_ve_ben_haric():
    kaynak = [
        _uye("Test User", "Dr."),
        _uye("Veli Kaya", "Prof. Dr."),
        _uye("Ben"),
        _uye(""),
        "duz-string",  # display_ad dict olmayanda ""
    ]
    assert _kisi_adlari(kaynak, "Test User") == ["Veli Kaya"]
    # kendi_adim boşken yalnız "ben" ve boş/adaysız kayıtlar düşer
    assert _kisi_adlari(kaynak, "") == ["Test User", "Veli Kaya"]


def test_atanabilir_kisiler_string_fallback_ve_yazim_tekrari():
    uyeler = [_uye("Test User", "Dr.")]
    assert _atanabilir_kisiler(
        uyeler, "Dr. Veli Kaya, veli kaya", "Test User"
    ) == ["Veli Kaya"]
    # kendi adı yazımları tek satıra iner (kendi adı boşken)
    assert _atanabilir_kisiler(
        [_uye("test user"), _uye("Dr. Test User"), _uye("Test User")], "", ""
    ) == ["test user"]
    assert _atanabilir_kisiler([], "", "") == []


# ═══════════════════════════════════════════════════════════════════════════
# 3) _normalize_assigned_to
# ═══════════════════════════════════════════════════════════════════════════
def test_normalize_assigned_to_ben_sira_ve_tekrar(app_module, mock_main_window):
    """sarmalayıcı: literal "Ben" → kendi gerçek adı; tekrar tek satıra iner.

    Kilitlenen: paylaşımlı depoda "Ben" etiketi kaydedilmez, kayıtta gerçek
    kendi adı saklanır; kendi adının kendi yazımıyla tekrarı tek satıra düşer.
    """
    backend = app_module.WebBackend(mock_main_window)
    assert backend._normalize_assigned_to(
        ["Öğrenci Test User", "Dr. Veli Kaya", "test USER", "Cem"]
    ) == ["Test User", "Veli Kaya", "Cem"]
    assert backend._normalize_assigned_to(["Ben", "Test User"]) == ["Test User"]


def test_normalize_assigned_to_kendi_adim_yoksa_ben_yok():
    assert _normalize_assigned_to(
        ["Dr. Veli Kaya", "Öğrenci Cem"], ""
    ) == ["Veli Kaya", "Cem"]


def test_normalize_assigned_to_sira_korunur_tekrar_tek_satir():
    assert _normalize_assigned_to(
        ["Cem", "Dr. Veli Kaya", "veli kaya", "Ayşe"], "Test User"
    ) == ["Cem", "Veli Kaya", "Ayşe"]
    assert _normalize_assigned_to(
        "Dr. Veli Kaya, Cem", "Test User"
    ) == ["Veli Kaya", "Cem"]
    assert _normalize_assigned_to([None, 5, {"ad": "x"}, "Cem"], "Test User") == ["Cem"]


@pytest.mark.parametrize(
    "girdi",
    [None, "", [], {}, {"ad": "Veli"}, 7, 2.5, True],
)
def test_normalize_assigned_to_alakasiz_girdi_bos(girdi):
    assert _normalize_assigned_to(girdi, "Test User") == []


def test_normalize_assigned_to_kendi_adim_bosken_ben_kaybolmaz():
    """kendi adı çözülemiyorsa "Ben" susturulmaz, aynen saklanır.

    Kilitlenen: kendi_adim boşken kimlik kaybı olmaz — tek kişi bile olsa
    atanan ad listede görünür kalır.
    """
    assert _normalize_assigned_to(["Ben", "Cemre"], "") == ["Ben", "Cemre"]
    assert _normalize_assigned_to("Ben, Cemre", "") == ["Ben", "Cemre"]


def test_normalize_assigned_to_paylasimli_kendi_gercek_adi_ben_yapilmaz():
    """paylaşımlı proje: başkalarının adı "Ben" etiketi almaz, kendi adı da.

    Kilitlenen: kayıtta "Ben" YOK; "Cemre" (başkası) ve "Bertan yurteri"
    (kendi gerçek adı) korunur → iki kişi iki kişi olarak görünür.
    """
    sonuc = _normalize_assigned_to(["Ben", "Cemre"], "Bertan yurteri")
    assert sonuc == ["Bertan yurteri", "Cemre"]
    assert "Ben" not in sonuc
    assert "Cemre" in sonuc
    assert "Bertan yurteri" in sonuc
    assert _normalize_assigned_to(["Ben", "Bertan yurteri"], "Bertan yurteri") == [
        "Bertan yurteri"
    ]


def test_normalize_assigned_to_paylasimli_cogu_kisi_gercek_adla():
    """hem "Ben" hem gerçek kendi adı aynı listede tek satıra iner.

    Kilitlenen: sıra korunur, unvan temizlenir, "Ben" kendi adına döner ve
    kendi adının tekrarı dedupe edilir (["Test User", "Veli Kaya", "Cem"]).
    """
    sonuc = _normalize_assigned_to(
        ["Ben", "Öğrenci Test User", "Dr. Veli Kaya", "test USER", "Cem"],
        "Test User",
    )
    assert sonuc == ["Test User", "Veli Kaya", "Cem"]
    assert "Ben" not in sonuc


# ═══════════════════════════════════════════════════════════════════════════
# 4) save_yapilacak_html — yeni görev ve güncelleme dalları
# ═══════════════════════════════════════════════════════════════════════════
def test_save_yapilacak_yeni_gorev_assigned_to_normalize(app_module, mock_main_window):
    """yeni görev dalı: kayıtta gerçek adlar saklanır, "Ben" etiketi yazılmaz.

    Kilitlenen: unvanlar temizlenir, tekrarlar sırayla tek satıra iner ve
    kendi adı ("Öğrenci Test User") gerçek hâliyle ("Test User") kaydedilir.
    """
    backend = app_module.WebBackend(mock_main_window)
    backend.save_yapilacak_html(
        json.dumps(
            {
                "task": "Deney tekrarı",
                "desc": "v2",
                "assigned_to": [
                    "Öğrenci Test User",
                    "Dr. Veli Kaya",
                    "test USER",
                    "Cem",
                ],
            }
        )
    )

    p = mock_main_window.projeler["proj_123"]
    assert len(p["todo_list"]) == 1
    t = p["todo_list"][0]
    assert t["assigned_to"] == ["Test User", "Veli Kaya", "Cem"]
    assert t["task"] == "Deney tekrarı"
    assert t["completed"] is False
    mock_main_window._proje_guncelle_sync.assert_called_with(p)


def test_save_yapilacak_yeni_gorev_assigned_to_yok(app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    backend.save_yapilacak_html(json.dumps({"task": "Atamasız görev"}))

    p = mock_main_window.projeler["proj_123"]
    assert len(p["todo_list"]) == 1
    assert p["todo_list"][0]["assigned_to"] == []


def test_save_yapilacak_guncelleme_assigned_to_normalize(app_module, mock_main_window):
    """güncelleme dalı: kendi gerçek adı "Ben" yapılmadan olduğu gibi saklanır.

    Kilitlenen: "test user" (kendi adının yazımı) "Ben" etiketine çevrilmez,
    kimlik kaydedilen veride korunur; unvan yalnız temizlenir.
    """
    p = mock_main_window.projeler["proj_123"]
    p["todo_list"] = [
        {
            "id": "t1",
            "task": "Eski görev",
            "desc": "",
            "due_date": "",
            "assigned_to": ["Cem"],
            "reminders": [],
            "notified": ["kisi"],
            "completed": False,
        }
    ]

    backend = app_module.WebBackend(mock_main_window)
    backend.save_yapilacak_html(
        json.dumps(
            {"id": "t1", "task": "Yeni görev", "assigned_to": ["Dr. Veli Kaya", "test user"]}
        )
    )

    assert len(p["todo_list"]) == 1
    t = p["todo_list"][0]
    assert t["task"] == "Yeni görev"
    assert t["assigned_to"] == ["Veli Kaya", "test user"]
    assert "Ben" not in t["assigned_to"]
    assert t["notified"] == []


def test_save_yapilacak_guncelleme_assigned_to_yok_mevcut_korunur(
    app_module, mock_main_window
):
    p = mock_main_window.projeler["proj_123"]
    p["todo_list"] = [
        {
            "id": "t1",
            "task": "Eski görev",
            "assigned_to": ["Dr. Veli Kaya", "Cem"],
            "reminders": [],
            "notified": ["kisi"],
            "completed": False,
        }
    ]

    backend = app_module.WebBackend(mock_main_window)
    backend.save_yapilacak_html(json.dumps({"id": "t1", "task": "Güncellendi"}))

    assert len(p["todo_list"]) == 1
    t = p["todo_list"][0]
    assert t["task"] == "Güncellendi"
    # assigned_to gelmedi → mevcut değer korunur (normalize edilmiş hâliyle)
    assert t["assigned_to"] == ["Veli Kaya", "Cem"]


def test_save_yapilacak_guncelleme_var_olmayan_id_dokunmaz(app_module, mock_main_window):
    p = mock_main_window.projeler["proj_123"]
    p["todo_list"] = [
        {"id": "t1", "task": "Eski", "assigned_to": ["Cem"], "notified": []}
    ]

    backend = app_module.WebBackend(mock_main_window)
    backend.save_yapilacak_html(
        json.dumps({"id": "yok-boyle-bir-id", "task": "X", "assigned_to": ["Dr. A"]})
    )

    assert len(p["todo_list"]) == 1
    assert p["todo_list"][0]["task"] == "Eski"
    assert p["todo_list"][0]["assigned_to"] == ["Cem"]


def test_save_yapilacak_literal_ben_yeni_ve_guncelleme_dalinda_gercek_ad(
    app_module, mock_main_window
):
    """literal "Ben" hem yeni görev hem güncelleme dalında gerçek ada döner.

    Kilitlenen: iki dalda da kaydedilen değer "Ben" değil kendi gerçek adıdır
    (Test User); paylaşımlı projede kimlik kaybı yaşanmaz.
    """
    backend = app_module.WebBackend(mock_main_window)
    p = mock_main_window.projeler["proj_123"]

    backend.save_yapilacak_html(
        json.dumps({"task": "Yeni görev", "assigned_to": ["Ben", "Cemre"]})
    )
    yeni = p["todo_list"][0]
    assert yeni["assigned_to"] == ["Test User", "Cemre"]
    assert "Ben" not in yeni["assigned_to"]

    backend.save_yapilacak_html(
        json.dumps(
            {
                "id": yeni["id"],
                "task": "Güncellenen görev",
                "assigned_to": ["Ben", "Dr. Veli Kaya"],
            }
        )
    )
    guncel = p["todo_list"][0]
    assert guncel["task"] == "Güncellenen görev"
    assert guncel["assigned_to"] == ["Test User", "Veli Kaya"]
    assert "Ben" not in guncel["assigned_to"]


def test_save_yapilacak_kendi_adi_bosken_ben_etiketi_kaybolmaz(
    app_module, mock_main_window
):
    """kendi adı hiç çözülemiyorsa "Ben" kaydı silinmez, saklanır.

    Kilitlenen: boş profil/ayarlar durumunda da atanan kişi kaybolmaz.
    """
    mock_main_window.ayarlar["user_name"] = ""
    mock_main_window.get_user_name_plain.return_value = ""
    backend = app_module.WebBackend(mock_main_window)

    backend.save_yapilacak_html(
        json.dumps({"task": "Adı çözülemeyen", "assigned_to": ["Ben", "Cemre"]})
    )

    p = mock_main_window.projeler["proj_123"]
    assert p["todo_list"][0]["assigned_to"] == ["Ben", "Cemre"]


# ═══════════════════════════════════════════════════════════════════════════
# 5) toggle_yapilacak_confirmed — completed_by + audit log
# ═══════════════════════════════════════════════════════════════════════════
def test_toggle_yapilacak_confirmed_completed_by_ve_audit_normalize(
    app_module, mock_main_window
):
    """tamamlayan ad normalize edilir, string yazılır, audit log'a da öyle girer.

    Kilitlenen: completed_by list değil virgülle ayrılmış stringtir; "Ben"
    gönderilmişse kendi gerçek adı, unvanlı gönderilmişse unvansız gerçek ad
    yazılır ve audit log aynı normalize edilmiş değeri alır.
    """
    p = mock_main_window.projeler["proj_123"]
    p["todo_list"] = [
        {"id": "t1", "task": "Ben tamamlıyorum", "assigned_to": ["Cem"],
         "reminders": [], "notified": [], "completed": False},
        {"id": "t2", "task": "Veli tamamlıyor", "assigned_to": [],
         "reminders": [], "notified": [], "completed": False},
    ]
    backend = app_module.WebBackend(mock_main_window)

    backend.toggle_yapilacak_confirmed("t1", "Ben")
    t1 = p["todo_list"][0]
    assert t1["completed"] is True
    assert isinstance(t1["completed_by"], str)
    assert t1["completed_by"] == "Test User"
    assert "Ben" not in t1["completed_by"]

    backend.toggle_yapilacak_confirmed("t2", "Dr. Veli Kaya")
    t2 = p["todo_list"][1]
    assert t2["completed"] is True
    assert isinstance(t2["completed_by"], str)
    assert t2["completed_by"] == "Veli Kaya"

    kayitlar = mock_main_window.audit_logger.log_action.call_args_list
    assert [k.args for k in kayitlar] == [
        ("GOREV_TAMAMLANDI", "Test User", "Görev: Ben tamamlıyorum"),
        ("GOREV_TAMAMLANDI", "Veli Kaya", "Görev: Veli tamamlıyor"),
    ]

    backend.toggle_yapilacak_confirmed("t1", "Ben")
    assert p["todo_list"][0]["completed"] is False
    assert p["todo_list"][0]["completed_by"] == ""
    assert mock_main_window.audit_logger.log_action.call_count == 2
