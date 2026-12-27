# -*- coding: utf-8 -*-
"""
core/ai/mcp_ephemeral.py — Tek Seferlik (Ephemeral) Yerel MCP Sunucusu.

Zero-Trust prensibiyle yalnızca 127.0.0.1 üzerinde rastgele boş bir portta açılır,
tek kullanımlık Bearer token ve TTL (varsayılan 15 dk) ile korunur,
sadece aktif proje bağlamı + onaylı dosya allowlist'ini sunar ve
`submit_project_abstract` çağrısından 0.3 sn sonra kendini otomatik kapatır.
"""

from __future__ import annotations

import datetime
import hmac
import inspect
import json
import os
import secrets
import shutil
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Callable, Dict, List, Optional, Tuple


SUPPORTED_PROTOCOL_VERSIONS = ("2025-03-26", "2024-11-05")
DEFAULT_PROTOCOL_VERSION = "2025-03-26"
MAX_REQUEST_BODY_BYTES = 4 * 1024 * 1024  # 4 MB
CLAUDE_TEMP_SERVER_KEY = "labmate-oneshot"


def _build_mcp_tools_schema() -> List[Dict[str, Any]]:
    """Tek seferlik MCP sunucusunun sunduğu 4 sınırlı aracın JSON Schema tanımları."""
    return [
        {
            "name": "get_darwin_rules_and_project_info",
            "description": (
                "LabMate Darwin v3.0 akademik yazım kurallarını ve aktif projenin "
                "özet bağlam bilgilerini (notlar, prosedürler, protokoller) döndürür."
            ),
            "inputSchema": {
                "type": "object",
                "properties": {},
                "additionalProperties": False,
            },
        },
        {
            "name": "list_approved_files",
            "description": (
                "Kullanıcının bu tek seferlik oturum için açıkça onayladığı proje "
                "dosyalarının listesini (file_id, name, uzantı, boyut) döndürür."
            ),
            "inputSchema": {
                "type": "object",
                "properties": {},
                "additionalProperties": False,
            },
        },
        {
            "name": "read_approved_file",
            "description": (
                "Yalnızca list_approved_files çıktısında yer alan onaylı bir dosyanın "
                "metin içeriğini file_id ile okur. Ham dosya yolu kabul edilmez."
            ),
            "inputSchema": {
                "type": "object",
                "properties": {
                    "file_id": {
                        "type": "string",
                        "description": "list_approved_files aracından alınan onaylı dosya kimliği.",
                    }
                },
                "required": ["file_id"],
                "additionalProperties": False,
            },
        },
        {
            "name": "submit_project_abstract",
            "description": (
                "Üretilen Türkçe Özet, İngilizce Abstract ve anahtar kelimeleri "
                "LabMate projesine kaydeder ve bu tek seferlik MCP oturumunu kapatır."
            ),
            "inputSchema": {
                "type": "object",
                "properties": {
                    "turkish_ozet": {
                        "type": "string",
                        "description": "C2 düzeyinde akademik Türkçe özet (Amaç, Yöntem, Bulgular, Sonuç).",
                    },
                    "english_abstract": {
                        "type": "string",
                        "description": "Uluslararası dergi standartlarında akademik İngilizce Abstract.",
                    },
                    "keywords": {
                        "type": "array",
                        "items": {"type": "string"},
                        "description": "3 ile 6 adet akademik anahtar kelime.",
                    },
                    "full_report": {
                        "type": "boolean",
                        "description": "True ise tam LaTeX makale şablonunun en üstüne eklenir; False ise yalın özet belgesi üretilir.",
                        "default": False,
                    },
                },
                "required": ["turkish_ozet", "english_abstract", "keywords"],
                "additionalProperties": False,
            },
        },
    ]


