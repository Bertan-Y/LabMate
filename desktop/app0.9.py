# -*- coding: utf-8 -*-
"""LabMate V0.9 main — bootstrap; importlar import.py'de; gövde core/ altında."""
import importlib as _importlib

_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
APP_VERSION = _imp.APP_VERSION
APP_PATH = _imp.APP_PATH

from core.boot import PatchedQFileDialog, FilteredWebEnginePage  # noqa: F401
from core.theme import get_style, set_theme
from core.backend_web import WebBackend  # noqa: F401
from core.window import LabMateWindow

# ══════════════════════════════════════════════════════════════════════════════
#  GİRİŞ NOKTASI
# ══════════════════════════════════════════════════════════════════════════════
if __name__ == "__main__":
    try:
        QApplication.setAttribute(Qt.AA_EnableHighDpiScaling, True)
        QApplication.setAttribute(Qt.AA_UseHighDpiPixmaps, True)
    except Exception:
        pass

    app = QApplication(sys.argv)
    app.setApplicationName("LabMate")
    app.setStyle("Fusion")

    ayarlar = ayarlari_yukle()
    set_theme(ayarlar.get("tema","dark"))
    app.setStyleSheet(get_style())      # Cache'lenmiş CSS — hizli



    win = LabMateWindow()
    win.show()
    sys.exit(app.exec_())
