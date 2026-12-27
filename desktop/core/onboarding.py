# -*- coding: utf-8 -*-
"""LabMate — tema önizleme kartı ve onboarding sihirbazı (core.onboarding)."""
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
from core.theme import DARK, _CURRENT_THEME, set_theme
from core.ui_kit import AnimatedStackedWidget, make_btn

class ThemePreviewCard(QFrame):
    selected_signal = pyqtSignal(str)
    MOCK = {
        "dark":  {"bg":"#0b0f19","panel":"#0d1117","card":"#161b22","accent":"#00d4aa","text":"#c9d1d9","sub":"#484f58","border":"#21262d"},
        "light": {"bg":"#f6f8fa","panel":"#ffffff","card":"#f0f2f5","accent":"#00a87e","text":"#1f2328","sub":"#8c959f","border":"#d0d7de"},
    }
    def __init__(self, theme_name, label, selected=False, parent=None):
        super().__init__(parent)
        self.theme_name = theme_name; self.label = label; self._selected = selected
        self.setFixedSize(300, 260); self.setCursor(Qt.PointingHandCursor); self._update_border()

    def _update_border(self):
        if self._selected:
            self.setStyleSheet("QFrame { border: 2.5px solid #00d4aa; border-radius: 18px; background: transparent; }")
        else:
            self.setStyleSheet("QFrame { border: 2px solid #30363d; border-radius: 18px; background: transparent; } QFrame:hover { border-color: #484f58; }")

    def set_selected(self, val):
        self._selected = val; self._update_border(); self.update()

    def paintEvent(self, e):
        super().paintEvent(e)
        p = QPainter(self); p.setRenderHint(QPainter.Antialiasing)
        m = self.MOCK[self.theme_name]; W, H = self.width(), self.height()
        p.setPen(Qt.NoPen); p.setBrush(QColor(m["bg"])); p.drawRoundedRect(3, 3, W-6, H-50, 14, 14)
        p.setBrush(QColor(m["panel"])); p.drawRoundedRect(3, 3, 72, H-50, 14, 14); p.drawRect(58, 3, 18, H-50)
        p.setBrush(QColor(m["accent"])); p.drawEllipse(14, 18, 10, 10)
        p.setBrush(QColor(m["text"])); p.drawRoundedRect(30, 20, 30, 6, 3, 3)
        p.setBrush(QColor(m["sub"])); p.drawRoundedRect(30, 30, 22, 4, 2, 2)
        for i, cy in enumerate([52, 74, 96]):
            p.setBrush(QColor(m["accent"] if i == 0 else m["card"]))
            p.drawRoundedRect(10, cy, 56, 16, 5, 5)
        cx, cy, cw, ch = 82, 12, W-94, H-70
        p.setBrush(QColor(m["card"])); p.drawRoundedRect(cx, cy, cw, ch, 10, 10)
        p.setBrush(QColor(m["panel"])); p.drawRoundedRect(cx, cy, cw, 22, 10, 10); p.drawRect(cx, cy+10, cw, 12)
        p.setBrush(QColor(m["text"])); p.drawRoundedRect(cx+10, cy+8, 50, 7, 3, 3)
        p.setBrush(QColor(m["accent"]))
        for ry in [42, 56, 70]: p.drawEllipse(cx+10, cy+ry, 8, 8)
        p.setBrush(QColor(m["sub"]))
        for ry in [43, 57, 71]:
            p.drawRoundedRect(cx+24, cy+ry, 60, 5, 2, 2)
            p.drawRoundedRect(cx+90, cy+ry, 30, 5, 2, 2)
        p.setBrush(QColor(m["accent"])); p.drawRoundedRect(cx+cw-58, cy+ch-20, 48, 12, 6, 6)
        p.setPen(QColor("#00d4aa" if self._selected else "#8b949e"))
        p.setFont(QFont(_FONT_FAMILY.split(",")[0].strip().strip("'"), 9, QFont.Bold))
        p.drawText(0, H-44, W, 20, Qt.AlignCenter, self.label)
        if self._selected:
            p.setPen(Qt.NoPen); p.setBrush(QColor("#00d4aa")); p.drawEllipse(W//2-12, H-24, 24, 24)
            p.setPen(QPen(QColor("#0b0f19"), 2.5))
            p.drawLine(W//2-5, H-12, W//2-1, H-8); p.drawLine(W//2-1, H-8, W//2+6, H-15)

    def mousePressEvent(self, e): self.selected_signal.emit(self.theme_name)

class OnboardingWizard(QDialog):
    tema_secildi = pyqtSignal(str)

    # ── 4 Sayfalık Yeni Tanıtım Sihirbazı ───────────────────────────────
    STEPS = [
        {"icon": "🧬", "title": "LabMate'e Hoş Geldiniz",
         "sub": "Sıradan bir dosya yöneticisi değil — akıllı bir laboratuvar platformu.",
         "img": "welcome"},
        {"icon": "📂", "title": "Biz Dosyalarınızı Bozmak İstemiyoruz",
         "sub": "Dosyalarınız güvende — her zaman kendi uygulamalarında açılır.",
         "img": "files"},
        {"icon": "🔄", "title": "Sürüm Geçmişi ve Paylaşım",
         "sub": "Google Drive ile senkronize edin, geçmişe dönün, birlikte çalışın.",
         "img": "versioning"},
        {"icon": "🔐", "title": "Uçtan Uca Akademik Güvenlik",
         "sub": "Zarf Şifreleme (AES-256-GCM) ile verileriniz yalnızca sizin.",
         "img": "security"},
    ]

    PAGE_TEXT = [
        # Sayfa 1 — Vizyon
        ("LabMate; Darwin AI (yapay zekâ destekli araştırma koordinatörü) ve "
         "MALI istatistik motoru ile donatılmış, güvenli bir Elektronik Laboratuvar Defteri'dir (ELN).\n\n"
         "◈  Sol menüdeki Ağaç Görünümü ile projelerinizi, dosyalarınızı ve "
         "prosedürlerinizi tek çatı altında yönetin.\n\n"
         "◈  Darwin AI, veri setleriniz üzerinde otonom t-Test, ANOVA, PCA gibi "
         "analizler yapar ve sonuçları akademik dilde yorumlar."),
        # Sayfa 2 — Dosya Düzenleme
        ("Excel, Word veya ODS dosyalarınız LabMate içinde düzenlenmez — "
         "bilgisayarınızdaki varsayılan uygulamayla (LibreOffice, Excel vb.) açılır.\n\n"
         "◈  LabMate arka planda değişiklikleri dinler ve dosyayı güvenli şekilde kaydeder "
         "(Zero Disk Leakage — geçici dosya sızıntısı olmaz).\n\n"
         "◈  Sağdaki Meta Veri panelinden ontolojik etiketler (#HamVeri, #Analiz) "
         "ekleyin, bağlamsal yorumlar yazın ve dosyalar arası çapraz referans kurun."),
        # Sayfa 3 — Sürüm Geçmişi
        ("Google Drive senkronizasyonu sayesinde dosyalarınız otomatik yedeklenir.\n\n"
         "◈  Bozulan veya yanlışlıkla değiştirilen bir dosyayı Geçmiş sekmesinden "
         "önceki sürümüne geri döndürebilirsiniz (Rollback).\n\n"
         "◈  Aynı dosyada iki kişi çalışırsa LabMate dosyayı otomatik kilitler. "
         "Gerektiğinde kilidi zorla kırma (Force Unlock) seçeneğini kullanabilirsiniz."),
        # Sayfa 4 — Güvenlik
        ("LabMate, verilerinizi Zarf Şifreleme (Envelope Encryption) yöntemiyle korur.\n\n"
         "◈  Her girişte şifre yazmanıza gerek yoktur — bilgisayarınızın anahtar zinciri "
         "(Keyring) ana şifreyi güvenle saklar.\n\n"
         "◈  Dosya paylaşımında tek kullanımlık şifreler (OTP) oluşturulur ve alıcı "
         "tarafından kullanıldıktan sonra Drive'dan anında silinir.\n\n"
         "Aşağıdaki düğmeyle şifrelemeyi etkinleştirin veya devre dışı bırakın:"),
    ]

    def __init__(self, current_theme="dark", parent=None):
        super().__init__(parent, Qt.Window | Qt.FramelessWindowHint)
        self.setWindowModality(Qt.ApplicationModal)
        self.setFixedSize(880, 620)
        self._step = 0
        self._theme = current_theme
        self._drag_pos = None
        self._encryption_enabled = True   # varsayılan AÇIK
        self._build_ui()
        self._go_to(0)

    def _load_page_image(self, name):
        """Onboarding görselini yükler, bulamazsa boş QLabel döner."""
        from PyQt5.QtGui import QPixmap
        img_path = os.path.join(APP_PATH, "assets", "onboarding", f"{name}.png")
        lbl = QLabel()
        lbl.setAlignment(Qt.AlignCenter)
        lbl.setStyleSheet("background:transparent;")
        if os.path.exists(img_path):
            pix = QPixmap(img_path).scaled(420, 200, Qt.KeepAspectRatio, Qt.SmoothTransformation)
            lbl.setPixmap(pix)
        else:
            lbl.setText(f"[{name}]")
            lbl.setStyleSheet("color:#484f58;font-size:16px;background:transparent;")
        return lbl

    def _build_ui(self):
        tc = _CURRENT_THEME
        is_dark = _CURRENT_THEME is DARK
        self.setStyleSheet(
            f"QDialog {{ background: {'#0d1117' if is_dark else '#ffffff'}; "
            f"border: 1px solid {'#21262d' if is_dark else '#d0d7de'}; border-radius: 20px; }} "
            f"QLabel {{ background: transparent; }}"
        )
        root = QHBoxLayout(self)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(0)

        # ── Sol Panel (Accent) ──────────────────────────────────────────
        self.left = QWidget()
        self.left.setFixedWidth(280)
        self.left.setStyleSheet(
            f"background: qlineargradient(y1:0,y2:1,stop:0 {'#00d4aa' if is_dark else '#00a87e'},"
            f"stop:1 {'#009e7e' if is_dark else '#007a5e'}); border-radius: 20px 0 0 20px;"
        )
        ll = QVBoxLayout(self.left)
        ll.setAlignment(Qt.AlignCenter)
        ll.setContentsMargins(30, 40, 30, 40)
        ll.setSpacing(8)

        self.lbl_step_icon = QLabel("🧬")
        self.lbl_step_icon.setAlignment(Qt.AlignCenter)
        self.lbl_step_icon.setStyleSheet(
            "font-size:36px;background:transparent;"
            "border:2px solid rgba(255,255,255,0.3);border-radius:14px;padding:12px 18px;"
        )
        self.lbl_prog = QLabel("1 / 4")
        self.lbl_prog.setAlignment(Qt.AlignCenter)
        self.lbl_prog.setStyleSheet("color:rgba(255,255,255,0.6);font-size:12px;background:transparent;")

        self.dot_row = QHBoxLayout()
        self.dot_row.setSpacing(10)
        self.dots = []
        for _ in range(len(self.STEPS)):
            dot = QLabel("●")
            dot.setAlignment(Qt.AlignCenter)
            dot.setStyleSheet("color:rgba(255,255,255,0.35);font-size:11px;background:transparent;")
            self.dots.append(dot)
            self.dot_row.addWidget(dot)

        self.lbl_nav_title = QLabel("LabMate")
        self.lbl_nav_title.setWordWrap(True)
        self.lbl_nav_title.setAlignment(Qt.AlignCenter)
        self.lbl_nav_title.setStyleSheet(
            "color:rgba(255,255,255,0.95);font-size:15px;font-weight:700;background:transparent;"
        )
        ll.addStretch()
        ll.addWidget(self.lbl_step_icon)
        ll.addSpacing(14)
        ll.addWidget(self.lbl_nav_title)
        ll.addSpacing(28)
        ll.addLayout(self.dot_row)
        ll.addWidget(self.lbl_prog)
        ll.addStretch()

        # ── Sağ Panel (İçerik) ──────────────────────────────────────────
        right = QWidget()
        self.right_lay = QVBoxLayout(right)
        self.right_lay.setContentsMargins(40, 36, 40, 28)
        self.right_lay.setSpacing(0)

        self.lbl_title = QLabel()
        self.lbl_title.setWordWrap(True)
        self.lbl_title.setStyleSheet(
            f"color:{tc['text']};font-size:22px;font-weight:700;background:transparent;"
        )
        self.lbl_sub = QLabel()
        self.lbl_sub.setWordWrap(True)
        self.lbl_sub.setStyleSheet(
            f"color:{tc['accent']};font-size:13px;font-weight:600;background:transparent;"
        )
        self.right_lay.addWidget(self.lbl_title)
        self.right_lay.addSpacing(4)
        self.right_lay.addWidget(self.lbl_sub)
        self.right_lay.addSpacing(14)
        sep = QFrame()
        sep.setFrameShape(QFrame.HLine)
        sep.setStyleSheet(f"background:{tc['border']};max-height:1px;border:none;")
        self.right_lay.addWidget(sep)
        self.right_lay.addSpacing(14)

        # ── Stacked Sayfalar ────────────────────────────────────────────
        self.content_stack = AnimatedStackedWidget()
        self.right_lay.addWidget(self.content_stack, 1)

        for i, step in enumerate(self.STEPS):
            page = QWidget()
            play = QVBoxLayout(page)
            play.setContentsMargins(0, 0, 0, 0)
            play.setSpacing(10)

            # Görsel
            img_lbl = self._load_page_image(step["img"])
            play.addWidget(img_lbl)

            # Metin
            desc = QLabel(self.PAGE_TEXT[i])
            desc.setWordWrap(True)
            desc.setStyleSheet(
                f"color:{tc['text']};font-size:12px;line-height:1.6;background:transparent;"
            )
            play.addWidget(desc)

            # Sayfa 4 — Şifreleme Toggle
            if step["img"] == "security":
                toggle_row = QHBoxLayout()
                toggle_row.setSpacing(12)
                enc_label = QLabel("Uçtan Uca Şifrelemeyi Etkinleştir")
                enc_label.setStyleSheet(
                    f"color:{tc['accent']};font-size:13px;font-weight:700;background:transparent;"
                )
                self.enc_toggle = QCheckBox()
                self.enc_toggle.setChecked(True)
                self.enc_toggle.setStyleSheet(f"""
                    QCheckBox::indicator {{
                        width: 40px; height: 22px; border-radius: 11px;
                        background: {tc['border2']};
                    }}
                    QCheckBox::indicator:checked {{
                        background: {tc['accent']};
                    }}
                """)
                self.enc_toggle.toggled.connect(self._on_enc_toggle)
                toggle_row.addWidget(enc_label)
                toggle_row.addWidget(self.enc_toggle)
                toggle_row.addStretch()
                play.addSpacing(6)
                play.addLayout(toggle_row)
                
                play.addSpacing(10)
                pwd_label = QLabel("Ana Şifre (Admin / Android Mobil Senkronizasyonu):")
                pwd_label.setStyleSheet(f"color:{tc['text']};font-size:12px;font-weight:700;background:transparent;")
                self.ent_onboarding_pwd = QLineEdit()
                self.ent_onboarding_pwd.setPlaceholderText("Şifre belirleyin (veya mobil uygulamanızdaki şifreyi girin)")
                self.ent_onboarding_pwd.setEchoMode(QLineEdit.Password)
                bg_color = "#1c2128" if tc['bg'] == "#0b0f19" else "#f0f2f5"
                self.ent_onboarding_pwd.setStyleSheet(
                    f"background:{bg_color}; border:1px solid {tc['border2']}; "
                    f"border-radius:6px; padding:6px; color:{tc['text']};"
                )
                play.addWidget(pwd_label)
                play.addWidget(self.ent_onboarding_pwd)

            play.addStretch()
            self.content_stack.addWidget(page)

        # ── Navigasyon Butonları ────────────────────────────────────────
        self.right_lay.addSpacing(16)
        btn_row = QHBoxLayout()
        self.btn_back = make_btn("← Geri", "btn_secondary")
        self.btn_back.clicked.connect(self._prev)
        self.btn_next = make_btn("Devam →", "btn_primary")
        self.btn_next.setMinimumWidth(140)
        self.btn_next.clicked.connect(self._next)
        btn_row.addWidget(self.btn_back)
        btn_row.addStretch()
        btn_row.addWidget(self.btn_next)
        self.right_lay.addLayout(btn_row)

        root.addWidget(self.left)
        root.addWidget(right)

    def _on_enc_toggle(self, checked):
        self._encryption_enabled = checked

    def get_encryption_enabled(self):
        return self._encryption_enabled
        
    def get_master_password(self):
        if hasattr(self, 'ent_onboarding_pwd'):
            return self.ent_onboarding_pwd.text().strip()
        return ""

    def _on_theme_pick(self, name):
        self._theme = name
        set_theme(name)
        self.tema_secildi.emit(name)

    def _go_to(self, idx):
        self._step = idx
        step = self.STEPS[idx]
        total = len(self.STEPS)
        self.lbl_step_icon.setText(step["icon"])
        self.lbl_nav_title.setText(step["title"])
        self.lbl_prog.setText(f"{idx + 1} / {total}")
        for i, dot in enumerate(self.dots):
            dot.setStyleSheet(
                f"color: {'rgba(255,255,255,0.95)' if i == idx else 'rgba(255,255,255,0.3)'}; "
                f"font-size:11px; background:transparent;"
            )
        self.lbl_title.setText(step["title"])
        self.lbl_sub.setText(step["sub"])
        self.content_stack.setCurrentIndex(idx)
        self.btn_back.setVisible(idx > 0)
        self.btn_next.setText("Başla!" if idx == total - 1 else "Devam →")

    def _next(self):
        if self._step == len(self.STEPS) - 1:
            self.accept()
        else:
            self._go_to(self._step + 1)

    def _prev(self):
        if self._step > 0:
            self._go_to(self._step - 1)

    def mousePressEvent(self, e):
        if e.button() == Qt.LeftButton:
            self._drag_pos = e.globalPos() - self.frameGeometry().topLeft()

    def mouseMoveEvent(self, e):
        if e.buttons() == Qt.LeftButton and self._drag_pos:
            self.move(e.globalPos() - self._drag_pos)

    def get_theme(self):
        return self._theme

    def get_encryption_enabled(self):
        return self._encryption_enabled


