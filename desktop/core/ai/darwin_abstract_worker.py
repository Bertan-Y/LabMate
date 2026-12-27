# -*- coding: utf-8 -*-
"""LabMate — Bağımsız (Detached) Düşük RAM Darwin AI Akademik Özet Worker'ı.

LabMate ana penceresi kapansa bile bağımsız olarak çalışır, düşük CPU önceliği
(os.nice(10)) ve düşük RAM ayarlarıyla (n_ctx=3072, n_threads=4, n_batch=512)
akademik özeti üretir, sonucu job JSON dosyasına atomik yazar ve Linux'ta
masaüstü bildirimi (notify-send) gönderir.

Kullanım:
    python -m core.ai.darwin_abstract_worker --job <job_json_path>
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import time
from typing import Any, Dict, Optional

# Proje kökünü sys.path'e ekle (detached çağrıda cwd farklı olsa bile)
_THIS_DIR = os.path.dirname(os.path.abspath(__file__))
_PROJECT_ROOT = os.path.dirname(os.path.dirname(_THIS_DIR))
if _PROJECT_ROOT not in sys.path:
    sys.path.insert(0, _PROJECT_ROOT)

from core.ai.abstract_service import parse_abstract_response
from core.ai.llm_client import LLMClient


_ERROR_PREFIXES = (
    "error:",
    "error during inference:",
    "hata:",
    "⚠️ hata:",
)


def _atomic_write_json(path: str, payload: Dict[str, Any]) -> None:
    """JSON dosyasını .tmp -> os.replace ile atomik olarak yazar."""
    tmp_path = f"{path}.tmp.{os.getpid()}"
    with open(tmp_path, "w", encoding="utf-8") as fh:
        json.dump(payload, fh, ensure_ascii=False, indent=2)
        fh.flush()
        try:
            os.fsync(fh.fileno())
        except OSError:
            pass
    os.replace(tmp_path, path)


def _read_json(path: str) -> Dict[str, Any]:
    with open(path, "r", encoding="utf-8") as fh:
        data = json.load(fh)
    if not isinstance(data, dict):
        raise ValueError("Job JSON dosyası geçerli bir nesne (dict) değil.")
    return data


def _is_usable_reply(text: str) -> bool:
    cleaned = str(text or "").strip()
    if not cleaned:
        return False
    low = cleaned.lower()
    if low.startswith(_ERROR_PREFIXES):
        return False
    if "bulunamadı" in low and len(cleaned) < 180 and (
        "model" in low or "dosya" in low or "hata" in low or "error" in low
    ):
        return False
    return True


def _run_local_gguf(model_path: str, prompt: str, system_prompt: str) -> str:
    """Yerel GGUF modelini düşük RAM ayarlarıyla çalıştırır."""
    if not model_path or not os.path.isfile(model_path):
        return ""
    from labmate_engine import LLMRunner

    runner = LLMRunner(
        model_path,
        {
            "n_ctx": 3072,
            "n_threads": 4,
            "n_batch": 512,
        },
    )
    try:
        raw = runner.generate(
            prompt,
            system_prompt=system_prompt,
            max_tokens=768,
        )
        return str(raw or "").strip()
    finally:
        try:
            runner._unload_model()
        except Exception:
            pass


def _run_local_custom(
    base_url: str,
    api_key: str,
    model: str,
    prompt: str,
    system_prompt: str,
) -> str:
    """Yerel OpenAI-uyumlu custom uç noktası (Ollama/OpenVINO/localhost) ile üretir."""
    if not base_url:
        return ""
    clean_key = "" if str(api_key or "").startswith("http") else str(api_key or "")
    client = LLMClient(
        provider="custom",
        api_key=clean_key,
        model=model or "llama3",
        base_url=base_url,
    )
    raw = client.chat(
        [{"role": "user", "content": prompt}],
        system_prompt=system_prompt,
        temperature=0.25,
        max_tokens=1024,
        timeout=120.0,
    )
    return str(raw or "").strip()


def _send_desktop_notification(project_name: str) -> None:
    """Linux'ta notify-send mevcutsa sessizce masaüstü bildirimi gönderir."""
    try:
        notify_bin = shutil.which("notify-send")
        if not notify_bin:
            return
        title = "LabMate — Darwin AI"
        body = f"{project_name or 'Proje'} özeti hazır!"
        subprocess.Popen(
            [notify_bin, title, body],
            stdin=subprocess.DEVNULL,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            close_fds=True,
        )
    except Exception:
        pass


