# -*- coding: utf-8 -*-
"""
Faz 5.7 — güncelleme motoru v0.9 senaryo testleri.

Kapsam:
- _dosya_turu / _bayrak_guncelle staged update kategorileri
- versiyon_karsilastir V0.8.2 → V0.9
- guncelleme_yukle uçtan uca: ui_changed/python_changed bayrakları,
  korunan dosya atlaması, hata/başarısız yollar
"""
import hashlib
import json
import os
import zipfile

import update_manager as um


# ── Yardımcılar ────────────────────────────────────────────────────────────────

TEST_SIFRE = "labmate-test-sifre"


def _hash_hex(sifre: str = TEST_SIFRE) -> str:
    return hashlib.sha256(sifre.encode("utf-8")).hexdigest()


def _update_md(dosya_listesi, sifre: str = TEST_SIFRE) -> str:
    satirlar = ["# Test Güncelleme Paketi", "", "## Dosyalar"]
    satirlar.extend(dosya_listesi)
    satirlar.extend(["", f"## HASH:sha256:{_hash_hex(sifre)}"])
    return "\n".join(satirlar) + "\n"


def _zip_yaz(zip_yol, icerikler: dict) -> str:
    with zipfile.ZipFile(zip_yol, "w") as zf:
        for goreli_yol, icerik in icerikler.items():
            zf.writestr(goreli_yol, icerik)
    return str(zip_yol)


def _app_kur(tmp_path):
    """V0.8.2 'de mevcut uygulama iskeleti kurar."""
    app = tmp_path / "LabMate"
    app.mkdir()
    (app / "versiyon.json").write_text(
        json.dumps({"versiyon": "V0.8.2"}), encoding="utf-8"
    )
    (app / "app0.9.py").write_text("ORIGINAL_BOOTSTRAP", encoding="utf-8")
    (app / "import.py").write_text("OLD_IMPORT", encoding="utf-8")
    (app / "update_manager.py").write_text("OLD_UM", encoding="utf-8")
    (app / "core").mkdir()
    (app / "core" / "window.py").write_text("OLD_CORE", encoding="utf-8")
    (app / "ui").mkdir()
    (app / "ui" / "shell.html").write_text("OLD_UI", encoding="utf-8")
    legacy = app / "0.8.2"
    legacy.mkdir()
    (legacy / "app0.8.2.py").write_text("LEGACY_MONOLIT", encoding="utf-8")
    return app


KAPSAM_LISTESI = [
    "import.py",
    "core",
    "ui",
    "latex",
    "update_manager.py",
    "app0.9.py",      # listede olsa ATLANMALI
    "0.8.2",          # listede olsa ATLANMALI
]


def _tam_paket_zip(tmp_path, sifre: str = TEST_SIFRE) -> str:
    """Staged update kapsayan tam paket (kök yapı, platform klasörü yok)."""
    return _zip_yaz(
        tmp_path / "LabMate_Update_V0.9.zip",
        {
            "update.md": _update_md(KAPSAM_LISTESI, sifre),
            "versiyon.json": json.dumps({"versiyon": "V0.9"}),
            "import.py": "NEW_IMPORT",
            "update_manager.py": "NEW_UM",
            "core/window.py": "NEW_CORE",
            "ui/shell.html": "NEW_UI",
            "latex/editor.html": "NEW_LATEX",
            "app0.9.py": "PAKET_BOOTSTRAP_YAZMA_MELI",
            "0.8.2/app0.8.2.py": "PAKET_LEGACY_YAZMA_MELI",
        },
    )


# ── 1. staged update yardımcıları ──────────────────────────────────────────────

def test_dosya_turu_kategorileri():
    assert um._dosya_turu("ui/shell.html") == "ui"
    assert um._dosya_turu("latex/editor.html") == "ui"
    assert um._dosya_turu("index.html") == "ui"
    assert um._dosya_turu("assets/theme.css") == "ui"
    assert um._dosya_turu("import.py") == "python"
    assert um._dosya_turu("core/window.py") == "python"
    assert um._dosya_turu("update_manager.py") == "python"
    assert um._dosya_turu("assets/logo.png") == "diger"
    assert um._dosya_turu("LabMate.png") == "diger"


def test_bayrak_guncelle_ui_ve_python():
    b = {"ui_changed": False, "python_changed": False}
    um._bayrak_guncelle(b, "ui/shell.html")
    assert b == {"ui_changed": True, "python_changed": False}

    um._bayrak_guncelle(b, "core/window.py")
    assert b == {"ui_changed": True, "python_changed": True}


def test_bayrak_guncelle_diger_dokunmaz():
    b = {"ui_changed": False, "python_changed": False}
    um._bayrak_guncelle(b, "assets/logo.png")
    assert b == {"ui_changed": False, "python_changed": False}


def test_versiyon_karsilastir_v082_v09():
    assert um.versiyon_karsilastir("V0.8.2", "V0.9") is True
    assert um.versiyon_karsilastir("V0.9", "V0.8.2") is False
    assert um.versiyon_karsilastir("V0.9", "V0.9") is False


# ── 2. guncelleme_yukle hata yolları (bayraklar False kalmalı) ────────────────

