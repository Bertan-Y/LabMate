"""Hakem yanıt yöneticisi (#22) — deterministik rapor ayrıştırma ve LaTeX bağlama."""

from __future__ import annotations

import re
from typing import Any


_HAKEM_BASLIK_RE = re.compile(
    r"^\s*(?:[-=*#]+\s*)?(?:Reviewer|Referee|Hakem)\s*#?\s*(\d+)\b[^:\n]*:?\s*(?:[-=*#]+)?\s*$",
    re.IGNORECASE,
)

_MADDE_BASLANGIC_RE = re.compile(
    r"^\s*(?:"
    r"(?P<num>\d+)[.)]\s+"
    r"|(?P<comment>Comment\s+\d+\s*[:.)]?\s+)"
    r"|(?P<soru>Q\d+\s*[:.)]?\s+)"
    r"|(?P<bullet>[-*•]\s+)"
    r")(?P<icerik>.*)$",
    re.IGNORECASE,
)

_ETIKET_AC_RE = re.compile(r"^\s*%<([A-Za-z0-9_.-]+)>\s*$")
_ETIKET_KAPAT_RE = re.compile(r"^\s*%</([A-Za-z0-9_.-]+)>\s*$")

_KATEGORI_ANAHTARLAR: tuple[tuple[str, tuple[str, ...]], ...] = (
    (
        "ek_deney",
        (
            "additional experiment",
            "extra experiment",
            "control experiment",
            "wet-lab",
            "western blot",
            "replicate",
            "validation experiment",
            "assay",
            "pcr",
            "ek deney",
            "yeni deney",
            "kontrol grubu",
            "tekrar deneyi",
            "doğrulama deneyi",
            "dogrulama deneyi",
        ),
    ),
    (
        "istatistik",
        (
            "p-value",
            "p value",
            "anova",
            "t-test",
            "regression",
            "confidence interval",
            "sample size",
            "power analysis",
            "statistical",
            "significance",
            "bonferroni",
            "fdr",
            "standard deviation",
            "error bar",
            "istatistik",
            "anlamlılık",
            "anlamlilik",
            "örneklem",
            "orneklem",
            "varyans",
            "korelasyon",
            "regresyon",
        ),
    ),
    (
        "yontem",
        (
            "method",
            "methodology",
            "protocol",
            "procedure",
            "parameter",
            "algorithm",
            "apparatus",
            "calibration",
            "reagent",
            "concentration",
            "temperature",
            "yöntem",
            "yontem",
            "metod",
            "protokol",
            "parametre",
            "kalibrasyon",
            "cihaz",
            "düzenek",
            "duzenek",
        ),
    ),
    (
        "editoryal",
        (
            "typo",
            "typos",
            "grammar",
            "spelling",
            "phrasing",
            "clarity",
            "punctuation",
            "formatting",
            "caption",
            "abbreviation",
            "reference",
            "editoryal",
            "yazım",
            "yazim",
            "imla",
            "anlatım",
            "anlatim",
            "noktalama",
            "kısaltma",
            "kisaltma",
            "başlık",
            "baslik",
        ),
    ),
)

_LATEX_ESCAPE_HARITA: dict[str, str] = {
    "\\": r"\textbackslash{}",
    "&": r"\&",
    "%": r"\%",
    "$": r"\$",
    "#": r"\#",
    "_": r"\_",
    "{": r"\{",
    "}": r"\}",
    "~": r"\textasciitilde{}",
    "^": r"\textasciicircum{}",
}
_LATEX_ESCAPE_RE = re.compile(
    "|".join(re.escape(k) for k in _LATEX_ESCAPE_HARITA.keys())
)


def _latex_escape(metin: str) -> str:
    """Düz metindeki LaTeX özel karakterlerini tek geçişte güvenli biçimde kaçırır."""
    return _LATEX_ESCAPE_RE.sub(
        lambda m: _LATEX_ESCAPE_HARITA[m.group(0)], str(metin)
    )


