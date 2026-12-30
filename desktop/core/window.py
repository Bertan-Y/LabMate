# -*- coding: utf-8 -*-
"""LabMate — ana pencere (core.window)."""
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})

from core import theme as _theme
from core.theme import get_style, set_theme
from core.ui_kit import AnimatedStackedWidget, ProjectCard, make_btn
from core.dialogs_common import BaseDialog, ModernInputDialog, ModernMessageBox
from core.drive import (
    DriveManager, PendingSyncQueue,
    merge_project_data, newest_local_project_mtime, needs_pull, parse_drive_time,
    pid_from_project_json_name, dizin_girdisi_olustur, dizin_girdisi_ekle,
    DIZIN_MINE_ADI,
)
from core.audio import AudioRecorder, WhisperManager
from core.sync import BackgroundSyncManager
from core.rag_thread import RAGIndexerThread
from core.revisions import LocalRevisionManager
from core.dialogs_project import YeniProjeDialog
from core.uyeler import string_to_uyeler, uyeyi_ekle
from core.boot import FilteredWebEnginePage

_GPU_WAKEUP = {"okuma": -1, "yazma": -1, "onceki": -1, "notifier": None, "kuruldu": False}


def gpu_wakeup_kaldir():
    """set_wakeup_fd ve QSocketNotifier'ı geri alır (temiz çıkış / hata yolu)."""
    if not _GPU_WAKEUP["kuruldu"]:
        return
    _GPU_WAKEUP["kuruldu"] = False
    _notifier = _GPU_WAKEUP.get("notifier")
    if _notifier is not None:
        _GPU_WAKEUP["notifier"] = None
        try:
            _notifier.setEnabled(False)
        except Exception:
            pass
        try:
            _notifier.deleteLater()
        except Exception:
            pass
    try:
        import signal as _signal
        _onceki = _GPU_WAKEUP.get("onceki", -1)
        _signal.set_wakeup_fd(_onceki if isinstance(_onceki, int) and _onceki >= 0 else -1)
    except Exception:
        pass
    for _anahtar in ("okuma", "yazma"):
        _fd = _GPU_WAKEUP.get(_anahtar, -1)
        if isinstance(_fd, int) and _fd >= 0:
            try:
                os.close(_fd)
            except OSError:
                pass
            _GPU_WAKEUP[_anahtar] = -1


def _gpu_sinyal_yakala(*_args):
    """QSocketNotifier slot: pipe'ı boşaltır ve ortak kapanış yolunu çalıştırır."""
    import signal as _signal

    _izinli = {
        int(n) for n in (
            getattr(_signal, "SIGTERM", -1),
            getattr(_signal, "SIGHUP", -1),
            getattr(_signal, "SIGINT", -1),
        ) if isinstance(n, int) and n > 0
    }
    _adayan = []
    _fd = _GPU_WAKEUP.get("okuma", -1)
    if isinstance(_fd, int) and _fd >= 0:
        try:
            while True:
                _veri = os.read(_fd, 4096)
                if not _veri:
                    break
                _adayan.extend(_veri)
        except (BlockingIOError, InterruptedError, OSError):
            pass
    if not _adayan:
        return
    for _ham in _adayan:
        try:
            _signum = int(_ham)
        except (TypeError, ValueError):
            continue
        if _signum in _izinli:
            gpu_sinyal_kapan(_signum)
            return


def gpu_wakeup_kur(sahip=None):
    """POSIX sinyal → pipe → QSocketNotifier köprüsü; hiçbir hatada açılışı engellemez."""
    if IS_WINDOWS or _GPU_WAKEUP["kuruldu"]:
        return
    _GPU_WAKEUP["kuruldu"] = True
    _okuma = _yazma = -1
    try:
        import signal as _signal

        _okuma, _yazma = os.pipe()
        try:
            os.set_blocking(_okuma, False)
            os.set_blocking(_yazma, False)
        except (OSError, AttributeError):
            pass
        _GPU_WAKEUP["okuma"], _GPU_WAKEUP["yazma"] = _okuma, _yazma
        _GPU_WAKEUP["onceki"] = _signal.set_wakeup_fd(_yazma)
    except Exception:
        _GPU_WAKEUP["okuma"], _GPU_WAKEUP["yazma"] = _okuma, _yazma
        gpu_wakeup_kaldir()
        return
    try:
        from PyQt5.QtCore import QSocketNotifier

        _kok = QApplication.instance() or sahip
        _notifier = QSocketNotifier(_okuma, QSocketNotifier.Read, _kok)
        _notifier.activated.connect(_gpu_sinyal_yakala)
        _GPU_WAKEUP["notifier"] = _notifier
    except Exception:
        gpu_wakeup_kaldir()


