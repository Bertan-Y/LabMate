# -*- coding: utf-8 -*-
"""Donanım hızlandırma katmanı testleri (import.py, core/window.py, core/backend_web.py).

Kapsanan davranışlar:
  - Mod belirleme önceliği: LABMATE_GPU env > ayarlar.json > crash-marker > auto
  - "kapali" bayrakları byte-eşit regresyon kilidi
  - "acik"/"auto" bayrakları: --disable-gpu* yok, --no-sandbox (Linux) var,
    QTWEBENGINE_DISABLE_GPU ayarlanmaz
  - Idempotentlik: ikinci uygulama duplike token üretmez, mevcut bayraklar korunur
  - gpu_hizlandirma slotu: ''=oku, geçerli=yaz, geçersiz=auto, eşit=yazım yok
  - gpu_wakeup_kur/kaldir (POSIX) + Windows no-op
  - marker / sinyal yolları (gerçek sinyal ASLA gönderilmez)

Autouse `gpu_dosyalari` fixture'ı crash-marker ve cooldown dosyalarını tmp'ye
taşıdığı için gerçek ~/.local/share/LabMate/.gpu_* asla okunmaz/yazılmaz.
"""
import importlib
import os
import signal
import sys
import time

import pytest


@pytest.fixture(scope="module")
def import_mod():
    return importlib.import_module("import")


@pytest.fixture(autouse=True)
def gpu_dosyalari(import_mod, tmp_path, monkeypatch):
    marker = str(tmp_path / ".gpu_crash_marker")
    fallback = str(tmp_path / ".gpu_fallback_until")
    monkeypatch.setattr(import_mod, "GPU_MARKER_DOSYA", marker)
    monkeypatch.setattr(import_mod, "GPU_FALLBACK_DOSYA", fallback)
    monkeypatch.delenv("WAYLAND_DISPLAY", raising=False)
    monkeypatch.delenv("XDG_SESSION_TYPE", raising=False)
    monkeypatch.delenv("QT_QPA_PLATFORM", raising=False)
    return marker, fallback


def _ayar_yaz(isolate_ayarlar, deger):
    import json

    with open(isolate_ayarlar, "w", encoding="utf-8") as f:
        json.dump(deger, f, ensure_ascii=False)


def _dosya_yaz(yol, icerik):
    with open(yol, "w", encoding="utf-8") as f:
        f.write(icerik)


def _dosya_oku(yol):
    with open(yol, encoding="utf-8") as f:
        return f.read()


# ═══════════════════════════════════════════════════════════════════════════
# 1) Mod belirleme önceliği
# ═══════════════════════════════════════════════════════════════════════════
def test_gpu_modler_sabiti(import_mod):
    assert import_mod.GPU_MODLER == ("acik", "kapali", "auto")
    assert import_mod.GPU_FALLBACK_SURE == 12 * 3600


def test_gpu_marker_dosya_yollari_izole(gpu_dosyalari, import_mod):
    import tempfile

    marker, fallback = gpu_dosyalari
    assert import_mod.GPU_MARKER_DOSYA == marker
    assert import_mod.GPU_FALLBACK_DOSYA == fallback
    tmp_root = os.path.normcase(os.path.realpath(tempfile.gettempdir()))
    assert os.path.normcase(os.path.realpath(marker)).startswith(tmp_root)
    assert os.path.normcase(os.path.realpath(fallback)).startswith(tmp_root)


def test_labmate_gpu_env_ayarlar_onceligini_gecirir(import_mod, isolate_ayarlar, monkeypatch):
    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "kapali"})
    monkeypatch.setenv("LABMATE_GPU", "1")

    assert import_mod._gpu_modunu_belirle() == ("acik", False)

    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "acik"})
    monkeypatch.setenv("LABMATE_GPU", "0")

    assert import_mod._gpu_modunu_belirle() == ("kapali", False)


