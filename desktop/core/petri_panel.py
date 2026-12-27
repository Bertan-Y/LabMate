# -*- coding: utf-8 -*-
"""LabMate Desktop — Petri Kabı Yönetim Paneli ve Dialogları.

Android `PetriSetupViewer.kt` ile tam özellik paritesine sahip masaüstü
arayüzüdür. `core/petri_logic.py` ve `core/lab_widgets.py` (`PetriDishWidget`)
üzerine kuruludur.
"""
from __future__ import annotations

import copy
import datetime
from typing import Any, Callable

from PyQt5.QtCore import Qt, QTimer
from PyQt5.QtWidgets import (
    QCheckBox,
    QComboBox,
    QDoubleSpinBox,
    QFormLayout,
    QFrame,
    QHBoxLayout,
    QHeaderView,
    QLabel,
    QLineEdit,
    QProgressBar,
    QScrollArea,
    QSlider,
    QSpinBox,
    QTabWidget,
    QTreeWidget,
    QTreeWidgetItem,
    QVBoxLayout,
    QWidget,
)

from core import theme as _theme
from core.dialogs_common import BaseDialog, ModernMessageBox
from core.lab_widgets import PetriDishWidget
from core.petri_logic import (
    INOCULATION_TYPES,
    STANDART_DISK_CAP_MM,
    hazirla_petri_pasaj,
    hesapla_petri_inkubasyon_durumu,
    inoculation_title,
    olustur_petri_cryo_sample,
    sonraki_petri_kodu,
    status_title,
    yeni_disk_dict,
    yeni_kuyucuk_dict,
    yeni_petri_dict,
    yorumla_zon,
)
from core.ui_kit import SmoothScrollHelper, make_btn, make_label


BESIYERI_SECENEKLERI: tuple[str, ...] = (
    "Kanlı Agar",
    "Çikolata Agar",
    "MacConkey",
    "EMB",
    "LB Agar",
    "Mueller-Hinton",
    "Sabouraud",
)

KOSUL_SECENEKLERI: tuple[str, ...] = (
    "Aerobik",
    "Anaerobik",
    "Mikroaerofilik",
    "CO2",
)

ANTIBIYOTIK_ONAYARLAR: tuple[tuple[str, str, str], ...] = (
    ("AMP", "Ampisilin", "10 µg"),
    ("CIP", "Siprofloksasin", "5 µg"),
    ("VAN", "Vankomisin", "30 µg"),
    ("GEN", "Gentamisin", "10 µg"),
    ("CRO", "Seftriakson", "30 µg"),
    ("MEM", "Meropenem", "10 µg"),
    ("OXA", "Oksasilin", "1 µg"),
    ("TET", "Tetrasiklin", "30 µg"),
)


def _durum_renk_anahtari(status: str) -> str:
    return {
        "PREPARED": "text2",
        "INCUBATING": "accent",
        "PAUSED": "warn",
        "COMPLETED": "success",
        "SUBCULTURED": "accent",
        "CRYO_ARCHIVED": "accent",
        "CONTAMINATED": "danger",
    }.get(status, "text2")


def _defter_kaydi_ekle(
    deney: dict[str, Any],
    icerik: str,
    yazar: str = "LabMate",
) -> None:
    """Deney defterine standart formatlı otomatik kayıt ekler."""
    if not icerik:
        return
    tarih = datetime.datetime.now().strftime("%Y-%m-%d %H:%M")
    deney.setdefault("defter", []).append(
        {
            "tarih": tarih,
            "kimler": yazar,
            "icerik": icerik,
        }
    )


def _sonraki_eleman_kodu(mevcut_kodlar: list[str], on_ek: str) -> str:
    sayilar: list[int] = []
    kullanilan = set(mevcut_kodlar)
    for k in mevcut_kodlar:
        s = str(k).strip()
        if s.startswith(on_ek) and s[len(on_ek) :].isdigit():
            sayilar.append(int(s[len(on_ek) :]))
    aday = (max(sayilar) if sayilar else 0) + 1
    while f"{on_ek}{aday}" in kullanilan:
        aday += 1
    return f"{on_ek}{aday}"


# ---------------------------------------------------------------------------
# Dialog 1: PetriDuzenleDialog
# ---------------------------------------------------------------------------


class PetriDuzenleDialog(BaseDialog):
    """Petri oluşturma ve düzenleme dialogu."""

    def __init__(
        self,
        petri: dict[str, Any] | None = None,
        proje: dict[str, Any] | None = None,
        varsayilan_kod: str = "P1",
        parent: QWidget | None = None,
    ):
        baslik = "Petri Düzenle" if petri is not None else "Yeni Petri Ekle"
        super().__init__(baslik, parent)
        self.resize(480, 560)
        self._mevcut = copy.deepcopy(petri) if petri is not None else None
        self._proje = proje or {}

        self._header(baslik, "90 mm standart petri kabı ekim ve inkübasyon parametreleri")

        form = QFormLayout()
        form.setSpacing(10)

        self.ent_kod = QLineEdit(
            str((petri or {}).get("code") or varsayilan_kod)
        )
        form.addRow("Petri Kodu*:", self.ent_kod)

        self.ent_etiket = QLineEdit(str((petri or {}).get("label") or ""))
        self.ent_etiket.setPlaceholderText("Örn: Hasta İzolatı #3 / Kontrol")
        form.addRow("Etiket:", self.ent_etiket)

        self.cmb_ekim = QComboBox()
        for tip in INOCULATION_TYPES:
            self.cmb_ekim.addItem(inoculation_title(tip), tip)
        secili_tip = str((petri or {}).get("inoculation_type") or "STREAK")
        idx_tip = self.cmb_ekim.findData(secili_tip)
        if idx_tip >= 0:
            self.cmb_ekim.setCurrentIndex(idx_tip)
        form.addRow("Ekim Tipi:", self.cmb_ekim)

        self.cmb_besiyeri = QComboBox()
        self.cmb_besiyeri.setEditable(True)
        self.cmb_besiyeri.addItem("")
        for b in BESIYERI_SECENEKLERI:
            self.cmb_besiyeri.addItem(b)
        mevcut_besiyeri = str((petri or {}).get("media_name") or "")
        if mevcut_besiyeri:
            self.cmb_besiyeri.setCurrentText(mevcut_besiyeri)
        form.addRow("Besiyeri:", self.cmb_besiyeri)

        self.spn_sicaklik = QDoubleSpinBox()
        self.spn_sicaklik.setRange(-20.0, 120.0)
        self.spn_sicaklik.setDecimals(1)
        self.spn_sicaklik.setSuffix(" °C")
        raw_temp = (petri or {}).get("incubation_temp_c")
        self.spn_sicaklik.setValue(float(raw_temp) if raw_temp is not None else 37.0)
        form.addRow("Sıcaklık:", self.spn_sicaklik)

        self.cmb_kosul = QComboBox()
        self.cmb_kosul.setEditable(True)
        for k in KOSUL_SECENEKLERI:
            self.cmb_kosul.addItem(k)
        self.cmb_kosul.setCurrentText(
            str((petri or {}).get("incubation_condition") or "Aerobik")
        )
        form.addRow("Koşul:", self.cmb_kosul)

        self.spn_hedef_saat = QSpinBox()
        self.spn_hedef_saat.setRange(0, 2400)
        self.spn_hedef_saat.setSuffix(" sa")
        raw_saat = (petri or {}).get("target_duration_hours")
        self.spn_hedef_saat.setValue(int(raw_saat) if raw_saat is not None else 24)
        form.addRow("Hedef Süre:", self.spn_hedef_saat)

        self.cmb_ornek = QComboBox()
        self.cmb_ornek.addItem("— Örnek Bağlı Değil —", None)
        for orn in self._proje.get("ornekler", []) or []:
            oid = orn.get("id")
            oad = orn.get("sample_code") or orn.get("ad") or orn.get("description") or oid
            self.cmb_ornek.addItem(str(oad), oid)
        secili_ornek = (petri or {}).get("sample_id")
        if secili_ornek is not None:
            idx_orn = self.cmb_ornek.findData(secili_ornek)
            if idx_orn >= 0:
                self.cmb_ornek.setCurrentIndex(idx_orn)
        form.addRow("Bağlı Örnek:", self.cmb_ornek)

        self.spn_koloni = QSpinBox()
        self.spn_koloni.setRange(-1, 100000)
        self.spn_koloni.setSpecialValueText("Belirtilmedi")
        raw_koloni = (petri or {}).get("colony_count")
        self.spn_koloni.setValue(int(raw_koloni) if raw_koloni is not None else -1)
        form.addRow("Koloni Sayısı:", self.spn_koloni)

        self.spn_delme = QSpinBox()
        self.spn_delme.setRange(1, 50)
        raw_delme = (petri or {}).get("stab_count")
        self.spn_delme.setValue(int(raw_delme) if raw_delme is not None else 1)
        form.addRow("Delme (Stab) Sayısı:", self.spn_delme)

        self.main_lay.addLayout(form)
        self._btn_row("Kaydet")

    def get_data(self) -> dict[str, Any]:
        kod = self.ent_kod.text().strip() or "P1"
        etiket = self.ent_etiket.text().strip()
        ekim = str(self.cmb_ekim.currentData() or "STREAK")
        besiyeri = self.cmb_besiyeri.currentText().strip()
        sicaklik = float(self.spn_sicaklik.value())
        kosul = self.cmb_kosul.currentText().strip() or "Aerobik"
        hedef_saat = int(self.spn_hedef_saat.value())
        sample_id = self.cmb_ornek.currentData()
        sample_name = (
            self.cmb_ornek.currentText().strip() if sample_id is not None else ""
        )
        koloni_val = self.spn_koloni.value()
        koloni = None if koloni_val < 0 else int(koloni_val)
        delme = int(self.spn_delme.value())

        if self._mevcut is not None:
            sonuc = copy.deepcopy(self._mevcut)
            sonuc.update(
                {
                    "code": kod,
                    "label": etiket,
                    "inoculation_type": ekim,
                    "media_name": besiyeri,
                    "incubation_temp_c": sicaklik,
                    "incubation_condition": kosul,
                    "target_duration_hours": hedef_saat,
                    "sample_id": sample_id,
                    "sample_name": sample_name,
                    "colony_count": koloni,
                    "stab_count": delme,
                }
            )
            return sonuc

        return yeni_petri_dict(
            code=kod,
            label=etiket,
            inoculation_type=ekim,
            sample_id=sample_id,
            sample_name=sample_name,
            media_name=besiyeri,
            incubation_temp_c=sicaklik,
            incubation_condition=kosul,
            target_duration_hours=hedef_saat,
            colony_count=koloni,
            stab_count=delme,
        )


