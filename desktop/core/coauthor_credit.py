"""Ortak yazarlık, ORCID doğrulama, bölüm kilitleme ve CRediT rol önerisi (#21)."""

from __future__ import annotations

import re
import threading
import time
from typing import Any

from core.event_log import EventLogStore


CREDIT_ROLLERI: list[str] = [
    "Conceptualization",
    "Data curation",
    "Formal analysis",
    "Funding acquisition",
    "Investigation",
    "Methodology",
    "Project administration",
    "Resources",
    "Software",
    "Supervision",
    "Validation",
    "Visualization",
    "Writing - original draft",
    "Writing - review & editing",
]

_ORCID_RE = re.compile(r"^\d{4}-\d{4}-\d{4}-\d{3}[\dX]$")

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

_ETKINLIK_ROL_HARITASI: dict[str, tuple[str, ...]] = {
    "hipotez_olustur": ("Conceptualization",),
    "proje_fikri": ("Conceptualization",),
    "konsept": ("Conceptualization",),
    "veri_temizle": ("Data curation",),
    "veri_isle": ("Data curation",),
    "veri_arsivle": ("Data curation",),
    "envanter_guncelle": ("Data curation",),
    "istatistik_analiz": ("Formal analysis",),
    "doe_analiz": ("Formal analysis",),
    "assay_analiz": ("Formal analysis",),
    "regresyon": ("Formal analysis",),
    "fon_basvuru": ("Funding acquisition",),
    "hibe": ("Funding acquisition",),
    "butce": ("Funding acquisition",),
    "deney_yap": ("Investigation",),
    "olcum_al": ("Investigation",),
    "cihaz_import": ("Investigation",),
    "numune_hazirla": ("Investigation",),
    "protokol_tasarla": ("Methodology",),
    "yontem_gelistir": ("Methodology",),
    "duzenek_kur": ("Methodology",),
    "proje_yonet": ("Project administration",),
    "gorev_ata": ("Project administration",),
    "takvim_planla": ("Project administration",),
    "reaktif_temin": ("Resources",),
    "cihaz_sagla": ("Resources",),
    "malzeme_temin": ("Resources",),
    "kod_yaz": ("Software",),
    "script_ekle": ("Software",),
    "yazilim_guncelle": ("Software",),
    "danismanlik": ("Supervision",),
    "gozetim": ("Supervision",),
    "onay_ver": ("Supervision",),
    "dogrula": ("Validation",),
    "tekrar_deney": ("Validation",),
    "kalibrasyon_dogrula": ("Validation",),
    "grafik_ciz": ("Visualization",),
    "sekil_uret": ("Visualization",),
    "tablo_hazirla": ("Visualization",),
    "taslak_yaz": ("Writing - original draft",),
    "bolum_yaz": ("Writing - original draft",),
    "metin_ekle": ("Writing - original draft",),
    "revize_et": ("Writing - review & editing",),
    "hakem_yanitla": ("Writing - review & editing",),
    "duzenle": ("Writing - review & editing",),
    "yorum_ekle": ("Writing - review & editing",),
}

_ANAHTAR_ROL_HARITASI: tuple[tuple[str, str], ...] = (
    ("konsept", "Conceptualization"),
    ("hipotez", "Conceptualization"),
    ("veri", "Data curation"),
    ("analiz", "Formal analysis"),
    ("istatistik", "Formal analysis"),
    ("fon", "Funding acquisition"),
    ("deney", "Investigation"),
    ("olcum", "Investigation"),
    ("protokol", "Methodology"),
    ("yontem", "Methodology"),
    ("yonet", "Project administration"),
    ("kaynak", "Resources"),
    ("malzeme", "Resources"),
    ("kod", "Software"),
    ("yazilim", "Software"),
    ("danisman", "Supervision"),
    ("dogrula", "Validation"),
    ("grafik", "Visualization"),
    ("sekil", "Visualization"),
    ("taslak", "Writing - original draft"),
    ("reviz", "Writing - review & editing"),
    ("hakem", "Writing - review & editing"),
)


