# -*- coding: utf-8 -*-
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
from core.dialogs_common import BaseDialog, ModernMessageBox
from core.ui_kit import make_btn, make_label, make_sep
from core.theme import _CURRENT_THEME
from core.planner_share import gorev_tarihi
from PyQt5.QtCore import QDate, QEvent, QStringListModel
from PyQt5.QtWidgets import QDateEdit, QDoubleSpinBox, QCompleter

from solution_calc import cozelti_hazirlama_hesapla
from qr_procedure_share import encode_procedure_qr_uri, decode_procedure_qr_uri

BIRIM_SETI = ["µL", "mL", "L", "mg", "g", "kg", "adet", "µg"]
MALZEME_BIRIMLERI = ["µL", "mL", "L", "mg", "g", "kg", "adet", "µg", "tane"]
BEKLEME_BIRIMLERI = ["sn", "dk", "saat", "gün"]
# Çözelti derişim birimleri — seyreltme / tartım / yüzde hesapları için
DERISIM_BIRIMLERI = ["M", "mM", "µM", "%w/v", "%v/v"]
# Molarite birimleri (MW gerektirir)
MOLARITE_BIRIMLERI = ["M", "mM", "µM"]


def env_goster_sayi(v):
    if v is None or v == "":
        return "-"
    if isinstance(v, bool):
        v = int(v)
    if isinstance(v, (int, float)):
        n = float(v)
    else:
        try:
            n = float(str(v).strip().replace(",", "."))
        except ValueError:
            return str(v)
    r = round(n, 3)
    if r == int(r):
        return str(int(r))
    return str(r)


def env_sayi(v, varsayilan=0.0):
    if v is None or v == "":
        return varsayilan
    if isinstance(v, bool):
        return float(int(v))
    if isinstance(v, (int, float)):
        return float(v)
    try:
        return float(str(v).strip().replace(",", "."))
    except ValueError:
        return varsayilan


def env_dusuk_stok_mu(kayit):
    if not isinstance(kayit, dict):
        return False
    esik = env_sayi(kayit.get("uyari_esigi"), 0.0)
    if not esik > 0:
        return False
    return env_sayi(kayit.get("miktar"), 0.0) <= esik


def env_migrate(projeler):
    try:
        from core.backend_web import ensure_migrated
        ensure_migrated(projeler)
        return
    except Exception:
        pass
    try:
        from core import envanter_store as _es
        _es.migrate_projects_to_store(projeler or {})
    except Exception:
        pass


def kullanici_adi_env(app):
    ad = None
    try:
        ad = app.get_user_display_name()
    except Exception:
        ad = None
    if not isinstance(ad, str) or not ad.strip():
        ad = str(getattr(app, "ayarlar", {}).get("user_name", "") or "")
    return ad.strip()


def kullanici_proje_kumeleri(app):
    ad = kullanici_adi_env(app)
    if not ad:
        return set()
    sonuc = set()
    for pid, p in (getattr(app, "projeler", None) or {}).items():
        if isinstance(p, dict) and ad in str(p.get("arastirmacilar", "") or ""):
            sonuc.add(str(pid))
    return sonuc


def gorunur_env_kayitlar(app, pid=None):
    from core import envanter_store as _es
    projeler = getattr(app, "projeler", None) or {}
    if pid is None:
        pid = getattr(app, "_active_pid", None)
    pid = str(pid or "")
    if not pid:
        return []
    env_migrate(projeler)
    ad = kullanici_adi_env(app)
    kume = kullanici_proje_kumeleri(app)
    try:
        tum = _es.tumunu_oku()
    except Exception:
        return []
    return [k for k in tum.values() if _es.gorunur(k, pid, ad, kume)]


def autocomplete_kayitlari(kayitlar):
    liste = [k for k in (kayitlar or []) if isinstance(k, dict) and k.get("ad")]
    proje_adlari = {str(k.get("ad") or "") for k in liste if (k.get("kapsam") or "proje") == "proje"}
    proje = [k for k in liste if (k.get("kapsam") or "proje") == "proje"]
    lab = [k for k in liste if k.get("kapsam") == "lab" and str(k.get("ad") or "") not in proje_adlari]
    return proje + lab


def env_autocomplete_kur(ent, cmb_unit, kayitlar, on_kayit=None):
    """env adı tamamlama kurar; on_kayit(kayit) seçilen env kaydını döndürür.

    on_kayit, kayıt seçildiğinde (completer activated) çağrılır; MW gibi
    türetilen alanların otomatik dolumu için kullanılır.
    """
    liste = autocomplete_kayitlari(kayitlar)
    adlar = [str(k.get("ad") or "") for k in liste]
    model = QStringListModel(adlar)
    completer = QCompleter(model, ent)
    completer.setCaseSensitivity(Qt.CaseInsensitive)
    completer.setFilterMode(Qt.MatchContains)
    completer.setCompletionMode(QCompleter.PopupCompletion)
    ent.setCompleter(completer)
    ent.setProperty("env_id", "")
    ent.setProperty("env_bound_ad", "")
    harita = {}
    for k in liste:
        ad = str(k.get("ad") or "")
        if ad and ad not in harita:
            harita[ad] = k

    def _sec(k):
        ad = str(k.get("ad") or "")
        ent.setText(ad)
        ent.setProperty("env_id", str(k.get("eid") or ""))
        ent.setProperty("env_bound_ad", ad)
        birim = str(k.get("birim") or "")
        if cmb_unit is not None and birim:
            if cmb_unit.findText(birim) < 0:
                cmb_unit.addItem(birim)
            cmb_unit.setCurrentText(birim)
        if callable(on_kayit):
            try:
                on_kayit(k)
            except Exception:
                pass

    def _activated(metin=None):
        pass

    completer.activated[str].connect(lambda metin: _sec(harita.get(metin, {})) if harita.get(metin) else None)

    def _duzenlendi(metin):
        if str(metin) != str(ent.property("env_bound_ad") or ""):
            ent.setProperty("env_id", "")
            ent.setProperty("env_bound_ad", "")

    ent.textEdited.connect(_duzenlendi)
    return completer


def env_bagla(ent, kayit):
    if not isinstance(kayit, dict):
        return
    ad = str(kayit.get("ad") or "")
    ent.setText(ad)
    ent.setProperty("env_id", str(kayit.get("eid") or ""))
    ent.setProperty("env_bound_ad", ad)


def malzeme_widget_yap(data=None, kayitlar=None, birimler=None, sil=True, cozelti=False):
    """Malzeme satır widget'ı üretir.

    cozelti=True iken ikinci satır olarak hazırlama hacmi (mL), MW (g/mol)
    ve canlı çözelti sonucu eklenir (molarite/% birimlerinde solution_calc
    özeti). MW, seçilen envanter kaydındaki mol_agirligi alanından otomatik
    dolar. Serbest metin birim girişi korunur (combo düzenlenebilir).
    """
    data = data if isinstance(data, dict) else {}
    birimler = birimler or BIRIM_SETI
    w = QWidget()
    outer = QVBoxLayout(w)
    outer.setContentsMargins(0, 0, 0, 0)
    outer.setSpacing(2)
    row = QHBoxLayout()
    row.setSpacing(6)
    en = QLineEdit()
    en.setPlaceholderText("Malzeme adı")
    en.setProperty("env_id", str(data.get("env_id") or ""))
    en.setProperty("env_bound_ad", str(data.get("name") or ""))
    if data.get("name"):
        en.setText(str(data.get("name")))
    ea = QLineEdit()
    ea.setPlaceholderText("Miktar")
    if data.get("amount") is not None and data.get("amount") != "":
        ea.setText(str(data.get("amount")))
    cb = QComboBox()
    cb.setEditable(True)
    # Mevcut birimler + derişim birimleri; serbest metin zaten editable
    tum_birimler = list(birimler)
    for b in DERISIM_BIRIMLERI:
        if b not in tum_birimler:
            tum_birimler.append(b)
    cb.addItems(tum_birimler)
    unit = str(data.get("unit") or "")
    if unit:
        if cb.findText(unit) < 0:
            cb.addItem(unit)
        cb.setCurrentText(unit)

    spn_hacim = None
    spn_mw = None
    lbl_sonuc = None
    if cozelti:
        spn_hacim = QDoubleSpinBox()
        spn_hacim.setRange(0.0, 100000.0)
        spn_hacim.setDecimals(2)
        spn_hacim.setSpecialValueText("—")
        spn_hacim.setSuffix(" mL")
        spn_hacim.setToolTip("Hazırlama hacmi (mL)")
        hacim = data.get("hazirlama_hacmi_ml")
        if isinstance(hacim, (int, float)) and hacim > 0:
            spn_hacim.setValue(float(hacim))
        spn_mw = QDoubleSpinBox()
        spn_mw.setRange(0.0, 1e6)
        spn_mw.setDecimals(2)
        spn_mw.setSpecialValueText("—")
        spn_mw.setSuffix(" g/mol")
        spn_mw.setToolTip("Molekül ağırlığı (g/mol)")
        mw_deger = data.get("mol_agirligi")
        if isinstance(mw_deger, (int, float)) and mw_deger > 0:
            spn_mw.setValue(float(mw_deger))
        lbl_sonuc = make_label("")
        lbl_sonuc.setObjectName("content_subtitle")
        lbl_sonuc.setWordWrap(True)

    row.addWidget(en, 1)
    row.addWidget(ea)
    row.addWidget(cb)
    bd = None
    if sil:
        bd = make_btn("X", "btn_icon")
        bd.setFixedSize(28, 28)
        row.addWidget(bd)
    outer.addLayout(row)

    if cozelti:
        crow = QHBoxLayout()
        crow.setSpacing(6)
        crow.addWidget(make_label("Hazırlama hacmi:", size=11, color="#6b7394"))
        crow.addWidget(spn_hacim)
        crow.addWidget(make_label("MW:", size=11, color="#6b7394"))
        crow.addWidget(spn_mw)
        crow.addStretch()
        outer.addLayout(crow)
        outer.addWidget(lbl_sonuc)

        def _mw_doldur(kayit):
            """Env kaydı seçildiğinde MW'ı kayıttan doldur (boşsa)."""
            g = kayit.get("mol_agirligi")
            try:
                g = float(str(g).replace(",", ".")) if g not in (None, "") else 0.0
            except (TypeError, ValueError):
                g = 0.0
            if g > 0 and spn_mw.value() <= 0:
                spn_mw.setValue(g)

        if kayitlar is not None:
            env_autocomplete_kur(en, None, kayitlar, on_kayit=_mw_doldur)
            en.setProperty("env_id", str(data.get("env_id") or ""))
            en.setProperty("env_bound_ad", str(data.get("name") or ""))
            # Düzenlemede gelen env_id için MW'ı kayıttan tamamla (yoksa)
            mevcut_eid = str(data.get("env_id") or "").strip()
            if mevcut_eid and spn_mw.value() <= 0:
                for _k in kayitlar:
                    if isinstance(_k, dict) and str(_k.get("eid") or "") == mevcut_eid:
                        _mw_doldur(_k)
                        break

        def _canli_hesapla(*_):
            birim = cb.currentText().strip()
            if birim not in DERISIM_BIRIMLERI:
                lbl_sonuc.setText("")
                return
            try:
                deger = float(ea.text().strip().replace(",", "."))
            except ValueError:
                lbl_sonuc.setText("")
                return
            hacim_ml = spn_hacim.value()
            mw = spn_mw.value()
            if deger <= 0 or hacim_ml <= 0:
                lbl_sonuc.setText("")
                return
            try:
                sonuc = cozelti_hazirlama_hesapla(
                    deger, birim, hacim_ml, mw if mw > 0 else None,
                )
                lbl_sonuc.setText(f"→ {sonuc['ozet']}")
            except ValueError as e:
                lbl_sonuc.setText(f"⚠ {e}")

        ea.textEdited.connect(_canli_hesapla)
        cb.currentTextChanged.connect(_canli_hesapla)
        spn_hacim.valueChanged.connect(_canli_hesapla)
        spn_mw.valueChanged.connect(_canli_hesapla)
        _canli_hesapla()
    elif kayitlar is not None:
        env_autocomplete_kur(en, None, kayitlar)
        en.setProperty("env_id", str(data.get("env_id") or ""))
        en.setProperty("env_bound_ad", str(data.get("name") or ""))

    return {
        "name": en, "amount": ea, "unit": cb, "btn": bd, "w": w,
        "hacim": spn_hacim, "mw": spn_mw, "sonuc": lbl_sonuc,
    }


def malzeme_veri_al(wdg):
    """Malzeme widget dict'inden kayıt dict'i üretir (cozelti alanları dahil)."""
    name = wdg["name"].text().strip()
    unit = wdg["unit"].currentText()
    veri = {
        "name": name,
        "amount": wdg["amount"].text().strip(),
        "unit": unit,
        "env_id": str(wdg["name"].property("env_id") or "").strip() or None,
    }
    if wdg.get("hacim") is not None:
        birim = unit.strip()
        derisim = birim if birim in DERISIM_BIRIMLERI else ""
        veri["derisim_birimi"] = derisim
        hacim = wdg["hacim"].value()
        veri["hazirlama_hacmi_ml"] = round(hacim, 3) if hacim > 0 else None
        mw = wdg["mw"].value()
        veri["mol_agirligi"] = round(mw, 3) if mw > 0 else None
    return veri


def adim_numarala(steps):
    for i, s in enumerate(steps or []):
        lbl = s.get("idx_lbl")
        if lbl is not None:
            lbl.setText(f"{i + 1}.")


