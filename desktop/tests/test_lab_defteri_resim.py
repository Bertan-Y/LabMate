# -*- coding: utf-8 -*-
"""Lab defteri resim backend testleri (core/backend_web.py).

Kapsanan davranışlar:
  - _ld_zarf_ac: upload_image_html JSON zarfını açar; düz path / bozuk JSON → None
  - _ld_ekleri_yerellestir: ekler[] path normalizasyonu, yabancı yol → uploads
    cache hedefi, zarftan gelen drive_id korunur
  - upload_image_html: JSON string döner (path/drive_id/name/ext); Drive yoksa
    drive_id=null; iptal/pid yok → ""
  - _resim_drive_yukle: hedef klasör önceliği + hatalarda None + log (çökmez)
  - ld_resim_url: yerel dosya → file:// (FullyEncoded); yerel yoksa indirme
    ARKA PLAN'a devredilir (slot "" placeholder ile hemen döner — UI thread
    bloklanmaz), sonra önbellekten file://; olamazsa "" + JS tazeleme sinyali
  - _ld_yol_drive_id_*: yol→drive_id önbelleği normalize anahtarla çalışır
    (göreli ./, ayirici farkları); kayıt/karşılaştırma tarafı da normalize
  - drive_id geriye dönük bağlama: kullanıcı kaydetmeden Drive yüklemesi
    bitse de drive_id kaybolmaz; save_lab_defteri_html sırasında önbellekten
    bağlanır; ek kaydı bulunamayınca "hata" logu yerine bilgilendirme + önbellek
  - Adım C uçtan uca: Drive indirme zarfı → taslak ek → save → kayıtta drive_id
    (modern JS akışı + Faz-1 ham zarf akışı); kenar durumları: file://, göreli
    ve symlink yolla önbellek eşleşmesi, drive_idsiz zarf kaydı, bozuk Drive
    listeleme yanıtı, kapsam dışı pid ve izin dışı indirme hedefi
"""
import json
import os
from unittest.mock import MagicMock, patch

import pytest
from PyQt5.QtWidgets import QFileDialog

from core import backend_web
from core.backend_web import _ld_ekleri_yerellestir, _ld_zarf_ac

YABANCI = r"C:\Users\Eren\AppData\Roaming\LabMate\uploads\resim.png"


def _backend(app_module, mock_main_window):
    return app_module.WebBackend(mock_main_window)


def _uploads(tmp_path, monkeypatch):
    kok = str(tmp_path / "uploads")
    os.makedirs(kok, exist_ok=True)
    monkeypatch.setattr(backend_web, "UPLOADS_DIR", kok, raising=False)
    return kok


def _sahte_drive(icerik=b"PNG-BYTES", folder_id=None):
    drive = MagicMock()
    drive.service = object()
    drive.folder_id = folder_id
    drive.download_file_head.return_value = icerik
    drive.get_file_metadata.return_value = None
    return drive


@pytest.fixture
def ld_onbellek():
    """_LD_YOL_DRIVE_ID globalini test boyunca yalitir."""
    eski = dict(backend_web._LD_YOL_DRIVE_ID)
    backend_web._LD_YOL_DRIVE_ID.clear()
    yield backend_web._LD_YOL_DRIVE_ID
    backend_web._LD_YOL_DRIVE_ID.clear()
    backend_web._LD_YOL_DRIVE_ID.update(eski)


# ═══════════════════════════════════════════════════════════════════════════
# _ld_zarf_ac
# ═══════════════════════════════════════════════════════════════════════════
def test_ld_zarf_ac_gecerli_json():
    ham = json.dumps({"path": "/tmp/a.png", "drive_id": "D1", "name": "a.png"})
    zarf = _ld_zarf_ac(ham)
    assert isinstance(zarf, dict)
    assert zarf["path"] == "/tmp/a.png"
    assert zarf["drive_id"] == "D1"
    assert zarf["name"] == "a.png"


def test_ld_zarf_ac_duz_path_none():
    assert _ld_zarf_ac("/tmp/duz yol.png") is None
    assert _ld_zarf_ac("C:\\Users\\Eren\\a.png") is None


def test_ld_zarf_ac_bozuk_json_none():
    assert _ld_zarf_ac("{bozuk json") is None
    assert _ld_zarf_ac("{}") is None
    assert _ld_zarf_ac('{"drive_id": "D1"}') is None


def test_ld_zarf_ac_bos_ve_liste_none():
    assert _ld_zarf_ac("") is None
    assert _ld_zarf_ac(None) is None
    assert _ld_zarf_ac(123) is None
    assert _ld_zarf_ac('["/tmp/a.png"]') is None
    assert _ld_zarf_ac('{"path": "/tmp/a.png"}') == {"path": "/tmp/a.png"}


# ═══════════════════════════════════════════════════════════════════════════
# _ld_ekleri_yerellestir
# ═══════════════════════════════════════════════════════════════════════════
def test_ld_ekleri_yerellestir_yabanci_yol_ve_drive_id(tmp_path, monkeypatch):
    uploads = _uploads(tmp_path, monkeypatch)
    zarf = json.dumps({"path": YABANCI, "drive_id": "D9", "name": "resim.png"})
    data = {"ekler": [{"type": "resim", "path": zarf, "label": 'Resim: "eski"'}]}

    sonuc = _ld_ekleri_yerellestir(data)

    ek = sonuc["ekler"][0]
    assert ek["path"].startswith(uploads)
    assert "Eren" not in ek["path"]
    if os.name != "nt":
        assert "\\" not in ek["path"]
    assert ek["drive_id"] == "D9"
    assert ek["label"] == "Resim: resim.png"


def test_ld_ekleri_yerellestir_yerel_yol_degismez(tmp_path, monkeypatch):
    _uploads(tmp_path, monkeypatch)
    dosya = tmp_path / "yerel.png"
    dosya.write_bytes(b"\x89PNG")
    data = {"ekler": [{"type": "resim", "path": str(dosya)}]}

    sonuc = _ld_ekleri_yerellestir(data)

    assert sonuc["ekler"][0]["path"] == str(dosya)
    assert "drive_id" not in sonuc["ekler"][0]


