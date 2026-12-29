"""Cihaz verisi otomatik içe aktarma ve ham veri arşivleme modülü.

CSV/TSV ve XLSX formatındaki laboratuvar cihazı çıktılarını deterministik
kurallarla ayrıştırır, deney kodlarıyla eşleştirir ve ham veriyi SHA-256
bütünlük doğrulamasıyla salt okunur olarak arşivler.
"""

from __future__ import annotations

import csv
import hashlib
import hmac
import math
import os
import re
import tempfile
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any

import openpyxl

_DESTEKLENEN_AYIRICILAR = (",", ";", "\t")
_DESTEKLENEN_ONDALIKLAR = (".", ",")
_KOPYALAMA_BLOK_BOYUTU = 65536
_ORNEK_SATIR_LIMITI = 50


@dataclass
class EslemeSablonu:
    """Cihaz çıktı dosyaları için kolon ve format eşleme şablonu."""

    ad: str
    ayirici: str = ","
    ondalik: str = "."
    baslik_satiri: int = 0
    kuyu_kolonu: str = ""
    deger_kolonlari: list[str] = field(default_factory=list)
    ornek_kolonu: str = ""

    def to_dict(self) -> dict[str, Any]:
        """Şablonu sözlük formatına dönüştürür."""
        return asdict(self)

    @classmethod
    def from_dict(cls, veri: dict[str, Any]) -> "EslemeSablonu":
        """Sözlükten EslemeSablonu örneği oluşturur."""
        return cls(
            ad=str(veri.get("ad", "Varsayilan")),
            ayirici=str(veri.get("ayirici", ",")),
            ondalik=str(veri.get("ondalik", ".")),
            baslik_satiri=int(veri.get("baslik_satiri", 0)),
            kuyu_kolonu=str(veri.get("kuyu_kolonu", "")),
            deger_kolonlari=list(veri.get("deger_kolonlari", [])),
            ornek_kolonu=str(veri.get("ornek_kolonu", "")),
        )


def _yol_guvenligi_kontrol(yol_str: str) -> Path:
    """Yol geçişi (path traversal) ve geçersiz karakter kontrolü yapar."""
    if not isinstance(yol_str, str) or not yol_str.strip():
        raise ValueError("Geçersiz dosya yolu: boş veya metin değil.")
    if "\x00" in yol_str:
        raise ValueError("Geçersiz dosya yolu: null bayt içeriyor.")

    ham_yol = Path(yol_str)
    if ".." in ham_yol.parts:
        raise ValueError(f"Güvenlik ihlali: üst dizin referansı ('..') yasak: {yol_str}")

    return Path(os.path.realpath(ham_yol))


def ondalik_donustur(deger: Any, ondalik: str | None = None) -> float | None:
    """Nokta veya Türkçe virgül ondalık biçimindeki değeri float'a dönüştürür.

    Args:
        deger: Dönüştürülecek sayı veya metin değeri.
        ondalik: İsteğe bağlı ondalık ayırıcı ipucu ('.' veya ',').

    Returns:
        Geçerli sonlu sayı ise float, aksi halde None.
    """
    if deger is None or isinstance(deger, bool):
        return None
    if isinstance(deger, (int, float)):
        sonuc = float(deger)
        return sonuc if math.isfinite(sonuc) else None

    metin = str(deger).strip()
    if not metin:
        return None

    # İç boşlukları (örn. "1 234,56") temizle
    metin = metin.replace(" ", "").replace("\u00a0", "")

    temiz = _sayisal_metin_normalize_et(metin, ondalik)
    if temiz is None:
        return None

    try:
        sonuc = float(temiz)
    except ValueError:
        return None
    return sonuc if math.isfinite(sonuc) else None


def _sayisal_metin_normalize_et(metin: str, ondalik: str | None) -> str | None:
    """Metindeki binlik ve ondalık ayırıcıları standart nokta biçimine çevirir."""
    virgul_say = metin.count(",")
    nokta_say = metin.count(".")

    if virgul_say > 0 and nokta_say > 0:
        # Son görülen ayırıcı ondalık ayırıcıdır
        if metin.rfind(",") > metin.rfind("."):
            return metin.replace(".", "").replace(",", ".")
        return metin.replace(",", "")

    if virgul_say > 0:
        if virgul_say == 1:
            return metin.replace(",", ".")
        if ondalik == ",":
            return None
        return metin.replace(",", "")

    if nokta_say > 1:
        if ondalik == ".":
            return None
        return metin.replace(".", "")

    return metin


