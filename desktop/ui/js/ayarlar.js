
        // Security Settings
        function saveSecuritySettings() {
            const pwd = document.getElementById('settings-master-pwd').value;
            const enc = document.getElementById('settings-enc').checked;
            if (window.pyBackend && window.pyBackend.save_security_settings) {
                window.pyBackend.save_security_settings(pwd, enc);
                showModernAlert('Başarılı', 'Güvenlik ayarları başarıyla kaydedildi.', 'info');
            }
        }
        window.saveSecuritySettings = saveSecuritySettings;

        const GPU_DEGERLER = ['auto', 'acik', 'kapali'];
        let gpuMevcutDeger = 'auto';
        let gpuIzleyiciKuruldu = false;

        function gpuGecerliMi(deger) {
            return GPU_DEGERLER.indexOf(deger) >= 0;
        }

        function gpuRadioSec(deger) {
            const hedef = gpuGecerliMi(deger) ? deger : 'auto';
            const radio = document.querySelector('input[name="gpu_hizlandirma"][value="' + hedef + '"]');
            if (radio) radio.checked = true;
            return hedef;
        }

        function gpuSeciliDeger() {
            const secili = document.querySelector('input[name="gpu_hizlandirma"]:checked');
            return (secili && gpuGecerliMi(secili.value)) ? secili.value : 'auto';
        }

        function gpuHizlandirmaCagir(deger, geriCagri, hataGoster) {
            const backend = window.pyBackend;
            if (!backend || typeof backend.gpu_hizlandirma !== 'function') return false;
            try {
                backend.gpu_hizlandirma(deger, function (sonuc) {
                    const metin = typeof sonuc === 'string' ? sonuc : '';
                    if (metin.startsWith('HATA')) {
                        if (hataGoster) hataGoster(metin.replace(/^HATA:\s*/, '') || 'GPU ayarı yazılamadı.');
                        return;
                    }
                    if (geriCagri) geriCagri(gpuGecerliMi(metin) ? metin : 'auto');
                });
                return true;
            } catch (hata) {
                return false;
            }
        }

        function gpuAyarYukle() {
            return gpuHizlandirmaCagir('', function (deger) {
                gpuMevcutDeger = deger;
                gpuRadioSec(deger);
            });
        }

        function gpuAyarKaydet(geriCagri, hataGoster) {
            const istek = gpuSeciliDeger();
            return gpuHizlandirmaCagir(istek, function (deger) {
                gpuMevcutDeger = deger;
                gpuRadioSec(deger);
                if (geriCagri) geriCagri(deger);
            }, hataGoster);
        }

        function ayarlarKaydet() {
            const cagrildu = gpuAyarKaydet(
                function () {
                    // Native uyarı penceresi yerine kuyruklu modal
                    showModernAlert('GPU Ayarı', 'GPU ayarı kaydedildi. Değişiklik uygulama yeniden başlatıldığında geçerli olur.', 'info');
                },
                function (hata) {
                    showModernAlert('GPU Ayarı', 'GPU ayarı kaydedilemedi. ' + hata, 'critical');
                }
            );
            if (!cagrildu) {
                showModernAlert('GPU Ayarı', 'GPU ayarı kaydedilemedi. Backend bağlantısı kurulamadı.', 'critical');
            }
        }
        window.ayarlarKaydet = ayarlarKaydet;

        function gpuIzleyiciKur() {
            if (gpuIzleyiciKuruldu || typeof MutationObserver === 'undefined') return;
            const panel = document.getElementById('view-ayarlar');
            if (!panel) return;
            gpuIzleyiciKuruldu = true;
            new MutationObserver(function () {
                if (!panel.classList.contains('hidden')) {
                    gpuAyarYukle();
                    loadCurrentVersion();
                    loadAiSettings();
                }
            }).observe(panel, { attributes: true, attributeFilter: ['class'] });
        }

        (function gpuBaslat() {
            let deneme = 0;
            const zamanlayici = setInterval(function () {
                deneme += 1;
                gpuIzleyiciKur();
                const gpuOk = gpuAyarYukle();
                loadCurrentVersion();
                if ((gpuOk && window.pyBackend && window.pyBackend.get_current_version_html) || deneme >= 120) {
                    clearInterval(zamanlayici);
                }
            }, 250);
        })();

        // ── Güncelleme Modülü ──────────────────────────────────────────────────────
        let selectedZipPath = null;

        function loadCurrentVersion() {
            const el = document.getElementById('current-version');
            if (!el) return;
            if (window.pyBackend && typeof window.pyBackend.get_current_version_html === 'function') {
                try {
                    const handleVersion = function (v) {
                        if (v && typeof v === 'string' && v.trim().length > 0) {
                            const ver = v.trim();
                            el.textContent = (ver.startsWith('V') || ver.startsWith('v')) ? ver : ('V' + ver);
                        }
                    };
                    const res = window.pyBackend.get_current_version_html(handleVersion);
                    if (res && typeof res.then === 'function') {
                        res.then(handleVersion);
                    } else if (typeof res === 'string' && res.trim().length > 0) {
                        handleVersion(res);
                    }
                } catch (e) {
                    console.warn("get_current_version_html hatası:", e);
                }
            }
        }
        window.loadCurrentVersion = loadCurrentVersion;

        function applySelectedZip(path) {
            if (path && typeof path === 'string' && path.trim().length > 0) {
                selectedZipPath = path.trim();
                const dosyaAdi = selectedZipPath.split(/[/\\]/).pop();
                const lbl = document.getElementById('lbl-selected-zip');
                if (lbl) lbl.textContent = dosyaAdi;
            }
        }
        window.applySelectedZip = applySelectedZip;
        window.onZipPathSelected = applySelectedZip;

        function selectUpdateZip() {
            if (window.pyBackend && typeof window.pyBackend.select_update_zip_html === 'function') {
                try {
                    const res = window.pyBackend.select_update_zip_html(applySelectedZip);
                    if (res && typeof res.then === 'function') {
                        res.then(applySelectedZip);
                    } else if (typeof res === 'string' && res.trim().length > 0) {
                        applySelectedZip(res);
                    }
                    return;
                } catch (e) {
                    console.warn("select_update_zip_html çağrısı başarısız, fallback input kullanılıyor:", e);
                }
            }
            const fileInput = document.getElementById('file-input-zip');
            if (fileInput) fileInput.click();
        }
        window.selectUpdateZip = selectUpdateZip;

        function onZipSelected(input) {
            if (input.files && input.files[0]) {
                const file = input.files[0];
                const lbl = document.getElementById('lbl-selected-zip');
                if (lbl) lbl.textContent = file.name;
                selectedZipPath = file.path || file.name;
            } else {
                const lbl = document.getElementById('lbl-selected-zip');
                if (lbl) lbl.textContent = 'Hiçbir dosya seçilmedi';
                selectedZipPath = null;
            }
        }
        window.onZipSelected = onZipSelected;

        function showUpdateStatus(msg, percent) {
            const area = document.getElementById('update-status-area');
            const text = document.getElementById('update-status-text');
            const bar = document.getElementById('update-progress-bar');
            if (area) area.classList.remove('hidden');
            if (text) text.textContent = 'Durum: ' + msg;
            if (bar) bar.style.width = percent + '%';
        }
        window.showUpdateStatus = showUpdateStatus;

        function hideUpdateStatus() {
            const area = document.getElementById('update-status-area');
            if (area) area.classList.add('hidden');
        }
        window.hideUpdateStatus = hideUpdateStatus;

        function setUpdateButtonsEnabled(enabled) {
            const btnManual = document.getElementById('btn-manual-update');
            const btnAuto = document.getElementById('btn-auto-update');
            const btnSelect = document.getElementById('btn-select-zip');
            if (btnManual) btnManual.disabled = !enabled;
            if (btnAuto) btnAuto.disabled = !enabled;
            if (btnSelect) btnSelect.disabled = !enabled;
        }
        window.setUpdateButtonsEnabled = setUpdateButtonsEnabled;

        function startManualUpdate() {
            if (!selectedZipPath) {
                showModernAlert('Uyarı', 'Lütfen önce bir güncelleme paketi (.zip veya .tar.gz) seçin.', 'warning');
                return;
            }
            const pwdInput = document.getElementById('update-password');
            const pwd = pwdInput ? pwdInput.value.trim() : '';
            if (!pwd) {
                showModernAlert('Uyarı', 'Lütfen güncelleme şifresini girin.', 'warning');
                return;
            }
            setUpdateButtonsEnabled(false);
            showUpdateStatus('Güncelleme paketi okunuyor...', 10);
            
            if (window.pyBackend && typeof window.pyBackend.start_manual_update_html === 'function') {
                window.pyBackend.start_manual_update_html(selectedZipPath, pwd);
            } else {
                showUpdateStatus('Hata: Backend bağlı değil', 0);
                setUpdateButtonsEnabled(true);
            }
        }
        window.startManualUpdate = startManualUpdate;

        function startAutoUpdate() {
            const linkInput = document.getElementById('update-drive-link');
            const pwdInput = document.getElementById('update-password');
            const link = linkInput ? linkInput.value.trim() : '';
            const pwd = pwdInput ? pwdInput.value.trim() : '';
            if (!link) {
                showModernAlert('Uyarı', 'Lütfen Google Drive linkini girin.', 'warning');
                return;
            }
            if (!pwd) {
                showModernAlert('Uyarı', 'Lütfen güncelleme şifresini girin.', 'warning');
                return;
            }
            setUpdateButtonsEnabled(false);
            showUpdateStatus('Paket indiriliyor...', 5);
            
            if (window.pyBackend && typeof window.pyBackend.start_auto_update_html === 'function') {
                window.pyBackend.start_auto_update_html(link, pwd);
            } else {
                showUpdateStatus('Hata: Backend bağlı değil', 0);
                setUpdateButtonsEnabled(true);
            }
        }
        window.startAutoUpdate = startAutoUpdate;

        function onUpdateProgress(arg1, arg2) {
            let message = '';
            let percent = 0;
            if (typeof arg1 === 'number') {
                percent = arg1;
                message = String(arg2 !== undefined && arg2 !== null ? arg2 : '');
            } else if (typeof arg2 === 'number') {
                message = String(arg1 !== undefined && arg1 !== null ? arg1 : '');
                percent = arg2;
            } else {
                message = String(arg1 !== undefined && arg1 !== null ? arg1 : '');
                percent = parseInt(arg2, 10) || 0;
            }
            showUpdateStatus(message, percent);
        }
        window.onUpdateProgress = onUpdateProgress;

        function onUpdateComplete(arg1, arg2, arg3, arg4) {
            setUpdateButtonsEnabled(true);

            let success = false;
            let message = '';
            let requiresRestart = true;
            let changes = {};

            if (typeof arg1 === 'boolean') {
                success = arg1;
                message = typeof arg2 === 'string' ? arg2 : (arg2 ? JSON.stringify(arg2) : '');
                if (typeof arg3 === 'boolean') {
                    requiresRestart = arg3;
                    changes = arg4 || {};
                } else if (typeof arg3 === 'object' && arg3 !== null) {
                    changes = arg3;
                }
            } else if (typeof arg2 === 'boolean') {
                message = typeof arg1 === 'string' ? arg1 : (arg1 ? JSON.stringify(arg1) : '');
                success = arg2;
                if (typeof arg3 === 'boolean') {
                    requiresRestart = arg3;
                    changes = arg4 || {};
                }
            } else {
                success = Boolean(arg1);
                message = String(arg2 !== undefined && arg2 !== null ? arg2 : '');
            }

            if (success) {
                if (requiresRestart) {
                    showUpdateStatus('Güncelleme başarıyla tamamlandı! 20 sn içinde yeniden başlatılacak.', 100);
                    showRestartDialog();
                } else {
                    showUpdateStatus('Güncelleme başarıyla tamamlandı (yeniden başlatma gerekmez).', 100);
                    showModernAlert('Güncelleme Tamamlandı', message || 'Güncelleme başarıyla uygulandı.', 'info');
                }
            } else {
                const errText = message || 'Bilinmeyen bir hata oluştu.';
                showUpdateStatus('Hata: ' + errText, 0);
                showModernAlert('Güncelleme Hatası', errText, 'critical');
            }
        }
        window.onUpdateComplete = onUpdateComplete;

        function showRestartDialog() {
            if (window._restartTimer) {
                clearInterval(window._restartTimer);
                window._restartTimer = null;
            }
            const eskiModal = document.getElementById('restart-modal');
            if (eskiModal) eskiModal.remove();

            let remaining = 20;
            const modal = document.createElement('div');
            modal.id = 'restart-modal';
            modal.className = 'fixed inset-0 z-[100] flex items-center justify-center bg-black/75';
            modal.innerHTML = `
                <div class="glass-panel-2 rounded-lg neon-border border border-[#1e2d4a] p-6 w-full max-w-sm shadow-[0_0_30px_rgba(79,219,200,0.15)] text-center">
                    <span class="material-symbols-outlined text-[#4fdbc8] text-[48px] mb-3">check_circle</span>
                    <h2 class="text-lg font-bold text-[#e2e8f8] mb-2">Güncelleme Tamamlandı!</h2>
                    <p class="text-sm text-[#6b7394] mb-4">Uygulama yeniden başlatılacak.</p>
                    <div class="text-sm text-[#4fdbc8] font-bold mb-2" id="restart-countdown">Kalan süre: 20 sn</div>
                    <div class="w-full bg-[#1e2d4a] rounded-full h-2 mb-4 overflow-hidden">
                        <div id="restart-progress" class="h-full bg-[#4fdbc8] rounded-full transition-all duration-1000" style="width: 100%"></div>
                    </div>
                    <button onclick="restartNow()" class="w-full py-2.5 bg-[#4fdbc8] text-[#0a2a26] hover:bg-[#3bc2af] transition-all rounded text-sm font-bold cursor-pointer">
                        Tamam (Hemen Yeniden Başlat)
                    </button>
                </div>
            `;
            document.body.appendChild(modal);
            
            const timer = setInterval(() => {
                remaining--;
                const el = document.getElementById('restart-countdown');
                const bar = document.getElementById('restart-progress');
                if (el) el.textContent = 'Kalan süre: ' + remaining + ' sn';
                if (bar) bar.style.width = (remaining / 20 * 100) + '%';
                if (remaining <= 0) {
                    clearInterval(timer);
                    window._restartTimer = null;
                    restartNow();
                }
            }, 1000);
            
            window._restartTimer = timer;
        }
        window.showRestartDialog = showRestartDialog;

        function restartNow() {
            if (window._restartTimer) {
                clearInterval(window._restartTimer);
                window._restartTimer = null;
            }
            const modal = document.getElementById('restart-modal');
            if (modal) modal.remove();

            if (window.pyBackend && typeof window.pyBackend.restart_app_html === 'function') {
                try {
                    window.pyBackend.restart_app_html();
                } catch (e) {
                    console.error("restart_app_html hatası:", e);
                    window.location.reload();
                }
            } else {
                window.location.reload();
            }
        }
        window.restartNow = restartNow;

        // ── Darwin AI — Harici Model & API Anahtarı Ayarları ───────────────────────
        const AI_PROVIDER_DEFAULTS = {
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
                label: 'Özel (OpenAI-Uyumlu)',
                default_model: 'llama3.2',
                models: ['llama3.2', 'qwen2.5:7b', 'mistral'],
                base_url: 'http://localhost:11434/v1/chat/completions'
            }
        };
        window.AI_PROVIDER_DEFAULTS = AI_PROVIDER_DEFAULTS;
        window._aiSettingsState = window._aiSettingsState || {
            provider: 'anthropic',
            model: 'claude-sonnet-4-20250514',
            base_url: '',
            has_key: false,
            has_api_key: false,
            masked_key: '',
            vault_backend: '',
            darwin_enabled: false,
            darwin_online: false,
            preferred_chat_backend: 'api',
            effective_chat_backend: 'api',
            show_chat_backend_selector: false
        };

        function _updateDarwinToggleUI() {
            // Yerel Darwin kaldırıldı; güvenli no-op.
            const darwinEl = document.getElementById('ai-darwin-enabled');
            if (darwinEl) {
                darwinEl.checked = false;
            }
        }
        window._updateDarwinToggleUI = _updateDarwinToggleUI;

        function toggleDarwinEnabled() {
            window._aiSettingsState.darwin_enabled = false;
            window._aiSettingsState.darwin_online = false;
            window._aiSettingsState.show_chat_backend_selector = false;
            return false;
        }
        window.toggleDarwinEnabled = toggleDarwinEnabled;

        function _setAiStatusMsg(msg, kind) {
            const el = document.getElementById('ai-status-msg');
            if (!el) return;
            if (!msg) {
                el.classList.add('hidden');
                el.textContent = '';
                return;
            }
            el.classList.remove('hidden');
            el.textContent = String(msg);
            if (kind === 'success') {
                el.className = 'p-2.5 rounded text-xs border border-[#4fdbc8]/40 bg-[rgba(79,219,200,0.10)] text-[#4fdbc8]';
            } else if (kind === 'error') {
                el.className = 'p-2.5 rounded text-xs border border-[#ff5451]/40 bg-[rgba(255,84,81,0.10)] text-[#ff5451]';
            } else {
                el.className = 'p-2.5 rounded text-xs border border-[#facc15]/40 bg-[rgba(250,204,21,0.10)] text-[#facc15]';
            }
        }

        function _populateAiDatalist(datalistId, models) {
            const dl = document.getElementById(datalistId);
            if (!dl) return;
            dl.innerHTML = '';
            (Array.isArray(models) ? models : []).forEach(function (m) {
                const opt = document.createElement('option');
                opt.value = m;
                dl.appendChild(opt);
            });
        }
        window._populateAiDatalist = _populateAiDatalist;

        function _populateAiModelSelect(selectId, models, selectedValue, customInputId) {
            const sel = document.getElementById(selectId);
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

            const customEl = customInputId ? document.getElementById(customInputId) : null;
            if (val && list.indexOf(val) >= 0) {
                sel.value = val;
                if (customEl) {
                    customEl.classList.add('hidden');
                }
            } else if (val) {
                if (customEl) {
                    sel.value = '__custom__';
                    customEl.value = val;
                    customEl.classList.remove('hidden');
                } else {
                    const extraOpt = document.createElement('option');
                    extraOpt.value = val;
                    extraOpt.textContent = val;
                    sel.insertBefore(extraOpt, customOpt);
                    sel.value = val;
                }
            } else if (list.length > 0) {
                sel.value = list[0];
                if (customEl) {
                    customEl.classList.add('hidden');
                }
            } else {
                sel.value = '__custom__';
                if (customEl) {
                    customEl.classList.remove('hidden');
                }
            }
        }
        window._populateAiModelSelect = _populateAiModelSelect;

        function onAiModelSelectChange() {
            const sel = document.getElementById('ai-model');
            const customEl = document.getElementById('ai-model-custom');
            if (!sel || !customEl) return;
            if (sel.value === '__custom__') {
                customEl.classList.remove('hidden');
            } else {
                customEl.classList.add('hidden');
            }
        }
        window.onAiModelSelectChange = onAiModelSelectChange;

        function _getSelectedAiModel(provider) {
            const prov = provider || ((document.getElementById('ai-provider') || {}).value) || 'anthropic';
            const cfg = AI_PROVIDER_DEFAULTS[prov] || AI_PROVIDER_DEFAULTS.anthropic;
            const modelEl = document.getElementById('ai-model');
            const customEl = document.getElementById('ai-model-custom');
            if (!modelEl) return cfg.default_model;
            if (modelEl.value === '__custom__') {
                const customVal = customEl ? customEl.value.trim() : '';
                return customVal || cfg.default_model;
            }
            const val = (modelEl.value || '').trim();
            return val || cfg.default_model;
        }
        window._getSelectedAiModel = _getSelectedAiModel;

        function onAiProviderChange(preserveModel) {
            const provEl = document.getElementById('ai-provider');
            const modelEl = document.getElementById('ai-model');
            const baseWrap = document.getElementById('ai-baseurl-wrap');
            const baseEl = document.getElementById('ai-baseurl');
            if (!provEl) return;
            const prov = provEl.value || 'anthropic';
            const cfg = AI_PROVIDER_DEFAULTS[prov] || AI_PROVIDER_DEFAULTS.anthropic;

            let desiredModel = cfg.default_model;
            if (preserveModel && modelEl) {
                const current = _getSelectedAiModel(prov);
                if (current) desiredModel = current;
            }
            _populateAiModelSelect('ai-model', cfg.models, desiredModel, 'ai-model-custom');
            onAiModelSelectChange();

            if (baseWrap) {
                if (prov === 'custom') {
                    baseWrap.classList.remove('hidden');
                    if (baseEl && !baseEl.value.trim()) {
                        baseEl.value = cfg.base_url;
                    }
                } else {
                    baseWrap.classList.add('hidden');
                }
            }
        }
        window.onAiProviderChange = onAiProviderChange;

        function loadAiSettings() {
            onAiProviderChange(true);
            if (window.pyBackend && typeof window.pyBackend.get_ai_settings === 'function') {
                try {
                    window.pyBackend.get_ai_settings();
                } catch (e) {
                    console.warn('get_ai_settings hatası:', e);
                }
            }
        }
        window.loadAiSettings = loadAiSettings;

        function saveAiSettings() {
            const provEl = document.getElementById('ai-provider');
            const baseEl = document.getElementById('ai-baseurl');
            const keyEl = document.getElementById('ai-api-key');

            const provider = provEl ? provEl.value : 'anthropic';
            const model = _getSelectedAiModel(provider);
            const base_url = (provider === 'custom' && baseEl) ? baseEl.value.trim() : '';
            const api_key = keyEl ? keyEl.value.trim() : '';

            if (!window.pyBackend || typeof window.pyBackend.save_ai_settings !== 'function') {
                _setAiStatusMsg('Backend bağlantısı hazır değil.', 'error');
                return;
            }
            _setAiStatusMsg('Ayarlar güvenli kasaya kaydediliyor...', 'info');
            try {
                window.pyBackend.save_ai_settings(JSON.stringify({
                    provider: provider,
                    model: model,
                    base_url: base_url,
                    api_key: api_key,
                    darwin_enabled: false
                }));
                if (keyEl) keyEl.value = '';
            } catch (e) {
                _setAiStatusMsg('Kaydetme sırasında hata oluştu: ' + String(e), 'error');
            }
        }
        window.saveAiSettings = saveAiSettings;

        function testAiConnection() {
            const provEl = document.getElementById('ai-provider');
            const baseEl = document.getElementById('ai-baseurl');
            const keyEl = document.getElementById('ai-api-key');
            const btn = document.getElementById('btn-ai-test');

            const provider = provEl ? provEl.value : 'anthropic';
            const model = _getSelectedAiModel(provider);
            const base_url = (provider === 'custom' && baseEl) ? baseEl.value.trim() : '';
            const api_key = keyEl ? keyEl.value.trim() : '';

            if (!window.pyBackend || typeof window.pyBackend.test_ai_connection !== 'function') {
                _setAiStatusMsg('Backend bağlantısı hazır değil.', 'error');
                return;
            }
            if (btn) btn.disabled = true;
            _setAiStatusMsg('Bağlantı test ediliyor, lütfen bekleyin...', 'info');
            try {
                window.pyBackend.test_ai_connection(JSON.stringify({
                    provider: provider,
                    model: model,
                    base_url: base_url,
                    api_key: api_key
                }));
            } catch (e) {
                if (btn) btn.disabled = false;
                _setAiStatusMsg('Test başlatılamadı: ' + String(e), 'error');
            }
        }
        window.testAiConnection = testAiConnection;

        function deleteAiKey() {
            const provEl = document.getElementById('ai-provider');
            const provider = provEl ? provEl.value : 'anthropic';
            if (!window.pyBackend || typeof window.pyBackend.delete_ai_key !== 'function') {
                _setAiStatusMsg('Backend bağlantısı hazır değil.', 'error');
                return;
            }
            _setAiStatusMsg('Kayıtlı API anahtarı siliniyor...', 'info');
            try {
                window.pyBackend.delete_ai_key(provider);
            } catch (e) {
                _setAiStatusMsg('Silme sırasında hata oluştu: ' + String(e), 'error');
            }
        }
        window.deleteAiKey = deleteAiKey;

        function _applyAiUsage(usage) {
            if (!usage || typeof usage !== 'object') return;
            window._aiUsageBudget = Number(usage.budget_tokens || 0);
            const b = document.getElementById('ai-usage-budget');
            if (b && document.activeElement !== b) b.value = usage.budget_tokens ? String(usage.budget_tokens) : '';
            if (typeof window.renderChatUsage === 'function') window.renderChatUsage(usage);
        }
        function _sendAiUsageBudget(reset) {
            if (!window.pyBackend || typeof window.pyBackend.set_ai_usage_budget !== 'function') return;
            const b = document.getElementById('ai-usage-budget');
            const typed = b ? parseInt(b.value, 10) : NaN;
            const budget = reset ? (window._aiUsageBudget || (isNaN(typed) ? 0 : typed)) : (isNaN(typed) ? 0 : Math.max(0, typed));
            try { window.pyBackend.set_ai_usage_budget(JSON.stringify({ budget_tokens: budget, reset: Boolean(reset) })); } catch (e) { console.warn('set_ai_usage_budget hatası:', e); }
        }
        function saveAiUsageBudget() { _sendAiUsageBudget(false); }
        function resetAiUsage() { _sendAiUsageBudget(true); }
        window.saveAiUsageBudget = saveAiUsageBudget;
        window.resetAiUsage = resetAiUsage;

        function handleAiSettingsUpdated(payload) {
            let data = payload;
            if (typeof payload === 'string') {
                try { data = JSON.parse(payload); } catch (e) { return; }
            }
            if (!data || typeof data !== 'object') return;
            if (data.usage) _applyAiUsage(data.usage);

            const provider = data.provider || 'anthropic';
            const cfg = AI_PROVIDER_DEFAULTS[provider] || AI_PROVIDER_DEFAULTS.anthropic;
            const model = data.model || cfg.default_model;
            const baseUrl = data.base_url || '';
            const hasKey = Boolean(data.has_key);
            const hasApiKey = (typeof data.has_api_key === 'boolean') ? data.has_api_key : hasKey;
            const maskedKey = data.masked_key || '';
            const vaultBackend = data.vault_backend || data.storage_backend || 'OS Keyring / Şifreli Dosya';
            const darwinEnabled = false;
            const darwinOnline = false;
            const effectiveBackend = 'api';
            const preferredBackend = 'api';
            const showSelector = false;

            window._aiSettingsState = {
                provider: provider,
                model: model,
                base_url: baseUrl,
                has_key: hasKey,
                has_api_key: hasApiKey,
                masked_key: maskedKey,
                vault_backend: vaultBackend,
                darwin_enabled: darwinEnabled,
                darwin_online: darwinOnline,
                effective_chat_backend: effectiveBackend,
                preferred_chat_backend: preferredBackend,
                show_chat_backend_selector: showSelector
            };

            _updateDarwinToggleUI(window._aiSettingsState);

            const provEl = document.getElementById('ai-provider');
            const modelEl = document.getElementById('ai-model');
            const baseEl = document.getElementById('ai-baseurl');
            const maskedEl = document.getElementById('ai-key-masked-text');
            const vaultEl = document.getElementById('ai-vault-backend-info');

            if (provEl) provEl.value = provider;
            onAiProviderChange(true);
            _populateAiModelSelect('ai-model', cfg.models, model, 'ai-model-custom');
            onAiModelSelectChange();
            if (baseEl && baseUrl) baseEl.value = baseUrl;

            if (maskedEl) {
                if (hasKey) {
                    maskedEl.textContent = maskedKey ? ('✓ ' + maskedKey) : '✓ Kayıtlı Anahtar Hazır';
                    maskedEl.className = 'font-mono text-[#4fdbc8] font-bold';
                } else {
                    maskedEl.textContent = 'Anahtar kayıtlı değil';
                    maskedEl.className = 'font-mono text-[#6b7394]';
                }
            }
            if (vaultEl) {
                vaultEl.textContent = 'Kasa: ' + vaultBackend;
            }

            if (data.message) {
                _setAiStatusMsg(data.message, data.ok === false ? 'error' : 'success');
            }

            if (typeof window.updateDarwinStatusIndicator === 'function') {
                window.updateDarwinStatusIndicator();
            }
            if (typeof window.syncChatBackendSelector === 'function') {
                window.syncChatBackendSelector(window._aiSettingsState);
            }
            if (typeof window.syncOzetSavedKeyBanner === 'function') {
                window.syncOzetSavedKeyBanner();
            }
        }
        window.handleAiSettingsUpdated = handleAiSettingsUpdated;

        function handleAiTestResult(payload) {
            const btn = document.getElementById('btn-ai-test');
            if (btn) btn.disabled = false;

            let data = payload;
            if (typeof payload === 'string') {
                try { data = JSON.parse(payload); } catch (e) {
                    _setAiStatusMsg(String(payload), 'info');
                    return;
                }
            }
            if (!data || typeof data !== 'object') return;
            const ok = Boolean(data.ok || data.success);
            const msg = data.message || (ok ? 'Bağlantı başarılı! Model yanıt verdi.' : 'Bağlantı başarısız.');
            _setAiStatusMsg(msg, ok ? 'success' : 'error');
        }
        window.handleAiTestResult = handleAiTestResult;

        // İlk yüklemede datalist'i doldur
        try { onAiProviderChange(true); } catch (_) {}

