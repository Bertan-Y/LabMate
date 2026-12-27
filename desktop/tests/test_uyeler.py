# -*- coding: utf-8 -*-
"""core/uyeler.py helper testleri + uyeler/title kuralları.

Kapsanan kurallar:
  1) Dashboard/Qt display: sadece `ad`, title ASLA (öğrenci dâhil).
  2) İşlem geçmişi: title'lı get_user_display_name() — regresyon kilidi.
  4) D3: profil doluysa canlı unvan; boş/default'sa join snapshot.
  5) Cross-platform: uyeler UTF-8 JSON round-trip; os.name mock eşitliği.
  6) Eski proje (uyeler yok) → string fallback.
"""
import json
import os
from unittest.mock import MagicMock, patch

import pytest

from core.uyeler import (
    UNVAN_ON_EKLERI,
    ad_eslesir,
    ad_normalize,
    canli_unvan,
    display_ad,
    display_liste,
    latex_ad,
    string_to_uyeler,
    unvani_temizle,
    uyeler_to_string,
    uyeyi_ekle,
)
from core.window import LabMateWindow


# ═══════════════════════════════════════════════════════════════════════════
# Hafif pencere sahtesi — gerçek LabMateWindow metotları, MagicMock altyapı
# ═══════════════════════════════════════════════════════════════════════════
class _HafifWindow:
    """GUI'sız, gerçek metotlarla çalışan dar pencere sahtesi."""

    get_user_name_plain = LabMateWindow.get_user_name_plain
    get_user_display_name = LabMateWindow.get_user_display_name
    get_dynamic_arastirmacilar = LabMateWindow.get_dynamic_arastirmacilar
    audit_log_ekle = LabMateWindow.audit_log_ekle
    _apply_joined_shared_project = LabMateWindow._apply_joined_shared_project

    def __init__(self, ayarlar=None, projeler=None):
        self.ayarlar = ayarlar if ayarlar is not None else {
            "user_title": "Dr.",
            "user_name": "Test User",
            "user_orcid": "0000-0001",
            "user_institute": "Test Lab",
        }
        self.projeler = projeler if projeler is not None else {}
        self._proje_guncelle_sync = MagicMock()
        self.log_ekle = MagicMock()


# ═══════════════════════════════════════════════════════════════════════════
# 1) Helper birim testleri
# ═══════════════════════════════════════════════════════════════════════════
@pytest.mark.parametrize("girdi,beklenen", [
    ("Dr. Ali Veli", "Ali Veli"),
    ("Prof. Dr. Ayşe Yılmaz", "Ayşe Yılmaz"),
    ("Doç. Dr. Veli Kaya", "Veli Kaya"),
    ("Yrd. Doç. Dr. Can Öztürk", "Can Öztürk"),
    ("Arş. Gör. Deniz Şahin", "Deniz Şahin"),
    ("Öğr. Gör. Ece Akın", "Ece Akın"),
    ("Dr. Öğr. Üyesi Fırat Demir", "Fırat Demir"),
    ("Uzm. Gökhan Aslan", "Gökhan Aslan"),
    ("Öğrenci Hakan Öz", "Hakan Öz"),
    ("Sırasız Ad Soyad", "Sırasız Ad Soyad"),
    ("", ""),
    (None, None),
])
def test_unvani_temizle_on_ekleri_kaldirir(girdi, beklenen):
    assert unvani_temizle(girdi) == beklenen


def test_unvan_on_ekleri_tanili():
    assert "Dr. " in UNVAN_ON_EKLERI
    assert "Öğrenci" in UNVAN_ON_EKLERI
    assert "Prof. Dr. " in UNVAN_ON_EKLERI
    assert "Prof. " in UNVAN_ON_EKLERI
    assert "Doç. " in UNVAN_ON_EKLERI
    assert "Yrd. Doç. " in UNVAN_ON_EKLERI
    assert UNVAN_ON_EKLERI.index("Prof. Dr. ") < UNVAN_ON_EKLERI.index("Prof. ")
    assert UNVAN_ON_EKLERI.index("Yrd. Doç. Dr. ") < UNVAN_ON_EKLERI.index("Yrd. Doç. ")


