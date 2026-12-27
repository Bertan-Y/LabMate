import os
import json
import time
import hmac
import hashlib
import base64
import threading
import keyring
from PyQt5.QtWidgets import QDialog, QVBoxLayout, QLabel, QLineEdit, QPushButton, QHBoxLayout, QMessageBox
from PyQt5.QtCore import Qt

# LabMate's existing encryption module
from encryption import EncryptionManager

class LocalKeyringManager:
    """PMK'leri bulut yerine yerel OS Keyring'de saklayan sarmalayıcı (wrapper)."""
    def __init__(self, service_name="LabMate"):
        self.service_name = service_name

    def sync_pmk(self, project_id: str, pmk: bytes):
        """PMK'yi yerel keyring'e kaydeder."""
        keyring.set_password(self.service_name, project_id, pmk.hex())

    def get_pmk(self, project_id: str) -> bytes:
        """Yerel keyring'den PMK'yi okur."""
        hex_str = keyring.get_password(self.service_name, project_id)
        return bytes.fromhex(hex_str) if hex_str else None

    # Bulut senkronizasyonu arayüzünü taklit eden dummy method (geriye dönük uyumluluk)
    def _get_sync_file_id(self):
        return None
    def _read_sync_file(self, file_id):
        return {}


class AuditTrailLogger:
    """I/O ve analiz işlemlerini kriptografik olarak kaydeden denetim izi sınıfı."""
    GENESIS_HASH = "0" * 64

    def __init__(self, log_dir, pmk):
        self.log_path = os.path.join(log_dir, "audit_log.json.enc")
        self.pmk = pmk
        self._lock = threading.RLock()
        self._last_hash = self._load_last_hash()

    def _decode_record_line(self, line: str) -> dict | None:
        """Tek bir log satırını çözüp JSON sözlüğüne dönüştürür."""
        line = (line or "").strip()
        if not line:
            return None
        try:
            if line.startswith("UNENCRYPTED:"):
                raw_record = base64.b64decode(line[len("UNENCRYPTED:"):]).decode("utf-8")
            elif self.pmk:
                enc_bytes = base64.b64decode(line)
                raw_record = EncryptionManager.decrypt_data(self.pmk, enc_bytes).decode("utf-8")
            else:
                return None
            rec = json.loads(raw_record)
            return rec if isinstance(rec, dict) else None
        except Exception:
            return None

    def _load_last_hash(self) -> str:
        """Mevcut log dosyasındaki son kaydın hash değerini okur (yoksa GENESIS_HASH)."""
        if not os.path.exists(self.log_path):
            return self.GENESIS_HASH
        try:
            with open(self.log_path, "r", encoding="utf-8") as f:
                lines = [ln.strip() for ln in f if ln.strip()]
            for line in reversed(lines):
                rec = self._decode_record_line(line)
                if rec and isinstance(rec.get("hash"), str) and rec["hash"]:
                    return rec["hash"]
        except Exception:
            pass
        return self.GENESIS_HASH

    def read_logs(self) -> list:
        """Tüm denetim kayıtlarını çözerek geriye dönük uyumlu şekilde listeler."""
        with self._lock:
            if not os.path.exists(self.log_path):
                return []
            records = []
            try:
                with open(self.log_path, "r", encoding="utf-8") as f:
                    for line in f:
                        rec = self._decode_record_line(line)
                        if rec is not None:
                            records.append(rec)
            except Exception:
                pass
            return records

    def verify_chain(self) -> bool:
        """Kayıt zincirinin bütünlüğünü doğrular (eski prev_hash'siz kayıtlarla uyumludur)."""
        with self._lock:
            records = self.read_logs()
            expected_prev = self.GENESIS_HASH
            for rec in records:
                raw_entry = rec.get("data", "")
                rec_hash = str(rec.get("hash", ""))
                if not isinstance(raw_entry, str) or not rec_hash:
                    return False
                if "prev_hash" in rec:
                    prev_h = str(rec.get("prev_hash", ""))
                    if not hmac.compare_digest(prev_h, expected_prev):
                        return False
                    calc_hash = hashlib.sha256(f"{prev_h}:{raw_entry}".encode("utf-8")).hexdigest()
                else:
                    # Geriye dönük uyumluluk: prev_hash olmayan eski kayıtlar
                    calc_hash = hashlib.sha256(raw_entry.encode("utf-8")).hexdigest()
                if not hmac.compare_digest(calc_hash, rec_hash):
                    return False
                expected_prev = rec_hash
            return True

    def log_action(self, action_type: str, user: str, details: str):
        """Append-only bir şekilde önceki kaydın hash'ini zincirleyerek log ekler."""
        with self._lock:
            timestamp = time.time()
            # Kayıt içeriği
            entry_data = {
                "action": action_type,
                "user": user,
                "time": timestamp,
                "details": details
            }
            raw_entry = json.dumps(entry_data, ensure_ascii=False)
            prev_hash = self._last_hash

            # Zincirlenmiş SHA-256 Hash (prev_hash + raw_entry)
            entry_hash = hashlib.sha256(f"{prev_hash}:{raw_entry}".encode('utf-8')).hexdigest()

            # Nihai zarf (geriye dönük uyumlu alanlar + prev_hash)
            record = json.dumps({
                "hash": entry_hash,
                "prev_hash": prev_hash,
                "data": raw_entry
            }, ensure_ascii=False)

            # Kaydı PMK ile şifrele
            if self.pmk:
                enc_record = EncryptionManager.encrypt_data(self.pmk, record.encode('utf-8'))
                b64_record = base64.b64encode(enc_record).decode('utf-8')
            else:
                # Şifresiz projeler için Base64 kodlama (görünürlüğe karşı basit perdeleme)
                b64_record = "UNENCRYPTED:" + base64.b64encode(record.encode('utf-8')).decode('utf-8')

            os.makedirs(os.path.dirname(os.path.abspath(self.log_path)), exist_ok=True)
            # Append-only (Sadece Ekle) yazma modu
            with open(self.log_path, "a", encoding="utf-8") as f:
                f.write(b64_record + "\n")
            self._last_hash = entry_hash