def test_ld_ekleri_yerellestir_ekler_liste_degil(tmp_path, monkeypatch):
    _uploads(tmp_path, monkeypatch)
    veri = {"ekler": "liste degil"}
    assert _ld_ekleri_yerellestir(veri) is veri

    veri = {"ekler": [None, "metin", 7]}
    sonuc = _ld_ekleri_yerellestir(veri)
    assert sonuc["ekler"] == [None, "metin", 7]


def test_ld_ekleri_yerellestir_zarfsiz_yabanci_yol(tmp_path, monkeypatch):
    uploads = _uploads(tmp_path, monkeypatch)
    data = {"ekler": [{"type": "dosya", "path": YABANCI, "name": "eski.pdf"}]}

    sonuc = _ld_ekleri_yerellestir(data)

    assert sonuc["ekler"][0]["path"].startswith(uploads)
    assert sonuc["ekler"][0]["path"].endswith("resim.png")


# ═══════════════════════════════════════════════════════════════════════════
# ld_resim_url
# ═══════════════════════════════════════════════════════════════════════════
def test_ld_resim_url_yerel_dosya(app_module, mock_main_window, tmp_path):
    backend = _backend(app_module, mock_main_window)
    dosya = tmp_path / "ornek.png"
    dosya.write_bytes(b"\x89PNG")

    url = backend.ld_resim_url(str(dosya), "")

    assert url.startswith("file://")
    assert url.endswith("ornek.png")
    assert " " not in url


def test_ld_resim_url_bosluk_ve_diez_kodlanir(app_module, mock_main_window, tmp_path):
    backend = _backend(app_module, mock_main_window)
    dosya = tmp_path / "bir #2 resim.png"
    dosya.write_bytes(b"\x89PNG")

    url = backend.ld_resim_url(str(dosya), "")

    assert url.startswith("file://")
    assert "%20" in url
    assert "%23" in url
    assert " " not in url
    assert "#" not in url


def test_ld_resim_url_yerel_yok_ve_drive_id_yok(app_module, mock_main_window, tmp_path):
    backend = _backend(app_module, mock_main_window)

    url = backend.ld_resim_url(str(tmp_path / "olmayan.png"), "")

    assert url == ""


def test_ld_resim_url_yabanci_yol_drive_yok(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = None

    url = backend.ld_resim_url(YABANCI, "D1")

    assert url == ""
    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert any("Drive'dan da alinamadi" in c for c in loglar)


def test_ld_resim_url_zarf_girdisi_cozulur(app_module, mock_main_window, tmp_path):
    backend = _backend(app_module, mock_main_window)
    dosya = tmp_path / "zarfli.png"
    dosya.write_bytes(b"\x89PNG")
    zarf = json.dumps({"path": str(dosya), "drive_id": "D5", "name": "zarfli.png"})

    url = backend.ld_resim_url(zarf, "")

    assert url.startswith("file://")
    assert url.endswith("zarfli.png")


def test_ld_resim_url_drive_indirmesi_ve_cache(app_module, mock_main_window, tmp_path, monkeypatch):
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive(b"PNG-BYTES")

    # İlk çağrı: yerel kopya yok → slot İNDRMeyi beklemez, "" döner ve
    # arka plan işi tetikler (UI thread bloklanmaz — P0-1).
    url = backend.ld_resim_url(YABANCI, "D7")
    assert url == ""
    assert backend._ld_resim_indirmeleri_bekle(10) is True

    # Arka plan bittikten sonraki çağrı önbellekten anında file:// verir.
    url2 = backend.ld_resim_url(YABANCI, "D7")
    assert url2.startswith("file://")
    from PyQt5.QtCore import QUrl
    hedef = QUrl(url2).toLocalFile()
    assert os.path.normpath(hedef).startswith(os.path.normpath(uploads))
    assert os.path.isfile(hedef)
    with open(hedef, "rb") as f:
        assert f.read() == b"PNG-BYTES"


def test_ld_resim_url_ui_threadunu_bloklamaz(app_module, mock_main_window, tmp_path, monkeypatch):
    """İndirme sürerken slot hemen döner — indirme UI thread'inde KOŞMAZ."""
    import threading
    import time

    _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)

    izin = threading.Event()

    class _YavasDrive:
        service = object()
        folder_id = None

        def download_file_head(self, drive_id, **_):
            assert izin.wait(10), "test sinyali gelmedi"
            return b"PNG-BYTES"

        def get_file_metadata(self, *_, **__):
            return None

    mock_main_window.drive = _YavasDrive()

    bas = time.monotonic()
    url = backend.ld_resim_url(YABANCI, "D7")
    gecen = time.monotonic() - bas

    # Slot beklemeden döndü: indirme hâlâ worker'da sürüyor
    assert url == ""
    assert gecen < 0.5, f"slot indirmeyi senkron bekledi: {gecen:.2f}s"
    assert backend._ld_resim_indirmeleri_bekle(0.2) is False

    izin.set()
    assert backend._ld_resim_indirmeleri_bekle(10) is True
    # İkinci çağrı artık senkron ve anlıştır
    assert backend.ld_resim_url(YABANCI, "D7").startswith("file://")


def test_ld_resim_url_arka_plan_indirmesi_tekrari_atlanir(app_module, mock_main_window, tmp_path, monkeypatch):
    """Aynı drive_id için ikinci tetik ikinci thread başlatmaz."""
    import threading

    _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    izin = threading.Event()
    cagri = []

    class _SayacDrive:
        service = object()
        folder_id = None

        def download_file_head(self, drive_id, **_):
            cagri.append(drive_id)
            assert izin.wait(10)
            return b"PNG-BYTES"

        def get_file_metadata(self, *_, **__):
            return None

    mock_main_window.drive = _SayacDrive()

    assert backend.ld_resim_url(YABANCI, "D7") == ""
    assert backend.ld_resim_url(YABANCI, "D7") == ""
    assert backend.ld_resim_url(YABANCI, "D7") == ""
    assert backend._ld_resim_indirmeleri_bekle(0.2) is False

    izin.set()
    assert backend._ld_resim_indirmeleri_bekle(10) is True
    assert cagri == ["D7"], f"indirme {len(cagri)} kez başladı"


