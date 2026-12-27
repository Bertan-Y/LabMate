# -*- coding: utf-8 -*-
"""Drive envanter paylaşımı testleri (share → ref → join → pull/push).

Kapsam:
  - share_folder idempotent izin (permissions list → create yok) + sendNotificationEmail
  - _do_join_project envanter_ref.json okuma → envanter_paylasim alanı
  - _env_paylasim_yap zincir kurulumu (lab/projeler/pid) + bildirimsiz paylaşım + ref
  - _env_remote_hedefleri çoklu kaynak (kendi kök + referans) → tek listeye merge
  - _env_remote_cek_ve_birlestir newest-wins (uzak daha yeni → kazanır)
  - push hedef listesi (_env_paylasim_hedefleri) + kismi basari sayimi
"""
import json
from unittest.mock import MagicMock, patch

from core import envanter_store as es
from core.drive import DriveManager
from share import ShareMixin


def _drive_manager():
    drive = DriveManager()
    drive.service = MagicMock()
    return drive


# ═══════════════════════════════════════════════════════════════════════════
# 1) share_folder — idempotent izin
# ═══════════════════════════════════════════════════════════════════════════
def test_share_folder_mevcut_izin_idempotent():
    drive = _drive_manager()
    drive.service.permissions().list.return_value.execute.return_value = {
        "permissions": [
            {"emailAddress": "Uye@Example.COM", "type": "user", "role": "reader"},
            {"type": "anyone", "role": "reader"},
        ]
    }

    ok = drive.share_folder("fid1", "uye@example.com", role="writer",
                            sendNotificationEmail=False)

    assert ok is True
    drive.service.permissions().create.assert_not_called()


def test_share_folder_yeni_izin_bildirim_suz():
    drive = _drive_manager()
    drive.service.permissions().list.return_value.execute.return_value = {
        "permissions": []
    }
    drive.service.permissions().create.return_value.execute.return_value = {"id": "izin1"}

    ok = drive.share_folder("fid1", "yeni@ornek.com", role="writer",
                            sendNotificationEmail=False)

    assert ok is True
    kwargs = drive.service.permissions().create.call_args.kwargs
    assert kwargs["sendNotificationEmail"] is False
    assert kwargs["body"] == {
        "type": "user", "role": "writer", "emailAddress": "yeni@ornek.com",
    }


def test_share_folder_varsayilan_bildirim_acik():
    drive = _drive_manager()
    drive.service.permissions().list.return_value.execute.return_value = {
        "permissions": []
    }
    drive.service.permissions().create.return_value.execute.return_value = {"id": "izin2"}

    ok = drive.share_folder("fid1", "a@b.com")

    assert ok is True
    kwargs = drive.service.permissions().create.call_args.kwargs
    assert kwargs["sendNotificationEmail"] is True


# ═══════════════════════════════════════════════════════════════════════════
# 2) _do_join_project — envanter_ref.json → envanter_paylasim
# ═══════════════════════════════════════════════════════════════════════════
def test_do_join_project_envanter_paylasim_yazar():
    drive = MagicMock()
    drive.get_shared_project_json.return_value = (
        "LM_Project_p1.json", {"id": "p1", "ad": "P1"},
    )
    drive._execute_with_timeout.side_effect = [
        {"files": [{"id": "ref1"}]},
        {"files": []},
    ]
    drive.download_json_by_file_id.return_value = {
        "lab_klasor_id": "LAB1",
        "proje_klasor_id": "PRJ1",
        "envanter_kok_id": "KOK1",
    }

    result = ShareMixin._do_join_project(
        "P1::fid1::otp1", drive, None, lambda m: None, {},
    )

    assert result is not None
    assert result["envanter_paylasim"] == {
        "lab_klasor_id": "LAB1",
        "proje_klasor_id": "PRJ1",
        "envanter_kok_id": "KOK1",
    }
    assert result["shared_drive_folder_id"] == "fid1"
    drive.download_json_by_file_id.assert_called_once_with("ref1")


def test_do_join_project_envanter_ref_yok_devam():
    drive = MagicMock()
    drive.get_shared_project_json.return_value = (
        "LM_Project_p1.json", {"id": "p1", "ad": "P1"},
    )
    drive._execute_with_timeout.side_effect = [
        {"files": []},
        {"files": []},
    ]

    result = ShareMixin._do_join_project(
        "P1::fid1::otp1", drive, None, lambda m: None, {},
    )

    assert result is not None
    assert "envanter_paylasim" not in result
    drive.download_json_by_file_id.assert_not_called()