def _build_server_instructions() -> str:
    """MCP initialize yanıtında istemciye gönderilen Darwin görev yönergesi."""
    return (
        "Bu sunucu LabMate tarafından yalnızca aktif proje için tek seferlik akademik özet "
        "(Türkçe Özet + İngilizce Abstract + Anahtar Kelimeler) üretmek amacıyla açılmıştır.\n"
        "Önerilen çalışma sırası:\n"
        "1. `get_darwin_rules_and_project_info` aracını çağırarak Darwin v3.0 kurallarını ve proje bağlamını al.\n"
        "2. `list_approved_files` ile onaylı dosyaları gör ve gerekirse `read_approved_file` ile oku.\n"
        "3. Amaç, Yöntem, Bulgular (p-değeri ve istatistikleri koruyarak) ve Sonuç içeren "
        "C2 Akademik Türkçe `turkish_ozet`, akademik İngilizce `english_abstract` ve 3-6 `keywords` hazırla.\n"
        "4. `submit_project_abstract` aracını çağırarak sonucu LabMate'e teslim et. "
        "Teslim sonrasında bu sunucu ve erişim anahtarı otomatik olarak kapanacaktır."
    )


class _SilentThreadingHTTPServer(ThreadingHTTPServer):
    """Tekrar başlatma ve temiz kapanış için özelleştirilmiş yerel HTTP sunucusu."""

    allow_reuse_address = True
    daemon_threads = True


