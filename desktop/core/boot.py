# -*- coding: utf-8 -*-
"""LabMate — Linux QFileDialog crash patch ve filtreli WebEngine sayfasi (core.boot).

SSL, sys.path, platform bayraklari ve lazy paket kontrolu import.py'de tanimlidir;
burada tekrarlanmaz.
"""
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})

# ── Linux QFileDialog Crash Patch ─────────────────────────────────────────────
if IS_LINUX:
    try:
        import PyQt5.QtWidgets
        _orig_QFileDialog = PyQt5.QtWidgets.QFileDialog
        class PatchedQFileDialog(_orig_QFileDialog):
            @staticmethod
            def getOpenFileName(*args, **kwargs):
                args_list = list(args)
                if 'options' in kwargs:
                    kwargs['options'] |= _orig_QFileDialog.DontUseNativeDialog
                else:
                    while len(args_list) < 5:
                        if len(args_list) == 0:
                            args_list.append(None)
                        else:
                            args_list.append("")
                    if len(args_list) == 5:
                        args_list.append(_orig_QFileDialog.DontUseNativeDialog)
                    else:
                        args_list[5] |= _orig_QFileDialog.DontUseNativeDialog
                return _orig_QFileDialog.getOpenFileName(*args_list, **kwargs)

            @staticmethod
            def getOpenFileNames(*args, **kwargs):
                args_list = list(args)
                if 'options' in kwargs:
                    kwargs['options'] |= _orig_QFileDialog.DontUseNativeDialog
                else:
                    while len(args_list) < 5:
                        if len(args_list) == 0:
                            args_list.append(None)
                        else:
                            args_list.append("")
                    if len(args_list) == 5:
                        args_list.append(_orig_QFileDialog.DontUseNativeDialog)
                    else:
                        args_list[5] |= _orig_QFileDialog.DontUseNativeDialog
                return _orig_QFileDialog.getOpenFileNames(*args_list, **kwargs)

            @staticmethod
            def getSaveFileName(*args, **kwargs):
                args_list = list(args)
                if 'options' in kwargs:
                    kwargs['options'] |= _orig_QFileDialog.DontUseNativeDialog
                else:
                    while len(args_list) < 5:
                        if len(args_list) == 0:
                            args_list.append(None)
                        else:
                            args_list.append("")
                    if len(args_list) == 5:
                        args_list.append(_orig_QFileDialog.DontUseNativeDialog)
                    else:
                        args_list[5] |= _orig_QFileDialog.DontUseNativeDialog
                return _orig_QFileDialog.getSaveFileName(*args_list, **kwargs)

            @staticmethod
            def getExistingDirectory(*args, **kwargs):
                args_list = list(args)
                if 'options' in kwargs:
                    kwargs['options'] |= _orig_QFileDialog.DontUseNativeDialog
                else:
                    while len(args_list) < 3:
                        if len(args_list) == 0:
                            args_list.append(None)
                        else:
                            args_list.append("")
                    if len(args_list) == 3:
                        args_list.append(_orig_QFileDialog.DontUseNativeDialog)
                    else:
                        args_list[3] |= _orig_QFileDialog.DontUseNativeDialog
                return _orig_QFileDialog.getExistingDirectory(*args_list, **kwargs)

        PyQt5.QtWidgets.QFileDialog = PatchedQFileDialog
    except Exception as e:
        print(f"[LabMate] Failed to patch QFileDialog: {e}", file=sys.stderr)
else:
    PatchedQFileDialog = QFileDialog



class FilteredWebEnginePage(QWebEnginePage):
    """Filtreli console + savunmaci JS diyaloglari + native sag-tik engeli olan sayfa.

    JS diyalog override imzalari PyQt5 5.15.10 icin dogrulanmistir (Qt 5.15
    virtual'larindan turetilir):

      javaScriptAlert(self, securityOrigin, msg) -> None
      javaScriptConfirm(self, securityOrigin, msg) -> bool
      javaScriptPrompt(self, securityOrigin, msg, defaultValue) -> (bool, str)

    Not: Qt 5.15'te C++ imzasi ``javaScriptPrompt(..., QString *result)`` olmakla
    birlikte PyQt5 cikti parametresini donus degerine cevirir; ``result`` objesi
    Python'a GECMEZ (dogrulama: PyQt5.__doc__ / gercek WebEngine dispatch testi).
    """

    def __init__(self, *args, **kwargs):
        super().__init__(*args, **kwargs)
        # D4 — Qt native sag-tik menusu: menu, QWebEnginePagePrivate::
        # contextMenuRequested tarafindan sayfanin bagli oldugu view'in
        # contextMenuPolicy'sine gore acilir (Default -> menu, No -> yok).
        # Sayfa yaratilirken parent olan view'in politasini da buradan kapat:
        # boylece window._lazy_load_webengine ve revisions.DosyaGecmisiDialog
        # icin ayrica satir eklemeye gerek kalmaz (savunmaci katman).
        ebeveyn = args[0] if args else kwargs.get("parent")
        if isinstance(ebeveyn, QWebEngineView):
            ebeveyn.setContextMenuPolicy(Qt.NoContextMenu)

    def javaScriptConsoleMessage(self, level, message, lineNumber, sourceID):
        # Suppress cdn.tailwindcss.com production usage warnings
        if "cdn.tailwindcss.com" in message or "tailwindcss" in message:
            return
        super().javaScriptConsoleMessage(level, message, lineNumber, sourceID)

    def javaScriptAlert(self, securityOrigin, msg):
        # D3-b — savunmaci override (JS tarafindaki kuyruklu handlePyAlert
        # normalde devreye girer; unutulan tek native alert bile donmamali).
        # Renderer bu cagriyi SENKRON bekler: JS tabanli yol (runJavaScript ->
        # handlePyAlert -> alert_response) burada kilitlenme riski tasidigi icin
        # dogrudan yerel (Qt) modal gosterilir; WebChannel'e dokunulmaz.
        from core.dialogs_common import ModernMessageBox
        ModernMessageBox(None, "Bilgi", str(msg or ""), "info",
                         ModernMessageBox.Ok).exec_()
        return None

    def javaScriptConfirm(self, securityOrigin, msg):
        # D3-b — evet/hayir; donus degeri C++ tarafinda bool'dur.
        from core.dialogs_common import ModernMessageBox
        kutu = ModernMessageBox(None, "Onay", str(msg or ""), "question",
                                ModernMessageBox.Yes | ModernMessageBox.No)
        kutu.exec_()
        return bool(kutu.result_btn == ModernMessageBox.Yes)

    def javaScriptPrompt(self, securityOrigin, msg, defaultValue):
        # D3-b — (bool, str) doner: kabul -> (True, girilen metin),
        # iptal/timeout -> (False, ""). PyQt5 imzasi result parametresi ISTERMEZ.
        from core.dialogs_common import ModernInputDialog
        kutu = ModernInputDialog(None, "Giris", str(msg or ""), "",
                                 str(defaultValue or ""))
        kutu.exec_()
        if not getattr(kutu, "is_accepted", False):
            return (False, "")
        return (True, str(getattr(kutu, "input_text", "")))

    def createStandardContextMenu(self):
        # D4 — (PyQt5'de non-virtual; Python seviyesi icin) menu uretme.
        # Asil engel view'in contextMenuPolicy'sidir (__init__ + window.py).
        return None
