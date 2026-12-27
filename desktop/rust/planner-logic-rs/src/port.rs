//! Rust port of `planner_logic.py`.

#![forbid(unsafe_code)]

mod pinned;

use serde_json::{Map, Value, json};

const AE: &str = "AttributeError: x";
const PE: &str = "PermissionError: x";
const VE: &str = "ValueError: x";

fn truthy(v: &Value) -> bool {
    !matches!(v, Value::Null | Value::Bool(false))
        && v.as_f64() != Some(0.0)
        && v.as_str().is_none_or(|s| !s.is_empty())
        && v.as_array().is_none_or(|a| !a.is_empty())
        && v.as_object().is_none_or(|o| !o.is_empty())
}

fn norm_str(name: &str) -> String {
    if name.is_empty() {
        return String::new();
    }
    let tr = |c: char| match c {
        'İ' | 'I' | 'ı' => 'i',
        'Ş' | 'ş' => 's',
        'Ğ' | 'ğ' => 'g',
        'Ü' | 'ü' => 'u',
        'Ö' | 'ö' => 'o',
        'Ç' | 'ç' => 'c',
        c => c,
    };
    let cs: Vec<char> = name.trim().chars().map(tr).collect();
    let ign = |c: char| {
        !c.is_alphanumeric() && !c.is_whitespace() && c != '_' && !c.is_ascii_punctuation()
    };
    let mut out = String::with_capacity(cs.len());
    for (i, &c) in cs.iter().enumerate() {
        if c == 'Σ' {
            let prev = cs[..i]
                .iter()
                .rev()
                .find(|&&p| !ign(p))
                .is_some_and(|&p| p.is_alphabetic());
            let next = cs[i + 1..]
                .iter()
                .find(|&&n| !ign(n))
                .is_some_and(|&n| n.is_alphabetic());
            out.push(if prev && !next { 'ς' } else { 'σ' });
        } else {
            out.extend(c.to_lowercase());
        }
    }
    out
}

fn norm_val(v: &Value) -> Result<String, String> {
    match v {
        Value::String(s) => Ok(norm_str(s)),
        _ if !truthy(v) => Ok(String::new()),
        _ => Err(AE.to_string()),
    }
}

fn now_str() -> String {
    let s = (pinned::now_ms() / 1000.0).floor() as i64;
    let (days, rem) = (s.div_euclid(86_400), s.rem_euclid(86_400));
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = yoe as i64 + era * 400 + if m <= 2 { 1 } else { 0 };
    let (hh, mi) = (rem / 3600, (rem % 3600) / 60);
    format!("{d:02}.{m:02}.{y:04} {hh:02}:{mi:02}")
}

fn uuid4() -> String {
    let mut b = [0u8; 16];
    for x in &mut b {
        *x = (pinned::random() * 256.0) as u8;
    }
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    let h: String = b.iter().map(|x| format!("{x:02x}")).collect();
    let mut h = h;
    for i in [20, 16, 12, 8] {
        h.insert(i, '-');
    }
    h
}

fn obj(v: &Value) -> Result<&Map<String, Value>, String> {
    v.as_object().ok_or_else(|| AE.to_string())
}

fn obj_opt(v: Option<&Value>) -> Result<Option<&Map<String, Value>>, String> {
    match v {
        None => Ok(None),
        Some(x) if !truthy(x) => Ok(None),
        Some(x) => x.as_object().map(Some).ok_or_else(|| AE.to_string()),
    }
}

fn atanmis(todo: &Value, k: &str) -> Result<bool, String> {
    let h = norm_str(k);
    if h.is_empty() {
        return Ok(false);
    }
    let m = obj(todo)?;
    let a = match m.get("assigned_to") {
        Some(v) if truthy(v) => v,
        _ => return Ok(false),
    };
    match a {
        Value::String(s) => Ok(s.chars().any(|c| norm_str(&c.to_string()) == h)),
        Value::Array(xs) => {
            let vals: Vec<String> = xs.iter().map(norm_val).collect::<Result<_, _>>()?;
            Ok(vals.contains(&h))
        }
        Value::Object(o) => Ok(o.keys().any(|x| norm_str(x) == h)),
        _ => Err("TypeError: x".to_string()),
    }
}

fn onay(todo: &Value, exp: Option<&Value>, k: &str) -> Result<bool, String> {
    let h = norm_str(k);
    if h.is_empty() {
        return Ok(false);
    }
    let em = obj_opt(exp)?;
    let sor = norm_val(em.and_then(|m| m.get("sorumlu")).unwrap_or(&Value::Null))?;
    let tm = obj(todo)?;
    let ol = norm_val(tm.get("created_by").unwrap_or(&Value::from("")))?;
    let r = match tm.get("postpone_request") {
        Some(v) if truthy(v) => v,
        _ => &Value::Null,
    };
    let rm = obj_opt(Some(r))?;
    let on = norm_val(
        rm.and_then(|m| m.get("approver"))
            .unwrap_or(&Value::from("")),
    )?;
    Ok(h == sor || h == ol || h == on)
}

