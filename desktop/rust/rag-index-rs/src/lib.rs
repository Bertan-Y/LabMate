use pyo3::prelude::*;
use serde_json::{Map, Value};
use std::collections::{HashMap, HashSet};
use unicode_general_category::{GeneralCategory, get_general_category};
use unicode_normalization::UnicodeNormalization;

const FNV_OFFSET_BASIS: u64 = 0xcbf29ce484222325;
const FNV_PRIME: u64 = 0x100000001b3;

fn map_turkish_char(ch: char) -> char {
    match ch {
        'İ' | 'I' | 'ı' => 'i',
        'Ş' | 'ş' => 's',
        'Ğ' | 'ğ' => 'g',
        'Ü' | 'ü' => 'u',
        'Ö' | 'ö' => 'o',
        'Ç' | 'ç' => 'c',
        other => other,
    }
}

/// Türkçe karakterleri ASCII küçük harfe indirger, alfasayısal olmayanları boşluğa çevirir.
fn normalize_turkish_impl(text: &str) -> String {
    if text.is_empty() {
        return String::new();
    }

    let mut out = String::with_capacity(text.len());
    let mut prev_space = true;

    for raw_ch in text.chars() {
        let mapped = map_turkish_char(raw_ch);
        for lower_ch in mapped.to_lowercase() {
            for norm_ch in lower_ch.nfd() {
                if get_general_category(norm_ch) == GeneralCategory::NonspacingMark {
                    continue;
                }
                if norm_ch.is_ascii_alphanumeric() {
                    out.push(norm_ch);
                    prev_space = false;
                } else if !prev_space {
                    out.push(' ');
                    prev_space = true;
                }
            }
        }
    }

    if out.ends_with(' ') {
        out.pop();
    }
    out
}

/// Deterministik 64-bit FNV-1a hex hash.
fn content_hash_impl(text: &str) -> String {
    let mut hash = FNV_OFFSET_BASIS;
    for byte in text.as_bytes() {
        hash ^= u64::from(*byte);
        hash = hash.wrapping_mul(FNV_PRIME);
    }
    format!("{hash:016x}")
}

/// Son `overlap` karakteri kelime/boşluk sınırına yakın şekilde döndürür.
fn tail_overlap(s: &str, overlap_chars: usize) -> String {
    if overlap_chars == 0 || s.is_empty() {
        return String::new();
    }
    let total_chars = s.chars().count();
    if total_chars <= overlap_chars {
        return s.trim().to_string();
    }
    let start_idx = total_chars - overlap_chars;
    let slice: String = s.chars().skip(start_idx).collect();
    if let Some(pos) = slice.find(char::is_whitespace) {
        let after = slice[pos..].trim();
        if !after.is_empty() {
            return after.to_string();
        }
    }
    slice.trim().to_string()
}

/// Uzun bir tek parçayı karakter sınırına göre güvenli biçimde böler.
fn split_long_segment(segment: &str, max_chars: usize, overlap_chars: usize) -> Vec<String> {
    let chars: Vec<char> = segment.chars().collect();
    let len = chars.len();
    if len == 0 {
        return Vec::new();
    }
    if len <= max_chars {
        let trimmed = segment.trim();
        return if trimmed.is_empty() {
            Vec::new()
        } else {
            vec![trimmed.to_string()]
        };
    }

    let mut chunks = Vec::new();
    let step = max_chars.saturating_sub(overlap_chars).max(1);
    let mut start = 0;

    while start < len {
        let end = (start + max_chars).min(len);
        let mut actual_end = end;

        // Mümkünse boşluk sınırından kırp
        if end < len {
            let search_floor = start + (max_chars / 2);
            let mut found = None;
            for i in (search_floor..end).rev() {
                if chars[i].is_whitespace() {
                    found = Some(i);
                    break;
                }
            }
            if let Some(idx) = found {
                actual_end = idx;
            }
        }

        let piece: String = chars[start..actual_end].iter().collect();
        let trimmed = piece.trim();
        if !trimmed.is_empty() {
            chunks.push(trimmed.to_string());
        }

        if end >= len {
            break;
        }
        let next_start = actual_end.saturating_sub(overlap_chars);
        start = if next_start <= start {
            start + step
        } else {
            next_start
        };
    }

    chunks
}

