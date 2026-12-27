# -*- coding: utf-8 -*-
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
from core.dialogs_common import BaseDialog, ModernMessageBox
from core.ui_kit import make_btn, make_label, make_sep, SmoothScrollHelper
from core.theme import get_style, set_theme

class AyarlarDialog(BaseDialog):
    def __init__(self, ayarlar, drive, parent=None):
        super().__init__("Ayarlar", parent); self.resize(520, 620)
        self.ayarlar = ayarlar; self.drive = drive; self._header("Ayarlar (*)")
        
        self.scroll = QScrollArea()
        self.scroll.setWidgetResizable(True)
        self.scroll.setStyleSheet("QScrollArea { border: none; background: transparent; }")
        self.scroll_cont = QWidget()
        self.scroll_cont.setStyleSheet("background: transparent;")
        self.scroll_lay = QVBoxLayout(self.scroll_cont)
        self.scroll_lay.setContentsMargins(0, 0, 0, 0)
        self.scroll_lay.setSpacing(14)
        self.scroll.setWidget(self.scroll_cont)
        self.main_lay.addWidget(self.scroll, 1)
        SmoothScrollHelper.apply(self.scroll)

        from core.onboarding import ThemePreviewCard
        tema_frame = QFrame(); tema_frame.setObjectName("info_card"); tf_lay = QVBoxLayout(tema_frame)
        tf_lay.addWidget(make_label("Tema", bold=True)); tf_lay.addSpacing(10)
        preview_row = QHBoxLayout(); preview_row.setSpacing(20); preview_row.setAlignment(Qt.AlignCenter)
        self.dark_card  = ThemePreviewCard("dark",  "Karanlik", selected=(ayarlar.get("tema","dark")=="dark"))
        self.light_card = ThemePreviewCard("light", "Aydinlik", selected=(ayarlar.get("tema","dark")=="light"))
        self.dark_card.setFixedSize(200,170); self.light_card.setFixedSize(200,170)
        self.dark_card.selected_signal.connect(self._on_tema); self.light_card.selected_signal.connect(self._on_tema)
        preview_row.addWidget(self.dark_card); preview_row.addWidget(self.light_card)
        tf_lay.addLayout(preview_row); self.scroll_lay.addWidget(tema_frame)
        drv = QFrame(); drv.setObjectName("info_card"); dl = QVBoxLayout(drv)
        dl.addWidget(make_label("Google Drive Senkronizasyonu", bold=True))
        self.chk_drive = QCheckBox("Senkronizasyonu etkinleştir"); self.chk_drive.setChecked(ayarlar.get("drive_api_aktif",False)); dl.addWidget(self.chk_drive)
        b_login = make_btn("Google ile Giriş Yap", "btn_secondary")
        b_login.clicked.connect(lambda: ModernMessageBox.information(self,"Drive","Bağlandı!") if self.drive.giris_yap() else ModernMessageBox.warning(self,"Drive","Bağlanamadı."))
        dl.addWidget(b_login); self.scroll_lay.addWidget(drv)
        self.scroll_lay.addWidget(make_label("Senkronizasyon Sıklığı:"))
        self.cmb = QComboBox(); self.cmb.addItems(["Anlık","Kapatırken"]); self.cmb.setCurrentText(ayarlar.get("siklik","Anlık"))
        self.cmb.setView(QListView())
        self.cmb.wheelEvent = lambda event: event.ignore()
        self.scroll_lay.addWidget(self.cmb)
        # ── Dosya Paneli Modu ─────────────────────────────────────────────────
        dos_frame = QFrame(); dos_frame.setObjectName("info_card"); dos_lay = QVBoxLayout(dos_frame)
        dos_lay.addWidget(make_label("Dosya Paneli Modu", bold=True))
        dos_lay.addWidget(make_label("Projelerin Dosyalar sekmesinin görünüm şeklini seçin."))
        dos_lay.addSpacing(6)
        self.rb_agac   = QRadioButton("Dosya Ağacı  (varsayılan — sekme içinde ağaç görünümü)")
        self.rb_pencere = QRadioButton("Açılır Pencere  (LabMate menüsünden açılan dosya yöneticisi)")
        mevcut_mod = ayarlar.get("dosya_panel_modu", "agac")
        self.rb_agac.setChecked(mevcut_mod == "agac")
        self.rb_pencere.setChecked(mevcut_mod == "pencere")
        dos_lay.addWidget(self.rb_agac); dos_lay.addWidget(self.rb_pencere)
        self.scroll_lay.addWidget(dos_frame)

        # ── Donanım Hızlandırma (GPU) ─────────────────────────────────────────
        # Üç mod import.py'deki kademeli GPU katmanını besler:
        #   auto   → bayraklar açılır, çökme olursa crash-marker ile sessizce
        #            "kapali"ya düşer (12 saat cooldown)
        #   acik   → bayraklar açılır, fallback uygulanmaz
        #   kapali → bugünkü kararlı davranış (--disable-gpu ...)
        gpu_frame = QFrame(); gpu_frame.setObjectName("info_card"); gpu_lay = QVBoxLayout(gpu_frame)
        gpu_lay.addWidget(make_label("Donanım Hızlandırma (GPU)", bold=True))
        gpu_lay.addWidget(make_label("Arayüzün çiziminde donanım hızlandırmasını kullan. "
                                     "Kapasitesiz bilgisayarlarda 'Kapalı' seçeneği önerilir."))
        gpu_lay.addSpacing(6)
        self.rb_gpu_auto   = QRadioButton("Otomatik (önerilen)")
        self.rb_gpu_acik   = QRadioButton("Açık (hızlı)")
        self.rb_gpu_kapali = QRadioButton("Kapalı (kararlı)")
        _gpu_mod = ayarlar.get("gpu_hizlandirma", "auto")
        if _gpu_mod == "acik":
            self.rb_gpu_acik.setChecked(True)
        elif _gpu_mod == "kapali":
            self.rb_gpu_kapali.setChecked(True)
        else:
            self.rb_gpu_auto.setChecked(True)
        gpu_lay.addWidget(self.rb_gpu_auto)
        gpu_lay.addWidget(self.rb_gpu_acik)
        gpu_lay.addWidget(self.rb_gpu_kapali)
        gpu_lay.addSpacing(4)
        _gpu_not = make_label("Değişiklik uygulama yeniden başlatıldığında geçerli olur.")
        _gpu_not.setObjectName("content_subtitle")
        gpu_lay.addWidget(_gpu_not)
        self.scroll_lay.addWidget(gpu_frame)

        # ── Şifreleme Ayarı & Master Şifre Senkronizasyonu ────────────────────────
        enc_frame = QFrame(); enc_frame.setObjectName("info_card"); enc_lay = QVBoxLayout(enc_frame)
        enc_lay.addWidget(make_label("Güvenlik & Şifreleme", bold=True))
        enc_lay.addWidget(make_label("Dosyaların AES-256-GCM ile şifrelenmesini (ve harici editör monitörünü) aktif et."))
        self.chk_enc = QCheckBox("AES-256-GCM Şifreleme Aktif")
        self.chk_enc.setChecked(ayarlar.get("sifreleme_aktif", True))
        enc_lay.addWidget(self.chk_enc)
        
        enc_lay.addSpacing(6)
        enc_lay.addWidget(make_label("Ana Şifre (Mobil Senkronizasyonu İçin):", bold=True))
        enc_lay.addWidget(make_label("Android uygulaması ile aynı şifreyi giriniz. (Drive Cloud Zero-Knowledge Sync)"))
        
        pwd_row = QHBoxLayout()
        self.ent_pwd = QLineEdit()
        self.ent_pwd.setEchoMode(QLineEdit.Password)
        self.ent_pwd.setText(ayarlar.get("master_password_plain", ""))
        self.ent_pwd.setStyleSheet("QLineEdit { background-color: #111a30; border: 1px solid #1e2d4a; border-radius: 6px; padding: 8px; color: #e2e8f8; } QLineEdit:focus { border: 1px solid #4fdbc8; }")
        
        self.btn_sync_master = QPushButton("Giriş")
        self.btn_sync_master.setCursor(Qt.PointingHandCursor)
        self.btn_sync_master.setStyleSheet("""
            QPushButton { background: #4fdbc8; border: none; border-radius: 6px; color: #0a2a26; font-weight: bold; padding: 8px 16px; }
            QPushButton:hover { background: #3bc2af; }
        """)
        self.btn_sync_master.hide()
        
        def on_pwd_changed(text):
            self.btn_sync_master.setVisible(len(text) > 0)
        self.ent_pwd.textChanged.connect(on_pwd_changed)
        if self.ent_pwd.text(): self.btn_sync_master.show()
        
        def on_sync_master():
            pwd = self.ent_pwd.text().strip()
            if not pwd: return
            
            ans = ModernMessageBox.question(
                self, "Ana Şifre Senkronizasyonu",
                "<b>Şifrele:</b> Yerel bilgisayardaki anahtarları bu şifre ile kriptolayıp buluta yükler. (PC'den Mobili kuruyorsanız)<br><br>"
                "<b>Giriş Yap:</b> Buluttaki şifrelenmiş anahtarları çeker ve bu şifreyle çözüp bilgisayara kaydeder. (Mobilden PC'ye geçiyorsanız)",
                QMessageBox.Yes | QMessageBox.No | QMessageBox.Cancel, QMessageBox.Cancel
            )
            
            from encryption import CloudKeySyncManager
            import json, base64, io
            from googleapiclient.http import MediaIoBaseUpload
            import keyring
            
            if not getattr(self, "drive", None) or not getattr(self.drive, "service", None):
                sistem_bildirimi("Hata", "Önce Google Drive bağlantısı kurmalısınız.")
                return
                
            sync_mgr = CloudKeySyncManager(self.drive.service, drive_manager=self.drive)
            
            if ans == QMessageBox.Yes: # Şifrele
                # Yerel keyring'deki tüm PMK'leri alıp şifrele
                keys_data = {}
                parent_window = self.parent()
                if hasattr(parent_window, "projeler"):
                    from encryption import EncryptionManager
                    for pid in parent_window.projeler.keys():
                        pmk_hex = keyring.get_password("LabMate", pid)
                        if pmk_hex:
                            # PMK'yi Master Pwd ile şifrele
                            pmk_bytes = bytes.fromhex(pmk_hex)
                            encrypted_b64 = EncryptionManager.encrypt_with_password(pmk_bytes, pwd)
                            keys_data[pid] = encrypted_b64
                            
                # Upload to appDataFolder
                file_id = sync_mgr._get_sync_file_id()
                media = MediaIoBaseUpload(io.BytesIO(json.dumps(keys_data).encode()), mimetype='application/json')
                if file_id:
                    req = self.drive.service.files().update(fileId=file_id, media_body=media)
                    self.drive._execute_with_timeout(req, timeout_seconds=30)
                else:
                    req = self.drive.service.files().create(body={'name': 'keys_sync.json', 'parents': ['appDataFolder']}, media_body=media)
                    self.drive._execute_with_timeout(req, timeout_seconds=30)
                
                sistem_bildirimi("Başarılı", "Anahtarlarınız Master Şifre ile şifrelenip buluta yüklendi.")
                
            elif ans == QMessageBox.No: # Giriş Yap
                file_id = sync_mgr._get_sync_file_id()
                if not file_id:
                    sistem_bildirimi("Hata", "Bulutta yedeklenmiş anahtar bulunamadı.")
                    return
                keys_data = sync_mgr._read_sync_file(file_id)
                from encryption import EncryptionManager
                
                success_count = 0
                for pid, encrypted_b64 in keys_data.items():
                    try:
                        pmk_bytes = EncryptionManager.decrypt_with_password(encrypted_b64, pwd)
                        keyring.set_password("LabMate", pid, pmk_bytes.hex())
                        success_count += 1
                    except Exception as e:
                        print(f"[{pid}] Şifre çözme hatası: {e}")
                
                sistem_bildirimi("Başarılı", f"{success_count} adet anahtar buluttan indirilip çözüldü.")

        # Update message box button labels temporarily
        def custom_sync_click():
            # PyQt5 doesn't natively support custom button text in static methods easily without subclasses,
            # but we can hook it or just instruct the user.
            on_sync_master()
            
        self.btn_sync_master.clicked.connect(custom_sync_click)
        
        pwd_row.addWidget(self.ent_pwd)
        pwd_row.addWidget(self.btn_sync_master)
        enc_lay.addLayout(pwd_row)
        
        self.scroll_lay.addWidget(enc_frame)
        
        # ── Ortak Projeye Katıl ───────────────────────────────────────────────
        join_frame = QFrame(); join_frame.setObjectName("info_card"); join_lay = QVBoxLayout(join_frame)
        join_lay.addWidget(make_label("Ortak Projeye Katıl", bold=True))
        join_lay.addWidget(make_label("Arkadaşınızdan aldığınız tek kullanımlık proje katılım kodunu girin."))
        
        join_row = QHBoxLayout()
        self.ent_join_code = QLineEdit()
        self.ent_join_code.setPlaceholderText("Örn: TUEyYjo3ODk0NTY=")
        self.ent_join_code.setStyleSheet("QLineEdit { background-color: #111a30; border: 1px solid #1e2d4a; border-radius: 6px; padding: 8px; color: #e2e8f8; }")
        self.btn_join = QPushButton("Katıl")
        self.btn_join.setCursor(Qt.PointingHandCursor)
        self.btn_join.setStyleSheet("""
            QPushButton { background: #ff7675; border: none; border-radius: 6px; color: white; font-weight: bold; padding: 8px 16px; }
            QPushButton:hover { background: #d63031; }
        """)
        join_row.addWidget(self.ent_join_code)
        join_row.addWidget(self.btn_join)
        
        def on_join_project():
            code = self.ent_join_code.text().strip()
            if not code: return
            if not getattr(self, "drive", None) or not getattr(self.drive, "service", None):
                sistem_bildirimi("Uyarı", "Drive Girişi yapmalısınız.")
                return
            
            import base64
            try:
                decoded = base64.b64decode(code).decode()
                fid, otp = decoded.split("::")
            except Exception:
                sistem_bildirimi("Hata", "Geçersiz katılım kodu formatı.")
                return
                
            sistem_bildirimi("Katılım Başladı", "Drive üzerinde proje aranıyor ve şifreler çözülüyor...")

            # P1-7: parent_window UI thread'inde (buton slotundayken) alınır.
            # `QWidget.parent()` başka bir thread'ten çağrılamaz; worker'a
            # kapanış olarak verilir. Ayrıca `if files:` dalında tanımlandığı
            # için zarf bulunamadığında `hasattr(parent_window, ...)` NameError
            # fırlatıp katılımı sessizce öldürüyordu.
            parent_window = self.parent()

            def worker():
                def _log(mesaj):
                    # AyarlarDialog'ta log_ekle tanımlı değildir → ana pencereye
                    # yaz; o da yoksa konsola düş (worker asla ölmesin).
                    fn = getattr(parent_window, "log_ekle", None)
                    if callable(fn):
                        fn(mesaj)
                    else:
                        print(f"[Katılım] {mesaj}")

                res = self.drive.get_shared_project_json(fid)
                if not res:
                    _log("Erişim koduna ait dosya bulunamadı veya yetkiniz yok.")
                    return
                fn, json_data = res
                pid = json_data.get("id")
                if not pid: return

                # Zarfı (Envelope) bul ve şifreyi çöz — zarf YOKSA/eksikse bile
                # katılım proje JSON'unun indirilmesiyle sürer (hata yönetimi).
                q = f"'{fid}' in parents and name contains 'invite_' and name contains '.key' and trashed=false"
                req = self.drive.service.files().list(q=q, fields="files(id, name)")
                with self.drive._api_lock:
                    list_result = self.drive._execute_with_timeout(req, timeout_seconds=30)
                files = list_result.get("files", []) if list_result else []

                if files:
                    envelope_id = files[0]['id']
                    import io, json
                    from googleapiclient.http import MediaIoBaseDownload
                    request = self.drive.service.files().get_media(fileId=envelope_id)
                    fh = io.BytesIO()
                    downloader = MediaIoBaseDownload(fh, request)
                    done = False
                    while not done: _, done = downloader.next_chunk()
                    envelope = json.loads(fh.getvalue().decode())

                    from encryption import EncryptionManager
                    try:
                        pmk = EncryptionManager.unwrap_key(envelope, otp)
                        if hasattr(parent_window, "keyring_mgr"):
                            parent_window.keyring_mgr.sync_pmk(pid, pmk)
                            _log("PMK başarıyla çözüldü ve kaydedildi.")

                        # Zarf SİLİNMEZ — ikinci makinede PMK'nın da
                        # kurtarılabilmesi için korunur.
                        _log("Zarf korundu (yeniden kullanılabilir).")
                    except Exception as e:
                        _log(f"Şifre çözme hatası (OTP geçersiz olabilir): {e}")
                        return
                else:
                    _log("Zarf bulunamadı — katılım proje verisiyle sürdürülüyor.")

                if hasattr(parent_window, "projeler"):
                    parent_window.projeler[pid] = json_data
                    # proje_yerel_kaydet import.py'den globals() ile gelir;
                    # eski app0_8_1 importu kırıktı ve worker'ı öldürüyordu.
                    # Kayıt _proje_guncelle_sync debounce/save zincirinde.

                    # Let the main thread handle the UI update
                    QMetaObject.invokeMethod(parent_window, "_proje_guncelle_sync", Qt.QueuedConnection, Q_ARG(dict, json_data), Q_ARG(bool, True))
                    _log(f"Ortak projeye katılındı: {json_data.get('ad', 'Proj')}")
                else:
                    _log("Ana pencereye ulaşılamadı, proje bu oturuma eklenemedi.")
                    
            import threading
            threading.Thread(target=worker, daemon=True).start()
            self.ent_join_code.clear()

        self.btn_join.clicked.connect(on_join_project)
        join_lay.addLayout(join_row)
        self.scroll_lay.addWidget(join_frame)
        
        # ── Darwin 3.0 Evrensel Eğitim ───────────────────────────────────────
        gb_frame = QFrame(); gb_frame.setObjectName("info_card"); gb_lay = QVBoxLayout(gb_frame)
        gb_lay.addWidget(make_label("Darwin 3.0 Evrensel Eğitim (Global Brain)", bold=True))
        gb_lay.addWidget(make_label("Yüklediğiniz dökümanlar tüm projelerdeki Darwin'ler tarafından otomatik bilinir."))
        b_gb = make_btn("Evrensel Bilgi Dosyası Yükle (.pdf, .docx, vs.)", "btn_secondary")
        b_gb.clicked.connect(self._upload_global_brain)
        gb_lay.addWidget(b_gb)
        gb_lay.addSpacing(8)
        self.chk_rag_otomatik = QCheckBox("Otomatik RAG Eğitimi (Darwin'in dosyalardan ve konuşmalardan otomatik öğrenmesini etkinleştir)")
        self.chk_rag_otomatik.setChecked(ayarlar.get("rag_otomatik_egitim", False))
        gb_lay.addWidget(self.chk_rag_otomatik)
        self.scroll_lay.addWidget(gb_frame)

        # ── Uygulama Güncellemesi ─────────────────────────────────────────────
        upd_frame = QFrame(); upd_frame.setObjectName("info_card"); upd_lay = QVBoxLayout(upd_frame)
        upd_lay.addWidget(make_label("\U0001f504 UYGULAMA GÜNCELLEMESİ", bold=True))
        upd_lay.addWidget(make_label(f"Mevcut Sürüm: {APP_VERSION}"))
        upd_lay.addSpacing(8)

        # ── Manuel Güncelleme ──────────────────────────────────────────────────
        upd_lay.addWidget(make_label("Manuel Güncelleme", bold=True))
        man_row = QHBoxLayout()
        self.btn_select_zip = make_btn("Paket Dosyası Seç...", "btn_secondary")
        self.btn_select_zip.setCursor(Qt.PointingHandCursor)
        self.lbl_selected_zip = make_label("Hiçbir dosya seçilmedi")
        self.lbl_selected_zip.setObjectName("content_subtitle")
        self._selected_zip_path = None

        def _select_zip():
            path, _ = QFileDialog.getOpenFileName(
                self, "Güncelleme Paketi Seç", "",
                "Güncelleme Paketleri (*.zip *.tar.gz *.tgz);;ZIP Dosyaları (*.zip);;Tüm Dosyalar (*)"
            )
            if path:
                self._selected_zip_path = path
                self.lbl_selected_zip.setText(os.path.basename(path))
            else:
                self._selected_zip_path = None
                self.lbl_selected_zip.setText("Hiçbir dosya seçilmedi")

        self.btn_select_zip.clicked.connect(_select_zip)
        man_row.addWidget(self.btn_select_zip)
        man_row.addWidget(self.lbl_selected_zip, 1)
        upd_lay.addLayout(man_row)

        self.btn_manual_update = make_btn("Güncelle", "btn_primary")
        self.btn_manual_update.setCursor(Qt.PointingHandCursor)
        self.btn_manual_update.clicked.connect(self._on_manual_update)
        upd_lay.addWidget(self.btn_manual_update)
        upd_lay.addSpacing(6)

        # ── Otomatik Güncelleme ────────────────────────────────────────────────
        upd_lay.addWidget(make_label("Otomatik Güncelleme", bold=True))

        drive_row = QHBoxLayout()
        drive_row.addWidget(make_label("Google Drive Linki:"))
        self.ent_drive_link = QLineEdit()
        self.ent_drive_link.setPlaceholderText("https://drive.google.com/drive/folders/...")
        self.ent_drive_link.setStyleSheet("QLineEdit { background-color: #111a30; border: 1px solid #1e2d4a; border-radius: 6px; padding: 8px; color: #e2e8f8; } QLineEdit:focus { border: 1px solid #4fdbc8; }")
        drive_row.addWidget(self.ent_drive_link, 1)
        upd_lay.addLayout(drive_row)

        pwd_upd_row = QHBoxLayout()
        pwd_upd_row.addWidget(make_label("Güncelleme Şifresi:"))
        self.ent_update_pwd = QLineEdit()
        self.ent_update_pwd.setEchoMode(QLineEdit.Password)
        self.ent_update_pwd.setPlaceholderText("Güncelleme şifresi...")
        self.ent_update_pwd.setStyleSheet("QLineEdit { background-color: #111a30; border: 1px solid #1e2d4a; border-radius: 6px; padding: 8px; color: #e2e8f8; } QLineEdit:focus { border: 1px solid #4fdbc8; }")
        pwd_upd_row.addWidget(self.ent_update_pwd, 1)
        upd_lay.addLayout(pwd_upd_row)

        self.btn_auto_update = make_btn("Otomatik Güncelle", "btn_primary")
        self.btn_auto_update.setCursor(Qt.PointingHandCursor)
        self.btn_auto_update.clicked.connect(self._on_auto_update)
        upd_lay.addWidget(self.btn_auto_update)
        upd_lay.addSpacing(6)

        # ── Durum Alanı ───────────────────────────────────────────────────────
        self.lbl_update_status = make_label("Durum: Hazır")
        self.lbl_update_status.setObjectName("content_subtitle")
        upd_lay.addWidget(self.lbl_update_status)

        self.progress_update = QProgressBar()
        self.progress_update.setValue(0)
        self.progress_update.setTextVisible(True)
        self.progress_update.setFormat("%p%")
        self.progress_update.setFixedHeight(20)
        upd_lay.addWidget(self.progress_update)

        self.scroll_lay.addWidget(upd_frame)

        self.scroll_lay.addStretch(); self.scroll_lay.addWidget(make_sep())
        for txt in [f"Geliştirici: {DEV_NAME}", f"İletişim: {DEV_MAIL}", f"Versiyon: {APP_VERSION}"]:
            l = make_label(txt); l.setObjectName("content_subtitle"); self.scroll_lay.addWidget(l)
        self._btn_row("Kaydet"); self._selected_tema = ayarlar.get("tema","dark")

    def _on_tema(self, name):
        self._selected_tema = name
        self.dark_card.set_selected(name=="dark"); self.light_card.set_selected(name=="light")
        set_theme(name)
        if (app := QApplication.instance()): app.setStyleSheet(get_style())

    def _upload_global_brain(self):
        yollar, _ = QFileDialog.getOpenFileNames(self, "Evrensel Bilgi Yükle", "", "Belgeler (*.pdf *.docx *.doc *.txt *.csv *.xlsx *.md)")
        if not yollar: return
        try:
            import shutil
            # Ensure GLOBAL_BRAIN directory exists
            bg_dir = os.path.expanduser("~/.mali/labmate/brain_global_docs")
            os.makedirs(bg_dir, exist_ok=True)
            for y in yollar:
                dest = os.path.join(bg_dir, os.path.basename(y))
                shutil.copy2(y, dest)
            ModernMessageBox.information(self, "Başarılı", f"{len(yollar)} dosya Evrensel Beyin'e eklendi. Darwin dosyaları analiz edecek.")
        except Exception as e:
            ModernMessageBox.warning(self, "Hata", f"Dosyalar eklenirken hata oluştu: {e}")
    def get_data(self):
        mod = "pencere" if self.rb_pencere.isChecked() else "agac"
        if self.rb_gpu_acik.isChecked():
            gpu = "acik"
        elif self.rb_gpu_kapali.isChecked():
            gpu = "kapali"
        else:
            gpu = "auto"
        return {"drive_api_aktif": self.chk_drive.isChecked(), "siklik": self.cmb.currentText(),
                "tema": self._selected_tema, "dosya_panel_modu": mod,
                "sifreleme_aktif": self.chk_enc.isChecked(),
                "master_password_plain": self.ent_pwd.text().strip(),
                "rag_otomatik_egitim": self.chk_rag_otomatik.isChecked(),
                "gpu_hizlandirma": gpu}

    # ── Güncelleme Yardımcıları ────────────────────────────────────────────────
    def _on_manual_update(self):
        """ZIP dosyasından manuel güncelleme başlatır."""
        if not self._selected_zip_path:
            ModernMessageBox.warning(self, "Uyarı", "Lütfen önce bir ZIP dosyası seçin.")
            return

        # update_manager modülünü yükle
        try:
            import update_manager
        except ImportError:
            ModernMessageBox.warning(self, "Hata",
                "update_manager modülü bulunamadı.\nLütfen update.py dosyasının uygulama dizininde olduğundan emin olun.")
            return

        # Şifre doğrulama
        sifre = self.ent_update_pwd.text().strip()
        if not sifre:
            ModernMessageBox.warning(self, "Uyarı", "Lütfen güncelleme şifresini girin.")
            return

        self.lbl_update_status.setText("Durum: Şifre doğrulanıyor...")
        self.progress_update.setValue(10)

        # ── HATA 1 DÜZELTMESİ: Dosyayı aç, update.md'yi oku, 3 parametreli sifre_dogrula çağır ──
        try:
            dosya_adi = os.path.basename(self._selected_zip_path).lower()
            
            if dosya_adi.endswith(('.tar.gz', '.tgz')):
                # tar.gz için
                import tarfile as _tar_mod
                with tarfile.open(self._selected_zip_path, 'r:gz') as tf:
                    update_md_adi = None
                    for member in tf.getmembers():
                        if member.name.endswith('update.md'):
                            update_md_adi = member.name
                            break
                    if update_md_adi:
                        f = tf.extractfile(update_md_adi)
                        md_icerigi = f.read().decode('utf-8') if f else ""
                    else:
                        md_icerigi = ""
            else:
                # zip için
                import zipfile as _zip_mod
                with _zip_mod.ZipFile(self._selected_zip_path, 'r') as zf:
                    update_md_yolu = None
                    for name in zf.namelist():
                        if name.endswith('update.md'):
                            update_md_yolu = name
                            break
                    md_icerigi = zf.read(update_md_yolu).decode('utf-8') if update_md_yolu else ""

            dogru = update_manager.sifre_dogrula(
                os.path.basename(self._selected_zip_path), md_icerigi, sifre
            )
            if not dogru:
                self.lbl_update_status.setText("Durum: Şifre hatalı!")
                self.progress_update.setValue(0)
                ModernMessageBox.warning(self, "Hata", "Güncelleme şifresi hatalı.")
                return
        except Exception as e:
            self.lbl_update_status.setText(f"Durum: Şifre doğrulama hatası - {e}")
            self.progress_update.setValue(0)
            ModernMessageBox.warning(self, "Hata", f"Şifre doğrulama sırasında hata:\n{e}")
            return

        self.lbl_update_status.setText("Durum: Güncelleme yükleniyor...")
        self.progress_update.setValue(30)
        self.btn_manual_update.setEnabled(False)

        def worker():
            try:
                # ── HATA 2 DÜZELTMESİ: APP_PATH ve sifre de parametre olarak geçir ──
                update_hedef = None
                if sys.platform == "win32":
                    # Frozen'da APP_PATH yazılabilir olmayabilir (Program Files);
                    # kopya her zaman kullanıcı veri dizinine (BASE_DIR) alınır.
                    update_hedef = os.path.join(BASE_DIR, "update")
                    os.makedirs(update_hedef, exist_ok=True)
                elif os.path.exists(os.path.join(APP_PATH, "windows", "update")):
                    update_hedef = os.path.join(APP_PATH, "windows", "update")

                sonuc = update_manager.guncelleme_yukle(
                    self._selected_zip_path, APP_PATH, sifre,
                    progress_callback=self._update_progress_cb,
                    update_kopya_hedefi=update_hedef
                )
                # ── Staged update bitiş hook'u (başarılıysa UI reload + restart) ──
                QTimer.singleShot(0, lambda s=sonuc: self._update_sonrasi(s))
            except Exception as e:
                QTimer.singleShot(0, lambda: self._update_error(str(e)))

        threading.Thread(target=worker, daemon=True).start()

    def _on_auto_update(self):
        """Google Drive üzerinden otomatik güncelleme başlatır."""
        link = self.ent_drive_link.text().strip()
        sifre = self.ent_update_pwd.text().strip()

        if not link:
            ModernMessageBox.warning(self, "Uyarı", "Lütfen Google Drive linkini girin.")
            return
        if not sifre:
            ModernMessageBox.warning(self, "Uyarı", "Lütfen güncelleme şifresini girin.")
            return

        # update_manager modülünü yükle
        try:
            import update_manager
        except ImportError:
            ModernMessageBox.warning(self, "Hata",
                "update_manager modülü bulunamadı.\nLütfen update.py dosyasının uygulama dizininde olduğundan emin olun.")
            return

        self.lbl_update_status.setText("Durum: Paket indiriliyor...")
        self.progress_update.setValue(5)
        self.btn_auto_update.setEnabled(False)

        def worker():
            try:
                # Geçici dizin oluştur (hedef_klasor zorunlu parametre)
                import tempfile as _temp_mod
                hedef_klasor = os.path.join(_temp_mod.gettempdir(), "labmate_update")
                os.makedirs(hedef_klasor, exist_ok=True)

                zip_path = update_manager.guncelleme_paketi_indir(
                    link, hedef_klasor, progress_callback=self._update_progress_cb
                )
                if not zip_path:
                    QTimer.singleShot(0, lambda: self._update_error("İndirme başarısız oldu."))
                    return

                QTimer.singleShot(0, lambda: self.lbl_update_status.setText("Durum: Şifre doğrulanıyor..."))
                QTimer.singleShot(0, lambda: self.progress_update.setValue(60))

                # ── HATA 1 DÜZELTMESİ: Dosyayı aç, update.md'yi oku, 3 parametreli sifre_dogrula çağır ──
                dosya_adi_auto = os.path.basename(zip_path).lower()
                
                if dosya_adi_auto.endswith(('.tar.gz', '.tgz')):
                    # tar.gz için
                    import tarfile as _tar_mod
                    with tarfile.open(zip_path, 'r:gz') as tf:
                        update_md_adi = None
                        for member in tf.getmembers():
                            if member.name.endswith('update.md'):
                                update_md_adi = member.name
                                break
                        if update_md_adi:
                            f = tf.extractfile(update_md_adi)
                            md_icerigi = f.read().decode('utf-8') if f else ""
                        else:
                            md_icerigi = ""
                else:
                    # zip için
                    import zipfile as _zip_mod
                    with _zip_mod.ZipFile(zip_path, 'r') as zf:
                        update_md_yolu = None
                        for name in zf.namelist():
                            if name.endswith('update.md'):
                                update_md_yolu = name
                                break
                        md_icerigi = zf.read(update_md_yolu).decode('utf-8') if update_md_yolu else ""

                dogru = update_manager.sifre_dogrula(
                    os.path.basename(zip_path), md_icerigi, sifre
                )
                if not dogru:
                    QTimer.singleShot(0, lambda: self._update_error("Şifre hatalı!"))
                    return

                QTimer.singleShot(0, lambda: self.lbl_update_status.setText("Durum: Güncelleme yükleniyor..."))
                QTimer.singleShot(0, lambda: self.progress_update.setValue(70))

                # ── HATA 2 DÜZELTMESİ: APP_PATH ve sifre de parametre olarak geçir ──
                update_hedef = None
                if sys.platform == "win32":
                    # Frozen'da APP_PATH yazılabilir olmayabilir (Program Files);
                    # kopya her zaman kullanıcı veri dizinine (BASE_DIR) alınır.
                    update_hedef = os.path.join(BASE_DIR, "update")
                    os.makedirs(update_hedef, exist_ok=True)
                elif os.path.exists(os.path.join(APP_PATH, "windows", "update")):
                    update_hedef = os.path.join(APP_PATH, "windows", "update")

                sonuc = update_manager.guncelleme_yukle(
                    zip_path, APP_PATH, sifre,
                    progress_callback=self._update_progress_cb,
                    update_kopya_hedefi=update_hedef
                )
                # ── Staged update bitiş hook'u (başarılıysa UI reload + restart) ──
                QTimer.singleShot(0, lambda s=sonuc: self._update_sonrasi(s))
            except Exception as e:
                QTimer.singleShot(0, lambda: self._update_error(str(e)))

        threading.Thread(target=worker, daemon=True).start()

    def _update_progress_cb(self, *args):
        """Güncelleme ilerleme callback'i — thread-safe.
        update_manager.py yeni format: progress_callback(percent: int, message: str)
        Eski format: progress_callback(message: str) — backward uyumlu
        """
        if len(args) == 2:
            # Yeni format: (percent, message)
            percent, msg = args
            msg_str = str(msg)
            val = int(percent) if isinstance(percent, (int, float)) else 0
            QTimer.singleShot(0, lambda: self.lbl_update_status.setText(f"Durum: {msg_str}"))
            QTimer.singleShot(0, lambda: self.progress_update.setValue(val))
        elif len(args) == 1:
            message = args[0]
            if isinstance(message, (int, float)):
                val = int(message)
                QTimer.singleShot(0, lambda: self.progress_update.setValue(val))
            else:
                msg_str = str(message)
                QTimer.singleShot(0, lambda: self.lbl_update_status.setText(f"Durum: {msg_str}"))

    def _update_error(self, msg):
        """Güncelleme hata durumunu işler."""
        self.lbl_update_status.setText(f"Hata: {msg}")
        self.progress_update.setValue(0)
        self.btn_manual_update.setEnabled(True)
        self.btn_auto_update.setEnabled(True)
        ModernMessageBox.warning(self, "Güncelleme Hatası", msg)

    def _update_sonrasi(self, sonuc):
        """guncelleme_yukle sonucunu işler (UI thread'de çağrılmalı).

        - Başarısızsa hata dialogu gösterir.
        - Başarılı ve ui_changed ise ana web_view'ı anında reload eder (restartsız).
        - Başarılı ve python_changed ise restart dialoguna "Python modülleri
          restart'ta etkinleşecek" notu eklenir.
        """
        if not isinstance(sonuc, dict) or not sonuc.get("basarili"):
            hata = ""
            if isinstance(sonuc, dict):
                hata = sonuc.get("hata") or sonuc.get("mesaj") or ""
            self._update_error(hata or "Güncelleme başarısız oldu.")
            return

        ui_changed = bool(sonuc.get("ui_changed"))
        python_changed = bool(sonuc.get("python_changed"))
        backup_yolu = sonuc.get("backup_yolu", "")

        if ui_changed:
            self._web_view_yenile()

        self._show_restart_dialog(backup_yolu=backup_yolu, python_degisti=python_changed)

    def _web_view_yenile(self):
        """Ana pencerenin web_view'ini guard'lı olarak yeniden yükler.

        web_view henüz lazy-load edilmemişse sessizce atlar; restart
        dialogu zaten Python değişikliklerini kapsar.
        """
        try:
            from PyQt5.QtWidgets import QApplication
            from PyQt5.QtWebEngineWidgets import QWebEngineView

            hedef_web_view = None

            # 1) Parent zincirinde web_view barındıran pencereyi bul
            p = self.parent()
            while p is not None:
                wv = getattr(p, "web_view", None)
                if wv is not None:
                    hedef_web_view = wv
                    break
                p = p.parent() if hasattr(p, "parent") else None

            # 2) Aktif pencere / tüm top-level pencerelerde ara
            if hedef_web_view is None:
                aw = QApplication.activeWindow()
                if aw is not None:
                    wv = getattr(aw, "web_view", None)
                    if wv is not None:
                        hedef_web_view = wv
                    else:
                        for child in aw.findChildren(QWebEngineView):
                            hedef_web_view = child
                            break
            if hedef_web_view is None:
                for w in QApplication.topLevelWidgets():
                    wv = getattr(w, "web_view", None)
                    if wv is not None:
                        hedef_web_view = wv
                        break

            if hedef_web_view is not None:
                hedef_web_view.reload()
                self.lbl_update_status.setText(
                    "Durum: Arayüz dosyaları güncellendi — sayfa yenilendi."
                )
            else:
                self.lbl_update_status.setText(
                    "Durum: UI güncellendi (web_view henüz hazır değil — restart gerekli)."
                )
        except Exception:
            # Guard'lı: reload başarısız olsa bile restart dialogu akışı sürer
            pass

    def _show_restart_dialog(self, sure=20, backup_yolu=None, python_degisti=False):
        """Güncelleme sonrası restart diyalogu gösterir.
        backup_yolu: Geri alma işlemi için yedek klasör yolu (opsiyonel).
        python_degisti: Python modülleri değiştiyse ek bilgi notu gösterilir.
        """
        self.lbl_update_status.setText("Durum: Güncelleme başarıyla tamamlandı!")
        self.progress_update.setValue(100)
        self.btn_manual_update.setEnabled(True)
        self.btn_auto_update.setEnabled(True)

        restart_dialog = QDialog(self)
        restart_dialog.setWindowTitle("Yeniden Başlatma")
        restart_dialog.setModal(True)
        restart_dialog.setFixedSize(380, 230 if python_degisti else 200)
        restart_dialog.setStyleSheet(self.styleSheet())

        lay = QVBoxLayout(restart_dialog)
        lay.setSpacing(12)
        lay.setContentsMargins(24, 24, 24, 24)

        lay.addWidget(make_label("Güncelleme başarıyla tamamlandı!", bold=True))
        if python_degisti:
            lay.addWidget(make_label("Python modülleri restart'ta etkinleşecek."))
        lay.addWidget(make_label("Uygulama yeniden başlatılacak."))
        lay.addSpacing(4)

        lbl_countdown = make_label(f"Kalan süre: {sure} saniye", bold=True, size=12)
        lay.addWidget(lbl_countdown)

        progress_restart = QProgressBar()
        progress_restart.setMaximum(sure)
        progress_restart.setValue(sure)
        progress_restart.setFixedHeight(16)
        progress_restart.setTextVisible(False)
        lay.addWidget(progress_restart)

        def restart_app():
            restart_dialog.accept()
            # Uygulamayı yeniden başlat (frozen/kaynak ayrımı update_manager'da)
            import update_manager as _um
            _um.restart_app()

        def geri_al():
            """Güncelleme geri alma işlemini başlatır — thread-safe."""
            restart_dialog.accept()
            if backup_yolu:
                # ── HATA 3 DÜZELTMESİ: update_manager.geri_al() çağır ──
                def _geri_al_islemi():
                    try:
                        import update_manager as _um
                        basarili = _um.geri_al(backup_yolu, APP_PATH)
                        if basarili:
                            QTimer.singleShot(0, lambda: ModernMessageBox.information(
                                self, "Geri Alma",
                                "Güncelleme başarıyla geri alındı.\nUygulama yeniden başlatılmalı."))
                        else:
                            QTimer.singleShot(0, lambda: ModernMessageBox.warning(
                                self, "Geri Alma Hatası", "Geri alma işlemi başarısız oldu."))
                    except Exception as e:
                        QTimer.singleShot(0, lambda err=str(e): ModernMessageBox.warning(
                            self, "Geri Alma Hatası", f"Geri alma sırasında hata:\n{err}"))

                threading.Thread(target=_geri_al_islemi, daemon=True).start()
            else:
                ModernMessageBox.warning(self, "Güncelleme",
                    "Güncelleme tamamlandı ancak yeniden başlatma zaman aşımına uğradı.\n"
                    "Lütfen uygulamayı manuel olarak yeniden başlatın.")

        btn_restart = make_btn("Tamam (Hemen Yeniden Başlat)", "btn_primary")
        btn_restart.setCursor(Qt.PointingHandCursor)
        btn_restart.clicked.connect(restart_app)
        lay.addWidget(btn_restart)

        # Geri sayım timer'ı
        timer = QTimer(restart_dialog)
        remaining = [sure]

        def tick():
            remaining[0] -= 1
            if remaining[0] <= 0:
                timer.stop()
                geri_al()
                return
            lbl_countdown.setText(f"Kalan süre: {remaining[0]} saniye")
            progress_restart.setValue(remaining[0])

        timer.timeout.connect(tick)
        timer.start(1000)

        restart_dialog.exec_()