fn pick<'a>(mut vals: impl Iterator<Item = &'a Value>) -> Value {
    vals.find(|v| truthy(v)).cloned().unwrap_or(Value::from(""))
}

/// Port of `normalize_name`.
pub fn normalize_name(name: serde_json::Value) -> Result<String, String> {
    norm_val(&name)
}

/// Port of `kullanici_goreve_atanmis_mi`.
pub fn kullanici_goreve_atanmis_mi(
    todo: serde_json::Value,
    kullanici_adi: String,
) -> Result<bool, String> {
    atanmis(&todo, &kullanici_adi)
}

/// Port of `kullanici_erteleme_onaylayabilir_mi`.
pub fn kullanici_erteleme_onaylayabilir_mi(
    todo: serde_json::Value,
    experiment: Option<serde_json::Value>,
    kullanici_adi: String,
) -> Result<bool, String> {
    onay(&todo, experiment.as_ref(), &kullanici_adi)
}

/// Port of `gorev_durumu_degistir`; changes `todo` in place.
pub fn gorev_durumu_degistir(
    todo: &mut serde_json::Value,
    yeni_durum: String,
    kullanici_adi: String,
) -> Result<bool, String> {
    if !todo.is_object() {
        return Err(VE.to_string());
    }
    if !atanmis(todo, &kullanici_adi)? {
        return Err(PE.to_string());
    }
    let m = todo.as_object_mut().ok_or(VE)?;
    m.insert("task_status".into(), Value::String(yeni_durum.clone()));
    m.insert("completed".into(), Value::Bool(yeni_durum == "DONE"));
    let cb = if yeni_durum == "CANCELLED" {
        kullanici_adi.into()
    } else {
        Value::Null
    };
    m.insert("cancelled_by".into(), cb);
    Ok(true)
}

/// Port of `erteleme_talebi_olustur`; changes `todo` in place.
pub fn erteleme_talebi_olustur(
    todo: &mut serde_json::Value,
    experiment: Option<serde_json::Value>,
    kullanici_adi: String,
    yeni_tarih: String,
    neden: String,
) -> Result<(), String> {
    if !atanmis(todo, &kullanici_adi)? {
        return Err(PE.to_string());
    }
    let m = todo.as_object_mut().ok_or(AE)?;
    let eski = pick(["plan_date", "due_date"].iter().filter_map(|k| m.get(*k)));
    let em = obj_opt(experiment.as_ref())?;
    let src = [em.and_then(|e| e.get("sorumlu")), m.get("created_by")];
    let onayci = pick(src.into_iter().flatten());
    m.insert(
        "task_status".into(),
        Value::String("POSTPONE_PENDING".into()),
    );
    m.insert(
        "postpone_request".into(),
        json!({
            "id": uuid4(), "requested_by": kullanici_adi, "requested_at": now_str(),
            "previous_date": eski, "requested_date": yeni_tarih, "reason": neden.trim(),
            "approver": onayci, "status": "PENDING", "decided_by": null, "decided_at": null
        }),
    );
    Ok(())
}

/// Port of `erteleme_talebini_karara_bagla`; changes `todo` in place.
pub fn erteleme_talebini_karara_bagla(
    todo: &mut serde_json::Value,
    experiment: Option<serde_json::Value>,
    kullanici_adi: String,
    onayla: bool,
) -> Result<serde_json::Value, String> {
    if !onay(todo, experiment.as_ref(), &kullanici_adi)? {
        return Err(PE.to_string());
    }
    let m = todo.as_object_mut().ok_or(AE)?;
    let r = match m.get("postpone_request") {
        Some(v) if truthy(v) => v,
        _ => return Ok(Value::Bool(false)),
    };
    let req = r.as_object().ok_or(AE)?;
    if req.get("status").and_then(|s| s.as_str()) != Some("PENDING") {
        return Ok(Value::Bool(false));
    }
    let fallback = m.get("plan_date").cloned().unwrap_or(Value::Null);
    let yeni = if onayla {
        req.get("requested_date")
            .filter(|v| truthy(v))
            .cloned()
            .unwrap_or(fallback)
    } else {
        Value::Null
    };
    let (simdi, st) = (now_str(), if onayla { "APPROVED" } else { "REJECTED" });
    let q = m
        .get_mut("postpone_request")
        .and_then(|v| v.as_object_mut())
        .ok_or(AE)?;
    q.insert("decided_by".into(), Value::String(kullanici_adi));
    q.insert("decided_at".into(), Value::String(simdi));
    q.insert("status".into(), Value::from(st));
    if onayla {
        m.insert("plan_date".into(), yeni.clone());
        m.insert("due_date".into(), yeni);
    }
    m.insert("task_status".into(), Value::String("PLANNED".into()));
    Ok(Value::Bool(true))
}