class EphemeralMCPServer:
    """127.0.0.1 üzerinde çalışan, tek kullanımlık token ve TTL korumalı MCP sunucusu."""

    def __init__(
        self,
        context_guard: Any,
        on_abstract_submitted: Callable[[Dict[str, Any]], Any],
        on_status_change: Optional[Callable[..., None]] = None,
        ttl_seconds: int = 900,
    ) -> None:
        self._context_guard = context_guard
        self._on_abstract_submitted = on_abstract_submitted
        self._on_status_change = on_status_change
        self._ttl_seconds = max(0.05, float(ttl_seconds))

        self._lock = threading.RLock()
        self._server: Optional[_SilentThreadingHTTPServer] = None
        self._server_thread: Optional[threading.Thread] = None
        self._ttl_timer: Optional[threading.Timer] = None

        self.host: str = "127.0.0.1"
        self.port: int = 0
        self.token: str = ""
        self.status: str = "idle"
        self.expires_at: Optional[datetime.datetime] = None

        self._connected_notified: bool = False
        self._submitted: bool = False
        self._stopped: bool = False

    @property
    def mcp_url(self) -> str:
        """Sunucunun yerel MCP endpoint adresi."""
        if not self.port:
            return ""
        return f"http://{self.host}:{self.port}/mcp"

    @property
    def health_url(self) -> str:
        """Sunucunun sağlık kontrolü endpoint adresi."""
        if not self.port:
            return ""
        return f"http://{self.host}:{self.port}/health"

    @property
    def is_running(self) -> bool:
        """Sunucunun aktif çalışıp çalışmadığını döndürür."""
        with self._lock:
            return self._server is not None and not self._stopped

    def _emit_status(self, status: str, detail: str = "") -> None:
        """Durum değişikliğini kaydeder ve callback'i (1 veya 2 parametreli) güvenle çağırır."""
        with self._lock:
            self.status = status
            cb = self._on_status_change
        if cb is None:
            return
        try:
            sig = inspect.signature(cb)
            params = [
                p for p in sig.parameters.values()
                if p.kind in (p.POSITIONAL_ONLY, p.POSITIONAL_OR_KEYWORD)
            ]
            has_varargs = any(p.kind == p.VAR_POSITIONAL for p in sig.parameters.values())
            if has_varargs or len(params) >= 2:
                cb(status, detail)
            else:
                cb(status)
        except Exception:
            # Callback hatası sunucu akışını çökertmemelidir
            pass

    def start(self) -> Dict[str, Any]:
        """Yerel MCP sunucusunu 127.0.0.1:<rastgele_port> üzerinde başlatır."""
        with self._lock:
            if self._server is not None and not self._stopped:
                return {
                    "url": self.mcp_url,
                    "port": self.port,
                    "token": self.token,
                    "expires_at": self.expires_at.isoformat() if self.expires_at else "",
                }

            self.token = secrets.token_urlsafe(32)
            self._connected_notified = False
            self._submitted = False
            self._stopped = False

            handler_cls = self._make_handler_class()
            self._server = _SilentThreadingHTTPServer((self.host, 0), handler_cls)
            self.port = int(self._server.server_address[1])
            self.expires_at = datetime.datetime.now() + datetime.timedelta(seconds=self._ttl_seconds)

            self._server_thread = threading.Thread(
                target=self._server.serve_forever,
                kwargs={"poll_interval": 0.1},
                name=f"labmate-mcp-{self.port}",
                daemon=True,
            )
            self._server_thread.start()

            self._ttl_timer = threading.Timer(self._ttl_seconds, self._on_ttl_expired)
            self._ttl_timer.daemon = True
            self._ttl_timer.start()

        self._emit_status("running", f"MCP sunucusu {self.mcp_url} üzerinde hazır.")
        return {
            "url": self.mcp_url,
            "port": self.port,
            "token": self.token,
            "expires_at": self.expires_at.isoformat() if self.expires_at else "",
        }

    def _on_ttl_expired(self) -> None:
        """TTL süresi dolduğunda sunucuyu kapatır ve 'expired' durumunu bildirir."""
        with self._lock:
            if self._stopped or self._submitted:
                return
        self.stop(reason="expired", detail="Tek seferlik MCP oturum süresi doldu.")

    def stop(self, reason: str = "stopped", detail: str = "") -> None:
        """Sunucuyu kapatır, zamanlayıcıyı iptal eder ve token'ı geçersiz kılar."""
        with self._lock:
            if self._stopped and self._server is None:
                return
            self._stopped = True
            self.token = ""
            timer = self._ttl_timer
            self._ttl_timer = None
            server = self._server
            self._server = None

        if timer is not None:
            try:
                timer.cancel()
            except Exception:
                pass

        if server is not None:
            try:
                server.shutdown()
            except Exception:
                pass
            try:
                server.server_close()
            except Exception:
                pass

        self._emit_status(reason, detail)

    def _schedule_post_submit_shutdown(self, delay_seconds: float = 0.3) -> None:
        """submit_project_abstract yanıtı istemciye ulaştıktan sonra sunucuyu tek seferlik kapatır."""
        def _delayed_close() -> None:
            self.stop(reason="completed", detail="Akademik özet teslim alındı, sunucu kapatıldı.")

        t = threading.Timer(delay_seconds, _delayed_close)
        t.daemon = True
        t.start()

    def _verify_bearer_token(self, auth_header: Optional[str]) -> bool:
        """Authorization: Bearer <token> başlığını sabit zamanlı olarak doğrular."""
        with self._lock:
            expected = self.token
            stopped = self._stopped
        if stopped or not expected or not auth_header:
            return False
        parts = auth_header.strip().split(" ", 1)
        if len(parts) != 2 or parts[0].lower() != "bearer":
            return False
        provided = parts[1].strip()
        if not provided:
            return False
        return hmac.compare_digest(provided.encode("utf-8"), expected.encode("utf-8"))

    def _call_guard_darwin_prompt(self) -> str:
        """context_guard.build_darwin_system_prompt metodunu duck-typed çağırır."""
        guard = self._context_guard
        if guard is None or not hasattr(guard, "build_darwin_system_prompt"):
            return ""
        fn = getattr(guard, "build_darwin_system_prompt")
        try:
            return str(fn() or "")
        except TypeError:
            try:
                proj = getattr(guard, "project", None) or {}
                proj_name = str(proj.get("ad") or "Aktif Proje") if isinstance(proj, dict) else "Aktif Proje"
                approved_names = [
                    str(f.get("name") or f.get("id") or "")
                    for f in (guard.list_approved_files() if hasattr(guard, "list_approved_files") else [])
                    if isinstance(f, dict)
                ]
                return str(fn(proj_name, approved_names) or "")
            except TypeError:
                try:
                    return str(fn(include_project_summary=False) or "")
                except Exception:
                    return ""
            except Exception:
                return ""

    def _call_guard_project_summary(self) -> str:
        """context_guard.build_project_summary_text metodunu duck-typed çağırır."""
        guard = self._context_guard
        if guard is None or not hasattr(guard, "build_project_summary_text"):
            return ""
        return str(guard.build_project_summary_text() or "")

    def _handle_tool_call(self, tool_name: str, arguments: Dict[str, Any]) -> Dict[str, Any]:
        """MCP tools/call isteğini yürütür ve MCP CallToolResult sözlüğü döndürür."""
        # İlk araç çağrısında bağlantı bildirimi
        notify_connected = False
        with self._lock:
            if not self._connected_notified and not self._stopped:
                self._connected_notified = True
                notify_connected = True
        if notify_connected:
            self._emit_status("connected", f"AI istemcisi bağlandı ({tool_name}).")

        if tool_name == "get_darwin_rules_and_project_info":
            darwin_rules = self._call_guard_darwin_prompt().strip()
            project_summary = self._call_guard_project_summary().strip()
            sections: List[str] = []
            if darwin_rules:
                sections.append(f"=== DARWIN v3.0 KURALLARI ===\n{darwin_rules}")
            if project_summary:
                sections.append(f"=== AKTİF PROJE BAĞLAMI ===\n{project_summary}")
            text = "\n\n".join(sections) if sections else "Aktif proje bağlamı bulunamadı."
            return {"content": [{"type": "text", "text": text}], "isError": False}

        if tool_name == "list_approved_files":
            guard = self._context_guard
            if guard is None or not hasattr(guard, "list_approved_files"):
                return {
                    "content": [{"type": "text", "text": json.dumps({"files": []}, ensure_ascii=False)}],
                    "isError": False,
                }
            files = guard.list_approved_files()
            return {
                "content": [
                    {
                        "type": "text",
                        "text": json.dumps({"files": files}, ensure_ascii=False, indent=2),
                    }
                ],
                "isError": False,
            }

        if tool_name == "read_approved_file":
            if not isinstance(arguments, dict):
                return {
                    "content": [{"type": "text", "text": "Hata: Geçersiz argüman formatı."}],
                    "isError": True,
                }
            if "path" in arguments or "file_path" in arguments:
                return {
                    "content": [
                        {
                            "type": "text",
                            "text": "Güvenlik reddi: Ham dosya yolu kabul edilmez. Yalnızca file_id kullanın.",
                        }
                    ],
                    "isError": True,
                }
            file_id = str(arguments.get("file_id") or "").strip()
            if not file_id:
                return {
                    "content": [{"type": "text", "text": "Hata: file_id parametresi zorunludur."}],
                    "isError": True,
                }
            guard = self._context_guard
            if guard is None or not hasattr(guard, "read_approved_file"):
                return {
                    "content": [{"type": "text", "text": "Hata: Dosya koruma servisi aktif değil."}],
                    "isError": True,
                }
            try:
                content_data = guard.read_approved_file(file_id)
                if (
                    isinstance(content_data, tuple)
                    and len(content_data) == 2
                    and isinstance(content_data[0], bool)
                ):
                    ok, payload_text = content_data
                    if not ok:
                        return {
                            "content": [{"type": "text", "text": str(payload_text)}],
                            "isError": True,
                        }
                    text_out = str(payload_text)
                elif isinstance(content_data, (dict, list)):
                    text_out = json.dumps(content_data, ensure_ascii=False, indent=2)
                else:
                    text_out = str(content_data)
                return {"content": [{"type": "text", "text": text_out}], "isError": False}
            except (PermissionError, KeyError, ValueError, FileNotFoundError) as exc:
                return {
                    "content": [{"type": "text", "text": f"Erişim reddedildi veya dosya bulunamadı: {exc}"}],
                    "isError": True,
                }
            except Exception as exc:
                return {
                    "content": [{"type": "text", "text": f"Dosya okuma hatası: {exc}"}],
                    "isError": True,
                }

        if tool_name == "submit_project_abstract":
            if not isinstance(arguments, dict):
                return {
                    "content": [{"type": "text", "text": "Hata: Geçersiz argüman formatı."}],
                    "isError": True,
                }

            turkish_ozet = str(arguments.get("turkish_ozet") or "").strip()
            english_abstract = str(arguments.get("english_abstract") or "").strip()
            raw_keywords = arguments.get("keywords")
            full_report = bool(arguments.get("full_report", False))

            if not turkish_ozet and not english_abstract:
                return {
                    "content": [
                        {
                            "type": "text",
                            "text": "Hata: En az bir özet metni (turkish_ozet veya english_abstract) gereklidir.",
                        }
                    ],
                    "isError": True,
                }

            if isinstance(raw_keywords, list):
                keywords = [str(k).strip() for k in raw_keywords if str(k).strip()]
            elif isinstance(raw_keywords, str):
                keywords = [k.strip() for k in raw_keywords.split(",") if k.strip()]
            else:
                keywords = []

            with self._lock:
                if self._submitted:
                    return {
                        "content": [
                            {
                                "type": "text",
                                "text": "Bu tek seferlik oturumda özet zaten teslim edildi.",
                            }
                        ],
                        "isError": True,
                    }
                self._submitted = True

            payload: Dict[str, Any] = {
                "turkish_ozet": turkish_ozet,
                "english_abstract": english_abstract,
                "keywords": keywords,
                "full_report": full_report,
            }

            try:
                cb_result = self._on_abstract_submitted(payload)
            except Exception as exc:
                with self._lock:
                    self._submitted = False
                return {
                    "content": [{"type": "text", "text": f"Özet kaydedilirken hata oluştu: {exc}"}],
                    "isError": True,
                }

            # Yanıt istemciye ulaştıktan hemen sonra sunucuyu tek seferlik kapat
            self._schedule_post_submit_shutdown(delay_seconds=0.3)

            summary_msg = "Akademik özet LabMate projesine başarıyla kaydedildi. Tek seferlik oturum kapatılıyor."
            if isinstance(cb_result, dict) and cb_result.get("tex_path"):
                summary_msg += f" LaTeX dosyası: {os.path.basename(str(cb_result['tex_path']))}"
            return {
                "content": [{"type": "text", "text": summary_msg}],
                "isError": False,
            }

        return {
            "content": [{"type": "text", "text": f"Bilinmeyen araç: {tool_name}"}],
            "isError": True,
        }

    def _handle_jsonrpc(self, payload: Dict[str, Any]) -> Tuple[int, Optional[Dict[str, Any]]]:
        """Tekil JSON-RPC 2.0 isteğini işler ve (http_status, json_response_or_None) döner."""
        if not isinstance(payload, dict) or payload.get("jsonrpc") != "2.0":
            return 400, {
                "jsonrpc": "2.0",
                "id": payload.get("id") if isinstance(payload, dict) else None,
                "error": {"code": -32600, "message": "Geçersiz JSON-RPC 2.0 isteği."},
            }

        req_id = payload.get("id")
        method = str(payload.get("method") or "")
        params = payload.get("params") if isinstance(payload.get("params"), dict) else {}

        if method == "initialize":
            client_version = str(params.get("protocolVersion") or "")
            protocol_version = (
                client_version
                if client_version in SUPPORTED_PROTOCOL_VERSIONS
                else DEFAULT_PROTOCOL_VERSION
            )
            return 200, {
                "jsonrpc": "2.0",
                "id": req_id,
                "result": {
                    "protocolVersion": protocol_version,
                    "capabilities": {"tools": {}},
                    "serverInfo": {
                        "name": "labmate-ephemeral-mcp",
                        "version": "1.0.0",
                    },
                    "instructions": _build_server_instructions(),
                },
            }

        if method in ("notifications/initialized", "initialized"):
            if req_id is None:
                return 202, None
            return 200, {"jsonrpc": "2.0", "id": req_id, "result": {}}

        if method == "ping":
            return 200, {"jsonrpc": "2.0", "id": req_id, "result": {}}

        if method == "tools/list":
            return 200, {
                "jsonrpc": "2.0",
                "id": req_id,
                "result": {"tools": _build_mcp_tools_schema()},
            }

        if method == "tools/call":
            tool_name = str(params.get("name") or "")
            tool_args = params.get("arguments")
            if tool_args is None:
                tool_args = {}
            result = self._handle_tool_call(tool_name, tool_args)
            return 200, {
                "jsonrpc": "2.0",
                "id": req_id,
                "result": result,
            }

        # Bilinmeyen bildirim ise 202, istek ise Method not found
        if req_id is None:
            return 202, None
        return 200, {
            "jsonrpc": "2.0",
            "id": req_id,
            "error": {"code": -32601, "message": f"Desteklenmeyen metod: {method}"},
        }

    def _make_handler_class(self):
        """Bu EphemeralMCPServer örneğine bağlı HTTP istek işleyici sınıfını üretir."""
        outer = self

        class _MCPRequestHandler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, format: str, *args: Any) -> None:
                # Hassas başlık/token sızıntısını önlemek için standart erişim loglarını sustur
                return

            def _send_json(self, status_code: int, body: Optional[Dict[str, Any]]) -> None:
                if body is None:
                    self.send_response(status_code)
                    self.send_header("Content-Length", "0")
                    self.send_header("Cache-Control", "no-store")
                    self.end_headers()
                    return

                encoded = json.dumps(body, ensure_ascii=False).encode("utf-8")
                self.send_response(status_code)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(encoded)))
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                self.wfile.write(encoded)

            def do_GET(self) -> None:
                path = self.path.split("?", 1)[0]
                if path == "/health":
                    self._send_json(200, {"status": "ok"})
                    return
                self._send_json(404, {"error": "Not found"})

            def do_POST(self) -> None:
                path = self.path.split("?", 1)[0]
                if path != "/mcp":
                    self._send_json(404, {"error": "Not found"})
                    return

                auth_header = self.headers.get("Authorization")
                if not outer._verify_bearer_token(auth_header):
                    self._send_json(
                        401,
                        {
                            "jsonrpc": "2.0",
                            "id": None,
                            "error": {
                                "code": -32001,
                                "message": "Yetkisiz erişim: geçersiz veya süresi dolmuş Bearer token.",
                            },
                        },
                    )
                    return

                try:
                    content_length = int(self.headers.get("Content-Length", "0"))
                except ValueError:
                    content_length = -1

                if content_length < 0 or content_length > MAX_REQUEST_BODY_BYTES:
                    self._send_json(
                        413,
                        {
                            "jsonrpc": "2.0",
                            "id": None,
                            "error": {"code": -32600, "message": "İstek boyutu geçersiz veya çok büyük."},
                        },
                    )
                    return

                raw_body = self.rfile.read(content_length) if content_length > 0 else b""
                try:
                    parsed = json.loads(raw_body.decode("utf-8"))
                except Exception:
                    self._send_json(
                        400,
                        {
                            "jsonrpc": "2.0",
                            "id": None,
                            "error": {"code": -32700, "message": "Geçersiz JSON gövdesi."},
                        },
                    )
                    return

                status_code, resp_body = outer._handle_jsonrpc(parsed)
                self._send_json(status_code, resp_body)

            def do_PUT(self) -> None:
                self._send_json(405, {"error": "Method not allowed"})

            def do_DELETE(self) -> None:
                self._send_json(405, {"error": "Method not allowed"})

        return _MCPRequestHandler

    def build_client_configs(self, python_exe: str, bridge_script_path: str) -> Dict[str, Any]:
        """Antigravity/HTTP ve Claude Desktop/STDIO istemcileri için yapılandırma ve hazır istem üretir."""
        http_url = self.mcp_url
        token = self.token
        expires_at_iso = self.expires_at.isoformat() if self.expires_at else ""

        antigravity_obj = {
            "mcpServers": {
                CLAUDE_TEMP_SERVER_KEY: {
                    "serverUrl": http_url,
                    "headers": {
                        "Authorization": f"Bearer {token}",
                    },
                }
            }
        }

        stdio_entry = {
            "command": python_exe,
            "args": [
                bridge_script_path,
                "--url",
                http_url,
                "--token",
                token,
            ],
        }
        claude_obj = {
            "mcpServers": {
                CLAUDE_TEMP_SERVER_KEY: stdio_entry,
            }
        }

        suggested_prompt = (
            "LabMate'in tek seferlik `labmate-oneshot` MCP sunucusuna bağlan. "
            "Önce `get_darwin_rules_and_project_info` aracını çağırarak Darwin v3.0 kurallarını ve "
            "aktif proje bilgilerini al. Ardından `list_approved_files` ile onaylı dosyaları kontrol et "
            "ve gerekli dosyaları `read_approved_file` ile oku. Tüm istatistiksel bulguları ve "
            "p-değerlerini koruyarak Amaç/Yöntem/Bulgular/Sonuç yapısında C2 Akademik Türkçe özet, "
            "akademik İngilizce Abstract ve 3-6 anahtar kelime hazırla; son olarak "
            "`submit_project_abstract` aracını çağırarak sonucu LabMate projesine kaydet."
        )

        return {
            "http_url": http_url,
            "token": token,
            "expires_at": expires_at_iso,
            "antigravity_http_config": json.dumps(antigravity_obj, ensure_ascii=False, indent=2),
            "claude_desktop_stdio_config": json.dumps(claude_obj, ensure_ascii=False, indent=2),
            "claude_stdio_entry": stdio_entry,
            "suggested_prompt": suggested_prompt,
        }