def pros_icerik_uret(adimlar):
    parcalar = []
    for a in (adimlar or []):
        if isinstance(a, str):
            parcalar.append(a)
        elif isinstance(a, dict):
            if a.get("type") == "wait":
                parcalar.append(f"[Bekleme Süresi: {a.get('duration', '')} {a.get('unit') or 'dk'}]")
            elif a.get("text"):
                parcalar.append(str(a.get("text")))
    return "\n".join(parcalar)


def kok_env_kayitlari(parent):
    w = parent
    for _ in range(6):
        if w is None:
            break
        app = getattr(w, "app", None)
        if app is not None and getattr(app, "projeler", None) is not None:
            try:
                return gorunur_env_kayitlar(app)
            except Exception:
                return []
        if hasattr(w, "get_user_display_name") and getattr(w, "projeler", None) is not None:
            try:
                return gorunur_env_kayitlar(w)
            except Exception:
                return []
        nxt = w.parent() if hasattr(w, "parent") else None
        w = nxt() if callable(nxt) else nxt
    return []

class TabloOlusturucuDialog(BaseDialog):
    def __init__(self, parent=None):
        super().__init__("Tablo Oluşturucu", parent); self.resize(700, 500)
        self._header("Hızlı Tablo Oluşturucu", "Satır veya sütun başlıklarını değiştirmek için üzerlerine çift tıklayın.")
        ctrl = QHBoxLayout()
        ctrl.addWidget(make_label("Satır Sayısı:", bold=True))
        self.spn_r = QSpinBox(); self.spn_r.setRange(1, 500); self.spn_r.setValue(5); ctrl.addWidget(self.spn_r); ctrl.addSpacing(15)
        ctrl.addWidget(make_label("Sütun Sayısı:", bold=True))
        self.spn_c = QSpinBox(); self.spn_c.setRange(1, 50); self.spn_c.setValue(3); ctrl.addWidget(self.spn_c); ctrl.addSpacing(15)
        btn_g = make_btn("Izgarayı Güncelle", "btn_secondary"); btn_g.clicked.connect(self._grid_guncelle); ctrl.addWidget(btn_g); ctrl.addStretch()
        self.main_lay.addLayout(ctrl)
        self.table = QTableWidget(); self.table.setAlternatingRowColors(True)
        self.table.horizontalHeader().sectionDoubleClicked.connect(self._edit_col_header)
        self.table.verticalHeader().sectionDoubleClicked.connect(self._edit_row_header)
        self.main_lay.addWidget(self.table)
        self._grid_guncelle()
        self.saved_path = None; self.saved_name = None
        self._btn_row("CSV Olarak Kaydet")

    def _edit_col_header(self, index):
        it = self.table.horizontalHeaderItem(index)
        old = it.text() if it else f"Başlık {index+1}"
        text, ok = QInputDialog.getText(self, "Sütun Başlığı", "Yeni başlık:", QLineEdit.Normal, old)
        if ok and text: self.table.setHorizontalHeaderItem(index, QTableWidgetItem(text))

    def _edit_row_header(self, index):
        it = self.table.verticalHeaderItem(index)
        old = it.text() if it else str(index+1)
        text, ok = QInputDialog.getText(self, "Satır Başlığı", "Yeni başlık:", QLineEdit.Normal, old)
        if ok and text: self.table.setVerticalHeaderItem(index, QTableWidgetItem(text))

    def _grid_guncelle(self):
        r = self.spn_r.value(); c = self.spn_c.value()
        self.table.setRowCount(r); self.table.setColumnCount(c)
        for j in range(c):
            if not self.table.horizontalHeaderItem(j):
                self.table.setHorizontalHeaderItem(j, QTableWidgetItem(f"Başlık {j+1}"))
        for i in range(r):
            if not self.table.verticalHeaderItem(i):
                self.table.setVerticalHeaderItem(i, QTableWidgetItem(str(i+1)))

    def accept(self):
        # OPT: pandas sadece burada, ilk CSV kaydında import edilir
        try:
            import pandas as pd
        except ImportError:
            ModernMessageBox.warning(self, "Hata", "Pandas yüklü değil.\nTerminal: pip install pandas")
            return
        ad, ok = QInputDialog.getText(self, "Kaydet", "Dosya Adı (Örn: Titrasyon_Sonuclari):")
        if not ok or not ad.strip(): return
        r = self.table.rowCount(); c = self.table.columnCount()
        cols = [((self.table.horizontalHeaderItem(j).text()) if self.table.horizontalHeaderItem(j) else f"C{j}") for j in range(c)]
        data = []; idx = []
        for i in range(r):
            it_v = self.table.verticalHeaderItem(i)
            idx.append(it_v.text() if it_v else str(i+1))
            data.append([(self.table.item(i,j).text() if self.table.item(i,j) else "") for j in range(c)])
        df = pd.DataFrame(data, columns=cols, index=idx)
        _ensure_dirs()
        fname = f"{_sanitize_name(ad.strip())}.csv"; fpath = os.path.join(TABLE_DIR, fname)
        try:
            df.to_csv(fpath, index=True); self.saved_path = fpath; self.saved_name = fname
            super().accept()
        except Exception as e:
            ModernMessageBox.warning(self, "Hata", f"Dosya kaydedilemedi:\n{e}")