def _sablon_cozumle(sablon: dict[str, Any] | EslemeSablonu | None) -> EslemeSablonu | None:
    """Verilen şablonu EslemeSablonu nesnesine normalize eder."""
    if sablon is None:
        return None
    if isinstance(sablon, EslemeSablonu):
        return sablon
    if isinstance(sablon, dict):
        return EslemeSablonu.from_dict(sablon)
    raise TypeError("sablon parametresi dict, EslemeSablonu veya None olmalıdır.")


_MAKS_METIN_BOYUTU_BAYT = 50 * 1024 * 1024
_MAKS_XLSX_SATIR = 100_000


def _metin_dosyasi_oku(yol: Path) -> str:
    """Türkçe ve UTF-8 kodlamalarını deneyerek metin dosyasını okur."""
    boyut = yol.stat().st_size
    if boyut > _MAKS_METIN_BOYUTU_BAYT:
        raise ValueError(
            f"Dosya boyutu maksimum sınırı ({_MAKS_METIN_BOYUTU_BAYT} bayt) aşıyor: {boyut}"
        )
    for kodlama in ("utf-8-sig", "utf-8", "cp1254", "latin-1"):
        try:
            return yol.read_text(encoding=kodlama)
        except UnicodeDecodeError:
            continue
    raise ValueError(f"Dosya kodlaması çözümlenemedi: {yol}")


def _ayirici_tespit_et(ornek_metin: str, uzanti: str) -> str:
    """CSV/TSV içeriğinden ayırıcı karakteri deterministik olarak tespit eder."""
    if uzanti == ".tsv":
        return "\t"

    satirlar = [s for s in ornek_metin.splitlines()[:10] if s.strip()]
    if not satirlar:
        return ","

    try:
        koklayici = csv.Sniffer()
        lehce = koklayici.sniff("\n".join(satirlar), delimiters=",;\t")
        if lehce.delimiter in _DESTEKLENEN_AYIRICILAR:
            return lehce.delimiter
    except csv.Error:
        pass

    skorlar = {ayirici: sum(s.count(ayirici) for s in satirlar) for ayirici in _DESTEKLENEN_AYIRICILAR}
    en_iyi = max(_DESTEKLENEN_AYIRICILAR, key=lambda a: skorlar[a])
    return en_iyi if skorlar[en_iyi] > 0 else ","


def _ondalik_tespit_et(ham_satirlar: list[list[str]], ayirici: str) -> str:
    """Hücre içeriklerinden olası ondalık ayırıcıyı tespit eder."""
    virgul_eslesme = 0
    nokta_eslesme = 0
    for satir in ham_satirlar[:20]:
        for hucre in satir:
            temiz = hucre.strip()
            if re.fullmatch(r"[+-]?\d+,\d+", temiz):
                virgul_eslesme += 1
            elif re.fullmatch(r"[+-]?\d+\.\d+", temiz):
                nokta_eslesme += 1

    if virgul_eslesme > nokta_eslesme:
        return ","
    if ayirici == ";" and virgul_eslesme > 0:
        return ","
    return "."


def _basliklari_normalize_et(ham_baslik: list[Any], uyarilar: list[str]) -> list[str]:
    """Boş veya tekrar eden kolon başlıklarını benzersiz adlara dönüştürür."""
    kolonlar: list[str] = []
    gorulen: dict[str, int] = {}

    for idx, hucre in enumerate(ham_baslik):
        ad = str(hucre).strip() if hucre is not None else ""
        if not ad:
            ad = f"kolon_{idx}"
            uyarilar.append(f"Başlıksız kolon '{ad}' olarak adlandırıldı.")

        if ad in gorulen:
            gorulen[ad] += 1
            yeni_ad = f"{ad}_{gorulen[ad]}"
            uyarilar.append(f"Tekrar eden kolon '{ad}' -> '{yeni_ad}' olarak adlandırıldı.")
            kolonlar.append(yeni_ad)
        else:
            gorulen[ad] = 0
            kolonlar.append(ad)

    return kolonlar


