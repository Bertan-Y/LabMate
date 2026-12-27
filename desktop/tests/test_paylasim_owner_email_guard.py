# -*- coding: utf-8 -*-
"""P1-5 + P1-6 — paylaşımda ``owner_email`` guard'ı ve Members union yazımı.

* **P1-5** ``share.about()`` başarısız olursa ``p["owner_email"]`` "Sahip"
  gibi geçersiz bir değer alır. Eski kod bunu üyeliğe koşulsuz yazdığı için
  ``LabMate_Members.json``'a ``("", "Sahip")`` çöp üyesi giriyordu.
  Artık ``"@"`` içermeyen değer üye olarak EKLENMEZ; proje paylaşımı ve
  proje JSON yazımı bundan etkilenmez.
* **P1-6** Members dizini koşulsuz ``dizin_yaz`` ile değil,
  ``dizin_uyeleri_guncelle`` (union) ile güncellenir.

Davranış testi: sahte ``drive`` üzerinden payload'ı gözlemler.
"""
from unittest.mock import MagicMock

from share import ShareMixin


def _sofra(owner_email, uyeler=None):
    drive = MagicMock()
    log_fn = MagicMock()
    p = {
        "id": "p1",
        "ad": "Ortak Proje",
        "dosyalar": [],
        "uyeler": uyeler if uyeler is not None else [
            {"ad": "Mevcut Uye", "email": "mevcut@x.com", "unvan": "", "rol": "member"},
        ],
    }
    if owner_email is not None:
        p["owner_email"] = owner_email
    ShareMixin._dizinleri_yaz_paylasim(p, "dost@x.com", "FID", drive, log_fn)
    return drive, log_fn


def test_gecersiz_owner_email_uye_dizinine_yazilmaz():
    """``about()`` "Sahip" döndürdüğünde Members'a çöp üye girmez."""
    drive, log_fn = _sofra("Sahip")

    drive.dizin_guncelle.assert_called_once()               # proje kaydı ETKİLENMEZ
    drive.dizin_uyeleri_guncelle.assert_called_once()
    drive.dizin_yaz.assert_not_called()                     # kosulsuz ezmek yok

    uyeler = drive.dizin_uyeleri_guncelle.call_args.args[0]
    emailler = [str(u.get("email") or "") for u in uyeler]
    assert "Sahip" not in emailler, uyeler
    assert all("@" in e for e in emailler), emailler        # hepsi gercek e-posta
    # paylaşılan kişi + mevcut üyeler korunur
    assert "dost@x.com" in emailler and "mevcut@x.com" in emailler
    log_fn.assert_not_called()


def test_gecerli_owner_email_uye_dizinine_yazilir():
    drive, _ = _sofra("sahip@lab.com")

    uyeler = drive.dizin_uyeleri_guncelle.call_args.args[0]
    by_email = {str(u.get("email") or ""): u for u in uyeler}
    assert by_email["sahip@lab.com"]["rol"] == "owner"
    assert by_email["dost@x.com"]["rol"] == "member"


def test_owner_email_yokken_sadece_paylasilan_kisi_eklenir():
    drive, _ = _sofra(None)

    uyeler = drive.dizin_uyeleri_guncelle.call_args.args[0]
    assert [u.get("email") for u in uyeler] == ["mevcut@x.com", "dost@x.com"]


def test_sahip_alani_bosken_cok_bosluklu_degerde_yazilmaz():
    """Boş / boşluk / "@" içermeyen her değer guard'dan geçer."""
    for deger in ("", "   ", "sahip", None):
        drive, _ = _sofra(deger, uyeler=[])
        uyeler = drive.dizin_uyeleri_guncelle.call_args.args[0]
        assert [u.get("email") for u in uyeler] == ["dost@x.com"], deger


def test_dizin_yaz_yerine_union_guncelleme_cagirildi():
    """P1-6: Members artık ``dizin_yaz`` ile değil ``dizin_uyeleri_guncelle``."""
    drive, _ = _sofra("sahip@lab.com")

    drive.dizin_yaz.assert_not_called()
    args = drive.dizin_uyeleri_guncelle.call_args
    assert args.args[1] == "FID"          # paylaşılan klasör
    assert isinstance(args.args[0], list)


def test_proje_dizini_guncellemesi_degismedi():
    """P1-5 proje paylaşımını bozmaz: Mine dizini hâlâ güncellenir."""
    drive, _ = _sofra("Sahip")

    drive.dizin_guncelle.assert_called_once()
    girdi = drive.dizin_guncelle.call_args.args[0]
    assert girdi["pid"] == "p1"
    assert girdi["rol"] == "owner"
