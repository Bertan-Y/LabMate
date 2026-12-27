# -*- coding: utf-8 -*-
"""
LabMate Git Sürüm Yönetimi ve Otomatik Commit Modülü (git_manager.py)
----------------------------------------------------------------------
Bu modül, kullanıcının çalıştığı projede veya dosyada yerel Git sürüm kontrolünü
otomatik olarak yönetir. Her kayıt işleminde yazar adı ve zaman damgasıyla
commit alır; ayrıca dosyaların sağ tık menüsünden erişilebilen "Sürüm Geçmişi"
penceresini (GitHistoryDialog) sunar.
"""

import os
import re
import html
import subprocess
import datetime
from PyQt5.QtCore import Qt, QUrl
from PyQt5.QtGui import QFont
from PyQt5.QtWidgets import (
    QDialog, QVBoxLayout, QHBoxLayout, QPushButton, QMessageBox, QLabel
)
from PyQt5.QtWebEngineWidgets import QWebEngineView


class GitManager:
    """Yerel Git deposu komutlarını çalıştıran yönetici sınıf."""

    @staticmethod
    def _is_valid_commit_hash(commit_hash: str) -> bool:
        return bool(commit_hash and re.fullmatch(r"[0-9a-fA-F]{7,40}", str(commit_hash)))

    @staticmethod
    def _run_git(args: list, cwd: str) -> tuple:
        try:
            result = subprocess.run(
                ["git"] + args,
                cwd=cwd,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
                check=False,
                timeout=15
            )
            return (result.returncode == 0, result.stdout.strip(), result.stderr.strip())
        except Exception as e:
            return (False, "", str(e))

    @classmethod
    def init_repo(cls, project_dir: str) -> bool:
        """Belirtilen dizinde Git deposu yoksa oluşturur ve yapılandırır."""
        if not project_dir or not os.path.exists(project_dir):
            return False
        git_dir = os.path.join(project_dir, ".git")
        if not os.path.exists(git_dir):
            success, _, _ = cls._run_git(["init"], cwd=project_dir)
            if success:
                cls._run_git(["config", "user.name", "Bertan Yurteri"], cwd=project_dir)
                cls._run_git(["config", "user.email", "bertan@labmate.ai"], cwd=project_dir)
            return success
        return True

    @classmethod
    def commit_file(cls, file_path: str, author: str = "Bertan Yurteri", message_prefix: str = "Otomatik Kayıt") -> bool:
        """
        Dosyayı sahneye alır (git add) ve yazar+tarih damgasıyla commit oluşturur.
        Örn Commit Mesajı: '2026-07-26 19:40 | Yazar: Bertan Yurteri | Otomatik Kayıt (makale.tex)'
        """
        if not file_path or not os.path.exists(file_path):
            return False

        project_dir = os.path.dirname(os.path.abspath(file_path))
        cls.init_repo(project_dir)

        filename = os.path.basename(file_path)
        now_str = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        commit_msg = f"{now_str} | Yazar: {author} | {message_prefix} ({filename})"

        cls._run_git(["add", "--", filename], cwd=project_dir)
        success, _, _ = cls._run_git(["commit", "-m", commit_msg], cwd=project_dir)
        return success

    @classmethod
    def get_file_history(cls, file_path: str) -> list:
        """Bir dosyanın commit geçmişini (hash, tarih, yazar, mesaj) listeler."""
        if not file_path or not os.path.exists(file_path):
            return []

        project_dir = os.path.dirname(os.path.abspath(file_path))
        filename = os.path.basename(file_path)

        # format: hash|date|author|subject
        fmt = "%h|%ci|%an|%s"
        success, stdout, _ = cls._run_git(["log", f"--pretty=format:{fmt}", "--", filename], cwd=project_dir)
        if not success or not stdout:
            return []

        commits = []
        for line in stdout.splitlines():
            parts = line.split("|", 3)
            if len(parts) == 4:
                commits.append({
                    "hash": parts[0],
                    "date": parts[1][:19],
                    "author": parts[2],
                    "message": parts[3]
                })
        return commits

    @classmethod
    def get_file_at_commit(cls, file_path: str, commit_hash: str) -> str:
        """Dosyanın belirli bir committeki tam içeriğini döndürür."""
        if not file_path or not cls._is_valid_commit_hash(commit_hash):
            return ""
        project_dir = os.path.dirname(os.path.abspath(file_path))
        filename = os.path.basename(file_path)
        success, stdout, _ = cls._run_git(["show", f"{commit_hash}:{filename}"], cwd=project_dir)
        return stdout if success else ""

    @classmethod
    def get_file_diff(cls, file_path: str, commit_hash: str) -> str:
        """Belirli bir commit ile çalışma alanı arasındaki unified diff'i döndürür."""
        if not file_path or not cls._is_valid_commit_hash(commit_hash):
            return ""
        project_dir = os.path.dirname(os.path.abspath(file_path))
        filename = os.path.basename(file_path)
        # commit'teki hali vs şu anki hal
        success, stdout, _ = cls._run_git(["diff", commit_hash, "--", filename], cwd=project_dir)
        if not success:
            # diff başarısızsa (commit henüz kaydedilmemiş olabilir), show ile dene
            success, stdout, _ = cls._run_git(["diff", f"{commit_hash}^", commit_hash, "--", filename], cwd=project_dir)
        return stdout if success else ""

    @classmethod
    def revert_file_to_commit(cls, file_path: str, commit_hash: str) -> bool:
        """Dosyayı geçmişteki bir commit sürümüne geri döndürür ve yeni commit alır."""
        if not file_path or not cls._is_valid_commit_hash(commit_hash):
            return False
        project_dir = os.path.dirname(os.path.abspath(file_path))
        filename = os.path.basename(file_path)

        success, _, _ = cls._run_git(["checkout", commit_hash, "--", filename], cwd=project_dir)
        if success:
            cls.commit_file(file_path, message_prefix=f"Sürüme Geri Dönüş ({commit_hash})")
            return True
        return False


