# -*- coding: utf-8 -*-
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
import time

from core.dialogs_common import ModernMessageBox
from core.ui_kit import make_btn, make_label, SmoothScrollHelper, AnimatedStackedWidget, InfoCard
from core.theme import get_style
from core import theme as _theme
from core.panels_deney import (
    DeneyEkleDialog, DeneyDetayPanel, DeneyDuzenleDialog, durum_etiket, durum_renk,
)
from core.file_manager import DosyaYoneticisiDialog
from core.metadata import FileMetadataPanel
from core.comments import DosyaDetayDialog, DosyaYorumlariDialog
from core.revisions import DosyaGecmisiDialog
from core.dialogs_project import (
    NotEkleDialog, ProsedurDialog, EnvanterDialog, EnvanterDetayDialog, OrnekDialog, OrnekDetayDialog,
    TodoEkleDialog, ErtelemeDialog, KisiSorDialog, TabloOlusturucuDialog, HesapSihirbaziDialog,
    env_goster_sayi, env_sayi, gorunur_env_kayitlar, kullanici_proje_kumeleri, env_migrate,
    pros_icerik_uret, ProsedurQrPaylasDialog, ProsedurQrIcerAktarDialog,
)
from core.dialogs_run import (
    CokluOnayDialog, ProsedurGuncelleDialog, ProsedurRunDialog,
    pros_durum_kontrol, pros_adim_malzemeleri, stok_dus, stok_ozet_metin,
)
from core import envanter_store as es
from core.dialogs_settings import EmergencyDialog
from core.dialogs_file import MoveDialog
from core.uyeler import display_liste, string_to_uyeler
from core.backend_web import _kendi_adim, _normalize_assigned_to, aktif_kullanici_adi
from core.planner_share import (
    deney_bul, gorev_durum_etiketi, gorev_durum_kodu, gorev_durum_renk, gorev_tarihi,
    gorev_durum_uygula, erteleme_talebi_uygula, talep_kararini_uygula, gorevleri_sirala,
)
from planner_logic import kullanici_goreve_atanmis_mi, kullanici_erteleme_onaylayabilir_mi


def _gorev_adlari(deger, kendi_adim=""):
    if isinstance(deger, str):
        metin = deger.strip()
        if metin.startswith("[") and metin.endswith("]"):
            try:
                deger = json.loads(metin)
            except Exception:
                deger = None
    return _normalize_assigned_to(deger, kendi_adim)


