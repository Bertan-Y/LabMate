# -*- coding: utf-8 -*-
"""Haftalık deney planlayıcı — paylaşılan yardımcılar ve onay akışı uygulayıcıları.

İş kuralları (yetki kapıları, durum makinesi, erteleme talebi/kararı) tek
kaynak olarak `planner_logic.py` modülündedir. Bu modül yalnızca panellerin
birbirine kod tekrarıyla dağıtacağı iki şeyi toplar:

1) **Görsel/veri dönüşümleri** — durum etiketi + tema rengi, esnek tarih
   çözümleme (`plan_date`/`due_date` hem ``2026-11-03`` hem ``2026-11-03 17:00``
   hem ``03.11.2026`` gelebilir), Pzt–Paz hafta aralığı ve
   `experiment_id → deney` arama.
2) **Onay akışı uygulayıcıları** — `planner_logic` çağrısı → proje audit log
   (`GOREV_*`) → `_proje_guncelle_sync`. Başarıda ``None``, yetki/veri
   hatasında kullanıcıya gösterilecek ``str`` mesaj döner; panel yalnızca
   uyarıyı gösterir ve listesini tazeler.

Kullanım yerleri: `core/panels_proje.py` (Yapılacaklar + onay kuyruğu) ve
`core/panels_deney.py` (DeneyDetay → 📅 Planlama sekmesi).

Gelistirici: Bertan Yurteri  |  bertanyurteri1069@gmail.com
"""
import time
from datetime import datetime, timedelta

from core import theme as _theme
import planner_logic as pl

# Görev durumu kodu → Türkçe etiket (web tarafındaki plannerDurumBilgi ile aynı)
GOREV_DURUM_ETIKET = {
    "PLANNED": "Planlandı",
    "DONE": "Tamamlandı",
    "CANCELLED": "İptal",
    "POSTPONE_PENDING": "Erteleme bekliyor",   # amber "Erteleme bekliyor"
}
# Etiket rengi → tema paleti anahtarı (LIGHT/DARK'ta okunur)
_GOREV_DURUM_RENK = {
    "PLANNED": "accent",
    "DONE": "success",
    "CANCELLED": "text2",
    "POSTPONE_PENDING": "warn",
}

GUN_ETIKET = ["Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz"]

# Tarih-saatsiz girdi günün sonu sayılır (bitiş = gün boyu vade);
# saatli girdi aynen korunur. Sıra önemlidir: en uzun format önce denenir.
_TARIH_FORMATLERI = (
    ("%Y-%m-%d %H:%M:%S", False),
    ("%Y-%m-%d %H:%M", False),
    ("%Y-%m-%d", True),
    ("%d.%m.%Y %H:%M:%S", False),
    ("%d.%m.%Y %H:%M", False),
    ("%d.%m.%Y", True),
)


# ══════════════════════════════════════════════════════════════════════════════
#  DURUM / TARİH / HAFTA — paylaşılan görsel-veri yardımcıları
# ══════════════════════════════════════════════════════════════════════════════
def gorev_durum_kodu(gorev):
    """Görevin durum kodunu döndürür (eski kayıtlarda `completed`'dan türetir)."""
    if not isinstance(gorev, dict):
        return ""
    kod = gorev.get("task_status")
    if kod:
        return str(kod)
    return "DONE" if gorev.get("completed") else "PLANNED"


def gorev_durum_etiketi(gorev):
    """Durum kodunu Türkçe etikete çevirir; bilinmeyen kod aynen yazılır."""
    kod = gorev_durum_kodu(gorev)
    return GOREV_DURUM_ETIKET.get(kod, kod or "—")


def gorev_durum_renk(gorev):
    """Durum için tema paleti rengini döndürür (amber: Erteleme bekliyor)."""
    t = _theme._CURRENT_THEME
    return t.get(_GOREV_DURUM_RENK.get(gorev_durum_kodu(gorev), ""), t["text2"])