def test_labmate_gpu_deger_eslemesi(import_mod, monkeypatch):
    for ham, beklenen in (
        ("0", "kapali"),
        ("kapali", "kapali"),
        ("off", "kapali"),
        ("false", "kapali"),
        ("1", "acik"),
        ("acik", "acik"),
        ("on", "acik"),
        ("true", "acik"),
        ("ACIK", "acik"),
        ("  Kapali  ", "kapali"),
    ):
        monkeypatch.setenv("LABMATE_GPU", ham)
        assert import_mod._gpu_modunu_belirle() == (beklenen, False), ham


def test_labmate_gpu_anlamsiz_uyari_verir_auto_ile_devam(
    import_mod, isolate_ayarlar, monkeypatch, capsys
):
    monkeypatch.setenv("LABMATE_GPU", "banana")
    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "auto"})

    mod, dusme = import_mod._gpu_modunu_belirle()

    cikti = capsys.readouterr().out
    assert "LABMATE_GPU anlamsiz" in cikti
    assert "'banana'" in cikti
    assert mod == "auto"
    assert dusme is False


def test_gpu_ayar_modu_gecersiz_ve_eksik_anahtar(import_mod, isolate_ayarlar):
    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "yok-boyle"})
    assert import_mod._gpu_ayar_modu() == "auto"

    _ayar_yaz(isolate_ayarlar, {})
    assert import_mod._gpu_ayar_modu() == "auto"

    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "kapali"})
    assert import_mod._gpu_ayar_modu() == "kapali"

    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": 42})
    assert import_mod._gpu_ayar_modu() == "auto"


def test_gpu_ayar_modu_dosya_yok(import_mod, monkeypatch, tmp_path):
    monkeypatch.setattr(import_mod, "AYAR_DOSYASI", str(tmp_path / "olmayan.json"))
    assert import_mod._gpu_ayar_modu() == "auto"


def test_gpu_mod_ayarlar_onceligi(import_mod, isolate_ayarlar, monkeypatch, gpu_dosyalari):
    monkeypatch.delenv("LABMATE_GPU", raising=False)

    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "acik"})
    assert import_mod._gpu_modunu_belirle() == ("acik", False)

    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "kapali"})
    assert import_mod._gpu_modunu_belirle() == ("kapali", False)


def test_gpu_mod_crash_marker_kapaliya_dusurur(
    import_mod, isolate_ayarlar, monkeypatch, gpu_dosyalari
):
    marker, fallback = gpu_dosyalari
    monkeypatch.delenv("LABMATE_GPU", raising=False)
    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "auto"})
    _dosya_yaz(marker, "mod=auto pid=1")

    mod, dusme = import_mod._gpu_modunu_belirle()

    assert (mod, dusme) == ("kapali", True)
    assert os.path.exists(marker) is False
    assert os.path.exists(fallback) is True
    assert float(_dosya_oku(fallback)) > time.time()


def test_gpu_mod_cooldown_kapali_tutar(
    import_mod, isolate_ayarlar, monkeypatch, gpu_dosyalari
):
    marker, fallback = gpu_dosyalari
    monkeypatch.delenv("LABMATE_GPU", raising=False)
    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "auto"})

    _dosya_yaz(fallback, str(time.time() + 3600))
    assert import_mod._gpu_modunu_belirle() == ("kapali", False)
    assert os.path.exists(fallback) is True

    _dosya_yaz(fallback, str(time.time() - 3600))
    assert import_mod._gpu_modunu_belirle() == ("auto", False)


def test_gpu_mod_auto_dusmesi(import_mod, isolate_ayarlar, monkeypatch, gpu_dosyalari):
    monkeypatch.delenv("LABMATE_GPU", raising=False)
    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "auto"})

    assert import_mod._gpu_modunu_belirle() == ("auto", False)


def test_wayland_oturumu_mu_algilama(import_mod, monkeypatch):
    monkeypatch.setattr(import_mod, "IS_LINUX", True)
    assert import_mod._wayland_oturumu_mu() is False

    monkeypatch.setenv("WAYLAND_DISPLAY", "wayland-1")
    assert import_mod._wayland_oturumu_mu() is True
    monkeypatch.delenv("WAYLAND_DISPLAY", raising=False)

    monkeypatch.setenv("XDG_SESSION_TYPE", "wayland")
    assert import_mod._wayland_oturumu_mu() is True
    monkeypatch.delenv("XDG_SESSION_TYPE", raising=False)

    monkeypatch.setenv("QT_QPA_PLATFORM", "wayland")
    assert import_mod._wayland_oturumu_mu() is True
    monkeypatch.delenv("QT_QPA_PLATFORM", raising=False)

    assert import_mod._wayland_oturumu_mu() is False


