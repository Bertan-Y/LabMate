# -*- coding: utf-8 -*-
from PyQt5.QtCore import QThread, pyqtSignal

class RAGIndexerThread(QThread):
    progress = pyqtSignal(str)
    finished_indexing = pyqtSignal(bool, str, object, dict)

    def __init__(self, parent_app, p_data, f_path):
        super().__init__()
        self.parent_app = parent_app
        self.p_data = p_data
        self.f_path = f_path
        
    def run(self):
        try:
            self.parent_app.labmate_engine.rag.set_project(self.p_data.get('id', 'global'))
            def prog_cb(msg): self.progress.emit(msg)
            
            import os
            self.parent_app.labmate_engine.rag.add_file(
                self.f_path, 
                ai_runner=self.parent_app.labmate_engine.fast_runner,
                progress_callback=prog_cb
            )
            
            if self.f_path not in self.p_data.setdefault("indexed_files", []): 
                self.p_data["indexed_files"].append(self.f_path)
            
            self.finished_indexing.emit(True, os.path.basename(self.f_path), self, self.p_data)
        except Exception as e:
            self.finished_indexing.emit(False, str(e), self, self.p_data)

