import sys
from PyQt5.QtWidgets import (QWidget, QVBoxLayout, QHBoxLayout, QTextEdit, 
                             QLineEdit, QPushButton, QLabel, QScrollArea, 
                             QFrame, QSizePolicy, QTextBrowser, QMenu, QDialog, QMessageBox)
from PyQt5.QtCore import Qt, pyqtSignal, QSize, QTimer, QRect
from PyQt5.QtGui import QFont, QColor, QPalette, QTextDocument, QTextCharFormat, QTextCursor

class ReviewDialog(QDialog):
    def __init__(self, selected_text, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Yorum Ekle (Peer Review)")
        self.resize(500, 300)
        lay = QVBoxLayout(self)
        
        lay.addWidget(QLabel("<b>Seçilen Metin:</b>"))
        self.lbl_sel = QTextBrowser()
        self.lbl_sel.setPlainText(selected_text)
        self.lbl_sel.setMaximumHeight(80)
        lay.addWidget(self.lbl_sel)
        
        lay.addWidget(QLabel("<b>Yorumunuz:</b>"))
        self.txt_comment = QTextEdit()
        lay.addWidget(self.txt_comment)
        
        lay.addWidget(QLabel("<b>Yazar Adı:</b>"))
        self.ent_author = QLineEdit()
        self.ent_author.setPlaceholderText("Örn: Dr. Ahmet")
        lay.addWidget(self.ent_author)
        
        btn_lay = QHBoxLayout()
        btn_save = QPushButton("Kaydet")
        btn_save.setStyleSheet("background-color: #2980b9; color: white; padding: 5px;")
        btn_save.clicked.connect(self.accept)
        btn_cancel = QPushButton("İptal")
        btn_cancel.clicked.connect(self.reject)
        
        btn_lay.addStretch()
        btn_lay.addWidget(btn_cancel)
        btn_lay.addWidget(btn_save)
        lay.addLayout(btn_lay)
        
    def get_data(self):
        return self.txt_comment.toPlainText().strip(), self.ent_author.text().strip()

class MessageBubble(QFrame):
    expansion_toggled = pyqtSignal()
    action_clicked = pyqtSignal(str)

    def __init__(self, text, sender="user", parent=None):
        super().__init__(parent)
        self.full_text = text
        self.display_text = text # Start with raw
        self.sender = sender
        self.expanded = True # Start expanded to show content as it arrives
        self.layout = QVBoxLayout(self)
        self.layout.setContentsMargins(10, 10, 10, 16) # Increased bottom margin to prevent text clipping
        self.layout.setSpacing(5)
        
        # Display Text Processing
        self.display_text = self._parse_tags(text) if sender != "user" else text
        
        # TextBrowser
        self.label = QTextBrowser()
        self.label.setOpenExternalLinks(False)
        self.label.anchorClicked.connect(self._handle_link)
        self.label.setSizePolicy(QSizePolicy.Expanding, QSizePolicy.MinimumExpanding)
        self.label.setStyleSheet("background: transparent; border: none; color: inherit;")
        self.label.setContextMenuPolicy(Qt.CustomContextMenu)
        self.label.customContextMenuRequested.connect(self._show_context_menu)
        
        if sender != "user":
            self._safe_set_markdown(self.display_text)
        else:
            self.label.setPlainText(self.display_text)
        
        # Expand/Collapse Button
        self.toggle_btn = QPushButton("Tamamını Gör...")
        self.toggle_btn.setFlat(True)
        self.toggle_btn.setStyleSheet("color: #3498db; text-align: left; font-weight: bold; padding: 2px;")
        self.toggle_btn.setCursor(Qt.PointingHandCursor)
        self.toggle_btn.clicked.connect(self.toggle_expansion)
        self.toggle_btn.hide()
        
        if sender == "user":
            self.setStyleSheet("background-color: #2c3e50; color: white; border-radius: 12px;")
            self.layout.setAlignment(Qt.AlignRight)
        else:
            self.setStyleSheet("background-color: #34495e; color: #ecf0f1; border-radius: 12px;")
            self.layout.setAlignment(Qt.AlignLeft)
        
        self.layout.addWidget(self.label)
        self.layout.addWidget(self.toggle_btn)
        
        self.setCursor(Qt.PointingHandCursor)
        self.setMouseTracking(True)
        
        # Initial check for height - increased delay for Qt layout stability
        QTimer.singleShot(200, self.check_collapse_needed)

    def _safe_set_markdown(self, text):
        if "\\begin{" in text or "\\documentclass" in text or "```latex" in text.lower() or "$$" in text:
            self.label.setPlainText(text)
        else:
            self.label.setMarkdown(text)

    def _parse_tags(self, text):
        import re
        # Support both old and new tag formats for backward compatibility
        specialist_match = re.search(r'<scientific_specialist_analysis>(.*?)(?:</scientific_specialist_analysis>|$)', text, re.DOTALL)
        thought_match = re.search(r'<dusunce_sureci>(.*?)(?:</dusunce_sureci>|$)', text, re.DOTALL)
        result_match = re.search(r'<sonuc_ve_oneri>(.*?)(?:</sonuc_ve_oneri>|$)', text, re.DOTALL)
        
        # Determine the internal analysis content
        internal_content = ""
        if specialist_match:
            internal_content = specialist_match.group(1).strip()
        elif thought_match:
            internal_content = thought_match.group(1).strip()
            
        # Determine the final response content
        final_response = text
        if specialist_match:
            final_response = text.split('</scientific_specialist_analysis>')[-1].strip()
            # If the tag wasn't closed correctly, try to find text outside
            if not final_response or final_response == text:
                final_response = text.replace(specialist_match.group(0), "").strip()
        elif result_match:
            final_response = result_match.group(1).strip()
            final_response = result_match.group(1).strip()
            
        # Phase 10: Parse Interactive Column Selectors
        # Example: [KOLON_SEC: ANOVA | G | Location, Group, Region]
        def _make_col_btns(match):
            test_n = match.group(1).strip()
            role = match.group(2).strip()
            cols = [c.strip() for c in match.group(3).split(',')]
            desc = "Lütfen analiz için **Gruplandırma** değişkenini seçin:" if role == "G" else "Lütfen analiz için **Değer (Y)** değişkenini seçin:"
            
            html = f"{desc}<br><br>"
            for c in cols:
                # Use a prominent button-like style
                html += f'<a href="action:mali_col|{test_n}|{role}|{c}" style="background-color:#2980b9; color:white; padding:5px 10px; border-radius:4px; text-decoration:none; margin-right:8px; display:inline-block; font-weight:bold;">{c}</a> '
            return html

        final_response = re.sub(
            r'\[KOLON_SEC:\s*(.*?)\s*\|\s*(.*?)\s*\|\s*(.*?)\]',
            _make_col_btns,
            final_response
        )

        # Phase 13: Styling DOSYA_SEC as a prominent button
        if "[DOSYA_SEC]" in final_response:
            btn_html = '<a href="action:select_file" style="background-color:#e67e22; color:white; padding:8px 15px; border-radius:6px; text-decoration:none; font-weight:bold; display:inline-block; border: 1px solid #d35400;">📂 Dosya Seçmek İçin Tıklayın</a>'
            # If the response was JUST the tag, add some context so it's not "empty"
            if final_response.strip() == "[DOSYA_SEC]":
                final_response = f"Lütfen çalışmamı istediğiniz veri dosyasını seçin:<br><br>{btn_html}"
            else:
                final_response = final_response.replace("[DOSYA_SEC]", f"<br><br>{btn_html}<br>")

        if internal_content and final_response:
            return f"**🧬 Bilimsel Uzman Analizi:**\n\n{internal_content}\n\n---\n\n**🤖 Darwin (Koordinatör):**\n\n{final_response}"
        elif internal_content:
            return f"**🧬 Bilimsel Uzman Analizi:**\n\n{internal_content}"
        return final_response

    def _handle_link(self, url):
        url_str = url.toString() if hasattr(url, "toString") else str(url)
        if url_str.startswith("review:"):
            self.action_clicked.emit(url_str)
            return
        clean_url = url_str.replace("action:", "")
        self.action_clicked.emit(clean_url)

    def _show_context_menu(self, pos):
        if self.sender != "assistant": return
        cursor = self.label.textCursor()
        if not cursor.hasSelection(): return
        
        menu = QMenu(self)
        menu.setStyleSheet("background-color: #2c3e50; color: white; border: 1px solid #34495e;")
        act_review = menu.addAction("Yorum Ekle (Peer Review)")
        
        action = menu.exec_(self.label.viewport().mapToGlobal(pos))
        if action == act_review:
            self._add_review(cursor)

    def _add_review(self, cursor):
        selected_text = cursor.selectedText()
        dlg = ReviewDialog(selected_text, self)
        if dlg.exec_():
            comment, author = dlg.get_data()
            if not comment: return
            
            import uuid, json, datetime
            rev_id = str(uuid.uuid4())[:8]
            
            fmt = QTextCharFormat()
            fmt.setBackground(QColor(255, 250, 205))
            fmt.setForeground(QColor(0, 0, 0))
            fmt.setAnchor(True)
            fmt.setAnchorHref("review:" + rev_id)
            fmt.setToolTip(f"{author}: {comment}")
            cursor.mergeCharFormat(fmt)
            
            meta = {
                "belge_id": "darwin_chat",
                "secilen_metin": selected_text,
                "yorum": comment,
                "yazar_adi": author,
                "zaman_damgasi": datetime.datetime.now().isoformat(),
                "rev_id": rev_id
            }
            self.action_clicked.emit(f"save_review|{json.dumps(meta)}")

    def check_collapse_needed(self):
        # Approximate 5 lines by height (approx 20px per line)
        line_count = self.display_text.count('\n') + 1
        # More robust check: if height > 100 pixels (roughly 4-5 lines)
        if self.label.height() > 100 or line_count > 4:
            self.set_expanded(False)
            self.toggle_btn.show()

    def set_expanded(self, expand=True):
        self.expanded = expand
        if expand:
            if self.sender != "user":
                self._safe_set_markdown(self.display_text)
            else:
                self.label.setPlainText(self.display_text)
            self.label.setMaximumHeight(16777215)
            self.toggle_btn.setText("Daha Az Göster")
        else:
            lines = self.display_text.split('\n')
            if len(lines) > 4:
                truncated = "\n".join(lines[:4]) + "\n\n[...] (**Devamını Gör**)"
                if self.sender != "user": self._safe_set_markdown(truncated)
                else: self.label.setPlainText(truncated)
                self.label.setMaximumHeight(16777215)
            elif len(self.display_text) > 300:
                truncated = self.display_text[:300] + "... (**Devamını Gör**)"
                if self.sender != "user": self._safe_set_markdown(truncated)
                else: self.label.setPlainText(truncated)
                self.label.setMaximumHeight(16777215)
            else:
                if self.sender != "user": self._safe_set_markdown(self.display_text)
                else: self.label.setPlainText(self.display_text)
                if self.label.height() > 100:
                    self.label.setMaximumHeight(100)
                else:
                    self.label.setMaximumHeight(16777215)
            
            self.toggle_btn.setText("Tamamını Gör...")
        
        # Force EVERYTHING to refresh
        self.label.adjustSize()
        self.adjustSize()
        self.updateGeometry()
        
        if self.parent() and self.parent().layout():
            self.parent().layout().activate()
        
        self.update()
        self.expansion_toggled.emit()

    def update_text(self, text):
        """Used for streaming updates"""
        self.full_text = text
        self.display_text = self._parse_tags(text) if self.sender != "user" else text
        if self.sender != "user":
            self._safe_set_markdown(self.display_text)
        else:
            self.label.setPlainText(self.display_text)
        self.adjustSize()
        self.updateGeometry()
        self.expansion_toggled.emit()

    def append_text(self, token):
        """Append a token during streaming"""
        self.full_text += token
        self.display_text = self._parse_tags(self.full_text) if self.sender != "user" else self.full_text
        if self.sender != "user":
            self._safe_set_markdown(self.display_text)
        else:
            self.label.setPlainText(self.display_text)
        self.adjustSize()
        self.updateGeometry()
        self.expansion_toggled.emit()

    def mouseReleaseEvent(self, event):
        # Triggered when clicking anywhere on the bubble!
        if event.button() == Qt.LeftButton:
            # First check for inline links (handled by QLabel's linkActivated if clicked on text)
            # This manual check is for clicking the padding/bubble area
            if self.sender == "assistant":
                action = None
                if "select_file" in self.full_text or "[DOSYA_SEC]" in self.full_text:
                    action = "select_file"
                elif "[KOLON_SEC]" in self.full_text:
                     pass
                
                if action == "select_file":
                    self.action_clicked.emit("select_file")
                elif action:
                    self.action_clicked.emit(action)
                    return
            
            self.toggle_expansion()
        super().mouseReleaseEvent(event)

    def toggle_expansion(self):
        self.set_expanded(not self.expanded)

class QSmartTextEdit(QTextEdit):
    """An auto-expanding text edit that handles Enter for sending and Shift+Enter for new line."""
    send_requested = pyqtSignal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setPlaceholderText("Analiz hakkında bir soru sor...")
        self.setVerticalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        self.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        self.setAcceptRichText(False)
        self.setTabChangesFocus(True)
        
        # Initial height
        self.setFixedHeight(45)
        self.textChanged.connect(self.auto_expand)
        
    def keyPressEvent(self, event):
        if event.key() in (Qt.Key_Return, Qt.Key_Enter):
            if event.modifiers() & Qt.ShiftModifier:
                super().keyPressEvent(event)
            else:
                self.send_requested.emit()
        else:
            super().keyPressEvent(event)

    def auto_expand(self):
        doc_height = self.document().size().height()
        # Clamp height between 45 and 150px
        new_height = max(45, min(150, int(doc_height) + 12))
        if self.height() != new_height:
            self.setFixedHeight(new_height)

class ChatPanel(QWidget):
    send_query = pyqtSignal(str)
    chat_action_requested = pyqtSignal(str)
    cancel_requested = pyqtSignal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.init_ui()

    def init_ui(self):
        self.attached_file_path = None
        self.layout = QVBoxLayout(self)
        
        # Header
        self.header = QLabel("🧬 Darwin - Akıllı Laboratuvar Koordinatörü")
        self.header.setFont(QFont("Arial", 12, QFont.Bold))
        self.header.setStyleSheet("color: #3498db; margin-bottom: 5px;")
        
        self.version_label = QLabel("v2.0 - Intelligence Phase 2 (3B)")
        self.version_label.setStyleSheet("color: #7f8c8d; font-size: 8pt;")
        
        self.layout.addWidget(self.header)
        self.layout.addWidget(self.version_label)
        
        # Scroll Area for Chat
        self.scroll = QScrollArea()
        self.scroll.setWidgetResizable(True)
        self.scroll.setFrameShape(QFrame.NoFrame)
        
        self.chat_container = QWidget()
        self.chat_layout = QVBoxLayout(self.chat_container)
        self.chat_layout.addStretch()
        
        self.scroll.setWidget(self.chat_container)
        self.layout.addWidget(self.scroll)
        
        # Real-time Stats Timer
        self.stats_timer = QTimer(self)
        self.stats_timer.timeout.connect(self._update_live_stats)
        self.stats_timer.start(2000) # Every 2 seconds
        
        # Badge Area (above input)
        self.badge_layout = QHBoxLayout()
        self.attach_badge = QLabel("")
        self.attach_badge.setStyleSheet("color: white; background-color: #e67e22; padding: 4px 8px; border-radius: 4px; font-weight: bold; font-size: 11px;")
        self.attach_badge.hide()
        
        self.clear_attach_btn = QPushButton("✕")
        self.clear_attach_btn.setFixedSize(20, 20)
        self.clear_attach_btn.setStyleSheet("color: white; background-color: #c0392b; border-radius: 10px; font-weight: bold; border: none;")
        self.clear_attach_btn.clicked.connect(self.clear_attachment)
        self.clear_attach_btn.hide()
        
        self.badge_layout.addWidget(self.attach_badge)
        self.badge_layout.addWidget(self.clear_attach_btn)
        self.badge_layout.addStretch()
        self.layout.addLayout(self.badge_layout)
        
        # Input Area
        self.input_layout = QHBoxLayout()
        
        self.attach_btn = QPushButton("+")
        self.attach_btn.setToolTip("Analiz için veri dosyası seç / değiştir")
        self.attach_btn.setFixedSize(30, 30)
        self.attach_btn.setStyleSheet("background-color: #f39c12; color: white; font-weight: bold; font-size: 16px; border-radius: 15px;")
        self.attach_btn.clicked.connect(lambda: self.chat_action_requested.emit("select_file_manual"))
        
        self.input_field = QSmartTextEdit()
        self.input_field.send_requested.connect(self.on_send)
        
        self.send_btn = QPushButton("Gönder")
        self.send_btn.setFixedSize(60, 45) # Match initial input height
        self.send_btn.clicked.connect(self.on_send)
        self.send_btn.setStyleSheet("background-color: #2980b9; color: white; font-weight: bold; border-radius: 4px;")
        
        self.input_layout.addWidget(self.attach_btn)
        self.input_layout.addWidget(self.input_field)
        self.input_layout.addWidget(self.send_btn)
        self.input_layout.setAlignment(self.send_btn, Qt.AlignBottom) # Keep button at bottom
        self.layout.addLayout(self.input_layout)
        
        # Status Bar
        self.status_layout = QHBoxLayout()
        self.ram_label = QLabel("RAM: -- MB")
        self.model_status = QLabel("Darwin v2.1 (Extreme Horizon)")
        self.status_layout.addWidget(self.ram_label)
        self.status_layout.addStretch()
        self.status_layout.addWidget(self.model_status)
        self.layout.addLayout(self.status_layout)
        
        # Thinking Indicator (Hidden by default)
        self.thinking_label = QLabel("🤔 Darwin düşünüyor...")
        self.thinking_label.setStyleSheet("color: #f1c40f; font-style: italic;")
        self.thinking_label.hide()
        self.layout.addWidget(self.thinking_label)

    def set_attachment(self, file_path):
        import os
        self.attached_file_path = file_path
        self.attach_badge.setText(f"📎 {os.path.basename(file_path)}")
        self.attach_badge.show()
        self.clear_attach_btn.show()

    def clear_attachment(self):
        self.attached_file_path = None
        self.attach_badge.hide()
        self.clear_attach_btn.hide()

    def add_message(self, text, sender="user"):
        # Collapse all previous messages before adding a new one
        for i in range(self.chat_layout.count()):
            item = self.chat_layout.itemAt(i)
            if item:
                widget = item.widget()
                if isinstance(widget, MessageBubble):
                    widget.set_expanded(False)
        
        bubble = MessageBubble(text, sender)
        bubble.expansion_toggled.connect(self._auto_scroll)
        if sender == "assistant":
            bubble.action_clicked.connect(self.chat_action_requested.emit)
        # Insert before the last stretch
        count = self.chat_layout.count()
        self.chat_layout.insertWidget(count - 1, bubble)
        
        # Auto-scroll to bottom
        QTimer.singleShot(150, lambda: self.scroll.verticalScrollBar().setValue(
            self.scroll.verticalScrollBar().maximum()
        ))
        return bubble

    def on_send(self):
        if self.send_btn.text() == "⏹ İptal":
            self.cancel_requested.emit()
            return
            
        text = self.input_field.toPlainText().strip()
        if text:
            self.add_message(text, "user")
            self.input_field.clear()
            self.send_query.emit(text)
            self.set_thinking(True)

    def set_thinking(self, state=True, text="🤔 Darwin düşünüyor..."):
        if state:
            self.thinking_label.setText(text)
            self.thinking_label.show()
            self.send_btn.setText("⏹ İptal")
            self.send_btn.setStyleSheet("background-color: #e74c3c; color: white; font-weight: bold;")
        else:
            self.thinking_label.hide()
            self.send_btn.setText("Gönder")
            self.send_btn.setStyleSheet("background-color: #2980b9; color: white; font-weight: bold;")

    def update_status(self, ram_mb, status_text):
        self.ram_label.setText(f"RAM: {ram_mb:.0f} MB")
        self.model_status.setText(f"Model: {status_text}")

    def _update_live_stats(self):
        try:
            import psutil
            import os
            # Get RSS memory of current process
            process = psutil.Process(os.getpid())
            mem = process.memory_info().rss / 1024 / 1024
            self.ram_label.setText(f"RAM: {mem:.0f} MB")
        except:
            pass

    def _auto_scroll(self):
        # Allow layout a moment to update then scroll
        QTimer.singleShot(50, lambda: self.scroll.verticalScrollBar().setValue(
            self.scroll.verticalScrollBar().maximum()
        ))

if __name__ == "__main__":
    from PyQt5.QtWidgets import QApplication
    app = QApplication(sys.argv)
    window = QWidget()
    main_layout = QVBoxLayout(window)
    chat = ChatPanel()
    main_layout.addWidget(chat)
    window.resize(400, 600)
    window.show()
    sys.exit(app.exec_())
