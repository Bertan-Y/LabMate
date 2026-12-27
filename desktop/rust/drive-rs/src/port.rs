//! The Rust port of `core/drive.py`.
//!
//! Replace each `unimplemented!` with the port of the source function. Return `Err` where
//! the source throws or raises: the caller gets an error there too. After changing a
//! signature, run `rust-anything refresh` to regenerate the bindings. `rust-anything diff` checks
//! behavior against what the source recorded.

#![forbid(unsafe_code)]

use serde_json::{Map, Number, Value};
use std::collections::{BTreeSet, HashMap, HashSet};

/// Port of `file_entry_key` (`core/drive.py:26`).
pub fn file_entry_key(entry: serde_json::Value) -> Result<serde_json::Value, String> {
    let obj = match entry.as_object() {
        Some(o) => o,
        None => return Ok(Value::Null),
    };
    let mut k: Option<Value> = None;
    if let Some(v) = obj.get("id") {
        if py_truthy(v) {
            k = Some(v.clone());
        }
    }
    if k.is_none() {
        if let Some(v) = obj.get("drive_id") {
            if py_truthy(v) {
                k = Some(v.clone());
            }
        }
    }
    if let Some(k) = k {
        return Ok(k);
    }
    if let Some(name) = obj.get("name") {
        if py_truthy(name) {
            let parent = match obj.get("parent") {
                Some(p) if py_truthy(p) => p.clone(),
                _ => Value::String(String::new()),
            };
            let mut t = Map::new();
            t.insert("$tuple".to_string(), Value::Array(vec![parent, name.clone()]));
            return Ok(Value::Object(t));
        }
    }
    Ok(Value::Null)
}

/// Port of `merge_file_entries` (`core/drive.py:39`).
///
/// `deleted_ids` defaults to `None` in the source.
pub fn merge_file_entries(
    local_entries: serde_json::Value,
    remote_entries: serde_json::Value,
    deleted_ids: Option<serde_json::Value>,
) -> Result<serde_json::Value, String> {
    let mut deleted: HashSet<String> = HashSet::new();
    if let Some(d) = &deleted_ids {
        for x in py_iter_or_empty(d)? {
            deleted.insert(canonical(&x));
        }
    }

    let mut merged: HashMap<String, Value> = HashMap::new();
    let mut order: Vec<(String, bool)> = Vec::new();
    let mut index: HashMap<String, usize> = HashMap::new();

    for e in py_iter_or_empty(&local_entries)? {
        let obj = match e.as_object() {
            Some(o) => o,
            None => continue,
        };
        if obj.get("deleted").map(py_truthy).unwrap_or(false)
            || obj.get("is_deleted").map(py_truthy).unwrap_or(false)
        {
            continue;
        }
        file_add_entry(&e, &mut merged, &mut order, &mut index, &deleted);
    }

    for e in py_iter_or_empty(&remote_entries)? {
        let obj = match e.as_object() {
            Some(o) => o,
            None => continue,
        };
        let k_val = file_entry_key(e.clone()).unwrap_or(Value::Null);
        let k_opt = if k_val.is_null() {
            None
        } else {
            Some(canonical(&k_val))
        };
        let is_del = obj.get("deleted").map(py_truthy).unwrap_or(false)
            || obj.get("is_deleted").map(py_truthy).unwrap_or(false)
            || k_opt
                .as_ref()
                .map(|k| deleted.contains(k))
                .unwrap_or(false);
        if is_del {
            if let Some(k) = k_opt {
                if merged.remove(&k).is_some() {
                    if let Some(pos) = index.remove(&k) {
                        if let Some(slot) = order.get_mut(pos) {
                            slot.1 = false;
                        }
                    }
                }
            }
            continue;
        }
        file_add_entry(&e, &mut merged, &mut order, &mut index, &deleted);
    }

    let mut out = Vec::new();
    for (k, active) in order {
        if active {
            if let Some(v) = merged.get(&k) {
                out.push(v.clone());
            }
        }
    }
    Ok(Value::Array(out))
}

/// Port of `todo_entry_key` (`core/drive.py:105`).
pub fn todo_entry_key(entry: serde_json::Value) -> Result<serde_json::Value, String> {
    let obj = match entry.as_object() {
        Some(o) => o,
        None => return Ok(Value::Null),
    };
    match obj.get("id") {
        None | Some(Value::Null) => Ok(Value::Null),
        Some(Value::String(s)) if s.is_empty() => Ok(Value::Null),
        Some(v) => Ok(Value::String(py_str(v))),
    }
}