def gorev_tarihi(deger):
    """`plan_date` / `due_date` değerini ``datetime``'a çevirir; çözülemezse None.

    Desteklenen: ``YYYY-MM-DD[ HH:MM[:SS]]`` (web + PyQt), ``DD.MM.YYYY[ HH:MM]``
    ve ``datetime-local`` girdisi (``2026-11-03T09:00``). Tarih-saatsiz girdi
    günün sonu (23:59) sayılır; haftalık özet yalnız ``.date()`` kullandığı için
    saat parçası farkı görünmez.
    """
    if isinstance(deger, datetime):
        return deger
    if not isinstance(deger, str):
        return None
    ham = deger.strip()
    if not ham:
        return None
    if "T" in ham:
        # datetime-local değeri ("2026-11-03T09:00") boşluk biçimine indir
        return gorev_tarihi(ham.replace("T", " "))
    for fmt, gun_sonu in _TARIH_FORMATLERI:
        try:
            t = datetime.strptime(ham, fmt)
        except ValueError:
            continue
        return t.replace(hour=23, minute=59, second=0, microsecond=0) if gun_sonu else t
    return None


def gorev_etkin_tarihi(gorev):
    """Haftalık planın dayandığı tarih: `plan_date` öncelikli, yoksa `due_date`."""
    if not isinstance(gorev, dict):
        return None
    return gorev_tarihi(gorev.get("plan_date")) or gorev_tarihi(gorev.get("due_date"))


def _gorev_zaman_damgasi(gorev):
    """`updated_at` veya `created_at` sayısal zaman damgasını float olarak döndürür."""
    for alan in ("updated_at", "created_at"):
        deger = gorev.get(alan)
        if isinstance(deger, (int, float)) and not isinstance(deger, bool):
            return float(deger)
    return 0.0


def gorevleri_sirala(gorevler):
    """Görevleri kronolojik olarak yeniden eskiye sıralar (orijinal listeyi değiştirmez).

    - Yalnız `dict` öğeler alınır.
    - Etkin tarihi (`gorev_etkin_tarihi`) olan görevler tarihsizlerden önce gelir.
    - Tarihli görevler kendi içinde en yeni tarihten en eskiye sıralanır.
    - Eşitlik durumunda `updated_at`/`created_at` büyükten küçüğe, ardından
      orijinal listedeki indeks büyükten küçüğe (son eklenen üstte) uygulanır.
    """
    gecerli = [(idx, g) for idx, g in enumerate(gorevler or []) if isinstance(g, dict)]

    def _sira_anahtari(oge):
        idx, g = oge
        tarih = gorev_etkin_tarihi(g)
        zaman = _gorev_zaman_damgasi(g)
        if tarih is None:
            return (1, 0.0, -zaman, -idx)
        try:
            ts = tarih.timestamp()
        except (OSError, OverflowError, ValueError):
            ts = 0.0
        return (0, -ts, -zaman, -idx)

    return [g for _idx, g in sorted(gecerli, key=_sira_anahtari)]


def hafta_araligi(bugun=None):
    """Haftanın (Pzt 00:00, Paz 23:59) aralığını döndürür — planlayıcı haftası."""
    bugun = bugun or datetime.now()
    pzt = bugun.replace(hour=0, minute=0, second=0, microsecond=0) - timedelta(days=bugun.weekday())
    return pzt, pzt + timedelta(days=6, hours=23, minutes=59)


def hafta_gunleri(bugun=None):
    """Pzt–Paz için [{'etiket','iso','hafta_sonu'}] listesi (ISO ``YYYY-MM-DD``)."""
    bas, _son = hafta_araligi(bugun)
    gunler = []
    for i in range(7):
        d = bas + timedelta(days=i)
        gunler.append({
            "etiket": GUN_ETIKET[i],
            "iso": d.strftime("%Y-%m-%d"),
            "hafta_sonu": i >= 5,
            "tarih": d,
        })
    return gunler


def deney_bul(proje, experiment_id):
    """`experiment_id` ile deneyi bulur (yoksa None); `deneyler`/`experiments` anahtarı."""
    eid = str(experiment_id or "").strip()
    if not eid or not isinstance(proje, dict):
        return None
    for d in (proje.get("deneyler") or proje.get("experiments") or []):
        if isinstance(d, dict) and str(d.get("id") or "").strip() == eid:
            return d
    return None


# ══════════════════════════════════════════════════════════════════════════════
#  ONAY AKIŞI UYGULAYICILARI — planner_logic + audit + senkron
# ══════════════════════════════════════════════════════════════════════════════
def _audit_ve_kaydet(app, proje, detay, action, hedef):
    """Proje işlem geçmişine `GOREV_*` kaydı düşer ve projeyi senkronlar."""
    try:
        app.audit_log_ekle(proje.get("id", ""), detay, action=action, target=hedef)
    except Exception:
        pass  # audit zorunlu akışı durdurmaz
    try:
        app._proje_guncelle_sync(proje)
    except Exception:
        pass


