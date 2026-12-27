# -*- coding: utf-8 -*-
"""
latex_editor.py — LabMate QWebEngine Tabanlı LaTeX Okuyucu & Editörü
"""

import os
import re
import datetime
import json
import uuid
from PyQt5.QtWidgets import (
    QMainWindow, QWidget, QVBoxLayout, QHBoxLayout, QSplitter, QTabWidget,
    QTreeWidget, QTreeWidgetItem, QListWidget, QListWidgetItem, QAction,
    QMenuBar, QToolBar, QMenu, QSlider, QLabel, QFrame, QPushButton, QFileDialog,
    QDialog, QGridLayout, QMessageBox, QInputDialog, QLineEdit, QComboBox,
    QSpinBox, QGraphicsDropShadowEffect, QApplication
)
from PyQt5.QtCore import Qt, QSize, QUrl, QTimer, QThread, pyqtSignal
from PyQt5.QtGui import QIcon, QFont, QColor
from PyQt5.QtWebEngineWidgets import QWebEngineView
from zotero_connector import ZoteroConnector, ZoteroCitationDialog
from git_manager import GitManager, GitHistoryDialog
from table_importer import ExcelTableImporterDialog

class MatrixWizardDialog(QDialog):
    """Matris boyutunu ve tipini seçip otomatik LaTeX matris kodu üreten sihirbaz."""
    def __init__(self, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Matris Sihirbazı")
        self.setFixedSize(300, 200)
        self.setWindowFlags(Qt.Dialog | Qt.WindowCloseButtonHint)
        
        # Cyber-Research stiline uygun arayüz
        self.setStyleSheet("""
            QDialog {
                background-color: #0f1322;
                border: 1px solid #21262d;
                border-radius: 12px;
            }
            QLabel {
                color: #c9d1d9;
                font-size: 13px;
            }
            QSpinBox, QComboBox {
                background-color: #161b22;
                border: 1px solid #30363d;
                border-radius: 6px;
                padding: 6px;
                color: #c9d1d9;
            }
            QPushButton {
                background-color: #00d4aa;
                color: #0b0f19;
                border: none;
                border-radius: 6px;
                padding: 8px 16px;
                font-weight: bold;
            }
            QPushButton:hover {
                background-color: #00b894;
            }
        """)

        layout = QVBoxLayout(self)
        form_layout = QGridLayout()

        form_layout.addWidget(QLabel("Satır Sayısı:"), 0, 0)
        self.spin_rows = QSpinBox()
        self.spin_rows.setRange(1, 10)
        self.spin_rows.setValue(3)
        form_layout.addWidget(self.spin_rows, 0, 1)

        form_layout.addWidget(QLabel("Sütun Sayısı:"), 1, 0)
        self.spin_cols = QSpinBox()
        self.spin_cols.setRange(1, 10)
        self.spin_cols.setValue(3)
        form_layout.addWidget(self.spin_cols, 1, 1)

        form_layout.addWidget(QLabel("Matris Tipi:"), 2, 0)
        self.combo_type = QComboBox()
        self.combo_type.addItems(["bmatrix ([...])", "pmatrix ((...))", "vmatrix (|...|)", "matrix (parantezsiz)"])
        form_layout.addWidget(self.combo_type, 2, 1)

        layout.addLayout(form_layout)
        layout.addSpacing(15)

        btn_layout = QHBoxLayout()
        btn_cancel = QPushButton("İptal")
        btn_cancel.setStyleSheet("background-color: #21262d; color: #c9d1d9;")
        btn_cancel.clicked.connect(self.reject)
        
        btn_ok = QPushButton("Ekle")
        btn_ok.clicked.connect(self.accept)

        btn_layout.addWidget(btn_cancel)
        btn_layout.addWidget(btn_ok)
        layout.addLayout(btn_layout)

    def get_latex_code(self):
        rows = self.spin_rows.value()
        cols = self.spin_cols.value()
        m_type = self.combo_type.currentText().split()[0]
        
        lines = []
        lines.append(f"\\begin{{{m_type}}}")
        for r in range(rows):
            row_items = []
            for c in range(cols):
                row_items.append(f"a_{{{r+1},{c+1}}}")
            suffix = " \\\\" if r < rows - 1 else ""
            lines.append("  " + " & ".join(row_items) + suffix)
        lines.append(f"\\end{{{m_type}}}")
        return "\n".join(lines)


class _LatexCompileWorker(QThread):
    """pdflatex derlemesini UI'ı dondurmadan arka planda güvenli şekilde çalıştıran worker."""
    compile_finished = pyqtSignal(bool, str, list, str)

    def __init__(self, file_path: str, parent=None):
        super().__init__(parent)
        self.file_path = file_path

    def run(self):
        import subprocess
        directory = os.path.dirname(os.path.abspath(self.file_path))
        base_name = os.path.splitext(os.path.basename(self.file_path))[0]
        pdf_target = os.path.join(directory, f"{base_name}.pdf")
        log_file = os.path.join(directory, f"{base_name}.log")
        cmd = [
            "pdflatex",
            "-interaction=nonstopmode",
            "-no-shell-escape",
            "-file-line-error",
            "-synctex=1",
            "-output-directory",
            directory,
            self.file_path,
        ]
        try:
            # İlk derleme
            result = subprocess.run(
                cmd, capture_output=True, text=True, cwd=directory, timeout=60
            )
            # İkinci derleme (referanslar, TOC için)
            subprocess.run(
                cmd, capture_output=True, text=True, cwd=directory, timeout=60
            )

            errors = []
            if os.path.exists(log_file):
                with open(log_file, "r", encoding="utf-8", errors="ignore") as lf:
                    for line in lf:
                        match = re.match(r'^(.*\.tex):(\d+):\s(.*)', line)
                        if match:
                            msg = match.group(3).strip()
                            type_val = "warning" if "warning" in msg.lower() else "error"
                            errors.append({"line": int(match.group(2)), "message": msg, "type": type_val})

            pdf_exists = os.path.exists(pdf_target)
            err_msg = ""
            if not pdf_exists:
                err_msg = result.stdout[-500:] if result.stdout else "Çıktı yok"
            self.compile_finished.emit(pdf_exists, pdf_target, errors, err_msg)
        except subprocess.TimeoutExpired:
            self.compile_finished.emit(
                False, pdf_target, [], "TIMEOUT: pdflatex derlemesi 60 saniye sınırını aştı."
            )
        except FileNotFoundError:
            self.compile_finished.emit(False, pdf_target, [], "FILE_NOT_FOUND")
        except Exception as e:
            self.compile_finished.emit(False, pdf_target, [], f"EXCEPTION:{e}")


class LaTeXEditorWindow(QMainWindow):
    """
    LabMate Quantum LaTeX & Bilimsel Okuyucu/Editörü
    Tüm arayüz (Menü, Toolbar, Sidebar, Editör, Önizleme ve Sihirbazlar)
    PyQt5 bileşenleri yerine saf HTML, CSS (Tailwind) ve JS (modern_latex_editor.html)
    üzerinden çalışır.
    """
    def __init__(self, parent=None, file_path=None, project_data=None):
        super().__init__(parent)
        self.file_path = file_path
        self.project_data = project_data or {}
        
        # Pencere Başlığı ve Boyutu
        self.setWindowTitle(f"LabMate Quantum LaTeX - {os.path.basename(file_path) if file_path else 'Yeni Belge'}")
        self.resize(1360, 850)
        self.setStyleSheet("background-color: #090d16; border: none;")

        # Merkezi widget ve ana layout (Sıfır marjin - tamamen modern HTML arayüzü)
        self.central_widget = QWidget(self)
        self.setCentralWidget(self.central_widget)
        self.main_layout = QVBoxLayout(self.central_widget)
        self.main_layout.setContentsMargins(0, 0, 0, 0)
        self.main_layout.setSpacing(0)

        # QWebEngineView ile Modern HTML arayüzünün yüklenmesi (Sıfır PyQt5 menü/toolbar/sidebar!)
        self.editor_view = QWebEngineView(self)
        html_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "latex", "editor.html")
        self.editor_view.setUrl(QUrl.fromLocalFile(html_path))
        self.editor_view.loadFinished.connect(self.on_editor_loaded)
        self.editor_view.titleChanged.connect(self.on_title_changed)
        self.main_layout.addWidget(self.editor_view)

        # Status Bar (sadece alt bilgi ve hızlı log bildirimleri için minimal siyah bar)
        self.status_bar = self.statusBar()
        self.status_bar.setStyleSheet("QStatusBar { background-color: #090d16; color: #4facfe; font-size: 11px; border-top: 1px solid #151c2e; }")
        self.status_bar.showMessage("✔ LabMate Quantum HTML Engine aktif")

        # Zotero Bağlantı Yöneticisi (Arka plan servisi)
        self.zotero_connector = ZoteroConnector(self)
        self.apply_cyber_styling()

        # Otomatik Kayıt Zamanlayıcısı (Her 60 saniyede bir)
        self._auto_save_timer = QTimer(self)
        self._auto_save_timer.setInterval(60000)  # 60 saniye
        self._auto_save_timer.timeout.connect(self._auto_save)
        self._auto_save_timer.start()
        self._is_closing = False
        self._compile_worker = None

    def apply_cyber_styling(self):
        """Minimal arka plan stili."""
        self.setStyleSheet("QMainWindow, QWidget { background-color: #090d16; color: #dbe2fd; }")

    def on_editor_loaded(self, ok):
        """Editör HTML arayüzü yüklendiğinde dosyayı aktarır."""
        if ok and self.file_path and os.path.exists(self.file_path):
            try:
                with open(self.file_path, "r", encoding="utf-8") as f:
                    content = f.read()
                fname_json = json.dumps(os.path.basename(self.file_path), ensure_ascii=False)
                content_json = json.dumps(content, ensure_ascii=False)
                self.editor_view.page().runJavaScript(f"setEditorText({content_json}, {fname_json})")
            except Exception as e:
                self.status_bar.showMessage(f"Dosya okuma hatası: {e}", 5000)

    def on_title_changed(self, title):
        """HTML arayüzünden gelen kaydetme ve Zotero sinyallerini yakalar."""
        if title.startswith("SAVE_REQUEST_SIGNAL:"):
            self.save_file()
        elif title.startswith("COMPILE_SIGNAL:"):
            self.compile_only()
        elif title.startswith("EXPORT_PDF_SIGNAL:"):
            self.export_to_pdf()
        elif title.startswith("EXPORT_TEX_SIGNAL:"):
            self.export_tex()
        elif title.startswith("ZOTERO_CHECK_CONNECTION:"):
            self._check_zotero_connection()
        elif title.startswith("ZOTERO_SEARCH:"):
            query = title.split(":", 1)[1] if ":" in title else ""
            self._search_zotero(query)
        elif title.startswith("ZOTERO_GET_COLLECTIONS:"):
            self._get_zotero_collections()
        elif title.startswith("ZOTERO_GET_COLLECTION_ITEMS:"):
            col_id = title.split(":", 1)[1] if ":" in title else ""
            self._get_zotero_collection_items(col_id)
        elif title.startswith("GIT_HISTORY_REQUEST:"):
            self._load_git_history()
        elif title.startswith("OPEN_GIT_DIFF:"):
            commit_hash = title.split(":", 1)[1] if ":" in title else ""
            if commit_hash:
                self._open_git_diff(commit_hash)
        elif title.startswith("IMAGE_PICKER_REQUEST:"):
            self._provide_project_images()
        elif title.startswith("IMAGE_PICKER_LOCAL_BROWSE:"):
            self._browse_local_image()
        else:
            self.setWindowTitle(f"LabMate Quantum LaTeX - {os.path.basename(self.file_path) if self.file_path else 'Yeni Belge'}")

    _GET_EDITOR_CONTENT_JS = (
        "(typeof window.getContent === 'function' ? window.getContent() "
        ": (typeof window.getText === 'function' ? window.getText() : null))"
    )

    def _write_content_to_disk(self, content: str) -> bool:
        """Editör içeriğini senkron olarak diske yazar ve Git/audit kaydını günceller."""
        if content is None or not self.file_path:
            return False
        try:
            with open(self.file_path, "w", encoding="utf-8") as f:
                f.write(content)
            GitManager.commit_file(self.file_path, author="Bertan Yurteri", message_prefix="Otomatik Kayıt")
            if hasattr(self, "refresh_git_history"):
                self.refresh_git_history()
            if self.parent() and hasattr(self.parent(), "audit_log_ekle"):
                pid = self.project_data.get("id", "")
                self.parent().audit_log_ekle(
                    pid,
                    f"LaTeX belgesi kaydedildi: {os.path.basename(self.file_path)}",
                    action="DOSYA_DÜZENLEME",
                    target=os.path.basename(self.file_path),
                )
            return True
        except Exception as e:
            QMessageBox.warning(self, "Hata", f"Dosya kaydedilemedi:\n{e}")
            return False

    def compile_only(self):
        """Güncel içeriği JS'den alıp diske yazar ve arka planda pdflatex ile derler."""
        if not self.file_path:
            QMessageBox.warning(self, "Hata", "Lütfen önce dosyayı kaydedin.")
            return

        if self._compile_worker is not None and self._compile_worker.isRunning():
            self.status_bar.showMessage("Derleme zaten devam ediyor, lütfen bekleyin...", 4000)
            return

        import shutil as _shutil
        if not _shutil.which("pdflatex"):
            self.status_bar.showMessage("pdflatex bulunamadı — MiKTeX veya TeX Live kurun.", 10000)
            return

        self.status_bar.showMessage("Derleniyor, lütfen bekleyin...", 5000)

        def _on_content_ready(content):
            if content is not None:
                if not self._write_content_to_disk(content):
                    return
            worker = _LatexCompileWorker(self.file_path, self)
            worker.compile_finished.connect(self._on_compile_only_finished)
            self._compile_worker = worker
            worker.start()

        self.editor_view.page().runJavaScript(self._GET_EDITOR_CONTENT_JS, _on_content_ready)

    def _on_compile_only_finished(self, pdf_exists: bool, pdf_target: str, errors: list, err_msg: str):
        if err_msg == "FILE_NOT_FOUND":
            QMessageBox.warning(
                self, "Hata",
                "Sistemde 'pdflatex' komutu bulunamadı. LaTeX kurulumunuzun doğru yapıldığından emin olun."
            )
            return
        if err_msg.startswith("TIMEOUT:"):
            self.status_bar.showMessage("Derleme zaman aşımına uğradı (60 sn).", 6000)
            QMessageBox.warning(self, "Zaman Aşımı", err_msg)
            return
        if err_msg.startswith("EXCEPTION:"):
            QMessageBox.warning(self, "Beklenmeyen Hata", f"Derleme sırasında hata oluştu:\n{err_msg[10:]}")
            return

        errors_json = json.dumps(errors, ensure_ascii=False)
        self.run_js(f"window.setErrors({errors_json})")

        if pdf_exists and os.path.exists(pdf_target):
            self.status_bar.showMessage(f"✔ Derleme başarılı: {pdf_target}", 5000)
            pdf_url = QUrl.fromLocalFile(pdf_target).toString()
            self.run_js(f"window.loadPDF({json.dumps(pdf_url)})")
            self.run_js("switchPreviewTab('pdf')")
        else:
            self.status_bar.showMessage("PDF oluşturulamadı. pdflatex hatası olabilir.", 5000)
            if len(errors) == 0:
                QMessageBox.warning(
                    self, "PDF Hata",
                    f"PDF üretilirken pdflatex hata verdi:\n{err_msg or 'Çıktı yok'}"
                )

    def export_to_pdf(self):
        """Güncel içeriği JS'den alıp diske yazar, arka planda derler ve PDF kaydetme dialogu açar."""
        if not self.file_path:
            QMessageBox.warning(self, "Hata", "Lütfen önce dosyayı kaydedin.")
            return

        if self._compile_worker is not None and self._compile_worker.isRunning():
            self.status_bar.showMessage("Derleme zaten devam ediyor, lütfen bekleyin...", 4000)
            return

        import shutil as _shutil
        if not _shutil.which("pdflatex"):
            self.status_bar.showMessage("pdflatex bulunamadı — MiKTeX veya TeX Live kurun.", 10000)
            QMessageBox.warning(
                self, "Hata",
                "Sistemde 'pdflatex' komutu bulunamadı. LaTeX kurulumunuzun doğru yapıldığından emin olun."
            )
            return

        self.status_bar.showMessage("PDF derleniyor, lütfen bekleyin...", 5000)

        def _on_content_ready(content):
            if content is not None:
                if not self._write_content_to_disk(content):
                    return
            worker = _LatexCompileWorker(self.file_path, self)
            worker.compile_finished.connect(self._on_export_pdf_finished)
            self._compile_worker = worker
            worker.start()

        self.editor_view.page().runJavaScript(self._GET_EDITOR_CONTENT_JS, _on_content_ready)

    def _on_export_pdf_finished(self, pdf_exists: bool, temp_pdf: str, errors: list, err_msg: str):
        if err_msg == "FILE_NOT_FOUND":
            QMessageBox.warning(
                self, "Hata",
                "Sistemde 'pdflatex' komutu bulunamadı. LaTeX kurulumunuzun doğru yapıldığından emin olun."
            )
            return
        if err_msg.startswith("TIMEOUT:"):
            self.status_bar.showMessage("PDF derlemesi zaman aşımına uğradı (60 sn).", 6000)
            QMessageBox.warning(self, "Zaman Aşımı", err_msg)
            return
        if err_msg.startswith("EXCEPTION:"):
            QMessageBox.warning(self, "Beklenmeyen Hata", f"PDF derlenirken hata oluştu:\n{err_msg[10:]}")
            return

        errors_json = json.dumps(errors, ensure_ascii=False)
        self.run_js(f"window.setErrors({errors_json})")

        directory = os.path.dirname(self.file_path)
        base_name = os.path.splitext(os.path.basename(self.file_path))[0]

        if pdf_exists and os.path.exists(temp_pdf):
            save_path, _ = QFileDialog.getSaveFileName(
                self, "PDF Olarak Kaydet",
                os.path.join(directory, f"{base_name}.pdf"),
                "PDF Dosyaları (*.pdf)"
            )
            if save_path:
                import shutil
                shutil.copy2(temp_pdf, save_path)
                self.status_bar.showMessage(f"✔ PDF başarıyla kaydedildi: {save_path}", 5000)
                pdf_url = QUrl.fromLocalFile(save_path).toString()
                self.run_js(f"window.loadPDF({json.dumps(pdf_url)})")
                self.run_js("switchPreviewTab('pdf')")
            else:
                self.status_bar.showMessage("PDF kaydetme iptal edildi.", 3000)
        else:
            self.status_bar.showMessage("PDF oluşturulamadı. pdflatex hatası olabilir.", 5000)
            if len(errors) == 0:
                QMessageBox.warning(
                    self, "PDF Hata",
                    f"PDF üretilirken pdflatex hata verdi:\n{err_msg or 'Çıktı yok'}"
                )

    def export_tex(self):
        """Metni kullanıcının bilgisayarında seçtiği bir yere .tex olarak kaydeder (çalışılan asıl dosyayı değiştirmez)."""
        suggested_name = "rapor.tex"
        if self.file_path:
            suggested_name = os.path.basename(self.file_path)
            
        path, _ = QFileDialog.getSaveFileName(self, "LaTeX İndir / Dışa Aktar", suggested_name, "LaTeX Dosyaları (*.tex)")
        if path:
            def on_text_retrieved(content):
                if content is None:
                    return
                try:
                    with open(path, "w", encoding="utf-8") as f:
                        f.write(content)
                    self.status_bar.showMessage(f"✔ .TEX dosyası başarıyla dışa aktarıldı: {path}", 5000)
                except Exception as e:
                    QMessageBox.warning(self, "Hata", f"Dosya dışa aktarılamadı:\n{e}")
            self.editor_view.page().runJavaScript("getText()", on_text_retrieved)

    def save_file(self):
        """Dosyayı kaydeder ve Git/log girdisi ekler."""
        if not self.file_path:
            self.save_file_as()
            return

        def on_text_retrieved(content):
            if content is None:
                return
            try:
                with open(self.file_path, "w", encoding="utf-8") as f:
                    f.write(content)
                self.status_bar.showMessage("✔ Dosya başarıyla kaydedildi (Git sürümüne işlendi).", 4000)
                
                # Otomatik Git Sürüm Kaydı (Yazar adı ve saat damgasıyla)
                GitManager.commit_file(self.file_path, author="Bertan Yurteri", message_prefix="Otomatik Kayıt")
                if hasattr(self, "refresh_git_history"):
                    self.refresh_git_history()
                
                # Git/Log girdisi oluştur
                if self.parent() and hasattr(self.parent(), "audit_log_ekle"):
                    pid = self.project_data.get("id", "")
                    self.parent().audit_log_ekle(pid, f"LaTeX belgesi kaydedildi: {os.path.basename(self.file_path)}", action="DOSYA_DÜZENLEME", target=os.path.basename(self.file_path))
            except Exception as e:
                QMessageBox.warning(self, "Hata", f"Dosya kaydedilemedi:\n{e}")

        self.editor_view.page().runJavaScript("getText()", on_text_retrieved)

    def save_file_as(self):
        path, _ = QFileDialog.getSaveFileName(self, "Farklı Kaydet", "", "LaTeX Dosyaları (*.tex)")
        if path:
            self.file_path = path
            self.setWindowTitle(f"LabMate Quantum LaTeX - {os.path.basename(path)}")
            self.save_file()

    def run_js(self, js_code):
        self.editor_view.page().runJavaScript(js_code)

    def insert_latex_code(self, text):
        escaped = text.replace("\\", "\\\\").replace("`", "\\`").replace("$", "\\$").replace("\n", "\\n")
        self.run_js(f"editor.replaceSelection(`{escaped}`); editor.focus();")

    # --- UYUMLULUK VE YARDIMCI METOTLAR ---
    def open_matrix_wizard(self):
        self.run_js("openMatrixWizard()")

    def open_table_importer(self):
        self.run_js("openTableWizard()")

    def open_zotero_dialog(self):
        self.run_js("openCitationModal()")

    def toggle_appearance_panel(self):
        self.run_js("toggleAppearanceModal()")

    def check_zotero_status(self):
        connected = self.zotero_connector.check_connection()
        if connected:
            self.status_bar.showMessage("✔ Zotero Better BibTeX servisine (127.0.0.1:23119) bağlı", 4000)
        else:
            self.status_bar.showMessage("⚠ Zotero Better BibTeX çevrimdışı (Yerel SQLite modu)", 4000)

    def darwin_ai_academic_polish(self):
        text, ok = QInputDialog.getText(
            self, "Akademik Dille Yeniden Yaz (Darwin AI)",
            "Yeniden yazılacak cümleyi veya metni girin:"
        )
        if ok and text.strip():
            polished = f"\\emph{{{text.strip()}}} % [Darwin AI Akademik Öneri]"
            self.insert_latex_code(polished)

    def darwin_ai_math_ocr(self):
        file_path, _ = QFileDialog.getOpenFileName(self, "Formül İçeren Görsel Seç", "", "Resim Dosyaları (*.png *.jpg *.bmp)")
        if file_path:
            sample_formula = "\\begin{equation}\n  \\int_{-\\infty}^{\\infty} e^{-x^2} dx = \\sqrt{\\pi}\n\\end{equation}"
            self.insert_latex_code(sample_formula)

    def darwin_ai_equation_generator(self):
        query, ok = QInputDialog.getText(
            self, "Doğal Dilden Denklem Üret (Darwin AI)",
            "İstediğiniz denklemi yazın (Örn: Schrödinger dalga denklemi):"
        )
        if ok and query.strip():
            eq = f"\\begin{{equation}}\n  % Darwin AI üretimi: {query}\n  f(x) = \\sum_{{n=0}}^{{\\infty}} \\frac{{f^{{(n)}}(a)}}{{n!}} (x-a)^n\n\\end{{equation}}"
            self.insert_latex_code(eq)

    def open_git_history_dialog(self):
        if not self.file_path or not os.path.exists(self.file_path):
            QMessageBox.warning(self, "Uyarı", "Lütfen önce dosyayı kaydedin.")
            return
        dlg = GitHistoryDialog(self.file_path, parent=self)
        dlg.exec_()

    def refresh_git_history(self):
        pass

    def _load_git_history(self):
        """Git commit geçmişini çeker ve HTML sidebar'ına iletir."""
        if not self.file_path or not os.path.exists(self.file_path):
            self.run_js('window.setGitHistory([])')
            return
        try:
            commits = GitManager.get_file_history(self.file_path)
            commits_json = json.dumps(commits, ensure_ascii=False)
            self.run_js(f'window.setGitHistory({commits_json})')
        except Exception as e:
            print(f"Git geçmişi yükleme hatası: {e}")
            self.run_js('window.setGitHistory([])')

    def _open_git_diff(self, commit_hash: str):
        """Belirli bir commit için diff penceresini açar."""
        if not self.file_path or not os.path.exists(self.file_path):
            return
        from git_manager import GitHistoryDialog
        dlg = GitHistoryDialog(self.file_path, parent=self, commit_hash=commit_hash)
        dlg.exec_()

    # --- OTOMATİK KAYIT ---
    def _auto_save(self):
        """Her 60 saniyede bir otomatik kayıt yapar (sadece dosya yolu varsa)."""
        if self.file_path and os.path.exists(self.file_path) and not self._is_closing:
            self.save_file()
            self.status_bar.showMessage("✔ Otomatik kaydedildi", 3000)

    def closeEvent(self, event):
        """Pencere kapatılırken otomatik kaydet ve güvenli şekilde kapat."""
        if getattr(self, "_ready_to_close", False):
            parent = self.parent()
            if parent and hasattr(parent, "active_latex_editors"):
                for k, v in list(parent.active_latex_editors.items()):
                    if v == self:
                        parent.active_latex_editors.pop(k, None)
            event.accept()
            return

        self._is_closing = True
        self._auto_save_timer.stop()
        if self.file_path:
            def _save_and_close(content):
                if getattr(self, "_ready_to_close", False):
                    return
                self._ready_to_close = True
                if content is not None and self.file_path:
                    try:
                        with open(self.file_path, "w", encoding="utf-8") as f:
                            f.write(content)
                        GitManager.commit_file(self.file_path, author="Bertan Yurteri", message_prefix="Otomatik Kayıt (Kapanış)")
                    except Exception:
                        pass
                self.close()

            self.editor_view.page().runJavaScript("getText()", _save_and_close)
            QTimer.singleShot(1000, lambda: (_save_and_close(None) if not getattr(self, "_ready_to_close", False) else None))
            event.ignore()
        else:
            self._ready_to_close = True
            event.accept()

    # --- ZOTERO DİNAMİK KÖPRÜ ---
    def _check_zotero_connection(self):
        """Zotero bağlantısını kontrol edip sonucu HTML arayüzüne iletir."""
        connected = self.zotero_connector.check_connection()
        if connected:
            js = 'setZoteroStatus(true, "Zotero Better BibTeX bağlantısı aktif")'
        else:
            js = 'setZoteroStatus(false, "Zotero çevrimdışı — Lütfen Zotero\'yu açın ve Better BibTeX kurun.")'
        self.editor_view.page().runJavaScript(js)

    def _search_zotero(self, query):
        """Zotero kütüphanesinde arama yapıp sonuçları HTML arayüzüne iletir."""
        if not query.strip():
            return
        items = self.zotero_connector.search_items(query)
        items_json = json.dumps(items, ensure_ascii=False)
        self.editor_view.page().runJavaScript(f"setZoteroCitations({items_json})")

    def _get_zotero_collections(self):
        """Zotero derlemelerini alıp HTML arayüzüne iletir."""
        cols = self.zotero_connector.get_collections()
        cols_json = json.dumps(cols, ensure_ascii=False)
        self.editor_view.page().runJavaScript(f"setZoteroCollections({cols_json})")

    def _get_zotero_collection_items(self, collection_id_str):
        """Seçilen derlemedeki makaleleri alıp HTML arayüzüne iletir."""
        try:
            col_id = int(collection_id_str)
            items = self.zotero_connector.get_collection_items(col_id)
        except Exception:
            items = []
        items_json = json.dumps(items, ensure_ascii=False)
        self.editor_view.page().runJavaScript(f"setZoteroCitations({items_json})")

    # --- RESİM SEÇİCİ KÖPRÜSÜ (IMAGE PICKER BRIDGE) ---
    def _provide_project_images(self):
        """Proje dosyaları arasındaki resim dosyalarını (png, jpg, jpeg, tif, bmp, gif, svg) bulup HTML'e iletir."""
        IMAGE_EXTENSIONS = {'.png', '.jpg', '.jpeg', '.tif', '.tiff', '.bmp', '.gif', '.svg'}
        images = []

        for entry in self.project_data.get("dosyalar", []):
            if entry.get("type") != "file":
                continue
            name = entry.get("name", "")
            path = entry.get("path", "")
            ext = os.path.splitext(name)[1].lower()

            if ext in IMAGE_EXTENSIONS and path and os.path.exists(path):
                images.append({
                    "name": name,
                    "path": os.path.abspath(path),
                    "id": entry.get("id", "")
                })

        # Benzersiz dosya adlarına göre filtrele (aynı isimli dosyaları tekrar gösterme)
        seen = set()
        unique_images = []
        for img in images:
            if img["name"] not in seen:
                seen.add(img["name"])
                unique_images.append(img)

        images_json = json.dumps(unique_images, ensure_ascii=False)
        self.editor_view.page().runJavaScript(f"window.setLabMateImages({images_json})")

    def _browse_local_image(self):
        """Yerel dosya sisteminden resim dosyası seçtirir ve bilgileri HTML arayüzüne iletir."""
        IMAGE_FILTER = "Resim Dosyaları (*.png *.jpg *.jpeg *.tif *.tiff *.bmp *.gif *.svg);;Tüm Dosyalar (*)"

        file_path, _ = QFileDialog.getOpenFileName(
            self, "Resim Dosyası Seç", "", IMAGE_FILTER
        )

        if file_path and os.path.exists(file_path):
            file_name = os.path.basename(file_path)
            file_size = os.path.getsize(file_path)

            # Seçilen dosyayı proje dosyalarına da ekle (eğer yoksa)
            self._maybe_add_to_project(file_path, file_name)

            # HTML'e preview bilgisi gönder
            data = json.dumps({
                "path": os.path.abspath(file_path),
                "name": file_name,
                "size": file_size
            }, ensure_ascii=False)
            self.editor_view.page().runJavaScript(f"window.setLocalImagePreview({data})")

    def _maybe_add_to_project(self, file_path, file_name):
        """Seçilen resim dosyası proje dosyalarında yoksa, otomatik olarak ekler."""
        # Aynı isimli dosya zaten var mı kontrol et
        for entry in self.project_data.get("dosyalar", []):
            if entry.get("name") == file_name:
                return  # Zaten mevcut

        import shutil

        # uploads klasörüne kopyala
        uploads_dir = os.path.join(os.path.dirname(os.path.abspath(self.file_path or ".")), "uploads")
        os.makedirs(uploads_dir, exist_ok=True)

        unique_name = f"{uuid.uuid4().hex[:8]}_{file_name}"
        dest_path = os.path.join(uploads_dir, unique_name)

        try:
            shutil.copy2(file_path, dest_path)
            actual_path = dest_path
        except Exception:
            actual_path = file_path  # Kopyalanamazsa orijinal yolu kullan

        self.project_data.setdefault("dosyalar", []).append({
            "id": str(uuid.uuid4())[:12],
            "type": "file",
            "name": file_name,
            "path": actual_path,
            "parent": "",
            "last_opened_at": None,
            "access_count": 0,
            "storage_policy": "AUTO"
        })