/// Port of `todo_updated_at` (`core/drive.py:115`).
pub fn todo_updated_at(entry: serde_json::Value) -> Result<serde_json::Value, String> {
    Ok(f64_value(todo_updated_at_f64(&entry)))
}

/// Port of `merge_todo_lists` (`core/drive.py:144`).
///
/// `deleted_ids` defaults to `None` in the source.
pub fn merge_todo_lists(
    base_entries: serde_json::Value,
    other_entries: serde_json::Value,
    deleted_ids: Option<serde_json::Value>,
) -> Result<serde_json::Value, String> {
    let mut deleted: HashSet<String> = HashSet::new();
    if let Some(d) = &deleted_ids {
        for x in py_iter_or_empty(d)? {
            deleted.insert(py_str(&x));
        }
    }

    let mut merged: HashMap<String, Value> = HashMap::new();
    let mut order: Vec<String> = Vec::new();
    let mut anon: Vec<Value> = Vec::new();

    for e in py_iter_or_empty(&base_entries)? {
        todo_take(&e, &deleted, &mut merged, &mut order, &mut anon);
    }
    for e in py_iter_or_empty(&other_entries)? {
        todo_take(&e, &deleted, &mut merged, &mut order, &mut anon);
    }

    let mut out = Vec::new();
    for k in order {
        if let Some(v) = merged.get(&k) {
            out.push(v.clone());
        }
    }
    out.extend(anon);
    Ok(Value::Array(out))
}

/// Port of `procedure_entry_key` (`core/drive.py:183`).
pub fn procedure_entry_key(entry: serde_json::Value) -> Result<serde_json::Value, String> {
    let obj = match entry.as_object() {
        Some(o) => o,
        None => return Ok(Value::Null),
    };
    let mut k: Option<&Value> = None;
    if let Some(v) = obj.get("id") {
        if py_truthy(v) {
            k = Some(v);
        }
    }
    if k.is_none() {
        if let Some(v) = obj.get("ad") {
            if py_truthy(v) {
                k = Some(v);
            }
        }
    }
    let k = match k {
        Some(v) => v,
        None => return Ok(Value::Null),
    };
    if matches!(k, Value::Null) || matches!(k, Value::String(s) if s.is_empty()) {
        return Ok(Value::Null);
    }
    Ok(Value::String(py_str(k).trim().to_string()))
}

/// Port of `procedure_updated_at` (`core/drive.py:193`).
pub fn procedure_updated_at(entry: serde_json::Value) -> Result<serde_json::Value, String> {
    Ok(f64_value(procedure_updated_at_f64(&entry)))
}

/// Port of `merge_procedure_lists` (`core/drive.py:228`).
///
/// `deleted_ids` defaults to `None` in the source.
pub fn merge_procedure_lists(
    base_entries: serde_json::Value,
    other_entries: serde_json::Value,
    deleted_ids: Option<serde_json::Value>,
) -> Result<serde_json::Value, String> {
    let mut deleted: HashSet<String> = HashSet::new();
    if let Some(d) = &deleted_ids {
        for x in py_iter_or_empty(d)? {
            let s = py_str(&x);
            let t = s.trim();
            if !t.is_empty() {
                deleted.insert(casefold(t));
            }
        }
    }

    let mut merged: Vec<Value> = Vec::new();
    let mut id_map: HashMap<String, BTreeSet<usize>> = HashMap::new();
    let mut ad_map: HashMap<String, BTreeSet<usize>> = HashMap::new();

    for e in py_iter_or_empty(&base_entries)? {
        proc_take(&e, true, &deleted, &mut merged, &mut id_map, &mut ad_map);
    }
    for e in py_iter_or_empty(&other_entries)? {
        proc_take(&e, false, &deleted, &mut merged, &mut id_map, &mut ad_map);
    }

    Ok(Value::Array(merged))
}

