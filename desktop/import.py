# -*- coding: utf-8 -*-
"""LabMate V0.9 ortak import / sabit / lazy yardimci modulu.

Bu dosya "import" oldugu icin dogrudan `from import import ...` yazilamaz;
`importlib.import_module("import")` ile yuklenir. Icerik: ust seviye
importlar, platform bayraklari, lazy paket kontrolu, sistem/yol sabitleri,
guvenlik yardimcilari, ayar ve yerel proje deposu fonksiyonlari.
Qt katmanina dokunan (QApplication gerektiren) yan etki icermez.
"""
import os, sys, time

# PyInstaller frozen bayragi — veri dosyasi yolu ve pip kurulumu icin erken okunur
FROZEN = bool(getattr(sys, "frozen", False))

# ── SSL sertifika yolu (PyInstaller build için gerekli) ──
try:
    import certifi; os.environ['SSL_CERT_FILE'] = certifi.where()
except ImportError:
    import ssl; _ca = getattr(ssl, 'get_default_verify_paths', lambda: type('', (), {'cafile': None})())()
    if _ca.cafile: os.environ['SSL_CERT_FILE'] = _ca.cafile
_CURRENT_DIR = os.path.dirname(os.path.abspath(__file__))
_PARENT_DIR = os.path.dirname(_CURRENT_DIR)
if _CURRENT_DIR not in sys.path:
    sys.path.insert(0, _CURRENT_DIR)
if _PARENT_DIR not in sys.path:
    sys.path.insert(1, _PARENT_DIR)

# ── Esnek arama eşleştirici (salt stdlib, Qt yan etkisi yok) ──
# Tüm arama kutulari tek eslestirme motorunu kullanir: buyuk/kucuk harf,
# Turkce karakter ve kelime sirasi bagimsiz eslesme.
from search_matcher import esnek_eslesir_mi, normalize_search_text  # noqa: E402

# ════════════════════════════════════════════════════════════════════════════
#  SİSTEM SABİTLERİ
#  Qt import'undan ÖNCE tanımlanır: GPU katmanı ayarlar.json'u (AYAR_DOSYASI)
#  ve crash-marker kökünü (BASE_DIR) erken okumak zorunda.
# ════════════════════════════════════════════════════════════════════════════
APP_NAME    = "LabMate"
APP_VERSION = "V0.9"
DEV_NAME    = "Bertan Yurteri"
DEV_MAIL    = "https://github.com/Bertan-Y/LabMate/issues"

# Frozen'da __file__ PyInstaller PYZ icindedir; veri dosyalari orada DEGIL.
# onedir/COLLECT'te veriler exe yanina duser (_MEIPASS = exe dizini).
APP_PATH = (
    (getattr(sys, "_MEIPASS", None) or os.path.dirname(sys.executable))
    if FROZEN
    else os.path.dirname(os.path.abspath(__file__))
)
HOME      = os.path.expanduser("~")
if os.name == "nt":
    _appdata = os.getenv("APPDATA") or os.path.join(HOME, "AppData", "Roaming")
    BASE_DIR = os.path.join(_appdata, APP_NAME)
else:
    BASE_DIR = os.path.join(HOME, ".local", "share", APP_NAME)

PROJECTS_DIR    = os.path.join(BASE_DIR, "projects")
MODEL_CACHE_DIR = os.path.join(BASE_DIR, "whisper_model")
TABLE_DIR       = os.path.join(BASE_DIR, "tables")
UPLOADS_DIR     = os.path.join(BASE_DIR, "uploads")
AYAR_DOSYASI    = os.path.join(BASE_DIR, "ayarlar.json")
TOKEN_FILE      = os.path.join(BASE_DIR, "token.json")
# PyInstaller bundle icin alternatif yollar da kontrol et
_possible_creds = [
    os.path.join(APP_PATH, "credentials.json"),
    os.path.join(os.path.dirname(APP_PATH), "credentials.json"),
]
CREDENTIALS_FILE = next((p for p in _possible_creds if os.path.exists(p)), _possible_creds[0])

# Ayarlar icin BASE_DIR erken lazim — sadece onu garantile
os.makedirs(BASE_DIR, exist_ok=True)

# ── Platform bayraklari ──────────────────────────────────────────────────────
IS_WINDOWS = sys.platform == "win32"
IS_LINUX   = sys.platform.startswith("linux")
IS_MAC     = sys.platform == "darwin"

if IS_LINUX:
    if os.environ.get("QT_QPA_PLATFORM") == "offscreen":
        os.environ.setdefault("QT_QUICK_BACKEND", "software")
    elif os.environ.get("WAYLAND_DISPLAY"):
        os.environ["QT_QPA_PLATFORM"] = "wayland"
    os.environ.setdefault("QTWEBENGINE_DISABLE_SANDBOX", "1")
    # Suppress style override warning if system is set to kvantum which PyQt doesn't ship with
    if os.environ.get("QT_STYLE_OVERRIDE") == "kvantum":
        del os.environ["QT_STYLE_OVERRIDE"]
    if os.environ.get("QT_QPA_PLATFORMTHEME") == "kvantum":
        del os.environ["QT_QPA_PLATFORMTHEME"]