def test_ld_resim_hazir_js_tazeler(app_module, mock_main_window):
    """İndirme bitince UI thread slot'u JS'e tazeleme komutu gönderir."""
    backend = _backend(app_module, mock_main_window)
    mock_main_window.web_view = MagicMock()

    backend._ld_resim_hazir_uygula("/tmp/uploads/resim.png")

    js = mock_main_window.web_view.page().runJavaScript.call_args.args[0]
    assert "ldLightboxCiz" in js
    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert any("tamamlandi" in c for c in loglar)


def test_ld_resim_url_drive_indirmesi_hata_bos_url(app_module, mock_main_window, tmp_path, monkeypatch):
    _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    drive = _sahte_drive()
    drive.download_file_head.side_effect = RuntimeError("ag hatasi")
    mock_main_window.drive = drive

    url = backend.ld_resim_url(YABANCI, "D7")

    assert url == ""
    assert backend._ld_resim_indirmeleri_bekle(10) is True  # iş bitti (deterministik)
    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert any("Drive indirme hatasi" in c or "Arka plan indirme hatasi" in c for c in loglar)
    # Hata durumunda JS'e tazeleme SİNYALİ gitmez
    mock_main_window.web_view.page().runJavaScript.assert_not_called()


# ═══════════════════════════════════════════════════════════════════════════
# upload_image_html
# ═══════════════════════════════════════════════════════════════════════════
def test_upload_image_html_json_sahnesi(app_module, mock_main_window, tmp_path, monkeypatch):
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    kaynak = tmp_path / "secilen.png"
    kaynak.write_bytes(b"\x89PNG")
    mock_main_window.drive = None

    with patch.object(
        QFileDialog, "getOpenFileName", return_value=(str(kaynak), "Resimler (*.png)")
    ) as mock_dialog:
        yanit = backend.upload_image_html()

    veri = json.loads(yanit)
    assert set(veri) == {"path", "drive_id", "name", "ext"}
    assert veri["path"].startswith(uploads)
    assert veri["path"].endswith(".png")
    assert os.path.isfile(veri["path"])
    assert veri["drive_id"] is None
    assert veri["name"] == "secilen.png"
    assert veri["ext"] == ".png"
    assert mock_dialog.called
    acilan_filtre = mock_dialog.call_args[0][3]
    for uzanti in ("png", "jpg", "jpeg", "gif", "bmp", "webp", "tif", "tiff"):
        assert ("*." + uzanti) in acilan_filtre


def test_upload_image_html_iptal(app_module, mock_main_window, tmp_path, monkeypatch):
    _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)

    with patch.object(QFileDialog, "getOpenFileName", return_value=("", "")) as mock_dialog:
        yanit = backend.upload_image_html()

    assert yanit == ""
    assert mock_dialog.called
    assert os.listdir(str(tmp_path / "uploads")) == []


def test_upload_image_html_pid_yok_dialog_acilmaz(app_module, mock_main_window, tmp_path, monkeypatch):
    _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    mock_main_window._active_pid = None

    with patch.object(QFileDialog, "getOpenFileName") as mock_dialog:
        yanit = backend.upload_image_html()

    assert yanit == ""
    mock_dialog.assert_not_called()


def test_upload_image_html_drive_varsa_id_doner(app_module, mock_main_window, tmp_path, monkeypatch):
    _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    kaynak = tmp_path / "bulut.webp"
    kaynak.write_bytes(b"RIFF")
    drive = MagicMock()
    drive.service = object()
    drive.folder_id = "KLASOR"
    drive.upload_data_file.return_value = "DRIVE_X"
    mock_main_window.drive = drive

    with patch.object(QFileDialog, "getOpenFileName", return_value=(str(kaynak), "")):
        yanit = backend.upload_image_html()

    veri = json.loads(yanit)
    assert veri["drive_id"] == "DRIVE_X"
    assert veri["ext"] == ".webp"
    drive.upload_data_file.assert_called_once()
    assert drive.upload_data_file.call_args[0] == (veri["path"], "KLASOR")


