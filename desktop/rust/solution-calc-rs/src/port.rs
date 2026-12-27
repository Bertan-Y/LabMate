//! The Rust port of `solution_calc.py`.
//!
//! Replace each `unimplemented!` with the port of the source function. Return `Err` where
//! the source throws or raises: the caller gets an error there too. After changing a
//! signature, run `rust-anything refresh` to regenerate the bindings. `rust-anything diff` checks
//! behavior against what the source recorded.

#![forbid(unsafe_code)]

use serde_json::json;

fn py_g(x: f64) -> String {
    if x == 0.0 {
        return if x.is_sign_negative() {
            "-0".to_string()
        } else {
            "0".to_string()
        };
    }
    let neg = x.is_sign_negative();
    let sign = if neg { "-" } else { "" };
    let a = x.abs();
    let s = format!("{:.5e}", a);
    let (mant, exp_str) = match s.split_once('e') {
        Some(v) => v,
        None => return s,
    };
    let exp: i32 = exp_str.parse().unwrap_or(0);
    let digits: String = mant.chars().filter(|c| *c != '.').collect();
    if !(-4..6).contains(&exp) {
        let trimmed = mant.trim_end_matches('0').trim_end_matches('.');
        let esign = if exp < 0 { '-' } else { '+' };
        format!("{}{}e{}{:02}", sign, trimmed, esign, exp.abs())
    } else if exp >= 0 {
        let int_len = (exp + 1) as usize;
        let (int_part, frac_part) = if int_len >= digits.len() {
            let mut v = digits.clone();
            while v.len() < int_len {
                v.push('0');
            }
            (v, String::new())
        } else {
            (digits[..int_len].to_string(), digits[int_len..].to_string())
        };
        let frac = frac_part.trim_end_matches('0');
        if frac.is_empty() {
            format!("{}{}", sign, int_part)
        } else {
            format!("{}{}.{}", sign, int_part, frac)
        }
    } else {
        let zeros = "0".repeat((-exp - 1) as usize);
        let frac = format!("{}{}", zeros, digits);
        let frac = frac.trim_end_matches('0');
        format!("{}{}0.{}", sign, "", frac)
    }
}

fn py_round(x: f64, digits: usize) -> f64 {
    if !x.is_finite() {
        return x;
    }
    let s = format!("{:.*}", digits, x);
    s.parse::<f64>().unwrap_or(x)
}

/// Port of `cozelti_hazirlama_hesapla` (`solution_calc.py:15`).
///
/// `mol_agirligi` defaults to `None` in the source.
pub fn cozelti_hazirlama_hesapla(
    deger: f64,
    birim: String,
    hacim_ml: f64,
    mol_agirligi: Option<f64>,
) -> Result<serde_json::Value, String> {
    let val_deger = deger;
    let val_hacim = hacim_ml;

    if !(val_deger.is_finite() && val_hacim.is_finite()) {
        return Err("Derişim ve hacim sonlu sayılar olmalıdır.".to_string());
    }

    if val_deger <= 0.0 || val_hacim <= 0.0 {
        return Err("Derişim ve hacim 0'dan büyük olmalıdır.".to_string());
    }

    let val_mw: Option<f64> = match mol_agirligi {
        Some(v) => {
            if !v.is_finite() {
                return Err("Molekül ağırlığı sonlu bir sayı olmalıdır.".to_string());
            }
            Some(v)
        }
        None => None,
    };

    let overflow_err = || "Hesaplama sayısal taşma hatası (Overflow) oluşturdu.".to_string();

    let hacim_l = val_hacim / 1000.0;
    let b = birim.trim();

    match b {
        "M" | "mM" | "µM" | "uM" => {
            let mw = match val_mw {
                Some(v) if v > 0.0 => v,
                _ => {
                    return Err(
                        "Molarite hesabı için Molekül Ağırlığı (g/mol) gereklidir.".to_string()
                    );
                }
            };
            let carpan = if b == "M" {
                1.0
            } else if b == "mM" {
                1e-3
            } else {
                1e-6
            };
            let molar = val_deger * carpan;
            let gram = molar * hacim_l * mw;
            if !gram.is_finite() {
                return Err(overflow_err());
            }
            if gram < 0.01 {
                let mg = py_round(gram * 1000.0, 3);
                if !mg.is_finite() {
                    return Err(overflow_err());
                }
                let ozet = format!(
                    "{} {} ({} mL için {} mg tart)",
                    py_g(val_deger),
                    b,
                    py_g(val_hacim),
                    py_g(mg)
                );
                Ok(json!({"miktar": mg, "sonuc_birimi": "mg", "ozet": ozet}))
            } else {
                let g_round = py_round(gram, 4);
                if !g_round.is_finite() {
                    return Err(overflow_err());
                }
                let ozet = format!(
                    "{} {} ({} mL için {} g tart)",
                    py_g(val_deger),
                    b,
                    py_g(val_hacim),
                    py_g(g_round)
                );
                Ok(json!({"miktar": g_round, "sonuc_birimi": "g", "ozet": ozet}))
            }
        }
        "%w/v" => {
            let gram = (val_deger / 100.0) * val_hacim;
            if !gram.is_finite() {
                return Err(overflow_err());
            }
            let g_round = py_round(gram, 4);
            let ozet = format!(
                "%{} w/v ({} mL için {} g tart)",
                py_g(val_deger),
                py_g(val_hacim),
                py_g(g_round)
            );
            Ok(json!({"miktar": g_round, "sonuc_birimi": "g", "ozet": ozet}))
        }
        "%v/v" => {
            let ml = (val_deger / 100.0) * val_hacim;
            if !ml.is_finite() {
                return Err(overflow_err());
            }
            if ml < 1.0 {
                let ul = py_round(ml * 1000.0, 2);
                if !ul.is_finite() {
                    return Err(overflow_err());
                }
                let ozet = format!(
                    "%{} v/v ({} mL için {} µL al)",
                    py_g(val_deger),
                    py_g(val_hacim),
                    py_g(ul)
                );
                Ok(json!({"miktar": ul, "sonuc_birimi": "µL", "ozet": ozet}))
            } else {
                let ml_round = py_round(ml, 3);
                if !ml_round.is_finite() {
                    return Err(overflow_err());
                }
                let ozet = format!(
                    "%{} v/v ({} mL için {} mL al)",
                    py_g(val_deger),
                    py_g(val_hacim),
                    py_g(ml_round)
                );
                Ok(json!({"miktar": ml_round, "sonuc_birimi": "mL", "ozet": ozet}))
            }
        }
        _ => Err(format!("Desteklenmeyen birim: {}", birim)),
    }
}
