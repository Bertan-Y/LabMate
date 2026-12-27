//! The Rust port of `search_matcher.py`.
//!
//! Replace each `unimplemented!` with the port of the source function. Return `Err` where
//! the source throws or raises: the caller gets an error there too. After changing a
//! signature, run `rust-anything refresh` to regenerate the bindings. `rust-anything diff` checks
//! behavior against what the source recorded.

#![forbid(unsafe_code)]

use unicode_general_category::{GeneralCategory, get_general_category};
use unicode_normalization::UnicodeNormalization;

#[inline]
fn map_tr_char(ch: char) -> char {
    match ch {
        'İ' | 'I' | 'ı' => 'i',
        'Ş' | 'ş' => 's',
        'Ğ' | 'ğ' => 'g',
        'Ü' | 'ü' => 'u',
        'Ö' | 'ö' => 'o',
        'Ç' | 'ç' => 'c',
        'µ' | 'μ' => 'u',
        other => other,
    }
}

/// Port of `normalize_search_text` (`search_matcher.py:23`).
///
/// Mirrors Python:
/// `mapped = text.translate(_TR_CHAR_MAP).lower()`
/// `decomposed = unicodedata.normalize("NFD", mapped)`
/// `stripped = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")`
/// `return " ".join(stripped.split())`
pub fn normalize_search_text(text: Option<String>) -> Result<String, String> {
    let Some(text) = text else {
        return Ok(String::new());
    };
    if text.is_empty() {
        return Ok(String::new());
    }

    // Fast path for plain ASCII (avoid extra allocations)
    if text.is_ascii() {
        let mut out = String::with_capacity(text.len());
        let mut in_ws = true;
        for b in text.bytes() {
            if matches!(
                b,
                b' ' | b'\t' | b'\n' | b'\x0b' | b'\x0c' | b'\r' | b'\x1c'..=b'\x1f'
            ) {
                in_ws = true;
            } else {
                if !out.is_empty() && in_ws {
                    out.push(' ');
                }
                in_ws = false;
                out.push(b.to_ascii_lowercase() as char);
            }
        }
        return Ok(out);
    }

    // Full Unicode path: TR map -> Unicode string lowercase (handles Final_Sigma) -> NFD -> filter Mn -> whitespace collapse
    let mut tr_mapped = String::with_capacity(text.len());
    for ch in text.chars() {
        tr_mapped.push(map_tr_char(ch));
    }
    let mapped = tr_mapped.to_lowercase();

    let mut stripped = String::with_capacity(mapped.len());
    for ch in mapped.nfd() {
        if get_general_category(ch) != GeneralCategory::NonspacingMark {
            stripped.push(ch);
        }
    }

    let mut out = String::with_capacity(stripped.len());
    for word in stripped.split_whitespace() {
        if !out.is_empty() {
            out.push(' ');
        }
        out.push_str(word);
    }
    Ok(out)
}
