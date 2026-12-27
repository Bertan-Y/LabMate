//! The Rust port of `core/envanter_store.py`.
//!
//! Replace each `unimplemented!` with the port of the source function. Return `Err` where
//! the source throws or raises: the caller gets an error there too. After changing a
//! signature, run `rust-anything refresh` to regenerate the bindings. `rust-anything diff` checks
//! behavior against what the source recorded.

#![forbid(unsafe_code)]

use serde_json::{Map, Value};
use std::io::Read;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

const KAPSAM_LAB: &str = "lab";

/// Port of `eid_normalize` (`core/envanter_store.py:45`).
pub fn eid_normalize(eid: String) -> Result<String, String> {
    let deger = py_trim(&eid);
    if deger.is_empty() {
        return Ok(uuid4_hex());
    }
    if deger.len() == 32
        && deger
            .bytes()
            .all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
    {
        return Ok(deger.to_string());
    }
    Ok(md5_hex(deger.as_bytes()))
}

/// Port of `hedef_yolu` (`core/envanter_store.py:167`).
pub fn hedef_yolu(hedef: String) -> Result<String, String> {
    let sonuc = py_trim(&hedef);
    if sonuc.is_empty() || !valid_pid(sonuc) {
        return Err(format!(
            "ValueError: Geçersiz hedef: {}",
            py_repr_str(&hedef)
        ));
    }
    let root = env_root();
    if sonuc == KAPSAM_LAB {
        Ok(join_path(&join_path(&root, "lab"), "envanter.json"))
    } else {
        Ok(join_path(
            &join_path(&join_path(&root, "projeler"), sonuc),
            "envanter.json",
        ))
    }
}

/// Port of `gorunur` (`core/envanter_store.py:306`).
///
/// `user_name` defaults to `""` in the source.
///
/// `kullanicinin_projeleri` defaults to `None` in the source.
pub fn gorunur(
    kayit: serde_json::Value,
    proje_pid: String,
    user_name: String,
    kullanicinin_projeleri: Option<serde_json::Value>,
) -> Result<bool, String> {
    let _ = &user_name;
    let Some(dict) = as_dict(&kayit) else {
        return Ok(false);
    };
    if proje_pid.is_empty() {
        return Ok(false);
    }
    let mut bagli = liste(dict.get("proje_ids"))?;
    for item in liste(dict.get("bagli_projeler"))? {
        if !bagli.contains(&item) {
            bagli.push(item);
        }
    }
    if bagli.contains(&proje_pid) {
        return Ok(true);
    }
    if dict
        .get("kapsam")
        .and_then(decode_string_marker)
        .is_some_and(|k| k == KAPSAM_LAB)
    {
        let Some(kullanici) = kullanicinin_projeleri else {
            return Ok(true);
        };
        if matches!(kullanici, Value::Null) {
            return Ok(true);
        }
        return contains_in(&kullanici, &proje_pid);
    }
    Ok(false)
}

/// Port of `uyari_gerekir` (`core/envanter_store.py:332`).
pub fn uyari_gerekir(kayit: serde_json::Value) -> Result<bool, String> {
    let Some(dict) = as_dict(&kayit) else {
        return Ok(false);
    };
    let esik = sayi(dict.get("uyari_esigi"), 0.0);
    if !(esik > 0.0) {
        return Ok(false);
    }
    let miktar = sayi(dict.get("miktar"), 0.0);
    Ok(miktar <= esik)
}

struct DictRef<'a> {
    map: Option<&'a Map<String, Value>>,
    pairs: Option<&'a Vec<Value>>,
}

impl<'a> DictRef<'a> {
    fn get(&self, key: &str) -> Option<&'a Value> {
        if let Some(map) = self.map {
            return map.get(key);
        }
        if let Some(pairs) = self.pairs {
            for pair in pairs {
                let pair = pair.as_array()?;
                if pair.len() == 2 && decode_string_marker(&pair[0]).is_some_and(|k| k == key) {
                    return Some(&pair[1]);
                }
            }
        }
        None
    }
}