class EmergencyDialog(BaseDialog):
    def __init__(self, parent=None):
        super().__init__("Acil Durum Bildirimi", parent)
        self.resize(400, 350)
        self._header("ACİL DURUM (EMERGENCY)", "Durumu belirtin. Tüm üyelere bildirim gidecek.")
        self.main_lay.addWidget(make_label("Aciliyet Tipi:", bold=True))
        self.cmb_tip = QComboBox()
        self.cmb_tip.addItems(["Yangın/Patlama", "Kimyasal Dökülme", "Biyolojik Tehlike", "Tıbbi Acil Durum", "Güvenlik İhlali", "Diğer"])
        self.main_lay.addWidget(self.cmb_tip)
        self.main_lay.addWidget(make_label("Konum/Laboratuvar:", bold=True))
        self.ent_konum = QLineEdit(); self.ent_konum.setPlaceholderText("Örn: Lab 3...")
        self.main_lay.addWidget(self.ent_konum)
        self.main_lay.addWidget(make_label("Açıklama / Mesaj:", bold=True))
        self.txt_mesaj = QTextEdit(); self.txt_mesaj.setPlaceholderText("Kısaca açıklayın...")
        self.main_lay.addWidget(self.txt_mesaj)
        btn_gonder = make_btn("ACİL BİLDİRİM GÖNDER", "btn_danger")
        btn_gonder.setStyleSheet("background-color: #ff4d4f; color: white; font-weight: bold; padding: 12px; border-radius: 6px;")
        btn_gonder.clicked.connect(self.accept)
        self.main_lay.addWidget(btn_gonder)
        
    def get_data(self):
        import datetime
        return {
            "tip": self.cmb_tip.currentText(),
            "konum": self.ent_konum.text().strip(),
            "mesaj": self.txt_mesaj.toPlainText().strip(),
            "tarih": datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        }
