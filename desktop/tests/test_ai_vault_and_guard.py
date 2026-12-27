# -*- coding: utf-8 -*-
"""KeyVault, LLMClient ve ProjectContextGuard birim + güvenlik testleri."""

from __future__ import annotations

import json
import os
import stat
import sys
from types import SimpleNamespace

import httpx
import pytest

from core.ai.context_guard import (
    DARWIN_SYSTEM_RULES,
    ProjectContextGuard,
    extract_file_text,
)
from core.ai.key_vault import KeyVault
from core.ai.llm_client import LLMClient, LLMClientError


# ═══════════════════════════════════════════════════════════════════════════
# 1. KeyVault Testleri
# ═══════════════════════════════════════════════════════════════════════════


def test_keyvault_encrypted_file_fallback_and_permissions(tmp_path):
    """use_keyring=False iken AES-GCM şifreli dosya oluşturulur ve 0o600 izinli olur."""
    vault_file = tmp_path / "vault" / "ai_vault.enc"
    vault = KeyVault(vault_path=str(vault_file), use_keyring=False)

    assert vault.has_key("openai") is False
    assert vault.get_key("openai") is None

    secret_key = "sk-test-super-secret-1234567890"
    backend = vault.save_key("openai", secret_key)
    assert backend == "encrypted_file"
    assert vault_file.exists()

    # Dosya izni POSIX'te kesinlikle 0o600 olmalı (Windows NTFS'te POSIX mode biti yok)
    if sys.platform != "win32":
        mode = stat.S_IMODE(os.stat(vault_file).st_mode)
        assert mode == 0o600

    # Diskte düz metin olarak saklanmamalı
    raw_bytes = vault_file.read_bytes()
    assert secret_key.encode("utf-8") not in raw_bytes

    # Okuma ve kontrol
    assert vault.has_key("openai") is True
    assert vault.get_key("openai") == secret_key

    # Farklı sağlayıcılar bağımsız saklanır
    vault.save_key("anthropic", "sk-ant-api03-abcdef9876")
    assert vault.get_key("anthropic") == "sk-ant-api03-abcdef9876"
    assert vault.get_key("openai") == secret_key

    # Silme
    assert vault.delete_key("openai") is True
    assert vault.has_key("openai") is False
    assert vault.get_key("openai") is None
    assert vault.delete_key("openai") is False
    assert vault.get_key("anthropic") == "sk-ant-api03-abcdef9876"


def test_keyvault_mask_key_variants():
    """mask_key farklı uzunluktaki anahtarları güvenli biçimde maskeler."""
    assert KeyVault.mask_key("") == ""
    assert KeyVault.mask_key("   ") == ""
    assert KeyVault.mask_key("1234") == "****"
    assert KeyVault.mask_key("short") == "sh...rt"
    assert KeyVault.mask_key("sk-ant-api03-abcdef1234") == "sk-ant-...1234"
    assert KeyVault.mask_key("sk-1234567890abcdef") == "sk-1234...cdef"
    assert KeyVault.mask_key("123456789012") == "1234...9012"


def test_keyvault_invalid_inputs_rejected(tmp_path):
    """Geçersiz sağlayıcı adı veya boş anahtar reddedilir."""
    vault = KeyVault(vault_path=str(tmp_path / "v.enc"), use_keyring=False)
    with pytest.raises(ValueError):
        vault.save_key("../evil", "sk-123456")
    with pytest.raises(ValueError):
        vault.save_key("openai", "   ")


def test_keyvault_with_mocked_keyring(tmp_path, monkeypatch):
    """Keyring mevcutsa birincil depolama olarak kullanılır ve delete_key temizler."""
    mem_store = {}

    fake_keyring = SimpleNamespace(
        set_password=lambda svc, prov, sec: mem_store.__setitem__((svc, prov), sec),
        get_password=lambda svc, prov: mem_store.get((svc, prov)),
        delete_password=lambda svc, prov: mem_store.pop((svc, prov)),
    )
    monkeypatch.setattr("core.ai.key_vault.keyring", fake_keyring)

    vault_file = tmp_path / "unused.enc"
    vault = KeyVault(vault_path=str(vault_file), use_keyring=True)

    assert vault.save_key("gemini", "AIzaSyMockKey12345") == "keyring"
    assert vault.has_key("gemini") is True
    assert vault.get_key("gemini") == "AIzaSyMockKey12345"
    assert not vault_file.exists()

    assert vault.delete_key("gemini") is True
    assert vault.has_key("gemini") is False


# ═══════════════════════════════════════════════════════════════════════════
# 2. LLMClient Testleri (httpx.MockTransport ile tamamen offline)
# ═══════════════════════════════════════════════════════════════════════════