/// Paragraf/satır sınırı duyarlı, sınırlı bellekli metin parçalama.
fn chunk_text_impl(text: &str, max_chars: usize, overlap_chars: usize) -> Vec<String> {
    let trimmed_text = text.trim();
    if trimmed_text.is_empty() {
        return Vec::new();
    }

    let eff_max = max_chars.max(120);
    let eff_overlap = overlap_chars.min(eff_max / 3);

    // Önce paragraf/satır bazlı segmentler oluştur (CRLF normalize).
    let normalized = trimmed_text.replace("\r\n", "\n").replace('\r', "\n");
    let mut segments: Vec<String> = Vec::new();
    for para in normalized.split("\n\n") {
        let p = para.trim();
        if p.is_empty() {
            continue;
        }
        if p.chars().count() <= eff_max {
            segments.push(p.to_string());
        } else {
            for line in p.split('\n') {
                let l = line.trim();
                if !l.is_empty() {
                    segments.push(l.to_string());
                }
            }
        }
    }

    let mut chunks: Vec<String> = Vec::new();
    let mut current = String::new();
    let mut current_chars = 0usize;

    for seg in segments {
        let seg_chars = seg.chars().count();
        if seg_chars > eff_max {
            if !current.trim().is_empty() {
                chunks.push(current.trim().to_string());
                current.clear();
                current_chars = 0;
            }
            for sub in split_long_segment(&seg, eff_max, eff_overlap) {
                chunks.push(sub);
            }
            continue;
        }

        let sep_len = if current.is_empty() { 0 } else { 1 };
        if current_chars + sep_len + seg_chars <= eff_max {
            if !current.is_empty() {
                current.push('\n');
                current_chars += 1;
            }
            current.push_str(&seg);
            current_chars += seg_chars;
        } else {
            let finalized = current.trim().to_string();
            if !finalized.is_empty() {
                chunks.push(finalized.clone());
            }
            let overlap = tail_overlap(&finalized, eff_overlap);
            current.clear();
            current_chars = 0;
            if !overlap.is_empty() && overlap.chars().count() + 1 + seg_chars <= eff_max {
                current.push_str(&overlap);
                current.push('\n');
                current_chars = overlap.chars().count() + 1;
            }
            current.push_str(&seg);
            current_chars += seg_chars;
        }
    }

    let last = current.trim();
    if !last.is_empty() {
        chunks.push(last.to_string());
    }

    chunks
}

fn build_chunks_jsonl_impl(
    source_id: &str,
    source_name: &str,
    source_type: &str,
    text: &str,
    max_chars: usize,
    overlap_chars: usize,
    doc_hash: &str,
) -> String {
    let chunks = chunk_text_impl(text, max_chars, overlap_chars);
    if chunks.is_empty() {
        return String::new();
    }

    let effective_hash = if doc_hash.trim().is_empty() {
        content_hash_impl(text)
    } else {
        doc_hash.to_string()
    };

    let mut lines: Vec<String> = Vec::with_capacity(chunks.len());
    for (idx, chunk) in chunks.into_iter().enumerate() {
        let mut obj = Map::new();
        let chunk_id = format!("{source_id}#{idx}");
        obj.insert("id".to_string(), Value::String(chunk_id));
        obj.insert("source_id".to_string(), Value::String(source_id.to_string()));
        obj.insert("source_name".to_string(), Value::String(source_name.to_string()));
        obj.insert("source_type".to_string(), Value::String(source_type.to_string()));
        obj.insert("chunk_index".to_string(), Value::from(idx));
        obj.insert("hash".to_string(), Value::String(effective_hash.clone()));
        obj.insert("text".to_string(), Value::String(chunk));
        if let Ok(line) = serde_json::to_string(&Value::Object(obj)) {
            lines.push(line);
        }
    }

    lines.join("\n")
}

fn tokenize(text: &str) -> Vec<String> {
    normalize_turkish_impl(text)
        .split_whitespace()
        .filter(|tok| tok.len() >= 2)
        .map(str::to_string)
        .collect()
}