# ---------------------------------------------------------------------------
# Dialog 2: HizliZonGirisDialog
# ---------------------------------------------------------------------------


class HizliZonGirisDialog(BaseDialog):
    """Tıklanan antibiyotik diski veya agar kuyucuğu için hızlı zon giriş dialogu."""

    def __init__(
        self,
        petri: dict[str, Any],
        element: dict[str, Any],
        parent: QWidget | None = None,
    ):
        kod = str(element.get("code") or "")
        is_well = bool(element.get("is_well"))
        tur_etiket = "Agar Kuyucuğu" if is_well else "Antibiyotik Diski"
        super().__init__(f"{tur_etiket} — {kod}", parent)
        self.resize(420, 360)
        self._is_well = is_well
        self._hedef = self._eleman_bul(petri, element)

        ad_bilgi = (
            str(self._hedef.get("substance_name") or "")
            if is_well
            else str(self._hedef.get("antibiotic_name") or "")
        )
        alt_baslik = f"{petri.get('code', '')} · {kod}" + (
            f" ({ad_bilgi})" if ad_bilgi else ""
        )
        self._header(f"{tur_etiket} Ölçümü", alt_baslik)

        form = QFormLayout()
        form.setSpacing(10)

        self.spn_zon = QDoubleSpinBox()
        self.spn_zon.setRange(0.0, 90.0)
        self.spn_zon.setDecimals(1)
        self.spn_zon.setSuffix(" mm")
        self.spn_zon.setSpecialValueText("Ölçülmedi")
        mevcut_zon = self._hedef.get("zone_diameter_mm")
        self.spn_zon.setValue(float(mevcut_zon) if mevcut_zon is not None else 0.0)
        form.addRow("Zon Çapı (mm):", self.spn_zon)

        if is_well:
            self.cmb_ureme = QComboBox()
            self.cmb_ureme.addItem("Belirtilmedi", None)
            self.cmb_ureme.addItem("Evet (Üreme Gözlendi)", True)
            self.cmb_ureme.addItem("Hayır (Üreme Yok / İnhibe)", False)
            raw_ureme = self._hedef.get("growth_observed")
            idx_u = self.cmb_ureme.findData(raw_ureme)
            if idx_u >= 0:
                self.cmb_ureme.setCurrentIndex(idx_u)
            form.addRow("Üreme Durumu:", self.cmb_ureme)
            self.cmb_yorum = None
        else:
            self.cmb_yorum = QComboBox()
            self.cmb_yorum.addItem("Otomatik (S / I / R)", "")
            self.cmb_yorum.addItem("S — Duyarlı (Susceptible)", "S")
            self.cmb_yorum.addItem("I — Orta Duyarlı (Intermediate)", "I")
            self.cmb_yorum.addItem("R — Dirençli (Resistant)", "R")
            raw_yorum = str(self._hedef.get("interpretation") or "")
            idx_y = self.cmb_yorum.findData(raw_yorum)
            if idx_y >= 0:
                self.cmb_yorum.setCurrentIndex(idx_y)
            form.addRow("Yorum (S/I/R):", self.cmb_yorum)
            self.cmb_ureme = None

        self.ent_not = QLineEdit(str(self._hedef.get("notes") or ""))
        self.ent_not.setPlaceholderText("Zon sınır notu, çift zon vb.")
        form.addRow("Notlar:", self.ent_not)

        self.chk_defter = QCheckBox("Deney Defterine Kaydet")
        self.chk_defter.setChecked(not bool(self._hedef.get("logged_to_notebook")))
        form.addRow("", self.chk_defter)

        self.main_lay.addLayout(form)
        self._btn_row("Ölçümü Kaydet")

    @staticmethod
    def _eleman_bul(petri: dict[str, Any], element: dict[str, Any]) -> dict[str, Any]:
        hedef_id = element.get("id")
        hedef_kod = element.get("code")
        liste = (
            petri.get("agar_wells", [])
            if element.get("is_well")
            else petri.get("antibiotic_discs", [])
        )
        for item in liste:
            if hedef_id and item.get("id") == hedef_id:
                return item
            kod_alan = "well_code" if element.get("is_well") else "disc_code"
            if hedef_kod and item.get(kod_alan) == hedef_kod:
                return item
        return dict(element)

    def get_result(self) -> dict[str, Any]:
        zon_val = float(self.spn_zon.value())
        zone_mm = None if zon_val <= 0.0 else zon_val
        sonuc: dict[str, Any] = {
            "zone_diameter_mm": zone_mm,
            "notes": self.ent_not.text().strip(),
            "log_to_notebook": self.chk_defter.isChecked(),
        }
        if self._is_well and self.cmb_ureme is not None:
            sonuc["growth_observed"] = self.cmb_ureme.currentData()
        elif self.cmb_yorum is not None:
            manuel = str(self.cmb_yorum.currentData() or "")
            sonuc["interpretation"] = yorumla_zon(zone_mm, manuel or None)
        return sonuc


# ---------------------------------------------------------------------------
# Dialog 3: BuyukPetriOnizlemeDialog
# ---------------------------------------------------------------------------