class YeniProjeDialog(QDialog):
    def __init__(self, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Yeni Proje")
        self.setWindowFlags(Qt.Dialog | Qt.FramelessWindowHint)
        self.setAttribute(Qt.WA_TranslucentBackground)
        self.resize(480, 240)
        
        main_lay = QVBoxLayout(self)
        main_lay.setContentsMargins(0, 0, 0, 0)
        
        frame = QFrame()
        frame.setObjectName("cyber_dialog_frame")
        frame.setStyleSheet("""
            #cyber_dialog_frame {
                background-color: rgba(12, 18, 40, 0.95);
                border: 1px solid rgba(79, 219, 200, 0.4);
                border-radius: 12px;
            }
        """)
        lay = QVBoxLayout(frame)
        lay.setContentsMargins(24, 24, 24, 24)
        lay.setSpacing(16)
        
        # Header
        header_lay = QHBoxLayout()
        title = make_label("Yeni Proje Oluştur", bold=True, size=16)
        title.setStyleSheet("color: #4fdbc8; background: transparent;")
        header_lay.addWidget(title)
        
        btn_close = QPushButton("✕")
        btn_close.setCursor(Qt.PointingHandCursor)
        btn_close.setStyleSheet("QPushButton { background: transparent; color: #b0b8d0; border: none; font-size: 16px; font-weight: bold; } QPushButton:hover { color: #ff5451; }")
        btn_close.clicked.connect(self.reject)
        header_lay.addStretch()
        header_lay.addWidget(btn_close)
        
        lay.addLayout(header_lay)
        
        sub = make_label("Yeni araştırma projeniz için benzersiz ve açıklayıcı bir ad belirleyin.")
        sub.setStyleSheet("color: #6b7394; font-size: 13px; background: transparent;")
        lay.addWidget(sub)
        
        # Input
        self.ent = QLineEdit()
        self.ent.setPlaceholderText("Proje Adı (Örn: CRISPR-Cas9 Deneyi)")
        self.ent.setStyleSheet("""
            QLineEdit {
                background-color: #111a30;
                border: 1px solid #1e2d4a;
                border-radius: 6px;
                padding: 12px 14px;
                color: #e2e8f8;
                font-size: 14px;
            }
            QLineEdit:focus {
                border: 1px solid #4fdbc8;
                background-color: rgba(79, 219, 200, 0.05);
            }
        """)
        self.ent.returnPressed.connect(self.accept)
        lay.addWidget(self.ent)
        
        lay.addStretch()
        
        # Bottom Buttons
        btn_row = QHBoxLayout()
        btn_cancel = QPushButton("İptal")
        btn_cancel.setCursor(Qt.PointingHandCursor)
        btn_cancel.setStyleSheet("""
            QPushButton {
                background: transparent;
                border: 1px solid #1e2d4a;
                border-radius: 6px;
                color: #b0b8d0;
                padding: 8px 16px;
                font-size: 13px;
                font-weight: 500;
            }
            QPushButton:hover {
                background: #111a30;
                color: #e2e8f8;
                border: 1px solid #b0b8d0;
            }
        """)
        btn_cancel.clicked.connect(self.reject)
        
        btn_ok = QPushButton("Oluştur")
        btn_ok.setCursor(Qt.PointingHandCursor)
        btn_ok.setStyleSheet("""
            QPushButton {
                background: #4fdbc8;
                border: none;
                border-radius: 6px;
                color: #0a2a26;
                font-weight: bold;
                padding: 8px 24px;
                font-size: 13px;
            }
            QPushButton:hover {
                background: #3bc2af;
            }
        """)
        btn_ok.clicked.connect(self.accept)
        
        btn_row.addStretch()
        btn_row.addWidget(btn_cancel)
        btn_row.addWidget(btn_ok)
        
        lay.addLayout(btn_row)
        
        main_lay.addWidget(frame)

    def get_name(self): return self.ent.text().strip()

class ModernShareProjectDialog(QDialog):
    def __init__(self, proje_adi, drive_folder_id, otp_code, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Proje Paylaş")
        self.setWindowFlags(Qt.Dialog | Qt.FramelessWindowHint)
        self.setAttribute(Qt.WA_TranslucentBackground)
        self.resize(500, 320)
        
        main_lay = QVBoxLayout(self)
        main_lay.setContentsMargins(0, 0, 0, 0)
        
        frame = QFrame()
        frame.setObjectName("cyber_dialog_frame")
        frame.setStyleSheet("""
            #cyber_dialog_frame {
                background-color: rgba(12, 18, 40, 0.95);
                border: 1px solid rgba(79, 219, 200, 0.4);
                border-radius: 12px;
            }
        """)
        lay = QVBoxLayout(frame)
        lay.setContentsMargins(24, 24, 24, 24)
        lay.setSpacing(16)
        
        header_lay = QHBoxLayout()
        title = make_label(f"Paylaş: {proje_adi}", bold=True, size=16)
        title.setStyleSheet("color: #4fdbc8; background: transparent;")
        header_lay.addWidget(title)
        
        btn_close = QPushButton("✕")
        btn_close.setCursor(Qt.PointingHandCursor)
        btn_close.setStyleSheet("QPushButton { background: transparent; color: #b0b8d0; border: none; font-size: 16px; font-weight: bold; } QPushButton:hover { color: #ff5451; }")
        btn_close.clicked.connect(self.accept)
        header_lay.addStretch()
        header_lay.addWidget(btn_close)
        
        lay.addLayout(header_lay)
        
        sub = make_label("Arkadaşınızın projeye katılabilmesi için aşağıdaki tek kullanımlık kodu kopyalayıp gönderin. Bu kod sadece bir kez kullanılabilir.")
        sub.setWordWrap(True)
        sub.setStyleSheet("color: #6b7394; font-size: 13px; background: transparent;")
        lay.addWidget(sub)
        
        import base64
        code_str = base64.b64encode(f"{drive_folder_id}::{otp_code}".encode()).decode()
        self.code_str = code_str
        
        self.ent_code = QLineEdit(code_str)
        self.ent_code.setReadOnly(True)
        self.ent_code.setAlignment(Qt.AlignCenter)
        self.ent_code.setStyleSheet("""
            QLineEdit {
                background-color: #111a30;
                border: 2px dashed #4fdbc8;
                border-radius: 6px;
                padding: 16px;
                color: #e2e8f8;
                font-size: 18px;
                font-weight: bold;
                letter-spacing: 2px;
            }
        """)
        lay.addWidget(self.ent_code)
        
        lay.addStretch()
        
        btn_row = QHBoxLayout()
        self.btn_copy = QPushButton("Kodu Kopyala")
        self.btn_copy.setCursor(Qt.PointingHandCursor)
        self.btn_copy.setStyleSheet("""
            QPushButton {
                background: #4fdbc8;
                border: none;
                border-radius: 6px;
                color: #0a2a26;
                font-weight: bold;
                padding: 8px 24px;
                font-size: 13px;
            }
            QPushButton:hover {
                background: #3bc2af;
            }
        """)
        self.btn_copy.clicked.connect(self.copy_code)
        
        btn_row.addStretch()
        btn_row.addWidget(self.btn_copy)
        
        lay.addLayout(btn_row)
        main_lay.addWidget(frame)

    def copy_code(self):
        from PyQt5.QtWidgets import QApplication
        QApplication.clipboard().setText(self.code_str)
        self.btn_copy.setText("Kopyalandı!")

class TodoEkleDialog(BaseDialog):
    def __init__(self, arastirmacilar, parent=None, deneyler=None):
        super().__init__("Yeni Görev", parent); self.resize(500, 620)
        self.kisiler = [x.strip() for x in arastirmacilar.split(",") if x.strip()]
        self._header("Görev Ekle", "Görev detaylarını ve opsiyonları belirleyin")
        self.main_lay.addWidget(make_label("Görev Açıklaması:"))
        self.ent_task = QLineEdit(); self.ent_task.setPlaceholderText("Ne yapılacak?")
        self.ent_task.returnPressed.connect(self.accept)    # Enter → Ekle
        self.main_lay.addWidget(self.ent_task)

        # ── Haftalık planlayıcı: deney bağlantısı (proje deneyleri + "— Yok —") ──
        self.main_lay.addWidget(make_label("Deney Bağlantısı:"))
        self.cmb_deney = QComboBox()
        self.cmb_deney.addItem("— Yok —", "")
        for d in (deneyler or []):
            if not isinstance(d, dict):
                continue
            did = str(d.get("id") or "").strip()
            if not did:
                continue
            self.cmb_deney.addItem(str(d.get("ad") or did), did)
        if hasattr(self.cmb_deney, "setPlaceholderText"):
            self.cmb_deney.setToolTip("Görevin bir deneye bağlanması haftalık planda görünür kılar.")
        self.main_lay.addWidget(self.cmb_deney)

        # ── Plan tarihi (plan_date) — bitiş tarihiyle senkron ──
        self.main_lay.addWidget(make_label("Plan Tarihi (Haftalık Plan):"))
        yarin = datetime.datetime.now() + datetime.timedelta(days=1)
        self.dt_plan = QDateEdit(QDate(yarin.year, yarin.month, yarin.day))
        self.dt_plan.setCalendarPopup(True)
        self.dt_plan.setDisplayFormat("dd.MM.yyyy")
        self.main_lay.addWidget(self.dt_plan)

        self.chk_due = QCheckBox("Bitiş tarihi belirle"); self.main_lay.addWidget(self.chk_due)
        self.ent_due = QLineEdit()
        self.ent_due.setText((datetime.datetime.now()+datetime.timedelta(days=1)).strftime("%Y-%m-%d 17:00"))
        self.ent_due.setEnabled(False); self.main_lay.addWidget(self.ent_due)
        self.chk_due.toggled.connect(self.ent_due.setEnabled)
        # Plan tarihi değişince bitiş de onunla senkron kalsın (plan_date ↔ due_date)
        self.dt_plan.dateChanged.connect(self._plan_tarihi_degisti)
        self.chk_rem = QCheckBox("Hatırlatıcı ekle (PC Bildirimi)"); self.chk_rem.setEnabled(False)
        self.chk_due.toggled.connect(self.chk_rem.setEnabled); self.main_lay.addWidget(self.chk_rem)
        self.frame_rem = QFrame(); lay_rem = QHBoxLayout(self.frame_rem); lay_rem.setContentsMargins(0,0,0,0)
        self.chk_10m = QCheckBox("10 Dk Önce"); self.chk_1d = QCheckBox("1 Gün Önce")
        self.chk_1w  = QCheckBox("1 Hafta Önce"); self.chk_1M = QCheckBox("1 Ay Önce")
        lay_rem.addWidget(self.chk_10m); lay_rem.addWidget(self.chk_1d)
        lay_rem.addWidget(self.chk_1w); lay_rem.addWidget(self.chk_1M)
        self.frame_rem.setEnabled(False); self.main_lay.addWidget(self.frame_rem)
        self.chk_rem.toggled.connect(self.frame_rem.setEnabled)
        self.chk_assign = QCheckBox("Bu görev için kişi/kişiler ata"); self.main_lay.addWidget(self.chk_assign)
        self.listw_kisi = QListWidget(); self.listw_kisi.setSelectionMode(QAbstractItemView.MultiSelection); self.listw_kisi.setMaximumHeight(70)
        for k in self.kisiler: self.listw_kisi.addItem(k)
        self.listw_kisi.setEnabled(False); self.main_lay.addWidget(self.listw_kisi)
        self.chk_assign.toggled.connect(self.listw_kisi.setEnabled)
        self.main_lay.addStretch(); self._btn_row("Ekle")

    def _plan_tarihi_degisti(self, _qdate):
        """Plan tarihi değişince bitiş tarihi de aynı güne (17:00) çekilir."""
        if not self.chk_due.isChecked():
            return
        bugun = self.dt_plan.date()
        self.ent_due.setText(
            f"{bugun.toString('yyyy-MM-dd')} 17:00"
        )

    def data(self):
        task = self.ent_task.text().strip()
        due  = self.ent_due.text().strip() if self.chk_due.isChecked() else ""
        plan = self.dt_plan.date().toString("yyyy-MM-dd") if hasattr(self, "dt_plan") else ""
        rems = []
        if self.chk_rem.isChecked() and due:
            if self.chk_10m.isChecked(): rems.append("10m")
            if self.chk_1d.isChecked():  rems.append("1d")
            if self.chk_1w.isChecked():  rems.append("1w")
            if self.chk_1M.isChecked():  rems.append("1M")
        assigned = ", ".join([i.text() for i in self.listw_kisi.selectedItems()]) if self.chk_assign.isChecked() else ""
        return {
            "task": task,
            "due_date": due,
            "reminders": rems,
            "assigned_to": assigned,
            "plan_date": plan,
            "deney_id": str(self.cmb_deney.currentData() or "") if hasattr(self, "cmb_deney") else "",
        }


class ErtelemeDialog(BaseDialog):
    """Görev erteleme talebi: yeni tarih (QDateEdit) + mazeret.

    Talep, `planner_logic.erteleme_talebi_olustur` ile onaya girer; onaylanana
    kadar görevin mevcut tarihi değişmez. Dolayısıyla burada yalnızca istenen
    tarih ve mazeret toplanır.
    """
    def __init__(self, gorev=None, parent=None):
        super().__init__("Görev Erteleme Talebi", parent); self.resize(470, 360)
        gorev = gorev if isinstance(gorev, dict) else {}
        mevcut = gorev.get("plan_date") or gorev.get("due_date") or ""
        self._header("Erteleme Talebi", "Yeni tarih, onaylanana kadar görevde uygulanmaz.")

        self.main_lay.addWidget(make_label("Görev:", bold=True))
        self.lbl_gorev = make_label(gorev.get("task", "—"), bold=True, size=13)
        self.lbl_gorev.setWordWrap(True)
        self.main_lay.addWidget(self.lbl_gorev)

        bilgi = gorev_tarihi(mevcut)
        if bilgi:
            alt = f"Mevcut tarih: {bilgi.strftime('%d.%m.%Y')}"
        else:
            alt = "Mevcut tarih: —"
        self.main_lay.addWidget(make_label(alt, size=11))

        self.main_lay.addWidget(make_label("Yeni Tarih:", bold=True))
        self.dt_yeni = QDateEdit(self._varsayilan_tarih(bilgi))
        self.dt_yeni.setCalendarPopup(True)
        self.dt_yeni.setDisplayFormat("dd.MM.yyyy")
        self.main_lay.addWidget(self.dt_yeni)

        self.main_lay.addWidget(make_label("Mazeret (zorunlu):", bold=True))
        self.txt_neden = QTextEdit()
        self.txt_neden.setPlaceholderText("Örn: Antikor kargosu gecikti, numune hazırlığı ertelendi…")
        self.txt_neden.setMaximumHeight(96)
        self.main_lay.addWidget(self.txt_neden)

        self.main_lay.addStretch()
        self._btn_row("Talep Gönder")

    @staticmethod
    def _varsayilan_tarih(mevcut):
        """Varsayılan: mevcut tarihin ertesi günü; veri yoksa yarın."""
        hedef = (mevcut + datetime.timedelta(days=1)) if mevcut else (
            datetime.datetime.now() + datetime.timedelta(days=1)
        )
        return QDate(hedef.year, hedef.month, hedef.day)

    def data(self):
        return {
            "yeni_tarih": self.dt_yeni.date().toString("yyyy-MM-dd") + " 17:00",
            "neden": self.txt_neden.toPlainText().strip(),
        }

class KisiSorDialog(BaseDialog):
    def __init__(self, arastirmacilar, parent=None):
        super().__init__("Görevi Tamamla", parent); self.resize(340, 260)
        self._header("Kim tamamladı?", "Bir veya birden fazla seçin")
        self.listw = QListWidget(); self.listw.setSelectionMode(QAbstractItemView.MultiSelection)
        for k in [x.strip() for x in arastirmacilar.split(",") if x.strip()]: self.listw.addItem(k)
        self.main_lay.addWidget(self.listw); self._btn_row("Onayla [OK]")

    def secilen(self): return [i.text() for i in self.listw.selectedItems()]

class NotEkleDialog(BaseDialog):
    def __init__(self, arastirmacilar, prompt_fn, proje, whisper_mgr, app, parent=None, target_list=None):
        super().__init__("Not / Ses Ekle", parent); self.resize(540, 480)
        self.proje = proje; self.whisper_mgr = whisper_mgr; self.app = app; self.prompt_fn = prompt_fn
        self.target_list = target_list if target_list is not None else self.proje.setdefault("lab_defteri", [])
        self.is_recording = False; self.frames = []
        self._header("Lab Defteri — Not Ekle")
        g = QGridLayout()
        g.addWidget(make_label("Tarih:"), 0, 0)
        self.ent_tarih = QLineEdit(); self.ent_tarih.setText(str(datetime.datetime.now())[:16]); g.addWidget(self.ent_tarih, 0, 1)
        g.addWidget(make_label("Araştırmacılar:"), 1, 0)
        self.ent_kim = QLineEdit(); self.ent_kim.setText(arastirmacilar); g.addWidget(self.ent_kim, 1, 1)
        self.main_lay.addLayout(g)
        ses_f = QFrame(); ses_f.setObjectName("info_card"); ses_l = QHBoxLayout(ses_f)
        self.btn_mic = make_btn("●  Ses Kaydini Baslat", "btn_record_idle"); self.btn_mic.clicked.connect(self.toggle_record)
        self.lbl_status = make_label("Konuşun, bitirince tekrar basın"); self.lbl_status.setObjectName("content_subtitle")
        ses_l.addWidget(self.btn_mic); ses_l.addWidget(self.lbl_status); ses_l.addStretch()
        self.main_lay.addWidget(ses_f)
        self.main_lay.addWidget(make_label("Manuel not (opsiyonel):"))
        self.txt = QTextEdit(); self.txt.setPlaceholderText("Buraya yazabilirsiniz…"); self.txt.setMaximumHeight(100)
        self.main_lay.addWidget(self.txt)
        
        # RAG+ Insight (Arka Plan Kavrama) Modülü
        self.lbl_insight = QLabel("")
        self.lbl_insight.setStyleSheet("color: #4CAF50; font-style: italic; font-size: 11px;")
        self.lbl_insight.setWordWrap(True)
        self.main_lay.addWidget(self.lbl_insight)
        
        self._rag_timer = QTimer()
        self._rag_timer.setSingleShot(True)
        self._rag_timer.timeout.connect(self._do_rag_search)
        self.txt.textChanged.connect(self._on_text_changed)
        
        self.main_lay.addStretch(); self._btn_row("Kaydet")

    def _on_text_changed(self):
        if len(self.txt.toPlainText()) > 15:
            self.lbl_insight.setText("💡 Benzer literatür/veritabanı aranıyor...")
            self._rag_timer.start(1500)
        else:
            self.lbl_insight.setText("")
            self._rag_timer.stop()
            
    def _do_rag_search(self):
        text = self.txt.toPlainText()
        if not text: return
        
        def worker():
            try:
                if hasattr(self.app, 'engine') and self.app.engine and self.app.engine.rag:
                    res = self.app.engine.rag.query(text, n_results=1)
                    if res and res[0].get('metadata'):
                        src = res[0]['metadata'].get('source', 'Bilinmeyen Kaynak')
                        msg = f"💡 Bu notunuz '{os.path.basename(src)}' belgesindeki verilerle örtüşüyor."
                        QTimer.singleShot(0, lambda: self.lbl_insight.setText(msg))
                        return
            except Exception: pass
            QTimer.singleShot(0, lambda: self.lbl_insight.setText(""))
            
        threading.Thread(target=worker, daemon=True).start()

    def toggle_record(self):
        if not _check_pyaudio():           # LAZY kontrol
            self.lbl_status.setText("PyAudio yuklu degil - sadece manuel not kullanabilirsiniz.")
            return
        if not self.is_recording:
            self.is_recording = True; self.frames = []
            self.btn_mic.setText("■  Kaydi Durdur"); self.btn_mic.setObjectName("btn_record_active")
            self.btn_mic.style().unpolish(self.btn_mic); self.btn_mic.style().polish(self.btn_mic)
            self.lbl_status.setText("⏺  Kaydediliyor…")
            threading.Thread(target=self._record_loop, daemon=True).start()
        else:
            self.is_recording = False; self.btn_mic.setText("√  Arka Planda..."); self.btn_mic.setEnabled(False)
            self.lbl_status.setText("Yapay zeka arka planda çeviriyor…")
            t = threading.Thread(target=self._process_bg, args=(self.frames.copy(), self.ent_tarih.text(), self.ent_kim.text()), daemon=True)
            self.app.active_bg.append(t); t.start()
            sistem_bildirimi("LabMate", "Ses arka planda çevriliyor.")

    def _record_loop(self):
        from core.audio import AudioRecorder
        try:
            with suppress_alsa():
                with AudioRecorder() as rec:
                    while getattr(self, 'is_recording', False):
                        rec.record_chunk()
            self.frames = rec.frames
        except Exception as e:
            print(f"[PyAudio HATA] {e}")

    def _process_bg(self, frames, tarih, kim):
        tmp = os.path.join(BASE_DIR, f"tmp_{uuid.uuid4()}.wav")
        wf  = wave.open(tmp, "wb")
        wf.setnchannels(1); wf.setsampwidth(2); wf.setframerate(16000)
        wf.writeframes(b"".join(frames)); wf.close()
        
        prompt = self.prompt_fn()
        yazi = self.whisper_mgr.transcribe_file(tmp, prompt)
        
        if not yazi.startswith("[HATA"):
            self.target_list.append({"tarih": tarih, "kimler": kim, "icerik": f"[Sesli Not]: {yazi}"})
            self.app._proje_guncelle_sync(self.proje)
        try: os.remove(tmp)
        except Exception: pass
        sistem_bildirimi("Çeviri Tamamlandı", f"{self.proje['ad']} — sesli not eklendi.")
        try: self.app.active_bg.remove(threading.current_thread())
        except Exception: pass

    def get_data(self): return self.ent_tarih.text(), self.ent_kim.text(), self.txt.toPlainText().strip()
class EnvanterDialog(BaseDialog):
    def __init__(self, veri=None, parent=None, projeler=None, aktif_pid=None):
        super().__init__("Kimyasal / Envanter Detayları", parent)
        self.resize(520, 640)
        self.veri = veri if isinstance(veri, dict) else None
        self._parent_widget = parent
        self.projeler = projeler if isinstance(projeler, dict) else self._parent_projeler(parent)
        self.aktif_pid = str(aktif_pid or self._parent_aktif_pid(parent) or "")
        self._header("Envanter Kaydı", "Lütfen envanter bilgilerini giriniz.")

        form = QFormLayout()
        self.ent_ad = QLineEdit()
        self.ent_ad.setPlaceholderText("Kimyasal / malzeme adı")

        h_miktar = QHBoxLayout()
        self.ent_miktar = QLineEdit()
        self.ent_miktar.setPlaceholderText("Miktar*")
        self.cmb_birim = QComboBox()
        self.cmb_birim.setEditable(True)
        self.cmb_birim.addItems(list(BIRIM_SETI))
        h_miktar.addWidget(self.ent_miktar)
        h_miktar.addWidget(self.cmb_birim)

        self.ent_skt = QLineEdit()
        self.ent_skt.setPlaceholderText("Opsiyonel")
        self.cmb_saklama = QComboBox()
        self.cmb_saklama.addItems(["Oda Sıcaklığı", "+4°C", "-20°C", "-80°C", "Sıvı Azot", "Karanlık", "Belirtilmemiş"])
        self.cmb_saklama.setEditable(True)
        self.ent_lokasyon = QLineEdit()
        self.ent_lokasyon.setPlaceholderText("Örn: Dolap A, Raf 2")
        self.ent_uyari = QLineEdit()
        self.ent_uyari.setPlaceholderText("Miktar azaldığında uyarı")
        # Kimyasal kimlik alanları (envanter_store GUNCELLE_ALANLARI ile uyumlu)
        self.spn_mw = QDoubleSpinBox()
        self.spn_mw.setRange(0.0, 1e6)
        self.spn_mw.setDecimals(2)
        self.spn_mw.setSpecialValueText("—")
        self.spn_mw.setSuffix(" g/mol")
        self.ent_formul = QLineEdit()
        self.ent_formul.setPlaceholderText("Örn: C6H12O6")
        self.ent_cas = QLineEdit()
        self.ent_cas.setPlaceholderText("Örn: 50-00-0")
        self.txt_not = QTextEdit()
        self.txt_not.setMaximumHeight(90)

        form.addRow("Kimyasal Adı*:", self.ent_ad)
        form.addRow("Miktar*:", h_miktar)
        form.addRow("Son Kullanma Tarihi:", self.ent_skt)
        form.addRow("Saklama Koşulu:", self.cmb_saklama)
        form.addRow("Konum:", self.ent_lokasyon)
        form.addRow("Uyarı Eşiği:", self.ent_uyari)
        form.addRow("MW (g/mol):", self.spn_mw)
        form.addRow("Formül:", self.ent_formul)
        form.addRow("CAS:", self.ent_cas)
        form.addRow("Ek Bilgi / Notlar:", self.txt_not)
        self.main_lay.addLayout(form)

        self.main_lay.addWidget(make_sep())
        self.main_lay.addWidget(make_label("Kapsam:", bold=True))
        self.rb_proje = QRadioButton("Proje özel")
        self.rb_lab = QRadioButton("Lab (tüm projelerimde görünür)")
        self.rb_proje.setChecked(True)
        self.rb_lab.setChecked(False)
        self.rb_proje.toggled.connect(self._kapsam_guncelle)
        k_row = QHBoxLayout()
        k_row.addWidget(self.rb_proje)
        k_row.addWidget(self.rb_lab)
        k_row.addStretch()
        self.main_lay.addLayout(k_row)

        self.lbl_kapsam_ipucu = make_label("")
        self.lbl_kapsam_ipucu.setWordWrap(True)
        self.main_lay.addWidget(self.lbl_kapsam_ipucu)

        self.main_lay.addWidget(make_label("Proje seçimi (kapsam=proje):"))
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setMaximumHeight(140)
        self.proje_container = QWidget()
        self.proje_lay = QVBoxLayout(self.proje_container)
        self.proje_lay.setContentsMargins(0, 0, 0, 0)
        self.proje_lay.setAlignment(Qt.AlignTop)
        scroll.setWidget(self.proje_container)
        self.main_lay.addWidget(scroll)
        self.chk_projeler = {}
        self._proje_listesini_doldur()

        self._btn_row("Tamam")
        self._veri_yukle()

    @staticmethod
    def _parent_projeler(parent):
        w = parent
        for _ in range(6):
            if w is None:
                break
            app = getattr(w, "app", None)
            if app is not None and getattr(app, "projeler", None) is not None:
                return app.projeler
            if getattr(w, "projeler", None) is not None:
                return w.projeler
            nxt = w.parent() if hasattr(w, "parent") else None
            w = nxt() if callable(nxt) else nxt
        return {}

    @staticmethod
    def _parent_aktif_pid(parent):
        w = parent
        for _ in range(6):
            if w is None:
                break
            app = getattr(w, "app", None)
            if app is not None and getattr(app, "_active_pid", None):
                return app._active_pid
            pid = getattr(w, "_active_pid", None)
            if pid:
                return pid
            nxt = w.parent() if hasattr(w, "parent") else None
            w = nxt() if callable(nxt) else nxt
        return None

    def _proje_listesini_doldur(self):
        while self.proje_lay.count():
            item = self.proje_lay.takeAt(0)
            w = item.widget()
            if w is not None:
                w.deleteLater()
        self.chk_projeler = {}
        projeler = self.projeler or {}
        if not projeler:
            self.proje_lay.addWidget(make_label("Proje bulunamadı."))
            return
        secili = set(str(x) for x in (self.veri or {}).get("proje_ids") or [])
        if not secili and self.aktif_pid:
            secili = {str(self.aktif_pid)}
        for pid, p in projeler.items():
            if not isinstance(p, dict):
                continue
            ad = str(p.get("ad") or pid)
            chk = QCheckBox(ad)
            chk.setProperty("pid", str(pid))
            chk.setChecked(str(pid) in secili)
            self.chk_projeler[str(pid)] = chk
            self.proje_lay.addWidget(chk)

    def _kapsam_guncelle(self, *_):
        lab = self.rb_lab.isChecked()
        for chk in self.chk_projeler.values():
            chk.setEnabled(not lab)
        self.lbl_kapsam_ipucu.setText(
            "Lab: oluşturduğum tüm projelerimde görünür (+ bağladıklarım)."
            if lab else
            "Proje özel: yalnızca seçtiğiniz projelerde görünür."
        )

    def _secili_proje_ids(self):
        return [pid for pid, chk in self.chk_projeler.items() if chk.isChecked()]

    def _veri_yukle(self):
        v = self.veri
        if not v:
            if self.aktif_pid and self.aktif_pid in self.chk_projeler:
                self.chk_projeler[str(self.aktif_pid)].setChecked(True)
            self._kapsam_guncelle()
            return
        self.ent_ad.setText(str(v.get("ad") or ""))
        self.ent_miktar.setText(env_goster_sayi(v.get("miktar")) if v.get("miktar") is not None else "")
        birim = str(v.get("birim") or "")
        if birim:
            if self.cmb_birim.findText(birim) < 0:
                self.cmb_birim.addItem(birim)
            self.cmb_birim.setCurrentText(birim)
        else:
            self.cmb_birim.setCurrentText("mL")
        self.ent_skt.setText(str(v.get("skt") or ""))
        self.cmb_saklama.setCurrentText(str(v.get("saklama_kosulu") or "Oda Sıcaklığı"))
        self.ent_lokasyon.setText(str(v.get("lokasyon") or ""))
        esik = v.get("uyari_esigi")
        self.ent_uyari.setText("" if esik in (None, "") else env_goster_sayi(esik))
        mw = env_sayi(v.get("mol_agirligi"), 0.0)
        self.spn_mw.setValue(mw if mw > 0 else 0.0)
        self.ent_formul.setText(str(v.get("formul") or ""))
        self.ent_cas.setText(str(v.get("cas") or ""))
        self.txt_not.setText(str(v.get("notlar") or ""))
        kapsam = str(v.get("kapsam") or "proje")
        if kapsam == "lab":
            self.rb_lab.setChecked(True)
            self.rb_proje.setChecked(False)
        else:
            self.rb_proje.setChecked(True)
            self.rb_lab.setChecked(False)
        secili = set(str(x) for x in (v.get("proje_ids") or []))
        if not secili and self.aktif_pid:
            secili = {str(self.aktif_pid)}
        for pid, chk in self.chk_projeler.items():
            chk.setChecked(pid in secili)
        self._kapsam_guncelle()

    def accept(self):
        ad = self.ent_ad.text().strip()
        if not ad:
            ModernMessageBox.warning(self, "Eksik Alan", "Lütfen zorunlu alanları (Ad ve Miktar) doldurunuz.")
            return
        if self.ent_miktar.text().strip() == "":
            ModernMessageBox.warning(self, "Eksik Alan", "Lütfen zorunlu alanları (Ad ve Miktar) doldurunuz.")
            return
        kapsam = "lab" if self.rb_lab.isChecked() else "proje"
        if kapsam == "proje" and not self._secili_proje_ids():
            ModernMessageBox.warning(self, "Eksik Alan", "Proje özel kapsamda en az bir proje seçmelisiniz.")
            return
        super().accept()

    def get_data(self):
        ad = self.ent_ad.text().strip()
        kapsam = "lab" if self.rb_lab.isChecked() else "proje"
        proje_ids = [] if kapsam == "lab" else list(self._secili_proje_ids())
        data = {
            "kapsam": kapsam,
            "proje_ids": proje_ids,
            "ad": ad,
            "miktar": env_sayi(self.ent_miktar.text(), 0.0),
            "birim": self.cmb_birim.currentText().strip(),
            "skt": self.ent_skt.text().strip(),
            "saklama_kosulu": self.cmb_saklama.currentText().strip(),
            "lokasyon": self.ent_lokasyon.text().strip(),
            "uyari_esigi": env_sayi(self.ent_uyari.text(), 0.0),
            "mol_agirligi": round(self.spn_mw.value(), 3) if self.spn_mw.value() > 0 else None,
            "formul": self.ent_formul.text().strip(),
            "cas": self.ent_cas.text().strip(),
            "notlar": self.txt_not.toPlainText().strip(),
        }
        eid = str((self.veri or {}).get("eid") or "").strip()
        if eid:
            data["eid"] = eid
        else:
            data["tarih"] = str(datetime.date.today())
        return data


class EnvanterDetayDialog(BaseDialog):
    def __init__(self, veri, projeler=None, parent=None):
        super().__init__("Envanter Detayı", parent)
        self.resize(460, 560)
        self.veri = veri if isinstance(veri, dict) else {}
        self.duzenle_talep = False
        self.bag_kaydedildi = False
        self._bag_bas = set(str(x) for x in self.veri.get("bagli_projeler") or [])
        ad = str(self.veri.get("ad") or "Envanter Detayı")
        kapsam = str(self.veri.get("kapsam") or "proje")
        self._header(ad, "Lab" if kapsam == "lab" else "Proje özel")

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setStyleSheet("QScrollArea { border: none; background: transparent; }")
        container = QWidget()
        container.setStyleSheet("background: transparent;")
        scroll.setWidget(container)
        lay = QVBoxLayout(container)
        lay.setContentsMargins(8, 8, 8, 8)
        lay.setSpacing(10)

        def add_info_row(baslik, deger, renk=None):
            if deger in (None, ""):
                return
            r = QHBoxLayout()
            lbl_b = make_label(baslik, color="#a0a5b5", bold=True)
            if renk:
                lbl_d = make_label(str(deger), color=renk, bold=True)
            else:
                lbl_d = make_label(str(deger), color="#ffffff", bold=True)
            lbl_d.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
            r.addWidget(lbl_b)
            r.addWidget(lbl_d)
            lay.addLayout(r)

        esik = env_sayi(self.veri.get("uyari_esigi"), 0.0)
        miktar = env_sayi(self.veri.get("miktar"), 0.0)
        dusuk = env_dusuk_stok_mu(self.veri)
        add_info_row("Miktar", f"{env_goster_sayi(miktar)} {self.veri.get('birim') or ''}".strip(),
                     "#ff5451" if dusuk else None)
        add_info_row("Uyarı Eşiği", env_goster_sayi(esik) if esik else "-",
                     "#ff5451" if dusuk else None)
        add_info_row("Son Kullanma", self.veri.get("skt") or "-")
        add_info_row("Saklama", self.veri.get("saklama_kosulu") or "-")
        add_info_row("Konum", self.veri.get("lokasyon") or "-")
        mw = env_sayi(self.veri.get("mol_agirligi"), 0.0)
        if mw > 0:
            add_info_row("MW", f"{env_goster_sayi(mw)} g/mol")
        add_info_row("Formül", self.veri.get("formul") or "-")
        add_info_row("CAS", self.veri.get("cas") or "-")
        add_info_row("Tarih", self.veri.get("tarih") or "-")
        add_info_row("Kapsam", "🌐 Lab" if kapsam == "lab" else "🔒 Proje",
                     "#8083ff" if kapsam == "lab" else "#4fdbc8")
        notlar = str(self.veri.get("notlar") or "")
        if notlar:
            lay.addWidget(make_label("Notlar", bold=True, size=12, color="#00d4aa"))
            lbl_not = make_label(notlar, color="#dee1f0")
            lbl_not.setWordWrap(True)
            lay.addWidget(lbl_not)

        lay.addWidget(make_sep())
        lay.addWidget(make_label("Proje Bağlantıları", bold=True))
        self.chk_baglar = {}
        bagli_mevcut = set(str(x) for x in self.veri.get("bagli_projeler") or [])
        proje_ids = set(str(x) for x in self.veri.get("proje_ids") or [])
        projeler = projeler if isinstance(projeler, dict) else {}
        if not projeler:
            w = parent
            for _ in range(6):
                if w is None:
                    break
                app = getattr(w, "app", None)
                if app is not None and getattr(app, "projeler", None) is not None:
                    projeler = app.projeler
                    break
                if getattr(w, "projeler", None) is not None:
                    projeler = w.projeler
                    break
                nxt = w.parent() if hasattr(w, "parent") else None
                w = nxt() if callable(nxt) else nxt
        if not projeler:
            lay.addWidget(make_label("Proje bulunamadı."))
        else:
            for pid, p in projeler.items():
                if not isinstance(p, dict):
                    continue
                chk = QCheckBox(str(p.get("ad") or pid))
                chk.setProperty("pid", str(pid))
                chk.setChecked(str(pid) in bagli_mevcut or str(pid) in proje_ids)
                chk.setEnabled(str(pid) not in proje_ids)
                self.chk_baglar[str(pid)] = chk
                lay.addWidget(chk)
        lay.addStretch()
        self.main_lay.addWidget(scroll)

        r = QHBoxLayout()
        r.addStretch()
        btn_iptal = make_btn("İptal", "btn_secondary")
        btn_bag = make_btn("Bağlantıları Kaydet", "btn_secondary")
        btn_duz = make_btn("Düzenle", "btn_primary")
        btn_iptal.clicked.connect(self.reject)
        btn_bag.clicked.connect(self._bag_kaydet)
        btn_duz.clicked.connect(self._duzenle)
        r.addWidget(btn_iptal)
        r.addWidget(btn_bag)
        r.addWidget(btn_duz)
        self.main_lay.addLayout(r)

    def _duzenle(self):
        self.duzenle_talep = True
        self.accept()

    def _bag_kaydet(self):
        self.bag_kaydedildi = True
        self.accept()

    def degisiklik(self):
        yeni = set(pid for pid, chk in self.chk_baglar.items() if chk.isChecked())
        eski = set(self._bag_bas)
        eklenecek = sorted(yeni - eski)
        cikarilacak = sorted(eski - yeni)
        return eklenecek, cikarilacak


class OrnekDialog(BaseDialog):
    def __init__(self, veri=None, parent=None):
        super().__init__("Örnek Detayları", parent)
        self.resize(500, 650)
        self._header("Örnek Kaydı", "Lütfen örnek bilgilerini giriniz.")
        
        form = QFormLayout()
        
        self.ent_ad = QLineEdit()
        self.ent_kod = QLineEdit()
        self.ent_kod.setPlaceholderText("Örn: SMPL-001")
        self.cmb_tip = QComboBox()
        self.cmb_tip.addItems(["Bilinmeyen", "Kan", "Doku", "Plazma", "İdrar", "DNA/RNA", "Protein", "Diğer"])
        
        h_miktar = QHBoxLayout()
        self.ent_miktar = QLineEdit()
        self.cmb_birim = QComboBox()
        self.cmb_birim.addItems(["µL", "mL", "L", "mg", "g", "kg", "adet"])
        h_miktar.addWidget(self.ent_miktar)
        h_miktar.addWidget(self.cmb_birim)
        
        self.cmb_saklama = QComboBox()
        self.cmb_saklama.addItems(["Oda Sıcaklığı", "+4°C", "-20°C", "-80°C", "Sıvı Azot", "Belirtilmemiş"])
        
        self.ent_lokasyon = QLineEdit()
        self.txt_not = QTextEdit()
        
        # Dinamik Ölçümler
        self.ent_ph = QLineEdit()
        self.ent_tuzluluk = QLineEdit()
        self.ent_sicaklik = QLineEdit()
        self.ent_oksijen = QLineEdit()
        
        form.addRow("Örnek Adı/ID:", self.ent_ad)
        form.addRow("Örnek Kodu:", self.ent_kod)
        form.addRow("Tipi:", self.cmb_tip)
        form.addRow("Miktar:", h_miktar)
        form.addRow("Saklama Koşulu:", self.cmb_saklama)
        form.addRow("Lokasyon:", self.ent_lokasyon)
        
        lbl_dinamik = make_label("── Dinamik Ölçümler ──", bold=True, size=11, color="#00d4aa")
        form.addRow(lbl_dinamik)
        form.addRow("pH:", self.ent_ph)
        form.addRow("Tuzluluk:", self.ent_tuzluluk)
        form.addRow("Sıcaklık:", self.ent_sicaklik)
        form.addRow("% Doymuş Oksijen:", self.ent_oksijen)
        
        lbl_notlar = make_label("── Diğer ──", bold=True, size=11)
        form.addRow(lbl_notlar)
        form.addRow("Notlar:", self.txt_not)
        
        self.main_lay.addLayout(form)
        self._btn_row("Tamam")
        
        if veri:
            self.ent_ad.setText(veri.get("ad", ""))
            self.ent_kod.setText(veri.get("kod", ""))
            self.cmb_tip.setCurrentText(veri.get("tip", "Bilinmeyen"))
            self.ent_miktar.setText(str(veri.get("miktar", "")))
            self.cmb_birim.setCurrentText(veri.get("birim", "µL"))
            self.cmb_saklama.setCurrentText(veri.get("saklama_kosulu", "Belirtilmemiş"))
            self.ent_lokasyon.setText(veri.get("lokasyon", ""))
            self.txt_not.setText(veri.get("notlar", ""))
            self.ent_ph.setText(veri.get("ph", ""))
            self.ent_tuzluluk.setText(veri.get("tuzluluk", ""))
            self.ent_sicaklik.setText(veri.get("sicaklik", ""))
            self.ent_oksijen.setText(veri.get("oksijen", ""))
            
    def get_data(self):
        return {
            "ad": self.ent_ad.text().strip(),
            "kod": self.ent_kod.text().strip(),
            "tip": self.cmb_tip.currentText(),
            "miktar": self.ent_miktar.text().strip(),
            "birim": self.cmb_birim.currentText(),
            "saklama_kosulu": self.cmb_saklama.currentText(),
            "lokasyon": self.ent_lokasyon.text().strip(),
            "ph": self.ent_ph.text().strip(),
            "tuzluluk": self.ent_tuzluluk.text().strip(),
            "sicaklik": self.ent_sicaklik.text().strip(),
            "oksijen": self.ent_oksijen.text().strip(),
            "notlar": self.txt_not.toPlainText().strip(),
            "tarih": str(datetime.date.today())
        }

class OrnekDetayDialog(BaseDialog):
    def __init__(self, veri, parent=None):
        super().__init__("Örnek Detayı", parent)
        self.resize(400, 600)
        
        self.veri = veri
        ad = veri.get("ad", "Bilinmeyen Örnek")
        kod = veri.get("kod", "")
        if kod:
            self._header(ad, f"Kod: {kod}")
        else:
            self._header(ad, "Detay Görünümü")
        
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setStyleSheet("QScrollArea { border: none; background: transparent; }")
        container = QWidget()
        container.setStyleSheet("background: transparent;")
        scroll.setWidget(container)
        lay = QVBoxLayout(container)
        lay.setContentsMargins(10, 10, 10, 10)
        lay.setSpacing(12)
        
        def add_info_row(baslik, deger):
            if not deger: return
            r = QHBoxLayout()
            lbl_b = make_label(baslik, color="#a0a5b5", bold=True)
            lbl_d = make_label(str(deger), color="#ffffff", bold=True)
            lbl_d.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
            r.addWidget(lbl_b)
            r.addWidget(lbl_d)
            lay.addLayout(r)
            
            line = QFrame()
            line.setFrameShape(QFrame.HLine)
            line.setStyleSheet("background-color: rgba(255, 255, 255, 0.1); max-height: 1px;")
            lay.addWidget(line)
        
        add_info_row("Tipi", veri.get("tip"))
        miktar_str = f"{veri.get('miktar', '')} {veri.get('birim', '')}".strip()
        add_info_row("Miktar", miktar_str)
        add_info_row("Saklama Koşulu", veri.get("saklama_kosulu"))
        add_info_row("Lokasyon", veri.get("lokasyon"))
        add_info_row("Kayıt Tarihi", veri.get("tarih"))
        
        dinamik_dolu = any(veri.get(k) for k in ["ph", "tuzluluk", "sicaklik", "oksijen"])
        if dinamik_dolu:
            lay.addSpacing(10)
            l = make_label("Ölçümler", bold=True, size=12, color="#00d4aa")
            lay.addWidget(l)
            add_info_row("pH", veri.get("ph"))
            add_info_row("Tuzluluk", veri.get("tuzluluk"))
            add_info_row("Sıcaklık", veri.get("sicaklik"))
            add_info_row("% Oksijen", veri.get("oksijen"))
            
        notlar = veri.get("notlar", "")
        if notlar:
            lay.addSpacing(10)
            l = make_label("Notlar", bold=True, size=12, color="#00d4aa")
            lay.addWidget(l)
            lbl_not = make_label(notlar, color="#dee1f0")
            lbl_not.setWordWrap(True)
            lay.addWidget(lbl_not)
        
        lay.addStretch()
        self.main_lay.addWidget(scroll)
        
        btn_duzenle = make_btn("Düzenle", "btn_primary")
        btn_kapat = make_btn("Kapat", "btn_secondary")
        btn_duzenle.clicked.connect(self.accept)
        btn_kapat.clicked.connect(self.reject)
        
        r = QHBoxLayout()
        r.addStretch()
        r.addWidget(btn_kapat)
        r.addWidget(btn_duzenle)
        self.main_lay.addLayout(r)

class HesapSihirbaziDialog(BaseDialog):
    """Çözelti Hesap Sihirbazı — seyreltme, tartım, yüzde ve master mix.

    4 sekme: C1V1=C2V2 seyreltme, molarite tartımı (solution_calc), yüzde
    çözelti (%w/v, %v/v) ve master mix tablosu. "Markdown Notu Kopyala"
    doldurulan alanlardan Markdown özeti üretip panoya kopyalar.
    """

    def __init__(self, parent=None):
        super().__init__("Çözelti Hesap Sihirbazı", parent)
        self.resize(660, 620)
        self._header("Çözelti Hesap Sihirbazı", "Seyreltme, tartım, yüzde ve master mix hesapları")

        self.tabs = QTabWidget()
        self.main_lay.addWidget(self.tabs)

        self._build_seyreltme()
        self._build_tartim()
        self._build_yuzde()
        self._build_mastermix()

        row = QHBoxLayout()
        row.addStretch()
        btn_kapat = make_btn("Kapat", "btn_secondary")
        btn_kapat.clicked.connect(self.reject)
        btn_md = make_btn("Markdown Notu Kopyala", "btn_primary")
        btn_md.clicked.connect(self._markdown_kopyala)
        row.addWidget(btn_kapat)
        row.addWidget(btn_md)
        self.main_lay.addLayout(row)
        self.lbl_md_durum = make_label("")
        self.main_lay.addWidget(self.lbl_md_durum)

    # ── Sekme 1: Seyreltme (C1V1 = C2V2) ────────────────────────────────────
    def _build_seyreltme(self):
        w = QWidget()
        lay = QFormLayout(w)
        self.ent_c1 = QLineEdit(); self.ent_c1.setPlaceholderText("Başlangıç derişimi")
        self.ent_v1 = QLineEdit(); self.ent_v1.setPlaceholderText("Başlangıç hacmi")
        self.ent_c2 = QLineEdit(); self.ent_c2.setPlaceholderText("Hedef derişim")
        self.ent_v2 = QLineEdit(); self.ent_v2.setPlaceholderText("Hedef hacim")
        self.cmb_seyr_birim = QComboBox()
        self.cmb_seyr_birim.addItems(list(MOLARITE_BIRIMLERI))
        b_row = QHBoxLayout()
        b_row.addWidget(self.cmb_seyr_birim)
        b_row.addStretch()
        lay.addRow("Derişim Birimi (C1 = C2):", b_row)
        lay.addRow("C1:", self.ent_c1)
        lay.addRow("V1:", self.ent_v1)
        lay.addRow("C2:", self.ent_c2)
        lay.addRow("V2:", self.ent_v2)
        btn = make_btn("Hesapla", "btn_primary")
        btn.clicked.connect(self._seyreltme_hesapla)
        lay.addRow(btn)
        self.lbl_seyr_sonuc = make_label("Boş alanı seçip Hesapla'ya basın (1 alan boş olmalı).")
        self.lbl_seyr_sonuc.setWordWrap(True)
        lay.addRow(self.lbl_seyr_sonuc)
        self.tabs.addTab(w, "Seyreltme")

    def _seyreltme_degerleri(self):
        import math
        alanlar = {"C1": self.ent_c1, "V1": self.ent_v1, "C2": self.ent_c2, "V2": self.ent_v2}
        degerler = {}
        for ad, ent in alanlar.items():
            t = ent.text().strip()
            if not t:
                continue
            try:
                val = float(t.replace(",", "."))
                if not math.isfinite(val):
                    raise ValueError(f"{ad} alanı sonlu bir sayı olmalıdır.")
                degerler[ad] = val
            except (ValueError, OverflowError):
                raise ValueError(f"{ad} alanı geçerli bir sayı değil.")
        return alanlar, degerler

    def _seyreltme_hesapla(self):
        import math
        try:
            alanlar, degerler = self._seyreltme_degerleri()
        except ValueError as e:
            self.lbl_seyr_sonuc.setText(f"⚠ {e}")
            return
        bos = [ad for ad in alanlar if ad not in degerler]
        if len(bos) != 1:
            self.lbl_seyr_sonuc.setText(
                "Hesaplanacak tam olarak bir alan boş bırakılmalı (diğerleri dolu)."
            )
            return
        c1, v1 = degerler.get("C1"), degerler.get("V1")
        c2, v2 = degerler.get("C2"), degerler.get("V2")
        try:
            if bos[0] == "C2":
                d = c1 * v1 / v2
            elif bos[0] == "V1":
                d = c2 * v2 / c1
            elif bos[0] == "C1":
                d = c2 * v2 / v1
            else:
                d = c1 * v1 / c2
            if not math.isfinite(d):
                raise OverflowError()
        except ZeroDivisionError:
            self.lbl_seyr_sonuc.setText("⚠ Sıfıra bölme — dolu alanlar 0 olamaz.")
            return
        except OverflowError:
            self.lbl_seyr_sonuc.setText("⚠ Sayısal taşma hatası (Overflow) — girdileri kontrol edin.")
            return
        if d <= 0:
            self.lbl_seyr_sonuc.setText("⚠ Sonuç 0 veya negatif — girdileri kontrol edin.")
            return
        metin = f"{d:g}"
        alanlar[bos[0]].setText(metin)
        birim = self.cmb_seyr_birim.currentText()
        if bos[0].startswith("C"):
            self.lbl_seyr_sonuc.setText(f"✓ {bos[0]} = {metin} {birim}  (C1V1 = C2V2)")
        else:
            self.lbl_seyr_sonuc.setText(f"✓ {bos[0]} = {metin}  (hacim birimi V1 = V2 ile aynı)")

    # ── Sekme 2: Molarite Tartım ─────────────────────────────────────────────
    def _build_tartim(self):
        w = QWidget()
        lay = QFormLayout(w)
        self.ent_tartim_deger = QLineEdit()
        self.ent_tartim_deger.setPlaceholderText("Örn: 50")
        self.cmb_tartim_birim = QComboBox()
        self.cmb_tartim_birim.addItems(list(MOLARITE_BIRIMLERI))
        t_row = QHBoxLayout()
        t_row.addWidget(self.ent_tartim_deger)
        t_row.addWidget(self.cmb_tartim_birim)
        t_row.addStretch()
        lay.addRow("Derişim:", t_row)
        self.spn_tartim_hacim = QDoubleSpinBox()
        self.spn_tartim_hacim.setRange(0.0, 100000.0)
        self.spn_tartim_hacim.setDecimals(2)
        self.spn_tartim_hacim.setValue(100.0)
        self.spn_tartim_hacim.setSuffix(" mL")
        lay.addRow("Hacim:", self.spn_tartim_hacim)
        self.spn_tartim_mw = QDoubleSpinBox()
        self.spn_tartim_mw.setRange(0.0, 1e6)
        self.spn_tartim_mw.setDecimals(2)
        self.spn_tartim_mw.setSpecialValueText("—")
        self.spn_tartim_mw.setSuffix(" g/mol")
        lay.addRow("MW (g/mol):", self.spn_tartim_mw)
        btn = make_btn("Hesapla", "btn_primary")
        btn.clicked.connect(self._tartim_hesapla)
        lay.addRow(btn)
        self.lbl_tartim_sonuc = make_label("")
        self.lbl_tartim_sonuc.setWordWrap(True)
        lay.addRow(self.lbl_tartim_sonuc)
        self.tabs.addTab(w, "Molarite Tartım")
        self._tartim_sonuc_ozet = ""

    def _tartim_hesapla(self):
        self._tartim_sonuc_ozet = ""
        try:
            deger = float(self.ent_tartim_deger.text().strip().replace(",", "."))
        except ValueError:
            self.lbl_tartim_sonuc.setText("⚠ Derişim boş veya sayısal değil.")
            return
        try:
            sonuc = cozelti_hazirlama_hesapla(
                deger,
                self.cmb_tartim_birim.currentText(),
                self.spn_tartim_hacim.value(),
                self.spn_tartim_mw.value() if self.spn_tartim_mw.value() > 0 else None,
            )
        except ValueError as e:
            self.lbl_tartim_sonuc.setText(f"⚠ {e}")
            return
        self._tartim_sonuc_ozet = sonuc["ozet"]
        self.lbl_tartim_sonuc.setText(
            f"Tartılacak: {sonuc['miktar']:g} {sonuc['sonuc_birimi']}\n{sonuc['ozet']}"
        )

    # ── Sekme 3: Yüzde Çözelti ───────────────────────────────────────────────
    def _build_yuzde(self):
        w = QWidget()
        lay = QFormLayout(w)
        self.cmb_yuzde_birim = QComboBox()
        self.cmb_yuzde_birim.addItems(["%w/v", "%v/v"])
        lay.addRow("Çeşit:", self.cmb_yuzde_birim)
        self.ent_yuzde_deger = QLineEdit()
        self.ent_yuzde_deger.setPlaceholderText("Örn: 10")
        lay.addRow("Yüzde Değeri:", self.ent_yuzde_deger)
        self.spn_yuzde_hacim = QDoubleSpinBox()
        self.spn_yuzde_hacim.setRange(0.0, 100000.0)
        self.spn_yuzde_hacim.setDecimals(2)
        self.spn_yuzde_hacim.setValue(100.0)
        self.spn_yuzde_hacim.setSuffix(" mL")
        lay.addRow("Hacim:", self.spn_yuzde_hacim)
        btn = make_btn("Hesapla", "btn_primary")
        btn.clicked.connect(self._yuzde_hesapla)
        lay.addRow(btn)
        self.lbl_yuzde_sonuc = make_label("")
        self.lbl_yuzde_sonuc.setWordWrap(True)
        lay.addRow(self.lbl_yuzde_sonuc)
        self.tabs.addTab(w, "Yüzde Çözelti")
        self._yuzde_sonuc_ozet = ""

    def _yuzde_hesapla(self):
        self._yuzde_sonuc_ozet = ""
        try:
            deger = float(self.ent_yuzde_deger.text().strip().replace(",", "."))
        except ValueError:
            self.lbl_yuzde_sonuc.setText("⚠ Yüzde değeri boş veya sayısal değil.")
            return
        try:
            sonuc = cozelti_hazirlama_hesapla(
                deger,
                self.cmb_yuzde_birim.currentText(),
                self.spn_yuzde_hacim.value(),
            )
        except ValueError as e:
            self.lbl_yuzde_sonuc.setText(f"⚠ {e}")
            return
        self._yuzde_sonuc_ozet = sonuc["ozet"]
        self.lbl_yuzde_sonuc.setText(
            f"Sonuç: {sonuc['miktar']:g} {sonuc['sonuc_birimi']}\n{sonuc['ozet']}"
        )

    # ── Sekme 4: Master Mix ──────────────────────────────────────────────────
    def _build_mastermix(self):
        w = QWidget()
        lay = QVBoxLayout(w)
        ctr = QHBoxLayout()
        self.spn_mm_reaktan = QSpinBox(); self.spn_mm_reaktan.setRange(1, 50); self.spn_mm_reaktan.setValue(4)
        self.spn_mm_ornek = QSpinBox(); self.spn_mm_ornek.setRange(1, 1000); self.spn_mm_ornek.setValue(8)
        self.spn_mm_rxn = QDoubleSpinBox(); self.spn_mm_rxn.setRange(0.1, 1000.0); self.spn_mm_rxn.setDecimals(2)
        self.spn_mm_rxn.setValue(10.0); self.spn_mm_rxn.setSuffix(" µL")
        ctr.addWidget(make_label("Reaktan sayısı:")); ctr.addWidget(self.spn_mm_reaktan)
        ctr.addWidget(make_label("Örnek sayısı:")); ctr.addWidget(self.spn_mm_ornek)
        ctr.addWidget(make_label("1 Rxn hacmi:")); ctr.addWidget(self.spn_mm_rxn)
        ctr.addStretch()
        lay.addLayout(ctr)
        btn = make_btn("Tabloyu Güncelle", "btn_primary")
        btn.clicked.connect(self._mm_tablo_kur)
        lay.addWidget(btn)
        self.tbl_mm = QTableWidget(0, 5)
        self.tbl_mm.setHorizontalHeaderLabels(["Reaktan", "N", "%", "1 Rxn (µL)", "Toplam (µL)"])
        self.tbl_mm.horizontalHeader().setSectionResizeMode(0, QHeaderView.Stretch)
        self.tbl_mm.setAlternatingRowColors(True)
        lay.addWidget(self.tbl_mm)
        self.lbl_mm_sonuc = make_label("")
        self.lbl_mm_sonuc.setWordWrap(True)
        lay.addWidget(self.lbl_mm_sonuc)
        self.tabs.addTab(w, "Master Mix")
        self._mm_hesap_ici = False
        self.tbl_mm.itemChanged.connect(self._mm_item_changed)
        # Örnek/rxn hacmi değişince N, % ve toplamlar anında yeniden hesaplanır
        self.spn_mm_ornek.valueChanged.connect(lambda: self._mm_guncelle_guvenli())
        self.spn_mm_rxn.valueChanged.connect(lambda: self._mm_tablo_kur())
        self._mm_tablo_kur()

    def _mm_guncelle_guvenli(self):
        if self._mm_hesap_ici:
            return
        self._mm_hesap_ici = True
        try:
            self._mm_satirlari_hesapla()
        finally:
            self._mm_hesap_ici = False

    def _mm_n_total(self):
        # N = örnek sayısı + 1 (piperet payı / dead volume)
        return self.spn_mm_ornek.value() + 1

    def _mm_tablo_kur(self):
        n = self.spn_mm_reaktan.value()
        n_total = self._mm_n_total()
        rxn = self.spn_mm_rxn.value()
        pay = round(rxn / n, 4) if n else 0.0
        self._mm_hesap_ici = True
        try:
            eski = {}
            for i in range(self.tbl_mm.rowCount()):
                it_ad = self.tbl_mm.item(i, 0)
                it_ul = self.tbl_mm.item(i, 3)
                if it_ad is not None and it_ul is not None:
                    eski[i] = (it_ad.text(), it_ul.text())
            self.tbl_mm.setRowCount(n)
            for i in range(n):
                ad = eski.get(i, (f"Reaktan {i + 1}", ""))[0] or f"Reaktan {i + 1}"
                ul = eski.get(i, ("", ""))[1] or f"{pay:g}"
                self.tbl_mm.setItem(i, 0, QTableWidgetItem(ad))
                self.tbl_mm.setItem(i, 3, QTableWidgetItem(ul))
            self._mm_satirlari_hesapla()
        finally:
            self._mm_hesap_ici = False

    def _mm_item_changed(self, item):
        # Yalnızca "1 Rxn (µL)" sütunu düzenlenebilir; değişince %/Toplam yeniden hesaplanır
        if self._mm_hesap_ici:
            return
        if item.column() == 3:
            self._mm_hesap_ici = True
            try:
                self._mm_satirlari_hesapla()
            finally:
                self._mm_hesap_ici = False

    def _mm_satirlari_hesapla(self):
        n_total = self._mm_n_total()
        rxn = self.spn_mm_rxn.value()
        toplam_ul = 0.0
        for i in range(self.tbl_mm.rowCount()):
            it = self.tbl_mm.item(i, 3)
            try:
                ul = float((it.text() if it else "0").strip().replace(",", ".")) if it else 0.0
            except ValueError:
                ul = 0.0
            yuzde = (ul / rxn * 100.0) if rxn > 0 else 0.0
            t = round(ul * n_total, 4)
            toplam_ul += t
            self.tbl_mm.setItem(i, 1, QTableWidgetItem(str(n_total)))
            self.tbl_mm.setItem(i, 2, QTableWidgetItem(f"{yuzde:g}"))
            self.tbl_mm.setItem(i, 4, QTableWidgetItem(f"{t:g}"))
        self.lbl_mm_sonuc.setText(
            f"N = {n_total} (örnek + 1)  •  Toplam hacim: {round(toplam_ul, 3):g} µL"
        )

    # ── Markdown notu ────────────────────────────────────────────────────────
    def _markdown_uret(self):
        parcalar = ["# Çözelti Hesap Notu (LabMate)", ""]

        # Seyreltme
        c1, v1 = self.ent_c1.text().strip(), self.ent_v1.text().strip()
        c2, v2 = self.ent_c2.text().strip(), self.ent_v2.text().strip()
        if any((c1, v1, c2, v2)):
            birim = self.cmb_seyr_birim.currentText()
            parcalar += [
                "## Seyreltme (C1V1 = C2V2)",
                "",
                "| Alan | Değer |",
                "|------|-------|",
                f"| C1 | {c1 or '—'} {birim} |",
                f"| V1 | {v1 or '—'} |",
                f"| C2 | {c2 or '—'} {birim} |",
                f"| V2 | {v2 or '—'} |",
                "",
            ]

        # Molarite tartım
        td = self.ent_tartim_deger.text().strip()
        if td:
            tb = self.cmb_tartim_birim.currentText()
            th = self.spn_tartim_hacim.value()
            tmw = self.spn_tartim_mw.value()
            parcalar += [
                "## Molarite Tartım",
                "",
                "| Alan | Değer |",
                "|------|-------|",
                f"| Derişim | {td} {tb} |",
                f"| Hacim | {th:g} mL |",
                f"| MW | {tmw:g} g/mol |",
                f"| Sonuç | {self._tartim_sonuc_ozet or '—'} |",
                "",
            ]

        # Yüzde
        yd = self.ent_yuzde_deger.text().strip()
        if yd:
            yb = self.cmb_yuzde_birim.currentText()
            yh = self.spn_yuzde_hacim.value()
            parcalar += [
                "## Yüzde Çözelti",
                "",
                "| Alan | Değer |",
                "|------|-------|",
                f"| Çeşit | {yb} |",
                f"| Değer | {yd} |",
                f"| Hacim | {yh:g} mL |",
                f"| Sonuç | {self._yuzde_sonuc_ozet or '—'} |",
                "",
            ]

        # Master mix
        if self.tbl_mm.rowCount() > 0:
            parcalar += [
                "## Master Mix",
                "",
                f"Örnek sayısı: {self.spn_mm_ornek.value()}  •  "
                f"1 Rxn: {self.spn_mm_rxn.value():g} µL  •  "
                f"N = {self._mm_n_total()}",
                "",
                "| Reaktan | N | % | 1 Rxn (µL) | Toplam (µL) |",
                "|---------|---|---|------------|-------------|",
            ]
            for i in range(self.tbl_mm.rowCount()):
                def hucre(col):
                    it = self.tbl_mm.item(i, col)
                    return it.text() if it else ""
                parcalar.append(
                    f"| {hucre(0)} | {hucre(1)} | {hucre(2)} | {hucre(3)} | {hucre(4)} |"
                )
            parcalar.append("")

        return "\n".join(parcalar).rstrip() + "\n"

    def _markdown_kopyala(self):
        md = self._markdown_uret()
        QApplication.clipboard().setText(md)
        self.lbl_md_durum.setText("✓ Markdown notu panoya kopyalandı.")


class ProsedurDialog(BaseDialog):
    def __init__(self, proje, veri=None, idx=None, parent=None, kayitlar=None):
        super().__init__("Prosedür Editörü", parent)
        self.resize(680, 720)
        self.proje = proje
        self.veri = veri if isinstance(veri, dict) else None
        self.idx = idx
        self.rows = []
        self.steps = []
        self.kayitlar = kayitlar if kayitlar is not None else kok_env_kayitlari(parent)
        self.bagli_deney_id = (self.veri or {}).get("bagli_deney_id") or None
        self._header("Prosedür Editörü", "SOP kaydı oluştur veya düzenle")

        self.main_lay.addWidget(make_label("Prosedür Adı:"))
        self.ent_ad = QLineEdit()
        self.ent_ad.setPlaceholderText("Prosedür adı…")
        if self.veri:
            self.ent_ad.setText(str(self.veri.get("ad") or ""))
        self.main_lay.addWidget(self.ent_ad)
        self.main_lay.addWidget(make_sep())

        hdr = QHBoxLayout()
        hdr.addWidget(make_label("Malzeme Listesi:", bold=True))
        hdr.addStretch()
        b_s = make_btn("+ Satır Ekle", "btn_secondary")
        b_s.clicked.connect(lambda: self._add_row())
        hdr.addWidget(b_s)
        self.main_lay.addLayout(hdr)

        self.malz_scroll = QScrollArea()
        self.malz_scroll.setWidgetResizable(True)
        self.malz_scroll.setMaximumHeight(280)  # iki satır malzeme widget'ları (hacim+MW)
        self.malz_cont = QWidget()
        self.malz_lay = QVBoxLayout(self.malz_cont)
        self.malz_lay.setAlignment(Qt.AlignTop)
        self.malz_scroll.setWidget(self.malz_cont)
        self.main_lay.addWidget(self.malz_scroll)

        malzemeler = (self.veri or {}).get("malzemeler") or []
        if malzemeler:
            for m in malzemeler:
                self._add_row(m)
        else:
            self._add_row()

        self.main_lay.addWidget(make_sep())
        hdr2 = QHBoxLayout()
        hdr2.addWidget(make_label("Prosedür Adımları:", bold=True))
        hdr2.addStretch()
        b_a = make_btn("+ Adım Ekle", "btn_secondary")
        b_a.clicked.connect(lambda: self._add_step())
        hdr2.addWidget(b_a)
        b_w = make_btn("+ Bekleme Ekle", "btn_secondary")
        b_w.clicked.connect(lambda: self._add_wait())
        hdr2.addWidget(b_w)
        self.main_lay.addLayout(hdr2)

        self.adim_scroll = QScrollArea()
        self.adim_scroll.setWidgetResizable(True)
        self.adim_cont = QWidget()
        self.adim_lay = QVBoxLayout(self.adim_cont)
        self.adim_lay.setAlignment(Qt.AlignTop)
        self.adim_scroll.setWidget(self.adim_cont)
        self.main_lay.addWidget(self.adim_scroll)

        adimlar = (self.veri or {}).get("adimlar")
        if adimlar:
            for a in adimlar:
                if isinstance(a, str):
                    self._add_step({"type": "step", "text": a})
                elif isinstance(a, dict) and a.get("type") == "wait":
                    self._add_wait(a)
                elif isinstance(a, dict):
                    self._add_step(a)
        elif (self.veri or {}).get("icerik"):
            for p_adim in str(self.veri.get("icerik") or "").split("\n"):
                if p_adim.strip():
                    self._add_step({"type": "step", "text": p_adim.strip()})
            if not str(self.veri.get("icerik") or "").strip():
                self._add_step()
        else:
            self._add_step()

        self._btn_row("KAYDET")

    def _add_row(self, data=None):
        wdg = malzeme_widget_yap(
            data or {}, self.kayitlar, MALZEME_BIRIMLERI, sil=True, cozelti=True,
        )
        if wdg["btn"] is not None:
            wdg["btn"].clicked.connect(lambda: self._del_row(wdg["w"]))
        self.malz_lay.addWidget(wdg["w"])
        self.rows.append(wdg)

    def _del_row(self, w):
        self.rows = [r for r in self.rows if r["w"] is not w]
        w.deleteLater()

    def _step_malzeme_widget(self, data=None):
        return malzeme_widget_yap(
            data or {}, self.kayitlar, MALZEME_BIRIMLERI, sil=False, cozelti=True,
        )

    def _add_step(self, data=None):
        if isinstance(data, str):
            data = {"type": "step", "text": data}
        data = data if isinstance(data, dict) else {}
        idx_label = make_label(f"{len(self.steps) + 1}.", bold=True)
        te = QTextEdit()
        te.setFixedHeight(52)
        te.setPlaceholderText("Adım detayını giriniz...")
        te.setText(str(data.get("text") or ""))
        ent_aciklama = QLineEdit()
        ent_aciklama.setPlaceholderText("Açıklama (opsiyonel)...")
        ent_aciklama.setText(str(data.get("aciklama") or ""))
        malz = data.get("malzeme") if isinstance(data.get("malzeme"), dict) else None
        mw = self._step_malzeme_widget(malz)

        col = QVBoxLayout()
        col.addWidget(te)
        col.addWidget(ent_aciklama)
        mrow = QHBoxLayout()
        mrow.addWidget(make_label("Malzeme", bold=False, size=11, color="#6b7394"))
        mrow.addWidget(mw["w"], 1)
        col.addLayout(mrow)

        bd = make_btn("X", "btn_icon")
        bd.setFixedSize(28, 28)
        row = QHBoxLayout()
        row.addWidget(idx_label)
        row.addLayout(col, 1)
        row.addWidget(bd)
        w = QWidget()
        w.setLayout(row)
        self.adim_lay.addWidget(w)
        step_dict = {
            "type": "step",
            "idx_lbl": idx_label,
            "text": te,
            "aciklama": ent_aciklama,
            "malzeme_w": mw,
            "w": w,
        }
        self.steps.append(step_dict)
        bd.clicked.connect(lambda: self._del_step(w))

    def _add_wait(self, data=None):
        data = data if isinstance(data, dict) else {}
        idx_label = make_label(f"{len(self.steps) + 1}.", bold=True)
        ent_dur = QLineEdit()
        ent_dur.setPlaceholderText("Süre")
        ent_dur.setFixedWidth(80)
        if data.get("duration") is not None and data.get("duration") != "":
            ent_dur.setText(str(data.get("duration")))
        cmb_unit = QComboBox()
        cmb_unit.addItems(list(BEKLEME_BIRIMLERI))
        cmb_unit.setFixedWidth(80)
        unit = str(data.get("unit") or "dk")
        if cmb_unit.findText(unit) < 0:
            cmb_unit.addItem(unit)
        cmb_unit.setCurrentText(unit)

        box = QHBoxLayout()
        box.addWidget(make_label("Bekleme:", bold=True, size=12, color="#facc15"))
        box.addWidget(ent_dur)
        box.addWidget(cmb_unit)
        box.addStretch()

        bd = make_btn("X", "btn_icon")
        bd.setFixedSize(28, 28)
        row = QHBoxLayout()
        row.addWidget(idx_label)
        row.addLayout(box, 1)
        row.addWidget(bd)
        w = QWidget()
        w.setLayout(row)
        w.setStyleSheet("background: rgba(250,204,21,0.05); border: 1px solid rgba(250,204,21,0.3); border-radius: 6px; padding: 4px;")
        self.adim_lay.addWidget(w)
        step_dict = {
            "type": "wait",
            "idx_lbl": idx_label,
            "duration": ent_dur,
            "unit": cmb_unit,
            "w": w,
        }
        self.steps.append(step_dict)
        bd.clicked.connect(lambda: self._del_step(w))
        adim_numarala(self.steps)

    def _del_step(self, w):
        self.steps = [s for s in self.steps if s["w"] is not w]
        w.deleteLater()
        adim_numarala(self.steps)

    def get_data(self):
        malz = []
        for r in self.rows:
            veri = malzeme_veri_al(r)
            if not veri["name"]:
                continue
            malz.append(veri)
        adimlar = []
        for s in self.steps:
            if s.get("type") == "wait":
                duration = s["duration"].text().strip()
                if not duration:
                    continue
                adimlar.append({
                    "type": "wait",
                    "duration": duration,
                    "unit": s["unit"].currentText(),
                })
            else:
                text = s["text"].toPlainText().strip()
                if not text:
                    continue
                step = {"type": "step", "text": text}
                aciklama = s["aciklama"].text().strip() if s.get("aciklama") is not None else ""
                if aciklama:
                    step["aciklama"] = aciklama
                mw = s.get("malzeme_w")
                if mw is not None:
                    m_veri = malzeme_veri_al(mw)
                    if m_veri["name"]:
                        step["malzeme"] = m_veri
                adimlar.append(step)
        data = {
            "ad": self.ent_ad.text().strip(),
            "malzemeler": malz,
            "adimlar": adimlar,
            "icerik": pros_icerik_uret(adimlar),
            "son_guncelleme": str(datetime.date.today()),
        }
        if self.bagli_deney_id is not None:
            data["bagli_deney_id"] = self.bagli_deney_id
        elif self.veri and "bagli_deney_id" in self.veri:
            data["bagli_deney_id"] = self.veri.get("bagli_deney_id")
        return data


# ══════════════════════════════════════════════════════════════════════════════
#  QR PROSEDÜR PAYLAŞIMI — payload dönüştürücüler + dialoglar
# ══════════════════════════════════════════════════════════════════════════════
_BEKLEME_SN_CARPAN = {"sn": 1, "dk": 60, "saat": 3600, "gün": 86400}


def _bekleme_saniye(duration, unit):
    """Bekleme adımındaki süre+birim çiftini saniyeye çevirir."""
    try:
        d = float(str(duration or 0).strip().replace(",", "."))
    except ValueError:
        d = 0.0
    return int(round(d * _BEKLEME_SN_CARPAN.get(str(unit or "dk").strip().lower(), 60)))


def prosedur_qr_payload(prosedur):
    """Masaüstü prosedür dict'ini encode_procedure_qr_uri'nin beklediği şemaya çevirir.

    Malzeme: {name→ad, amount→miktar, derisim_birimi, hazirlama_hacmi_ml, mol_agirligi}
    Adım: masaüstü adimlar listesinden protocol_steps (WAIT için duration_seconds);
    prosedürde hazır protocol_steps varsa onu kullanır.
    """
    prosedur = prosedur if isinstance(prosedur, dict) else {}
    adimlar = prosedur.get("adimlar")
    psteps = prosedur.get("protocol_steps")
    if not isinstance(psteps, list) or not psteps:
        psteps = []
        if isinstance(adimlar, list):
            for i, a in enumerate(adimlar):
                if isinstance(a, str):
                    psteps.append({"stepOrder": i + 1, "type": "ACTION", "action": a})
                elif isinstance(a, dict):
                    atype = str(a.get("type") or "step").lower()
                    if atype == "wait":
                        psteps.append({
                            "stepOrder": i + 1,
                            "type": "WAIT",
                            "durationSeconds": _bekleme_saniye(a.get("duration"), a.get("unit")),
                            "notes": a.get("aciklama") or a.get("description") or "",
                        })
                    elif atype in ("substance", "add_substance"):
                        m = a.get("malzeme") if isinstance(a.get("malzeme"), dict) else {}
                        psteps.append({
                            "stepOrder": i + 1,
                            "type": "ADD_SUBSTANCE",
                            "action": a.get("substance_name") or m.get("name") or "",
                            "notes": a.get("aciklama") or "",
                        })
                    else:
                        psteps.append({
                            "stepOrder": i + 1,
                            "type": "ACTION",
                            "action": a.get("text") or a.get("action") or "",
                            "notes": a.get("aciklama") or a.get("description") or "",
                            "temperature": a.get("temperature"),
                        })
    malz = []
    for m in (prosedur.get("malzemeler") or []):
        if not isinstance(m, dict):
            continue
        malz.append({
            "ad": m.get("ad") or m.get("name") or "",
            "miktar": m.get("miktar") if m.get("miktar") is not None else m.get("amount"),
            "derisim_birimi": m.get("derisim_birimi"),
            "hazirlama_hacmi_ml": m.get("hazirlama_hacmi_ml"),
            "mol_agirligi": m.get("mol_agirligi"),
        })
    adim_text = prosedur.get("icerik")
    if not isinstance(adim_text, str) or not adim_text.strip():
        adim_text = pros_icerik_uret(adimlar if isinstance(adimlar, list) else [])
    return {
        "ad": prosedur.get("ad") or "Prosedür",
        "adimlar": adim_text,
        "malzemeler": malz,
        "protocol_steps": psteps,
    }


def qr_payload_desktop_cevir(decoded):
    """decode_procedure_qr_uri çıktısını masaüstü prosedür şemasına reverse-map eder."""
    malz = []
    for m in (decoded.get("malzemeler") or []):
        if not isinstance(m, dict):
            continue
        malz.append({
            "name": m.get("ad") or "",
            "amount": m.get("miktar") if m.get("miktar") is not None else "",
            "unit": "",
            "env_id": "",
            "derisim_birimi": m.get("derisim_birimi"),
            "hazirlama_hacmi_ml": m.get("hazirlama_hacmi_ml"),
            "mol_agirligi": m.get("mol_agirligi"),
        })
    adimlar = []
    psteps_out = []
    for i, s in enumerate(decoded.get("protocol_steps") or []):
        if not isinstance(s, dict):
            continue
        stype = str(s.get("type") or "ACTION").upper()
        sure = s.get("duration_seconds")
        if sure is None:
            sure = s.get("durationSeconds")
        notes = s.get("notes") or s.get("description") or ""
        action = s.get("action") or s.get("text") or ""
        psteps_out.append({
            "stepOrder": s.get("stepOrder") or i + 1,
            "type": stype,
            "action": action,
            "duration_seconds": sure,
            "temperature": s.get("temperature"),
            "notes": notes,
        })
        if stype == "WAIT":
            try:
                sec = float(sure or 0)
            except (TypeError, ValueError):
                sec = 0.0
            if sec >= 60:
                adimlar.append({"type": "wait", "duration": str(round(sec / 60)), "unit": "dk", "aciklama": notes})
            else:
                adimlar.append({"type": "wait", "duration": str(int(sec)), "unit": "sn", "aciklama": notes})
        elif stype == "MEASUREMENT":
            adimlar.append({"type": "measurement", "description": notes or action})
        elif stype == "ADD_SUBSTANCE":
            adimlar.append({
                "type": "substance", "substance_name": action,
                "aciklama": notes, "malzeme": {"name": action},
            })
        else:
            adimlar.append({"type": "step", "text": action, "aciklama": notes})
    return {
        "ad": decoded.get("ad") or "İçe Aktarılan Prosedür",
        "adimlar": adimlar,
        "malzemeler": malz,
        "protocol_steps": psteps_out,
        "icerik": pros_icerik_uret(adimlar),
        "son_guncelleme": str(datetime.date.today()),
    }


def qr_pixmap_uret(uri, boyut=240):
    """labmate:// URI'sinden QR pixmap üretir (qrcode + PIL → PNG → QPixmap).

    qrcode/PIL yoksa veya veri kapasiteyi aşarsa None döner; çağırıcı yalnızca
    URI metni gösterip panoya kopyalama yoluna düşer.
    """
    try:
        import io as _io
        import qrcode as _qrcode
        qr = _qrcode.QRCode(error_correction=_qrcode.constants.ERROR_CORRECT_M, box_size=8, border=2)
        qr.add_data(uri)
        qr.make(fit=True)
        img = qr.make_image(fill_color="black", back_color="white")
        buf = _io.BytesIO()
        img.save(buf, "PNG")
        pm = QPixmap()
        pm.loadFromData(buf.getvalue(), "PNG")
        if pm.isNull():
            return None
        return pm.scaled(boyut, boyut, Qt.KeepAspectRatio, Qt.SmoothTransformation)
    except Exception:
        return None


class ProsedurQrPaylasDialog(BaseDialog):
    """Prosedürü sunucu gerekmeden QR (labmate:// URI) ile paylaş."""

    def __init__(self, prosedur, parent=None):
        super().__init__("QR ile Paylaş", parent)
        self.resize(460, 560)
        payload = prosedur_qr_payload(prosedur)
        self.uri = encode_procedure_qr_uri(payload)
        self._header("Prosedür QR Paylaşımı", "Sunucu gerekmez — QR'ı okutarak içe aktarın")
        self.main_lay.addWidget(make_label(str(payload.get("ad") or ""), bold=True, size=14))
        malz_n = len(payload.get("malzemeler") or [])
        adim_n = len(payload.get("protocol_steps") or [])
        self.main_lay.addWidget(make_label(f"{malz_n} malzeme, {adim_n} adım"))
        qr_lbl = QLabel()
        qr_lbl.setAlignment(Qt.AlignCenter)
        pm = qr_pixmap_uret(self.uri)
        if pm is not None:
            qr_lbl.setPixmap(pm)
        else:
            qr_lbl.setText("QR görseli üretilemedi — URI metnini kopyalayın.")
        self.main_lay.addWidget(qr_lbl)
        self.ent_uri = QTextEdit()
        self.ent_uri.setReadOnly(True)
        self.ent_uri.setPlainText(self.uri)
        self.ent_uri.setMaximumHeight(72)
        self.main_lay.addWidget(self.ent_uri)
        self.main_lay.addWidget(make_label(
            "Sunucu gerekmez — labmate:// şeması ile doğrudan paylaşılır.",
            size=11, color="#6b7394",
        ))
        row = QHBoxLayout()
        row.addStretch()
        b_kopya = make_btn("Panoya Kopyala", "btn_secondary")
        b_kopya.clicked.connect(self._kopyala)
        b_kapat = make_btn("Kapat", "btn_primary")
        b_kapat.clicked.connect(self.accept)
        row.addWidget(b_kopya)
        row.addWidget(b_kapat)
        self.main_lay.addLayout(row)

    def _kopyala(self):
        QApplication.clipboard().setText(self.uri)


class ProsedurQrIcerAktarDialog(BaseDialog):
    """labmate:// QR URI'sini çözüp masaüstü şemasına reverse-map eden içe aktarım dialogu."""

    def __init__(self, parent=None):
        super().__init__("QR İçe Aktar", parent)
        self.resize(520, 460)
        self.sonuc = None
        self._header("Prosedür QR İçe Aktar", "labmate:// URI'sini yapıştırın ve çözümleyin")
        self.txt_uri = QTextEdit()
        self.txt_uri.setPlaceholderText("labmate://procedure-import?v=1&d=...")
        self.txt_uri.setFixedHeight(100)
        self.main_lay.addWidget(self.txt_uri)
        row = QHBoxLayout()
        row.addStretch()
        b_coz = make_btn("Çöz ve İçe Aktar", "btn_primary")
        b_coz.clicked.connect(self._coz)
        row.addWidget(b_coz)
        self.main_lay.addLayout(row)
        self.lbl_onizleme = make_label("Henüz çözümleme yapılmadı.")
        self.lbl_onizleme.setWordWrap(True)
        self.main_lay.addWidget(self.lbl_onizleme)
        self.main_lay.addStretch()
        b_row = QHBoxLayout()
        b_row.addStretch()
        c = make_btn("İptal", "btn_secondary")
        c.clicked.connect(self.reject)
        o = make_btn("Hedef Listeye Ekle", "btn_primary")
        o.clicked.connect(self._ekle)
        b_row.addWidget(c)
        b_row.addWidget(o)
        self.main_lay.addLayout(b_row)

    def _coz(self):
        decoded = decode_procedure_qr_uri(self.txt_uri.toPlainText())
        if not decoded:
            self.sonuc = None
            ModernMessageBox.warning(self, "Hata", "URI çözülemedi. Geçerli bir labmate:// QR verisi girin.")
            return
        self.sonuc = qr_payload_desktop_cevir(decoded)
        malz_n = len(self.sonuc.get("malzemeler") or [])
        adim_n = len(self.sonuc.get("adimlar") or [])
        self.lbl_onizleme.setText(
            f"Önizleme — {self.sonuc.get('ad', '')}\n{malz_n} malzeme, {adim_n} adım"
        )

    def _ekle(self):
        if not isinstance(self.sonuc, dict):
            ModernMessageBox.warning(self, "Uyarı", "Önce 'Çöz ve İçe Aktar' ile URI'yi çözümleyin.")
            return
        self.accept()

    def get_data(self):
        return self.sonuc


class YardimDialog(BaseDialog):
    ICERIK = {
        "1. Genel Bakış":         "LabMate, laboratuvar araştırmacıları için geliştirilmiş çok amaçlı bir veri yönetim platformudur.\n\n• Yeni Proje: Sol paneldeki ＋ Yeni Proje butonuyla başlık girin.\n• Drive Sync: Ayarlar'dan Google Drive bağlantısı kurabilirsiniz.",
        "2. To-Do Yönetimi":      "• Görev Ekle: Her projenin kendi yapılacaklar listesi vardır.\n• Dinamik Seçenekler: Bitiş tarihi ve Kişi atamalarını isteğe bağlı açabilirsiniz.\n• Hatırlatıcılar: 10 dakika, 1 gün, 1 hafta veya 1 ay öncesine çoklu PC bildirimleri kurabilirsiniz.\n• Tamamlama: Çift tıklayın — kim tamamladı sorusu sorulur.",
        "3. Lab Defteri & Ses":   "• Manuel Not: Metin kutusundan girin.\n• Sesli Not: Faster-Whisper AI ile sesi yazıya çevirir.\n• Arka Plan: Kaydı bitirip pencereyi kapatın, AI arka planda çalışır.\n• Bağlam: Prosedür malzemeleri AI sözlüğüne öğretilir.",
        "4. Prosedürler (SOP)":   "• Malzeme Listesi: Miktar + birim (mL, mg, µg) girin.\n• Adımlar: Metin kutusuna detaylı işleyin.\n• Malzemeler sesli nota otomatik öğretilir.",
        "5. Dosyalar & Tablolar": "• Klasör hiyerarşisi oluşturun.\n• Bilgisayarınızdaki dosyaları referanslayın.\n• Tablo Oluşturucu: CSV olarak kaydeder.\n• Projeye SAĞ TIKLA → Projeyi Sil.",
        "6. Ayarlar & Senkron":   f"• Tema: Karanlık / Aydınlık arası geçiş.\n• Google Drive OAuth2 ile güvenli bağlantı.\n• Versiyon: {APP_VERSION}  |  Geliştirici: {DEV_NAME}",
    }

    def __init__(self, parent=None):
        super().__init__("Kullanım Kılavuzu", parent); self.resize(820, 500)
        sp = QSplitter(Qt.Horizontal); self.main_lay.addWidget(sp, 1)
        left = QWidget(); ll = QVBoxLayout(left); ll.setContentsMargins(0,0,0,0)
        self.search = QLineEdit(); self.search.setPlaceholderText("Ara..."); self.search.textChanged.connect(self._filter)
        ll.addWidget(self.search); self.listw = QListWidget()
        for k in self.ICERIK: self.listw.addItem(k)
        self.listw.currentTextChanged.connect(self._show)
        ll.addWidget(self.listw); sp.addWidget(left)
        right = QWidget(); rl = QVBoxLayout(right); rl.setContentsMargins(0,0,0,0)
        self.txt = QTextEdit(); self.txt.setReadOnly(True); rl.addWidget(self.txt)
        sp.addWidget(right); sp.setSizes([240, 580])

    def _filter(self, q):
        self.listw.clear()
        for k in self.ICERIK:
            if esnek_eslesir_mi(q, k): self.listw.addItem(k)

    def _show(self, key):
        if key in self.ICERIK:
            t = _CURRENT_THEME
            self.txt.setHtml(f"<h3 style='color:{t['accent']}'>{key}</h3>"
                             f"<p style='color:{t['text']};line-height:1.7'>"
                             f"{self.ICERIK[key].replace(chr(10),'<br>')}</p>")