# ════════════════════════════════════════════════════════════════════════════
#  KADEMELİ DONANIM HIZLANDIRMA KATMANI (GPU bayrakları + güvenli fallback)
#
#  Üç mod: "acik" | "kapali" | "auto" (varsayılan).
#  Kaynak önceliği:
#    1) LABMATE_GPU ortam değişkeni  (acil kaçış kapısı)
#    2) ayarlar.json -> "gpu_hizlandirma"
#    3) crash-marker / cooldown  → yalnız "auto" modunu "kapali"ya düşürür
#
#  Bayraklar Qt import'undan ve QWebEngineView oluşturulmadan ÖNCE yazılır;
#  hiçbir koşulda açılışı kilitlemez, "auto" sessizce düşer.
#  macOS: bayraklar hiçbir modda yazılmaz (bugünkü davranış korunur).
# ════════════════════════════════════════════════════════════════════════════
GPU_MODLER = ("acik", "kapali", "auto")
GPU_MARKER_DOSYA    = os.path.join(BASE_DIR, ".gpu_crash_marker")   # oturum crash izi
GPU_FALLBACK_DOSYA  = os.path.join(BASE_DIR, ".gpu_fallback_until") # cooldown bitişi (epoch)
GPU_FALLBACK_SURE   = 12 * 3600   # çökmeden sonra "auto" bu süre boyunca kapalı kalır

# "kapali" modda Chromium'a yazılan bayraklar (bugünkü davranış)
_GPU_KAPALI_BAYRAKLARI = ("--disable-gpu", "--disable-gpu-compositing")
# "acik"/"auto" modda eklenen hızlandırma bayrakları
_GPU_HIZ_BAYRAKLARI = (
    "--enable-gpu-rasterization",      # GPU ile raster (main-thread raster'i kapatır)
    "--enable-zero-copy",              # doku/çerçeve kopyasız aktarım
    "--ignore-gpu-blocklist",          # sürücü kara listesini yok say
    "--enable-native-gpu-memory-buffers",
    "--disable-low-res-tiling",        # düşük çözünürlüklü tiling yok → kaydırmada netlik
)


def _gpu_ayar_modu() -> str:
    """ayarlar.json -> gpu_hizlandirma anahtarı (yok/geçersizse 'auto')."""
    try:
        import json as _json
        with open(AYAR_DOSYASI, encoding="utf-8") as f:
            deger = (_json.load(f) or {}).get("gpu_hizlandirma", "auto")
    except Exception:
        return "auto"
    return deger if deger in GPU_MODLER else "auto"


def _gpu_crash_marker_var() -> bool:
    """Önceki oturumdan temiz çıkış yapılmadan kalan crash izi var mı?"""
    try:
        return os.path.exists(GPU_MARKER_DOSYA)
    except OSError:
        return False


def _gpu_fallback_bekliyor() -> bool:
    """Çökme sonrası cooldown süresi (auto modu kapalı tutar) dolmadı mı?"""
    try:
        with open(GPU_FALLBACK_DOSYA, encoding="utf-8") as f:
            return time.time() < float(f.read().strip())
    except Exception:
        return False


def _gpu_crash_isaretle():
    """Crash marker'ı tüket ve cooldown başlat (tek seferlik, kendini tekrarlamaz)."""
    try:
        os.remove(GPU_MARKER_DOSYA)
    except OSError:
        pass
    try:
        with open(GPU_FALLBACK_DOSYA, "w", encoding="utf-8") as f:
            f.write(str(time.time() + GPU_FALLBACK_SURE))
    except OSError:
        pass


def _wayland_oturumu_mu() -> bool:
    """Linux üzerinde aktif oturumun Wayland olup olmadığını döndürür."""
    if not IS_LINUX:
        return False
    if os.environ.get("WAYLAND_DISPLAY"):
        return True
    if (os.environ.get("XDG_SESSION_TYPE") or "").strip().casefold() == "wayland":
        return True
    if (os.environ.get("QT_QPA_PLATFORM") or "").strip().casefold().startswith("wayland"):
        return True
    return False


def _gpu_modunu_belirle():
    """(etkili_mod, dusme_gerceklesi) — kaynak önceliğiyle GPU modunu çözer."""
    # 1) Acil kaçış kapısı: LABMATE_GPU (ayarları ve marker'ı geçersiz kılar)
    ham = (os.environ.get("LABMATE_GPU") or "").strip().casefold()
    if ham in ("0", "kapali", "off", "false"):
        return "kapali", False
    if ham in ("1", "acik", "on", "true"):
        return "acik", False
    if ham and ham not in ("auto", "otomatik"):
        print(f"[GPU] LABMATE_GPU anlamsiz ({ham!r}) — 'auto' ile devam ediliyor.")
    # Wayland oturumunda Qt5 WebEngine GPU compositing boş ekran ürettiği için
    # LABMATE_GPU açıkça verilmemişse güvenli yazılım moduna ("kapali") düş.
    if _wayland_oturumu_mu():
        return "kapali", False
    # 2) ayarlar.json
    mod = _gpu_ayar_modu()
    if mod != "auto":
        return mod, False
    # 3) Crash-marker: önceki "auto" oturumu temiz kapanmadan çıkmış
    if _gpu_crash_marker_var():
        _gpu_crash_isaretle()
        return "kapali", True
    #    Cooldown: yakın zamanda düşülmüştür → sessiz kal (marker'ı her açılışta
    #    uzatmak "auto"yu kalıcı olarak kapatırdı).
    if _gpu_fallback_bekliyor():
        return "kapali", False
    return "auto", False