fn bm25_search_impl(query: &str, docs_json: &str, top_k: usize) -> String {
    if top_k == 0 {
        return "[]".to_string();
    }
    let query_tokens = tokenize(query);
    if query_tokens.is_empty() {
        return "[]".to_string();
    }

    let docs_val: Value = match serde_json::from_str(docs_json) {
        Ok(v) => v,
        Err(_) => return "[]".to_string(),
    };
    let docs = match docs_val.as_array() {
        Some(arr) if !arr.is_empty() => arr,
        _ => return "[]".to_string(),
    };

    let n = docs.len() as f64;
    let mut doc_term_freqs: Vec<HashMap<String, usize>> = Vec::with_capacity(docs.len());
    let mut doc_lengths: Vec<usize> = Vec::with_capacity(docs.len());
    let mut df: HashMap<String, usize> = HashMap::new();

    for doc in docs {
        let text = doc.get("text").and_then(Value::as_str).unwrap_or("");
        let source_name = doc.get("source_name").and_then(Value::as_str).unwrap_or("");
        let combined = if source_name.is_empty() {
            text.to_string()
        } else {
            format!("{source_name} {text}")
        };
        let tokens = tokenize(&combined);
        let dl = tokens.len();
        doc_lengths.push(dl);

        let mut tf: HashMap<String, usize> = HashMap::new();
        let mut seen: HashSet<String> = HashSet::new();
        for tok in tokens {
            *tf.entry(tok.clone()).or_insert(0) += 1;
            if seen.insert(tok.clone()) {
                *df.entry(tok).or_insert(0) += 1;
            }
        }
        doc_term_freqs.push(tf);
    }

    let total_len: usize = doc_lengths.iter().sum();
    let avg_dl = if total_len == 0 {
        1.0
    } else {
        (total_len as f64) / n
    };

    let k1 = 1.5_f64;
    let b = 0.75_f64;

    // Tekil sorgu terimleri üzerinden skorla.
    let mut unique_query: Vec<String> = Vec::new();
    let mut q_seen: HashSet<String> = HashSet::new();
    for tok in query_tokens {
        if q_seen.insert(tok.clone()) {
            unique_query.push(tok);
        }
    }

    let mut scored: Vec<(f64, usize)> = Vec::new();
    for (idx, tf_map) in doc_term_freqs.iter().enumerate() {
        let dl = doc_lengths[idx] as f64;
        if dl == 0.0 {
            continue;
        }
        let mut score = 0.0_f64;
        for qtok in &unique_query {
            let Some(&tf_raw) = tf_map.get(qtok) else {
                continue;
            };
            let tf = tf_raw as f64;
            let doc_freq = df.get(qtok).copied().unwrap_or(0) as f64;
            let idf = ((n - doc_freq + 0.5) / (doc_freq + 0.5) + 1.0).ln();
            let denom = tf + k1 * (1.0 - b + b * (dl / avg_dl));
            score += idf * ((tf * (k1 + 1.0)) / denom);
        }
        if score > 0.0 {
            scored.push((score, idx));
        }
    }

    scored.sort_by(|a, b| b.0.total_cmp(&a.0).then_with(|| a.1.cmp(&b.1)));
    scored.truncate(top_k);

    let mut results: Vec<Value> = Vec::with_capacity(scored.len());
    for (score, idx) in scored {
        let mut item = match docs[idx].as_object() {
            Some(map) => map.clone(),
            None => Map::new(),
        };
        let rounded = (score * 10_000.0).round() / 10_000.0;
        item.insert("score".to_string(), Value::from(rounded));
        results.push(Value::Object(item));
    }

    serde_json::to_string(&results).unwrap_or_else(|_| "[]".to_string())
}

#[pyfunction]
fn normalize_turkish(text: &str) -> String {
    normalize_turkish_impl(text)
}

#[pyfunction]
fn content_hash(text: &str) -> String {
    content_hash_impl(text)
}

#[pyfunction]
#[pyo3(signature = (text, max_chars=700, overlap_chars=100))]
fn chunk_text(text: &str, max_chars: usize, overlap_chars: usize) -> Vec<String> {
    chunk_text_impl(text, max_chars, overlap_chars)
}