class BuyukPetriOnizlemeDialog(BaseDialog):
    """Büyük petri önizleme ve zaman kaydırıcısı ile canlı büyüme simülasyonu."""

    def __init__(self, petri: dict[str, Any], parent: QWidget | None = None):
        kod = str(petri.get("code") or "P1")
        etiket = str(petri.get("label") or "")
        baslik = f"Petri Önizleme — {kod}" + (f" ({etiket})" if etiket else "")
        super().__init__(baslik, parent)
        self.resize(500, 580)
        self._header(
            baslik,
            f"{inoculation_title(str(petri.get('inoculation_type') or 'STREAK'))} · "
            f"{petri.get('media_name') or 'Besiyeri belirtilmemiş'}",
        )

        self.petri_widget = PetriDishWidget(self)
        self.petri_widget.setMinimumSize(360, 360)
        self.petri_widget.set_petri(petri)
        self.main_lay.addWidget(self.petri_widget, alignment=Qt.AlignCenter)

        # Büyüme Önizleme Zaman Kaydırıcısı (0%..100%)
        t = _theme._CURRENT_THEME
        slider_box = QFrame()
        slider_box.setStyleSheet(
            f"QFrame {{ background-color: {t['bg3']}; border: 1px solid {t['border']}; border-radius: 10px; }}"
        )
        sl_lay = QVBoxLayout(slider_box)
        sl_lay.setContentsMargins(14, 10, 14, 10)
        sl_lay.setSpacing(6)

        top_row = QHBoxLayout()
        top_row.addWidget(make_label("Büyüme Önizleme Zaman Kaydırıcısı", bold=True, size=12))
        top_row.addStretch()
        self.lbl_oran = make_label("Canlı Durum", size=12, color=t["accent"], bold=True)
        top_row.addWidget(self.lbl_oran)
        sl_lay.addLayout(top_row)

        ctrl_row = QHBoxLayout()
        self.slider = QSlider(Qt.Horizontal)
        self.slider.setRange(0, 100)
        self.slider.setValue(0)
        self.slider.valueChanged.connect(self._slider_degisti)
        ctrl_row.addWidget(self.slider, stretch=1)

        btn_canli = make_btn("Canlıya Dön", "btn_secondary")
        btn_canli.clicked.connect(self._canliya_don)
        ctrl_row.addWidget(btn_canli)
        sl_lay.addLayout(ctrl_row)

        self.main_lay.addWidget(slider_box)

        kapat_row = QHBoxLayout()
        kapat_row.addStretch()
        btn_kapat = make_btn("Kapat", "btn_primary")
        btn_kapat.clicked.connect(self.accept)
        kapat_row.addWidget(btn_kapat)
        self.main_lay.addLayout(kapat_row)

    def _slider_degisti(self, val: int) -> None:
        self.petri_widget.set_growth_override(val / 100.0)
        self.lbl_oran.setText(f"Önizleme: %{val}")

    def _canliya_don(self) -> None:
        self.petri_widget.set_growth_override(None)
        self.lbl_oran.setText("Canlı Durum")


# ---------------------------------------------------------------------------
# Dialog 4: ZonVeDiskYonetimDialog
# ---------------------------------------------------------------------------


class ZonVeDiskYonetimDialog(BaseDialog):
    """Agar kuyucukları ve antibiyotik disklerini ekleme/düzenleme/silme dialogu."""

    def __init__(self, petri: dict[str, Any], parent: QWidget | None = None):
        super().__init__(f"Disk & Kuyucuk Yönetimi — {petri.get('code', '')}", parent)
        self.resize(680, 560)
        self._petri = copy.deepcopy(petri)
        self._petri.setdefault("antibiotic_discs", [])
        self._petri.setdefault("agar_wells", [])

        self._header(
            f"Petri {self._petri.get('code', '')} — Disk ve Kuyucuklar",
            "90 mm petri üzerine antibiyotik diski veya MİK/MBK agar kuyucuğu ekleyin",
        )

        self.tabs = QTabWidget()
        self.tab_disk = QWidget()
        self.tab_kuyucuk = QWidget()
        self.tabs.addTab(self.tab_disk, "Antibiyotik Diskleri")
        self.tabs.addTab(self.tab_kuyucuk, "Agar Kuyucukları")
        self.main_lay.addWidget(self.tabs, stretch=1)

        self._build_disk_tab()
        self._build_kuyucuk_tab()
        self._btn_row("Değişiklikleri Kaydet")

    def _build_disk_tab(self) -> None:
        lay = QVBoxLayout(self.tab_disk)
        lay.setSpacing(10)

        # Hızlı hazır antibiyotik butonları
        preset_row = QHBoxLayout()
        preset_row.addWidget(make_label("Hızlı Ekle:", size=11, bold=True))
        for kod, ad, doz in ANTIBIYOTIK_ONAYARLAR:
            b = make_btn(kod, "btn_secondary")
            b.setToolTip(f"{ad} ({doz})")
            b.clicked.connect(
                lambda _checked=False, k=kod, a=ad, d=doz: self._hazir_disk_doldur(k, a, d)
            )
            preset_row.addWidget(b)
        preset_row.addStretch()
        lay.addLayout(preset_row)

        # Ekleme formu
        form_row = QHBoxLayout()
        self.ent_disk_kod = QLineEdit()
        self.ent_disk_kod.setPlaceholderText("Kod (D1 / AMP)")
        self.ent_disk_kod.setMaximumWidth(100)
        self.ent_disk_ad = QLineEdit()
        self.ent_disk_ad.setPlaceholderText("Antibiyotik Adı")
        self.ent_disk_doz = QLineEdit()
        self.ent_disk_doz.setPlaceholderText("Doz (10 µg)")
        self.ent_disk_doz.setMaximumWidth(95)
        self.spn_disk_zon = QDoubleSpinBox()
        self.spn_disk_zon.setRange(0.0, 90.0)
        self.spn_disk_zon.setDecimals(1)
        self.spn_disk_zon.setSuffix(" mm")
        self.spn_disk_zon.setSpecialValueText("Zon yok")
        btn_ekle = make_btn("＋ Disk Ekle", "btn_primary")
        btn_ekle.clicked.connect(self._disk_ekle)

        form_row.addWidget(self.ent_disk_kod)
        form_row.addWidget(self.ent_disk_ad, stretch=1)
        form_row.addWidget(self.ent_disk_doz)
        form_row.addWidget(self.spn_disk_zon)
        form_row.addWidget(btn_ekle)
        lay.addLayout(form_row)

        self.tree_disk = QTreeWidget()
        self.tree_disk.setColumnCount(5)
        self.tree_disk.setHeaderLabels(["Kod", "Antibiyotik", "Doz", "Zon (mm)", "Yorum"])
        self.tree_disk.header().setSectionResizeMode(1, QHeaderView.Stretch)
        lay.addWidget(self.tree_disk, stretch=1)

        alt_row = QHBoxLayout()
        btn_zon = make_btn("Zon Gir / Düzenle", "btn_secondary")
        btn_zon.clicked.connect(self._secili_disk_zon_gir)
        btn_sil = make_btn("Seçili Diski Sil", "btn_danger")
        btn_sil.clicked.connect(self._secili_disk_sil)
        alt_row.addWidget(btn_zon)
        alt_row.addWidget(btn_sil)
        alt_row.addStretch()
        lay.addLayout(alt_row)

        self._disk_listele()

    def _build_kuyucuk_tab(self) -> None:
        lay = QVBoxLayout(self.tab_kuyucuk)
        lay.setSpacing(10)

        form_row = QHBoxLayout()
        self.ent_kuy_kod = QLineEdit()
        self.ent_kuy_kod.setPlaceholderText("Kod (K1)")
        self.ent_kuy_kod.setMaximumWidth(80)
        self.ent_kuy_madde = QLineEdit()
        self.ent_kuy_madde.setPlaceholderText("Madde Adı")
        self.ent_kuy_derisim = QLineEdit()
        self.ent_kuy_derisim.setPlaceholderText("Derişim (mg/mL)")
        self.ent_kuy_derisim.setMaximumWidth(110)
        self.cmb_kuy_amac = QComboBox()
        self.cmb_kuy_amac.addItems(["MİK", "MBK", "Difüzyon", "Diğer"])
        btn_ekle = make_btn("＋ Kuyucuk Ekle", "btn_primary")
        btn_ekle.clicked.connect(self._kuyucuk_ekle)

        form_row.addWidget(self.ent_kuy_kod)
        form_row.addWidget(self.ent_kuy_madde, stretch=1)
        form_row.addWidget(self.ent_kuy_derisim)
        form_row.addWidget(self.cmb_kuy_amac)
        form_row.addWidget(btn_ekle)
        lay.addLayout(form_row)

        self.tree_kuy = QTreeWidget()
        self.tree_kuy.setColumnCount(5)
        self.tree_kuy.setHeaderLabels(["Kod", "Madde", "Derişim", "Amaç", "Zon / Üreme"])
        self.tree_kuy.header().setSectionResizeMode(1, QHeaderView.Stretch)
        lay.addWidget(self.tree_kuy, stretch=1)

        alt_row = QHBoxLayout()
        btn_zon = make_btn("Zon / Üreme Gir", "btn_secondary")
        btn_zon.clicked.connect(self._secili_kuyucuk_zon_gir)
        btn_sil = make_btn("Seçili Kuyucuğu Sil", "btn_danger")
        btn_sil.clicked.connect(self._secili_kuyucuk_sil)
        alt_row.addWidget(btn_zon)
        alt_row.addWidget(btn_sil)
        alt_row.addStretch()
        lay.addLayout(alt_row)

        self._kuyucuk_listele()

    def _hazir_disk_doldur(self, kod: str, ad: str, doz: str) -> None:
        self.ent_disk_kod.setText(kod)
        self.ent_disk_ad.setText(ad)
        self.ent_disk_doz.setText(doz)

    def _disk_ekle(self) -> None:
        mevcut_kodlar = [str(d.get("disc_code") or "") for d in self._petri["antibiotic_discs"]]
        kod = self.ent_disk_kod.text().strip() or _sonraki_eleman_kodu(mevcut_kodlar, "D")
        zon_val = float(self.spn_disk_zon.value())
        zone_mm = None if zon_val <= 0.0 else zon_val
        disk = yeni_disk_dict(
            disc_code=kod,
            antibiotic_name=self.ent_disk_ad.text().strip(),
            dose=self.ent_disk_doz.text().strip(),
            disc_diameter_mm=STANDART_DISK_CAP_MM,
            zone_diameter_mm=zone_mm,
            interpretation=yorumla_zon(zone_mm),
        )
        self._petri["antibiotic_discs"].append(disk)
        self.ent_disk_kod.clear()
        self.ent_disk_ad.clear()
        self.ent_disk_doz.clear()
        self.spn_disk_zon.setValue(0.0)
        self._disk_listele()

    def _kuyucuk_ekle(self) -> None:
        mevcut_kodlar = [str(w.get("well_code") or "") for w in self._petri["agar_wells"]]
        kod = self.ent_kuy_kod.text().strip() or _sonraki_eleman_kodu(mevcut_kodlar, "K")
        kuyucuk = yeni_kuyucuk_dict(
            well_code=kod,
            substance_name=self.ent_kuy_madde.text().strip(),
            concentration=self.ent_kuy_derisim.text().strip(),
            test_purpose=self.cmb_kuy_amac.currentText(),
        )
        self._petri["agar_wells"].append(kuyucuk)
        self.ent_kuy_kod.clear()
        self.ent_kuy_madde.clear()
        self.ent_kuy_derisim.clear()
        self._kuyucuk_listele()

    def _disk_listele(self) -> None:
        self.tree_disk.clear()
        for d in self._petri["antibiotic_discs"]:
            zon = d.get("zone_diameter_mm")
            item = QTreeWidgetItem(
                [
                    str(d.get("disc_code") or ""),
                    str(d.get("antibiotic_name") or "—"),
                    str(d.get("dose") or "—"),
                    f"{zon:.1f}" if zon is not None else "—",
                    str(d.get("interpretation") or "—"),
                ]
            )
            item.setData(0, Qt.UserRole, d.get("id"))
            self.tree_disk.addTopLevelItem(item)

    def _kuyucuk_listele(self) -> None:
        self.tree_kuy.clear()
        for w in self._petri["agar_wells"]:
            zon = w.get("zone_diameter_mm")
            ureme = w.get("growth_observed")
            durum_parcalar = []
            if zon is not None:
                durum_parcalar.append(f"{zon:.1f} mm")
            if ureme is True:
                durum_parcalar.append("Üreme (+)")
            elif ureme is False:
                durum_parcalar.append("Üreme (-)")
            item = QTreeWidgetItem(
                [
                    str(w.get("well_code") or ""),
                    str(w.get("substance_name") or "—"),
                    str(w.get("concentration") or "—"),
                    str(w.get("test_purpose") or "MİK"),
                    " · ".join(durum_parcalar) if durum_parcalar else "—",
                ]
            )
            item.setData(0, Qt.UserRole, w.get("id"))
            self.tree_kuy.addTopLevelItem(item)

    def _secili_disk_zon_gir(self) -> None:
        item = self.tree_disk.currentItem()
        if item is None:
            return
        did = item.data(0, Qt.UserRole)
        disk = next((d for d in self._petri["antibiotic_discs"] if d.get("id") == did), None)
        if disk is None:
            return
        dlg = HizliZonGirisDialog(
            self._petri,
            {"id": did, "code": disk.get("disc_code", ""), "is_well": False},
            self,
        )
        if dlg.exec_() == dlg.Accepted:
            res = dlg.get_result()
            disk["zone_diameter_mm"] = res["zone_diameter_mm"]
            disk["interpretation"] = res.get("interpretation")
            disk["notes"] = res["notes"]
            self._disk_listele()

    def _secili_kuyucuk_zon_gir(self) -> None:
        item = self.tree_kuy.currentItem()
        if item is None:
            return
        wid = item.data(0, Qt.UserRole)
        well = next((w for w in self._petri["agar_wells"] if w.get("id") == wid), None)
        if well is None:
            return
        dlg = HizliZonGirisDialog(
            self._petri,
            {"id": wid, "code": well.get("well_code", ""), "is_well": True},
            self,
        )
        if dlg.exec_() == dlg.Accepted:
            res = dlg.get_result()
            well["zone_diameter_mm"] = res["zone_diameter_mm"]
            well["growth_observed"] = res.get("growth_observed")
            well["notes"] = res["notes"]
            self._kuyucuk_listele()

    def _secili_disk_sil(self) -> None:
        item = self.tree_disk.currentItem()
        if item is None:
            return
        did = item.data(0, Qt.UserRole)
        self._petri["antibiotic_discs"] = [
            d for d in self._petri["antibiotic_discs"] if d.get("id") != did
        ]
        self._disk_listele()

    def _secili_kuyucuk_sil(self) -> None:
        item = self.tree_kuy.currentItem()
        if item is None:
            return
        wid = item.data(0, Qt.UserRole)
        self._petri["agar_wells"] = [
            w for w in self._petri["agar_wells"] if w.get("id") != wid
        ]
        self._kuyucuk_listele()

    def get_petri(self) -> dict[str, Any]:
        return copy.deepcopy(self._petri)