def _gpu_bayrak_uygula(mod: str) -> str:
    """Seçilen moda göre QtWebEngine ortam değişkenlerini yazar; etkili bayrak string'ini döndürür."""
    # macOS: QtWebEngine'e bugün hiç bayrak yazılmıyor → üç mod da boş geçer
    # (auto/acik/kapali aynı davranış — legacy ile uyum).
    if IS_MAC:
        return ""

    if mod == "kapali":
        # Bugünkü davranış aynen korunur (önceden set edilen bayraklar ezilir).
        bayrak = list(_GPU_KAPALI_BAYRAKLARI)
        if IS_LINUX:
            bayrak.append("--no-sandbox")   # konteyner/VM güvenliği
        os.environ["QTWEBENGINE_DISABLE_GPU"] = "1"
        os.environ["QTWEBENGINE_CHROMIUM_FLAGS"] = " ".join(bayrak)
        return " ".join(bayrak)

    # acik / auto: QTWEBENGINE_DISABLE_GPU ayarlanmaz. Önceden mevcut bayraklar
    # korunur, yalnız --disable-gpu ailesi temizlenir, hızlandırma bayrakları eklenir.
    mevcut = [b for b in (os.environ.get("QTWEBENGINE_CHROMIUM_FLAGS") or "").split()
              if b not in _GPU_KAPALI_BAYRAKLARI]
    for b in _GPU_HIZ_BAYRAKLARI:
        if b not in mevcut:
            mevcut.append(b)
    if IS_LINUX and "--no-sandbox" not in mevcut:
        mevcut.append("--no-sandbox")
    etkili = " ".join(mevcut)
    os.environ["QTWEBENGINE_CHROMIUM_FLAGS"] = etkili
    return etkili


def gpu_marker_yaz():
    """GPU modu aktifken açılışta crash-marker yazar (temiz çıkışta silinir).

    macOS'ta bayraklar hiçbir modda değişmediği için iz tutulmaz.
    """
    if GPU_MOD == "kapali" or IS_MAC:
        return                      # kararlı modda / macOS'ta iz gerekmez
    try:
        with open(GPU_MARKER_DOSYA, "w", encoding="utf-8") as f:
            f.write(f"mod={GPU_MOD} pid={os.getpid()}")
    except OSError:
        pass                        # yazılamadıysa açılış asla engellenmez


def gpu_temiz_cikis():
    """Temiz çıkışta crash-marker'ı siler; GPU modunda koruma durumunu da sıfırlar."""
    try:
        os.remove(GPU_MARKER_DOSYA)
    except OSError:
        pass
    if GPU_MOD != "kapali":
        # GPU ile başarılı oturum → koruma (cooldown) artık gereksiz
        try:
            os.remove(GPU_FALLBACK_DOSYA)
        except OSError:
            pass


_GPU_SINYAL = {"kuruldu": False, "kapandi": False}


def gpu_sinyal_kapan(signum=None, _frame=None):
    """Ortak, idempotent kapanış: marker temizle + sinyali varsayılana al + yeniden ilet."""
    if _GPU_SINYAL["kapandi"]:
        return
    _GPU_SINYAL["kapandi"] = True
    import signal

    if signum is None:
        signum = getattr(signal, "SIGTERM", 15)
    try:
        signum = int(signum)
    except Exception:
        signum = int(getattr(signal, "SIGTERM", 15))
    gpu_temiz_cikis()
    try:
        signal.signal(signum, signal.SIG_DFL)
        os.kill(os.getpid(), signum)
    except Exception:
        try:
            os._exit(128 + signum)
        except Exception:
            os._exit(1)


def gpu_sinyal_kur():
    """SIGTERM/SIGHUP/SIGINT ile ölümlerde de marker'ı temizler (yanlış fallback önlemi).

    Çıkış/kapatma sinyali crash sayılmamalı; yoksa her kapanış "auto"yu
    12 saat kapalıya düşürürdü.
    """
    if IS_WINDOWS or _GPU_SINYAL["kuruldu"]:
        return
    _GPU_SINYAL["kuruldu"] = True
    import atexit
    import signal

    try:
        atexit.register(gpu_temiz_cikis)
    except Exception:
        pass
    for _ad in ("SIGTERM", "SIGHUP", "SIGINT"):
        _s = getattr(signal, _ad, None)
        if _s is None:
            continue
        try:
            signal.signal(_s, gpu_sinyal_kapan)
        except Exception:
            pass


# Önceki kod sürümünden kalan sahte crash/cooldown dosyalarını tek seferlik temizle
try:
    _kod_mtime = os.stat(__file__).st_mtime
    for _eski_gpu_dosya in (GPU_MARKER_DOSYA, GPU_FALLBACK_DOSYA):
        if os.path.exists(_eski_gpu_dosya) and os.stat(_eski_gpu_dosya).st_mtime < _kod_mtime:
            os.remove(_eski_gpu_dosya)
except OSError:
    pass

# Etkili mod + bayraklar (Qt import'undan önce uygulanır)
GPU_MOD, GPU_FALLBACK = _gpu_modunu_belirle()
GPU_BAYRAKLAR = _gpu_bayrak_uygula(GPU_MOD)
print(f"[GPU] Mod={GPU_MOD}"
      + (" (onceki oturum cokmesi nedeniyle kararli moda dustu)" if GPU_FALLBACK else "")
      + f" | QTWEBENGINE_CHROMIUM_FLAGS={os.environ.get('QTWEBENGINE_CHROMIUM_FLAGS', '')!r}",
      flush=True)

import json, threading, uuid, wave, datetime, re, shutil, labmate_engine
from labmate_ui import ChatPanel
from assistant_ui import AssistantChatPanel
from zero_trust import LocalKeyringManager, AuditTrailLogger, CFR21_SignatureDialog
from export_tools import ProtocolGenerator, AbstractGenerator, LaTeXExporter
from ui_utils import sistem_bildirimi
from contextlib import contextmanager
from share import parse_share_join_code, ShareMixin, ShareSignals

# ── Windows UTF-8 ────────────────────────────────────────────────────────────
if sys.platform == "win32":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except Exception:
        pass

