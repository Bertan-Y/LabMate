import os
import sys
from PyQt5.QtWidgets import (QWidget, QVBoxLayout, QHBoxLayout, QTextEdit, 
                             QLineEdit, QPushButton, QLabel, QScrollArea, 
                             QFrame, QSizePolicy, QTextBrowser, QGraphicsDropShadowEffect)
from PyQt5.QtCore import Qt, pyqtSignal, QSize, QTimer, QPropertyAnimation, QEasingCurve
from PyQt5.QtGui import QFont, QColor, QIcon

class AssistantBubble(QFrame):
    """Glassmorphic message bubble for the Darwin AI chat."""
    def __init__(self, text, sender="assistant", theme="dark", parent=None):
        super().__init__(parent)
        self.sender = sender
        self.setObjectName("chat_bubble_user" if sender == "user" else "chat_bubble_assistant")
        
        lay = QVBoxLayout(self)
        lay.setContentsMargins(18, 14, 18, 14)
        
        # Text display
        self.text_area = QTextBrowser()
        self.text_area.setOpenExternalLinks(True)
        self.text_area.setVerticalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        self.text_area.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        
        if sender == "assistant":
            self.full_text = text
            self._safe_set_markdown(text)
            text_color = "#e2e8f8" if theme == "dark" else "#1a1e2e"
        else:
            self.text_area.setPlainText(text)
            text_color = "#080e1e" if theme == "dark" else "#ffffff"
            
        self.text_area.setStyleSheet(f"""
            background: transparent; border: none;
            font-size: 14px; line-height: 1.6;
            color: {text_color};
            font-family: 'Inter', sans-serif;
        """)
        lay.addWidget(self.text_area)
        
        # Bubble styling
        if sender == "user":
            self.setStyleSheet(f"""
                #chat_bubble_user {{
                    background: qlineargradient(x1:0, y1:0, x2:1, y2:1,
                        stop:0 #4fdbc8, stop:1 #2dd4a8);
                    border-radius: 18px;
                    border-bottom-right-radius: 4px;
                    margin-left: 60px;
                }}
            """)
        else:
            bg = "#111a30" if theme == "dark" else "#f0f2f7"
            border = "rgba(79,219,200,0.12)" if theme == "dark" else "rgba(0,156,138,0.15)"
            self.setStyleSheet(f"""
                #chat_bubble_assistant {{
                    background: {bg};
                    border: 1px solid {border};
                    border-radius: 18px;
                    border-top-left-radius: 4px;
                    margin-right: 40px;
                }}
            """)
            
        self.expanded = False
        self.setCursor(Qt.PointingHandCursor)
        QTimer.singleShot(50, self._adjust_height)

    def _safe_set_markdown(self, text):
        if "\\begin{" in text or "\\documentclass" in text or "```latex" in text.lower() or "$$" in text:
            self.text_area.setPlainText(text)
        else:
            self.text_area.setMarkdown(text)

    def append_text(self, token):
        if not hasattr(self, 'full_text'):
            self.full_text = self.text_area.toPlainText()
        self.full_text += token
        self._safe_set_markdown(self.full_text)
        if not self.expanded:
            self._adjust_height()

    def mousePressEvent(self, event):
        self.expanded = not self.expanded
        self._adjust_height()
        super().mousePressEvent(event)

    def _adjust_height(self):
        doc_height = self.text_area.document().size().height()
        line_height = self.text_area.fontMetrics().lineSpacing()
        
        if not self.expanded:
            limit_h = line_height * 3 + 15
            self.text_area.setVerticalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        else:
            limit_h = line_height * 9 + 15
            if doc_height > limit_h:
                self.text_area.setVerticalScrollBarPolicy(Qt.ScrollBarAsNeeded)
            else:
                self.text_area.setVerticalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        
        h_to_set = int(min(doc_height + 15, limit_h))
        self.text_area.setFixedHeight(h_to_set)
        self.setFixedHeight(h_to_set + 35)

class QSmartTextEdit(QTextEdit):
    """Auto-expanding text edit with Enter-to-send."""
    send_requested = pyqtSignal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setPlaceholderText("Darwin'e bir soru sorun...")
        self.setVerticalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        self.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        self.setAcceptRichText(False)
        self.setTabChangesFocus(True)
        self.setFixedHeight(48)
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
        new_height = max(48, min(150, int(doc_height) + 14))
        if self.height() != new_height:
            self.setFixedHeight(new_height)