# ---------------------------------------------------------------------------
# Dialog 5: PasajDialog
# ---------------------------------------------------------------------------


class PasajDialog(BaseDialog):
    """Mevcut petriden yeni pasaj petrisi oluşturma dialogu."""

    def __init__(
        self,
        kaynak_petri: dict[str, Any],
        mevcut_petriler: list[dict[str, Any]],
        parent: QWidget | None = None,
    ):
        kaynak_kod = str(kaynak_petri.get("code") or "P1")
        kaynak_pasaj = int(kaynak_petri.get("passage_number") or 1)
        super().__init__(f"Pasajla — {kaynak_kod}", parent)
        self.resize(450, 420)
        self._header(
            f"{kaynak_kod} (Pasaj #{kaynak_pasaj}) → Pasaj #{kaynak_pasaj + 1}",
            "Yeni alt kültür petrisi oluşturulur ve deney defterine işlenir",
        )

        form = QFormLayout()
        form.setSpacing(10)

        self.ent_hedef_kod = QLineEdit(sonraki_petri_kodu(mevcut_petriler))
        form.addRow("Hedef Petri Kodu*:", self.ent_hedef_kod)

        self.ent_etiket = QLineEdit(str(kaynak_petri.get("label") or ""))
        form.addRow("Etiket:", self.ent_etiket)

        self.cmb_ekim = QComboBox()
        for tip in INOCULATION_TYPES:
            self.cmb_ekim.addItem(inoculation_title(tip), tip)
        idx_tip = self.cmb_ekim.findData(str(kaynak_petri.get("inoculation_type") or "STREAK"))
        if idx_tip >= 0:
            self.cmb_ekim.setCurrentIndex(idx_tip)
        form.addRow("Yeni Ekim Tipi:", self.cmb_ekim)

        self.cmb_besiyeri = QComboBox()
        self.cmb_besiyeri.setEditable(True)
        for b in BESIYERI_SECENEKLERI:
            self.cmb_besiyeri.addItem(b)
        self.cmb_besiyeri.setCurrentText(str(kaynak_petri.get("media_name") or ""))
        form.addRow("Yeni Besiyeri:", self.cmb_besiyeri)

        self.spn_sicaklik = QDoubleSpinBox()
        self.spn_sicaklik.setRange(-20.0, 120.0)
        self.spn_sicaklik.setDecimals(1)
        self.spn_sicaklik.setSuffix(" °C")
        raw_t = kaynak_petri.get("incubation_temp_c")
        self.spn_sicaklik.setValue(float(raw_t) if raw_t is not None else 37.0)
        form.addRow("Sıcaklık:", self.spn_sicaklik)

        self.cmb_kosul = QComboBox()
        self.cmb_kosul.setEditable(True)
        for k in KOSUL_SECENEKLERI:
            self.cmb_kosul.addItem(k)
        self.cmb_kosul.setCurrentText(str(kaynak_petri.get("incubation_condition") or "Aerobik"))
        form.addRow("Koşul:", self.cmb_kosul)

        self.spn_saat = QSpinBox()
        self.spn_saat.setRange(0, 2400)
        self.spn_saat.setSuffix(" sa")
        self.spn_saat.setValue(int(kaynak_petri.get("target_duration_hours") or 24))
        form.addRow("Hedef Süre:", self.spn_saat)

        self.main_lay.addLayout(form)
        self._btn_row("Pasaj Oluştur")

    def get_params(self) -> dict[str, Any]:
        return {
            "hedef_kod": self.ent_hedef_kod.text().strip() or "P1",
            "yeni_etiket": self.ent_etiket.text().strip(),
            "yeni_ekim_tipi": str(self.cmb_ekim.currentData() or "STREAK"),
            "yeni_besiyeri": self.cmb_besiyeri.currentText().strip(),
            "yeni_sicaklik_c": float(self.spn_sicaklik.value()),
            "yeni_kosul": self.cmb_kosul.currentText().strip() or "Aerobik",
            "yeni_hedef_saat": int(self.spn_saat.value()),
        }


