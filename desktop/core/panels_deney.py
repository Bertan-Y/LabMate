# -*- coding: utf-8 -*-
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
import time

# QDateEdit/QPlainTextEdit import stub'da (import.py) yok — açık import gerek (panels_proje'deki QStackedWidget deseniyle aynı)
from PyQt5.QtCore import QDate
from PyQt5.QtWidgets import QDateEdit, QPlainTextEdit

from core.dialogs_common import ModernMessageBox, BaseDialog
from core.ui_kit import make_btn, make_label, SmoothScrollHelper
from core.theme import get_style
from core import theme as _theme
from core.lab_widgets import LabTubeWidget, LabBottleWidget, MicroplateWidget
from core.petri_panel import PetriSetupPanel
from core.duzenek_helper import normalize_duzenekler
from core.erlen_logic import (
    ERLEN_STATUS_TITLES,
    hesapla_buyume_kinetigi,
    normalize_erlen_dict,
    toplam_hacim_ml,
)
from core.dialogs_project import (
    NotEkleDialog, ProsedurDialog, ErtelemeDialog, HesapSihirbaziDialog,
    ProsedurQrPaylasDialog, ProsedurQrIcerAktarDialog,
)
from core.uyeler import display_ad
from core.backend_web import _normalize_assigned_to, aktif_kullanici_adi
from core.planner_share import (
    deney_bul, gorev_durum_etiketi, gorev_durum_kodu, gorev_durum_renk,
    gorev_etkin_tarihi, gorev_durum_uygula, erteleme_talebi_uygula,
    talep_kararini_uygula, hafta_gunleri, gorevleri_sirala,
)
from planner_logic import kullanici_goreve_atanmis_mi, kullanici_erteleme_onaylayabilir_mi

# ══════════════════════════════════════════════════════════════════════════════
#  DENEY DURUMU — Türkçe etiket + tema paleti renk anahtarı (LIGHT/DARK uyumlu)
# ══════════════════════════════════════════════════════════════════════════════
DURUM_ETIKET = {
    "ACTIVE": "Aktif",
    "PAUSED": "Duraklatıldı",
    "COMPLETED": "Bitti",
    "FINISHED": "Bitti",
    "CANCELLED": "İptal",
}
_DURUM_RENK_ANAHTAR = {
    "ACTIVE": "success",
    "PAUSED": "warn",
    "COMPLETED": "success",
    "FINISHED": "success",
    "CANCELLED": "danger",
}


def durum_etiket(durum):
    """Deney durum kodunu (ACTIVE/PAUSED/...) Türkçe etikete çevirir."""
    return DURUM_ETIKET.get(durum, durum or "—")


def durum_renk(durum):
    """Deney durumu için tema paleti rengini döndürür (LIGHT ve DARK'ta okunur)."""
    t = _theme._CURRENT_THEME
    return t.get(_DURUM_RENK_ANAHTAR.get(durum, ""), t["text2"])


# ══════════════════════════════════════════════════════════════════════════════
#  PROTOKOL SAPMALARI — kategori/ciddiyet sözlükleri (mobil/web uyumlu)
# ══════════════════════════════════════════════════════════════════════════════
SAPMA_KATEGORILER = ["SICAKLIK", "SÜRE", "HACİM", "DERİŞİM", "MALZEME", "EKİPMAN", "DİĞER"]
SAPMA_CIDDIYETLER = ["DÜŞÜK", "ORTA", "YÜKSEK"]
# Ciddiyet → tema paleti renk anahtarı (durum_renk deseniyle aynı)
_SAPMA_CIDDIYET_RENK_ANAHTAR = {
    "DÜŞÜK": "success",
    "ORTA": "warn",
    "YÜKSEK": "danger",
}


def sapma_ciddiyet_renk(ciddiyet):
    """Sapma ciddiyeti için tema paleti rengini döndürür (LIGHT ve DARK'ta okunur)."""
    t = _theme._CURRENT_THEME
    return t.get(_SAPMA_CIDDIYET_RENK_ANAHTAR.get(ciddiyet, ""), t["text2"])


class DeneyEkleDialog(QDialog):
    def __init__(self, parent=None, uyeler=None):
        super().__init__(parent)
        self.setWindowTitle("Yeni Deney Başlat")
        self.resize(400, 360)
        self.setStyleSheet(get_style())
        lay = QVBoxLayout(self)
        
        lay.addWidget(make_label("Deney Adı*:", bold=True))
        self.ent_ad = QLineEdit()
        self.ent_ad.setPlaceholderText("Deney Adı")
        lay.addWidget(self.ent_ad)
        
        # Başlangıç tarihi: sabit string yerine QDateEdit (varsayılan bugün)
        lay.addWidget(make_label("Başlangıç Tarihi:", bold=True))
        self.dt_baslangic = QDateEdit(QDate.currentDate())
        self.dt_baslangic.setCalendarPopup(True)
        self.dt_baslangic.setDisplayFormat("dd.MM.yyyy")
        lay.addWidget(self.dt_baslangic)
        
        lay.addWidget(make_label("Planlanan Bitiş Tarihi* (Örn: 20.05.2026):", bold=True))
        self.ent_bitis = QLineEdit()
        self.ent_bitis.setPlaceholderText("20.05.2026")
        lay.addWidget(self.ent_bitis)
        
        # Sorumlu: proje üyelerinden seçilebilir (serbest giriş de açık)
        lay.addWidget(make_label("Sorumlu:", bold=True))
        self.cmb_sorumlu = QComboBox()
        self.cmb_sorumlu.setEditable(True)
        self.cmb_sorumlu.addItem("")
        for u in (uyeler or []):
            ad = display_ad(u)
            if ad:
                self.cmb_sorumlu.addItem(ad)
        if hasattr(self.cmb_sorumlu, "setPlaceholderText"):
            self.cmb_sorumlu.setPlaceholderText("Üye seçin veya elle yazın")
        lay.addWidget(self.cmb_sorumlu)
        
        lay.addWidget(make_label("Araştırmacılar (Virgülle ayırın):", bold=True))
        self.ent_arastirmaci = QLineEdit()
        self.ent_arastirmaci.setText("Araştırmacı")
        lay.addWidget(self.ent_arastirmaci)
        
        lay.addStretch()
        btn_lay = QHBoxLayout()
        btn_iptal = make_btn("İptal", "btn_secondary")
        btn_iptal.clicked.connect(self.reject)
        self.btn_baslat = make_btn("Başlat", "btn_primary")
        self.btn_baslat.clicked.connect(self.accept)
        btn_lay.addWidget(btn_iptal); btn_lay.addWidget(self.btn_baslat)
        lay.addLayout(btn_lay)

    def get_data(self):
        return {
            "ad": self.ent_ad.text().strip(),
            "planlananBitis": self.ent_bitis.text().strip(),
            "arastirmacilar": [x.strip() for x in self.ent_arastirmaci.text().split(",") if x.strip()],
            "sorumlu": self.cmb_sorumlu.currentText().strip(),
            "tarih": self.dt_baslangic.date().toString("dd.MM.yyyy"),
        }


class DeneyDuzenleDialog(BaseDialog):
    """Deneyin yalnızca sorumlu ve durum alanlarını düzenlemek için diyalog.

    Ad/tarih alanları web tarafında düzenlenir; bu diyalog PyQt panelinden
    en kritik alan olan sorumlu ile durumu günceller.
    """
    def __init__(self, deney, uyeler=None, parent=None):
        super().__init__("Deneyi Düzenle", parent)
        self.resize(420, 280)
        self._header("Deneyi Düzenle", "Bu ekranda yalnızca sorumlu ve durum değiştirilebilir.")
        
        self.main_lay.addWidget(make_label("Sorumlu:", bold=True))
        self.ent_sorumlu = QComboBox()
        self.ent_sorumlu.setEditable(True)
        self.ent_sorumlu.addItem("")
        for u in (uyeler or []):
            ad = display_ad(u)
            if ad:
                self.ent_sorumlu.addItem(ad)
        self.ent_sorumlu.setCurrentText(deney.get("sorumlu", "") or "")
        if hasattr(self.ent_sorumlu, "setPlaceholderText"):
            self.ent_sorumlu.setPlaceholderText("Üye seçin veya elle yazın")
        self.main_lay.addWidget(self.ent_sorumlu)
        
        self.main_lay.addWidget(make_label("Durum:", bold=True))
        self.cmb_durum = QComboBox()
        # İki "Bitti" etiketi (COMPLETED/FINISHED) kasten ayrı item; findData doğru indeksi bulur
        for kod, etiket in DURUM_ETIKET.items():
            self.cmb_durum.addItem(etiket, kod)
        mevcut = deney.get("durum", "ACTIVE")
        idx = self.cmb_durum.findData(mevcut)
        self.cmb_durum.setCurrentIndex(idx if idx >= 0 else 0)
        self.main_lay.addWidget(self.cmb_durum)
        
        self._btn_row("Kaydet")

    def get_data(self):
        return {
            "sorumlu": self.ent_sorumlu.currentText().strip(),
            "durum": self.cmb_durum.currentData() or "ACTIVE",
        }