def test_wayland_aktifken_auto_ve_acik_kapaliya_duser(
    import_mod, isolate_ayarlar, monkeypatch, gpu_dosyalari
):
    monkeypatch.setattr(import_mod, "IS_LINUX", True)
    monkeypatch.delenv("LABMATE_GPU", raising=False)
    monkeypatch.setenv("WAYLAND_DISPLAY", "wayland-1")

    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "auto"})
    assert import_mod._gpu_modunu_belirle() == ("kapali", False)

    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "acik"})
    assert import_mod._gpu_modunu_belirle() == ("kapali", False)


def test_wayland_aktifken_labmate_gpu_env_onceligini_korur(
    import_mod, isolate_ayarlar, monkeypatch, gpu_dosyalari
):
    monkeypatch.setattr(import_mod, "IS_LINUX", True)
    monkeypatch.setenv("WAYLAND_DISPLAY", "wayland-1")
    monkeypatch.setenv("LABMATE_GPU", "1")
    _ayar_yaz(isolate_ayarlar, {"gpu_hizlandirma": "kapali"})

    assert import_mod._gpu_modunu_belirle() == ("acik", False)


# ═══════════════════════════════════════════════════════════════════════════
# 2) Bayraklar
# ═══════════════════════════════════════════════════════════════════════════
def test_gpu_bayrak_kapali_byte_esit(import_mod, monkeypatch):
    monkeypatch.delenv("QTWEBENGINE_CHROMIUM_FLAGS", raising=False)
    monkeypatch.delenv("QTWEBENGINE_DISABLE_GPU", raising=False)

    sonuc = import_mod._gpu_bayrak_uygula("kapali")

    if import_mod.IS_MAC:
        assert sonuc == ""
        return
    beklenen = "--disable-gpu --disable-gpu-compositing"
    if import_mod.IS_LINUX:
        beklenen += " --no-sandbox"
    assert sonuc == beklenen
    assert os.environ["QTWEBENGINE_CHROMIUM_FLAGS"] == beklenen
    assert os.environ["QTWEBENGINE_DISABLE_GPU"] == "1"
    assert sonuc.encode("utf-8") == beklenen.encode("utf-8")


@pytest.mark.skipif(sys.platform == "darwin", reason="Chromium GPU flags are Linux/Windows-specific")
def test_gpu_bayrak_acik_hizlandirma(import_mod, monkeypatch):
    monkeypatch.delenv("QTWEBENGINE_CHROMIUM_FLAGS", raising=False)
    monkeypatch.delenv("QTWEBENGINE_DISABLE_GPU", raising=False)

    sonuc = import_mod._gpu_bayrak_uygula("acik")
    tokenlar = sonuc.split()

    assert "--disable-gpu" not in tokenlar
    assert "--disable-gpu-compositing" not in tokenlar
    assert "--enable-gpu-rasterization" in tokenlar
    assert "--enable-zero-copy" in tokenlar
    assert "--ignore-gpu-blocklist" in tokenlar
    assert "--enable-native-gpu-memory-buffers" in tokenlar
    assert "--disable-low-res-tiling" in tokenlar
    if import_mod.IS_LINUX:
        assert "--no-sandbox" in tokenlar
    assert "QTWEBENGINE_DISABLE_GPU" not in os.environ


def test_gpu_bayrak_auto_acik_ile_ayni(import_mod, monkeypatch):
    monkeypatch.delenv("QTWEBENGINE_CHROMIUM_FLAGS", raising=False)
    monkeypatch.delenv("QTWEBENGINE_DISABLE_GPU", raising=False)

    auto = import_mod._gpu_bayrak_uygula("auto")
    monkeypatch.delenv("QTWEBENGINE_CHROMIUM_FLAGS", raising=False)
    acik = import_mod._gpu_bayrak_uygula("acik")

    assert auto == acik
    assert "--disable-gpu" not in auto.split()