# ═══════════════════════════════════════════════════════════════════════════
# _resim_drive_yukle
# ═══════════════════════════════════════════════════════════════════════════
def test_resim_drive_yukle_drive_yok(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = None
    assert backend._resim_drive_yukle("/tmp/a.png", {}) is None

    mock_main_window.drive = type("D", (), {"service": None})()
    assert backend._resim_drive_yukle("/tmp/a.png", {}) is None


def test_resim_drive_yukle_hedef_onceligi(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    drive = MagicMock()
    drive.service = object()
    drive.upload_data_file.return_value = "DRIVE_ID_1"
    mock_main_window.drive = drive

    did = backend._resim_drive_yukle("/tmp/a.png", {"shared_drive_folder_id": "FID"})

    assert did == "DRIVE_ID_1"
    drive.upload_data_file.assert_called_once_with("/tmp/a.png", "FID")

    drive.reset_mock()
    drive.upload_data_file.return_value = "DRIVE_ID_2"
    drive.folder_id = "KLASOR"

    did2 = backend._resim_drive_yukle("/tmp/b.png", {})

    assert did2 == "DRIVE_ID_2"
    drive.upload_data_file.assert_called_once_with("/tmp/b.png", "KLASOR")


def test_resim_drive_yukle_hedef_yok(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    drive = MagicMock()
    drive.service = object()
    drive.folder_id = None
    mock_main_window.drive = drive

    sonuc = backend._resim_drive_yukle("/tmp/a.png", {})

    assert sonuc is None
    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert any("Drive hedef klasoru yok" in c for c in loglar)
    drive.upload_data_file.assert_not_called()


def test_resim_drive_yukle_hatalari_none_doner(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    drive = MagicMock()
    drive.service = object()
    drive.folder_id = "FID"
    mock_main_window.drive = drive

    drive.upload_data_file.return_value = None
    sonuc = backend._resim_drive_yukle("/tmp/a.png", {})
    assert sonuc is None
    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert any("basarisiz" in c for c in loglar)

    drive.upload_data_file.side_effect = RuntimeError("ag hatasi")
    sonuc = backend._resim_drive_yukle("/tmp/a.png", {})
    assert sonuc is None
    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert any("Drive yukleme hatasi" in c for c in loglar)


# ═══════════════════════════════════════════════════════════════════════════
# save_lab_defteri_html entegrasyonu
# ═══════════════════════════════════════════════════════════════════════════
def test_save_lab_defteri_html_ek_yolu_yerellestirir(app_module, mock_main_window, tmp_path, monkeypatch):
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    zarf = json.dumps({"path": YABANCI, "drive_id": "D3", "name": "resim.png"})
    ham = {"icerik": "Resimli not", "ekler": [{"type": "resim", "path": zarf}]}

    yanit = backend.save_lab_defteri_html(json.dumps(ham))

    assert json.loads(yanit)["ok"] is True
    kayit = mock_main_window.projeler["proj_123"]["lab_defteri"][0]
    ek = kayit["ekler"][0]
    assert ek["path"].startswith(uploads)
    assert ek["drive_id"] == "D3"
    assert "Eren" not in ek["path"]


# ═══════════════════════════════════════════════════════════════════════════
# drive_id geriye donuk baglama (yol->drive_id onbellegi)
# ═══════════════════════════════════════════════════════════════════════════
def test_ld_yol_drive_id_normalizasyonlu_arama(tmp_path, ld_onbellek):
    """./ bileseni ve ayirici farklari ayni onbellek anahtarina iner."""
    uploads = tmp_path / "uploads"
    uploads.mkdir()
    yol = uploads / "a.jpg"
    yol.write_bytes(b"x")

    backend_web._ld_yol_drive_id_yaz(str(uploads / "." / "a.jpg"), "D1")
    assert backend_web._ld_yol_drive_id_al(str(yol)) == "D1"

    backend_web._ld_yol_drive_id_yaz(str(yol), "D2")
    assert backend_web._ld_yol_drive_id_al(str(uploads / "." / "a.jpg")) == "D2"


def test_save_lab_defteri_html_onbellekten_drive_id_baglar(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Drive yuklemesi kayit acilmadan bittise drive_id kayit sirasinda baglanir."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "cafe01.jpg")
    with open(yol, "wb") as f:
        f.write(b"\xff\xd8")
    backend_web._ld_yol_drive_id_yaz(yol, "DRIVE_C")
    ham = {"icerik": "Resimli not", "ekler": [{"type": "resim", "path": yol, "label": "Resim: cafe01.jpg"}]}

    yanit = backend.save_lab_defteri_html(json.dumps(ham))

    assert json.loads(yanit)["ok"] is True
    ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert ek["drive_id"] == "DRIVE_C"
    assert os.path.normpath(ek["path"]) == os.path.normpath(yol)


def test_save_lab_defteri_html_onbellek_baglantisi_yol_normalizasyonlu(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Kayit yolu ./ bileseni icerse bile onbellege eslesir."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "dafb2db24825.jpg")
    with open(yol, "wb") as f:
        f.write(b"\xff\xd8")
    backend_web._ld_yol_drive_id_yaz(yol, "DRIVE_N")
    ham = {"icerik": "Resimli not", "ekler": [{"type": "resim", "path": uploads + "/./dafb2db24825.jpg"}]}

    yanit = backend.save_lab_defteri_html(json.dumps(ham))

    assert json.loads(yanit)["ok"] is True
    ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert ek["drive_id"] == "DRIVE_N"


def test_save_lab_defteri_html_zarfli_ek_onbellekten_baglanir(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Faz-1 JSON zarfi (drive_id=null) acilir ve icindeki yol onbellegen baglanir."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "zarfli2.jpg")
    with open(yol, "wb") as f:
        f.write(b"\xff\xd8")
    backend_web._ld_yol_drive_id_yaz(yol, "DRIVE_F")
    zarf = json.dumps({"path": yol, "drive_id": None, "name": "zarfli2.jpg"})
    ham = {"icerik": "Resimli not", "ekler": [{"type": "resim", "path": zarf, "label": 'Resim: "x"'}]}

    yanit = backend.save_lab_defteri_html(json.dumps(ham))

    assert json.loads(yanit)["ok"] is True
    ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert os.path.normpath(ek["path"]) == os.path.normpath(yol)
    assert ek["drive_id"] == "DRIVE_F"


def test_resim_yukleme_uygula_ic_kayit_yok_onbellekte_kalir(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Ek kaydi bulunamayinca hata logu YOK; drive_id onbellette kalir, sonra baglanir."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "dafb2db24825.jpg")
    with open(yol, "wb") as f:
        f.write(b"\xff\xd8")
    backend_web._ld_yol_drive_id_yaz(yol, "DRIVE_Z")

    for _ in range(backend_web._RESIM_BAG_TEKRAR + 1):
        backend._resim_yukleme_uygula_ic("proj_123", yol)

    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert not any("bulunamadi" in c for c in loglar)
    assert any("onbellekte saklandi" in c for c in loglar)
    assert backend_web._ld_yol_drive_id_al(yol) == "DRIVE_Z"

    ham = {"icerik": "Resimli not", "ekler": [{"type": "resim", "path": yol, "label": "Resim: x.jpg"}]}
    yanit = backend.save_lab_defteri_html(json.dumps(ham))
    assert json.loads(yanit)["ok"] is True
    ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert ek["drive_id"] == "DRIVE_Z"


def test_resim_yukleme_uygula_ic_kayit_sonrasi_baglanir(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Retry mantigi korunur: deneme sirasinda kayit eklenirse baglanti yazilir."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "kayitli.jpg")
    with open(yol, "wb") as f:
        f.write(b"\xff\xd8")
    backend_web._ld_yol_drive_id_yaz(yol, "DRIVE_Y")

    backend._resim_yukleme_uygula_ic("proj_123", yol)
    assert backend._resim_bag_deneme.get(yol) == 1
    assert mock_main_window.projeler["proj_123"]["lab_defteri"] == []

    p = mock_main_window.projeler["proj_123"]
    p["lab_defteri"] = [{"id": "n1", "icerik": "n", "ekler": [{"type": "resim", "path": yol}]}]
    backend._resim_yukleme_uygula_ic("proj_123", yol)

    assert p["lab_defteri"][0]["ekler"][0]["drive_id"] == "DRIVE_Y"
    assert yol not in backend._resim_bag_deneme
    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert any("Drive baglantisi yazildi" in c for c in loglar)


def test_ld_ek_drive_id_yaz_yol_normalizasyonuyla_eslesir(
    app_module, mock_main_window, tmp_path, monkeypatch
):
    """Kayit yolu ./ bileseni icerse bile retry eslestirmesi calisir."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "bbbb22.jpg")
    with open(yol, "wb") as f:
        f.write(b"\xff\xd8")
    p = {"lab_defteri": [{"id": "n1", "ekler": [{"type": "resim", "path": uploads + "/./bbbb22.jpg"}]}]}

    assert backend._ld_ek_drive_id_yaz(p, yol, "DRIVE_D") == 2
    assert p["lab_defteri"][0]["ekler"][0]["drive_id"] == "DRIVE_D"
    assert backend._ld_ek_drive_id_yaz(p, yol, "DRIVE_D") == 1


# ═══════════════════════════════════════════════════════════════════════════
# Adım B1 — Drive'dan resim seç: ld_drive_resim_liste_html
# ═══════════════════════════════════════════════════════════════════════════
def _sahte_drive_liste(dosyalar, folder_id="KLASOR"):
    drive = MagicMock()
    drive.service = object()
    drive.folder_id = folder_id
    drive.list_folder_files.return_value = dosyalar
    return drive


def test_ld_drive_resim_liste_pid_yok(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    yanit = json.loads(backend.ld_drive_resim_liste_html(""))
    assert yanit == {"ok": False, "hata": "aktif proje yok"}


def test_ld_drive_resim_liste_bilinmeyen_pid(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    yanit = json.loads(backend.ld_drive_resim_liste_html("proj_yok"))
    assert yanit == {"ok": False, "hata": "proje bulunamadı"}


def test_ld_drive_resim_liste_kapsam_disi_pid(app_module, mock_main_window):
    """Baskasinin projesine ait pid kapsam disi: liste donmez, hata doner."""
    backend = _backend(app_module, mock_main_window)
    mock_main_window.projeler["proj_baskasi"] = {
        "id": "proj_baskasi", "ad": "Baskasinin Projesi",
        "arastirmacilar": "Dr. Yabanci",
    }
    mock_main_window.drive = _sahte_drive_liste([])

    yanit = json.loads(backend.ld_drive_resim_liste_html("proj_baskasi"))

    assert yanit == {"ok": False, "hata": "proje bulunamadı"}
    mock_main_window.drive.list_folder_files.assert_not_called()


def test_ld_drive_resim_liste_drive_yok(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = None

    yanit = json.loads(backend.ld_drive_resim_liste_html("proj_123"))

    assert yanit == {"ok": False, "hata": "drive bağlantısı yok"}


def test_ld_drive_resim_liste_klasor_yok(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_liste([], folder_id=None)

    yanit = json.loads(backend.ld_drive_resim_liste_html("proj_123"))

    assert yanit == {"ok": False, "hata": "klasör bulunamadı"}
    mock_main_window.drive.list_folder_files.assert_not_called()


def test_ld_drive_resim_liste_basarisiz(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_liste(None)

    yanit = json.loads(backend.ld_drive_resim_liste_html("proj_123"))

    assert yanit == {"ok": False, "hata": "listeleme başarısız"}


def test_ld_drive_resim_liste_basarili_filtre_ve_format(app_module, mock_main_window):
    """Yalnizca resimler doner; alan formati ve shared klasor onceligi dogru."""
    backend = _backend(app_module, mock_main_window)
    mock_main_window.projeler["proj_123"]["shared_drive_folder_id"] = "PAYLASIM_K"
    drive = _sahte_drive_liste([
        {"id": "F1", "name": "grafik.png", "mimeType": "image/png",
         "size": "11", "modifiedTime": "2026-10-01T00:00:00Z"},
        {"id": "F2", "name": "notlar.pdf", "mimeType": "application/pdf", "size": "5"},
        {"id": "F3", "name": "uzantisiz", "mimeType": "text/plain"},
        {"id": "F4", "name": "fotograf.webp", "mimeType": "image/webp", "size": "7"},
    ])
    mock_main_window.drive = drive

    yanit = json.loads(backend.ld_drive_resim_liste_html("proj_123"))

    assert yanit["ok"] is True
    ids = [d["id"] for d in yanit["dosyalar"]]
    assert ids == ["F1", "F4"]
    assert set(yanit["dosyalar"][0]) == {"id", "name", "mimeType", "size", "modifiedTime"}
    assert yanit["dosyalar"][0]["name"] == "grafik.png"
    drive.list_folder_files.assert_called_once_with("PAYLASIM_K")


def test_ld_drive_resim_liste_folder_id_onceligi(app_module, mock_main_window):
    """shared_drive_folder_id yoksa drive.folder_id kullanilir."""
    backend = _backend(app_module, mock_main_window)
    drive = _sahte_drive_liste([], folder_id="KOK_KLASOR")
    mock_main_window.drive = drive

    yanit = json.loads(backend.ld_drive_resim_liste_html("proj_123"))

    assert yanit == {"ok": True, "dosyalar": []}
    drive.list_folder_files.assert_called_once_with("KOK_KLASOR")


# ═══════════════════════════════════════════════════════════════════════════
# Adım B1 — Drive'dan resim seç: ld_drive_resim_indir_html
# ═══════════════════════════════════════════════════════════════════════════
def _sahte_drive_indir(meta, icerik=b"\x89PNG-BYTES", folder_id="KLASOR"):
    drive = MagicMock()
    drive.service = object()
    drive.folder_id = folder_id
    drive.get_file_metadata.return_value = meta
    drive.download_file_head.return_value = icerik
    # MagicMock ozellik olusturur; gercek DriveManager'da bu alan str.
    drive._cached_email = "drive@test.local"
    return drive


def _meta_resim(ad="sekil.png", parents=("KLASOR",), mime="image/png"):
    return {"id": "D1", "name": ad, "mimeType": mime, "size": "9",
            "parents": list(parents)}


def test_ld_drive_resim_indir_pid_yok(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    yanit = json.loads(backend.ld_drive_resim_indir_html("", "D1"))
    assert yanit == {"ok": False, "hata": "aktif proje yok"}


def test_ld_drive_resim_indir_drive_id_bos(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "  "))
    assert yanit == {"ok": False, "hata": "gecersiz istek"}


def test_ld_drive_resim_indir_drive_yok(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = None
    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))
    assert yanit == {"ok": False, "hata": "drive bağlantısı yok"}


def test_ld_drive_resim_indir_klasor_yok(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_indir(None, folder_id=None)
    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))
    assert yanit == {"ok": False, "hata": "klasör bulunamadı"}


def test_ld_drive_resim_indir_dosya_bulunamadi(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_indir(None)
    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))
    assert yanit == {"ok": False, "hata": "dosya bulunamadı"}


def test_ld_drive_resim_indir_klasor_disi_reddedilir(app_module, mock_main_window):
    """parents'ta proje klasoru olmayan dosya indirilemez (kapsam allowlist)."""
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_indir(
        _meta_resim(parents=("BASKA_KLASOR",))
    )
    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))
    assert yanit == {"ok": False, "hata": "dosya bulunamadı"}
    mock_main_window.drive.download_file_head.assert_not_called()


def test_ld_drive_resim_indir_resim_olmayan_reddedilir(app_module, mock_main_window):
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_indir(
        _meta_resim(ad="rapor.pdf", mime="application/pdf")
    )
    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))
    assert yanit == {"ok": False, "hata": "desteklenmeyen dosya türü"}
    mock_main_window.drive.download_file_head.assert_not_called()


def test_ld_drive_resim_indir_basarili_zarf_ve_onbellek(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """İndirme uploads onbellegine yapilir; zarf upload_image_html ile ayni."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_indir(_meta_resim())

    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))

    assert yanit["ok"] is True
    assert set(yanit) == {"ok", "path", "drive_id", "name", "ext"}
    assert yanit["path"].startswith(uploads)
    assert yanit["path"].endswith("sekil.png")
    assert os.path.isfile(yanit["path"])
    with open(yanit["path"], "rb") as f:
        assert f.read() == b"\x89PNG-BYTES"
    assert yanit["drive_id"] == "D1"
    assert yanit["name"] == "sekil.png"
    assert yanit["ext"] == ".png"
    # yol->drive_id onbelgi yazildi: ek kaydinda drive_id baglanabilir
    assert backend_web._ld_yol_drive_id_al(yanit["path"]) == "D1"


def test_ld_drive_resim_indir_onbellekten_aninda(app_module, mock_main_window, tmp_path, monkeypatch):
    """Onbellegedeki ayni adli dosya indirmeden kullanilir."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    with open(os.path.join(uploads, "sekil.png"), "wb") as f:
        f.write(b"ONBELLEK")
    drive = _sahte_drive_indir(_meta_resim())
    mock_main_window.drive = drive

    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))

    assert yanit["ok"] is True
    assert yanit["path"] == os.path.join(uploads, "sekil.png")
    with open(yanit["path"], "rb") as f:
        assert f.read() == b"ONBELLEK"
    drive.download_file_head.assert_not_called()


def test_ld_drive_resim_indir_hata(app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek):
    _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    drive = _sahte_drive_indir(_meta_resim())
    drive.download_file_head.return_value = None
    mock_main_window.drive = drive

    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))

    assert yanit == {"ok": False, "hata": "indirilemedi"}


def test_ld_drive_resim_indir_shared_klasor_kapsami(app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek):
    """shared_drive_folder_id'li projede parents kontrolu o klasore gore yapilir."""
    _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    mock_main_window.projeler["proj_123"]["shared_drive_folder_id"] = "PAYLASIM_K"
    mock_main_window.drive = _sahte_drive_indir(
        _meta_resim(parents=("PAYLASIM_K",)), folder_id="KOK_KLASOR"
    )

    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))

    assert yanit["ok"] is True
    assert yanit["path"].endswith("sekil.png")