class LabMateWindow(QMainWindow, ShareMixin):
    # OPT-5: Proje listesi yukleme sinyali — arka plan thread'inden UI'ya
    _projeler_yuklendi = pyqtSignal(dict)
    # MALI fast-path: arkaplan thread'den ana thread'e güvenli köprü
    mali_result_ready = pyqtSignal(str)
    _proje_update_requested = pyqtSignal(dict)
    _join_project_ready = pyqtSignal(dict)
    # Debounced proje JSON push icin thread → ana thread koprusu
    # (QTimer her zaman sahip oldugu ana thread'de baslatilir)
    _json_push_requested = pyqtSignal(str)
    # drive_projeleri_cek re-entrancy kilidi — SINIF düzeyinde: __init__
    # tamamlanmadan koşan açılış thread'i de aynı kilidi görür.
    _drive_cek_kilit = threading.Lock()

    def __init__(self):
        super().__init__()
        self.setWindowTitle(f"LabMate {APP_VERSION}"); self.resize(1320, 840); self.setMinimumSize(920, 620)
        self._drive_email_cache = "-"
        self.ayarlar   = ayarlari_yukle()
        self.projeler  = {}          # Basta bos — arka planda doldurulur
        self.log_gecmisi   = []
        self.log_dialog_ref = None
        self.drive      = DriveManager(self.log_ekle)
        self.whisper_mgr = WhisperManager(self.log_ekle)
        
        # Zero-Trust & Audit Layer
        self.keyring_mgr = LocalKeyringManager()
        # PMK şimdilik app state'inde yoksa None, projeye özgü alınacak
        self.audit_logger = AuditTrailLogger(PROJECTS_DIR, pmk=None) 
        
        self.active_bg  = []; self.active_uploads = []; self._upload_lock = threading.Lock()
        self._kart_map = {}; self._active_pid = None; self._detay = None
        self._panel_cache = {}
        self._sync_timer = None  # Drive sync debounce timer
        self._sync_in_progress = False  # Drive sync guard
        # ── Debounced proje JSON push (Ana Boşluk #1) ──
        # Proje degisince (gorev vs.) yalnizca proje JSON'u hafif yolla
        # Drive'a itilir; dosya upload'i bu yolda YOKTUR.
        self._push_json_pids = set()      # "son istek" kuyrugu (proje id)
        self._push_in_progress = False    # tek worker korumasi (coalesce)
        self._push_json_timer = QTimer(self)
        self._push_json_timer.setSingleShot(True)
        self._push_json_timer.timeout.connect(self._run_project_json_push)
        self._json_push_requested.connect(self._debounce_project_json_push)
        self.pending_sync_queue = PendingSyncQueue()
        self.file_watcher = QFileSystemWatcher(self)
        self.file_watcher.fileChanged.connect(self._on_watched_file_changed)
        self._last_sync_times = {} # Debounce için dosya bazlı zaman takibi
        self.active_locks = {}  # Drive dosya kilitleri: {"~dosya.lock": {"user": "...", "timestamp": ...}}

        # --- I/O Engine & Debounce Variables ---
        self._pending_saves = set()
        
        self._local_save_timer = QTimer(self)
        self._local_save_timer.setSingleShot(True)
        self._local_save_timer.timeout.connect(self._flush_local_saves)
        
        self._io_lock = threading.Lock()

        # Share signals
        self.share_signals = ShareSignals()
        self.share_signals.update_requested.connect(self._proje_guncelle_sync)
        self.share_signals.join_ready.connect(self._apply_joined_shared_project)
        self._proje_update_requested.connect(self._proje_guncelle_sync)
        self._join_project_ready.connect(self._apply_joined_shared_project)

        self.bg_sync_manager = BackgroundSyncManager(self)
        self.bg_sync_manager.sync_completed_signal.connect(self._proje_guncelle_sync)
        self.bg_sync_manager.start()

        # Yerel Darwin motoru kaldırıldı — API anahtarı tabanlı Darwin kullanılacak.
        self.labmate_engine = None
        self.labmate_panel = AssistantChatPanel(theme="dark" if self.ayarlar.get("tema") == "dark" else "light")
        self.labmate_panel.send_query.connect(self.on_labmate_query)
        self.labmate_panel.chat_action_requested.connect(self._handle_chat_action)
        # Darwin v2.4: Manual attachment (+) is handled via chat_action_requested("select_file_manual")
        # which routes through _handle_chat_action → _proje_dosya_sec(auto_send=False)
        self.labmate_panel.cancel_requested.connect(self._cancel_worker)
        self.labmate_worker = None
        self.active_labmate_file = None # Persistent context variable
        self.labmate_history = [] # For contextual memory
        self._chat_is_recording = False
        self._chat_frames = []

        self.setStyleSheet(get_style())

        # ── Kademeli donanım hızlandırma katmanı (import.py GPU katmanı) ──
        # Marker, WebEngine yüklenmeden (QTimer.singleShot(100) tetiklenmeden)
        # önce yazılır; temiz çıkış aboutToQuit ile silinir. auto modda önceki
        # oturum çökmüşse GPU_FALLBACK=True olur ve oturum sessizce kararlı
        # moda (kapalı) düşer.
        try:
            gpu_marker_yaz()
            gpu_sinyal_kur()
            gpu_wakeup_kur(self)
            _app = QApplication.instance()
            if _app is not None:
                _app.aboutToQuit.connect(gpu_temiz_cikis)
                _app.aboutToQuit.connect(gpu_wakeup_kaldir)
            if GPU_FALLBACK:
                QTimer.singleShot(2000, self._gpu_fallback_bildir)
        except Exception:
            pass

        self._build_ui()

        # System Tray Icon for Notifications
        from PyQt5.QtWidgets import QSystemTrayIcon
        from PyQt5.QtGui import QIcon
        self.tray_icon = QSystemTrayIcon(self)
        try:
            icon_path = os.path.join(APP_PATH, "assets", "labmate_icon.png")
            if os.path.exists(icon_path):
                self.tray_icon.setIcon(QIcon(icon_path))
            else:
                self.tray_icon.setIcon(self.style().standardIcon(QStyle.SP_ComputerIcon))
            self.tray_icon.activated.connect(self._on_tray_activated)
            self.tray_icon.show()
        except Exception: pass

        # OPT-5: UI actıktan sonra projeleri arka planda yukle
        self._projeler_yuklendi.connect(self._on_projeler_yuklendi)
        self.mali_result_ready.connect(self._on_mali_result)
        threading.Thread(target=self._projeler_bg_yukle, daemon=True).start()

        self._remind_timer = QTimer(self)
        self._remind_timer.timeout.connect(self._check_reminders)
        self._remind_timer.start(60_000)

        self._eviction_timer = QTimer(self)
        self._eviction_timer.timeout.connect(self._run_eviction_loop)
        self._eviction_timer.start(3600_000)  # Her saat başı çalışır

        self._env_pull_timer = QTimer(self)
        self._env_pull_timer.timeout.connect(
            lambda: getattr(self, "web_backend", None) and self.web_backend.envanter_arka_plan_cek()
        )
        self._env_pull_timer.start(60_000)

        # ── Periyodik proje JSON pull (Ana Boşluk #2) ──
        # Uyeler proje acilisinda degil, periyodik olarak da guncellenir;
        # her tikte aktif proje + en fazla 2 paylasimli proje (round-robin).
        self._pull_busy = False
        self._pull_round_robin = 0
        self._kesif_sayaci = 0
        self._project_pull_timer = QTimer(self)
        self._project_pull_timer.timeout.connect(self._tick_project_json_pull)
        self._project_pull_timer.start(60_000)

        _secure_token_perms()   # token.json/credentials.json → 600 izni (Linux/Mac)
        if self.ayarlar.get("drive_api_aktif"):
            def _startup_login():
                result = self.drive.giris_yap()
                if result:
                    self.log_ekle("Drive bağlantısı başarılı!")
                    import time as _t; _t.sleep(3)
                else:
                    self.log_ekle("Drive bağlantısı başarısız oldu.")
                    return
                # Dashboard'ı güncelle — TÜM UI İŞLEMLERİ UI thread'inde
                # (QTimer.singleShot worker thread'den hiç çalışmaz; ana thread'e
                #  invokeMethod ile kuyruklanır — bkz. _drive_ui_guncelle)
                # web_view hazır olana kadar bekle (maks 10 sn), sonra UI thread'inde güncelle
                import time
                for _ in range(10):
                    time.sleep(1)
                    if hasattr(self, 'web_view') and self.web_view:
                        try:
                            QMetaObject.invokeMethod(
                                self, "_drive_ui_guncelle", Qt.QueuedConnection
                            )
                        except Exception:
                            pass
                        break
            threading.Thread(target=_startup_login, daemon=True).start()

    @pyqtSlot()
    def _drive_ui_guncelle(self):
        """Drive girişi sonrası dashboard/JS güncellemesi — YALNIZ ana thread'de.

        web_view.runJavaScript ve _send_dashboard_data ana thread'de çalışmalıdır;
        worker thread'den invokeMethod(..., Qt.QueuedConnection) ile çağrılır.
        """
        try:
            if hasattr(self, 'web_backend') and self.web_backend:
                self.web_backend._send_dashboard_data(self._active_pid)
        except Exception:
            pass
        try:
            if hasattr(self, 'web_view') and self.web_view:
                self.web_view.page().runJavaScript(
                    "if(typeof updateDriveStatus === 'function') updateDriveStatus(true);"
                )
        except Exception:
            pass

    def _projeler_bg_yukle(self):
        """Arka plan thread'i: projeleri diskten okur, sinyal ile UI'ya iletir."""
        projeler = yerel_projeleri_yukle()
        self._projeler_yuklendi.emit(projeler)

        # Drive'dan projeleri kontrol et ve güncelle — çekme mantığı yeniden
        # kullanılabilir drive_projeleri_cek() metoduna taşındı (aynı davranış:
        # 15 sn folder_id bekleme, pull scope, merge, yerel kayıt, emit,
        # dashboard yenileme, envanter eşitleme tetiği).
        if self.ayarlar.get("drive_api_aktif"):
            self.drive_projeleri_cek()
        else:
            def _env_offline_baslat():
                import time as _t
                for _ in range(20):
                    if getattr(self, "web_backend", None):
                        break
                    _t.sleep(0.5)
                be = getattr(self, "web_backend", None)
                if be is None:
                    return
                try:
                    # QTimer worker thread'den tetiklenmez; ana thread'e taşı
                    QMetaObject.invokeMethod(be, "esitle_envanter", Qt.QueuedConnection)
                except Exception:
                    pass
            threading.Thread(target=_env_offline_baslat, daemon=True).start()

        # ── Pending sync'leri devam ettir ──
        def _resume_pending_syncs():
            """Uygulama acildiginda, daha once yarim kalmis senkronizasyonlari devam ettir."""
            import time
            # Drive baglantisinin kurulmasini bekle
            for _ in range(20):
                if getattr(self.drive, "folder_id", None):
                    break
                time.sleep(1)

            if not getattr(self.drive, "folder_id", None):
                return
            if not getattr(self.drive, "service", None):
                return

            pending = self.pending_sync_queue.get_all()
            for entry in pending:
                pid = entry.get("project_id")
                action = entry.get("action")
                retry_count = entry.get("retry_count", 0)

                # Cok fazla retry olduysa atla (maksimum 10 deneme)
                if retry_count >= 10:
                    self.log_ekle(f"[Sync] Maksimum deneme asildi, atlandisi: {pid}")
                    self.pending_sync_queue.remove(pid, action)
                    continue

                if action == "sync_files" and pid in self.projeler:
                    self.log_ekle(f"[Sync] Yarim kalan senkronizasyon devam ettiriliyor: {pid}")
                    self.pending_sync_queue.increment_retry(pid, action)
                    p = self.projeler[pid]
                    def _do_sync(proj=p):
                        try:
                            with self.drive._api_lock:
                                self._sync_project_files_and_json(proj)
                        except Exception as e:
                            self.log_ekle(f"[Sync] Devam senkronizasyon hatasi: {e}")
                    import threading
                    threading.Thread(target=_do_sync, daemon=True).start()

        threading.Thread(target=_resume_pending_syncs, daemon=True).start()

    # ── Drive proje çekme (yeniden kullanılabilir) ──────────────────────────
    def drive_projeleri_cek(self):
        """Drive'dan proje JSON'larını çeker — thread-safe ve tekrar çağrılabilir.

        Çağrı yerleri:
          * açılışta ``_projeler_bg_yukle`` (eski iç içe ``_sync_all`` kapanışı)
          * UI'dan ``WebBackend.drive_login`` sonrası — yeni makinede yerel
            proje listesi boş olduğundan girişten hemen sonra çekilmelidir.

        Pull kapsamı (4 kaynak):
          1. kullanıcının kendi ``folder_id`` kökü,
          2. yerelde bilinen projelerin ``shared_drive_folder_id``'leri,
          3. ``sharedWithMe`` LM_Project_*.json (başkasının paylaşımları),
          4. ``LabMate_Mine.json`` e-posta dizini (önceki makinedeki katılımlar).

        Davranış korunur: 15 sn ``folder_id`` bekleme → pull →
        ``merge_project_data`` → ``proje_yerel_kaydet`` → ``_projeler_yuklendi``
        emit → dashboard yenileme → envanter eşitleme tetiği.

        Returns:
            bool: işçi thread başlatıldıysa ``True``; Drive kapalıysa ya da
            zaten çalışıyorsa ``False`` (re-entrancy yok — kilit ikinci
            çağrıya verilmez, dolayısıyla kilitlenme/çift çekme olmaz).
        """
        if not self.ayarlar.get("drive_api_aktif"):
            return False
        if not getattr(self, "drive", None):
            return False
        kilit = self._drive_cek_kilit
        if not kilit.acquire(blocking=False):
            return False  # zaten çalışıyor → bu çağrı atlanır

        def _isci():
            try:
                self._drive_cek_is()
            except Exception as e:
                self.log_ekle(f"Drive proje çekme beklenmeyen hata: {e}")
            finally:
                kilit.release()

        threading.Thread(target=_isci, daemon=True).start()
        return True

    def _drive_cek_is(self):
        """``drive_projeleri_cek`` işçi gövdesi (arka plan thread'i, kilidi alınmış).

        Eskiden ``_projeler_bg_yukle`` içindeki ``_sync_all`` kapanışıydı;
        kapsam dört kaynağa genişletildi, geri kalan davranış aynen korundu.
        """
        import time

        # 1) Drive bağlanana kadar bekle (açılışta login ayrı thread'dedir)
        for _ in range(15):
            if getattr(self.drive, "folder_id", None):
                break
            time.sleep(1)

        if not getattr(self.drive, "folder_id", None):
            return
        if not getattr(self.drive, "service", None):
            return

        mine_dizin = None       # LabMate_Mine.json içeriği (None = okunamadı)
        dizin_degisti = False   # pull sonrası ad/drive_id düzeltmesi var mı

        try:
            with self.drive._api_lock:
                # ── Faz 5.5 madde 1: PULL KAPSAMI ──────────────────────────
                # Kaynak 1: kullanıcının KENDİ folder_id kökü
                targets = []  # (folder_id, file_meta)
                for meta in self.drive.scan_project_jsons(self.drive.folder_id):
                    targets.append((self.drive.folder_id, meta))

                scanned_folders = {self.drive.folder_id}
                alt_klasorler = self.drive.list_subfolders(self.drive.folder_id)
                if not isinstance(alt_klasorler, list):
                    alt_klasorler = []
                for alt in alt_klasorler:
                    alt_id = alt.get("id") if isinstance(alt, dict) else None
                    if not alt_id or alt_id in scanned_folders:
                        continue
                    scanned_folders.add(alt_id)
                    for meta in self.drive.scan_project_jsons(alt_id):
                        targets.append((alt_id, meta))

                # Kaynak 2: yereldeki projelerin paylaşılan klasörleri
                local_projects = dict(self.projeler) if self.projeler else yerel_projeleri_yukle()
                for _pid, _p in local_projects.items():
                    sfid = _p.get("shared_drive_folder_id")
                    if sfid and sfid not in scanned_folders:
                        scanned_folders.add(sfid)
                        for meta in self.drive.scan_project_jsons(sfid):
                            targets.append((sfid, meta))

                # Kaynak 3: sharedWithMe keşfi — yeni makinede yerel liste
                # boştur; yalnızca 1-2. kaynaklarla paylaşılan projeler hiç
                # bulunamazdı.
                try:
                    paylasilan = self.drive.scan_shared_with_me_project_jsons()
                except Exception as e:
                    paylasilan = []
                    self.log_ekle(f"sharedWithMe tarama hatasi: {e}")
                if isinstance(paylasilan, list):
                    for meta in paylasilan:
                        if isinstance(meta, dict):
                            targets.append((None, meta))

                seen_ids = set()
                seen_pids = set()   # aynı pid iki farklı dosyada olabiliyor
                degisiklik = False
                for _folder, f_meta in targets:
                    f_id = f_meta.get("id")
                    if not f_id or f_id in seen_ids:
                        continue
                    seen_ids.add(f_id)
                    fn = f_meta.get("name", "")
                    cloud_dt = parse_drive_time(f_meta.get("modifiedTime"))
                    if cloud_dt is None:
                        continue
                    # id'yi dosya adindan yokla (LM_Project_{pid}.json)
                    pid_from_name = pid_from_project_json_name(fn)
                    if not pid_from_name or pid_from_name in seen_pids:
                        continue

                    local_mt = newest_local_project_mtime(pid_from_name, PROJECTS_DIR)
                    if not needs_pull(local_mt, cloud_dt):
                        # yerel dosya güncel olsa bile pid'yi "bilinen" say
                        seen_pids.add(pid_from_name)
                        continue

                    content = self.drive.download_json_by_file_id(f_id)
                    if not isinstance(content, dict):
                        self.log_ekle(f"Drive proje indirme hatasi: {fn}")
                        continue
                    content["drive_id"] = f_id
                    proj_id = content.get("id") or pid_from_name
                    content["id"] = proj_id

                    local_p = self.projeler.get(proj_id) or local_projects.get(proj_id) or {}
                    yerel_sf = local_p.get("shared_drive_folder_id") if isinstance(local_p, dict) else None
                    if (_folder and _folder != self.drive.folder_id
                            and not content.get("shared_drive_folder_id")
                            and not yerel_sf):
                        content["shared_drive_folder_id"] = _folder

                    # PULL: remote skalalar kazanir, local dosya girdileri korunur
                    merged = merge_project_data(content, local_p)
                    try:
                        # proje_yerel_kaydet .enc/.json yarisini da yonetir
                        # (eski .enc'yi siler / PMK ile .enc yazar)
                        proje_yerel_kaydet(merged)
                    except Exception as e:
                        self.log_ekle(f"Drive yerel kayit hatasi ({fn}): {e}")
                        continue

                    if proj_id in self.projeler:
                        self.projeler[proj_id].update(merged)
                    else:
                        self.projeler[proj_id] = merged
                    seen_pids.add(proj_id)
                    degisiklik = True
                    self.log_ekle(f"Drive'dan proje güncellendi: {fn}")

                # ── Kaynak 4: e-posta dizini (LabMate_Mine.json) ────────────
                # Kendi kökündeki dizin, önceki makinede katılınan/oluşturulan
                # projelerin indeksidir; yerelde OLMAYAN pid'ler drive_id
                # üzerinden indirilir (izin yoksa sessizce atlanır + log).
                try:
                    okunan_dizin = self.drive.dizin_oku()
                except Exception as e:
                    okunan_dizin = None
                    self.log_ekle(f"Proje dizini okuma hatasi: {e}")
                if isinstance(okunan_dizin, dict):
                    mine_dizin = okunan_dizin
                    for girdi in (okunan_dizin.get("projeler") or []):
                        if not isinstance(girdi, dict):
                            continue
                        g_pid = str(girdi.get("pid") or "").strip()
                        if not g_pid or g_pid in seen_pids or g_pid in local_projects:
                            continue  # yerelde varsa tarama kaynakları zaten çekti
                        g_did = str(girdi.get("drive_id") or "").strip()
                        if not g_did:
                            self.log_ekle(f"Dizinde drive_id olmayan kayit atlandi: {g_pid}")
                            continue
                        content = self.drive.download_json_by_file_id(g_did)
                        if not isinstance(content, dict):
                            # izin yok / dosya taşınmış → katılım engellenmez
                            self.log_ekle(f"Dizin kaydi indirilemedi (izin yok?): {g_pid}")
                            continue
                        content["drive_id"] = g_did
                        proj_id = content.get("id") or g_pid
                        content["id"] = proj_id
                        merged = merge_project_data(content, self.projeler.get(proj_id) or {})
                        try:
                            proje_yerel_kaydet(merged)
                        except Exception as e:
                            self.log_ekle(f"Dizin kaydi yerel kayit hatasi ({g_pid}): {e}")
                            continue
                        if proj_id in self.projeler:
                            self.projeler[proj_id].update(merged)
                        else:
                            self.projeler[proj_id] = merged
                        seen_pids.add(proj_id)
                        degisiklik = True
                        self.log_ekle(f"Drive'dan proje indirildi (dizin): {merged.get('ad', proj_id)}")

                # ── Dizin senkronu: ad/drive_id değişen kayıtları geri yaz ──
                if mine_dizin is not None:
                    for girdi in list(mine_dizin.get("projeler") or []):
                        if not isinstance(girdi, dict):
                            continue
                        p = self.projeler.get(str(girdi.get("pid") or ""))
                        if not isinstance(p, dict):
                            continue
                        yeni_girdi = dizin_girdisi_olustur(p, rol=str(girdi.get("rol") or ""))
                        if not yeni_girdi:
                            continue
                        mine_dizin, deg = dizin_girdisi_ekle(mine_dizin, yeni_girdi)
                        if deg:
                            dizin_degisti = True

                if degisiklik:
                    # pull sonrası: kartlar + dashboard yenilenir
                    # (_on_projeler_yuklendi → _refresh_cards → _send_dashboard_data)
                    self._projeler_yuklendi.emit(self.projeler)
                    if getattr(self, "web_backend", None):
                        try:
                            # QTimer tek thread'den çalışmaz → ana thread'e taşı
                            _pid_act = self._active_pid
                            QMetaObject.invokeMethod(
                                self.web_backend, "_dashboard_gonder",
                                Qt.QueuedConnection, Q_ARG(str, str(_pid_act or "")),
                            )
                        except Exception:
                            pass
        except Exception as e:
            err_str = str(e)
            if "SSL" in err_str or "ssl" in err_str.lower():
                self.log_ekle("Drive ağ hatası (SSL): Bağlantı doğrulanamadı. İnternet/proxy ayarlarınızı kontrol edin.")
            else:
                self.log_ekle(f"Drive toplu proje senkronizasyon hatası: {e}")

        # ── Dizin geri yazımı: OKU-BİRLEŞTİR-YAZ tek kilit altında (P1-1) ──
        # Eski davranış, yukarıda uzaktan okunan `mine_dizin` snapshot'ını
        # doğrudan geri yazıyordu: kilitsiz oku-yaz arasında başka bir yazar
        # (eşzamanlı paylaşım/katılım worker'ı ya da başka bir makine) kayıt
        # eklerse, o kaydın ÜSTÜNE yazıp kaybediliyordu (lost update).
        # Artık `_api_lock → _dizin_kilit` sırasıyla alınıp UZAK dizin
        # yeniden okunur, bizim güncellenmiş kayıtlarımız taze içeriğin
        # üzerine birleştirilir ve fark yoksa hiç yazılmaz.
        #   KİLİT SIRASI zorunlu (bkz. core/drive.py `_dizin_kilit` tanımı):
        #   _dizin_kilit her zaman _api_lock İÇİNDE alınır.
        if dizin_degisti and isinstance(mine_dizin, dict):
            try:
                yazma_denendi = False
                yazildi = False
                with self.drive._api_lock:
                    # kilit bekleme de sınırlı (DIZIN_KILIT_BEKLEME) — P0-1
                    with self.drive._dizin_kilidi(DIZIN_MINE_ADI) as alindi:
                        if not alindi:
                            self.log_ekle(
                                "Proje dizini kilit zaman aşımı, geri yazım atlandı."
                            )
                        else:
                            uzak = self.drive.dizin_oku()
                            if not isinstance(uzak, dict):
                                self.log_ekle(
                                    "Proje dizini okunamadı, geri yazım atlandı."
                                )
                            else:
                                birlesik, fark = uzak, False
                                for girdi in (mine_dizin.get("projeler") or []):
                                    if not isinstance(girdi, dict):
                                        continue
                                    birlesik, deg = dizin_girdisi_ekle(birlesik, girdi)
                                    fark = fark or deg
                                if fark:
                                    yazma_denendi = True
                                    yazildi = bool(self.drive.dizin_yaz(birlesik))
                if yazma_denendi and not yazildi:
                    self.log_ekle("Proje dizini (LabMate_Mine.json) yazılamadı.")
            except Exception as e:
                self.log_ekle(f"Proje dizini yazma hatasi: {e}")

        # ── Envanter eşitleme tetiği (davranış korunur) ──
        try:
            for _ in range(20):
                if getattr(self, "web_backend", None):
                    break
                import time as _t2
                _t2.sleep(0.5)
            be2 = getattr(self, "web_backend", None)
            if be2 is not None:
                # QTimer.singleShot(0, ...) worker thread'den hiç çalışmaz;
                # slot ana thread'e invokeMethod ile taşınır.
                QMetaObject.invokeMethod(be2, "esitle_envanter", Qt.QueuedConnection)
        except Exception:
            pass

    def _on_tray_activated(self, reason):
        from PyQt5.QtWidgets import QSystemTrayIcon
        if reason == QSystemTrayIcon.MessageClicked or reason == QSystemTrayIcon.Trigger:
            self.showNormal()
            self.activateWindow()
            self.raise_()

    def _on_projeler_yuklendi(self, projeler: dict):
        """Ana thread'de calısır: kartları gunceller."""
        self.projeler = projeler
        try:
            from core import envanter_store as _es
            _es.migrate_projects_to_store(projeler)
        except Exception:
            pass
        self._refresh_cards()
        self.log_ekle(f"{len(projeler)} proje yuklendi.")

    @pyqtSlot(str)
    def _ui_log_ekle(self, satir):
        self.log_gecmisi.append(satir)
        try:
            if self.log_dialog_ref and self.log_dialog_ref.isVisible():
                self.log_dialog_ref.add_log(satir)
        except RuntimeError:
            pass

    def log_ekle(self, msg):
        msg = str(msg).replace("\r", " ").replace("\n", " ")[:500]
        zaman = datetime.datetime.now().strftime("%H:%M:%S")
        satir = f"[{zaman}] {msg}"
        print(satir)
        QMetaObject.invokeMethod(self, "_ui_log_ekle", Qt.QueuedConnection, Q_ARG(str, satir))

    def get_user_display_name(self):
        title = self.ayarlar.get("user_title", "")
        name = self.ayarlar.get("user_name", "")
        
        display_name = name.strip()
        if title:
            display_name = f"{title} {name}".strip()
            
        if not display_name:
            import getpass
            display_name = self.ayarlar.get("master_password_plain", "")
            if not display_name: display_name = getpass.getuser()
            if not display_name: display_name = "Dr. Araştırmacı"
            
        return display_name

    def get_user_name_plain(self):
        import getpass
        name = (self.ayarlar.get("user_name", "") or "").strip()
        if not name:
            name = getpass.getuser()
        if not name:
            name = "Araştırmacı"
        return name

    def get_dynamic_arastirmacilar(self, arastirmacilar_str, target_name=None):
        if not arastirmacilar_str: return ""
        current_name = self.ayarlar.get("user_name", "").strip()
        match_name = target_name if target_name else current_name
        if not match_name: return arastirmacilar_str
        current_display = self.get_user_name_plain()
        parts = [x.strip() for x in arastirmacilar_str.split(",") if x.strip()]
        new_parts = []
        for part in parts:
            if match_name in part:
                new_parts.append(current_display)
            else:
                new_parts.append(part)
        return ", ".join(list(dict.fromkeys(new_parts)))

    def audit_log_ekle(self, pid, detay, action="GÜNCELLEME", target="", is_emergency=False):
        p = self.projeler.get(pid)
        if not p: return
        gecmis = p.setdefault("islem_gecmisi", [])
        kim = self.get_user_display_name()
        import datetime
        import hashlib
        
        tarih = datetime.datetime.now().strftime("%d.%m.%Y %H:%M:%S")
        cihaz = "Bilgisayar"
        
        previous_hash = "0000000000000000"
        if gecmis and "currentHash" in gecmis[-1]:
            previous_hash = gecmis[-1]["currentHash"]
            
        data_to_hash = f"{tarih}{action}{kim}{target}{detay}{previous_hash}{is_emergency}"
        current_hash = hashlib.sha256(data_to_hash.encode('utf-8')).hexdigest()
        
        yeni_kayit = {
            "tarih": tarih,
            "kim": kim,
            "action": action,
            "target": target,
            "detay": detay,
            "cihaz": cihaz,
            "previousHash": previous_hash,
            "currentHash": current_hash,
            "isEmergency": is_emergency
        }
        
        gecmis.append(yeni_kayit)
        
        self._proje_guncelle_sync(p, ui_guncelle=True, is_critical_audit=True)
        if hasattr(self, "_detay") and hasattr(self._detay, "p") and getattr(self._detay, "p", {}).get("id") == pid:
            if hasattr(self._detay, "_audit_listele"):
                self._detay._audit_listele()

    def _cancel_worker(self):
        if hasattr(self, 'labmate_worker') and self.labmate_worker:
            self.labmate_worker.cancel()
            self.log_ekle("[Darwin] AI işlemi kullanıcı tarafından iptal edildi.")

    def on_labmate_query(self, query):
        if not getattr(self, 'labmate_engine', None):
            self.labmate_panel.add_assistant_message("Sistem henüz başlatılıyor, lütfen birkaç saniye bekleyin...", is_error=True)
            return
        current_context = "LabMate Notları ve Dosyaları."
        if hasattr(self, '_detay') and self._detay:
            # Aktif proje bilgilerini bağlam olarak ekle
            current_context = f"Proje: {self._detay.p.get('ad')}\nNotlar: {self._detay.p.get('lab_defteri')}"
            
        # Otonom Dosya İliştirme (Phase 8: Mesaja Entegre)
        if hasattr(self.labmate_panel, 'attached_file_path') and self.labmate_panel.attached_file_path:
            self.active_labmate_file = self.labmate_panel.attached_file_path
            self.labmate_panel.clear_attachment()
            query = f"[KULLANICI SU DOSYAYI SOHBETE EKLEDI: {os.path.basename(self.active_labmate_file)}]\n{query}"
        
        # ═══════════════════════════════════════════════════════════
        # ⚡ MALI DOĞRUDAN YOL — LLM'i tamamen atla!
        # Açık analiz komutu + aktif veri dosyası varsa → doğrudan MALI çalıştır
        # ═══════════════════════════════════════════════════════════
        _MALI_KEYWORDS = {
            "anova": "ANOVA", "one-way anova": "ANOVA",
            "t-test": "T-TEST", "ttest": "T-TEST", "t test": "T-TEST",
            "mann-whitney": "MANN_WHITNEY", "mann whitney": "MANN_WHITNEY",
            "wilcoxon": "WILCOXON",
            "kruskal": "KRUSKAL_WALLIS", "kruskal-wallis": "KRUSKAL_WALLIS",
            "pca": "PCA",
            "korelasyon": "CORRELATION", "correlation": "CORRELATION",
        }
        _q_lower = query.lower()
        is_system_msg = query.startswith("[SİSTEM:")
        
        _detected_test = None
        if not is_system_msg:
             _detected_test = next((code for kw, code in _MALI_KEYWORDS.items() if kw in _q_lower), None)
        
        _active_file = getattr(self, 'active_labmate_file', None)
        
        # ── AKILLI DOSYA TESPİTİ — Eğer dosya seçili değilse projeye bak ──
        if _detected_test and not _active_file:
            if hasattr(self, '_detay') and self._detay and hasattr(self._detay, 'p'):
                p = self._detay.p
                exts = ('.csv', '.xlsx', '.xls', '.tsv')
                dosyalar = [d.get("path") for d in p.get("dosyalar", []) if str(d.get("path","")).lower().endswith(exts)]
                if len(dosyalar) == 1:
                    _active_file = dosyalar[0]
                    self.active_labmate_file = _active_file
                    self.log_ekle(f"[Darwin] Otomatik dosya tespiti: {os.path.basename(_active_file)}")
                elif len(dosyalar) > 1:
                    # Birden fazla varsa kullanıcıya sormak lazım ama LLM'e gitmeden hızlı sor!
                    self.current_assistant_bubble = self.labmate_panel.add_message("[DOSYA_SEC] Birden fazla veri dosyası buldum. Hangisiyle çalışayım? Seçmek için tıklayın.", "assistant")
                    return
                else:
                    self.current_assistant_bubble = self.labmate_panel.add_message("[DOSYA_SEC] Projede henüz analiz edilecek bir Excel veya CSV dosyası yok. Lütfen bir dosya yükleyin veya seçin.", "assistant")
                    return

        self.log_ekle(f"[Darwin Debug] Test: {_detected_test}, Dosya: {os.path.basename(_active_file) if _active_file else 'Yok'}")
        
        if _detected_test and _active_file and os.path.splitext(_active_file)[1].lower() in ['.csv','.xlsx','.xls','.tsv']:
            self.log_ekle(f"[Darwin] MALI Hızlı Yolu tetiklendi: {_detected_test}")
            self.current_assistant_bubble = self.labmate_panel.add_message("⚡ MALI Hesaplıyor...", "assistant")
            self.labmate_panel.set_thinking(True, f"⚡ MALI {_detected_test} doğrudan çalıştırılıyor...")
            
            def _run_mali_direct(test=_detected_test, fp=_active_file, orig_q=query):
                try:
                    import re as _re
                    import mali_core
                    engine = mali_core.AnalyticsEngine()
                    ok, err = engine.load_data(fp)
                    if not ok:
                        self.mali_result_ready.emit(f"__DISPLAY__:❌ MALI veri yüklenemedi: {err}")
                        return
                    
                    df = engine.df
                    
                    # ── AKILLI KOLON EŞLEŞTİRME SİSTEMİ (Fuzzy & Synonym) ──
                    def _normalize(s):
                        tr_map = str.maketrans("çğıöşü", "cgiosu")
                        return str(s).lower().translate(tr_map).strip()

                    def _find_best_match(user_terms, dataset_cols):
                        # 1. Tam eşleşme (Küçük-büyük duyarsız)
                        for c in dataset_cols:
                            if _normalize(c) in [_normalize(t) for t in user_terms]:
                                return c
                        # 2. Kelime içinde geçme (Kısmi eşleşme)
                        for c in dataset_cols:
                            c_norm = _normalize(c)
                            if any(_normalize(t) in c_norm or c_norm in _normalize(t) for t in user_terms):
                                return c
                        return None

                    # Eş anlamlı setleri
                    synonyms_loc = ["lokasyon", "location", "grup", "group", "bolge", "region", "konum", "yer", "site"]
                    synonyms_val = ["deger", "value", "skor", "score", "sonuc", "result", "sayi", "number", "miktar", "amount", "boyut", "size"]

                    # 1. Gruplandırma Değişkeni (gc) Bulma
                    gc = None
                    import re
                    m = re.search(r'\b(?:lok[a]?syon|location|grup|group|bölge|region|by\s+location)\b\s*[:\-]?\s*([A-Za-z_0-9]+)?', orig_q.lower())
                    if m and m.group(1):
                        detected_term = m.group(1).strip()
                        gc = _find_best_match([detected_term], df.columns)
                    
                    # Explicit Override Check: "G=ColName" veya "... grubuyla"
                    g_match = re.search(r'([A-Za-zÇçĞğİıÖöŞşÜü_0-9]+)\s+grubuyla', orig_q.lower())
                    if g_match:
                        gc = _find_best_match([g_match.group(1)], df.columns)
                    
                    if not gc:
                        # Cümledeki anahtar kelimelerden ve sözlükten bul
                        gc = _find_best_match(synonyms_loc, df.select_dtypes(include=['object','category']).columns.tolist())
                    
                    # 2. Bağımlı Değişken (var_y) Bulma
                    var_y = None
                    num_cols = df.select_dtypes(include=['number']).columns.tolist()
                    
                    # Explicit Override Check: "Y=ColName" veya "... değeriyle"
                    y_match = _re.search(r'([A-Za-zÇçĞğİıÖöŞşÜü_0-9]+)\s+değeriyle', orig_q.lower())
                    if y_match:
                        var_y = _find_best_match([y_match.group(1)], num_cols)
                    
                    if not var_y:
                        # Cümlede sayısal bir kolon ismi geçiyor mu?
                        for c in num_cols:
                            if _normalize(c) in _normalize(orig_q):
                                var_y = c
                                break
                        if not var_y:
                            # Sözlükten bul (Value, Score vb.)
                            var_y = _find_best_match(synonyms_val, num_cols)
                        if not var_y and num_cols:
                            var_y = num_cols[0]

                    # Fallbacks
                    if not gc: gc = df.select_dtypes(include=['object','category']).columns[0] if not df.select_dtypes(include=['object','category']).empty else df.columns[0]
                    if not var_y: var_y = df.select_dtypes(include=['number']).columns[0] if not df.select_dtypes(include=['number']).empty else df.columns[1] if len(df.columns)>1 else df.columns[0]
                    
                    # Fallbacks with Ambiguity Detection
                    def _check_ambiguity(role, detected, all_available):
                        # Eğer kullanıcı bir isim verdiyse ama o isim dataset'te yoksa 
                        # veya hiç isim vermediyse ve birden fazla aday varsa sor!
                        if role == "G" and (not detected or detected not in all_available):
                            if len(all_available) > 1:
                                return f"[KOLON_SEC: {test} | G | {', '.join(all_available[:5])}]"
                        if role == "Y" and not detected:
                            if len(all_available) > 1:
                                return f"[KOLON_SEC: {test} | Y | {', '.join(all_available[:5])}]"
                        return None

                    # Ambiguity check for Group (G)
                    amb_g = _check_ambiguity("G", gc, df.select_dtypes(include=['object','category']).columns.tolist())
                    if amb_g:
                        self.mali_result_ready.emit(f"__DISPLAY__:{amb_g}")
                        return
                    
                    # Ambiguity check for Dependent (Y)
                    amb_y = _check_ambiguity("Y", var_y, df.select_dtypes(include=['number']).columns.tolist())
                    if amb_y:
                        self.mali_result_ready.emit(f"__DISPLAY__:{amb_y}")
                        return

                    self.log_ekle(f"[Darwin MALI] Fuzzy Eşleşme -> Y: {var_y}, Grup: {gc}")
                    
                    result = engine.execute_test(test, var_y, gc)
                    # Safe formatting: If result is a list/tuple, join it!
                    if isinstance(result, (list, tuple)):
                        result = "\n".join(str(x) for x in result)
                    else:
                        result = str(result)
                    
                    if not result.strip():
                        result = "Analiz motoru sonuç üretmedi. Lütfen verilerinizin uygunluğunu kontrol edin."
                    
                    # Kullanıcı yorum istiyor mu?
                    wants_interpret = any(k in orig_q.lower() for k in ["yorumla", "açıkla", "nedir", "anlam", "rapor"])
                    
                    header = f"### ⚡ MALI — {test} Sonuçları\n**Dosya:** `{os.path.basename(fp)}` | **Grup:** `{gc}`\n\n"
                    raw_display = f"{header}```\n{result}\n```\n\n"
                    
                    if wants_interpret:
                        # Önce ham sonuçları göster, sonra yorumla
                        self.mali_result_ready.emit(f"__DISPLAY__:{raw_display}⏳ **Analiz yorumlanıyor, lütfen bekleyin...**")
                        # Kısa bir gecikme ile yorumu başlat (Thread içinde güvenli)
                        import time
                        time.sleep(0.5)
                        fb = f"MALI TEST: {test}\nVERI:\n{result}\n\nLütfen bu sonuçları akademik bir dille yorumla."
                        self.mali_result_ready.emit(fb)
                    else:
                        res_fmt = f"{raw_display}*Darwin: Sonuçları yorumlamamı ister misiniz?*"
                        self.mali_result_ready.emit(f"__DISPLAY__:{res_fmt}")
                        
                except Exception as e:
                    import traceback
                    tb = traceback.format_exc()
                    self.log_ekle(f"[MALI KRİTİK HATA]\n{tb}")
                    self.mali_result_ready.emit(f"__DISPLAY__:❌ MALI hatası: {e}")
            
            # Create placeholder bubble for the fast-path results
            self.current_assistant_bubble = self.labmate_panel.add_message("⚡ Darwin Analiz Yapıyor...", "assistant")
            self.labmate_panel.set_thinking(True, "📊 İstatistiksel analiz yapılıyor...")
            
            import threading
            threading.Thread(target=_run_mali_direct, daemon=True).start()
            return  # ← LLM'e gitme, MALI zaten halleder
        # ═══════════════════════════════════════════════════════════
        
        query_for_llm = query
        # Otonom aktif dosya bağlamı enjekte et (Darwin'in aklında tutması için)
        if hasattr(self, 'active_labmate_file') and self.active_labmate_file:
            query_for_llm = f"<<SYSTEM_CONTEXT_FOCUS: {os.path.basename(self.active_labmate_file)}>>\n{query_for_llm}"
        # Dosya veya aktif proje yoksa — sadece hafif bilgi ver, Darwin'i kısıtlama!
        # (Serbest sorularda kullanıcıya yardımcı olmaya devam etsin)
            
        # PROJE KURALLARINI ENJEKTE ET ("Aklında tut" Sistemi)
        if hasattr(self, '_detay') and self._detay and hasattr(self._detay, 'p'):
            p = self._detay.p
            if "aklında tut" in query.lower():
                if "ai_rules" not in p:
                    p["ai_rules"] = []
                p["ai_rules"].append(query)
                self.projeleri_kaydet()
                
            rules = p.get("ai_rules", [])
            if rules:
                rule_str = " | ".join(rules)
                query_for_llm = f"<<PROJE_OZEL_KURALLARI: {rule_str}>>\n{query_for_llm}"
        # Eğer hiç aktif dosya veya proje yoksa SADECE O ZAMAN uyar
        elif not (hasattr(self, 'active_labmate_file') and self.active_labmate_file):
            # Proje seçilmediyse ve dosya eklenmemişse kullanıcıyı yönlendir
            query_for_llm = f"<<SYSTEM_NOTE: No active file selected>>\n\n{query_for_llm}"
            
        self.query_for_llm_temp = query_for_llm # Store temporarily to pass to the worker
            
        # Create or reuse assistant bubble for streaming
        if not hasattr(self, 'current_assistant_bubble') or not self.current_assistant_bubble:
            self.current_assistant_bubble = self.labmate_panel.add_message("⚡ Darwin Analiz Ediyor...", "assistant")
        else:
            # Re-use existing bubble (likely from MALI fast-path)
            # but preserve current content if it contains results
            if "### 🧬" in self.current_assistant_bubble.full_text:
                self.current_assistant_bubble.update_text(self.current_assistant_bubble.full_text + "\n\n---\n⚡ **Darwin yorumu hazırlanıyor...**")
            else:
                self.current_assistant_bubble.update_text("⚡ Darwin Analiz Ediyor...")
        
        # Get project specific data
        project_id = "global"
        project_files_path = None
        if hasattr(self, '_detay') and self._detay and hasattr(self._detay, 'p'):
            # Robust Project Data Retrieval
            p_data = self._detay.p if isinstance(self._detay.p, dict) else {}
            project_id = p_data.get('id', 'global')
            project_yol = p_data.get('yol')
            if project_yol:
                project_files_path = os.path.join(project_yol, "dosyalar")

        # Load history for this specific project if not already in memory
        if not hasattr(self, 'project_histories'):
            self.project_histories = {}
        
        if project_id not in self.project_histories:
            # Check if project metadata has history
            saved_history = []
            if hasattr(self, '_detay') and self._detay and hasattr(self._detay, 'p') and isinstance(self._detay.p, dict):
                saved_history = self._detay.p.get('labmate_history', [])
            self.project_histories[project_id] = saved_history

        # ── SONUÇ ENJEKSİYONU ──
        # Eğer bu bir MALI sonucuysa, bunu worker'a 'results_json' olarak ver ki RAG Atlasın!
        stat_results = ""
        if query.startswith("[SİSTEM: MALI"):
            stat_results = query

        try:
            if hasattr(self, 'labmate_worker') and self.labmate_worker is not None:
                try:
                    self.labmate_worker.new_token.disconnect()
                    self.labmate_worker.status_update.disconnect()
                    self.labmate_worker.finished.disconnect()
                    self.labmate_worker.error.disconnect()
                    self.labmate_worker.permission_requested.disconnect()
                except Exception:
                    pass
                if hasattr(self.labmate_worker, 'cancel'):
                    self.labmate_worker.cancel()
                self.labmate_worker.wait(500)
                self.labmate_worker.deleteLater()
                
            # Pass history and project files path to worker
            self.labmate_worker = labmate_engine.LabMateWorker(
                self.labmate_engine, 
                stat_results, # MALI sonucu varsa buraya, yoksa boş
                getattr(self, 'query_for_llm_temp', query), 
                self.project_histories[project_id],
                project_files_path,
                project_id
            )
            
            # Bağlantıları kur
            self.labmate_worker.new_token.connect(self._on_labmate_token)
            self.labmate_worker.status_update.connect(self.labmate_panel.update_status)
            self.labmate_worker.finished.connect(self.on_labmate_finished)
            self.labmate_worker.error.connect(self.on_labmate_error)
            self.labmate_worker.permission_requested.connect(self.on_labmate_permission_requested)
            
            # Store user side of history immediately
            self.project_histories[project_id].append({"role": "user", "content": query})
            
            self.labmate_worker.start()
        except Exception as e:
            print(f"[Darwin Startup Error] {e}")
            if self.current_assistant_bubble:
                self.current_assistant_bubble.update_text(f"⚠️ Darwin başlatılırken bir hata oluştu: {e}")
            self.labmate_panel.set_thinking(False)


    def _on_mali_result(self, payload: str):
        """MALI fast-path callback: either display result directly or send to Qwen for interpretation."""
        if payload.startswith("__DISPLAY__:"):
            # Doğrudan göster — Qwen'e gitme
            display_text = str(payload[len("__DISPLAY__:"):])
            if not hasattr(self, 'current_assistant_bubble') or not self.current_assistant_bubble:
                 self.current_assistant_bubble = self.labmate_panel.add_message(display_text, "assistant")
            else:
                 self.current_assistant_bubble.update_text(display_text)
            self.labmate_panel.set_thinking(False)
        else:
            # Yorumlama gerekiyor → Darwin'e gönder (Qwen)
            self.on_labmate_query(payload)

    def _on_labmate_token(self, token):
        if hasattr(self, 'current_assistant_bubble'):
            # Clear placeholder on first token
            if "⚡ Darwin Analiz Ediyor..." in self.current_assistant_bubble.full_text:
                self.current_assistant_bubble.update_text("")
                self.labmate_panel.set_thinking(True, "💬 Darwin cevaplıyor...")
            self.current_assistant_bubble.append_text(token)

    def on_labmate_finished(self, text):
        if hasattr(self, 'current_assistant_bubble'):
            self.current_assistant_bubble.update_text(text)
        
        # ── OTONOM MALI ANALİZ KÖPRÜSÜ (DARWIN v3.0) ──
        if "[MALI_TEST:" in text:
            self.labmate_panel.set_thinking(True, "⚡ Darwin otonom analiz yapıyor...")
            from PyQt5.QtWidgets import QApplication
            QApplication.processEvents() # Force UI to render this status immediately
            try:
                import re
                import mali_core
                match = re.search(r'\[MALI[_ ]TEST:\s*([^\|\[\]]+?)\s*\|\s*([^\|\[\]]+?)\s*\|\s*([^\|\[\]]+?)\s*\]', text)
                if match:
                    test_name = match.group(1).strip()
                    var_y = match.group(2).strip()
                    var_x1 = match.group(3).strip()
                    
                    if hasattr(self, 'active_labmate_file') and self.active_labmate_file:
                        engine = mali_core.AnalyticsEngine()
                        success, err = engine.load_data(self.active_labmate_file)
                        if success:
                            result = engine.execute_test(test_name, var_y, var_x1)
                            # Safe formatting for autonomous result
                            if isinstance(result, (list, tuple)):
                                result = "\n".join(str(x) for x in result)
                            else:
                                result = str(result)
                            
                            # Otonom Geri Bildirim: Sonucu sisteme gönder (Sessizce veya açık)
                            oto_sonuc_msg = f"[SİSTEM: MALI_TEST SONUCU (OTONOM YÜRÜTÜLDÜ)]\nİstediğin '{test_name}' testi arka planda MALI motoruyla çalıştırıldı.\nSonuç Çıktısı:\n{result}\n\n-> Lütfen bu istatistiksel sonuçları (P-değeri, anlamlılık durumu vs.) kusursuz akademik bir Biyoistatistikçi diliyle kullanıcıya ayrıntılı olarak açıkla. Kendi kendine test yaptığını söyleyerek durumu özetle.\n-> ÇOK ÖNEMLİ: Açıklamanın hemen sonuna 'HİPOTEZ SENTEZİ: Sonraki Deney Adımı' başlıklı bir bölüm ekle. Bu bölümde MALI verilerindeki eğilimleri okuyarak istatistiksel temelli yeni bir deney veya yönelim öner (Örn: X parametresi artırılabilir)."
                            
                            # Otomatik Protokol: Parametreleri yakala ve proje verisine kaydet
                            try:
                                active_prj = self._detay.p if hasattr(self, '_detay') and self._detay else None
                                if active_prj:
                                    params = ProtocolGenerator.capture_params(test_name, var_y, var_x1, result, os.path.basename(self.active_labmate_file or ''))
                                    methods_prompt = ProtocolGenerator.build_methods_prompt(params)
                                    active_prj.setdefault('pending_protocol_prompts', []).append(methods_prompt)
                            except Exception as pe:
                                print(f'[Protocol Auto] {pe}')
                            
                            from PyQt5.QtCore import QTimer
                            QTimer.singleShot(1500, lambda: self.on_labmate_query(oto_sonuc_msg))
                        else:
                            oto_err_msg = f"[SİSTEM: MALI_TEST HATASI]\nDosya MALI motoruna yüklenemedi: {err}\nBunu lütfen profesyonelce bana bildir ve verimi kontrol etmemi öner."
                            QTimer.singleShot(1500, lambda: self.on_labmate_query(oto_err_msg))
                    else:
                        oto_err_msg = f"[SİSTEM: MALI_TEST HATASI]\nKullanıcının aktif bir bilgisayar dosyası bulunamadı. Lütfen ona [DOSYA_SEC] göndererek yeniden analiz etmesine izin ver."
                        QTimer.singleShot(1500, lambda: self.on_labmate_query(oto_err_msg))
            except Exception as e:
                print(f"[Darwin Auto-Execution Error] {e}")
        
        # Store assistant side of history
        project_id = "global"
        if hasattr(self, '_detay') and self._detay and hasattr(self._detay, 'p') and isinstance(self._detay.p, dict):
            project_id = self._detay.p.get('id', 'global')
            
        self.project_histories[project_id].append({"role": "assistant", "content": text})
        
        # Retrieve the user's last message to pair it with this assistant response
        try:
            last_user_msg = self.project_histories[project_id][-2]['content'] if len(self.project_histories[project_id]) >= 2 else ""
            # Darwin 3.0: Silently embed into Episodic Memory (Infinite History)
            if self.ayarlar.get("rag_otomatik_egitim", False):
                self.labmate_engine.rag.add_conversation_turn(last_user_msg, text)
        except Exception as embed_e:
            print(f"[Episodic Memory] Kayıt yapılamadı: {embed_e}")
        
        # === KAYAN PENCERE ÖZET SİSTEMİ (her 3 çiftte bir) ===
        history = self.project_histories[project_id]
        total_pairs = len(history) // 2  # 1 çift = 1 user + 1 assistant mesajı
        
        if self.ayarlar.get("rag_otomatik_egitim", False) and total_pairs > 0 and total_pairs % 3 == 0:
            # 3 çift doldu → Arkaplanda hızlı özet al
            def _build_summary_async():
                try:
                    prev_summary = getattr(self, f'_rolling_summary_{project_id}', "")
                    
                    # Son 6 mesajı (3 çift) düz metine çevir
                    recent_turns = history[-6:]
                    turn_text = "\n".join([
                        f"{'Kullanıcı' if m['role'] == 'user' else 'Darwin'}: {m['content'][:300]}"
                        for m in recent_turns
                    ])
                    
                    # Eğer daha önceden birikmişçe bir bağlam özeti varsa onu da ekle
                    context_block = f"[Önceki Bağlam Özeti]\n{prev_summary}\n\n" if prev_summary else ""
                    prompt = f"{context_block}Aşağıdaki son konuşma turlarını analiz et ve Darwin'in (asistan) aklında tutması gereken kritik bilgileri, kararları ve verileri içeren çok kısa (en fazla 2-3 cümle) bir 'yürüyen özet' (rolling summary) oluştur:\n\n{turn_text}"
                    
                    # Bu sessizce arka planda çalışır
                    summary_result = self.labmate_engine.fast_runner.predict(prompt)
                    setattr(self, f'_rolling_summary_{project_id}', summary_result)
                    print(f"[Rolling Summary] Güncellendi: {summary_result}")
                except Exception as e:
                    print(f"[Summary Error] {e}")

            import threading
            threading.Thread(target=_build_summary_async, daemon=True).start()

    def _dos_ekle_direct(self, full_path, folder_name):
        """Projeye doğrudan dosya girişi yapar (Darwin ve MALI için)."""
        if not hasattr(self, '_detay') or not self._detay: return
        
        # Klasörü bul veya oluştur
        pid = "root"
        for item in self._detay.p.get('dosyalar', []):
            if item['type'] == 'folder' and item['name'] == folder_name:
                pid = item['id']
                break
        
        if pid == "root" and folder_name != 'root':
            pid = str(uuid.uuid4())[:12]
            self._detay.p.setdefault('dosyalar', []).append({
                "id": pid, "type": "folder", "name": folder_name, "path": "", "parent": "root"
            })
            
        self._detay.p.setdefault('dosyalar', []).append({
            "id": str(uuid.uuid4())[:12], "type": "file",
            "name": os.path.basename(full_path), "path": full_path, "parent": pid,
            "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO", "is_evicted": False
        })
        self._proje_guncelle_sync(self._detay.p)
        self._detay._yenile()

    def _handle_chat_action(self, action: str):
        if action.startswith("save_review|"):
            import json, os
            from encryption import EncryptionManager
            meta_json = action.split("|", 1)[1]
            try:
                meta = json.loads(meta_json)
                curr_p = self._detay.p if (hasattr(self, '_detay') and self._detay and hasattr(self._detay, 'p')) else None
                if not curr_p: return
                project_dir = os.path.join(PROJECTS_DIR, f"P_{curr_p['id']}")
                os.makedirs(project_dir, exist_ok=True)
                review_file = os.path.join(project_dir, "review_metadata.json.enc")
                reviews = []
                if os.path.exists(review_file):
                    try:
                        with open(review_file, "rb") as f:
                            dec = EncryptionManager.decrypt_data(self.pmk, f.read())
                            reviews = json.loads(dec.decode("utf-8"))
                    except Exception: pass
                reviews.append(meta)
                enc = EncryptionManager.encrypt_data(self.pmk, json.dumps(reviews).encode("utf-8"))
                with open(review_file, "wb") as f: f.write(enc)
                self.log_ekle("[Darwin] Peer Review başarıyla kaydedildi.")
            except Exception as e:
                self.log_ekle(f"[Darwin] Review kaydetme hatası: {e}")
            return

        if action.startswith("review:"):
            rev_id = action.split(":", 1)[1]
            curr_p = self._detay.p if (hasattr(self, '_detay') and self._detay and hasattr(self._detay, 'p')) else None
            if not curr_p: return
            import os, json
            from encryption import EncryptionManager
            project_dir = os.path.join(PROJECTS_DIR, f"P_{curr_p['id']}")
            review_file = os.path.join(project_dir, "review_metadata.json.enc")
            if os.path.exists(review_file):
                try:
                    with open(review_file, "rb") as f:
                        dec = EncryptionManager.decrypt_data(self.pmk, f.read())
                        reviews = json.loads(dec.decode("utf-8"))
                        for r in reviews:
                            if r.get("rev_id") == rev_id:
                                from PyQt5.QtWidgets import QMessageBox
                                ModernMessageBox.information(self, f"Peer Review - {r.get('yazar_adi', 'Anonim')}", 
                                                      f"Zaman: {r.get('zaman_damgasi')}\n\n"
                                                      f"Seçilen Metin:\n{r.get('secilen_metin')}\n\n"
                                                      f"Yorum:\n{r.get('yorum')}")
                                return
                except Exception as e:
                    self.log_ekle(f"[Darwin] Review okuma hatası: {e}")
            return

        if action == "select_file":
            self._proje_dosya_sec(auto_send=True)
            return

        if action.startswith("action:mali_col|"):
            parts = action.split("|")
            test_n, role, col = parts[1], parts[2], parts[3]
            # Basitçe query gönder: "Location grubuyla ANOVA yap" gibi
            prefix = "grubuyla" if role == "G" else "değeriyle"
            self.on_labmate_query(f"{col} {prefix} {test_n} analizi yap")
            return

        if action.startswith("action:kaynak|"):
            parts = action.split("|")
            kaynak_adi = parts[1]
            cumle = parts[2] if len(parts) > 2 else ""

            # Attempt to find the file inside the currently active project
            curr_p = self._detay.p if (hasattr(self, '_detay') and self._detay and hasattr(self._detay, 'p')) else None
            pid = curr_p.get('id') if curr_p else None
            yol = None
            if pid and pid in self.projeler:
                for d in self.projeler[pid].get('dosyalar', []):
                    if d.get('name') == kaynak_adi:
                        yol = d.get('path')
                        break
            
            if not yol or not os.path.exists(yol):
                self.log_ekle(f"Kaynak dosya bulunamadı: {kaynak_adi}")
                sistem_bildirimi("Darwin Reader", f"Projede arşivlenmiş '{kaynak_adi}' adlı bir belge bulunamadı.")
                return

            self._open_document_reader(yol, cumle)
            return

        if action in ["select_file", "select_file_manual"]:
            self._proje_dosya_sec(auto_send=(action == "select_file"))
            return

        if action == "toggle_voice":
            self._chat_toggle_voice()
            return

    def _chat_toggle_voice(self):
        if not _check_pyaudio():
            self.log_ekle("[Darwin] PyAudio yüklü değil, sesle yazma kullanılamaz.")
            return
        
        if not self._chat_is_recording:
            self._chat_is_recording = True
            self._chat_frames = []
            self.labmate_panel.set_mic_active(True)
            self.log_ekle("[Darwin] Sesle yazma başlatıldı...")
            threading.Thread(target=self._chat_record_loop, daemon=True).start()
        else:
            self._chat_is_recording = False
            self.labmate_panel.set_mic_active(False)
            self.log_ekle("[Darwin] Ses işleniyor...")
            threading.Thread(target=self._chat_process_bg, args=(self._chat_frames.copy(),), daemon=True).start()

    def _chat_record_loop(self):
        try:
            with suppress_alsa():
                with AudioRecorder() as rec:
                    while self._chat_is_recording:
                        rec.record_chunk()
            self._chat_frames = rec.frames
        except Exception as e:
            print(f"[Chat PyAudio HATA] {e}")

    def _chat_process_bg(self, frames):
        import wave, uuid, os
        tmp = os.path.join(BASE_DIR, f"chat_voice_{uuid.uuid4()}.wav")
        try:
            wf = wave.open(tmp, "wb")
            wf.setnchannels(1); wf.setsampwidth(2); wf.setframerate(16000)
            wf.writeframes(b"".join(frames)); wf.close()
            
            yazi = self.whisper_mgr.transcribe_file(tmp)
            if not yazi.startswith("[HATA") and yazi:
                # Update input field on main thread
                QTimer.singleShot(0, lambda: self.labmate_panel.input_field.insertPlainText(yazi + " "))
            
            if os.path.exists(tmp): os.remove(tmp)
        except Exception as e:
            self.log_ekle(f"[Darwin] Ses işleme hatası: {e}")
            if os.path.exists(tmp): os.remove(tmp)

    def _proje_dosya_sec(self, auto_send=False):
        """Darwin için proje dosyası seçim diyaloğu."""
        p_data = self._detay.p if (hasattr(self, '_detay') and self._detay and hasattr(self._detay, 'p') and isinstance(self._detay.p, dict)) else None
        pid = p_data.get('id') if p_data else None
        if not pid or pid not in self.projeler:
            ModernMessageBox.warning(self, "Hata", "Lütfen önce bir proje seçin.")
            return
        
        p = self.projeler[pid]
        exts = ('.csv', '.xlsx', '.xls', '.pdf', '.docx', '.txt', '.odt')
        dosyalar = [d for d in p.get("dosyalar", []) if str(d.get("path","")).lower().endswith(exts)]
        
        dialog = QDialog(self)
        dialog.setWindowTitle("Darwin Bilgi & Veri Yükleme")
        dialog.setMinimumSize(450, 400)
        layout = QVBoxLayout(dialog)
        
        tabs = QTabWidget()
        layout.addWidget(tabs)
        
        # SEKME 1: Proje Dosyaları
        tab_proje = QWidget()
        lay_p = QVBoxLayout(tab_proje)
        lay_p.addWidget(QLabel("[Darwin] Hangi veri dosyası/belge üzerinde çalışayım?"))
        
        lw = QListWidget()
        for d in dosyalar:
            item = QListWidgetItem(os.path.basename(d["path"]))
            item.setData(Qt.UserRole, d["path"])
            lw.addItem(item)
        lay_p.addWidget(lw)
        
        btn = QPushButton("SEÇ: Bu Dosyaya Odaklan")
        lay_p.addWidget(btn)
        tabs.addTab(tab_proje, "Projedeki Dosyalar")
        
        def _proje_dosya_sec_inner():
            sel = lw.currentItem()
            if not sel:
                ModernMessageBox.warning(dialog, "Hata", "Lütfen listeden bir dosya seçin.")
                return
            yol = sel.data(Qt.UserRole)
            _trigger_focus(yol)
            dialog.accept()
            
        btn.clicked.connect(_proje_dosya_sec_inner)
        
        # SEKME 2: Bilgisayardan Yükle
        tab_yerel = QWidget()
        lay_y = QVBoxLayout(tab_yerel)
        lay_y.addWidget(QLabel("Mevcut projeye yepyeni bir belge/veri atın.\nDarwin bunu okuyup kendi hafızasına kaydedecektir."))
        lay_y.addStretch()
        btn_yerel = QPushButton("Yerel Dosya Seç ve Yükle")
        btn_yerel.setMinimumHeight(40)
        lay_y.addWidget(btn_yerel)
        lay_y.addStretch()
        tabs.addTab(tab_yerel, "Bilgisayardan Yükle")
        
        def _yerel_dosya_sec_inner():
            from PyQt5.QtWidgets import QFileDialog
            path, _ = QFileDialog.getOpenFileName(dialog, "Dosya Seç", "", "Tüm Dosyalar (*.*)")
            if path:
                dest = os.path.join(p.get("klasor", ""), os.path.basename(path))
                import shutil
                if not os.path.exists(dest):
                    shutil.copy2(path, dest)
                    self._dos_ekle_direct(dest, 'root') # Updates JSON
                _trigger_focus(dest)
                dialog.accept()

        btn_yerel.clicked.connect(_yerel_dosya_sec_inner)
        
        def _trigger_focus(yol):
            # Assign to attachment badge
            self.labmate_panel.set_attachment(yol)
            if auto_send:
                fname = os.path.basename(yol)
                self.on_labmate_query(f"Seçilen bu dosya üzerinde çalışmaya başla: {fname}")
        
        dialog.exec_()

    def on_labmate_permission_requested(self, other_project_id, other_project_name):
        msg = QMessageBox(self)
        msg.setWindowTitle("Darwin Bilgi Köprüsü Onayı")
        msg.setText(f"Darwin, '{other_project_name}' projesinde bu analize yardımcı olabilecek bilgiler buldu.\n\nVerilerin sentezlenmesine izin veriyor musunuz?")
        msg.setInformativeText("Bu işlem veriyi kopyalamaz, sadece Darwin'in o projeden 'öğrenmesine' izin verir.")
        msg.setStandardButtons(QMessageBox.Yes | QMessageBox.No)
        msg.setIcon(QMessageBox.Question)
        if msg.exec_() == QMessageBox.Yes:
            print(f"[Darwin] Permission GRANTED for {other_project_id}")
        else:
            print(f"[Darwin] Permission DENIED for {other_project_id}")

    def on_labmate_error(self, err_msg):
        self.labmate_panel.set_thinking(False)

        # ── GGUF RAM / Model Hata Yakalama ────────────────────────────
        if err_msg.startswith("INSUFFICIENT_RAM"):
            parts = err_msg.split("|")
            avail = parts[1] if len(parts) > 1 else "?"
            req   = parts[2] if len(parts) > 2 else "?"
            ModernMessageBox.warning(
                self, "⚠️ Yetersiz Bellek",
                f"Darwin modeli yüklenemedi!\n\n"
                f"Mevcut Boş RAM: {avail} MB\n"
                f"Gerekli Minimum: {req} MB\n\n"
                f"Lütfen bazı programları kapatıp tekrar deneyin\n"
                f"veya ayarlar.json'dan daha küçük bir model / düşük n_ctx değeri seçin."
            )
            self.labmate_panel.add_message(
                f"⚠️ **Yetersiz Bellek** — Boş RAM: {avail} MB, Gerekli: {req} MB.\n"
                f"Lütfen bazı uygulamaları kapatıp tekrar deneyin.", "assistant"
            )
        elif err_msg.startswith("FILE_NOT_FOUND"):
            parts = err_msg.split("|")
            path  = parts[1] if len(parts) > 1 else "Bilinmeyen"
            ModernMessageBox.critical(
                self, "Model Bulunamadı",
                f"GGUF model dosyası bulunamadı:\n{path}\n\n"
                f"Lütfen modeli ~/.mali/labmate/models/ dizinine yerleştirin."
            )
            self.labmate_panel.add_message(
                f"❌ **Model Bulunamadı**: `{path}`\n"
                f"Lütfen GGUF model dosyasını doğru dizine kopyalayın.", "assistant"
            )
        elif err_msg.startswith("LOAD_ERROR"):
            detail = err_msg.split("|", 1)[1] if "|" in err_msg else err_msg
            ModernMessageBox.critical(
                self, "Model Yükleme Hatası",
                f"Darwin modeli yüklenirken hata oluştu:\n{detail}"
            )
            self.labmate_panel.add_message(f"❌ **Model Hatası**: {detail}", "assistant")
        else:
            self.labmate_panel.add_message(f"❌ **HATA**: {err_msg}", "assistant")

        self.log_ekle(f"[LabMate Error] {err_msg}")

    def _open_document_reader(self, _yol, _cumle):
        class DocumentReaderDialog(QDialog):
            def __init__(self, yol, cumle, parent=None):
                super().__init__(parent)
                self.setWindowTitle(f"Darwin Reader - {os.path.basename(yol)}")
                self.setMinimumSize(800, 600)
                lay = QVBoxLayout(self)
                header = QLabel(f"<b>Alıntı Yapılan Kaynak Belge:</b> {os.path.basename(yol)}")
                header.setStyleSheet("font-size: 14px; padding: 5px;")
                lay.addWidget(header)
                self.te = QTextEdit(); self.te.setReadOnly(True)
                self.te.setStyleSheet("font-size: 14px; line-height: 1.5; padding: 10px;")
                lay.addWidget(self.te)
                ext = os.path.splitext(yol)[1].lower()
                text_content = ""
                try:
                    if ext == '.pdf':
                        import fitz; doc = fitz.open(yol); text_content = "\n\n".join([page.get_text() for page in doc])
                    elif ext in ['.doc', '.docx']:
                        import docx; doc = docx.Document(yol); text_content = "\n".join([p.text for p in doc.paragraphs])
                    elif ext == '.odt':
                         import zipfile; from xml.etree import ElementTree as ET
                         with zipfile.ZipFile(yol, 'r') as z: content_xml = z.read('content.xml')
                         root = ET.fromstring(content_xml); text_content = "\n".join([node.text for node in root.iter() if node.text])
                    elif ext in ['.txt', '.md', '.log', '.csv']:
                        with open(yol, 'r', encoding='utf-8', errors='ignore') as f: text_content = f.read()
                    else: text_content = f"[Reader formatı desteklemiyor: {ext}]"
                except Exception as e: text_content = f"Okuma Hatası: {e}"
                self.te.setPlainText(text_content)
                if cumle:
                    from PyQt5.QtGui import QColor, QTextCharFormat, QTextCursor
                    cursor = self.te.document().find(cumle)
                    if not cursor.isNull():
                        fmt = cursor.charFormat(); fmt.setBackground(QColor("#f1c40f")); fmt.setForeground(QColor("black"))
                        cursor.mergeCharFormat(fmt); self.te.setTextCursor(cursor); self.te.ensureCursorVisible()
                btn_close = QPushButton("Kapat"); btn_close.setMinimumHeight(40)
                btn_close.setStyleSheet("background-color: #2980b9; color: white; font-weight: bold;")
                btn_close.clicked.connect(self.accept); lay.addWidget(btn_close)
        dlg = DocumentReaderDialog(_yol, _cumle, self); dlg.exec_()

    def _on_watched_file_changed(self, yol):
        """İzlenen dosya değiştiğinde Drive'a yükle."""
        if not os.path.exists(yol): return
        
        import time
        now = time.time()
        if yol in self._last_sync_times and (now - self._last_sync_times[yol]) < 2:
            return
        self._last_sync_times[yol] = now
        
        self.log_ekle(f"Değişiklik algılandı, senkronize ediliyor: {os.path.basename(yol)}")
        
        target_p = None
        target_file_entry = None
        for pid, p in self.projeler.items():
            if "dosyalar" in p:
                for d in p["dosyalar"]:
                    if d.get("path") == yol:
                        target_p = p; target_file_entry = d; break
            if target_p: break
        
        if not target_p: return
        
        # Yerel sürüm anlık kopyasını kaydet
        username = self.get_user_display_name().split(",")[0].strip()
        LocalRevisionManager.save_snapshot(target_file_entry, yol, username)

        def bg_sync_file(f_path, pro, entry):
            if not getattr(self, "drive", None) or not getattr(self.drive, "service", None): 
                # Bileşen yoksa da RAG'ı güncelle (Lokal çalışma)
                if self.ayarlar.get("rag_otomatik_egitim", False):
                    self._run_indexer(pro, f_path)
                return
            try:
                # 1. RAG Re-indexing (Bonüs: Darwin de öğrensin)
                if self.ayarlar.get("rag_otomatik_egitim", False):
                    self._run_indexer(pro, f_path)

                # 2. Cloud Sync
                fid = pro.get("shared_drive_folder_id")
                if not fid: fid = self.drive.get_or_create_project_folder(pro["ad"])
                if fid:
                    dos_list = pro.get("dosyalar", [])
                    parent_id = entry.get("parent", "")
                    target_drive_id = self.drive.get_or_create_drive_id_for_labmate_folder(parent_id, dos_list, fid)
                    web_backend = getattr(self, "web_backend", None)
                    f_name = entry.get("name") or os.path.basename(f_path)
                    last_pct = [-1]

                    def _on_bg_progress(loaded, total, pct):
                        if web_backend is not None and (pct != last_pct[0] or pct == 100):
                            last_pct[0] = pct
                            web_backend.emit_upload_progress({
                                "active": True,
                                "stage": "uploading",
                                "file_name": f_name,
                                "file_index": 1,
                                "total_files": 1,
                                "loaded_bytes": loaded,
                                "total_bytes": total,
                                "percent": pct,
                            })

                    drive_file_id = self.drive.upload_data_file(
                        f_path, target_drive_id, progress_callback=_on_bg_progress
                    )
                    if web_backend is not None:
                        web_backend.emit_upload_progress({
                            "active": False,
                            "stage": "done" if drive_file_id else "error",
                            "file_name": f_name,
                            "file_index": 1,
                            "total_files": 1,
                            "loaded_bytes": 0,
                            "total_bytes": 0,
                            "percent": 100 if drive_file_id else 0,
                        })
                    if drive_file_id:
                        entry["drive_id"] = drive_file_id
                    
                    # Update metadata last_modified_by on local edit
                    username = self.get_user_display_name().split(",")[0].strip()
                    entry.setdefault("metadata", {})["last_modified_by"] = username
                    
                    self.log_ekle(f"Senkronizasyon başarılı (Drive): {os.path.basename(f_path)}")
                    
                    # 3. Kilit dosyasını serbest bırak (Lock Release)
                    fname = entry.get("name", os.path.basename(f_path))
                    lock_name = f"~{fname}.lock"
                    if lock_name in self.active_locks:
                        self.drive.delete_lock_file(lock_name, fid)
                        del self.active_locks[lock_name]
                        self.log_ekle(f"Kilit serbest bırakıldı: {fname}")
                    self._proje_guncelle_sync(pro)
            except Exception as e: self.log_ekle(f"Senkronizasyon hatası: {e}")

        threading.Thread(target=bg_sync_file, args=(yol, target_p, target_file_entry), daemon=True).start()

    def _gpu_fallback_bildir(self):
        """auto modda crash-marker düşüşünü tek seferlik, sessizce loglar.

        Dialog açmaz; kullanıcı logdan görür ve Ayarlar'dan "Otomatik"/"Açık"
        seçip yeniden başlatabilir (değişiklik yeniden başlatma ister).
        """
        try:
            self.log_ekle(
                "[GPU] Önceki oturum beklenmedik şekilde kapandı — donanım hızlandırma "
                "bu oturumda geçici olarak kapatıldı (kararlı mod). Tekrar denemek için "
                "Ayarlar > Donanım Hızlandırma seçeneğini 'Otomatik' yapıp uygulamayı "
                "yeniden başlatın."
            )
        except Exception:
            pass

    def _lazy_load_webengine(self):
        from core.backend_web import WebBackend

        from PyQt5.QtWebEngineWidgets import QWebEngineView, QWebEngineSettings
        from PyQt5.QtWebChannel import QWebChannel
        import os
        from PyQt5.QtCore import QUrl
        
        self.web_view = QWebEngineView()
        self.web_view.setPage(FilteredWebEnginePage(self.web_view))
        # D4 — Qt native sag-tik menusu kapali; DOM contextmenu handler'lari
        # JS tarafinda calisir (QWebEnginePagePrivate::contextMenuRequested,
        # NoContextMenu politikasinda menu acmaz).
        self.web_view.setContextMenuPolicy(Qt.NoContextMenu)
        self.web_view.settings().setAttribute(QWebEngineSettings.LocalContentCanAccessRemoteUrls, True)
        self.web_view.settings().setAttribute(QWebEngineSettings.LocalContentCanAccessFileUrls, True)
        self.web_channel = QWebChannel()
        self.web_backend = WebBackend(self)
        self.web_channel.registerObject("backend", self.web_backend)
        self.web_view.page().setWebChannel(self.web_channel)
        
        from core.html_loader import build_index_html
        self.web_view.loadFinished.connect(lambda _ok: gpu_temiz_cikis() if _ok else None)
        _index_path = os.path.join(APP_PATH, "index.html")
        _built_html = build_index_html()
        try:
            _existing = open(_index_path, "r", encoding="utf-8").read() if os.path.isfile(_index_path) else None
        except OSError:
            _existing = None
        if _existing != _built_html:
            with open(_index_path, "w", encoding="utf-8") as _f:
                _f.write(_built_html)
        # QtWebEngine setHtml() ~2 MB data: URL limitine takilir (bembeyaz ekran);
        # bu nedenle dogrudan yerel dosya URL'si uzerinden yuklenir.
        self.web_view.setUrl(QUrl.fromLocalFile(_index_path))
        
        self.stack.addWidget(self.web_view)
        if hasattr(self, 'web_view_placeholder') and self.stack.currentWidget() == self.web_view_placeholder:
            self.stack.setCurrentWidget(self.web_view)
            
        if hasattr(self, '_active_pid'):
            QTimer.singleShot(500, lambda: self.web_backend._send_dashboard_data(self._active_pid))

    def _build_ui(self):
        root = QWidget(); self.setCentralWidget(root)
        rl = QHBoxLayout(root); rl.setContentsMargins(0,0,0,0); rl.setSpacing(0)

        # HTML Engine ve QStackedWidget Hybrid Mimarisi
        self.stack = AnimatedStackedWidget(); self.stack.setObjectName("content_area"); rl.addWidget(self.stack, 1)
        
        # Placeholder Dashboard (Lazy Load WebEngine)
        self.web_view_placeholder = QWidget()
        lay_placeholder = QVBoxLayout(self.web_view_placeholder)
        self.lbl_loading = QLabel("Dashboard Yükleniyor..."); self.lbl_loading.setAlignment(Qt.AlignCenter)
        self.lbl_loading.setStyleSheet("font-size: 18px; color: #888;")
        lay_placeholder.addWidget(self.lbl_loading)
        
        self.stack.addWidget(self.web_view_placeholder)
        
        # Eski UI elementlerinin bozulmaması için gerekli referanslar (mocking)
        self.sidebar = QFrame()
        self.prj_lay = QVBoxLayout()
        self.ent_ara = QLineEdit()
        
        # Trigger lazy load
        QTimer.singleShot(100, self._lazy_load_webengine)
        
        # RAG Status Bar
        self.rag_progress = QProgressBar()
        self.rag_progress.setMaximumWidth(200)
        self.rag_progress.hide()
        self.statusBar().addPermanentWidget(self.rag_progress)
        
        self.rag_status = QLabel("")
        self.rag_status.hide()
        self.statusBar().addWidget(self.rag_status)
        self.statusBar().hide()

    def _goster_loglar(self):
        class _LogUI(BaseDialog):
            def __init__(self, logs, parent=None):
                super().__init__("Sistem Logları", parent); self.resize(500, 400)
                self._header("Sistem İşlem Logları","Arka plan işlemleri ve hatalar")
                self.txt = QTextEdit(); self.txt.setReadOnly(True)
                for m in logs: self.txt.append(m)
                self.main_lay.addWidget(self.txt)
                btn = make_btn("Kapat","btn_primary"); btn.clicked.connect(self.accept)
                row = QHBoxLayout(); row.addStretch(); row.addWidget(btn); self.main_lay.addLayout(row)
            def add_log(self, m): self.txt.append(m)
        self.log_dialog_ref = _LogUI(self.log_gecmisi, self)
        self.log_dialog_ref.exec_()
        self.log_dialog_ref = None

    def _sep(self):
        f = QFrame(); f.setFrameShape(QFrame.HLine); f.setFrameShadow(QFrame.Sunken)
        f.setStyleSheet(f"background:{_theme._CURRENT_THEME['border']};max-height:1px;border:none;"); return f

    def _refresh_cards(self, filtre=""):
        while self.prj_lay.count() > 1:
            it = self.prj_lay.takeAt(0)
            if it.widget(): it.widget().deleteLater()
        self._kart_map.clear()
        
        def get_mtime(pid):
            try: return os.path.getmtime(os.path.join(PROJECTS_DIR, f"LM_Project_{pid}.json"))
            except Exception: return 0
            
        def sort_key(item):
            pid, p = item
            baslangic = p.get("baslangic", "") or ""
            return (baslangic, get_mtime(pid))
            
        sorted_proj = sorted(self.projeler.items(), key=sort_key, reverse=True)

        
        for pid, p in sorted_proj:
            if filtre and not esnek_eslesir_mi(filtre, p["ad"]): continue
            c = ProjectCard(p, selected=(pid == self._active_pid))
            c.clicked.connect(self._proje_sec)
            c.delete_requested.connect(self._proje_sil)
            c.rename_requested.connect(self._proje_yeniden_adlandir)
            c.share_requested.connect(self._share_project_dialog)
            self.prj_lay.insertWidget(self.prj_lay.count()-1, c)
            self._kart_map[pid] = c
        # Hybrid HTML dashboard sync
        if hasattr(self, 'web_backend'):
            self.web_backend._send_dashboard_data(self._active_pid)

    def _filter_prj(self, q): self._refresh_cards(q)

    def _proje_sec(self, pid):
        if self._active_pid and self._active_pid in self._kart_map:
            self._kart_map[self._active_pid].set_selected(False)
        self._active_pid = pid
        if pid in self._kart_map: self._kart_map[pid].set_selected(True)
        
        if hasattr(self, 'web_view'):
            self.stack.setCurrentWidget(self.web_view)
        # ── Faz 5.5 madde 4: proje açılışında async JSON pull ──
        self._pull_proje_json_async(pid, refresh_ui=True)
        if self.ayarlar.get("rag_otomatik_egitim", False):
            self._bg_index_project_docs(self.projeler[pid])
        self._bg_fetch_locks(self.projeler[pid])
        if hasattr(self, 'web_backend'):
            self.web_backend._send_dashboard_data(pid)

    def _pull_proje_json_async(self, pid, refresh_ui=True):
        """Tek bir projenin Drive JSON'unu arka planda çeker (thread-safe)."""
        if not pid or not self.ayarlar.get("drive_api_aktif"):
            return
        if not getattr(self.drive, "service", None):
            return
        threading.Thread(
            target=lambda: self._pull_proje_json_sync(pid, refresh_ui=refresh_ui),
            daemon=True,
        ).start()

    def _pull_proje_json_sync(self, pid, refresh_ui=True):
        """Tek proje JSON pull: kendi kök + shared_drive_folder_id kapsamlı.

        modifiedTime/needs_pull karşılaştırmalı; pull sonrası yerel kayıt
        proje_yerel_kaydet ile yapılır (.enc/.json yarışı çözülür) ve
        _projeler_yuklendi sinyali ile dashboard yenilenir.
        True: bir şey çekildi/değişti.
        """
        if not pid or not getattr(self.drive, "service", None):
            return False

        folders = []
        if getattr(self.drive, "folder_id", None):
            folders.append(self.drive.folder_id)
        p = self.projeler.get(pid)
        sfid = (p or {}).get("shared_drive_folder_id")
        if sfid and sfid not in folders:
            folders.append(sfid)
        if not folders:
            return False

        fn = f"LM_Project_{pid}.json"
        degisiklik = False
        with self.drive._api_lock:
            for folder in folders:
                try:
                    metas = self.drive.scan_project_jsons(folder)
                except Exception as e:
                    self.log_ekle(f"Proje JSON tarama hatası: {e}")
                    continue
                target = next((m for m in metas if m.get("name") == fn), None)
                if not target:
                    continue
                cloud_dt = parse_drive_time(target.get("modifiedTime"))
                local_mt = newest_local_project_mtime(pid, PROJECTS_DIR)
                if not needs_pull(local_mt, cloud_dt):
                    continue
                content = self.drive.download_json_by_file_id(target.get("id"))
                if not isinstance(content, dict):
                    self.log_ekle(f"Drive proje indirme hatası: {fn}")
                    continue
                content["drive_id"] = target.get("id")
                content["id"] = content.get("id") or pid
                local_p = self.projeler.get(pid) or {}
                # PULL: remote skalalar kazanır, local-only dosyalar korunur
                merged = merge_project_data(content, local_p)
                try:
                    proje_yerel_kaydet(merged)
                except Exception as e:
                    self.log_ekle(f"Drive yerel kayit hatasi ({fn}): {e}")
                    continue
                if pid in self.projeler:
                    self.projeler[pid].update(merged)
                else:
                    self.projeler[pid] = merged
                degisiklik = True
                self.log_ekle(f"Drive'dan proje güncellendi: {fn}")

        if degisiklik:
            self._projeler_yuklendi.emit(self.projeler)
            if refresh_ui and getattr(self, "web_backend", None) and self._active_pid == pid:
                try:
                    # QTimer tek thread'den çalışmaz → ana thread'e taşı
                    QMetaObject.invokeMethod(
                        self.web_backend, "_dashboard_gonder",
                        Qt.QueuedConnection, Q_ARG(str, str(pid or "")),
                    )
                except Exception:
                    pass
        return degisiklik

    # ── Debounced proje JSON push (Ana Boşluk #1) ──────────────────────────
    def _schedule_project_json_push(self, pid):
        """Proje JSON push tetikleyicisi — HER thread'den guvenli.

        Isin kendisi ana thread'deki `_debounce_project_json_push` icinde
        yapilir; cunku QTimer yalnizca sahip oldugu (ana) thread'de
        baslatilabilir. Burada yalnizca sinyal ile kopru kurulur.
        """
        if not pid:
            return
        try:
            self._json_push_requested.emit(pid)
        except Exception:
            pass

    def _debounce_project_json_push(self, pid):
        """(ana thread) Guard'lar + ~5 sn pencere (coalesce tek kuyruk)."""
        if not pid:
            return
        if not self.ayarlar.get("drive_api_aktif"):
            return
        if not getattr(self, "drive", None) or not getattr(self.drive, "service", None):
            return
        p = self.projeler.get(pid)
        if not p or not (p.get("drive_id") or p.get("shared_drive_folder_id")):
            return
        self._push_json_pids.add(pid)
        # debounce: her yeni istek pencereyi yeniden baslatir; push
        # calisiyorsa timer yanip is bittiginde tekrar denenecek.
        self._push_json_timer.start(5000)

    def _run_project_json_push(self):
        """(ana thread) Debounce doldu → tek arka plan itme worker'i."""
        if self._push_in_progress:
            # devam eden push biter bitmez tekrar dene (thread patlamaz)
            self._push_json_timer.start(5000)
            return
        if (not self.ayarlar.get("drive_api_aktif")
                or not getattr(self, "drive", None)
                or not getattr(self.drive, "service", None)):
            self._push_json_pids.clear()
            return

        pids = [pid for pid in list(self._push_json_pids) if pid in self.projeler]
        self._push_json_pids.clear()
        if not pids:
            return
        self._push_in_progress = True

        def _worker():
            try:
                for pid in pids:
                    p = self.projeler.get(pid)
                    if not p:
                        continue
                    if not (p.get("drive_id") or p.get("shared_drive_folder_id")):
                        continue
                    try:
                        oncesi = p.get("drive_id")
                        # _api_lock: dosya sync push'u / pull ile merge yarisi yok
                        with self.drive._api_lock:
                            self.drive.projeyi_yukle_veya_guncelle(p)
                        if p.get("drive_id") and not oncesi:
                            # drive_id ilk kez yazildi → yerelde de saklansin
                            try:
                                self._pending_saves.add(pid)
                                self._flush_local_saves()
                            except Exception:
                                pass
                    except Exception as e:
                        self.log_ekle(f"[Sync] Proje JSON push hatasi ({pid}): {e}")
            finally:
                self._push_in_progress = False
                # push sirasinda yeni istek geldiyse (coalesce) tekrar planla
                try:
                    for pid in list(self._push_json_pids):
                        self._schedule_project_json_push(pid)
                except Exception:
                    pass

        try:
            threading.Thread(target=_worker, daemon=True).start()
        except Exception as e:
            self._push_in_progress = False
            self.log_ekle(f"[Sync] Push thread baslatma hatasi: {e}")

    # ── Periyodik proje JSON pull (Ana Boşluk #2) ──────────────────────────
    def _tick_project_json_pull(self):
        """~60 sn'de bir: aktif proje + en fazla 2 paylasimli proje JSON pull.

        `refresh_ui=True` → _send_dashboard_data gider → web'de yapilacaklar
        listesi yenilenir. Yerelde bekleyen kaydi olan proje ATLANIR
        (pull, yerel degisikligi ezmesin).
        """
        if not self.ayarlar.get("drive_api_aktif"):
            return
        if not getattr(self, "drive", None) or not getattr(self.drive, "service", None):
            return
        # pull/push zaten calisiyorsa uzerine binme (merge yarisi yok)
        if self._pull_busy or self._push_in_progress or getattr(self, "_sync_in_progress", False):
            return

        sayac = getattr(self, "_kesif_sayaci", 0)
        if not isinstance(sayac, int):
            sayac = 0
        sayac += 1
        self._kesif_sayaci = sayac
        if sayac >= 5:
            self._kesif_sayaci = 0
            if (getattr(self.drive, "folder_id", None)
                    and not (getattr(self, "_pending_saves", None) or set())):
                self.drive_projeleri_cek()
                return

        pending = getattr(self, "_pending_saves", None) or set()
        targets = []
        active = getattr(self, "_active_pid", None)
        if active and active in self.projeler and active not in pending:
            targets.append(active)

        paylasimli = sorted(
            pid for pid, p in self.projeler.items()
            if isinstance(p, dict) and p.get("shared_drive_folder_id")
            and pid not in targets and pid not in pending
        )
        if paylasimli:
            n = len(paylasimli)
            start = self._pull_round_robin % n
            self._pull_round_robin = (self._pull_round_robin + 1) % n
            alinan = 0
            for pid in (paylasimli[start:] + paylasimli[:start]):
                if alinan >= 2:   # en fazla 2 paylasimli (aktif + 2 = max 3)
                    break
                targets.append(pid)
                alinan += 1
        if not targets:
            return

        self._pull_busy = True

        def _worker():
            try:
                for pid in targets:
                    try:
                        self._pull_proje_json_sync(pid, refresh_ui=True)
                    except Exception as e:
                        self.log_ekle(f"[Sync] Periyodik proje pull hatasi ({pid}): {e}")
            finally:
                self._pull_busy = False

        try:
            threading.Thread(target=_worker, daemon=True).start()
        except Exception as e:
            self._pull_busy = False
            self.log_ekle(f"[Sync] Pull thread baslatma hatasi: {e}")

    def _bg_fetch_locks(self, p):
        """Proje açıldığında Drive'daki kilit dosyalarını çeker."""
        fid = p.get("shared_drive_folder_id")
        if not fid or not getattr(self, "drive", None) or not getattr(self.drive, "service", None):
            return
        def bg():
            locks = self.drive.get_active_locks(fid)
            self.active_locks.update(locks)
            if locks:
                self.log_ekle(f"[Drive] {len(locks)} aktif dosya kilidi algılandı.")
        threading.Thread(target=bg, daemon=True).start()

    def _bg_index_project_docs(self, p):
        # RAG otomatik eğitim kilit noktası (varsayılan: False).
        # Ayar açıkça açılmadan hiçbir tetikleyici (proje açılışı, web
        # open_project_detail, dosya değişikliği) indeksleme başlatmaz.
        if not getattr(self, "ayarlar", None) or not self.ayarlar.get("rag_otomatik_egitim", False):
            return
        if "indexed_files" not in p: p["indexed_files"] = []
        for d in p.get("dosyalar", []):
            if d.get("type") == "file":
                fp = d.get("path", "")
                if fp and fp not in p["indexed_files"] and os.path.exists(fp):
                    if fp.lower().endswith(('.pdf', '.txt', '.md', '.docx', '.csv', '.xlsx', '.png', '.jpg', '.jpeg')):
                        self.log_ekle(f"[Darwin RAG] Otomatik öğrenme başlatıldı: {os.path.basename(fp)}")
                        self._run_indexer(p, fp)

    def _run_indexer(self, p, fp):
        # Savunma hattı: eğitim anahtarı kapalıysa (varsayılan False) RAG
        # indeksleyicisi hiçbir çağrı yolundan başlatılamaz.
        if not getattr(self, "ayarlar", None) or not self.ayarlar.get("rag_otomatik_egitim", False):
            return
        import time, hashlib, os
        ext = os.path.splitext(fp)[1].lower()
        if ext not in ['.txt', '.md', '.log', '.pdf', '.docx', '.doc', '.odt', '.png', '.jpg', '.jpeg']:
            return 
            
        try:
            with open(fp, 'rb') as f:
                file_hash = hashlib.sha256(f.read()).hexdigest()
        except Exception:
            return

        hashes = p.setdefault("indexed_hashes", {})
        if hashes.get(fp) == file_hash and fp in p.setdefault("indexed_files", []):
            return
            
        if not hasattr(self, '_last_rag_times'): self._last_rag_times = {}
        now = time.time()
        if fp in self._last_rag_times and now - self._last_rag_times[fp] < 3.0:
            return
        self._last_rag_times[fp] = now
        hashes[fp] = file_hash
            
        print(f"[{time.strftime('%H:%M:%S')}] [Darwin RAG] Otomatik öğrenme başlatıldı (Kategorize ediliyor): {os.path.basename(fp)}")
        
        thread = RAGIndexerThread(self, p, fp)
        thread.progress.connect(self._on_rag_progress)
        thread.finished_indexing.connect(self._on_rag_finished)
        self.active_bg.append(thread)
        
        self.rag_progress.show()
        self.rag_progress.setRange(0, 0) # Indeterminate spinner
        self.rag_status.setText(f"{os.path.basename(fp)} işleniyor...")
        self.rag_status.show()
        
        thread.start()

    def _on_rag_progress(self, msg):
        self.rag_status.setText(msg)

    def _on_rag_finished(self, success, msg, thread, p_data):
        self.rag_progress.hide()
        self.rag_status.hide()
        if success:
            self._proje_guncelle_sync(p_data)
            self.log_ekle(f"[Darwin RAG] Başarıyla öğrenildi ve kategorize edildi: {msg}")
        else:
            self.log_ekle(f"[Darwin RAG HATA] Öğrenme başarısız: {msg}")
        
        if thread in self.active_bg:
            self.active_bg.remove(thread)
        thread.deleteLater()

    def _yeni_proje(self):
        dlg = YeniProjeDialog(self)
        if dlg.exec_() == QDialog.Accepted:
            ad = _sanitize_name(dlg.get_name())
            if not ad: return
            pid = str(uuid.uuid4())[:12]
            uyeler = []
            uyeyi_ekle(uyeler, ad=self.get_user_name_plain(), unvan=self.ayarlar.get("user_title", ""), email=None, rol="owner")
            p = {"id":pid,"ad":ad,"arastirmacilar":self.get_user_display_name(),"baslangic":str(datetime.date.today()),
                 "lab_defteri":[],"prosedur_listesi":[],"dosyalar":[],"todo_list":[],"drive_id":"",
                 "uyeler":uyeler}
            self.projeler[pid] = p; proje_yerel_kaydet(p); self._refresh_cards(); self._proje_sec(pid)
            self.log_ekle(f"Yeni proje oluşturuldu: {ad}")
            
            # Drive'a otomatik yukle
            if self.ayarlar.get("drive_api_aktif") and getattr(self, "drive", None) and getattr(self.drive, "service", None):
                import threading
                def _bg_upload_new_project():
                    try:
                        self._sync_project_files_and_json(p)
                    except Exception as e:
                        self.log_ekle(f"Drive yeni proje yukleme hatasi: {e}")
                threading.Thread(target=_bg_upload_new_project, daemon=True).start()

    def _proje_sil(self, pid):
        p = self.projeler.get(pid)
        if not p: return
        cevap = ModernMessageBox.question(
            self, "Projeyi Sil",
            f"<b>'{p['ad']}'</b> projesi kalıcı olarak silinsin mi?<br><br><small>Bu işlem geri alınamaz.</small>",
            QMessageBox.Yes | QMessageBox.No, QMessageBox.No
        )
        if cevap != QMessageBox.Yes: return
        if self._active_pid == pid:
            if self._detay:
                try:
                    if hasattr(self, 'labmate_panel') and self.labmate_panel:
                        lp = self.labmate_panel
                        old_parent = lp.parentWidget()
                        if old_parent and old_parent.layout():
                            old_parent.layout().removeWidget(lp)
                        lp.setParent(None)
                except Exception:
                    pass
                self.stack.removeWidget(self._detay)
                self._detay.deleteLater()
                self._detay = None
            self._active_pid = None; self.stack.setCurrentIndex(0)
        
        # 1. Yerel proje dosyalarini sil (hem .json hem .json.enc)
        for ext in [".json", ".json.enc"]:
            fpath = os.path.join(PROJECTS_DIR, f"LM_Project_{pid}{ext}")
            try:
                if os.path.exists(fpath): os.remove(fpath)
            except Exception as e: self.log_ekle(f"[HATA] Proje dosyasi silinemedi ({ext}): {e}")
        
        # 2. Yuklenmis dosyalari temizle
        for d in p.get("dosyalar", []):
            f_path = d.get("path", "")
            if f_path and os.path.exists(f_path):
                try: os.remove(f_path)
                except Exception: pass
        
        # 3. Drive'dan sil (varsa)
        if getattr(self, "drive", None) and getattr(self.drive, "service", None):
            # 3a. Proje JSON'unu Drive'dan sil
            drive_id = p.get("drive_id")
            if drive_id:
                try:
                    req = self.drive.service.files().delete(fileId=drive_id)
                    self.drive._execute_with_timeout(req, timeout_seconds=30)
                    self.log_ekle(f"Drive'dan proje JSON silindi: {p['ad']}")
                except Exception as e:
                    self.log_ekle(f"Drive proje JSON silme hatasi: {e}")
            
            # 3b. Proje klasörünü ve tüm içeriğini Drive'dan sil
            shared_fid = p.get("shared_drive_folder_id")
            if shared_fid:
                try:
                    self.drive.delete_folder_recursive(shared_fid)
                    self.log_ekle(f"Drive'dan proje klasörü silindi: {p['ad']}")
                except Exception as e:
                    self.log_ekle(f"Drive klasör silme hatasi: {e}")
        
        del self.projeler[pid]
        self.log_ekle(f"Proje silindi: {p['ad']}")
        self._refresh_cards(self.ent_ara.text())

    def _proje_yeniden_adlandir(self, pid):
        p = self.projeler.get(pid)
        if not p: return
        yeni_ad, ok = ModernInputDialog.getText(
            self, "Projeyi Yeniden Adlandır",
            "Yeni proje adı:", placeholder="Proje Adı", default_text=p["ad"]
        )
        if ok and yeni_ad.strip():
            eski = p["ad"]
            p["ad"] = yeni_ad.strip()
            self._proje_guncelle_sync(p)
            self.log_ekle(f"Proje adı değiştirildi: '{eski}' -> '{p['ad']}'")

    def _share_project_dialog(self, pid):
        if not getattr(self, "drive", None) or not getattr(self.drive, "service", None):
            sistem_bildirimi("Uyarı", "Drive'a giriş yapılmadan proje paylaşılamaz.\nDrive menüsünden giriş yapın.")
            self.log_ekle("Paylaşım denemesi: Drive bağlantısı yok!")
            return
        p = self.projeler.get(pid)
        if not p:
            return

        email, ok = ModernInputDialog.getText(
            self,
            "Proje Paylaş",
            "Arkadaşınızın e-posta adresini girin:",
            placeholder="örnek@gmail.com",
        )
        if not ok or not email.strip():
            return
        email = email.strip()

        sistem_bildirimi("İşlem Başladı", "Proje ayarlanıyor ve şifreleme hazırlanıyor. Lütfen bekleyin...")

        def worker():
            try:
                with self.drive._api_lock:
                    success, fid, otp, _code = self._do_share_project(
                        p, email,
                        self.log_ekle,
                        self.drive,
                        self.keyring_mgr,
                    )
            except Exception as e:
                self.log_ekle(f"Paylaşım kilit hatası: {e}")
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
                self._proje_guncelle_sync(p)
                self.log_ekle(f"Paylaşım başarılı! OTP: {otp}")
                QMetaObject.invokeMethod(
                    self, "_show_modern_share_code", Qt.QueuedConnection,
                    Q_ARG(str, p["ad"]), Q_ARG(str, fid), Q_ARG(str, otp),
                )
            else:
                sistem_bildirimi("Hata", "Paylaşım yapılamadı.\nDrive bağlantınızı ve e-posta adresini kontrol edin.")

        threading.Thread(target=worker, daemon=True).start()
        
    @pyqtSlot(str, str, str)
    def _show_modern_share_code(self, proje_adi, fid, otp):
        """Paylaşım kodunu gösterir — ShareMixin._show_share_code'a delege eder."""
        web_view = getattr(self, "web_view", None)
        ShareMixin._show_share_code(proje_adi, fid, otp, web_view=web_view)

    @pyqtSlot(dict)
    def _apply_joined_shared_project(self, json_data):
        pid = json_data.get("id")
        if not pid:
            return
        arastirmacilar = json_data.get("arastirmacilar", "")
        my_name = self.get_user_name_plain()
        uyeler = json_data.get("uyeler") or string_to_uyeler(arastirmacilar)
        if my_name:
            uyeyi_ekle(uyeler, ad=my_name, unvan=self.ayarlar.get("user_title", ""), email=None, rol="member")
        json_data["uyeler"] = uyeler
        if my_name and my_name not in arastirmacilar:
            json_data["arastirmacilar"] = f"{arastirmacilar}, {my_name}" if arastirmacilar else my_name
        self.projeler[pid] = json_data
        try:
            proje_yerel_kaydet(json_data)
        except Exception:
            pass
        self._proje_guncelle_sync(json_data, ui_guncelle=True)
        self.log_ekle(f"Ortak projeye katılındı: {json_data.get('ad', 'Proj')}")
        sistem_bildirimi("Başarılı", f"Ortak projeye katılındı: {json_data.get('ad', 'Proj')}")

        # ── E-posta dizinleri (katılım anında, arka planda) ────────────────
        # LabMate_Mine.json: kendi köküne kaydı yaz → yeni makinede girişte
        # oradan çekilir. LabMate_Members.json: paylaşılan klasöre üye
        # listesi (üyeler dosyayı okuyabilir). Hata katılığı asla engellemez.
        drive = getattr(self, "drive", None)
        if drive is not None and getattr(drive, "service", None):
            sfid = str(json_data.get("shared_drive_folder_id") or "")
            girdi = dizin_girdisi_olustur(json_data, rol="member")
            kopya_uyeler = [dict(u) for u in (json_data.get("uyeler") or []) if isinstance(u, dict)]

            def _katilim_dizinlerini_yaz():
                try:
                    if girdi:
                        drive.dizin_guncelle(girdi)
                except Exception as e:
                    self.log_ekle(f"Proje dizini güncelleme hatası: {e}")
                if not sfid:
                    return
                try:
                    # Koşulsuz ezmek yerine birleştir (P1-6): uzak dizindeki
                    # diğer üyeler silinmez, yalnızca fark varsa yazılır.
                    drive.dizin_uyeleri_guncelle(kopya_uyeler, sfid)
                except Exception as e:
                    self.log_ekle(f"Üye dizini yazma hatası: {e}")

            threading.Thread(target=_katilim_dizinlerini_yaz, daemon=True).start()

    def closeEvent(self, e):
        # Bekleyen yerel kayıtları diske kaydet (veri kaybını önle)
        if hasattr(self, '_local_save_timer') and self._local_save_timer.isActive():
            self._local_save_timer.stop()
        if hasattr(self, '_flush_local_saves'):
            self._flush_local_saves()

        # Arka plan senkronizasyonu, AI iş parçacığını ve ses kaydını durdur
        if hasattr(self, 'bg_sync_manager') and self.bg_sync_manager:
            try:
                self.bg_sync_manager.stop()
            except Exception:
                pass

        if hasattr(self, 'labmate_worker') and self.labmate_worker:
            try:
                if hasattr(self.labmate_worker, 'cancel'):
                    self.labmate_worker.cancel()
                if hasattr(self.labmate_worker, 'wait'):
                    self.labmate_worker.wait(1000)
            except Exception:
                pass

        backend = getattr(self, "backend", None) or getattr(self, "web_backend", None)
        if backend and getattr(backend, "is_recording", False):
            try:
                backend.stop_voice_record_html()
            except Exception:
                pass

        # CLEANUP HOOK for FORCE_CLOUD files
        import os
        for p in self.projeler.values():
            modified = False
            for entry in p.get("dosyalar", []):
                if entry.get("type") == "file" and entry.get("storage_policy") == "FORCE_CLOUD" and not entry.get("is_evicted", False):
                    local_path = entry.get("path")
                    if local_path and os.path.exists(local_path):
                        try:
                            os.remove(local_path)
                            entry["is_evicted"] = True
                            modified = True
                            self.log_ekle(f"[Storage] Cleanup: Removed FORCE_CLOUD file {entry.get('name')} on exit.")
                        except Exception:
                            pass
            if modified:
                self._proje_guncelle_sync(p)

        has_pending_sync = False
        if self.ayarlar.get("drive_api_aktif"):
            if getattr(self, "active_uploads", []):
                if any(t.is_alive() for t in self.active_uploads):
                    has_pending_sync = True
            if self.ayarlar.get("siklik") == "Kapatırken":
                has_pending_sync = True

        if has_pending_sync:
            ans = ModernMessageBox.question(self, "Drive Senkronizasyonu", 
                "Senkronizasyon tamamlanmadı. Arka planda devam etmesini ister misiniz?",
                QMessageBox.Yes | QMessageBox.No)
            
            if ans == QMessageBox.Yes:
                self.hide()
                sistem_bildirimi("LabMate Arka Plan", "Senkronizasyon arka planda devam ediyor…")
                self.log_ekle("Program kapanıyor, senkronizasyon arka planda devam edecek...")
                
                def _w():
                    for t in list(getattr(self, "active_uploads", [])):
                        if t.is_alive(): t.join(timeout=30)
                    
                    if self.ayarlar.get("siklik") == "Kapatırken" and self.ayarlar.get("drive_api_aktif"):
                        for _, p in self.projeler.items():
                            self._sync_project_files_and_json(p)
                            
                    for t in list(self.active_bg):
                        if t.is_alive(): t.join(timeout=30)
                    QMetaObject.invokeMethod(QApplication.instance(), "quit", Qt.QueuedConnection)
                
                import threading
                threading.Thread(target=_w, daemon=True).start()
                e.ignore()
            else:
                self.log_ekle("Kullanıcı arka plan senkronizasyonunu reddetti. Kapatılıyor...")
                e.accept()
        else:
            if self.active_bg:
                self.hide()
                def _w_simple():
                    for t in list(self.active_bg):
                        if t.is_alive(): t.join(timeout=30)
                    QMetaObject.invokeMethod(QApplication.instance(), "quit", Qt.QueuedConnection)
                import threading
                threading.Thread(target=_w_simple, daemon=True).start()
                e.ignore()
            else:
                e.accept()

    def _join_shared_project(self):
        if not self.drive.service:
            sistem_bildirimi("Uyarı", "Ortak projelere katılmak için önce Drive Girişi yapmalısınız.")
            return
            
        code, ok = QInputDialog.getText(self, "Ortak Projeye Katıl", "Arkadaşınızdan aldığınız Erişim Kodunu (Drive Klasör ID) girin:")
        if not ok or not code.strip(): return
        
        sistem_bildirimi("Aranıyor", "Erişim kodu (klasör) Google Drive üzerinde aranıyor...")
        
        def worker():
            res = self.drive.get_shared_project_json(code.strip())
            if not res:
                self.log_ekle("Erişim koduna ait dosya bulunamadı veya yetkiniz yok.")
                return
                
            fn, json_data = res
            pid = json_data.get("id")
            if not pid: return
            
            self.projeler[pid] = json_data
            proje_yerel_kaydet(json_data)
            self._projeler_yuklendi.emit(self.projeler)
            self.log_ekle(f"Ortak projeye katılındı: {json_data.get('ad', 'Proj')}")
            
        threading.Thread(target=worker, daemon=True).start()


    def _sync_project_files_and_json(self, p):
        """Drive'a dosya senkronizasyonu — timeout olursa kuyruğa ekler, bir sonraki döngüde tekrar dner."""
        if not getattr(self, "drive", None) or not getattr(self.drive, "service", None):
            return

        with self.drive._api_lock:
            with self._upload_lock:
                fid = p.get("shared_drive_folder_id")
                if not fid:
                    try:
                        fid = self.drive.get_or_create_project_folder(p["ad"])
                        if fid:
                            p["shared_drive_folder_id"] = fid
                    except Exception as e:
                        err_str = str(e)
                        if "ssl" in err_str.lower():
                            self.log_ekle("[Sync] Drive ağ hatası (SSL): Proje klasörü oluşturulamadı.")
                        else:
                            self.log_ekle(f"[Sync] Proje klasörü oluşturma hatası: {e}")
                        return

                if fid:
                    dos_list = p.get("dosyalar", [])
                    modified = False
                    sync_failed = False

                    pending_files = [
                        d for d in dos_list
                        if d.get("type") == "file"
                        and not d.get("drive_id")
                        and d.get("storage_policy", "AUTO") != "FORCE_LOCAL"
                        and d.get("path")
                        and os.path.exists(d.get("path"))
                    ]
                    total_pending = len(pending_files)
                    web_backend = getattr(self, "web_backend", None)

                    for idx, d in enumerate(pending_files):
                        f_path = d.get("path")
                        f_name = d.get("name") or os.path.basename(f_path)
                        parent_id = d.get("parent", "")
                        try:
                            target_drive_id = self.drive.get_or_create_drive_id_for_labmate_folder(parent_id, dos_list, fid)
                        except Exception:
                            target_drive_id = fid
                        last_pct = [-1]

                        def _on_progress(loaded, total, pct, _name=f_name, _idx=idx + 1, _tot=total_pending, _last=last_pct):
                            if web_backend is not None and (pct != _last[0] or pct == 100):
                                _last[0] = pct
                                web_backend.emit_upload_progress({
                                    "active": True,
                                    "stage": "uploading",
                                    "file_name": _name,
                                    "file_index": _idx,
                                    "total_files": _tot,
                                    "loaded_bytes": loaded,
                                    "total_bytes": total,
                                    "percent": pct,
                                })

                        try:
                            drive_file_id = self.drive.upload_data_file(
                                f_path, target_drive_id, progress_callback=_on_progress
                            )
                        except Exception as e:
                            err_str = str(e)
                            if "ssl" in err_str.lower():
                                self.log_ekle(f"[Sync] Dosya upload hatası (SSL): {d.get('name')}")
                            else:
                                self.log_ekle(f"[Sync] Dosya upload hatası ({d.get('name')}): {e}")
                            drive_file_id = None
                        if drive_file_id:
                            d["drive_id"] = drive_file_id
                            modified = True
                            import time as _sync_throttle
                            _sync_throttle.sleep(2)  # SSL connection pool'unu temizle
                        else:
                            sync_failed = True
                            self.log_ekle(f"[Sync] Dosya yuklenemedi (kuyruge eklendi): {d.get('name')}")

                    if total_pending > 0 and web_backend is not None:
                        if sync_failed:
                            web_backend.emit_upload_progress({
                                "active": False,
                                "stage": "error",
                                "file_name": "",
                                "file_index": total_pending,
                                "total_files": total_pending,
                                "loaded_bytes": 0,
                                "total_bytes": 0,
                                "percent": 0,
                            })
                        else:
                            web_backend.emit_upload_progress({
                                "active": False,
                                "stage": "done",
                                "file_name": "",
                                "file_index": total_pending,
                                "total_files": total_pending,
                                "loaded_bytes": 0,
                                "total_bytes": 0,
                                "percent": 100,
                            })

                    if modified:
                        self._flush_local_saves()

                    try:
                        self.drive.projeyi_yukle_veya_guncelle(p)
                    except Exception as e:
                        err_str = str(e)
                        if "ssl" in err_str.lower():
                            self.log_ekle("[Sync] Drive proje JSON güncelleme hatası (SSL).")
                        else:
                            self.log_ekle(f"[Sync] Drive proje JSON güncelleme hatası: {e}")

                    # Kuyruge ekle ki bir sonraki dongude devam etsin
                    if sync_failed:
                        self.pending_sync_queue.add(p["id"], action="sync_files")
                    else:
                        # Basariliysa kuyruktan cikar
                        self.pending_sync_queue.remove(p["id"], action="sync_files")

    def _proje_guncelle_sync(self, proje, ui_guncelle=False, is_critical_audit=False):
        """
        Updates RAM state and triggers saving with a Dual-Tier mechanism.
        """
        pid = proje.get("id")
        if not pid:
            return

        # 1. Update RAM state
        self.projeler[pid] = proje
        
        # Queue the project for saving
        self._pending_saves.add(pid)

        # 2. Dual-Tier Save Processing
        if is_critical_audit:
            # Bypass debounce, flush immediately for CFR 21 Part 11 / Audit Trail
            self._flush_local_saves()
        else:
            # Standard standard save (Start/Restart the 800ms debounce timer)
            if self._local_save_timer.isActive():
                self._local_save_timer.stop()
            self._local_save_timer.start(800)

        # 2b. Cloud JSON push tetigi (Ana Boşluk #1) — dosya sync blokundan
        #     BAGIMSIZDIR; gorev/deger degisimi de Drive'a gitsin diye.
        #     5 sn debounce ile tek worker, yalnizca proje JSON'u (hafif yol).
        self._schedule_project_json_push(pid)

        # 3. Lightweight UI Update
        if ui_guncelle:
            # Avoids heavy re-rendering and JSON dumping
            self._refresh_cards(self.ent_ara.text() if hasattr(self, 'ent_ara') else "")
            if hasattr(self, 'web_backend'):
                self.web_backend._send_dashboard_data(self._active_pid)
                
        # Cloud Sync
        if self.ayarlar.get("drive_api_aktif"):
            import threading
            # Check if there is any large file (> 10MB) that hasn't been uploaded yet
            has_large_pending_file = False
            for d in proje.get("dosyalar", []):
                if d.get("type") == "file" and not d.get("drive_id"):
                    f_path = d.get("path")
                    if f_path and os.path.exists(f_path) and os.path.getsize(f_path) > 10 * 1024 * 1024:
                        has_large_pending_file = True
                        break

            # Pending sync varsa da tetikle
            has_pending = any(
                e.get("project_id") == proje.get("id") and e.get("action") == "sync_files"
                for e in (self.pending_sync_queue.get_all() if hasattr(self, 'pending_sync_queue') else [])
            )

            if has_large_pending_file or has_pending:
                # GUARD: Zaten senkronizasyon calisiyorsa yeniden tetikleme
                if hasattr(self, '_sync_in_progress') and self._sync_in_progress:
                    return

                if self._sync_timer:
                    self._sync_timer.stop()
                self._sync_timer = QTimer(self)
                self._sync_timer.setSingleShot(True)

                def trigger_sync():
                    self._sync_in_progress = True
                    def run_sync():
                        t = threading.current_thread()
                        try:
                            self._sync_project_files_and_json(proje)
                        finally:
                            self._sync_in_progress = False
                            if hasattr(self, 'active_uploads') and t in self.active_uploads:
                                try: self.active_uploads.remove(t)
                                except ValueError: pass
                    t_thread = threading.Thread(target=run_sync, daemon=True)  # daemon=True: process kapatilirken thread de kapanir
                    self.active_uploads.append(t_thread)
                    try:
                        t_thread.start()
                    except Exception as e:
                        self._sync_in_progress = False
                        if t_thread in self.active_uploads:
                            try: self.active_uploads.remove(t_thread)
                            except ValueError: pass
                        self.log_ekle(f"[Sync] Sync thread baslatma hatasi: {e}")

                self._sync_timer.timeout.connect(trigger_sync)
                self._sync_timer.start(2000)

    def _flush_local_saves(self):
        """
        Thread-safe and zero-leakage method to flush pending saves to disk.
        """
        if not self._pending_saves:
            return
            
        # Snapshot the pending saves and clear the queue
        pending_pids = list(self._pending_saves)
        self._pending_saves.clear()

        def _write_and_sync():
            with self._io_lock:
                for pid in pending_pids:
                    if pid not in self.projeler:
                        continue
                        
                    proje_data = self.projeler[pid]
                    
                    # 1. Zero-Trust Encryption: Fetch Key -> Encrypt -> Wipe Key
                    try:
                        json_bytes = json.dumps(proje_data, ensure_ascii=False).encode('utf-8')
                        
                        encryption_on = self.ayarlar.get("sifreleme_aktif", True)
                        # Use local keyring manager to get PMK
                        pmk = self.keyring_mgr.get_pmk(pid) if encryption_on else None
                        if pmk:
                            from encryption import EncryptionManager
                            encrypted_data = EncryptionManager.encrypt_data(pmk, json_bytes)
                            del pmk # Explicitly wipe the key from memory
                            
                            enc_filename = f"LM_Project_{pid}.json.enc"
                            enc_path = os.path.join(PROJECTS_DIR, enc_filename)
                            
                            # Atomic Write for encrypted
                            temp_enc_path = enc_path + ".tmp"
                            with open(temp_enc_path, 'wb') as f:
                                f.write(encrypted_data)
                            os.replace(temp_enc_path, enc_path)

                            # ── Faz 5.5 madde 3: .enc/.json YARISI ──
                            # pull duz .json yazabildi ayni id icin; .enc
                            # guncellendikten sonra eski plain dosyayi sil ki
                            # yukleyici (en yeni mtime) yanlisini almasin.
                            plain_path = os.path.join(PROJECTS_DIR, f"LM_Project_{pid}.json")
                            if os.path.exists(plain_path):
                                try: os.remove(plain_path)
                                except OSError: pass
                            
                        else:
                            # Standard plain JSON save fallback if encryption not enabled for project
                            json_filename = f"LM_Project_{pid}.json"
                            json_path = os.path.join(PROJECTS_DIR, json_filename)
                            temp_json_path = json_path + ".tmp"
                            with open(temp_json_path, 'wb') as f:
                                f.write(json_bytes)
                            os.replace(temp_json_path, json_path)

                            # Plain yazildiysa eski .enc yarisi kalmasin
                            enc_path = os.path.join(PROJECTS_DIR, f"LM_Project_{pid}.json.enc")
                            if os.path.exists(enc_path):
                                try: os.remove(enc_path)
                                except OSError: pass
                            
                    except Exception as e:
                        print(f"Encryption/Write failed for {pid}: {e}")
                        continue 

                    # Yerel yazim tamamlandi → debounced Drive JSON itmesi
                    # (Ana Boşluk #1: gorev degisikligi Drive'a gider)
                    self._schedule_project_json_push(pid)

        # Mevcut flush devam ediyorsa atla (thread safe guard)
        if not hasattr(self, '_flush_running'):
            self._flush_running = False
        
        if self._flush_running:
            return
        
        self._flush_running = True
        def _run_and_unlock():
            try:
                _write_and_sync()
            finally:
                self._flush_running = False
        
        threading.Thread(target=_run_and_unlock, daemon=True).start()

    def apply_theme(self, name):
        set_theme(name); self.setStyleSheet(get_style()); self.ayarlar["tema"] = name

    def _ayarlar(self):
        if not hasattr(self, 'web_view'):
            return
        self.web_view.page().runJavaScript("switchView('ayarlar');")

    def _kilavuz(self):
        if not hasattr(self, 'web_view'):
            return
        self.web_view.page().runJavaScript("showGuideModal(true);")

    def _check_reminders(self):
        now = datetime.datetime.now()
        current_user = self.ayarlar.get("user_name", "").strip().lower()
        
        for pid, p in self.projeler.items():
            degisiklik_var = False
            for g in p.get("todo_list",[]):
                if g.get("completed"): continue
                due_str = g.get("due_date","")
                if not due_str: continue
                try: 
                    try:
                        due_time = datetime.datetime.strptime(due_str,"%Y-%m-%d %H:%M:%S")
                    except ValueError:
                        due_time = datetime.datetime.strptime(due_str,"%Y-%m-%d %H:%M")
                except Exception: continue
                
                # Assignee check
                assigned_to = g.get("assigned_to", [])
                if isinstance(assigned_to, str):
                    assigned_to = [s.strip() for s in assigned_to.split(",")]
                
                is_assigned = False
                if not assigned_to or len(assigned_to) == 0 or (len(assigned_to) == 1 and not assigned_to[0]):
                    is_assigned = True # Unassigned means visible to all
                else:
                    for a in assigned_to:
                        if current_user in a.strip().lower() or a.strip().lower() in current_user:
                            is_assigned = True
                            break
                            
                rems  = g.get("reminders",[])
                notif = g.get("notified",[])
                for r_code in rems:
                    if r_code in notif: continue
                    delta = {"1h": datetime.timedelta(hours=1), "1d": datetime.timedelta(days=1),
                             "1w":  datetime.timedelta(weeks=1), "1M": datetime.timedelta(days=30)}.get(r_code, datetime.timedelta())
                    
                    if now >= due_time - delta:
                        notif.append(r_code); g["notified"] = notif; degisiklik_var = True
                        if is_assigned:
                            try:
                                self.tray_icon.showMessage(
                                    f"Görev Hatırlatması - {p.get('ad', '')}",
                                    f"Bitiş: {due_str}\nGörev: {g.get('task')}",
                                    QSystemTrayIcon.Information,
                                    10000
                                )
                            except:
                                sistem_bildirimi(f"LabMate Hatırlatma - {p.get('ad', '')}", f"{r_code} Kaldı: {g.get('task')}")
                            self.log_ekle(f"Bildirim Gönderildi: {p.get('ad', '')} -> {g.get('task')}")
            
            if degisiklik_var: self._proje_guncelle_sync(p)

    def _run_eviction_loop(self):
        def _bg_evict():
            if not getattr(self, "drive", None) or not getattr(self.drive, "service", None): return
            import datetime, os
            now = datetime.datetime.now()
            for p in self.projeler.values():
                modified = False
                for entry in p.get("dosyalar", []):
                    if entry.get("type") == "file" and entry.get("storage_policy", "AUTO") == "AUTO" and not entry.get("is_evicted", False):
                        last_opened_str = entry.get("last_opened_at")
                        if not last_opened_str: continue
                        try:
                            last_opened = datetime.datetime.fromisoformat(last_opened_str)
                            if (now - last_opened).days > 7:
                                did = entry.get("drive_id")
                                if did:
                                    try:
                                        req = self.drive.service.files().get(fileId=did, fields="id")
                                        with self.drive._api_lock:
                                            res = self.drive._execute_with_timeout(req, timeout_seconds=30)
                                        if res is None:
                                            self.log_ekle(f"Bulut Doğrulama Hatası ({entry.get('name')}): API zaman aşımı")
                                            continue
                                        if res and "id" in res:
                                            local_path = entry.get("path")
                                            if local_path and os.path.exists(local_path):
                                                try:
                                                    os.remove(local_path)
                                                    entry["is_evicted"] = True
                                                    modified = True
                                                    self.log_ekle(f"Cache Eviction: {entry.get('name')} silindi.")
                                                except Exception as e:
                                                    self.log_ekle(f"Eviction Hatası ({entry.get('name')}): {e}")
                                    except Exception as e:
                                        self.log_ekle(f"Bulut Doğrulama Hatası ({entry.get('name')}): {e}")
                        except Exception:
                            pass
                if modified:
                    self._proje_guncelle_sync(p)
        import threading
        threading.Thread(target=_bg_evict, daemon=True).start()