#[pyfunction]
#[pyo3(signature = (source_id, source_name, source_type, text, max_chars=700, overlap_chars=100, doc_hash=""))]
fn build_chunks_jsonl(
    source_id: &str,
    source_name: &str,
    source_type: &str,
    text: &str,
    max_chars: usize,
    overlap_chars: usize,
    doc_hash: &str,
) -> String {
    build_chunks_jsonl_impl(
        source_id,
        source_name,
        source_type,
        text,
        max_chars,
        overlap_chars,
        doc_hash,
    )
}

#[pyfunction]
#[pyo3(signature = (query, docs_json, top_k=4))]
fn bm25_search(query: &str, docs_json: &str, top_k: usize) -> String {
    bm25_search_impl(query, docs_json, top_k)
}

#[pymodule]
fn rag_index_rs(m: &Bound<'_, PyModule>) -> PyResult<()> {
    m.add_function(wrap_pyfunction!(normalize_turkish, m)?)?;
    m.add_function(wrap_pyfunction!(content_hash, m)?)?;
    m.add_function(wrap_pyfunction!(chunk_text, m)?)?;
    m.add_function(wrap_pyfunction!(build_chunks_jsonl, m)?)?;
    m.add_function(wrap_pyfunction!(bm25_search, m)?)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_normalize_turkish() {
        assert_eq!(normalize_turkish_impl("Şeker Çözeltisi"), "seker cozeltisi");
        assert_eq!(normalize_turkish_impl("İĞNE & ÖRNEK-12"), "igne ornek 12");
        assert_eq!(normalize_turkish_impl("IŞIK / ılık"), "isik ilik");
    }

    #[test]
    fn test_content_hash_deterministic() {
        let h1 = content_hash_impl("LabMate RAG test");
        let h2 = content_hash_impl("LabMate RAG test");
        let h3 = content_hash_impl("LabMate RAG test!");
        assert_eq!(h1.len(), 16);
        assert_eq!(h1, h2);
        assert_ne!(h1, h3);
    }

    #[test]
    fn test_chunk_text_limits_and_overlap() {
        let para = "Deney protokolü kapsamında pH 7.4 tampon çözeltisi hazırlandı ve 25 C sıcaklıkta bekletildi. ".repeat(6);
        let chunks = chunk_text_impl(&para, 80, 1000); // min 120, max overlap 40
        assert!(chunks.len() >= 2);
        for c in &chunks {
            assert!(c.chars().count() <= 140);
        }
    }

    #[test]
    fn test_build_chunks_jsonl() {
        let jsonl = build_chunks_jsonl_impl(
            "f1",
            "rapor.md",
            "file",
            "Birinci paragraf deney verilerini içerir.\n\nİkinci paragraf sonuçları özetler.",
            200,
            20,
            "abc123",
        );
        let lines: Vec<&str> = jsonl.lines().collect();
        assert!(!lines.is_empty());
        let parsed: Value = serde_json::from_str(lines[0]).unwrap();
        assert_eq!(parsed["id"], "f1#0");
        assert_eq!(parsed["source_id"], "f1");
        assert_eq!(parsed["source_name"], "rapor.md");
        assert_eq!(parsed["source_type"], "file");
        assert_eq!(parsed["chunk_index"], 0);
        assert_eq!(parsed["hash"], "abc123");
        assert!(parsed["text"].as_str().unwrap().contains("Birinci paragraf"));
    }

    #[test]
    fn test_bm25_search_turkish() {
        let docs = serde_json::json!([
            {"id": "1", "source_name": "pcr.txt", "source_type": "file", "text": "Glikoz çözeltisi santrifüj sonrası ölçüldü."},
            {"id": "2", "source_name": "tampon.txt", "source_type": "file", "text": "Tuz tamponu soğutucuda saklandı."},
            {"id": "3", "source_name": "seker.txt", "source_type": "lab_note", "text": "Şeker çözeltisi absorbans değeri 0.42 çıktı."}
        ]).to_string();

        let res_str = bm25_search_impl("seker cozeltisi", &docs, 2);
        let res: Value = serde_json::from_str(&res_str).unwrap();
        let arr = res.as_array().unwrap();
        assert_eq!(arr.len(), 2);
        assert_eq!(arr[0]["id"], "3");
        assert!(arr[0]["score"].as_f64().unwrap() > 0.0);
    }
}