def test_llm_client_openai_mock_transport():
    captured = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["headers"] = dict(request.headers)
        captured["body"] = json.loads(request.content.decode("utf-8"))
        return httpx.Response(
            200,
            json={"choices": [{"message": {"content": "OpenAI yanıtı OK"}}]},
        )

    client = LLMClient(
        provider="openai",
        api_key="sk-openai-mock",
        model="gpt-4o-mini",
        transport=httpx.MockTransport(handler),
    )
    reply = client.chat(
        messages=[{"role": "user", "content": "Merhaba"}],
        system_prompt="Sistem kuralı",
    )
    assert reply == "OpenAI yanıtı OK"
    assert captured["headers"]["authorization"] == "Bearer sk-openai-mock"
    assert captured["body"]["model"] == "gpt-4o-mini"
    assert captured["body"]["messages"][0] == {"role": "system", "content": "Sistem kuralı"}


def test_llm_client_anthropic_headers_and_body():
    captured = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["headers"] = dict(request.headers)
        captured["body"] = json.loads(request.content.decode("utf-8"))
        return httpx.Response(
            200,
            json={"content": [{"type": "text", "text": "Claude yanıtı"}]},
        )

    client = LLMClient(
        provider="anthropic",
        api_key="sk-ant-mock-999",
        model="claude-sonnet-4-20250514",
        transport=httpx.MockTransport(handler),
    )
    reply = client.chat(
        messages=[{"role": "user", "content": "Analiz et"}],
        system_prompt="Darwin kuralları",
    )
    assert reply == "Claude yanıtı"
    assert captured["headers"]["x-api-key"] == "sk-ant-mock-999"
    assert captured["headers"]["anthropic-version"] == "2023-06-01"
    assert captured["body"]["system"] == "Darwin kuralları"


def test_llm_client_gemini_uses_header_not_url_key():
    """Güvenlik: Gemini API anahtarı yalnızca x-goog-api-key başlığında gider, URL'de ASLA yer almaz."""
    captured = {}
    secret = "AIzaSy-GEMINI-SECRET-KEY-999"

    def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["headers"] = dict(request.headers)
        captured["body"] = json.loads(request.content.decode("utf-8"))
        return httpx.Response(
            200,
            json={
                "candidates": [
                    {"content": {"parts": [{"text": "Gemini yanıtı"}]}}
                ]
            },
        )

    client = LLMClient(
        provider="gemini",
        api_key=secret,
        model="gemini-2.5-flash",
        transport=httpx.MockTransport(handler),
    )
    reply = client.chat(
        messages=[{"role": "user", "content": "Özetle"}],
        system_prompt="Sistem talimatı",
    )
    assert reply == "Gemini yanıtı"
    assert captured["headers"]["x-goog-api-key"] == secret
    assert secret not in captured["url"]
    assert "key=" not in captured["url"]
    assert captured["url"].endswith("/gemini-2.5-flash:generateContent")
    assert captured["body"]["systemInstruction"]["parts"][0]["text"] == "Sistem talimatı"


def test_llm_client_custom_provider_without_key():
    captured = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["headers"] = dict(request.headers)
        return httpx.Response(
            200,
            json={"choices": [{"message": {"content": "Yerel Ollama yanıtı"}}]},
        )

    client = LLMClient(
        provider="custom",
        api_key="",
        model="llama3.2",
        base_url="http://localhost:11434/v1",
        transport=httpx.MockTransport(handler),
    )
    reply = client.chat(messages=[{"role": "user", "content": "Test"}])
    assert reply == "Yerel Ollama yanıtı"
    assert captured["url"] == "http://localhost:11434/v1/chat/completions"
    assert "authorization" not in captured["headers"]


def test_llm_client_test_connection_and_turkish_http_errors():
    # Başarılı bağlantı testi
    ok_transport = httpx.MockTransport(
        lambda req: httpx.Response(
            200, json={"choices": [{"message": {"content": "OK"}}]}
        )
    )
    ok_client = LLMClient("openai", api_key="sk-ok", transport=ok_transport)
    ok, msg = ok_client.test_connection()
    assert ok is True
    assert "Bağlantı başarılı" in msg

    # 401 Unauthorized -> Türkçe hata mesajı
    err401_transport = httpx.MockTransport(
        lambda req: httpx.Response(
            401, json={"error": {"message": "Invalid API key"}}
        )
    )
    c401 = LLMClient("openai", api_key="sk-bad", transport=err401_transport)
    with pytest.raises(LLMClientError) as exc401:
        c401.chat(messages=[{"role": "user", "content": "hi"}])
    assert "Geçersiz API anahtarı" in str(exc401.value)
    assert "401" in str(exc401.value)

    ok_401, msg_401 = c401.test_connection()
    assert ok_401 is False
    assert "401" in msg_401

    # 429 Rate limit -> Türkçe hata mesajı
    err429_transport = httpx.MockTransport(
        lambda req: httpx.Response(
            429, json={"error": {"message": "Rate limit exceeded"}}
        )
    )
    c429 = LLMClient("openai", api_key="sk-limit", transport=err429_transport)
    with pytest.raises(LLMClientError) as exc429:
        c429.chat(messages=[{"role": "user", "content": "hi"}])
    assert "Kota" in str(exc429.value) or "hızı limiti" in str(exc429.value)
    assert "429" in str(exc429.value)


