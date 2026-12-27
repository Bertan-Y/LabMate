# -*- coding: utf-8 -*-
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
from core.dialogs_common import BaseDialog, ModernMessageBox
from core.ui_kit import make_btn, make_label

# --- YEREL SÜRÜM GEÇMİŞİ VE GÖRSEL FARK BİLEŞENLERİ ---
import difflib

def _extract_text_for_diff(filepath):
    """Fark analizi için dosya içeriğini düz metne çevirir."""
    if not filepath or not os.path.exists(filepath):
        return ""
    ext = filepath.lower().split('.')[-1]
    
    if ext in ['txt', 'tex', 'py', 'md', 'json', 'csv']:
        try:
            with open(filepath, 'r', encoding='utf-8') as f:
                return f.read()
        except:
            return "[Okuma Hatası veya İkili Dosya]"
            
    elif ext in ['xlsx', 'xls', 'ods']:
        try:
            import pandas as pd
            if ext == 'ods': df = pd.read_excel(filepath, engine='odf')
            else: df = pd.read_excel(filepath)
            return df.to_csv(index=False)
        except Exception as e:
            return f"[Tablo Okuma Hatası: {e}]"
            
    elif ext == 'docx':
        try:
            import zipfile
            import xml.etree.ElementTree as ET
            with zipfile.ZipFile(filepath) as docx:
                content = docx.read('word/document.xml')
                tree = ET.XML(content)
                namespaces = {'w': 'http://schemas.openxmlformats.org/wordprocessingml/2006/main'}
                texts = [node.text for node in tree.findall('.//w:t', namespaces) if node.text]
                return '\n'.join(texts)
        except Exception as e:
            return f"[DOCX Okuma Hatası: {e}]"
    
    elif ext == 'odt':
        try:
            import zipfile
            import xml.etree.ElementTree as ET
            with zipfile.ZipFile(filepath) as odt:
                content = odt.read('content.xml')
                tree = ET.XML(content)
                texts = [node.text for node in tree.iter() if node.text]
                return '\n'.join(texts)
        except Exception as e:
            return f"[ODT Okuma Hatası: {e}]"

    return ""


class LocalRevisionManager:
    SUPPORTED_EXTS = ['txt', 'tex', 'py', 'md', 'json', 'csv', 'xlsx', 'xls', 'ods', 'docx', 'odt']
    
    @staticmethod
    def save_snapshot(entry, filepath, username="Sistem"):
        if not entry or not filepath or not os.path.exists(filepath): return
        ext = filepath.lower().split('.')[-1]
        if ext not in LocalRevisionManager.SUPPORTED_EXTS: return
        file_id = entry.get("id")
        if not file_id: return
        
        rev_dir = os.path.expanduser(f"~/.mali/labmate/revisions/{file_id}")
        os.makedirs(rev_dir, exist_ok=True)
        
        now = datetime.datetime.now()
        timestamp = now.strftime("%Y%m%d_%H%M%S")
        rev_id = f"loc_{timestamp}"
        
        target_path = os.path.join(rev_dir, f"{rev_id}.{ext}")
        import shutil
        shutil.copy2(filepath, target_path)
        
        meta_path = os.path.join(rev_dir, "revisions.json")
        meta = []
        if os.path.exists(meta_path):
            try:
                import json
                with open(meta_path, 'r', encoding='utf-8') as f:
                    meta = json.load(f)
            except: pass
            
        meta.append({
            "id": rev_id,
            "modifiedTime": now.strftime("%Y-%m-%dT%H:%M:%S.000Z"),
            "user": username,
            "description": "Yerel Kayıt",
            "path": target_path
        })
        
        if len(meta) > 50:
            oldest = meta.pop(0)
            if os.path.exists(oldest.get("path", "")):
                try: os.remove(oldest["path"])
                except: pass
                
        with open(meta_path, 'w', encoding='utf-8') as f:
            json.dump(meta, f, ensure_ascii=False, indent=2)
            
    @staticmethod
    def get_revisions(file_id):
        meta_path = os.path.expanduser(f"~/.mali/labmate/revisions/{file_id}/revisions.json")
        if os.path.exists(meta_path):
            try:
                import json
                with open(meta_path, 'r', encoding='utf-8') as f:
                    return json.load(f)
            except: pass
        return []