# ═══════════════════════════════════════════════════════════════════════════
# _resim_dosyasi_mi
# ═══════════════════════════════════════════════════════════════════════════
def test_resim_dosyasi_mi():
    assert backend_web._resim_dosyasi_mi({"mimeType": "image/png"}) is True
    assert backend_web._resim_dosyasi_mi({"name": "a.webp", "mimeType": ""}) is True
    assert backend_web._resim_dosyasi_mi({"name": "a.pdf", "mimeType": "application/pdf"}) is False
    assert backend_web._resim_dosyasi_mi({}) is False
    assert backend_web._resim_dosyasi_mi(None) is False


# ═══════════════════════════════════════════════════════════════════════════
# DriveManager.list_folder_files
# ═══════════════════════════════════════════════════════════════════════════
def test_drive_list_folder_files_sayfalama_ve_hata():
    """Sayfalama nextPageToken ile surer; None/hata None olarak ayristirilir."""
    from core.drive import DriveManager

    nesne = MagicMock()
    istekler = []
    nesne.service.files.return_value.list.side_effect = lambda **kw: (
        istekler.append(kw) or MagicMock()
    )
    nesne._execute_with_timeout.side_effect = [
        {"files": [{"id": "A", "name": "a.png"}], "nextPageToken": "T1"},
        {"files": [{"id": "B", "name": "b.jpg"}]},
    ]

    sonuc = DriveManager.list_folder_files(nesne, "FID")

    assert [f["id"] for f in sonuc] == ["A", "B"]
    assert istekler[1]["pageToken"] == "T1"
    assert "trashed=false" in istekler[0]["q"]

    nesne._execute_with_timeout.side_effect = [None]
    assert DriveManager.list_folder_files(nesne, "FID") is None

    nesne._execute_with_timeout.side_effect = RuntimeError("ag")
    assert DriveManager.list_folder_files(nesne, "FID") is None

    yok = MagicMock()
    yok.service = None
    assert DriveManager.list_folder_files(yok, "FID") is None
    assert DriveManager.list_folder_files(nesne, "") is None


