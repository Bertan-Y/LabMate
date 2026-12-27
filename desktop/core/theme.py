# -*- coding: utf-8 -*-
"""LabMate — tema paletleri, global CSS üretimi ve tema önbelleği (core.theme)."""
import importlib as _importlib
_imp = _importlib.import_module("import")
_FONT_FAMILY = _imp._FONT_FAMILY

# ══════════════════════════════════════════════════════════════════════════════
#  TEMA PALETLERİ & CSS
# ══════════════════════════════════════════════════════════════════════════════
ACCENT = "#00d4aa"

DARK = {
    "bg": "#0b0f19", "bg2": "#0d1117", "bg3": "#161b22", "bg4": "#1c2128",
    "border": "#21262d", "border2": "#30363d", "text": "#c9d1d9",
    "text2": "#8b949e", "text3": "#484f58", "accent": "#00d4aa",
    "accent_dark": "#0d2a24", "danger": "#f78166", "success": "#56d364", "warn": "#f0883e",
}

LIGHT = {
    "bg": "#f6f8fa", "bg2": "#ffffff", "bg3": "#f0f2f5", "bg4": "#e8eaed",
    "border": "#d0d7de", "border2": "#b9c0c9", "text": "#1f2328",
    "text2": "#57606a", "text3": "#8c959f", "accent": "#00a87e",
    "accent_dark": "#d8f3ec", "danger": "#cf222e", "success": "#1a7f37", "warn": "#d4580c",
}

