//! The Rust port of `qr_procedure_share.py`.
//!
//! Replace each `unimplemented!` with the port of the source function. Return `Err` where
//! the source throws or raises: the caller gets an error there too. After changing a
//! signature, run `rust-anything refresh` to regenerate the bindings. `rust-anything diff` checks
//! behavior against what the source recorded.

#![forbid(unsafe_code)]

use std::io::{Read, Write};

use base64::Engine;
use flate2::Compression;
use flate2::GzBuilder;
use flate2::read::MultiGzDecoder;
use serde_json::{Map, Value};

const SCHEME_PREFIX: &str = "labmate://procedure-import?v=1&d=";
const MAX_DECOMPRESSED_BYTES: usize = 1_048_576;

fn is_truthy(v: &Value) -> bool {
    match v {
        Value::Null => false,
        Value::Bool(b) => *b,
        Value::Number(n) => n.as_f64().map(|x| x != 0.0).unwrap_or(false),
        Value::String(s) => !s.is_empty(),
        Value::Array(a) => !a.is_empty(),
        Value::Object(o) => !o.is_empty(),
    }
}

fn get_or(obj: &Map<String, Value>, key: &str, default: Value) -> Value {
    obj.get(key).cloned().unwrap_or(default)
}

fn get_null(obj: &Map<String, Value>, key: &str) -> Value {
    obj.get(key).cloned().unwrap_or(Value::Null)
}

fn as_dict<'a>(v: &'a Value, msg: &str) -> Result<&'a Map<String, Value>, String> {
    v.as_object().ok_or_else(|| msg.to_string())
}

/// Port of `encode_procedure_qr_uri` (`qr_procedure_share.py:26`).
pub fn encode_procedure_qr_uri(procedure: serde_json::Value) -> Result<String, String> {
    let proc_obj = as_dict(&procedure, "Geçersiz prosedür verisi")?;

    let mut malzemeler_out: Vec<Value> = Vec::new();
    let malzemeler_val = proc_obj.get("malzemeler").cloned().unwrap_or(Value::Null);
    if is_truthy(&malzemeler_val) {
        let arr = malzemeler_val
            .as_array()
            .ok_or_else(|| "Geçersiz prosedür verisi".to_string())?;
        for m in arr {
            let mo = as_dict(m, "Geçersiz prosedür verisi")?;
            let mut out = Map::new();
            out.insert(
                "ad".to_string(),
                get_or(mo, "ad", Value::String(String::new())),
            );
            out.insert(
                "miktar".to_string(),
                get_or(mo, "miktar", Value::String(String::new())),
            );
            out.insert("derisim_birimi".to_string(), get_null(mo, "derisim_birimi"));
            out.insert(
                "hazirlama_hacmi_ml".to_string(),
                get_null(mo, "hazirlama_hacmi_ml"),
            );
            out.insert("mol_agirligi".to_string(), get_null(mo, "mol_agirligi"));
            malzemeler_out.push(Value::Object(out));
        }
    }

    let mut steps_out: Vec<Value> = Vec::new();
    let steps_val = proc_obj
        .get("protocol_steps")
        .cloned()
        .unwrap_or(Value::Null);
    if is_truthy(&steps_val) {
        let arr = steps_val
            .as_array()
            .ok_or_else(|| "Geçersiz prosedür verisi".to_string())?;
        for (idx, s) in arr.iter().enumerate() {
            let so = as_dict(s, "Geçersiz prosedür verisi")?;
            let mut out = Map::new();
            out.insert(
                "stepOrder".to_string(),
                get_or(so, "stepOrder", Value::Number(((idx + 1) as u64).into())),
            );
            out.insert(
                "type".to_string(),
                get_or(so, "type", Value::String("ACTION".to_string())),
            );
            out.insert(
                "action".to_string(),
                get_or(so, "action", Value::String(String::new())),
            );
            let duration = match so.get("durationSeconds") {
                Some(v) => v.clone(),
                None => get_null(so, "duration_seconds"),
            };
            out.insert("durationSeconds".to_string(), duration);
            out.insert("temperature".to_string(), get_null(so, "temperature"));
            out.insert("notes".to_string(), get_null(so, "notes"));
            steps_out.push(Value::Object(out));
        }
    }

    let mut payload = Map::new();
    payload.insert("v".to_string(), Value::Number(1.into()));
    payload.insert(
        "ad".to_string(),
        get_or(proc_obj, "ad", Value::String("Prosedür".to_string())),
    );
    payload.insert(
        "adimlar".to_string(),
        get_or(proc_obj, "adimlar", Value::String(String::new())),
    );
    payload.insert("malzemeler".to_string(), Value::Array(malzemeler_out));
    payload.insert("protocol_steps".to_string(), Value::Array(steps_out));

    let raw = serde_json::to_string(&Value::Object(payload))
        .map_err(|e| format!("Geçersiz prosedür verisi: {e}"))?;
    let mut encoder = GzBuilder::new()
        .mtime(0)
        .operating_system(3)
        .write(Vec::new(), Compression::best());
    encoder
        .write_all(raw.as_bytes())
        .map_err(|e| format!("Geçersiz prosedür verisi: {e}"))?;
    let compressed = encoder
        .finish()
        .map_err(|e| format!("Geçersiz prosedür verisi: {e}"))?;
    let b64_url = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(compressed);
    Ok(format!("{SCHEME_PREFIX}{b64_url}"))
}

