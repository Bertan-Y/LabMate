# -*- coding: utf-8 -*-
# share.py — LabMate Proje Paylaşım Modülü
# Tüm paylaşım mantığını tek yerde toplar:
# - parse_share_join_code()
# - ShareSignals — paylaşım sinyalleri
# - ShareMixin — WebBackend ve MainWindow tarafından kullanılan paylaşılan mantık
#
# Gelistirici: Bertan Yurteri

import base64
import hashlib
import io
import json
import os

from PyQt5.QtCore import QObject, QTimer, pyqtSignal
from PyQt5.QtWidgets import QApplication

from core import envanter_store as es


# ══════════════════════════════════════════════════════════════════════════════
#  Katılım Kodu Çözücü
# ══════════════════════════════════════════════════════════════════════════════

def parse_share_join_code(code):
    """Katılım kodundan (fid, otp) çıkarır.

    Desteklenen formatlar:
      - proje_adi::fid::otp   (3 parçalı)
      - fid::otp              (2 parçalı)
      - base64(proje_adi::fid::otp)  veya  base64(fid::otp)
    """
    code = (code or "").strip()
    if not code:
        return None, None

    def _from_parts(parts):
        parts = [p.strip() for p in parts if str(p).strip()]
        if len(parts) >= 3:
            return parts[-2], parts[-1]
        if len(parts) == 2:
            return parts[0], parts[1]
        return None, None

    fid = otp = None

    # Yöntem 1: Düz metin ( '::' ayracı ile)
    if "::" in code:
        fid, otp = _from_parts(code.split("::"))

    # Yöntem 2: Base64
    if not fid or not otp:
        try:
            pad = "=" * ((4 - len(code) % 4) % 4)
            decoded = base64.b64decode(code + pad).decode("utf-8")
            fid, otp = _from_parts(decoded.split("::"))
        except Exception:
            pass

    if fid and otp:
        return fid.strip(), otp.strip()
    return None, None


# ══════════════════════════════════════════════════════════════════════════════
#  Paylaşım Sinyalleri
# ══════════════════════════════════════════════════════════════════════════════

class ShareSignals(QObject):
    """Paylaşım iş akışı için thread-safe sinyaller.

    Ana pencere bu nesneyi ``self.share_signals`` olarak tutar ve
    ilgili slot'lara bağlar.  Worker thread'lerden ``.emit()`` ile
    UI thread'ine güvenli geçiş yapılır.
    """
    join_ready       = pyqtSignal(dict)   # Katılım tamamlandı, JSON veri hazır
    update_requested = pyqtSignal(dict)   # Proje güncelleme talebi


# ══════════════════════════════════════════════════════════════════════════════
#  ShareMixin — Paylaşılan İş Mantığı
# ══════════════════════════════════════════════════════════════════════════════