class SapmaEkleDialog(BaseDialog):
    """Protokol sapması ekleme diyalogu.

    Web/mobil uyumlu sapma şeması üretir:
    {id, zaman, adim_index, adim_metni, kategori, planlanan, gerceklesen,
     aciklama, ciddiyet, yazar}

    Adım index'i: 0 = adımsız sapma, 1+ = deneydeki gerçek adım numarası.
    (dialogs_project.py yasak olduğu için diyalog bu modülde tanımlıdır.)
    """
    def __init__(self, yazar="", parent=None):
        super().__init__("Protokol Sapması Ekle", parent)
        self.resize(480, 560)
        self._yazar = yazar or ""
        self._header("Protokol Sapması Ekle",
                     "Planlanan ve gerçekleşen değer arasındaki farkı kaydedin.")

        self.main_lay.addWidget(make_label("Kategori:", bold=True))
        self.cmb_kategori = QComboBox()
        for k in SAPMA_KATEGORILER:
            self.cmb_kategori.addItem(k)
        self.main_lay.addWidget(self.cmb_kategori)

        self.main_lay.addWidget(make_label("Ciddiyet:", bold=True))
        self.cmb_ciddiyet = QComboBox()
        for c in SAPMA_CIDDIYETLER:
            self.cmb_ciddiyet.addItem(c)
        self.cmb_ciddiyet.setCurrentIndex(1)  # varsayılan: ORTA
        self.main_lay.addWidget(self.cmb_ciddiyet)

        satir = QHBoxLayout(); satir.setSpacing(10)
        kol_adim = QVBoxLayout()
        kol_adim.addWidget(make_label("Adım No (0 = adımsız):", bold=True))
        self.spn_adim = QSpinBox()
        self.spn_adim.setRange(0, 999)
        self.spn_adim.setToolTip("0: deney geneline ait sapma — 1+: gerçek adım numarası")
        kol_adim.addWidget(self.spn_adim)
        satir.addLayout(kol_adim)
        kol_metin = QVBoxLayout()
        kol_metin.addWidget(make_label("Adım Metni (ops.):", bold=True))
        self.ent_adim_metni = QLineEdit()
        self.ent_adim_metni.setPlaceholderText("Örn: İnkübasyon 37°C'de")
        kol_metin.addWidget(self.ent_adim_metni)
        satir.addLayout(kol_metin, 1)
        self.main_lay.addLayout(satir)

        self.main_lay.addWidget(make_label("Planlanan:", bold=True))
        self.ent_planlanan = QLineEdit()
        self.ent_planlanan.setPlaceholderText("Örn: 37°C / 30 dk")
        self.main_lay.addWidget(self.ent_planlanan)

        self.main_lay.addWidget(make_label("Gerçekleşen:", bold=True))
        self.ent_gerceklesen = QLineEdit()
        self.ent_gerceklesen.setPlaceholderText("Örn: 42°C / 35 dk")
        self.main_lay.addWidget(self.ent_gerceklesen)

        self.main_lay.addWidget(make_label("Açıklama:", bold=True))
        self.txt_aciklama = QPlainTextEdit()
        self.txt_aciklama.setPlaceholderText("Sapmanın nedeni, etkisi, alınan önlem...")
        self.txt_aciklama.setMaximumHeight(110)
        self.main_lay.addWidget(self.txt_aciklama)

        self._btn_row("Kaydet")

    def get_data(self):
        """Sapma dict'i üretir (mobil/web uyumlu şema)."""
        return {
            "id": str(uuid.uuid4()),
            "zaman": datetime.now().strftime("%d.%m.%Y %H:%M"),
            "adim_index": int(self.spn_adim.value()),
            "adim_metni": self.ent_adim_metni.text().strip(),
            "kategori": self.cmb_kategori.currentText(),
            "planlanan": self.ent_planlanan.text().strip(),
            "gerceklesen": self.ent_gerceklesen.text().strip(),
            "aciklama": self.txt_aciklama.toPlainText().strip(),
            "ciddiyet": self.cmb_ciddiyet.currentText(),
            "yazar": self._yazar,
        }