/// Port of `merge_project_data` (`core/drive.py:281`).
pub fn merge_project_data(
    base: serde_json::Value,
    other: serde_json::Value,
) -> Result<serde_json::Value, String> {
    let empty = Map::new();
    let base_obj = base.as_object().unwrap_or(&empty);
    let other_obj = other.as_object().unwrap_or(&empty);

    let mut merged: Map<String, Value> = base_obj.clone();
    let special = [
        "dosyalar",
        "deleted_file_ids",
        "_deleted_file_ids",
        "todo_list",
        "deleted_todo_ids",
        "prosedur_listesi",
        "procedures",
        "deleted_procedure_ids",
    ];
    for (k, v) in other_obj.iter() {
        if special.contains(&k.as_str()) {
            continue;
        }
        let need = match merged.get(k) {
            None => true,
            Some(cur) => py_empty(cur),
        };
        if need {
            merged.insert(k.clone(), v.clone());
        }
    }

    let mut deleted_raw: Vec<Value> = Vec::new();
    for p in [&base, &other] {
        if let Some(obj) = p.as_object() {
            for key in ["_deleted_file_ids", "deleted_file_ids"] {
                if let Some(v) = obj.get(key) {
                    deleted_raw.extend(py_iter_or_empty(v)?);
                }
            }
        }
    }

    let mut seen_files: HashSet<String> = HashSet::new();
    let mut del_files_out: Vec<Value> = Vec::new();
    for x in &deleted_raw {
        if matches!(x, Value::Null) || matches!(x, Value::String(s) if s.is_empty()) {
            continue;
        }
        let s = py_str(x);
        if seen_files.insert(s.clone()) {
            del_files_out.push(Value::String(s));
        }
    }
    merged.insert(
        "deleted_file_ids".to_string(),
        Value::Array(del_files_out),
    );

    let base_dos = chain_array(base_obj, &["dosyalar"]);
    let other_dos = chain_array(other_obj, &["dosyalar"]);
    let dosyalar = merge_file_entries(
        base_dos,
        other_dos,
        Some(Value::Array(deleted_raw)),
    )?;
    let dosyalar = sanitize_foreign_file_paths(dosyalar)?;
    merged.insert("dosyalar".to_string(), dosyalar);

    let mut del_todo: Vec<Value> = Vec::new();
    let mut seen_todo: HashSet<String> = HashSet::new();
    for p in [&base, &other] {
        if let Some(obj) = p.as_object() {
            if let Some(v) = obj.get("deleted_todo_ids") {
                for x in py_iter_or_empty(v)? {
                    let s = py_str(&x);
                    if seen_todo.insert(s.clone()) {
                        del_todo.push(Value::String(s));
                    }
                }
            }
        }
    }
    merged.insert(
        "deleted_todo_ids".to_string(),
        Value::Array(del_todo.clone()),
    );
    let base_todo = chain_array(base_obj, &["todo_list"]);
    let other_todo = chain_array(other_obj, &["todo_list"]);
    let todo_list = merge_todo_lists(
        base_todo,
        other_todo,
        Some(Value::Array(del_todo)),
    )?;
    merged.insert("todo_list".to_string(), todo_list);

    let mut del_proc: Vec<Value> = Vec::new();
    let mut seen_proc: HashSet<String> = HashSet::new();
    for p in [&base, &other] {
        if let Some(obj) = p.as_object() {
            if let Some(v) = obj.get("deleted_procedure_ids") {
                if py_truthy(v) {
                    if let Value::Array(a) = v {
                        for x in a {
                            let s = py_str(x);
                            let t = s.trim().to_string();
                            if !t.is_empty() && seen_proc.insert(t.clone()) {
                                del_proc.push(Value::String(t));
                            }
                        }
                    }
                }
            }
        }
    }
    merged.insert(
        "deleted_procedure_ids".to_string(),
        Value::Array(del_proc.clone()),
    );
    let base_pros = chain_array(base_obj, &["prosedur_listesi", "procedures"]);
    let other_pros = chain_array(other_obj, &["prosedur_listesi", "procedures"]);
    let birlesik = merge_procedure_lists(
        base_pros,
        other_pros,
        Some(Value::Array(del_proc)),
    )?;
    merged.insert("prosedur_listesi".to_string(), birlesik.clone());
    if base_obj.contains_key("procedures") || other_obj.contains_key("procedures") {
        let arr = match birlesik {
            Value::Array(a) => a.iter().map(|x| x.clone()).collect(),
            _ => Vec::new(),
        };
        merged.insert("procedures".to_string(), Value::Array(arr));
    }

    Ok(Value::Object(merged))
}

