# -*- coding: utf-8 -*-
"""qr_procedure_share — labmate:// prosedür QR encode/decode.

Kurallar:
  - encode: GZIP + Base64URL; padding '=' rstrip edilir, URI prefix sabit.
  - decode: boş/bozuk/yanlış netloc/gzip olmayan girdi → None (try/except).
  - durationSeconds ↔ duration_seconds: encode tek yazar, decode ikisini de döndürür.
  - decode padding tamamlar; encode çıktısında '=' bulunmaz.
"""
import base64
import gzip
import json

from qr_procedure_share import (
    SCHEME_PREFIX,
    decode_procedure_qr_uri,
    encode_procedure_qr_uri,
)


def _sahte_prosedur(**ek):
    prosedur = {
        "ad": "PCR Protokolü",
        "adimlar": "1. Hazırlık\n2. Amplifikasyon",
        "malzemeler": [
            {
                "ad": "Taq Polimeraz",
                "miktar": "0.25",
                "derisim_birimi": "µL",
                "hazirlama_hacmi_ml": 25.0,
                "mol_agirligi": None,
            },
            {
                "ad": "Tris",
                "miktar": "0.6057",
                "derisim_birimi": "g",
                "hazirlama_hacmi_ml": 100.0,
                "mol_agirligi": 121.14,
            },
        ],
        "protocol_steps": [
            {
                "stepOrder": 1,
                "type": "ACTION",
                "action": "İlk denatürasyon",
                "durationSeconds": 300,
                "temperature": 95.0,
                "notes": "Tüp kapağı kapalı",
            },
            {
                "stepOrder": 2,
                "type": "ACTION",
                "action": "Tavlama",
                "durationSeconds": 45,
                "temperature": 55.0,
                "notes": None,
            },
        ],
    }
    prosedur.update(ek)
    return prosedur


# ═══════════════════════════════════════════════════════════════════════════
# Encode → Decode roundtrip
# ═══════════════════════════════════════════════════════════════════════════
def test_roundtrip_ad_adimlar_malzemeler_adimlar_tam_korunur():
    prosedur = _sahte_prosedur()

    geri = decode_procedure_qr_uri(encode_procedure_qr_uri(prosedur))

    assert geri is not None
    assert geri["ad"] == "PCR Protokolü"
    assert geri["adimlar"] == "1. Hazırlık\n2. Amplifikasyon"
    assert geri["malzemeler"] == prosedur["malzemeler"]
    assert len(geri["protocol_steps"]) == 2
    for kaynak, geri_adim in zip(prosedur["protocol_steps"], geri["protocol_steps"]):
        assert geri_adim["stepOrder"] == kaynak["stepOrder"]
        assert geri_adim["type"] == kaynak["type"]
        assert geri_adim["action"] == kaynak["action"]
        assert geri_adim["durationSeconds"] == kaynak["durationSeconds"]
        assert geri_adim["temperature"] == kaynak["temperature"]
        assert geri_adim["notes"] == kaynak["notes"]


def test_roundtrip_bos_adimlar_ve_malzeme_yok():
    geri = decode_procedure_qr_uri(encode_procedure_qr_uri({"ad": "Boş"}))

    assert geri["ad"] == "Boş"
    assert geri["adimlar"] == ""
    assert geri["malzemeler"] == []
    assert geri["protocol_steps"] == []


# ═══════════════════════════════════════════════════════════════════════════
# durationSeconds ↔ duration_seconds çift anahtar uyumu
# ═══════════════════════════════════════════════════════════════════════════
def test_masaustu_duration_seconds_mobil_anahtarina_cevrilir():
    # Masaüstü şeması duration_seconds kullanır; encode mobil uyumlu yazar
    masaustu = _sahte_prosedur(protocol_steps=[
        {"stepOrder": 1, "type": "ACTION", "action": "Bekleme", "duration_seconds": 120},
    ])

    uri = encode_procedure_qr_uri(masaustu)
    geri = decode_procedure_qr_uri(uri)

    # URI payload'ı mobil anahtarını (durationSeconds) taşır
    b64 = uri.split("d=", 1)[1]
    payload = json.loads(gzip.decompress(base64.urlsafe_b64decode(
        b64 + "=" * ((-len(b64)) % 4))).decode("utf-8"))
    assert payload["protocol_steps"][0]["durationSeconds"] == 120
    assert "duration_seconds" not in payload["protocol_steps"][0]

    # Decode ederken HER İKİ anahtar da döner (masaüstü şemasına taşınabilir)
    adim = geri["protocol_steps"][0]
    assert adim["durationSeconds"] == 120
    assert adim["duration_seconds"] == 120


def test_decode_hem_duration_seconds_kaynagini_kabul_eder():
    # Mobil kaynakta durationSeconds varsa decode duration_seconds da üretir
    mobil = _sahte_prosedur(protocol_steps=[
        {"stepOrder": 1, "type": "ACTION", "action": "Bekleme", "durationSeconds": 60},
    ])

    adim = decode_procedure_qr_uri(encode_procedure_qr_uri(mobil))["protocol_steps"][0]

    assert adim["durationSeconds"] == 60
    assert adim["duration_seconds"] == 60


# ═══════════════════════════════════════════════════════════════════════════
# URI prefix + padding
# ═══════════════════════════════════════════════════════════════════════════
def test_uri_prefix_kontrolu():
    uri = encode_procedure_qr_uri(_sahte_prosedur())

    assert SCHEME_PREFIX == "labmate://procedure-import?v=1&d="
    assert uri.startswith(SCHEME_PREFIX)


def test_encode_padding_isareti_istemez():
    uri = encode_procedure_qr_uri(_sahte_prosedur())
    b64_kismi = uri.split("d=", 1)[1]

    # URI sorgu stringi '=' içerir (?v=1&d=); rstrip'lanan kısım base64'tür
    assert "=" not in b64_kismi
    assert uri.startswith(SCHEME_PREFIX)


def test_decode_padding_tamamlama():
    # Encode '=' rstrip eder; decode eksik padding'i tamamlayıp çözer
    uri = encode_procedure_qr_uri(_sahte_prosedur())
    b64_kismi = uri.split("d=", 1)[1]
    assert "=" not in b64_kismi

    # Ham (prefix'siz) base64 verisi de padding tamamlanarak çözülür
    geri_ham = decode_procedure_qr_uri(b64_kismi)
    assert geri_ham is not None
    assert geri_ham["ad"] == "PCR Protokolü"


# ═══════════════════════════════════════════════════════════════════════════
# Decode hata durumları → None
# ═══════════════════════════════════════════════════════════════════════════
def test_decode_bos_string_none():
    assert decode_procedure_qr_uri("") is None
    assert decode_procedure_qr_uri("labmate://procedure-import?v=1&d=") is None


def test_decode_bozuk_base64_none():
    assert decode_procedure_qr_uri(
        "labmate://procedure-import?v=1&d=!!!bozuk!!!"
    ) is None


def test_decode_yanlis_netloc_none():
    assert decode_procedure_qr_uri("labmate://wrong?d=abc123") is None
    assert decode_procedure_qr_uri("labmate://procedure-importx?d=abc123") is None


def test_decode_gzip_olmayan_veri_none():
    ham = base64.urlsafe_b64encode(b"bu gzip degil").decode("ascii").rstrip("=")
    assert decode_procedure_qr_uri(ham) is None
    assert decode_procedure_qr_uri(f"{SCHEME_PREFIX}{ham}") is None
