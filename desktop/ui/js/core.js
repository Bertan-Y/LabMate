        let _globalErrTimer = null;
        function _showGlobalErrorBanner(shortMsg, bgColor) {
            try {
                if (!document || !document.body) return;
                let banner = document.getElementById('lm-global-error-banner');
                if (!banner) {
                    banner = document.createElement('div');
                    banner.id = 'lm-global-error-banner';
                    banner.setAttribute('role', 'alert');
                    const textSpan = document.createElement('span');
                    textSpan.id = 'lm-global-error-text';
                    textSpan.style.cssText = 'flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;';
                    const closeBtn = document.createElement('button');
                    closeBtn.type = 'button';
                    closeBtn.textContent = '✕';
                    closeBtn.style.cssText = 'margin-left:12px;background:transparent;border:none;color:white;font-weight:bold;cursor:pointer;font-size:14px;line-height:1;';
                    closeBtn.onclick = function () {
                        banner.style.display = 'none';
                    };
                    banner.appendChild(textSpan);
                    banner.appendChild(closeBtn);
                    document.body.appendChild(banner);
                }
                banner.style.cssText = 'position:fixed;top:0;left:0;right:0;z-index:9999;display:flex;align-items:center;justify-content:space-between;background:' + (bgColor || '#dc2626') + ';color:white;padding:10px 14px;font-size:13px;box-shadow:0 4px 12px rgba(0,0,0,0.35);';
                const textEl = document.getElementById('lm-global-error-text') || (banner.children && banner.children[0]) || banner;
                textEl.textContent = String(shortMsg || 'Beklenmeyen bir arayüz hatası oluştu.');
                if (_globalErrTimer !== null) clearTimeout(_globalErrTimer);
                _globalErrTimer = setTimeout(function () {
                    _globalErrTimer = null;
                    if (banner && banner.style) banner.style.display = 'none';
                }, 6000);
            } catch (_) {}
        }
        window._showGlobalErrorBanner = _showGlobalErrorBanner;

        window.onerror = function(msg, url, lineNo, columnNo, error) {
            console.error('[LabMate JS Error]', { msg: msg, url: url, line: lineNo, column: columnNo, error: error });
            const cleanMsg = 'Arayüz hatası: ' + String(msg || 'Bilinmeyen hata').split('\n')[0].slice(0, 180);
            _showGlobalErrorBanner(cleanMsg, '#dc2626');
            return false;
        };
        window.addEventListener('unhandledrejection', function(event) {
            const reason = event ? event.reason : null;
            console.error('[LabMate Unhandled Rejection]', reason);
            const rawText = (reason && reason.message) ? reason.message : String(reason || 'İşlem tamamlanamadı');
            const cleanMsg = 'Asenkron işlem hatası: ' + String(rawText).split('\n')[0].slice(0, 180);
            _showGlobalErrorBanner(cleanMsg, '#d97706');
        });
        var pyBackend = null;

        function escapeHtml(s) {
            if (s === null || s === undefined) return "";
            return String(s)
                .replace(/&/g, "&amp;")
                .replace(/</g, "&lt;")
                .replace(/>/g, "&gt;")
                .replace(/"/g, "&quot;")
                .replace(/'/g, "&#39;");
        }
        function esc(s) {
            return escapeHtml(s);
        }
        window.escapeHtml = escapeHtml;
        window.esc = esc;

        function debounce(fn, ms) {
            let timer = null;
            return function () {
                const ctx = this;
                const args = arguments;
                if (timer !== null) clearTimeout(timer);
                timer = setTimeout(function () {
                    timer = null;
                    fn.apply(ctx, args);
                }, ms);
            };
        }
        window.debounce = debounce;

        // ── Esnek arama eşleştirici (Python search_matcher.py ile birebir) ──
        // Türkçe karakter → küçük harf → NFD → Mn (diakritik) sil → boşluk kırp.
        const _TR_CHAR_MAP = {
            'İ': 'i', 'I': 'i', 'ı': 'i',
            'Ş': 's', 'ş': 's',
            'Ğ': 'g', 'ğ': 'g',
            'Ü': 'u', 'ü': 'u',
            'Ö': 'o', 'ö': 'o',
            'Ç': 'c', 'ç': 'c',
            'µ': 'u', 'μ': 'u'
        };
        const _TR_CHAR_LOOKUP = (function () {
            const anahtarlar = Object.keys(_TR_CHAR_MAP);
            return {
                from: anahtarlar.join(''),
                to: anahtarlar.map(function (k) { return _TR_CHAR_MAP[k]; }).join('')
            };
        })();
        const _TR_CHAR_REGEX = new RegExp('[' + _TR_CHAR_LOOKUP.from + ']', 'g');

        // \p{M} (Unicode Mn) desteğini güvenle dene; yoksa kod-noktası aralıklarıyla sil.
        // Qt WebEngine (Chromium 87+) \p{M} destekler; fallback yalnız eski motorlar içindir.
        const _MN_RE = (function () {
            try { return new RegExp('\\p{M}', 'gu'); } catch (e) { return null; }
        })();

        function _mnSilFallback(decomposed) {
            let cikti = '';
            for (let i = 0; i < decomposed.length; i++) {
                const kod = decomposed.charCodeAt(i);
                if ((kod >= 0x0300 && kod <= 0x036F) ||  // combining diacritical marks
                    (kod >= 0x1AB0 && kod <= 0x1AFF) ||
                    (kod >= 0x1DC0 && kod <= 0x1DFF) ||
                    (kod >= 0x20D0 && kod <= 0x20FF) ||
                    (kod >= 0xFE20 && kod <= 0xFE2F)) continue;
                cikti += decomposed.charAt(i);
            }
            return cikti;
        }

        function normalizeSearchText(text) {
            if (text === null || text === undefined) return '';
            let mapped;
            try {
                mapped = String(text).replace(
                    _TR_CHAR_REGEX,
                    function (ch) { return _TR_CHAR_MAP[ch] || ch; }
                ).toLowerCase();
            } catch (e) {
                mapped = String(text).toLowerCase();
            }
            let stripped;
            try {
                const decomposed = mapped.normalize('NFD');
                stripped = _MN_RE ? decomposed.replace(_MN_RE, '') : _mnSilFallback(decomposed);
            } catch (e) {
                stripped = _mnSilFallback(mapped);
            }
            return stripped.split(/\s+/).join(' ').trim();
        }

        // Sorgudaki TÜM kelimeler (sıra bağımsız) hedef alanların birleşiminde
        // geçiyorsa True. Boş sorgu → True; boş hedef → False.
        function esnekEslesirMi(sorgu) {
            const normSorgu = normalizeSearchText(sorgu);
            if (!normSorgu) return true;
            let birlesik = '';
            for (let i = 1; i < arguments.length; i++) {
                const alan = arguments[i];
                if (!alan) continue;
                const norm = normalizeSearchText(alan);
                if (norm) birlesik += (birlesik ? ' ' : '') + norm;
            }
            if (!birlesik) return false;
            const kelimeler = normSorgu.split(' ');
            for (let i = 0; i < kelimeler.length; i++) {
                if (birlesik.indexOf(kelimeler[i]) === -1) return false;
            }
            return true;
        }
        window.normalizeSearchText = normalizeSearchText;
        window.esnekEslesirMi = esnekEslesirMi;

        const AD_UNVAN_PREFIX = [
            "Prof. Dr. ", "Doç. Dr. ", "Dr. Öğr. Üyesi ", "Yrd. Doç. Dr. ",
            "Prof. ", "Doç. ", "Yrd. Doç. ",
            "Arş. Gör. ", "Öğr. Gör. ", "Uzm. ", "Dr. ", "Öğrenci ",
            "Prof. Dr.", "Doç. Dr.", "Dr. Öğr. Üyesi", "Yrd. Doç. Dr.",
            "Arş. Gör.", "Öğr. Gör.", "Uzm.", "Dr.", "Öğrenci",
        ];

        function adTemizAd(s) {
            let temiz = String(s === null || s === undefined ? "" : s);
            const kucuk = temiz.toLocaleLowerCase('tr');
            for (let i = 0; i < AD_UNVAN_PREFIX.length; i++) {
                const onEk = AD_UNVAN_PREFIX[i];
                if (kucuk.startsWith(onEk.toLocaleLowerCase('tr'))) {
                    temiz = temiz.slice(onEk.length);
                    break;
                }
            }
            return temiz.replace(/\s+/g, " ").trim();
        }

        function adNorm(s) {
            return adTemizAd(s).toLocaleLowerCase('tr');
        }

        function adListeTemizle(list) {
            const sonuc = [];
            const gorulen = [];
            (Array.isArray(list) ? list : []).forEach(a => {
                const temiz = adTemizAd(a);
                const norm = adNorm(temiz);
                if (!norm || gorulen.indexOf(norm) !== -1) return;
                gorulen.push(norm);
                sonuc.push(temiz);
            });
            return sonuc;
        }

        // ── Biçim bazlı dosya ikonu / rengi (tüm görünümler ortak) ──
        // Uzantı büyük/küçük harf duyarsız; yerel/paylaşılan ayırt etmez.
        function getFileMeta(name, type) {
            if (type === 'folder') {
                return { icon: 'folder', color: '#facc15', label: 'Klasör' };
            }
            const n = (name || '').toLowerCase();
            const ext = n.includes('.') ? n.slice(n.lastIndexOf('.') + 1) : '';
            const map = {
                pdf:  { icon: 'picture_as_pdf', color: '#f87171', label: 'PDF' },
                csv:  { icon: 'table_chart', color: '#4ade80', label: 'CSV' },
                xls:  { icon: 'table_chart', color: '#4ade80', label: 'Excel' },
                xlsx: { icon: 'table_chart', color: '#4ade80', label: 'Excel' },
                ods:  { icon: 'table_chart', color: '#4ade80', label: 'ODS' },
                png:  { icon: 'image', color: '#c084fc', label: 'Resim' },
                jpg:  { icon: 'image', color: '#c084fc', label: 'Resim' },
                jpeg: { icon: 'image', color: '#c084fc', label: 'Resim' },
                gif:  { icon: 'image', color: '#c084fc', label: 'Resim' },
                webp: { icon: 'image', color: '#c084fc', label: 'Resim' },
                svg:  { icon: 'image', color: '#c084fc', label: 'Resim' },
                bmp:  { icon: 'image', color: '#c084fc', label: 'Resim' },
                tif:  { icon: 'image', color: '#c084fc', label: 'Resim' },
                tiff: { icon: 'image', color: '#c084fc', label: 'Resim' },
                doc:  { icon: 'description', color: '#60a5fa', label: 'Word' },
                docx: { icon: 'description', color: '#60a5fa', label: 'Word' },
                odt:  { icon: 'description', color: '#60a5fa', label: 'ODT' },
                rtf:  { icon: 'description', color: '#60a5fa', label: 'RTF' },
                txt:  { icon: 'notes', color: '#94a3b8', label: 'Metin' },
                md:   { icon: 'markdown', color: '#94a3b8', label: 'Markdown' },
                log:  { icon: 'terminal', color: '#94a3b8', label: 'Log' },
                py:   { icon: 'code', color: '#38bdf8', label: 'Python' },
                js:   { icon: 'code', color: '#facc15', label: 'JavaScript' },
                ts:   { icon: 'code', color: '#38bdf8', label: 'TypeScript' },
                json: { icon: 'data_object', color: '#fbbf24', label: 'JSON' },
                xml:  { icon: 'data_object', color: '#fbbf24', label: 'XML' },
                html: { icon: 'code', color: '#fb923c', label: 'HTML' },
                css:  { icon: 'code', color: '#38bdf8', label: 'CSS' },
                zip:  { icon: 'folder_zip', color: '#f97316', label: 'Arşiv' },
                rar:  { icon: 'folder_zip', color: '#f97316', label: 'Arşiv' },
                '7z': { icon: 'folder_zip', color: '#f97316', label: 'Arşiv' },
                tar:  { icon: 'folder_zip', color: '#f97316', label: 'Arşiv' },
                gz:   { icon: 'folder_zip', color: '#f97316', label: 'Arşiv' },
                mp3:  { icon: 'audio_file', color: '#f472b6', label: 'Ses' },
                wav:  { icon: 'audio_file', color: '#f472b6', label: 'Ses' },
                m4a:  { icon: 'audio_file', color: '#f472b6', label: 'Ses' },
                flac: { icon: 'audio_file', color: '#f472b6', label: 'Ses' },
                mp4:  { icon: 'video_file', color: '#a78bfa', label: 'Video' },
                avi:  { icon: 'video_file', color: '#a78bfa', label: 'Video' },
                mkv:  { icon: 'video_file', color: '#a78bfa', label: 'Video' },
                mov:  { icon: 'video_file', color: '#a78bfa', label: 'Video' },
                ppt:  { icon: 'slideshow', color: '#fb7185', label: 'Sunum' },
                pptx: { icon: 'slideshow', color: '#fb7185', label: 'Sunum' },
                ipynb:{ icon: 'code', color: '#f97316', label: 'Notebook' },
            };
            const hit = map[ext];
            if (hit) return hit;
            return { icon: 'description', color: '#60a5fa', label: 'Dosya' };
        }

        function fileIconHtml(name, type, size) {
            const m = getFileMeta(name, type);
            const px = size || 20;
            return '<span class="material-symbols-outlined" style="color:' + m.color + ';font-size:' + px + 'px">' + m.icon + '</span>';
        }
        window.getFileMeta = getFileMeta;
        window.fileIconHtml = fileIconHtml;

        // QWebChannel başlatma
        new QWebChannel(qt.webChannelTransport, function(channel) {
            pyBackend = channel.objects.backend;
            
            // Python'dan gelen sinyalleri dinle
            let sonPayload = null;
            pyBackend.update_data.connect(function(dataStr) {
                const data = JSON.parse(dataStr);
                updateUI(data, dataStr === sonPayload);
                sonPayload = dataStr;
            });

            pyBackend.add_chat_message.connect(function(msg, sender) {
                appendChat(msg, sender);
            });

            if (pyBackend.voice_transcription_ready) {
                pyBackend.voice_transcription_ready.connect(function(payloadStr) {
                    if (typeof window.handleLabDefteriVoiceResult === 'function') {
                        window.handleLabDefteriVoiceResult(payloadStr);
                    }
                });
            }

            if (pyBackend.upload_progress) {
                pyBackend.upload_progress.connect(function(payloadStr) {
                    try {
                        const data = JSON.parse(payloadStr);
                        if (typeof window.handleUploadProgress === 'function') {
                            window.handleUploadProgress(data);
                        }
                    } catch (e) { console.error("upload_progress parse error:", e); }
                });
            }

            if (pyBackend.aiSettingsUpdated) {
                pyBackend.aiSettingsUpdated.connect(function(payloadStr) {
                    if (typeof window.handleAiSettingsUpdated === 'function') {
                        window.handleAiSettingsUpdated(payloadStr);
                    }
                });
            }

            if (pyBackend.aiTestResult) {
                pyBackend.aiTestResult.connect(function(payloadStr) {
                    if (typeof window.handleAiTestResult === 'function') {
                        window.handleAiTestResult(payloadStr);
                    }
                });
            }

            if (pyBackend.darwinChatEvent) {
                pyBackend.darwinChatEvent.connect(function(payloadStr) {
                    if (typeof window.handleDarwinChatEvent === 'function') {
                        window.handleDarwinChatEvent(payloadStr);
                    }
                });
            }

            if (pyBackend.abstractJobEvent) {
                pyBackend.abstractJobEvent.connect(function(payloadStr) {
                    if (typeof window.handleAbstractJobEvent === 'function') {
                        window.handleAbstractJobEvent(payloadStr);
                    }
                });
            }

            if (pyBackend.mcpSessionEvent) {
                pyBackend.mcpSessionEvent.connect(function(payloadStr) {
                    if (typeof window.handleMcpSessionEvent === 'function') {
                        window.handleMcpSessionEvent(payloadStr);
                    }
                });
            }

            // Gerekli dinleyiciler bağlandıktan sonra verileri iste (Projelerin yüklenmesi için ufak bir bekleme süresiyle)
            setTimeout(() => {
                pyBackend.request_data();
                if (typeof pyBackend.get_ai_settings === 'function') {
                    try { pyBackend.get_ai_settings(); } catch (e) { console.warn("get_ai_settings init error:", e); }
                }
                if (typeof pyBackend.get_darwin_chat_state === 'function') {
                    try { pyBackend.get_darwin_chat_state(); } catch (e) { console.warn("get_darwin_chat_state init error:", e); }
                }
                if (typeof window.refreshDailyBriefing === 'function') {
                    try { window.refreshDailyBriefing(); } catch (e) { console.warn("refreshDailyBriefing init error:", e); }
                }
            }, 300);
        });

        function updateDarwinStatusIndicator() {
            const el = document.getElementById('darwin-status');
            if (!el) return;
            const ai = window._aiSettingsState || {};
            const hasKey = Boolean(ai.has_api_key || ai.has_key);
            el.innerHTML = '';
            const dot = document.createElement('span');
            if (hasKey) {
                el.className = 'text-[#4fdbc8] flex items-center gap-1';
                dot.className = 'w-2 h-2 rounded-full bg-[#4fdbc8] inline-block';
                el.appendChild(dot);
                el.appendChild(document.createTextNode(' API Key'));
            } else {
                el.className = 'text-[#ff5451] flex items-center gap-1';
                dot.className = 'w-2 h-2 rounded-full bg-[#ff5451] inline-block';
                el.appendChild(dot);
                el.appendChild(document.createTextNode(' API Key Gerekli'));
            }
        }
        window.updateDarwinStatusIndicator = updateDarwinStatusIndicator;

        let sonOnboardingDone = '__ilk__';
        let _sonProjImza = null;
        let _sonProjEl = null;
        let _sonDosyaImza = null;
        let _sonDosyaEl = null;
        function updateUI(data, ayniPayload) {
            window.currentProjectData = data;
            window.currentAuditTrail = data.islem_gecmisi || [];
            
            // Onboarding check
            if (data.onboarding_done !== sonOnboardingDone) {
                sonOnboardingDone = data.onboarding_done;
                showOnboardingWizard(data.onboarding_done === false);
            }
            
            // Update security settings inputs
            if (typeof data.encryption_enabled !== 'undefined') {
                const encCheckbox = document.getElementById('settings-enc');
                if (encCheckbox) {
                    encCheckbox.checked = data.encryption_enabled;
                    const dot = document.getElementById('settings-enc-dot');
                    if (dot) {
                        if (data.encryption_enabled) {
                            dot.classList.add('translate-x-5', 'bg-[#4fdbc8]');
                            dot.classList.remove('left-1');
                        } else {
                            dot.classList.remove('translate-x-5', 'bg-[#4fdbc8]');
                            dot.classList.add('left-1');
                        }
                    }
                }
            }
            
            // Update User Profile UI
            if (data.user_profile) {
                const title = data.user_profile.title || "";
                const name = data.user_profile.name || "";
                if (title || name) {
                    let displayName = name;
                    if (title) displayName = title + " " + name;
                    document.getElementById('user-name').innerText = displayName.trim();
                }
                
                document.getElementById('profile-title').value = data.user_profile.title || "";
                document.getElementById('profile-name').value = data.user_profile.name || "";
                document.getElementById('profile-orcid').value = data.user_profile.orcid || "";
                document.getElementById('profile-institute').value = data.user_profile.institute || "";

                if (document.getElementById('display-profile-fullname')) {
                    document.getElementById('display-profile-fullname').innerText = name || "Araştırmacı";
                }
                if (document.getElementById('display-profile-title')) {
                    document.getElementById('display-profile-title').innerText = title || "Unvan Belirtilmemiş";
                }
                if (document.getElementById('display-profile-orcid')) {
                    document.getElementById('display-profile-orcid').innerText = data.user_profile.orcid || "-";
                }
                if (document.getElementById('display-profile-institute')) {
                    document.getElementById('display-profile-institute').innerText = data.user_profile.institute || "-";
                }
            }

            // Update Drive Status
            if (data.drive_status) {
                const statusText = document.getElementById('drive-status-text');
                const accountText = document.getElementById('drive-account-text');
                const loginBtn = document.getElementById('btn-drive-login');
                const logoutBtn = document.getElementById('btn-drive-logout');
                
                if (data.drive_status.connected) {
                    if (statusText) {
                        statusText.innerText = 'Bağlı';
                        statusText.className = 'text-xs font-bold text-[#4fdbc8]';
                    }
                    if (accountText) accountText.innerText = data.drive_status.email || '-';
                    if (loginBtn) loginBtn.classList.add('hidden');
                    if (logoutBtn) logoutBtn.classList.remove('hidden');
                } else {
                    if (statusText) {
                        statusText.innerText = 'Bağlantı Yok';
                        statusText.className = 'text-xs font-bold text-[#ff5451]';
                    }
                    if (accountText) accountText.innerText = '-';
                    if (loginBtn) loginBtn.classList.remove('hidden');
                    if (logoutBtn) logoutBtn.classList.add('hidden');
                }
            }

            // Update workspace title
            if (data.stats.active_project_name) {
                document.getElementById('workspace-title').innerText = "📂 " + data.stats.active_project_name + " Son Eklenenler";
            } else {
                document.getElementById('workspace-title').innerText = "📂 Genel Çalışma Alanı";
            }
            
            // Proje Bilgileri Kartını Göster/Gizle (Hem Dashboard hem Dosyalar için)
            const infoCard = document.getElementById('project-info-card');
            const infoCardFiles = document.getElementById('project-info-card-files');
            if (data.active_project) {
                if(infoCard) infoCard.classList.remove('hidden');
                if(infoCardFiles) infoCardFiles.classList.remove('hidden');
                
                // Dashboard Card Updates
                if(document.getElementById('info-project-name')) document.getElementById('info-project-name').innerText = "📝 " + data.active_project.ad;
                if(document.getElementById('info-project-date')) document.getElementById('info-project-date').innerText = data.active_project.baslangic || "-";
                if(document.getElementById('info-project-researchers')) document.getElementById('info-project-researchers').innerText = data.active_project.arastirmacilar || "Belirtilmemiş";
                
                // Files Card Updates
                if(document.getElementById('info-project-name-files')) document.getElementById('info-project-name-files').innerText = "📝 " + data.active_project.ad;
                if(document.getElementById('info-project-date-files')) document.getElementById('info-project-date-files').innerText = data.active_project.baslangic || "-";
                if(document.getElementById('info-project-researchers-files')) document.getElementById('info-project-researchers-files').innerText = data.active_project.arastirmacilar || "Belirtilmemiş";
                
                const statusSpan = document.getElementById('info-project-status');
                const statusSpanFiles = document.getElementById('info-project-status-files');
                const status = data.active_project.durum || "Aktif";
                
                let colorClass = "text-[#4fdbc8] ml-1";
                if(status === 'Beklemede') colorClass = "text-[#facc15] ml-1";
                else if(status === 'Bitti') colorClass = "text-[#ff5451] ml-1";
                
                if(statusSpan) {
                    statusSpan.innerText = status;
                    statusSpan.className = colorClass;
                }
                if(statusSpanFiles) {
                    statusSpanFiles.innerText = status;
                    statusSpanFiles.className = colorClass;
                }
            } else {
                if(infoCard) infoCard.classList.add('hidden');
                if(infoCardFiles) infoCardFiles.classList.add('hidden');
            }
            
            // İstatistikler
            document.getElementById('stat-files').innerText = data.stats.total_files;
            
            let activeProjectPendingTasks = 0;
            if (data.active_project && data.active_project.todo_list) {
                activeProjectPendingTasks = data.active_project.todo_list.filter(t => !t.completed).length;
            }
            document.getElementById('stat-tasks').innerText = activeProjectPendingTasks;
            
            // Projeler Listesi
            const projList = document.getElementById('project-list');
            const projelerArr = Array.isArray(data.projects) ? data.projects : [];
            const projImza = JSON.stringify([
                data.active_pid,
                projelerArr.map(p => [p.id, p.ad, p.baslangic, p.pending_tasks])
            ]);
            if (projList && (!ayniPayload || projImza !== _sonProjImza || _sonProjEl !== projList)) {
                _sonProjImza = projImza;
                _sonProjEl = projList;
                projList.innerHTML = '';

                projelerArr.forEach(p => {
                    const div = document.createElement('div');
                    const isSelected = p.id === data.active_pid;
                    div.className = `p-3 rounded bg-transparent border cyber-hover mb-2 transition-all duration-300 ${isSelected ? 'border-[#4fdbc8] shadow-[0_0_15px_rgba(79,219,200,0.2)]' : 'border-[#1e2d4a]'} relative group`;
                    div.onclick = () => pyBackend.open_project_detail(p.id);
                    const hasPending = p.pending_tasks > 0;
                    let bellHtml = hasPending ? `<span class="material-symbols-outlined text-[#facc15] text-[18px] animate-pulse" title="${esc(p.pending_tasks)} bekleyen görev">notifications_active</span>` : ``;
                    
                    div.innerHTML = `
                        <div class="flex justify-between items-start">
                            <h4 class="font-semibold text-sm text-[#b0b8d0]">${esc(p.ad)}</h4>
                            <div class="flex items-center gap-1">
                                ${bellHtml}
                                <div class="hidden group-hover:flex items-center gap-1 ml-2">
                                    <button data-proje-aksiyon="ad" class="p-0.5 text-xs text-[#4fdbc8] hover:text-white transition-colors border-none bg-transparent" title="Yeniden Adlandır">
                                        <span class="material-symbols-outlined text-[16px]">edit</span>
                                    </button>
                                    <button data-proje-aksiyon="paylas" class="p-0.5 text-xs text-[#4fdbc8] hover:text-white transition-colors border-none bg-transparent" title="Paylaş">
                                        <span class="material-symbols-outlined text-[16px]">share</span>
                                    </button>
                                    <button data-proje-aksiyon="sil" class="p-0.5 text-xs text-[#ff5451] hover:text-white transition-colors border-none bg-transparent" title="Sil">
                                        <span class="material-symbols-outlined text-[16px]">delete</span>
                                    </button>
                                </div>
                            </div>
                        </div>
                        <p class="text-xs text-[#6b7394] mt-1">${esc(p.baslangic)}</p>
                    `;
                    projList.appendChild(div);

                    const projeAdBtn = div.querySelector('button[data-proje-aksiyon="ad"]');
                    if (projeAdBtn) projeAdBtn.addEventListener('click', ev => { ev.stopPropagation(); renameProjectHtml(p.id, p.ad); });
                    const projePaylasBtn = div.querySelector('button[data-proje-aksiyon="paylas"]');
                    if (projePaylasBtn) projePaylasBtn.addEventListener('click', ev => { ev.stopPropagation(); shareProjectHtml(p.id); });
                    const projeSilBtn = div.querySelector('button[data-proje-aksiyon="sil"]');
                    if (projeSilBtn) projeSilBtn.addEventListener('click', ev => { ev.stopPropagation(); deleteProjectHtml(p.id, p.ad); });
                });
            }

            // Son Dosyalar
            const fileList = document.getElementById('file-list');
            const dosyalarArr = Array.isArray(data.recent_files) ? data.recent_files : [];
            const dosyaImza = JSON.stringify(dosyalarArr.map(f => [f.project_id, f.name, f.type, f.project_name]));
            if (fileList && (!ayniPayload || dosyaImza !== _sonDosyaImza || _sonDosyaEl !== fileList)) {
                _sonDosyaImza = dosyaImza;
                _sonDosyaEl = fileList;
                fileList.innerHTML = '';
                dosyalarArr.forEach(f => {
                    const tr = document.createElement('tr');
                    tr.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] cursor-pointer transition-colors";
                    tr.onclick = () => pyBackend.open_project_detail(f.project_id);
                    const iconStr = fileIconHtml(f.name, f.type === 'folder' ? 'folder' : 'file', 20);
                    tr.innerHTML = `
                        <td class="px-4 py-3 flex items-center gap-3">${iconStr} <span class="truncate">${esc(f.name)}</span></td>
                        <td class="px-4 py-3 text-[#b0b8d0]">${esc(f.type)}</td>
                        <td class="px-4 py-3 text-[#b0b8d0]">${esc(f.project_name)}</td>
                    `;
                    fileList.appendChild(tr);
                });
            }
            
            if (!ayniPayload) {
                if (document.getElementById('view-files').classList.contains('hidden') === false) {
                    renderProjectFiles();
                }
                if (document.getElementById('view-envanter') && document.getElementById('view-envanter').classList.contains('hidden') === false) {
                    renderEnvanter();
                }
            }

            if (typeof handleEnvanterPayload === 'function') {
                handleEnvanterPayload(data);
            }

            updateDarwinStatusIndicator(data);
            if (typeof window.syncChatProjectContext === 'function') {
                window.syncChatProjectContext(data);
            }

            if (!ayniPayload) {
                // Render Prosedürler sekmesi
                if (document.getElementById('view-prosedurler') && document.getElementById('view-prosedurler').classList.contains('hidden') === false) {
                    renderProsedurler();
                }

                // Render Lab Defteri sekmesi
                if (document.getElementById('view-lab-defteri') && document.getElementById('view-lab-defteri').classList.contains('hidden') === false) {
                    renderLabDefteri();
                }

                // Render Deneyler sekmesi
                if (document.getElementById('view-deneyler') && document.getElementById('view-deneyler').classList.contains('hidden') === false) {
                    renderDeneyler();
                }

                // Render Yapılacaklar sekmesi
                if (document.getElementById('view-yapilacaklar') && document.getElementById('view-yapilacaklar').classList.contains('hidden') === false) {
                    renderYapilacaklar();
                }

                if (document.getElementById('view-ornekler') && document.getElementById('view-ornekler').classList.contains('hidden') === false && typeof renderOrnekler === 'function') {
                    renderOrnekler();
                }
            }
        }

        let currentFolderId = "";
        let folderHistory = [];

        function goBackFolder() {
            if (folderHistory.length > 0) {
                currentFolderId = folderHistory.pop();
                renderProjectFiles();
            }
        }

        function switchView(viewName) {
            if (viewName !== 'dashboard' && viewName !== 'ayarlar' && viewName !== 'envanter') {
                if (!window.currentProjectData || !window.currentProjectData.active_pid) {
                    showModernAlert('Proje Seçilmedi', 'Lütfen önce sol menüden bir proje seçin.', 'warning');
                    return;
                }
            }

            document.querySelectorAll('.view-panel').forEach(el => el.classList.add('hidden'));
            document.getElementById('view-' + viewName).classList.remove('hidden');
            
            // Sidebar aktif stil
            document.getElementById('nav-dashboard').className = "w-full text-left px-3 py-2 rounded bg-transparent border border-transparent hover:border-[#4fdbc8] text-[#b0b8d0] hover:text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
            document.getElementById('nav-files').className = "w-full text-left px-3 py-2 rounded bg-transparent border border-transparent hover:border-[#4fdbc8] text-[#b0b8d0] hover:text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
            if(document.getElementById('nav-envanter')) document.getElementById('nav-envanter').className = "w-full text-left px-3 py-2 rounded bg-transparent border border-transparent hover:border-[#4fdbc8] text-[#b0b8d0] hover:text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
            if(document.getElementById('nav-prosedurler')) document.getElementById('nav-prosedurler').className = "w-full text-left px-3 py-2 rounded bg-transparent border border-transparent hover:border-[#4fdbc8] text-[#b0b8d0] hover:text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
            if(document.getElementById('nav-lab-defteri')) document.getElementById('nav-lab-defteri').className = "w-full text-left px-3 py-2 rounded bg-transparent border border-transparent hover:border-[#4fdbc8] text-[#b0b8d0] hover:text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
            if(document.getElementById('nav-ornekler')) document.getElementById('nav-ornekler').className = "w-full text-left px-3 py-2 rounded bg-transparent border border-transparent hover:border-[#4fdbc8] text-[#b0b8d0] hover:text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
            const navDeneyler = document.getElementById('nav-deneyler');
            if(navDeneyler) navDeneyler.className = "w-full text-left px-3 py-2 rounded bg-transparent border border-transparent hover:border-[#4fdbc8] text-[#b0b8d0] hover:text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
            const navYapilacaklar = document.getElementById('nav-yapilacaklar');
            if(navYapilacaklar) navYapilacaklar.className = "w-full text-left px-3 py-2 rounded bg-transparent border border-transparent hover:border-[#4fdbc8] text-[#b0b8d0] hover:text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
            
            if (viewName === 'dashboard') {
                document.getElementById('nav-dashboard').className = "w-full text-left px-3 py-2 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
                if (typeof window.refreshDailyBriefing === 'function') {
                    try { window.refreshDailyBriefing(); } catch (e) { /* ignore */ }
                }
            } else if (viewName === 'files') {
                document.getElementById('nav-files').className = "w-full text-left px-3 py-2 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
                renderProjectFiles();
            } else if (viewName === 'envanter') {
                if(document.getElementById('nav-envanter')) document.getElementById('nav-envanter').className = "w-full text-left px-3 py-2 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
                renderEnvanter();
                if (pyBackend && pyBackend.envantere_gir) {
                    pyBackend.envantere_gir();
                }
            } else if (viewName === 'prosedurler') {
                if(document.getElementById('nav-prosedurler')) document.getElementById('nav-prosedurler').className = "w-full text-left px-3 py-2 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
                renderProsedurler();
            } else if (viewName === 'lab-defteri') {
                if(document.getElementById('nav-lab-defteri')) document.getElementById('nav-lab-defteri').className = "w-full text-left px-3 py-2 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
                renderLabDefteri();
            } else if (viewName === 'deneyler') {
                const navDeneyler = document.getElementById('nav-deneyler');
                if(navDeneyler) navDeneyler.className = "w-full text-left px-3 py-2 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
                renderDeneyler();
            } else if (viewName === 'yapilacaklar') {
                const navYapilacaklar = document.getElementById('nav-yapilacaklar');
                if(navYapilacaklar) navYapilacaklar.className = "w-full text-left px-3 py-2 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
                renderYapilacaklar();
            } else if (viewName === 'ornekler') {
                if(document.getElementById('nav-ornekler')) document.getElementById('nav-ornekler').className = "w-full text-left px-3 py-2 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#4fdbc8] transition-colors text-sm font-medium flex items-center gap-2";
                renderOrnekler();
            }
        }
        
        function goToTarget(target, action, detay) {
            toggleAuditModal(false);
            if (typeof switchTo === 'function') {
                switchTo('dosyalar');
            } else {
                switchView('files');
            }
            
            // Navigate to folder
            if (window.currentProjectData && window.currentProjectData.project_files) {
                const fileEntry = window.currentProjectData.project_files.find(f => f.name === target);
                if (fileEntry) {
                    if (typeof folderHistory !== 'undefined' && currentFolderId !== (fileEntry.parent || "")) {
                        folderHistory.push(currentFolderId);
                        currentFolderId = fileEntry.parent || "";
                    }
                }
            }
            
            if (document.getElementById('dosyalar-search')) {
                document.getElementById('dosyalar-search').value = "";
                if (typeof renderDosyalar === 'function') renderDosyalar();
            }
            if (document.getElementById('files-search')) {
                document.getElementById('files-search').value = "";
                if (typeof renderProjectFiles === 'function') renderProjectFiles();
            }
            
            // Trigger Python comment dialog or HTML modal
            if (action && (action === "YORUM_EKLEME" || action === "YORUM_TAMAMLANDI" || action === "YORUM_IPTAL")) {
                let highlightText = "";
                if (detay) {
                    const match = detay.match(/yorum.*:\s*'([^']+)'$/);
                    if (match) highlightText = match[1].replace(/&#39;/g, "'");
                }
                
                let targetFileId = null;
                if (window.currentProjectData && window.currentProjectData.project_files) {
                    const fileEntry = window.currentProjectData.project_files.find(f => f.name === target);
                    if (fileEntry) targetFileId = fileEntry.id;
                }
                
                if (targetFileId && typeof showCommentsModal === 'function') {
                    showCommentsModal(targetFileId, highlightText);
                } else if (window.pyBackend) {
                    window.pyBackend.open_comments(target, highlightText);
                }
            }
        }
