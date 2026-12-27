# -*- coding: utf-8 -*-
"""LabMate — dosya metadata paneli ve görsel sürüm karşılaştırması (core.metadata)."""
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
from PyQt5.QtWidgets import QTextBrowser
from core.dialogs_common import ModernMessageBox
from core.ui_kit import make_btn, make_label, make_sep
from core.theme import _CURRENT_THEME, get_style

# ══════════════════════════════════════════════════════════════════════════════
#  DOSYA METADATA PANELİ (Etiket & Referans & Yorum)
# ══════════════════════════════════════════════════════════════════════════════
class DiffDialog(QDialog):
    def __init__(self, old_text, new_text, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Sürüm Karşılaştırması (Visual Diff)")
        self.resize(800, 600)
        lay = QVBoxLayout(self)
        
        self.browser = QTextBrowser()
        self.browser.setStyleSheet("background-color: #1e1e1e; color: #d4d4d4; font-family: monospace; font-size: 13px; line-height: 1.5;")
        lay.addWidget(self.browser)
        
        import difflib
        diff = difflib.ndiff(old_text.splitlines(), new_text.splitlines())
        
        html = "<pre style='margin: 0; white-space: pre-wrap;'>"
        for line in diff:
            line_escaped = line.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')
            if line.startswith('+ '):
                html += f"<span style='background-color: rgba(0, 255, 0, 0.2); color: #00ff00; display: block;'>{line_escaped}</span>"
            elif line.startswith('- '):
                html += f"<span style='background-color: rgba(255, 0, 0, 0.2); color: #ff5555; display: block;'>{line_escaped}</span>"
            elif line.startswith('? '):
                continue
            else:
                html += f"<span style='color: #888888; display: block;'>{line_escaped}</span>"
        html += "</pre>"
        self.browser.setHtml(html)


class FileMetadataPanel(QFrame):
    metadata_updated = pyqtSignal()
    open_reference_signal = pyqtSignal(str)
    worker_signal = pyqtSignal(object)
    close_requested = pyqtSignal()

    def __init__(self, app=None, parent=None):
        super().__init__(parent)
        self.worker_signal.connect(lambda fn: fn())
        self.app = app
        self.setObjectName("info_card")
        self.setStyleSheet("""
            #info_card { background: #111a30; border: 1px solid #1e2d4a; border-radius: 8px; }
            QTabWidget::pane { border: 1px solid #1e2d4a; background: #0c1228; border-radius: 4px; margin-top: -1px; }
            QTabBar::tab { background: transparent; color: #6b7394; padding: 8px 16px; border: none; border-bottom: 2px solid transparent; }
            QTabBar::tab:selected { color: #4fdbc8; border-bottom: 2px solid #4fdbc8; font-weight: bold; }
            QTabBar::tab:hover { color: #e2e8f8; }
            QListWidget { background: #0c1228; border: 1px solid #1e2d4a; border-radius: 4px; color: #b0b8d0; padding: 4px; }
            QListWidget::item { padding: 4px; border-radius: 4px; }
            QListWidget::item:hover { background: rgba(79, 219, 200, 0.1); }
            QLineEdit { background: #0c1228; border: 1px solid #1e2d4a; border-radius: 4px; color: #e2e8f8; padding: 6px; }
            QComboBox { background: #0c1228; border: 1px solid #1e2d4a; border-radius: 4px; color: #e2e8f8; padding: 6px; }
        """)
        self.file_node = None
        self.project_files = []
        self._revisions_cache = []

        lay = QVBoxLayout(self)
        lay.setAlignment(Qt.AlignTop)
        
        hdr_lay = QHBoxLayout()
        self.lbl_file_name = make_label("Dosya Seçilmedi", bold=True, size=13)
        self.lbl_file_name.setWordWrap(True)
        self.btn_close = make_btn("✖", "btn_icon")
        self.btn_close.setFixedWidth(30)
        self.btn_close.clicked.connect(self.close_requested.emit)
        
        hdr_lay.addWidget(self.lbl_file_name, 1)
        hdr_lay.addWidget(self.btn_close)
        lay.addLayout(hdr_lay)
        lay.addWidget(make_sep())
        
        self.tabs = QTabWidget()
        lay.addWidget(self.tabs)
        
        # ── SEKME 1: ÖZELLİKLER ──
        tab_props = QWidget()
        lay_props = QVBoxLayout(tab_props)
        lay_props.setAlignment(Qt.AlignTop)
        
        lay_props.addWidget(make_label("Ontolojik Etiketler", bold=True))
        tag_input_lay = QHBoxLayout()
        self.ent_tag = QLineEdit()
        self.ent_tag.setPlaceholderText("Örn: #HamVeri...")
        self.btn_add_tag = make_btn("+ Ekle", "btn_secondary")
        self.btn_add_tag.clicked.connect(self._add_tag)
        tag_input_lay.addWidget(self.ent_tag)
        tag_input_lay.addWidget(self.btn_add_tag)
        lay_props.addLayout(tag_input_lay)
        
        self.list_tags = QListWidget()
        self.list_tags.setMaximumHeight(80)
        self.list_tags.setContextMenuPolicy(Qt.CustomContextMenu)
        self.list_tags.customContextMenuRequested.connect(self._tag_context_menu)
        lay_props.addWidget(self.list_tags)
        
        lay_props.addWidget(make_sep())
        
        lay_props.addWidget(make_label("İlişkili Dokümanlar", bold=True))
        ref_input_lay = QHBoxLayout()
        self.cmb_refs = QComboBox()
        self.btn_add_ref = make_btn("Bağla", "btn_secondary")
        self.btn_add_ref.clicked.connect(self._add_ref)
        ref_input_lay.addWidget(self.cmb_refs)
        ref_input_lay.addWidget(self.btn_add_ref)
        lay_props.addLayout(ref_input_lay)
        
        self.list_refs = QListWidget()
        self.list_refs.setMaximumHeight(80)
        self.list_refs.itemDoubleClicked.connect(self._on_ref_double_click)
        lay_props.addWidget(self.list_refs)

        lay_props.addWidget(make_sep())

        lay_props.addWidget(make_label("Bağlamsal Yorumlar (Mobil)", bold=True))
        self.txt_comments = QTextEdit()
        self.txt_comments.setReadOnly(True)
        lay_props.addWidget(self.txt_comments)
        
        self.tabs.addTab(tab_props, "Özellikler")

        # ── SEKME 2: GEÇMİŞ (HISTORY) ──
        tab_hist = QWidget()
        lay_hist = QVBoxLayout(tab_hist)
        
        self.btn_refresh_hist = make_btn("Sürümleri Getir (Drive)", "btn_secondary")
        self.btn_refresh_hist.clicked.connect(self._fetch_revisions)
        lay_hist.addWidget(self.btn_refresh_hist)
        
        self.list_hist = QListWidget()
        self.list_hist.itemSelectionChanged.connect(self._on_hist_select)
        lay_hist.addWidget(self.list_hist)
        
        hist_btn_lay = QHBoxLayout()
        self.btn_rollback = make_btn("Bu Sürüme Dön", "btn_secondary")
        self.btn_rollback.clicked.connect(self._rollback_revision)
        self.btn_rollback.setEnabled(False)
        
        self.btn_diff = make_btn("Visual Diff", "btn_secondary")
        self.btn_diff.clicked.connect(self._show_diff)
        self.btn_diff.setEnabled(False)
        
        hist_btn_lay.addWidget(self.btn_rollback)
        hist_btn_lay.addWidget(self.btn_diff)
        lay_hist.addLayout(hist_btn_lay)
        
        self.tabs.addTab(tab_hist, "Geçmiş")

    def set_project_files(self, files):
        self.project_files = files
        self.cmb_refs.clear()
        for f in files:
            if f.get("type") == "file":
                self.cmb_refs.addItem(f["name"], f["id"])

    def load_file(self, file_node):
        self.file_node = file_node
        self.list_hist.clear()
        self._revisions_cache = []
        self.btn_rollback.setEnabled(False)
        self.btn_diff.setEnabled(False)
        
        if not file_node:
            self.lbl_file_name.setText("Dosya Seçilmedi")
            self.list_tags.clear()
            self.list_refs.clear()
            self.txt_comments.clear()
            return
            
        self.lbl_file_name.setText(file_node.get("name", "Bilinmeyen"))
        meta = file_node.get("metadata", {})
        
        self.list_tags.clear()
        for tag in meta.get("tags", []):
            self.list_tags.addItem(tag)
            
        self.list_refs.clear()
        for ref_id in meta.get("references", []):
            ref_name = next((f["name"] for f in self.project_files if f.get("id") == ref_id), "Bilinmeyen Dosya")
            item = QListWidgetItem(f"🔗 {ref_name}")
            item.setData(Qt.UserRole, ref_id)
            self.list_refs.addItem(item)
            
        self.txt_comments.clear()
        html = ""
        t = _CURRENT_THEME
        for c in meta.get("comments", []):
            author = c.get("author", "Anonim")
            text = c.get("text", "")
            date = c.get("date", "")
            html += f"<p style='margin-bottom:8px;'><b style='color:{t['accent']};'>{author}</b> <span style='font-size:10px;color:{t['text3']}'>{date}</span><br>{text}</p>"
        self.txt_comments.setHtml(html)
        
        # Sadece txt ve csv dosyalarında Visual Diff açık olsun
        fname = self.file_node.get("name", "").lower()
        if fname.endswith(".txt") or fname.endswith(".csv"):
            self.btn_diff.setToolTip("Metin tabanlı dosyalar için görsel karşılaştırma")
        else:
            self.btn_diff.setToolTip("Visual Diff sadece .txt ve .csv destekler")

    def _fetch_revisions(self):
        if not self.file_node or not self.app or not getattr(self.app, 'drive', None): return
        drive_id = self.file_node.get("drive_id")
        if not drive_id:
            ModernMessageBox.warning(self, "Uyarı", "Dosya henüz Drive'da senkronize edilmemiş.")
            return
            
        self.btn_refresh_hist.setText("Yükleniyor...")
        self.btn_refresh_hist.setEnabled(False)
        
        def _worker():
            return self.app.drive.get_revisions(drive_id)
            
        def _done(revs):
            self.btn_refresh_hist.setText("Sürümleri Getir (Drive)")
            self.btn_refresh_hist.setEnabled(True)
            self.list_hist.clear()
            self._revisions_cache = revs
            for r in reversed(revs):
                dt = r.get("modifiedTime", "")
                dt_str = dt.replace("T", " ").split(".")[0]
                item = QListWidgetItem(f"🕒 {dt_str}")
                item.setData(Qt.UserRole, r.get("id"))
                self.list_hist.addItem(item)
                
        # Background thread -> main thread
        def _run():
            _res = _worker()
            self.worker_signal.emit(lambda r=_res: _done(r))
        threading.Thread(target=_run).start()

    def _on_hist_select(self):
        selected = self.list_hist.selectedItems()
        if not selected:
            self.btn_rollback.setEnabled(False)
            self.btn_diff.setEnabled(False)
            return
            
        self.btn_rollback.setEnabled(True)
        fname = self.file_node.get("name", "").lower()
        if fname.endswith(".txt") or fname.endswith(".csv"):
            self.btn_diff.setEnabled(True)
        else:
            self.btn_diff.setEnabled(False)

    def _rollback_revision(self):
        item = self.list_hist.selectedItems()[0]
        rev_id = item.data(Qt.UserRole)
        drive_id = self.file_node.get("drive_id")
        
        ans = ModernMessageBox.question(self, "Rollback", f"Bu eski sürüme dönmek istediğinize emin misiniz?\nDrive'da yeni bir sürüm olarak eklenecektir.", QMessageBox.Yes | QMessageBox.No)
        if ans != QMessageBox.Yes: return
        
        self.btn_rollback.setText("İndiriliyor...")
        self.btn_rollback.setEnabled(False)
        
        def _worker():
            # Eski içeriği indir
            data = self.app.drive.download_revision(drive_id, rev_id)
            if not data: return False
            # Bu içeriği head yap
            return self.app.drive.update_revision_head(drive_id, data)
            
        def _done(success):
            self.btn_rollback.setText("Bu Sürüme Dön")
            self.btn_rollback.setEnabled(True)
            if success:
                ModernMessageBox.information(self, "Başarılı", "Eski sürüme dönüldü. Lütfen Senkronize Et butonuna basarak yerel dosyayı da güncelleyin.")
            else:
                ModernMessageBox.warning(self, "Hata", "Rollback başarısız.")
                
        def _run():
            _res = _worker()
            self.worker_signal.emit(lambda r=_res: _done(r))
        threading.Thread(target=_run).start()

    def _show_diff(self):
        item = self.list_hist.selectedItems()[0]
        rev_id = item.data(Qt.UserRole)
        drive_id = self.file_node.get("drive_id")
        yol = self.file_node.get("path")
        
        self.btn_diff.setText("Karşılaştırılıyor...")
        self.btn_diff.setEnabled(False)
        
        def _worker():
            try:
                # Eski sürüm şifreli bytes olarak çekilir
                old_bytes_enc = self.app.drive.download_revision(drive_id, rev_id)
                if not old_bytes_enc: return None
                
                # AES Çözümü (Ram'de)
                from encryption import EncryptionManager
                pmk = self.app.pmk
                old_bytes_dec = EncryptionManager.decrypt_data(pmk, old_bytes_enc)
                old_text = old_bytes_dec.decode("utf-8")
                
                # Yeni sürüm lokalden okunur
                with open(yol, "rb") as f:
                    new_bytes_enc = f.read()
                new_bytes_dec = EncryptionManager.decrypt_data(pmk, new_bytes_enc)
                new_text = new_bytes_dec.decode("utf-8")
                
                return old_text, new_text
            except Exception as e:
                print(f"Diff hatası: {e}")
                return None
                
        def _done(res):
            self.btn_diff.setText("Visual Diff")
            self.btn_diff.setEnabled(True)
            if not res:
                ModernMessageBox.warning(self, "Hata", "Diff hesaplanırken hata oluştu (Dosya şifrelenmemiş veya bozuk olabilir).")
                return
            dlg = DiffDialog(res[0], res[1], self)
            dlg.exec_()

        def _run():
            _res = _worker()
            self.worker_signal.emit(lambda r=_res: _done(r))
        threading.Thread(target=_run).start()

    def _add_tag(self):
        if not self.file_node: return
        tag = self.ent_tag.text().strip()
        if not tag: return
        if not tag.startswith("#"): tag = "#" + tag
        
        meta = self.file_node.setdefault("metadata", {})
        tags = meta.setdefault("tags", [])
        if tag not in tags:
            tags.append(tag)
            self.load_file(self.file_node)
            self.metadata_updated.emit()
        self.ent_tag.clear()

    def _tag_context_menu(self, pos):
        item = self.list_tags.itemAt(pos)
        if not item or not self.file_node: return
        menu = QMenu(self)
        menu.setStyleSheet(get_style())
        act_del = menu.addAction(f"{_ico('delete')}   Sil")
        if menu.exec_(self.list_tags.mapToGlobal(pos)) == act_del:
            tag = item.text()
            meta = self.file_node.get("metadata", {})
            if "tags" in meta and tag in meta["tags"]:
                meta["tags"].remove(tag)
                self.load_file(self.file_node)
                self.metadata_updated.emit()

    def _add_ref(self):
        if not self.file_node: return
        ref_id = self.cmb_refs.currentData()
        if not ref_id or ref_id == self.file_node.get("id"): return
        
        meta = self.file_node.setdefault("metadata", {})
        refs = meta.setdefault("references", [])
        if ref_id not in refs:
            refs.append(ref_id)
            self.load_file(self.file_node)
            self.metadata_updated.emit()

    def _on_ref_double_click(self, item):
        ref_id = item.data(Qt.UserRole)
        if ref_id:
            self.open_reference_signal.emit(ref_id)

