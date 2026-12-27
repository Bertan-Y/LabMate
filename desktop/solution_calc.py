# -*- coding: utf-8 -*-
# solution_calc.py — LabMate Çözelti Hazırlama Hesaplayıcısı
# Prosedür malzemeleri için molarite / yüzde derişimden tartım miktarı üretir:
# - cozelti_hazirlama_hesapla()
#
# Desteklenen birimler: 'M' | 'mM' | 'µM' | 'uM' | '%w/v' | '%v/v'
# Dönen değer: {'miktar': float, 'sonuc_birimi': 'g'|'mg'|'mL'|'µL', 'ozet': str}
#
# Gelistirici: Bertan Yurteri


import math


def cozelti_hazirlama_hesapla(
    deger: float,
    birim: str,
    hacim_ml: float,
    mol_agirligi: float | None = None
) -> dict:
    """
    birim: 'M' | 'mM' | 'µM' | 'uM' | '%w/v' | '%v/v'
    Döndürür: {'miktar': float, 'sonuc_birimi': 'g'|'mg'|'mL'|'µL', 'ozet': str}

    Raises:
        ValueError: derişim/hacim 0'dan küçük-eşit, NaN/Inf, Overflow, MW eksik (molarite)
                    veya desteklenmeyen birim.
    """
    if not isinstance(birim, str):
        raise ValueError("Geçersiz birim")
    try:
        val_deger = float(deger)
        val_hacim = float(hacim_ml)
        if not (math.isfinite(val_deger) and math.isfinite(val_hacim)):
            raise ValueError("Derişim ve hacim sonlu sayılar olmalıdır.")
    except (TypeError, OverflowError):
        raise ValueError("Derişim ve hacim geçerli sayılar olmalıdır.")

    if val_deger <= 0 or val_hacim <= 0:
        raise ValueError("Derişim ve hacim 0'dan büyük olmalıdır.")

    if mol_agirligi is not None:
        try:
            val_mw = float(mol_agirligi)
            if not math.isfinite(val_mw):
                raise ValueError("Molekül ağırlığı sonlu bir sayı olmalıdır.")
        except (TypeError, OverflowError):
            raise ValueError("Molekül ağırlığı geçerli bir sayı olmalıdır.")
    else:
        val_mw = None

    try:
        hacim_l = val_hacim / 1000.0
        b = birim.strip()

        if b in ("M", "mM", "µM", "uM"):
            if not val_mw or val_mw <= 0:
                raise ValueError("Molarite hesabı için Molekül Ağırlığı (g/mol) gereklidir.")
            carpan = {"M": 1.0, "mM": 1e-3, "µM": 1e-6, "uM": 1e-6}[b]
            molar = val_deger * carpan
            gram = molar * hacim_l * val_mw
            if not math.isfinite(gram):
                raise OverflowError()
            if gram < 0.01:
                mg = round(gram * 1000.0, 3)
                if not math.isfinite(mg):
                    raise OverflowError()
                return {"miktar": mg, "sonuc_birimi": "mg", "ozet": f"{val_deger:g} {b} ({val_hacim:g} mL için {mg:g} mg tart)"}
            else:
                g_round = round(gram, 4)
                if not math.isfinite(g_round):
                    raise OverflowError()
                return {"miktar": g_round, "sonuc_birimi": "g", "ozet": f"{val_deger:g} {b} ({val_hacim:g} mL için {g_round:g} g tart)"}

        elif b == "%w/v":
            # % w/v = 100 mL çözeltideki gram miktarı
            gram = (val_deger / 100.0) * val_hacim
            if not math.isfinite(gram):
                raise OverflowError()
            g_round = round(gram, 4)
            return {"miktar": g_round, "sonuc_birimi": "g", "ozet": f"%{val_deger:g} w/v ({val_hacim:g} mL için {g_round:g} g tart)"}

        elif b == "%v/v":
            # % v/v = 100 mL çözeltideki sıvı mL miktarı
            ml = (val_deger / 100.0) * val_hacim
            if not math.isfinite(ml):
                raise OverflowError()
            if ml < 1.0:
                ul = round(ml * 1000.0, 2)
                if not math.isfinite(ul):
                    raise OverflowError()
                return {"miktar": ul, "sonuc_birimi": "µL", "ozet": f"%{val_deger:g} v/v ({val_hacim:g} mL için {ul:g} µL al)"}
            else:
                ml_round = round(ml, 3)
                if not math.isfinite(ml_round):
                    raise OverflowError()
                return {"miktar": ml_round, "sonuc_birimi": "mL", "ozet": f"%{val_deger:g} v/v ({val_hacim:g} mL için {ml_round:g} mL al)"}
    except OverflowError:
        raise ValueError("Hesaplama sayısal taşma hatası (Overflow) oluşturdu.")

    raise ValueError(f"Desteklenmeyen birim: {birim}")
