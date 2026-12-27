# -*- coding: utf-8 -*-
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})
import copy as _copy
import math

from PyQt5.QtCore import Qt, QTimer
from PyQt5.QtGui import QColor
from PyQt5.QtWidgets import (
    QDialog, QHBoxLayout, QVBoxLayout, QLabel, QFrame,
    QGraphicsDropShadowEffect, QPushButton, QScrollArea,
    QTextEdit, QApplication,
)

from core.ui_kit import make_btn, make_label
from core.theme import get_style
from core.dialogs_project import (
    env_goster_sayi, env_sayi,
    kullanici_proje_kumeleri, ProsedurDialog,
)


def pros_sure_to_ms(duration, unit):
    n = env_sayi(duration, 0.0)
    if not n > 0:
        return 0
    k = str(unit or "dk").strip().casefold()
    if k == "sn":
        return int(round(n * 1000))
    if k == "saat":
        return int(round(n * 3600000))
    if k in ("gün", "gun"):
        return int(round(n * 86400000))
    return int(round(n * 60000))


def pros_adim_metni(a):
    if isinstance(a, str):
        return a
    if not a:
        return ""
    if a.get("type") == "wait":
        return f"Bekleme: {a.get('duration', '')} {a.get('unit') or 'dk'}"
    return str(a.get("text") or "")


def pros_adim_malzemeleri(kayit):
    if not isinstance(kayit, dict):
        return []
    out = list(kayit.get("malzemeler") or [])
    for a in (kayit.get("adimlar") or []):
        if isinstance(a, dict) and isinstance(a.get("malzeme"), dict) and a["malzeme"].get("env_id"):
            out.append(a["malzeme"])
    return out


def env_malzeme_durum(m, env_map):
    if not isinstance(m, dict) or not m.get("env_id"):
        return ""
    kayit = env_map.get(str(m.get("env_id")))
    if not kayit:
        return ""
    miktar = env_sayi(kayit.get("miktar"), 0.0)
    esik = env_sayi(kayit.get("uyari_esigi"), 0.0)
    ad = str(m.get("name") or kayit.get("ad") or str(m.get("env_id")))
    if miktar <= 0:
        return f"{ad}: malzeme envanterde bitmiştir"
    if esik > 0 and miktar <= esik:
        return f"{ad}: envanterde azalmıştır ({env_goster_sayi(miktar)} {kayit.get('birim') or ''})"
    return ""


def pros_durum_kontrol(malzemeler, env_kaynak=None):
    sorunlu = []
    gorulen = set()
    liste = malzemeler if isinstance(malzemeler, list) else []
    if env_kaynak is None:
        env_map = {}
        try:
            from core import envanter_store as _es
            env_map = dict(_es.tumunu_oku())
        except Exception:
            env_map = {}
    elif isinstance(env_kaynak, dict):
        env_map = env_kaynak
    else:
        env_map = {str(k.get("eid") or ""): k for k in env_kaynak if isinstance(k, dict)}
    for m in liste:
        if not isinstance(m, dict) or not m.get("env_id"):
            continue
        key = str(m.get("env_id"))
        if key in gorulen:
            continue
        gorulen.add(key)
        kayit = env_map.get(key)
        if not kayit:
            continue
        miktar = env_sayi(kayit.get("miktar"), 0.0)
        esik = env_sayi(kayit.get("uyari_esigi"), 0.0)
        ad = str(m.get("name") or kayit.get("ad") or key)
        if miktar <= 0:
            sorunlu.append({"ad": ad, "durum": "bitti", "detay": f"{ad}: envanterde bitti"})
        elif esik > 0 and miktar <= esik:
            sorunlu.append({
                "ad": ad, "durum": "azaldi",
                "detay": f"{ad}: envanterde azaldı ({env_goster_sayi(miktar)} {kayit.get('birim') or ''})",
            })
    return sorunlu