# ═══════════════════════════════════════════════════════════════════════════
# Adım C — uçtan uca entegrasyon: Drive indirme zarfı → taslak ek → kayıt
# ═══════════════════════════════════════════════════════════════════════════
def test_e2e_drive_indir_zarfi_taslak_ek_kayitta_drive_id_bagli(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Modern JS akışı: indirme zarfı → ldResimEkEkle ek yapısı → kayıtta drive_id."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_indir(
        _meta_resim(ad="e2e_sekil.png", parents=("KLASOR",))
    )

    # 1) Drive'dan indirme zarfı (Adım B1 slot'u)
    zarf = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))
    assert zarf["ok"] is True
    assert zarf["path"].startswith(uploads)
    assert zarf["drive_id"] == "D1"
    assert os.path.isfile(zarf["path"])

    # 2) JS ldResimEkEkle ile aynı taslak ek yapısı
    ek = {
        "type": "resim", "path": zarf["path"],
        "label": "Resim: " + zarf["name"],
        "drive_id": zarf["drive_id"], "name": zarf["name"], "ext": zarf["ext"],
    }

    # 3) Kayıt
    yanit = json.loads(backend.save_lab_defteri_html(
        json.dumps({"icerik": "Drive'dan eklendi", "ekler": [ek]})
    ))
    assert yanit["ok"] is True
    kayit_ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert kayit_ek["drive_id"] == "D1"
    assert kayit_ek["path"].startswith(uploads)
    assert os.path.isfile(kayit_ek["path"])
    with open(kayit_ek["path"], "rb") as f:
        assert f.read() == b"\x89PNG-BYTES"

    # 4) Döngü kapanışı: kayıt yolu ld_resim_url ile anında sunulur
    url = backend.ld_resim_url(kayit_ek["path"], kayit_ek["drive_id"])
    assert url.startswith("file://")