class CFR21_SignatureDialog(QDialog):
    """Kritik işlemlerde 21 CFR Part 11 uyumlu elektronik imza (parola) isteyen dialog."""
    def __init__(self, action_desc, app_settings, save_settings_cb, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Elektronik İmza (21 CFR Part 11)")
        self.setModal(True)
        self.setFixedSize(420, 220)
        self.app_settings = app_settings
        self.save_settings_cb = save_settings_cb
        
        lay = QVBoxLayout(self)
        
        lbl_info = QLabel(f"<b>Kritik İşlem:</b> {action_desc}")
        lbl_info.setWordWrap(True)
        lay.addWidget(lbl_info)
        
        # Eğer master_password belirlenmemişse, kullanıcıyı bilgilendir
        if not self.app_settings.get("master_password_hash"):
            lbl_desc = QLabel("İlk kullanım: Lütfen bu tür işlemler için kullanacağınız bir <b>Uygulama Parolası (İmza)</b> belirleyin:")
            self.is_setup = True
        else:
            lbl_desc = QLabel("İşlemi onaylamak için lütfen <b>Elektronik İmzanızı (Uygulama Parolası)</b> girin:")
            self.is_setup = False
            
        lbl_desc.setWordWrap(True)
        lay.addWidget(lbl_desc)
        
        self.ent_pw = QLineEdit()
        self.ent_pw.setEchoMode(QLineEdit.Password)
        self.ent_pw.setStyleSheet("padding: 8px; font-size: 14px;")
        lay.addWidget(self.ent_pw)
        
        btn_box = QHBoxLayout()
        self.btn_cancel = QPushButton("İptal")
        self.btn_cancel.clicked.connect(self.reject)
        
        self.btn_ok = QPushButton("İmzala ve Onayla")
        self.btn_ok.setStyleSheet("background-color: #00d4aa; color: #0b0f19; font-weight: bold;")
        self.btn_ok.clicked.connect(self._verify)
        
        btn_box.addWidget(self.btn_cancel)
        btn_box.addWidget(self.btn_ok)
        lay.addLayout(btn_box)

    def _verify(self):
        pw = self.ent_pw.text()
        if not pw:
            QMessageBox.warning(self, "Hata", "Parola boş olamaz!")
            return
            
        pw_hash = hashlib.sha256(pw.encode('utf-8')).hexdigest()
        
        if self.is_setup:
            # Yeni parola belirleme
            self.app_settings["master_password_hash"] = pw_hash
            self.save_settings_cb(self.app_settings)
            QMessageBox.information(self, "Başarılı", "Elektronik imzanız ayarlandı. İşlem onaylandı.")
            self.accept()
        else:
            # Doğrulama (sabit zamanlı karşılaştırma)
            stored_hash = str(self.app_settings.get("master_password_hash") or "")
            if stored_hash and hmac.compare_digest(pw_hash, stored_hash):
                self.accept()
            else:
                QMessageBox.warning(self, "Hata", "Geçersiz Elektronik İmza! İşlem reddedildi.")