def test_do_join_project_envanter_ref_hatasinda_katilim_surdurur():
    drive = MagicMock()
    drive.get_shared_project_json.return_value = (
        "LM_Project_p1.json", {"id": "p1", "ad": "P1"},
    )
    drive._execute_with_timeout.side_effect = [
        RuntimeError("liste hatasi"),
        {"files": []},
    ]

    result = ShareMixin._do_join_project(
        "P1::fid1::otp1", drive, None, lambda m: None, {},
    )

    assert result is not None
    assert "envanter_paylasim" not in result


def test_do_join_project_uyeler_utf8_roundtrip():
    """Join sonrası `uyeler` alanı aynen korunur; UTF-8 unvan JSON round-trip'te eşit."""
    uyeler = [
        {"ad": "Ayşe Yılmaz", "unvan": "Dr. Öğr. Üyesi", "email": None, "rol": "owner"},
        {"ad": "Ali Veli", "unvan": "Öğrenci", "email": "ali@ornek.com", "rol": "member"},
    ]
    drive = MagicMock()
    drive.get_shared_project_json.return_value = (
        "LM_Project_p1.json",
        {
            "id": "p1",
            "ad": "Öğrenci Projesi",
            "uyeler": uyeler,
            "arastirmacilar": "Ayşe Yılmaz, Ali Veli",
        },
    )
    drive._execute_with_timeout.side_effect = [{"files": []}, {"files": []}]

    result = ShareMixin._do_join_project(
        "P1::fid1::otp1", drive, None, lambda m: None, {},
    )

    assert result is not None
    assert result["uyeler"] == uyeler
    assert result["arastirmacilar"] == "Ayşe Yılmaz, Ali Veli"

    # UTF-8 JSON round-trip (ensure_ascii=False → dosyaya/mevcut haliyle yaz-oku)
    geri = json.loads(json.dumps(result, ensure_ascii=False))
    assert geri == result
    assert geri["uyeler"][0]["unvan"] == "Dr. Öğr. Üyesi"
    assert geri["uyeler"][1]["unvan"] == "Öğrenci"
    assert geri["ad"] == "Öğrenci Projesi"


# ═══════════════════════════════════════════════════════════════════════════
# 3) _env_paylasim_yap — zincir + bildirimsiz izin + ref
# ═══════════════════════════════════════════════════════════════════════════
def test_env_paylasim_yap_zincir_kurulus_ve_bildirimsiz_paylasim():
    drive = MagicMock()
    drive.folder_id = "KOK_BEN"
    drive.share_folder.return_value = True
    mevcut = {
        ("KOK_BEN", "envanter"): "ENV",
        ("ENV", "lab"): "LAB",
        ("ENV", "projeler"): "PRJ",
    }

    def bul(_d, parent, ad):
        return mevcut.get((parent, ad))

    def vya(d, parent, ad):
        sonuc = bul(d, parent, ad)
        return sonuc or f"YENI_{ad}"

    with patch.object(ShareMixin, "_env_klasor_bul", side_effect=bul), \
         patch.object(ShareMixin, "_env_klasor_vya_olustur", side_effect=vya), \
         patch.object(ShareMixin, "_env_yerel_icerik",
                      return_value='{"kayitlar": []}'), \
         patch.object(ShareMixin, "_env_json_yukle") as yukle:
        ShareMixin._env_paylasim_yap(
            {"id": "p1"}, "uye@ornek.com", "FID", drive, lambda m: None,
        )

    drive.share_folder.assert_any_call(
        "LAB", "uye@ornek.com", role="writer", sendNotificationEmail=False,
    )
    drive.share_folder.assert_any_call(
        "YENI_p1", "uye@ornek.com", role="writer", sendNotificationEmail=False,
    )
    assert drive.share_folder.call_count == 2

    yukle.assert_any_call(drive, "LAB", "envanter.json", '{"kayitlar": []}')
    yukle.assert_any_call(drive, "YENI_p1", "envanter.json", '{"kayitlar": []}')

    ref_cagri = [
        c for c in yukle.call_args_list
        if len(c.args) >= 3 and c.args[2] == "envanter_ref.json"
    ]
    assert len(ref_cagri) == 1
    assert ref_cagri[0].args[1] == "FID"
    assert json.loads(ref_cagri[0].args[3]) == {
        "lab_klasor_id": "LAB",
        "proje_klasor_id": "YENI_p1",
        "envanter_kok_id": "ENV",
    }


