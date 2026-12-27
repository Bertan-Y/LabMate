# -*- coding: utf-8 -*-
# qr_procedure_share.py — LabMate Prosedür QR Paylaşımı
# Mobil ve masaüstü sürümleri web sunucusuna ihtiyaç duymadan
# labmate://procedure-import?v=1&d=<base64url_gzip_json> şeması ile
# prosedür alışverişi yapar:
# - encode_procedure_qr_uri()
# - decode_procedure_qr_uri()
#
# Süre alanı uyumu: masaüstü protokol adımında alan adı 'duration_seconds'
# olabilir (backend_web.py), mobil uyumu için encode ederken iki anahtar da
# okunur ve 'durationSeconds' yazılır; decode ederken her iki anahtar da
# döndürülür (masaüstü şemasına taşımak için 'duration_seconds' da eklenir).
#
# Gelistirici: Bertan Yurteri

import base64
import gzip
import io
import json
from urllib.parse import urlparse, parse_qs

SCHEME_PREFIX = "labmate://procedure-import?v=1&d="
MAX_DECOMPRESSED_BYTES = 1_048_576


def encode_procedure_qr_uri(procedure: dict) -> str:
    """
    Prosedür sözlüğünü GZIP + Base64URL ile sıkıştırıp labmate:// URI'sine çevirir.
    """
    if not isinstance(procedure, dict):
        raise ValueError("Geçersiz prosedür verisi")
    payload = {
        "v": 1,
        "ad": procedure.get("ad", "Prosedür"),
        "adimlar": procedure.get("adimlar", ""),
        "malzemeler": [
            {
                "ad": m.get("ad", ""),
                "miktar": m.get("miktar", ""),
                "derisim_birimi": m.get("derisim_birimi"),
                "hazirlama_hacmi_ml": m.get("hazirlama_hacmi_ml"),
                "mol_agirligi": m.get("mol_agirligi"),
            }
            for m in (procedure.get("malzemeler") or [])
        ],
        "protocol_steps": [
            {
                "stepOrder": s.get("stepOrder", idx + 1),
                "type": s.get("type", "ACTION"),
                "action": s.get("action", ""),
                # Masaüstü 'duration_seconds', mobil 'durationSeconds' kullanır;
                # payload her zaman mobil uyumlu 'durationSeconds' yazar.
                "durationSeconds": s.get("durationSeconds", s.get("duration_seconds")),
                "temperature": s.get("temperature"),
                "notes": s.get("notes"),
            }
            for idx, s in enumerate(procedure.get("protocol_steps") or [])
        ],
    }
    raw_bytes = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    compressed = gzip.compress(raw_bytes, mtime=0)
    b64_url = base64.urlsafe_b64encode(compressed).decode("ascii").rstrip("=")
    return f"{SCHEME_PREFIX}{b64_url}"


def decode_procedure_qr_uri(uri_or_data: str) -> dict | None:
    """
    labmate://procedure-import?v=1&d=... URI'sini çözüp Python prosedür dict'i döndürür.

    Her protokol adımında hem 'durationSeconds' hem 'duration_seconds' anahtarı
    bulunur; böylece mobil kaynaklı veri masaüstü şemasına doğrudan taşınabilir.
    Geçersiz/boş girdide None döner.
    """
    if not uri_or_data or not isinstance(uri_or_data, str):
        return None
    text = uri_or_data.strip()
    if text.startswith("labmate://"):
        parsed = urlparse(text)
        if parsed.netloc != "procedure-import":
            return None
        qs = parse_qs(parsed.query)
        b64_part = (qs.get("d") or [None])[0]
    else:
        b64_part = text

    if not b64_part:
        return None

    # Base64 padding tamamla
    padding = (-len(b64_part)) % 4
    b64_padded = b64_part + ("=" * padding)
    try:
        compressed = base64.urlsafe_b64decode(b64_padded)
        with gzip.GzipFile(fileobj=io.BytesIO(compressed)) as gz:
            decompressed = gz.read(MAX_DECOMPRESSED_BYTES + 1)
        if len(decompressed) > MAX_DECOMPRESSED_BYTES:
            return None
        raw_json = decompressed.decode("utf-8")
        data = json.loads(raw_json)
    except Exception:
        return None
    if not isinstance(data, dict):
        return None

    adimlar = []
    for s in (data.get("protocol_steps") or []):
        if not isinstance(s, dict):
            continue
        sure = s.get("durationSeconds", s.get("duration_seconds"))
        adim = dict(s)
        adim["durationSeconds"] = sure
        adim["duration_seconds"] = sure
        adimlar.append(adim)

    return {
        "ad": data.get("ad", "İçe Aktarılan Prosedür"),
        "adimlar": data.get("adimlar", ""),
        "malzemeler": data.get("malzemeler", []),
        "protocol_steps": adimlar,
    }
# >>> rust-anything: qr-procedure-share-rs is on. `rust-anything disable ./rust/qr-procedure-share-rs` removes this block.
# While this block is here, callers get the Rust port: edits to the functions it lists have no effect until the port changes too. `rust-anything map --check` tells when the original changed.
def _rust_anything_qr_procedure_share_rs():
    import importlib, os, sys
    mode = os.environ.get("RUST_ANYTHING_MODE")
    if mode == "old" or os.environ.get("RUST_ANYTHING_UNIT_QR_PROCEDURE_SHARE") == "original":
        return
    at = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "./rust/qr-procedure-share-rs/python"))
    sys.path.insert(0, at)
    try:
        native = importlib.import_module("qr_procedure_share_rs")
        missing = [name for name in ["encode_procedure_qr_uri", "decode_procedure_qr_uri"] if not callable(getattr(native, name, None))]
        if missing:
            raise ImportError("the Rust module does not provide " + ", ".join(missing))
    except ImportError:
        if mode == "new":
            raise
        return
    finally:
        sys.path.remove(at)
    globals().update({name: getattr(native, name) for name in ["encode_procedure_qr_uri", "decode_procedure_qr_uri"]})


_rust_anything_qr_procedure_share_rs()
del _rust_anything_qr_procedure_share_rs
# <<< rust-anything: qr-procedure-share-rs