def stok_dus(app, pid, malzemeler):
    if not pid or not isinstance(malzemeler, list):
        return []
    wb = getattr(app, "web_backend", None)
    if wb is not None and hasattr(wb, "prosedur_stok_dus"):
        try:
            return wb.prosedur_stok_dus(str(pid), malzemeler) or []
        except Exception:
            pass
    try:
        from core import envanter_store as es
        from core.backend_web import ensure_migrated
        projeler = getattr(app, "projeler", None) or {}
        ensure_migrated(projeler)
        kume = kullanici_proje_kumeleri(app)
        sonuclar = []
        dustu = False
        kullanilan_eid = set()
        for m in malzemeler:
            if not isinstance(m, dict):
                continue
            ad = str(m.get("name") or m.get("ad") or "").strip()
            env_id = str(m.get("env_id") or m.get("eid") or "").strip()
            if not ad and not env_id:
                continue
            if env_id and env_id in kullanilan_eid:
                continue
            ham = m.get("amount", m.get("miktar"))
            if ham is None or str(ham).strip() == "":
                sonuclar.append({
                    "ad": ad or env_id, "dusulen": 0.0, "kalan": None,
                    "kisitli": False, "bulunamadi": True, "eksik": True,
                })
                continue
            try:
                miktar = float(str(ham).strip().replace(",", "."))
                if not math.isfinite(miktar):
                    raise ValueError("geçersiz")
            except (TypeError, ValueError):
                sonuclar.append({
                    "ad": ad or env_id, "dusulen": 0.0, "kalan": None,
                    "kisitli": False, "bulunamadi": True, "eksik": True,
                })
                continue
            if miktar < 0:
                miktar = 0.0
            birim = str(m.get("unit") or m.get("birim") or "")
            hedef = es.dusme_hedefi(str(pid), env_id, ad, kume)
            if not hedef:
                sonuclar.append({"ad": ad or env_id, "dusulen": 0.0, "kalan": None, "kisitli": False, "bulunamadi": True})
                continue
            kayit, yol = hedef
            bulunan_eid = str(kayit.get("eid") or "")
            if bulunan_eid and bulunan_eid in kullanilan_eid:
                continue
            if bulunan_eid:
                kullanilan_eid.add(bulunan_eid)
            try:
                onceki = float(str(kayit.get("miktar") or 0).strip().replace(",", "."))
            except (TypeError, ValueError):
                onceki = 0.0
            try:
                azalt_sonuc = es.azalt(yol, str(kayit.get("eid") or ""), miktar, birim)
            except (TypeError, ValueError):
                sonuclar.append({"ad": kayit.get("ad") or ad, "dusulen": 0.0, "kalan": onceki, "kisitli": False, "bulunamadi": True})
                continue
            yeni = float(azalt_sonuc.get("yeni_miktar") or 0.0)
            sonuclar.append({
                "ad": kayit.get("ad") or ad,
                "dusulen": round(onceki - yeni, 6),
                "kalan": yeni,
                "kisitli": bool(azalt_sonuc.get("kisitli")),
                "bulunamadi": False,
            })
            try:
                wb2 = getattr(app, "web_backend", None)
                if wb2 is not None and hasattr(wb2, "_env_bastirma_sifirla"):
                    wb2._env_bastirma_sifirla(azalt_sonuc.get("kayit"))
            except Exception:
                pass
            dustu = True
        if dustu:
            try:
                wb3 = getattr(app, "web_backend", None)
                if wb3 is not None and hasattr(wb3, "_envanter_guncelle_sync"):
                    wb3._envanter_guncelle_sync()
            except Exception:
                pass
        return sonuclar
    except Exception:
        return []


def stok_ozet_metin(sonuclar, malzemeler):
    satirlar = stok_ozet_satirlari(sonuclar, malzemeler)
    if not satirlar:
        return "Stok düşülecek kayıt bulunamadı."
    return "\n".join(s[1] for s in satirlar)


