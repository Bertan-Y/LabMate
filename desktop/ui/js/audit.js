
        function toggleAuditModal(show) {
            const modal = document.getElementById('audit-modal');
            if(show) {
                modal.style.display = 'flex';
                renderAuditTrail();
            } else {
                modal.style.display = 'none';
            }
        }
        
        function renderAuditTrail() {
            const auditDiv = document.getElementById('audit-modal-content');
            auditDiv.innerHTML = '';
            if(window.currentAuditTrail && window.currentAuditTrail.length > 0) {
                const recent = [...window.currentAuditTrail].reverse().slice(0, 50); // up to 50 items
                recent.forEach(a => {
                    const d = document.createElement('div');
                    const isDanger = a.detay && a.detay.includes("ACİL");
                    const isBlockchain = a.currentHash ? true : false;
                    const hashBadge = isBlockchain ? `<span class="bg-[#1e2d4a] text-[#4fdbc8] px-2 py-0.5 rounded text-[10px] ml-2" title="Hash: ${esc(a.currentHash)}">#${esc(String(a.currentHash).substring(0, 8))}</span>` : '';
                    const deviceBadge = a.cihaz ? `<span class="bg-[#1e2d4a] text-[#b0b8d0] px-2 py-0.5 rounded text-[10px] ml-2"><span class="material-symbols-outlined text-[10px] align-middle">${a.cihaz === 'Mobil' ? 'smartphone' : 'computer'}</span> ${esc(a.cihaz)}</span>` : '';
                    
                    let targetHtml = '';
                    if (a.target) {
                        targetHtml = `<div class="mt-2 text-xs text-[#6b7394]">
                            <span class="font-bold">Dosya/Hedef:</span> ${esc(a.target)}
                            <button data-git="1" class="ml-2 bg-[#4fdbc8] text-[#0a2a26] hover:bg-[#3bc2af] px-2 py-0.5 rounded transition-colors text-[10px] font-bold">Git <span class="material-symbols-outlined text-[10px] align-middle">arrow_forward</span></button>
                        </div>`;
                    }
                    
                    d.className = `flex gap-3 items-start p-3 rounded bg-[#111a30] border border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] transition-colors ${isDanger ? 'text-[#ff5451]' : 'text-[#b0b8d0]'}`;
                    d.innerHTML = `
                        <div class="flex flex-col items-center shrink-0 mt-1 w-12 text-center">
                            <span class="${isDanger ? 'text-[#ff5451] font-bold' : 'text-[#8083ff]'} text-xs">${esc(a.tarih.split(' ')[1] || a.tarih)}</span>
                            <span class="text-[10px] text-[#6b7394] mt-1">${esc((a.tarih.split(' ')[0] || '').substring(0, 5))}</span>
                            <span class="w-1.5 h-1.5 bg-[#4fdbc8]/50 rounded-full mt-2"></span>
                        </div>
                        <div class="flex-1 break-words">
                            <div class="flex items-center mb-1 flex-wrap gap-y-1">
                                <span class="font-bold text-[#e2e8f8]">${esc(a.kim) || 'Sistem'}</span>
                                ${deviceBadge}
                                ${hashBadge}
                            </div>
                            <div class="text-sm">
                                ${a.action ? `<span class="font-bold text-[#4fdbc8] text-xs uppercase mr-1">[${esc(a.action)}]</span>` : ''} ${esc(a.detay)}
                            </div>
                            ${targetHtml}
                        </div>
                    `;
                    auditDiv.appendChild(d);

                    const gitBtn = d.querySelector('[data-git]');
                    if (gitBtn) gitBtn.addEventListener('click', ev => {
                        ev.stopPropagation();
                        goToTarget(a.target, a.action || '', a.detay || '');
                    });
                });
            } else {
                auditDiv.innerHTML = '<p class="text-[#6b7394] text-sm italic text-center py-8">Bu proje için henüz işlem geçmişi bulunmamaktadır.</p>';
            }
        }