fn as_dict(value: &Value) -> Option<DictRef<'_>> {
    let Value::Object(map) = value else {
        return None;
    };
    if map.len() == 1 {
        let (key, inner) = map.iter().next()?;
        if key == "$object" {
            return match inner {
                Value::Object(inner) => Some(DictRef {
                    map: Some(inner),
                    pairs: None,
                }),
                _ => None,
            };
        }
        if key == "$dict" {
            return match inner {
                Value::Array(pairs) => Some(DictRef {
                    map: None,
                    pairs: Some(pairs),
                }),
                _ => None,
            };
        }
        if is_marker_key(key) {
            return None;
        }
    }
    if map.len() == 2 && map.contains_key("$object") && map.contains_key("attrs") {
        return None;
    }
    Some(DictRef {
        map: Some(map),
        pairs: None,
    })
}

fn is_marker_key(key: &str) -> bool {
    matches!(
        key,
        "$bytes"
            | "$codepoints"
            | "$complex"
            | "$cycle"
            | "$date"
            | "$datetime"
            | "$decimal"
            | "$dict"
            | "$float"
            | "$fraction"
            | "$int"
            | "$num"
            | "$numpy"
            | "$object"
            | "$path"
            | "$range"
            | "$repr"
            | "$set"
            | "$time"
            | "$timedelta"
            | "$tuple"
            | "$undefined"
            | "$utf16"
            | "$uuid"
    )
}

fn decode_string_marker(value: &Value) -> Option<String> {
    match value {
        Value::String(s) => Some(s.clone()),
        Value::Object(map) if map.len() == 1 => {
            let (key, inner) = map.iter().next()?;
            let Value::Array(items) = inner else {
                return None;
            };
            if key == "$utf16" {
                let units: Vec<u16> = items
                    .iter()
                    .map(|v| v.as_u64().unwrap_or(0xFFFD) as u16)
                    .collect();
                Some(String::from_utf16_lossy(&units))
            } else if key == "$codepoints" {
                Some(
                    items
                        .iter()
                        .map(|v| {
                            v.as_u64()
                                .and_then(|n| char::from_u32(n as u32))
                                .unwrap_or(char::REPLACEMENT_CHARACTER)
                        })
                        .collect(),
                )
            } else {
                None
            }
        }
        _ => None,
    }
}

fn liste(value: Option<&Value>) -> Result<Vec<String>, String> {
    let Some(value) = value else {
        return Ok(Vec::new());
    };
    if matches!(value, Value::Null) {
        return Ok(Vec::new());
    }
    let parcalar: Vec<&Value> = match value {
        Value::String(_) => vec![value],
        Value::Object(map) if map.len() == 1 => {
            if let Some(s) = decode_string_marker(value) {
                let _ = s;
                vec![value]
            } else if let Some(Value::Array(items)) = map.get("$set") {
                items.iter().collect()
            } else if let Some(Value::Array(items)) = map.get("$tuple") {
                items.iter().collect()
            } else {
                return Err(format!(
                    "ValueError: Liste bekleniyordu: {}",
                    py_repr(value)
                ));
            }
        }
        Value::Array(items) => items.iter().collect(),
        _ => {
            return Err(format!(
                "ValueError: Liste bekleniyordu: {}",
                py_repr(value)
            ));
        }
    };
    let mut sonuc: Vec<String> = Vec::new();
    for p in parcalar {
        let text = py_str(p);
        let s = py_trim(&text);
        if !s.is_empty() && !sonuc.iter().any(|x| x == s) {
            sonuc.push(s.to_string());
        }
    }
    Ok(sonuc)
}

fn contains_in(container: &Value, needle: &str) -> Result<bool, String> {
    if let Some(text) = decode_string_marker(container) {
        return Ok(text.contains(needle));
    }
    match container {
        Value::Array(items) => Ok(items
            .iter()
            .any(|item| decode_string_marker(item).is_some_and(|s| s == needle))),
        Value::Object(map) if map.len() == 1 => {
            if let Some(Value::Array(items)) = map.get("$set") {
                return Ok(items
                    .iter()
                    .any(|item| decode_string_marker(item).is_some_and(|s| s == needle)));
            }
            if let Some(Value::Array(items)) = map.get("$tuple") {
                return Ok(items
                    .iter()
                    .any(|item| decode_string_marker(item).is_some_and(|s| s == needle)));
            }
            if let Some(Value::Array(pairs)) = map.get("$dict") {
                return Ok(pairs.iter().any(|pair| {
                    pair.as_array()
                        .and_then(|p| p.first())
                        .and_then(decode_string_marker)
                        .is_some_and(|k| k == needle)
                }));
            }
            if let Some(Value::Object(inner)) = map.get("$object") {
                return Ok(inner.keys().any(|k| k == needle));
            }
            Err(format!(
                "TypeError: argument of type '{}' is not iterable",
                py_type_name(container)
            ))
        }
        Value::Object(map) => Ok(map.keys().any(|k| k == needle)),
        _ => Err(format!(
            "TypeError: argument of type '{}' is not iterable",
            py_type_name(container)
        )),
    }
}