class ShareMixin:
    """WebBackend ve LabMateWindow tarafından kullanılan paylaşım mantığı.

    Method'lar ``drive``, ``keyring_mgr`` gibi bağımlılıkları parametre olarak
    alır; böylece mixin'in herhangi bir ``self.main_window`` veya ``self``
    referansına ihtiyacı kalmaz.

    Sinyal emit'leri mixin içinde yapılmaz — çağıran metod sorumludur.
    Bu sayede mixin PyQt signal/slot bağımlılığından arınmış olur.

    Kullanım Örneği (WebBackend):
        fid, otp, code = self._do_share_project(p, email, self.main_window.log_ekle,
                                                 self.main_window.drive, self.main_window.keyring_mgr)

    Kullanım Örneği (MainWindow):
        fid, otp, code = self._do_share_project(p, email, self.log_ekle,
                                                 self.drive, self.keyring_mgr)
    """

    # ── Yardımcılar ──────────────────────────────────────────────────────────

    @staticmethod
    def generate_share_code(proje_adi, fid, otp):
        """İnsan-okunabilir paylaşım kodu üretir: ``proje_adi::fid::otp``."""
        return f"{proje_adi}::{fid}::{otp}"

    # ── Envanter Paylaşım Yardımcıları ────────────────────────────────────────

    @staticmethod
    def _env_klasor_bul(drive, parent_id, ad):
        guvenli = str(ad).replace("\\", "\\\\").replace("'", "\\'")
        q = (
            f"name='{guvenli}' and '{parent_id}' in parents "
            "and mimeType='application/vnd.google-apps.folder' and trashed=false"
        )
        req = drive.service.files().list(q=q, fields="files(id)")
        res = drive._execute_with_timeout(req, timeout_seconds=30)
        if not res:
            return None
        files = res.get("files") or []
        return files[0].get("id") if files else None

    @staticmethod
    def _env_klasor_vya_olustur(drive, parent_id, ad):
        mevcut = ShareMixin._env_klasor_bul(drive, parent_id, ad)
        if mevcut:
            return mevcut
        return drive.create_drive_folder(ad, parent_id)

    @staticmethod
    def _env_yerel_icerik(hedef):
        yol = es.hedef_yolu(hedef)
        if not os.path.isfile(yol):
            return None
        try:
            with open(yol, encoding="utf-8") as f:
                return f.read()
        except OSError:
            return None

    @staticmethod
    def _env_json_yukle(drive, parent_id, dosya_adi, icerik):
        from googleapiclient.http import MediaIoBaseUpload

        guvenli = str(dosya_adi).replace("\\", "\\\\").replace("'", "\\'")
        q = f"'{parent_id}' in parents and name='{guvenli}' and trashed=false"
        req = drive.service.files().list(q=q, fields="files(id)")
        res = drive._execute_with_timeout(req, timeout_seconds=30)
        mevcut = None
        if res and res.get("files"):
            mevcut = res["files"][0].get("id")
        media = MediaIoBaseUpload(
            io.BytesIO(str(icerik).encode("utf-8")), mimetype="application/json",
        )
        if mevcut:
            req2 = drive.service.files().update(fileId=mevcut, media_body=media)
        else:
            req2 = drive.service.files().create(
                body={"name": dosya_adi, "parents": [parent_id]},
                media_body=media,
            )
        r = drive._execute_with_timeout(req2, timeout_seconds=60)
        if r is None:
            raise RuntimeError(f"envanter dosyasi yuklenemedi: {dosya_adi}")
        return r.get("id") if isinstance(r, dict) else None

    @staticmethod
    def _env_ref_indir(drive, fid):
        q = (
            f"'{fid}' in parents and name='envanter_ref.json' "
            "and mimeType='application/json' and trashed=false"
        )
        req = drive.service.files().list(q=q, fields="files(id)")
        res = drive._execute_with_timeout(req, timeout_seconds=30)
        files = (res or {}).get("files") or []
        if not files:
            return None
        veri = drive.download_json_by_file_id(files[0].get("id"))
        return veri if isinstance(veri, dict) else None

    @staticmethod
    def _env_paylasim_yap(p, email, fid, drive, log_fn):
        try:
            kok = getattr(drive, "folder_id", None)
            env_kok = ShareMixin._env_klasor_vya_olustur(drive, kok, "envanter") if kok else None
            lab_klasor = ShareMixin._env_klasor_vya_olustur(drive, env_kok, "lab") if env_kok else None
            if lab_klasor:
                if drive.share_folder(lab_klasor, email, role="writer",
                                      sendNotificationEmail=False):
                    log_fn("Lab envanter klasörü paylaşıldı.")
                else:
                    log_fn("UYARI: Lab envanter klasörü paylaşılamadı.")
                lab_icerik = ShareMixin._env_yerel_icerik(es.KAPSAM_LAB)
                if lab_icerik is not None:
                    ShareMixin._env_json_yukle(drive, lab_klasor, "envanter.json", lab_icerik)
            else:
                log_fn("UYARI: Lab envanter klasörü oluşturulamadı, envanter_ref.json lab_klasor_id boş kalabilir.")

            pid = str(p.get("id") or "").strip()
            proje_klasor = None
            projeler_kok = None
            if env_kok:
                projeler_kok = ShareMixin._env_klasor_vya_olustur(drive, env_kok, "projeler")
            if projeler_kok and pid:
                proje_klasor = ShareMixin._env_klasor_vya_olustur(drive, projeler_kok, pid)
            if proje_klasor:
                if drive.share_folder(proje_klasor, email, role="writer",
                                      sendNotificationEmail=False):
                    log_fn(f"Envanter proje klasörü paylaşıldı: {pid}")
                else:
                    log_fn(f"UYARI: Envanter proje klasörü paylaşılamadı: {pid}")
                proje_icerik = ShareMixin._env_yerel_icerik(pid)
                if proje_icerik is not None:
                    ShareMixin._env_json_yukle(
                        drive, proje_klasor, "envanter.json", proje_icerik,
                    )

            ref = {
                "lab_klasor_id": lab_klasor,
                "proje_klasor_id": proje_klasor,
                "envanter_kok_id": env_kok,
            }
            ShareMixin._env_json_yukle(
                drive, fid, "envanter_ref.json", json.dumps(ref, ensure_ascii=False),
            )
            if not str(ref.get("lab_klasor_id") or "").strip():
                log_fn("UYARI: envanter_ref.json lab_klasor_id boş — lab envanterine erişilemeyebilir.")
        except Exception as e:
            log_fn(f"Envanter paylaşım hatası: {e}")

    # ── Paylaşım Kodu Gösterimi ──────────────────────────────────────────────

    @staticmethod
    def _show_share_code(proje_adi, fid, otp, web_view=None):
        """Paylaşım kodunu JS modal ve/veya fallback MessageBox ile gösterir.

        Args:
            proje_adi: Proje adı.
            fid:       Drive klasör ID'si.
            otp:       Tek kullanımlık şifre.
            web_view:  QWebEngineView nesnesi (varsa JS modal denenir).
        """
        share_code = ShareMixin.generate_share_code(proje_adi, fid, otp)

        # Yöntem 1: JavaScript ile modal aç (varsa)
        if web_view is not None:
            try:
                escaped = json.dumps(share_code)
                web_view.page().runJavaScript(
                    f"if(typeof showProjectShareModal === 'function')"
                    f" showProjectShareModal(true, {escaped});"
                )
            except Exception as e:
                print(f"[Paylaşım] JS modal hatası: {e}")

        # Yöntem 2: Fallback — PyMessageBox + clipboard (garanti)
        def _show_fallback():
            from PyQt5.QtWidgets import QMessageBox

            msg = (
                f"Katılım Kodu:\n\n{share_code}\n\n"
                f"Bu kodu kopyalayıp paylaşın.\n"
                f"Kod sadece bir kez kullanılabilir."
            )

            clipboard = QApplication.clipboard()
            if clipboard:
                clipboard.setText(share_code)

            QMessageBox.information(
                None,
                "Paylaşım Kodu (Panoya Kopyalandı)",
                msg + "\n\nKod otomatik olarak panoya kopyalandi!",
            )

        QTimer.singleShot(500, _show_fallback)

    # ── Proje Paylaşım Mantığı ───────────────────────────────────────────────

    @staticmethod
    def _dizinleri_yaz_paylasim(p, email, fid, drive, log_fn):
        """Paylaşım sonrası e-posta dizinlerini günceller.

        * ``LabMate_Mine.json``  → kullanıcının kendi folder_id köküne proje
          kaydı (rol: owner). Aynı Google hesabıyla yeni makinede giriş
          yapılınca projeler bu dosyadan çekilir.
        * ``LabMate_Members.json`` → paylaşılan proje klasörüne üye listesi
          (üyeler bu dosyayı okuyabilir).

        Çağran ``_do_share_project`` worker thread'indedir; dizin işleri
        `_api_lock → _dizin_kilit` sırasıyla kendi içlerinde kilit alır
        (RLock yeniden girişi serbesttir). Hata yalnızca loglanır,
        paylaşımın sonucunu değiştirmez.
        """
        try:
            from core.drive import dizin_girdisi_olustur
        except Exception as e:
            log_fn(f"Dizin modülü yüklenemedi: {e}")
            return

        # 1) kendi köküne proje kaydı
        try:
            girdi = dizin_girdisi_olustur(p, rol="owner")
            if girdi:
                drive.dizin_guncelle(girdi)
        except Exception as e:
            log_fn(f"Proje dizini güncelleme hatasi: {e}")

        # 2) paylaşılan klasöre üye dizini: mevcut üyeler + paylaşılan kişi + sahip
        try:
            from core.uyeler import uyeyi_ekle
            uyeler = [dict(u) for u in (p.get("uyeler") or []) if isinstance(u, dict)]
            uyeyi_ekle(
                uyeler,
                ad=str(email).split("@")[0].replace(".", " ").replace("_", " ").title(),
                unvan="", email=email, rol="member",
            )
            # P1-5: ``about()`` başarısız olursa ``owner_email`` "Sahip"
            # gibi GEÇERSİZ bir değer alır. Bunu üyeliğe yazmak Members
            # dizinine çöp üye ("", "Sahip") eklerdi → guard: gerçek e-posta
            # yoksa üye olarak EKLENMEZ (proje paylaşımı/JSON yazımı bozulmaz).
            owner_email = str(p.get("owner_email") or "").strip()
            if owner_email and "@" in owner_email:
                uyeyi_ekle(uyeler, ad="", unvan="", email=owner_email, rol="owner")
            # Koşulsuz ezmek yerine birleştir (P1-6)
            drive.dizin_uyeleri_guncelle(uyeler, fid)
        except Exception as e:
            log_fn(f"Üye dizini yazma hatasi: {e}")

    @staticmethod
    def _do_share_project(p, email, log_fn, drive, keyring_mgr,
                          show_code_fn=None, web_view=None):
        """Proje paylaşım işlemini çalıştırır (Drive klasörü + zarf + paylaşım).

        Worker thread'den çağrılır — blocklayıcı Drive API çağrıları burada yapılır.
        UI signal emit'leri için ``show_code_fn`` callback'i kullanılır.

        Args:
            p:            Proje sözlüğü.
            email:        Paylaşılacak e-posta adresi.
            log_fn:       ``log_ekle`` gibi log yazan fonksiyon.
            drive:        ``DriveManager`` nesnesi.
            keyring_mgr:  ``LocalKeyringManager`` nesnesi.
            show_code_fn: ``_show_modern_share_code(proje_adi, fid, otp)`` callback (isteğe bağlı).
            web_view:     QWebEngineView (isteğe bağlı, JS modal için).

        Returns:
            (success, fid, otp, share_code) veya (False, None, None, None) hata durumunda.
        """
        from encryption import EncryptionManager

        try:
            # Drive klasörü oluştur
            log_fn("Paylaşım başlatılıyor...")
            fid = drive.get_or_create_project_folder(p["ad"])
            if not fid:
                log_fn("HATA: Drive klasörü oluşturulamadı!")
                return False, None, None, None

            log_fn(f"Klasör oluşturuldu: {fid}")

            # Dosyaları Drive'a yükle (throttled — quota koruması)
            import time
            for d in p.get("dosyalar", []):
                if d.get("type") == "file":
                    log_fn(f"Dosya yükleniyor: {d.get('name')}")
                    drive_file_id = drive.upload_data_file(d.get("path", ""), fid)
                    if drive_file_id:
                        d["drive_id"] = drive_file_id
                    time.sleep(2)  # Dosyalar arası throttle

            # Zarf şifreleme (Envelope Encryption)
            log_fn("Şifreleme anahtarı (PMK) alınıyor...")
            otp = EncryptionManager.generate_otp()
            pmk = keyring_mgr.get_pmk(p["id"])
            if not pmk:
                log_fn("HATA: PMK bulunamadı, zarf şifreleme yapılamıyor.")
                return False, None, None, None

            log_fn("Zarf şifreleniyor...")
            envelope = EncryptionManager.wrap_key(pmk, otp)
            email_hash = hashlib.sha256(email.encode()).hexdigest()[:16]
            envelope_name = f"invite_{email_hash}.key"

            from googleapiclient.http import MediaIoBaseUpload

            media = MediaIoBaseUpload(
                io.BytesIO(json.dumps(envelope).encode()),
                mimetype="application/json",
            )
            req = drive.service.files().create(
                body={"name": envelope_name, "parents": [fid]},
                media_body=media,
            )
            drive._execute_with_timeout(req, timeout_seconds=30)
            log_fn("Zarf Drive'a yüklendi.")

            # Proje JSON'unu Drive'a güncelle
            p["shared_drive_folder_id"] = fid
            did = drive.projeyi_yukle_veya_guncelle(p)
            if did:
                p["drive_id"] = did

            # Klasörü paylaş
            log_fn("Drive paylaşım izni veriliyor...")
            success = drive.share_folder(fid, email, role="writer")
            if not success:
                log_fn("HATA: Drive paylaşım izni verilemedi!")
                return False, None, None, None

            ShareMixin._env_paylasim_yap(p, email, fid, drive, log_fn)

            # Sahip bilgisini al
            p["shared_drive_folder_id"] = fid
            try:
                req = drive.service.about().get(fields="user")
                about = drive._execute_with_timeout(req, timeout_seconds=30)
                if about is not None:
                    p["owner_email"] = about.get("user", {}).get("emailAddress", "Sahip")
                else:
                    p["owner_email"] = "Sahip"
            except Exception:
                p["owner_email"] = "Sahip"

            # ── E-posta dizinleri (paylaşım anında) ──────────────────────────
            # LabMate_Mine.json  → kullanıcının kendi kökü: projenin kaydı.
            #                      (başka makinede girişte buradan çekilir)
            # LabMate_Members.json → paylaşılan klasör: üye listesi.
            # Dizin işleri kısa API çağrılarıdır; kilidi uzun tutmaz. Hata
            # paylaşımı asla engellemez.
            ShareMixin._dizinleri_yaz_paylasim(p, email, fid, drive, log_fn)

            # Paylaşım kodunu üret ve göster
            share_code = ShareMixin.generate_share_code(p["ad"], fid, otp)
            log_fn(f"Proje ({p['ad']}) paylaşıldı. OTP: {otp}")

            if show_code_fn is not None:
                show_code_fn(p["ad"], fid, otp)
            else:
                ShareMixin._show_share_code(p["ad"], fid, otp, web_view=web_view)

            return True, fid, otp, share_code

        except Exception as e:
            log_fn(f"Paylaşım hatası: {e}")
            return False, None, None, None

    # ── Projeye Katılma Mantığı ──────────────────────────────────────────────

    @staticmethod
    def _do_join_project(code, drive, keyring_mgr, log_fn, projeler_dict,
                         signal=None, show_code_fn=None, web_view=None):
        """Katılım kodunu çözer, Drive'dan proje JSON'unu indirir, zarfı açar.

        Worker thread'den çağrılır. Sinyal emit'i için ``signal`` parametresi kullanılır.

        Args:
            code:        Katılım kodu (``proje_adi::fid::otp`` veya ``fid::otp``).
            drive:       ``DriveManager`` nesnesi.
            keyring_mgr: ``LocalKeyringManager`` nesnesi.
            log_fn:      ``log_ekle`` gibi log yazan fonksiyon.
            projeler_dict: Proje sözlüğü (``self.projeler``).
            signal:      ``ShareSignals.join_ready`` veya ``pyqtSignal(dict)`` (isteğe bağlı).
            show_code_fn: (kullanılmıyor, gelecek genişletmeler için).
            web_view:    (kullanılmıyor, gelecek genişmetmeler için).

        Returns:
            json_data dict veya None hata durumunda.
        """
        from encryption import EncryptionManager

        fid, otp = parse_share_join_code(code)
        if not fid or not otp:
            log_fn("Geçersiz katılım kodu formatı.")
            return None

        log_fn("Drive üzerinde proje aranıyor ve şifreler çözülüyor...")

        try:
            # Drive'dan proje JSON'unu indir
            res = drive.get_shared_project_json(fid)
            if not res:
                log_fn("Erişim koduna ait dosya bulunamadı veya yetkiniz yok.")
                return None

            fn, json_data = res
            pid = json_data.get("id")
            if not pid:
                log_fn("Proje JSON'unda 'id' alanı bulunamadı.")
                return None

            try:
                ref = ShareMixin._env_ref_indir(drive, fid)
            except Exception as e:
                ref = None
                log_fn(f"Envanter referansı okunamadı: {e}")
            if isinstance(ref, dict):
                json_data["envanter_paylasim"] = {
                    "lab_klasor_id": ref.get("lab_klasor_id"),
                    "proje_klasor_id": ref.get("proje_klasor_id"),
                    "envanter_kok_id": ref.get("envanter_kok_id"),
                }

            # Zarf (.key) dosyasını indir ve çöz
            q = (
                f"'{fid}' in parents and name contains 'invite_' "
                f"and name contains '.key' and trashed=false"
            )
            req = drive.service.files().list(
                q=q,
                fields="files(id, name)",
                supportsAllDrives=True,
                includeItemsFromAllDrives=True,
            )
            list_result = drive._execute_with_timeout(req, timeout_seconds=30)
            files = list_result.get("files", []) if list_result else []

            if files:
                envelope_id = files[0]["id"]
                request = drive.service.files().get_media(fileId=envelope_id)
                fh = io.BytesIO()
                from googleapiclient.http import MediaIoBaseDownload

                downloader = MediaIoBaseDownload(fh, request)
                done = False
                while not done:
                    _, done = downloader.next_chunk()
                envelope = json.loads(fh.getvalue().decode())

                try:
                    pmk = EncryptionManager.unwrap_key(envelope, otp)
                    if keyring_mgr is not None:
                        keyring_mgr.sync_pmk(pid, pmk)
                        log_fn("PMK başarıyla çözüldü ve kaydedildi.")
                except Exception as e:
                    log_fn(f"Şifre çözme hatası (OTP geçersiz olabilir): {e}")
                    return None

                # Zarf SİLİNMEZ — aynı katılım kodunun ikinci bir makinede
                # (PMK kurtarma) tekrar kullanılabilmesi için korunur.
                log_fn("Zarf korundu (yeniden kullanılabilir).")

            json_data["shared_drive_folder_id"] = fid

            # ── E-posta dizini: katılım kaydını kendi köküne yaz ────────────
            # LabMate_Mine.json → aynı Google hesabıyla başka bir makinede
            # giriş yapılınca bu proje oradan çekilir. Hata katılığı engellemez.
            try:
                from core.drive import dizin_girdisi_olustur
                girdi = dizin_girdisi_olustur(json_data, rol="member")
                if girdi:
                    drive.dizin_guncelle(girdi)
            except Exception as e:
                log_fn(f"Proje dizini güncelleme hatasi: {e}")

            # Sinyal emit et (UI thread'ine geçiş)
            if signal is not None:
                signal.emit(json_data)

            return json_data

        except Exception as e:
            log_fn(f"Katılım hatası: {e}")
            return None
