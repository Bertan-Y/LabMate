// Dashboard görünümü render mantığı core.js -> updateUI() içinde toplanmıştır.
// Faz 1 #26: Günlük Brifing kartı için QWebChannel köprü ve render mantığı.

function _dashInvokeSlot(slotFn, args, onSuccess, onError) {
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

function _dashParseJson(raw, fallback) {
    if (raw == null || raw === '') return fallback;
    if (typeof raw === 'string') {
        try {
            return JSON.parse(raw);
        } catch (e) {
            return fallback;
        }
    }
    return raw;
}

function _dashPuanRozetSinifi(puan) {
    const n = Number(puan);
    if (!Number.isFinite(n)) {
        return 'bg-[#111a30] border-[#1e2d4a] text-[#b0b8d0]';
    }
    if (n >= 0.7) {
        return 'bg-[rgba(255,84,81,0.14)] border-[#ff5451]/40 text-[#ff5451]';
    }
    if (n >= 0.4) {
        return 'bg-[rgba(255,209,102,0.14)] border-[#ffd166]/40 text-[#ffd166]';
    }
    return 'bg-[rgba(79,219,200,0.12)] border-[#4fdbc8]/30 text-[#4fdbc8]';
}

function renderDailyBriefing(items) {
    const listEl = document.getElementById('daily-briefing-list');
    if (!listEl) return;

    if (!Array.isArray(items) || items.length === 0) {
        listEl.innerHTML = '<div class="text-xs text-[#6b7394] text-center py-4 bg-[#111a30]/50 rounded border border-[#1e2d4a]">Bugün için kritik bir brifing öğesi bulunmuyor. Sistem hazır.</div>';
        return;
    }

    const html = items.map(function (item) {
        const baslik = escapeHtml((item && item.baslik) || 'Bildirim');
        const neden = escapeHtml((item && item.neden) || (item && item.aciklama) || '');
        const etiket = escapeHtml((item && item.etiket) || (item && item.kaynak) || 'Genel');
        const puanHam = item && item.puan !== undefined && item.puan !== null ? Number(item.puan) : null;
        const puanMetin = (puanHam !== null && Number.isFinite(puanHam)) ? puanHam.toFixed(2) : '-';
        const puanSinif = _dashPuanRozetSinifi(puanHam);

        return (
            '<div class="p-2.5 rounded bg-[#111a30] border border-[#1e2d4a] hover:border-[#4fdbc8]/40 transition-colors flex items-start justify-between gap-3">' +
                '<div class="min-w-0 flex-1">' +
                    '<div class="flex items-center gap-2 flex-wrap">' +
                        '<span class="text-xs font-bold text-[#e2e8f8] truncate">' + baslik + '</span>' +
                        '<span class="px-1.5 py-0.5 rounded text-[10px] font-semibold bg-[#0c1228] border border-[#1e2d4a] text-[#4fdbc8]">' + etiket + '</span>' +
                    '</div>' +
                    (neden ? '<p class="text-[11px] text-[#b0b8d0] mt-1 leading-snug">' + neden + '</p>' : '') +
                '</div>' +
                '<span class="px-2 py-0.5 rounded border text-[11px] font-mono font-bold shrink-0 ' + puanSinif + '" title="Öncelik puanı">' + escapeHtml(puanMetin) + '</span>' +
            '</div>'
        );
    }).join('');

    listEl.innerHTML = html;
}

function refreshDailyBriefing() {
    const listEl = document.getElementById('daily-briefing-list');
    if (typeof refreshCihazRezervasyon === 'function') {
        try { refreshCihazRezervasyon(); } catch (e) { /* ignore */ }
    }
    if (!listEl) return;

    if (typeof pyBackend === 'undefined' || !pyBackend || typeof pyBackend.gunluk_brifing_getir !== 'function') {
        listEl.innerHTML = '<div class="text-xs text-[#6b7394] text-center py-4 bg-[#111a30]/50 rounded border border-[#1e2d4a]">Günlük brifing hazır (backend bağlantısı bekleniyor).</div>';
        return;
    }

    _dashInvokeSlot(
        pyBackend.gunluk_brifing_getir,
        [],
        function (raw) {
            const parsed = _dashParseJson(raw, []);
            renderDailyBriefing(Array.isArray(parsed) ? parsed : []);
        },
        function () {
            listEl.innerHTML = '<div class="text-xs text-[#ff5451] text-center py-3">Günlük brifing yüklenemedi.</div>';
        }
    );
}

function _dashEsc(s) {
    if (typeof escapeHtml === 'function') return escapeHtml(s);
    return String(s == null ? '' : s)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#39;');
}

function _cihazKalRozet(kal) {
    const k = kal && typeof kal === 'object' ? kal : {};
    const seviye = String(k.seviye || 'yok');
    if (seviye === 'gecmis') {
        return { text: 'Kalibrasyon Geçmiş', cls: 'bg-[rgba(255,84,81,0.14)] border-[#ff5451]/40 text-[#ff5451]' };
    }
    if (seviye === 'uyari_30') {
        return { text: (k.kalan_gun != null ? k.kalan_gun + ' gün' : 'Yaklaşıyor'), cls: 'bg-[rgba(255,209,102,0.14)] border-[#ffd166]/40 text-[#ffd166]' };
    }
    if (seviye === 'normal') {
        return { text: 'Kalibrasyon OK', cls: 'bg-[rgba(45,212,168,0.12)] border-[#2dd4a8]/40 text-[#2dd4a8]' };
    }
    return { text: 'Kalibrasyon Yok', cls: 'bg-[#111a30] border-[#1e2d4a] text-[#6b7394]' };
}

function renderCihazListesi(cihazlar) {
    const listEl = document.getElementById('cihaz-durum-list');
    const selEl = document.getElementById('cihaz-rez-select');
    const liste = Array.isArray(cihazlar) ? cihazlar : [];

    if (selEl) {
        const onceki = selEl.value;
        const opts = ['<option value="">Cihaz seçin...</option>'].concat(
            liste.map(function (c) {
                const cid = _dashEsc(String((c && c.cihaz_id) || ''));
                const ad = _dashEsc(String((c && c.ad) || cid));
                return '<option value="' + cid + '">' + ad + '</option>';
            })
        );
        selEl.innerHTML = opts.join('');
        if (onceki) selEl.value = onceki;
    }

    if (!listEl) return;
    if (liste.length === 0) {
        listEl.innerHTML = '<div class="text-xs text-[#6b7394] col-span-full text-center py-3 bg-[#111a30]/50 rounded border border-[#1e2d4a]">Kayıtlı ortak cihaz bulunmuyor.</div>';
        return;
    }

    listEl.innerHTML = liste.map(function (c) {
        const ad = _dashEsc(String((c && c.ad) || 'Cihaz'));
        const model = _dashEsc(String((c && c.model) || ''));
        const konum = _dashEsc(String((c && c.konum) || ''));
        const durum = _dashEsc(String((c && c.durum) || 'musait'));
        const rozet = _cihazKalRozet(c && c.kalibrasyon_durumu);
        return (
            '<div class="p-2.5 rounded bg-[#111a30] border border-[#1e2d4a] flex items-center justify-between gap-2">' +
                '<div class="min-w-0">' +
                    '<div class="text-xs font-bold text-[#e2e8f8] truncate">' + ad + '</div>' +
                    '<div class="text-[11px] text-[#6b7394] truncate">' + model + (konum ? ' · ' + konum : '') + ' · ' + durum + '</div>' +
                '</div>' +
                '<span class="px-2 py-0.5 rounded border text-[10px] font-bold shrink-0 ' + rozet.cls + '">' + _dashEsc(rozet.text) + '</span>' +
            '</div>'
        );
    }).join('');
}

function renderCihazRezervasyonlar(rezler) {
    const listEl = document.getElementById('cihaz-rez-list');
    if (!listEl) return;
    const liste = Array.isArray(rezler) ? rezler : [];
    const aktifler = liste.filter(function (r) { return r && r.durum !== 'iptal'; });

    if (aktifler.length === 0) {
        listEl.innerHTML = '<div class="text-[11px] text-[#6b7394] text-center py-2">Aktif rezervasyon bulunmuyor.</div>';
        return;
    }

    listEl.innerHTML = aktifler.slice(0, 10).map(function (r) {
        const cid = _dashEsc(String(r.cihaz_id || ''));
        const bas = _dashEsc(String(r.baslangic_iso || '').replace('T', ' ').slice(0, 16));
        const bit = _dashEsc(String(r.bitis_iso || '').replace('T', ' ').slice(0, 16));
        const amac = _dashEsc(String(r.amac || ''));
        const durum = String(r.durum || 'onaylandi');
        const durumCls = durum === 'cakisti'
            ? 'text-[#ff5451]'
            : 'text-[#4fdbc8]';
        return (
            '<div class="px-2.5 py-1.5 rounded bg-[#0c1228] border border-[#1e2d4a] flex items-center justify-between gap-2 text-[11px]">' +
                '<div class="min-w-0 truncate">' +
                    '<b class="text-[#e2e8f8]">' + cid + '</b> · ' +
                    '<span class="text-[#b0b8d0] font-mono">' + bas + ' → ' + bit + '</span>' +
                    (amac ? ' <span class="text-[#6b7394]">(' + amac + ')</span>' : '') +
                '</div>' +
                '<span class="font-bold shrink-0 ' + durumCls + '">' + _dashEsc(durum) + '</span>' +
            '</div>'
        );
    }).join('');
}

function refreshCihazRezervasyon() {
    const listEl = document.getElementById('cihaz-durum-list');
    if (typeof pyBackend === 'undefined' || !pyBackend || typeof pyBackend.cihaz_listesi_getir !== 'function') {
        if (listEl) {
            listEl.innerHTML = '<div class="text-xs text-[#6b7394] col-span-full text-center py-2">Cihaz modülü hazır (backend bağlantısı bekleniyor).</div>';
        }
        return;
    }

    _dashInvokeSlot(
        pyBackend.cihaz_listesi_getir,
        [],
        function (raw) {
            const parsed = _dashParseJson(raw, []);
            renderCihazListesi(Array.isArray(parsed) ? parsed : []);
        },
        function () {
            if (listEl) listEl.innerHTML = '<div class="text-xs text-[#ff5451] col-span-full text-center py-2">Cihaz listesi yüklenemedi.</div>';
        }
    );

    if (typeof pyBackend.cihaz_rezervasyonlar_getir === 'function') {
        _dashInvokeSlot(
            pyBackend.cihaz_rezervasyonlar_getir,
            [],
            function (raw) {
                const parsed = _dashParseJson(raw, []);
                renderCihazRezervasyonlar(Array.isArray(parsed) ? parsed : []);
            }
        );
    }
}

function cihazRezervasyonYap() {
    const g = function (id) { return document.getElementById(id); };
    const sonucEl = g('cihaz-rez-sonuc');
    const cihazId = g('cihaz-rez-select') ? g('cihaz-rez-select').value : '';
    const basRaw = g('cihaz-rez-baslangic') ? g('cihaz-rez-baslangic').value : '';
    const bitRaw = g('cihaz-rez-bitis') ? g('cihaz-rez-bitis').value : '';
    const amac = g('cihaz-rez-amac') ? g('cihaz-rez-amac').value.trim() : '';

    if (!cihazId || !basRaw || !bitRaw) {
        if (sonucEl) sonucEl.innerHTML = '<span class="text-xs text-[#facc15] font-bold">Cihaz, başlangıç ve bitiş zamanı seçin.</span>';
        return;
    }
    if (typeof pyBackend === 'undefined' || !pyBackend || typeof pyBackend.cihaz_rezervasyon_yap !== 'function') {
        if (sonucEl) sonucEl.innerHTML = '<span class="text-xs text-[#ff5451] font-bold">Backend bağlantısı hazır değil.</span>';
        return;
    }

    const payload = {
        cihaz_id: cihazId,
        baslangic_iso: basRaw.length === 16 ? basRaw + ':00' : basRaw,
        bitis_iso: bitRaw.length === 16 ? bitRaw + ':00' : bitRaw,
        amac: amac
    };

    if (sonucEl) sonucEl.innerHTML = '<span class="text-xs text-[#6b7394]">Rezervasyon kaydediliyor...</span>';
    _dashInvokeSlot(
        pyBackend.cihaz_rezervasyon_yap,
        [JSON.stringify(payload)],
        function (raw) {
            const data = _dashParseJson(raw, null);
            if (!data || data.hata || data.error) {
                const msg = (data && (data.hata || data.error)) || 'Rezervasyon oluşturulamadı.';
                if (sonucEl) sonucEl.innerHTML = '<span class="text-xs text-[#facc15] font-bold">' + _dashEsc(msg) + '</span>';
                return;
            }
            if (data.durum === 'cakisti') {
                const altlar = Array.isArray(data.alternatifler) ? data.alternatifler : [];
                const altMetin = altlar.slice(0, 3).map(function (a) {
                    return _dashEsc(String((a && a.baslangic_iso) || '').replace('T', ' ').slice(0, 16));
                }).join(', ');
                if (sonucEl) {
                    sonucEl.innerHTML = '<div class="text-xs text-[#ffd166] bg-[rgba(255,209,102,0.1)] border border-[#ffd166]/30 rounded px-2.5 py-1.5">' +
                        'Seçilen saat çakıştı.' + (altMetin ? ' Önerilen saatler: <b>' + altMetin + '</b>' : '') + '</div>';
                }
            } else {
                if (sonucEl) {
                    sonucEl.innerHTML = '<div class="text-xs text-[#4fdbc8] bg-[rgba(79,219,200,0.1)] border border-[#4fdbc8]/30 rounded px-2.5 py-1.5">' +
                        'Rezervasyon onaylandı (' + _dashEsc(String(data.rez_id || '')) + ').</div>';
                }
            }
            if (Array.isArray(data.rezervasyonlar)) {
                renderCihazRezervasyonlar(data.rezervasyonlar);
            } else {
                refreshCihazRezervasyon();
            }
        },
        function (err) {
            if (sonucEl) sonucEl.innerHTML = '<span class="text-xs text-[#ff5451] font-bold">' + _dashEsc((err && err.message) || 'Rezervasyon hatası.') + '</span>';
        }
    );
}

function _initCihazRezervasyonListeners() {
    const yenileBtn = document.getElementById('btn-cihaz-yenile');
    if (yenileBtn && !yenileBtn.dataset.bound) {
        yenileBtn.dataset.bound = '1';
        yenileBtn.addEventListener('click', refreshCihazRezervasyon);
    }
    const rezBtn = document.getElementById('btn-cihaz-rez-yap');
    if (rezBtn && !rezBtn.dataset.bound) {
        rezBtn.dataset.bound = '1';
        rezBtn.addEventListener('click', cihazRezervasyonYap);
    }
}

if (typeof document !== 'undefined' && document.addEventListener) {
    document.addEventListener('DOMContentLoaded', _initCihazRezervasyonListeners);
}

window.refreshDailyBriefing = refreshDailyBriefing;
window.renderDailyBriefing = renderDailyBriefing;
window.refreshCihazRezervasyon = refreshCihazRezervasyon;
window.renderCihazListesi = renderCihazListesi;
window.renderCihazRezervasyonlar = renderCihazRezervasyonlar;
window.cihazRezervasyonYap = cihazRezervasyonYap;
