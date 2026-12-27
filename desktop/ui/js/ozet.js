
        // ── Akademik Özet Üret Modalı (API Key & Tek Seferlik MCP) ────────────────
        const _ozetState = {
            activeTab: 'api',
            useCustomKeyForm: false,
            selectedFileIds: new Set(),
            apiBusy: false,
            mcpActive: false,
            mcpExpiresAtMs: 0,
            mcpTimerId: null
        };

        function _getOzetProviderDefaults() {
            if (window.AI_PROVIDER_DEFAULTS) return window.AI_PROVIDER_DEFAULTS;
            return {
                anthropic: {
                    label: 'Anthropic (Claude)',
                    default_model: 'claude-sonnet-4-20250514',
                    models: ['claude-sonnet-4-20250514', 'claude-3-5-haiku-20241022'],
                    base_url: 'https://api.anthropic.com/v1/messages'
                },
                openai: {
                    label: 'OpenAI (GPT)',
                    default_model: 'gpt-4o-mini',
                    models: ['gpt-4o-mini', 'gpt-4o', 'o3-mini'],
                    base_url: 'https://api.openai.com/v1/chat/completions'
                },
                gemini: {
                    label: 'Google Gemini',
                    default_model: 'gemini-4-hydrogen',
                    models: ['gemini-4-hydrogen', 'gemini-4-neon', 'gemini-4-carbon', 'gemini-3.8-flash', 'gemini-3.5-flash', 'gemini-3.5-flash-lite'],
                    base_url: 'https://generativelanguage.googleapis.com/v1beta/models'
                },
                custom: {
                    label: 'Özel / OpenAI-Uyumlu',
                    default_model: 'llama3.2',
                    models: ['llama3.2', 'qwen2.5:7b', 'mistral'],
                    base_url: 'http://localhost:11434/v1/chat/completions'
                }
            };
        }

        function _getActiveProjectNonFolderFiles() {
            const data = window.currentProjectData;
            if (!data || !data.active_pid || !Array.isArray(data.project_files)) {
                return [];
            }
            return data.project_files.filter(function (f) {
                return f && f.type !== 'folder' && f.id;
            });
        }

        function _setOzetBoxMsg(elId, msg, kind) {
            const el = document.getElementById(elId);
            if (!el) return;
            if (!msg) {
                el.classList.add('hidden');
                el.textContent = '';
                return;
            }
            el.classList.remove('hidden');
            el.textContent = String(msg);
            if (kind === 'success') {
                el.className = 'p-3 rounded-lg text-xs border border-[#4fdbc8]/40 bg-[rgba(79,219,200,0.10)] text-[#4fdbc8] whitespace-pre-wrap break-words';
            } else if (kind === 'error') {
                el.className = 'p-3 rounded-lg text-xs border border-[#ff5451]/40 bg-[rgba(255,84,81,0.10)] text-[#ff5451] whitespace-pre-wrap break-words';
            } else {
                el.className = 'p-3 rounded-lg text-xs border border-[#facc15]/40 bg-[rgba(250,204,21,0.10)] text-[#facc15] whitespace-pre-wrap break-words';
            }
        }

        function updateOzetSelectedCount() {
            const el = document.getElementById('ozet-selected-files-count');
            if (!el) return;
            const total = _getActiveProjectNonFolderFiles().length;
            const sel = _ozetState.selectedFileIds.size;
            el.textContent = sel + ' / ' + total + ' seçili';
        }

        function renderOzetFileAllowlist() {
            const container = document.getElementById('ozet-files-allowlist');
            if (!container) return;
            container.innerHTML = '';

            const files = _getActiveProjectNonFolderFiles();
            const validIds = new Set(files.map(function (f) { return String(f.id); }));
            Array.from(_ozetState.selectedFileIds).forEach(function (id) {
                if (!validIds.has(id)) _ozetState.selectedFileIds.delete(id);
            });

            if (files.length === 0) {
                const p = document.createElement('p');
                p.className = 'text-xs text-[#6b7394] py-2 text-center';
                p.textContent = 'Aktif projede paylaşılabilir dosya bulunmuyor (yalnızca notlar ve prosedürler kullanılabilir).';
                container.appendChild(p);
                updateOzetSelectedCount();
                return;
            }

            const frag = document.createDocumentFragment();
            files.forEach(function (f) {
                const fid = String(f.id);
                const label = document.createElement('label');
                label.className = 'flex items-center justify-between gap-2 px-2.5 py-1.5 rounded hover:bg-[#111a30] cursor-pointer text-xs text-[#e2e8f8] transition-colors';

                const left = document.createElement('span');
                left.className = 'flex items-center gap-2 min-w-0';

                const cb = document.createElement('input');
                cb.type = 'checkbox';
                cb.className = 'accent-[#4fdbc8] w-3.5 h-3.5 shrink-0 ozet-file-cb';
                cb.dataset.fileId = fid;
                cb.checked = _ozetState.selectedFileIds.has(fid);
                cb.addEventListener('change', function () {
                    if (cb.checked) _ozetState.selectedFileIds.add(fid);
                    else _ozetState.selectedFileIds.delete(fid);
                    updateOzetSelectedCount();
                });

                const nameSpan = document.createElement('span');
                nameSpan.className = 'truncate';
                nameSpan.textContent = String(f.name || fid);
                nameSpan.title = String(f.name || fid);

                left.appendChild(cb);
                left.appendChild(nameSpan);

                const metaSpan = document.createElement('span');
                metaSpan.className = 'text-[10px] text-[#6b7394] font-mono shrink-0';
                metaSpan.textContent = f.size ? String(f.size) : (f.type || 'dosya');

                label.appendChild(left);
                label.appendChild(metaSpan);
                frag.appendChild(label);
            });
            container.appendChild(frag);

            updateOzetSelectedCount();
        }
        window.renderOzetFileAllowlist = renderOzetFileAllowlist;

        function ozetSelectAllFiles(selectAll) {
            const files = _getActiveProjectNonFolderFiles();
            _ozetState.selectedFileIds.clear();
            if (selectAll) {
                files.forEach(function (f) { _ozetState.selectedFileIds.add(String(f.id)); });
            }
            const cbs = document.querySelectorAll('#ozet-files-allowlist .ozet-file-cb');
            cbs.forEach(function (cb) { cb.checked = Boolean(selectAll); });
            updateOzetSelectedCount();
        }
        window.ozetSelectAllFiles = ozetSelectAllFiles;

        function getOzetSelectedFileIds() {
            return Array.from(_ozetState.selectedFileIds);
        }

        function _getOzetCommonOptions() {
            const incNotebookEl = document.getElementById('ozet-include-notebook');
            const incProcEl = document.getElementById('ozet-include-procedures');
            const modeEl = document.querySelector('input[name="ozet_latex_mode"]:checked');
            const latexMode = modeEl ? modeEl.value : 'abstract_only';
            return {
                include_notebook: incNotebookEl ? Boolean(incNotebookEl.checked) : true,
                include_procedures: incProcEl ? Boolean(incProcEl.checked) : true,
                approved_file_ids: getOzetSelectedFileIds(),
                latex_mode: latexMode,
                full_report: latexMode === 'full_report'
            };
        }

        function _populateOzetModelSelect(models, selectedValue) {
            if (typeof window._populateAiModelSelect === 'function') {
                window._populateAiModelSelect('ozet-api-model', models, selectedValue, 'ozet-api-model-custom');
                return;
            }
            const sel = document.getElementById('ozet-api-model');
            const customEl = document.getElementById('ozet-api-model-custom');
            if (!sel) return;
            const list = Array.isArray(models) ? models : [];
            const val = (typeof selectedValue === 'string') ? selectedValue.trim() : '';
            sel.innerHTML = '';
            list.forEach(function (m) {
                const opt = document.createElement('option');
                opt.value = m;
                opt.textContent = m;
                sel.appendChild(opt);
            });
            const customOpt = document.createElement('option');
            customOpt.value = '__custom__';
            customOpt.textContent = 'Diğer (elle yaz)...';
            sel.appendChild(customOpt);
            if (val && list.indexOf(val) >= 0) {
                sel.value = val;
                if (customEl) customEl.classList.add('hidden');
            } else if (val) {
                sel.value = '__custom__';
                if (customEl) { customEl.value = val; customEl.classList.remove('hidden'); }
            } else if (list.length > 0) {
                sel.value = list[0];
                if (customEl) customEl.classList.add('hidden');
            }
        }

        function onOzetModelSelectChange() {
            const sel = document.getElementById('ozet-api-model');
            const customEl = document.getElementById('ozet-api-model-custom');
            if (!sel || !customEl) return;
            if (sel.value === '__custom__') {
                customEl.classList.remove('hidden');
            } else {
                customEl.classList.add('hidden');
            }
        }
        window.onOzetModelSelectChange = onOzetModelSelectChange;

        function _getSelectedOzetModel(cfg) {
            const modelEl = document.getElementById('ozet-api-model');
            const customEl = document.getElementById('ozet-api-model-custom');
            if (!modelEl) return cfg.default_model;
            if (modelEl.value === '__custom__') {
                const customVal = customEl ? customEl.value.trim() : '';
                return customVal || cfg.default_model;
            }
            const val = (modelEl.value || '').trim();
            return val || cfg.default_model;
        }

        function onOzetProviderChange(preserveModel) {
            const provEl = document.getElementById('ozet-api-provider');
            const baseWrap = document.getElementById('ozet-api-baseurl-wrap');
            const baseEl = document.getElementById('ozet-api-baseurl');
            if (!provEl) return;

            const defaults = _getOzetProviderDefaults();
            const prov = provEl.value || 'anthropic';
            const cfg = defaults[prov] || defaults.anthropic;

            let desiredModel = cfg.default_model;
            if (preserveModel) {
                desiredModel = _getSelectedOzetModel(cfg);
            }
            _populateOzetModelSelect(cfg.models, desiredModel);
            onOzetModelSelectChange();

            if (baseWrap) {
                if (prov === 'custom') {
                    baseWrap.classList.remove('hidden');
                    if (baseEl && !baseEl.value.trim()) baseEl.value = cfg.base_url;
                } else {
                    baseWrap.classList.add('hidden');
                }
            }
        }
        window.onOzetProviderChange = onOzetProviderChange;

        function syncOzetSavedKeyBanner() {
            const state = window._aiSettingsState || {};
            const banner = document.getElementById('ozet-saved-key-banner');
            const textEl = document.getElementById('ozet-saved-key-text');
            const subEl = document.getElementById('ozet-saved-key-sub');
            const formWrap = document.getElementById('ozet-api-form-fields');
            const toggleBtn = document.getElementById('btn-ozet-toggle-custom-key');

            const defaults = _getOzetProviderDefaults();
            const provCfg = defaults[state.provider || 'anthropic'] || defaults.anthropic;

            if (state.has_key) {
                if (banner) banner.classList.remove('hidden');
                if (textEl) {
                    textEl.textContent = 'Kayıtlı Anahtar Hazır: ' + provCfg.label + ' / ' + (state.model || provCfg.default_model);
                }
                if (subEl) {
                    subEl.textContent = state.masked_key
                        ? ('Kasa anahtarı (' + state.masked_key + ') otomatik kullanılacak.')
                        : 'Ayarlardaki güvenli kasadan otomatik kullanılacak.';
                }
                if (formWrap) {
                    if (_ozetState.useCustomKeyForm) formWrap.classList.remove('hidden');
                    else formWrap.classList.add('hidden');
                }
                if (toggleBtn) {
                    toggleBtn.textContent = _ozetState.useCustomKeyForm ? 'Kayıtlı anahtarı kullan' : 'Farklı anahtar gir';
                }
            } else {
                if (banner) banner.classList.add('hidden');
                if (formWrap) formWrap.classList.remove('hidden');
            }
        }
        window.syncOzetSavedKeyBanner = syncOzetSavedKeyBanner;

        function toggleOzetCustomKeyForm() {
            _ozetState.useCustomKeyForm = !_ozetState.useCustomKeyForm;
            syncOzetSavedKeyBanner();
        }
        window.toggleOzetCustomKeyForm = toggleOzetCustomKeyForm;

        function switchOzetTab(tab) {
            const target = (tab === 'mcp') ? 'mcp' : 'api';
            _ozetState.activeTab = target;

            const btnApi = document.getElementById('ozet-tab-btn-api');
            const btnMcp = document.getElementById('ozet-tab-btn-mcp');
            const badgeApi = document.getElementById('ozet-tab-badge-api');
            const badgeMcp = document.getElementById('ozet-tab-badge-mcp');
            const panelApi = document.getElementById('ozet-panel-api');
            const panelMcp = document.getElementById('ozet-panel-mcp');

            const activeCls = 'text-left p-4 rounded-lg border-2 border-[#4fdbc8] bg-[rgba(79,219,200,0.10)] shadow-md transition-colors cursor-pointer';
            const idleCls = 'text-left p-4 rounded-lg border border-[#1e2d4a] bg-[#111a30] hover:border-[#4fdbc8]/50 transition-colors cursor-pointer';

            if (target === 'api') {
                if (btnApi) { btnApi.className = activeCls; btnApi.setAttribute('aria-selected', 'true'); }
                if (btnMcp) { btnMcp.className = idleCls; btnMcp.setAttribute('aria-selected', 'false'); }
                if (badgeApi) { badgeApi.textContent = 'Aktif'; badgeApi.className = 'text-[10px] font-bold uppercase px-2 py-0.5 rounded bg-[#4fdbc8]/20 text-[#4fdbc8]'; }
                if (badgeMcp) { badgeMcp.textContent = 'Claude / Antigravity'; badgeMcp.className = 'text-[10px] font-bold uppercase px-2 py-0.5 rounded bg-[#1e2d4a] text-[#6b7394]'; }
                if (panelApi) panelApi.classList.remove('hidden');
                if (panelMcp) panelMcp.classList.add('hidden');
            } else {
                if (btnMcp) { btnMcp.className = activeCls; btnMcp.setAttribute('aria-selected', 'true'); }
                if (btnApi) { btnApi.className = idleCls; btnApi.setAttribute('aria-selected', 'false'); }
                if (badgeMcp) { badgeMcp.textContent = 'Aktif'; badgeMcp.className = 'text-[10px] font-bold uppercase px-2 py-0.5 rounded bg-[#4fdbc8]/20 text-[#4fdbc8]'; }
                if (badgeApi) { badgeApi.textContent = 'Doğrudan API'; badgeApi.className = 'text-[10px] font-bold uppercase px-2 py-0.5 rounded bg-[#1e2d4a] text-[#6b7394]'; }
                if (panelMcp) panelMcp.classList.remove('hidden');
                if (panelApi) panelApi.classList.add('hidden');
            }
        }
        window.switchOzetTab = switchOzetTab;

        function openOzetUretModal() {
            const data = window.currentProjectData;
            if (!data || !data.active_pid) {
                if (typeof showModernAlert === 'function') {
                    showModernAlert('Proje Seçilmedi', 'Akademik özet üretmek için lütfen önce sol menüden bir proje seçin.', 'warning');
                }
                return;
            }

            const modal = document.getElementById('ozet-uret-modal');
            if (!modal) return;

            const projNameEl = document.getElementById('ozet-active-project-name');
            const activeName = (data.active_project && data.active_project.ad)
                ? data.active_project.ad
                : (data.stats && data.stats.active_project_name ? data.stats.active_project_name : 'Aktif Proje');
            if (projNameEl) projNameEl.textContent = activeName;

            _ozetState.useCustomKeyForm = false;
            _setOzetBoxMsg('ozet-api-result-msg', '', 'info');
            _setOzetBoxMsg('ozet-mcp-result-msg', '', 'info');

            // Ayarlar bilgisini form alanlarına yansıt
            const st = window._aiSettingsState || {};
            const provEl = document.getElementById('ozet-api-provider');
            const modelEl = document.getElementById('ozet-api-model');
            const baseEl = document.getElementById('ozet-api-baseurl');
            if (provEl && st.provider) provEl.value = st.provider;
            const _ozetDefaults = _getOzetProviderDefaults();
            const _ozetProv = (provEl && provEl.value) ? provEl.value : (st.provider || 'anthropic');
            const _ozetCfg = _ozetDefaults[_ozetProv] || _ozetDefaults.anthropic;
            onOzetProviderChange(false);
            _populateOzetModelSelect(_ozetCfg.models, st.model || _ozetCfg.default_model);
            onOzetModelSelectChange();
            if (baseEl && st.base_url) baseEl.value = st.base_url;

            syncOzetSavedKeyBanner();
            renderOzetFileAllowlist();
            switchOzetTab(_ozetState.activeTab || 'api');

            modal.classList.remove('hidden');

            if (window.pyBackend && typeof window.pyBackend.get_ai_settings === 'function') {
                setTimeout(function () {
                    try { window.pyBackend.get_ai_settings(); } catch (_) {}
                }, 0);
            }
        }
        window.openOzetUretModal = openOzetUretModal;

        function closeOzetUretModal() {
            const modal = document.getElementById('ozet-uret-modal');
            if (modal) modal.classList.add('hidden');
        }
        window.closeOzetUretModal = closeOzetUretModal;

        function _setOzetApiBusy(busy, progressText) {
            _ozetState.apiBusy = Boolean(busy);
            const btn = document.getElementById('btn-ozet-api-start');
            const prog = document.getElementById('ozet-api-progress');
            const pText = document.getElementById('ozet-api-progress-text');
            if (btn) btn.disabled = Boolean(busy);
            if (prog) {
                if (busy) prog.classList.remove('hidden');
                else prog.classList.add('hidden');
            }
            if (pText && progressText) pText.textContent = String(progressText);
        }

        function startApiAbstract() {
            if (_ozetState.apiBusy) return;
            if (!window.pyBackend || typeof window.pyBackend.generate_abstract_via_api !== 'function') {
                _setOzetBoxMsg('ozet-api-result-msg', 'Backend bağlantısı hazır değil.', 'error');
                return;
            }

            const common = _getOzetCommonOptions();
            const savedState = window._aiSettingsState || {};
            const useSavedKey = Boolean(savedState.has_key && !_ozetState.useCustomKeyForm);

            const provEl = document.getElementById('ozet-api-provider');
            const modelEl = document.getElementById('ozet-api-model');
            const baseEl = document.getElementById('ozet-api-baseurl');
            const keyEl = document.getElementById('ozet-api-key');
            const saveCb = document.getElementById('ozet-save-key-to-vault');

            const provider = useSavedKey ? (savedState.provider || 'anthropic') : (provEl ? provEl.value : 'anthropic');
            const defaults = _getOzetProviderDefaults();
            const cfg = defaults[provider] || defaults.anthropic;
            const model = useSavedKey
                ? (savedState.model || cfg.default_model)
                : _getSelectedOzetModel(cfg);
            const base_url = useSavedKey
                ? (savedState.base_url || '')
                : ((provider === 'custom' && baseEl) ? baseEl.value.trim() : '');
            const api_key = useSavedKey ? '' : (keyEl ? keyEl.value.trim() : '');
            const save_key = (!useSavedKey && saveCb) ? Boolean(saveCb.checked) : false;

            if (!useSavedKey && provider !== 'custom' && !api_key && !savedState.has_key) {
                _setOzetBoxMsg('ozet-api-result-msg', 'Lütfen bir API anahtarı girin veya Ayarlar bölümünden kayıtlı anahtar ekleyin.', 'error');
                return;
            }

            _setOzetBoxMsg('ozet-api-result-msg', '', 'info');
            _setOzetApiBusy(true, 'Darwin AI aktif proje bağlamını topluyor ve özeti üretiyor...');

            try {
                window.pyBackend.generate_abstract_via_api(JSON.stringify({
                    provider: provider,
                    model: model,
                    base_url: base_url,
                    api_key: api_key,
                    save_key: save_key,
                    use_saved_key: useSavedKey,
                    include_notebook: common.include_notebook,
                    include_procedures: common.include_procedures,
                    approved_file_ids: common.approved_file_ids,
                    latex_mode: common.latex_mode,
                    full_report: common.full_report
                }));
            } catch (e) {
                _setOzetApiBusy(false);
                _setOzetBoxMsg('ozet-api-result-msg', 'Özet üretimi başlatılamadı: ' + String(e), 'error');
            }
        }
        window.startApiAbstract = startApiAbstract;

        // ── Darwin Arka Plan Bildirim & Onay Kartı Yardımcıları (XSS Güvenli) ────
        const _darwinToastTimers = {};

        function _ensureDarwinToastContainer() {
            let container = document.getElementById('darwin-abstract-toast-container');
            if (!container) {
                container = document.createElement('div');
                container.id = 'darwin-abstract-toast-container';
                container.className = 'fixed bottom-5 right-5 z-50 flex flex-col gap-3 max-w-sm w-[calc(100vw-2.5rem)] pointer-events-none';
                container.setAttribute('aria-live', 'polite');
                document.body.appendChild(container);
            }
            return container;
        }

        function _removeDarwinToast(toastId) {
            if (_darwinToastTimers[toastId]) {
                clearTimeout(_darwinToastTimers[toastId]);
                delete _darwinToastTimers[toastId];
            }
            const existing = document.getElementById(toastId);
            if (existing && existing.parentNode) {
                existing.parentNode.removeChild(existing);
            }
        }

        function _showDarwinToast(kind, title, message, autoDismissMs) {
            const toastId = (kind === 'error') ? 'darwin-abstract-error-toast' : 'darwin-abstract-info-toast';
            _removeDarwinToast(toastId);

            const container = _ensureDarwinToastContainer();
            const card = document.createElement('div');
            card.id = toastId;
            card.setAttribute('role', kind === 'error' ? 'alert' : 'status');

            const isError = (kind === 'error');
            card.className = isError
                ? 'pointer-events-auto rounded-xl border border-[#ff5451]/75 bg-[#111a30] p-4 shadow-2xl text-[#e2e8f8]'
                : 'pointer-events-auto rounded-xl border border-[#4fdbc8]/60 bg-[#111a30] p-4 shadow-2xl text-[#e2e8f8]';

            const header = document.createElement('div');
            header.className = 'flex items-start justify-between gap-3';

            const titleWrap = document.createElement('div');
            titleWrap.className = 'flex items-center gap-2 min-w-0';

            const dot = document.createElement('span');
            dot.className = isError
                ? 'w-2.5 h-2.5 rounded-full bg-[#ff5451] shrink-0'
                : 'w-2.5 h-2.5 rounded-full bg-[#4fdbc8] animate-pulse shrink-0';

            const titleEl = document.createElement('h4');
            titleEl.className = isError
                ? 'text-xs font-bold text-[#ff5451] truncate'
                : 'text-xs font-bold text-[#4fdbc8] truncate';
            titleEl.textContent = String(title || '');

            titleWrap.appendChild(dot);
            titleWrap.appendChild(titleEl);

            const closeBtn = document.createElement('button');
            closeBtn.type = 'button';
            closeBtn.className = 'text-[#6b7394] hover:text-[#e2e8f8] text-sm leading-none px-1 cursor-pointer';
            closeBtn.setAttribute('aria-label', 'Bildirimi kapat');
            closeBtn.textContent = '×';
            closeBtn.addEventListener('click', function () {
                _removeDarwinToast(toastId);
            });

            header.appendChild(titleWrap);
            header.appendChild(closeBtn);

            const bodyEl = document.createElement('p');
            bodyEl.className = 'mt-1.5 text-xs text-[#b0b8d0] leading-relaxed whitespace-pre-wrap break-words';
            bodyEl.textContent = String(message || '');

            card.appendChild(header);
            card.appendChild(bodyEl);
            container.appendChild(card);

            if (typeof autoDismissMs === 'number' && autoDismissMs > 0) {
                _darwinToastTimers[toastId] = setTimeout(function () {
                    _removeDarwinToast(toastId);
                }, autoDismissMs);
            }
        }

        function _showDarwinReadyCard(ev) {
            const cardId = 'darwin-abstract-ready-card';
            _removeDarwinToast('darwin-abstract-info-toast');
            _removeDarwinToast(cardId);

            const container = _ensureDarwinToastContainer();
            const fileName = String((ev && (ev.file_name || ev.filename)) || 'Akademik Özet.tex');
            const texPath = String((ev && (ev.tex_path || ev.path)) || '');

            const card = document.createElement('div');
            card.id = cardId;
            card.setAttribute('role', 'dialog');
            card.setAttribute('aria-label', 'Akademik Özet Hazır');
            card.className = 'pointer-events-auto rounded-xl border-2 border-[#4fdbc8] bg-[#111a30] p-4 shadow-2xl text-[#e2e8f8]';

            const header = document.createElement('div');
            header.className = 'flex items-start justify-between gap-3';

            const titleEl = document.createElement('h4');
            titleEl.className = 'text-sm font-bold text-[#4fdbc8]';
            titleEl.textContent = '✅ Akademik Özet Hazır!';

            const closeIcon = document.createElement('button');
            closeIcon.type = 'button';
            closeIcon.className = 'text-[#6b7394] hover:text-[#e2e8f8] text-sm leading-none px-1 cursor-pointer';
            closeIcon.setAttribute('aria-label', 'Kapat');
            closeIcon.textContent = '×';
            closeIcon.addEventListener('click', function () {
                _removeDarwinToast(cardId);
            });

            header.appendChild(titleEl);
            header.appendChild(closeIcon);

            const msgEl = document.createElement('p');
            msgEl.className = 'mt-2 text-xs text-[#e2e8f8] leading-relaxed break-words';
            msgEl.textContent = '"' + fileName + '" arka planda üretildi. LaTeX editöründe açılsın mı?';

            const actions = document.createElement('div');
            actions.className = 'mt-3.5 flex items-center justify-end gap-2';

            const dismissBtn = document.createElement('button');
            dismissBtn.type = 'button';
            dismissBtn.className = 'px-3 py-1.5 rounded-lg text-xs font-medium bg-[#1e2d4a] hover:bg-[#2a3c61] text-[#e2e8f8] transition-colors cursor-pointer';
            dismissBtn.textContent = 'Kapat';
            dismissBtn.addEventListener('click', function () {
                _removeDarwinToast(cardId);
            });

            const openBtn = document.createElement('button');
            openBtn.type = 'button';
            openBtn.className = 'px-3.5 py-1.5 rounded-lg text-xs font-bold bg-[#4fdbc8] hover:bg-[#3cc7b4] text-[#0b1121] transition-colors cursor-pointer';
            openBtn.textContent = "Evet, LaTeX'i Aç";
            openBtn.addEventListener('click', function () {
                try {
                    if (window.pyBackend && typeof window.pyBackend.open_generated_abstract_latex === 'function') {
                        window.pyBackend.open_generated_abstract_latex(texPath);
                    } else if (window.pyBackend && typeof window.pyBackend.open_file_native === 'function') {
                        window.pyBackend.open_file_native(texPath);
                    }
                } catch (err) {
                    _showDarwinToast('error', 'LaTeX Açılamadı', 'Dosya açılırken hata oluştu: ' + String(err), 9000);
                }
                _removeDarwinToast(cardId);
            });

            actions.appendChild(dismissBtn);
            actions.appendChild(openBtn);

            card.appendChild(header);
            card.appendChild(msgEl);
            card.appendChild(actions);
            container.appendChild(card);
        }

        function startDarwinAbstract() {
            const msg = 'Yerel Darwin kaldırıldı. Lütfen Ayarlar bölümünden bir API anahtarı girip API Key ile özet üretin.';
            _setOzetBoxMsg('ozet-api-result-msg', msg, 'error');
            _showDarwinToast('error', 'Yerel Darwin Kaldırıldı', msg, 8000);
        }
        window.startDarwinAbstract = startDarwinAbstract;

        function handleAbstractJobEvent(payloadStr) {
            let ev = payloadStr;
            if (typeof payloadStr === 'string') {
                try { ev = JSON.parse(payloadStr); } catch (e) { return; }
            }
            if (!ev || typeof ev !== 'object') return;

            const evType = String(ev.type || '');
            if (evType === 'darwin_abstract_started') {
                _showDarwinToast(
                    'info',
                    'Darwin AI Arka Planda Çalışıyor',
                    String(ev.message || 'Darwin AI özeti arka planda üretiyor. Hazır olduğunda bildirim alacaksınız.'),
                    7000
                );
                return;
            }
            if (evType === 'darwin_abstract_ready') {
                _setOzetApiBusy(false);
                _showDarwinReadyCard(ev);
                return;
            }
            if (evType === 'darwin_abstract_error') {
                _setOzetApiBusy(false);
                _removeDarwinToast('darwin-abstract-info-toast');
                _showDarwinToast(
                    'error',
                    'Darwin Özet Hatası',
                    String(ev.error || ev.message || 'Darwin özet üretimi sırasında hata oluştu.'),
                    10000
                );
                return;
            }

            const status = ev.status || ev.type || ev.event || '';
            if (status === 'started' || status === 'progress' || status === 'running') {
                _setOzetApiBusy(true, String(ev.message || 'Akademik özet üretiliyor...'));
                return;
            }
            if (status === 'completed' || status === 'done' || status === 'success') {
                _setOzetApiBusy(false);
                const msg = String(ev.message || 'Akademik özet başarıyla üretildi ve LaTeX editöründe açıldı.');
                _setOzetBoxMsg('ozet-api-result-msg', msg, 'success');
                return;
            }
            if (status === 'error' || status === 'failed') {
                _setOzetApiBusy(false);
                const errText = String(ev.message || ev.error || 'Özet üretimi sırasında hata oluştu.');
                _setOzetBoxMsg('ozet-api-result-msg', errText, 'error');
                if (evType === 'darwin_abstract_event') {
                    _removeDarwinToast('darwin-abstract-info-toast');
                    _showDarwinToast('error', 'Darwin Özet Hatası', errText, 10000);
                }
            }
        }
        window.handleAbstractJobEvent = handleAbstractJobEvent;
        window.onDarwinAbstractEvent = handleAbstractJobEvent;

        // ── Tek Seferlik MCP Sunucusu Kontrolü ───────────────────────────────────
        function _stopMcpCountdown() {
            if (_ozetState.mcpTimerId !== null) {
                clearInterval(_ozetState.mcpTimerId);
                _ozetState.mcpTimerId = null;
            }
        }

        function _renderMcpCountdown() {
            const el = document.getElementById('ozet-mcp-countdown');
            if (!el) return;
            const remainingSec = Math.max(0, Math.floor((_ozetState.mcpExpiresAtMs - Date.now()) / 1000));
            const mm = String(Math.floor(remainingSec / 60)).padStart(2, '0');
            const ss = String(remainingSec % 60).padStart(2, '0');
            el.textContent = mm + ':' + ss;
            if (remainingSec <= 0) {
                _stopMcpCountdown();
                _setMcpStatusBadge('expired');
            }
        }

        function _startMcpCountdown(expiresAtIso, ttlSeconds) {
            _stopMcpCountdown();
            let targetMs = 0;
            if (expiresAtIso) {
                const parsed = Date.parse(expiresAtIso);
                if (!isNaN(parsed)) targetMs = parsed;
            }
            if (!targetMs) {
                const secs = (typeof ttlSeconds === 'number' && ttlSeconds > 0) ? ttlSeconds : 900;
                targetMs = Date.now() + secs * 1000;
            }
            _ozetState.mcpExpiresAtMs = targetMs;
            _renderMcpCountdown();
            _ozetState.mcpTimerId = setInterval(_renderMcpCountdown, 1000);
        }

        function _setMcpStatusBadge(state) {
            const badge = document.getElementById('ozet-mcp-status-badge');
            if (!badge) return;
            badge.innerHTML = '';

            const dot = document.createElement('span');
            let label = 'Bekliyor';

            if (state === 'connected' || state === 'active') {
                badge.className = 'inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-bold bg-[rgba(79,219,200,0.15)] text-[#4fdbc8] border border-[#4fdbc8]/45';
                dot.className = 'w-2 h-2 rounded-full bg-[#4fdbc8] animate-pulse';
                label = 'Bağlandı';
            } else if (state === 'completed' || state === 'submitted') {
                badge.className = 'inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-bold bg-[rgba(79,219,200,0.18)] text-[#4fdbc8] border border-[#4fdbc8]/50';
                dot.className = 'w-2 h-2 rounded-full bg-[#4fdbc8]';
                label = 'Tamamlandı & Kapatıldı';
            } else if (state === 'expired' || state === 'timeout') {
                badge.className = 'inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-bold bg-[rgba(255,84,81,0.15)] text-[#ff5451] border border-[#ff5451]/45';
                dot.className = 'w-2 h-2 rounded-full bg-[#ff5451]';
                label = 'Süresi Doldu';
            } else if (state === 'stopped' || state === 'cancelled') {
                badge.className = 'inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-bold bg-[#1e2d4a] text-[#b0b8d0] border border-[#1e2d4a]';
                dot.className = 'w-2 h-2 rounded-full bg-[#6b7394]';
                label = 'Kapatıldı';
            } else {
                badge.className = 'inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-bold bg-[rgba(250,204,21,0.15)] text-[#facc15] border border-[#facc15]/40';
                dot.className = 'w-2 h-2 rounded-full bg-[#facc15] animate-pulse';
                label = 'Bekliyor';
            }

            const txt = document.createElement('span');
            txt.textContent = label;
            badge.appendChild(dot);
            badge.appendChild(txt);
        }

        function startMcpSession() {
            if (!window.pyBackend || typeof window.pyBackend.start_mcp_abstract_session !== 'function') {
                _setOzetBoxMsg('ozet-mcp-result-msg', 'Backend MCP servisi hazır değil.', 'error');
                return;
            }
            const common = _getOzetCommonOptions();
            _setOzetBoxMsg('ozet-mcp-result-msg', '', 'info');
            try {
                window.pyBackend.start_mcp_abstract_session(JSON.stringify({
                    include_notebook: common.include_notebook,
                    include_procedures: common.include_procedures,
                    approved_file_ids: common.approved_file_ids,
                    latex_mode: common.latex_mode,
                    full_report: common.full_report
                }));
            } catch (e) {
                _setOzetBoxMsg('ozet-mcp-result-msg', 'MCP sunucusu başlatılamadı: ' + String(e), 'error');
            }
        }
        window.startMcpSession = startMcpSession;

        function stopMcpSession() {
            _stopMcpCountdown();
            _ozetState.mcpActive = false;
            if (window.pyBackend && typeof window.pyBackend.stop_mcp_abstract_session === 'function') {
                try { window.pyBackend.stop_mcp_abstract_session(); } catch (e) { console.warn('stop_mcp_abstract_session hatası:', e); }
            }
            _setMcpStatusBadge('stopped');
            const idle = document.getElementById('ozet-mcp-idle');
            const live = document.getElementById('ozet-mcp-live');
            if (idle) idle.classList.remove('hidden');
            if (live) live.classList.add('hidden');
        }
        window.stopMcpSession = stopMcpSession;

        function installClaudeTempMcp() {
            const msgEl = document.getElementById('ozet-mcp-claude-msg');
            if (window.pyBackend && typeof window.pyBackend.install_claude_mcp_temp_config === 'function') {
                if (msgEl) msgEl.textContent = 'Claude Desktop yapılandırması güncelleniyor...';
                window.pyBackend.install_claude_mcp_temp_config();
            } else if (window.pyBackend && typeof window.pyBackend.inject_claude_mcp === 'function') {
                if (msgEl) msgEl.textContent = 'Claude Desktop yapılandırması güncelleniyor...';
                window.pyBackend.inject_claude_mcp();
            }
        }
        window.installClaudeTempMcp = installClaudeTempMcp;

        function removeClaudeTempMcp() {
            const msgEl = document.getElementById('ozet-mcp-claude-msg');
            if (window.pyBackend && typeof window.pyBackend.remove_claude_mcp_temp_config === 'function') {
                if (msgEl) msgEl.textContent = 'Geçici kayıt temizleniyor...';
                window.pyBackend.remove_claude_mcp_temp_config();
            } else if (window.pyBackend && typeof window.pyBackend.cleanup_claude_mcp === 'function') {
                if (msgEl) msgEl.textContent = 'Geçici kayıt temizleniyor...';
                window.pyBackend.cleanup_claude_mcp();
            }
        }
        window.removeClaudeTempMcp = removeClaudeTempMcp;

        function handleMcpSessionEvent(payloadStr) {
            let ev = payloadStr;
            if (typeof payloadStr === 'string') {
                try { ev = JSON.parse(payloadStr); } catch (e) { return; }
            }
            if (!ev || typeof ev !== 'object') return;

            const status = ev.status || ev.type || ev.event || '';
            const idle = document.getElementById('ozet-mcp-idle');
            const live = document.getElementById('ozet-mcp-live');
            const antEl = document.getElementById('ozet-mcp-antigravity-config');
            const claudeEl = document.getElementById('ozet-mcp-claude-config');
            const promptEl = document.getElementById('ozet-mcp-prompt');
            const claudeActions = document.getElementById('ozet-mcp-claude-actions');
            const claudeMsg = document.getElementById('ozet-mcp-claude-msg');

            if (status === 'started' || status === 'waiting') {
                _ozetState.mcpActive = true;
                if (idle) idle.classList.add('hidden');
                if (live) live.classList.remove('hidden');
                _setMcpStatusBadge('waiting');

                if (antEl && ev.antigravity_http_config) antEl.value = String(ev.antigravity_http_config);
                if (claudeEl && ev.claude_desktop_stdio_config) claudeEl.value = String(ev.claude_desktop_stdio_config);
                if (promptEl && ev.suggested_prompt) promptEl.value = String(ev.suggested_prompt);

                if (claudeActions) {
                    if (ev.claude_config_available || ev.claude_config_detected || ev.claude_config_path) {
                        claudeActions.classList.remove('hidden');
                    } else {
                        claudeActions.classList.add('hidden');
                    }
                }
                if (claudeMsg) claudeMsg.textContent = '';

                _startMcpCountdown(ev.expires_at, ev.ttl_seconds);
                _setOzetBoxMsg('ozet-mcp-result-msg', '', 'info');
                return;
            }

            const eventMsg = ev.message || ev.detail || '';

            if (status === 'connected' || status === 'active') {
                _setMcpStatusBadge('connected');
                if (eventMsg) _setOzetBoxMsg('ozet-mcp-result-msg', eventMsg, 'info');
                return;
            }

            if (status === 'completed' || status === 'submitted') {
                _stopMcpCountdown();
                _ozetState.mcpActive = false;
                _setMcpStatusBadge('completed');
                _setOzetBoxMsg(
                    'ozet-mcp-result-msg',
                    eventMsg || 'Akademik özet teslim alındı, projeye kaydedildi ve MCP sunucusu otomatik kapatıldı.',
                    'success'
                );
                return;
            }

            if (status === 'expired' || status === 'timeout') {
                _stopMcpCountdown();
                _ozetState.mcpActive = false;
                _setMcpStatusBadge('expired');
                _setOzetBoxMsg('ozet-mcp-result-msg', eventMsg || 'MCP oturum süresi doldu ve sunucu kapatıldı.', 'error');
                return;
            }

            if (status === 'stopped' || status === 'cancelled') {
                _stopMcpCountdown();
                _ozetState.mcpActive = false;
                _setMcpStatusBadge('stopped');
                if (idle) idle.classList.remove('hidden');
                if (live) live.classList.add('hidden');
                if (eventMsg) _setOzetBoxMsg('ozet-mcp-result-msg', eventMsg, 'info');
                return;
            }

            if (status === 'claude_config') {
                if (claudeMsg) {
                    claudeMsg.textContent = String(eventMsg);
                    claudeMsg.className = (ev.ok === false) ? 'text-[11px] text-[#ff5451]' : 'text-[11px] text-[#4fdbc8]';
                }
                return;
            }

            if (status === 'error') {
                _setOzetBoxMsg('ozet-mcp-result-msg', eventMsg || ev.error || 'MCP oturum hatası.', 'error');
            }
        }
        window.handleMcpSessionEvent = handleMcpSessionEvent;

        function copyTextToClipboard(text, btnEl) {
            const str = String(text || '');
            const flashCopied = function () {
                if (!btnEl) return;
                const orig = btnEl.dataset.origLabel || btnEl.textContent;
                btnEl.dataset.origLabel = orig;
                btnEl.textContent = 'Kopyalandı ✓';
                setTimeout(function () {
                    btnEl.textContent = orig;
                }, 1500);
            };

            if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
                navigator.clipboard.writeText(str).then(flashCopied).catch(function () {
                    _fallbackCopyText(str);
                    flashCopied();
                });
            } else {
                _fallbackCopyText(str);
                flashCopied();
            }
        }
        window.copyTextToClipboard = copyTextToClipboard;

        function _fallbackCopyText(str) {
            try {
                const ta = document.createElement('textarea');
                ta.value = str;
                ta.style.position = 'fixed';
                ta.style.opacity = '0';
                document.body.appendChild(ta);
                ta.select();
                document.execCommand('copy');
                document.body.removeChild(ta);
            } catch (_) {}
        }

        function copyOzetField(fieldId, btnEl) {
            const el = document.getElementById(fieldId);
            if (!el) return;
            copyTextToClipboard(el.value || el.textContent || '', btnEl);
        }
        window.copyOzetField = copyOzetField;