class DeneyDetayPanel(QWidget):
    def __init__(self, proje, deney, stack_widget, app, parent=None):
        super().__init__(parent); self.proje = proje; self.deney = deney
        self.stack_widget = stack_widget; self.app = app
        # parent: ProjeDetayPanel — liste tazeleme için sakla (addWidget sonrası parent zinciri değişir)
        self._proje_panel = parent
        self.setStyleSheet(get_style()); main = QVBoxLayout(self); main.setContentsMargins(0,0,0,0); main.setSpacing(0)
        
        t = _theme._CURRENT_THEME
        top_bar = QFrame()
        top_bar.setStyleSheet(f"background-color: {t['bg2']}; border-bottom: 1px solid {t['border']};")
        tb_lay = QHBoxLayout(top_bar); tb_lay.setContentsMargins(16,12,16,12)
        b_back = make_btn("← Geri", "btn_secondary")
        b_back.clicked.connect(lambda: self.stack_widget.setCurrentIndex(0))
        tb_lay.addWidget(b_back)
        tb_lay.addWidget(make_label(f"Deney: {deney.get('ad','')}", bold=True, size=16))
        tb_lay.addStretch()
        b_hesap = make_btn("🧮 Hesapla", "btn_secondary")
        b_hesap.clicked.connect(self._cozelti_hesapla)
        tb_lay.addWidget(b_hesap)
        main.addWidget(top_bar)
        
        self.tabs = QTabWidget(); main.addWidget(self.tabs)
        
        self.tab_genel = QWidget(); self.tabs.addTab(self.tab_genel, "Genel Bilgiler")
        self.tab_duzenek = QWidget(); self.tabs.addTab(self.tab_duzenek, "Düzenekler")
        self.tab_prosedur = QWidget(); self.tabs.addTab(self.tab_prosedur, "Prosedürler")
        self.tab_defter = QWidget(); self.tabs.addTab(self.tab_defter, "Deney Defteri")
        self.tab_plan = QWidget(); self.tabs.addTab(self.tab_plan, "📅 Planlama")
        self.tab_sapma = QWidget(); self.tabs.addTab(self.tab_sapma, "Sapmalar")

        self._build_genel()
        self._build_duzenek()
        self._build_prosedur()
        self._build_defter()
        self._build_planlama()
        self._build_sapmalar()
        # Planlama sekmesi seçildiğinde görev/hafta listesi tazelensin
        # (proje panelinden dönen kullanıcı için veri her zaman güncel olsun)
        self.tabs.currentChanged.connect(self._sekme_degisti)

    def _build_genel(self):
        t = _theme._CURRENT_THEME
        lay = QVBoxLayout(self.tab_genel); lay.setContentsMargins(32,32,32,32); lay.setSpacing(16)
        card = QFrame(); card.setStyleSheet(f"QFrame {{ background-color: {t['bg2']}; border-radius: 12px; border: 1px solid {t['border']}; }}")
        c_lay = QGridLayout(card); c_lay.setContentsMargins(24,24,24,24); c_lay.setSpacing(16)
        
        c_lay.addWidget(make_label("Deney Adı:", bold=True, color=t["text2"]), 0, 0)
        self.lbl_ad = make_label(self.deney.get("ad", ""), color=t["accent"], size=14, bold=True)
        c_lay.addWidget(self.lbl_ad, 0, 1)
        
        c_lay.addWidget(make_label("Başlangıç Tarihi:", bold=True, color=t["text2"]), 1, 0)
        self.lbl_baslangic = make_label(self.deney.get("tarih", ""), color=t["text"], size=14)
        c_lay.addWidget(self.lbl_baslangic, 1, 1)
        
        c_lay.addWidget(make_label("Planlanan Bitiş:", bold=True, color=t["text2"]), 2, 0)
        self.lbl_bitis = make_label(self.deney.get("planlananBitis", ""), color=t["success"], size=14)
        c_lay.addWidget(self.lbl_bitis, 2, 1)
        
        c_lay.addWidget(make_label("Sorumlu:", bold=True, color=t["text2"]), 3, 0)
        self.lbl_sorumlu = make_label(self.deney.get("sorumlu", "") or "—", color=t["text"], size=14, bold=True)
        c_lay.addWidget(self.lbl_sorumlu, 3, 1)
        
        c_lay.addWidget(make_label("Araştırmacılar:", bold=True, color=t["text2"]), 4, 0)
        self.lbl_arastirmacilar = make_label(", ".join(self.deney.get("arastirmacilar", [])), color=t["warn"], size=14)
        c_lay.addWidget(self.lbl_arastirmacilar, 4, 1)
        
        c_lay.addWidget(make_label("Durum:", bold=True, color=t["text2"]), 5, 0)
        durum = self.deney.get("durum", "")
        self.lbl_durum = make_label(durum_etiket(durum), color=durum_renk(durum), size=14, bold=True)
        c_lay.addWidget(self.lbl_durum, 5, 1)
        
        lay.addWidget(card)
        
        # ── Kullanılan Örnekler ──
        hb = QHBoxLayout()
        hb.addWidget(make_label("Kullanılan Örnekler", bold=True, size=16, color=t["accent"]))
        hb.addStretch()
        btn_duzenle = make_btn("✏️ Düzenle", "btn_secondary")
        btn_duzenle.clicked.connect(self._deney_duzenle)
        hb.addWidget(btn_duzenle)
        btn_bagla = make_btn("＋ Örnek Bağla", "btn_secondary")
        btn_bagla.clicked.connect(self._ornek_bagla)
        hb.addWidget(btn_bagla)
        lay.addLayout(hb)

        self.tree_bagli = QTreeWidget(); self.tree_bagli.setColumnCount(3); self.tree_bagli.setHeaderLabels(["Örnek Adı", "Tip", "Tarih"])
        self.tree_bagli.header().setSectionResizeMode(0, QHeaderView.Stretch)
        self.tree_bagli.setAlternatingRowColors(True)
        self.tree_bagli.setContextMenuPolicy(Qt.CustomContextMenu)
        self.tree_bagli.customContextMenuRequested.connect(self._bagli_ornek_menu)
        lay.addWidget(self.tree_bagli)

        self._guncelle_bagli_ornekler()
        
        lay.addStretch()

    def _genel_yenile(self):
        """Genel Bilgiler kartını deney nesnesinden tazeler (düzenleme sonrası)."""
        t = _theme._CURRENT_THEME
        durum = self.deney.get("durum", "")
        self.lbl_ad.setText(self.deney.get("ad", ""))
        self.lbl_baslangic.setText(self.deney.get("tarih", ""))
        self.lbl_bitis.setText(self.deney.get("planlananBitis", ""))
        self.lbl_sorumlu.setText(self.deney.get("sorumlu", "") or "—")
        self.lbl_arastirmacilar.setText(", ".join(self.deney.get("arastirmacilar", [])))
        self.lbl_durum.setText(durum_etiket(durum))
        self.lbl_durum.setStyleSheet(f"color: {durum_renk(durum)};")

    def _cozelti_hesapla(self):
        """Çözelti Hesap Sihirbazı'nı açar (üst bar 🧮 Hesapla)."""
        dlg = HesapSihirbaziDialog(self)
        dlg.exec_()

    def _deney_duzenle(self):
        """Sorumlu + durum düzenleme akışı: dialog → deney nesnesini güncelle → refresh."""
        uyeler = self.proje.get("uyeler") or []
        dlg = DeneyDuzenleDialog(self.deney, uyeler, self)
        if dlg.exec_() != QDialog.Accepted:
            return
        data = dlg.get_data()
        eski_durum = self.deney.get("durum", "ACTIVE")
        eski_sorumlu = self.deney.get("sorumlu", "")
        if eski_sorumlu != data["sorumlu"] or eski_durum != data["durum"]:
            self.deney["sorumlu"] = data["sorumlu"]
            self.deney["durum"] = data["durum"]
            ad = self.deney.get("ad", "")
            self.app.audit_log_ekle(
                self.proje['id'],
                f"Deney '{ad}' düzenlendi: sorumlu='{data['sorumlu'] or '—'}', durum {eski_durum} -> {data['durum']}",
                action="DENEY_DUZENLENDI", target=ad,
            )
            self.app._proje_guncelle_sync(self.proje)
        self._genel_yenile()
        # Proje panelindeki deney listesini de tazele (Sorumlu/Durum sütunları)
        liste_tazele = getattr(self._proje_panel, "_deney_listele", None)
        if callable(liste_tazele):
            liste_tazele()

    def _guncelle_bagli_ornekler(self):
        t = _theme._CURRENT_THEME
        self.tree_bagli.clear()
        bagli = self.deney.get("bagli_ornekler", [])
        if not bagli:
            it = QTreeWidgetItem(["Bu deney için henüz örnek bağlanmamış.", "", ""])
            it.setForeground(0, QColor(t["text3"]))
            self.tree_bagli.addTopLevelItem(it)
        else:
            for b in bagli:
                pr_orn = next((o for o in self.proje.get("ornekler", []) if o.get("ad") == b), None)
                if pr_orn:
                    it = QTreeWidgetItem([pr_orn.get("ad", b), pr_orn.get("tip", "Bilinmeyen"), pr_orn.get("tarih", "")])
                else:
                    it = QTreeWidgetItem([f"{b} (Projede bulunamadı)", "-", "-"])
                    it.setForeground(0, QColor(t["danger"]))
                self.tree_bagli.addTopLevelItem(it)

    def _ornek_bagla(self):
        proje_ornekler = [o.get("ad") for o in self.proje.get("ornekler", []) if o.get("ad")]
        bagli = set(self.deney.get("bagli_ornekler", []))
        available = [ad for ad in proje_ornekler if ad not in bagli]
        if not available:
            ModernMessageBox.information(self, "Bilgi", "Bağlanabilecek yeni örnek bulunamadı. Lütfen önce projeye örnek ekleyin.")
            return
        
        ad, ok = QInputDialog.getItem(self, "Örnek Bağla", "Bağlanacak örneği seçin:", available, 0, False)
        if ok and ad:
            self.deney.setdefault("bagli_ornekler", []).append(ad)
            self.app.audit_log_ekle(self.proje['id'], f"Deneye örnek bağlandı: '{ad}'", action="ORNEK_BAGLANDI", target=ad)
            self.app._proje_guncelle_sync(self.proje)
            self._guncelle_bagli_ornekler()

    def _bagli_ornek_menu(self, pos):
        item = self.tree_bagli.itemAt(pos)
        if not item or not item.text(0) or "henüz örnek bağlanmamış" in item.text(0): return
        menu = QMenu(self); menu.setStyleSheet(get_style())
        a_del = menu.addAction("Bağlantıyı Kaldır")
        if menu.exec_(self.tree_bagli.viewport().mapToGlobal(pos)) == a_del:
            ad = item.text(0).replace(" (Projede bulunamadı)", "")
            self.deney["bagli_ornekler"] = [b for b in self.deney.get("bagli_ornekler", []) if b != ad]
            self.app.audit_log_ekle(self.proje['id'], f"Deneyden örnek bağlantısı kaldırıldı: '{ad}'", action="ORNEK_BAGLANTI_KALDIRILDI", target=ad)
            self.app._proje_guncelle_sync(self.proje)
            self._guncelle_bagli_ornekler()


    @staticmethod
    def _katman_metni(layers):
        """Şişe/tüp katman listesinden okunabilir doluluk metni üretir.

        Veri formatı: [{'ad'/'name'?, 'percent': int, 'color': hex}, ...]
        (LabBottleWidget/LabTubeWidget yalnızca percent+color okur; ad opsiyoneldir.)
        """
        parcalar = []
        for i, lay in enumerate(layers or []):
            ad = lay.get("ad") or lay.get("name") or f"Katman {i+1}"
            parcalar.append(f"{ad} %{lay.get('percent', 0)}")
        return " • ".join(parcalar)

    def _build_duzenek(self):
        lay = QVBoxLayout(self.tab_duzenek); lay.setContentsMargins(0,0,0,0)
        inner_tabs = QTabWidget(); lay.addWidget(inner_tabs)
        self.tab_siseler = QWidget(); inner_tabs.addTab(self.tab_siseler, "Şişeler")
        self.tab_tupler = QWidget(); inner_tabs.addTab(self.tab_tupler, "Tüpler (Rack)")
        self.tab_plate = QWidget(); inner_tabs.addTab(self.tab_plate, "Plateler")
        self.tab_petri = QWidget(); inner_tabs.addTab(self.tab_petri, "Petriler")
        self.tab_erlen = QWidget(); inner_tabs.addTab(self.tab_erlen, "Erlenler")
        self._build_siseler()
        self._build_tupler()
        self._build_plate()
        self._build_petri()
        self._build_erlenler()

    def _build_petri(self):
        lay = QVBoxLayout(self.tab_petri); lay.setContentsMargins(0,0,0,0)
        self.petri_panel = PetriSetupPanel(
            self.proje,
            self.deney,
            self.app,
            on_defter_ekle=lambda: self._def_listele() if hasattr(self, "tree_def") else None,
            parent=self.tab_petri,
        )
        lay.addWidget(self.petri_panel)

    def _build_erlenler(self):
        t = _theme._CURRENT_THEME
        lay = QVBoxLayout(self.tab_erlen); lay.setContentsMargins(16,16,16,16)
        scroll = QScrollArea(); scroll.setWidgetResizable(True); cont = QWidget()
        hl = QHBoxLayout(cont)
        dosyalar = self.proje.get("dosyalar") if isinstance(self.proje, dict) else None
        erlen_data = normalize_duzenekler(self.deney, dosyalar).get("erlenler", [])
        if not erlen_data:
            hl.addWidget(make_label("Bu deneyde sıvı besiyeri erleni bulunmuyor.", size=12, color=t["text3"]))
        else:
            for ham in erlen_data:
                if not isinstance(ham, dict):
                    continue
                e = normalize_erlen_dict(ham)
                vw = QVBoxLayout()
                baslik = f"{e['code']} — {e['label']}" if e["label"] else e["code"]
                vw.addWidget(make_label(baslik, bold=True), alignment=Qt.AlignCenter)

                toplam_ml = toplam_hacim_ml(e)
                cap_ml = e["capacity_ml"]
                oran = int(round((toplam_ml / cap_ml) * 100)) if cap_ml > 0 else 0
                vw.addWidget(
                    make_label(f"{toplam_ml:.1f} / {cap_ml:.0f} mL (%{oran})", size=11, color=t["text2"]),
                    alignment=Qt.AlignCenter,
                )

                kosullar = []
                if e.get("temperature_c") is not None:
                    kosullar.append(f"{e['temperature_c']}°C")
                if e.get("shaking_rpm") is not None:
                    kosullar.append(f"{e['shaking_rpm']} RPM")
                durum_txt = ERLEN_STATUS_TITLES.get(e["status"], e["status"])
                kosullar.append(durum_txt)
                vw.addWidget(
                    make_label(" • ".join(kosullar), size=11, color=t["text3"]),
                    alignment=Qt.AlignCenter,
                )

                if e["components"] and toplam_ml > 0:
                    bilesim = " • ".join(
                        f"{c['media_name']} {c['volume_ml']:.1f} mL (%{round((c['volume_ml'] / toplam_ml) * 100)})"
                        for c in e["components"]
                    )
                    vw.addWidget(make_label(bilesim, size=11, color=t["text2"]), alignment=Qt.AlignCenter)

                kinetik = hesapla_buyume_kinetigi(e)
                if kinetik.get("latest_od600") is not None:
                    k_metin = f"OD600: {kinetik['latest_od600']:.3f}"
                    if kinetik.get("doubling_time_min") is not None:
                        k_metin += f" • td: {kinetik['doubling_time_min']:.1f} dk"
                    vw.addWidget(make_label(k_metin, size=11, color=t["text3"]), alignment=Qt.AlignCenter)

                hl.addLayout(vw)
        scroll.setWidget(cont); SmoothScrollHelper.apply(scroll); lay.addWidget(scroll)
        
    def _build_siseler(self):
        t = _theme._CURRENT_THEME
        lay = QVBoxLayout(self.tab_siseler); lay.setContentsMargins(16,16,16,16)
        scroll = QScrollArea(); scroll.setWidgetResizable(True); cont = QWidget()
        hl = QHBoxLayout(cont)
        dosyalar = self.proje.get("dosyalar") if isinstance(self.proje, dict) else None
        siseler_data = normalize_duzenekler(self.deney, dosyalar)["siseler"]
        if not siseler_data:
            hl.addWidget(make_label("Bu deneyde şişe bulunmuyor.", size=12, color=t["text3"]))
        else:
            for s in siseler_data:
                vw = QVBoxLayout()
                bw = LabBottleWidget(); bw.set_layers(s.get("layers", []))
                vw.addWidget(bw, alignment=Qt.AlignCenter)
                vw.addWidget(make_label(s.get("ad", "Şişe"), bold=True), alignment=Qt.AlignCenter)
                # Ek detaylar: id + katman/doluluk metni (veri yoksa satır eklenmez)
                if s.get("id"):
                    vw.addWidget(make_label(f"ID: {s.get('id')}", size=11, color=t["text3"]), alignment=Qt.AlignCenter)
                katman = self._katman_metni(s.get("layers"))
                if katman:
                    vw.addWidget(make_label(katman, size=11, color=t["text2"]), alignment=Qt.AlignCenter)
                hl.addLayout(vw)
        scroll.setWidget(cont); SmoothScrollHelper.apply(scroll); lay.addWidget(scroll)

    def _build_tupler(self):
        t = _theme._CURRENT_THEME
        lay = QVBoxLayout(self.tab_tupler); lay.setContentsMargins(16,16,16,16)
        scroll = QScrollArea(); scroll.setWidgetResizable(True); cont = QWidget()
        hl = QHBoxLayout(cont)
        dosyalar = self.proje.get("dosyalar") if isinstance(self.proje, dict) else None
        tupler_data = normalize_duzenekler(self.deney, dosyalar)["tupler"]
        if not tupler_data:
            hl.addWidget(make_label("Bu deneyde tüp bulunmuyor.", size=12, color=t["text3"]))
        else:
            for tup in tupler_data:
                vw = QVBoxLayout()
                tw = LabTubeWidget(); tw.set_layers(tup.get("layers", []))
                vw.addWidget(tw, alignment=Qt.AlignCenter)
                # Ad öncelikli; yoksa id (eski veri formatında etiket id idi)
                vw.addWidget(make_label(tup.get("ad") or tup.get("id", "Tüp"), bold=True), alignment=Qt.AlignCenter)
                if tup.get("ad") and tup.get("id"):
                    vw.addWidget(make_label(f"ID: {tup.get('id')}", size=11, color=t["text3"]), alignment=Qt.AlignCenter)
                katman = self._katman_metni(tup.get("layers"))
                if katman:
                    vw.addWidget(make_label(katman, size=11, color=t["text2"]), alignment=Qt.AlignCenter)
                hl.addLayout(vw)
        scroll.setWidget(cont); SmoothScrollHelper.apply(scroll); lay.addWidget(scroll)

    def _build_plate(self):
        t = _theme._CURRENT_THEME
        lay = QVBoxLayout(self.tab_plate); lay.setContentsMargins(16,16,16,16)
        scroll = QScrollArea(); scroll.setWidgetResizable(True); cont = QWidget()
        hl = QHBoxLayout(cont)
        dosyalar = self.proje.get("dosyalar") if isinstance(self.proje, dict) else None
        plate_data = normalize_duzenekler(self.deney, dosyalar)["plateler"]
        if not plate_data:
            hl.addWidget(make_label("Bu deneyde plate bulunmuyor.", size=12, color=t["text3"]))
        else:
            for p in plate_data:
                vw = QVBoxLayout()
                wells = p.get("wells", {}) or {}
                pw = MicroplateWidget(); pw.set_data(p.get("format", 96), wells)
                vw.addWidget(pw, alignment=Qt.AlignCenter)
                vw.addWidget(make_label(f"{p.get('ad', 'Plate')} ({p.get('format', 96)}-well)", bold=True), alignment=Qt.AlignCenter)
                # Dolu kuyu sayısı + id (veri yoksa satır eklenmez)
                dolu = sum(1 for w in wells.values() if isinstance(w, dict) and w.get("filled", 0) > 0)
                detaylar = [f"Dolu: {dolu}/{len(wells)}"]
                if p.get("id"):
                    detaylar.append(f"ID: {p.get('id')}")
                vw.addWidget(make_label(" • ".join(detaylar), size=11, color=t["text3"]), alignment=Qt.AlignCenter)
                hl.addLayout(vw)
        scroll.setWidget(cont); SmoothScrollHelper.apply(scroll); lay.addWidget(scroll)

    def _build_prosedur(self):
        lay = QVBoxLayout(self.tab_prosedur); lay.setContentsMargins(24,24,24,24); lay.setSpacing(12)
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

    def _pros_listele(self):
        self.tree_pro.setUpdatesEnabled(False)
        self.tree_pro.blockSignals(True)
        self.tree_pro.clear()
        ara = self.ent_pro_ara.text() if hasattr(self,"ent_pro_ara") else ""
        for i, p in enumerate(self.deney.get("prosedur_listesi") or []):
            if ara and not esnek_eslesir_mi(ara, p.get("ad","")): continue
            item = QTreeWidgetItem([p.get("ad",""), p.get("son_guncelleme","")])
            # Silme/duzenleme islemlerini ad yerine index ile yap (ayni isimli
            # iki prosedur varsa yanlis kayit silinmesin); i, filtre oncesi
            # orijinal listeyedeki gercek indextir.
            item.setData(0, Qt.UserRole, i)
            self.tree_pro.addTopLevelItem(item)
        self.tree_pro.blockSignals(False)
        self.tree_pro.setUpdatesEnabled(True)

    def _pros_popup(self, veri=None, idx=None):
        dlg = ProsedurDialog(self.proje, veri, idx, self)
        if dlg.exec_() == QDialog.Accepted:
            data = dlg.get_data()
            if not data["ad"]: ModernMessageBox.warning(self,"Hata","Ad giriniz!"); return
            islem = "PROSEDUR_GUNCELLEME" if idx is not None else "PROSEDUR_EKLENDI"
            if idx is not None: self.deney["prosedur_listesi"][idx] = data
            else: self.deney.setdefault("prosedur_listesi",[]).append(data)
            self.app.audit_log_ekle(self.proje['id'], f"Deney prosedürü kaydedildi: '{data['ad']}'", action=islem, target=data['ad'])
            self.app._proje_guncelle_sync(self.proje); self._pros_listele()

    def _pros_duzenle(self, item, _):
        idx = item.data(0, Qt.UserRole)
        liste = self.deney.get("prosedur_listesi") or []
        if isinstance(idx, int) and 0 <= idx < len(liste):
            self._pros_popup(liste[idx], idx)

    def _pros_menu(self, pos):
        item = self.tree_pro.itemAt(pos)
        if not item: return
        menu = QMenu(self); menu.setStyleSheet(get_style())
        a_qr = menu.addAction("QR ile Paylaş")
        a_del = menu.addAction("Sil")
        secim = menu.exec_(self.tree_pro.viewport().mapToGlobal(pos))
        # Ad yerine index ile sil: ayni isimli prosedur varsa yanlis kayit silinirdi
        idx = item.data(0, Qt.UserRole)
        liste = self.deney.get("prosedur_listesi") or []
        if secim == a_qr:
            if isinstance(idx, int) and 0 <= idx < len(liste):
                dlg = ProsedurQrPaylasDialog(liste[idx], self)
                dlg.exec_()
        elif secim == a_del:
            if isinstance(idx, int) and 0 <= idx < len(liste):
                ad = liste[idx].get("ad", "")
                liste.pop(idx)
                self.deney["prosedur_listesi"] = liste
                self.app.audit_log_ekle(self.proje['id'], f"Prosedür silindi: '{ad}'", action="PROSEDUR_SILME", target=ad)
                self.app._proje_guncelle_sync(self.proje); self._pros_listele()

    def _pros_qr_ice_aktar(self):
        dlg = ProsedurQrIcerAktarDialog(self)
        if dlg.exec_() != QDialog.Accepted:
            return
        data = dlg.get_data()
        if not isinstance(data, dict) or not data.get("ad"):
            return
        self.deney.setdefault("prosedur_listesi", []).append(data)
        self.app.audit_log_ekle(
            self.proje['id'], f"Deney prosedürü QR'dan içe aktarıldı: '{data['ad']}'",
            action="PROSEDUR_ICE_AKTARILDI", target=data['ad'],
        )
        self.app._proje_guncelle_sync(self.proje)
        self._pros_listele()

    def _prompt(self):
        k = {"Bertan", "laboratuvar", "analiz", "deney", self.deney.get("ad", "")}
        return ", ".join(k)

    def _build_defter(self):
        lay = QVBoxLayout(self.tab_defter); lay.setContentsMargins(24,24,24,24); lay.setSpacing(12)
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
        for n in reversed(self.deney.setdefault("defter",[])):
            icerik = n.get("icerik") or n.get("not", "")
            if ara and not esnek_eslesir_mi(ara, icerik): continue
            item = QTreeWidgetItem([n.get("tarih",""), n.get("kimler", n.get("kim", "")), icerik[:120]])
            if icerik.startswith("[Sesli Not]"): item.setForeground(2, QColor(t["accent"]))
            if n.get("is_emergency") or "🚨 [ACİL DURUM]" in icerik:
                item.setBackground(0, QColor("#ff4d4d")); item.setForeground(0, QColor("white"))
                item.setBackground(1, QColor("#ff4d4d")); item.setForeground(1, QColor("white"))
                item.setBackground(2, QColor("#ff4d4d")); item.setForeground(2, QColor("white"))
            self.tree_def.addTopLevelItem(item)

    def _not_ekle(self):
        dlg = NotEkleDialog(self.app.get_user_display_name(), self._prompt, self.proje, self.app.whisper_mgr, self.app, self, target_list=self.deney.setdefault("defter",[]))
        if dlg.exec_() == QDialog.Accepted:
            tarih, kim, icerik = dlg.get_data()
            if icerik: 
                sig = CFR21_SignatureDialog("Lab Defterine Not Ekleme", self.app.ayarlar, ayarlari_kaydet, self)
                if sig.exec_() != QDialog.Accepted: return
                self.deney["defter"].append({"tarih":tarih,"kimler":kim,"icerik":icerik})
                try: self.app.audit_logger.log_action("NOT_EKLENDI", kim, f"Deney Not eklendi: {tarih}")
                except Exception: pass
                icerik_kisa = icerik[:30] + ("..." if len(icerik) > 30 else "")
                self.app.audit_log_ekle(self.proje['id'], f"Deney lab defterine not eklendi: '{icerik_kisa}'", action="NOT_EKLENDI", target=tarih)
                self.app._proje_guncelle_sync(self.proje); self._def_listele()

    def _harici_ses_yukle(self):
        fp, _ = QFileDialog.getOpenFileName(self, "Harici Ses Dosyası Seç", "", "Ses Dosyaları (*.wav *.mp3 *.m4a)")
        if not fp: return
        
        def _process():
            if not self.app.whisper_mgr.yukle():
                sistem_bildirimi("LabMate", "Whisper modeli yüklenemedi.")
                return
            sistem_bildirimi("LabMate", "Harici ses çevriliyor...")
            try:
                prompt = self._prompt()
                yazi = self.app.whisper_mgr.transcribe_file(fp, prompt)
                if not yazi.startswith("HATA"):
                    self.deney.setdefault("defter",[]).append({
                        "tarih": str(datetime.datetime.now().strftime("%Y-%m-%d %H:%M")),
                        "kimler": self.app.get_user_display_name(),
                        "icerik": f"[Harici Ses]: {yazi}"
                    })
                    self.app._proje_guncelle_sync(self.proje)
                    QTimer.singleShot(0, self._def_listele)
                sistem_bildirimi("Çeviri Tamamlandı", f"{self.proje['ad']} — harici ses notlara eklendi.")
            except Exception as e:
                sistem_bildirimi("Hata", f"Ses işlenemedi: {e}")
                
        threading.Thread(target=_process, daemon=True).start()

    def _def_menu(self, pos):
        item = self.tree_def.itemAt(pos)
        if not item: return
        tarih = item.text(0)
        target = next((n for n in self.deney.get("defter", []) if n.get("tarih") == tarih), None)
        if target and target.get("undeletable"):
            ModernMessageBox.warning(self, "Hata", "Bu girdi silinemez (Acil Durum / Sistem)!")
            return
        menu = QMenu(self); menu.setStyleSheet(get_style()); a_del = menu.addAction("Sil")
        if menu.exec_(self.tree_def.viewport().mapToGlobal(pos)) == a_del:
            self.deney["defter"] = [n for n in self.deney["defter"] if n.get("tarih") != tarih]
            self.app.audit_log_ekle(self.proje['id'], f"Deney notu silindi: '{tarih}'.", action="NOT_SILINDI", target=tarih)
            self.app._proje_guncelle_sync(self.proje); self._def_listele()

    # ════════════════════════════════════════════════════════════════════════
    #  📅 PLANLAMA — haftalık planlayıcı + erteleme onay akışı (planner_logic)
    # ════════════════════════════════════════════════════════════════════════
    _TALEP_DURUM = {"PENDING": "Bekliyor", "APPROVED": "Onaylandı", "REJECTED": "Reddedildi"}

    def _sekme_degisti(self, idx):
        """Planlama/Sapmalar sekmesi açıldığında listeler tazelenir."""
        try:
            secili = self.tabs.widget(idx)
        except Exception:
            return
        if secili is getattr(self, "tab_plan", None):
            self._planlama_yenile()
        elif secili is getattr(self, "tab_sapma", None):
            self._sapma_listele()
        elif secili is getattr(self, "tab_defter", None):
            self._def_listele()

    def _build_planlama(self):
        t = _theme._CURRENT_THEME
        lay = QVBoxLayout(self.tab_plan); lay.setContentsMargins(24, 24, 24, 24); lay.setSpacing(14)

        # ── ＋ Görev Ata (mini form) ──
        kart = QFrame()
        kart.setStyleSheet(
            f"QFrame {{ background-color: {t['bg2']}; border: 1px solid {t['border']}; border-radius: 12px; }}"
        )
        kl = QVBoxLayout(kart); kl.setContentsMargins(16, 14, 16, 14); kl.setSpacing(8)
        kl.addWidget(make_label("＋ Görev Ata", bold=True, size=14, color=t["accent"]))
        satir = QHBoxLayout(); satir.setSpacing(8)
        self.ent_plan_task = QLineEdit()
        self.ent_plan_task.setPlaceholderText("Ne yapılacak? (Enter ile ata)")
        self.ent_plan_task.returnPressed.connect(self._plan_gorev_ata)
        self.dt_plan_tarih = QDateEdit(QDate.currentDate())
        self.dt_plan_tarih.setCalendarPopup(True)
        self.dt_plan_tarih.setDisplayFormat("dd.MM.yyyy")
        self.dt_plan_tarih.setToolTip("Görevin haftalık planda düşeceği gün (plan_date)")
        b_ata = make_btn("＋ Ata", "btn_primary"); b_ata.clicked.connect(self._plan_gorev_ata)
        satir.addWidget(self.ent_plan_task, 1)
        satir.addWidget(self.dt_plan_tarih)
        satir.addWidget(b_ata)
        kl.addLayout(satir)

        satir2 = QHBoxLayout(); satir2.setSpacing(8)
        satir2.addWidget(make_label("Atanan:", bold=True))
        self.cmb_plan_kisi = QComboBox(); self.cmb_plan_kisi.setEditable(True)
        if hasattr(self.cmb_plan_kisi, "setPlaceholderText"):
            self.cmb_plan_kisi.setPlaceholderText("Kişi seçin veya virgülle yazın")
        for ad in self._plan_uyeleri():
            self.cmb_plan_kisi.addItem(ad)
        self.cmb_plan_kisi.setCurrentIndex(-1)
        satir2.addWidget(self.cmb_plan_kisi, 1)
        kl.addLayout(satir2)
        lay.addWidget(kart)

        # ── Bu deneye bağlı görevler ──
        bas = QHBoxLayout()
        bas.addWidget(make_label("Bu Deneye Bağlı Görevler", bold=True, size=16))
        self.lbl_plan_sayac = make_label("", size=12, color=t["text2"])
        bas.addWidget(self.lbl_plan_sayac)
        bas.addStretch()
        lay.addLayout(bas)

        self.tree_plan = QTreeWidget(); self.tree_plan.setColumnCount(5)
        self.tree_plan.setHeaderLabels(["Görev", "Atananlar", "Tarih", "Durum", "Talep"])
        self.tree_plan.header().setSectionResizeMode(0, QHeaderView.Stretch)
        self.tree_plan.setColumnWidth(1, 150); self.tree_plan.setColumnWidth(2, 110)
        self.tree_plan.setColumnWidth(3, 150); self.tree_plan.setColumnWidth(4, 210)
        self.tree_plan.setAlternatingRowColors(True)
        self.tree_plan.setContextMenuPolicy(Qt.CustomContextMenu)
        self.tree_plan.customContextMenuRequested.connect(self._plan_menu)
        SmoothScrollHelper.apply(self.tree_plan)
        lay.addWidget(self.tree_plan)

        # ── Haftalık özet (Pzt–Paz) ──
        bas2 = QHBoxLayout()
        bas2.addWidget(make_label("Haftalık Özet (Pzt–Paz) · Proje geneli", bold=True, size=16))
        self.lbl_hafta_aralik = make_label("", size=12, color=t["text2"])
        bas2.addWidget(self.lbl_hafta_aralik)
        bas2.addStretch()
        lay.addLayout(bas2)

        self.tree_hafta = QTreeWidget(); self.tree_hafta.setColumnCount(3)
        self.tree_hafta.setHeaderLabels(["Gün", "Sayı", "Görevler"])
        self.tree_hafta.header().setSectionResizeMode(2, QHeaderView.Stretch)
        self.tree_hafta.setColumnWidth(0, 110); self.tree_hafta.setColumnWidth(1, 56)
        self.tree_hafta.setAlternatingRowColors(True)
        SmoothScrollHelper.apply(self.tree_hafta)
        lay.addWidget(self.tree_hafta)

        lay.addStretch()
        self._planlama_yenile()

    def _plan_uyeleri(self):
        """Görev atama kombosu için proje kişi listesi (unvan yok, tekrarsız)."""
        adlar = []
        for u in (self.proje.get("uyeler") or []):
            ad = display_ad(u)
            if ad and ad not in adlar:
                adlar.append(ad)
        if not adlar:
            for parca in str(self.proje.get("arastirmacilar", "") or "").split(","):
                parca = parca.strip()
                if parca and parca not in adlar:
                    adlar.append(parca)
        return adlar

    def _plan_gorevler(self):
        """Bu deneye bağlı görevler (`experiment_id == deney.id`)."""
        eid = str(self.deney.get("id") or "").strip()
        if not eid:
            return []
        return gorevleri_sirala([
            g for g in self.proje.get("todo_list", [])
            if isinstance(g, dict) and str(g.get("experiment_id") or "").strip() == eid
        ])

    def _plan_gorev_ata(self):
        """Mini form → proje todo_list'ine planlayıcı alanlarıyla görev yazar."""
        task = self.ent_plan_task.text().strip()
        if not task:
            ModernMessageBox.warning(self, "Eksik Alan", "Görev metni boş olamaz!")
            return
        eid = str(self.deney.get("id") or "").strip()
        if not eid:
            ModernMessageBox.warning(
                self, "Deney Kimliği Yok",
                "Bu deneyin kimliği (id) olmadığı için göreve bağlanamıyor. "
                "Deneyi yeniden kaydedin.",
            )
            return
        kim = aktif_kullanici_adi(self.app)
        # QComboBox çoklu seçim yerine düzenlenebilir: "Ayşe, Cem" veya tek kişi
        kisi_metni = self.cmb_plan_kisi.currentText().strip()
        atanan = _normalize_assigned_to(kisi_metni, kim)
        plan = self.dt_plan_tarih.date().toString("yyyy-MM-dd")
        g = {
            "id": str(uuid.uuid4())[:12],
            "task": task,
            "desc": "",
            "due_date": f"{plan} 17:00",
            "plan_date": plan,
            "experiment_id": eid,
            "task_status": "PLANNED",
            "created_by": kim,
            "cancelled_by": None,
            "postpone_request": None,
            "assigned_to": atanan,
            "reminders": [],
            "completed": False,
            "completed_by": "",
            "notified": [],
            "updated_at": time.time(),
        }
        self.proje.setdefault("todo_list", []).append(g)
        self.app.audit_log_ekle(
            self.proje['id'],
            f"Görev eklendi: '{task}' — Deney: {self.deney.get('ad', '')} (plan: {plan})",
            action="GOREV_EKLENDI", target=task,
        )
        self.app._proje_guncelle_sync(self.proje)
        self.ent_plan_task.clear()
        self._planlama_yenile()
        self._proje_listelerini_tazele()

    def _planlama_yenile(self):
        """Bağlı görevler + haftalık özet ağaçlarını tazeler."""
        if not hasattr(self, "tree_plan"):
            return
        t = _theme._CURRENT_THEME
        gorevler = self._plan_gorevler()
        if getattr(self, "lbl_plan_sayac", None):
            self.lbl_plan_sayac.setText(f"{len(gorevler)} görev")

        self.tree_plan.setUpdatesEnabled(False)
        self.tree_plan.blockSignals(True)
        self.tree_plan.clear()
        for g in gorevler:
            atanan = ", ".join(_normalize_assigned_to(g.get("assigned_to"), aktif_kullanici_adi(self.app))) or "-"
            tarih = str(g.get("plan_date") or g.get("due_date") or "—")[:16]
            req = g.get("postpone_request") or {}
            talep = ""
            if req:
                kod = str(req.get("status") or "")
                talep = (f"{self._TALEP_DURUM.get(kod, kod)}: "
                         f"{req.get('requested_by') or '—'} → {str(req.get('requested_date') or '—')[:16]}")
                if req.get("reason"):
                    talep += f" · {req['reason']}"
            item = QTreeWidgetItem([g.get("task", ""), atanan, tarih,
                                    gorev_durum_etiketi(g), talep or "—"])
            item.setData(0, Qt.UserRole, g.get("id"))
            item.setForeground(3, QColor(gorev_durum_renk(g)))
            if gorev_durum_kodu(g) == "POSTPONE_PENDING":
                item.setForeground(4, QColor(t["warn"]))
                item.setBackground(4, QColor(t["accent_dark"]))
            if g.get("completed"):
                for c in (0, 1, 2):
                    item.setForeground(c, QColor(t["text3"]))
            self.tree_plan.addTopLevelItem(item)
        if not gorevler:
            bos = QTreeWidgetItem(["Bu deneye bağlı görev yok — yukarıdaki form ile görev atayın.", "", "", "", ""])
            bos.setForeground(0, QColor(t["text3"]))
            self.tree_plan.addTopLevelItem(bos)
        self.tree_plan.blockSignals(False)
        self.tree_plan.setUpdatesEnabled(True)
        self._plan_hafta_listele()

    def _plan_hafta_listele(self):
        """Bu haftanın Pzt–Paz günleri: plan_date filtresiyle gün bazlı sayaç/liste."""
        t = _theme._CURRENT_THEME
        gunler = hafta_gunleri()
        if getattr(self, "lbl_hafta_aralik", None):
            self.lbl_hafta_aralik.setText(f"{gunler[0]['iso']} – {gunler[6]['iso']}")
        harita = {g["iso"]: [] for g in gunler}
        tarihsiz = 0
        for g in self.proje.get("todo_list", []):
            if not isinstance(g, dict):
                continue
            tarih = gorev_etkin_tarihi(g)
            if tarih is None:
                tarihsiz += 1
                continue
            iso = tarih.strftime("%Y-%m-%d")
            if iso in harita:
                harita[iso].append(g)

        bugun_iso = datetime.now().strftime("%Y-%m-%d")

        self.tree_hafta.setUpdatesEnabled(False)
        self.tree_hafta.blockSignals(True)
        self.tree_hafta.clear()
        for g in gunler:
            liste = harita.get(g["iso"], [])
            parcalar = []
            for x in liste:
                deney = deney_bul(self.proje, x.get("experiment_id"))
                satir = x.get("task", "")
                if deney:
                    satir += f" [{deney.get('ad', '')}]"
                parcalar.append(satir)
            iso_kisa = f"{g['iso'][8:10]}.{g['iso'][5:7]}"
            item = QTreeWidgetItem([f"{g['etiket']}  {iso_kisa}", str(len(liste)),
                                    " · ".join(parcalar) or "—"])
            if g["iso"] == bugun_iso:
                item.setBackground(0, QColor(t["accent_dark"]))
                item.setForeground(0, QColor(t["accent"]))
            elif g["hafta_sonu"]:
                item.setForeground(0, QColor(t["text3"]))
            if not liste:
                item.setForeground(1, QColor(t["text3"]))
                item.setForeground(2, QColor(t["text3"]))
            self.tree_hafta.addTopLevelItem(item)
        if tarihsiz:
            item = QTreeWidgetItem(["Tarihsiz", str(tarihsiz),
                                    "plan_date/bitiş tarihi olmayan görevler (haftaya dahil değil)"])
            item.setForeground(0, QColor(t["text3"]))
            item.setForeground(2, QColor(t["text3"]))
            self.tree_hafta.addTopLevelItem(item)
        self.tree_hafta.blockSignals(False)
        self.tree_hafta.setUpdatesEnabled(True)

    def _plan_menu(self, pos):
        """Bağlı görevler için yetki kapılı sağ tık menüsü."""
        item = self.tree_plan.itemAt(pos)
        if not item:
            return
        gid = item.data(0, Qt.UserRole)
        g = next((x for x in self._plan_gorevler() if x.get("id") == gid), None)
        if not g:
            return
        kim = aktif_kullanici_adi(self.app)
        atanmis = kullanici_goreve_atanmis_mi(g, kim)
        bekleyen = gorev_durum_kodu(g) == "POSTPONE_PENDING"
        deney = self.deney
        onaylar = bekleyen and kullanici_erteleme_onaylayabilir_mi(g, deney, kim)

        menu = QMenu(self); menu.setStyleSheet(get_style())
        a_done = menu.addAction("Durum: Tamamlandı ✓")
        a_iptal = menu.addAction("Durum: İptal ✕")
        menu.addSeparator()
        a_ertele = menu.addAction("Ertele… (talep gönder)")
        a_onay = menu.addAction("Talebi Onayla ✓")
        a_red = menu.addAction("Talebi Reddet ✕")

        a_done.setEnabled(bool(atanmis and not g.get("completed")))
        a_iptal.setEnabled(bool(atanmis))
        a_ertele.setEnabled(bool(atanmis and not bekleyen and not g.get("completed")))
        a_onay.setEnabled(bool(onaylar))
        a_red.setEnabled(bool(onaylar))
        bilgi = (f"Aktif kullanıcı: {kim or '—'} — " +
                 ("yetkiniz var" if atanmis else "göreve atanmadınız"))
        for a in (a_done, a_iptal, a_ertele):
            a.setToolTip(bilgi)
        talep_ipucu = ("Bekleyen talep yok" if not bekleyen else
                       ("Onay yetkiniz yok" if not onaylar else "Deney sorumlusu / görevi atayan"))
        a_onay.setToolTip(talep_ipucu); a_red.setToolTip(talep_ipucu)

        act = menu.exec_(self.tree_plan.viewport().mapToGlobal(pos))
        if act == a_done:
            self._plan_durum(g, "DONE")
        elif act == a_iptal:
            self._plan_durum(g, "CANCELLED")
        elif act == a_ertele:
            self._plan_ertele(g)
        elif act == a_onay:
            self._plan_karar(g, True)
        elif act == a_red:
            self._plan_karar(g, False)

    # ── planlama eylemleri (ortak akış: planner_logic + audit + senkron) ──
    def _plan_durum(self, g, kod):
        hata = gorev_durum_uygula(self.app, self.proje, g, kod, aktif_kullanici_adi(self.app))
        if hata:
            ModernMessageBox.warning(self, "Durum Değişmedi", hata)
            return
        self._planlama_yenile()
        self._proje_listelerini_tazele()

    def _plan_ertele(self, g):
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
        hata = erteleme_talebi_uygula(self.app, self.proje, g, kim, d["yeni_tarih"], d["neden"])
        if hata:
            ModernMessageBox.warning(self, "Erteleme Talebi", hata)
            return
        ModernMessageBox.information(
            self, "Talep Gönderildi",
            "Erteleme talebiniz deney sorumlusuna iletildi.\n"
            "Tarih, onaylanana kadar değişmez.",
        )
        self._planlama_yenile()
        self._proje_listelerini_tazele()

    def _plan_karar(self, g, onayla):
        hata = talep_kararini_uygula(
            self.app, self.proje, g, aktif_kullanici_adi(self.app), onayla
        )
        if hata:
            ModernMessageBox.warning(self, "Talep Kararı", hata)
            return
        if onayla:
            mesaj = f"Görev yeni tarihe ertelendi: {g.get('plan_date') or '—'}"
        else:
            mesaj = "Görev eski tarihinde kaldı; talep reddedildi."
        ModernMessageBox.information(self, "Talep Sonuçlandı", mesaj)
        self._planlama_yenile()
        self._proje_listelerini_tazele()

    # ════════════════════════════════════════════════════════════════════════
    #  ⚠️ SAPMALAR — protokol sapmaları (mobil/web uyumlu dict şeması)
    # ════════════════════════════════════════════════════════════════════════
    def _build_sapmalar(self):
        t = _theme._CURRENT_THEME
        lay = QVBoxLayout(self.tab_sapma); lay.setContentsMargins(24, 24, 24, 24); lay.setSpacing(12)

        bas = QHBoxLayout()
        bas.addWidget(make_label("Protokol Sapmaları", bold=True, size=16))
        self.lbl_sapma_sayac = make_label("", size=12, color=t["text2"])
        bas.addWidget(self.lbl_sapma_sayac)
        bas.addStretch()
        btn_ekle = make_btn("＋ Sapma Ekle", "btn_primary")
        btn_ekle.clicked.connect(self._sapma_ekle)
        bas.addWidget(btn_ekle)
        lay.addLayout(bas)

        self.tree_sapma = QTreeWidget(); self.tree_sapma.setColumnCount(6)
        self.tree_sapma.setHeaderLabels(
            ["Zaman", "Kategori", "Ciddiyet", "Planlanan → Gerçekleşen", "Açıklama", "Yazar"])
        self.tree_sapma.header().setSectionResizeMode(3, QHeaderView.Stretch)
        self.tree_sapma.setColumnWidth(0, 130); self.tree_sapma.setColumnWidth(1, 100)
        self.tree_sapma.setColumnWidth(2, 90); self.tree_sapma.setColumnWidth(4, 220)
        self.tree_sapma.setColumnWidth(5, 120)
        self.tree_sapma.setAlternatingRowColors(True)
        self.tree_sapma.setContextMenuPolicy(Qt.CustomContextMenu)
        self.tree_sapma.customContextMenuRequested.connect(self._sapma_menu)
        SmoothScrollHelper.apply(self.tree_sapma)
        lay.addWidget(self.tree_sapma)
        self._sapma_listele()

    def _sapma_listele(self):
        """Sapma ağacını deney dict'inden tazeler + sekme rozetini günceller."""
        if not hasattr(self, "tree_sapma"):
            return
        t = _theme._CURRENT_THEME
        sapmalar = self.deney.get("sapmalar") or []
        if getattr(self, "lbl_sapma_sayac", None):
            self.lbl_sapma_sayac.setText(f"{len(sapmalar)} sapma")
        # Sekme başlığına sayı rozeti: "Sapmalar (n)"
        idx = self.tabs.indexOf(getattr(self, "tab_sapma", None))
        if idx >= 0:
            self.tabs.setTabText(idx, f"Sapmalar ({len(sapmalar)})")

        self.tree_sapma.setUpdatesEnabled(False)
        self.tree_sapma.blockSignals(True)
        self.tree_sapma.clear()
        if not sapmalar:
            bos = QTreeWidgetItem(["Bu deneyde protokol sapması kaydedilmemiş.", "", "", "", "", ""])
            bos.setForeground(0, QColor(t["text3"]))
            self.tree_sapma.addTopLevelItem(bos)
        else:
            for s in sapmalar:
                karsilastirma = f"{s.get('planlanan') or '—'} → {s.get('gerceklesen') or '—'}"
                item = QTreeWidgetItem([
                    s.get("zaman", ""), s.get("kategori", ""), s.get("ciddiyet", ""),
                    karsilastirma, s.get("aciklama", ""), s.get("yazar", "") or "—",
                ])
                # Silme işlemi için sapma id'sini sakla (aynı isimli iki sapma ayrışsın)
                item.setData(0, Qt.UserRole, s.get("id"))
                # Ciddiyet sütunu tema paletiyle renklendir (durum_renk deseni)
                item.setForeground(2, QColor(sapma_ciddiyet_renk(s.get("ciddiyet", ""))))
                self.tree_sapma.addTopLevelItem(item)
        self.tree_sapma.blockSignals(False)
        self.tree_sapma.setUpdatesEnabled(True)

    def _sapma_ekle(self):
        """SapmaEkleDialog → deney dict'ine ekle → audit + senkron + tazeleme."""
        dlg = SapmaEkleDialog(yazar=aktif_kullanici_adi(self.app), parent=self)
        if dlg.exec_() != QDialog.Accepted:
            return
        data = dlg.get_data()
        if not (data["planlanan"] or data["gerceklesen"] or data["aciklama"]):
            ModernMessageBox.warning(
                self, "Eksik Bilgi",
                "En az bir alan (Planlanan, Gerçekleşen veya Açıklama) dolu olmalıdır!")
            return
        self.deney.setdefault("sapmalar", []).append(data)
        ozet = (f"Protokol sapması eklendi: {data['kategori']} / {data['ciddiyet']} — "
                f"planlanan='{data['planlanan'] or '—'}', gerçekleşen='{data['gerceklesen'] or '—'}'")
        self.app.audit_log_ekle(
            self.proje['id'], ozet,
            action="SAPMA_EKLENDI", target=data['kategori'],
        )
        self.app._proje_guncelle_sync(self.proje)
        self._sapma_listele()

    def _sapma_menu(self, pos):
        """Sapmalar için sağ tık menüsü: Sil (id ile)."""
        item = self.tree_sapma.itemAt(pos)
        if not item:
            return
        sid = item.data(0, Qt.UserRole)
        if not sid:  # boş durum satırı
            return
        menu = QMenu(self); menu.setStyleSheet(get_style())
        a_del = menu.addAction("Sil")
        if menu.exec_(self.tree_sapma.viewport().mapToGlobal(pos)) == a_del:
            liste = self.deney.get("sapmalar") or []
            hedef = next((s for s in liste if s.get("id") == sid), None)
            if not hedef:
                return
            self.deney["sapmalar"] = [s for s in liste if s.get("id") != sid]
            self.app.audit_log_ekle(
                self.proje['id'],
                f"Protokol sapması silindi: {hedef.get('kategori', '')} / {hedef.get('ciddiyet', '')}",
                action="SAPMA_SILINDI", target=hedef.get('kategori', ''),
            )
            self.app._proje_guncelle_sync(self.proje)
            self._sapma_listele()

    def _proje_listelerini_tazele(self):
        """Proje panelindeki Yapılacaklar ağacını (ve onay kuyruğunu) tazeler."""
        pp = getattr(self, "_proje_panel", None)
        fn = getattr(pp, "_todo_listele", None)
        if callable(fn):
            try:
                fn()
            except Exception:
                pass