/// Port of `sanitize_foreign_file_paths` (`core/drive.py:345`).
pub fn sanitize_foreign_file_paths(
    entries: serde_json::Value,
) -> Result<serde_json::Value, String> {
    if !py_truthy(&entries) {
        return Ok(entries);
    }
    let uploads = match sanitize_uploads_dir() {
        Some(d) => d,
        None => return Ok(entries),
    };
    match entries {
        Value::Array(items) => {
            let mut out = Vec::with_capacity(items.len());
            for mut entry in items {
                let skip = match entry.as_object() {
                    None => true,
                    Some(obj) => matches!(obj.get("type"), Some(Value::String(s)) if s == "folder"),
                };
                if !skip {
                    if let Some(obj) = entry.as_object_mut() {
                        let raw = obj.get("path").cloned().unwrap_or(Value::Null);
                        let path = if py_truthy(&raw) {
                            raw
                        } else {
                            Value::String(String::new())
                        };
                        let name = obj.get("name").cloned().unwrap_or(Value::Null);
                        if !sanitize_is_usable_local_path(&path) {
                            let target = sanitize_local_cache_target(&path, &name, &uploads)?;
                            obj.insert("path".to_string(), Value::String(target));
                        }
                    }
                }
                out.push(entry);
            }
            Ok(Value::Array(out))
        }
        other @ (Value::String(_) | Value::Object(_) | Value::Null) => Ok(other),
        Value::Bool(_) => Err("TypeError: 'bool' object is not iterable".to_string()),
        Value::Number(n) => {
            if n.is_f64() {
                Err("TypeError: 'float' object is not iterable".to_string())
            } else {
                Err("TypeError: 'int' object is not iterable".to_string())
            }
        }
    }
}

fn sanitize_join(base: &str, part: &str, sep: char) -> String {
    if part.starts_with(sep) {
        part.to_string()
    } else if base.is_empty() || base.ends_with(sep) {
        format!("{}{}", base, part)
    } else {
        format!("{}{}{}", base, sep, part)
    }
}

fn sanitize_uploads_dir() -> Option<String> {
    let app = "LabMate";
    if cfg!(windows) {
        let appdata = match std::env::var("APPDATA") {
            Ok(v) if !v.is_empty() => Some(v),
            _ => None,
        };
        let parent = match appdata {
            Some(a) => a,
            None => match std::env::var("USERPROFILE") {
                Ok(u) if !u.is_empty() => sanitize_join(&u, "AppData", '\\'),
                _ => {
                    let drive = std::env::var("HOMEDRIVE").ok().unwrap_or_default();
                    let home = std::env::var("HOMEPATH").ok().unwrap_or_default();
                    if drive.is_empty() && home.is_empty() {
                        return None;
                    }
                    format!("{}{}", drive, home)
                }
            },
        };
        let roaming = sanitize_join(&parent, "Roaming", '\\');
        let base = sanitize_join(&roaming, app, '\\');
        Some(sanitize_join(&base, "uploads", '\\'))
    } else {
        let home = std::env::var("HOME").ok()?;
        let local = sanitize_join(&home, ".local", '/');
        let share = sanitize_join(&local, "share", '/');
        let base = sanitize_join(&share, app, '/');
        Some(sanitize_join(&base, "uploads", '/'))
    }
}

fn sanitize_name(v: &Value) -> String {
    let s = match v {
        Value::String(s) if !s.is_empty() => s,
        _ => return "isimsiz".to_string(),
    };
    let chars: Vec<char> = s.chars().collect();
    let mut out = String::new();
    let mut i = 0;
    while i < chars.len() {
        let c = chars[i];
        if c == '/' || c == '\\' || c == '\0' || c == '\r' || c == '\n' || c == '\t' {
            out.push('_');
            i += 1;
        } else if c == '.' && i + 1 < chars.len() && chars[i + 1] == '.' {
            out.push('_');
            i += 2;
        } else {
            out.push(c);
            i += 1;
        }
    }
    let trimmed: String = out
        .trim_matches(|c| c == '.' || c == ' ' || c == '\t')
        .to_string();
    let cut: String = trimmed.chars().take(240).collect();
    if cut.is_empty() {
        "isimsiz".to_string()
    } else {
        cut
    }
}

fn sanitize_posix_basename(s: &str) -> &str {
    match s.rfind('/') {
        Some(i) => &s[i + 1..],
        None => s,
    }
}

fn sanitize_is_usable_local_path(path: &Value) -> bool {
    let s = match path {
        Value::String(s) => s,
        _ => return false,
    };
    if s.is_empty() {
        return false;
    }
    if !cfg!(windows) {
        let chars: Vec<char> = s.chars().collect();
        if chars.len() >= 2 && chars[1] == ':' && chars[0].is_alphabetic() {
            return false;
        }
        if s.contains('\\') {
            return false;
        }
        if !s.starts_with('/') {
            return false;
        }
    }
    match std::fs::metadata(s) {
        Ok(m) => m.is_file(),
        Err(_) => false,
    }
}