class VisualDiffDialog(BaseDialog):
    def __init__(self, parent, old_path, new_path, file_name):
        super().__init__("Görsel Karşılaştırma", parent)
        self.resize(1000, 700)
        self._header("Farkı Gör (Visual Diff)", file_name)
        
        from PyQt5.QtWebEngineWidgets import QWebEngineView
        from core.boot import FilteredWebEnginePage
        self.web_view = QWebEngineView()
        self.web_view.setPage(FilteredWebEnginePage(self.web_view))
        self.main_lay.addWidget(self.web_view)
        
        old_text = _extract_text_for_diff(old_path)
        new_text = _extract_text_for_diff(new_path)
        
        if not old_text and not new_text:
            html = "<html><body style='background:#161824;'><h2 style='color:#e2e8f8;'>Seçilen dosya formatı için görsel karşılaştırma yapılamıyor.</h2></body></html>"
        else:
            diff = difflib.HtmlDiff(wrapcolumn=90)
            html = diff.make_file(old_text.splitlines(), new_text.splitlines(), fromdesc="Eski Sürüm", todesc="Güncel Sürüm", context=True)
            dark_style = "<style>body{background-color:#161824;color:#e2e8f8;font-family:monospace;} table.diff{border-collapse:collapse;width:100%;border:1px solid #3a3f55;} table.diff th{background-color:#1e2130;border:1px solid #3a3f55;} table.diff td{padding:4px;border:1px solid #3a3f55;} .diff_add{background-color:#0b3d2b;color:#4fdbc8;} .diff_chg{background-color:#3b3012;color:#f5b041;} .diff_sub{background-color:#4a1c1e;color:#f26d78;} .diff_next{display:none;}</style>"
            html = html.replace("<head>", "<head>" + dark_style)
            
        self.web_view.setHtml(html)
        
        row = QHBoxLayout()
        row.addStretch()
        btn_close = make_btn("Kapat", "btn_primary")
        btn_close.clicked.connect(self.accept)
        row.addWidget(btn_close)
        self.main_lay.addLayout(row)
# --------------------------------------------------------