def find_claude_desktop_config_path() -> Optional[str]:
    """İşletim sistemine göre Claude Desktop yapılandırma dosyasının standart yolunu döndürür."""
    platform = sys.platform
    if platform.startswith("linux"):
        return os.path.expanduser("~/.config/Claude/claude_desktop_config.json")
    if platform == "darwin":
        return os.path.expanduser("~/Library/Application Support/Claude/claude_desktop_config.json")
    if platform in ("win32", "cygwin"):
        appdata = os.environ.get("APPDATA")
        if not appdata:
            return None
        return os.path.join(appdata, "Claude", "claude_desktop_config.json")
    return None


def install_claude_temp_config(config_path: str, entry: Dict[str, Any]) -> Tuple[bool, str]:
    """Claude Desktop config dosyasını yedekleyip yalnızca mcpServers['labmate-oneshot'] ekler."""
    if not config_path or not isinstance(entry, dict):
        return False, "Geçersiz yapılandırma yolu veya sunucu girdisi."

    try:
        parent_dir = os.path.dirname(os.path.abspath(config_path))
        if parent_dir:
            os.makedirs(parent_dir, exist_ok=True)

        data: Dict[str, Any] = {}
        if os.path.exists(config_path):
            backup_path = f"{config_path}.labmate.bak"
            shutil.copy2(config_path, backup_path)
            with open(config_path, "r", encoding="utf-8") as f:
                raw = f.read().strip()
            if raw:
                loaded = json.loads(raw)
                if not isinstance(loaded, dict):
                    return False, "Mevcut Claude config dosyası geçerli bir JSON nesnesi değil."
                data = loaded

        servers = data.get("mcpServers")
        if servers is None:
            servers = {}
            data["mcpServers"] = servers
        elif not isinstance(servers, dict):
            return False, "Mevcut Claude config içindeki 'mcpServers' alanı geçersiz."

        servers[CLAUDE_TEMP_SERVER_KEY] = entry

        tmp_path = f"{config_path}.labmate.tmp"
        with open(tmp_path, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
            f.write("\n")
        os.replace(tmp_path, config_path)
        return True, f"Claude Desktop geçici sunucu girdisi eklendi ({CLAUDE_TEMP_SERVER_KEY})."
    except Exception as exc:
        return False, f"Claude config güncellenemedi: {exc}"


def remove_claude_temp_config(config_path: str) -> Tuple[bool, str]:
    """Claude Desktop config dosyasından yalnızca mcpServers['labmate-oneshot'] anahtarını temizler."""
    if not config_path:
        return False, "Geçersiz yapılandırma yolu."
    if not os.path.exists(config_path):
        return True, "Yapılandırma dosyası bulunamadı; temizlenecek kayıt yok."

    try:
        with open(config_path, "r", encoding="utf-8") as f:
            raw = f.read().strip()
        if not raw:
            return True, "Yapılandırma dosyası boş; temizlenecek kayıt yok."

        data = json.loads(raw)
        if not isinstance(data, dict):
            return False, "Yapılandırma dosyası geçerli bir JSON nesnesi değil."

        servers = data.get("mcpServers")
        if not isinstance(servers, dict) or CLAUDE_TEMP_SERVER_KEY not in servers:
            return True, "Geçici LabMate MCP kaydı zaten mevcut değil."

        del servers[CLAUDE_TEMP_SERVER_KEY]

        tmp_path = f"{config_path}.labmate.tmp"
        with open(tmp_path, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
            f.write("\n")
        os.replace(tmp_path, config_path)
        return True, f"Claude Desktop geçici sunucu girdisi temizlendi ({CLAUDE_TEMP_SERVER_KEY})."
    except Exception as exc:
        return False, f"Claude config temizlenemedi: {exc}"