fn sayi(value: Option<&Value>, default: f64) -> f64 {
    let Some(value) = value else {
        return default;
    };
    match value {
        Value::Null => default,
        Value::Bool(b) => {
            if *b {
                1.0
            } else {
                0.0
            }
        }
        Value::Number(n) => n.as_f64().filter(|f| f.is_finite()).unwrap_or(default),
        Value::String(s) => parse_sayi(s).unwrap_or(default),
        Value::Object(map) if map.len() == 1 => {
            if let Some(Value::String(s)) = map.get("$int") {
                return s
                    .parse::<f64>()
                    .ok()
                    .filter(|f| f.is_finite())
                    .unwrap_or(default);
            }
            if let Some(Value::String(s)) = map.get("$num") {
                return match s.as_str() {
                    "NaN" | "Infinity" | "-Infinity" => default,
                    "-0" => -0.0,
                    other => parse_sayi(other).unwrap_or(default),
                };
            }
            default
        }
        _ => default,
    }
}

fn parse_sayi(metin: &str) -> Option<f64> {
    let replaced: String = py_trim(metin)
        .chars()
        .map(|c| if c == ',' { '.' } else { c })
        .collect();
    if replaced.is_empty() {
        return None;
    }
    let cleaned = strip_numeric_underscores(&replaced);
    cleaned.parse::<f64>().ok()
}

fn strip_numeric_underscores(text: &str) -> String {
    if !text.contains('_') {
        return text.to_string();
    }
    let chars: Vec<char> = text.chars().collect();
    for (i, &c) in chars.iter().enumerate() {
        if c == '_' {
            let before = i > 0 && chars[i - 1].is_ascii_digit();
            let after = i + 1 < chars.len() && chars[i + 1].is_ascii_digit();
            if !before || !after {
                return text.to_string();
            }
        }
    }
    chars.into_iter().filter(|&c| c != '_').collect()
}

fn env_root() -> String {
    #[cfg(windows)]
    {
        let home = std::env::var("HOME").unwrap_or_default();
        let appdata = std::env::var("APPDATA")
            .ok()
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| {
                join_path(&join_path(&join_path(&home, "AppData"), "Roaming"), "")
                    .trim_end_matches('\\')
                    .to_string()
            });
        let base = join_path(&appdata, "LabMate");
        return join_path(&base, "envanter");
    }
    #[cfg(not(windows))]
    {
        let home = std::env::var("HOME").unwrap_or_default();
        let base = join_path(&join_path(&join_path(&home, ".local"), "share"), "LabMate");
        join_path(&base, "envanter")
    }
}

fn join_path(base: &str, name: &str) -> String {
    #[cfg(windows)]
    {
        if name.starts_with(['/', '\\']) || name.len() >= 2 && name.as_bytes()[1] == b':' {
            return name.to_string();
        }
        if base.is_empty() {
            return name.to_string();
        }
        if base.ends_with(['/', '\\']) {
            return format!("{base}{name}");
        }
        return format!("{base}\\{name}");
    }
    #[cfg(not(windows))]
    {
        if name.starts_with('/') {
            return name.to_string();
        }
        if base.is_empty() {
            return name.to_string();
        }
        if base.ends_with('/') {
            return format!("{base}{name}");
        }
        format!("{base}/{name}")
    }
}

fn valid_pid(ad: &str) -> bool {
    let mut chars = ad.chars();
    let Some(first) = chars.next() else {
        return false;
    };
    if !first.is_ascii_alphanumeric() {
        return false;
    }
    let rest = chars.as_str();
    if !(1..=63).contains(&rest.chars().count()) {
        return false;
    }
    rest.chars()
        .all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-')
}

fn py_trim(text: &str) -> &str {
    text.trim_matches(is_py_whitespace)
}

fn is_py_whitespace(c: char) -> bool {
    c.is_whitespace() || ('\u{1c}'..='\u{1f}').contains(&c)
}

