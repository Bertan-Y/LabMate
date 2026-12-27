import os
import json
import secrets
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.kdf.pbkdf2 import PBKDF2HMAC

class EncryptionManager:
    """AES-256-GCM şifreleme/çözme, CSPRNG OTP üretimi ve Key Wrapping işlemleri."""
    
    @staticmethod
    def generate_pmk() -> bytes:
        return AESGCM.generate_key(bit_length=256)
        
    @staticmethod
    def generate_otp() -> str:
        # CSPRNG ile 12 karakterli tek kullanımlık şifre
        return secrets.token_urlsafe(9)
        
    @staticmethod
    def derive_key_from_otp(otp: str, salt: bytes) -> bytes:
        kdf = PBKDF2HMAC(
            algorithm=hashes.SHA256(),
            length=32,
            salt=salt,
            iterations=100000,
        )
        return kdf.derive(otp.encode())

    @staticmethod
    def encrypt_data(pmk: bytes, data: bytes) -> bytes:
        aesgcm = AESGCM(pmk)
        nonce = os.urandom(12)
        return nonce + aesgcm.encrypt(nonce, data, None)

    @staticmethod
    def decrypt_data(pmk: bytes, encrypted_data: bytes) -> bytes:
        aesgcm = AESGCM(pmk)
        nonce, ciphertext = encrypted_data[:12], encrypted_data[12:]
        return aesgcm.decrypt(nonce, ciphertext, None)

    @classmethod
    def wrap_key(cls, pmk: bytes, otp: str) -> dict:
        """PMK'yi OTP ile şifreleyerek envelope oluşturur."""
        salt = os.urandom(16)
        wrapping_key = cls.derive_key_from_otp(otp, salt)
        aesgcm = AESGCM(wrapping_key)
        nonce = os.urandom(12)
        wrapped_pmk = aesgcm.encrypt(nonce, pmk, None)
        return {
            "salt": salt.hex(),
            "nonce": nonce.hex(),
            "wrapped_pmk": wrapped_pmk.hex()
        }

    @classmethod
    def unwrap_key(cls, envelope: dict, otp: str) -> bytes:
        """OTP kullanarak envelope içerisinden PMK'yi çıkarır."""
        salt = bytes.fromhex(envelope["salt"])
        nonce = bytes.fromhex(envelope["nonce"])
        wrapped_pmk = bytes.fromhex(envelope["wrapped_pmk"])
        wrapping_key = cls.derive_key_from_otp(otp, salt)
        aesgcm = AESGCM(wrapping_key)
        return aesgcm.decrypt(nonce, wrapped_pmk, None)

    @staticmethod
    def derive_key_argon2(password: str, salt: bytes) -> bytes:
        """Argon2id ile AES-256 (32 byte) master key türetir (Android ile birebir uyumlu)"""
        import argon2
        from argon2.low_level import hash_secret_raw, Type
        
        return hash_secret_raw(
            secret=password.encode('utf-8'),
            salt=salt,
            time_cost=3,         # iterations
            memory_cost=16384,   # 16 MB
            parallelism=1,       # threads
            hash_len=32,         # 32 bytes AES key
            type=Type.ID
        )

    @classmethod
    def encrypt_with_password(cls, data: bytes, password: str) -> str:
        """Android uyumlu: [16B Salt] + [12B Nonce] + [AES-GCM Çıktısı (Cipher+Tag)] => Base64"""
        salt = os.urandom(16)
        key = cls.derive_key_argon2(password, salt)
        
        aesgcm = AESGCM(key)
        nonce = os.urandom(12)
        encrypted_data = aesgcm.encrypt(nonce, data, None)
        
        combined = salt + nonce + encrypted_data
        import base64
        return base64.b64encode(combined).decode('utf-8')

    @classmethod
    def decrypt_with_password(cls, encrypted_b64: str, password: str) -> bytes:
        """Android uyumlu: Base64 -> [16B Salt] + [12B Nonce] + [Cipher+Tag]"""
        import base64
        import binascii
        if not encrypted_b64 or not isinstance(encrypted_b64, (str, bytes)):
            raise ValueError("Geçersiz veya bozuk şifreli veri")
        if password is None or not isinstance(password, str):
            raise ValueError("Geçersiz veya bozuk şifreli veri")

        b64_input = encrypted_b64.strip() if isinstance(encrypted_b64, str) else encrypted_b64.strip()
        if not b64_input:
            raise ValueError("Geçersiz veya bozuk şifreli veri")

        try:
            combined = base64.b64decode(b64_input, validate=True)
        except (binascii.Error, ValueError, TypeError) as exc:
            raise ValueError("Geçersiz veya bozuk şifreli veri") from exc

        # 16B Salt + 12B Nonce + en az 16B AES-GCM Auth Tag = 44 byte
        if len(combined) < 44:
            raise ValueError("Geçersiz veya bozuk şifreli veri")

        salt = combined[:16]
        nonce = combined[16:28]
        encrypted_data = combined[28:]

        try:
            key = cls.derive_key_argon2(password, salt)
        except Exception as exc:
            raise ValueError("Geçersiz veya bozuk şifreli veri") from exc

        aesgcm = AESGCM(key)
        return aesgcm.decrypt(nonce, encrypted_data, None)


