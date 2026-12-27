# -*- coding: utf-8 -*-
"""
core/ai/key_vault.py — LabMate Darwin AI Güvenli API Anahtarı Kasası

Birincil depolama: OS Keyring (servis adı: "LabMate_Darwin_AI").
Yedek (fallback) depolama: AES-256-GCM ile şifrelenmiş yerel dosya
(`~/.mali/labmate/ai_vault.enc`, izin: 0o600, makineye özgü PBKDF2 anahtar türetimi).

API anahtarları hiçbir zaman düz metin olarak ayarlar.json veya disk dosyalarına yazılmaz.
"""

from __future__ import annotations

import getpass
import hashlib
import json
import os
import platform
import re
import tempfile
import threading
import uuid
from typing import Dict, Optional, Tuple

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.pbkdf2 import PBKDF2HMAC

try:
    import keyring
    from keyring.errors import PasswordDeleteError
except Exception:  # pragma: no cover - keyring kurulu değilse fallback devreye girer
    keyring = None
    PasswordDeleteError = Exception


SERVICE_NAME = "LabMate_Darwin_AI"
DEFAULT_VAULT_PATH = os.path.join(
    os.path.expanduser("~"), ".mali", "labmate", "ai_vault.enc"
)
_PROVIDER_RE = re.compile(r"^[a-zA-Z0-9._-]{1,64}$")
VALID_CHAT_BACKENDS: Tuple[str, ...] = ("auto", "darwin", "api")
_CFG_DARWIN_ENABLED = "__cfg_darwin_enabled"
_CFG_PREFERRED_CHAT_BACKEND = "__cfg_preferred_chat_backend"
_APP_PEPPER = b"LabMate_Darwin_AI_KeyVault_v1"
_SALT_LEN = 16
_NONCE_LEN = 12
_KDF_ITERATIONS = 200_000


