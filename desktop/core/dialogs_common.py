# -*- coding: utf-8 -*-
"""LabMate — ortak diyaloglar: mesaj, bilgi girişi, taban ve log (core.dialogs_common)."""
from PyQt5.QtWidgets import (
    QDialog, QVBoxLayout, QHBoxLayout, QLabel, QPushButton, QFrame,
    QGraphicsDropShadowEffect, QLineEdit, QTextEdit,
)
from PyQt5.QtCore import Qt
from PyQt5.QtGui import QColor

from core.theme import get_style
from core.ui_kit import make_btn, make_sep, make_label

PENDING_ALERTS = {}

# JS'ten gelen cevabın HİÇ GELMEDİĞİ durumda senkron bekleme döngüsünü
# kapatan üst sınır (ms). Testlerde monkeypatch ile kısaltılabilir.
ALERT_LOOP_TIMEOUT_MS = 30000


def _guvenli_bekle(loop, alert_id, zaman_asimi_ms=None):
    """``loop.exec_()`` ile senkron bekler; watchdog süresi dolarsa döngüyü kapatır.

    Python'un JS'e gönderdiği ``handlePyAlert`` / ``showCustomInput`` cevabı hiç
    gelmezse (JS hatası, modal ele geçirme, id ezilmesi) döngü sonsuza kadar
    dönemez: WebChannel tıkanır ve uygulama kalıcı donar (görev silme / sağ tık
    donmalarının kök nedeni). Bu yüzden her çağrıda taze kurulan tek seferlik
    bir ``QTimer`` süresi dolduğunda ``loop.quit()`` çağırır.

    Cevap normal yoldan gelirse döngü watchdog süresinden önce kapanır; timer'ın
    sonraki ateşi ``loop.isRunning()`` kontroli sayesinde zararsızdır. Kayda
    yazılan ``timed_out`` işareti, timeout'a varsayılan cevapla dönüldüğünü
    gösterir (geç gelen ``alert_response`` için ``pop`` zaten ``None`` default'ludur).
    """
    from PyQt5.QtCore import QTimer

    if zaman_asimi_ms is None:
        zaman_asimi_ms = ALERT_LOOP_TIMEOUT_MS

    def _zaman_asimi():
        if not loop.isRunning():
            return  # döngü normalde kapandı; geç ateşe gerek yok
        kayit = PENDING_ALERTS.get(alert_id)
        if kayit is not None:
            kayit["timed_out"] = True
        loop.quit()

    QTimer.singleShot(int(zaman_asimi_ms), _zaman_asimi)
    loop.exec_()


def _zaman_asimi_izi(alert_id, baslik):
    """``PENDING_ALERTS`` kaydını ``pop`` eder; zaman aşımı olduysa İZ bırakır.

    Watchdog süresi dolduğunda varsayılan cevaba (Hayır / Ok / boş) düşülüyordu
    ama ne kullanıcıya ne de loga tek bir iz yazılmıyordu (P1-3): "Hayır"
    yanıtının gerçek bir tercih mi yoksa sessiz bir zaman aşımı mı olduğu
    anlaşılamıyordu.

    UI toast'a gerek yok; kayıt tutan pencerenin ``log_ekle`` kanalı varsa
    oraya, yoksa ``print`` ile konsola yazılır.

    Returns:
        dict — ``pop`` edilen kayıt (zaman aşımı yoksa yalnızca kaydı döner).
    """
    kayit = PENDING_ALERTS.pop(alert_id, {}) or {}
    if not isinstance(kayit, dict) or not kayit.get("timed_out"):
        return kayit

    mesaj = f"[Dialog] Zaman asimi — varsayilan cevap kullanildi: {baslik}"
    fn = None
    try:
        from PyQt5.QtWidgets import QApplication
        pencere = QApplication.activeWindow()
        if pencere is None:
            pencere = next(
                (w for w in QApplication.topLevelWidgets()
                 if callable(getattr(w, "log_ekle", None))),
                None,
            )
        fn = getattr(pencere, "log_ekle", None)
    except Exception:
        fn = None
    try:
        if callable(fn):
            fn(mesaj)
        else:
            print(mesaj, flush=True)
    except Exception:
        print(mesaj, flush=True)
    return kayit