fn sanitize_local_cache_target(
    path: &Value,
    name: &Value,
    uploads: &str,
) -> Result<String, String> {
    if sanitize_is_usable_local_path(path) {
        return Ok(py_str(path));
    }
    std::fs::create_dir_all(uploads).map_err(|e| format!("OSError: {}", e))?;
    let chosen = if py_truthy(name) {
        name.clone()
    } else {
        Value::String("dosya".to_string())
    };
    let mut base = String::new();
    if py_truthy(path) {
        let replaced = py_str(path).replace('\\', "/");
        base = sanitize_posix_basename(&replaced).to_string();
    }
    if base.is_empty() || base == "." || base == ".." || base.contains(':') {
        base = sanitize_name(&chosen);
    }
    base = sanitize_name(&Value::String(base));
    Ok(sanitize_join(uploads, &base, std::path::MAIN_SEPARATOR))
}

/// Port of `parse_drive_time` (`core/drive.py:369`).
pub fn parse_drive_time(cloud_dt_str: serde_json::Value) -> Result<serde_json::Value, String> {
    let _ = &cloud_dt_str;
    unimplemented!("port `parse_drive_time` from core/drive.py")
}

/// Port of `wants_local_copy` (`core/drive.py:399`).
pub fn wants_local_copy(entry: serde_json::Value) -> Result<serde_json::Value, String> {
    let _ = &entry;
    unimplemented!("port `wants_local_copy` from core/drive.py")
}

/// Port of `apply_cloud_mtime` (`core/drive.py:423`).
pub fn apply_cloud_mtime(
    local_path: serde_json::Value,
    modified_time_str: serde_json::Value,
) -> Result<serde_json::Value, String> {
    let _ = (&local_path, &modified_time_str);
    unimplemented!("port `apply_cloud_mtime` from core/drive.py")
}

/// Port of `is_usable_local_path` (`core/drive.py:445`).
pub fn is_usable_local_path(path: serde_json::Value) -> Result<serde_json::Value, String> {
    let _ = &path;
    unimplemented!("port `is_usable_local_path` from core/drive.py")
}

/// Port of `local_cache_target` (`core/drive.py:465`).
pub fn local_cache_target(
    path: serde_json::Value,
    name: serde_json::Value,
    uploads_dir: serde_json::Value,
) -> Result<serde_json::Value, String> {
    let _ = (&path, &name, &uploads_dir);
    unimplemented!("port `local_cache_target` from core/drive.py")
}

/// Port of `needs_pull` (`core/drive.py:487`).
///
/// `tolerance` defaults to `60.0` in the source.
pub fn needs_pull(
    local_mtime: serde_json::Value,
    cloud_dt: serde_json::Value,
    tolerance: f64,
) -> Result<serde_json::Value, String> {
    let _ = (&local_mtime, &cloud_dt, &tolerance);
    unimplemented!("port `needs_pull` from core/drive.py")
}

/// Port of `newest_local_project_mtime` (`core/drive.py:496`).
pub fn newest_local_project_mtime(
    pid: serde_json::Value,
    projects_dir: serde_json::Value,
) -> Result<serde_json::Value, String> {
    let _ = (&pid, &projects_dir);
    unimplemented!("port `newest_local_project_mtime` from core/drive.py")
}

/// Port of `pid_from_project_json_name` (`core/drive.py:555`).
pub fn pid_from_project_json_name(name: serde_json::Value) -> Result<serde_json::Value, String> {
    let _ = &name;
    unimplemented!("port `pid_from_project_json_name` from core/drive.py")
}

/// Port of `dizin_girdisi_olustur` (`core/drive.py:569`).
///
/// `rol` defaults to `None` in the source.
pub fn dizin_girdisi_olustur(
    proje: serde_json::Value,
    rol: Option<serde_json::Value>,
) -> Result<serde_json::Value, String> {
    let _ = (&proje, &rol);
    unimplemented!("port `dizin_girdisi_olustur` from core/drive.py")
}

/// Port of `dizin_girdisi_ekle` (`core/drive.py:592`).
pub fn dizin_girdisi_ekle(
    dizin: serde_json::Value,
    girdi: serde_json::Value,
) -> Result<serde_json::Value, String> {
    let _ = (&dizin, &girdi);
    unimplemented!("port `dizin_girdisi_ekle` from core/drive.py")
}

/// Port of `uyeler_dizini_olustur` (`core/drive.py:643`).
pub fn uyeler_dizini_olustur(uyeler: serde_json::Value) -> Result<serde_json::Value, String> {
    let _ = &uyeler;
    unimplemented!("port `uyeler_dizini_olustur` from core/drive.py")
}

/// Port of `uyeler_dizini_birlestir` (`core/drive.py:658`).
pub fn uyeler_dizini_birlestir(
    mevcut_govde: serde_json::Value,
    yeni_govde: serde_json::Value,
) -> Result<serde_json::Value, String> {
    let _ = (&mevcut_govde, &yeni_govde);
    unimplemented!("port `uyeler_dizini_birlestir` from core/drive.py")
}