class KeyVault:
    """API anahtarlarını Zero-Trust ilkeleriyle güvenli biçimde saklar."""

    def __init__(
        self,
        vault_path: Optional[str] = None,
        use_keyring: bool = True,
        service_name: str = SERVICE_NAME,
    ) -> None:
        self.vault_path = os.path.abspath(
            os.path.expanduser(vault_path or DEFAULT_VAULT_PATH)
        )
        self.use_keyring = bool(use_keyring)
        self.service_name = service_name or SERVICE_NAME
        self._lock = threading.RLock()

    # ── Doğrulama ve Maskeleme ──────────────────────────────────────────────

    @staticmethod
    def _validate_provider(provider: str) -> str:
        if not isinstance(provider, str):
            raise ValueError("Sağlayıcı adı metin olmalıdır.")
        cleaned = provider.strip().lower()
        if not _PROVIDER_RE.match(cleaned):
            raise ValueError(f"Geçersiz sağlayıcı adı: {provider!r}")
        return cleaned

    @staticmethod
    def mask_key(api_key: str) -> str:
        """API anahtarını kullanıcı arayüzünde güvenle gösterilecek biçimde maskeler.

        Örnekler:
            "sk-ant-api03-abcdef1234" -> "sk-ant-...1234"
            "sk-1234567890abcdef"     -> "sk-1234...cdef"
            "short"                   -> "sh...rt"
            "1234"                    -> "****"
        """
        if not api_key or not isinstance(api_key, str):
            return ""
        key = api_key.strip()
        if not key:
            return ""
        if len(key) <= 4:
            return "****"
        if len(key) <= 10:
            return f"{key[:2]}...{key[-2:]}"
        prefix_len = 7 if len(key) >= 14 else 4
        return f"{key[:prefix_len]}...{key[-4:]}"

    # ── Makineye Özgü Şifreleme Yardımcıları ────────────────────────────────

    @staticmethod
    def _get_machine_secret() -> bytes:
        """Makineye ve kullanıcıya özgü deterministik gizli tohum üretir."""
        parts = [
            platform.system(),
            platform.node(),
            platform.machine(),
            str(uuid.getnode()),
        ]
        try:
            parts.append(getpass.getuser())
        except Exception:
            parts.append(os.environ.get("USER") or os.environ.get("USERNAME") or "user")

        # Linux machine-id varsa ek entropi olarak dahil et
        for mid_path in ("/etc/machine-id", "/var/lib/dbus/machine-id"):
            try:
                if os.path.isfile(mid_path) and not os.path.islink(mid_path):
                    with open(mid_path, "r", encoding="utf-8") as fh:
                        mid = fh.read().strip()
                    if mid:
                        parts.append(mid)
                        break
            except Exception:
                continue

        raw = "|".join(parts).encode("utf-8", errors="ignore")
        return hashlib.sha256(raw + _APP_PEPPER).digest()

    @classmethod
    def _derive_file_key(cls, salt: bytes) -> bytes:
        kdf = PBKDF2HMAC(
            algorithm=hashes.SHA256(),
            length=32,
            salt=salt + _APP_PEPPER,
            iterations=_KDF_ITERATIONS,
        )
        return kdf.derive(cls._get_machine_secret())

    def _read_encrypted_store(self) -> Dict[str, str]:
        if not os.path.exists(self.vault_path) or os.path.islink(self.vault_path):
            return {}
        try:
            with open(self.vault_path, "rb") as fh:
                blob = fh.read()
            if len(blob) < _SALT_LEN + _NONCE_LEN + 16:
                return {}
            salt = blob[:_SALT_LEN]
            nonce = blob[_SALT_LEN : _SALT_LEN + _NONCE_LEN]
            ciphertext = blob[_SALT_LEN + _NONCE_LEN :]
            key = self._derive_file_key(salt)
            plaintext = AESGCM(key).decrypt(nonce, ciphertext, _APP_PEPPER)
            data = json.loads(plaintext.decode("utf-8"))
            if isinstance(data, dict):
                return {str(k): str(v) for k, v in data.items() if isinstance(v, str)}
            return {}
        except Exception:
            return {}

    def _write_encrypted_store(self, data: Dict[str, str]) -> None:
        parent_dir = os.path.dirname(self.vault_path)
        if parent_dir:
            os.makedirs(parent_dir, exist_ok=True)
            try:
                os.chmod(parent_dir, 0o700)
            except OSError:
                pass

        salt = os.urandom(_SALT_LEN)
        nonce = os.urandom(_NONCE_LEN)
        key = self._derive_file_key(salt)
        plaintext = json.dumps(data, ensure_ascii=False).encode("utf-8")
        ciphertext = AESGCM(key).encrypt(nonce, plaintext, _APP_PEPPER)
        payload = salt + nonce + ciphertext

        fd, tmp_path = tempfile.mkstemp(
            prefix=".ai_vault_", suffix=".tmp", dir=parent_dir or None
        )
        try:
            try:
                os.chmod(tmp_path, 0o600)
            except OSError:
                pass
            with os.fdopen(fd, "wb") as fh:
                fh.write(payload)
                fh.flush()
                os.fsync(fh.fileno())
            os.replace(tmp_path, self.vault_path)
            try:
                os.chmod(self.vault_path, 0o600)
            except OSError:
                pass
        except Exception:
            try:
                if os.path.exists(tmp_path):
                    os.unlink(tmp_path)
            except OSError:
                pass
            raise

    # ── Genel Arayüz ────────────────────────────────────────────────────────

    def save_key(self, provider: str, api_key: str) -> str:
        """API anahtarını kaydeder ve kullanılan depolama arka ucunu döndürür.

        Returns:
            "keyring" veya "encrypted_file"
        """
        prov = self._validate_provider(provider)
        if not isinstance(api_key, str) or not api_key.strip():
            raise ValueError("API anahtarı boş olamaz.")
        secret = api_key.strip()

        with self._lock:
            if self.use_keyring and keyring is not None:
                try:
                    keyring.set_password(self.service_name, prov, secret)
                    # Keyring başarılıysa doğrulama okuması yap
                    verify = keyring.get_password(self.service_name, prov)
                    if verify == secret:
                        return "keyring"
                except Exception:
                    pass

            store = self._read_encrypted_store()
            store[prov] = secret
            self._write_encrypted_store(store)
            return "encrypted_file"

    def get_key(self, provider: str) -> Optional[str]:
        """Sağlayıcıya ait API anahtarını döndürür (yoksa None)."""
        prov = self._validate_provider(provider)
        with self._lock:
            if self.use_keyring and keyring is not None:
                try:
                    val = keyring.get_password(self.service_name, prov)
                    if val:
                        return val
                except Exception:
                    pass

            store = self._read_encrypted_store()
            val = store.get(prov)
            return val if val else None

    def delete_key(self, provider: str) -> bool:
        """Sağlayıcıya ait API anahtarını hem keyring hem yedek dosyadan siler."""
        prov = self._validate_provider(provider)
        deleted = False
        with self._lock:
            if self.use_keyring and keyring is not None:
                try:
                    existing = keyring.get_password(self.service_name, prov)
                    if existing is not None:
                        keyring.delete_password(self.service_name, prov)
                        deleted = True
                except PasswordDeleteError:
                    pass
                except Exception:
                    pass

            store = self._read_encrypted_store()
            if prov in store:
                del store[prov]
                self._write_encrypted_store(store)
                deleted = True
        return deleted

    def has_key(self, provider: str) -> bool:
        """Sağlayıcı için kayıtlı bir API anahtarı olup olmadığını döndürür."""
        return bool(self.get_key(provider))

    # ── Darwin AI & Sohbet Yönlendirme Ayarları ──────────────────────────────

    @staticmethod
    def normalize_chat_backend(value: object) -> str:
        """Sohbet backend tercihini doğrular ('auto', 'darwin' veya 'api')."""
        cleaned = str(value or "auto").strip().lower()
        return cleaned if cleaned in VALID_CHAT_BACKENDS else "auto"

    def get_darwin_enabled(self) -> bool:
        """Yerel Darwin AI kaldırıldığı için her zaman False döndürür."""
        return False

    def set_darwin_enabled(self, enabled: bool) -> bool:
        """Yerel Darwin AI kaldırıldığı için bayrağı her zaman False olarak kaydeder."""
        with self._lock:
            store = self._read_encrypted_store()
            store[_CFG_DARWIN_ENABLED] = "false"
            self._write_encrypted_store(store)
        return False

    def get_preferred_chat_backend(self) -> str:
        """Kalıcı sohbet backend tercihini döndürür (varsayılan: 'auto')."""
        with self._lock:
            store = self._read_encrypted_store()
            return self.normalize_chat_backend(store.get(_CFG_PREFERRED_CHAT_BACKEND))

    def set_preferred_chat_backend(self, backend: str) -> str:
        """Sohbet backend tercihini API anahtarı gerektirmeden kaydeder."""
        normalized = self.normalize_chat_backend(backend)
        with self._lock:
            store = self._read_encrypted_store()
            store[_CFG_PREFERRED_CHAT_BACKEND] = normalized
            self._write_encrypted_store(store)
        return normalized

    def get_ai_config(self) -> Dict[str, object]:
        """Darwin AI ve sohbet yönlendirme bayraklarını birlikte döndürür."""
        with self._lock:
            store = self._read_encrypted_store()
            return {
                "darwin_enabled": False,
                "preferred_chat_backend": self.normalize_chat_backend(
                    store.get(_CFG_PREFERRED_CHAT_BACKEND)
                ),
            }

    def save_ai_config(
        self,
        darwin_enabled: Optional[bool] = None,
        preferred_chat_backend: Optional[str] = None,
    ) -> Dict[str, object]:
        """API anahtarı boş olsa bile Darwin AI ve chat backend bayraklarını güvenle kaydeder."""
        with self._lock:
            store = self._read_encrypted_store()
            store[_CFG_DARWIN_ENABLED] = "false"
            if preferred_chat_backend is not None:
                store[_CFG_PREFERRED_CHAT_BACKEND] = self.normalize_chat_backend(
                    preferred_chat_backend
                )
            self._write_encrypted_store(store)
            return {
                "darwin_enabled": False,
                "preferred_chat_backend": self.normalize_chat_backend(
                    store.get(_CFG_PREFERRED_CHAT_BACKEND)
                ),
            }

    def get_public_summary(self, provider: Optional[str] = None) -> Dict[str, object]:
        """UI'ye güvenle verilebilecek (ham anahtarsız) özet ayar bilgilerini döndürür."""
        cfg = self.get_ai_config()
        summary: Dict[str, object] = {
            "darwin_enabled": bool(cfg["darwin_enabled"]),
            "preferred_chat_backend": str(cfg["preferred_chat_backend"]),
        }
        if provider:
            try:
                raw_key = self.get_key(provider)
            except ValueError:
                raw_key = None
            summary["provider"] = str(provider).strip().lower()
            summary["has_key"] = bool(raw_key)
            summary["masked_key"] = self.mask_key(raw_key) if raw_key else ""
        return summary
