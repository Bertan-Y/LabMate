# -*- coding: utf-8 -*-
"""
core/ai/abstract_service.py — Akademik Özet (Abstract) Ayrıştırma, İstem ve Kayıt Servisi.

Darwin v3.0 akademik kurallarına uygun Türkçe Özet + İngilizce Abstract + Anahtar Kelimeler
üretimi, LLM yanıtı ayrıştırma ve aktif proje + LaTeX (.tex) kayıt işlemlerini yönetir.
"""

from __future__ import annotations

import datetime
import json
import os
import re
import uuid
from typing import Any, Dict, List, Optional

from export_tools import LaTeXExporter


_TURKISH_CHARS_RE = re.compile(r"[çğıöşüÇĞİÖŞÜ]")
_SAFE_NAME_RE = re.compile(r"[^A-Za-z0-9_-]+")


def _normalize_keywords(raw_keywords: Any) -> List[str]:
    """Anahtar kelimeleri temizlenmiş string listesine dönüştürür."""
    if raw_keywords is None:
        return []
    if isinstance(raw_keywords, list):
        items = [str(k).strip().strip("•-*").strip() for k in raw_keywords]
    elif isinstance(raw_keywords, str):
        # Virgül, noktalı virgül veya satır sonu ile ayrılmış olabilir
        parts = re.split(r"[,;\n]+", raw_keywords)
        items = [p.strip().strip("•-*").strip() for p in parts]
    else:
        items = [str(raw_keywords).strip()]

    cleaned: List[str] = []
    seen = set()
    for item in items:
        item = item.rstrip(".")
        if not item:
            continue
        key = item.lower()
        if key not in seen:
            seen.add(key)
            cleaned.append(item)
    return cleaned


def _try_parse_json_payload(raw_text: str) -> Optional[Dict[str, Any]]:
    """Ham metin içindeki JSON nesnesini (code fence dahil) toleranslı ayrıştırır."""
    text = raw_text.strip()
    if not text:
        return None

    candidates: List[str] = []

    # 1) Markdown ```json ... ``` veya ``` ... ``` blokları
    for m in re.finditer(r"```(?:json)?\s*(\{.*?\})\s*```", text, flags=re.DOTALL | re.IGNORECASE):
        candidates.append(m.group(1).strip())

    # 2) Doğrudan tüm metin
    if text.startswith("{") and text.endswith("}"):
        candidates.append(text)

    # 3) İlk '{' ile son '}' arası
    first_brace = text.find("{")
    last_brace = text.rfind("}")
    if first_brace != -1 and last_brace > first_brace:
        candidates.append(text[first_brace : last_brace + 1])

    for cand in candidates:
        try:
            parsed = json.loads(cand)
            if isinstance(parsed, dict):
                return parsed
        except (ValueError, TypeError):
            continue
    return None


def _parse_heading_sections(raw_text: str) -> Dict[str, Any]:
    """Başlık bazlı (Özet / Abstract / Keywords) LLM çıktısını ayrıştırır."""
    # Markdown kalın/başlık süslemelerini koruyarak satır başı etiketleri yakala
    header_pattern = re.compile(
        r"(?im)^[ \t]*(?:#{1,6}[ \t]*)?(?:\*{1,2})?"
        r"(türkçe\s+özet|özet|turkish\s+abstract|english\s+abstract|abstract|"
        r"anahtar\s+kelimeler(?:\s*/\s*keywords)?|keywords(?:\s*/\s*anahtar\s+kelimeler)?)"
        r"(?:\*{1,2})?[ \t]*[:\-–—]?[ \t]*(.*)$"
    )

    matches = list(header_pattern.finditer(raw_text))
    if not matches:
        return {}

    buckets: Dict[str, List[str]] = {
        "turkish_ozet": [],
        "english_abstract": [],
        "keywords": [],
    }

    for idx, match in enumerate(matches):
        label = match.group(1).strip().lower()
        inline_rest = (match.group(2) or "").strip()
        start = match.end()
        end = matches[idx + 1].start() if idx + 1 < len(matches) else len(raw_text)
        body = raw_text[start:end].strip()

        combined = f"{inline_rest}\n{body}".strip() if inline_rest and body else (inline_rest or body)
        if not combined:
            continue

        if "anahtar" in label or "keyword" in label:
            buckets["keywords"].append(combined)
        elif "özet" in label or "turkish" in label:
            buckets["turkish_ozet"].append(combined)
        elif "abstract" in label:
            buckets["english_abstract"].append(combined)

    result: Dict[str, Any] = {}
    if buckets["turkish_ozet"]:
        result["turkish_ozet"] = "\n\n".join(buckets["turkish_ozet"]).strip()
    if buckets["english_abstract"]:
        result["english_abstract"] = "\n\n".join(buckets["english_abstract"]).strip()
    if buckets["keywords"]:
        result["keywords"] = _normalize_keywords("\n".join(buckets["keywords"]))
    return result