class GitHistoryDialog(QDialog):
    """QWebEngine tabanlı Git diff penceresi — LabMate temasıyla uyumlu."""

    def __init__(self, file_path: str, parent=None, commit_hash: str = None):
        super().__init__(parent)
        self.file_path = file_path
        self._target_commit = commit_hash
        self.setWindowTitle(f"📜 Git Sürüm Geçmişi — {os.path.basename(file_path)}")
        self.resize(900, 580)
        self.setMinimumSize(650, 400)
        self.setStyleSheet("QDialog { background: #090d16; border: none; }")

        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(0)

        # QWebEngineView — tüm HTML burada render edilecek
        self.web_view = QWebEngineView(self)
        layout.addWidget(self.web_view)

        # Alt butonlar (Python tarafında — daha güvenilir)
        btn_bar = QHBoxLayout()
        btn_bar.setContentsMargins(16, 8, 16, 10)
        btn_bar.setSpacing(10)

        self.btn_revert = QPushButton("⬇  Bu Sürüme Yükle")
        self.btn_revert.setFixedHeight(34)
        self.btn_revert.setCursor(Qt.PointingHandCursor)
        self.btn_revert.setStyleSheet("""
            QPushButton {
                background: #238636; color: #fff; border: none;
                border-radius: 8px; padding: 0 22px; font-weight: bold; font-size: 13px;
            }
            QPushButton:hover { background: #2ea043; }
            QPushButton:pressed { background: #1a7f37; }
            QPushButton:disabled { background: #21262d; color: #484f58; }
        """)
        self.btn_revert.setEnabled(False)
        self.btn_revert.clicked.connect(self._revert_to_selected)

        self.btn_close = QPushButton("✕ Kapat")
        self.btn_close.setFixedHeight(34)
        self.btn_close.setCursor(Qt.PointingHandCursor)
        self.btn_close.setStyleSheet("""
            QPushButton {
                background: #21262d; color: #c9d1d9; border: 1px solid #30363d;
                border-radius: 8px; padding: 0 22px; font-size: 13px;
            }
            QPushButton:hover { background: #30363d; color: #e6edf3; }
        """)
        self.btn_close.clicked.connect(self.accept)

        btn_bar.addWidget(self.btn_revert)
        btn_bar.addStretch()
        btn_bar.addWidget(self.btn_close)
        layout.addLayout(btn_bar)

        self._current_commit = None
        self._load_and_render()

    def _load_and_render(self):
        """Commit geçmişini yükler ve HTML'yi QWebEngineView'a basar."""
        commits = GitManager.get_file_history(self.file_path)

        if not commits:
            page_html = self._build_page(None, "")
            self.web_view.setHtml(page_html)
            return

        # Hedef commit'i bul
        target = None
        if self._target_commit and GitManager._is_valid_commit_hash(self._target_commit):
            target = next((c for c in commits if c["hash"] == self._target_commit), None)
        if not target:
            target = commits[0]  # İlk commit

        self._current_commit = target

        # Diff'i al
        diff_text = GitManager.get_file_diff(self.file_path, target["hash"])
        content_at_commit = GitManager.get_file_at_commit(self.file_path, target["hash"])

        page_html = self._build_page(target, diff_text, content_at_commit)
        self.web_view.setHtml(page_html)
        self.btn_revert.setEnabled(True)

    def _build_page(self, commit_info: dict, diff_text: str, full_content: str = "") -> str:
        """QWebEngineView için tam HTML sayfası oluşturur."""

        if not commit_info:
            return self._html_shell("""
                <div style="display:flex;align-items:center;justify-content:center;height:100%;color:#484f58;">
                    <div style="text-align:center;">
                        <div style="font-size:48px;margin-bottom:12px;">📭</div>
                        <div style="font-size:14px;">Bu dosya için henüz bir Git commit geçmişi bulunamadı.</div>
                    </div>
                </div>
            """)

        safe_hash = html.escape(str(commit_info.get('hash', '')), quote=True)
        safe_date = html.escape(str(commit_info.get('date', '')), quote=True)
        safe_author = html.escape(str(commit_info.get('author', '')), quote=True)
        safe_message = html.escape(str(commit_info.get('message', '')), quote=True)
        safe_filename = html.escape(str(os.path.basename(self.file_path or '')), quote=True)

        # Commit bilgi kartı
        commit_card = f"""
        <div style="background:#161b22;border:1px solid #30363d;border-radius:10px;padding:14px 18px;margin-bottom:12px;">
            <div style="display:flex;align-items:center;gap:12px;margin-bottom:8px;">
                <code style="background:#1f6feb22;color:#58a6ff;padding:3px 10px;border-radius:6px;font-size:13px;font-family:'Cascadia Code','Fira Code',monospace;">{safe_hash}</code>
                <span style="color:#8b949e;font-size:12px;">{safe_date}</span>
                <span style="color:#6e7681;font-size:12px;margin-left:auto;">{safe_filename}</span>
            </div>
            <div style="color:#e6edf3;font-size:13px;margin-bottom:4px;">{safe_author}</div>
            <div style="color:#8b949e;font-size:12px;">{safe_message}</div>
        </div>
        """

        # Diff içeriği
        if diff_text:
            diff_html = self._render_diff(diff_text)
        elif full_content:
            diff_html = self._render_full_content(full_content)
        else:
            diff_html = '<div style="color:#484f58;text-align:center;padding:30px;">Bu commit için veri alınamadı.</div>'

        body = commit_card + f"""
        <div id="diff-area" style="background:#0d1117;border:1px solid #30363d;border-radius:10px;padding:12px 16px;overflow:auto;flex:1;">
            {diff_html}
        </div>
        """

        return self._html_shell(body)

    def _html_shell(self, body_content: str) -> str:
        """Tam HTML sayfası kabuğu."""
        return f"""<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<style>
    * {{ margin:0; padding:0; box-sizing:border-box; }}
    html, body {{
        height:100%;
        background:#090d16;
        color:#e6edf3;
        font-family:-apple-system,'Segoe UI','Ubuntu','DejaVu Sans',sans-serif;
        font-size:13px;
        overflow:hidden;
    }}
    #container {{
        display:flex;
        flex-direction:column;
        height:100%;
        padding:14px 16px 10px 16px;
        gap:0;
    }}
    #diff-area {{
        flex:1;
        overflow:auto;
        min-height:0;
    }}
    pre {{
        margin:0;
        font-family:'Cascadia Code','Fira Code','Consolas',monospace;
        font-size:12px;
        line-height:1.55;
        white-space:pre-wrap;
        word-break:break-all;
    }}
    .line-add {{
        background:#23863622;
        color:#3fb950;
        display:block;
        padding:0 4px;
        border-radius:3px;
    }}
    .line-del {{
        background:#67060c33;
        color:#f85149;
        display:block;
        padding:0 4px;
        border-radius:3px;
    }}
    .line-hunk {{
        color:#bc8cff;
        display:block;
        padding:0 4px;
        font-weight:600;
    }}
    .line-file {{
        color:#f0883e;
        display:block;
        padding:0 4px;
        font-weight:700;
    }}
    .line-ctx {{
        color:#8b949e;
        display:block;
        padding:0 4px;
    }}
</style>
</head>
<body>
<div id="container">
    {body_content}
</div>
</body>
</html>"""

    def _render_diff(self, diff_text: str) -> str:
        """Unified diff'i renkli HTML'e çevirir."""
        lines = diff_text.split('\n')
        html_parts = ['<pre>']

        for line in lines:
            escaped = html.escape(str(line), quote=True)

            if line.startswith('diff --git') or line.startswith('index '):
                html_parts.append(f'<span class="line-ctx">{escaped}</span>')
            elif line.startswith('---') or line.startswith('+++'):
                html_parts.append(f'<span class="line-file">{escaped}</span>')
            elif line.startswith('@@'):
                html_parts.append(f'<span class="line-hunk">{escaped}</span>')
            elif line.startswith('-'):
                html_parts.append(f'<span class="line-del">{escaped}</span>')
            elif line.startswith('+'):
                html_parts.append(f'<span class="line-add">{escaped}</span>')
            else:
                html_parts.append(f'<span class="line-ctx">{escaped}</span>')

        html_parts.append('</pre>')
        return '\n'.join(html_parts)

    def _render_full_content(self, content: str) -> str:
        """Dosya içeriğini numaralı satırlarla göster."""
        lines = content.split('\n')
        html_parts = [
            '<div style="color:#8b949e;font-style:italic;margin-bottom:8px;font-size:12px;">Tam dosya içeriği:</div>',
            '<pre>'
        ]

        for i, line in enumerate(lines, 1):
            escaped = html.escape(str(line), quote=True)
            html_parts.append(
                f'<span style="color:#484f58;">{i:>4}</span>  '
                f'<span class="line-ctx">{escaped}</span>'
            )

        html_parts.append('</pre>')
        return '\n'.join(html_parts)

    def _revert_to_selected(self):
        """Seçili commit'e geri dön."""
        if not self._current_commit:
            return

        c = self._current_commit
        reply = QMessageBox.question(
            self,
            "Sürüme Geri Dönmeyi Onaylayın",
            f"⚠️ Dosyanın içeriği aşağıdaki commit'e döndürülecek:\n\n"
            f"  Hash: {c['hash']}\n"
            f"  Tarih: {c['date']}\n"
            f"  Mesaj: {c['message']}\n\n"
            f"Mevcut değişiklikleriniz kaydedilecek ve yeni bir commit alınacak.\n"
            f"Devam etmek istiyor musunuz?",
            QMessageBox.Yes | QMessageBox.No,
            QMessageBox.No
        )

        if reply == QMessageBox.Yes:
            success = GitManager.revert_file_to_commit(self.file_path, c['hash'])
            if success:
                QMessageBox.information(self, "Başarılı",
                    f"✅ Dosya başarıyla '{c['hash']}' sürümüne geri döndürüldü.\n"
                    f"Yeni bir commit oluşturuldu.")
                self._load_and_render()
            else:
                QMessageBox.warning(self, "Hata",
                    "❌ Dosya eski sürüme döndürülemedi.\n\n"
                    "Olası nedenler:\n"
                    "• Dosya commit edilmemiş\n"
                    "• Git deposu bozuk")