# ═══════════════════════════════════════════════════════════════════════════
# 3. ProjectContextGuard Güvenlik & Allowlist Testleri
# ═══════════════════════════════════════════════════════════════════════════


def test_context_guard_allowlist_and_denial(tmp_path):
    approved_txt = tmp_path / "veriler.txt"
    approved_txt.write_text("Örneklem n=42, p=0.003", encoding="utf-8")

    unapproved_txt = tmp_path / "gizli.txt"
    unapproved_txt.write_text("Bu dosya onaylanmadı", encoding="utf-8")

    project = {
        "id": "proj_1",
        "ad": "Enzim Kinetiği",
        "dosyalar": [
            {"id": "f_ok", "type": "file", "name": "veriler.txt", "path": str(approved_txt)},
            {"id": "f_no", "type": "file", "name": "gizli.txt", "path": str(unapproved_txt)},
        ],
    }

    guard = ProjectContextGuard(project=project, approved_file_ids=["f_ok"])
    listed = guard.list_approved_files()
    assert [f["id"] for f in listed] == ["f_ok"]

    ok, content = guard.read_approved_file("f_ok")
    assert ok is True
    assert "p=0.003" in content

    # Onay listesi dışındaki dosya reddedilir
    ok_denied, err_denied = guard.read_approved_file("f_no")
    assert ok_denied is False
    assert "reddedildi" in err_denied.lower() or "onay listesinde" in err_denied.lower()

    # Rastgele veya traversal benzeri file_id reddedilir
    ok_trav, _ = guard.read_approved_file("../../etc/passwd")
    assert ok_trav is False


def test_context_guard_rejects_symlinks_and_blocked_binaries(tmp_path):
    real_file = tmp_path / "real.txt"
    real_file.write_text("Gerçek içerik", encoding="utf-8")

    link_file = tmp_path / "link.txt"
    os.symlink(real_file, link_file)

    exe_file = tmp_path / "malware.exe"
    exe_file.write_bytes(b"MZ\x90\x00binary")

    bin_file = tmp_path / "dump.bin"
    bin_file.write_bytes(b"\x00\x01\x02\x03")

    png_file = tmp_path / "plot.png"
    png_file.write_bytes(b"\x89PNG\r\n\x1a\n")

    null_txt = tmp_path / "sneaky.txt"
    null_txt.write_bytes(b"hello\x00world")

    project = {
        "id": "proj_sec",
        "ad": "Güvenlik Testi",
        "dosyalar": [
            {"id": "f_sym", "type": "file", "name": "link.txt", "path": str(link_file)},
            {"id": "f_exe", "type": "file", "name": "malware.exe", "path": str(exe_file)},
            {"id": "f_bin", "type": "file", "name": "dump.bin", "path": str(bin_file)},
            {"id": "f_png", "type": "file", "name": "plot.png", "path": str(png_file)},
            {"id": "f_null", "type": "file", "name": "sneaky.txt", "path": str(null_txt)},
        ],
    }

    guard = ProjectContextGuard(
        project=project,
        approved_file_ids=["f_sym", "f_exe", "f_bin", "f_png", "f_null"],
    )

    ok_sym, msg_sym = guard.read_approved_file("f_sym")
    assert ok_sym is False
    assert "symlink" in msg_sym.lower() or "sembolik" in msg_sym.lower()

    for fid in ("f_exe", "f_bin", "f_png"):
        ok_b, msg_b = guard.read_approved_file(fid)
        assert ok_b is False
        assert "güvenlik engeli" in msg_b.lower() or "okunamaz" in msg_b.lower()

    ok_null, msg_null = guard.read_approved_file("f_null")
    assert ok_null is False
    assert "binary" in msg_null.lower() or "ikili" in msg_null.lower()

    # Doğrudan extract_file_text çağrısı da aynı korumaları uygular
    ok_direct, _ = extract_file_text(str(link_file))
    assert ok_direct is False


def test_build_darwin_system_prompt_contains_rules_and_project_name():
    prompt = ProjectContextGuard.build_darwin_system_prompt(
        project_name="CRISPR Gen Düzenleme",
        approved_file_names=["protokol.md", "sonuclar.csv"],
        extra_rules="Sadece metrik birimler kullan.",
    )
    assert DARWIN_SYSTEM_RULES in prompt
    assert "Darwin v3.0" in prompt
    assert "CRISPR Gen Düzenleme" in prompt
    assert "protokol.md" in prompt
    assert "sonuclar.csv" in prompt
    assert "[KAYNAK: dosya_adı]" in prompt
    assert "Sadece metrik birimler kullan." in prompt
