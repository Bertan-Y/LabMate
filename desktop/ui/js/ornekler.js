

        let ornekSelectionMode = false;
        let selectedOrnekler = new Set();
        let activeContextMenuOrnek = null;
        let ornekSatirVeri = new Map();
        let ornekDelegeKurulu = false;

        function ornekDelegeKur() {
            if (ornekDelegeKurulu) return;
            const list = document.getElementById('project-ornekler-list');
            if (!list) return;
            ornekDelegeKurulu = true;

            list.addEventListener('click', function (ev) {
                const satir = ev.target && ev.target.closest ? ev.target.closest('tr[data-ornek-id]') : null;
                if (!satir) return;
                const kayit = ornekSatirVeri.get(satir.dataset.ornekId);
                if (!kayit) return;
                const hedef = ev.target;
                if (hedef.closest('button[data-sil]')) {
                    // Native onay penceresi yerine kuyruklu onay modali
                    showCustomConfirm('Silme Onayı', 'Emin misiniz?', function (onay) {
                        if (onay) {
                            pyBackend.delete_ornek_html(String(kayit.id));
                        }
                    });
                    return;
                }
                if (hedef.closest('button[data-duzenle]')) {
                    ev.stopPropagation();
                    editOrnek(encodeURIComponent(JSON.stringify(kayit)));
                    return;
                }
                if (hedef.tagName === 'INPUT' || hedef.tagName === 'BUTTON' ||
                    (hedef.parentElement && hedef.parentElement.tagName === 'BUTTON')) return;
                if (ornekSelectionMode) {
                    const chk = document.getElementById('chk-ornek-' + kayit.id);
                    if (chk) chk.click();
                } else {
                    viewOrnek(encodeURIComponent(JSON.stringify(kayit)));
                }
            });

            list.addEventListener('contextmenu', function (ev) {
                const satir = ev.target && ev.target.closest ? ev.target.closest('tr[data-ornek-id]') : null;
                if (!satir) return;
                const kayit = ornekSatirVeri.get(satir.dataset.ornekId);
                if (!kayit) return;
                ev.preventDefault();
                showOrnekContextMenu(ev, encodeURIComponent(JSON.stringify(kayit)));
            });

            list.addEventListener('change', function (ev) {
                const hedef = ev.target;
                if (!hedef || hedef.tagName !== 'INPUT' || !hedef.hasAttribute('data-sec')) return;
                const satir = hedef.closest('tr[data-ornek-id]');
                if (!satir) return;
                const kayit = ornekSatirVeri.get(satir.dataset.ornekId);
                if (!kayit) return;
                toggleOrnekSelection(kayit.id, hedef.checked);
            });
        }

        function renderOrnekler() {
            ornekDelegeKur();
            if(!window.currentProjectData) return;
            const data = window.currentProjectData;
            
            if (data.stats.active_project_name) {
                document.getElementById('ornekler-title').innerText = data.stats.active_project_name + " Örnekleri";
            } else {
                document.getElementById('ornekler-title').innerText = "Proje Seçilmedi";
            }
            
            const list = document.getElementById('project-ornekler-list');
            list.innerHTML = '';
            
            const thSelect = document.getElementById('th-ornek-select');
            const selectionActions = document.getElementById('ornek-selection-actions');
            
            if (ornekSelectionMode) {
                thSelect.classList.remove('hidden');
                selectionActions.classList.remove('hidden');
            } else {
                thSelect.classList.add('hidden');
                selectionActions.classList.add('hidden');
                selectedOrnekler.clear();
                const chkAll = document.getElementById('chk-ornek-all');
                if (chkAll) chkAll.checked = false;
            }

            if(!data.active_pid) {
                list.innerHTML = '<tr><td colspan="7" class="px-6 py-8 text-center text-[#6b7394]">Lütfen sol menüden bir proje seçin.</td></tr>';
                return;
            }
            
            let items = (data.active_project && data.active_project.ornekler) ? data.active_project.ornekler : [];
            const search = document.getElementById('ornekler-search').value.trim();
            
            if(search) {
                items = items.filter(i => esnekEslesirMi(search, i.ad) || esnekEslesirMi(search, i.kod));
            }
            
            if(items.length === 0) {
                list.innerHTML = '<tr><td colspan="7" class="px-6 py-8 text-center text-[#6b7394]">Gösterilecek örnek bulunamadı.</td></tr>';
                return;
            }
            
            ornekSatirVeri = new Map();
            items.forEach(i => {
                const tr = document.createElement('tr');
                tr.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] cursor-pointer transition-colors";
                tr.dataset.ornekId = String(i.id);
                ornekSatirVeri.set(String(i.id), i);

                const deleteBtn = `<button data-sil="1" class="p-1 bg-transparent text-[#ff5451] hover:bg-[rgba(255,84,81,0.1)] rounded transition-all border-none outline-none" title="Sil">
                       <span class="material-symbols-outlined text-[20px] align-middle">delete</span>
                   </button>`;
                
                const editBtn = `<button data-duzenle="1" class="p-1 bg-transparent text-[#4fdbc8] hover:bg-[rgba(79,219,200,0.1)] rounded transition-all border-none outline-none mr-2" title="Düzenle">
                       <span class="material-symbols-outlined text-[20px] align-middle">edit</span>
                   </button>`;
                
                const isSelected = selectedOrnekler.has(i.id) ? 'checked' : '';
                const checkboxCell = ornekSelectionMode ? `
                    <td class="px-4 py-3 text-center">
                        <input type="checkbox" id="chk-ornek-${esc(i.id)}" data-sec="1" ${isSelected} class="accent-[#4fdbc8] bg-[#0c1228] border-[#1e2d4a]">
                    </td>` : `<td class="hidden"></td>`;
                
                tr.innerHTML = `
                    ${checkboxCell}
                    <td class="px-6 py-3 font-medium text-[#e2e8f8]">${esc(i.ad) || "-"}</td>
                    <td class="px-6 py-3 text-[#b0b8d0]">${esc(i.kod) || "-"}</td>
                    <td class="px-6 py-3 text-[#b0b8d0]">${esc(i.tip) || "-"}</td>
                    <td class="px-6 py-3 text-[#b0b8d0]">${esc(i.miktar) || "-"} ${esc(i.birim) || ""}</td>
                    <td class="px-6 py-3 text-[#b0b8d0]">${esc(i.tarih) || "-"}</td>
                    <td class="px-6 py-3 text-right">${editBtn}${deleteBtn}</td>
                `;
                list.appendChild(tr);
            });
        }
        
        function toggleOrnekModal(show) {
            const modal = document.getElementById('ornek-modal');
            if (show) {
                document.getElementById('ornek-modal-title').innerText = "Yeni Örnek";
                document.getElementById('ornek-id').value = "";
                document.getElementById('ornek-ad').value = "";
                document.getElementById('ornek-kod').value = "";
                document.getElementById('ornek-tip').value = "Bilinmeyen";
                document.getElementById('ornek-miktar').value = "";
                document.getElementById('ornek-birim').value = "µL";
                document.getElementById('ornek-saklama').value = "Belirtilmemiş";
                document.getElementById('ornek-lokasyon').value = "";
                document.getElementById('ornek-ph').value = "";
                document.getElementById('ornek-tuzluluk').value = "";
                document.getElementById('ornek-sicaklik').value = "";
                document.getElementById('ornek-oksijen').value = "";
                document.getElementById('ornek-not').value = "";
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }
        
        function editOrnek(encodedData) {
            const data = JSON.parse(decodeURIComponent(encodedData));
            const modal = document.getElementById('ornek-modal');
            
            document.getElementById('ornek-modal-title').innerText = "Örneği Düzenle";
            document.getElementById('ornek-id').value = data.id || "";
            document.getElementById('ornek-ad').value = data.ad || "";
            document.getElementById('ornek-kod').value = data.kod || "";
            document.getElementById('ornek-tip').value = data.tip || "Bilinmeyen";
            document.getElementById('ornek-miktar').value = data.miktar || "";
            document.getElementById('ornek-birim').value = data.birim || "µL";
            document.getElementById('ornek-saklama').value = data.saklama_kosulu || "Belirtilmemiş";
            document.getElementById('ornek-lokasyon').value = data.lokasyon || "";
            document.getElementById('ornek-ph').value = data.ph || "";
            document.getElementById('ornek-tuzluluk').value = data.tuzluluk || "";
            document.getElementById('ornek-sicaklik').value = data.sicaklik || "";
            document.getElementById('ornek-oksijen').value = data.oksijen || "";
            document.getElementById('ornek-not').value = data.notlar || "";
            
            modal.classList.remove('hidden');
        }
        
        function submitOrnek() {
            if(!pyBackend) return;
            const ad = document.getElementById('ornek-ad').value.trim();
            if(!ad) {
                showModernAlert('Eksik Alan', 'Lütfen örnek adı girin.', 'warning');
                return;
            }
            
            const data = {
                id: document.getElementById('ornek-id').value,
                ad: ad,
                kod: document.getElementById('ornek-kod').value.trim(),
                tip: document.getElementById('ornek-tip').value,
                miktar: document.getElementById('ornek-miktar').value.trim(),
                birim: document.getElementById('ornek-birim').value,
                saklama_kosulu: document.getElementById('ornek-saklama').value,
                lokasyon: document.getElementById('ornek-lokasyon').value.trim(),
                ph: document.getElementById('ornek-ph').value.trim(),
                tuzluluk: document.getElementById('ornek-tuzluluk').value.trim(),
                sicaklik: document.getElementById('ornek-sicaklik').value.trim(),
                oksijen: document.getElementById('ornek-oksijen').value.trim(),
                notlar: document.getElementById('ornek-not').value.trim()
            };
            
            pyBackend.save_ornek_html(JSON.stringify(data), function () {
                if (typeof renderOrnekler === 'function') renderOrnekler();
            });
            toggleOrnekModal(false);
        }

        // Örnekler Context Menu Logic
        function showOrnekContextMenu(e, encodedData) {
            activeContextMenuOrnek = encodedData;
            const menu = document.getElementById('ornek-context-menu');
            menu.style.left = e.pageX + 'px';
            menu.style.top = e.pageY + 'px';
            menu.classList.remove('hidden');
        }

        function ctxOrnekAction(action) {
            const menu = document.getElementById('ornek-context-menu');
            menu.classList.add('hidden');
            if (!activeContextMenuOrnek) return;
            const data = JSON.parse(decodeURIComponent(activeContextMenuOrnek));

            if (action === 'ac') {
                viewOrnek(activeContextMenuOrnek);
            } else if (action === 'duzenle') {
                editOrnek(activeContextMenuOrnek);
            } else if (action === 'sil') {
                // Native onay penceresi yerine kuyruklu onay modali
                showCustomConfirm('Silme Onayı', `'${escapeHtml(data.ad)}' örneğini silmek istediğinize emin misiniz?`, function (onay) {
                    if (onay) {
                        if (pyBackend) pyBackend.delete_ornek_html(data.id);
                    }
                });
            } else if (action === 'sec') {
                ornekSelectionMode = true;
                selectedOrnekler.add(data.id);
                renderOrnekler();
            } else if (action === 'yazdir') {
                togglePrintLabelModal(true, [data]);
            }
        }

        document.addEventListener('click', () => {
            const ornekMenu = document.getElementById('ornek-context-menu');
            if (ornekMenu) ornekMenu.classList.add('hidden');
        });

        // Örnek Seçim Mantığı
        function toggleOrnekSelection(id, isChecked) {
            if (isChecked) {
                selectedOrnekler.add(id);
            } else {
                selectedOrnekler.delete(id);
            }
        }

        function toggleAllOrnekler(checkbox) {
            if(!window.currentProjectData || !window.currentProjectData.active_project || !window.currentProjectData.active_project.ornekler) return;
            const items = window.currentProjectData.active_project.ornekler;
            const search = document.getElementById('ornekler-search').value.trim();
            
            let filteredItems = items;
            if(search) {
                filteredItems = items.filter(i => esnekEslesirMi(search, i.ad) || esnekEslesirMi(search, i.kod));
            }

            if (checkbox.checked) {
                filteredItems.forEach(i => selectedOrnekler.add(i.id));
            } else {
                filteredItems.forEach(i => selectedOrnekler.delete(i.id));
            }
            renderOrnekler();
        }

        function cancelOrnekSelection() {
            ornekSelectionMode = false;
            selectedOrnekler.clear();
            renderOrnekler();
        }

        // Salt Okunur Modal
        function toggleOrnekViewModal(show) {
            const modal = document.getElementById('ornek-view-modal');
            if (show) modal.classList.remove('hidden');
            else modal.classList.add('hidden');
        }

        function viewOrnek(encodedData) {
            const data = JSON.parse(decodeURIComponent(encodedData));
            document.getElementById('view-ornek-encoded').value = encodedData;
            
            document.getElementById('view-ornek-ad').innerText = data.ad || "Örnek Detayı";
            document.getElementById('view-ornek-kod').innerText = data.kod || "-";
            document.getElementById('view-ornek-tip').innerText = data.tip || "-";
            document.getElementById('view-ornek-miktar').innerText = (data.miktar || "-") + " " + (data.birim || "");
            document.getElementById('view-ornek-tarih').innerText = data.tarih || "-";
            document.getElementById('view-ornek-saklama').innerText = data.saklama_kosulu || "-";
            document.getElementById('view-ornek-lokasyon').innerText = data.lokasyon || "-";
            
            document.getElementById('view-ornek-ph').innerText = data.ph || "-";
            document.getElementById('view-ornek-tuzluluk').innerText = data.tuzluluk || "-";
            document.getElementById('view-ornek-sicaklik').innerText = data.sicaklik || "-";
            document.getElementById('view-ornek-oksijen').innerText = data.oksijen || "-";
            document.getElementById('view-ornek-not').innerText = data.notlar || "-";

            // Bağlı Projeler / Deneyler
            const deneylerContainer = document.getElementById('view-ornek-deneyler');
            deneylerContainer.innerHTML = '';
            if (window.currentProjectData && window.currentProjectData.active_project && window.currentProjectData.active_project.deneyler) {
                const bagliDeneyler = window.currentProjectData.active_project.deneyler.filter(d => d.bagli_ornekler && d.bagli_ornekler.includes(data.ad));
                if (bagliDeneyler.length > 0) {
                    const rozetler = [];
                    bagliDeneyler.forEach(d => {
                        rozetler.push(`<span class="px-2 py-1 bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 rounded text-[#4fdbc8] text-xs font-bold">${escapeHtml(d.ad)}</span>`);
                    });
                    deneylerContainer.innerHTML = rozetler.join('');
                } else {
                    deneylerContainer.innerHTML = '<span class="text-xs text-[#6b7394]">Bağlı deney yok.</span>';
                }
            } else {
                deneylerContainer.innerHTML = '<span class="text-xs text-[#6b7394]">Bağlı deney yok.</span>';
            }

            toggleOrnekViewModal(true);
        }

        function editOrnekFromView() {
            const encoded = document.getElementById('view-ornek-encoded').value;
            toggleOrnekViewModal(false);
            editOrnek(encoded);
        }

        // Export İşlemleri
        let exportDataToProcess = [];
        let exportColumns = ["Ad", "Kod", "Tip", "Miktar", "Birim", "Saklama Koşulu", "Lokasyon", "Tarih"];
        let exportDataKeys = ["ad", "kod", "tip", "miktar", "birim", "saklama_kosulu", "lokasyon", "tarih"];

        function toggleExportPreviewModal(show) {
            const modal = document.getElementById('export-preview-modal');
            if (show) modal.classList.remove('hidden');
            else modal.classList.add('hidden');
        }

        function exportAllOrnekler() {
            const allItems = window.currentProjectData?.active_project?.ornekler || [];
            if (allItems.length === 0) {
                showModernAlert('Bilgi', 'Dışa aktarılacak örnek bulunmuyor.', 'info');
                return;
            }
            exportDataToProcess = allItems;
            showExportPreview();
        }

        function exportSelectedOrnekler() {
            if (selectedOrnekler.size === 0) {
                showModernAlert('Eksik Seçim', 'Lütfen dışa aktarılacak örnekleri seçin.', 'warning');
                return;
            }
            const allItems = window.currentProjectData.active_project.ornekler || [];
            exportDataToProcess = allItems.filter(i => selectedOrnekler.has(i.id));
            showExportPreview();
        }

        function showExportPreview() {
            if (exportDataToProcess.length === 0) return;
            
            const header = document.getElementById('export-preview-header');
            header.innerHTML = '';
            exportColumns.forEach((col, idx) => {
                const th = document.createElement('th');
                th.className = "px-6 py-3 cursor-pointer hover:bg-[rgba(79,219,200,0.1)] transition-colors border-r border-[#1e2d4a]";
                th.ondblclick = () => {
                    // Native girdi penceresi yerine kuyruklu girdi modali (null = iptal)
                    showCustomInput('Sütun Adı', 'Yeni sütun adını girin:', col, function (newName) {
                        if (newName && newName.trim() !== "") {
                            exportColumns[idx] = newName.trim();
                            showExportPreview();
                        }
                    });
                };
                th.innerText = col;
                header.appendChild(th);
            });

            const body = document.getElementById('export-preview-body');
            body.innerHTML = '';
            exportDataToProcess.forEach(item => {
                const tr = document.createElement('tr');
                tr.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.05)] text-[#e2e8f8]";
                exportDataKeys.forEach(key => {
                    const td = document.createElement('td');
                    td.className = "px-6 py-2 border-r border-[#1e2d4a]";
                    td.innerText = item[key] || "";
                    tr.appendChild(td);
                });
                body.appendChild(tr);
            });

            toggleExportPreviewModal(true);
        }

        function executeExport() {
            const filename = document.getElementById('export-filename').value.trim() || "ornekler";
            const format = document.getElementById('export-format').value;
            
            const exportPayload = {
                filename: filename + format,
                columns: exportColumns,
                keys: exportDataKeys,
                data: exportDataToProcess
            };

            if (pyBackend && pyBackend.execute_export_ornekler_html) {
                pyBackend.execute_export_ornekler_html(JSON.stringify(exportPayload));
            } else {
                console.log("Mock Export:", exportPayload);
                // Native uyarı penceresi yerine kuyruklu modal
                showModernAlert('Bilgi', "Dışa aktarım Python backend'e gönderildi (Mock).", 'info');
            }
            toggleExportPreviewModal(false);
            cancelOrnekSelection();
        }

        // Print Label İşlemleri
        let printLabelsToProcess = [];

        function togglePrintLabelModal(show, dataArray = []) {
            const modal = document.getElementById('print-label-modal');
            if (show) {
                printLabelsToProcess = dataArray;
                updateLabelPreview();
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }

        function printSelectedLabels() {
            if (selectedOrnekler.size === 0) {
                showModernAlert('Eksik Seçim', 'Lütfen yazdırılacak örnekleri seçin.', 'warning');
                return;
            }
            const allItems = window.currentProjectData.active_project.ornekler || [];
            const toPrint = allItems.filter(i => selectedOrnekler.has(i.id));
            togglePrintLabelModal(true, toPrint);
        }

        function printLabelFromView() {
            const encoded = document.getElementById('view-ornek-encoded').value;
            const data = JSON.parse(decodeURIComponent(encoded));
            togglePrintLabelModal(true, [data]);
        }

        function updateLabelPreview() {
            const size = document.querySelector('input[name="label_size"]:checked').value;
            const codeType = document.querySelector('input[name="label_code_type"]:checked').value;
            
            const wrapper = document.getElementById('print-page-wrapper');
            wrapper.innerHTML = '';
            
            // Boyut ayarları (tahmini görselleştirme)
            let widthClass = "w-[80px]";
            let heightClass = "h-[40px]";
            let textClass = "text-[8px]";
            let codeScale = 0.5;
            
            if (size === 'sise') {
                widthClass = "w-[200px]";
                heightClass = "h-[100px]";
                textClass = "text-sm";
                codeScale = 1.0;
            } else if (size === 'tup') {
                widthClass = "w-[120px]";
                heightClass = "h-[60px]";
                textClass = "text-xs";
                codeScale = 0.7;
            } else if (size === 'ependorf') {
                widthClass = "w-[60px]";
                heightClass = "h-[30px]";
                textClass = "text-[6px]";
                codeScale = 0.4;
            }

            printLabelsToProcess.forEach((item, index) => {
                const labelDiv = document.createElement('div');
                labelDiv.className = `border border-black flex items-center p-1 bg-white text-black overflow-hidden relative box-border ${widthClass} ${heightClass}`;
                labelDiv.style.pageBreakInside = 'avoid';
                
                // Sağ kısım (Kod/QR)
                const codeContainerId = `code-container-${index}`;
                
                let htmlContent = `
                    <div class="flex-1 flex flex-col justify-center h-full overflow-hidden leading-tight">
                        <div class="${textClass} font-bold truncate">${escapeHtml(item.kod || item.ad)}</div>
                        ${size !== 'ependorf' ? `<div class="${textClass} truncate opacity-80">${escapeHtml(item.tarih || '')}</div>` : ''}
                    </div>
                    <div id="${codeContainerId}" class="h-full flex items-center justify-center pl-1"></div>
                `;
                labelDiv.innerHTML = htmlContent;
                wrapper.appendChild(labelDiv);
                
                const container = document.getElementById(codeContainerId);
                const codeValue = String(item.kod || item.id || item.ad || '');

                setTimeout(() => {
                    if (!container) return;
                    if (codeType === 'qr' && window.QRCode) {
                        const qrSize = size === 'sise' ? 80 : (size === 'tup' ? 40 : 20);
                        new QRCode(container, {
                            text: codeValue,
                            width: qrSize,
                            height: qrSize,
                            colorDark : "#000000",
                            colorLight : "#ffffff",
                            correctLevel : QRCode.CorrectLevel.L
                        });
                    } else if (codeType === 'barcode' && window.JsBarcode) {
                        const canvas = document.createElement('canvas');
                        container.appendChild(canvas);
                        const bWidth = size === 'sise' ? 2 : (size === 'tup' ? 1.5 : 1);
                        const bHeight = size === 'sise' ? 60 : (size === 'tup' ? 30 : 15);
                        JsBarcode(canvas, codeValue, {
                            width: bWidth,
                            height: bHeight,
                            displayValue: size !== 'ependorf',
                            fontSize: size === 'sise' ? 14 : 10,
                            margin: 0
                        });
                    } else if (codeType === 'text') {
                        container.innerHTML = `<span class="${textClass} font-mono font-bold rotate-90 origin-center whitespace-nowrap">${escapeHtml(codeValue)}</span>`;
                    }
                }, 10);
            });
        }

        function executePrint() {
            const sourceEl = document.getElementById('print-preview-container');
            if (!sourceEl) return;

            // Varsa önceki yazdırma iframe'ini temizle
            const eskiIframe = document.getElementById('lm-print-iframe');
            if (eskiIframe && eskiIframe.parentNode) {
                eskiIframe.parentNode.removeChild(eskiIframe);
            }

            // Canvas (QR / Barkod) içeriklerini klon üzerinde img'ye dönüştür ki yazdırmada boş çıkmasın
            const clone = sourceEl.cloneNode(true);
            const srcCanvases = sourceEl.querySelectorAll ? sourceEl.querySelectorAll('canvas') : [];
            const cloneCanvases = clone.querySelectorAll ? clone.querySelectorAll('canvas') : [];
            for (let i = 0; i < srcCanvases.length && i < cloneCanvases.length; i++) {
                try {
                    const dataUrl = srcCanvases[i].toDataURL('image/png');
                    const img = document.createElement('img');
                    img.src = dataUrl;
                    img.style.maxWidth = '100%';
                    img.style.maxHeight = '100%';
                    if (cloneCanvases[i].parentNode) {
                        cloneCanvases[i].parentNode.replaceChild(img, cloneCanvases[i]);
                    }
                } catch (_) {}
            }

            let headStyles = '';
            if (document.head && document.head.querySelectorAll) {
                document.head.querySelectorAll('style, link[rel="stylesheet"]').forEach(el => {
                    headStyles += el.outerHTML || '';
                });
            }

            const iframe = document.createElement('iframe');
            iframe.id = 'lm-print-iframe';
            iframe.setAttribute('aria-hidden', 'true');
            iframe.style.cssText = 'position:fixed;right:0;bottom:0;width:0;height:0;border:0;visibility:hidden;pointer-events:none;';
            document.body.appendChild(iframe);

            let temizlendi = false;
            const temizle = function () {
                if (temizlendi) return;
                temizlendi = true;
                if (iframe && iframe.parentNode) {
                    iframe.parentNode.removeChild(iframe);
                }
            };

            const win = iframe.contentWindow;
            const doc = win && win.document ? win.document : iframe.contentDocument;
            if (!doc || !win) {
                temizle();
                return;
            }

            doc.open();
            doc.write(
                '<!DOCTYPE html><html><head><meta charset="utf-8">' +
                headStyles +
                '<style>' +
                'html,body{margin:0;padding:8px;background:#fff;color:#000;font-family:sans-serif;}' +
                '@media print{body{margin:0;padding:0;}}' +
                '</style></head><body>' +
                clone.innerHTML +
                '</body></html>'
            );
            doc.close();

            const yazdirVeSil = function () {
                try {
                    win.onafterprint = temizle;
                    win.focus();
                    win.print();
                } catch (e) {
                    console.error('Etiket yazdırma hatası:', e);
                }
                setTimeout(temizle, 2000);
            };

            if (doc.readyState === 'complete') {
                setTimeout(yazdirVeSil, 150);
            } else {
                iframe.onload = function () { setTimeout(yazdirVeSil, 100); };
                setTimeout(yazdirVeSil, 500);
            }
        }

        // Global Assignment for window access in HTML inline events
        window.toggleOrnekModal = toggleOrnekModal;
        window.editOrnek = editOrnek;
        window.submitOrnek = submitOrnek;
        window.renderOrnekler = renderOrnekler;
        
        window.showOrnekContextMenu = showOrnekContextMenu;
        window.ctxOrnekAction = ctxOrnekAction;
        window.toggleOrnekSelection = toggleOrnekSelection;
        window.toggleAllOrnekler = toggleAllOrnekler;
        window.cancelOrnekSelection = cancelOrnekSelection;
        
        window.toggleOrnekViewModal = toggleOrnekViewModal;
        window.viewOrnek = viewOrnek;
        window.editOrnekFromView = editOrnekFromView;
        
        window.toggleExportPreviewModal = toggleExportPreviewModal;
        window.exportSelectedOrnekler = exportSelectedOrnekler;
        window.exportAllOrnekler = exportAllOrnekler;
        window.showExportPreview = showExportPreview;
        window.executeExport = executeExport;
        
        window.togglePrintLabelModal = togglePrintLabelModal;
        window.printSelectedLabels = printSelectedLabels;
        window.printLabelFromView = printLabelFromView;
        window.updateLabelPreview = updateLabelPreview;
        window.executePrint = executePrint;
        window.debouncedRenderOrnekler = debounce(renderOrnekler, 200);