fn percent_decode(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out: Vec<u8> = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        match bytes[i] {
            b'+' => {
                out.push(b' ');
                i += 1;
            }
            b'%' if i + 2 < bytes.len() => {
                let h1 = (bytes[i + 1] as char).to_digit(16);
                let h2 = (bytes[i + 2] as char).to_digit(16);
                if let (Some(a), Some(b)) = (h1, h2) {
                    out.push((a * 16 + b) as u8);
                    i += 3;
                } else {
                    out.push(b'%');
                    i += 1;
                }
            }
            b => {
                out.push(b);
                i += 1;
            }
        }
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn extract_d_param(query: &str) -> Option<String> {
    for pair in query.split('&') {
        if pair.is_empty() {
            continue;
        }
        let (name, value) = match pair.find('=') {
            Some(pos) => (&pair[..pos], &pair[pos + 1..]),
            None => (pair, ""),
        };
        let name = percent_decode(name);
        if name != "d" {
            continue;
        }
        let value = percent_decode(value);
        if value.is_empty() {
            continue;
        }
        return Some(value);
    }
    None
}

fn lenient_b64_decode(b64_part: &str) -> Option<Vec<u8>> {
    let padding = (4 - (b64_part.len() % 4)) % 4;
    let mut padded = String::with_capacity(b64_part.len() + padding);
    padded.push_str(b64_part);
    for _ in 0..padding {
        padded.push('=');
    }
    let mut filtered = String::with_capacity(padded.len());
    for c in padded.chars() {
        match c {
            'A'..='Z' | 'a'..='z' | '0'..='9' | '+' | '/' | '=' => filtered.push(c),
            '-' => filtered.push('+'),
            '_' => filtered.push('/'),
            _ => {}
        }
    }
    base64::engine::general_purpose::STANDARD
        .decode(filtered.as_bytes())
        .ok()
}

/// Port of `decode_procedure_qr_uri` (`qr_procedure_share.py:66`).
pub fn decode_procedure_qr_uri(uri_or_data: String) -> Result<Option<serde_json::Value>, String> {
    if uri_or_data.is_empty() {
        return Ok(None);
    }
    let text = uri_or_data.trim();
    if text.is_empty() {
        return Ok(None);
    }

    let b64_part: Option<String> = if let Some(rest) = text.strip_prefix("labmate://") {
        let netloc_end = rest.find(['/', '?', '#']).unwrap_or(rest.len());
        let netloc = &rest[..netloc_end];
        if netloc != "procedure-import" {
            return Ok(None);
        }
        let after = &rest[netloc_end..];
        let without_fragment = match after.find('#') {
            Some(p) => &after[..p],
            None => after,
        };
        let query = match without_fragment.find('?') {
            Some(p) => &without_fragment[p + 1..],
            None => "",
        };
        extract_d_param(query)
    } else {
        Some(text.to_string())
    };

    let b64_part = match b64_part {
        Some(s) if !s.is_empty() => s,
        _ => return Ok(None),
    };

    let compressed = match lenient_b64_decode(&b64_part) {
        Some(c) => c,
        None => return Ok(None),
    };

    let decoder = MultiGzDecoder::new(&compressed[..]);
    let mut decompressed = Vec::new();
    if decoder
        .take((MAX_DECOMPRESSED_BYTES + 1) as u64)
        .read_to_end(&mut decompressed)
        .is_err()
    {
        return Ok(None);
    }
    if decompressed.len() > MAX_DECOMPRESSED_BYTES {
        return Ok(None);
    }
    let raw_json = match String::from_utf8(decompressed) {
        Ok(s) => s,
        Err(_) => return Ok(None),
    };
    let data = match serde_json::from_str::<Value>(&raw_json) {
        Ok(v) => v,
        Err(_) => return Ok(None),
    };
    let data_obj = match data.as_object() {
        Some(o) => o,
        None => return Ok(None),
    };

    let mut adimlar: Vec<Value> = Vec::new();
    let steps_val = data_obj
        .get("protocol_steps")
        .cloned()
        .unwrap_or(Value::Null);
    if is_truthy(&steps_val) {
        let step_values: Vec<Value> = match &steps_val {
            Value::Array(arr) => arr.clone(),
            Value::String(s) => s.chars().map(|c| Value::String(c.to_string())).collect(),
            Value::Object(o) => o.keys().map(|k| Value::String(k.clone())).collect(),
            _ => return Err("protocol_steps is not iterable".to_string()),
        };
        for s in step_values {
            let so = match s.as_object() {
                Some(o) => o,
                None => continue,
            };
            let sure = match so.get("durationSeconds") {
                Some(v) => v.clone(),
                None => get_null(so, "duration_seconds"),
            };
            let mut adim = so.clone();
            adim.insert("durationSeconds".to_string(), sure.clone());
            adim.insert("duration_seconds".to_string(), sure);
            adimlar.push(Value::Object(adim));
        }
    }

    let mut out = Map::new();
    out.insert(
        "ad".to_string(),
        get_or(
            data_obj,
            "ad",
            Value::String("İçe Aktarılan Prosedür".to_string()),
        ),
    );
    out.insert(
        "adimlar".to_string(),
        get_or(data_obj, "adimlar", Value::String(String::new())),
    );
    out.insert(
        "malzemeler".to_string(),
        get_or(data_obj, "malzemeler", Value::Array(Vec::new())),
    );
    out.insert("protocol_steps".to_string(), Value::Array(adimlar));
    Ok(Some(Value::Object(out)))
}
