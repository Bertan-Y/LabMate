# -*- coding: utf-8 -*-
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})

from core.dialogs_common import BaseDialog, ModernMessageBox
from core.ui_kit import make_btn
from core.theme import get_style
from core.revisions import DosyaGecmisiDialog
from core.dialogs_project import TabloOlusturucuDialog

# ══════════════════════════════════════════════════════════════════════════════
#  DOSYA YÖNETİCİSİ DİYALOĞU (Açılır Pencere Modu)
# ══════════════════════════════════════════════════════════════════════════════
class DosyaYoneticisiDialog(BaseDialog):
    """
    Windows Gezgini Stili Dosya Yöneticisi.
    - Mevcut klasörün içeriğini düz liste olarak gösterir.
    - Klasöre tıklayınca AYNI pencerede navigasyon yapar (yeni pencere açılmaz).
    - Dosyaya tıklayınca OS varsayılan uygulamasıyla açar.
    - Breadcrumb adres çubuğu + Geri butonu.
    """

    FILE_ICONS = {
        "pdf": "📄", "xls": "📊", "xlsx": "📊", "csv": "📊", "ods": "📊",
        "doc": "📝", "docx": "📝", "odt": "📝", "rtf": "📝", "py": "🐍",
        "txt": "📝", "md": "📝", "log": "📝", "json": "🔧", "xml": "🔧",
        "html": "🌐", "css": "🎨", "js": "⚙", "ts": "⚙",
        "png": "🖼", "jpg": "🖼", "jpeg": "🖼", "gif": "🖼",
        "webp": "🖼", "svg": "🖼", "bmp": "🖼", "tif": "🖼", "tiff": "🖼",
        "mp4": "🎥", "avi": "🎥", "mkv": "🎥", "mov": "🎥",
        "mp3": "🎵", "wav": "🎵", "m4a": "🎵", "flac": "🎵",
        "zip": "🗜", "rar": "🗜", "7z": "🗜", "tar": "🗜", "gz": "🗜",
        "ppt": "📽", "pptx": "📽", "ipynb": "🐍",
    }

    def __init__(self, proje, app, start_folder_id="", parent=None):
        super().__init__(f"Dosya Yöneticisi — {proje['ad']}", parent)
        self.p = proje; self.app = app
        # Gezinme yığını: her eleman (folder_id, folder_name)
        self._nav = [("", proje["ad"])]   # kök
        self.resize(980, 640)
        self.setMinimumSize(700, 440)

        # ── Adres Çubuğu ──────────────────────────────────────────────────
        nav_row = QHBoxLayout(); nav_row.setSpacing(8)
        self.btn_geri = make_btn("◄ Geri", "btn_secondary")
        self.btn_geri.setEnabled(False); self.btn_geri.clicked.connect(self._geri)
        nav_row.addWidget(self.btn_geri)
        self.lbl_adres = QLabel()
        self.lbl_adres.setStyleSheet("padding: 4px 10px; border-radius:6px; font-weight:600;")
        nav_row.addWidget(self.lbl_adres, 1)
        self.ent_ara = QLineEdit(); self.ent_ara.setPlaceholderText("🔍 Ara...")
        self.ent_ara.setMaximumWidth(220); self.ent_ara.textChanged.connect(self._yenile)
        nav_row.addWidget(self.ent_ara)
        self.main_lay.addLayout(nav_row)

        # ── Araç Çubuğu ───────────────────────────────────────────────────
        tb = QHBoxLayout(); tb.setSpacing(6)
        for txt, fn in [("+ Klasör", self._klasor_ekle),
                        ("+ Dosya",  self._dosya_ekle),
                        ("+ Tablo",  self._tablo_olustur)]:
            b = make_btn(txt, "btn_secondary"); b.clicked.connect(fn); tb.addWidget(b)
        tb.addStretch()
        self.main_lay.addLayout(tb)

        # ── Dosya Listesi ─────────────────────────────────────────────────
        self.list_w = QListWidget()
        self.list_w.setAlternatingRowColors(False)
        self.list_w.setSpacing(1)
        self.list_w.setStyleSheet(
            "QListWidget { background: #1e2130; color: #dee1f0; border: 1px solid #3a3f55; border-radius: 8px; }"
            "QListWidget::item { padding: 8px 6px; border-radius: 5px; background: transparent; }"
            "QListWidget::item:alternate { background: rgba(255,255,255,0.03); }"
            "QListWidget::item:hover { background: rgba(0,212,170,0.12); }"
            "QListWidget::item:selected { background: rgba(0,212,170,0.25); color: #ffffff; font-weight: bold; }"
        )
        self.list_w.setContextMenuPolicy(Qt.CustomContextMenu)
        self.list_w.customContextMenuRequested.connect(self._menu)
        self.list_w.itemClicked.connect(self._tikla)
        self.main_lay.addWidget(self.list_w, 1)

        # ── Alt Çubuk ─────────────────────────────────────────────────────
        bot = QHBoxLayout()
        self.lbl_durum = QLabel(); self.lbl_durum.setObjectName("content_subtitle")
        bot.addWidget(self.lbl_durum, 1)
        kapat = make_btn("Kapat", "btn_primary"); kapat.clicked.connect(self.accept)
        bot.addWidget(kapat)
        self.main_lay.addLayout(bot)

        # Başlangıç klasörüne git
        if start_folder_id:
            entry = next((d for d in self.p.get("dosyalar", [])
                          if d["id"] == start_folder_id and d["type"] == "folder"), None)
            if entry:
                self._nav.append((start_folder_id, entry["name"]))
        self._yenile()

    # ── Adres çubuğunu güncelle ───────────────────────────────────────────
    def _adres_guncelle(self):
        path = " › ".join(name for _, name in self._nav)
        self.lbl_adres.setText(f"📂  {path}")
        self.setWindowTitle(f"Dosya Yöneticisi — {self._nav[-1][1]}")
        self.btn_geri.setEnabled(len(self._nav) > 1)

    # ── Mevcut klasörü listele ─────────────────────────────────────────────
    def _yenile(self):
        self.list_w.clear()
        pid = self._nav[-1][0]
        ara = self.ent_ara.text()
        dosyalar = [d for d in self.p.get("dosyalar", []) if d.get("parent", "") == pid]
        klasorler = sorted([d for d in dosyalar if d["type"] == "folder"], key=lambda x: x["name"].lower())
        dosya_lst = sorted([d for d in dosyalar if d["type"] == "file"],   key=lambda x: x["name"].lower())
        sayi = 0
        for d in klasorler + dosya_lst:
            if ara and not esnek_eslesir_mi(ara, d["name"]): continue
            ext  = d["name"].rsplit(".", 1)[-1].lower() if "." in d["name"] else ""
            icon = "📁" if d["type"] == "folder" else self.FILE_ICONS.get(ext, "📄")
            tur  = "Klasör" if d["type"] == "folder" else (ext.upper() or "Dosya")
            row_item = QListWidgetItem(f"  {icon}  {d['name']}")
            row_item.setToolTip(f"Tür: {tur}\nYol: {d.get('path', '(referans yok)')}")
            row_item.setData(Qt.UserRole,     d["id"])
            row_item.setData(Qt.UserRole + 1, d["type"])
            self.list_w.addItem(row_item)
            sayi += 1
        self._adres_guncelle()
        self.lbl_durum.setText(f"{sayi} öğe" + (f"  ('{ara}' için)" if ara else ""))

    # ── Tıklama: klasör → içine gir, dosya → aç ───────────────────────────
    def _tikla(self, row_item):
        did   = row_item.data(Qt.UserRole)
        tip   = row_item.data(Qt.UserRole + 1)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry: return
        if tip == "folder":
            self._nav.append((did, entry["name"]))
            self.ent_ara.clear()
            self._yenile()
        else:
            self._ac_os(entry.get("path", ""))

    # ── Geri ──────────────────────────────────────────────────────────────
    def _geri(self):
        if len(self._nav) > 1:
            self._nav.pop()
            self.ent_ara.clear()
            self._yenile()

    # ── OS ile dosya aç ───────────────────────────────────────────────────
    def _ac_os(self, yol):
        if not yol or not _safe_open(yol, self): return
        
        if yol.lower().endswith(".tex"):
            from latex_editor import LaTeXEditorWindow
            if not hasattr(self.app, "active_latex_editors"):
                self.app.active_latex_editors = {}
            abs_yol = os.path.abspath(yol)
            if abs_yol in self.app.active_latex_editors:
                self.app.active_latex_editors[abs_yol].raise_()
                self.app.active_latex_editors[abs_yol].activateWindow()
            else:
                editor = LaTeXEditorWindow(parent=self.app, file_path=yol, project_data=self.p)
                self.app.active_latex_editors[abs_yol] = editor
                editor.show()
            return
            
        import subprocess
        try:
            if IS_WINDOWS: os.startfile(yol)
            elif IS_MAC:   subprocess.Popen(["open", yol])
            else:          subprocess.Popen(["xdg-open", yol])
        except Exception as e:
            ModernMessageBox.warning(self, "Hata", f"Dosya açılamadı:\n{e}")

    # ── Sağ tık menüsü ────────────────────────────────────────────────────
    def _menu(self, pos):
        row_item = self.list_w.itemAt(pos)
        if not row_item: return
        did   = row_item.data(Qt.UserRole)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry: return
        
        menu  = QMenu(self); menu.setStyleSheet(get_style())
        
        a_ac    = menu.addAction("📂  Aç / Gir")
        a_indir = menu.addAction("⬇  İndir")
        a_indir.setEnabled(bool(entry.get("path")))
        
        menu.addSeparator()
        
        a_force_local = None
        a_force_cloud = None
        if entry["type"] == "file":
            a_force_local = menu.addAction("💻  Sadece Yerelde")
            a_force_local.setCheckable(True)
            a_force_local.setChecked(entry.get("storage_policy") == "FORCE_LOCAL")
            
            a_force_cloud = menu.addAction("☁️  Sadece Bulutta")
            a_force_cloud.setCheckable(True)
            a_force_cloud.setChecked(entry.get("storage_policy") == "FORCE_CLOUD")
            
            menu.addSeparator()
            
        a_ren  = menu.addAction(f"{_ico('rename')}  Yeniden Adlandır")
        a_move = menu.addAction(f"{_ico('move')}  Taşı")
        
        a_detay = menu.addAction("ℹ️  Detay")
        a_gecmis = menu.addAction("🕒  Sürüm Geçmişi")
        a_yorum = menu.addAction("💬  Yorumlar")
        
        menu.addSeparator()
        
        a_unlock = None
        if entry["type"] == "file":
            lock_name = f"~{entry.get('name', '')}.lock"
            if self.app.active_locks.get(lock_name):
                a_unlock = menu.addAction("🔓  Kilidi Zorla Kır (Force Unlock)")
                menu.addSeparator()
                
        a_del = menu.addAction(f"{_ico('delete')}  Sil")
        
        act = menu.exec_(self.list_w.viewport().mapToGlobal(pos))
        if not act: return
        
        p = self.parent() # ProjeDetayPanel instance
        
        if act == a_ac:
            self._tikla(row_item)
        elif act == a_indir:
            if p and hasattr(p, '_dos_indir_by_id'): p._dos_indir_by_id(did)
            else: self._indir(entry)
        elif a_force_local and act == a_force_local:
            if p and hasattr(p, '_force_local'):
                if a_force_local.isChecked(): p._force_local(entry)
                else:
                    entry["storage_policy"] = "AUTO"
                    self.app._proje_guncelle_sync(self.p)
                p._yenile_dosya_gorunumu()
            self._yenile()
        elif a_force_cloud and act == a_force_cloud:
            if p and hasattr(p, '_force_cloud'):
                if a_force_cloud.isChecked(): p._force_cloud(entry)
                else:
                    entry["storage_policy"] = "AUTO"
                    self.app._proje_guncelle_sync(self.p)
                p._yenile_dosya_gorunumu()
            self._yenile()
        elif act == a_ren:
            if p and hasattr(p, '_dos_yeniden_adlandir_by_id'): p._dos_yeniden_adlandir_by_id(did)
            else: self._yeniden_adlandir(entry)
            self._yenile()
        elif act == a_move:
            if p and hasattr(p, '_dos_tasi_by_id'): p._dos_tasi_by_id(did)
            self._yenile()
        elif act == a_detay:
            if p and hasattr(p, '_dos_detay_goster'): p._dos_detay_goster(entry)
        elif act == a_gecmis:
            try:
                dlg = DosyaGecmisiDialog(self.app, entry, self)
                dlg.exec_()
            except Exception as e:
                import traceback
                traceback.print_exc()
                ModernMessageBox.warning(self, "Hata Geçmiş", str(e))
        elif act == a_yorum:
            if p and hasattr(p, '_dos_yorum_ekle'): p._dos_yorum_ekle(entry)
            self._yenile()
        elif a_unlock and act == a_unlock:
            if p and hasattr(p, '_force_unlock'): p._force_unlock(entry)
            self._yenile()
        elif act == a_del:
            if p and hasattr(p, '_dos_sil_by_id'): p._dos_sil_by_id(did)
            else: self._sil(entry)
            self._yenile()

    # ── İndir ─────────────────────────────────────────────────────────────
    def _indir(self, entry):
        import shutil
        if not entry or not entry.get("path"): return
        kaynak = entry["path"]
        if not os.path.exists(kaynak):
            ModernMessageBox.warning(self, "Hata", f"Dosya bulunamadı:\n{kaynak}"); return
        if entry["type"] == "folder":
            hedef_dir = QFileDialog.getExistingDirectory(self, "İndirilecek Klasörü Seç")
            if not hedef_dir: return
            hedef = os.path.join(hedef_dir, os.path.basename(kaynak))
            if os.path.exists(hedef):
                if ModernMessageBox.question(self, "Üzerine Yaz",
                    f"'{os.path.basename(hedef)}' mevcut. Üzerine yazılsın mı?",
                    QMessageBox.Yes|QMessageBox.No) != QMessageBox.Yes: return
                shutil.rmtree(hedef)
            try: shutil.copytree(kaynak, hedef); ModernMessageBox.information(self, "İndirildi", f"Kopyalandı:\n{hedef}")
            except Exception as e: ModernMessageBox.warning(self, "Hata", f"Kopyalanamadı:\n{e}")
        else:
            ext = os.path.splitext(entry["name"])[1]
            hedef, _ = QFileDialog.getSaveFileName(self, "Kayıt Yerini Seç",
                os.path.join(os.path.expanduser("~"), entry["name"]),
                f"Dosyalar (*{ext});;Tüm Dosyalar (*)")
            if not hedef: return
            try: import shutil; shutil.copy2(kaynak, hedef); ModernMessageBox.information(self, "İndirildi", f"Kaydedildi:\n{hedef}")
            except Exception as e: ModernMessageBox.warning(self, "Hata", f"Kopyalanamadı:\n{e}")

    # ── Yeniden Adlandır ──────────────────────────────────────────────────
    def _yeniden_adlandir(self, entry):
        if not entry: return
        yeni, ok = QInputDialog.getText(self, "Yeniden Adlandır", "Yeni ad:",
                                        QLineEdit.Normal, entry["name"])
        if ok and yeni.strip():
            eski = entry["name"]
            entry["name"] = _sanitize_name(yeni.strip())
            self.app.audit_log_ekle(self.p['id'], f"'{eski}' ismi '{entry['name']}' olarak değiştirildi.", action="DOSYA_YENIDEN_ADLANDIRMA", target=entry['name'])
            self.app._proje_guncelle_sync(self.p); self._yenile()

    # ── Sil (rekürsif) ────────────────────────────────────────────────────
    def _sil(self, entry):
        if not entry: return
        tip = "klasör ve tüm içeriği" if entry["type"] == "folder" else "dosya"
        if ModernMessageBox.question(self, "Sil",
            f"<b>'{entry['name']}'</b> {tip} silinsin mi?<br><small>Bu işlem geri alınamaz.</small>",
            QMessageBox.Yes|QMessageBox.No, QMessageBox.No) != QMessageBox.Yes: return
        def _collect(fid):
            ids = {fid}
            for d in self.p.get("dosyalar", []):
                if d.get("parent") == fid: ids |= _collect(d["id"])
            return ids
        
        silinecek_isim = entry['name']
        self.p["dosyalar"] = [d for d in self.p.get("dosyalar", []) if d["id"] not in _collect(entry["id"])]
        self.app.audit_log_ekle(self.p['id'], f"'{silinecek_isim}' silindi.", action="DOSYA_SILME", target=silinecek_isim)
        self.app._proje_guncelle_sync(self.p); self._yenile()

    # ── Dosya / Klasör Ekle, Tablo ────────────────────────────────────────
    def _klasor_ekle(self):
        pid = self._nav[-1][0]
        ad, ok = QInputDialog.getText(self, "Klasör Ekle", "Klasör adı:")
        ad = _sanitize_name(ad)
        if ok and ad:
            self.p.setdefault("dosyalar", []).append(
                {"id": str(uuid.uuid4())[:12], "type": "folder", "name": ad, "path": "", "parent": pid})
            self.app.audit_log_ekle(self.p['id'], f"Klasör oluşturuldu: '{ad}'", action="DOSYA_OLUSTURMA", target=ad)
            self.app._proje_guncelle_sync(self.p); self._yenile()

    def _dosya_ekle(self):
        pid = self._nav[-1][0]
        files, _ = QFileDialog.getOpenFileNames(self, "Dosya Seç")
        if files: _ensure_dirs()
        for y in files:
            ext = os.path.splitext(y)[1]
            unique_name = f"{uuid.uuid4().hex[:12]}{ext}"
            local_copy_path = os.path.join(UPLOADS_DIR, unique_name)
            try:
                shutil.copy2(y, local_copy_path)
            except Exception as e:
                print(f"[HATA] Dosya kopyalanamadi: {e}")
                local_copy_path = y
                
            username = self.app.get_user_display_name().split(",")[0].strip()
            now_str = datetime.datetime.now().strftime("%d.%m.%Y %H:%M")
            self.p.setdefault("dosyalar", []).append(
                {"id": str(uuid.uuid4())[:12], "type": "file",
                 "name": os.path.basename(y), "path": local_copy_path, "parent": pid,
                 "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO", "is_evicted": False,
                 "metadata": {
                     "uploaded_by": username,
                     "device_type": "Bilgisayar",
                     "uploaded_at": now_str,
                     "last_modified_by": username,
                     "tags": [],
                     "references": [],
                     "comments": []
                 }})
        if files:
            self.app.audit_log_ekle(self.p.get('id'), f"{len(files)} adet dosya eklendi.", action="DOSYA_OLUSTURMA", target="Toplu Yükleme")
            self.app._proje_guncelle_sync(self.p); self._yenile()

    def _tablo_olustur(self):
        pid = self._nav[-1][0]
        dlg = TabloOlusturucuDialog(self)
        if dlg.exec_() == QDialog.Accepted and dlg.saved_path:
            username = self.app.get_user_display_name().split(",")[0].strip()
            now_str = datetime.datetime.now().strftime("%d.%m.%Y %H:%M")
            self.p.setdefault("dosyalar", []).append(
                {"id": str(uuid.uuid4())[:12], "type": "file",
                 "name": dlg.saved_name, "path": dlg.saved_path, "parent": pid,
                 "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO", "is_evicted": False,
                 "metadata": {
                     "uploaded_by": username,
                     "device_type": "Bilgisayar",
                     "uploaded_at": now_str,
                     "last_modified_by": username,
                     "tags": [],
                     "references": [],
                     "comments": []
                 }})
            self.app.audit_log_ekle(self.p.get('id'), f"Tablo oluşturuldu: '{dlg.saved_name}'", action="DOSYA_OLUSTURMA", target=dlg.saved_name)
            self.app._proje_guncelle_sync(self.p); self._yenile()