# ── Platform-uyumlu ikon yardımcısı ─────────────────────────────────────────
# Linux'ta emoji fontları genellikle eksik olduğundan, Qt emoji'yi kutu (□)
# olarak gösterir. Çözüm: Mac/Win'de emoji, Linux'ta sade ASCII ikon.
_ICONS = {
    # anahtar      : (emoji,    linux_guvenli)
    "folder_new"   : ("📁",    "+ Kls"),     # basit metin
    "folder_upload": ("📂",    "↑ Kls"),     # U+2191 — her fontta var
    "file_new"     : ("📄",    "+ Dos"),
    "table"        : ("📊",    "Tablo"),
    "rename"       : ("✏",     "~ Ad"),      # tilde = düzenle
    "move"         : ("⇄",     "→ Taşı"),    # U+2192 — her fontta var
    "delete"       : ("✖",     "× Sil"),     # U+00D7 Latin-1, her fontta var
    "log"          : ("☰",     "☰"),          # U+2630 — DejaVu'da var
    "help"         : ("?",     "?"),
    "settings"     : ("⚙",     "⚙"),          # U+2699 — DejaVu'da var
    "prj_root"     : ("▸",     "▸"),          # U+25B8 — her fontta var
    "subfolder"    : ("  ▸",   "  ▸"),
    "link"         : ("🔗",     "🔗"),
}

def _ico(key: str) -> str:
    """Platform'a göre emoji (Mac/Win) veya ASCII ikon (Linux) döndürür."""
    emoji, ascii_alt = _ICONS[key]
    return emoji if (IS_MAC or IS_WINDOWS) else ascii_alt

if IS_WINDOWS:
    _FONT_FAMILY = "'Segoe UI', 'Arial', sans-serif"
elif IS_MAC:
    _FONT_FAMILY = "'-apple-system', 'Helvetica Neue', 'Arial', sans-serif"
else:
    _FONT_FAMILY = "'Ubuntu', 'DejaVu Sans', 'Liberation Sans', 'Arial', sans-serif"

_CTYPES_OK = False
if IS_LINUX:
    try:
        from ctypes import CFUNCTYPE, c_char_p, c_int, cdll
        _CTYPES_OK = True
    except Exception:
        pass

os.environ["TQDM_FORCE_CLI"]              = "1"
os.environ["HF_HUB_DISABLE_SYMLINKS_WARNING"] = "1"

# ════════════════════════════════════════════════════════════════════════════
#  OPT-1: Lazy paket yukleyici — startup'ta PIP cagirmaz, sadece ihtiyac
#         aninda (ilk kullanim) devreye girer.
# ════════════════════════════════════════════════════════════════════════════
_installed_cache: set = set()
_PKG_RE = re.compile(r'^[A-Za-z0-9][A-Za-z0-9._\-]{1,63}$')  # güvenli paket adı

def _lazy_ensure(pkg: str, imp: str) -> bool:
    """Paketi kontrol et; yoksa arka planda kur. True: kullanilabilir."""
    if FROZEN or getattr(sys, "frozen", False):
        # Frozen'da sys.executable uygulama exesidir: `python -m pip` anlamsiz
        print(f"[BILGI] {pkg} pette paket yok (frozen mod) — pip kurulumu atlandi.")
        return False
    if not _PKG_RE.match(pkg):
        print(f"[GUVENLIK] Gecersiz paket adi reddedildi: {pkg!r}")
        return False
    if imp in _installed_cache:
        return True
    import importlib.util
    if importlib.util.find_spec(imp) is not None:
        _installed_cache.add(imp)
        return True
    # Yoksa arka planda kontrol et (yalnizca LABMATE_ALLOW_AUTO_PIP=1 aciksa kur)
    def _install_bg():
        if FROZEN or getattr(sys, "frozen", False) or os.environ.get("LABMATE_ALLOW_AUTO_PIP") != "1":
            print(
                f"[GUVENLIK] {pkg} paketi kurulu degil — otomatik pip kurulumu devre disi "
                f"(etkinlestirmek icin LABMATE_ALLOW_AUTO_PIP=1 ortam degiskeni gerekir)."
            )
            return
        import subprocess
        print(f"[BILGI] {pkg} kuruluyor (arka plan)...")
        try:
            subprocess.check_call(
                [sys.executable, "-m", "pip", "install", pkg],
                stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT
            )
            _installed_cache.add(imp)
            print(f"[BILGI] {pkg} kuruldu.")
        except Exception as e:
            print(f"[HATA] {pkg} kurulamadi: {e}")
    threading.Thread(target=_install_bg, daemon=True).start()
    return False

# ════════════════════════════════════════════════════════════════════════════
#  OPT-2: Agir kutuphaneler LAZY import edilir — modul yuklendiginde degil,
#         sadece ilk kullanim aninda import edilir.
# ════════════════════════════════════════════════════════════════════════════

# pyaudio — sadece ses kaydinde yuklenir
PYAUDIO_OK: bool | None = None   # None = henuz kontrol edilmedi

def _check_pyaudio() -> bool:
    global PYAUDIO_OK
    if PYAUDIO_OK is not None:
        return PYAUDIO_OK
    try:
        import pyaudio  # noqa: F401
        PYAUDIO_OK = True
    except ImportError:
        PYAUDIO_OK = False
    return PYAUDIO_OK

# faster-whisper — sadece WhisperManager.yukle() icerisinde import edilir
WHISPER_OK: bool | None = None

def _check_whisper() -> bool:
    global WHISPER_OK
    if WHISPER_OK is not None:
        return WHISPER_OK
    try:
        import faster_whisper  # noqa: F401
        WHISPER_OK = True
    except ImportError:
        WHISPER_OK = False
    return WHISPER_OK

ARGON2_OK: bool | None = None
def _check_argon2() -> bool:
    global ARGON2_OK
    if ARGON2_OK is not None:
        return ARGON2_OK
    try:
        import argon2  # noqa: F401
        ARGON2_OK = True
    except ImportError:
        ARGON2_OK = False
    return ARGON2_OK

# plyer — sadece bildirim gonderildiginde yuklenir (sistem_bildirimi)
# pandas — sadece CSV kaydedildiginde yuklenir (TabloOlusturucuDialog.accept)