def _deduplicate_sentences(text: str) -> str:
    """Normalize edilince birebir tekrar eden ardışık/tekrarlı cümleleri eler."""
    cleaned_input = (text or "").strip()
    if not cleaned_input:
        return ""

    paragraphs = re.split(r"\n\s*\n", cleaned_input)
    seen = set()
    deduped_paragraphs: List[str] = []
    removed_any = False

    for para in paragraphs:
        para_stripped = para.strip()
        if not para_stripped:
            continue
        sentences = re.split(r"(?<=[.!?])\s+", para_stripped)
        kept: List[str] = []
        for sent in sentences:
            s = sent.strip()
            if not s:
                continue
            norm = re.sub(r"\s+", " ", s).lower()
            if norm in seen:
                removed_any = True
                continue
            seen.add(norm)
            kept.append(s)
        if kept:
            deduped_paragraphs.append(" ".join(kept))

    if not removed_any:
        return cleaned_input
    return "\n\n".join(deduped_paragraphs).strip()


def parse_abstract_response(raw_text: str) -> Dict[str, Any]:
    """LLM yanıtını toleranslı olarak ayrıştırıp standart özet sözlüğü döndürür.

    Dönüş formatı:
        {
            "turkish_ozet": str,
            "english_abstract": str,
            "keywords": list[str],
        }
    """
    text = (raw_text or "").strip()
    if not text:
        return {"turkish_ozet": "", "english_abstract": "", "keywords": []}

    # 1) JSON ayrıştırma denemesi
    payload = _try_parse_json_payload(text)
    if payload is not None:
        tr = (
            payload.get("turkish_ozet")
            or payload.get("ozet")
            or payload.get("tr_ozet")
            or payload.get("turkish_abstract")
            or ""
        )
        en = (
            payload.get("english_abstract")
            or payload.get("abstract")
            or payload.get("en_abstract")
            or ""
        )
        kw = payload.get("keywords")
        if kw is None:
            kw = payload.get("anahtar_kelimeler")

        tr_str = _deduplicate_sentences(str(tr).strip()) if tr is not None else ""
        en_str = _deduplicate_sentences(str(en).strip()) if en is not None else ""
        kw_list = _normalize_keywords(kw)
        if tr_str or en_str or kw_list:
            return {
                "turkish_ozet": tr_str,
                "english_abstract": en_str,
                "keywords": kw_list,
            }

    # 2) Başlık bazlı ayrıştırma
    heading_parsed = _parse_heading_sections(text)
    if heading_parsed.get("turkish_ozet") or heading_parsed.get("english_abstract"):
        return {
            "turkish_ozet": _deduplicate_sentences(str(heading_parsed.get("turkish_ozet", "")).strip()),
            "english_abstract": _deduplicate_sentences(str(heading_parsed.get("english_abstract", "")).strip()),
            "keywords": list(heading_parsed.get("keywords", [])),
        }

    # 3) Fallback: ham metni dil ipucuna göre uygun alana yerleştir
    deduped_text = _deduplicate_sentences(text)
    if _TURKISH_CHARS_RE.search(deduped_text):
        return {
            "turkish_ozet": deduped_text,
            "english_abstract": "",
            "keywords": [],
        }
    return {
        "turkish_ozet": "",
        "english_abstract": deduped_text,
        "keywords": [],
    }


def build_academic_abstract_prompt(project_context: str, approved_files_text: str = "") -> str:
    """Darwin v3.0 kurallarına uygun akademik özet üretim istemi oluşturur."""
    context_block = (project_context or "").strip() or "Proje bağlamı sağlanmadı."
    files_section = ""
    if approved_files_text and approved_files_text.strip():
        files_section = (
            "\n\n--- ONAYLI PROJE DOSYALARI ---\n"
            f"{approved_files_text.strip()}"
        )

    return (
        "[SİSTEM: DARWIN v3.0 AKADEMİK ÖZET (ABSTRACT) ÜRETİMİ]\n"
        "Sen LabMate bilimsel araştırma ortamının kıdemli akademik yazım asistanı Darwin v3.0'sın.\n"
        "Aşağıdaki aktif proje verilerini ve yalnızca kullanıcı tarafından onaylanmış dosya içeriklerini "
        "kullanarak yayına hazır akademik özet üret.\n\n"
        "--- PROJE BAĞLAMI ---\n"
        f"{context_block}"
        f"{files_section}\n\n"
        "ZORUNLU KURALLAR:\n"
        "1. Her iki özet de yapılandırılmış akışta Amaç (Objective), Yöntem (Methods), "
        "Bulgular (Results) ve Sonuç (Conclusion) unsurlarını açıkça içermelidir.\n"
        "2. Verilerde bulunan tüm istatistiksel bulguları, p-değerlerini, güven aralıklarını, "
        "örneklem büyüklüklerini (n) ve sayısal ölçümleri bozmadan, uydurma veri eklemeden koru.\n"
        "3. `turkish_ozet`: C2 düzeyinde kusursuz akademik Türkçe (APA 7 üslubu, edilgen/nesnel dil), "
        "yaklaşık 200-300 kelime.\n"
        "4. `english_abstract`: Uluslararası dergi standartlarında akademik İngilizce, "
        "Türkçe özet ile birebir bilimsel tutarlılıkta, yaklaşık 200-300 kelime.\n"
        "5. `keywords`: Çalışmayı en iyi temsil eden 3 ile 6 adet akademik anahtar kelime listesi.\n"
        "6. Aynı cümleyi veya aynı fikri asla iki kez tekrarlama; her cümle farklı bir bilgi "
        "(amaç, yöntem, bulgu veya sonuç) aktarsın. Sağlanan proje metninde geçmeyen hiçbir "
        "terimi, kavramı veya sonucu uydurma.\n"
        "7. YANITINI YALNIZCA geçerli bir JSON nesnesi olarak döndür; öncesinde veya sonrasında "
        "ekstra açıklama yazma:\n"
        "{\n"
        '  "turkish_ozet": "...",\n'
        '  "english_abstract": "...",\n'
        '  "keywords": ["anahtar1", "anahtar2", "anahtar3"]\n'
        "}\n"
    )