def test_e2e_faz1_ham_zarf_taslak_ek_kayitta_drive_id_bagli(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Faz-1 uyumu: ek path ham zarf metni (drive_id=null) → kayıtta önbellekten bağlanır."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_indir(
        _meta_resim(ad="faz1_sekil.png", parents=("KLASOR",))
    )

    zarf = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))
    assert zarf["ok"] is True
    # Eski JS davranışı: path alanına ham JSON metni yazılır, drive_id atılır
    ham_zarf = json.dumps({"path": zarf["path"], "drive_id": None, "name": zarf["name"]})
    ek = {"type": "resim", "path": ham_zarf, "label": "Resim: " + zarf["name"]}

    yanit = json.loads(backend.save_lab_defteri_html(
        json.dumps({"icerik": "Faz-1 zarf", "ekler": [ek]})
    ))
    assert yanit["ok"] is True
    kayit_ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert kayit_ek["path"] == zarf["path"]
    assert kayit_ek["drive_id"] == "D1"
    assert os.path.isfile(kayit_ek["path"])


# ═══════════════════════════════════════════════════════════════════════════
# Adım C — kenar: önbellek eşleşmesi farklı yol normalizasyonlarıyla
# ═══════════════════════════════════════════════════════════════════════════
def test_save_lab_defteri_html_onbellek_file_url_ile_baglanir(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Kayıt yolu file:// URL'si ise bile önbelleğe eşleşir."""
    from PyQt5.QtCore import QUrl

    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "fileurl.jpg")
    with open(yol, "wb") as f:
        f.write(b"\xff\xd8")
    backend_web._ld_yol_drive_id_yaz(yol, "DRIVE_URL")
    ham = {"icerik": "not", "ekler": [{
        "type": "resim", "path": QUrl.fromLocalFile(yol).toString(),
    }]}

    yanit = json.loads(backend.save_lab_defteri_html(json.dumps(ham)))

    assert yanit["ok"] is True
    ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert ek["drive_id"] == "DRIVE_URL"
    assert os.path.normpath(ek["path"]) == os.path.normpath(yol)