@pytest.mark.parametrize("girdi,beklenen", [
    ("Prof. Ali Veli", "Ali Veli"),
    ("Doç. Ayşe Yılmaz", "Ayşe Yılmaz"),
    ("Yrd. Doç. Can Öztürk", "Can Öztürk"),
    ("Prof. Dr. Ayşe Yılmaz", "Ayşe Yılmaz"),
    ("Yrd. Doç. Dr. Can Öztürk", "Can Öztürk"),
])
def test_unvani_temizle_bare_on_ekler(girdi, beklenen):
    assert unvani_temizle(girdi) == beklenen


def test_string_to_uyeler_bare_unvani_ayirir():
    uyeler = string_to_uyeler("Prof. Ali Veli, Yrd. Doç. Ayşe Yılmaz")

    assert uyeler == [
        {"ad": "Ali Veli", "unvan": "Prof.", "email": None, "rol": "member"},
        {"ad": "Ayşe Yılmaz", "unvan": "Yrd. Doç.", "email": None, "rol": "member"},
    ]


def test_string_to_uyeler_unvanlari_ayirir():
    uyeler = string_to_uyeler("Dr. Ali Veli, Prof. Dr. Ayşe Yılmaz, Öğrenci Hakan Öz")

    assert uyeler == [
        {"ad": "Ali Veli", "unvan": "Dr.", "email": None, "rol": "member"},
        {"ad": "Ayşe Yılmaz", "unvan": "Prof. Dr.", "email": None, "rol": "member"},
        {"ad": "Hakan Öz", "unvan": "Öğrenci", "email": None, "rol": "member"},
    ]


@pytest.mark.parametrize("girdi", ["", "   ", None])
def test_string_to_uyeler_bos_girdi_bos_liste(girdi):
    assert string_to_uyeler(girdi) == []


def test_string_to_uyeler_bosluklu_parcalari_atlar():
    assert string_to_uyeler("Dr. Ali, ,  , Ayşe") == [
        {"ad": "Ali", "unvan": "Dr.", "email": None, "rol": "member"},
        {"ad": "Ayşe", "unvan": "", "email": None, "rol": "member"},
    ]


def test_display_ad_yalniz_ad_doner():
    assert display_ad({"ad": "Ayşe Yılmaz", "unvan": "Prof. Dr."}) == "Ayşe Yılmaz"
    assert display_ad({"ad": "", "unvan": "Dr."}) == ""
    assert display_ad("dict-degil") == ""


def test_display_liste_title_icermez_ogrenci_dahil():
    """Kural 1: display çıktısında title/öğrenci metni ASLA görünmez."""
    uyeler = [
        {"ad": "Ayşe Yılmaz", "unvan": "Prof. Dr."},
        {"ad": "Hakan Öz", "unvan": "Öğrenci"},
        {"ad": "Ali Veli", "unvan": "Dr. Öğr. Üyesi"},
    ]

    cikti = display_liste(uyeler)

    assert cikti == "Ayşe Yılmaz, Hakan Öz, Ali Veli"
    assert "Prof. Dr." not in cikti
    assert "Öğrenci" not in cikti
    assert "Dr. Öğr. Üyesi" not in cikti


def test_display_liste_bos_ve_eksik():
    assert display_liste([]) == ""
    assert display_liste(None) == ""
    assert display_liste([{"unvan": "Dr."}, {"ad": "  "}]) == ""


def test_uyeler_to_string_display_listeyle_ayni():
    uyeler = [{"ad": "Ayşe", "unvan": "Dr."}, {"ad": "Ali", "unvan": "Öğrenci"}]
    assert uyeler_to_string(uyeler) == display_liste(uyeler) == "Ayşe, Ali"


