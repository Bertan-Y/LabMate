#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
core/ai/mcp_stdio_bridge.py — LabMate Tek Seferlik MCP STDIO -> HTTP Köprüsü.

Claude Desktop gibi STDIO tabanlı MCP istemcilerinden gelen satır bazlı
JSON-RPC 2.0 mesajlarını yerel LabMate EphemeralMCPServer HTTP endpoint'ine
(`http://127.0.0.1:<port>/mcp`) Bearer token ile iletir.
"""

from __future__ import annotations

import argparse
import json
import sys
import urllib.error
import urllib.parse
import urllib.request
from typing import Optional


def _is_loopback_url(url: str) -> bool:
    """Zero-Trust: Köprü yalnızca yerel loopback (127.0.0.1 / localhost) adreslerine bağlanır."""
    try:
        parsed = urllib.parse.urlparse(url)
        return parsed.scheme == "http" and parsed.hostname in ("127.0.0.1", "localhost")
    except Exception:
        return False


def _forward_message(url: str, token: str, payload_bytes: bytes, timeout: float = 30.0) -> Optional[str]:
    """Tek bir JSON-RPC mesajını HTTP POST ile iletir; yanıt metnini (veya bildirimde None) döner."""
    req = urllib.request.Request(
        url=url,
        data=payload_bytes,
        method="POST",
        headers={
            "Content-Type": "application/json; charset=utf-8",
            "Accept": "application/json",
            "Authorization": f"Bearer {token}",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            status = getattr(resp, "status", 200)
            body = resp.read().decode("utf-8", errors="replace").strip()
            if status == 202 or not body:
                return None
            return body
    except urllib.error.HTTPError as exc:
        body = exc.read().decode("utf-8", errors="replace").strip()
        if body:
            return body
        return json.dumps(
            {
                "jsonrpc": "2.0",
                "id": None,
                "error": {"code": -32000, "message": f"HTTP hatası: {exc.code}"},
            },
            ensure_ascii=False,
        )
    except Exception as exc:
        # İstek bir JSON-RPC id taşıyorsa anlamlı hata yanıtı üret
        req_id = None
        try:
            parsed = json.loads(payload_bytes.decode("utf-8"))
            if isinstance(parsed, dict):
                req_id = parsed.get("id")
        except Exception:
            req_id = None
        if req_id is None:
            return None
        return json.dumps(
            {
                "jsonrpc": "2.0",
                "id": req_id,
                "error": {
                    "code": -32000,
                    "message": f"LabMate MCP sunucusuna ulaşılamadı: {exc}",
                },
            },
            ensure_ascii=False,
        )


def run_bridge(url: str, token: str, timeout: float = 30.0) -> int:
    """stdin satırlarını okuyup HTTP MCP sunucusuna ileten ana döngü."""
    if not _is_loopback_url(url):
        sys.stderr.write("Hata: Güvenlik gereği yalnızca http://127.0.0.1 veya http://localhost desteklenir.\n")
        sys.stderr.flush()
        return 2

    for raw_line in sys.stdin:
        line = raw_line.strip()
        if not line:
            continue

        response_text = _forward_message(url, token, line.encode("utf-8"), timeout=timeout)
        if response_text:
            # STDIO MCP protokolü tek satır JSON-RPC mesajı bekler
            compact = response_text.replace("\r", " ").replace("\n", " ").strip()
            sys.stdout.write(compact + "\n")
            sys.stdout.flush()

    return 0


def main(argv: Optional[list[str]] = None) -> int:
    """Komut satırı giriş noktası."""
    parser = argparse.ArgumentParser(description="LabMate Ephemeral MCP STDIO->HTTP köprüsü")
    parser.add_argument("--url", required=True, help="Yerel MCP endpoint URL'i (http://127.0.0.1:<port>/mcp)")
    parser.add_argument("--token", required=True, help="Tek kullanımlık Bearer erişim anahtarı")
    parser.add_argument("--timeout", type=float, default=30.0, help="HTTP zaman aşımı (saniye)")
    args = parser.parse_args(argv)
    return run_bridge(args.url, args.token, timeout=args.timeout)


if __name__ == "__main__":
    raise SystemExit(main())
