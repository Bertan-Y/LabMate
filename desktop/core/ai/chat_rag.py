# -*- coding: utf-8 -*-
"""
core/ai/chat_rag.py — LabMate Proje Bazlı Sohbet RAG Hafızası

Her proje için `{sanitized_proj_name}_Darwin_Hafiza_RAG.jsonl` dosyasını proje
dosyaları dizininde (`uploads_dir`) saklar ve yalnızca o projeye ait geçmiş
sohbet turlarını Türkçe normalizasyonlu BM25 + zaman yakınlığı skoruyla sorgular.

Zero-Trust kuralı:
- Path traversal kesinlikle engellenir.
- Projeler arası (cross-project) veri sızıntısı asla olmaz.
"""

from __future__ import annotations

import datetime
import json
import math
import os
import re
import threading
import time
import unicodedata
import uuid
from collections import Counter
from typing import Any, Dict, List, Optional


_TR_MAP = str.maketrans({
    "İ": "i", "I": "i", "ı": "i",
    "Ş": "s", "ş": "s",
    "Ğ": "g", "ğ": "g",
    "Ü": "u", "ü": "u",
    "Ö": "o", "ö": "o",
    "Ç": "c", "ç": "c",
})

_NON_ALNUM_RE = re.compile(r"[^a-z0-9]+")
_SANITIZE_NAME_RE = re.compile(r"[^A-Za-z0-9_-]+")


def normalize_turkish_text(text: str) -> str:
    """Türkçe karakterleri ASCII karşılıklarına indirger (çğıöşü -> cgiosu)."""
    if not text:
        return ""
    mapped = text.translate(_TR_MAP).lower()
    decomposed = unicodedata.normalize("NFD", mapped)
    stripped = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    return _NON_ALNUM_RE.sub(" ", stripped).strip()


def _tokenize(text: str) -> List[str]:
    norm = normalize_turkish_text(text)
    if not norm:
        return []
    return [tok for tok in norm.split() if len(tok) >= 2]


def sanitize_project_name(name: str) -> str:
    """Proje adını dosya adı için güvenli hale getirir."""
    raw = (name or "Proje").strip()
    mapped = raw.translate(_TR_MAP)
    decomposed = unicodedata.normalize("NFD", mapped)
    ascii_only = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    cleaned = _SANITIZE_NAME_RE.sub("_", ascii_only).strip("._-")
    return (cleaned or "Proje")[:80]