# ---------------------------------------------------------------------------
# Dialog 6: CryoStokDialog
# ---------------------------------------------------------------------------


class CryoStokDialog(BaseDialog):
    """Petri kültüründen cryo stok örneği oluşturma dialogu."""

    def __init__(self, petri: dict[str, Any], parent: QWidget | None = None):
        kod = str(petri.get("code") or "P1")
        super().__init__(f"Cryo Stoğa Al — {kod}", parent)
        self.resize(440, 390)
        self._header(
            f"Petri {kod} → Cryo Stok",
            "Proje örneklerine cryo stok kaydı eklenir ve deney defterine işlenir",
        )

        form = QFormLayout()
        form.setSpacing(10)

        self.ent_kod = QLineEdit(f"CRYO-{kod}")
        form.addRow("Stok Kodu*:", self.ent_kod)

        self.cmb_ortam = QComboBox()
        self.cmb_ortam.setEditable(True)
        self.cmb_ortam.addItems(["-80 °C", "-20 °C", "Sıvı Azot (-196 °C)"])
        form.addRow("Saklama Ortamı:", self.cmb_ortam)

        self.ent_lokasyon = QLineEdit()
        self.ent_lokasyon.setPlaceholderText("Örn: Dondurucu 1 · Raf 3 · Kutu A")
        form.addRow("Lokasyon:", self.ent_lokasyon)

        self.ent_kriyo = QLineEdit("%15 Gliserol")
        form.addRow("Kriyoprotektan:", self.ent_kriyo)

        self.spn_vial = QSpinBox()
        self.spn_vial.setRange(1, 200)
        self.spn_vial.setValue(2)
        form.addRow("Vial Sayısı:", self.spn_vial)

        self.ent_not = QLineEdit()
        self.ent_not.setPlaceholderText("Saflık kontrolü, pasaj notu...")
        form.addRow("Notlar:", self.ent_not)

        self.main_lay.addLayout(form)
        self._btn_row("Cryo Stoğa Kaydet")

    def get_params(self) -> dict[str, Any]:
        return {
            "kod": self.ent_kod.text().strip() or "CRYO-1",
            "storage_environment": self.cmb_ortam.currentText().strip() or "-80 °C",
            "lokasyon": self.ent_lokasyon.text().strip(),
            "cryoprotectant": self.ent_kriyo.text().strip() or "%15 Gliserol",
            "vial_count": int(self.spn_vial.value()),
            "notlar": self.ent_not.text().strip(),
        }


# ---------------------------------------------------------------------------
# Dialog 7: SoyAgaciDialog
# ---------------------------------------------------------------------------


class SoyAgaciDialog(BaseDialog):
    """Petrinin parent_ref / child_refs pasaj soy ağacını gösterir."""

    def __init__(
        self,
        petri: dict[str, Any],
        tum_petriler: list[dict[str, Any]] | None = None,
        parent: QWidget | None = None,
    ):
        kod = str(petri.get("code") or "P1")
        super().__init__(f"Soy Ağacı — {kod}", parent)
        self.resize(520, 420)
        self._header(
            f"Petri {kod} Pasaj Soy Ağacı",
            f"Pasaj #{int(petri.get('passage_number') or 1)} · {status_title(str(petri.get('status') or 'PREPARED'))}",
        )

        self.tree = QTreeWidget()
        self.tree.setColumnCount(3)
        self.tree.setHeaderLabels(["İlişki", "Petri / Pasaj", "Bağlam / Detay"])
        self.tree.header().setSectionResizeMode(2, QHeaderView.Stretch)

        parent_ref = petri.get("parent_ref")
        if parent_ref:
            p_item = QTreeWidgetItem(
                [
                    "Üst Kültür (Parent)",
                    f"{parent_ref.get('petri_code', '?')} (Pasaj #{parent_ref.get('passage_number', 1)})",
                    str(
                        parent_ref.get("setup_name")
                        or parent_ref.get("experiment_title")
                        or parent_ref.get("petri_id")
                        or ""
                    ),
                ]
            )
            self.tree.addTopLevelItem(p_item)
        else:
            self.tree.addTopLevelItem(
                QTreeWidgetItem(["Üst Kültür (Parent)", "Kök Kültür (Pasaj #1)", "Başlangıç izolatı"])
            )

        mevcut_item = QTreeWidgetItem(
            [
                "Mevcut Petri",
                f"{kod} (Pasaj #{int(petri.get('passage_number') or 1)})",
                f"{status_title(str(petri.get('status') or 'PREPARED'))} · {petri.get('media_name') or '—'}",
            ]
        )
        self.tree.addTopLevelItem(mevcut_item)

        petri_by_id = {p.get("id"): p for p in (tum_petriler or []) if p.get("id")}
        for cref in petri.get("child_refs") or []:
            cid = cref.get("petri_id")
            c_obj = petri_by_id.get(cid)
            detay = (
                f"{status_title(str(c_obj.get('status') or 'PREPARED'))} · {c_obj.get('media_name') or '—'}"
                if c_obj
                else str(cref.get("setup_name") or cref.get("experiment_title") or "")
            )
            c_item = QTreeWidgetItem(
                [
                    "Alt Pasaj (Child)",
                    f"{cref.get('petri_code', '?')} (Pasaj #{cref.get('passage_number', '?')})",
                    detay,
                ]
            )
            mevcut_item.addChild(c_item)

        cryo_ids = petri.get("cryo_sample_ids") or []
        if cryo_ids:
            cryo_item = QTreeWidgetItem(
                ["Cryo Stok", f"{len(cryo_ids)} kayıt", ", ".join(str(x) for x in cryo_ids)]
            )
            mevcut_item.addChild(cryo_item)

        self.tree.expandAll()
        self.main_lay.addWidget(self.tree, stretch=1)

        kapat_row = QHBoxLayout()
        kapat_row.addStretch()
        btn_kapat = make_btn("Kapat", "btn_primary")
        btn_kapat.clicked.connect(self.accept)
        kapat_row.addWidget(btn_kapat)
        self.main_lay.addLayout(kapat_row)


# ---------------------------------------------------------------------------
# Ana Panel: PetriSetupPanel
# ---------------------------------------------------------------------------