def _latex_escape(metin: str) -> str:
    """Düz metindeki LaTeX özel karakterlerini tek geçişte güvenli biçimde kaçırır."""
    return _LATEX_ESCAPE_RE.sub(
        lambda m: _LATEX_ESCAPE_HARITA[m.group(0)], str(metin)
    )


def _simdi_ms() -> int:
    """Geçerli duvar saatini milisaniye cinsinden döner."""
    return time.time_ns() // 1_000_000


def orcid_dogrula(orcid: str) -> bool:
    """ORCID biçimini ve ISO 7064 Mod 11-2 sağlama basamağını doğrular."""
    if not isinstance(orcid, str):
        return False
    temiz = orcid.strip()
    if not _ORCID_RE.match(temiz):
        return False

    rakamlar = temiz.replace("-", "")
    toplam = 0
    for karakter in rakamlar[:15]:
        toplam = (toplam + int(karakter)) * 2
    kalan = toplam % 11
    sonuc = (12 - kalan) % 11
    beklenen = "X" if sonuc == 10 else str(sonuc)
    return rakamlar[15] == beklenen


def _kurum_indeksleri_hazirla(
    yazarlar: list[dict[str, Any]],
) -> tuple[list[str], dict[str, int]]:
    """Yazar listesinden benzersiz kurum listesi ve 1-indeksli harita üretir."""
    kurumlar: list[str] = []
    indeksler: dict[str, int] = {}

    for yazar in yazarlar:
        ham = yazar.get("kurumlar") or yazar.get("kurum") or yazar.get("affiliation") or []
        if isinstance(ham, str):
            adaylar = [ham]
        elif isinstance(ham, (list, tuple)):
            adaylar = [str(k) for k in ham]
        else:
            adaylar = []

        for kurum in adaylar:
            temiz = kurum.strip()
            if temiz and temiz not in indeksler:
                indeksler[temiz] = len(kurumlar) + 1
                kurumlar.append(temiz)

    return kurumlar, indeksler


def yazar_blogu_latex_uret(yazarlar: list[dict[str, Any]]) -> str:
    """authblk paketi uyumlu yazar, kurum, ORCID ve sorumlu yazar LaTeX bloğu üretir."""
    if not yazarlar:
        return ""

    kurumlar, kurum_indeksleri = _kurum_indeksleri_hazirla(yazarlar)
    satirlar: list[str] = [r"% Gereksinim: \usepackage{authblk}"]
    sorumlu_notlari: list[str] = []

    for yazar in yazarlar:
        ad = _latex_escape(str(yazar.get("ad") or yazar.get("name") or "").strip())
        if not ad:
            continue

        ham_kurum = yazar.get("kurumlar") or yazar.get("kurum") or yazar.get("affiliation") or []
        if isinstance(ham_kurum, str):
            yazar_kurumlari = [ham_kurum.strip()] if ham_kurum.strip() else []
        elif isinstance(ham_kurum, (list, tuple)):
            yazar_kurumlari = [str(k).strip() for k in ham_kurum if str(k).strip()]
        else:
            yazar_kurumlari = []

        etiketler = [str(kurum_indeksleri[k]) for k in yazar_kurumlari if k in kurum_indeksleri]
        sorumlu = bool(yazar.get("sorumlu") or yazar.get("corresponding"))
        if sorumlu:
            etiketler.append("*")
            eposta = str(yazar.get("eposta") or yazar.get("email") or "").strip()
            if eposta:
                sorumlu_notlari.append(f"{ad} ({_latex_escape(eposta)})")
            else:
                sorumlu_notlari.append(ad)

        orcid = str(yazar.get("orcid") or "").strip()
        orcid_ek = rf"\thanks{{ORCID: {_latex_escape(orcid)}}}" if orcid else ""
        etiket_str = ",".join(etiketler)
        satirlar.append(rf"\author[{etiket_str}]{{{ad}{orcid_ek}}}")

    for idx, kurum in enumerate(kurumlar, start=1):
        satirlar.append(rf"\affil[{idx}]{{{_latex_escape(kurum)}}}")

    if sorumlu_notlari:
        satirlar.append(
            rf"\affil[*]{{Sorumlu yazar: {', '.join(sorumlu_notlari)}}}"
        )

    return "\n".join(satirlar) + "\n"