def test_save_lab_defteri_html_onbellek_goreli_yol_ile_baglanir(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Kayıt yolu göreli (relpath) ise bile önbelleğe eşleşir."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "goreli.jpg")
    with open(yol, "wb") as f:
        f.write(b"\xff\xd8")
    backend_web._ld_yol_drive_id_yaz(yol, "DRIVE_REL")
    try:
        rel_yol = os.path.relpath(yol)
    except ValueError:
        pytest.skip("Windows'ta farkli suruculer arasi relpath uretilemez")
    ham = {"icerik": "not", "ekler": [{"type": "resim", "path": rel_yol}]}

    yanit = json.loads(backend.save_lab_defteri_html(json.dumps(ham)))

    assert yanit["ok"] is True
    ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert ek["drive_id"] == "DRIVE_REL"


def test_save_lab_defteri_html_onbellek_symlink_yolu_ile_baglanir(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Kayıt yolu symlink ise realpath ile önbelleğe eşleşir."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "gercek.jpg")
    with open(yol, "wb") as f:
        f.write(b"\xff\xd8")
    baglanti = os.path.join(uploads, "link.jpg")
    os.symlink(yol, baglanti)
    backend_web._ld_yol_drive_id_yaz(yol, "DRIVE_SYM")
    ham = {"icerik": "not", "ekler": [{"type": "resim", "path": baglanti}]}

    yanit = json.loads(backend.save_lab_defteri_html(json.dumps(ham)))

    assert yanit["ok"] is True
    ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert ek["drive_id"] == "DRIVE_SYM"


# ═══════════════════════════════════════════════════════════════════════════
# Adım C — kenar: zarfta drive_id null/boş
# ═══════════════════════════════════════════════════════════════════════════
def test_save_lab_defteri_html_zarf_drive_idsiz_onbellegiz_kayit_suzdur(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Zarf drive_id=null ve önbellek boşsa: kayıt drive_idsiz, hata yok."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "idsiz.png")
    with open(yol, "wb") as f:
        f.write(b"\x89PNG")
    zarf = json.dumps({"path": yol, "drive_id": None, "name": "idsiz.png"})
    ham = {"icerik": "Drive'siz ek", "ekler": [
        {"type": "resim", "path": zarf, "label": 'Resim: "yazi"'},
    ]}

    yanit = json.loads(backend.save_lab_defteri_html(json.dumps(ham)))

    assert yanit["ok"] is True
    assert "hata" not in yanit
    ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert os.path.normpath(ek["path"]) == os.path.normpath(yol)
    assert not ek.get("drive_id")
    assert not backend_web._LD_YOL_DRIVE_ID
    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert not any("hatasi" in c.lower() or "hata:" in c.lower() for c in loglar)


def test_save_lab_defteri_html_zarf_bos_drive_id_onbellek_suzulmez(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """Zarf drive_id='' ise kayıt drive_idsiz; önbellekteki diger kayitlar silinmez."""
    uploads = _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    yol = os.path.join(uploads, "bosid.png")
    with open(yol, "wb") as f:
        f.write(b"\x89PNG")
    diger = os.path.join(uploads, "diger.png")
    with open(diger, "wb") as f:
        f.write(b"\x89PNG")
    backend_web._ld_yol_drive_id_yaz(diger, "DRIVE_DIGER")
    zarf = json.dumps({"path": yol, "drive_id": "", "name": "bosid.png"})
    ham = {"icerik": "bos id", "ekler": [{"type": "resim", "path": zarf}]}

    yanit = json.loads(backend.save_lab_defteri_html(json.dumps(ham)))

    assert yanit["ok"] is True
    ek = mock_main_window.projeler["proj_123"]["lab_defteri"][0]["ekler"][0]
    assert not ek.get("drive_id")
    assert backend_web._ld_yol_drive_id_al(diger) == "DRIVE_DIGER"


# ═══════════════════════════════════════════════════════════════════════════
# Adım C — kenar: ld_drive_resim_liste_html bozuk yanıt ayrıştırması
# ═══════════════════════════════════════════════════════════════════════════
def test_ld_drive_resim_liste_bozuk_yanit_guvenli_ayristirilir(app_module, mock_main_window):
    """Bozuk/kirik girdiler crasht etmez; yalnizca resimler dayanikli ayristirma ile doner."""
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_liste([
        None, "metin", 7, [],
        {"mimeType": "image/png"},                    # id'siz ama resim
        {"id": "F9", "name": "son.png", "mimeType": "image/png"},
        {"id": "F8", "name": "belge.pdf", "mimeType": "application/pdf"},
    ])

    yanit = json.loads(backend.ld_drive_resim_liste_html("proj_123"))

    assert yanit["ok"] is True
    ids = [d["id"] for d in yanit["dosyalar"]]
    assert "F9" in ids
    assert "F8" not in ids
    assert len(yanit["dosyalar"]) == 2


def test_ld_drive_resim_liste_liste_olmayan_yanit(app_module, mock_main_window):
    """list_folder_files liste yerine dict donerse krash yok, bos liste."""
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_liste({"files": [{"id": "A"}]})

    yanit = json.loads(backend.ld_drive_resim_liste_html("proj_123"))

    assert yanit == {"ok": True, "dosyalar": []}


# ═══════════════════════════════════════════════════════════════════════════
# Adım C — kenar: ld_drive_resim_indir_html kapsam ve izin guard'ları
# ═══════════════════════════════════════════════════════════════════════════
def test_ld_drive_resim_indir_kapsam_disi_pid(app_module, mock_main_window):
    """Kapsam disi pid (baskasinin projesi) indirme yapamaz; drive'a dokunulmaz."""
    backend = _backend(app_module, mock_main_window)
    mock_main_window.projeler["proj_baskasi"] = {
        "id": "proj_baskasi", "ad": "Baskasinin Projesi",
        "arastirmacilar": "Dr. Yabanci",
    }
    mock_main_window.drive = _sahte_drive_indir(_meta_resim())

    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_baskasi", "D1"))

    assert yanit == {"ok": False, "hata": "proje bulunamadı"}
    mock_main_window.drive.get_file_metadata.assert_not_called()
    mock_main_window.drive.download_file_head.assert_not_called()


def test_ld_drive_resim_indir_izin_disi_hedef_reddedilir(
    app_module, mock_main_window, tmp_path, monkeypatch, ld_onbellek
):
    """İndirme basarili olsa bile allowlist disindaki hedef reddedilir; onbellek yazilmaz."""
    _uploads(tmp_path, monkeypatch)
    backend = _backend(app_module, mock_main_window)
    mock_main_window.drive = _sahte_drive_indir(_meta_resim(ad="izin_disi.png"))
    # Indirme gercekten yazilir ama izinli kokler bosaltildi → son guard tetiklenir
    monkeypatch.setattr(backend_web, "_ld_izinli_kokler", lambda: [])

    yanit = json.loads(backend.ld_drive_resim_indir_html("proj_123", "D1"))

    assert yanit == {"ok": False, "hata": "indirilemedi"}
    loglar = [str(c) for c in mock_main_window.log_ekle.call_args_list]
    assert any("Izin verilmeyen hedef reddedildi" in c for c in loglar)
    assert not backend_web._LD_YOL_DRIVE_ID
