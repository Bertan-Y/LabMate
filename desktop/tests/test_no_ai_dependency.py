"""Faz 0 ve çekirdek deterministik modüllerde LLM/AI bağımlılığı yasağı bekçi testleri."""

from __future__ import annotations

import ast
import os
import pytest

PROJE_KOKU = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

HEDEF_MODULLER = [
    "core/event_log.py",
    "core/schema_version.py",
    "core/briefing.py",
    "core/gs1.py",
    "core/freezer_lineage.py",
    "core/cihaz_store.py",
    "core/doe_engine.py",
    "core/instrument_import.py",
    "core/assay_analysis.py",
    "core/live_figures.py",
    "core/review_response.py",
    "core/coauthor_credit.py",
    "core/vision_classic.py",
    "core/literature_map.py",
]

YASAKLI_MODULLER = (
    "core.ai",
    "llm_client",
    "openai",
    "anthropic",
    "google.generativeai",
    "httpx",
)


def _yasakli_mi(modul_adi: str) -> bool:
    """Modül adının yasaklı AI/LLM öneklerinden biriyle eşleşip eşleşmediğini döner."""
    for yasakli in YASAKLI_MODULLER:
        if modul_adi == yasakli or modul_adi.startswith(f"{yasakli}."):
            return True
    return False


def _yasakli_importlari_bul(dosya_yolu: str) -> list[str]:
    """Verilen Python dosyasını AST ile tarayıp yasaklı importları listeler."""
    with open(dosya_yolu, "r", encoding="utf-8") as fh:
        kaynak = fh.read()

    agac = ast.parse(kaynak, filename=dosya_yolu)
    bulunanlar: list[str] = []

    for dugum in ast.walk(agac):
        if isinstance(dugum, ast.Import):
            for alias in dugum.names:
                if _yasakli_mi(alias.name):
                    bulunanlar.append(f"satir {dugum.lineno}: import {alias.name}")
        elif isinstance(dugum, ast.ImportFrom):
            modul = dugum.module or ""
            if _yasakli_mi(modul):
                bulunanlar.append(f"satir {dugum.lineno}: from {modul} import ...")
                continue
            for alias in dugum.names:
                tam_ad = f"{modul}.{alias.name}" if modul else alias.name
                if _yasakli_mi(tam_ad):
                    bulunanlar.append(
                        f"satir {dugum.lineno}: from {modul} import {alias.name}"
                    )

    return bulunanlar


@pytest.mark.parametrize("goreli_yol", HEDEF_MODULLER)
def test_deterministik_modullerde_ai_importu_yok(goreli_yol: str) -> None:
    """Deterministik çekirdek modüllerde LLM/AI ve HTTP istemci importu olmamalıdır."""
    tam_yol = os.path.join(PROJE_KOKU, goreli_yol)
    if not os.path.exists(tam_yol):
        # İleride eklenecek modüller (ör. gs1.py, freezer_lineage.py) için bekçi hazır bekler
        return

    ihlaller = _yasakli_importlari_bul(tam_yol)
    assert not ihlaller, (
        f"{goreli_yol} içinde yasaklı AI/LLM importu tespit edildi: {ihlaller}"
    )


def test_mevcut_faz0_modulleri_mevcut_ve_tarandi() -> None:
    """En azından Faz 0 temel modüllerinin diskte mevcut olduğu doğrulanır."""
    zorunlu_faz0 = [
        "core/event_log.py",
        "core/schema_version.py",
        "core/briefing.py",
    ]
    for goreli_yol in zorunlu_faz0:
        tam_yol = os.path.join(PROJE_KOKU, goreli_yol)
        assert os.path.isfile(tam_yol), f"Zorunlu Faz 0 modülü bulunamadı: {goreli_yol}"
        assert _yasakli_importlari_bul(tam_yol) == []
