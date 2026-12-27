# -*- coding: utf-8 -*-
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
from core.dialogs_common import BaseDialog
from core.ui_kit import make_label

class MoveDialog(BaseDialog):
    """Dosya veya klasörü başka bir klasöre (veya projeye) taşımak için seçici."""

    def __init__(self, all_projects: dict, source_id: str, source_project_id: str, parent=None):
        super().__init__("Taşı", parent)
        self.resize(520, 440)
        self._result_pid  = source_project_id   # seçilen hedef proje id
        self._result_fid  = ""                  # seçilen hedef klasör id ("" = kök)
        self._header("Dosyayı / Klasörü Taşı", "Hedef konumu seçin")

        self.main_lay.addWidget(make_label("Hedef Proje ve Klasör:", bold=True))
        self.tree = QTreeWidget()
        self.tree.setColumnCount(1)
        self.tree.setHeaderHidden(True)
        self.tree.setAlternatingRowColors(True)
        self.main_lay.addWidget(self.tree, 1)

        # Tüm projeleri ve klasörlerini doldur
        for pid, proje in all_projects.items():
            prj_item = QTreeWidgetItem(self.tree, [f"{_ico('prj_root')}  {proje['ad']}  (Kök)"])
            prj_item.setData(0, Qt.UserRole, (pid, ""))   # (project_id, folder_id)
            self._fill_folders(proje.get("dosyalar", []), "", pid, prj_item, source_id)
            prj_item.setExpanded(True)

        self.tree.itemClicked.connect(self._on_select)
        self._btn_row("Taşı")

    def _fill_folders(self, dosyalar, parent_id, project_id, parent_item, source_id):
        for d in dosyalar:
            if d["type"] != "folder": continue
            if d.get("parent", "") != parent_id: continue
            if d["id"] == source_id: continue   # kendi üzerine taşımayı engelle
            child = QTreeWidgetItem(parent_item, [f"  📂  {d['name']}"])
            child.setData(0, Qt.UserRole, (project_id, d["id"]))
            self._fill_folders(dosyalar, d["id"], project_id, child, source_id)
            child.setExpanded(True)

    def _on_select(self, item, _col=0):
        pid, fid = item.data(0, Qt.UserRole)
        self._result_pid = pid
        self._result_fid = fid

    def get_target(self):
        """Seçilen (project_id, folder_id) çiftini döndürür."""
        return self._result_pid, self._result_fid