@pytest.mark.skipif(sys.platform == "darwin", reason="Chromium GPU flags are Linux/Windows-specific")
def test_gpu_bayrak_idempotent_ve_mevcut_korunur(import_mod, monkeypatch):
    monkeypatch.setenv(
        "QTWEBENGINE_CHROMIUM_FLAGS",
        "--lang=tr --disable-gpu --disable-gpu-compositing --no-sandbox",
    )
    monkeypatch.delenv("QTWEBENGINE_DISABLE_GPU", raising=False)

    ilk = import_mod._gpu_bayrak_uygula("acik")
    ikinci = import_mod._gpu_bayrak_uygula("acik")

    assert ilk == ikinci
    assert os.environ["QTWEBENGINE_CHROMIUM_FLAGS"] == ikinci
    tokenlar = ikinci.split()
    assert len(tokenlar) == len(set(tokenlar))
    assert "--lang=tr" in tokenlar
    assert "--disable-gpu" not in tokenlar
    assert "--disable-gpu-compositing" not in tokenlar
    if import_mod.IS_LINUX:
        assert tokenlar.count("--no-sandbox") == 1
    for bayrak in (
        "--enable-gpu-rasterization",
        "--enable-zero-copy",
        "--ignore-gpu-blocklist",
        "--enable-native-gpu-memory-buffers",
        "--disable-low-res-tiling",
    ):
        assert tokenlar.count(bayrak) == 1, bayrak


@pytest.mark.skipif(sys.platform == "darwin", reason="Chromium GPU flags are Linux/Windows-specific")
def test_gpu_bayrak_kapali_sonrasi_acik_disable_gpu_temizler(import_mod, monkeypatch):
    monkeypatch.setenv(
        "QTWEBENGINE_CHROMIUM_FLAGS",
        "--disable-gpu --disable-gpu-compositing --no-sandbox",
    )
    monkeypatch.delenv("QTWEBENGINE_DISABLE_GPU", raising=False)

    sonuc = import_mod._gpu_bayrak_uygula("acik")
    tokenlar = sonuc.split()

    assert "--disable-gpu" not in tokenlar
    assert "--disable-gpu-compositing" not in tokenlar
    assert "--no-sandbox" in tokenlar
    assert "--enable-gpu-rasterization" in tokenlar


# ═══════════════════════════════════════════════════════════════════════════
# 3) gpu_hizlandirma slotu
# ═══════════════════════════════════════════════════════════════════════════
def _gpu_backend(app_module, mock_main_window):
    return app_module.WebBackend(mock_main_window)


def test_gpu_hizlandirma_bos_string_okur(app_module, mock_main_window, isolate_ayarlar):
    backend = _gpu_backend(app_module, mock_main_window)

    assert backend.gpu_hizlandirma("") == "auto"

    mock_main_window.ayarlar["gpu_hizlandirma"] = "kapali"
    assert backend.gpu_hizlandirma("") == "kapali"
    assert backend.gpu_hizlandirma("   ") == "kapali"


def test_gpu_hizlandirma_gecerli_deger_yazar(app_module, mock_main_window, isolate_ayarlar):
    import json

    backend = _gpu_backend(app_module, mock_main_window)

    assert backend.gpu_hizlandirma("kapali") == "kapali"
    assert mock_main_window.ayarlar["gpu_hizlandirma"] == "kapali"
    with open(isolate_ayarlar, encoding="utf-8") as f:
        assert json.load(f)["gpu_hizlandirma"] == "kapali"
    assert any("Donanım hızlandırma" in str(c) for c in mock_main_window.log_ekle.call_args_list)

    assert backend.gpu_hizlandirma("acik") == "acik"
    with open(isolate_ayarlar, encoding="utf-8") as f:
        assert json.load(f)["gpu_hizlandirma"] == "acik"