@pytest.mark.parametrize("uye,beklenen", [
    ({"ad": "Ali", "unvan": "Dr."}, "Dr. Ali"),
    ({"ad": "Ayşe", "unvan": "Prof. Dr."}, "Prof. Dr. Ayşe"),
    ({"ad": "Veli", "unvan": ""}, "Veli"),
    ({"ad": "Veli", "unvan": None}, "Veli"),
    ({"ad": "Hakan Öz", "unvan": "Öğrenci"}, "Hakan Öz"),
    ({"ad": "Hakan Öz", "unvan": "öğrenci"}, "Hakan Öz"),
    ({"ad": "  Ece  ", "unvan": "Dr."}, "Dr. Ece"),
    ("dict-degil", ""),
])
def test_latex_ad_unvan_kurali(uye, beklenen):
    assert latex_ad(uye) == beklenen


# ═══════════════════════════════════════════════════════════════════════════
# 4) D3 — canli_unvan: profil doluysa canlı unvan, boşsa join snapshot
# ═══════════════════════════════════════════════════════════════════════════
def test_canli_unvan_dolu_profil_canli_unvan_doner():
    ayarlar = {"user_name": "Ali Veli", "user_title": "Doç. Dr."}
    assert canli_unvan(ayarlar, fallback="Prof. Dr. Ali Veli") == "Doç. Dr."


def test_canli_unvan_bos_profil_join_snapshot_kullanir():
    ayarlar = {"user_name": "", "user_title": "Dr."}
    assert canli_unvan(ayarlar, fallback="Prof. Dr. Ali Veli") == "Prof. Dr. Ali Veli"


def test_canli_unvan_default_olarak_fallback():
    assert canli_unvan({}, fallback="Katilim Anindaki Unvan") == "Katilim Anindaki Unvan"
    assert canli_unvan({"user_name": "   "}, fallback="Dr. X") == "Dr. X"
    assert canli_unvan(None, fallback="Dr. X") == "Dr. X"
    assert canli_unvan("dict-degil", fallback="Dr. X") == "Dr. X"


# ═══════════════════════════════════════════════════════════════════════════
# ad_normalize / ad_eslesir
# ═══════════════════════════════════════════════════════════════════════════
@pytest.mark.parametrize("girdi,beklenen", [
    ("Dr. Ali", "ali"),
    ("Prof. Dr. Ali", "ali"),
    ("Öğrenci Ayşe", "ayşe"),
    ("  Ali  ", "ali"),
    ("", ""),
    (None, ""),
])
def test_ad_normalize(girdi, beklenen):
    assert ad_normalize(girdi) == beklenen


@pytest.mark.parametrize("a,b,beklenen", [
    ("Dr. Ali", "Ali", True),
    ("Ali", "Dr. Ali", True),
    ("Ali", "ali", True),
    (" Ali ", "Ali", True),
    ("Ali", "Veli", False),
    ("", "Ali", False),
    ("Ali", "", False),
    (None, "Ali", False),
    ("İrem Kaya", "irem kaya", True),
    ("irem kaya", "İrem Kaya", True),
    ("İRİM", "irim", True),
])
def test_ad_eslesir(a, b, beklenen):
    assert ad_eslesir(a, b) is beklenen


def test_uyeyi_ekle_yeni_uye_ekler():
    uyeler = []

    sonuc = uyeyi_ekle(uyeler, ad="Ayşe Yılmaz", unvan="Prof. Dr.", email="a@b.com", rol="member")

    assert sonuc is uyeler
    assert uyeler == [
        {"ad": "Ayşe Yılmaz", "unvan": "Prof. Dr.", "email": "a@b.com", "rol": "member"},
    ]


def test_uyeyi_ekle_email_ile_idempotent():
    uyeler = []

    uyeyi_ekle(uyeler, ad="Ayse Yilmaz", unvan="", email="A@B.com", rol="member")
    uyeyi_ekle(uyeler, ad="Farkli Ad", unvan="", email="a@b.com", rol="member")

    assert len(uyeler) == 1
    assert uyeler[0]["email"] == "A@B.com"