def stok_ozet_satirlari(sonuclar, malzemeler):
    if not sonuclar:
        return []
    birim_map = {}
    for m in (malzemeler or []):
        if isinstance(m, dict):
            birim_map[str(m.get("name") or "")] = str(m.get("unit") or "")
    satirlar = []
    for s in sonuclar:
        birim = birim_map.get(str(s.get("ad") or ""), "")
        if s.get("bulunamadi"):
            satirlar.append(("bulunamadi", f"• {s.get('ad')} bulunamadı", "#facc15"))
        elif s.get("kisitli"):
            satirlar.append(("kisitli", f"• {s.get('ad')} kısıtlı (düştü: {env_goster_sayi(s.get('dusulen'))} {birim})", "#facc15"))
        else:
            onceki = (float(s.get("kalan") or 0) + float(s.get("dusulen") or 0))
            satirlar.append(("ok", f"• {s.get('ad')} {env_goster_sayi(onceki)}{birim}→{env_goster_sayi(s.get('kalan'))}{birim}", "#4fdbc8"))
    return satirlar


class CokluOnayDialog(QDialog):
    def __init__(self, baslik, mesaj, butonlar, parent=None):
        super().__init__(parent)
        self.setWindowTitle(baslik)
        self.setWindowFlags(Qt.Dialog | Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint)
        self.setAttribute(Qt.WA_TranslucentBackground)
        self.setStyleSheet(get_style())
        self.secim = None
        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        container = QFrame(self)
        container.setStyleSheet("""
            QFrame {
                background-color: rgba(24, 24, 27, 250);
                border: 1px solid rgba(255, 255, 255, 20);
                border-radius: 12px;
            }
        """)
        shadow = QGraphicsDropShadowEffect(self)
        shadow.setBlurRadius(20)
        shadow.setColor(QColor(0, 0, 0, 150))
        shadow.setOffset(0, 8)
        container.setGraphicsEffect(shadow)
        cl = QVBoxLayout(container)
        cl.setContentsMargins(24, 24, 24, 24)
        cl.setSpacing(14)
        title = QLabel(baslik)
        title.setStyleSheet("font-size: 16px; font-weight: bold; color: #A78BFA; background-color: transparent;")
        cl.addWidget(title)
        text = QLabel(mesaj)
        text.setWordWrap(True)
        text.setStyleSheet("font-size: 13px; color: #D1D5DB; background-color: transparent;")
        cl.addWidget(text)
        row = QHBoxLayout()
        row.addStretch()
        for b in (butonlar or []):
            metin = str(b.get("metin") or "Evet")
            deger = b.get("deger")
            renk = b.get("renk") or "#4B5563"
            btn = QPushButton(metin)
            btn.setCursor(Qt.PointingHandCursor)
            btn.setStyleSheet(f"""
                QPushButton {{
                    background-color: {renk};
                    color: #111827;
                    border: none;
                    border-radius: 6px;
                    padding: 8px 18px;
                    font-size: 13px;
                    font-weight: 600;
                }}
                QPushButton:hover {{ background-color: {renk}dd; }}
            """)
            btn.clicked.connect(lambda _=False, d=deger: self._sec(d))
            row.addWidget(btn)
        cl.addLayout(row)
        layout.addWidget(container)
        self.setMinimumWidth(420)

    def _sec(self, deger):
        self.secim = deger
        self.accept()

    @classmethod
    def sor(cls, parent, baslik, mesaj, butonlar):
        dlg = cls(baslik, mesaj, butonlar, parent)
        dlg.exec_()
        return dlg.secim


class ProsedurGuncelleDialog(ProsedurDialog):
    def __init__(self, prosedur, parent=None):
        super().__init__(None, prosedur, None, parent)