def test_gpu_hizlandirma_gecersiz_deger_auto_yazar(app_module, mock_main_window, isolate_ayarlar):
    import json

    backend = _gpu_backend(app_module, mock_main_window)
    mock_main_window.ayarlar["gpu_hizlandirma"] = "acik"

    sonuc = backend.gpu_hizlandirma("yok-boyle")

    assert sonuc == "auto"
    assert mock_main_window.ayarlar["gpu_hizlandirma"] == "auto"
    with open(isolate_ayarlar, encoding="utf-8") as f:
        assert json.load(f)["gpu_hizlandirma"] == "auto"


def test_gpu_hizlandirma_kayitli_gecersiz_deger_auto_okur(app_module, mock_main_window):
    backend = _gpu_backend(app_module, mock_main_window)
    mock_main_window.ayarlar["gpu_hizlandirma"] = "bozuk"

    assert backend.gpu_hizlandirma("") == "auto"


def test_gpu_hizlandirma_esit_deger_dosyaya_yazmaz(app_module, mock_main_window, isolate_ayarlar):
    import json

    with open(isolate_ayarlar, "w", encoding="utf-8") as f:
        json.dump({"gpu_hizlandirma": "auto", "isaret": "ilk"}, f)

    mock_main_window.ayarlar["gpu_hizlandirma"] = "auto"
    backend = _gpu_backend(app_module, mock_main_window)
    once = (os.stat(isolate_ayarlar).st_ino, os.stat(isolate_ayarlar).st_mtime_ns)

    sonuc = backend.gpu_hizlandirma("auto")

    assert sonuc == "auto"
    sonra = (os.stat(isolate_ayarlar).st_ino, os.stat(isolate_ayarlar).st_mtime_ns)
    assert once == sonra
    with open(isolate_ayarlar, encoding="utf-8") as f:
        assert json.load(f) == {"gpu_hizlandirma": "auto", "isaret": "ilk"}

    assert backend.gpu_hizlandirma("kapali") == "kapali"
    son2 = (os.stat(isolate_ayarlar).st_ino, os.stat(isolate_ayarlar).st_mtime_ns)
    assert son2 != once
    with open(isolate_ayarlar, encoding="utf-8") as f:
        veri = json.load(f)
    assert veri["gpu_hizlandirma"] == "kapali"
    assert veri == mock_main_window.ayarlar
    assert "isaret" not in veri


# ═══════════════════════════════════════════════════════════════════════════
# 4) marker + sinyal
# ═══════════════════════════════════════════════════════════════════════════
def test_gpu_marker_yaz_kapali_yazmaz(import_mod, monkeypatch, gpu_dosyalari):
    marker, fallback = gpu_dosyalari
    monkeypatch.setattr(import_mod, "GPU_MOD", "kapali")

    import_mod.gpu_marker_yaz()

    assert os.path.exists(marker) is False


def test_gpu_marker_yaz_acik_yazar(import_mod, monkeypatch, gpu_dosyalari):
    if import_mod.IS_MAC:
        pytest.skip("macOS'ta iz tutulmaz")
    marker, fallback = gpu_dosyalari
    monkeypatch.setattr(import_mod, "GPU_MOD", "acik")

    import_mod.gpu_marker_yaz()

    assert os.path.isfile(marker)
    icerik = _dosya_oku(marker)
    assert icerik.startswith("mod=acik")
    assert str(os.getpid()) in icerik


def test_gpu_temiz_cikis_marker_siler(import_mod, monkeypatch, gpu_dosyalari):
    marker, fallback = gpu_dosyalari
    monkeypatch.setattr(import_mod, "GPU_MOD", "acik")
    _dosya_yaz(marker, "mod=acik")
    _dosya_yaz(fallback, str(time.time() + 999))

    import_mod.gpu_temiz_cikis()

    assert os.path.exists(marker) is False
    assert os.path.exists(fallback) is False