def test_uyeyi_ekle_ad_eslesir_ile_idempotent():
    uyeler = [{"ad": "Dr. Ali Veli", "unvan": "", "email": None, "rol": "owner"}]

    uyeyi_ekle(uyeler, ad="Ali Veli", unvan="Doç. Dr.", email=None, rol="member")

    assert len(uyeler) == 1
    assert uyeler[0]["unvan"] == "Doç. Dr."
    assert uyeler[0]["rol"] == "owner"


def test_uyeyi_ekle_bos_unvan_dolu_unvani_ezmez():
    uyeler = [{"ad": "Ayşe", "unvan": "Prof. Dr.", "email": None, "rol": "member"}]

    uyeyi_ekle(uyeler, ad="Ayşe", unvan="", email=None, rol="member")

    assert uyeler[0]["unvan"] == "Prof. Dr."


def test_uyeyi_ekle_bos_ad_eklemez():
    uyeler = []

    uyeyi_ekle(uyeler, ad="   ", unvan="Dr.", email=None, rol="member")

    assert uyeler == []


def test_uyeyi_ekle_email_kaydini_doldurur():
    uyeler = [{"ad": "Veli", "unvan": "", "email": None, "rol": "member"}]

    uyeyi_ekle(uyeler, ad="Veli", unvan="", email="veli@ornek.com", rol="member")

    assert len(uyeler) == 1
    assert uyeler[0]["email"] == "veli@ornek.com"


# ═══════════════════════════════════════════════════════════════════════════
# core.window — get_user_name_plain / get_dynamic_arastirmacilar (title'sız)
# ═══════════════════════════════════════════════════════════════════════════
def test_get_user_name_plain_title_eklemez():
    win = _HafifWindow({"user_title": "Dr.", "user_name": "  Test User  "})
    assert win.get_user_name_plain() == "Test User"


def test_get_dynamic_arastirmacilar_title_siz_display():
    """Kural 1: kendi adı title'sız (get_user_name_plain) ile değişir."""
    win = _HafifWindow({"user_title": "Dr.", "user_name": "Test User"})

    sonuc = win.get_dynamic_arastirmacilar("Dr. Test User, Prof. Dr. Veli Kaya")

    assert sonuc == "Test User, Prof. Dr. Veli Kaya"
    assert "Dr. Test User" not in sonuc


def test_get_dynamic_arastirmacilar_eslesmeyen_kisi_degismez():
    win = _HafifWindow({"user_title": "Dr.", "user_name": "Test User"})

    assert win.get_dynamic_arastirmacilar("Prof. Dr. Veli Kaya") == "Prof. Dr. Veli Kaya"


def test_get_dynamic_arastirmacilar_bos_ve_hedefsiz():
    win = _HafifWindow()
    assert win.get_dynamic_arastirmacilar("") == ""
    assert win.get_dynamic_arastirmacilar(None) == ""
    # user_name boşsa string aynen döner
    bos = _HafifWindow({"user_title": "Dr.", "user_name": ""})
    assert bos.get_dynamic_arastirmacilar("Dr. Ali") == "Dr. Ali"


# ═══════════════════════════════════_log════════════════════════════════════
# 2) İşlem geçmişi regresyon kilidi — title'lı get_user_display_name()
# ═══════════════════════════════════════════════════════════════════════════
def test_audit_log_ekle_kim_alani_title_li():
    """Regresyon kilidi: islem_gecmisi[].kim title'lı olmalı (DEĞİŞMEDİ)."""
    win = _HafifWindow(
        ayarlar={"user_title": "Dr.", "user_name": "Test User"},
        projeler={"proj_123": {"id": "proj_123", "islem_gecmisi": []}},
    )

    win.audit_log_ekle("proj_123", "deneme detayı", action="GUNCELLEME", target="T")

    gecmis = win.projeler["proj_123"]["islem_gecmisi"]
    assert len(gecmis) == 1
    assert gecmis[0]["kim"] == "Dr. Test User"
    assert gecmis[0]["detay"] == "deneme detayı"
    win._proje_guncelle_sync.assert_called_once()