def kategori_oner(yorum_metni: str) -> str:
    """Yorum metnindeki anahtar kelimelere göre deterministik kategori önerir."""
    if not isinstance(yorum_metni, str) or not yorum_metni.strip():
        return "genel"

    kucuk = yorum_metni.lower()
    en_iyi_kategori = "genel"
    en_yuksek_skor = 0

    for kategori, anahtarlar in _KATEGORI_ANAHTARLAR:
        skor = sum(1 for kelime in anahtarlar if kelime in kucuk)
        if skor > en_yuksek_skor:
            en_yuksek_skor = skor
            en_iyi_kategori = kategori

    return en_iyi_kategori


def _bloklari_hakeme_ayir(ham_metin: str) -> list[tuple[str, list[str]]]:
    """Ham metni hakem numarasına göre satır bloklarına böler."""
    bloklar: list[tuple[str, list[str]]] = []
    aktif_hakem_no = "1"
    aktif_satirlar: list[str] = []
    baslik_goruldu = False

    for satir in ham_metin.splitlines():
        eslesme = _HAKEM_BASLIK_RE.match(satir)
        if eslesme:
            if baslik_goruldu or any(s.strip() for s in aktif_satirlar):
                if any(s.strip() for s in aktif_satirlar):
                    bloklar.append((aktif_hakem_no, aktif_satirlar))
            aktif_hakem_no = eslesme.group(1)
            aktif_satirlar = []
            baslik_goruldu = True
            continue
        aktif_satirlar.append(satir)

    if any(s.strip() for s in aktif_satirlar):
        bloklar.append((aktif_hakem_no, aktif_satirlar))

    return bloklar


def _satirlardan_madde_cikar(satirlar: list[str]) -> list[str]:
    """Satır listesini numaralı/madde işaretli yorumlara veya paragraflara böler."""
    maddeler: list[str] = []
    aktif_parcalar: list[str] = []
    isaretli_bulundu = False

    for satir in satirlar:
        temiz = satir.strip()
        eslesme = _MADDE_BASLANGIC_RE.match(satir)
        if eslesme:
            isaretli_bulundu = True
            if aktif_parcalar:
                maddeler.append(" ".join(aktif_parcalar).strip())
                aktif_parcalar = []
            ilk_icerik = eslesme.group("icerik").strip()
            if ilk_icerik:
                aktif_parcalar.append(ilk_icerik)
            continue

        if isaretli_bulundu:
            if temiz:
                aktif_parcalar.append(temiz)
            elif aktif_parcalar:
                maddeler.append(" ".join(aktif_parcalar).strip())
                aktif_parcalar = []

    if isaretli_bulundu:
        if aktif_parcalar:
            maddeler.append(" ".join(aktif_parcalar).strip())
        return [m for m in maddeler if m]

    paragraflar = re.split(r"\n\s*\n", "\n".join(satirlar).strip())
    return [" ".join(p.split()) for p in paragraflar if p.strip()]


def hakem_raporunu_bol(ham_metin: str) -> list[dict[str, Any]]:
    """Ham hakem raporunu yapılandırılmış yorum maddeleri listesine böler."""
    if not isinstance(ham_metin, str) or not ham_metin.strip():
        return []

    sonuc: list[dict[str, Any]] = []
    for hakem_no, satirlar in _bloklari_hakeme_ayir(ham_metin):
        yorumlar = _satirlardan_madde_cikar(satirlar)
        for sira, metin in enumerate(yorumlar, start=1):
            sonuc.append(
                {
                    "id": f"R{hakem_no}.{sira}",
                    "hakem": f"Hakem {hakem_no}",
                    "metin": metin,
                    "kategori": kategori_oner(metin),
                    "durum": "bekliyor",
                    "sorumlu": "",
                    "yanit": "",
                    "sayfa_satir": "",
                }
            )
    return sonuc