def gorev_durum_uygula(app, proje, gorev, yeni_durum, kullanici_adi):
    """`gorev_durumu_degistir` → audit (`GOREV_DURUM_DEGISTI`) → senkron.

    ``None``: başarılı. ``str``: kullanıcıya gösterilecek hata mesajı.
    """
    if not isinstance(gorev, dict):
        return "Görev bulunamadı."
    if not str(kullanici_adi or "").strip():
        return "Aktif kullanıcı adı bulunamadı (Profil → Ad); durum değiştirilemez."
    try:
        pl.gorev_durumu_degistir(gorev, yeni_durum, kullanici_adi)
    except PermissionError as e:
        return str(e)
    except Exception as e:
        return f"Durum değiştirilemedi: {e}"
    gorev["updated_at"] = time.time()
    etiket = GOREV_DURUM_ETIKET.get(yeni_durum, yeni_durum)
    _audit_ve_kaydet(
        app, proje,
        f"Görev durumu değişti: '{gorev.get('task', '')}' → {etiket} ({yeni_durum})",
        "GOREV_DURUM_DEGISTI", str(gorev.get("task", "")),
    )
    return None


def erteleme_talebi_uygula(app, proje, gorev, kullanici_adi, yeni_tarih, neden):
    """`erteleme_talebi_olustur` → audit (`GOREV_ERTELENDI`) → senkron.

    Onaylanana kadar görevin `plan_date`/`due_date`'i değişmez.
    """
    if not isinstance(gorev, dict):
        return "Görev bulunamadı."
    if not str(kullanici_adi or "").strip():
        return "Aktif kullanıcı adı bulunamadı (Profil → Ad); erteleme talebi gönderilemez."
    if not str(yeni_tarih or "").strip():
        return "Yeni tarih boş olamaz."
    if not str(neden or "").strip():
        return "Mazeret boş olamaz."
    try:
        pl.erteleme_talebi_olustur(
            gorev, deney_bul(proje, gorev.get("experiment_id")),
            kullanici_adi, yeni_tarih, neden,
        )
    except PermissionError as e:
        return str(e)
    except Exception as e:
        return f"Erteleme talebi oluşturulamadı: {e}"
    gorev["updated_at"] = time.time()
    req = gorev.get("postpone_request") or {}
    _audit_ve_kaydet(
        app, proje,
        f"Erteleme talebi: '{gorev.get('task', '')}' "
        f"{req.get('previous_date') or '—'} → {yeni_tarih} (mazeret: {neden.strip()})",
        "GOREV_ERTELENDI", str(gorev.get("task", "")),
    )
    return None


def talep_kararini_uygula(app, proje, gorev, kullanici_adi, onayla):
    """`erteleme_talebini_karara_bagla` → audit (ONAY/RET) → senkron.

    Onayda `plan_date` + `due_date` talep edilen tarihe güncellenir; rette
    görev eski tarihinde kalır. Her iki durumda da durum `PLANNED`'a döner.
    """
    if not isinstance(gorev, dict):
        return "Görev bulunamadı."
    if not str(kullanici_adi or "").strip():
        return "Aktif kullanıcı adı bulunamadı (Profil → Ad); talep kararı verilemez."
    try:
        ok = pl.erteleme_talebini_karara_bagla(
            gorev, deney_bul(proje, gorev.get("experiment_id")),
            kullanici_adi, bool(onayla),
        )
    except PermissionError as e:
        return str(e)
    except Exception as e:
        return f"Talep kararı uygulanamadı: {e}"
    if not ok:
        return "Bu erteleme talebi zaten karara bağlanmış."
    gorev["updated_at"] = time.time()
    req = gorev.get("postpone_request") or {}
    if onayla:
        detay = (f"Erteleme onaylandı: '{gorev.get('task', '')}' → "
                 f"{req.get('requested_date') or gorev.get('plan_date') or '—'}")
        action = "GOREV_ERTELEME_ONAYLANDI"
    else:
        detay = (f"Erteleme reddedildi: '{gorev.get('task', '')}' "
                 f"(talep: {req.get('requested_by') or '—'}, mazeret: {req.get('reason') or '—'})")
        action = "GOREV_ERTELEME_REDDDEDILDI"
    _audit_ve_kaydet(app, proje, detay, action, str(gorev.get("task", "")))
    return None