def test_audit_log_ekle_olmayan_projede_sessiz():
    win = _HafifWindow(projeler={})
    win.audit_log_ekle("yok", "detay")
    win._proje_guncelle_sync.assert_not_called()


# ═══════════════════════════════════════════════════════════════════════════
# join — _apply_joined_shared_project: uyeler yazımı (6: eski string fallback)
# ═══════════════════════════════════════════════════════════════════════════
@patch("core.window.sistem_bildirimi")
@patch("core.window.proje_yerel_kaydet")
def test_join_eski_proje_string_fallback_ve_kendini_ekler(mock_kaydet, mock_bildirimi):
    """Eski proje (uyeler yok) → arastirmacilar string'inden fallback + üyelik."""
    win = _HafifWindow(ayarlar={"user_title": "Dr. Öğr. Üyesi", "user_name": "Ayşe Demir"})
    json_data = {
        "id": "p_join",
        "ad": "Ortak Proje",
        "arastirmacilar": "Prof. Dr. Veli Kaya, Öğrenci Ali",
    }

    win._apply_joined_shared_project(json_data)

    uyeler = json_data["uyeler"]
    assert [u["ad"] for u in uyeler] == ["Veli Kaya", "Ali", "Ayşe Demir"]
    assert uyeler[0]["unvan"] == "Prof. Dr."
    assert uyeler[1]["unvan"] == "Öğrenci"
    assert uyeler[2] == {
        "ad": "Ayşe Demir", "unvan": "Dr. Öğr. Üyesi",
        "email": None, "rol": "member",
    }
    assert json_data["arastirmacilar"] == "Prof. Dr. Veli Kaya, Öğrenci Ali, Ayşe Demir"
    assert win.projeler["p_join"] is json_data
    mock_kaydet.assert_called_once_with(json_data)
    win._proje_guncelle_sync.assert_called_once_with(json_data, ui_guncelle=True)


@patch("core.window.sistem_bildirimi")
@patch("core.window.proje_yerel_kaydet")
def test_join_mevcut_uyelerde_tekrar_uye_eklenmez(mock_kaydet, mock_bildirimi):
    """Kendi adım (unvanlı/yahut title'sız) listede varsa tekrar eklenmez."""
    win = _HafifWindow(ayarlar={"user_title": "Dr.", "user_name": "Test User"})
    json_data = {
        "id": "p_join2",
        "ad": "Ortak",
        "arastirmacilar": "Test User",
        "uyeler": [
            {"ad": "Test User", "unvan": "Dr.", "email": None, "rol": "owner"},
            {"ad": "Ayşe", "unvan": "", "email": None, "rol": "member"},
        ],
    }

    win._apply_joined_shared_project(json_data)

    assert [u["ad"] for u in json_data["uyeler"]] == ["Test User", "Ayşe"]
    assert json_data["arastirmacilar"] == "Test User"


@patch("core.window.sistem_bildirimi")
@patch("core.window.proje_yerel_kaydet")
def test_join_unvanli_kendim_varsa_tekrar_eklenmez(mock_kaydet, mock_bildirimi):
    """Üye kaydı 'Dr. Ali Veli' biçimindeyken title'sız ad eşleşir (ad_eslesir)."""
    win = _HafifWindow(ayarlar={"user_title": "Doç. Dr.", "user_name": "Ali Veli"})
    json_data = {
        "id": "p_join3",
        "ad": "P3",
        "arastirmacilar": "Ali Veli",
        "uyeler": [
            {"ad": "Dr. Ali Veli", "unvan": "", "email": None, "rol": "owner"},
        ],
    }

    win._apply_joined_shared_project(json_data)

    assert len(json_data["uyeler"]) == 1