def _hucre_degeri_hazirla(
    kolon: str,
    ham_deger: Any,
    sablon_obj: EslemeSablonu | None,
    ondalik: str,
    uyarilar: list[str],
    satir_no: int,
) -> Any:
    """Şablon kurallarına göre hücre değerini uygun tipe dönüştürür."""
    if ham_deger is None:
        return None

    if sablon_obj is not None:
        if kolon in (sablon_obj.kuyu_kolonu, sablon_obj.ornek_kolonu):
            return str(ham_deger).strip()
        if kolon in sablon_obj.deger_kolonlari:
            donusen = ondalik_donustur(ham_deger, ondalik=ondalik)
            if donusen is None and str(ham_deger).strip():
                uyarilar.append(f"Satır {satir_no}, '{kolon}' sayıya çevrilemedi: {ham_deger}")
            return donusen

    if isinstance(ham_deger, (int, float)) and not isinstance(ham_deger, bool):
        return float(ham_deger) if math.isfinite(float(ham_deger)) else None

    metin = str(ham_deger).strip()
    if not metin:
        return ""

    # Başında anlamsız sıfır olan ID/kod stringlerini koru (örn. "001")
    if re.fullmatch(r"0\d+", metin):
        return metin

    # Ondalıklı veya bilimsel gösterimdeki sayıları otomatik dönüştür
    if re.fullmatch(r"[+-]?\d+([.,]\d+)?([eE][+-]?\d+)?", metin):
        donusen = ondalik_donustur(metin, ondalik=ondalik)
        if donusen is not None:
            return donusen

    return metin


def _satirlari_olustur(
    ham_satirlar: list[list[Any]],
    baslik_satiri: int,
    sablon_obj: EslemeSablonu | None,
    ondalik: str,
    uyarilar: list[str],
) -> tuple[list[str], list[dict[str, Any]]]:
    """Ham satır matrisinden kolon listesi ve sözlük satırları üretir."""
    if not ham_satirlar:
        uyarilar.append("Dosyada veri satırı bulunamadı.")
        return [], []

    if baslik_satiri < 0 or baslik_satiri >= len(ham_satirlar):
        raise ValueError(
            f"Başlık satırı indeksi ({baslik_satiri}) dosya satır aralığı dışında (0..{len(ham_satirlar) - 1})."
        )

    kolonlar = _basliklari_normalize_et(ham_satirlar[baslik_satiri], uyarilar)
    satirlar: list[dict[str, Any]] = []

    for indeks, ham_satir in enumerate(ham_satirlar[baslik_satiri + 1 :], start=baslik_satiri + 2):
        if not any(h is not None and str(h).strip() != "" for h in ham_satir):
            continue

        kayit: dict[str, Any] = {}
        for col_idx, kolon in enumerate(kolonlar):
            ham_hucre = ham_satir[col_idx] if col_idx < len(ham_satir) else None
            kayit[kolon] = _hucre_degeri_hazirla(
                kolon=kolon,
                ham_deger=ham_hucre,
                sablon_obj=sablon_obj,
                ondalik=ondalik,
                uyarilar=uyarilar,
                satir_no=indeks,
            )

        if len(ham_satir) > len(kolonlar):
            uyarilar.append(f"Satır {indeks} başlık sayısından fazla kolon içeriyor; fazlalıklar yok sayıldı.")

        satirlar.append(kayit)

    return kolonlar, satirlar


def _csv_ayristir(yol: Path, sablon_obj: EslemeSablonu | None) -> dict[str, Any]:
    """CSV veya TSV dosyasını ayrıştırır."""
    uyarilar: list[str] = []
    icerik = _metin_dosyasi_oku(yol)
    if not icerik.strip():
        return {"kolonlar": [], "satirlar": [], "uyarilar": ["Dosya boş."]}

    ayirici = (
        sablon_obj.ayirici
        if sablon_obj is not None and sablon_obj.ayirici in _DESTEKLENEN_AYIRICILAR
        else _ayirici_tespit_et(icerik, yol.suffix.lower())
    )

    okuyucu = csv.reader(icerik.splitlines(), delimiter=ayirici)
    ham_satirlar = [satir for satir in okuyucu]

    baslik_satiri = sablon_obj.baslik_satiri if sablon_obj is not None else 0
    ondalik = (
        sablon_obj.ondalik
        if sablon_obj is not None and sablon_obj.ondalik in _DESTEKLENEN_ONDALIKLAR
        else _ondalik_tespit_et(ham_satirlar[baslik_satiri + 1 :], ayirici)
    )

    kolonlar, satirlar = _satirlari_olustur(ham_satirlar, baslik_satiri, sablon_obj, ondalik, uyarilar)
    return {"kolonlar": kolonlar, "satirlar": satirlar, "uyarilar": uyarilar}