def _sanitize_project_filename_prefix(project_name: str) -> str:
    """Proje adını dosya adı için path-traversal güvenli öneke dönüştürür."""
    raw = str(project_name or "").strip()
    # Türkçe karakterleri ASCII karşılıklarına dönüştür
    tr_map = str.maketrans("çğıöşüÇĞİÖŞÜ", "cgiosuCGIOSU")
    ascii_name = raw.translate(tr_map)
    cleaned = _SAFE_NAME_RE.sub("_", ascii_name).strip("_-")
    if not cleaned:
        return "Proje"
    return cleaned[:60]


def save_abstract_to_project(
    proje: dict,
    uploads_dir: str,
    turkish_ozet: str,
    english_abstract: str,
    keywords: Optional[List[str]],
    source: str,
    approved_file_names: Optional[List[str]],
    user_profile: Optional[dict] = None,
    full_report: bool = False,
) -> Dict[str, Any]:
    """Üretilen özeti projeye kaydeder ve derlenebilir .tex dosyasını uploads_dir içine yazar.

    Dönüş sözlüğü:
        {
            "tex_path": str,
            "file_entry": dict,
            "abstract_record": dict,
        }
    """
    if proje is None or not isinstance(proje, dict):
        raise ValueError("Geçerli bir proje sözlüğü gereklidir.")
    if not uploads_dir or not str(uploads_dir).strip():
        raise ValueError("Geçerli bir uploads_dir yolu gereklidir.")

    tr_clean = str(turkish_ozet or "").strip()
    en_clean = str(english_abstract or "").strip()
    kw_list = _normalize_keywords(keywords)
    approved_names = [str(n) for n in (approved_file_names or []) if str(n).strip()]

    now = datetime.datetime.now()
    iso_ts = now.isoformat()
    file_ts = now.strftime("%Y%m%d_%H%M%S")

    # Geriye uyumlu tekil metin temsili
    text_parts: List[str] = []
    if tr_clean:
        text_parts.append(tr_clean)
    if en_clean:
        text_parts.append(en_clean)
    combined_text = "\n\n".join(text_parts)

    record: Dict[str, Any] = {
        "text": combined_text,
        "turkish_ozet": tr_clean,
        "english_abstract": en_clean,
        "keywords": kw_list,
        "source": str(source or "unknown"),
        "approved_files": approved_names,
        "timestamp": iso_ts,
    }
    proje.setdefault("generated_abstracts", []).append(record)
    proje["ozet"] = tr_clean or en_clean

    # Zero-Trust hedef dizin doğrulaması
    base_dir = os.path.realpath(uploads_dir)
    os.makedirs(base_dir, exist_ok=True)

    clean_proj_name = _sanitize_project_filename_prefix(proje.get("ad", "Proje"))
    file_name = f"{clean_proj_name}_Abstract_{file_ts}.tex"
    out_path = os.path.realpath(os.path.join(base_dir, file_name))

    if os.path.commonpath([base_dir, out_path]) != base_dir:
        raise ValueError("Güvenlik ihlali: Hedef dosya yolu uploads_dir dışına çıkamaz.")

    LaTeXExporter.export_academic_abstract(
        proje=proje,
        output_path=out_path,
        turkish_ozet=tr_clean,
        english_abstract=en_clean,
        keywords=kw_list,
        user_profile=user_profile,
        full_report=bool(full_report),
    )

    file_entry: Dict[str, Any] = {
        "id": str(uuid.uuid4()),
        "type": "file",
        "name": file_name,
        "path": out_path,
        "parent": "",
        "last_opened_at": None,
        "access_count": 0,
        "storage_policy": "AUTO",
    }
    proje.setdefault("dosyalar", []).append(file_entry)

    return {
        "tex_path": out_path,
        "file_entry": file_entry,
        "abstract_record": record,
    }