class CloudKeySyncManager:
    """Google Drive appDataFolder üzerinde keys_sync.json yönetimini sağlar."""
    
    def __init__(self, drive_service, drive_manager=None):
        self.service = drive_service
        self.drive_manager = drive_manager

    def _get_sync_file_id(self) -> str:
        req = self.service.files().list(
            spaces='appDataFolder',
            q="name='keys_sync.json'",
            fields="files(id)"
        )
        if self.drive_manager:
            res = self.drive_manager._execute_with_timeout(req, timeout_seconds=15)
        else:
            res = req.execute()
        files = (res or {}).get("files", [])
        return files[0]["id"] if files else None

    def sync_pmk(self, project_id: str, pmk: bytes):
        """Yerel PMK'yi appDataFolder'a eşitler."""
        file_id = self._get_sync_file_id()
        keys_data = self._read_sync_file(file_id) if file_id else {}
        keys_data[project_id] = pmk.hex()
        
        from googleapiclient.http import MediaIoBaseUpload
        import io
        media = MediaIoBaseUpload(io.BytesIO(json.dumps(keys_data).encode()), mimetype='application/json')
        
        if file_id:
            req = self.service.files().update(fileId=file_id, media_body=media)
            if self.drive_manager:
                self.drive_manager._execute_with_timeout(req, timeout_seconds=30)
            else:
                req.execute()
        else:
            req = self.service.files().create(
                body={'name': 'keys_sync.json', 'parents': ['appDataFolder']},
                media_body=media
            )
            if self.drive_manager:
                self.drive_manager._execute_with_timeout(req, timeout_seconds=30)
            else:
                req.execute()

    def get_pmk(self, project_id: str) -> bytes:
        """appDataFolder'dan PMK'yi çeker."""
        file_id = self._get_sync_file_id()
        if not file_id: return None
        keys_data = self._read_sync_file(file_id)
        pmk_hex = keys_data.get(project_id)
        return bytes.fromhex(pmk_hex) if pmk_hex else None

    def _read_sync_file(self, file_id: str) -> dict:
        request = self.service.files().get_media(fileId=file_id)
        import io
        from googleapiclient.http import MediaIoBaseDownload
        fh = io.BytesIO()
        downloader = MediaIoBaseDownload(fh, request)
        done = False
        while not done: _, done = downloader.next_chunk()
        return json.loads(fh.getvalue().decode())


class DriveIO_Wrapper:
    """Şifreli veya şifresiz dosya I/O işlemlerini yöneten sarmalayıcı."""
    
    def __init__(self, base_drive_logic, key_sync_manager, is_encrypted=True):
        self.base_drive = base_drive_logic
        self.key_sync = key_sync_manager
        self.is_encrypted = is_encrypted

    def read_file(self, project_id: str, file_id: str) -> bytes:
        raw_data = self.base_drive.download_file_bytes(file_id)
        if self.is_encrypted:
            pmk = self.key_sync.get_pmk(project_id)
            if not pmk: raise ValueError("PMK bulunamadı! Yöneticiden yeni şifre (OTP) isteyin.")
            return EncryptionManager.decrypt_data(pmk, raw_data)
        return raw_data

    def write_file(self, project_id: str, file_name: str, parent_id: str, data: bytes):
        if self.is_encrypted:
            pmk = self.key_sync.get_pmk(project_id)
            if not pmk:
                pmk = EncryptionManager.generate_pmk()
                self.key_sync.sync_pmk(project_id, pmk)
            data = EncryptionManager.encrypt_data(pmk, data)
        return self.base_drive.upload_file_bytes(file_name, parent_id, data)


