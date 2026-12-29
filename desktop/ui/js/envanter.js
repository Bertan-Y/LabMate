
        function envEsc(s) {
            return String(s == null ? '' : s)
                .replace(/&/g, '&amp;')
                .replace(/</g, '&lt;')
                .replace(/>/g, '&gt;')
                .replace(/"/g, '&quot;')
                .replace(/'/g, '&#39;');
        }

        function envGosterSayi(v) {
            if (v == null || v === '') return '-';
            const n = typeof v === 'number' ? v : parseFloat(String(v).trim().replace(',', '.'));
            if (!Number.isFinite(n)) return String(v);
            return String(Math.round(n * 1000) / 1000);
        }

        function envSayi(v, varsayilan) {
            if (v == null || v === '') return varsayilan;
            const s = String(v).trim().replace(',', '.');
            const n = parseFloat(s);
            return isFinite(n) ? n : varsayilan;
        }

        function envDusukStokMu(kayit) {
            if (!kayit) return false;
            const esik = envSayi(kayit.uyari_esigi, 0);
            if (!(esik > 0)) return false;
            return envSayi(kayit.miktar, 0) <= esik;
        }

        function envKapsamRozeti(kapsam) {
            if (kapsam === 'lab') {
                return '<span class="inline-flex items-center gap-1 px-2 py-0.5 rounded text-[10px] font-bold bg-[rgba(128,131,255,0.15)] border border-[#8083ff]/40 text-[#8083ff] whitespace-nowrap" title="Lab: tüm projelerimde görünür">🌐 Lab</span>';
            }
            return '<span class="inline-flex items-center gap-1 px-2 py-0.5 rounded text-[10px] font-bold bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] whitespace-nowrap" title="Proje özel">🔒 Proje</span>';
        }

        function envKapsamEtiketi(i) {
            const ad = (i && i.ad) ? String(i.ad) : '';
            if (!ad) return '-';
            const ek = (i && i.kapsam === 'lab') ? ' - laboratuvar envanteri' : ' - proje';
            return envEsc(ad + ek);
        }

        function envSaat(iso) {
            if (!iso) return '';
            const d = new Date(iso);
            if (isNaN(d.getTime())) return '';
            return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0');
        }

        function renderEnvanterDurum() {
            const metin = document.getElementById('envanter-durum-metin');
            const not = document.getElementById('envanter-son-esitleme');
            if (!metin) return;
            const data = window.currentProjectData;
            const durum = (data && data.envanter_durum) || {};
            const guncel = data && data.envanter_guncel;
            if (durum.senkron) {
                metin.innerHTML = '<span class="material-symbols-outlined text-[14px] animate-spin align-middle">sync</span> Senkronize ediliyor…';
                metin.className = 'flex items-center gap-1 font-bold ' + (guncel ? 'text-[#4fdbc8]' : 'text-[#facc15]');
            } else if (durum.offline) {
                metin.innerHTML = '<span class="material-symbols-outlined text-[14px] align-middle">cloud_off</span> Çevrimdışı — yerel liste';
                metin.className = 'flex items-center gap-1 font-bold text-[#ff5451]';
            } else {
                metin.innerHTML = '';
                metin.className = '';
            }
            if (not) {
                const saat = envSaat(durum.son_esitleme);
                not.innerText = saat ? ('Son eşitleme: ' + saat) : '';
            }
        }

        function esitleEnvanter() {
            if (pyBackend && pyBackend.esitle_envanter) {
                pyBackend.esitle_envanter();
            } else {
                showModernAlert('Bağlantı Hatası', 'Backend bağlantısı kurulamadı.', 'critical');
            }
        }

        var envKayitIndex = {};
        let aktifEnvanterSekme = null;

        function setEnvanterSekme(sekme) {
            aktifEnvanterSekme = (sekme === 'lab') ? 'lab' : 'proje';
            renderEnvanter();
        }
        window.setEnvanterSekme = setEnvanterSekme;

        function renderEnvanter() {
            renderEnvanterDurum();
            if (!window.currentProjectData) return;
            const data = window.currentProjectData;
            const sekme = aktifEnvanterSekme || (data.active_pid ? 'proje' : 'lab');

            const tumItems = (data.active_project && data.active_project.envanter) || data.envanter || [];
            const projeItems = tumItems.filter(i => i && i.kapsam !== 'lab');
            const labItems = tumItems.filter(i => i && i.kapsam === 'lab');

            const countProjeEl = document.getElementById('env-count-proje');
            const countLabEl = document.getElementById('env-count-lab');
            if (countProjeEl) countProjeEl.innerText = String(projeItems.length);
            if (countLabEl) countLabEl.innerText = String(labItems.length);

            const tabProje = document.getElementById('env-tab-proje');
            const tabLab = document.getElementById('env-tab-lab');
            const pasifCls = 'px-3.5 py-2 rounded border border-[#1e2d4a] bg-[#111a30] text-[#b0b8d0] hover:text-[#e2e8f8] hover:border-[#2c3f66] text-xs font-bold flex items-center gap-2 transition-all cursor-pointer';
            if (tabProje) {
                tabProje.className = (sekme === 'proje')
                    ? 'px-3.5 py-2 rounded border border-[#4fdbc8]/60 bg-[rgba(79,219,200,0.12)] text-[#4fdbc8] shadow-[0_0_12px_rgba(79,219,200,0.15)] text-xs font-bold flex items-center gap-2 transition-all cursor-pointer'
                    : pasifCls;
            }
            if (tabLab) {
                tabLab.className = (sekme === 'lab')
                    ? 'px-3.5 py-2 rounded border border-[#8083ff]/60 bg-[rgba(128,131,255,0.15)] text-[#8083ff] shadow-[0_0_12px_rgba(128,131,255,0.15)] text-xs font-bold flex items-center gap-2 transition-all cursor-pointer'
                    : pasifCls;
            }
            if (countProjeEl) {
                countProjeEl.className = (sekme === 'proje')
                    ? 'px-1.5 py-0.5 rounded bg-[rgba(79,219,200,0.2)] text-[#4fdbc8] text-[10px] font-mono'
                    : 'px-1.5 py-0.5 rounded bg-[#1e2d4a] text-[#b0b8d0] text-[10px] font-mono';
            }
            if (countLabEl) {
                countLabEl.className = (sekme === 'lab')
                    ? 'px-1.5 py-0.5 rounded bg-[rgba(128,131,255,0.25)] text-[#8083ff] text-[10px] font-mono'
                    : 'px-1.5 py-0.5 rounded bg-[#1e2d4a] text-[#b0b8d0] text-[10px] font-mono';
            }

            const titleEl = document.getElementById('envanter-title');
            if (titleEl) {
                if (sekme === 'lab') {
                    titleEl.innerText = "Lab Envanteri";
                } else {
                    titleEl.innerText = (data.stats && data.stats.active_project_name)
                        ? data.stats.active_project_name + " Envanteri"
                        : "Proje Envanteri";
                }
            }

            const list = document.getElementById('project-envanter-list');
            list.innerHTML = '';
            envKayitIndex = {};

            let items = (sekme === 'lab') ? labItems : projeItems;
            const searchEl = document.getElementById('envanter-search');
            const search = searchEl ? String(searchEl.value || '').trim() : '';

            if (search) {
                items = items.filter(i => esnekEslesirMi(search, i.ad) || esnekEslesirMi(search, i.lokasyon));
            }

            if (items.length === 0) {
                const bosMesaj = sekme === 'lab'
                    ? 'Lab envanterinde kayıt bulunamadı.'
                    : 'Proje envanterinde kayıt bulunamadı.';
                list.innerHTML = `<tr><td colspan="8" class="px-6 py-8 text-center text-[#6b7394]">${bosMesaj}</td></tr>`;
                return;
            }

            items.forEach(i => {
                const eid = String(i.eid || '');
                if (eid) envKayitIndex[eid] = i;
                const dusuk = envDusukStokMu(i);
                const tr = document.createElement('tr');
                tr.className = dusuk
                    ? "border-b border-[#1e2d4a] cursor-pointer transition-colors env-dusuk-stok"
                    : "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] cursor-pointer transition-colors";
                if (eid) {
                    tr.onclick = () => openEnvanterDetay(eid);
                }

                const esikGoster = envEsc(envGosterSayi(i.uyari_esigi));
                const esikHucre = dusuk
                    ? `<span class="font-bold text-[#ff5451]">${esikGoster}</span>`
                    : `<span class="text-[#b0b8d0]">${esikGoster}</span>`;

                tr.innerHTML = `
                    <td class="px-6 py-3">${envKapsamRozeti(i.kapsam)}</td>
                    <td class="px-6 py-3 font-medium text-[#e2e8f8]">${envKapsamEtiketi(i)}</td>
                    <td class="px-6 py-3 text-[#b0b8d0]">${envEsc(envGosterSayi(i.miktar))} ${envEsc(i.birim || "")}</td>
                    <td class="px-6 py-3 text-[#b0b8d0]">${envEsc(i.skt || "-")}</td>
                    <td class="px-6 py-3 text-[#b0b8d0]">${envEsc(i.saklama_kosulu || "-")}</td>
                    <td class="px-6 py-3 text-[#b0b8d0]">${envEsc(i.lokasyon || "-")}</td>
                    <td class="px-6 py-3">${esikHucre}</td>
                    <td class="px-6 py-3 text-right whitespace-nowrap"></td>
                `;

                const islemHucre = tr.lastElementChild;
                const duzenleBtn = document.createElement('button');
                duzenleBtn.className = 'p-1 bg-transparent text-[#4fdbc8] hover:bg-[rgba(79,219,200,0.1)] rounded transition-all border-none outline-none mr-1';
                duzenleBtn.title = 'Düzenle';
                duzenleBtn.innerHTML = '<span class="material-symbols-outlined text-[20px] align-middle">edit</span>';
                duzenleBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    editEnvanter(eid);
                };
                const silBtn = document.createElement('button');
                silBtn.className = 'p-1 bg-transparent text-[#ff5451] hover:bg-[rgba(255,84,81,0.1)] rounded transition-all border-none outline-none';
                silBtn.title = 'Sil';
                silBtn.innerHTML = '<span class="material-symbols-outlined text-[20px] align-middle">delete</span>';
                silBtn.onclick = function (ev) {
                    ev.stopPropagation();
                    // Native onay penceresi yerine kuyruklu onay modali (Qt WebEngine'de donuyordu)
                    showCustomConfirm('Silme Onayı', 'Emin misiniz?', function (onay) {
                        if (onay && pyBackend && pyBackend.delete_envanter) {
                            pyBackend.delete_envanter(eid || String(i.ad || ''));
                        }
                    });
                };
                islemHucre.appendChild(duzenleBtn);
                islemHucre.appendChild(silBtn);
                list.appendChild(tr);
            });
        }

        function envKapsamGuncelle() {
            const secili = document.querySelector('input[name="env-kapsam"]:checked');
            const kapsam = secili ? secili.value : 'proje';
            const projeDiv = document.getElementById('env-proje-secimi');
            const aciklama = document.getElementById('env-kapsam-aciklama');
            if (kapsam === 'lab') {
                if (projeDiv) projeDiv.classList.add('hidden');
                if (aciklama) aciklama.innerText = 'Lab: oluşturduğum tüm projelerimde görünür (+ bağladıklarım)';
            } else {
                if (projeDiv) projeDiv.classList.remove('hidden');
                if (aciklama) aciklama.innerText = 'Proje özel: yalnızca seçtiğiniz projelerde görünür.';
            }
        }

        function envProjeListesiniDoldur(seciliSet) {
            const container = document.getElementById('env-proje-listesi');
            if (!container) return;
            container.innerHTML = '';
            const projects = (window.currentProjectData && window.currentProjectData.projects) || [];
            if (projects.length === 0) {
                container.innerHTML = '<span class="text-xs text-[#6b7394]">Proje bulunamadı.</span>';
                return;
            }
            projects.forEach(p => {
                const id = String(p.id);
                const label = document.createElement('label');
                label.className = 'flex items-center gap-2 text-sm text-[#b0b8d0] cursor-pointer hover:text-[#e2e8f8]';
                const cb = document.createElement('input');
                cb.type = 'checkbox';
                cb.value = id;
                cb.className = 'accent-[#4fdbc8]';
                cb.checked = seciliSet.has(id);
                label.appendChild(cb);
                label.appendChild(document.createTextNode(p.ad || id));
                container.appendChild(label);
            });
        }

        function envFormuSifirla() {
            document.getElementById('env-eid').value = '';
            document.getElementById('env-ad').value = '';
            document.getElementById('env-miktar').value = '';
            document.getElementById('env-birim').value = 'mL';
            document.getElementById('env-skt').value = '';
            document.getElementById('env-saklama').value = 'Oda Sıcaklığı';
            document.getElementById('env-lokasyon').value = '';
            document.getElementById('env-uyari').value = '';
            document.getElementById('env-notlar').value = '';
            document.getElementById('env-mw').value = '';
            document.getElementById('env-formul').value = '';
            document.getElementById('env-cas').value = '';
            const aktifPid = (window.currentProjectData && window.currentProjectData.active_pid) || '';
            const sekme = aktifEnvanterSekme || (aktifPid ? 'proje' : 'lab');
            const varsayilanLab = (sekme === 'lab') || !aktifPid;
            const rProje = document.querySelector('input[name="env-kapsam"][value="proje"]');
            const rLab = document.querySelector('input[name="env-kapsam"][value="lab"]');
            if (rProje) rProje.checked = !varsayilanLab;
            if (rLab) rLab.checked = varsayilanLab;
            envProjeListesiniDoldur(new Set(aktifPid ? [String(aktifPid)] : []));
            envKapsamGuncelle();
        }

        function envFormuDoldur(rec) {
            document.getElementById('env-eid').value = rec.eid || '';
            document.getElementById('env-ad').value = rec.ad || '';
            document.getElementById('env-miktar').value = (rec.miktar == null || rec.miktar === '') ? '' : envGosterSayi(rec.miktar);
            const birim = document.getElementById('env-birim');
            const birimDeger = rec.birim || 'mL';
            let bilinen = false;
            for (let i = 0; i < birim.options.length; i++) {
                if (birim.options[i].value === birimDeger) { bilinen = true; break; }
            }
            birim.value = bilinen ? birimDeger : 'mL';
            if (!bilinen && birimDeger) {
                const opt = document.createElement('option');
                opt.value = birimDeger;
                opt.textContent = birimDeger;
                birim.appendChild(opt);
                birim.value = birimDeger;
            }
            document.getElementById('env-skt').value = rec.skt || '';
            document.getElementById('env-saklama').value = rec.saklama_kosulu || 'Oda Sıcaklığı';
            document.getElementById('env-lokasyon').value = rec.lokasyon || '';
            document.getElementById('env-uyari').value = (rec.uyari_esigi == null || rec.uyari_esigi === '') ? '' : envGosterSayi(rec.uyari_esigi);
            document.getElementById('env-notlar').value = rec.notlar || '';
            document.getElementById('env-mw').value = (rec.mol_agirligi == null || rec.mol_agirligi === '') ? '' : envGosterSayi(rec.mol_agirligi);
            document.getElementById('env-formul').value = rec.formul || '';
            document.getElementById('env-cas').value = rec.cas || '';
            const kapsam = rec.kapsam === 'lab' ? 'lab' : 'proje';
            const rProje = document.querySelector('input[name="env-kapsam"][value="proje"]');
            const rLab = document.querySelector('input[name="env-kapsam"][value="lab"]');
            if (rProje) rProje.checked = kapsam === 'proje';
            if (rLab) rLab.checked = kapsam === 'lab';
            const secili = new Set((rec.proje_ids || []).map(x => String(x)));
            envProjeListesiniDoldur(secili);
            envKapsamGuncelle();
        }

        function toggleEnvanterModal(show, rec) {
            const modal = document.getElementById('envanter-modal');
            if (show) {
                const baslik = document.getElementById('envanter-modal-title');
                if (rec) {
                    if (baslik) baslik.innerText = 'Envanter Kaydını Düzenle';
                    envFormuDoldur(rec);
                } else {
                    if (baslik) baslik.innerText = 'Yeni Envanter Kaydı';
                    envFormuSifirla();
                }
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }

        function editEnvanter(eid) {
            const rec = envKayitIndex[String(eid || '')];
            if (!rec) {
                showModernAlert('Kayıt Bulunamadı', 'Düzenlenecek envanter kaydı bulunamadı.', 'warning');
                return;
            }
            toggleEnvanterModal(true, rec);
        }

        function submitEnvanter() {
            const ad = document.getElementById('env-ad').value.trim();
            const miktarRaw = document.getElementById('env-miktar').value;

            if (!ad || miktarRaw === '') {
                showModernAlert('Eksik Alan', 'Lütfen zorunlu alanları (Ad ve Miktar) doldurunuz.', 'warning');
                return;
            }

            const secili = document.querySelector('input[name="env-kapsam"]:checked');
            const kapsam = secili ? secili.value : 'proje';
            let proje_ids = [];
            if (kapsam === 'proje') {
                proje_ids = Array.from(document.querySelectorAll('#env-proje-listesi input[type="checkbox"]:checked'))
                    .map(c => String(c.value));
                if (proje_ids.length === 0) {
                    showModernAlert('Eksik Alan', 'Proje özel kapsamda en az bir proje seçmelisiniz.', 'warning');
                    return;
                }
            }

            const data = {
                kapsam: kapsam,
                proje_ids: proje_ids,
                ad: ad,
                miktar: envSayi(miktarRaw, 0),
                birim: document.getElementById('env-birim').value,
                skt: document.getElementById('env-skt').value.trim(),
                saklama_kosulu: document.getElementById('env-saklama').value,
                lokasyon: document.getElementById('env-lokasyon').value.trim(),
                uyari_esigi: envSayi(document.getElementById('env-uyari').value, 0),
                notlar: document.getElementById('env-notlar').value.trim(),
                mol_agirligi: envSayi(document.getElementById('env-mw').value, null),
                formul: document.getElementById('env-formul').value.trim(),
                cas: document.getElementById('env-cas').value.trim()
            };

            const eid = document.getElementById('env-eid').value.trim();
            if (eid) {
                data.eid = eid;
            } else {
                data.tarih = new Date().toISOString().split('T')[0];
            }

            if (pyBackend && pyBackend.save_envanter_html) {
                pyBackend.save_envanter_html(JSON.stringify(data));
            } else {
                showModernAlert('Bağlantı Hatası', 'Backend bağlantısı kurulamadı.', 'critical');
            }

            toggleEnvanterModal(false);
        }

        var envDetailBeklemede = false;
        var envDetay = null;

        function openEnvanterDetay(eid) {
            const temiz = String(eid || '').trim();
            if (!temiz) return;
            if (pyBackend && pyBackend.envanter_detay) {
                envDetailBeklemede = true;
                pyBackend.envanter_detay(temiz);
            } else {
                showModernAlert('Bağlantı Hatası', 'Backend bağlantısı kurulamadı.', 'critical');
            }
        }

        function toggleEnvanterViewModal(show) {
            const modal = document.getElementById('envanter-view-modal');
            if (!modal) return;
            if (show) {
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }

        function envProjeAdi(pid) {
            const id = String(pid || '');
            const baglanabilir = (envDetay && envDetay.baglanabilir) || [];
            const hit = baglanabilir.find(p => String(p.id) === id);
            if (hit) return hit.ad || id;
            const projects = (window.currentProjectData && window.currentProjectData.projects) || [];
            const hit2 = projects.find(p => String(p.id) === id);
            return (hit2 && hit2.ad) || id;
        }

        function envBagliListeyiCiz() {
            const tbody = document.getElementById('view-env-bagli-projeler');
            if (!tbody) return;
            tbody.innerHTML = '';
            const bagli = (envDetay && envDetay.bagli) || [];
            if (bagli.length === 0) {
                tbody.innerHTML = '<tr><td class="px-4 py-4 text-center text-[#6b7394] text-sm">Bağlı proje yok.</td></tr>';
                return;
            }
            bagli.forEach(pid => {
                const tr = document.createElement('tr');
                tr.className = 'border-b border-[#1e2d4a]';

                const adHucre = document.createElement('td');
                adHucre.className = 'px-4 py-2 font-medium text-[#e2e8f8]';
                adHucre.textContent = envProjeAdi(pid);

                const islemHucre = document.createElement('td');
                islemHucre.className = 'px-4 py-2 text-right';
                const cikarBtn = document.createElement('button');
                cikarBtn.className = 'p-1 text-[#ff5451] hover:bg-[rgba(255,84,81,0.1)] rounded transition-all border-none outline-none';
                cikarBtn.title = 'Bağlantıyı Kaldır';
                cikarBtn.innerHTML = '<span class="material-symbols-outlined text-[18px] align-middle">link_off</span>';
                cikarBtn.onclick = function () {
                    cikarEnvanterBagi(pid);
                };
                islemHucre.appendChild(cikarBtn);

                tr.appendChild(adHucre);
                tr.appendChild(islemHucre);
                tbody.appendChild(tr);
            });
        }

        function renderEnvanterDetay(detay) {
            if (!detay) return;
            const kayit = detay.kayit ? detay.kayit : detay;
            if (!kayit || !kayit.eid) return;
            const baglanabilir = detay.baglanabilir_projeler
                || ((window.currentProjectData && window.currentProjectData.projects) || []).map(p => ({ id: String(p.id), ad: p.ad }));
            const bagli = (detay.bagli_projeler || kayit.bagli_projeler || []).map(x => String(x));
            envDetay = { kayit: kayit, baglanabilir: baglanabilir, bagli: bagli };

            document.getElementById('view-env-ad').innerText = kayit.ad || 'Envanter Detayı';
            const rozet = document.getElementById('view-env-kapsam');
            if (rozet) {
                if (kayit.kapsam === 'lab') {
                    rozet.innerText = '🌐 Laboratuvar envanteri';
                    rozet.className = 'text-[10px] font-bold px-2 py-0.5 rounded border bg-[rgba(128,131,255,0.15)] border-[#8083ff]/40 text-[#8083ff] shrink-0';
                } else {
                    rozet.innerText = '🔒 Proje envanteri';
                    rozet.className = 'text-[10px] font-bold px-2 py-0.5 rounded border bg-[rgba(79,219,200,0.1)] border-[#4fdbc8]/30 text-[#4fdbc8] shrink-0';
                }
            }

            document.getElementById('view-env-miktar').innerText = envGosterSayi(kayit.miktar);
            document.getElementById('view-env-birim').innerText = kayit.birim || '-';
            document.getElementById('view-env-skt').innerText = kayit.skt || '-';
            document.getElementById('view-env-saklama').innerText = kayit.saklama_kosulu || '-';
            document.getElementById('view-env-lokasyon').innerText = kayit.lokasyon || '-';
            const esikEl = document.getElementById('view-env-esik');
            esikEl.innerText = envGosterSayi(kayit.uyari_esigi);
            esikEl.className = 'text-sm ' + (envDusukStokMu(kayit) ? 'font-bold text-[#ff5451]' : 'text-[#b0b8d0]');
            document.getElementById('view-env-tarih').innerText = kayit.tarih || '-';
            document.getElementById('view-env-sahip').innerText = kayit.sahip || '-';
            const mwEl = document.getElementById('view-env-mw');
            if (mwEl) mwEl.innerText = (kayit.mol_agirligi != null && kayit.mol_agirligi !== '') ? envGosterSayi(kayit.mol_agirligi) : '-';
            const formulEl = document.getElementById('view-env-formul');
            if (formulEl) formulEl.innerText = kayit.formul || '-';
            const casEl = document.getElementById('view-env-cas');
            if (casEl) casEl.innerText = kayit.cas || '-';
            document.getElementById('view-env-notlar').innerText = kayit.notlar || '-';

            const editBtn = document.getElementById('view-env-edit-btn');
            if (editBtn) {
                editBtn.onclick = function () {
                    toggleEnvanterViewModal(false);
                    const eid = String(kayit.eid || '');
                    const rec = envKayitIndex[eid] || kayit;
                    envKayitIndex[eid] = rec;
                    toggleEnvanterModal(true, rec);
                };
            }

            const panel = document.getElementById('env-bagla-panel');
            if (panel) panel.classList.add('hidden');
            envBagliListeyiCiz();
            toggleEnvanterViewModal(true);
        }

        function envBaglaPanelAc() {
            if (!envDetay) return;
            const container = document.getElementById('env-bagla-listesi');
            const panel = document.getElementById('env-bagla-panel');
            if (!container || !panel) return;
            container.innerHTML = '';
            const baglanabilir = envDetay.baglanabilir || [];
            if (baglanabilir.length === 0) {
                container.innerHTML = '<span class="text-xs text-[#6b7394]">Bağlanabilir proje bulunamadı.</span>';
            } else {
                const bagliSet = new Set(envDetay.bagli);
                baglanabilir.forEach(p => {
                    const id = String(p.id);
                    const label = document.createElement('label');
                    label.className = 'flex items-center gap-2 text-sm text-[#b0b8d0] cursor-pointer hover:text-[#e2e8f8]';
                    const cb = document.createElement('input');
                    cb.type = 'checkbox';
                    cb.value = id;
                    cb.className = 'accent-[#4fdbc8]';
                    cb.checked = bagliSet.has(id);
                    label.appendChild(cb);
                    label.appendChild(document.createTextNode(p.ad || id));
                    container.appendChild(label);
                });
            }
            panel.classList.remove('hidden');
        }

        function envBaglaPanelKapat() {
            const panel = document.getElementById('env-bagla-panel');
            if (panel) panel.classList.add('hidden');
        }

        function envBagKaydet() {
            if (!envDetay || !envDetay.kayit) return;
            const eid = String(envDetay.kayit.eid || '');
            if (!eid) return;
            const onceki = new Set(envDetay.bagli);
            const secili = new Set(
                Array.from(document.querySelectorAll('#env-bagla-listesi input[type="checkbox"]:checked'))
                    .map(c => String(c.value))
            );
            if (pyBackend) {
                secili.forEach(pid => {
                    if (!onceki.has(pid) && pyBackend.bagla_envanter_html) {
                        pyBackend.bagla_envanter_html(eid, pid);
                    }
                });
                onceki.forEach(pid => {
                    if (!secili.has(pid) && pyBackend.cikar_bag_envanter_html) {
                        pyBackend.cikar_bag_envanter_html(eid, pid);
                    }
                });
            }
            envDetay.bagli = Array.from(secili);
            envBagliListeyiCiz();
            envBaglaPanelKapat();
            if (pyBackend && pyBackend.envanter_detay) {
                envDetailBeklemede = true;
                pyBackend.envanter_detay(eid);
            }
        }

        function cikarEnvanterBagi(pid) {
            if (!envDetay || !envDetay.kayit) return;
            const eid = String(envDetay.kayit.eid || '');
            const hedef = String(pid || '');
            if (!eid || !hedef) return;
            if (pyBackend && pyBackend.cikar_bag_envanter_html) {
                pyBackend.cikar_bag_envanter_html(eid, hedef);
            }
            envDetay.bagli = envDetay.bagli.filter(x => String(x) !== hedef);
            envBagliListeyiCiz();
            if (pyBackend && pyBackend.envanter_detay) {
                envDetailBeklemede = true;
                pyBackend.envanter_detay(eid);
            }
        }

        var envToastKuyruk = [];
        var envToastAktifEid = null;
        var envToastKapatilan = {};

        function envToastKonteyner() {
            let c = document.getElementById('env-toast-container');
            if (!c) {
                c = document.createElement('div');
                c.id = 'env-toast-container';
                c.className = 'fixed top-20 right-4 z-[90] flex flex-col gap-2 w-80 pointer-events-none';
                document.body.appendChild(c);
            }
            return c;
        }

        function envToastGoster(kayit) {
            const eid = String(kayit.eid || '');
            envToastAktifEid = eid;
            const container = envToastKonteyner();
            const toast = document.createElement('div');
            toast.className = 'glass-panel-2 border border-[#facc15]/50 rounded-lg p-3 shadow-[0_0_20px_rgba(250,191,36,0.15)] pointer-events-auto flex gap-2 items-start';
            toast.setAttribute('role', 'alert');

            const ikon = document.createElement('span');
            ikon.className = 'material-symbols-outlined text-[#facc15] text-[20px] shrink-0';
            ikon.innerText = 'warning';

            const metin = document.createElement('div');
            metin.className = 'flex-1 text-sm text-[#e2e8f8] leading-snug';
            metin.innerText = '⚠ ' + (kayit.ad || '-') + ': ' + envGosterSayi(kayit.miktar) + ' ' + (kayit.birim || '') +
                ' kaldı (eşik: ' + envGosterSayi(kayit.uyari_esigi) + ')';

            const kapat = document.createElement('button');
            kapat.className = 'shrink-0 px-2 py-1 bg-[#1e2d4a] text-[#b0b8d0] hover:text-white transition-colors rounded text-xs font-bold border-none cursor-pointer';
            kapat.innerText = 'Kapat';
            kapat.onclick = () => envToastKapat(eid, toast);

            toast.appendChild(ikon);
            toast.appendChild(metin);
            toast.appendChild(kapat);
            container.appendChild(toast);
            setTimeout(function () {
                if (toast.parentNode) envToastKapat(eid, toast);
            }, 8000);
        }

        function envToastKapat(eid, toastEl) {
            const id = String(eid || '');
            if (id) envToastKapatilan[id] = true;
            if (toastEl && toastEl.parentNode) toastEl.parentNode.removeChild(toastEl);
            if (id && envToastAktifEid === id) envToastAktifEid = null;
            if (id && pyBackend && pyBackend.envanter_uyarisini_kapat) {
                pyBackend.envanter_uyarisini_kapat(id);
            }
            envToastKuyrugaSonraki();
        }

        function envToastKuyrugaSonraki() {
            if (envToastAktifEid) return;
            while (envToastKuyruk.length > 0) {
                const sonraki = envToastKuyruk.shift();
                const id = String(sonraki.eid || '');
                if (!id || envToastKapatilan[id]) continue;
                envToastGoster(sonraki);
                return;
            }
        }

        function handleEnvanterPayload(data) {
            const uyarilar = Array.isArray(data.envanter_uyarilari) ? data.envanter_uyarilari : [];
            uyarilar.forEach(u => {
                const id = String((u && u.eid) || '');
                if (!id || envToastKapatilan[id]) return;
                if (envToastAktifEid === id) return;
                if (envToastKuyruk.some(x => String(x.eid) === id)) return;
                envToastKuyruk.push(u);
            });
            envToastKuyrugaSonraki();

            if (envDetailBeklemede) {
                envDetailBeklemede = false;
                if (data.envanter_detay) {
                    renderEnvanterDetay(data.envanter_detay);
                }
            }
        }
        window.debouncedRenderEnvanter = debounce(renderEnvanter, 200);

        // Faz 1 #3: GS1 Barkod Çöz ve Sipariş Listesi
        function _envInvokeSlot(slotFn, args, onSuccess, onError) {
            if (typeof slotFn !== 'function') {
                if (onError) onError(new Error('Slot mevcut değil'));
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

        function _envParseJson(raw, fallback) {
            if (raw == null || raw === '') return fallback;
            if (typeof raw === 'string') {
                try { return JSON.parse(raw); } catch (e) { return fallback; }
            }
            return raw;
        }

        function closeEnvanterAkilliPanel() {
            const panel = document.getElementById('env-akilli-panel');
            if (panel) panel.classList.add('hidden');
        }
        window.closeEnvanterAkilliPanel = closeEnvanterAkilliPanel;

        function renderGs1Sonuc(veri) {
            const panel = document.getElementById('env-akilli-panel');
            const baslik = document.getElementById('env-akilli-baslik');
            const icerik = document.getElementById('env-akilli-icerik');
            if (!panel || !icerik) return;
            if (baslik) baslik.innerText = '📦 GS1 Barkod Ayrıştırma Sonucu';

            const escFn = typeof escapeHtml === 'function' ? escapeHtml : envEsc;
            const v = veri || {};
            const gtinBadge = v.gtin
                ? (v.gtin_gecerli
                    ? '<span class="px-1.5 py-0.5 rounded text-[10px] font-bold bg-[rgba(45,212,168,0.15)] border border-[#2dd4a8]/40 text-[#2dd4a8]">Geçerli</span>'
                    : '<span class="px-1.5 py-0.5 rounded text-[10px] font-bold bg-[rgba(255,84,81,0.15)] border border-[#ff5451]/40 text-[#ff5451]">Hatalı Checksum</span>')
                : '';

            icerik.innerHTML =
                '<div class="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">' +
                    '<div class="p-2.5 rounded bg-[#111a30] border border-[#1e2d4a]">' +
                        '<div class="text-[10px] text-[#6b7394] uppercase font-bold">Biçim</div>' +
                        '<div class="text-[#e2e8f8] font-mono mt-1">' + escFn(v.format || 'bilinmeyen') + '</div>' +
                    '</div>' +
                    '<div class="p-2.5 rounded bg-[#111a30] border border-[#1e2d4a]">' +
                        '<div class="text-[10px] text-[#6b7394] uppercase font-bold">GTIN</div>' +
                        '<div class="text-[#4fdbc8] font-mono mt-1 flex items-center gap-1.5 flex-wrap">' + escFn(v.gtin || '-') + ' ' + gtinBadge + '</div>' +
                    '</div>' +
                    '<div class="p-2.5 rounded bg-[#111a30] border border-[#1e2d4a]">' +
                        '<div class="text-[10px] text-[#6b7394] uppercase font-bold">Lot / Parti</div>' +
                        '<div class="text-[#e2e8f8] font-mono mt-1">' + escFn(v.lot || '-') + '</div>' +
                    '</div>' +
                    '<div class="p-2.5 rounded bg-[#111a30] border border-[#1e2d4a]">' +
                        '<div class="text-[10px] text-[#6b7394] uppercase font-bold">SKT</div>' +
                        '<div class="text-[#ffd166] font-mono mt-1">' + escFn(v.skt || '-') + '</div>' +
                    '</div>' +
                    '<div class="p-2.5 rounded bg-[#111a30] border border-[#1e2d4a]">' +
                        '<div class="text-[10px] text-[#6b7394] uppercase font-bold">Seri No</div>' +
                        '<div class="text-[#e2e8f8] font-mono mt-1">' + escFn(v.seri_no || '-') + '</div>' +
                    '</div>' +
                '</div>';
            panel.classList.remove('hidden');
        }
        window.renderGs1Sonuc = renderGs1Sonuc;

        function parseGs1Barkod() {
            const input = document.getElementById('env-gs1-input');
            const barkod = input ? String(input.value || '').trim() : '';
            if (!barkod) {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Barkod Gerekli', 'Lütfen ayrıştırılacak bir GS1 veya EAN barkod girin.', 'warning');
                }
                return;
            }
            if (typeof pyBackend === 'undefined' || !pyBackend || typeof pyBackend.gs1_barkod_ayristir !== 'function') {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Bağlantı Hatası', 'GS1 ayrıştırma servisi kullanılamıyor.', 'critical');
                }
                return;
            }
            _envInvokeSlot(
                pyBackend.gs1_barkod_ayristir,
                [barkod],
                function (raw) {
                    renderGs1Sonuc(_envParseJson(raw, {}));
                },
                function () {
                    if (typeof showModernAlert === 'function') {
                        showModernAlert('Hata', 'Barkod ayrıştırılamadı.', 'critical');
                    }
                }
            );
        }
        window.parseGs1Barkod = parseGs1Barkod;

        function renderSiparisListesi(liste) {
            const panel = document.getElementById('env-akilli-panel');
            const baslik = document.getElementById('env-akilli-baslik');
            const icerik = document.getElementById('env-akilli-icerik');
            if (!panel || !icerik) return;
            if (baslik) baslik.innerText = '🛒 Kritik Stok & SKT Sipariş Listesi (' + (Array.isArray(liste) ? liste.length : 0) + ')';

            const escFn = typeof escapeHtml === 'function' ? escapeHtml : envEsc;
            if (!Array.isArray(liste) || liste.length === 0) {
                icerik.innerHTML = '<div class="text-xs text-[#6b7394] text-center py-3">Sipariş gerektiren kritik stok veya yaklaşan SKT kaydı bulunmuyor.</div>';
                panel.classList.remove('hidden');
                return;
            }

            const rows = liste.map(function (item) {
                const nedenList = Array.isArray(item.neden) ? item.neden : [];
                const nedenHtml = nedenList.map(function (n) {
                    return '<span class="px-1.5 py-0.5 rounded text-[10px] font-bold bg-[rgba(255,84,81,0.14)] border border-[#ff5451]/40 text-[#ff5451]">' + escFn(n) + '</span>';
                }).join(' ');
                const miktarText = envGosterSayi(item.mevcut_miktar) + (item.birim ? (' ' + item.birim) : '');
                const esikText = envGosterSayi(item.uyari_esigi);
                return (
                    '<tr class="border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.04)]">' +
                        '<td class="px-3 py-2 font-semibold text-[#e2e8f8]">' + escFn(item.ad || '-') + '</td>' +
                        '<td class="px-3 py-2 text-[#b0b8d0]">' + escFn(item.tedarikci || '-') + '</td>' +
                        '<td class="px-3 py-2 font-mono text-[#b0b8d0]">' + escFn(item.katalog_no || '-') + '</td>' +
                        '<td class="px-3 py-2 font-mono text-[#ffd166]">' + escFn(miktarText) + '</td>' +
                        '<td class="px-3 py-2 font-mono text-[#6b7394]">' + escFn(esikText) + '</td>' +
                        '<td class="px-3 py-2">' + (nedenHtml || '-') + '</td>' +
                    '</tr>'
                );
            }).join('');

            icerik.innerHTML =
                '<table class="w-full text-xs text-left">' +
                    '<thead class="text-[10px] text-[#6b7394] uppercase bg-[#111a30] border-b border-[#1e2d4a]">' +
                        '<tr>' +
                            '<th class="px-3 py-2">Malzeme</th>' +
                            '<th class="px-3 py-2">Tedarikçi</th>' +
                            '<th class="px-3 py-2">Katalog No</th>' +
                            '<th class="px-3 py-2">Mevcut</th>' +
                            '<th class="px-3 py-2">Eşik</th>' +
                            '<th class="px-3 py-2">Neden</th>' +
                        '</tr>' +
                    '</thead>' +
                    '<tbody>' + rows + '</tbody>' +
                '</table>';
            panel.classList.remove('hidden');
        }
        window.renderSiparisListesi = renderSiparisListesi;

        function showSiparisListesi() {
            if (typeof pyBackend === 'undefined' || !pyBackend || typeof pyBackend.envanter_siparis_listesi !== 'function') {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Bağlantı Hatası', 'Sipariş listesi servisi kullanılamıyor.', 'critical');
                }
                return;
            }
            _envInvokeSlot(
                pyBackend.envanter_siparis_listesi,
                [],
                function (raw) {
                    const liste = _envParseJson(raw, []);
                    renderSiparisListesi(Array.isArray(liste) ? liste : []);
                },
                function () {
                    if (typeof showModernAlert === 'function') {
                        showModernAlert('Hata', 'Sipariş listesi alınamadı.', 'critical');
                    }
                }
            );
        }
        window.showSiparisListesi = showSiparisListesi;
