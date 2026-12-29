// -*- coding: utf-8 -*-
// cozelti.js — Çözelti Hesap Sihirbazı (LabMate)
// solution_calc.py'nin birebir JS portu + seyreltme (C1V1), PCR MasterMix
// ve Markdown deney-notu üretici. Saf hesap fonksiyonları DOM'dan bağımsızdır;
// show/hide katmanı modal-hesap-sihirbazi.html'e bağlıdır.

        // --- Saf hesap çekirdeği (solution_calc.py portu) ---

        // µ (U+00B5 micro sign) / μ (U+03BC Greek mu) → tek tip µ; uM eşanlamlısı
        function cozeltiBirimNorm(birim) {
            return String(birim == null ? '' : birim)
                .trim()
                .replace(/μ/g, 'µ')
                .replace(/\buM\b/g, 'µM');
        }

        function cozeltiSayi(v) {
            if (v == null || v === '') return null;
            const n = typeof v === 'number' ? v : parseFloat(String(v).trim().replace(',', '.'));
            return isFinite(n) ? n : null;
        }

        // Python: cozelti_hazirlama_hesapla(deger, birim, hacim_ml, mol_agirligi)
        // Döner: {miktar, sonuc_birimi, ozet}; hata: Error (ValueError karşılığı)
        function cozeltiHesapla(deger, birim, hacimMl, molAgirligi) {
            const d = cozeltiSayi(deger);
            const h = cozeltiSayi(hacimMl);
            if (d == null || h == null || d <= 0 || h <= 0) {
                throw new Error('Derişim ve hacim 0\'dan büyük olmalıdır.');
            }
            const hacimL = h / 1000.0;
            const b = cozeltiBirimNorm(birim);

            if (b === 'M' || b === 'mM' || b === 'µM') {
                const mw = cozeltiSayi(molAgirligi);
                if (mw == null || mw <= 0) {
                    throw new Error('Molarite hesabı için Molekül Ağırlığı (g/mol) gereklidir.');
                }
                const carpan = b === 'M' ? 1.0 : (b === 'mM' ? 1e-3 : 1e-6);
                const molar = d * carpan;
                const gram = molar * hacimL * mw;
                if (gram < 0.01) {
                    const mg = Math.round(gram * 1000.0 * 1000) / 1000;
                    return {
                        miktar: mg,
                        sonuc_birimi: 'mg',
                        ozet: d + ' ' + b + ' (' + h + ' mL için ' + mg + ' mg tart)'
                    };
                }
                const gRound = Math.round(gram * 10000) / 10000;
                return {
                    miktar: gRound,
                    sonuc_birimi: 'g',
                    ozet: d + ' ' + b + ' (' + h + ' mL için ' + gRound + ' g tart)'
                };
            }

            if (b === '%w/v') {
                const gram = (d / 100.0) * h;
                const gRound = Math.round(gram * 10000) / 10000;
                return {
                    miktar: gRound,
                    sonuc_birimi: 'g',
                    ozet: '%' + d + ' w/v (' + h + ' mL için ' + gRound + ' g tart)'
                };
            }

            if (b === '%v/v') {
                const ml = (d / 100.0) * h;
                if (ml < 1.0) {
                    const ul = Math.round(ml * 1000.0 * 100) / 100;
                    return {
                        miktar: ul,
                        sonuc_birimi: 'µL',
                        ozet: '%' + d + ' v/v (' + h + ' mL için ' + ul + ' µL al)'
                    };
                }
                const mlRound = Math.round(ml * 1000) / 1000;
                return {
                    miktar: mlRound,
                    sonuc_birimi: 'mL',
                    ozet: '%' + d + ' v/v (' + h + ' mL için ' + mlRound + ' mL al)'
                };
            }

            throw new Error('Desteklenmeyen birim: ' + (birim == null ? '' : birim));
        }

        // Derişim birimi mi? (canlı hesap tetikleyicisi)
        function prosDeresimBirimiMi(birim) {
            const b = cozeltiBirimNorm(birim);
            return b === 'M' || b === 'mM' || b === 'µM' || b === '%w/v' || b === '%v/v';
        }

        // --- Seyreltme: C1·V1 = C2·V2 (3 gir, hangisi boşsa onu hesapla) ---
        // C1/C2 birimleri M|mM|µM; hacimler mL. Tümü M tabanında çözülür.
        function cozeltiC1V1(c1, v1, c2, v2, c1Birim, c2Birim) {
            const C = [
                { k: 'C1', s: cozeltiSayi(c1), u: c1Birim, tip: 'C' },
                { k: 'V1', s: cozeltiSayi(v1), u: 'mL', tip: 'V' },
                { k: 'C2', s: cozeltiSayi(c2), u: c2Birim, tip: 'C' },
                { k: 'V2', s: cozeltiSayi(v2), u: 'mL', tip: 'V' }
            ];
            const bos = C.filter(x => x.s == null);
            if (bos.length !== 1) {
                return { hata: 'Tam 3 değer girin; hesaplanacak tek alan boş bırakılmalıdır.' };
            }
            for (let i = 0; i < C.length; i++) {
                if (C[i].s != null && C[i].s <= 0) {
                    return { hata: 'Tüm değerler 0\'dan büyük olmalıdır (' + C[i].k + ').' };
                }
            }
            const mCarpan = function (u) {
                const n = cozeltiBirimNorm(u);
                if (n === 'M') return 1.0;
                if (n === 'mM') return 1e-3;
                if (n === 'µM') return 1e-6;
                return null;
            };
            const c1M = C[0].s != null ? C[0].s * mCarpan(C[0].u) : null;
            const c2M = C[2].s != null ? C[2].s * mCarpan(C[2].u) : null;
            if ((C[0].s != null && c1M == null) || (C[2].s != null && c2M == null)) {
                return { hata: 'C1/C2 birimi yalnız M, mM veya µM olabilir.' };
            }

            const hedef = bos[0];
            let degerM = null;
            if (hedef.k === 'C1') {
                degerM = (c2M * C[3].s) / C[1].s;
                C[0].s = degerM / mCarpan(C[0].u);
            } else if (hedef.k === 'V1') {
                C[1].s = (c2M * C[3].s) / c1M;
            } else if (hedef.k === 'C2') {
                degerM = (c1M * C[1].s) / C[3].s;
                C[2].s = degerM / mCarpan(C[2].u);
            } else {
                C[3].s = (c1M * C[1].s) / c2M;
            }
            if (!isFinite(C[3].s) || !isFinite(C[1].s)) {
                return { hata: 'Hesaplanamadı; girdileri kontrol edin.' };
            }
            const yuvarla = function (n) { return Math.round(n * 100000) / 100000; };
            const sonuc = yuvarla(hedef.s);
            return {
                hesaplanan: hedef.k,
                deger: sonuc,
                birim: hedef.u,
                ozet: hedef.k + ' = ' + sonuc + ' ' + hedef.u +
                    ' (C1·V1 = C2V2; C1=' + C[0].s + ' ' + C[0].u +
                    ', V1=' + C[1].s + ' mL, C2=' + C[2].s + ' ' + C[2].u +
                    ', V2=' + C[3].s + ' mL)'
            };
        }

        // --- PCR MasterMix: eşit paylaşımlı basit tablo ---
        // Döner: {satirlar: [{no, yuzde, rxn_ul, toplam_ul}], rxn_toplam_ul, toplam_ul, ornek}
        function hesapMasterMix(reaktanSayisi, ornekSayisi, rxnHacmiUl) {
            const n = cozeltiSayi(reaktanSayisi);
            const s = cozeltiSayi(ornekSayisi);
            const v = cozeltiSayi(rxnHacmiUl);
            if (n == null || Math.floor(n) !== n || n <= 0 || n > 64) {
                throw new Error('Reaktan sayısı 1-64 arası tam sayı olmalıdır.');
            }
            if (s == null || Math.floor(s) !== s || s <= 0) {
                throw new Error('Örnek sayısı 0\'dan büyük tam sayı olmalıdır.');
            }
            if (v == null || v <= 0) {
                throw new Error('1 Rxn hacmi 0\'dan büyük olmalıdır.');
            }
            const pay = v / n;
            const satirlar = [];
            for (let i = 0; i < n; i++) {
                const rxn = Math.round(pay * 1000) / 1000;
                satirlar.push({
                    no: i + 1,
                    yuzde: Math.round((100 / n) * 100) / 100,
                    rxn_ul: rxn,
                    toplam_ul: Math.round(rxn * s * 1000) / 1000
                });
            }
            const rxnToplam = Math.round(satirlar.reduce(function (a, x) { return a + x.rxn_ul; }, 0) * 1000) / 1000;
            return {
                satirlar: satirlar,
                ornek: s,
                rxn_toplam_ul: rxnToplam,
                toplam_ul: Math.round(rxnToplam * s * 1000) / 1000
            };
        }

        // Tabloların 1 Rxn hücrelerinden anlık MasterMix özeti
        function hesapMasterMixOzet(satirDegerleri, ornekSayisi) {
            const s = cozeltiSayi(ornekSayisi);
            let toplam = 0;
            const satirlar = [];
            for (let i = 0; i < satirDegerleri.length; i++) {
                const rxn = cozeltiSayi(satirDegerleri[i]) || 0;
                toplam += rxn;
                satirlar.push({
                    no: i + 1,
                    yuzde: toplam > 0 || rxn > 0 ? null : 0,
                    rxn_ul: Math.round(rxn * 1000) / 1000,
                    toplam_ul: (s != null ? Math.round(rxn * s * 1000) / 1000 : null)
                });
            }
            const t = Math.round(toplam * 1000) / 1000;
            for (let i = 0; i < satirlar.length; i++) {
                satirlar[i].yuzde = t > 0 ? Math.round((satirlar[i].rxn_ul / t) * 10000) / 100 : 0;
            }
            return {
                satirlar: satirlar,
                ornek: s,
                rxn_toplam_ul: t,
                toplam_ul: (s != null ? Math.round(t * s * 1000) / 1000 : null)
            };
        }

        // --- Markdown deney-notu üretici ---
        function hesapMdHucre(s) {
            return String(s == null ? '' : s).replace(/\|/g, '\\|').replace(/\r?\n/g, ' ');
        }

        function hesapNotuMarkdown(liste) {
            const satirlar = (liste || []).map(function (n, i) {
                return '| ' + (i + 1) + ' | ' + hesapMdHucre(n.tur) + ' | ' +
                    hesapMdHucre(n.girdi) + ' | ' + hesapMdHucre(n.sonuc) + ' |';
            });
            const baslik = '### Çözelti Hesap Notu — ' + new Date().toLocaleDateString('tr-TR');
            return [baslik, '',
                '| # | Hesap Türü | Girdi | Sonuç |',
                '|---|---|---|---|'
            ].concat(satirlar).join('\n');
        }

        // --- Modal yönetim katmanı ---
        var hesapNotlar = [];

        function hesapSekmeGoster(no) {
            for (let i = 1; i <= 6; i++) {
                const pane = document.getElementById('hs-sekme-' + i);
                const btn = document.getElementById('hs-tab-btn-' + i);
                if (pane) pane.classList.toggle('hidden', i !== no);
                if (btn) {
                    const secili = i === no;
                    btn.className = 'px-3 py-1.5 rounded text-xs font-bold transition-colors border ' +
                        (secili
                            ? 'bg-[rgba(79,219,200,0.15)] text-[#4fdbc8] border-[#4fdbc8]/40'
                            : 'bg-transparent text-[#b0b8d0] border-transparent hover:text-[#4fdbc8] hover:border-[#4fdbc8]/25');
                    btn.setAttribute('aria-selected', secili ? 'true' : 'false');
                }
            }
            if (no === 5) hesapNotCiz();
        }

        function hesapNotEkle(tur, girdi, sonuc) {
            hesapNotlar.push({ tur: tur, girdi: girdi, sonuc: sonuc });
        }

        function hesapNotCiz() {
            const liste = document.getElementById('hs-not-liste');
            if (!liste) return;
            if (hesapNotlar.length === 0) {
                liste.innerHTML = '<p class="text-sm text-[#6b7394]">Henüz hesap notu yok. Diğer sekmelerde hesap yaptıkça buraya eklenir.</p>';
                return;
            }
            liste.innerHTML = hesapNotlar.map(function (n, i) {
                return '<div class="flex items-start justify-between gap-2 bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-2">' +
                    '<div class="min-w-0">' +
                    '<span class="text-xs font-bold text-[#4fdbc8]">' + envEsc(n.tur) + '</span>' +
                    '<p class="text-xs text-[#b0b8d0] break-words">' + envEsc(n.girdi) + ' → <b class="text-[#e2e8f8]">' + envEsc(n.sonuc) + '</b></p>' +
                    '</div>' +
                    '<button type="button" class="shrink-0 p-1 text-[#ff5451] hover:bg-[rgba(255,84,81,0.1)] rounded" title="Notu Sil" onclick="hesapNotSil(' + i + ')">' +
                    '<span class="material-symbols-outlined text-[16px]">delete</span></button>' +
                    '</div>';
            }).join('');
        }

        function hesapNotSil(i) {
            hesapNotlar.splice(i, 1);
            hesapNotCiz();
        }

        function hesapNotlariTemizle() {
            hesapNotlar = [];
            hesapNotCiz();
            const ta = document.getElementById('hs-not-metin');
            if (ta) ta.value = '';
        }

        function hesapPanoyaKopyala(metin) {
            const ta = document.getElementById('hs-not-metin');
            if (ta) ta.value = metin;
            try {
                if (navigator.clipboard && navigator.clipboard.writeText) {
                    navigator.clipboard.writeText(metin).then(function () {
                        if (typeof showModernAlert === 'function') {
                            showModernAlert('Kopyalandı', 'Markdown notu panoya kopyalandı! ✓', 'info');
                        }
                    }, function () {
                        hesapExecCopy(ta, metin);
                    });
                    return;
                }
            } catch (e) { /* düşüşe geç */ }
            hesapExecCopy(ta, metin);
        }

        function hesapExecCopy(ta, metin) {
            try {
                if (ta) {
                    ta.removeAttribute('readonly');
                    ta.focus();
                    ta.select();
                }
                const ok = ta && document.execCommand && document.execCommand('copy');
                if (typeof showModernAlert === 'function') {
                    if (ok) {
                        showModernAlert('Kopyalandı', 'Markdown notu panoya kopyalandı! ✓', 'info');
                    } else {
                        showModernAlert('Kopyalanamadı', 'Metin kutusunu seçip kopyalayabilirsiniz.', 'warning');
                    }
                }
            } catch (e) {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Kopyalanamadı', 'Metin kutusunu seçip kopyalayabilirsiniz.', 'warning');
                }
            }
        }

        function hesapMarkdownUretVeKopyala() {
            if (hesapNotlar.length === 0) {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Boş Not', 'Önce en az bir hesap yapın.', 'warning');
                }
                return;
            }
            hesapPanoyaKopyala(hesapNotuMarkdown(hesapNotlar));
        }

        // 1) Seyreltme
        function hesapC1V1Hesapla() {
            const sonucEl = document.getElementById('hs-c1v1-sonuc');
            const g = function (id) { return document.getElementById(id); };
            const sonuc = cozeltiC1V1(
                g('hs-c1') ? g('hs-c1').value : '',
                g('hs-v1') ? g('hs-v1').value : '',
                g('hs-c2') ? g('hs-c2').value : '',
                g('hs-v2') ? g('hs-v2').value : '',
                g('hs-c1-birim') ? g('hs-c1-birim').value : 'M',
                g('hs-c2-birim') ? g('hs-c2-birim').value : 'M'
            );
            if (!sonucEl) return;
            if (sonuc.hata) {
                sonucEl.innerHTML = '<span class="text-[#facc15] text-sm font-bold">' + envEsc(sonuc.hata) + '</span>';
                return;
            }
            sonucEl.innerHTML =
                '<div class="bg-[rgba(79,219,200,0.08)] border border-[#4fdbc8]/40 rounded px-3 py-2">' +
                '<span class="text-xs text-[#6b7394] font-bold uppercase">Hesaplanan: ' + envEsc(sonuc.hesaplanan) + '</span>' +
                '<p class="text-lg font-bold text-[#4fdbc8]">' + envEsc(String(sonuc.deger)) + ' ' + envEsc(sonuc.birim) + '</p>' +
                '</div>';
            const hedefEl = g('hs-' + sonuc.hesaplanan.toLowerCase());
            if (hedefEl && (hedefEl.value == null || hedefEl.value === '')) {
                hedefEl.value = String(sonuc.deger);
            }
            hesapNotEkle(
                'Seyreltme (C1V1)',
                'C1=' + (g('hs-c1') ? g('hs-c1').value : '') + ' ' + (g('hs-c1-birim') ? g('hs-c1-birim').value : '') +
                ', V1=' + (g('hs-v1') ? g('hs-v1').value : '') + ' mL, C2=' + (g('hs-c2') ? g('hs-c2').value : '') + ' ' +
                (g('hs-c2-birim') ? g('hs-c2-birim').value : '') + ', V2=' + (g('hs-v2') ? g('hs-v2').value : '') + ' mL',
                sonuc.hesaplanan + ' = ' + sonuc.deger + ' ' + sonuc.birim
            );
        }

        // 2) Molarite Tartım
        function hesapMolariteHesapla() {
            const g = function (id) { return document.getElementById(id); };
            const sonucEl = g('hs-mol-sonuc');
            try {
                const sonuc = cozeltiHesapla(
                    g('hs-mol-deger') ? g('hs-mol-deger').value : '',
                    g('hs-mol-birim') ? g('hs-mol-birim').value : 'M',
                    g('hs-mol-hacim') ? g('hs-mol-hacim').value : '',
                    g('hs-mol-mw') ? g('hs-mol-mw').value : null
                );
                if (sonucEl) {
                    sonucEl.innerHTML =
                        '<div class="bg-[rgba(79,219,200,0.08)] border border-[#4fdbc8]/40 rounded px-3 py-2">' +
                        '<p class="text-lg font-bold text-[#4fdbc8]">' + envEsc(String(sonuc.miktar)) + ' ' + envEsc(sonuc.sonuc_birimi) + '</p>' +
                        '<p class="text-xs text-[#b0b8d0] mt-1">' + envEsc(sonuc.ozet) + '</p>' +
                        '</div>';
                }
                hesapNotEkle(
                    'Molarite Tartım',
                    (g('hs-mol-deger') ? g('hs-mol-deger').value : '') + ' ' + (g('hs-mol-birim') ? g('hs-mol-birim').value : '') +
                    ', ' + (g('hs-mol-hacim') ? g('hs-mol-hacim').value : '') + ' mL, MW=' + (g('hs-mol-mw') ? g('hs-mol-mw').value : '-') + ' g/mol',
                    sonuc.miktar + ' ' + sonuc.sonuc_birimi
                );
            } catch (e) {
                if (sonucEl) {
                    sonucEl.innerHTML = '<span class="text-[#facc15] text-sm font-bold">' + envEsc(e.message || String(e)) + '</span>';
                }
            }
        }

        // 3) Yüzde Çözelti
        function hesapYuzdeHesapla() {
            const g = function (id) { return document.getElementById(id); };
            const sonucEl = g('hs-yuzde-sonuc');
            try {
                const sonuc = cozeltiHesapla(
                    g('hs-yuzde-deger') ? g('hs-yuzde-deger').value : '',
                    g('hs-yuzde-birim') ? g('hs-yuzde-birim').value : '%w/v',
                    g('hs-yuzde-hacim') ? g('hs-yuzde-hacim').value : '',
                    null
                );
                if (sonucEl) {
                    sonucEl.innerHTML =
                        '<div class="bg-[rgba(79,219,200,0.08)] border border-[#4fdbc8]/40 rounded px-3 py-2">' +
                        '<p class="text-lg font-bold text-[#4fdbc8]">' + envEsc(String(sonuc.miktar)) + ' ' + envEsc(sonuc.sonuc_birimi) + '</p>' +
                        '<p class="text-xs text-[#b0b8d0] mt-1">' + envEsc(sonuc.ozet) + '</p>' +
                        '</div>';
                }
                hesapNotEkle(
                    'Yüzde Çözelti (' + (g('hs-yuzde-birim') ? g('hs-yuzde-birim').value : '%w/v') + ')',
                    (g('hs-yuzde-deger') ? g('hs-yuzde-deger').value : '') + '%, ' +
                    (g('hs-yuzde-hacim') ? g('hs-yuzde-hacim').value : '') + ' mL',
                    sonuc.miktar + ' ' + sonuc.sonuc_birimi
                );
            } catch (e) {
                if (sonucEl) {
                    sonucEl.innerHTML = '<span class="text-[#facc15] text-sm font-bold">' + envEsc(e.message || String(e)) + '</span>';
                }
            }
        }

        // 4) PCR MasterMix
        function hesapPcrTabloKur() {
            const g = function (id) { return document.getElementById(id); };
            const tablo = g('hs-pcr-tablo');
            const ozetEl = g('hs-pcr-ozet');
            if (!tablo) return;
            try {
                const sonuc = hesapMasterMix(
                    g('hs-pcr-reaktan') ? g('hs-pcr-reaktan').value : '',
                    g('hs-pcr-ornek') ? g('hs-pcr-ornek').value : '',
                    g('hs-pcr-hacim') ? g('hs-pcr-hacim').value : ''
                );
                tablo.classList.remove('hidden');
                tablo.innerHTML =
                    '<table class="w-full text-xs text-left border-collapse">' +
                    '<thead><tr class="text-[#6b7394] uppercase border-b border-[#1e2d4a]">' +
                    '<th class="px-2 py-1.5">#</th><th class="px-2 py-1.5">%</th>' +
                    '<th class="px-2 py-1.5">1 Rxn (µL)</th><th class="px-2 py-1.5">Toplam (µL)</th>' +
                    '</tr></thead><tbody>' +
                    sonuc.satirlar.map(function (s, i) {
                        return '<tr class="border-b border-[#1e2d4a]/60">' +
                            '<td class="px-2 py-1.5 text-[#e2e8f8] font-bold">' + s.no + '</td>' +
                            '<td class="px-2 py-1.5 text-[#b0b8d0]">%' + s.yuzde + '</td>' +
                            '<td class="px-2 py-1"><input type="number" step="any" min="0" value="' + s.rxn_ul + '" ' +
                            'class="hs-pcr-rxn w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1 text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" ' +
                            'oninput="hesapPcrSatirGuncelle()" aria-label="Reaktan ' + s.no + ' 1 Rxn hacmi"></td>' +
                            '<td class="px-2 py-1.5 text-[#4fdbc8] font-bold">' + s.toplam_ul + '</td>' +
                            '</tr>';
                    }).join('') +
                    '</tbody></table>';
                hesapPcrOzetYaz(sonuc);
                hesapNotEkle(
                    'PCR MasterMix',
                    'N=' + sonuc.satirlar.length + ', örnek=' + sonuc.ornek + ', 1 Rxn=' +
                    (g('hs-pcr-hacim') ? g('hs-pcr-hacim').value : '') + ' µL',
                    'Toplam ' + sonuc.toplam_ul + ' µL (' + sonuc.ornek + ' Rxn)'
                );
            } catch (e) {
                tablo.classList.add('hidden');
                tablo.innerHTML = '';
                if (ozetEl) {
                    ozetEl.innerHTML = '<span class="text-[#facc15] text-sm font-bold">' + envEsc(e.message || String(e)) + '</span>';
                }
            }
        }

        function hesapPcrSatirGuncelle() {
            const g = function (id) { return document.getElementById(id); };
            const inputs = document.querySelectorAll('.hs-pcr-rxn');
            if (inputs.length === 0) return;
            const degerler = Array.from(inputs).map(function (el) { return el.value; });
            const sonuc = hesapMasterMixOzet(degerler, g('hs-pcr-ornek') ? g('hs-pcr-ornek').value : '');
            const tablo = g('hs-pcr-tablo');
            if (tablo) {
                const hucreler = tablo.querySelectorAll('tbody tr');
                hucreler.forEach(function (tr, i) {
                    const s = sonuc.satirlar[i];
                    if (!s) return;
                    const tdler = tr.querySelectorAll('td');
                    if (tdler[1]) tdler[1].textContent = '%' + s.yuzde;
                    if (tdler[3]) tdler[3].textContent = s.toplam_ul == null ? '-' : s.toplam_ul;
                });
            }
            hesapPcrOzetYaz(sonuc);
        }

        function hesapPcrOzetYaz(sonuc) {
            const ozetEl = document.getElementById('hs-pcr-ozet');
            if (!ozetEl) return;
            const ornek = sonuc.ornek != null ? sonuc.ornek : '-';
            const toplam = sonuc.toplam_ul != null ? sonuc.toplam_ul : '-';
            ozetEl.innerHTML =
                '<div class="bg-[rgba(79,219,200,0.08)] border border-[#4fdbc8]/40 rounded px-3 py-2 flex flex-wrap gap-x-6 gap-y-1 text-sm">' +
                '<span class="text-[#6b7394]">Örnek: <b class="text-[#e2e8f8]">' + envEsc(String(ornek)) + '</b></span>' +
                '<span class="text-[#6b7394]">1 Rxn toplam: <b class="text-[#e2e8f8]">' + envEsc(String(sonuc.rxn_toplam_ul)) + ' µL</b></span>' +
                '<span class="text-[#6b7394]">Toplam hacim: <b class="text-[#4fdbc8]">' + envEsc(String(toplam)) + ' µL</b></span>' +
                '</div>';
        }

        function _cozEsc(s) {
            if (typeof escapeHtml === 'function') return escapeHtml(s);
            if (typeof envEsc === 'function') return envEsc(s);
            return String(s == null ? '' : s)
                .replace(/&/g, '&amp;')
                .replace(/</g, '&lt;')
                .replace(/>/g, '&gt;')
                .replace(/"/g, '&quot;')
                .replace(/'/g, '&#39;');
        }

        function _cozInvokeSlot(slotFn, args, onSuccess, onError) {
            if (typeof slotFn !== 'function') {
                if (onError) onError(new Error('Backend slotu mevcut değil.'));
                return;
            }
            let handled = false;
            const done = function (res) {
                if (handled) return;
                handled = true;
                if (onSuccess) onSuccess(res);
            };
            try {
                const ret = slotFn.apply(pyBackend, (args || []).concat([done]));
                if (ret && typeof ret.then === 'function') {
                    ret.then(done, function (err) {
                        if (!handled) {
                            handled = true;
                            if (onError) onError(err);
                        }
                    });
                }
            } catch (err) {
                if (!handled) {
                    handled = true;
                    if (onError) onError(err);
                }
            }
        }

        function _cozParseJson(raw) {
            if (raw == null || raw === '') return null;
            if (typeof raw === 'string') {
                try {
                    return JSON.parse(raw);
                } catch (e) {
                    return { hata: 'Yanıt ayrıştırılamadı.' };
                }
            }
            return raw;
        }

        function _doeGrupMetniCoz(metin) {
            const sonuc = {};
            const parcalar = String(metin || '').split(',');
            for (let i = 0; i < parcalar.length; i++) {
                const p = parcalar[i].trim();
                if (!p) continue;
                const idx = p.indexOf(':');
                if (idx <= 0) {
                    throw new Error('Grup formatı "Ad:Sayı" olmalıdır (örn: Kontrol:12, Doz1:12).');
                }
                const ad = p.slice(0, idx).trim();
                const sayi = parseInt(p.slice(idx + 1).trim(), 10);
                if (!ad || !isFinite(sayi) || sayi <= 0) {
                    throw new Error('Geçersiz grup sayısı: ' + p);
                }
                sonuc[ad] = sayi;
            }
            if (Object.keys(sonuc).length === 0) {
                throw new Error('En az bir grup girin (örn: Kontrol:12, Doz1:12).');
            }
            return sonuc;
        }

        function doeGucHesapla() {
            const g = function (id) { return document.getElementById(id); };
            const sonucEl = g('hs-doe-guc-sonuc');
            if (!sonucEl) return;

            const testTipi = g('hs-doe-test') ? g('hs-doe-test').value : 't_ind';
            const etki = cozeltiSayi(g('hs-doe-etki') ? g('hs-doe-etki').value : '');
            const alpha = cozeltiSayi(g('hs-doe-alpha') ? g('hs-doe-alpha').value : '');
            const guc = cozeltiSayi(g('hs-doe-guc') ? g('hs-doe-guc').value : '');
            const grup = parseInt(g('hs-doe-grup') ? g('hs-doe-grup').value : '2', 10);

            if (etki == null || etki <= 0 || alpha == null || alpha <= 0 || guc == null || guc <= 0) {
                sonucEl.innerHTML = '<span class="text-[#facc15] text-sm font-bold">Etki büyüklüğü, alpha ve güç 0\'dan büyük olmalıdır.</span>';
                return;
            }
            if (typeof pyBackend === 'undefined' || !pyBackend || typeof pyBackend.doe_guc_analizi !== 'function') {
                sonucEl.innerHTML = '<span class="text-[#ff5451] text-sm font-bold">Backend bağlantısı hazır değil.</span>';
                return;
            }

            const payload = {
                test_tipi: testTipi,
                etki_buyuklugu: etki,
                alpha: alpha,
                guc: guc,
                grup_sayisi: isFinite(grup) && grup >= 2 ? grup : 2
            };

            sonucEl.innerHTML = '<span class="text-xs text-[#6b7394]">Hesaplanıyor...</span>';
            _cozInvokeSlot(
                pyBackend.doe_guc_analizi,
                [JSON.stringify(payload)],
                function (raw) {
                    const data = _cozParseJson(raw);
                    if (!data || data.hata || data.error) {
                        const msg = (data && (data.hata || data.error)) || 'Güç analizi hesaplanamadı.';
                        sonucEl.innerHTML = '<span class="text-[#facc15] text-sm font-bold">' + _cozEsc(msg) + '</span>';
                        return;
                    }
                    const nPer = data.n_per_group != null ? String(data.n_per_group) : '-';
                    const toplamN = data.toplam_n != null ? String(data.toplam_n) : '-';
                    const gerekce = data.etik_gerekce ? String(data.etik_gerekce) : '';
                    sonucEl.innerHTML =
                        '<div class="bg-[rgba(79,219,200,0.08)] border border-[#4fdbc8]/40 rounded px-3 py-2.5 flex flex-col gap-1.5">' +
                        '<div class="flex flex-wrap gap-x-6 gap-y-1 text-sm">' +
                        '<span class="text-[#6b7394]">Grup Başına n: <b class="text-[#4fdbc8]">' + _cozEsc(nPer) + '</b></span>' +
                        '<span class="text-[#6b7394]">Toplam N: <b class="text-[#e2e8f8]">' + _cozEsc(toplamN) + '</b></span>' +
                        '<span class="text-[#6b7394]">Test: <b class="text-[#e2e8f8]">' + _cozEsc(String(data.test_tipi || testTipi)) + '</b></span>' +
                        '</div>' +
                        (gerekce ? '<p class="text-xs text-[#b0b8d0] leading-relaxed">' + _cozEsc(gerekce) + '</p>' : '') +
                        '</div>';
                    hesapNotEkle(
                        'DoE Güç Analizi (' + testTipi + ')',
                        'd=' + etki + ', α=' + alpha + ', güç=' + guc + ', grup=' + payload.grup_sayisi,
                        'n/grup=' + nPer + ', Toplam N=' + toplamN
                    );
                },
                function (err) {
                    sonucEl.innerHTML = '<span class="text-[#ff5451] text-sm font-bold">' + _cozEsc((err && err.message) || 'Hesaplama hatası.') + '</span>';
                }
            );
        }

        function doePlakaUret() {
            const g = function (id) { return document.getElementById(id); };
            const sonucEl = g('hs-doe-plaka-sonuc');
            if (!sonucEl) return;

            let grupSayilari;
            try {
                grupSayilari = _doeGrupMetniCoz(g('hs-doe-gruplar') ? g('hs-doe-gruplar').value : '');
            } catch (e) {
                sonucEl.innerHTML = '<span class="text-[#facc15] text-sm font-bold">' + _cozEsc(e.message || String(e)) + '</span>';
                return;
            }
            if (typeof pyBackend === 'undefined' || !pyBackend || typeof pyBackend.doe_plaka_yerlesimi !== 'function') {
                sonucEl.innerHTML = '<span class="text-[#ff5451] text-sm font-bold">Backend bağlantısı hazır değil.</span>';
                return;
            }

            const satir = parseInt(g('hs-doe-satir') ? g('hs-doe-satir').value : '8', 10) || 8;
            const sutun = parseInt(g('hs-doe-sutun') ? g('hs-doe-sutun').value : '12', 10) || 12;
            const kenarBos = Boolean(g('hs-doe-kenar') && g('hs-doe-kenar').checked);

            sonucEl.innerHTML = '<span class="text-xs text-[#6b7394]">Plaka yerleşimi üretiliyor...</span>';
            _cozInvokeSlot(
                pyBackend.doe_plaka_yerlesimi,
                [JSON.stringify({ grup_sayilari: grupSayilari, satir: satir, sutun: sutun, kenar_bos: kenarBos })],
                function (raw) {
                    const data = _cozParseJson(raw);
                    if (!data || data.hata || data.error) {
                        const msg = (data && (data.hata || data.error)) || 'Plaka yerleşimi üretilemedi.';
                        sonucEl.innerHTML = '<span class="text-[#facc15] text-sm font-bold">' + _cozEsc(msg) + '</span>';
                        return;
                    }
                    const hucreler = Array.isArray(data.hucreler) ? data.hucreler : [];
                    const dolu = hucreler.filter(function (h) { return h && h.grup; });
                    const puan = data.dengesizlik_puani != null ? Number(data.dengesizlik_puani).toFixed(3) : '-';
                    const onizleme = dolu.slice(0, 24).map(function (h) {
                        return '<span class="px-1.5 py-0.5 rounded bg-[#111a30] border border-[#1e2d4a] text-[11px] font-mono text-[#e2e8f8]">' +
                            _cozEsc(String(h.kuyu || (h.satir + ',' + h.sutun))) + ': <b class="text-[#4fdbc8]">' + _cozEsc(String(h.grup)) + '</b></span>';
                    }).join('');
                    const kalan = dolu.length > 24 ? '<span class="text-[11px] text-[#6b7394]">+' + (dolu.length - 24) + ' kuyu daha</span>' : '';

                    sonucEl.innerHTML =
                        '<div class="bg-[rgba(79,219,200,0.08)] border border-[#4fdbc8]/40 rounded px-3 py-2.5 flex flex-col gap-2">' +
                        '<div class="flex flex-wrap gap-x-5 gap-y-1 text-xs">' +
                        '<span class="text-[#6b7394]">Boyut: <b class="text-[#e2e8f8]">' + _cozEsc(String(data.satir || satir)) + '×' + _cozEsc(String(data.sutun || sutun)) + '</b></span>' +
                        '<span class="text-[#6b7394]">Dolu Kuyu: <b class="text-[#4fdbc8]">' + _cozEsc(String(dolu.length)) + '</b></span>' +
                        '<span class="text-[#6b7394]">Dengesizlik Puanı: <b class="text-[#e2e8f8]">' + _cozEsc(String(puan)) + '</b></span>' +
                        '</div>' +
                        '<div class="flex flex-wrap gap-1.5">' + onizleme + kalan + '</div>' +
                        '</div>';
                },
                function (err) {
                    sonucEl.innerHTML = '<span class="text-[#ff5451] text-sm font-bold">' + _cozEsc((err && err.message) || 'Plaka yerleşimi hatası.') + '</span>';
                }
            );
        }

        function _cozInitDoeListeners() {
            const gucBtn = document.getElementById('hs-doe-hesapla-btn');
            if (gucBtn && !gucBtn.dataset.bound) {
                gucBtn.dataset.bound = '1';
                gucBtn.addEventListener('click', doeGucHesapla);
            }
            const plakaBtn = document.getElementById('hs-doe-plaka-btn');
            if (plakaBtn && !plakaBtn.dataset.bound) {
                plakaBtn.dataset.bound = '1';
                plakaBtn.addEventListener('click', doePlakaUret);
            }
        }

        if (typeof document !== 'undefined' && document.addEventListener) {
            document.addEventListener('DOMContentLoaded', _cozInitDoeListeners);
        }

        function hesapSihirbaziAc() {
            const modal = document.getElementById('hesap-sihirbazi-modal');
            if (!modal) return;
            _cozInitDoeListeners();
            hesapSekmeGoster(1);
            hesapNotCiz();
            modal.classList.remove('hidden');
        }

        function hesapSihirbaziKapat() {
            const modal = document.getElementById('hesap-sihirbazi-modal');
            if (modal) modal.classList.add('hidden');
        }

        window.hesapSihirbaziAc = hesapSihirbaziAc;
        window.hesapSihirbaziKapat = hesapSihirbaziKapat;
        window.hideHesapSihirbazi = hesapSihirbaziKapat;
        window.showHesapSihirbazi = hesapSihirbaziAc;
        window.cozeltiHesapla = cozeltiHesapla;
        window.cozeltiC1V1 = cozeltiC1V1;
        window.hesapMasterMix = hesapMasterMix;
        window.hesapNotuMarkdown = hesapNotuMarkdown;
        window.prosDeresimBirimiMi = prosDeresimBirimiMi;
        window.doeGucHesapla = doeGucHesapla;
        window.doePlakaUret = doePlakaUret;