def build_style(t: dict) -> str:
    return f"""
QWidget {{ background: {t['bg']}; color: {t['text']}; font-family: {_FONT_FAMILY}; font-size: 13px; }}
QDialog {{ background: {t['bg2']}; border: 1px solid {t['border']}; border-radius: 14px; }}
QScrollArea {{ border: none; background: transparent; }}
QScrollBar:vertical {{ background: transparent; width: 6px; border-radius: 3px; margin: 3px 0; }}
QScrollBar::handle:vertical {{ background: rgba(255,255,255,0.12); border-radius: 3px; min-height: 36px; }}
QScrollBar::handle:vertical:hover {{ background: {t['accent']}; }}
QScrollBar::handle:vertical:pressed {{ background: {t['accent']}; opacity: 0.9; }}
QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {{ height: 0; background: none; border: none; }}
QScrollBar::add-page:vertical, QScrollBar::sub-page:vertical {{ background: none; }}
QScrollBar:horizontal {{ background: transparent; height: 6px; border-radius: 3px; margin: 0 3px; }}
QScrollBar::handle:horizontal {{ background: rgba(255,255,255,0.12); border-radius: 3px; min-width: 36px; }}
QScrollBar::handle:horizontal:hover {{ background: {t['accent']}; }}
QScrollBar::handle:horizontal:pressed {{ background: {t['accent']}; opacity: 0.9; }}
QScrollBar::add-line:horizontal, QScrollBar::sub-line:horizontal {{ width: 0; background: none; border: none; }}
QScrollBar::add-page:horizontal, QScrollBar::sub-page:horizontal {{ background: none; }}
#sidebar {{ background: {t['bg2']}; border-right: 1px solid {t['border']}; min-width: 268px; max-width: 268px; }}
#logo_label {{ color: {t['accent']}; font-size: 23px; font-weight: 700; letter-spacing: 2px; padding: 28px 20px 4px 20px; }}
#version_label {{ color: {t['text3']}; font-size: 10px; padding: 0 20px 18px 20px; letter-spacing: 1px; }}
#sidebar_section {{ color: {t['text3']}; font-size: 10px; font-weight: 700; letter-spacing: 2px; padding: 14px 20px 6px 20px; }}
#sidebar_btn {{ background: transparent; color: {t['text2']}; border: none; border-radius: 8px; padding: 9px 14px; text-align: left; font-size: 13px; }}
#sidebar_btn:hover {{ background: {t['bg3']}; color: {t['text']}; }}
#project_card {{ background: {t['bg3']}; border: 1px solid {t['border']}; border-radius: 12px; margin: 3px 10px; padding: 12px 14px; }}
#project_card:hover {{ border-color: {t['accent']}; background: {t['bg4']}; }}
#project_card_sel {{ background: {t['accent_dark']}; border: 1.5px solid {t['accent']}; border-radius: 12px; margin: 3px 10px; padding: 12px 14px; }}
#project_name {{ font-weight: 600; font-size: 13px; color: {t['text']}; }}
#project_date {{ color: {t['text3']}; font-size: 11px; }}
#content_area {{ background: {t['bg']}; }}
#content_header {{ background: {t['bg2']}; border-bottom: 1px solid {t['border']}; padding: 20px 28px; }}
#content_title {{ font-size: 20px; font-weight: 700; color: {t['text']}; }}
#content_subtitle {{ font-size: 12px; color: {t['text3']}; }}
#empty_state {{ color: {t['text3']}; font-size: 15px; font-weight: 500; }}
#empty_state_sub {{ color: {t['border2']}; font-size: 12px; }}
QTabWidget::pane {{ border: none; background: {t['bg']}; }}
QTabBar::tab {{ background: transparent; color: {t['text2']}; padding: 10px 22px; border: none; border-bottom: 2px solid transparent; font-size: 13px; font-weight: 500; }}
QTabBar::tab:selected {{ color: {t['accent']}; border-bottom: 2px solid {t['accent']}; }}
QTabBar::tab:hover {{ color: {t['text']}; }}
#btn_primary {{ background: {t['accent']}; color: {'#0b0f19' if t['bg'] == '#0b0f19' else '#ffffff'}; border: none; border-radius: 9px; padding: 9px 20px; font-weight: 700; font-size: 12px; }}
#btn_primary:hover {{ background: {'#00b894' if t['bg'] == '#0b0f19' else '#008f6c'}; }}
#btn_primary:disabled {{ background: {t['bg3']}; color: {t['text3']}; }}
#btn_secondary {{ background: transparent; color: {t['text2']}; border: 1px solid {t['border2']}; border-radius: 9px; padding: 8px 18px; font-size: 12px; }}
#btn_secondary:hover {{ border-color: {t['accent']}; color: {t['accent']}; background: {t['accent_dark']}; }}
#btn_danger {{ background: transparent; color: {t['danger']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 8px 18px; font-size: 12px; }}
#btn_danger:hover {{ background: {'#2d1b1b' if t['bg'] == '#0b0f19' else '#ffeef0'}; border-color: {t['danger']}; }}
#btn_icon {{ background: transparent; color: {t['text2']}; border: none; border-radius: 6px; padding: 5px; font-size: 16px; }}
#btn_icon:hover {{ color: {t['accent']}; background: {t['bg3']}; }}
#btn_record_idle {{ background: {t['bg3']}; color: {t['danger']}; border: 2px solid {t['danger']}; border-radius: 28px; padding: 11px 24px; font-weight: 700; font-size: 13px; }}
#btn_record_idle:hover {{ background: {'#2d1b1b' if t['bg'] == '#0b0f19' else '#ffeef0'}; }}
#btn_record_active {{ background: {t['danger']}; color: #ffffff; border: 2px solid {t['danger']}; border-radius: 28px; padding: 11px 24px; font-weight: 700; font-size: 13px; }}
QMessageBox {{ background: {t['bg2']}; border: 1px solid {t['border']}; border-radius: 12px; }}
QMessageBox QLabel {{ color: {t['text']}; font-size: 13px; }}
QMessageBox QPushButton {{ background: {t['bg3']}; color: {t['text']}; border: 1px solid {t['border2']}; border-radius: 8px; padding: 6px 16px; font-weight: 600; min-width: 60px; }}
QMessageBox QPushButton:hover {{ background: {t['accent_dark']}; border-color: {t['accent']}; color: {t['accent']}; }}
QLineEdit, QSpinBox {{ background: {t['bg3']}; border: 1px solid {t['border2']}; border-radius: 9px; padding: 8px 12px; color: {t['text']}; selection-background-color: {t['accent']}; }}
QLineEdit:focus, QSpinBox:focus {{ border-color: {t['accent']}; background: {t['bg2']}; }}
QTextEdit {{ background: {t['bg3']}; border: 1px solid {t['border2']}; border-radius: 9px; padding: 10px; color: {t['text']}; selection-background-color: {t['accent']}; }}
QTextEdit:focus {{ border-color: {t['accent']}; background: {t['bg2']}; }}
QTreeWidget {{ background: {t['bg2']}; border: 1px solid {t['border']}; border-radius: 12px; outline: none; alternate-background-color: {t['bg3']}; }}
QTreeWidget::item {{ padding: 10px 12px; border-bottom: 1px solid {t['border']}; color: {t['text']}; }}
QTreeWidget::item:selected {{ background: {t['accent_dark']}; color: {t['accent']}; }}
QTreeWidget::item:hover {{ background: {t['bg3']}; }}
QTableWidget {{ background: {t['bg2']}; border: 1px solid {t['border']}; border-radius: 8px; outline: none; gridline-color: {t['border2']}; alternate-background-color: {t['bg3']}; }}
QTableWidget::item {{ padding: 4px; color: {t['text']}; }}
QTableWidget::item:selected {{ background: {t['accent_dark']}; color: {t['accent']}; }}
QHeaderView::section {{ background: {t['bg3']}; color: {t['text2']}; padding: 8px 12px; border: none; border-bottom: 1px solid {t['border']}; border-right: 1px solid {t['border2']}; font-size: 11px; font-weight: 700; letter-spacing: 1px; }}
QComboBox {{ background: {t['bg3']}; border: 1px solid {t['border2']}; border-radius: 9px; padding: 7px 12px; color: {t['text']}; }}
QComboBox:focus {{ border-color: {t['accent']}; }}
QComboBox::drop-down {{ border: none; width: 22px; }}
QComboBox QAbstractItemView, QComboBox QListView {{ background-color: {t['bg2']}; border: 1px solid {t['border2']}; selection-background-color: {t['accent_dark']}; selection-color: {t['accent']}; color: {t['text']}; outline: none; }}
QComboBox QAbstractItemView::item, QComboBox QListView::item {{ color: {t['text']}; background-color: {t['bg2']}; padding: 4px; }}
QComboBox QAbstractItemView::item:selected, QComboBox QListView::item:selected {{ background-color: {t['accent_dark']}; color: {t['accent']}; }}
QCheckBox {{ color: {t['text']}; spacing: 8px; }}
QCheckBox::indicator {{ width: 16px; height: 16px; border-radius: 4px; border: 2px solid {t['border2']}; background: {t['bg3']}; }}
QCheckBox::indicator:checked {{ background: {t['accent']}; border-color: {t['accent']}; }}
QFrame[frameShape="4"], QFrame[frameShape="5"] {{ color: {t['border']}; background: {t['border']}; max-height: 1px; border: none; }}
QSplitter::handle {{ background: {t['border']}; width: 1px; height: 1px; }}
#info_card {{ background: {t['bg2']}; border: 1px solid {t['border']}; border-radius: 12px; padding: 16px; }}
#info_card_title {{ color: {t['text3']}; font-size: 11px; font-weight: 700; letter-spacing: 1px; }}
#info_card_value {{ color: {t['text']}; font-size: 24px; font-weight: 700; }}
#badge_todo {{ background: {t['warn']}; color: #ffffff; border-radius: 10px; padding: 1px 7px; font-size: 10px; font-weight: 700; }}
#badge_done {{ background: {t['success']}; color: #ffffff; border-radius: 10px; padding: 1px 7px; font-size: 10px; font-weight: 700; }}
QMenu {{ background: {t['bg2']}; border: 1px solid {t['border2']}; border-radius: 8px; padding: 4px; }}
QMenu::item {{ padding: 8px 20px; border-radius: 6px; color: {t['text']}; }}
QMenu::item:selected {{ background: {t['accent_dark']}; color: {t['accent']}; }}
QMenu::separator {{ height: 1px; background: {t['border']}; margin: 4px 8px; }}
"""

# ════════════════════════════════════════════════════════════════════════════
#  OPT-3: CSS CACHE — build_style() her get_style() cagrısında yeniden
#         uretilmiyordu. set_theme() cagrıldıgında once cache temizlenir,
#         sonraki get_style() bir kez uretir ve cacheler.
# ════════════════════════════════════════════════════════════════════════════
_CURRENT_THEME = DARK
_style_cache: dict = {}   # {"dark": css_str, "light": css_str}

def get_style() -> str:
    key = "dark" if _CURRENT_THEME is DARK else "light"
    if key not in _style_cache:
        _style_cache[key] = build_style(_CURRENT_THEME)
    return _style_cache[key]

def set_theme(name: str):
    global _CURRENT_THEME
    _CURRENT_THEME = DARK if name == "dark" else LIGHT
    _style_cache.clear()   # Tema değişince eski CSS'i temizle; get_style() yeniden üretir.