class BolumKilitYoneticisi:
    """EventLogStore tabanlı bölüm kilitleme ve durum güncelleme yöneticisi."""

    def __init__(self, kok_dizin: str, alt_alan: str = "makale") -> None:
        """Yöneticiyi kök dizin ve alt alan adıyla başlatır."""
        self.kok_dizin = kok_dizin
        self.alt_alan = alt_alan
        self._lock = threading.Lock()

    def aktif_kilitler(self, now_ms: int | None = None) -> dict[str, dict[str, Any]]:
        """Süresi dolmamış ve bırakılmamış aktif bölüm kilitlerini döner."""
        simdi = _simdi_ms() if now_ms is None else int(now_ms)
        olaylar = EventLogStore.tum_olaylari_oku(self.kok_dizin, self.alt_alan)
        durum: dict[str, dict[str, Any]] = {}

        for olay in olaylar:
            tip = olay.get("tip")
            payload = olay.get("payload")
            if not isinstance(payload, dict):
                continue
            bolum_id = str(payload.get("bolum_id") or "").strip()
            if not bolum_id:
                continue

            if tip == "bolum_kilit_al":
                durum[bolum_id] = {
                    "uid": str(olay.get("uid") or ""),
                    "bolum_id": bolum_id,
                    "alindi_ms": int(payload.get("alindi_ms", 0)),
                    "bitis_ms": int(payload.get("bitis_ms", 0)),
                    "event_id": olay.get("event_id"),
                }
            elif tip == "bolum_kilit_birak":
                mevcut = durum.get(bolum_id)
                if mevcut and mevcut.get("uid") == str(olay.get("uid") or ""):
                    durum.pop(bolum_id, None)

        return {
            bolum_id: bilgi
            for bolum_id, bilgi in durum.items()
            if int(bilgi.get("bitis_ms", 0)) > simdi
        }

    def kilit_al(
        self,
        uid: str,
        bolum_id: str,
        sure_sn: int = 7200,
        now_ms: int | None = None,
    ) -> dict[str, Any]:
        """Belirtilen bölüm için süreli kilit alır; başka kullanıcıda kilitliyse reddeder."""
        if not isinstance(bolum_id, str) or not bolum_id.strip():
            raise ValueError("bolum_id boş olamaz.")
        temiz_bolum = bolum_id.strip()
        if int(sure_sn) <= 0:
            raise ValueError("sure_sn pozitif olmalıdır.")

        simdi = _simdi_ms() if now_ms is None else int(now_ms)
        with self._lock:
            aktifler = self.aktif_kilitler(now_ms=simdi)
            mevcut = aktifler.get(temiz_bolum)
            if mevcut and mevcut.get("uid") != uid:
                return {
                    "basarili": False,
                    "sebep": "Bölüm başka bir kullanıcı tarafından kilitli.",
                    "sahip": mevcut.get("uid"),
                    "bitis_ms": mevcut.get("bitis_ms"),
                }

            bitis_ms = simdi + int(sure_sn) * 1000
            kayit = EventLogStore.olay_ekle(
                self.kok_dizin,
                self.alt_alan,
                uid,
                "bolum_kilit_al",
                {
                    "bolum_id": temiz_bolum,
                    "sure_sn": int(sure_sn),
                    "alindi_ms": simdi,
                    "bitis_ms": bitis_ms,
                },
            )
        return {
            "basarili": True,
            "bolum_id": temiz_bolum,
            "uid": uid,
            "alindi_ms": simdi,
            "bitis_ms": bitis_ms,
            "olay": kayit,
        }

    def kilit_birak(
        self,
        uid: str,
        bolum_id: str,
        now_ms: int | None = None,
    ) -> dict[str, Any]:
        """Kullanıcının bölüm üzerindeki kilidini bırakır."""
        if not isinstance(bolum_id, str) or not bolum_id.strip():
            raise ValueError("bolum_id boş olamaz.")
        temiz_bolum = bolum_id.strip()
        simdi = _simdi_ms() if now_ms is None else int(now_ms)
        with self._lock:
            kayit = EventLogStore.olay_ekle(
                self.kok_dizin,
                self.alt_alan,
                uid,
                "bolum_kilit_birak",
                {
                    "bolum_id": temiz_bolum,
                    "birakildi_ms": simdi,
                },
            )
        return {"basarili": True, "bolum_id": temiz_bolum, "uid": uid, "olay": kayit}

    def bolum_durum_guncelle(
        self,
        uid: str,
        bolum_id: str,
        durum: str,
        now_ms: int | None = None,
    ) -> dict[str, Any]:
        """Bölümün yazım/inceleme durumunu olay günlüğüne kaydeder."""
        if not isinstance(bolum_id, str) or not bolum_id.strip():
            raise ValueError("bolum_id boş olamaz.")
        if not isinstance(durum, str) or not durum.strip():
            raise ValueError("durum boş olamaz.")

        temiz_bolum = bolum_id.strip()
        temiz_durum = durum.strip()
        simdi = _simdi_ms() if now_ms is None else int(now_ms)
        kayit = EventLogStore.olay_ekle(
            self.kok_dizin,
            self.alt_alan,
            uid,
            "bolum_durum_guncelle",
            {
                "bolum_id": temiz_bolum,
                "durum": temiz_durum,
                "guncellendi_ms": simdi,
            },
        )
        return {
            "basarili": True,
            "bolum_id": temiz_bolum,
            "durum": temiz_durum,
            "uid": uid,
            "olay": kayit,
        }


