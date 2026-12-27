        // --- Deneyler İşlevleri ---
        // --- Yapılacaklar İşlevleri ---

        function yapKendiAdim() {
            return aktifKullaniciAdi();
        }

        // ── Haftalık Planlayıcı / Erteleme Onay Akışı (planner_logic.py JS karşılığı) ──

        function aktifKullaniciAdi() {
            const up = (window.currentProjectData && window.currentProjectData.user_profile) || null;
            return adTemizAd(up && up.name ? up.name : "");
        }

        function plannerNormalizeAd(name) {
            if (!name) return "";
            const trMap = { "İ": "i", "I": "i", "ı": "i", "Ş": "s", "ş": "s", "Ğ": "g", "ğ": "g", "Ü": "u", "ü": "u", "Ö": "o", "ö": "o", "Ç": "c", "ç": "c" };
            const ham = String(name).trim().split("").map(ch => (trMap[ch] !== undefined ? trMap[ch] : ch)).join("");
            return ham.toLowerCase();
        }

        function plannerAtanmisMi(todo, kullanici) {
            const hedef = plannerNormalizeAd(kullanici);
            if (!hedef) return false;
            const atananlar = (todo && Array.isArray(todo.assigned_to)) ? todo.assigned_to : [];
            return atananlar.some(kisi => plannerNormalizeAd(kisi) === hedef);
        }

        function plannerOnaylayabilirMi(todo, experiment, kullanici) {
            const hedef = plannerNormalizeAd(kullanici);
            if (!hedef) return false;
            const sorumlu = plannerNormalizeAd((experiment && experiment.sorumlu) || "");
            const olusturan = plannerNormalizeAd((todo && todo.created_by) || "");
            const req = (todo && todo.postpone_request) || {};
            const onaylayici = plannerNormalizeAd(req.approver || "");
            return hedef === sorumlu || hedef === olusturan || hedef === onaylayici;
        }

        function plannerDurumDegistir(todo, yeni, kullanici) {
            if (!plannerAtanmisMi(todo, kullanici)) {
                const msg = "Yalnızca göreve atanan araştırmacılar görev durumunu değiştirebilir.";
                if (typeof showModernAlert === 'function') showModernAlert("Yetki Yok", msg, "warning");
                else alert(msg);
                return false;
            }
            todo.task_status = yeni;
            todo.completed = (yeni === 'DONE');
            todo.cancelled_by = (yeni === 'CANCELLED') ? kullanici : null;
            return true;
        }

        function plannerSimdiDamgasi() {
            const d = new Date();
            const p = n => String(n).padStart(2, '0');
            return p(d.getDate()) + '.' + p(d.getMonth() + 1) + '.' + d.getFullYear() + ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
        }

        function plannerErtelemeTalebi(todo, experiment, kullanici, yeniTarih, neden) {
            if (!plannerAtanmisMi(todo, kullanici)) {
                const msg = "Yalnızca göreve atanan araştırmacı erteleme talep edebilir.";
                if (typeof showModernAlert === 'function') showModernAlert("Yetki Yok", msg, "warning");
                else alert(msg);
                return false;
            }
            const mevcutTarih = todo.plan_date || todo.due_date || "";
            const onaylayici = ((experiment && experiment.sorumlu) || todo.created_by || "");
            const uid = (typeof crypto !== 'undefined' && crypto.randomUUID)
                ? crypto.randomUUID()
                : ('pr-' + Date.now() + '-' + Math.random().toString(36).slice(2, 8));
            todo.task_status = 'POSTPONE_PENDING';
            todo.postpone_request = {
                id: uid,
                requested_by: kullanici,
                requested_at: plannerSimdiDamgasi(),
                previous_date: mevcutTarih,
                requested_date: yeniTarih,
                reason: String(neden || "").trim(),
                approver: onaylayici,
                status: 'PENDING',
                decided_by: null,
                decided_at: null
            };
            return true;
        }

        function plannerTalebiKararaBagla(todo, experiment, kullanici, onayla) {
            if (!plannerOnaylayabilirMi(todo, experiment, kullanici)) {
                const msg = "Bu erteleme talebini yalnızca deney sorumlusu veya görevi atayan onaylayabilir.";
                if (typeof showModernAlert === 'function') showModernAlert("Yetki Yok", msg, "warning");
                else alert(msg);
                return false;
            }
            const req = todo.postpone_request;
            if (!req || req.status !== 'PENDING') return false;
            req.decided_by = kullanici;
            req.decided_at = plannerSimdiDamgasi();
            if (onayla) {
                req.status = 'APPROVED';
                const yeniTarih = req.requested_date || todo.plan_date;
                todo.plan_date = yeniTarih;
                todo.due_date = yeniTarih;
                todo.task_status = 'PLANNED';
            } else {
                req.status = 'REJECTED';
                todo.task_status = 'PLANNED';
            }
            return true;
        }

        // Etkin tarih: plan_date öncelikli, yoksa due_date (tarih parçası YYYY-MM-DD)
        function plannerEtkinTarih(todo) {
            const ham = (todo && (todo.plan_date || todo.due_date)) || "";
            return String(ham).substring(0, 10);
        }

        function plannerGorevTarihMs(todo) {
            const ham = String((todo && (todo.plan_date || todo.due_date)) || "").trim();
            if (!ham) return null;

            let yil, ay, gun, saat = 23, dakika = 59, saniye = 0;
            let m = ham.match(/^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?)?$/);
            if (m) {
                yil = Number(m[1]);
                ay = Number(m[2]);
                gun = Number(m[3]);
                if (m[4] !== undefined) {
                    saat = Number(m[4]);
                    dakika = Number(m[5]);
                    saniye = m[6] !== undefined ? Number(m[6]) : 0;
                }
            } else {
                m = ham.match(/^(\d{2})\.(\d{2})\.(\d{4})(?:\s+(\d{2}):(\d{2})(?::(\d{2}))?)?$/);
                if (!m) return null;
                gun = Number(m[1]);
                ay = Number(m[2]);
                yil = Number(m[3]);
                if (m[4] !== undefined) {
                    saat = Number(m[4]);
                    dakika = Number(m[5]);
                    saniye = m[6] !== undefined ? Number(m[6]) : 0;
                }
            }

            const dt = new Date(yil, ay - 1, gun, saat, dakika, saniye, 0);
            if (
                dt.getFullYear() !== yil ||
                dt.getMonth() !== ay - 1 ||
                dt.getDate() !== gun ||
                dt.getHours() !== saat ||
                dt.getMinutes() !== dakika ||
                dt.getSeconds() !== saniye
            ) {
                return null;
            }
            return dt.getTime();
        }

        function plannerGorevSirala(liste) {
            if (!Array.isArray(liste)) return [];
            return liste
                .map((item, idx) => ({ item, idx, ms: plannerGorevTarihMs(item) }))
                .sort((a, b) => {
                    if (a.ms !== null && b.ms === null) return -1;
                    if (a.ms === null && b.ms !== null) return 1;
                    if (a.ms !== null && b.ms !== null && a.ms !== b.ms) return b.ms - a.ms;
                    const aTs = Number((a.item && (a.item.updated_at || a.item.created_at)) || 0) || 0;
                    const bTs = Number((b.item && (b.item.updated_at || b.item.created_at)) || 0) || 0;
                    if (aTs !== bTs) return bTs - aTs;
                    return b.idx - a.idx;
                })
                .map(x => x.item);
        }

        function plannerDurumBilgi(todo) {
            const durum = (todo && todo.task_status) || (todo && todo.completed ? 'DONE' : 'PLANNED');
            const harita = {
                'DONE': { text: 'Tamamlandı', ikon: '✓', renk: '#10b981', bg: 'rgba(16,185,129,0.12)', border: 'rgba(16,185,129,0.4)' },
                'CANCELLED': { text: 'İptal', ikon: '✕', renk: '#8b95ad', bg: 'rgba(139,149,173,0.12)', border: 'rgba(139,149,173,0.4)' },
                'POSTPONE_PENDING': { text: 'Erteleme bekliyor', ikon: '⏳', renk: '#facc15', bg: 'rgba(250,204,21,0.12)', border: 'rgba(250,204,21,0.4)' },
                'PLANNED': { text: 'Planlandı', ikon: '•', renk: '#60a5fa', bg: 'rgba(96,165,250,0.12)', border: 'rgba(96,165,250,0.4)' }
            };
            return harita[durum] || harita['PLANNED'];
        }

        function plannerDurumRozetiHTML(todo) {
            const b = plannerDurumBilgi(todo);
            return '<span class="inline-flex items-center gap-1 text-[10px] font-bold px-1.5 py-0.5 rounded whitespace-nowrap" style="color:' + b.renk + ';background:' + b.bg + ';border:1px solid ' + b.border + '">'
                + '<span aria-hidden="true">' + b.ikon + '</span>' + esc(b.text) + '</span>';
        }

        function plannerHaftaGunleri(baslangic) {
            const simdi = baslangic || new Date();
            const bugun = simdi.getDay();
            const pazartesiFark = (bugun === 0) ? 6 : (bugun - 1);
            const pzt = new Date(simdi.getFullYear(), simdi.getMonth(), simdi.getDate() - pazartesiFark);
            const etiketler = ['Pzt', 'Sal', 'Çar', 'Per', 'Cum', 'Cmt', 'Paz'];
            const p = n => String(n).padStart(2, '0');
            const gunler = [];
            for (let i = 0; i < 7; i++) {
                const d = new Date(pzt.getFullYear(), pzt.getMonth(), pzt.getDate() + i);
                gunler.push({
                    etiket: etiketler[i],
                    iso: d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()),
                    haftaSonu: i >= 5
                });
            }
            return gunler;
        }

        function plannerDeneyBul(experimentId) {
            if (!experimentId || !window.currentProjectData || !window.currentProjectData.active_project) return null;
            const deneyler = window.currentProjectData.active_project.deneyler || [];
            return deneyler.find(d => String(d && d.id) === String(experimentId)) || null;
        }

        function yapTodoBul(id) {
            if (!window.currentProjectData || !window.currentProjectData.active_project) return null;
            const todoList = window.currentProjectData.active_project.todo_list || [];
            return todoList.find(x => String(x.id) === String(id)) || null;
        }

        function yapTodoKaydet(todo) {
            if (window.pyBackend && window.pyBackend.save_yapilacak_html) {
                window.pyBackend.save_yapilacak_html(JSON.stringify(todo));
            }
        }

        function yapNormalizeListe(list) {
            const kendiNorm = adNorm(yapKendiAdim());
            const sonuc = [];
            const gorulen = [];
            (Array.isArray(list) ? list : []).forEach(a => {
                const temiz = adTemizAd(a);
                const norm = adNorm(temiz);
                if (!norm) return;
                const etiket = (kendiNorm && norm === kendiNorm) ? "Ben" : temiz;
                const key = adNorm(etiket);
                if (gorulen.indexOf(key) !== -1) return;
                gorulen.push(key);
                sonuc.push(etiket);
            });
            return sonuc;
        }

        function yapIlerlemeKutu() {
            const baslikEl = document.getElementById('yapilacaklar-title');
            if (!baslikEl || typeof baslikEl.closest !== 'function') return null;
            const h2 = baslikEl.closest('h2');
            if (!h2) return null;
            let kutu = h2.querySelector('.yap-ilerleme');
            if (kutu) return kutu;
            kutu = document.createElement('div');
            kutu.className = 'yap-ilerleme flex items-center gap-2 min-w-0';
            kutu.innerHTML =
                '<span class="yap-ilerleme-yazi text-[10px] font-bold tracking-wide text-[#6b7394] whitespace-nowrap"></span>' +
                '<span class="block w-24 h-[6px] bg-[#1e2d4a] rounded-full overflow-hidden shrink-0">' +
                '<span class="yap-ilerleme-dolgu block h-full w-0 bg-[#4fdbc8] rounded-full"></span>' +
                '</span>';
            h2.appendChild(kutu);
            return kutu;
        }

        function yapIlerlemeGuncelle(toplam, tamam) {
            const kutu = yapIlerlemeKutu();
            if (!kutu) return;
            if (!toplam) {
                kutu.classList.add('hidden');
                return;
            }
            const yuzde = Math.round((tamam * 100) / toplam);
            const yazi = kutu.querySelector('.yap-ilerleme-yazi');
            const dolgu = kutu.querySelector('.yap-ilerleme-dolgu');
            kutu.classList.remove('hidden');
            if (yazi) yazi.textContent = tamam + '/' + toplam + " tamamlandı · %" + yuzde;
            if (dolgu) dolgu.style.width = yuzde + "%";
        }

        function renderYapilacaklar() {
            if(!window.currentProjectData) return;
            const data = window.currentProjectData;
            
            if (data.stats.active_project_name) {
                document.getElementById('yapilacaklar-title').innerText = data.stats.active_project_name + " Yapılacaklar Listesi";
            }
            
            const todoList = (data.active_project && data.active_project.todo_list) ? data.active_project.todo_list : [];
            const search = document.getElementById('yapilacaklar-search').value.trim();
            const listEl = document.getElementById('project-yapilacaklar-list');
            listEl.innerHTML = "";
            
            let total = todoList.length;
            let done = 0;
            let late = 0;
            let pending = 0;
            
            plannerGorevSirala(todoList).forEach(t => {
                const durumHam = t.task_status || (t.completed ? 'DONE' : 'PLANNED');
                const iptal = durumHam === 'CANCELLED';
                const bekleyenTalep = durumHam === 'POSTPONE_PENDING' && t.postpone_request && t.postpone_request.status === 'PENDING';

                let isLate = false;
                const etkinTarih = plannerEtkinTarih(t);
                if (!t.completed && !iptal && durumHam !== 'POSTPONE_PENDING' && etkinTarih) {
                    const dDate = new Date(etkinTarih);
                    if (dDate < new Date(new Date().getFullYear(), new Date().getMonth(), new Date().getDate())) {
                        isLate = true;
                    }
                }

                if (t.completed || durumHam === 'DONE') done++;
                else if (isLate) late++;
                else pending++;
                
                if (search && !esnekEslesirMi(search, t.task)) return;
                
                let durumIcon = "";
                let rowClass = "hover:bg-[#111a30]/50 transition-colors cursor-pointer group";
                let textClass = "text-[#b0b8d0]";
                
                if (durumHam === 'DONE') {
                    durumIcon = '<span class="material-symbols-outlined text-[#10b981]">check_circle</span>';
                    rowClass += " opacity-60";
                    textClass = "text-[#6b7394] line-through";
                } else if (iptal) {
                    durumIcon = '<span class="material-symbols-outlined text-[#8b95ad]">cancel</span>';
                    rowClass += " opacity-60";
                    textClass = "text-[#8b95ad] line-through";
                } else if (durumHam === 'POSTPONE_PENDING') {
                    durumIcon = '<span class="material-symbols-outlined text-[#facc15]">schedule</span>';
                    textClass = "text-[#e2e8f8]";
                } else if (isLate) {
                    durumIcon = '<span class="material-symbols-outlined text-[#ef4444]">error</span>';
                    textClass = "text-[#ef4444]";
                } else {
                    durumIcon = '<span class="material-symbols-outlined text-[#e2e8f8]">radio_button_unchecked</span>';
                    textClass = "text-[#e2e8f8]";
                }
                
                const assignedRaw = Array.isArray(t.assigned_to) ? t.assigned_to : (t.assigned_to ? String(t.assigned_to).split(",") : []);
                const completedRaw = Array.isArray(t.completed_by) ? t.completed_by : (t.completed_by ? String(t.completed_by).split(",") : []);
                let assignedStr = yapNormalizeListe(assignedRaw).join(", ") || "-";
                let completedByStr = yapNormalizeListe(completedRaw).join(", ") || "-";

                // Deney rozeti (varsa): tıkla → deney detayına git
                const deney = t.experiment_id ? plannerDeneyBul(t.experiment_id) : null;
                const deneyRozet = deney
                    ? '<button type="button" class="yap-deney-rozet inline-flex items-center gap-1 max-w-[140px] text-[10px] font-bold px-1.5 py-0.5 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] hover:bg-[#4fdbc8] hover:text-[#0a2a26] transition-colors truncate" title="' + esc(deney.ad || '') + '">'
                      + '<span class="material-symbols-outlined text-[12px]">science</span>' + esc(deney.ad || 'Deney') + '</button>'
                    : '<span class="text-[#6b7394]">—</span>';

                const tr = document.createElement('tr');
                tr.className = rowClass;
                tr.innerHTML = `
                    <td class="p-4 border-b border-[#1e2d4a] text-center">
                        ${durumIcon}
                    </td>
                    <td class="p-4 border-b border-[#1e2d4a] ${textClass} font-medium max-w-[260px] truncate" title="${esc(t.task)}">
                        ${esc(t.task)}
                    </td>
                    <td class="p-4 border-b border-[#1e2d4a]">
                        ${deneyRozet}
                    </td>
                    <td class="p-4 border-b border-[#1e2d4a]">
                        <div class="flex items-center gap-2 flex-wrap">
                            <span class="text-[#b0b8d0]">${esc(t.due_date ? t.due_date.replace("T", " ") : "-")}</span>
                            ${plannerDurumRozetiHTML(t)}
                        </div>
                    </td>
                    <td class="p-4 border-b border-[#1e2d4a] text-[#b0b8d0]">
                        ${t.completed ? esc(completedByStr) : esc(assignedStr)}
                    </td>
                    <td class="p-4 border-b border-[#1e2d4a] text-center">
                        <button class="text-[#6b7394] hover:text-[#ef4444] transition-colors p-1" title="Sil">
                            <span class="material-symbols-outlined text-sm">delete</span>
                        </button>
                    </td>
                `;
                listEl.appendChild(tr);

                // Bekleyen erteleme talebi mini kartı (satır altı)
                if (bekleyenTalep) {
                    const req = t.postpone_request;
                    const kart = document.createElement('tr');
                    kart.className = "bg-[rgba(250,204,21,0.04)]";
                    const onayYetkisi = plannerOnaylayabilirMi(t, deney, aktifKullaniciAdi());
                    kart.innerHTML = `
                        <td colspan="6" class="px-4 py-2 border-b border-[#1e2d4a]">
                            <div class="flex items-center justify-between gap-3 flex-wrap bg-[#0c1228] border border-[#facc15]/30 rounded px-3 py-2">
                                <div class="text-xs text-[#e2e8f8] min-w-0">
                                    <span class="material-symbols-outlined text-[#facc15] text-sm align-middle">schedule</span>
                                    <strong>${esc(req.requested_by || '-')}</strong>: ${esc(plannerEtkinTarih(req.previous_date ? { plan_date: req.previous_date } : t) || '-')}
                                    → <strong class="text-[#facc15]">${esc(String(req.requested_date || '-').substring(0, 10))}</strong> tarihe erteleme talebi:
                                    <em class="text-[#b0b8d0]">"${esc(req.reason || '-')}"</em>
                                </div>
                                ${onayYetkisi
                                    ? `<div class="flex items-center gap-2 shrink-0">
                                        <button type="button" data-talep-onay="${esc(t.id)}" class="px-2 py-1 text-[10px] font-bold rounded bg-[rgba(16,185,129,0.15)] border border-[#10b981]/40 text-[#10b981] hover:bg-[#10b981] hover:text-[#0a2a26] transition-colors">Onayla</button>
                                        <button type="button" data-talep-red="${esc(t.id)}" class="px-2 py-1 text-[10px] font-bold rounded bg-[rgba(255,84,81,0.12)] border border-[#ff5451]/40 text-[#ff5451] hover:bg-[#ff5451] hover:text-white transition-colors">Reddet</button>
                                       </div>`
                                    : '<span class="text-[10px] text-[#6b7394] italic shrink-0">Onay yetkiniz yok</span>'}
                            </div>
                        </td>
                    `;
                    listEl.appendChild(kart);
                    if (onayYetkisi) {
                        const onayBtn = kart.querySelector('button[data-talep-onay]');
                        const redBtn = kart.querySelector('button[data-talep-red]');
                        if (onayBtn) onayBtn.addEventListener('click', ev => { ev.stopPropagation(); yapErtelemeKarari(t.id, true); });
                        if (redBtn) redBtn.addEventListener('click', ev => { ev.stopPropagation(); yapErtelemeKarari(t.id, false); });
                    }
                }

                const cells = tr.querySelectorAll('td');
                cells[0].addEventListener('click', () => toggleYapilacakStatus(t.id, t.completed));
                [1, 3, 4].forEach(idx => cells[idx].addEventListener('click', () => editYapilacak(t.id)));
                cells[5].querySelector('button').addEventListener('click', () => deleteYapilacak(t.id));
                const rozetBtn = tr.querySelector('button.yap-deney-rozet');
                if (rozetBtn && deney) {
                    rozetBtn.addEventListener('click', ev => {
                        ev.stopPropagation();
                        viewDeney(encodeURIComponent(JSON.stringify(deney)));
                    });
                }
                tr.addEventListener('contextmenu', ev => showYapilacakContextMenu(ev, t.id, t.completed, t.due_date || ""));
            });
            
            document.getElementById('yap-stat-total').innerText = total;
            document.getElementById('yap-stat-done').innerText = done;
            document.getElementById('yap-stat-late').innerText = late;
            document.getElementById('yap-stat-pending').innerText = pending;
            yapIlerlemeGuncelle(total, done);
        }

        function updateYapAssignedText() {
            const checkboxes = document.querySelectorAll('.yap-assign-checkbox:checked');
            const textEl = document.getElementById('yap-modal-assigned-text');
            if (checkboxes.length === 0) {
                textEl.innerText = "Kişi Seçin...";
            } else if (checkboxes.length === 1) {
                textEl.innerText = checkboxes[0].value;
            } else {
                textEl.innerText = checkboxes.length + " kişi seçildi";
            }
        }

        function toggleYapilacaklarModal(show) {
            const modal = document.getElementById('yapilacaklar-modal');
            if (show) {
                // Populate researchers
                const dropdown = document.getElementById('yap-modal-assigned-dropdown');
                dropdown.innerHTML = '';
                
                const createOption = (val) => {
                    const lbl = document.createElement('label');
                    lbl.className = "flex items-center gap-3 px-3 py-2 hover:bg-[#1e2d4a] cursor-pointer transition-colors border-b border-[#1e2d4a] last:border-0 w-full";
                    
                    const chk = document.createElement('input');
                    chk.type = 'checkbox';
                    chk.value = val;
                    chk.className = "yap-assign-checkbox appearance-none w-4 h-4 border border-[#4fdbc8] rounded-sm bg-transparent checked:bg-[#4fdbc8] flex items-center justify-center relative outline-none cursor-pointer after:content-[''] after:hidden checked:after:block after:absolute after:w-1.5 after:h-2.5 after:border-r-2 after:border-b-2 after:border-[#0a2a26] after:rotate-45 after:-mt-0.5 shrink-0";
                    chk.onchange = updateYapAssignedText;
                    
                    const span = document.createElement('span');
                    span.className = "text-sm text-[#e2e8f8] truncate select-none";
                    span.innerText = val;
                    
                    lbl.appendChild(chk);
                    lbl.appendChild(span);
                    dropdown.appendChild(lbl);
                };
                
                createOption('Ben');

                const adaylar = [];
                const ap = (window.currentProjectData && window.currentProjectData.active_project) || null;
                if (ap && Array.isArray(ap.atanabilir_kisiler)) {
                    ap.atanabilir_kisiler.forEach(a => adaylar.push(a));
                } else if (ap && typeof ap.arastirmacilar === 'string') {
                    ap.arastirmacilar.split(',').forEach(a => adaylar.push(a));
                }
                const kendiAdim = yapKendiAdim();
                const kendiNorm = adNorm(kendiAdim);
                const eklenenler = [adNorm('Ben')];
                adaylar.forEach(aday => {
                    const temiz = adTemizAd(aday);
                    const norm = adNorm(temiz);
                    if (!norm || norm === 'ben') return;
                    if (kendiNorm && norm === kendiNorm) return;
                    if (eklenenler.indexOf(norm) !== -1) return;
                    eklenenler.push(norm);
                    createOption(temiz);
                });
                updateYapAssignedText();

                // Deney bağlantısı select: aktif projenin deneyleri (JS doldurur)
                const expSel = document.getElementById('yap-modal-experiment');
                if (expSel) {
                    expSel.innerHTML = '<option value="">— Yok —</option>';
                    const ap = (window.currentProjectData && window.currentProjectData.active_project) || null;
                    const deneyler = (ap && Array.isArray(ap.deneyler)) ? ap.deneyler : [];
                    deneyler.forEach(d => {
                        if (!d || !d.id) return;
                        const opt = document.createElement('option');
                        opt.value = d.id;
                        opt.innerText = d.ad || d.id;
                        expSel.appendChild(opt);
                    });
                }

                // Yeni görevde erteleme UI'ı kapalı
                document.getElementById('yap-modal-ertele-satir').classList.add('hidden');
                document.getElementById('yap-modal-ertele-blok').classList.add('hidden');

                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
                document.getElementById('yap-modal-id').value = "";
                document.getElementById('yap-modal-task').value = "";
                document.getElementById('yap-modal-desc').value = "";
                document.getElementById('yap-modal-due').value = "";
                const expSel = document.getElementById('yap-modal-experiment');
                if (expSel) expSel.value = "";
                document.getElementById('yap-modal-ertele-satir').classList.add('hidden');
                document.getElementById('yap-modal-ertele-blok').classList.add('hidden');
                const ertTarih = document.getElementById('yap-modal-ertele-tarih');
                if (ertTarih) ertTarih.value = "";
                const ertNeden = document.getElementById('yap-modal-ertele-neden');
                if (ertNeden) ertNeden.value = "";
                document.getElementById('yap-modal-assigned-dropdown').classList.add('hidden');
                document.getElementById('yap-modal-assigned-text').innerText = "Kişi Seçin...";
                document.getElementById('yap-modal-other-input').value = "";
                document.getElementById('yap-modal-other-check').checked = false;
                document.getElementById('yap-modal-other-input').classList.add('hidden');
                document.querySelectorAll('.yap-modal-reminder').forEach(c => c.checked = false);
            }
        }

        function saveYapilacak() {
            const task = document.getElementById('yap-modal-task').value.trim();
            if (!task) {
                showModernAlert('Eksik Alan', 'Lütfen görev başlığını girin!', 'warning');
                return;
            }
            
            // Gather assignees
            let assigned = [];
            const checkboxes = document.querySelectorAll('.yap-assign-checkbox:checked');
            checkboxes.forEach(c => assigned.push(c.value));
            
            if (document.getElementById('yap-modal-other-check').checked) {
                const others = document.getElementById('yap-modal-other-input').value.split(',').map(s => s.trim()).filter(s => s);
                assigned.push(...others);
            }
            assigned = yapNormalizeListe(assigned);
            
            // Gather reminders
            let reminders = [];
            document.querySelectorAll('.yap-modal-reminder:checked').forEach(c => reminders.push(c.value));

            // Plan tarihi: due_date ile senkron (tarih parçası plan_date'e yazılır)
            const dueHam = document.getElementById('yap-modal-due').value.replace("T", " ");
            const planDate = dueHam ? dueHam.substring(0, 10) : "";
            const expSel = document.getElementById('yap-modal-experiment');
            const experimentId = (expSel && expSel.value) ? expSel.value : "";
            const id = document.getElementById('yap-modal-id').value;
            const mevcut = id ? yapTodoBul(id) : null;

            const data = {
                id: id,
                task: task,
                desc: document.getElementById('yap-modal-desc').value.trim(),
                due_date: dueHam,
                assigned_to: assigned,
                reminders: reminders,
                // Planlayıcı alanları — her zaman payload'a eklenir; backend slot
                // merge ettiğinde (genişletildiğinde) projeye yazılır.
                plan_date: planDate,
                experiment_id: experimentId,
                task_status: mevcut ? (mevcut.task_status || (mevcut.completed ? 'DONE' : 'PLANNED')) : 'PLANNED',
                created_by: (mevcut && mevcut.created_by) ? mevcut.created_by : aktifKullaniciAdi(),
                cancelled_by: (mevcut && mevcut.cancelled_by) ? mevcut.cancelled_by : null,
                postpone_request: (mevcut && mevcut.postpone_request) ? mevcut.postpone_request : null
            };
            if(window.pyBackend && window.pyBackend.save_yapilacak_html) {
                window.pyBackend.save_yapilacak_html(JSON.stringify(data));
                toggleYapilacaklarModal(false);
            }
        }

        function editYapilacak(id) {
            if (!window.currentProjectData || !window.currentProjectData.active_project) return;
            const todoList = window.currentProjectData.active_project.todo_list || [];
            const t = todoList.find(x => x.id === id);
            if (!t) return;
            
            toggleYapilacaklarModal(true); // Call true first to populate researchers dropdown
            
            document.getElementById('yap-modal-id').value = t.id;
            document.getElementById('yap-modal-task').value = t.task || "";
            document.getElementById('yap-modal-desc').value = t.desc || "";
            
            if (t.due_date) {
                let d = t.due_date.replace(" ", "T");
                if (d.length === 16) d += ":00";
                document.getElementById('yap-modal-due').value = d.substring(0,16);
            } else {
                document.getElementById('yap-modal-due').value = "";
            }
            
            // Set assigned
            const rawAssigned = Array.isArray(t.assigned_to) ? t.assigned_to : (t.assigned_to ? t.assigned_to.split(',').map(s=>s.trim()) : []);
            const assigned = yapNormalizeListe(rawAssigned);
            let others = [];
            
            const checkboxes = document.querySelectorAll('.yap-assign-checkbox');
            checkboxes.forEach(chk => {
                chk.checked = false;
            });
            
            assigned.forEach(a => {
                let found = false;
                const normA = adNorm(a);
                checkboxes.forEach(chk => {
                    if (normA && adNorm(chk.value) === normA) {
                        chk.checked = true;
                        found = true;
                    }
                });
                if (!found && a) others.push(a);
            });
            
            updateYapAssignedText();
            
            if (others.length > 0) {
                document.getElementById('yap-modal-other-check').checked = true;
                document.getElementById('yap-modal-other-input').classList.remove('hidden');
                document.getElementById('yap-modal-other-input').value = others.join(', ');
            }
            
            // Set reminders
            const rems = t.reminders || [];
            document.querySelectorAll('.yap-modal-reminder').forEach(c => {
                c.checked = rems.includes(c.value);
            });

            // Deney bağlantısı
            const expSel = document.getElementById('yap-modal-experiment');
            if (expSel) {
                expSel.value = t.experiment_id || "";
                // Kayıtlı deney listede yoksa bile seçili görünsün
                if (expSel.value !== (t.experiment_id || "")) {
                    const d = t.experiment_id ? plannerDeneyBul(t.experiment_id) : null;
                    if (d) {
                        const opt = document.createElement('option');
                        opt.value = d.id;
                        opt.innerText = d.ad || d.id;
                        expSel.appendChild(opt);
                        expSel.value = d.id;
                    }
                }
            }

            // Erteleme talebi: yalnız göreve atanan kullanıcıya gösterilir
            const ertSatir = document.getElementById('yap-modal-ertele-satir');
            const atanmis = plannerAtanmisMi(t, aktifKullaniciAdi());
            const bekleyenTalep = t.task_status === 'POSTPONE_PENDING' && t.postpone_request && t.postpone_request.status === 'PENDING';
            if (atanmis && !t.completed) {
                ertSatir.classList.remove('hidden');
            } else {
                ertSatir.classList.add('hidden');
            }
            document.getElementById('yap-modal-ertele-blok').classList.add('hidden');
            if (bekleyenTalep) {
                // Bekleyen talep varsa formu dolu göster (bilgi amaçlı)
                const ertTarih = document.getElementById('yap-modal-ertele-tarih');
                const istenen = String(t.postpone_request.requested_date || "").substring(0, 16);
                if (ertTarih) ertTarih.value = istenen.replace(" ", "T");
                const ertNeden = document.getElementById('yap-modal-ertele-neden');
                if (ertNeden) ertNeden.value = t.postpone_request.reason || "";
            }
        }

        function toggleYapilacakStatus(id, isCompleted) {
            const completed = isCompleted === 'true' || isCompleted === true;
            const kim = aktifKullaniciAdi() || "Kullanıcı";
            const t = yapTodoBul(id);

            // Yetki: göreve ATANAN kişiler durum değiştirebilir.
            // (Atanmamış görevler — eski akış — herkese açık kalır; atanma varsa kısıtlanır.)
            if (t && Array.isArray(t.assigned_to) && t.assigned_to.length > 0 && !plannerAtanmisMi(t, kim)) {
                showModernAlert('Yetki Yok', 'Yalnızca göreve atanan araştırmacılar görev durumunu değiştirebilir.', 'warning');
                return;
            }

            if (completed) {
                if (window.pyBackend && window.pyBackend.toggle_yapilacak_confirmed) {
                    window.pyBackend.toggle_yapilacak_confirmed(id, kim);
                }
                if (t) {
                    t.completed = false;
                    t.task_status = 'PLANNED';
                    t.cancelled_by = null;
                    yapTodoKaydet(t);
                }
            } else {
                showSignatureModal("Görevi Tamamlama", function() {
                    if (window.pyBackend && window.pyBackend.toggle_yapilacak_confirmed) {
                        window.pyBackend.toggle_yapilacak_confirmed(id, kim);
                    }
                    if (t) {
                        t.completed = true;
                        t.task_status = 'DONE';
                        yapTodoKaydet(t);
                    }
                });
            }
        }

        // ── Erteleme talebi UI akışı ──

        function yapErtelemeBlokAc(ac) {
            const blok = document.getElementById('yap-modal-ertele-blok');
            if (!blok) return;
            if (ac) {
                blok.classList.remove('hidden');
                const tarihEl = document.getElementById('yap-modal-ertele-tarih');
                if (tarihEl && !tarihEl.value) {
                    // Varsayılan: mevcut plan tarihinden 1 gün sonrası
                    const due = document.getElementById('yap-modal-due').value;
                    const baz = due ? new Date(due) : new Date();
                    baz.setDate(baz.getDate() + 1);
                    const p = n => String(n).padStart(2, '0');
                    tarihEl.value = baz.getFullYear() + '-' + p(baz.getMonth() + 1) + '-' + p(baz.getDate()) + 'T' + p(baz.getHours()) + ':' + p(baz.getMinutes());
                }
                if (tarihEl) tarihEl.focus();
            } else {
                blok.classList.add('hidden');
            }
        }

        function yapErtelemeTalebiGonder() {
            const id = document.getElementById('yap-modal-id').value;
            const t = id ? yapTodoBul(id) : null;
            if (!t) {
                showModernAlert('Görev Yok', 'Erteleme talebi için mevcut bir görev seçin.', 'warning');
                return;
            }
            const yeniTarihHam = document.getElementById('yap-modal-ertele-tarih').value;
            if (!yeniTarihHam) {
                showModernAlert('Eksik Alan', 'Lütfen yeni tarihi girin.', 'warning');
                return;
            }
            const neden = document.getElementById('yap-modal-ertele-neden').value.trim();
            if (!neden) {
                showModernAlert('Eksik Alan', 'Lütfen mazeret girin.', 'warning');
                return;
            }
            const yeniTarih = yeniTarihHam.replace("T", " ").substring(0, 16);
            const deney = t.experiment_id ? plannerDeneyBul(t.experiment_id) : null;
            if (!plannerErtelemeTalebi(t, deney, aktifKullaniciAdi(), yeniTarih, neden)) return;
            yapTodoKaydet(t);
            toggleYapilacaklarModal(false);
            showModernAlert('Talep Gönderildi', 'Erteleme talebiniz onay için iletildi. Tarih, onaylanana kadar değişmez.', 'info');
            renderYapilacaklar();
        }

        function yapErtelemeKarari(id, onayla) {
            const t = yapTodoBul(id);
            if (!t) return;
            const deney = t.experiment_id ? plannerDeneyBul(t.experiment_id) : null;
            if (!plannerTalebiKararaBagla(t, deney, aktifKullaniciAdi(), onayla)) return;
            yapTodoKaydet(t);
            if (typeof deneyPlanlamaYenile === 'function') deneyPlanlamaYenile();
            renderYapilacaklar();
            showModernAlert(
                onayla ? 'Talep Onaylandı' : 'Talep Reddedildi',
                onayla
                    ? 'Görev yeni tarihe (' + String(t.plan_date || '').substring(0, 10) + ') ertelendi.'
                    : 'Görev eski tarihinde kaldı.',
                'info'
            );
        }

        function deleteYapilacak(id) {
            if(window.pyBackend && window.pyBackend.delete_yapilacak_html) {
                window.pyBackend.delete_yapilacak_html(id);
            }
        }

        let currentContextTask = null;

        function showYapilacakContextMenu(e, id, isCompleted, dueDate) {
            e.preventDefault();
            currentContextTask = { id, isCompleted, dueDate };
            
            const menu = document.getElementById('yap-context-menu');
            if (!menu) return;
            menu.classList.remove('hidden');
            
            const tamamlaEl = document.getElementById('ctx-tamamla');
            if (tamamlaEl) tamamlaEl.style.display = isCompleted ? 'none' : 'flex';
            const erteleEl = document.getElementById('ctx-ertele');
            if (erteleEl) erteleEl.style.display = isCompleted ? 'none' : 'flex';
            const iptalEtEl = document.getElementById('ctx-iptal-et');
            if (iptalEtEl) iptalEtEl.style.display = isCompleted ? 'none' : 'flex';

            // Position
            let x = e.pageX;
            let y = e.pageY;
            
            menu.style.left = x + 'px';
            menu.style.top = y + 'px';
            
            // Adjust if out of bounds
            setTimeout(() => {
                const rect = menu.getBoundingClientRect();
                if (rect.right > window.innerWidth) menu.style.left = (window.innerWidth - rect.width - 10) + 'px';
                if (rect.bottom > window.innerHeight) menu.style.top = (window.innerHeight - rect.height - 10) + 'px';
            }, 0);
        }

        // Hide context menu on click outside
        document.addEventListener('click', function(e) {
            const menu = document.getElementById('yap-context-menu');
            if (menu && !menu.contains(e.target)) {
                menu.classList.add('hidden');
                const sub = document.getElementById('ctx-ertele-submenu');
                if (sub) sub.classList.add('hidden');
            }
        });

        function ctxAction(action, arg) {
            if (!currentContextTask) return;
            const menu = document.getElementById('yap-context-menu');
            const submenu = document.getElementById('ctx-ertele-submenu');
            if (!menu) return;
            
            if (action === 'tamamla') {
                toggleYapilacakStatus(currentContextTask.id, false);
                menu.classList.add('hidden');
            } else if (action === 'iptal') {
                deleteYapilacak(currentContextTask.id);
                menu.classList.add('hidden');
            } else if (action === 'iptal_et') {
                yapGorevIptalEt(currentContextTask.id);
                menu.classList.add('hidden');
            } else if (action === 'ertele_menu') {
                if (submenu) submenu.classList.toggle('hidden');
            } else if (action === 'ertele') {
                // Yeni akış: doğrudan erteleme yerine ERTELEME TALEBİ formu açılır.
                // Tarih, onaylayıcı karar verene kadar değişmez.
                const gorevId = currentContextTask.id;
                menu.classList.add('hidden');
                if (submenu) submenu.classList.add('hidden');
                editYapilacak(gorevId);
                yapErtelemeBlokAc(true);
                const ertTarih = document.getElementById('yap-modal-ertele-tarih');
                if (!ertTarih) return;
                if (arg === 'custom') {
                    if (ertTarih) ertTarih.focus();
                } else {
                    // Hızlı seçenek (1 gün / 1 hafta / 1 ay): yeni tarihi öndoldur
                    const t = yapTodoBul(gorevId);
                    const baz = (t && (t.plan_date || t.due_date))
                        ? new Date(String(t.plan_date || t.due_date).substring(0, 10))
                        : new Date();
                    baz.setDate(baz.getDate() + Number(arg));
                    const p = n => String(n).padStart(2, '0');
                    ertTarih.value = baz.getFullYear() + '-' + p(baz.getMonth() + 1) + '-' + p(baz.getDate()) + 'T09:00';
                }
            }
        }

        function yapGorevIptalEt(id) {
            const t = yapTodoBul(id);
            if (!t) return;
            showCustomConfirm('Görevi İptal Et', "Bu görev iptal edilsin mi? (Durum: İptal)", function (onay) {
                if (!onay) return;
                if (!plannerDurumDegistir(t, 'CANCELLED', aktifKullaniciAdi())) return;
                yapTodoKaydet(t);
                if (typeof deneyPlanlamaYenile === 'function') deneyPlanlamaYenile();
                renderYapilacaklar();
            });
        }
        window.debouncedRenderYapilacaklar = debounce(renderYapilacaklar, 200);
