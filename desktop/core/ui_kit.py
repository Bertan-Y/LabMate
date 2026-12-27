# -*- coding: utf-8 -*-
"""LabMate — yumuşak kaydırma, animasyonlu stack ve UI fabrikaları (core.ui_kit)."""
import importlib as _importlib
_imp = _importlib.import_module("import")
_ico = _imp._ico
_ICONS = _imp._ICONS
_FONT_FAMILY = _imp._FONT_FAMILY
IS_MAC = _imp.IS_MAC
IS_WINDOWS = _imp.IS_WINDOWS

from core import theme as _theme
from core.theme import get_style

from PyQt5.QtCore import QObject, QTimer, Qt, QPropertyAnimation, QEasingCurve, pyqtProperty, pyqtSignal
from PyQt5.QtWidgets import QStackedWidget, QPushButton, QFrame, QLabel, QVBoxLayout, QHBoxLayout, QMenu
from PyQt5.QtGui import QPainter

# ══════════════════════════════════════════════════════════════════════════════
#  SMOOTH SCROLL HELPER — Tüm kaydırılabilir widget'lara yumuşak animasyon
# ══════════════════════════════════════════════════════════════════════════════
class SmoothScrollHelper(QObject):
    """QScrollArea / QListWidget / QTreeWidget'a yumuşak kinetik kaydırma kazandırır.
    
    Kullanım:
        helper = SmoothScrollHelper(widget)
        helper.attach()
    veya tek satırda:
        SmoothScrollHelper.apply(widget)
    """
    _STEP_MS  = 12      # animasyon güncelleme aralığı (ms)
    _STEPS    = 20      # toplam adım sayısı (toplam süre ≈ 240ms)
    _SPEED    = 120     # tek wheel tick'e karşılık gelen piksel miktarı

    def __init__(self, widget):
        super().__init__(widget)
        self._widget   = widget
        self._scrollbar = None
        self._target   = 0
        self._current  = 0.0
        self._remaining = 0
        self._timer    = QTimer(self)
        self._timer.setInterval(self._STEP_MS)
        self._timer.timeout.connect(self._tick)

    # ── genel uygulama helper'ı ──────────────────────────────────────────────
    @classmethod
    def apply(cls, widget):
        """Widget'ı tespit edip uygun scrollbar'a smooth scroll bağlar."""
        h = cls(widget)
        h.attach()
        return h

    def attach(self):
        w = self._widget
        # QScrollArea → viewport üzerinden
        if hasattr(w, 'verticalScrollBar'):
            self._scrollbar = w.verticalScrollBar()
            # wheelEvent'i yönlendir
            viewport = w.viewport() if hasattr(w, 'viewport') else w
            viewport.installEventFilter(self)
            w.installEventFilter(self)
        return self

    def eventFilter(self, obj, event):
        from PyQt5.QtCore import QEvent
        if event.type() == QEvent.Wheel and self._scrollbar:
            delta = event.angleDelta().y()
            # Ctrl+Wheel → zoom amaçlı olabilir, geçir
            if event.modifiers() & Qt.ControlModifier:
                return False
            pixels = -int(delta / 120.0 * self._SPEED)
            self._target = max(
                self._scrollbar.minimum(),
                min(self._scrollbar.maximum(), self._scrollbar.value() + pixels)
            )
            self._current = float(self._scrollbar.value())
            self._remaining = self._STEPS
            if not self._timer.isActive():
                self._timer.start()
            return True  # olayı tüket — native scroll olmasın
        return False

    def _tick(self):
        if self._remaining <= 0 or not self._scrollbar:
            self._timer.stop()
            return
        # Ease-out cubic: hızlı başlar, sonunda yavaşlar
        t = 1.0 - (self._remaining / self._STEPS)
        ease = 1.0 - (1.0 - t) ** 3
        new_val = self._current + (self._target - self._current) * ease
        self._scrollbar.setValue(int(round(new_val)))
        self._remaining -= 1
        if self._remaining <= 0:
            self._scrollbar.setValue(self._target)
            self._timer.stop()


class AnimatedStackedWidget(QStackedWidget):
    def __init__(self, parent=None):
        super().__init__(parent)
        self._fade_val = 0.0
        self._is_animating = False
        self._next_index = -1
        self._pixmap_current = None
        self._pixmap_next = None
        self._animation = QPropertyAnimation(self, b"fade_value")
        self._animation.setEasingCurve(QEasingCurve.InOutQuad)
        self._animation.setDuration(150)

    @pyqtProperty(float)
    def fade_value(self):
        return self._fade_val

    @fade_value.setter
    def fade_value(self, val):
        self._fade_val = val
        self.update()

    def setCurrentIndex(self, index):
        if self._is_animating or index == self.currentIndex() or index < 0 or index >= self.count():
            super().setCurrentIndex(index)
            return

        self._next_index = index
        self._is_animating = True

        current_widget = self.currentWidget()
        next_widget = self.widget(index)
        
        if current_widget and next_widget:
            # QWebEngineView'dan grab() siyah pixmap döndürür — atla
            from PyQt5.QtWebEngineWidgets import QWebEngineView
            if isinstance(current_widget, QWebEngineView) or isinstance(next_widget, QWebEngineView):
                self._pixmap_current = None
                self._pixmap_next = None
            else:
                try:
                    self._pixmap_current = current_widget.grab()
                    next_widget.setGeometry(current_widget.geometry())
                    self._pixmap_next = next_widget.grab()
                except Exception:
                    self._pixmap_current = None
                    self._pixmap_next = None

        super().setCurrentIndex(index)
        if next_widget:
            next_widget.show()

        # QWebEngineView varsa animasyonsuz geçiş yap (siyah flash önlemi)
        if self._pixmap_current is None and self._pixmap_next is None:
            self._is_animating = False
            if self.currentWidget():
                self.currentWidget().show()
            self.update()
            return

        self._animation.setStartValue(0.0)
        self._animation.setEndValue(1.0)
        self._animation.finished.connect(self._on_animation_finished)
        self._animation.start()

    def setCurrentWidget(self, widget):
        self.setCurrentIndex(self.indexOf(widget))

    def _on_animation_finished(self):
        self._animation.finished.disconnect(self._on_animation_finished)
        self._is_animating = False
        self._pixmap_current = None
        self._pixmap_next = None
        if self.currentWidget():
            self.currentWidget().show()
        self.update()

    def paintEvent(self, event):
        if self._is_animating and self._pixmap_current and self._pixmap_next:
            try:
                painter = QPainter(self)
                painter.setOpacity(1.0 - self._fade_val)
                painter.drawPixmap(0, 0, self._pixmap_current)
                painter.setOpacity(self._fade_val)
                painter.drawPixmap(0, 0, self._pixmap_next)
                painter.end()
            except Exception:
                super().paintEvent(event)
        else:
            super().paintEvent(event)