# ── PyQt5 ────────────────────────────────────────────────────────────────────
from PyQt5.QtCore import QCoreApplication, Qt, QUrl, pyqtSlot, QObject, pyqtSignal
try:
    QCoreApplication.setAttribute(Qt.AA_ShareOpenGLContexts, True)
except Exception:
    pass
from PyQt5.QtWebEngineWidgets import QWebEngineView, QWebEnginePage, QWebEngineSettings
from PyQt5.QtWebChannel import QWebChannel

from PyQt5.QtWidgets import (
    QApplication, QMainWindow, QWidget, QVBoxLayout, QHBoxLayout, QFormLayout,
    QLabel, QPushButton, QFrame, QScrollArea, QLineEdit, QTextEdit,
    QListWidget, QListWidgetItem, QTreeWidget, QTreeWidgetItem, QDialog, QCheckBox,
    QComboBox, QFileDialog, QTabWidget, QInputDialog, QMessageBox,
    QStackedWidget, QAbstractItemView, QHeaderView, QProgressBar,
    QRadioButton, QSplitter, QGridLayout, QGraphicsOpacityEffect, QListView,
    QTableWidget, QTableWidgetItem, QSpinBox, QMenu
)
from PyQt5.QtCore import Qt, QThread, pyqtSignal, QTimer, QObject, QFileSystemWatcher, QRectF, QPropertyAnimation, QEasingCurve, pyqtProperty, QMetaObject, Q_ARG
from PyQt5.QtGui import QColor, QFont, QPainter, QPen, QPainterPath, QBrush, QPixmap
from PyQt5.QtWidgets import QStackedWidget


from PyQt5.QtWidgets import QDialog, QVBoxLayout, QHBoxLayout, QLabel, QPushButton, QGraphicsDropShadowEffect, QFrame
from PyQt5.QtCore import Qt, QSize
from PyQt5.QtGui import QColor, QFont, QIcon

# ══════════════════════════════════════════════════════════════════════════════
#  GÜVENLİK YARDIMLARI
# ══════════════════════════════════════════════════════════════════════════════
_NAME_UNSAFE = re.compile(r'[/\\\x00\r\n\t]|\.\.')  # path separator, null byte, ..

def _sanitize_name(name: str) -> str:
    """Klasör/dosya/proje adını güvenli hale getirir.
    Path separator, null byte ve '..' saldırılarını engeller."""
    if not name or not isinstance(name, str):
        return "isimsiz"
    name = _NAME_UNSAFE.sub("_", name)     # tehlikeli karakterleri _ ile değiştir
    name = name.strip(". \t")             # baş/sonu nokta ve boşluk
    name = name[:240]                       # max 240 karakter (Windows MAX_PATH için)
    return name or "isimsiz"

_BLOCKED_SENSITIVE_FILENAMES = frozenset({
    "credentials.json",
    "internal_credentials.json",
    "ayarlar.json",
    "token.json",
    "encryption.key",
    "encryption.key.pub",
})

def _safe_open(path: str, parent=None) -> bool:
    """Dosyayı açmadan önce güvenli yol doğrulaması yapar.
    Sistem dizinlerine ve hassas kullanıcı/uygulama yapılandırma dosyalarına erişimi reddeder."""
    if not path or not isinstance(path, str) or "\x00" in path:
        return False
    try:
        rp = os.path.realpath(os.path.normpath(path))
    except Exception:
        return False
    if not os.path.isfile(rp):
        if parent:
            print(f"[LabMate] Dosya diskte mevcut degil: {rp}", file=sys.stderr)
        return False

    real = os.path.normcase(rp)

    # Hassas dosya adları ve uygulama kimlik dosyaları engeli
    if os.path.basename(real).lower() in _BLOCKED_SENSITIVE_FILENAMES:
        if parent:
            print("[LabMate] Hassas yapilandirma/kimlik dosyalari acilamaz.", file=sys.stderr)
        return False
    for hassas_yol in (AYAR_DOSYASI, TOKEN_FILE, CREDENTIALS_FILE):
        if hassas_yol:
            try:
                if real == os.path.normcase(os.path.realpath(hassas_yol)):
                    if parent:
                        print("[LabMate] Hassas uygulama dosyalari acilamaz.", file=sys.stderr)
                    return False
            except Exception:
                pass

    # Sistem dizinlerine ve hassas kullanıcı dizinlerine erişim engeli
    home_dir = os.path.expanduser("~")
    user_sensitive_dirs = (
        os.path.join(home_dir, ".ssh"),
        os.path.join(home_dir, ".gnupg"),
        os.path.join(home_dir, ".aws"),
    )
    if IS_WINDOWS:
        sys_root = os.environ.get("SystemRoot") or "C:\\Windows"
        system_dirs = (sys_root, "C:\\Windows", "C:\\System32", os.path.join(sys_root, "System32"))
    else:
        system_dirs = ("/etc", "/proc", "/sys", "/dev", "/boot")

    for bd in system_dirs + user_sensitive_dirs:
        if not bd or not os.path.isabs(bd):
            continue
        try:
            b = os.path.normcase(os.path.realpath(os.path.normpath(bd))).rstrip(os.sep)
        except Exception:
            b = os.path.normcase(os.path.normpath(bd)).rstrip(os.sep)
        if not b:
            continue
        if real == b or real.startswith(b + os.sep):
            if parent:
                print("[LabMate] Sistem veya hassas kullanici dosyalari acilamaz.", file=sys.stderr)
            return False
    return True

def _secure_token_perms():
    """token.json ve credentials.json dosyalarına kısıtlı izin atar (Linux/Mac)."""
    if IS_WINDOWS:
        return
    for fp in [TOKEN_FILE, CREDENTIALS_FILE]:
        try:
            if os.path.exists(fp):
                os.chmod(fp, 0o600)
        except Exception:
            pass