fn py_truthy(v: &Value) -> bool {
    match v {
        Value::Null => false,
        Value::Bool(b) => *b,
        Value::Number(n) => n.as_f64().map(|x| x != 0.0).unwrap_or(true),
        Value::String(s) => !s.is_empty(),
        Value::Array(a) => !a.is_empty(),
        Value::Object(o) => !o.is_empty(),
    }
}

fn py_iter_or_empty(v: &Value) -> Result<Vec<Value>, String> {
    if !py_truthy(v) {
        return Ok(Vec::new());
    }
    match v {
        Value::Array(a) => Ok(a.clone()),
        Value::String(s) => Ok(s.chars().map(|c| Value::String(c.to_string())).collect()),
        Value::Object(o) => Ok(o.keys().map(|k| Value::String(k.clone())).collect()),
        Value::Bool(_) => Err("TypeError: 'bool' object is not iterable".to_string()),
        Value::Number(_) => Err("TypeError: 'int' object is not iterable".to_string()),
        Value::Null => Ok(Vec::new()),
    }
}

fn py_empty(v: &Value) -> bool {
    match v {
        Value::Null => true,
        Value::String(s) => s.is_empty(),
        Value::Array(a) => a.is_empty(),
        Value::Object(o) => o.is_empty(),
        _ => false,
    }
}

fn py_str(v: &Value) -> String {
    match v {
        Value::String(s) => s.clone(),
        Value::Null => "None".to_string(),
        Value::Bool(b) => {
            if *b {
                "True".to_string()
            } else {
                "False".to_string()
            }
        }
        Value::Number(n) => n.to_string(),
        Value::Array(_) | Value::Object(_) => v.to_string(),
    }
}

fn casefold(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for c in s.chars() {
        match c {
            'ß' | 'ẞ' => out.push_str("ss"),
            'ς' => out.push('σ'),
            'µ' => out.push('μ'),
            'İ' => out.push_str("i\u{307}"),
            _ => {
                for lc in c.to_lowercase() {
                    out.push(lc);
                }
            }
        }
    }
    out
}

fn canonical(v: &Value) -> String {
    match v {
        Value::Null => "z".to_string(),
        Value::Bool(b) => format!("b:{}", if *b { "1" } else { "0" }),
        Value::Number(n) => match n.as_f64() {
            Some(f) => {
                if f.is_nan() {
                    "n:nan".to_string()
                } else if f == 0.0 {
                    "n:0".to_string()
                } else {
                    format!("n:{}", f)
                }
            }
            None => format!("n:{}", n),
        },
        Value::String(s) => format!("s:{}", s),
        Value::Array(a) => {
            let mut out = String::from("a[");
            for item in a {
                let enc = canonical(item);
                out.push_str(&enc.len().to_string());
                out.push(':');
                out.push_str(&enc);
            }
            out.push(']');
            out
        }
        Value::Object(o) => {
            let mut keys: Vec<&String> = o.keys().collect();
            keys.sort();
            let mut out = String::from("o{");
            for k in keys {
                let enc_k = k.clone();
                let enc_v = canonical(&o[k]);
                out.push_str(&enc_k.len().to_string());
                out.push(':');
                out.push_str(&enc_k);
                out.push_str(&enc_v.len().to_string());
                out.push(':');
                out.push_str(&enc_v);
            }
            out.push('}');
            out
        }
    }
}

fn is_none_or_empty_str(v: &Value) -> bool {
    matches!(v, Value::Null) || matches!(v, Value::String(s) if s.is_empty())
}

fn f64_value(f: f64) -> Value {
    match Number::from_f64(f) {
        Some(n) => Value::Number(n),
        None => Value::Null,
    }
}

fn convert_float(v: &Value) -> Option<f64> {
    match v {
        Value::Bool(b) => Some(if *b { 1.0 } else { 0.0 }),
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse::<f64>().ok(),
        _ => None,
    }
}