def test_env_paylasim_yap_lab_yok_olusturulur_ve_ref_dolar():
    drive = MagicMock()
    drive.folder_id = "KOK_BEN"
    drive.share_folder.return_value = True
    mevcut = {
        ("KOK_BEN", "envanter"): "ENV",
        ("ENV", "projeler"): "PRJ",
    }
    vya_cagrilan = []

    def bul(_d, parent, ad):
        return mevcut.get((parent, ad))

    def vya(d, parent, ad):
        vya_cagrilan.append((parent, ad))
        sonuc = bul(d, parent, ad)
        return sonuc or f"YENI_{ad}"

    with patch.object(ShareMixin, "_env_klasor_bul", side_effect=bul), \
         patch.object(ShareMixin, "_env_klasor_vya_olustur", side_effect=vya), \
         patch.object(ShareMixin, "_env_yerel_icerik",
                      return_value='{"kayitlar": []}'), \
         patch.object(ShareMixin, "_env_json_yukle") as yukle:
        ShareMixin._env_paylasim_yap(
            {"id": "p1"}, "uye@ornek.com", "FID", drive, lambda m: None,
        )

    assert ("ENV", "lab") in vya_cagrilan
    paylasilan = [c.args[0] for c in drive.share_folder.call_args_list]
    assert paylasilan == ["YENI_lab", "YENI_p1"]
    ref_cagri = [
        c for c in yukle.call_args_list
        if len(c.args) >= 3 and c.args[2] == "envanter_ref.json"
    ]
    assert len(ref_cagri) == 1
    assert json.loads(ref_cagri[0].args[3])["lab_klasor_id"] == "YENI_lab"


def test_env_paylasim_yap_kok_yok_uyari_logu():
    drive = MagicMock()
    drive.folder_id = None
    loglar = []

    with patch.object(ShareMixin, "_env_klasor_bul", return_value=None), \
         patch.object(ShareMixin, "_env_klasor_vya_olustur", return_value=None), \
         patch.object(ShareMixin, "_env_json_yukle") as yukle:
        ShareMixin._env_paylasim_yap(
            {"id": "p1"}, "uye@ornek.com", "FID", drive, loglar.append,
        )

    ref_cagri = [
        c for c in yukle.call_args_list
        if len(c.args) >= 3 and c.args[2] == "envanter_ref.json"
    ]
    assert len(ref_cagri) == 1
    assert json.loads(ref_cagri[0].args[3])["lab_klasor_id"] is None
    assert any("lab_klasor_id" in m and "UYARI" in m for m in loglar)


# ═══════════════════════════════════════════════════════════════════════════
# 4) pull — çoklu kaynak + newest-wins
# ═══════════════════════════════════════════════════════════════════════════
def _backend_coklu_kaynak(mock_main_window, kendi_lab, uzak_lab,
                          kendi_proj, uzak_proj):
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    mock_main_window.projeler["proj_123"]["envanter_paylasim"] = {
        "lab_klasor_id": "LAB_UZAK",
        "proje_klasor_id": "PRJ_UZAK",
        "envanter_kok_id": "KOK_UZAK",
    }
    drive = MagicMock()
    drive.folder_id = "KOK_BEN"

    klasorler = {
        ("KOK_BEN", "envanter"): "ENV_BEN",
        ("ENV_BEN", "lab"): "LAB_BEN",
        ("ENV_BEN", "projeler"): "PRJ_BEN",
        ("PRJ_BEN", "proj_123"): "PDIR_BEN",
    }
    icerikler = {
        "LAB_BEN": kendi_lab,
        "LAB_UZAK": uzak_lab,
        "PDIR_BEN": kendi_proj,
        "PRJ_UZAK": uzak_proj,
    }
    backend._env_drive_klasor_bul = lambda d, parent, ad: klasorler.get((parent, ad))
    backend._env_drive_alt_klasorler = lambda d, parent: ["proj_123"]
    backend._env_drive_json_indir = lambda d, parent, ad: icerikler.get(parent)
    return backend, drive