@patch("core.window.sistem_bildirimi")
@patch("core.window.proje_yerel_kaydet")
def test_join_utf8_unvan_korunur(mock_kaydet, mock_bildirimi):
    """UTF-8 unvan (Dr. Öğr. Üyesi) join sonrası JSON round-trip'te korunur."""
    win = _HafifWindow(ayarlar={"user_title": "Dr. Öğr. Üyesi", "user_name": "Ayşe Yılmaz"})
    json_data = {"id": "p_utf", "ad": "Öğrenci Projesi", "arastirmacilar": ""}

    win._apply_joined_shared_project(json_data)

    assert json_data["uyeler"][0]["unvan"] == "Dr. Öğr. Üyesi"
    geri = json.loads(json.dumps(json_data, ensure_ascii=False))
    assert geri == json_data
    assert geri["uyeler"][0]["ad"] == "Ayşe Yılmaz"


# ═══════════════════════════════════════════════════════════════════════════
# 5) Cross-platform — os.name mock altında UTF-8 JSON kayıt-okuma eşitliği
# ═══════════════════════════════════════════════════════════════════════════
@pytest.mark.parametrize("os_name", ["nt", "posix"])
def test_uyeler_utf8_json_roundtrip_os_name_mock(tmp_path, monkeypatch, os_name):
    monkeypatch.setattr(os, "name", os_name)

    uyeler = [
        {"ad": "Ayşe Yılmaz", "unvan": "Dr. Öğr. Üyesi", "email": None, "rol": "owner"},
        {"ad": "Hakan Öz", "unvan": "Öğrenci", "email": None, "rol": "member"},
    ]
    proje = {"id": "p_os", "ad": "Öğrenci & Deney", "uyeler": uyeler}

    yol = os.path.join(str(tmp_path), "proje.json")
    with open(yol, "w", encoding="utf-8") as f:
        json.dump(proje, f, ensure_ascii=False, indent=4)
    with open(yol, "r", encoding="utf-8") as f:
        geri = json.load(f)

    assert geri == proje
    assert geri["uyeler"][0]["unvan"] == "Dr. Öğr. Üyesi"
    assert display_liste(geri["uyeler"]) == "Ayşe Yılmaz, Hakan Öz"


@pytest.mark.parametrize("os_name", ["nt", "posix"])
def test_string_uyeler_roundtrip_os_name_mock(os_name, monkeypatch):
    monkeypatch.setattr(os, "name", os_name)

    orijinal = string_to_uyeler("Dr. Ayşe Yılmaz, Öğrenci Hakan Öz")
    metin = uyeler_to_string(orijinal)
    geri = string_to_uyeler(metin)

    assert [u["ad"] for u in geri] == ["Ayşe Yılmaz", "Hakan Öz"]
    assert display_liste(geri) == metin


# ═══════════════════════════════════════════════════════════════════════════
# core.panels_proje._arastirmaci_metni — Qt display title'sız
# ═══════════════════════════════════════════════════════════════════════════
def test_arastirmaci_metni_uyeler_varsa_display_liste():
    from core.panels_proje import ProjeDetayPanel

    panel = MagicMock()
    panel.p = {
        "uyeler": [
            {"ad": "Ayşe Yılmaz", "unvan": "Prof. Dr."},
            {"ad": "Hakan Öz", "unvan": "Öğrenci"},
        ],
    }

    assert ProjeDetayPanel._arastirmaci_metni(panel) == "Ayşe Yılmaz, Hakan Öz"
    panel.app.get_dynamic_arastirmacilar.assert_not_called()


def test_arastirmaci_metni_uyeler_yoksa_string_fallback():
    from core.panels_proje import ProjeDetayPanel

    panel = MagicMock()
    panel.p = {"arastirmacilar": "Dr. Ali Veli, Öğrenci Ayşe"}

    assert ProjeDetayPanel._arastirmaci_metni(panel) == "Ali Veli, Ayşe"
    panel.app.get_dynamic_arastirmacilar.assert_not_called()


def test_arastirmaci_metni_string_bossa_dynamic_fallback():
    from core.panels_proje import ProjeDetayPanel

    panel = MagicMock()
    panel.p = {"arastirmacilar": ""}
    panel.app.get_dynamic_arastirmacilar.return_value = "Ben"

    assert ProjeDetayPanel._arastirmaci_metni(panel) == "Ben"
    panel.app.get_dynamic_arastirmacilar.assert_called_once_with("")
