# -*- coding: utf-8 -*-
"""LabMate — WebChannel arka yuzu (core.backend_web).

ModernMessageBox / ModernInputDialog bekleme dongusu core.dialogs_common.PENDING_ALERTS
ortak dict'ini kullanir; WebBackend'deki alert_response / input_response slotlari da
ayni dict'e yazar.
"""
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})

import copy
import datetime
import threading
import math
import re
import subprocess
import sys
import tempfile
import time

# invokeMethod/Q_ARG için açık import (worker thread → ana thread geçişi)
from PyQt5.QtCore import Q_ARG, QMetaObject, Qt, QTimer

from core.dialogs_common import ModernMessageBox, PENDING_ALERTS
from core.audio import AudioRecorder
from core.comments import DosyaDetayDialog, DosyaYorumlariDialog
from core.revisions import DosyaGecmisiDialog, _extract_text_for_diff
from core.dialogs_project import (
    EnvanterDialog, TabloOlusturucuDialog,
    kullanici_adi_env, kullanici_proje_kumeleri,
)
from core import envanter_store as es
from core.uyeler import (
    ad_eslesir, ad_normalize, display_ad, display_liste, string_to_uyeler,
    unvani_temizle, uyeyi_ekle,
)
# planner_share: tema/planner_logic tabanlı ortak işlevler (deney_bul, durum
# etiket/renk); döngüsel import yok — planner_share yalnız theme + planner_logic.
from core.planner_share import (
    deney_bul, gorev_durum_etiketi, gorev_durum_kodu, gorev_durum_renk, gorev_tarihi,
)
from core.lab_defteri_tarih import lab_defteri_sirala_ve_duzelt, normalize_lab_tarih
from core.duzenek_helper import normalize_duzenekler
from core.ai import (
    EphemeralMCPServer,
    KeyVault,
    LLMClient,
    LLMClientError,
    PROVIDER_DEFAULTS,
    ProjectChatRAG,
    ProjectContextGuard,
    build_academic_abstract_prompt,
    doc_rag,
    find_claude_desktop_config_path,
    install_claude_temp_config,
    parse_abstract_response,
    remove_claude_temp_config,
    save_abstract_to_project,
)

_EID_DESI = re.compile(r"^[0-9a-f]{32}$")


def ensure_migrated(projeler):
    if not isinstance(projeler, dict):
        return 0
    for p in projeler.values():
        if isinstance(p, dict) and p.get("envanter_migrated") and p.get("envanter"):
            p["envanter_migrated"] = False
    n = es.migrate_projects_to_store(projeler)
    for p in projeler.values():
        if isinstance(p, dict):
            p.pop("envanter", None)
    return n


def _metin_deger(deger):
    return deger.strip() if isinstance(deger, str) else ""


def _en_yeni_dosya(files):
    """Drive ``files()`` listesinden EN YENİ kaydı seçer (deterministik).

    Sorgular ``orderBy="createdTime desc"`` ile gelir; yanıt sırası garanti
    edilmezse diye istemci tarafında da sıralanır → çoklu eşleşmede her zaman
    aynı (en yeni) dosya seçilir, kopya dosya oluşumu önlenir.
    """
    kopya = [f for f in (files or []) if isinstance(f, dict)]
    if not kopya:
        return None
    return max(kopya, key=lambda f: str(f.get("createdTime") or ""))


def _kendi_adim(main_window):
    ad = ""
    ayarlar = getattr(main_window, "ayarlar", None)
    if isinstance(ayarlar, dict):
        ad = _metin_deger(ayarlar.get("user_name", ""))
    if not ad:
        try:
            ad = _metin_deger(main_window.get_user_name_plain())
        except Exception:
            ad = ""
    return unvani_temizle(ad)


def aktif_kullanici_adi(main_window):
    """Tek okuma noktasından aktif kullanıcı adı (unvan'sız).

    Kaynak aynıdır: `ayarlar.json → user_name`, dashboard'da
    `user_profile.name` bu anahtardan üretilir (unvanı frontend temizler).
    Ad çözülemiyorsa boş string döner — planlayıcı yetki kapıları bu durumda
    ``False``/devre dışı davranır (kullanıcıya uyarı gösterilir).
    """
    return _kendi_adim(main_window)


# Görev başına izinli planlayıcı alanları — web formundan (save_yapilacak_html)
# gelen değerler yalnız bu anahtarlara yazılır; kimlik/tamamlama alanları
# web istemcisinden GELMEZ (görev bazlı LWW'i korumak için).
_TODO_PLANNER_ALANLAR = ("plan_date", "experiment_id", "task_status",
                         "created_by", "cancelled_by", "postpone_request")


def _todo_planner_alanlarini_yaz(gorev, kaynak):
    """Planlayıcı alanlarını beyaz liste üzerinden kopyalar; kaçanlar None."""
    for alan in _TODO_PLANNER_ALANLAR:
        gorev[alan] = kaynak.get(alan) if alan in kaynak else gorev.get(alan)
    return gorev


def _todo_planner_alanlarini_birlestir(istek, kayitli):
    """`kayitli` (sunucudaki) görev ile `istek` (web formu) alanlarını birleştirir.

    Yalnız planlayıcı alanları istemciden kabul edilir; istemcide olmayan
    anahtarlar kayıtlı değeri korur (eski istemci → alan silinmesin).
    """
    yeni = dict(kayitli)
    for alan in _TODO_PLANNER_ALANLAR:
        if alan in istek:
            yeni[alan] = istek.get(alan)
    return yeni


def _dedupe_adlar(adlar):
    gorulen = set()
    sonuc = []
    for ad in adlar or []:
        ad = _metin_deger(ad)
        anahtar = ad_normalize(ad)
        if not ad or not anahtar or anahtar in gorulen:
            continue
        gorulen.add(anahtar)
        sonuc.append(ad)
    return sonuc


def _unvansiz_metin(metin):
    metin = _metin_deger(metin)
    if not metin:
        return ""
    parcalar = [unvani_temizle(p.strip()) for p in metin.split(",")]
    return ", ".join(_dedupe_adlar(parcalar))


def _kisi_adlari(kaynak, kendi_adim=""):
    adlar = []
    for u in kaynak or []:
        ad = unvani_temizle(display_ad(u))
        if not ad or ad_normalize(ad) == "ben":
            continue
        if kendi_adim and ad_eslesir(ad, kendi_adim):
            continue
        adlar.append(ad)
    return adlar


def _atanabilir_kisiler(uyeler, arastirmacilar="", kendi_adim=""):
    adlar = _kisi_adlari(uyeler, kendi_adim)
    if not adlar:
        adlar = _kisi_adlari(string_to_uyeler(arastirmacilar), kendi_adim)
    return _dedupe_adlar(adlar)


def _normalize_assigned_to(liste, kendi_adim=""):
    if isinstance(liste, str):
        liste = liste.split(",")
    elif not isinstance(liste, (list, tuple)):
        return []
    kendi_norm = ad_normalize(kendi_adim)
    sonuc = []
    for eleman in liste:
        ad = unvani_temizle(_metin_deger(eleman))
        if not ad:
            continue
        if ad_normalize(ad) == "ben" and kendi_norm:
            ad = kendi_adim
        sonuc.append(ad)
    return _dedupe_adlar(sonuc)


_RESIM_UZANTILAR = (".png", ".jpg", ".jpeg", ".gif", ".bmp", ".webp", ".tif", ".tiff")
_RESIM_UZANTI_SETI = frozenset(_RESIM_UZANTILAR)
_RESIM_YUKLEME_BEKLEME = 1.0
_RESIM_INDIRME_ZAMAN_ASIMI = 20
_RESIM_BAG_TEKRAR = 4
_RESIM_BAG_BEKLEME_MS = 2000

_LD_YOL_DRIVE_ID = {}
_LD_YOL_DRIVE_ID_KILIT = threading.Lock()

# ld_resim_url arka plan indirmesi bitince JS tarafındaki GÖRSELİ tazeler.
# ui/ ve index.html dökümlerine dokunmadan, sayfada zaten global olan
# ``ldLightboxCiz`` kullanılır; lightbox kapalıyken fonksiyon ilk satırda
# (``ldLightboxDurum === null``) geri döner → boşuna iş yapmaz. Bu, "boş
# string" placeholder'ının yerini alacak tek JS parçasıdır: indirme bitmeden
# görsel çağrılamaz, bittiğinde tekrar ``ld_resim_url`` ister ve önbellekten
# anında ``file://`` alır.
_LD_RESIM_TAZELE_JS = (
    "(function(){try{if(typeof ldLightboxCiz==='function')ldLightboxCiz();}"
    "catch(e){}})();"
)
_LD_YOL_DRIVE_ID_SINIR = 1024


def _ld_izinli_kokler():
    """LabDefteri resim erisimine acik dizin kokleri.

    Yalnizca kendi uploads onbellegi, proje kayitlari ve sistem gecici
    dizini; token/credentials gibi BASE_DIR koku dosyalari KAPSAMDA DEGILDIR.
    """
    kokler = []
    for aday in (UPLOADS_DIR, PROJECTS_DIR):
        try:
            kokler.append(os.path.realpath(aday))
        except OSError:
            continue
    try:
        kokler.append(os.path.realpath(tempfile.gettempdir()))
    except Exception:
        pass
    return kokler


def _ld_yol_izinli(yol):
    """Yol sistem dosyasi degil ve izinli kollerden birinin altinda mi?"""
    if not yol or not isinstance(yol, str):
        return False
    if not _safe_open(yol):
        return False
    try:
        rp = os.path.realpath(yol)
    except OSError:
        return False
    for kok in _ld_izinli_kokler():
        if rp == kok or rp.startswith(kok + os.sep):
            return True
    return False


def _ld_yol_norm(yol):
    """Yol->drive_id onbellegi anahtari icin normalize edilmis yol dondurur.

    Goreli/./ bilesenler, ayirici ve harf farklari ayni anahtara iner; boylece
    yukleme sirasindaki local_copy ile kayit sirasindaki ek path'i her iki
    bicimde de eslesir.
    """
    if not yol or not isinstance(yol, str):
        return ""
    try:
        return os.path.normcase(os.path.realpath(yol))
    except (OSError, ValueError):
        return os.path.normcase(os.path.abspath(str(yol)))


def _ld_yol_drive_id_al(yol):
    anahtar = _ld_yol_norm(yol)
    if not anahtar:
        return ""
    with _LD_YOL_DRIVE_ID_KILIT:
        return str(_LD_YOL_DRIVE_ID.get(anahtar) or "")


def _ld_yol_drive_id_yaz(yol, drive_id):
    anahtar = _ld_yol_norm(yol)
    if not anahtar or not drive_id:
        return
    with _LD_YOL_DRIVE_ID_KILIT:
        if len(_LD_YOL_DRIVE_ID) >= _LD_YOL_DRIVE_ID_SINIR:
            for eski in list(_LD_YOL_DRIVE_ID)[:_LD_YOL_DRIVE_ID_SINIR // 4]:
                _LD_YOL_DRIVE_ID.pop(eski, None)
        _LD_YOL_DRIVE_ID[anahtar] = str(drive_id)


def _ld_bilinen_drive_idler(projeler):
    bilinen = set()
    if isinstance(projeler, dict):
        for p in projeler.values():
            if not isinstance(p, dict):
                continue
            for d in (p.get("dosyalar") or []):
                if isinstance(d, dict) and d.get("drive_id"):
                    bilinen.add(str(d["drive_id"]))
            for n in (p.get("lab_defteri") or []):
                if not isinstance(n, dict):
                    continue
                for e in (n.get("ekler") or []):
                    if isinstance(e, dict) and e.get("drive_id"):
                        bilinen.add(str(e["drive_id"]))
    with _LD_YOL_DRIVE_ID_KILIT:
        bilinen.update(str(v) for v in _LD_YOL_DRIVE_ID.values() if v)
    return bilinen


def _ld_drive_id_kullanilabilir(projeler, drive_id):
    """Drive kimligi uygulama verisiyle bagli mi?

    Uygulama hicbir Drive referansi tanimamissa (bosluk) daraltma uygulanamaz,
    bu durumda istek gecirilir; en az bir bilinen kimlik varsa yalnizca
    bilinenler indirilir.
    """
    if not drive_id:
        return False
    bilinen = _ld_bilinen_drive_idler(projeler)
    if not bilinen:
        return True
    return str(drive_id) in bilinen


def _ld_uploads_hedefi(yol, ad, uploads_dir=None):
    kok = uploads_dir or UPLOADS_DIR
    try:
        os.makedirs(kok, exist_ok=True)
    except OSError:
        pass
    taban = ""
    if yol:
        taban = os.path.basename(str(yol).replace("\\", "/"))
    if not taban or taban in (".", "..") or ":" in taban:
        taban = _sanitize_name(ad or "dosya")
    return os.path.join(kok, _sanitize_name(taban))


def _ld_uploads_aktar(yol, ad, uploads_dir=None):
    hedef = _ld_uploads_hedefi(yol, ad, uploads_dir)
    if not yol or not os.path.isfile(yol):
        return hedef
    try:
        if os.path.isfile(hedef):
            if os.path.getsize(hedef) == os.path.getsize(yol):
                return hedef
            kok, uz = os.path.splitext(hedef)
            hedef = f"{kok}_{uuid.uuid4().hex[:6]}{uz}"
        shutil.copy2(yol, hedef)
    except OSError as e:
        print("Lab Defteri ek kopyalama hatasi:", e)
    return hedef


def _ld_file_url_coz(yol):
    """file:// URL'sini yerel yola cevirir; diger degerleri oldugu gibi dondurur."""
    if not isinstance(yol, str) or not yol.startswith("file://"):
        return yol
    try:
        from PyQt5.QtCore import QUrl
        return QUrl(yol).toLocalFile() or yol
    except Exception:
        return yol


def _ld_zarf_ac(metin):
    """upload_image_html JSON zarfini acar; zarf degilse None dondurur."""
    if not isinstance(metin, str) or not metin.lstrip().startswith("{"):
        return None
    try:
        veri = json.loads(metin)
    except (TypeError, ValueError):
        return None
    if not isinstance(veri, dict) or not veri.get("path"):
        return None
    return veri


_RESIM_MIME_ON_EKI = "image/"


def _resim_dosyasi_mi(dosya):
    """Drive dosya girdisi resim mi? (mime on eki veya uzanti allowlist)."""
    if not isinstance(dosya, dict):
        return False
    mime = str(dosya.get("mimeType") or "").lower()
    if mime.startswith(_RESIM_MIME_ON_EKI):
        return True
    ad = str(dosya.get("name") or "")
    return os.path.splitext(ad)[1].lower() in _RESIM_UZANTI_SETI


def _ld_ekleri_yerellestir(data):
    """ekler[] icindeki path alanlarini bu makinede kullanilabilir yapar.

    Faz-1 JS JSON zarfini oldugu gibi path olarak yazdigi icin zarf acilip
    path / drive_id olarak ayristirilir; yabanci makine yolu uploads cache
    hedefine tasinir, izinli yerel yol oldugu gibi kalir. Izin disinda kalan
    yerel yol da uploads altina tasinir ve mumkunse oraya kopyalanir.
    """
    ekler = data.get("ekler")
    if not isinstance(ekler, list):
        return data
    from core.drive import is_usable_local_path, local_cache_target
    for ek in ekler:
        if not isinstance(ek, dict):
            continue
        yol = ek.get("path")
        zarf = _ld_zarf_ac(yol)
        if zarf:
            yol = str(zarf.get("path") or "")
            ek["path"] = yol
            if zarf.get("drive_id"):
                ek["drive_id"] = zarf["drive_id"]
            etiket = ek.get("label")
            if isinstance(etiket, str) and '"' in etiket:
                ek["label"] = "Resim: " + (zarf.get("name") or os.path.basename(yol))
        yol = _ld_file_url_coz(yol)
        if isinstance(yol, str) and ek.get("path") != yol:
            ek["path"] = yol
        if not isinstance(yol, str) or not yol:
            continue
        if _ld_yol_izinli(yol):
            hedef = yol
        elif is_usable_local_path(yol):
            try:
                hedef = _ld_uploads_aktar(yol, ek.get("name"))
            except Exception as e:
                print("Lab Defteri ek yol aktarma hatasi:", e)
                hedef = yol
        else:
            try:
                hedef = local_cache_target(yol, ek.get("name"), UPLOADS_DIR)
            except Exception as e:
                print("Lab Defteri ek yol donusturme hatasi:", e)
                hedef = yol
        if hedef != yol:
            ek["path"] = hedef
    return data


def _ld_ek_onbellekten_bagla(ek):
    """Ek'in drive_id'sini yol->drive_id onbelleginden geriye donuk baglar."""
    if not isinstance(ek, dict) or ek.get("drive_id"):
        return False
    yol = ek.get("path")
    zarf = _ld_zarf_ac(yol)
    if zarf:
        yol = str(zarf.get("path") or "")
    if not isinstance(yol, str) or not yol:
        return False
    drive_id = _ld_yol_drive_id_al(_ld_file_url_coz(yol))
    if not drive_id:
        return False
    ek["drive_id"] = drive_id
    return True


def _ld_ekleri_onbellekten_bagla(data):
    """data['ekler'] icindeki drive_id'siz ekleri onbellege geriye donuk baglar."""
    ekler = data.get("ekler")
    if not isinstance(ekler, list):
        return data
    for ek in ekler:
        _ld_ek_onbellekten_bagla(ek)
    return data


class WebBackend(QObject, ShareMixin):
    update_data = pyqtSignal(str)
    add_chat_message = pyqtSignal(str, str)
    _resim_yukleme_bitti = pyqtSignal(str, str)
    # Arka plan Drive indirmesi bitince UI thread'e haber verir (P0-1).
    # Worker thread'den emit edilir → Qt otomatik kuyruklar → slot UI
    # thread'inde koşar; JS'e runJavaScript böylece güvenlidir.
    _ld_resim_hazir = pyqtSignal(str)
    _sesli_not_hazir = pyqtSignal(str, str, str, str)  # pid, tarih, kimler, icerik
    _sesli_hata_bildir = pyqtSignal(str, str)        # baslik, mesaj
    voice_transcription_ready = pyqtSignal(str)      # JSON payload -> JS QWebChannel
    _sesli_mikrofon_sonucu = pyqtSignal(str, str, str)  # pid, tarih, yazi
    upload_progress = pyqtSignal(str)                # JSON payload -> JS QWebChannel
    _dosya_kopya_bitti = pyqtSignal(str, str, object)  # pid, parent_id, kayitlar
    # Darwin AI / Proje RAG / Akademik Özet / Ephemeral MCP sinyalleri
    aiSettingsUpdated = pyqtSignal(str)
    aiTestResult = pyqtSignal(str)
    darwinChatEvent = pyqtSignal(str)
    abstractJobEvent = pyqtSignal(str)
    mcpSessionEvent = pyqtSignal(str)
    # Dahili thread-safe worker -> ana Qt thread aktarım sinyali
    _aiWorkerDone = pyqtSignal(str, object)

    def __init__(self, main_window):
        super().__init__()
        self.main_window = main_window
        self.share_signals = ShareSignals()
        self.share_signals.update_requested.connect(
            main_window._proje_update_requested.emit
        )
        self.share_signals.join_ready.connect(
            main_window._apply_joined_shared_project
        )
        # senkron/arka_plan: devam eden iş bayrakları; bekleyen_*: guard'a
        # takılan tetikler (bitişte bir kez okunup sıfırlanarak yeniden tetiklenir)
        self._env_durum = {
            "senkron": False, "son_esitleme": None, "offline": False,
            "arka_plan": False, "bekleyen_esitleme": False,
            "bekleyen_arka_plan": False,
        }
        self._env_kilit = threading.Lock()
        self._env_sync_timer = QTimer(self)
        self._env_sync_timer.setSingleShot(True)
        self._env_sync_timer.timeout.connect(self.esitle_envanter)
        self._son_envanter_detay = None
        self._son_detay_pid = None
        self._resim_yukleme_kilit = threading.Lock()
        self._resim_yuklenen = set()
        self._resim_bag_deneme = {}
        self._resim_yukleme_bitti.connect(self._resim_yukleme_uygula)
        # ld_resim_url arka plan indirmesi: aynı drive_id için ikinci tetik yok,
        # ve test/kapanış için çalışan işlerin beklenmesi sağlanır.
        self._ld_indirme_kilit = threading.Lock()
        self._ld_indirme_devam = set()   # devam eden drive_id'ler
        self._ld_indirme_isleri = set()  # Thread nesneleri (join için)
        self._ld_resim_hazir.connect(self._ld_resim_hazir_uygula)
        self._sesli_not_hazir.connect(self._sesli_not_ekle_ana_thread)
        self._sesli_hata_bildir.connect(self._bildirim_gonder)
        self._sesli_mikrofon_sonucu.connect(self._sesli_mikrofon_sonucu_ana_thread)
        self._dosya_kopya_bitti.connect(self._dosya_kopya_bitti_uygula)
        # Darwin AI / RAG / Abstract / Ephemeral MCP durumu
        self._key_vault = KeyVault()
        self._chat_rag = ProjectChatRAG()
        self._chat_cancel_seq = 0
        self._ai_usage_lock = threading.RLock()
        self._mcp_server = None
        self._mcp_session_meta = {}
        self._mcp_claude_temp_installed = False
        self._ai_last_chat_pid = None
        self._aiWorkerDone.connect(self._on_ai_worker_done)
        # Detached Darwin özet worker polling timer (yalnızca aktif iş varken çalışır)
        self._darwin_abstract_poll_timer = QTimer(self)
        self._darwin_abstract_poll_timer.setInterval(2500)
        self._darwin_abstract_poll_timer.timeout.connect(self._poll_darwin_abstract_jobs)
        QTimer.singleShot(3500, self._poll_darwin_abstract_jobs)

    def emit_upload_progress(self, payload: dict):
        """Dosya kopyalama veya Drive yükleme ilerlemesini JSON olarak frontend'e yayınlar."""
        try:
            self.upload_progress.emit(json.dumps(payload, ensure_ascii=False))
        except Exception:
            pass

    def _kullanici_adi(self):
        try:
            return kullanici_adi_env(self.main_window)
        except Exception:
            return ""

    def _kullanici_proje_kumeleri(self):
        try:
            return kullanici_proje_kumeleri(self.main_window)
        except Exception:
            return set()

    def _gorunur_mu(self, kayit, pid=None):
        if not isinstance(kayit, dict):
            return False
        if pid is None:
            pid = self.main_window._active_pid
        pid = str(pid or "")
        if not pid:
            return (kayit.get("kapsam") or es.KAPSAM_PROJE) == es.KAPSAM_LAB
        return bool(es.gorunur(
            kayit, pid, self._kullanici_adi(), self._kullanici_proje_kumeleri(),
        ))

    def _env_tumunu(self, silinmis=False):
        try:
            ensure_migrated(self.main_window.projeler)
            return es.tumunu_oku(silinmis=silinmis)
        except Exception:
            return {}

    def _gorunur_envanterler(self, pid, kullanici_adi=None, kullanici_projeleri=None, kayitlar=None):
        if kayitlar is None:
            kayitlar = self._env_tumunu()
        if not pid:
            return [
                k for k in kayitlar.values()
                if (k.get("kapsam") or es.KAPSAM_PROJE) == es.KAPSAM_LAB
            ]
        if kullanici_adi is None:
            kullanici_adi = self._kullanici_adi()
        if kullanici_projeleri is None:
            kullanici_projeleri = self._kullanici_proje_kumeleri()
        return [
            k for k in kayitlar.values()
            if es.gorunur(k, str(pid), kullanici_adi, kullanici_projeleri)
        ]

    def _env_bastirildi_dict(self):
        d = self.main_window.ayarlar.get("envanter_bastirildi")
        if not isinstance(d, dict):
            d = {}
            self.main_window.ayarlar["envanter_bastirildi"] = d
        return d

    def _env_bastirildi_mi(self, eid):
        if not eid:
            return False
        return bool(self._env_bastirildi_dict().get(str(eid)))

    def _env_bastirma_kaldir(self, eid):
        temiz = str(eid or "").strip()
        if not temiz:
            return
        d = self._env_bastirildi_dict()
        if temiz in d:
            d.pop(temiz, None)
            try:
                ayarlari_kaydet(self.main_window.ayarlar)
            except Exception:
                pass

    def _env_bastirma_sifirla(self, kayit):
        if not isinstance(kayit, dict):
            return
        try:
            miktar = float(str(kayit.get("miktar") or 0).strip().replace(",", "."))
            esik = float(str(kayit.get("uyari_esigi") or 0).strip().replace(",", "."))
        except (TypeError, ValueError):
            return
        if miktar > esik:
            self._env_bastirma_kaldir(kayit.get("eid"))

    def _gorunur_uyarilar(self, pid=None, gorunur=None):
        if pid is None:
            pid = self.main_window._active_pid
        kaynak = gorunur if gorunur is not None else self._gorunur_envanterler(pid)
        return [
            k for k in kaynak
            if es.uyari_gerekir(k) and not self._env_bastirildi_mi(k.get("eid"))
        ]

    def _env_durum_al(self):
        with self._env_kilit:
            # Zaman aşımında bayrak SİLİNMEZ: temizlik yalnız çalışan run'ın
            # finally'sinde yapılır (erken sıfırlama koşan işi yarıştırır →
            # bayrak yarışı). Yalnızca bir kez loglanır (log spam yok).
            if (self._env_durum.get("senkron")
                    and self._env_durum.get("senkron_baslangic")
                    and time.time() - self._env_durum["senkron_baslangic"] > 90
                    and not self._env_durum.get("senkron_asim_loglandi")):
                self._env_durum["senkron_asim_loglandi"] = True
                self._env_log("[EnvSync] Envanter senkron zaman asimi")
            # arka plan çekmesi de takılabilir → aynı zaman aşımı deseni (120 sn)
            if (self._env_durum.get("arka_plan")
                    and self._env_durum.get("arka_plan_baslangic")
                    and time.time() - self._env_durum["arka_plan_baslangic"] > 120
                    and not self._env_durum.get("arka_plan_asim_loglandi")):
                self._env_durum["arka_plan_asim_loglandi"] = True
                self._env_log("[EnvPull] Arka plan cekme zaman asimi")
            return {
                "senkron": bool(self._env_durum.get("senkron")),
                "son_esitleme": self._env_durum.get("son_esitleme"),
                "offline": bool(self._env_durum.get("offline")),
                "arka_plan": bool(self._env_durum.get("arka_plan")),
            }

    def _env_cevrimici_mi(self):
        drive = getattr(self.main_window, "drive", None)
        return bool(drive and getattr(drive, "service", None))

    def _env_log(self, mesaj):
        try:
            self.main_window.log_ekle(mesaj)
        except Exception:
            pass

    def _env_offline_isaretle(self, log_mesaji=None):
        if log_mesaji:
            self._env_log(log_mesaji)
        with self._env_kilit:
            # `senkron` BURADA sıfırlanmaz: bu çağrı çalışan run'ın içinden
            # gelir; erken temizlik koşan işi yarıştırır (bayrak yarışı).
            # Bayrak temizliği yalnız `_esitle_envanter_calistir` finally'sinde.
            self._env_durum["offline"] = True
            # son_esitleme SİLİNMEZ: son başarılı eşitleme zamanı korunur;
            # offline bayrağı zaten envanter_guncel'i False yapar.

    def _envanter_guncelle_sync(self):
        self._send_dashboard_data(self.main_window._active_pid)
        if not self._env_cevrimici_mi():
            return
        if self._env_sync_timer.isActive():
            self._env_sync_timer.stop()
        self._env_sync_timer.start(800)

    def _env_yerel_hedefler(self):
        hedefler = []
        if os.path.isfile(es.hedef_yolu(es.KAPSAM_LAB)):
            hedefler.append(es.KAPSAM_LAB)
        kok = os.path.join(es.ENV_ROOT, "projeler")
        if os.path.isdir(kok):
            for pid in sorted(os.listdir(kok)):
                if os.path.isfile(os.path.join(kok, pid, "envanter.json")):
                    hedefler.append(pid)
        return hedefler

    def _env_yerel_proje_hedefleri(self):
        """Yerel proje hedefleri (lab hariç): push'un pid'lere yazacağı liste."""
        return [h for h in self._env_yerel_hedefler() if h != es.KAPSAM_LAB]

    def _env_drive_klasor_bul(self, drive, parent_id, ad):
        guvenli = str(ad).replace("\\", "\\\\").replace("'", "\\'")
        q = (
            f"name='{guvenli}' and '{parent_id}' in parents "
            "and mimeType='application/vnd.google-apps.folder' and trashed=false"
        )
        # createdTime desc + istemci tarafı sıralama → en yeni klasör seçilir
        req = drive.service.files().list(
            q=q, fields="files(id, name, createdTime)",
            orderBy="createdTime desc",
        )
        res = drive._execute_with_timeout(req, timeout_seconds=30)
        if res is None:
            # timeout/hata → "yok" DEĞİL: istisna fırlat ki çağıran kopya
            # klasör oluşturmasın (files == [] gerçek "yok" durumudur).
            raise RuntimeError("klasör listelenemedi")
        en_yeni = _en_yeni_dosya(res.get("files"))
        return en_yeni.get("id") if en_yeni else None

    def _env_drive_klasor_veya_olustur(self, drive, parent_id, ad):
        mevcut = self._env_drive_klasor_bul(drive, parent_id, ad)
        if mevcut:
            return mevcut
        return drive.create_drive_folder(ad, parent_id)

    def _env_drive_alt_klasorler(self, drive, parent_id):
        q = (
            f"'{parent_id}' in parents "
            "and mimeType='application/vnd.google-apps.folder' and trashed=false"
        )
        req = drive.service.files().list(q=q, fields="files(id, name)", pageSize=1000)
        res = drive._execute_with_timeout(req, timeout_seconds=30)
        if res is None:
            # timeout/hata → "yok" DEĞİL: diğer üç sorgu gibi istisna fırlat;
            # aksi halde boş liste sanılır, pull tutulamaz ama push ezilir.
            raise RuntimeError("proje klasorleri listelenemedi")
        return [f.get("name") for f in (res.get("files") or []) if f.get("name")]

    def _env_drive_json_indir(self, drive, parent_id, dosya_adi):
        q = (
            f"'{parent_id}' in parents and name='{dosya_adi}' "
            "and mimeType='application/json' and trashed=false"
        )
        # createdTime desc + istemci tarafı sıralama → en yeni dosya seçilir
        req = drive.service.files().list(
            q=q, fields="files(id, name, createdTime)",
            orderBy="createdTime desc",
        )
        res = drive._execute_with_timeout(req, timeout_seconds=30)
        if res is None:
            # timeout/hata → istisna: "dosya yok" sanılıp sessizce offline'a düşülmesin
            raise RuntimeError("envanter dosyasi listelenemedi")
        en_yeni = _en_yeni_dosya(res.get("files"))
        if not en_yeni:
            return None
        veri = drive.download_json_by_file_id(en_yeni.get("id"))
        if veri is None:
            raise RuntimeError("envanter dosyasi indirilemedi")
        if isinstance(veri, dict):
            kayitlar = veri.get("kayitlar") or []
        elif isinstance(veri, list):
            kayitlar = veri
        else:
            # dict/liste DIŞERİSİ → "kayıt yok" muamelesi YAPMA: uzak içerik
            # okunamadı sayılır ve push'ta ezilir (veri kaybı sınıfı hata).
            raise RuntimeError("envanter dosyasi gecersiz icerik")
        return [k for k in kayitlar if isinstance(k, dict)]

    def _env_drive_json_yukle(self, drive, parent_id, dosya_adi, icerik):
        mevcut = None
        q = (
            f"'{parent_id}' in parents and name='{dosya_adi}' "
            "and mimeType='application/json' and trashed=false"
        )
        # createdTime desc + istemci tarafı sıralama → en yeni dosya seçilir
        req = drive.service.files().list(
            q=q, fields="files(id, name, createdTime)",
            orderBy="createdTime desc",
        )
        res = drive._execute_with_timeout(req, timeout_seconds=30)
        if res is None:
            # timeout/hata → istisna: "dosya yok" sanılıp tmp kopya üzerinden
            # ikinci bir dosya oluşturulmasın (kopya dosya riski).
            raise RuntimeError("envanter dosyasi listelenemedi")
        en_yeni = _en_yeni_dosya(res.get("files"))
        if en_yeni:
            mevcut = en_yeni.get("id")
        if not mevcut:
            q2 = (
                f"'{parent_id}' in parents and name contains 'tmp' "
                "and name contains '.json' and mimeType='application/json' and trashed=false"
            )
            req2 = drive.service.files().list(
                q=q2, fields="files(id,name,createdTime)",
                orderBy="createdTime desc",
            )
            res2 = drive._execute_with_timeout(req2, timeout_seconds=30)
            if res2 is None:
                # tmp araması da listelenemedi → tmp dosya var mı anlaşılamıyor;
                # "yok" sanıp kopya oluşturmak yerine hata ver (push bir sonraki
                # turda yeniden denenir).
                raise RuntimeError("envanter tmp dosyasi listelenemedi")
            cand = _en_yeni_dosya(res2.get("files"))
            if cand:
                mevcut = cand.get("id")
                if mevcut and cand.get("name") != dosya_adi:
                    try:
                        drive.service.files().update(
                            fileId=mevcut, body={"name": dosya_adi}
                        ).execute()
                    except Exception:
                        pass
        import tempfile as _tf
        fd, tmp = _tf.mkstemp(suffix=".json")
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as f:
                f.write(icerik)
            if mevcut:
                if not drive.update_file_head(mevcut, tmp):
                    raise RuntimeError("envanter guncelleme basarisiz")
            else:
                if not drive.upload_data_file(tmp, parent_id, name=dosya_adi):
                    raise RuntimeError("envanter yukleme basarisiz")
        finally:
            try:
                os.remove(tmp)
            except OSError:
                pass

    def _env_paylasim_refleri(self):
        sonuc = []
        projeler = getattr(self.main_window, "projeler", None)
        if not isinstance(projeler, dict):
            return sonuc
        for p in projeler.values():
            if not isinstance(p, dict):
                continue
            ref = p.get("envanter_paylasim")
            if not isinstance(ref, dict):
                continue
            pid = str(p.get("id") or "").strip()
            if pid:
                sonuc.append((pid, ref))
        return sonuc

    def _env_paylasim_hedefleri(self):
        sonuc = []
        gorulen = set()
        for pid, ref in self._env_paylasim_refleri():
            lab_id = str(ref.get("lab_klasor_id") or "").strip()
            if lab_id and lab_id not in gorulen:
                gorulen.add(lab_id)
                sonuc.append((lab_id, es.KAPSAM_LAB))
            proje_id = str(ref.get("proje_klasor_id") or "").strip()
            if proje_id and proje_id not in gorulen:
                gorulen.add(proje_id)
                sonuc.append((proje_id, pid))
        return sonuc

    def _env_paylasim_reflerini_tazele(self, drive, env_kok):
        if not env_kok:
            return 0
        bozuk = [
            (pid, ref) for pid, ref in self._env_paylasim_refleri()
            if not str(ref.get("lab_klasor_id") or "").strip()
        ]
        if not bozuk:
            return 0
        lab_id = self._env_drive_klasor_veya_olustur(drive, env_kok, "lab")
        if not lab_id:
            self._env_log("[EnvSync] Ref tazeleme: lab klasoru olusturulamadi")
            return 0
        adet = 0
        for pid, ref in bozuk:
            ref["lab_klasor_id"] = lab_id
            if not str(ref.get("envanter_kok_id") or "").strip():
                ref["envanter_kok_id"] = env_kok
            projeler = getattr(self.main_window, "projeler", None)
            p = projeler.get(pid) if isinstance(projeler, dict) else None
            if isinstance(p, dict):
                p["envanter_paylasim"] = ref
                try:
                    proje_yerel_kaydet(p)
                except Exception:
                    pass
            adet += 1
            self._env_log(f"[EnvSync] Bozuk envanter_paylasim ref'i onarildi: {pid}")
        return adet

    def _env_remote_hedefleri(self, drive):
        """Uzak kayıt hedeflerini ve pull'u tutulamayan hedefleri döndürür.

        Returns:
            (hedefler, basarisiz_hedefler): `hedefler` hedef anahtarı (lab/pid)
            → uzak kayıt listesi. `basarisiz_hedefler`, pull'u tamamlanamayan
            hedef anahtarlarıdır (kendi kök + paylaşımlı, aynı lab/pid
            anahtarıyla eşleşir). `_env_remote_yukle` bu hedeflere YAZMAZ —
            aksi halde kısmi pull sonrası uzak kayıtlar silinir (veri kaybı).
        """
        sonuc = {}
        basarisiz = set()
        kok = getattr(drive, "folder_id", None)
        if kok:
            # Her hedef kendi hatasını taşır: tek hedefin listeleme hatası
            # tüm pull+push'u offline'a çekmesin (paylaşımlı kaynak deseniyle aynı).
            try:
                env_kok = self._env_drive_klasor_bul(drive, kok, "envanter")
            except Exception as e:
                self._env_log(f"[EnvPull] Envanter kok klasoru listelenemedi: {e}")
                env_kok = None
                # Kök ağacı pull edilemedi → kendi hedeflerin hiçbiri tutulamadı
                # (bulunamadı durumu istisna DEĞİL: yalnız istisnada işaretle).
                basarisiz.update(self._env_yerel_hedefler())
            if env_kok:
                try:
                    lab = self._env_drive_klasor_bul(drive, env_kok, "lab")
                except Exception as e:
                    self._env_log(f"[EnvPull] Lab klasoru listelenemedi: {e}")
                    lab = None
                    basarisiz.add(es.KAPSAM_LAB)
                if lab:
                    try:
                        kayitlar = self._env_drive_json_indir(drive, lab, "envanter.json")
                    except Exception as e:
                        self._env_log(f"[EnvPull] Lab envanteri okunamadi: {e}")
                        kayitlar = None
                        basarisiz.add(es.KAPSAM_LAB)
                    if kayitlar is not None:
                        sonuc.setdefault(es.KAPSAM_LAB, []).extend(kayitlar)
                try:
                    pk = self._env_drive_klasor_bul(drive, env_kok, "projeler")
                except Exception as e:
                    self._env_log(f"[EnvPull] Projeler klasoru listelenemedi: {e}")
                    pk = None
                    basarisiz.update(self._env_yerel_proje_hedefleri())
                if pk:
                    try:
                        alt_klasorler = self._env_drive_alt_klasorler(drive, pk)
                    except Exception as e:
                        self._env_log(f"[EnvPull] Proje klasorleri listelenemedi: {e}")
                        alt_klasorler = None
                        basarisiz.update(self._env_yerel_proje_hedefleri())
                    if alt_klasorler is not None:
                        for pid in alt_klasorler:
                            try:
                                klasor = self._env_drive_klasor_bul(drive, pk, pid)
                            except Exception as e:
                                self._env_log(f"[EnvPull] Proje klasoru listelenemedi ({pid}): {e}")
                                basarisiz.add(pid)
                                continue
                            if not klasor:
                                continue
                            try:
                                kayitlar = self._env_drive_json_indir(drive, klasor, "envanter.json")
                            except Exception as e:
                                self._env_log(f"[EnvPull] Proje envanteri okunamadi ({pid}): {e}")
                                kayitlar = None
                                basarisiz.add(pid)
                            if kayitlar is not None:
                                sonuc.setdefault(pid, []).extend(kayitlar)
        for pid, ref in self._env_paylasim_refleri():
            lab_id = str(ref.get("lab_klasor_id") or "").strip()
            if lab_id:
                try:
                    kayitlar = self._env_drive_json_indir(drive, lab_id, "envanter.json")
                except Exception as e:
                    self._env_log(f"[EnvPull] Lab referansi okunamadi: {e}")
                    kayitlar = None
                    basarisiz.add(es.KAPSAM_LAB)
                if kayitlar is not None:
                    sonuc.setdefault(es.KAPSAM_LAB, []).extend(kayitlar)
            proje_id = str(ref.get("proje_klasor_id") or "").strip()
            if proje_id:
                try:
                    kayitlar = self._env_drive_json_indir(drive, proje_id, "envanter.json")
                except Exception as e:
                    self._env_log(f"[EnvPull] Proje referansi okunamadi ({pid}): {e}")
                    kayitlar = None
                    basarisiz.add(pid)
                if kayitlar is not None:
                    sonuc.setdefault(pid, []).extend(kayitlar)
        return sonuc, basarisiz

    @staticmethod
    def _env_zamani(kayit) -> float:
        """Kaydın guncelleme/silindi ISO damgasını epoch saniyesine çevirir; bilinmeyen → 0."""
        if not isinstance(kayit, dict):
            return 0.0
        for alan in ("guncelleme", "silindi"):
            deger = str(kayit.get(alan) or "").strip()
            if not deger:
                continue
            try:
                dt = datetime.datetime.fromisoformat(deger)
            except ValueError:
                continue
            if dt.tzinfo is not None:
                dt = dt.astimezone(datetime.timezone.utc).replace(tzinfo=None)
            return dt.timestamp()
        return 0.0

    @staticmethod
    def _gecerli_iso(deger):
        """Geçerli ISO damga metnini döndürür; boş/geçersizse None."""
        metin = str(deger or "").strip()
        if not metin:
            return None
        try:
            datetime.datetime.fromisoformat(metin)
        except ValueError:
            return None
        return metin

    def _env_remote_birlestir_kayit(self, hedef, uzak_kayit, tum):
        if not isinstance(uzak_kayit, dict):
            return False
        eid = str(uzak_kayit.get("eid") or "").strip()
        if not _EID_DESI.fullmatch(eid):
            return False
        yerel = tum.get(eid)
        if yerel is None:
            # Uzak tombstone + yerelde kayıt YOK → ekleme YAPMA (tombstone
            # dirilmesin; silinecek bir şey yok). Damga koruması ekle'de.
            if uzak_kayit.get("silindi"):
                return False
            try:
                kayit = es.ekle(dict(uzak_kayit), hedef)
                tum[eid] = kayit
                return True
            except ValueError:
                # Tombstone dahil tüm kayıtları dene (silindi olabilir)
                yerel = self._env_tumunu(silinmis=True).get(eid)
                if yerel is None:
                    return False
        # Uzak tombstone: yerelde kayıt varken HER KOŞULDA uygulanır —
        # `alanlar` doluluğu, `guncelle` sonucu ve LWW zaman kapısıyla
        # bağımsız (uzak silme push'ta ezilip geri gelmemeli).
        uzak_silindi = str(uzak_kayit.get("silindi") or "").strip()
        if uzak_silindi and not str(yerel.get("silindi") or "").strip():
            if es.tombstone(eid):
                tum[eid] = {**yerel, "silindi": uzak_silindi}
                return True
        if self._env_zamani(uzak_kayit) <= self._env_zamani(yerel):
            return False
        alanlar = {
            k: v for k, v in uzak_kayit.items()
            if k in es.GUNCELLE_ALANLARI and k != "silindi"
        }
        if not alanlar:
            return False
        try:
            # Uzak `guncelleme` damgası korunur: "şimdi"ye çekmek LWW'yi bozar.
            kayit = es.guncelle(
                eid, alanlar,
                guncelleme_zamani=self._gecerli_iso(uzak_kayit.get("guncelleme")),
            )
        except ValueError:
            return False
        tum[eid] = kayit
        return True

    def _env_remote_cek_ve_birlestir(self, drive):
        """Uzak kayıtları yerleştirir; `(degisti, basarisiz_hedefler)` döner.

        `basarisiz_hedefler`, pull'u tutulamayan hedef anahtarlarıdır; push
        (`_env_remote_yukle`) bu hedeflere yazmaz → kısmi pull ezmesi önlenir.
        """
        hedefler, basarisiz = self._env_remote_hedefleri(drive)
        for h in self._env_yerel_hedefler():
            hedefler.setdefault(h, [])
        tum = self._env_tumunu(silinmis=True)
        degisti = False
        for hedef, uzak_liste in hedefler.items():
            for r in (uzak_liste or []):
                if isinstance(r, dict) and self._env_remote_birlestir_kayit(hedef, r, tum):
                    degisti = True
        return degisti, basarisiz

    def _env_remote_yukle(self, drive, pull_basarisiz=None):
        """Yerel envanteri uzak hedeflere yazar; `(basarili, toplam)` sayımı.

        pull_basarisiz: pull'u tutulamayan hedef anahtarları (lab/pid) — bu
        hedeflere YAZMAZ (kendi kök + paylaşımlı hedefler aynı anahtarla
        eşleşir); aksi halde uzak dosya yerel içerikle ezilir (veri kaybı).
        """
        basarisiz = set(pull_basarisiz or ())
        atlanan = 0
        env_kok = None
        try:
            env_kok = self._env_drive_klasor_veya_olustur(drive, drive.folder_id, "envanter")
        except Exception as e:
            self._env_log(f"[EnvSync] Envanter kok klasoru hatasi: {e}")
        plan = []
        kurulum_basarisiz = 0
        if env_kok:
            for hedef in self._env_yerel_hedefler():
                icerik = self._env_yerel_icerik(hedef)
                if icerik is None:
                    continue
                if hedef in basarisiz:
                    # Pull tutulamadı → uzak içeriği bilinmiyor, yazma!
                    atlanan += 1
                    self._env_log(f"[EnvSync] Pull tutulamadi, yazim atlandi: {hedef}")
                    continue
                try:
                    if hedef == es.KAPSAM_LAB:
                        parent = self._env_drive_klasor_veya_olustur(drive, env_kok, "lab")
                    else:
                        pk = self._env_drive_klasor_veya_olustur(drive, env_kok, "projeler")
                        if not pk:
                            raise RuntimeError("envanter projeler klasoru olusturulamadi")
                        parent = self._env_drive_klasor_veya_olustur(drive, pk, hedef)
                    if not parent:
                        raise RuntimeError(f"envanter hedef klasoru olusturulamadi: {hedef}")
                    plan.append((parent, icerik, f"kendi:{hedef}"))
                except Exception as e:
                    self._env_log(f"[EnvSync] Hedef hazirlanamadi ({hedef}): {e}")
                    kurulum_basarisiz += 1
        else:
            kurulum_basarisiz = sum(
                1 for h in self._env_yerel_hedefler()
                if self._env_yerel_icerik(h) is not None
            )
        for klasor_id, hedef in self._env_paylasim_hedefleri():
            icerik = self._env_yerel_icerik(hedef)
            if icerik is None:
                continue
            if hedef in basarisiz:
                atlanan += 1
                self._env_log(
                    f"[EnvSync] Pull tutulamadi, yazim atlandi (paylasim:{hedef})"
                )
                continue
            plan.append((klasor_id, icerik, f"paylasim:{hedef}"))
        gorulen = {}
        for parent, icerik, etiket in plan:
            if parent not in gorulen:
                gorulen[parent] = (icerik, etiket)
        basarili = 0
        for parent, (icerik, etiket) in gorulen.items():
            try:
                self._env_drive_json_yukle(drive, parent, "envanter.json", icerik)
                basarili += 1
            except Exception as e:
                self._env_log(f"[EnvSync] Hedef yukleme hatasi ({etiket}): {e}")
        if basarili:
            try:
                self._env_paylasim_reflerini_tazele(drive, env_kok)
            except Exception as e:
                self._env_log(f"[EnvSync] Ref tazeleme hatasi: {e}")
        return basarili, len(gorulen) + kurulum_basarisiz + atlanan

    @pyqtSlot()
    def esitle_envanter(self):
        with self._env_kilit:
            if self._env_durum.get("senkron") or self._env_durum.get("arka_plan"):
                # Guard yutmasın: çalışan iş bitince TETİK bir kez tekrar çalışsın
                self._env_durum["bekleyen_esitleme"] = True
                return
            self._env_durum["senkron"] = True
            self._env_durum["senkron_baslangic"] = time.time()
            self._env_durum["senkron_asim_loglandi"] = False
            self._env_durum["offline"] = False
        try:
            # Dashboard hatası bayrak sızdırmamalı (bayrak burada set edildi;
            # istisna Thread.start yolunu atlamamalı)
            self._send_dashboard_data(self.main_window._active_pid)
        except Exception as e:
            self._env_log(f"[EnvSync] Dashboard guncelleme hatasi: {e}")
        try:
            threading.Thread(target=self._esitle_envanter_calistir, daemon=True).start()
        except Exception as e:
            with self._env_kilit:
                self._env_durum["senkron"] = False
            self._env_log(f"[EnvSync] Thread baslatma hatasi: {e}")
            # Start hatasında bekleyen tetik yutulmasın
            self._env_bekleyenleri_tetikle()

    def _esitle_envanter_calistir(self):
        pid = None
        try:
            # pid okuması try İÇİNDE: istisnada finally çalışsın, bayrak takılmasın
            pid = self.main_window._active_pid
            drive = getattr(self.main_window, "drive", None)
            if not drive or not getattr(drive, "service", None) or not getattr(drive, "folder_id", None):
                self._env_offline_isaretle()
                return
            try:
                _, basarisiz = self._env_remote_cek_ve_birlestir(drive)
            except Exception as e:
                self._env_offline_isaretle(f"[EnvSync] Cekme hatasi: {e}")
                return
            try:
                # Pull tutulamayan hedeflere yazma (kısmi pull → uzak kayıt silinmesin)
                basarili, toplam = self._env_remote_yukle(drive, basarisiz)
            except Exception as e:
                self._env_offline_isaretle(f"[EnvSync] Yukleme hatasi: {e}")
                return
            if toplam and not basarili:
                self._env_offline_isaretle(
                    f"[EnvSync] Yukleme hedeflerinin tamami basarisiz ({toplam})"
                )
                return
            with self._env_kilit:
                self._env_durum["offline"] = False
                self._env_durum["son_esitleme"] = datetime.datetime.now().isoformat(timespec="seconds")
        finally:
            with self._env_kilit:
                self._env_durum["senkron"] = False
            # QTimer tek thread'den çalışmaz → ana thread'e taşı
            self._dashboard_anathreade(pid)
            self._env_bekleyenleri_tetikle()

    @pyqtSlot()
    def envantere_gir(self):
        self.esitle_envanter()

    @pyqtSlot()
    def envanter_arka_plan_cek(self):
        if not self._env_cevrimici_mi():
            return
        with self._env_kilit:
            if self._env_durum.get("senkron") or self._env_durum.get("arka_plan"):
                # Guard yutmasın: çalışan iş bitince TETİK bir kez tekrar çalışsın
                self._env_durum["bekleyen_arka_plan"] = True
                return
            self._env_durum["arka_plan"] = True
            self._env_durum["arka_plan_baslangic"] = time.time()
            self._env_durum["arka_plan_asim_loglandi"] = False
        try:
            threading.Thread(target=self._env_arka_plan_calistir, daemon=True).start()
        except Exception as e:
            # Thread açılamadı → bayrak takılı kalmasın
            with self._env_kilit:
                self._env_durum["arka_plan"] = False
            self._env_log(f"[EnvPull] Thread baslatma hatasi: {e}")
            # Start hatasında bekleyen tetik yutulmasın
            self._env_bekleyenleri_tetikle()

    def _env_arka_plan_calistir(self):
        pid = None
        try:
            # pid okuması try İÇİNDE: istisnada finally çalışsın, bayrak takılmasın
            pid = self.main_window._active_pid
            drive = getattr(self.main_window, "drive", None)
            if not drive or not getattr(drive, "service", None) or not getattr(drive, "folder_id", None):
                return
            degisti, _ = self._env_remote_cek_ve_birlestir(drive)
            if degisti:
                # QTimer tek thread'den çalışmaz → ana thread'e taşı
                self._dashboard_anathreade(pid)
        except Exception as e:
            self._env_log(f"[EnvPull] {e}")
        finally:
            with self._env_kilit:
                self._env_durum["arka_plan"] = False
            self._env_bekleyenleri_tetikle()

    def _env_bekleyenleri_tetikle(self):
        """Guard'a takılan tetikleri BİR KEZ okuyup sıfırlar ve yeniden çağırır.

        Worker thread'den çağrılır; yeniden tetikleme ana thread'e
        invokeMethod ile kuyruklanır. Okuyup sıfırladığı için sonsuz döngü yok.
        """
        with self._env_kilit:
            esitle = bool(self._env_durum.pop("bekleyen_esitleme", False))
            arka = bool(self._env_durum.pop("bekleyen_arka_plan", False))
        if esitle:
            try:
                QMetaObject.invokeMethod(self, "esitle_envanter", Qt.QueuedConnection)
            except Exception:
                pass
        if arka:
            try:
                QMetaObject.invokeMethod(self, "envanter_arka_plan_cek", Qt.QueuedConnection)
            except Exception:
                pass

    def _dashboard_anathreade(self, pid):
        """Worker thread'den dashboard gönderimini ana thread'e kuyruklar."""
        try:
            QMetaObject.invokeMethod(
                self, "_dashboard_gonder", Qt.QueuedConnection,
                Q_ARG(str, str(pid or "")),
            )
        except Exception:
            pass

    @pyqtSlot(str)
    def _dashboard_gonder(self, pid):
        """Ana thread slotu: dashboard verisini gönderir (web_view/JS güvenliği)."""
        try:
            self._send_dashboard_data(pid or None)
        except Exception:
            pass

    @pyqtSlot(str, str)
    def _bildirim_gonder(self, baslik, mesaj):
        """Ana thread slotu: sistem bildirimini güvenli şekilde iletir."""
        try:
            sistem_bildirimi(baslik, mesaj)
        except Exception:
            pass

    def prosedur_stok_dus(self, proje_pid, malzemeler, kullanici_projeleri=None):
        if not proje_pid or not isinstance(malzemeler, list):
            return []
        if kullanici_projeleri is None:
            kullanici_projeleri = self._kullanici_proje_kumeleri()
        elif isinstance(kullanici_projeleri, (list, tuple)):
            kullanici_projeleri = set(str(x) for x in kullanici_projeleri)
        ensure_migrated(self.main_window.projeler)

        # 1. Aşama: Dry-run / Validasyon (önce tüm miktarları ve birimleri doğrula)
        planlanan = []
        kullanilan_eid: set[str] = set()
        for m in malzemeler:
            if not isinstance(m, dict):
                continue
            ad = str(m.get("name") or m.get("ad") or "").strip()
            env_id = str(m.get("env_id") or m.get("eid") or "").strip()
            if not ad and not env_id:
                continue
            # Aynı kayıt aynı düşürme çağrısında ikinci kez işlenmez
            if env_id and env_id in kullanilan_eid:
                continue
            ham = m.get("amount", m.get("miktar"))
            if ham is None or str(ham).strip() == "":
                planlanan.append({
                    "tip": "eksik",
                    "ad": ad or env_id,
                })
                continue
            try:
                miktar = float(str(ham).strip().replace(",", "."))
                if not math.isfinite(miktar) or miktar < 0:
                    raise ValueError("geçersiz")
            except (TypeError, ValueError):
                planlanan.append({
                    "tip": "gecersiz",
                    "ad": ad or env_id,
                })
                continue
            birim = str(m.get("unit") or m.get("birim") or "")
            hedef = es.dusme_hedefi(str(proje_pid), env_id, ad, kullanici_projeleri)
            if not hedef:
                planlanan.append({
                    "tip": "bulunamadi",
                    "ad": ad or env_id,
                })
                continue
            kayit, yol = hedef
            bulunan_eid = str(kayit.get("eid") or "")
            if bulunan_eid and bulunan_eid in kullanilan_eid:
                continue
            if bulunan_eid:
                kullanilan_eid.add(bulunan_eid)
            try:
                onceki = float(str(kayit.get("miktar") or 0).strip().replace(",", "."))
            except (TypeError, ValueError):
                onceki = 0.0

            # Birim uyumu kontrolü (dry-run)
            try:
                es._birim_donusumu(miktar, birim, kayit.get("birim") or "")
            except (TypeError, ValueError):
                planlanan.append({
                    "tip": "uyumsuz_birim",
                    "ad": kayit.get("ad") or ad,
                    "onceki": onceki,
                })
                continue

            planlanan.append({
                "tip": "azalt",
                "yol": yol,
                "kayit": kayit,
                "ad": kayit.get("ad") or ad,
                "miktar": miktar,
                "birim": birim,
                "onceki": onceki,
            })

        # 2. Aşama: Gerçek Düşüm
        sonuclar = []
        dustu = False
        for item in planlanan:
            tip = item["tip"]
            if tip in ("eksik", "gecersiz"):
                sonuclar.append({
                    "ad": item["ad"], "dusulen": 0.0, "kalan": None,
                    "kisitli": False, "bulunamadi": True, "eksik": True,
                })
            elif tip == "bulunamadi":
                sonuclar.append({
                    "ad": item["ad"], "dusulen": 0.0, "kalan": None,
                    "kisitli": False, "bulunamadi": True,
                })
            elif tip == "uyumsuz_birim":
                sonuclar.append({
                    "ad": item["ad"], "dusulen": 0.0, "kalan": item["onceki"],
                    "kisitli": False, "bulunamadi": True,
                })
            elif tip == "azalt":
                try:
                    azalt_sonuc = es.azalt(item["yol"], str(item["kayit"].get("eid") or ""), item["miktar"], item["birim"])
                    yeni = float(azalt_sonuc.get("yeni_miktar") or 0.0)
                    sonuclar.append({
                        "ad": item["ad"],
                        "dusulen": round(item["onceki"] - yeni, 6),
                        "kalan": yeni,
                        "kisitli": bool(azalt_sonuc.get("kisitli")),
                        "bulunamadi": False,
                    })
                    self._env_bastirma_sifirla(azalt_sonuc.get("kayit"))
                    dustu = True
                except (TypeError, ValueError):
                    sonuclar.append({
                        "ad": item["ad"], "dusulen": 0.0, "kalan": item["onceki"],
                        "kisitli": False, "bulunamadi": True,
                    })

        if dustu:
            self._envanter_guncelle_sync()
        return sonuclar

    @pyqtSlot(str, str, result=str)
    def prosedur_stok_dus_html(self, proje_pid, malzemeler_json):
        import json
        try:
            malzemeler = json.loads(malzemeler_json or "[]")
        except Exception:
            malzemeler = []
        if not isinstance(malzemeler, list):
            malzemeler = []
        # Yetki: proje kullanıcı kümelerinde olmalı (yetkisiz → [])
        try:
            kume = self._kullanici_proje_kumeleri()
            if str(proje_pid or "") not in {str(x) for x in kume}:
                return json.dumps([], ensure_ascii=False)
        except Exception:
            pass
        sonuclar = self.prosedur_stok_dus(proje_pid, malzemeler)
        return json.dumps(sonuclar or [], ensure_ascii=False)

    @pyqtSlot()
    def request_data(self):
        self._send_dashboard_data(self.main_window._active_pid)

    @pyqtSlot(str, str)
    def open_comments(self, target, highlight_text):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        entry = next((e for e in p.get("dosyalar", []) if e.get("name") == target), None)
        if entry:
            from PyQt5.QtCore import QTimer
            QTimer.singleShot(100, lambda: self._show_comments(entry, highlight_text))
            
    def _show_comments(self, entry, highlight_text):
        # We can look it up in globals since it's defined later in the same file
        DialogClass = globals().get("DosyaYorumlariDialog")
        if DialogClass:
            dlg = DialogClass(entry, self.main_window, highlight_text=highlight_text)
            dlg.exec_()

    def _send_dashboard_data(self, pid=None):
        if pid and pid in self.main_window.projeler:
            p = self.main_window.projeler[pid]
            stats = {
                "total_files": len(p.get("dosyalar", [])),
                "pending_tasks": sum(1 for t in p.get("todo_list", []) if not t.get("completed")),
                "active_project_name": p.get("ad", "Bilinmeyen Proje")
            }
            recent_files = []
            for d in p.get("dosyalar", []):
                if d.get("type") == "file":
                    mtime = 0
                    if "path" in d and os.path.exists(d["path"]):
                        try:
                            mtime = os.path.getmtime(d["path"])
                        except Exception:
                            pass
                    recent_files.append({"name": d.get("name", "Bilinmeyen"), "type": "Dosya", "project_name": p.get("ad"), "project_id": pid, "mtime": mtime})
            recent_files.sort(key=lambda x: x["mtime"], reverse=True)
        else:
            stats = {
                "total_files": sum(len(p.get("dosyalar", [])) for p in self.main_window.projeler.values() if p.get("durum", "Aktif") == "Aktif"),
                "pending_tasks": sum(1 for p in self.main_window.projeler.values() for t in p.get("todo_list", []) if not t.get("completed")),
                "active_project_name": "Genel Çalışma Alanı"
            }
            recent_files = []
        
        projects = []
        for _pid, _p in self.main_window.projeler.items():
            pending = sum(1 for t in _p.get("todo_list", []) if not t.get("completed"))
            folders = [{"id": f["id"], "name": f["name"], "parent": f.get("parent", "")} for f in _p.get("dosyalar", []) if f.get("type") == "folder"]
            projects.append({"id": _pid, "ad": _p.get("ad", ""), "baslangic": _p.get("baslangic", ""), "pending_tasks": pending, "folders": folders})
        projects.sort(key=lambda x: x.get("baslangic", "") or "", reverse=True)
        
        islem_gecmisi = []
        project_files = []
        active_project = None
        ensure_migrated(self.main_window.projeler)
        kullanici_adi = self._kullanici_adi()
        kullanici_projeleri = self._kullanici_proje_kumeleri()
        tum_envanter_tumu = self._env_tumunu(silinmis=True)
        aktif_envanter = {eid: k for eid, k in tum_envanter_tumu.items() if not k.get("silindi")}
        gorunur_envanter = self._gorunur_envanterler(pid, kullanici_adi, kullanici_projeleri, kayitlar=aktif_envanter)
        # P4: aktif proje değiştiyse veya kayıt artık görünmüyorsa detayı temizle
        if self._son_envanter_detay is not None:
            detay_kayit = (self._son_envanter_detay or {}).get("kayit") or {}
            detay_eid = str(detay_kayit.get("eid") or "")
            mevcut = tum_envanter_tumu.get(detay_eid) if detay_eid else None
            if (
                (self._son_detay_pid is not None and str(pid or "") != str(self._son_detay_pid))
                or mevcut is None
                or not self._gorunur_mu(mevcut, pid)
            ):
                self._son_envanter_detay = None
                self._son_detay_pid = None
        if pid and pid in self.main_window.projeler:
            p = self.main_window.projeler[pid]
            lab_defteri = p.get("lab_defteri") or []
            if lab_defteri_sirala_ve_duzelt(lab_defteri):
                p["lab_defteri"] = lab_defteri
                self.main_window._proje_guncelle_sync(p)
            islem_gecmisi = p.get("islem_gecmisi", [])
            project_files = p.get("dosyalar", [])
            uyeler = p.get("uyeler") or string_to_uyeler(p.get("arastirmacilar", ""))
            kendi_adim = _kendi_adim(self.main_window)
            arastirmacilar_str = _unvansiz_metin(
                display_liste(uyeler)
                or _metin_deger(self.main_window.get_dynamic_arastirmacilar(p.get("arastirmacilar", "Ben")))
            )
            active_project = {
                "id": p.get("id", ""),
                "ad": p.get("ad", ""),
                "baslangic": p.get("baslangic", ""),
                "arastirmacilar": arastirmacilar_str,
                "atanabilir_kisiler": _atanabilir_kisiler(uyeler, arastirmacilar_str, kendi_adim),
                "uyeler": uyeler,
                "envanter": gorunur_envanter,
                "prosedurler": self._normalize_prosedurler(p),
                "lab_defteri": p.get("lab_defteri", []),
                "deneyler": [
                    {**d, "duzenekler": normalize_duzenekler(d, project_files)}
                    if isinstance(d, dict) else d
                    for d in (p.get("deneyler") or p.get("experiments") or [])
                ],
                "ornekler": p.get("ornekler", []),
                "todo_list": p.get("todo_list", []),
            }

        user_profile = {
            "title": self.main_window.ayarlar.get("user_title", "Dr."),
            "name": self.main_window.ayarlar.get("user_name", "Araştırmacı"),
            "orcid": self.main_window.ayarlar.get("user_orcid", ""),
            "institute": self.main_window.ayarlar.get("user_institute", "")
        }

        drive_status = {
            "connected": bool(self.main_window.drive and self.main_window.drive.service),
            "email": self._get_drive_email()
        }

        active_locks = list(self.main_window.active_locks.keys()) if hasattr(self.main_window, 'active_locks') else []

        import json
        # Tek snapshot: üç ayrı okuma bayraklar arasında tutarsızlık yaratır
        envanter_durum = self._env_durum_al()
        data = {
            "stats": stats,
            "projects": projects,
            "recent_files": recent_files,
            "active_pid": pid,
            "islem_gecmisi": islem_gecmisi,
            "project_files": project_files,
            "active_project": active_project,
            "envanter": gorunur_envanter,
            "user_profile": user_profile,
            "drive_status": drive_status,
            "onboarding_done": self.main_window.ayarlar.get("onboarding_done", False),
            "encryption_enabled": self.main_window.ayarlar.get("encryption_enabled", True),
            "active_locks": active_locks,
            "envanter_durum": envanter_durum,
            "envanter_guncel": bool(envanter_durum.get("son_esitleme")) and not bool(envanter_durum.get("offline")),
            "envanter_uyarilari": self._gorunur_uyarilar(pid, gorunur=gorunur_envanter),
            "envanter_detay": self._son_envanter_detay
        }
        self.update_data.emit(json.dumps(data))
        if pid != self._ai_last_chat_pid:
            self._ai_last_chat_pid = pid
            try:
                self.get_darwin_chat_state()
            except Exception:
                pass

    @pyqtSlot(str, str, str, str)
    def save_profile(self, title, name, orcid, institute):
        old_name = self.main_window.ayarlar.get("user_name", "").strip()
        self.main_window.ayarlar["user_title"] = title
        self.main_window.ayarlar["user_name"] = name
        self.main_window.ayarlar["user_orcid"] = orcid
        self.main_window.ayarlar["user_institute"] = institute
        ayarlari_kaydet(self.main_window.ayarlar)
        
        current_name = name.strip()
        if current_name or old_name:
            match_target = old_name if old_name else current_name
            storage_display = self.main_window.get_user_display_name()
            for pid, p in list(self.main_window.projeler.items()):
                guncellendi = False
                arastirmacilar_str = p.get("arastirmacilar", "")
                if arastirmacilar_str and match_target in arastirmacilar_str:
                    parcalar = [x.strip() for x in arastirmacilar_str.split(",") if x.strip()]
                    yeni_parcalar = [
                        storage_display if match_target in parca else parca
                        for parca in parcalar
                    ]
                    yeni_arastirmacilar = ", ".join(dict.fromkeys(yeni_parcalar))
                    if yeni_arastirmacilar != arastirmacilar_str:
                        p["arastirmacilar"] = yeni_arastirmacilar
                        guncellendi = True
                uyeler = p.get("uyeler")
                if uyeler:
                    for u in uyeler:
                        if not isinstance(u, dict):
                            continue
                        u_ad = str(u.get("ad", "") or "")
                        u_unvan = str(u.get("unvan", "") or "")
                        eslesti = (
                            (bool(match_target) and match_target in u_ad)
                            or ad_eslesir(u_ad, match_target)
                            or ad_eslesir(f"{u_unvan} {u_ad}".strip(), match_target)
                        )
                        if not eslesti:
                            continue
                        if u.get("unvan") != title:
                            u["unvan"] = title
                            guncellendi = True
                        if current_name and u.get("ad") != current_name:
                            u["ad"] = current_name
                            guncellendi = True
                if guncellendi:
                    self.main_window._proje_guncelle_sync(p)
                        
        self._send_dashboard_data(self.main_window._active_pid)

    @pyqtSlot(str)
    def join_shared_project(self, code):
        code = (code or "").strip()
        if not code:
            return
        if not getattr(self.main_window, "drive", None) or not getattr(self.main_window.drive, "service", None):
            sistem_bildirimi("Uyarı", "Drive Girişi yapmalısınız.")
            return

        fid, otp = parse_share_join_code(code)
        if not fid or not otp:
            sistem_bildirimi("Hata", "Geçersiz katılım kodu formatı.\nKodu doğru kopyaladığınızdan emin olun.")
            return

        sistem_bildirimi("Katılım Başladı", "Drive üzerinde proje aranıyor ve şifreler çözülüyor...")

        def worker():
            json_data = self._do_join_project(
                code,
                self.main_window.drive,
                self.main_window.keyring_mgr,
                self.main_window.log_ekle,
                self.main_window.projeler,
                signal=self.share_signals.join_ready,
            )
            if not json_data:
                # QTimer.singleShot worker thread'den hiç çalışmaz → ana thread slotu
                hata_mesaji = (
                    "Katılım başarısız.\n"
                    "Drive'a giriş yaptığınızdan ve kodun doğru olduğundan emin olun."
                )
                try:
                    QMetaObject.invokeMethod(
                        self, "_bildirim_gonder", Qt.QueuedConnection,
                        Q_ARG(str, "Hata"), Q_ARG(str, hata_mesaji),
                    )
                except Exception:
                    pass

        threading.Thread(target=worker, daemon=True).start()

    @pyqtSlot(result=bool)
    def is_darwin_online(self):
        try:
            return self._ai_has_external_config()
        except Exception:
            return False

    @pyqtSlot()
    def open_dashboard(self):
        self._send_dashboard_data(self.main_window._active_pid)
        if hasattr(self.main_window, 'web_view'):
            self.main_window.stack.setCurrentWidget(self.main_window.web_view)

    @pyqtSlot()
    def open_settings(self):
        self.main_window._ayarlar()

    @pyqtSlot()
    def drive_login(self):
        if not getattr(self.main_window, 'drive', None):
            QTimer.singleShot(0, lambda: ModernMessageBox.warning(self.main_window, "Drive", "Drive modülü yüklenemedi."))
            return
        
        def _actual():
            try:
                from PyQt5.QtCore import Qt
                from PyQt5.QtWidgets import QApplication
                QApplication.setOverrideCursor(Qt.WaitCursor)
                try:
                    if hasattr(self.main_window, 'bg_sync_manager'):
                        self.main_window.bg_sync_manager.pause_flag = True
                    result = self.main_window.drive.giris_yap(force=False)
                    if not result:
                        result = self.main_window.drive.giris_yap(force=True)
                finally:
                    if hasattr(self.main_window, 'bg_sync_manager'):
                        self.main_window.bg_sync_manager.pause_flag = False
                    QApplication.restoreOverrideCursor()
                if result:
                    self.main_window.ayarlar["drive_api_aktif"] = True
                    try:
                        ayarlari_kaydet(self.main_window.ayarlar)
                    except Exception:
                        pass
                    ModernMessageBox.information(self.main_window, "Drive", "Google Drive'a başarıyla bağlanıldı!")
                    self._refresh_drive_email()
                    self._send_dashboard_data(self.main_window._active_pid)
                    # Yeni makinede yerel proje listesi BOŞTUR: girişten hemen
                    # sonra projeleri çek (LabMate_Mine.json + sharedWithMe +
                    # kendi kök). QTimer → UI thread → drive_projeleri_cek
                    # kendi arka plan thread'ini başlatır (UI bloklanmaz).
                    QTimer.singleShot(0, self._drive_projeleri_cek_tetikle)
                else:
                    ModernMessageBox.warning(self.main_window, "Drive", "Drive'a bağlanılamadı. Konsol çıktısına bakın.")
            except Exception as e:
                from PyQt5.QtWidgets import QApplication
                QApplication.restoreOverrideCursor()
                import traceback
                traceback.print_exc()
                _err = str(e)
                QTimer.singleShot(0, lambda _msg=_err: ModernMessageBox.warning(self.main_window, "Drive", f"Drive giriş hatası: {_msg}"))
        
        QTimer.singleShot(0, _actual)

    def _drive_projeleri_cek_tetikle(self):
        """Drive girişinden sonra proje çekmeyi UI thread'inde tetikler.

        ``drive_projeleri_cek`` kilitli/re-entrant değil: zaten çalışıyorsa
        sessizce atlar; işi kendi arka plan thread'ine devreder.
        """
        cek = getattr(self.main_window, "drive_projeleri_cek", None)
        if callable(cek):
            cek()

    @pyqtSlot()
    def drive_logout(self):
        if self.main_window.drive:
            if hasattr(self.main_window, 'bg_sync_manager'):
                self.main_window.bg_sync_manager.pause_flag = True
            try:
                if self.main_window.drive.cikis_yap():
                    self.main_window.ayarlar["drive_api_aktif"] = False
                    try:
                        ayarlari_kaydet(self.main_window.ayarlar)
                    except Exception:
                        pass
                    from PyQt5.QtCore import QTimer
                    QTimer.singleShot(0, lambda: self._send_dashboard_data(self.main_window._active_pid))
            finally:
                if hasattr(self.main_window, 'bg_sync_manager'):
                    self.main_window.bg_sync_manager.pause_flag = False

    def _get_drive_email(self):
        try:
            if self.main_window.drive:
                return getattr(self.main_window.drive, '_cached_email', "-")
        except Exception:
            pass
        return "-"

    def _refresh_drive_email(self):
        email = self._get_drive_email()
        if hasattr(self.main_window, '_drive_email_cache'):
            self.main_window._drive_email_cache = email
        return email

    @pyqtSlot()
    def upload_global_training_file(self):
        import shutil
        fname, _ = QFileDialog.getOpenFileName(
            self.main_window, 
            "Darwin İçin Global Eğitim Dosyası Seç", 
            "", 
            "Belgeler (*.pdf *.docx *.txt *.csv *.xlsx *.md)"
        )
        if fname:
            target_dir = os.path.expanduser("~/.mali/labmate/brain_global_docs")
            os.makedirs(target_dir, exist_ok=True)
            target_path = os.path.join(target_dir, os.path.basename(fname))
            try:
                shutil.copy2(fname, target_path)
                ModernMessageBox.information(self.main_window, "Başarılı", f"Dosya global hafızaya eklendi:\n{os.path.basename(fname)}\n\nDarwin dosyayı arka planda analiz edecek.")
                if hasattr(self.main_window, 'labmate_engine') and self.main_window.labmate_engine:
                    import threading
                    if self.main_window.ayarlar.get("rag_otomatik_egitim", False):
                        threading.Thread(target=self.main_window.labmate_engine.sync_global_knowledge, daemon=True).start()
            except Exception as e:
                ModernMessageBox.warning(self.main_window, "Hata", f"Dosya kopyalanamadı:\n{e}")


    @pyqtSlot()
    def open_projects(self):
        self.open_dashboard()

    @pyqtSlot()
    def create_project(self):
        self.main_window._yeni_proje()
        if self.main_window._active_pid:
            self._send_dashboard_data(self.main_window._active_pid)
        else:
            self.request_data()

    @pyqtSlot(str)
    def open_project_detail(self, pid):
        p = self.main_window.projeler.get(pid)
        if not p: return
        self.main_window._active_pid = pid
        # RAG otomatik eğitim kapalıysa (varsayılan False) proje açılışında
        # indeksleme/eğitim tetiklenmez — kullanıcı açıkça açana kadar yok.
        if self.main_window.ayarlar.get("rag_otomatik_egitim", False):
            self.main_window._bg_index_project_docs(p)
        self.main_window._bg_fetch_locks(p)
        # ── Faz 5.5 madde 4: proje açılışında async JSON pull ──
        # (başka araştırmacının paylaşılan klasöründeki güncel meta çekilir;
        #  pull sonrası _projeler_yuklendi → dashboard otomatik yenilenir)
        pull = getattr(self.main_window, "_pull_proje_json_async", None)
        if callable(pull):
            pull(pid, refresh_ui=True)
        self._send_dashboard_data(pid)

    @pyqtSlot(str)
    def update_project_status(self, durum):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        p["durum"] = durum
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)

    @pyqtSlot()
    def share_project(self):
        pid = self.main_window._active_pid
        if not pid: return
        self.main_window._share_project_dialog(pid)

    @pyqtSlot(str)
    def open_file_by_id(self, file_id):
        """Dosyayı id ile açar; yerel kopya yoksa Drive'dan indirir.

        Pull ile gelen path'ler yabancı makineye ait olabilir
        (C:\\Users\\Eren\\...); ham path asla doğrudan açılmaz.
        """
        pid = self.main_window._active_pid
        p = self.main_window.projeler.get(pid) if pid else None
        entry = None
        if p:
            for d in p.get("dosyalar", []):
                if d.get("id") == file_id:
                    entry = d
                    break
        if not entry or entry.get("type") == "folder":
            ModernMessageBox.warning(self.main_window, "Hata", "Dosya bulunamadı!")
            return

        def _resolve_and_open():
            from PyQt5.QtWidgets import QApplication
            QApplication.processEvents()
            local = self._ensure_local_file(entry, p)
            if not local:
                ModernMessageBox.warning(
                    self.main_window, "Hata",
                    "Dosya diskte yok ve Drive'dan da indirilemedi!"
                )
                return
            self._open_resolved_path(local, file_id)

        from PyQt5.QtCore import QTimer
        QTimer.singleShot(0, _resolve_and_open)

    def _ensure_local_file(self, entry, project=None):
        """entry için kullanılabilir yerel yolu döner; yoksa Drive'dan indirir."""
        from core.drive import is_usable_local_path, local_cache_target
        path = entry.get("path")
        if is_usable_local_path(path):
            return path

        did = entry.get("drive_id")
        drive = getattr(self.main_window, "drive", None)
        if not did or not getattr(drive, "service", None):
            return None

        data = None
        try:
            from PyQt5.QtWidgets import QApplication
            QApplication.processEvents()
            data = drive.download_file_head(did)
            QApplication.processEvents()
        except Exception as e:
            self.main_window.log_ekle(f"[Ac] Drive indirme hatasi: {e}")
        if not data:
            return None

        target = local_cache_target(path, entry.get("name"), UPLOADS_DIR)
        try:
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with open(target, "wb") as f:
                f.write(data)
        except OSError as e:
            self.main_window.log_ekle(f"[Ac] Yerel yazma hatasi: {e}")
            return None

        entry["path"] = target
        entry["is_evicted"] = False
        # cloud mtime koru: yoksa dosya "yerel daha yeni" görünür ve arka plan
        # senkron içerik aynıyken 'Yerel sürüm buluta yükleniyor' döngüsüne girer.
        try:
            meta = drive.get_file_metadata(did, fields="id, modifiedTime")
            if meta and isinstance(meta, dict):
                from core.drive import apply_cloud_mtime
                apply_cloud_mtime(target, meta.get("modifiedTime"))
        except Exception:
            pass
        if project is not None:
            try:
                from PyQt5.QtCore import QTimer
                QTimer.singleShot(0, lambda: self.main_window._proje_guncelle_sync(project))
            except Exception:
                pass
        self.main_window.log_ekle(f"[Ac] Dosya Drive'dan indirildi: {entry.get('name')}")
        return target

    def _open_resolved_path(self, path, file_id=None):
        import subprocess
        if not path or not os.path.isfile(path):
            ModernMessageBox.warning(self.main_window, "Hata", "Dosya bulunamadı!")
            return

        ext = os.path.splitext(path)[1].lower()
        if ext in {".sh", ".exe", ".bat", ".cmd", ".desktop", ".vbs"}:
            if hasattr(self.main_window, "log_ekle"):
                self.main_window.log_ekle(f"[Güvenlik] Tehlikeli yürütülebilir dosya açılması engellendi: {path}")
            ModernMessageBox.warning(self.main_window, "Güvenlik Uyarısı", f"Güvenlik nedeniyle bu dosya türü ({ext}) doğrudan açılamaz!")
            return
        if file_id:
            try:
                for d in (self.main_window.projeler.get(self.main_window._active_pid) or {}).get("dosyalar", []):
                    if d.get("id") == file_id:
                        import datetime as _dt
                        d["last_opened_at"] = _dt.datetime.now().isoformat()
                        d["access_count"] = int(d.get("access_count") or 0) + 1
                        break
            except Exception:
                pass

        if path.lower().endswith(".tex"):
            from latex_editor import LaTeXEditorWindow
            if not hasattr(self.main_window, "active_latex_editors"):
                self.main_window.active_latex_editors = {}
            abs_yol = os.path.abspath(path)
            if abs_yol in self.main_window.active_latex_editors:
                self.main_window.active_latex_editors[abs_yol].raise_()
                self.main_window.active_latex_editors[abs_yol].activateWindow()
            else:
                pid = getattr(self.main_window, '_active_pid', None)
                proj = self.main_window.projeler.get(pid) if pid and hasattr(self.main_window, 'projeler') else {}
                editor = LaTeXEditorWindow(parent=self.main_window, file_path=path, project_data=proj)
                self.main_window.active_latex_editors[abs_yol] = editor
                editor.show()
            return

        try:
            if os.name == 'nt':
                os.startfile(path)
            elif sys.platform == 'darwin':
                subprocess.Popen(["open", path])
            else:
                subprocess.Popen(["xdg-open", path])
        except Exception as e:
            ModernMessageBox.warning(self.main_window, "Hata", f"Dosya açılamadı:\\n{e}")

    @pyqtSlot(str)
    def open_file_native(self, path):
        def do_open():
            from core.drive import is_usable_local_path
            if not is_usable_local_path(path):
                # Yabancı/eksik path → aktif projede id/drive_id ile çözümle
                pid = self.main_window._active_pid
                p = self.main_window.projeler.get(pid) if pid else None
                entry = None
                if p:
                    for d in p.get("dosyalar", []):
                        if d.get("id") and d.get("path") == path:
                            entry = d
                            break
                        if d.get("type") == "file" and os.path.basename(str(d.get("path") or "").replace("\\", "/")) == os.path.basename(str(path or "").replace("\\", "/")):
                            entry = d
                            break
                if entry:
                    from PyQt5.QtWidgets import QApplication
                    QApplication.processEvents()
                    local = self._ensure_local_file(entry, p)
                    if local:
                        self._open_resolved_path(local, entry.get("id"))
                        return
                    ModernMessageBox.warning(self.main_window, "Hata", "Dosya bulunamadı!")
                    return
                ModernMessageBox.warning(self.main_window, "Hata", "Dosya bulunamadı!")
                return
            self._open_resolved_path(path)
        from PyQt5.QtCore import QTimer
        QTimer.singleShot(0, do_open)

    @pyqtSlot(str, str, object)
    def _dosya_kopya_bitti_uygula(self, pid, parent_id, eklenecekler):
        p = self.main_window.projeler.get(pid)
        if not p:
            self.emit_upload_progress({
                "active": False, "stage": "done", "file_name": "",
                "file_index": 0, "total_files": 0, "loaded_bytes": 0,
                "total_bytes": 0, "percent": 100,
            })
            return
        if eklenecekler:
            p.setdefault("dosyalar", []).extend(eklenecekler)
            for _entry in eklenecekler:
                try:
                    doc_rag.enqueue_index_file(p, UPLOADS_DIR, _entry)
                except Exception:
                    pass
        drive_aktif = bool(getattr(self.main_window, "ayarlar", {}).get("drive_api_aktif"))
        if drive_aktif and eklenecekler:
            self.emit_upload_progress({
                "active": True,
                "stage": "queued",
                "file_name": eklenecekler[0].get("name", ""),
                "file_index": 1,
                "total_files": len(eklenecekler),
                "loaded_bytes": 0,
                "total_bytes": 0,
                "percent": 0,
            })
        else:
            last_name = eklenecekler[-1].get("name", "") if eklenecekler else ""
            tot = len(eklenecekler)
            self.emit_upload_progress({
                "active": False,
                "stage": "done",
                "file_name": last_name,
                "file_index": tot,
                "total_files": tot,
                "loaded_bytes": 0,
                "total_bytes": 0,
                "percent": 100,
            })
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)

    @pyqtSlot(str)
    def add_file(self, parent_id=""):
        def do_add():
            pid = self.main_window._active_pid
            if not pid: return
            p = self.main_window.projeler.get(pid)
            if not p: return
            from PyQt5.QtWidgets import QFileDialog
            import uuid, os, shutil
            files, _ = QFileDialog.getOpenFileNames(self.main_window, "Dosya Seç")
            if not files: return
            UPLOADS_DIR = os.path.join(BASE_DIR, "uploads")
            os.makedirs(UPLOADS_DIR, exist_ok=True)

            def _copy_worker():
                eklenecekler = []
                total_files = len(files)
                chunk_size = 4 * 1024 * 1024
                for idx, y in enumerate(files):
                    basename = os.path.basename(y)
                    ext = os.path.splitext(y)[1]
                    unique_name = f"{uuid.uuid4().hex[:12]}{ext}"
                    local_copy_path = os.path.join(UPLOADS_DIR, unique_name)
                    try:
                        total_bytes = os.path.getsize(y)
                    except Exception:
                        total_bytes = 0
                    self.emit_upload_progress({
                        "active": True,
                        "stage": "copying",
                        "file_name": basename,
                        "file_index": idx + 1,
                        "total_files": total_files,
                        "loaded_bytes": 0,
                        "total_bytes": total_bytes,
                        "percent": 0,
                    })
                    copied = 0
                    last_pct = 0
                    try:
                        with open(y, "rb") as src, open(local_copy_path, "wb") as dst:
                            while True:
                                buf = src.read(chunk_size)
                                if not buf:
                                    break
                                dst.write(buf)
                                copied += len(buf)
                                pct = min(100, int((copied * 100) / total_bytes)) if total_bytes > 0 else 100
                                if pct != last_pct:
                                    last_pct = pct
                                    self.emit_upload_progress({
                                        "active": True,
                                        "stage": "copying",
                                        "file_name": basename,
                                        "file_index": idx + 1,
                                        "total_files": total_files,
                                        "loaded_bytes": copied,
                                        "total_bytes": total_bytes,
                                        "percent": pct,
                                    })
                        if last_pct < 100:
                            self.emit_upload_progress({
                                "active": True,
                                "stage": "copying",
                                "file_name": basename,
                                "file_index": idx + 1,
                                "total_files": total_files,
                                "loaded_bytes": copied,
                                "total_bytes": total_bytes,
                                "percent": 100,
                            })
                        try:
                            shutil.copystat(y, local_copy_path)
                        except Exception:
                            pass
                    except Exception:
                        local_copy_path = y
                    eklenecekler.append(
                        {"id": str(uuid.uuid4())[:12], "type": "file",
                         "name": basename, "path": local_copy_path, "parent": parent_id,
                         "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO"}
                    )
                self._dosya_kopya_bitti.emit(pid, parent_id, eklenecekler)

            threading.Thread(target=_copy_worker, daemon=True).start()
        from PyQt5.QtCore import QTimer
        QTimer.singleShot(0, do_add)

    @pyqtSlot(str)
    def add_folder(self, parent_id=""):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        from PyQt5.QtWidgets import QInputDialog
        import uuid
        ad, ok = QInputDialog.getText(self.main_window, "Klasör Ekle", "Klasör adı:")
        if ok and ad.strip():
            p.setdefault("dosyalar", []).append(
                {"id": str(uuid.uuid4())[:12], "type": "folder",
                 "name": ad.strip(), "path": "", "parent": parent_id}
            )
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)

    @pyqtSlot(str, str)
    def trigger_emergency(self, tip, aciklama):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        msg = f"ACİL DURUM ({tip}) - Mesaj: {aciklama}"
        
        # Add to lab notebook (defter) as undeletable
        import uuid, datetime
        p.setdefault("lab_defteri", []).append({
            "id": str(uuid.uuid4()),
            "tur": "text",
            "icerik": msg,
            "kimler": "Sistem (Acil Durum)",
            "tarih": datetime.datetime.now().strftime("%d.%m.%Y %H:%M:%S"),
            "undeletable": True,
            "is_emergency": True
        })
        
        # Add to audit log
        self.main_window.audit_log_ekle(pid, msg)
        
        # Sync
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)
        
        from PyQt5.QtWidgets import QMessageBox
        ModernMessageBox.warning(self.main_window, "Acil Durum", "Acil durum bildirimi tüm araştırmacılara (Drive/Proje üzerinden) iletildi ve işlem geçmişine kaydedildi!")


    @pyqtSlot(str)
    def upload_folder(self, parent_id=""):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        from PyQt5.QtWidgets import QFileDialog
        import uuid, os
        dizin = QFileDialog.getExistingDirectory(self.main_window, "Klasör Seç")
        if not dizin: return
        root_name = os.path.basename(dizin)
        root_id   = str(uuid.uuid4())[:12]
        p.setdefault("dosyalar", []).append(
            {"id": root_id, "type": "folder", "name": root_name, "path": dizin, "parent": parent_id}
        )
        dir_id_map = {dizin: root_id}
        for dirpath, dirnames, filenames in os.walk(dizin):
            current_id = dir_id_map.get(dirpath, root_id)
            for dn in sorted(dirnames):
                full = os.path.join(dirpath, dn)
                fid  = str(uuid.uuid4())[:12]
                dir_id_map[full] = fid
                p["dosyalar"].append({"id": fid, "type": "folder", "name": dn, "path": full, "parent": current_id})
            for fn in sorted(filenames):
                full = os.path.join(dirpath, fn)
                p["dosyalar"].append({
                    "id": str(uuid.uuid4())[:12], "type": "file", "name": fn, "path": full, "parent": current_id,
                    "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO"
                })
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)

    @pyqtSlot(str)
    def create_table(self, parent_id=""):
        def do_create():
            pid = self.main_window._active_pid
            if not pid: return
            p = self.main_window.projeler.get(pid)
            if not p: return
            import uuid
            dlg = TabloOlusturucuDialog(self.main_window)
            from PyQt5.QtWidgets import QDialog
            if dlg.exec_() == QDialog.Accepted and dlg.saved_path:
                p.setdefault("dosyalar", []).append(
                    {"id": str(uuid.uuid4())[:12], "type": "file",
                     "name": dlg.saved_name, "path": dlg.saved_path, "parent": parent_id,
                     "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO"}
                )
                self.main_window._proje_guncelle_sync(p)
                self._send_dashboard_data(pid)
        from PyQt5.QtCore import QTimer
        QTimer.singleShot(0, do_create)

    @pyqtSlot(str)
    def generate_latex(self, parent_id=""):
        def do_generate():
            pid = self.main_window._active_pid
            if not pid: return
            p = self.main_window.projeler.get(pid)
            if not p: return
            
            from PyQt5.QtWidgets import QMessageBox
            import uuid, os, datetime
            from export_tools import LaTeXExporter
            
            _ensure_dirs()
            timestamp = datetime.datetime.now().strftime("%Y%m%d_%H%M%S")
            clean_proj_name = _sanitize_name(p.get("ad", "Proje")).replace(" ", "_")
            dosya_adi = f"{clean_proj_name}_Rapor_{timestamp}.tex"
            c_path = os.path.join(UPLOADS_DIR, dosya_adi)
            
            user_profile = {
                "title": self.main_window.ayarlar.get("user_title", ""),
                "name": self.main_window.ayarlar.get("user_name", ""),
                "orcid": self.main_window.ayarlar.get("user_orcid", ""),
                "institute": self.main_window.ayarlar.get("user_institute", "")
            }
            
            try:
                out_path = LaTeXExporter.export(p, c_path, user_profile)
                p.setdefault("dosyalar", []).append(
                    {"id": str(uuid.uuid4())[:12], "type": "file",
                     "name": os.path.basename(out_path), "path": out_path, "parent": parent_id,
                     "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO"}
                )
                self.main_window.audit_log_ekle(pid, f"Darwin (AI) tarafından LaTeX raporu oluşturuldu: '{os.path.basename(out_path)}'", action="DOSYA_OLUSTURMA", target=os.path.basename(out_path))
                self.main_window._proje_guncelle_sync(p)
                self._send_dashboard_data(pid)
                reply = ModernMessageBox.question(self.main_window, "Başarılı",
                    f"LaTeX dosyası oluşturuldu ve proje dosyalarına eklendi:\n{out_path}\n\nBu dosyayı şimdi LabMate LaTeX Editöründe açmak ister misiniz?",
                    QMessageBox.Yes | QMessageBox.No)
                if reply == QMessageBox.Yes:
                    self.open_file_native(out_path)
            except Exception as e:
                ModernMessageBox.critical(self.main_window, "Hata", f"LaTeX oluşturulurken hata:\n{e}")
        
        from PyQt5.QtCore import QTimer
        QTimer.singleShot(0, do_generate)

    @pyqtSlot(str, int, int)
    def show_context_menu(self, file_id, x, y):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        from PyQt5.QtCore import QPoint
        from PyQt5.QtWidgets import QMenu, QMessageBox, QInputDialog, QLineEdit
        
        if not hasattr(self.main_window, 'web_view'):
            return
        
        menu = QMenu(self.main_window.web_view)
        menu.setStyleSheet("QMenu { background: #1e2130; border: 1px solid #3a3f55; border-radius: 8px; padding: 4px; color: #e2e8f8; } QMenu::item { padding: 8px 20px; border-radius: 6px; } QMenu::item:selected { background: #4fdbc8; color: #0a2a26; } QMenu::separator { height: 1px; background: #3a3f55; margin: 4px 8px; }")
        
        ac_icon = "📂" if (IS_MAC or IS_WINDOWS) else "[+]"
        indir_icon = "⬇" if (IS_MAC or IS_WINDOWS) else "[↓]"
        local_icon = "💻" if (IS_MAC or IS_WINDOWS) else "[Yerel]"
        cloud_icon = "☁️" if (IS_MAC or IS_WINDOWS) else "[Bulut]"
        ren_icon = "✏️" if (IS_MAC or IS_WINDOWS) else "[~]"
        del_icon = "🗑️" if (IS_MAC or IS_WINDOWS) else "[X]"
        
        a_ac = menu.addAction(f"{ac_icon}  Aç / Gir")
        a_indir = menu.addAction(f"{indir_icon}  İndir")
        # Yerel yol yoksa bile Drive'dan indirilebilir (Faz 5.5 madde 5)
        a_indir.setEnabled(bool(entry.get("path") or entry.get("drive_id")))
        
        menu.addSeparator()
        
        a_force_local = None
        a_force_cloud = None
        if entry["type"] == "file":
            a_force_local = menu.addAction(f"{local_icon}  Sadece Yerelde")
            a_force_local.setCheckable(True)
            a_force_local.setChecked(entry.get("storage_policy") == "FORCE_LOCAL")
            
            a_force_cloud = menu.addAction(f"{cloud_icon}  Sadece Bulutta")
            a_force_cloud.setCheckable(True)
            a_force_cloud.setChecked(entry.get("storage_policy") == "FORCE_CLOUD")
            menu.addSeparator()
            
        a_ren = menu.addAction(f"{ren_icon}  Yeniden Adlandır")
        a_detay = menu.addAction("ℹ️  Detay")
        a_gecmis = menu.addAction("🕒  Sürüm Geçmişi")
        a_yorum = menu.addAction("💬  Yorumlar")
        a_del = menu.addAction(f"{del_icon}  Sil")
        
        global_pos = self.main_window.web_view.mapToGlobal(QPoint(x, y))
        act = menu.exec_(global_pos)
        
        if not act: return
        
        if act == a_ac:
            if entry["type"] == "folder":
                import json
                fid_js = json.dumps(str(file_id))
                self.main_window.web_view.page().runJavaScript(f"folderHistory.push(currentFolderId); currentFolderId = {fid_js}; document.getElementById('files-search').value = ''; renderProjectFiles();")
            else:
                self.open_file_by_id(file_id)
        elif act == a_indir:
            self.download_file(file_id)
        elif a_force_local and act == a_force_local:
            entry["storage_policy"] = "FORCE_LOCAL" if a_force_local.isChecked() else "AUTO"
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
        elif a_force_cloud and act == a_force_cloud:
            entry["storage_policy"] = "FORCE_CLOUD" if a_force_cloud.isChecked() else "AUTO"
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
        elif act == a_ren:
            yeni, ok = QInputDialog.getText(self.main_window, "Yeniden Adlandır", "Yeni ad:", QLineEdit.Normal, entry["name"])
            if ok and yeni.strip():
                import re
                eski = entry["name"]
                entry["name"] = re.sub(r'[\\/*?:"<>|]', "", yeni.strip())
                self.main_window.audit_log_ekle(pid, f"'{eski}' ismi '{entry['name']}' olarak değiştirildi.", action="DOSYA_YENIDEN_ADLANDIRMA", target=entry['name'])
                self.main_window._proje_guncelle_sync(p)
                self._send_dashboard_data(pid)
        elif act == a_del:
            tip = "klasör ve tüm içeriği" if entry["type"] == "folder" else "dosya"
            if ModernMessageBox.question(self.main_window, "Sil", f"<b>'{entry['name']}'</b> {tip} silinsin mi?", QMessageBox.Yes|QMessageBox.No, QMessageBox.No) == QMessageBox.Yes:
                def _collect(fid):
                    ids = {fid}
                    for d in p.get("dosyalar", []):
                        if d.get("parent") == fid: ids |= _collect(d["id"])
                    return ids
                p["dosyalar"] = [d for d in p.get("dosyalar", []) if d["id"] not in _collect(entry["id"])]
                self.main_window.audit_log_ekle(pid, f"'{entry['name']}' silindi.", action="DOSYA_SILME", target=entry['name'])
                self.main_window._proje_guncelle_sync(p)
                self._send_dashboard_data(pid)
        elif act == a_detay:
            from PyQt5.QtWidgets import QDialog
            if hasattr(self.main_window, "current_panel") and hasattr(self.main_window.current_panel, "_dos_detay_goster"):
                self.main_window.current_panel._dos_detay_goster(entry)
            else:
                dlg = DosyaDetayDialog(entry, self.main_window)
                dlg.exec_()
        elif act == a_gecmis:
            try:
                dlg = DosyaGecmisiDialog(self.main_window, entry, self.main_window)
                dlg.exec_()
            except Exception as e:
                import traceback
                traceback.print_exc()
                ModernMessageBox.warning(self.main_window, "Hata Geçmiş", str(e))
        elif act == a_yorum:
            try:
                dlg = DosyaYorumlariDialog(entry, self.main_window)
                dlg.exec_()
            except Exception as e:
                import traceback
                traceback.print_exc()
                ModernMessageBox.warning(self.main_window, "Hata Yorum", str(e))

    @pyqtSlot(str)
    def download_file(self, file_id):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        # Find file in p["dosyalar"]
        file_entry = None
        for d in p.get("dosyalar", []):
            if d.get("id") == file_id:
                file_entry = d
                break
                
        if not file_entry:
            from PyQt5.QtWidgets import QMessageBox
            ModernMessageBox.warning(self.main_window, "Hata", "Dosya bulunamadı!")
            return
            
        file_path = file_entry.get("path")
        local_ok = bool(file_path) and os.path.exists(file_path)

        # ── Faz 5.5 madde 5: yerel miss → drive_id fallback ──
        # Yabancı/pulla gelen dosyada yerel path olmayabilir; indirme
        # DriveManager üzerinden drive_id ile yapılır.
        cloud_data = None
        if not local_ok:
            did = file_entry.get("drive_id")
            drive = getattr(self.main_window, "drive", None)
            if did and getattr(drive, "service", None):
                try:
                    cloud_data = drive.download_file_head(did)
                except Exception as e:
                    self.main_window.log_ekle(f"[Indir] Drive indirme hatasi: {e}")
                    cloud_data = None
            if cloud_data is None:
                ModernMessageBox.warning(
                    self.main_window, "Hata",
                    "Dosya diskte mevcut değil ve Drive'dan da indirilemedi!"
                )
                return

        from PyQt5.QtWidgets import QFileDialog, QMessageBox
        import shutil
        
        default_name = file_entry.get("name") or (os.path.basename(file_path) if file_path else "dosya")
        ext = os.path.splitext(default_name)[1]
        filter_str = f"Dosyalar (*{ext})" if ext else "Tüm Dosyalar (*)"
        target_path, _ = QFileDialog.getSaveFileName(self.main_window, "Dosyayı İndir/Kaydet", default_name, filter_str)
        if not target_path:
            return
            
        try:
            if cloud_data is not None:
                # Drive'dan indirilen içeriği doğrudan hedefe yaz
                with open(target_path, "wb") as f:
                    f.write(cloud_data)
                # yerel cache'i de doldur ki sonraki açılışta local hit olsun
                # (yabancı makine path'ine yazma)
                from core.drive import is_usable_local_path, local_cache_target
                cache_target = local_cache_target(file_path, default_name, UPLOADS_DIR)
                try:
                    os.makedirs(os.path.dirname(cache_target), exist_ok=True)
                    if not os.path.exists(cache_target):
                        with open(cache_target, "wb") as f:
                            f.write(cloud_data)
                    file_entry["path"] = cache_target
                    file_entry["is_evicted"] = False
                    # cloud mtime koru → arka plan senkron gereksiz push yapmaz
                    try:
                        _meta = drive.get_file_metadata(
                            file_entry.get("drive_id"), fields="id, modifiedTime"
                        )
                        if _meta and isinstance(_meta, dict):
                            from core.drive import apply_cloud_mtime
                            apply_cloud_mtime(cache_target, _meta.get("modifiedTime"))
                    except Exception:
                        pass
                except OSError:
                    pass
            else:
                shutil.copy2(file_path, target_path)
            ModernMessageBox.information(self.main_window, "Başarılı", f"Dosya başarıyla indirildi/kaydedildi:\n{target_path}")
        except Exception as e:
            ModernMessageBox.critical(self.main_window, "Hata", f"Dosya kaydedilemedi:\n{e}")

    @pyqtSlot()
    def sync_drive(self):
        """Dashboard'daki 🔄 butonu — PULL-THEN-PUSH: once remote JSON merge
        edilir, sonra tum proje dosyalari buluta senkronize edilir
        (Faz 5.5 madde 2+4: push-only clobber ve eksik pull tetikleyicisi)."""

        if getattr(self, "_sync_drive_busy", False):
            return
        if hasattr(self.main_window, '_sync_in_progress') and self.main_window._sync_in_progress:
            return

        pid = self.main_window._active_pid
        if not pid:
            return

        p = self.main_window.projeler.get(pid)
        if not p:
            return

        if not getattr(self.main_window, "drive", None) or not getattr(self.main_window.drive, "service", None):
            return

        self._sync_drive_busy = True

        def _bg_sync():
            try:
                try:
                    pull = getattr(self.main_window, "_pull_proje_json_sync", None)
                    if callable(pull):
                        pull(pid, refresh_ui=True)
                except Exception as e:
                    self.main_window.log_ekle(f"[Sync] Pull hatasi: {e}")
                try:
                    self.main_window._sync_project_files_and_json(p)
                    if getattr(self.main_window, "web_backend", None):
                        # QTimer.singleShot worker thread'den hiç çalışmaz →
                        # ana thread slotuna invokeMethod
                        self._dashboard_anathreade(pid)
                except Exception as e:
                    self.main_window.log_ekle(f"[Sync] Arka plan senkronizasyon hatasi: {e}")
                try:
                    self._drive_projeleri_cek_tetikle()
                except Exception:
                    pass
            finally:
                self._sync_drive_busy = False
                self.main_window.log_ekle("[Sync] Sync: bitti")

        import threading
        try:
            threading.Thread(target=_bg_sync, daemon=True).start()
        except Exception as e:
            self._sync_drive_busy = False
            self.main_window.log_ekle(f"[Sync] Thread baslatma hatasi: {e}")

    @pyqtSlot(str)
    def open_project_tab(self, tab_name):
        pid = self.main_window._active_pid
        if not pid:
            from PyQt5.QtWidgets import QMessageBox
            ModernMessageBox.warning(self.main_window, "Uyarı", "Lütfen önce sol menüden bir proje seçin.")
            return
        
        # Bring up native ProjeDetayPanel
        self.main_window._proje_sec(pid)
        
        # Inject Back Button
        if hasattr(self.main_window, '_detay') and self.main_window._detay:
            from PyQt5.QtWidgets import QPushButton
            back_btn = QPushButton("🔙 Ana Dashboard'a Dön")
            back_btn.setStyleSheet("background: #4fdbc8; color: #0a2a26; font-weight: bold; font-size: 14px; padding: 10px; border-radius: 5px;")
            back_btn.clicked.connect(self.open_dashboard)
            self.main_window._detay.layout().insertWidget(0, back_btn)
            
            # Switch to requested tab
            tab_names = {
                "yapilacaklar": 0, "lab_defteri": 1, "prosedurler": 2, 
                "deneyler": 3, "envanter": 4, "ornekler": 5, 
                "dosyalar": 6, "asistan": 7, "islem_gecmisi": 8
            }
            if tab_name in tab_names and hasattr(self.main_window._detay, 'tabs'):
                self.main_window._detay.tabs.setCurrentIndex(tab_names[tab_name])

    @pyqtSlot(str)
    def send_chat(self, msg):
        if self._ai_has_external_config():
            self.send_darwin_chat(json.dumps({
                "message": str(msg or ""),
                "approved_file_ids": [],
                "include_notebook": True,
                "include_procedures": True,
                "use_rag": True,
            }, ensure_ascii=False))
            return
        self.main_window.on_labmate_query(msg)

    @pyqtSlot()
    def add_envanter(self):
        pid = self.main_window._active_pid
        from PyQt5.QtWidgets import QDialog
        dlg = EnvanterDialog(None, self.main_window)
        if dlg.exec_() == QDialog.Accepted:
            data = dlg.get_data()
            if not data.get("ad"):
                return
            try:
                ensure_migrated(self.main_window.projeler)
                kapsam = str(data.get("kapsam") or "").strip()
                if kapsam not in (es.KAPSAM_LAB, es.KAPSAM_PROJE):
                    kapsam = es.KAPSAM_PROJE if str(pid) != es.KAPSAM_LAB else es.KAPSAM_LAB
                if not pid and kapsam != es.KAPSAM_LAB:
                    ModernMessageBox.warning(
                        self.main_window, "Envanter",
                        "Aktif proje yok; yalnız laboratuvar kapsamındaki envanter eklenebilir.",
                    )
                    return
                proje_ids = data.get("proje_ids")
                if not isinstance(proje_ids, list):
                    proje_ids = []
                else:
                    proje_ids = [str(x) for x in proje_ids if str(x).strip()]
                # P5: zorunlu ekleme yalnız kapsam=proje ve liste boşsa; lab'da gelen liste korunur
                if kapsam == es.KAPSAM_PROJE and not proje_ids and pid:
                    proje_ids = [str(pid)]
                payload = dict(data)
                payload["kapsam"] = kapsam
                payload["proje_ids"] = proje_ids
                hedef = es.KAPSAM_LAB if kapsam == es.KAPSAM_LAB else str(proje_ids[0] or pid)
                if not hedef:
                    ModernMessageBox.warning(self.main_window, "Hata", "Envanter eklenemedi: proje yok.")
                    return
                es.ekle(payload, hedef)
            except (ValueError, OSError) as e:
                ModernMessageBox.warning(self.main_window, "Hata", f"Envanter eklenemedi: {e}")
                return
            self._envanter_guncelle_sync()

    @pyqtSlot(str)
    def delete_envanter(self, name):
        pid = self.main_window._active_pid
        ensure_migrated(self.main_window.projeler)
        # Silinmiş (tombstone) kayıtlar da aramaya dahil; görünür olmayanı silinemez
        tum = self._env_tumunu(silinmis=True)
        eid = str(name or "").strip()
        kayit = tum.get(eid)
        if kayit is None or not self._gorunur_mu(kayit, pid):
            kayit = next(
                (
                    k for k in self._gorunur_envanterler(pid)
                    if str(k.get("ad") or "") == str(name or "")
                ),
                None,
            )
        if not kayit:
            return
        eid = str(kayit.get("eid") or "")
        if not eid:
            return
        if not self._gorunur_mu(kayit, pid):
            return
        from PyQt5.QtWidgets import QMessageBox
        if ModernMessageBox.question(
            self.main_window, "Sil",
            f"'{kayit.get('ad')}' envanter kaydı silinsin mi?",
            QMessageBox.Yes | QMessageBox.No,
        ) == QMessageBox.Yes:
            if not es.tombstone(eid):
                ModernMessageBox.warning(self.main_window, "Hata", "Envanter kaydı silinemedi.")
                return
            self._envanter_guncelle_sync()

    @pyqtSlot(str)
    def save_ornek_html(self, data_json):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        import json, uuid, datetime
        try:
            data = json.loads(data_json)
            if not data.get("id"):
                data["id"] = str(uuid.uuid4())
                if not data.get("tarih"):
                    data["tarih"] = str(datetime.date.today())
                    
            ornekler = p.get("ornekler", [])
            found_idx = -1
            for i, o in enumerate(ornekler):
                if o.get("id") == data.get("id"):
                    found_idx = i
                    break
                    
            if found_idx >= 0:
                ornekler[found_idx] = data
            else:
                ornekler.append(data)
                
            p["ornekler"] = ornekler
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
        except Exception as e:
            if hasattr(self.main_window, "log_ekle"):
                self.main_window.log_ekle(f"[Örnek] Kaydetme hatası: {e}")
            print("Örnek HTML kaydetme hatası:", e)

    @pyqtSlot(str)
    def delete_ornek_html(self, ornek_id):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        from PyQt5.QtWidgets import QMessageBox
        if ModernMessageBox.question(self.main_window, "Sil", "Bu örnek silinsin mi?", QMessageBox.Yes|QMessageBox.No) == QMessageBox.Yes:
            p["ornekler"] = [o for o in p.get("ornekler", []) if o.get("id") != ornek_id]
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)

    @pyqtSlot(str)
    def execute_export_ornekler_html(self, payload_json):
        pid = self.main_window._active_pid
        if not pid: return
        import json, csv, pandas as pd, os
        from PyQt5.QtWidgets import QFileDialog, QMessageBox
        try:
            payload = json.loads(payload_json)
            filename = payload.get("filename", "ornekler.csv")
            columns = payload.get("columns", [])
            keys = payload.get("keys", [])
            data = payload.get("data", [])
            
            ext = os.path.splitext(filename)[1].lower()
            if ext == '.xlsx':
                filter_str = "Excel Files (*.xlsx)"
            elif ext == '.ods':
                filter_str = "OpenDocument Spreadsheet (*.ods)"
            else:
                filter_str = "CSV Files (*.csv)"
            
            save_path, _ = QFileDialog.getSaveFileName(self.main_window, "Dışa Aktar", filename, filter_str)
            if not save_path: return
            
            df = pd.DataFrame(data)
            df = df[[k for k in keys if k in df.columns]]
            df.columns = columns
            
            if save_path.endswith('.xlsx'):
                df.to_excel(save_path, index=False)
            elif save_path.endswith('.ods'):
                try:
                    df.to_excel(save_path, engine="odf", index=False)
                except Exception:
                    ModernMessageBox.warning(self.main_window, "Hata", "ODS formatı için 'odfpy' kütüphanesi eksik.")
                    return
            else:
                df.to_csv(save_path, index=False, encoding='utf-8-sig')
            
            ModernMessageBox.information(self.main_window, "Başarılı", "Örnekler başarıyla dışa aktarıldı.")
            
        except Exception as e:
            ModernMessageBox.warning(self.main_window, "Hata", f"Dışa aktarma hatası: {str(e)}")

    @pyqtSlot()
    def import_ornekler_html(self):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        from PyQt5.QtWidgets import QFileDialog, QMessageBox
        import pandas as pd, uuid, datetime
        
        path, _ = QFileDialog.getOpenFileName(self.main_window, "Örnekleri İçe Aktar", "", "Spreadsheet (*.csv *.xlsx *.ods)")
        if not path: return
        
        try:
            if path.endswith('.csv'):
                df = pd.read_csv(path)
            elif path.endswith('.ods'):
                df = pd.read_excel(path, engine="odf")
            else:
                df = pd.read_excel(path)
                
            new_ornekler = []
            cols = [str(c).lower().strip() for c in df.columns]
            
            for _, row in df.iterrows():
                ornek = {
                    "id": str(uuid.uuid4()),
                    "ad": str(row.iloc[0]) if len(cols) > 0 and pd.notna(row.iloc[0]) else "İsimsiz",
                    "kod": str(row.iloc[1]) if len(cols) > 1 and pd.notna(row.iloc[1]) else "",
                    "tip": str(row.iloc[2]) if len(cols) > 2 and pd.notna(row.iloc[2]) else "Bilinmeyen",
                    "miktar": str(row.iloc[3]) if len(cols) > 3 and pd.notna(row.iloc[3]) else "",
                    "birim": str(row.iloc[4]) if len(cols) > 4 and pd.notna(row.iloc[4]) else "µL",
                    "saklama_kosulu": str(row.iloc[5]) if len(cols) > 5 and pd.notna(row.iloc[5]) else "",
                    "lokasyon": str(row.iloc[6]) if len(cols) > 6 and pd.notna(row.iloc[6]) else "",
                    "tarih": str(row.iloc[7]) if len(cols) > 7 and pd.notna(row.iloc[7]) else str(datetime.date.today())
                }
                new_ornekler.append(ornek)
            
            p.setdefault("ornekler", []).extend(new_ornekler)
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
            ModernMessageBox.information(self.main_window, "Başarılı", f"{len(new_ornekler)} örnek başarıyla içe aktarıldı.")
            
        except Exception as e:
            ModernMessageBox.warning(self.main_window, "Hata", f"İçe aktarma hatası: {str(e)}")

    @pyqtSlot(str, result=str)
    def save_envanter_html(self, data_json):
        pid = self.main_window._active_pid
        import json
        try:
            data = json.loads(data_json)
        except (TypeError, ValueError) as e:
            if hasattr(self.main_window, "log_ekle"):
                self.main_window.log_ekle(f"[Envanter] JSON parse hatası: {e}")
            return json.dumps({"ok": False, "hata": f"Geçersiz JSON formatı: {e}"}, ensure_ascii=False)
        if not isinstance(data, dict) or not data.get("ad"):
            return json.dumps({"ok": False, "hata": "Geçersiz kayıt"}, ensure_ascii=False)
        ensure_migrated(self.main_window.projeler)
        eid = str(data.get("eid") or "").strip()
        kapsam = str(data.get("kapsam") or "").strip()
        if kapsam not in (es.KAPSAM_LAB, es.KAPSAM_PROJE):
            kapsam = es.KAPSAM_LAB if str(pid) == es.KAPSAM_LAB else es.KAPSAM_PROJE
        if not pid and kapsam != es.KAPSAM_LAB:
            return json.dumps(
                {"ok": False, "hata": "Aktif proje yok; yalnız laboratuvar kapsamındaki envanter kaydedilebilir"},
                ensure_ascii=False,
            )
        proje_ids = data.get("proje_ids")
        if not isinstance(proje_ids, list):
            proje_ids = []
        else:
            proje_ids = [str(x) for x in proje_ids if str(x).strip()]
        # P5: zorunlu ekleme yalnız kapsam=proje ve liste boşsa
        if kapsam == es.KAPSAM_PROJE and not proje_ids and pid:
            proje_ids = [str(pid)]
        alanlar = {
            k: v for k, v in data.items()
            if k not in ("eid", "kaynak", "olusturma", "guncelleme")
        }
        alanlar["kapsam"] = kapsam
        alanlar["proje_ids"] = proje_ids
        try:
            mevcut = self._env_tumunu(silinmis=True).get(eid) if eid else None
            if eid and mevcut is not None:
                # Yetki: mevcut kayıt görünür olmalı (guncelleme gaspı reddi)
                if not self._gorunur_mu(mevcut, pid):
                    return json.dumps(
                        {"ok": False, "hata": "Bu kaydı düzenleme yetkiniz yok"},
                        ensure_ascii=False,
                    )
                es.guncelle(eid, alanlar)
            else:
                alanlar.pop("eid", None)
                hedef = es.KAPSAM_LAB if kapsam == es.KAPSAM_LAB else str(proje_ids[0] or pid)
                if not hedef:
                    return json.dumps({"ok": False, "hata": "Proje seçilmeden proje kapsamı kayıt açılamaz"}, ensure_ascii=False)
                es.ekle(alanlar, hedef)
        except (ValueError, OSError) as e:
            ModernMessageBox.warning(self.main_window, "Hata", f"Envanter kaydedilemedi: {e}")
            return json.dumps({"ok": False, "hata": str(e)}, ensure_ascii=False)
        self._envanter_guncelle_sync()
        return json.dumps({"ok": True}, ensure_ascii=False)

    @pyqtSlot(str, str)
    def bagla_envanter_html(self, eid, pid):
        if not str(eid or "").strip() or not str(pid or "").strip():
            return
        hedef_pid = str(pid).strip()
        try:
            ensure_migrated(self.main_window.projeler)
            kayit = self._env_tumunu(silinmis=True).get(str(eid).strip())
            if not kayit or not self._gorunur_mu(kayit):
                self._env_log(f"[EnvBag] Yetkisiz baglama reddi: {eid}")
                return
            # Hedef pid de kullanıcının proje kümelerinde olmalı
            kume = {str(x) for x in self._kullanici_proje_kumeleri()}
            if hedef_pid not in kume:
                self._env_log(f"[EnvBag] Yetkisiz hedef pid: {hedef_pid}")
                return
            es.bagla(str(eid).strip(), hedef_pid)
        except (ValueError, OSError) as e:
            self._env_log(f"[EnvBag] {e}")
            return
        self._envanter_guncelle_sync()

    @pyqtSlot(str, str)
    def cikar_bag_envanter_html(self, eid, pid):
        if not str(eid or "").strip() or not str(pid or "").strip():
            return
        hedef_pid = str(pid).strip()
        try:
            ensure_migrated(self.main_window.projeler)
            kayit = self._env_tumunu(silinmis=True).get(str(eid).strip())
            if not kayit or not self._gorunur_mu(kayit):
                self._env_log(f"[EnvBag] Yetkisiz cikarisma reddi: {eid}")
                return
            kume = {str(x) for x in self._kullanici_proje_kumeleri()}
            if hedef_pid not in kume:
                self._env_log(f"[EnvBag] Yetkisiz hedef pid: {hedef_pid}")
                return
            es.cikar_bag(str(eid).strip(), hedef_pid)
        except (ValueError, OSError) as e:
            self._env_log(f"[EnvBag] {e}")
            return
        self._envanter_guncelle_sync()

    @pyqtSlot(str)
    def envanter_detay(self, eid):
        temiz = str(eid or "").strip()
        if not temiz:
            return
        ensure_migrated(self.main_window.projeler)
        kayit = self._env_tumunu(silinmis=True).get(temiz)
        if kayit is None or not self._gorunur_mu(kayit):
            # Yetkisiz/görünmeyen kayda detay verilmez; eski detay da temizlenir
            self._son_envanter_detay = None
            self._son_detay_pid = None
            self._send_dashboard_data(self.main_window._active_pid)
            return
        pid = str(self.main_window._active_pid or "")
        baglanabilir = [
            {"id": str(_pid), "ad": str(_p.get("ad") or "")}
            for _pid, _p in (self.main_window.projeler or {}).items()
            if isinstance(_p, dict) and self._gorunur_mu(kayit, _pid)
        ]
        self._son_envanter_detay = {
            "kayit": kayit,
            "baglanabilir_projeler": baglanabilir,
            "bagli_projeler": [str(x) for x in (kayit.get("bagli_projeler") or [])],
        }
        self._son_detay_pid = pid
        self._send_dashboard_data(self.main_window._active_pid)

    @pyqtSlot()
    def envanter_uyarilari_al(self):
        self._send_dashboard_data(self.main_window._active_pid)

    @pyqtSlot(str)
    def envanter_uyarisini_kapat(self, eid):
        temiz = str(eid or "").strip()
        if not temiz:
            return
        ensure_migrated(self.main_window.projeler)
        kayit = self._env_tumunu(silinmis=True).get(temiz)
        if kayit is None or not self._gorunur_mu(kayit):
            return
        d = self._env_bastirildi_dict()
        if not d.get(temiz):
            d[temiz] = True
            try:
                ayarlari_kaydet(self.main_window.ayarlar)
            except Exception:
                pass
        self._send_dashboard_data(self.main_window._active_pid)

    @pyqtSlot(str, result=str)
    def gs1_barkod_ayristir(self, barkod):
        """GS1-128 / DataMatrix veya EAN/UPC barkodunu ayrıştırıp JSON döner."""
        from core.gs1 import gs1_ayristir
        return json.dumps(gs1_ayristir(barkod), ensure_ascii=False)

    @pyqtSlot(result=str)
    def envanter_siparis_listesi(self):
        """Görünür envanter kayıtları için kritik stok / SKT sipariş listesini döner."""
        ensure_migrated(self.main_window.projeler)
        gorunur = {
            eid: k for eid, k in self._env_tumunu().items()
            if self._gorunur_mu(k)
        }
        return json.dumps(es.siparis_listesi_olustur(gorunur), ensure_ascii=False)

    @pyqtSlot(result=str)
    def gunluk_brifing_getir(self):
        """Envanter, petri ve görevlerden derlenen günlük özeti JSON olarak döner."""
        from core.briefing_providers import tam_brifing_topla
        ensure_migrated(self.main_window.projeler)
        gorunur = {
            eid: k for eid, k in self._env_tumunu().items()
            if self._gorunur_mu(k)
        }
        sonuc = tam_brifing_topla(self.main_window.projeler or {}, gorunur)
        return json.dumps(sonuc, ensure_ascii=False)

    def _dondurucu_konteynerleri_oku(self):
        """Lab ve aktif proje KonteynerStore verilerini birleştirerek döner."""
        from core.freezer_lineage import KonteynerStore
        konteynerler, _ = KonteynerStore(kapsam="lab").yukle()
        tum = list(konteynerler)
        pid = str(getattr(self.main_window, "_active_pid", "") or "").strip()
        kume = {str(x) for x in self._kullanici_proje_kumeleri()}
        if pid and pid in kume:
            try:
                p_kont, _ = KonteynerStore(kapsam="proje", pid=pid).yukle()
                tum.extend(p_kont)
            except (ValueError, OSError):
                pass
        return tum

    @pyqtSlot(result=str)
    def dondurucu_agaci_getir(self):
        """Lab ve aktif proje konteynerlerinden hiyerarşik dondurucu ağacı döner."""
        from core.freezer_lineage import konteyner_agaci
        agac = konteyner_agaci(self._dondurucu_konteynerleri_oku())
        return json.dumps(agac, ensure_ascii=False)

    @pyqtSlot(str, result=str)
    def dondurucu_izgara_getir(self, konteyner_id):
        """Seçili kutu konteyneri için aktif proje örnekleriyle ızgara ve çakışma döner."""
        from core.freezer_lineage import konum_cakismalari, kutu_izgarasi
        hedef_id = str(konteyner_id or "").strip()
        hedef = next(
            (k for k in self._dondurucu_konteynerleri_oku() if str(k.get("id") or "") == hedef_id),
            None,
        )
        if hedef is None:
            return json.dumps({"ok": False, "hata": "Konteyner bulunamadı"}, ensure_ascii=False)
        pid = str(getattr(self.main_window, "_active_pid", "") or "").strip()
        kume = {str(x) for x in self._kullanici_proje_kumeleri()}
        proje = (self.main_window.projeler or {}).get(pid) if (pid and pid in kume) else None
        ornekler = list((proje or {}).get("ornekler") or []) if isinstance(proje, dict) else []
        try:
            izgara = kutu_izgarasi(hedef, ornekler)
        except ValueError as exc:
            return json.dumps({"ok": False, "hata": str(exc)}, ensure_ascii=False)
        ilgili_ornekler = [
            o for o in ornekler
            if isinstance(o, dict) and str(o.get("konteyner_id") or "") == hedef_id
        ]
        izgara["konum_cakismalari"] = konum_cakismalari(ilgili_ornekler)
        return json.dumps(izgara, ensure_ascii=False)

    @staticmethod
    def _json_hata(mesaj: str) -> str:
        """Hata mesajını standart JSON hata yanıtı olarak serileştirir."""
        return json.dumps({"hata": str(mesaj)}, ensure_ascii=False, allow_nan=False)

    @staticmethod
    def _json_sozluk_coz(payload_json: str) -> dict:
        """JSON metnini ayrıştırıp sözlük olduğunu doğrular."""
        if not isinstance(payload_json, str) or not payload_json.strip():
            raise ValueError("Boş JSON yükü.")

        def _gecersiz_sabit(deger: str) -> None:
            raise ValueError(f"Geçersiz JSON sayısal sabiti: {deger}")

        veri = json.loads(payload_json, parse_constant=_gecersiz_sabit)
        if not isinstance(veri, dict):
            raise ValueError("JSON yükü bir nesne (dict) olmalıdır.")
        return veri

    def _aktif_uid(self) -> str:
        """EventLogStore ile uyumlu aktif kullanıcı kimliğini (uid) döner."""
        ayarlar = getattr(self.main_window, "ayarlar", None)
        if isinstance(ayarlar, dict):
            for anahtar in ("uid", "user_id"):
                aday = str(ayarlar.get(anahtar) or "").strip()
                if re.match(r"^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$", aday):
                    return aday
        ham_ad = str(self._kullanici_adi() or "").strip()
        if not ham_ad and isinstance(ayarlar, dict):
            ham_ad = str(ayarlar.get("user_name") or "").strip()
        temiz = re.sub(r"[^A-Za-z0-9_.-]+", "_", ham_ad).strip("_.-")
        if temiz and re.match(r"^[A-Za-z0-9]", temiz):
            return temiz[:64]
        return "yerel_kullanici"

    @pyqtSlot(str, result=str)
    def doe_guc_analizi(self, payload_json: str) -> str:
        """Güç analizi ve etik kurul gerekçe metnini JSON olarak döner."""
        from core.doe_engine import etik_gerekce_metni, guc_analizi_hesapla

        try:
            veri = self._json_sozluk_coz(payload_json)
            test_tipi = str(veri["test_tipi"]).strip()
            etki_buyuklugu = float(veri["etki_buyuklugu"])
            alpha = float(veri.get("alpha", 0.05))
            n_val = veri.get("n")
            n = int(n_val) if n_val is not None else None
            guc_val = veri.get("guc", 0.80 if n is None else None)
            guc = float(guc_val) if guc_val is not None else None
            grup_sayisi = int(veri.get("grup_sayisi", 2))
            df = int(veri.get("df", 1))

            sonuc = guc_analizi_hesapla(
                test_tipi=test_tipi,
                etki_buyuklugu=etki_buyuklugu,
                alpha=alpha,
                guc=guc,
                n=n,
                grup_sayisi=grup_sayisi,
                df=df,
            )
            etik = etik_gerekce_metni(
                sonuc,
                str(sonuc["test_tipi"]),
                float(sonuc["alpha"]),
                float(sonuc["guc"]),
                float(sonuc["etki_buyuklugu"]),
            )
            return json.dumps({**sonuc, "etik_gerekce": etik}, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, result=str)
    def doe_plaka_yerlesimi(self, payload_json: str) -> str:
        """Mikroplaka deney yerleşimini hesaplayıp JSON olarak döner."""
        from core.doe_engine import plaka_yerlesimi_olustur

        try:
            veri = self._json_sozluk_coz(payload_json)
            ham_gruplar = veri.get("grup_sayilari")
            if not isinstance(ham_gruplar, dict):
                raise ValueError("grup_sayilari bir nesne (dict) olmalıdır.")
            grup_sayilari = {str(k): int(v) for k, v in ham_gruplar.items()}
            sonuc = plaka_yerlesimi_olustur(
                grup_sayilari=grup_sayilari,
                satir=int(veri.get("satir", 8)),
                sutun=int(veri.get("sutun", 12)),
                kenar_bos=bool(veri.get("kenar_bos", True)),
                tohum=int(veri.get("tohum", 42)),
                deneme_sayisi=int(veri.get("deneme_sayisi", 50)),
            )
            return json.dumps(sonuc, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(result=str)
    def cihaz_listesi_getir(self) -> str:
        """Cihaz kataloğunu kalibrasyon durumlarıyla birlikte JSON olarak döner."""
        from core.cihaz_store import CihazKatalogStore, kalibrasyon_durumu

        try:
            cihazlar = CihazKatalogStore().tum_cihazlar()
            zengin = [
                {**cihaz, "kalibrasyon_durumu": kalibrasyon_durumu(cihaz)}
                for cihaz in cihazlar
            ]
            return json.dumps(zengin, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(result=str)
    def cihaz_rezervasyonlar_getir(self) -> str:
        """Tüm cihaz rezervasyon olaylarını birleştirip JSON olarak döner."""
        from core.cihaz_store import CIHAZ_ROOT, rezervasyonlari_birlestir
        from core.event_log import EventLogStore

        try:
            olaylar = EventLogStore.tum_olaylari_oku(CIHAZ_ROOT, "cihaz")
            birlesik = rezervasyonlari_birlestir(olaylar)
            return json.dumps(birlesik, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, result=str)
    def cihaz_rezervasyon_yap(self, payload_json: str) -> str:
        """Aktif kullanıcı için cihaz rezervasyonu oluşturup birleşik durumu JSON döner."""
        from core.cihaz_store import (
            CIHAZ_ROOT,
            alternatif_saat_oner,
            rezervasyon_olustur,
            rezervasyonlari_birlestir,
        )
        from core.event_log import EventLogStore

        try:
            veri = self._json_sozluk_coz(payload_json)
            cihaz_id = str(veri["cihaz_id"]).strip()
            baslangic_iso = str(veri["baslangic_iso"]).strip()
            bitis_iso = str(veri["bitis_iso"]).strip()
            amac = str(veri.get("amac") or "").strip()

            kayit = rezervasyon_olustur(
                uid=self._aktif_uid(),
                cihaz_id=cihaz_id,
                baslangic_iso=baslangic_iso,
                bitis_iso=bitis_iso,
                amac=amac,
            )
            olaylar = EventLogStore.tum_olaylari_oku(CIHAZ_ROOT, "cihaz")
            birlesik = rezervasyonlari_birlestir(olaylar)
            rez_id = kayit["rez_id"]
            olusan = next((r for r in birlesik if r.get("rez_id") == rez_id), None)
            durum = olusan.get("durum") if olusan else "onaylandi"

            alternatifler = []
            if durum == "cakisti":
                bas_dt = datetime.datetime.fromisoformat(baslangic_iso.replace("Z", "+00:00"))
                bit_dt = datetime.datetime.fromisoformat(bitis_iso.replace("Z", "+00:00"))
                sure_dk = max(1, int((bit_dt - bas_dt).total_seconds() // 60))
                alternatifler = alternatif_saat_oner(
                    birlesik, cihaz_id, sure_dk, baslangic_iso
                )

            return json.dumps(
                {
                    "rez_id": rez_id,
                    "durum": durum,
                    "rezervasyon": olusan,
                    "rezervasyonlar": birlesik,
                    "alternatifler": alternatifler,
                },
                ensure_ascii=False,
                allow_nan=False,
            )
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, result=str)
    def assay_standart_egri_hesapla(self, payload_json: str) -> str:
        """Standart eğri uydurma ve opsiyonel bilinmeyen hesaplamasını JSON döner."""
        from core.assay_analysis import bilinmeyen_hesapla, standart_egri_uydur

        try:
            veri = self._json_sozluk_coz(payload_json)
            x = veri["x"]
            y = veri["y"]
            if not isinstance(x, list) or not isinstance(y, list):
                raise ValueError("x ve y listeleri list olmalıdır.")
            model = str(veri.get("model", "linear"))
            egri = standart_egri_uydur(x=x, y=y, model=model)

            y_bil = (
                veri.get("bilinmeyen_y")
                if "bilinmeyen_y" in veri
                else veri.get("y_degerleri")
            )
            bilinmeyenler = None
            if y_bil is not None:
                if not isinstance(y_bil, list):
                    raise ValueError("bilinmeyen_y bir liste olmalıdır.")
                bilinmeyenler = bilinmeyen_hesapla(egri, y_bil)

            return json.dumps(
                {"egri": egri, "bilinmeyenler": bilinmeyenler},
                ensure_ascii=False,
                allow_nan=False,
            )
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, result=str)
    def assay_qpcr_ddct_hesapla(self, payload_json: str) -> str:
        """qPCR 2^(-ddCt) rölatif gen ekspresyonu analizini JSON olarak döner."""
        from core.assay_analysis import qpcr_ddct_hesapla

        try:
            veri = self._json_sozluk_coz(payload_json)
            olcumler = veri["olcumler"]
            if not isinstance(olcumler, list):
                raise ValueError("olcumler bir liste olmalıdır.")
            kontrol_grubu = str(veri["kontrol_grubu"])
            referans_gen = str(veri["referans_gen"])
            sonuc = qpcr_ddct_hesapla(
                olcumler=olcumler,
                kontrol_grubu=kontrol_grubu,
                referans_gen=referans_gen,
            )
            return json.dumps(sonuc, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    # ── Faz 4: Klasik Görüntü İşleme ve Yerel Literatür Haritası ────────────

    @staticmethod
    def _izinli_dosya_yolu_dogrula(dosya_yolu) -> str:
        """Dosya yolunu izinli kök dizinler (uploads, projects, tmp) ile sınırlar."""
        if not isinstance(dosya_yolu, str) or not dosya_yolu.strip():
            raise ValueError("Geçersiz dosya yolu: boş veya metin değil.")
        if "\x00" in dosya_yolu:
            raise ValueError("Geçersiz dosya yolu: null bayt içeriyor.")
        if any(parca == ".." for parca in re.split(r"[\\/]", dosya_yolu)):
            raise ValueError("Güvenlik ihlali: dosya yolunda '..' kullanılamaz.")

        hedef = os.path.realpath(dosya_yolu)
        for aday in (UPLOADS_DIR, PROJECTS_DIR, tempfile.gettempdir()):
            try:
                kok = os.path.realpath(aday)
                if os.path.commonpath([kok, hedef]) == kok:
                    return hedef
            except (OSError, ValueError):
                continue
        raise PermissionError("Güvenlik ihlali: dosya yolu izinli dizinlerin dışında.")

    @staticmethod
    def _roi_coz(roi):
        """Opsiyonel ROI bilgisini (x, y, w, h) tamsayı demetine dönüştürür."""
        if roi is None:
            return None
        if not isinstance(roi, (list, tuple)) or len(roi) != 4:
            raise ValueError("roi 4 elemanlı bir liste olmalıdır.")
        if any(isinstance(v, bool) or not isinstance(v, int) for v in roi):
            raise ValueError("roi değerleri tamsayı olmalıdır.")
        return (roi[0], roi[1], roi[2], roi[3])

    @staticmethod
    def _tamsayi_al(deger, varsayilan: int, alan_adi: str) -> int:
        """Opsiyonel tamsayı parametresini doğrular."""
        if deger is None:
            return varsayilan
        if isinstance(deger, bool) or not isinstance(deger, int):
            raise ValueError(f"{alan_adi} bir tamsayı olmalıdır.")
        return deger

    @staticmethod
    def _makale_listesi_dogrula(makaleler) -> list:
        """Makale listesinin sözlüklerden oluştuğunu doğrular."""
        if not isinstance(makaleler, list):
            raise ValueError("makaleler bir liste olmalıdır.")
        if not all(isinstance(m, dict) for m in makaleler):
            raise ValueError("makaleler içindeki her öğe bir nesne (dict) olmalıdır.")
        return makaleler

    @pyqtSlot(str, result=str)
    def vision_yedi_segment_oku(self, payload_json: str) -> str:
        """7-segment ekran görüntüsünü deterministik olarak okuyup JSON döner."""
        from core.vision_classic import yedi_segment_oku

        try:
            veri = self._json_sozluk_coz(payload_json)
            dosya_yolu = self._izinli_dosya_yolu_dogrula(veri.get("dosya_yolu"))
            roi = self._roi_coz(veri.get("roi"))
            sonuc = yedi_segment_oku(dosya_yolu, roi=roi)
            return json.dumps(sonuc, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, result=str)
    def vision_jel_analiz(self, payload_json: str) -> str:
        """Jel/blot görüntüsünde şerit ve bant yoğunluk analizini JSON döner."""
        from core.vision_classic import jel_bant_analiz

        try:
            veri = self._json_sozluk_coz(payload_json)
            dosya_yolu = self._izinli_dosya_yolu_dogrula(veri.get("dosya_yolu"))
            serit_sayisi = (
                None
                if veri.get("serit_sayisi") is None
                else self._tamsayi_al(veri.get("serit_sayisi"), 1, "serit_sayisi")
            )
            if serit_sayisi is not None and not (1 <= serit_sayisi <= 256):
                raise ValueError("serit_sayisi 1 ile 256 arasında olmalıdır.")
            sonuc = jel_bant_analiz(dosya_yolu, serit_sayisi=serit_sayisi)
            return json.dumps(sonuc, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, result=str)
    def literatur_kumele(self, payload_json: str) -> str:
        """Makale listesini TF-IDF ve bibliyografik eşleşme ağıyla kümeleyip JSON döner."""
        from core.literature_map import (
            bibliyografik_eslesme_agi,
            metin_kumele_tfidf,
        )

        try:
            veri = self._json_sozluk_coz(payload_json)
            makaleler = self._makale_listesi_dogrula(veri.get("makaleler"))
            kume_sayisi = self._tamsayi_al(veri.get("kume_sayisi"), 4, "kume_sayisi")
            if kume_sayisi <= 0:
                raise ValueError("kume_sayisi pozitif bir tamsayı olmalıdır.")
            sonuc = {
                "metin_kumeleme": metin_kumele_tfidf(
                    makaleler, kume_sayisi=kume_sayisi
                ),
                "bibliyografik_ag": bibliyografik_eslesme_agi(makaleler),
            }
            return json.dumps(sonuc, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, result=str)
    def literatur_rakip_bul(self, payload_json: str) -> str:
        """Proje özetine en yakın rakip çalışmaları TF-IDF benzerliğiyle JSON döner."""
        from core.literature_map import rakip_calismalari_bul

        try:
            veri = self._json_sozluk_coz(payload_json)
            ozet = veri.get("ozet")
            if not isinstance(ozet, str):
                raise ValueError("ozet bir metin olmalıdır.")
            makaleler = self._makale_listesi_dogrula(veri.get("makaleler"))
            ust_n = self._tamsayi_al(veri.get("ust_n"), 10, "ust_n")
            rakipler = rakip_calismalari_bul(
                ozet=ozet, makaleler=makaleler, ust_n=ust_n
            )
            return json.dumps({"rakipler": rakipler}, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, result=str)
    def literatur_bosluk_adaylari(self, payload_json: str) -> str:
        """Makale külliyatındaki literatür boşluk adaylarını JSON olarak döner."""
        from core.literature_map import bosluk_adaylari_bul

        try:
            veri = self._json_sozluk_coz(payload_json)
            makaleler = self._makale_listesi_dogrula(veri.get("makaleler"))
            ust_n = self._tamsayi_al(veri.get("ust_n"), 10, "ust_n")
            adaylar = bosluk_adaylari_bul(makaleler=makaleler, ust_n=ust_n)
            return json.dumps({"adaylar": adaylar}, ensure_ascii=False, allow_nan=False)
        except Exception as exc:
            return self._json_hata(str(exc))

    def _normalize_prosedurler(self, p):
        if not p or not isinstance(p, dict):
            return []
        
        raw_list = []
        seen_ids = set()
        seen_names = set()

        def _ekle(pr, default_exp_id=None):
            if not isinstance(pr, dict):
                return
            pr_copy = dict(pr)
            pid = str(pr_copy.get("id") or "").strip()
            pname = str(pr_copy.get("ad") or pr_copy.get("name") or pr_copy.get("title") or pr_copy.get("baslik") or "").strip()
            if not pname and not pid:
                return
            if not pname:
                pname = "İsimsiz Prosedür"
            
            if not pid:
                import uuid
                pid = str(uuid.uuid4())
                pr_copy["id"] = pid
            
            if pid in seen_ids:
                return
            if pname and pname in seen_names and not default_exp_id:
                return
            
            seen_ids.add(pid)
            if pname:
                seen_names.add(pname)
                
            pr_copy["ad"] = pname
            
            exp_id = (pr_copy.get("bagli_deney_id") or 
                      pr_copy.get("experiment_id") or 
                      pr_copy.get("experimentId") or 
                      default_exp_id)
            if exp_id:
                pr_copy["bagli_deney_id"] = str(exp_id)
                pr_copy["experiment_id"] = str(exp_id)

            malzemeler = pr_copy.get("malzemeler") or []
            if isinstance(malzemeler, list):
                norm_malz = []
                for m in malzemeler:
                    if not isinstance(m, dict):
                        continue
                    m_copy = dict(m)
                    isim = str(m_copy.get("name") or m_copy.get("isim") or "").strip()
                    miktar = str(m_copy.get("amount") if m_copy.get("amount") is not None else (m_copy.get("miktar") or "")).strip()
                    birim = str(m_copy.get("unit") or m_copy.get("birim") or "").strip()
                    env_id = m_copy.get("env_id") or m_copy.get("inventory_id") or m_copy.get("eid")
                    aciklama = str(m_copy.get("description") or m_copy.get("aciklama") or "").strip()
                    
                    m_copy["name"] = isim
                    m_copy["isim"] = isim
                    m_copy["amount"] = miktar
                    m_copy["miktar"] = miktar
                    m_copy["unit"] = birim
                    m_copy["birim"] = birim
                    m_copy["env_id"] = str(env_id) if env_id else None
                    m_copy["inventory_id"] = str(env_id) if env_id else None
                    m_copy["description"] = aciklama
                    m_copy["aciklama"] = aciklama
                    norm_malz.append(m_copy)
                pr_copy["malzemeler"] = norm_malz

            p_steps = pr_copy.get("protocol_steps")
            adimlar = pr_copy.get("adimlar")
            
            if isinstance(p_steps, list) and len(p_steps) > 0:
                if not isinstance(adimlar, list) or len(adimlar) == 0:
                    yeni_adimlar = []
                    for ps in p_steps:
                        if not isinstance(ps, dict):
                            continue
                        stype = str(ps.get("type") or "ACTION").upper()
                        if stype == "WAIT":
                            sec = ps.get("duration_seconds") or 0
                            dur_str = str(round(sec / 60)) if sec >= 60 else str(sec)
                            unit_str = "dk" if sec >= 60 else "sn"
                            yeni_adimlar.append({
                                "type": "wait",
                                "duration": dur_str,
                                "unit": unit_str,
                                "aciklama": ps.get("description") or "",
                                "completed_at": ps.get("completed_at")
                            })
                        elif stype == "MEASUREMENT":
                            yeni_adimlar.append({
                                "type": "measurement",
                                "description": ps.get("description") or "",
                                "measured_value": ps.get("measured_value") or "",
                                "unit": ps.get("unit") or "",
                                "completed_at": ps.get("completed_at")
                            })
                        elif stype == "ADD_SUBSTANCE":
                            s_name = ps.get("substance_name") or ""
                            amt = ps.get("amount") or ""
                            unit = ps.get("unit") or ""
                            desc = ps.get("description") or ""
                            yeni_adimlar.append({
                                "type": "substance",
                                "substance_name": s_name,
                                "amount": amt,
                                "unit": unit,
                                "aciklama": desc,
                                "completed_at": ps.get("completed_at"),
                                "malzeme": {"name": s_name, "amount": amt, "unit": unit}
                            })
                        else:
                            act = ps.get("action") or ps.get("text") or ps.get("description") or ""
                            yeni_adimlar.append({
                                "type": "step",
                                "text": act,
                                "aciklama": ps.get("description") or "",
                                "completed_at": ps.get("completed_at")
                            })
                    pr_copy["adimlar"] = yeni_adimlar
            elif isinstance(adimlar, list) and len(adimlar) > 0:
                if not isinstance(p_steps, list) or len(p_steps) == 0:
                    yeni_psteps = []
                    for a in adimlar:
                        if isinstance(a, str):
                            yeni_psteps.append({"type": "ACTION", "action": a, "description": ""})
                        elif isinstance(a, dict):
                            atype = str(a.get("type") or "step").lower()
                            if atype == "wait":
                                dur = float(a.get("duration") or 0)
                                un = str(a.get("unit") or "dk").lower()
                                sec = int(dur * 60) if un == "dk" else (int(dur * 3600) if un == "saat" else int(dur))
                                yeni_psteps.append({
                                    "type": "WAIT",
                                    "duration_seconds": sec,
                                    "description": a.get("aciklama") or a.get("description") or "",
                                    "completed_at": a.get("completed_at")
                                })
                            elif atype == "measurement":
                                yeni_psteps.append({
                                    "type": "MEASUREMENT",
                                    "description": a.get("description") or a.get("aciklama") or "",
                                    "measured_value": a.get("measured_value") or "",
                                    "unit": a.get("unit") or "",
                                    "completed_at": a.get("completed_at")
                                })
                            elif atype in ("substance", "add_substance"):
                                s_name = a.get("substance_name") or (a.get("malzeme") or {}).get("name") or ""
                                yeni_psteps.append({
                                    "type": "ADD_SUBSTANCE",
                                    "substance_name": s_name,
                                    "amount": a.get("amount") or (a.get("malzeme") or {}).get("amount") or "",
                                    "unit": a.get("unit") or (a.get("malzeme") or {}).get("unit") or "",
                                    "description": a.get("aciklama") or a.get("description") or "",
                                    "completed_at": a.get("completed_at")
                                })
                            else:
                                yeni_psteps.append({
                                    "type": "ACTION",
                                    "action": a.get("text") or a.get("action") or "",
                                    "description": a.get("aciklama") or a.get("description") or "",
                                    "completed_at": a.get("completed_at")
                                })
                    pr_copy["protocol_steps"] = yeni_psteps
            elif isinstance(adimlar, str) and adimlar.strip():
                lines = [l.strip() for l in adimlar.split("\n") if l.strip()]
                pr_copy["adimlar"] = [{"type": "step", "text": l} for l in lines]
                pr_copy["protocol_steps"] = [{"type": "ACTION", "action": l} for l in lines]

            if not pr_copy.get("son_guncelleme") or str(pr_copy.get("son_guncelleme")).strip() == "":
                up = pr_copy.get("updated_at")
                if up:
                    try:
                        import datetime
                        if isinstance(up, (int, float)):
                            pr_copy["son_guncelleme"] = datetime.date.fromtimestamp(up).isoformat()
                        else:
                            pr_copy["son_guncelleme"] = str(up)[:10]
                    except Exception:
                        import datetime
                        pr_copy["son_guncelleme"] = datetime.date.today().isoformat()
                else:
                    import datetime
                    pr_copy["son_guncelleme"] = datetime.date.today().isoformat()
                    
            raw_list.append(pr_copy)

        for pr in (p.get("prosedur_listesi") or []):
            _ekle(pr)
        for pr in (p.get("procedures") or []):
            _ekle(pr)
        for pr in (p.get("prosedurler") or []):
            _ekle(pr)

        deneyler = p.get("deneyler") or p.get("experiments") or []
        for d in deneyler:
            if not isinstance(d, dict):
                continue
            did = d.get("id")
            for dpr in (d.get("prosedur_listesi") or []):
                _ekle(dpr, default_exp_id=did)
            for dpr in (d.get("procedures") or []):
                _ekle(dpr, default_exp_id=did)

        return raw_list

    @pyqtSlot(str)
    def save_prosedur_html(self, data_json):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        import json
        try:
            data = json.loads(data_json)
            if not data.get("ad"): return

            exp_id = data.get("bagli_deney_id") or data.get("experiment_id") or data.get("experimentId")
            if exp_id:
                data["bagli_deney_id"] = str(exp_id)
                data["experiment_id"] = str(exp_id)
            else:
                data.pop("bagli_deney_id", None)
                data.pop("experiment_id", None)

            if not data.get("id"):
                import uuid
                data["id"] = str(uuid.uuid4())
            import time
            data["updated_at"] = time.time()
            if not data.get("son_guncelleme"):
                import datetime
                data["son_guncelleme"] = datetime.date.today().isoformat()

            # Malzemeler çift yönlü senkronizasyonu
            if isinstance(data.get("malzemeler"), list):
                for m in data["malzemeler"]:
                    if isinstance(m, dict):
                        isim = m.get("name") or m.get("isim") or ""
                        miktar = m.get("amount") if m.get("amount") is not None else (m.get("miktar") or "")
                        birim = m.get("unit") or m.get("birim") or ""
                        env_id = m.get("env_id") or m.get("inventory_id")
                        aciklama = m.get("description") or m.get("aciklama") or ""
                        m["name"] = isim
                        m["isim"] = isim
                        m["amount"] = str(miktar)
                        m["miktar"] = str(miktar)
                        m["unit"] = str(birim)
                        m["birim"] = str(birim)
                        m["env_id"] = str(env_id) if env_id else None
                        m["inventory_id"] = str(env_id) if env_id else None
                        m["description"] = str(aciklama)
                        m["aciklama"] = str(aciklama)

            # Güncelle veya Ekle
            original_ad = data.get("original_ad")
            prosedurler = list(p.get("prosedur_listesi") or p.get("procedures") or [])
            
            found_idx = -1
            if original_ad:
                for i, pr in enumerate(prosedurler):
                    if pr.get("ad") == original_ad or (pr.get("id") and pr.get("id") == data.get("id")):
                        found_idx = i
                        break
            if found_idx < 0:
                for i, pr in enumerate(prosedurler):
                    if pr.get("id") and pr.get("id") == data.get("id"):
                        found_idx = i
                        break

            if "original_ad" in data:
                del data["original_ad"]

            if found_idx >= 0:
                prosedurler[found_idx] = data
            else:
                prosedurler.append(data)
                
            p["prosedur_listesi"] = prosedurler
            p["procedures"] = list(prosedurler)

            # Bağlı deney varsa deneyin procedure_ids listesine de ekle
            if exp_id:
                for d in (p.get("deneyler") or p.get("experiments") or []):
                    if isinstance(d, dict) and str(d.get("id")) == str(exp_id):
                        p_ids = d.setdefault("procedure_ids", [])
                        if data["id"] not in p_ids:
                            p_ids.append(data["id"])
                        alt_list = d.setdefault("prosedur_listesi", [])
                        d_idx = next((i for i, pr in enumerate(alt_list) if pr.get("id") == data["id"]), -1)
                        if d_idx >= 0:
                            alt_list[d_idx] = data
                        else:
                            alt_list.append(data)
                        break

            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
        except Exception as e:
            if hasattr(self.main_window, "log_ekle"):
                self.main_window.log_ekle(f"[Prosedür] Kaydetme hatası: {e}")
            print("Prosedür HTML kaydetme hatası:", e)

    @pyqtSlot(str)
    def delete_prosedur_html(self, name):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        from PyQt5.QtWidgets import QMessageBox
        if ModernMessageBox.question(self.main_window, "Sil", f"'{name}' prosedür kaydı silinsin mi?", QMessageBox.Yes|QMessageBox.No) == QMessageBox.Yes:
            mevcut = p.get("prosedur_listesi") or p.get("procedures") or []
            silinecekler = [pr for pr in mevcut if pr.get("ad") == name]
            p["prosedur_listesi"] = [pr for pr in mevcut if pr.get("ad") != name]
            p["procedures"] = list(p["prosedur_listesi"])
            del_ids = p.setdefault("deleted_procedure_ids", [])
            if name not in del_ids:
                del_ids.append(name)
            for sp in silinecekler:
                sp_id = sp.get("id")
                if sp_id and sp_id not in del_ids:
                    del_ids.append(sp_id)
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)

    def _kendi_epostam(self):
        ayarlar = getattr(self.main_window, "ayarlar", None)
        if isinstance(ayarlar, dict):
            for anahtar in ("user_email", "user_mail", "eposta", "email"):
                deger = str(ayarlar.get(anahtar) or "").strip().casefold()
                if "@" in deger:
                    return deger
        aday = str(self._kullanici_adi() or "").strip().casefold()
        return aday if "@" in aday else ""

    def _kopyalanabilir_uyelik(self, p, pid, eski_kume, kendi_adim, kendi_eposta):
        if str(pid) in eski_kume:
            return True
        uyeler = p.get("uyeler")
        if isinstance(uyeler, str):
            uyeler = string_to_uyeler(uyeler)
        elif not isinstance(uyeler, list):
            uyeler = []
        uyeler = uyeler or string_to_uyeler(_metin_deger(p.get("arastirmacilar")))
        for u in uyeler:
            if not isinstance(u, dict):
                continue
            ad = unvani_temizle(display_ad(u))
            if ad and kendi_adim and ad_eslesir(ad, kendi_adim):
                return True
            eposta = str(u.get("email") or "").strip().casefold()
            if eposta and kendi_eposta and eposta == kendi_eposta:
                return True
        return False

    @staticmethod
    def _baslangic_sira_key(kayit):
        metin = _metin_deger(kayit.get("baslangic"))[:10]
        ts = None
        if metin:
            try:
                ts = datetime.date.fromisoformat(metin).toordinal()
            except ValueError:
                ts = None
        ad = _metin_deger(kayit.get("ad")).casefold()
        if ts is None:
            return (1, 0, ad)
        return (0, -ts, ad)

    @staticmethod
    def _benzersiz_prosedur_ad(ad, mevcut_adlar):
        if ad not in mevcut_adlar:
            return ad
        adaylar = [f"{ad} (kopya)"]
        adaylar.extend(f"{ad} (kopya {n})" for n in range(2, 21))
        for aday in adaylar:
            if aday not in mevcut_adlar:
                return aday
        return f"{ad} (kopya {time.time():.0f})"

    @pyqtSlot(result=str)
    def kopyalanabilir_projeler(self):
        import json
        try:
            projeler = self.main_window.projeler or {}
            ensure_migrated(projeler)
            kaynak_pid = str(self.main_window._active_pid or "")
            eski_kume = {str(x) for x in self._kullanici_proje_kumeleri()}
            kendi_adim = _kendi_adim(self.main_window)
            kendi_eposta = self._kendi_epostam()
            liste = []
            for pid, p in projeler.items():
                if not isinstance(p, dict):
                    continue
                pid = str(pid)
                if kaynak_pid and pid == kaynak_pid:
                    continue
                if not self._kopyalanabilir_uyelik(p, pid, eski_kume, kendi_adim, kendi_eposta):
                    continue
                liste.append({
                    "id": pid,
                    "ad": str(p.get("ad") or ""),
                    "baslangic": str(p.get("baslangic") or ""),
                    "paylasildi": bool(p.get("shared_drive_folder_id") or p.get("drive_id")),
                })
            liste.sort(key=self._baslangic_sira_key)
            return json.dumps({"projeler": liste}, ensure_ascii=False)
        except Exception:
            return json.dumps({"projeler": []}, ensure_ascii=False)

    @pyqtSlot(str, result=str)
    def copy_prosedur_html(self, data_json):
        import json, copy
        try:
            ensure_migrated(self.main_window.projeler or {})
            istek = json.loads(data_json) if data_json else None
            if not isinstance(istek, dict):
                return json.dumps({"ok": False, "hata": "gecersiz istek"}, ensure_ascii=False)

            kaynak_ad = str(istek.get("kaynak_ad") or "").strip()
            hedefler = istek.get("hedefler")
            if isinstance(hedefler, (list, tuple)):
                adaylar = [str(h).strip() for h in hedefler if str(h or "").strip()]
            elif isinstance(hedefler, str) and hedefler.strip():
                adaylar = [hedefler.strip()]
            else:
                adaylar = []
            hedef_listesi = list(dict.fromkeys(adaylar))

            projeler = self.main_window.projeler or {}
            proje_map = {str(k): v for k, v in projeler.items() if isinstance(v, dict)}
            kaynak_pid = str(self.main_window._active_pid or "")
            if not kaynak_pid:
                return json.dumps({"ok": False, "hata": "aktif proje yok"}, ensure_ascii=False)
            kaynak = proje_map.get(kaynak_pid)
            if kaynak is None:
                return json.dumps({"ok": False, "hata": "proje bulunamadı"}, ensure_ascii=False)
            if not kaynak_ad:
                return json.dumps({"ok": False, "hata": "kaynak_ad boş"}, ensure_ascii=False)

            kaynak_liste = kaynak.get("prosedur_listesi") or []
            if not isinstance(kaynak_liste, list):
                kaynak_liste = []
            kaynak_index = istek.get("kaynak_index")
            kaynak_prosedur = None
            if (
                isinstance(kaynak_index, int)
                and not isinstance(kaynak_index, bool)
                and 0 <= kaynak_index < len(kaynak_liste)
            ):
                aday_kayit = kaynak_liste[kaynak_index]
                if isinstance(aday_kayit, dict) and aday_kayit.get("ad") == kaynak_ad:
                    kaynak_prosedur = aday_kayit
            if kaynak_prosedur is None:
                kaynak_prosedur = next(
                    (pr for pr in kaynak_liste
                     if isinstance(pr, dict) and pr.get("ad") == kaynak_ad),
                    None,
                )
            if kaynak_prosedur is None:
                return json.dumps({"ok": False, "hata": "prosedur_bulunamadi"}, ensure_ascii=False)

            eklenen = []
            atlanan = []
            eski_kume = {str(x) for x in self._kullanici_proje_kumeleri()}
            kendi_adim = _kendi_adim(self.main_window)
            kendi_eposta = self._kendi_epostam()

            for hedef_pid in hedef_listesi:
                hedef = proje_map.get(hedef_pid)
                if hedef is None:
                    atlanan.append({"pid": hedef_pid, "sebep": "proje_bulunamadi"})
                    continue
                if hedef_pid == kaynak_pid:
                    atlanan.append({"pid": hedef_pid, "sebep": "kendine_kopyalanamaz"})
                    continue
                if not str(hedef.get("id") or "").strip():
                    atlanan.append({"pid": hedef_pid, "sebep": "gecersiz_hedef"})
                    continue
                if not self._kopyalanabilir_uyelik(
                    hedef, hedef_pid, eski_kume, kendi_adim, kendi_eposta
                ):
                    atlanan.append({"pid": hedef_pid, "sebep": "uye_degilsin"})
                    continue
                mevcut = hedef.get("prosedur_listesi")
                if not isinstance(mevcut, list):
                    atlanan.append({"pid": hedef_pid, "sebep": "bozuk_liste"})
                    print("kopya hedef hatası:", hedef_pid, "prosedur_listesi liste değil")
                    continue
                try:
                    kopya = copy.deepcopy(kaynak_prosedur)
                    kopya.pop("original_ad", None)
                    kopya.pop("bagli_deney_id", None)
                    mevcut_adlar = {
                        str(pr.get("ad") or "")
                        for pr in mevcut if isinstance(pr, dict)
                    }
                    kopya_ad = self._benzersiz_prosedur_ad(kaynak_ad, mevcut_adlar)
                    kopya["ad"] = kopya_ad
                    mevcut.append(kopya)
                    self.main_window.audit_log_ekle(
                        hedef_pid,
                        f"'{kaynak_ad}' prosedürü '{kopya_ad}' olarak '{hedef.get('ad', '')}' projesine kopyalandı",
                        action="PROSEDUR_KOPYALANDI",
                        target=kopya_ad,
                    )
                    eklenen.append({"pid": hedef_pid, "ad": kopya_ad})
                except Exception as e:
                    detay = " ".join(str(e).split())[:120] or type(e).__name__
                    atlanan.append({"pid": hedef_pid, "sebep": "hata", "detay": detay})
                    print("kopya hedef hatası:", hedef_pid, e)
                    continue

            if eklenen:
                self._send_dashboard_data(self.main_window._active_pid)
                return json.dumps(
                    {
                        "ok": True,
                        "eklenen": eklenen,
                        "atlanan": atlanan,
                        "toplam": len(eklenen),
                    },
                    ensure_ascii=False,
                )
            if atlanan:
                return json.dumps(
                    {
                        "ok": False,
                        "hata": "hedeflere_kopyalanamadi",
                        "eklenen": eklenen,
                        "atlanan": atlanan,
                        "toplam": 0,
                    },
                    ensure_ascii=False,
                )
            return json.dumps(
                {
                    "ok": True,
                    "eklenen": eklenen,
                    "atlanan": atlanan,
                    "toplam": 0,
                },
                ensure_ascii=False,
            )
        except Exception as e:
            print("Prosedür kopyalama hatası:", e)
            return json.dumps({"ok": False, "hata": "kopyalama_hatası"}, ensure_ascii=False)

    @pyqtSlot(str, result=str)
    def save_lab_defteri_html(self, data_json):
        import json, datetime, uuid
        pid = self.main_window._active_pid
        if not pid:
            return json.dumps({"ok": False, "hata": "aktif proje yok"}, ensure_ascii=False)
        p = self.main_window.projeler.get(pid)
        if not p:
            return json.dumps({"ok": False, "hata": "proje bulunamadı"}, ensure_ascii=False)

        try:
            data = json.loads(data_json)
            _ld_ekleri_yerellestir(data)
            # Yukleme kayit acilmadan bitmis olabilir: drive_id oncelikle
            # onbellekten geriye donuk baglanir (Faz-1 zarfi dahil).
            _ld_ekleri_onbellekten_bagla(data)
            tarih = data.get("tarih")
            if tarih:
                tarih = normalize_lab_tarih(tarih)
            else:
                tarih = datetime.datetime.now().strftime("%d.%m.%Y %H:%M:%S")
            data["tarih"] = tarih
            
            if not data.get("id"):
                data["id"] = str(uuid.uuid4())
                
            lab_defteri = p.get("lab_defteri", [])
            
            # Find and update or append
            found_idx = -1
            for i, note in enumerate(lab_defteri):
                if note.get("id") == data.get("id") or (data.get("original_tarih") and note.get("tarih") == data.get("original_tarih")):
                    found_idx = i
                    break
                    
            if "original_tarih" in data:
                del data["original_tarih"]
                
            if found_idx >= 0:
                lab_defteri[found_idx] = data
            else:
                lab_defteri.append(data)
                self.main_window.audit_logger.log_action("NOT_EKLENDI", data.get("kimler", "Sistem"), f"Not eklendi: {tarih}")
                
            lab_defteri_sirala_ve_duzelt(lab_defteri)
            p["lab_defteri"] = lab_defteri
            self.main_window._proje_guncelle_sync(p)
            try:
                doc_rag.enqueue_index_lab_note(p, UPLOADS_DIR, data)
            except Exception:
                pass
            self._send_dashboard_data(pid)
            return json.dumps({"ok": True, "id": data.get("id"), "tarih": data.get("tarih")}, ensure_ascii=False)
        except Exception as e:
            print("Lab Defteri HTML kaydetme hatası:", e)
            return json.dumps({"ok": False, "hata": str(e)}, ensure_ascii=False)

    @pyqtSlot(str)
    def delete_lab_defteri_html(self, note_id):
        if not note_id:
            return
        pid = self.main_window._active_pid
        if not pid:
            return
        p = self.main_window.projeler.get(pid)
        if not p:
            return

        target = next((n for n in p.get("lab_defteri", []) if n.get("id") == note_id or n.get("tarih") == note_id), None)
        if not target or target.get("undeletable"):
            return

        p["lab_defteri"] = [n for n in p.get("lab_defteri", []) if n.get("id") != note_id and n.get("tarih") != note_id]
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)

    @pyqtSlot(str)
    def save_deney_html(self, data_json):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        import json, uuid
        try:
            data = json.loads(data_json)
            
            if not data.get("id"):
                data["id"] = str(uuid.uuid4())
                
            # Durum normalizasyonu: mobil uyumlulugu icin tek kanonik FINISHED
            # (COMPLETED eski birakilmissa FINISHED'a cevir; PAUSED/CANCELLED aynen yazilir)
            if data.get("durum") == "COMPLETED":
                data["durum"] = "FINISHED"
            
            # experiments fallback (mobil kopru hem "deneyler" hem "experiments" yazabiliyor)
            deney_key = "deneyler" if p.get("deneyler") else ("experiments" if p.get("experiments") else None)
            if deney_key is None:
                deney_key = "deneyler"
                p[deney_key] = []
            deneyler = p[deney_key]
            
            found_idx = -1
            for i, deney in enumerate(deneyler):
                if deney.get("id") == data.get("id"):
                    found_idx = i
                    break
                    
            if found_idx >= 0:
                # Veri kaybini onle: existing nesne uzerine form alanlarini uygula.
                # Formda olmayan alanlar (tarih, defter, prosedur_listesi, procedure_ids,
                # sorumlu, sapmalar, ornek_kodlari vb.) aynen korunur.
                existing = deneyler[found_idx]
                merged = dict(existing)
                # Formdan gelen alan whitelist'i
                for key in ("ad", "planlananBitis", "arastirmacilar", "durum", "sorumlu", "tarih"):
                    if key in data:
                        merged[key] = data[key]
                # Alt koleksiyonlar: formda geliyorsa kullan, gelmiyorsa existing'i tasi
                if "duzenekler" in data:
                    eski_duz = existing.get("duzenekler") if isinstance(existing.get("duzenekler"), dict) else {}
                    yeni_duz = data["duzenekler"] if isinstance(data["duzenekler"], dict) else {}
                    merged["duzenekler"] = {**eski_duz, **yeni_duz}
                if "bagli_ornekler" in data:
                    merged["bagli_ornekler"] = data["bagli_ornekler"]
                if "sapmalar" in data:
                    eski_sapma = existing.get("sapmalar") or []
                    yeni_sapma = data["sapmalar"] or []
                    merged["sapmalar"] = data["sapmalar"]
                    if yeni_sapma != eski_sapma:
                        self.main_window.audit_logger.log_action(
                            "SAPMA_KAYDEDILDI",
                            ",".join(data.get("arastirmacilar", ["Sistem"])),
                            f"Deney: {data.get('ad','')} — {len(yeni_sapma)} sapma kaydı"
                        )
                merged["id"] = data["id"]
                deneyler[found_idx] = merged
            else:
                if "duzenekler" not in data: data["duzenekler"] = {"siseler": [], "tupler": [], "plateler": [], "petriler": [], "erlenler": []}
                if "bagli_ornekler" not in data: data["bagli_ornekler"] = []
                data.setdefault("sapmalar", [])
                deneyler.append(data)
                self.main_window.audit_logger.log_action("DENEY_BASLATILDI", ",".join(data.get("arastirmacilar", ["Sistem"])), f"Deney: {data.get('ad','')}")
                
            p[deney_key] = deneyler
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
        except Exception as e:
            if hasattr(self.main_window, "log_ekle"):
                self.main_window.log_ekle(f"[Deney] Kaydetme hatası: {e}")
            print("Deney HTML kaydetme hatası:", e)

    @pyqtSlot(str)
    def delete_deney_html(self, deney_id):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        # Bos id ile silme yapma (tum id'siz kayitlari silerdi)
        if not deney_id: return
        
        from PyQt5.QtWidgets import QMessageBox
        if ModernMessageBox.question(self.main_window, "Sil", "Bu deney silinsin mi?", QMessageBox.Yes|QMessageBox.No) == QMessageBox.Yes:
            # experiments fallback: hangi anahtarda veri varsa onun uzerinde sil
            deney_key = "deneyler" if p.get("deneyler") else ("experiments" if p.get("experiments") else "deneyler")
            p[deney_key] = [d for d in (p.get(deney_key) or []) if d.get("id") != deney_id]
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)

    # ── Sıvı Besiyeri Erlen Düzeneği API Köprüsü ──────────────────────────

    def _erlen_payload_coz(self, payload) -> dict:
        if payload is None or payload == "":
            return {}
        if isinstance(payload, dict):
            return dict(payload)
        if isinstance(payload, str):
            return self._json_sozluk_coz(payload)
        raise ValueError("Geçersiz payload biçimi (JSON metni veya sözlük bekleniyor).")

    def _erlen_deney_bul(self, pid, deney_id):
        resolved_pid = str(pid or "").strip() or getattr(self.main_window, "_active_pid", None)
        if not resolved_pid:
            raise ValueError("Aktif proje seçili değil.")
        p = self.main_window.projeler.get(resolved_pid)
        if not isinstance(p, dict):
            raise ValueError(f"Proje bulunamadı: {resolved_pid}")

        did = str(deney_id or "").strip()
        if not did:
            raise ValueError("Deney kimliği (deney_id) boş olamaz.")

        for key in ("deneyler", "experiments"):
            liste = p.get(key)
            if isinstance(liste, list):
                for d in liste:
                    if isinstance(d, dict) and str(d.get("id") or "") == did:
                        return resolved_pid, p, d

        raise ValueError(f"Deney bulunamadı: {did}")

    def _erlen_listesi_hazirla(self, deney: dict) -> list:
        duz = deney.get("duzenekler")
        if not isinstance(duz, dict):
            duz = {"siseler": [], "tupler": [], "plateler": [], "petriler": [], "erlenler": []}
            deney["duzenekler"] = duz
        erlenler = duz.get("erlenler")
        if not isinstance(erlenler, list):
            erlenler = []
            duz["erlenler"] = erlenler
        return erlenler

    def _erlen_bul_veya_materyalize(self, p: dict, deney: dict, erlen_id: str) -> tuple[list, int]:
        eid = str(erlen_id or "").strip()
        if not eid:
            raise ValueError("Erlen kimliği (erlen_id) boş olamaz.")
        erlenler = self._erlen_listesi_hazirla(deney)
        for idx, item in enumerate(erlenler):
            if isinstance(item, dict) and str(item.get("id") or "") == eid:
                return erlenler, idx

        # Mobil setup_ids üzerinden gelen erlen henüz yerel duzenekler["erlenler"] içinde yoksa materyalize et
        dosyalar = p.get("dosyalar") if isinstance(p.get("dosyalar"), list) else None
        norm_erlenler = normalize_duzenekler(deney, dosyalar).get("erlenler") or []
        for item in norm_erlenler:
            if isinstance(item, dict) and str(item.get("id") or "") == eid:
                erlenler.append(dict(item))
                return erlenler, len(erlenler) - 1

        raise ValueError(f"Erlen bulunamadı: {eid}")

    def _erlen_envanter_adi_coz(self, pid: str, media_name: str, inventory_id) -> tuple[str, str | None]:
        m_name = str(media_name or "").strip()
        inv_clean = str(inventory_id).strip() if inventory_id not in (None, "") else None
        if inv_clean and not m_name:
            for item in self._gorunur_envanterler(pid):
                if str(item.get("eid") or "").strip() == inv_clean:
                    m_name = str(item.get("ad") or "").strip()
                    break
        return m_name, inv_clean

    def _erlen_kaydet_ve_yayinla(self, pid: str, p: dict, audit_action: str, audit_detail: str) -> None:
        audit_logger = getattr(self.main_window, "audit_logger", None)
        if audit_logger is not None and hasattr(audit_logger, "log_action"):
            try:
                kullanici = self._kullanici_adi() or "Sistem"
                audit_logger.log_action(audit_action, kullanici, audit_detail)
            except Exception:
                pass
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)

    @staticmethod
    def _erlen_yanit(erlen: dict | None, erlenler: list, extra: dict | None = None) -> str:
        from core.erlen_logic import hesapla_buyume_kinetigi, normalize_erlen_dict, toplam_hacim_ml

        paket: dict = {
            "ok": True,
            "erlenler": [normalize_erlen_dict(e) for e in erlenler if isinstance(e, dict)],
        }
        if erlen is not None:
            norm = normalize_erlen_dict(erlen)
            paket["erlen"] = norm
            paket["toplam_hacim_ml"] = toplam_hacim_ml(norm)
            paket["kinetik"] = hesapla_buyume_kinetigi(norm)
        if extra:
            paket.update(extra)
        return json.dumps(paket, ensure_ascii=False, allow_nan=False)

    @pyqtSlot(str, result=str)
    def erlen_envanter_secenekleri(self, pid: str = "") -> str:
        """Erlen besiyeri seçimi için hazır sıvı besiyerlerini ve görünür envanteri JSON döner."""
        from core.erlen_logic import HAZIR_SIVI_BESIYERLERI

        try:
            resolved_pid = str(pid or "").strip() or getattr(self.main_window, "_active_pid", None)
            gorunur = self._gorunur_envanterler(resolved_pid)
            secenekler = [
                {
                    "eid": str(k.get("eid") or ""),
                    "ad": str(k.get("ad") or ""),
                    "miktar": k.get("miktar", 0),
                    "birim": str(k.get("birim") or ""),
                    "kapsam": str(k.get("kapsam") or ""),
                    "lokasyon": str(k.get("lokasyon") or ""),
                    "lot": str(k.get("lot") or ""),
                    "skt": str(k.get("skt") or ""),
                }
                for k in gorunur
                if isinstance(k, dict) and str(k.get("ad") or "").strip()
            ]
            return json.dumps(
                {
                    "ok": True,
                    "hazir_besiyerleri": list(HAZIR_SIVI_BESIYERLERI),
                    "envanter": secenekler,
                },
                ensure_ascii=False,
                allow_nan=False,
            )
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, str, str, result=str)
    def erlen_ekle(self, pid: str, deney_id: str, payload) -> str:
        """Deneye yeni bir Sıvı Besiyeri Erlen düzeneği ekler."""
        from core.erlen_logic import sonraki_erlen_kodu, yeni_erlen_dict

        try:
            resolved_pid, p, deney = self._erlen_deney_bul(pid, deney_id)
            veri = self._erlen_payload_coz(payload)
            erlenler = self._erlen_listesi_hazirla(deney)

            dosyalar = p.get("dosyalar") if isinstance(p.get("dosyalar"), list) else None
            tum_erlenler = normalize_duzenekler(deney, dosyalar).get("erlenler") or erlenler
            kod = str(veri.get("code") or "").strip() or sonraki_erlen_kodu(tum_erlenler)
            label = str(veri.get("label") if "label" in veri else (veri.get("ad") or "")).strip()

            m_name, inv_id = self._erlen_envanter_adi_coz(
                resolved_pid,
                veri.get("media_name", ""),
                veri.get("inventory_id"),
            )
            color_hex = str(veri.get("color_hex") or "").strip()

            erlen = yeni_erlen_dict(
                code=kod,
                label=label,
                capacity_ml=veri.get("capacity_ml", 250.0),
                initial_volume_ml=veri.get("initial_volume_ml", 0.0),
                media_name=m_name,
                color_hex=color_hex,
                inventory_id=inv_id,
                temperature_c=veri.get("temperature_c", 37.0) if "temperature_c" in veri else 37.0,
                shaking_rpm=veri.get("shaking_rpm", 180) if "shaking_rpm" in veri else 180,
                organism_name=veri.get("organism_name", ""),
                sample_id=veri.get("sample_id"),
                target_working_volume_ml=veri.get("target_working_volume_ml"),
                status=veri.get("status", "PREPARED"),
                od_to_cfu_factor=veri.get("od_to_cfu_factor", 8.0e8),
                incubation_start_millis=veri.get("incubation_start_millis"),
                notes=veri.get("notes", ""),
                erlen_id=veri.get("id"),
            )
            erlenler.append(erlen)
            self._erlen_kaydet_ve_yayinla(
                resolved_pid,
                p,
                "ERLEN_EKLENDI",
                f"Deney: {deney.get('ad', deney_id)} — Erlen: {erlen['code']} ({erlen['label'] or erlen['capacity_ml']} mL)",
            )
            return self._erlen_yanit(erlen, erlenler)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, str, str, str, result=str)
    def erlen_guncelle(self, pid: str, deney_id: str, erlen_id: str, payload) -> str:
        """Mevcut erlenin üstverisini (kapasite, ad, RPM, sıcaklık, durum, not vb.) günceller."""
        from core.erlen_logic import (
            ERLEN_STATUSES,
            normalize_erlen_dict,
            toplam_hacim_ml,
        )

        try:
            resolved_pid, p, deney = self._erlen_deney_bul(pid, deney_id)
            veri = self._erlen_payload_coz(payload)
            erlenler, idx = self._erlen_bul_veya_materyalize(p, deney, erlen_id)
            mevcut = normalize_erlen_dict(erlenler[idx])
            mevcut_hacim = toplam_hacim_ml(mevcut)

            if "code" in veri:
                yeni_kod = str(veri.get("code") or "").strip()
                if yeni_kod:
                    mevcut["code"] = yeni_kod
            if "label" in veri:
                mevcut["label"] = str(veri.get("label") or "").strip()
            elif "ad" in veri:
                mevcut["label"] = str(veri.get("ad") or "").strip()

            if "capacity_ml" in veri and veri.get("capacity_ml") is not None:
                yeni_cap = float(veri["capacity_ml"])
                if not math.isfinite(yeni_cap) or yeni_cap <= 0.0:
                    raise ValueError("Kapasite 0'dan büyük olmalıdır.")
                if yeni_cap + 1e-6 < mevcut_hacim:
                    raise ValueError(
                        f"Kapasite ({yeni_cap:.2f} mL) mevcut sıvı hacminden ({mevcut_hacim:.2f} mL) küçük olamaz."
                    )
                mevcut["capacity_ml"] = round(yeni_cap, 6)

            if "target_working_volume_ml" in veri and veri.get("target_working_volume_ml") is not None:
                hedef = float(veri["target_working_volume_ml"])
                if not math.isfinite(hedef) or hedef <= 0.0:
                    raise ValueError("Hedef çalışma hacmi 0'dan büyük olmalıdır.")
                mevcut["target_working_volume_ml"] = round(min(hedef, mevcut["capacity_ml"]), 6)

            if "temperature_c" in veri:
                val = veri.get("temperature_c")
                mevcut["temperature_c"] = None if val in (None, "") else float(val)

            if "shaking_rpm" in veri:
                val = veri.get("shaking_rpm")
                mevcut["shaking_rpm"] = None if val in (None, "") else int(round(float(val)))

            if "organism_name" in veri:
                mevcut["organism_name"] = str(veri.get("organism_name") or "").strip()

            if "sample_id" in veri:
                sid = veri.get("sample_id")
                mevcut["sample_id"] = str(sid).strip() if sid not in (None, "") else None

            if "od_to_cfu_factor" in veri and veri.get("od_to_cfu_factor") is not None:
                faktor = float(veri["od_to_cfu_factor"])
                if not math.isfinite(faktor) or faktor <= 0.0:
                    raise ValueError("OD600→CFU/mL dönüşüm katsayısı 0'dan büyük olmalıdır.")
                mevcut["od_to_cfu_factor"] = faktor

            if "status" in veri and veri.get("status"):
                st = str(veri["status"]).strip().upper()
                if st not in ERLEN_STATUSES:
                    raise ValueError(f"Geçersiz erlen durumu: {st}")
                mevcut["status"] = st
                if st == "INCUBATING" and mevcut.get("incubation_start_millis") is None and "incubation_start_millis" not in veri:
                    mevcut["incubation_start_millis"] = int(time.time() * 1000)

            if "incubation_start_millis" in veri:
                val = veri.get("incubation_start_millis")
                mevcut["incubation_start_millis"] = None if val in (None, "") else int(val)

            if "notes" in veri:
                mevcut["notes"] = str(veri.get("notes") or "").strip()

            guncel = normalize_erlen_dict(mevcut)
            erlenler[idx] = guncel
            self._erlen_kaydet_ve_yayinla(
                resolved_pid,
                p,
                "ERLEN_GUNCELLENDI",
                f"Deney: {deney.get('ad', deney_id)} — Erlen: {guncel['code']}",
            )
            return self._erlen_yanit(guncel, erlenler)
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, str, str, result=str)
    def erlen_sil(self, pid: str, deney_id: str, erlen_id: str) -> str:
        """Deneyden belirtilen erleni siler."""
        try:
            resolved_pid, p, deney = self._erlen_deney_bul(pid, deney_id)
            eid = str(erlen_id or "").strip()
            if not eid:
                raise ValueError("Silinecek erlen kimliği (erlen_id) boş olamaz.")

            erlenler = self._erlen_listesi_hazirla(deney)
            hedef = next((e for e in erlenler if isinstance(e, dict) and str(e.get("id") or "") == eid), None)
            if hedef is None:
                raise ValueError(f"Erlen bulunamadı: {eid}")

            erlenler[:] = [e for e in erlenler if not (isinstance(e, dict) and str(e.get("id") or "") == eid)]
            self._erlen_kaydet_ve_yayinla(
                resolved_pid,
                p,
                "ERLEN_SILINDI",
                f"Deney: {deney.get('ad', deney_id)} — Erlen: {hedef.get('code', eid)}",
            )
            return self._erlen_yanit(None, erlenler, extra={"deleted_id": eid})
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, str, str, str, result=str)
    def erlen_cekim_ve_tamamla(self, pid: str, deney_id: str, erlen_id: str, payload) -> str:
        """Erlenden homojen sıvı çekimi yapar ve opsiyonel olarak taze besiyeriyle tamamlar."""
        from core.erlen_logic import homojen_cekim_ve_tamamla

        try:
            resolved_pid, p, deney = self._erlen_deney_bul(pid, deney_id)
            veri = self._erlen_payload_coz(payload)
            erlenler, idx = self._erlen_bul_veya_materyalize(p, deney, erlen_id)

            m_name, inv_id = self._erlen_envanter_adi_coz(
                resolved_pid,
                veri.get("media_name", ""),
                veri.get("inventory_id"),
            )
            guncel, event = homojen_cekim_ve_tamamla(
                erlenler[idx],
                withdraw_ml=veri.get("withdraw_ml", 0.0),
                purpose=veri.get("purpose", ""),
                auto_replenish=bool(veri.get("auto_replenish", False)),
                media_name=m_name,
                color_hex=str(veri.get("color_hex") or "").strip() or "#38BDF8",
                inventory_id=inv_id,
                add_estimated_pop=bool(veri.get("add_estimated_pop", True)),
                elapsed_hours=veri.get("elapsed_hours"),
                note=veri.get("note", ""),
            )
            erlenler[idx] = guncel
            self._erlen_kaydet_ve_yayinla(
                resolved_pid,
                p,
                "ERLEN_CEKIM",
                f"Deney: {deney.get('ad', deney_id)} — Erlen: {guncel['code']} — -{event['delta_withdraw_ml']} mL"
                + (f" / +{event['delta_add_ml']} mL {event['added_media_name'] or ''}" if event["delta_add_ml"] > 0 else ""),
            )
            return self._erlen_yanit(guncel, erlenler, extra={"event": event})
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, str, str, str, result=str)
    def erlen_besiyeri_ekle(self, pid: str, deney_id: str, erlen_id: str, payload) -> str:
        """Erlene manuel besiyeri ekler veya hedef hacme tamamlar (`is_top_up=True`)."""
        from core.erlen_logic import besiyeri_ekle_veya_tamamla

        try:
            resolved_pid, p, deney = self._erlen_deney_bul(pid, deney_id)
            veri = self._erlen_payload_coz(payload)
            erlenler, idx = self._erlen_bul_veya_materyalize(p, deney, erlen_id)

            m_name, inv_id = self._erlen_envanter_adi_coz(
                resolved_pid,
                veri.get("media_name", ""),
                veri.get("inventory_id"),
            )
            amount_val = veri.get("amount_or_target_ml")
            if amount_val is None:
                amount_val = veri.get("target_ml") if veri.get("is_top_up") else veri.get("amount_ml")

            guncel, event = besiyeri_ekle_veya_tamamla(
                erlenler[idx],
                media_name=m_name,
                color_hex=str(veri.get("color_hex") or "").strip() or "#38BDF8",
                inventory_id=inv_id,
                amount_or_target_ml=amount_val if amount_val is not None else 0.0,
                is_top_up=bool(veri.get("is_top_up", False)),
                add_estimated_pop=bool(veri.get("add_estimated_pop", False)),
                elapsed_hours=veri.get("elapsed_hours"),
                note=veri.get("note", ""),
            )
            erlenler[idx] = guncel
            self._erlen_kaydet_ve_yayinla(
                resolved_pid,
                p,
                "ERLEN_BESIYERI_EKLENDI",
                f"Deney: {deney.get('ad', deney_id)} — Erlen: {guncel['code']} — +{event['delta_add_ml']} mL {event['added_media_name'] or ''}",
            )
            return self._erlen_yanit(guncel, erlenler, extra={"event": event})
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, str, str, str, result=str)
    def erlen_populasyon_kaydet(self, pid: str, deney_id: str, erlen_id: str, payload) -> str:
        """Erlene yeni popülasyon ölçümü ekler veya `record_id` ile mevcut kaydı günceller."""
        from core.erlen_logic import populasyon_ekle_veya_guncelle

        try:
            resolved_pid, p, deney = self._erlen_deney_bul(pid, deney_id)
            veri = self._erlen_payload_coz(payload)
            erlenler, idx = self._erlen_bul_veya_materyalize(p, deney, erlen_id)

            fmt = veri.get("format") or veri.get("fmt") or veri.get("input_format") or "OD600"
            guncel, record = populasyon_ekle_veya_guncelle(
                erlenler[idx],
                record_id=veri.get("record_id") or veri.get("id"),
                fmt=fmt,
                raw_value=veri.get("raw_value", 0.0),
                mantissa=veri.get("mantissa"),
                exponent=veri.get("exponent"),
                elapsed_hours=veri.get("elapsed_hours"),
                note=veri.get("note", ""),
                is_estimated=bool(veri.get("is_estimated", False)),
            )
            erlenler[idx] = guncel
            self._erlen_kaydet_ve_yayinla(
                resolved_pid,
                p,
                "ERLEN_POPULASYON_KAYDEDILDI",
                f"Deney: {deney.get('ad', deney_id)} — Erlen: {guncel['code']} — {record['format']}={record['raw_value']}",
            )
            return self._erlen_yanit(guncel, erlenler, extra={"record": record})
        except Exception as exc:
            return self._json_hata(str(exc))

    @pyqtSlot(str, str, str, str, result=str)
    def erlen_populasyon_sil(self, pid: str, deney_id: str, erlen_id: str, record_id: str) -> str:
        """Erlendeki belirtilen popülasyon ölçüm kaydını siler."""
        from core.erlen_logic import populasyon_sil

        try:
            resolved_pid, p, deney = self._erlen_deney_bul(pid, deney_id)
            erlenler, idx = self._erlen_bul_veya_materyalize(p, deney, erlen_id)

            rid = str(record_id or "").strip()
            guncel, silindi = populasyon_sil(erlenler[idx], rid)
            if not silindi:
                raise ValueError(f"Popülasyon kaydı bulunamadı: {rid}")

            erlenler[idx] = guncel
            self._erlen_kaydet_ve_yayinla(
                resolved_pid,
                p,
                "ERLEN_POPULASYON_SILINDI",
                f"Deney: {deney.get('ad', deney_id)} — Erlen: {guncel['code']} — Kayıt: {rid}",
            )
            return self._erlen_yanit(guncel, erlenler, extra={"deleted_record_id": rid})
        except Exception as exc:
            return self._json_hata(str(exc))

    def _normalize_assigned_to(self, liste):
        return _normalize_assigned_to(liste, _kendi_adim(self.main_window))

    @pyqtSlot(str)
    def save_yapilacak_html(self, data_json):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        import json, uuid
        try:
            data = json.loads(data_json)
            todo_list = p.get("todo_list", [])
            kendi_adim = aktif_kullanici_adi(self.main_window)
            
            if not data.get("id"):
                data["id"] = str(uuid.uuid4())[:12]
                data["completed"] = False
                data["completed_by"] = ""
                data["notified"] = []
                data["desc"] = data.get("desc", "")
                data["reminders"] = data.get("reminders", [])
                data["assigned_to"] = self._normalize_assigned_to(data.get("assigned_to"))
                # gorev bazli merge icin guncelleme damgasi (Ana Boşluk #3)
                data["updated_at"] = time.time()
                # Planlayıcı alanları: beyaz liste + varsayılanlar (eski istemci
                # bu alanları hiç göndermez → yine de tutarlı kayıt doğar)
                _todo_planner_alanlarini_birlestir(data, data)
                if not data.get("task_status"):
                    data["task_status"] = "DONE" if data.get("completed") else "PLANNED"
                if not data.get("created_by"):
                    data["created_by"] = kendi_adim
                if not data.get("plan_date") and data.get("due_date"):
                    data["plan_date"] = str(data["due_date"])[:10]
                todo_list.append(data)
                if data.get("experiment_id"):
                    deney = deney_bul(p, data.get("experiment_id"))
                    deney_ad = f" — Deney: {deney.get('ad', '')}" if deney else ""
                else:
                    deney_ad = ""
                self.main_window.audit_log_ekle(
                    pid, f"Görev eklendi (web): '{data.get('task', '')}'{deney_ad}",
                    action="GOREV_EKLENDI", target=str(data.get("task", "")),
                )
            else:
                for i, t in enumerate(todo_list):
                    if t.get("id") == data.get("id"):
                        # Only update editable fields
                        t["task"] = data.get("task", t.get("task"))
                        t["desc"] = data.get("desc", t.get("desc", ""))
                        t["due_date"] = data.get("due_date", t.get("due_date"))
                        t["assigned_to"] = self._normalize_assigned_to(
                            data.get("assigned_to", t.get("assigned_to"))
                        )
                        t["reminders"] = data.get("reminders", t.get("reminders", []))
                        # Reset notified states since it's edited
                        t["notified"] = []
                        # Planlayıcı alanları: yalnız istemciden GELDİYSE yazılır
                        # (eski istemci alanları hiç göndermez → mevcut değerler korunur)
                        self._todo_planner_gecis_audit(t, data)
                        _todo_planner_alanlarini_birlestir(data, t)
                        t["updated_at"] = time.time()
                        todo_list[i] = t
                        break
            
            p["todo_list"] = todo_list
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
        except Exception as e:
            if hasattr(self.main_window, "log_ekle"):
                self.main_window.log_ekle(f"[Yapılacak] Kaydetme hatası: {e}")
            print("Yapılacak HTML kaydetme hatası:", e)

    def _todo_planner_gecis_audit(self, kayitli, istek):
        """Görev üzerindeki planlayıcı alan farklarını `GOREV_*` audit'e yazar.

        Web istemcisi (ui/js/yapilacaklar.js) durum/erteleme akışını client-side
        uygulayıp tam kaydı `save_yapilacak_html` ile geri yazar; sunucu yalnızca
        farkı kaydeder (çift audit'i önler, denetim izini korur).
        """
        if not isinstance(kayitli, dict) or not isinstance(istek, dict):
            return
        pid = self.main_window._active_pid
        task = str(istek.get("task") or kayitli.get("task") or "")
        eski_durum = str(kayitli.get("task_status") or "")
        yeni_durum = str(istek.get("task_status") or eski_durum or "")
        if not yeni_durum:
            yeni_durum = "DONE" if istek.get("completed") else "PLANNED"
        if yeni_durum != eski_durum:
            etiket = gorev_durum_etiketi({"task_status": yeni_durum,
                                          "completed": bool(istek.get("completed"))})
            self.main_window.audit_log_ekle(
                pid, f"Görev durumu değişti (web): '{task}' → {etiket} ({yeni_durum})",
                action="GOREV_DURUM_DEGISTI", target=task,
            )
        eski_iptal = str(kayitli.get("cancelled_by") or "")
        yeni_iptal = str(istek.get("cancelled_by") or eski_iptal or "")
        if yeni_iptal and yeni_iptal != eski_iptal:
            self.main_window.audit_log_ekle(
                pid, f"Görev iptal edildi (web): '{task}' — {yeni_iptal}",
                action="GOREV_IPTAL_EDILDI", target=task,
            )
        eski_st = str((kayitli.get("postpone_request") or {}).get("status") or "")
        yeni_st = str((istek.get("postpone_request") or {}).get("status") or "")
        if yeni_st and yeni_st != eski_st:
            aksiyon = {"PENDING": "GOREV_ERTELENDI",
                       "APPROVED": "GOREV_ERTELEME_ONAYLANDI",
                       "REJECTED": "GOREV_ERTELEME_REDDDEDILDI"}.get(yeni_st, "GÜNCELLEME")
            self.main_window.audit_log_ekle(
                pid, f"Erteleme talebi durumu (web): '{task}' → {yeni_st}",
                action=aksiyon, target=task,
            )

    @pyqtSlot(str)
    def delete_yapilacak_html(self, task_id):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        from PyQt5.QtWidgets import QMessageBox
        if ModernMessageBox.question(self.main_window, "Sil", "Bu görev silinsin mi?", QMessageBox.Yes|QMessageBox.No) == QMessageBox.Yes:
            # Silme tombstone'u: baska makinenin listesinde gorev geri gelmesin
            if task_id:
                dl = p.setdefault("deleted_todo_ids", [])
                if task_id not in dl:
                    dl.append(task_id)
            p["todo_list"] = [t for t in p.get("todo_list", []) if t.get("id") != task_id]
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)

    @pyqtSlot(str, str)
    def toggle_yapilacak_confirmed(self, task_id, kim):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        todo_list = p.get("todo_list", [])
        for i, t in enumerate(todo_list):
            if t.get("id") == task_id:
                if t.get("completed"):
                    t["completed"] = False
                    t["completed_by"] = ""
                    t["task_status"] = "PLANNED"
                else:
                    t["completed"] = True
                    tamamlayan = ", ".join(self._normalize_assigned_to([kim]))
                    t["completed_by"] = tamamlayan
                    t["task_status"] = "DONE"
                    self.main_window.audit_logger.log_action("GOREV_TAMAMLANDI", tamamlayan, f"Görev: {t.get('task')}")
                # planner_logic ile aynı alan yazımı: bekleyen erteleme talebi
                # zaten sonuçlandırılmış sayılır (tamamlama/geri alma onu kapatır)
                t["cancelled_by"] = None
                t["postpone_request"] = None
                t["updated_at"] = time.time()  # gorev bazli merge damgasi
                break
                
        p["todo_list"] = todo_list
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)

    @pyqtSlot(bool, str, str, str, str, str)
    def complete_onboarding(self, enc_enabled, master_pwd, title, name, orcid, inst):
        import hashlib
        self.main_window.ayarlar["onboarding_done"] = True
        self.main_window.ayarlar["encryption_enabled"] = enc_enabled
        self.main_window.ayarlar["master_password_hash"] = hashlib.sha256(master_pwd.encode('utf-8')).hexdigest()
        self.main_window.ayarlar["user_title"] = title
        self.main_window.ayarlar["user_name"] = name
        self.main_window.ayarlar["user_orcid"] = orcid
        self.main_window.ayarlar["user_institute"] = inst
        
        ayarlari_kaydet(self.main_window.ayarlar)
        self.main_window.log_ekle("LabMate kurulum sihirbazı tamamlandı.")
        self._send_dashboard_data(self.main_window._active_pid)

    @pyqtSlot(str)
    def create_project_html(self, name):
        import uuid, datetime
        ad = _sanitize_name(name)
        if not ad: return
        pid = str(uuid.uuid4())[:12]
        uyeler = []
        uyeyi_ekle(uyeler, ad=self.main_window.get_user_name_plain(), unvan=self.main_window.ayarlar.get("user_title", ""), email=None, rol="owner")
        p = {"id": pid, "ad": ad, "arastirmacilar": self.main_window.get_user_display_name(), "baslangic": str(datetime.date.today()),
             "lab_defteri": [], "prosedur_listesi": [], "dosyalar": [], "todo_list": [], "drive_id": "",
             "uyeler": uyeler}
        self.main_window.projeler[pid] = p
        proje_yerel_kaydet(p)
        self.main_window._refresh_cards()
        self.main_window._proje_sec(pid)
        self.main_window.log_ekle(f"Yeni proje oluşturuldu: {ad}")
        self._send_dashboard_data(pid)

        if self.main_window.ayarlar.get("drive_api_aktif") and getattr(self.main_window, "drive", None) and getattr(self.main_window.drive, "service", None):
            import threading
            def _bg_upload_new_project():
                try:
                    self.main_window._sync_project_files_and_json(p)
                except Exception as e:
                    self.main_window.log_ekle(f"Drive yeni proje yukleme hatasi: {e}")
                # LabMate_Mine.json dizinine ekle (e-posta → proje ilişkisi):
                # aynı Google hesabıyla başka bir makinede giriş yapılınca
                # projeler bu dosyadan çekilir. sync sonrası write, böylece
                # drive_id dolu olarak dizine girer.
                try:
                    from core.drive import dizin_girdisi_olustur
                    girdi = dizin_girdisi_olustur(p, rol="owner")
                    if girdi:
                        self.main_window.drive.dizin_guncelle(girdi)
                except Exception as e:
                    self.main_window.log_ekle(f"Proje dizini güncelleme hatasi: {e}")
            threading.Thread(target=_bg_upload_new_project, daemon=True).start()

    @pyqtSlot(str)
    def share_project_html(self, email):
        if not getattr(self.main_window, "drive", None) or not getattr(self.main_window.drive, "service", None):
            self.main_window.log_ekle("[HATA] Giriş yapılmadan proje paylaşılamaz.")
            return
        pid = self.main_window._active_pid
        if not pid:
            return
        p = self.main_window.projeler.get(pid)
        if not p:
            return

        email = email.strip()
        if not email:
            return

        self.main_window.log_ekle("Proje ayarlanıyor ve şifreleme hazırlanıyor. Lütfen bekleyin...")

        def worker():
            from PyQt5.QtCore import QMetaObject, Qt, Q_ARG

            def _on_share_complete(ad, f, o):
                self.share_signals.update_requested.emit(p)
                QMetaObject.invokeMethod(
                    self.main_window, "_show_modern_share_code", Qt.QueuedConnection,
                    Q_ARG(str, ad), Q_ARG(str, f), Q_ARG(str, o),
                )

            try:
                with self.main_window.drive._api_lock:
                    success, fid, otp, _code = self._do_share_project(
                        p, email,
                        self.main_window.log_ekle,
                        self.main_window.drive,
                        self.main_window.keyring_mgr,
                        show_code_fn=_on_share_complete,
                    )
            except Exception as e:
                self.main_window.log_ekle(f"Paylaşım kilit hatası: {e}")
                success = False
            if success:
                # Paylaşılan kişiyi araştırmacılar listesine ekle
                arastirmacilar = p.get("arastirmacilar", "")
                email_name = email.split("@")[0].replace(".", " ").replace("_", " ").title()
                uyeler = p.get("uyeler") or string_to_uyeler(arastirmacilar)
                uyeyi_ekle(uyeler, ad=email_name, unvan="", email=email, rol="member")
                p["uyeler"] = uyeler
                if arastirmacilar and email_name not in arastirmacilar:
                    p["arastirmacilar"] = f"{arastirmacilar}, {email_name}"
                elif not arastirmacilar:
                    p["arastirmacilar"] = email_name
                self.share_signals.update_requested.emit(p)
            else:
                self.main_window.log_ekle("Paylaşım yapılamadı!")

        threading.Thread(target=worker, daemon=True).start()

    @pyqtSlot(str, bool)
    def save_security_settings(self, pwd, enc_enabled):
        import hashlib
        if pwd:
            self.main_window.ayarlar["master_password_hash"] = hashlib.sha256(pwd.encode('utf-8')).hexdigest()
        self.main_window.ayarlar["encryption_enabled"] = enc_enabled
        ayarlari_kaydet(self.main_window.ayarlar)
        self.main_window.log_ekle("Güvenlik ayarları güncellendi.")
        self._send_dashboard_data(self.main_window._active_pid)

    @pyqtSlot(str, result=str)
    def gpu_hizlandirma(self, deger):
        try:
            mevcut = self.main_window.ayarlar.get("gpu_hizlandirma", "auto")
            mevcut = mevcut if mevcut in GPU_MODLER else "auto"
            istek = (deger or "").strip().casefold()
            if not istek:
                return mevcut
            hedef = istek if istek in GPU_MODLER else "auto"
            if hedef in ("auto", "acik"):
                for _gpu_dosya in (
                    getattr(_imp, "GPU_MARKER_DOSYA", GPU_MARKER_DOSYA),
                    getattr(_imp, "GPU_FALLBACK_DOSYA", GPU_FALLBACK_DOSYA),
                ):
                    try:
                        os.remove(_gpu_dosya)
                    except OSError:
                        pass
            if hedef == mevcut:
                return mevcut
            self.main_window.ayarlar["gpu_hizlandirma"] = hedef
            ayarlari_kaydet(self.main_window.ayarlar)
            self.main_window.log_ekle("Donanım hızlandırma ayarı güncellendi: " + hedef)
            return hedef
        except Exception as e:
            mesaj = " ".join(str(e).split())[:120] or type(e).__name__
            try:
                self.main_window.log_ekle("Donanım hızlandırma ayarı kaydedilemedi: " + mesaj)
            except Exception:
                pass
            return "HATA: " + mesaj

    @pyqtSlot(str, result=bool)
    def check_master_password(self, pwd):
        import hashlib
        pw_hash = hashlib.sha256(pwd.encode('utf-8')).hexdigest()
        expected = self.main_window.ayarlar.get("master_password_hash")
        return pw_hash == expected

    @pyqtSlot(str, str, str, str)
    def save_table_html(self, filename, headers_json, rows_json, parent_folder_id):
        import uuid, os, json, csv
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        try:
            headers = json.loads(headers_json)
            rows = json.loads(rows_json)
        except Exception as e:
            self.main_window.log_ekle(f"[HATA] Tablo verisi ayrıştırılamadı: {e}")
            return
            
        ad = filename.strip()
        if not ad:
            ad = "Adsız_Tablo"
        if not ad.lower().endswith(".csv"):
            ad += ".csv"
            
        unique_name = f"{uuid.uuid4().hex[:12]}.csv"
        UPLOADS_DIR = os.path.join(BASE_DIR, "uploads")
        os.makedirs(UPLOADS_DIR, exist_ok=True)
        local_copy_path = os.path.join(UPLOADS_DIR, unique_name)
        
        try:
            with open(local_copy_path, "w", newline="", encoding="utf-8") as f:
                writer = csv.writer(f)
                writer.writerow(headers)
                writer.writerows(rows)
        except Exception as e:
            self.main_window.log_ekle(f"[HATA] CSV dosyası oluşturulamadı: {e}")
            return
            
        p.setdefault("dosyalar", []).append(
            {"id": str(uuid.uuid4())[:12], "type": "file",
             "name": ad, "path": local_copy_path, "parent": parent_folder_id,
             "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO"}
        )
        self.main_window._proje_guncelle_sync(p)
        self.main_window.log_ekle(f"Yeni tablo oluşturuldu: {ad}")
        self._send_dashboard_data(pid)

    @pyqtSlot(str, int, str)
    def postpone_yapilacak_html(self, task_id, days, exact_date):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        import datetime
        todo_list = p.get("todo_list", [])
        for t in todo_list:
            if t.get("id") == task_id:
                if exact_date:
                    t["due_date"] = exact_date
                else:
                    current_due = t.get("due_date")
                    if current_due:
                        try:
                            dt = datetime.datetime.strptime(current_due, "%Y-%m-%d %H:%M:%S")
                        except ValueError:
                            try:
                                dt = datetime.datetime.strptime(current_due, "%Y-%m-%d %H:%M")
                            except ValueError:
                                dt = datetime.datetime.now()
                    else:
                        dt = datetime.datetime.now()
                    
                    new_due = dt + datetime.timedelta(days=days)
                    t["due_date"] = new_due.strftime("%Y-%m-%d %H:%M:%S")

                # Haftalık planlayıcı: ertelenen gün plan_date'e de yansır
                # (plan_date öncelikli okunduğu için eski günde görünmez)
                t["plan_date"] = str(t.get("due_date") or "")[:10]
                t["notified"] = []  # Reset notifications
                t["updated_at"] = time.time()  # gorev bazli merge damgasi
                break
                
        p["todo_list"] = todo_list
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)


    @pyqtSlot(str, str, str, str)
    def _sesli_not_ekle_ana_thread(self, pid, tarih, kimler, icerik):
        import uuid, datetime
        p = self.main_window.projeler.get(pid)
        if not p:
            return
        norm_tarih = normalize_lab_tarih(tarih) if (tarih and str(tarih).strip()) else datetime.datetime.now().strftime("%d.%m.%Y %H:%M:%S")
        lab_defteri = p.setdefault("lab_defteri", [])
        lab_defteri.append({
            "id": str(uuid.uuid4()),
            "tarih": norm_tarih,
            "kimler": kimler,
            "icerik": icerik,
        })
        lab_defteri_sirala_ve_duzelt(lab_defteri)
        p["lab_defteri"] = lab_defteri
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)
        sistem_bildirimi("Çeviri Tamamlandı", f"{p.get('ad', '')} — sesli not eklendi.")

    @pyqtSlot(str, str, str)
    def _sesli_mikrofon_sonucu_ana_thread(self, pid, tarih, yazi):
        ok = bool(yazi) and not str(yazi).startswith("[HATA")
        payload = json.dumps(
            {"ok": ok, "pid": pid, "tarih": tarih, "text": yazi},
            ensure_ascii=False,
        )
        self.voice_transcription_ready.emit(payload)

    @pyqtSlot()
    def upload_audio_file_html(self):
        pid = self.main_window._active_pid
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return

        from PyQt5.QtWidgets import QFileDialog
        import threading

        fp, _ = QFileDialog.getOpenFileName(self.main_window, "Harici Ses Dosyası Seç", "", "Ses Dosyaları (*.wav *.mp3 *.m4a)")
        if not fp: return

        prompt = ""
        for pr in p.get("prosedur_listesi", []):
            for m in pr.get("malzemeler", []):
                prompt += f"{m.get('ad', '')} "

        def _process():
            try:
                if not self.main_window.whisper_mgr.yukle():
                    self._sesli_hata_bildir.emit("LabMate", "Whisper modeli yüklenemedi.")
                    return

                yazi = self.main_window.whisper_mgr.transcribe_file(fp, prompt)

                if yazi and not yazi.startswith("[HATA"):
                    self._sesli_not_hazir.emit(pid, "", "Harici Dosya (Whisper)", f"[Sesli Not]: {yazi}")
                else:
                    self._sesli_hata_bildir.emit("Ses Çeviri Hatası", str(yazi or "Ses çevrilemedi."))
            except Exception as e:
                self._sesli_hata_bildir.emit("Ses Çeviri Hatası", str(e))
            finally:
                try: self.main_window.active_bg.remove(threading.current_thread())
                except Exception: pass

        t = threading.Thread(target=_process, daemon=True)
        self.main_window.active_bg.append(t); t.start()
        ModernMessageBox.information(self.main_window, "Bilgi", "Ses dosyası arka planda çevriliyor.\\nBittiğinde bildirim alacaksınız.")

    @pyqtSlot(result=str)
    @pyqtSlot(str, result=str)
    def start_voice_record_html(self, secilen_tarih=""):
        if not _check_pyaudio():
            sistem_bildirimi("LabMate", "PyAudio yüklü değil — sesli kayıt kullanılamaz.")
            return json.dumps({"ok": False, "hata": "PyAudio yüklü değil"}, ensure_ascii=False)

        pid = self.main_window._active_pid
        p = self.main_window.projeler.get(pid) if pid else None
        if not pid or not p:
            return json.dumps({"ok": False, "hata": "Aktif proje seçili değil"}, ensure_ascii=False)

        if getattr(self, 'is_recording', False):
            return json.dumps({"ok": False, "hata": "Kayıt zaten devam ediyor"}, ensure_ascii=False)

        prompt = ""
        for pr in p.get("prosedur_listesi", []):
            for m in pr.get("malzemeler", []):
                prompt += f"{m.get('ad', '')} "

        self.is_recording = True
        self.frames = []

        def _record_loop():
            import os, threading
            path = None
            try:
                with suppress_alsa():
                    with AudioRecorder() as rec:
                        while getattr(self, 'is_recording', False):
                            rec.record_chunk()

                path = rec.save()
                if path:
                    yazi = self.main_window.whisper_mgr.transcribe_file(path, prompt)
                    self._sesli_mikrofon_sonucu.emit(pid, str(secilen_tarih or ""), str(yazi or "[Sessizlik]"))
                else:
                    self._sesli_mikrofon_sonucu.emit(pid, str(secilen_tarih or ""), "[Sessizlik]")
            except Exception as e:
                print(f"[PyAudio HATA] {e}")
                self._sesli_hata_bildir.emit("Ses Kayıt Hatası", str(e))
                self._sesli_mikrofon_sonucu.emit(pid, str(secilen_tarih or ""), f"[HATA: {e}]")
            finally:
                self.is_recording = False
                if path and os.path.exists(path):
                    try: os.remove(path)
                    except Exception: pass
                try: self.main_window.active_bg.remove(threading.current_thread())
                except Exception: pass

        import threading
        t = threading.Thread(target=_record_loop, daemon=True)
        self.main_window.active_bg.append(t)
        t.start()
        return json.dumps({"ok": True}, ensure_ascii=False)

    @pyqtSlot()
    def stop_voice_record_html(self):
        self.is_recording = False
        
    @pyqtSlot(result=str)
    def upload_image_html(self):
        pid = self.main_window._active_pid
        if not pid: return ""
        from PyQt5.QtWidgets import QFileDialog
        import uuid, os, shutil
        fp, _ = QFileDialog.getOpenFileName(
            self.main_window, "Resim Seç", "",
            "Resimler (*.png *.jpg *.jpeg *.gif *.bmp *.webp *.tif *.tiff)")
        if not fp: return ""
        ext = os.path.splitext(fp)[1].lower()
        if ext not in _RESIM_UZANTI_SETI:
            self.main_window.log_ekle(
                f"[Resim] Desteklenmeyen dosya turu reddedildi: {ext or '(uzantisiz)'}"
            )
            return ""
        unique_name = f"{uuid.uuid4().hex[:12]}{ext}"
        os.makedirs(UPLOADS_DIR, exist_ok=True)
        local_copy = os.path.join(UPLOADS_DIR, unique_name)
        with self._resim_yukleme_kilit:
            if local_copy in self._resim_yuklenen:
                self.main_window.log_ekle("[Resim] Yukleme zaten suruyor, ikinci istek atlandi.")
                return ""
            self._resim_yuklenen.add(local_copy)
        try:
            shutil.copy2(fp, local_copy)
        except Exception as e:
            with self._resim_yukleme_kilit:
                self._resim_yuklenen.discard(local_copy)
            self.main_window.log_ekle(f"[Resim] Yerel kopya olusturulamadi: {e}")
            return ""
        p = self.main_window.projeler.get(pid) or {}
        sonuc = {}

        def _yukle():
            try:
                try:
                    sonuc["drive_id"] = self._resim_drive_yukle(local_copy, p)
                except Exception:
                    sonuc["drive_id"] = None
            finally:
                with self._resim_yukleme_kilit:
                    self._resim_yuklenen.discard(local_copy)
                bid = sonuc.get("drive_id")
                if bid:
                    _ld_yol_drive_id_yaz(local_copy, bid)
                    if pid:
                        try:
                            self._resim_yukleme_bitti.emit(pid, local_copy)
                        except RuntimeError:
                            pass

        t = threading.Thread(target=_yukle, daemon=True)
        t.start()
        t.join(_RESIM_YUKLEME_BEKLEME)
        return json.dumps(
            {"path": local_copy, "drive_id": sonuc.get("drive_id"),
             "name": os.path.basename(fp), "ext": ext},
            ensure_ascii=False,
        )

    @pyqtSlot(str, str)
    def _resim_yukleme_uygula(self, pid, yol):
        """Arka plan Drive yuklemesinin sonucunu proje kaydina baglar (ana thread)."""
        try:
            self._resim_yukleme_uygula_ic(pid, yol)
        except Exception as e:
            self.main_window.log_ekle(f"[Resim] Drive baglanti hatasi: {e}")

    def _resim_yukleme_uygula_ic(self, pid, yol):
        drive_id = _ld_yol_drive_id_al(yol)
        if not drive_id or not pid:
            return
        p = self.main_window.projeler.get(pid)
        if not p:
            return
        durum = self._ld_ek_drive_id_yaz(p, yol, drive_id)
        if durum == 1:
            self._resim_bag_deneme.pop(yol, None)
            return
        if durum == 2:
            self._resim_bag_deneme.pop(yol, None)
            self.main_window.log_ekle(
                f"[Resim] Drive baglantisi yazildi: {os.path.basename(yol)}"
            )
            try:
                self.main_window._proje_guncelle_sync(p)
            except Exception as e:
                self.main_window.log_ekle(f"[Resim] Proje guncelleme hatasi: {e}")
            self._send_dashboard_data(pid)
            return
        deneme = self._resim_bag_deneme.get(yol, 0) + 1
        if deneme > _RESIM_BAG_TEKRAR:
            self._resim_bag_deneme.pop(yol, None)
            _ld_yol_drive_id_yaz(yol, drive_id)
            self.main_window.log_ekle(
                f"[Resim] Drive kimligi onbellekte saklandi; not kaydedildiginde "
                f"ek baglanacak: {os.path.basename(yol)}"
            )
            return
        self._resim_bag_deneme[yol] = deneme
        QTimer.singleShot(
            _RESIM_BAG_BEKLEME_MS, lambda: self._resim_yukleme_uygula(pid, yol)
        )

    def _ld_ek_drive_id_yaz(self, p, yol, drive_id):
        """path eslesen ek drive_id'sizse yazar. 2=yazildi, 1=zaten ayni, 0=eslesme yok."""
        eslesti = False
        degisti = False
        ham = str(yol or "")
        hedef = _ld_yol_norm(_ld_file_url_coz(ham)) or ham
        for n in (p.get("lab_defteri") or []):
            if not isinstance(n, dict):
                continue
            for e in (n.get("ekler") or []):
                if not isinstance(e, dict):
                    continue
                ep = e.get("path")
                if not isinstance(ep, str) or not ep:
                    continue
                gercek = ep
                zarf = _ld_zarf_ac(ep)
                if zarf:
                    gercek = str(zarf.get("path") or "")
                gercek = _ld_file_url_coz(gercek)
                if not gercek or _ld_yol_norm(gercek) != hedef:
                    continue
                eslesti = True
                if str(e.get("drive_id") or ""):
                    continue
                e["drive_id"] = str(drive_id)
                degisti = True
        if degisti:
            return 2
        if eslesti:
            return 1
        return 0

    def _ld_drive_kaynagi(self, yol, ad, drive_id):
        """Drive kaynakli resmi uploads onbellegine indirir; dar zaman asimi uygular."""
        hedef = _ld_uploads_hedefi(yol, ad)
        if os.path.isfile(hedef):
            return hedef
        entry = {
            "path": hedef,
            "drive_id": str(drive_id or ""),
            "name": os.path.basename(hedef),
        }
        sonuc = {}

        def _is():
            try:
                sonuc["yol"] = self._ensure_local_file(entry, None)
            except Exception as e:
                sonuc["hata"] = e

        t = threading.Thread(target=_is, daemon=True)
        t.start()
        t.join(_RESIM_INDIRME_ZAMAN_ASIMI)
        if t.is_alive():
            self.main_window.log_ekle("[LD Indir] Drive indirme zaman asimina ugradi.")
            return ""
        if sonuc.get("hata"):
            self.main_window.log_ekle(f"[LD Indir] Drive indirme hatasi: {sonuc['hata']}")
            return ""
        yol2 = sonuc.get("yol")
        return yol2 if yol2 and os.path.isfile(yol2) else ""

    @pyqtSlot(str, str, str, result=str)
    def download_image_html(self, yol, drive_id, ad):
        """Lightbox indirme: kaynagi cozer, hedefi sorar ve dosyayi kaydeder.

        Donus degerleri: "ok" | "iptal" | "HATA: dosya_bulunamadi" |
        "HATA: indirilemedi" (Drive hatasi/zaman asimi dahil) | "HATA: kaydedilemedi"
        """
        from PyQt5.QtWidgets import QFileDialog
        yol = str(yol or "")
        drive_id = str(drive_id or "").strip()
        ad = str(ad or "")
        zarf = _ld_zarf_ac(yol)
        if zarf:
            yol = str(zarf.get("path") or "")
            drive_id = drive_id or str(zarf.get("drive_id") or "")
            ad = ad or str(zarf.get("name") or "")
        yol = _ld_file_url_coz(yol)
        yerel = _ld_yol_izinli(yol) if yol else False
        kaynak = yol if yerel else None
        drive_var = False
        if not kaynak:
            if not drive_id or not _ld_drive_id_kullanilabilir(self.main_window.projeler, drive_id):
                self.main_window.log_ekle("[LD Indir] Indirilecek gecerli kaynak yok.")
                return "HATA: dosya_bulunamadi"
            drive = getattr(self.main_window, "drive", None)
            if not getattr(drive, "service", None):
                self.main_window.log_ekle("[LD Indir] Drive baglantisi yok.")
                return "HATA: dosya_bulunamadi"
            drive_var = True
            onbellek = _ld_uploads_hedefi(yol, ad)
            if os.path.isfile(onbellek):
                kaynak = onbellek
        uzanti = os.path.splitext(ad)[1].lower()
        if uzanti not in _RESIM_UZANTI_SETI:
            uzanti = os.path.splitext(yol.replace("\\", "/"))[1].lower()
        if uzanti not in _RESIM_UZANTI_SETI:
            uzanti = _RESIM_UZANTILAR[0]
        guvenli_ad = _sanitize_name(ad or os.path.basename(yol.replace("\\", "/")) or "resim")
        if not os.path.splitext(guvenli_ad)[1]:
            guvenli_ad += uzanti
        hedef, _ = QFileDialog.getSaveFileName(
            self.main_window, "Resmi Kaydet", guvenli_ad, f"Resimler (*{uzanti})"
        )
        if not hedef:
            return "iptal"
        if not kaynak and drive_var:
            kaynak = self._ld_drive_kaynagi(yol, ad, drive_id)
            if not kaynak:
                ModernMessageBox.critical(
                    self.main_window, "Hata",
                    "Resim diskte yok ve Drive'dan da indirilemedi!"
                )
                return "HATA: indirilemedi"
        try:
            shutil.copy2(kaynak, hedef)
        except Exception as e:
            self.main_window.log_ekle(f"[LD Indir] Resim kaydedilemedi: {e}")
            ModernMessageBox.critical(self.main_window, "Hata", f"Resim kaydedilemedi:\n{e}")
            return "HATA: kaydedilemedi"
        self.main_window.log_ekle(f"[LD Indir] Resim kaydedildi: {os.path.basename(hedef)}")
        ModernMessageBox.information(
            self.main_window, "Başarılı", f"Resim başarıyla kaydedildi:\n{hedef}"
        )
        return "ok"

    def _resim_drive_yukle(self, local_copy, p):
        """Drive aktifse resmi proje hedef klasorune yukler; hata/aktif degilse None."""
        drive = getattr(self.main_window, "drive", None)
        if not drive or not getattr(drive, "service", None):
            return None
        try:
            fid = p.get("shared_drive_folder_id") or getattr(drive, "folder_id", None)
            if not fid:
                self.main_window.log_ekle("[Resim] Drive hedef klasoru yok, yukleme atlandi.")
                return None
            did = drive.upload_data_file(local_copy, fid)
            if not did:
                self.main_window.log_ekle(f"[Resim] Drive yukleme basarisiz: {os.path.basename(local_copy)}")
                return None
            self.main_window.log_ekle(f"[Resim] Drive'a yuklendi: {os.path.basename(local_copy)}")
            return str(did)
        except Exception as e:
            self.main_window.log_ekle(f"[Resim] Drive yukleme hatasi: {e}")
            return None

    def _ld_kapsamli_proje(self, pid):
        """pid icin kullanıcının erisebildigi proje kaydini dondurur; yoksa None.

        Kapsam: pid hem ``projeler`` kaydinda hem (kume biliniyorsa) kullanıcının
        proje kumesinde olmalidir; boylece baskasina ait pid'e erisim mumkun degildir.
        """
        pid = str(pid or "")
        if not pid:
            return None
        p = self.main_window.projeler.get(pid)
        if not isinstance(p, dict):
            return None
        try:
            kume = {str(x) for x in self._kullanici_proje_kumeleri()}
        except Exception:
            kume = set()
        if kume and pid not in kume:
            return None
        return p

    @pyqtSlot(str, result=str)
    def ld_drive_resim_liste_html(self, pid):
        """Drive'daki proje klasöründeki resim dosyalarını listeler (Adım B1).

        Hedef klasör ``shared_drive_folder_id`` (yoksa ``drive.folder_id``).
        Yalnizca resimler doner (``_RESIM_UZANTI_SETI`` / ``image/*`` mime).

        Dönüş: ``{"ok": True, "dosyalar": [{id, name, mimeType, size,
        modifiedTime}]}`` ya da ``{"ok": False, "hata": "<mesaj>"}``.
        """
        pid = str(pid or "")
        if not pid:
            return json.dumps({"ok": False, "hata": "aktif proje yok"}, ensure_ascii=False)
        p = self._ld_kapsamli_proje(pid)
        if p is None:
            return json.dumps({"ok": False, "hata": "proje bulunamadı"}, ensure_ascii=False)
        drive = getattr(self.main_window, "drive", None)
        if not getattr(drive, "service", None):
            self.main_window.log_ekle("[LD Drive] Drive baglantisi yok, listeleme atlandi.")
            return json.dumps({"ok": False, "hata": "drive bağlantısı yok"}, ensure_ascii=False)
        fid = p.get("shared_drive_folder_id") or getattr(drive, "folder_id", None)
        if not fid:
            self.main_window.log_ekle("[LD Drive] Proje klasoru yok, listeleme atlandi.")
            return json.dumps({"ok": False, "hata": "klasör bulunamadı"}, ensure_ascii=False)
        dosyalar = drive.list_folder_files(fid)
        if dosyalar is None:
            self.main_window.log_ekle("[LD Drive] Klasor listeleme basarisiz.")
            return json.dumps({"ok": False, "hata": "listeleme başarısız"}, ensure_ascii=False)
        resimler = [
            {
                "id": str(d.get("id")),
                "name": str(d.get("name") or ""),
                "mimeType": str(d.get("mimeType") or ""),
                "size": d.get("size"),
                "modifiedTime": d.get("modifiedTime"),
            }
            for d in dosyalar if _resim_dosyasi_mi(d)
        ]
        self.main_window.log_ekle(f"[LD Drive] {len(resimler)} resim listelendi.")
        return json.dumps({"ok": True, "dosyalar": resimler}, ensure_ascii=False)

    @pyqtSlot(str, str, result=str)
    def ld_drive_resim_indir_html(self, pid, drive_id):
        """Drive'dan seçilen resmi uploads onbellegine indirir (Adım B1).

        Donus zarfi ``upload_image_html`` ile aynidir ({path, drive_id, name,
        ext}) — boylece mevcut ekleme akisina baglanabilir. Kapsam allowlist:
        yalnizca pid'in proje klasorunde olan (``parents`` kontrolu) resimler
        indirilir; ``_ld_yol_izinli`` ile hedef path dogrulanir ve yol->drive_id
        onbellegine yazilan kimlik sonraki ek kaydina baglanir.
        """
        pid = str(pid or "")
        if not pid:
            return json.dumps({"ok": False, "hata": "aktif proje yok"}, ensure_ascii=False)
        p = self._ld_kapsamli_proje(pid)
        if p is None:
            return json.dumps({"ok": False, "hata": "proje bulunamadı"}, ensure_ascii=False)
        drive_id = str(drive_id or "").strip()
        if not drive_id:
            return json.dumps({"ok": False, "hata": "gecersiz istek"}, ensure_ascii=False)
        drive = getattr(self.main_window, "drive", None)
        if not getattr(drive, "service", None):
            self.main_window.log_ekle("[LD Drive] Drive baglantisi yok, indirme atlandi.")
            return json.dumps({"ok": False, "hata": "drive bağlantısı yok"}, ensure_ascii=False)
        fid = p.get("shared_drive_folder_id") or getattr(drive, "folder_id", None)
        if not fid:
            self.main_window.log_ekle("[LD Drive] Proje klasoru yok, indirme atlandi.")
            return json.dumps({"ok": False, "hata": "klasör bulunamadı"}, ensure_ascii=False)
        # Kapsam allowlist: dosya bu projenin Drive klasöründe mi?
        meta = drive.get_file_metadata(
            drive_id, fields="id, name, mimeType, size, parents"
        )
        if not isinstance(meta, dict) or not meta.get("id"):
            self.main_window.log_ekle(f"[LD Drive] Dosya bulunamadi: {drive_id}")
            return json.dumps({"ok": False, "hata": "dosya bulunamadı"}, ensure_ascii=False)
        parents = {str(x) for x in (meta.get("parents") or [])}
        if str(fid) not in parents:
            self.main_window.log_ekle(
                f"[LD Drive] Proje klasoru disi dosya reddedildi: "
                f"{meta.get('name') or drive_id}"
            )
            return json.dumps({"ok": False, "hata": "dosya bulunamadı"}, ensure_ascii=False)
        if not _resim_dosyasi_mi(meta):
            self.main_window.log_ekle(
                f"[LD Drive] Desteklenmeyen dosya turu reddedildi: "
                f"{meta.get('name') or drive_id}"
            )
            return json.dumps(
                {"ok": False, "hata": "desteklenmeyen dosya türü"}, ensure_ascii=False
            )
        ad = str(meta.get("name") or "")
        # Onbellek: ayni adla uploads'ta kullanilabilir dosya varsa indirmeden kullan
        from core.drive import local_cache_target
        hedef = local_cache_target("", ad, UPLOADS_DIR)
        if not (os.path.isfile(hedef) and _ld_yol_izinli(hedef)):
            yol = self._ld_drive_kaynagi("", ad, drive_id)
            if not yol:
                self.main_window.log_ekle(f"[LD Drive] Indirilemedi: {ad or drive_id}")
                return json.dumps({"ok": False, "hata": "indirilemedi"}, ensure_ascii=False)
            hedef = yol
        # Path allowlist son kontrol
        if not _ld_yol_izinli(hedef):
            self.main_window.log_ekle(f"[LD Drive] Izin verilmeyen hedef reddedildi: {ad}")
            return json.dumps({"ok": False, "hata": "indirilemedi"}, ensure_ascii=False)
        ext = os.path.splitext(hedef)[1].lower()
        if ext not in _RESIM_UZANTI_SETI:
            ext = _RESIM_UZANTILAR[0]
        # yol->drive_id onbelgi: ek kaydinda drive_id bu yolla baglanir
        _ld_yol_drive_id_yaz(hedef, drive_id)
        self.main_window.log_ekle(
            f"[LD Drive] Drive'dan indirildi: {os.path.basename(hedef)}"
        )
        return json.dumps(
            {"ok": True, "path": hedef, "drive_id": drive_id,
             "name": ad or os.path.basename(hedef), "ext": ext},
            ensure_ascii=False,
        )

    @pyqtSlot(str, str, result=str)
    def ld_resim_url(self, path, drive_id):
        """Resim URL'ini döner — UI thread'de AĞ/DİSK BEKLEMEZ (P0-1).

        Eski davranış: yerel kopya yoksa ``_ensure_local_file`` →
        ``download_file_head`` (kilitli, timeoutsuz, 100 MB'a kadar) slotun
        İÇİNDE koşuyordu → UI thread süresiz donabiliyordu.

        Yeni davranış:
          * yerel dosya / uploads önbelleği varsa → anında ``file://`` döner;
          * yoksa arka plan indirmesi tetiklenir ve **hemen** geçici
            placeholder (boş string) döner; JS boş sonucu cache'lemez,
            bir sonraki çağrıda dosya hazırdır;
          * indirme bitince ``_ld_resim_hazir`` sinyali UI thread'ine kuyruklanır
            ve JS'teki görsel (lightbox) tazelenir.
        """
        from PyQt5.QtCore import QUrl
        yol = path or ""
        zarf = _ld_zarf_ac(yol)
        if zarf:
            yol = str(zarf.get("path") or "")
            drive_id = drive_id or str(zarf.get("drive_id") or "")
        yol = _ld_file_url_coz(yol)
        drive_id = str(drive_id or "").strip()
        ad = os.path.basename(str(yol).replace("\\", "/")) if yol else ""
        yerel = _ld_yol_izinli(yol) if yol else False
        if yol and not yerel:
            self.main_window.log_ekle(f"[LD Resim] Izin verilmeyen yol reddedildi: {ad}")
        if yerel:
            local = yol
        else:
            if drive_id and not _ld_drive_id_kullanilabilir(self.main_window.projeler, drive_id):
                self.main_window.log_ekle(f"[LD Resim] Bilinmeyen drive kimligi reddedildi: {drive_id}")
                return ""
            if not drive_id:
                local = None     # indirilecek kimlik yok → "yerel yok" dalı
            elif not getattr(getattr(self.main_window, "drive", None), "service", None):
                local = None     # Drive yok → "yerel yok" dalı (log korunur)
            else:
                # Önbellek kontrolü ucuz ve senkrondur; indirme ise ağır iştir.
                from core.drive import local_cache_target
                hedef = local_cache_target("", ad, UPLOADS_DIR)
                if os.path.isfile(hedef):
                    local = hedef
                else:
                    self._ld_resim_arka_plan_indir(yol, drive_id, ad)
                    return ""
        if not local or not os.path.isfile(local):
            if drive_id:
                self.main_window.log_ekle(f"[LD Resim] Dosya yerelde yok, Drive'dan da alinamadi: {drive_id}")
            return ""
        try:
            return QUrl.fromLocalFile(local).toString(QUrl.FullyEncoded)
        except Exception as e:
            self.main_window.log_ekle(f"[LD Resim] URL olusturma hatasi: {e}")
            return ""

    def _ld_resim_arka_plan_indir(self, yol, drive_id, ad):
        """Drive'dan yerel kopyayı ARKA PLAN thread'inde indirir (P0-1).

        Aynı ``drive_id`` için zaten süren bir indirme varsa ikinci tetik
        atlanır. Thread, ``_ld_indirme_isleri`` içinde tutulur ki testler ve
        kapanış işi bekleyebilsin.
        """
        if not drive_id:
            return
        import threading as _t
        with self._ld_indirme_kilit:
            if drive_id in self._ld_indirme_devam:
                return
            self._ld_indirme_devam.add(drive_id)
            is_ = _t.Thread(
                target=self._ld_resim_indir_gorev, args=(yol, drive_id, ad),
                daemon=True,
            )
            self._ld_indirme_isleri.add(is_)
            is_.start()   # kilit içinde başlat: bekleme listesindeki thread
                          # asla "başlamamış" durumda join edilmez

    def _ld_resim_indir_gorev(self, yol, drive_id, ad):
        """Arka plan indirme gövdesi (worker thread)."""
        local = None
        try:
            entry = {"path": "", "drive_id": drive_id, "name": ad}
            local = self._ensure_local_file(entry)
        except Exception as e:
            self.main_window.log_ekle(f"[LD Resim] Arka plan indirme hatasi: {e}")
        finally:
            with self._ld_indirme_kilit:
                self._ld_indirme_devam.discard(drive_id)
                self._ld_indirme_isleri.discard(threading.current_thread())
            if local and os.path.isfile(local):
                try:
                    self._ld_resim_hazir.emit(local)
                except RuntimeError:
                    pass  # WebBackend yok edilmiş

    def _ld_resim_hazir_uygula(self, yol):
        """İndirme bitti — UI thread'de JS'teki görseli tazeler (P0-1).

        ``_ld_resim_hazir`` sinyali worker'dan emit edilir; Qt otomatik
        kuyrukladığı için bu slot her zaman ana thread'de koşar ve
        ``runJavaScript`` güvenlidir.
        """
        try:
            self.main_window.log_ekle(
                f"[LD Resim] Drive indirmesi tamamlandi, goruntu yenileniyor: "
                f"{os.path.basename(str(yol or ''))}"
            )
        except Exception:
            pass
        try:
            web_view = getattr(self.main_window, "web_view", None)
            if web_view is None:
                return
            web_view.page().runJavaScript(_LD_RESIM_TAZELE_JS)
        except Exception as e:
            self.main_window.log_ekle(f"[LD Resim] JS yenileme hatasi: {e}")

    def _ld_resim_indirmeleri_bekle(self, timeout=30):
        """Devam eden arka plan resim indirmelerini bekler (test/kapanış).

        Returns:
            bool — hepsi bittiyse ``True``, süre dolduysa ``False``.
        """
        import time
        bitis = time.monotonic() + max(0.0, float(timeout))
        while True:
            with self._ld_indirme_kilit:
                isler = [t for t in self._ld_indirme_isleri if t.is_alive()]
            if not isler:
                return True
            if time.monotonic() >= bitis:
                return False
            for t in isler:
                try:
                    t.join(timeout=0.05)
                except RuntimeError:
                    pass
            time.sleep(0.01)

    @pyqtSlot(str, bool)
    def alert_response(self, alert_id, response):
        if alert_id in PENDING_ALERTS:
            PENDING_ALERTS[alert_id]["response"] = response
            PENDING_ALERTS[alert_id]["accepted"] = True
            PENDING_ALERTS[alert_id]["loop"].quit()

    @pyqtSlot(str, bool, str)
    def input_response(self, alert_id, accepted, value):
        if alert_id in PENDING_ALERTS:
            PENDING_ALERTS[alert_id]["response"] = value
            PENDING_ALERTS[alert_id]["accepted"] = accepted
            PENDING_ALERTS[alert_id]["loop"].quit()

    @pyqtSlot(str)
    def get_file_revisions_html(self, file_id):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        file_node = next((f for f in p.get("dosyalar", []) if f.get("id") == file_id), None)
        if not file_node: return
        
        revisions = []
        
        # 1. Local Revisions
        import glob
        local_dir = os.path.join(PROJECTS_DIR, pid, "versions")
        if os.path.exists(local_dir):
            pattern = os.path.join(local_dir, f"{file_id}_v*.bin")
            for path in glob.glob(pattern):
                try:
                    basename = os.path.basename(path)
                    v_part = basename.split("_v")[-1].replace(".bin", "")
                    ver_num = int(v_part)
                    mtime_epoch = os.path.getmtime(path)
                    import datetime
                    mtime_str = datetime.datetime.fromtimestamp(mtime_epoch).strftime("%d.%m.%Y %H:%M:%S")
                    revisions.append({
                        "id": f"local_{ver_num}",
                        "user": self.main_window.ayarlar.get("user_name", "Araştırmacı"),
                        "modifiedTime": mtime_str,
                        "description": f"Yerel Revizyon v{ver_num}",
                        "is_local": True
                    })
                except Exception:
                    pass
                    
        # 2. Cloud Revisions
        if self.main_window.drive and self.main_window.drive.service:
            drive_id = file_node.get("drive_id")
            if drive_id:
                def cloud_fetcher():
                    try:
                        req = self.main_window.drive.service.revisions().list(fileId=drive_id, fields="revisions(id, modifiedTime, lastModifyingUser)")
                        with self.main_window.drive._api_lock:
                            results = self.main_window.drive._execute_with_timeout(req, timeout_seconds=30)
                        if results is None:
                            results = {"revisions": []}
                        cloud_revs = results.get("revisions", [])
                        import dateutil.parser
                        for cr in cloud_revs:
                            rid = cr.get("id")
                            user = cr.get("lastModifyingUser", {}).get("displayName", "Bulut Kullanıcısı")
                            t_str = cr.get("modifiedTime")
                            try:
                                dt = dateutil.parser.isoparse(t_str)
                                modified_str = dt.strftime("%d.%m.%Y %H:%M:%S")
                            except Exception:
                                modified_str = t_str
                                
                            revisions.append({
                                "id": rid,
                                "user": user,
                                "modifiedTime": modified_str,
                                "description": f"Bulut Revizyon {rid}",
                                "is_local": False
                            })
                        
                        revisions.sort(key=lambda x: x["modifiedTime"], reverse=True)
                        import json
                        revs_json = json.dumps(revisions)
                        if hasattr(self.main_window, 'web_view'):
                            QTimer.singleShot(0, lambda j=revs_json: self.main_window.web_view.page().runJavaScript(f"updateHistoryRevisions({j});"))
                    except Exception as e:
                        print(f"Error fetching cloud revisions: {e}")
                        revisions.sort(key=lambda x: x["modifiedTime"], reverse=True)
                        import json
                        revs_json = json.dumps(revisions)
                        if hasattr(self.main_window, 'web_view'):
                            QTimer.singleShot(0, lambda j=revs_json: self.main_window.web_view.page().runJavaScript(f"updateHistoryRevisions({j});"))
                        
                import threading
                threading.Thread(target=cloud_fetcher, daemon=True).start()
                return
                
        revisions.sort(key=lambda x: x["modifiedTime"], reverse=True)
        import json
        revs_json = json.dumps(revisions)
        if hasattr(self.main_window, 'web_view'):
            self.main_window.web_view.page().runJavaScript(f"updateHistoryRevisions({revs_json});")

    @pyqtSlot(str, str, bool)
    def inspect_revision_html(self, file_id, rev_id, is_local):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        file_node = next((f for f in p.get("dosyalar", []) if f.get("id") == file_id), None)
        if not file_node: return
        
        import tempfile, os, subprocess, stat
        ext = os.path.splitext(file_node.get("name", ""))[1]
        tmp = None
        
        if is_local:
            try:
                ver_num = int(rev_id.split("local_")[-1])
                tmp = os.path.join(PROJECTS_DIR, pid, "versions", f"{file_id}_v{ver_num}.bin")
            except Exception:
                pass
        else:
            if self.main_window.drive:
                did = file_node.get("drive_id")
                data = self.main_window.drive.download_revision(did, rev_id)
                if not data: return
                fd, tmp = tempfile.mkstemp(suffix=ext, prefix="rev_incele_")
                with os.fdopen(fd, "wb") as f: f.write(data)
                if IS_WINDOWS:
                    try:
                        import ctypes
                        ctypes.windll.kernel32.SetFileAttributesW(tmp, 0x01)  # FILE_ATTRIBUTE_READONLY
                    except Exception:
                        pass
                else:
                    os.chmod(tmp, stat.S_IREAD)

        if not tmp or not os.path.exists(tmp):
            ModernMessageBox.warning(self.main_window, "Hata", "Sürüm dosyası bulunamadı.")
            return

        try:
            import platform
            system = platform.system()
            if system == "Windows": os.startfile(tmp)
            elif system == "Darwin": subprocess.Popen(["open", tmp])
            else: subprocess.Popen(["xdg-open", tmp])
        except Exception as e:
            ModernMessageBox.warning(self.main_window, "Hata", str(e))

    @pyqtSlot(str, str, bool)
    def diff_revision_html(self, file_id, rev_id, is_local):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        file_node = next((f for f in p.get("dosyalar", []) if f.get("id") == file_id), None)
        if not file_node: return
        
        import tempfile, os, shutil, difflib
        ext = os.path.splitext(file_node.get("name", ""))[1]
        old_path = None
        
        if is_local:
            try:
                ver_num = int(rev_id.split("local_")[-1])
                old_path = os.path.join(PROJECTS_DIR, pid, "versions", f"{file_id}_v{ver_num}.bin")
            except Exception:
                pass
        else:
            if self.main_window.drive:
                did = file_node.get("drive_id")
                data = self.main_window.drive.download_revision(did, rev_id)
                if not data: return
                fd, tmp = tempfile.mkstemp(suffix=ext, prefix="rev_diff_")
                with os.fdopen(fd, "wb") as f: f.write(data)
                old_path = tmp
                
        if not old_path or not os.path.exists(old_path):
            ModernMessageBox.warning(self.main_window, "Hata", "Sürüm dosyası bulunamadı.")
            return
            
        current_path = file_node.get("path")
        if not current_path or not os.path.exists(current_path):
            ModernMessageBox.warning(self.main_window, "Hata", "Güncel yerel dosya bulunamadı.")
            return
            
        _extract_fn = globals().get("_extract_text_for_diff")
        if not _extract_fn:
            old_text = None
            new_text = None
        else:
            old_text = _extract_fn(old_path)
            new_text = _extract_fn(current_path)
        
        if not old_text and not new_text:
            html = "<html><body style='background:#161824;'><h2 style='color:#e2e8f8;'>Seçilen dosya formatı için görsel karşılaştırma yapılamıyor.</h2></body></html>"
        else:
            diff = difflib.HtmlDiff(wrapcolumn=90)
            html = diff.make_file(old_text.splitlines(), new_text.splitlines(), fromdesc="Eski Sürüm", todesc="Güncel Sürüm", context=True)
            dark_style = "<style>body{background-color:#161824;color:#e2e8f8;font-family:monospace;} table.diff{border-collapse:collapse;width:100%;border:1px solid #3a3f55;} table.diff th{background-color:#1e2130;border:1px solid #3a3f55;} table.diff td{padding:4px;border:1px solid #3a3f55;} .diff_add{background-color:#0b3d2b;color:#4fdbc8;} .diff_chg{background-color:#3b3012;color:#f5b041;} .diff_sub{background-color:#4a1c1e;color:#f26d78;} .diff_next{display:none;}</style>"
            html = html.replace("<head>", "<head>" + dark_style)
            
        if not is_local and old_path and os.path.exists(old_path):
            try: os.remove(old_path)
            except Exception: pass
            
        import json
        js = f"window.showVisualDiff({json.dumps(html)});"
        if hasattr(self.main_window, 'web_view'):
            self.main_window.web_view.page().runJavaScript(js)

    @pyqtSlot(str, str, bool)
    def restore_revision_html(self, file_id, rev_id, is_local):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        file_node = next((f for f in p.get("dosyalar", []) if f.get("id") == file_id), None)
        if not file_node: return
        
        import tempfile, os, shutil
        yol = file_node.get("path")
        
        if is_local:
            try:
                ver_num = int(rev_id.split("local_")[-1])
                src = os.path.join(PROJECTS_DIR, pid, "versions", f"{file_id}_v{ver_num}.bin")
                if not src or not os.path.exists(src): return
                if yol and os.path.exists(yol):
                    shutil.copy2(src, yol)
                ModernMessageBox.information(self.main_window, "Başarılı", "Yerel sürüm başarıyla geri yüklendi.")
            except Exception as e:
                ModernMessageBox.warning(self.main_window, "Hata", f"Geri yükleme hatası: {e}")
        else:
            if self.main_window.drive:
                did = file_node.get("drive_id")
                data = self.main_window.drive.download_revision(did, rev_id)
                if not data: return
                fd, tmp = tempfile.mkstemp()
                with os.fdopen(fd, "wb") as f: f.write(data)
                
                if self.main_window.drive.update_file_head(did, tmp):
                    ModernMessageBox.information(self.main_window, "Başarılı", "Bulut sürümü başarıyla geri yüklendi.")
                    if yol and os.path.exists(yol):
                        shutil.copy2(tmp, yol)
                os.remove(tmp)
                
        self.get_file_revisions_html(file_id)

    @pyqtSlot(str, str, bool)
    def download_revision_html(self, file_id, rev_id, is_local):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        file_node = next((f for f in p.get("dosyalar", []) if f.get("id") == file_id), None)
        if not file_node: return
        
        import tempfile, os, shutil
        from PyQt5.QtWidgets import QFileDialog
        
        ext = os.path.splitext(file_node.get("name", ""))[1]
        save_path, _ = QFileDialog.getSaveFileName(self.main_window, "Sürümü Farklı Kaydet", file_node.get("name", "sürüm"), f"Files (*{ext})")
        if not save_path: return
        
        if is_local:
            try:
                ver_num = int(rev_id.split("local_")[-1])
                src = os.path.join(PROJECTS_DIR, pid, "versions", f"{file_id}_v{ver_num}.bin")
                if src and os.path.exists(src):
                    shutil.copy2(src, save_path)
                    ModernMessageBox.information(self.main_window, "Başarılı", "Sürüm başarıyla indirildi.")
            except Exception as e:
                ModernMessageBox.warning(self.main_window, "Hata", str(e))
        else:
            if self.main_window.drive:
                did = file_node.get("drive_id")
                data = self.main_window.drive.download_revision(did, rev_id)
                if not data: return
                with open(save_path, "wb") as f:
                    f.write(data)
                ModernMessageBox.information(self.main_window, "Başarılı", "Sürüm başarıyla indirildi.")

    @pyqtSlot(str, str, str)
    def add_revision_note_html(self, file_id, rev_id, note):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        file_node = next((f for f in p.get("dosyalar", []) if f.get("id") == file_id), None)
        if not file_node: return
        
        did = file_node.get("drive_id")
        if did and self.main_window.drive:
            if self.main_window.drive.update_revision_description(did, rev_id, note):
                self.get_file_revisions_html(file_id)

    @pyqtSlot(str, str)
    def rename_file_html(self, file_id, new_name):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        if new_name.strip():
            eski_ad = entry["name"]
            entry["name"] = _sanitize_name(new_name.strip())
            username = self.main_window.get_user_display_name().split(",")[0].strip()
            entry.setdefault("metadata", {})["last_modified_by"] = username
            self.main_window.audit_log_ekle(pid, f"'{eski_ad}' ismi '{entry['name']}' olarak değiştirildi.", action="DOSYA_YENIDEN_ADLANDIRMA", target=entry['name'])
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)

    @pyqtSlot(str)
    def delete_file_html(self, file_id):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        def _collect(fid):
            ids = {fid}
            for d in p.get("dosyalar", []):
                if d.get("parent") == fid: ids |= _collect(d["id"])
            return ids
            
        dosyalar = p.get("dosyalar", [])
        to_delete_ids = _collect(file_id)
        deleted_entries = [d for d in dosyalar if d.get("id") in to_delete_ids]
        remaining_entries = [d for d in dosyalar if d.get("id") not in to_delete_ids]

        # 1. Tombstone kaydı (Drive sync birleştirmesinde silinen dosyaların geri gelmesini önler)
        tombstones = p.setdefault("deleted_file_ids", [])
        existing_tombstones = {str(x) for x in tombstones if x not in (None, "")}
        drive_ids_to_delete = []
        for d in deleted_entries:
            for key in (d.get("id"), d.get("drive_id")):
                if key not in (None, ""):
                    s_key = str(key)
                    if s_key not in existing_tombstones:
                        tombstones.append(s_key)
                        existing_tombstones.add(s_key)
            if d.get("type") == "file" and d.get("drive_id"):
                drive_ids_to_delete.append(str(d["drive_id"]))

        # 2. Yerel dosya temizliği (yalnızca uploads/ altındaki ve başka girdide kullanılmayan dosyalar)
        uploads_dir = os.path.abspath(os.path.join(BASE_DIR, "uploads"))
        remaining_paths = set()
        for d in remaining_entries:
            rp = d.get("path")
            if rp:
                try:
                    remaining_paths.add(os.path.abspath(rp))
                except Exception:
                    pass
        for d in deleted_entries:
            if d.get("type") == "file" and d.get("path"):
                try:
                    abs_path = os.path.abspath(d["path"])
                    if (
                        abs_path.startswith(uploads_dir + os.sep)
                        and abs_path not in remaining_paths
                        and os.path.exists(abs_path)
                    ):
                        os.remove(abs_path)
                except Exception:
                    pass

        # 3. Drive temizliği (arka plan thread'inde)
        drive_aktif = bool(getattr(self.main_window, "ayarlar", {}).get("drive_api_aktif"))
        drive_mgr = getattr(self.main_window, "drive", None)
        if drive_aktif and drive_mgr and getattr(drive_mgr, "service", None) and drive_ids_to_delete:
            def _bg_delete_drive(ids):
                for did in ids:
                    try:
                        drive_mgr.delete_drive_file(did)
                    except Exception:
                        pass
            threading.Thread(target=_bg_delete_drive, args=(drive_ids_to_delete,), daemon=True).start()

        p["dosyalar"] = remaining_entries
        self.main_window.audit_log_ekle(pid, f"'{entry['name']}' silindi.", action="DOSYA_SILME", target=entry['name'])
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)

    @pyqtSlot(str, str)
    def set_storage_policy_html(self, file_id, policy):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        if policy == "FORCE_LOCAL":
            entry["storage_policy"] = "FORCE_LOCAL"
            if entry.get("is_evicted", False):
                if getattr(self.main_window, "drive", None) and getattr(self.main_window.drive, "service", None):
                    did = entry.get("drive_id")
                    if did:
                        self.main_window.log_ekle(f"[Storage] Lazy-loaded file: {entry.get('name')}")
                        def _do_download():
                            try:
                                import io, os
                                from PyQt5.QtCore import QTimer
                                from googleapiclient.http import MediaIoBaseDownload
                                request = self.main_window.drive.service.files().get_media(fileId=did)
                                fh = io.BytesIO()
                                downloader = MediaIoBaseDownload(fh, request)
                                done = False
                                while not done:
                                    _, done = downloader.next_chunk()
                                yol = entry.get("path")
                                os.makedirs(os.path.dirname(yol), exist_ok=True)
                                with open(yol, "wb") as f:
                                    f.write(fh.getvalue())
                                entry["is_evicted"] = False
                                QTimer.singleShot(0, lambda: (
                                    self.main_window._proje_guncelle_sync(p),
                                    self._send_dashboard_data(pid)
                                ))
                            except Exception as e:
                                from PyQt5.QtCore import QTimer
                                QTimer.singleShot(0, lambda err=e: self.main_window.log_ekle(f"[Storage] Download Error: {err}"))
                        import threading
                        threading.Thread(target=_do_download, daemon=True).start()
            else:
                self.main_window._proje_guncelle_sync(p)
                self._send_dashboard_data(pid)
                
        elif policy == "FORCE_CLOUD":
            entry["storage_policy"] = "FORCE_CLOUD"
            did = entry.get("drive_id")
            if not did or not getattr(self.main_window, "drive", None) or not getattr(self.main_window.drive, "service", None):
                ModernMessageBox.warning(self.main_window, "Hata", "Dosya henüz Drive'a yüklenmemiş.")
                return
            def _do_evict():
                try:
                    from PyQt5.QtCore import QTimer
                    req = self.main_window.drive.service.files().get(fileId=did, fields="id")
                    with self.main_window.drive._api_lock:
                        res = self.main_window.drive._execute_with_timeout(req, timeout_seconds=30)
                    if res is None:
                        QTimer.singleShot(0, lambda: self.main_window.log_ekle("[Storage] Force Cloud Hatası: API zaman aşımı"))
                        return
                    if res and "id" in res:
                        local_path = entry.get("path")
                        import os
                        if local_path and os.path.exists(local_path):
                            os.remove(local_path)
                            entry["is_evicted"] = True
                            ad = entry.get('name')
                            QTimer.singleShot(0, lambda: (
                                self.main_window.log_ekle(f"[Storage] Evicted dormant file: {ad}"),
                                self.main_window._proje_guncelle_sync(p),
                                self._send_dashboard_data(pid)
                            ))
                except Exception as e:
                    from PyQt5.QtCore import QTimer
                    QTimer.singleShot(0, lambda err=e: self.main_window.log_ekle(f"[Storage] Force Cloud Hatası: {err}"))
            import threading
            threading.Thread(target=_do_evict, daemon=True).start()
            
        else:
            entry["storage_policy"] = "AUTO"
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)

    @pyqtSlot(str, str)
    def rename_project_html(self, pid, new_name):
        p = self.main_window.projeler.get(pid)
        if not p: return
        eski = p["ad"]
        p["ad"] = new_name.strip()
        self.main_window._proje_guncelle_sync(p)
        self.main_window.log_ekle(f"Proje adı değiştirildi: '{eski}' -> '{p['ad']}'")
        self._send_dashboard_data(self.main_window._active_pid)
        
    @pyqtSlot(str)
    def delete_project_html(self, pid):
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        if self.main_window._active_pid == pid:
            self.main_window._active_pid = None
            
        # 1. Yerel proje dosyalarini sil (hem .json hem .json.enc)
        for ext in [".json", ".json.enc"]:
            json_path = os.path.join(PROJECTS_DIR, f"LM_Project_{pid}{ext}")
            try:
                if os.path.exists(json_path): os.remove(json_path)
            except Exception as e:
                self.main_window.log_ekle(f"[HATA] Proje dosyasi silinemedi ({ext}): {e}")
        
        # 2. Yuklenmis dosyalari temizle
        for d in p.get("dosyalar", []):
            f_path = d.get("path", "")
            if f_path and os.path.exists(f_path):
                try: os.remove(f_path)
                except Exception: pass
        
        # 3. Drive'dan sil (varsa)
        if getattr(self.main_window, "drive", None) and getattr(self.main_window.drive, "service", None):
            # 3a. Proje JSON'unu Drive'dan sil
            drive_id = p.get("drive_id")
            if drive_id:
                try:
                    req = self.main_window.drive.service.files().delete(fileId=drive_id)
                    self.main_window.drive._execute_with_timeout(req, timeout_seconds=30)
                    self.main_window.log_ekle(f"Drive'dan proje JSON silindi: {p['ad']}")
                except Exception as e:
                    self.main_window.log_ekle(f"Drive proje JSON silme hatasi: {e}")
            
            # 3b. Proje klasörünü ve tüm içeriğini Drive'dan sil
            shared_fid = p.get("shared_drive_folder_id")
            if shared_fid:
                try:
                    self.main_window.drive.delete_folder_recursive(shared_fid)
                    self.main_window.log_ekle(f"Drive'dan proje klasörü silindi: {p['ad']}")
                except Exception as e:
                    self.main_window.log_ekle(f"Drive klasör silme hatasi: {e}")
        
        del self.main_window.projeler[pid]
        self.main_window.log_ekle(f"Proje silindi: {p['ad']}")
        self._send_dashboard_data(self.main_window._active_pid)

    @pyqtSlot(str, str)
    def add_comment_html(self, file_id, text):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        username = "Bilinmeyen Kullanıcı"
        if hasattr(self.main_window, "get_user_display_name"):
            try:
                username = self.main_window.get_user_display_name().split(",")[0].strip()
            except Exception:
                pass
                
        import datetime
        now_str = datetime.datetime.now().strftime("%d.%m.%Y %H:%M")
        
        comments = entry.setdefault("metadata", {}).setdefault("comments", [])
        comments.append({
            "author": username,
            "text": text.strip(),
            "date": now_str,
            "status": "active"
        })
        entry.setdefault("metadata", {})["last_modified_by"] = username
        
        filename = entry.get("name", "Bilinmeyen Dosya")
        self.main_window.audit_log_ekle(pid, f"'{filename}' dosyasına yorum eklendi: '{text.strip()}'", action="YORUM_EKLEME", target=filename)
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)
        
        import json
        js = f"window.showCommentsModal({json.dumps(file_id)}, {json.dumps(text.strip())});"
        if hasattr(self.main_window, 'web_view'):
            self.main_window.web_view.page().runJavaScript(js)

    @pyqtSlot(str, int)
    def complete_comment_html(self, file_id, comment_index):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        comments = entry.setdefault("metadata", {}).setdefault("comments", [])
        if 0 <= comment_index < len(comments):
            comments[comment_index]["status"] = "completed"
            
            filename = entry.get("name", "Bilinmeyen Dosya")
            comment_text = comments[comment_index].get("text", "")
            self.main_window.audit_log_ekle(pid, f"'{filename}' dosyasındaki yorum tamamlandı: '{comment_text}'", action="YORUM_TAMAMLANDI", target=filename)
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
            
            import json
            js = f"window.showCommentsModal({json.dumps(file_id)}, '');"
            if hasattr(self.main_window, 'web_view'):
                self.main_window.web_view.page().runJavaScript(js)

    @pyqtSlot(str, int)
    def cancel_comment_html(self, file_id, comment_index):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        comments = entry.setdefault("metadata", {}).setdefault("comments", [])
        if 0 <= comment_index < len(comments):
            comments[comment_index]["status"] = "cancelled"
            
            filename = entry.get("name", "Bilinmeyen Dosya")
            comment_text = comments[comment_index].get("text", "")
            self.main_window.audit_log_ekle(pid, f"'{filename}' dosyasındaki yorum iptal edildi: '{comment_text}'", action="YORUM_IPTAL", target=filename)
            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
            
            import json
            js = f"window.showCommentsModal({json.dumps(file_id)}, '');"
            if hasattr(self.main_window, 'web_view'):
                self.main_window.web_view.page().runJavaScript(js)

    @pyqtSlot(str, str, str)
    def save_file_metadata_html(self, file_id, desc, tags_json):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        import json
        try:
            tags = json.loads(tags_json)
        except Exception:
            tags = []
            
        metadata = entry.setdefault("metadata", {})
        metadata["description"] = desc.strip()
        metadata["tags"] = tags
        
        self.main_window._proje_guncelle_sync(p)
        self._send_dashboard_data(pid)
        self.main_window.log_ekle(f"Dosya metadata kaydedildi: {entry.get('name')}")

    @pyqtSlot(str, str, str)
    def move_file_html(self, file_id, target_pid, target_fid):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        if target_pid == pid:
            entry["parent"] = target_fid
            self.main_window.audit_log_ekle(pid, f"'{entry['name']}' dosyası proje içinde taşındı.", action="DOSYA_TASINDI", target=entry['name'])
            self.main_window._proje_guncelle_sync(p)
        else:
            p["dosyalar"] = [d for d in p.get("dosyalar", []) if d["id"] != file_id]
            entry["parent"] = target_fid
            target_proje = self.main_window.projeler.get(target_pid)
            if target_proje:
                target_proje.setdefault("dosyalar", []).append(entry)
                self.main_window.audit_log_ekle(target_pid, f"'{entry['name']}' dosyası bu projeye taşındı.", action="DOSYA_TASINDI", target=entry['name'])
                self.main_window._proje_guncelle_sync(target_proje)
            self.main_window.audit_log_ekle(pid, f"'{entry['name']}' dosyası başka projeye taşındı.", action="DOSYA_TASINDI", target=entry['name'])
            self.main_window._proje_guncelle_sync(p)
            
        self._send_dashboard_data(self.main_window._active_pid)

    @pyqtSlot(str)
    def force_unlock_html(self, file_id):
        pid = getattr(self.main_window, '_active_pid', None)
        if not pid: return
        p = self.main_window.projeler.get(pid)
        if not p: return
        
        entry = next((d for d in p.get("dosyalar", []) if d["id"] == file_id), None)
        if not entry: return
        
        fname = entry.get("name", "")
        lock_name = f"~{fname}.lock"
        lock_info = self.main_window.active_locks.get(lock_name)
        if not lock_info: return
        
        locked_by = lock_info.get("user", "Bilinmiyor")
        
        from PyQt5.QtWidgets import QMessageBox
        ans = ModernMessageBox.warning(self.main_window, "⚠️ Dikkat! Kilidi Kırmak Üzeresiniz",
            f"<b>Bu dosya şu an <span style='color:#e74c3c'>{locked_by}</span> tarafından "
            f"düzenleniyor görünüyor.</b><br><br>"
            f"Kilidi kırmak, onun <b>kaydedilmemiş değişikliklerinin kaybolmasına</b> "
            f"neden olabilir.<br><br>"
            f"<i>Eğer uygulama çöktüyse veya bağlantı kopmuşsa kilidi kırabilirsiniz.</i><br><br>"
            f"<b>Emin misiniz?</b>",
            QMessageBox.Yes | QMessageBox.No, QMessageBox.No)
            
        if ans != QMessageBox.Yes: return
        
        fid = p.get("shared_drive_folder_id")
        if fid and getattr(self.main_window, "drive", None) and getattr(self.main_window.drive, "service", None):
            def bg_delete_lock():
                self.main_window.drive.delete_lock_file(lock_name, fid)
            import threading
            threading.Thread(target=bg_delete_lock, daemon=True).start()
            
        if lock_name in self.main_window.active_locks:
            del self.main_window.active_locks[lock_name]
            
        current_user = self.main_window.get_user_display_name().split(",")[0].strip()
        audit_msg = f"🔓 {current_user}, {locked_by}'e ait '{fname}' dosyasının kilidini zorla kırdı."
        
        import datetime
        p.setdefault("lab_defteri", []).append({
            "tarih": str(datetime.datetime.now()),
            "kimler": current_user,
            "icerik": audit_msg
        })
        self.main_window._proje_guncelle_sync(p)
        self.main_window.log_ekle(audit_msg)
        
        self._send_dashboard_data(pid)
        ModernMessageBox.information(self.main_window, "Kilit Kırıldı", f"'{fname}' dosyasının kilidi başarıyla kaldırıldı.")

    def _notify_update_progress(self, percent: int, message: str):
        """Web UI'a güncelleme ilerlemesini thread-safe olarak iletir."""
        def _ui_task():
            try:
                web_view = getattr(self.main_window, "web_view", None)
                if web_view and web_view.page():
                    escaped_msg = json.dumps(str(message))
                    pct = int(percent) if percent is not None else 0
                    js = f"""(function(){{
                        if (typeof onUpdateProgress === 'function') {{
                            try {{ onUpdateProgress({escaped_msg}, {pct}); }} catch(e) {{}}
                        }}
                    }})();"""
                    web_view.page().runJavaScript(js)
            except Exception:
                pass
        QTimer.singleShot(0, _ui_task)

    def _notify_update_complete(self, success: bool, message: str, requires_restart: bool = True, changes_summary: dict = None):
        """Web UI'a güncelleme tamamlanma durumunu thread-safe olarak iletir."""
        changes = changes_summary or {}
        def _ui_task():
            try:
                web_view = getattr(self.main_window, "web_view", None)
                if web_view and web_view.page():
                    suc_js = "true" if success else "false"
                    req_js = "true" if requires_restart else "false"
                    msg_js = json.dumps(str(message))
                    sum_js = json.dumps(changes)
                    js = f"""(function(){{
                        if (typeof onUpdateComplete === 'function') {{
                            try {{ onUpdateComplete({suc_js}, {msg_js}, {req_js}, {sum_js}); }} catch(e) {{}}
                        }}
                    }})();"""
                    web_view.page().runJavaScript(js)
            except Exception:
                pass
        QTimer.singleShot(0, _ui_task)

    @pyqtSlot(result=str)
    def select_update_zip_html(self):
        """Kullanıcının diskten tam yollu güncelleme paketi (ZIP/TAR) seçmesini sağlar."""
        from PyQt5.QtWidgets import QFileDialog
        try:
            dosya, _ = QFileDialog.getOpenFileName(
                self.main_window,
                "Güncelleme Paketi Seç",
                "",
                "Güncelleme Paketleri (*.zip *.tar.gz *.tgz);;Tüm Dosyalar (*)"
            )
        except Exception:
            dosya = ""

        if dosya:
            dosya_js = json.dumps(dosya)
            dosya_adi_js = json.dumps(os.path.basename(dosya))
            js = f"""(function(){{
                if (typeof selectedZipPath !== 'undefined') selectedZipPath = {dosya_js};
                var el = document.getElementById('lbl-selected-zip');
                if (el) el.textContent = {dosya_adi_js};
                if (typeof onZipPathSelected === 'function') onZipPathSelected({dosya_js});
            }})();"""
            try:
                web_view = getattr(self.main_window, "web_view", None)
                if web_view and web_view.page():
                    web_view.page().runJavaScript(js)
            except Exception:
                pass
        return dosya or ""

    @pyqtSlot(str, str)
    def start_manual_update_html(self, zip_path, password):
        """Web UI'dan manuel güncelleme başlatır."""
        import update_manager

        if not zip_path:
            self._notify_update_complete(False, "Güncelleme paketi (ZIP/TAR) seçilmedi.", False)
            return
        if not password:
            self._notify_update_complete(False, "Güncelleme şifresi boş olamaz.", False)
            return
        if not os.path.exists(zip_path):
            self._notify_update_complete(False, f"Dosya bulunamadı: {zip_path}", False)
            return

        def _worker():
            try:
                self._notify_update_progress(5, "Güncelleme paketi doğrulanıyor...")

                def _cb(arg1, arg2=None):
                    if isinstance(arg1, (int, float)):
                        p, m = int(arg1), str(arg2 or "")
                    elif isinstance(arg2, (int, float)):
                        m, p = str(arg1), int(arg2)
                    else:
                        m, p = str(arg1), 50
                    self._notify_update_progress(p, m)

                mevcut_app_path = getattr(self.main_window, "app_path", APP_PATH)
                sonuc = update_manager.guncelleme_yukle(
                    zip_yolu=zip_path,
                    mevcut_app_path=mevcut_app_path,
                    update_sifresi=password,
                    progress_callback=_cb
                )

                if sonuc.get("basarili"):
                    requires_restart = bool(sonuc.get("python_changed", True))
                    if sonuc.get("ui_changed") and not sonuc.get("python_changed"):
                        QTimer.singleShot(0, lambda: getattr(self.main_window, "web_view", None) and self.main_window.web_view.reload())
                    self._notify_update_complete(
                        True,
                        sonuc.get("mesaj", "Güncelleme başarıyla tamamlandı."),
                        requires_restart,
                        sonuc
                    )
                else:
                    hata_mesaji = sonuc.get("hata") or sonuc.get("mesaj") or "Güncelleme başarısız oldu."
                    self._notify_update_complete(False, hata_mesaji, False, sonuc)
            except Exception as e:
                self._notify_update_complete(False, f"Güncelleme sırasında hata oluştu: {e}", False)

        threading.Thread(target=_worker, daemon=True).start()

    @pyqtSlot(str, str)
    def start_auto_update_html(self, drive_link, password):
        """Web UI'dan otomatik güncelleme başlatır (Google Drive indir + yükle)."""
        import update_manager

        if not drive_link:
            self._notify_update_complete(False, "Google Drive linki girilmedi.", False)
            return
        if not password:
            self._notify_update_complete(False, "Güncelleme şifresi boş olamaz.", False)
            return

        def _worker():
            gecici_klasor = None
            try:
                self._notify_update_progress(5, "Google Drive bağlantısı kuruluyor...")
                gecici_klasor = tempfile.mkdtemp(prefix="labmate_update_dl_")

                def _indir_cb(mesaj):
                    self._notify_update_progress(15, str(mesaj))

                self._notify_update_progress(10, "Güncelleme paketi Google Drive'dan indiriliyor...")
                indirilen_zip = update_manager.guncelleme_paketi_indir(
                    drive_link=drive_link,
                    hedef_klasor=gecici_klasor,
                    progress_callback=_indir_cb
                )

                if not indirilen_zip or not os.path.exists(indirilen_zip):
                    raise FileNotFoundError("Güncelleme paketi indirilemedi.")

                self._notify_update_progress(25, "İndirme tamamlandı, paket yükleniyor...")

                def _yukle_cb(arg1, arg2=None):
                    if isinstance(arg1, (int, float)):
                        p, m = int(arg1), str(arg2 or "")
                    elif isinstance(arg2, (int, float)):
                        m, p = str(arg1), int(arg2)
                    else:
                        m, p = str(arg1), 50
                    self._notify_update_progress(p, m)

                mevcut_app_path = getattr(self.main_window, "app_path", APP_PATH)
                sonuc = update_manager.guncelleme_yukle(
                    zip_yolu=indirilen_zip,
                    mevcut_app_path=mevcut_app_path,
                    update_sifresi=password,
                    progress_callback=_yukle_cb
                )

                if sonuc.get("basarili"):
                    requires_restart = bool(sonuc.get("python_changed", True))
                    if sonuc.get("ui_changed") and not sonuc.get("python_changed"):
                        QTimer.singleShot(0, lambda: getattr(self.main_window, "web_view", None) and self.main_window.web_view.reload())
                    self._notify_update_complete(
                        True,
                        sonuc.get("mesaj", "Güncelleme başarıyla tamamlandı."),
                        requires_restart,
                        sonuc
                    )
                else:
                    hata_mesaji = sonuc.get("hata") or sonuc.get("mesaj") or "Güncelleme yüklenemedi."
                    self._notify_update_complete(False, hata_mesaji, False, sonuc)
            except Exception as e:
                self._notify_update_complete(False, f"Otomatik güncelleme hatası: {e}", False)
            finally:
                if gecici_klasor and os.path.exists(gecici_klasor):
                    try:
                        shutil.rmtree(gecici_klasor, ignore_errors=True)
                    except Exception:
                        pass

        threading.Thread(target=_worker, daemon=True).start()

    @pyqtSlot()
    def restart_app_html(self):
        """Web UI'dan uygulamayı yeniden başlatır."""
        import update_manager
        try:
            self.main_window.log_ekle("Uygulama Web UI üzerinden yeniden başlatılıyor...")
        except Exception:
            pass
        QTimer.singleShot(100, update_manager.restart_app)

    @pyqtSlot(result=str)
    def get_current_version_html(self):
        """Mevcut LabMate sürümünü döndürür."""
        mevcut_app_path = getattr(self.main_window, "app_path", APP_PATH)
        versiyon_yolu = os.path.join(mevcut_app_path, "versiyon.json")
        if os.path.exists(versiyon_yolu):
            try:
                with open(versiyon_yolu, "r", encoding="utf-8") as f:
                    v_veri = json.load(f)
                    if v_veri.get("versiyon"):
                        return str(v_veri.get("versiyon"))
            except Exception:
                pass

        # import.py / app0.9.py fallback
        for aday in [
            os.path.join(mevcut_app_path, "import.py"),
            os.path.join(mevcut_app_path, "app0.9.py")
        ]:
            if os.path.exists(aday):
                try:
                    with open(aday, "r", encoding="utf-8") as f:
                        icerik = f.read()
                    eslesme = re.search(r'APP_VERSION\s*=\s*["\']([^"\']+)["\']', icerik)
                    if eslesme:
                        return eslesme.group(1)
                except Exception:
                    pass

        return getattr(_imp, "APP_VERSION", "V0.9")

    # =========================================================================
    # DARWIN AI / PROJE BAZLI RAG / AKADEMİK ÖZET / EPHEMERAL MCP KÖPRÜSÜ
    # =========================================================================

    @staticmethod
    def _ai_emit_json(signal, payload: dict) -> None:
        """QWebChannel sinyaline güvenli JSON metni gönderir."""
        try:
            signal.emit(json.dumps(payload, ensure_ascii=False))
        except Exception:
            pass

    def _ai_get_ayarlar(self) -> dict:
        """Ana pencere ayarlar sözlüğünü güvenle döndürür."""
        ayarlar = getattr(self.main_window, "ayarlar", None)
        return ayarlar if isinstance(ayarlar, dict) else {}

    def _ai_save_ayarlar_safe(self) -> None:
        """Ayarları kaydederken düz metin API anahtarlarının ayarlar.json'a yazılmasını engeller."""
        ayarlar = self._ai_get_ayarlar()
        # Zero-Trust: API anahtarları asla düz metin ayarlar.json içine yazılmaz
        for yasak in ("api_key", "ai_api_key", "openai_api_key", "anthropic_api_key", "gemini_api_key"):
            ayarlar.pop(yasak, None)
        save_fn = getattr(self.main_window, "ayarlar_kaydet", None)
        if callable(save_fn):
            save_fn()
        else:
            ayarlari_kaydet(ayarlar)

    def _ai_get_key_storage_label(self, provider: str) -> str:
        """Kayıtlı API anahtarının depolama arka ucunu döndürür ('keyring', 'encrypted_file' veya 'none')."""
        try:
            if not self._key_vault.has_key(provider):
                return "none"
            if self._key_vault.use_keyring:
                try:
                    import keyring as _kr
                    if _kr.get_password(self._key_vault.service_name, provider):
                        return "keyring"
                except Exception:
                    pass
            return "encrypted_file"
        except Exception:
            return "none"

    def _ai_has_external_config(self) -> bool:
        """KeyVault içinde kayıtlı bir harici API anahtarı veya custom base_url olup olmadığını kontrol eder."""
        try:
            ayarlar = self._ai_get_ayarlar()
            provider = str(ayarlar.get("ai_provider") or "anthropic").strip().lower()
            if provider == "custom" and str(ayarlar.get("ai_base_url") or "").strip():
                return True
            if provider in PROVIDER_DEFAULTS and self._key_vault.has_key(provider):
                return True
            for prov in PROVIDER_DEFAULTS:
                if prov != provider and self._key_vault.has_key(prov):
                    return True
            return False
        except Exception:
            return False

    def _ai_get_local_custom_info(self) -> tuple[bool, str, str]:
        """Yerel custom LLM (Ollama/OpenVINO/localhost) yapılandırmasını döndürür."""
        ayarlar = self._ai_get_ayarlar()
        provider = str(ayarlar.get("ai_provider") or "").strip().lower()
        base_url = str(ayarlar.get("ai_base_url") or "").strip()
        local_custom_key = ""
        try:
            local_custom_key = self._key_vault.get_key("custom") or ""
        except Exception:
            local_custom_key = ""
        if not base_url and local_custom_key.startswith("http"):
            base_url = local_custom_key.strip()
        is_local_url = any(
            host in base_url.lower()
            for host in ("localhost", "127.0.0.1", "0.0.0.0", "ollama", "openvino")
        )
        has_local_custom = bool(
            (provider == "custom" and base_url)
            or (is_local_url and base_url)
            or local_custom_key.startswith("http")
        )
        return has_local_custom, base_url, local_custom_key

    def _ai_is_local_darwin_online(self) -> bool:
        """Yerel Darwin motoru kaldırıldığı için her zaman False döndürür."""
        return False

    @staticmethod
    def _ai_call_local_darwin_engine(
        engine,
        prompt: str,
        system_prompt: str = "",
        prefer_fast: bool = True,
    ) -> str:
        """Yerel Darwin motorundan yanıt üretir (mock metodları ve LabMateEngine runner API'si ile uyumlu)."""
        if engine is None:
            return ""

        def _is_usable_reply(text: str) -> bool:
            cleaned = str(text or "").strip()
            if not cleaned:
                return False
            low = cleaned.lower()
            error_prefixes = (
                "error:",
                "error during inference:",
                "hata:",
                "⚠️ hata:",
            )
            if low.startswith(error_prefixes):
                return False
            if "bulunamadı" in low and len(cleaned) < 180 and (
                "model" in low or "dosya" in low or "hata" in low or "error" in low
            ):
                return False
            return True

        method_order = (
            ("chat", "ask", "generate_abstract")
            if prefer_fast
            else ("generate_abstract", "chat", "ask")
        )
        for method_name in method_order:
            fn = getattr(engine, method_name, None)
            if not callable(fn):
                continue
            try:
                if method_name == "ask":
                    raw = fn(prompt)
                else:
                    try:
                        raw = fn(prompt, system_prompt=system_prompt)
                    except TypeError:
                        raw = fn(prompt)
                text = str(raw or "").strip()
                if _is_usable_reply(text):
                    return text
                if text:
                    print(f"[Darwin Local] engine.{method_name} hata/boş döndü: {text[:160]}")
            except Exception as exc:
                print(f"[Darwin Local] engine.{method_name} çağrısı başarısız: {exc}")

        runner_names = (
            ("fast_runner", "deep_runner")
            if prefer_fast
            else ("deep_runner", "fast_runner")
        )
        seen_ids = set()
        for runner_name in runner_names:
            runner = getattr(engine, runner_name, None)
            if runner is None or id(runner) in seen_ids:
                continue
            seen_ids.add(id(runner))
            gen = getattr(runner, "generate", None)
            if not callable(gen):
                continue
            try:
                try:
                    raw = gen(prompt, system_prompt=system_prompt)
                except TypeError:
                    raw = gen(prompt)
                text = str(raw or "").strip()
                if _is_usable_reply(text):
                    return text
                if text:
                    print(f"[Darwin Local] {runner_name}.generate hata/boş döndü: {text[:160]}")
            except Exception as exc:
                print(f"[Darwin Local] {runner_name}.generate çağrısı başarısız: {exc}")

        return ""

    def _ai_get_routing_state(self, requested_backend=None) -> dict:
        """Darwin AI / API sohbet yönlendirme durumunu tek kaynaktan hesaplar (yalnızca API)."""
        ayarlar = self._ai_get_ayarlar()
        provider = str(ayarlar.get("ai_provider") or "anthropic").strip().lower()
        if provider not in PROVIDER_DEFAULTS:
            provider = "anthropic"

        try:
            has_api_key = bool(self._key_vault.get_key(provider))
        except Exception:
            has_api_key = False

        effective = "api" if has_api_key else "none"

        return {
            "darwin_enabled": False,
            "darwin_online": False,
            "has_api_key": has_api_key,
            "effective_chat_backend": effective,
            "show_chat_backend_selector": False,
            "chat_backend": effective,
            "preferred_chat_backend": effective,
        }

    def _ai_collect_user_profile(self) -> dict:
        """Aktif kullanıcı profil bilgilerini LaTeX özet üretimi için derler."""
        ayarlar = self._ai_get_ayarlar()
        return {
            "title": ayarlar.get("user_title", ""),
            "name": ayarlar.get("user_name", ""),
            "orcid": ayarlar.get("user_orcid", ""),
            "institute": ayarlar.get("user_institute", ""),
        }

    @staticmethod
    def _ai_mcp_bridge_script_path() -> str:
        """STDIO -> HTTP MCP köprü betiğinin mutlak dosya yolunu döndürür."""
        return os.path.abspath(
            os.path.join(os.path.dirname(__file__), "ai", "mcp_stdio_bridge.py")
        )

    def _ai_cleanup_claude_temp_config_if_needed(self) -> None:
        """Geçici Claude Desktop MCP kaydı kurulduysa otomatik olarak temizler."""
        if not self._mcp_claude_temp_installed:
            return
        cfg_path = find_claude_desktop_config_path() or ""
        ok, msg = remove_claude_temp_config(cfg_path)
        self._mcp_claude_temp_installed = False
        self._ai_emit_json(self.mcpSessionEvent, {
            "type": "claude_config",
            "ok": ok,
            "installed": False,
            "message": msg,
            "path": cfg_path,
        })

    def _ai_finalize_abstract_on_main_thread(
        self,
        pid: str,
        parsed: dict,
        source: str,
        approved_names: list,
        full_report: bool,
        auto_open: bool = True,
    ):
        """Üretilen akademik özeti ana Qt thread'inde projeye kaydeder, senkronlar ve isteğe bağlı LaTeX okuyucuda açar."""
        p = self.main_window.projeler.get(pid) if pid else None
        if not p:
            self._ai_emit_json(self.abstractJobEvent, {
                "type": "error",
                "error": "Aktif proje bulunamadı; özet kaydedilemedi.",
            })
            return None

        try:
            _ensure_dirs()
            turkish_ozet = str((parsed or {}).get("turkish_ozet") or "").strip()
            english_abstract = str((parsed or {}).get("english_abstract") or "").strip()
            keywords = (parsed or {}).get("keywords") or []

            res = save_abstract_to_project(
                proje=p,
                uploads_dir=UPLOADS_DIR,
                turkish_ozet=turkish_ozet,
                english_abstract=english_abstract,
                keywords=keywords,
                source=source,
                approved_file_names=approved_names,
                user_profile=self._ai_collect_user_profile(),
                full_report=bool(full_report),
            )
            tex_path = res["tex_path"]
            file_name = res["file_entry"]["name"]

            self.main_window._proje_guncelle_sync(p)
            self._send_dashboard_data(pid)
            try:
                self.main_window.audit_log_ekle(
                    pid,
                    f"Darwin AI ({source}) ile akademik özet oluşturuldu: '{file_name}'",
                    action="DOSYA_OLUSTURMA",
                    target=file_name,
                )
            except Exception:
                pass

            # Oluşturulan .tex dosyasını yalnızca auto_open=True ise otomatik aç
            if auto_open:
                self.open_file_native(tex_path)

            self._ai_emit_json(self.abstractJobEvent, {
                "type": "done",
                "project_id": pid,
                "tex_path": tex_path,
                "file_name": file_name,
                "turkish_ozet": turkish_ozet,
                "english_abstract": english_abstract,
                "keywords": res["abstract_record"].get("keywords", []),
                "source": source,
                "approved_files": approved_names,
            })
            return {
                "project_id": pid,
                "tex_path": tex_path,
                "file_name": file_name,
            }
        except Exception as exc:
            self._ai_emit_json(self.abstractJobEvent, {
                "type": "error",
                "error": f"Akademik özet kaydedilirken hata oluştu: {exc}",
            })
            return None

    @pyqtSlot(str, object)
    def _on_ai_worker_done(self, kind: str, payload) -> None:
        """Arka plan AI/MCP thread sonuçlarını ana Qt thread'inde güvenle işler."""
        data = payload if isinstance(payload, dict) else {}

        if kind == "test_result":
            self._ai_emit_json(self.aiTestResult, {
                "ok": bool(data.get("ok", False)),
                "message": str(data.get("message") or ""),
            })
            return

        if kind == "chat_result":
            if int(data.get("seq", -1)) != self._chat_cancel_seq:
                return
            pid = str(data.get("pid") or "")
            p = self.main_window.projeler.get(pid) if pid else None
            user_msg = str(data.get("message") or "")
            reply = str(data.get("reply") or "")
            provider_label = str(data.get("provider") or "")
            approved_names = list(data.get("approved_files") or [])

            reply_clean, pending_actions = self._extract_darwin_actions(reply, p, pid)

            turn_record = None
            if p is not None:
                try:
                    _ensure_dirs()
                    before_len = len(p.get("dosyalar", []))
                    rag_mgr = getattr(
                        getattr(self.main_window, "labmate_engine", None),
                        "rag",
                        None,
                    )
                    turn_record = self._chat_rag.append_turn(
                        p,
                        UPLOADS_DIR,
                        user_msg,
                        reply_clean,
                        provider=provider_label,
                        approved_files=approved_names,
                        rag_manager=rag_mgr,
                    )
                    after_len = len(p.get("dosyalar", []))
                    if after_len != before_len:
                        self.main_window._proje_guncelle_sync(p)
                        self._send_dashboard_data(pid)
                except Exception:
                    pass

            self._ai_emit_json(self.darwinChatEvent, {
                "type": "thinking",
                "active": False,
            })
            self._ai_emit_json(self.darwinChatEvent, {
                "type": "reply",
                "project_id": pid,
                "reply": reply_clean,
                "provider": provider_label,
                "approved_files": approved_names,
                "turn": turn_record,
                "pending_actions": pending_actions,
                "usage": self._ai_usage_snapshot(
                    str(provider_label).split("/")[0].replace("darwin-", "")
                ),
            })
            return

        if kind == "chat_error":
            if int(data.get("seq", -1)) != self._chat_cancel_seq:
                return
            self._ai_emit_json(self.darwinChatEvent, {
                "type": "thinking",
                "active": False,
            })
            self._ai_emit_json(self.darwinChatEvent, {
                "type": "error",
                "error": str(data.get("error") or "Bilinmeyen sohbet hatası."),
            })
            return

        if kind == "abstract_result":
            self._ai_finalize_abstract_on_main_thread(
                pid=str(data.get("pid") or ""),
                parsed=data.get("parsed") or {},
                source=str(data.get("source") or "api"),
                approved_names=list(data.get("approved_names") or []),
                full_report=bool(data.get("full_report", False)),
            )
            return

        if kind == "abstract_error":
            self._ai_emit_json(self.abstractJobEvent, {
                "type": "error",
                "error": str(data.get("error") or "Akademik özet üretimi başarısız oldu."),
            })
            return

        if kind == "mcp_submitted":
            sub_data = data.get("data") if isinstance(data.get("data"), dict) else {}
            self._ai_finalize_abstract_on_main_thread(
                pid=str(data.get("pid") or ""),
                parsed={
                    "turkish_ozet": sub_data.get("turkish_ozet", ""),
                    "english_abstract": sub_data.get("english_abstract", ""),
                    "keywords": sub_data.get("keywords", []),
                },
                source="mcp",
                approved_names=list(data.get("approved_names") or []),
                full_report=bool(data.get("full_report", False)),
            )
            self._ai_cleanup_claude_temp_config_if_needed()
            self._mcp_server = None
            self._ai_emit_json(self.mcpSessionEvent, {
                "type": "status",
                "status": "submitted",
                "detail": "Akademik özet MCP istemcisinden alındı, projeye kaydedildi ve oturum kapatıldı.",
            })
            return

        if kind == "mcp_status":
            status = str(data.get("status") or "")
            detail = str(data.get("detail") or "")
            if status in ("expired", "stopped"):
                self._ai_cleanup_claude_temp_config_if_needed()
                if self._mcp_server is not None and not self._mcp_server.is_running:
                    self._mcp_server = None
            self._ai_emit_json(self.mcpSessionEvent, {
                "type": "status",
                "status": status,
                "detail": detail,
            })

    @pyqtSlot()
    def get_ai_settings(self):
        """Mevcut harici AI sağlayıcı ayarlarını (gerçek API anahtarı olmadan) frontend'e yayınlar."""
        ayarlar = self._ai_get_ayarlar()
        provider = str(ayarlar.get("ai_provider") or "anthropic").strip().lower()
        if provider not in PROVIDER_DEFAULTS:
            provider = "anthropic"
        defaults = PROVIDER_DEFAULTS[provider]
        model = str(ayarlar.get("ai_model") or defaults["default_model"]).strip()
        base_url = (
            str(ayarlar.get("ai_base_url") or defaults["base_url"]).strip()
            if provider == "custom"
            else str(defaults["base_url"]).strip()
        )

        raw_key = None
        try:
            raw_key = self._key_vault.get_key(provider)
        except Exception:
            raw_key = None

        has_key = bool(raw_key)
        masked_key = KeyVault.mask_key(raw_key) if raw_key else ""
        storage = self._ai_get_key_storage_label(provider)
        routing = self._ai_get_routing_state()

        self._ai_emit_json(self.aiSettingsUpdated, {
            "provider": provider,
            "model": model,
            "base_url": base_url,
            "has_key": has_key,
            "masked_key": masked_key,
            "storage": storage,
            "providers": PROVIDER_DEFAULTS,
            "usage": self._ai_usage_snapshot(provider),
            **routing,
        })

    @pyqtSlot(str)
    def save_ai_settings(self, payload_json: str):
        """Sağlayıcı/model/URL ve Darwin AI ayarlarını kaydeder; API anahtarını yalnızca KeyVault'ta saklar."""
        try:
            payload = json.loads(payload_json or "{}")
            if not isinstance(payload, dict):
                payload = {}
        except Exception:
            payload = {}

        ayarlar = self._ai_get_ayarlar()
        provider = str(payload.get("provider") or ayarlar.get("ai_provider") or "anthropic").strip().lower()
        if provider not in PROVIDER_DEFAULTS:
            provider = "anthropic"
        defaults = PROVIDER_DEFAULTS[provider]

        model = str(payload.get("model") or ayarlar.get("ai_model") or defaults["default_model"]).strip()
        if provider == "custom":
            base_url = str(payload.get("base_url") or ayarlar.get("ai_base_url") or defaults["base_url"]).strip()
        else:
            base_url = str(payload.get("base_url") or defaults["base_url"]).strip()
        api_key = str(payload.get("api_key") or "").strip()

        ayarlar["ai_provider"] = provider
        ayarlar["ai_model"] = model
        ayarlar["ai_base_url"] = base_url

        cfg_kwargs = {"darwin_enabled": False}
        ayarlar["darwin_enabled"] = False

        if "preferred_chat_backend" in payload or "chat_backend" in payload:
            raw_backend = (
                payload.get("preferred_chat_backend")
                if "preferred_chat_backend" in payload
                else payload.get("chat_backend")
            )
            norm_backend = KeyVault.normalize_chat_backend(raw_backend)
            ayarlar["preferred_chat_backend"] = norm_backend
            cfg_kwargs["preferred_chat_backend"] = norm_backend

        try:
            self._key_vault.save_ai_config(**cfg_kwargs)
        except Exception:
            pass

        if api_key:
            try:
                self._key_vault.save_key(provider, api_key)
                ayarlar["ai_key_configured"] = True
            except Exception as exc:
                self._ai_emit_json(self.aiTestResult, {
                    "ok": False,
                    "message": f"API anahtarı kasaya kaydedilemedi: {exc}",
                })
        else:
            ayarlar["ai_key_configured"] = self._ai_has_external_config()

        self._ai_save_ayarlar_safe()
        self.get_ai_settings()
        self.get_darwin_chat_state()

    @pyqtSlot(str)
    def set_darwin_enabled(self, enabled_json: str):
        """Yerel Darwin AI kaldırıldığı için her zaman darwin_enabled=False kaydeder."""
        ayarlar = self._ai_get_ayarlar()
        ayarlar["darwin_enabled"] = False
        try:
            self._key_vault.save_ai_config(darwin_enabled=False)
        except Exception:
            pass
        self._ai_save_ayarlar_safe()
        self.get_ai_settings()
        self.get_darwin_chat_state()

    @pyqtSlot(str)
    def delete_ai_key(self, provider: str):
        """Seçili sağlayıcıya ait API anahtarını KeyVault'tan siler."""
        ayarlar = self._ai_get_ayarlar()
        prov = str(provider or ayarlar.get("ai_provider") or "anthropic").strip().lower()
        if prov in PROVIDER_DEFAULTS:
            try:
                self._key_vault.delete_key(prov)
            except Exception:
                pass
        ayarlar["ai_key_configured"] = self._ai_has_external_config()
        self._ai_save_ayarlar_safe()
        self.get_ai_settings()
        self.get_darwin_chat_state()

    @pyqtSlot(str)
    def test_ai_connection(self, payload_json: str):
        """Harici LLM sağlayıcı bağlantısını arka plan thread'inde test eder."""
        try:
            payload = json.loads(payload_json or "{}")
            if not isinstance(payload, dict):
                payload = {}
        except Exception:
            payload = {}

        ayarlar = self._ai_get_ayarlar()
        provider = str(payload.get("provider") or ayarlar.get("ai_provider") or "anthropic").strip().lower()
        if provider not in PROVIDER_DEFAULTS:
            provider = "anthropic"
        defaults = PROVIDER_DEFAULTS[provider]

        model = str(payload.get("model") or ayarlar.get("ai_model") or defaults["default_model"]).strip()
        if provider == "custom":
            base_url = str(payload.get("base_url") or ayarlar.get("ai_base_url") or defaults["base_url"]).strip()
        else:
            base_url = str(payload.get("base_url") or defaults["base_url"]).strip()
        api_key = str(payload.get("api_key") or "").strip()
        if not api_key:
            try:
                api_key = self._key_vault.get_key(provider) or ""
            except Exception:
                api_key = ""

        def _worker():
            try:
                client = LLMClient(
                    provider=provider,
                    api_key=api_key,
                    model=model,
                    base_url=base_url,
                )
                ok, msg = client.test_connection()
            except Exception as exc:
                ok, msg = False, str(exc)
            self._aiWorkerDone.emit("test_result", {"ok": ok, "message": msg})

        threading.Thread(target=_worker, daemon=True).start()

    @pyqtSlot()
    def get_darwin_chat_state(self):
        """Aktif projenin Darwin sohbet geçmişini ve onaylanabilir dosyalarını frontend'e yayınlar."""
        pid = getattr(self.main_window, "_active_pid", None)
        p = self.main_window.projeler.get(pid) if pid else None

        turns = []
        files = []
        if p is not None:
            try:
                turns = self._chat_rag.load_recent_turns(p, UPLOADS_DIR, limit=30)
            except Exception:
                turns = []

            for d in p.get("dosyalar", []) or []:
                if not isinstance(d, dict):
                    continue
                if d.get("type") != "file":
                    continue
                if d.get("is_darwin_rag"):
                    continue
                name = str(d.get("name") or os.path.basename(str(d.get("path") or "")) or "")
                ext = os.path.splitext(name)[1].lower()
                files.append({
                    "id": str(d.get("id") or ""),
                    "name": name,
                    "ext": ext,
                })

        self._ai_emit_json(self.darwinChatEvent, {
            "type": "history",
            "project_id": str(pid or ""),
            "project_name": str(p.get("ad", "") if p else ""),
            "turns": turns,
            "files": files,
            "usage": self._ai_usage_snapshot(),
            **self._ai_get_routing_state(),
        })

    @pyqtSlot()
    def get_ai_usage(self):
        """Token kullanım özetini darwinChatEvent ile yayınlar."""
        self._ai_emit_json(self.darwinChatEvent, {
            "type": "usage_state",
            "usage": self._ai_usage_snapshot(),
        })

    @pyqtSlot(str)
    def set_ai_usage_budget(self, payload_json: str):
        """{"budget_tokens": int>=0, "reset": bool} — bütçeyi ayarlar/sayaçları sıfırlar."""
        try:
            payload = json.loads(payload_json or "{}")
            if not isinstance(payload, dict):
                payload = {}
        except Exception:
            payload = {}
        try:
            budget = max(0, int(payload.get("budget_tokens") or 0))
        except (TypeError, ValueError):
            budget = 0
        provider = self._ai_usage_provider()
        with self._ai_usage_lock:
            ent = self._ai_usage_entry(provider)
            ent["budget_tokens"] = budget
            if payload.get("reset"):
                for k in ("prompt_tokens", "completion_tokens", "total_tokens", "requests"):
                    ent[k] = 0
                ent["rate_limit"] = {}
                ent["last_reset"] = datetime.date.today().isoformat()
            self._ai_save_ayarlar_safe()
        self.get_ai_usage()

    def _ai_usage_provider(self, provider=None) -> str:
        prov = str(provider or self._ai_get_ayarlar().get("ai_provider") or "anthropic").strip().lower()
        return prov if prov in PROVIDER_DEFAULTS else "anthropic"

    def _ai_usage_entry(self, provider: str) -> dict:
        ayarlar = self._ai_get_ayarlar()
        store = ayarlar.get("ai_usage")
        if not isinstance(store, dict):
            store = {}
            ayarlar["ai_usage"] = store
        ent = store.get(provider)
        if not isinstance(ent, dict):
            ent = {}
            store[provider] = ent
        for k in ("prompt_tokens", "completion_tokens", "total_tokens", "requests", "budget_tokens"):
            try:
                ent[k] = int(ent.get(k) or 0)
            except (TypeError, ValueError):
                ent[k] = 0
        if not isinstance(ent.get("rate_limit"), dict):
            ent["rate_limit"] = {}
        ent.setdefault("last_reset", datetime.date.today().isoformat())
        return ent

    def _ai_record_usage(self, provider, usage) -> None:
        """Token kullanımını ayarlar.json 'ai_usage' altında biriktirir (gizli bilgi yazmaz)."""
        try:
            if not isinstance(usage, dict):
                usage = {}
            prov = self._ai_usage_provider(provider)
            def _i(v):
                try:
                    return max(0, int(v or 0))
                except (TypeError, ValueError):
                    return 0
            with self._ai_usage_lock:
                ent = self._ai_usage_entry(prov)
                p, c = _i(usage.get("prompt_tokens")), _i(usage.get("completion_tokens"))
                t = _i(usage.get("total_tokens")) or (p + c)
                ent["prompt_tokens"] += p
                ent["completion_tokens"] += c
                ent["total_tokens"] += t
                ent["requests"] += 1
                rl = usage.get("rate_limit")
                if isinstance(rl, dict):
                    ent["rate_limit"] = {
                        "remaining_requests": rl.get("remaining_requests"),
                        "remaining_tokens": rl.get("remaining_tokens"),
                    }
                self._ai_save_ayarlar_safe()
        except Exception:
            pass

    def _ai_usage_snapshot(self, provider=None) -> dict:
        try:
            prov = self._ai_usage_provider(provider)
            ayarlar = self._ai_get_ayarlar()
            with self._ai_usage_lock:
                ent = dict(self._ai_usage_entry(prov))
            model = str(ayarlar.get("ai_model") or PROVIDER_DEFAULTS[prov]["default_model"]).strip()
            budget = ent["budget_tokens"]
            total = ent["total_tokens"]
            return {
                "provider": prov,
                "model": model,
                "total_tokens": total,
                "prompt_tokens": ent["prompt_tokens"],
                "completion_tokens": ent["completion_tokens"],
                "requests": ent["requests"],
                "budget_tokens": budget,
                "remaining_tokens": max(0, budget - total) if budget > 0 else None,
                "percent_used": round(min(100.0, total * 100.0 / budget), 1) if budget > 0 else None,
                "rate_limit": ent.get("rate_limit") or {},
            }
        except Exception:
            return {}

    @pyqtSlot(str)
    def send_darwin_chat(self, payload_json: str):
        """Darwin AI sohbet isteğini aktif proje izolasyonu, dosya allowlist'i ve proje RAG ile yürütür."""
        try:
            payload = json.loads(payload_json or "{}")
            if not isinstance(payload, dict):
                payload = {}
        except Exception:
            payload = {}

        message = str(payload.get("message") or "").strip()
        if not message:
            return

        pid = getattr(self.main_window, "_active_pid", None)
        p = self.main_window.projeler.get(pid) if pid else None
        if not p:
            self._ai_emit_json(self.darwinChatEvent, {
                "type": "error",
                "error": "Lütfen önce bir proje seçin.",
            })
            return

        ayarlar = self._ai_get_ayarlar()
        provider = str(ayarlar.get("ai_provider") or "anthropic").strip().lower()
        if provider not in PROVIDER_DEFAULTS:
            provider = "anthropic"
        defaults = PROVIDER_DEFAULTS[provider]
        model = str(ayarlar.get("ai_model") or defaults["default_model"]).strip()
        base_url = (
            str(ayarlar.get("ai_base_url") or defaults["base_url"]).strip()
            if provider == "custom"
            else str(defaults["base_url"]).strip()
        )

        requested_backend = payload.get("chat_backend")
        routing = self._ai_get_routing_state(requested_backend=requested_backend)
        effective_backend = routing["effective_chat_backend"]

        try:
            api_key = self._key_vault.get_key(provider) or ""
        except Exception:
            api_key = ""

        if effective_backend == "none":
            self._ai_emit_json(self.darwinChatEvent, {
                "type": "error",
                "error": (
                    "Darwin AI için kayıtlı bir API anahtarı yok. "
                    "Lütfen Ayarlar > Darwin AI — API Anahtarı bölümünden kendi API anahtarınızı ekleyin."
                ),
            })
            return

        if effective_backend == "api" and not api_key and provider != "custom":
            self._ai_emit_json(self.darwinChatEvent, {
                "type": "error",
                "error": (
                    "API anahtarı bağlı değil. Lütfen Ayarlar > Yapay Zeka bölümünden "
                    "bir API anahtarı ekleyin."
                ),
            })
            return

        approved_file_ids = payload.get("approved_file_ids")
        if not isinstance(approved_file_ids, list):
            approved_file_ids = []
        include_notebook = bool(payload.get("include_notebook", True))
        include_procedures = bool(payload.get("include_procedures", True))
        use_rag = bool(payload.get("use_rag", True))

        seq = self._chat_cancel_seq
        project_snapshot = copy.deepcopy(p)
        engine = getattr(self.main_window, "labmate_engine", None)
        rag_mgr = getattr(engine, "rag", None)
        has_local_custom, local_base_url, local_custom_key = self._ai_get_local_custom_info()

        self._ai_emit_json(self.darwinChatEvent, {
            "type": "thinking",
            "active": True,
        })

        def _worker():
            try:
                guard = ProjectContextGuard(
                    project_snapshot,
                    approved_file_ids,
                    include_notebook=include_notebook,
                    include_procedures=include_procedures,
                )
                approved_names = [f["name"] for f in guard.list_approved_files()]

                rag_snippets = []
                if use_rag:
                    rag_snippets = self._chat_rag.query_memory(
                        project_snapshot,
                        UPLOADS_DIR,
                        message,
                        top_k=4,
                        rag_manager=rag_mgr,
                    )

                recent_turns = self._chat_rag.load_recent_turns(
                    project_snapshot, UPLOADS_DIR, limit=6
                )
                system_prompt = guard.build_darwin_system_prompt(
                    str(project_snapshot.get("ad") or ""),
                    approved_names,
                )
                system_prompt += self._build_darwin_action_prompt_suffix(project_snapshot)
                context_block = guard.build_chat_context_block(rag_snippets)
                if use_rag:
                    try:
                        doc_chunks = doc_rag.search_project_rag(
                            project_snapshot,
                            UPLOADS_DIR,
                            message,
                            top_k=4,
                            max_chars=2400,
                        )
                        doc_rag_block = doc_rag.format_rag_context_block(doc_chunks)
                        if doc_rag_block:
                            context_block = (
                                f"{context_block}\n\n{doc_rag_block}"
                                if context_block
                                else doc_rag_block
                            )
                    except Exception:
                        pass

                messages = []
                for turn in recent_turns:
                    u_txt = str(turn.get("user") or "").strip()
                    a_txt = str(turn.get("assistant") or "").strip()
                    if u_txt:
                        messages.append({"role": "user", "content": u_txt})
                    if a_txt:
                        messages.append({"role": "assistant", "content": a_txt})

                if context_block:
                    user_content = (
                        f"{context_block}\n\n"
                        f"=== KULLANICI SORUSU ===\n{message}"
                    )
                else:
                    user_content = message
                messages.append({"role": "user", "content": user_content})

                if effective_backend == "darwin":
                    reply = ""
                    provider_label = "darwin/local"

                    if engine is not None:
                        reply = self._ai_call_local_darwin_engine(
                            engine,
                            user_content,
                            system_prompt=system_prompt,
                            prefer_fast=True,
                        )

                    if not reply.strip() and has_local_custom:
                        local_api_key = (
                            "" if local_custom_key.startswith("http") else local_custom_key
                        )
                        local_model = (
                            model
                            if provider == "custom" and model
                            else (PROVIDER_DEFAULTS.get("custom", {}).get("default_model") or "llama3")
                        )
                        client = LLMClient(
                            provider="custom",
                            api_key=local_api_key,
                            model=local_model,
                            base_url=local_base_url,
                        )
                        reply = str(
                            client.chat(messages, system_prompt=system_prompt) or ""
                        )
                        self._ai_record_usage("custom", getattr(client, "last_usage", {}))
                        provider_label = f"darwin-custom/{local_model}"

                    if not reply.strip():
                        self._aiWorkerDone.emit("chat_error", {
                            "seq": seq,
                            "error": (
                                "Darwin AI yerel motoru şu an aktif değil veya bağlantı kurulamadı. "
                                "Yerel model sunucusunu (ör. Ollama / OpenVINO) başlatın ya da "
                                "Ayarlar > Yapay Zeka bölümünden bir API anahtarı ekleyin."
                            ),
                        })
                        return

                    self._aiWorkerDone.emit("chat_result", {
                        "seq": seq,
                        "pid": pid,
                        "message": message,
                        "reply": reply,
                        "provider": provider_label,
                        "approved_files": approved_names,
                    })
                    return

                client = LLMClient(
                    provider=provider,
                    api_key=api_key,
                    model=model,
                    base_url=base_url,
                )
                reply = client.chat(messages, system_prompt=system_prompt)
                self._ai_record_usage(provider, getattr(client, "last_usage", {}))
                self._aiWorkerDone.emit("chat_result", {
                    "seq": seq,
                    "pid": pid,
                    "message": message,
                    "reply": reply,
                    "provider": f"{provider}/{model}",
                    "approved_files": approved_names,
                })
            except Exception as exc:
                if effective_backend == "darwin":
                    self._aiWorkerDone.emit("chat_error", {
                        "seq": seq,
                        "error": (
                            "Darwin AI yerel motoru şu an aktif değil veya bağlantı kurulamadı. "
                            "Yerel model sunucusunu (ör. Ollama / OpenVINO) başlatın ya da "
                            "Ayarlar > Yapay Zeka bölümünden bir API anahtarı ekleyin."
                        ),
                    })
                else:
                    self._aiWorkerDone.emit("chat_error", {
                        "seq": seq,
                        "error": str(exc),
                    })

        threading.Thread(target=_worker, daemon=True).start()

    @pyqtSlot()
    def clear_darwin_chat_rag(self):
        """Aktif projenin Darwin sohbet RAG hafızasını temizler."""
        pid = getattr(self.main_window, "_active_pid", None)
        p = self.main_window.projeler.get(pid) if pid else None
        if p is not None:
            try:
                self._chat_rag.clear_memory(p, UPLOADS_DIR)
            except Exception:
                pass
        self.get_darwin_chat_state()

    @pyqtSlot()
    def cancel_darwin_chat(self):
        """Devam eden Darwin sohbet isteğini mantıksal olarak iptal eder."""
        self._chat_cancel_seq += 1
        self._ai_emit_json(self.darwinChatEvent, {
            "type": "thinking",
            "active": False,
        })

    _DARWIN_ACTION_BLOCK_RE = re.compile(
        r"```darwin_action\s*(.*?)\s*```",
        re.DOTALL | re.IGNORECASE,
    )
    _DARWIN_ALLOWED_ACTIONS = (
        "create_lab_note",
        "update_lab_note",
        "create_procedure",
        "update_procedure",
    )

    def _get_pending_darwin_actions(self) -> dict:
        """Onay bekleyen Darwin eylem önerileri deposunu güvenli şekilde başlatır/döndürür."""
        store = getattr(self, "_pending_darwin_actions", None)
        if not isinstance(store, dict):
            store = {}
            self._pending_darwin_actions = store
        return store

    @staticmethod
    def _normalize_darwin_steps(raw_steps) -> list:
        if isinstance(raw_steps, list):
            return [str(s).strip() for s in raw_steps if str(s).strip()]
        if isinstance(raw_steps, str):
            return [line.strip() for line in raw_steps.splitlines() if line.strip()]
        return []

    @staticmethod
    def _format_darwin_materials(materials) -> str:
        if not isinstance(materials, list) or not materials:
            return ""
        parts = []
        for m in materials:
            if isinstance(m, dict):
                isim = str(m.get("isim") or m.get("name") or "").strip()
                miktar = str(m.get("miktar") if m.get("miktar") is not None else (m.get("amount") or "")).strip()
                birim = str(m.get("birim") or m.get("unit") or "").strip()
                qty = " ".join(x for x in (miktar, birim) if x)
                if isim and qty:
                    parts.append(f"{isim}: {qty}")
                elif isim:
                    parts.append(isim)
            elif str(m).strip():
                parts.append(str(m).strip())
        return "\n".join(parts)

    def _build_darwin_action_prompt_suffix(self, project_snapshot: dict) -> str:
        """Sistem promptuna mevcut kayıt özetlerini ve darwin_action öneri formatını ekler."""
        snap = project_snapshot if isinstance(project_snapshot, dict) else {}

        lab_lines = []
        for note in (snap.get("lab_defteri") or [])[:40]:
            if not isinstance(note, dict):
                continue
            nid = str(note.get("id") or "").strip()
            tarih = str(note.get("tarih") or "").strip()
            icerik = " ".join(str(note.get("icerik") or "").split())[:80]
            lab_lines.append(f"- id={nid} | tarih={tarih} | icerik={icerik}")

        proc_lines = []
        for proc in (snap.get("prosedur_listesi") or snap.get("procedures") or [])[:40]:
            if not isinstance(proc, dict):
                continue
            pr_id = str(proc.get("id") or "").strip()
            pr_ad = str(proc.get("ad") or "").strip()
            proc_lines.append(f"- id={pr_id} | ad={pr_ad}")

        lab_summary = "\n".join(lab_lines) if lab_lines else "(Henüz lab defteri notu yok)"
        proc_summary = "\n".join(proc_lines) if proc_lines else "(Henüz prosedür yok)"

        return (
            "\n\n=== MEVCUT KAYIT ÖZETLERİ (GÜNCELLEME REFERANSI) ===\n"
            f"Lab Defteri Notları:\n{lab_summary}\n\n"
            f"Prosedürler:\n{proc_summary}\n\n"
            "=== EYLEM ÖNERME KURALLARI ===\n"
            "- Kullanıcı açıkça bir lab defteri notu veya prosedür EKLEMENİ, YAZMANI veya GÜNCELLEMENİ isterse, "
            "normal açıklayıcı yanıtının sonuna aşağıdaki formatta TEK bir blok ekle:\n"
            "```darwin_action\n"
            "{\n"
            '  "action": "create_lab_note" | "update_lab_note" | "create_procedure" | "update_procedure",\n'
            '  "summary": "Kısa Türkçe özet (örn. Lab defterine yeni gözlem notu ekle)",\n'
            '  "target_id": "güncellenecek mevcut kayıt id\'si (varsa)",\n'
            '  "target_name": "güncellenecek prosedür adı veya not tarihi (varsa)",\n'
            '  "data": {\n'
            '    "icerik": "lab defteri için not metni",\n'
            '    "tarih": "isteğe bağlı dd.mm.yyyy HH:MM:SS",\n'
            '    "kimler": "isteğe bağlı yazar adı",\n'
            '    "ad": "prosedür adı",\n'
            '    "adimlar": ["1. adım", "2. adım"],\n'
            '    "malzemeler": [{"isim": "...", "miktar": "...", "birim": "..."}]\n'
            "  }\n"
            "}\n"
            "```\n"
            "- Güncelleme yaparken yukarıdaki listeden doğru target_id ve target_name değerlerini kullan.\n"
            "- Kullanıcı açıkça değişiklik/ekleme/güncelleme istemediyse (ör. sadece soru veya özet istediyse) "
            "kesinlikle `darwin_action` bloğu EKLEME.\n"
            "- Hiçbir zaman kaydı doğrudan yaptığını veya güncellediğini iddia etme; "
            "\"Onayınız için öneri kartı oluşturdum\" şeklinde konuş."
        )

    def _find_lab_note(self, project_data: dict | None, target_id: str, target_name: str):
        if not isinstance(project_data, dict):
            return None
        tid = str(target_id or "").strip()
        tname = str(target_name or "").strip()
        notes = project_data.get("lab_defteri") or []
        if tid:
            for note in notes:
                if isinstance(note, dict) and str(note.get("id") or "").strip() == tid:
                    return note
        if tname:
            for note in notes:
                if not isinstance(note, dict):
                    continue
                if str(note.get("tarih") or "").strip() == tname or str(note.get("id") or "").strip() == tname:
                    return note
        return None

    def _find_procedure(self, project_data: dict | None, target_id: str, target_name: str):
        if not isinstance(project_data, dict):
            return None
        tid = str(target_id or "").strip()
        tname = str(target_name or "").strip().casefold()
        procs = project_data.get("prosedur_listesi") or project_data.get("procedures") or []
        if tid:
            for proc in procs:
                if isinstance(proc, dict) and str(proc.get("id") or "").strip() == tid:
                    return proc
        if tname:
            for proc in procs:
                if isinstance(proc, dict) and str(proc.get("ad") or "").strip().casefold() == tname:
                    return proc
        return None

    def _extract_darwin_actions(self, reply_text: str, project_snapshot, pid: str):
        """Yanıt metnindeki darwin_action JSON bloklarını ayrıştırır, temizler ve onay deposuna alır."""
        import uuid

        raw_reply = str(reply_text or "")
        matches = list(self._DARWIN_ACTION_BLOCK_RE.finditer(raw_reply))
        if not matches:
            return raw_reply, []

        cleaned_reply = self._DARWIN_ACTION_BLOCK_RE.sub("", raw_reply)
        cleaned_reply = re.sub(r"\n{3,}", "\n\n", cleaned_reply).strip()

        pending_store = self._get_pending_darwin_actions()
        frontend_actions = []

        for m in matches:
            block_str = (m.group(1) or "").strip()
            try:
                raw_obj = json.loads(block_str)
            except Exception:
                continue
            if not isinstance(raw_obj, dict):
                continue

            action = str(raw_obj.get("action") or "").strip()
            if action not in self._DARWIN_ALLOWED_ACTIONS:
                continue

            data = raw_obj.get("data")
            if not isinstance(data, dict):
                data = {}

            summary = str(raw_obj.get("summary") or "").strip()
            target_id = str(raw_obj.get("target_id") or "").strip()
            target_name = str(raw_obj.get("target_name") or "").strip()
            before = None
            changes = []
            resolved_target_id = target_id
            resolved_target_name = target_name
            target_label = ""

            if action == "create_lab_note":
                icerik = str(data.get("icerik") or "")
                tarih = str(data.get("tarih") or "").strip()
                kimler = str(data.get("kimler") or "").strip()
                changes.append({"field": "İçerik", "old": "", "new": icerik})
                if tarih:
                    changes.append({"field": "Tarih", "old": "", "new": tarih})
                if kimler:
                    changes.append({"field": "Yazar", "old": "", "new": kimler})
                target_label = "Yeni Lab Defteri Notu"
                if not summary:
                    summary = "Lab defterine yeni not ekle"

            elif action == "update_lab_note":
                existing = self._find_lab_note(project_snapshot, target_id, target_name)
                if not summary:
                    summary = "Lab defteri notunu güncelle"
                if existing is not None:
                    before = copy.deepcopy(existing)
                    resolved_target_id = str(existing.get("id") or "")
                    resolved_target_name = str(existing.get("tarih") or "")
                    target_label = resolved_target_name or resolved_target_id
                    if "icerik" in data:
                        changes.append({
                            "field": "İçerik",
                            "old": str(existing.get("icerik") or ""),
                            "new": str(data.get("icerik") or ""),
                        })
                    if str(data.get("tarih") or "").strip():
                        changes.append({
                            "field": "Tarih",
                            "old": str(existing.get("tarih") or ""),
                            "new": str(data.get("tarih") or "").strip(),
                        })
                    if str(data.get("kimler") or "").strip():
                        changes.append({
                            "field": "Yazar",
                            "old": str(existing.get("kimler") or ""),
                            "new": str(data.get("kimler") or "").strip(),
                        })
                else:
                    summary = f"{summary} (Uyarı: eşleşen mevcut not bulunamadı)"
                    target_label = target_name or target_id or "Eşleşen Not Bulunamadı"
                    changes.append({
                        "field": "Uyarı",
                        "old": "",
                        "new": "Güncellenecek mevcut lab defteri notu bulunamadı; yeni not oluşturulmayacak.",
                    })
                    if "icerik" in data:
                        changes.append({
                            "field": "İçerik",
                            "old": "",
                            "new": str(data.get("icerik") or ""),
                        })

            elif action == "create_procedure":
                ad = str(data.get("ad") or "").strip()
                adimlar = self._normalize_darwin_steps(data.get("adimlar"))
                malzemeler_txt = self._format_darwin_materials(data.get("malzemeler"))
                changes.append({"field": "Ad", "old": "", "new": ad})
                if adimlar:
                    changes.append({"field": "Adımlar", "old": "", "new": "\n".join(adimlar)})
                if malzemeler_txt:
                    changes.append({"field": "Malzemeler", "old": "", "new": malzemeler_txt})
                target_label = ad or "Yeni Prosedür"
                if not summary:
                    summary = "Yeni prosedür oluştur"

            elif action == "update_procedure":
                existing = self._find_procedure(project_snapshot, target_id, target_name)
                if not summary:
                    summary = "Prosedürü güncelle"
                if existing is not None:
                    before = copy.deepcopy(existing)
                    resolved_target_id = str(existing.get("id") or "")
                    resolved_target_name = str(existing.get("ad") or "")
                    target_label = resolved_target_name or resolved_target_id
                    if str(data.get("ad") or "").strip():
                        changes.append({
                            "field": "Ad",
                            "old": str(existing.get("ad") or ""),
                            "new": str(data.get("ad") or "").strip(),
                        })
                    if "adimlar" in data:
                        old_steps = existing.get("adimlar")
                        old_steps_txt = (
                            "\n".join(str(s) for s in old_steps)
                            if isinstance(old_steps, list)
                            else str(existing.get("icerik") or "")
                        )
                        new_steps = self._normalize_darwin_steps(data.get("adimlar"))
                        changes.append({
                            "field": "Adımlar",
                            "old": old_steps_txt,
                            "new": "\n".join(new_steps),
                        })
                    if isinstance(data.get("malzemeler"), list):
                        changes.append({
                            "field": "Malzemeler",
                            "old": self._format_darwin_materials(existing.get("malzemeler")),
                            "new": self._format_darwin_materials(data.get("malzemeler")),
                        })
                else:
                    summary = f"{summary} (Uyarı: eşleşen mevcut prosedür bulunamadı)"
                    target_label = target_name or target_id or "Eşleşen Prosedür Bulunamadı"
                    changes.append({
                        "field": "Uyarı",
                        "old": "",
                        "new": "Güncellenecek mevcut prosedür bulunamadı; yeni prosedür oluşturulmayacak.",
                    })
                    if str(data.get("ad") or "").strip():
                        changes.append({
                            "field": "Ad",
                            "old": "",
                            "new": str(data.get("ad") or "").strip(),
                        })

            action_id = uuid.uuid4().hex
            pending_store[action_id] = {
                "id": action_id,
                "pid": str(pid or ""),
                "action": action,
                "summary": summary,
                "target_id": resolved_target_id,
                "target_name": resolved_target_name,
                "data": data,
                "before": before,
                "changes": changes,
            }
            frontend_actions.append({
                "id": action_id,
                "action": action,
                "summary": summary,
                "target_label": target_label,
                "changes": changes,
            })

        return cleaned_reply, frontend_actions

    @pyqtSlot(str)
    def approve_darwin_action(self, action_id: str):
        """Kullanıcının onayladığı Darwin AI eylem önerisini güvenli şekilde uygular."""
        import datetime

        aid = str(action_id or "").strip()
        entry = self._get_pending_darwin_actions().pop(aid, None)
        if not entry:
            self._ai_emit_json(self.darwinChatEvent, {
                "type": "action_result",
                "action_id": aid,
                "status": "error",
                "ok": False,
                "message": "Onay bekleyen öneri bulunamadı veya zaten işlendi.",
            })
            return

        pid = getattr(self.main_window, "_active_pid", None)
        p = self.main_window.projeler.get(pid) if pid else None
        if not p or str(pid) != str(entry.get("pid") or ""):
            self._ai_emit_json(self.darwinChatEvent, {
                "type": "action_result",
                "action_id": aid,
                "status": "error",
                "ok": False,
                "message": "Aktif proje değiştiği için işlem güvenlik nedeniyle iptal edildi.",
            })
            return

        action = entry.get("action")
        data = entry.get("data") if isinstance(entry.get("data"), dict) else {}
        target_id = str(entry.get("target_id") or "")
        target_name = str(entry.get("target_name") or "")

        try:
            if action == "create_lab_note":
                payload = {"icerik": str(data.get("icerik") or "")}
                if str(data.get("tarih") or "").strip():
                    payload["tarih"] = str(data.get("tarih")).strip()
                if str(data.get("kimler") or "").strip():
                    payload["kimler"] = str(data.get("kimler")).strip()
                res_raw = self.save_lab_defteri_html(json.dumps(payload, ensure_ascii=False))
                res = json.loads(res_raw) if isinstance(res_raw, str) else {}
                ok = bool(res.get("ok"))
                msg = (
                    "Lab defterine yeni not eklendi."
                    if ok
                    else f"Lab defteri notu eklenemedi: {res.get('hata') or 'bilinmeyen hata'}"
                )

            elif action == "update_lab_note":
                existing = self._find_lab_note(p, target_id, target_name)
                if existing is None:
                    self._ai_emit_json(self.darwinChatEvent, {
                        "type": "action_result",
                        "action_id": aid,
                        "status": "approved",
                        "ok": False,
                        "message": "Güncellenecek mevcut lab defteri notu bulunamadı.",
                    })
                    return
                payload = copy.deepcopy(existing)
                if "icerik" in data:
                    payload["icerik"] = str(data.get("icerik") or "")
                if str(data.get("tarih") or "").strip():
                    payload["tarih"] = str(data.get("tarih")).strip()
                if str(data.get("kimler") or "").strip():
                    payload["kimler"] = str(data.get("kimler")).strip()
                res_raw = self.save_lab_defteri_html(json.dumps(payload, ensure_ascii=False))
                res = json.loads(res_raw) if isinstance(res_raw, str) else {}
                ok = bool(res.get("ok"))
                msg = (
                    "Lab defteri notu güncellendi."
                    if ok
                    else f"Lab defteri notu güncellenemedi: {res.get('hata') or 'bilinmeyen hata'}"
                )

            elif action == "create_procedure":
                ad = str(data.get("ad") or "").strip()
                if not ad:
                    self._ai_emit_json(self.darwinChatEvent, {
                        "type": "action_result",
                        "action_id": aid,
                        "status": "approved",
                        "ok": False,
                        "message": "Prosedür adı boş olamaz.",
                    })
                    return
                adimlar = self._normalize_darwin_steps(data.get("adimlar"))
                payload = {
                    "ad": ad,
                    "adimlar": adimlar,
                    "icerik": "\n".join(adimlar),
                    "son_guncelleme": datetime.date.today().isoformat(),
                }
                if isinstance(data.get("malzemeler"), list):
                    payload["malzemeler"] = copy.deepcopy(data.get("malzemeler"))
                self.save_prosedur_html(json.dumps(payload, ensure_ascii=False))
                ok = True
                msg = f"'{ad}' prosedürü oluşturuldu."

            elif action == "update_procedure":
                existing = self._find_procedure(p, target_id, target_name)
                if existing is None:
                    self._ai_emit_json(self.darwinChatEvent, {
                        "type": "action_result",
                        "action_id": aid,
                        "status": "approved",
                        "ok": False,
                        "message": "Güncellenecek mevcut prosedür bulunamadı.",
                    })
                    return
                payload = copy.deepcopy(existing)
                payload["original_ad"] = existing.get("ad")
                if str(data.get("ad") or "").strip():
                    payload["ad"] = str(data.get("ad")).strip()
                if "adimlar" in data:
                    adimlar = self._normalize_darwin_steps(data.get("adimlar"))
                    payload["adimlar"] = adimlar
                    payload["icerik"] = "\n".join(adimlar)
                if isinstance(data.get("malzemeler"), list):
                    payload["malzemeler"] = copy.deepcopy(data.get("malzemeler"))
                payload["son_guncelleme"] = datetime.date.today().isoformat()
                self.save_prosedur_html(json.dumps(payload, ensure_ascii=False))
                ok = True
                msg = f"'{payload.get('ad') or target_name}' prosedürü güncellendi."

            else:
                ok = False
                msg = "Desteklenmeyen işlem türü."

            self._ai_emit_json(self.darwinChatEvent, {
                "type": "action_result",
                "action_id": aid,
                "status": "approved",
                "ok": ok,
                "message": msg,
            })
        except Exception as exc:
            self._ai_emit_json(self.darwinChatEvent, {
                "type": "action_result",
                "action_id": aid,
                "status": "approved",
                "ok": False,
                "message": f"İşlem uygulanırken hata oluştu: {exc}",
            })

    @pyqtSlot(str)
    def reject_darwin_action(self, action_id: str):
        """Kullanıcının reddettiği Darwin AI eylem önerisini hiçbir değişiklik yapmadan iptal eder."""
        aid = str(action_id or "").strip()
        self._get_pending_darwin_actions().pop(aid, None)
        self._ai_emit_json(self.darwinChatEvent, {
            "type": "action_result",
            "action_id": aid,
            "status": "rejected",
            "ok": True,
            "message": "Değişiklik iptal edildi, hiçbir kayıt değiştirilmedi.",
        })

    @pyqtSlot(str)
    def generate_abstract_via_api(self, payload_json: str):
        """Harici LLM API üzerinden aktif proje için akademik özet (.tex) üretir."""
        try:
            payload = json.loads(payload_json or "{}")
            if not isinstance(payload, dict):
                payload = {}
        except Exception:
            payload = {}

        pid = getattr(self.main_window, "_active_pid", None)
        p = self.main_window.projeler.get(pid) if pid else None
        if not p:
            self._ai_emit_json(self.abstractJobEvent, {
                "type": "error",
                "error": "Lütfen önce bir proje seçin.",
            })
            return

        ayarlar = self._ai_get_ayarlar()
        provider = str(payload.get("provider") or ayarlar.get("ai_provider") or "anthropic").strip().lower()
        if provider not in PROVIDER_DEFAULTS:
            provider = "anthropic"
        defaults = PROVIDER_DEFAULTS[provider]
        model = str(payload.get("model") or ayarlar.get("ai_model") or defaults["default_model"]).strip()
        if provider == "custom":
            base_url = str(payload.get("base_url") or ayarlar.get("ai_base_url") or defaults["base_url"]).strip()
        else:
            base_url = str(payload.get("base_url") or defaults["base_url"]).strip()
        raw_input_key = str(payload.get("api_key") or "").strip()
        save_key = bool(payload.get("save_key_to_settings", False))

        if save_key and raw_input_key:
            self.save_ai_settings(json.dumps({
                "provider": provider,
                "model": model,
                "base_url": base_url,
                "api_key": raw_input_key,
            }, ensure_ascii=False))

        api_key = raw_input_key
        if not api_key:
            try:
                api_key = self._key_vault.get_key(provider) or ""
            except Exception:
                api_key = ""

        if not api_key and provider != "custom":
            self._ai_emit_json(self.abstractJobEvent, {
                "type": "error",
                "error": (
                    "API anahtarı bağlı değil. Lütfen geçerli bir API anahtarı girin "
                    "veya Ayarlar > Darwin AI bölümünden kaydedin."
                ),
            })
            return

        approved_file_ids = payload.get("approved_file_ids")
        if not isinstance(approved_file_ids, list):
            approved_file_ids = []
        include_notebook = bool(payload.get("include_notebook", True))
        include_procedures = bool(payload.get("include_procedures", True))
        full_report = bool(payload.get("full_report", False))

        project_snapshot = copy.deepcopy(p)
        self._ai_emit_json(self.abstractJobEvent, {
            "type": "progress",
            "stage": "generating",
            "message": "Onaylı proje verileri derleniyor ve akademik özet üretiliyor...",
        })

        def _worker():
            try:
                guard = ProjectContextGuard(
                    project_snapshot,
                    approved_file_ids,
                    include_notebook=include_notebook,
                    include_procedures=include_procedures,
                )
                project_context = guard.build_project_summary_text()
                approved_meta = guard.list_approved_files()
                approved_names = [f["name"] for f in approved_meta]

                file_chunks = []
                for fmeta in approved_meta:
                    ok, content = guard.read_approved_file(fmeta["id"], max_bytes=40_000)
                    if ok and content.strip():
                        file_chunks.append(f"[KAYNAK: {fmeta['name']}]\n{content.strip()}")
                approved_files_text = "\n\n".join(file_chunks)

                prompt = build_academic_abstract_prompt(project_context, approved_files_text)
                system_prompt = guard.build_darwin_system_prompt(
                    str(project_snapshot.get("ad") or ""),
                    approved_names,
                )

                client = LLMClient(
                    provider=provider,
                    api_key=api_key,
                    model=model,
                    base_url=base_url,
                )
                raw_reply = client.chat(
                    [{"role": "user", "content": prompt}],
                    system_prompt=system_prompt,
                    temperature=0.25,
                    max_tokens=2048,
                    timeout=90.0,
                )
                self._ai_record_usage(provider, getattr(client, "last_usage", {}))
                parsed = parse_abstract_response(raw_reply)
                self._aiWorkerDone.emit("abstract_result", {
                    "pid": pid,
                    "parsed": parsed,
                    "source": f"{provider}/{model}",
                    "approved_names": approved_names,
                    "full_report": full_report,
                })
            except Exception as exc:
                self._aiWorkerDone.emit("abstract_error", {"error": str(exc)})

        threading.Thread(target=_worker, daemon=True).start()

    @staticmethod
    def _darwin_abstract_jobs_dir() -> str:
        jobs_dir = os.path.expanduser("~/.mali/labmate/abstract_jobs")
        os.makedirs(jobs_dir, exist_ok=True)
        try:
            os.chmod(jobs_dir, 0o700)
        except OSError:
            pass
        return jobs_dir

    @staticmethod
    def _atomic_write_job_json(job_path: str, payload: dict) -> None:
        tmp_path = f"{job_path}.tmp.{os.getpid()}"
        with open(tmp_path, "w", encoding="utf-8") as fh:
            json.dump(payload, fh, ensure_ascii=False, indent=2)
            fh.flush()
        os.replace(tmp_path, job_path)

    def _resolve_darwin_model_paths(self) -> tuple:
        """Yerel Darwin GGUF model taraması kaldırıldığı için her zaman ('', '') döndürür."""
        return ("", "")

    @pyqtSlot(str)
    def generate_abstract_via_darwin(self, payload_json: str):
        """Yerel Darwin kaldırıldığı için uyumluluk amaçlı stub; net Türkçe hata olayı yayınlar."""
        self._ai_emit_json(self.abstractJobEvent, {
            "type": "darwin_abstract_error",
            "error": (
                "Yerel Darwin kaldırıldı. Akademik özet üretmek için "
                "API anahtarınızı girin veya MCP bağlantısını kullanın."
            ),
        })

    def _poll_darwin_abstract_jobs(self):
        """Detached Darwin özet worker işlerini yoklar; bitenleri projeye kaydedip bildirir."""
        jobs_dir = os.path.expanduser("~/.mali/labmate/abstract_jobs")
        if not os.path.isdir(jobs_dir):
            if self._darwin_abstract_poll_timer.isActive():
                self._darwin_abstract_poll_timer.stop()
            return

        has_active = False
        try:
            entries = sorted(os.listdir(jobs_dir))
        except OSError:
            entries = []

        for fname in entries:
            if not fname.endswith(".json"):
                continue
            job_path = os.path.join(jobs_dir, fname)
            if not os.path.isfile(job_path):
                continue
            try:
                with open(job_path, "r", encoding="utf-8") as fh:
                    job = json.load(fh)
            except Exception:
                continue
            if not isinstance(job, dict):
                continue

            status = str(job.get("status") or "").strip().lower()
            if status in ("pending", "running"):
                has_active = True
                continue

            if status == "done":
                job_id = str(job.get("job_id") or os.path.splitext(fname)[0])
                pid = str(job.get("pid") or "")
                project_name = str(job.get("project_name") or "Proje")
                parsed = job.get("parsed") if isinstance(job.get("parsed"), dict) else {}
                source = str(job.get("source") or "darwin/local")
                approved_names = list(job.get("approved_names") or [])
                full_report = bool(job.get("full_report", False))

                fin_res = self._ai_finalize_abstract_on_main_thread(
                    pid=pid,
                    parsed=parsed,
                    source=source,
                    approved_names=approved_names,
                    full_report=full_report,
                    auto_open=False,
                )
                job["status"] = "notified"
                job["notified_at"] = time.time()
                try:
                    self._atomic_write_job_json(job_path, job)
                except Exception:
                    pass

                if fin_res:
                    self._ai_emit_json(self.abstractJobEvent, {
                        "type": "darwin_abstract_ready",
                        "job_id": job_id,
                        "project_id": pid,
                        "project_name": project_name,
                        "tex_path": fin_res["tex_path"],
                        "file_name": fin_res["file_name"],
                    })
                continue

            if status == "error":
                job_id = str(job.get("job_id") or os.path.splitext(fname)[0])
                pid = str(job.get("pid") or "")
                project_name = str(job.get("project_name") or "Proje")
                err_msg = str(job.get("error") or "Darwin özet üretimi başarısız oldu.")
                job["status"] = "notified_error"
                job["notified_at"] = time.time()
                try:
                    self._atomic_write_job_json(job_path, job)
                except Exception:
                    pass
                self._ai_emit_json(self.abstractJobEvent, {
                    "type": "darwin_abstract_error",
                    "job_id": job_id,
                    "project_id": pid,
                    "project_name": project_name,
                    "error": err_msg,
                })

        if has_active:
            if not self._darwin_abstract_poll_timer.isActive():
                self._darwin_abstract_poll_timer.start()
        else:
            if self._darwin_abstract_poll_timer.isActive():
                self._darwin_abstract_poll_timer.stop()

    @pyqtSlot(str)
    def open_generated_abstract_latex(self, tex_path: str):
        """Kullanıcı onayı sonrası üretilen güvenli .tex akademik özet dosyasını LaTeX okuyucuda açar."""
        raw_path = str(tex_path or "").strip()
        if not raw_path or "\x00" in raw_path:
            return
        try:
            if os.path.islink(raw_path):
                return
            real_target = os.path.realpath(raw_path)
            if os.path.splitext(real_target)[1].lower() != ".tex":
                return
            if not os.path.isfile(real_target):
                return
            real_uploads = os.path.realpath(UPLOADS_DIR)
            if os.path.commonpath([real_uploads, real_target]) != real_uploads:
                return
            self.open_file_native(real_target)
        except Exception:
            return

    @pyqtSlot(str)
    def start_mcp_abstract_session(self, payload_json: str):
        """Tek seferlik, token korumalı yerel MCP akademik özet oturumu başlatır."""
        try:
            payload = json.loads(payload_json or "{}")
            if not isinstance(payload, dict):
                payload = {}
        except Exception:
            payload = {}

        pid = getattr(self.main_window, "_active_pid", None)
        p = self.main_window.projeler.get(pid) if pid else None
        if not p:
            self._ai_emit_json(self.mcpSessionEvent, {
                "type": "error",
                "error": "Lütfen önce bir proje seçin.",
            })
            return

        # Varsa önceki MCP oturumunu güvenle kapat
        if self._mcp_server is not None:
            try:
                self._mcp_server.stop(reason="stopped", detail="Yeni oturum başlatıldığı için kapatıldı.")
            except Exception:
                pass
            self._mcp_server = None
        self._ai_cleanup_claude_temp_config_if_needed()

        approved_file_ids = payload.get("approved_file_ids")
        if not isinstance(approved_file_ids, list):
            approved_file_ids = []
        include_notebook = bool(payload.get("include_notebook", True))
        include_procedures = bool(payload.get("include_procedures", True))
        full_report = bool(payload.get("full_report", False))
        try:
            ttl_seconds = max(60, min(3600, int(payload.get("ttl_seconds", 900))))
        except Exception:
            ttl_seconds = 900

        guard = ProjectContextGuard(
            copy.deepcopy(p),
            approved_file_ids,
            include_notebook=include_notebook,
            include_procedures=include_procedures,
        )
        approved_names = [f["name"] for f in guard.list_approved_files()]
        self._mcp_session_meta = {
            "pid": pid,
            "approved_names": approved_names,
            "full_report": full_report,
        }

        def _on_submitted(sub_data: dict):
            self._aiWorkerDone.emit("mcp_submitted", {
                "pid": pid,
                "data": sub_data,
                "approved_names": approved_names,
                "full_report": full_report,
            })

        def _on_status(status: str, detail: str = ""):
            self._aiWorkerDone.emit("mcp_status", {
                "status": status,
                "detail": detail,
            })

        try:
            server = EphemeralMCPServer(
                context_guard=guard,
                on_abstract_submitted=_on_submitted,
                on_status_change=_on_status,
                ttl_seconds=ttl_seconds,
            )
            info = server.start()
            self._mcp_server = server

            configs = server.build_client_configs(
                sys.executable,
                self._ai_mcp_bridge_script_path(),
            )
            claude_cfg_path = find_claude_desktop_config_path()

            event_payload = {
                "type": "started",
                "project_id": str(pid),
                "project_name": str(p.get("ad") or ""),
                "approved_files": approved_names,
                "claude_config_available": bool(claude_cfg_path),
                "claude_config_path": claude_cfg_path or "",
            }
            event_payload.update(info)
            event_payload.update(configs)
            self._ai_emit_json(self.mcpSessionEvent, event_payload)
        except Exception as exc:
            self._mcp_server = None
            self._ai_emit_json(self.mcpSessionEvent, {
                "type": "error",
                "error": f"MCP oturumu başlatılamadı: {exc}",
            })

    @pyqtSlot()
    def stop_mcp_abstract_session(self):
        """Aktif tek seferlik MCP oturumunu durdurur ve geçici Claude config kaydını temizler."""
        if self._mcp_server is not None:
            try:
                self._mcp_server.stop(reason="stopped", detail="MCP oturumu kullanıcı tarafından kapatıldı.")
            except Exception:
                pass
            self._mcp_server = None
        self._ai_cleanup_claude_temp_config_if_needed()
        self._ai_emit_json(self.mcpSessionEvent, {
            "type": "status",
            "status": "stopped",
            "detail": "MCP oturumu kapatıldı.",
        })

    @pyqtSlot()
    def install_claude_mcp_temp_config(self):
        """Aktif MCP oturumu için Claude Desktop geçici yapılandırma girdisini kurar."""
        if self._mcp_server is None or not self._mcp_server.is_running:
            self._ai_emit_json(self.mcpSessionEvent, {
                "type": "claude_config",
                "ok": False,
                "installed": False,
                "message": "Önce bir MCP oturumu başlatmalısınız.",
                "path": "",
            })
            return

        cfg_path = find_claude_desktop_config_path()
        if not cfg_path:
            self._ai_emit_json(self.mcpSessionEvent, {
                "type": "claude_config",
                "ok": False,
                "installed": False,
                "message": "Bu işletim sisteminde Claude Desktop yapılandırma yolu çözümlenemedi.",
                "path": "",
            })
            return

        configs = self._mcp_server.build_client_configs(
            sys.executable,
            self._ai_mcp_bridge_script_path(),
        )
        ok, msg = install_claude_temp_config(cfg_path, configs["claude_stdio_entry"])
        if ok:
            self._mcp_claude_temp_installed = True
        self._ai_emit_json(self.mcpSessionEvent, {
            "type": "claude_config",
            "ok": ok,
            "installed": self._mcp_claude_temp_installed,
            "message": msg,
            "path": cfg_path,
        })

    @pyqtSlot()
    def remove_claude_mcp_temp_config(self):
        """Claude Desktop yapılandırmasından geçici LabMate MCP girdisini kaldırır."""
        cfg_path = find_claude_desktop_config_path() or ""
        ok, msg = remove_claude_temp_config(cfg_path)
        if ok:
            self._mcp_claude_temp_installed = False
        self._ai_emit_json(self.mcpSessionEvent, {
            "type": "claude_config",
            "ok": ok,
            "installed": self._mcp_claude_temp_installed,
            "message": msg,
            "path": cfg_path,
        })