def run_job(job_path: str) -> int:
    """Verilen job JSON dosyasını çalıştırır ve durumu atomik olarak günceller."""
    # Düşük CPU önceliği (POSIX)
    try:
        if hasattr(os, "nice"):
            os.nice(10)
    except Exception:
        pass

    job_abs = os.path.abspath(job_path)
    job = _read_json(job_abs)

    job["status"] = "running"
    job["worker_pid"] = os.getpid()
    job["started_at"] = time.time()
    _atomic_write_json(job_abs, job)

    project_name = str(job.get("project_name") or "").strip() or "Proje"
    prompt = str(job.get("prompt") or "")
    system_prompt = str(job.get("system_prompt") or "")
    model_path = str(job.get("model_path") or "").strip()
    fallback_model_path = str(job.get("fallback_model_path") or "").strip()
    local_custom_base_url = str(job.get("local_custom_base_url") or "").strip()
    local_custom_key = str(job.get("local_custom_key") or "").strip()
    local_custom_model = str(job.get("local_custom_model") or "").strip()

    raw_reply = ""
    source_label = "darwin/local"
    last_err: Optional[str] = None

    try:
        # 1. Birincil yerel GGUF model
        if model_path and os.path.isfile(model_path):
            try:
                candidate = _run_local_gguf(model_path, prompt, system_prompt)
                if _is_usable_reply(candidate):
                    raw_reply = candidate
                    source_label = f"darwin/{os.path.basename(model_path)}"
            except Exception as exc:
                last_err = str(exc)

        # 2. Yedek (fallback) yerel GGUF model
        if (
            not raw_reply
            and fallback_model_path
            and fallback_model_path != model_path
            and os.path.isfile(fallback_model_path)
        ):
            try:
                candidate = _run_local_gguf(fallback_model_path, prompt, system_prompt)
                if _is_usable_reply(candidate):
                    raw_reply = candidate
                    source_label = f"darwin/{os.path.basename(fallback_model_path)}"
            except Exception as exc:
                last_err = str(exc)

        # 3. Yerel custom OpenAI-uyumlu uç nokta (Ollama / OpenVINO / localhost)
        if not raw_reply and local_custom_base_url:
            try:
                candidate = _run_local_custom(
                    local_custom_base_url,
                    local_custom_key,
                    local_custom_model,
                    prompt,
                    system_prompt,
                )
                if _is_usable_reply(candidate):
                    raw_reply = candidate
                    source_label = f"darwin-custom/{local_custom_model or 'local'}"
            except Exception as exc:
                last_err = str(exc)

        if not raw_reply:
            err_msg = (
                "Yerel Darwin AI motorundan yanıt alınamadı. "
                "Yerel model dosyasının (GGUF) mevcut olduğunu ve Ollama / OpenVINO "
                "sunucusunun çalıştığını kontrol edin."
            )
            if last_err:
                err_msg = f"{err_msg} ({last_err})"
            job["status"] = "error"
            job["error"] = err_msg
            job["completed_at"] = time.time()
            _atomic_write_json(job_abs, job)
            return 1

        parsed = parse_abstract_response(raw_reply)
        job["status"] = "done"
        job["parsed"] = parsed
        job["source"] = source_label
        job["completed_at"] = time.time()
        job.pop("error", None)
        _atomic_write_json(job_abs, job)

        _send_desktop_notification(project_name)
        return 0

    except Exception as exc:
        try:
            job["status"] = "error"
            job["error"] = f"Darwin özet worker hatası: {exc}"
            job["completed_at"] = time.time()
            _atomic_write_json(job_abs, job)
        except Exception:
            pass
        return 1


def main(argv: Optional[list] = None) -> int:
    parser = argparse.ArgumentParser(
        description="LabMate Darwin AI Detached Akademik Özet Worker"
    )
    parser.add_argument(
        "--job",
        required=True,
        help="Job JSON dosyasının tam yolu",
    )
    args = parser.parse_args(argv)
    return run_job(args.job)


if __name__ == "__main__":
    sys.exit(main())