# OPT-4: makedirs startup'ta degil, ilk ihtiyac aninda cagrilir.
#         _ensure_dirs() fonksiyonu bunu idempotent sekilde yapar.
#         (BASE_DIR için garanti makedirs, dosyanın başındaki sabitlerdedir.)
_dirs_ensured = False
def _ensure_dirs():
    global _dirs_ensured
    if _dirs_ensured:
        return
    for d in [BASE_DIR, PROJECTS_DIR, MODEL_CACHE_DIR, TABLE_DIR, UPLOADS_DIR]:
        os.makedirs(d, exist_ok=True)
    _dirs_ensured = True

ICONS_MAP = {
    "folder":"[Kls]","file":"[Dos]","pdf":"[PDF]","xls":"[XLS]","xlsx":"[XLSX]",
    "ods":"[ODS]","odt":"[ODT]",
    "csv":"[CSV]","doc":"[DOC]","py":"[PY]","txt":"[TXT]","png":"[PNG]","jpg":"[JPG]"
}

@contextmanager
def suppress_alsa():
    al = None
    c_h = None
    if IS_LINUX and _CTYPES_OK:
        try:
            EHF = CFUNCTYPE(None, c_char_p, c_int, c_char_p, c_int, c_char_p)
            c_h = EHF(lambda *a: None)
            try:    al = cdll.LoadLibrary("libasound.so.2")
            except Exception: al = cdll.LoadLibrary("libasound.so")
            al.snd_lib_error_set_handler(c_h)
        except Exception:
            al = None
    try:
        yield
    finally:
        if al is not None:
            try:
                al.snd_lib_error_set_handler(None)
            except Exception:
                pass

def ayarlari_yukle():
    defaults = {
        "drive_api_aktif": False, "siklik": "Anlık",
        "yedek_klasoru": "", "tema": "dark", "onboarding_done": False,
        "dosya_panel_modu": "agac",   # "agac" = dosya ağacı, "pencere" = açılır pencere
        "master_password_plain": "", # Android ile senkronizasyon için master şifre (Argon2id)
        # ── Darwin GGUF Quantization Parametreleri ───────────────────────
        "llm_n_gpu_layers": 0,       # GPU'ya devredilecek katman sayısı (0 = sadece CPU)
        "llm_n_ctx": 16384,          # Bağlam penceresi boyutu (token)
        "llm_n_threads": 0,          # CPU thread sayısı (0 = otomatik)
        "llm_n_batch": 512,          # Batch boyutu
        "llm_min_ram_mb": 512,       # Model yükleme için minimum boş RAM (MB)
        # ── RAG Otomatik Eğitim Kontrolü ──────────────────────────────────
        "rag_otomatik_egitim": False, # Darwin'in dosyalardan otomatik öğrenmesini aç/kapa
        # ── Donanım Hızlandırma (GPU) ─────────────────────────────────────
        # "auto" (önerilen) | "acik" (hızlı) | "kapali" (kararlı)
        # Değişiklik yeniden başlatma gerektirir; auto modu crash-marker ile
        # gerektiğinde kendiliğinden "kapali"ya düşer.
        "gpu_hizlandirma": "auto",
    }
    if not os.path.exists(AYAR_DOSYASI):
        return defaults
    try:
        with open(AYAR_DOSYASI, encoding="utf-8") as f:
            d = json.load(f)
        defaults.update(d)
        return defaults
    except Exception:
        return defaults

def ayarlari_kaydet(a):
    import tempfile as _tf
    if isinstance(a, dict):
        a.pop("master_password_plain", None)
    fd, tmp = _tf.mkstemp(dir=os.path.dirname(AYAR_DOSYASI), suffix='.tmp')
    try:
        with os.fdopen(fd, 'w', encoding='utf-8') as f:
            json.dump(a, f, ensure_ascii=False, indent=2)
        os.replace(tmp, AYAR_DOSYASI)
    except Exception:
        try: os.unlink(tmp)
        except Exception: pass
        raise

def _guvenli_proje_id(pid) -> bool:
    """Proje kimliğinin path traversal ('..', '/', '\\', ':') içermediğini doğrular."""
    if not pid or not isinstance(pid, str):
        return False
    temiz = pid.strip()
    if not temiz or temiz != pid or temiz in (".", "..") or ":" in temiz:
        return False
    if _NAME_UNSAFE.search(temiz):
        return False
    return os.path.basename(temiz) == temiz

def _proje_dosya_yolu(pid: str, ext: str = ".json") -> str:
    """PROJECTS_DIR altında doğrulanmış proje dosya yolunu döndürür."""
    if not _guvenli_proje_id(pid):
        raise ValueError(f"Gecersiz proje kimligi (path traversal engellendi): {pid!r}")
    proj_kok = os.path.normcase(os.path.realpath(PROJECTS_DIR))
    hedef = os.path.join(PROJECTS_DIR, f"LM_Project_{pid}{ext}")
    hedef_real = os.path.normcase(os.path.realpath(hedef))
    if os.path.commonpath([proj_kok, hedef_real]) != proj_kok or hedef_real == proj_kok:
        raise ValueError(f"Proje dosya yolu izinli dizin disinda: {pid!r}")
    return hedef