# ══════════════════════════════════════════════════════════════════════════════
#  PROJE DETAY PANELİ
# ══════════════════════════════════════════════════════════════════════════════
class ProjeDetayPanel(QWidget):
    def __init__(self, proje, app, parent=None):
        super().__init__(parent); self.p = proje; self.app = app
        lay = QVBoxLayout(self); lay.setContentsMargins(0,0,0,0); lay.setSpacing(0)
        hdr = QFrame(); hdr.setObjectName("content_header"); hl = QHBoxLayout(hdr); hl.setContentsMargins(28,20,28,20)
        inf = QVBoxLayout()
        self.lbl_title = make_label(proje["ad"],"content_title",bold=True)
        self.lbl_subtitle = make_label(f"Başlangıç: {proje.get('baslangic','—')}  •  Araştırmacılar: {self._arastirmaci_metni()}","content_subtitle")
        inf.addWidget(self.lbl_title)
        inf.addWidget(self.lbl_subtitle)
        hl.addLayout(inf); hl.addStretch()
        btn_abstract = make_btn("📝 Özet Üret", "btn_secondary"); btn_abstract.clicked.connect(self._generate_abstract); hl.addWidget(btn_abstract)
        btn_latex = make_btn("📄 LaTeX", "btn_secondary"); btn_latex.clicked.connect(self._export_latex); hl.addWidget(btn_latex)
        btn_hesap = make_btn("🧮 Hesapla", "btn_secondary"); btn_hesap.clicked.connect(self._cozelti_hesapla); hl.addWidget(btn_hesap)
        bp = make_btn("Paylas", "btn_secondary"); bp.clicked.connect(self._paylas); hl.addWidget(bp)
        btn_emergency = make_btn("⚠️ ACİL DURUM", "btn_danger")
        btn_emergency.setStyleSheet("background-color: #ff4d4f; color: white; font-weight: bold; padding: 6px 12px; border-radius: 4px;")
        btn_emergency.clicked.connect(self._emergency)
        hl.addWidget(btn_emergency)
        lay.addWidget(hdr)
        tabs = QTabWidget(); tabs.setDocumentMode(True); lay.addWidget(tabs)
        self.tabs = tabs
        self.tab_todo = QWidget(); tabs.addTab(self.tab_todo, "Yapilacaklar")
        self.tab_def  = QWidget(); tabs.addTab(self.tab_def,  "Lab Defteri")
        self.tab_pro  = QWidget(); tabs.addTab(self.tab_pro,  "Prosedurler")
        self.tab_deney = QWidget(); tabs.addTab(self.tab_deney, "Deneyler")
        self.tab_env = QWidget(); tabs.addTab(self.tab_env, "Envanter")
        self.tab_orn = QWidget(); tabs.addTab(self.tab_orn, "Örnekler")
        self.tab_dos  = QWidget(); tabs.addTab(self.tab_dos,  "Dosyalar")
        self.tab_ai   = QWidget(); tabs.addTab(self.tab_ai,   "Asistan")
        self.tab_audit = QWidget(); tabs.addTab(self.tab_audit, "İşlem Geçmişi")
        self._build_todo(); self._build_defter(); self._build_pros()
        self._build_deneyler(); self._build_envanter(); self._build_ornekler()
        self._build_dosyalar(); self._build_darwin(); self._build_audit()

    def update_project(self, proje):
        self.p = proje
        self.lbl_title.setText(proje["ad"])
        self.lbl_subtitle.setText(f"Başlangıç: {proje.get('baslangic','—')}  •  Araştırmacılar: {self._arastirmaci_metni()}")
        self._todo_listele()
        self._def_listele()
        self._pro_listele()
        self._deney_listele()
        self._env_listele()
        self._orn_listele()
        self._dos_listele()
        self._audit_listele()

    def _arastirmaci_metni(self):
        uyeler = self.p.get("uyeler")
        if uyeler:
            return display_liste(uyeler)
        ham = self.p.get("arastirmacilar", "—")
        display = display_liste(string_to_uyeler(ham))
        if display:
            return display
        return self.app.get_dynamic_arastirmacilar(ham)

    def _build_darwin(self):
        lay = QVBoxLayout(self.tab_ai); lay.setContentsMargins(0,0,0,0)
        # Move the global labmate_panel into this project tab
        # Note: Since there's only one labmate_panel in the app, it will re-parent to the current project's tab
        lay.addWidget(self.app.labmate_panel)

    def _cozelti_hesapla(self):
        """Çözelti Hesap Sihirbazı'nı açar (seyreltme / tartım / yüzde / master mix)."""
        dlg = HesapSihirbaziDialog(self)
        dlg.exec_()

    def _emergency(self):
        dlg = EmergencyDialog(self)
        if dlg.exec_() == QDialog.Accepted:
            data = dlg.get_data()
            msg = f"🚨 [ACİL DURUM] ({data['tip']}) - Konum: {data['konum']} - Mesaj: {data['mesaj']}"
            
            kim = self.app.get_user_display_name()
            import datetime
            tarih = datetime.datetime.now().strftime("%d.%m.%Y %H:%M:%S")
            self.p.setdefault("lab_defteri", []).append({
                "tarih": tarih,
                "kimler": kim,
                "icerik": msg,
                "is_emergency": True
            })
            
            self.app.audit_log_ekle(self.p['id'], msg, action="ACIL_DURUM", target=data['tip'], is_emergency=True)
            self.app._proje_guncelle_sync(self.p)
            self._def_listele()
            
            ModernMessageBox.warning(self, "Acil Durum", "Acil durum bildirimi tüm araştırmacılara (Drive/Proje üzerinden) iletildi ve işlem geçmişine kaydedildi!")
            
    def _build_audit(self):
        lay = QVBoxLayout(self.tab_audit); lay.setContentsMargins(24,24,24,24); lay.setSpacing(14)
        hdr = QHBoxLayout(); hdr.addWidget(make_label("Proje İşlem Geçmişi (Audit Trail)", bold=True, size=16))
        hdr.addStretch(); lay.addLayout(hdr)
        t = _theme._CURRENT_THEME
        self.audit_list = QListWidget(); self.audit_list.setWordWrap(True); self.audit_list.setSpacing(6)
        self.audit_list.setStyleSheet(f"""
            QListWidget {{
                background: {t['bg2']};
                border: 1px solid {t['border']};
                border-radius: 12px;
                outline: none;
                padding: 4px;
            }}
            QListWidget::item {{
                padding: 10px 14px;
                border-radius: 8px;
                border-bottom: none;
                color: {t['text']};
            }}
            QListWidget::item:alternate {{
                background: {t['bg3']};
            }}
            QListWidget::item:hover {{
                background: {t['accent_dark']};
                color: {t['accent']};
            }}
            QListWidget::item:selected {{
                background: {t['accent_dark']};
                color: {t['accent']};
                font-weight: bold;
            }}
            QScrollBar:vertical {{
                background: transparent;
                width: 5px;
                border-radius: 2px;
                margin: 4px 0;
            }}
            QScrollBar::handle:vertical {{
                background: rgba(255,255,255,0.15);
                border-radius: 2px;
                min-height: 30px;
            }}
            QScrollBar::handle:vertical:hover {{
                background: {t['accent']};
            }}
            QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {{
                height: 0; background: none;
            }}
        """)
        self.audit_list.setAlternatingRowColors(True)
        SmoothScrollHelper.apply(self.audit_list)
        self.audit_list.itemDoubleClicked.connect(self._audit_item_clicked)
        lay.addWidget(self.audit_list)
        self._audit_listele()
        
    def _audit_listele(self):
        self.audit_list.clear()
        gecmis = self.p.get("islem_gecmisi", [])
        for islem in reversed(gecmis):
            tarih = islem.get("tarih", "")
            kim = islem.get("kim", "Bilinmeyen")
            detay = islem.get("detay", "")
            item = QListWidgetItem(f"[{tarih}] {kim} - {detay}")
            item.setData(Qt.UserRole, islem)
            if "ACİL DURUM" in detay:
                item.setForeground(QBrush(QColor("#ff4d4f")))
            self.audit_list.addItem(item)

    def _audit_item_clicked(self, item):
        islem = item.data(Qt.UserRole)
        if not islem: return
        action = islem.get("action", "")
        if action in ("YORUM_EKLEME", "YORUM_TAMAMLANDI", "YORUM_IPTAL"):
            filename = islem.get("target", "")
            detay = islem.get("detay", "")
            import re
            m = re.search(r"yorum.*:\s*'([^']+)'$", detay)
            highlight_text = m.group(1) if m else None
            entry = next((e for e in self.p.get("dosyalar", []) if e.get("name") == filename), None)
            if entry:
                self.tabs.setCurrentWidget(self.tab_dos)
                self._select_and_expand_file(entry)
                dlg = DosyaYorumlariDialog(entry, self.app, highlight_text=highlight_text)
                dlg.exec_()

    def _select_and_expand_file(self, entry):
        if not entry: return
        did = entry["id"]
        mod = self.app.ayarlar.get("dosya_panel_modu", "agac")
        from PyQt5.QtCore import Qt
        if mod == "agac" and hasattr(self, "tree_dos"):
            from PyQt5.QtWidgets import QTreeWidgetItemIterator
            iterator = QTreeWidgetItemIterator(self.tree_dos)
            while iterator.value():
                item = iterator.value()
                if item.data(0, Qt.UserRole) == did:
                    self.tree_dos.setCurrentItem(item)
                    p = item.parent()
                    while p:
                        p.setExpanded(True)
                        p = p.parent()
                    self.tree_dos.scrollToItem(item)
                    self._show_metadata_tree(item, 0)
                    break
                iterator += 1
        elif mod == "pencere" and hasattr(self, "list_pencere"):
            parent_id = entry.get("parent", "")
            self._pencere_doldur(parent_id)
            for i in range(self.list_pencere.count()):
                item = self.list_pencere.item(i)
                if item.data(Qt.UserRole) == did:
                    self.list_pencere.setCurrentItem(item)
                    self.list_pencere.scrollToItem(item)
                    self._show_metadata_pencere(item)
                    break

    # ── TODO ──────────────────────────────────────────────────────────────────
    def _build_todo(self):
        lay = QVBoxLayout(self.tab_todo); lay.setContentsMargins(24,24,24,24); lay.setSpacing(14)
        todo_list = self.p.get("todo_list",[])
        total = len(todo_list)
        done  = sum(1 for g in todo_list if g.get("completed"))
        late  = sum(1 for g in todo_list if not g.get("completed") and self._late(g.get("due_date","")))
        sr = QHBoxLayout(); sr.setSpacing(12)
        sr.addWidget(InfoCard("Toplam",    str(total)))
        sr.addWidget(InfoCard("Tamamlanan",str(done)))
        sr.addWidget(InfoCard("Gecikmiş",  str(late)))
        sr.addWidget(InfoCard("Bekleyen",  str(total-done)))
        lay.addLayout(sr)
        tb = QHBoxLayout()
        self.ent_todo_ara = QLineEdit(); self.ent_todo_ara.setPlaceholderText("Gorevlerde ara...")
        self.ent_todo_ara.textChanged.connect(self._todo_listele); tb.addWidget(self.ent_todo_ara); tb.addStretch()
        bk = make_btn("+ Kisi Ekle","btn_secondary"); bk.clicked.connect(self._kisi_ekle)
        be = make_btn("＋ Yeni Görev","btn_primary"); be.clicked.connect(self._todo_ekle)
        tb.addWidget(bk); tb.addWidget(be); lay.addLayout(tb)
        self.tree_todo = QTreeWidget(); self.tree_todo.setColumnCount(6)
        self.tree_todo.setHeaderLabels(["","Görev","Bitiş","Atanan / Yapan","Deney","Durum"])
        self.tree_todo.header().setSectionResizeMode(1, QHeaderView.Stretch)
        self.tree_todo.setColumnWidth(0,36); self.tree_todo.setColumnWidth(2,130); self.tree_todo.setColumnWidth(3,160)
        self.tree_todo.setColumnWidth(4,150); self.tree_todo.setColumnWidth(5,140)
        self.tree_todo.setAlternatingRowColors(True); self.tree_todo.itemDoubleClicked.connect(self._todo_tick)
        self.tree_todo.setContextMenuPolicy(Qt.CustomContextMenu); self.tree_todo.customContextMenuRequested.connect(self._todo_menu)
        SmoothScrollHelper.apply(self.tree_todo)
        lay.addWidget(self.tree_todo)
        self._build_onay_kuyrugu(lay)
        self._todo_listele()

    def _build_onay_kuyrugu(self, lay):
        """Liste altında 'Bekleyen Erteleme Talepleri' onay kuyruğu (Onayla/Reddet)."""
        t = _theme._CURRENT_THEME
        kutu = QFrame()
        kutu.setStyleSheet(
            f"QFrame {{ background-color: {t['bg2']}; border: 1px solid {t['border']}; "
            f"border-radius: 12px; }}"
        )
        v = QVBoxLayout(kutu); v.setContentsMargins(16, 12, 16, 14); v.setSpacing(8)
        bas = QHBoxLayout()
        bas.addWidget(make_label("⏳ Bekleyen Erteleme Talepleri", bold=True, size=14))
        bas.addStretch()
        self.lbl_onay_ipucu = make_label("", size=11)
        bas.addWidget(self.lbl_onay_ipucu)
        v.addLayout(bas)
        self.onay_govde = QVBoxLayout(); self.onay_govde.setSpacing(6)
        v.addLayout(self.onay_govde)
        lay.addWidget(kutu)
        self.onay_kutu = kutu
        self._onay_kuyrugu_yenile()

    def _onay_kuyrugu_yenile(self):
        """POSTPONE_PENDING + PENDING talepleri için Onayla/Reddet satırlarını kurar.

        Butonlar yalnız `kullanici_erteleme_onaylayabilir_mi` true ise tıklanabilir
        (deney sorumlusu / görevi oluşturan / talep üzerindeki onaylayıcı).
        """
        govde = getattr(self, "onay_govde", None)
        if govde is None:
            return
        while govde.count():
            parca = govde.takeAt(0)
            w = parca.widget()
            if w is not None:
                w.deleteLater()
                continue
            alt = parca.layout()
            if alt is None:
                continue
            while alt.count():
                ic = alt.takeAt(0)
                if ic.widget() is not None:
                    ic.widget().deleteLater()
            alt.deleteLater()

        t = _theme._CURRENT_THEME
        kim = aktif_kullanici_adi(getattr(self, "app", None))
        bekleyen = [
            g for g in gorevleri_sirala(self.p.get("todo_list", []))
            if gorev_durum_kodu(g) == "POSTPONE_PENDING"
            and (g.get("postpone_request") or {}).get("status") == "PENDING"
        ]
        if not bekleyen:
            lbl = make_label("Bekleyen erteleme talebi yok.", size=11, color=t["text3"])
            govde.addWidget(lbl)
            if getattr(self, "lbl_onay_ipucu", None):
                self.lbl_onay_ipucu.setText("")
            return

        if getattr(self, "lbl_onay_ipucu", None):
            self.lbl_onay_ipucu.setText(
                f"Aktif kullanıcı: {kim or '—'}" if kim
                else "⚠ Aktif kullanıcı adı bulunamadı — onay butonları devre dışı"
            )
            self.lbl_onay_ipucu.setStyleSheet(
                f"color: {t['text2'] if kim else t['danger']};"
            )

        for g in bekleyen:
            req = g.get("postpone_request") or {}
            satir = QFrame()
            satir.setStyleSheet(
                f"QFrame {{ background-color: {t['bg3']}; border: 1px solid {t['border']}; "
                f"border-radius: 8px; }}"
            )
            h = QHBoxLayout(satir); h.setContentsMargins(12, 8, 12, 8); h.setSpacing(8)
            metin = (
                f"{g.get('task', '')}  •  Talep: {req.get('requested_by') or '—'}  •  "
                f"{req.get('previous_date') or '—'} → {req.get('requested_date') or '—'}"
            )
            if req.get("reason"):
                metin += f"  •  Mazeret: {req['reason']}"
            lbl = make_label(metin, size=11); lbl.setWordWrap(True)
            h.addWidget(lbl, 1)

            deney = deney_bul(self.p, g.get("experiment_id"))
            yetki = bool(kim) and kullanici_erteleme_onaylayabilir_mi(g, deney, kim)
            b_onay = make_btn("✓ Onayla", "btn_primary")
            b_red = make_btn("✕ Reddet", "btn_danger")
            for b in (b_onay, b_red):
                b.setEnabled(bool(yetki))
                if not yetki:
                    b.setToolTip(
                        "Bu talebi yalnızca deney sorumlusu veya görevi atayan onaylayabilir. "
                        f"Aktif kullanıcı: {kim or '—'}"
                    )
                else:
                    b.setToolTip("")
                h.addWidget(b)
            gid = g.get("id")
            b_onay.clicked.connect(lambda _=False, gid=gid: self._talep_karari(gid, True))
            b_red.clicked.connect(lambda _=False, gid=gid: self._talep_karari(gid, False))
            govde.addWidget(satir)

    def _late(self, d):
        """Gecikme kontrolü — tüm tarih biçimlerini kabul eder (plan_date vb.)."""
        t = gorev_tarihi(d)
        if not t: return False
        return datetime.datetime.now() > t

    def _todo_listele(self):
        t = _theme._CURRENT_THEME
        self.tree_todo.setUpdatesEnabled(False)
        self.tree_todo.blockSignals(True)
        self.tree_todo.clear()
        ara = self.ent_todo_ara.text() if hasattr(self,"ent_todo_ara") else ""
        kendi_adim = _kendi_adim(self.app)
        for g in gorevleri_sirala(self.p.get("todo_list", [])):
            if ara and not esnek_eslesir_mi(ara, g["task"]): continue
            is_late = not g.get("completed") and self._late(g.get("due_date",""))
            durum   = "[v]" if g.get("completed") else ("[!]" if is_late else "[ ]")
            yapan   = g.get("completed_by","") if g.get("completed") else g.get("assigned_to","")
            yapan   = ", ".join(_gorev_adlari(yapan, kendi_adim))
            if not yapan: yapan = "-"
            # Deney rozeti: experiment_id → deney adı (yoksa "—")
            deney = deney_bul(self.p, g.get("experiment_id"))
            deney_ad = str(deney.get("ad") or "—") if deney else "—"
            # Tarih kolonu: bitiş yoksa plan tarihi (haftalık plan) gösterilir
            tarih = g.get("due_date") or g.get("plan_date") or "-"
            item = QTreeWidgetItem([durum, g["task"], str(tarih)[:16], yapan, deney_ad,
                                    gorev_durum_etiketi(g)])
            item.setData(0, Qt.UserRole, g["id"])
            if g.get("completed"):
                for c in range(6): item.setForeground(c, QColor(t["text3"]))
            elif is_late:
                item.setForeground(2, QColor(t["danger"]))
            if deney:
                item.setToolTip(4, f"Bağlı deney: {deney_ad}")
            # Durum etiketi her koşulda kendi renginde: POSTPONE_PENDING → amber
            item.setForeground(5, QColor(gorev_durum_renk(g)))
            item.setData(0, Qt.UserRole + 1, g)   # onay kuyruğu için tam kayıt
            self.tree_todo.addTopLevelItem(item)
        self.tree_todo.blockSignals(False)
        self.tree_todo.setUpdatesEnabled(True)
        # Onay kuyruğu da tazelensin (test/sahte panellerde yoksa atlanır)
        kuyruk = getattr(self, "_onay_kuyrugu_yenile", None)
        if callable(kuyruk):
            kuyruk()

    def _todo_ekle(self):
        dlg = TodoEkleDialog(
            self.app.get_user_display_name(), self,
            deneyler=self.p.get("deneyler") or self.p.get("experiments") or [],
        )
        if dlg.exec_() == QDialog.Accepted:
            d = dlg.data()
            if not d["task"]: ModernMessageBox.warning(self,"Hata","Görev boş olamaz!"); return
            plan_date = str(d.get("plan_date") or "").strip()
            if not plan_date and d.get("due_date"):
                plan_date = str(d["due_date"])[:10]
            g = {"id":str(uuid.uuid4())[:12],"task":d["task"],"due_date":d["due_date"],
                 "reminders":d["reminders"],
                 "assigned_to":_gorev_adlari(d["assigned_to"], _kendi_adim(self.app)),
                 # Haftalık planlayıcı alanları
                 "plan_date": plan_date,
                 "experiment_id": str(d.get("deney_id") or ""),
                 "task_status": "PLANNED",
                 "created_by": aktif_kullanici_adi(self.app),
                 "cancelled_by": None,
                 "postpone_request": None,
                 "completed":False,"completed_by":"","notified":[],
                 "updated_at":time.time()}
            self.p.setdefault("todo_list",[]).append(g)
            deney = deney_bul(self.p, g["experiment_id"])
            ek = f" — Deney: {deney.get('ad','')}" if deney else ""
            self.app.audit_log_ekle(self.p['id'], f"Görev eklendi: '{d['task']}'{ek}", action="GOREV_EKLENDI", target=d['task'])
            self.app._proje_guncelle_sync(self.p); self._todo_listele()

    def _todo_tick(self, item, _):
        gid = item.data(0, Qt.UserRole); g = next((x for x in self.p["todo_list"] if x["id"]==gid), None)
        if not g: return
        degisti = False
        if g["completed"]: g["completed"] = False; g["completed_by"] = ""; degisti = True
        else:
            dlg = KisiSorDialog(self.app.get_user_display_name(), self)
            if dlg.exec_() == QDialog.Accepted:
                sig = CFR21_SignatureDialog("Görevi Tamamlama", self.app.ayarlar, ayarlari_kaydet, self)
                if sig.exec_() != QDialog.Accepted: return
                g["completed"] = True
                tamamlayan = ", ".join(_gorev_adlari(dlg.secilen(), _kendi_adim(self.app)))
                g["completed_by"] = tamamlayan or "Belirtilmedi"
                self.app.audit_logger.log_action("GOREV_TAMAMLANDI", g["completed_by"], f"Görev: {g['task']}")
                self.app.audit_log_ekle(self.p['id'], f"Görev tamamlandı: '{g['task']}'", action="GOREV_TAMAMLANDI", target=g['task'])
                degisti = True
        if not degisti: return  # degisiklik yoksa updated_at de degismez (LWW karismasin)
        # planner_logic.gorev_durumu_degistir ile aynı durum geçişi (eski "tamamla"
        # akışı kişi/imza sorarak ilerlediği için yetki kapısı burada çalışmaz);
        # bekleyen erteleme talebi zaten sonuçlandırılmış sayılır.
        g["task_status"] = "DONE" if g["completed"] else "PLANNED"
        g["cancelled_by"] = None
        g["updated_at"] = time.time()  # gorev bazli merge damgasi (Ana Boşluk #3)
        self.app._proje_guncelle_sync(self.p); self._todo_listele()

    def _todo_menu(self, pos):
        item = self.tree_todo.itemAt(pos)
        if not item: return
        gid = item.data(0, Qt.UserRole)
        g = next((x for x in self.p.get("todo_list", []) if x.get("id") == gid), None)
        kim = aktif_kullanici_adi(self.app)
        atanmis = bool(g) and kullanici_goreve_atanmis_mi(g, kim)
        bekleyen = bool(g) and gorev_durum_kodu(g) == "POSTPONE_PENDING"

        menu = QMenu(self); menu.setStyleSheet(get_style())
        a_tick = menu.addAction("Tamamlandi / Geri Al")
        menu.addSeparator()
        # Yetki kapıları: durum/erteleme yalnız göreve ATANAN kullanıcıda aktif
        a_ertele = menu.addAction("Ertele… (talep gönder)")
        a_iptal = menu.addAction("İptal Et")
        a_ertele.setEnabled(bool(atanmis and not bekleyen))
        a_iptal.setEnabled(bool(atanmis))
        if not atanmis:
            bilgi = (f"Aktif kullanıcı: {kim or '—'} — yalnız göreve atanan "
                     "araştırmacılar durum değiştirebilir / erteleyebilir.")
        elif bekleyen:
            bilgi = "Bekleyen erteleme talebi var; kararı onay kuyruğundan verin."
        else:
            bilgi = ""
        if bilgi:
            a_ertele.setToolTip(bilgi); a_iptal.setToolTip(bilgi)
        menu.addSeparator()
        a_del = menu.addAction("Sil")
        act = menu.exec_(self.tree_todo.viewport().mapToGlobal(pos))
        if act == a_tick: self._todo_tick(item, None)
        elif act == a_ertele: self._todo_ertele(g)
        elif act == a_iptal: self._todo_iptal(g)
        elif act == a_del: self._todo_sil(item)

    # ── ERTELEME ONAY AKIŞI (planner_logic) ──────────────────────────────────
    def _todo_ertele(self, g):
        """Göreve atanan kullanıcı yeni tarih + mazeret ile erteleme talebi açar."""
        if not g:
            return
        kim = aktif_kullanici_adi(self.app)
        if not kullanici_goreve_atanmis_mi(g, kim):
            ModernMessageBox.warning(
                self, "Yetki Yok",
                "Yalnızca göreve atanan araştırmacılar erteleme talep edebilir.\n"
                f"Aktif kullanıcı: {kim or '—'}",
            )
            return
        dlg = ErtelemeDialog(g, self)
        if dlg.exec_() != QDialog.Accepted:
            return
        d = dlg.data()
        hata = erteleme_talebi_uygula(self.app, self.p, g, kim, d["yeni_tarih"], d["neden"])
        if hata:
            ModernMessageBox.warning(self, "Erteleme Talebi", hata)
            return
        ModernMessageBox.information(
            self, "Talep Gönderildi",
            "Erteleme talebiniz onay için iletildi.\n"
            "Tarih, onaylanana kadar görevde değişmez.",
        )
        self._todo_listele()

    def _todo_iptal(self, g):
        """Göreve atanan kullanıcı görevi CANCELLED yapar (planner_logic ile)."""
        if not g:
            return
        if ModernMessageBox.question(
            self, "İptal Et", "Bu görev iptal edilsin mi? (Durum: İptal)",
            QMessageBox.Yes | QMessageBox.No,
        ) != QMessageBox.Yes:
            return
        kim = aktif_kullanici_adi(self.app)
        hata = gorev_durum_uygula(self.app, self.p, g, "CANCELLED", kim)
        if hata:
            ModernMessageBox.warning(self, "İptal Edilemedi", hata)
            return
        self._todo_listele()

    def _talep_karari(self, gid, onayla):
        """Onay kuyruğundaki Onayla/Reddet — yalnız yetkili kullanıcı çalışır."""
        g = next((x for x in self.p.get("todo_list", []) if x.get("id") == gid), None)
        if not g:
            return
        kim = aktif_kullanici_adi(self.app)
        hata = talep_kararini_uygula(self.app, self.p, g, kim, onayla)
        if hata:
            ModernMessageBox.warning(self, "Talep Kararı", hata)
            return
        ModernMessageBox.information(
            self, "Talep Sonuçlandı",
            (f"'{g.get('task', '')}' görevi yeni tarihe ertelendi: "
             f"{g.get('plan_date') or '—'}" if onayla
             else f"'{g.get('task', '')}' görevi eski tarihinde kaldı."),
        )
        self._todo_listele()

    def _todo_sil(self, item):
        gid = item.data(0, Qt.UserRole)
        if ModernMessageBox.question(self,"Sil","Bu görev silinsin mi?",QMessageBox.Yes|QMessageBox.No) == QMessageBox.Yes:
            silinen = next((g["task"] for g in self.p.get("todo_list",[]) if g["id"] == gid), "Görev")
            # Silme tombstone'u: paylasimli projede gorev baska makinede geri gelmesin
            if gid:
                dl = self.p.setdefault("deleted_todo_ids", [])
                if gid not in dl:
                    dl.append(gid)
            self.p["todo_list"] = [g for g in self.p["todo_list"] if g["id"] != gid]
            self.app.audit_log_ekle(self.p['id'], f"Görev silindi: '{silinen}'", action="GOREV_SILINDI", target=silinen)
            self.app._proje_guncelle_sync(self.p); self._todo_listele()

    def _kisi_ekle(self):
        ad, ok = QInputDialog.getText(self,"Kişi Ekle","Ad:")
        if ok and ad: self.p["arastirmacilar"] += f", {ad}"; self.app._proje_guncelle_sync(self.p)

    def _paylas(self):
        if not self.p.get("drive_id"): ModernMessageBox.warning(self,"Uyarı","Proje henüz buluta yüklenmedi."); return
        email, ok = QInputDialog.getText(self,"Paylaş","Google E-Posta:")
        if ok and "@" in email:
            try:
                req = self.app.drive.service.permissions().create(
                    fileId=self.p["drive_id"], body={"type":"user","role":"writer","emailAddress":email}
                )
                self.app.drive._execute_with_timeout(req, timeout_seconds=30)
                ModernMessageBox.information(self,"Başarılı",f"{email} ile paylaşıldı.")
            except Exception as e: ModernMessageBox.warning(self,"Hata",str(e))

    def _generate_abstract(self):
        """Projenin tüm verilerini toplayıp Darwin'e göndererek 250 kelimelik Abstract üretir."""
        context = AbstractGenerator.collect_project_data(self.p)
        if len(context) < 50:
            ModernMessageBox.warning(self, "Yetersiz Veri", "Özet üretmek için yeterli proje verisi yok.\nLab defterine not ekleyin veya analiz çalıştırın.")
            return
        prompt = AbstractGenerator.build_abstract_prompt(context)
        ModernMessageBox.information(self, "Özet Üretiliyor", "Darwin'e akademik özet talimatı gönderildi.\nDarwin sekmesinden sonucu görebilirsiniz.")
        self.app.on_labmate_query(prompt)

    def _export_latex(self):
        """Proje verilerini Overleaf uyumlu .tex dosyasına dışa aktarır."""
        default_name = f"{self.p.get('ad','proje').replace(' ','_')}_export.tex"
        output_path, _ = QFileDialog.getSaveFileName(self, "LaTeX Dosyasını Kaydet", default_name, "LaTeX Dosyaları (*.tex)")
        if not output_path:
            return
        try:
            user_profile = {
                "name": self.app.ayarlar.get("user_name", ""),
                "title": self.app.ayarlar.get("user_title", ""),
                "institute": self.app.ayarlar.get("user_institute", ""),
                "orcid": self.app.ayarlar.get("user_orcid", "")
            }
            LaTeXExporter.export(self.p, output_path, user_profile)
            self.app.audit_log_ekle(self.p.get('id'), f"LaTeX Dışa Aktarıldı: {os.path.basename(output_path)}", action="DOSYA_OLUSTURMA", target=os.path.basename(output_path))
            reply = ModernMessageBox.question(self, "LaTeX Dışa Aktarıldı",
                f"Proje başarıyla .tex formatına aktarıldı!\n\nDosya: {output_path}\n\nBu dosyayı şimdi LabMate LaTeX Editöründe açmak ister misiniz?",
                QMessageBox.Yes | QMessageBox.No)
            if reply == QMessageBox.Yes:
                self._dosya_ac_yol(output_path)
        except Exception as e:
            import traceback
            err_msg = traceback.format_exc()
            ModernMessageBox.warning(self, "Hata", f"LaTeX dışa aktarma veya açma hatası:\n{e}\n\nDetay:\n{err_msg}")

    # ── LAB DEFTERİ ───────────────────────────────────────────────────────────
    def _build_defter(self):
        lay = QVBoxLayout(self.tab_def); lay.setContentsMargins(24,24,24,24); lay.setSpacing(12)
        tb = QHBoxLayout(); self.ent_def_ara = QLineEdit(); self.ent_def_ara.setPlaceholderText("Notlarda ara...")
        self.ent_def_ara.textChanged.connect(self._def_listele); tb.addWidget(self.ent_def_ara); tb.addStretch()
        be_audio = make_btn("＋ Harici Ses", "btn_secondary"); be_audio.clicked.connect(self._harici_ses_yukle); tb.addWidget(be_audio)
        be = make_btn("＋ Not / Ses Ekle","btn_primary"); be.clicked.connect(self._not_ekle); tb.addWidget(be); lay.addLayout(tb)
        self.tree_def = QTreeWidget(); self.tree_def.setColumnCount(3); self.tree_def.setHeaderLabels(["Tarih","Kimler","Not"])
        self.tree_def.header().setSectionResizeMode(2, QHeaderView.Stretch)
        self.tree_def.setColumnWidth(0,140); self.tree_def.setColumnWidth(1,150)
        self.tree_def.setAlternatingRowColors(True); self.tree_def.setContextMenuPolicy(Qt.CustomContextMenu)
        self.tree_def.customContextMenuRequested.connect(self._def_menu)
        lay.addWidget(self.tree_def); self._def_listele()

    def _def_listele(self):
        self.tree_def.clear(); ara = self.ent_def_ara.text() if hasattr(self,"ent_def_ara") else ""; t = _theme._CURRENT_THEME
        for n in reversed(self.p.get("lab_defteri",[])):
            if ara and not esnek_eslesir_mi(ara, n["icerik"]): continue
            item = QTreeWidgetItem([n.get("tarih",""),n.get("kimler",""),n["icerik"][:120]])
            if n["icerik"].startswith("[Sesli Not]"): item.setForeground(2, QColor(t["accent"]))
            if n.get("is_emergency") or "🚨 [ACİL DURUM]" in n["icerik"]:
                item.setBackground(0, QColor("#ff4d4d")); item.setForeground(0, QColor("white"))
                item.setBackground(1, QColor("#ff4d4d")); item.setForeground(1, QColor("white"))
                item.setBackground(2, QColor("#ff4d4d")); item.setForeground(2, QColor("white"))
            self.tree_def.addTopLevelItem(item)

    def _not_ekle(self):
        secim = CokluOnayDialog.sor(
            self, "Lab Defteri", "Ne eklemek istersiniz?",
            [
                {"metin": "İptal", "deger": "iptal", "renk": "#4B5563"},
                {"metin": "Not / Ses", "deger": "not", "renk": "#60A5FA"},
                {"metin": "Prosedür Ekle", "deger": "prosedur", "renk": "#4fdbc8"},
            ],
        )
        if secim == "prosedur":
            self._def_prosedur_ekle()
            return
        if secim != "not":
            return
        dlg = NotEkleDialog(self.app.get_user_display_name(),self._prompt,self.p,self.app.whisper_mgr,self.app,self)
        if dlg.exec_() == QDialog.Accepted:
            tarih, kim, icerik = dlg.get_data()
            if icerik: 
                sig = CFR21_SignatureDialog("Lab Defterine Not Ekleme", self.app.ayarlar, ayarlari_kaydet, self)
                if sig.exec_() != QDialog.Accepted: return
                self.p["lab_defteri"].append({"tarih":tarih,"kimler":kim,"icerik":icerik})
                self.app.audit_logger.log_action("NOT_EKLENDI", kim, f"Not eklendi: {tarih}")
                icerik_kisa = icerik[:30] + ("..." if len(icerik) > 30 else "")
                self.app.audit_log_ekle(self.p['id'], f"Lab defterine not eklendi: '{icerik_kisa}'", action="NOT_EKLENDI", target=tarih)
                self.app._proje_guncelle_sync(self.p); self._def_listele()

    def _def_prosedur_ekle(self):
        """Seçilen prosedürü deftere ek (QInputDialog → Guncelle → stok sorusu)."""
        prosedurler = [pr for pr in (self.p.get("prosedur_listesi") or []) if isinstance(pr, dict)]
        if not prosedurler:
            ModernMessageBox.information(self, "Lab Defteri", "Bu projede tanımlı prosedür yok.")
            return
        adlar = [str(pr.get("ad") or "") for pr in prosedurler]
        secim, ok = QInputDialog.getItem(self, "Prosedür Ekle", "Prosedür:", adlar, 0, False)
        if not ok or not secim:
            return
        kayit = next((pr for pr in prosedurler if str(pr.get("ad") or "") == secim), None)
        if kayit is None:
            return
        dlg = ProsedurGuncelleDialog(kayit, self)
        if dlg.exec_() != QDialog.Accepted:
            return
        guncel = dlg.get_data()
        if not guncel.get("ad"):
            return
        malzemeler = pros_adim_malzemeleri(guncel)
        gorulen = set()
        tek = []
        for m in malzemeler:
            if not isinstance(m, dict):
                continue
            eid_m = str(m.get("env_id") or m.get("eid") or "")
            if eid_m:
                if eid_m in gorulen:
                    continue
                gorulen.add(eid_m)
            tek.append(m)
        malzemeler = tek
        secim2 = CokluOnayDialog.sor(
            self, "Stok Düşme", "Malzemeler envanterden düşsün mü?",
            [
                {"metin": "Hayır", "deger": False, "renk": "#4B5563"},
                {"metin": "Evet", "deger": True, "renk": "#4fdbc8"},
            ],
        )
        pros_ad = str(guncel.get("ad") or "")
        label = f"Prosedür: {pros_ad}"
        ek = {"type": "prosedur", "id": pros_ad, "label": label}
        icerik = None
        if secim2:
            sonuclar = stok_dus(self.app, self.p.get("id"), malzemeler)
            ek["stok_dus"] = True
            ek["stok_dustu"] = True
            ek["guncel_malzemeler"] = malzemeler
            ek["stok_dus_kayit"] = {
                "tarih": str(datetime.date.today()),
                "ozet": stok_ozet_metin(sonuclar, malzemeler),
            }
        else:
            ek["stok_dus"] = False
            icerik = pros_icerik_uret(guncel.get("adimlar") or [])
        kim = self.app.get_user_display_name()
        tarih = str(datetime.date.today())
        yeni = {"tarih": tarih, "kimler": kim, "icerik": icerik or "", "ekler": [ek]}
        sig = CFR21_SignatureDialog("Lab Defterine Prosedür Ekleme", self.app.ayarlar, ayarlari_kaydet, self)
        if sig.exec_() != QDialog.Accepted:
            return
        self.p.setdefault("lab_defteri", []).append(yeni)
        self.app.audit_log_ekle(
            self.p["id"], f"Lab defterine prosedür eklendi: '{pros_ad}'",
            action="NOT_EKLENDI", target=pros_ad,
        )
        self.app._proje_guncelle_sync(self.p)
        self._def_listele()

    def _harici_ses_yukle(self):
        fp, _ = QFileDialog.getOpenFileName(self, "Harici Ses Dosyası Seç", "", "Ses Dosyaları (*.wav *.mp3 *.m4a)")
        if not fp: return
        
        def _process():
            if not self.app.whisper_mgr.yukle():
                sistem_bildirimi("LabMate", "Whisper modeli yüklenemedi.")
                return
            prompt = self._prompt()
            yazi = self.app.whisper_mgr.transcribe_file(fp, prompt)
            
            if not yazi.startswith("HATA"):
                def update_ui():
                    self.p.setdefault("lab_defteri",[]).append({
                        "tarih": datetime.datetime.now().strftime("%d.%m.%Y %H:%M:%S"),
                        "kimler": "Harici Dosya (Whisper)", 
                        "icerik": f"[Sesli Not]: {yazi}"
                    })
                    yazi_kisa = yazi[:30] + ("..." if len(yazi) > 30 else "")
                    self.app.audit_log_ekle(self.p['id'], f"Lab defterine harici ses notu eklendi: '{yazi_kisa}'", action="NOT_EKLENDI", target="Harici Ses")
                    self.app._proje_guncelle_sync(self.p)
                    self._def_listele()
                    sistem_bildirimi("Çeviri Tamamlandı", f"{self.p.get('ad','')} — harici ses eklendi.")
                QTimer.singleShot(0, update_ui)
                
            try: self.app.active_bg.remove(threading.current_thread())
            except Exception: pass
            
        t = threading.Thread(target=_process, daemon=True)
        self.app.active_bg.append(t); t.start()
        ModernMessageBox.information(self, "Laboratuvar Koordinatörü", "Ses dosyası arka planda Lab Defterinize çevriliyor.\nBittiğinde bildirim alacaksınız.")

    def _def_menu(self, pos):
        item = self.tree_def.itemAt(pos)
        if not item: return
        tarih = item.text(0)
        target = next((n for n in self.p.get("lab_defteri", []) if n.get("tarih") == tarih), None)
        if target and target.get("undeletable"):
            ModernMessageBox.warning(self, "Hata", "Bu girdi silinemez (Acil Durum / Sistem)!")
            return
        menu = QMenu(self); menu.setStyleSheet(get_style()); a_del = menu.addAction("Sil")
        if menu.exec_(self.tree_def.viewport().mapToGlobal(pos)) == a_del:
            self.p["lab_defteri"] = [n for n in self.p["lab_defteri"] if n.get("tarih") != tarih]
            self.app.audit_log_ekle(self.p['id'], f"Lab defteri notu silindi: '{tarih}'.", action="NOT_SILINDI", target=tarih)
            self.app._proje_guncelle_sync(self.p); self._def_listele()

    def _prompt(self):
        k = {"Bertan","laboratuvar","analiz","deney"}
        for pr in self.p.get("prosedur_listesi",[]):
            if pr.get("ad"): k.add(pr["ad"])
            for m in pr.get("malzemeler",[]): m.get("name") and k.add(m["name"])
        return ", ".join(k)

    # ── PROSEDÜRLER ───────────────────────────────────────────────────────────
    def _build_pros(self):
        lay = QVBoxLayout(self.tab_pro); lay.setContentsMargins(24,24,24,24); lay.setSpacing(12)
        tb = QHBoxLayout(); self.ent_pro_ara = QLineEdit(); self.ent_pro_ara.setPlaceholderText("Prosedürlerde ara...")
        self.ent_pro_ara.textChanged.connect(self._pros_listele); tb.addWidget(self.ent_pro_ara); tb.addStretch()
        be = make_btn("＋ Prosedür Ekle","btn_primary"); be.clicked.connect(lambda: self._pros_popup()); tb.addWidget(be)
        b_qr_ice = make_btn("⬇ QR İçe Aktar", "btn_secondary"); b_qr_ice.clicked.connect(self._pros_qr_ice_aktar); tb.addWidget(b_qr_ice); lay.addLayout(tb)
        self.tree_pro = QTreeWidget(); self.tree_pro.setColumnCount(2); self.tree_pro.setHeaderLabels(["Prosedür Adı","Son Güncelleme"])
        self.tree_pro.header().setSectionResizeMode(0, QHeaderView.Stretch); self.tree_pro.setColumnWidth(1,160)
        self.tree_pro.setAlternatingRowColors(True); self.tree_pro.itemDoubleClicked.connect(self._pros_duzenle)
        self.tree_pro.setContextMenuPolicy(Qt.CustomContextMenu); self.tree_pro.customContextMenuRequested.connect(self._pros_menu)
        SmoothScrollHelper.apply(self.tree_pro)
        lay.addWidget(self.tree_pro); self._pros_listele()

    def _get_prosedur_listesi(self):
        ham_adaylar = []
        for key in ("prosedur_listesi", "procedures", "prosedurler"):
            val = self.p.get(key)
            if isinstance(val, list):
                ham_adaylar.extend(val)
        for d in (self.p.get("deneyler") or self.p.get("experiments") or []):
            if isinstance(d, dict):
                for key in ("prosedur_listesi", "procedures"):
                    val = d.get(key)
                    if isinstance(val, list):
                        ham_adaylar.extend(val)
        
        plist = []
        gorulen = set()
        for pr in ham_adaylar:
            if not isinstance(pr, dict):
                continue
            pr_id = str(pr.get("id") or "").strip()
            pr_ad = str(pr.get("ad") or pr.get("name") or pr.get("title") or "").strip()
            if not pr_id and not pr_ad:
                continue
            k = pr_id if pr_id else pr_ad
            if k in gorulen:
                continue
            gorulen.add(k)
            c = dict(pr)
            if not c.get("ad") and pr_ad:
                c["ad"] = pr_ad
            plist.append(c)
        self.p["prosedur_listesi"] = plist
        self.p["procedures"] = list(plist)
        return plist

    def _pros_listele(self):
        self.tree_pro.setUpdatesEnabled(False)
        self.tree_pro.blockSignals(True)
        self.tree_pro.clear()
        ara = self.ent_pro_ara.text() if hasattr(self,"ent_pro_ara") else ""
        for i, p in enumerate(self._get_prosedur_listesi()):
            if ara and not esnek_eslesir_mi(ara, p.get("ad","")): continue
            item = QTreeWidgetItem([p.get("ad",""),p.get("son_guncelleme","")])
            item.setData(0, Qt.UserRole, i)
            self.tree_pro.addTopLevelItem(item)
        self.tree_pro.blockSignals(False)
        self.tree_pro.setUpdatesEnabled(True)

    def _pros_popup(self, veri=None, idx=None):
        dlg = ProsedurDialog(self.p, veri, idx, self)
        if dlg.exec_() == QDialog.Accepted:
            data = dlg.get_data()
            if not data["ad"]: ModernMessageBox.warning(self,"Hata","Ad giriniz!"); return
            islem = "PROSEDUR_GUNCELLEME" if idx is not None else "PROSEDUR_EKLENDI"
            prosedurler = self._get_prosedur_listesi()
            if idx is not None and idx < len(prosedurler):
                prosedurler[idx] = data
            else:
                prosedurler.append(data)
            self.p["prosedur_listesi"] = prosedurler
            self.p["procedures"] = list(prosedurler)
            self.app.audit_log_ekle(self.p['id'], f"Prosedür kaydedildi: '{data['ad']}'", action=islem, target=data['ad'])
            self.app._proje_guncelle_sync(self.p); self._pros_listele()

    def _pros_duzenle(self, item, _):
        idx = item.data(0, Qt.UserRole)
        prosedurler = self._get_prosedur_listesi()
        if idx is None:
            ad = item.text(0)
            for i, p in enumerate(prosedurler):
                if p.get("ad") == ad: idx = i; break
        if idx is None or idx >= len(prosedurler): return
        p = prosedurler[idx]
        self._pros_popup(p, idx)

    def _pros_menu(self, pos):
        item = self.tree_pro.itemAt(pos)
        if not item: return
        menu = QMenu(self); menu.setStyleSheet(get_style())
        a_calistir = menu.addAction("▶ Çalıştır")
        a_qr = menu.addAction("QR ile Paylaş")
        a_del = menu.addAction("Sil")
        act = menu.exec_(self.tree_pro.viewport().mapToGlobal(pos))
        prosedurler = self._get_prosedur_listesi()
        if act == a_del:
            idx = item.data(0, Qt.UserRole)
            ad = item.text(0)
            if idx is None or idx >= len(prosedurler):
                prosedurler = [p for p in prosedurler if p.get("ad") != ad]
            else:
                prosedurler.pop(idx)
            self.p["prosedur_listesi"] = prosedurler
            self.p["procedures"] = list(prosedurler)
            self.app.audit_log_ekle(self.p['id'], f"Prosedür silindi: '{ad}'", action="PROSEDUR_SILME", target=ad)
            self.app._proje_guncelle_sync(self.p); self._pros_listele()
        elif act == a_qr:
            idx = item.data(0, Qt.UserRole)
            if idx is None or idx >= len(prosedurler):
                for i, p in enumerate(prosedurler):
                    if p.get("ad") == item.text(0): idx = i; break
            if idx is None or idx >= len(prosedurler): return
            dlg = ProsedurQrPaylasDialog(prosedurler[idx], self)
            dlg.exec_()
        elif act == a_calistir:
            idx = item.data(0, Qt.UserRole)
            if idx is None:
                for i, p in enumerate(prosedurler):
                    if p.get("ad") == item.text(0): idx = i; break
            if idx is None: return
            self._pros_baslat(idx)

    def _pros_qr_ice_aktar(self):
        dlg = ProsedurQrIcerAktarDialog(self)
        if dlg.exec_() != QDialog.Accepted:
            return
        data = dlg.get_data()
        if not isinstance(data, dict) or not data.get("ad"):
            return
        prosedurler = self._get_prosedur_listesi()
        prosedurler.append(data)
        self.p["prosedur_listesi"] = prosedurler
        self.p["procedures"] = list(prosedurler)
        self.app.audit_log_ekle(
            self.p['id'], f"Prosedür QR'dan içe aktarıldı: '{data['ad']}'",
            action="PROSEDUR_ICE_AKTARILDI", target=data['ad'],
        )
        self.app._proje_guncelle_sync(self.p)
        self._pros_listele()

    def _pros_baslat(self, idx):
        prosedurler = self._get_prosedur_listesi()
        if idx is None or idx >= len(prosedurler): return
        kayit = prosedurler[idx]
        secim = CokluOnayDialog.sor(
            self, "Güncelleme", "Güncelleme yapmak ister misiniz?",
            [
                {"metin": "Hayır", "deger": False, "renk": "#4B5563"},
                {"metin": "Evet", "deger": True, "renk": "#4fdbc8"},
            ],
        )
        if secim is None:
            return
        if not secim:
            self._pros_run_kontrollu_baslat(kayit)
            return
        dlg = ProsedurGuncelleDialog(kayit, self)
        if dlg.exec_() != QDialog.Accepted:
            return
        guncel = dlg.get_data()
        if not guncel.get("ad"):
            ModernMessageBox.warning(self, "Hata", "Ad giriniz!")
            return
        secim2 = CokluOnayDialog.sor(
            self, "Kaydetme", "Bu güncelleme tek seferlik mi, prosedüre kaydedilsin mi?",
            [
                {"metin": "İptal", "deger": "iptal", "renk": "#4B5563"},
                {"metin": "Tek Seferlik", "deger": "tek", "renk": "#facc15"},
                {"metin": "Prosedüre Kaydet", "deger": "kalici", "renk": "#4fdbc8"},
            ],
        )
        if secim2 == "iptal" or secim2 is None:
            return
        if secim2 == "kalici":
            guncel["bagli_deney_id"] = guncel.get("bagli_deney_id", kayit.get("bagli_deney_id"))
            if idx is not None:
                self.p["prosedur_listesi"][idx] = guncel
            self.app.audit_log_ekle(self.p['id'], f"Prosedür güncellendi: '{guncel.get('ad','')}'", action="PROSEDUR_GUNCELLEME", target=guncel.get("ad",""))
            self.app._proje_guncelle_sync(self.p)
            self._pros_listele()
        self._pros_run_kontrollu_baslat(guncel)

    def _pros_run_kontrollu_baslat(self, kopya):
        malzemeler = pros_adim_malzemeleri(kopya)
        sorunlar = pros_durum_kontrol(malzemeler, gorunur_env_kayitlar(self.app))
        if sorunlar:
            satirlar = "\n".join("• " + s.get("detay","") for s in sorunlar)
            devam = CokluOnayDialog.sor(
                self, "Envanter Uyarısı",
                "Şu malzemeler envanterde bitmiş/az:\n" + satirlar + "\n\nYine de başlatılsın mı?",
                [
                    {"metin": "Hayır", "deger": False, "renk": "#4B5563"},
                    {"metin": "Evet, Başlat", "deger": True, "renk": "#ff5451"},
                ],
            )
            if not devam:
                return
        dlg = ProsedurRunDialog(kopya, self.p.get("id"), self.app, self)
        dlg.exec_()
        self._env_listele()

    # ── DENEYLER ──────────────────────────────────────────────────────────────
    def _deney_kaynagi(self):
        """Deney listesini experiments fallback'iyle dondurur.

        Returns:
            (liste, key): Veri tutan liste ve onun anahtari ("deneyler"/"experiments").
            Hicbir anahtar yoksa ([], "deneyler") doner; yazma noktalari key uzerinden
            geri yazar (yoksa "deneyler" olusturulur).
        """
        liste = self.p.get("deneyler")
        if isinstance(liste, list) and liste:
            return liste, "deneyler"
        liste = self.p.get("experiments")
        if isinstance(liste, list) and liste:
            return liste, "experiments"
        if isinstance(self.p.get("deneyler"), list):
            return self.p["deneyler"], "deneyler"
        if isinstance(self.p.get("experiments"), list):
            return self.p["experiments"], "experiments"
        return [], "deneyler"

    def _build_deneyler(self):
        from PyQt5.QtWidgets import QStackedWidget
        lay = QVBoxLayout(self.tab_deney); lay.setContentsMargins(0,0,0,0)
        self.deney_stack = AnimatedStackedWidget(); lay.addWidget(self.deney_stack)
        
        self.page_deney_list = QWidget(); self.deney_stack.addWidget(self.page_deney_list)
        l_lay = QVBoxLayout(self.page_deney_list); l_lay.setContentsMargins(24,24,24,24); l_lay.setSpacing(12)
        tb = QHBoxLayout(); self.ent_deney_ara = QLineEdit(); self.ent_deney_ara.setPlaceholderText("Deneylerde ara...")
        self.ent_deney_ara.textChanged.connect(self._deney_listele); tb.addWidget(self.ent_deney_ara); tb.addStretch()
        be = make_btn("＋ Yeni Deney","btn_primary"); be.clicked.connect(lambda: self._deney_ekle()); tb.addWidget(be); l_lay.addLayout(tb)
        self.tree_deney = QTreeWidget(); self.tree_deney.setColumnCount(4)
        self.tree_deney.setHeaderLabels(["Deney Adı", "Sorumlu", "Durum", "Tarih"])
        self.tree_deney.header().setSectionResizeMode(0, QHeaderView.Stretch); self.tree_deney.setAlternatingRowColors(True)
        self.tree_deney.setColumnWidth(1, 150); self.tree_deney.setColumnWidth(2, 120)
        self.tree_deney.itemDoubleClicked.connect(self._deney_ac)
        self.tree_deney.setContextMenuPolicy(Qt.CustomContextMenu)
        self.tree_deney.customContextMenuRequested.connect(self._deney_menu)
        SmoothScrollHelper.apply(self.tree_deney)
        l_lay.addWidget(self.tree_deney); self._deney_listele()

        self.page_deney_detay = QWidget(); self.deney_stack.addWidget(self.page_deney_detay)
        self.detay_lay = QVBoxLayout(self.page_deney_detay); self.detay_lay.setContentsMargins(0,0,0,0)

    def _deney_menu(self, pos):
        item = self.tree_deney.itemAt(pos)
        if not item: return
        menu = QMenu(self); menu.setStyleSheet(get_style())
        a_duzenle = menu.addAction("Düzenle")
        menu.addSeparator()
        a_aktif = menu.addAction("Aktif Hale Getir")
        a_durdur = menu.addAction("Durdurulmuş Hale Getir")
        a_iptal = menu.addAction("İptal Edilmiş Hale Getir")
        a_tamam = menu.addAction("Tamamlanmış Hale Getir")
        menu.addSeparator()
        a_sil = menu.addAction("Sil")
        
        act = menu.exec_(self.tree_deney.viewport().mapToGlobal(pos))
        if not act: return
        ad = item.text(0)
        deney_id = item.data(0, Qt.UserRole)
        deneyler, deney_key = self._deney_kaynagi()
        if act == a_sil:
            if ModernMessageBox.question(self,"Sil","Bu deney silinsin mi?",QMessageBox.Yes|QMessageBox.No) == QMessageBox.Yes:
                if deney_id is not None:
                    # id ile tek kayit sil (ad-temelli silme yanlis kayit silebilirdi)
                    self.p[deney_key] = [d for d in deneyler if d.get("id") != deney_id]
                else:
                    # id'siz eski kayit: ad ile ilk esleseni sil (None==None yanlis eslesmesin)
                    kalan = []; silindi = False
                    for d in deneyler:
                        if not silindi and d.get("ad") == ad:
                            silindi = True; continue
                        kalan.append(d)
                    self.p[deney_key] = kalan
                self.app.audit_log_ekle(self.p['id'], f"Deney silindi: '{ad}'", action="DENEY_SILINDI", target=ad)
        elif act == a_duzenle:
            # Sorumlu + durum düzenleme (DeneyDuzenleDialog) — id ile hedef kaydı bul
            d = next((x for x in deneyler if (deney_id is not None and x.get("id") == deney_id) or (deney_id is None and x.get("ad") == ad)), None)
            if d:
                uyeler = self.p.get("uyeler") or string_to_uyeler(self.p.get("arastirmacilar", ""))
                dlg = DeneyDuzenleDialog(d, uyeler, self)
                if dlg.exec_() == QDialog.Accepted:
                    data = dlg.get_data()
                    eski_durum = d.get("durum", "ACTIVE"); eski_sorumlu = d.get("sorumlu", "")
                    if eski_sorumlu != data["sorumlu"] or eski_durum != data["durum"]:
                        d["sorumlu"] = data["sorumlu"]; d["durum"] = data["durum"]
                        self.app.audit_log_ekle(
                            self.p['id'],
                            f"Deney '{ad}' düzenlendi: sorumlu='{data['sorumlu'] or '—'}', durum {eski_durum} -> {data['durum']}",
                            action="DENEY_DUZENLENDI", target=ad,
                        )
                        self.app._proje_guncelle_sync(self.p)
            self._deney_listele()
            return
        else:
            for d in deneyler:
                if (deney_id is not None and d.get("id") == deney_id) or (deney_id is None and d.get("ad") == ad):
                    eski_durum = d.get("durum", "ACTIVE")
                    if act == a_aktif: d["durum"] = "ACTIVE"
                    elif act == a_durdur: d["durum"] = "PAUSED"
                    elif act == a_iptal: d["durum"] = "CANCELLED"
                    elif act == a_tamam: d["durum"] = "COMPLETED"
                    self.app.audit_log_ekle(self.p['id'], f"Deney '{ad}' durumu değiştirildi: {eski_durum} -> {d['durum']}", action="DENEY_DURUM_DEGISTI", target=ad)
                    break
        self.app._proje_guncelle_sync(self.p)
        self._deney_listele()

    def _deney_listele(self):
        self.tree_deney.clear(); ara = self.ent_deney_ara.text()
        deneyler, _ = self._deney_kaynagi()
        for d in deneyler:
            # Genis arama: ad + sorumlu + arastirmacilar tek birlesik alanda
            # (satir boyunca union); tek kelimeli sorgularda eski "ad" aramasinin
            # ust kumesi oldugu icin mevcut "veya" davranisi korunur.
            arastirmacilar = d.get("arastirmacilar") or ""
            if isinstance(arastirmacilar, (list, tuple)):
                arastirmacilar = ", ".join(str(x) for x in arastirmacilar)
            if ara and not esnek_eslesir_mi(ara, d.get("ad",""),
                                            d.get("sorumlu",""), arastirmacilar):
                continue
            tarih_str = f"Başlangıç: {d.get('tarih','')} | Bitiş: {d.get('planlananBitis','')}"
            durum = d.get("durum", "ACTIVE")
            item = QTreeWidgetItem([d.get("ad",""), d.get("sorumlu","") or "—", durum_etiket(durum), tarih_str])
            item.setData(0, Qt.UserRole, d.get("id"))
            item.setForeground(2, QColor(durum_renk(durum)))  # Durum sütunu tema paletiyle renklendir
            self.tree_deney.addTopLevelItem(item)

    def _deney_ekle(self):
        uyeler = self.p.get("uyeler") or string_to_uyeler(self.p.get("arastirmacilar", ""))
        dlg = DeneyEkleDialog(self, uyeler=uyeler)
        if dlg.exec_() == QDialog.Accepted:
            data = dlg.get_data()
            if data["ad"] and data["planlananBitis"]:
                deneyler, deney_key = self._deney_kaynagi()
                deneyler.append({
                    "id": str(uuid.uuid4())[:12],
                    "ad": data["ad"],
                    "planlananBitis": data["planlananBitis"],
                    "arastirmacilar": data["arastirmacilar"],
                    "durum": "ACTIVE",
                    "sorumlu": data.get("sorumlu", ""),
                    "tarih": data.get("tarih") or datetime.datetime.now().strftime("%d.%m.%Y")
                })
                self.p[deney_key] = deneyler
                self.app.audit_log_ekle(self.p['id'], f"Yeni deney eklendi: '{data['ad']}'", action="DENEY_EKLENDI", target=data['ad'])
                self.app._proje_guncelle_sync(self.p); self._deney_listele()
            else:
                ModernMessageBox.warning(self, "Uyarı", "Lütfen zorunlu alanları (*) doldurunuz.")

    def _deney_ac(self, item, _):
        deney_id = item.data(0, Qt.UserRole)
        ad = item.text(0)
        deneyler, _ = self._deney_kaynagi()
        if deney_id is not None:
            d = next((x for x in deneyler if x.get("id") == deney_id), None)
        else:
            # id'siz eski satir: ad ile ilk esles
            d = next((x for x in deneyler if x.get("ad") == ad), None)
        if d:
            while self.detay_lay.count():
                child = self.detay_lay.takeAt(0)
                if child.widget(): child.widget().deleteLater()
            panel = DeneyDetayPanel(self.p, d, self.deney_stack, self.app, self)
            self.detay_lay.addWidget(panel)
            self.deney_stack.setCurrentIndex(1)

    # ── ENVANTER ──────────────────────────────────────────────────────────────
    def _build_envanter(self):
        lay = QVBoxLayout(self.tab_env); lay.setContentsMargins(24,24,24,24); lay.setSpacing(12)
        tb = QHBoxLayout(); self.ent_env_ara = QLineEdit(); self.ent_env_ara.setPlaceholderText("Envanterde ara...")
        self.ent_env_ara.textChanged.connect(self._env_listele); tb.addWidget(self.ent_env_ara); tb.addStretch()
        b_sync = make_btn("Esitle", "btn_secondary"); b_sync.clicked.connect(self._env_esitle); tb.addWidget(b_sync)
        be = make_btn("＋ Malzeme Ekle","btn_primary"); be.clicked.connect(lambda: self._env_popup()); tb.addWidget(be); lay.addLayout(tb)
        self.tree_env = QTreeWidget(); self.tree_env.setColumnCount(8)
        self.tree_env.setHeaderLabels(["Kapsam","Malzeme / Kimyasal","Miktar","SKT","Saklama","Konum","Esik",""])
        self.tree_env.header().setSectionResizeMode(1, QHeaderView.Stretch); self.tree_env.setAlternatingRowColors(True)
        self.tree_env.setColumnHidden(7, True)
        self.tree_env.itemDoubleClicked.connect(self._env_detay)
        self.tree_env.setContextMenuPolicy(Qt.CustomContextMenu)
        self.tree_env.customContextMenuRequested.connect(self._env_menu)
        SmoothScrollHelper.apply(self.tree_env)
        lay.addWidget(self.tree_env)
        self._env_durum_timer = QTimer(self)
        self._env_durum_timer.setInterval(5000)
        self._env_durum_timer.timeout.connect(self._env_durum_guncelle)
        self._env_durum_timer.start()
        self._env_listele()
        QTimer.singleShot(400, self._env_uyarilarini_goster)

    def _env_kayitlari(self):
        try:
            env_migrate(getattr(self.app, "projeler", None) or {})
            pid = self.p.get("id")
            return gorunur_env_kayitlar(self.app, str(pid) if pid else None)
        except Exception:
            return []

    def _env_listele(self):
        self.tree_env.setUpdatesEnabled(False)
        self.tree_env.blockSignals(True)
        self.tree_env.clear()
        ara = self.ent_env_ara.text() if hasattr(self,"ent_env_ara") else ""
        t = _theme._CURRENT_THEME
        for k in self._env_kayitlari():
            ad = str(k.get("ad") or "")
            lok = str(k.get("lokasyon") or "")
            # "Veya" mantigi korunur: ad Veya lokasyon.
            if ara and not (esnek_eslesir_mi(ara, ad) or esnek_eslesir_mi(ara, lok)):
                continue
            kapsam = str(k.get("kapsam") or "proje")
            gorunur_ad = f"{ad} - laboratuvar envanteri" if kapsam == "lab" else f"{ad} - proje"
            rozet = "🌐 Lab" if kapsam == "lab" else "🔒 Proje"
            miktar = f"{env_goster_sayi(k.get('miktar'))} {k.get('birim') or ''}".strip()
            esik = env_goster_sayi(k.get("uyari_esigi"))
            eid = str(k.get("eid") or "")
            item = QTreeWidgetItem([
                rozet, gorunur_ad, miktar,
                str(k.get("skt") or "-"),
                str(k.get("saklama_kosulu") or "-"),
                str(k.get("lokasyon") or "-"),
                esik, eid,
            ])
            item.setData(0, Qt.UserRole, eid)
            item.setData(1, Qt.UserRole, ad)
            if es.uyari_gerekir(k):
                for c in range(7):
                    item.setForeground(c, QColor("#ff5451"))
                bg = QColor(255, 84, 81, 26)
                for c in range(7):
                    item.setBackground(c, bg)
            elif kapsam == "lab":
                item.setForeground(0, QColor("#8083ff"))
            else:
                item.setForeground(0, QColor("#4fdbc8"))
            self.tree_env.addTopLevelItem(item)
        self.tree_env.blockSignals(False)
        self.tree_env.setUpdatesEnabled(True)

    def _env_kayit_bul(self, eid):
        eid = str(eid or "").strip()
        if not eid: return None
        try:
            env_migrate(getattr(self.app, "projeler", None) or {})
            return es.tumunu_oku().get(eid)
        except Exception:
            return None

    def _env_store_kaydet(self, data):
        if not isinstance(data, dict) or not data.get("ad"):
            return False
        try:
            env_migrate(getattr(self.app, "projeler", None) or {})
            pid = str(self.p.get("id") or "")
            eid = str(data.get("eid") or "").strip()
            kapsam = str(data.get("kapsam") or "").strip()
            if kapsam not in (es.KAPSAM_LAB, es.KAPSAM_PROJE):
                kapsam = es.KAPSAM_PROJE if pid != es.KAPSAM_LAB else es.KAPSAM_LAB
            proje_ids = data.get("proje_ids")
            if not isinstance(proje_ids, list):
                proje_ids = []
            else:
                proje_ids = [str(x) for x in proje_ids if str(x).strip()]
            # P5: zorunlu ekleme yalnız kapsam=proje ve liste boşsa
            if kapsam == es.KAPSAM_PROJE and not proje_ids and pid:
                proje_ids = [pid]
            alanlar = {k: v for k, v in data.items() if k not in ("eid", "kaynak", "olusturma", "guncelleme")}
            alanlar["kapsam"] = kapsam
            alanlar["proje_ids"] = proje_ids
            if eid:
                es.guncelle(eid, alanlar)
            else:
                alanlar.pop("eid", None)
                hedef = es.KAPSAM_LAB if kapsam == es.KAPSAM_LAB else str((proje_ids[0] if proje_ids else pid) or pid)
                if not hedef:
                    ModernMessageBox.warning(self, "Hata", "Envanter kaydedilemedi: proje yok.")
                    return False
                es.ekle(alanlar, hedef)
            self.app.audit_log_ekle(self.p['id'], f"Envanter kaydedildi: '{data['ad']}'", action="ENVANTER_EKLENDI" if not eid else "ENVANTER_DEGISTIRILDI", target=data['ad'])
            self._env_esitle()
            self._env_listele()
            return True
        except (ValueError, OSError) as e:
            ModernMessageBox.warning(self, "Hata", f"Envanter kaydedilemedi: {e}")
            return False

    def _env_popup(self, veri=None, idx=None):
        dlg = EnvanterDialog(veri, self, projeler=getattr(self.app, "projeler", None) or {}, aktif_pid=self.p.get("id"))
        if dlg.exec_() == QDialog.Accepted:
            self._env_store_kaydet(dlg.get_data())

    def _env_detay(self, item, _):
        eid = item.data(0, Qt.UserRole)
        kayit = None
        for k in self._env_kayitlari():
            if str(k.get("eid") or "") == str(eid or ""):
                kayit = k; break
        if kayit is None: return
        dlg = EnvanterDetayDialog(kayit, getattr(self.app, "projeler", None) or {}, self)
        dlg.exec_()
        if getattr(dlg, "duzenle_talep", False):
            self._env_popup(kayit)
        elif getattr(dlg, "bag_kaydedildi", False):
            try:
                eklenecek, cikarilacak = dlg.degisiklik()
                for pid in eklenecek:
                    es.bagla(str(eid), str(pid))
                for pid in cikarilacak:
                    es.cikar_bag(str(eid), str(pid))
                if eklenecek or cikarilacak:
                    self.app.audit_log_ekle(self.p['id'], f"Envanter bağlantıları güncellendi: '{kayit.get('ad','')}'", action="ENVANTER_BAG", target=str(kayit.get('ad','')))
                self._env_esitle()
                self._env_listele()
            except (ValueError, OSError) as e:
                ModernMessageBox.warning(self, "Hata", f"Bağlantı güncellenemedi: {e}")

    def _env_duzenle(self, item, _):
        eid = item.data(0, Qt.UserRole)
        for k in self._env_kayitlari():
            if str(k.get("eid") or "") == str(eid or ""):
                self._env_popup(k); return

    def _env_menu(self, pos):
        item = self.tree_env.itemAt(pos)
        if not item: return
        menu = QMenu(self); menu.setStyleSheet(get_style())
        a_detay = menu.addAction("Detay")
        a_bag = menu.addAction("Proje bağla…")
        a_duz = menu.addAction("Düzenle")
        a_del = menu.addAction("Sil")
        act = menu.exec_(self.tree_env.viewport().mapToGlobal(pos))
        if act == a_detay: self._env_detay(item, None)
        elif act == a_bag: self._env_detay(item, None)
        elif act == a_duz: self._env_duzenle(item, None)
        elif act == a_del: self._env_sil(item)

    def _env_sil(self, item):
        eid = item.data(0, Qt.UserRole)
        ad = item.data(1, Qt.UserRole) or item.text(1)
        if ModernMessageBox.question(self,"Sil",f"'{item.text(1)}' envanter kaydı silinsin mi?",QMessageBox.Yes|QMessageBox.No) != QMessageBox.Yes:
            return
        try:
            if str(eid or "").strip():
                if not es.tombstone(str(eid).strip()):
                    ModernMessageBox.warning(self, "Hata", "Envanter kaydı silinemedi.")
                    return
            elif self.p.get("envanter"):
                # Boş p["envanter"] anahtarını yeniden yaratma
                self.p["envanter"] = [e for e in self.p.get("envanter", []) if e.get("ad") != ad]
            self.app.audit_log_ekle(self.p['id'], f"Envanter öğesi silindi: '{ad}'", action="ENVANTER_SILINDI", target=ad)
            self._env_esitle()
            self._env_listele()
        except (ValueError, OSError) as e:
            ModernMessageBox.warning(self, "Hata", f"Envanter silinemedi: {e}")

    def _env_esitle(self):
        try:
            wb = getattr(self.app, "web_backend", None)
            if wb is not None and hasattr(wb, "esitle_envanter"):
                wb.esitle_envanter()
        except Exception:
            pass

    def _env_durum_guncelle(self):
        if not hasattr(self, "tree_env") or not self.tree_env.isVisible():
            return
        try:
            wb = getattr(self.app, "web_backend", None)
            if wb is None or not hasattr(wb, "_env_durum_al"):
                return
            durum = wb._env_durum_al() or {}
            senkron = bool(durum.get("senkron"))
            if senkron:
                self.ent_env_ara.setPlaceholderText("Senkronize ediliyor…")
            elif durum.get("offline"):
                self.ent_env_ara.setPlaceholderText("Çevrimdışı — yerel liste")
            else:
                self.ent_env_ara.setPlaceholderText("Envanterde ara...")
            # Senkron True→False geçişinde listeyi tazele (uzak değişiklikler yerelde)
            onceki = getattr(self, "_env_senkron_onceki", None)
            if onceki is True and not senkron:
                self._env_listele()
            self._env_senkron_onceki = senkron
        except Exception:
            pass

    def _env_bastirma_sifirla_kayit(self, kayit):
        try:
            wb = getattr(self.app, "web_backend", None)
            if wb is not None and hasattr(wb, "_env_bastirma_sifirla"):
                wb._env_bastirma_sifirla(kayit)
        except Exception:
            pass

    def _env_uyarilarini_goster(self):
        if getattr(self, "_env_uyari_gosteriliyor", False):
            return
        try:
            wb = getattr(self.app, "web_backend", None)
            if wb is None or not hasattr(wb, "_gorunur_uyarilar"):
                return
            uyarilar = wb._gorunur_uyarilar(self.p.get("id")) or []
            if not uyarilar:
                return
            satirlar = "\n".join(
                f"• {k.get('ad','')} — {env_goster_sayi(k.get('miktar'))} {k.get('birim') or ''} (eşik: {env_goster_sayi(k.get('uyari_esigi'))})"
                for k in uyarilar
            )
            self._env_uyari_gosteriliyor = True
            try:
                ModernMessageBox.warning(self, "Envanter Uyarısı", f"Düşük stok uyarıları:\n{satirlar}")
            finally:
                self._env_uyari_gosteriliyor = False
            # Kapatıldıktan sonra işaretle — otomatik bastırma yok
            if hasattr(wb, "envanter_uyarisini_kapat"):
                for k in uyarilar:
                    eid = str(k.get("eid") or "").strip()
                    if eid:
                        wb.envanter_uyarisini_kapat(eid)
        except Exception:
            pass

    # ── ÖRNEKLER ──────────────────────────────────────────────────────────────
    def _build_ornekler(self):
        lay = QVBoxLayout(self.tab_orn); lay.setContentsMargins(24,24,24,24); lay.setSpacing(12)
        tb = QHBoxLayout(); self.ent_orn_ara = QLineEdit(); self.ent_orn_ara.setPlaceholderText("Örneklerde ara...")
        self.ent_orn_ara.textChanged.connect(self._orn_listele); tb.addWidget(self.ent_orn_ara); tb.addStretch()
        
        b_import = make_btn("📥 İçe Aktar", "btn_secondary"); b_import.clicked.connect(self._orn_import)
        b_export = make_btn("📤 Dışa Aktar", "btn_secondary"); b_export.clicked.connect(self._orn_export)
        be = make_btn("＋ Yeni Örnek","btn_primary"); be.clicked.connect(lambda: self._orn_popup())
        
        tb.addWidget(b_import); tb.addWidget(b_export); tb.addWidget(be); lay.addLayout(tb)
        
        self.tree_orn = QTreeWidget(); self.tree_orn.setColumnCount(5)
        self.tree_orn.setHeaderLabels(["Örnek ID / Adı", "Tip", "Miktar", "Saklama", "Tarih"])
        self.tree_orn.header().setSectionResizeMode(0, QHeaderView.Stretch)
        self.tree_orn.setAlternatingRowColors(True)
        self.tree_orn.itemDoubleClicked.connect(self._orn_duzenle)
        self.tree_orn.setContextMenuPolicy(Qt.CustomContextMenu)
        self.tree_orn.customContextMenuRequested.connect(self._orn_menu)
        SmoothScrollHelper.apply(self.tree_orn)
        lay.addWidget(self.tree_orn); self._orn_listele()

    def _orn_listele(self):
        self.tree_orn.clear(); ara = self.ent_orn_ara.text()
        for o in self.p.get("ornekler", []):
            ad = o.get("ad","")
            kod = o.get("kod","")
            # "Veya" mantigi korunur: ad Veya kod.
            if ara and not (esnek_eslesir_mi(ara, ad) or esnek_eslesir_mi(ara, kod)):
                continue
            tip = o.get("tip","Bilinmeyen")
            miktar = f"{o.get('miktar','')} {o.get('birim','')}".strip()
            saklama = o.get("saklama_kosulu","")
            tarih = o.get("tarih","")
            ad_kod = f"{ad} ({kod})" if kod else ad
            item = QTreeWidgetItem([ad_kod, tip, miktar, saklama, tarih])
            item.setData(0, Qt.UserRole, ad)
            self.tree_orn.addTopLevelItem(item)

    def _orn_popup(self, veri=None, idx=None):
        dlg = OrnekDialog(veri, self)
        if dlg.exec_() == QDialog.Accepted:
            data = dlg.get_data()
            if not data["ad"]: ModernMessageBox.warning(self,"Hata","Ad giriniz!"); return
            islem = "ORNEK_EKLENDI" if idx is None else "ORNEK_DEGISTIRILDI"
            if idx is not None: self.p["ornekler"][idx] = data
            else: self.p.setdefault("ornekler",[]).append(data)
            self.app.audit_log_ekle(self.p['id'], f"Örnek kaydedildi: '{data['ad']}'", action=islem, target=data['ad'])
            self.app._proje_guncelle_sync(self.p); self._orn_listele()

    def _orn_duzenle(self, item, _):
        ad = item.data(0, Qt.UserRole)
        for i, o in enumerate(self.p.get("ornekler", [])):
            if o.get("ad") == ad:
                dlg = OrnekDetayDialog(o, self)
                if dlg.exec_() == QDialog.Accepted:
                    self._orn_popup(o, i)
                return

    def _orn_menu(self, pos):
        item = self.tree_orn.itemAt(pos)
        if not item: return
        menu = QMenu(self); menu.setStyleSheet(get_style()); a_del = menu.addAction("Sil")
        if menu.exec_(self.tree_orn.viewport().mapToGlobal(pos)) == a_del:
            ad = item.data(0, Qt.UserRole)
            if ModernMessageBox.question(self,"Sil","Bu örnek silinsin mi?",QMessageBox.Yes|QMessageBox.No) == QMessageBox.Yes:
                self.p["ornekler"] = [o for o in self.p.get("ornekler", []) if o.get("ad") != ad]
                self.app.audit_log_ekle(self.p['id'], f"Örnek silindi: '{ad}'", action="ORNEK_SILINDI", target=ad)
                self.app._proje_guncelle_sync(self.p); self._orn_listele()

    def _orn_import(self):
        path, _ = QFileDialog.getOpenFileName(self, "İçe Aktar", "", "Desteklenen (CSV/Excel/ODT) (*.csv *.xls *.xlsx *.odt);;Tüm Dosyalar (*)")
        if not path: return
        try:
            if path.endswith(".csv"):
                import csv
                with open(path, "r", encoding="utf-8") as f:
                    reader = csv.DictReader(f)
                    for row in reader:
                        self.p.setdefault("ornekler",[]).append({
                            "ad": row.get("Örnek Adı", row.get("ad", "")),
                            "kod": row.get("Örnek Kodu", row.get("kod", "")),
                            "tip": row.get("Tip", row.get("tip", "Bilinmeyen")),
                            "miktar": row.get("Miktar", row.get("miktar", "")),
                            "birim": row.get("Birim", row.get("birim", "")),
                            "saklama_kosulu": row.get("Saklama", row.get("saklama_kosulu", "")),
                            "lokasyon": row.get("Lokasyon", row.get("lokasyon", "")),
                            "notlar": row.get("Notlar", row.get("notlar", "")),
                            "tarih": str(datetime.date.today())
                        })
            else:
                _lazy_ensure("pandas", "pandas")
                import pandas as pd
                df = pd.read_excel(path) if path.endswith((".xls", ".xlsx")) else pd.read_excel(path, engine="odf") if path.endswith(".odt") else pd.read_csv(path)
                for _, row in df.iterrows():
                    self.p.setdefault("ornekler",[]).append({
                        "ad": str(row.get("Örnek Adı", row.get("ad", ""))),
                        "kod": str(row.get("Örnek Kodu", row.get("kod", ""))),
                        "tip": str(row.get("Tip", row.get("tip", "Bilinmeyen"))),
                        "miktar": str(row.get("Miktar", row.get("miktar", ""))),
                        "birim": str(row.get("Birim", row.get("birim", ""))),
                        "saklama_kosulu": str(row.get("Saklama", row.get("saklama_kosulu", ""))),
                        "lokasyon": str(row.get("Lokasyon", row.get("lokasyon", ""))),
                        "notlar": str(row.get("Notlar", row.get("notlar", ""))),
                        "tarih": str(datetime.date.today())
                    })
            self.app._proje_guncelle_sync(self.p); self._orn_listele()
            ModernMessageBox.information(self, "Başarılı", "Örnekler başarıyla içe aktarıldı.")
        except Exception as e:
            ModernMessageBox.warning(self, "Hata", f"İçe aktarılırken hata oluştu. Gerekli kütüphaneler (pandas, openpyxl, odfpy) eksik olabilir veya format uyumsuz.\n\nDetay: {e}")

    def _orn_export(self):
        path, filt = QFileDialog.getSaveFileName(self, "Dışa Aktar", "ornekler.csv", "CSV Dosyası (*.csv);;Excel Dosyası (*.xlsx);;OpenDocument (*.odt)")
        if not path: return
        data = []
        for o in self.p.get("ornekler", []):
            data.append({
                "Örnek Adı": o.get("ad",""),
                "Örnek Kodu": o.get("kod",""),
                "Tip": o.get("tip",""),
                "Miktar": o.get("miktar",""),
                "Birim": o.get("birim",""),
                "Saklama": o.get("saklama_kosulu",""),
                "Lokasyon": o.get("lokasyon",""),
                "Notlar": o.get("notlar",""),
                "Tarih": o.get("tarih","")
            })
        try:
            if path.endswith(".csv"):
                import csv
                with open(path, "w", encoding="utf-8", newline="") as f:
                    writer = csv.DictWriter(f, fieldnames=["Örnek Adı", "Örnek Kodu", "Tip", "Miktar", "Birim", "Saklama", "Lokasyon", "Notlar", "Tarih"])
                    writer.writeheader()
                    writer.writerows(data)
            else:
                _lazy_ensure("pandas", "pandas")
                import pandas as pd
                df = pd.DataFrame(data)
                if path.endswith(".xlsx"):
                    df.to_excel(path, index=False)
                elif path.endswith(".odt"):
                    df.to_excel(path, index=False, engine="odf")
            ModernMessageBox.information(self, "Başarılı", f"Veriler başarıyla dışa aktarıldı:\n{path}")
        except Exception as e:
            ModernMessageBox.warning(self, "Hata", f"Dışa aktarılırken hata oluştu.\n\nDetay: {e}")

    # ── DOSYALAR ──────────────────────────────────────────────────────────────
    def _build_dosyalar(self):
        old = self.tab_dos.layout()
        if old:
            while old.count():
                item = old.takeAt(0)
                if item.widget(): item.widget().deleteLater()
            QWidget().setLayout(old)
        
        main_lay = QHBoxLayout(self.tab_dos); main_lay.setContentsMargins(0,0,0,0)
        self.dos_splitter = QSplitter(Qt.Horizontal)
        self.dos_splitter.setStyleSheet("QSplitter::handle { background: #1e2d4a; width: 1px; }")
        main_lay.addWidget(self.dos_splitter)
        
        dos_container = QWidget()
        dos_container.setStyleSheet("background: #080e1e;")
        lay = QVBoxLayout(dos_container); lay.setContentsMargins(24,24,24,24); lay.setSpacing(16)
        self.dos_splitter.addWidget(dos_container)
        
        self.metadata_panel = FileMetadataPanel()
        self.metadata_panel.set_project_files(self.p.get("dosyalar", []))
        self.metadata_panel.metadata_updated.connect(lambda: self.app._proje_guncelle_sync(self.p))
        self.metadata_panel.open_reference_signal.connect(self._open_reference)
        self.metadata_scroll = QScrollArea()
        self.metadata_scroll.setWidgetResizable(True)
        self.metadata_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        self.metadata_scroll.setWidget(self.metadata_panel)
        self.metadata_scroll.setMinimumWidth(280)
        self.metadata_scroll.setStyleSheet("QScrollArea { border: none; border-left: 1px solid #1e2d4a; background: #0c1228; }")
        self.metadata_panel.close_requested.connect(self.metadata_scroll.hide)
        self.metadata_scroll.hide()
        self.dos_splitter.addWidget(self.metadata_scroll)
        self.dos_splitter.setSizes([800, 320])
        
        mod = self.app.ayarlar.get("dosya_panel_modu", "agac")
        
        # ── Header / Toolbar ──
        header_widget = QWidget()
        header_widget.setStyleSheet("background: #111a30; border: 1px solid #1e2d4a; border-radius: 8px;")
        header_lay = QHBoxLayout(header_widget)
        header_lay.setContentsMargins(16, 12, 16, 12)
        
        title_lbl = make_label("📂 Dosya Yöneticisi", bold=True, size=12)
        title_lbl.setStyleSheet("color: #4fdbc8; font-weight: bold;")
        header_lay.addWidget(title_lbl)
        header_lay.addStretch()
        
        for txt, fn, icon in [("Klasör", self._klasor_ekle, "📁"),
                        ("Klasör Yükle", self._klasor_yukle, "📂"),
                        ("Dosya",   self._dosya_ekle, "📄"),
                        ("Tablo",  self._tablo_olustur, "📊"),
                        ("Senkronize", self._dosyalari_senkronize_et, "🔄")]:
            b = QPushButton(f"{icon} {txt}")
            b.setCursor(Qt.PointingHandCursor)
            b.setStyleSheet("""
                QPushButton {
                    background: rgba(79, 219, 200, 0.1);
                    border: 1px solid rgba(79, 219, 200, 0.3);
                    color: #4fdbc8;
                    border-radius: 6px;
                    padding: 6px 14px;
                    font-weight: bold;
                    font-size: 12px;
                }
                QPushButton:hover {
                    background: rgba(79, 219, 200, 0.2);
                    border: 1px solid #4fdbc8;
                }
            """)
            b.clicked.connect(fn)
            header_lay.addWidget(b)
            
        lay.addWidget(header_widget)

        # ── Search Bar ──
        search_container = QWidget()
        search_lay = QHBoxLayout(search_container)
        search_lay.setContentsMargins(0, 0, 0, 0)
        
        self.ent_dos_ara = QLineEdit()
        self.ent_dos_ara.setPlaceholderText("🔍 Dosyalarda veya klasörlerde ara...")
        self.ent_dos_ara.setStyleSheet("""
            QLineEdit {
                background: #0c1228;
                border: 1px solid #1e2d4a;
                border-radius: 6px;
                padding: 10px 14px;
                color: #e2e8f8;
                font-size: 13px;
            }
            QLineEdit:focus {
                border: 1px solid #4fdbc8;
                background: #111a30;
            }
        """)
        self.ent_dos_ara.textChanged.connect(self._dos_listele)
        search_lay.addWidget(self.ent_dos_ara)
        lay.addWidget(search_container)
        
        if mod == "pencere":
            # Veri işlemleri için gizli ağaç
            self.tree_dos = QTreeWidget(); self.tree_dos.setColumnCount(2); self.tree_dos.hide()
            lay.addWidget(self.tree_dos)
            
            info = make_label("💡 İpucu: Klasöre tıklayarak içine girebilir, dosyaya tıklayarak özelliklerini görebilir veya çift tıklayarak açabilirsiniz.")
            info.setStyleSheet("color: #6b7394; font-size: 11px; font-style: italic; margin-left: 4px;")
            info.setWordWrap(True); lay.addWidget(info)
            
            self.list_pencere = QListWidget()
            self.list_pencere.setAlternatingRowColors(False)
            self.list_pencere.setSpacing(4)
            self.list_pencere.setStyleSheet("""
                QListWidget { background: #111a30; color: #b0b8d0; border: 1px solid #1e2d4a; border-radius: 8px; padding: 8px; font-size: 13px; outline: none; }
                QListWidget::item { padding: 12px 10px; border-radius: 6px; background: transparent; border: 1px solid transparent; }
                QListWidget::item:hover { background: rgba(79,219,200,0.05); border: 1px solid rgba(79,219,200,0.2); }
                QListWidget::item:selected { background: rgba(79,219,200,0.12); color: #4fdbc8; font-weight: bold; border: 1px solid rgba(79,219,200,0.5); }
            """)
            self.list_pencere.customContextMenuRequested.connect(self._pencere_menu)
            self.list_pencere.itemClicked.connect(self._show_metadata_pencere)
            self.list_pencere.itemDoubleClicked.connect(self._pencere_cift_tikla)
            lay.addWidget(self.list_pencere)
            self._dos_listele()          
            self._pencere_doldur("")     
        else:
            self.tree_dos = QTreeWidget(); self.tree_dos.setColumnCount(2)
            self.tree_dos.setHeaderLabels(["Dosya Adı", "Konum / Yol"])
            self.tree_dos.header().setSectionResizeMode(0, QHeaderView.Stretch)
            self.tree_dos.header().setSectionResizeMode(1, QHeaderView.Stretch)
            self.tree_dos.header().setStyleSheet("""
                QHeaderView::section {
                    background-color: #111a30;
                    color: #6b7394;
                    padding: 10px;
                    border: none;
                    border-bottom: 1px solid #1e2d4a;
                    font-weight: bold;
                    text-transform: uppercase;
                    font-size: 11px;
                }
            """)
            self.tree_dos.setAlternatingRowColors(False)
            self.tree_dos.setStyleSheet("""
                QTreeWidget { background: #111a30; color: #b0b8d0; border: 1px solid #1e2d4a; border-radius: 8px; padding: 8px; font-size: 13px; outline: none; }
                QTreeWidget::item { padding: 8px 6px; border-radius: 4px; border: 1px solid transparent; margin-bottom: 2px; }
                QTreeWidget::item:hover { background: rgba(79,219,200,0.05); border: 1px solid rgba(79,219,200,0.2); }
                QTreeWidget::item:selected { background: rgba(79,219,200,0.12); color: #4fdbc8; font-weight: bold; border: 1px solid rgba(79,219,200,0.5); }
                QTreeWidget::branch:has-children:!has-siblings:closed,
                QTreeWidget::branch:closed:has-children:has-siblings {
                    border-image: none; image: none;
                }
                QTreeWidget::branch:open:has-children:!has-siblings,
                QTreeWidget::branch:open:has-children:has-siblings  {
                    border-image: none; image: none;
                }
            """)
            self.tree_dos.setContextMenuPolicy(Qt.CustomContextMenu)
            self.tree_dos.customContextMenuRequested.connect(self._dos_menu)
            self.tree_dos.itemClicked.connect(self._show_metadata_tree)
            self.tree_dos.itemDoubleClicked.connect(self._dos_cift_tikla)
            lay.addWidget(self.tree_dos); self._dos_listele()

    def _pencere_doldur(self, pid=""):
        """Kök (pid='') veya belirtilen klasörün içeriğini list_pencere'ye doldurur."""
        self.list_pencere.clear()
        dosyalar = [d for d in self.p.get("dosyalar", []) if d.get("parent", "") == pid]
        klasorler = sorted([d for d in dosyalar if d["type"] == "folder"], key=lambda x: x["name"].lower())
        dosya_lst = sorted([d for d in dosyalar if d["type"] == "file"],   key=lambda x: x["name"].lower())
        import time as _time
        for d in klasorler + dosya_lst:
            ext  = d["name"].rsplit(".", 1)[-1].lower() if "." in d["name"] else ""
            
            # Kilit kontrolü
            lock_name = f"~{d['name']}.lock"
            lock_info = self.app.active_locks.get(lock_name) if hasattr(self, 'app') else None
            
            if lock_info and d["type"] == "file":
                locked_by = lock_info.get("user", "Bilinmiyor")
                lock_ts = lock_info.get("timestamp", 0)
                age_hours = (_time.time() - lock_ts) / 3600 if lock_ts else 999
                stale = " ⏰" if age_hours > 2 else ""
                icon = "🔒"
                tooltip = f"Bu dosya şu an {locked_by} tarafından düzenleniyor"
                if age_hours > 2: tooltip += " (Zaman Aşımına Uğramış Olabilir)"
            else:
                icon = "📁" if d["type"] == "folder" else {
                    "pdf": "📄", "xls": "📊", "xlsx": "📊", "csv": "📊", "ods": "📊",
                    "doc": "📝", "docx": "📝", "odt": "📝", "rtf": "📝", "py": "🐍",
                    "txt": "📝", "md": "📝", "log": "📝", "json": "🔧", "xml": "🔧",
                    "html": "🌐", "css": "🎨", "js": "⚙", "ts": "⚙",
                    "png": "🖼", "jpg": "🖼", "jpeg": "🖼", "gif": "🖼",
                    "webp": "🖼", "svg": "🖼", "bmp": "🖼", "tif": "🖼", "tiff": "🖼",
                    "mp4": "🎥", "avi": "🎥", "mkv": "🎥", "mov": "🎥",
                    "mp3": "🎵", "wav": "🎵", "m4a": "🎵", "flac": "🎵",
                    "zip": "🗜", "rar": "🗜", "7z": "🗜", "tar": "🗜", "gz": "🗜",
                    "ppt": "📽", "pptx": "📽", "ipynb": "🐍",
                }.get(ext, "📄")
                tooltip = d.get("path", "(referans yok)")

            row_item = QListWidgetItem(f"  {icon}  {d['name']}{stale if lock_info and d['type'] == 'file' else ''}")
            row_item.setToolTip(tooltip)
            # Biçim bazlı renk: PDF kırmızı, tablo yeşil, resim mor …
            if d["type"] != "folder" and not (lock_info and d["type"] == "file"):
                _fmt_colors = {
                    "pdf": "#f87171",
                    "csv": "#4ade80", "xls": "#4ade80", "xlsx": "#4ade80", "ods": "#4ade80",
                    "png": "#c084fc", "jpg": "#c084fc", "jpeg": "#c084fc",
                    "gif": "#c084fc", "webp": "#c084fc", "svg": "#c084fc",
                    "bmp": "#c084fc", "tif": "#c084fc", "tiff": "#c084fc",
                    "doc": "#60a5fa", "docx": "#60a5fa", "odt": "#60a5fa", "rtf": "#60a5fa",
                    "txt": "#94a3b8", "md": "#94a3b8", "log": "#94a3b8",
                    "py": "#38bdf8", "js": "#facc15", "ts": "#38bdf8", "css": "#38bdf8",
                    "json": "#fbbf24", "xml": "#fbbf24", "html": "#fb923c",
                    "zip": "#f97316", "rar": "#f97316", "7z": "#f97316",
                    "tar": "#f97316", "gz": "#f97316",
                    "mp3": "#f472b6", "wav": "#f472b6", "m4a": "#f472b6", "flac": "#f472b6",
                    "mp4": "#a78bfa", "avi": "#a78bfa", "mkv": "#a78bfa", "mov": "#a78bfa",
                    "ppt": "#fb7185", "pptx": "#fb7185", "ipynb": "#f97316",
                }
                _c = _fmt_colors.get(ext)
                if _c:
                    row_item.setForeground(QBrush(QColor(_c)))
            row_item.setData(Qt.UserRole, d["id"])
            row_item.setData(Qt.UserRole + 1, d["type"])
            self.list_pencere.addItem(row_item)

    def _show_metadata_pencere(self, row_item):
        did = row_item.data(Qt.UserRole)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry or entry["type"] == "folder":
            self.metadata_scroll.hide()
            return
        self.metadata_panel.load_file(entry)
        self.metadata_scroll.show()
        self.dos_splitter.setSizes([700, 450])

    def _pencere_cift_tikla(self, row_item):
        did  = row_item.data(Qt.UserRole)
        tip  = row_item.data(Qt.UserRole + 1)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry: return
        if tip == "folder":
            # Klasöre tıklayınca dosya yöneticisi penceresini aç (o klasörden başla)
            dlg = DosyaYoneticisiDialog(self.p, self.app, start_folder_id=did, parent=self)
            dlg.exec_()
        else:
            # Dosyaya doğrudan tıklayınca aç
            self._dosya_ac_yol(entry.get("path", ""))

    def _pencere_menu(self, pos):
        row_item = self.list_pencere.itemAt(pos)
        if not row_item: return
        did   = row_item.data(Qt.UserRole)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        self._show_file_context_menu(entry, self.list_pencere.viewport().mapToGlobal(pos), is_tree_item=False, item=row_item)

    def _dos_yeniden_adlandir_by_id(self, did):
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry: return
        yeni, ok = QInputDialog.getText(self, "Yeniden Adlandır", "Yeni ad:", QLineEdit.Normal, entry["name"])
        if ok and yeni.strip():
            eski_ad = entry["name"]
            entry["name"] = _sanitize_name(yeni.strip())
            # Update last modified by
            username = self.app.get_user_display_name().split(",")[0].strip()
            entry.setdefault("metadata", {})["last_modified_by"] = username
            self.app.audit_log_ekle(self.p['id'], f"'{eski_ad}' ismi '{entry['name']}' olarak değiştirildi.", action="DOSYA_YENIDEN_ADLANDIRMA", target=entry['name'])
            self.app._proje_guncelle_sync(self.p); self._yenile_dosya_gorunumu()

    def _dos_sil_by_id(self, did):
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry: return
        tip = "klasör ve tüm içeriği" if entry["type"] == "folder" else "dosya"
        if ModernMessageBox.question(self, "Sil",
            f"<b>'{entry['name']}'</b> {tip} silinsin mi?<br><small>Bu işlem geri alınamaz.</small>",
            QMessageBox.Yes | QMessageBox.No, QMessageBox.No) != QMessageBox.Yes: return
        def _collect(fid):
            ids = {fid}
            for d in self.p.get("dosyalar", []):
                if d.get("parent") == fid: ids |= _collect(d["id"])
            return ids
        self.p["dosyalar"] = [d for d in self.p.get("dosyalar", []) if d["id"] not in _collect(did)]
        self.app.audit_log_ekle(self.p['id'], f"'{entry['name']}' silindi.", action="DOSYA_SILME", target=entry['name'])
        self.app._proje_guncelle_sync(self.p); self._yenile_dosya_gorunumu()


    def _get_selected_folder_id(self):
        sel = self.tree_dos.currentItem()
        if sel:
            did = sel.data(0, Qt.UserRole)
            for d in self.p.get("dosyalar", []):
                if d["id"] == did and d["type"] == "folder":
                    return did
        return ""

    def _dos_listele(self, pid="", parent=None):
        if pid == "" and parent is None:
            self.tree_dos.setUpdatesEnabled(False)
            self.tree_dos.blockSignals(True)
            self.tree_dos.clear()
        ara = self.ent_dos_ara.text() if hasattr(self, "ent_dos_ara") else ""
        import time as _time
        for d in [x for x in self.p.get("dosyalar", []) if x.get("parent", "") == pid]:
            ad   = d["name"]
            # Klasorler filtreye takilmaz (eski davranis); dosyalarda esnek eslesme.
            if ara and d["type"] != "folder" and not esnek_eslesir_mi(ara, ad):
                continue
            ext  = ad.rsplit(".", 1)[-1].lower() if "." in ad else ""
            
            # Kilit kontrolü
            lock_name = f"~{ad}.lock"
            lock_info = self.app.active_locks.get(lock_name) if hasattr(self, 'app') else None
            
            if lock_info and d["type"] == "file":
                locked_by = lock_info.get("user", "Bilinmiyor")
                lock_ts = lock_info.get("timestamp", 0)
                age_hours = (_time.time() - lock_ts) / 3600 if lock_ts else 999
                stale = " (Zaman Aşımına Uğramış Olabilir)" if age_hours > 2 else ""
                icon = "🔒"
                tooltip = f"Bu dosya şu an {locked_by} tarafından düzenleniyor{stale}"
            else:
                icon = "[Kls]" if d["type"] == "folder" else ICONS_MAP.get(ext, "[Dos]")
                tooltip = d.get("path", "")
            
            item = (QTreeWidgetItem(self.tree_dos, [f"{icon} {ad}", d.get("path", "")])
                    if parent is None
                    else QTreeWidgetItem(parent, [f"{icon} {ad}", d.get("path", "")]))
            item.setData(0, Qt.UserRole, d["id"])
            item.setData(0, Qt.UserRole + 1, d["type"])   # tip bilgisini sakla
            item.setToolTip(0, tooltip)
            if d["type"] == "folder":
                item.setExpanded(False)   # Minimalist: başlangıçta kapalı
                self._dos_listele(d["id"], item)
        if pid == "" and parent is None:
            self.tree_dos.blockSignals(False)
            self.tree_dos.setUpdatesEnabled(True)

    # ── Klasör Ekle (isim girişi) ──────────────────────────────────────────
    def _klasor_ekle(self):
        pid = self._get_selected_folder_id()
        ad, ok = QInputDialog.getText(self, "Klasör Ekle", "Klasör adı:")
        ad = _sanitize_name(ad)
        if ok and ad:
            self.p.setdefault("dosyalar", []).append(
                {"id": str(uuid.uuid4())[:12], "type": "folder",
                 "name": ad, "path": "", "parent": pid}
            )
            self.app.audit_log_ekle(self.p['id'], f"Klasör oluşturuldu: '{ad}'", action="DOSYA_OLUSTURMA", target=ad)
            self.app._proje_guncelle_sync(self.p); self._dos_listele()

    # ── Klasör Yükle (dizin seçici + os.walk) ─────────────────────────────
    def _klasor_yukle(self):
        parent_pid = self._get_selected_folder_id()
        dizin = QFileDialog.getExistingDirectory(self, "Klasör Seç")
        if not dizin:
            return
        root_name = os.path.basename(dizin)
        root_id   = str(uuid.uuid4())[:12]
        self.p.setdefault("dosyalar", []).append(
            {"id": root_id, "type": "folder",
             "name": root_name, "path": dizin, "parent": parent_pid}
        )
        self.app.audit_log_ekle(self.p['id'], f"Klasör yüklendi: '{root_name}'", action="DOSYA_OLUSTURMA", target=root_name)
        dir_id_map = {dizin: root_id}
        files_to_upload = []
        folders_to_create = [root_id]
        for dirpath, dirnames, filenames in os.walk(dizin):
            current_id = dir_id_map.get(dirpath, root_id)
            for dn in sorted(dirnames):
                full = os.path.join(dirpath, dn)
                fid  = str(uuid.uuid4())[:12]
                dir_id_map[full] = fid
                folders_to_create.append(fid)
                self.p["dosyalar"].append(
                    {"id": fid, "type": "folder",
                     "name": dn, "path": full, "parent": current_id}
                )
            for fn in sorted(filenames):
                full = os.path.join(dirpath, fn)
                files_to_upload.append((full, current_id))
                username = self.app.get_user_display_name().split(",")[0].strip()
                now_str = datetime.datetime.now().strftime("%d.%m.%Y %H:%M")
                self.p["dosyalar"].append(
                    {"id": str(uuid.uuid4())[:12], "type": "file",
                     "name": fn, "path": full, "parent": current_id,
                     "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO", "is_evicted": False,
                     "metadata": {
                         "uploaded_by": username,
                         "device_type": "Bilgisayar",
                         "uploaded_at": now_str,
                         "last_modified_by": username,
                         "tags": [],
                         "references": [],
                         "comments": []
                     }}
                )
                
        def bg_upload(f_list, d_list):
            import time
            if getattr(self.app, "drive", None) and getattr(self.app.drive, "service", None):
                fid = self.p.get("shared_drive_folder_id")
                if not fid:
                    fid = self.app.drive.get_or_create_project_folder(self.p["ad"])
                if fid: 
                    dos_list = self.p.get("dosyalar", [])
                    for lb_id in d_list:
                        self.app.drive.get_or_create_drive_id_for_labmate_folder(lb_id, dos_list, fid)
                        time.sleep(1)  # Klasör oluşturma arası throttle
                    for fp, parent_lb_id in f_list: 
                        target_drive_id = self.app.drive.get_or_create_drive_id_for_labmate_folder(parent_lb_id, dos_list, fid)
                        drive_file_id = self.app.drive.upload_data_file(fp, target_drive_id)
                        if drive_file_id:
                            for d in dos_list:
                                if d.get("path") == fp:
                                    d["drive_id"] = drive_file_id
                                    break
                        time.sleep(2)  # Dosya yükleme arası throttle
                    self.app._proje_guncelle_sync(self.p)
            try: self.app.active_uploads.remove(threading.current_thread())
            except Exception: pass

        if files_to_upload or folders_to_create:
            import threading
            t = threading.Thread(target=bg_upload, args=(files_to_upload, folders_to_create), daemon=True)
            self.app.active_uploads.append(t); t.start()

        self.app._proje_guncelle_sync(self.p); self._dos_listele()

    # ── Dosya Ekle ────────────────────────────────────────────────────────
    def _dosya_ekle(self):
        pid = self._get_selected_folder_id()
        files, _ = QFileDialog.getOpenFileNames(self, "Dosya Seç")
        if not files:
            return
        _ensure_dirs()
        # ── 1) Tüm dosyaları kopyala ve proje listesine ekle ──
        upload_tasks = []  # [(local_copy_path, pid, is_local_only)]
        for y in files:
            ext = os.path.splitext(y)[1]
            unique_name = f"{uuid.uuid4().hex[:12]}{ext}"
            local_copy_path = os.path.join(UPLOADS_DIR, unique_name)
            try:
                shutil.copy2(y, local_copy_path)
            except Exception as e:
                print(f"[HATA] Dosya kopyalanamadi: {e}")
                local_copy_path = y
                
            username = self.app.get_user_display_name().split(",")[0].strip()
            now_str = datetime.datetime.now().strftime("%d.%m.%Y %H:%M")
            self.p.setdefault("dosyalar", []).append(
                {"id": str(uuid.uuid4())[:12], "type": "file",
                 "name": os.path.basename(y), "path": local_copy_path, "parent": pid,
                 "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO", "is_evicted": False,
                 "metadata": {
                     "uploaded_by": username,
                     "device_type": "Bilgisayar",
                     "uploaded_at": now_str,
                     "last_modified_by": username,
                     "tags": [],
                     "references": [],
                     "comments": []
                 }}
            )
            self.app.audit_log_ekle(self.p['id'], f"Dosya eklendi: '{os.path.basename(y)}'", action="DOSYA_EKLENDI", target=os.path.basename(y))
            # Storage policy kontrolü
            _storage_policy = "AUTO"
            for _d in self.p.get("dosyalar", []):
                if _d.get("path") == local_copy_path:
                    _storage_policy = _d.get("storage_policy", "AUTO")
                    break
            upload_tasks.append((local_copy_path, pid, _storage_policy == "LOCAL"))

        # ── 2) Tek arka plan thread'inde tümünü sırayla yükle (throttled) ──
        if upload_tasks:
            def bg_upload_all(tasks):
                """Tüm dosyaları tek thread'de sırayla yükle — thread patlamasını engeller."""
                import time
                for file_path, parent_lb_id, is_local_only in tasks:
                    if is_local_only:
                        continue
                    if getattr(self.app, "drive", None) and getattr(self.app.drive, "service", None):
                        fid = self.p.get("shared_drive_folder_id")
                        if not fid:
                            fid = self.app.drive.get_or_create_project_folder(self.p["ad"])
                        if fid:
                            dos_list = self.p.get("dosyalar", [])
                            target_drive_id = self.app.drive.get_or_create_drive_id_for_labmate_folder(parent_lb_id, dos_list, fid)
                            drive_file_id = self.app.drive.upload_data_file(file_path, target_drive_id)
                            if drive_file_id:
                                for d in dos_list:
                                    if d.get("path") == file_path:
                                        d["drive_id"] = drive_file_id
                                        break
                            self.app._proje_guncelle_sync(self.p)
                    # Dosyalar arası throttle — Drive quota koruması
                    time.sleep(2)
                try: self.app.active_uploads.remove(threading.current_thread())
                except Exception: pass

            import threading
            t = threading.Thread(target=bg_upload_all, args=(upload_tasks,), daemon=True)
            self.app.active_uploads.append(t); t.start()

        if files:
            self.app.audit_log_ekle(self.p.get('id'), f"{len(files)} adet dosya eklendi.", action="DOSYA_OLUSTURMA", target="Toplu Yükleme")
        self.app._proje_guncelle_sync(self.p); self._dos_listele()

    # ── Tablo Oluştur ─────────────────────────────────────────────────────
    def _tablo_olustur(self):
        dlg = TabloOlusturucuDialog(self)
        if dlg.exec_() == QDialog.Accepted and dlg.saved_path:
            pid = self._get_selected_folder_id()
            username = self.app.get_user_display_name().split(",")[0].strip()
            now_str = datetime.datetime.now().strftime("%d.%m.%Y %H:%M")
            self.p.setdefault("dosyalar", []).append(
                {"id": str(uuid.uuid4())[:12], "type": "file",
                 "name": dlg.saved_name, "path": dlg.saved_path, "parent": pid,
                 "last_opened_at": None, "access_count": 0, "storage_policy": "AUTO", "is_evicted": False,
                 "metadata": {
                     "uploaded_by": username,
                     "device_type": "Bilgisayar",
                     "uploaded_at": now_str,
                     "last_modified_by": username,
                     "tags": [],
                     "references": [],
                     "comments": []
                 }}
            )
            self.app.audit_log_ekle(self.p.get('id'), f"Tablo oluşturuldu: '{dlg.saved_name}'", action="DOSYA_OLUSTURMA", target=dlg.saved_name)
            def bg_upload(file_path, parent_lb_id):
                if getattr(self.app, "drive", None) and getattr(self.app.drive, "service", None):
                    fid = self.p.get("shared_drive_folder_id")
                    if not fid:
                        fid = self.app.drive.get_or_create_project_folder(self.p["ad"])
                    if fid: 
                        dos_list = self.p.get("dosyalar", [])
                        target_drive_id = self.app.drive.get_or_create_drive_id_for_labmate_folder(parent_lb_id, dos_list, fid)
                        drive_file_id = self.app.drive.upload_data_file(file_path, target_drive_id)
                        if drive_file_id:
                            for d in dos_list:
                                if d.get("path") == file_path:
                                    d["drive_id"] = drive_file_id
                                    break
                        self.app._proje_guncelle_sync(self.p)
                try: self.app.active_uploads.remove(threading.current_thread())
                except: pass
            import threading
            t = threading.Thread(target=bg_upload, args=(dlg.saved_path, pid), daemon=True)
            self.app.active_uploads.append(t); t.start()
            
            self.app._proje_guncelle_sync(self.p); self._dos_listele()

    def _dosyalari_senkronize_et(self):
        target = self.p.get("shared_drive_folder_id")
        def bg_sync():
            if not getattr(self.app, "drive", None) or not getattr(self.app.drive, "service", None):
                self.app.log_ekle("Drive bağlantısı yok.")
                return
            self.app.drive._log("Drive'dan güncel proje dizilimi çekiliyor...")
            new_data = self.app.drive.download_project_json(self.p["id"], target)
            if new_data:
                import os, json
                p_path = os.path.join(PROJECTS_DIR, f"LM_Project_{self.p['id']}.json")
                with open(p_path, "w", encoding="utf-8") as f:
                    json.dump(new_data, f, ensure_ascii=False, indent=4)
                self.app.projeler[self.p["id"]] = new_data
                self.p.clear()
                self.p.update(new_data)
                self.app.drive._log("En güncel ağaç yapısı UI'ye senkronize edildi.")
                from PyQt5.QtCore import QMetaObject, Qt
                QMetaObject.invokeMethod(self, "_dos_listele", Qt.QueuedConnection)
            else:
                self.app.drive._log("Drive üzerinde güncel/farklı bir metadata bulunamadı.")
        import threading
        t = threading.Thread(target=bg_sync, daemon=True)
        self.app.active_uploads.append(t); t.start()

    # ── Dosya Aç ─────────────────────────────────────────────────────────
    def _dosya_ac(self):
        item = self.tree_dos.currentItem()
        if not item: return
        did   = item.data(0, Qt.UserRole)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        yol = item.text(1)
        self._dosya_ac_yol(yol, entry)

    # ── Bağlam Menüsü ─────────────────────────────────────────────────────
    def _yenile_dosya_gorunumu(self):
        if hasattr(self, 'tree_dos'): self._dos_listele()
        if hasattr(self, 'list_pencere'): self._pencere_doldur("")

    def _dos_tasi_by_id(self, did):
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry: return
        dlg = MoveDialog(self.app.projeler, did, self.p["id"], self)
        if dlg.exec_() != QDialog.Accepted:
            return
        target_pid, target_fid = dlg.get_target()
        if target_pid == self.p["id"]:
            entry["parent"] = target_fid
            self.app.audit_log_ekle(self.p['id'], f"'{entry['name']}' dosyası proje içinde taşındı.", action="DOSYA_TASINDI", target=entry['name'])
            self.app._proje_guncelle_sync(self.p); self._yenile_dosya_gorunumu()
        else:
            self.p["dosyalar"] = [d for d in self.p.get("dosyalar", []) if d["id"] != did]
            entry["parent"] = target_fid
            target_proje = self.app.projeler.get(target_pid)
            if target_proje:
                target_proje.setdefault("dosyalar", []).append(entry)
                self.app.audit_log_ekle(target_pid, f"'{entry['name']}' dosyası bu projeye taşındı.", action="DOSYA_TASINDI", target=entry['name'])
                self.app._proje_guncelle_sync(target_proje)
            self.app.audit_log_ekle(self.p['id'], f"'{entry['name']}' dosyası başka projeye taşındı.", action="DOSYA_TASINDI", target=entry['name'])
            self.app._proje_guncelle_sync(self.p); self._yenile_dosya_gorunumu()

    def _dos_indir_by_id(self, did):
        import shutil
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry or not entry.get("path"): return
        kaynak = entry["path"]
        if not os.path.exists(kaynak):
            ModernMessageBox.warning(self, "Hata", f"Kaynak bulunamadı:\n{kaynak}"); return
        if entry["type"] == "folder":
            hedef_dir = QFileDialog.getExistingDirectory(self, "İndirilecek Klasörü Seç")
            if not hedef_dir: return
            hedef = os.path.join(hedef_dir, os.path.basename(kaynak))
            if os.path.exists(hedef):
                if ModernMessageBox.question(self, "Üzerine Yaz",
                    f"'{os.path.basename(hedef)}' zaten mevcut. Üzerine yazılsın mı?",
                    QMessageBox.Yes | QMessageBox.No) != QMessageBox.Yes: return
                shutil.rmtree(hedef)
            try:
                shutil.copytree(kaynak, hedef)
                self.app.audit_log_ekle(self.p['id'], f"'{entry['name']}' klasörü indirildi.", action="DOSYA_INDIRME", target=entry['name'])
                ModernMessageBox.information(self, "İndirildi", f"Klasör kopyalandı:\n{hedef}")
            except Exception as e:
                ModernMessageBox.warning(self, "Hata", f"Klasör kopyalanamadı:\n{e}")
        else:
            ext = os.path.splitext(entry["name"])[1]
            hedef, _ = QFileDialog.getSaveFileName(self, "Kayıt Yerini Seç",
                os.path.join(os.path.expanduser("~"), entry["name"]),
                f"Dosyalar (*{ext});;Tüm Dosyalar (*)")
            if not hedef: return
            try:
                shutil.copy2(kaynak, hedef)
                self.app.audit_log_ekle(self.p['id'], f"'{entry['name']}' dosyası indirildi.", action="DOSYA_INDIRME", target=entry['name'])
                ModernMessageBox.information(self, "İndirildi", f"Dosya kaydedildi:\n{hedef}")
            except Exception as e:
                ModernMessageBox.warning(self, "Hata", f"Dosya kaydedilemedi:\n{e}")

    def _dos_detay_goster(self, entry):
        dlg = DosyaDetayDialog(entry, self)
        dlg.exec_()

    def _dos_yorum_ekle(self, entry):
        try:
            dlg = DosyaYorumlariDialog(entry, self.app)
            dlg.exec_()
        except Exception as e:
            import traceback
            traceback.print_exc()
            ModernMessageBox.warning(self, "Hata Yorum", str(e))
        
        if hasattr(self, 'metadata_panel') and self.metadata_panel.file_node and self.metadata_panel.file_node["id"] == entry["id"]:
            self.metadata_panel.load_file(entry)
        self._yenile_dosya_gorunumu()

    def _show_file_context_menu(self, entry, global_pos, is_tree_item, item):
        if not entry: return
        did = entry["id"]
        menu = QMenu(self); menu.setStyleSheet(get_style())
        
        a_ac = menu.addAction("📂  Aç / Gir")
        
        a_indir = menu.addAction("⬇  İndir")
        if entry["type"] == "folder":
            a_indir.setEnabled(bool(entry.get("path")))
        else:
            a_indir.setEnabled(bool(entry.get("path")))
            
        menu.addSeparator()
        
        a_force_local = None
        a_force_cloud = None
        if entry["type"] == "file":
            a_force_local = menu.addAction("💻  Sadece Yerelde")
            a_force_local.setCheckable(True)
            a_force_local.setChecked(entry.get("storage_policy") == "FORCE_LOCAL")
            
            a_force_cloud = menu.addAction("☁️  Sadece Bulutta")
            a_force_cloud.setCheckable(True)
            a_force_cloud.setChecked(entry.get("storage_policy") == "FORCE_CLOUD")
            
            menu.addSeparator()
            
        a_ren  = menu.addAction(f"{_ico('rename')}  Yeniden Adlandır")
        a_move = menu.addAction(f"{_ico('move')}  Taşı")
        
        a_detay = menu.addAction("ℹ️  Detay")
        a_gecmis = menu.addAction("🕒  Sürüm Geçmişi (Bulut/Senkron)")
        a_git_gecmis = menu.addAction("📜  Git Sürüm Geçmişi (Yerel Commit)")
        a_yorum = menu.addAction("💬  Yorumlar")
        
        menu.addSeparator()
        
        a_unlock = None
        if entry["type"] == "file":
            lock_name = f"~{entry.get('name', '')}.lock"
            if self.app.active_locks.get(lock_name):
                a_unlock = menu.addAction("🔓  Kilidi Zorla Kır (Force Unlock)")
                menu.addSeparator()
                
        a_del  = menu.addAction(f"{_ico('delete')}  Sil")
        
        act = menu.exec_(global_pos)
        if not act: return
        
        if act == a_ac:
            if is_tree_item:
                self._dos_cift_tikla(item, 0)
            else:
                self._pencere_cift_tikla(item)
        elif act == a_indir:
            self._dos_indir_by_id(did)
        elif a_force_local and act == a_force_local:
            if a_force_local.isChecked():
                self._force_local(entry)
            else:
                entry["storage_policy"] = "AUTO"
                self.app._proje_guncelle_sync(self.p)
            self._yenile_dosya_gorunumu()
        elif a_force_cloud and act == a_force_cloud:
            if a_force_cloud.isChecked():
                self._force_cloud(entry)
            else:
                entry["storage_policy"] = "AUTO"
                self.app._proje_guncelle_sync(self.p)
            self._yenile_dosya_gorunumu()
        elif act == a_ren:
            self._dos_yeniden_adlandir_by_id(did)
        elif act == a_move:
            self._dos_tasi_by_id(did)
        elif act == a_detay:
            self._dos_detay_goster(entry)
        elif act == a_gecmis:
            try:
                dlg = DosyaGecmisiDialog(self.app, entry, self)
                dlg.exec_()
            except Exception as e:
                import traceback
                traceback.print_exc()
                ModernMessageBox.warning(self, "Hata Geçmiş", str(e))
        elif act == a_git_gecmis:
            try:
                from git_manager import GitHistoryDialog
                yol = entry.get("path") or entry.get("local_path") or ""
                if yol and os.path.exists(yol):
                    dlg = GitHistoryDialog(yol, self)
                    dlg.exec_()
                else:
                    ModernMessageBox.warning(self, "Bilgi", "Bu dosya için yerel disk yolu bulunamadı veya dosya mevcut değil.")
            except Exception as e:
                import traceback
                traceback.print_exc()
                ModernMessageBox.warning(self, "Git Geçmiş Hatası", str(e))
        elif act == a_yorum:
            self._dos_yorum_ekle(entry)
        elif a_unlock and act == a_unlock:
            self._force_unlock(entry)
        elif act == a_del:
            self._dos_sil_by_id(did)

    def _dos_menu(self, pos):
        item = self.tree_dos.itemAt(pos)
        if not item: return
        did   = item.data(0, Qt.UserRole)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        self._show_file_context_menu(entry, self.tree_dos.viewport().mapToGlobal(pos), is_tree_item=True, item=item)

    def _force_cloud(self, entry):
        entry["storage_policy"] = "FORCE_CLOUD"
        did = entry.get("drive_id")
        if not did or not getattr(self.app, "drive", None) or not getattr(self.app.drive, "service", None):
            ModernMessageBox.warning(self, "Hata", "Dosya henüz Drive'a yüklenmemiş.")
            return
        def _do_evict():
            try:
                req = self.app.drive.service.files().get(fileId=did, fields="id")
                with self.app.drive._api_lock:
                    res = self.app.drive._execute_with_timeout(req, timeout_seconds=30)
                if res is None:
                    self.app.log_ekle("[Storage] Force Cloud Hatası: API zaman aşımı")
                    return
                if res and "id" in res:
                    local_path = entry.get("path")
                    import os
                    if local_path and os.path.exists(local_path):
                        os.remove(local_path)
                        entry["is_evicted"] = True
                        self.app.log_ekle(f"[Storage] Evicted dormant file: {entry.get('name')}")
                        self.app._proje_guncelle_sync(self.p)
            except Exception as e:
                self.app.log_ekle(f"[Storage] Force Cloud Hatası: {e}")
        import threading
        threading.Thread(target=_do_evict, daemon=True).start()

    def _force_local(self, entry):
        entry["storage_policy"] = "FORCE_LOCAL"
        if entry.get("is_evicted", False):
            if getattr(self.app, "drive", None) and getattr(self.app.drive, "service", None):
                did = entry.get("drive_id")
                if did:
                    self.app.log_ekle(f"[Storage] Lazy-loaded file: {entry.get('name')}")
                    def _do_download():
                        try:
                            import io, os
                            from googleapiclient.http import MediaIoBaseDownload
                            request = self.app.drive.service.files().get_media(fileId=did)
                            fh = io.BytesIO()
                            downloader = MediaIoBaseDownload(fh, request)
                            done = False
                            while not done:
                                _, done = downloader.next_chunk()
                            yol = entry.get("path")
                            os.makedirs(os.path.dirname(yol), exist_ok=True)
                            with open(yol, "wb") as f:
                                f.write(fh.getvalue())
                            entry["is_evicted"] = False
                            self.app._proje_guncelle_sync(self.p)
                        except Exception as e:
                            self.app.log_ekle(f"[Storage] Download Error: {e}")
                    import threading
                    threading.Thread(target=_do_download, daemon=True).start()
        else:
            self.app._proje_guncelle_sync(self.p)

    # ── İndir ─────────────────────────────────────────────────────────────
    def _dos_indir(self, item):
        import shutil
        did   = item.data(0, Qt.UserRole)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry or not entry.get("path"): return
        kaynak = entry["path"]
        if not os.path.exists(kaynak):
            ModernMessageBox.warning(self, "Hata", f"Kaynak bulunamadı:\n{kaynak}"); return
        if entry["type"] == "folder":
            hedef_dir = QFileDialog.getExistingDirectory(self, "İndirilecek Klasörü Seç")
            if not hedef_dir: return
            hedef = os.path.join(hedef_dir, os.path.basename(kaynak))
            if os.path.exists(hedef):
                if ModernMessageBox.question(self, "Üzerine Yaz",
                    f"'{os.path.basename(hedef)}' zaten mevcut. Üzerine yazılsın mı?",
                    QMessageBox.Yes | QMessageBox.No) != QMessageBox.Yes: return
                shutil.rmtree(hedef)
            try:
                shutil.copytree(kaynak, hedef)
                self.app.audit_log_ekle(self.p['id'], f"'{entry['name']}' klasörü indirildi.", action="DOSYA_INDIRME", target=entry['name'])
                ModernMessageBox.information(self, "İndirildi", f"Klasör kopyalandı:\n{hedef}")
            except Exception as e:
                ModernMessageBox.warning(self, "Hata", f"Klasör kopyalanamadı:\n{e}")
        else:
            ext = os.path.splitext(entry["name"])[1]
            hedef, _ = QFileDialog.getSaveFileName(self, "Kayıt Yerini Seç",
                os.path.join(os.path.expanduser("~"), entry["name"]),
                f"Dosyalar (*{ext});;Tüm Dosyalar (*)")
            if not hedef: return
            try:
                shutil.copy2(kaynak, hedef)
                self.app.audit_log_ekle(self.p['id'], f"'{entry['name']}' dosyası indirildi.", action="DOSYA_INDIRME", target=entry['name'])
                ModernMessageBox.information(self, "İndirildi", f"Dosya kaydedildi:\n{hedef}")
            except Exception as e:
                ModernMessageBox.warning(self, "Hata", f"Dosya kaydedilemedi:\n{e}")

    # ── Tek Tıkla Dosya Aç ────────────────────────────────────────────────
    def _show_metadata_tree(self, item, col):
        did = item.data(0, Qt.UserRole)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry or entry["type"] == "folder":
            self.metadata_scroll.hide()
            return
        self.metadata_panel.load_file(entry)
        self.metadata_scroll.show()
        self.dos_splitter.setSizes([700, 450])

    def _dos_cift_tikla(self, item, col):
        """Dosyaya (klasör değil) çift tıklayınca OS varsayılan uygulamasıyla açar."""
        did   = item.data(0, Qt.UserRole)
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == did), None)
        if not entry or entry["type"] == "folder": return
        
        # Kilit kontrolü
        fname = entry.get("name", "")
        lock_name = f"~{fname}.lock"
        lock_info = self.app.active_locks.get(lock_name)
        is_readonly = False
        if lock_info:
            import time
            locked_by = lock_info.get("user", "Bilinmiyor")
            reply = ModernMessageBox.question(self, "Dosya Kilitli 🔒",
                f"Bu dosya şu an <b>{locked_by}</b> tarafından düzenleniyor.\n\n"
                f"Değişiklik yaparsanız çakışma olabilir. Dosyayı salt okunur (read-only) kopyası olarak açmak ister misiniz?",
                QMessageBox.Yes | QMessageBox.No)
            
            if reply != QMessageBox.Yes:
                return
            is_readonly = True
        
        yol = entry.get("path", "")
        self._dosya_ac_yol(yol, entry, is_readonly)

    def _open_reference(self, ref_id):
        entry = next((d for d in self.p.get("dosyalar", []) if d["id"] == ref_id), None)
        if entry:
            self._dosya_ac_yol(entry.get("path", ""), entry)

    def _dosya_ac_yol(self, yol, entry=None, is_readonly=False):
        """Verilen yolu OS varsayılan uygulamasıyla açar. Salt okunursa temp kopyasını açar."""
        if yol and yol.lower().endswith(".tex"):
            from latex_editor import LaTeXEditorWindow
            if not hasattr(self.app, "active_latex_editors"):
                self.app.active_latex_editors = {}
            abs_yol = os.path.abspath(yol)
            if abs_yol in self.app.active_latex_editors:
                self.app.active_latex_editors[abs_yol].raise_()
                self.app.active_latex_editors[abs_yol].activateWindow()
            else:
                editor = LaTeXEditorWindow(parent=self.app, file_path=yol, project_data=self.p)
                self.app.active_latex_editors[abs_yol] = editor
                editor.show()
            return

        # Cross-platform dosya yolu cozumleme
        if yol and not os.path.exists(yol):
            dosya_adi = entry.get("name", os.path.basename(yol))
            yeni_yol = os.path.join(UPLOADS_DIR, dosya_adi)
            if os.path.dirname(yol) != os.path.dirname(yeni_yol):
                yol = yeni_yol
                entry["path"] = yol

        if entry and entry.get("type") == "file":
            # PRIORITIZED SYNC ON OPEN — sadece tıklama; işaretsiz/AUTO
            # dosyada buluttan çekme YOK (kullanıcı "görünsün ama
            # indirmesin" istedi; indirme yalnız FORCE_LOCAL/işaretli
            # ya da web open_file_by_id ile).
            from core.drive import wants_local_copy
            if (
                getattr(self.app, "drive", None)
                and getattr(self.app.drive, "service", None)
                and wants_local_copy(entry)
            ):
                did = entry.get("drive_id")
                if did:
                    self.app.bg_sync_manager.pause_flag = True
                    self.app.log_ekle(f"Eşitleniyor (Öncelikli): {entry.get('name')}")
                    try:
                        import datetime, os
                        from core.drive import apply_cloud_mtime
                        meta = self.app.drive.get_file_metadata(did, fields="id, modifiedTime")
                        if meta and "modifiedTime" in meta:
                            cloud_dt = datetime.datetime.strptime(meta["modifiedTime"].replace('Z',''), "%Y-%m-%dT%H:%M:%S.%f" if '.' in meta["modifiedTime"] else "%Y-%m-%dT%H:%M:%S")
                            if entry.get("is_evicted", False) or not os.path.exists(yol):
                                data = self.app.drive.download_file_head(did)
                                if data:
                                    os.makedirs(os.path.dirname(yol), exist_ok=True)
                                    with open(yol, "wb") as f: f.write(data)
                                    apply_cloud_mtime(yol, meta["modifiedTime"])
                                    entry["is_evicted"] = False
                            else:
                                local_dt = datetime.datetime.fromtimestamp(os.path.getmtime(yol), datetime.timezone.utc).replace(tzinfo=None)
                                diff = (cloud_dt - local_dt).total_seconds()
                                if diff > 10:
                                    data = self.app.drive.download_file_head(did)
                                    if data:
                                        with open(yol, "wb") as f: f.write(data)
                                        apply_cloud_mtime(yol, meta["modifiedTime"])
                                elif diff < -10:
                                    self.app.drive.update_file_head(did, yol)
                    except Exception as e:
                        self.app.log_ekle(f"Eşitleme hatası: {e}")
                    finally:
                        self.app.bg_sync_manager.pause_flag = False
            
            # HOT TIERING & ACCESS STATS
            import datetime
            entry["last_opened_at"] = datetime.datetime.now().isoformat()
            entry["access_count"] = entry.get("access_count", 0) + 1
            if entry["access_count"] >= 5 and entry.get("storage_policy", "AUTO") == "AUTO":
                entry["storage_policy"] = "FORCE_LOCAL"
            self.app._proje_guncelle_sync(self.p)
            
        if not yol or not _safe_open(yol, self): return
        import subprocess, tempfile, shutil, stat
        
        open_yol = yol
        if is_readonly:
            fd, temp_path = tempfile.mkstemp(suffix=os.path.splitext(yol)[1], prefix="readonly_")
            os.close(fd)
            shutil.copy2(yol, temp_path)
            if IS_WINDOWS:
                try:
                    import ctypes
                    ctypes.windll.kernel32.SetFileAttributesW(temp_path, 0x01)
                except Exception:
                    pass
            else:
                os.chmod(temp_path, stat.S_IREAD)
            open_yol = temp_path

        try:
            if IS_WINDOWS:   os.startfile(open_yol)
            elif IS_MAC:     subprocess.Popen(["open", open_yol])
            else:            subprocess.Popen(["xdg-open", open_yol])
        except Exception as e:
            ModernMessageBox.warning(self, "Hata", f"Dosya açılamadı:\n{e}")
            return
            
        if is_readonly:
            return # Takip ve kilit işlemleri yapılmaz
        
        # Dosyayı takibe al (Otomatik senkronizasyon için)
        if open_yol and os.path.exists(open_yol):
            self.app.file_watcher.addPath(open_yol)
            self.app.log_ekle(f"Dosya takibe alındı (Auto-Sync): {os.path.basename(open_yol)}")
        
        # Drive'a kilit dosyası yükle
        if entry and getattr(self.app, "drive", None) and getattr(self.app.drive, "service", None):
            import time
            fname = entry.get("name", os.path.basename(yol))
            lock_name = f"~{fname}.lock"
            user_name = self.app.get_user_display_name().split(",")[0].strip()
            lock_json = {"user": user_name, "timestamp": int(time.time())}
            fid = self.p.get("shared_drive_folder_id")
            if fid:
                def bg_lock():
                    self.app.drive.upload_lock_file(lock_name, lock_json, fid)
                    self.app.active_locks[lock_name] = lock_json
                threading.Thread(target=bg_lock, daemon=True).start()

    def _force_unlock(self, entry):
        """Kilitli dosyanın kilidini güvenlik uyarısı ile zorla kırar."""
        if not entry: return
        fname = entry.get("name", "")
        lock_name = f"~{fname}.lock"
        lock_info = self.app.active_locks.get(lock_name)
        if not lock_info: return
        
        locked_by = lock_info.get("user", "Bilinmiyor")
        
        # Güvenlik bariyeri
        ans = ModernMessageBox.warning(self, "⚠️ Dikkat! Kilidi Kırmak Üzeresiniz",
            f"<b>Bu dosya şu an <span style='color:#e74c3c'>{locked_by}</span> tarafından "
            f"düzenleniyor görünüyor.</b><br><br>"
            f"Kilidi kırmak, onun <b>kaydedilmemiş değişikliklerinin kaybolmasına</b> "
            f"neden olabilir.<br><br>"
            f"<i>Eğer uygulama çöktüyse veya bağlantı kopmuşsa kilidi kırabilirsiniz.</i><br><br>"
            f"<b>Emin misiniz?</b>",
            QMessageBox.Yes | QMessageBox.No, QMessageBox.No)
        
        if ans != QMessageBox.Yes: return
        
        # Drive'dan kilidi sil
        fid = self.p.get("shared_drive_folder_id")
        if fid and getattr(self.app, "drive", None) and getattr(self.app.drive, "service", None):
            def bg_delete_lock():
                self.app.drive.delete_lock_file(lock_name, fid)
            threading.Thread(target=bg_delete_lock, daemon=True).start()
        
        # Yerel kilit listesinden kaldır
        if lock_name in self.app.active_locks:
            del self.app.active_locks[lock_name]
        
        # Audit Log — Proje lab defterine kayıt
        current_user = self.app.get_user_display_name().split(",")[0].strip()
        audit_msg = f"🔓 {current_user}, {locked_by}'e ait '{fname}' dosyasının kilidini zorla kırdı."
        self.p.setdefault("lab_defteri", []).append({
            "tarih": datetime.datetime.now().strftime("%d.%m.%Y %H:%M:%S"),
            "kimler": current_user,
            "icerik": audit_msg
        })
        self.app._proje_guncelle_sync(self.p)
        self.app.log_ekle(audit_msg)
        
        # UI'ı yenile
        if hasattr(self, 'tree_dos'): self._dos_listele()
        if hasattr(self, 'list_pencere'): self._pencere_doldur("")
        ModernMessageBox.information(self, "Kilit Kırıldı", f"'{fname}' dosyasının kilidi başarıyla kaldırıldı.")

    # ── Yeniden Adlandır ──────────────────────────────────────────────────
    def _dos_yeniden_adlandir(self, item):
        self._dos_yeniden_adlandir_by_id(item.data(0, Qt.UserRole))

    # ── Taşı ──────────────────────────────────────────────────────────────
    def _dos_tasi(self, item):
        self._dos_tasi_by_id(item.data(0, Qt.UserRole))

    # ── Sil (onaylı, klasörde rekürsif) ───────────────────────────────────
    def _dos_sil(self, item):
        self._dos_sil_by_id(item.data(0, Qt.UserRole))