class ProsedurRunDialog(QDialog):
    def __init__(self, kopya, pid, app, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Prosedür Çalıştırma")
        self.setWindowFlags(Qt.Dialog | Qt.FramelessWindowHint)
        self.setAttribute(Qt.WA_TranslucentBackground)
        self.setStyleSheet(get_style())
        self.kopya = _copy.deepcopy(kopya) if isinstance(kopya, dict) else {}
        self.pid = str(pid or "")
        self.app = app
        self.aktif = 0
        self.tamamlanan = []
        self.bitis_ts = 0
        self.stok_dustu = False
        self._sonuc_satirlari = []

        adimlar = []
        for a in (self.kopya.get("adimlar") or []):
            if isinstance(a, str):
                adimlar.append({"type": "step", "text": a})
            elif isinstance(a, dict):
                if a.get("type") == "wait" or a.get("text"):
                    adimlar.append(a)
        self.kopya["adimlar"] = adimlar

        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        container = QFrame(self)
        container.setStyleSheet("""
            QFrame {
                background-color: rgba(12, 18, 40, 0.97);
                border: 1px solid rgba(79, 219, 200, 0.4);
                border-radius: 12px;
            }
        """)
        shadow = QGraphicsDropShadowEffect(self)
        shadow.setBlurRadius(24)
        shadow.setColor(QColor(0, 0, 0, 160))
        shadow.setOffset(0, 8)
        container.setGraphicsEffect(shadow)
        cl = QVBoxLayout(container)
        cl.setContentsMargins(24, 24, 24, 24)
        cl.setSpacing(12)

        self.lbl_ad = QLabel(f"{self.kopya.get('ad') or 'Prosedür'} — Çalışıyor")
        self.lbl_ad.setStyleSheet("font-size: 16px; font-weight: bold; color: #4fdbc8; background: transparent;")
        cl.addWidget(self.lbl_ad)

        self.scroll = QScrollArea()
        self.scroll.setWidgetResizable(True)
        self.scroll.setStyleSheet("QScrollArea { border: none; background: transparent; }")
        self.body = QWidget()
        self.body.setStyleSheet("background: transparent;")
        self.body_lay = QVBoxLayout(self.body)
        self.body_lay.setContentsMargins(0, 0, 0, 0)
        self.body_lay.setSpacing(10)
        self.scroll.setWidget(self.body)
        cl.addWidget(self.scroll, 1)

        self.btn_row = QHBoxLayout()
        self.btn_row.addStretch()
        self.btn_ilerlet = make_btn("İlerlet →", "btn_primary")
        self.btn_kapat = make_btn("Kapat", "btn_secondary")
        self.btn_ilerlet.clicked.connect(self._ilerlet)
        self.btn_kapat.clicked.connect(self.reject)
        self.btn_row.addWidget(self.btn_ilerlet)
        self.btn_row.addWidget(self.btn_kapat)
        cl.addLayout(self.btn_row)

        layout.addWidget(container)
        self.resize(560, 520)

        self._timer = QTimer(self)
        self._timer.setInterval(250)
        self._timer.timeout.connect(self._tick)
        self._ciz()

    def _temizle_body(self):
        while self.body_lay.count():
            item = self.body_lay.takeAt(0)
            w = item.widget()
            if w is not None:
                w.deleteLater()

    def _tamam_paneli(self):
        self._temizle_body()
        box = QFrame()
        box.setStyleSheet("QFrame { background: rgba(79,219,200,0.08); border: 1px solid rgba(79,219,200,0.5); border-radius: 8px; padding: 8px; }")
        b = QVBoxLayout(box)
        b.addWidget(make_label("✓ Tüm adımlar tamamlandı.", bold=True, color="#4fdbc8"))
        self.body_lay.addWidget(box)
        self.btn_ilerlet.setVisible(False)
        self.lbl_ad.setText(f"{self.kopya.get('ad') or 'Prosedür'} — Tamamlandı")
        if not self.stok_dustu:
            self.stok_dustu = True
            malzemeler = pros_adim_malzemeleri(self.kopya)
            # env_id tekilli: aynı kayıt iki kez düşürülmez
            gorulen = set()
            tek = []
            for m in malzemeler:
                eid_m = str(m.get("env_id") or m.get("eid") or "")
                if eid_m:
                    if eid_m in gorulen:
                        continue
                    gorulen.add(eid_m)
                tek.append(m)
            malzemeler = tek
            sonuclar = stok_dus(self.app, self.pid, malzemeler)
            self._sonuc_satirlari = stok_ozet_satirlari(sonuclar, malzemeler)
            ozet = QFrame()
            ozet.setStyleSheet("QFrame { background: rgba(79,219,200,0.05); border: 1px solid rgba(79,219,200,0.35); border-radius: 8px; padding: 8px; }")
            ol = QVBoxLayout(ozet)
            ol.addWidget(make_label("Stok Düşüldü" if sonuclar else "Stok düşülecek malzeme yok.", bold=True, size=11, color="#6b7394"))
            if sonuclar:
                for _, metin, renk in self._sonuc_satirlari:
                    ol.addWidget(make_label(metin, color=renk))
            else:
                ol.addWidget(make_label("Stok düşülecek kayıt bulunamadı.", color="#6b7394"))
            self.body_lay.addWidget(ozet)
            self.body_lay.addStretch()

    def _ciz(self):
        adimlar = self.kopya.get("adimlar") or []
        if self.aktif >= len(adimlar):
            self._tamam_paneli()
            return
        self._temizle_body()
        self.btn_ilerlet.setVisible(True)

        if self.tamamlanan:
            done_box = QFrame()
            done_box.setStyleSheet("QFrame { background: rgba(255,255,255,0.03); border: 1px solid #1e2d4a; border-radius: 8px; padding: 6px; }")
            dl = QVBoxLayout(done_box)
            dl.addWidget(make_label("Tamamlanan:", bold=True, size=11, color="#6b7394"))
            for a in self.tamamlanan[-5:]:
                dl.addWidget(make_label("✓ " + pros_adim_metni(a), color="#4fdbc8", size=12))
            self.body_lay.addWidget(done_box)

        malz_box = QFrame()
        malz_box.setStyleSheet("QFrame { background: rgba(79,219,200,0.05); border: 1px solid rgba(79,219,200,0.25); border-radius: 8px; padding: 6px; }")
        ml = QVBoxLayout(malz_box)
        ml.addWidget(make_label("Malzemeler:", bold=True, size=11, color="#4fdbc8"))
        env_map = {}
        try:
            from core import envanter_store as _es
            env_map = dict(_es.tumunu_oku())
        except Exception:
            env_map = {}
        # tam liste = prosedür malzemeleri ∪ adım malzemeleri (env_id tekilli)
        gorulen_m = set()
        for m in pros_adim_malzemeleri(self.kopya):
            if not isinstance(m, dict):
                continue
            eid_m = str(m.get("env_id") or m.get("eid") or "")
            if eid_m:
                if eid_m in gorulen_m:
                    continue
                gorulen_m.add(eid_m)
            satir = f"{m.get('name') or ''} {m.get('amount') if m.get('amount') is not None else ''} {m.get('unit') or ''}".strip()
            durum = env_malzeme_durum(m, env_map)
            renk = "#ff5451" if durum else "#4fdbc8"
            ml.addWidget(make_label(satir + ((" — " + durum) if durum else ""), color=renk, size=12))
        self.body_lay.addWidget(malz_box)

        a = adimlar[self.aktif]
        if a.get("type") == "wait":
            self.btn_ilerlet.setVisible(False)
            box = QFrame()
            box.setStyleSheet("QFrame { background: rgba(250,204,21,0.05); border: 1px solid rgba(250,204,21,0.4); border-radius: 8px; padding: 10px; }")
            b = QVBoxLayout(box)
            b.addWidget(make_label(f"⏳ Bekleme: {a.get('duration')} {a.get('unit') or 'dk'}", bold=True, color="#facc15"))
            self.lbl_sayac = make_label(self._sayac_metni(), bold=True, size=18, color="#e2e8f8")
            b.addWidget(self.lbl_sayac)
            if self._timer.isActive():
                b.addWidget(make_label("Geri sayım sürüyor…", color="#facc15", size=11))
            else:
                btn_baslat = make_btn("Başlat", "btn_primary")
                btn_baslat.clicked.connect(self._wait_baslat)
                b.addWidget(btn_baslat)
            self.body_lay.addWidget(box)
        else:
            box = QFrame()
            box.setStyleSheet("QFrame { background: rgba(79,219,200,0.05); border: 1px solid rgba(79,219,200,0.4); border-radius: 8px; padding: 10px; }")
            b = QVBoxLayout(box)
            b.addWidget(make_label(f"Adım {self.aktif + 1} / {len(adimlar)}", bold=True, size=11, color="#6b7394"))
            txt = QTextEdit()
            txt.setReadOnly(True)
            txt.setPlainText(str(a.get("text") or ""))
            txt.setFixedHeight(80)
            b.addWidget(txt)
            if a.get("aciklama"):
                b.addWidget(make_label(str(a.get("aciklama")), color="#6b7394", size=11))
            mw = a.get("malzeme")
            if isinstance(mw, dict) and mw.get("name"):
                b.addWidget(make_label(
                    f"{mw.get('name')} {mw.get('amount') if mw.get('amount') is not None else ''} {mw.get('unit') or ''}".strip(),
                    color="#4fdbc8", size=12,
                ))
            self.body_lay.addWidget(box)
        self.body_lay.addStretch()

    def _sayac_metni(self):
        if hasattr(self, "_kalan_metni"):
            return self._kalan_metni
        adimlar = self.kopya.get("adimlar") or []
        if self.aktif < len(adimlar) and adimlar[self.aktif].get("type") == "wait":
            ms = pros_sure_to_ms(adimlar[self.aktif].get("duration"), adimlar[self.aktif].get("unit"))
            return self._format_ms(ms)
        return "00:00"

    def _wait_baslat(self):
        adimlar = self.kopya.get("adimlar") or []
        if self.aktif >= len(adimlar):
            return
        a = adimlar[self.aktif]
        if a.get("type") != "wait":
            return
        ms = pros_sure_to_ms(a.get("duration"), a.get("unit"))
        if ms <= 0:
            self._adim_tamamla(True)
            return
        self.bitis_ts = int(datetime.datetime.now().timestamp() * 1000) + ms
        self._kalan_metni = self._format_ms(ms)
        self._timer.start()
        self._ciz()

    def _tick(self):
        kalan = self.bitis_ts - int(datetime.datetime.now().timestamp() * 1000)
        if kalan <= 0:
            self._timer.stop()
            for _ in range(3):
                QTimer.singleShot(0, QApplication.beep)
            try:
                sistem_bildirimi("LabMate", "Bekleme süresi tamamlandı.")
            except Exception:
                pass
            tray = getattr(self.app, "tray_icon", None)
            if tray is not None:
                try:
                    tray.showMessage("LabMate", "Bekleme süresi tamamlandı.")
                except Exception:
                    pass
            adimlar = self.kopya.get("adimlar") or []
            metin = pros_adim_metni(adimlar[self.aktif]) if self.aktif < len(adimlar) else ""
            self._adim_tamamla(True, metin)
            return
        self._kalan_metni = self._format_ms(kalan)
        if hasattr(self, "lbl_sayac") and self.lbl_sayac is not None:
            self.lbl_sayac.setText(self._kalan_metni)

    @staticmethod
    def _format_ms(ms):
        s = max(0, int((ms + 999) // 1000))
        saat = s // 3600
        dk = (s % 3600) // 60
        sn = s % 60
        if saat > 0:
            return f"{saat}:{dk:02d}:{sn:02d}"
        return f"{dk:02d}:{sn:02d}"

    def _ilerlet(self):
        if self._timer.isActive():
            return
        adimlar = self.kopya.get("adimlar") or []
        if self.aktif >= len(adimlar):
            return
        if adimlar[self.aktif].get("type") == "wait":
            return
        self._adim_tamamla(False)

    def _adim_tamamla(self, otomatik, metin=None):
        adimlar = self.kopya.get("adimlar") or []
        if self.aktif >= len(adimlar):
            self._ciz()
            return
        self.tamamlanan.append(adimlar[self.aktif])
        self.aktif += 1
        if otomatik and metin:
            try:
                sistem_bildirimi("LabMate", f"Bekleme tamamlandı: {metin}")
            except Exception:
                pass
        self._ciz()

    def reject(self):
        self._timer.stop()
        super().reject()
