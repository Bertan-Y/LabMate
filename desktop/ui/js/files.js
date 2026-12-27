
        function renderProjectFiles() {
            if(!window.currentProjectData) return;
            const data = window.currentProjectData;
            
            if (data.stats.active_project_name) {
                document.getElementById('files-title').innerText = data.stats.active_project_name + " Dosyaları";
            } else {
                document.getElementById('files-title').innerText = "Proje Seçilmedi";
            }
            
            const list = document.getElementById('project-files-list');
            list.innerHTML = '';
            
            if(!data.active_pid) {
                list.innerHTML = '<tr><td colspan="3" class="px-6 py-8 text-center text-[#6b7394]">Lütfen sol menüden bir proje seçin.</td></tr>';
                return;
            }
            
            let files = data.project_files || [];
            const search = document.getElementById('files-search').value.trim();
            
            if(search) {
                files = files.filter(f => esnekEslesirMi(search, f.name));
            } else {
                files = files.filter(f => f.parent === currentFolderId || (!f.parent && currentFolderId === ""));
            }
            
            // Önce klasörler, sonra dosyalar
            files.sort((a,b) => {
                if(a.type === 'folder' && b.type !== 'folder') return -1;
                if(b.type === 'folder' && a.type !== 'folder') return 1;
                return a.name.localeCompare(b.name);
            });
            
            if (currentFolderId !== "" && !search) {
                const backTr = document.createElement('tr');
                backTr.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] cursor-pointer transition-colors";
                backTr.onclick = goBackFolder;
                backTr.innerHTML = `
                    <td class="px-6 py-3 font-medium text-[#4fdbc8] flex items-center gap-3">
                        <span class="text-xl">🔙</span> <span>Üst Klasöre Dön</span>
                    </td>
                    <td class="px-6 py-3 text-[#6b7394]"></td>
                    <td class="px-6 py-3"></td>
                `;
                list.appendChild(backTr);
            }

            if(files.length === 0) {
                if (currentFolderId !== "") {
                    const emptyTr = document.createElement('tr');
                    emptyTr.innerHTML = '<td colspan="3" class="px-6 py-8 text-center text-[#6b7394]">Bu klasör boş.</td>';
                    list.appendChild(emptyTr);
                } else {
                    list.innerHTML = '<tr><td colspan="3" class="px-6 py-8 text-center text-[#6b7394]">Gösterilecek dosya bulunamadı.</td></tr>';
                }
                return;
            }
            
            files.forEach(f => {
                const tr = document.createElement('tr');
                tr.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] cursor-pointer transition-colors";
                tr.dataset.fileId = f.id;
                
                const iconStr = fileIconHtml(f.name, f.type, 22);
                
                let downloadBtn = f.type !== 'folder' 
                    ? `<button data-indir="1" class="p-1 bg-transparent text-[#b0b8d0] hover:bg-[rgba(79,219,200,0.1)] hover:text-[#4fdbc8] rounded transition-all border-none outline-none cursor-pointer" title="İndir">
                           <span class="material-symbols-outlined text-[20px] align-middle">download</span>
                       </button>` 
                    : '';
                let deleteBtn = `<button data-sil="1" class="p-1 bg-transparent text-[#b0b8d0] hover:text-[#ff5451] hover:bg-[rgba(255,84,81,0.12)] rounded transition-all border-none outline-none cursor-pointer" title="Sil">
                       <span class="material-symbols-outlined text-[20px] align-middle">delete</span>
                   </button>`;
                let actionBtn = `<div class="inline-flex items-center justify-end gap-1">${downloadBtn}${deleteBtn}</div>`;
                
                // Set innerHTML FIRST, then attach event handlers
                tr.innerHTML = `
                    <td class="px-6 py-3 font-medium text-[#e2e8f8] flex items-center gap-3">
                        ${iconStr} 
                        <span class="${f.type === 'folder' ? 'font-bold' : ''}">${esc(f.name)}</span>
                    </td>
                    <td class="px-6 py-3 text-[#6b7394]">${f.type === 'folder' ? 'Klasör' : 'Dosya'}</td>
                    <td class="px-6 py-3 text-right">${actionBtn}</td>
                `;
                
                // Attach handlers AFTER innerHTML so they aren't wiped
                tr.onclick = (e) => {
                    if (e.button !== 0) return;
                    if (f.type === 'folder') {
                        folderHistory.push(currentFolderId);
                        currentFolderId = f.id;
                        document.getElementById('files-search').value = "";
                        renderProjectFiles();
                    } else if (window.pyBackend) {
                        if (window.pyBackend.open_file_by_id) {
                            window.pyBackend.open_file_by_id(f.id);
                        } else {
                            window.pyBackend.open_file_native(f.path);
                        }
                    }
                };
                
                tr.oncontextmenu = (e) => {
                    e.preventDefault();
                    e.stopPropagation();
                    showCustomContextMenu(f.id, e.clientX, e.clientY);
                };
                
                list.appendChild(tr);
                
                const indirBtn = tr.querySelector('button[data-indir]');
                if (indirBtn) indirBtn.addEventListener('click', ev => {
                    ev.stopPropagation();
                    downloadFile(f.id);
                });

                const silBtn = tr.querySelector('button[data-sil]');
                if (silBtn) silBtn.addEventListener('click', ev => {
                    ev.stopPropagation();
                    const typeText = f.type === 'folder' ? 'klasörünü' : 'dosyasını';
                    showCustomConfirm("Silme Onayı", `<b>'${esc(f.name)}'</b> ${typeText} silmek istediğinize emin misiniz?`, function(yes) {
                        if (yes && window.pyBackend && window.pyBackend.delete_file_html) {
                            window.pyBackend.delete_file_html(f.id);
                        }
                    });
                });
            });
        }

        function downloadFile(fileId) {
            if (pyBackend && pyBackend.download_file) {
                pyBackend.download_file(fileId);
            } else {
                showModernAlert('Bağlantı Hatası', 'İndirme aracı şu an kullanılamıyor.', 'warning');
            }
        }

        // --- CUSTOM WEB CONTEXT MENU ---
        let activeContextFileId = null;
        let activeContextFile = null;

        function showCustomContextMenu(fileId, clientX, clientY) {
            const menu = document.getElementById('custom-context-menu');
            activeContextFileId = fileId;
            
            // Hem active_project.dosyalar hem de project_files'dan ara
            const dosyalar = (window.currentProjectData && window.currentProjectData.active_project && window.currentProjectData.active_project.dosyalar) ? window.currentProjectData.active_project.dosyalar : [];
            const projectFiles = (window.currentProjectData && window.currentProjectData.project_files) ? window.currentProjectData.project_files : [];
            const allFiles = [...dosyalar];
            // project_files içindeki ama dosyalar'da olmayan dosyaları ekle
            projectFiles.forEach(pf => { if (!allFiles.find(f => f.id === pf.id)) allFiles.push(pf); });
            activeContextFile = allFiles.find(f => f.id === fileId);
            
            if (!activeContextFile) {
                // Son çare: renderProjectFiles'daki files dizisinden ara
                const fallback = (window.currentProjectData && window.currentProjectData.project_files) ? window.currentProjectData.project_files.find(f => f.id === fileId) : null;
                if (fallback) { activeContextFile = fallback; } else { return; }
            }
            
            const ctxDownload = document.getElementById('ctx-download');
            const ctxStoragePolicy = document.getElementById('ctx-storage-policy');
            const ctxDetail = document.getElementById('ctx-detail');
            const ctxHistory = document.getElementById('ctx-history');
            const ctxComments = document.getElementById('ctx-comments');
            const ctxUnlock = document.getElementById('ctx-unlock');
            const ctxUnlockSep = document.getElementById('ctx-unlock-separator');
            
            // Tüm seçenekler her zaman görünür (hem dosya hem klasör)
            if (ctxDownload) ctxDownload.style.display = 'flex';
            if (ctxStoragePolicy) ctxStoragePolicy.style.display = 'block';
            if (ctxDetail) ctxDetail.style.display = 'flex';
            if (ctxHistory) ctxHistory.style.display = 'flex';
            if (ctxComments) ctxComments.style.display = 'flex';
            
            // Depolama politikası checkmark'larını güncelle
            const policy = activeContextFile.storage_policy || 'AUTO';
            const localCheck = document.getElementById('ctx-policy-local-check');
            const cloudCheck = document.getElementById('ctx-policy-cloud-check');
            if (localCheck) localCheck.style.display = policy === 'FORCE_LOCAL' ? 'inline' : 'none';
            if (cloudCheck) cloudCheck.style.display = policy === 'FORCE_CLOUD' ? 'inline' : 'none';
            
            // Kilit butonu: sadece dosya kilitliyse göster
            const activeLocks = (window.currentProjectData && window.currentProjectData.active_locks) ? window.currentProjectData.active_locks : [];
            const lockName = `~${activeContextFile.name}.lock`;
            const isLocked = activeLocks.includes(lockName);
            if (ctxUnlock) ctxUnlock.style.display = isLocked ? 'flex' : 'none';
            if (ctxUnlockSep) ctxUnlockSep.style.display = isLocked ? 'block' : 'none';
            
            let x = clientX;
            let y = clientY;
            const menuWidth = 215;
            const menuHeight = 400;
            if (x + menuWidth > window.innerWidth) x = window.innerWidth - menuWidth - 10;
            if (y + menuHeight > window.innerHeight) y = window.innerHeight - menuHeight - 10;
            
            menu.style.left = x + 'px';
            menu.style.top = y + 'px';
            menu.classList.remove('hidden');
            menu.style.display = 'block';
        }

        function handleContextAction(action) {
            const menu = document.getElementById('custom-context-menu');
            if (menu) { menu.classList.add('hidden'); menu.style.display = 'none'; }
            
            if (!activeContextFileId || !activeContextFile) return;
            
            const fileId = activeContextFileId;
            const file = activeContextFile;
            
            if (action === 'open') {
                if (file.type === 'folder') {
                    folderHistory.push(currentFolderId);
                    currentFolderId = fileId;
                    document.getElementById('files-search').value = '';
                    renderProjectFiles();
                } else if (window.pyBackend) {
                    if (window.pyBackend.open_file_by_id) {
                        window.pyBackend.open_file_by_id(fileId);
                    } else {
                        window.pyBackend.open_file_native(file.path);
                    }
                }
            } else if (action === 'download') {
                if (window.pyBackend && window.pyBackend.download_file) {
                    window.pyBackend.download_file(fileId);
                }
            } else if (action === 'policy_local') {
                const currentPolicy = file.storage_policy || 'AUTO';
                const newPolicy = currentPolicy === 'FORCE_LOCAL' ? 'AUTO' : 'FORCE_LOCAL';
                if (window.pyBackend && window.pyBackend.set_storage_policy_html) {
                    window.pyBackend.set_storage_policy_html(fileId, newPolicy);
                }
            } else if (action === 'policy_cloud') {
                const currentPolicy = file.storage_policy || 'AUTO';
                const newPolicy = currentPolicy === 'FORCE_CLOUD' ? 'AUTO' : 'FORCE_CLOUD';
                if (window.pyBackend && window.pyBackend.set_storage_policy_html) {
                    window.pyBackend.set_storage_policy_html(fileId, newPolicy);
                }
            } else if (action === 'rename') {
                showCustomInput("Yeniden Adlandır", "Yeni dosya adı:", file.name, function(newName) {
                    if (newName && newName.trim() && newName.trim() !== file.name) {
                        if (window.pyBackend && window.pyBackend.rename_file_html) {
                            window.pyBackend.rename_file_html(fileId, newName.trim());
                        }
                    }
                });
            } else if (action === 'move') {
                showMoveModal(fileId);
            } else if (action === 'detail') {
                showFileDetails(file);
            } else if (action === 'history') {
                showHistoryModal(fileId);
            } else if (action === 'comments') {
                showCommentsModal(fileId, '');
            } else if (action === 'force_unlock') {
                showCustomConfirm("Kilidi Zorla Kır",
                    `<b>'${esc(file.name)}'</b> dosyasının kilidi başka bir kullanıcı tarafından tutulmuş olabilir.<br><br>Kilidi kırmak kaydedilmemiş değişikliklerin kaybolmasına neden olabilir.<br><b>Emin misiniz?</b>`,
                    function(yes) {
                        if (yes && window.pyBackend && window.pyBackend.force_unlock_html) {
                            window.pyBackend.force_unlock_html(fileId);
                        }
                    });
            } else if (action === 'delete') {
                const typeText = file.type === 'folder' ? 'klasörünü' : 'dosyasını';
                showCustomConfirm("Silme Onayı", `<b>'${esc(file.name)}'</b> ${typeText} silmek istediğinize emin misiniz?`, function(yes) {
                    if (yes && window.pyBackend && window.pyBackend.delete_file_html) {
                        window.pyBackend.delete_file_html(fileId);
                    }
                });
            }
        }

        // --- MOVE FILE MODAL ---
        let moveTargetPid = null;
        let moveTargetFid = '';
        let moveFileId = null;

        function showMoveModal(fileId) {
            moveFileId = fileId;
            moveTargetPid = window.currentProjectData ? window.currentProjectData.active_pid : null;
            moveTargetFid = '';
            const container = document.getElementById('move-tree-container');
            container.innerHTML = '';
            
            const data = window.currentProjectData;
            if (!data || !data.projects) return;
            
            const activeFile = (data.active_project && data.active_project.dosyalar) ? data.active_project.dosyalar.find(f => f.id === fileId) : null;
            
            data.projects.forEach(proj => {
                const projDiv = document.createElement('div');
                projDiv.className = 'mb-1';
                
                const projBtn = document.createElement('button');
                projBtn.className = 'w-full text-left px-3 py-2 rounded text-xs font-bold flex items-center gap-2 hover:bg-[rgba(79,219,200,0.1)] transition-colors ' +
                    (moveTargetPid === proj.id && moveTargetFid === '' ? 'bg-[rgba(79,219,200,0.15)] text-[#4fdbc8]' : 'text-[#e2e8f8]');
                projBtn.id = `move-node-${proj.id}-root`;
                projBtn.innerHTML = `<span class="material-symbols-outlined text-sm">folder_special</span> ${esc(proj.ad)} (Kök)`;
                projBtn.onclick = () => selectMoveTarget(proj.id, '');
                projDiv.appendChild(projBtn);
                
                if (proj.folders && proj.folders.length > 0) {
                    const subDiv = document.createElement('div');
                    subDiv.className = 'ml-4 border-l border-[#1e2d4a] pl-2 mt-1 space-y-1';
                    renderMoveTreeFolders(proj.folders, '', proj.id, subDiv, activeFile ? activeFile.id : null);
                    if (subDiv.children.length > 0) projDiv.appendChild(subDiv);
                }
                
                container.appendChild(projDiv);
            });
            
            document.getElementById('move-file-modal').classList.remove('hidden');
        }

        function renderMoveTreeFolders(folders, parentId, projId, container, sourceId) {
            folders.filter(f => (f.parent || '') === parentId && f.id !== sourceId).forEach(folder => {
                const btn = document.createElement('button');
                btn.className = 'w-full text-left px-3 py-1.5 rounded text-xs flex items-center gap-2 hover:bg-[rgba(79,219,200,0.1)] transition-colors text-[#b0b8d0] hover:text-[#4fdbc8]';
                btn.id = `move-node-${projId}-${folder.id}`;
                btn.innerHTML = `<span class="material-symbols-outlined text-sm">folder</span> ${esc(folder.name)}`;
                btn.onclick = () => selectMoveTarget(projId, folder.id);
                container.appendChild(btn);
                
                const children = folders.filter(f => f.parent === folder.id && f.id !== sourceId);
                if (children.length > 0) {
                    const sub = document.createElement('div');
                    sub.className = 'ml-4 border-l border-[#1e2d4a] pl-2 mt-1 space-y-1';
                    renderMoveTreeFolders(folders, folder.id, projId, sub, sourceId);
                    container.appendChild(sub);
                }
            });
        }

        function selectMoveTarget(pid, fid) {
            // Clear previous selection highlight
            document.querySelectorAll('[id^="move-node-"]').forEach(el => {
                el.classList.remove('bg-[rgba(79,219,200,0.15)]', 'text-[#4fdbc8]');
                el.classList.add('text-[#b0b8d0]');
            });
            const key = `move-node-${pid}-${fid === '' ? 'root' : fid}`;
            const el = document.getElementById(key);
            if (el) { el.classList.add('bg-[rgba(79,219,200,0.15)]', 'text-[#4fdbc8]'); el.classList.remove('text-[#b0b8d0]'); }
            moveTargetPid = pid;
            moveTargetFid = fid;
        }

        function confirmMove() {
            if (!moveFileId || !moveTargetPid) return;
            if (window.pyBackend && window.pyBackend.move_file_html) {
                window.pyBackend.move_file_html(moveFileId, moveTargetPid, moveTargetFid);
            }
            closeMoveModal();
        }

        function closeMoveModal() {
            document.getElementById('move-file-modal').classList.add('hidden');
        }

        // Hide context menu when clicking outside
        document.addEventListener('click', function(e) {
            const menu = document.getElementById('custom-context-menu');
            if (menu && !menu.contains(e.target)) {
                menu.classList.add('hidden');
                menu.style.display = 'none';
            }
        });

        // --- FILE DETAILS MODAL ---
        let activeDetailsFile = null;
        function showFileDetails(file) {
            activeDetailsFile = file;
            document.getElementById('detail-file-name').innerText = file.name || 'Bilinmeyen';
            document.getElementById('detail-file-path').innerText = file.path || 'Mevcut değil';
            
            const policyTextMap = {
                'AUTO': 'Otomatik (Önerilen)',
                'FORCE_LOCAL': 'Sadece Yerelde Tut',
                'FORCE_CLOUD': 'Sadece Bulutta Sakla'
            };
            document.getElementById('detail-file-policy').innerText = policyTextMap[file.storage_policy || 'AUTO'];
            
            const metadata = file.metadata || {};
            document.getElementById('detail-file-desc').value = metadata.description || '';
            
            const tags = metadata.tags || [];
            document.getElementById('detail-file-tags').value = tags.join(', ');
            
            document.getElementById('file-details-modal').classList.remove('hidden');
        }
        function closeFileDetails() {
            document.getElementById('file-details-modal').classList.add('hidden');
            activeDetailsFile = null;
        }
        function saveFileDetails() {
            if (!activeDetailsFile) return;
            const desc = document.getElementById('detail-file-desc').value;
            const tagsStr = document.getElementById('detail-file-tags').value;
            const tags = tagsStr.split(',').map(t => t.trim()).filter(t => t.length > 0);
            
            if (window.pyBackend && window.pyBackend.save_file_metadata_html) {
                window.pyBackend.save_file_metadata_html(activeDetailsFile.id, desc, JSON.stringify(tags));
            }
            closeFileDetails();
        }

        // --- FILE COMMENTS MODAL ---
        let activeCommentsFileId = null;
        let activeCommentsHighlight = '';
        function showCommentsModal(fileId, highlightText) {
            activeCommentsFileId = fileId;
            activeCommentsHighlight = highlightText;
            
            const dosyalar = (window.currentProjectData && window.currentProjectData.active_project && window.currentProjectData.active_project.dosyalar) ? window.currentProjectData.active_project.dosyalar : [];
            const projectFiles = (window.currentProjectData && window.currentProjectData.project_files) ? window.currentProjectData.project_files : [];
            const allFiles = [...dosyalar];
            projectFiles.forEach(pf => { if (!allFiles.find(f => f.id === pf.id)) allFiles.push(pf); });
            const file = allFiles.find(f => f.id === fileId);
            if (!file) return;
            
            document.getElementById('comments-file-name').innerText = file.name;
            renderCommentsList(file);
            document.getElementById('comments-modal').classList.remove('hidden');
        }
        function closeCommentsModal() {
            document.getElementById('comments-modal').classList.add('hidden');
            activeCommentsFileId = null;
            activeCommentsHighlight = '';
        }
        function renderCommentsList(file) {
            const listEl = document.getElementById('comments-list');
            listEl.innerHTML = '';
            
            const metadata = file.metadata || {};
            const comments = metadata.comments || [];
            
            if (comments.length === 0) {
                listEl.innerHTML = `<div class="text-[#6b7394] text-center italic py-10">Bu dosya hakkında henüz yorum yazılmamış.</div>`;
                return;
            }
            
            comments.forEach((c, idx) => {
                const isHighlighted = activeCommentsHighlight && c.text.includes(activeCommentsHighlight);
                
                let highlightClass = 'border-[#1e2d4a] bg-[#111a30]';
                let opacityClass = '';
                let textColorClass = 'text-[#e2e8f8]';
                
                if (c.status === 'cancelled') {
                    highlightClass = 'border-[#ef5350] bg-[rgba(239,83,80,0.1)]';
                    opacityClass = 'opacity-60';
                    textColorClass = 'text-[#6b7394]';
                } else if (c.status === 'completed') {
                    highlightClass = 'border-[#2dd4a8] bg-[rgba(45,212,168,0.1)]';
                    opacityClass = 'opacity-60';
                    textColorClass = 'text-[#6b7394]';
                } else if (isHighlighted) {
                    highlightClass = 'border-[#facc15] shadow-[0_0_15px_rgba(250,204,21,0.2)] bg-[#2c2211]';
                }
                
                const card = document.createElement('div');
                card.className = `p-4 rounded border ${highlightClass} ${opacityClass} transition-all duration-300 relative group`;
                
                let actionsHtml = '';
                if (c.status === 'cancelled') {
                    actionsHtml = `
                        <div class="text-xs text-[#ef5350] font-bold flex items-center gap-1 mt-2">
                            <span class="material-symbols-outlined text-sm">cancel</span> Bu yorum iptal edildi.
                        </div>
                    `;
                } else if (c.status === 'completed') {
                    actionsHtml = `
                        <div class="text-xs text-[#2dd4a8] font-bold flex items-center gap-1 mt-2">
                            <span class="material-symbols-outlined text-sm">done_all</span> Bu yorum çözüldü olarak işaretlendi.
                        </div>
                    `;
                } else {
                    actionsHtml = `
                        <div class="flex gap-2 justify-end mt-2 opacity-0 group-hover:opacity-100 transition-opacity">
                            <button data-coz="1" class="px-2 py-1 text-xs bg-[rgba(79,219,200,0.1)] hover:bg-[#4fdbc8] text-[#4fdbc8] hover:text-[#0a2a26] rounded font-bold transition-all flex items-center gap-1 border-none outline-none">
                                <span class="material-symbols-outlined text-xs">done</span> Çözüldü
                            </button>
                            <button data-iptal="1" class="px-2 py-1 text-xs bg-[rgba(255,84,81,0.1)] hover:bg-[#ff5451] text-[#ff5451] hover:text-white rounded font-bold transition-all flex items-center gap-1 border-none outline-none">
                                <span class="material-symbols-outlined text-xs">close</span> İptal
                            </button>
                        </div>
                    `;
                }
                
                card.innerHTML = `
                    <div class="flex justify-between items-center mb-1">
                        <span class="text-xs font-bold text-[#4fdbc8]">${esc(c.author)}</span>
                        <span class="text-[10px] text-[#6b7394]">${esc(c.date)}</span>
                    </div>
                    <p class="text-xs ${textColorClass} leading-relaxed whitespace-pre-wrap">${esc(c.text)}</p>
                    ${actionsHtml}
                `;
                
                listEl.appendChild(card);
                
                const cozBtn = card.querySelector('button[data-coz]');
                if (cozBtn) cozBtn.addEventListener('click', ev => {
                    ev.stopPropagation();
                    resolveComment(file.id, idx);
                });
                const iptalBtn = card.querySelector('button[data-iptal]');
                if (iptalBtn) iptalBtn.addEventListener('click', ev => {
                    ev.stopPropagation();
                    cancelComment(file.id, idx);
                });
            });
            
            setTimeout(() => {
                listEl.scrollTop = listEl.scrollHeight;
            }, 150);
        }
        function submitNewComment() {
            const txtArea = document.getElementById('comment-new-text');
            const text = txtArea.value.trim();
            if (!text || !activeCommentsFileId) return;
            
            if (window.pyBackend && window.pyBackend.add_comment_html) {
                window.pyBackend.add_comment_html(activeCommentsFileId, text);
                txtArea.value = '';
            }
        }
        function resolveComment(fileId, commentIndex) {
            if (window.pyBackend && window.pyBackend.complete_comment_html) {
                window.pyBackend.complete_comment_html(fileId, commentIndex);
            }
        }
        function cancelComment(fileId, commentIndex) {
            if (window.pyBackend && window.pyBackend.cancel_comment_html) {
                window.pyBackend.cancel_comment_html(fileId, commentIndex);
            }
        }

        // --- FILE VERSION HISTORY MODAL ---
        let activeHistoryFileId = null;
        function showHistoryModal(fileId) {
            activeHistoryFileId = fileId;
            const dosyalar = (window.currentProjectData && window.currentProjectData.active_project && window.currentProjectData.active_project.dosyalar) ? window.currentProjectData.active_project.dosyalar : [];
            const projectFiles = (window.currentProjectData && window.currentProjectData.project_files) ? window.currentProjectData.project_files : [];
            const allFiles = [...dosyalar];
            projectFiles.forEach(pf => { if (!allFiles.find(f => f.id === pf.id)) allFiles.push(pf); });
            const file = allFiles.find(f => f.id === fileId);
            if (!file) return;
            
            document.getElementById('history-file-name').innerText = file.name;
            document.getElementById('history-revisions-list').innerHTML = `<div class="text-[#b0b8d0] text-center py-10">Geçmiş revizyonlar yükleniyor...</div>`;
            document.getElementById('revision-history-modal').classList.remove('hidden');
            
            if (window.pyBackend && window.pyBackend.get_file_revisions_html) {
                window.pyBackend.get_file_revisions_html(fileId);
            }
        }
        function closeHistoryModal() {
            document.getElementById('revision-history-modal').classList.add('hidden');
            activeHistoryFileId = null;
        }
        function updateHistoryRevisions(revsList) {
            const listEl = document.getElementById('history-revisions-list');
            listEl.innerHTML = '';
            
            if (!revsList || revsList.length === 0) {
                listEl.innerHTML = `<div class="text-[#6b7394] text-center italic py-10">Bu dosyaya ait kayıtlı bir geçmiş sürüm bulunamadı.</div>`;
                return;
            }
            
            revsList.forEach(r => {
                const card = document.createElement('div');
                card.className = "p-4 rounded border border-[#1e2d4a] bg-[#111a30] space-y-3";
                
                const badgeColor = r.is_local ? 'bg-[#facc15] text-[#0c1228]' : 'bg-[#4fdbc8] text-[#0a2a26]';
                const badgeText = r.is_local ? 'Yerel' : 'Bulut';
                
                card.innerHTML = `
                    <div class="flex justify-between items-center text-left">
                        <div class="flex items-center gap-3">
                            <span class="text-xs font-bold text-[#e2e8f8]">👤 ${esc(r.user)}</span>
                            <span class="text-[10px] text-[#6b7394]">🗓️ ${esc(r.modifiedTime)}</span>
                        </div>
                        <span class="px-2 py-0.5 rounded-full text-[9px] font-bold ${badgeColor}">${badgeText}</span>
                    </div>
                    <p class="text-xs text-[#a5adb8] italic text-left">📝 ${esc(r.description)}</p>
                    <div class="flex gap-2 flex-wrap">
                        <button data-inspect="1" class="px-2 py-1 text-[11px] bg-[#1e2d4a] hover:bg-[#2c3d5e] text-[#e2e8f8] rounded border-none outline-none font-medium flex items-center gap-1 transition-colors cursor-pointer">
                            <span class="material-symbols-outlined text-xs">search</span> İncele
                        </button>
                        <button data-diff="1" class="px-2 py-1 text-[11px] bg-[#1e2d4a] hover:bg-[#2c3d5e] text-[#e2e8f8] rounded border-none outline-none font-medium flex items-center gap-1 transition-colors cursor-pointer">
                            <span class="material-symbols-outlined text-xs">difference</span> Farkı Gör
                        </button>
                        <button data-restore="1" class="px-2 py-1 text-[11px] bg-[#1e2d4a] hover:bg-[#2c3d5e] text-[#e2e8f8] rounded border-none outline-none font-medium flex items-center gap-1 transition-colors cursor-pointer">
                            <span class="material-symbols-outlined text-xs">restore</span> Geri Yükle
                        </button>
                        <button data-revdload="1" class="px-2 py-1 text-[11px] bg-[#1e2d4a] hover:bg-[#2c3d5e] text-[#e2e8f8] rounded border-none outline-none font-medium flex items-center gap-1 transition-colors cursor-pointer">
                            <span class="material-symbols-outlined text-xs">download</span> Farklı İndir
                        </button>
                        ${!r.is_local ? `
                        <button data-revnote="1" class="px-2 py-1 text-[11px] bg-[#1e2d4a] hover:bg-[#2c3d5e] text-[#e2e8f8] rounded border-none outline-none font-medium flex items-center gap-1 transition-colors cursor-pointer">
                            <span class="material-symbols-outlined text-xs">edit</span> Not Ekle
                        </button>
                        ` : ''}
                    </div>
                `;
                listEl.appendChild(card);
                
                const bindRevBtn = (sel, handler) => {
                    const btn = card.querySelector(sel);
                    if (btn) btn.addEventListener('click', ev => {
                        ev.stopPropagation();
                        handler();
                    });
                };
                bindRevBtn('button[data-inspect]', () => inspectRevision(r.id, r.is_local));
                bindRevBtn('button[data-diff]', () => diffRevision(r.id, r.is_local));
                bindRevBtn('button[data-restore]', () => restoreRevision(r.id, r.is_local));
                bindRevBtn('button[data-revdload]', () => downloadRevision(r.id, r.is_local));
                bindRevBtn('button[data-revnote]', () => addRevisionNote(r.id));
            });
        }
        function inspectRevision(revId, isLocal) {
            if (activeHistoryFileId && window.pyBackend && window.pyBackend.inspect_revision_html) {
                window.pyBackend.inspect_revision_html(activeHistoryFileId, revId, isLocal);
            }
        }
        function diffRevision(revId, isLocal) {
            if (activeHistoryFileId && window.pyBackend && window.pyBackend.diff_revision_html) {
                window.pyBackend.diff_revision_html(activeHistoryFileId, revId, isLocal);
            }
        }
        function restoreRevision(revId, isLocal) {
            showCustomConfirm("Sürüm Geri Yükleme", "Bu eski sürüm ana dosya olarak geri yüklenecek. Emin misiniz?", function(yes) {
                if (yes && activeHistoryFileId && window.pyBackend && window.pyBackend.restore_revision_html) {
                    window.pyBackend.restore_revision_html(activeHistoryFileId, revId, isLocal);
                }
            });
        }
        function downloadRevision(revId, isLocal) {
            if (activeHistoryFileId && window.pyBackend && window.pyBackend.download_revision_html) {
                window.pyBackend.download_revision_html(activeHistoryFileId, revId, isLocal);
            }
        }
        function addRevisionNote(revId) {
            showCustomInput("Sürüm Notu Ekle", "Yeni not:", "", function(note) {
                if (note && note.trim() && activeHistoryFileId && window.pyBackend && window.pyBackend.add_revision_note_html) {
                    window.pyBackend.add_revision_note_html(activeHistoryFileId, revId, note.trim());
                }
            });
        }

        // --- VISUAL DIFF MODAL ---
        function showVisualDiff(htmlContent) {
            const modal = document.getElementById('visual-diff-modal');
            const iframe = document.getElementById('visual-diff-iframe');
            iframe.srcdoc = htmlContent;
            modal.classList.remove('hidden');
        }
        function closeVisualDiff() {
            document.getElementById('visual-diff-modal').classList.add('hidden');
            document.getElementById('visual-diff-iframe').srcdoc = '';
        }

        function renameProjectHtml(pid, currentName) {
            showCustomInput("Projeyi Yeniden Adlandır", "Yeni proje adı:", currentName, function(newName) {
                if (newName && newName.trim() && newName.trim() !== currentName) {
                    if (window.pyBackend && window.pyBackend.rename_project_html) {
                        window.pyBackend.rename_project_html(pid, newName.trim());
                    }
                }
            });
        }

        function shareProjectHtml(pid) {
            if (window.pyBackend && window.pyBackend.open_project_detail) {
                window.pyBackend.open_project_detail(pid);
                setTimeout(() => showShareInputModal(true), 200);
            }
        }

        function deleteProjectHtml(pid, name) {
            showCustomConfirm("Projeyi Sil", `<b>'${esc(name)}'</b> projesi kalıcı olarak silinsin mi?<br><br><small>Bu işlem geri alınamaz.</small>`, function(yes) {
                if (yes && window.pyBackend && window.pyBackend.delete_project_html) {
                    window.pyBackend.delete_project_html(pid);
                }
            });
        }

        // Global Assignment for window access in HTML inline events
        window.showCustomContextMenu = showCustomContextMenu;
        window.handleContextAction = handleContextAction;
        window.showFileDetails = showFileDetails;
        window.closeFileDetails = closeFileDetails;
        window.saveFileDetails = saveFileDetails;
        window.showCommentsModal = showCommentsModal;
        window.closeCommentsModal = closeCommentsModal;
        window.submitNewComment = submitNewComment;
        window.resolveComment = resolveComment;
        window.cancelComment = cancelComment;
        window.showHistoryModal = showHistoryModal;
        window.closeHistoryModal = closeHistoryModal;
        window.updateHistoryRevisions = updateHistoryRevisions;
        window.inspectRevision = inspectRevision;
        window.diffRevision = diffRevision;
        window.restoreRevision = restoreRevision;
        window.downloadRevision = downloadRevision;
        window.addRevisionNote = addRevisionNote;
        window.showVisualDiff = showVisualDiff;
        window.closeVisualDiff = closeVisualDiff;
        window.renameProjectHtml = renameProjectHtml;
        window.shareProjectHtml = shareProjectHtml;
        window.deleteProjectHtml = deleteProjectHtml;
        window.debouncedRenderProjectFiles = debounce(renderProjectFiles, 200);

        // ==========================================
        // DOSYA / VİDEO YÜKLEME İLERLEME GÖSTERGESİ
        // ==========================================
        let _uploadHideTimer = null;

        function formatUploadBytes(bytes) {
            const num = Number(bytes);
            if (!Number.isFinite(num) || num <= 0) return '0 B';
            const units = ['B', 'KB', 'MB', 'GB', 'TB'];
            let val = num;
            let idx = 0;
            while (val >= 1024 && idx < units.length - 1) {
                val /= 1024;
                idx++;
            }
            return idx === 0 ? `${Math.round(val)} B` : `${val.toFixed(1)} ${units[idx]}`;
        }

        function dismissUploadProgress() {
            if (_uploadHideTimer) {
                clearTimeout(_uploadHideTimer);
                _uploadHideTimer = null;
            }
            const widget = document.getElementById('upload-progress-widget');
            if (widget) widget.classList.add('hidden');
            const banner = document.getElementById('files-upload-banner');
            if (banner) banner.classList.add('hidden');
        }

        function handleUploadProgress(data) {
            if (!data || typeof data !== 'object') return;

            if (_uploadHideTimer) {
                clearTimeout(_uploadHideTimer);
                _uploadHideTimer = null;
            }

            const stage = String(data.stage || 'uploading');
            const fileName = String(data.file_name || '');
            const fileIndex = Number(data.file_index) || 0;
            const totalFiles = Number(data.total_files) || 0;
            const loadedBytes = Number(data.loaded_bytes) || 0;
            const totalBytes = Number(data.total_bytes) || 0;
            const message = data.message ? String(data.message) : '';

            let pct = Number(data.percent);
            if (!Number.isFinite(pct)) {
                pct = totalBytes > 0 ? Math.round((loadedBytes / totalBytes) * 100) : 0;
            }
            if (stage === 'done') pct = 100;
            pct = Math.max(0, Math.min(100, Math.round(pct)));

            const counterSuffix = totalFiles > 1 && fileIndex > 0 ? ` (${fileIndex}/${totalFiles})` : '';
            const displayFile = fileName ? `${fileName}${counterSuffix}` : (counterSuffix ? `Dosya${counterSuffix}` : 'Dosya');
            const bytesText = `${formatUploadBytes(loadedBytes)} / ${formatUploadBytes(totalBytes)}`;
            const pctText = `%${pct}`;

            let stageText = "Drive'a Yükleniyor...";
            let iconName = 'cloud_upload';
            let iconClass = 'material-symbols-outlined text-[20px] text-[#4fdbc8] shrink-0';
            let barClass = 'h-2 rounded-full bg-gradient-to-r from-[#4fdbc8] to-[#00bfa5] transition-all duration-200';
            let bannerBarClass = 'h-1.5 rounded-full bg-gradient-to-r from-[#4fdbc8] to-[#00bfa5] transition-all duration-200';
            let hintText = 'Yükleme devam ediyor — programı kapatmayın';

            if (stage === 'copying') {
                stageText = 'Kopyalanıyor...';
                iconName = 'file_copy';
            } else if (stage === 'queued') {
                stageText = 'Sıraya Alındı...';
                iconName = 'schedule';
            } else if (stage === 'done') {
                stageText = 'Yükleme Tamamlandı';
                iconName = 'check_circle';
                iconClass = 'material-symbols-outlined text-[20px] text-emerald-400 shrink-0';
                barClass = 'h-2 rounded-full bg-gradient-to-r from-emerald-400 to-[#4fdbc8] transition-all duration-200';
                bannerBarClass = 'h-1.5 rounded-full bg-gradient-to-r from-emerald-400 to-[#4fdbc8] transition-all duration-200';
                hintText = 'Yükleme tamamlandı, güvenle kapatabilirsiniz';
            } else if (stage === 'error') {
                stageText = 'Yükleme Hatası';
                iconName = 'error';
                iconClass = 'material-symbols-outlined text-[20px] text-rose-400 shrink-0';
                barClass = 'h-2 rounded-full bg-rose-500 transition-all duration-200';
                bannerBarClass = 'h-1.5 rounded-full bg-rose-500 transition-all duration-200';
                hintText = message || 'Yükleme sırasında bir hata oluştu';
            } else if (message) {
                hintText = message;
            }

            // Floating widget güncelle
            const widget = document.getElementById('upload-progress-widget');
            if (widget) {
                const wIcon = document.getElementById('upload-widget-icon');
                const wStage = document.getElementById('upload-widget-stage');
                const wFile = document.getElementById('upload-widget-filename');
                const wPct = document.getElementById('upload-widget-percent');
                const wBytes = document.getElementById('upload-widget-bytes');
                const wBar = document.getElementById('upload-widget-bar');
                const wHint = document.getElementById('upload-widget-hint');

                if (wIcon) {
                    wIcon.textContent = iconName;
                    wIcon.className = iconClass;
                }
                if (wStage) wStage.textContent = stageText;
                if (wFile) wFile.textContent = displayFile;
                if (wPct) {
                    wPct.textContent = pctText;
                    wPct.className = stage === 'error'
                        ? 'text-rose-400 font-bold shrink-0'
                        : (stage === 'done' ? 'text-emerald-400 font-bold shrink-0' : 'text-[#4fdbc8] font-bold shrink-0');
                }
                if (wBytes) wBytes.textContent = bytesText;
                if (wBar) {
                    wBar.className = barClass;
                    wBar.style.width = `${pct}%`;
                }
                if (wHint) wHint.textContent = hintText;

                widget.classList.remove('hidden');
            }

            // Dosya Yöneticisi içi banner güncelle
            const banner = document.getElementById('files-upload-banner');
            if (banner) {
                const bText = document.getElementById('files-upload-text');
                const bBytes = document.getElementById('files-upload-bytes');
                const bPct = document.getElementById('files-upload-percent');
                const bBar = document.getElementById('files-upload-bar');

                if (bText) bText.textContent = `${stageText} ${displayFile}`;
                if (bBytes) bBytes.textContent = bytesText;
                if (bPct) {
                    bPct.textContent = pctText;
                    bPct.className = stage === 'error'
                        ? 'text-rose-400 font-bold'
                        : (stage === 'done' ? 'text-emerald-400 font-bold' : 'text-[#4fdbc8] font-bold');
                }
                if (bBar) {
                    bBar.className = bannerBarClass;
                    bBar.style.width = `${pct}%`;
                }

                banner.classList.remove('hidden');
            }

            if (stage === 'done') {
                _uploadHideTimer = setTimeout(() => {
                    dismissUploadProgress();
                }, 6000);
            }
        }

        window.formatUploadBytes = formatUploadBytes;
        window.handleUploadProgress = handleUploadProgress;
        window.dismissUploadProgress = dismissUploadProgress;
