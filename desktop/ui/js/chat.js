
        // ── Darwin AI Sohbet & Proje İzolasyonlu Onaylı Dosya Yönetimi ─────────────
        const _darwinChatState = {
            activeProjectId: null,
            activeProjectName: 'Genel',
            availableFiles: [],
            approvedFileIds: new Set(),
            pickerOpen: false,
            thinking: false,
            darwinEnabled: false,
            hasApiKey: false,
            showBackendSelector: false,
            effectiveChatBackend: 'api',
            chatBackend: 'api'
        };

        function _hasBackendStateFields(obj) {
            if (!obj || typeof obj !== 'object') return false;
            return (
                typeof obj.darwin_enabled !== 'undefined' ||
                typeof obj.has_api_key !== 'undefined' ||
                typeof obj.show_chat_backend_selector !== 'undefined' ||
                typeof obj.effective_chat_backend !== 'undefined' ||
                typeof obj.chat_backend !== 'undefined' ||
                typeof obj.preferred_chat_backend !== 'undefined'
            );
        }

        function syncChatBackendSelector(info) {
            if (info && typeof info === 'object') {
                if (typeof info.has_api_key === 'boolean') {
                    _darwinChatState.hasApiKey = info.has_api_key;
                } else if (typeof info.has_key === 'boolean') {
                    _darwinChatState.hasApiKey = info.has_key;
                }
            }

            _darwinChatState.darwinEnabled = false;
            _darwinChatState.effectiveChatBackend = 'api';
            _darwinChatState.chatBackend = 'api';
            _darwinChatState.showBackendSelector = false;

            const wrap = document.getElementById('chat-backend-selector-wrap');
            if (wrap) {
                wrap.classList.add('hidden');
            }

            if (window._aiSettingsState && typeof window._aiSettingsState === 'object') {
                window._aiSettingsState.darwin_enabled = false;
                window._aiSettingsState.darwin_online = false;
                if (info && typeof info.has_api_key === 'boolean') {
                    window._aiSettingsState.has_api_key = info.has_api_key;
                }
                window._aiSettingsState.effective_chat_backend = 'api';
                window._aiSettingsState.preferred_chat_backend = 'api';
                window._aiSettingsState.show_chat_backend_selector = false;
            }

            if (typeof window.updateDarwinStatusIndicator === 'function') {
                window.updateDarwinStatusIndicator();
            }
        }
        window.syncChatBackendSelector = syncChatBackendSelector;

        function onChatBackendChange() {
            _darwinChatState.chatBackend = 'api';
            _darwinChatState.effectiveChatBackend = 'api';
            const wrap = document.getElementById('chat-backend-selector-wrap');
            if (wrap) {
                wrap.classList.add('hidden');
            }
            if (window._aiSettingsState && typeof window._aiSettingsState === 'object') {
                window._aiSettingsState.preferred_chat_backend = 'api';
                window._aiSettingsState.effective_chat_backend = 'api';
            }
            if (typeof window.updateDarwinStatusIndicator === 'function') {
                window.updateDarwinStatusIndicator();
            }
        }
        window.onChatBackendChange = onChatBackendChange;

        function _getChatActiveFiles() {
            if (Array.isArray(_darwinChatState.availableFiles) && _darwinChatState.availableFiles.length > 0) {
                return _darwinChatState.availableFiles;
            }
            const data = window.currentProjectData;
            if (!data || !data.active_pid || !Array.isArray(data.project_files)) {
                return [];
            }
            return data.project_files.filter(function (f) {
                return f && f.type !== 'folder' && f.id;
            }).map(function (f) {
                return { id: String(f.id), name: String(f.name || f.id), type: f.type || 'file' };
            });
        }

        function _setChatThinking(active, text) {
            _darwinChatState.thinking = Boolean(active);
            const bar = document.getElementById('chat-thinking-bar');
            const txt = document.getElementById('chat-thinking-text');
            const sendBtn = document.getElementById('btn-chat-send');
            if (bar) {
                if (active) bar.classList.remove('hidden');
                else bar.classList.add('hidden');
            }
            if (txt && text) {
                txt.textContent = String(text);
            } else if (txt && active) {
                txt.textContent = 'Darwin düşünüyor...';
            }
            if (sendBtn) {
                sendBtn.disabled = Boolean(active);
            }
        }

        function renderChatApprovedChips() {
            const container = document.getElementById('chat-approved-chips');
            if (!container) return;
            container.innerHTML = '';

            const files = _getChatActiveFiles();
            const fileMap = {};
            files.forEach(function (f) { fileMap[String(f.id)] = f; });

            const validIds = [];
            _darwinChatState.approvedFileIds.forEach(function (fid) {
                if (fileMap[fid]) validIds.push(fid);
            });
            _darwinChatState.approvedFileIds = new Set(validIds);

            if (validIds.length === 0) {
                const span = document.createElement('span');
                span.className = 'text-[11px] text-[#6b7394] flex items-center gap-1';
                span.textContent = '📎 Onaylı Dosyalar: Yok';
                container.appendChild(span);
                return;
            }

            validIds.forEach(function (fid) {
                const f = fileMap[fid];
                const chip = document.createElement('span');
                chip.className = 'inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] bg-[rgba(79,219,200,0.12)] border border-[#4fdbc8]/35 text-[#4fdbc8] max-w-[160px]';

                const nameSpan = document.createElement('span');
                nameSpan.className = 'truncate';
                nameSpan.textContent = f.name;
                nameSpan.title = f.name;

                const rmBtn = document.createElement('button');
                rmBtn.type = 'button';
                rmBtn.className = 'text-[#4fdbc8] hover:text-[#ff5451] font-bold leading-none ml-0.5 cursor-pointer bg-transparent border-none p-0';
                rmBtn.textContent = '✕';
                rmBtn.title = 'Onayı Kaldır';
                rmBtn.addEventListener('click', function () {
                    removeApprovedChatFile(fid);
                });

                chip.appendChild(nameSpan);
                chip.appendChild(rmBtn);
                container.appendChild(chip);
            });
        }
        window.renderChatApprovedChips = renderChatApprovedChips;

        function renderChatFilePickerList() {
            const picker = document.getElementById('chat-file-picker');
            if (!picker) return;
            picker.innerHTML = '';

            const files = _getChatActiveFiles();
            if (files.length === 0) {
                const p = document.createElement('p');
                p.className = 'text-[11px] text-[#6b7394] text-center py-1.5';
                p.textContent = (window.currentProjectData && window.currentProjectData.active_pid)
                    ? 'Aktif projede onaylanabilir dosya yok.'
                    : 'Dosya onaylamak için önce bir proje seçin.';
                picker.appendChild(p);
                return;
            }

            files.forEach(function (f) {
                const fid = String(f.id);
                const label = document.createElement('label');
                label.className = 'flex items-center gap-2 px-2 py-1 rounded hover:bg-[#0c1228] cursor-pointer text-xs text-[#e2e8f8]';

                const cb = document.createElement('input');
                cb.type = 'checkbox';
                cb.className = 'accent-[#4fdbc8] w-3.5 h-3.5 shrink-0';
                cb.checked = _darwinChatState.approvedFileIds.has(fid);
                cb.addEventListener('change', function () {
                    toggleApprovedChatFile(fid, cb.checked);
                });

                const nameSpan = document.createElement('span');
                nameSpan.className = 'truncate flex-1';
                nameSpan.textContent = f.name;
                nameSpan.title = f.name;

                label.appendChild(cb);
                label.appendChild(nameSpan);
                picker.appendChild(label);
            });
        }
        window.renderChatFilePickerList = renderChatFilePickerList;

        function toggleChatFilePicker(forceState) {
            const picker = document.getElementById('chat-file-picker');
            if (!picker) return;
            const nextState = (typeof forceState === 'boolean') ? forceState : !_darwinChatState.pickerOpen;
            _darwinChatState.pickerOpen = nextState;
            if (nextState) {
                renderChatFilePickerList();
                picker.classList.remove('hidden');
            } else {
                picker.classList.add('hidden');
            }
        }
        window.toggleChatFilePicker = toggleChatFilePicker;

        function toggleApprovedChatFile(fileId, checked) {
            const fid = String(fileId);
            if (checked) _darwinChatState.approvedFileIds.add(fid);
            else _darwinChatState.approvedFileIds.delete(fid);
            renderChatApprovedChips();
        }
        window.toggleApprovedChatFile = toggleApprovedChatFile;

        function removeApprovedChatFile(fileId) {
            _darwinChatState.approvedFileIds.delete(String(fileId));
            renderChatApprovedChips();
            if (_darwinChatState.pickerOpen) renderChatFilePickerList();
        }
        window.removeApprovedChatFile = removeApprovedChatFile;

        function syncChatProjectContext(data) {
            if (!data) return;
            const badge = document.getElementById('chat-active-project-badge');
            const selectorWrap = document.getElementById('chat-backend-selector-wrap');
            if (selectorWrap) selectorWrap.classList.add('hidden');
            const pid = data.active_pid || null;
            const pname = (data.active_project && data.active_project.ad)
                ? data.active_project.ad
                : (data.stats && data.stats.active_project_name ? data.stats.active_project_name : 'Genel');

            const projectChanged = pid !== _darwinChatState.activeProjectId;
            _darwinChatState.activeProjectId = pid;
            _darwinChatState.activeProjectName = pname;

            if (badge) {
                badge.textContent = pname;
                badge.title = 'Aktif proje: ' + pname;
            }

            if (Array.isArray(data.project_files)) {
                _darwinChatState.availableFiles = data.project_files.filter(function (f) {
                    return f && f.type !== 'folder' && f.id;
                }).map(function (f) {
                    return { id: String(f.id), name: String(f.name || f.id), type: f.type || 'file' };
                });
            } else if (!pid) {
                _darwinChatState.availableFiles = [];
            }

            if (projectChanged) {
                _darwinChatState.approvedFileIds.clear();
                if (window.pyBackend && typeof window.pyBackend.get_darwin_chat_state === 'function') {
                    try { window.pyBackend.get_darwin_chat_state(); } catch (_) {}
                    if (typeof window.pyBackend.get_ai_usage === 'function') { try { window.pyBackend.get_ai_usage(); } catch (_) {} }
                }
            }

            renderChatApprovedChips();
            if (_darwinChatState.pickerOpen) renderChatFilePickerList();
        }
        window.syncChatProjectContext = syncChatProjectContext;

        function _appendWelcomeBubble(chatHistory) {
            if (!chatHistory) return;
            const div = document.createElement('div');
            div.className = 'bg-[#111a30] p-3 rounded-lg rounded-tl-none border border-[#1e2d4a] text-sm text-[#e2e8f8]';
            div.textContent = 'Merhaba! Ben Darwin AI. Ayarlardan girdiğiniz API anahtarıyla aktif projenizin onaylı dosyaları, notları ve prosedürleri üzerinden size nasıl yardımcı olabilirim?';
            chatHistory.appendChild(div);
        }

        function appendChat(msg, sender, meta) {
            const chatHistory = document.getElementById('chat-history');
            if (!chatHistory) return;
            const div = document.createElement('div');
            const opts = (meta && typeof meta === 'object') ? meta : {};

            if (sender === 'user') {
                div.className = 'bg-[rgba(79,219,200,0.1)] border border-[rgba(79,219,200,0.3)] p-3 rounded-lg rounded-tr-none text-sm text-right ml-8 text-[#e2e8f8] whitespace-pre-wrap break-words';
                div.textContent = String(msg || '');
            } else if (sender === 'error') {
                div.className = 'bg-[rgba(255,84,81,0.1)] border border-[#ff5451]/40 p-3 rounded-lg rounded-tl-none text-xs text-[#ff5451] whitespace-pre-wrap break-words';
                div.textContent = String(msg || 'Bir hata oluştu.');
            } else {
                div.className = 'bg-[#111a30] p-3 rounded-lg rounded-tl-none border border-[#1e2d4a] text-sm text-[#e2e8f8] space-y-2';
                const body = document.createElement('div');
                body.className = 'whitespace-pre-wrap break-words leading-relaxed';
                body.textContent = String(msg || '');
                div.appendChild(body);

                const ragUsed = Boolean(opts.rag_used || opts.used_rag);
                const modelTag = opts.model || '';
                if (ragUsed || modelTag) {
                    const footer = document.createElement('div');
                    footer.className = 'flex items-center gap-1.5 flex-wrap pt-1 border-t border-[#1e2d4a]/70';
                    if (ragUsed) {
                        const badge = document.createElement('span');
                        badge.className = 'inline-flex items-center gap-1 px-1.5 py-0.5 rounded text-[10px] font-semibold bg-[rgba(79,219,200,0.12)] border border-[#4fdbc8]/30 text-[#4fdbc8]';
                        badge.textContent = '🧠 RAG Hafıza';
                        footer.appendChild(badge);
                    }
                    if (modelTag) {
                        const mBadge = document.createElement('span');
                        mBadge.className = 'text-[10px] text-[#6b7394] font-mono';
                        mBadge.textContent = String(modelTag);
                        footer.appendChild(mBadge);
                    }
                    div.appendChild(footer);
                }
            }
            chatHistory.appendChild(div);
            chatHistory.scrollTop = chatHistory.scrollHeight;
        }
        window.appendChat = appendChat;

        function _getDarwinActionBadgeLabel(actionType) {
            const labels = {
                create_lab_note: '📝 Yeni Lab Defteri Notu',
                update_lab_note: '✏️ Lab Defteri Güncelleme',
                create_procedure: '📋 Yeni Prosedür',
                update_procedure: '🔧 Prosedür Güncelleme',
                notebook_create: '📝 Yeni Lab Defteri Notu',
                notebook_update: '✏️ Lab Defteri Güncelleme',
                procedure_create: '📋 Yeni Prosedür',
                procedure_update: '🔧 Prosedür Güncelleme'
            };
            return labels[String(actionType || '')] || ('⚙️ ' + String(actionType || 'Önerilen Değişiklik'));
        }

        function _setDarwinActionButtonsDisabled(card, disabled) {
            if (!card) return;
            const buttons = card.querySelectorAll('[data-role="action-buttons"] button');
            buttons.forEach(function (btn) {
                btn.disabled = Boolean(disabled);
                if (disabled) {
                    btn.classList.add('opacity-50', 'cursor-not-allowed');
                    btn.classList.remove('cursor-pointer');
                } else {
                    btn.classList.remove('opacity-50', 'cursor-not-allowed');
                    btn.classList.add('cursor-pointer');
                }
            });
        }

        function _updateDarwinActionStatus(card, text, variant, hideButtons) {
            if (!card) return;
            if (hideButtons) {
                const btnRow = card.querySelector('[data-role="action-buttons"]');
                if (btnRow) btnRow.classList.add('hidden');
            }
            const statusEl = card.querySelector('[data-role="action-status"]');
            if (!statusEl) return;
            statusEl.textContent = String(text || '');
            statusEl.className = 'text-xs font-medium px-2.5 py-1.5 rounded border whitespace-pre-wrap break-words';
            if (variant === 'approved') {
                statusEl.classList.add('bg-[rgba(79,219,200,0.12)]', 'border-[#4fdbc8]/40', 'text-[#4fdbc8]');
            } else if (variant === 'rejected') {
                statusEl.classList.add('bg-[rgba(255,84,81,0.08)]', 'border-[#6b7394]/40', 'text-[#9aa3c2]');
            } else if (variant === 'error') {
                statusEl.classList.add('bg-[rgba(255,84,81,0.12)]', 'border-[#ff5451]/40', 'text-[#ff5451]');
            } else {
                statusEl.classList.add('bg-[#0c1228]', 'border-[#1e2d4a]', 'text-[#9aa3c2]');
            }
        }

        function appendDarwinActionCard(action) {
            const chatHistory = document.getElementById('chat-history');
            if (!chatHistory || !action || typeof action !== 'object') return;
            const actionId = String(action.id || '');
            if (!actionId) return;

            const cardId = 'darwin-action-card-' + actionId;
            const existing = document.getElementById(cardId);
            if (existing) {
                existing.remove();
            }

            const card = document.createElement('div');
            card.id = cardId;
            card.className = 'bg-[#0f172e] border border-[#4fdbc8]/45 rounded-lg p-3 space-y-2.5 text-sm text-[#e2e8f8] shadow-md';

            // Üst başlık: Eylem rozeti
            const header = document.createElement('div');
            header.className = 'flex items-center justify-between gap-2 flex-wrap border-b border-[#1e2d4a] pb-2';

            const badge = document.createElement('span');
            badge.className = 'inline-flex items-center gap-1 px-2 py-0.5 rounded text-[11px] font-semibold bg-[rgba(79,219,200,0.14)] border border-[#4fdbc8]/35 text-[#4fdbc8]';
            badge.textContent = _getDarwinActionBadgeLabel(action.action);
            header.appendChild(badge);

            const hint = document.createElement('span');
            hint.className = 'text-[10px] uppercase tracking-wider text-[#9aa3c2]';
            hint.textContent = 'Onay Bekliyor';
            header.appendChild(hint);

            card.appendChild(header);

            // Özet ve hedef etiketi
            if (action.summary) {
                const summary = document.createElement('div');
                summary.className = 'text-xs font-semibold text-[#e2e8f8] leading-snug whitespace-pre-wrap break-words';
                summary.textContent = String(action.summary);
                card.appendChild(summary);
            }

            if (action.target_label) {
                const target = document.createElement('div');
                target.className = 'text-[11px] text-[#9aa3c2] whitespace-pre-wrap break-words';
                target.textContent = 'Hedef: ' + String(action.target_label);
                card.appendChild(target);
            }

            // Değişiklik Önizlemesi
            const changes = Array.isArray(action.changes) ? action.changes : [];
            if (changes.length > 0) {
                const diffWrap = document.createElement('div');
                diffWrap.className = 'space-y-2 pt-1';

                changes.forEach(function (ch) {
                    if (!ch || typeof ch !== 'object') return;
                    const item = document.createElement('div');
                    item.className = 'space-y-1 bg-[#0c1228] border border-[#1e2d4a] rounded p-2';

                    const fieldLabel = document.createElement('div');
                    fieldLabel.className = 'text-[10px] font-semibold uppercase tracking-wide text-[#9aa3c2]';
                    fieldLabel.textContent = String(ch.field || 'Alan');
                    item.appendChild(fieldLabel);

                    const oldVal = (ch.old !== null && typeof ch.old !== 'undefined') ? String(ch.old) : '';
                    if (oldVal.trim().length > 0) {
                        const oldBox = document.createElement('div');
                        oldBox.className = 'max-h-36 overflow-y-auto whitespace-pre-wrap break-words text-[11px] px-2 py-1 rounded bg-[rgba(255,84,81,0.1)] border border-[#ff5451]/30 text-[#ff9b99] line-through';
                        oldBox.textContent = 'Eski: ' + oldVal;
                        item.appendChild(oldBox);
                    }

                    const newVal = (ch.new !== null && typeof ch.new !== 'undefined') ? String(ch.new) : '';
                    const newBox = document.createElement('div');
                    newBox.className = 'max-h-36 overflow-y-auto whitespace-pre-wrap break-words text-[11px] px-2 py-1 rounded bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 text-[#aef5ea]';
                    newBox.textContent = 'Yeni: ' + newVal;
                    item.appendChild(newBox);

                    diffWrap.appendChild(item);
                });

                card.appendChild(diffWrap);
            }

            // Aksiyon butonları
            const btnRow = document.createElement('div');
            btnRow.className = 'flex items-center gap-2 pt-1';
            btnRow.setAttribute('data-role', 'action-buttons');

            const approveBtn = document.createElement('button');
            approveBtn.type = 'button';
            approveBtn.className = 'flex-1 px-3 py-1.5 rounded text-xs font-bold bg-[#4fdbc8] text-[#0a2a26] hover:brightness-110 transition-all cursor-pointer';
            approveBtn.textContent = 'Evet, Uygula';
            approveBtn.addEventListener('click', function () {
                approveDarwinAction(actionId);
            });

            const rejectBtn = document.createElement('button');
            rejectBtn.type = 'button';
            rejectBtn.className = 'flex-1 px-3 py-1.5 rounded text-xs font-semibold bg-transparent border border-[#ff5451]/60 text-[#ff7b79] hover:bg-[rgba(255,84,81,0.14)] transition-colors cursor-pointer';
            rejectBtn.textContent = 'Hayır, İptal Et';
            rejectBtn.addEventListener('click', function () {
                rejectDarwinAction(actionId);
            });

            btnRow.appendChild(approveBtn);
            btnRow.appendChild(rejectBtn);
            card.appendChild(btnRow);

            // Durum alanı
            const statusEl = document.createElement('div');
            statusEl.setAttribute('data-role', 'action-status');
            statusEl.className = 'hidden';
            card.appendChild(statusEl);

            chatHistory.appendChild(card);
            chatHistory.scrollTop = chatHistory.scrollHeight;
        }
        window.appendDarwinActionCard = appendDarwinActionCard;

        function approveDarwinAction(actionId) {
            const idStr = String(actionId || '');
            if (!idStr) return;
            const card = document.getElementById('darwin-action-card-' + idStr);
            _setDarwinActionButtonsDisabled(card, true);
            _updateDarwinActionStatus(card, 'Değişiklik uygulanıyor...', 'pending', false);
            if (window.pyBackend && typeof window.pyBackend.approve_darwin_action === 'function') {
                try {
                    window.pyBackend.approve_darwin_action(idStr);
                } catch (e) {
                    _setDarwinActionButtonsDisabled(card, false);
                    _updateDarwinActionStatus(card, '⚠ Onay gönderilemedi: ' + String(e), 'error', false);
                }
            } else {
                _setDarwinActionButtonsDisabled(card, false);
                _updateDarwinActionStatus(card, '⚠ Arka uç onay işlevi bulunamadı.', 'error', false);
            }
        }
        window.approveDarwinAction = approveDarwinAction;

        function rejectDarwinAction(actionId) {
            const idStr = String(actionId || '');
            if (!idStr) return;
            const card = document.getElementById('darwin-action-card-' + idStr);
            _setDarwinActionButtonsDisabled(card, true);
            _updateDarwinActionStatus(card, 'İptal ediliyor...', 'pending', false);
            if (window.pyBackend && typeof window.pyBackend.reject_darwin_action === 'function') {
                try {
                    window.pyBackend.reject_darwin_action(idStr);
                } catch (e) {
                    _setDarwinActionButtonsDisabled(card, false);
                    _updateDarwinActionStatus(card, '⚠ İptal gönderilemedi: ' + String(e), 'error', false);
                }
            } else {
                _setDarwinActionButtonsDisabled(card, false);
                _updateDarwinActionStatus(card, '⚠ Arka uç iptal işlevi bulunamadı.', 'error', false);
            }
        }
        window.rejectDarwinAction = rejectDarwinAction;

        function sendChat() {
            const input = document.getElementById('chat-input');
            if (!input) return;
            const msg = input.value.trim();
            if (!msg || !window.pyBackend || _darwinChatState.thinking) return;

            appendChat(msg, 'user');
            input.value = '';
            autoGrowChatInput();

            const ragEl = document.getElementById('chat-rag-toggle');
            const useRag = ragEl ? Boolean(ragEl.checked) : true;
            const chatBackend = 'api';

            if (typeof window.pyBackend.send_darwin_chat === 'function') {
                _setChatThinking(true, 'Darwin düşünüyor...');
                try {
                    window.pyBackend.send_darwin_chat(JSON.stringify({
                        message: msg,
                        approved_file_ids: Array.from(_darwinChatState.approvedFileIds),
                        include_notebook: true,
                        include_procedures: true,
                        use_rag: useRag,
                        chat_backend: chatBackend
                    }));
                } catch (e) {
                    _setChatThinking(false);
                    appendChat('Mesaj gönderilemedi: ' + String(e), 'error');
                }
            } else if (typeof window.pyBackend.send_chat === 'function') {
                window.pyBackend.send_chat(msg);
            }
        }
        window.sendChat = sendChat;

        function clearDarwinChat() {
            if (window.pyBackend && typeof window.pyBackend.clear_darwin_chat_rag === 'function') {
                try { window.pyBackend.clear_darwin_chat_rag(); } catch (e) { console.warn('clear_darwin_chat_rag hatası:', e); }
            }
            const chatHistory = document.getElementById('chat-history');
            if (chatHistory) {
                chatHistory.innerHTML = '';
                _appendWelcomeBubble(chatHistory);
            }
            _setChatThinking(false);
        }
        window.clearDarwinChat = clearDarwinChat;

        function cancelDarwinChat() {
            if (window.pyBackend && typeof window.pyBackend.cancel_darwin_chat === 'function') {
                try { window.pyBackend.cancel_darwin_chat(); } catch (e) { console.warn('cancel_darwin_chat hatası:', e); }
            }
            _setChatThinking(false);
        }
        window.cancelDarwinChat = cancelDarwinChat;

        function handleDarwinChatEvent(payloadStr) {
            let ev = payloadStr;
            if (typeof payloadStr === 'string') {
                try { ev = JSON.parse(payloadStr); } catch (e) {
                    console.warn('darwinChatEvent parse hatası:', e);
                    return;
                }
            }
            if (!ev || typeof ev !== 'object') return;

            const kind = ev.type || ev.event || '';

            if (_hasBackendStateFields(ev)) {
                syncChatBackendSelector(ev);
            }

            if ((kind === 'reply' || kind === 'usage_state') && ev.usage) {
                renderChatUsage(ev.usage);
            }

            if (kind === 'state' || kind === 'backend_state') {
                return;
            }

            if (kind === 'history') {
                _setChatThinking(false);
                if (ev.project_name) {
                    _darwinChatState.activeProjectName = String(ev.project_name);
                    const badge = document.getElementById('chat-active-project-badge');
                    if (badge) {
                        badge.textContent = _darwinChatState.activeProjectName;
                        badge.title = 'Aktif proje: ' + _darwinChatState.activeProjectName;
                    }
                }
                if (Array.isArray(ev.files || ev.available_files)) {
                    const rawFiles = ev.files || ev.available_files;
                    _darwinChatState.availableFiles = rawFiles.filter(function (f) {
                        return f && f.type !== 'folder' && f.id;
                    }).map(function (f) {
                        return { id: String(f.id), name: String(f.name || f.id), type: f.type || 'file' };
                    });
                }
                renderChatApprovedChips();
                if (_darwinChatState.pickerOpen) renderChatFilePickerList();

                const chatHistory = document.getElementById('chat-history');
                if (chatHistory) {
                    chatHistory.innerHTML = '';
                    const msgs = Array.isArray(ev.messages) ? ev.messages : [];
                    if (msgs.length === 0) {
                        _appendWelcomeBubble(chatHistory);
                    } else {
                        msgs.forEach(function (m) {
                            if (!m) return;
                            const role = (m.role === 'user' || m.sender === 'user') ? 'user' : 'assistant';
                            appendChat(m.content || m.text || m.message || '', role, {
                                rag_used: Boolean(m.rag_used || m.used_rag),
                                model: m.model || ''
                            });
                        });
                    }
                }
                return;
            }

            if (kind === 'thinking') {
                const active = (typeof ev.active === 'boolean') ? ev.active : true;
                _setChatThinking(active, ev.message || 'Darwin düşünüyor...');
                return;
            }

            if (kind === 'reply') {
                _setChatThinking(false);
                const replyText = String(ev.reply || ev.message || ev.content || ev.text || '').trim();
                const pendingActions = Array.isArray(ev.pending_actions) ? ev.pending_actions : [];
                if (!replyText && pendingActions.length === 0) {
                    appendChat('Darwin AI boş bir yanıt döndürdü. Lütfen tekrar deneyin.', 'error');
                    return;
                }
                if (replyText) {
                    appendChat(replyText, 'assistant', {
                        rag_used: Boolean(ev.rag_used || ev.used_rag),
                        model: ev.model || ''
                    });
                }
                pendingActions.forEach(function (act) {
                    appendDarwinActionCard(act);
                });
                return;
            }

            if (kind === 'action_result') {
                const actionId = String(ev.action_id || ev.id || '');
                const card = actionId ? document.getElementById('darwin-action-card-' + actionId) : null;
                if (card) {
                    const status = String(ev.status || '');
                    const ok = Boolean(ev.ok);
                    if (status === 'approved' && ok) {
                        _updateDarwinActionStatus(card, '✓ Onaylandı ve kaydedildi.', 'approved', true);
                    } else if (status === 'rejected') {
                        _updateDarwinActionStatus(card, '✕ İptal edildi — değişiklik yapılmadı.', 'rejected', true);
                    } else {
                        const errMsg = String(ev.message || ev.error || 'İşlem tamamlanamadı.');
                        _updateDarwinActionStatus(card, '⚠ ' + errMsg, 'error', true);
                    }
                    const hintEl = card.querySelector('span.uppercase.tracking-wider');
                    if (hintEl) {
                        if (status === 'approved' && ok) hintEl.textContent = 'Uygulandı';
                        else if (status === 'rejected') hintEl.textContent = 'İptal Edildi';
                        else hintEl.textContent = 'Hata';
                    }
                }
                return;
            }

            if (kind === 'error') {
                _setChatThinking(false);
                appendChat(ev.message || ev.error || 'Darwin AI yanıt üretemedi.', 'error');
                return;
            }

            if (kind === 'cleared') {
                _setChatThinking(false);
                const chatHistory = document.getElementById('chat-history');
                if (chatHistory) {
                    chatHistory.innerHTML = '';
                    _appendWelcomeBubble(chatHistory);
                }
                return;
            }

            if (kind === 'cancelled') {
                _setChatThinking(false);
            }
        }
        window.handleDarwinChatEvent = handleDarwinChatEvent;

        function autoGrowChatInput() {
            const el = document.getElementById('chat-input');
            if (!el) return;
            el.style.height = 'auto';
            el.style.height = Math.min(el.scrollHeight, 84) + 'px';
            el.style.overflowY = el.scrollHeight > 84 ? 'auto' : 'hidden';
        }
        window.autoGrowChatInput = autoGrowChatInput;

        function _fmtTok(n) { return Number(n || 0).toLocaleString('tr-TR'); }
        function renderChatUsage(usage) {
            const textEl = document.getElementById('chat-usage-text');
            const bar = document.getElementById('chat-usage-progress');
            if (!textEl) return;
            let text = 'Kullanım: henüz veri yok';
            let pct = 0;
            if (usage && typeof usage === 'object') {
                const total = Number(usage.total_tokens || 0);
                const budget = Number(usage.budget_tokens || 0);
                if (budget > 0) {
                    const remaining = usage.remaining_tokens != null ? Number(usage.remaining_tokens) : Math.max(0, budget - total);
                    pct = usage.percent_used != null ? Number(usage.percent_used) : (total / budget) * 100;
                    text = 'Kalan: ' + _fmtTok(remaining) + ' / ' + _fmtTok(budget) + ' token (%' + Math.round(pct) + ' kullanıldı)';
                } else if (total > 0 || Number(usage.requests || 0) > 0) {
                    text = 'Kullanılan: ' + _fmtTok(total) + ' token · ' + _fmtTok(usage.requests) + ' istek (bütçe belirlenmedi)';
                }
                const rl = usage.rate_limit;
                if (rl && (rl.remaining_requests != null || rl.remaining_tokens != null) && text.indexOf('henüz') < 0) {
                    text += ' · Dakikalık kalan: ' + (rl.remaining_requests != null ? _fmtTok(rl.remaining_requests) : '?') + ' istek / ' + (rl.remaining_tokens != null ? _fmtTok(rl.remaining_tokens) : '?') + ' token';
                }
            }
            if (!isFinite(pct)) pct = 0;
            pct = Math.max(0, Math.min(100, pct));
            textEl.textContent = text;
            if (bar) {
                bar.style.width = pct + '%';
                bar.style.backgroundColor = pct > 95 ? '#ef4444' : (pct > 80 ? '#facc15' : '#4fdbc8');
            }
        }
        window.renderChatUsage = renderChatUsage;

        // Enter = gönder, Shift+Enter = yeni satır
        (function _bindChatEnter() {
            const input = document.getElementById('chat-input');
            if (input) {
                input.addEventListener('input', autoGrowChatInput);
                input.addEventListener('keydown', function (e) {
                    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
                        e.preventDefault();
                        sendChat();
                    }
                });
            }
        })();
