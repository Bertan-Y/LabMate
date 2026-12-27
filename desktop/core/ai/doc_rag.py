# -*- coding: utf-8 -*-
"""
core/ai/doc_rag.py — LabMate Düşük Kaynaklı Arka Plan Dosya & Lab Defteri RAG Servisi

Proje dosyalarını ve lab defteri notlarını düşük RAM/CPU tüketimiyle
`{sanitized_proj_name}_Proje_RAG.jsonl` dosyasına indeksler ve Türkçe
normalizasyonlu BM25 ile sorgular.

Mümkün olduğunda Rust/PyO3 `rag_index_rs` motorunu kullanır; kurulu değilse
eşdeğer hafif Python fallback'i devreye girer.

Zero-Trust kuralları:
- Path traversal kesinlikle engellenir (`os.path.realpath` + `os.path.commonpath`).
- Symlink dosyalar reddedilir.
- Proje izolasyonu korunur (her proje kendi JSONL indeksine sahiptir).
"""

from __future__ import annotations

import html
import json
import math
import os
import queue
import re
import threading
import time
import unicodedata
from collections import Counter
from typing import Any, Dict, List, Optional, Tuple

from core.ai.chat_rag import sanitize_project_name
from core.ai.context_guard import ALLOWED_EXTENSIONS, extract_file_text

try:
    import rag_index_rs as _rust_rag  # type: ignore
except Exception:
    _rust_rag = None


# Kaynak koruma sabitleri
MAX_READ_BYTES = 256_000
DEFAULT_MAX_CHARS = 700
DEFAULT_OVERLAP_CHARS = 100
QUEUE_MAXSIZE = 64
_WORKER_YIELD_SEC = 0.02

_TR_MAP = str.maketrans({
    "İ": "i", "I": "i", "ı": "i",
    "Ş": "s", "ş": "s",
    "Ğ": "g", "ğ": "g",
    "Ü": "u", "ü": "u",
    "Ö": "o", "ö": "o",
    "Ç": "c", "ç": "c",
})
_NON_ALNUM_RE = re.compile(r"[^a-z0-9]+")
_HTML_TAG_RE = re.compile(r"<[^>]+>")
_MULTI_SPACE_RE = re.compile(r"[ \t]{2,}")
_MULTI_NL_RE = re.compile(r"\n{3,}")

_FNV_OFFSET_BASIS = 0xCBF29CE484222325
_FNV_PRIME = 0x100000001B3
_U64_MASK = 0xFFFFFFFFFFFFFFFF


def is_rust_backend_active() -> bool:
    """Rust `rag_index_rs` uzantısının aktif olup olmadığını döndürür."""
    return _rust_rag is not None


def _normalize_turkish_py(text: str) -> str:
    if not text:
        return ""
    mapped = text.translate(_TR_MAP).lower()
    decomposed = unicodedata.normalize("NFD", mapped)
    stripped = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    return _NON_ALNUM_RE.sub(" ", stripped).strip()


def _content_hash_py(text: str) -> str:
    h = _FNV_OFFSET_BASIS
    for b in text.encode("utf-8", errors="replace"):
        h ^= b
        h = (h * _FNV_PRIME) & _U64_MASK
    return f"{h:016x}"


def _tail_overlap_py(text: str, overlap_chars: int) -> str:
    if overlap_chars <= 0 or not text:
        return ""
    if len(text) <= overlap_chars:
        return text.strip()
    tail = text[-overlap_chars:]
    space_idx = tail.find(" ")
    if space_idx != -1 and tail[space_idx:].strip():
        return tail[space_idx:].strip()
    return tail.strip()