fn py_type_name(value: &Value) -> &'static str {
    match value {
        Value::Null => "NoneType",
        Value::Bool(_) => "bool",
        Value::Number(n) => {
            if n.is_i64() || n.is_u64() {
                "int"
            } else {
                "float"
            }
        }
        Value::String(_) => "str",
        Value::Array(_) => "list",
        Value::Object(_) => "dict",
    }
}

fn py_num_str(n: &serde_json::Number) -> String {
    n.to_string()
}

fn py_str(value: &Value) -> String {
    if let Some(text) = decode_string_marker(value) {
        return text;
    }
    match value {
        Value::Null => "None".to_string(),
        Value::Bool(b) => (if *b { "True" } else { "False" }).to_string(),
        Value::Number(n) => py_num_str(n),
        Value::String(s) => s.clone(),
        Value::Array(items) => format!(
            "[{}]",
            items
                .iter()
                .map(py_repr)
                .collect::<Vec<String>>()
                .join(", ")
        ),
        Value::Object(map) => py_object_str(map),
    }
}

fn py_object_str(map: &Map<String, Value>) -> String {
    if map.len() == 1 {
        let (key, inner) = map.iter().next().unwrap();
        match (key.as_str(), inner) {
            ("$set", Value::Array(items)) => {
                if items.is_empty() {
                    return "set()".to_string();
                }
                return format!(
                    "{{{}}}",
                    items
                        .iter()
                        .map(py_repr)
                        .collect::<Vec<String>>()
                        .join(", ")
                );
            }
            ("$tuple", Value::Array(items)) => {
                if items.is_empty() {
                    return "()".to_string();
                }
                if items.len() == 1 {
                    return format!("({},)", py_repr(&items[0]));
                }
                return format!(
                    "({})",
                    items
                        .iter()
                        .map(py_repr)
                        .collect::<Vec<String>>()
                        .join(", ")
                );
            }
            ("$dict", Value::Array(pairs)) => {
                let parts: Vec<String> = pairs
                    .iter()
                    .filter_map(|pair| pair.as_array())
                    .filter(|pair| pair.len() == 2)
                    .map(|pair| format!("{}: {}", py_repr(&pair[0]), py_repr(&pair[1])))
                    .collect();
                return format!("{{{}}}", parts.join(", "));
            }
            ("$object", Value::Object(inner)) => {
                return py_object_str(inner);
            }
            ("$int", Value::String(s)) | ("$repr", Value::String(s)) => return s.clone(),
            ("$num", Value::String(s)) => {
                return match s.as_str() {
                    "NaN" => "nan".to_string(),
                    "Infinity" => "inf".to_string(),
                    "-Infinity" => "-inf".to_string(),
                    "-0" => "-0.0".to_string(),
                    other => other.to_string(),
                };
            }
            ("$utf16", _) | ("$codepoints", _) => {
                return decode_string_marker(&Value::Object(map.clone())).unwrap_or_default();
            }
            _ => {}
        }
    }
    let parts: Vec<String> = map
        .iter()
        .map(|(k, v)| format!("{}: {}", py_repr_str(k), py_repr(v)))
        .collect();
    format!("{{{}}}", parts.join(", "))
}

fn py_repr(value: &Value) -> String {
    match value {
        Value::String(s) => py_repr_str(s),
        Value::Object(_) if decode_string_marker(value).is_some() => {
            py_repr_str(&decode_string_marker(value).unwrap())
        }
        _ => py_str(value),
    }
}

fn py_repr_str(text: &str) -> String {
    let quote = if text.contains('\'') && !text.contains('"') {
        '"'
    } else {
        '\''
    };
    let mut out = String::with_capacity(text.len() + 2);
    out.push(quote);
    for c in text.chars() {
        match c {
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if c == quote => {
                out.push('\\');
                out.push(c);
            }
            c if (c as u32) < 0x100 && c.is_control() => {
                out.push_str(&format!("\\x{:02x}", c as u32));
            }
            c => out.push(c),
        }
    }
    out.push(quote);
    out
}

fn uuid4_hex() -> String {
    let mut bytes = [0u8; 16];
    let filled = std::fs::File::open("/dev/urandom")
        .and_then(|mut f| f.read_exact(&mut bytes))
        .is_ok();
    if !filled {
        static COUNTER: AtomicU64 = AtomicU64::new(0);
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_nanos() as u64)
            .unwrap_or(0);
        let c = COUNTER.fetch_add(1, Ordering::Relaxed);
        let pid = std::process::id() as u64;
        let seed = format!("{nanos}:{c}:{pid}");
        let digest = md5_bytes(seed.as_bytes());
        bytes.copy_from_slice(&digest);
    }
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    let mut out = String::with_capacity(32);
    for b in bytes {
        out.push_str(&format!("{b:02x}"));
    }
    out
}