def test_gpu_temiz_cikis_kapalida_fallback_korur(import_mod, monkeypatch, gpu_dosyalari):
    marker, fallback = gpu_dosyalari
    monkeypatch.setattr(import_mod, "GPU_MOD", "kapali")
    _dosya_yaz(marker, "mod=kapali")
    _dosya_yaz(fallback, str(time.time() + 999))

    import_mod.gpu_temiz_cikis()

    assert os.path.exists(marker) is False
    assert os.path.exists(fallback) is True


def test_gpu_temiz_cikis_yokken_sessiz(import_mod, monkeypatch, gpu_dosyalari):
    monkeypatch.setattr(import_mod, "GPU_MOD", "acik")

    import_mod.gpu_temiz_cikis()


def test_gpu_sinyal_kapan_idempotent_ve_sinyali_iletir(import_mod, monkeypatch, gpu_dosyalari):
    marker, fallback = gpu_dosyalari
    monkeypatch.setattr(import_mod, "GPU_MOD", "acik")
    monkeypatch.setitem(import_mod._GPU_SINYAL, "kapandi", False)
    _dosya_yaz(marker, "mod=acik")

    oldOldur = []
    sinyalKayit = []
    monkeypatch.setattr(os, "kill", lambda pid, sig: oldOldur.append((pid, sig)))
    monkeypatch.setattr(signal, "signal", lambda sig, handler: sinyalKayit.append((sig, handler)))

    import_mod.gpu_sinyal_kapan(signal.SIGTERM)
    import_mod.gpu_sinyal_kapan(signal.SIGTERM)

    assert len(oldOldur) == 1
    assert oldOldur[0][0] == os.getpid()
    assert oldOldur[0][1] == int(signal.SIGTERM)
    assert len(sinyalKayit) == 1
    assert sinyalKayit[0][0] == int(signal.SIGTERM)
    assert sinyalKayit[0][1] == signal.SIG_DFL
    assert os.path.exists(marker) is False
    assert import_mod._GPU_SINYAL["kapandi"] is True


def test_gpu_sinyal_kapan_bozuk_sinyal_degeri(import_mod, monkeypatch, gpu_dosyalari):
    monkeypatch.setattr(import_mod, "GPU_MOD", "acik")
    monkeypatch.setitem(import_mod._GPU_SINYAL, "kapandi", False)
    oldOldur = []
    sinyalKayit = []
    monkeypatch.setattr(os, "kill", lambda pid, sig: oldOldur.append((pid, sig)))
    monkeypatch.setattr(signal, "signal", lambda sig, handler: sinyalKayit.append((sig, handler)))

    import_mod.gpu_sinyal_kapan("bozuk-deger")

    assert len(oldOldur) == 1
    assert oldOldur[0][1] == int(signal.SIGTERM)
    assert import_mod._GPU_SINYAL["kapandi"] is True


def test_gpu_sinyal_kapan_ikinci_cagriya_girmez(import_mod, monkeypatch):
    monkeypatch.setitem(import_mod._GPU_SINYAL, "kapandi", True)
    oldOldur = []
    monkeypatch.setattr(os, "kill", lambda pid, sig: oldOldur.append((pid, sig)))
    monkeypatch.setattr(signal, "signal", lambda sig, handler: oldOldur.append("sinyal"))

    import_mod.gpu_sinyal_kapan(signal.SIGTERM)

    assert oldOldur == []


def test_gpu_sinyal_kur_idempotent(import_mod, monkeypatch):
    monkeypatch.setitem(import_mod._GPU_SINYAL, "kuruldu", False)
    monkeypatch.setitem(import_mod._GPU_SINYAL, "kapandi", False)
    kayit = []
    monkeypatch.setattr(signal, "signal", lambda sig, handler: kayit.append((sig, handler)))

    import_mod.gpu_sinyal_kur()
    birinci = len(kayit)
    import_mod.gpu_sinyal_kur()

    if import_mod.IS_WINDOWS:
        assert birinci == 0
    else:
        assert birinci >= 1
        assert all(h is import_mod.gpu_sinyal_kapan for _, h in kayit)
        assert import_mod._GPU_SINYAL["kuruldu"] is True
    assert len(kayit) == birinci