class DosyaGecmisiDialog(QDialog):
    def __init__(self, app, entry, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Sürüm Geçmişi")
        self.setModal(True)
        self.app = app
        self.entry = entry
        self.resize(860, 660)
        self.setMinimumSize(640, 480)

        self.setStyleSheet("""
            QDialog {
                background: #0d1117;
                border: 1px solid #30363d;
                border-radius: 14px;
            }
            QScrollArea, QWidget#scroll_inner {
                background: transparent;
                border: none;
            }
            QScrollBar:vertical {
                border: none; background: #161b22; width: 7px; border-radius: 3px;
            }
            QScrollBar::handle:vertical {
                background: #30363d; min-height: 24px; border-radius: 3px;
            }
            QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {
                border: none; background: none;
            }
        """)

        root = QVBoxLayout(self)
        root.setSpacing(0)
        root.setContentsMargins(0, 0, 0, 0)

        # ── Header ──
        header_frame = QFrame()
        header_frame.setObjectName("hist_header")
        header_frame.setStyleSheet("""
            #hist_header {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                    stop:0 #161b22, stop:1 #1c2235);
                border-bottom: 1px solid #21262d;
            }
        """)
        hlay = QVBoxLayout(header_frame)
        hlay.setContentsMargins(24, 18, 24, 16)
        hlay.setSpacing(5)

        title_row = QHBoxLayout()
        ic = QLabel("🕒")
        ic.setStyleSheet("font-size: 22px; border: none; background: transparent;")
        tl = QLabel("Sürüm Geçmişi")
        tl.setStyleSheet("color: #e6edf3; font-size: 17px; font-weight: bold; border: none; background: transparent;")
        title_row.addWidget(ic)
        title_row.addSpacing(8)
        title_row.addWidget(tl)
        title_row.addStretch()

        btn_refresh = QPushButton("↻ Yenile")
        btn_refresh.clicked.connect(self._load_revisions)
        btn_refresh.setFixedHeight(30)
        btn_refresh.setStyleSheet("""
            QPushButton {
                background: #21262d;
                color: #8b949e;
                border: 1px solid #30363d;
                border-radius: 6px;
                padding: 0 12px;
                font-size: 12px;
            }
            QPushButton:hover { background: #30363d; color: #e6edf3; }
        """)
        title_row.addWidget(btn_refresh)

        file_lbl = QLabel(f"📄 {entry.get('name', 'Bilinmeyen Dosya')}")
        file_lbl.setStyleSheet("color: #8b949e; font-size: 12px; border: none; background: transparent;")
        file_lbl.setWordWrap(True)

        hlay.addLayout(title_row)
        hlay.addWidget(file_lbl)
        root.addWidget(header_frame)

        # ── Scroll Area ──
        self.scroll_area = QScrollArea()
        self.scroll_area.setWidgetResizable(True)
        self.scroll_area.setFrameShape(QFrame.NoFrame)

        self.scroll_widget = QWidget()
        self.scroll_widget.setObjectName("scroll_inner")
        self.scroll_lay = QVBoxLayout(self.scroll_widget)
        self.scroll_lay.setSpacing(12)
        self.scroll_lay.setContentsMargins(18, 14, 18, 14)
        self.scroll_area.setWidget(self.scroll_widget)
        root.addWidget(self.scroll_area, 1)

        # ── Footer ──
        footer_frame = QFrame()
        footer_frame.setStyleSheet("""
            QFrame {
                background: #161b22;
                border-top: 1px solid #21262d;
            }
        """)
        footer_lay = QHBoxLayout(footer_frame)
        footer_lay.setContentsMargins(18, 10, 18, 12)
        self._rev_count_lbl = QLabel("")
        self._rev_count_lbl.setStyleSheet("color: #484f58; font-size: 12px; border: none; background: transparent;")
        footer_lay.addWidget(self._rev_count_lbl)
        footer_lay.addStretch()

        btn_close = QPushButton("✕ Kapat")
        btn_close.clicked.connect(self.accept)
        btn_close.setFixedHeight(36)
        btn_close.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:0, y2:1,
                    stop:0 #e53935, stop:1 #c62828);
                color: #fff;
                border: none;
                border-radius: 8px;
                padding: 0 24px;
                font-size: 13px;
                font-weight: bold;
            }
            QPushButton:hover {
                background: qlineargradient(x1:0, y1:0, x2:0, y2:1,
                    stop:0 #ef5350, stop:1 #d32f2f);
            }
            QPushButton:pressed { background: #b71c1c; }
        """)
        footer_lay.addWidget(btn_close)
        root.addWidget(footer_frame)

        self._load_revisions()

    def _load_revisions(self):
        while self.scroll_lay.count():
            child = self.scroll_lay.takeAt(0)
            if child.widget():
                child.widget().deleteLater()
                
        did = self.entry.get("drive_id")
        file_id = self.entry.get("id")
        
        cloud_revs = []
        if did and getattr(self.app, 'drive', None):
            try:
                cloud_revs = self.app.drive.get_revisions(did)
                for r in cloud_revs: r["is_local"] = False
            except: pass
                
        local_revs = LocalRevisionManager.get_revisions(file_id)
        for r in local_revs: r["is_local"] = True
            
        all_revs = cloud_revs + local_revs
        
        if not all_revs:
            empty_lbl = make_label("Bu dosyaya ait kayıtlı bir geçmiş sürüm (yerel veya bulut) bulunamadı.")
            empty_lbl.setStyleSheet("color: #6b7394; font-style: italic; border: none;")
            empty_lbl.setAlignment(Qt.AlignCenter)
            self.scroll_lay.addWidget(empty_lbl)
            self.scroll_lay.addStretch()
            return
            
        try:
            all_revs.sort(key=lambda x: x.get('modifiedTime', ''), reverse=True)
        except Exception:
            pass
            
        for i, r in enumerate(all_revs):
            rid = r.get("id")
            is_local = r.get("is_local", False)

            mtime = r.get("modifiedTime", "").replace('T', ' ')[:19]
            if is_local:
                user = r.get("user", "Sistem")
                badge_text = "Yerel"
                badge_color = "#f5a623"
                badge_text_color = "#0d1117"
                card_border = "#f5a62340"
                card_bg = "#1c1f14"
                desc = r.get("description", "Yerel Kayıt")
            else:
                user = r.get("lastModifyingUser", {}).get("displayName", "Sistem")
                badge_text = "☁ Bulut"
                badge_color = "#1f6feb"
                badge_text_color = "#e6edf3"
                card_border = "#1f6feb40"
                card_bg = "#131c2e"
                desc = r.get("description", "Bulut revizyonu")

            card = QFrame()
            card.setStyleSheet(f"""
                QFrame {{
                    background: {card_bg};
                    border: 1px solid {card_border};
                    border-radius: 12px;
                }}
                QLabel {{ border: none; background: transparent; }}
            """)
            c_lay = QVBoxLayout(card)
            c_lay.setContentsMargins(18, 14, 18, 14)
            c_lay.setSpacing(10)

            # Top row: index badge, user, date, type badge
            top_row = QHBoxLayout()
            top_row.setSpacing(10)

            idx_lbl = QLabel(f"#{len(all_revs) - i}")
            idx_lbl.setStyleSheet("""
                color: #484f58;
                font-size: 11px;
                font-weight: bold;
                border: 1px solid #30363d;
                border-radius: 6px;
                padding: 1px 7px;
                background: #21262d;
            """)
            idx_lbl.setFixedHeight(20)

            user_lbl = QLabel(f"👤  {user}")
            user_lbl.setStyleSheet("color: #e6edf3; font-size: 13px; font-weight: bold;")

            top_row.addWidget(idx_lbl)
            top_row.addWidget(user_lbl)
            top_row.addStretch()

            date_lbl = QLabel(f"🗓  {mtime}")
            date_lbl.setStyleSheet("color: #6e7681; font-size: 12px;")
            top_row.addWidget(date_lbl)

            badge_lbl = QLabel(badge_text)
            badge_lbl.setStyleSheet(f"""
                color: {badge_text_color};
                background: {badge_color};
                border-radius: 8px;
                padding: 1px 10px;
                font-size: 11px;
                font-weight: bold;
                border: none;
            """)
            badge_lbl.setFixedHeight(20)
            top_row.addWidget(badge_lbl)
            c_lay.addLayout(top_row)

            # Separator
            sep = QFrame()
            sep.setFrameShape(QFrame.HLine)
            sep.setStyleSheet("background: #21262d; border: none; max-height: 1px;")
            c_lay.addWidget(sep)

            # Description
            desc_lbl = QLabel(f"📝  {desc}")
            desc_lbl.setWordWrap(True)
            desc_lbl.setStyleSheet("color: #8b949e; font-size: 12px; font-style: italic;")
            c_lay.addWidget(desc_lbl)

            # Action buttons
            a_row = QHBoxLayout()
            a_row.setSpacing(6)

            _btn_style = """
                QPushButton {
                    background: #21262d;
                    color: #c9d1d9;
                    border: 1px solid #30363d;
                    border-radius: 7px;
                    padding: 5px 12px;
                    font-size: 12px;
                }
                QPushButton:hover { background: #30363d; color: #e6edf3; border-color: #58a6ff; }
                QPushButton:pressed { background: #161b22; }
            """

            b_ac = QPushButton("🔍 İncele")
            b_ac.setStyleSheet(_btn_style)
            b_ac.clicked.connect(lambda _, r_id=rid, loc=is_local, rec=r: self._incele(r_id, loc, rec))

            b_diff = QPushButton("⚖ Farkı Gör")
            b_diff.setStyleSheet(_btn_style)
            b_diff.clicked.connect(lambda _, r_id=rid, loc=is_local, rec=r: self._show_diff(r_id, loc, rec))

            b_restore = QPushButton("⏪ Geri Yükle")
            b_restore.setStyleSheet(_btn_style.replace("#21262d", "#0d2018").replace("#30363d", "#1a3a28"))
            b_restore.clicked.connect(lambda _, r_id=rid, loc=is_local, rec=r: self._restore(r_id, loc, rec))

            b_save = QPushButton("💾 İndir")
            b_save.setStyleSheet(_btn_style)
            b_save.clicked.connect(lambda _, r_id=rid, loc=is_local, rec=r: self._indir(r_id, loc, rec))

            a_row.addWidget(b_ac)
            a_row.addWidget(b_diff)
            a_row.addWidget(b_restore)
            a_row.addWidget(b_save)

            if not is_local:
                b_not = QPushButton("✏ Not Ekle")
                b_not.setStyleSheet(_btn_style)
                b_not.clicked.connect(lambda _, r_id=rid, c_desc=desc, loc=is_local: self._not_ekle(r_id, c_desc, loc))
                a_row.addWidget(b_not)

            a_row.addStretch()
            c_lay.addLayout(a_row)
            self.scroll_lay.addWidget(card)
            
        self.scroll_lay.addStretch()
            
    def _incele(self, rid, is_local=False, rec=None):
        import tempfile, os, subprocess, stat
        ext = os.path.splitext(self.entry.get("name", ""))[1]
        
        if is_local and rec:
            tmp = rec.get("path")
            if not tmp or not os.path.exists(tmp):
                ModernMessageBox.warning(self, "Hata", "Yerel dosya kopyası bulunamadı.")
                return
        else:
            did = self.entry.get("drive_id")
            data = self.app.drive.download_revision(did, rid)
            if not data: return
            fd, tmp = tempfile.mkstemp(suffix=ext, prefix="rev_incele_")
            with os.fdopen(fd, "wb") as f: f.write(data)
            if IS_WINDOWS:
                try:
                    import ctypes
                    ctypes.windll.kernel32.SetFileAttributesW(tmp, 0x01)
                except Exception:
                    pass
            else:
                os.chmod(tmp, stat.S_IREAD)
            
        try:
            if IS_WINDOWS: os.startfile(tmp)
            elif IS_MAC: subprocess.Popen(["open", tmp])
            else: subprocess.Popen(["xdg-open", tmp])
        except Exception as e:
            ModernMessageBox.warning(self, "Hata", str(e))
            
    def _show_diff(self, rid, is_local=False, rec=None):
        import tempfile, os
        ext = os.path.splitext(self.entry.get("name", ""))[1]
        old_path = None
        
        if is_local and rec:
            old_path = rec.get("path")
            if not old_path or not os.path.exists(old_path):
                ModernMessageBox.warning(self, "Hata", "Yerel dosya kopyası bulunamadı.")
                return
        else:
            did = self.entry.get("drive_id")
            data = self.app.drive.download_revision(did, rid)
            if not data: return
            fd, tmp = tempfile.mkstemp(suffix=ext, prefix="rev_diff_")
            with os.fdopen(fd, "wb") as f: f.write(data)
            old_path = tmp
            
        current_path = self.entry.get("path")
        if not current_path or not os.path.exists(current_path):
            ModernMessageBox.warning(self, "Hata", "Güncel yerel dosya bulunamadı.")
            return
            
        dlg = VisualDiffDialog(self, old_path, current_path, self.entry.get("name", "Fark"))
        dlg.exec_()
                
    def _restore(self, rid, is_local=False, rec=None):
        if ModernMessageBox.question(self, "Onay", "Bu eski sürüm ana dosya olarak geri yüklenecek. Emin misiniz?", QMessageBox.Yes|QMessageBox.No) == QMessageBox.Yes:
            import tempfile, os, shutil
            yol = self.entry.get("path")
            
            if is_local and rec:
                src = rec.get("path")
                if not src or not os.path.exists(src): return
                if yol and os.path.exists(yol):
                    shutil.copy2(src, yol)
                ModernMessageBox.information(self, "Başarılı", "Yerel sürüm başarıyla geri yüklendi.")
            else:
                did = self.entry.get("drive_id")
                data = self.app.drive.download_revision(did, rid)
                if not data: return
                fd, tmp = tempfile.mkstemp()
                with os.fdopen(fd, "wb") as f: f.write(data)
                
                if self.app.drive.update_file_head(did, tmp):
                    ModernMessageBox.information(self, "Başarılı", "Bulut sürümü başarıyla geri yüklendi.")
                    if yol and os.path.exists(yol):
                        shutil.copy2(tmp, yol)
                os.remove(tmp)
                
            self._load_revisions()
                    
    def _indir(self, rid, is_local=False, rec=None):
        import shutil, os
        ext = os.path.splitext(self.entry.get("name", ""))[1]
        hedef, _ = QFileDialog.getSaveFileName(self, "Sürümü İndir", f"Eski_Surum_{self.entry.get('name', 'dosya')}", f"Dosyalar (*{ext});;Tüm Dosyalar (*)")
        if hedef:
            if is_local and rec:
                src = rec.get("path")
                if src and os.path.exists(src):
                    shutil.copy2(src, hedef)
                    ModernMessageBox.information(self, "İndirildi", "Dosya kaydedildi.")
            else:
                did = self.entry.get("drive_id")
                data = self.app.drive.download_revision(did, rid)
                if data:
                    with open(hedef, "wb") as f: f.write(data)
                    ModernMessageBox.information(self, "İndirildi", "Dosya kaydedildi.")
                
    def _not_ekle(self, rid, current_desc, is_local=False):
        if is_local:
            ModernMessageBox.warning(self, "Hata", "Sürüm notu yalnızca bulut revizyonları için eklenebilir.")
            return
        text, ok = QInputDialog.getText(self, "Sürüm Notu", "Bu revizyon için açıklama:", QLineEdit.Normal, current_desc)
        if ok:
            did = self.entry.get("drive_id")
            if self.app.drive.update_revision_description(did, rid, text):
                self._load_revisions()