# ══════════════════════════════════════════════════════════════════════════════
#  YARDIMCI UI FABRİKALARI
# ══════════════════════════════════════════════════════════════════════════════
def make_btn(text, obj="btn_secondary", parent=None):
    b = QPushButton(text, parent)
    b.setObjectName(obj)
    b.setCursor(Qt.PointingHandCursor)
    return b

def make_sep(parent=None):
    l = QFrame(parent)
    l.setFrameShape(QFrame.HLine)
    l.setFrameShadow(QFrame.Sunken)
    return l

def make_label(text, obj="", bold=False, size=None, color=None, parent=None):
    l = QLabel(text, parent)
    if obj: l.setObjectName(obj)
    if bold or size:
        f = l.font()
        f.setBold(bool(bold))
        if size: f.setPointSize(size)
        l.setFont(f)
    if color:
        l.setStyleSheet(f"color: {color};")
    return l

class InfoCard(QFrame):
    def __init__(self, title, value, parent=None):
        super().__init__(parent)
        self.setObjectName("info_card")
        lay = QVBoxLayout(self)
        lay.setContentsMargins(16, 14, 16, 14)
        lay.setSpacing(4)
        lay.addWidget(make_label(title.upper(), "info_card_title"))
        lay.addWidget(make_label(value, "info_card_value", bold=True, size=22))

# ══════════════════════════════════════════════════════════════════════════════
#  PROJECT CARD — Sağ tık silme desteği
# ══════════════════════════════════════════════════════════════════════════════
class ProjectCard(QFrame):
    clicked            = pyqtSignal(str)
    delete_requested   = pyqtSignal(str)
    rename_requested   = pyqtSignal(str)
    share_requested    = pyqtSignal(str)

    def __init__(self, proje, selected=False, parent=None):
        super().__init__(parent)
        self.pid  = proje["id"]
        self._sel = selected
        self.setCursor(Qt.PointingHandCursor)
        self._apply_style()
        self.setContextMenuPolicy(Qt.CustomContextMenu)
        self.customContextMenuRequested.connect(self._context_menu)

        lay = QVBoxLayout(self)
        lay.setContentsMargins(14, 12, 14, 12)
        lay.setSpacing(3)
        top = QHBoxLayout()
        nm  = QLabel(proje["ad"][:26] + ("…" if len(proje["ad"]) > 26 else ""))
        nm.setObjectName("project_name")
        top.addWidget(nm)
        pending = sum(1 for g in proje.get("todo_list", []) if not g.get("completed"))
        if pending:
            badge = QLabel(str(pending))
            badge.setObjectName("badge_todo")
            top.addWidget(badge)
        top.addStretch()
        dt = QLabel(proje.get("baslangic", ""))
        dt.setObjectName("project_date")
        lay.addLayout(top)
        lay.addWidget(dt)

    def _apply_style(self):
        t = _theme._CURRENT_THEME
        if self._sel:
            self.setStyleSheet(
                f"QFrame {{ background:{t['accent_dark']}; border:1.5px solid {t['accent']}; "
                f"border-radius:12px; margin:3px 10px; padding:0px; }}"
            )
        else:
            self.setStyleSheet(
                f"QFrame {{ background:{t['bg3']}; border:1px solid {t['border']}; "
                f"border-radius:12px; margin:3px 10px; padding:0px; }} "
                f"QFrame:hover {{ border-color:{t['accent']}; background:{t['bg4']}; }}"
            )

    def set_selected(self, v):
        self._sel = v
        self._apply_style()

    def mousePressEvent(self, e):
        if e.button() == Qt.LeftButton:
            self.clicked.emit(self.pid)

    def _context_menu(self, pos):
        menu = QMenu(self)
        menu.setStyleSheet(get_style())
        a_ren = menu.addAction(f"{_ico('rename')}   Yeniden Adlandır")
        menu.addSeparator()
        a_share = menu.addAction(f"{_ico('folder_upload')}   Projeyi Paylaş (Drive)")
        a_del = menu.addAction(f"{_ico('delete')}   Projeyi Sil")
        act = menu.exec_(self.mapToGlobal(pos))
        if act == a_del:
            self.delete_requested.emit(self.pid)
        elif act == a_ren:
            self.rename_requested.emit(self.pid)
        elif act == a_share:
            self.share_requested.emit(self.pid)