def _xlsx_ayristir(yol: Path, sablon_obj: EslemeSablonu | None) -> dict[str, Any]:
    """XLSX çalışma kitabının aktif sayfasını ayrıştırır."""
    uyarilar: list[str] = []
    kitap = openpyxl.load_workbook(yol, read_only=True, data_only=True)
    try:
        sayfa = kitap.active
        if sayfa is None:
            return {"kolonlar": [], "satirlar": [], "uyarilar": ["XLSX dosyasında aktif sayfa bulunamadı."]}

        ham_satirlar: list[list[Any]] = []
        for idx, satir in enumerate(sayfa.iter_rows(values_only=True)):
            if idx >= _MAKS_XLSX_SATIR:
                raise ValueError(
                    f"XLSX satır sayısı maksimum sınırı ({_MAKS_XLSX_SATIR}) aşıyor."
                )
            ham_satirlar.append(list(satir))
    finally:
        kitap.close()

    if not ham_satirlar:
        return {"kolonlar": [], "satirlar": [], "uyarilar": ["XLSX sayfası boş."]}

    baslik_satiri = sablon_obj.baslik_satiri if sablon_obj is not None else 0
    ondalik = sablon_obj.ondalik if sablon_obj is not None else "."
    kolonlar, satirlar = _satirlari_olustur(ham_satirlar, baslik_satiri, sablon_obj, ondalik, uyarilar)
    return {"kolonlar": kolonlar, "satirlar": satirlar, "uyarilar": uyarilar}


def dosya_ayristir(dosya_yolu: str, sablon: dict[str, Any] | EslemeSablonu | None = None) -> dict[str, Any]:
    """CSV, TSV veya XLSX cihaz dosyasını ayrıştırıp yapılandırılmış veri döner.

    Args:
        dosya_yolu: Okunacak cihaz dosyasının yolu.
        sablon: İsteğe bağlı kolon ve format eşleme şablonu.

    Returns:
        {"kolonlar": [...], "satirlar": [...], "uyarilar": [...]} sözlüğü.
    """
    yol = _yol_guvenligi_kontrol(dosya_yolu)
    if not yol.exists() or not yol.is_file():
        raise FileNotFoundError(f"Dosya bulunamadı: {dosya_yolu}")

    sablon_obj = _sablon_cozumle(sablon)
    uzanti = yol.suffix.lower()

    if uzanti in (".csv", ".tsv", ".txt"):
        return _csv_ayristir(yol, sablon_obj)
    if uzanti in (".xlsx", ".xlsm"):
        return _xlsx_ayristir(yol, sablon_obj)

    raise ValueError(f"Desteklenmeyen dosya uzantısı: '{uzanti}'.")


def _tam_token_var_mi(metin: str, kod: str) -> bool:
    """Metin içinde kodun büyük/küçük harf duyarsız tam token eşleşmesini arar."""
    desen = re.compile(rf"(?<![A-Za-z0-9]){re.escape(kod)}(?![A-Za-z0-9])", re.IGNORECASE)
    return desen.search(metin) is not None


def dosya_deney_esle(dosya_adi: str, satirlar: list[dict[str, Any]], deney_kodlari: list[str]) -> str | None:
    """Dosya adında veya ilk satırlarda deney kodunu deterministik olarak arar.

    Args:
        dosya_adi: Cihaz dosyasının adı veya yolu.
        satirlar: Ayrıştırılmış satır sözlükleri listesi.
        deney_kodlari: Aranacak deney kodları listesi.

    Returns:
        Eşleşen ilk deney kodu veya bulunamazsa None.
    """
    temiz_kodlar = [k.strip() for k in deney_kodlari if isinstance(k, str) and k.strip()]
    if not temiz_kodlar:
        return None

    # Uzun kodları önce kontrol ederek alt-dizge çakışmalarını önle
    sirali_kodlar = sorted(temiz_kodlar, key=len, reverse=True)
    taban_ad = Path(dosya_adi).name if dosya_adi else ""

    for kod in sirali_kodlar:
        if taban_ad and _tam_token_var_mi(taban_ad, kod):
            return kod

    for satir in satirlar[:_ORNEK_SATIR_LIMITI]:
        if not isinstance(satir, dict):
            continue
        for deger in satir.values():
            if deger is None:
                continue
            metin = str(deger)
            for kod in sirali_kodlar:
                if _tam_token_var_mi(metin, kod):
                    return kod

    return None