class ShareProject_Flow:
    """Zarf şifreleme ve OTP tabanlı paylaşım akışı."""
    
    def __init__(self, drive_service, key_sync_manager, drive_manager=None):
        self.service = drive_service
        self.key_sync = key_sync_manager
        self.drive_manager = drive_manager

    def share_with_guest(self, project_id: str, project_folder_id: str, guest_email: str):
        otp = EncryptionManager.generate_otp()
        pmk = self.key_sync.get_pmk(project_id)
        if not pmk: raise Exception("Proje şifrelenmemiş veya PMK yok.")
        
        envelope = EncryptionManager.wrap_key(pmk, otp)
        envelope_name = f"{guest_email}.key"
        
        from googleapiclient.http import MediaIoBaseUpload
        import io
        media = MediaIoBaseUpload(io.BytesIO(json.dumps(envelope).encode()), mimetype='application/json')
        req = self.service.files().create(
            body={'name': envelope_name, 'parents': [project_folder_id]},
            media_body=media
        )
        if self.drive_manager:
            self.drive_manager._execute_with_timeout(req, timeout_seconds=30)
        else:
            req.execute()
        
        # Send OTP via Drive Email Invitation
        req2 = self.service.permissions().create(
            fileId=project_folder_id,
            body={"type": "user", "role": "writer", "emailAddress": guest_email},
            emailMessage=f"LabMate / MALI projesi sizinle paylaşıldı.\nProje Erişim Şifreniz (OTP): {otp}\nLütfen uygulamadaki 'Paylaşılan Projeye Katıl' ekranında bu şifreyi ve yukarıdaki Drive ID'sini kullanın.",
            sendNotificationEmail=True
        )
        if self.drive_manager:
            self.drive_manager._execute_with_timeout(req2, timeout_seconds=30)
        else:
            req2.execute()
        
        return otp

    def redeem_otp(self, project_id: str, envelope_file_id: str, otp: str):
        import io
        from googleapiclient.http import MediaIoBaseDownload
        request = self.service.files().get_media(fileId=envelope_file_id)
        fh = io.BytesIO()
        downloader = MediaIoBaseDownload(fh, request)
        done = False
        while not done: _, done = downloader.next_chunk()
        envelope = json.loads(fh.getvalue().decode())
        
        pmk = EncryptionManager.unwrap_key(envelope, otp)
        self.key_sync.sync_pmk(project_id, pmk)
        
        req = self.service.files().delete(fileId=envelope_file_id)
        if self.drive_manager:
            self.drive_manager._execute_with_timeout(req, timeout_seconds=30)
        else:
            req.execute()
        print("OTP başarıyla kullanıldı ve PMK senkronize edildi. (.key silindi)")


class EncryptionToggleHandler:
    """UI üzerinden şifreleme/çözme işlemlerini asenkron yürüten handler."""
    
    def __init__(self, drive_io, project_id, file_list):
        self.drive_io = drive_io
        self.project_id = project_id
        self.file_list = file_list

    async def run_batch_encryption(self):
        """Toggle On -> Mevcut tüm dosyaları şifrele."""
        import time
        self.drive_io.is_encrypted = True
        pmk = EncryptionManager.generate_pmk()
        self.drive_io.key_sync.sync_pmk(self.project_id, pmk)
        
        for f in self.file_list:
            raw_data = self.drive_io.base_drive.download_file_bytes(f["id"])
            self.drive_io.write_file(self.project_id, f["name"], f["parent"], raw_data)
            time.sleep(2)  # Dosyalar arası throttle — Drive quota koruması

    async def run_batch_decryption(self):
        """Toggle Off -> Mevcut tüm dosyaları çöz ve açık halde yaz, PMK'yi imha et."""
        import time
        pmk = self.drive_io.key_sync.get_pmk(self.project_id)
        if not pmk: return 
        self.drive_io.is_encrypted = True
        
        for f in self.file_list:
            decrypted_data = self.drive_io.read_file(self.project_id, f["id"])
            self.drive_io.base_drive.upload_file_bytes(f["name"], f["parent"], decrypted_data)
            time.sleep(2)  # Dosyalar arası throttle — Drive quota koruması
            
        self.drive_io.is_encrypted = False
        self._delete_pmk_from_appdata(self.project_id)
        
    def _delete_pmk_from_appdata(self, project_id):
        file_id = self.drive_io.key_sync._get_sync_file_id()
        if file_id:
            keys_data = self.drive_io.key_sync._read_sync_file(file_id)
            if project_id in keys_data:
                del keys_data[project_id]
                import io, json
                from googleapiclient.http import MediaIoBaseUpload
                media = MediaIoBaseUpload(io.BytesIO(json.dumps(keys_data).encode()), mimetype='application/json')
                req = self.drive_io.key_sync.service.files().update(fileId=file_id, media_body=media)
                if self.drive_io.key_sync.drive_manager:
                    self.drive_io.key_sync.drive_manager._execute_with_timeout(req, timeout_seconds=30)
                else:
                    req.execute()
