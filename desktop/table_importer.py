# -*- coding: utf-8 -*-
r"""
LabMate Excel & CSV Tablo Sihirbazı (table_importer.py)
-------------------------------------------------------
Bu modül, Excel (.xlsx, .xls), CSV veya panoya kopyalanmış sekmelerle ayrılmış
tablo verilerini akademik yayın standartlarına uygun, booktabs (\toprule, \midrule,
\bottomrule) destekli LaTeX tablo bloklarına dönüştürür.
"""

import os
import csv
from PyQt5.QtCore import Qt
from PyQt5.QtWidgets import (
    QDialog, QVBoxLayout, QHBoxLayout, QPushButton, QTableWidget,
    QTableWidgetItem, QHeaderView, QLabel, QLineEdit, QCheckBox,
    QFileDialog, QMessageBox, QGroupBox, QComboBox
)


class ExcelTableImporterDialog(QDialog):
    """
    Tablo verilerini yükleyip canlı önizleme sunan ve bilimsel booktabs
    formatında LaTeX kodu üreten görsel iletişim penceresi.
    """
    def __init__(self, parent=None):
        super().__init__(parent)
        self.latex_code = ""
        self.init_ui()

    def init_ui(self):
        self.setWindowTitle("Excel / CSV -> LaTeX Akıllı Tablo Dönüştürücü (booktabs)")
        self.resize(750, 520)

        layout = QVBoxLayout(self)

        # Üst Araçlar: Dosya Yükle / Yapıştır
        top_layout = QHBoxLayout()
        self.btn_load_csv = QPushButton("CSV Dosyası Yükle 📂")
        self.btn_load_csv.clicked.connect(self.load_csv_file)

        self.btn_paste = QPushButton("Panodan Yapıştır 📋")
        self.btn_paste.clicked.connect(self.paste_from_clipboard)

        self.btn_add_row = QPushButton("+ Satır Ekle")
        self.btn_add_row.clicked.connect(lambda: self.table.setRowCount(self.table.rowCount() + 1))

        self.btn_add_col = QPushButton("+ Sütun Ekle")
        self.btn_add_col.clicked.connect(lambda: self.table.setColumnCount(self.table.columnCount() + 1))

        top_layout.addWidget(self.btn_load_csv)
        top_layout.addWidget(self.btn_paste)
        top_layout.addWidget(self.btn_add_row)
        top_layout.addWidget(self.btn_add_col)
        top_layout.addStretch()
        layout.addLayout(top_layout)

        # Tablo Izgarası (Varsayılan 3x3)
        self.table = QTableWidget(4, 3)
        self.table.horizontalHeader().setSectionResizeMode(QHeaderView.Stretch)
        # Varsayılan örnek veriler
        sample_data = [
            ["Parametre", "Kontrol Grubu", "Deney Grubu"],
            ["Sıcaklık (°C)", "24.5 ± 0.2", "38.2 ± 0.4"],
            ["Basınç (kPa)", "101.3", "145.8"],
            ["Verim (%)", "68.4", "94.7"]
        ]
        for r, row in enumerate(sample_data):
            for c, val in enumerate(row):
                self.table.setItem(r, c, QTableWidgetItem(val))

        layout.addWidget(self.table)

        # Alt Ayarlar (Başlık, Label, booktabs, hizalama)
        settings_group = QGroupBox("LaTeX Tablo Ayarları")
        settings_layout = QVBoxLayout(settings_group)

        row1 = QHBoxLayout()
        row1.addWidget(QLabel("Tablo Başlığı (Caption):"))
        self.input_caption = QLineEdit("Deney ve Kontrol Gruplarının Karşılaştırmalı Analizi")
        row1.addWidget(self.input_caption)

        row1.addWidget(QLabel("Etiket (Label):"))
        self.input_label = QLineEdit("tab:deney_sonuclari")
        row1.addWidget(self.input_label)
        settings_layout.addLayout(row1)

        row2 = QHBoxLayout()
        self.chk_booktabs = QCheckBox("Akademik booktabs kullan (\\toprule, \\midrule, \\bottomrule)")
        self.chk_booktabs.setChecked(True)
        row2.addWidget(self.chk_booktabs)

        self.chk_centering = QCheckBox("\\centering uygula")
        self.chk_centering.setChecked(True)
        row2.addWidget(self.chk_centering)

        row2.addWidget(QLabel("Hizalama:"))
        self.combo_align = QComboBox()
        self.combo_align.addItems(["l c c (Sol, Orta, Orta)", "c c c (Tümü Orta)", "l l l (Tümü Sol)", "r r r (Tümü Sağ)"])
        row2.addWidget(self.combo_align)
        row2.addStretch()
        settings_layout.addLayout(row2)

        layout.addWidget(settings_group)

        # Butonlar
        bottom_layout = QHBoxLayout()
        bottom_layout.addStretch()

        btn_cancel = QPushButton("İptal")
        btn_cancel.clicked.connect(self.reject)

        btn_insert = QPushButton("LaTeX Tablosunu Ekle")
        btn_insert.setDefault(True)
        btn_insert.setStyleSheet("background-color: #0d6efd; color: white; font-weight: bold; padding: 7px 18px;")
        btn_insert.clicked.connect(self.generate_and_accept)

        bottom_layout.addWidget(btn_cancel)
        bottom_layout.addWidget(btn_insert)
        layout.addLayout(bottom_layout)

    def load_csv_file(self):
        file_path, _ = QFileDialog.getOpenFileName(
            self, "CSV veya TSV Dosyası Seç", "", "CSV Dosyaları (*.csv *.tsv *.txt);;Tüm Dosyalar (*)"
        )
        if not file_path:
            return

        try:
            with open(file_path, "r", encoding="utf-8-sig") as f:
                reader = csv.reader(f)
                rows = list(reader)

            if rows:
                self.table.setRowCount(len(rows))
                self.table.setColumnCount(max(len(r) for r in rows))
                for r_idx, row in enumerate(rows):
                    for c_idx, val in enumerate(row):
                        self.table.setItem(r_idx, c_idx, QTableWidgetItem(str(val).strip()))
        except Exception as e:
            QMessageBox.warning(self, "Dosya Okuma Hatası", f"CSV okunamadı:\n{e}")

    def paste_from_clipboard(self):
        clipboard = self.table.clipboard()
        if not clipboard:
            return
        text = clipboard.text()
        if not text:
            return

        lines = [line.split("\t") for line in text.splitlines() if line.strip()]
        if lines:
            self.table.setRowCount(len(lines))
            self.table.setColumnCount(max(len(r) for r in lines))
            for r_idx, row in enumerate(lines):
                for c_idx, val in enumerate(row):
                    self.table.setItem(r_idx, c_idx, QTableWidgetItem(str(val).strip()))

    @staticmethod
    def _escape_latex(text: str) -> str:
        """LaTeX özel karakterlerini güvenli şekilde escape eder."""
        if not text:
            return ""
        bs_placeholder = "\x00LATEXBACKSLASH\x00"
        text = str(text).replace("\\", bs_placeholder)
        specials = {
            '&': r'\&',
            '%': r'\%',
            '$': r'\$',
            '#': r'\#',
            '_': r'\_',
            '{': r'\{',
            '}': r'\}',
            '~': r'\textasciitilde{}',
            '^': r'\textasciicircum{}',
        }
        for char, replacement in specials.items():
            text = text.replace(char, replacement)
        return text.replace(bs_placeholder, r'\textbackslash{}')

    def generate_and_accept(self):
        rows = self.table.rowCount()
        cols = self.table.columnCount()

        if rows == 0 or cols == 0:
            QMessageBox.warning(self, "Boş Tablo", "Lütfen tabloya veri girin.")
            return

        align_choice = self.combo_align.currentText().split(" ")[0]
        # Sütun sayısına uygun hale getir
        col_align = " ".join([align_choice[-1] if i > 0 else align_choice[0] for i in range(cols)])

        use_booktabs = self.chk_booktabs.isChecked()
        use_centering = self.chk_centering.isChecked()
        esc = self._escape_latex

        lines = []
        lines.append("\\begin{table}[htbp]")
        if use_centering:
            lines.append("  \\centering")
        if self.input_caption.text().strip():
            lines.append(f"  \\caption{{{esc(self.input_caption.text().strip())}}}")
        if self.input_label.text().strip():
            lines.append(f"  \\label{{{esc(self.input_label.text().strip())}}}")

        lines.append(f"  \\begin{{tabular}}{{{col_align}}}")
        if use_booktabs:
            lines.append("    \\toprule")
        else:
            lines.append("    \\hline")

        for r in range(rows):
            row_vals = []
            for c in range(cols):
                item = self.table.item(r, c)
                row_vals.append(esc(item.text().strip()) if item else "")
            lines.append("    " + " & ".join(row_vals) + " \\\\")

            if r == 0:
                if use_booktabs:
                    lines.append("    \\midrule")
                else:
                    lines.append("    \\hline")

        if use_booktabs:
            lines.append("    \\bottomrule")
        else:
            lines.append("    \\hline")

        lines.append("  \\end{tabular}")
        lines.append("\\end{table}")

        self.latex_code = "\n".join(lines)
        self.accept()

    def get_latex_table(self) -> str:
        return self.latex_code
