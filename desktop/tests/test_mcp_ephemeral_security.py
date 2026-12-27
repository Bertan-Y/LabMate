# -*- coding: utf-8 -*-
"""EphemeralMCPServer tek seferlik yerel MCP güvenlik ve yaşam döngüsü testleri."""

from __future__ import annotations

import json
import time
from typing import Any, Dict, List

import httpx
import pytest

from core.ai.context_guard import ProjectContextGuard
from core.ai.mcp_ephemeral import (
    CLAUDE_TEMP_SERVER_KEY,
    EphemeralMCPServer,
    install_claude_temp_config,
    remove_claude_temp_config,
)


def _rpc(
    url: str,
    method: str,
    params: Dict[str, Any] | None = None,
    token: str | None = None,
    req_id: int = 1,
) -> httpx.Response:
    headers = {"Content-Type": "application/json"}
    if token is not None:
        headers["Authorization"] = f"Bearer {token}"
    payload: Dict[str, Any] = {"jsonrpc": "2.0", "id": req_id, "method": method}
    if params is not None:
        payload["params"] = params
    return httpx.post(url, headers=headers, json=payload, timeout=5.0)


def _wait_until(predicate, timeout: float = 2.5, step: float = 0.05) -> bool:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if predicate():
            return True
        time.sleep(step)
    return predicate()


def test_mcp_server_localhost_health_auth_and_tools(tmp_path):
    approved_file = tmp_path / "sonuclar.txt"
    approved_file.write_text("Kontrol grubu: 10.2, Deney grubu: 18.7 (p=0.001)", encoding="utf-8")

    secret_file = tmp_path / "onaysiz.txt"
    secret_file.write_text("GİZLİ İÇERİK", encoding="utf-8")

    project = {
        "id": "proj_mcp",
        "ad": "Protein Katlanma Çalışması",
        "aciklama": "Termal kararlılık analizi",
        "dosyalar": [
            {"id": "fid_ok", "type": "file", "name": "sonuclar.txt", "path": str(approved_file)},
            {"id": "fid_no", "type": "file", "name": "onaysiz.txt", "path": str(secret_file)},
        ],
    }
    guard = ProjectContextGuard(project=project, approved_file_ids=["fid_ok"])

    submitted_payloads: List[Dict[str, Any]] = []
    statuses: List[str] = []

    server = EphemeralMCPServer(
        context_guard=guard,
        on_abstract_submitted=lambda payload: submitted_payloads.append(payload) or {"tex_path": "/tmp/out.tex"},
        on_status_change=lambda st, detail="": statuses.append(st),
        ttl_seconds=60,
    )

    try:
        info = server.start()
        assert server.host == "127.0.0.1"
        assert info["url"].startswith("http://127.0.0.1:")
        assert info["token"]
        assert server.is_running is True

        # 1) GET /health 200 OK
        health = httpx.get(server.health_url, timeout=5.0)
        assert health.status_code == 200
        assert health.json() == {"status": "ok"}

        # 2) POST /mcp token'sız veya yanlış token -> 401 Unauthorized
        r_no_auth = _rpc(server.mcp_url, "tools/list", token=None)
        assert r_no_auth.status_code == 401

        r_bad_auth = _rpc(server.mcp_url, "tools/list", token="yanlis-token-123")
        assert r_bad_auth.status_code == 401

        # 3) Doğru Bearer token ile initialize
        r_init = _rpc(
            server.mcp_url,
            "initialize",
            params={"protocolVersion": "2025-03-26"},
            token=info["token"],
        )
        assert r_init.status_code == 200
        init_res = r_init.json()["result"]
        assert init_res["protocolVersion"] == "2025-03-26"
        assert init_res["serverInfo"]["name"] == "labmate-ephemeral-mcp"
        assert "Darwin" in init_res["instructions"]

        # 4) tools/list -> tam 4 araç
        r_list = _rpc(server.mcp_url, "tools/list", token=info["token"], req_id=2)
        assert r_list.status_code == 200
        tool_names = [t["name"] for t in r_list.json()["result"]["tools"]]
        assert tool_names == [
            "get_darwin_rules_and_project_info",
            "list_approved_files",
            "read_approved_file",
            "submit_project_abstract",
        ]

        # 5) get_darwin_rules_and_project_info
        r_rules = _rpc(
            server.mcp_url,
            "tools/call",
            params={"name": "get_darwin_rules_and_project_info", "arguments": {}},
            token=info["token"],
            req_id=3,
        )
        assert r_rules.status_code == 200
        rules_res = r_rules.json()["result"]
        assert rules_res["isError"] is False
        rules_text = rules_res["content"][0]["text"]
        assert "Darwin v3.0" in rules_text
        assert "Protein Katlanma Çalışması" in rules_text

        # 6) read_approved_file: onaylı file_id başarılı
        r_read_ok = _rpc(
            server.mcp_url,
            "tools/call",
            params={"name": "read_approved_file", "arguments": {"file_id": "fid_ok"}},
            token=info["token"],
            req_id=4,
        )
        assert r_read_ok.status_code == 200
        read_ok_res = r_read_ok.json()["result"]
        assert read_ok_res["isError"] is False
        assert "p=0.001" in read_ok_res["content"][0]["text"]

        # 7) read_approved_file: onaylı olmayan file_id ve path traversal reddedilir
        for bad_args in (
            {"file_id": "fid_no"},
            {"file_id": "../../etc/passwd"},
            {"path": "/etc/passwd"},
            {"file_path": "../../etc/passwd", "file_id": "fid_ok"},
        ):
            r_bad = _rpc(
                server.mcp_url,
                "tools/call",
                params={"name": "read_approved_file", "arguments": bad_args},
                token=info["token"],
                req_id=5,
            )
            assert r_bad.status_code == 200
            bad_res = r_bad.json()["result"]
            assert bad_res["isError"] is True
            assert "GİZLİ İÇERİK" not in bad_res["content"][0]["text"]

        # 8) submit_project_abstract -> callback tetiklenir ve sunucu otomatik kapanır
        r_sub = _rpc(
            server.mcp_url,
            "tools/call",
            params={
                "name": "submit_project_abstract",
                "arguments": {
                    "turkish_ozet": "Termal kararlılık anlamlı artış göstermiştir (p=0.001).",
                    "english_abstract": "Thermal stability increased significantly (p=0.001).",
                    "keywords": ["protein", "katlanma", "termal kararlılık"],
                    "full_report": False,
                },
            },
            token=info["token"],
            req_id=6,
        )
        assert r_sub.status_code == 200
        sub_res = r_sub.json()["result"]
        assert sub_res["isError"] is False
        assert len(submitted_payloads) == 1
        assert submitted_payloads[0]["keywords"] == ["protein", "katlanma", "termal kararlılık"]

        # Otomatik tek seferlik kapanışı bekle
        assert _wait_until(
            lambda: (not server.is_running) and server.status == "completed",
            timeout=2.5,
        ) is True
        assert server.status == "completed"
        assert "completed" in statuses

        # Kapanış sonrası yeni istek başarısız olmalı (bağlantı reddi veya 401)
        with pytest.raises(httpx.RequestError):
            _rpc(server.mcp_url, "tools/list", token=info["token"], req_id=7)
    finally:
        server.stop()


