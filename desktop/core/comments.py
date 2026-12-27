# -*- coding: utf-8 -*-
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
from core.dialogs_common import BaseDialog, ModernMessageBox
from core.ui_kit import make_btn, make_label
from core.theme import _CURRENT_THEME
from core.uyeler import unvani_temizle

class DosyaDetayDialog(BaseDialog):
    def __init__(self, entry, parent=None):
        super().__init__("Dosya Detayları", parent)
        self.resize(480, 420)
        self._header("Dosya Detayları", entry.get("name", "Bilinmeyen Dosya"))
        self.entry = entry
        
        # Uygulama referansını al
        app = parent
        if not hasattr(app, "projeler"):
            if hasattr(parent, "app"):
                app = parent.app
            elif hasattr(parent, "parent") and hasattr(parent.parent(), "app"):
                app = parent.parent().app
        self._app = app  # Sonradan kullanım için sakla
        
        current_user = ""
        if app and hasattr(app, "ayarlar"):
            current_user = app.ayarlar.get("user_name", "").strip()
            
        if not current_user and app and hasattr(app, "get_user_display_name"):
            current_user = unvani_temizle(app.get_user_display_name())
            
        if not current_user:
            current_user = "Araştırmacı"

        meta = entry.get("metadata", {})
        
        # Değerleri çıkar ve ünvanları temizle
        def clean_title(name_str):
            return unvani_temizle(name_str)

        uploaded_by = meta.get("uploaded_by")
        if not uploaded_by or uploaded_by in ("Bilinmeyen Kullanıcı", "Bilinmeyen"):
            uploaded_by = current_user
        uploaded_by = clean_title(uploaded_by)

        device_raw = meta.get("device_type") or ""
        device_type = "📱 Mobil" if "mobil" in device_raw.lower() else "💻 Bilgisayar"
        
        # Drive'dan Dinamik Veri Çekme (Cloud dosyaları için)
        is_cloud = not (entry.get("is_local") or entry.get("path"))
        drive_id = entry.get("id") if (entry.get("id") and len(str(entry.get("id"))) > 15) else entry.get("drive_id")
        
        if is_cloud and app and hasattr(app, "drive") and hasattr(app.drive, "service") and app.drive.service and drive_id:
            try:
                req = app.drive.service.files().get(fileId=drive_id, fields="createdTime, modifiedTime, size")
                res = app.drive._execute_with_timeout(req, timeout_seconds=15)
                if res is not None and "size" in res: entry["size"] = res["size"]
                if res is not None and "createdTime" in res: entry["createdTime"] = res["createdTime"]
                if res is not None and "modifiedTime" in res: entry["modifiedTime"] = res["modifiedTime"]
            except Exception as e:
                print(f"Drive detay çekme hatası (ID: {drive_id}): {e}")

        # Tarihleri al
        uploaded_at = meta.get("uploaded_at") or entry.get("createdTime") or entry.get("modifiedTime")
        if not uploaded_at and entry.get("path") and os.path.exists(entry.get("path")):
            try:
                mtime = os.path.getmtime(entry.get("path"))
                uploaded_at = datetime.datetime.fromtimestamp(mtime).strftime("%Y-%m-%d %H:%M:%S")
            except:
                pass
                
        if not uploaded_at:
            uploaded_at = "Bilinmiyor"
        elif "T" in uploaded_at:
            uploaded_at = uploaded_at.replace("T", " ")[:19] # Format ISO date

        last_modified_by = meta.get("last_modified_by")
        if not last_modified_by or last_modified_by in ("Bilinmeyen Kullanıcı", "Bilinmeyen"):
            last_modified_by = uploaded_by
        last_modified_by = clean_title(last_modified_by)
        
        # Ekstra Detaylar
        file_size = entry.get("size")
        if not file_size and entry.get("path") and os.path.exists(entry.get("path")):
            try:
                file_size = os.path.getsize(entry.get("path"))
            except:
                file_size = "Bilinmiyor"
                
        if file_size and file_size != "Bilinmiyor":
            try:
                file_size = f"{int(file_size) / 1024:.1f} KB"
            except: pass
        else:
            file_size = "Bilinmiyor"

        # Modern UI Konteyner
        frame = QFrame()
        frame.setStyleSheet("""
            QFrame {
                background: #1c2128;
                border: 1px solid #30363d;
                border-radius: 8px;
            }
            QLabel {
                border: none;
            }
        """)
        form_lay = QFormLayout(frame)
        form_lay.setSpacing(14)
        form_lay.setContentsMargins(20, 20, 20, 20)
        form_lay.setLabelAlignment(Qt.AlignRight)
        
        def add_row(label_text, value_text, is_bold_val=False):
            lbl_title = make_label(label_text, bold=True)
            lbl_title.setStyleSheet("color: #8b949e; font-size: 13px;")
            lbl_val = make_label(value_text, bold=is_bold_val)
            lbl_val.setStyleSheet("color: #c9d1d9; font-size: 14px;")
            form_lay.addRow(lbl_title, lbl_val)
        
        add_row("👤 Yükleyen Profil:", uploaded_by, True)
        add_row("🖥️ Yüklenen Cihaz:", device_type, True)
        add_row("📅 Yükleme Tarihi:", uploaded_at)
        add_row("📝 Son Değiştiren:", last_modified_by)
        add_row("📦 Dosya Boyutu:", str(file_size))
        
        if entry.get("is_local") or entry.get("path"):
            add_row("🌐 Konum:", "Yerel Sürücü (Local)")
        else:
            add_row("☁️ Konum:", "Google Drive (Cloud)")

        self.main_lay.addWidget(frame)
        self.main_lay.addSpacing(15)
        
        row = QHBoxLayout()
        row.setSpacing(10)
        row.addStretch()
        
        btn_comments = make_btn("💬 Yorumlar", "btn_secondary")
        btn_comments.clicked.connect(self._show_comments)
        
        btn_history = make_btn("🕒 Sürüm Geçmişi", "btn_secondary")
        btn_history.clicked.connect(self._show_history)
        
        btn_close = QPushButton("✕ Kapat")
        btn_close.setCursor(Qt.PointingHandCursor)
        btn_close.clicked.connect(self.accept)
        btn_close.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:0, y2:1,
                    stop:0 #e53935, stop:1 #c62828);
                color: #fff;
                border: none;
                border-radius: 8px;
                padding: 8px 20px;
                font-weight: bold;
                font-size: 13px;
            }
            QPushButton:hover {
                background: qlineargradient(x1:0, y1:0, x2:0, y2:1,
                    stop:0 #ef5350, stop:1 #d32f2f);
            }
            QPushButton:pressed {
                background: #b71c1c;
            }
        """)
        
        row.addWidget(btn_comments)
        row.addWidget(btn_history)
        row.addWidget(btn_close)
        self.main_lay.addLayout(row)

    def _show_history(self, *args):
        app = self._app
        if app and hasattr(app, "projeler"):
            from core.revisions import DosyaGecmisiDialog
            dlg = DosyaGecmisiDialog(app, self.entry, self)
            dlg.exec_()
        else:
            ModernMessageBox.warning(self, "Hata", "Uygulama bağlamı bulunamadı.")

    def _show_comments(self, *args):
        dlg = DosyaYorumlariDialog(self.entry, self)
        dlg.exec_()


class CommentInputEdit(QTextEdit):
    def __init__(self, send_callback, parent=None):
        super().__init__(parent)
        self.send_callback = send_callback
        
    def keyPressEvent(self, event):
        if event.key() in (Qt.Key_Return, Qt.Key_Enter):
            if not (event.modifiers() & Qt.ShiftModifier):
                event.accept()
                self.send_callback()
                return
        super().keyPressEvent(event)


class CommentCard(QFrame):
    def animate_highlight(self):
        from PyQt5.QtCore import QTimer
        self.setStyleSheet("""
            #comment_card {
                background-color: rgba(79, 219, 200, 0.4);
                border: 2px solid #4fdbc8;
                border-radius: 10px;
            }
        """)
        QTimer.singleShot(1500, lambda: self.setStyleSheet(self._orig_style))

    def __init__(self, comment, index, dialog, parent=None):
        super().__init__(parent)
        self.dialog = dialog
        self.index = index
        self.comment = comment
        self.setObjectName("comment_card")
        
        t = _CURRENT_THEME
        status = comment.get("status", "active")
        
        if status == "completed":
            bg_color = "rgba(30, 41, 59, 0.2)"
            border_color = "rgba(48, 54, 61, 0.3)"
            opacity = 0.65
        elif status == "cancelled":
            bg_color = "rgba(150, 40, 40, 0.05)"
            border_color = "rgba(247, 129, 102, 0.15)"
            opacity = 0.65
        else:
            bg_color = t["bg3"]
            border_color = t["border"]
            opacity = 1.0
            
        self._orig_style = f"""
            #comment_card {{
                background-color: {bg_color};
                border: 1px solid {border_color};
                border-radius: 10px;
            }}
        """
        self.setStyleSheet(self._orig_style)
        
        if status in ("completed", "cancelled"):
            op = QGraphicsOpacityEffect(self)
            op.setOpacity(opacity)
            self.setGraphicsEffect(op)
            
        lay = QVBoxLayout(self)
        lay.setContentsMargins(12, 10, 12, 10)
        lay.setSpacing(6)
        
        # Header Row (Author, Date)
        header = QHBoxLayout()
        author_lbl = QLabel(comment.get("author", "Bilinmeyen"))
        author_lbl.setStyleSheet(f"color: {t['accent']}; font-weight: bold;")
        
        date_lbl = QLabel(comment.get("date", ""))
        date_lbl.setStyleSheet(f"color: {t['text3']}; font-size: 11px;")
        
        header.addWidget(author_lbl)
        header.addStretch()
        header.addWidget(date_lbl)
        lay.addLayout(header)
        
        # Content and Actions Row
        body_lay = QHBoxLayout()
        body_lay.setContentsMargins(0, 0, 0, 0)
        
        text_lbl = QLabel(comment.get("text", ""))
        text_lbl.setWordWrap(True)
        if status == "completed":
            text_lbl.setStyleSheet(f"color: {t['text2']}; text-decoration: line-through;")
        elif status == "cancelled":
            text_lbl.setStyleSheet(f"color: {t['danger']}; text-decoration: line-through; opacity: 0.8;")
        else:
            text_lbl.setStyleSheet(f"color: {t['text']};")
            
        body_lay.addWidget(text_lbl, 1)
        
        # Actions
        if status == "active":
            actions_lay = QHBoxLayout()
            actions_lay.setSpacing(4)
            
            btn_ok = QPushButton("✓")
            btn_ok.setToolTip("Tamamla")
            btn_ok.setFixedSize(24, 24)
            btn_ok.setCursor(Qt.PointingHandCursor)
            btn_ok.setStyleSheet(f"""
                QPushButton {{
                    background: transparent;
                    color: {t['success']};
                    border: 1px solid {t['border']};
                    border-radius: 4px;
                    font-weight: bold;
                }}
                QPushButton:hover {{
                    background: rgba(86, 211, 100, 0.1);
                    border-color: {t['success']};
                }}
            """)
            btn_ok.clicked.connect(self.on_complete)
            
            btn_cancel = QPushButton("✕")
            btn_cancel.setToolTip("İptal Et")
            btn_cancel.setFixedSize(24, 24)
            btn_cancel.setCursor(Qt.PointingHandCursor)
            btn_cancel.setStyleSheet(f"""
                QPushButton {{
                    background: transparent;
                    color: {t['danger']};
                    border: 1px solid {t['border']};
                    border-radius: 4px;
                    font-weight: bold;
                }}
                QPushButton:hover {{
                    background: rgba(247, 129, 102, 0.1);
                    border-color: {t['danger']};
                }}
            """)
            btn_cancel.clicked.connect(self.on_cancel)
            
            actions_lay.addWidget(btn_ok)
            actions_lay.addWidget(btn_cancel)
            body_lay.addLayout(actions_lay)
        elif status == "completed":
            lbl_status = QLabel("✓ Tamamlandı")
            lbl_status.setStyleSheet(f"color: {t['success']}; font-size: 11px; background-color: rgba(86, 211, 100, 0.1); padding: 2px 6px; border-radius: 4px; font-weight: bold;")
            body_lay.addWidget(lbl_status)
        elif status == "cancelled":
            lbl_status = QLabel("✕ İptal")
            lbl_status.setStyleSheet(f"color: {t['danger']}; font-size: 11px; background-color: rgba(247, 129, 102, 0.1); padding: 2px 6px; border-radius: 4px; font-weight: bold;")
            body_lay.addWidget(lbl_status)
            
        lay.addLayout(body_lay)

    def on_complete(self):
        self.dialog.complete_comment(self.index)

    def on_cancel(self):
        self.dialog.cancel_comment(self.index)


class DosyaYorumlariDialog(QDialog):
    def __init__(self, entry, parent=None, highlight_text=None):
        super().__init__(parent)
        self.setWindowTitle("Yorumlar")
        self.setModal(True)
        self.highlight_text = highlight_text
        self.resize(580, 680)
        self.entry = entry
        self.setMinimumSize(480, 500)

        # App reference resolution
        self.app = parent
        if not hasattr(self.app, "projeler"):
            if hasattr(parent, "_app"):
                self.app = parent._app
            elif hasattr(parent, "app"):
                self.app = parent.app
            elif hasattr(parent, "parent") and callable(parent.parent) and hasattr(parent.parent(), "app"):
                self.app = parent.parent().app

        self.pid = getattr(self.app, "_active_pid", None)
        self.p = self.app.projeler.get(self.pid) if (self.app and hasattr(self.app, "projeler") and self.pid) else None

        filename = entry.get("name", "Bilinmeyen Dosya")
        comment_count = len(entry.get("metadata", {}).get("comments", []))

        # ── Genel stil ──
        self.setStyleSheet("""
            QDialog {
                background: #0d1117;
                border: 1px solid #30363d;
                border-radius: 14px;
            }
            QScrollArea, QWidget#scroll_content {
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
        header_frame.setObjectName("comment_header")
        header_frame.setStyleSheet("""
            #comment_header {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                    stop:0 #161b22, stop:1 #1a2030);
                border-bottom: 1px solid #21262d;
                border-radius: 0px;
                padding: 0px;
            }
        """)
        header_lay = QVBoxLayout(header_frame)
        header_lay.setContentsMargins(24, 18, 24, 16)
        header_lay.setSpacing(6)

        title_row = QHBoxLayout()
        icon_lbl = QLabel("💬")
        icon_lbl.setStyleSheet("font-size: 22px; border: none; background: transparent;")
        title_lbl = QLabel("Dosya Yorumları")
        title_lbl.setStyleSheet("color: #e6edf3; font-size: 17px; font-weight: bold; border: none; background: transparent;")
        count_badge = QLabel(f"{comment_count}")
        count_badge.setStyleSheet("""
            color: #0d1117;
            background: #4fdbc8;
            border-radius: 10px;
            padding: 1px 9px;
            font-size: 12px;
            font-weight: bold;
            border: none;
        """)
        count_badge.setFixedHeight(22)
        self._count_badge = count_badge
        title_row.addWidget(icon_lbl)
        title_row.addSpacing(8)
        title_row.addWidget(title_lbl)
        title_row.addSpacing(8)
        title_row.addWidget(count_badge)
        title_row.addStretch()

        # X Kapatma butonu
        btn_close_header = QPushButton("✕")
        btn_close_header.setFixedSize(30, 30)
        btn_close_header.setCursor(Qt.PointingHandCursor)
        btn_close_header.setStyleSheet("""
            QPushButton {
                background: transparent;
                color: #8b949e;
                border: none;
                border-radius: 6px;
                font-size: 16px;
                font-weight: bold;
            }
            QPushButton:hover {
                background: rgba(229, 57, 53, 0.3);
                color: #e53935;
            }
        """)
        btn_close_header.clicked.connect(self.accept)
        title_row.addWidget(btn_close_header)

        file_lbl = QLabel(f"📄 {filename}")
        file_lbl.setStyleSheet("color: #8b949e; font-size: 12px; border: none; background: transparent;")
        file_lbl.setWordWrap(True)

        header_lay.addLayout(title_row)
        header_lay.addWidget(file_lbl)
        root.addWidget(header_frame)

        # ── Scroll Area ──
        self.scroll_area = QScrollArea()
        self.scroll_area.setWidgetResizable(True)
        self.scroll_area.setFrameShape(QFrame.NoFrame)

        self.scroll_content = QWidget()
        self.scroll_content.setObjectName("scroll_content")
        self.scroll_layout = QVBoxLayout(self.scroll_content)
        self.scroll_layout.setContentsMargins(16, 14, 16, 14)
        self.scroll_layout.setSpacing(10)
        self.scroll_area.setWidget(self.scroll_content)
        root.addWidget(self.scroll_area, 1)

        # ── Input Area ──
        input_frame = QFrame()
        input_frame.setStyleSheet("""
            QFrame {
                background: #161b22;
                border-top: 1px solid #21262d;
                border-radius: 0px;
            }
        """)
        input_outer = QVBoxLayout(input_frame)
        input_outer.setContentsMargins(16, 12, 16, 14)
        input_outer.setSpacing(8)

        self.input_text = CommentInputEdit(self.send_comment)
        self.input_text.setPlaceholderText("Yorumunuzu yazın... (Enter ile gönder, Shift+Enter yeni satır)")
        self.input_text.setFixedHeight(56)
        self.input_text.setStyleSheet("""
            QTextEdit {
                background: #0d1117;
                color: #e6edf3;
                border: 1px solid #30363d;
                border-radius: 10px;
                padding: 8px 12px;
                font-size: 13px;
            }
            QTextEdit:focus {
                border: 1px solid #4fdbc8;
            }
        """)

        send_row = QHBoxLayout()
        send_row.setSpacing(8)
        hint_lbl = QLabel("Shift+Enter → yeni satır")
        hint_lbl.setStyleSheet("color: #484f58; font-size: 11px; border: none; background: transparent;")
        send_row.addWidget(hint_lbl)
        send_row.addStretch()

        self.btn_send = QPushButton("✈ Gönder")
        self.btn_send.clicked.connect(self.send_comment)
        self.btn_send.setFixedHeight(36)
        self.btn_send.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                    stop:0 #238636, stop:1 #2ea043);
                color: #fff;
                border: none;
                border-radius: 8px;
                padding: 0 20px;
                font-size: 13px;
                font-weight: bold;
            }
            QPushButton:hover {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                    stop:0 #2ea043, stop:1 #3fb950);
            }
            QPushButton:pressed { background: #1a7f37; }
        """)

        btn_close_bottom = QPushButton("✕ Kapat")
        btn_close_bottom.clicked.connect(self.accept)
        btn_close_bottom.setFixedHeight(36)
        btn_close_bottom.setStyleSheet("""
            QPushButton {
                background: qlineargradient(x1:0, y1:0, x2:0, y2:1,
                    stop:0 #e53935, stop:1 #c62828);
                color: #fff;
                border: none;
                border-radius: 8px;
                padding: 0 20px;
                font-size: 13px;
                font-weight: bold;
            }
            QPushButton:hover {
                background: qlineargradient(x1:0, y1:0, x2:0, y2:1,
                    stop:0 #ef5350, stop:1 #d32f2f);
            }
            QPushButton:pressed { background: #b71c1c; }
        """)

        send_row.addWidget(btn_close_bottom)
        send_row.addWidget(self.btn_send)

        input_outer.addWidget(self.input_text)
        input_outer.addLayout(send_row)
        root.addWidget(input_frame)

        self.load_comments()

    def get_comments_json(self):
        comments = self.entry.setdefault("metadata", {}).setdefault("comments", [])
        for c in comments:
            if "status" not in c:
                c["status"] = "active"
        return json.dumps(comments)

    def add_comment(self, text):
        if not text.strip():
            return
        
        username = "Bilinmeyen Kullanıcı"
        if self.app and hasattr(self.app, "get_user_display_name"):
            try:
                username = self.app.get_user_display_name().split(",")[0].strip()
            except:
                pass
                
        import datetime
        now_str = datetime.datetime.now().strftime("%d.%m.%Y %H:%M")
        
        comments = self.entry.setdefault("metadata", {}).setdefault("comments", [])
        comments.append({
            "author": username,
            "text": text.strip(),
            "date": now_str,
            "status": "active"
        })
        self.entry.setdefault("metadata", {})["last_modified_by"] = username
        
        if self.app and self.pid and self.p:
            filename = self.entry.get("name", "Bilinmeyen Dosya")
            self.app.audit_log_ekle(self.pid, f"'{filename}' dosyasına yorum eklendi: '{text.strip()}'", action="YORUM_EKLEME", target=filename)
            self.app._proje_guncelle_sync(self.p)
            
        self.load_comments()

    def complete_comment(self, index):
        comments = self.entry.setdefault("metadata", {}).setdefault("comments", [])
        if 0 <= index < len(comments):
            comments[index]["status"] = "completed"
            
            if self.app and self.pid and self.p:
                filename = self.entry.get("name", "Bilinmeyen Dosya")
                comment_text = comments[index].get("text", "")
                self.app.audit_log_ekle(self.pid, f"'{filename}' dosyasındaki yorum tamamlandı: '{comment_text}'", action="YORUM_TAMAMLANDI", target=filename)
                self.app._proje_guncelle_sync(self.p)
                
            self.load_comments()

    def cancel_comment(self, index):
        comments = self.entry.setdefault("metadata", {}).setdefault("comments", [])
        if 0 <= index < len(comments):
            comments[index]["status"] = "cancelled"
            
            if self.app and self.pid and self.p:
                filename = self.entry.get("name", "Bilinmeyen Dosya")
                comment_text = comments[index].get("text", "")
                self.app.audit_log_ekle(self.pid, f"'{filename}' dosyasındaki yorum iptal edildi: '{comment_text}'", action="YORUM_IPTAL", target=filename)
                self.app._proje_guncelle_sync(self.p)
                
            self.load_comments()

    def send_comment(self):
        text = self.input_text.toPlainText().strip()
        if text:
            self.add_comment(text)
            self.input_text.clear()

    def load_comments(self):
        from PyQt5.QtCore import QTimer
        while self.scroll_layout.count():
            item = self.scroll_layout.takeAt(0)
            w = item.widget()
            if w:
                w.deleteLater()
                
        comments = self.entry.setdefault("metadata", {}).setdefault("comments", [])
        
        if not comments:
            t = _CURRENT_THEME
            self.empty_lbl = QLabel("Henüz yorum yapılmamış.")
            self.empty_lbl.setAlignment(Qt.AlignCenter)
            self.empty_lbl.setStyleSheet(f"color: {t['text3']}; font-size: 13px; padding: 40px;")
            self.scroll_layout.addWidget(self.empty_lbl)
            self.scroll_layout.addStretch()
        else:
            for idx, c in enumerate(comments):
                if "status" not in c:
                    c["status"] = "active"
                card = CommentCard(c, idx, self)
                self.scroll_layout.addWidget(card)
                
                if self.highlight_text and self.highlight_text in c.get("text", ""):
                    QTimer.singleShot(300, card.animate_highlight)
                    QTimer.singleShot(100, lambda card=card: self.scroll_area.ensureWidgetVisible(card))
                    
            self.scroll_layout.addStretch()
            
        QTimer.singleShot(50, self._scroll_to_bottom)

    def _scroll_to_bottom(self):
        self.scroll_area.verticalScrollBar().setValue(
            self.scroll_area.verticalScrollBar().maximum()
        )
