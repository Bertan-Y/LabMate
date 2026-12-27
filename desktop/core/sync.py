# -*- coding: utf-8 -*-
from PyQt5.QtCore import QThread, pyqtSignal

class BackgroundSyncManager(QThread):
    sync_completed_signal = pyqtSignal(dict)
    
    def __init__(self, app):
        super().__init__()
        self.app = app
        self.running = True
        self.pause_flag = False
        import threading
        self.trigger_event = threading.Event()
        
    def trigger_scan(self):
        self.trigger_event.set()

    def stop(self):
        self.running = False
        self.trigger_event.set()
        self.wait(1000)

    def run(self):
        import datetime, os, time
        while self.running:
            self.trigger_event.wait(timeout=30.0) # Check periodically or when triggered
            self.trigger_event.clear()
            
            if self.pause_flag or not getattr(self.app, 'drive', None) or not getattr(self.app.drive, 'service', None):
                continue
                
            self._scan_all_projects()

    def _scan_all_projects(self):
        import datetime, os
        from core.drive import apply_cloud_mtime, wants_local_copy
        all_files = []
        for pid, p in list(self.app.projeler.items()):
            for entry in p.get("dosyalar", []):
                if entry.get("type") == "file":
                    all_files.append((p, entry))
                    
        def get_date(item):
            val = item[1].get("last_opened_at")
            return val if val else ""
        all_files.sort(key=get_date, reverse=True)
        
        for p, entry in all_files:
            if self.pause_flag or not self.running: return
            
            last_opened = entry.get("last_opened_at")
            if last_opened and entry.get("storage_policy", "AUTO") == "AUTO" and not entry.get("is_evicted", False):
                try:
                    dt = datetime.datetime.fromisoformat(last_opened)
                    if (datetime.datetime.now() - dt).days >= 3:
                        local_path = entry.get("path")
                        if local_path and os.path.exists(local_path):
                            os.remove(local_path)
                            entry["is_evicted"] = True
                            self.app.log_ekle(f"[Auto-Tiering] Dosya buluta taşındı (3 gün kuralı): {entry.get('name')}")
                            self.sync_completed_signal.emit(p)
                            continue
                except Exception as e:
                    if hasattr(self.app, "log_ekle"):
                        self.app.log_ekle(f"[Auto-Tiering] Hata: {e}")

            if self.pause_flag: return
            
            did = entry.get("drive_id")
            if not did:
                continue
            # ── Bulut-bağımlı varsayılan (v0.9) ──
            # İşaretsiz (AUTO) dosya arka planda ASLA bayt indirmez:
            #  - yerel yoksa: bulutta kalır (listeden görünür)
            #  - yerel varsa: bulut→yerel pull YOK; sadece yerel daha
            #    yeniyse push (yükleme, indirme değil)
            # Tıklama / open_file_by_id gerektiğinde indirir.
            # Sadece açıkça yerel/işaretli girdiler (FORCE_LOCAL/LOCAL veya
            # yerel/indir/pin bayrakları) arka planda senkronlanır.
            marked_local = wants_local_copy(entry)
            if entry.get("is_evicted", False) and not marked_local:
                continue

            local_path = entry.get("path")
            if not local_path or not os.path.exists(local_path):
                # Yerel olmayan dosya: SADECE işaretsiz değilse indir.
                if not marked_local:
                    # Bulut-bağımlı — indirme yok, bulutta bırak.
                    continue
                # ── Faz 5.5 madde 5 + yabanci path fix ──
                # Pull ile gelen path baska makineninki olabilir
                # (C:\\Users\\Eren\\...) — onu yazma hedefi olarak KULLANMA;
                # uploads altina indir ve entry.path'i guncelle.
                try:
                    if entry.get("type", "file") != "file":
                        continue
                    from core.drive import local_cache_target
                    from importlib import import_module as _im
                    _uploads = _im("import").UPLOADS_DIR
                    target = local_cache_target(local_path, entry.get("name"), _uploads)
                    data = self.app.drive.download_file_head(did)
                    if not data:
                        continue
                    parent_dir = os.path.dirname(target)
                    if parent_dir:
                        os.makedirs(parent_dir, exist_ok=True)
                    with open(target, "wb") as f:
                        f.write(data)
                    # cloud mtime koru: yoksa yerel "daha yeni" görünüp
                    # hemen 'Yerel sürüm buluta yükleniyor' döngüsüne girilir.
                    try:
                        meta = self.app.drive.get_file_metadata(did, fields="id, modifiedTime")
                        if meta and isinstance(meta, dict):
                            apply_cloud_mtime(target, meta.get("modifiedTime"))
                    except Exception as e:
                        if hasattr(self.app, "log_ekle"):
                            self.app.log_ekle(f"[Sync-Bg] Mtime uygulama hatası ({entry.get('name')}): {e}")
                    entry["path"] = target
                    entry["is_evicted"] = False
                    self.app.log_ekle(f"[Sync-Bg] Yerel olmayan dosya Drive'dan indirildi: {entry.get('name')}")
                    self.sync_completed_signal.emit(p)
                except Exception as e:
                    if hasattr(self.app, "log_ekle"):
                        self.app.log_ekle(f"[Sync-Bg] Dosya indirme hatası ({entry.get('name')}): {e}")
                continue

            # İşaretsiz + yerel kopya VAR → buluttan çekme (download) YOK.
            # Sadece yerel daha yeniyse push; cloud newer ise bekle
            # (tıklama/open yeniler; içerik indirmez).
            if not marked_local:
                try:
                    meta = self.app.drive.get_file_metadata(did, fields="id, modifiedTime")
                    if not meta or "modifiedTime" not in meta:
                        continue
                    cloud_dt = datetime.datetime.strptime(meta["modifiedTime"].replace('Z',''), "%Y-%m-%dT%H:%M:%S.%f" if '.' in meta["modifiedTime"] else "%Y-%m-%dT%H:%M:%S")
                    local_dt = datetime.datetime.fromtimestamp(os.path.getmtime(local_path), datetime.timezone.utc).replace(tzinfo=None)
                    if (cloud_dt - local_dt).total_seconds() < -10:
                        self.app.log_ekle(f"[Sync-Bg] Yerel sürüm buluta yükleniyor: {entry.get('name')}")
                        self.app.drive.update_file_head(did, local_path)
                except Exception as e:
                    if hasattr(self.app, "log_ekle"):
                        self.app.log_ekle(f"[Sync-Bg] Buluta yükleme hatası ({entry.get('name')}): {e}")
                continue

            try:
                meta = self.app.drive.get_file_metadata(did, fields="id, modifiedTime")
                if not meta or "modifiedTime" not in meta: continue
                
                cloud_dt = datetime.datetime.strptime(meta["modifiedTime"].replace('Z',''), "%Y-%m-%dT%H:%M:%S.%f" if '.' in meta["modifiedTime"] else "%Y-%m-%dT%H:%M:%S")
                local_dt = datetime.datetime.fromtimestamp(os.path.getmtime(local_path), datetime.timezone.utc).replace(tzinfo=None)
                
                diff = (cloud_dt - local_dt).total_seconds()
                if diff > 10:
                    self.app.log_ekle(f"[Sync-Bg] Buluttan güncel sürüm iniyor: {entry.get('name')}")
                    data = self.app.drive.download_file_head(did)
                    if data:
                        with open(local_path, "wb") as f: f.write(data)
                        apply_cloud_mtime(local_path, meta["modifiedTime"])
                elif diff < -10:
                    # Yerel daha yeni → push. diff, indirmelerde cloud
                    # modifiedTime ile eşitlendiği için buraya düşmek ya
                    # kullanıcının düzenlemesi ya da işaretli yerel girdidir.
                    self.app.log_ekle(f"[Sync-Bg] Yerel sürüm buluta yükleniyor: {entry.get('name')}")
                    self.app.drive.update_file_head(did, local_path)
                    
            except Exception as e:
                if hasattr(self.app, "log_ekle"):
                    self.app.log_ekle(f"[Sync-Bg] Senkronizasyon hatası ({entry.get('name')}): {e}")