def test_yok_paket_hata_ve_bayraklar_false(tmp_path):
    app = _app_kur(tmp_path)
    sonuc = um.guncelleme_yukle(
        str(tmp_path / "yok.zip"), str(app), TEST_SIFRE
    )
    assert sonuc["basarili"] is False
    assert sonuc["hata"]
    assert sonuc["ui_changed"] is False
    assert sonuc["python_changed"] is False


def test_yanlis_sifre_hata_ve_bayraklar_false(tmp_path):
    app = _app_kur(tmp_path)
    zip_yol = _tam_paket_zip(tmp_path)
    sonuc = um.guncelleme_yukle(zip_yol, str(app), "yanlis-sifre")
    assert sonuc["basarili"] is False
    assert "Şifre doğrulama başarısız" in sonuc["hata"]
    assert sonuc["ui_changed"] is False
    assert sonuc["python_changed"] is False
    # Dosyalara dokunulmamalı
    assert (app / "core" / "window.py").read_text(encoding="utf-8") == "OLD_CORE"


def test_guncelleme_gerekli_degil(tmp_path):
    app = _app_kur(tmp_path)
    (app / "versiyon.json").write_text(
        json.dumps({"versiyon": "V0.9"}), encoding="utf-8"
    )
    zip_yol = _tam_paket_zip(tmp_path)
    sonuc = um.guncelleme_yukle(zip_yol, str(app), TEST_SIFRE)
    assert sonuc["basarili"] is False
    assert "gerekli değil" in sonuc["mesaj"]
    assert sonuc["ui_changed"] is False
    assert sonuc["python_changed"] is False


# ── 3. Uçtan uca: staged update bayrakları ─────────────────────────────────────

def test_tam_guncelleme_ui_ve_python_degisti(tmp_path):
    app = _app_kur(tmp_path)
    zip_yol = _tam_paket_zip(tmp_path)

    sonuc = um.guncelleme_yukle(zip_yol, str(app), TEST_SIFRE)

    assert sonuc["basarili"] is True, sonuc.get("hata")
    assert sonuc["hata"] == ""
    assert sonuc["yeni_versiyon"] == "V0.9"
    assert sonuc["ui_changed"] is True
    assert sonuc["python_changed"] is True

    # Güncellenen dosyalar
    assert (app / "core" / "window.py").read_text(encoding="utf-8") == "NEW_CORE"
    assert (app / "ui" / "shell.html").read_text(encoding="utf-8") == "NEW_UI"
    assert (app / "import.py").read_text(encoding="utf-8") == "NEW_IMPORT"
    assert (app / "update_manager.py").read_text(encoding="utf-8") == "NEW_UM"
    assert (app / "latex" / "editor.html").read_text(encoding="utf-8") == "NEW_LATEX"

    # Korunan dosyalar pakette olsa bile ÜZERİNE YAZILMADI
    assert (app / "app0.9.py").read_text(encoding="utf-8") == "ORIGINAL_BOOTSTRAP"
    assert (
        app / "0.8.2" / "app0.8.2.py"
    ).read_text(encoding="utf-8") == "LEGACY_MONOLIT"

    # versiyon.json güncellendi
    v = json.loads((app / "versiyon.json").read_text(encoding="utf-8"))
    assert v["versiyon"] == "V0.9"
    assert v["onceki_versiyon"] == "V0.8.2"

    # Yedek alındı ve eski içerik yedekte
    assert sonuc["backup_yolu"]
    yedek_core = os.path.join(sonuc["backup_yolu"], "core", "window.py")
    with open(yedek_core, encoding="utf-8") as f:
        assert f.read() == "OLD_CORE"


def test_sadece_varlik_guncellemesi_bayraklar_false(tmp_path):
    app = _app_kur(tmp_path)
    zip_yol = _zip_yaz(
        tmp_path / "assets_only.zip",
        {
            "update.md": _update_md(["assets"]),
            "versiyon.json": json.dumps({"versiyon": "V0.9"}),
            "assets/logo.png": "PNGDATA",
        },
    )

    sonuc = um.guncelleme_yukle(zip_yol, str(app), TEST_SIFRE)

    assert sonuc["basarili"] is True, sonuc.get("hata")
    assert sonuc["ui_changed"] is False
    assert sonuc["python_changed"] is False
    assert (app / "assets" / "logo.png").read_bytes() == b"PNGDATA"


def test_sadece_ui_guncellemesi(tmp_path):
    app = _app_kur(tmp_path)
    zip_yol = _zip_yaz(
        tmp_path / "ui_only.zip",
        {
            "update.md": _update_md(["ui", "index.html"]),
            "versiyon.json": json.dumps({"versiyon": "V0.9"}),
            "ui/shell.html": "NEW_UI_ONLY",
            "index.html": "NEW_INDEX",
        },
    )

    sonuc = um.guncelleme_yukle(zip_yol, str(app), TEST_SIFRE)

    assert sonuc["basarili"] is True, sonuc.get("hata")
    assert sonuc["ui_changed"] is True
    assert sonuc["python_changed"] is False
    assert (app / "ui" / "shell.html").read_text(encoding="utf-8") == "NEW_UI_ONLY"
    # Python dosyaları değişmedi
    assert (app / "core" / "window.py").read_text(encoding="utf-8") == "OLD_CORE"
    assert (app / "app0.9.py").read_text(encoding="utf-8") == "ORIGINAL_BOOTSTRAP"