fn md5_hex(input: &[u8]) -> String {
    let digest = md5_bytes(input);
    let mut out = String::with_capacity(32);
    for b in digest {
        out.push_str(&format!("{b:02x}"));
    }
    out
}

fn md5_bytes(input: &[u8]) -> [u8; 16] {
    const S: [u32; 64] = [
        7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 5, 9, 14, 20, 5, 9, 14, 20, 5,
        9, 14, 20, 5, 9, 14, 20, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 6, 10,
        15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
    ];
    const K: [u32; 64] = [
        0xd76aa478, 0xe8c7b756, 0x242070db, 0xc1bdceee, 0xf57c0faf, 0x4787c62a, 0xa8304613,
        0xfd469501, 0x698098d8, 0x8b44f7af, 0xffff5bb1, 0x895cd7be, 0x6b901122, 0xfd987193,
        0xa679438e, 0x49b40821, 0xf61e2562, 0xc040b340, 0x265e5a51, 0xe9b6c7aa, 0xd62f105d,
        0x02441453, 0xd8a1e681, 0xe7d3fbc8, 0x21e1cde6, 0xc33707d6, 0xf4d50d87, 0x455a14ed,
        0xa9e3e905, 0xfcefa3f8, 0x676f02d9, 0x8d2a4c8a, 0xfffa3942, 0x8771f681, 0x6d9d6122,
        0xfde5380c, 0xa4beea44, 0x4bdecfa9, 0xf6bb4b60, 0xbebfbc70, 0x289b7ec6, 0xeaa127fa,
        0xd4ef3085, 0x04881d05, 0xd9d4d039, 0xe6db99e5, 0x1fa27cf8, 0xc4ac5665, 0xf4292244,
        0x432aff97, 0xab9423a7, 0xfc93a039, 0x655b59c3, 0x8f0ccc92, 0xffeff47d, 0x85845dd1,
        0x6fa87e4f, 0xfe2ce6e0, 0xa3014314, 0x4e0811a1, 0xf7537e82, 0xbd3af235, 0x2ad7d2bb,
        0xeb86d391,
    ];
    let mut msg = input.to_vec();
    let bit_len = (input.len() as u64).wrapping_mul(8);
    msg.push(0x80);
    while msg.len() % 64 != 56 {
        msg.push(0);
    }
    msg.extend_from_slice(&bit_len.to_le_bytes());

    let mut a0: u32 = 0x67452301;
    let mut b0: u32 = 0xefcdab89;
    let mut c0: u32 = 0x98badcfe;
    let mut d0: u32 = 0x10325476;

    for chunk in msg.chunks_exact(64) {
        let mut m = [0u32; 16];
        for (i, word) in m.iter_mut().enumerate() {
            let start = i * 4;
            *word = u32::from_le_bytes([
                chunk[start],
                chunk[start + 1],
                chunk[start + 2],
                chunk[start + 3],
            ]);
        }
        let (mut a, mut b, mut c, mut d) = (a0, b0, c0, d0);
        for i in 0..64 {
            let (f, g) = match i {
                0..=15 => ((b & c) | ((!b) & d), i),
                16..=31 => ((d & b) | ((!d) & c), (5 * i + 1) % 16),
                32..=47 => (b ^ c ^ d, (3 * i + 5) % 16),
                _ => (c ^ (b | (!d)), (7 * i) % 16),
            };
            let temp = d;
            d = c;
            c = b;
            let x = a.wrapping_add(f).wrapping_add(K[i]).wrapping_add(m[g]);
            b = b.wrapping_add(x.rotate_left(S[i]));
            a = temp;
        }
        a0 = a0.wrapping_add(a);
        b0 = b0.wrapping_add(b);
        c0 = c0.wrapping_add(c);
        d0 = d0.wrapping_add(d);
    }

    let mut out = [0u8; 16];
    out[0..4].copy_from_slice(&a0.to_le_bytes());
    out[4..8].copy_from_slice(&b0.to_le_bytes());
    out[8..12].copy_from_slice(&c0.to_le_bytes());
    out[12..16].copy_from_slice(&d0.to_le_bytes());
    out
}