def _etkinlik_rolleri_bul(tip: str) -> list[str]:
    """Etkinlik tipine karşılık gelen CRediT rollerini deterministik olarak döner."""
    temiz = str(tip or "").strip().lower()
    if not temiz:
        return []
    if temiz in _ETKINLIK_ROL_HARITASI:
        return list(_ETKINLIK_ROL_HARITASI[temiz])

    roller: list[str] = []
    for anahtar, rol in _ANAHTAR_ROL_HARITASI:
        if anahtar in temiz and rol not in roller:
            roller.append(rol)
    return roller


def credit_onerisi_hesapla(
    etkinlikler: list[dict[str, Any]],
    yazarlar: list[dict[str, Any]],
) -> dict[str, Any]:
    """Etkinlik günlüklerinden yazar bazlı CRediT rol matrisi ve kanıt sayıları üretir."""
    yazar_sonuclari: dict[str, dict[str, Any]] = {}
    matris: dict[str, dict[str, int]] = {}

    for yazar in yazarlar:
        uid = str(yazar.get("uid") or yazar.get("id") or yazar.get("ad") or "").strip()
        if not uid:
            continue
        ad = str(yazar.get("ad") or yazar.get("name") or uid).strip()
        matris[uid] = {rol: 0 for rol in CREDIT_ROLLERI}
        yazar_sonuclari[uid] = {
            "ad": ad,
            "roller": matris[uid],
            "onerilen_roller": [],
            "toplam_kanit": 0,
        }

    for etkinlik in etkinlikler:
        uid = str(
            etkinlik.get("uid")
            or etkinlik.get("yazar_id")
            or etkinlik.get("kullanici")
            or ""
        ).strip()
        if not uid or uid not in matris:
            continue

        tip = str(etkinlik.get("tip") or etkinlik.get("tur") or etkinlik.get("eylem") or "")
        roller = _etkinlik_rolleri_bul(tip)
        for rol in roller:
            if rol in matris[uid]:
                matris[uid][rol] += 1
                yazar_sonuclari[uid]["toplam_kanit"] += 1

    for uid, bilgi in yazar_sonuclari.items():
        sayimlar = matris[uid]
        bilgi["onerilen_roller"] = sorted(
            [rol for rol, sayi in sayimlar.items() if sayi > 0],
            key=lambda rol: (-sayimlar[rol], CREDIT_ROLLERI.index(rol)),
        )

    return {
        "yazarlar": yazar_sonuclari,
        "matris": matris,
    }
