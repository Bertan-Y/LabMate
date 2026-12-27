# -*- coding: utf-8 -*-
"""
core/ai/llm_client.py — LabMate Darwin AI Çoklu Sağlayıcı HTTP LLM İstemcisi

Ek SDK bağımlılığı olmadan yalnızca `httpx` kullanarak 4 sağlayıcıyı destekler:
- OpenAI (`gpt-4o-mini`, `gpt-4o`, `o3-mini`)
- Anthropic (`claude-sonnet-4-20250514`, `claude-3-5-haiku-20241022`)
- Google Gemini (`gemini-4-hydrogen`, `gemini-4-neon`, `gemini-3.8-flash` vb.) — API anahtarı yalnızca
  `x-goog-api-key` başlığında gönderilir, URL'ye asla eklenmez.
- Custom (OpenAI-uyumlu Ollama / OpenRouter / vLLM uç noktaları)
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional, Tuple
from urllib.parse import urlparse

import httpx


PROVIDER_DEFAULTS: Dict[str, Dict[str, Any]] = {
    "openai": {
        "label": "OpenAI",
        "default_model": "gpt-4o-mini",
        "models": ["gpt-4o", "gpt-4o-mini", "o3-mini"],
        "base_url": "https://api.openai.com/v1/chat/completions",
        "requires_key": True,
    },
    "anthropic": {
        "label": "Anthropic (Claude)",
        "default_model": "claude-sonnet-4-20250514",
        "models": ["claude-sonnet-4-20250514", "claude-3-5-haiku-20241022"],
        "base_url": "https://api.anthropic.com/v1/messages",
        "requires_key": True,
    },
    "gemini": {
        "label": "Google Gemini",
        "default_model": "gemini-4-hydrogen",
        "models": [
            "gemini-4-hydrogen",
            "gemini-4-neon",
            "gemini-4-carbon",
            "gemini-3.8-flash",
            "gemini-3.5-flash",
            "gemini-3.5-flash-lite",
        ],
        "base_url": "https://generativelanguage.googleapis.com/v1beta/models",
        "requires_key": True,
    },
    "custom": {
        "label": "Özel (OpenAI Uyumlu — Ollama / OpenRouter / vLLM)",
        "default_model": "llama3.2",
        "models": ["llama3.2", "qwen2.5:7b", "mistral"],
        "base_url": "http://localhost:11434/v1/chat/completions",
        "requires_key": False,
    },
}

_ANTHROPIC_VERSION = "2023-06-01"


class LLMClientError(RuntimeError):
    """LLM sağlayıcı isteklerinde oluşan kullanıcı dostu hata."""


class LLMClient:
    """OpenAI, Anthropic, Gemini ve Özel (OpenAI-uyumlu) sağlayıcı istemcisi."""

    def __init__(
        self,
        provider: str,
        api_key: str = "",
        model: Optional[str] = None,
        base_url: Optional[str] = None,
        transport: Optional[httpx.BaseTransport] = None,
    ) -> None:
        prov = (provider or "").strip().lower()
        if prov not in PROVIDER_DEFAULTS:
            supported = ", ".join(PROVIDER_DEFAULTS.keys())
            raise ValueError(
                f"Desteklenmeyen sağlayıcı: {provider!r}. Desteklenenler: {supported}"
            )

        self.provider = prov
        self.api_key = (api_key or "").strip()
        defaults = PROVIDER_DEFAULTS[prov]
        self.model = (model or defaults["default_model"]).strip()
        self.base_url = self._normalize_base_url(
            prov, (base_url or defaults["base_url"]).strip()
        )
        self._transport = transport
        self.last_usage: Dict[str, Any] = {}

    @staticmethod
    def _normalize_base_url(provider: str, url: str) -> str:
        if not url:
            raise ValueError("Sağlayıcı uç nokta URL'si boş olamaz.")
        parsed = urlparse(url)
        if parsed.scheme not in ("http", "https") or not parsed.netloc:
            raise ValueError(
                "Geçersiz uç nokta URL'si. Yalnızca http:// veya https:// adresleri desteklenir."
            )
        cleaned = url.rstrip("/")
        if provider == "custom" and not cleaned.endswith("/chat/completions"):
            if cleaned.endswith("/v1"):
                cleaned = f"{cleaned}/chat/completions"
        return cleaned

    def _validate_before_call(self) -> None:
        if PROVIDER_DEFAULTS[self.provider]["requires_key"] and not self.api_key:
            label = PROVIDER_DEFAULTS[self.provider]["label"]
            raise LLMClientError(
                f"{label} için API anahtarı tanımlı değil. Lütfen Ayarlar bölümünden geçerli bir anahtar girin."
            )
        if not self.model:
            raise LLMClientError("Kullanılacak model adı boş olamaz.")

    @staticmethod
    def _extract_error_detail(response: httpx.Response) -> str:
        try:
            body = response.json()
            if isinstance(body, dict):
                err = body.get("error")
                if isinstance(err, dict):
                    msg = err.get("message") or err.get("status") or ""
                    if msg:
                        return str(msg)[:300]
                elif isinstance(err, str) and err:
                    return err[:300]
                msg = body.get("message")
                if msg:
                    return str(msg)[:300]
        except Exception:
            pass
        text = (response.text or "").strip()
        return text[:240] if text else ""

    def _handle_http_error(self, response: httpx.Response) -> None:
        code = response.status_code
        detail = self._extract_error_detail(response)
        suffix = f" ({detail})" if detail else ""

        if code in (401, 403):
            raise LLMClientError(
                f"Geçersiz API anahtarı veya yetkisiz erişim (HTTP {code}). Lütfen anahtarınızı kontrol edin.{suffix}"
            )
        if code == 404:
            raise LLMClientError(
                f"Model veya uç nokta bulunamadı (HTTP 404). Model adını ('{self.model}') ve URL'yi kontrol edin.{suffix}"
            )
        if code == 429:
            raise LLMClientError(
                f"Kota veya istek hızı limiti aşıldı (HTTP 429). Lütfen kısa bir süre bekleyip tekrar deneyin.{suffix}"
            )
        if code >= 500:
            raise LLMClientError(
                f"Sağlayıcı sunucusunda geçici bir hata oluştu (HTTP {code}). Lütfen tekrar deneyin.{suffix}"
            )
        raise LLMClientError(
            f"Sağlayıcı isteği reddetti (HTTP {code}).{suffix}"
        )

    # ── Sağlayıcıya Özel İstek İnşası ───────────────────────────────────────

    def _build_openai_request(
        self,
        messages: List[Dict[str, str]],
        system_prompt: str,
        temperature: float,
        max_tokens: int,
    ) -> Tuple[str, Dict[str, str], Dict[str, Any]]:
        headers: Dict[str, str] = {"Content-Type": "application/json"}
        if self.api_key:
            headers["Authorization"] = f"Bearer {self.api_key}"

        payload_messages: List[Dict[str, str]] = []
        if system_prompt:
            payload_messages.append({"role": "system", "content": system_prompt})
        for msg in messages:
            role = str(msg.get("role", "user")).strip().lower()
            if role not in ("system", "user", "assistant"):
                role = "user"
            content = str(msg.get("content", ""))
            payload_messages.append({"role": role, "content": content})

        body: Dict[str, Any] = {
            "model": self.model,
            "messages": payload_messages,
            "temperature": temperature,
            "max_tokens": max_tokens,
        }
        return self.base_url, headers, body

    def _build_anthropic_request(
        self,
        messages: List[Dict[str, str]],
        system_prompt: str,
        temperature: float,
        max_tokens: int,
    ) -> Tuple[str, Dict[str, str], Dict[str, Any]]:
        headers = {
            "Content-Type": "application/json",
            "x-api-key": self.api_key,
            "anthropic-version": _ANTHROPIC_VERSION,
        }
        sys_parts: List[str] = [system_prompt] if system_prompt else []
        anth_messages: List[Dict[str, str]] = []
        for msg in messages:
            role = str(msg.get("role", "user")).strip().lower()
            content = str(msg.get("content", ""))
            if role == "system":
                if content:
                    sys_parts.append(content)
                continue
            anth_role = "assistant" if role == "assistant" else "user"
            anth_messages.append({"role": anth_role, "content": content})

        if not anth_messages:
            anth_messages.append({"role": "user", "content": "Merhaba."})

        body: Dict[str, Any] = {
            "model": self.model,
            "max_tokens": max_tokens,
            "temperature": temperature,
            "messages": anth_messages,
        }
        if sys_parts:
            body["system"] = "\n\n".join(sys_parts)
        return self.base_url, headers, body

    def _build_gemini_request(
        self,
        messages: List[Dict[str, str]],
        system_prompt: str,
        temperature: float,
        max_tokens: int,
    ) -> Tuple[str, Dict[str, str], Dict[str, Any]]:
        # Güvenlik kuralı: API anahtarı URL'de DEĞİL, x-goog-api-key başlığında gönderilir.
        url = f"{self.base_url.rstrip('/')}/{self.model}:generateContent"
        headers = {
            "Content-Type": "application/json",
            "x-goog-api-key": self.api_key,
        }
        sys_parts: List[str] = [system_prompt] if system_prompt else []
        contents: List[Dict[str, Any]] = []
        for msg in messages:
            role = str(msg.get("role", "user")).strip().lower()
            content = str(msg.get("content", ""))
            if role == "system":
                if content:
                    sys_parts.append(content)
                continue
            gemini_role = "model" if role == "assistant" else "user"
            contents.append({"role": gemini_role, "parts": [{"text": content}]})

        if not contents:
            contents.append({"role": "user", "parts": [{"text": "Merhaba."}]})

        body: Dict[str, Any] = {
            "contents": contents,
            "generationConfig": {
                "temperature": temperature,
                "maxOutputTokens": max_tokens,
            },
        }
        if sys_parts:
            body["systemInstruction"] = {
                "parts": [{"text": "\n\n".join(sys_parts)}]
            }
        return url, headers, body

    # ── Yanıt Ayrıştırma ────────────────────────────────────────────────────

    def _parse_response(self, data: Dict[str, Any]) -> str:
        if self.provider in ("openai", "custom"):
            choices = data.get("choices") or []
            if not choices:
                raise LLMClientError("Sağlayıcıdan boş yanıt döndü (choices yok).")
            message = choices[0].get("message") or {}
            content = message.get("content")
            if isinstance(content, list):
                text = "".join(
                    str(part.get("text", "")) for part in content if isinstance(part, dict)
                )
            else:
                text = str(content or "")
            return text.strip()

        if self.provider == "anthropic":
            blocks = data.get("content") or []
            texts = [
                str(b.get("text", ""))
                for b in blocks
                if isinstance(b, dict) and b.get("type") == "text"
            ]
            if not texts:
                raise LLMClientError("Anthropic yanıtında metin içeriği bulunamadı.")
            return "\n".join(texts).strip()

        if self.provider == "gemini":
            candidates = data.get("candidates") or []
            if not candidates:
                raise LLMClientError("Gemini yanıtında aday içerik bulunamadı.")
            parts = (candidates[0].get("content") or {}).get("parts") or []
            texts: List[str] = []
            for p in parts:
                if not isinstance(p, dict) or p.get("thought") is True:
                    continue
                if "text" in p:
                    txt = str(p.get("text", "")).strip()
                    if txt:
                        texts.append(txt)
            if not texts:
                finish_reason = candidates[0].get("finishReason") or "bilinmiyor"
                raise LLMClientError(
                    f"Gemini boş yanıt döndürdü (finishReason: {finish_reason}). Lütfen tekrar deneyin veya başka bir model seçin."
                )
            return "\n".join(texts).strip()

        raise LLMClientError(f"Desteklenmeyen sağlayıcı yanıtı: {self.provider}")

    # ── Genel Arayüz ────────────────────────────────────────────────────────

    def chat(
        self,
        messages: List[Dict[str, str]],
        system_prompt: str = "",
        temperature: float = 0.3,
        max_tokens: int = 8192,
        timeout: float = 60.0,
    ) -> str:
        """Seçili LLM sağlayıcısına sohbet isteği gönderir ve metin yanıtını döndürür."""
        self._validate_before_call()

        if self.provider in ("openai", "custom"):
            url, headers, body = self._build_openai_request(
                messages, system_prompt, temperature, max_tokens
            )
        elif self.provider == "anthropic":
            url, headers, body = self._build_anthropic_request(
                messages, system_prompt, temperature, max_tokens
            )
        else:
            url, headers, body = self._build_gemini_request(
                messages, system_prompt, temperature, max_tokens
            )

        client_kwargs: Dict[str, Any] = {"timeout": httpx.Timeout(timeout)}
        if self._transport is not None:
            client_kwargs["transport"] = self._transport

        try:
            with httpx.Client(**client_kwargs) as client:
                response = client.post(url, headers=headers, json=body)
        except httpx.TimeoutException as exc:
            raise LLMClientError(
                f"İstek zaman aşımına uğradı ({timeout:.0f} sn). Bağlantınızı veya sunucu durumunu kontrol edin."
            ) from exc
        except httpx.RequestError as exc:
            raise LLMClientError(
                f"Ağ bağlantı hatası: sağlayıcıya ulaşılamadı ({exc})."
            ) from exc

        if response.status_code >= 400:
            self._handle_http_error(response)

        try:
            data = response.json()
        except ValueError as exc:
            raise LLMClientError(
                "Sağlayıcıdan geçersiz JSON yanıtı alındı."
            ) from exc

        self._capture_usage(data, response)
        return self._parse_response(data)

    def _capture_usage(self, data: Any, response: Any) -> None:
        """Yanıttan token kullanımını çıkarır; asla hata fırlatmaz."""
        usage: Dict[str, Any] = {
            "prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0,
            "rate_limit": {"remaining_requests": None, "remaining_tokens": None},
        }
        try:
            def _i(v: Any) -> int:
                try:
                    return int(v or 0)
                except (TypeError, ValueError):
                    return 0

            def _h(name: str) -> Any:
                try:
                    v = response.headers.get(name)
                    return int(v) if v is not None else None
                except (TypeError, ValueError, AttributeError):
                    return None

            d = data if isinstance(data, dict) else {}
            if self.provider == "gemini":
                u = d.get("usageMetadata") or {}
                p, c = _i(u.get("promptTokenCount")), _i(u.get("candidatesTokenCount"))
                t = _i(u.get("totalTokenCount")) or (p + c)
            elif self.provider == "anthropic":
                u = d.get("usage") or {}
                p, c = _i(u.get("input_tokens")), _i(u.get("output_tokens"))
                t = p + c
                usage["rate_limit"] = {
                    "remaining_requests": _h("anthropic-ratelimit-requests-remaining"),
                    "remaining_tokens": _h("anthropic-ratelimit-tokens-remaining"),
                }
            else:
                u = d.get("usage") or {}
                p, c = _i(u.get("prompt_tokens")), _i(u.get("completion_tokens"))
                t = _i(u.get("total_tokens")) or (p + c)
                usage["rate_limit"] = {
                    "remaining_requests": _h("x-ratelimit-remaining-requests"),
                    "remaining_tokens": _h("x-ratelimit-remaining-tokens"),
                }
            usage.update(prompt_tokens=p, completion_tokens=c, total_tokens=t)
        except Exception:
            pass
        self.last_usage = usage

    def test_connection(self, timeout: float = 20.0) -> Tuple[bool, str]:
        """Düşük maliyetli kısa bir istekle API bağlantısını ve anahtarı doğrular."""
        try:
            reply = self.chat(
                messages=[
                    {"role": "user", "content": "Bağlantı testi: yalnızca OK yaz."}
                ],
                system_prompt="Kısa yanıt ver.",
                temperature=0.0,
                max_tokens=16,
                timeout=timeout,
            )
            preview = (reply or "OK")[:40]
            return (
                True,
                f"Bağlantı başarılı ({self.provider} / {self.model}): {preview}",
            )
        except LLMClientError as exc:
            return False, str(exc)
        except Exception as exc:
            return False, f"Beklenmeyen bağlantı hatası: {exc}"
