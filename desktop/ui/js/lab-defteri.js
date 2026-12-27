
        // --- Lab Defteri İşlevleri ---
        window.currentLDEkler = [];

        function ldTarihEpoch(str) {
            if (typeof str === 'number') return Number.isFinite(str) ? str : 0;
            if (!str || typeof str !== 'string') return 0;
            const s = str.trim();
            if (!s) return 0;

            let m = s.match(/^(\d{4})-(\d{1,2})-(\d{1,2})(?:[T ](\d{1,2}):(\d{1,2})(?::(\d{1,2}))?)?$/);
            if (m) {
                const ms = new Date(
                    Number(m[1]), Number(m[2]) - 1, Number(m[3]),
                    Number(m[4] || 0), Number(m[5] || 0), Number(m[6] || 0)
                ).getTime();
                return Number.isNaN(ms) ? 0 : ms;
            }

            m = s.match(/^(\d{1,2})[./](\d{1,2})[./](\d{4})(?:\s+(\d{1,2}):(\d{1,2})(?::(\d{1,2}))?)?$/);
            if (m) {
                const ms = new Date(
                    Number(m[3]), Number(m[2]) - 1, Number(m[1]),
                    Number(m[4] || 0), Number(m[5] || 0), Number(m[6] || 0)
                ).getTime();
                return Number.isNaN(ms) ? 0 : ms;
            }

            const parsed = Date.parse(s);
            return Number.isNaN(parsed) ? 0 : parsed;
        }
        window.ldTarihEpoch = ldTarihEpoch;

        function ldDatetimeLocalDegeri(tarihStr) {
            const pad = function(n) { return String(n).padStart(2, '0'); };
            const formatla = function(yil, ay, gun, saat, dak) {
                return String(yil).padStart(4, '0') + '-' + pad(ay) + '-' + pad(gun) + 'T' + pad(saat) + ':' + pad(dak);
            };
            const simdiFormat = function() {
                const d = new Date();
                return formatla(d.getFullYear(), d.getMonth() + 1, d.getDate(), d.getHours(), d.getMinutes());
            };
            if (!tarihStr || typeof tarihStr !== 'string') return simdiFormat();
            const s = tarihStr.trim();
            if (!s) return simdiFormat();

            let m = s.match(/^(\d{4})-(\d{1,2})-(\d{1,2})(?:[T ](\d{1,2}):(\d{1,2})(?::\d{1,2})?)?$/);
            if (m) {
                return formatla(Number(m[1]), Number(m[2]), Number(m[3]), Number(m[4] || 0), Number(m[5] || 0));
            }

            m = s.match(/^(\d{1,2})[./](\d{1,2})[./](\d{4})(?:\s+(\d{1,2}):(\d{1,2})(?::\d{1,2})?)?$/);
            if (m) {
                return formatla(Number(m[3]), Number(m[2]), Number(m[1]), Number(m[4] || 0), Number(m[5] || 0));
            }

            const parsed = new Date(s);
            if (!Number.isNaN(parsed.getTime())) {
                return formatla(parsed.getFullYear(), parsed.getMonth() + 1, parsed.getDate(), parsed.getHours(), parsed.getMinutes());
            }
            return simdiFormat();
        }
        window.ldDatetimeLocalDegeri = ldDatetimeLocalDegeri;

        function renderLabDefteri() {
            const list = document.getElementById('project-lab-defteri-list');
            if(!list) return;
            list.innerHTML = '';
            
            if(!window.currentProjectData || !window.currentProjectData.active_project || !window.currentProjectData.active_project.lab_defteri) {
                list.innerHTML = '<tr><td colspan="4" class="px-6 py-8 text-center text-[#6b7394]">Henüz not bulunmuyor.</td></tr>';
                return;
            }
            
            let notlar = [...window.currentProjectData.active_project.lab_defteri];
            const search = document.getElementById('lab-defteri-search').value.trim();
            
            if(search) {
                notlar = notlar.filter(n => 
                    esnekEslesirMi(search, n.icerik) || 
                    esnekEslesirMi(search, n.kimler) ||
                    esnekEslesirMi(search, n.tarih)
                );
            }
            
            notlar.sort((a, b) => ldTarihEpoch(b.tarih || b.timestamp) - ldTarihEpoch(a.tarih || a.timestamp));
            
            if(notlar.length === 0) {
                list.innerHTML = '<tr><td colspan="4" class="px-6 py-8 text-center text-[#6b7394]">Not bulunamadı.</td></tr>';
                return;
            }
            
            notlar.forEach(n => {
                const tr = document.createElement('tr');
                tr.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] transition-colors cursor-pointer";

                const preview = n.icerik ? n.icerik.substring(0, 60) + (n.icerik.length > 60 ? '...' : '') : '-';

                tr.onclick = (e) => {
                    if(e.target.tagName !== 'BUTTON' && e.target.parentElement.tagName !== 'BUTTON') {
                        toggleLabDefteriViewModal(true, n);
                    }
                };

                const tarihTd = document.createElement('td');
                tarihTd.className = 'px-6 py-3 font-medium text-[#e2e8f8] whitespace-nowrap';
                tarihTd.textContent = n.tarih || '-';

                const kimlerTd = document.createElement('td');
                kimlerTd.className = 'px-6 py-3 text-[#b0b8d0]';
                kimlerTd.textContent = n.kimler || '-';

                const previewTd = document.createElement('td');
                previewTd.className = 'px-6 py-3 text-[#b0b8d0] max-w-xs truncate';
                previewTd.textContent = preview;

                const islemTd = document.createElement('td');
                islemTd.className = 'px-6 py-3 text-right';
                const silBtn = document.createElement('button');
                silBtn.className = 'text-[#ff5451] hover:text-[#d83c39] px-2 py-1 rounded hover:bg-[rgba(255,84,81,0.1)] transition-colors';
                silBtn.title = 'Sil';
                silBtn.innerHTML = '<span class="material-symbols-outlined text-sm">delete</span>';
                silBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    ldNotSilOnayla(n);
                };
                islemTd.appendChild(silBtn);

                tr.appendChild(tarihTd);
                tr.appendChild(kimlerTd);
                tr.appendChild(previewTd);
                tr.appendChild(islemTd);
                list.appendChild(tr);
            });
        }

        function ldNotSilOnayla(n) {
            if (n && n.undeletable) {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Hata', 'Bu girdi silinemez (Acil Durum / Sistem)!', 'warning');
                }
                return;
            }
            const hedefId = String((n && (n.id || n.tarih)) || '');
            const sil = function () {
                if (window.pyBackend && window.pyBackend.delete_lab_defteri_html) {
                    window.pyBackend.delete_lab_defteri_html(hedefId);
                }
            };
            if (typeof showCustomConfirm === 'function') {
                showCustomConfirm('Notu Sil', 'Bu not silinsin mi?', function (onay) {
                    if (onay) sil();
                });
            } else {
                sil();
            }
        }
        window.ldNotSilOnayla = ldNotSilOnayla;

        function toggleLabDefteriViewModal(show, dataStr = null) {
            const modal = document.getElementById('lab-defteri-view-modal');
            if (show) {
                const data = typeof dataStr === 'string' ? JSON.parse(decodeURIComponent(dataStr)) : (dataStr || {});
                document.getElementById('view-lab-defteri-tarih').innerText = data.tarih || 'Not Detayı';
                document.getElementById('view-lab-defteri-yazar').innerText = data.kimler || 'Yazar Bilinmiyor';
                document.getElementById('view-lab-defteri-icerik').innerText = data.icerik || '';
                
                const editBtn = document.getElementById('view-lab-defteri-edit-btn');
                if(!data.undeletable) {
                    editBtn.classList.remove('hidden');
                    editBtn.onclick = () => {
                        toggleLabDefteriViewModal(false);
                        toggleLabDefteriModal(true, data);
                    };
                } else {
                    editBtn.classList.add('hidden');
                }
                
                const eklerList = document.getElementById('view-lab-defteri-ekler-list');
                const eklerContainer = document.getElementById('view-lab-defteri-ekler');
                const gorunenEkler = (data.ekler && Array.isArray(data.ekler)) ? data.ekler : [];
                renderLDEkler(eklerList, gorunenEkler, 'goruntule');
                if(gorunenEkler.length > 0) {
                    eklerContainer.classList.remove('hidden');
                } else {
                    eklerContainer.classList.add('hidden');
                }
                
                modal.classList.remove('hidden');
            } else {
                ldKatmanlariKapat();
                modal.classList.add('hidden');
            }
        }

        function toggleLabDefteriModal(show, dataStr = null) {
            try {
                const modal = document.getElementById('lab-defteri-modal');
                if (show) {                    document.getElementById('lab-defteri-icerik').value = '';
                    document.getElementById('lab-defteri-original-id').value = '';
                    document.getElementById('lab-defteri-original-tarih').value = '';
                    window.currentLDEkler = [];
                    
                    // Seçim kutularını doldur
                    const pSelect = document.getElementById('ld-prosedur-select');
                    const dSelect = document.getElementById('ld-dosya-select');
                    pSelect.innerHTML = ''; dSelect.innerHTML = '';
                    if(window.currentProjectData && window.currentProjectData.active_project) {
                        (window.currentProjectData.active_project.prosedurler || []).forEach(p => {
                            const opt = document.createElement('option');
                            opt.value = String(p.ad || '');
                            opt.textContent = String(p.ad || '');
                            pSelect.appendChild(opt);
                        });
                        (window.currentProjectData.project_files || []).forEach(f => {
                            if(f.type === 'file') {
                                const opt = document.createElement('option');
                                opt.value = String(f.id || '');
                                opt.textContent = String(f.name || '');
                                dSelect.appendChild(opt);
                            }
                        });
                    }
                    
                if (dataStr) {
                    const data = typeof dataStr === 'string' ? JSON.parse(decodeURIComponent(dataStr)) : dataStr;
                    document.getElementById('lab-defteri-modal-title').innerText = "Notu Düzenle";
                        document.getElementById('lab-defteri-icerik').value = data.icerik || '';
                        document.getElementById('lab-defteri-original-id').value = data.id || '';
                        document.getElementById('lab-defteri-original-tarih').value = data.tarih || '';
                        const tarihInput = document.getElementById('lab-defteri-tarih');
                        if (tarihInput) tarihInput.value = ldDatetimeLocalDegeri(data.tarih || '');
                        if(data.ekler) window.currentLDEkler = JSON.parse(JSON.stringify(data.ekler));
                    } else {
                        document.getElementById('lab-defteri-modal-title').innerText = "Yeni Lab Defteri Notu";
                        const tarihInput = document.getElementById('lab-defteri-tarih');
                        if (tarihInput) tarihInput.value = ldDatetimeLocalDegeri('');
                    }
                    
                    renderLDEkler();
                    modal.classList.remove('hidden');
                } else {
                    if (isMicRecording) {
                        isMicRecording = false;
                        ldMicButonSifirla();
                        if (typeof pyBackend !== 'undefined' && pyBackend && pyBackend.stop_voice_record_html) {
                            pyBackend.stop_voice_record_html();
                        }
                    }
                    ldKatmanlariKapat();
                    modal.classList.add('hidden');
                    document.getElementById('ld-prosedur-select-container').classList.add('hidden');
                    document.getElementById('ld-dosya-select-container').classList.add('hidden');
                    document.getElementById('ld-deney-select-container').classList.add('hidden');
                    document.getElementById('ld-resim-select-container').classList.add('hidden');
                }
            } catch (err) {
                console.error('toggleLabDefteriModal hatası:', err);
                const temizMesaj = 'Lab defteri penceresi açılırken bir hata oluştu' + (err && err.message ? ': ' + String(err.message).split('\n')[0] : '.');
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Hata', temizMesaj, 'critical');
                } else if (typeof window._showGlobalErrorBanner === 'function') {
                    window._showGlobalErrorBanner(temizMesaj, '#dc2626');
                }
            }
        }

        function ldProsedurBul(ad) {
            const liste = (window.currentProjectData && window.currentProjectData.active_project && window.currentProjectData.active_project.prosedurler) || [];
            for (let i = 0; i < liste.length; i++) {
                if (String(liste[i].ad) === String(ad)) return liste[i];
            }
            return null;
        }

        function ldProsedurEkEkle(label, prosedurId, prosedurAd, guncelMalzemeler, icerikMetni) {
            if (icerikMetni) {
                const ta = document.getElementById('lab-defteri-icerik');
                if (ta) {
                    const mevcut = ta.value.replace(/\s+$/, '');
                    ta.value = (mevcut ? mevcut + '\n\n' : '') + icerikMetni;
                }
            }
            const ek = { type: 'prosedur', id: prosedurAd, label: label, prosedur_id: prosedurId };
            if (guncelMalzemeler) {
                ek.stok_dus = true;
                ek.pid = String((window.currentProjectData && window.currentProjectData.active_pid) || '');
                ek.guncel_malzemeler = JSON.parse(JSON.stringify(guncelMalzemeler));
            }
            window.currentLDEkler.push(ek);
            renderLDEkler();
        }

        function ldProsedurStokSorusu(prosedur, label) {
            const prosedurId = prosedur.id || prosedur.ad || '';
            const prosedurAd = prosedur.ad || '';
            prosCokluOnay(
                'Stok Düşümü',
                'Malzemeler envanterden düşsün mü?',
                [
                    { metin: 'Hayır', deger: false },
                    { metin: 'İptal', deger: 'iptal' },
                    { metin: 'Evet', deger: true, sinif: 'bg-[#4fdbc8] text-[#0a2a26] hover:brightness-110' }
                ],
                function(dusun) {
                    if (dusun === 'iptal') return;
                    if (!dusun) {
                        const metin = (typeof prosIcerikUret === 'function') ? prosIcerikUret(prosedur.adimlar) : '';
                        ldProsedurEkEkle(label, prosedurId, prosedurAd, null, metin);
                        return;
                    }
                    prosGuncelleEkrani(prosedur, function(guncel) {
                        if (!guncel) return;
                        prosCokluOnay(
                            'Kaydetme',
                            'Bu güncelleme tek seferlik mi, prosedüre kaydedilsin mi?',
                            [
                                { metin: 'İptal', deger: 'iptal' },
                                { metin: 'Tek Seferlik', deger: 'tek', sinif: 'bg-[#facc15] text-[#111827] hover:brightness-110' },
                                { metin: 'Prosedüre Kaydet', deger: 'kalici', sinif: 'bg-[#4fdbc8] text-[#0a2a26] hover:brightness-110' }
                            ],
                            function(secim) {
                                if (secim === 'iptal') return;
                                if (secim === 'kalici') {
                                    const kalici = JSON.parse(JSON.stringify(guncel));
                                    kalici.original_ad = prosedurAd;
                                    kalici.son_guncelleme = new Date().toISOString().split('T')[0];
                                    kalici.icerik = prosIcerikUret(kalici.adimlar);
                                    if (window.pyBackend && pyBackend.save_prosedur_html) {
                                        pyBackend.save_prosedur_html(JSON.stringify(kalici));
                                    }
                                }
                                ldProsedurEkEkle(label, prosedurId, prosedurAd, guncel.malzemeler || [], '');
                            }
                        );
                    });
                }
            );
        }

        function addLabDefteriEk(type) {
            let val = "", label = "";
            if(type === 'prosedur') {
                const s = document.getElementById('ld-prosedur-select');
                val = s.value; label = "Prosedür: " + s.options[s.selectedIndex]?.text;
                if(!val) return;
                const prosedur = ldProsedurBul(val);
                if(!prosedur) {
                    window.currentLDEkler.push({type, id: val, label, prosedur_id: val});
                    renderLDEkler();
                    return;
                }
                ldProsedurStokSorusu(prosedur, label);
                return;
            } else if(type === 'dosya') {
                const s = document.getElementById('ld-dosya-select');
                val = s.value; label = "Dosya: " + s.options[s.selectedIndex]?.text;
            } else if(type === 'deney') {
                const s = document.getElementById('ld-deney-select');
                if(s.options.length > 0) {
                    val = s.value; label = "Deney: " + s.options[s.selectedIndex]?.text;
                }
            }
            if(!val) return;
            window.currentLDEkler.push({type, id: val, label});
            renderLDEkler();
        }

        const LD_ONIZLEME_GENISLIK = 200;
        const LD_ONIZLEME_BOSLUK = 12;
        const LD_ONIZLEME_CEPHE = 8;
        const LD_URL_ONBELLEK_MAKS = 100;
        const LD_URL_ONBELLEK = new Map();
        const LD_LISTE_BILGI = new WeakMap();
        const LD_DELEGE_KURULAN = new WeakSet();
        const LD_ISKELET_ARALIK = 'min(60vw, 480px)';
        let ldOnizlemeEl = null;
        let ldOnizlemeAdEl = null;
        let ldOnizlemeGovdeEl = null;
        let ldOnizlemeZamanlayici = null;
        let ldOnizlemeSahip = null;
        let ldOnizlemeSira = 0;
        let ldOnizlemeAncor = { x: 0, y: 0 };
        let ldOnizlemeDinleyici = false;
        let ldLightboxEl = null;
        let ldLightboxParcalar = null;
        let ldLightboxDurum = null;
        let ldLightboxAcikMi = false;
        let ldLightboxSira = 0;
        let ldLightboxResimAktif = false;

        function ldDosyaAdi(yol) {
            if (!yol) return '';
            const parcalar = String(yol).split(/[?#]/)[0].split(/[\\/]/);
            return parcalar[parcalar.length - 1] || '';
        }

        function ldEkYoluCoz(yanit) {
            if (yanit === null || yanit === undefined || yanit === '') return null;
            if (typeof yanit !== 'string') return null;
            let veri = null;
            try { veri = JSON.parse(yanit); } catch (e) { veri = null; }
            if (veri && typeof veri === 'object' && !Array.isArray(veri)) {
                if (!veri.path) return null;
                return {
                    path: String(veri.path),
                    drive_id: veri.drive_id ? String(veri.drive_id) : '',
                    name: veri.name ? String(veri.name) : '',
                    ext: veri.ext ? String(veri.ext) : ''
                };
            }
            if (typeof veri === 'string') {
                if (!veri) return null;
                return { path: veri, drive_id: '', name: '', ext: '' };
            }
            return { path: yanit, drive_id: '', name: '', ext: '' };
        }

        function ldUrlGecerli(url) {
            if (typeof url !== 'string') return false;
            return /^file:\/\//i.test(url) || /^data:image\//i.test(url);
        }

        function ldEkAdi(ek) {
            if (!ek) return '';
            if (ek.name) return String(ek.name);
            if (ek.path && String(ek.path).charAt(0) === '{') {
                const cozulmus = ldEkYoluCoz(String(ek.path));
                if (cozulmus && cozulmus.name) return cozulmus.name;
            }
            if (ek.label) return String(ek.label).replace(/^Resim:\s*/i, '');
            return ldDosyaAdi(ek.path || '');
        }

        function ldResimUrlAl(ek, geriCagri) {
            const yol = ek && ek.path ? String(ek.path) : '';
            const driveId = ek && ek.drive_id ? String(ek.drive_id) : '';
            if (!yol && !driveId) { geriCagri(''); return; }
            const anahtar = yol + '\u0001' + driveId;
            if (LD_URL_ONBELLEK.has(anahtar)) {
                const mevcut = LD_URL_ONBELLEK.get(anahtar);
                LD_URL_ONBELLEK.delete(anahtar);
                LD_URL_ONBELLEK.set(anahtar, mevcut);
                geriCagri(mevcut);
                return;
            }
            if (!(window.pyBackend && typeof window.pyBackend.ld_resim_url === 'function')) { geriCagri(''); return; }
            let bitti = false;
            const yaz = function (url) {
                if (bitti) return;
                bitti = true;
                const deger = typeof url === 'string' ? url : '';
                if (deger) {
                    if (LD_URL_ONBELLEK.has(anahtar)) {
                        LD_URL_ONBELLEK.delete(anahtar);
                    } else if (LD_URL_ONBELLEK.size >= LD_URL_ONBELLEK_MAKS) {
                        LD_URL_ONBELLEK.delete(LD_URL_ONBELLEK.keys().next().value);
                    }
                    LD_URL_ONBELLEK.set(anahtar, deger);
                }
                geriCagri(deger);
            };
            try {
                window.pyBackend.ld_resim_url(yol, driveId, yaz);
            } catch (e) {
                yaz('');
            }
        }

        function ldIskelet(yukseklik, genislik) {
            const kutu = document.createElement('div');
            kutu.className = 'animate-pulse';
            kutu.style.cssText = 'width:' + (genislik || '100%') + ';height:' + yukseklik + 'px;display:flex;align-items:center;justify-content:center;background:linear-gradient(90deg,#131b2e 25%,#1e2d4a 50%,#131b2e 75%);background-size:200% 100%;border-radius:6px;';
            const ikon = document.createElement('span');
            ikon.className = 'material-symbols-outlined';
            ikon.style.cssText = 'font-size:30px;color:#3d4a72;';
            ikon.textContent = 'image';
            kutu.appendChild(ikon);
            return kutu;
        }

        function ldResimYokGovde(metin, altMetin, genislik, yukseklik) {
            const kutu = document.createElement('div');
            kutu.style.cssText = 'width:' + (genislik || '100%') + ';min-height:' + (yukseklik || 140) + 'px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px;padding:16px 12px;text-align:center;background:rgba(245,158,11,0.08);border-radius:6px;box-sizing:border-box;';
            const ikon = document.createElement('span');
            ikon.className = 'material-symbols-outlined';
            ikon.style.cssText = 'font-size:30px;color:#f59e0b;';
            ikon.textContent = 'broken_image';
            const baslik = document.createElement('span');
            baslik.style.cssText = 'font-size:12px;font-weight:700;color:#fbbf24;line-height:1.35;';
            baslik.textContent = metin;
            kutu.appendChild(ikon);
            kutu.appendChild(baslik);
            if (altMetin) {
                const alt = document.createElement('span');
                alt.style.cssText = 'font-size:11px;color:#b0b8d0;line-height:1.35;';
                alt.textContent = altMetin;
                kutu.appendChild(alt);
            }
            return kutu;
        }

        function ldOnizlemeElementi() {
            if (ldOnizlemeEl && document.body && document.body.contains(ldOnizlemeEl)) return ldOnizlemeEl;
            const kart = document.createElement('div');
            kart.id = 'ld-resim-onizleme';
            kart.setAttribute('aria-hidden', 'true');
            kart.style.cssText = 'position:fixed;display:none;z-index:9998;width:' + LD_ONIZLEME_GENISLIK + 'px;max-width:90vw;background:#0c1228;border:1px solid rgba(79,219,200,0.35);border-radius:8px;box-shadow:0 12px 32px rgba(0,0,0,0.6);overflow:hidden;pointer-events:none;';
            const ad = document.createElement('div');
            ad.style.cssText = 'font-size:11px;font-weight:700;color:#b0b8d0;padding:6px 8px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;border-bottom:1px solid rgba(255,255,255,0.08);box-sizing:border-box;';
            const govde = document.createElement('div');
            govde.style.cssText = 'position:relative;width:100%;min-height:132px;display:flex;align-items:center;justify-content:center;background:#080e1e;';
            kart.appendChild(ad);
            kart.appendChild(govde);
            document.body.appendChild(kart);
            ldOnizlemeEl = kart;
            ldOnizlemeAdEl = ad;
            ldOnizlemeGovdeEl = govde;
            if (!ldOnizlemeDinleyici) {
                ldOnizlemeDinleyici = true;
                window.addEventListener('resize', ldOnizlemeGizle);
                document.addEventListener('scroll', ldOnizlemeGizle, true);
            }
            return kart;
        }

        function ldOnizlemeKonumla(x, y) {
            const kart = ldOnizlemeEl;
            if (!kart || kart.style.display === 'none') return;
            const genislik = kart.offsetWidth || LD_ONIZLEME_GENISLIK;
            const yukseklik = kart.offsetHeight || 160;
            const ekranW = document.documentElement.clientWidth;
            const ekranH = document.documentElement.clientHeight;
            let sol = x + LD_ONIZLEME_BOSLUK;
            let ust = y + LD_ONIZLEME_BOSLUK;
            if (sol + genislik > ekranW - LD_ONIZLEME_CEPHE) {
                const solTaraf = x - LD_ONIZLEME_BOSLUK - genislik;
                sol = solTaraf >= LD_ONIZLEME_CEPHE ? solTaraf : Math.max(LD_ONIZLEME_CEPHE, ekranW - genislik - LD_ONIZLEME_CEPHE);
            }
            if (ust + yukseklik > ekranH - LD_ONIZLEME_CEPHE) {
                const ustTaraf = y - LD_ONIZLEME_BOSLUK - yukseklik;
                ust = ustTaraf >= LD_ONIZLEME_CEPHE ? ustTaraf : Math.max(LD_ONIZLEME_CEPHE, ekranH - yukseklik - LD_ONIZLEME_CEPHE);
            }
            if (sol < LD_ONIZLEME_CEPHE) sol = LD_ONIZLEME_CEPHE;
            if (ust < LD_ONIZLEME_CEPHE) ust = LD_ONIZLEME_CEPHE;
            kart.style.left = Math.round(sol) + 'px';
            kart.style.top = Math.round(ust) + 'px';
        }

        function ldOnizlemeGoster(ek, kutu, olay) {
            if (!ek || ek.type !== 'resim' || !kutu) return;
            if (ldOnizlemeZamanlayici) {
                clearTimeout(ldOnizlemeZamanlayici);
                ldOnizlemeZamanlayici = null;
            }
            const dikdortgen = kutu.getBoundingClientRect();
            const x = (olay && typeof olay.clientX === 'number') ? olay.clientX : (dikdortgen.left + dikdortgen.width / 2);
            const y = (olay && typeof olay.clientY === 'number') ? olay.clientY : dikdortgen.bottom;
            if (ldOnizlemeSahip === kutu && ldOnizlemeEl && ldOnizlemeEl.style.display !== 'none') {
                ldOnizlemeAncor = { x: x, y: y };
                ldOnizlemeKonumla(x, y);
                return;
            }
            const kart = ldOnizlemeElementi();
            ldOnizlemeSahip = kutu;
            ldOnizlemeSira += 1;
            const sira = ldOnizlemeSira;
            ldOnizlemeAncor = { x: x, y: y };
            ldOnizlemeAdEl.textContent = ldEkAdi(ek) || 'Resim';
            ldOnizlemeGovdeEl.textContent = '';
            ldOnizlemeGovdeEl.appendChild(ldIskelet(132));
            kart.style.display = 'block';
            kart.style.left = '-600px';
            kart.style.top = '-600px';
            ldOnizlemeKonumla(x, y);
            ldResimUrlAl(ek, function (url) {
                if (sira !== ldOnizlemeSira || !ldOnizlemeEl || ldOnizlemeEl.style.display === 'none') return;
                if (!document.body.contains(kart)) return;
                if (!url || !ldUrlGecerli(url)) {
                    ldOnizlemeGovdeEl.textContent = '';
                    ldOnizlemeGovdeEl.appendChild(ldResimYokGovde('Resim bulunamadı', "Dosya bu cihazda yok ve Drive'dan da indirilemedi.", '100%', 132));
                    ldOnizlemeKonumla(ldOnizlemeAncor.x, ldOnizlemeAncor.y);
                    return;
                }
                const resim = document.createElement('img');
                resim.alt = '';
                resim.style.cssText = 'max-width:100%;max-height:160px;width:auto;height:auto;object-fit:contain;display:block;';
                const sarmal = document.createElement('div');
                sarmal.style.cssText = 'width:100%;min-height:132px;display:flex;align-items:center;justify-content:center;background:#080e1e;';
                sarmal.appendChild(resim);
                resim.addEventListener('load', function () {
                    if (sira !== ldOnizlemeSira || !ldOnizlemeEl || ldOnizlemeEl.style.display === 'none') return;
                    if (ldOnizlemeGovdeEl.firstChild === sarmal) return;
                    ldOnizlemeGovdeEl.textContent = '';
                    ldOnizlemeGovdeEl.appendChild(sarmal);
                    ldOnizlemeKonumla(ldOnizlemeAncor.x, ldOnizlemeAncor.y);
                });
                resim.addEventListener('error', function () {
                    if (sira !== ldOnizlemeSira || !ldOnizlemeEl || ldOnizlemeEl.style.display === 'none') return;
                    ldOnizlemeGovdeEl.textContent = '';
                    ldOnizlemeGovdeEl.appendChild(ldResimYokGovde('Resim gösterilemedi', 'Dosya okunamadı.', '100%', 132));
                    ldOnizlemeKonumla(ldOnizlemeAncor.x, ldOnizlemeAncor.y);
                });
                resim.src = url;
            });
        }

        function ldOnizlemeGizle() {
            if (ldOnizlemeZamanlayici) {
                clearTimeout(ldOnizlemeZamanlayici);
                ldOnizlemeZamanlayici = null;
            }
            ldOnizlemeSira += 1;
            ldOnizlemeSahip = null;
            if (ldOnizlemeEl) ldOnizlemeEl.style.display = 'none';
        }

        function ldOnizlemeGizleGecikmeli() {
            if (ldOnizlemeZamanlayici) clearTimeout(ldOnizlemeZamanlayici);
            ldOnizlemeZamanlayici = setTimeout(function () {
                ldOnizlemeZamanlayici = null;
                const sahip = ldOnizlemeSahip;
                if (sahip && sahip.matches && sahip.matches(':hover')) return;
                ldOnizlemeGizle();
            }, 150);
        }

        function ldLightboxElementi() {
            if (ldLightboxEl && document.body && document.body.contains(ldLightboxEl)) return ldLightboxEl;

            const kap = document.createElement('div');
            kap.id = 'ld-resim-lightbox';
            kap.setAttribute('role', 'dialog');
            kap.setAttribute('aria-modal', 'true');
            kap.setAttribute('aria-label', 'Resim görüntüleyici');
            kap.style.cssText = 'position:fixed;inset:0;z-index:9999;background:rgba(0,0,0,0.85);display:none;';

            const orta = document.createElement('div');
            orta.style.cssText = 'position:absolute;inset:0;display:flex;align-items:center;justify-content:center;padding:56px 76px 64px;box-sizing:border-box;';

            const resim = document.createElement('img');
            resim.alt = '';
            resim.style.cssText = 'max-width:90vw;max-height:86vh;object-fit:contain;display:block;border-radius:6px;background:rgba(255,255,255,0.04);';
            resim.addEventListener('load', function () {
                if (!ldLightboxAcikMi || !ldLightboxResimAktif || !ldLightboxParcalar) return;
                const p = ldLightboxParcalar;
                if (p.resim.parentNode === p.govde) return;
                p.govde.textContent = '';
                p.govde.appendChild(p.resim);
            });
            resim.addEventListener('error', function () {
                if (!ldLightboxAcikMi || !ldLightboxResimAktif || !ldLightboxParcalar) return;
                ldLightboxResimAktif = false;
                const p = ldLightboxParcalar;
                const durum = ldLightboxDurum;
                p.govde.textContent = '';
                p.govde.appendChild(ldResimYokGovde('Resim gösterilemedi', 'Dosya okunamadı.', LD_ISKELET_ARALIK, 220));
                ldIndirGuncelle('', durum ? durum.resimler[durum.idx] : null);
            });

            const ustBar = document.createElement('div');
            ustBar.style.cssText = 'position:absolute;top:0;left:0;right:0;display:flex;align-items:center;justify-content:space-between;gap:12px;padding:12px 14px;box-sizing:border-box;';

            const sayac = document.createElement('span');
            sayac.setAttribute('aria-live', 'polite');
            sayac.style.cssText = 'font-size:12px;font-weight:700;color:#b0b8d0;letter-spacing:0.08em;';

            const kapat = document.createElement('button');
            kapat.type = 'button';
            kapat.setAttribute('aria-label', 'Kapat');
            kapat.style.cssText = 'width:38px;height:38px;border-radius:9999px;border:1px solid rgba(255,255,255,0.18);background:rgba(12,18,40,0.9);color:#e2e8f8;display:flex;align-items:center;justify-content:center;cursor:pointer;flex:0 0 auto;';
            const kapatIkon = document.createElement('span');
            kapatIkon.className = 'material-symbols-outlined';
            kapatIkon.textContent = 'close';
            kapat.appendChild(kapatIkon);
            kapat.addEventListener('click', function (ev) {
                ev.stopPropagation();
                ldLightboxKapat();
            });

            const altBar = document.createElement('div');
            altBar.style.cssText = 'position:absolute;bottom:0;left:0;right:0;display:flex;align-items:center;justify-content:space-between;gap:12px;padding:12px 14px;box-sizing:border-box;';

            const ad = document.createElement('span');
            ad.style.cssText = 'font-size:12px;font-weight:600;color:#e2e8f8;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;flex:1 1 auto;min-width:0;';

            const indirKutu = document.createElement('div');
            indirKutu.style.cssText = 'display:flex;align-items:center;gap:8px;flex:0 0 auto;';

            const onceki = document.createElement('button');
            onceki.type = 'button';
            onceki.setAttribute('aria-label', 'Önceki resim');
            onceki.style.cssText = 'position:absolute;left:12px;top:50%;transform:translateY(-50%);width:44px;height:44px;border-radius:9999px;border:1px solid rgba(255,255,255,0.18);background:rgba(12,18,40,0.9);color:#e2e8f8;display:flex;align-items:center;justify-content:center;cursor:pointer;';
            const oncekiIkon = document.createElement('span');
            oncekiIkon.className = 'material-symbols-outlined';
            oncekiIkon.textContent = 'chevron_left';
            onceki.appendChild(oncekiIkon);
            onceki.addEventListener('click', function (ev) {
                ev.stopPropagation();
                ldLightboxYon(-1);
            });

            const sonraki = document.createElement('button');
            sonraki.type = 'button';
            sonraki.setAttribute('aria-label', 'Sonraki resim');
            sonraki.style.cssText = 'position:absolute;right:12px;top:50%;transform:translateY(-50%);width:44px;height:44px;border-radius:9999px;border:1px solid rgba(255,255,255,0.18);background:rgba(12,18,40,0.9);color:#e2e8f8;display:flex;align-items:center;justify-content:center;cursor:pointer;';
            const sonrakiIkon = document.createElement('span');
            sonrakiIkon.className = 'material-symbols-outlined';
            sonrakiIkon.textContent = 'chevron_right';
            sonraki.appendChild(sonrakiIkon);
            sonraki.addEventListener('click', function (ev) {
                ev.stopPropagation();
                ldLightboxYon(1);
            });

            kap.addEventListener('click', function (ev) {
                if (ustBar.contains(ev.target) || altBar.contains(ev.target)) return;
                if (ev.target === resim) return;
                if (ev.target.closest && ev.target.closest('button, a[href]')) return;
                ldLightboxKapat();
            });

            ustBar.appendChild(sayac);
            ustBar.appendChild(kapat);
            altBar.appendChild(ad);
            altBar.appendChild(indirKutu);
            orta.appendChild(resim);
            orta.appendChild(onceki);
            orta.appendChild(sonraki);
            kap.appendChild(orta);
            kap.appendChild(ustBar);
            kap.appendChild(altBar);
            document.body.appendChild(kap);

            ldLightboxEl = kap;
            ldLightboxParcalar = {
                kap: kap,
                govde: orta,
                resim: resim,
                onceki: onceki,
                sonraki: sonraki,
                sayac: sayac,
                ad: ad,
                indir: indirKutu,
                kapat: kapat
            };
            return kap;
        }

        let ldIndirSira = 0;

        function ldIndirEngelEl(metin, baslik) {
            const engel = document.createElement('span');
            engel.style.cssText = 'display:inline-flex;align-items:center;gap:6px;font-size:11px;font-weight:700;color:#fbbf24;cursor:default;';
            if (baslik) engel.setAttribute('title', baslik);
            const ikon = document.createElement('span');
            ikon.className = 'material-symbols-outlined';
            ikon.style.cssText = 'font-size:16px;';
            ikon.textContent = 'lock';
            const etiket = document.createElement('span');
            etiket.textContent = metin;
            engel.appendChild(ikon);
            engel.appendChild(etiket);
            return engel;
        }

        function ldIndirMesajEl(metin, renk, ikonAdi) {
            const mesaj = document.createElement('span');
            mesaj.setAttribute('role', 'status');
            mesaj.style.cssText = 'display:inline-flex;align-items:center;gap:6px;font-size:11px;font-weight:700;color:' + renk + ';cursor:default;';
            if (metin) mesaj.setAttribute('title', metin);
            const ikon = document.createElement('span');
            ikon.className = 'material-symbols-outlined';
            ikon.style.cssText = 'font-size:16px;';
            ikon.textContent = ikonAdi;
            const etiket = document.createElement('span');
            etiket.textContent = metin;
            mesaj.appendChild(ikon);
            mesaj.appendChild(etiket);
            return mesaj;
        }

        function ldIndirDugmeUret(url, ek) {
            const backend = window.pyBackend;
            if (!backend || typeof backend.download_image_html !== 'function') return null;
            const urlYolu = (ek && ek.path) ? String(ek.path) : String(url || '');
            const coz = ldEkYoluCoz(ek && ek.path ? String(ek.path) : '');
            const drive_id = String((ek && ek.drive_id) || (coz && coz.drive_id) || '');
            const ad = ldEkAdi(ek) || 'resim';
            const sira = ldIndirSira;
            let dugme = null;
            try {
                dugme = document.createElement('button');
                dugme.type = 'button';
                dugme.style.cssText = 'display:inline-flex;align-items:center;gap:6px;padding:7px 14px;border-radius:8px;background:#4fdbc8;color:#0a2a26;font-size:12px;font-weight:700;text-decoration:none;border:1px solid #4fdbc8;cursor:pointer;white-space:nowrap;font-family:inherit;';
                const ikon = document.createElement('span');
                ikon.className = 'material-symbols-outlined';
                ikon.style.cssText = 'font-size:16px;';
                ikon.textContent = 'download';
                dugme.appendChild(ikon);
                dugme.appendChild(document.createTextNode('İndir'));
                dugme.addEventListener('click', function (ev) {
                    ev.stopPropagation();
                    ldIndirBasla(dugme, url, ek, urlYolu, drive_id, ad, sira);
                });
            } catch (e) {
                dugme = null;
            }
            return dugme;
        }

        function ldIndirKutuyaYaz(url, ek, mesajEl) {
            const kutu = ldLightboxParcalar && ldLightboxParcalar.indir;
            if (!kutu) return;
            kutu.textContent = '';
            if (mesajEl) kutu.appendChild(mesajEl);
            const dugme = ldIndirDugmeUret(url, ek);
            if (dugme) {
                kutu.appendChild(dugme);
                return;
            }
            kutu.appendChild(ldIndirEngelEl('İndirme hazır değil', 'Resim indirme yardımı henüz bağlanmadı; daha sonra yeniden deneyin.'));
        }

        function ldIndirBasla(dugme, url, ek, urlYolu, drive_id, ad, sira) {
            const backend = window.pyBackend;
            if (!backend || typeof backend.download_image_html !== 'function') return;
            if (dugme.disabled) return;
            dugme.disabled = true;
            dugme.style.opacity = '0.6';
            let bitti = false;
            const sonucIsle = function (fn) {
                if (bitti) return;
                bitti = true;
                if (sira !== ldIndirSira || !ldLightboxAcikMi) return;
                fn();
            };
            setTimeout(function () {
                if (bitti) return;
                bitti = true;
                if (sira !== ldIndirSira) return;
                dugme.disabled = false;
                dugme.style.opacity = '';
            }, 15000);
            try {
                backend.download_image_html(urlYolu, drive_id, ad, function (sonuc) {
                    const metin = typeof sonuc === 'string' ? sonuc : '';
                    if (metin === 'ok') {
                        sonucIsle(function () {
                            ldIndirKutuyaYaz(url, ek, ldIndirMesajEl('Kaydedildi', '#4fdbc8', 'check_circle'));
                        });
                        return;
                    }
                    if (metin === 'iptal') {
                        sonucIsle(function () {
                            ldIndirGuncelle(url, ek);
                        });
                        return;
                    }
                    const hata = metin ? metin.replace(/^HATA:\s*/, '') : 'İndirme başarısız.';
                    sonucIsle(function () {
                        ldIndirKutuyaYaz(url, ek, ldIndirMesajEl(hata, '#ff5451', 'error'));
                    });
                });
            } catch (hata) {
                sonucIsle(function () {
                    ldIndirKutuyaYaz(url, ek, ldIndirMesajEl('İndirme başlatılamadı.', '#ff5451', 'error'));
                });
            }
        }

        function ldIndirGuncelle(url, ek, bekleme) {
            const kutu = ldLightboxParcalar && ldLightboxParcalar.indir;
            if (!kutu) return;
            ldIndirSira += 1;
            kutu.textContent = '';
            if (bekleme) {
                const hazirlik = document.createElement('span');
                hazirlik.style.cssText = 'font-size:11px;font-weight:700;color:#6b7394;cursor:default;';
                hazirlik.textContent = 'İndirme hazırlanıyor…';
                kutu.appendChild(hazirlik);
                return;
            }
            const gecerli = !!(url && ldUrlGecerli(url));
            if (!gecerli) {
                kutu.appendChild(ldIndirEngelEl('İndirilemiyor — bu cihazda dosya yok', 'Bu cihazda dosya yok; indirme başlatılamaz.'));
                return;
            }
            const backend = window.pyBackend;
            if (!backend || typeof backend.download_image_html !== 'function') {
                kutu.appendChild(ldIndirEngelEl('İndirme hazır değil', 'Resim indirme yardımı henüz bağlanmadı; daha sonra yeniden deneyin.'));
                return;
            }
            ldIndirKutuyaYaz(url, ek, null);
        }

        function ldLightboxCiz() {
            const durum = ldLightboxDurum;
            const p = ldLightboxParcalar;
            if (!durum || !p) return;
            const ek = durum.resimler[durum.idx];
            const adet = durum.resimler.length;
            ldLightboxSira += 1;
            const sira = ldLightboxSira;
            ldLightboxResimAktif = false;
            p.sayac.textContent = (durum.idx + 1) + ' / ' + adet;
            p.ad.textContent = ldEkAdi(ek) || 'Resim';
            p.onceki.style.display = adet > 1 ? 'flex' : 'none';
            p.sonraki.style.display = adet > 1 ? 'flex' : 'none';
            p.govde.textContent = '';
            p.govde.appendChild(ldIskelet(240, LD_ISKELET_ARALIK));
            ldIndirGuncelle('', ek, true);
            ldResimUrlAl(ek, function (url) {
                if (sira !== ldLightboxSira || !ldLightboxAcikMi) return;
                if (!url || !ldUrlGecerli(url)) {
                    p.govde.textContent = '';
                    p.govde.appendChild(ldResimYokGovde('Resim bulunamadı', "Dosya bu cihazda yok ve Drive'dan da indirilemedi.", LD_ISKELET_ARALIK, 220));
                    ldIndirGuncelle('', ek);
                    return;
                }
                ldLightboxResimAktif = true;
                p.resim.src = url;
                ldIndirGuncelle(url, ek);
            });
        }

        function ldLightboxYon(fark) {
            const durum = ldLightboxDurum;
            if (!durum || durum.resimler.length < 2) return;
            durum.idx = (durum.idx + fark + durum.resimler.length) % durum.resimler.length;
            ldLightboxCiz();
        }

        function ldLightboxTus(olay) {
            if (!ldLightboxAcikMi) return;
            if (olay.key === 'Escape') {
                olay.preventDefault();
                ldLightboxKapat();
                return;
            }
            if (olay.key === 'ArrowLeft') {
                olay.preventDefault();
                ldLightboxYon(-1);
                return;
            }
            if (olay.key === 'ArrowRight') {
                olay.preventDefault();
                ldLightboxYon(1);
                return;
            }
            if (olay.key === 'Tab' && ldLightboxEl) {
                const odak = Array.prototype.filter.call(
                    ldLightboxEl.querySelectorAll('button, a[href]'),
                    function (el) { return el.offsetParent !== null; }
                );
                if (odak.length === 0) return;
                const ilk = odak[0];
                const son = odak[odak.length - 1];
                if (olay.shiftKey && document.activeElement === ilk) {
                    olay.preventDefault();
                    son.focus();
                } else if (!olay.shiftKey && document.activeElement === son) {
                    olay.preventDefault();
                    ilk.focus();
                } else if (!ldLightboxEl.contains(document.activeElement)) {
                    olay.preventDefault();
                    ilk.focus();
                }
            }
        }

        function ldLightboxAc(ekler, hedefEk) {
            const kaynak = ekler || [];
            const resimler = [];
            for (let i = 0; i < kaynak.length; i++) {
                if (kaynak[i] && kaynak[i].type === 'resim') resimler.push(kaynak[i]);
            }
            if (resimler.length === 0) return;
            let idx = resimler.indexOf(hedefEk);
            if (idx < 0) idx = 0;
            const kutu = ldLightboxElementi();
            const odonce = document.activeElement;
            ldLightboxDurum = { resimler: resimler, idx: idx, odonce: odonce };
            if (!ldLightboxAcikMi) {
                ldLightboxAcikMi = true;
                document.addEventListener('keydown', ldLightboxTus);
            }
            ldOnizlemeGizle();
            kutu.style.display = 'flex';
            ldLightboxCiz();
            if (ldLightboxParcalar && ldLightboxParcalar.kapat) ldLightboxParcalar.kapat.focus();
        }

        function ldLightboxKapat() {
            if (!ldLightboxAcikMi) return;
            ldLightboxAcikMi = false;
            document.removeEventListener('keydown', ldLightboxTus);
            const durum = ldLightboxDurum;
            ldLightboxDurum = null;
            ldLightboxSira += 1;
            ldLightboxResimAktif = false;
            if (ldLightboxEl) ldLightboxEl.style.display = 'none';
            const p = ldLightboxParcalar;
            if (p) {
                p.govde.textContent = '';
                p.resim.removeAttribute('src');
                p.ad.textContent = '';
                p.sayac.textContent = '';
                p.indir.textContent = '';
            }
            const geri = durum && durum.odonce;
            if (geri && typeof geri.focus === 'function' && document.body.contains(geri)) {
                try { geri.focus(); } catch (e) { }
            }
        }

        function ldKatmanlariKapat() {
            ldOnizlemeGizle();
            if (ldLightboxAcikMi) ldLightboxKapat();
            if (ldDriveResimAcik) ldDriveResimKapat();
        }

        function ldKutuBul(listEl, hedef) {
            if (!hedef || !hedef.closest) return null;
            const kutu = hedef.closest('.ld-ek-kutu');
            if (!kutu || !listEl.contains(kutu)) return null;
            return kutu;
        }

        function ldEkBul(listEl, kutu) {
            const bilgi = LD_LISTE_BILGI.get(listEl);
            if (!bilgi || !kutu) return null;
            const idx = parseInt(kutu.dataset.ldIdx, 10);
            if (isNaN(idx)) return null;
            const ek = bilgi.ekler[idx];
            return (ek && typeof ek === 'object') ? ek : null;
        }

        function ldDelegeKur(listEl) {
            if (LD_DELEGE_KURULAN.has(listEl)) return;
            LD_DELEGE_KURULAN.add(listEl);

            listEl.addEventListener('mouseover', function (ev) {
                if (ev.target && ev.target.closest && ev.target.closest('button')) return;
                const kutu = ldKutuBul(listEl, ev.target);
                if (!kutu || kutu.dataset.ldTip !== 'resim') return;
                const ek = ldEkBul(listEl, kutu);
                if (!ek) return;
                ldOnizlemeGoster(ek, kutu, ev);
            });

            listEl.addEventListener('mouseout', function (ev) {
                const kutu = ldKutuBul(listEl, ev.target);
                if (!kutu) return;
                const ilgili = ev.relatedTarget;
                if (ilgili && ilgili.nodeType === 1 && kutu.contains(ilgili)) return;
                ldOnizlemeGizleGecikmeli();
            });

            listEl.addEventListener('click', function (ev) {
                if (ev.target && ev.target.closest && ev.target.closest('button, a[href]')) return;
                const kutu = ldKutuBul(listEl, ev.target);
                if (!kutu || kutu.dataset.ldTip !== 'resim') return;
                const ek = ldEkBul(listEl, kutu);
                const bilgi = LD_LISTE_BILGI.get(listEl);
                if (!ek || !bilgi) return;
                ldLightboxAc(bilgi.ekler, ek);
            });

            listEl.addEventListener('keydown', function (ev) {
                if (ev.key !== 'Enter' && ev.key !== ' ' && ev.key !== 'Spacebar') return;
                const kutu = ldKutuBul(listEl, ev.target);
                if (!kutu || ev.target !== kutu || kutu.dataset.ldTip !== 'resim') return;
                const ek = ldEkBul(listEl, kutu);
                const bilgi = LD_LISTE_BILGI.get(listEl);
                if (!ek || !bilgi) return;
                ev.preventDefault();
                ldLightboxAc(bilgi.ekler, ek);
            });
        }

        function renderLDEkler(listEl, ekler, mod) {
            const hedef = listEl || document.getElementById('ld-ekler-container');
            if (!hedef) return;
            const liste = (ekler === undefined || ekler === null) ? (window.currentLDEkler || []) : ekler;
            const kip = (mod === 'goruntule') ? 'goruntule' : 'duzenle';
            ldOnizlemeGizle();
            LD_LISTE_BILGI.set(hedef, { ekler: liste, mod: kip });
            ldDelegeKur(hedef);
            hedef.textContent = '';
            for (let i = 0; i < liste.length; i++) {
                const ek = liste[i];
                if (!ek || typeof ek !== 'object') continue;

                let icon = 'link';
                if(ek.type === 'prosedur') icon = 'receipt_long';
                if(ek.type === 'dosya') icon = 'attachment';
                if(ek.type === 'deney') icon = 'science';
                if(ek.type === 'resim') icon = 'image';
                if(ek.type === 'ses') icon = 'audio_file';

                const kutu = document.createElement('div');
                kutu.className = 'ld-ek-kutu px-2 py-1 bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 rounded text-[#e2e8f8] text-xs flex items-center gap-' + (kip === 'duzenle' ? '2' : '1');
                kutu.dataset.ldIdx = String(i);
                const ikonSpan = document.createElement('span');
                ikonSpan.className = 'material-symbols-outlined text-[14px] text-[#4fdbc8]';
                ikonSpan.textContent = icon;
                kutu.appendChild(ikonSpan);
                kutu.appendChild(document.createTextNode(ek.label || ''));
                if (ek.stok_dustu) {
                    const rozet = document.createElement('span');
                    rozet.className = 'px-1.5 py-0.5 bg-[rgba(79,219,200,0.15)] border border-[#4fdbc8]/40 rounded text-[10px] font-bold text-[#4fdbc8] whitespace-nowrap';
                    rozet.textContent = 'stok düştü ✓';
                    kutu.appendChild(rozet);
                }
                if (ek.type === 'resim') {
                    kutu.dataset.ldTip = 'resim';
                    kutu.classList.add('cursor-pointer');
                    if (kip !== 'duzenle') {
                        kutu.setAttribute('role', 'button');
                        kutu.tabIndex = 0;
                        kutu.setAttribute('aria-label', 'Resmi büyüt: ' + (ldEkAdi(ek) || 'Resim'));
                    }
                }
                if (kip === 'duzenle') {
                    const silIdx = i;
                    const silBtn = document.createElement('button');
                    silBtn.type = 'button';
                    silBtn.className = 'text-[#ff5451] hover:text-white font-bold ml-1';
                    silBtn.textContent = 'X';
                    silBtn.addEventListener('click', function () {
                        if (liste !== window.currentLDEkler) return;
                        if (window.currentLDEkler[silIdx] === undefined) return;
                        window.currentLDEkler.splice(silIdx, 1);
                        renderLDEkler();
                    });
                    kutu.appendChild(silBtn);
                }
                hedef.appendChild(kutu);
            }
        }

        function ldResimEkEkle(veri) {
            if (!veri || !veri.path) return false;
            const filename = veri.name || ldDosyaAdi(veri.path);
            const ek = { type: 'resim', path: veri.path, label: 'Resim: ' + filename };
            if (veri.drive_id) ek.drive_id = veri.drive_id;
            if (veri.name) ek.name = veri.name;
            if (veri.ext) ek.ext = veri.ext;
            window.currentLDEkler.push(ek);
            renderLDEkler();
            return true;
        }

        function uploadLabDefteriImage() {
            if (pyBackend && pyBackend.upload_image_html) {
                pyBackend.upload_image_html(function (path) {
                    if (path) ldResimEkEkle(ldEkYoluCoz(path));
                });
            }
        }

        function ldDriveListeCoz(yanit) {
            if (typeof yanit !== 'string' || !yanit) {
                return { ok: false, hata: 'Drive yanıtı okunamadı.', dosyalar: [] };
            }
            let veri = null;
            try { veri = JSON.parse(yanit); } catch (e) { veri = null; }
            if (!veri || typeof veri !== 'object' || Array.isArray(veri)) {
                return { ok: false, hata: 'Drive yanıtı okunamadı.', dosyalar: [] };
            }
            if (veri.ok !== true) {
                return { ok: false, hata: veri.hata ? String(veri.hata) : 'bilinmeyen hata', dosyalar: [] };
            }
            const kaynak = Array.isArray(veri.dosyalar) ? veri.dosyalar : [];
            const dosyalar = [];
            for (let i = 0; i < kaynak.length; i++) {
                const d = kaynak[i];
                if (!d || typeof d !== 'object' || !d.id) continue;
                dosyalar.push({
                    id: String(d.id),
                    name: d.name ? String(d.name) : '',
                    mimeType: d.mimeType ? String(d.mimeType) : '',
                    size: (d.size === null || d.size === undefined) ? '' : String(d.size),
                    modifiedTime: d.modifiedTime ? String(d.modifiedTime) : ''
                });
            }
            return { ok: true, hata: '', dosyalar: dosyalar };
        }

        let ldDriveResimOdonce = null;
        let ldDriveResimAcik = false;
        let ldDriveResimSira = 0;

        function ldDriveResimDurum(metin) {
            const el = document.getElementById('ld-drive-resim-durum');
            if (el) el.textContent = metin || '';
        }

        function ldDriveResimKapat() {
            if (!ldDriveResimAcik) return;
            ldDriveResimAcik = false;
            document.removeEventListener('keydown', ldDriveResimTus);
            const modal = document.getElementById('ld-drive-resim-modal');
            if (modal) modal.classList.add('hidden');
            const liste = document.getElementById('ld-drive-resim-liste');
            if (liste) liste.textContent = '';
            ldDriveResimDurum('');
            const geri = ldDriveResimOdonce;
            ldDriveResimOdonce = null;
            if (geri && typeof geri.focus === 'function' && document.body.contains(geri)) {
                try { geri.focus(); } catch (e) { }
            }
        }

        function ldDriveResimTus(olay) {
            if (!ldDriveResimAcik) return;
            if (olay.key === 'Escape') {
                olay.preventDefault();
                ldDriveResimKapat();
                return;
            }
            if (olay.key === 'Tab') {
                const modal = document.getElementById('ld-drive-resim-modal');
                if (!modal) return;
                const odak = Array.prototype.filter.call(
                    modal.querySelectorAll('button, a[href]'),
                    function (el) { return el.offsetParent !== null; }
                );
                if (odak.length === 0) return;
                const ilk = odak[0];
                const son = odak[odak.length - 1];
                if (olay.shiftKey && document.activeElement === ilk) {
                    olay.preventDefault();
                    son.focus();
                } else if (!olay.shiftKey && document.activeElement === son) {
                    olay.preventDefault();
                    ilk.focus();
                } else if (!modal.contains(document.activeElement)) {
                    olay.preventDefault();
                    ilk.focus();
                }
            }
        }

        function ldDriveTarihStr(iso) {
            if (!iso) return '';
            const d = new Date(iso);
            if (isNaN(d.getTime())) return '';
            return ldTarihStr(d);
        }

        function ldDriveResimSatirUret(pid, dosya, sira) {
            const dugme = document.createElement('button');
            dugme.type = 'button';
            dugme.className = 'w-full text-left px-3 py-2 bg-[#111a30] border border-[#1e2d4a] rounded text-sm text-[#e2e8f8] hover:border-[#60a5fa]/60 hover:bg-[rgba(96,165,250,0.08)] transition-colors flex items-center gap-2 focus:border-[#60a5fa] outline-none';
            const ikon = document.createElement('span');
            ikon.className = 'material-symbols-outlined text-[16px] text-[#60a5fa]';
            ikon.textContent = 'image';
            const ad = document.createElement('span');
            ad.className = 'flex-1 min-w-0 truncate font-bold';
            ad.textContent = dosya.name || dosya.id;
            const tarih = document.createElement('span');
            tarih.className = 'text-xs text-[#6b7394] whitespace-nowrap';
            tarih.textContent = ldDriveTarihStr(dosya.modifiedTime);
            dugme.appendChild(ikon);
            dugme.appendChild(ad);
            dugme.appendChild(tarih);
            dugme.addEventListener('click', function () {
                if (sira !== ldDriveResimSira) return;
                ldDriveResimSecimYap(pid, dosya, sira);
            });
            return dugme;
        }

        function ldDriveDugmeleriKilitle(liste, kilitle) {
            if (!liste) return;
            Array.prototype.forEach.call(liste.querySelectorAll('button'), function (b) {
                b.disabled = !!kilitle;
            });
        }

        function ldDriveResimSecimYap(pid, dosya, sira) {
            if (sira !== ldDriveResimSira || !ldDriveResimAcik) return;
            if (!(window.pyBackend && pyBackend.ld_drive_resim_indir_html)) {
                ldDriveResimDurum('Drive indirme aracı mevcut değil.');
                return;
            }
            const liste = document.getElementById('ld-drive-resim-liste');
            ldDriveDugmeleriKilitle(liste, true);
            ldDriveResimDurum('Resim indiriliyor: ' + (dosya.name || dosya.id) + '…');
            pyBackend.ld_drive_resim_indir_html(pid, dosya.id, function (yanit) {
                if (sira !== ldDriveResimSira || !ldDriveResimAcik) return;
                let ham = null;
                try { ham = JSON.parse(String(yanit || '')); } catch (e) { ham = null; }
                const veri = ldEkYoluCoz(yanit);
                if (!veri || !veri.path) {
                    const hata = (ham && ham.hata) ? String(ham.hata) : 'Resim indirilemedi.';
                    ldDriveResimDurum('Hata: ' + hata);
                    ldDriveDugmeleriKilitle(document.getElementById('ld-drive-resim-liste'), false);
                    return;
                }
                if (ldResimEkEkle(veri)) ldDriveResimKapat();
            });
        }

        function ldDriveResimListeYukle(pid, sira) {
            const liste = document.getElementById('ld-drive-resim-liste');
            if (!liste) return;
            liste.textContent = '';
            ldDriveResimDurum('Drive resimleri yükleniyor…');
            pyBackend.ld_drive_resim_liste_html(pid, function (yanit) {
                if (sira !== ldDriveResimSira || !ldDriveResimAcik) return;
                const veri = ldDriveListeCoz(yanit);
                liste.textContent = '';
                if (!veri.ok) {
                    ldDriveResimDurum('Resimler listelenemedi: ' + veri.hata);
                    return;
                }
                if (veri.dosyalar.length === 0) {
                    ldDriveResimDurum("Bu projenin Drive klasöründe resim bulunamadı.");
                    return;
                }
                ldDriveResimDurum(veri.dosyalar.length + ' resim bulundu. Eklemek için bir resim seçin.');
                veri.dosyalar.forEach(function (dosya) {
                    liste.appendChild(ldDriveResimSatirUret(pid, dosya, sira));
                });
                const ilk = liste.querySelector('button');
                if (ilk) ilk.focus();
            });
        }

        function ldDriveResimSec() {
            const pid = String((window.currentProjectData && window.currentProjectData.active_pid) || '');
            if (!pid) {
                showModernAlert('Proje Seçilmedi', "Drive'dan resim seçmek için lütfen bir proje seçin.", 'warning');
                return;
            }
            if (!(window.pyBackend && pyBackend.ld_drive_resim_liste_html)) {
                showModernAlert('Bağlantı Hatası', 'Drive resim listesi aracı mevcut değil.', 'critical');
                return;
            }
            const modal = document.getElementById('ld-drive-resim-modal');
            if (!modal) return;
            ldDriveResimOdonce = document.activeElement;
            ldDriveResimAcik = true;
            ldDriveResimSira += 1;
            modal.classList.remove('hidden');
            document.addEventListener('keydown', ldDriveResimTus);
            const kapatBtn = modal.querySelector('button');
            if (kapatBtn) kapatBtn.focus();
            ldDriveResimListeYukle(pid, ldDriveResimSira);
        }

        function uploadLabDefteriAudio() {
            if(pyBackend && pyBackend.upload_audio_file_html) {
                pyBackend.upload_audio_file_html();
                // Not kaydedilecek ve arkaplanda çevrilecek
                toggleLabDefteriModal(false);
            }
        }
        
        let isMicRecording = false;
        function ldMicButonSifirla() {
            const btn = document.getElementById('btn-ld-mic');
            const txt = document.getElementById('ld-mic-text');
            if (btn) {
                btn.disabled = false;
                btn.className = "px-3 py-1.5 bg-[rgba(255,84,81,0.1)] border border-[#ff5451]/30 text-[#ff5451] rounded hover:bg-[#ff5451] hover:text-[#fff] transition-colors text-xs font-bold flex items-center gap-1 whitespace-nowrap";
            }
            if (txt) txt.innerText = "Mikrofon";
        }
        function toggleLabDefteriMic() {
            if(typeof pyBackend === 'undefined' || !pyBackend) return;
            const btn = document.getElementById('btn-ld-mic');
            const txt = document.getElementById('ld-mic-text');
            if(!isMicRecording) {
                isMicRecording = true;
                if (btn) btn.className = "px-3 py-1.5 bg-[#ff5451] border border-[#ff5451] text-white rounded transition-colors text-xs font-bold flex items-center gap-1 animate-pulse whitespace-nowrap";
                if (txt) txt.innerText = "Durdur & Çevir";
                const secilenTarih = (document.getElementById('lab-defteri-tarih')?.value || '').trim();
                pyBackend.start_voice_record_html(secilenTarih, function(resJson) {
                    let res = null;
                    try { res = typeof resJson === 'string' ? JSON.parse(resJson || 'null') : resJson; } catch (e) { res = null; }
                    if (res && res.ok === false) {
                        isMicRecording = false;
                        ldMicButonSifirla();
                        if (typeof showModernAlert === 'function') {
                            showModernAlert('Ses Kaydı Hatası', res.hata || 'Mikrofon başlatılamadı.', 'warning');
                        }
                    }
                });
            } else {
                isMicRecording = false;
                if (btn) {
                    btn.disabled = true;
                    btn.className = "px-3 py-1.5 bg-[#ff5451]/20 border border-[#ff5451]/40 text-[#ff5451] rounded transition-colors text-xs font-bold flex items-center gap-1 opacity-75 cursor-wait whitespace-nowrap";
                }
                if (txt) txt.innerText = "Çevriliyor...";
                pyBackend.stop_voice_record_html();
            }
        }

        window.handleLabDefteriVoiceResult = function(payloadStr) {
            isMicRecording = false;
            ldMicButonSifirla();
            let res = null;
            try { res = typeof payloadStr === 'string' ? JSON.parse(payloadStr || 'null') : payloadStr; } catch (e) { res = null; }
            if (!res) {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Ses Çeviri Hatası', 'Ses çevrilemedi.', 'critical');
                }
                return;
            }
            const ok = Boolean(res.ok);
            const text = String(res.text || '').trim();
            const tarih = String(res.tarih || '').trim();
            const modal = document.getElementById('lab-defteri-modal');
            const acik = Boolean(modal && !modal.classList.contains('hidden'));

            if (ok && text && text !== '[Sessizlik]') {
                if (acik) {
                    const textarea = document.getElementById('lab-defteri-icerik');
                    if (textarea) {
                        const mevcut = textarea.value || '';
                        textarea.value = mevcut.trim() ? (mevcut.replace(/\s+$/, '') + '\n' + text) : text;
                        textarea.focus();
                    }
                } else if (window.pyBackend && pyBackend.save_lab_defteri_html) {
                    const data = {
                        icerik: `[Sesli Not]: ${text}`,
                        ekler: [],
                        kimler: window.currentProjectData?.user_profile?.name || "Ben"
                    };
                    if (tarih) data.tarih = tarih;
                    pyBackend.save_lab_defteri_html(JSON.stringify(data));
                }
            } else if (text === '[Sessizlik]') {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Ses Algılanamadı', 'Kayıtta konuşma algılanamadı ([Sessizlik]). Mikrofonun açık ve sistem ses ayarlarında doğru giriş cihazının seçili olduğundan emin olun.', 'warning');
                }
            } else if (!ok) {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Ses Çeviri Hatası', text || 'Ses çevrilemedi.', 'critical');
                }
            }
        };

        function ldTarihStr(d) {
            const p = function(n) { return String(n).padStart(2, '0'); };
            return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) + ' ' +
                p(d.getHours()) + ':' + p(d.getMinutes()) + ':' + p(d.getSeconds());
        }

        function ldStokOzetMetin(sonuclar, malzemeler) {
            if (!sonuclar || sonuclar.length === 0) return 'Stok düşülecek kayıt bulunamadı.';
            const birimBul = function(ad) {
                const m = (malzemeler || []).find(function(x) { return String(x.name || '') === String(ad || ''); });
                return m ? (m.unit || '') : '';
            };
            const parcalar = sonuclar.map(function(s) {
                const birim = birimBul(s.ad);
                if (s.bulunamadi) return s.ad + ' bulunamadı';
                if (s.kisitli) return s.ad + ' kısıtlı (düşen: ' + envGosterSayi(s.dusulen) + ' ' + birim + ')';
                return s.ad + ' ' + envGosterSayi(s.kalan) + ' ' + birim + ' kaldı';
            });
            return 'Stok düştü ✓ ' + parcalar.join(', ');
        }

        function ldStokDusToplu(ekler, bitisCb) {
            const kuyruk = (ekler || []).slice();
            function sonraki() {
                const ek = kuyruk.shift();
                if (!ek) { if (bitisCb) bitisCb(); return; }
                const malzemeler = ek.guncel_malzemeler || [];
                if (!(window.pyBackend && pyBackend.prosedur_stok_dus_html)) {
                    if (bitisCb) bitisCb();
                    return;
                }
                const pid = String(ek.pid || '');
                if (!pid) {
                    sonraki();
                    return;
                }
                pyBackend.prosedur_stok_dus_html(pid, JSON.stringify(malzemeler), function(sonucJson) {
                    let sonuclar = [];
                    try { sonuclar = JSON.parse(sonucJson || '[]'); } catch (e) { sonuclar = []; }
                    const ozet = ldStokOzetMetin(sonuclar, malzemeler);
                    ek.stok_dustu = true;
                    ek.stok_dus_kayit = { tarih: ldTarihStr(new Date()), ozet: ozet };
                    if (typeof prosToastGoster === 'function') prosToastGoster(ozet);
                    sonraki();
                });
            }
            sonraki();
        }

        function ldNotTekrarKaydet(data) {
            if (window.pyBackend && pyBackend.save_lab_defteri_html) {
                pyBackend.save_lab_defteri_html(JSON.stringify(data));
            }
        }

        function submitLabDefteri() {
            const icerik = document.getElementById('lab-defteri-icerik').value.trim();
            if (!icerik && window.currentLDEkler.length === 0) {
                showModernAlert('Eksik Alan', 'Lütfen bir not içeriği veya ek giriniz.', 'warning');
                return;
            }
            
            const origId = document.getElementById('lab-defteri-original-id').value;
            const origTarih = document.getElementById('lab-defteri-original-tarih').value;
            const secilenTarih = (document.getElementById('lab-defteri-tarih')?.value || '').trim();
            
            const data = {
                icerik: icerik,
                ekler: window.currentLDEkler,
                kimler: window.currentProjectData?.user_profile?.name || "Ben",
            };
            
            if (origId) data.id = origId;
            if (secilenTarih) { data.tarih = secilenTarih; }
            if (origTarih) { data.original_tarih = origTarih; if (!data.tarih) data.tarih = origTarih; }
            
            if (pyBackend && pyBackend.save_lab_defteri_html) {
                toggleLabDefteriModal(false);
                pyBackend.save_lab_defteri_html(JSON.stringify(data), function(sonuc) {
                    let yanit = null;
                    try { yanit = JSON.parse(sonuc || ''); } catch (e) { yanit = null; }
                    if (!(yanit && yanit.ok)) {
                        showModernAlert('Kayıt Hatası', 'Not kaydedilemedi.', 'critical');
                        return;
                    }
                    if (yanit.id) data.id = yanit.id;
                    if (yanit.tarih) data.tarih = yanit.tarih;
                    const dusulacak = (data.ekler || []).filter(function(e) {
                        return e && e.type === 'prosedur' && e.stok_dus && !e.stok_dustu &&
                            Array.isArray(e.guncel_malzemeler) && e.guncel_malzemeler.length > 0;
                    });
                    if (dusulacak.length > 0) {
                        const aktifPid = String((window.currentProjectData && window.currentProjectData.active_pid) || '');
                        dusulacak.forEach(function(e) {
                            if (!e.pid && aktifPid) e.pid = aktifPid;
                        });
                        ldStokDusToplu(dusulacak, function() {
                            ldNotTekrarKaydet(data);
                        });
                    }
                });
            } else {
                showModernAlert('Bağlantı Hatası', 'Backend bağlantısı kurulamadı.', 'critical');
                toggleLabDefteriModal(false);
            }
        }
        window.debouncedRenderLabDefteri = debounce(renderLabDefteri, 200);
