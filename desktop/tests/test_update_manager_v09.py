# -*- coding: utf-8 -*-
"""
Faz 5.4 — güncelleme motoru v0.9 güvenlik/kapsam denetim testleri.

Kapsam:
- KORUNAN dosya/klasör kontrolü (_korunmali_mi): app0.9.py, 0.8.2/
- update.md '## Dosyalar' modüler liste ayrıştırma (update_md_sablonu)
- _temizle_yol path traversal denetimi
- zip-slip / mutlak yol / symlink saldırılarının engellenmesi
- sifre_dogrula HASH: ve ## HASH: formatları
"""
import hashlib
import os
import zipfile

import pytest

import update_manager as um


# ── 1. Korunan dosya / klasör kontrolü ─────────────────────────────────────────

def test_app09_korunmali():
    assert um._korunmali_mi("app0.9.py") is True


def test_import_py_korunmali_degil():
    assert um._korunmali_mi("import.py") is False


def test_legacy_082_klasoru_korunmali():
    assert um._korunmali_mi("0.8.2/") is True
    assert um._korunmali_mi("0.8.2/app0.8.2.py") is True


def test_core_ve_git_korunma_durumu():
    assert um._korunmali_mi("core/dialogs_settings.py") is False
    assert um._korunmali_mi(".git/config") is True
    assert um._korunmali_mi("projects/proje1/deney.json") is True


# ── 2. update.md '## Dosyalar' modüler liste ayrıştırma ────────────────────────

def test_sablondan_moduler_liste_parse():
    with open("update.md_sablonu", encoding="utf-8") as f:
        icerik = f.read()
    liste = um.update_md_dosyalari_oku(icerik)
    assert liste == ["import.py", "core", "ui", "latex", "update_manager.py"]
    assert "app0.9.py" not in liste
    assert "index.html" not in liste


def test_dash_liste_ve_hash_sonlandirma():
    md = (
        "# Notlar\n"
        "## Dosyalar\n"
        "- import.py\n"
        "- core/window.py\n"
        "## HASH:sha256:abc123\n"
        "yanlış satır okunmamalı\n"
    )
    assert um.update_md_dosyalari_oku(md) == ["import.py", "core/window.py"]


def test_dosyalar_bolumu_yoksa_bos_liste():
    assert um.update_md_dosyalari_oku("# sadece changelog\n- bir şey\n") == []


# ── 3. _temizle_yol path traversal denetimi ────────────────────────────────────

@pytest.mark.parametrize(
    "tehlikeli_yol",
    [
        "../etc/passwd",
        "..",
        "foo/../../bar",
        "subdir/../..//x",
        "",
        "   ",
    ],
)
def test_temizle_yol_traversal_yukseltir(tehlikeli_yol):
    with pytest.raises(ValueError):
        um._temizle_yol(tehlikeli_yol)


def test_temizle_yol_normal_yol_dusurmuyor():
    assert um._temizle_yol("index.html") == "index.html"
    # Klasör yolları çağıran tarafça sadece doğrulama amaçlı kullanılır
    # (ValueError yükselmemesi yeterli)
    um._temizle_yol("core/foo.py")
    um._temizle_yol("a\x00b")  # null byte temizlenir, hata değil


# ── 4. Zip slip / mutlak yol / symlink ─────────────────────────────────────────

def test_zip_slip_engellenir(tmp_path):
    """Zip içinde '../evil.txt' → RuntimeError; dosya hedef dışına yazılmaz."""
    zarf = tmp_path / "evil.zip"
    with zipfile.ZipFile(zarf, "w") as zf:
        zf.writestr("../labmate_zip_slip_eticin.txt", "pwned")
        zf.writestr("ok.txt", "fine")

    cikti = tmp_path / "out"
    cikti.mkdir()

    with pytest.raises(RuntimeError, match="Zip slip"):
        um._paket_olcegini_ac_zip(str(zarf), str(cikti))

    # extractall saldırıdan ÖNCE tetiklenmemeli
    assert not (tmp_path / "labmate_zip_slip_eticin.txt").exists()
    assert not (cikti / "ok.txt").exists()


def test_mutlak_yol_zip_engellenir(tmp_path):
    """Zip içinde mutlak yol '/etc/labmate_evil.txt' → RuntimeError."""
    zarf = tmp_path / "abs.zip"
    with zipfile.ZipFile(zarf, "w") as zf:
        zf.writestr("/etc/labmate_evil_test.txt", "pwned")

    cikti = tmp_path / "out"
    cikti.mkdir()

    with pytest.raises(RuntimeError, match="Zip slip"):
        um._paket_olcegini_ac_zip(str(zarf), str(cikti))
    assert not os.path.exists("/etc/labmate_evil_test.txt")


def test_symlink_zip_engellenir(tmp_path):
    """Zip içinde symlink girdisi (unix mode 0120000) → RuntimeError."""
    zarf = tmp_path / "sym.zip"
    with zipfile.ZipFile(zarf, "w") as zf:
        zi = zipfile.ZipInfo("kotu_link")
        zi.external_attr = 0o120777 << 16  # S_IFLNK
        zf.writestr(zi, "/etc/passwd")

    cikti = tmp_path / "out"
    cikti.mkdir()

    with pytest.raises(RuntimeError, match="Symlink"):
        um._paket_olcegini_ac_zip(str(zarf), str(cikti))


def test_normal_zip_saglikli_acilir(tmp_path):
    zarf = tmp_path / "iyi.zip"
    with zipfile.ZipFile(zarf, "w") as zf:
        zf.writestr("core/window.py", "x = 1")
        zf.writestr("ui/shell.html", "<html>")

    cikti = tmp_path / "out"
    cikti.mkdir()
    adlar = um._paket_olcegini_ac_zip(str(zarf), str(cikti))

    assert "core/window.py" in adlar
    assert (cikti / "core" / "window.py").read_text(encoding="utf-8") == "x = 1"


# ── 5. sifre_dogrula HASH formatları ───────────────────────────────────────────

def _hash_md(sifre: str, onek: str = "## ") -> str:
    hexs = hashlib.sha256(sifre.encode("utf-8")).hexdigest()
    return f"guncelleme notu\n{onek}HASH:sha256:{hexs}\n"


def test_sifre_dogrula_hash_iki_format():
    assert um.sifre_dogrula("z.zip", _hash_md("s3cret", "## "), "s3cret") is True
    assert um.sifre_dogrula("z.zip", _hash_md("s3cret", ""), "s3cret") is True


def test_sifre_dogrula_yanlis_sifre():
    assert um.sifre_dogrula("z.zip", _hash_md("s3cret"), "yanlis") is False


def test_sifre_dogrula_hash_yok():
    assert um.sifre_dogrula("z.zip", "hash satiri yok", "s3cret") is False
    assert um.sifre_dogrula("z.zip", "", "s3cret") is False


def test_sifre_dogrula_sablon_placeholder():
    with open("update.md_sablonu", encoding="utf-8") as f:
        sablon = f.read()
    # Placeholder hash gerçek şifreyle eşleşmez (crash yok, False)
    assert um.sifre_dogrula("z.zip", sablon, "herhangi") is False