def _split_long_segment_py(segment: str, max_chars: int, overlap_chars: int) -> List[str]:
    n = len(segment)
    if n == 0:
        return []
    if n <= max_chars:
        s = segment.strip()
        return [s] if s else []

    out: List[str] = []
    step = max(1, max_chars - overlap_chars)
    start = 0
    while start < n:
        end = min(n, start + max_chars)
        actual_end = end
        if end < n:
            floor = start + (max_chars // 2)
            for idx in range(end - 1, floor - 1, -1):
                if segment[idx].isspace():
                    actual_end = idx
                    break
        piece = segment[start:actual_end].strip()
        if piece:
            out.append(piece)
        if end >= n:
            break
        nxt = max(0, actual_end - overlap_chars)
        start = start + step if nxt <= start else nxt
    return out


def _chunk_text_py(text: str, max_chars: int, overlap_chars: int) -> List[str]:
    cleaned = (text or "").strip()
    if not cleaned:
        return []
    eff_max = max(120, int(max_chars))
    eff_overlap = min(max(0, int(overlap_chars)), eff_max // 3)
    norm = cleaned.replace("\r\n", "\n").replace("\r", "\n")

    segments: List[str] = []
    for para in norm.split("\n\n"):
        p = para.strip()
        if not p:
            continue
        if len(p) <= eff_max:
            segments.append(p)
        else:
            for line in p.split("\n"):
                l = line.strip()
                if l:
                    segments.append(l)

    chunks: List[str] = []
    current = ""
    for seg in segments:
        if len(seg) > eff_max:
            if current.strip():
                chunks.append(current.strip())
                current = ""
            chunks.extend(_split_long_segment_py(seg, eff_max, eff_overlap))
            continue

        sep = "\n" if current else ""
        if len(current) + len(sep) + len(seg) <= eff_max:
            current = f"{current}{sep}{seg}"
        else:
            finalized = current.strip()
            if finalized:
                chunks.append(finalized)
            overlap = _tail_overlap_py(finalized, eff_overlap)
            if overlap and len(overlap) + 1 + len(seg) <= eff_max:
                current = f"{overlap}\n{seg}"
            else:
                current = seg

    if current.strip():
        chunks.append(current.strip())
    return chunks


def _build_chunks_jsonl_py(
    source_id: str,
    source_name: str,
    source_type: str,
    text: str,
    max_chars: int,
    overlap_chars: int,
    doc_hash: str,
) -> str:
    chunks = _chunk_text_py(text, max_chars, overlap_chars)
    if not chunks:
        return ""
    eff_hash = doc_hash or _content_hash_py(text)
    lines: List[str] = []
    for idx, ch in enumerate(chunks):
        lines.append(
            json.dumps(
                {
                    "id": f"{source_id}#{idx}",
                    "source_id": source_id,
                    "source_name": source_name,
                    "source_type": source_type,
                    "chunk_index": idx,
                    "hash": eff_hash,
                    "text": ch,
                },
                ensure_ascii=False,
            )
        )
    return "\n".join(lines)


def _bm25_search_py(query: str, docs: List[Dict[str, Any]], top_k: int) -> List[Dict[str, Any]]:
    if top_k <= 0 or not docs:
        return []
    q_tokens = [t for t in _normalize_turkish_py(query).split() if len(t) >= 2]
    if not q_tokens:
        return []

    unique_q = list(dict.fromkeys(q_tokens))
    n = float(len(docs))
    tfs: List[Counter] = []
    dls: List[int] = []
    df: Counter = Counter()

    for doc in docs:
        combined = f"{doc.get('source_name', '')} {doc.get('text', '')}".strip()
        toks = [t for t in _normalize_turkish_py(combined).split() if len(t) >= 2]
        tf = Counter(toks)
        tfs.append(tf)
        dls.append(len(toks))
        for tok in tf.keys():
            df[tok] += 1

    total_len = sum(dls)
    avg_dl = (total_len / n) if total_len > 0 else 1.0
    k1 = 1.5
    b = 0.75

    scored: List[Tuple[float, int]] = []
    for idx, tf in enumerate(tfs):
        dl = float(dls[idx])
        if dl <= 0:
            continue
        score = 0.0
        for qtok in unique_q:
            tf_val = float(tf.get(qtok, 0))
            if tf_val <= 0:
                continue
            df_val = float(df.get(qtok, 0))
            idf = math.log((n - df_val + 0.5) / (df_val + 0.5) + 1.0)
            denom = tf_val + k1 * (1.0 - b + b * (dl / avg_dl))
            score += idf * ((tf_val * (k1 + 1.0)) / denom)
        if score > 0:
            scored.append((score, idx))

    scored.sort(key=lambda item: (-item[0], item[1]))
    results: List[Dict[str, Any]] = []
    for score, idx in scored[:top_k]:
        item = dict(docs[idx])
        item["score"] = round(score, 4)
        results.append(item)
    return results


def _compute_hash(text: str) -> str:
    if _rust_rag is not None:
        try:
            return str(_rust_rag.content_hash(text))
        except Exception:
            pass
    return _content_hash_py(text)


def _build_chunks_jsonl(
    source_id: str,
    source_name: str,
    source_type: str,
    text: str,
    max_chars: int,
    overlap_chars: int,
    doc_hash: str,
) -> str:
    if _rust_rag is not None:
        try:
            return str(
                _rust_rag.build_chunks_jsonl(
                    source_id,
                    source_name,
                    source_type,
                    text,
                    int(max_chars),
                    int(overlap_chars),
                    doc_hash,
                )
            )
        except Exception:
            pass
    return _build_chunks_jsonl_py(
        source_id, source_name, source_type, text, max_chars, overlap_chars, doc_hash
    )


def _run_bm25(query: str, docs: List[Dict[str, Any]], top_k: int) -> List[Dict[str, Any]]:
    if _rust_rag is not None:
        try:
            payload = json.dumps(docs, ensure_ascii=False)
            raw = _rust_rag.bm25_search(query, payload, int(top_k))
            parsed = json.loads(raw)
            if isinstance(parsed, list):
                return parsed
        except Exception:
            pass
    return _bm25_search_py(query, docs, top_k)


def _strip_html_to_text(raw_html: str) -> str:
    if not raw_html:
        return ""
    s = re.sub(r"(?i)<br\s*/?>", "\n", raw_html)
    s = re.sub(r"(?i)</(p|div|li|tr|h[1-6])>", "\n", s)
    s = _HTML_TAG_RE.sub(" ", s)
    s = html.unescape(s)
    s = _MULTI_SPACE_RE.sub(" ", s)
    s = _MULTI_NL_RE.sub("\n\n", s)
    return s.strip()


def _resolve_project_rag_path(project: Dict[str, Any], uploads_dir: str) -> str:
    if not uploads_dir or not isinstance(uploads_dir, str):
        raise ValueError("Geçerli bir uploads_dir belirtilmelidir.")
    os.makedirs(uploads_dir, exist_ok=True)
    root_real = os.path.realpath(uploads_dir)
    proj_name = sanitize_project_name(str((project or {}).get("ad") or "Proje"))
    filename = f"{proj_name}_Proje_RAG.jsonl"
    candidate = os.path.join(root_real, filename)
    target_real = os.path.realpath(candidate)
    if os.path.normcase(os.path.commonpath([root_real, target_real])) != os.path.normcase(root_real):
        raise ValueError("Güvenlik engeli: Proje RAG dosya yolu uploads dizini dışına çıkamaz.")
    return target_real


def _resolve_safe_source_file(file_entry: Dict[str, Any], uploads_dir: str) -> Tuple[bool, str]:
    raw_path = str((file_entry or {}).get("path") or "").strip()
    if not raw_path or "\x00" in raw_path:
        return False, "Geçersiz dosya yolu."
    if os.path.islink(raw_path):
        return False, "Güvenlik engeli: symlink dosyalar indekslenemez."

    # Göreli yol verilmişse uploads_dir altında çöz
    candidate = raw_path
    if not os.path.isabs(candidate) and uploads_dir:
        candidate = os.path.join(uploads_dir, candidate)
    if os.path.islink(candidate):
        return False, "Güvenlik engeli: symlink dosyalar indekslenemez."

    if uploads_dir:
        root_real = os.path.realpath(uploads_dir)
        target_real = os.path.realpath(candidate)
        try:
            in_uploads = (
                os.path.normcase(os.path.commonpath([root_real, target_real]))
                == os.path.normcase(root_real)
            )
        except Exception:
            in_uploads = False
        if not in_uploads:
            return False, "Güvenlik engeli: dosya uploads dizini dışında."
        return True, target_real

    return True, os.path.realpath(candidate)


def _extract_note_text(note_entry: Dict[str, Any]) -> Tuple[str, str, str]:
    note_id = str(note_entry.get("id") or note_entry.get("tarih") or "").strip()
    tarih = str(note_entry.get("tarih") or "").strip()
    baslik = str(note_entry.get("baslik") or note_entry.get("title") or "").strip()
    source_name = f"Lab Defteri ({tarih})" if tarih else "Lab Defteri"
    if baslik:
        source_name = f"{source_name} - {baslik[:60]}"

    parts: List[str] = []
    if baslik:
        parts.append(f"Başlık: {baslik}")
    if tarih:
        parts.append(f"Tarih: {tarih}")
    kimler = str(note_entry.get("kimler") or "").strip()
    if kimler:
        parts.append(f"Katılımcılar: {kimler}")

    for field in ("icerik_text", "text", "not", "icerik", "html"):
        val = note_entry.get(field)
        if isinstance(val, str) and val.strip():
            cleaned = _strip_html_to_text(val) if ("<" in val and ">" in val) else val.strip()
            if cleaned:
                parts.append(cleaned)
                break

    text = "\n".join(parts).strip()
    return f"note:{note_id}" if note_id else "", source_name, text


class ProjectDocRAG:
    """Düşük kaynaklı, arka plan daemon worker'lı proje dosya & lab defteri RAG servisi."""

    def __init__(self, queue_maxsize: int = QUEUE_MAXSIZE) -> None:
        self._lock = threading.RLock()
        self._queue: "queue.Queue[Tuple[str, Dict[str, Any], str, Dict[str, Any]]]" = queue.Queue(
            maxsize=queue_maxsize
        )
        self._worker_lock = threading.Lock()
        self._worker: Optional[threading.Thread] = None

    def _ensure_worker(self) -> None:
        with self._worker_lock:
            if self._worker is not None and self._worker.is_alive():
                return
            self._worker = threading.Thread(
                target=self._worker_loop,
                daemon=True,
                name="labmate-doc-rag",
            )
            self._worker.start()

    def _worker_loop(self) -> None:
        if hasattr(os, "nice"):
            try:
                os.nice(5)
            except Exception:
                pass

        while True:
            try:
                kind, project, uploads_dir, entry = self._queue.get()
            except Exception:
                continue
            try:
                if kind == "file":
                    self.index_file_sync(project, uploads_dir, entry)
                elif kind == "note":
                    self.index_lab_note_sync(project, uploads_dir, entry)
            except Exception:
                # Arka plan indeksleme ana uygulamayı asla düşürmez.
                pass
            finally:
                try:
                    self._queue.task_done()
                except Exception:
                    pass
                time.sleep(_WORKER_YIELD_SEC)

    def _read_existing_chunks(self, rag_path: str) -> List[Dict[str, Any]]:
        if not os.path.exists(rag_path) or os.path.islink(rag_path):
            return []
        chunks: List[Dict[str, Any]] = []
        try:
            with open(rag_path, "r", encoding="utf-8", errors="replace") as fh:
                for line in fh:
                    s = line.strip()
                    if not s:
                        continue
                    try:
                        obj = json.loads(s)
                        if isinstance(obj, dict):
                            chunks.append(obj)
                    except Exception:
                        continue
        except Exception:
            return []
        return chunks

    def _upsert_source_chunks(
        self,
        rag_path: str,
        source_id: str,
        source_name: str,
        source_type: str,
        text: str,
        max_chars: int = DEFAULT_MAX_CHARS,
        overlap_chars: int = DEFAULT_OVERLAP_CHARS,
    ) -> Dict[str, Any]:
        if not text or not text.strip():
            return {"ok": False, "reason": "empty_text", "chunks": 0}

        doc_hash = _compute_hash(text)
        with self._lock:
            existing = self._read_existing_chunks(rag_path)

            # Hash bazlı idempotency: aynı source_id ve aynı hash varsa dokunma.
            same_source = [c for c in existing if str(c.get("source_id") or "") == source_id]
            if same_source and str(same_source[0].get("hash") or "") == doc_hash:
                return {
                    "ok": True,
                    "skipped": True,
                    "reason": "unchanged",
                    "source_id": source_id,
                    "hash": doc_hash,
                    "chunks": len(same_source),
                }

            new_jsonl = _build_chunks_jsonl(
                source_id=source_id,
                source_name=source_name,
                source_type=source_type,
                text=text,
                max_chars=max_chars,
                overlap_chars=overlap_chars,
                doc_hash=doc_hash,
            )
            new_lines = [ln for ln in new_jsonl.splitlines() if ln.strip()]
            if not new_lines:
                return {"ok": False, "reason": "no_chunks", "chunks": 0}

            kept_lines = [
                json.dumps(c, ensure_ascii=False)
                for c in existing
                if str(c.get("source_id") or "") != source_id
            ]
            all_lines = kept_lines + new_lines

            tmp_path = f"{rag_path}.tmp"
            with open(tmp_path, "w", encoding="utf-8") as fh:
                fh.write("\n".join(all_lines) + "\n")
            os.replace(tmp_path, rag_path)

        return {
            "ok": True,
            "skipped": False,
            "source_id": source_id,
            "hash": doc_hash,
            "chunks": len(new_lines),
            "backend": "rust" if _rust_rag is not None else "python",
        }

    def index_file_sync(
        self,
        project: Dict[str, Any],
        uploads_dir: str,
        file_entry: Dict[str, Any],
        max_chars: int = DEFAULT_MAX_CHARS,
        overlap_chars: int = DEFAULT_OVERLAP_CHARS,
    ) -> Dict[str, Any]:
        """Tek bir proje dosyasını senkron olarak RAG indeksine ekler/günceller."""
        if not isinstance(project, dict) or not isinstance(file_entry, dict):
            return {"ok": False, "reason": "invalid_input", "chunks": 0}
        if file_entry.get("type") == "folder" or file_entry.get("is_darwin_rag"):
            return {"ok": False, "reason": "ignored_entry", "chunks": 0}

        source_name = str(file_entry.get("name") or "").strip()
        if not source_name or source_name.endswith("_Proje_RAG.jsonl"):
            return {"ok": False, "reason": "ignored_file", "chunks": 0}

        ok_path, safe_path_or_err = _resolve_safe_source_file(file_entry, uploads_dir)
        if not ok_path:
            return {"ok": False, "reason": safe_path_or_err, "chunks": 0}

        ext = os.path.splitext(safe_path_or_err)[1].lower()
        if ext not in ALLOWED_EXTENSIONS:
            return {"ok": False, "reason": f"unsupported_ext:{ext}", "chunks": 0}

        ok_read, text = extract_file_text(safe_path_or_err, max_bytes=MAX_READ_BYTES)
        if not ok_read:
            return {"ok": False, "reason": text, "chunks": 0}

        fid = str(file_entry.get("id") or source_name).strip()
        source_id = f"file:{fid}"
        rag_path = _resolve_project_rag_path(project, uploads_dir)
        return self._upsert_source_chunks(
            rag_path=rag_path,
            source_id=source_id,
            source_name=source_name,
            source_type="file",
            text=text,
            max_chars=max_chars,
            overlap_chars=overlap_chars,
        )

    def index_lab_note_sync(
        self,
        project: Dict[str, Any],
        uploads_dir: str,
        note_entry: Dict[str, Any],
        max_chars: int = DEFAULT_MAX_CHARS,
        overlap_chars: int = DEFAULT_OVERLAP_CHARS,
    ) -> Dict[str, Any]:
        """Tek bir lab defteri notunu senkron olarak RAG indeksine ekler/günceller."""
        if not isinstance(project, dict) or not isinstance(note_entry, dict):
            return {"ok": False, "reason": "invalid_input", "chunks": 0}

        source_id, source_name, text = _extract_note_text(note_entry)
        if not source_id or not text:
            return {"ok": False, "reason": "empty_note", "chunks": 0}

        rag_path = _resolve_project_rag_path(project, uploads_dir)
        return self._upsert_source_chunks(
            rag_path=rag_path,
            source_id=source_id,
            source_name=source_name,
            source_type="lab_note",
            text=text,
            max_chars=max_chars,
            overlap_chars=overlap_chars,
        )

    def enqueue_index_file(
        self,
        project: Dict[str, Any],
        uploads_dir: str,
        file_entry: Dict[str, Any],
    ) -> bool:
        """Dosya indeksleme işini bloklamadan arka plan kuyruğuna ekler."""
        if not isinstance(project, dict) or not isinstance(file_entry, dict):
            return False
        self._ensure_worker()
        proj_snap = {"id": project.get("id"), "ad": project.get("ad")}
        entry_snap = dict(file_entry)
        try:
            self._queue.put_nowait(("file", proj_snap, uploads_dir, entry_snap))
            return True
        except queue.Full:
            return False

    def enqueue_index_lab_note(
        self,
        project: Dict[str, Any],
        uploads_dir: str,
        note_entry: Dict[str, Any],
    ) -> bool:
        """Lab defteri not indeksleme işini bloklamadan arka plan kuyruğuna ekler."""
        if not isinstance(project, dict) or not isinstance(note_entry, dict):
            return False
        self._ensure_worker()
        proj_snap = {"id": project.get("id"), "ad": project.get("ad")}
        entry_snap = dict(note_entry)
        try:
            self._queue.put_nowait(("note", proj_snap, uploads_dir, entry_snap))
            return True
        except queue.Full:
            return False

    def search_project_rag(
        self,
        project: Dict[str, Any],
        uploads_dir: str,
        query: str,
        top_k: int = 4,
        max_chars: int = 2400,
    ) -> List[Dict[str, Any]]:
        """Aktif projenin RAG indeksinde BM25 arama yapar ve kısa parçalar döndürür."""
        if not isinstance(project, dict) or not query or not str(query).strip():
            return []
        try:
            rag_path = _resolve_project_rag_path(project, uploads_dir)
        except Exception:
            return []

        with self._lock:
            docs = self._read_existing_chunks(rag_path)
        if not docs:
            return []

        ranked = _run_bm25(str(query), docs, top_k=max(1, int(top_k)))
        selected: List[Dict[str, Any]] = []
        used_chars = 0
        budget = max(200, int(max_chars))

        for item in ranked:
            txt = str(item.get("text") or "").strip()
            if not txt:
                continue
            remaining = budget - used_chars
            if remaining <= 40:
                break
            if len(txt) > remaining:
                txt = txt[: remaining - 3].rstrip() + "..."
            selected.append(
                {
                    "id": item.get("id"),
                    "source_id": item.get("source_id"),
                    "source_name": item.get("source_name") or "Bilinmeyen Kaynak",
                    "source_type": item.get("source_type") or "file",
                    "chunk_index": item.get("chunk_index", 0),
                    "score": float(item.get("score", 0.0)),
                    "text": txt,
                }
            )
            used_chars += len(txt)
        return selected

    @staticmethod
    def format_rag_context_block(chunks: List[Dict[str, Any]]) -> str:
        """Arama sonuçlarını `[KAYNAK: ...]` etiketli kompakt bağlam metnine dönüştürür."""
        if not chunks:
            return ""
        lines: List[str] = ["=== PROJE RAG BAĞLAMI (İLGİLİ PARÇALAR) ==="]
        for ch in chunks:
            src_name = str(ch.get("source_name") or "Proje Kaynağı").strip()
            txt = str(ch.get("text") or "").strip()
            if not txt:
                continue
            lines.append(f"[KAYNAK: {src_name}]\n{txt}")
        return "\n\n".join(lines) if len(lines) > 1 else ""


_DEFAULT_DOC_RAG = ProjectDocRAG()


def index_file_sync(
    project: Dict[str, Any],
    uploads_dir: str,
    file_entry: Dict[str, Any],
) -> Dict[str, Any]:
    return _DEFAULT_DOC_RAG.index_file_sync(project, uploads_dir, file_entry)


def index_lab_note_sync(
    project: Dict[str, Any],
    uploads_dir: str,
    note_entry: Dict[str, Any],
) -> Dict[str, Any]:
    return _DEFAULT_DOC_RAG.index_lab_note_sync(project, uploads_dir, note_entry)


def enqueue_index_file(
    project: Dict[str, Any],
    uploads_dir: str,
    file_entry: Dict[str, Any],
) -> bool:
    return _DEFAULT_DOC_RAG.enqueue_index_file(project, uploads_dir, file_entry)


def enqueue_index_lab_note(
    project: Dict[str, Any],
    uploads_dir: str,
    note_entry: Dict[str, Any],
) -> bool:
    return _DEFAULT_DOC_RAG.enqueue_index_lab_note(project, uploads_dir, note_entry)


def search_project_rag(
    project: Dict[str, Any],
    uploads_dir: str,
    query: str,
    top_k: int = 4,
    max_chars: int = 2400,
) -> List[Dict[str, Any]]:
    return _DEFAULT_DOC_RAG.search_project_rag(project, uploads_dir, query, top_k=top_k, max_chars=max_chars)


def format_rag_context_block(chunks: List[Dict[str, Any]]) -> str:
    return _DEFAULT_DOC_RAG.format_rag_context_block(chunks)


__all__ = [
    "MAX_READ_BYTES",
    "DEFAULT_MAX_CHARS",
    "DEFAULT_OVERLAP_CHARS",
    "QUEUE_MAXSIZE",
    "ProjectDocRAG",
    "is_rust_backend_active",
    "index_file_sync",
    "index_lab_note_sync",
    "enqueue_index_file",
    "enqueue_index_lab_note",
    "search_project_rag",
    "format_rag_context_block",
]