# ═══════════════════════════════════════════════════════════════════════════
# 5) gpu_wakeup (core/window.py)
# ═══════════════════════════════════════════════════════════════════════════
def _cw():
    import core.window as cw

    return cw


def _wakeup_temizle():
    signal.set_wakeup_fd(-1)


@pytest.mark.skipif(sys.platform == "win32", reason="POSIX signal wakeup fd behavior")
def test_gpu_wakeup_kur_ve_kaldir():
    cw = _cw()
    _wakeup_temizle()
    try:
        try:
            cw.gpu_wakeup_kur()
            hata = None
        except Exception as e:
            hata = e
        assert hata is None, hata
        assert cw._GPU_WAKEUP["kuruldu"] is True
        assert cw._GPU_WAKEUP["notifier"] is not None
        assert cw._GPU_WAKEUP["okuma"] >= 0
        assert cw._GPU_WAKEUP["yazma"] >= 0

        kurulu = signal.set_wakeup_fd(-1)
        assert kurulu != -1
        assert kurulu == cw._GPU_WAKEUP["yazma"]
        signal.set_wakeup_fd(kurulu)

        cw.gpu_wakeup_kaldir()

        assert signal.set_wakeup_fd(-1) == -1
        assert cw._GPU_WAKEUP["notifier"] is None
        assert cw._GPU_WAKEUP["kuruldu"] is False
        assert cw._GPU_WAKEUP["okuma"] == -1
        assert cw._GPU_WAKEUP["yazma"] == -1
        with pytest.raises(OSError):
            os.fstat(-1)
    finally:
        cw.gpu_wakeup_kaldir()
        _wakeup_temizle()


def test_gpu_wakeup_kaldir_baslamamisken_no_op(monkeypatch):
    cw = _cw()
    for anahtar, deger in (
        ("okuma", -1),
        ("yazma", -1),
        ("onceki", -1),
        ("notifier", None),
        ("kuruldu", False),
    ):
        monkeypatch.setitem(cw._GPU_WAKEUP, anahtar, deger)

    cw.gpu_wakeup_kaldir()

    assert cw._GPU_WAKEUP["notifier"] is None
    assert cw._GPU_WAKEUP["kuruldu"] is False
    assert cw._GPU_WAKEUP["okuma"] == -1
    assert cw._GPU_WAKEUP["yazma"] == -1


def test_gpu_wakeup_windows_no_op(monkeypatch):
    cw = _cw()
    monkeypatch.setattr(cw, "IS_WINDOWS", True)
    for anahtar, deger in (
        ("okuma", -1),
        ("yazma", -1),
        ("onceki", -1),
        ("notifier", None),
        ("kuruldu", False),
    ):
        monkeypatch.setitem(cw._GPU_WAKEUP, anahtar, deger)
    _wakeup_temizle()

    try:
        cw.gpu_wakeup_kur()
    finally:
        pass

    assert cw._GPU_WAKEUP["kuruldu"] is False
    assert cw._GPU_WAKEUP["notifier"] is None
    assert cw._GPU_WAKEUP["okuma"] == -1
    assert cw._GPU_WAKEUP["yazma"] == -1
    assert signal.set_wakeup_fd(-1) == -1


@pytest.mark.skipif(sys.platform == "win32", reason="POSIX signal wakeup fd behavior")
def test_gpu_wakeup_ikinci_cagri_no_op():
    cw = _cw()
    _wakeup_temizle()
    try:
        cw.gpu_wakeup_kur()
        ilk_okuma = cw._GPU_WAKEUP["okuma"]
        ilk_yazma = cw._GPU_WAKEUP["yazma"]
        ilk_notifier = cw._GPU_WAKEUP["notifier"]

        cw.gpu_wakeup_kur()

        assert cw._GPU_WAKEUP["okuma"] == ilk_okuma
        assert cw._GPU_WAKEUP["yazma"] == ilk_yazma
        assert cw._GPU_WAKEUP["notifier"] is ilk_notifier
        assert cw._GPU_WAKEUP["kuruldu"] is True
    finally:
        cw.gpu_wakeup_kaldir()
        _wakeup_temizle()