def test_env_remote_hedefleri_coklu_kaynak(mock_main_window):
    kendi_lab = [{"eid": "a" * 32, "ad": "YerelLab", "guncelleme": "2026-01-01T00:00:00"}]
    uzak_lab = [{"eid": "b" * 32, "ad": "UzakLab", "guncelleme": "2026-06-01T00:00:00"}]
    kendi_proj = [{"eid": "c" * 32, "ad": "YerelP", "guncelleme": "2026-01-01T00:00:00"}]
    uzak_proj = [{"eid": "d" * 32, "ad": "UzakP", "guncelleme": "2026-06-01T00:00:00"}]
    backend, drive = _backend_coklu_kaynak(
        mock_main_window, kendi_lab, uzak_lab, kendi_proj, uzak_proj,
    )

    hedefler, basarisiz = backend._env_remote_hedefleri(drive)

    assert hedefler[es.KAPSAM_LAB] == kendi_lab + uzak_lab
    assert hedefler["proj_123"] == kendi_proj + uzak_proj
    assert basarisiz == set(), "hiç hedef başarısız olmamalı (tümü okundu)"


def test_env_remote_cek_ve_birlestir_yeni_kazanir(mock_main_window, isolate_envanter):
    eid = "e" * 32
    kendi_lab = [{
        "eid": eid, "ad": "YerelKaynak", "miktar": 1.0, "birim": "adet",
        "kapsam": "lab", "guncelleme": "2026-01-01T00:00:00",
    }]
    uzak_lab = [{
        "eid": eid, "ad": "UzakKaynak", "miktar": 9.0, "birim": "adet",
        "kapsam": "lab", "guncelleme": "2099-01-01T00:00:00",
    }]
    backend, drive = _backend_coklu_kaynak(
        mock_main_window, kendi_lab, uzak_lab, [], [],
    )

    degisti, basarisiz = backend._env_remote_cek_ve_birlestir(drive)

    assert degisti is True
    assert basarisiz == set()
    kayit = es.tumunu_oku()[eid]
    assert kayit["ad"] == "UzakKaynak"
    assert kayit["miktar"] == 9.0


# ═══════════════════════════════════════════════════════════════════════════
# 5) push — hedef listesi + kismi basari sayimi
# ═══════════════════════════════════════════════════════════════════════════
def test_env_paylasim_hedefleri_push_listesi(mock_main_window):
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    mock_main_window.projeler["proj_123"]["envanter_paylasim"] = {
        "lab_klasor_id": "LAB1",
        "proje_klasor_id": "PRJ1",
        "envanter_kok_id": "KOK1",
    }
    mock_main_window.projeler["proj_456"] = {
        "id": "proj_456",
        "envanter_paylasim": {
            "lab_klasor_id": "LAB1",
            "proje_klasor_id": "PRJ2",
            "envanter_kok_id": "KOK1",
        },
    }

    hedefler = backend._env_paylasim_hedefleri()

    assert ("LAB1", es.KAPSAM_LAB) in hedefler
    assert ("PRJ1", "proj_123") in hedefler
    assert ("PRJ2", "proj_456") in hedefler
    assert len(hedefler) == 3


def test_env_paylasim_refleri_referanssiz_proje_atlanir(mock_main_window):
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    assert backend._env_paylasim_refleri() == []

    mock_main_window.projeler["eski_uye"] = {"id": "eski_uye"}
    assert backend._env_paylasim_refleri() == []


def test_env_remote_yukle_kismi_basari_sayimi(mock_main_window):
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    backend._env_yerel_hedefler = lambda: ["lab", "proj_123"]
    backend._env_yerel_icerik = lambda h: '{"kayitlar": []}'
    backend._env_paylasim_hedefleri = lambda: []
    backend._env_drive_klasor_veya_olustur = MagicMock(
        side_effect=["ENV", "LABDIR", "PRJDIR", "PDIR"],
    )
    yazilan = []

    def yukle(_drive, parent, _ad, _icerik):
        if parent == "PDIR":
            raise RuntimeError("izin yok")
        yazilan.append(parent)

    backend._env_drive_json_yukle = yukle

    basarili, toplam = backend._env_remote_yukle(MagicMock(folder_id="KOK"))

    assert (basarili, toplam) == (1, 2)
    assert yazilan == ["LABDIR"]


