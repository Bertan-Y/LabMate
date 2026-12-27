        function prosEnvKayitlari() {
            const d = window.currentProjectData;
            return (d && d.active_project && Array.isArray(d.active_project.envanter)) ? d.active_project.envanter : [];
        }

        function prosEnvBul(envId) {
            if (envId == null || envId === '') return null;
            const id = String(envId);
            const kayitlar = prosEnvKayitlari();
            for (let i = 0; i < kayitlar.length; i++) {
                if (String(kayitlar[i].eid || '') === id) return kayitlar[i];
            }
            return null;
        }

        function prosAcAra(soru) {
            const q = String(soru || '').trim().toLocaleLowerCase('tr');
            if (!q) return [];
            const tum = prosEnvKayitlari();
            const eslesme = [];
            for (let i = 0; i < tum.length; i++) {
                const k = tum[i];
                if (String(k.ad || '').toLocaleLowerCase('tr').indexOf(q) !== -1) eslesme.push(k);
            }
            const projeAdlari = {};
            eslesme.forEach(k => {
                if ((k.kapsam || 'proje') === 'proje') projeAdlari[String(k.ad || '')] = true;
            });
            const proje = eslesme.filter(k => (k.kapsam || 'proje') === 'proje');
            const lab = eslesme.filter(k => k.kapsam === 'lab' && !projeAdlari[String(k.ad || '')]);
            return proje.concat(lab);
        }

        function prosBirimSecenekHtml(secili) {
            const set = ['µL', 'mL', 'L', 'mg', 'g', 'kg', 'adet', 'µg', 'M', 'mM', 'µM', '%w/v', '%v/v'];
            const deger = secili || 'adet';
            const liste = set.indexOf(deger) === -1 ? [deger].concat(set) : set;
            return liste.map(u =>
                '<option value="' + envEsc(u) + '"' + (u === deger ? ' selected' : '') + '>' + envEsc(u) + '</option>'
            ).join('');
        }

        function prosBirimSec(select, birim) {
            if (!select || !birim) return;
            if (select.tagName === 'INPUT') {
                select.value = birim;
                return;
            }
            let bilinen = false;
            for (let i = 0; i < select.options.length; i++) {
                if (select.options[i].value === birim) { bilinen = true; break; }
            }
            if (!bilinen) {
                const opt = document.createElement('option');
                opt.value = birim;
                opt.textContent = birim;
                select.appendChild(opt);
            }
            select.value = birim;
        }

        function prosEnvDurumHtml(envId) {
            const kayit = prosEnvBul(envId);
            if (!kayit) return '';
            const miktar = envSayi(kayit.miktar, 0);
            const esik = envSayi(kayit.uyari_esigi, 0);
            const ikon = '<span class="material-symbols-outlined text-[14px] text-[#ff5451] align-middle">error</span>';
            if (miktar <= 0) {
                return '<span class="inline-flex items-center gap-1 text-[11px] font-bold text-[#ff5451] whitespace-nowrap" title="malzeme envanterde bitmiştir">' + ikon + ' malzeme envanterde bitmiştir</span>';
            }
            if (esik > 0 && miktar <= esik) {
                return '<span class="inline-flex items-center gap-1 text-[11px] font-bold text-[#ff5451] whitespace-nowrap" title="envanterde azalmıştır">' + ikon + ' envanterde azalmıştır</span>';
            }
            return '';
        }

        // Derişim birimi (M/mM/µM/%w/v/%v/v) seçiliyse satırdaki canlı çözüm
        // hesabını çalıştırır (cozelti.js::cozeltiHesapla — yoksa sessizce geri durur).
        function prosMalzemeCanliHesap(row) {
            if (!row) return;
            const sonucEl = row.querySelector('.pros-malz-sonuc');
            if (!sonucEl) return;
            const unitEl = row.querySelector('.malz-unit');
            const birim = unitEl ? unitEl.value : '';
            if (typeof prosDeresimBirimiMi !== 'function' || !prosDeresimBirimiMi(birim)) {
                sonucEl.innerHTML = '';
                return;
            }
            if (typeof cozeltiHesapla !== 'function') {
                sonucEl.innerHTML = '<span class="text-[11px] text-[#facc15] font-bold">Hesap modülü yüklenmedi</span>';
                return;
            }
            const deger = envSayi(row.querySelector('.malz-amount') ? row.querySelector('.malz-amount').value : null, null);
            const hacim = envSayi(row.querySelector('.malz-hacim') ? row.querySelector('.malz-hacim').value : null, null);
            const mw = envSayi(row.querySelector('.malz-mw') ? row.querySelector('.malz-mw').value : null, null);
            if (deger == null || hacim == null) {
                sonucEl.innerHTML = '<span class="text-[11px] text-[#6b7394]">Canlı hesap için derişim + hacim (mL) girin</span>';
                return;
            }
            try {
                const s = cozeltiHesapla(deger, birim, hacim, mw);
                sonucEl.innerHTML = '<span class="text-[11px] text-[#4fdbc8] font-bold" title="çözelti hazırlama hesabı">→ ' + envEsc(s.ozet) + '</span>';
            } catch (e) {
                sonucEl.innerHTML = '<span class="text-[11px] text-[#facc15] font-bold">' + envEsc(e.message || String(e)) + '</span>';
            }
        }

        function prosAcKur(input, birimSelect) {
            const dd = input.nextElementSibling;
            if (!dd || !dd.classList.contains('pros-ac-dd')) return;
            let aktif = -1;
            let sonuclar = [];

            function kapat() {
                dd.classList.add('hidden');
                dd.innerHTML = '';
                aktif = -1;
                sonuclar = [];
            }

            function boyama() {
                Array.from(dd.children).forEach((el, i) => {
                    el.className = 'px-3 py-1.5 text-sm cursor-pointer flex items-center justify-between gap-2 ' +
                        (i === aktif
                            ? 'bg-[rgba(79,219,200,0.15)] text-[#4fdbc8]'
                            : 'text-[#e2e8f8] hover:bg-[rgba(79,219,200,0.08)]');
                });
            }

            function sec(k) {
                input.value = k.ad || '';
                input.dataset.envId = String(k.eid || '');
                prosBirimSec(birimSelect, k.birim);
                // Envanter kaydından MW otomatik doldurma (malzeme satırında)
                const satir = input.closest ? input.closest('.pros-malz-row') : null;
                if (satir) {
                    const mwEl = satir.querySelector('.malz-mw');
                    if (mwEl && k.mol_agirligi != null && k.mol_agirligi !== '') {
                        mwEl.value = String(k.mol_agirligi);
                    }
                    prosMalzemeCanliHesap(satir);
                }
                kapat();
            }

            function ac() {
                sonuclar = prosAcAra(input.value);
                if (sonuclar.length === 0) { kapat(); return; }
                aktif = 0;
                dd.innerHTML = sonuclar.map((k, i) => {
                    const kalan = envGosterSayi(k.miktar) + ' ' + (k.birim || '');
                    return '<div class="pros-ac-item" data-i="' + i + '">' +
                        '<span class="truncate font-medium">' + envEsc(k.ad || '') + '</span>' +
                        '<span class="flex items-center gap-1 shrink-0"><span class="text-xs text-[#b0b8d0]">' + envEsc(kalan) + '</span>' +
                        envKapsamRozeti(k.kapsam) + '</span></div>';
                }).join('');
                dd.classList.remove('hidden');
                boyama();
            }

            input.addEventListener('input', function() {
                const deger = input.value;
                const bagli = prosEnvBul(input.dataset.envId);
                if (bagli && String(bagli.ad || '') !== deger) input.dataset.envId = '';
                ac();
            });
            input.addEventListener('keydown', function(e) {
                if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
                    if (dd.classList.contains('hidden') || sonuclar.length === 0) return;
                    e.preventDefault();
                    aktif = e.key === 'ArrowDown'
                        ? (aktif + 1) % sonuclar.length
                        : (aktif - 1 + sonuclar.length) % sonuclar.length;
                    boyama();
                    if (dd.children[aktif]) dd.children[aktif].scrollIntoView({ block: 'nearest' });
                } else if (e.key === 'Enter') {
                    if (!dd.classList.contains('hidden') && sonuclar.length > 0) {
                        e.preventDefault();
                        sec(sonuclar[aktif >= 0 ? aktif : 0]);
                    } else {
                        kapat();
                    }
                } else if (e.key === 'Escape') {
                    kapat();
                }
            });
            input.addEventListener('blur', function() {
                setTimeout(kapat, 150);
            });
            dd.addEventListener('mousedown', function(e) {
                e.preventDefault();
            });
            dd.addEventListener('click', function(e) {
                const item = e.target.closest ? e.target.closest('.pros-ac-item') : null;
                if (!item) return;
                const idx = parseInt(item.getAttribute('data-i'), 10);
                if (sonuclar[idx]) sec(sonuclar[idx]);
            });
        }

        function prosAcDdHtml() {
            return '<div class="pros-ac-dd hidden absolute left-0 right-0 top-full mt-1 bg-[#0c1228] border border-[#4fdbc8]/50 rounded shadow-[0_0_15px_rgba(79,219,200,0.2)] z-[60] max-h-44 overflow-y-auto"></div>';
        }

        function renderProsedurler() {
            kapatProsedurContextMenu();
            if(!window.currentProjectData) return;
            const data = window.currentProjectData;
            
            if (data.stats.active_project_name) {
                document.getElementById('prosedurler-title').innerText = data.stats.active_project_name + " Prosedürleri";
            } else {
                document.getElementById('prosedurler-title').innerText = "Proje Seçilmedi";
            }
            
            const list = document.getElementById('project-prosedurler-list');
            list.innerHTML = '';
            
            if(!data.active_pid) {
                list.innerHTML = '<tr><td colspan="3" class="px-6 py-8 text-center text-[#6b7394]">Lütfen sol menüden bir proje seçin.</td></tr>';
                return;
            }
            
            let items = (data.active_project && data.active_project.prosedurler) ? data.active_project.prosedurler : [];
            const search = document.getElementById('prosedurler-search').value.trim();
            
            if(search) {
                items = items.filter(i => esnekEslesirMi(search, i.ad));
            }
            
            if(items.length === 0) {
                list.innerHTML = '<tr><td colspan="3" class="px-6 py-8 text-center text-[#6b7394]">Gösterilecek prosedür bulunamadı.</td></tr>';
                return;
            }
            
            items.forEach(i => {
                const tr = document.createElement('tr');
                tr.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] cursor-pointer transition-colors";

                const adTd = document.createElement('td');
                adTd.className = 'px-6 py-3 font-medium text-[#e2e8f8]';
                
                // Bağlı deney rozeti
                let expBadge = '';
                const expId = i.bagli_deney_id || i.experiment_id || i.experimentId;
                if (expId && data.active_project && Array.isArray(data.active_project.deneyler)) {
                    const d = data.active_project.deneyler.find(x => x && String(x.id) === String(expId));
                    const expAd = d ? (d.ad || d.name) : "Deney";
                    expBadge = `<span class="ml-2 inline-flex items-center gap-1 text-[10px] px-2 py-0.5 rounded bg-[rgba(168,85,247,0.15)] text-[#d8b4fe] border border-[#a855f7]/30 font-semibold" title="Bağlı Deney">🧪 ${envEsc(expAd)}</span>`;
                }

                // Adım sayısı rozeti
                const stepCount = (i.protocol_steps && i.protocol_steps.length) || (Array.isArray(i.adimlar) ? i.adimlar.length : 0);
                const stepBadge = stepCount > 0 ? `<span class="ml-1.5 text-[10px] px-1.5 py-0.5 rounded bg-[rgba(79,219,200,0.15)] text-[#4fdbc8] font-semibold">${stepCount} Adım</span>` : '';

                adTd.innerHTML = `<div class="flex items-center flex-wrap gap-1"><span>${envEsc(i.ad || i.name || 'İsimsiz Prosedür')}</span>${expBadge}${stepBadge}</div>`;

                const tarihTd = document.createElement('td');
                tarihTd.className = 'px-6 py-3 text-[#b0b8d0] text-sm';
                tarihTd.textContent = i.son_guncelleme || '-';

                const islemTd = document.createElement('td');
                islemTd.className = 'px-6 py-3 text-right whitespace-nowrap';

                // 🚀 Yürüt / Başlat (Execution Mode) butonu
                const runBtn = document.createElement('button');
                runBtn.className = 'px-2.5 py-1 bg-[rgba(79,219,200,0.15)] text-[#4fdbc8] hover:bg-[#4fdbc8] hover:text-[#080e1e] rounded font-bold transition-all border border-[#4fdbc8]/30 outline-none mr-2 text-xs inline-flex items-center gap-1';
                runBtn.title = 'Prosedürü Yürüt (Execution Mode)';
                runBtn.innerHTML = '<span>🚀</span><span>Yürüt</span>';
                runBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    baslatProsedurYurutucu(i);
                };

                // 👁️ Görüntüle butonu
                const viewBtn = document.createElement('button');
                viewBtn.className = 'p-1 bg-transparent text-[#b0b8d0] hover:text-[#4fdbc8] hover:bg-[rgba(79,219,200,0.1)] rounded transition-all border-none outline-none mr-1';
                viewBtn.title = 'Görüntüle';
                viewBtn.innerHTML = '<span class="material-symbols-outlined text-[19px] align-middle">visibility</span>';
                viewBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    viewProsedur(i);
                };

                const deleteBtn = document.createElement('button');
                deleteBtn.className = 'p-1 bg-transparent text-[#ff5451] hover:bg-[rgba(255,84,81,0.1)] rounded transition-all border-none outline-none';
                deleteBtn.title = 'Sil';
                deleteBtn.innerHTML = '<span class="material-symbols-outlined text-[19px] align-middle">delete</span>';
                deleteBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    showCustomConfirm('Silme Onayı', 'Emin misiniz?', function (onay) {
                        if (onay && pyBackend && pyBackend.delete_prosedur_html) {
                            pyBackend.delete_prosedur_html(String(i.ad || ''));
                        }
                    });
                };

                const editBtn = document.createElement('button');
                editBtn.className = 'p-1 bg-transparent text-[#4fdbc8] hover:bg-[rgba(79,219,200,0.1)] rounded transition-all border-none outline-none mr-1';
                editBtn.title = 'Düzenle';
                editBtn.innerHTML = '<span class="material-symbols-outlined text-[19px] align-middle">edit</span>';
                editBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    editProsedur(i);
                };

                // 📱 Paylaş (QR) butonu — alan adı uyumlu QR paylaşımı
                const shareBtn = document.createElement('button');
                shareBtn.className = 'p-1 bg-transparent text-[#4fdbc8] hover:bg-[rgba(79,219,200,0.1)] rounded transition-all border-none outline-none mr-1';
                shareBtn.title = 'Paylaş (QR)';
                shareBtn.innerHTML = '<span class="material-symbols-outlined text-[19px] align-middle">qr_code</span>';
                shareBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    if (typeof window.showProsedurQrModal === 'function') {
                        window.showProsedurQrModal(i);
                    }
                };

                islemTd.appendChild(runBtn);
                islemTd.appendChild(viewBtn);
                islemTd.appendChild(editBtn);
                islemTd.appendChild(shareBtn);
                islemTd.appendChild(deleteBtn);

                tr.onclick = function () {
                    viewProsedur(i);
                };

                const gercekIndeks = ((data.active_project && data.active_project.prosedurler) || []).indexOf(i);
                tr.addEventListener('contextmenu', ev => showProsedurContextMenu(ev, i, gercekIndeks));

                tr.appendChild(adTd);
                tr.appendChild(tarihTd);
                tr.appendChild(islemTd);
                list.appendChild(tr);
            });
        }
        
        function toggleProsedurModal(show, deneyId = null) {
            try {
                const modal = document.getElementById('prosedur-modal');
                if (show) {
                    document.getElementById('prosedur-modal-title').innerText = "Yeni Prosedür";
                    const idEl = document.getElementById('pros-id');
                    if (idEl) idEl.value = "";
                    document.getElementById('pros-original-ad').value = "";
                    prosDeneySecenekleriniDoldur(deneyId || "");
                    document.getElementById('pros-ad').value = "";
                    document.getElementById('pros-malzemeler-container').innerHTML = '';
                    document.getElementById('pros-adimlar-container').innerHTML = '';
                    addProsedurMalzemeRow(); // En az bir boş satır
                    addProsedurAdimRow(); // En az bir boş satır
                    ensureProsedurAdimButonlari();
                    modal.classList.remove('hidden');
                } else {
                    modal.classList.add('hidden');
                }
            } catch (err) {
                const errDiv = document.createElement('div');
                errDiv.style.cssText = 'position:fixed;top:50%;left:50%;transform:translate(-50%,-50%);z-index:99999;background:red;color:white;padding:20px;font-size:20px;border:5px solid white;';
                errDiv.innerText = 'Error in toggleProsedurModal: ' + err.message + '\n' + err.stack;
                document.body.appendChild(errDiv);
            }
        }
        
        function prosDeneySecenekleriniDoldur(seciliDeneyId) {
            const bagliDeneyEl = document.getElementById('pros-bagli-deney-id');
            if (!bagliDeneyEl) return;
            
            const deneyler = (window.currentProjectData && window.currentProjectData.active_project && Array.isArray(window.currentProjectData.active_project.deneyler))
                ? window.currentProjectData.active_project.deneyler : [];

            let selectEl = document.getElementById('pros-bagli-deney-select');
            if (!selectEl) {
                selectEl = document.createElement('select');
                selectEl.id = 'pros-bagli-deney-select';
                selectEl.className = 'w-full bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-2 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none mt-1';
                selectEl.onchange = function() {
                    bagliDeneyEl.value = this.value;
                };
                if (bagliDeneyEl.parentElement) {
                    const wrapper = document.createElement('div');
                    wrapper.id = 'pros-bagli-deney-wrapper';
                    wrapper.className = 'mb-3';
                    wrapper.innerHTML = '<label class="block text-xs font-semibold text-[#b0b8d0] uppercase mb-1">Bağlı Deney</label>';
                    wrapper.appendChild(selectEl);
                    bagliDeneyEl.parentElement.insertBefore(wrapper, bagliDeneyEl);
                }
            }
            
            selectEl.innerHTML = '<option value="">-- Bağımsız / Evrensel Prosedür --</option>';
            deneyler.forEach(d => {
                if (!d) return;
                const opt = document.createElement('option');
                opt.value = String(d.id || '');
                opt.textContent = `🧪 ${d.ad || d.name || 'İsimsiz Deney'}`;
                if (String(d.id || '') === String(seciliDeneyId || '')) {
                    opt.selected = true;
                }
                selectEl.appendChild(opt);
            });
            selectEl.value = seciliDeneyId || '';
            bagliDeneyEl.value = seciliDeneyId || '';
        }

        function ensureProsedurAdimButonlari() {
            const container = document.getElementById('pros-adimlar-container');
            if (!container || !container.parentElement) return;
            let btnBar = document.getElementById('pros-adim-buton-bari');
            if (!btnBar) {
                btnBar = document.createElement('div');
                btnBar.id = 'pros-adim-buton-bari';
                btnBar.className = 'flex flex-wrap gap-2 mt-3 pt-3 border-t border-[#1e2d4a]/50';
                btnBar.innerHTML = `
                    <button type="button" id="btn-add-action-step" class="px-3 py-1.5 bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] rounded hover:bg-[#4fdbc8] hover:text-[#080e1e] text-xs font-bold transition-colors flex items-center gap-1">
                        ➕ Eylem Adımı
                    </button>
                    <button type="button" id="btn-add-wait-step" class="px-3 py-1.5 bg-[rgba(250,204,21,0.1)] border border-[#facc15]/30 text-[#facc15] rounded hover:bg-[#facc15] hover:text-[#080e1e] text-xs font-bold transition-colors flex items-center gap-1">
                        ⏱️ Bekleme Süresi Ekle
                    </button>
                    <button type="button" id="btn-add-measurement-step" class="px-3 py-1.5 bg-[rgba(168,85,247,0.1)] border border-[#a855f7]/30 text-[#c084fc] rounded hover:bg-[#a855f7] hover:text-[#080e1e] text-xs font-bold transition-colors flex items-center gap-1">
                        📏 Ölçüm Ekle
                    </button>
                    <button type="button" id="btn-add-substance-step" class="px-3 py-1.5 bg-[rgba(34,197,94,0.1)] border border-[#22c55e]/30 text-[#4ade80] rounded hover:bg-[#22c55e] hover:text-[#080e1e] text-xs font-bold transition-colors flex items-center gap-1">
                        🧪 Madde Ekleme Adımı
                    </button>
                `;
                container.parentElement.appendChild(btnBar);
                btnBar.querySelector('#btn-add-action-step').onclick = () => addProsedurAdimRow();
                btnBar.querySelector('#btn-add-wait-step').onclick = () => addProsedurWaitRow();
                btnBar.querySelector('#btn-add-measurement-step').onclick = () => addProsedurMeasurementRow();
                btnBar.querySelector('#btn-add-substance-step').onclick = () => addProsedurSubstanceRow();
            }
        }
        
        function prosKaynakVeri(kaynak) {
            if (typeof kaynak === 'string') return JSON.parse(decodeURIComponent(kaynak));
            return kaynak || {};
        }

        function editProsedur(encodedData) {
            const data = prosKaynakVeri(encodedData);
            const modal = document.getElementById('prosedur-modal');
            
            document.getElementById('prosedur-modal-title').innerText = "Prosedürü Düzenle";
            const idEl = document.getElementById('pros-id');
            if (idEl) idEl.value = data.id || "";
            document.getElementById('pros-original-ad').value = data.ad || "";
            prosDeneySecenekleriniDoldur(data.bagli_deney_id || data.experiment_id || data.experimentId || "");
            document.getElementById('pros-ad').value = data.ad || "";
            
            const malzContainer = document.getElementById('pros-malzemeler-container');
            malzContainer.innerHTML = '';
            if (Array.isArray(data.malzemeler) && data.malzemeler.length > 0) {
                data.malzemeler.forEach(m => addProsedurMalzemeRow(m));
            } else {
                addProsedurMalzemeRow();
            }
            
            const adimContainer = document.getElementById('pros-adimlar-container');
            adimContainer.innerHTML = '';

            const rawSteps = (Array.isArray(data.adimlar) && data.adimlar.length > 0)
                ? data.adimlar
                : (Array.isArray(data.protocol_steps) && data.protocol_steps.length > 0 ? data.protocol_steps : null);

            if (rawSteps && rawSteps.length > 0) {
                rawSteps.forEach(a => {
                    if (typeof a === 'string') {
                        addProsedurAdimRow(a);
                    } else if (a && (a.type === 'wait' || a.type === 'WAIT')) {
                        const dur = a.duration || (a.duration_seconds ? (a.duration_seconds >= 60 ? Math.round(a.duration_seconds / 60) : a.duration_seconds) : "");
                        const un = a.unit || (a.duration_seconds && a.duration_seconds < 60 ? "sn" : "dk");
                        addProsedurWaitRow(dur, un, a.aciklama || a.description || "");
                    } else if (a && (a.type === 'measurement' || a.type === 'MEASUREMENT')) {
                        addProsedurMeasurementRow(a);
                    } else if (a && (a.type === 'substance' || a.type === 'ADD_SUBSTANCE')) {
                        addProsedurSubstanceRow(a);
                    } else if (a && (a.substance_name || (a.malzeme && !a.text))) {
                        addProsedurSubstanceRow(a);
                    } else if (a && (a.measured_value || (a.unit && !a.duration))) {
                        addProsedurMeasurementRow(a);
                    } else {
                        addProsedurAdimRow(a);
                    }
                });
            } else if (typeof data.adimlar === 'string' && data.adimlar.trim().length > 0) {
                data.adimlar.split(/\r?\n/).forEach(line => {
                    if (line.trim().length > 0) addProsedurAdimRow(line.trim());
                });
            } else {
                addProsedurAdimRow();
            }
            
            ensureProsedurAdimButonlari();
            modal.classList.remove('hidden');
        }
        
        function toggleProsedurViewModal(show) {
            const modal = document.getElementById('prosedur-view-modal');
            if (show) {
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }
        
        function viewProsedur(encodedData) {
            const data = prosKaynakVeri(encodedData);
            window.__prosAktif = data;
            
            document.getElementById('view-pros-ad').innerText = data.ad || "İsimsiz Prosedür";
            document.getElementById('view-pros-date').innerText = data.son_guncelleme || "-";
            
            // Edit ve Yürüt butonlarına onclick ata
            const editBtn = document.getElementById('view-pros-edit-btn');
            if (editBtn) {
                editBtn.onclick = function() {
                    toggleProsedurViewModal(false);
                    editProsedur(data);
                };
            }

            // Protokolü Başlat / Yürüt Butonu
            let execBtn = document.getElementById('view-pros-exec-btn');
            if (!execBtn && editBtn && editBtn.parentElement) {
                execBtn = document.createElement('button');
                execBtn.id = 'view-pros-exec-btn';
                execBtn.className = 'px-3 py-1.5 bg-[#4fdbc8] text-[#080e1e] font-bold rounded hover:bg-[#3ec4b1] transition-all flex items-center gap-1.5 text-xs mr-2 shadow-[0_0_12px_rgba(79,219,200,0.4)]';
                execBtn.innerHTML = '<span>🚀</span><span>Protokolü Başlat (Execution Mode)</span>';
                editBtn.parentElement.insertBefore(execBtn, editBtn);
            }
            if (execBtn) {
                execBtn.onclick = function() {
                    toggleProsedurViewModal(false);
                    baslatProsedurYurutucu(data);
                };
            }
            
            const malzUl = document.getElementById('view-pros-malzemeler');
            malzUl.innerHTML = '';
            if (data.malzemeler && data.malzemeler.length > 0) {
                data.malzemeler.forEach(m => {
                    const li = document.createElement('li');
                    const durum = prosEnvDurumHtml(m.env_id);
                    li.innerHTML = `<span class="whitespace-nowrap">${envEsc(m.name || '')} - ${envEsc(String(m.amount != null ? m.amount : ''))} ${envEsc(m.unit || '')}</span>` +
                        (durum ? ` <span class="inline-block ml-1">${durum}</span>` : '');
                    malzUl.appendChild(li);
                });
            } else {
                const li = document.createElement('li');
                li.innerText = "Malzeme belirtilmemiş.";
                li.className = "text-[#6b7394]";
                malzUl.appendChild(li);
            }
            
            const timeline = document.getElementById('view-pros-timeline');
            timeline.innerHTML = '';
            
            const rawSteps = (Array.isArray(data.adimlar) && data.adimlar.length > 0)
                ? data.adimlar
                : (Array.isArray(data.protocol_steps) && data.protocol_steps.length > 0 ? data.protocol_steps : null);

            if (rawSteps && rawSteps.length > 0) {
                rawSteps.forEach((a, index) => {
                    const itemDiv = document.createElement('div');
                    itemDiv.className = "relative flex items-center justify-between md:justify-normal md:odd:flex-row-reverse group is-active";
                    
                    const stepObj = (typeof a === 'object' && a !== null) ? a : null;
                    const rawType = (stepObj && stepObj.type) ? String(stepObj.type).toLowerCase() : 'step';
                    const isWait = rawType === 'wait';
                    const isMeasurement = rawType === 'measurement' || (stepObj && (stepObj.measured_value != null && stepObj.unit && !stepObj.substance_name));
                    const isSubstance = rawType === 'substance' || rawType === 'add_substance' || (stepObj && (stepObj.substance_name != null));

                    let iconColor = 'bg-[#4fdbc8]';
                    let iconHtml = `<span class="text-[#0a2a26] font-bold text-sm">${index + 1}</span>`;
                    let titleHtml = `<h3 class="font-bold text-[#4fdbc8]">Adım ${index + 1}</h3>`;
                    let bodyHtml = '';

                    if (isWait) {
                        iconColor = 'bg-[#facc15]';
                        iconHtml = '<span class="material-symbols-outlined text-[#0a2a26] text-[18px]">timer</span>';
                        const dur = stepObj.duration || (stepObj.duration_seconds ? (stepObj.duration_seconds >= 60 ? Math.round(stepObj.duration_seconds / 60) : stepObj.duration_seconds) : "");
                        const un = stepObj.unit || (stepObj.duration_seconds && stepObj.duration_seconds < 60 ? "sn" : "dk");
                        titleHtml = `<h3 class="font-bold text-[#facc15] flex items-center gap-2"><span class="text-xs px-1.5 py-0.5 rounded bg-[rgba(250,204,21,0.2)] text-[#facc15] font-mono">BEKLEME</span> ${dur} ${un}</h3>`;
                        const desc = stepObj.aciklama || stepObj.description;
                        if (desc) {
                            bodyHtml = `<p class="text-xs text-[#b0b8d0] mt-1 italic whitespace-pre-wrap">${envEsc(desc)}</p>`;
                        }
                    } else if (isMeasurement) {
                        iconColor = 'bg-[#a855f7]';
                        iconHtml = '<span class="material-symbols-outlined text-[#0a2a26] text-[18px]">straighten</span>';
                        const param = stepObj.description || stepObj.param || stepObj.aciklama || 'Ölçüm Adımı';
                        titleHtml = `<h3 class="font-bold text-[#c084fc] flex items-center gap-2"><span class="text-xs px-1.5 py-0.5 rounded bg-[rgba(168,85,247,0.2)] text-[#d8b4fe] font-mono">ÖLÇÜM</span> ${envEsc(param)}</h3>`;
                        if (stepObj.measured_value != null && stepObj.measured_value !== '') {
                            bodyHtml = `<div class="mt-2 inline-flex items-center gap-2 text-xs font-bold text-[#d8b4fe] bg-[rgba(168,85,247,0.15)] border border-[#a855f7]/30 rounded px-2.5 py-1">
                                <span>Hedef / Değer: ${envEsc(String(stepObj.measured_value))} ${envEsc(stepObj.unit || '')}</span>
                            </div>`;
                        }
                    } else if (isSubstance) {
                        iconColor = 'bg-[#22c55e]';
                        iconHtml = '<span class="material-symbols-outlined text-[#0a2a26] text-[18px]">science</span>';
                        const subName = stepObj.substance_name || (stepObj.malzeme && stepObj.malzeme.name) || 'Madde';
                        const subType = stepObj.substance_type || 'Kimyasal';
                        titleHtml = `<h3 class="font-bold text-[#4ade80] flex items-center gap-2"><span class="text-xs px-1.5 py-0.5 rounded bg-[rgba(34,197,94,0.2)] text-[#4ade80] font-mono">MADDE EKLE</span> ${envEsc(subName)}</h3>`;
                        const amt = stepObj.amount != null ? stepObj.amount : (stepObj.malzeme && stepObj.malzeme.amount != null ? stepObj.malzeme.amount : '');
                        const unit = stepObj.unit || (stepObj.malzeme && stepObj.malzeme.unit) || '';
                        const durum = prosEnvDurumHtml(stepObj.env_id || (stepObj.malzeme && stepObj.malzeme.env_id));
                        bodyHtml = `<div class="mt-2 flex flex-wrap items-center gap-2 text-xs text-[#4ade80] bg-[rgba(34,197,94,0.08)] border border-[#22c55e]/30 rounded px-2 py-1">
                            <span>${envEsc(subType)} • ${envEsc(String(amt))} ${envEsc(unit)}</span>
                            ${durum ? `<span class="inline-flex items-center gap-1">${durum}</span>` : ''}
                        </div>`;
                        const desc = stepObj.aciklama || stepObj.description;
                        if (desc) {
                            bodyHtml += `<p class="text-xs text-[#b0b8d0] mt-1.5 italic whitespace-pre-wrap">${envEsc(desc)}</p>`;
                        }
                    } else {
                        // Action / general step
                        const mainText = stepObj ? (stepObj.text || stepObj.action || '') : a;
                        bodyHtml += `<p class="text-sm text-[#e2e8f8] mt-1 whitespace-pre-wrap">${envEsc(mainText)}</p>`;
                        if (stepObj && (stepObj.aciklama || stepObj.description)) {
                            bodyHtml += `<p class="text-xs text-[#6b7394] mt-1 italic whitespace-pre-wrap">${envEsc(stepObj.aciklama || stepObj.description)}</p>`;
                        }
                        if (stepObj && stepObj.malzeme && stepObj.malzeme.name) {
                            const m = stepObj.malzeme;
                            const durum = prosEnvDurumHtml(m.env_id);
                            bodyHtml += `<div class="mt-2 flex flex-wrap items-center gap-2 text-xs text-[#4fdbc8] bg-[rgba(79,219,200,0.07)] border border-[#4fdbc8]/25 rounded px-2 py-1">
                                <span class="material-symbols-outlined text-[14px] align-middle">science</span>
                                <span>${envEsc(m.name)}${m.amount != null && m.amount !== '' ? ' — ' + envEsc(String(m.amount)) + ' ' + envEsc(m.unit || '') : ''}</span>
                                ${durum ? `<span class="inline-flex items-center gap-1">${durum}</span>` : ''}
                            </div>`;
                        }
                    }
                    
                    const completedBadge = (stepObj && stepObj.completed_at)
                        ? `<div class="mt-2 inline-flex items-center gap-1.5 text-xs text-[#00bfa5] bg-[rgba(0,191,165,0.12)] border border-[#00bfa5]/40 px-2 py-0.5 rounded font-bold">
                            <span class="material-symbols-outlined text-[14px]">check_circle</span>
                            <span>Tamamlandı: ${envEsc(stepObj.completed_at)}</span>
                           </div>`
                        : '';

                    itemDiv.innerHTML = `
                        <!-- Icon -->
                        <div class="flex items-center justify-center w-8 h-8 rounded-full border-4 border-[#080e1e] ${iconColor} shadow shrink-0 md:order-1 md:group-odd:-translate-x-1/2 md:group-even:translate-x-1/2">
                            ${iconHtml}
                        </div>
                        <!-- Content -->
                        <div class="w-[calc(100%-3rem)] md:w-[calc(50%-2rem)] glass-panel p-4 rounded cyber-border">
                            ${titleHtml}
                            ${bodyHtml}
                            ${completedBadge}
                        </div>
                    `;
                    timeline.appendChild(itemDiv);
                });
            } else if (typeof data.adimlar === 'string' && data.adimlar.trim().length > 0) {
                const lines = data.adimlar.split(/\r?\n/).filter(l => l.trim().length > 0);
                lines.forEach((line, index) => {
                    const itemDiv = document.createElement('div');
                    itemDiv.className = "relative flex items-center justify-between md:justify-normal md:odd:flex-row-reverse group is-active";
                    itemDiv.innerHTML = `
                        <!-- Icon -->
                        <div class="flex items-center justify-center w-8 h-8 rounded-full border-4 border-[#080e1e] bg-[#4fdbc8] shadow shrink-0 md:order-1 md:group-odd:-translate-x-1/2 md:group-even:translate-x-1/2">
                            <span class="text-[#0a2a26] font-bold text-sm">${index + 1}</span>
                        </div>
                        <!-- Content -->
                        <div class="w-[calc(100%-3rem)] md:w-[calc(50%-2rem)] glass-panel p-4 rounded cyber-border">
                            <h3 class="font-bold text-[#4fdbc8]">Adım ${index + 1}</h3>
                            <p class="text-sm text-[#b0b8d0] mt-1 whitespace-pre-wrap">${envEsc(line)}</p>
                        </div>
                    `;
                    timeline.appendChild(itemDiv);
                });
            } else {
                timeline.innerHTML = '<p class="text-sm text-[#6b7394]">Henüz adım eklenmemiş.</p>';
            }
            
            toggleProsedurViewModal(true);
        }
        
        function addProsedurMalzemeRow(data = {}) {
            const container = document.getElementById('pros-malzemeler-container');
            const row = document.createElement('div');
            row.className = "mb-2 pros-malz-row border border-transparent rounded hover:border-[#1e2d4a]/40 transition-colors";

            row.innerHTML = `
                <div class="flex gap-2 items-center">
                    <div class="relative flex-1">
                        <input type="text" class="malz-name w-full bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="Malzeme adı" value="${envEsc(data.name || '')}" autocomplete="off">
                        ${prosAcDdHtml()}
                    </div>
                    <input type="text" class="malz-amount w-20 bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="Miktar" value="${envEsc(data.amount != null ? String(data.amount) : '')}">
                    <input type="text" list="pros-birim-datalist" class="malz-unit w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="Birim" value="${envEsc(data.unit || '')}" title="Derişim birimi (M/mM/µM/%w/v/%v/v) seçerseniz hazırlama hesabı açılır">
                    <button type="button" class="p-1.5 text-[#ff5451] bg-[rgba(255,84,81,0.1)] rounded hover:bg-[#ff5451] hover:text-white transition-colors" title="Sil">X</button>
                </div>
                <div class="pros-malz-ek hidden flex-wrap gap-2 items-center mt-1.5 pl-1 pr-1 pb-1.5 border-t border-dashed border-[#1e2d4a]">
                    <label class="text-[10px] text-[#6b7394] font-bold uppercase shrink-0" title="Molekül ağırlığı — molarite hesabı için gerekli">MW (g/mol)</label>
                    <input type="number" step="any" min="0" class="malz-mw w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1 text-xs text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="MW" value="${envEsc(data.mol_agirligi != null ? String(data.mol_agirligi) : '')}">
                    <label class="text-[10px] text-[#6b7394] font-bold uppercase shrink-0" title="Ne kadar hazırlayacaksınız?">Hacim (mL)</label>
                    <input type="number" step="any" min="0" class="malz-hacim w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1 text-xs text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="mL" value="${envEsc(data.hazirlama_hacmi_ml != null ? String(data.hazirlama_hacmi_ml) : '')}">
                    <span class="pros-malz-sonuc flex-1 min-w-0"></span>
                </div>
            `;
            row.querySelector('button').onclick = function() { this.parentElement.parentElement.remove(); };
            container.appendChild(row);
            const nameInput = row.querySelector('.malz-name');
            if (data.env_id) nameInput.dataset.envId = String(data.env_id);
            prosAcKur(nameInput, row.querySelector('.malz-unit'));

            // Derişim birimi seçilince MW/hacim paneli + canlı hesap
            const unitEl = row.querySelector('.malz-unit');
            const ek = row.querySelector('.pros-malz-ek');
            function ekGuncelle() {
                let acik = false;
                if (typeof prosDeresimBirimiMi === 'function') {
                    acik = prosDeresimBirimiMi(unitEl.value);
                }
                if (ek) ek.classList.toggle('hidden', !acik);
                prosMalzemeCanliHesap(row);
            }
            unitEl.addEventListener('input', ekGuncelle);
            unitEl.addEventListener('change', ekGuncelle);
            ['.malz-amount', '.malz-hacim', '.malz-mw'].forEach(sel => {
                const el = row.querySelector(sel);
                if (el) el.addEventListener('input', function() { prosMalzemeCanliHesap(row); });
            });
            ekGuncelle();
        }
        
        function addProsedurWaitRow(duration = "", unit = "dk", desc = "") {
            const container = document.getElementById('pros-adimlar-container');
            const row = document.createElement('div');
            row.className = "flex gap-2 items-start mb-2 pros-adim-row";
            row.dataset.type = "wait";
            
            row.innerHTML = `
                <span class="text-[#facc15] font-bold mt-2 adim-no w-6 text-center shrink-0"></span>
                <div class="flex-1 flex flex-col gap-2 bg-[rgba(250,204,21,0.05)] border border-[#facc15]/30 rounded p-2">
                    <div class="flex gap-2 items-center">
                        <span class="material-symbols-outlined text-[#facc15] text-[18px]">timer</span>
                        <span class="text-[#facc15] text-xs font-bold uppercase shrink-0">Bekleme Süresi:</span>
                        <input type="number" class="wait-duration w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#e2e8f8] focus:border-[#facc15] outline-none" placeholder="Süre" value="${envEsc(duration)}">
                        <select class="wait-unit w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#facc15] outline-none">
                            <option value="sn" ${unit === 'sn' ? 'selected' : ''}>sn</option>
                            <option value="dk" ${!unit || unit === 'dk' ? 'selected' : ''}>dk</option>
                            <option value="saat" ${unit === 'saat' ? 'selected' : ''}>saat</option>
                            <option value="gün" ${unit === 'gün' ? 'selected' : ''}>gün</option>
                        </select>
                    </div>
                    <input type="text" class="wait-desc w-full bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1 text-xs text-[#b0b8d0] focus:border-[#facc15] outline-none" placeholder="Açıklama / Not (opsiyonel)..." value="${envEsc(desc)}">
                </div>
                <button type="button" class="p-1.5 text-[#ff5451] bg-[rgba(255,84,81,0.1)] rounded hover:bg-[#ff5451] hover:text-white transition-colors mt-1" title="Sil">X</button>
            `;
            container.appendChild(row);
            updateAdimNumbers();
        }

        function addProsedurSubstanceRow(data = {}) {
            const container = document.getElementById('pros-adimlar-container');
            const row = document.createElement('div');
            row.className = "flex gap-2 items-start mb-2 pros-adim-row";
            row.dataset.type = "substance";

            const name = data.substance_name || (data.malzeme && data.malzeme.name) || data.name || "";
            const type = data.substance_type || "Kimyasal";
            const amount = data.amount != null ? data.amount : (data.malzeme && data.malzeme.amount != null ? data.malzeme.amount : "");
            const unit = data.unit || (data.malzeme && data.malzeme.unit) || "";
            const desc = data.aciklama || data.description || "";
            const env_id = data.env_id || (data.malzeme && data.malzeme.env_id) || "";

            row.innerHTML = `
                <span class="text-[#4ade80] font-bold mt-2 adim-no w-6 text-center shrink-0"></span>
                <div class="flex-1 flex flex-col gap-2 bg-[rgba(34,197,94,0.05)] border border-[#22c55e]/30 rounded p-2">
                    <div class="flex gap-2 items-center">
                        <span class="material-symbols-outlined text-[#4ade80] text-[18px]">science</span>
                        <span class="text-xs text-[#4ade80] font-bold uppercase shrink-0">Madde</span>
                        <select class="substance-type bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-xs text-[#e2e8f8] focus:border-[#22c55e] outline-none">
                            <option value="Kimyasal" ${type === 'Kimyasal' ? 'selected' : ''}>Kimyasal</option>
                            <option value="Biyolojik" ${type === 'Biyolojik' ? 'selected' : ''}>Biyolojik</option>
                        </select>
                        <div class="relative flex-1">
                            <input type="text" class="substance-name w-full bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#e2e8f8] focus:border-[#22c55e] outline-none" placeholder="Madde adı..." value="${envEsc(name)}" autocomplete="off">
                            ${prosAcDdHtml()}
                        </div>
                        <input type="text" class="substance-amount w-20 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#22c55e] outline-none" placeholder="Miktar" value="${envEsc(String(amount))}">
                        <input type="text" list="pros-birim-datalist" class="substance-unit w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#22c55e] outline-none" placeholder="Birim" value="${envEsc(unit)}">
                    </div>
                    <input type="text" class="substance-desc w-full bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1 text-xs text-[#b0b8d0] focus:border-[#22c55e] outline-none" placeholder="Açıklama / Not (opsiyonel)..." value="${envEsc(desc)}">
                </div>
                <button type="button" class="p-1.5 text-[#ff5451] bg-[rgba(255,84,81,0.1)] rounded hover:bg-[#ff5451] hover:text-white transition-colors mt-1" title="Sil">X</button>
            `;

            container.appendChild(row);
            const nameInput = row.querySelector('.substance-name');
            if (env_id) nameInput.dataset.envId = String(env_id);
            prosAcKur(nameInput, row.querySelector('.substance-unit'));

            updateAdimNumbers();
        }

        function addProsedurMeasurementRow(data = {}) {
            const container = document.getElementById('pros-adimlar-container');
            const row = document.createElement('div');
            row.className = "flex gap-2 items-start mb-2 pros-adim-row";
            row.dataset.type = "measurement";

            const desc = data.description || data.param || data.aciklama || "";
            const val = data.measured_value != null ? data.measured_value : (data.value != null ? data.value : (data.target_value != null ? data.target_value : ""));
            const unit = data.unit || "";

            row.innerHTML = `
                <span class="text-[#c084fc] font-bold mt-2 adim-no w-6 text-center shrink-0"></span>
                <div class="flex-1 flex flex-col gap-2 bg-[rgba(168,85,247,0.05)] border border-[#a855f7]/30 rounded p-2">
                    <div class="flex gap-2 items-center">
                        <span class="material-symbols-outlined text-[#c084fc] text-[18px]">straighten</span>
                        <span class="text-xs text-[#c084fc] font-bold uppercase shrink-0">Ölçüm</span>
                        <input type="text" class="measurement-desc flex-1 bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#e2e8f8] focus:border-[#a855f7] outline-none" placeholder="Ölçüm parametresi / açıklaması (örn: pH, Sıcaklık)..." value="${envEsc(desc)}">
                        <input type="text" class="measurement-value w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#a855f7] outline-none" placeholder="Hedef / Değer" value="${envEsc(String(val))}">
                        <input type="text" list="pros-olcum-birim-datalist" class="measurement-unit w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#a855f7] outline-none" placeholder="Birim" value="${envEsc(unit)}">
                    </div>
                </div>
                <button type="button" class="p-1.5 text-[#ff5451] bg-[rgba(255,84,81,0.1)] rounded hover:bg-[#ff5451] hover:text-white transition-colors mt-1" title="Sil">X</button>
            `;

            container.appendChild(row);
            updateAdimNumbers();
        }
        
        function addProsedurAdimRow(data = "") {
            if (typeof data !== 'object' || data === null) data = { text: String(data || '') };
            const container = document.getElementById('pros-adimlar-container');
            const row = document.createElement('div');
            row.className = "flex gap-2 items-start mb-2 pros-adim-row";
            row.dataset.type = "step";

            const malz = data.malzeme || null;

            const main = document.createElement('div');
            main.className = "flex-1 flex flex-col gap-2 bg-[rgba(79,219,200,0.03)] border border-[#1e2d4a] rounded p-2";

            const textarea = document.createElement('textarea');
            textarea.className = "adim-text w-full bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-2 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none resize-y min-h-[60px]";
            textarea.placeholder = "Adım detayını giriniz...";
            textarea.value = data.text || data.action || "";

            const aciklama = document.createElement('input');
            aciklama.type = "text";
            aciklama.className = "adim-aciklama w-full bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#b0b8d0] focus:border-[#4fdbc8] outline-none";
            aciklama.placeholder = "Açıklama (opsiyonel)...";
            aciklama.value = data.aciklama || data.description || "";

            const malzRow = document.createElement('div');
            malzRow.className = "flex gap-2 items-center";
            malzRow.innerHTML = `
                <span class="text-xs text-[#6b7394] font-bold uppercase shrink-0">Malzeme</span>
                <div class="relative flex-1">
                    <input type="text" class="adim-malz-name w-full bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="Malzeme adı (opsiyonel)..." value="${envEsc(malz ? (malz.name || '') : '')}" autocomplete="off">
                    ${prosAcDdHtml()}
                </div>
                <input type="text" class="adim-malz-amount w-16 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="Miktar" value="${envEsc(malz && malz.amount != null ? String(malz.amount) : '')}">
                <input type="text" list="pros-birim-datalist" class="adim-malz-unit w-20 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="Birim" value="${envEsc(malz ? (malz.unit || '') : '')}">
            `;

            main.appendChild(textarea);
            main.appendChild(aciklama);
            main.appendChild(malzRow);

            const btn = document.createElement('button');
            btn.type = "button";
            btn.className = "p-1.5 text-[#ff5451] bg-[rgba(255,84,81,0.1)] rounded hover:bg-[#ff5451] hover:text-white transition-colors mt-1";
            btn.title = "Sil";
            btn.innerText = "X";
            btn.onclick = function() { this.parentElement.remove(); updateAdimNumbers(); };

            const span = document.createElement('span');
            span.className = "text-[#4fdbc8] font-bold mt-2 adim-no w-6 text-center shrink-0";
            span.innerText = (container.children.length + 1) + ".";

            row.appendChild(span);
            row.appendChild(main);
            row.appendChild(btn);

            container.appendChild(row);

            const malzNameInput = malzRow.querySelector('.adim-malz-name');
            if (malz && malz.env_id) malzNameInput.dataset.envId = String(malz.env_id);
            prosAcKur(malzNameInput, malzRow.querySelector('.adim-malz-unit'));

            updateAdimNumbers();
        }
        
        function updateAdimNumbers() {
            const container = document.getElementById('pros-adimlar-container');
            if (!container) return;
            const rows = Array.from(container.children);
            const total = rows.length;

            rows.forEach((row, index) => {
                const noSpan = row.querySelector('.adim-no');
                if (noSpan) noSpan.innerText = (index + 1) + ".";

                // Reorder buton grubu (Yukarı, Aşağı, Sil)
                let btnGroup = row.querySelector('.pros-adim-actions');
                if (!btnGroup) {
                    btnGroup = document.createElement('div');
                    btnGroup.className = 'pros-adim-actions flex flex-col gap-1 items-center shrink-0 mt-1';
                    
                    const upBtn = document.createElement('button');
                    upBtn.type = 'button';
                    upBtn.className = 'p-1 text-[#4fdbc8] bg-[rgba(79,219,200,0.1)] hover:bg-[#4fdbc8] hover:text-[#080e1e] rounded text-[11px] leading-none transition-colors btn-up';
                    upBtn.title = 'Yukarı Taşı';
                    upBtn.innerHTML = '▲';
                    upBtn.onclick = function() {
                        const prev = row.previousElementSibling;
                        if (prev) {
                            container.insertBefore(row, prev);
                            updateAdimNumbers();
                        }
                    };

                    const downBtn = document.createElement('button');
                    downBtn.type = 'button';
                    downBtn.className = 'p-1 text-[#4fdbc8] bg-[rgba(79,219,200,0.1)] hover:bg-[#4fdbc8] hover:text-[#080e1e] rounded text-[11px] leading-none transition-colors btn-down';
                    downBtn.title = 'Aşağı Taşı';
                    downBtn.innerHTML = '▼';
                    downBtn.onclick = function() {
                        const next = row.nextElementSibling;
                        if (next) {
                            container.insertBefore(next, row);
                            updateAdimNumbers();
                        }
                    };

                    const delBtn = document.createElement('button');
                    delBtn.type = 'button';
                    delBtn.className = 'p-1 text-[#ff5451] bg-[rgba(255,84,81,0.1)] hover:bg-[#ff5451] hover:text-white rounded text-[11px] leading-none transition-colors btn-del';
                    delBtn.title = 'Sil';
                    delBtn.innerHTML = '✕';
                    delBtn.onclick = function() {
                        row.remove();
                        updateAdimNumbers();
                    };

                    btnGroup.appendChild(upBtn);
                    btnGroup.appendChild(downBtn);
                    btnGroup.appendChild(delBtn);

                    // Eski tekil sil butonunu kaldır ve grubunu ekle
                    const oldDel = row.querySelector('button[title="Sil"]');
                    if (oldDel) oldDel.remove();
                    row.appendChild(btnGroup);
                } else {
                    const up = btnGroup.querySelector('.btn-up');
                    const down = btnGroup.querySelector('.btn-down');
                    if (up) up.disabled = index === 0;
                    if (down) down.disabled = index === total - 1;
                    if (up) up.style.opacity = index === 0 ? '0.3' : '1';
                    if (down) down.style.opacity = index === total - 1 ? '0.3' : '1';
                }
            });
        }
        
        function submitProsedur() {
            if(!pyBackend) return;
            const ad = document.getElementById('pros-ad').value.trim();
            const original_ad = document.getElementById('pros-original-ad').value.trim();
            const bagli_deney_id = document.getElementById('pros-bagli-deney-id').value.trim();
            const idEl = document.getElementById('pros-id');
            const prosId = (idEl && idEl.value.trim()) ? idEl.value.trim() : null;
            
            if(!ad) {
                showModernAlert('Eksik Alan', 'Lütfen prosedür adı girin.', 'warning');
                return;
            }
            
            const malzemeler = [];
            document.querySelectorAll('.pros-malz-row').forEach(row => {
                const nameEl = row.querySelector('.malz-name');
                const name = nameEl.value.trim();
                const amount = row.querySelector('.malz-amount').value.trim();
                const unit = row.querySelector('.malz-unit').value.trim();
                if(name) {
                    const env_id = nameEl.dataset.envId || null;
                    // Çözelti hazırlama alanları (derişim birimlerinde anlamlı)
                    const mwEl = row.querySelector('.malz-mw');
                    const hacimEl = row.querySelector('.malz-hacim');
                    const mol_agirligi = mwEl ? envSayi(mwEl.value, null) : null;
                    const hazirlama_hacmi_ml = hacimEl ? envSayi(hacimEl.value, null) : null;
                    const derisim_birimi = (typeof prosDeresimBirimiMi === 'function' && prosDeresimBirimiMi(unit)) ? unit : '';
                    malzemeler.push({name, amount, unit, env_id, derisim_birimi, hazirlama_hacmi_ml, mol_agirligi});
                }
            });
            
            const adimlar = [];
            const protocol_steps = [];
            const plainTextAdimlar = [];

            document.querySelectorAll('.pros-adim-row').forEach(row => {
                const type = row.dataset.type;
                if (type === 'wait') {
                    const duration = row.querySelector('.wait-duration').value.trim();
                    const unit = row.querySelector('.wait-unit').value;
                    const descEl = row.querySelector('.wait-desc');
                    const desc = descEl ? descEl.value.trim() : '';
                    if(duration) {
                        adimlar.push({ type: 'wait', duration: duration, unit: unit, aciklama: desc });
                        let sec = parseFloat(duration) || 0;
                        if (unit === 'dk') sec *= 60;
                        else if (unit === 'saat') sec *= 3600;
                        else if (unit === 'gün') sec *= 86400;
                        protocol_steps.push({
                            type: 'WAIT',
                            duration_seconds: Math.round(sec),
                            description: desc || ('Bekleme: ' + duration + ' ' + unit)
                        });
                        plainTextAdimlar.push(`[Bekleme Süresi: ${duration} ${unit}${desc ? ' - ' + desc : ''}]`);
                    }
                } else if (type === 'substance') {
                    const nameEl = row.querySelector('.substance-name');
                    const name = nameEl ? nameEl.value.trim() : '';
                    const subType = row.querySelector('.substance-type') ? row.querySelector('.substance-type').value : 'Kimyasal';
                    const amount = row.querySelector('.substance-amount') ? row.querySelector('.substance-amount').value.trim() : '';
                    const unit = row.querySelector('.substance-unit') ? row.querySelector('.substance-unit').value.trim() : '';
                    const descEl = row.querySelector('.substance-desc');
                    const desc = descEl ? descEl.value.trim() : '';
                    const env_id = (nameEl && nameEl.dataset.envId) || null;

                    if (name) {
                        const subObj = {
                            type: 'substance',
                            substance_name: name,
                            substance_type: subType,
                            amount: amount,
                            unit: unit,
                            aciklama: desc,
                            env_id: env_id,
                            malzeme: { name: name, amount: amount, unit: unit, env_id: env_id }
                        };
                        adimlar.push(subObj);
                        protocol_steps.push({
                            type: 'ADD_SUBSTANCE',
                            substance_name: name,
                            substance_type: (subType === 'Biyolojik' ? 'BIOLOGICAL' : 'LIQUID'),
                            amount: amount,
                            unit: unit,
                            description: desc
                        });
                        plainTextAdimlar.push(`[Madde Ekleme: ${name} (${subType}) ${amount} ${unit}${desc ? ' - ' + desc : ''}]`);

                        // Top malzeme listesine otomatik ekle
                        const varMi = malzemeler.some(m => (m.name || '').toLowerCase() === name.toLowerCase());
                        if (!varMi) {
                            malzemeler.push({ name: name, amount: amount, unit: unit, env_id: env_id });
                        }
                    }
                } else if (type === 'measurement') {
                    const descEl = row.querySelector('.measurement-desc');
                    const desc = descEl ? descEl.value.trim() : '';
                    const valEl = row.querySelector('.measurement-value');
                    const val = valEl ? valEl.value.trim() : '';
                    const unitEl = row.querySelector('.measurement-unit');
                    const unit = unitEl ? unitEl.value.trim() : '';

                    if (desc || val) {
                        adimlar.push({
                            type: 'measurement',
                            description: desc,
                            measured_value: val,
                            unit: unit
                        });
                        protocol_steps.push({
                            type: 'MEASUREMENT',
                            description: desc,
                            measured_value: val,
                            unit: unit
                        });
                        plainTextAdimlar.push(`[Ölçüm: ${desc} ${val} ${unit}]`.trim());
                    }
                } else {
                    const textEl = row.querySelector('.adim-text');
                    const text = textEl ? textEl.value.trim() : '';
                    if(text) {
                        const step = { type: 'step', text: text };
                        const aciklamaEl = row.querySelector('.adim-aciklama');
                        const aciklama = aciklamaEl ? aciklamaEl.value.trim() : '';
                        if(aciklama) step.aciklama = aciklama;
                        const mEl = row.querySelector('.adim-malz-name');
                        const mName = mEl ? mEl.value.trim() : '';
                        if(mName) {
                            step.malzeme = {
                                name: mName,
                                amount: row.querySelector('.adim-malz-amount').value.trim(),
                                unit: row.querySelector('.adim-malz-unit').value.trim(),
                                env_id: mEl.dataset.envId || null
                            };
                        }
                        adimlar.push(step);
                        protocol_steps.push({
                            type: 'ACTION',
                            action: text,
                            description: aciklama
                        });
                        plainTextAdimlar.push(text);
                    }
                }
            });
            
            const data = {
                ad: ad,
                original_ad: original_ad,
                bagli_deney_id: bagli_deney_id || null,
                malzemeler: malzemeler,
                adimlar: adimlar,
                protocol_steps: protocol_steps,
                icerik: plainTextAdimlar.join('\\n'),
                son_guncelleme: new Date().toISOString().split('T')[0]
            };
            if (prosId) {
                data.id = prosId;
            }
            
            pyBackend.save_prosedur_html(JSON.stringify(data));
            toggleProsedurModal(false);
        }

        function prosSureToMs(duration, unit) {
            const n = envSayi(duration, 0);
            if (!(n > 0)) return 0;
            const k = String(unit || 'dk').trim().toLocaleLowerCase('tr');
            if (k === 'sn') return Math.round(n * 1000);
            if (k === 'saat') return Math.round(n * 3600000);
            if (k === 'gün' || k === 'gun') return Math.round(n * 86400000);
            return Math.round(n * 60000);
        }

        function prosDurumKontrol(malzemeler) {
            const sorunlu = [];
            const gorulen = {};
            const liste = Array.isArray(malzemeler) ? malzemeler : [];
            for (let i = 0; i < liste.length; i++) {
                const m = liste[i];
                if (!m || !m.env_id) continue;
                const key = String(m.env_id);
                if (gorulen[key]) continue;
                gorulen[key] = true;
                const kayit = prosEnvBul(m.env_id);
                if (!kayit) continue;
                const miktar = envSayi(kayit.miktar, 0);
                const esik = envSayi(kayit.uyari_esigi, 0);
                const ad = m.name || kayit.ad || key;
                if (miktar <= 0) {
                    sorunlu.push({ ad: ad, durum: 'bitti', detay: ad + ': envanterde bitti' });
                } else if (esik > 0 && miktar <= esik) {
                    sorunlu.push({ ad: ad, durum: 'azaldi', detay: ad + ': envanterde azaldı (' + envGosterSayi(miktar) + ' ' + (kayit.birim || '') + ')' });
                }
            }
            return sorunlu;
        }

        function prosAdimMalzemeleri(kayit) {
            const out = (kayit.malzemeler || []).slice();
            const adimlar = kayit.adimlar || kayit.protocol_steps || [];
            for (let i = 0; i < adimlar.length; i++) {
                const a = adimlar[i];
                if (a && typeof a === 'object') {
                    if (a.malzeme && a.malzeme.env_id) {
                        out.push(a.malzeme);
                    } else if (a.substance_name) {
                        out.push({
                            name: a.substance_name,
                            amount: a.amount,
                            unit: a.unit,
                            env_id: a.env_id || null
                        });
                    }
                }
            }
            return out;
        }

        function prosDusecekMalzemeler(kopya) {
            const kaynak = prosAdimMalzemeleri(kopya || {});
            const adimlar = (kopya && Array.isArray(kopya.adimlar)) ? kopya.adimlar : [];
            for (let i = 0; i < adimlar.length; i++) {
                const a = adimlar[i];
                if (a && typeof a === 'object' && a.malzeme && !a.malzeme.env_id && a.malzeme.name) {
                    kaynak.push(a.malzeme);
                }
            }
            const gorulen = {};
            const out = [];
            for (let i = 0; i < kaynak.length; i++) {
                const m = kaynak[i];
                if (!m) continue;
                const eid = m.env_id ? String(m.env_id).trim() : '';
                const ad = m.name ? String(m.name).trim().toLocaleLowerCase('tr') : '';
                if (!eid && !ad) continue;
                const keys = [];
                if (eid) keys.push('e:' + eid);
                if (ad) keys.push('a:' + ad);
                let tekrar = false;
                for (let j = 0; j < keys.length; j++) {
                    if (gorulen[keys[j]]) { tekrar = true; break; }
                }
                if (tekrar) continue;
                for (let j = 0; j < keys.length; j++) gorulen[keys[j]] = true;
                out.push(m);
            }
            return out;
        }

        function prosToastKonteyner() {
            let c = document.getElementById('pros-toast-container');
            if (!c) {
                c = document.createElement('div');
                c.id = 'pros-toast-container';
                c.className = 'fixed top-20 right-4 z-[95] flex flex-col gap-2 w-80 pointer-events-none';
                document.body.appendChild(c);
            }
            return c;
        }

        function prosToastGoster(metin) {
            const container = prosToastKonteyner();
            const toast = document.createElement('div');
            toast.className = 'glass-panel-2 border border-[#4fdbc8]/50 rounded-lg p-3 shadow-[0_0_20px_rgba(79,219,200,0.15)] pointer-events-auto flex gap-2 items-start';
            toast.setAttribute('role', 'alert');
            toast.innerHTML =
                '<span class="material-symbols-outlined text-[#4fdbc8] text-[20px] shrink-0">notifications_active</span>' +
                '<span class="flex-1 text-sm text-[#e2e8f8] leading-snug">' + envEsc(metin) + '</span>';
            const kapat = document.createElement('button');
            kapat.className = 'shrink-0 px-2 py-1 bg-[#1e2d4a] text-[#b0b8d0] hover:text-white transition-colors rounded text-xs font-bold border-none cursor-pointer';
            kapat.innerText = 'Kapat';
            kapat.onclick = function() {
                if (toast.parentNode) toast.parentNode.removeChild(toast);
            };
            toast.appendChild(kapat);
            container.appendChild(toast);
            setTimeout(function() {
                if (toast.parentNode) toast.parentNode.removeChild(toast);
            }, 6000);
        }

        function prosAlarmCal() {
            try {
                const AC = window.AudioContext || window.webkitAudioContext;
                if (AC) {
                    if (!window.__prosAudioCtx) window.__prosAudioCtx = new AC();
                    const ctx = window.__prosAudioCtx;
                    if (ctx.state === 'suspended') ctx.resume();
                    const tonlar = [880, 1100, 1320];
                    const bas = ctx.currentTime + 0.05;
                    tonlar.forEach(function(f, i) {
                        const osc = ctx.createOscillator();
                        const gain = ctx.createGain();
                        osc.type = 'sine';
                        osc.frequency.value = f;
                        const t = bas + i * 0.45;
                        gain.gain.setValueAtTime(0.0001, t);
                        gain.gain.exponentialRampToValueAtTime(0.35, t + 0.03);
                        gain.gain.exponentialRampToValueAtTime(0.0001, t + 0.4);
                        osc.connect(gain);
                        gain.connect(ctx.destination);
                        osc.start(t);
                        osc.stop(t + 0.45);
                    });
                }
            } catch (e) { }
            try {
                if (window.Notification && Notification.permission === 'granted') {
                    new Notification('LabMate', { body: 'Bekleme süresi tamamlandı.' });
                }
            } catch (e) { }
        }

        // Eski: modalı doğrudan ele geçiriyordu → açık bir onayın üzerine gelen
        // bildirim Evet/Hayır butonlarını siliyordu (cevap hiç gitmiyordu, donma).
        // Artık kuyruklu ortak mesaj kutusuna devredilir; sıra ile gösterilir.
        function prosCokluOnay(baslik, mesaj, butonlar, callback) {
            const temel = 'px-4 py-2 transition-colors rounded text-sm font-bold border-none outline-none cursor-pointer ';
            const liste = (butonlar || []).map(function (b) {
                return {
                    text: b.metin,
                    value: b.deger,
                    className: temel + (b.sinif || 'bg-[#1e2d4a] text-[#b0b8d0] hover:text-white')
                };
            });
            showCustomButtons(baslik, mesaj, liste, callback);
        }

        function prosBaslatTikla() {
            const kayit = window.__prosAktif;
            if (!kayit) return;
            prosGuncellemeSorusu(kayit);
        }

        function prosRunOncesiKontrol(kopya, devamCb) {
            const sorunlar = prosDurumKontrol(prosAdimMalzemeleri(kopya));
            if (sorunlar.length === 0) {
                devamCb();
                return;
            }
            const satirlar = sorunlar.map(s => '• ' + envEsc(s.detay)).join('<br>');
            prosCokluOnay(
                'Envanter Uyarısı',
                'Şu malzemeler envanterde bitmiş/az:<br>' + satirlar + '<br><br>Yine de başlatılsın mı?',
                [
                    { metin: 'Hayır', deger: false },
                    { metin: 'Evet, Başlat', deger: true, sinif: 'bg-[#ff5451] text-white hover:brightness-110' }
                ],
                function(devam) {
                    if (devam) devamCb();
                }
            );
        }

        function prosGuncellemeSorusu(kayit) {
            prosCokluOnay(
                'Güncelleme',
                'Güncelleme yapmak ister misiniz?',
                [
                    { metin: 'Hayır', deger: false },
                    { metin: 'Evet', deger: true, sinif: 'bg-[#4fdbc8] text-[#0a2a26] hover:brightness-110' }
                ],
                function(guncelle) {
                    if (!guncelle) {
                        prosRunOncesiKontrol(kayit, function() {
                            prosRunBaslat(JSON.parse(JSON.stringify(kayit)));
                        });
                        return;
                    }
                    prosGuncelleEkrani(kayit, function(guncel) {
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
                                    kalici.original_ad = kayit.ad;
                                    kalici.son_guncelleme = new Date().toISOString().split('T')[0];
                                    kalici.icerik = prosIcerikUret(kalici.adimlar);
                                    if (window.pyBackend && pyBackend.save_prosedur_html) {
                                        pyBackend.save_prosedur_html(JSON.stringify(kalici));
                                    }
                                }
                                prosRunOncesiKontrol(guncel, function() {
                                    prosRunBaslat(guncel);
                                });
                            }
                        );
                    });
                }
            );
        }

        function prosIcerikUret(adimlar) {
            const parcalar = [];
            (adimlar || []).forEach(function(a) {
                if (typeof a === 'string') {
                    parcalar.push(a);
                } else if (a) {
                    const t = (a.type || '').toLowerCase();
                    if (t === 'wait') {
                        const dur = a.duration || (a.duration_seconds ? (a.duration_seconds >= 60 ? Math.round(a.duration_seconds/60) : a.duration_seconds) : '');
                        const un = a.unit || (a.duration_seconds && a.duration_seconds < 60 ? 'sn' : 'dk');
                        const desc = a.aciklama || a.description || '';
                        parcalar.push('[Bekleme Süresi: ' + dur + ' ' + un + (desc ? ' - ' + desc : '') + ']');
                    } else if (t === 'substance' || t === 'add_substance' || a.substance_name) {
                        const name = a.substance_name || (a.malzeme && a.malzeme.name) || '';
                        const amt = a.amount != null ? a.amount : (a.malzeme && a.malzeme.amount != null ? a.malzeme.amount : '');
                        const un = a.unit || (a.malzeme && a.malzeme.unit) || '';
                        const desc = a.aciklama || a.description || '';
                        parcalar.push('[Madde Ekleme: ' + name + ' ' + amt + ' ' + un + (desc ? ' - ' + desc : '') + ']');
                    } else if (t === 'measurement' || a.measured_value != null) {
                        const desc = a.description || a.param || a.aciklama || 'Ölçüm';
                        const val = a.measured_value != null ? a.measured_value : (a.value != null ? a.value : '');
                        const un = a.unit || '';
                        parcalar.push('[Ölçüm: ' + desc + ' ' + val + ' ' + un + ']');
                    } else if (a.text) {
                        parcalar.push(a.text);
                    } else if (a.action) {
                        parcalar.push(a.action);
                    }
                }
            });
            return parcalar.join('\n');
        }

        let prosGuncDonus = null;
        let prosGuncTemel = null;

        function prosGuncelleEkrani(prosedur, geriDonus) {
            prosGuncDonus = geriDonus;
            prosGuncTemel = prosedur;
            window.__prosAktif = prosedur;
            const malzC = document.getElementById('pros-gunc-malzemeler');
            const adimC = document.getElementById('pros-gunc-adimlar');
            malzC.innerHTML = '';
            adimC.innerHTML = '';
            const malzemeler = prosedur.malzemeler || [];
            if (malzemeler.length === 0) {
                prosGuncMalzemeSatir({}, malzC);
            } else {
                malzemeler.forEach(function(m) { prosGuncMalzemeSatir(m || {}, malzC); });
            }
            const adimlar = prosedur.adimlar || [];
            if (adimlar.length === 0) {
                adimC.innerHTML = '<p class="text-sm text-[#6b7394]">Adım yok. Bekleme ekleyebilirsiniz.</p>';
            } else {
                adimlar.forEach(function(a, i) {
                    if (typeof a === 'string') {
                        prosGuncAdimSatir({ type: 'step', text: a }, i, adimC);
                    } else if (a && a.type === 'wait') {
                        prosGuncWaitSatir(a, adimC);
                    } else if (a && a.type === 'step') {
                        prosGuncAdimSatir(a, i, adimC);
                    }
                });
            }
            document.getElementById('pros-guncelleme-modal').classList.remove('hidden');
        }

        function prosGuncMalzemeSatir(data, container) {
            const row = document.createElement('div');
            row.className = 'flex gap-2 items-center mb-2 pros-gunc-malz-row';
            row.innerHTML = `
                <div class="relative flex-1">
                    <input type="text" class="malz-name w-full bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="Malzeme adı" value="${envEsc(data.name || '')}" autocomplete="off">
                    ${prosAcDdHtml()}
                </div>
                <input type="text" class="malz-amount w-20 bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none" placeholder="Miktar" value="${envEsc(data.amount != null ? String(data.amount) : '')}">
                <select class="malz-unit w-20 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#4fdbc8] outline-none">
                    ${prosBirimSecenekHtml(data.unit)}
                </select>
                <button class="p-1.5 text-[#ff5451] bg-[rgba(255,84,81,0.1)] rounded hover:bg-[#ff5451] hover:text-white transition-colors" title="Sil">X</button>
            `;
            row.querySelector('button').onclick = function() { this.parentElement.remove(); };
            container.appendChild(row);
            const nameInput = row.querySelector('.malz-name');
            if (data.env_id) nameInput.dataset.envId = String(data.env_id);
            prosAcKur(nameInput, row.querySelector('.malz-unit'));
        }

        function prosGuncMalzemeEkle() {
            const c = document.getElementById('pros-gunc-malzemeler');
            prosGuncMalzemeSatir({}, c);
        }

        function prosGuncWaitSatir(data, container) {
            const row = document.createElement('div');
            row.className = 'flex gap-2 items-center mb-2 pros-gunc-adim-row';
            row.dataset.type = 'wait';
            row.innerHTML = `
                <span class="text-[#facc15] font-bold mt-2 w-6 text-center material-symbols-outlined text-[20px]">timer</span>
                <div class="flex-1 flex gap-2 items-center bg-[rgba(250,204,21,0.05)] border border-[#facc15]/30 rounded p-2">
                    <span class="text-[#facc15] text-sm font-bold ml-1">Bekleme:</span>
                    <input type="number" class="wait-duration w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-3 py-1.5 text-sm text-[#e2e8f8] focus:border-[#facc15] outline-none" placeholder="Süre" value="${envEsc(data.duration != null ? String(data.duration) : '')}">
                    <select class="wait-unit w-24 bg-[#111a30] border border-[#1e2d4a] rounded px-2 py-1.5 text-sm text-[#e2e8f8] focus:border-[#facc15] outline-none">
                        <option value="sn" ${data.unit === 'sn' ? 'selected' : ''}>sn</option>
                        <option value="dk" ${!data.unit || data.unit === 'dk' ? 'selected' : ''}>dk</option>
                        <option value="saat" ${data.unit === 'saat' ? 'selected' : ''}>saat</option>
                        <option value="gün" ${data.unit === 'gün' ? 'selected' : ''}>gün</option>
                    </select>
                </div>
                <button class="p-1.5 text-[#ff5451] bg-[rgba(255,84,81,0.1)] rounded hover:bg-[#ff5451] hover:text-white transition-colors" title="Sil">X</button>
            `;
            row.querySelector('button').onclick = function() { this.parentElement.remove(); };
            const bos = container.querySelector('.pros-gunc-bos');
            if (bos) bos.remove();
            container.appendChild(row);
        }

        function prosGuncAdimSatir(data, index, container) {
            const row = document.createElement('div');
            row.className = 'flex gap-2 items-start mb-2 pros-gunc-adim-row';
            row.dataset.type = 'step';
            row.dataset.text = data.text || '';
            row.dataset.aciklama = data.aciklama || '';
            row.dataset.malzeme = data.malzeme ? JSON.stringify(data.malzeme) : '';
            row.innerHTML = `
                <span class="text-[#4fdbc8] font-bold mt-2 w-6 text-center shrink-0">${index + 1}.</span>
                <div class="flex-1 bg-[rgba(79,219,200,0.03)] border border-[#1e2d4a] rounded p-3">
                    <p class="text-sm text-[#e2e8f8] whitespace-pre-wrap">${envEsc(data.text || '')}</p>
                    ${data.aciklama ? '<p class="text-xs text-[#6b7394] mt-1 italic">' + envEsc(data.aciklama) + '</p>' : ''}
                    ${data.malzeme && data.malzeme.name ? '<span class="inline-block mt-2 text-xs text-[#4fdbc8] bg-[rgba(79,219,200,0.07)] border border-[#4fdbc8]/25 rounded px-2 py-1">' + envEsc(data.malzeme.name) + '</span>' : ''}
                </div>
            `;
            container.appendChild(row);
        }

        function prosGuncWaitEkle() {
            const c = document.getElementById('pros-gunc-adimlar');
            const bos = c.querySelector('.pros-gunc-bos');
            if (bos) bos.remove();
            prosGuncWaitSatir({ type: 'wait', duration: '', unit: 'dk' }, c);
        }

        function prosGuncelleIptal() {
            document.getElementById('pros-guncelleme-modal').classList.add('hidden');
            const cb = prosGuncDonus;
            prosGuncDonus = null;
            prosGuncTemel = null;
            if (cb) cb(null);
        }

        function prosGuncelleUygula() {
            const temel = prosGuncTemel || window.__prosAktif || {};
            const malzemeler = [];
            document.querySelectorAll('#pros-gunc-malzemeler .pros-gunc-malz-row').forEach(function(row) {
                const nameEl = row.querySelector('.malz-name');
                const name = nameEl.value.trim();
                if (!name) return;
                malzemeler.push({
                    name: name,
                    amount: row.querySelector('.malz-amount').value.trim(),
                    unit: row.querySelector('.malz-unit').value,
                    env_id: nameEl.dataset.envId || null
                });
            });
            const adimlar = [];
            document.querySelectorAll('#pros-gunc-adimlar .pros-gunc-adim-row').forEach(function(row) {
                if (row.dataset.type === 'wait') {
                    const duration = row.querySelector('.wait-duration').value.trim();
                    if (duration) {
                        adimlar.push({ type: 'wait', duration: duration, unit: row.querySelector('.wait-unit').value });
                    }
                } else {
                    const step = { type: 'step', text: row.dataset.text || '' };
                    if (row.dataset.aciklama) step.aciklama = row.dataset.aciklama;
                    if (row.dataset.malzeme) {
                        try { step.malzeme = JSON.parse(row.dataset.malzeme); } catch (e) { }
                    }
                    adimlar.push(step);
                }
            });
            const guncel = {
                ad: temel.ad,
                original_ad: temel.original_ad,
                bagli_deney_id: temel.bagli_deney_id || null,
                malzemeler: malzemeler,
                adimlar: adimlar,
                icerik: temel.icerik,
                son_guncelleme: temel.son_guncelleme
            };
            document.getElementById('pros-guncelleme-modal').classList.add('hidden');
            const cb = prosGuncDonus;
            prosGuncDonus = null;
            prosGuncTemel = null;
            if (cb) cb(guncel);
        }

        const prosRun = { kopya: null, aktif: 0, tamamlanan: [], timer: null, bitisTs: 0, toplamMs: 0, sayacMetin: '', pid: '' };

        function prosRunAdimMetni(a) {
            if (typeof a === 'string') return a;
            if (!a) return '';
            const t = (a.type || '').toLowerCase();
            if (t === 'wait') {
                const dur = a.duration || (a.duration_seconds ? (a.duration_seconds >= 60 ? Math.round(a.duration_seconds/60) : a.duration_seconds) : '');
                const un = a.unit || (a.duration_seconds && a.duration_seconds < 60 ? 'sn' : 'dk');
                const desc = a.aciklama || a.description;
                return 'Bekleme: ' + dur + ' ' + un + (desc ? ' (' + desc + ')' : '');
            }
            if (t === 'substance' || t === 'add_substance' || a.substance_name) {
                const name = a.substance_name || (a.malzeme && a.malzeme.name) || '';
                const amt = a.amount != null ? a.amount : (a.malzeme && a.malzeme.amount != null ? a.malzeme.amount : '');
                const un = a.unit || (a.malzeme && a.malzeme.unit) || '';
                const desc = a.aciklama || a.description;
                return 'Madde Ekle: ' + name + (amt !== '' ? ' (' + amt + ' ' + un + ')' : '') + (desc ? ' - ' + desc : '');
            }
            if (t === 'measurement' || (a.measured_value != null && !a.duration)) {
                const desc = a.description || a.param || a.aciklama || 'Ölçüm';
                const val = a.measured_value != null ? a.measured_value : (a.value != null ? a.value : '');
                const un = a.unit || '';
                return 'Ölçüm: ' + desc + (val !== '' ? ' [Hedef: ' + val + ' ' + un + ']' : '');
            }
            return a.text || a.action || '';
        }

        function prosRunKapat() {
            if (prosRun.timer) {
                clearInterval(prosRun.timer);
                prosRun.timer = null;
            }
            document.getElementById('run-pros-modal').classList.add('hidden');
            prosRun.kopya = null;
            prosRun.tamamlanan = [];
            prosRun.aktif = 0;
            prosRun.pid = '';
        }

        function prosRunBaslat(kopya) {
            if (prosRun.timer) {
                clearInterval(prosRun.timer);
                prosRun.timer = null;
            }
            prosRun.pid = String((window.currentProjectData && window.currentProjectData.active_pid) || '');
            const raw = (kopya.adimlar && kopya.adimlar.length > 0) ? kopya.adimlar : (kopya.protocol_steps || []);
            const adimlar = raw.map(function(a) {
                if (typeof a === 'string') return { type: 'step', text: a };
                return a;
            }).filter(function(a) {
                if (!a) return false;
                const t = (a.type || '').toLowerCase();
                return t === 'wait' || t === 'substance' || t === 'add_substance' || t === 'measurement' || a.substance_name || a.measured_value != null || a.text || a.action;
            });
            prosRun.kopya = kopya;
            prosRun.kopya.adimlar = adimlar;
            prosRun.aktif = 0;
            prosRun.tamamlanan = [];
            document.getElementById('run-pros-ad').innerText = (kopya.ad || 'Prosedür') + ' — Çalışıyor';
            document.getElementById('run-pros-ozet').classList.add('hidden');
            document.getElementById('run-pros-ozet').innerHTML = '';
            document.getElementById('run-pros-modal').classList.remove('hidden');
            if (adimlar.length === 0) {
                prosRunBitir();
                return;
            }
            prosRunCiz();
        }

        function prosRunMalzemeHtml(kopya, step) {
            const m = (step && step.malzeme) ? step.malzeme : null;
            if (!m || !m.name) return '';
            const durum = prosEnvDurumHtml(m.env_id);
            return '<div class="mt-2 flex flex-wrap items-center gap-2 text-xs text-[#4fdbc8] bg-[rgba(79,219,200,0.07)] border border-[#4fdbc8]/25 rounded px-2 py-1">' +
                '<span class="material-symbols-outlined text-[14px] align-middle">science</span>' +
                '<span>' + envEsc(m.name) + (m.amount != null && m.amount !== '' ? ' — ' + envEsc(String(m.amount)) + ' ' + envEsc(m.unit || '') : '') + '</span>' +
                (durum ? '<span class="inline-flex items-center gap-1">' + durum + '</span>' : '') +
                '</div>';
        }

        function prosRunCiz() {
            const kopya = prosRun.kopya;
            if (!kopya) return;
            const tamamEl = document.getElementById('run-pros-tamam');
            tamamEl.innerHTML = '';
            if (prosRun.tamamlanan.length === 0) {
                tamamEl.innerHTML = '<p class="text-sm text-[#6b7394]">Henüz tamamlanan adım yok.</p>';
            } else {
                prosRun.tamamlanan.forEach(function(a, i) {
                    const div = document.createElement('div');
                    div.className = 'flex items-start gap-2 text-sm text-[#6b7394]';
                    div.innerHTML = '<span class="material-symbols-outlined text-[#4fdbc8] text-[18px] shrink-0">check_circle</span>' +
                        '<span class="line-through">' + envEsc(prosRunAdimMetni(a)) + '</span>';
                    tamamEl.appendChild(div);
                });
            }

            const malzEl = document.getElementById('run-pros-malzeme');
            const toplamMalz = (kopya.malzemeler || []);
            malzEl.innerHTML = toplamMalz.map(function(m) {
                const durum = prosEnvDurumHtml(m.env_id);
                return '<span class="inline-flex items-center gap-1 px-2 py-1 rounded bg-[rgba(79,219,200,0.07)] border border-[#4fdbc8]/25 text-[#4fdbc8]">' +
                    envEsc(m.name || '') + ' ' + envEsc(String(m.amount != null ? m.amount : '')) + ' ' + envEsc(m.unit || '') +
                    (durum ? durum : '') + '</span>';
            }).join('');

            const aktifEl = document.getElementById('run-pros-aktif');
            const ilerletBtn = document.getElementById('run-pros-ilerlet');
            const a = kopya.adimlar[prosRun.aktif];
            if (!a) { prosRunBitir(); return; }

            const t = (a.type || '').toLowerCase();
            const isWait = t === 'wait';
            const isSubstance = t === 'substance' || t === 'add_substance' || a.substance_name != null;
            const isMeasurement = t === 'measurement' || (a.measured_value != null && !a.duration);

            if (isWait) {
                ilerletBtn.classList.add('hidden');
                const dur = a.duration || (a.duration_seconds ? (a.duration_seconds >= 60 ? Math.round(a.duration_seconds / 60) : a.duration_seconds) : 0);
                const un = a.unit || (a.duration_seconds && a.duration_seconds < 60 ? 'sn' : 'dk');
                const kalan = prosRun.timer ? Math.max(0, prosRun.bitisTs - Date.now()) : prosSureToMs(dur, un);
                const desc = a.aciklama || a.description || '';
                aktifEl.innerHTML =
                    '<div class="border border-[#facc15]/40 bg-[rgba(250,204,21,0.05)] rounded p-4">' +
                    '<div class="flex items-center justify-between gap-3 flex-wrap">' +
                    '<div class="flex items-center gap-2 text-[#facc15] font-bold text-sm">' +
                    '<span class="material-symbols-outlined text-[20px]">timer</span> Bekleme: ' + envEsc(String(dur)) + ' ' + envEsc(un) +
                    '</div>' +
                    '<div id="run-pros-sayac" class="font-mono text-2xl font-bold text-[#e2e8f8]">' + prosRunSayac(kalan) + '</div>' +
                    (prosRun.timer
                        ? '<span class="text-xs text-[#facc15] font-bold animate-pulse">Geri sayım sürüyor…</span>'
                        : '<button onclick="prosRunWaitBaslat()" class="px-4 py-2 bg-[#facc15] text-[#111827] hover:brightness-110 transition-all rounded text-sm font-bold shadow-[0_0_10px_rgba(250,204,21,0.3)]">Başlat</button>') +
                    '</div>' +
                    (desc ? '<p class="text-xs text-[#b0b8d0] mt-2 italic whitespace-pre-wrap">' + envEsc(desc) + '</p>' : '') +
                    '</div>';
            } else if (isSubstance) {
                ilerletBtn.classList.remove('hidden');
                const subName = a.substance_name || (a.malzeme && a.malzeme.name) || '';
                const subType = a.substance_type || 'Kimyasal';
                const amt = a.amount != null ? a.amount : (a.malzeme && a.malzeme.amount != null ? a.malzeme.amount : '');
                const un = a.unit || (a.malzeme && a.malzeme.unit) || '';
                const desc = a.aciklama || a.description || '';
                aktifEl.innerHTML =
                    '<div class="border border-[#22c55e]/40 bg-[rgba(34,197,94,0.05)] rounded p-4">' +
                    '<div class="flex items-center gap-2 text-xs text-[#4ade80] font-bold uppercase mb-2">' +
                    '<span class="material-symbols-outlined text-[16px]">science</span> Madde Ekleme • Adım ' + (prosRun.aktif + 1) + ' / ' + kopya.adimlar.length +
                    '</div>' +
                    '<div class="text-lg font-bold text-[#e2e8f8] mb-1">' + envEsc(subName) + '</div>' +
                    '<div class="inline-flex items-center gap-2 px-2.5 py-1 rounded bg-[rgba(34,197,94,0.1)] border border-[#22c55e]/30 text-sm font-semibold text-[#4ade80]">' +
                    '<span>' + envEsc(String(amt)) + ' ' + envEsc(un) + '</span>' +
                    '<span class="text-xs opacity-75">(' + envEsc(subType) + ')</span>' +
                    '</div>' +
                    (desc ? '<p class="text-xs text-[#b0b8d0] mt-2 italic whitespace-pre-wrap">' + envEsc(desc) + '</p>' : '') +
                    '</div>';
            } else if (isMeasurement) {
                ilerletBtn.classList.remove('hidden');
                const desc = a.description || a.param || a.aciklama || 'Ölçüm Yapınız';
                const val = a.measured_value != null ? a.measured_value : (a.value != null ? a.value : '');
                const un = a.unit || '';
                aktifEl.innerHTML =
                    '<div class="border border-[#a855f7]/40 bg-[rgba(168,85,247,0.05)] rounded p-4">' +
                    '<div class="flex items-center gap-2 text-xs text-[#c084fc] font-bold uppercase mb-2">' +
                    '<span class="material-symbols-outlined text-[16px]">straighten</span> Ölçüm Adımı • Adım ' + (prosRun.aktif + 1) + ' / ' + kopya.adimlar.length +
                    '</div>' +
                    '<div class="text-base font-bold text-[#e2e8f8] mb-2">' + envEsc(desc) + '</div>' +
                    (val !== '' ? '<div class="inline-flex items-center gap-2 px-3 py-1 rounded bg-[rgba(168,85,247,0.15)] border border-[#a855f7]/30 text-sm font-bold text-[#d8b4fe]">Hedef / Değer: ' + envEsc(String(val)) + ' ' + envEsc(un) + '</div>' : '') +
                    '</div>';
            } else {
                ilerletBtn.classList.remove('hidden');
                aktifEl.innerHTML =
                    '<div class="border border-[#4fdbc8]/40 bg-[rgba(79,219,200,0.05)] rounded p-4">' +
                    '<div class="flex items-center gap-2 text-xs text-[#6b7394] font-bold uppercase mb-2">' +
                    '<span class="material-symbols-outlined text-[16px] text-[#4fdbc8]">flag</span> Adım ' + (prosRun.aktif + 1) + ' / ' + kopya.adimlar.length +
                    '</div>' +
                    '<p class="text-[#e2e8f8] whitespace-pre-wrap">' + envEsc(a.text || a.action || '') + '</p>' +
                    (a.aciklama || a.description ? '<p class="text-xs text-[#6b7394] mt-2 italic whitespace-pre-wrap">' + envEsc(a.aciklama || a.description) + '</p>' : '') +
                    prosRunMalzemeHtml(kopya, a) +
                    '</div>';
            }
        }

        function prosRunSayac(ms) {
            let s = Math.max(0, Math.ceil(ms / 1000));
            const saat = Math.floor(s / 3600);
            const dk = Math.floor((s % 3600) / 60);
            const sn = s % 60;
            const p2 = function(n) { return String(n).padStart(2, '0'); };
            return saat > 0 ? saat + ':' + p2(dk) + ':' + p2(sn) : p2(dk) + ':' + p2(sn);
        }

        function prosRunWaitBaslat() {
            const kopya = prosRun.kopya;
            if (!kopya || prosRun.timer) return;
            const a = kopya.adimlar[prosRun.aktif];
            if (!a || (a.type !== 'wait' && a.type !== 'WAIT')) return;
            const dur = a.duration || (a.duration_seconds ? (a.duration_seconds >= 60 ? Math.round(a.duration_seconds / 60) : a.duration_seconds) : 0);
            const un = a.unit || (a.duration_seconds && a.duration_seconds < 60 ? 'sn' : 'dk');
            const ms = prosSureToMs(dur, un);
            if (ms <= 0) {
                prosRunAdimTamamla(true);
                return;
            }
            prosRun.toplamMs = ms;
            prosRun.bitisTs = Date.now() + ms;
            prosRunCiz();
            prosRun.timer = setInterval(function() {
                const kalan = prosRun.bitisTs - Date.now();
                const sayac = document.getElementById('run-pros-sayac');
                if (sayac) sayac.innerText = prosRunSayac(kalan);
                if (kalan <= 0) {
                    clearInterval(prosRun.timer);
                    prosRun.timer = null;
                    const adim = prosRun.kopya.adimlar[prosRun.aktif];
                    const metin = prosRunAdimMetni(adim);
                    prosAlarmCal();
                    prosToastGoster('⏱ Bekleme tamamlandı: ' + metin);
                    prosRunAdimTamamla(true);
                }
            }, 250);
        }

        function prosRunAdimTamamla(otomatik) {
            const kopya = prosRun.kopya;
            if (!kopya) return;
            const a = kopya.adimlar[prosRun.aktif];
            if (!a) { prosRunBitir(); return; }
            prosRun.tamamlanan.push(a);
            prosRun.aktif++;
            if (prosRun.aktif >= kopya.adimlar.length) {
                prosRunBitir();
                return;
            }
            const sonraki = kopya.adimlar[prosRun.aktif];
            const sonrakiT = (sonraki && sonraki.type ? String(sonraki.type) : '').toLowerCase();
            if (otomatik && sonraki && sonrakiT !== 'wait') {
                prosToastGoster('Sıradaki adım hazır: ' + prosRunAdimMetni(sonraki));
            }
            prosRunCiz();
        }

        function prosRunIlerlet() {
            const kopya = prosRun.kopya;
            if (!kopya || prosRun.timer) return;
            const a = kopya.adimlar[prosRun.aktif];
            const at = (a && a.type ? String(a.type) : '').toLowerCase();
            if (at === 'wait') return;
            prosRunAdimTamamla(false);
        }

        function prosRunBitir() {
            if (prosRun.timer) {
                clearInterval(prosRun.timer);
                prosRun.timer = null;
            }
            const kopya = prosRun.kopya;
            document.getElementById('run-pros-ad').innerText = (kopya && kopya.ad ? kopya.ad : 'Prosedür') + ' — Tamamlandı';
            document.getElementById('run-pros-ilerlet').classList.add('hidden');
            const aktifEl = document.getElementById('run-pros-aktif');
            aktifEl.innerHTML =
                '<div class="border border-[#4fdbc8]/50 bg-[rgba(79,219,200,0.08)] rounded p-4 flex items-center gap-2">' +
                '<span class="material-symbols-outlined text-[#4fdbc8]">task_alt</span>' +
                '<span class="text-[#4fdbc8] font-bold text-sm">Tüm adımlar tamamlandı.</span>' +
                '</div>';
            const ozet = document.getElementById('run-pros-ozet');
            ozet.classList.remove('hidden');
            const hepsi = prosDusecekMalzemeler(kopya || {});
            if (hepsi.length === 0) {
                ozet.innerHTML = '<div class="border border-[#1e2d4a] rounded p-3 text-sm text-[#6b7394]">Stok düşülecek malzeme yok.</div>';
                return;
            }
            const gecerli = [];
            const atlanan = [];
            for (let i = 0; i < hepsi.length; i++) {
                const m = hepsi[i];
                const ham = (m && m.amount != null) ? String(m.amount).trim() : '';
                let ok = false;
                if (ham !== '') {
                    ok = Number.isFinite(parseFloat(ham.replace(',', '.')));
                }
                if (ok) gecerli.push(m); else atlanan.push(m);
            }
            if (gecerli.length === 0) {
                ozet.innerHTML = prosStokOzetHtml([], [], atlanan);
                return;
            }
            ozet.innerHTML = '<div class="border border-[#1e2d4a] rounded p-3 text-sm text-[#b0b8d0]">Stok düşülüyor…</div>';
            const pid = prosRun.pid || '';
            if (window.pyBackend && pyBackend.prosedur_stok_dus_html) {
                pyBackend.prosedur_stok_dus_html(String(pid), JSON.stringify(gecerli), function(sonucJson) {
                    let sonuclar = [];
                    try { sonuclar = JSON.parse(sonucJson || '[]'); } catch (e) { sonuclar = []; }
                    ozet.innerHTML = prosStokOzetHtml(sonuclar, gecerli, atlanan);
                });
            } else {
                ozet.innerHTML = '<div class="border border-[#ff5451]/40 rounded p-3 text-sm text-[#ff5451]">Backend bağlantısı yok — stok düşülemedi.</div>';
            }
        }

        function prosStokOzetHtml(sonuclar, malzemeler, atlanan) {
            const liste = Array.isArray(sonuclar) ? sonuclar : [];
            const eksik = Array.isArray(atlanan) ? atlanan : [];
            if (!liste.length && !eksik.length) {
                return '<div class="border border-[#1e2d4a] rounded p-3 text-sm text-[#6b7394]">Stok düşülecek kayıt bulunamadı.</div>';
            }
            const birimBul = function(ad) {
                const m = (malzemeler || []).find(function(x) { return String(x.name || '') === String(ad || ''); });
                return m ? (m.unit || '') : '';
            };
            let dusenVar = false;
            const satirlar = liste.map(function(s) {
                const birim = birimBul(s.ad);
                if (s.bulunamadi || s.eksik) {
                    const not = s.eksik && !s.bulunamadi ? ' eksik' : ' bulunamadı';
                    return '<div class="flex items-start gap-2 text-sm text-[#b0b8d0]"><span class="material-symbols-outlined text-[16px] text-[#facc15]">search_off</span>' + envEsc(s.ad) + not + '</div>';
                }
                const dusulen = Number(s.dusulen) || 0;
                if (s.kisitli) {
                    if (dusulen > 0) dusenVar = true;
                    return '<div class="flex items-start gap-2 text-sm text-[#facc15]"><span class="material-symbols-outlined text-[16px]">warning</span>' + envEsc(s.ad) + ' kısıtlı (düştü: ' + envGosterSayi(s.dusulen) + ' ' + envEsc(birim) + ')</div>';
                }
                if (!(dusulen > 0)) {
                    return '<div class="flex items-start gap-2 text-sm text-[#b0b8d0]"><span class="material-symbols-outlined text-[16px] text-[#facc15]">remove_shopping_cart</span>' + envEsc(s.ad) + ' düşülmedi</div>';
                }
                dusenVar = true;
                const onceki = dusulen + (Number(s.kalan) || 0);
                return '<div class="flex items-start gap-2 text-sm text-[#4fdbc8]"><span class="material-symbols-outlined text-[16px]">check</span>' +
                    envEsc(s.ad) + ' ' + envGosterSayi(onceki) + envEsc(birim) + '→' + envGosterSayi(s.kalan) + envEsc(birim) + '</div>';
            });
            eksik.forEach(function(m) {
                satirlar.push('<div class="flex items-start gap-2 text-sm text-[#facc15]"><span class="material-symbols-outlined text-[16px] text-[#facc15]">remove_shopping_cart</span>' +
                    envEsc((m && (m.name || m.ad)) || '-') + ' miktar belirtilmediği için düşülmedi</div>');
            });
            const baslik = dusenVar ? 'Stok Düşüldü' : 'Stok Düşürülmedi';
            return '<div class="border border-[#4fdbc8]/40 bg-[rgba(79,219,200,0.05)] rounded p-3">' +
                '<div class="text-xs text-[#6b7394] font-bold uppercase mb-2">' + baslik + '</div>' +
                satirlar.join('') +
                '</div>';
        }

        let prosCtx = { ad: '', nesne: null, indeks: -1 };
        let prosCtxKapatDinle = false;
        let prosCtxMenuDinlendi = false;

        Object.defineProperty(window, 'prosCtxAd', {
            get: function () { return prosCtx.ad; },
            set: function (deger) { prosCtx.ad = String(deger || ''); },
            configurable: true
        });

        function prosAktifProsedurler() {
            const d = window.currentProjectData;
            return (d && d.active_project && Array.isArray(d.active_project.prosedurler)) ? d.active_project.prosedurler : [];
        }

        function prosCtxNesneBul() {
            const liste = prosAktifProsedurler();
            if (prosCtx.nesne && liste.indexOf(prosCtx.nesne) !== -1) return prosCtx.nesne;
            for (let i = 0; i < liste.length; i++) {
                if (String((liste[i] && liste[i].ad) || '') === prosCtx.ad) return liste[i];
            }
            return null;
        }

        function kapatProsedurContextMenu() {
            const menu = document.getElementById('pros-context-menu');
            if (menu) menu.classList.add('hidden');
            if (!prosCtxKapatDinle) return;
            prosCtxKapatDinle = false;
            document.removeEventListener('click', prosCtxDisTiklama);
            document.removeEventListener('scroll', prosCtxDisTiklama, true);
        }

        function prosCtxDisTiklama(ev) {
            const menu = document.getElementById('pros-context-menu');
            if (ev && ev.type === 'click' && menu && ev.target && menu.contains(ev.target)) return;
            kapatProsedurContextMenu();
        }

        function prosCtxMenuDinle() {
            if (prosCtxMenuDinlendi) return;
            const menu = document.getElementById('pros-context-menu');
            if (!menu) return;
            prosCtxMenuDinlendi = true;
            menu.addEventListener('click', function (ev) {
                const el = ev.target && ev.target.closest ? ev.target.closest('[data-action]') : null;
                if (!el || !menu.contains(el)) return;
                const action = el.getAttribute('data-action');
                kapatProsedurContextMenu();
                if (action === 'ac') {
                    const nesne = prosCtxNesneBul();
                    if (nesne) viewProsedur(nesne);
                } else if (action === 'duzenle') {
                    const nesne = prosCtxNesneBul();
                    if (nesne) editProsedur(nesne);
                } else if (action === 'kopyala') {
                    kopyaModalAc(prosCtx.ad);
                }
            });
        }

        function showProsedurContextMenu(ev, proc, indeks) {
            ev.preventDefault();
            ev.stopPropagation();
            prosCtx = {
                ad: String((proc && proc.ad) || ''),
                nesne: proc || null,
                indeks: typeof indeks === 'number' ? indeks : -1
            };
            const menu = document.getElementById('pros-context-menu');
            if (!menu) return;
            prosCtxMenuDinle();
            menu.classList.remove('hidden');
            const genislik = menu.offsetWidth;
            const yukseklik = menu.offsetHeight;
            let x = ev.pageX;
            let y = ev.pageY;
            if (x + genislik > window.innerWidth) x = Math.max(0, window.innerWidth - genislik - 10);
            if (y + yukseklik > window.innerHeight) y = Math.max(0, window.innerHeight - yukseklik - 10);
            menu.style.left = x + 'px';
            menu.style.top = y + 'px';
            if (!prosCtxKapatDinle) {
                prosCtxKapatDinle = true;
                document.addEventListener('click', prosCtxDisTiklama);
                document.addEventListener('scroll', prosCtxDisTiklama, true);
            }
        }

        let prosKopyaKuruldu = false;
        let prosKopyaProjeler = [];
        let prosKopyaAcilis = 0;
        let kopyaDevam = false;

        function prosKopyaEsc(ev) {
            if (ev && ev.key === 'Escape') kopyaModalKapat();
        }

        function prosKopyaKur() {
            if (prosKopyaKuruldu) return;
            const modal = document.getElementById('pros-kopya-modal');
            if (!modal) return;
            prosKopyaKuruldu = true;

            modal.addEventListener('click', function (ev) {
                if (ev.target === modal) {
                    kopyaModalKapat();
                    return;
                }
                const el = ev.target && ev.target.closest ? ev.target.closest('[data-action]') : null;
                if (!el || el === modal || !modal.contains(el)) return;
                const action = el.getAttribute('data-action');
                if (action === 'kapat') {
                    kopyaModalKapat();
                } else if (action === 'tumu') {
                    tumuSec();
                } else if (action === 'onay') {
                    kopyaOnayla();
                }
            });

            const ara = document.getElementById('pros-kopya-ara');
            if (ara) {
                ara.addEventListener('input', function () { kopyaFiltrele(ara.value); });
            }
        }

        function prosSlotSonuc(cagirici) {
            return new Promise(function (resolve, reject) {
                let bitti = false;
                let zaman = null;
                const cevap = function (sonuc) {
                    if (bitti) return;
                    bitti = true;
                    if (zaman) clearTimeout(zaman);
                    resolve(sonuc);
                };
                zaman = setTimeout(function () {
                    if (bitti) return;
                    bitti = true;
                    reject(new Error('yanit-yok'));
                }, 8000);
                try {
                    const donen = cagirici(cevap);
                    if (typeof donen === 'string' || (donen && typeof donen === 'object')) cevap(donen);
                } catch (e) {
                    if (zaman) clearTimeout(zaman);
                    bitti = true;
                    reject(e);
                }
            });
        }

        async function kopyaModalAc(prosedurAd) {
            const acilisNo = ++prosKopyaAcilis;
            prosCtx.ad = String(prosedurAd || '');
            prosKopyaKur();
            const baslik = document.getElementById('pros-kopya-baslik');
            if (baslik) baslik.textContent = prosCtx.ad;
            const ara = document.getElementById('pros-kopya-ara');
            if (ara) ara.value = '';
            if (!window.pyBackend || !pyBackend.kopyalanabilir_projeler) {
                prosToastGoster('Kopyalama listesi alınamadı');
                return;
            }
            try {
                const ham = await prosSlotSonuc(function (cevap) {
                    return pyBackend.kopyalanabilir_projeler(cevap);
                });
                if (acilisNo !== prosKopyaAcilis) return;
                let veri = null;
                if (ham && typeof ham === 'object') {
                    veri = ham;
                } else {
                    try { veri = JSON.parse(String(ham || '')); } catch (e) { veri = null; }
                }
                if (!veri || !Array.isArray(veri.projeler)) {
                    prosToastGoster('Kopyalama listesi alınamadı');
                    return;
                }
                kopyaListele(veri.projeler);
                const modal = document.getElementById('pros-kopya-modal');
                if (!modal) return;
                if (modal.classList.contains('hidden')) modal.classList.remove('hidden');
                document.removeEventListener('keydown', prosKopyaEsc);
                document.addEventListener('keydown', prosKopyaEsc);
                if (ara) ara.focus();
            } catch (e) {
                prosToastGoster('Kopyalama listesi alınamadı');
            }
        }

        function kopyaBulutRozetiVar(kayit) {
            return !!(kayit && kayit.paylasildi);
        }

        function kopyaListele(projeler) {
            const liste = document.getElementById('pros-kopya-liste');
            if (!liste) return;
            liste.innerHTML = '';
            prosKopyaProjeler = Array.isArray(projeler) ? projeler : [];
            if (prosKopyaProjeler.length === 0) {
                const bos = document.createElement('p');
                bos.className = 'py-6 text-center text-sm text-[#6b7394]';
                bos.textContent = 'Kopyalanabilecek proje bulunamadı.';
                liste.appendChild(bos);
                kopyaSayacGuncelle();
                return;
            }
            prosKopyaProjeler.forEach(function (kayitHam) {
                const kayit = kayitHam || {};
                const satir = document.createElement('label');
                satir.className = 'flex items-center gap-3 px-3 py-2 rounded hover:bg-[#111a30] cursor-pointer';

                const cb = document.createElement('input');
                cb.type = 'checkbox';
                cb.className = 'pros-kopya-cb accent-[#4fdbc8]';
                cb.dataset.pid = String(kayit.id != null ? kayit.id : '');
                cb.addEventListener('change', kopyaSayacGuncelle);

                const ad = document.createElement('span');
                ad.className = 'pros-kopya-ad flex-1 truncate text-sm text-[#e2e8f8]';
                ad.textContent = String(kayit.ad || '-');

                const tarih = document.createElement('span');
                tarih.className = 'pros-kopya-tarih text-xs text-[#6b7394] whitespace-nowrap';
                tarih.textContent = String(kayit.baslangic || '');

                satir.appendChild(cb);
                satir.appendChild(ad);
                satir.appendChild(tarih);
                if (kopyaBulutRozetiVar(kayit)) {
                    const bulut = document.createElement('span');
                    bulut.className = 'text-[#4fdbc8] text-xs';
                    bulut.title = "Drive'da paylaşılıyor";
                    bulut.textContent = '☁';
                    satir.appendChild(bulut);
                }
                liste.appendChild(satir);
            });
            kopyaSayacGuncelle();
        }

        function kopyaFiltrele(sorgu) {
            const liste = document.getElementById('pros-kopya-liste');
            if (!liste) return;
            const q = String(sorgu || '').trim();
            const satirlar = liste.querySelectorAll('label');
            let gorunen = 0;
            for (let i = 0; i < satirlar.length; i++) {
                const kayit = prosKopyaProjeler[i] || {};
                const eslesir = esnekEslesirMi(q, kayit.ad);
                satirlar[i].classList.toggle('hidden', !eslesir);
                if (eslesir) gorunen++;
            }
            const bos = liste.querySelector('.pros-kopya-bos-not');
            if (satirlar.length > 0 && gorunen === 0) {
                if (!bos) {
                    const not = document.createElement('p');
                    not.className = 'pros-kopya-bos-not py-6 text-center text-sm text-[#6b7394]';
                    not.textContent = 'Eşleşen proje bulunamadı.';
                    liste.appendChild(not);
                }
            } else if (bos) {
                bos.remove();
            }
            kopyaSayacGuncelle();
        }

        function kopyaSeciliPidler() {
            const liste = document.getElementById('pros-kopya-liste');
            if (!liste) return [];
            const out = [];
            const kutular = liste.querySelectorAll('input.pros-kopya-cb');
            for (let i = 0; i < kutular.length; i++) {
                const kutu = kutular[i];
                const satir = kutu.closest ? kutu.closest('label') : null;
                if (satir && satir.classList.contains('hidden')) continue;
                if (kutu.checked && kutu.dataset.pid) out.push(kutu.dataset.pid);
            }
            return out;
        }

        function kopyaSayacGuncelle() {
            if (kopyaDevam) return;
            const n = kopyaSeciliPidler().length;
            const sayac = document.getElementById('pros-kopya-sayac');
            if (sayac) sayac.textContent = n + ' proje seçildi';
            const onay = document.getElementById('pros-kopya-onay');
            if (onay) {
                onay.disabled = n === 0;
                onay.textContent = n === 0 ? 'Kopyala' : n + ' projeye kopyala';
            }
        }

        function tumuSec() {
            const liste = document.getElementById('pros-kopya-liste');
            if (!liste) return;
            const gorunen = [];
            const kutular = liste.querySelectorAll('input.pros-kopya-cb');
            for (let i = 0; i < kutular.length; i++) {
                const satir = kutular[i].closest('label');
                if (satir && !satir.classList.contains('hidden')) gorunen.push(kutular[i]);
            }
            if (gorunen.length === 0) return;
            let hepsi = true;
            for (let i = 0; i < gorunen.length; i++) {
                if (!gorunen[i].checked) { hepsi = false; break; }
            }
            for (let i = 0; i < gorunen.length; i++) gorunen[i].checked = !hepsi;
            kopyaSayacGuncelle();
        }

        function kopyaModalKapat() {
            prosKopyaAcilis++;
            const modal = document.getElementById('pros-kopya-modal');
            if (modal) modal.classList.add('hidden');
            document.removeEventListener('keydown', prosKopyaEsc);
        }

        async function kopyaOnayla() {
            if (kopyaDevam) return;
            kopyaDevam = true;
            const acilisNo = prosKopyaAcilis;
            const onay = document.getElementById('pros-kopya-onay');
            const eskiMetin = onay ? onay.textContent : '';
            const eskiDisabled = onay ? onay.disabled : false;
            if (onay) {
                onay.disabled = true;
                onay.textContent = 'Kopyalanıyor…';
            }
            try {
                const hedefler = kopyaSeciliPidler();
                if (hedefler.length === 0) return;
                if (!window.pyBackend || !pyBackend.copy_prosedur_html) {
                    prosToastGoster('Kopyalama başarısız: ');
                    return;
                }
                const gonderilen = JSON.stringify({
                    kaynak_ad: prosCtx.ad,
                    kaynak_index: (typeof prosCtx.indeks === 'number' && prosCtx.indeks >= 0) ? prosCtx.indeks : -1,
                    hedefler: hedefler
                });
                let ham;
                try {
                    ham = await prosSlotSonuc(function (cevap) {
                        return pyBackend.copy_prosedur_html(gonderilen, cevap);
                    });
                } catch (e) {
                    prosToastGoster('Kopyalama başarısız: ');
                    return;
                }
                let sonuc = null;
                if (ham && typeof ham === 'object') {
                    sonuc = ham;
                } else {
                    try { sonuc = JSON.parse(String(ham || '')); } catch (e) { sonuc = null; }
                }
                if (!sonuc) {
                    prosToastGoster('Kopyalama başarısız: bilinmeyen hata');
                    return;
                }
                if (sonuc.ok !== true) {
                    const hamHata = String(sonuc.hata || '');
                    if (hamHata === 'prosedur_bulunamadi' || hamHata === 'prosedur_bulunamadı') {
                        prosToastGoster('Kopyalanacak prosedür bulunamadı (liste yenilenmiş olabilir)');
                        return;
                    }
                    prosToastGoster('Kopyalama başarısız: ' + (sonuc.hata || 'bilinmeyen hata'));
                    return;
                }
                const atlanan = Array.isArray(sonuc.atlanan) ? sonuc.atlanan.length : 0;
                const toplam = sonuc.toplam != null ? sonuc.toplam : (Array.isArray(sonuc.eklenen) ? sonuc.eklenen.length : 0);
                prosToastGoster(String(toplam) + ' projeye kopyalandı' + (atlanan > 0 ? ' (' + atlanan + ' proje atlandı)' : ''));
                if (acilisNo === prosKopyaAcilis) kopyaModalKapat();
            } finally {
                kopyaDevam = false;
                if (onay) {
                    onay.textContent = eskiMetin;
                    onay.disabled = eskiDisabled;
                }
            }
        }

        window.renderProsedurler = renderProsedurler;
        window.debouncedRenderProsedurler = debounce(renderProsedurler, 200);

        // =========================================================================
        //  PROSEDÜR İLERLETME (EXECUTION MODE / PROTOKOL YÜRÜTÜCÜ) - MOBİL PARİTE
        // =========================================================================

        let __yurutucu = {
            aktif: false,
            prosedur: null,
            malzemeler: [],
            adimlar: [],
            aktifIndex: -1, // -1: Step 0 (Malzeme Hazırlığı), 0..N-1: Adımlar, N: Tamamlandı
            stokDustu: false,
            timerInterval: null,
            timerKalanSaniye: 0,
            timerToplamSaniye: 0,
            timerCalisiyor: false,
            detayItem: null
        };

        function ensureYurutucuModal() {
            let m = document.getElementById('prosedur-yurutucu-modal');
            if (m) return m;

            m = document.createElement('div');
            m.id = 'prosedur-yurutucu-modal';
            m.className = 'fixed inset-0 z-[9999] hidden flex items-center justify-center bg-black/85 p-4';
            m.innerHTML = `
                <div class="relative w-full max-w-4xl max-h-[92vh] bg-[#0c1427] border border-[#1e2d4a] rounded-2xl shadow-2xl flex flex-col overflow-hidden text-[#e2e8f8]">
                    <!-- Modal Header -->
                    <div class="px-6 py-4 border-b border-[#1e2d4a] flex items-center justify-between bg-[#080e1e]/60">
                        <div class="flex items-center gap-3">
                            <span class="p-2 rounded-lg bg-[rgba(79,219,200,0.15)] text-[#4fdbc8] material-symbols-outlined text-[24px]">biotech</span>
                            <div>
                                <h2 id="yurutucu-modal-title" class="font-bold text-lg text-[#e2e8f8]">Protokol Yürütücü</h2>
                                <p id="yurutucu-modal-subtitle" class="text-xs text-[#6b7394]">Laboratuvar Adım Adım Protokol İlerletme Modu</p>
                            </div>
                        </div>
                        <button type="button" onclick="kapatProsedurYurutucu()" class="text-[#6b7394] hover:text-[#ff5451] p-1.5 rounded-lg hover:bg-[rgba(255,84,81,0.1)] transition-colors" title="Kapat">
                            <span class="material-symbols-outlined text-[24px]">close</span>
                        </button>
                    </div>

                    <!-- Progress Bar (Adımlar İçin) -->
                    <div id="yurutucu-progress-container" class="w-full bg-[#111a30] h-1.5 relative overflow-hidden hidden">
                        <div id="yurutucu-progress-bar" class="bg-gradient-to-r from-[#4fdbc8] to-[#00bfa5] h-full transition-all duration-300 w-0"></div>
                    </div>

                    <!-- Modal Body (Kaydırılabilir) -->
                    <div id="yurutucu-modal-body" class="flex-1 overflow-y-auto p-6 space-y-6">
                        <!-- Dinamik İçerik Buraya Gelecek -->
                    </div>

                    <!-- Modal Footer (Kontroller) -->
                    <div id="yurutucu-modal-footer" class="px-6 py-4 border-t border-[#1e2d4a] bg-[#080e1e]/60 flex items-center justify-between gap-3">
                        <!-- Dinamik Butonlar Buraya Gelecek -->
                    </div>
                </div>
            `;
            document.body.appendChild(m);
            return m;
        }

        window.baslatProsedurYurutucu = function(encodedData) {
            const proc = prosKaynakVeri(encodedData);
            if (!proc || !proc.ad) {
                prosToastGoster("Prosedür verisi geçersiz");
                return;
            }

            // Malzemeleri hazırla
            const malzemeler = Array.isArray(proc.malzemeler) ? JSON.parse(JSON.stringify(proc.malzemeler)) : [];

            // Adımları hazırla (protocol_steps veya adimlar)
            let adimlar = [];
            if (Array.isArray(proc.protocol_steps) && proc.protocol_steps.length > 0) {
                adimlar = JSON.parse(JSON.stringify(proc.protocol_steps));
            } else if (Array.isArray(proc.adimlar) && proc.adimlar.length > 0) {
                adimlar = proc.adimlar.map(a => {
                    if (typeof a === 'string') return { type: 'ACTION', action: a, description: '' };
                    const t = String(a.type || 'ACTION').toUpperCase();
                    if (t === 'WAIT') {
                        let sec = parseFloat(a.duration || 0);
                        if (a.unit === 'dk') sec *= 60;
                        else if (a.unit === 'saat') sec *= 3600;
                        else if (a.unit === 'gün') sec *= 86400;
                        return { type: 'WAIT', duration_seconds: Math.round(sec || a.duration_seconds || 0), description: a.aciklama || a.description || '' };
                    } else if (t === 'MEASUREMENT') {
                        return { type: 'MEASUREMENT', description: a.description || a.aciklama || 'Ölçüm', measured_value: a.measured_value || '', unit: a.unit || '' };
                    } else if (t === 'SUBSTANCE' || t === 'ADD_SUBSTANCE') {
                        return { type: 'ADD_SUBSTANCE', substance_name: a.substance_name || (a.malzeme && a.malzeme.name) || '', amount: a.amount || (a.malzeme && a.malzeme.amount) || '', unit: a.unit || (a.malzeme && a.malzeme.unit) || '', description: a.aciklama || a.description || '' };
                    }
                    return { type: 'ACTION', action: a.text || a.action || a.baslik || '', description: a.aciklama || a.description || '' };
                });
            } else if (typeof proc.adimlar === 'string' && proc.adimlar.trim().length > 0) {
                adimlar = proc.adimlar.split(/\r?\n/).filter(l => l.trim().length > 0).map(l => ({ type: 'ACTION', action: l.trim(), description: '' }));
            }

            // Timer sıfırla
            if (__yurutucu.timerInterval) clearInterval(__yurutucu.timerInterval);

            __yurutucu = {
                aktif: true,
                prosedur: proc,
                malzemeler: malzemeler,
                adimlar: adimlar,
                aktifIndex: -1, // Step 0 ile başla
                stokDustu: false,
                timerInterval: null,
                timerKalanSaniye: 0,
                timerToplamSaniye: 0,
                timerCalisiyor: false,
                detayItem: null
            };

            const modal = ensureYurutucuModal();
            modal.classList.remove('hidden');
            renderYurutucu();
        };

        window.kapatProsedurYurutucu = function() {
            if (__yurutucu.timerInterval) {
                clearInterval(__yurutucu.timerInterval);
                __yurutucu.timerInterval = null;
            }
            __yurutucu.aktif = false;
            const modal = document.getElementById('prosedur-yurutucu-modal');
            if (modal) modal.classList.add('hidden');
        };

        function yurutucuSesCal() {
            try {
                const AudioCtx = window.AudioContext || window.webkitAudioContext;
                if (!AudioCtx) return;
                if (!window.__prosAudioCtx || window.__prosAudioCtx.state === 'closed') {
                    window.__prosAudioCtx = new AudioCtx();
                }
                const ctx = window.__prosAudioCtx;
                if (ctx.state === 'suspended' && typeof ctx.resume === 'function') {
                    ctx.resume().catch(function () {});
                }
                const now = ctx.currentTime;
                // Çift bip uyarısı
                [0, 0.2, 0.4].forEach(delay => {
                    const osc = ctx.createOscillator();
                    const gain = ctx.createGain();
                    osc.type = 'sine';
                    osc.frequency.setValueAtTime(880, now + delay);
                    gain.gain.setValueAtTime(0.2, now + delay);
                    gain.gain.exponentialRampToValueAtTime(0.01, now + delay + 0.15);
                    osc.connect(gain);
                    gain.connect(ctx.destination);
                    osc.start(now + delay);
                    osc.stop(now + delay + 0.15);
                });
            } catch (e) {}
        }

        function yurutucuIlerlemeKaydet() {
            if (!__yurutucu.prosedur || !window.pyBackend || !pyBackend.save_prosedur_html) return;
            const p = __yurutucu.prosedur;
            const kayit = {
                id: p.id,
                ad: p.ad,
                bagli_deney_id: p.bagli_deney_id || p.experiment_id || null,
                malzemeler: __yurutucu.malzemeler,
                protocol_steps: __yurutucu.adimlar,
                adimlar: p.adimlar,
                icerik: p.icerik || "",
                son_guncelleme: new Date().toISOString().split('T')[0]
            };
            try {
                pyBackend.save_prosedur_html(JSON.stringify(kayit));
            } catch (e) {}
        }

        function yurutucuStokDus(callback) {
            if (!Array.isArray(__yurutucu.malzemeler) || __yurutucu.malzemeler.length === 0) {
                __yurutucu.stokDustu = true;
                if (callback) callback();
                return;
            }
            const pid = (window.currentProjectData && window.currentProjectData.active_pid) || "";
            if (!pid || !window.pyBackend || !pyBackend.prosedur_stok_dus_html) {
                prosToastGoster("Stok düşülemedi: backend hazır değil");
                if (callback) callback();
                return;
            }

            try {
                pyBackend.prosedur_stok_dus_html(String(pid), JSON.stringify(__yurutucu.malzemeler), function(sonucJson) {
                    try {
                        let sonuclar = [];
                        try { sonuclar = JSON.parse(sonucJson || '[]'); } catch (e) { sonuclar = []; }
                        if (!Array.isArray(sonuclar)) sonuclar = [];

                        __yurutucu.stokDustu = true;
                        let uyarilar = [];
                        sonuclar.forEach(s => {
                            if (s.kisitli) uyarilar.push(`⚠️ ${s.ad}: Yetersiz stok! (Kalan 0)`);
                            else if (s.bulunamadi) uyarilar.push(`⚠️ ${s.ad}: Envanterde bulunamadı`);
                            else if (s.kalan != null && s.kalan <= 0) uyarilar.push(`⚠️ ${s.ad}: Malzeme tükendi!`);
                        });

                        if (uyarilar.length > 0) {
                            showModernAlert("Stok Durumu", uyarilar.join('\n'), "warning");
                        } else {
                            prosToastGoster("Malzemeler stoktan düşüldü ✔");
                        }
                    } catch (innerErr) {
                        prosToastGoster("Stok düşme hatası: " + innerErr.message);
                    }
                    if (callback) callback();
                });
            } catch (e) {
                prosToastGoster("Stok düşme hatası: " + e.message);
                if (callback) callback();
            }
        }

        function renderYurutucu() {
            const titleEl = document.getElementById('yurutucu-modal-title');
            const subTitleEl = document.getElementById('yurutucu-modal-subtitle');
            const progressContainer = document.getElementById('yurutucu-progress-container');
            const progressBar = document.getElementById('yurutucu-progress-bar');
            const body = document.getElementById('yurutucu-modal-body');
            const footer = document.getElementById('yurutucu-modal-footer');

            const p = __yurutucu.prosedur;
            const idx = __yurutucu.aktifIndex;
            const total = __yurutucu.adimlar.length;

            titleEl.textContent = p.ad || "Protokol Yürütücü";

            // -------------------------------------------------------------
            // STEP 0: MALZEMELER HAZIRLIK LİSTESİ
            // -------------------------------------------------------------
            if (idx === -1) {
                progressContainer.classList.add('hidden');
                subTitleEl.textContent = "Step 0: Gerekli Malzemeler ve Kimyasal Hazırlığı";

                let html = `
                    <div class="space-y-4">
                        <div class="bg-[rgba(79,219,200,0.06)] border border-[#4fdbc8]/25 rounded-xl p-4">
                            <h3 class="text-sm font-bold text-[#4fdbc8] uppercase tracking-wide flex items-center gap-2">
                                <span class="material-symbols-outlined text-[20px]">science</span>
                                <span>Gerekli Malzemeler Hazırlık Listesi</span>
                            </h3>
                            <p class="text-xs text-[#b0b8d0] mt-1 leading-relaxed">
                                Deneye başlamadan önce kullanılacak kimyasalları dolaptan hazırlayın. Konum, saklama koşulu ve son kullanma tarihini incelemek için kimyasal kartına tıklayın.
                            </p>
                        </div>

                        <div class="space-y-2.5">
                `;

                if (__yurutucu.malzemeler.length === 0) {
                    html += `<div class="p-8 text-center text-sm text-[#6b7394] italic glass-panel rounded-xl">Bu prosedür için kayıtlı malzeme bulunmamaktadır.</div>`;
                } else {
                    __yurutucu.malzemeler.forEach((m, mIdx) => {
                        const envItem = prosEnvBul(m.env_id || m.inventory_id);
                        const miktar = m.amount != null ? m.amount : (m.miktar || '');
                        const birim = m.unit || m.birim || '';
                        const desc = m.description || m.aciklama || '';

                        let stokHtml = '';
                        let konumHtml = '';
                        if (envItem) {
                            const curAmt = envSayi(envItem.miktar, 0);
                            const esik = envSayi(envItem.uyari_esigi, 0);
                            if (curAmt <= 0) {
                                stokHtml = `<span class="px-2 py-0.5 rounded text-[11px] font-bold bg-[rgba(255,84,81,0.2)] text-[#ff5451] border border-[#ff5451]/30">Tükendi (0 ${envEsc(envItem.birim || birim)})</span>`;
                            } else if (esik > 0 && curAmt <= esik) {
                                stokHtml = `<span class="px-2 py-0.5 rounded text-[11px] font-bold bg-[rgba(250,204,21,0.2)] text-[#facc15] border border-[#facc15]/30">Kritik Stok: ${curAmt} ${envEsc(envItem.birim || birim)}</span>`;
                            } else {
                                stokHtml = `<span class="px-2 py-0.5 rounded text-[11px] font-bold bg-[rgba(34,197,94,0.15)] text-[#4ade80] border border-[#22c55e]/30">Stok: ${curAmt} ${envEsc(envItem.birim || birim)}</span>`;
                            }
                            konumHtml = `<span class="text-xs text-[#6b7394]">📍 ${envEsc(envItem.lokasyon || 'Dolap konumu belirtilmedi')}</span>`;
                        } else {
                            stokHtml = `<span class="px-2 py-0.5 rounded text-[11px] font-medium bg-[#1e2d4a]/50 text-[#6b7394]">Stok Eşleşmedi</span>`;
                            konumHtml = `<span class="text-xs text-[#6b7394]">📍 Harici Madde</span>`;
                        }

                        html += `
                            <div onclick="yurutucuKimyasalDetay(${mIdx})" class="glass-panel p-3.5 rounded-xl cyber-border hover:border-[#4fdbc8] transition-all cursor-pointer flex items-center justify-between gap-3">
                                <div class="flex-1 min-w-0">
                                    <div class="flex items-center gap-2">
                                        <span class="font-bold text-sm text-[#e2e8f8] truncate">${envEsc(m.name || m.isim || 'İsimsiz Madde')}</span>
                                        <span class="text-xs font-semibold text-[#4fdbc8] px-2 py-0.5 rounded bg-[rgba(79,219,200,0.1)] font-mono">${envEsc(String(miktar))} ${envEsc(birim)}</span>
                                    </div>
                                    ${desc ? `<p class="text-xs text-[#6b7394] italic mt-0.5 truncate">${envEsc(desc)}</p>` : ''}
                                </div>
                                <div class="flex flex-col items-end gap-1 shrink-0">
                                    ${stokHtml}
                                    ${konumHtml}
                                </div>
                            </div>
                        `;
                    });
                }

                html += `</div></div>`;
                body.innerHTML = html;

                // Footer butonları
                footer.innerHTML = `
                    <button type="button" onclick="kapatProsedurYurutucu()" class="px-4 py-2 rounded-lg text-sm text-[#b0b8d0] hover:text-white hover:bg-[#111a30] transition-colors">
                        İptal Et
                    </button>
                    <div class="flex items-center gap-3">
                        <button type="button" onclick="__yurutucu.aktifIndex = 0; renderYurutucu();" class="px-4 py-2 rounded-lg text-xs font-bold text-[#b0b8d0] hover:bg-[#111a30] border border-[#1e2d4a] transition-colors">
                            Stok Düşmeden Başla
                        </button>
                        <button type="button" onclick="yurutucuStokDus(function(){ __yurutucu.aktifIndex = 0; renderYurutucu(); })" class="px-5 py-2.5 rounded-xl text-sm font-bold bg-gradient-to-r from-[#4fdbc8] to-[#00bfa5] text-[#080e1e] hover:shadow-[0_0_16px_rgba(79,219,200,0.4)] transition-all flex items-center gap-2">
                            <span>🚀 Hazırlığı Tamamla & Stoktan Düş</span>
                            <span class="material-symbols-outlined text-[18px]">arrow_forward</span>
                        </button>
                    </div>
                `;
                return;
            }

            // -------------------------------------------------------------
            // PROTOKOL TAMAMLANDI EKRANI
            // -------------------------------------------------------------
            if (idx >= total) {
                progressContainer.classList.remove('hidden');
                progressBar.style.width = '100%';
                subTitleEl.textContent = "Protokol Başarıyla Tamamlandı! 🎉";

                let completedListHtml = '';
                __yurutucu.adimlar.forEach((st, sIdx) => {
                    const stType = String(st.type || 'ACTION').toUpperCase();
                    let stText = st.action || st.text || st.description || '';
                    if (stType === 'WAIT') stText = `Bekleme: ${st.duration_seconds} sn - ${st.description || ''}`;
                    else if (stType === 'MEASUREMENT') stText = `Ölçüm: ${st.description || ''} (${st.measured_value || '-'} ${st.unit || ''})`;
                    else if (stType === 'ADD_SUBSTANCE') stText = `Madde Ekleme: ${st.substance_name || ''} - ${st.amount || ''} ${st.unit || ''}`;

                    completedListHtml += `
                        <div class="flex items-center justify-between text-xs p-2.5 rounded-lg bg-[#080e1e]/40 border border-[#1e2d4a]/40">
                            <div class="flex items-center gap-2 truncate">
                                <span class="material-symbols-outlined text-[#00bfa5] text-[16px]">check_circle</span>
                                <span class="text-[#e2e8f8] truncate">${sIdx + 1}. ${envEsc(stText)}</span>
                            </div>
                            <span class="text-[11px] text-[#00bfa5] font-mono shrink-0 ml-2">${st.completed_at || 'Tamamlandı'}</span>
                        </div>
                    `;
                });

                body.innerHTML = `
                    <div class="py-6 flex flex-col items-center text-center space-y-4">
                        <div class="w-16 h-16 rounded-full bg-[rgba(0,191,165,0.15)] border-2 border-[#00bfa5] flex items-center justify-center text-[#00bfa5] shadow-[0_0_24px_rgba(0,191,165,0.3)]">
                            <span class="material-symbols-outlined text-[36px]">emoji_events</span>
                        </div>
                        <div>
                            <h3 class="text-xl font-bold text-[#e2e8f8]">Tebrikler! Protokol Tamamlandı</h3>
                            <p class="text-xs text-[#b0b8d0] mt-1">${total} adımın tümü başarıyla tamamlandı ve zaman damgaları kaydedildi.</p>
                        </div>

                        ${!__yurutucu.stokDustu && __yurutucu.malzemeler.length > 0 ? `
                            <div class="w-full max-w-lg bg-[rgba(250,204,21,0.06)] border border-[#facc15]/30 rounded-xl p-3.5 flex items-center justify-between text-left">
                                <div class="text-xs">
                                    <span class="font-bold text-[#facc15]">Malzemeler stoktan düşülmedi</span>
                                    <p class="text-[#b0b8d0]">Kullanılan kimyasalları envanterden şimdi düşebilirsiniz.</p>
                                </div>
                                <button type="button" onclick="yurutucuStokDus(function(){ renderYurutucu(); })" class="px-3 py-1.5 rounded-lg text-xs font-bold bg-[#facc15] text-[#080e1e] hover:bg-[#eab308] transition-colors shrink-0">
                                    Stoktan Düş
                                </button>
                            </div>
                        ` : ''}

                        <div class="w-full max-w-lg space-y-2 text-left pt-2">
                            <h4 class="text-xs font-bold text-[#6b7394] uppercase tracking-wider">Tamamlanan Adım Özeti</h4>
                            <div class="max-h-56 overflow-y-auto space-y-1.5 pr-1">
                                ${completedListHtml}
                            </div>
                        </div>
                    </div>
                `;

                footer.innerHTML = `
                    <button type="button" onclick="kapatProsedurYurutucu()" class="px-5 py-2.5 rounded-xl text-sm font-bold bg-[#4fdbc8] text-[#080e1e] hover:bg-[#3ec4b1] transition-all ml-auto">
                        Tamamla ve Prosedüre Dön ✔
                    </button>
                `;
                yurutucuIlerlemeKaydet();
                return;
            }

            // -------------------------------------------------------------
            // ADIM ADIM İLERLETME (AKTİF ADIM KARTI)
            // -------------------------------------------------------------
            progressContainer.classList.remove('hidden');
            const pct = Math.round(((idx + 1) / total) * 100);
            progressBar.style.width = pct + '%';
            subTitleEl.textContent = `Adım ${idx + 1} / ${total} (%${pct} Tamamlandı)`;

            const step = __yurutucu.adimlar[idx];
            const stType = String(step.type || 'ACTION').toUpperCase();

            let cardTheme = {
                badge: 'EYLEM ADIMI',
                badgeBg: 'bg-[rgba(79,219,200,0.15)] text-[#4fdbc8] border-[#4fdbc8]/30',
                icon: 'task_alt',
                iconColor: 'text-[#4fdbc8]',
                cardBorder: 'border-[#4fdbc8]/30',
                accentBg: 'from-[rgba(79,219,200,0.08)] to-transparent'
            };

            if (stType === 'WAIT') {
                cardTheme = {
                    badge: 'BEKLEME SÜRESİ',
                    badgeBg: 'bg-[rgba(250,204,21,0.15)] text-[#facc15] border-[#facc15]/30',
                    icon: 'timer',
                    iconColor: 'text-[#facc15]',
                    cardBorder: 'border-[#facc15]/40',
                    accentBg: 'from-[rgba(250,204,21,0.08)] to-transparent'
                };
            } else if (stType === 'MEASUREMENT') {
                cardTheme = {
                    badge: 'ÖLÇÜM ADIMI',
                    badgeBg: 'bg-[rgba(168,85,247,0.15)] text-[#d8b4fe] border-[#a855f7]/30',
                    icon: 'straighten',
                    iconColor: 'text-[#c084fc]',
                    cardBorder: 'border-[#a855f7]/40',
                    accentBg: 'from-[rgba(168,85,247,0.08)] to-transparent'
                };
            } else if (stType === 'ADD_SUBSTANCE') {
                cardTheme = {
                    badge: 'MADDE EKLEME',
                    badgeBg: 'bg-[rgba(34,197,94,0.15)] text-[#4ade80] border-[#22c55e]/30',
                    icon: 'science',
                    iconColor: 'text-[#4ade80]',
                    cardBorder: 'border-[#22c55e]/40',
                    accentBg: 'from-[rgba(34,197,94,0.08)] to-transparent'
                };
            }

            let cardContentHtml = '';

            // WAIT adımı içeriği (Canlı Zamanlayıcı)
            if (stType === 'WAIT') {
                const totalSec = step.duration_seconds || 0;
                if (!__yurutucu.timerCalisiyor && __yurutucu.timerKalanSaniye === 0) {
                    __yurutucu.timerKalanSaniye = totalSec;
                    __yurutucu.timerToplamSaniye = totalSec;
                }

                const min = Math.floor(__yurutucu.timerKalanSaniye / 60);
                const sec = __yurutucu.timerKalanSaniye % 60;
                const timeStr = `${String(min).padStart(2, '0')}:${String(sec).padStart(2, '0')}`;

                cardContentHtml = `
                    <div class="flex flex-col items-center text-center py-4 space-y-4">
                        <span class="text-base text-[#e2e8f8] font-medium">${envEsc(step.description || 'Bekleme İşlemi')}</span>
                        <div class="font-mono text-6xl font-black text-[#facc15] tracking-widest bg-[#080e1e]/70 px-8 py-4 rounded-2xl border border-[#facc15]/30 shadow-[0_0_24px_rgba(250,204,21,0.15)]" id="yurutucu-timer-display">
                            ${timeStr}
                        </div>
                        <div class="flex items-center gap-3">
                            <button type="button" onclick="yurutucuTimerBaslatDurdur()" id="btn-timer-toggle" class="px-5 py-2.5 rounded-xl font-bold text-sm bg-[#facc15] text-[#080e1e] hover:bg-[#eab308] transition-all flex items-center gap-2 shadow-lg">
                                <span class="material-symbols-outlined text-[20px]">${__yurutucu.timerCalisiyor ? 'pause' : 'play_arrow'}</span>
                                <span>${__yurutucu.timerCalisiyor ? 'Duraklat' : 'Sayacı Başlat'}</span>
                            </button>
                            <button type="button" onclick="yurutucuTimerSifirla()" class="px-3.5 py-2.5 rounded-xl text-xs font-semibold text-[#b0b8d0] hover:text-white bg-[#111a30] border border-[#1e2d4a] hover:bg-[#1a2542] transition-colors flex items-center gap-1.5">
                                <span class="material-symbols-outlined text-[18px]">replay</span>
                                <span>Sıfırla</span>
                            </button>
                        </div>
                    </div>
                `;
            } else if (stType === 'MEASUREMENT') {
                const desc = step.description || 'Ölçüm Parametresi';
                const curVal = step.measured_value || '';
                const curUnit = step.unit || '';

                cardContentHtml = `
                    <div class="space-y-4 py-2">
                        <div class="text-center">
                            <span class="text-xs uppercase font-bold text-[#c084fc] tracking-wider">Ölçülecek Değer / Talimat</span>
                            <h3 class="text-lg font-bold text-[#e2e8f8] mt-1">${envEsc(desc)}</h3>
                        </div>
                        <div class="max-w-md mx-auto bg-[#080e1e]/60 p-4 rounded-xl border border-[#a855f7]/30 space-y-3">
                            <label class="block text-xs font-semibold text-[#b0b8d0]">Ölçülen Değeri Giriniz:</label>
                            <div class="flex gap-2">
                                <input type="text" id="yurutucu-olcum-val" value="${envEsc(curVal)}" placeholder="Örn: 7.4, 25.5, 0.450" class="flex-1 bg-[#111a30] border border-[#1e2d4a] focus:border-[#a855f7] rounded-lg px-3 py-2 text-sm text-[#e2e8f8] outline-none font-mono">
                                <input type="text" id="yurutucu-olcum-unit" value="${envEsc(curUnit)}" placeholder="Birim (°C, pH...)" class="w-28 bg-[#111a30] border border-[#1e2d4a] focus:border-[#a855f7] rounded-lg px-3 py-2 text-sm text-[#e2e8f8] outline-none">
                            </div>
                        </div>
                    </div>
                `;
            } else if (stType === 'ADD_SUBSTANCE') {
                const sName = step.substance_name || 'Madde Adı';
                const amt = step.amount || '';
                const un = step.unit || '';
                const desc = step.description || '';

                cardContentHtml = `
                    <div class="space-y-4 py-2 text-center">
                        <div class="inline-flex items-center gap-2 px-4 py-1.5 rounded-full bg-[rgba(34,197,94,0.15)] border border-[#22c55e]/30 text-[#4ade80] font-bold text-sm">
                            <span class="material-symbols-outlined text-[20px]">science</span>
                            <span>${envEsc(sName)} • ${envEsc(String(amt))} ${envEsc(un)}</span>
                        </div>
                        <div class="max-w-xl mx-auto">
                            <h3 class="text-lg font-bold text-[#e2e8f8] leading-relaxed">${envEsc(desc || sName + ' maddesini karışıma ekleyin.')}</h3>
                        </div>
                    </div>
                `;
            } else {
                const act = step.action || step.text || '';
                const desc = step.description || '';

                cardContentHtml = `
                    <div class="space-y-3 py-2">
                        <h3 class="text-xl font-bold text-[#e2e8f8] text-center leading-relaxed">${envEsc(act || 'Adım eylemi')}</h3>
                        ${desc ? `<p class="text-sm text-[#b0b8d0] text-center italic max-w-xl mx-auto">${envEsc(desc)}</p>` : ''}
                    </div>
                `;
            }

            body.innerHTML = `
                <div class="max-w-2xl mx-auto space-y-4">
                    <!-- Odak Kartı -->
                    <div class="bg-gradient-to-b ${cardTheme.accentBg} bg-[#0c1427] border ${cardTheme.cardBorder} rounded-2xl p-6 shadow-xl relative overflow-hidden">
                        <div class="flex items-center justify-between mb-4">
                            <span class="px-2.5 py-1 rounded-full text-xs font-bold border ${cardTheme.badgeBg} flex items-center gap-1.5">
                                <span class="material-symbols-outlined text-[16px]">${cardTheme.icon}</span>
                                <span>${cardTheme.badge}</span>
                            </span>
                            <span class="text-xs font-mono text-[#6b7394]">Adım ${idx + 1} / ${total}</span>
                        </div>

                        ${cardContentHtml}
                    </div>
                </div>
            `;

            // Footer Butonları
            footer.innerHTML = `
                <div class="flex items-center gap-2">
                    <button type="button" onclick="kapatProsedurYurutucu()" class="px-3.5 py-2 rounded-lg text-xs font-semibold text-[#6b7394] hover:text-[#ff5451] transition-colors">
                        ✕ İptal Et / Çık
                    </button>
                    ${idx > 0 ? `
                        <button type="button" onclick="yurutucuAdimDegistir(-1)" class="px-4 py-2 rounded-lg text-xs font-bold text-[#b0b8d0] hover:text-white bg-[#111a30] hover:bg-[#1a2542] border border-[#1e2d4a] transition-colors flex items-center gap-1">
                            <span class="material-symbols-outlined text-[16px]">arrow_back</span>
                            <span>Önceki Adım</span>
                        </button>
                    ` : ''}
                </div>

                <button type="button" onclick="yurutucuAdimiTamamlaVeGec()" class="px-6 py-2.5 rounded-xl text-sm font-bold bg-[#4fdbc8] text-[#080e1e] hover:bg-[#3ec4b1] hover:shadow-[0_0_16px_rgba(79,219,200,0.4)] transition-all flex items-center gap-2">
                    <span>✓ Adımı Tamamla ve Geç</span>
                    <span class="material-symbols-outlined text-[18px]">arrow_forward</span>
                </button>
            `;
        }

        window.yurutucuTimerBaslatDurdur = function() {
            if (__yurutucu.timerCalisiyor) {
                // Duraklat
                clearInterval(__yurutucu.timerInterval);
                __yurutucu.timerInterval = null;
                __yurutucu.timerCalisiyor = false;
            } else {
                // Başlat
                if (__yurutucu.timerKalanSaniye <= 0) {
                    __yurutucu.timerKalanSaniye = __yurutucu.timerToplamSaniye || 60;
                }
                __yurutucu.timerCalisiyor = true;
                __yurutucu.timerInterval = setInterval(() => {
                    if (__yurutucu.timerKalanSaniye > 0) {
                        __yurutucu.timerKalanSaniye--;
                        const disp = document.getElementById('yurutucu-timer-display');
                        if (disp) {
                            const m = Math.floor(__yurutucu.timerKalanSaniye / 60);
                            const s = __yurutucu.timerKalanSaniye % 60;
                            disp.textContent = `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
                        }
                    } else {
                        clearInterval(__yurutucu.timerInterval);
                        __yurutucu.timerInterval = null;
                        __yurutucu.timerCalisiyor = false;
                        yurutucuSesCal();
                        prosToastGoster("⏱️ Süre Doldu! Sonraki adıma geçebilirsiniz.");
                        renderYurutucu();
                    }
                }, 1000);
            }
            renderYurutucu();
        };

        window.yurutucuTimerSifirla = function() {
            if (__yurutucu.timerInterval) {
                clearInterval(__yurutucu.timerInterval);
                __yurutucu.timerInterval = null;
            }
            __yurutucu.timerCalisiyor = false;
            __yurutucu.timerKalanSaniye = __yurutucu.timerToplamSaniye || 0;
            renderYurutucu();
        };

        window.yurutucuAdimDegistir = function(delta) {
            if (__yurutucu.timerInterval) {
                clearInterval(__yurutucu.timerInterval);
                __yurutucu.timerInterval = null;
            }
            __yurutucu.timerCalisiyor = false;
            __yurutucu.aktifIndex += delta;
            renderYurutucu();
        };

        window.yurutucuAdimiTamamlaVeGec = function() {
            const idx = __yurutucu.aktifIndex;
            if (idx >= 0 && idx < __yurutucu.adimlar.length) {
                const step = __yurutucu.adimlar[idx];
                const now = new Date();
                const timeStr = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}:${String(now.getSeconds()).padStart(2, '0')}`;
                step.completed_at = timeStr;

                // Ölçüm değeri girildiyse kaydet
                const valInput = document.getElementById('yurutucu-olcum-val');
                const unitInput = document.getElementById('yurutucu-olcum-unit');
                if (valInput) step.measured_value = valInput.value.trim();
                if (unitInput && unitInput.value.trim()) step.unit = unitInput.value.trim();

                yurutucuIlerlemeKaydet();
            }

            if (__yurutucu.timerInterval) {
                clearInterval(__yurutucu.timerInterval);
                __yurutucu.timerInterval = null;
            }
            __yurutucu.timerCalisiyor = false;
            __yurutucu.timerKalanSaniye = 0;

            __yurutucu.aktifIndex++;
            renderYurutucu();
        };

        window.yurutucuKimyasalDetay = function(mIdx) {
            const m = __yurutucu.malzemeler[mIdx];
            if (!m) return;
            const envItem = prosEnvBul(m.env_id || m.inventory_id);
            const ad = m.name || m.isim || 'Kimyasal';

            if (!envItem) {
                showModernAlert(`Kimyasal: ${ad}`, `Bu kimyasal için envanterde kayıtlı ek dolap/lokasyon bilgisi bulunmamaktadır.\nİstenen Miktar: ${m.amount || m.miktar || ''} ${m.unit || m.birim || ''}\n${m.description || m.aciklama || ''}`, 'info');
                return;
            }

            const info = [
                `📍 Konum / Dolap: ${envItem.lokasyon || 'Belirtilmemiş'}`,
                `🌡️ Saklama Koşulu: ${envItem.saklama_kosulu || 'Oda Sıcaklığı'}`,
                `⏳ Son Kullanma Tarihi: ${envItem.son_kullanma || envItem.skt || 'Belirtilmemiş'}`,
                `📊 Güncel Stok: ${envItem.miktar} ${envItem.birim || ''}`,
                `⚠️ Uyarı Eşiği: ${envItem.uyari_esigi || '0'}`,
                envItem.notlar ? `ℹ️ Ek Bilgi: ${envItem.notlar}` : ''
            ].filter(Boolean).join('\n');

            showModernAlert(`Kimyasal Detayı: ${ad}`, info, 'info');
        };
