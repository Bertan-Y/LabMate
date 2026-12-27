import json
import unittest
from unittest.mock import patch, MagicMock

def test_request_data_emits_update_data_signal(app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    backend.request_data()

    assert len(emitted_data) == 1
    data = emitted_data[0]
    assert data["active_pid"] == "proj_123"
    assert data["stats"]["active_project_name"] == "Test Project"
    assert data["user_profile"]["name"] == "Test User"


@patch("core.backend_web.ayarlari_kaydet")
def test_save_profile(mock_ayarlari_kaydet, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    backend.save_profile("Prof.", "New Name", "0000-0002", "New Institute")

    assert mock_main_window.ayarlar["user_title"] == "Prof."
    assert mock_main_window.ayarlar["user_name"] == "New Name"
    assert mock_main_window.ayarlar["user_orcid"] == "0000-0002"
    assert mock_main_window.ayarlar["user_institute"] == "New Institute"
    mock_ayarlari_kaydet.assert_called_once_with(mock_main_window.ayarlar)
    assert len(emitted_data) == 1


@patch("core.backend_web.ayarlari_kaydet")
def test_save_profile_storage_string_ve_uyeler_title_yazilir(mock_ayarlari_kaydet, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    p = mock_main_window.projeler["proj_123"]
    p["arastirmacilar"] = "Dr. Test User, Prof. Dr. Veli Kaya"
    p["uyeler"] = [
        {"ad": "Test User", "unvan": "Dr.", "email": None, "rol": "member"},
        {"ad": "Veli Kaya", "unvan": "Prof. Dr.", "email": None, "rol": "member"},
    ]
    mock_main_window.get_user_display_name.return_value = "Prof. New Name"

    backend.save_profile("Prof.", "New Name", "0000-0002", "New Institute")

    assert p["arastirmacilar"] == "Prof. New Name, Prof. Dr. Veli Kaya"
    kendi = next(u for u in p["uyeler"] if u.get("ad") == "New Name")
    assert kendi["unvan"] == "Prof."
    diger = next(u for u in p["uyeler"] if u.get("ad") == "Veli Kaya")
    assert diger["unvan"] == "Prof. Dr."
    mock_main_window._proje_guncelle_sync.assert_called_once_with(p)
    mock_ayarlari_kaydet.assert_called_once_with(mock_main_window.ayarlar)


@patch("core.backend_web.ayarlari_kaydet")
def test_save_profile_sadece_unvan_degisince_string_title_guncellenir(mock_ayarlari_kaydet, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    p = mock_main_window.projeler["proj_123"]
    p["arastirmacilar"] = "Dr. Test User"
    mock_main_window.get_user_display_name.return_value = "Prof. Test User"

    backend.save_profile("Prof.", "Test User", "0000-0001", "Test Lab")

    assert p["arastirmacilar"] == "Prof. Test User"


def test_update_project_status(app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    
    backend.update_project_status("Tamamlandı")

    assert mock_main_window.projeler["proj_123"]["durum"] == "Tamamlandı"
    mock_main_window._proje_guncelle_sync.assert_called_once_with(mock_main_window.projeler["proj_123"])


@patch("core.backend_web.sistem_bildirimi")
def test_join_shared_project_invalid_code(mock_bildirimi, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()

    backend.join_shared_project("invalid_code_format!!")

    mock_bildirimi.assert_called_with("Hata", "Geçersiz katılım kodu formatı.\nKodu doğru kopyaladığınızdan emin olun.")

    mock_bildirimi.reset_mock()

    # Also test the drive-not-connected path
    mock_main_window.drive = None
    backend.join_shared_project("anything")
    mock_bildirimi.assert_called_with("Uyarı", "Drive Girişi yapmalısınız.")


@patch("core.backend_web.proje_yerel_kaydet")
def test_create_project_html_uyeler_owner_kaydi(mock_kaydet, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    backend.create_project_html("Yeni Proje")

    yeni = [p for p in mock_main_window.projeler.values() if p.get("ad") == "Yeni Proje"]
    assert len(yeni) == 1
    p = yeni[0]
    # Kural 1 (üye kaydı): owner adı title'sız, unvan ayrı alanda
    assert p["uyeler"] == [
        {"ad": "Test User", "unvan": "Dr.", "email": None, "rol": "owner"},
    ]
    # Kural 2 (proje metni): arastirmacilar title'lı get_user_display_name
    assert p["arastirmacilar"] == "Dr. Test User"
    mock_kaydet.assert_called_once_with(p)
    mock_main_window._refresh_cards.assert_called_once()
    mock_main_window._proje_sec.assert_called_once_with(p["id"])
    assert len(emitted_data) == 1  # dashboard push
    assert emitted_data[0]["active_project"]["uyeler"] == p["uyeler"]


def test_share_project_html_email_uye_ekler(app_module, mock_main_window, monkeypatch):
    """Başarılı paylaşımda e-posta sahibi uyeye member olarak eklenir (idempotent)."""
    import types as _types

    backend = app_module.WebBackend(mock_main_window)
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.service = MagicMock()
    mock_main_window.drive._api_lock = MagicMock()  # context manager
    mock_main_window.keyring_mgr = MagicMock()

    # Worker thread'ini senkron çalıştır (thread.join beklemeye gerek yok)
    class _SenkronThread:
        def __init__(self, target=None, daemon=None, **kw):
            self._hedef = target

        def start(self):
            self._hedef()

    import core.backend_web as backend_mod
    monkeypatch.setattr(
        backend_mod, "threading",
        _types.SimpleNamespace(Thread=_SenkronThread),
    )

    p = mock_main_window.projeler["proj_123"]
    assert "uyeler" not in p  # eski proje → string fallback

    with patch.object(backend, "_do_share_project",
                      return_value=(True, "FID1", "OTP1", "CODE1")):
        backend.share_project_html("ayse.yilmaz@ornek.com")

    uyeler = p["uyeler"]
    # Eski kayıttan gelen fallback üye + yeni eklenen e-posta üyesi
    assert {"ad": "Test User", "unvan": "Dr.", "email": None, "rol": "member"} in uyeler
    yeni = next(u for u in uyeler if u.get("email") == "ayse.yilmaz@ornek.com")
    assert yeni["ad"] == "Ayse Yilmaz"
    assert yeni["rol"] == "member"
    assert p["arastirmacilar"] == "Dr. Test User, Ayse Yilmaz"

    # İkinci çağrı idempotent: üye tekrar eklenmez
    with patch.object(backend, "_do_share_project",
                      return_value=(True, "FID1", "OTP1", "CODE1")):
        backend.share_project_html("ayse.yilmaz@ornek.com")

    emailli = [u for u in p["uyeler"] if u.get("email") == "ayse.yilmaz@ornek.com"]
    assert len(emailli) == 1
    assert p["arastirmacilar"].count("Ayse Yilmaz") == 1


@patch("core.backend_web.ModernMessageBox.warning")
def test_trigger_emergency(mock_warning, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)

    backend.trigger_emergency("Yangın", "Laboratuvarda duman tespit edildi.")

    p = mock_main_window.projeler["proj_123"]
    assert len(p["lab_defteri"]) == 1
    notebook_entry = p["lab_defteri"][0]
    assert notebook_entry["undeletable"] is True
    assert notebook_entry["is_emergency"] is True
    assert "Yangın" in notebook_entry["icerik"]

    mock_main_window.audit_log_ekle.assert_called_once()
    mock_main_window._proje_guncelle_sync.assert_called_once_with(p)
    mock_warning.assert_called_once()


@patch("core.backend_web.ModernMessageBox.question")
def test_delete_lab_defteri_html_deletes_without_qt_dialog(mock_question, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    emitted_data = []
    backend.update_data.connect(lambda d: emitted_data.append(json.loads(d)))

    p = mock_main_window.projeler["proj_123"]
    p["lab_defteri"] = [
        {"id": "not-1", "tarih": "17.11.2026 10:00:00", "icerik": "İlk not"},
        {"id": "not-2", "tarih": "17.11.2026 11:00:00", "icerik": "İkinci not"},
    ]

    backend.delete_lab_defteri_html("not-1")

    mock_question.assert_not_called()
    assert [n["id"] for n in p["lab_defteri"]] == ["not-2"]
    mock_main_window._proje_guncelle_sync.assert_called_once_with(p)
    assert len(emitted_data) == 1
    assert [n["id"] for n in emitted_data[0]["active_project"]["lab_defteri"]] == ["not-2"]


@patch("core.backend_web.ModernMessageBox.question")
def test_delete_lab_defteri_html_undeletable_and_empty_id_guards(mock_question, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    p = mock_main_window.projeler["proj_123"]
    p["lab_defteri"] = [
        {"id": "acil-1", "tarih": "2026-11-17 09:00", "undeletable": True},
        {"id": "not-2", "tarih": "2026-11-17 11:00"},
    ]

    backend.delete_lab_defteri_html("")
    backend.delete_lab_defteri_html("acil-1")

    mock_question.assert_not_called()
    assert [n["id"] for n in p["lab_defteri"]] == ["acil-1", "not-2"]
    mock_main_window._proje_guncelle_sync.assert_not_called()


@patch("core.backend_web.ayarlari_kaydet")
@patch("core.backend_web.ModernMessageBox.warning")
@patch("core.backend_web.ModernMessageBox.information")
@patch("core.backend_web.QTimer")
def test_drive_login_basarili_qtimer_unbound_local_error_firlatmaz(
    mock_qtimer,
    mock_info,
    mock_warning,
    mock_ayarlari_kaydet,
    app_module,
    mock_main_window,
):
    """drive_login basarili oldugunda _actual icinde QTimer.singleShot UnboundLocalError firlatmamali."""
    mock_qtimer.singleShot.side_effect = lambda _ms, fn: fn()
    mock_main_window.drive = MagicMock()
    mock_main_window.drive.giris_yap.return_value = True
    mock_main_window.drive_projeleri_cek = MagicMock()

    backend = app_module.WebBackend(mock_main_window)
    with patch.object(backend, "_refresh_drive_email"), patch.object(backend, "_send_dashboard_data"):
        backend.drive_login()

    mock_main_window.drive.giris_yap.assert_called_once_with(force=False)
    assert mock_main_window.ayarlar["drive_api_aktif"] is True
    mock_ayarlari_kaydet.assert_called_once_with(mock_main_window.ayarlar)
    mock_info.assert_called_once()
    mock_warning.assert_not_called()
    mock_qtimer.singleShot.assert_any_call(0, backend._drive_projeleri_cek_tetikle)
    mock_main_window.drive_projeleri_cek.assert_called_once()


