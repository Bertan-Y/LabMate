

        // Deney durum enum'ları için tek kaynak (Qt menüsü: ACTIVE/PAUSED/CANCELLED/COMPLETED,
        // mobil kanonik: FINISHED; COMPLETED geriye dönük uyumluluk için de desteklenir)
        const DENEY_DURUM_BILGI = {
            'ACTIVE':    { text: 'Aktif',         renk: '#4fdbc8' },
            'PAUSED':    { text: 'Duraklatıldı',  renk: '#facc15' },
            'COMPLETED': { text: 'Tamamlandı',    renk: '#4ade80' },
            'FINISHED':  { text: 'Bitti',         renk: '#4ade80' },
            'CANCELLED': { text: 'İptal Edildi',  renk: '#8b95ad' }
        };
        function deneyDurumBilgi(durum) {
            return DENEY_DURUM_BILGI[durum] || DENEY_DURUM_BILGI['ACTIVE'];
        }

        // ── Liste görünümü: durum filtre çipleri (Tümü/Aktif/Duraklatıldı/Bitti/İptal) ──
        var deneyFiltreDurum = 'all';
        const DENEY_CIP_SINIF_ACIK = "deney-filtre-cip px-2.5 py-1 rounded-full text-xs font-bold border transition-colors cursor-pointer bg-[#4fdbc8] text-[#0a2a26] border-[#4fdbc8] shadow-[0_0_10px_rgba(79,219,200,0.3)]";
        const DENEY_CIP_SINIF_KAPALI = "deney-filtre-cip px-2.5 py-1 rounded-full text-xs font-bold border transition-colors cursor-pointer bg-[#111a30] text-[#b0b8d0] border-[#1e2d4a] hover:text-[#e2e8f8] hover:border-[#4fdbc8]/50";

        function deneyFiltreUygun(kayit, filtre) {
            if (!filtre || filtre === 'all') return true;
            const durum = String((kayit && kayit.durum) || 'ACTIVE');
            if (filtre === 'ACTIVE') return durum === 'ACTIVE';
            // "Bitti": eski COMPLETED kayıtları da kapsar (backend FINISHED'a çeviriyor)
            if (filtre === 'FINISHED') return durum === 'FINISHED' || durum === 'COMPLETED';
            return durum === filtre;
        }

        function deneyFiltreAyarla(filtre) {
            deneyFiltreDurum = (typeof filtre === 'string' && filtre) ? filtre : 'all';
            const cipler = (document && document.querySelectorAll) ? document.querySelectorAll('[data-durum-filtre]') : [];
            Array.prototype.forEach.call(cipler, function (btn) {
                const deger = btn.getAttribute('data-durum-filtre') || 'all';
                const aktif = deger === deneyFiltreDurum;
                btn.className = aktif ? DENEY_CIP_SINIF_ACIK : DENEY_CIP_SINIF_KAPALI;
                btn.setAttribute('aria-pressed', aktif ? 'true' : 'false');
            });
            renderDeneyler();
        }

        // ── Proje üyeleri: dashboard payload'ındaki active_project.uyeler (ad/unvan/email/rol) ──
        function deneyUyeListesi() {
            const ap = (window.currentProjectData && window.currentProjectData.active_project) || null;
            if (!ap) return [];
            const liste = [];
            const gorulen = [];
            const ekle = function (ham, unvan, email) {
                const ad = adTemizAd(typeof ham === 'string' ? ham : ((ham && ham.ad) || ''));
                if (!ad) return;
                const norm = adNorm(ad);
                if (!norm || gorulen.indexOf(norm) !== -1) return;
                gorulen.push(norm);
                liste.push({
                    ad: ad,
                    unvan: typeof unvan === 'string' ? unvan : '',
                    email: typeof email === 'string' ? email : ''
                });
            };
            // 1) Birincil kaynak: proje üyeleri
            if (Array.isArray(ap.uyeler)) {
                ap.uyeler.forEach(u => {
                    if (!u) return;
                    ekle(u.ad, u.unvan, u.email);
                });
            }
            // 2) Fallback: atanabilir kişiler / eski arastirmacilar metni (aynı ad tekilleşir)
            if (Array.isArray(ap.atanabilir_kisiler)) {
                ap.atanabilir_kisiler.forEach(a => ekle(a, '', ''));
            }
            if (typeof ap.arastirmacilar === 'string') {
                ap.arastirmacilar.split(',').forEach(a => ekle(a, '', ''));
            }
            return liste;
        }

        function deneySorumluSecenekleriniDoldur(secili) {
            const s = document.getElementById('deney-sorumlu');
            if (!s) return;
            s.innerHTML = '<option value="">— Seçiniz —</option>';
            deneyUyeListesi().forEach(u => {
                const opt = document.createElement('option');
                opt.value = u.ad;
                opt.innerText = u.ad;
                const ipucu = [u.unvan, u.email].filter(Boolean).join(' · ');
                if (ipucu) opt.title = ipucu;
                s.appendChild(opt);
            });

            const seciliTemiz = String(secili == null ? '' : secili).trim();
            if (!seciliTemiz) { s.value = ''; return; }

            // Kayıtlı sorumlu listede yoksa (farklı üye/ad) da seçili görünsün
            let mevcut = false;
            const secenekler = s.options || [];
            for (let i = 0; i < secenekler.length; i++) {
                if (secenekler[i].value === seciliTemiz) { mevcut = true; break; }
            }
            if (!mevcut) {
                const opt = document.createElement('option');
                opt.value = seciliTemiz;
                opt.innerText = seciliTemiz;
                s.appendChild(opt);
            }
            s.value = seciliTemiz;
        }

        // gg.aa.yyyy (Qt tarafının kullandığı biçim); ISO girdi girerse çevirir
        function deneyTarihBicimle(deger) {
            const s = String(deger == null ? '' : deger).trim();
            if (!s) return '';
            const iso = s.match(/^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})$/);
            if (iso) {
                const gg = String(parseInt(iso[3], 10)).padStart(2, '0');
                const aa = String(parseInt(iso[2], 10)).padStart(2, '0');
                return gg + '.' + aa + '.' + iso[1];
            }
            return s;
        }

        function renderDeneyler() {
            if(!window.currentProjectData) return;
            const data = window.currentProjectData;
            
            if (data.stats.active_project_name) {
                document.getElementById('deneyler-title').innerText = data.stats.active_project_name + " Deneyleri";
            } else {
                document.getElementById('deneyler-title').innerText = "Proje Seçilmedi";
            }
            
            const list = document.getElementById('project-deneyler-list');
            if(!list) return;
            list.innerHTML = '';
            
            const tumu = (data.active_project && Array.isArray(data.active_project.deneyler)) ? data.active_project.deneyler : [];
            
            const toplamEl = document.getElementById('deneyler-toplam');
            if (toplamEl) toplamEl.innerText = String(tumu.length);
            
            // Lab Defteri not modali deney seçici: filtre/aramadan BAĞIMSIZ tam liste
            const deneySelect = document.getElementById('ld-deney-select');
            if (deneySelect) {
                deneySelect.innerHTML = '';
                tumu.forEach(d => {
                    const opt = document.createElement('option');
                    opt.value = d.id;
                    opt.innerText = d.ad || '';
                    deneySelect.appendChild(opt);
                });
            }
            
            const sayacEl = document.getElementById('deneyler-sayac');
            const sayaciYaz = function (n) {
                if (!sayacEl) return;
                sayacEl.innerText = (n === tumu.length)
                    ? (n + ' deney')
                    : (n + ' / ' + tumu.length + ' deney');
            };
            
            if(!data.active_pid) {
                list.innerHTML = '<tr><td colspan="6" class="px-6 py-8 text-center text-[#6b7394]">Lütfen sol menüden bir proje seçin.</td></tr>';
                sayaciYaz(0);
                return;
            }
            
            let items = tumu;
            const searchEl = document.getElementById('deneyler-search');
            const search = searchEl ? String(searchEl.value || '').trim() : '';
            if(search) {
                items = items.filter(i => esnekEslesirMi(search, i.ad, i.sorumlu));
            }
            if (deneyFiltreDurum && deneyFiltreDurum !== 'all') {
                items = items.filter(i => deneyFiltreUygun(i, deneyFiltreDurum));
            }
            sayaciYaz(items.length);
            
            if(items.length === 0) {
                const bosMesaj = (tumu.length === 0)
                    ? 'Henüz deney oluşturulmamış. "Yeni Deney" ile başlayın.'
                    : 'Filtre veya arama ile eşleşen deney bulunamadı.';
                list.innerHTML = '<tr><td colspan="6" class="px-6 py-8 text-center text-[#6b7394]">' + bosMesaj + '</td></tr>';
                return;
            }
            
            items.forEach(i => {
                const tr = document.createElement('tr');
                tr.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] cursor-pointer transition-colors";
                tr.onclick = () => viewDeney(encodeURIComponent(JSON.stringify(i)));

                const durum = deneyDurumBilgi(i.durum);
                const araGosterim = adListeTemizle(i.arastirmacilar || []).join(', ');

                // Deney Adı (+ araştırmacı alt satırı)
                const adTd = document.createElement('td');
                adTd.className = 'px-6 py-3 font-medium text-[#e2e8f8]';
                adTd.innerHTML = '<div class="max-w-[340px] min-w-0">'
                    + '<div class="truncate">' + (esc(i.ad) || 'İsimsiz Deney') + '</div>'
                    + (araGosterim
                        ? '<div class="text-xs text-[#6b7394] font-normal truncate" title="' + esc(araGosterim) + '">' + esc(araGosterim) + '</div>'
                        : '')
                    + '</div>';

                // Sorumlu
                const sorumluTd = document.createElement('td');
                sorumluTd.className = 'px-6 py-3 text-[#b0b8d0]';
                if (i.sorumlu && String(i.sorumlu).trim()) {
                    sorumluTd.textContent = String(i.sorumlu).trim();
                } else {
                    sorumluTd.innerHTML = '<span class="text-[#6b7394]">—</span>';
                }

                // Durum
                const durumTd = document.createElement('td');
                durumTd.className = 'px-6 py-3';
                durumTd.innerHTML = '<span class="inline-flex items-center gap-1.5 text-xs font-bold whitespace-nowrap" style="color:' + durum.renk + '">'
                    + '<span class="w-1.5 h-1.5 rounded-full shrink-0" style="background:' + durum.renk + '"></span>'
                    + esc(durum.text)
                    + '</span>';

                // Planlanan Bitiş / Başlangıç
                const bitisTd = document.createElement('td');
                bitisTd.className = 'px-6 py-3 text-[#b0b8d0]';
                bitisTd.textContent = (i.planlananBitis && String(i.planlananBitis).trim()) || '—';

                const tarihTd = document.createElement('td');
                tarihTd.className = 'px-6 py-3 text-[#b0b8d0]';
                tarihTd.textContent = (i.tarih && String(i.tarih).trim()) || '—';

                // İşlemler
                const islemTd = document.createElement('td');
                islemTd.className = 'px-6 py-3 text-right whitespace-nowrap';

                const gorBtn = document.createElement('button');
                gorBtn.className = 'p-1 bg-transparent text-[#b0b8d0] hover:text-[#4fdbc8] hover:bg-[rgba(79,219,200,0.1)] rounded transition-all border-none outline-none mr-1';
                gorBtn.title = 'Görüntüle';
                gorBtn.innerHTML = '<span class="material-symbols-outlined text-[20px] align-middle">visibility</span>';
                gorBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    viewDeney(encodeURIComponent(JSON.stringify(i)));
                };

                const duzenleBtn = document.createElement('button');
                duzenleBtn.className = 'p-1 bg-transparent text-[#4fdbc8] hover:bg-[rgba(79,219,200,0.1)] rounded transition-all border-none outline-none mr-1';
                duzenleBtn.title = 'Düzenle';
                duzenleBtn.innerHTML = '<span class="material-symbols-outlined text-[20px] align-middle">edit</span>';
                duzenleBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    toggleDeneyModal(true, encodeURIComponent(JSON.stringify(i)));
                };

                const silBtn = document.createElement('button');
                silBtn.className = 'p-1 bg-transparent text-[#ff5451] hover:bg-[rgba(255,84,81,0.1)] rounded transition-all border-none outline-none';
                silBtn.title = 'Sil';
                silBtn.innerHTML = '<span class="material-symbols-outlined text-[20px] align-middle">delete</span>';
                silBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    showCustomConfirm('Silme Onayı', "'" + escapeHtml(i.ad || 'Bu deney') + "' silinsin mi?", function (onay) {
                        if (onay && pyBackend && pyBackend.delete_deney_html) {
                            pyBackend.delete_deney_html(i.id);
                        }
                    });
                };

                islemTd.appendChild(gorBtn);
                islemTd.appendChild(duzenleBtn);
                islemTd.appendChild(silBtn);

                tr.appendChild(adTd);
                tr.appendChild(sorumluTd);
                tr.appendChild(durumTd);
                tr.appendChild(bitisTd);
                tr.appendChild(tarihTd);
                tr.appendChild(islemTd);
                list.appendChild(tr);
            });
        }
        
        function handleArastirmaciSelect() {
            const val = document.getElementById('deney-arastirmaci-select').value;
            if (val === '__DIGER__') {
                document.getElementById('deney-arastirmaci-diger-container').classList.remove('hidden');
                document.getElementById('deney-arastirmaci-diger').focus();
            } else {
                document.getElementById('deney-arastirmaci-diger-container').classList.add('hidden');
            }
        }

        function addArastirmaciToDeney(isDiger) {
            let name = "";
            if (isDiger) {
                name = document.getElementById('deney-arastirmaci-diger').value.trim();
                document.getElementById('deney-arastirmaci-diger').value = "";
                document.getElementById('deney-arastirmaci-select').value = "";
                document.getElementById('deney-arastirmaci-diger-container').classList.add('hidden');
            } else {
                const s = document.getElementById('deney-arastirmaci-select');
                if (s.value === '__DIGER__' || !s.value) return;
                name = s.options[s.selectedIndex].text;
                s.value = "";
            }
            if (!name) return;
            name = adTemizAd(name);
            if (!name) return;
            
            const input = document.getElementById('deney-arastirmacilar');
            const current = adListeTemizle(input.value.split(','));
            if (current.map(adNorm).indexOf(adNorm(name)) === -1) {
                current.push(name);
                input.value = current.join(', ');
            }
        }

        function toggleDeneyModal(show, dataStr = null) {
            const modal = document.getElementById('deney-modal');
            if (show) {
                document.getElementById('deney-id').value = '';
                document.getElementById('deney-ad').value = '';
                document.getElementById('deney-bitis').value = '';
                const tarihEl = document.getElementById('deney-tarih');
                if (tarihEl) tarihEl.value = '';
                document.getElementById('deney-arastirmacilar').value = '';
                document.getElementById('deney-durum').value = 'ACTIVE';
                deneySorumluSecenekleriniDoldur('');
                
                const s = document.getElementById('deney-arastirmaci-select');
                s.innerHTML = '<option value="">Araştırmacı Seçin...</option>';
                if(window.currentProjectData && window.currentProjectData.active_project && window.currentProjectData.active_project.arastirmacilar) {
                    const existing = window.currentProjectData.active_project.arastirmacilar.split(',').map(x => x.trim()).filter(x => x);
                    adListeTemizle(existing).forEach(a => {
                        const opt = document.createElement('option');
                        opt.value = a;
                        opt.innerText = a;
                        s.appendChild(opt);
                    });
                }
                const digerOpt = document.createElement('option');
                digerOpt.value = '__DIGER__';
                digerOpt.innerText = '+ Diğer (Elle Gir)';
                s.appendChild(digerOpt);
                
                document.getElementById('deney-arastirmaci-diger-container').classList.add('hidden');
                
                if (dataStr) {
                    const data = JSON.parse(decodeURIComponent(dataStr));
                    document.getElementById('deney-modal-title').innerText = "Deneyi Düzenle";
                    document.getElementById('deney-id').value = data.id || '';
                    document.getElementById('deney-ad').value = data.ad || '';
                    document.getElementById('deney-bitis').value = data.planlananBitis || '';
                    const tarihEl = document.getElementById('deney-tarih');
                    if (tarihEl) tarihEl.value = data.tarih || '';
                    deneySorumluSecenekleriniDoldur(data.sorumlu || '');
                    document.getElementById('deney-arastirmacilar').value = adListeTemizle(data.arastirmacilar || []).join(', ');
                    const durumEl = document.getElementById('deney-durum');
                    durumEl.value = data.durum || 'ACTIVE';
                    // Bilinmeyen/eksik enum degerinde select deger tutmaz -> ACTIVE'a dus
                    if (durumEl.value !== (data.durum || 'ACTIVE')) durumEl.value = 'ACTIVE';
                } else {
                    document.getElementById('deney-modal-title').innerText = "Yeni Deney Başlat";
                    
                    if(window.currentProjectData && window.currentProjectData.user_profile) {
                        const up = window.currentProjectData.user_profile;
                        const name = adTemizAd(up.name || "");
                        if (name) {
                            document.getElementById('deney-arastirmacilar').value = name;
                            // Sorumlu da kendisi olsun (üye listesinde değilse seçenek olarak eklenir)
                            deneySorumluSecenekleriniDoldur(name);
                        }
                    }
                }
                
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }
        
        function submitDeney() {
            const ad = document.getElementById('deney-ad').value.trim();
            if (!ad) {
                showModernAlert('Eksik Alan', 'Lütfen deney adını giriniz.', 'warning');
                return;
            }
            
            const arastirmacilarStr = document.getElementById('deney-arastirmacilar').value;
            const arastirmacilar = adListeTemizle(arastirmacilarStr.split(','));
            
            const data = {
                id: document.getElementById('deney-id').value,
                ad: ad,
                planlananBitis: document.getElementById('deney-bitis').value.trim(),
                arastirmacilar: arastirmacilar,
                durum: document.getElementById('deney-durum').value
            };
            
            // Sorumlu: üye listesinden seçilen ad (boşsa alan payload'a girmez, backend merge eder)
            const sorumluEl = document.getElementById('deney-sorumlu');
            const sorumlu = (sorumluEl && sorumluEl.value) ? String(sorumluEl.value).trim() : '';
            if (sorumlu) data.sorumlu = sorumlu;
            
            // Başlangıç tarihi: gg.aa.yyyy (Qt ile aynı biçim); boşsa gönderilmez
            const tarihEl = document.getElementById('deney-tarih');
            const tarih = deneyTarihBicimle(tarihEl ? tarihEl.value : '');
            if (tarih) data.tarih = tarih;
            
            if (pyBackend && pyBackend.save_deney_html) {
                pyBackend.save_deney_html(JSON.stringify(data));
            } else {
                showModernAlert('Bağlantı Hatası', 'Backend bağlantısı kurulamadı.', 'critical');
            }
            
            toggleDeneyModal(false);
        }
        
        function toggleDeneyViewModal(show) {
            const modal = document.getElementById('deney-view-modal');
            if (show) {
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
                if (typeof window.erlenStopAnimation === 'function') {
                    window.erlenStopAnimation();
                }
            }
        }
        
        function switchDeneyTab(tabId) {
            ['genel', 'duzenek', 'prosedur', 'defter', 'planlama', 'sapma', 'analiz'].forEach(t => {
                const tabEl = document.getElementById('deney-tab-' + t);
                if (tabEl) tabEl.classList.add('hidden');
                const btnEl = document.getElementById('tab-btn-' + t);
                if (btnEl) btnEl.className = "w-full text-left px-3 py-2 rounded bg-transparent text-sm font-bold flex items-center gap-2 text-[#b0b8d0] hover:text-[#4fdbc8] border border-transparent hover:border-[#4fdbc8]/30 transition-colors";
            });
            const aktifTab = document.getElementById('deney-tab-' + tabId);
            if (aktifTab) aktifTab.classList.remove('hidden');
            const aktifBtn = document.getElementById('tab-btn-' + tabId);
            if (aktifBtn) aktifBtn.className = "w-full text-left px-3 py-2 rounded text-sm font-bold flex items-center gap-2 bg-[rgba(79,219,200,0.1)] text-[#4fdbc8] border border-[#4fdbc8]/30";
            if (tabId === 'analiz') _initAssayAnalizListeners();
            if (tabId === 'duzenek' && window._aktifDuzenekSekme === 'erlenler') {
                if (typeof window.erlenRenderPanel === 'function') window.erlenRenderPanel();
            } else if (tabId !== 'duzenek') {
                if (typeof window.erlenStopAnimation === 'function') window.erlenStopAnimation();
            }
        }
        
        function switchDuzenekTab(tabId) {
            const sekmeler = ['siseler', 'tupler', 'plateler', 'petriler', 'erlenler'];
            const aktifSekme = sekmeler.indexOf(tabId) !== -1 ? tabId : 'siseler';
            window._aktifDuzenekSekme = aktifSekme;
            sekmeler.forEach(t => {
                const panel = document.getElementById('duz-tab-' + t);
                if (panel) panel.classList.add('hidden');
                const btn = document.getElementById('duz-btn-' + t);
                if (btn) btn.className = "bg-transparent px-4 py-2 text-sm font-bold text-[#6b7394] border-b-2 border-transparent hover:text-[#e2e8f8]";
            });
            const aktifPanel = document.getElementById('duz-tab-' + aktifSekme);
            if (aktifPanel) {
                aktifPanel.classList.remove('hidden');
                aktifPanel.classList.add('flex');
            }
            const aktifBtn = document.getElementById('duz-btn-' + aktifSekme);
            if (aktifBtn) {
                aktifBtn.className = "bg-transparent px-4 py-2 text-sm font-bold text-[#4fdbc8] border-b-2 border-[#4fdbc8]";
            }
            const ekleBtn = document.getElementById('duz-ekle-ac-btn');
            if (ekleBtn) ekleBtn.classList.toggle('hidden', aktifSekme === 'erlenler');
            if (aktifSekme === 'erlenler') {
                toggleDuzenekForm(false);
                if (typeof window.erlenRenderPanel === 'function') {
                    window.erlenRenderPanel();
                }
            } else if (typeof window.erlenStopAnimation === 'function') {
                window.erlenStopAnimation();
            }
        }
        
        // ── Düzenek kartları (web'e gelen veri {id, ad, format} kadar da eksik olabilir) ──
        const DENEY_DUZENEK_ETIKET = {
            siseler: 'Şişeler', tupler: 'Tüpler', plateler: 'Plateler', petriler: 'Petriler', erlenler: 'Erlenler'
        };
        const DENEY_DUZENEK_BOS_ETIKET = {
            siseler: 'şişe', tupler: 'tüp', plateler: 'plate', petriler: 'petri', erlenler: 'erlen'
        };

        function deneyDuzenekSayisiYaz(anahtar, sayi) {
            const n = (typeof sayi === 'number' && sayi > 0) ? sayi : 0;
            const el = document.getElementById('duz-sayi-' + anahtar);
            if (el) el.innerText = '(' + n + ')';
            const btn = document.getElementById('duz-btn-' + anahtar);
            if (btn) btn.setAttribute('aria-label', (DENEY_DUZENEK_ETIKET[anahtar] || anahtar) + ' (' + n + ')');
        }

        function deneyDuzenekSilBtnHtml(tip, kayit, idx) {
            const k = (kayit && typeof kayit === 'object') ? kayit : {};
            const silId = (k.id != null && String(k.id).trim() !== '') ? String(k.id) : '';
            return '<button type="button" data-duz-sil-tip="' + esc(tip) + '" data-duz-sil-id="' + esc(silId) + '" data-duz-sil-idx="' + idx + '" class="p-1 text-[#ff5451]/80 hover:text-[#ff5451] hover:bg-[rgba(255,84,81,0.12)] rounded transition-colors shrink-0" title="Sil" aria-label="Düzeneği sil">'
                + '<span class="material-symbols-outlined text-[16px]">delete</span>'
                + '</button>';
        }

        function deneyKatmanListesi(kayit) {
            if (!kayit || !Array.isArray(kayit.layers)) return [];
            return kayit.layers.filter(l => l && typeof l === 'object');
        }

        function deneyKatmanSatirlari(kayit) {
            const temiz = deneyKatmanListesi(kayit);
            if (!temiz.length) return '';
            const gosterilen = temiz.slice(0, 6);
            const satirlar = gosterilen.map((lay, idx) => {
                const ad = (typeof lay.ad === 'string' && lay.ad)
                    || (typeof lay.name === 'string' && lay.name)
                    || ('Katman ' + (idx + 1));
                const percent = parseFloat(lay.percent);
                const yuzde = Number.isFinite(percent) ? ('%' + (Math.round(percent * 10) / 10)) : '';
                const renk = (typeof lay.color === 'string' && /^#[0-9a-fA-F]{6}$/.test(lay.color))
                    ? lay.color : '#4fdbc8';
                return '<li class="flex items-center gap-1.5 text-[10px] text-[#b0b8d0]">'
                    + '<span class="w-2 h-2 rounded-full shrink-0" style="background:' + renk + '"></span>'
                    + '<span class="truncate" title="' + esc(ad) + '">' + esc(ad) + '</span>'
                    + (yuzde ? '<span class="ml-auto text-[#6b7394] shrink-0">' + yuzde + '</span>' : '')
                    + '</li>';
            }).join('');
            const artan = temiz.length - gosterilen.length;
            return '<ul class="flex flex-col gap-1">' + satirlar
                + (artan > 0
                    ? '<li class="text-[10px] text-[#6b7394]">+' + artan + ' katman daha</li>'
                    : '')
                + '</ul>';
        }

        function deneyDuzenekKarti(kayit, ayar, tip, idx) {
            const k = (kayit && typeof kayit === 'object') ? kayit : {};
            const ad = String(k.ad || k.id || ayar.varsayilanAd);
            const idMetni = (k.id != null && String(k.id) && String(k.id) !== ad) ? String(k.id) : '';
            const katmanSayisi = deneyKatmanListesi(k).length;
            return '<div class="glass-panel p-3 rounded cyber-border border border-[#1e2d4a] w-44 flex flex-col gap-2">'
                + '<div class="flex items-start justify-between gap-2">'
                +   '<span class="material-symbols-outlined text-3xl" style="color:' + ayar.renk + '">' + ayar.ikon + '</span>'
                +   '<div class="flex items-center gap-1 shrink-0">'
                +     (katmanSayisi
                        ? '<span class="text-[10px] font-bold px-1.5 py-0.5 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] whitespace-nowrap">' + katmanSayisi + ' katman</span>'
                        : '')
                +     deneyDuzenekSilBtnHtml(tip, k, idx)
                +   '</div>'
                + '</div>'
                + '<div class="min-w-0">'
                +   '<div class="text-xs font-bold text-[#e2e8f8] truncate" title="' + esc(ad) + '">' + esc(ad) + '</div>'
                +   (idMetni ? '<div class="text-[10px] text-[#6b7394] truncate" title="' + esc(idMetni) + '">ID: ' + esc(idMetni) + '</div>' : '')
                + '</div>'
                + deneyKatmanSatirlari(k)
                + '</div>';
        }

        function deneyWellsBilgi(wells) {
            if (!wells || typeof wells !== 'object' || Array.isArray(wells)) return null;
            const anahtarlar = Object.keys(wells);
            if (!anahtarlar.length) return null;
            let dolu = 0;
            anahtarlar.forEach(k => {
                const v = wells[k];
                if (v && typeof v === 'object') {
                    if (parseFloat(v.filled) > 0) dolu += 1;
                } else if (typeof v === 'number' && v > 0) {
                    dolu += 1;
                } else if (v === true) {
                    dolu += 1;
                }
            });
            return { toplam: anahtarlar.length, dolu: dolu };
        }

        function deneyPlateKarti(p, idx) {
            const k = (p && typeof p === 'object') ? p : {};
            const ad = String(k.ad || k.id || 'Plate');
            const idMetni = (k.id != null && String(k.id) && String(k.id) !== ad) ? String(k.id) : '';
            const format = parseFloat(k.format);
            const formatVar = Number.isFinite(format) && format > 0;
            const wells = deneyWellsBilgi(k.wells);
            return '<div class="glass-panel p-3 rounded cyber-border border border-[#1e2d4a] w-44 flex flex-col gap-2">'
                + '<div class="flex items-start justify-between gap-2">'
                +   '<span class="material-symbols-outlined text-3xl text-[#c084fc]">grid_on</span>'
                +   '<div class="flex items-center gap-1 shrink-0">'
                +     (formatVar
                        ? '<span class="text-[10px] font-bold px-1.5 py-0.5 rounded bg-[rgba(192,132,252,0.12)] border border-[#c084fc]/40 text-[#c084fc] whitespace-nowrap">' + format + '-well</span>'
                        : '')
                +     deneyDuzenekSilBtnHtml('plateler', k, idx)
                +   '</div>'
                + '</div>'
                + '<div class="min-w-0">'
                +   '<div class="text-xs font-bold text-[#e2e8f8] truncate" title="' + esc(ad) + '">' + esc(ad) + '</div>'
                +   (idMetni ? '<div class="text-[10px] text-[#6b7394] truncate" title="' + esc(idMetni) + '">ID: ' + esc(idMetni) + '</div>' : '')
                + '</div>'
                + (wells ? '<div class="text-[10px] text-[#b0b8d0]">' + wells.dolu + ' / ' + wells.toplam + ' well dolu</div>' : '')
                + '</div>';
        }

        function deneyPetriKarti(p, idx) {
            const k = (p && typeof p === 'object') ? p : {};
            const ad = String(k.ad || k.name || k.id || 'Petri');
            const idMetni = (k.id != null && String(k.id) && String(k.id) !== ad) ? String(k.id) : '';
            const durum = String(k.durum || k.status || '').trim();
            const medya = String(k.medya || k.medium || '').trim();
            const koloniRaw = (k.koloni_sayisi !== undefined && k.koloni_sayisi !== null && String(k.koloni_sayisi).trim() !== '')
                ? k.koloni_sayisi
                : ((k.koloni !== undefined && k.koloni !== null && String(k.koloni).trim() !== '')
                    ? k.koloni
                    : ((k.colony_count !== undefined && k.colony_count !== null && String(k.colony_count).trim() !== '')
                        ? k.colony_count : ''));
            const notMetni = String(k.not || k.note || '').trim();
            return '<div class="glass-panel p-3 rounded cyber-border border border-[#1e2d4a] w-44 flex flex-col gap-2">'
                + '<div class="flex items-start justify-between gap-2">'
                +   '<span class="material-symbols-outlined text-3xl text-[#34d399]">trip_origin</span>'
                +   '<div class="flex items-center gap-1 shrink-0">'
                +     (durum
                        ? '<span class="text-[10px] font-bold px-1.5 py-0.5 rounded bg-[rgba(52,211,153,0.12)] border border-[#34d399]/40 text-[#34d399] max-w-[90px] truncate" title="' + esc(durum) + '">' + esc(durum) + '</span>'
                        : '')
                +     deneyDuzenekSilBtnHtml('petriler', k, idx)
                +   '</div>'
                + '</div>'
                + '<div class="min-w-0">'
                +   '<div class="text-xs font-bold text-[#e2e8f8] truncate" title="' + esc(ad) + '">' + esc(ad) + '</div>'
                +   (idMetni ? '<div class="text-[10px] text-[#6b7394] truncate" title="' + esc(idMetni) + '">ID: ' + esc(idMetni) + '</div>' : '')
                + '</div>'
                + (medya ? '<div class="text-[10px] text-[#b0b8d0] truncate" title="' + esc(medya) + '">Medya: ' + esc(medya) + '</div>' : '')
                + (koloniRaw !== '' ? '<div class="text-[10px] text-[#b0b8d0]">Koloni: ' + esc(String(koloniRaw)) + '</div>' : '')
                + (notMetni ? '<div class="text-[10px] text-[#6b7394] truncate" title="' + esc(notMetni) + '">' + esc(notMetni) + '</div>' : '')
                + '</div>';
        }

        function deneyDuzenekBolumRender(tip, liste, kartFn) {
            deneyDuzenekSayisiYaz(tip, liste.length);
            const div = document.getElementById('duz-tab-' + tip);
            if (!div) return;
            if (!liste.length) {
                div.innerHTML = '<div class="text-[#6b7394] text-sm">Bu deneyde ' + esc(DENEY_DUZENEK_BOS_ETIKET[tip] || tip) + ' bulunmuyor.</div>';
                return;
            }
            div.innerHTML = liste.map((item, idx) => kartFn(item, idx)).join('');
            div.querySelectorAll('button[data-duz-sil-tip]').forEach(btn => {
                btn.addEventListener('click', () => {
                    const silTip = btn.getAttribute('data-duz-sil-tip') || tip;
                    const silId = btn.getAttribute('data-duz-sil-id') || '';
                    const silIdx = btn.getAttribute('data-duz-sil-idx') || '';
                    deleteDuzenekFromDetail(silTip, silId, silIdx);
                });
            });
        }

        function onDuzenekFormTipChange() {
            const tipEl = document.getElementById('duz-form-tip');
            const plateAlan = document.getElementById('duz-form-plate-alan');
            const petriAlan = document.getElementById('duz-form-petri-alan');
            const tip = tipEl ? tipEl.value : 'siseler';
            if (plateAlan) plateAlan.classList.toggle('hidden', tip !== 'plateler');
            if (petriAlan) petriAlan.classList.toggle('hidden', tip !== 'petriler');
        }

        function toggleDuzenekForm(show) {
            const form = document.getElementById('duz-ekle-form');
            if (!form) return;
            if (show) {
                form.classList.remove('hidden');
                onDuzenekFormTipChange();
                const adEl = document.getElementById('duz-form-ad');
                if (adEl) adEl.focus();
            } else {
                form.classList.add('hidden');
                const adEl = document.getElementById('duz-form-ad');
                if (adEl) adEl.value = '';
                const medyaEl = document.getElementById('duz-form-medya');
                if (medyaEl) medyaEl.value = '';
                const durumEl = document.getElementById('duz-form-durum');
                if (durumEl) durumEl.value = '';
            }
        }

        function saveDuzenekFromDetail() {
            const encEl = document.getElementById('view-deney-encoded');
            if (!encEl || !encEl.value) return;
            const tipEl = document.getElementById('duz-form-tip');
            const adEl = document.getElementById('duz-form-ad');
            const formatEl = document.getElementById('duz-form-format');
            const medyaEl = document.getElementById('duz-form-medya');
            const durumEl = document.getElementById('duz-form-durum');

            const gecerliTipler = ['siseler', 'tupler', 'plateler', 'petriler'];
            const tip = tipEl && gecerliTipler.indexOf(tipEl.value) !== -1 ? tipEl.value : 'siseler';
            const ad = adEl ? String(adEl.value || '').trim() : '';
            if (!ad) {
                if (adEl) adEl.focus();
                return;
            }

            let data;
            try {
                data = JSON.parse(decodeURIComponent(encEl.value));
            } catch (e) {
                return;
            }
            if (!data.duzenekler || typeof data.duzenekler !== 'object') {
                data.duzenekler = {};
            }
            gecerliTipler.forEach(t => {
                if (!Array.isArray(data.duzenekler[t])) data.duzenekler[t] = [];
            });

            const yeni = {
                id: tip.slice(0, 4) + '_' + Date.now() + '_' + Math.floor(Math.random() * 1000),
                ad: ad
            };
            if (tip === 'plateler') {
                const fmt = formatEl ? Number(formatEl.value) : 96;
                yeni.format = Number.isFinite(fmt) && fmt > 0 ? fmt : 96;
            } else if (tip === 'petriler') {
                const medya = medyaEl ? String(medyaEl.value || '').trim() : '';
                const durum = durumEl ? String(durumEl.value || '').trim() : '';
                if (medya) yeni.medya = medya;
                if (durum) yeni.durum = durum;
            }

            data.duzenekler[tip].push(yeni);
            const newEncoded = encodeURIComponent(JSON.stringify(data));
            encEl.value = newEncoded;
            if (window.pyBackend && window.pyBackend.save_deney_html) {
                window.pyBackend.save_deney_html(JSON.stringify(data));
            }
            viewDeney(newEncoded);
            toggleDuzenekForm(false);
            switchDuzenekTab(tip);
        }

        function deleteDuzenekFromDetail(tip, silId, silIdx) {
            const gecerliTipler = ['siseler', 'tupler', 'plateler', 'petriler'];
            if (gecerliTipler.indexOf(tip) === -1) return;
            const encEl = document.getElementById('view-deney-encoded');
            if (!encEl || !encEl.value) return;

            let data;
            try {
                data = JSON.parse(decodeURIComponent(encEl.value));
            } catch (e) {
                return;
            }
            if (!data.duzenekler || typeof data.duzenekler !== 'object') return;
            const liste = Array.isArray(data.duzenekler[tip]) ? data.duzenekler[tip] : [];
            if (!liste.length) return;

            let removed = false;
            if (silId !== undefined && silId !== null && String(silId).trim() !== '') {
                const targetId = String(silId);
                const idxById = liste.findIndex(item => item && item.id != null && String(item.id) === targetId);
                if (idxById !== -1) {
                    liste.splice(idxById, 1);
                    removed = true;
                }
            }
            if (!removed && silIdx !== undefined && silIdx !== null && String(silIdx).trim() !== '') {
                const idxNum = Number(silIdx);
                if (Number.isInteger(idxNum) && idxNum >= 0 && idxNum < liste.length) {
                    liste.splice(idxNum, 1);
                    removed = true;
                }
            }
            if (!removed) return;

            data.duzenekler[tip] = liste;
            const newEncoded = encodeURIComponent(JSON.stringify(data));
            encEl.value = newEncoded;
            if (window.pyBackend && window.pyBackend.save_deney_html) {
                window.pyBackend.save_deney_html(JSON.stringify(data));
            }
            viewDeney(newEncoded);
            switchDuzenekTab(tip);
        }
        
        function viewDeney(encodedData) {
            const data = JSON.parse(decodeURIComponent(encodedData));
            document.getElementById('view-deney-encoded').value = encodedData;
            
            document.getElementById('view-deney-ad').innerText = data.ad || "Deney Detayı";
            document.getElementById('view-deney-bitis').innerText = data.planlananBitis || "-";
            const vdSorumlu = document.getElementById('view-deney-sorumlu');
            if (vdSorumlu) vdSorumlu.innerText = (data.sorumlu && String(data.sorumlu).trim()) || "-";
            const vdTarih = document.getElementById('view-deney-tarih');
            if (vdTarih) vdTarih.innerText = (data.tarih && String(data.tarih).trim()) || "-";
            const vdDurum = deneyDurumBilgi(data.durum);
            document.getElementById('view-deney-durum').innerText = vdDurum.text;
            document.getElementById('view-deney-durum').className = "text-sm font-bold";
            document.getElementById('view-deney-durum').style.color = vdDurum.renk;
            document.getElementById('view-deney-arastirmacilar').innerText = adListeTemizle(data.arastirmacilar || []).join(', ') || "-";
            
            const editBtn = document.getElementById('view-deney-edit-btn');
            editBtn.onclick = () => {
                toggleDeneyViewModal(false);
                toggleDeneyModal(true, encodedData);
            };
            
            // Bağlı Örnekler
            const ornekTbody = document.getElementById('view-deney-bagli-ornekler');
            ornekTbody.innerHTML = '';
            if (data.bagli_ornekler && data.bagli_ornekler.length > 0) {
                const ornekSatirlar = [];
                data.bagli_ornekler.forEach((ad, idx) => {
                    ornekSatirlar.push(`
                        <tr class="border-b border-[#1e2d4a]">
                            <td class="px-4 py-2 font-medium text-[#e2e8f8]">${escapeHtml(ad)}</td>
                            <td class="px-4 py-2 text-right">
                                <button data-unbagla="${idx}" class="p-1 text-[#ff5451] hover:bg-[rgba(255,84,81,0.1)] rounded transition-colors" title="Bağlantıyı Kaldır">
                                    <span class="material-symbols-outlined text-[18px]">link_off</span>
                                </button>
                            </td>
                        </tr>
                    `);
                });
                ornekTbody.innerHTML = ornekSatirlar.join('');
                ornekTbody.querySelectorAll('button[data-unbagla]').forEach(btn => {
                    const ornekAd = data.bagli_ornekler[Number(btn.getAttribute('data-unbagla'))];
                    if (ornekAd === undefined) return;
                    btn.addEventListener('click', () => unbaglaOrnek(ornekAd));
                });
            } else {
                ornekTbody.innerHTML = `<tr><td colspan="2" class="px-4 py-4 text-center text-[#6b7394]">Henüz örnek bağlanmamış.</td></tr>`;
            }
            
            // Düzenekler: gelen veri yalnız {id, ad, format} ise kart sade kalır;
            // layers/wells varsa zenginleştirilir, olmayan satır hiç basılmaz.
            const d = (data.duzenekler && typeof data.duzenekler === 'object') ? data.duzenekler : {};
            const siseler = Array.isArray(d.siseler) ? d.siseler : [];
            const tupler = Array.isArray(d.tupler) ? d.tupler : [];
            const plateler = Array.isArray(d.plateler) ? d.plateler : [];
            const petriler = Array.isArray(d.petriler) ? d.petriler : [];
            const erlenler = Array.isArray(d.erlenler) ? d.erlenler : [];

            deneyDuzenekBolumRender('siseler', siseler, (s, idx) => deneyDuzenekKarti(s, {
                ikon: 'science', renk: '#60a5fa', varsayilanAd: 'Şişe'
            }, 'siseler', idx));
            deneyDuzenekBolumRender('tupler', tupler, (t, idx) => deneyDuzenekKarti(t, {
                ikon: 'vaccines', renk: '#facc15', varsayilanAd: 'Tüp'
            }, 'tupler', idx));
            deneyDuzenekBolumRender('plateler', plateler, (p, idx) => deneyPlateKarti(p, idx));
            deneyDuzenekBolumRender('petriler', petriler, (p, idx) => deneyPetriKarti(p, idx));
            deneyDuzenekSayisiYaz('erlenler', erlenler.length);
            if (typeof window.erlenSetContext === 'function') {
                window.erlenSetContext(data, erlenler);
            }
            
            // Prosedürler
            const prosedurTab = document.getElementById('deney-tab-prosedur');
            prosedurTab.innerHTML = '';
            
            const prosHeader = document.createElement('div');
            prosHeader.className = "flex justify-between items-center mb-4";
            prosHeader.innerHTML = `
                <h3 class="text-sm text-[#4fdbc8] font-bold uppercase">Bağlı Prosedürler</h3>
                <button data-yeni-prosedur="1" class="px-3 py-1 bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] rounded hover:bg-[#4fdbc8] hover:text-[#0a2a26] transition-colors text-xs font-bold flex items-center gap-1">
                    + Yeni Prosedür Ekle
                </button>
            `;
            const yeniProsBtn = prosHeader.querySelector('button[data-yeni-prosedur]');
            if (yeniProsBtn) yeniProsBtn.addEventListener('click', () => {
                toggleDeneyViewModal(false);
                toggleProsedurModal(true, data.id);
            });
            prosedurTab.appendChild(prosHeader);
            
            const prosListContainer = document.createElement('div');
            prosListContainer.className = "space-y-3";
            
            if (window.currentProjectData && window.currentProjectData.active_project && window.currentProjectData.active_project.prosedurler) {
                const linkedProsedurler = window.currentProjectData.active_project.prosedurler.filter(p => {
                    if (!p) return false;
                    const pid = String(p.id || '');
                    const pad = String(p.ad || '');
                    const expId = String(p.bagli_deney_id || p.experiment_id || p.experimentId || '');
                    const matchesExpId = expId && expId === String(data.id || '');
                    const inProcIds = Array.isArray(data.procedure_ids) && (data.procedure_ids.includes(pid) || data.procedure_ids.includes(pad));
                    const inProcedureIds = Array.isArray(data.procedureIds) && (data.procedureIds.includes(pid) || data.procedureIds.includes(pad));
                    return matchesExpId || inProcIds || inProcedureIds;
                });
                const inlineProcs = (Array.isArray(data.prosedur_listesi) ? data.prosedur_listesi : [])
                    .concat(Array.isArray(data.procedures) ? data.procedures : []);
                inlineProcs.forEach(ip => {
                    if (ip && !linkedProsedurler.some(lp => (lp.id && lp.id === ip.id) || (lp.ad && lp.ad === ip.ad))) {
                        linkedProsedurler.push(ip);
                    }
                });
                if (linkedProsedurler.length > 0) {
                    const prosKartlar = [];
                    linkedProsedurler.forEach((p, idx) => {
                        const stepCount = (p.protocol_steps && p.protocol_steps.length) || (Array.isArray(p.adimlar) ? p.adimlar.length : 0);
                        prosKartlar.push(`
                            <div class="glass-panel p-3 rounded cyber-border cursor-pointer hover:border-[#4fdbc8] transition-colors" data-prosedur="${idx}">
                                <div class="flex justify-between items-center">
                                    <div class="flex items-center gap-2">
                                        <span class="material-symbols-outlined text-[#4fdbc8] text-[18px]">biotech</span>
                                        <span class="font-bold text-[#e2e8f8]">${escapeHtml(p.ad || p.name || 'İsimsiz Prosedür')}</span>
                                        ${stepCount > 0 ? `<span class="text-[10px] px-1.5 py-0.5 rounded bg-[rgba(79,219,200,0.15)] text-[#4fdbc8] font-semibold">${stepCount} Adım</span>` : ''}
                                    </div>
                                    <div class="flex items-center gap-2">
                                        <button class="px-2 py-0.5 text-xs bg-[rgba(79,219,200,0.15)] text-[#4fdbc8] hover:bg-[#4fdbc8] hover:text-[#080e1e] rounded font-bold transition-colors btn-deney-pros-run" data-run-idx="${idx}" title="Yürütmeyi Başlat">
                                            🚀 Yürüt
                                        </button>
                                        <span class="text-xs text-[#6b7394]">${escapeHtml(p.son_guncelleme) || '-'}</span>
                                    </div>
                                </div>
                            </div>
                        `);
                    });
                    prosListContainer.innerHTML = prosKartlar.join('');
                    prosListContainer.querySelectorAll('[data-prosedur]').forEach(el => {
                        const idx = Number(el.getAttribute('data-prosedur'));
                        const p = linkedProsedurler[idx];
                        if (!p) return;
                        const runBtn = el.querySelector('.btn-deney-pros-run');
                        if (runBtn) {
                            runBtn.addEventListener('click', (ev) => {
                                ev.stopPropagation();
                                toggleDeneyViewModal(false);
                                if (typeof baslatProsedurYurutucu === 'function') {
                                    baslatProsedurYurutucu(p);
                                } else {
                                    viewProsedur(encodeURIComponent(JSON.stringify(p)));
                                    toggleProsedurViewModal(true);
                                }
                            });
                        }
                        el.addEventListener('click', () => {
                            toggleDeneyViewModal(false);
                            viewProsedur(encodeURIComponent(JSON.stringify(p)));
                            toggleProsedurViewModal(true);
                        });
                    });
                } else {
                    prosListContainer.innerHTML = '<div class="text-sm text-[#6b7394] italic p-4 text-center">Bu deneye eklenmiş prosedür bulunmuyor.</div>';
                }
            } else {
                prosListContainer.innerHTML = '<div class="text-sm text-[#6b7394] italic p-4 text-center">Bu deneye eklenmiş prosedür bulunmuyor.</div>';
            }
            prosedurTab.appendChild(prosListContainer);
            
            // Deney Defteri
            const defterList = document.getElementById('view-deney-defter-list');
            defterList.innerHTML = '';
            
            if (window.currentProjectData && window.currentProjectData.active_project && window.currentProjectData.active_project.lab_defteri) {
                const linkedNotes = window.currentProjectData.active_project.lab_defteri.filter(n => {
                    return n.ekler && n.ekler.some(e => e.type === 'deney' && e.id === data.id);
                });
                
                if (linkedNotes.length > 0) {
                    const toEpoch = typeof window.ldTarihEpoch === 'function'
                        ? window.ldTarihEpoch
                        : (s) => { const t = Date.parse(s || ''); return Number.isNaN(t) ? 0 : t; };
                    linkedNotes.sort((a, b) => toEpoch(b.tarih || b.timestamp) - toEpoch(a.tarih || a.timestamp));
                    linkedNotes.forEach(n => {
                        const tr = document.createElement('tr');
                        tr.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] transition-colors cursor-pointer";
                        const preview = n.icerik ? n.icerik.substring(0, 60) + (n.icerik.length > 60 ? '...' : '') : '-';
                        const nData = encodeURIComponent(JSON.stringify(n));
                        
                        tr.onclick = (e) => {
                            if(e.target.tagName !== 'BUTTON' && e.target.parentElement.tagName !== 'BUTTON' && e.target.tagName !== 'SPAN') {
                                toggleDeneyViewModal(false);
                                toggleLabDefteriViewModal(true, nData);
                            }
                        };
                        
                        tr.innerHTML = `
                            <td class="px-4 py-2 font-medium text-[#e2e8f8] whitespace-nowrap">${esc(n.tarih) || '-'}</td>
                            <td class="px-4 py-2 text-[#b0b8d0]">${esc(n.kimler) || '-'}</td>
                            <td class="px-4 py-2 text-[#b0b8d0] max-w-xs truncate">${esc(preview)}</td>
                            <td class="px-4 py-2 text-right">
                                <button data-del-not="1" class="text-[#ff5451] hover:text-[#d83c39] px-2 py-1 rounded hover:bg-[rgba(255,84,81,0.1)] transition-colors" title="Sil">
                                    <span class="material-symbols-outlined text-sm">delete</span>
                                </button>
                            </td>
                        `;
                        defterList.appendChild(tr);
                        const notSilBtn = tr.querySelector('button[data-del-not]');
                        if (notSilBtn) notSilBtn.addEventListener('click', ev => {
                            ev.stopPropagation();
                            if (typeof window.ldNotSilOnayla === 'function') {
                                window.ldNotSilOnayla(n);
                            } else if (window.pyBackend && window.pyBackend.delete_lab_defteri_html) {
                                window.pyBackend.delete_lab_defteri_html(String((n && (n.id || n.tarih)) || ''));
                            }
                        });
                    });
                } else {
                    defterList.innerHTML = `<tr><td colspan="4" class="text-sm text-[#6b7394] italic p-4 text-center">Bu deneye bağlanmış not bulunmuyor.</td></tr>`;
                }
            } else {
                defterList.innerHTML = `<tr><td colspan="4" class="text-sm text-[#6b7394] italic p-4 text-center">Bu deneye bağlanmış not bulunmuyor.</td></tr>`;
            }
            
            // Planlama sekmesi: deneye bağlı görevler + haftalık özet
            deneyPlanlamaDoldur(data);

            // Protokol sapmaları sekmesi
            deneySapmaDoldur(data);

            switchDeneyTab('genel');
            switchDuzenekTab('siseler');
            toggleDeneyViewModal(true);
        }

        // ── Planlama sekmesi (haftalık planlayıcı + erteleme onay akışı) ──

        window._aktifDeney = null;

        function deneyPlanlamaYenile() {
            if (window._aktifDeney) deneyPlanlamaDoldur(window._aktifDeney);
        }

        function deneyPlanlamaGorevleri(deneyId) {
            if (!window.currentProjectData || !window.currentProjectData.active_project) return [];
            const todoList = window.currentProjectData.active_project.todo_list || [];
            const filtrelenen = todoList.filter(t => t && String(t.experiment_id || '') === String(deneyId || ''));
            return typeof plannerGorevSirala === 'function' ? plannerGorevSirala(filtrelenen) : filtrelenen;
        }

        function deneyPlanlamaUyeSecenegiDoldur() {
            const s = document.getElementById('plan-uye');
            if (!s) return;
            s.innerHTML = '';
            const benOpt = document.createElement('option');
            benOpt.value = 'Ben';
            benOpt.innerText = 'Ben';
            s.appendChild(benOpt);
            deneyUyeListesi().forEach(u => {
                if (adNorm(u.ad) === 'ben') return;
                const opt = document.createElement('option');
                opt.value = u.ad;
                opt.innerText = u.ad;
                const ipucu = [u.unvan, u.email].filter(Boolean).join(' · ');
                if (ipucu) opt.title = ipucu;
                s.appendChild(opt);
            });
        }

        function deneyPlanlamaGorevKartiHTML(t, deney) {
            const atanmis = plannerAtanmisMi(t, aktifKullaniciAdi());
            const bekleyenTalep = t.task_status === 'POSTPONE_PENDING' && t.postpone_request && t.postpone_request.status === 'PENDING';
            const onayYetkisi = bekleyenTalep && plannerOnaylayabilirMi(t, deney, aktifKullaniciAdi());
            const assignedRaw = Array.isArray(t.assigned_to) ? t.assigned_to : [];
            const atananlar = yapNormalizeListe(assignedRaw).join(', ') || '-';
            const tarih = String(t.plan_date || t.due_date || '').substring(0, 10) || '-';

            let html = '<div class="glass-panel p-3 rounded cyber-border border border-[#1e2d4a] flex flex-col gap-2">'
                + '<div class="flex items-start justify-between gap-2 flex-wrap">'
                +   '<div class="min-w-0 flex-1">'
                +     '<div class="text-sm font-bold text-[#e2e8f8] truncate" title="' + esc(t.task || '') + '">' + esc(t.task || '-') + '</div>'
                +     '<div class="text-xs text-[#6b7394] mt-0.5">'
                +       '<span class="material-symbols-outlined text-[12px] align-middle">person</span> ' + esc(atananlar)
                +       ' · <span class="material-symbols-outlined text-[12px] align-middle">event</span> ' + esc(tarih)
                +     '</div>'
                +   '</div>'
                +   '<div class="flex items-center gap-2 shrink-0">'
                +     plannerDurumRozetiHTML(t)
                +     (atanmis && !t.completed
                    ? '<button type="button" data-durum-done="' + esc(t.id) + '" class="px-2 py-1 text-[10px] font-bold rounded bg-[rgba(16,185,129,0.15)] border border-[#10b981]/40 text-[#10b981] hover:bg-[#10b981] hover:text-[#0a2a26] transition-colors" title="Tamamlandı olarak işaretle">✓ Tamam</button>'
                    : '')
                +     (atanmis && !t.completed
                    ? '<button type="button" data-durum-cancel="' + esc(t.id) + '" class="px-2 py-1 text-[10px] font-bold rounded bg-[rgba(255,84,81,0.12)] border border-[#ff5451]/40 text-[#ff5451] hover:bg-[#ff5451] hover:text-white transition-colors" title="İptal Et">✕ İptal</button>'
                    : '')
                +   '</div>'
                + '</div>';

            if (bekleyenTalep) {
                const req = t.postpone_request;
                html += '<div class="bg-[#0c1228] border border-[#facc15]/30 rounded px-3 py-2 flex items-center justify-between gap-3 flex-wrap">'
                    + '<div class="text-xs text-[#e2e8f8] min-w-0">'
                    +   '<span class="material-symbols-outlined text-[#facc15] text-sm align-middle">schedule</span> '
                    +   '<strong>' + esc(req.requested_by || '-') + '</strong>: '
                    +   esc(String(req.previous_date || '-').substring(0, 10)) + ' → <strong class="text-[#facc15]">' + esc(String(req.requested_date || '-').substring(0, 10)) + '</strong> '
                    +   'erteleme talebi: <em class="text-[#b0b8d0]">"' + esc(req.reason || '-') + '"</em>'
                    + '</div>'
                    + (onayYetkisi
                        ? '<div class="flex items-center gap-2 shrink-0">'
                          + '<button type="button" data-talep-onay="' + esc(t.id) + '" class="px-2 py-1 text-[10px] font-bold rounded bg-[rgba(16,185,129,0.15)] border border-[#10b981]/40 text-[#10b981] hover:bg-[#10b981] hover:text-[#0a2a26] transition-colors">Onayla</button>'
                          + '<button type="button" data-talep-red="' + esc(t.id) + '" class="px-2 py-1 text-[10px] font-bold rounded bg-[rgba(255,84,81,0.12)] border border-[#ff5451]/40 text-[#ff5451] hover:bg-[#ff5451] hover:text-white transition-colors">Reddet</button>'
                          + '</div>'
                        : '<span class="text-[10px] text-[#6b7394] italic shrink-0">Onay yetkiniz yok</span>')
                    + '</div>';
            } else if (atanmis && !t.completed) {
                html += '<div class="flex items-center gap-2">'
                    + '<button type="button" data-ertele-talep="' + esc(t.id) + '" class="inline-flex items-center gap-1 px-2 py-1 text-[10px] font-bold rounded bg-[rgba(250,204,21,0.1)] border border-[#facc15]/40 text-[#facc15] hover:bg-[#facc15] hover:text-[#0a2a26] transition-colors">'
                    +   '<span class="material-symbols-outlined text-[12px]">schedule</span> Ertele'
                    + '</button>'
                    + '</div>';
            }

            html += '</div>';
            return html;
        }

        function deneyPlanlamaDoldur(deney) {
            if (!deney) return;
            window._aktifDeney = deney;

            deneyPlanlamaUyeSecenegiDoldur();
            const tarihEl = document.getElementById('plan-tarih');
            if (tarihEl && !tarihEl.value) {
                const bugun = new Date();
                const p = n => String(n).padStart(2, '0');
                tarihEl.value = bugun.getFullYear() + '-' + p(bugun.getMonth() + 1) + '-' + p(bugun.getDate());
            }

            // 1) Bu deneye bağlı görevler
            const gorevler = deneyPlanlamaGorevleri(deney.id);
            const sayacEl = document.getElementById('deney-planlama-sayac');
            if (sayacEl) sayacEl.innerText = gorevler.length + ' görev';
            const kutu = document.getElementById('deney-planlama-gorevler');
            if (kutu) {
                if (gorevler.length === 0) {
                    kutu.innerHTML = '<div class="text-sm text-[#6b7394] italic p-4 text-center glass-panel rounded cyber-border border border-[#1e2d4a]">Bu deneye bağlı görev yok. Aşağıdaki form ile görev atayabilirsiniz.</div>';
                } else {
                    kutu.innerHTML = gorevler.map(t => deneyPlanlamaGorevKartiHTML(t, deney)).join('');
                    kutu.querySelectorAll('button[data-talep-onay]').forEach(btn => {
                        btn.addEventListener('click', () => yapErtelemeKarari(btn.getAttribute('data-talep-onay'), true));
                    });
                    kutu.querySelectorAll('button[data-talep-red]').forEach(btn => {
                        btn.addEventListener('click', () => yapErtelemeKarari(btn.getAttribute('data-talep-red'), false));
                    });
                    kutu.querySelectorAll('button[data-durum-done]').forEach(btn => {
                        btn.addEventListener('click', () => {
                            toggleYapilacakStatus(btn.getAttribute('data-durum-done'), false);
                            setTimeout(deneyPlanlamaYenile, 150);
                        });
                    });
                    kutu.querySelectorAll('button[data-durum-cancel]').forEach(btn => {
                        btn.addEventListener('click', () => {
                            yapGorevIptalEt(btn.getAttribute('data-durum-cancel'));
                            setTimeout(deneyPlanlamaYenile, 150);
                        });
                    });
                    kutu.querySelectorAll('button[data-ertele-talep]').forEach(btn => {
                        btn.addEventListener('click', () => {
                            const id = btn.getAttribute('data-ertele-talep');
                            editYapilacak(id);
                            yapErtelemeBlokAc(true);
                        });
                    });
                }
            }

            // 2) Haftalık özet: bu hafta (Pzt-Paz) plan_date olan TÜM proje görevleri
            const haftaKutu = document.getElementById('deney-planlama-hafta');
            const aralikEl = document.getElementById('deney-planlama-hafta-aralik');
            if (!haftaKutu) return;
            const gunler = plannerHaftaGunleri();
            if (aralikEl) aralikEl.innerText = gunler[0].iso + ' – ' + gunler[6].iso;

            const todoList = (window.currentProjectData && window.currentProjectData.active_project && window.currentProjectData.active_project.todo_list) || [];
            const haftalik = {};
            gunler.forEach(g => { haftalik[g.iso] = []; });
            todoList.forEach(t => {
                const iso = plannerEtkinTarih(t);
                if (iso && haftalik[iso]) haftalik[iso].push(t);
            });

            haftaKutu.innerHTML = gunler.map(g => {
                const liste = haftalik[g.iso] || [];
                const satirlar = liste.length
                    ? liste.map(t => {
                        const d = t.experiment_id ? plannerDeneyBul(t.experiment_id) : null;
                        return '<div class="flex items-center gap-2 text-xs min-w-0">'
                            + plannerDurumRozetiHTML(t)
                            + '<span class="' + (t.completed ? 'text-[#6b7394] line-through' : 'text-[#e2e8f8]') + ' truncate" title="' + esc(t.task || '') + '">' + esc(t.task || '-') + '</span>'
                            + (d ? '<span class="text-[10px] text-[#4fdbc8] shrink-0 truncate max-w-[100px]" title="' + esc(d.ad || '') + '">[' + esc(d.ad || '') + ']</span>' : '')
                            + '</div>';
                    }).join('')
                    : '<span class="text-xs text-[#6b7394] italic">—</span>';
                const bg = g.haftaSonu ? 'bg-[#0c1228]/40' : 'bg-[#111a30]/30';
                return '<div class="flex items-start gap-3 px-3 py-2 rounded border border-[#1e2d4a] ' + bg + '">'
                    + '<span class="text-[10px] font-bold text-[#4fdbc8] w-10 shrink-0 pt-0.5">' + g.etiket + '</span>'
                    + '<span class="text-[10px] text-[#6b7394] w-16 shrink-0 pt-0.5">' + g.iso.substring(8, 10) + '.' + g.iso.substring(5, 7) + '</span>'
                    + '<div class="flex flex-col gap-1 min-w-0 flex-1">' + satirlar + '</div>'
                    + '<span class="text-[10px] text-[#6b7394] shrink-0 pt-0.5">' + liste.length + '</span>'
                    + '</div>';
            }).join('');
        }

        function planGorevAta() {
            const deney = window._aktifDeney;
            if (!deney) {
                showModernAlert('Deney Yok', 'Önce bir deney seçin.', 'warning');
                return;
            }
            const taskEl = document.getElementById('plan-task');
            const task = taskEl ? taskEl.value.trim() : '';
            if (!task) {
                showModernAlert('Eksik Alan', 'Lütfen görev metni girin.', 'warning');
                return;
            }
            const uyeEl = document.getElementById('plan-uye');
            let uye = uyeEl ? uyeEl.value : '';
            if (uye === 'Ben') uye = aktifKullaniciAdi();
            const assigned = uye ? yapNormalizeListe([uye]) : [];
            const tarihEl = document.getElementById('plan-tarih');
            const tarih = tarihEl ? tarihEl.value : '';

            const data = {
                id: "",
                task: task,
                desc: "",
                due_date: tarih ? (tarih + " 09:00") : "",
                assigned_to: assigned,
                reminders: [],
                // Planlayıcı alanları — her zaman payload'a eklenir (backend slot merge edince yazılır)
                plan_date: tarih || "",
                experiment_id: deney.id,
                task_status: 'PLANNED',
                created_by: aktifKullaniciAdi(),
                cancelled_by: null,
                postpone_request: null
            };
            if (window.pyBackend && window.pyBackend.save_yapilacak_html) {
                window.pyBackend.save_yapilacak_html(JSON.stringify(data));
                if (taskEl) taskEl.value = '';
                showModernAlert('Görev Atandı', 'Görev "' + escapeHtml(deney.ad || 'deney') + '" denyesine bağlandı ve planlandı.', 'info');
                setTimeout(deneyPlanlamaYenile, 150);
            } else {
                showModernAlert('Bağlantı Hatası', 'Backend bağlantısı kurulamadı.', 'critical');
            }
        }
        
        function addLabDefteriFromDeney() {
            const enc = document.getElementById('view-deney-encoded').value;
            if(!enc) return;
            const data = JSON.parse(decodeURIComponent(enc));
            
            toggleDeneyViewModal(false);
            toggleLabDefteriModal(true);
            
            setTimeout(() => {
                const exists = window.currentLDEkler.find(e => e.type === 'deney' && e.id === data.id);
                if (!exists) {
                    window.currentLDEkler.push({type: 'deney', id: data.id, label: 'Deney: ' + data.ad});
                    renderLDEkler();
                }
            }, 50);
        }
        
        function baglaOrnekPrompt() {
            if(!window.currentProjectData || !window.currentProjectData.active_project || !window.currentProjectData.active_project.ornekler) {
                showModernAlert('Örnek Bulunamadı', 'Projeye eklenmiş örnek bulunamadı.', 'info');
                return;
            }
            
            const enc = document.getElementById('view-deney-encoded').value;
            const data = JSON.parse(decodeURIComponent(enc));
            const ornekler = window.currentProjectData.active_project.ornekler.map(o => o.ad);
            const bagli = data.bagli_ornekler || [];
            
            const available = ornekler.filter(o => !bagli.includes(o));
            if (available.length === 0) {
                showModernAlert('Bilgi', 'Bağlanabilecek yeni örnek bulunamadı.', 'info');
                return;
            }
            
            // Native girdi penceresi yerine kuyruklu girdi modali (callback'li; null = iptal)
            showCustomInput('Örnek Bağla', "Bağlanacak örneği yazınız:\\nSeçenekler: " + available.join(", "), '', function (secim) {
                if (secim && available.includes(secim)) {
                    data.bagli_ornekler = data.bagli_ornekler || [];
                    data.bagli_ornekler.push(secim);

                    if (pyBackend && pyBackend.save_deney_html) {
                        pyBackend.save_deney_html(JSON.stringify(data));
                        // The backend will broadcast new data, but to immediately update the view:
                        viewDeney(encodeURIComponent(JSON.stringify(data)));
                    }
                } else if (secim) {
                    showModernAlert('Hata', 'Geçersiz örnek adı.', 'warning');
                }
            });
        }

        function unbaglaOrnek(ad) {
            // Native onay penceresi yerine kuyruklu onay modali
            showCustomConfirm('Bağlantıyı Kaldır', `'${escapeHtml(ad)}' örneğinin bağlantısını kaldırmak istediğinize emin misiniz?`, function (onay) {
                if (!onay) return;
                const enc = document.getElementById('view-deney-encoded').value;
                const data = JSON.parse(decodeURIComponent(enc));

                if (data.bagli_ornekler) {
                    data.bagli_ornekler = data.bagli_ornekler.filter(o => o !== ad);
                    if (pyBackend && pyBackend.save_deney_html) {
                        pyBackend.save_deney_html(JSON.stringify(data));
                        viewDeney(encodeURIComponent(JSON.stringify(data)));
                    }
                }
            });
        }

        // ── Protokol Sapmaları sekmesi ──

        const SAPMA_CIDDIYET_RENK = {
            'DÜŞÜK': '#4ade80',
            'ORTA': '#facc15',
            'YÜKSEK': '#ff5451'
        };

        function deneySapmaDoldur(data) {
            const sapmalar = (Array.isArray(data && data.sapmalar)) ? data.sapmalar : [];
            const rozet = document.getElementById('tab-btn-sapma-sayi');
            if (rozet) rozet.innerText = '(' + sapmalar.length + ')';
            const btn = document.getElementById('tab-btn-sapma');
            if (btn) btn.setAttribute('aria-label', 'Sapmalar (' + sapmalar.length + ')');

            const tbody = document.getElementById('view-deney-sapmalar');
            if (!tbody) return;
            tbody.innerHTML = '';

            if (!sapmalar.length) {
                tbody.innerHTML = '<tr><td colspan="8" class="text-sm text-[#6b7394] italic p-4 text-center">Henüz sapma kaydı yok.</td></tr>';
                return;
            }

            sapmalar.forEach((s, idx) => {
                const kategori = (typeof s.kategori === 'string' && s.kategori) || 'DİĞER';
                const ciddiyet = (typeof s.ciddiyet === 'string' && SAPMA_CIDDIYET_RENK[s.ciddiyet]) ? s.ciddiyet : 'ORTA';
                const ciddiyetRenk = SAPMA_CIDDIYET_RENK[ciddiyet] || '#facc15';
                const zaman = (typeof s.zaman === 'string' && s.zaman) || '-';
                const planlanan = (typeof s.planlanan === 'string' && s.planlanan) || '';
                const gerceklesen = (typeof s.gerceklesen === 'string' && s.gerceklesen) || '';
                const akis = (planlanan || gerceklesen)
                    ? esc(planlanan || '-') + ' → ' + esc(gerceklesen || '-')
                    : '-';
                const aciklama = (typeof s.aciklama === 'string' && s.aciklama) || '-';
                const yazar = (typeof s.yazar === 'string' && s.yazar) || '-';
                const adimNo = (s.adim !== undefined && s.adim !== null && s.adim !== '') ? String(s.adim) : '';
                const adimMetni = (typeof s.adim_metni === 'string' && s.adim_metni) || '';
                const adim = [adimNo, adimMetni].filter(Boolean).join(': ') || '-';

                const tr = document.createElement('tr');
                tr.className = 'border-b border-[#1e2d4a]';
                tr.innerHTML = ''
                    + '<td class="px-4 py-2 whitespace-nowrap text-[#b0b8d0]">' + esc(zaman) + '</td>'
                    + '<td class="px-4 py-2"><span class="px-2 py-0.5 text-[10px] font-bold rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8]">' + esc(kategori) + '</span></td>'
                    + '<td class="px-4 py-2"><span class="px-2 py-0.5 text-[10px] font-bold rounded" style="color:' + ciddiyetRenk + ';border:1px solid ' + ciddiyetRenk + '40;background:' + ciddiyetRenk + '1a">' + esc(ciddiyet) + '</span></td>'
                    + '<td class="px-4 py-2 text-[#b0b8d0] whitespace-nowrap">' + akis + '</td>'
                    + '<td class="px-4 py-2 text-[#b0b8d0] max-w-xs truncate" title="' + esc(aciklama) + '">' + esc(aciklama) + '</td>'
                    + '<td class="px-4 py-2 text-[#b0b8d0] whitespace-nowrap">' + esc(yazar) + '</td>'
                    + '<td class="px-4 py-2 text-[#b0b8d0] whitespace-nowrap">' + esc(adim) + '</td>'
                    + '<td class="px-4 py-2 text-right">'
                    +   '<button data-sapma-sil="' + idx + '" class="p-1 text-[#ff5451] hover:bg-[rgba(255,84,81,0.1)] rounded transition-colors" title="Sapmayı Sil">'
                    +     '<span class="material-symbols-outlined text-[18px]">delete</span>'
                    +   '</button>'
                    + '</td>';
                tbody.appendChild(tr);
            });

            tbody.querySelectorAll('button[data-sapma-sil]').forEach(btnEl => {
                btnEl.addEventListener('click', () => {
                    const i = Number(btnEl.getAttribute('data-sapma-sil'));
                    if (!Number.isInteger(i)) return;
                    const s = sapmalar[i];
                    const etiket = (s && s.kategori) ? escapeHtml(s.kategori) + ' sapması' : 'Bu sapma';
                    showCustomConfirm('Sapmayı Sil', etiket + ' silinsin mi?', function (onay) {
                        if (!onay) return;
                        const enc = document.getElementById('view-deney-encoded').value;
                        const d = JSON.parse(decodeURIComponent(enc));
                        if (!Array.isArray(d.sapmalar)) return;
                        d.sapmalar = d.sapmalar.filter((_, j) => j !== i);
                        if (pyBackend && pyBackend.save_deney_html) {
                            pyBackend.save_deney_html(JSON.stringify(d));
                            viewDeney(encodeURIComponent(JSON.stringify(d)));
                            switchDeneyTab('sapma');
                        }
                    });
                });
            });
        }

        function toggleSapmaModal(show, deneyId) {
            const modal = document.getElementById('sapma-modal');
            if (!modal) return;
            if (show) {
                // Deney kimliği: verilirse onu yaz; verilmezse açık deney görünümünden oku
                let id = (deneyId !== undefined && deneyId !== null) ? String(deneyId) : '';
                if (!id) {
                    const enc = document.getElementById('view-deney-encoded').value;
                    if (enc) {
                        try { id = String(JSON.parse(decodeURIComponent(enc)).id || ''); } catch (e) { id = ''; }
                    }
                }
                document.getElementById('sapma-deney-id').value = id;
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }

        function sapmaKaydet() {
            const deneyId = document.getElementById('sapma-deney-id').value;
            if (!deneyId) {
                showModernAlert('Eksik Bilgi', 'Deney kimliği bulunamadı. Lütfen deney detayını yeniden açın.', 'warning');
                return;
            }

            const kategori = document.getElementById('sapma-kategori').value;
            const ciddiyet = document.getElementById('sapma-ciddiyet').value;
            const adimRaw = document.getElementById('sapma-adim').value;
            const adimMetni = document.getElementById('sapma-adim-metni').value.trim();
            const planlanan = document.getElementById('sapma-planlanan').value.trim();
            const gerceklesen = document.getElementById('sapma-gerceklesen').value.trim();
            const aciklama = document.getElementById('sapma-aciklama').value.trim();

            if (!aciklama) {
                showModernAlert('Eksik Alan', 'Lütfen sapma açıklamasını giriniz.', 'warning');
                return;
            }

            const enc = document.getElementById('view-deney-encoded').value;
            let data;
            try {
                data = JSON.parse(decodeURIComponent(enc));
            } catch (e) {
                showModernAlert('Hata', 'Deney verisi okunamadı.', 'critical');
                return;
            }
            if (String(data.id || '') !== String(deneyId)) {
                showModernAlert('Hata', 'Açık deney ile sapma formu uyuşmuyor. Lütfen yeniden deneyin.', 'warning');
                return;
            }

            const uid = (typeof crypto !== 'undefined' && crypto.randomUUID)
                ? crypto.randomUUID()
                : ('sp-' + Date.now() + '-' + Math.random().toString(36).slice(2, 8));
            const zaman = (typeof plannerSimdiDamgasi === 'function')
                ? plannerSimdiDamgasi()
                : (function () {
                    const d = new Date();
                    const p = n => String(n).padStart(2, '0');
                    return p(d.getDate()) + '.' + p(d.getMonth() + 1) + '.' + d.getFullYear() + ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
                })();

            data.sapmalar = Array.isArray(data.sapmalar) ? data.sapmalar : [];
            data.sapmalar.push({
                id: uid,
                zaman: zaman,
                kategori: kategori,
                ciddiyet: ciddiyet,
                adim: (adimRaw !== '' && adimRaw !== null && adimRaw !== undefined) ? Number(adimRaw) : null,
                adim_metni: adimMetni,
                planlanan: planlanan,
                gerceklesen: gerceklesen,
                aciklama: aciklama,
                yazar: (typeof aktifKullaniciAdi === 'function') ? aktifKullaniciAdi() : ''
            });

            if (pyBackend && pyBackend.save_deney_html) {
                pyBackend.save_deney_html(JSON.stringify(data));
                toggleSapmaModal(false);
                viewDeney(encodeURIComponent(JSON.stringify(data)));
                switchDeneyTab('sapma');
            } else {
                showModernAlert('Bağlantı Hatası', 'Backend bağlantısı kurulamadı.', 'critical');
            }
        }

        // ── Faz 2 #8: Klasik Analiz (Standart Eğri & qPCR ΔΔCt) ──

        function _deneyEsc(s) {
            if (typeof escapeHtml === 'function') return escapeHtml(s);
            return String(s == null ? '' : s)
                .replace(/&/g, '&amp;')
                .replace(/</g, '&lt;')
                .replace(/>/g, '&gt;')
                .replace(/"/g, '&quot;')
                .replace(/'/g, '&#39;');
        }

        function _deneyInvokeSlot(slotFn, args, onSuccess, onError) {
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

        function _deneyParseJson(raw) {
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

        function _parseSayiListesi(metin) {
            return String(metin || '')
                .split(/[\s,;]+/)
                .map(function (p) { return p.trim(); })
                .filter(function (p) { return p.length > 0; })
                .map(function (p) { return Number(p.replace(',', '.')); })
                .filter(function (n) { return Number.isFinite(n); });
        }

        function assayStandartEgriHesapla() {
            const g = function (id) { return document.getElementById(id); };
            const sonucEl = g('assay-egri-sonuc');
            if (!sonucEl) return;

            const model = g('assay-egri-model') ? g('assay-egri-model').value : 'linear';
            const x = _parseSayiListesi(g('assay-egri-x') ? g('assay-egri-x').value : '');
            const y = _parseSayiListesi(g('assay-egri-y') ? g('assay-egri-y').value : '');
            const bilRaw = g('assay-egri-bilinmeyen') ? g('assay-egri-bilinmeyen').value.trim() : '';
            const bilinmeyenY = bilRaw ? _parseSayiListesi(bilRaw) : null;

            if (x.length < 2 || x.length !== y.length) {
                sonucEl.innerHTML = '<span class="text-[#facc15] text-xs font-bold">X ve Y değerleri eşit uzunlukta ve en az 2 nokta olmalıdır.</span>';
                return;
            }
            if (typeof pyBackend === 'undefined' || !pyBackend || typeof pyBackend.assay_standart_egri_hesapla !== 'function') {
                sonucEl.innerHTML = '<span class="text-[#ff5451] text-xs font-bold">Backend bağlantısı hazır değil.</span>';
                return;
            }

            const payload = { x: x, y: y, model: model };
            if (bilinmeyenY && bilinmeyenY.length > 0) payload.bilinmeyen_y = bilinmeyenY;

            sonucEl.innerHTML = '<span class="text-xs text-[#6b7394]">Eğri hesaplanıyor...</span>';
            _deneyInvokeSlot(
                pyBackend.assay_standart_egri_hesapla,
                [JSON.stringify(payload)],
                function (raw) {
                    const data = _deneyParseJson(raw);
                    if (!data || data.hata || data.error) {
                        const msg = (data && (data.hata || data.error)) || 'Standart eğri hesaplanamadı.';
                        sonucEl.innerHTML = '<span class="text-[#facc15] text-xs font-bold">' + _deneyEsc(msg) + '</span>';
                        return;
                    }
                    const egri = data.egri || {};
                    const r2 = egri.r2 != null ? Number(egri.r2).toFixed(4) : '-';
                    let ozetHtml = '<div class="flex flex-wrap gap-x-5 gap-y-1 text-xs mb-2">' +
                        '<span class="text-[#6b7394]">Model: <b class="text-[#e2e8f8]">' + _deneyEsc(String(egri.model || model)) + '</b></span>' +
                        '<span class="text-[#6b7394]">R²: <b class="text-[#4fdbc8]">' + _deneyEsc(r2) + '</b></span>';
                    if (egri.model === 'linear') {
                        if (egri.egim != null) ozetHtml += '<span class="text-[#6b7394]">Eğim: <b class="text-[#e2e8f8]">' + _deneyEsc(Number(egri.egim).toFixed(4)) + '</b></span>';
                        if (egri.kesim != null) ozetHtml += '<span class="text-[#6b7394]">Kesim: <b class="text-[#e2e8f8]">' + _deneyEsc(Number(egri.kesim).toFixed(4)) + '</b></span>';
                        if (egri.lod != null) ozetHtml += '<span class="text-[#6b7394]">LOD: <b class="text-[#e2e8f8]">' + _deneyEsc(Number(egri.lod).toFixed(4)) + '</b></span>';
                        if (egri.loq != null) ozetHtml += '<span class="text-[#6b7394]">LOQ: <b class="text-[#e2e8f8]">' + _deneyEsc(Number(egri.loq).toFixed(4)) + '</b></span>';
                    } else {
                        ['a', 'b', 'c', 'd'].forEach(function (k) {
                            if (egri[k] != null) ozetHtml += '<span class="text-[#6b7394]">' + _deneyEsc(k.toUpperCase()) + ': <b class="text-[#e2e8f8]">' + _deneyEsc(Number(egri[k]).toFixed(4)) + '</b></span>';
                        });
                    }
                    ozetHtml += '</div>';

                    let tabloHtml = '';
                    if (Array.isArray(data.bilinmeyenler) && data.bilinmeyenler.length > 0 && bilinmeyenY) {
                        const rows = data.bilinmeyenler.map(function (val, idx) {
                            const yVal = bilinmeyenY[idx] != null ? String(bilinmeyenY[idx]) : '-';
                            const xTahmin = val != null && Number.isFinite(Number(val)) ? Number(val).toFixed(4) : 'Aralık dışı';
                            return '<tr class="border-b border-[#1e2d4a]/60">' +
                                '<td class="px-3 py-1.5 text-[#b0b8d0]">' + _deneyEsc(String(idx + 1)) + '</td>' +
                                '<td class="px-3 py-1.5 text-[#e2e8f8] font-mono">' + _deneyEsc(yVal) + '</td>' +
                                '<td class="px-3 py-1.5 text-[#4fdbc8] font-mono font-bold">' + _deneyEsc(xTahmin) + '</td>' +
                                '</tr>';
                        }).join('');
                        tabloHtml = '<table class="w-full text-xs text-left bg-[#0c1228] rounded border border-[#1e2d4a]">' +
                            '<thead class="text-[#6b7394] uppercase border-b border-[#1e2d4a]"><tr><th class="px-3 py-1.5">#</th><th class="px-3 py-1.5">Ölçülen Y</th><th class="px-3 py-1.5">Tahmini Konsantrasyon</th></tr></thead>' +
                            '<tbody>' + rows + '</tbody></table>';
                    }

                    sonucEl.innerHTML = '<div class="bg-[rgba(79,219,200,0.08)] border border-[#4fdbc8]/30 rounded p-3">' + ozetHtml + tabloHtml + '</div>';
                },
                function (err) {
                    sonucEl.innerHTML = '<span class="text-[#ff5451] text-xs font-bold">' + _deneyEsc((err && err.message) || 'Eğri hesaplama hatası.') + '</span>';
                }
            );
        }

        function assayQpcrDdctHesapla() {
            const g = function (id) { return document.getElementById(id); };
            const sonucEl = g('assay-qpcr-sonuc');
            if (!sonucEl) return;

            const kontrol = g('assay-qpcr-kontrol') ? g('assay-qpcr-kontrol').value.trim() : '';
            const refGen = g('assay-qpcr-ref') ? g('assay-qpcr-ref').value.trim() : '';
            const rawLines = (g('assay-qpcr-olcumler') ? g('assay-qpcr-olcumler').value : '').split(/\r?\n/);

            const olcumler = [];
            for (let i = 0; i < rawLines.length; i++) {
                const line = rawLines[i].trim();
                if (!line) continue;
                const parts = line.split(',').map(function (p) { return p.trim(); });
                if (parts.length < 4) {
                    sonucEl.innerHTML = '<span class="text-[#facc15] text-xs font-bold">Satır formatı "Örnek, Grup, Gen, Ct" olmalıdır: ' + _deneyEsc(line) + '</span>';
                    return;
                }
                const ct = Number(parts[3].replace(',', '.'));
                if (!Number.isFinite(ct)) {
                    sonucEl.innerHTML = '<span class="text-[#facc15] text-xs font-bold">Geçersiz Ct değeri: ' + _deneyEsc(parts[3]) + '</span>';
                    return;
                }
                olcumler.push({ ornek: parts[0], grup: parts[1], gen: parts[2], ct: ct });
            }

            if (!kontrol || !refGen || olcumler.length === 0) {
                sonucEl.innerHTML = '<span class="text-[#facc15] text-xs font-bold">Kontrol grubu, referans gen ve en az bir ölçüm satırı gereklidir.</span>';
                return;
            }
            if (typeof pyBackend === 'undefined' || !pyBackend || typeof pyBackend.assay_qpcr_ddct_hesapla !== 'function') {
                sonucEl.innerHTML = '<span class="text-[#ff5451] text-xs font-bold">Backend bağlantısı hazır değil.</span>';
                return;
            }

            sonucEl.innerHTML = '<span class="text-xs text-[#6b7394]">qPCR ΔΔCt hesaplanıyor...</span>';
            _deneyInvokeSlot(
                pyBackend.assay_qpcr_ddct_hesapla,
                [JSON.stringify({ olcumler: olcumler, kontrol_grubu: kontrol, referans_gen: refGen })],
                function (raw) {
                    const data = _deneyParseJson(raw);
                    if (!data || data.hata || data.error) {
                        const msg = (data && (data.hata || data.error)) || 'qPCR analizi hesaplanamadı.';
                        sonucEl.innerHTML = '<span class="text-[#facc15] text-xs font-bold">' + _deneyEsc(msg) + '</span>';
                        return;
                    }
                    const liste = Array.isArray(data) ? data : [];
                    if (liste.length === 0) {
                        sonucEl.innerHTML = '<span class="text-xs text-[#6b7394]">Sonuç bulunamadı.</span>';
                        return;
                    }
                    const rows = liste.map(function (r) {
                        return '<tr class="border-b border-[#1e2d4a]/60">' +
                            '<td class="px-3 py-1.5 text-[#e2e8f8] font-bold">' + _deneyEsc(String(r.ornek || '')) + '</td>' +
                            '<td class="px-3 py-1.5 text-[#b0b8d0]">' + _deneyEsc(String(r.grup || '')) + '</td>' +
                            '<td class="px-3 py-1.5 text-[#b0b8d0]">' + _deneyEsc(String(r.gen || '')) + '</td>' +
                            '<td class="px-3 py-1.5 font-mono text-[#e2e8f8]">' + _deneyEsc(Number(r.ortalama_ct).toFixed(2)) + '</td>' +
                            '<td class="px-3 py-1.5 font-mono text-[#e2e8f8]">' + _deneyEsc(Number(r.delta_ct).toFixed(2)) + '</td>' +
                            '<td class="px-3 py-1.5 font-mono text-[#e2e8f8]">' + _deneyEsc(Number(r.delta_delta_ct).toFixed(2)) + '</td>' +
                            '<td class="px-3 py-1.5 font-mono font-bold text-[#4fdbc8]">' + _deneyEsc(Number(r.kat_degisimi).toFixed(3)) + '</td>' +
                            '</tr>';
                    }).join('');
                    sonucEl.innerHTML =
                        '<div class="overflow-x-auto bg-[#0c1228] rounded border border-[#1e2d4a]">' +
                        '<table class="w-full text-xs text-left">' +
                        '<thead class="text-[#6b7394] uppercase border-b border-[#1e2d4a]"><tr>' +
                        '<th class="px-3 py-1.5">Örnek</th><th class="px-3 py-1.5">Grup</th><th class="px-3 py-1.5">Gen</th>' +
                        '<th class="px-3 py-1.5">Ort. Ct</th><th class="px-3 py-1.5">ΔCt</th><th class="px-3 py-1.5">ΔΔCt</th><th class="px-3 py-1.5">2^(-ΔΔCt)</th>' +
                        '</tr></thead><tbody>' + rows + '</tbody></table></div>';
                },
                function (err) {
                    sonucEl.innerHTML = '<span class="text-[#ff5451] text-xs font-bold">' + _deneyEsc((err && err.message) || 'qPCR hesaplama hatası.') + '</span>';
                }
            );
        }

        function _initAssayAnalizListeners() {
            const egriBtn = document.getElementById('assay-egri-hesapla-btn');
            if (egriBtn && !egriBtn.dataset.bound) {
                egriBtn.dataset.bound = '1';
                egriBtn.addEventListener('click', assayStandartEgriHesapla);
            }
            const qpcrBtn = document.getElementById('assay-qpcr-hesapla-btn');
            if (qpcrBtn && !qpcrBtn.dataset.bound) {
                qpcrBtn.dataset.bound = '1';
                qpcrBtn.addEventListener('click', assayQpcrDdctHesapla);
            }
        }

        if (typeof document !== 'undefined' && document.addEventListener) {
            document.addEventListener('DOMContentLoaded', _initAssayAnalizListeners);
        }

        window.assayStandartEgriHesapla = assayStandartEgriHesapla;
        window.assayQpcrDdctHesapla = assayQpcrDdctHesapla;
        window.renderDeneyler = renderDeneyler;
        window.debouncedRenderDeneyler = debounce(renderDeneyler, 200);