class AssistantChatPanel(QWidget):
    """Cyber-Research styled Darwin AI chat panel."""
    send_query = pyqtSignal(str)
    chat_action_requested = pyqtSignal(str)
    cancel_requested = pyqtSignal()

    def __init__(self, theme="dark", parent=None):
        super().__init__(parent)
        self.theme = theme
        self.init_ui()

    def init_ui(self):
        bg = "#080e1e" if self.theme == "dark" else "#f0f2f7"
        accent = "#4fdbc8" if self.theme == "dark" else "#009c8a"
        border = "#1e2d4a" if self.theme == "dark" else "#c0c6d4"
        input_bg = "#0f1730" if self.theme == "dark" else "#f8faff"
        text2 = "#6b7394"
        
        self.setStyleSheet(f"background-color: {bg};")
        
        main_lay = QVBoxLayout(self)
        main_lay.setContentsMargins(0, 0, 0, 0)
        main_lay.setSpacing(0)
        
        # Chat scroll area
        self.scroll = QScrollArea()
        self.scroll.setWidgetResizable(True)
        self.scroll.setFrameShape(QFrame.NoFrame)
        self.scroll.setStyleSheet("background: transparent;")
        
        self.container = QWidget()
        self.container.setStyleSheet("background: transparent;")
        self.chat_lay = QVBoxLayout(self.container)
        self.chat_lay.setContentsMargins(20, 24, 20, 20)
        self.chat_lay.setSpacing(16)
        self.chat_lay.addStretch(1)
        
        self.scroll.setWidget(self.container)
        main_lay.addWidget(self.scroll)
        
        # Status bar
        self.status_bar = QFrame()
        self.status_bar.setFixedHeight(32)
        self.status_bar.setStyleSheet(f"background: transparent; color: {text2}; font-size: 11px;")
        status_lay = QHBoxLayout(self.status_bar)
        status_lay.setContentsMargins(20, 0, 20, 0)
        
        self.thinking_label = QLabel("")
        self.thinking_label.setStyleSheet(f"color: {accent}; font-style: italic; font-weight: 600; font-size: 12px;")
        self.ram_label = QLabel("RAM: -- MB")
        self.ram_label.setStyleSheet(f"color: {text2}; font-family: 'JetBrains Mono', monospace; font-size: 11px;")
        
        status_lay.addWidget(self.thinking_label)
        status_lay.addStretch()
        status_lay.addWidget(self.ram_label)
        main_lay.addWidget(self.status_bar)
        
        # Input area
        input_frame = QFrame()
        input_frame.setStyleSheet(f"""
            QFrame {{
                background: {input_bg};
                border-top: 1px solid {border};
                padding: 0px;
            }}
        """)
        self.input_layout = QHBoxLayout(input_frame)
        self.input_layout.setContentsMargins(12, 10, 12, 10)
        self.input_layout.setSpacing(8)
        
        # Attach button
        self.attach_btn = QPushButton("+")
        self.attach_btn.setFixedSize(36, 36)
        self.attach_btn.setStyleSheet(f"""
            QPushButton {{
                background: rgba(79,219,200,0.15);
                color: {accent}; font-weight: bold; font-size: 18px;
                border-radius: 18px; border: 1px solid rgba(79,219,200,0.2);
            }}
            QPushButton:hover {{
                background: rgba(79,219,200,0.3);
                border-color: {accent};
            }}
        """)
        self.attach_btn.clicked.connect(lambda: self.chat_action_requested.emit("select_file_manual"))
        
        # Mic button
        self.mic_btn = QPushButton()
        self.mic_btn.setIcon(QIcon(os.path.join(os.path.dirname(__file__), "mic_icon.svg")))
        self.mic_btn.setIconSize(QSize(18, 18))
        self.mic_btn.setToolTip("Sesle Yaz")
        self.mic_btn.setFixedSize(36, 36)
        self.mic_btn.setStyleSheet(f"""
            QPushButton {{
                background: rgba(255,92,92,0.15);
                color: #ff5c5c; font-weight: bold; font-size: 14px;
                border-radius: 18px; border: 1px solid rgba(255,92,92,0.2);
            }}
            QPushButton:hover {{
                background: rgba(255,92,92,0.3);
                border-color: #ff5c5c;
            }}
        """)
        self.mic_btn.clicked.connect(lambda: self.chat_action_requested.emit("toggle_voice"))
        
        # Input field
        self.input_field = QSmartTextEdit()
        self.input_field.setStyleSheet(f"""
            QTextEdit {{
                background: transparent;
                border: 1px solid {border};
                border-radius: 12px;
                padding: 10px 16px;
                color: #e2e8f8;
                font-family: 'Inter', sans-serif;
                font-size: 14px;
            }}
            QTextEdit:focus {{
                border-color: {accent};
            }}
        """)
        self.input_field.send_requested.connect(self._on_send)
        
        # Send button
        self.send_btn = QPushButton("Gönder")
        self.send_btn.setFixedSize(76, 48)
        self.send_btn.clicked.connect(self._on_send)
        self.send_btn.setStyleSheet(f"""
            QPushButton {{
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1,
                    stop:0 {accent}, stop:1 #2dd4a8);
                color: #080e1e; font-weight: 700;
                border-radius: 12px; font-size: 13px;
                font-family: 'Inter', sans-serif;
            }}
            QPushButton:hover {{
                background: qlineargradient(x1:0, y1:0, x2:1, y2:1,
                    stop:0 #71f8e4, stop:1 {accent});
            }}
        """)
        
        self.input_layout.addWidget(self.attach_btn)
        self.input_layout.addWidget(self.mic_btn)
        self.input_layout.addWidget(self.input_field)
        self.input_layout.addWidget(self.send_btn)
        self.input_layout.setAlignment(self.send_btn, Qt.AlignBottom)
        
        main_lay.addWidget(input_frame)

    def _on_send(self):
        text = self.input_field.toPlainText().strip()
        if text:
            self.add_message(text, sender="user")
            self.send_query.emit(text)
            self.input_field.clear()

    def add_message(self, text, sender="assistant"):
        bubble = AssistantBubble(text, sender, theme=self.theme)
        self.chat_lay.insertWidget(self.chat_lay.count() - 1, bubble)
        QTimer.singleShot(100, self._auto_scroll)
        return bubble

    def _auto_scroll(self):
        self.scroll.verticalScrollBar().setValue(self.scroll.verticalScrollBar().maximum())

    def set_mic_active(self, state=True):
        if state:
            self.mic_btn.setStyleSheet("""
                QPushButton {
                    background: rgba(255,209,102,0.3);
                    color: #ffd166; font-weight: bold; font-size: 14px;
                    border-radius: 18px; border: 1px solid rgba(255,209,102,0.5);
                }
            """)
            self.mic_btn.setIcon(QIcon())
            self.mic_btn.setText("■")
        else:
            self.mic_btn.setStyleSheet("""
                QPushButton {
                    background: rgba(255,92,92,0.15);
                    color: #ff5c5c; font-weight: bold; font-size: 14px;
                    border-radius: 18px; border: 1px solid rgba(255,92,92,0.2);
                }
                QPushButton:hover {
                    background: rgba(255,92,92,0.3);
                    border-color: #ff5c5c;
                }
            """)
            self.mic_btn.setIcon(QIcon(os.path.join(os.path.dirname(__file__), "mic_icon.svg")))
            self.mic_btn.setText("")

    def set_thinking(self, state=True, text="Darwin düşünüyor..."):
        self.thinking_label.setText(text if state else "")
        self.send_btn.setEnabled(not state)
        if state:
            self._auto_scroll()

    def update_status(self, ram_mb, status_text):
        self.ram_label.setText(f"RAM: {ram_mb:.0f} MB | {status_text}")

    # Compatibility methods
    def set_attachment(self, file_path):
        pass  # Badge handled by labmate_ui ChatPanel
        
    def clear_attachment(self):
        pass

if __name__ == "__main__":
    from PyQt5.QtWidgets import QApplication
    app = QApplication(sys.argv)
    window = AssistantChatPanel(theme="dark")
    window.resize(450, 700)
    window.add_message("Merhaba! Ben Darwin, yapay zeka destekli laboratuvar koordinatörünüz. Size nasıl yardımcı olabilirim?")
    window.show()
    sys.exit(app.exec_())