def latex_degisiklik_bagla(
    tex_metni: str,
    madde_id: str,
    baslangic: int,
    bitis: int,
) -> str:
    """Belirtilen 1-indeksli satır aralığını %<ID> ... %</ID> işaretçileriyle sarar."""
    if not isinstance(madde_id, str) or not madde_id.strip():
        raise ValueError("madde_id boş olamaz.")
    temiz_id = madde_id.strip()
    if not re.match(r"^[A-Za-z0-9_.-]+$", temiz_id):
        raise ValueError(f"Geçersiz madde_id: {madde_id!r}")

    satirlar = tex_metni.splitlines()
    if not satirlar:
        raise ValueError("Boş LaTeX metni bağlanamaz.")
    if baslangic < 1 or bitis < baslangic or bitis > len(satirlar):
        raise ValueError(
            f"Geçersiz satır aralığı: {baslangic}-{bitis} (toplam {len(satirlar)} satır)."
        )

    son_satir_sonu = "\n" if tex_metni.endswith("\n") else ""
    yeni_satirlar = (
        satirlar[: baslangic - 1]
        + [f"%<{temiz_id}>"]
        + satirlar[baslangic - 1 : bitis]
        + [f"%</{temiz_id}>"]
        + satirlar[bitis:]
    )
    return "\n".join(yeni_satirlar) + son_satir_sonu


def latex_etiket_satirlari_bul(tex_metni: str) -> dict[str, list[int]]:
    """LaTeX metnindeki %<ID> ... %</ID> işaretçilerinin kapsadığı 1-indeksli satırları bulur."""
    if not isinstance(tex_metni, str) or not tex_metni:
        return {}

    sonuc: dict[str, list[int]] = {}
    acik_etiketler: dict[str, int] = {}

    for satir_no, satir in enumerate(tex_metni.splitlines(), start=1):
        ac_eslesme = _ETIKET_AC_RE.match(satir)
        if ac_eslesme:
            acik_etiketler[ac_eslesme.group(1)] = satir_no
            continue

        kapat_eslesme = _ETIKET_KAPAT_RE.match(satir)
        if kapat_eslesme:
            etiket = kapat_eslesme.group(1)
            baslangic_satiri = acik_etiketler.pop(etiket, None)
            if baslangic_satiri is not None and satir_no > baslangic_satiri + 1:
                hedef = sonuc.setdefault(etiket, [])
                hedef.extend(range(baslangic_satiri + 1, satir_no))

    return sonuc


def yanit_mektubu_uret(
    maddeler: list[dict[str, Any]],
    baslik: str = "Response to Reviewers",
) -> str:
    """Yapılandırılmış hakem maddelerinden LaTeX yanıt mektubu şablonu üretir."""
    guvenli_baslik = _latex_escape(baslik or "Response to Reviewers")
    satirlar: list[str] = [
        r"\documentclass[11pt]{article}",
        r"\usepackage[utf8]{inputenc}",
        r"\usepackage{xcolor}",
        "",
        rf"\title{{{guvenli_baslik}}}",
        r"\date{}",
        "",
        r"\begin{document}",
        r"\maketitle",
        "",
    ]

    hakem_sirasi: list[str] = []
    gruplar: dict[str, list[dict[str, Any]]] = {}
    for madde in maddeler:
        hakem = str(madde.get("hakem") or "Hakem 1")
        if hakem not in gruplar:
            hakem_sirasi.append(hakem)
            gruplar[hakem] = []
        gruplar[hakem].append(madde)

    for hakem in hakem_sirasi:
        satirlar.append(rf"\section*{{{_latex_escape(hakem)}}}")
        satirlar.append("")
        for madde in gruplar[hakem]:
            madde_id = _latex_escape(str(madde.get("id") or ""))
            kategori = _latex_escape(str(madde.get("kategori") or "genel"))
            durum = _latex_escape(str(madde.get("durum") or "bekliyor"))
            sayfa_satir = str(madde.get("sayfa_satir") or "").strip()
            yorum = _latex_escape(str(madde.get("metin") or ""))
            yanit = str(madde.get("yanit") or "").strip()

            satirlar.append(rf"\subsection*{{{madde_id} ({kategori} -- {durum})}}")
            satirlar.append(r"\begin{quote}")
            satirlar.append(yorum)
            satirlar.append(r"\end{quote}")
            if sayfa_satir:
                satirlar.append(rf"\noindent\textbf{{Konum:}} {_latex_escape(sayfa_satir)}\\")
            satirlar.append(r"\noindent\textbf{Yan\i t:} ")
            satirlar.append(
                _latex_escape(yanit) if yanit else r"\textit{[Yan\i t bekleniyor]}"
            )
            satirlar.append("")

    satirlar.append(r"\end{document}")
    return "\n".join(satirlar) + "\n"