def _js_guvenli_metin(metin) -> str:
    """JS stringine gömme için metni güvenli hale getirir (XSS koruması).

    Sıra: ``\\`` → ``'`` → CRLF/CR normalize → ``<`` → ``\\x3c`` → ``\\n`` → ``<br>``.
    """
    s = str(metin if metin is not None else "")
    s = s.replace("\\", "\\\\")
    s = s.replace("'", "\\'")
    s = s.replace("\r\n", "\n").replace("\r", "\n")
    s = s.replace("<", "\\x3c")
    s = s.replace("\n", "<br>")
    return s

class ModernMessageBox(QDialog):
    Yes = 1
    No = 2
    Ok = 4
    
    def __init__(self, parent=None, title="", text="", msg_type="info", buttons=Ok):
        super().__init__(parent)
        self.setWindowTitle(title)
        self.setWindowFlags(Qt.Dialog | Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint)
        self.setAttribute(Qt.WA_TranslucentBackground)
        self.result_btn = self.No
        
        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        
        self.container = QFrame(self)
        self.container.setObjectName("msgContainer")
        self.container.setStyleSheet("""
            QFrame#msgContainer {
                background-color: rgba(24, 24, 27, 250);
                border: 1px solid rgba(255, 255, 255, 20);
                border-radius: 12px;
            }
        """)
        
        shadow = QGraphicsDropShadowEffect(self)
        shadow.setBlurRadius(20)
        shadow.setColor(QColor(0, 0, 0, 150))
        shadow.setOffset(0, 8)
        self.container.setGraphicsEffect(shadow)
        
        container_layout = QVBoxLayout(self.container)
        container_layout.setContentsMargins(24, 24, 24, 24)
        container_layout.setSpacing(16)
        
        # Header (Icon + Title)
        header_layout = QHBoxLayout()
        icon_lbl = QLabel()
        icon_map = {
            "info": "ℹ️",
            "warning": "⚠️",
            "critical": "❌",
            "question": "❓"
        }
        color_map = {
            "info": "#60A5FA",
            "warning": "#FBBF24",
            "critical": "#F87171",
            "question": "#A78BFA"
        }
        icon_lbl.setText(icon_map.get(msg_type, "ℹ️"))
        icon_lbl.setStyleSheet("font-size: 24px; background-color: transparent;")
        
        title_lbl = QLabel()
        title_lbl.setTextFormat(Qt.PlainText)
        title_lbl.setText(str(title or ""))
        title_lbl.setStyleSheet(f"font-size: 18px; font-weight: bold; color: {color_map.get(msg_type, '#FFFFFF')}; background-color: transparent;")
        
        header_layout.addWidget(icon_lbl)
        header_layout.addSpacing(8)
        header_layout.addWidget(title_lbl)
        header_layout.addStretch()
        
        # Text — PlainText: HTML/etiket gösterilmez (XSS yok)
        text_lbl = QLabel()
        text_lbl.setTextFormat(Qt.PlainText)
        text_lbl.setWordWrap(True)
        text_lbl.setText(str(text or "").replace("<br>", "\n"))
        text_lbl.setStyleSheet("font-size: 14px; color: #D1D5DB; line-height: 1.5; background-color: transparent;")
        
        # Buttons
        btn_layout = QHBoxLayout()
        btn_layout.addStretch()
        
        def create_btn(text, role, color):
            btn = QPushButton(text)
            btn.setCursor(Qt.PointingHandCursor)
            btn.setStyleSheet(f"""
                QPushButton {{
                    background-color: {color};
                    color: #111827;
                    border: none;
                    border-radius: 6px;
                    padding: 8px 24px;
                    font-size: 14px;
                    font-weight: 600;
                }}
                QPushButton:hover {{
                    background-color: {color}dd;
                }}
                QPushButton:pressed {{
                    background-color: {color}aa;
                }}
            """)
            btn.clicked.connect(lambda: self.on_btn_clicked(role))
            return btn
            
        def create_secondary_btn(text, role):
            btn = QPushButton(text)
            btn.setCursor(Qt.PointingHandCursor)
            btn.setStyleSheet(f"""
                QPushButton {{
                    background-color: transparent;
                    color: #D1D5DB;
                    border: 1px solid #4B5563;
                    border-radius: 6px;
                    padding: 8px 24px;
                    font-size: 14px;
                    font-weight: 500;
                }}
                QPushButton:hover {{
                    background-color: rgba(255, 255, 255, 10);
                }}
                QPushButton:pressed {{
                    background-color: rgba(255, 255, 255, 5);
                }}
            """)
            btn.clicked.connect(lambda: self.on_btn_clicked(role))
            return btn
            
        if buttons == self.Ok:
            btn_layout.addWidget(create_btn("Tamam", self.Ok, color_map.get(msg_type, "#60A5FA")))
        else:
            btn_layout.addWidget(create_secondary_btn("İptal / Hayır", self.No))
            btn_layout.addSpacing(12)
            btn_layout.addWidget(create_btn("Evet / Onayla", self.Yes, color_map.get(msg_type, "#60A5FA")))
            
        container_layout.addLayout(header_layout)
        container_layout.addWidget(text_lbl)
        container_layout.addSpacing(8)
        container_layout.addLayout(btn_layout)
        
        layout.addWidget(self.container)
        # Sizing
        text_lbl.adjustSize()
        self.setMinimumWidth(max(400, text_lbl.sizeHint().width() + 48))

    def on_btn_clicked(self, role):
        self.result_btn = role
        self.accept()

    @classmethod
    def information(cls, parent, title, text, *args, **kwargs):
        import uuid
        from PyQt5.QtCore import QEventLoop
        from PyQt5.QtWidgets import QApplication
        from PyQt5.QtWebEngineWidgets import QWebEngineView
        active_window = QApplication.activeWindow()
        web_view = None
        if hasattr(active_window, 'web_view'):
            web_view = active_window.web_view
        elif active_window:
            for child in active_window.findChildren(QWebEngineView):
                web_view = child
                break
                
        if not web_view:
            dlg = cls(parent, title, text, "info", cls.Ok)
            dlg.exec_()
            return cls.Ok

        alert_id = str(uuid.uuid4())
        loop = QEventLoop()
        PENDING_ALERTS[alert_id] = {"loop": loop, "response": True}
        
        safe_text = _js_guvenli_metin(text)
        safe_title = _js_guvenli_metin(title)
        
        js = f"window.handlePyAlert('{alert_id}', '{safe_title}', '{safe_text}', 'info', false);"
        web_view.page().runJavaScript(js)
        
        _guvenli_bekle(loop, alert_id)
        _zaman_asimi_izi(alert_id, title)
        return cls.Ok

    @classmethod
    def warning(cls, parent, title, text, *args, **kwargs):
        import uuid
        from PyQt5.QtCore import QEventLoop
        from PyQt5.QtWidgets import QApplication
        from PyQt5.QtWebEngineWidgets import QWebEngineView
        active_window = QApplication.activeWindow()
        web_view = None
        if hasattr(active_window, 'web_view'):
            web_view = active_window.web_view
        elif active_window:
            for child in active_window.findChildren(QWebEngineView):
                web_view = child
                break
                
        if not web_view:
            dlg = cls(parent, title, text, "warning", cls.Ok)
            dlg.exec_()
            return cls.Ok

        alert_id = str(uuid.uuid4())
        loop = QEventLoop()
        PENDING_ALERTS[alert_id] = {"loop": loop, "response": True}
        
        safe_text = _js_guvenli_metin(text)
        safe_title = _js_guvenli_metin(title)
        
        js = f"window.handlePyAlert('{alert_id}', '{safe_title}', '{safe_text}', 'warning', false);"
        web_view.page().runJavaScript(js)
        
        _guvenli_bekle(loop, alert_id)
        _zaman_asimi_izi(alert_id, title)
        return cls.Ok
        
    @classmethod
    def critical(cls, parent, title, text, *args, **kwargs):
        import uuid
        from PyQt5.QtCore import QEventLoop
        from PyQt5.QtWidgets import QApplication
        from PyQt5.QtWebEngineWidgets import QWebEngineView
        active_window = QApplication.activeWindow()
        web_view = None
        if hasattr(active_window, 'web_view'):
            web_view = active_window.web_view
        elif active_window:
            for child in active_window.findChildren(QWebEngineView):
                web_view = child
                break
                
        if not web_view:
            dlg = cls(parent, title, text, "critical", cls.Ok)
            dlg.exec_()
            return cls.Ok

        alert_id = str(uuid.uuid4())
        loop = QEventLoop()
        PENDING_ALERTS[alert_id] = {"loop": loop, "response": True}
        
        safe_text = _js_guvenli_metin(text)
        safe_title = _js_guvenli_metin(title)
        
        js = f"window.handlePyAlert('{alert_id}', '{safe_title}', '{safe_text}', 'critical', false);"
        web_view.page().runJavaScript(js)
        
        _guvenli_bekle(loop, alert_id)
        _zaman_asimi_izi(alert_id, title)
        return cls.Ok

    @classmethod
    def question(cls, parent, title, text, *args, **kwargs):
        import uuid
        from PyQt5.QtCore import QEventLoop
        from PyQt5.QtWidgets import QApplication, QMessageBox
        from PyQt5.QtWebEngineWidgets import QWebEngineView
        active_window = QApplication.activeWindow()
        web_view = None
        if hasattr(active_window, 'web_view'):
            web_view = active_window.web_view
        elif active_window:
            for child in active_window.findChildren(QWebEngineView):
                web_view = child
                break
        
        if not web_view:
            dlg = cls(parent, title, text, "question", cls.Yes | cls.No)
            dlg.exec_()
            return QMessageBox.Yes if dlg.result_btn == cls.Yes else QMessageBox.No

        alert_id = str(uuid.uuid4())
        loop = QEventLoop()
        PENDING_ALERTS[alert_id] = {"loop": loop, "response": False}
        
        safe_text = _js_guvenli_metin(text)
        safe_title = _js_guvenli_metin(title)
        
        js = f"window.handlePyAlert('{alert_id}', '{safe_title}', '{safe_text}', 'question', true);"
        web_view.page().runJavaScript(js)
        
        _guvenli_bekle(loop, alert_id)
        
        result = _zaman_asimi_izi(alert_id, title).get("response", False)
        return QMessageBox.Yes if result else QMessageBox.No

