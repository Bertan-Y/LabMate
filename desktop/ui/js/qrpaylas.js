        // =========================================================================
        //  qrpaylas.js — Prosedür QR Paylaşımı (alan adı uyumlu / mobil parite)
        //  Şema: labmate://procedure-import?v=1&d=<base64url(gzip(json)))>
        //  Payload alan adları qr_procedure_share.py ile birebir aynıdır:
        //    malzeme: ad / miktar / derisim_birimi / hazirlama_hacmi_ml / mol_agirligi
        //    adım:    stepOrder / type / action / durationSeconds / temperature / notes
        //  gzip için Web CompressionStream (Qt WebEngine Chromium 80+) kullanılır;
        //  destek yoksa encode null döner → kullanıcıya uyarı + kopyala fallback.
        // =========================================================================

        function prosedurQrPayload(pros) {
            // Masaüstü prosedür → mobil uyumlu QR payload.
            // Map: name→ad, amount→miktar, duration_seconds→durationSeconds
            // (qr_procedure_share.py::encode_procedure_qr_uri ile aynı çıktı şeması)
            const p = pros || {};
            const malzemeler = [];
            const malzKaynak = Array.isArray(p.malzemeler) ? p.malzemeler : [];
            for (let i = 0; i < malzKaynak.length; i++) {
                const m = malzKaynak[i];
                if (!m || typeof m !== 'object') continue;
                malzemeler.push({
                    ad: (m.ad != null && m.ad !== '') ? m.ad : ((m.name != null) ? m.name : ''),
                    miktar: (m.miktar != null) ? m.miktar : ((m.amount != null) ? m.amount : ''),
                    derisim_birimi: (m.derisim_birimi != null) ? m.derisim_birimi : null,
                    hazirlama_hacmi_ml: (m.hazirlama_hacmi_ml != null) ? m.hazirlama_hacmi_ml : null,
                    mol_agirligi: (m.mol_agirligi != null) ? m.mol_agirligi : null
                });
            }
            const adimlar = [];
            const adimKaynak = Array.isArray(p.protocol_steps) ? p.protocol_steps : [];
            for (let i = 0; i < adimKaynak.length; i++) {
                const s = adimKaynak[i];
                if (!s || typeof s !== 'object') continue;
                const sure = (s.durationSeconds !== undefined)
                    ? s.durationSeconds
                    : ((s.duration_seconds !== undefined) ? s.duration_seconds : null);
                adimlar.push({
                    stepOrder: (s.stepOrder !== undefined) ? s.stepOrder : (i + 1),
                    type: (s.type !== undefined) ? s.type : 'ACTION',
                    action: (s.action !== undefined) ? s.action : '',
                    durationSeconds: sure,
                    temperature: (s.temperature !== undefined) ? s.temperature : null,
                    notes: (s.notes !== undefined) ? s.notes : null
                });
            }
            return {
                v: 1,
                ad: (p.ad != null && p.ad !== '')
                    ? p.ad
                    : ((p.name != null && p.name !== '') ? p.name : 'Prosedür'),
                adimlar: (p.adimlar != null) ? p.adimlar : '',
                malzemeler: malzemeler,
                protocol_steps: adimlar
            };
        }

        function prosQrB64url(bytes) {
            let bin = '';
            for (let i = 0; i < bytes.length; i++) {
                bin += String.fromCharCode(bytes[i]);
            }
            return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
        }

        function prosQrB64urlCoz(b64) {
            let t = String(b64 || '').replace(/-/g, '+').replace(/_/g, '/');
            while (t.length % 4 !== 0) t += '=';
            const bin = atob(t);
            const bytes = new Uint8Array(bin.length);
            for (let i = 0; i < bin.length; i++) {
                bytes[i] = bin.charCodeAt(i);
            }
            return bytes;
        }

        async function prosQrAkisMetni(akis) {
            // ReadableStream'i Uint8Array'e indirger (Response(stream) uyumluluk riski yok)
            const reader = akis.getReader();
            const parcalar = [];
            for (;;) {
                const son = await reader.read();
                if (son.done) break;
                if (son.value) parcalar.push(son.value);
            }
            let toplam = 0;
            for (let i = 0; i < parcalar.length; i++) {
                toplam += parcalar[i].length;
            }
            const cikti = new Uint8Array(toplam);
            let ofset = 0;
            for (let i = 0; i < parcalar.length; i++) {
                cikti.set(parcalar[i], ofset);
                ofset += parcalar[i].length;
            }
            return cikti;
        }

        async function prosQrGzipSikistir(bytes) {
            const cs = new CompressionStream('gzip');
            return prosQrAkisMetni(new Blob([bytes]).stream().pipeThrough(cs));
        }

        async function prosQrGzipCoz(bytes) {
            const ds = new DecompressionStream('gzip');
            return prosQrAkisMetni(new Blob([bytes]).stream().pipeThrough(ds));
        }

        async function encodeProsedurQrUri(payload) {
            // gzip + base64url URI üret; destek yoksa null (uyarı fallback'i show tarafında)
            if (typeof CompressionStream === 'undefined' || typeof Blob === 'undefined') {
                return null;
            }
            try {
                const bytes = new TextEncoder().encode(JSON.stringify(payload));
                const sikismis = await prosQrGzipSikistir(bytes);
                return 'labmate://procedure-import?v=1&d=' + prosQrB64url(sikismis);
            } catch (e) {
                return null;
            }
        }

        function prosQrBolumAyr(uriMetin) {
            // URI ya da düz b64url → d parçası; geçersizse null
            const text = String(uriMetin || '').trim();
            if (!text) return null;
            if (text.indexOf('labmate://') === 0) {
                const sorgIdx = text.indexOf('?');
                if (sorgIdx === -1) return null;
                const yol = text.slice('labmate://'.length, sorgIdx);
                if (yol !== 'procedure-import') return null;
                const params = new URLSearchParams(text.slice(sorgIdx + 1));
                return params.get('d') || null;
            }
            return text;
        }

        async function decodeProsedurQrUri(uri) {
            // Python decode_procedure_qr_uri paritesi: gzip → JSON; bozuk → null
            try {
                if (typeof DecompressionStream === 'undefined' || typeof Blob === 'undefined') {
                    return null;
                }
                const b64 = prosQrBolumAyr(uri);
                if (!b64) return null;
                const ham = await prosQrGzipCoz(prosQrB64urlCoz(b64));
                const data = JSON.parse(new TextDecoder().decode(ham));
                if (!data || typeof data !== 'object') return null;

                const adimlar = [];
                const kaynak = Array.isArray(data.protocol_steps) ? data.protocol_steps : [];
                for (let i = 0; i < kaynak.length; i++) {
                    const s = kaynak[i];
                    if (!s || typeof s !== 'object') continue;
                    const sure = (s.durationSeconds !== undefined)
                        ? s.durationSeconds
                        : ((s.duration_seconds !== undefined) ? s.duration_seconds : null);
                    const adim = {};
                    for (const k in s) {
                        if (Object.prototype.hasOwnProperty.call(s, k)) adim[k] = s[k];
                    }
                    adim.durationSeconds = sure;
                    adim.duration_seconds = sure;
                    adimlar.push(adim);
                }

                return {
                    ad: (data.ad != null && data.ad !== '') ? data.ad : 'İçe Aktarılan Prosedür',
                    adimlar: (data.adimlar != null) ? data.adimlar : '',
                    malzemeler: Array.isArray(data.malzemeler) ? data.malzemeler : [],
                    protocol_steps: adimlar
                };
            } catch (e) {
                return null;
            }
        }

        function prosedurQrIcerVeri(payload) {
            // Mobil payload → masaüstü kayıt şeması (ters map)
            // ad→name, miktar→amount, durationSeconds→duration_seconds
            if (!payload || typeof payload !== 'object') return null;
            const ad = String(payload.ad || '').trim() || 'İçe Aktarılan Prosedür';

            const malzemeler = [];
            const malzKaynak = Array.isArray(payload.malzemeler) ? payload.malzemeler : [];
            for (let i = 0; i < malzKaynak.length; i++) {
                const m = malzKaynak[i];
                if (!m || typeof m !== 'object') continue;
                const name = String((m.ad != null) ? m.ad : (m.name || '')).trim();
                if (!name) continue;
                malzemeler.push({
                    name: name,
                    amount: (m.miktar != null) ? m.miktar : ((m.amount != null) ? m.amount : ''),
                    unit: m.unit || '',
                    env_id: null,
                    derisim_birimi: m.derisim_birimi || '',
                    hazirlama_hacmi_ml: (m.hazirlama_hacmi_ml != null) ? m.hazirlama_hacmi_ml : null,
                    mol_agirligi: (m.mol_agirligi != null) ? m.mol_agirligi : null
                });
            }

            const protocol_steps = [];
            const adimKaynak = Array.isArray(payload.protocol_steps) ? payload.protocol_steps : [];
            for (let i = 0; i < adimKaynak.length; i++) {
                const s = adimKaynak[i];
                if (!s || typeof s !== 'object') continue;
                const sure = (s.durationSeconds != null)
                    ? s.durationSeconds
                    : ((s.duration_seconds != null) ? s.duration_seconds : null);
                protocol_steps.push({
                    stepOrder: (s.stepOrder != null) ? s.stepOrder : (i + 1),
                    type: s.type || 'ACTION',
                    action: (s.action != null) ? s.action : '',
                    duration_seconds: sure,
                    temperature: (s.temperature != null) ? s.temperature : null,
                    notes: (s.notes != null) ? s.notes : null
                });
            }

            // adimlar: masaüstü-zengin dizi/metin varsa aynen taşı (masaüstü→masaüstü
            // tam tur kayıpsız); yoksa protocol_steps'ten basit yapı kur
            let adimlar;
            if (Array.isArray(payload.adimlar) && payload.adimlar.length > 0) {
                adimlar = payload.adimlar;
            } else if (typeof payload.adimlar === 'string' && payload.adimlar.trim().length > 0) {
                adimlar = payload.adimlar;
            } else {
                adimlar = protocol_steps.map(function (s) {
                    const tip = String(s.type || '').toUpperCase();
                    if (tip === 'WAIT') {
                        return {
                            type: 'wait',
                            duration: (s.duration_seconds != null) ? String(s.duration_seconds) : '',
                            unit: 'sn',
                            aciklama: s.notes || ''
                        };
                    }
                    return { type: 'step', text: s.action || (tip || 'ADIM'), aciklama: s.notes || '' };
                });
            }

            const icerik = protocol_steps.map(function (s) {
                return s.action || s.notes || String(s.type || 'Adım');
            }).join('\n');

            return {
                ad: ad,
                original_ad: '',
                bagli_deney_id: null,
                malzemeler: malzemeler,
                adimlar: adimlar,
                protocol_steps: protocol_steps,
                icerik: icerik,
                son_guncelleme: new Date().toISOString().split('T')[0]
            };
        }

        async function showProsedurQrModal(pros) {
            const modal = document.getElementById('qr-paylas-modal');
            const shareSec = document.getElementById('qr-paylas-bolum');
            const icerSec = document.getElementById('qr-icer-bolum');
            if (!modal || !shareSec || !icerSec) return;

            shareSec.classList.remove('hidden');
            icerSec.classList.add('hidden');

            const p = pros || {};
            const adEl = document.getElementById('qr-paylas-ad');
            if (adEl) adEl.textContent = p.ad || p.name || 'İsimsiz Prosedür';

            const malzSay = (Array.isArray(p.malzemeler) ? p.malzemeler.length : 0);
            const adimSay = (Array.isArray(p.protocol_steps) && p.protocol_steps.length)
                ? p.protocol_steps.length
                : (Array.isArray(p.adimlar) ? p.adimlar.length : 0);
            const ozetEl = document.getElementById('qr-paylas-ozet');
            if (ozetEl) ozetEl.textContent = adimSay + ' adım · ' + malzSay + ' malzeme';

            const uriEl = document.getElementById('qr-paylas-uri');
            if (uriEl) uriEl.value = '';
            const uyariEl = document.getElementById('qr-paylas-uyari');
            if (uyariEl) {
                uyariEl.textContent = '';
                uyariEl.classList.add('hidden');
            }
            const gorsel = document.getElementById('qr-paylas-gorsel');
            if (gorsel) gorsel.innerHTML = '';

            modal.classList.remove('hidden');

            const payload = prosedurQrPayload(p);
            const uri = await encodeProsedurQrUri(payload);

            if (!uri) {
                // gzip (CompressionStream) desteklenmiyor: veri kaybolmasın diye
                // sıkıştırılmamış ama yine de labmate:// şemalı URI üret + uyar
                let fallbackUri = '';
                try {
                    fallbackUri = 'labmate://procedure-import?v=1&d=' +
                        prosQrB64url(new TextEncoder().encode(JSON.stringify(payload)));
                } catch (e2) {
                    fallbackUri = '';
                }
                if (uriEl) uriEl.value = fallbackUri;
                if (uyariEl) {
                    uyariEl.textContent = 'Tarayıcınızda gzip (CompressionStream) desteği bulunmuyor — QR üretilemedi. URI\'yi panoya kopyalayıp paylaşabilirsiniz; alıcı cihaz içe aktarmayı desteklemeyebilir.';
                    uyariEl.classList.remove('hidden');
                }
                if (gorsel) {
                    gorsel.innerHTML = '<span class="text-[11px] text-[#6b7394] px-4 text-center leading-relaxed">QR görseli oluşturulamadı.<br>URI alanını kopyalayıp paylaşın.</span>';
                }
                if (typeof showModernAlert === 'function') {
                    showModernAlert('QR Sıkıştırma Desteklenmiyor', 'Tarayıcınızda gzip (CompressionStream) desteği yok. QR üretilemedi; URI\'yi kopyalayıp paylaşabilirsiniz.', 'warning');
                }
                return;
            }

            if (uriEl) uriEl.value = uri;

            if (gorsel && window.QRCode) {
                gorsel.innerHTML = '';
                new QRCode(gorsel, {
                    text: uri,
                    width: 220,
                    height: 220,
                    colorDark: '#0b0e1a',
                    colorLight: '#ffffff',
                    correctLevel: QRCode.CorrectLevel.L
                });
            } else if (gorsel) {
                gorsel.innerHTML = '<span class="text-[11px] text-[#6b7394] px-4 text-center">QR kütüphanesi yüklenemedi — URI\'yi kopyalayın.</span>';
            }
        }

        function hideProsedurQrModal() {
            const modal = document.getElementById('qr-paylas-modal');
            if (modal) modal.classList.add('hidden');
            const gorsel = document.getElementById('qr-paylas-gorsel');
            if (gorsel) gorsel.innerHTML = '';
            const uyariEl = document.getElementById('qr-paylas-uyari');
            if (uyariEl) {
                uyariEl.textContent = '';
                uyariEl.classList.add('hidden');
            }
        }

        function showProsedurQrIcerAktar() {
            // Modalı içe aktarma odaklı açar (liste üstündeki "İçe Aktar" butonu)
            const modal = document.getElementById('qr-paylas-modal');
            const shareSec = document.getElementById('qr-paylas-bolum');
            const icerSec = document.getElementById('qr-icer-bolum');
            if (!modal || !shareSec || !icerSec) return;
            shareSec.classList.add('hidden');
            icerSec.classList.remove('hidden');
            const input = document.getElementById('qr-icer-uri');
            if (input) input.value = '';
            modal.classList.remove('hidden');
            if (input) {
                setTimeout(function () {
                    try { input.focus(); } catch (e) { /* odaklanamadı */ }
                }, 60);
            }
        }

        async function prosedurQrIcerAktar() {
            const input = document.getElementById('qr-icer-uri');
            const uri = input ? String(input.value || '').trim() : '';
            if (!uri) {
                showModernAlert('Eksik URI', 'Lütfen paylaşılan QR URI\'sini yapıştırın.', 'warning');
                return;
            }
            const payload = await decodeProsedurQrUri(uri);
            if (!payload) {
                showModernAlert('Geçersiz URI', 'QR URI çözülemedi. URI "labmate://procedure-import" ile başlamalı ve gzip verisi bozulmamış olmalı.', 'warning');
                return;
            }
            const data = prosedurQrIcerVeri(payload);
            if (!data) {
                showModernAlert('Geçersiz İçerik', 'QR içeriği boş veya okunamadı.', 'warning');
                return;
            }
            if (!window.pyBackend || !pyBackend.save_prosedur_html) {
                showModernAlert('Bağlantı Yok', 'Kayıt için arka plan bağlantısı bekleniyor, kısa süre sonra tekrar deneyin.', 'warning');
                return;
            }
            pyBackend.save_prosedur_html(JSON.stringify(data));
            hideProsedurQrModal();
            showModernAlert('İçe Aktarıldı', '"' + data.ad + '" prosedürü projeye kaydedildi.', 'info');
        }

        async function prosedurQrUriKopyala() {
            const el = document.getElementById('qr-paylas-uri');
            const deger = el ? String(el.value || '') : '';
            if (!deger) {
                showModernAlert('Kopyalanamadı', 'Önce bir prosedür paylaşın veya URI oluşturun.', 'warning');
                return;
            }
            try {
                if (navigator.clipboard && navigator.clipboard.writeText) {
                    await navigator.clipboard.writeText(deger);
                    showModernAlert('Kopyalandı', 'Paylaşım URI\'si panoya kopyalandı ✓', 'info');
                    return;
                }
                throw new Error('clipboard api yok');
            } catch (e) {
                try {
                    if (el) {
                        el.focus();
                        el.select();
                    }
                    if (document.execCommand && document.execCommand('copy')) {
                        showModernAlert('Kopyalandı', 'Paylaşım URI\'si panoya kopyalandı ✓', 'info');
                        return;
                    }
                } catch (e2) { /* kopyalanamadı */ }
                showModernAlert('Kopyalanamadı', 'Metni seçip Ctrl+C ile kopyalayabilirsiniz.', 'warning');
            }
        }

        function prosedurQrModaldanPaylas() {
            // Prosedür ekle/düzenle modalındaki "Paylaş" butonu için:
            // kayıtlı prosedürü listeden bulup QR modalını açar
            const idEl = document.getElementById('pros-id');
            const orijinalAdEl = document.getElementById('pros-original-ad');
            const prosAdEl = document.getElementById('pros-ad');
            const anahtar = (idEl && idEl.value.trim())
                ? idEl.value.trim()
                : ((orijinalAdEl && orijinalAdEl.value.trim()) || ((prosAdEl && prosAdEl.value.trim()) || ''));

            const d = window.currentProjectData;
            const liste = (d && d.active_project && Array.isArray(d.active_project.prosedurler))
                ? d.active_project.prosedurler
                : [];

            let pros = null;
            for (let i = 0; i < liste.length; i++) {
                const k = liste[i];
                if (!k) continue;
                if (anahtar && (String(k.id || '') === anahtar || String(k.ad || '') === anahtar)) {
                    pros = k;
                    break;
                }
            }
            if (!pros) {
                showModernAlert('Kayıt Gerekli', 'Paylaşmak için önce prosedürü kaydedin.', 'warning');
                return;
            }
            showProsedurQrModal(pros);
        }

        window.prosedurQrPayload = prosedurQrPayload;
        window.encodeProsedurQrUri = encodeProsedurQrUri;
        window.decodeProsedurQrUri = decodeProsedurQrUri;
        window.prosedurQrIcerVeri = prosedurQrIcerVeri;
        window.showProsedurQrModal = showProsedurQrModal;
        window.hideProsedurQrModal = hideProsedurQrModal;
        window.showProsedurQrIcerAktar = showProsedurQrIcerAktar;
        window.prosedurQrIcerAktar = prosedurQrIcerAktar;
        window.prosedurQrUriKopyala = prosedurQrUriKopyala;
        window.prosedurQrModaldanPaylas = prosedurQrModaldanPaylas;
