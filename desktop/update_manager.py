#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
update_manager.py — LabMate Otomatik Güncelleme Yöneticisi
==========================================================

Bu modül, LabMate uygulamasının otomatik güncelleme süreçlerini yönetir.
Google Drive üzerinden güncelleme paketlerini indirir, doğrular ve uygular.

KULLANIM TALİMATLARI
---------------------
Modül, ana uygulamadan aşağıdaki şekilde çağrılabilir::

    from update_manager import (
        versiyon_karsilastir,
        guncelleme_paketi_indir,
        sifre_dogrula,
        guncelleme_yukle,
        geri_al,
        restart_app,
        update_timer_baslat,
    )

    # 1. Versiyon karşılaştırma
    if versiyon_karsilastir("V0.8.2", "V0.9"):
        print("Yeni güncelleme mevcut!")

    # 2. Paket indirme
    def ilerleme(mesaj):
        print(mesaj)
    zip_yolu = guncelleme_paketi_indir(drive_link, hedef_klasor, progress_callback=ilerleme)

    # 3. Şifre doğrulama
    if sifre_dogrula("update.zip", md_icerigi, "gizli_sifre"):
        print("Şifre doğru!")

    # 4. Güncelleme yükleme
    sonuc = guncelleme_yukle(zip_yolu, APP_PATH, "gizli_sifre")
    if sonuc["basarili"]:
        restart_app()

    # 5. Geri alma (hata durumunda)
    geri_al(backup_yolu, APP_PATH)

    # 6. Zamanlayıcı ile otomatik geri alma
    cancel_fn = update_timer_baslat(geri_al_func, timeout_saniye=20)
    # İptal etmek için: cancel_fn()

GÜNCELLEME PAKETİ YAPISI (v0.9)
-------------------------------
Zip dosyasının içinde şu yapı beklenir::

    update_package/
    ├── windows/          # Windows için dosyalar
    │   ├── import.py     # ortak import/sabit katmanı (GÜNCELLENEBİLİR)
    │   ├── core/         # 23 çekirdek modül (GÜNCELLENEBİLİR)
    │   ├── ui/           # HTML/CSS/JS varlıkları (GÜNCELLENEBİLİR)
    │   ├── latex/        # LaTeX editör HTML (GÜNCELLENEBİLİR)
    │   ├── index.html    # ana arayüz (GÜNCELLENEBİLİR)
    │   └── update_manager.py
    ├── linux/            # Linux için dosyalar (aynı yapı)
    ├── macos/            # macOS için dosyalar (aynı yapı)
    ├── update.md         # Güncelleme notları + dosya listesi + şifre hash'i
    └── versiyon.json     # Yeni versiyon bilgisi

    NOT: app0.9.py (37 satır bootstrap) PAKETE DAHİL EDİLMEZ ve
    KorunanDosyalar listesi sayesinde pakette bulunsa bile üzerine yazılmaz.

update.md formatı::

    # LabMate Güncelleme Paketi v0.9.0
    ## Changelog
    - Faz 5: güncelleme motoru v0.9
    - Staged update: UI'da anlık reload, Python'da restart
    ## Dosyalar
    - import.py
    - core
    - ui
    - latex
    - update_manager.py
    ## HASH:sha256:e0ac3f63...

    Format kuralları:
    - "## Dosyalar" başlığı altında her satıra bir dosya yolu (göreceli, platform klasörüne göre)
    - Yollar "/" veya "\\" ile ayrılabilir (platform bağımsız)
    - Klasör belirtilirse o klasörün altındaki TÜM dosyalar güncellenir (recursive)
    - Liste boşsa → tüm dosyalar güncellenir (backward uyumluluk)
    - "## HASH:" satırı şifre doğrulaması için ("## " öneki kabul edilir)
    - "## Changelog" insanca notlar için
    - app0.9.py, 0.8.2/, projects/, uploads/ etc. korunan listededir;
      "## Dosyalar"da listelense bile ATLANIR

versiyon.json formatı::

    {"versiyon": "V0.9", "tarih": "2026-09-23", "platform": "all"}

