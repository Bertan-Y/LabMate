# -*- coding: utf-8 -*-
UNVAN_ON_EKLERI = (
    "Prof. Dr. ", "Doç. Dr. ", "Dr. Öğr. Üyesi ", "Yrd. Doç. Dr. ",
    "Prof. ", "Doç. ", "Yrd. Doç. ",
    "Arş. Gör. ", "Öğr. Gör. ", "Uzm. ", "Dr. ", "Öğrenci ",
    "Prof. Dr.", "Doç. Dr.", "Dr. Öğr. Üyesi", "Yrd. Doç. Dr.",
    "Arş. Gör.", "Öğr. Gör.", "Uzm.", "Dr.", "Öğrenci",
)


def unvani_temizle(ad: str) -> str:
    if not ad:
        return ad
    temiz = str(ad)
    for on_ek in UNVAN_ON_EKLERI:
        if temiz.lower().startswith(on_ek.lower()):
            temiz = temiz[len(on_ek):].strip()
            break
    return temiz


def _unvan_ayir(metin: str):
    for on_ek in UNVAN_ON_EKLERI:
        if metin.lower().startswith(on_ek.lower()):
            unvan = on_ek.strip()
            ad = metin[len(on_ek):].strip()
            if ad:
                return unvan, ad
    return "", metin


def string_to_uyeler(s: str) -> list:
    if not s or not str(s).strip():
        return []
    uyeler = []
    for parca in str(s).split(","):
        parca = parca.strip()
        if not parca:
            continue
        unvan, ad = _unvan_ayir(parca)
        uyeler.append({"ad": ad, "unvan": unvan, "email": None, "rol": "member"})
    return uyeler


def display_ad(u: dict) -> str:
    if not isinstance(u, dict):
        return ""
    return str(u.get("ad", "") or "").strip()


def display_liste(uyeler: list) -> str:
    if not uyeler:
        return ""
    return ", ".join(display_ad(u) for u in uyeler if display_ad(u))


def uyeler_to_string(uyeler: list) -> str:
    return display_liste(uyeler)


def latex_ad(u: dict) -> str:
    if not isinstance(u, dict):
        return ""
    ad = str(u.get("ad", "") or "").strip()
    unvan = str(u.get("unvan", "") or "").strip()
    if not unvan or unvan.lower() == "öğrenci":
        return ad
    return f"{unvan} {ad}".strip()


def canli_unvan(ayarlar: dict, fallback: str = "") -> str:
    if not isinstance(ayarlar, dict):
        return fallback
    if str(ayarlar.get("user_name", "") or "").strip():
        return str(ayarlar.get("user_title", "") or "")
    return fallback


def ad_normalize(ad: str) -> str:
    if not ad:
        return ""
    return unvani_temizle(str(ad)).casefold().replace("\u0307", "").strip()


def ad_eslesir(a: str, b: str) -> bool:
    if not a or not b:
        return False
    na = ad_normalize(a)
    nb = ad_normalize(b)
    if not na or not nb:
        return False
    if str(a).strip() == str(b).strip():
        return True
    return na == nb


def uyeyi_ekle(uyeler, *, ad, unvan="", email=None, rol="member"):
    if not isinstance(uyeler, list):
        return uyeler if uyeler is not None else []
    ad = str(ad or "").strip()
    unvan = str(unvan or "").strip()
    email_temiz = str(email).strip() if email else ""
    if not ad and not email_temiz:
        return uyeler
    kayit = None
    for u in uyeler:
        if not isinstance(u, dict):
            continue
        u_email = str(u.get("email") or "").strip()
        if email_temiz and u_email and u_email.lower() == email_temiz.lower():
            kayit = u
            break
        if ad and ad_eslesir(str(u.get("ad", "") or ""), ad):
            kayit = u
            break
    if kayit is None:
        uyeler.append({
            "ad": ad,
            "unvan": unvan,
            "email": email_temiz or None,
            "rol": rol or "member",
        })
        return uyeler
    if email_temiz and not str(kayit.get("email") or "").strip():
        kayit["email"] = email_temiz
    if unvan:
        kayit["unvan"] = unvan
    if rol and str(kayit.get("rol") or "") != "owner":
        kayit["rol"] = rol
    return uyeler