def _sha256_hesapla(yol: Path) -> tuple[str, int]:
    """Dosyanın SHA-256 özetini ve bayt boyutunu hesaplar."""
    ozet = hashlib.sha256()
    boyut = 0
    with yol.open("rb") as f:
        while True:
            blok = f.read(_KOPYALAMA_BLOK_BOYUTU)
            if not blok:
                break
            ozet.update(blok)
            boyut += len(blok)
    return ozet.hexdigest(), boyut


def ham_veri_kaydet(arsiv_dizini: str, kaynak_dosya: str) -> dict[str, Any]:
    """Ham cihaz dosyasını SHA-256 hash ile atomik ve salt okunur (0o444) arşivler.

    Args:
        arsiv_dizini: Arşiv dosyalarının saklanacağı dizin yolu.
        kaynak_dosya: Arşivlenecek kaynak dosyanın yolu.

    Returns:
        {"dosya": str, "sha256": str, "boyut": int} sözlüğü.
    """
    arsiv_yol = _yol_guvenligi_kontrol(arsiv_dizini)
    kaynak_yol = _yol_guvenligi_kontrol(kaynak_dosya)

    if not kaynak_yol.exists() or not kaynak_yol.is_file():
        raise FileNotFoundError(f"Kaynak dosya bulunamadı: {kaynak_dosya}")

    os.makedirs(arsiv_yol, mode=0o700, exist_ok=True)
    os.chmod(arsiv_yol, 0o700)
    sha256_hex, boyut = _sha256_hesapla(kaynak_yol)

    guvenli_ad = re.sub(r"[^A-Za-z0-9._-]", "_", kaynak_yol.name)
    hedef_yol = arsiv_yol / f"{sha256_hex[:12]}_{guvenli_ad}"

    if hedef_yol.exists():
        if ham_veri_dogrula(str(hedef_yol), sha256_hex):
            return {"dosya": str(hedef_yol), "sha256": sha256_hex, "boyut": boyut}
        raise FileExistsError(f"Arşiv dosyası çakışması ve bütünlük uyuşmazlığı: {hedef_yol}")

    gecici_yol: Path | None = None
    try:
        with tempfile.NamedTemporaryFile(dir=arsiv_yol, prefix=".tmp_raw_", delete=False) as tmp:
            gecici_yol = Path(tmp.name)
            with kaynak_yol.open("rb") as src:
                while True:
                    blok = src.read(_KOPYALAMA_BLOK_BOYUTU)
                    if not blok:
                        break
                    tmp.write(blok)
            tmp.flush()
            os.fsync(tmp.fileno())

        os.chmod(gecici_yol, 0o444)
        os.replace(gecici_yol, hedef_yol)
        gecici_yol = None
    finally:
        if gecici_yol is not None and gecici_yol.exists():
            try:
                os.chmod(gecici_yol, 0o600)
                gecici_yol.unlink()
            except OSError:
                pass

    return {"dosya": str(hedef_yol), "sha256": sha256_hex, "boyut": boyut}


def ham_veri_dogrula(arsiv_dosyasi: str, beklenen_sha256: str) -> bool:
    """Arşivlenmiş ham dosyanın SHA-256 bütünlüğünü doğrular."""
    if not isinstance(beklenen_sha256, str) or not beklenen_sha256.strip():
        return False

    try:
        yol = _yol_guvenligi_kontrol(arsiv_dosyasi)
    except ValueError:
        return False

    if not yol.exists() or not yol.is_file():
        return False

    hesaplanan, _ = _sha256_hesapla(yol)
    return hmac.compare_digest(hesaplanan.lower(), beklenen_sha256.strip().lower())