fn file_add_entry(
    entry: &Value,
    merged: &mut HashMap<String, Value>,
    order: &mut Vec<(String, bool)>,
    index: &mut HashMap<String, usize>,
    deleted: &HashSet<String>,
) {
    let k_val = match file_entry_key(entry.clone()) {
        Ok(v) => v,
        Err(_) => Value::Null,
    };
    if k_val.is_null() {
        return;
    }
    let k = canonical(&k_val);
    if deleted.contains(&k) {
        return;
    }
    if !merged.contains_key(&k) {
        merged.insert(k.clone(), entry.clone());
        let pos = order.len();
        order.push((k.clone(), true));
        index.insert(k, pos);
    } else if let Some(target) = merged.get_mut(&k) {
        let entry_obj = match entry.as_object() {
            Some(o) => o,
            None => return,
        };
        if let Some(tobj) = target.as_object_mut() {
            for (fk, fv) in entry_obj.iter() {
                let need = match tobj.get(fk) {
                    None => true,
                    Some(cur) => is_none_or_empty_str(cur),
                };
                if need {
                    tobj.insert(fk.clone(), fv.clone());
                }
            }
        }
    }
}

fn todo_updated_at_f64(entry: &Value) -> f64 {
    let obj = match entry.as_object() {
        Some(o) => o,
        None => return 0.0,
    };
    match obj.get("updated_at") {
        None | Some(Value::Null) => 0.0,
        Some(v) => convert_float(v).unwrap_or(0.0),
    }
}

fn todo_take(
    entry: &Value,
    deleted: &HashSet<String>,
    merged: &mut HashMap<String, Value>,
    order: &mut Vec<String>,
    anon: &mut Vec<Value>,
) {
    let obj = match entry.as_object() {
        Some(o) => o,
        None => return,
    };
    let k = match obj.get("id") {
        None | Some(Value::Null) => None,
        Some(Value::String(s)) if s.is_empty() => None,
        Some(v) => Some(py_str(v)),
    };
    let k = match k {
        Some(k) => k,
        None => {
            anon.push(entry.clone());
            return;
        }
    };
    if deleted.contains(&k) {
        return;
    }
    match merged.get(&k) {
        None => {
            merged.insert(k.clone(), entry.clone());
            order.push(k);
        }
        Some(cur) => {
            if todo_updated_at_f64(entry) > todo_updated_at_f64(cur) {
                merged.insert(k, entry.clone());
            }
        }
    }
}

fn parse_ymd_timestamp(s: &str) -> Option<f64> {
    let bytes = s.as_bytes();
    if s.chars().count() != 10 || bytes.len() != 10 {
        return None;
    }
    if bytes[4] != b'-' || bytes[7] != b'-' {
        return None;
    }
    for &i in &[0usize, 1, 2, 3, 5, 6, 8, 9] {
        if !bytes[i].is_ascii_digit() {
            return None;
        }
    }
    let y: i64 = s[0..4].parse().ok()?;
    let mo: i64 = s[5..7].parse().ok()?;
    let d: i64 = s[8..10].parse().ok()?;
    if !(1..=9999).contains(&y) || !(1..=12).contains(&mo) {
        return None;
    }
    let leap = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0;
    let mdays = [
        31,
        if leap { 29 } else { 28 },
        31,
        30,
        31,
        30,
        31,
        31,
        30,
        31,
        30,
        31,
    ];
    if d < 1 || d > mdays[(mo - 1) as usize] {
        return None;
    }
    Some(days_from_civil(y, mo, d) as f64 * 86400.0)
}

