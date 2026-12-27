# -*- coding: utf-8 -*-
"""
core/ai — LabMate Darwin AI Çekirdek Modülleri (Faz 1 + Proje Bazlı Sohbet RAG)
"""

from core.ai import abstract_service, doc_rag, mcp_ephemeral
from core.ai.abstract_service import (
    build_academic_abstract_prompt,
    parse_abstract_response,
    save_abstract_to_project,
)
from core.ai.chat_rag import ProjectChatRAG, normalize_turkish_text, sanitize_project_name
from core.ai.context_guard import (
    ALLOWED_EXTENSIONS,
    BLOCKED_EXTENSIONS,
    DARWIN_SYSTEM_RULES,
    ProjectContextGuard,
    extract_file_text,
)
from core.ai.key_vault import DEFAULT_VAULT_PATH, SERVICE_NAME, KeyVault
from core.ai.llm_client import PROVIDER_DEFAULTS, LLMClient, LLMClientError
from core.ai.mcp_ephemeral import (
    CLAUDE_TEMP_SERVER_KEY,
    EphemeralMCPServer,
    find_claude_desktop_config_path,
    install_claude_temp_config,
    remove_claude_temp_config,
)

__all__ = [
    "abstract_service",
    "doc_rag",
    "mcp_ephemeral",
    "KeyVault",
    "SERVICE_NAME",
    "DEFAULT_VAULT_PATH",
    "LLMClient",
    "LLMClientError",
    "PROVIDER_DEFAULTS",
    "DARWIN_SYSTEM_RULES",
    "ALLOWED_EXTENSIONS",
    "BLOCKED_EXTENSIONS",
    "ProjectContextGuard",
    "extract_file_text",
    "ProjectChatRAG",
    "normalize_turkish_text",
    "sanitize_project_name",
    "build_academic_abstract_prompt",
    "parse_abstract_response",
    "save_abstract_to_project",
    "CLAUDE_TEMP_SERVER_KEY",
    "EphemeralMCPServer",
    "find_claude_desktop_config_path",
    "install_claude_temp_config",
    "remove_claude_temp_config",
]