KORUNAN DOSYALAR
----------------
Güncelleme sırasında şu dosya/klasörler ASLA üzerine yazılmaz:
- app0.9.py (v0.9 bootstrap — KORUNAN; import.py/core/ui güncellenebilir)
- 0.8.2/ (legacy monolit kod — geri dönüş referansı)
- ayarlar.json (kullanıcı ayarları)
- projects/ (proje verileri)
- uploads/ (yüklenen dosyalar)
- whisper_model/ (AI model cache)
- tables/ (tablo şablonları)
- .git/ (depo geçmişi)
- token.json / credentials.json / internal_credentials.json (OAuth)
- encryption anahtarları
"""

import hashlib
import json
import os
import platform
import re
import shutil
import subprocess
import sys
import tempfile
import time
import tarfile
import zipfile
from datetime import datetime
from pathlib import Path
from typing import Callable, Dict, List, Optional, Tuple

# ══════════════════════════════════════════════════════════════════════════════
#  SABİTLER
# ══════════════════════════════════════════════════════════════════════════════

# Path traversal saldırılarına karşı koruma deseni
_UNSAFE_PATH_CHARS = re.compile(r'[/\\\x00\r\n\t]')
_DOUBLE_DOT = ".."

# Korumalı dosya ve klasör isimleri (küçük harfe çevirerek karşılaştırma)
KORUNAN_DOSYALAR: List[str] = [
    "app0.9.py",
    "ayarlar.json",
    "token.json",
    "credentials.json",
    "internal_credentials.json",
    "encryption.key",
    "encryption.key.pub",
]

KORUNAN_KLASORLER: List[str] = [
    "projects",
    "uploads",
    "whisper_model",
    "tables",
    ".git",
    "0.8.2",  # legacy monolit — geri dönüş referansı, asla silinmez/üzerine yazılmaz
]

# Platform klasör eşlemesi
PLATFORM_MAP: Dict[str, List[str]] = {
    "win32":  ["windows", "win"],
    "linux":  ["linux"],
    "darwin": ["macos", "mac", "darwin"],
}


# ══════════════════════════════════════════════════════════════════════════════
#  YARDIMCI FONKSİYONLAR
# ══════════════════════════════════════════════════════════════════════════════

def _log(mesaj: str) -> None:
    """Konsola zaman damgalı log yazdırır."""
    zaman = datetime.now().strftime("%H:%M:%S")
    print(f"[{zaman}] [UPDATE] {mesaj}")


def _temizle_yol(yol: str) -> str:
    """
    Yol üzerindeki path traversal saldırılarını temizler.
    '../' ve mutlak yolları engeller.

    Args:
        yol: Temizlenecek dosya yolu

    Returns:
        Güvenli, göreli yol

    Raises:
        ValueError: Tehlikeli yol tespit edilirse
    """
    if not yol or not isinstance(yol, str):
        raise ValueError("Boş veya geçersiz yol")

    # Null byte temizliği
    yol = yol.replace("\x00", "")

    # '..' kontrolü
    if _DOUBLE_DOT in yol:
        raise ValueError(f"Path traversal engellendi: {yol}")

    # Tehlikeli karakterleri temizle
    yol = _UNSAFE_PATH_CHARS.sub("_", yol)

    # Başındaki ve sonundaki tehlikeli karakterleri temizle
    yol = yol.strip(". /\\:")
    if not yol:
        raise ValueError("Yol temizlendikten sonra boş kaldı")

    return yol


def _korunmali_mi(dosya_yolu: str) -> bool:
    """
    Verilen dosya yolunun korunan dosyalar listesinde olup olmadığını kontrol eder.
    Hem dosya adı hem de tam yol üzerinden kontrol yapar.

    Args:
        dosya_yolu: Kontrol edilecek dosya yolu

    Returns:
        Dosya korunuyorsa True
    """
    yol = Path(dosya_yolu)
    dosya_adi = yol.name.lower()

    # Dosya adı kontrolü
    if dosya_adi in [k.lower() for k in KORUNAN_DOSYALAR]:
        return True

    # Klasör yolu kontrolü — yolun herhangi bir parçası korunan klasör mü?
    parcalar = [p.lower() for p in yol.parts]
    for korunan_kl in KORUNAN_KLASORLER:
        if korunan_kl.lower() in parcalar:
            return True

    return False


def _dosya_turu(goreli_yol: str) -> str:
    """
    Kopyalanan göreceli dosya yolunun staged update kategorisini belirler.

    Kategoriler:
    - "ui":     ui/, latex/ klasörleri, index.html veya HTML/CSS/JS dosyaları
               → güncelleme sonrası web_view.reload() tetikler (restartsız)
    - "python": import.py, core/ ve diğer .py dosyaları
               → değişiklik ancak restart ile etkinleşir
    - "diger":  diğer varlıklar (assets, görsel vb.)

    Args:
        goreli_yol: Paket içine göre göreceli dosya yolu

    Returns:
        "ui" | "python" | "diger"

    Examples:
        >>> _dosya_turu("ui/panel.html")
        'ui'
        >>> _dosya_turu("core/window.py")
        'python'
    """
    yol = goreli_yol.replace("\\", "/").lower().lstrip("/")
    ilk_parca = yol.split("/", 1)[0]

    if ilk_parca in ("ui", "latex") or yol == "index.html" \
            or yol.endswith((".html", ".htm", ".css", ".js")):
        return "ui"
    if yol.endswith(".py"):
        return "python"
    return "diger"


def _bayrak_guncelle(bayraklar: Dict[str, bool], goreli_yol: str) -> None:
    """
    Kopyalanan bir dosyaya göre staged update bayraklarını günceller.

    Args:
        bayraklar: {"ui_changed": bool, "python_changed": bool} sözlüğü (yerinde güncellenir)
        goreli_yol: Kopyalanan dosyanın göreceli yolu

    Examples:
        >>> b = {"ui_changed": False, "python_changed": False}
        >>> _bayrak_guncelle(b, "index.html"); b
        {'ui_changed': True, 'python_changed': False}
    """
    tur = _dosya_turu(goreli_yol)
    if tur == "ui":
        bayraklar["ui_changed"] = True
    elif tur == "python":
        bayraklar["python_changed"] = True


def _tar_olcegimi(dosya_yolu: str) -> bool:
    """Dosyanın gzip sıkıştırılmış tar olup olmadığını kontrol eder."""
    return dosya_yolu.lower().endswith(('.tar.gz', '.tgz'))


def _paket_olcegini_ac(dosya_yolu: str, hedef_dizin: str) -> List[str]:
    """
    zip veya tar.gz paketini hedef_dizin'e çıkarır ve içindeki dosya isimlerini döndürür.
    Path traversal ve symlink koruması uygular.

    Args:
        dosya_yolu: Çıkarılacak paket dosyası
        hedef_dizin: Çıkarma hedefi

    Returns:
        Paket içindeki dosya yollarının listesi

    Raises:
        RuntimeError: Güvenlik ihlali tespit edilirse
        ValueError: Desteklenmeyen paket formatı ise
    """
    if zipfile.is_zipfile(dosya_yolu):
        return _paket_olcegini_ac_zip(dosya_yolu, hedef_dizin)
    elif _tar_olcegimi(dosya_yolu):
        return _paket_olcegini_ac_tar(dosya_yolu, hedef_dizin)
    else:
        raise ValueError(f"Desteklenmeyen paket formatı: {dosya_yolu}")


def _paket_olcegini_ac_zip(dosya_yolu: str, hedef_dizin: str) -> List[str]:
    """
    Zip paketini hedef_dizin'e çıkarır ve içindeki dosya isimlerini döndürür.
    Path traversal ve symlink koruması uygular.
    """
    try:
        with zipfile.ZipFile(dosya_yolu, 'r') as zf:
            # Symlink ve zip slip kontrolü
            for uyeler in zf.infolist():
                # ZipInfo.is_symlink() her sürümde yok → Unix mode bit maskesi
                unix_mode = uyeler.external_attr >> 16
                if unix_mode and (unix_mode & 0o170000) == 0o120000:
                    raise RuntimeError(f"Symlink attack engellendi: {uyeler.filename}")
                hedef = os.path.join(hedef_dizin, uyeler.filename)
                hedef_abs = os.path.realpath(hedef)
                gecici_abs = os.path.realpath(hedef_dizin)
                if os.path.commonpath([hedef_abs, gecici_abs]) != gecici_abs:
                    raise RuntimeError(
                        f"Zip slip vulnerability engellendi: {uyeler.filename}"
                    )
            zf.extractall(hedef_dizin)
            return zf.namelist()
    except zipfile.BadZipFile as e:
        raise RuntimeError(f"Zip açılamadı: {e}")


def _paket_olcegini_ac_tar(dosya_yolu: str, hedef_dizin: str) -> List[str]:
    """
    Tar/tar.gz paketini hedef_dizin'e çıkarır ve içindeki dosya isimlerini döndürür.
    Path traversal ve symlink koruması uygular.
    """
    try:
        with tarfile.open(dosya_yolu, 'r:*') as tf:
            dosya_isimleri = tf.getnames()

            # Symlink ve path traversal kontrolü
            for uyeler in tf.getmembers():
                # Symlink kontrolü
                if uyeler.issym() or uyeler.islnk():
                    raise RuntimeError(
                        f"Symlink/hardlink attack engellendi: {uyeler.name}"
                    )
                # Path traversal kontrolü
                hedef = os.path.join(hedef_dizin, uyeler.name)
                hedef_abs = os.path.realpath(hedef)
                gecici_abs = os.path.realpath(hedef_dizin)
                if os.path.commonpath([hedef_abs, gecici_abs]) != gecici_abs:
                    raise RuntimeError(
                        f"Tar path traversal vulnerability engellendi: {uyeler.name}"
                    )

            tf.extractall(hedef_dizin)
            return dosya_isimleri
    except tarfile.TarError as e:
        raise RuntimeError(f"Tar açılamadı: {e}")


def _paket_olcegini_ac_tar_sadece_oku(dosya_yolu: str) -> List[str]:
    """
    Tar/tar.gz paketini açmadan sadece dosya isimlerini okur.
    Güvenlik kontrolü ve çıkarma yapmaz.
    """
    try:
        with tarfile.open(dosya_yolu, 'r:*') as tf:
            return tf.getnames()
    except tarfile.TarError as e:
        raise RuntimeError(f"Tar okunamadı: {e}")


def _dosyalari_kopyala(
    kaynak_kok: str,
    hedef_kok: str,
    dosya_listesi: Optional[List[str]] = None
) -> int:
    """
    Belirli dosyaları veya tümünü bir dizinden diğerine kopyalar.

    Args:
        kaynak_kok: Kaynak dizin kökü
        hedef_kok: Hedef dizin kökü
        dosya_listesi: Kopyalanacak dosya yolları (göreceli). None ise tüm dosyaları kopyalar.

    Returns:
        Kopyalanan dosya sayısı
    """
    kopyalanan = 0

    if dosya_listesi:
        # Belirli dosyaları kopyala
        for dosya_yolu in dosya_listesi:
            goreli = dosya_yolu.replace("\\", "/").strip("/")
            kaynak = os.path.join(kaynak_kok, goreli)
            hedef = os.path.join(hedef_kok, goreli)

            # Path traversal koruması
            try:
                _temizle_yol(goreli)
            except ValueError:
                continue

            hedef_abs = os.path.realpath(hedef)
            hedef_kok_abs = os.path.realpath(hedef_kok)
            if os.path.commonpath([hedef_abs, hedef_kok_abs]) != hedef_kok_abs:
                continue

            if os.path.exists(kaynak):
                try:
                    os.makedirs(os.path.dirname(hedef), exist_ok=True)
                    if os.path.isfile(kaynak):
                        shutil.copy2(kaynak, hedef)
                        kopyalanan += 1
                    elif os.path.isdir(kaynak):
                        shutil.copytree(kaynak, hedef, dirs_exist_ok=True)
                        kopyalanan += 1
                except Exception:
                    pass
    else:
        # Tüm dosyaları kopyala
        for kok, _, dosyalar in os.walk(kaynak_kok):
            for dosya in dosyalar:
                kaynak = os.path.join(kok, dosya)
                goreli = os.path.relpath(kaynak, kaynak_kok)
                hedef = os.path.join(hedef_kok, goreli)

                hedef_abs = os.path.realpath(hedef)
                hedef_kok_abs = os.path.realpath(hedef_kok)
                if os.path.commonpath([hedef_abs, hedef_kok_abs]) != hedef_kok_abs:
                    continue

                try:
                    os.makedirs(os.path.dirname(hedef), exist_ok=True)
                    shutil.copy2(kaynak, hedef)
                    kopyalanan += 1
                except Exception:
                    pass

    return kopyalanan


def update_md_dosyalari_oku(md_icerigi: str) -> List[str]:
    """
    update.md içindeki '## Dosyalar' bölümünü okur ve güncellenecek
    dosya yollarının listesini döndürür.

    Args:
        md_icerigi: update.md dosyasının ham metni

    Returns:
        Güncellenecek dosya yollarının listesi (göreceli yollar)
        Liste boşsa → tüm dosyaları güncelle (backward uyumluluk)

    Examples:
        >>> md = "# Güncelleme\\n## Dosyalar\\n- app.py\\n- assets/theme.css\\n## HASH:sha256:abc"
        >>> update_md_dosyalari_oku(md)
        ['app.py', 'assets/theme.css']
    """
    dosyalar = []
    dosyalar_bolumu = False

    for satir in md_icerigi.splitlines():
        satir = satir.strip()

        # Dosyalar bölümüne gir
        if satir.lower() in ("## dosyalar", "## files", "## dosyalar:"):
            dosyalar_bolumu = True
            continue

        # Başka bir bölüme gir (hash, changelog vb.)
        if satir.startswith("## ") and dosyalar_bolumu:
            break

        # HASH satırı — bölümü sonlandır ("HASH:" veya "## HASH:")
        if satir.lstrip("#").strip().upper().startswith("HASH:"):
            break

        # Dosya satırı
        if dosyalar_bolumu and satir and not satir.startswith("#") and not satir.startswith("-"):
            dosyalar.append(satir.strip())
        elif dosyalar_bolumu and satir.startswith("- ") and not satir.startswith("---"):
            dosya = satir[2:].strip()
            if dosya:
                dosyalar.append(dosya)

    return dosyalar


def _surum_sayisal(surum_str: str) -> Tuple[int, ...]:
    """
    Versiyon stringini sayısal tuple'a dönüştürür.
    'V0.6' -> (0, 6), '0.7.0' -> (0, 7, 0)

    Args:
        surum_str: Versiyon stringi (V öneki varsa kaldırılır)

    Returns:
        Sayısal tuple (karşılaştırma için)
    """
    if not surum_str:
        return (0,)

    # 'V' veya 'v' önekini kaldır
    temiz = str(surum_str).strip()
    if temiz and temiz[0].upper() == "V":
        temiz = temiz[1:]

    # Nokta veya tire ile ayır
    parcalar = re.split(r'[.\-]', temiz)

    sayisal = []
    for p in parcalar:
        p = p.strip()
        if not p:
            continue
        try:
            sayisal.append(int(p))
        except ValueError:
            # Sayısal olmayan kısımları atla
            continue

    return tuple(sayisal) if sayisal else (0,)


# ══════════════════════════════════════════════════════════════════════════════
#  1. VERSİYON KARŞILAŞTIRMA
# ══════════════════════════════════════════════════════════════════════════════

def versiyon_karsilastir(local_ver: str, remote_ver: str) -> bool:
    """
    İki versiyon stringini karşılaştırır. remote > local ise True döndürür.

    Versiyon formatları:
    - 'V0.6', '0.7.0', 'v1.2.3-beta' gibi formatları destekler
    - 'V' öneki yok sayılır
    - Sayısal olmayan kısımlar (beta, rc vb.) dikkate alınmaz

    Args:
        local_ver: Mevcut yerel versiyon (örn: 'V0.6')
        remote_ver: Karşılaştırılacak uzaktaki versiyon (örn: 'V0.7')

    Returns:
        remote > local ise True, aksi halde False

    Examples:
        >>> versiyon_karsilastir("V0.6", "V0.7")
        True
        >>> versiyon_karsilastir("V0.7", "V0.6")
        False
        >>> versiyon_karsilastir("V0.6", "V0.6")
        False
        >>> versiyon_karsilastir("V0.6", "V0.7.1")
        True
    """
    try:
        yerel = _surum_sayisal(local_ver)
        uzak = _surum_sayisal(remote_ver)
    except Exception as e:
        _log(f"Versiyon karşılaştırma hatası: {e}")
        return False

    return uzak > yerel


# ══════════════════════════════════════════════════════════════════════════════
#  2. GÜNCELLEME PAKETİ İNDİRME
# ══════════════════════════════════════════════════════════════════════════════

def _google_drive_bilgi_coz(link: str) -> Tuple[Optional[str], bool]:
    """
    Google Drive linkinden dosya veya klasör ID'sini ve türünü çıkarır.

    Desteklenen formatlar:
    - Klasör:
      - https://drive.google.com/drive/folders/ID
      - https://drive.google.com/drive/u/0/folders/ID
    - Dosya:
      - https://drive.google.com/file/d/ID/view
      - https://drive.google.com/uc?id=ID
      - https://drive.google.com/open?id=ID
      - Doğrudan ID string'i (alfanumerik)

    Args:
        link: Google Drive paylaşım linki veya ID'si

    Returns:
        (file_or_folder_id, is_folder): ID veya None, ve klasör mü (bool)
    """
    if not link or not isinstance(link, str):
        return None, False

    link = link.strip()

    # 1. Klasör linki kontrolü: /drive/folders/ID veya /folders/ID
    eslesme = re.search(r'/folders/([a-zA-Z0-9_-]+)', link)
    if eslesme:
        return eslesme.group(1), True

    # 2. Dosya linki kontrolü: /file/d/ID
    eslesme = re.search(r'/file/d/([a-zA-Z0-9_-]+)', link)
    if eslesme:
        return eslesme.group(1), False

    # 3. Parametre bazlı linkler: ?id=ID veya &id=ID
    eslesme = re.search(r'[?&]id=([a-zA-Z0-9_-]+)', link)
    if eslesme:
        is_f = "folder" in link.lower()
        return eslesme.group(1), is_f

    # 4. Doğrudan tekil ID string'i (URL değilse)
    if not link.startswith("http://") and not link.startswith("https://") and "/" not in link:
        if re.match(r'^[a-zA-Z0-9_-]+$', link):
            return link, False

    return None, False


def _google_drive_id_coz(link: str) -> Optional[str]:
    """
    Google Drive linkinden dosya/klasör ID'sini çıkarır (Geriye dönük uyumluluk).

    Desteklenen formatlar:
    - https://drive.google.com/drive/folders/ID?usp=sharing
    - https://drive.google.com/drive/u/0/folders/ID?usp=sharing
    - https://drive.google.com/file/d/ID/view
    - https://drive.google.com/uc?id=ID
    - https://drive.google.com/open?id=ID

    Args:
        link: Google Drive paylaşım linki

    Returns:
        Dosya/klasör ID'si veya None
    """
    item_id, _ = _google_drive_bilgi_coz(link)
    return item_id


def guncelleme_paketi_indir(
    drive_link: str,
    hedef_klasor: str,
    progress_callback: Optional[Callable[[str], None]] = None
) -> str:
    """
    Google Drive paylaşıma linkinden güncelleme zip/tar dosyasını indirir.

    gdown kütüphanesini lazy import eder — kurulumu yoksa otomatik yükler (kaynak modda).
    Klasör linki verilirse gdown.download_folder ile klasördeki arşiv dosyasını indirir.
    Dosya linki verilirse gdown.download ile doğrudan dosyayı indirir.

    Args:
        drive_link: Google Drive paylaşım linki
        hedef_klasor: İndirme dizininin tam yolu
        progress_callback: İlerleme mesajları için callback fonksiyonu

    Returns:
        İndirilen zip/tar dosyasının tam yolu

    Raises:
        ConnectionError: Google Drive'a bağlanılamazsa
        FileNotFoundError: İndirme başarısız olursa
        RuntimeError: gdown kütüphanesi yüklenemezse
    """
    def _bildir(mesaj: str):
        _log(mesaj)
        if progress_callback:
            try:
                progress_callback(mesaj)
            except Exception:
                pass

    # gdown lazy import
    try:
        import gdown
    except ImportError:
        if getattr(sys, "frozen", False):
            hata_msg = "sys.frozen aktif: Paket/EXE modunda pip install çalıştırılamaz. gdown bulunamadı."
            _log(hata_msg)
            raise RuntimeError(hata_msg)
        _bildir("gdown kütüphanesi bulunamadı, yükleniyor...")
        try:
            subprocess.check_call(
                [sys.executable, "-m", "pip", "install", "gdown", "-q"],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                timeout=60,
            )
            import gdown
            _bildir("gdown başarıyla yüklendi.")
        except Exception as e:
            raise RuntimeError(f"gdown yüklenemedi: {e}") from e

    # Hedef dizini oluştur
    os.makedirs(hedef_klasor, exist_ok=True)

    # Google Drive ID ve tür bilgisini çöz
    item_id, is_folder = _google_drive_bilgi_coz(drive_link)

    try:
        if is_folder or (drive_link and "folder" in drive_link.lower()):
            # Klasör linki — gdown.download_folder çağır
            _bildir("Klasör linki algılandı, klasör içeriği indiriliyor...")
            folder_url = f"https://drive.google.com/drive/folders/{item_id}" if item_id else drive_link
            gdown.download_folder(
                url=folder_url,
                output=hedef_klasor,
                quiet=False,
                remaining_ok=True,
            )

            # İndirilen zip/tar dosyalarını bul
            arsiv_dosyalari = [
                os.path.join(hedef_klasor, f)
                for f in os.listdir(hedef_klasor)
                if f.lower().endswith((".zip", ".tar.gz", ".tgz"))
            ]

            if not arsiv_dosyalari:
                raise FileNotFoundError("Klasörde arşiv (.zip, .tar.gz) dosyası bulunamadı")

            # En büyük zip/tar dosyasını seç (muhtemelen güncelleme paketi)
            en_buyuk = max(arsiv_dosyalari, key=os.path.getsize)
            _bildir(f"Seçilen paket: {os.path.basename(en_buyuk)} "
                    f"({os.path.getsize(en_buyuk) / 1024 / 1024:.1f} MB)")
            return en_buyuk
        else:
            # Doğrudan dosya indirme
            cikis_yolu = os.path.join(hedef_klasor, "update_package.zip")
            if item_id:
                _bildir(f"Google Drive dosya ID: {item_id} — indiriliyor...")
                gdown.download(id=item_id, output=cikis_yolu, quiet=False, fuzzy=True)
            else:
                _bildir("Google Drive linki indiriliyor...")
                gdown.download(url=drive_link, output=cikis_yolu, quiet=False, fuzzy=True)

            if not os.path.exists(cikis_yolu) or os.path.getsize(cikis_yolu) == 0:
                raise FileNotFoundError("İndirilen dosya boş veya mevcut değil")

            _bildir(f"İndirme tamamlandı: {cikis_yolu}")
            return cikis_yolu

    except FileNotFoundError:
        raise
    except Exception as e:
        raise FileNotFoundError(f"Google Drive indirme hatası: {e}") from e


# ══════════════════════════════════════════════════════════════════════════════
#  3. ŞİFRE DOĞRULAMA
# ══════════════════════════════════════════════════════════════════════════════

def sifre_dogrula(zip_adi: str, update_md_icerigi: str, girilen_sifre: str) -> bool:
    """
    update.md içindeki şifre hash'ini doğrular.

    update.md formatı şu şekilde olmalıdır::

        # Güncelleme Notları
        ...
        ---
        HASH:sha256:<hex_deger>

    SHA256 hash karşılaştırması yapar.
    Salt kullanılmaz — sadece şifrenin kendisi hash'lenir.

    Args:
        zip_adi: Zip dosyasının adı (loglama için)
        update_md_icerigi: update.md dosyasınınham metni
        girilen_sifre: Kullanıcının girdiği şifre

    Returns:
        Şifre doğru ise True, yanlış ise False

    Examples:
        >>> md = "Güncelleme notları\\n---\\nHASH:sha256:5e884898da..."
        >>> sifre_dogrula("update.zip", md, "password123")
        True/False
    """
    if not update_md_icerigi or not girilen_sifre:
        _log("Şifre doğrulama: boş parametre")
        return False

    try:
        # HASH satırını bul — "HASH:" veya "## HASH:" öneklerini kabul et
        hash_satiri = None
        for satir in update_md_icerigi.splitlines():
            satir_temiz = satir.strip()
            # Başındaki '#' karakterlerini temizle ("## HASH:" → "HASH:")
            satir_temiz = satir_temiz.lstrip("#").strip()
            if satir_temiz.upper().startswith("HASH:"):
                hash_satiri = satir_temiz
                break

        if not hash_satiri:
            _log(f"{zip_adi}: update.md içinde HASH satırı bulunamadı")
            return False

        # Hash değerini çıkar: HASH:sha256:abcdef...
        hash_parcalari = hash_satiri.split(":", 2)
        if len(hash_parcalari) < 3:
            _log(f"{zip_adi}: Geçersiz hash formatı: {hash_satiri}")
            return False

        algoritma = hash_parcalari[1].lower().strip()
        beklenen_hash = hash_parcalari[2].strip()

        if algoritma != "sha256":
            _log(f"{zip_adi}: Desteklenmeyen hash algoritması: {algoritma}")
            return False

        # Girilen şifrenin hash'ini hesapla
        girilen_hash = hashlib.sha256(girilen_sifre.encode("utf-8")).hexdigest()

        # hmac.compare_digest ile timing attack'e karşı güvenli karşılaştırma
        import hmac
        basarili = hmac.compare_digest(girilen_hash, beklenen_hash)
        if basarili:
            _log(f"{zip_adi}: Şifre doğrulama başarılı")
        else:
            _log(f"{zip_adi}: Yanlış şifre")

        return basarili

    except Exception as e:
        _log(f"{zip_adi}: Şifre doğrulama hatası: {e}")
        return False


# ══════════════════════════════════════════════════════════════════════════════
#  4. GÜNCELLEME YÜKLEME
# ══════════════════════════════════════════════════════════════════════════════

def guncelleme_yukle(
    zip_yolu: str,
    mevcut_app_path: str,
    update_sifresi: str,
    progress_callback: Optional[Callable] = None,
    update_kopya_hedefi: Optional[str] = None
) -> Dict:
    """
    Güncelleme paketini yükler. Ana güncelleme mantığı bu fonksiyonda.

    İşlem adımları:
    1. Zip dosyasını açar
    2. update.md'yi okur ve şifreyi doğrular
    3. update.md'den güncellenecek dosya listesini okur
    4. versiyon.json'ı okur
    5. Mevcut versiyon ile karşılaştırır (daha yeni değilse durur)
    6. Platform klasörünü seçer (Windows/Linux/macOS)
    7. Yedekleme yapar
    8. Dosyaları çıkarır (SADECE update.md'de listelenen dosyalar,
       liste yoksa tüm dosyalar — backward uyumluluk)
       · HTML/UI dosyaları (ui/, latex/, index.html) → "ui_changed" bayrağı
       · Python dosyaları (import.py, core/, *.py) → "python_changed" bayrağı
       · app0.9.py dahil korunan dosyalar ATLANIR
    9. Versiyon bilgisini günceller

    Args:
        zip_yolu: Güncelleme zip dosyasının tam yolu (zip veya tar.gz/tgz)
        mevcut_app_path: Mevcut uygulama dizini (APP_PATH)
        update_sifresi: Güncelleme şifresi (SHA256 hash karşılaştırması için)
        progress_callback: İlerleme mesajları için callback fonksiyonu
                           Yeni imza: progress_callback(percent: int, message: str)
                           Eski imza: progress_callback(message: str) — backward uyumlu
        update_kopya_hedefi: Güncelleme sonrası dosyaların kopyalanacağı dizin
                             (örn: windows/update/ yolu). None ise kopyalama yapılmaz.

    Returns:
        Dict şu alanları içerir:
        - basarili (bool): Güncelleme başarılı mı?
        - mesaj (str): Durum mesajı
        - yeni_versiyon (str): Yüklenen yeni versiyon
        - backup_yolu (str): Yedekleme dizininin yolu (başarısızsa geri alma için)
        - hata (str): Hata mesajı (başarısızsa)
        - ui_changed (bool): HTML/UI dosyası (ui/, latex/, index.html, .html/.css/.js)
                             kopyalandıysa True → arayüz web_view.reload() ile
                             restartsız yenilenebilir
        - python_changed (bool): Python modülü (.py) kopyalandıysa True →
                             değişiklik restart ile etkinleşir

    Examples:
        >>> sonuc = guncelleme_yukle("/tmp/update.zip", APP_PATH, "sifre123")
        >>> if sonuc["basarili"]:
        ...     if sonuc.get("ui_changed"):
        ...         main_window.web_view.reload()   # anlık UI yenileme
        ...     if sonuc.get("python_changed"):
        ...         restart_app()                   # Python restart gerekir
    """
    def _bildir(mesaj: str, percent: int = None):
        _log(mesaj)
        if progress_callback:
            if percent is not None:
                try:
                    progress_callback(percent, mesaj)
                except TypeError:
                    # Eski string-only callback'ler için backward uyumluluk
                    progress_callback(mesaj)
            else:
                try:
                    progress_callback(mesaj)
                except TypeError:
                    pass

    varsayilan_sonuc = {
        "basarili": False,
        "mesaj": "",
        "yeni_versiyon": "",
        "backup_yolu": "",
        "hata": "",
        "ui_changed": False,
        "python_changed": False,
    }

    # ── Adım 1: Paket dosyasını kontrol et ──────────────────────────────────
    _bildir("Adım 1/9: Paket dosyası kontrol ediliyor...", 5)

    if not os.path.exists(zip_yolu):
        return {**varsayilan_sonuc, "hata": f"Paket dosyası bulunamadı: {zip_yolu}"}

    if not (zipfile.is_zipfile(zip_yolu) or _tar_olcegimi(zip_yolu)):
        return {**varsayilan_sonuc, "hata": f"Geçersiz paket dosyası (zip veya tar.gz desteklenir): {zip_yolu}"}

    # Paket içeriğini oku (zip veya tar.gz)
    try:
        if _tar_olcegimi(zip_yolu):
            zip_icerik = _paket_olcegini_ac_tar_sadece_oku(zip_yolu)
            _paket_turu = "tar.gz"
        else:
            with zipfile.ZipFile(zip_yolu, 'r') as zf:
                zip_icerik = zf.namelist()
            _paket_turu = "zip"
    except Exception as e:
        return {**varsayilan_sonuc, "hata": f"Paket açılamadı: {e}"}

    _bildir(f"Paket ({_paket_turu}) içinde {len(zip_icerik)} dosya bulundu.")

    # Paket bomb kontrolü (zip ve tar.gz için)
    MAKS_TOPLAM_BOYUT = 2 * 1024 * 1024 * 1024  # 2 GB
    MAKS_DOSYA_SAYISI = 10000
    MAKS_TEK_DOSYA = 500 * 1024 * 1024  # 500 MB

    if _paket_turu == "zip":
        try:
            with zipfile.ZipFile(zip_yolu, 'r') as zf_test:
                toplam_boyut = 0
                dosya_sayisi = 0
                for bilgi in zf_test.infolist():
                    toplam_boyut += bilgi.file_size
                    dosya_sayisi += 1
                    if bilgi.file_size > MAKS_TEK_DOSYA:
                        return {**varsayilan_sonuc, "hata": f"Paket bomb: {bilgi.filename} çok büyük"}
                if toplam_boyut > MAKS_TOPLAM_BOYUT:
                    return {**varsayilan_sonuc, "hata": f"Paket bomb: Toplam boyut çok büyük ({toplam_boyut / 1024 / 1024:.0f} MB)"}
                if dosya_sayisi > MAKS_DOSYA_SAYISI:
                    return {**varsayilan_sonuc, "hata": f"Paket bomb: Çok fazla dosya ({dosya_sayisi})"}
        except zipfile.BadZipFile:
            return {**varsayilan_sonuc, "hata": f"Paket bomb kontrolü başarısız: Zip dosyası okunamadı"}
    elif _paket_turu == "tar.gz":
        try:
            with tarfile.open(zip_yolu, 'r:*') as tf_test:
                toplam_boyut = 0
                dosya_sayisi = 0
                for bilgi in tf_test.getmembers():
                    toplam_boyut += bilgi.size
                    dosya_sayisi += 1
                    if bilgi.size > MAKS_TEK_DOSYA:
                        return {**varsayilan_sonuc, "hata": f"Paket bomb: {bilgi.name} çok büyük"}
                if toplam_boyut > MAKS_TOPLAM_BOYUT:
                    return {**varsayilan_sonuc, "hata": f"Paket bomb: Toplam boyut çok büyük ({toplam_boyut / 1024 / 1024:.0f} MB)"}
                if dosya_sayisi > MAKS_DOSYA_SAYISI:
                    return {**varsayilan_sonuc, "hata": f"Paket bomb: Çok fazla dosya ({dosya_sayisi})"}
        except tarfile.TarError:
            return {**varsayilan_sonuc, "hata": f"Paket bomb kontrolü başarısız: Tar dosyası okunamadı"}

    # Geçici dizinde çalış
    with tempfile.TemporaryDirectory(prefix="labmate_update_") as gecici_dizin:
        try:
            # Varsayılan: tüm dosyaları güncelle (backward uyumluluk)
            guncellenecek_dosyalar: List[str] = []
            # Paketi geçici dizine çıkar
            _bildir("Adım 2/9: Paket dosyası çıkarılıyor...", 15)
            if _paket_turu == "tar.gz":
                cikarilan = _paket_olcegini_ac_tar(zip_yolu, gecici_dizin)
                _bildir(f"Tar.gz paketinden {len(cikarilan)} dosya çıkarıldı.")
            else:
                cikarilan = _paket_olcegini_ac_zip(zip_yolu, gecici_dizin)
                _bildir(f"Zip paketinden {len(cikarilan)} dosya çıkarıldı.")

            # ── Adım 3: update.md oku ve şifre doğrula ────────────────────
            _bildir("Adım 3/9: update.md okunuyor...", 25)
            update_md_yolu = os.path.join(gecici_dizin, "update.md")
            if not os.path.exists(update_md_yolu):
                # Zip içinde klasör olabilir, recursive ara
                for kok, _, dosyalar in os.walk(gecici_dizin):
                    if "update.md" in dosyalar:
                        update_md_yolu = os.path.join(kok, "update.md")
                        break

            if os.path.exists(update_md_yolu):
                with open(update_md_yolu, "r", encoding="utf-8") as f:
                    md_icerik = f.read()

                if not sifre_dogrula(os.path.basename(zip_yolu), md_icerik, update_sifresi):
                    return {**varsayilan_sonuc, "hata": "Şifre doğrulama başarısız!"}
                _bildir("Şifre doğrulama başarılı.")

                # Dosya listesini oku (update.md'den)
                guncellenecek_dosyalar = update_md_dosyalari_oku(md_icerik)
                if guncellenecek_dosyalar:
                    _bildir(f"update.md'de {len(guncellenecek_dosyalar)} dosya/dosya listelendi.")
                else:
                    _bildir("update.md'de dosya listesi yok, tüm dosyalar güncellenecek.")
            else:
                return {**varsayilan_sonuc, "hata": "update.md bulunamadı — güncelleme iptal edildi. Güvenlik nedeniyle devam edilemez."}

            # ── Adım 4: versiyon.json oku ─────────────────────────────────
            _bildir("Adım 4/9: versiyon.json okunuyor...", 30)
            versiyon_yolu = os.path.join(gecici_dizin, "versiyon.json")
            if not os.path.exists(versiyon_yolu):
                for kok, _, dosyalar in os.walk(gecici_dizin):
                    if "versiyon.json" in dosyalar:
                        versiyon_yolu = os.path.join(kok, "versiyon.json")
                        break

            yeni_versiyon = ""
            if os.path.exists(versiyon_yolu):
                try:
                    with open(versiyon_yolu, "r", encoding="utf-8") as f:
                        v_veri = json.load(f)
                    yeni_versiyon = v_veri.get("versiyon", "")
                    _bildir(f"Yeni versiyon: {yeni_versiyon}")
                except (json.JSONDecodeError, KeyError) as e:
                    _bildir(f"UYARI: versiyon.json okunamadı: {e}")
            else:
                _bildir("UYARI: versiyon.json bulunamadı, import.py taranıyor...")

            # Fallback: versiyon.json yoksa veya yeni_versiyon boşsa import.py içindeki APP_VERSION regex'ini ara
            if not yeni_versiyon:
                for kok, _, dosyalar in os.walk(gecici_dizin):
                    for aday_dosya in ["import.py", "app0.9.py"]:
                        if aday_dosya in dosyalar:
                            try:
                                with open(os.path.join(kok, aday_dosya), "r", encoding="utf-8") as f:
                                    icerik = f.read()
                                eslesme = re.search(r'APP_VERSION\s*=\s*["\']([^"\']+)["\']', icerik)
                                if eslesme:
                                    yeni_versiyon = eslesme.group(1)
                                    _bildir(f"Yeni versiyon ({aday_dosya}'den bulundu): {yeni_versiyon}")
                                    break
                            except Exception as e:
                                _bildir(f"UYARI: {aday_dosya} okunamadı: {e}")
                    if yeni_versiyon:
                        break

            # ── Adım 5: Versiyon karşılaştırma ─────────────────────────────
            _bildir("Adım 5/9: Versiyon karşılaştırılıyor...", 35)
            if yeni_versiyon:
                # Mevcut versiyonu oku
                mevcut_versiyon = ""
                mevcut_versiyon_yolu = os.path.join(mevcut_app_path, "versiyon.json")
                if os.path.exists(mevcut_versiyon_yolu):
                    try:
                        with open(mevcut_versiyon_yolu, "r", encoding="utf-8") as f:
                            mv = json.load(f)
                        mevcut_versiyon = mv.get("versiyon", "")
                    except Exception:
                        pass

                # Eğer mevcut_versiyon boşsa, import.py veya app0.9.py'den okumayı dene
                if not mevcut_versiyon:
                    for aday_dosya in [
                        os.path.join(mevcut_app_path, "import.py"),
                        os.path.join(mevcut_app_path, "app0.9.py"),
                        os.path.join(mevcut_app_path, "0.8.2", "app0.8.2.py")
                    ]:
                        if os.path.exists(aday_dosya):
                            try:
                                with open(aday_dosya, "r", encoding="utf-8") as f:
                                    icerik = f.read()
                                eslesme = re.search(r'APP_VERSION\s*=\s*["\']([^"\']+)["\']', icerik)
                                if eslesme:
                                    mevcut_versiyon = eslesme.group(1)
                                    break
                            except Exception:
                                pass

                if mevcut_versiyon and not versiyon_karsilastir(mevcut_versiyon, yeni_versiyon):
                    _bildir(f"Mevcut versiyon ({mevcut_versiyon}) zaten yeni "
                            f"veya aynı ({yeni_versiyon}).")
                    return {
                        **varsayilan_sonuc,
                        "mesaj": "Güncelleme gerekli değil — mevcut versiyon zaten güncel.",
                        "yeni_versiyon": yeni_versiyon,
                    }
                _bildir(f"Mevcut: {mevcut_versiyon} → Yeni: {yeni_versiyon}")
            else:
                _bildir("UYARI: Versiyon bilgisi bulunamadı, devam ediliyor...")

            # ── Adım 6: Platform klasörünü seç ────────────────────────────
            _bildir("Adım 6/9: Platform dosyaları seçiliyor...", 40)
            platform_kok = None
            sys_platform = sys.platform
            aday_klasorler = PLATFORM_MAP.get(sys_platform, [])

            # Zip içindeki yapıyı tara
            for uyeler in zip_icerik:
                parcalar = Path(uyeler).parts
                for aday in aday_klasorler:
                    if aday in [p.lower() for p in parcalar]:
                        # Bu klasörün tam yolunu bul
                        idx = [p.lower() for p in parcalar].index(aday)
                        platform_kok = os.path.join(gecici_dizin, *parcalar[:idx + 1])
                        break
                if platform_kok:
                    break

            if not platform_kok or not os.path.isdir(platform_kok):
                # Platform klasörü yoksa zip'in kökünü kullan
                _bildir("Platform klasörü bulunamadı, paket kökü kullanılıyor.")
                platform_kok = gecici_dizin

            _bildir(f"Platform klasörü: {os.path.basename(platform_kok)}")

            # ── Adım 7: Yedekleme yap ──────────────────────────────────────
            _bildir("Adım 7/9: Yedekleme yapılıyor...", 45)
            zaman_damgasi = datetime.now().strftime("%Y%m%d_%H%M%S")
            backup_klasor_adi = f"LabMate_backup_{zaman_damgasi}"
            backup_yolu = os.path.join(
                os.path.dirname(mevcut_app_path), backup_klasor_adi
            )

            try:
                # Yedeklenecek dosyaları topla
                yedeklenecek = []
                for kok, klasorler, dosyalar in os.walk(mevcut_app_path):
                    # venv ve __pycache__ hariç
                    klasorler[:] = [
                        k for k in klasorler
                        if k not in ("venv", "__pycache__", ".git", "LabMate_backup_")
                    ]

                    for dosya in dosyalar:
                        kaynak = os.path.join(kok, dosya)
                        goreli_yol = os.path.relpath(kaynak, mevcut_app_path)
                        hedef = os.path.join(backup_yolu, goreli_yol)
                        yedeklenecek.append((kaynak, hedef))

                # Yedeklemeyi yap
                os.makedirs(backup_yolu, exist_ok=True)
                for kaynak, hedef in yedeklenecek:
                    try:
                        hedef_dizin = os.path.dirname(hedef)
                        os.makedirs(hedef_dizin, exist_ok=True)
                        shutil.copy2(kaynak, hedef)
                    except Exception as e:
                        _bildir(f"UYARI: Yedeklenemedi: {os.path.basename(kaynak)}: {e}")

                _bildir(f"Yedekleme tamamlandı: {backup_yolu}")
                _bildir(f"  → {len(yedeklenecek)} dosya yedeklendi.", 65)

            except Exception as e:
                return {
                    **varsayilan_sonuc,
                    "hata": f"Yedekleme hatası: {e}",
                }

            # ── Adım 8: Dosyaları çıkar ────────────────────────────────────
            _bildir("Adım 8/9: Dosyalar kopyalanıyor...", 65)

            # Platform klasöründeki tüm dosyaları haritalandır
            # {göreceli_yol (forward slash): tam_zip_içi_yol}
            zip_dosyalari: Dict[str, str] = {}
            for kok, _, dosyalar in os.walk(platform_kok):
                for dosya in dosyalar:
                    tam_yol = os.path.join(kok, dosya)
                    goreli = os.path.relpath(tam_yol, platform_kok)
                    zip_dosyalari[goreli.replace(os.sep, "/")] = tam_yol

            kopyalanan = 0
            atlanan = 0
            _toplam_hedef = len(guncellenecek_dosyalar) if guncellenecek_dosyalar else len(zip_dosyalari)

            # Staged update bayrakları — hangi kategori(kiler) kopyalandı?
            bayraklar: Dict[str, bool] = {"ui_changed": False, "python_changed": False}

            if guncellenecek_dosyalar:
                # ══ Dosya listesi modu: SADECE listelenen dosyaları kopyala ══
                _bildir(f"Dosya listesi modu: {len(guncellenecek_dosyalar)} "
                        f"hedef belirlendi.")

                for guncel_dosya in guncellenecek_dosyalar:
                    guncel_dosya_norm = guncel_dosya.replace("\\", "/").strip("/")

                    # Güvenli yol kontrolü
                    try:
                        _temizle_yol(guncel_dosya_norm)
                    except ValueError:
                        _bildir(f"ATLANDI (güvenlik): {guncel_dosya_norm}")
                        atlanan += 1
                        continue

                    # Tam eşleşme kontrolü
                    if guncel_dosya_norm in zip_dosyalari:
                        kaynak = zip_dosyalari[guncel_dosya_norm]
                        if not _korunmali_mi(guncel_dosya_norm):
                            hedef = os.path.join(mevcut_app_path, guncel_dosya_norm)
                            os.makedirs(os.path.dirname(hedef), exist_ok=True)
                            shutil.copy2(kaynak, hedef)
                            kopyalanan += 1
                            _bayrak_guncelle(bayraklar, guncel_dosya_norm)
                            _ilerleme_yuzdesi = 65 + int((kopyalanan / max(_toplam_hedef, 1)) * 25)
                            _bildir(f"Güncellendi: {guncel_dosya_norm}", min(_ilerleme_yuzdesi, 90))
                        else:
                            _bildir(f"ATLANDI (korunan): {guncel_dosya_norm}")
                            atlanan += 1
                    else:
                        # Klasör yolu olabilir — prefix eşleşmesi ile ara
                        eslesen = [
                            (yol, kaynak)
                            for yol, kaynak in zip_dosyalari.items()
                            if yol.startswith(guncel_dosya_norm + "/")
                            or yol == guncel_dosya_norm
                        ]
                        if eslesen:
                            for yol, kaynak in eslesen:
                                if not _korunmali_mi(yol):
                                    hedef = os.path.join(mevcut_app_path, yol)
                                    os.makedirs(os.path.dirname(hedef), exist_ok=True)
                                    shutil.copy2(kaynak, hedef)
                                    kopyalanan += 1
                                    _bayrak_guncelle(bayraklar, yol)
                                    _ilerleme_yuzdesi = 65 + int((kopyalanan / max(_toplam_hedef, 1)) * 25)
                                    _bildir(f"Güncellendi: {yol}", min(_ilerleme_yuzdesi, 90))
                                else:
                                    _bildir(f"ATLANDI (korunan): {yol}")
                                    atlanan += 1
                        else:
                            _bildir(f"UYARI: '{guncel_dosya_norm}' zip içinde "
                                    f"bulunamadı!")
                            atlanan += 1
            else:
                # ══ Tam modu: Mevcut davranışı koru (tüm dosyaları kopyala) ══
                _bildir("Tam mod: Tüm dosyalar kopyalanıyor...")
                for goreli, kaynak in zip_dosyalari.items():
                    # Güvenli yol kontrolü
                    try:
                        _temizle_yol(goreli)
                    except ValueError:
                        _bildir(f"ATLANDI (güvenlik): {goreli}")
                        atlanan += 1
                        continue

                    # Korumalı dosya kontrolü
                    if _korunmali_mi(goreli):
                        _bildir(f"ATLANDI (korunan): {goreli}")
                        atlanan += 1
                        continue

                    hedef = os.path.join(mevcut_app_path, goreli)
                    hedef_dizin = os.path.dirname(hedef)

                    try:
                        os.makedirs(hedef_dizin, exist_ok=True)
                        shutil.copy2(kaynak, hedef)
                        kopyalanan += 1
                        _bayrak_guncelle(bayraklar, goreli)
                        _ilerleme_yuzdesi = 65 + int((kopyalanan / max(_toplam_hedef, 1)) * 25)
                        _bildir(f"Güncellendi: {goreli}", min(_ilerleme_yuzdesi, 90))
                    except Exception as e:
                        _bildir(f"HATA: {goreli} kopyalanamadı: {e}")
                        atlanan += 1

                # Boş klasörleri de oluştur
                for goreli in zip_dosyalari:
                    hedef_kl = os.path.join(mevcut_app_path, goreli)
                    try:
                        os.makedirs(os.path.dirname(hedef_kl), exist_ok=True)
                    except Exception:
                        pass

            _bildir(f"Kopyalama tamamlandı: {kopyalanan} dosya kopyalandı, "
                    f"{atlanan} dosya atlandı.", 90)

            # ── Adım 9: Versiyon bilgisini güncelle ────────────────────────
            _bildir("Adım 9/9: Versiyon bilgisi güncelleniyor...", 95)

            if yeni_versiyon:
                versiyon_guncelleme_yolu = os.path.join(
                    mevcut_app_path, "versiyon.json"
                )
                try:
                    versiyon_verisi = {
                        "versiyon": yeni_versiyon,
                        "son_guncelleme": datetime.now().isoformat(),
                        "onceki_versiyon": mevcut_versiyon if mevcut_versiyon else "bilinmiyor",
                    }
                    with open(versiyon_guncelleme_yolu, "w", encoding="utf-8") as f:
                        json.dump(versiyon_verisi, f, indent=2, ensure_ascii=False)
                    _bildir(f"Versiyon güncellendi: {yeni_versiyon}")
                except Exception as e:
                    _bildir(f"UYARI: versiyon.json güncellenemedi: {e}")

            # ── Adım ek: windows/update/ kopyalama ──────────────────────────
            if update_kopya_hedefi:
                _bildir("Güncellenen dosyalar update dizinine kopyalanıyor...", 96)
                try:
                    _dosyalari_kopyala(platform_kok, update_kopya_hedefi, guncellenecek_dosyalar or None)
                    _bildir(f"Dosyalar {update_kopya_hedefi} dizinine kopyalandı.", 98)
                except Exception as e:
                    _bildir(f"UYARI: Update kopyalama hatası: {e}", 98)

            # Başarılı sonuc
            _bildir("=" * 50)
            _bildir(f"GÜNCELLEME BAŞARILI! Yeni versiyon: {yeni_versiyon or 'bilinmiyor'}", 100)
            _bildir(f"Yedekleme konumu: {backup_yolu}")
            if bayraklar["ui_changed"]:
                _bildir("UI dosyaları değişti — arayüz reload ile yenilenebilir.")
            if bayraklar["python_changed"]:
                _bildir("Python modülleri değişti — restart ile etkinleşecek.")
            if not (bayraklar["ui_changed"] or bayraklar["python_changed"]):
                _bildir("Yalnızca statik varlıklar güncellendi.")
            _bildir("Uygulama yeniden başlatılmalı.")
            _bildir("=" * 50)

            return {
                "basarili": True,
                "mesaj": f"Güncelleme başarıyla yüklendi! Yeni versiyon: {yeni_versiyon}",
                "yeni_versiyon": yeni_versiyon,
                "backup_yolu": backup_yolu,
                "hata": "",
                "ui_changed": bayraklar["ui_changed"],
                "python_changed": bayraklar["python_changed"],
            }

        except Exception as e:
            _bildir(f"GÜNCELLEME HATASI: {e}")
            return {
                **varsayilan_sonuc,
                "hata": f"Güncelleme sırasında hata: {e}",
            }


# ══════════════════════════════════════════════════════════════════════════════
#  5. GERİ ALMA (ROLLBACK)
# ══════════════════════════════════════════════════════════════════════════════

def geri_al(
    backup_yolu: str,
    app_path: str,
    progress_callback: Optional[Callable[[str], None]] = None
) -> bool:
    """
    Yedek klasöründen orijinal dosyaları geri yükler.

    Mevcut uygulama dizinindeki dosyaları siler ve yedekten kopyalar.
    Korumalı dosyalar (ayarlar.json, projects/ vb.) asla silinmez.

    Args:
        backup_yolu: Yedek klasörünün tam yolu
        app_path: Uygulama dizininin tam yolu (APP_PATH)
        progress_callback: İlerleme mesajları için callback

    Returns:
        Başarılı ise True, hata varsa False

    Examples:
        >>> basarili = geri_al("/path/to/LabMate_backup_20260905_120000", APP_PATH)
        >>> if basarili:
        ...     restart_app()
    """
    def _bildir(mesaj: str):
        _log(mesaj)
        if progress_callback:
            progress_callback(mesaj)

    if not os.path.exists(backup_yolu):
        _bildir(f"HATA: Yedek dizini bulunamadı: {backup_yolu}")
        return False

    try:
        _bildir("Geri alma işlemi başlıyor...")

        # Yedek dizinindeki tüm dosyaları listele
        yedek_dosyalari = []
        for kok, _, dosyalar in os.walk(backup_yolu):
            for dosya in dosyalar:
                kaynak = os.path.join(kok, dosya)
                goreli = os.path.relpath(kaynak, backup_yolu)
                yedek_dosyalari.append((kaynak, goreli))

        _bildir(f"Yedekte {len(yedek_dosyalari)} dosya bulundu.")

        # Korumalı dosya ve klasörleri belirle (onları silmeyiz)
        korunacak_dosyalar = set()
        for dosya in os.listdir(app_path):
            if _korunmali_mi(dosya):
                korunacak_dosyalar.add(dosya)

        _bildir(f"Korunan dosyalar ({len(korunacak_dosyalar)}): "
                f"{', '.join(korunacak_dosyalar) if korunacak_dosyalar else 'yok'}")

        # Mevcut dosyaları temizle (korunanlar hariç)
        temizlenen = 0
        for dosya in os.listdir(app_path):
            if dosya in korunacak_dosyalar:
                continue
            # backup klasörünü silme
            if dosya.startswith("LabMate_backup_"):
                continue
            # venv, __pycache__, .git ve korunan klasörleri silme
            if dosya in ("venv", "__pycache__", ".git") or dosya in KORUNAN_KLASORLER:
                continue

            tam_yol = os.path.join(app_path, dosya)
            try:
                if os.path.isfile(tam_yol):
                    os.remove(tam_yol)
                    temizlenen += 1
                elif os.path.isdir(tam_yol):
                    shutil.rmtree(tam_yol, ignore_errors=True)
                    temizlenen += 1
            except Exception as e:
                _bildir(f"UYARI: {dosya} silinemedi: {e}")

        _bildir(f"{temizlenen} dosya/klasör temizlendi.")

        # Yedekten geri yükle
        yuklenen = 0
        for kaynak, goreli in yedek_dosyalari:
            hedef = os.path.join(app_path, goreli)

            # Path traversal koruması
            try:
                hedef_abs = os.path.realpath(hedef)
                app_abs = os.path.realpath(app_path)
                if os.path.commonpath([hedef_abs, app_abs]) != app_abs:
                    _bildir(f"ATLANDI (path traversal): {goreli}")
                    continue
            except Exception:
                continue

            try:
                hedef_dizin = os.path.dirname(hedef)
                os.makedirs(hedef_dizin, exist_ok=True)
                shutil.copy2(kaynak, hedef)
                yuklenen += 1
            except Exception as e:
                _bildir(f"HATA: {goreli} geri yüklenemedi: {e}")

        _bildir(f"Geri yükleme tamamlandı: {yuklenen} dosya geri yüklendi.")
        _bildir("=" * 50)
        _bildir("GERİ ALMA İŞLEMİ TAMAMLANDI!")
        _bildir("Uygulama yeniden başlatılmalı.")
        _bildir("=" * 50)

        return True

    except Exception as e:
        _bildir(f"GERİ ALMA HATASI: {e}")
        return False


# ══════════════════════════════════════════════════════════════════════════════
#  6. UYGULAMAYI YENİDEN BAŞLATMA
# ══════════════════════════════════════════════════════════════════════════════

def restart_app() -> None:
    """
    Uygulamayı yeniden başlatır.

    Mevcut working directory'den subprocess.Popen ile başlatır.
    QApplication instance'ı varsa onu sonlandırır, ardından sys.exit(0) ile
    mevcut instance'ı kapatır.

    Not: Bu fonksiyon çağrıldıktan sonra uygulama kapanacaktır.
    PyQt5 bağımlılığı sadece QApplication'ı kapatmak için kullanılır.

    Examples:
        >>> # Güncelleme sonrası yeniden başlat
        >>> restart_app()  # Uygulama kapanır ve yeniden açılır
    """
    try:
        _log("Uygulama yeniden başlatılıyor...")

        # Mevcut working directory
        cwd = os.getcwd()
        # Frozen (PyInstaller) build'de sys.executable uygulama exesidir:
        # onedir exe kendini argümansız yeniden başlatır. Kaynak modda ise
        # app0.9.py bootstrap'i başlatılır (update_manager.py DEĞİL).
        frozen = bool(getattr(sys, "frozen", False))
        if frozen:
            komut = [sys.executable]
        else:
            script_yolu = os.path.join(
                os.path.dirname(os.path.abspath(__file__)), "app0.9.py"
            )
            if not os.path.exists(script_yolu):
                script_yolu = os.path.join(os.getcwd(), "app0.9.py")
            komut = [sys.executable, script_yolu]

        # PyQt5 varsa QApplication'ı sonlandır
        try:
            from PyQt5.QtWidgets import QApplication
            uygulama = QApplication.instance()
            if uygulama:
                uygulama.quit()
                _log("QApplication sonlandırıldı.")
        except ImportError:
            # PyQt5 yoksa sorun değil
            pass

        # Yeni process başlat
        _log(f"Yeni process başlatılıyor: {' '.join(komut)}")
        _popen_kwargs = dict(
            cwd=cwd,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        if sys.platform != "win32":
            _popen_kwargs["start_new_session"] = True
        subprocess.Popen(
            komut,
            **_popen_kwargs,
        )

        # Mevcut instance'ı sonlandır
        _log("Mevcut instance sonlandırılıyor...")
        sys.exit(0)

    except Exception as e:
        _log(f"Yeniden başlatma hatası: {e}")
        sys.exit(1)


# ═════════════════════════════════════ ile ══════════════════════════════════════
#  7. GÜNCELLEME ZAMANLAYICI (AUTO-ROLLBACK)
# ══════════════════════════════════════════════════════════════════════════════

class _UpdateTimer:
    """
    QTimer tabanlı güncelleme zamanlayıcısı.

   Belirli bir süre sonra geri alma işlemini tetikler.
    Kullanıcı arayüzünden iptal edilebilir.

    Bu sınıf doğrudan kullanılmaz, update_timer_baslat() fonksiyonu kullanılır.
    """

    def __init__(
        self,
        callback: Callable,
        timeout_saniye: int = 20,
    ):
        """
        Args:
            callback: Süre dolduğunda çağrılacak fonksiyon
            timeout_saniye: Zaman aşımı süresi (saniye cinsinden, varsayılan: 20)
        """
        self.callback = callback
        self.timeout_saniye = timeout_saniye
        self._timer = None
        self._iptal_edildi = False

    def baslat(self) -> Callable:
        """
        Zamanlayıcıyı başlatır ve iptal fonksiyonunu döndürür.

        Returns:
            İptal fonksiyonu: Çağrıldığında zamanlayıcıyı durdurur
        """
        try:
            from PyQt5.QtCore import QTimer

            self._timer = QTimer()
            self._timer.setSingleShot(True)
            self._timer.timeout.connect(self._tetikle)
            self._timer.start(self.timeout_saniye * 1000)

            _log(f"Zamanlayıcı başlatıldı: {self.timeout_saniye} saniye")

            return self._iptal

        except ImportError:
            _log("PyQt5 bulunamadı, Python threading ile zamanlayıcı oluşturuluyor...")
            # Fallback: threading timer
            import threading
            self._thread_timer = threading.Timer(
                self.timeout_saniye, self._tetikle
            )
            self._thread_timer.daemon = True
            self._thread_timer.start()

            return self._iptal

    def _tetikle(self):
        """Zamanlayıcı tetiklendiğinde çağrılır."""
        if self._iptal_edildi:
            _log("Zamanlayıcı tetiklendi ama iptal edilmiş, çalıştırılmıyor.")
            return

        _log(f"Zamanlayıcı tetiklendi ({self.timeout_saniye}s) — geri alma çalıştırılıyor...")
        try:
            self.callback()
        except Exception as e:
            _log(f"Zamanlayıcı callback hatası: {e}")

    def _iptal(self):
        """Zamanlayıcıyı iptal eder."""
        self._iptal_edildi = True

        if self._timer:
            try:
                self._timer.stop()
                _log("QTimer iptal edildi.")
            except Exception:
                pass

        if hasattr(self, '_thread_timer'):
            try:
                self._thread_timer.cancel()
                _log("Thread timer iptal edildi.")
            except Exception:
                pass


def update_timer_baslat(
    callback: Callable,
    timeout_saniye: int = 20,
) -> Callable:
    """
    QTimer ile güncelleme zamanlayıcısı başlatır.

    Süre dolduğunda verilen callback fonksiyonunu çağırır (örn: geri alma).
    Zamanlayıcıyı iptal etmek için döndürülen fonksiyonu çağırın.

    Bu fonksiyon saf Python'dur, PyQt5 bağımlılığı yoktur.
    PyQt5 mevcutsa QTimer kullanır, yoksa threading.Timer ile fallback yapar.

    Args:
        callback: Süre dolduğunda çağrılacak fonksiyon (örn: lambda: geri_al(...))
        timeout_saniye: Zaman aşımı süresi (saniye cinsinden, varsayılan: 20)

    Returns:
        İptal fonksiyonu: Çağrıldığında zamanlayıcıyı durdurur.
        İmzası: () -> None

    Examples:
        >>> # Geri alma zamanlayıcısı başlat
        >>> def geri_al_ve_bildir():
        ...     geri_al(backup_yolu, APP_PATH)
        ...
        >>> iptal_fn = update_timer_baslat(geri_al_ve_bildir, timeout_saniye=30)
        >>> # ... başarılıysa iptal et
        >>> iptal_fn()
    """
    timer = _UpdateTimer(callback, timeout_saniye)
    return timer.baslat()


# ══════════════════════════════════════════════════════════════════════════════
#  BAĞLAMSAL ÇALIŞTIRMA
# ══════════════════════════════════════════════════════════════════════════════

if __name__ == "__main__":
    # Modül doğrudan çalıştırılırsa test modu
    print("update_manager.py — Test Modu")
    print("=" * 40)

    # Versiyon karşılaştırma testleri
    print("\n1. Versiyon Karşılaştırma Testleri:")
    testler = [
        ("V0.6", "V0.7", True),
        ("V0.7", "V0.6", False),
        ("V0.6", "V0.6", False),
        ("V0.6", "V0.7.1", True),
        ("0.6.0", "0.7.0", True),
        ("V1.0.0", "V1.0.1", True),
        ("V10.20.30", "V10.20.31", True),
    ]

    for yerel, uzak, beklenti in testler:
        sonuc = versiyon_karsilastir(yerel, uzak)
        durum = "✓" if sonuc == beklenti else "✗"
        print(f"  {durum} versiyon_karsilastir('{yerel}', '{uzak}') = {sonuc} "
              f"(beklenen: {beklenti})")

    # Şifre doğrulama testleri
    print("\n2. Şifre Doğrulama Testi:")
    test_sifre = "test123"
    beklenen_hash = hashlib.sha256(test_sifre.encode("utf-8")).hexdigest()
    test_md = f"Güncelleme notları\n---\nHASH:sha256:{beklenen_hash}"

    dogru = sifre_dogrula("test.zip", test_md, "test123")
    yanlis = sifre_dogrula("test.zip", test_md, "yanlis_sifre")
    print(f"  Doğru şifre: {dogru} (beklenen: True)")
    print(f"  Yanlış şifre: {yanlis} (beklenen: False)")

    # Korumalı dosya testi
    print("\n3. Korumalı Dosya Testi:")
    koruma_testleri = [
        ("ayarlar.json", True),
        ("projects/proje1.json", True),
        ("uploads/dosya.pdf", True),
        ("app0.9.py", True),
        ("import.py", False),
        ("token.json", True),
    ]
    for dosya, beklenti in koruma_testleri:
        sonuc = _korunmali_mi(dosya)
        durum = "✓" if sonuc == beklenti else "✗"
        print(f"  {durum} _korunmali_mi('{dosya}') = {sonuc} (beklenen: {beklenti})")

    # Tar algılama testleri
    print("\n4. Tar Algılama Testleri:")
    tar_testleri = [
        ("update.tar.gz", True),
        ("update.tgz", True),
        ("update.zip", False),
        ("update.tar", False),
        ("UPDATE.TAR.GZ", True),
        ("UPDATE.TGZ", True),
    ]
    for dosya, beklenti in tar_testleri:
        sonuc = _tar_olcegimi(dosya)
        durum = "✓" if sonuc == beklenti else "✗"
        print(f"  {durum} _tar_olcegimi('{dosya}') = {sonuc} (beklenen: {beklenti})")

    # _dosyalari_kopyala testi (geçici dizinlerde)
    print("\n5. Dosya Kopyalama Testi:")
    import tempfile
    with tempfile.TemporaryDirectory() as kaynak, tempfile.TemporaryDirectory() as hedef:
        # Kaynak dizine test dosyaları oluştur
        test_dosya1 = os.path.join(kaynak, "test1.txt")
        test_dosya2 = os.path.join(kaynak, "test2.txt")
        test_alt = os.path.join(kaynak, "alt", "test3.txt")
        with open(test_dosya1, "w") as f:
            f.write("test1")
        with open(test_dosya2, "w") as f:
            f.write("test2")
        os.makedirs(os.path.dirname(test_alt), exist_ok=True)
        with open(test_alt, "w") as f:
            f.write("test3")

        # Tüm dosyaları kopyala
        sayi = _dosyalari_kopyala(kaynak, hedef)
        durum = "✓" if sayi == 3 else "✗"
        print(f"  {durum} _dosyalari_kopyala(tüm) = {sayi} dosya (beklenen: 3)")

        # Belirli dosyaları kopyala (temiz hedef)
        hedef2 = tempfile.mkdtemp()
        sayi2 = _dosyalari_kopyala(kaynak, hedef2, ["test1.txt", "alt/test3.txt"])
        durum2 = "✓" if sayi2 == 2 else "✗"
        print(f"  {durum2} _dosyalari_kopyala(liste) = {sayi2} dosya (beklenen: 2)")

        # Path traversal testi
        hedef3 = tempfile.mkdtemp()
        sayi3 = _dosyalari_kopyala(kaynak, hedef3, ["../etc/passwd", "test1.txt"])
        durum3 = "✓" if sayi3 == 1 else "✗"
        print(f"  {durum3} _dosyalari_kopyala(traversal) = {sayi3} dosya (beklenen: 1, ../etc/passwd atlanmalı)")

    print("\n" + "=" * 40)
    print("Tüm testler tamamlandı!")