fn days_from_civil(y: i64, m: i64, d: i64) -> i64 {
    let y = if m <= 2 { y - 1 } else { y };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400;
    let mp = if m > 2 { m - 3 } else { m + 9 };
    let doy = (153 * mp + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146097 + doe - 719468
}

fn procedure_updated_at_f64(entry: &Value) -> f64 {
    let obj = match entry.as_object() {
        Some(o) => o,
        None => return 0.0,
    };
    if let Some(v) = obj.get("updated_at") {
        if !v.is_null() {
            if let Some(f) = convert_float(v) {
                return f;
            }
        }
    }
    if let Some(Value::String(sg)) = obj.get("son_guncelleme") {
        if sg.chars().count() == 10 {
            if let Some(ts) = parse_ymd_timestamp(sg) {
                return ts;
            }
        }
    }
    0.0
}

fn proc_keys(v: &Value) -> (String, String) {
    let obj = match v.as_object() {
        Some(o) => o,
        None => return (String::new(), String::new()),
    };
    let id = match obj.get("id") {
        Some(x) if py_truthy(x) => py_str(x).trim().to_string(),
        _ => String::new(),
    };
    let ad_raw = match obj.get("ad") {
        Some(x) if py_truthy(x) => py_str(x).trim().to_string(),
        _ => String::new(),
    };
    let ad = if ad_raw.is_empty() {
        String::new()
    } else {
        casefold(&ad_raw)
    };
    (id, ad)
}

fn proc_is_deleted(e: &Value, deleted: &HashSet<String>) -> bool {
    let (id, ad) = proc_keys(e);
    let id_cf = casefold(&id);
    (!id_cf.is_empty() && deleted.contains(&id_cf)) || (!ad.is_empty() && deleted.contains(&ad))
}

fn proc_register(
    idx: usize,
    keys: &(String, String),
    id_map: &mut HashMap<String, BTreeSet<usize>>,
    ad_map: &mut HashMap<String, BTreeSet<usize>>,
) {
    if !keys.0.is_empty() {
        id_map.entry(keys.0.clone()).or_insert_with(BTreeSet::new).insert(idx);
    }
    if !keys.1.is_empty() {
        ad_map.entry(keys.1.clone()).or_insert_with(BTreeSet::new).insert(idx);
    }
}

fn proc_unregister(
    idx: usize,
    keys: &(String, String),
    id_map: &mut HashMap<String, BTreeSet<usize>>,
    ad_map: &mut HashMap<String, BTreeSet<usize>>,
) {
    if !keys.0.is_empty() {
        let drop = match id_map.get_mut(&keys.0) {
            Some(set) => {
                set.remove(&idx);
                set.is_empty()
            }
            None => false,
        };
        if drop {
            id_map.remove(&keys.0);
        }
    }
    if !keys.1.is_empty() {
        let drop = match ad_map.get_mut(&keys.1) {
            Some(set) => {
                set.remove(&idx);
                set.is_empty()
            }
            None => false,
        };
        if drop {
            ad_map.remove(&keys.1);
        }
    }
}

fn proc_take(
    entry: &Value,
    is_base: bool,
    deleted: &HashSet<String>,
    merged: &mut Vec<Value>,
    id_map: &mut HashMap<String, BTreeSet<usize>>,
    ad_map: &mut HashMap<String, BTreeSet<usize>>,
) {
    if entry.as_object().is_none() || proc_is_deleted(entry, deleted) {
        return;
    }
    let (eid, ead) = proc_keys(entry);
    let mut best: Option<usize> = None;
    if !eid.is_empty() {
        if let Some(set) = id_map.get(&eid) {
            if let Some(&i) = set.iter().next() {
                best = Some(i);
            }
        }
    }
    if !ead.is_empty() {
        if let Some(set) = ad_map.get(&ead) {
            if let Some(&i) = set.iter().next() {
                if best.map_or(true, |b| i < b) {
                    best = Some(i);
                }
            }
        }
    }

    match best {
        None => {
            let idx = merged.len();
            merged.push(entry.clone());
            let keys = proc_keys(&merged[idx]);
            proc_register(idx, &keys, id_map, ad_map);
        }
        Some(idx) => {
            let entry_ts = procedure_updated_at_f64(entry);
            let cur_ts = procedure_updated_at_f64(&merged[idx]);
            if !is_base && entry_ts > cur_ts && entry_ts > 0.0 {
                let old_keys = proc_keys(&merged[idx]);
                let cur = merged[idx].clone();
                let mut new_entry = entry.clone();
                if let (Some(new_obj), Some(cur_obj)) =
                    (new_entry.as_object_mut(), cur.as_object())
                {
                    for (k, v) in cur_obj.iter() {
                        let need = match new_obj.get(k) {
                            None => true,
                            Some(x) => py_empty(x),
                        };
                        if need {
                            new_obj.insert(k.clone(), v.clone());
                        }
                    }
                }
                merged[idx] = new_entry;
                let new_keys = proc_keys(&merged[idx]);
                proc_unregister(idx, &old_keys, id_map, ad_map);
                proc_register(idx, &new_keys, id_map, ad_map);
            } else {
                let old_keys = proc_keys(&merged[idx]);
                let entry_obj = match entry.as_object() {
                    Some(o) => o.clone(),
                    None => return,
                };
                if let Some(cur_obj) = merged[idx].as_object_mut() {
                    for (k, v) in entry_obj.iter() {
                        let need = match cur_obj.get(k) {
                            None => true,
                            Some(x) => py_empty(x),
                        };
                        if need {
                            cur_obj.insert(k.clone(), v.clone());
                        }
                    }
                }
                let new_keys = proc_keys(&merged[idx]);
                proc_unregister(idx, &old_keys, id_map, ad_map);
                proc_register(idx, &new_keys, id_map, ad_map);
            }
        }
    }
}

fn chain_array(obj: &Map<String, Value>, keys: &[&str]) -> Value {
    for k in keys {
        if let Some(v) = obj.get(*k) {
            if py_truthy(v) {
                return v.clone();
            }
        }
    }
    Value::Array(Vec::new())
}
