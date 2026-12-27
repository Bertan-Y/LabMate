# -*- coding: utf-8 -*-
# search_matcher.py — LabMate Esnek Arama Eşleştirici
# Tüm arama kutularında (Envanter, Prosedürler, Deneyler, Notlar, Görevler)
# büyük/küçük harf, Türkçe karakter ve kelime sırası bağımsız arama mantığı:
# - normalize_search_text()
# - esnek_eslesir_mi()
#
# Gelistirici: Bertan Yurteri

import unicodedata

_TR_CHAR_MAP = str.maketrans({
    "İ": "i", "I": "i", "ı": "i",
    "Ş": "s", "ş": "s",
    "Ğ": "g", "ğ": "g",
    "Ü": "u", "ü": "u",
    "Ö": "o", "ö": "o",
    "Ç": "c", "ç": "c",
    "µ": "u", "μ": "u",
})


def normalize_search_text(text: str) -> str:
    """Metni arama karşılaştırması için normalize eder.

    Türkçe karakter dönüşümü → küçük harf → NFD ayrıştırma →
    diakritik (Mn) işaretlerinin silinmesi → fazla boşlukların kırpılması.
    """
    if not text:
        return ""
    mapped = text.translate(_TR_CHAR_MAP).lower()
    decomposed = unicodedata.normalize("NFD", mapped)
    stripped = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    return " ".join(stripped.split())


def esnek_eslesir_mi(sorgu: str, *alanlar: str | None) -> bool:
    """
    Sorgudaki tüm kelimeler (sıradan bağımsız olarak) hedef alanların
    birleşiminde geçiyorsa True döner.
    Örn: esnek_eslesir_mi("coli esch", "Escherichia coli DH5α") -> True
    """
    norm_sorgu = normalize_search_text(sorgu)
    if not norm_sorgu:
        return True
    birlesik = " ".join(normalize_search_text(a or "") for a in alanlar if a)
    if not birlesik:
        return False
    kelimeler = norm_sorgu.split(" ")
    return all(k in birlesik for k in kelimeler)
# >>> rust-anything: search-matcher-rs is on. `rust-anything disable ./rust/search-matcher-rs` removes this block.
# While this block is here, callers get the Rust port: edits to the functions it lists have no effect until the port changes too. `rust-anything map --check` tells when the original changed.
def _rust_anything_search_matcher_rs():
    import importlib, os, sys
    mode = os.environ.get("RUST_ANYTHING_MODE")
    if mode == "old" or os.environ.get("RUST_ANYTHING_UNIT_SEARCH_MATCHER") == "original":
        return
    at = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "./rust/search-matcher-rs/python"))
    sys.path.insert(0, at)
    try:
        native = importlib.import_module("search_matcher_rs")
        missing = [name for name in ["normalize_search_text"] if not callable(getattr(native, name, None))]
        if missing:
            raise ImportError("the Rust module does not provide " + ", ".join(missing))
    except ImportError:
        if mode == "new":
            raise
        return
    finally:
        sys.path.remove(at)
    globals().update({name: getattr(native, name) for name in ["normalize_search_text"]})


_rust_anything_search_matcher_rs()
del _rust_anything_search_matcher_rs
# <<< rust-anything: search-matcher-rs