class ModernInputDialog(QDialog):
    def __init__(self, parent=None, title="", text="", placeholder="", default_text=""):
        super().__init__(parent)
        self.setWindowTitle(title)
        self.setWindowFlags(Qt.Dialog | Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint)
        self.setAttribute(Qt.WA_TranslucentBackground)
        self.input_text = ""
        self.is_accepted = False

        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        
        self.container = QFrame(self)
        self.container.setObjectName("msgContainer")
        
        # Add striped pattern if we can
        self.container.setStyleSheet("""
            QFrame#msgContainer {
                background-color: rgba(24, 24, 27, 250);
                border: 1px solid rgba(255, 255, 255, 20);
                border-radius: 12px;
                background-image: repeating-linear-gradient(
                    45deg,
                    transparent,
                    transparent 10px,
                    rgba(255, 255, 255, 0.02) 10px,
                    rgba(255, 255, 255, 0.02) 20px
                );
            }
        """)
        
        shadow = QGraphicsDropShadowEffect(self)
        shadow.setBlurRadius(20)
        shadow.setColor(QColor(0, 0, 0, 150))
        shadow.setOffset(0, 8)
        self.container.setGraphicsEffect(shadow)
        
        container_layout = QVBoxLayout(self.container)
        container_layout.setContentsMargins(24, 24, 24, 24)
        container_layout.setSpacing(16)
        
        # Header (Icon + Title)
        header_layout = QHBoxLayout()
        icon_lbl = QLabel("✍️")
        icon_lbl.setStyleSheet("font-size: 24px; background-color: transparent;")
        
        title_lbl = QLabel()
        title_lbl.setTextFormat(Qt.PlainText)
        title_lbl.setText(str(title or ""))
        title_lbl.setStyleSheet("font-size: 18px; font-weight: bold; color: #60A5FA; background-color: transparent;")
        
        header_layout.addWidget(icon_lbl)
        header_layout.addSpacing(8)
        header_layout.addWidget(title_lbl)
        header_layout.addStretch()
        
        # Text — PlainText: HTML/etiket gösterilmez (XSS yok)
        text_lbl = QLabel()
        text_lbl.setTextFormat(Qt.PlainText)
        text_lbl.setWordWrap(True)
        text_lbl.setText(str(text or "").replace("<br>", "\n"))
        text_lbl.setStyleSheet("font-size: 14px; color: #D1D5DB; line-height: 1.5; background-color: transparent;")

        # Input
        self.input_field = QLineEdit()
        self.input_field.setPlaceholderText(placeholder)
        if default_text:
            self.input_field.setText(default_text)
        self.input_field.setStyleSheet("""
            QLineEdit {
                background-color: rgba(17, 24, 39, 0.7);
                border: 1px solid #4B5563;
                border-radius: 8px;
                padding: 10px 14px;
                color: #F9FAFB;
                font-size: 14px;
            }
            QLineEdit:focus {
                border: 1px solid #60A5FA;
                background-color: rgba(31, 41, 55, 0.9);
            }
        """)
        
        # Buttons
        btn_layout = QHBoxLayout()
        btn_layout.addStretch()
        
        def create_btn(text, color, is_primary):
            btn = QPushButton(text)
            btn.setCursor(Qt.PointingHandCursor)
            if is_primary:
                btn.setStyleSheet(f"""
                    QPushButton {{
                        background-color: {color};
                        color: #111827;
                        border: none;
                        border-radius: 6px;
                        padding: 8px 24px;
                        font-size: 14px;
                        font-weight: 600;
                    }}
                    QPushButton:hover {{
                        background-color: {color}dd;
                    }}
                    QPushButton:pressed {{
                        background-color: {color}aa;
                    }}
                """)
            else:
                btn.setStyleSheet("""
                    QPushButton {
                        background-color: transparent;
                        color: #D1D5DB;
                        border: 1px solid #4B5563;
                        border-radius: 6px;
                        padding: 8px 24px;
                        font-size: 14px;
                        font-weight: 500;
                    }
                    QPushButton:hover {
                        background-color: rgba(255, 255, 255, 10);
                    }
                    QPushButton:pressed {
                        background-color: rgba(255, 255, 255, 5);
                    }
                """)
            return btn
            
        cancel_btn = create_btn("İptal", "", False)
        cancel_btn.clicked.connect(self.reject)
        
        ok_btn = create_btn("Onayla", "#60A5FA", True)
        ok_btn.clicked.connect(self.accept_input)
        
        btn_layout.addWidget(cancel_btn)
        btn_layout.addSpacing(12)
        btn_layout.addWidget(ok_btn)
        
        container_layout.addLayout(header_layout)
        container_layout.addWidget(text_lbl)
        container_layout.addWidget(self.input_field)
        container_layout.addSpacing(8)
        container_layout.addLayout(btn_layout)
        
        layout.addWidget(self.container)
        self.setMinimumWidth(400)

    def accept_input(self):
        self.input_text = self.input_field.text()
        self.is_accepted = True
        self.accept()

    @classmethod
    def getText(cls, parent, title, text, placeholder="", default_text=""):
        import uuid
        from PyQt5.QtCore import QEventLoop
        from PyQt5.QtWidgets import QApplication
        from PyQt5.QtWebEngineWidgets import QWebEngineView
        active_window = QApplication.activeWindow()
        web_view = None
        if hasattr(active_window, 'web_view'):
            web_view = active_window.web_view
        elif active_window:
            for child in active_window.findChildren(QWebEngineView):
                web_view = child
                break
                
        if not web_view:
            dlg = cls(parent, title, text, placeholder, default_text)
            dlg.exec_()
            return dlg.input_text, dlg.is_accepted

        alert_id = str(uuid.uuid4())
        loop = QEventLoop()
        PENDING_ALERTS[alert_id] = {"loop": loop, "response": "", "accepted": False}
        
        safe_text = _js_guvenli_metin(text)
        safe_title = _js_guvenli_metin(title)
        safe_placeholder = _js_guvenli_metin(placeholder)
        safe_default = _js_guvenli_metin(default_text)
        
        js = f"window.showCustomInput('{safe_title}', '{safe_text}', '{safe_default}', function(val){{ if (val !== null) {{ window.pyBackend.input_response('{alert_id}', true, val); }} else {{ window.pyBackend.input_response('{alert_id}', false, ''); }} }});"
        web_view.page().runJavaScript(js)
        
        _guvenli_bekle(loop, alert_id)
        
        res = _zaman_asimi_izi(alert_id, title)
        return res.get("response", ""), res.get("accepted", False)