def yerel_projeleri_yukle():
    _ensure_dirs()
    ayarlar = ayarlari_yukle()
    pwd = ayarlar.get("master_password_plain", "")
    encryption_on = ayarlar.get("sifreleme_aktif", True)
    
    try:
        from encryption import EncryptionManager
        has_encryption = True
    except ImportError:
        has_encryption = False
    
    try:
        from zero_trust import LocalKeyringManager
        _keyring = LocalKeyringManager()
    except Exception:
        _keyring = None

    # ── Faz 5.5 madde 3: .json / .json.enc YARISI ──────────────────────────
    # pull duz .json yazar, _flush_local_saves PMK ile .enc yazar; ayni id icin
    # EN YENI mtime'li dosya kazanir (listdir sirasi degil). Once adaylar
    # toplanir, her pid icin mtime azalan siralanir, ilk basarili yukleme kazanir.
    candidates = {}  # pid -> [(mtime, filepath, is_enc, fn)]
    try:
        names = os.listdir(PROJECTS_DIR)
    except OSError:
        names = []
    for fn in names:
        is_plain = fn.startswith("LM_Project_") and fn.endswith(".json")
        is_enc = fn.startswith("LM_Project_") and fn.endswith(".json.enc")
        if not (is_plain or is_enc):
            continue
        pid = fn[len("LM_Project_"):-len(".json.enc" if is_enc else ".json")]
        if not _guvenli_proje_id(pid):
            continue
        filepath = os.path.join(PROJECTS_DIR, fn)
        try:
            mtime = os.path.getmtime(filepath)
        except OSError:
            continue
        candidates.setdefault(pid, []).append((mtime, filepath, is_enc, fn))

    projeler = {}
    for pid, items in candidates.items():
        items.sort(key=lambda t: t[0], reverse=True)  # en yeni önce
        for mtime, filepath, is_enc, fn in items:
            try:
                d = None
                if is_enc:
                    with open(filepath, "rb") as f:
                        raw_content = f.read()
                    if has_encryption and _keyring:
                        pmk = _keyring.get_pmk(pid)
                        if pmk:
                            decrypted = EncryptionManager.decrypt_data(pmk, raw_content)
                            d = json.loads(decrypted.decode("utf-8"))
                        else:
                            # (c) sessiz continue değil — log bırak
                            print(f"[UYARI] {fn}: PMK anahtari bulunamadi, dosya atlandi "
                                  f"(sonraki adaya bakilir).")
                            continue
                    else:
                        print(f"[UYARI] {fn}: sifreleme/PMK hazir degil, dosya atlandi.")
                        continue
                else:
                    with open(filepath, "r", encoding="utf-8") as f:
                        content = f.read().strip()
                    if content.startswith("{"):
                        d = json.loads(content)
                    elif content and has_encryption and pwd:
                        try:
                            decrypted_bytes = EncryptionManager.decrypt_with_password(content, pwd)
                            d = json.loads(decrypted_bytes.decode("utf-8"))
                        except Exception as e:
                            print(f"[UYARI] {fn}: sifre cozulemedi ({e}), dosya atlandi.")
                            continue
                    else:
                        print(f"[UYARI] {fn}: JSON okunamadi, dosya atlandi.")
                        continue
                if not d or not isinstance(d, dict):
                    continue

                if "id" not in d:
                    d["id"] = pid
                if "todo_list" not in d: d["todo_list"] = []
                if "drive_id" not in d: d["drive_id"] = ""
                if "shared_drive_folder_id" not in d: d["shared_drive_folder_id"] = ""
                if "permissions" not in d: d["permissions"] = []

                # ── Şema normalizasyonu (geriye dönük uyumlu defaultlar) ────
                # Eski/ yeni alan adı köprüleri: deneyler <-> experiments
                d.setdefault("deneyler", d.get("experiments") or [])
                d.setdefault("experiments", d.get("deneyler") or [])

                # deneyler[i] alan defaultları — liste varsa O(n) tek geçiş
                deneyler = d.get("deneyler")
                if isinstance(deneyler, list):
                    for deney in deneyler:
                        if not isinstance(deney, dict):
                            continue
                        deney.setdefault("sorumlu", "")
                        deney.setdefault("sapmalar", [])

                # todo_list[i] alan defaultları — liste varsa O(n) tek geçiş
                # (her todo için alan defaultu yükleme anında zorunlu değil;
                #  yalnızca eksikse tamamlanır, mevcut değerler korunur)
                todos = d.get("todo_list")
                if isinstance(todos, list):
                    for todo in todos:
                        if not isinstance(todo, dict):
                            continue
                        todo.setdefault(
                            "task_status",
                            "DONE" if todo.get("completed") else "PLANNED",
                        )
                        todo.setdefault("plan_date", todo.get("due_date") or "")
                        todo.setdefault("experiment_id", "")
                        todo.setdefault("created_by", "")
                        todo.setdefault("postpone_request", None)

                # ── Çözelti alanları: prosedür malzemeleri defaultları ──────
                # (derisim_birimi/hazirlama_hacmi_ml/mol_agirligi — hafif O(n),
                #  yalnız prosedür listeleri varsa tek geçiş)
                def _malzeme_normalize(pros_liste):
                    if not isinstance(pros_liste, list):
                        return
                    for pros in pros_liste:
                        if not isinstance(pros, dict):
                            continue
                        malz = pros.get("malzemeler")
                        if not isinstance(malz, list):
                            continue
                        for m in malz:
                            if not isinstance(m, dict):
                                continue
                            m.setdefault("derisim_birimi", "")
                            m.setdefault("hazirlama_hacmi_ml", None)
                            m.setdefault("mol_agirligi", None)

                _malzeme_normalize(d.get("prosedur_listesi"))
                _malzeme_normalize(d.get("procedures"))
                if isinstance(deneyler, list):
                    for deney in deneyler:
                        if isinstance(deney, dict):
                            _malzeme_normalize(deney.get("prosedur_listesi"))

                projeler[d["id"]] = d
                break  # bu pid icin en yeni basarili dosya kazandi
            except Exception as e:
                print(f"[HATA] {fn} yuklenemedi: {e}")
    return projeler

