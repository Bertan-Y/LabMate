# -*- coding: utf-8 -*-
"""LabMate — haricı editör dosya monitörü (core.monitor)."""
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})

# ══════════════════════════════════════════════════════════════════════════════
#  HARİCİ EDİTÖR MONİTÖRÜ (WYSIWYG YERİNE OS NATIVE)
# ══════════════════════════════════════════════════════════════════════════════
class ExternalAppMonitor(QObject):
    file_saved = pyqtSignal(str, str, bytes)

    def __init__(self, parent=None):
        super().__init__(parent)
        self.watcher = QFileSystemWatcher(self)
        self.watcher.fileChanged.connect(self._on_file_changed)
        self.active_monitors = {}

    def open_external(self, project_id, file_id, original_name, encrypted_data, pmk):
        try:
            from encryption import EncryptionManager
            decrypted_data = EncryptionManager.decrypt_data(pmk, encrypted_data)
        except Exception as e:
            print(f"[Monitör] Çözme hatası: {e}")
            return False

        import tempfile, uuid
        temp_dir = os.path.join(tempfile.gettempdir(), f".labmate_{uuid.uuid4().hex[:8]}")
        os.makedirs(temp_dir, exist_ok=True)
        
        if IS_WINDOWS:
            import ctypes
            FILE_ATTRIBUTE_HIDDEN = 0x02
            ctypes.windll.kernel32.SetFileAttributesW(temp_dir, FILE_ATTRIBUTE_HIDDEN)

        temp_path = os.path.join(temp_dir, original_name)
        
        with open(temp_path, "wb") as f:
            f.write(decrypted_data)
            
        self.active_monitors[temp_path] = {
            "project_id": project_id,
            "file_id": file_id,
            "pmk": pmk,
            "last_mtime": os.path.getmtime(temp_path)
        }
        self.watcher.addPath(temp_path)

        if IS_WINDOWS:
            os.startfile(temp_path)
        elif IS_MAC:
            import subprocess
            subprocess.Popen(["open", temp_path])
        else:
            import subprocess
            subprocess.Popen(["xdg-open", temp_path])
            
        return True

    def _on_file_changed(self, path):
        if path not in self.active_monitors:
            return
        if not os.path.exists(path):
            return

        current_mtime = os.path.getmtime(path)
        info = self.active_monitors[path]
        if current_mtime <= info["last_mtime"]:
            return
        
        def _bg_process():
            import time
            try:
                time.sleep(0.5)
                with open(path, "rb") as f:
                    new_data = f.read()
            except PermissionError:
                return

            info["last_mtime"] = current_mtime

            from encryption import EncryptionManager
            encrypted_data = EncryptionManager.encrypt_data(info["pmk"], new_data)
            self.file_saved.emit(info["project_id"], info["file_id"], encrypted_data)
            
        import threading
        threading.Thread(target=_bg_process, daemon=True).start()

    def secure_cleanup(self):
        for path in list(self.active_monitors.keys()):
            self._secure_delete(path)
            try:
                os.rmdir(os.path.dirname(path))
            except:
                pass
        self.active_monitors.clear()

    def _secure_delete(self, path):
        if not os.path.exists(path):
            return
        try:
            self.watcher.removePath(path)
            file_size = os.path.getsize(path)
            with open(path, "wb") as f:
                f.write(b'\x00' * file_size)
            os.remove(path)
        except Exception as e:
            print(f"[Monitör] Güvenli silme hatası ({path}): {e}")