# ══════════════════════════════════════════════════════════════════════════════
#  DİALOGLAR
# ══════════════════════════════════════════════════════════════════════════════
class BaseDialog(QDialog):
    def __init__(self, title, parent=None):
        super().__init__(parent)
        self.setWindowTitle(title); self.setModal(True); self.setStyleSheet(get_style())
        self.main_lay = QVBoxLayout(self)
        self.main_lay.setSpacing(14); self.main_lay.setContentsMargins(28,28,28,28)

    def _header(self, title, sub=""):
        self.main_lay.addWidget(make_label(title, bold=True, size=14))
        if sub:
            l = make_label(sub); l.setObjectName("content_subtitle"); self.main_lay.addWidget(l)
        self.main_lay.addWidget(make_sep())

    def _btn_row(self, ok_text="Kaydet"):
        row = QHBoxLayout(); row.addStretch()
        c = make_btn("İptal", "btn_secondary"); c.clicked.connect(self.reject)
        o = make_btn(ok_text, "btn_primary");   o.clicked.connect(self.accept)
        row.addWidget(c); row.addWidget(o); self.main_lay.addLayout(row); return o

class LogDialog(BaseDialog):
    def __init__(self, log_gecmisi, parent=None):
        super().__init__("Sistem Logları", parent); self.resize(500, 450)
        self._header("Sistem İşlem Logları", "Arka plan işlemleri ve hatalar")
        self.txt = QTextEdit(); self.txt.setReadOnly(True)
        for msg in log_gecmisi: self.txt.append(msg)
        self.main_lay.addWidget(self.txt)
        btn = make_btn("Kapat", "btn_primary"); btn.clicked.connect(self.accept)
        row = QHBoxLayout(); row.addStretch(); row.addWidget(btn); self.main_lay.addLayout(row)

    def add_log(self, msg): self.txt.append(msg)