def proje_yerel_kaydet(p):
    _ensure_dirs()
    ayarlar = ayarlari_yukle()
    pwd = ayarlar.get("master_password_plain", "")
    encryption_on = ayarlar.get("sifreleme_aktif", True)
    
    try:
        from encryption import EncryptionManager
        has_encryption = True
    except ImportError:
        has_encryption = False
    
    pid = str(p.get("id", "") or "").strip()
    if not _guvenli_proje_id(pid):
        pid = _sanitize_name(pid)
        if not _guvenli_proje_id(pid):
            raise ValueError("Gecersiz proje kimligi kaydedilemez.")
        p["id"] = pid
    json_str = json.dumps(p, ensure_ascii=False, indent=4)
    
    # Eski .enc dosyasini temizle
    old_enc = _proje_dosya_yolu(pid, ".json.enc")
    if os.path.exists(old_enc):
        try: os.remove(old_enc)
        except: pass
    
    if not encryption_on or not has_encryption:
        out_path = _proje_dosya_yolu(pid, ".json")
        with open(out_path, "w", encoding="utf-8") as f:
            f.write(json_str)
    elif pwd:
        out_content = EncryptionManager.encrypt_with_password(json_str.encode('utf-8'), pwd)
        out_path = _proje_dosya_yolu(pid, ".json")
        with open(out_path, "w", encoding="utf-8") as f:
            f.write(out_content)
    else:
        try:
            from zero_trust import LocalKeyringManager
            _keyring = LocalKeyringManager()
        except Exception:
            _keyring = None
        if _keyring:
            pmk = _keyring.get_pmk(pid)
            if not pmk:
                pmk = EncryptionManager.generate_pmk()
                _keyring.sync_pmk(pid, pmk)
            enc_data = EncryptionManager.encrypt_data(pmk, json_str.encode('utf-8'))
            enc_path = _proje_dosya_yolu(pid, ".json.enc")
            tmp_path = enc_path + ".tmp"
            with open(tmp_path, 'wb') as f:
                f.write(enc_data)
            os.replace(tmp_path, enc_path)
            old_json = _proje_dosya_yolu(pid, ".json")
            if os.path.exists(old_json):
                try: os.remove(old_json)
                except: pass
        else:
            out_path = _proje_dosya_yolu(pid, ".json")
            with open(out_path, "w", encoding="utf-8") as f:
                f.write(json_str)


__all__ = [
    "os", "sys", "json", "threading", "uuid", "wave", "datetime", "re",
    "shutil", "contextmanager",
    "FROZEN",
    "_CURRENT_DIR", "_PARENT_DIR",
    "labmate_engine", "ChatPanel", "AssistantChatPanel",
    "LocalKeyringManager", "AuditTrailLogger", "CFR21_SignatureDialog",
    "ProtocolGenerator", "AbstractGenerator", "LaTeXExporter",
    "sistem_bildirimi",
    "parse_share_join_code", "ShareMixin", "ShareSignals",
    "QWebEngineView", "QWebEnginePage", "QWebEngineSettings",
    "QWebChannel", "QUrl", "pyqtSlot", "QObject", "pyqtSignal",
    "QApplication", "QMainWindow", "QWidget", "QVBoxLayout", "QHBoxLayout",
    "QFormLayout", "QLabel", "QPushButton", "QFrame", "QScrollArea",
    "QLineEdit", "QTextEdit", "QListWidget", "QListWidgetItem",
    "QTreeWidget", "QTreeWidgetItem", "QDialog", "QCheckBox", "QComboBox",
    "QFileDialog", "QTabWidget", "QInputDialog", "QMessageBox",
    "QStackedWidget", "QAbstractItemView", "QHeaderView", "QProgressBar",
    "QRadioButton", "QSplitter", "QGridLayout", "QGraphicsOpacityEffect",
    "QListView", "QTableWidget", "QTableWidgetItem", "QSpinBox", "QMenu",
    "QGraphicsDropShadowEffect",
    "Qt", "QThread", "QTimer", "QFileSystemWatcher", "QRectF",
    "QPropertyAnimation", "QEasingCurve", "pyqtProperty", "QMetaObject",
    "Q_ARG", "QSize",
    "QColor", "QFont", "QPainter", "QPen", "QPainterPath", "QBrush",
    "QPixmap", "QIcon",
    "IS_WINDOWS", "IS_LINUX", "IS_MAC",
    "GPU_MODLER", "GPU_MOD", "GPU_FALLBACK", "GPU_BAYRAKLAR",
    "GPU_MARKER_DOSYA", "GPU_FALLBACK_DOSYA", "GPU_FALLBACK_SURE",
    "_wayland_oturumu_mu", "_gpu_ayar_modu", "_gpu_modunu_belirle", "_gpu_bayrak_uygula",
    "gpu_marker_yaz", "gpu_temiz_cikis", "gpu_sinyal_kur", "gpu_sinyal_kapan",
    "_ICONS", "_ico", "_FONT_FAMILY", "_CTYPES_OK",
    "_installed_cache", "_PKG_RE", "_lazy_ensure",
    "PYAUDIO_OK", "_check_pyaudio",
    "WHISPER_OK", "_check_whisper",
    "ARGON2_OK", "_check_argon2",
    "APP_NAME", "APP_VERSION", "DEV_NAME", "DEV_MAIL",
    "APP_PATH", "HOME", "BASE_DIR", "PROJECTS_DIR",
    "MODEL_CACHE_DIR", "TABLE_DIR", "UPLOADS_DIR",
    "AYAR_DOSYASI", "TOKEN_FILE", "CREDENTIALS_FILE",
    "_NAME_UNSAFE", "_sanitize_name", "_safe_open", "_secure_token_perms",
    "_dirs_ensured", "ICONS_MAP", "_ensure_dirs", "suppress_alsa",
    "ayarlari_yukle", "ayarlari_kaydet",
    "yerel_projeleri_yukle", "proje_yerel_kaydet",
    "esnek_eslesir_mi", "normalize_search_text",
]