def test_mcp_server_short_ttl_expires_and_shuts_down():
    guard = ProjectContextGuard(project={"id": "p_ttl", "ad": "TTL Test", "dosyalar": []}, approved_file_ids=[])
    statuses: List[str] = []

    server = EphemeralMCPServer(
        context_guard=guard,
        on_abstract_submitted=lambda payload: None,
        on_status_change=lambda st, detail="": statuses.append(st),
        ttl_seconds=0.4,
    )

    try:
        info = server.start()
        assert server.is_running is True
        assert info["token"]

        assert _wait_until(
            lambda: (not server.is_running) and server.status == "expired",
            timeout=2.5,
        ) is True
        assert server.status == "expired"
        assert "expired" in statuses
        assert server.token == ""
    finally:
        server.stop()


def test_claude_temp_config_install_and_remove_preserves_existing_servers(tmp_path):
    cfg_path = tmp_path / "claude_desktop_config.json"
    initial_cfg = {
        "theme": "dark",
        "mcpServers": {
            "existing-server": {
                "command": "node",
                "args": ["server.js"],
            }
        },
    }
    cfg_path.write_text(json.dumps(initial_cfg, indent=2), encoding="utf-8")

    oneshot_entry = {
        "command": "/usr/bin/python3",
        "args": ["mcp_stdio_bridge.py", "--url", "http://127.0.0.1:9999/mcp", "--token", "tok"],
    }

    ok_ins, msg_ins = install_claude_temp_config(str(cfg_path), oneshot_entry)
    assert ok_ins is True
    assert CLAUDE_TEMP_SERVER_KEY in msg_ins

    # Yedek dosya oluşturulmuş olmalı
    backup_path = tmp_path / "claude_desktop_config.json.labmate.bak"
    assert backup_path.exists()

    loaded_after_install = json.loads(cfg_path.read_text(encoding="utf-8"))
    assert loaded_after_install["theme"] == "dark"
    assert "existing-server" in loaded_after_install["mcpServers"]
    assert loaded_after_install["mcpServers"][CLAUDE_TEMP_SERVER_KEY] == oneshot_entry

    # Temizleme yalnızca labmate-oneshot kaydını kaldırmalı
    ok_rem, msg_rem = remove_claude_temp_config(str(cfg_path))
    assert ok_rem is True
    assert CLAUDE_TEMP_SERVER_KEY in msg_rem

    loaded_after_remove = json.loads(cfg_path.read_text(encoding="utf-8"))
    assert loaded_after_remove["theme"] == "dark"
    assert "existing-server" in loaded_after_remove["mcpServers"]
    assert CLAUDE_TEMP_SERVER_KEY not in loaded_after_remove["mcpServers"]