class ProjectChatRAG:
    """Proje bazlı JSONL sohbet hafızası ve Türkçe BM25 arama yöneticisi."""

    def __init__(self) -> None:
        self._lock = threading.RLock()

    @staticmethod
    def _get_project_id(project: Dict[str, Any]) -> str:
        pid = str((project or {}).get("id") or "").strip()
        if not pid:
            pid = sanitize_project_name(str((project or {}).get("ad") or "default"))
        if ".." in pid or "/" in pid or "\\" in pid or "\x00" in pid:
            raise ValueError(f"Güvensiz project_id reddedildi: {pid!r}")
        return pid

    @staticmethod
    def get_rag_filename(project: Dict[str, Any]) -> str:
        proj_name = sanitize_project_name(str((project or {}).get("ad") or "Proje"))
        return f"{proj_name}_Darwin_Hafiza_RAG.jsonl"

    @classmethod
    def _resolve_rag_path(cls, project: Dict[str, Any], uploads_dir: str) -> str:
        if not uploads_dir or not isinstance(uploads_dir, str):
            raise ValueError("Geçerli bir uploads_dir belirtilmelidir.")
        os.makedirs(uploads_dir, exist_ok=True)
        root_real = os.path.realpath(uploads_dir)
        filename = cls.get_rag_filename(project)
        candidate = os.path.join(root_real, filename)
        target_real = os.path.realpath(candidate)
        if os.path.normcase(os.path.commonpath([root_real, target_real])) != os.path.normcase(root_real):
            raise ValueError("Güvenlik engeli: RAG dosya yolu proje dizini dışına çıkamaz.")
        return target_real

    def ensure_project_file_entry(
        self, project: Dict[str, Any], uploads_dir: str
    ) -> Dict[str, Any]:
        """Projenin `dosyalar` listesinde RAG hafıza kaydı yoksa oluşturur ve döndürür."""
        with self._lock:
            pid = self._get_project_id(project)
            rag_path = self._resolve_rag_path(project, uploads_dir)
            rag_name = os.path.basename(rag_path)

            if not os.path.exists(rag_path):
                with open(rag_path, "a", encoding="utf-8"):
                    pass

            files = project.setdefault("dosyalar", [])
            for entry in files:
                if not isinstance(entry, dict):
                    continue
                if entry.get("is_darwin_rag") or entry.get("path") == rag_path or entry.get("name") == rag_name:
                    entry["name"] = rag_name
                    entry["path"] = rag_path
                    entry["type"] = "file"
                    entry.setdefault("parent", "")
                    entry["is_darwin_rag"] = True
                    return entry

            new_entry: Dict[str, Any] = {
                "id": f"darwin_rag_{pid}",
                "type": "file",
                "name": rag_name,
                "path": rag_path,
                "parent": "",
                "is_darwin_rag": True,
            }
            files.append(new_entry)
            return new_entry

    def _read_all_turns(self, project: Dict[str, Any], uploads_dir: str) -> List[Dict[str, Any]]:
        pid = self._get_project_id(project)
        rag_path = self._resolve_rag_path(project, uploads_dir)
        if not os.path.isfile(rag_path) or os.path.islink(rag_path):
            return []

        turns: List[Dict[str, Any]] = []
        with self._lock:
            try:
                with open(rag_path, "r", encoding="utf-8") as fh:
                    for raw_line in fh:
                        line = raw_line.strip()
                        if not line:
                            continue
                        try:
                            rec = json.loads(line)
                        except json.JSONDecodeError:
                            continue
                        if not isinstance(rec, dict):
                            continue
                        # Kesin proje izolasyonu: başka project_id içeren satırları yoksay
                        rec_pid = str(rec.get("project_id") or "")
                        if rec_pid and rec_pid != pid:
                            continue
                        turns.append(rec)
            except OSError:
                return []
        return turns

    def append_turn(
        self,
        project: Dict[str, Any],
        uploads_dir: str,
        user_msg: str,
        assistant_msg: str,
        provider: str = "",
        approved_files: Optional[List[str]] = None,
        rag_manager: Any = None,
    ) -> Dict[str, Any]:
        """Yeni bir sohbet turunu projenin JSONL hafızasına (ve opsiyonel rag_manager'a) ekler."""
        with self._lock:
            pid = self._get_project_id(project)
            entry = self.ensure_project_file_entry(project, uploads_dir)
            rag_path = entry["path"]

            now_ts = time.time()
            iso_time = datetime.datetime.fromtimestamp(
                now_ts, tz=datetime.timezone.utc
            ).isoformat()

            record: Dict[str, Any] = {
                "id": uuid.uuid4().hex,
                "project_id": pid,
                "timestamp": now_ts,
                "iso_time": iso_time,
                "user": str(user_msg or ""),
                "assistant": str(assistant_msg or ""),
                "provider": str(provider or ""),
                "approved_files": list(approved_files or []),
            }

            with open(rag_path, "a", encoding="utf-8") as fh:
                fh.write(json.dumps(record, ensure_ascii=False) + "\n")
                fh.flush()

        # Opsiyonel Chroma/RAGManager entegrasyonu (best-effort, hata olursa sessizce geç)
        if rag_manager is not None:
            try:
                if hasattr(rag_manager, "set_project"):
                    rag_manager.set_project(pid)
                if hasattr(rag_manager, "add_conversation_turn"):
                    rag_manager.add_conversation_turn(
                        str(user_msg or ""), str(assistant_msg or "")
                    )
            except Exception:
                pass

        return record

    def load_recent_turns(
        self, project: Dict[str, Any], uploads_dir: str, limit: int = 20
    ) -> List[Dict[str, Any]]:
        """Projenin son `limit` sohbet turunu kronolojik sırada döndürür."""
        if limit <= 0:
            return []
        turns = self._read_all_turns(project, uploads_dir)
        return turns[-limit:]

    def query_memory(
        self,
        project: Dict[str, Any],
        uploads_dir: str,
        query_text: str,
        top_k: int = 4,
        rag_manager: Any = None,
    ) -> List[Dict[str, Any]]:
        """Sadece bu projenin sohbet hafızasından en alakalı `top_k` turu getirir.

        Türkçe normalizasyonlu BM25 (k1=1.5, b=0.75) + zaman yakınlığı skoru kullanır.
        `rag_manager` verilmişse yalnızca aynı `project_id` sonuçlarını birleştirir.
        """
        if top_k <= 0:
            return []
        pid = self._get_project_id(project)
        turns = self._read_all_turns(project, uploads_dir)
        query_tokens = _tokenize(query_text)

        scored: List[tuple[float, Dict[str, Any]]] = []

        if turns:
            docs_tokens = [
                _tokenize(f"{t.get('user', '')} {t.get('assistant', '')}")
                for t in turns
            ]
            num_docs = len(docs_tokens)
            avgdl = (
                sum(len(dt) for dt in docs_tokens) / num_docs if num_docs > 0 else 1.0
            ) or 1.0

            # Belge frekansları (DF)
            df: Counter[str] = Counter()
            for dt in docs_tokens:
                for tok in set(dt):
                    df[tok] += 1

            k1 = 1.5
            b = 0.75
            now_ts = time.time()

            for idx, (turn, dt) in enumerate(zip(turns, docs_tokens)):
                bm25_score = 0.0
                if query_tokens and dt:
                    tf = Counter(dt)
                    dl = len(dt)
                    for qtok in query_tokens:
                        freq = tf.get(qtok, 0)
                        if freq == 0:
                            continue
                        n_q = df.get(qtok, 0)
                        idf = math.log(1.0 + (num_docs - n_q + 0.5) / (n_q + 0.5))
                        denom = freq + k1 * (1.0 - b + b * (dl / avgdl))
                        bm25_score += idf * ((freq * (k1 + 1.0)) / denom)

                # Zaman yakınlığı bonusu (son 7 gün içinde hafif üstünlük)
                ts = float(turn.get("timestamp") or 0.0)
                age_hours = max(0.0, (now_ts - ts) / 3600.0) if ts > 0 else 168.0
                recency_bonus = 0.15 / (1.0 + age_hours / 24.0)

                if query_tokens:
                    if bm25_score > 0.0:
                        total_score = bm25_score + recency_bonus
                        item = dict(turn)
                        item["score"] = round(total_score, 4)
                        item["source"] = "jsonl_rag"
                        scored.append((total_score, item))
                else:
                    # Boş sorguda en güncel turları döndür
                    order_score = (idx + 1) / max(1, num_docs) + recency_bonus
                    item = dict(turn)
                    item["score"] = round(order_score, 4)
                    item["source"] = "jsonl_rag"
                    scored.append((order_score, item))

        scored.sort(key=lambda pair: pair[0], reverse=True)
        results: List[Dict[str, Any]] = [item for _, item in scored[:top_k]]

        # Opsiyonel rag_manager sonuçlarını yalnızca aktif project_id eşleşiyorsa birleştir
        if rag_manager is not None and query_text and query_text.strip():
            try:
                if hasattr(rag_manager, "set_project"):
                    rag_manager.set_project(pid)
                active_rag_pid = getattr(rag_manager, "current_project_id", None)
                if active_rag_pid == pid and hasattr(rag_manager, "query"):
                    vec_hits = rag_manager.query(
                        query_text, n_results=top_k, filter_type="conversation"
                    )
                    seen_texts = {
                        normalize_turkish_text(
                            f"{r.get('user', '')} {r.get('assistant', '')} {r.get('content', '')}"
                        )
                        for r in results
                    }
                    for hit in vec_hits or []:
                        if not isinstance(hit, dict):
                            continue
                        meta = hit.get("metadata") or {}
                        # Başka projeye ait metadata varsa KESİNLİKLE reddet
                        meta_pid = meta.get("project_id")
                        if meta_pid is not None and str(meta_pid) != pid:
                            continue
                        # Global bilgiyi sohbet hafızasına karıştırma
                        if meta.get("type") != "conversation" and meta.get("source") != "chat_history":
                            continue
                        content = str(hit.get("content") or "").strip()
                        norm_c = normalize_turkish_text(content)
                        if not content or norm_c in seen_texts:
                            continue
                        seen_texts.add(norm_c)
                        results.append({
                            "project_id": pid,
                            "content": content,
                            "source": "vector_rag",
                            "score": 0.5,
                        })
                        if len(results) >= top_k:
                            break
            except Exception:
                pass

        return results[:top_k]

    def clear_memory(self, project: Dict[str, Any], uploads_dir: str) -> bool:
        """Projenin JSONL sohbet hafıza dosyasını temizler."""
        with self._lock:
            try:
                rag_path = self._resolve_rag_path(project, uploads_dir)
                if os.path.exists(rag_path) and not os.path.islink(rag_path):
                    with open(rag_path, "w", encoding="utf-8"):
                        pass
                return True
            except Exception:
                return False