def test_env_remote_yukle_paylasim_hedefleri_de_yukler(mock_main_window):
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    backend._env_yerel_hedefler = lambda: []
    backend._env_yerel_icerik = lambda h: '{"kayitlar": []}'
    backend._env_paylasim_hedefleri = lambda: [("REF_LAB", "lab"), ("REF_PRJ", "p1")]
    backend._env_drive_klasor_veya_olustur = MagicMock(return_value="ENV")
    yazilan = []
    backend._env_drive_json_yukle = (
        lambda _d, parent, _ad, _icerik: yazilan.append(parent)
    )

    basarili, toplam = backend._env_remote_yukle(MagicMock(folder_id="KOK"))

    assert (basarili, toplam) == (2, 2)
    assert yazilan == ["REF_LAB", "REF_PRJ"]


def test_env_paylasim_reflerini_tazele_kirik_ref_onarir(mock_main_window):
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    mock_main_window.projeler["proj_123"]["envanter_paylasim"] = {
        "lab_klasor_id": None,
        "proje_klasor_id": "PRJ1",
        "envanter_kok_id": "KOK1",
    }
    mock_main_window.projeler["proj_456"] = {
        "id": "proj_456",
        "envanter_paylasim": {
            "lab_klasor_id": "LAB_SAGLAM",
            "proje_klasor_id": "PRJ2",
            "envanter_kok_id": "KOK1",
        },
    }
    backend._env_drive_klasor_veya_olustur = MagicMock(return_value="LAB_YENI")

    n = backend._env_paylasim_reflerini_tazele(MagicMock(), "ENV1")

    assert n == 1
    bozuk = mock_main_window.projeler["proj_123"]["envanter_paylasim"]
    assert bozuk["lab_klasor_id"] == "LAB_YENI"
    assert bozuk["envanter_kok_id"] == "KOK1"
    saglam = mock_main_window.projeler["proj_456"]["envanter_paylasim"]
    assert saglam["lab_klasor_id"] == "LAB_SAGLAM"
    cagri = backend._env_drive_klasor_veya_olustur.call_args
    assert cagri.args[1:] == ("ENV1", "lab")


def test_env_paylasim_reflerini_tazele_saglam_ref_ve_kok_yok_dokunmez(mock_main_window):
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    mock_main_window.projeler["proj_123"]["envanter_paylasim"] = {
        "lab_klasor_id": "LAB1",
        "proje_klasor_id": "PRJ1",
        "envanter_kok_id": "KOK1",
    }
    backend._env_drive_klasor_veya_olustur = MagicMock(return_value="LAB_YENI")

    assert backend._env_paylasim_reflerini_tazele(MagicMock(), "ENV1") == 0
    backend._env_drive_klasor_veya_olustur.assert_not_called()
    assert backend._env_paylasim_reflerini_tazele(MagicMock(), None) == 0
    backend._env_drive_klasor_veya_olustur.assert_not_called()


def test_env_remote_yukle_sonrasi_kirik_ref_onarilir(mock_main_window):
    from core.backend_web import WebBackend

    backend = WebBackend(mock_main_window)
    backend._env_yerel_hedefler = lambda: ["lab"]
    backend._env_yerel_icerik = lambda h: '{"kayitlar": []}'
    backend._env_paylasim_hedefleri = lambda: []
    backend._env_drive_klasor_veya_olustur = MagicMock(return_value="ENV")
    backend._env_drive_json_yukle = MagicMock()
    mock_main_window.projeler["proj_123"]["envanter_paylasim"] = {
        "lab_klasor_id": "",
        "proje_klasor_id": "PRJ1",
        "envanter_kok_id": None,
    }

    basarili, _ = backend._env_remote_yukle(MagicMock(folder_id="KOK"))

    assert basarili == 1
    ref = mock_main_window.projeler["proj_123"]["envanter_paylasim"]
    assert ref["lab_klasor_id"] == "ENV"
    assert ref["envanter_kok_id"] == "ENV"
    son_cagri = backend._env_drive_klasor_veya_olustur.call_args
    assert son_cagri.args[1:] == ("ENV", "lab")