class PetriSetupPanel(QWidget):
    """Deney Düzenekleri içindeki etkileşimli Petri yönetim paneli."""

    def __init__(
        self,
        proje: dict[str, Any],
        deney: dict[str, Any],
        app: Any = None,
        on_defter_ekle: Callable[[], None] | None = None,
        parent: QWidget | None = None,
    ):
        super().__init__(parent)
        self.proje = proje if proje is not None else {}
        self.deney = deney if deney is not None else {}
        self.app = app
        self.on_defter_ekle = on_defter_ekle
        self._canli_satirlar: list[dict[str, Any]] = []

        self._bagli_petri_dosyalarini_senkronize_et()
        self._build_ui()
        self._listele()

        self._timer = QTimer(self)
        self._timer.setInterval(15_000)
        self._timer.timeout.connect(self._canli_sureleri_guncelle)
        self._timer.start()

    def _petri_listesi(self) -> list[dict[str, Any]]:
        return self.deney.setdefault("duzenekler", {}).setdefault("petriler", [])

    def _bagli_petri_dosyalari(self) -> list[dict[str, Any]]:
        setup_ids = set(self.deney.get("setup_ids") or [])
        sonuc: list[dict[str, Any]] = []
        for dosya in self.proje.get("dosyalar", []) or []:
            exp_setup = dosya.get("experiment_setup") or {}
            if dosya.get("id") in setup_ids or exp_setup.get("setup_type") == "PETRI":
                sonuc.append(dosya)
        return sonuc

    def _bagli_petri_dosyalarini_senkronize_et(self) -> None:
        """Başlangıçta bağlı `.petri` dosyalarındaki petrileri ID bazlı dedupe ile birleştirir."""
        petriler = self._petri_listesi()
        gorulen_idler = {p.get("id") for p in petriler if p.get("id")}
        degisti = False
        for dosya in self._bagli_petri_dosyalari():
            exp_setup = dosya.get("experiment_setup") or {}
            petri_setup = exp_setup.get("petri_setup") or {}
            for p in petri_setup.get("petri_dishes", []) or []:
                pid = p.get("id")
                if pid and pid in gorulen_idler:
                    continue
                petriler.append(copy.deepcopy(p))
                if pid:
                    gorulen_idler.add(pid)
                degisti = True
        if degisti:
            self._dosyalari_guncelle()

    def _dosyalari_guncelle(self) -> None:
        petriler = self._petri_listesi()
        for dosya in self._bagli_petri_dosyalari():
            exp_setup = dosya.setdefault("experiment_setup", {})
            exp_setup.setdefault("setup_type", "PETRI")
            petri_setup = exp_setup.setdefault("petri_setup", {})
            petri_setup["petri_dishes"] = copy.deepcopy(petriler)

    def _kullanici_adi(self) -> str:
        if self.app is not None and hasattr(self.app, "get_user_display_name"):
            try:
                return str(self.app.get_user_display_name() or "LabMate")
            except Exception:
                pass
        return "LabMate"

    def _kaydet(self, action: str | None = None, mesaj: str = "", target: str = "") -> None:
        self._dosyalari_guncelle()
        if self.app is not None:
            if action and hasattr(self.app, "audit_log_ekle"):
                try:
                    self.app.audit_log_ekle(
                        self.proje.get("id", ""),
                        mesaj,
                        action=action,
                        target=target,
                    )
                except Exception:
                    pass
            if hasattr(self.app, "_proje_guncelle_sync"):
                try:
                    self.app._proje_guncelle_sync(self.proje)
                except Exception:
                    pass
            elif hasattr(self.app, "veri_kaydet"):
                try:
                    self.app.veri_kaydet()
                except Exception:
                    pass

    def _build_ui(self) -> None:
        t = _theme._CURRENT_THEME
        main_lay = QVBoxLayout(self)
        main_lay.setContentsMargins(16, 16, 16, 16)
        main_lay.setSpacing(12)

        # Üst Özet & İstatistik Barı
        ust_bar = QFrame()
        ust_bar.setStyleSheet(
            f"QFrame {{ background-color: {t['bg2']}; border: 1px solid {t['border']}; border-radius: 12px; }}"
        )
        ub_lay = QHBoxLayout(ust_bar)
        ub_lay.setContentsMargins(14, 10, 14, 10)
        ub_lay.setSpacing(14)

        self.lbl_toplam = make_label("Toplam: 0", bold=True, size=12)
        self.lbl_inkubasyon = make_label("İnkübasyonda: 0", bold=True, size=12, color=t["accent"])
        self.lbl_tamam = make_label("Tamamlandı: 0", bold=True, size=12, color=t["success"])
        self.lbl_pasajli = make_label("Pasajlı: 0", bold=True, size=12, color=t["warn"])

        ub_lay.addWidget(self.lbl_toplam)
        ub_lay.addWidget(self.lbl_inkubasyon)
        ub_lay.addWidget(self.lbl_tamam)
        ub_lay.addWidget(self.lbl_pasajli)
        ub_lay.addStretch()

        btn_ekle = make_btn("＋ Petri Ekle", "btn_primary")
        btn_ekle.clicked.connect(self._petri_ekle)
        ub_lay.addWidget(btn_ekle)
        main_lay.addWidget(ust_bar)

        # Kaydırılabilir Petri Kartları Alanı
        self.scroll = QScrollArea()
        self.scroll.setWidgetResizable(True)
        self.scroll_cont = QWidget()
        self.cards_lay = QVBoxLayout(self.scroll_cont)
        self.cards_lay.setContentsMargins(0, 0, 0, 0)
        self.cards_lay.setSpacing(12)
        self.scroll.setWidget(self.scroll_cont)
        SmoothScrollHelper.apply(self.scroll)
        main_lay.addWidget(self.scroll, stretch=1)

    def _istatistikleri_guncelle(self, petriler: list[dict[str, Any]]) -> None:
        toplam = len(petriler)
        inkub = sum(1 for p in petriler if p.get("status") == "INCUBATING")
        tamam = sum(1 for p in petriler if p.get("status") == "COMPLETED")
        pasajli = sum(
            1
            for p in petriler
            if p.get("status") == "SUBCULTURED" or bool(p.get("child_refs"))
        )
        self.lbl_toplam.setText(f"Toplam Petri: {toplam}")
        self.lbl_inkubasyon.setText(f"İnkübasyonda: {inkub}")
        self.lbl_tamam.setText(f"Tamamlandı: {tamam}")
        self.lbl_pasajli.setText(f"Pasajlı: {pasajli}")

    def _temizle_kartlar(self) -> None:
        self._canli_satirlar.clear()
        while self.cards_lay.count():
            item = self.cards_lay.takeAt(0)
            w = item.widget()
            if w is not None:
                w.deleteLater()

    def _listele(self) -> None:
        t = _theme._CURRENT_THEME
        self._temizle_kartlar()
        petriler = self._petri_listesi()
        self._istatistikleri_guncelle(petriler)

        if not petriler:
            bos = make_label(
                "Bu deneyde henüz petri bulunmuyor. '＋ Petri Ekle' ile başlayabilirsiniz.",
                size=12,
                color=t["text3"],
            )
            self.cards_lay.addWidget(bos)
            self.cards_lay.addStretch()
            return

        for petri in petriler:
            self.cards_lay.addWidget(self._olustur_petri_karti(petri))
        self.cards_lay.addStretch()

    def _olustur_petri_karti(self, petri: dict[str, Any]) -> QFrame:
        t = _theme._CURRENT_THEME
        status = str(petri.get("status") or "PREPARED")
        durum_renk = t.get(_durum_renk_anahtari(status), t["text2"])

        kart = QFrame()
        kart.setStyleSheet(
            f"QFrame {{ background-color: {t['bg2']}; border: 1px solid {t['border']}; border-radius: 12px; }}"
        )
        kl = QHBoxLayout(kart)
        kl.setContentsMargins(14, 14, 14, 14)
        kl.setSpacing(16)

        # Sol: Etkileşimli PetriDishWidget
        widget = PetriDishWidget(kart)
        widget.setFixedSize(210, 210)
        widget.set_petri(petri)
        widget.elementClicked.connect(
            lambda elem, p=petri: self._ac_hizli_zon(p, elem)
        )
        widget.petriClicked.connect(
            lambda p=petri: self._ac_buyuk_onizleme(p)
        )
        kl.addWidget(widget, alignment=Qt.AlignTop)

        # Sağ: Bilgiler, İlerleme ve Aksiyonlar
        sag = QVBoxLayout()
        sag.setSpacing(8)

        # Başlık satırı
        baslik_row = QHBoxLayout()
        baslik_row.setSpacing(8)
        kod_lbl = make_label(str(petri.get("code") or "P1"), bold=True, size=15, color=t["accent"])
        baslik_row.addWidget(kod_lbl)

        etiket = str(petri.get("label") or "").strip()
        if etiket:
            baslik_row.addWidget(make_label(etiket, bold=True, size=13))

        durum_lbl = make_label(status_title(status), bold=True, size=11, color=durum_renk)
        baslik_row.addWidget(durum_lbl)

        pasaj_no = int(petri.get("passage_number") or 1)
        pasaj_lbl = make_label(f"Pasaj {pasaj_no}", size=11, color=t["text2"])
        baslik_row.addWidget(pasaj_lbl)
        baslik_row.addStretch()
        sag.addLayout(baslik_row)

        # Detay metinleri
        ekim_ad = inoculation_title(str(petri.get("inoculation_type") or "STREAK"))
        besiyeri = str(petri.get("media_name") or "").strip() or "Besiyeri belirtilmedi"
        sag.addWidget(make_label(f"{ekim_ad} · {besiyeri}", size=12, color=t["text"]))

        sicaklik = petri.get("incubation_temp_c")
        sicaklik_str = f"{sicaklik} °C" if sicaklik is not None else "—"
        kosul = str(petri.get("incubation_condition") or "Aerobik")
        ornek_ad = str(petri.get("sample_name") or "").strip()
        ortam_parcalar = [f"Sıcaklık: {sicaklik_str}", f"Koşul: {kosul}"]
        if ornek_ad:
            ortam_parcalar.append(f"Örnek: {ornek_ad}")
        sag.addWidget(make_label(" · ".join(ortam_parcalar), size=11, color=t["text2"]))

        disk_say = len(petri.get("antibiotic_discs") or [])
        kuy_say = len(petri.get("agar_wells") or [])
        koloni = petri.get("colony_count")
        ekstra_parcalar = [
            f"Disk: {disk_say}",
            f"Kuyucuk: {kuy_say}",
            f"Delme: {int(petri.get('stab_count') or 1)}",
        ]
        if koloni is not None:
            ekstra_parcalar.append(f"Koloni: {koloni}")
        sag.addWidget(make_label(" · ".join(ekstra_parcalar), size=11, color=t["text3"]))

        # Canlı İnkübasyon Süresi + İlerleme Çubuğu
        durum_bilgi = hesapla_petri_inkubasyon_durumu(petri)
        lbl_sure = make_label(
            durum_bilgi["formatted_elapsed"],
            size=11,
            bold=bool(durum_bilgi["is_target_reached"]),
            color=t["warn"] if durum_bilgi["is_target_reached"] else t["text2"],
        )
        sag.addWidget(lbl_sure)

        pbar = QProgressBar()
        pbar.setRange(0, 100)
        pbar.setValue(int(round(durum_bilgi["progress"] * 100)))
        pbar.setFixedHeight(8)
        pbar.setTextVisible(False)
        if durum_bilgi["is_target_reached"]:
            pbar.setStyleSheet(f"QProgressBar::chunk {{ background-color: {t['warn']}; }}")
        sag.addWidget(pbar)

        self._canli_satirlar.append(
            {
                "petri": petri,
                "widget": widget,
                "lbl_sure": lbl_sure,
                "pbar": pbar,
            }
        )

        # Aksiyon Butonları (İnkübasyon)
        ink_row = QHBoxLayout()
        ink_row.setSpacing(6)
        if status == "PREPARED":
            b_baslat = make_btn("▶ Başlat", "btn_primary")
            b_baslat.clicked.connect(lambda _c=False, p=petri: self._inkubasyon_baslat(p))
            ink_row.addWidget(b_baslat)
        elif status == "INCUBATING":
            b_duraklat = make_btn("⏸ Duraklat", "btn_secondary")
            b_duraklat.clicked.connect(lambda _c=False, p=petri: self._inkubasyon_duraklat(p))
            b_tamamla = make_btn("✓ Tamamla", "btn_primary")
            b_tamamla.clicked.connect(lambda _c=False, p=petri: self._inkubasyon_tamamla(p))
            ink_row.addWidget(b_duraklat)
            ink_row.addWidget(b_tamamla)
        elif status == "PAUSED":
            b_devam = make_btn("▶ Devam Et", "btn_primary")
            b_devam.clicked.connect(lambda _c=False, p=petri: self._inkubasyon_devam(p))
            b_tamamla = make_btn("✓ Tamamla", "btn_secondary")
            b_tamamla.clicked.connect(lambda _c=False, p=petri: self._inkubasyon_tamamla(p))
            ink_row.addWidget(b_devam)
            ink_row.addWidget(b_tamamla)

        if status in ("PREPARED", "INCUBATING", "PAUSED"):
            b_kont = make_btn("☣ Kontamine İşaretle", "btn_danger")
            b_kont.clicked.connect(lambda _c=False, p=petri: self._kontamine_isaretle(p))
            ink_row.addWidget(b_kont)

        ink_row.addStretch()
        sag.addLayout(ink_row)

        # Aksiyon Butonları (Yönetim / Pasaj / Cryo / Soy Ağacı)
        yon_row = QHBoxLayout()
        yon_row.setSpacing(6)
        b_disk = make_btn("Disk / Kuyucuk", "btn_secondary")
        b_disk.clicked.connect(lambda _c=False, p=petri: self._ac_disk_kuyucuk(p))
        b_pasaj = make_btn("Pasajla", "btn_secondary")
        b_pasaj.clicked.connect(lambda _c=False, p=petri: self._ac_pasaj(p))
        b_cryo = make_btn("Cryo Stok", "btn_secondary")
        b_cryo.clicked.connect(lambda _c=False, p=petri: self._ac_cryo(p))
        b_soy = make_btn("Soy Ağacı", "btn_secondary")
        b_soy.clicked.connect(lambda _c=False, p=petri: self._ac_soy_agaci(p))
        b_duzenle = make_btn("Düzenle", "btn_secondary")
        b_duzenle.clicked.connect(lambda _c=False, p=petri: self._petri_duzenle(p))
        b_sil = make_btn("Sil", "btn_danger")
        b_sil.clicked.connect(lambda _c=False, p=petri: self._petri_sil(p))

        for btn in (b_disk, b_pasaj, b_cryo, b_soy, b_duzenle, b_sil):
            yon_row.addWidget(btn)
        yon_row.addStretch()
        sag.addLayout(yon_row)

        kl.addLayout(sag, stretch=1)
        return kart

    def _canli_sureleri_guncelle(self) -> None:
        t = _theme._CURRENT_THEME
        for satir in self._canli_satirlar:
            petri = satir["petri"]
            bilgi = hesapla_petri_inkubasyon_durumu(petri)
            lbl = satir["lbl_sure"]
            pbar = satir["pbar"]
            lbl.setText(bilgi["formatted_elapsed"])
            pbar.setValue(int(round(bilgi["progress"] * 100)))
            if bilgi["is_target_reached"]:
                lbl.setStyleSheet(f"color: {t['warn']}; font-weight: bold;")
                pbar.setStyleSheet(f"QProgressBar::chunk {{ background-color: {t['warn']}; }}")
            satir["widget"].set_petri(petri)

    # -----------------------------------------------------------------------
    # İnkübasyon Durum Geçişleri
    # -----------------------------------------------------------------------

    @staticmethod
    def _simdiki_ms() -> int:
        import time

        return int(time.time() * 1000)

    def _inkubasyon_baslat(self, petri: dict[str, Any]) -> None:
        petri["status"] = "INCUBATING"
        petri["incubation_start_millis"] = self._simdiki_ms()
        petri["paused_elapsed_millis"] = int(petri.get("paused_elapsed_millis") or 0)
        self._kaydet("PETRI_BASLAT", f"Petri inkübasyonu başlatıldı: {petri.get('code', '')}", str(petri.get("code") or ""))
        self._listele()

    def _inkubasyon_duraklat(self, petri: dict[str, Any]) -> None:
        su_an = self._simdiki_ms()
        bas = petri.get("incubation_start_millis")
        onceki = int(petri.get("paused_elapsed_millis") or 0)
        if bas is not None:
            onceki += max(0, su_an - int(bas))
        petri["paused_elapsed_millis"] = onceki
        petri["incubation_start_millis"] = None
        petri["status"] = "PAUSED"
        self._kaydet("PETRI_DURAKLAT", f"Petri inkübasyonu duraklatıldı: {petri.get('code', '')}", str(petri.get("code") or ""))
        self._listele()

    def _inkubasyon_devam(self, petri: dict[str, Any]) -> None:
        petri["status"] = "INCUBATING"
        petri["incubation_start_millis"] = self._simdiki_ms()
        self._kaydet("PETRI_DEVAM", f"Petri inkübasyonu devam ettirildi: {petri.get('code', '')}", str(petri.get("code") or ""))
        self._listele()

    def _inkubasyon_tamamla(self, petri: dict[str, Any]) -> None:
        su_an = self._simdiki_ms()
        bas = petri.get("incubation_start_millis")
        onceki = int(petri.get("paused_elapsed_millis") or 0)
        if petri.get("status") == "INCUBATING" and bas is not None:
            onceki += max(0, su_an - int(bas))
        petri["paused_elapsed_millis"] = onceki
        petri["incubation_start_millis"] = None
        petri["incubation_end_millis"] = su_an
        petri["status"] = "COMPLETED"
        self._kaydet("PETRI_TAMAMLA", f"Petri inkübasyonu tamamlandı: {petri.get('code', '')}", str(petri.get("code") or ""))
        self._listele()

    def _kontamine_isaretle(self, petri: dict[str, Any]) -> None:
        petri["status"] = "CONTAMINATED"
        petri["incubation_end_millis"] = self._simdiki_ms()
        self._kaydet("PETRI_KONTAMINE", f"Petri kontamine işaretlendi: {petri.get('code', '')}", str(petri.get("code") or ""))
        self._listele()

    # -----------------------------------------------------------------------
    # CRUD & Dialog Tetikleyicileri
    # -----------------------------------------------------------------------

    def _petri_ekle(self) -> None:
        petriler = self._petri_listesi()
        dlg = PetriDuzenleDialog(
            petri=None,
            proje=self.proje,
            varsayilan_kod=sonraki_petri_kodu(petriler),
            parent=self,
        )
        if dlg.exec_() == dlg.Accepted:
            yeni = dlg.get_data()
            petriler.append(yeni)
            self._kaydet("PETRI_EKLE", f"Yeni petri eklendi: {yeni.get('code', '')}", str(yeni.get("code") or ""))
            self._listele()

    def _petri_duzenle(self, petri: dict[str, Any]) -> None:
        dlg = PetriDuzenleDialog(petri=petri, proje=self.proje, parent=self)
        if dlg.exec_() == dlg.Accepted:
            guncel = dlg.get_data()
            petri.update(guncel)
            self._kaydet("PETRI_DUZENLE", f"Petri düzenlendi: {petri.get('code', '')}", str(petri.get("code") or ""))
            self._listele()

    def _petri_sil(self, petri: dict[str, Any]) -> None:
        kod = str(petri.get("code") or "")
        if not ModernMessageBox.question(self, "Petri Sil", f"'{kod}' kodlu petri silinsin mi?"):
            return
        petriler = self._petri_listesi()
        pid = petri.get("id")
        self.deney["duzenekler"]["petriler"] = [
            p for p in petriler if p.get("id") != pid
        ]
        self._kaydet("PETRI_SIL", f"Petri silindi: {kod}", kod)
        self._listele()

    def _ac_buyuk_onizleme(self, petri: dict[str, Any]) -> None:
        dlg = BuyukPetriOnizlemeDialog(petri, parent=self)
        dlg.exec_()

    def _ac_hizli_zon(self, petri: dict[str, Any], element: dict[str, Any]) -> None:
        dlg = HizliZonGirisDialog(petri, element, parent=self)
        if dlg.exec_() != dlg.Accepted:
            return
        res = dlg.get_result()
        is_well = bool(element.get("is_well"))
        hedef = HizliZonGirisDialog._eleman_bul(petri, element)
        hedef["zone_diameter_mm"] = res["zone_diameter_mm"]
        hedef["notes"] = res["notes"]
        if is_well:
            hedef["growth_observed"] = res.get("growth_observed")
        else:
            hedef["interpretation"] = res.get("interpretation")

        if res.get("log_to_notebook"):
            hedef["logged_to_notebook"] = True
            kod = str(element.get("code") or "")
            zon_str = f"{res['zone_diameter_mm']:.1f} mm" if res["zone_diameter_mm"] is not None else "ölçülmedi"
            ek_bilgi = ""
            if not is_well and res.get("interpretation"):
                ek_bilgi = f" ({res['interpretation']})"
            elif is_well and res.get("growth_observed") is not None:
                ek_bilgi = " (Üreme Var)" if res["growth_observed"] else " (Üreme Yok)"
            metin = f"🧪 [Petri {petri.get('code', '')}] {kod} zon ölçümü: {zon_str}{ek_bilgi}."
            if res["notes"]:
                metin += f" Not: {res['notes']}"
            _defter_kaydi_ekle(self.deney, metin, self._kullanici_adi())
            if self.on_defter_ekle is not None:
                self.on_defter_ekle()

        self._kaydet("PETRI_ZON", f"Petri zon ölçümü güncellendi: {petri.get('code', '')}", str(petri.get("code") or ""))
        self._listele()

    def _ac_disk_kuyucuk(self, petri: dict[str, Any]) -> None:
        dlg = ZonVeDiskYonetimDialog(petri, parent=self)
        if dlg.exec_() == dlg.Accepted:
            guncel = dlg.get_petri()
            petri["antibiotic_discs"] = guncel.get("antibiotic_discs", [])
            petri["agar_wells"] = guncel.get("agar_wells", [])
            self._kaydet("PETRI_DISK_KUYUCUK", f"Petri disk/kuyucukları güncellendi: {petri.get('code', '')}", str(petri.get("code") or ""))
            self._listele()

    def _ac_pasaj(self, petri: dict[str, Any]) -> None:
        petriler = self._petri_listesi()
        dlg = PasajDialog(petri, petriler, parent=self)
        if dlg.exec_() != dlg.Accepted:
            return
        params = dlg.get_params()
        baglam = {
            "experiment_id": self.deney.get("id", ""),
            "experiment_title": self.deney.get("ad", ""),
        }
        yeni_petri, guncel_kaynak, defter_metni = hazirla_petri_pasaj(
            kaynak=petri,
            hedef_kod=params["hedef_kod"],
            yeni_ekim_tipi=params["yeni_ekim_tipi"],
            yeni_besiyeri=params["yeni_besiyeri"],
            hedef_baglam=baglam,
            mevcut_baglam=baglam,
            yeni_sicaklik_c=params["yeni_sicaklik_c"],
            yeni_kosul=params["yeni_kosul"],
            yeni_hedef_saat=params["yeni_hedef_saat"],
            yeni_etiket=params["yeni_etiket"],
        )
        guncel_kaynak["status"] = "SUBCULTURED"
        petri.clear()
        petri.update(guncel_kaynak)
        petriler.append(yeni_petri)

        _defter_kaydi_ekle(self.deney, defter_metni, self._kullanici_adi())
        if self.on_defter_ekle is not None:
            self.on_defter_ekle()

        self._kaydet("PETRI_PASAJ", f"Petri pasajlandı: {petri.get('code', '')} -> {yeni_petri.get('code', '')}", str(yeni_petri.get("code") or ""))
        self._listele()

    def _ac_cryo(self, petri: dict[str, Any]) -> None:
        dlg = CryoStokDialog(petri, parent=self)
        if dlg.exec_() != dlg.Accepted:
            return
        params = dlg.get_params()
        baglam = {
            "experiment_id": self.deney.get("id", ""),
            "experiment_title": self.deney.get("ad", ""),
        }
        sample_dict, defter_metni = olustur_petri_cryo_sample(
            petri=petri,
            kod=params["kod"],
            baglam=baglam,
            lokasyon=params["lokasyon"],
            notlar=params["notlar"],
            cryoprotectant=params["cryoprotectant"],
            vial_count=params["vial_count"],
            storage_environment=params["storage_environment"],
        )
        self.proje.setdefault("ornekler", []).append(sample_dict)
        petri.setdefault("cryo_sample_ids", []).append(sample_dict["id"])
        petri["status"] = "CRYO_ARCHIVED"

        _defter_kaydi_ekle(self.deney, defter_metni, self._kullanici_adi())
        if self.on_defter_ekle is not None:
            self.on_defter_ekle()

        self._kaydet("PETRI_CRYO", f"Petri cryo stoğa alındı: {petri.get('code', '')} -> {params['kod']}", params["kod"])
        self._listele()

    def _ac_soy_agaci(self, petri: dict[str, Any]) -> None:
        dlg = SoyAgaciDialog(petri, self._petri_listesi(), parent=self)
        dlg.exec_()
